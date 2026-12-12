package com.vsnt.user.services;

import com.vsnt.user.entities.APIKey;
import com.vsnt.user.entities.Organisation;
import com.vsnt.user.repositories.APIKeyRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class APIKeyServiceTest {
    @Mock
    private APIKeyRepository repository;

    @InjectMocks
    private APIKeyService service;

    @Test
    void revokedCredentialCannotAuthenticateAndItsSecretIsCleared() {
        UUID organizationId = UUID.randomUUID();
        UUID accessKey = UUID.randomUUID();
        Organisation organization = new Organisation();
        organization.setId(organizationId);
        APIKey key = new APIKey();
        key.setAccessKey(accessKey);
        key.setOrganisation(organization);
        key.setValid(true);
        key.setSecret("one-time-secret");
        when(repository.findByAccessKeyAndOrganisation_Id(accessKey, organizationId)).thenReturn(Optional.of(key));

        service.revokeAPIKey(organization, accessKey);

        assertFalse(key.isValid());
        assertNull(key.getSecret());
        verify(repository).save(key);
        when(repository.findByAccessKey(accessKey)).thenReturn(Optional.of(key));
        assertNull(service.findByAccessKeyAndSecret(accessKey, "one-time-secret"));
    }

    @Test
    void credentialValidationRejectsInactiveKeyEvenIfSecretMatches() {
        UUID accessKey = UUID.randomUUID();
        APIKey key = new APIKey();
        key.setValid(false);
        key.setSecret("old-secret");
        when(repository.findByAccessKey(accessKey)).thenReturn(Optional.of(key));

        assertNull(service.findByAccessKeyAndSecret(accessKey, "old-secret"));
    }

    @Test
    void revokeIsScopedToOrganization() {
        Organisation organization = new Organisation();
        UUID organizationId = UUID.randomUUID();
        organization.setId(organizationId);
        UUID accessKey = UUID.randomUUID();
        when(repository.findByAccessKeyAndOrganisation_Id(accessKey, organizationId)).thenReturn(Optional.empty());

        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.revokeAPIKey(organization, accessKey));
        verify(repository).findByAccessKeyAndOrganisation_Id(accessKey, organizationId);
    }
}
