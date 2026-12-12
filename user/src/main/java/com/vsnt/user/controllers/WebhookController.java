package com.vsnt.user.controllers;

import com.vsnt.common_lib.dtos.response.PageResponseDTO;
import com.vsnt.common_lib.security.WebhookCallbackUrlPolicy;
import com.vsnt.common_lib.security.WebhookEventTypes;
import com.vsnt.user.dtos.requests.CreateWebhookRequest;
import com.vsnt.user.dtos.responses.WebhookResponse;
import com.vsnt.user.entities.Organisation;
import com.vsnt.user.entities.Webhook;
import com.vsnt.user.exceptions.BadRequestException;
import com.vsnt.user.services.OrganisationService;
import com.vsnt.user.services.UserSessionIdentityService;
import com.vsnt.user.services.WebhookService;
import com.vsnt.user.utils.encryption.WebhookSecretUtil;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.PageRequest;

import java.util.List;

@RestController
@RequestMapping("/internal/v1/webhooks")
@Hidden
public class WebhookController {
    private static final Logger logger = LoggerFactory.getLogger(WebhookController.class);
    private final WebhookService webhookService;
    private final OrganisationService organisationService;
    private final WebhookSecretUtil webhookSecretUtil;
    private final UserSessionIdentityService identityService;
    private final WebhookCallbackUrlPolicy callbackUrlPolicy;
    public WebhookController(WebhookService webhookService, OrganisationService organisationService,
                             WebhookSecretUtil webhookSecretUtil, UserSessionIdentityService identityService,
                             WebhookCallbackUrlPolicy callbackUrlPolicy) {
        this.webhookService = webhookService;
        this.organisationService = organisationService;
        this.webhookSecretUtil = webhookSecretUtil;
        this.identityService = identityService;
        this.callbackUrlPolicy = callbackUrlPolicy;
    }

