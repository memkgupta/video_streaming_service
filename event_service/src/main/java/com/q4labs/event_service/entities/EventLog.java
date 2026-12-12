package com.q4labs.event_service.entities;

import jakarta.persistence.*;
import org.hibernate.annotations.Check;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
@Entity
@Table(name = "event_logs",
        indexes = {
                @Index(name = "idx_event_id", columnList = "eventId"),
                 @Index(name = "idx_org_event", columnList = "orgId,eventType")
        })
@Check(name = "event_logs_event_type_check", constraints = "event_type IN ('MEDIA', 'ASSET', 'LIVE', 'MEDIA_PUBLISHED', 'MEDIA_BLOCKED', 'MEDIA_PROCESSING', 'MEDIA_UNDER_REVIEW', 'MEDIA_VIEWED', 'ASSET_PROCESSING_STARTED', 'ASSET_PROCESSING_COMPLETED', 'ASSET_TRANSCODING_STARTED', 'ASSET_TRANSCODING_COMPLETED', 'ASSET_TRANSCODING_FAILED', 'ASSET_TRANSCODING_PROGRESS', 'ASSET_UPLOADING', 'ASSET_UPLOADED', 'LIVE_STARTED', 'LIVE_ENDED', 'LIVE_CONVERTED')")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventLog {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;
    private String eventId;
    private String orgId;

    private String eventType;
    @Column(columnDefinition = "TEXT")
    private String payload; // JSON
    private Instant createdAt;
}
