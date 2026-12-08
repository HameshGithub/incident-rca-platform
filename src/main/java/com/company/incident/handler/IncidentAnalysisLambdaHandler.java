package com.company.incident.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.company.incident.configuration.LambdaConfiguration;
import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;
import com.company.incident.service.IncidentAnalysisService;

public final class IncidentAnalysisLambdaHandler implements RequestHandler<IncidentRequest, RcaResponse> {
    private final IncidentAnalysisService analysisService;

    public IncidentAnalysisLambdaHandler() {
        this(LambdaConfiguration.createAnalysisService());
    }

    public IncidentAnalysisLambdaHandler(IncidentAnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @Override
    public RcaResponse handleRequest(IncidentRequest request, Context context) {
        return analysisService.analyze(request);
    }
}
