package com.vsnt.ai_service.config;

import com.vsnt.common_lib.dtos.events.transcription.TranscriptEvent;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

class KafkaConsumerOwnershipTest {

    private final EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
    private final EmbeddingStore<TextSegment> embeddingStore = mock(EmbeddingStore.class);
    private final TranscriptIndexStatusService statusService = mock(TranscriptIndexStatusService.class);
    private final KafkaConsumer consumer = new KafkaConsumer(
            embeddingModel, embeddingStore, statusService, "nomic-embed-text", "transcript-v1");

    KafkaConsumerOwnershipTest() {
        when(embeddingModel.embed(org.mockito.ArgumentMatchers.any(TextSegment.class)))
                .thenReturn(Response.from(Embedding.from(new float[] {0.1f, 0.2f})));
    }

    @Test
    void indexesTranscriptEventAndPersistsCompleteMetadata() {
        TranscriptEvent event = new TranscriptEvent(
                "asset-7", "media-1", "trusted-org",
                3, 12.5, 25.0, "spoken words", "en");

        consumer.consume(event);

        ArgumentCaptor<List<TextSegment>> segmentsCaptor = ArgumentCaptor.forClass(List.class);
        verify(embeddingStore).addAll(anyList(), anyList(), segmentsCaptor.capture());
        TextSegment segment = segmentsCaptor.getValue().get(0);
        assertEquals("spoken words", segment.text());
        assertEquals("trusted-org", segment.metadata().getString("orgId"));
        assertEquals("media-1", segment.metadata().getString("mediaId"));
        assertEquals("asset-7", segment.metadata().getString("assetId"));
        assertEquals(3, segment.metadata().getInteger("chunkNumber"));
        assertEquals(12.5, segment.metadata().getDouble("startTime"));
        assertEquals(25.0, segment.metadata().getDouble("endTime"));
        assertEquals("en", segment.metadata().getString("language"));
        assertEquals("nomic-embed-text", segment.metadata().getString("embeddingModel"));
        assertEquals("transcript-v1", segment.metadata().getString("aiModelVersion"));
    }

    @Test
    void doesNotIndexTranscriptEventWithoutOrganization() {
        TranscriptEvent event = new TranscriptEvent(
                "asset-7", "media-1", null,
                3, 12.5, 25.0, "spoken words", "en");

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(event));
    }
}
