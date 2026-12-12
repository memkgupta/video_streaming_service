package com.vsnt.ai_service.controllers;

import com.vsnt.ai_service.dtos.QueryRequestDTO;
import com.vsnt.ai_service.services.GatewayTenantVerifier;
import com.vsnt.ai_service.services.QueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1/query")
public class QueryController {
    private final QueryService queryService;
    private final GatewayTenantVerifier gatewayTenantVerifier;

    public QueryController(QueryService queryService, GatewayTenantVerifier gatewayTenantVerifier) {
        this.queryService = queryService;
        this.gatewayTenantVerifier = gatewayTenantVerifier;
    }
    @PostMapping
    public ResponseEntity<Map<String, Object>> query(
            @RequestBody QueryRequestDTO query,
            @RequestHeader(value = "X-Org-Id", required = false) String orgId,
            @RequestHeader(value = "X-Gateway-Auth", required = false) String gatewayAuth
    )
    {
        gatewayTenantVerifier.verify(gatewayAuth);
        if (query == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "query request is required");
        }
        String res = queryService.query(query.query(), query.mediaId(), orgId);
        return ResponseEntity.ok(Map.of("response",res));
    }
}
