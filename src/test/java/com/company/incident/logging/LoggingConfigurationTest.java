package com.company.incident.logging;

import com.company.incident.service.CloudWatchAnalysisService;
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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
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
}
