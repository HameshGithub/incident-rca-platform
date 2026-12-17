package com.company.incident.configuration;

import com.company.incident.prompt.RcaPromptBuilder;
import com.company.incident.service.BedrockRcaService;
import com.company.incident.service.CloudWatchAnalysisService;
import com.company.incident.service.CloudWatchMetricsService;
import com.company.incident.service.IncidentAnalysisService;
import com.company.incident.service.MetadataService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class LambdaConfiguration {
    private static final Logger logger = LoggerFactory.getLogger(LambdaConfiguration.class);
    private static final String LOG_GROUPS_VARIABLE = "INCIDENT_LOG_GROUPS";
    private static final String MODEL_ID_VARIABLE = "BEDROCK_MODEL_ID";
    private static final String METADATA_BUCKET_VARIABLE = "API_METADATA_BUCKET";
    private static final String METADATA_KEY_VARIABLE = "API_METADATA_KEY";
    private static final String REAL_METADATA_BUCKET_VARIABLE = "METADATA_BUCKET";
    private static final String REAL_METADATA_FILE_VARIABLE = "METADATA_FILE";
    private static final String METRICS_NAMESPACE_VARIABLE = "METRICS_NAMESPACE";
    private static final String METRICS_FUNCTION_NAME_VARIABLE = "METRICS_FUNCTION_NAME";
    private static final String METRICS_LOOKBACK_VARIABLE = "METRICS_LOOKBACK_MINUTES";

    private LambdaConfiguration() {
    }

    public static IncidentAnalysisService createAnalysisService() {
        logger.debug("Creating Lambda analysis service from system environment");
        return createAnalysisService(System.getenv());
    }

    static IncidentAnalysisService createAnalysisService(Map<String, String> environment) {
        List<String> logGroupNames = requiredEnvironmentVariable(environment, LOG_GROUPS_VARIABLE).lines()
                .flatMap(line -> Arrays.stream(line.split(",")))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .toList();
        if (logGroupNames.isEmpty()) {
            logger.error("Lambda configuration validation failed: {} is empty", LOG_GROUPS_VARIABLE);
            throw new IllegalStateException(LOG_GROUPS_VARIABLE + " must contain at least one Log Group name");
        }
        String modelId = requiredEnvironmentVariable(environment, MODEL_ID_VARIABLE);
        String metadataBucket = environment.getOrDefault(
                REAL_METADATA_BUCKET_VARIABLE,
                environment.getOrDefault(METADATA_BUCKET_VARIABLE, MetadataService.DEFAULT_BUCKET));
        String metadataKey = environment.getOrDefault(
                REAL_METADATA_FILE_VARIABLE,
                environment.getOrDefault(METADATA_KEY_VARIABLE, MetadataService.DEFAULT_KEY));
        String metricsNamespace = environment.getOrDefault(
                METRICS_NAMESPACE_VARIABLE, CloudWatchMetricsService.DEFAULT_NAMESPACE).trim();
        String metricsFunctionName = environment.getOrDefault(
                METRICS_FUNCTION_NAME_VARIABLE, "incident-analysis-lambda").trim();
        int metricsLookbackMinutes = metricsLookbackMinutes(environment);

        logger.info("Initializing incident analysis with {} CloudWatch log groups", logGroupNames.size());
        logger.debug("Configured CloudWatch log groups: {}", logGroupNames);
        logger.debug("Configured Bedrock model: {}", modelId);
        CloudWatchLogsClient cloudWatchClient = CloudWatchLogsClient.builder().build();
        CloudWatchClient cloudWatchMetricsClient = CloudWatchClient.builder().build();
        BedrockRuntimeClient bedrockClient = BedrockRuntimeClient.builder().build();
        S3Client s3Client = S3Client.builder().build();
        logger.debug("AWS clients initialized");
        IncidentAnalysisService analysisService = new IncidentAnalysisService(
                new CloudWatchAnalysisService(cloudWatchClient, logGroupNames),
                new MetadataService(s3Client, metadataBucket, metadataKey),
                new BedrockRcaService(bedrockClient, modelId, new RcaPromptBuilder(), new ObjectMapper()),
                new CloudWatchMetricsService(
                        cloudWatchMetricsClient, metricsNamespace, metricsFunctionName, metricsLookbackMinutes)
        );
        logger.info("Lambda analysis service configuration completed");
        return analysisService;
    }

    private static String requiredEnvironmentVariable(Map<String, String> environment, String name) {
        String value = environment.get(name);
        if (value == null || value.isBlank()) {
            logger.error("Required Lambda environment variable is missing: {}", name);
            throw new IllegalStateException("Required environment variable " + name + " is not configured");
        }
        return value.trim();
    }

    static int metricsLookbackMinutes(Map<String, String> environment) {
        String value = environment.get(METRICS_LOOKBACK_VARIABLE);
        if (value == null || value.isBlank()) {
            return CloudWatchMetricsService.DEFAULT_LOOKBACK_MINUTES;
        }
        try {
            int lookback = Integer.parseInt(value.trim());
            if (lookback < 1 || lookback > 1440) {
                throw new IllegalArgumentException(
                        METRICS_LOOKBACK_VARIABLE + " must be between 1 and 1440 minutes");
            }
            return lookback;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    METRICS_LOOKBACK_VARIABLE + " must be an integer between 1 and 1440 minutes",
                    exception);
        }
    }
}
