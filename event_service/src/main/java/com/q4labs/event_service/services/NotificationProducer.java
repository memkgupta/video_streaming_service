package com.q4labs.event_service.services;
import com.q4labs.event_service.config.RabbitMQConstants;
import com.q4labs.event_service.dtos.SSENotification;
import com.q4labs.event_service.dtos.WebhookNotification;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class NotificationProducer {
    private static final Logger logger = LoggerFactory.getLogger(NotificationProducer.class);

    private final RabbitTemplate rabbitTemplate;

    public NotificationProducer(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void send(WebhookNotification notification) {

        rabbitTemplate.convertAndSend(
                RabbitMQConstants.NOTIFICATIONS_EXCHANGE,
                RabbitMQConstants.WEBHOOK_ROUTING_KEY,
                notification
        );
        logger.debug("Queued webhook notification for event {} of type {}", notification.getId(), notification.getEventType());
    }
    public void send(SSENotification notification) {

        rabbitTemplate.convertAndSend(
                RabbitMQConstants.NOTIFICATIONS_EXCHANGE,
                "notification.sse",
                notification
        );
        logger.debug("Queued SSE notification for event {} of type {}", notification.getEvent_id(), notification.getEventType());
    }

}
