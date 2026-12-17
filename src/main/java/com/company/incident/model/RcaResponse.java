package com.company.incident.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public record RcaResponse(
        String rootCause,
        List<String> evidence,
        String recommendation,
        int confidence,
        @JsonInclude(JsonInclude.Include.NON_NULL) CloudWatchMetricsSummary cloudWatchMetrics
) {
    private static final Logger logger = LoggerFactory.getLogger(RcaResponse.class);

    public RcaResponse {
        evidence = List.copyOf(evidence);
        logger.debug("RcaResponse created: evidenceCount={}, confidence={}", evidence.size(), confidence);
    }

    public RcaResponse(String rootCause, List<String> evidence, String recommendation, int confidence) {
        this(rootCause, evidence, recommendation, confidence, null);
    }

    public RcaResponse withCloudWatchMetrics(CloudWatchMetricsSummary metrics) {
        return new RcaResponse(rootCause, evidence, recommendation, confidence, metrics);
    }
}
