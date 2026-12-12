package com.q4labs.event_service.workers;

import com.vsnt.common_lib.dtos.notifications.EmailOtpNotificationJob;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailOtpNotificationWorkerTest {

    @Test
    void sendsOtpMailFromQueuedNotificationJob() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        EmailOtpNotificationWorker worker = new EmailOtpNotificationWorker(mailSender, "no-reply@example.test");

        worker.consume(new EmailOtpNotificationJob("person@example.test", "123456", 10));

        verify(mailSender).send(message);
    }
}
