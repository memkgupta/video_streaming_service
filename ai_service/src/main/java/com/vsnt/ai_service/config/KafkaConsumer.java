package com.vsnt.ai_service.config;

import com.vsnt.common_lib.dtos.events.transcription.TranscriptEvent;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.data.embedding.Embedding;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class KafkaConsumer {
    private static final Logger log = LoggerFactory.getLogger(KafkaConsumer.class);

    private final EmbeddingModel embeddingModelClient;
    private final EmbeddingStore<TextSegment> embeddingStore;
    private final TranscriptIndexStatusService statusService;
    private final String embeddingModel;
    private final String aiModelVersion;

    public KafkaConsumer(
            EmbeddingModel embeddingModelClient,
            EmbeddingStore<TextSegment> embeddingStore,
            TranscriptIndexStatusService statusService,
            @Value("${ai.embedding.model}") String embeddingModel,
            @Value("${ai.index.version}") String aiModelVersion
    ) {
        this.embeddingModelClient = embeddingModelClient;
        this.embeddingStore = embeddingStore;
        this.statusService = statusService;
        this.embeddingModel = embeddingModel;
        this.aiModelVersion = aiModelVersion;
    }

    @KafkaListener(topics = "transcript-event", groupId = "ai-service", containerFactory = "transcriptEventContainerFactory")
    public void consume(TranscriptEvent event) {
        validate(event);
        String idempotencyKey = idempotencyKey(event);

        if (event.transcript() == null || event.transcript().isBlank()) {
            statusService.markEmpty(idempotencyKey, event);
            log.debug("Transcript chunk has no speech mediaId={} assetId={} chunkNumber={}",
                    event.mediaId(), event.assetId(), event.chunkNumber());
            return;
        }

        statusService.markProcessing(idempotencyKey, event);
        Metadata metadata = Metadata.from(Map.of(
                "orgId", event.orgId(),
                "mediaId", event.mediaId(),
                "assetId", event.assetId(),
                "chunkNumber", event.chunkNumber(),
                "startTime", event.startTime(),
                "endTime", event.endTime(),
                "language", event.language() == null || event.language().isBlank() ? "unknown" : event.language(),
                "embeddingModel", embeddingModel,
                "aiModelVersion", aiModelVersion,
                "idempotencyKey", idempotencyKey
        ));
        TextSegment segment = TextSegment.from(event.transcript(), metadata);
        Embedding embedding = embeddingModelClient.embed(segment).content();
        String vectorId = UUID.nameUUIDFromBytes(idempotencyKey.getBytes(StandardCharsets.UTF_8)).toString();
        embeddingStore.addAll(
                List.of(vectorId),
                List.of(embedding),
                List.of(segment));
        statusService.markIndexed(idempotencyKey, event);
        log.debug("Indexed transcript chunk mediaId={} assetId={} chunkNumber={}",
                event.mediaId(), event.assetId(), event.chunkNumber());
    }

    static String idempotencyKey(TranscriptEvent event, String aiModelVersion) {
        return event.mediaId() + ":" + event.assetId() + ":" + event.chunkNumber() + ":" + aiModelVersion;
    }

    private String idempotencyKey(TranscriptEvent event) {
        return idempotencyKey(event, aiModelVersion);
    }

    private static void validate(TranscriptEvent event) {
        if (event == null || event.mediaId() == null || event.mediaId().isBlank()
                || event.assetId() == null || event.assetId().isBlank()
                || event.orgId() == null || event.orgId().isBlank()
                || event.chunkNumber() == null || event.chunkNumber() < 0
                || event.startTime() == null || event.endTime() == null
                || !Double.isFinite(event.startTime()) || !Double.isFinite(event.endTime())
                || event.startTime() < 0 || event.endTime() < event.startTime()) {
            throw new IllegalArgumentException("Transcript event has invalid ownership or chunk metadata");
        }
    }
}
