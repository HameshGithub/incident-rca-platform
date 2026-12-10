package com.company.incident.service;

import com.company.incident.exception.CloudWatchQueryException;
import com.company.incident.model.CloudWatchAnalysisResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilterLogEventsRequest;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilterLogEventsResponse;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilteredLogEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CloudWatchAnalysisService {
    private static final Logger logger = LoggerFactory.getLogger(CloudWatchAnalysisService.class);
    private static final Pattern EXCEPTION_PATTERN =
            Pattern.compile("\\b([\\w.$]*(?:Exception|Error))(?::\\s*([^\\r\\n]*))?");
    private static final Pattern VALIDATION_PATTERN = Pattern.compile(
            "(?:[\\w.-]+\\s+(?:is\\s+)?(?:mandatory|required|missing|invalid)|"
                    + "(?:missing|required|invalid)\\s+[\\w.-]+)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern ENDPOINT_PATTERN = Pattern.compile(
            "(?:endpoint|uri|path)\\s*[=:]\\s*[\"']?([^\\s,\"']+)",
            Pattern.CASE_INSENSITIVE
    );

    private final CloudWatchLogsClient cloudWatchLogsClient;
    private final List<String> logGroupNames;

    public CloudWatchAnalysisService(CloudWatchLogsClient cloudWatchLogsClient, List<String> logGroupNames) {
        this.cloudWatchLogsClient = cloudWatchLogsClient;
        this.logGroupNames = List.copyOf(logGroupNames);
        if (this.logGroupNames.isEmpty()) {
            logger.error("CloudWatchAnalysisService initialization failed: log group list is empty");
            throw new IllegalArgumentException("At least one CloudWatch Log Group must be configured");
        }
        logger.info("CloudWatchAnalysisService initialized with {} log groups", this.logGroupNames.size());
    }

    public CloudWatchAnalysisResult analyze(String transactionId) {
        if (transactionId == null || transactionId.isBlank()) {
            logger.error("CloudWatch analysis validation failed: transactionId is blank");
            throw new IllegalArgumentException("transactionId must not be blank");
        }

        logger.debug("Starting CloudWatch analysis step for transactionId={}", transactionId);
        logger.debug("Querying {} CloudWatch log groups", logGroupNames.size());
        List<String> logMessages = new ArrayList<>();
        String filterPattern = "\"" + transactionId.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        try {
            for (String logGroupName : logGroupNames) {
                logger.debug("Querying CloudWatch log group: {}", logGroupName);
                String nextToken = null;
                String requestToken;
                do {
                    requestToken = nextToken;
                    FilterLogEventsRequest.Builder request = FilterLogEventsRequest.builder()
                            .logGroupName(logGroupName)
                            .filterPattern(filterPattern);
                    if (nextToken != null) {
                        request.nextToken(nextToken);
                    }

                    FilterLogEventsResponse response = cloudWatchLogsClient.filterLogEvents(request.build());
                    logger.debug("CloudWatch log group {} returned {} events", logGroupName, response.events().size());
                    for (FilteredLogEvent event : response.events()) {
                        if (event.message() != null) {
                            logMessages.add(event.message());
                        }
                    }
                    nextToken = response.nextToken();
                    if (nextToken != null && !nextToken.isBlank() && !nextToken.equals(requestToken)) {
                        logger.debug("Fetching next page for CloudWatch log group: {}", logGroupName);
                    }
                } while (nextToken != null && !nextToken.isBlank() && !nextToken.equals(requestToken));
            }
        } catch (SdkException exception) {
            logger.atError()
                    .addKeyValue("transactionId", transactionId)
                    .setCause(exception)
                    .log("CloudWatch query failed");
            throw new CloudWatchQueryException(
                    "Unable to query CloudWatch Logs for transactionId=" + transactionId, exception);
        }

        String combinedLogs = String.join("\n", logMessages);
        CloudWatchAnalysisResult result = new CloudWatchAnalysisResult(
                transactionId,
                logMessages,
                firstMatch(EXCEPTION_PATTERN, combinedLogs, 0),
                firstMatch(VALIDATION_PATTERN, combinedLogs, 0),
                firstMatch(ENDPOINT_PATTERN, combinedLogs, 1)
        );
        logger.debug("CloudWatch findings present: exception={}, validationError={}, endpoint={}",
                result.exception() != null, result.validationError() != null, result.endpoint() != null);
        logger.atInfo()
                .addKeyValue("transactionId", transactionId)
                .addKeyValue("logCount", logMessages.size())
                .log("CloudWatch analysis completed");
        return result;
    }

    private static String firstMatch(Pattern pattern, String input, int group) {
        logger.debug("Searching log data with pattern: {}", pattern.pattern());
        Matcher matcher = pattern.matcher(input);
        String match = matcher.find() ? matcher.group(group) : null;
        logger.debug("Log pattern match result: {}", match != null ? "found" : "not found");
        return match;
    }
}
