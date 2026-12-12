package com.vsnt.user.controllers;

import com.vsnt.user.dtos.responses.OrganisationSummaryDTO;
import com.vsnt.user.dtos.organisation.OrganisationDTO;
import com.vsnt.user.entities.Organisation;
import com.vsnt.user.services.OrganisationService;
import com.vsnt.user.services.UserSessionIdentityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import org.springframework.http.HttpStatus;

@Tag(name = "Organisation",
description = """
        Endpoints for managing organisation
        """)
@RestController
@RequestMapping("/v1/organisation")
public class OrganisationController {
    private final OrganisationService organisationService;
    private final UserSessionIdentityService identityService;
    public OrganisationController(OrganisationService organisationService,
                                  UserSessionIdentityService identityService) {
        this.organisationService = organisationService;
        this.identityService = identityService;
    }
    @GetMapping("/me")
    public ResponseEntity<OrganisationSummaryDTO> getMyOrganisation(
            @RequestHeader("Authorization") String authorization) {
        String userId = identityService.requireUserId(authorization);
        Organisation organisation = organisationService.findOrCreateByAdmin(userId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new OrganisationSummaryDTO(organisation.getId(), organisation.getName(),
                        organisation.getCreatedAt(), organisation.getUpdatedAt()));
    }

    @SecurityRequirement(name = "bearerAuth")
    @Operation(
            summary = "Create organisation"
    )
    @PostMapping
    public ResponseEntity<OrganisationDTO> createOrganisation(@RequestBody OrganisationDTO organisationDTO,
                                                               @RequestHeader("Authorization") String authorization) {
        String userId = identityService.requireUserId(authorization);
        if(organisationService.findByAdmin(userId)!=null)
        {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Organisation Already Exists");
        }
        Organisation organisation = organisationService.createOrganisation(
                organisationDTO.getName(),userId
        );
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(OrganisationDTO.builder()
                .adminId(organisation.getAdmin().getId())
                .id(organisation.getId())
                .name(organisation.getName())
                .createdAt(organisation.getCreatedAt())
                .updatedAt(organisation.getUpdatedAt())
                .build());
    }

}
