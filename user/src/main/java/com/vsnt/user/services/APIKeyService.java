package com.vsnt.user.services;

import com.vsnt.user.entities.APIKey;
import com.vsnt.user.entities.Organisation;
import com.vsnt.user.repositories.APIKeyRepository;
import com.vsnt.user.utils.ApiKeyGenerator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class APIKeyService {

    private final APIKeyRepository apiKeyRepository;
    public APIKeyService( APIKeyRepository apiKeyRepository) {

        this.apiKeyRepository = apiKeyRepository;
    }

    public APIKey generateAPIKey(Organisation org) {

        APIKey apiKey = new APIKey();
        apiKey.setValid(true);
        apiKey.setSecret(ApiKeyGenerator.generateApiKey(32));
        apiKey.setCreatedAt(Timestamp.from(Instant.now()));

        apiKey.setOrganisation(org);
        return apiKeyRepository.save(apiKey);
    }

    public List<APIKey> listAPIKeys(Organisation organisation) {
        return apiKeyRepository.findAllByOrganisation_IdOrderByCreatedAtDesc(organisation.getId());
    }

    public void revokeAPIKey(Organisation organisation, UUID accessKey) {
        APIKey apiKey = apiKeyRepository.findByAccessKeyAndOrganisation_Id(accessKey, organisation.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "API credential not found"));
        apiKey.setValid(false);
        // Revoked secret material is no longer needed for validation.
        apiKey.setSecret(null);
        apiKeyRepository.save(apiKey);
    }
    private APIKey findByAccessKey(UUID accessKey) {
        return apiKeyRepository.findByAccessKey(accessKey).orElse(null);
    }
    public APIKey findByAccessKeyAndSecret(UUID accessKey,String secret) {
        APIKey apiKey = apiKeyRepository.findByAccessKey(accessKey).orElse(null);
        if(apiKey == null){
            return null;
        }
        if(!apiKey.isValid() || secret == null || apiKey.getSecret() == null || !secret.equals(apiKey.getSecret())){
           return null;
        }
        return apiKey;
    }

}
