package com.vsnt.asset_onboarding.listeners;

import com.vsnt.asset_onboarding.MessageListener;
import com.vsnt.asset_onboarding.dtos.TranscodingSegmentUpdateDTO;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.MediaType;
import com.vsnt.asset_onboarding.services.MediaService;
import com.vsnt.asset_onboarding.services.SegmentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class SegmentMessageListener implements MessageListener<TranscodingSegmentUpdateDTO> {
    private static final Logger log = LoggerFactory.getLogger(SegmentMessageListener.class);

    private final SegmentService segmentService;
    private final MediaService mediaService;
    private final SegmentUpdateHandlerFactory updateHandlerFactory;
    public SegmentMessageListener(SegmentService segmentService, MediaService mediaService, SegmentUpdateHandlerFactory updateHandlerFactory) {
        this.segmentService = segmentService;
        this.mediaService = mediaService;
        this.updateHandlerFactory = updateHandlerFactory;
    }

    @Override
    public void onMessage(TranscodingSegmentUpdateDTO message) {
        log.debug("Processing segment update for media {} (asset {}, {} seq {})",
                message.getMediaId(), message.getAssetId(), message.getResolution(), message.getSequenceNumber());
        handleUpdate(message);
        saveAsync(message);

    }


    @Async
    public void saveAsync(TranscodingSegmentUpdateDTO message) {
        segmentService.save(message);
        log.debug("Stored segment {} for asset {} at {}",
                message.getSequenceNumber(), message.getAssetId(), message.getUrl());
    }
    @Async
    public void handleUpdate(TranscodingSegmentUpdateDTO updateRequestDTO) {
        try{
            MediaType mediaType = MediaType.valueOf(mediaService.getMediaType(UUID.fromString(updateRequestDTO.getMediaId())));
            updateHandlerFactory.getSegmentUpdateHandler(mediaType)
                    .handle(updateRequestDTO);
            log.debug("Handled {} segment update for media {} (asset {})",
                    mediaType, updateRequestDTO.getMediaId(), updateRequestDTO.getAssetId());
        }
        catch (Exception e){
            log.error("Failed to handle segment update for media {} (asset {}, {} seq {})",
                    updateRequestDTO.getMediaId(), updateRequestDTO.getAssetId(),
                    updateRequestDTO.getResolution(), updateRequestDTO.getSequenceNumber(), e);
        }
    }
}
