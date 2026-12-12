package com.vsnt.user.services;

import com.vsnt.user.entities.Webhook;
import com.vsnt.user.repositories.WebhookRepository;
import com.vsnt.user.dtos.requests.CreateWebhookRequest;
import com.vsnt.user.dtos.responses.WebhookResponse;
import com.vsnt.user.utils.encryption.EncryptedData;
import com.vsnt.user.utils.encryption.WebhookSecretUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class WebhookService {

    private static final Logger logger = LoggerFactory.getLogger(WebhookService.class);

    private final WebhookRepository repository;
    private final WebhookSecretUtil secretEncryptor;
    public List<Webhook> getActiveSubscriptions(String orgId, String eventType) {
        List<Webhook> subscriptions = repository.findByOrgIdAndEventTypeAndActiveTrue(orgId, eventType);
        logger.debug("Found {} active webhook subscriptions", subscriptions.size());
        return subscriptions;
    }

    public WebhookResponse create(CreateWebhookRequest request) {
        logger.debug("Creating webhook subscription");
        try {
            String secret = secretEncryptor.generateSecret();
            EncryptedData encryptedData = secretEncryptor.encrypt(secret);
            Webhook webhook = new Webhook();
            webhook.setOrgId(request.getOrgId());
            webhook.setCreatedAt(Instant.now());
            webhook.setIv(encryptedData.getIv());
            webhook.setEncrypted_secret(encryptedData.getCiphertext());
            webhook.setCallbackUrl(request.getCallbackUrl());
            webhook.setEventType(request.getEventType());
            webhook.setActive(true);
            webhook = repository.save(webhook);
            logger.info("Created webhook subscription");
           return WebhookResponse.builder()
                    .id(webhook.getId())
                    .eventType(webhook.getEventType())
                    .secret(secretEncryptor.decrypt(webhook.getIv(), webhook.getEncrypted_secret()))
                    .build();
        } catch (Exception e) {
            logger.error("Failed to create webhook subscription", e);
           throw new RuntimeException(e);
        }

    }
    public Webhook getSubscription(String subscriptionId) {
        Webhook webhook = repository.findById(subscriptionId).orElse(null);
        logger.debug("Webhook subscription lookup {}", webhook == null ? "not found" : "completed");
        return webhook;
    }
    public WebhookResponse updateSubscription(CreateWebhookRequest request , Webhook webhook) {
        logger.debug("Updating webhook subscription");
        if(!Objects.equals(webhook.getEventType(), request.getEventType())){
            webhook.setEventType(request.getEventType());
        }
        if(!Objects.equals(webhook.getCallbackUrl(), request.getCallbackUrl())){
            webhook.setCallbackUrl(request.getCallbackUrl());
        }

        repository.save(webhook);
        logger.info("Updated webhook subscription");
        return WebhookResponse.builder()
                .id(webhook.getId())
                .eventType(webhook.getEventType())
                .active(webhook.isActive())
                .callbackUrl(webhook.getCallbackUrl())
                .createdAt(webhook.getCreatedAt())
                .build();
    }
    public void deleteSubscription(String subscriptionId)
    {
        try {
            repository.deleteById(subscriptionId);
            logger.info("Deleted webhook subscription");
        }
        catch (Exception e) {
            logger.error("Failed to delete webhook subscription", e);
            throw new RuntimeException(e);
        }
    }
    public Page<Webhook> getSubscriptions(Pageable pageable , Specification<Webhook> subscriptionSpecification)
    {
            Page<Webhook> subscriptions = repository.findAll(subscriptionSpecification,pageable);
            logger.debug("Loaded {} webhook subscriptions (page {}, total {})", subscriptions.getNumberOfElements(), pageable.getPageNumber(), subscriptions.getTotalElements());
            return subscriptions;
    }

}
