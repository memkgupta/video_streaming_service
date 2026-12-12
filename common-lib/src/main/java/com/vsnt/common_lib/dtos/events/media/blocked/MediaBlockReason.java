package com.vsnt.common_lib.dtos.events.media.blocked;

/** Stable category for why media was blocked; detailed evidence stays in the event payload. */
public enum MediaBlockReason {
    MODERATION,
    POLICY,
    MANUAL,
    OTHER
}
