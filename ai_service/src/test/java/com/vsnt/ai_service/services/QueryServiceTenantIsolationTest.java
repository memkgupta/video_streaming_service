package com.vsnt.ai_service.services;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.filter.logical.And;
import dev.langchain4j.store.embedding.filter.comparison.IsEqualTo;
import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QueryServiceTenantIsolationTest {

    private final ChatModel chatModel = mock(ChatModel.class);
    private final EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
    @SuppressWarnings("unchecked")
    private final EmbeddingStore<TextSegment> embeddingStore = mock(EmbeddingStore.class);
    private final QueryService queryService = new QueryService(chatModel, embeddingModel, embeddingStore);

    @Test
    void retrievalFilterRequiresBothTrustedOrganizationAndMedia() {
        when(embeddingModel.embed("question")).thenReturn(Response.from(Embedding.from(new float[]{0.1f})));
        when(embeddingStore.search(any(EmbeddingSearchRequest.class)))
                .thenReturn(new EmbeddingSearchResult<>(List.of()));
        when(chatModel.chat(any(String.class))).thenReturn("answer");

        assertEquals("answer", queryService.query("question", "media-1", "org-1"));

        ArgumentCaptor<EmbeddingSearchRequest> requestCaptor = ArgumentCaptor.forClass(EmbeddingSearchRequest.class);
        verify(embeddingStore).search(requestCaptor.capture());
        And filter = assertInstanceOf(And.class, requestCaptor.getValue().filter());
        assertEquals(new IsEqualTo("orgId", "org-1"), filter.left());
        assertEquals(new IsEqualTo("mediaId", "media-1"), filter.right());
    }

    @Test
    void queryWithoutTenantContextFailsBeforeEmbeddingOrRetrieval() {
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> queryService.query("question", "media-1", " "));

        verify(embeddingModel, never()).embed(any(String.class));
        verify(embeddingStore, never()).search(any(EmbeddingSearchRequest.class));
    }
}
