package com.company.incident.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public record RcaResponse(
        String rootCause,
        List<String> evidence,
        String recommendation,
        int confidence
) {
    private static final Logger logger = LoggerFactory.getLogger(RcaResponse.class);

    public RcaResponse {
        evidence = List.copyOf(evidence);
        logger.debug("RcaResponse created: evidenceCount={}, confidence={}", evidence.size(), confidence);
    }
}
