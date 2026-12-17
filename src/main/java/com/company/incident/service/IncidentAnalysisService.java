package com.company.incident.service;

import com.company.incident.model.BedrockRequest;
import com.company.incident.model.ApiMetadata;
import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;
import com.company.incident.model.CloudWatchMetricsResult;
import com.company.incident.model.CloudWatchMetricsSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class IncidentAnalysisService {
    private static final Logger logger = LoggerFactory.getLogger(IncidentAnalysisService.class);
    private final CloudWatchAnalysisService cloudWatchAnalysisService;
    private final BedrockRcaService bedrockRcaService;
    private final MetadataService metadataService;
    private final CloudWatchMetricsService cloudWatchMetricsService;

    public IncidentAnalysisService(
            CloudWatchAnalysisService cloudWatchAnalysisService,
            BedrockRcaService bedrockRcaService
    ) {
        this.cloudWatchAnalysisService = cloudWatchAnalysisService;
        this.bedrockRcaService = bedrockRcaService;
        this.metadataService = null;
        this.cloudWatchMetricsService = null;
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
        this.cloudWatchMetricsService = null;
        logger.info("IncidentAnalysisService initialized with metadata service");
    }

    public IncidentAnalysisService(
            CloudWatchAnalysisService cloudWatchAnalysisService,
            BedrockRcaService bedrockRcaService,
            MetadataService metadataService
    ) {
        this(cloudWatchAnalysisService, metadataService, bedrockRcaService);
    }

    public IncidentAnalysisService(
            CloudWatchAnalysisService cloudWatchAnalysisService,
            MetadataService metadataService,
            BedrockRcaService bedrockRcaService,
            CloudWatchMetricsService cloudWatchMetricsService
    ) {
        this.cloudWatchAnalysisService = cloudWatchAnalysisService;
        this.metadataService = metadataService;
        this.bedrockRcaService = bedrockRcaService;
        this.cloudWatchMetricsService = cloudWatchMetricsService;
        logger.info("IncidentAnalysisService initialized with metadata and metrics services");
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
            CloudWatchMetricsResult metrics = null;
            CloudWatchMetricsSummary metricsSummary = null;
            if (cloudWatchMetricsService != null) {
                logger.info("Calling CloudWatch metrics service");
                try {
                    metrics = cloudWatchMetricsService.getMetrics();
                    metricsSummary = metrics.summary();
                } catch (RuntimeException exception) {
                    logger.atWarn()
                            .setCause(exception)
                            .log("CloudWatch metrics retrieval failed; continuing without metrics");
                    metricsSummary = cloudWatchMetricsService.failureSummary();
                }
            }
            logger.info("Calling Bedrock RCA service");
            RcaResponse response;
            if (metadataService != null) {
                if (metrics == null) {
                    response = bedrockRcaService.generateRca(findings, metadata);
                } else {
                    response = bedrockRcaService.generateRca(findings, metadata, metrics);
                }
            } else {
                response = bedrockRcaService.analyze(
                        new BedrockRequest(request.incidentId(), findings, null, metrics));
            }
            return response.withCloudWatchMetrics(metricsSummary);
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
