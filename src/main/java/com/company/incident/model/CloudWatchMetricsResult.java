package com.company.incident.model;

import java.time.Instant;
import java.util.List;

public record CloudWatchMetricsResult(
        String namespace,
        String dimensionName,
        String dimensionValue,
        Instant startTime,
        Instant endTime,
        MetricsCollectionStatus status,
        List<MetricSeries> series,
        Double errorRatePercent,
        String diagnostics,
        CloudWatchMetricsSummary summary
) {
    public CloudWatchMetricsResult {
        series = List.copyOf(series);
    }

    public CloudWatchMetricsResult(
            String namespace, String dimensionName, String dimensionValue, Instant startTime, Instant endTime,
            MetricsCollectionStatus status, List<MetricSeries> series, Double errorRatePercent, String diagnostics
    ) {
        this(namespace, dimensionName, dimensionValue, startTime, endTime, status, series, errorRatePercent,
                diagnostics, null);
    }

    public static CloudWatchMetricsResult fetchFailed(
            String namespace,
            String dimensionName,
            String dimensionValue,
            Instant startTime,
            Instant endTime,
            String diagnostics
    ) {
        return new CloudWatchMetricsResult(
                namespace,
                dimensionName,
                dimensionValue,
                startTime,
                endTime,
                MetricsCollectionStatus.FETCH_FAILED,
                List.of(),
                null,
                diagnostics
        );
    }
}
