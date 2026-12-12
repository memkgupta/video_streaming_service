package com.vsnt.user.services;

import com.vsnt.user.entities.User;
import com.vsnt.user.exceptions.BadRequestException;
import com.vsnt.user.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailVerificationServiceTest {
    private UserRepository userRepository;
    private EmailVerificationService service;
    private OtpNotificationProducer otpNotificationProducer;
    private User user;
    private BCryptPasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        otpNotificationProducer = mock(OtpNotificationProducer.class);
        passwordEncoder = new BCryptPasswordEncoder();
        service = new EmailVerificationService(
                userRepository,
                passwordEncoder,
                otpNotificationProducer);
        user = new User();
        user.setEmail("user@example.test");
        user.setEmailVerificationOtpHash(passwordEncoder.encode("123456"));
        user.setEmailVerificationOtpExpiresAt(Timestamp.from(Instant.now().plusSeconds(600)));
        user.setEmailVerificationOtpSentAt(Timestamp.from(Instant.now().minusSeconds(120)));
        when(userRepository.findByEmail(user.getEmail())).thenReturn(user);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void validCodeVerifiesAccountAndConsumesCode() {
        User verified = service.verifyOtp(user.getEmail(), "123456");

        assertTrue(verified.isEmailVerified());
        assertEquals(null, verified.getEmailVerificationOtpHash());
        assertEquals(null, verified.getEmailVerificationOtpExpiresAt());
        verify(userRepository).save(user);
    }

    @Test
    void invalidCodeIsPersistedAsAnAttempt() {
        assertThrows(BadRequestException.class, () -> service.verifyOtp(user.getEmail(), "000000"));

        assertEquals(1, user.getEmailVerificationOtpAttempts());
        verify(userRepository).save(user);
    }

    @Test
    void resendIsRateLimitedDuringCooldown() {
        user.setEmailVerificationOtpSentAt(Timestamp.from(Instant.now().minusSeconds(10)));

        assertThrows(ResponseStatusException.class, () -> service.resendOtp(user.getEmail()));
    }

    @Test
    void initialCodeIsQueuedForNotificationDelivery() {
        service.sendInitialOtp(user);

        org.mockito.ArgumentCaptor<String> otpCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(otpNotificationProducer).enqueueEmailOtp(
                org.mockito.ArgumentMatchers.eq(user.getEmail()), otpCaptor.capture(), org.mockito.ArgumentMatchers.eq(10));
        assertEquals(6, otpCaptor.getValue().length());
        assertTrue(passwordEncoder.matches(otpCaptor.getValue(), user.getEmailVerificationOtpHash()));
    }
}
