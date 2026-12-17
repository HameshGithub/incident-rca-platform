package com.company.incident.prompt;

import com.company.incident.model.BedrockRequest;
import com.company.incident.model.ApiMetadata;
import com.company.incident.model.CloudWatchAnalysisResult;
import com.company.incident.model.CloudWatchMetricsResult;
import com.company.incident.model.MetricPoint;
import com.company.incident.model.MetricSeries;
import com.company.incident.model.MetricsCollectionStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertTrue;

class RcaPromptBuilderTest {
    private final RcaPromptBuilder promptBuilder = new RcaPromptBuilder();

    @Test
    void includesIncidentFindingsAndLogData() {
        var findings = new CloudWatchAnalysisResult(
                "TX123",
                List.of("ValidationException: accountNumber is mandatory"),
                "ValidationException: accountNumber is mandatory",
                "accountNumber is mandatory",
                "/accounts"
        );

        String prompt = promptBuilder.build(new BedrockRequest("INC123", findings));

        assertTrue(prompt.contains("Incident ID: INC123"));
        assertTrue(prompt.contains("Transaction ID: TX123"));
        assertTrue(prompt.contains("accountNumber is mandatory"));
        assertTrue(prompt.contains("Endpoint: /accounts"));
        assertTrue(prompt.contains("Analyse the production incident using the supplied CloudWatch logs and API metadata."));
        assertTrue(prompt.contains("Do not invent missing information."));
        assertTrue(prompt.contains("If the evidence is insufficient"));
        assertTrue(prompt.contains("{\"rootCause\":\"\",\"evidence\":[],\"recommendation\":\"\",\"confidence\":0}"));
    }

    @Test
    void includesApiMetadataInPrompt() {
        var findings = new CloudWatchAnalysisResult(
                "TX123",
                List.of("ValidationException: accountNumber is mandatory"),
                "ValidationException",
                "accountNumber is mandatory",
                null
        );
        var metadata = new ApiMetadata(
                "Payment API",
                "PaymentRequest",
                List.of("customerId", "accountNumber")
        );

        String prompt = promptBuilder.build(findings, metadata);

        assertTrue(prompt.contains("API Name: Payment API"));
        assertTrue(prompt.contains("Request Class: PaymentRequest"));
        assertTrue(prompt.contains("Mandatory Fields: customerId, accountNumber"));
    }

    @Test
    void labelsAnalyserLambdaMetricsAndNeverPresentsThemAsPaymentEvidence() {
        var findings = new CloudWatchAnalysisResult(
                "TX123", List.of("accountNumber is mandatory"), null,
                "accountNumber is mandatory", "/accounts");
        var now = Instant.parse("2026-12-17T10:32:10Z");
        var metrics = new CloudWatchMetricsResult(
                "AWS/Lambda",
                "FunctionName",
                "incident-analysis-lambda",
                now.minusSeconds(900),
                now,
                MetricsCollectionStatus.AVAILABLE,
                List.of(
                        new MetricSeries("Invocations", "Sum", "Count",
                                List.of(new MetricPoint(now.minusSeconds(60), 100.0))),
                        new MetricSeries("Errors", "Sum", "Count",
                                List.of(new MetricPoint(now.minusSeconds(60), 2.0))),
                        new MetricSeries("Duration", "Average", "Milliseconds",
                                List.of(new MetricPoint(now.minusSeconds(60), 250.0)))
                ),
                2.0,
                "Observed CloudWatch data points in the selected 60-second-period window");

        String prompt = promptBuilder.build(new BedrockRequest(
                "INC123", findings, null, metrics));

        assertTrue(prompt.contains("Monitored resource: AWS Lambda function \"incident-analysis-lambda\""));
        assertTrue(prompt.contains("CloudWatch namespace: AWS/Lambda"));
        assertTrue(prompt.contains("Dimension: FunctionName=incident-analysis-lambda"));
        assertTrue(prompt.contains("analyser Lambda telemetry; not evidence"));
        assertTrue(prompt.contains("Lambda Errors counts failed invocations"));
        assertTrue(prompt.contains("Series Duration: statistic=Average, unit=Milliseconds"));
    }
}
