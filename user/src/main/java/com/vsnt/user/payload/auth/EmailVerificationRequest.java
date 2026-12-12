package com.vsnt.user.payload.auth;

import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
public class EmailVerificationRequest {
    private String email;
    private String otp;
}
