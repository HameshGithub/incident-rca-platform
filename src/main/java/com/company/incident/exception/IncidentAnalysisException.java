package com.company.incident.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class IncidentAnalysisException extends RuntimeException {
    private static final Logger logger = LoggerFactory.getLogger(IncidentAnalysisException.class);

    public IncidentAnalysisException(String message) {
        super(message);
        logger.error("Incident analysis exception: {}", message);
    }

    public IncidentAnalysisException(String message, Throwable cause) {
        super(message, cause);
        logger.atError()
                .setCause(cause)
                .log("Incident analysis exception: {}", message);
    }
}
