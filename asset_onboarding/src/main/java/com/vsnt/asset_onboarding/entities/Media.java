package com.vsnt.asset_onboarding.entities;

import com.vsnt.asset_onboarding.entities.enums.MediaAccessibility;
import com.vsnt.asset_onboarding.entities.enums.MediaStatus;
import com.vsnt.asset_onboarding.entities.enums.MediaType;
import com.vsnt.common_lib.dtos.events.media.blocked.MediaBlockReason;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Entity
@Getter
@Setter
public class Media {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private MediaType mediaType;
    private String orgId;
    private MediaStatus status;
    @Enumerated(EnumType.STRING)
    private MediaBlockReason blockReason;
    private Instant processingStartedAt;
    private Instant processingCompletedAt;
    private boolean active;
    private Timestamp createdAt;
    private Timestamp updatedAt;
    private MediaAccessibility accessibility;
    private boolean moderationEnabled;

    // Caption artifacts produced asynchronously by the transcriber.
    private String captionsUrl;       // HLS subtitle playlist (captions.m3u8)
    private String captionsSrtUrl;    // downloadable SRT
    private String captionsLanguage;

    @OneToOne(cascade = CascadeType.ALL , fetch = FetchType.EAGER)
    private MediaPushKey pushKey;

    @OneToOne
    @JoinColumn(name = "thumbnail_asset")
    private Asset thumbnailAsset;
    @OneToOne
    @JoinColumn(name = "video_asset")
    private Asset videoAsset;

}
