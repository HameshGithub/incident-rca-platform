package com.company.incident.service;

import com.company.incident.model.BedrockRequest;
import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;

public final class IncidentAnalysisService {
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
        validate(request);
        var findings = cloudWatchAnalysisService.analyze(request.transactionId());
        return bedrockRcaService.analyze(new BedrockRequest(request.incidentId(), findings));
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
