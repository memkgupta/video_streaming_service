package com.vsnt.asset_onboarding.config.kafka.producers;

import com.vsnt.common_lib.dtos.events.media.MediaEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class MediaUpdateProducer extends KafkaProducer<MediaEvent>{
    private static final Logger log = LoggerFactory.getLogger(MediaUpdateProducer.class);

    protected MediaUpdateProducer(KafkaTemplate<String, MediaEvent> kafkaTemplate) {
        super(kafkaTemplate, "media-updates");
    }

    @Override
    public void produceMessage(MediaEvent message) {
        kafkaTemplate.send(topic, message);
        log.debug("Published {} to topic {}: {}", message.getClass().getSimpleName(), topic, message);
    }
}
