package com.company.incident.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public record CloudWatchAnalysisResult(
        String transactionId,
        List<String> logMessages,
        String exception,
        String validationError,
        String endpoint
) {
    private static final Logger logger = LoggerFactory.getLogger(CloudWatchAnalysisResult.class);

    public CloudWatchAnalysisResult {
        logMessages = List.copyOf(logMessages);
        logger.debug("CloudWatchAnalysisResult created: transactionId={}, logCount={}, exceptionFound={}, validationErrorFound={}, endpointFound={}",
                transactionId,
                logMessages.size(),
                exception != null,
                validationError != null,
                endpoint != null);
    }
}
