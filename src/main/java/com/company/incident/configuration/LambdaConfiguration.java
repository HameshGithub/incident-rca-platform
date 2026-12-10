package com.company.incident.configuration;

import com.company.incident.prompt.RcaPromptBuilder;
import com.company.incident.service.BedrockRcaService;
import com.company.incident.service.CloudWatchAnalysisService;
import com.company.incident.service.IncidentAnalysisService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class LambdaConfiguration {
    private static final Logger logger = LoggerFactory.getLogger(LambdaConfiguration.class);
    private static final String LOG_GROUPS_VARIABLE = "INCIDENT_LOG_GROUPS";
    private static final String MODEL_ID_VARIABLE = "BEDROCK_MODEL_ID";

    private LambdaConfiguration() {
    }

    public static IncidentAnalysisService createAnalysisService() {
        return createAnalysisService(System.getenv());
    }

    static IncidentAnalysisService createAnalysisService(Map<String, String> environment) {
        List<String> logGroupNames = requiredEnvironmentVariable(environment, LOG_GROUPS_VARIABLE).lines()
                .flatMap(line -> Arrays.stream(line.split(",")))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .toList();
        if (logGroupNames.isEmpty()) {
            throw new IllegalStateException(LOG_GROUPS_VARIABLE + " must contain at least one Log Group name");
        }
        String modelId = requiredEnvironmentVariable(environment, MODEL_ID_VARIABLE);

        logger.info("Initializing incident analysis with {} CloudWatch log groups", logGroupNames.size());
        logger.debug("Configured CloudWatch log groups: {}", logGroupNames);
        logger.debug("Configured Bedrock model: {}", modelId);
        CloudWatchLogsClient cloudWatchClient = CloudWatchLogsClient.builder().build();
        BedrockRuntimeClient bedrockClient = BedrockRuntimeClient.builder().build();
        logger.debug("AWS clients initialized");
        return new IncidentAnalysisService(
                new CloudWatchAnalysisService(cloudWatchClient, logGroupNames),
                new BedrockRcaService(bedrockClient, modelId, new RcaPromptBuilder(), new ObjectMapper())
        );
    }

    private static String requiredEnvironmentVariable(Map<String, String> environment, String name) {
        String value = environment.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Required environment variable " + name + " is not configured");
        }
        return value.trim();
    }
}
