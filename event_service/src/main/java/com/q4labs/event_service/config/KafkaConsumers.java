package com.q4labs.event_service.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.q4labs.event_service.handlers.asset.AssetEventHandler;
import com.q4labs.event_service.handlers.asset.AssetEventHandlerFactory;
import com.q4labs.event_service.handlers.live.LiveEventHandler;
import com.q4labs.event_service.handlers.live.LiveEventHandlerFactory;
import com.q4labs.event_service.handlers.media.MediaEventHandler;
import com.q4labs.event_service.handlers.media.MediaEventHandlerFactory;
import com.q4labs.event_service.validator.events.AssetEventValidator;
import com.q4labs.event_service.validator.events.LiveEventValidator;
import com.q4labs.event_service.validator.events.MediaEventValidator;

import com.vsnt.common_lib.dtos.events.asset.AssetEvent;
import com.vsnt.common_lib.dtos.events.live.LiveEvent;
import com.vsnt.common_lib.dtos.events.media.MediaEvent;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component
public class KafkaConsumers {
    private static final Logger logger = LoggerFactory.getLogger(KafkaConsumers.class);

    private final MediaEventHandlerFactory mediaFactory;
    private final AssetEventHandlerFactory assetFactory;
    private final LiveEventHandlerFactory liveFactory;
    private final ObjectMapper objectMapper;

    public KafkaConsumers(
            MediaEventHandlerFactory mediaFactory,
            AssetEventHandlerFactory assetFactory,
            LiveEventHandlerFactory liveFactory,
            ObjectMapper objectMapper
    ) {
        this.mediaFactory = mediaFactory;
        this.assetFactory = assetFactory;
        this.liveFactory = liveFactory;
        this.objectMapper = objectMapper;
    }

    // ================= MEDIA =================

    @KafkaListener(
            topics = "media-updates",
            containerFactory = "mediaKafkaListenerContainerFactory"
    )
    public void handleMediaEvents(String message, Acknowledgment ack) {

        try {
            MediaEvent<?> event = objectMapper.readValue(
                    message,
                    new TypeReference<MediaEvent<?>>() {}
            );

            MediaEvent<?> validatedEvent = MediaEventValidator.validate(event);

            MediaEventHandler handler =
                    mediaFactory.getHandler(validatedEvent.getEventType());

            if (handler != null) {
                handler.handle(validatedEvent);
            } else {
                logger.warn("No handler registered for media event type {}", validatedEvent.getEventType());
            }

            ack.acknowledge();
            logger.debug("Processed media event type {} for media {}", validatedEvent.getEventType(), validatedEvent.getMediaId());

        } catch (Exception e) {
            logger.error("Failed to process media event; record will be retried", e);
            // Let the container's error handler retry/recover the record. Do
            // not commit its offset when deserialization or handling fails.
            throw new IllegalStateException("Failed to process media event", e);
        }
    }

    // ================= ASSET =================

    @KafkaListener(
            topics = "asset-updates",
            containerFactory = "assetKafkaListenerContainerFactory"
    )
    public void handleAssetEvents(String message, Acknowledgment ack) {

        try {
            AssetEvent<?> event = objectMapper.readValue(
                    message,
                    new TypeReference<AssetEvent<?>>() {}
            );

            AssetEvent<?> validatedEvent = AssetEventValidator.validate(event);

            AssetEventHandler handler =
                    assetFactory.getHandler(validatedEvent.getEventType());

            if (handler != null) {
                handler.handle(validatedEvent);
            } else {
                logger.warn("No handler registered for asset event type {}", validatedEvent.getEventType());
            }

            ack.acknowledge();
            logger.debug("Processed asset event type {} for asset {}", validatedEvent.getEventType(), validatedEvent.getAssetId());

        } catch (Exception e) {
            logger.error("Failed to process asset event; record will be retried", e);
            throw new IllegalStateException("Failed to process asset event", e);
        }
    }

    // ================= LIVE =================

    @KafkaListener(
            topics = "live-updates",
            containerFactory = "liveKafkaListenerContainerFactory"
    )
    public void handleLiveEvents(String message, Acknowledgment ack) {

        try {
            LiveEvent<?> event = objectMapper.readValue(
                    message,
                    new TypeReference<LiveEvent<?>>() {}
            );

            LiveEvent<?> validatedEvent = LiveEventValidator.validate(event);

            LiveEventHandler handler =
                    liveFactory.getHandler(validatedEvent.getEventType());

            if (handler != null) {
                handler.handle(validatedEvent);
            } else {
                logger.warn("No handler registered for live event type {}", validatedEvent.getEventType());
            }

            ack.acknowledge();
            logger.debug("Processed live event type {} for media {}", validatedEvent.getEventType(), validatedEvent.getMediaId());

        } catch (Exception e) {
            logger.error("Failed to process live event; record will be retried", e);
            throw new IllegalStateException("Failed to process live event", e);
        }
    }
}
