package com.vsnt.admin_api.dtos;

import java.time.Instant;
import java.util.List;

public record DashboardQuickStats(
        long totalAssets,
        long processingAssets,
        long readyToStreamAssets,
        long moderationFailedAssets,
        long assetsUploadedToday,
        List<UploadFrequency> uploadFrequency,
        long storageUsedBytes,
        Double averageProcessingTimeSeconds,
        long playbackVolumeToday,
        long playbackVolumeTotal,
        long watchSecondsToday,
        long watchSecondsTotal,
        Long deliveryBytesToday,
        Long deliveryBytesTotal,
        TrafficBreakdownToday trafficBreakdownToday,
        Long aiCreditsToday,
        Long aiCreditsTotal,
        ReportingPeriod reportingPeriod
) {
    public DashboardQuickStats {
        uploadFrequency = uploadFrequency == null ? List.of() : List.copyOf(uploadFrequency);
        trafficBreakdownToday = trafficBreakdownToday == null
                ? TrafficBreakdownToday.unavailable() : trafficBreakdownToday;
        reportingPeriod = reportingPeriod == null ? ReportingPeriod.unavailable() : reportingPeriod;
    }

    /** Backwards-compatible constructor for callers/tests that only populate asset statistics. */
    public DashboardQuickStats(long totalAssets, long processingAssets, long readyToStreamAssets,
                               long moderationFailedAssets, long assetsUploadedToday,
                               List<UploadFrequency> uploadFrequency, long storageUsedBytes,
                               Double averageProcessingTimeSeconds) {
        this(totalAssets, processingAssets, readyToStreamAssets, moderationFailedAssets,
                assetsUploadedToday, uploadFrequency, storageUsedBytes, averageProcessingTimeSeconds,
                0, 0, 0, 0, null, null, TrafficBreakdownToday.unavailable(), null, null,
                ReportingPeriod.unavailable());
    }

    public record UploadFrequency(String hour, long uploads) { }

    public record TrafficBreakdownToday(List<DimensionCount> regions, List<DimensionCount> devices,
                                        List<DimensionCount> bandwidthBuckets, List<DimensionCount> qualities,
                                        String deliverySource, String attributionSource,
                                        String bandwidthBucketVersion) {
        public TrafficBreakdownToday {
            regions = regions == null ? List.of() : List.copyOf(regions);
            devices = devices == null ? List.of() : List.copyOf(devices);
            bandwidthBuckets = bandwidthBuckets == null ? List.of() : List.copyOf(bandwidthBuckets);
            qualities = qualities == null ? List.of() : List.copyOf(qualities);
        }

        public static TrafficBreakdownToday unavailable() {
            return new TrafficBreakdownToday(List.of(), List.of(), List.of(), List.of(),
                    "unavailable", "unavailable", "unavailable");
        }
    }

    public record DimensionCount(String value, long sessions) { }
    public record ReportingPeriod(Instant start, Instant end, String timeZone) {
        public static ReportingPeriod unavailable() { return new ReportingPeriod(null, null, "UTC"); }
    }
}
