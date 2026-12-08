package com.company.incident.configuration;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;

class LambdaConfigurationTest {
    @Test
    void requiresConfiguredLogGroups() {
        assertThrows(IllegalStateException.class,
                () -> LambdaConfiguration.createAnalysisService(Map.of("BEDROCK_MODEL_ID", "model-id")));
    }

    @Test
    void requiresConfiguredBedrockModel() {
        assertThrows(IllegalStateException.class,
                () -> LambdaConfiguration.createAnalysisService(Map.of("INCIDENT_LOG_GROUPS", "/app/logs")));
    }

    @Test
    void rejectsEmptyLogGroupList() {
        assertThrows(IllegalStateException.class,
                () -> LambdaConfiguration.createAnalysisService(Map.of(
                        "INCIDENT_LOG_GROUPS", ", ,", "BEDROCK_MODEL_ID", "model-id")));
    }
}
