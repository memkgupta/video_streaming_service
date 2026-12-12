package com.vsnt.asset_onboarding.contoller;

import com.vsnt.asset_onboarding.SecuredCDNService;
import com.vsnt.asset_onboarding.config.kafka.producers.LiveEventProducer;
import com.vsnt.asset_onboarding.dtos.live.LiveStartResponseDTO;
import com.vsnt.asset_onboarding.entities.Asset;
import com.vsnt.asset_onboarding.entities.AssetAESKey;
import com.vsnt.asset_onboarding.entities.Media;
import com.vsnt.asset_onboarding.entities.enums.MediaStatus;
import com.vsnt.asset_onboarding.exceptions.EntityNotFoundException;
import com.vsnt.asset_onboarding.exceptions.ForbiddenException;
import com.vsnt.asset_onboarding.exceptions.UnauthorisedException;
import com.vsnt.asset_onboarding.listeners.media.LiveMediaFinishHandler;
import com.vsnt.asset_onboarding.services.AssetService;
import com.vsnt.asset_onboarding.services.AuthorisationService;
import com.vsnt.asset_onboarding.services.KeyService;
import com.vsnt.asset_onboarding.services.MediaService;
import com.vsnt.asset_onboarding.strategies.asset.LiveVideoAssetCreation;
import com.vsnt.asset_onboarding.strategies.asset.LiveVideoAssetCreationRequestDTO;
import com.vsnt.common_lib.dtos.events.live.converted.LiveConvertedEvent;
import com.vsnt.common_lib.dtos.events.live.converted.LiveConvertedPayload;
import com.vsnt.common_lib.dtos.events.live.end.LiveEndEvent;
import com.vsnt.common_lib.dtos.events.live.end.LiveEndPayload;
import com.vsnt.common_lib.dtos.events.live.start.LiveStartedEvent;
import com.vsnt.common_lib.dtos.events.live.start.LiveStartedPayload;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.file.AccessDeniedException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

@Tag(
        name = "Live media End user endpoints",
        description = """
                Endpoints for the rtmp servers to start and manage the live media , requires the media push key in the form 
                of header X-PUSH-KEY
                """
)
@RestController
@RequestMapping("/v1/live")
public class LiveController {
    private final MediaService mediaService;
    private final LiveVideoAssetCreation liveVideoAssetCreation;
    private final AssetService assetService;
    private final KeyService keyService;
    private final SecuredCDNService securedCDNService;
    private final LiveMediaFinishHandler finishHandler;
    private final LiveEventProducer liveEventProducer;
    private final AuthorisationService authorisationService;
    public LiveController(MediaService mediaService, LiveVideoAssetCreation liveVideoAssetCreation, AssetService assetService, KeyService keyService, SecuredCDNService securedCDNService, LiveMediaFinishHandler finishHandler, LiveEventProducer liveEventProducer, AuthorisationService authorisationService) {
        this.mediaService = mediaService;
        this.liveVideoAssetCreation = liveVideoAssetCreation;
        this.assetService = assetService;
        this.keyService = keyService;
        this.securedCDNService = securedCDNService;
        this.finishHandler = finishHandler;
        this.liveEventProducer = liveEventProducer;
        this.authorisationService = authorisationService;
    }
@PostMapping("/{mediaId}")
@Operation(
summary = "Start the live",
        hidden = true,
        description = """
                Generates the metadata like encryption key , is moderation enabled and gives them to the rtmp
                server for spawning the container for live media transcoding to be called by the rtmp server
                """
)
public ResponseEntity<LiveStartResponseDTO> startLive(@PathVariable UUID mediaId, @RequestBody LiveVideoAssetCreationRequestDTO  metadata,@RequestHeader("X-PUSH-KEY") String pushKey)
{
    System.out.println("Live start");
    Media media = mediaService.getMedia(mediaId);
    if(media == null || !media.isActive())
    {
        throw new EntityNotFoundException("Media",mediaId.toString());
    }

    if(pushKey==null || pushKey.isEmpty())
    {
        throw new UnauthorisedException("Push Content");
    }
    if(!authorisationService.canPush(media , pushKey))
    {
        throw new ForbiddenException("Push content");
    }
    Asset asset = assetService.createAsset(
            media , liveVideoAssetCreation,metadata
    );

   AssetAESKey assetKey = keyService.getOrCreateKey(asset.getId().toString());
    byte[] key = securedCDNService.fetchSecure(assetKey.getKeyURL());
    media.setVideoAsset(asset);
    media.setStatus(MediaStatus.LIVE);
    mediaService.save(media);
    liveEventProducer.produceMessage(new LiveStartedEvent(
            asset.getId().toString(),
            mediaId.toString(),
            media.getOrgId(),
            Instant.now(),
            LiveStartedPayload.builder()
                    .build()

    ));
    LiveStartResponseDTO liveStartResponseDTO = LiveStartResponseDTO.builder()
            .encryptionKey(Base64.getEncoder().encodeToString(key))
            .assetId(asset.getId().toString())
            .isModerationEnabled(media.isModerationEnabled())
            .build();
    return ResponseEntity.ok().body(liveStartResponseDTO);
}

@PutMapping("/end/{mediaId}")
@Operation(
        summary = "End Stream",
        description = """
                End the live stream and starts the background process of final playlist generation , called by 
                rtmp servers when the stream is ended
                """
)
    public ResponseEntity<?> endLive(@PathVariable UUID mediaId , @RequestHeader("X-PUSH-KEY") String pushKey)
{
    Media media = mediaService.getMedia(mediaId);
    if(media == null || !media.isActive())
    {
        throw new EntityNotFoundException("Media",mediaId.toString());
    }
    if(pushKey==null || pushKey.isEmpty())
    {
        throw new UnauthorisedException("Pause upload");
    }
    if(!authorisationService.canPush(media , pushKey))
    {
        throw new ForbiddenException("Push content");
    }
    liveEventProducer.produceMessage(new LiveEndEvent(
            media.getVideoAsset().getId().toString(),
            mediaId.toString(),
            media.getOrgId(),
            Instant.now(),
            LiveEndPayload.builder()
                    .durationSeconds(Instant.now().getEpochSecond() - media.getVideoAsset().getStartTime().toInstant().getEpochSecond() )
                    .build()
    ));
    finishHandler.handle(media);
//    liveEventProducer.produceMessage(new LiveConvertedEvent(
//            media.getVideoAsset().getId().toString(),
//            media.getId().toString(),
//            media.getOrgId(),
//
//            Instant.now(),
//            LiveConvertedPayload.builder().build()
//    ));
    return ResponseEntity.ok().build();
}

}
