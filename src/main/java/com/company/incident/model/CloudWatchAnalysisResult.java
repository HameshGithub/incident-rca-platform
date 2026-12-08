package com.company.incident.model;

import java.util.List;

public record CloudWatchAnalysisResult(
        String transactionId,
        List<String> logMessages,
        String exception,
        String validationError,
        String endpoint
) {
    public CloudWatchAnalysisResult {
        logMessages = List.copyOf(logMessages);
    }
}
