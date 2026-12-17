package com.company.incident.service;

import com.company.incident.model.BedrockRequest;
import com.company.incident.model.ApiMetadata;
import com.company.incident.model.CloudWatchAnalysisResult;
import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;
import com.company.incident.model.CloudWatchMetricsResult;
import com.company.incident.model.CloudWatchMetricsSummary;
import com.company.incident.model.MetricsCollectionStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricDataRequest;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricDataResponse;
import software.amazon.awssdk.services.cloudwatch.model.MetricDataResult;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IncidentAnalysisServiceTest {
    private final CloudWatchAnalysisService cloudWatch = mock(CloudWatchAnalysisService.class);
    private final BedrockRcaService bedrock = mock(BedrockRcaService.class);
    private final IncidentAnalysisService service = new IncidentAnalysisService(cloudWatch, bedrock);

    @Test
    void coordinatesLogAnalysisAndRcaGeneration() {
        var findings = new CloudWatchAnalysisResult("TX123", List.of("event"), null, null, null);
        var expectedResponse = new RcaResponse("Missing field", List.of("event"), "Send the field", 95);
        when(cloudWatch.analyze("TX123")).thenReturn(findings);
        when(bedrock.analyze(any(BedrockRequest.class))).thenReturn(expectedResponse);

        var response = service.analyze(new IncidentRequest("INC123", "TX123"));

        assertEquals(expectedResponse, response);
        verify(bedrock).analyze(new BedrockRequest("INC123", findings));
    }

    @Test
    void coordinatesMetadataAndRcaGeneration() {
        var cloudWatch = mock(CloudWatchAnalysisService.class);
        var metadataService = mock(MetadataService.class);
        var bedrock = mock(BedrockRcaService.class);
        var findings = new CloudWatchAnalysisResult("TX123", List.of("event"), null, null, null);
        var metadata = new ApiMetadata("Payment API", "PaymentRequest", List.of("accountNumber"));
        var expectedResponse = new RcaResponse("Missing field", List.of("event"), "Send the field", 95);
        var service = new IncidentAnalysisService(cloudWatch, metadataService, bedrock);
        when(cloudWatch.analyze("TX123")).thenReturn(findings);
        when(metadataService.getMetadata()).thenReturn(metadata);
        when(bedrock.generateRca(findings, metadata)).thenReturn(expectedResponse);

        var response = service.analyze(new IncidentRequest("INC123", "TX123"));

        assertEquals(expectedResponse, response);
        verify(metadataService).getMetadata();
        verify(bedrock).generateRca(findings, metadata);
    }

    @Test
    void rejectsMissingIncidentRequest() {
        assertThrows(IllegalArgumentException.class, () -> service.analyze(null));
    }

    @Test
    void rejectsBlankIncidentAndTransactionIds() {
        assertThrows(IllegalArgumentException.class,
                () -> service.analyze(new IncidentRequest(" ", "TX123")));
        assertThrows(IllegalArgumentException.class,
                () -> service.analyze(new IncidentRequest("INC123", " ")));
    }

    @Test
    void attachesObservedMetricsAfterBedrockWithoutChangingRca() throws Exception {
        var metadataService = mock(MetadataService.class);
        var metricsService = mock(CloudWatchMetricsService.class);
        var findings = new CloudWatchAnalysisResult("TX123", List.of("event"), null, null, null);
        var metadata = new ApiMetadata("Payment API", "PaymentRequest", List.of("accountNumber"));
        var summary = new CloudWatchMetricsSummary("AWS/Lambda", "incident-analysis-lambda", 60,
                MetricsCollectionStatus.AVAILABLE, 10.0, 2.0, 20.0, 280.0, "Milliseconds");
        var metrics = new CloudWatchMetricsResult("AWS/Lambda", "FunctionName", "incident-analysis-lambda",
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T01:00:00Z"),
                MetricsCollectionStatus.AVAILABLE, List.of(), 20.0, "observed", summary);
        var generated = new RcaResponse("Missing field", List.of("event"), "Send the field", 95,
                new CloudWatchMetricsSummary("incorrect", "incorrect", 1,
                        MetricsCollectionStatus.AVAILABLE, 999.0, 0.0, 0.0, 1.0, "incorrect"));
        when(cloudWatch.analyze("TX123")).thenReturn(findings);
        when(metadataService.getMetadata()).thenReturn(metadata);
        when(metricsService.getMetrics()).thenReturn(metrics);
        when(bedrock.generateRca(findings, metadata, metrics)).thenReturn(generated);
        var service = new IncidentAnalysisService(cloudWatch, metadataService, bedrock, metricsService);

        var result = service.analyze(new IncidentRequest("INC001", "TX123"));

        assertEquals(summary, result.cloudWatchMetrics());
        assertEquals(generated.rootCause(), result.rootCause());
        assertEquals(generated.evidence(), result.evidence());
        assertEquals(generated.recommendation(), result.recommendation());
        assertEquals(generated.confidence(), result.confidence());
        var json = new ObjectMapper().valueToTree(result);
        assertEquals(5, json.size());
        assertEquals("incident-analysis-lambda", json.path("cloudWatchMetrics").path("functionName").asText());
        assertEquals(280.0, json.path("cloudWatchMetrics").path("averageDurationMs").asDouble());
    }

    @Test
    void attachesFailedStatusWhenMetricsThrowUnexpectedly() {
        var metadataService = mock(MetadataService.class);
        var metricsService = mock(CloudWatchMetricsService.class);
        var findings = new CloudWatchAnalysisResult("TX123", List.of("event"), null, null, null);
        var metadata = new ApiMetadata("Payment API", "PaymentRequest", List.of("accountNumber"));
        var generated = new RcaResponse("Missing field", List.of("event"), "Send the field", 95);
        var failure = new CloudWatchMetricsSummary("AWS/Lambda", "function", 60,
                MetricsCollectionStatus.FETCH_FAILED, null, null, null, null, "Milliseconds");
        when(cloudWatch.analyze("TX123")).thenReturn(findings);
        when(metadataService.getMetadata()).thenReturn(metadata);
        when(metricsService.getMetrics()).thenThrow(new IllegalStateException("failure"));
        when(metricsService.failureSummary()).thenReturn(failure);
        when(bedrock.generateRca(findings, metadata)).thenReturn(generated);
        var service = new IncidentAnalysisService(cloudWatch, metadataService, bedrock, metricsService);

        var result = service.analyze(new IncidentRequest("INC001", "TX123"));
        assertEquals(failure, result.cloudWatchMetrics());
        assertEquals(generated.rootCause(), result.rootCause());
    }

    @Test
    void mapsCloudWatchSdkResultsIntoLambdaResponse() {
        var client = mock(CloudWatchClient.class);
        var metadataService = mock(MetadataService.class);
        var now = Instant.parse("2026-01-01T01:00:00Z");
        var previous = now.minusSeconds(60);
        when(client.getMetricData(any(GetMetricDataRequest.class))).thenReturn(GetMetricDataResponse.builder()
                .metricDataResults(
                        MetricDataResult.builder().id("invocations").timestamps(previous, now)
                                .values(1.0, 9.0).build(),
                        MetricDataResult.builder().id("errors").timestamps(previous, now)
                                .values(0.0, 2.0).build(),
                        MetricDataResult.builder().id("duration").timestamps(previous, now)
                                .values(1000.0, 200.0).build(),
                        MetricDataResult.builder().id("duration_samples").timestamps(previous, now)
                                .values(1.0, 9.0).build()).build());
        var metricsService = new CloudWatchMetricsService(client, "AWS/Lambda", "function", 60,
                Clock.fixed(now, ZoneOffset.UTC));
        var findings = new CloudWatchAnalysisResult("TX123", List.of("event"), null, null, null);
        var metadata = new ApiMetadata("Payment API", "PaymentRequest", List.of("accountNumber"));
        when(cloudWatch.analyze("TX123")).thenReturn(findings);
        when(metadataService.getMetadata()).thenReturn(metadata);
        when(bedrock.generateRca(any(), any(), any()))
                .thenReturn(new RcaResponse("Missing field", List.of("event"), "Send the field", 95));

        var result = new IncidentAnalysisService(cloudWatch, metadataService, bedrock, metricsService)
                .analyze(new IncidentRequest("INC001", "TX123"));
        var json = new ObjectMapper().valueToTree(result).path("cloudWatchMetrics");
        assertEquals("AVAILABLE", json.path("status").asText());
        assertEquals(60, json.path("lookbackMinutes").asInt());
        assertEquals(10.0, json.path("invocations").asDouble());
        assertEquals(2.0, json.path("errors").asDouble());
        assertEquals(20.0, json.path("errorRatePercent").asDouble());
        assertEquals(280.0, json.path("averageDurationMs").asDouble());
        assertEquals("Milliseconds", json.path("unit").asText());
    }
}
