package com.vsnt.asset_onboarding;

import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.exceptions.InternalServerError;
import com.vsnt.asset_onboarding.repositories.MediaRepository;
import com.vsnt.asset_onboarding.services.KeyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

public abstract class  AssetCreationStrategy<M> {
    private static final Logger log = LoggerFactory.getLogger(AssetCreationStrategy.class);

    private final KeyService keyService;
    private final boolean isSecuredAsset;
    private final MediaRepository mediaRepository;
    protected AssetCreationStrategy(KeyService keyService, boolean isSecuredAsset, MediaRepository mediaRepository) {
        this.keyService = keyService;
        this.isSecuredAsset = isSecuredAsset;
        this.mediaRepository = mediaRepository;

    }


    protected abstract Asset helper(Media media,M metadata);

    /**
     * Creates the asset together with its AES key in a single transaction. If the key
     * cannot be generated the whole creation is rolled back, so we never end up with an
     * asset that can be uploaded but never transcoded.
     */
    @Transactional(rollbackFor = Exception.class)
    public Asset createAsset(Media media, M metadata){

        Asset nAsset = helper(media,metadata);
        if(isSecuredAsset){
            try{
                keyService.generateKey(nAsset.getId().toString());
                log.debug("Generated AES key for asset {}", nAsset.getId());
            }catch(Exception e){
                log.error("Failed to generate AES key for asset {}, rolling back asset creation", nAsset.getId(), e);
                throw new InternalServerError("Failed to generate AES key for asset " + nAsset.getId(), e);
            }
        }
        log.info("Created {} asset {} for media {} (key={})",
                nAsset.getAssetType(), nAsset.getId(), media.getId(), nAsset.getKey());

        return nAsset;
    }
}
