package com.vsnt.common_lib.dtos.notifications;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class EmailOtpNotificationJob {
    private String recipientEmail;
    private String otp;
    private int expiresInMinutes;
}
