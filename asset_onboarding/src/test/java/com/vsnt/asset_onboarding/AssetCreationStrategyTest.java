package com.vsnt.asset_onboarding;

import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.exceptions.InternalServerError;
import com.vsnt.asset_onboarding.repositories.MediaRepository;
import com.vsnt.asset_onboarding.services.KeyService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class AssetCreationStrategyTest {

    private final KeyService keyService = mock(KeyService.class);
    private final MediaRepository mediaRepository = mock(MediaRepository.class);

    @Test
    void failsAssetCreationWhenTheKeyCannotBeGenerated() throws Exception {
        doThrow(new IllegalStateException("secure bucket not reachable"))
                .when(keyService).generateKey("42");

        AssetCreationStrategy<Object> strategy = new TestStrategy(keyService, true, mediaRepository);

        InternalServerError error = assertThrows(
                InternalServerError.class,
                () -> strategy.createAsset(new Media(), new Object())
        );

        assertTrue(error.getMessage().contains("42"), error.getMessage());
        assertTrue(error.getCause() instanceof IllegalStateException);
    }

    @Test
    void generatesAKeyForSecuredAssets() throws Exception {
        AssetCreationStrategy<Object> strategy = new TestStrategy(keyService, true, mediaRepository);

        Asset asset = strategy.createAsset(new Media(), new Object());

        assertEquals(42L, asset.getId());
        verify(keyService).generateKey("42");
    }

    @Test
    void doesNotGenerateAKeyForUnsecuredAssets() throws Exception {
        AssetCreationStrategy<Object> strategy = new TestStrategy(keyService, false, mediaRepository);

        Asset asset = strategy.createAsset(new Media(), new Object());

        assertEquals(42L, asset.getId());
        verify(keyService, never()).generateKey("42");    }

    private static final class TestStrategy extends AssetCreationStrategy<Object> {
        TestStrategy(KeyService keyService, boolean secured, MediaRepository mediaRepository) {
            super(keyService, secured, mediaRepository);
        }

        @Override
        protected Asset helper(Media media, Object metadata) {
            Asset asset = new Asset();
            asset.setId(42L);
            return asset;
        }
    }
}
