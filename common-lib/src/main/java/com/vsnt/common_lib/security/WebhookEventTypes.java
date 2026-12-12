package com.vsnt.common_lib.security;

import com.vsnt.common_lib.dtos.events.asset.AssetEventType;
import com.vsnt.common_lib.dtos.events.live.LiveEventType;
import com.vsnt.common_lib.dtos.events.media.MediaEventType;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class WebhookEventTypes {
    private static final Set<String> SUPPORTED = Stream.of(
                    Arrays.stream(MediaEventType.values()).map(Enum::name),
                    Arrays.stream(LiveEventType.values()).map(Enum::name),
                    Arrays.stream(AssetEventType.values()).map(Enum::name),
                    Stream.of("MEDIA", "ASSET", "LIVE"))
            .flatMap(stream -> stream)
            .collect(Collectors.toUnmodifiableSet());

    private WebhookEventTypes() {
    }

    public static boolean isSupported(String eventType) {
        return eventType != null && SUPPORTED.contains(eventType);
    }
}
