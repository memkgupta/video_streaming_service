package com.vsnt.user.services;

import com.vsnt.user.entities.Token;
import com.vsnt.user.entities.User;
import com.vsnt.user.exceptions.BadRequestException;
import com.vsnt.user.repositories.TokenRepository;
import io.jsonwebtoken.JwtException;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;

@Service
public class TokenService {
    private final TokenRepository tokenRepository;
    private final JWTService jwtService;
    public TokenService(TokenRepository tokenRepository, JWTService jwtService) {
        this.tokenRepository = tokenRepository;
        this.jwtService = jwtService;
    }
//    public boolean isTokenValid
    public String refreshToken(String token){

       Token t= tokenRepository.findByToken(token);

       if(t==null){
           throw new BadRequestException("Token not found");
       }
       if(t.getExpires().before(new Date(Instant.now().toEpochMilli()))){
             throw new BadRequestException("Token is expired");
         }
         if (!t.getUser().isEmailVerified()) {
             throw new BadRequestException("Please verify your email before signing in");
         }

        try {
            if (!jwtService.isRefreshToken(token) || jwtService.isTokenExpired(token)) {
                throw new BadRequestException("Token is invalid");
            }
        } catch (JwtException e) {
            throw new BadRequestException("Token is invalid");
        }

            return jwtService.generateToken(t.getUser().getId());


    }

    public String generateToken(User user) {
        String token = jwtService.generateRefreshToken(user.getId());
        Token t= new Token();
        t.setUser(user);
        t.setToken(token);
        t.setExpires(new Timestamp(System.currentTimeMillis()+1000*60*60*24));
        t.setCreated(new Timestamp(System.currentTimeMillis()));
        t.setUser(user);
        return tokenRepository.save(t).getToken();
    }
}
