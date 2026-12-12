package com.vsnt.ai_service.config;

import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.EmbeddingStoreIngestor;
import dev.langchain4j.store.embedding.pgvector.PgVectorEmbeddingStore;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.net.URI;

@Configuration
public class AIConfig {
    @Bean
    public EmbeddingModel embeddingModel(
            @Value("${ai.embedding.base-url}") String baseUrl,
            @Value("${ai.embedding.model}") String modelName,
            @Value("${ai.embedding.dimensions}") int dimensions) {
        URI endpoint;
        try {
            endpoint = URI.create(baseUrl);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("AI_EMBEDDING_BASE_URL must be a valid HTTP(S) URL", exception);
        }
        if (!("http".equalsIgnoreCase(endpoint.getScheme()) || "https".equalsIgnoreCase(endpoint.getScheme()))
                || endpoint.getHost() == null) {
            throw new IllegalStateException("AI_EMBEDDING_BASE_URL must be a valid HTTP(S) URL");
        }
        if (modelName == null || modelName.isBlank()) {
            throw new IllegalStateException("AI_EMBEDDING_MODEL must not be blank");
        }
        if (dimensions <= 0) {
            throw new IllegalStateException("AI_EMBEDDING_DIMENSIONS must be a positive integer");
        }

        return OllamaEmbeddingModel.builder()
                .baseUrl(endpoint.toString())
                .modelName(modelName)
                .dimensions(dimensions)
                .build();
    }

    @Bean
    public EmbeddingStore<TextSegment> embeddingStore(
            DataSource dataSource,
            @Value("${ai.embedding.dimensions}") int dimensions) {
        if (dimensions <= 0) {
            throw new IllegalStateException("AI_EMBEDDING_DIMENSIONS must be a positive integer");
        }
        return PgVectorEmbeddingStore.datasourceBuilder()
                .datasource(dataSource)
                .table("document_embeddings")
                .dimension(dimensions)
                .build();
    }

    @Bean
    public DocumentSplitter  documentSplitter() {
        return DocumentSplitters.recursive(300 , 50);
    }
    @Bean
    public EmbeddingStoreIngestor embeddingStoreIngestor(EmbeddingStore<TextSegment> embeddingStore , DocumentSplitter documentSplitter , EmbeddingModel embeddingModel)
    {

       return EmbeddingStoreIngestor.builder()
                .documentSplitter(documentSplitter)
                .embeddingModel(embeddingModel)
                .embeddingStore(embeddingStore)
                .build()
                ;
    }

    @Bean
    public ApplicationRunner validateEmbeddingProvider(
            EmbeddingModel embeddingModel,
            @Value("${ai.embedding.dimensions}") int dimensions) {
        return args -> {
            try {
                int actualDimensions = embeddingModel
                        .embed("embedding provider readiness check")
                        .content()
                        .vector()
                        .length;
                if (actualDimensions != dimensions) {
                    throw new IllegalStateException("configured " + dimensions
                            + " dimensions but provider returned " + actualDimensions);
                }
            } catch (Exception exception) {
                throw new IllegalStateException(
                        "Embedding provider readiness check failed; verify AI_EMBEDDING_BASE_URL, "
                                + "AI_EMBEDDING_MODEL, and AI_EMBEDDING_DIMENSIONS",
                        exception);
            }
        };
    }

    @Bean
    public ApplicationRunner createTranscriptIndexStatusTable(JdbcTemplate jdbcTemplate) {
        return args -> jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS transcript_index_status (
                    idempotency_key TEXT PRIMARY KEY,
                    org_id TEXT NOT NULL,
                    media_id TEXT NOT NULL,
                    asset_id TEXT NOT NULL,
                    chunk_number INTEGER NOT NULL,
                    status TEXT NOT NULL CHECK (status IN ('PROCESSING', 'INDEXED', 'EMPTY', 'FAILED')),
                    failure_type TEXT,
                    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);
    }

    @Bean
    public ChatModel chatModel(
            @Value("${ai.openai.api-key:}") String apiKey,
            @Value("${ai.openai.model}") String modelName) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("OPENAI_API_KEY must be set before ai-service can start");
        }
        if (modelName == null || modelName.isBlank()) {
            throw new IllegalStateException("AI_CHAT_MODEL must not be blank");
        }
        return OpenAiChatModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .build();
    }
}
