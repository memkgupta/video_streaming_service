package com.vsnt.asset_onboarding.workers;

import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.enums.AssetType;
import com.vsnt.asset_onboarding.entities.enums.UploadStatus;
import com.vsnt.asset_onboarding.repositories.AssetAESKeyRepository;
import com.vsnt.asset_onboarding.repositories.AssetRepository;
import com.vsnt.asset_onboarding.services.KeyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

/**
 * Repairs video assets that were persisted without an AES key.
 * <p>
 * Assets are committed before their key is generated, so a failed key generation used to
 * leave an asset that can be uploaded forever but never transcoded. This worker generates
 * the missing keys on startup. It only touches uploads that are still in flight, because
 * regenerating a key for already transcoded content would break playback of that content.
 * Completed assets are repaired lazily by {@link KeyService#getOrCreateKey(String)}.
 */
@Component
public class AssetKeyBackfillWorker {
    private static final Logger log = LoggerFactory.getLogger(AssetKeyBackfillWorker.class);
    private static final int PAGE_SIZE = 200;
    private static final Set<UploadStatus> IN_FLIGHT_UPLOAD_STATUSES =
            EnumSet.of(UploadStatus.INITIATED, UploadStatus.UPLOADING, UploadStatus.PAUSED);

    private final AssetRepository assetRepository;
    private final AssetAESKeyRepository assetAESKeyRepository;
    private final KeyService keyService;
    private final boolean enabled;

    public AssetKeyBackfillWorker(AssetRepository assetRepository,
                                  AssetAESKeyRepository assetAESKeyRepository,
                                  KeyService keyService,
                                  @Value("${app.keys.backfill-enabled:true}") boolean enabled) {
        this.assetRepository = assetRepository;
        this.assetAESKeyRepository = assetAESKeyRepository;
        this.keyService = keyService;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void backfillMissingKeys() {
        if (!enabled) {
            log.info("AES key backfill disabled (app.keys.backfill-enabled=false)");
            return;
        }

        Set<String> assetsWithKey = new HashSet<>(assetAESKeyRepository.findAllAssetIDs());
        int repaired = 0;
        int failed = 0;
        int pageNumber = 0;
        Page<Asset> page;

        do {
            page = assetRepository.findByAssetTypeAndUploadStatusIn(
                    AssetType.VIDEO,
                    IN_FLIGHT_UPLOAD_STATUSES,
                    PageRequest.of(pageNumber++, PAGE_SIZE)
            );
            for (Asset asset : page.getContent()) {
                String assetId = asset.getId().toString();
                if (assetsWithKey.contains(assetId)) {
                    continue;
                }
                try {
                    keyService.getOrCreateKey(assetId);
                    assetsWithKey.add(assetId);
                    repaired++;
                } catch (Exception e) {
                    failed++;
                    log.error("Could not backfill AES key for asset {}", assetId, e);
                }
            }
        } while (page.hasNext());

        if (repaired > 0 || failed > 0) {
            log.info("AES key backfill finished: {} repaired, {} failed", repaired, failed);
        } else {
            log.info("AES key backfill finished: no in-flight video assets are missing a key");
        }
    }
}
