package com.vsnt.asset_onboarding.workers;

import com.vsnt.asset_onboarding.BitrateConfig;

import com.vsnt.asset_onboarding.config.Secrets;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.ResolutionEnum;
import com.vsnt.asset_onboarding.services.S3Service;
import com.vsnt.asset_onboarding.strategies.playlist.PlaylistGenerationStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

@Component
public class PlaylistGeneratorWorker {
    private static final Logger log = LoggerFactory.getLogger(PlaylistGeneratorWorker.class);

    private final PlaylistGenerationStrategy playlistGenerator;
    private final Executor executor = Executors.newFixedThreadPool(4);
    private final List<BitrateConfig> bitrateConfigs =
            List.of(
                    BitrateConfig.builder()
                            .resolution(ResolutionEnum.RESOLUTION_360P)
                            .build(),//360p
                    BitrateConfig.builder()
                            .resolution(ResolutionEnum.RESOLUTION_480P)
                            .build(),//480p
                    BitrateConfig.builder()
                            .resolution(ResolutionEnum.RESOLUTION_720P)
                            .build(),//720p
                    BitrateConfig.builder()
                            .resolution(ResolutionEnum.RESOLUTION_1080P)
                            .build()//1080p
            );
    private final S3Service s3Service;

    public PlaylistGeneratorWorker(PlaylistGenerationStrategy playlistGenerator, S3Service s3Service) {
        this.playlistGenerator = playlistGenerator;
        this.s3Service = s3Service;
    }

    public String generatePlaylist(Media media)
    {
        /*todo
        1. Spawn 4 threads for generating playlist for each bitrate
        2. In each thread
            2.1 Fetch segments of that bitrate
            2.2 Generate Playlist for that bitrate
            2.3 Save that playlist in the cdn
            2.4 return the url of that playlist
        3. Update the master index file with the bitrate files
        4. store the master index file in cdn
        4. return the url of the master file
        */

        long startedAt = System.nanoTime();
        log.info("Generating playlists for media {} (asset {}): {} variants",
                media.getId(), assetId(media), bitrateConfigs.size());

        List<CompletableFuture<VariantPlaylistResult>> futures = bitrateConfigs.stream()
                .map(bc -> {
                    CompletableFuture<VariantPlaylistResult> future = CompletableFuture.supplyAsync(() -> {
                        long variantStartedAt = System.nanoTime();
                        log.debug("Generating {} variant playlist for media {} (asset {})",
                                bc.getResolution(), media.getId(), assetId(media));
                        String url = playlistGenerator.generate(media, bc);
                        log.info("Generated {} variant playlist for media {} (asset {}) in {} ms: {}",
                                bc.getResolution(), media.getId(), assetId(media), elapsedMs(variantStartedAt), url);
                        return new VariantPlaylistResult(bc.getBandwidth(), bc.getResolution(), url);
                    });
                    future.whenComplete((result, error) -> {
                        if (error != null) {
                            log.error("Failed to generate {} variant playlist for media {} (asset {})",
                                    bc.getResolution(), media.getId(), assetId(media), unwrap(error));
                        }
                    });
                    return future;
                })
                .toList();

        CompletableFuture<String> masterPlaylistFuture =
                CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .thenApply(v->{
                    List<VariantPlaylistResult> urls =
                    futures.stream().
                            map(CompletableFuture::join)
                            .toList();
                 log.debug("Building master playlist for media {} (asset {}) from {} variant playlists",
                         media.getId(), assetId(media), urls.size());
                 String masterPlaylist =generateMasterPlaylist(media, urls);
                 String masterKey =
                         "transcoded/"+media.getVideoAsset().getId()+"/playlists/master.m3u8";
                 byte[] masterPlaylistBytes = masterPlaylist.getBytes();
                 log.debug("Uploading master playlist for media {} (asset {}) to {}/{} ({} bytes)",
                         media.getId(), assetId(media), Secrets.AWS_SECURE_BUCKET, masterKey, masterPlaylistBytes.length);
                 String masterPlaylistURL = s3Service.uploadFileToS3(
                         Secrets.AWS_SECURE_BUCKET ,
                         masterKey ,
                         masterPlaylistBytes
                 );
                 log.info("Uploaded master playlist for media {} (asset {}) to {}",
                         media.getId(), assetId(media), masterPlaylistURL);
                 return masterPlaylistURL;
                });

        return masterPlaylistFuture.whenComplete((url, error) -> {
            long durationMs = elapsedMs(startedAt);
            if (error != null) {
                log.error("Playlist generation failed for media {} (asset {}) after {} ms",
                        media.getId(), assetId(media), durationMs, unwrap(error));
            } else {
                log.info("Playlist generation completed for media {} (asset {}) in {} ms: {}",
                        media.getId(), assetId(media), durationMs, url);
            }
        }).join();
    }
    String generateMasterPlaylist(Media media, List<VariantPlaylistResult> results) {

        StringBuilder sb = new StringBuilder(2048);

        sb.append("#EXTM3U\n");
        // Version 4 is required when the master playlist declares EXT-X-MEDIA
        // renditions such as the subtitles group below.
        sb.append("#EXT-X-VERSION:4\n\n");

        // The caption bundle is uploaded asynchronously by the transcriber, but
        // its URL is deterministic. DEFAULT=NO stops players from fetching the
        // playlist before it exists.
        sb.append("#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"subs\",")
                .append("NAME=\"English\",LANGUAGE=\"en\",DEFAULT=NO,AUTOSELECT=YES,")
                .append("FORCED=NO,URI=\"")
                .append(subtitlePlaylistUrl(media))
                .append("\"\n\n");

        for (VariantPlaylistResult result : results) {

            sb.append("#EXT-X-STREAM-INF:BANDWIDTH=")
                    .append(result.bandwidth())
                    .append(",RESOLUTION=")
                    .append(result.resolution().getWidth())
                    .append("x")
                    .append(result.resolution().getHeight())
                    .append(",SUBTITLES=\"subs\"")
                    .append("\n");

            sb.append(result.url()).append("\n\n");
        }

        return sb.toString();
    }

    private static String subtitlePlaylistUrl(Media media) {
        String key = "transcoded/" + media.getVideoAsset().getId() + "/subtitles/en/captions.m3u8";
        String base = Secrets.CDN_RESOURCE_URL;
        if (base == null || base.isBlank()) {
            log.warn("CDN_RESOURCE_URL is not configured; subtitle playlist URI for asset {} will be relative: {}",
                    media.getVideoAsset().getId(), key);
            return key;
        }
        return base.endsWith("/") ? base + key : base + "/" + key;
    }

    private static String assetId(Media media) {
        if (media == null || media.getVideoAsset() == null || media.getVideoAsset().getId() == null) {
            return "unknown";
        }
        return media.getVideoAsset().getId().toString();
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static Throwable unwrap(Throwable error) {
        if (error instanceof CompletionException && error.getCause() != null) {
            return error.getCause();
        }
        return error;
    }

    record VariantPlaylistResult(
            long bandwidth,
            ResolutionEnum resolution,
            String url
    ) {}
}
