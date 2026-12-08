package com.company.incident.model;

public record BedrockRequest(String incidentId, CloudWatchAnalysisResult findings) {
}
