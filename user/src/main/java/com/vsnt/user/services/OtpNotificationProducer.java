package com.vsnt.user.services;

import com.vsnt.common_lib.dtos.notifications.EmailOtpNotificationJob;
import com.vsnt.common_lib.dtos.notifications.NotificationQueueConstants;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

@Service
public class OtpNotificationProducer {
    private final RabbitTemplate rabbitTemplate;

    public OtpNotificationProducer(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public void enqueueEmailOtp(String recipientEmail, String otp, int expiresInMinutes) {
        EmailOtpNotificationJob job = new EmailOtpNotificationJob(
                recipientEmail, otp, expiresInMinutes);
        rabbitTemplate.convertAndSend(
                NotificationQueueConstants.EXCHANGE,
                NotificationQueueConstants.EMAIL_OTP_ROUTING_KEY,
                job,
                message -> {
                    message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                    return message;
                });
    }
}
