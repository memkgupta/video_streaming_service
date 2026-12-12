package com.q4labs.event_service.config;

import com.vsnt.common_lib.dtos.notifications.NotificationQueueConstants;

public class RabbitMQConstants {

    public static final String NOTIFICATIONS_EXCHANGE = NotificationQueueConstants.EXCHANGE;
    public static final String WEBHOOK_ROUTING_KEY = "notifications.webhook";
    public static final String WEBHOOK_QUEUE = "notification.webhook.queue";
    public static final String WEBHOOK_DLQ = "notification.webhook.dlq";
    public static final String EMAIL_OTP_ROUTING_KEY = NotificationQueueConstants.EMAIL_OTP_ROUTING_KEY;
    public static final String EMAIL_OTP_QUEUE = NotificationQueueConstants.EMAIL_OTP_QUEUE;
    public static final String EMAIL_OTP_DLQ = NotificationQueueConstants.EMAIL_OTP_DLQ;

    public static final String DLX_EXCHANGE = NotificationQueueConstants.DEAD_LETTER_EXCHANGE;
}
