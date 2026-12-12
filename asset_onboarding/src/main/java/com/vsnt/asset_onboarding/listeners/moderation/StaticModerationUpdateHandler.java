package com.vsnt.asset_onboarding.listeners.moderation;
import com.vsnt.asset_onboarding.SecuredCDNService;
import com.vsnt.asset_onboarding.config.TranscodingJobMessageProducer;
import com.vsnt.asset_onboarding.config.kafka.producers.MediaUpdateProducer;
import com.vsnt.asset_onboarding.dtos.ModerationStatus;
import com.vsnt.asset_onboarding.dtos.media.notification.MediaStatusUpdate;
import com.vsnt.asset_onboarding.dtos.notification.Notification;
import com.vsnt.asset_onboarding.entities.enums.MediaStatus;
import com.vsnt.asset_onboarding.moderation.ModerationUpdateDTO;
import com.vsnt.asset_onboarding.dtos.TranscodingJob;
import com.vsnt.asset_onboarding.entities.AssetAESKey;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.MediaType;
import com.vsnt.asset_onboarding.listeners.moderation.actions.ModerationActionFactory;
import com.vsnt.asset_onboarding.services.KeyService;
import com.vsnt.asset_onboarding.services.MediaService;
import com.vsnt.common_lib.dtos.events.media.blocked.MediaBlockedEvent;
import com.vsnt.common_lib.dtos.events.media.blocked.MediaBlockedPayload;
import com.vsnt.common_lib.dtos.events.media.blocked.MediaBlockReason;
import com.vsnt.common_lib.dtos.events.media.processing.MediaProcessingEvent;
import com.vsnt.common_lib.dtos.events.media.review.MediaReviewPayload;
import com.vsnt.common_lib.dtos.events.media.review.MediaUnderReviewEvent;
import com.vsnt.common_lib.enums.AssetType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Executor;
@Component
public class StaticModerationUpdateHandler implements ModerationUpdateHandler{
    private static final Logger log = LoggerFactory.getLogger(StaticModerationUpdateHandler.class);

    private final TranscodingJobMessageProducer transcodingJobMessageProducer;
    private final ModerationActionFactory  moderationActionFactory;
    private final KeyService keyService;
    private final SecuredCDNService securedCDNService;
    private final Executor executor;
    private final MediaUpdateProducer mediaUpdateProducer;
    private final MediaService mediaService;

    public StaticModerationUpdateHandler(
            TranscodingJobMessageProducer transcodingJobMessageProducer,
            ModerationActionFactory moderationActionFactory,
            KeyService keyService,
            SecuredCDNService securedCDNService,
            @Qualifier("moderationExecutor") Executor executor,
            MediaUpdateProducer mediaUpdateProducer,
            MediaService mediaService
    ) {
        this.transcodingJobMessageProducer = transcodingJobMessageProducer;
        this.moderationActionFactory = moderationActionFactory;
        this.keyService = keyService;
        this.securedCDNService = securedCDNService;
        this.executor = executor;
        this.mediaUpdateProducer = mediaUpdateProducer;

        this.mediaService = mediaService;
    }

    @Override
    public MediaType supports() {
        return MediaType.STATIC;
    }

    @Override
    public void handle(ModerationUpdateDTO update, Media media) {
        ModerationStatus status = update.getModerationStatus();
        if(!media.isActive())
        {
            log.warn("Ignoring moderation result for inactive static media {} (asset {})",
                    media.getId(), update.getAssetId());
            return;
        }
        if(status.equals(ModerationStatus.APPROVED) || status.equals(ModerationStatus.FLAGGED))
        {
            if(status.equals(ModerationStatus.FLAGGED))
            {
                log.warn("Static media {} (asset {}) was flagged; publishing review event and continuing to transcoding",
                        media.getId(), update.getAssetId());
                mediaUpdateProducer.produceMessage(new MediaUnderReviewEvent(
                        media.getId().toString(),
                        Instant.now(),
                        media.getOrgId(),
                        MediaReviewPayload.builder()
                                .details( update.getModerationResult())
                                .assetType(AssetType.VIDEO)
                                .assetId(update.getAssetId())
                                .build()
                ));
            }
            AssetAESKey assetKey = keyService.getOrCreateKey(update.getAssetId());
            log.debug("Fetching AES key for moderated asset {} from {}", update.getAssetId(), assetKey.getKeyURL());
            byte[] encKey = securedCDNService.fetchSecure(
                    assetKey.getKeyURL()
            );
            String encodedKey = Base64.getEncoder().encodeToString(encKey);
            TranscodingJob job =
                    TranscodingJob.builder()
                            .key(media.getVideoAsset().getKey())
                            .encryptionKey(encodedKey)
                            .assetId(media.getVideoAsset().getId().toString())
                            .jobId(media.getId().toString())
                            .orgId(media.getOrgId())
                            .build();
            transcodingJobMessageProducer.sendMessage(job);
            log.info("Moderation {} for static media {} (asset {}); queued transcoding",
                    status, media.getId(), update.getAssetId());

        }
        else {
           log.warn("Moderation {} blocked static media {} (asset {}): {}",
                    status, media.getId(), update.getAssetId(), update.getModerationResult());
           media.setStatus(MediaStatus.BLOCKED);
           media.setBlockReason(MediaBlockReason.MODERATION);
           media.setActive(false);
           mediaService.save(media);
           mediaUpdateProducer.produceMessage(new MediaBlockedEvent(
                   media.getId().toString(),
                   Instant.now(),
                   media.getOrgId(),
                   MediaBlockedPayload.builder()
                           .blockReason(MediaBlockReason.MODERATION)
                           .details(update.getModerationResult())
                           .assetType(AssetType.VIDEO)
                           .assetId(update.getAssetId())
                           .message("Media is blocked as it violated guidelines")
                           .build()
           ));
           log.warn("Static media {} is now BLOCKED and deactivated after moderation", media.getId());
        }
    }
}
