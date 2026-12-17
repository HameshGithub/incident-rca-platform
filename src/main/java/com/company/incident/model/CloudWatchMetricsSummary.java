package com.company.incident.model;

public record CloudWatchMetricsSummary(
        String namespace,
        String functionName,
        int lookbackMinutes,
        MetricsCollectionStatus status,
        Double invocations,
        Double errors,
        Double errorRatePercent,
        Double averageDurationMs,
        String unit
) {
}
