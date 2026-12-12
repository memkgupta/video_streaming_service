package com.vsnt.user.services;

import com.vsnt.user.entities.User;
import com.vsnt.user.exceptions.BadRequestException;
import com.vsnt.user.repositories.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

@Service
public class EmailVerificationService {
    private static final int OTP_LENGTH = 6;
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration OTP_VALIDITY = Duration.ofMinutes(10);
    private static final Duration RESEND_INTERVAL = Duration.ofSeconds(60);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final OtpNotificationProducer otpNotificationProducer;

    public EmailVerificationService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            OtpNotificationProducer otpNotificationProducer
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.otpNotificationProducer = otpNotificationProducer;
    }

    @Transactional
    public void sendInitialOtp(User user) {
        issueOtp(user);
    }

    @Transactional
    public void resendOtp(String email) {
        User user = userRepository.findByEmail(email);
        // Do not disclose whether an email is registered or already verified.
        if (user == null || user.isEmailVerified()) {
            return;
        }

        Timestamp lastSentAt = user.getEmailVerificationOtpSentAt();
        if (lastSentAt != null && lastSentAt.toInstant().plus(RESEND_INTERVAL).isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Please wait before requesting another verification code");
        }
        issueOtp(user);
    }

    @Transactional(noRollbackFor = BadRequestException.class)
    public User verifyOtp(String email, String otp) {
        User user = userRepository.findByEmail(email);
        if (user == null) {
            throw new BadRequestException("Invalid or expired verification code");
        }
        if (user.isEmailVerified()) {
            throw new BadRequestException("Email address has already been verified");
        }

        Timestamp expiresAt = user.getEmailVerificationOtpExpiresAt();
        String otpHash = user.getEmailVerificationOtpHash();
        if (otpHash == null || expiresAt == null || expiresAt.toInstant().isBefore(Instant.now())
                || user.getEmailVerificationOtpAttempts() >= MAX_ATTEMPTS) {
            throw new BadRequestException("Invalid or expired verification code");
        }

        if (otp == null || !passwordEncoder.matches(otp, otpHash)) {
            int attempts = user.getEmailVerificationOtpAttempts() + 1;
            user.setEmailVerificationOtpAttempts(attempts);
            if (attempts >= MAX_ATTEMPTS) {
                user.setEmailVerificationOtpHash(null);
                user.setEmailVerificationOtpExpiresAt(null);
                user.setEmailVerificationOtpAttempts(0);
            }
            userRepository.save(user);
            throw new BadRequestException("Invalid or expired verification code");
        }

        user.setEmailVerified(true);
        clearOtp(user);
        return userRepository.save(user);
    }

    private void issueOtp(User user) {
        String otp = String.format("%0" + OTP_LENGTH + "d", RANDOM.nextInt(1_000_000));
        Instant now = Instant.now();
        user.setEmailVerificationOtpHash(passwordEncoder.encode(otp));
        user.setEmailVerificationOtpExpiresAt(Timestamp.from(now.plus(OTP_VALIDITY)));
        user.setEmailVerificationOtpSentAt(Timestamp.from(now));
        user.setEmailVerificationOtpAttempts(0);
        userRepository.save(user);
        otpNotificationProducer.enqueueEmailOtp(user.getEmail(), otp, (int) OTP_VALIDITY.toMinutes());
    }

    private void clearOtp(User user) {
        user.setEmailVerificationOtpHash(null);
        user.setEmailVerificationOtpExpiresAt(null);
        user.setEmailVerificationOtpSentAt(null);
        user.setEmailVerificationOtpAttempts(0);
    }
}
