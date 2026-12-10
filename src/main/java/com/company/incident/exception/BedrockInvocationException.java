package com.company.incident.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BedrockInvocationException extends IncidentAnalysisException {
    private static final Logger logger = LoggerFactory.getLogger(BedrockInvocationException.class);

    public BedrockInvocationException(String message, Throwable cause) {
        super(message, cause);
        logger.atError()
                .setCause(cause)
                .log("Bedrock invocation exception created: {}", message);
    }
}
