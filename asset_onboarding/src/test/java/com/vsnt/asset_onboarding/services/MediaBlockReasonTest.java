package com.vsnt.asset_onboarding.services;

import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.MediaStatus;
import com.vsnt.asset_onboarding.producers.MediaBlockedProducer;
import com.vsnt.asset_onboarding.repositories.MediaPushKeyRepository;
import com.vsnt.asset_onboarding.repositories.MediaRepository;
import com.vsnt.common_lib.dtos.events.media.blocked.MediaBlockReason;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MediaBlockReasonTest {
    private final MediaRepository mediaRepository = mock(MediaRepository.class);
    private final MediaService mediaService = new MediaService(
            mediaRepository, mock(MediaPushKeyRepository.class), mock(MediaBlockedProducer.class));

    @Test
    void moderationBlockPersistsItsReasonWithBlockedStatus() {
        UUID id = UUID.randomUUID();
        Media media = new Media();
        media.setId(id);
        media.setActive(true);
        when(mediaRepository.findById(id)).thenReturn(Optional.of(media));

        mediaService.blockMedia(id, MediaBlockReason.MODERATION, "Moderation violation");

        assertEquals(MediaStatus.BLOCKED, media.getStatus());
        assertEquals(MediaBlockReason.MODERATION, media.getBlockReason());
        verify(mediaRepository).save(media);
    }
}
