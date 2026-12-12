package com.vsnt.asset_onboarding.listeners.media;

import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.MediaStatus;
import com.vsnt.asset_onboarding.repositories.MediaRepository;
import com.vsnt.asset_onboarding.services.AssetService;
import com.vsnt.asset_onboarding.workers.PlaylistGeneratorWorker;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProcessingTimeTest {
    private final PlaylistGeneratorWorker playlistGeneratorWorker = mock(PlaylistGeneratorWorker.class);
    private final AssetService assetService = mock(AssetService.class);
    private final MediaRepository mediaRepository = mock(MediaRepository.class);
    private final StaticMediaTranscodingFinishHandler handler = new StaticMediaTranscodingFinishHandler(
            playlistGeneratorWorker, assetService, mediaRepository);

    @Test
    void recordsWorkerStartThroughReadyTransitionAfterPlaylistGeneration() {
        Instant startedAt = Instant.now().minusSeconds(30);
        Media media = new Media();
        media.setProcessingStartedAt(startedAt);
        Asset asset = new Asset();
        asset.setId(7L);
        media.setVideoAsset(asset);
        when(playlistGeneratorWorker.generatePlaylist(media)).thenReturn("https://cdn.test/master.m3u8");

        handler.handle(media);

        assertEquals(MediaStatus.READY, media.getStatus());
        assertEquals(startedAt, media.getProcessingStartedAt());
        assertNotNull(media.getProcessingCompletedAt());
        assertTrue(media.getProcessingCompletedAt().isAfter(startedAt));
        verify(mediaRepository).save(media);
    }

    @Test
    void doesNotFabricateProcessingDurationForLegacyJobsWithoutWorkerStartTime() {
        Media media = new Media();
        Asset asset = new Asset();
        asset.setId(8L);
        media.setVideoAsset(asset);
        when(playlistGeneratorWorker.generatePlaylist(media)).thenReturn("https://cdn.test/master.m3u8");

        handler.handle(media);

        assertEquals(MediaStatus.READY, media.getStatus());
        assertEquals(null, media.getProcessingStartedAt());
        assertEquals(null, media.getProcessingCompletedAt());
    }
}
