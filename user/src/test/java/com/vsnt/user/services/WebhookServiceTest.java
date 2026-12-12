package com.vsnt.user.services;

import com.vsnt.user.dtos.requests.CreateWebhookRequest;
import com.vsnt.user.entities.Webhook;
import com.vsnt.user.repositories.WebhookRepository;
import com.vsnt.user.utils.encryption.EncryptedData;
import com.vsnt.user.utils.encryption.WebhookSecretUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WebhookServiceTest {

    @Mock
    private WebhookRepository repository;

    @Mock
    private WebhookSecretUtil secretEncryptor;

    @InjectMocks
    private WebhookService webhookService;

    @Test
    void createActivatesNewSubscription() throws Exception {
        CreateWebhookRequest request = new CreateWebhookRequest();
        request.setOrgId("org-1");
        request.setEventType("MEDIA_PUBLISHED");
        request.setCallbackUrl("https://example.com/webhook");

        when(secretEncryptor.generateSecret()).thenReturn("secret");
        when(secretEncryptor.encrypt("secret")).thenReturn(new EncryptedData("iv", "ciphertext"));
        when(repository.save(any(Webhook.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(secretEncryptor.decrypt("iv", "ciphertext")).thenReturn("secret");

        webhookService.create(request);

        ArgumentCaptor<Webhook> webhookCaptor = ArgumentCaptor.forClass(Webhook.class);
        verify(repository).save(webhookCaptor.capture());
        assertTrue(webhookCaptor.getValue().isActive());
        assertEquals("org-1", webhookCaptor.getValue().getOrgId());
    }

    @Test
    void getActiveSubscriptionsQueriesOnlyActiveSubscriptions() {
        List<Webhook> subscriptions = List.of(new Webhook());
        when(repository.findByOrgIdAndEventTypeAndActiveTrue("org-1", "MEDIA_PUBLISHED"))
                .thenReturn(subscriptions);

        assertEquals(subscriptions, webhookService.getActiveSubscriptions("org-1", "MEDIA_PUBLISHED"));

        verify(repository).findByOrgIdAndEventTypeAndActiveTrue("org-1", "MEDIA_PUBLISHED");
    }
}
