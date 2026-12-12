package com.vsnt.asset_onboarding.listeners;

import com.vsnt.asset_onboarding.MessageListener;
import com.vsnt.asset_onboarding.dtos.TranscodingFailedDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class TranscodingFailedListener implements MessageListener<TranscodingFailedDTO> {
    private static final Logger log = LoggerFactory.getLogger(TranscodingFailedListener.class);

    @Override
    public void onMessage(TranscodingFailedDTO message) {
        log.error("Transcoding failed for media {} (asset {}, type {}): {}",
                message.getMediaId(), message.getAssetId(), message.getMediaType(), message.getMessage());
    }
}
