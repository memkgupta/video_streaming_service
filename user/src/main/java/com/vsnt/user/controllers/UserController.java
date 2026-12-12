package com.vsnt.user.controllers;

import com.vsnt.user.entities.User;
import com.vsnt.user.exceptions.APIException;
import com.vsnt.user.exceptions.BadRequestException;
import com.vsnt.user.exceptions.UserNotFoundException;
import com.vsnt.user.payload.ResetPasswordDTO;

import com.vsnt.user.payload.SimpleAPIResponse;
import com.vsnt.user.payload.auth.UserDTO;
import com.vsnt.user.services.JWTService;
import com.vsnt.user.services.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;

import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/v1/user")
public class UserController {

    private final UserService userService;
    private final JWTService jwtService;


    public UserController(UserService userService, JWTService jwtService) {
        this.userService = userService;
        this.jwtService = jwtService;


    }

    @GetMapping("/me")
    public ResponseEntity<UserDTO> getCurrentUser(HttpServletRequest request) {
        String userId = request.getHeader("X-USER-ID");
        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A valid user session is required");
        }
        User user = userService.getUserDetails(userId);
        if (user == null) {
            throw new UserNotFoundException(userId);
        }
        if (!user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Email verification is required");
        }
        return ResponseEntity.ok(user.userDTO());
    }

    @GetMapping("/all")
    public ResponseEntity<List<UserDTO>> getAllUsers(@RequestParam("ids") List<String> ids) {
        List<User> users = userService.getAllUser(ids);
        return ResponseEntity.ok(users.stream().map(User::userDTO).toList());
    }

    @GetMapping("/{id}")
    public UserDTO getUserDetails(@PathVariable String id) throws UserNotFoundException {
        User user = userService.getUserDetails(id);
        if(user == null){
            throw new UserNotFoundException(id);
        }
        return user.userDTO();
    }

    @PatchMapping("/{id}")
    public UserDTO updateUser(@PathVariable String id, @RequestBody UserDTO userDTO) throws UserNotFoundException {
        System.out.println(userDTO);
        User user = userService.updateUser(userDTO);
        if(user == null){
            throw new UserNotFoundException(id);
        }
        return user.userDTO();
    }
    public ResponseEntity<?> forgotPassword(@RequestBody ResetPasswordDTO resetPasswordDTO){
        User user = userService.getUserByEmail(resetPasswordDTO.getUserEmail());
        if(user == null){
            throw new UserNotFoundException(resetPasswordDTO.getUserEmail());
        }
        String token = jwtService.generateToken(user.getId());
        // TODO send this token to mail id
        return ResponseEntity.ok(SimpleAPIResponse.builder().message("Reset password link has been sent to the registered mail id").build());
    }
    @PutMapping("/reset-password")
    public ResponseEntity<?> updatePassword(@RequestBody ResetPasswordDTO updatePasswordDTO, HttpServletRequest request) throws APIException {

        String token = request.getParameter("token");
        if(token == null){
            throw new BadRequestException("Missing token");
        }
        String email = jwtService.extractUserName(token);
        User user = userService.getUserByEmail(email);
       if(user==null){
           throw new UserNotFoundException(email);
       }
        if(jwtService.isTokenExpired(token))
        {
            throw new BadRequestException("Expired token");
        }
        userService.updatePassword(user.getId(),updatePasswordDTO.getNewPass());
        return ResponseEntity.noContent().build();
    }

}
