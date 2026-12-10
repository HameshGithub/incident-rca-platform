package com.company.incident.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MetadataReadException extends IncidentAnalysisException {
    private static final Logger logger = LoggerFactory.getLogger(MetadataReadException.class);

    public MetadataReadException(String message, Throwable cause) {
        super(message, cause);
        logger.atError()
                .setCause(cause)
                .log("Metadata read exception created: {}", message);
    }
}
