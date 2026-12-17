package com.company.incident.service;

import com.company.incident.model.CloudWatchMetricsResult;
import com.company.incident.model.CloudWatchMetricsSummary;
import com.company.incident.model.MetricPoint;
import com.company.incident.model.MetricSeries;
import com.company.incident.model.MetricsCollectionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.Dimension;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricDataRequest;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricDataResponse;
import software.amazon.awssdk.services.cloudwatch.model.Metric;
import software.amazon.awssdk.services.cloudwatch.model.MetricDataQuery;
import software.amazon.awssdk.services.cloudwatch.model.MetricDataResult;
import software.amazon.awssdk.services.cloudwatch.model.MetricStat;
import software.amazon.awssdk.services.cloudwatch.model.StatusCode;
import software.amazon.awssdk.services.cloudwatch.model.StandardUnit;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CloudWatchMetricsService {
    public static final String DEFAULT_NAMESPACE = "AWS/Lambda";
    public static final int DEFAULT_LOOKBACK_MINUTES = 15;
    private static final int MIN_LOOKBACK_MINUTES = 1;
    private static final int MAX_LOOKBACK_MINUTES = 1440;
    private static final int PERIOD_SECONDS = 60;

    private static final Logger logger = LoggerFactory.getLogger(CloudWatchMetricsService.class);

    private final CloudWatchClient cloudWatchClient;
    private final String namespace;
    private final String dimensionValue;
    private final int lookbackMinutes;
    private final Clock clock;

    public CloudWatchMetricsService(
            CloudWatchClient cloudWatchClient,
            String namespace,
            String dimensionValue,
            int lookbackMinutes
    ) {
        this(cloudWatchClient, namespace, dimensionValue, lookbackMinutes, Clock.systemUTC());
    }

    public CloudWatchMetricsService(
            CloudWatchClient cloudWatchClient,
            String namespace,
            String dimensionValue,
            int lookbackMinutes,
            Clock clock
    ) {
        if (cloudWatchClient == null) {
            throw new IllegalArgumentException("cloudWatchClient must not be null");
        }
        if (namespace == null || namespace.isBlank()) {
            throw new IllegalArgumentException("namespace must not be blank");
        }
        if (dimensionValue == null || dimensionValue.isBlank()) {
            throw new IllegalArgumentException("dimensionValue must not be blank");
        }
        if (lookbackMinutes < MIN_LOOKBACK_MINUTES || lookbackMinutes > MAX_LOOKBACK_MINUTES) {
            throw new IllegalArgumentException(
                    "lookbackMinutes must be between " + MIN_LOOKBACK_MINUTES + " and " + MAX_LOOKBACK_MINUTES);
        }
        this.cloudWatchClient = cloudWatchClient;
        this.namespace = namespace.trim();
        this.dimensionValue = dimensionValue.trim();
        this.lookbackMinutes = lookbackMinutes;
        this.clock = clock;
        logger.info("CloudWatchMetricsService initialized for namespace={}, resource=Lambda Function",
                this.namespace);
    }

    public CloudWatchMetricsResult getMetrics() {
        Instant endTime = clock.instant();
        Instant startTime = endTime.minusSeconds((long) lookbackMinutes * 60);
        return getMetrics(startTime, endTime);
    }

    CloudWatchMetricsResult getMetrics(Instant startTime, Instant endTime) {
        if (startTime == null || endTime == null) {
            throw new IllegalArgumentException("Metric window start and end times must not be null");
        }
        if (!startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("Metric window startTime must be before endTime");
        }

        MetricDataQuery invocations = metricQuery("invocations", "Invocations", "Sum");
        MetricDataQuery errors = metricQuery("errors", "Errors", "Sum");
        MetricDataQuery duration = metricQuery("duration", "Duration", "Average");
        MetricDataQuery durationSamples = metricQuery("duration_samples", "Duration", "SampleCount");

        GetMetricDataRequest request = GetMetricDataRequest.builder()
                .startTime(startTime)
                .endTime(endTime)
                .metricDataQueries(invocations, errors, duration, durationSamples)
                .build();

        Map<String, List<MetricDataResult>> results = new HashMap<>();
        try {
            Set<String> tokens = new HashSet<>();
            String nextToken = null;
            do {
                GetMetricDataResponse response = cloudWatchClient.getMetricData(
                        request.toBuilder().nextToken(nextToken).build());
                for (MetricDataResult result : response.metricDataResults()) {
                    results.computeIfAbsent(result.id(), ignored -> new ArrayList<>()).add(result);
                }
                nextToken = response.nextToken();
                if (nextToken != null && !nextToken.isBlank() && !tokens.add(nextToken)) {
                    logger.warn("CloudWatch metrics pagination returned a repeated token");
                    return failedResult(startTime, endTime, "GetMetricData pagination failed", results);
                }
            } while (nextToken != null && !nextToken.isBlank());

            MetricSeries invocationsSeries = mapSeries(results.get("invocations"), "Invocations", "Sum", "Count");
            MetricSeries errorsSeries = mapSeries(results.get("errors"), "Errors", "Sum", "Count");
            MetricSeries durationSeries = mapSeries(results.get("duration"), "Duration", "Average", "Milliseconds");
            MetricSeries durationSampleSeries =
                    mapSeries(results.get("duration_samples"), "Duration", "SampleCount", "Count");

            List<MetricSeries> series = List.of(invocationsSeries, errorsSeries, durationSeries);
            boolean hasData = series.stream().anyMatch(item -> !item.points().isEmpty());
            boolean incomplete = results.values().stream().anyMatch(CloudWatchMetricsService::isIncomplete);
            boolean missing = series.stream().anyMatch(item -> item.points().isEmpty());
            Double errorRate = isIncomplete(results.get("invocations")) || isIncomplete(results.get("errors"))
                    ? null : calculateErrorRate(invocationsSeries, errorsSeries);
            MetricsCollectionStatus status = hasData
                    ? MetricsCollectionStatus.AVAILABLE
                    : incomplete ? MetricsCollectionStatus.FETCH_FAILED : MetricsCollectionStatus.NO_DATA;
            String diagnostics = incomplete
                    ? "CloudWatch returned incomplete metric results"
                    : hasData
                            ? "Observed CloudWatch data points in the selected 60-second-period window"
                            : "No CloudWatch data points were returned for the selected window";
            CloudWatchMetricsSummary summary = summarize(startTime, endTime, status, results,
                    invocationsSeries, errorsSeries, durationSeries, durationSampleSeries);

            logger.atInfo()
                    .addKeyValue("namespace", namespace)
                    .addKeyValue("functionName", dimensionValue)
                    .addKeyValue("status", status)
                    .addKeyValue("partial", hasData && (missing || incomplete))
                    .addKeyValue("startTime", startTime)
                    .addKeyValue("endTime", endTime)
                    .addKeyValue("errorRatePercent", errorRate == null ? "unavailable" : errorRate)
                    .log("CloudWatch metrics collection completed");
            for (MetricSeries metricSeries : series) {
                String id = metricSeries.label().toLowerCase(java.util.Locale.ROOT);
                logSeries(metricSeries, status, isIncomplete(results.get(id)));
            }
            return new CloudWatchMetricsResult(
                    namespace, "FunctionName", dimensionValue, startTime, endTime,
                    status, series, errorRate, diagnostics, summary);
        } catch (AwsServiceException exception) {
            String errorCode = "Unknown";
            if (exception.awsErrorDetails() != null && exception.awsErrorDetails().errorCode() != null) {
                errorCode = exception.awsErrorDetails().errorCode();
            }
            logger.atWarn()
                    .addKeyValue("namespace", namespace)
                    .addKeyValue("dimensionValue", dimensionValue)
                    .addKeyValue("errorCode", errorCode)
                    .log("CloudWatch metrics retrieval failed");
            return failedResult(startTime, endTime, "GetMetricData failed: " + errorCode, results);
        } catch (SdkException exception) {
            logger.atWarn()
                    .addKeyValue("namespace", namespace)
                    .addKeyValue("dimensionValue", dimensionValue)
                    .log("CloudWatch metrics SDK retrieval failed");
            return failedResult(startTime, endTime, "GetMetricData failed: SDK error", results);
        }
    }

    private CloudWatchMetricsResult failedResult(
            Instant startTime,
            Instant endTime,
            String diagnostics,
            Map<String, List<MetricDataResult>> results
    ) {
        List<MetricSeries> series = List.of(
                mapSeries(results.get("invocations"), "Invocations", "Sum", "Count"),
                mapSeries(results.get("errors"), "Errors", "Sum", "Count"),
                mapSeries(results.get("duration"), "Duration", "Average", "Milliseconds"));
        boolean hasData = series.stream().anyMatch(item -> !item.points().isEmpty());
        logger.atInfo()
                .addKeyValue("namespace", namespace)
                .addKeyValue("functionName", dimensionValue)
                .addKeyValue("status", MetricsCollectionStatus.FETCH_FAILED)
                .addKeyValue("partial", hasData)
                .addKeyValue("startTime", startTime)
                .addKeyValue("endTime", endTime)
                .log("CloudWatch metrics collection completed");
        if (hasData) {
            for (MetricSeries item : series) {
                logSeries(item, MetricsCollectionStatus.FETCH_FAILED, true);
            }
        }
        return new CloudWatchMetricsResult(namespace, "FunctionName", dimensionValue,
                startTime, endTime, MetricsCollectionStatus.FETCH_FAILED,
                hasData ? series : List.of(), null, diagnostics, failureSummary());
    }

    public CloudWatchMetricsSummary failureSummary() {
        return new CloudWatchMetricsSummary(namespace, dimensionValue, lookbackMinutes,
                MetricsCollectionStatus.FETCH_FAILED, null, null, null, null, "Milliseconds");
    }

    private CloudWatchMetricsSummary summarize(
            Instant startTime,
            Instant endTime,
            MetricsCollectionStatus status,
            Map<String, List<MetricDataResult>> results,
            MetricSeries invocations,
            MetricSeries errors,
            MetricSeries duration,
            MetricSeries durationSamples
    ) {
        Double totalInvocations = isIncomplete(results.get("invocations")) ? null : total(invocations);
        Double totalErrors = isIncomplete(results.get("errors")) ? null : total(errors);
        Double errorRate = totalInvocations == null || totalErrors == null
                ? null : calculateErrorRate(invocations, errors);
        Double averageDuration = isIncomplete(results.get("duration"))
                || isIncomplete(results.get("duration_samples"))
                ? null : weightedAverage(duration, durationSamples);
        int windowMinutes = Math.toIntExact(java.time.Duration.between(startTime, endTime).toMinutes());
        return new CloudWatchMetricsSummary(namespace, dimensionValue, windowMinutes, status,
                totalInvocations, totalErrors, errorRate, averageDuration, "Milliseconds");
    }

    private static Double total(MetricSeries series) {
        Set<Instant> timestamps = new HashSet<>();
        double sum = 0;
        for (MetricPoint point : series.points()) {
            if (!timestamps.add(point.timestamp()) || !Double.isFinite(point.value()) || point.value() < 0) {
                return null;
            }
            sum += point.value();
        }
        return timestamps.isEmpty() || !Double.isFinite(sum) ? null : sum;
    }

    private static Double weightedAverage(MetricSeries averages, MetricSeries samples) {
        if (total(samples) == null || total(averages) == null) {
            return null;
        }
        Map<Instant, Double> weights = new HashMap<>();
        samples.points().forEach(point -> weights.put(point.timestamp(), point.value()));
        if (weights.size() != averages.points().size()) {
            return null;
        }
        double weightedSum = 0;
        double totalSamples = 0;
        for (MetricPoint point : averages.points()) {
            Double weight = weights.get(point.timestamp());
            if (weight == null || weight <= 0) {
                return null;
            }
            weightedSum += point.value() * weight;
            totalSamples += weight;
        }
        double average = weightedSum / totalSamples;
        return Double.isFinite(average) ? average : null;
    }

    private void logSeries(MetricSeries series, MetricsCollectionStatus status, boolean incomplete) {
        if (series.points().isEmpty()) {
            logger.atInfo()
                    .addKeyValue("namespace", namespace)
                    .addKeyValue("functionName", dimensionValue)
                    .addKeyValue("status", status)
                    .addKeyValue("metricName", series.label())
                    .addKeyValue("statistic", series.statistic())
                    .addKeyValue("unit", series.unit())
                    .addKeyValue("metricStatus", incomplete ? "INCOMPLETE" : "NO_DATA")
                    .log("CloudWatch metric has no datapoints");
            return;
        }
        for (MetricPoint point : series.points()) {
            logger.atInfo()
                    .addKeyValue("namespace", namespace)
                    .addKeyValue("functionName", dimensionValue)
                    .addKeyValue("status", status)
                    .addKeyValue("metricName", series.label())
                    .addKeyValue("metricValue", point.value())
                    .addKeyValue("timestamp", point.timestamp())
                    .addKeyValue("statistic", series.statistic())
                    .addKeyValue("unit", series.unit())
                    .addKeyValue("metricStatus", incomplete ? "INCOMPLETE" : "AVAILABLE")
                    .log("CloudWatch metric datapoint");
        }
    }

    private static boolean isIncomplete(List<MetricDataResult> results) {
        if (results == null || results.isEmpty()) {
            return false;
        }
        MetricDataResult last = results.get(results.size() - 1);
        return last.statusCode() != null && last.statusCode() != StatusCode.COMPLETE
                || results.stream().anyMatch(result -> result.timestamps().size() != result.values().size());
    }

    private MetricDataQuery metricQuery(String id, String metricName, String statistic) {
        Metric metric = Metric.builder()
                .namespace(namespace)
                .metricName(metricName)
                .dimensions(Dimension.builder().name("FunctionName").value(dimensionValue).build())
                .build();
        MetricStat metricStat = MetricStat.builder()
                .metric(metric)
                .period(PERIOD_SECONDS)
                .stat(statistic)
                .unit("Duration".equals(metricName) ? StandardUnit.MILLISECONDS : StandardUnit.COUNT)
                .build();
        return MetricDataQuery.builder()
                .id(id)
                .metricStat(metricStat)
                .returnData(true)
                .build();
    }

    private static MetricSeries mapSeries(
            List<MetricDataResult> results,
            String label,
            String statistic,
            String fallbackUnit
    ) {
        if (results == null) {
            return new MetricSeries(label, statistic, fallbackUnit, List.of());
        }
        List<MetricPoint> points = new ArrayList<>();
        for (MetricDataResult result : results) {
            List<Instant> timestamps = result.timestamps();
            List<Double> values = result.values();
            int pointCount = Math.min(timestamps.size(), values.size());
            for (int index = 0; index < pointCount; index++) {
                if (timestamps.get(index) != null && values.get(index) != null) {
                    points.add(new MetricPoint(timestamps.get(index), values.get(index)));
                }
            }
        }
        points.sort(Comparator.comparing(MetricPoint::timestamp));
        return new MetricSeries(label, statistic, fallbackUnit, points);
    }

    static Double calculateErrorRate(MetricSeries invocations, MetricSeries errors) {
        Set<Instant> invocationTimes = new HashSet<>();
        Set<Instant> errorTimes = new HashSet<>();
        invocations.points().forEach(point -> invocationTimes.add(point.timestamp()));
        errors.points().forEach(point -> errorTimes.add(point.timestamp()));
        if (invocationTimes.isEmpty() || !invocationTimes.equals(errorTimes)
                || invocationTimes.size() != invocations.points().size()
                || errorTimes.size() != errors.points().size()) {
            return null;
        }
        double invocationTotal = invocations.points().stream().mapToDouble(MetricPoint::value).sum();
        if (invocationTotal <= 0) {
            return null;
        }
        double errorTotal = errors.points().stream().mapToDouble(MetricPoint::value).sum();
        return errorTotal * 100.0 / invocationTotal;
    }
}
