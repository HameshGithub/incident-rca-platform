package com.company.incident.service;

import com.company.incident.model.BedrockRequest;
import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class IncidentAnalysisService {
    private static final Logger logger = LoggerFactory.getLogger(IncidentAnalysisService.class);
    private final CloudWatchAnalysisService cloudWatchAnalysisService;
    private final BedrockRcaService bedrockRcaService;

    public IncidentAnalysisService(
            CloudWatchAnalysisService cloudWatchAnalysisService,
            BedrockRcaService bedrockRcaService
    ) {
        this.cloudWatchAnalysisService = cloudWatchAnalysisService;
        this.bedrockRcaService = bedrockRcaService;
    }

    public RcaResponse analyze(IncidentRequest request) {
        try {
            validate(request);
            logger.debug("Incident request validation passed");
            logger.atInfo()
                    .addKeyValue("incidentId", request.incidentId())
                    .addKeyValue("transactionId", request.transactionId())
                    .log("Starting incident analysis");
            logger.info("Calling CloudWatch analysis service");
            var findings = cloudWatchAnalysisService.analyze(request.transactionId());
            logger.info("CloudWatch analysis service returned {} log events", findings.logMessages().size());
            logger.info("Calling Bedrock RCA service");
            return bedrockRcaService.analyze(new BedrockRequest(request.incidentId(), findings));
        } catch (RuntimeException exception) {
            logger.error("Incident analysis service failed", exception);
            throw exception;
        }
    }

    private static void validate(IncidentRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Incident request must not be null");
        }
        if (request.incidentId() == null || request.incidentId().isBlank()) {
            throw new IllegalArgumentException("incidentId must not be blank");
        }
        if (request.transactionId() == null || request.transactionId().isBlank()) {
            throw new IllegalArgumentException("transactionId must not be blank");
        }
    }
}
