package com.vsnt.asset_onboarding.listeners.media;

import com.vsnt.asset_onboarding.MessageListener;
import com.vsnt.asset_onboarding.config.kafka.producers.MediaUpdateProducer;
import com.vsnt.asset_onboarding.dtos.media.events.TranscodingFinishEventDTO;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.services.MediaService;
import com.vsnt.common_lib.dtos.events.media.publish.MediaPublishPayload;
import com.vsnt.common_lib.dtos.events.media.publish.MediaPublishedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
public class MediaTranscodingFinishListener implements MessageListener<TranscodingFinishEventDTO> {
    private static final Logger log = LoggerFactory.getLogger(MediaTranscodingFinishListener.class);

    private final MediaService mediaService;
    private final MediaUpdateProducer mediaUpdateProducer;
    private final MediaTranscodingFinishHandlerFactory factory;
    public MediaTranscodingFinishListener(MediaService mediaService, MediaUpdateProducer mediaUpdateProducer, MediaTranscodingFinishHandlerFactory factory) {
        this.mediaService = mediaService;
        this.mediaUpdateProducer = mediaUpdateProducer;
        this.factory = factory;
    }

    @Override
    public void onMessage(TranscodingFinishEventDTO message) {
        UUID mediaId;
        try {
            mediaId = UUID.fromString(message.getMediaId());
        } catch (IllegalArgumentException e) {
            log.error("Ignoring transcoding completion with invalid media id {}", message.getMediaId(), e);
            return;
        }

        Media media = mediaService.getMedia(mediaId);
        if (media == null) {
            log.error("Ignoring transcoding completion: media {} was not found", mediaId);
            return;
        }

        // A missing timestamp means this event came from an older worker. Do not fall back
        // to createdAt: that would silently turn upload/queue time into processing time.
        media.setProcessingStartedAt(message.getProcessingStartedAt());
        media.setProcessingCompletedAt(null);
        log.info("Handling transcoding completion for media {} (type {})", mediaId, media.getMediaType());
        factory.getMediaFinishHandler(media.getMediaType()).handle(media);
        mediaUpdateProducer.produceMessage(
                new MediaPublishedEvent(
                        media.getId().toString(),
                        Instant.now(),
                        media.getOrgId(),
                        MediaPublishPayload.builder()
                                .build()
                )
        );
        log.info("Published media-ready event for media {}", mediaId);
    }
}
