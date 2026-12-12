package com.vsnt.ai_service.config;

import com.vsnt.common_lib.dtos.events.transcription.TranscriptEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class TranscriptIndexStatusService {
    private final JdbcTemplate jdbcTemplate;

    public TranscriptIndexStatusService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void markProcessing(String key, TranscriptEvent event) {
        save(key, event, "PROCESSING", null);
    }

    public void markIndexed(String key, TranscriptEvent event) {
        save(key, event, "INDEXED", null);
    }

    public void markEmpty(String key, TranscriptEvent event) {
        save(key, event, "EMPTY", null);
    }

    public void markFailed(String key, TranscriptEvent event, String failureType) {
        save(key, event, "FAILED", failureType);
    }

    private void save(String key, TranscriptEvent event, String status, String failureType) {
        jdbcTemplate.update("""
                INSERT INTO transcript_index_status
                    (idempotency_key, org_id, media_id, asset_id, chunk_number, status, failure_type, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (idempotency_key) DO UPDATE SET
                    org_id = EXCLUDED.org_id,
                    media_id = EXCLUDED.media_id,
                    asset_id = EXCLUDED.asset_id,
                    chunk_number = EXCLUDED.chunk_number,
                    status = EXCLUDED.status,
                    failure_type = EXCLUDED.failure_type,
                    updated_at = CURRENT_TIMESTAMP
                """, key, event.orgId(), event.mediaId(), event.assetId(), event.chunkNumber(), status, failureType);
    }
}
