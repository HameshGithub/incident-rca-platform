package com.company.incident.exception;

public class IncidentAnalysisException extends RuntimeException {
    public IncidentAnalysisException(String message) {
        super(message);
    }

    public IncidentAnalysisException(String message, Throwable cause) {
        super(message, cause);
    }
}
