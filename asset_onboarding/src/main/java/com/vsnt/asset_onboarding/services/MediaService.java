package com.vsnt.asset_onboarding.services;

import com.vsnt.asset_onboarding.dtos.media.request.MediaCreateRequestDTO;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.MediaPushKey;
import com.vsnt.asset_onboarding.entities.enums.MediaStatus;
import com.vsnt.asset_onboarding.entities.enums.MediaType;
import com.vsnt.common_lib.dtos.events.media.blocked.MediaBlockReason;
import com.vsnt.asset_onboarding.exceptions.EntityNotFoundException;
import com.vsnt.asset_onboarding.producers.MediaBlockedProducer;
import com.vsnt.asset_onboarding.repositories.MediaPushKeyRepository;
import com.vsnt.asset_onboarding.repositories.MediaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Service
public class MediaService {
    private static final Logger log = LoggerFactory.getLogger(MediaService.class);

    private final MediaRepository mediaRepository;

    private final MediaPushKeyRepository mediaPushKeyRepository;
    private final MediaBlockedProducer mediaBlockedProducer;
    public MediaService(MediaRepository mediaRepository, MediaPushKeyRepository mediaPushKeyRepository, MediaBlockedProducer mediaBlockedProducer) {
        this.mediaRepository = mediaRepository;

        this.mediaPushKeyRepository = mediaPushKeyRepository;
        this.mediaBlockedProducer = mediaBlockedProducer;
    }
    public Media save(Media media)
    {
        Media saved = mediaRepository.save(media);
        log.debug("Saved media {} (status={}, type={})", saved.getId(), saved.getStatus(), saved.getMediaType());
        return saved;
    }
    public Media createMedia(MediaCreateRequestDTO request , String orgId)
    {
        MediaPushKey mediaPushKey = new MediaPushKey();
        mediaPushKey.setKey(UUID.randomUUID().toString());
        mediaPushKey.setActive(true);
        mediaPushKey = mediaPushKeyRepository.save(mediaPushKey);
        Media media = new Media();
        media.setCreatedAt(Timestamp.from(Instant.now()));
        media.setActive(true);
        media.setOrgId(orgId);
        media.setUpdatedAt(Timestamp.from(Instant.now()));
        media.setAccessibility(request.getMediaAccessibility());
        media.setMediaType(request.getMediaType());
        media.setPushKey(mediaPushKey);
        media.setStatus(MediaStatus.CREATED);
        media.setModerationEnabled(request.isModeration());
        Media saved = mediaRepository.save(media);
        log.info("Persisted media {} for org {} (type={}, accessibility={}, moderation={})",
                saved.getId(), orgId, saved.getMediaType(), saved.getAccessibility(), saved.isModerationEnabled());
        return saved;
    }
    public Media getMediaByAsset(Long assetId)
    {
        return mediaRepository.findByVideoAsset_Id(assetId).orElse(null);
    }
//    @Cacheable(value = "mediaCache",key = "#id" )
    public Media getMedia(UUID id)
    {
        return mediaRepository.findById(id).orElse(null);
    }
    @Cacheable(value = "mediaTypeCache",key = "#id")
    public String getMediaType(UUID id)
    {
        Media media =  mediaRepository.findById(id).orElse(null);
        if(media == null)
        {
            throw new EntityNotFoundException("Media",id.toString());
        }
        return media.getMediaType().toString();
    }
    public void deleteMedia(UUID mediaId)
    {
        Media media = getMedia(mediaId);
        if(media == null)
        {
            log.warn("Cannot delete media {}: not found", mediaId);
            throw new EntityNotFoundException("Media",mediaId.toString());
        }
        media.setActive(false);
        mediaRepository.save(media);
        log.info("Media {} marked inactive", mediaId);
    }
    public Page<Media> getAllMedia(
            Specification<Media> specification , int page , int limit
    )
    {
        Pageable pageable = PageRequest.of(page - 1, limit);
        return mediaRepository.findAll(specification , pageable);
    }
    @Transactional
    public void updateCaptions(
            UUID mediaId,
            String captionsUrl,
            String captionsSrtUrl,
            String language
    ) {
        mediaRepository.updateCaptions(mediaId, captionsUrl, captionsSrtUrl, language);
    }

    public void blockMedia(UUID mediaId, MediaBlockReason blockReason, String reason)
    {
        Media media = getMedia(mediaId);
        if(media == null)
        {
            log.warn("Cannot block media {}: not found", mediaId);
            throw new EntityNotFoundException("Media", mediaId.toString());
        }
        media.setStatus(MediaStatus.BLOCKED);
        media.setBlockReason(blockReason == null ? MediaBlockReason.OTHER : blockReason);
        media.setActive(false);
        mediaBlockedProducer.send(mediaId.toString() , reason);
        mediaRepository.save(media);
        log.warn("Media {} blocked and deactivated: {}", mediaId, reason);
    }

}
