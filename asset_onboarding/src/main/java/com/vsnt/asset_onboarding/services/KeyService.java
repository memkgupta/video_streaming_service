package com.vsnt.asset_onboarding.services;

import com.vsnt.asset_onboarding.entities.AssetAESKey;
import com.vsnt.asset_onboarding.exceptions.EntityNotFoundException;
import com.vsnt.asset_onboarding.exceptions.InternalServerError;
import com.vsnt.asset_onboarding.repositories.AssetAESKeyRepository;
import com.vsnt.asset_onboarding.utils.AESKeyGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class KeyService {
private static final Logger log = LoggerFactory.getLogger(KeyService.class);

private final AssetAESKeyRepository assetAESKeyRepository;
private final AESKeyGenerator aesKeyGenerator;

    public KeyService(AssetAESKeyRepository assetAESKeyRepository, AESKeyGenerator aesKeyGenerator) {
        this.assetAESKeyRepository = assetAESKeyRepository;
        this.aesKeyGenerator = aesKeyGenerator;
    }

    public AssetAESKey generateKey(String assetId) throws Exception {
        return createKey(assetId);
    }
public AssetAESKey getKey(String assetID)  {
        return assetAESKeyRepository.findByAssetID(assetID).orElseThrow(() -> new EntityNotFoundException("Key",assetID));
    }

    /**
     * Returns the AES key of an asset, generating and persisting it when it is missing.
     * <p>
     * Assets created before key generation was part of asset creation (or whose key
     * generation failed and was swallowed) have no {@link AssetAESKey} row. Without this
     * repair path those assets can never be transcoded.
     */
    public AssetAESKey getOrCreateKey(String assetID) {
        Optional<AssetAESKey> existing = assetAESKeyRepository.findByAssetID(assetID);
        if (existing.isPresent()) {
            return existing.get();
        }
        log.info("No AES key found for asset {}, generating one", assetID);
        try {
            createKey(assetID);
        } catch (DataIntegrityViolationException e) {
            // Unique constraint on asset_id: a concurrent request created the key first.
            log.debug("AES key for asset {} was created concurrently, reusing it", assetID);
        } catch (Exception e) {
            log.error("Failed to generate AES key for asset {}", assetID, e);
            throw new InternalServerError("Failed to generate AES key for asset " + assetID, e);
        }
        AssetAESKey key = assetAESKeyRepository.findByAssetID(assetID)
                .orElseThrow(() -> new InternalServerError("Failed to persist AES key for asset " + assetID));
        log.info("AES key for asset {} is ready at {}", assetID, key.getKeyURL());
        return key;
    }

    /**
     * Uploads a fresh key to the secure bucket and stores its location. The S3 upload
     * happens before the insert so a failed insert never leaves a row pointing at a
     * missing key object.
     */
    private AssetAESKey createKey(String assetId) throws Exception {
        String keyURL = aesKeyGenerator.generateKey(assetId);
        AssetAESKey assetAESKey = new AssetAESKey();
        assetAESKey.setKeyURL(keyURL);
        assetAESKey.setAssetID(assetId);
        AssetAESKey saved = assetAESKeyRepository.save(assetAESKey);
        log.debug("Persisted AES key for asset {} at {}", assetId, keyURL);
        return saved;
    }
}
