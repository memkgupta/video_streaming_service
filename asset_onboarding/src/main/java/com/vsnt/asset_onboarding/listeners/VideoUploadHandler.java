package com.vsnt.asset_onboarding.listeners;

import com.vsnt.asset_onboarding.SecuredCDNService;
import com.vsnt.asset_onboarding.config.ModerationJobProducer;
import com.vsnt.asset_onboarding.config.Secrets;
import com.vsnt.asset_onboarding.config.TranscodingJobMessageProducer;
import com.vsnt.asset_onboarding.config.kafka.producers.MediaUpdateProducer;
import com.vsnt.asset_onboarding.dtos.TranscodingJob;
import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.AssetAESKey;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.AssetType;
import com.vsnt.asset_onboarding.entities.enums.MediaStatus;
import com.vsnt.asset_onboarding.services.KeyService;
import com.vsnt.asset_onboarding.services.MediaService;
import com.vsnt.asset_onboarding.services.S3Service;
import com.vsnt.common_lib.dtos.ModerationJob;
import com.vsnt.common_lib.dtos.events.media.processing.MediaProcessingEvent;
import com.vsnt.common_lib.dtos.events.media.processing.MediaProcessingPayload;
import com.vsnt.common_lib.dtos.events.media.publish.MediaPublishPayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Base64;

@Component
public class VideoUploadHandler implements AssetUploadHandler{
    private static final Logger log = LoggerFactory.getLogger(VideoUploadHandler.class);

    private final KeyService keyService;
    private final MediaService mediaService;
    private final SecuredCDNService securedCDNService;
    private final TranscodingJobMessageProducer transcodingJobMessageProducer;
    private final ModerationJobProducer  moderationJobProducer;
    private final S3Service s3Service;
    private final MediaUpdateProducer mediaUpdateProducer;

    public VideoUploadHandler(
            KeyService keyService,
            MediaService mediaService,
            SecuredCDNService securedCDNService,
            TranscodingJobMessageProducer transcodingJobMessageProducer,
            ModerationJobProducer moderationJobProducer,
            S3Service s3Service,
            MediaUpdateProducer mediaUpdateProducer
    ) {
        this.keyService = keyService;
        this.mediaService = mediaService;
        this.securedCDNService = securedCDNService;
        this.transcodingJobMessageProducer = transcodingJobMessageProducer;
        this.moderationJobProducer = moderationJobProducer;
        this.s3Service = s3Service;
        this.mediaUpdateProducer = mediaUpdateProducer;
    }

    @Override
    public void handle(Asset asset) {
        log.info("Handling finished video upload for asset {} (media {}, key={}, sizeBytes={})",
                asset.getId(), asset.getMediaId(), asset.getKey(), asset.getFileSize());
        Media media = mediaService.getMedia(asset.getMediaId());
        if (media == null) {
            log.error("Cannot process uploaded asset {}: media {} not found", asset.getId(), asset.getMediaId());
            return;
        }
        media.setStatus(MediaStatus.PROCESSING);
        mediaService.save(media);
        log.info("Media {} moved to PROCESSING", media.getId());
        mediaUpdateProducer.produceMessage(
                new MediaProcessingEvent(
                        media.getId().toString(),
                        Instant.now(),
                        media.getOrgId(),
                        MediaProcessingPayload.builder()
                                .assetId(asset.getId().toString())
                                .assetType(com.vsnt.common_lib.enums.AssetType.VIDEO)
                                .build()
                )
        );
        log.debug("Published MEDIA_PROCESSING event for media {} (asset {})", media.getId(), asset.getId());
        if(media.isModerationEnabled())
        {
            ModerationJob moderationJob = new ModerationJob();
            moderationJob.setAsset_id(asset.getId().toString());
            moderationJob.setContent_url(s3Service.generatePresignedUrl(Secrets.AWS_BUCKET_NAME, asset.getKey()));
            moderationJob.setSize(asset.getFileSize());
            moderationJob.setJob_id(media.getId().toString());
            moderationJobProducer.sendMessage(moderationJob);
            log.info("Queued moderation job for media {} (asset {}); transcoding waits for the verdict",
                    media.getId(), asset.getId());
        }
        else
        {
            AssetAESKey assetKey = keyService.getOrCreateKey(asset.getId().toString());
            log.debug("Fetching AES key for asset {} from {}", asset.getId(), assetKey.getKeyURL());
            byte[] encryptionKey = securedCDNService.fetchSecure(
                    assetKey.getKeyURL()
            );
            String encodedKey  = Base64.getEncoder().encodeToString(encryptionKey);
            TranscodingJob job =
                    TranscodingJob.builder()
                            .key(asset.getKey())
                            .encryptionKey(encodedKey)
                            .jobId(media.getId().toString())
                            .assetId(asset.getId().toString())
                            .orgId(media.getOrgId())
                            .build();
            transcodingJobMessageProducer.sendMessage(job);
            log.info("Queued transcoding job for media {} (asset {})", media.getId(), asset.getId());
        }
        //todo add user auth check to upload the chunk
    }

    @Override
    public boolean supports(AssetType assetType) {
        return assetType==AssetType.VIDEO;
    }
}
