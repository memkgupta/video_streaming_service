package com.vsnt.asset_onboarding.services;

import com.vsnt.asset_onboarding.entities.AssetAESKey;
import com.vsnt.asset_onboarding.exceptions.InternalServerError;
import com.vsnt.asset_onboarding.repositories.AssetAESKeyRepository;
import com.vsnt.asset_onboarding.utils.AESKeyGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class KeyServiceTest {

    private AssetAESKeyRepository repository;
    private AESKeyGenerator generator;
    private KeyService keyService;

    @BeforeEach
    void setUp() {
        repository = mock(AssetAESKeyRepository.class);
        generator = mock(AESKeyGenerator.class);
        keyService = new KeyService(repository, generator);
    }

    @Test
    void returnsExistingKeyWithoutGeneratingANewOne() {
        AssetAESKey existing = key("keys/6702_.key");
        when(repository.findByAssetID("6702")).thenReturn(Optional.of(existing));

        assertSame(existing, keyService.getOrCreateKey("6702"));
        verifyNoInteractions(generator);
        verify(repository, never()).save(any());
    }

    @Test
    void generatesAndPersistsKeyWhenItIsMissing() throws Exception {
        when(repository.findByAssetID("6702"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(key("keys/6702_.key")));
        when(generator.generateKey("6702")).thenReturn("keys/6702_.key");

        AssetAESKey result = keyService.getOrCreateKey("6702");

        assertEquals("keys/6702_.key", result.getKeyURL());
        ArgumentCaptor<AssetAESKey> saved = ArgumentCaptor.forClass(AssetAESKey.class);
        verify(repository).save(saved.capture());
        assertEquals("6702", saved.getValue().getAssetID());
        assertEquals("keys/6702_.key", saved.getValue().getKeyURL());
    }

    @Test
    void reportsKeyGenerationFailureAsServerError() throws Exception {
        when(repository.findByAssetID("6702")).thenReturn(Optional.empty());
        when(generator.generateKey("6702")).thenThrow(new IllegalStateException("secure bucket not reachable"));

        InternalServerError error =
                assertThrows(InternalServerError.class, () -> keyService.getOrCreateKey("6702"));

        assertTrue(error.getMessage().contains("6702"), error.getMessage());
        assertTrue(error.getCause() instanceof IllegalStateException);
        verify(repository, never()).save(any());
    }

    @Test
    void toleratesConcurrentKeyCreation() {
        AssetAESKey createdByOtherRequest = key("keys/6702_.key");
        when(repository.findByAssetID("6702"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(createdByOtherRequest));
        when(repository.save(any())).thenThrow(new DataIntegrityViolationException("duplicate asset_id"));

        assertSame(createdByOtherRequest, keyService.getOrCreateKey("6702"));
    }

    private static AssetAESKey key(String keyURL) {
        AssetAESKey key = new AssetAESKey();
        key.setAssetID("6702");
        key.setKeyURL(keyURL);
        return key;
    }
}
