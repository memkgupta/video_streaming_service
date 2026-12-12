package com.vsnt.ai_service.config;

import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AIConfigTest {

    private final AIConfig config = new AIConfig();

    @Test
    void buildsOllamaModelFromConfiguredEndpointModelAndDimensions() {
        EmbeddingModel model = config.embeddingModel("http://ollama:11434", "nomic-embed-text", 768);

        assertInstanceOf(OllamaEmbeddingModel.class, model);
    }

    @Test
    void rejectsInvalidEmbeddingEndpoint() {
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> config.embeddingModel("file:///tmp/model", "nomic-embed-text", 768));

        assertTrue(exception.getMessage().contains("AI_EMBEDDING_BASE_URL"));
    }

    @Test
    void rejectsMissingEmbeddingModelAndInvalidDimensions() {
        IllegalStateException missingModel = assertThrows(IllegalStateException.class,
                () -> config.embeddingModel("http://ollama:11434", " ", 768));
        IllegalStateException invalidDimensions = assertThrows(IllegalStateException.class,
                () -> config.embeddingModel("http://ollama:11434", "nomic-embed-text", 0));

        assertTrue(missingModel.getMessage().contains("AI_EMBEDDING_MODEL"));
        assertTrue(invalidDimensions.getMessage().contains("AI_EMBEDDING_DIMENSIONS"));
    }

    @Test
    void rejectsMissingOpenAiApiKeyWithActionableMessage() {
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> config.chatModel(" ", "gpt-4o-mini"));

        assertTrue(exception.getMessage().contains("OPENAI_API_KEY"));
    }

    @Test
    void buildsConfiguredOpenAiChatModel() {
        assertInstanceOf(OpenAiChatModel.class, config.chatModel("test-api-key", "gpt-4o-mini"));
    }
}
