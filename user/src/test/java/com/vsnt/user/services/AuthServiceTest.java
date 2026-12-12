package com.vsnt.user.services;

import com.vsnt.user.entities.User;
import com.vsnt.user.exceptions.BadCredentialsException;
import com.vsnt.user.payload.auth.RegisterRequest;
import com.vsnt.user.repositories.TokenRepository;
import com.vsnt.user.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuthServiceTest {
    private PasswordEncoder passwordEncoder;
    private JWTService jwtService;
    private TokenService tokenService;
    private UserRepository userRepository;
    private TokenRepository tokenRepository;
    private EmailVerificationService emailVerificationService;
    private OrganisationService organisationService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = mock(PasswordEncoder.class);
        jwtService = mock(JWTService.class);
        tokenService = mock(TokenService.class);
        userRepository = mock(UserRepository.class);
        tokenRepository = mock(TokenRepository.class);
        emailVerificationService = mock(EmailVerificationService.class);
        organisationService = mock(OrganisationService.class);
        authService = new AuthService(passwordEncoder, jwtService, tokenService, userRepository,
                tokenRepository, emailVerificationService, organisationService);
    }

    @Test
    void registrationCreatesOrganizationWithNewUserAsAdmin() {
        String email = "new-user@example.invalid";
        String username = "new-user";
        User savedUser = new User();
        savedUser.setId("user-123");
        savedUser.setUsername(username);
        savedUser.setEmail(email);

        when(userRepository.findByEmail(email)).thenReturn(null);
        when(passwordEncoder.encode("password")).thenReturn("encoded-password");
        when(userRepository.save(any(User.class))).thenReturn(savedUser);

        authService.register(new RegisterRequest(username, email, "password"));

        verify(organisationService).createOrganisation(username, "user-123");
        verify(emailVerificationService).sendInitialOtp(savedUser);
    }

    @Test
    void loginForUnknownEmailReturnsGenericUnauthorizedCredentialsError() {
        String email = "api-test-nonexistent@example.invalid";
        when(userRepository.findByEmail(email)).thenReturn(null);

        BadCredentialsException exception = assertThrows(BadCredentialsException.class,
                () -> authService.login(email, "not-a-real-password"));

        assertEquals("Bad credentials", exception.getMessage());
        verify(userRepository).findByEmail(email);
        verifyNoInteractions(passwordEncoder, jwtService, tokenService, tokenRepository,
                organisationService,
                emailVerificationService);
    }
}
