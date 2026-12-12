package com.vsnt.asset_onboarding.listeners;

import com.vsnt.asset_onboarding.SecuredCDNService;
import com.vsnt.asset_onboarding.config.ModerationJobProducer;
import com.vsnt.asset_onboarding.config.TranscodingJobMessageProducer;
import com.vsnt.asset_onboarding.config.kafka.producers.MediaUpdateProducer;
import com.vsnt.asset_onboarding.dtos.TranscodingJob;
import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.AssetAESKey;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.services.KeyService;
import com.vsnt.asset_onboarding.services.MediaService;
import com.vsnt.asset_onboarding.services.S3Service;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VideoUploadHandlerTenantClaimTest {

    @Test
    void copiesOrganizationFromPersistedMediaIntoTranscodingJob() {
        KeyService keyService = mock(KeyService.class);
        MediaService mediaService = mock(MediaService.class);
        SecuredCDNService securedCDNService = mock(SecuredCDNService.class);
        TranscodingJobMessageProducer jobProducer = mock(TranscodingJobMessageProducer.class);
        ModerationJobProducer moderationJobProducer = mock(ModerationJobProducer.class);
        S3Service s3Service = mock(S3Service.class);
        MediaUpdateProducer mediaUpdateProducer = mock(MediaUpdateProducer.class);
        VideoUploadHandler handler = new VideoUploadHandler(
                keyService, mediaService, securedCDNService, jobProducer,
                moderationJobProducer, s3Service, mediaUpdateProducer);

        UUID mediaId = UUID.randomUUID();
        String assetId = "42";
        String orgId = "trusted-org";
        Media media = new Media();
        media.setId(mediaId);
        media.setOrgId(orgId);
        media.setModerationEnabled(false);
        when(mediaService.getMedia(mediaId)).thenReturn(media);

        Asset asset = new Asset();
        asset.setId(42L);
        asset.setMediaId(mediaId);
        asset.setKey("video/source.mp4");
        AssetAESKey assetKey = new AssetAESKey();
        assetKey.setKeyURL("key-url");
        when(keyService.getOrCreateKey(assetId)).thenReturn(assetKey);
        when(securedCDNService.fetchSecure(any())).thenReturn(new byte[]{1, 2, 3});

        handler.handle(asset);

        ArgumentCaptor<TranscodingJob> jobCaptor = ArgumentCaptor.forClass(TranscodingJob.class);
        verify(jobProducer).sendMessage(jobCaptor.capture());
        TranscodingJob job = jobCaptor.getValue();
        assertEquals(orgId, job.getOrgId());
    }
}
