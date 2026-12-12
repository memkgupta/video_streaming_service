package com.q4labs.event_service.workers;

import com.q4labs.event_service.config.RabbitMQConstants;
import com.q4labs.event_service.dtos.WebhookNotification;
import com.q4labs.event_service.services.DeadLetterEventService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class WebhookDLQWorker {

    private final DeadLetterEventService deadLetterEventService;
    private static final Logger logger = LoggerFactory.getLogger(WebhookDLQWorker.class);
    public WebhookDLQWorker(DeadLetterEventService deadLetterEventService) {
        this.deadLetterEventService = deadLetterEventService;
    }

    @RabbitListener(
            queues = RabbitMQConstants.WEBHOOK_DLQ,
            containerFactory = "rabbitListenerContainerFactory"
    )
    public void consume(WebhookNotification notification) {

        try {
            logger.info(
                    "Storing failed webhook delivery for event {}",
                    notification.getId()
            );
            deadLetterEventService.saveFailure(
                    notification,
                    "Moved to DLQ after retries"
            );

        } catch (Exception e) {
            // The message is already a dead letter; reject it instead of requeuing
            // a poison message forever.
           logger.error("Error while processing DLQ notification", e);
           throw new AmqpRejectAndDontRequeueException("Could not process dead-lettered webhook", e);
        }
    }
}
