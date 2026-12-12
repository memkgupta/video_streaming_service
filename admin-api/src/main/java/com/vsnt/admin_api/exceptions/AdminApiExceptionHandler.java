package com.vsnt.admin_api.exceptions;

import com.vsnt.admin_api.config.RequestIdFilter;
import com.vsnt.admin_api.dtos.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestControllerAdvice
public class AdminApiExceptionHandler {
    @ExceptionHandler(AdminApiException.class)
    ResponseEntity<ErrorResponse> handleAdminException(AdminApiException exception, HttpServletRequest request) {
        return ResponseEntity.status(exception.getStatus()).body(new ErrorResponse(
                exception.getCode(),
                publicMessage(exception.getStatus()),
                requestId(request),
                exception.isRetryable(),
                Map.of()
        ));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorResponse> handleInvalidInput(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(new ErrorResponse(
                "invalid_request", "The request is invalid", requestId(request), false, Map.of()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> handleUnreadableInput(HttpServletRequest request) {
        return new ResponseEntity<>(new ErrorResponse(
                "invalid_request", "The request is invalid", requestId(request), false, Map.of()),
                HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ErrorResponse> handleStatusException(ResponseStatusException exception,
                                                        HttpServletRequest request) {
        int status = exception.getStatusCode().value();
        String code = status == 401 ? "unauthorized" : status == 404 ? "not_found" : "invalid_request";
        String message = status == 401 ? "Valid playback credentials are required"
                : status == 404 ? "The requested playback asset was not found" : "The request is invalid";
        return ResponseEntity.status(status).body(new ErrorResponse(
                code, message, requestId(request), false, Map.of()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> handleUnexpected(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(new ErrorResponse(
                "internal_error", "The request could not be completed", requestId(request), false, Map.of()));
    }

    private static String requestId(HttpServletRequest request) {
        Object requestId = request.getAttribute(RequestIdFilter.ATTRIBUTE);
        return requestId == null ? null : requestId.toString();
    }

    private static String publicMessage(int status) {
        if (status == 404) return "The requested resource was not found";
        if (status == 400) return "The request is invalid";
        if (status == 401) return "A valid user session is required";
        if (status == 403) return "The operation is not permitted";
        if (status == 409) return "The request conflicts with current state";
        if (status == 429) return "Too many requests";
        if (status == 503 || status == 502 || status == 504) return "A required service is temporarily unavailable";
        return "The request could not be completed";
    }
}
