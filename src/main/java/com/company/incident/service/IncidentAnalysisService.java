package com.company.incident.service;

import com.company.incident.model.BedrockRequest;
import com.company.incident.model.ApiMetadata;
import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class IncidentAnalysisService {
    private static final Logger logger = LoggerFactory.getLogger(IncidentAnalysisService.class);
    private final CloudWatchAnalysisService cloudWatchAnalysisService;
    private final BedrockRcaService bedrockRcaService;
    private final MetadataService metadataService;

    public IncidentAnalysisService(
            CloudWatchAnalysisService cloudWatchAnalysisService,
            BedrockRcaService bedrockRcaService
    ) {
        this.cloudWatchAnalysisService = cloudWatchAnalysisService;
        this.bedrockRcaService = bedrockRcaService;
        this.metadataService = null;
        logger.info("IncidentAnalysisService initialized without metadata service");
    }

    public IncidentAnalysisService(
            CloudWatchAnalysisService cloudWatchAnalysisService,
            MetadataService metadataService,
            BedrockRcaService bedrockRcaService
    ) {
        this.cloudWatchAnalysisService = cloudWatchAnalysisService;
        this.metadataService = metadataService;
        this.bedrockRcaService = bedrockRcaService;
        logger.info("IncidentAnalysisService initialized with metadata service");
    }

    public IncidentAnalysisService(
            CloudWatchAnalysisService cloudWatchAnalysisService,
            BedrockRcaService bedrockRcaService,
            MetadataService metadataService
    ) {
        this(cloudWatchAnalysisService, metadataService, bedrockRcaService);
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
            ApiMetadata metadata = null;
            if (metadataService != null) {
                logger.info("Calling metadata service");
                metadata = metadataService.getMetadata();
            }
            logger.info("Calling Bedrock RCA service");
            if (metadataService != null) {
                return bedrockRcaService.generateRca(findings, metadata);
            }
            return bedrockRcaService.analyze(new BedrockRequest(request.incidentId(), findings));
        } catch (RuntimeException exception) {
            logger.error("Incident analysis service failed", exception);
            throw exception;
        }
    }

    private static void validate(IncidentRequest request) {
        if (request == null) {
            logger.error("Incident analysis validation failed: request is null");
            throw new IllegalArgumentException("Incident request must not be null");
        }
        if (request.incidentId() == null || request.incidentId().isBlank()) {
            logger.error("Incident analysis validation failed: incidentId is blank");
            throw new IllegalArgumentException("incidentId must not be blank");
        }
        if (request.transactionId() == null || request.transactionId().isBlank()) {
            logger.error("Incident analysis validation failed: transactionId is blank");
            throw new IllegalArgumentException("transactionId must not be blank");
        }
        logger.debug("Incident analysis request validation passed");
    }
}
