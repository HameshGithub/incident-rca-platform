package com.company.incident.logging;

import com.company.incident.service.CloudWatchAnalysisService;
import com.company.incident.service.CloudWatchMetricsService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.logging.log4j.CloseableThreadContext;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilterLogEventsRequest;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilterLogEventsResponse;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilteredLogEvent;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricDataRequest;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricDataResponse;
import software.amazon.awssdk.services.cloudwatch.model.MetricDataResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoggingConfigurationTest {
    @Test
    void rendersTextAndHonorsLogLevel() throws Exception {
        String output = runProbe("TEXT", "WARN");
        assertTrue(output.contains("request-123 WARN"));
        assertTrue(output.contains("warning message"));
        assertFalse(output.contains("info message"));
        assertTrue(runProbe("TEXT", "INFO").contains("incidentId=INC123"));
    }

    @Test
    void rendersJsonWithRequestId() throws Exception {
        String output = runProbe("JSON", "INFO");
        JsonNode event = new ObjectMapper().readTree(output.lines()
                .filter(line -> line.startsWith("{"))
                .findFirst()
                .orElseThrow());
        assertEquals("INFO", event.path("level").asText());
        assertEquals("info message", event.path("message").asText());
        assertEquals("INC123", event.path("incidentId").asText());
        assertEquals("request-123", event.path("AWSRequestId").asText());
    }

    @Test
    void debugLogsShowQueriedGroupsAndPaginationWithoutEventContents() throws Exception {
        String output = runProbe("TEXT", "DEBUG", CloudWatchProbe.class);
        assertTrue(output.contains("Querying CloudWatch log group: /app/production"));
        assertTrue(output.contains("Fetching next page for CloudWatch log group: /app/production"));
        assertTrue(output.contains("returned 1 events"));
        assertFalse(output.contains("private-event-content"));
        assertFalse(output.contains("private-page-token"));
    }

    @Test
    void logsActualMetricPointsAndUnavailableStatesWithRequestId() throws Exception {
        String output = runProbe("TEXT", "INFO", MetricsProbe.class);
        String invocations = output.lines().filter(line -> line.contains("metricName=Invocations")
                && line.contains("metricValue=")).findFirst().orElseThrow();
        assertTrue(invocations.contains("request-123"));
        assertTrue(invocations.contains("namespace=AWS/Lambda"));
        assertTrue(invocations.contains("functionName=incident-analysis-lambda"));
        assertTrue(invocations.contains("status=AVAILABLE"));
        assertTrue(invocations.contains("metricValue=7.0"));
        assertTrue(invocations.contains("timestamp=2026-01-01T00:00:00Z"));
        assertTrue(invocations.contains("statistic=Sum"));
        assertTrue(invocations.contains("unit=Count"));
        assertTrue(output.lines().anyMatch(line -> line.contains("metricName=Errors")
                && line.contains("metricValue=0.0") && line.contains("statistic=Sum")));
        assertTrue(output.lines().anyMatch(line -> line.contains("metricName=Duration")
                && line.contains("metricValue=125.5") && line.contains("statistic=Average")
                && line.contains("unit=Milliseconds")));
        assertTrue(output.lines().anyMatch(line -> line.contains("partial=true")));
        assertTrue(output.lines().anyMatch(line -> line.contains("metricName=Errors")
                && line.contains("metricStatus=NO_DATA") && !line.contains("metricValue=")));
        assertTrue(output.contains("status=NO_DATA"));
        assertTrue(output.contains("status=FETCH_FAILED"));
        assertFalse(output.contains("private-sdk-message"));
    }

    @Test
    void logsMetricFieldsInJsonFormat() throws Exception {
        String output = runProbe("JSON", "INFO", MetricsProbe.class);
        ObjectMapper mapper = new ObjectMapper();
        JsonNode event = null;
        for (String line : output.lines().filter(line -> line.startsWith("{")).toList()) {
            JsonNode candidate = mapper.readTree(line);
            if ("Invocations".equals(candidate.path("metricName").asText())
                    && candidate.has("metricValue")) {
                event = candidate;
                break;
            }
        }
        assertTrue(event != null, output);
        assertEquals("request-123", event.path("AWSRequestId").asText());
        assertEquals("AWS/Lambda", event.path("namespace").asText());
        assertEquals("incident-analysis-lambda", event.path("functionName").asText());
        assertEquals("AVAILABLE", event.path("status").asText());
        assertEquals(7.0, event.path("metricValue").asDouble());
        assertEquals("2026-01-01T00:00:00Z", event.path("timestamp").asText());
        assertEquals("Sum", event.path("statistic").asText());
        assertEquals("Count", event.path("unit").asText());
    }

    private static String runProbe(String format, String level) throws IOException, InterruptedException {
        return runProbe(format, level, Probe.class);
    }

    private static String runProbe(String format, String level, Class<?> probe) throws IOException, InterruptedException {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        ProcessBuilder builder = new ProcessBuilder(java, "-cp", classpath, probe.getName())
                .redirectErrorStream(true);
        builder.environment().put("AWS_LAMBDA_LOG_FORMAT", format);
        builder.environment().put("AWS_LAMBDA_LOG_LEVEL", level);
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.waitFor(), output);
        return output;
    }

    public static final class Probe {
        private static final Logger logger = LoggerFactory.getLogger(Probe.class);

        public static void main(String[] args) {
            try (var ignored = CloseableThreadContext.put("AWSRequestId", "request-123")) {
                logger.atInfo().addKeyValue("incidentId", "INC123").log("info message");
                logger.warn("warning message");
            }
        }
    }

    public static final class CloudWatchProbe {
        public static void main(String[] args) {
            CloudWatchLogsClient client = mock(CloudWatchLogsClient.class);
            when(client.filterLogEvents(any(FilterLogEventsRequest.class)))
                    .thenReturn(FilterLogEventsResponse.builder()
                            .events(FilteredLogEvent.builder().message("private-event-content").build())
                            .nextToken("private-page-token")
                            .build())
                    .thenReturn(FilterLogEventsResponse.builder().build());
            new CloudWatchAnalysisService(client, List.of("/app/production")).analyze("TX123");
        }
    }

    public static final class MetricsProbe {
        public static void main(String[] args) {
        Instant time = Instant.parse("2026-01-01T00:00:00Z");
        CloudWatchClient client = mock(CloudWatchClient.class);
        when(client.getMetricData(any(GetMetricDataRequest.class)))
                .thenReturn(GetMetricDataResponse.builder().metricDataResults(
                        MetricDataResult.builder().id("invocations").timestamps(time).values(7.0).build(),
                        MetricDataResult.builder().id("errors").timestamps(time).values(0.0).build(),
                        MetricDataResult.builder().id("duration").timestamps(time).values(125.5).build()
                ).build())
                .thenReturn(GetMetricDataResponse.builder().metricDataResults(
                        MetricDataResult.builder().id("invocations").timestamps(time).values(7.0).build()
                ).build())
                .thenReturn(GetMetricDataResponse.builder().build())
                .thenThrow(SdkClientException.builder().message("private-sdk-message").build());
        try (var ignored = CloseableThreadContext.put("AWSRequestId", "request-123")) {
            var service = new CloudWatchMetricsService(client, "AWS/Lambda",
                    "incident-analysis-lambda", 60, Clock.fixed(time.plusSeconds(60), ZoneOffset.UTC));
            service.getMetrics();
            service.getMetrics();
            service.getMetrics();
            service.getMetrics();
        }
        }
    }
}
