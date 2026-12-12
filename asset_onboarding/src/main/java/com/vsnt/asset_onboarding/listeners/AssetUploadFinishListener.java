package com.vsnt.asset_onboarding.listeners;

import com.vsnt.asset_onboarding.entities.Asset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class AssetUploadFinishListener {
    private static final Logger log = LoggerFactory.getLogger(AssetUploadFinishListener.class);

    private final List<AssetUploadHandler>  handlers;

    public AssetUploadFinishListener(List<AssetUploadHandler> handlers) {
        this.handlers = handlers;
    }
    public void listen(Asset asset)
    {
        log.debug("Dispatching upload-finished event for {} asset {} (media {})",
                asset.getAssetType(), asset.getId(), asset.getMediaId());
    handlers.stream().filter(handler -> handler.supports(asset.getAssetType())).
            findFirst().ifPresentOrElse(handler -> handler.handle(asset),
                    () -> log.warn("No upload handler supports asset type {} for asset {}",
                            asset.getAssetType(), asset.getId()));
    }
}
