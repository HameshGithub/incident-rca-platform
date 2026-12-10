package com.company.incident.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public record ApiMetadata(
        String apiName,
        String requestClass,
        List<String> mandatoryFields
) {
    private static final Logger logger = LoggerFactory.getLogger(ApiMetadata.class);

    public ApiMetadata {
        mandatoryFields = List.copyOf(mandatoryFields);
        logger.debug("ApiMetadata created: apiName={}, requestClass={}, mandatoryFieldCount={}",
                apiName, requestClass, mandatoryFields.size());
    }
}
