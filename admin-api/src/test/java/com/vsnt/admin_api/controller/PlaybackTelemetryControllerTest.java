package com.vsnt.admin_api.controller;

import com.vsnt.admin_api.dashboard.PlaybackDeliveryTokenVerifier;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryPublisher;
import com.vsnt.admin_api.dashboard.PlaybackTelemetryRepository;
import com.vsnt.admin_api.dtos.PlaybackTelemetryRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PlaybackTelemetryControllerTest {
    private final PlaybackDeliveryTokenVerifier tokenVerifier = mock(PlaybackDeliveryTokenVerifier.class);
    private final PlaybackTelemetryRepository repository = mock(PlaybackTelemetryRepository.class);
    private final PlaybackTelemetryPublisher publisher = mock(PlaybackTelemetryPublisher.class);
    private final PlaybackTelemetryController controller =
            new PlaybackTelemetryController(tokenVerifier, repository, publisher);

    @Test
    void derivesTenantFromVerifiedDeliveryAssetAndQueuesTelemetry() {
        String token = "signed-delivery-token";
        PlaybackTelemetryRequest event = new PlaybackTelemetryRequest(UUID.randomUUID(), UUID.randomUUID(),
                0, "START", Instant.now(), 0, true, "desktop", "1080p", 2_000_000L);
        PlaybackTelemetryRepository.MediaOwner owner = new PlaybackTelemetryRepository.MediaOwner(
                UUID.randomUUID(), UUID.randomUUID().toString());
        when(tokenVerifier.verifyAndGetAssetId(token)).thenReturn("123");
        when(repository.resolveMediaOwner("123")).thenReturn(owner);
        var response = controller.recordPlayback(token, event);

        assertEquals(202, response.getStatusCode().value());
        assertEquals("queued", response.getBody().status());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        verify(publisher).enqueue(owner, event);
        verify(repository, never()).ingest(owner, event);
    }

    @Test
    void rejectsInvalidDeliveryCredentialsBeforeResolvingAnyMedia() {
        when(tokenVerifier.verifyAndGetAssetId(null))
                .thenThrow(new PlaybackDeliveryTokenVerifier.InvalidDeliveryTokenException());

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> controller.recordPlayback(null, null));

        assertEquals(HttpStatus.UNAUTHORIZED, error.getStatusCode());
        org.mockito.Mockito.verifyNoInteractions(repository, publisher);
    }
}
