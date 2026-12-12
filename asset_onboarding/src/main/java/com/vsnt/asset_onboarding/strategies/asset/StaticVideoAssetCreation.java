package com.vsnt.asset_onboarding.strategies.asset;

import com.vsnt.asset_onboarding.AssetCreationStrategy;
import com.vsnt.asset_onboarding.config.Secrets;
import com.vsnt.asset_onboarding.dtos.FileMetaData;
import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.AssetType;
import com.vsnt.asset_onboarding.entities.enums.UploadStatus;
import com.vsnt.asset_onboarding.repositories.AssetRepository;
import com.vsnt.asset_onboarding.repositories.MediaRepository;
import com.vsnt.asset_onboarding.services.KeyService;
import com.vsnt.asset_onboarding.services.MediaService;
import com.vsnt.asset_onboarding.services.S3Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.util.UUID;

@Component
public class StaticVideoAssetCreation extends AssetCreationStrategy<FileMetaData> {
    private static final Logger log = LoggerFactory.getLogger(StaticVideoAssetCreation.class);

    private final AssetRepository assetRepository;
    private final S3Service s3Service;
    private final MediaRepository mediaRepository;
    protected StaticVideoAssetCreation(KeyService keyService, MediaRepository mediaService, AssetRepository assetRepository, S3Service s3Service) {
        super(keyService,true,mediaService);
        this.assetRepository = assetRepository;
        this.s3Service = s3Service;
        this.mediaRepository = mediaService;
    }

    @Override
    public Asset helper(Media media, FileMetaData metadata) {
        String fileName = metadata.getFileName();
        String fileUploadId = UUID.randomUUID().toString();
        String key = "uploads/"+media.getId()+"/video"+"/"+fileUploadId+".mp4";
        String uploadId = s3Service.startMultiPartUpload(key, Secrets.AWS_BUCKET_NAME);
        log.info("Initiated multipart video upload for media {}: key={}, uploadId={}, file={}, sizeBytes={}",
                media.getId(), key, uploadId, fileName, metadata.getFileSize());
        Asset asset = new Asset();
        asset.setFileUploadId(fileUploadId);
        asset.setFileName(fileName);
        asset.setChunksUploaded(0);
        asset.setUploadStatus(UploadStatus.INITIATED);
        asset.setUploadId(uploadId);
        asset.setAssetType(AssetType.VIDEO);
        asset.setStartTime(new Timestamp(System.currentTimeMillis()));
        asset.setMediaId(media.getId());
        asset.setKey(key);
        asset.setFileSize(metadata.getFileSize());
        asset.setFileType(metadata.getFileType());
        asset =  assetRepository.save(asset);

        media.setVideoAsset(asset);
        mediaRepository.save(media);
        log.debug("Linked video asset {} to media {}", asset.getId(), media.getId());

        return asset;
    }
}
