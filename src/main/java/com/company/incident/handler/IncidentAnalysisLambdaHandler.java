package com.company.incident.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.company.incident.configuration.LambdaConfiguration;
import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;
import com.company.incident.service.IncidentAnalysisService;
import org.apache.logging.log4j.CloseableThreadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

public final class IncidentAnalysisLambdaHandler implements RequestHandler<IncidentRequest, RcaResponse> {
    private static final Logger logger = LoggerFactory.getLogger(IncidentAnalysisLambdaHandler.class);
    private final IncidentAnalysisService analysisService;

    public IncidentAnalysisLambdaHandler() {
        this(LambdaConfiguration.createAnalysisService());
        logger.info("IncidentAnalysisLambdaHandler initialized with Lambda configuration");
    }

    public IncidentAnalysisLambdaHandler(IncidentAnalysisService analysisService) {
        this.analysisService = analysisService;
        logger.info("IncidentAnalysisLambdaHandler constructed");
    }

    @Override
    public RcaResponse handleRequest(IncidentRequest request, Context context) {
        String requestId = context == null ? null : context.getAwsRequestId();
        try (var ignored = CloseableThreadContext.putAll(
                requestId == null ? Map.of() : Map.of("AWSRequestId", requestId))) {
            logger.info("Incident analysis request received: {}", request);
            logger.info("Calling incident analysis service");
            try {
                RcaResponse response = analysisService.analyze(request);
                logger.info("Incident analysis request completed; response: {}", response);
                return response;
            } catch (RuntimeException exception) {
                logger.error("Incident analysis request failed", exception);
                throw exception;
            }
        }
    }
}
