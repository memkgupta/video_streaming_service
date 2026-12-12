package com.vsnt.user.controllers;


import com.vsnt.user.payload.auth.*;
import com.vsnt.user.services.AuthService;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/v1/auth")
@Tag(name = "Authentication", description = "Endpoints for user login, registration, and token validation")
public class AuthController {
    private final AuthService authService;


    public AuthController(AuthService authService) {
        this.authService = authService;

    }

    @Operation(summary = "Login user", description = "Authenticates a user with email and password")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Login successful"),
            @ApiResponse(responseCode = "401", description = "Invalid credentials")
    })
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@RequestBody LoginRequestPayload userDTO) {
        System.out.println("Received login request ");
        System.out.println(userDTO);
        return ResponseEntity.ok(authService.login(userDTO.getEmail(), userDTO.getPassword()));
    }

    @Operation(summary = "Register user", description = "Registers a new user and creates their channel")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Registration successful"),
            @ApiResponse(responseCode = "400", description = "Invalid registration data")
    })
    @PostMapping("/register")
    public RegisterResponse register(@RequestBody RegisterRequest userDTO) {
        RegisterResponse response = authService.register(userDTO);
        return response;
    }

    @Operation(summary = "Verify email", description = "Verifies the registered email using the emailed one-time code")
    @PostMapping("/verify-email")
    public ResponseEntity<LoginResponse> verifyEmail(@RequestBody EmailVerificationRequest request) {
        return ResponseEntity.ok(authService.verifyEmail(request.getEmail(), request.getOtp()));
    }

    @Operation(summary = "Resend verification code", description = "Sends a new email verification code after the resend cooldown")
    @PostMapping("/resend-otp")
    public ResponseEntity<?> resendOtp(@RequestBody ResendOtpRequest request) {
        authService.resendVerificationOtp(request.getEmail());
        return ResponseEntity.ok(java.util.Map.of(
                "message", "If the account is pending verification, a code has been sent"));
    }

}
