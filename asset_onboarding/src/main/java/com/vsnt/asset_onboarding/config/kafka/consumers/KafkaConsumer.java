package com.vsnt.asset_onboarding.config.kafka.consumers;

import com.vsnt.asset_onboarding.MessageListener;
import com.vsnt.asset_onboarding.dtos.*;
import com.vsnt.asset_onboarding.dtos.media.events.TranscodingFinishEventDTO;
import com.vsnt.asset_onboarding.moderation.ModerationUpdateDTO;
import com.vsnt.common_lib.dtos.events.transcription.TranscriptionCompletedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class KafkaConsumer {
    private static final Logger log = LoggerFactory.getLogger(KafkaConsumer.class);

    private final MessageListener<TranscodingSegmentUpdateDTO> transcodingSegmentUpdateListener;
    private final MessageListener<ModerationUpdateDTO> moderationUpdateListener;
    private final MessageListener<TranscodingFinishEventDTO>  transcodingFinishListener;
    private final MessageListener<TranscodingFailedDTO>  transcodingFailedListener;
    private final MessageListener<TranscriptionCompletedEvent> transcriptionCompletedListener;
    public KafkaConsumer(MessageListener<TranscodingSegmentUpdateDTO> transcodingSegmentUpdateListener, MessageListener<ModerationUpdateDTO> moderationUpdateListener, MessageListener<TranscodingFinishEventDTO> transcodingFinishListener, MessageListener<TranscodingFailedDTO> transcodingFailedListener, MessageListener<TranscriptionCompletedEvent> transcriptionCompletedListener) {
        this.transcodingSegmentUpdateListener = transcodingSegmentUpdateListener;
        this.moderationUpdateListener = moderationUpdateListener;
        this.transcodingFinishListener = transcodingFinishListener;
        this.transcodingFailedListener = transcodingFailedListener;
        this.transcriptionCompletedListener = transcriptionCompletedListener;
    }
    @KafkaListener(
            topics = "asset-transcoding-updates",
            containerFactory = "transcodingSegmentUpdateFactory"
    )
    public void listen(TranscodingSegmentUpdateDTO updateRequestDTO) {
        log.debug("Received segment update from asset-transcoding-updates: media={}, asset={}, resolution={}, sequence={}",
                updateRequestDTO.getMediaId(), updateRequestDTO.getAssetId(),
                updateRequestDTO.getResolution(), updateRequestDTO.getSequenceNumber());
        transcodingSegmentUpdateListener.onMessage(updateRequestDTO);
    }
    @KafkaListener(
            topics = "asset-transcoding-fail",
            containerFactory = "transcodingFinishFactory"
    )
    public void listen(TranscodingFailedDTO transcodingFailedDTO) {
        log.warn("Received transcoding failure from asset-transcoding-fail: media={}, asset={}, type={}, reason={}",
                transcodingFailedDTO.getMediaId(), transcodingFailedDTO.getAssetId(),
                transcodingFailedDTO.getMediaType(), transcodingFailedDTO.getMessage());
        transcodingFailedListener.onMessage(transcodingFailedDTO);
    }
    @KafkaListener(
            topics = "asset-transcoding-finish",
            containerFactory = "transcodingFinishFactory"
    )
    public void listen(TranscodingFinishEventDTO finishEventDTO) {
        log.info("Received transcoding finish event from asset-transcoding-finish: media={}, type={}",
                finishEventDTO.getMediaId(), finishEventDTO.getMediaType());
        transcodingFinishListener.onMessage(finishEventDTO);
    }
    @KafkaListener(
            topics = "media-moderation-update",
            containerFactory = "moderationUpdateFactory"
    )
    public void listenModerationUpdate(ModerationUpdateDTO moderationUpdateDTO) {
        log.info("Received moderation update from media-moderation-update: media={}, asset={}, status={}",
                moderationUpdateDTO.getJobId(), moderationUpdateDTO.getAssetId(),
                moderationUpdateDTO.getModerationStatus());
        moderationUpdateListener.onMessage(moderationUpdateDTO);
    }

    @KafkaListener(
            topics = "transcription-completed",
            containerFactory = "transcriptionCompletedFactory"
    )
    public void listenTranscriptionCompleted(TranscriptionCompletedEvent event) {
        log.info("Received transcription-completed event: media={}, asset={}",
                event.mediaId(), event.assetId());
        transcriptionCompletedListener.onMessage(event);
    }

}
