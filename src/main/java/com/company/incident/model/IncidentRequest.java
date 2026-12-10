package com.company.incident.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public record IncidentRequest(String incidentId, String transactionId) {
    private static final Logger logger = LoggerFactory.getLogger(IncidentRequest.class);

    public IncidentRequest {
        logger.debug("IncidentRequest created: incidentId={}, transactionId={}", incidentId, transactionId);
    }
}
