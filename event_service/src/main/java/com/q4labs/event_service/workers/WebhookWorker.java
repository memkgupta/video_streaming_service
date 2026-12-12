package com.q4labs.event_service.workers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.q4labs.event_service.config.RabbitMQConstants;
import com.q4labs.event_service.dtos.WebhookNotification;
import com.q4labs.event_service.util.Hmac;
import com.q4labs.event_service.util.WebhookPayloads;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class WebhookWorker {
    private final ObjectMapper objectMapper;
    private final WebhookDeliveryClient deliveryClient;
    private final Logger logger = LoggerFactory.getLogger(WebhookWorker.class);

    public WebhookWorker(ObjectMapper objectMapper, WebhookDeliveryClient deliveryClient) {
        this.objectMapper = objectMapper;
        this.deliveryClient = deliveryClient;
    }

    @RabbitListener(
            queues = RabbitMQConstants.WEBHOOK_QUEUE,
            containerFactory = "rabbitListenerContainerFactory"
    )
    public void consume(WebhookNotification notification) {
        // Let failures propagate so the listener retry policy runs and the message
        // is eventually dead-lettered instead of being silently dropped.
        sendWebhook(notification);
        logger.info("Webhook delivered for event {}", notification.getId());
    }

    private void sendWebhook(WebhookNotification notification) {
        String eventId = notification.getId();
        try {
            String secret = notification.getSignatureSecret();
            if (secret == null || secret.isBlank()) {
                throw new IllegalArgumentException("Webhook signing secret is missing");
            }

            // Serialize once so the signature covers the exact bytes sent on the wire.
            String body = objectMapper.writeValueAsString(WebhookPayloads.from(notification));

            String signature = Hmac.generateHmac(body, secret);
            deliveryClient.post(notification.getWebhookUrl(), body, notification.getEventType(),
                    eventId, signature);
        } catch (Exception e) {
            // HTTP client exceptions may contain the full URL, including query
            // parameters. Keep callback URLs and response bodies out of logs.
            logger.error("Webhook delivery failed for event {} ({})",
                    eventId, e.getClass().getSimpleName());
            throw new IllegalStateException("Webhook delivery failed for event " + eventId);
        }
    }
}
