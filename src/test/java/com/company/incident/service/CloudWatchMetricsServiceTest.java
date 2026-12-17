package com.company.incident.service;

import com.company.incident.model.CloudWatchMetricsResult;
import com.company.incident.model.MetricSeries;
import com.company.incident.model.MetricPoint;
import com.company.incident.model.MetricsCollectionStatus;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricDataRequest;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricDataResponse;
import software.amazon.awssdk.services.cloudwatch.model.MetricDataResult;
import software.amazon.awssdk.services.cloudwatch.model.MetricDataQuery;
import software.amazon.awssdk.services.cloudwatch.model.CloudWatchException;
import software.amazon.awssdk.services.cloudwatch.model.StatusCode;
import software.amazon.awssdk.services.cloudwatch.model.StandardUnit;
import software.amazon.awssdk.core.exception.SdkClientException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CloudWatchMetricsServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-17T10:32:10Z");

    @Test
    void buildsMetricDataRequestAndMapsPointsInTimestampOrder() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        when(client.getMetricData(any(GetMetricDataRequest.class))).thenReturn(GetMetricDataResponse.builder()
                .metricDataResults(
                        MetricDataResult.builder().id("duration").label("Duration")
                                .timestamps(List.of(NOW, NOW.minusSeconds(60)))
                                .values(List.of(250.0, 200.0)).build(),
                        MetricDataResult.builder().id("errors").label("Errors")
                                .timestamps(List.of(NOW.minusSeconds(60))).values(List.of(2.0)).build(),
                        MetricDataResult.builder().id("invocations").label("Invocations")
                                .timestamps(List.of(NOW.minusSeconds(60))).values(List.of(100.0)).build())
                .build());
        CloudWatchMetricsService service = new CloudWatchMetricsService(
                client, "AWS/Lambda", "incident-analysis-lambda", 15,
                Clock.fixed(NOW, ZoneOffset.UTC));

        CloudWatchMetricsResult result = service.getMetrics();

        assertEquals(MetricsCollectionStatus.AVAILABLE, result.status());
        assertEquals("AWS/Lambda", result.namespace());
        assertEquals("FunctionName", result.dimensionName());
        assertEquals("incident-analysis-lambda", result.dimensionValue());
        assertEquals(2.0, result.errorRatePercent());
        var duration = result.series().stream()
                .filter(series -> series.label().equals("Duration"))
                .findFirst().orElseThrow();
        assertEquals(List.of(NOW.minusSeconds(60), NOW), duration.points().stream()
                .map(point -> point.timestamp()).toList());
        assertEquals("Milliseconds", duration.unit());

        ArgumentCaptor<GetMetricDataRequest> request = ArgumentCaptor.forClass(GetMetricDataRequest.class);
        verify(client).getMetricData(request.capture());
        assertEquals(NOW.minusSeconds(15 * 60), request.getValue().startTime());
        assertEquals(NOW, request.getValue().endTime());
        assertEquals(60, request.getValue().metricDataQueries().get(0).metricStat().period());
        for (MetricDataQuery query : request.getValue().metricDataQueries()) {
            assertEquals("AWS/Lambda", query.metricStat().metric().namespace());
            assertEquals("FunctionName",
                    query.metricStat().metric().dimensions().get(0).name());
            assertEquals("incident-analysis-lambda",
                    query.metricStat().metric().dimensions().get(0).value());
            assertEquals(query.metricStat().metric().metricName().equals("Duration")
                            ? StandardUnit.MILLISECONDS : StandardUnit.COUNT,
                    query.metricStat().unit());
        }
        var sampleQuery = request.getValue().metricDataQueries().stream()
                .filter(query -> query.id().equals("duration_samples")).findFirst().orElseThrow();
        assertEquals("Duration", sampleQuery.metricStat().metric().metricName());
        assertEquals("SampleCount", sampleQuery.metricStat().stat());
    }

    @Test
    void returnsNoDataWhenAllSeriesAreEmpty() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        when(client.getMetricData(any(GetMetricDataRequest.class))).thenReturn(
                GetMetricDataResponse.builder().metricDataResults(List.of()).build());
        CloudWatchMetricsService service = new CloudWatchMetricsService(
                client, "AWS/Lambda", "incident-analysis-lambda", 15,
                Clock.fixed(NOW, ZoneOffset.UTC));

        CloudWatchMetricsResult result = service.getMetrics();

        assertEquals(MetricsCollectionStatus.NO_DATA, result.status());
        assertNull(result.errorRatePercent());
        assertTrue(result.series().stream().allMatch(series -> series.points().isEmpty()));
        assertTrue(result.diagnostics().contains("No CloudWatch data points"));
    }

    @Test
    void returnsFetchFailedWithoutInventingZeroValues() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        CloudWatchException exception = (CloudWatchException) CloudWatchException.builder()
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("ThrottlingException").build())
                .build();
        when(client.getMetricData(any(GetMetricDataRequest.class))).thenThrow(exception);
        CloudWatchMetricsService service = new CloudWatchMetricsService(
                client, "AWS/Lambda", "incident-analysis-lambda", 15,
                Clock.fixed(NOW, ZoneOffset.UTC));

        CloudWatchMetricsResult result = service.getMetrics();

        assertEquals(MetricsCollectionStatus.FETCH_FAILED, result.status());
        assertTrue(result.series().isEmpty());
        assertTrue(result.diagnostics().contains("ThrottlingException"));
        assertNull(result.errorRatePercent());
    }

    @Test
    void errorRateIsUnavailableWhenInvocationsAreZero() {
        MetricSeries invocations = new MetricSeries(
                "Invocations", "Sum", "Count",
                List.of(new com.company.incident.model.MetricPoint(NOW, 0.0)));
        MetricSeries errors = new MetricSeries(
                "Errors", "Sum", "Count",
                List.of(new com.company.incident.model.MetricPoint(NOW, 0.0)));

        assertNull(CloudWatchMetricsService.calculateErrorRate(invocations, errors));
    }

    @Test
    void errorRateRequiresObservedMatchingPeriodsAndAcceptsObservedZeroErrors() {
        MetricSeries invocations = new MetricSeries("Invocations", "Sum", "Count",
                List.of(new MetricPoint(NOW, 10.0)));
        MetricSeries noErrors = new MetricSeries("Errors", "Sum", "Count", List.of());
        MetricSeries lateErrors = new MetricSeries("Errors", "Sum", "Count",
                List.of(new MetricPoint(NOW.minusSeconds(60), 0.0)));
        MetricSeries observedZero = new MetricSeries("Errors", "Sum", "Count",
                List.of(new MetricPoint(NOW, 0.0)));
        assertNull(CloudWatchMetricsService.calculateErrorRate(invocations, noErrors));
        assertNull(CloudWatchMetricsService.calculateErrorRate(invocations, lateErrors));
        assertEquals(0.0, CloudWatchMetricsService.calculateErrorRate(invocations, observedZero));
    }

    @Test
    void combinesPaginatedResultsAndUsesLastCompletionStatus() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        when(client.getMetricData(any(GetMetricDataRequest.class)))
                .thenReturn(GetMetricDataResponse.builder().nextToken("next-page").metricDataResults(
                        MetricDataResult.builder().id("invocations").statusCode(StatusCode.PARTIAL_DATA)
                                .timestamps(NOW.minusSeconds(60)).values(10.0).build(),
                        MetricDataResult.builder().id("errors").statusCode(StatusCode.PARTIAL_DATA)
                                .timestamps(NOW.minusSeconds(60)).values(1.0).build()).build())
                .thenReturn(GetMetricDataResponse.builder().metricDataResults(
                        MetricDataResult.builder().id("invocations").statusCode(StatusCode.COMPLETE)
                                .timestamps(NOW).values(10.0).build(),
                        MetricDataResult.builder().id("errors").statusCode(StatusCode.COMPLETE)
                                .timestamps(NOW).values(1.0).build()).build());
        var service = new CloudWatchMetricsService(client, "AWS/Lambda", "function", 60,
                Clock.fixed(NOW, ZoneOffset.UTC));
        CloudWatchMetricsResult result = service.getMetrics();
        assertEquals(MetricsCollectionStatus.AVAILABLE, result.status());
        assertEquals(2, result.series().get(0).points().size());
        assertEquals(10.0, result.errorRatePercent());
        ArgumentCaptor<GetMetricDataRequest> requests = ArgumentCaptor.forClass(GetMetricDataRequest.class);
        verify(client, org.mockito.Mockito.times(2)).getMetricData(requests.capture());
        assertEquals("next-page", requests.getAllValues().get(1).nextToken());
    }

    @Test
    void incompleteResultsDoNotProduceErrorRateOrFalseNoData() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        when(client.getMetricData(any(GetMetricDataRequest.class)))
                .thenReturn(GetMetricDataResponse.builder().metricDataResults(
                        MetricDataResult.builder().id("invocations").timestamps(NOW).values(10.0).build(),
                        MetricDataResult.builder().id("errors").statusCode(StatusCode.PARTIAL_DATA)
                                .timestamps(NOW).values(1.0).build()).build())
                .thenReturn(GetMetricDataResponse.builder().metricDataResults(
                        MetricDataResult.builder().id("invocations").statusCode(StatusCode.INTERNAL_ERROR)
                                .build()).build());
        var service = new CloudWatchMetricsService(client, "AWS/Lambda", "function", 60,
                Clock.fixed(NOW, ZoneOffset.UTC));
        var partial = service.getMetrics();
        assertEquals(MetricsCollectionStatus.AVAILABLE, partial.status());
        assertNull(partial.errorRatePercent());
        assertTrue(partial.diagnostics().contains("incomplete"));
        assertEquals(MetricsCollectionStatus.FETCH_FAILED, service.getMetrics().status());
    }

    @Test
    void retainsObservedPointsIfALaterPageFails() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        when(client.getMetricData(any(GetMetricDataRequest.class)))
                .thenReturn(GetMetricDataResponse.builder().nextToken("next-page").metricDataResults(
                        MetricDataResult.builder().id("invocations").statusCode(StatusCode.PARTIAL_DATA)
                                .timestamps(NOW).values(10.0).build()).build())
                .thenThrow(SdkClientException.builder().message("private failure").build());
        var service = new CloudWatchMetricsService(client, "AWS/Lambda", "function", 60,
                Clock.fixed(NOW, ZoneOffset.UTC));
        var result = service.getMetrics();
        assertEquals(MetricsCollectionStatus.FETCH_FAILED, result.status());
        assertEquals(List.of(new MetricPoint(NOW, 10.0)), result.series().get(0).points());
        assertNull(result.errorRatePercent());
        assertTrue(result.diagnostics().contains("SDK error"));
    }

    @Test
    void summarizesTotalsAndDurationWeightedByDurationSampleCounts() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        Instant earlier = NOW.minusSeconds(60);
        when(client.getMetricData(any(GetMetricDataRequest.class))).thenReturn(GetMetricDataResponse.builder()
                .metricDataResults(
                        MetricDataResult.builder().id("invocations").timestamps(NOW, earlier)
                                .values(9.0, 1.0).build(),
                        MetricDataResult.builder().id("errors").timestamps(earlier, NOW)
                                .values(0.0, 2.0).build(),
                        MetricDataResult.builder().id("duration").timestamps(NOW, earlier)
                                .values(200.0, 1000.0).build(),
                        MetricDataResult.builder().id("duration_samples").timestamps(earlier, NOW)
                                .values(1.0, 9.0).build())
                .build());
        var service = new CloudWatchMetricsService(client, "AWS/Lambda", "function", 60,
                Clock.fixed(NOW, ZoneOffset.UTC));
        var summary = service.getMetrics().summary();
        assertEquals("AWS/Lambda", summary.namespace());
        assertEquals("function", summary.functionName());
        assertEquals(60, summary.lookbackMinutes());
        assertEquals(MetricsCollectionStatus.AVAILABLE, summary.status());
        assertEquals(10.0, summary.invocations());
        assertEquals(2.0, summary.errors());
        assertEquals(20.0, summary.errorRatePercent());
        assertEquals(280.0, summary.averageDurationMs());
        assertEquals("Milliseconds", summary.unit());
    }

    @Test
    void returnsNullForMissingOrIncompleteSummaryValues() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        when(client.getMetricData(any(GetMetricDataRequest.class)))
                .thenReturn(GetMetricDataResponse.builder().metricDataResults(
                        MetricDataResult.builder().id("invocations").timestamps(NOW).values(10.0).build(),
                        MetricDataResult.builder().id("errors").statusCode(StatusCode.PARTIAL_DATA)
                                .timestamps(NOW).values(1.0).build(),
                        MetricDataResult.builder().id("duration").timestamps(NOW).values(200.0).build(),
                        MetricDataResult.builder().id("duration_samples").timestamps(NOW.minusSeconds(60))
                                .values(1.0).build()).build())
                .thenReturn(GetMetricDataResponse.builder().build())
                .thenThrow(SdkClientException.builder().message("unavailable").build());
        var service = new CloudWatchMetricsService(client, "AWS/Lambda", "function", 60,
                Clock.fixed(NOW, ZoneOffset.UTC));
        var partial = service.getMetrics().summary();
        assertEquals(10.0, partial.invocations());
        assertNull(partial.errors());
        assertNull(partial.errorRatePercent());
        assertNull(partial.averageDurationMs());
        var empty = service.getMetrics().summary();
        assertEquals(MetricsCollectionStatus.NO_DATA, empty.status());
        assertNull(empty.invocations());
        assertNull(empty.errors());
        assertNull(empty.errorRatePercent());
        assertNull(empty.averageDurationMs());
        var failed = service.getMetrics().summary();
        assertEquals(MetricsCollectionStatus.FETCH_FAILED, failed.status());
        assertEquals(60, failed.lookbackMinutes());
        assertNull(failed.invocations());
        assertNull(failed.errors());
        assertNull(failed.errorRatePercent());
        assertNull(failed.averageDurationMs());
    }

    @Test
    void reportsZeroOnlyWhenObservedAndHandlesMismatchedPeriods() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        when(client.getMetricData(any(GetMetricDataRequest.class)))
                .thenReturn(GetMetricDataResponse.builder().metricDataResults(
                        MetricDataResult.builder().id("invocations").timestamps(NOW).values(0.0).build(),
                        MetricDataResult.builder().id("errors").timestamps(NOW).values(0.0).build()).build())
                .thenReturn(GetMetricDataResponse.builder().metricDataResults(
                        MetricDataResult.builder().id("invocations").timestamps(NOW).values(2.0).build(),
                        MetricDataResult.builder().id("errors").timestamps(NOW.minusSeconds(60))
                                .values(1.0).build()).build());
        var service = new CloudWatchMetricsService(client, "AWS/Lambda", "function", 60,
                Clock.fixed(NOW, ZoneOffset.UTC));
        var zero = service.getMetrics().summary();
        assertEquals(0.0, zero.invocations());
        assertEquals(0.0, zero.errors());
        assertNull(zero.errorRatePercent());
        var mismatch = service.getMetrics().summary();
        assertEquals(2.0, mismatch.invocations());
        assertEquals(1.0, mismatch.errors());
        assertNull(mismatch.errorRatePercent());
    }

    @Test
    void serializesUnavailableNumericFieldsAsJsonNull() {
        CloudWatchClient client = mock(CloudWatchClient.class);
        when(client.getMetricData(any(GetMetricDataRequest.class)))
                .thenReturn(GetMetricDataResponse.builder().build());
        var service = new CloudWatchMetricsService(client, "AWS/Lambda", "function", 60,
                Clock.fixed(NOW, ZoneOffset.UTC));
        var json = new ObjectMapper().valueToTree(service.getMetrics().summary());
        assertEquals("NO_DATA", json.path("status").asText());
        for (String field : List.of("invocations", "errors", "errorRatePercent", "averageDurationMs")) {
            assertTrue(json.has(field));
            assertTrue(json.get(field).isNull());
        }
    }
}
