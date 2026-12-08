package com.company.incident.model;

import java.util.List;

public record RcaResponse(
        String rootCause,
        List<String> evidence,
        String recommendation,
        int confidence
) {
    public RcaResponse {
        evidence = List.copyOf(evidence);
    }
}
