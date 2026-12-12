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

/** Accepts organization context only when it was signed by the API gateway. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class DashboardOrganizationContextFilter extends OncePerRequestFilter {
    public static final String ORGANIZATION_ID_ATTRIBUTE =
            DashboardOrganizationContextFilter.class.getName() + ".organizationId";
    private static final String DASHBOARD_STATS_PATH = "/v1/dashboard/quick-stats";

    private final AdminOrganizationContextVerifier verifier;
    private final ObjectMapper objectMapper;

    public DashboardOrganizationContextFilter(AdminOrganizationContextVerifier verifier,
                                              ObjectMapper objectMapper) {
        this.verifier = verifier;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"GET".equals(request.getMethod()) || !DASHBOARD_STATS_PATH.equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String authenticatedUserId = (String) request.getAttribute(DashboardAuthenticationFilter.USER_ID_ATTRIBUTE);
        try {
            String organizationId = verifier.verifyAndGetOrganizationId(
                    authenticatedUserId,
                    request.getHeader("X-Org-User-Id"),
                    request.getHeader("X-Org-Id"),
                    request.getHeader("X-Org-Timestamp"),
                    request.getHeader("X-Org-Signature"));
            request.setAttribute(ORGANIZATION_ID_ATTRIBUTE, organizationId);
            filterChain.doFilter(request, response);
        } catch (AdminOrganizationContextVerifier.InvalidOrganizationContextException e) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(), new ErrorResponse(
                    "organization_context_invalid",
                    "A trusted organization context is required",
                    (String) request.getAttribute(RequestIdFilter.ATTRIBUTE),
                    false,
                    Map.of()
            ));
        }
    }
}
