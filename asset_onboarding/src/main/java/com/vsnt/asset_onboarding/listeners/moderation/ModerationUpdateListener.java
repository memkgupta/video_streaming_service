package com.vsnt.asset_onboarding.listeners.moderation;

import com.vsnt.asset_onboarding.MessageListener;
import com.vsnt.asset_onboarding.entities.enums.MediaStatus;
import com.vsnt.asset_onboarding.entities.enums.MediaType;
import com.vsnt.asset_onboarding.moderation.ModerationUpdateDTO;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.listeners.moderation.actions.ModerationActionFactory;
import com.vsnt.asset_onboarding.services.MediaService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Component
public class ModerationUpdateListener implements MessageListener<ModerationUpdateDTO> {
    private static final Logger log = LoggerFactory.getLogger(ModerationUpdateListener.class);

    private final ModerationUpdateHandlerFactory moderationUpdateHandlerFactory;
    private final MediaService mediaService;
    private final ModerationActionFactory moderationActionFactory;
    private final Executor executor;
    public ModerationUpdateListener(ModerationUpdateHandlerFactory moderationUpdateHandlerFactory, MediaService mediaService, ModerationActionFactory moderationActionFactory,   @Qualifier("moderationExecutor") Executor executor) {
        this.moderationUpdateHandlerFactory = moderationUpdateHandlerFactory;
        this.mediaService = mediaService;
        this.moderationActionFactory = moderationActionFactory;
        this.executor = executor;
    }
    @Override
    public void onMessage(ModerationUpdateDTO message) {

        UUID mediaId;
        try {
            mediaId = UUID.fromString(message.getJobId());
        } catch (IllegalArgumentException e) {
            log.error("Ignoring moderation update with invalid media id {} for asset {}",
                    message.getJobId(), message.getAssetId(), e);
            return;
        }
        Media media = mediaService.getMedia(mediaId);
        if(media == null || !media.isActive() ){
            log.warn("Ignoring moderation update for inactive or missing media {} (asset {})",
                    mediaId, message.getAssetId());
            return;
        }
        if(List.of(MediaStatus.BLOCKED , MediaStatus.ENDED , MediaStatus.FAILED).stream().anyMatch(s->s.equals(media.getStatus())))
        {
            log.info("Ignoring moderation update for media {} because it is already {}", mediaId, media.getStatus());
            return;
        }
        log.info("Applying {} moderation result to media {} (asset {})",
                message.getModerationStatus(), mediaId, message.getAssetId());
                MediaStatus updatedStatus =  moderationActionFactory
                .getModerationAction(message.getModerationStatus())
                .act(message,media);
                media.setStatus(updatedStatus);
                moderationUpdateHandlerFactory
                .getModerationUpdateHandler(media.getMediaType())
                 .handle(message, media);




    }
}
