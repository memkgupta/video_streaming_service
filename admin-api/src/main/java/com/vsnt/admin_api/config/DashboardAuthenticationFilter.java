package com.vsnt.admin_api.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsnt.admin_api.dtos.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class DashboardAuthenticationFilter extends OncePerRequestFilter {
    public static final String USER_ID_ATTRIBUTE = DashboardAuthenticationFilter.class.getName() + ".userId";

    private final JwtUserTokenVerifier tokenVerifier;
    private final ObjectMapper objectMapper;

    public DashboardAuthenticationFilter(JwtUserTokenVerifier tokenVerifier, ObjectMapper objectMapper) {
        this.tokenVerifier = tokenVerifier;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/v1/")
                || path.equals("/v1/telemetry/playback")
                || path.startsWith("/v3/api-docs")
                || path.startsWith("/swagger-ui")
                || path.equals("/swagger-ui.html")
                || path.startsWith("/actuator/")
                || path.equals("/error");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestId = (String) request.getAttribute(RequestIdFilter.ATTRIBUTE);
        try {
            String userId = tokenVerifier.verifyAndGetSubject(request.getHeader("Authorization"));
            request.setAttribute(USER_ID_ATTRIBUTE, userId);
            filterChain.doFilter(request, response);
        } catch (JwtUserTokenVerifier.InvalidUserTokenException e) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(), new ErrorResponse(
                    "unauthorized",
                    "A valid user session is required",
                    requestId,
                    false,
                    Map.of()
            ));
        }
    }
}
