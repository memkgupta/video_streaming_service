package com.vsnt.user.services;


import com.vsnt.user.entities.User;
import com.vsnt.user.exceptions.BadCredentialsException;
import com.vsnt.user.exceptions.BadRequestException;
import com.vsnt.user.exceptions.UserAlreadyExistsException;
import com.vsnt.user.payload.Token.TokenResponse;
import com.vsnt.user.payload.auth.LoginResponse;
import com.vsnt.user.payload.auth.RegisterRequest;
import com.vsnt.user.payload.auth.RegisterResponse;
import com.vsnt.user.payload.auth.UserDTO;
import com.vsnt.user.repositories.TokenRepository;
import com.vsnt.user.repositories.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final PasswordEncoder bCryptPasswordEncoder;
    private final JWTService jwtService;
    private final TokenService tokenService;
    private final UserRepository userRepository;
    private final TokenRepository tokenRepository;
    private final EmailVerificationService emailVerificationService;
    private final OrganisationService organisationService;

    @Transactional
    public RegisterResponse register(RegisterRequest userDTO) {


            User userAlreadyExists = userRepository.findByEmail(userDTO.getEmail());
            if (userAlreadyExists != null) {
                throw new UserAlreadyExistsException(userDTO.getEmail());
            }
            User user = new User();
            user.setPassword(bCryptPasswordEncoder.encode(userDTO.getPassword()));
            user.setEmail(userDTO.getEmail());
            user.setUsername(userDTO.getUsername());
            user.setCreatedAt(new Timestamp(System.currentTimeMillis()));

            user = userRepository.save(user);
            organisationService.createOrganisation(user.getUsername(), user.getId());
            emailVerificationService.sendInitialOtp(user);
            UserDTO resUserDTO = new UserDTO();
            resUserDTO.setEmail(userDTO.getEmail());
            resUserDTO.setUsername(userDTO.getUsername());
            resUserDTO.setName(userDTO.getUsername());
            resUserDTO.setId(user.getId());
            resUserDTO.setCreatedAt(user.getCreatedAt());
            resUserDTO.setEmailVerified(user.isEmailVerified());
            RegisterResponse response = new RegisterResponse();
            response.setUser(resUserDTO);
            response.setEmailVerificationRequired(true);
            response.setMessage("A verification code has been sent to your email address");
            return response;
        }



    public LoginResponse login(String email, String password) {

            User user = userRepository.findByEmail(email);
            if (user == null) {
                throw new BadCredentialsException("Bad credentials");
            }

            if (!bCryptPasswordEncoder.matches(password, user.getPassword())) {

                throw new BadCredentialsException("Bad credentials");
            }
            if (!user.isEmailVerified()) {
                throw new BadRequestException("Please verify your email before signing in");
            }
            String accessToken = jwtService.generateToken(user.getId());
            String refreshToken = tokenService.generateToken(user);
            UserDTO userDTO = new UserDTO();
            userDTO.setEmail(user.getEmail());
            userDTO.setUsername(user.getUsername());
            userDTO.setId(user.getId());
            userDTO.setCreatedAt(user.getCreatedAt());
            userDTO.setEmailVerified(user.isEmailVerified());
            LoginResponse response  =new LoginResponse();
            response.setUser(userDTO);
            response.setTokens(TokenResponse.builder()
                            .accessToken(accessToken)
                            .refreshToken(refreshToken)
                    .build());
            return response;


    }

    public LoginResponse verifyEmail(String email, String otp) {
        User user = emailVerificationService.verifyOtp(email, otp);
        return createLoginResponse(user);
    }

    public void resendVerificationOtp(String email) {
        emailVerificationService.resendOtp(email);
    }

    private LoginResponse createLoginResponse(User user) {
        String accessToken = jwtService.generateToken(user.getId());
        String refreshToken = tokenService.generateToken(user);
        UserDTO userDTO = user.userDTO();
        userDTO.setCreatedAt(user.getCreatedAt());
        LoginResponse response = new LoginResponse();
        response.setUser(userDTO);
        response.setTokens(TokenResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .build());
        return response;
    }



}
