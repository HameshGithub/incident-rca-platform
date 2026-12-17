package com.company.incident.model;

import java.time.Instant;

public record MetricPoint(
        Instant timestamp,
        double value
) {
}