    @PostMapping("/register")
    public ResponseEntity<WebhookResponse> register(@RequestBody CreateWebhookRequest request, @RequestHeader("Authorization") String authorization)
    {
            if (request == null) {
                throw new BadRequestException("Invalid webhook request");
            }
            String userId = identityService.requireUserId(authorization);
            Organisation org = organisationService.findByAdmin(userId);
            if(org==null)
            {
                logger.warn("Webhook registration rejected: no organisation found");
                throw new BadRequestException("Organisation Not Found");
            }
            validateEventType(request.getEventType());
            request.setEventType(request.getEventType().trim());
            request.setCallbackUrl(validateCallbackUrl(request.getCallbackUrl()));
            logger.info("Webhook registration requested for event type {}", request.getEventType());
            request.setOrgId(org.getId().toString());
            WebhookResponse subscription = webhookService.create(request);
            logger.info("Webhook subscription registered for event type {}", request.getEventType());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Pragma", "no-cache").body(
                subscription
            );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable String id ,  @RequestHeader("Authorization") String authorization )
    {
            String userId = identityService.requireUserId(authorization);
            logger.info("Webhook deletion requested");
            Organisation org = organisationService.findByAdmin(userId);
            if(org==null)
            {
                logger.warn("Webhook deletion rejected: no organisation found");
                throw new BadRequestException("Organisation Not Found");
            }
            String orgId = org.getId().toString();
            Webhook webhook = webhookService.getSubscription(id);
            if(webhook == null || !webhook.getOrgId().equals(orgId))
            {
                logger.warn("Webhook deletion not found or unauthorized");
                return ResponseEntity.notFound().cacheControl(CacheControl.noStore()).build();
            }
            webhookService.deleteSubscription(id);
            logger.info("Webhook subscription deleted");
            return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();

    }

    @PutMapping("/{id}")
    public ResponseEntity<WebhookResponse> update(@PathVariable String id, @RequestBody CreateWebhookRequest request , @RequestHeader("Authorization") String authorization )
    {
        String userId = identityService.requireUserId(authorization);
        logger.info("Webhook update requested");
        Organisation org = organisationService.findByAdmin(userId);
        if(org==null)
        {
            logger.warn("Webhook update rejected: no organisation found");
            throw new BadRequestException("Organisation Not Found");
        }
        String orgId = org.getId().toString();
            Webhook webhook = webhookService.getSubscription(id);
            if(webhook == null || !webhook.getOrgId().equals(orgId))
            {
                logger.warn("Webhook update not found or unauthorized");
                return ResponseEntity.notFound().cacheControl(CacheControl.noStore()).build();
            }
            if (request == null) {
                throw new BadRequestException("Invalid webhook request");
            }
            validateEventType(request.getEventType());
            request.setEventType(request.getEventType().trim());
            request.setCallbackUrl(validateCallbackUrl(request.getCallbackUrl()));
            WebhookResponse response = webhookService.updateSubscription(request, webhook);
            logger.info("Webhook subscription updated");
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);


    }

    private static void validateEventType(String eventType) {
        if (eventType == null || eventType.isBlank() || eventType.length() > 100
                || !WebhookEventTypes.isSupported(eventType.trim())) {
            throw new BadRequestException("Unsupported webhook event type");
        }
    }

    private String validateCallbackUrl(String callbackUrl) {
        try {
            return callbackUrlPolicy.validateAndResolve(callbackUrl).uri().toASCIIString();
        } catch (WebhookCallbackUrlPolicy.CallbackUrlRejectedException e) {
            throw new BadRequestException(e.getMessage());
        }
    }

    @GetMapping
    public ResponseEntity<PageResponseDTO<WebhookResponse>> getWebhooks(@RequestParam(value = "page",defaultValue = "0") int page ,
                                                                             @RequestParam(value = "limit",defaultValue = "10") int limit,
                                                                             @RequestHeader("Authorization") String authorization
                                                                                   )
    {
        String userId = identityService.requireUserId(authorization);
        if (page < 0 || limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination parameters");
        }
        logger.info("Webhook subscriptions listed (page {}, limit {})", page, limit);
        Organisation org = organisationService.findByAdmin(userId);
        if(org==null)
        {
            logger.warn("Webhook listing rejected: no organisation found");
            throw new BadRequestException("Organisation Not Found");
        }
        String orgId = org.getId().toString();
        Pageable pageable = PageRequest.of(page, limit,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        Page<Webhook> subscriptions = webhookService.getSubscriptions(pageable, Specification.where(
                ((root, query, criteriaBuilder) ->
                        criteriaBuilder.equal(root.get("orgId"), orgId))
        ));
        logger.info("Returning {} webhook subscriptions", subscriptions.getNumberOfElements());
        List<WebhookResponse> webhookResponseList = subscriptions.getContent().stream()
                .map((s)->
                        WebhookResponse.builder()
                                .callbackUrl(s.getCallbackUrl())
                                .id(s.getId())
                                .eventType(s.getEventType())
                                .active(s.isActive())
                                .createdAt(s.getCreatedAt()).build()
                ).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                PageResponseDTO.<WebhookResponse>builder()
                        .total(subscriptions.getTotalElements())
                        .hasPrevious(subscriptions.hasPrevious())
                        .hasNext(subscriptions.hasNext())
                        .data(webhookResponseList)
                        .page(subscriptions.getNumber())
                        .build()
        );
    }
    @GetMapping("/{id}")
    public ResponseEntity<WebhookResponse> getWebhook(@PathVariable String id  , @RequestHeader("Authorization") String authorization )
    {
        String userId = identityService.requireUserId(authorization);
        logger.info("Webhook subscription requested");
        Organisation org = organisationService.findByAdmin(userId);
        if(org==null)
        {
            logger.warn("Webhook lookup rejected: no organisation found");
            throw new BadRequestException("Organisation Not Found");
        }
        String orgId = org.getId().toString();
        Webhook webhook = webhookService.getSubscription(id);
        if(webhook == null || !webhook.getOrgId().equals(orgId))
        {
            logger.warn("Webhook lookup not found or unauthorized");
            return ResponseEntity.notFound().cacheControl(CacheControl.noStore()).build();
        }
        logger.info("Returning webhook subscription");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                WebhookResponse.builder()
                        .callbackUrl(webhook.getCallbackUrl())
                        .id(webhook.getId())
                        .eventType(webhook.getEventType())
                        .active(webhook.isActive())
                        .createdAt(webhook.getCreatedAt())
                        .build()
        );
    }

}
