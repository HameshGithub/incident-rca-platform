package com.company.incident.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public record BedrockRequest(
        String incidentId,
        CloudWatchAnalysisResult findings,
        ApiMetadata metadata
) {
    private static final Logger logger = LoggerFactory.getLogger(BedrockRequest.class);

    public BedrockRequest {
        logger.debug("BedrockRequest created: incidentId={}, transactionId={}, metadataPresent={}",
                incidentId,
                findings == null ? null : findings.transactionId(),
                metadata != null);
    }

    public BedrockRequest(String incidentId, CloudWatchAnalysisResult findings) {
        this(incidentId, findings, null);
    }
}
