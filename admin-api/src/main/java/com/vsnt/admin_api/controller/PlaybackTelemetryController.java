package com.vsnt.admin_api.controller;

import com.vsnt.admin_api.dashboard.PlaybackDeliveryTokenVerifier;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryRepository;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryPublisher;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryRepository.InvalidPlaybackEventException;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryRepository.UnknownPlaybackAssetException;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryPublisher.TelemetryQueueUnavailableException;
import com.vsnt.admin_api.dtos.PlaybackTelemetryRequest;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/v1/telemetry")
public class PlaybackTelemetryController {
    private final PlaybackDeliveryTokenVerifier tokenVerifier;
    private final PlaybackTelemetryRepository repository;
    private final PlaybackTelemetryPublisher telemetryPublisher;

    public PlaybackTelemetryController(PlaybackDeliveryTokenVerifier tokenVerifier,
                                       PlaybackTelemetryRepository repository,
                                       PlaybackTelemetryPublisher telemetryPublisher) {
        this.tokenVerifier = tokenVerifier;
        this.repository = repository;
        this.telemetryPublisher = telemetryPublisher;
    }

    @PostMapping("/playback")
    @Operation(summary = "Record delivery-token-authenticated playback telemetry")
    public ResponseEntity<PlaybackTelemetryResponse> recordPlayback(
            @RequestHeader(value = "X-ACCESS-TOKEN", required = false) String token,
            @RequestBody(required = false) PlaybackTelemetryRequest event) {
        final String assetId;
        try {
            assetId = tokenVerifier.verifyAndGetAssetId(token);
        } catch (PlaybackDeliveryTokenVerifier.InvalidDeliveryTokenException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid playback credentials are required");
        }
        final PlaybackTelemetryRepository.MediaOwner owner;
        try {
            owner = repository.resolveMediaOwner(assetId);
        } catch (UnknownPlaybackAssetException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Playback asset was not found");
        }
        try {
            telemetryPublisher.enqueue(owner, event);
        } catch (InvalidPlaybackEventException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid playback event");
        } catch (TelemetryQueueUnavailableException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Playback telemetry could not be queued");
        }
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(new PlaybackTelemetryResponse("queued"));
    }

    public record PlaybackTelemetryResponse(String status) { }
}
