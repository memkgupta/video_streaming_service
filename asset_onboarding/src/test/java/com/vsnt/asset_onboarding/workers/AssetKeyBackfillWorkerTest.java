package com.vsnt.asset_onboarding.workers;

import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.repositories.AssetAESKeyRepository;
import com.vsnt.asset_onboarding.repositories.AssetRepository;
import com.vsnt.asset_onboarding.services.KeyService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AssetKeyBackfillWorkerTest {

    private final AssetRepository assetRepository = mock(AssetRepository.class);
    private final AssetAESKeyRepository keyRepository = mock(AssetAESKeyRepository.class);
    private final KeyService keyService = mock(KeyService.class);

    @Test
    void repairsOnlyInFlightAssetsWithoutAKey() {
        when(assetRepository.findByAssetTypeAndUploadStatusIn(any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(asset(1L), asset(2L), asset(3L))));
        when(keyRepository.findAllAssetIDs()).thenReturn(List.of("1"));

        worker(true).backfillMissingKeys();

        verify(keyService).getOrCreateKey("2");
        verify(keyService).getOrCreateKey("3");
        verify(keyService, never()).getOrCreateKey("1");
    }

    @Test
    void keepsGoingWhenOneAssetCannotBeRepaired() {
        when(assetRepository.findByAssetTypeAndUploadStatusIn(any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(asset(1L), asset(2L))));
        when(keyRepository.findAllAssetIDs()).thenReturn(List.of());
        when(keyService.getOrCreateKey("1")).thenThrow(new RuntimeException("s3 down"));

        worker(true).backfillMissingKeys();

        verify(keyService).getOrCreateKey("1");
        verify(keyService).getOrCreateKey("2");
    }

    @Test
    void doesNothingWhenDisabled() {
        worker(false).backfillMissingKeys();

        verifyNoInteractions(assetRepository, keyRepository, keyService);
    }

    private AssetKeyBackfillWorker worker(boolean enabled) {
        return new AssetKeyBackfillWorker(assetRepository, keyRepository, keyService, enabled);
    }

    private static Asset asset(long id) {
        Asset asset = new Asset();
        asset.setId(id);
        return asset;
    }
}
