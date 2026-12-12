package com.vsnt.common_lib.dtos.notifications;

public final class NotificationQueueConstants {
    public static final String EXCHANGE = "notification.fanout.exchange";
    public static final String EMAIL_OTP_ROUTING_KEY = "notifications.email.otp";
    public static final String EMAIL_OTP_QUEUE = "notification.email.otp.queue";
    public static final String EMAIL_OTP_DLQ = "notification.email.otp.dlq";
    public static final String DEAD_LETTER_EXCHANGE = "notification.dlx.exchange";

    private NotificationQueueConstants() {
    }
}
