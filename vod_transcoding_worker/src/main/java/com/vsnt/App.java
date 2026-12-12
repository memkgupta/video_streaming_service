package com.vsnt;


import com.google.gson.Gson;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.DeliverCallback;
import com.vsnt.common_lib.dtos.events.asset.transcoding.AssetTranscodingCompletedEvent;
import com.vsnt.common_lib.dtos.events.asset.transcoding.AssetTranscodingCompletedPayload;
import com.vsnt.common_lib.dtos.events.asset.transcoding.AssetTranscodingFailureEvent;
import com.vsnt.common_lib.dtos.events.asset.transcoding.AssetTranscodingFailurePayload;
import com.vsnt.common_lib.dtos.jobs.transcription.TranscriptionJob;
import com.vsnt.config.RabbitMQConfig;
import com.vsnt.config.Secrets;
import com.vsnt.dtos.MediaType;
import com.vsnt.dtos.TranscodingFailedDTO;
import com.vsnt.dtos.TranscodingFinishEventDTO;
import com.vsnt.dtos.TranscodingJob;
import com.vsnt.services.AudioChunksWatcher;
import com.vsnt.services.HlsDirectoryWatcher;
import com.vsnt.services.S3Service;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class App
{
    /**
     * Upper bound on waiting for the audio chunk watcher. Captions are an
     * enhancement; a stuck watcher must not stop the transcoding-finish event
     * (which is what marks the media READY).
     */
    private static final long AUDIO_WATCHER_TIMEOUT_SEC = 120L;

    public static void main( String[] args )
    {
        S3Service s3Service = new S3Service();

        String bucket_name = System.getenv("AWS_RAW_BUCKET");
        String transcoded_bucket_name = System.getenv("AWS_TRANSCODED_BUCKET");
        String kafka_brokers = System.getenv("KAFKA_BOOTSTRAP_SERVERS");
        String kafka_topic_segment_update = System.getenv("TRANSCODING_UPDATE_TOPIC");
        String kafka_topic_finish = System.getenv("TRANSCODING_FINISH_TOPIC");
        String kafka_topic_fail = System.getenv("TRANSCODING_FAIL_TOPIC");
        String publicKeyServerURL = System.getenv("PUBLIC_KEY_SERVER_URL");
        String cloudFrontURL = System.getenv("CDN_BASE_URL");
        String transcriptionQueueName = System.getenv("TRANSCRIPTION_QUEUE");
        if( bucket_name == null){
            System.out.println("Missing environment variables");
            System.exit(1);
        }
        RabbitMQConfig config  = new RabbitMQConfig();
        ExecutorService executorService = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors());
        VideoTranscoder videoTranscoder = new VideoTranscoder(executorService);
        SegmentEventProducer producer = new SegmentEventProducer(kafka_brokers,kafka_topic_segment_update,kafka_topic_finish,kafka_topic_fail);

        try {
            TranscriptionJobProducer transcriptionJobProducer = new TranscriptionJobProducer(
                    config.getChannel() ,transcriptionQueueName
            );
            SegmentEventFactory segmentEventFactory = new SegmentEventFactory(
                    cloudFrontURL,
                    15000,
                    s3Service,
                    transcoded_bucket_name
            );

            Channel channel = config.getChannel();
            DeliverCallback callback = (consumerTag, delivery) -> {
                // ===== Extract headers safely =====
                Map<String, Object> headers = delivery.getProperties().getHeaders();
                if (headers == null) {
                    headers = new java.util.HashMap<>();
                }
                // ===== Get retry count (default = 0) =====
                int retryCount = 0;
                if (headers.containsKey("x-retry-count")) {
                    retryCount = (int) headers.get("x-retry-count");
                }
                final int MAX_RETRIES = 3; // retry limit
                String message = new String(delivery.getBody(), StandardCharsets.UTF_8);
                long deliveryTag = delivery.getEnvelope().getDeliveryTag();
                TranscodingJob job = new Gson().fromJson(message, TranscodingJob.class);
                String assetId = job.getAssetId();
                String mediaId = job.getJobId();
                long duration = job.getDuration();
                int totalSegments = (int) Math.ceil((double) duration /4000);
                try {

                    String url = s3Service.generatePresignedUrl(bucket_name, job.getKey());
                    String[] resolutions = {"0", "1", "2", "3"};
                    Path basePath = Paths.get(mediaId, assetId);
                    for (String resolution : resolutions) {
                        Files.createDirectories(basePath.resolve(resolution));
                    }
                    Files.createDirectories(basePath.resolve("audio"));
                    String outputPath = basePath.toString();
                    HlsDirectoryWatcher watcher = new HlsDirectoryWatcher(
                            outputPath,
                            segmentEventFactory,
                            producer,
                            assetId,
                            mediaId,
                            totalSegments
                    );
                    AudioChunkEventFactory chunkEventFactory = new AudioChunkEventFactory(cloudFrontURL,
                    15,
                    s3Service,
                    transcoded_bucket_name,
                    job.getOrgId());
                    AudioChunksWatcher audioChunksWatcher = new AudioChunksWatcher(
                            outputPath,
                            chunkEventFactory
                            ,
                            transcriptionJobProducer,
                            assetId,
                           mediaId,
                   15
                    );
                    watcher.start();
                    audioChunksWatcher.start();
                    // Start the metric clock when the worker is about to run FFmpeg, not when
                    // the upload was created or the job was queued.
                    Instant processingStartedAt = Instant.now();
                    CompletableFuture<Boolean> transcoded = videoTranscoder.transcode(
                            url,
                            outputPath,
                            job.getEncryptionKey(),
                            MediaType.STATIC,
                            publicKeyServerURL+"/"+mediaId+"/"+assetId
                    );
                    transcoded.thenAccept(result -> {
                        if(result) {
                            watcher.stop();

                            watcher.getCompletionFuture().join();

                            // Wait for every audio chunk to be uploaded and published
                            // before sending the finalize job, so the transcriber can
                            // safely merge the complete transcript.
                            audioChunksWatcher.stop();
                            try {
                                audioChunksWatcher.getCompletionFuture()
                                        .get(AUDIO_WATCHER_TIMEOUT_SEC, TimeUnit.SECONDS);
                            } catch (Exception e) {
                                System.err.println("Audio chunk watcher did not finish for asset "
                                        + assetId + "; publishing the video anyway: " + e);
                            }
                            try {
                                publishFinalizeTranscriptionJob(
                                        transcriptionJobProducer,
                                        s3Service,
                                        transcoded_bucket_name,
                                        assetId,
                                        mediaId,
                                        job.getOrgId(),
                                        audioChunksWatcher.getPublishedChunkCount()
                                );
                            } catch (Exception e) {
                                // Captions are an enhancement: a failure here must not
                                // prevent the video itself from being published.
                                System.err.println("Failed to publish finalize transcription job for asset "
                                        + assetId + ": " + e.getMessage());
                                e.printStackTrace();
                            }

                            TranscodingFinishEventDTO dto = new TranscodingFinishEventDTO();
                            dto.setMediaType(MediaType.STATIC);
                            dto.setMediaId(mediaId);
                            dto.setProcessingStartedAt(processingStartedAt);
                            producer.sendFinishEvent(dto);
                            AssetTranscodingCompletedEvent assetTranscodingCompletedEvent=new AssetTranscodingCompletedEvent(
                                    assetId,Instant.now(), AssetTranscodingCompletedPayload.builder().mediaId(mediaId).build()
                            );
                            producer.sendFinishEvent(assetTranscodingCompletedEvent);

                            try {
                                channel.basicAck(deliveryTag, false);
                            } catch (IOException e) {
                                throw new RuntimeException(e);
                            }

                            System.out.println("Done: " + message);
                        }
                        else {
                            throw new RuntimeException("Transcoding failed for "+assetId);
                        }
                    });
                } catch (Exception e) {
                    e.printStackTrace();
                    System.out.println("Failed: " + message + " | Retry: " + retryCount);
                    try {
                        if (retryCount >= MAX_RETRIES) {
                            System.out.println("Max retries reached.");
                            // Remove from queue
                            TranscodingFailedDTO failedDTO = new TranscodingFailedDTO();
                            failedDTO.setMediaType(MediaType.STATIC);
                            failedDTO.setMessage(e.getMessage());
                            failedDTO.setAssetId(assetId);
                            failedDTO.setMediaId(mediaId);
                            producer.sendFailedEvent(failedDTO);

                            AssetTranscodingFailureEvent assetTranscodingFailureEvent = new AssetTranscodingFailureEvent(
                                    assetId,
                                    Instant.now(),
                                    AssetTranscodingFailurePayload.builder()
                                            .errorMessage("Max retries reached")
                                            .failedStep("Transcoding")
                                            .workerId("")
                                            .mediaId(mediaId)//todo add worker id
                                            .build()
                            );
                            producer.sendFailedEvent(assetTranscodingFailureEvent);
                            channel.basicAck(deliveryTag, false);
                        } else {
                            // Increment retry count
                            headers.put("x-retry-count", retryCount + 1);
                            AMQP.BasicProperties newProps = new AMQP.BasicProperties.Builder()
                                    .headers(headers)
                                    .build();
                            // Re-publish message with updated retry count
                            channel.basicPublish(
                                    delivery.getEnvelope().getExchange(),
                                    delivery.getEnvelope().getRoutingKey(),
                                    newProps,
                                    delivery.getBody()
                            );
                            // ACK original message (important to avoid duplicates)
                            channel.basicAck(deliveryTag, false);
                        }
                    } catch (Exception ex) {
                        ex.printStackTrace();
                    }
                }
            };
            channel.basicConsume(Secrets.RABBITMQ_QUEUE, false, callback, consumerTag -> {});
        } catch (IOException e) {
            throw new RuntimeException(e);
        } catch (TimeoutException e) {
            throw new RuntimeException(e);
        }

    }

    /**
     * Publishes the final transcription message. All caption artifact keys are
     * deterministic, which lets the master playlist reference them before the
     * transcriber has produced them.
     */
    private static void publishFinalizeTranscriptionJob(
            TranscriptionJobProducer producer,
            S3Service s3Service,
            String bucket,
            String assetId,
            String mediaId,
            String orgId,
            int totalChunks
    ) throws Exception {

        String prefix = "transcoded/" + assetId + "/subtitles/en/";
        long ttlMillis = 24L * 60L * 60L * 1000L;

        Exception lastFailure = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                TranscriptionJob job = TranscriptionJob.builder()
                        .assetId(assetId)
                        .mediaId(mediaId)
                        .orgId(orgId)
                        .chunkNumber(-1)
                        .finalizeJob(true)
                        .totalChunks(totalChunks)
                        .srtUploadUrl(s3Service.generatePresignedUploadUrl(
                                bucket, prefix + "captions.srt", "application/x-subrip", ttlMillis))
                        .vttUploadUrl(s3Service.generatePresignedUploadUrl(
                                bucket, prefix + "captions.vtt", "text/vtt", ttlMillis))
                        .playlistUploadUrl(s3Service.generatePresignedUploadUrl(
                                bucket, prefix + "captions.m3u8",
                                "application/vnd.apple.mpegurl", ttlMillis))
                        .build();

                producer.publish(job);
                System.out.println("Published finalize transcription job for asset " + assetId
                        + " with " + totalChunks + " chunk(s)");
                return;
            } catch (Exception e) {
                lastFailure = e;
                System.err.println("Finalize transcription publish attempt " + attempt
                        + " failed for asset " + assetId + ": " + e.getMessage());
                if (attempt < 3) {
                    Thread.sleep(500L * attempt);
                }
            }
        }
        throw lastFailure;
    }
}
