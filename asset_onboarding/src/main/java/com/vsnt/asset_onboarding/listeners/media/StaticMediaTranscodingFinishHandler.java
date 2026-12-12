package com.vsnt.asset_onboarding.listeners.media;

import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.MediaStatus;
import com.vsnt.asset_onboarding.entities.enums.MediaType;
import com.vsnt.asset_onboarding.entities.enums.UploadStatus;
import com.vsnt.asset_onboarding.repositories.MediaRepository;
import com.vsnt.asset_onboarding.services.AssetService;
import com.vsnt.asset_onboarding.workers.PlaylistGeneratorWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class StaticMediaTranscodingFinishHandler implements MediaFinishHandler{
    private static final Logger log = LoggerFactory.getLogger(StaticMediaTranscodingFinishHandler.class);

    private final PlaylistGeneratorWorker playlistGeneratorWorker;
    private final AssetService assetService;
    private final MediaRepository mediaRepository;

    public StaticMediaTranscodingFinishHandler(PlaylistGeneratorWorker playlistGeneratorWorker, AssetService assetService, MediaRepository mediaRepository) {
        this.playlistGeneratorWorker = playlistGeneratorWorker;
        this.assetService = assetService;
        this.mediaRepository = mediaRepository;
    }

    @Override
    public void handle(Media media) {
        Asset asset =media.getVideoAsset();
        if (asset == null) {
            log.error("Cannot finalize static media {}: no video asset is linked", media.getId());
            return;
        }
        log.info("Finalizing transcoding for static media {} (asset {})", media.getId(), asset.getId());
        media.setStatus(MediaStatus.READY);
        asset.setUploadStatus(UploadStatus.COMPLETED);
        String playlistUrl = playlistGeneratorWorker.generatePlaylist(media);
        asset.setCdnURL(playlistUrl);
        assetService.save(asset);
        Instant processingCompletedAt = Instant.now();
        if (media.getProcessingStartedAt() != null
                && !media.getProcessingStartedAt().isAfter(processingCompletedAt)) {
            // Completion is recorded after playlist generation, immediately before READY is saved.
            media.setProcessingCompletedAt(processingCompletedAt);
        }
        mediaRepository.save(media);
        log.info("Static media {} is READY; master playlist is {}", media.getId(), playlistUrl);
    }

    @Override
    public MediaType supports() {
        return MediaType.STATIC;
    }
}
