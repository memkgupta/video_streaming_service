package com.vsnt.asset_onboarding.listeners.media;

import com.vsnt.asset_onboarding.MessageListener;
import com.vsnt.asset_onboarding.config.Secrets;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.MediaType;
import com.vsnt.asset_onboarding.services.MediaService;
import com.vsnt.common_lib.dtos.events.transcription.TranscriptionCompletedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Applies the caption artifacts produced by the transcriber to the media row.
 *
 * <p>The message only carries S3 keys; the public URL is built from this
 * service's own CDN configuration.</p>
 */
@Component
public class TranscriptionCompletedListener implements MessageListener<TranscriptionCompletedEvent> {

    private static final Logger logger = LoggerFactory.getLogger(TranscriptionCompletedListener.class);

    private final MediaService mediaService;

    public TranscriptionCompletedListener(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @Override
    public void onMessage(TranscriptionCompletedEvent event) {
        if (event == null || event.mediaId() == null || event.playlistKey() == null) {
            logger.warn("Ignoring malformed transcription-completed event: {}", event);
            return;
        }

        UUID mediaId;
        try {
            mediaId = UUID.fromString(event.mediaId());
        } catch (IllegalArgumentException e) {
            logger.warn("Ignoring transcription-completed event with invalid mediaId: {}", event.mediaId());
            return;
        }

        Media media = mediaService.getMedia(mediaId);
        if (media == null) {
            logger.warn("Media {} not found for transcription-completed event", mediaId);
            return;
        }

        if (media.getMediaType() != MediaType.STATIC || media.getVideoAsset() == null) {
            logger.warn("Ignoring captions for non-static media {}", mediaId);
            return;
        }

        // The event must refer to the asset that belongs to this media.
        if (event.assetId() != null
                && !event.assetId().equals(media.getVideoAsset().getId().toString())) {
            logger.warn(
                    "Ignoring captions for media {}: asset {} does not match {}",
                    mediaId, event.assetId(), media.getVideoAsset().getId()
            );
            return;
        }

        String captionsUrl = toCdnUrl(event.playlistKey());
        String captionsSrtUrl = toCdnUrl(event.srtKey());

        // Update only the caption columns so a concurrent READY update cannot
        // overwrite them (and vice versa).
        mediaService.updateCaptions(mediaId, captionsUrl, captionsSrtUrl, event.language());

        logger.info(
                "Captions attached to media {}. language={}, playlist={}",
                mediaId, event.language(), captionsUrl
        );
    }

    private static String toCdnUrl(String key) {
        if (key == null) {
            return null;
        }
        String base = Secrets.CDN_RESOURCE_URL;
        if (base == null || base.isBlank()) {
            return key;
        }
        return base.endsWith("/") ? base + key : base + "/" + key;
    }
}
