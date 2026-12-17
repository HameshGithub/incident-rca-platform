package com.company.incident.model;

import java.util.List;

public record MetricSeries(
        String label,
        String statistic,
        String unit,
        List<MetricPoint> points
) {
    public MetricSeries {
        points = List.copyOf(points);
    }
}
