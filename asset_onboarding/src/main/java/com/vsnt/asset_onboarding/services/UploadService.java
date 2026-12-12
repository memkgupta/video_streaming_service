package com.vsnt.asset_onboarding.services;


import com.vsnt.asset_onboarding.dtos.*;
import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.UploadStatus;

import com.vsnt.asset_onboarding.exceptions.BadRequestException;
import com.vsnt.asset_onboarding.exceptions.EntityNotFoundException;
import com.vsnt.asset_onboarding.exceptions.InvalidStateException;
import com.vsnt.asset_onboarding.listeners.AssetUploadFinishListener;
import com.vsnt.asset_onboarding.repositories.AssetRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.Map;

@Service

public class UploadService {
    private static final Logger log = LoggerFactory.getLogger(UploadService.class);

    private final S3Service s3Service;
    private final AssetRepository assetRepository;
    private final AssetService assetService;

    private final AssetUploadFinishListener uploadFinishListener;
    private final MediaService mediaService;

    public UploadService(S3Service s3Service, AssetRepository assetRepository, AssetService assetService, AssetUploadFinishListener uploadFinishListener, MediaService mediaService) {
        this.s3Service = s3Service;
        this.assetRepository = assetRepository;
        this.assetService = assetService;

        this.uploadFinishListener = uploadFinishListener;
        this.mediaService = mediaService;
    }

    public String uploadChunk(String uploadId,Long assetId,int partNumber)
    {

        Asset upload = assetService.getAssetById(assetId);
        if(upload==null){

            throw new EntityNotFoundException("Asset" , assetId.toString());
        }
        Media media = mediaService.getMedia(upload.getMediaId());
        if(media == null || !media.isActive())
        {
            log.warn("Rejecting chunk {} for asset {}: media {} is missing or inactive",
                    partNumber, assetId, upload.getMediaId());
            throw new  BadRequestException("Invalid media id");
        }


        if(!upload.getUploadStatus().equals(UploadStatus.INITIATED) ){
            log.warn("Rejecting chunk {} for asset {}: upload status is {}", partNumber, assetId, upload.getUploadStatus());
            throw new InvalidStateException("Not started" , "upload chunk");
        }
        log.debug("Issuing presigned URL for asset {} chunk {} (uploadId={})", assetId, partNumber, uploadId);
        return s3Service.getPreSignedURLForMultipartUploadChunk(uploadId,partNumber,upload.getKey());
    }
    public void finishUpload(String uploadId, Long assetId, String key, Map<Integer,String> etagMap, String userId) {
        Asset upload = assetService.getAssetById(assetId);
        if(upload==null){
            throw new EntityNotFoundException("Asset", assetId.toString());
        }
        int parts = etagMap == null ? 0 : etagMap.size();
        upload.setUploadStatus(UploadStatus.COMPLETED);
        upload.setEndTime(new Timestamp(System.currentTimeMillis()));
        upload.setChunksUploaded(parts);
        assetRepository.save(upload);
        log.info("Finalizing multipart upload for asset {} (uploadId={}, key={}, parts={})",
                assetId, uploadId, key, parts);
        s3Service.completeMultipartUpload(uploadId,etagMap,key);
        log.info("Multipart upload completed for asset {} (media {})", assetId, upload.getMediaId());
        uploadFinishListener.listen(upload);

    }
    public boolean pauseUpload(Long assetId,String userId,Map<Integer,String> etagMap)
    {

           Asset upload = assetService.getAssetById(assetId);
        if(upload==null){
            throw new EntityNotFoundException("Asset", assetId.toString());
        }
            if(!upload.getUploadStatus().equals(UploadStatus.UPLOADING)){
                log.warn("Rejecting pause for asset {}: upload status is {}", assetId, upload.getUploadStatus());
                throw new BadRequestException("Bad request");
            }
            upload.setUploadStatus(UploadStatus.PAUSED);
           if(upload.getEtagMap()!=null){
               upload.getEtagMap().putAll(etagMap);
           }
           else{
               upload.setEtagMap(etagMap);
           }
            upload.setChunksUploaded(upload.getChunksUploaded()+etagMap.size());
            assetRepository.save(upload);
            log.info("Paused upload for asset {} at {} chunks (user {})", assetId, upload.getChunksUploaded(), userId);
            return true;



    }
    public boolean resumeUpload(Long assetId,String userId)
    {

            Asset upload = assetService.getAssetById(assetId);
            if(upload==null)
            {
                throw new EntityNotFoundException("Asset", assetId.toString());
            }
            if(!upload.getUploadStatus().equals(UploadStatus.PAUSED)){
                log.warn("Rejecting resume for asset {}: upload status is {}", assetId, upload.getUploadStatus());
                throw new BadRequestException("Bad request");
            }
            upload.setUploadStatus(UploadStatus.UPLOADING);


            assetRepository.save(upload);
            log.info("Resumed upload for asset {} (user {}, {} chunks already uploaded)",
                    assetId, userId, upload.getChunksUploaded());
            return true;
        }

    }

