package com.q4labs.event_service.workers;

import com.q4labs.event_service.config.RabbitMQConstants;
import com.vsnt.common_lib.dtos.notifications.EmailOtpNotificationJob;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

@Component
public class EmailOtpNotificationWorker {
    private static final Logger logger = LoggerFactory.getLogger(EmailOtpNotificationWorker.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;

    public EmailOtpNotificationWorker(
            JavaMailSender mailSender,
            @Value("${app.email.from:no-reply@vsnt.com}") String fromAddress
    ) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @RabbitListener(queues = RabbitMQConstants.EMAIL_OTP_QUEUE,
            containerFactory = "rabbitListenerContainerFactory")
    public void consume(EmailOtpNotificationJob job) {
        sendOtpEmail(job);
        // Never log the OTP or message payload.
        logger.info("Email verification notification sent");
    }

    @RabbitListener(queues = RabbitMQConstants.EMAIL_OTP_DLQ,
            containerFactory = "rabbitListenerContainerFactory")
    public void consumeDeadLetter(EmailOtpNotificationJob job) {
        // Acknowledge terminal failures without logging the recipient or OTP.
        logger.error("Email verification notification exhausted delivery retries");
    }

    private void sendOtpEmail(EmailOtpNotificationJob job) {
        if (job == null || job.getRecipientEmail() == null || job.getRecipientEmail().isBlank()
                || job.getOtp() == null || job.getOtp().isBlank()) {
            throw new IllegalArgumentException("Email verification notification is incomplete");
        }

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(fromAddress);
            helper.setTo(job.getRecipientEmail());
            helper.setSubject("Verify your VSNT account");
            helper.setText("Your verification code is " + job.getOtp()
                    + ". It expires in " + job.getExpiresInMinutes() + " minutes.", false);
            mailSender.send(message);
        } catch (MessagingException | MailException ex) {
            // Keep mail server errors and recipient details out of the logs.
            throw new IllegalStateException("Email verification notification delivery failed", ex);
        }
    }
}
