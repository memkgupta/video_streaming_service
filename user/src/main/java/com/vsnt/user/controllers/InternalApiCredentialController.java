package com.vsnt.user.controllers;

import com.vsnt.user.dtos.responses.APIKeyResponseDTO;
import com.vsnt.user.dtos.responses.APIKeySummaryDTO;
import com.vsnt.user.entities.APIKey;
import com.vsnt.user.entities.Organisation;
import com.vsnt.user.services.APIKeyService;
import com.vsnt.user.services.OrganisationService;
import com.vsnt.user.services.UserSessionIdentityService;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/**
 * Private management backend used by admin-api. Public management endpoints
 * live on admin-api; this controller keeps the user-owned persistence and
 * organisation scoping behind the service boundary.
 */
@RestController
@RequestMapping("/internal/v1/api-credentials")
@SecurityRequirement(name = "bearerAuth")
@Hidden
public class InternalApiCredentialController {
    private final APIKeyService apiKeyService;
    private final OrganisationService organisationService;
    private final UserSessionIdentityService identityService;

    public InternalApiCredentialController(APIKeyService apiKeyService,
                                           OrganisationService organisationService,
                                           UserSessionIdentityService identityService) {
        this.apiKeyService = apiKeyService;
        this.organisationService = organisationService;
        this.identityService = identityService;
    }

    @PostMapping
    public ResponseEntity<APIKeyResponseDTO> generateAPIKey(
            @RequestHeader("Authorization") String authorization) {
        Organisation organisation = getCurrentOrganisation(authorization);
        APIKey apiKey = apiKeyService.generateAPIKey(organisation);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Pragma", "no-cache")
                .body(APIKeyResponseDTO.builder()
                        .accessKey(apiKey.getAccessKey().toString())
                        .secretKey(apiKey.getSecret())
                        .build());
    }

    @GetMapping
    public ResponseEntity<List<APIKeySummaryDTO>> listAPIKeys(
            @RequestHeader("Authorization") String authorization) {
        Organisation organisation = getCurrentOrganisation(authorization);
        List<APIKeySummaryDTO> keys = apiKeyService.listAPIKeys(organisation).stream()
                .map(key -> new APIKeySummaryDTO(
                        key.getAccessKey(),
                        key.isValid(),
                        key.getCreatedAt() == null ? null : key.getCreatedAt().toInstant()))
                .toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(keys);
    }

    @DeleteMapping("/{accessKey}")
    public ResponseEntity<Void> revokeAPIKey(@PathVariable UUID accessKey,
                                             @RequestHeader("Authorization") String authorization) {
        Organisation organisation = getCurrentOrganisation(authorization);
        apiKeyService.revokeAPIKey(organisation, accessKey);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private Organisation getCurrentOrganisation(String authorization) {
        String userId = identityService.requireUserId(authorization);
        Organisation organisation = organisationService.findByAdmin(userId);
        if (organisation == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organisation Not Found");
        }
        return organisation;
    }
}
