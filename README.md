# AI Incident Analysis Platform

Phase 1 analyses validation-related production incidents and produces a structured
root cause analysis using AWS CloudWatch Logs, S3 metadata, and Amazon Bedrock.

## Overview

The existing `incident-analysis-lambda` accepts an incident ID and transaction ID,
searches configured CloudWatch log groups, reads API metadata from S3, enriches
an Amazon Nova Micro prompt, and returns a structured RCA.

The business scenario is a missing mandatory request field, for example:

```text
ValidationException: accountNumber is mandatory
```

The analysis flow is:

1. Validate the Lambda request.
2. Search CloudWatch Logs using `transactionId`.
3. Extract the exception, validation error, endpoint, and matching log messages.
4. Read `payment-api-metadata.json` from S3.
5. Enrich the Bedrock prompt with the CloudWatch findings and API metadata.
6. Invoke `amazon.nova-micro-v1:0`.
7. Validate and return the structured RCA response.

## Technology

- Java 25
- Maven 3.9+
- AWS SDK for Java v2
- AWS Lambda Java Core
- Amazon Bedrock Runtime
- Amazon CloudWatch Logs
- Amazon CloudWatch Metrics
- Amazon S3
- Jackson
- SLF4J and Log4j2
- JUnit 5 and Mockito

## Project Structure

```text
src/main/java/com/company/incident
├── configuration
│   └── LambdaConfiguration.java
├── exception
│   ├── BedrockInvocationException.java
│   ├── CloudWatchQueryException.java
│   ├── IncidentAnalysisException.java
│   └── MetadataReadException.java
├── handler
│   └── IncidentAnalysisLambdaHandler.java
├── model
│   ├── ApiMetadata.java
│   ├── BedrockRequest.java
│   ├── CloudWatchAnalysisResult.java
│   ├── CloudWatchMetricsResult.java
│   ├── MetricPoint.java
│   ├── MetricSeries.java
│   ├── MetricsCollectionStatus.java
│   ├── IncidentRequest.java
│   └── RcaResponse.java
├── prompt
│   └── RcaPromptBuilder.java
└── service
    ├── BedrockRcaService.java
    ├── CloudWatchAnalysisService.java
    ├── CloudWatchMetricsService.java
    ├── IncidentAnalysisService.java
    └── MetadataService.java
```

## Lambda Handler

Configure the AWS Lambda with:

```text
com.company.incident.handler.IncidentAnalysisLambdaHandler::handleRequest
```

The handler:

- Receives `IncidentRequest`
- Creates Lambda log context with the AWS request ID when available
- Calls `IncidentAnalysisService`
- Returns `RcaResponse`
- Logs request, success, and failure steps

## Application Components

### `CloudWatchAnalysisService`

Queries each configured CloudWatch log group for events matching `transactionId`.
It extracts:

- Exception
- Validation error
- Endpoint
- Matching log messages

Method:

```java
CloudWatchAnalysisResult analyse(String transactionId)
```

The implementation logs the start, configuration, query pages, extracted findings,
and CloudWatch failures.

### `MetadataService`

Reads and deserializes:

```text
s3://ai-incident-analysis-metadata/payment-api-metadata.json
```

Example metadata:

```json
{
  "apiName": "Payment API",
  "requestClass": "PaymentRequest",
  "mandatoryFields": [
    "customerId",
    "accountNumber"
  ]
}
```

Method:

```java
ApiMetadata getMetadata()
```

The implementation uses AWS SDK v2 `S3Client`, validates the returned metadata,
and wraps S3 or JSON failures in `MetadataReadException`.

### `ApiMetadata`

Immutable Java record:

```java
public record ApiMetadata(
        String apiName,
        String requestClass,
        List<String> mandatoryFields
) {}
```

### `BedrockRcaService`

Builds the RCA prompt and invokes Amazon Nova Micro using
`software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient`.

Method:

```java
RcaResponse generateRca(
        CloudWatchAnalysisResult analysis,
        ApiMetadata metadata
)
```

The service parses Bedrock JSON, validates all fields, and wraps SDK or parsing
failures in `BedrockInvocationException`.

### `IncidentAnalysisService`

Coordinates the complete analysis:

1. Validate the incident request.
2. Query CloudWatch Logs.
3. Read API metadata from S3.
4. Generate the RCA with Bedrock.
5. Return the response.

## RCA Prompt

The prompt identifies the model as a Senior Production Support Engineer and requires:

1. Use CloudWatch logs and API metadata as evidence
2. Explain the root cause in business language
3. Provide supporting evidence
4. Recommend a corrective action
5. Use a confidence score from 0 to 100
6. State when evidence is insufficient instead of inventing details

It includes the CloudWatch error and API metadata as untrusted evidence:

```text
You are a Senior Production Support Engineer.

Analyse the production incident using the supplied CloudWatch logs and API metadata.

CloudWatch Error:
{{ERROR}}

API Metadata:
{{METADATA}}

Use the API metadata to validate the findings.
Do not invent missing information.
If evidence is insufficient, state that clearly.
Return JSON only:
{"rootCause":"","evidence":[],"recommendation":"","confidence":0}
```

## Request and Response

Request:

```json
{
  "incidentId": "INC123",
  "transactionId": "TX123"
}
```

Response:

```json
{
  "rootCause": "Mandatory field accountNumber is missing",
  "evidence": [
    "PaymentRequest requires accountNumber",
    "ValidationException reports that accountNumber is mandatory"
  ],
  "recommendation": "Include accountNumber in the payment request payload before sending it to the API.",
  "confidence": 95
}
```

`confidence` must be an integer between `0` and `100`.

When metrics collection is configured, the response also includes
`cloudWatchMetrics` with `namespace`, `functionName`, `lookbackMinutes`, `status`,
`invocations`, `errors`, `errorRatePercent`, `averageDurationMs`, and `unit`.
The object is populated from CloudWatch, not from Bedrock output. The example
above omits it because responses without a metrics service retain the Phase 1
shape.

Invocation and error values are sums of observed 60-second `Sum` datapoints in
the selected window. Error rate is available only when both series have matching
periods and total invocations are positive. Duration is the weighted mean of
the per-period `Average` datapoints using CloudWatch Duration `SampleCount`;
it is unavailable when these series do not match. Numeric values are `null`
when unavailable or incomplete, not assumed zero. `unit` is `Milliseconds`
for `averageDurationMs`; invocations and errors are counts and error rate is a
percentage. `AVAILABLE` may include individually unavailable values.

## Environment Configuration

| Environment variable | Required | Description |
| --- | --- | --- |
| `INCIDENT_LOG_GROUPS` | Yes | Comma-separated CloudWatch Log Group names |
| `BEDROCK_MODEL_ID` | Yes | Bedrock model ID, such as `amazon.nova-micro-v1:0` |
| `METADATA_BUCKET` | No | S3 metadata bucket; preferred name, default is `ai-incident-analysis-metadata` |
| `METADATA_FILE` | No | S3 metadata key; preferred name, default is `payment-api-metadata.json` |
| `METRICS_NAMESPACE` | No | Metrics namespace; default is `AWS/Lambda` |
| `METRICS_FUNCTION_NAME` | No | `FunctionName` dimension; default is `incident-analysis-lambda` |
| `METRICS_LOOKBACK_MINUTES` | No | Window size from 1 to 1440 minutes; default is `15` |
| `AWS_LAMBDA_LOG_FORMAT` | No | `TEXT` or `JSON` |
| `AWS_LAMBDA_LOG_LEVEL` | No | Log4j level, such as `INFO` or `DEBUG` |

For backward compatibility, `API_METADATA_BUCKET` and `API_METADATA_KEY` remain
accepted fallbacks when the preferred `METADATA_BUCKET` and `METADATA_FILE`
variables are absent.

AWS region and credentials must be supplied through the standard AWS SDK provider
chain. Configure the existing Lambda execution role with:

- `logs:FilterLogEvents` for configured CloudWatch log groups
- `s3:GetObject` for the API metadata object
- `bedrock:InvokeModel` for the configured Amazon Nova Micro model
- `cloudwatch:GetMetricData` and `cloudwatch:ListMetrics` for metrics

No Terraform, CDK, CloudFormation, SAM, or additional Lambda resources are created
by this application.

## CloudWatch Metrics

Phase 2 uses `GetMetricData` for three AWS/Lambda metrics with a 60-second period:

| Metric | Statistic | Unit |
| --- | --- | --- |
| `Invocations` | `Sum` | Count |
| `Errors` | `Sum` | Count |
| `Duration` | `Average` | Milliseconds |
| `Duration` | `SampleCount` | Count of duration samples (queried with Milliseconds unit) |

The initial proof query targets:

```text
Namespace: AWS/Lambda
Dimension: FunctionName=incident-analysis-lambda
Window: METRICS_LOOKBACK_MINUTES (15 minutes by default)
```

These values describe the **incident analyser Lambda**, not the Payment API or
payment-service Lambda. The Bedrock prompt labels them as observed analyser
telemetry and does not infer a payment outage from them.

Metric collection is best-effort. `NO_DATA` means no datapoints were returned;
it does not mean zero invocations or zero errors. `FETCH_FAILED` means retrieval
failed and the diagnostic is returned without breaking the existing Logs/S3/Bedrock
RCA. An error rate is calculated only when the observed invocation and error
periods match and total invocations are greater than zero. Lambda `Errors` counts failed invocations, not business-level errors in
successful HTTP or JSON responses.

At INFO level, each observed datapoint is logged as `CloudWatch metric datapoint`
with its metric name, value, timestamp, statistic, unit, namespace, function name
and collection status. The collection summary includes `partial=true` if some
series are missing or incomplete. Missing series are logged as `NO_DATA`, not
zero; an incomplete CloudWatch result is labelled `INCOMPLETE`. Metrics queries
filter on the standard Lambda units `Count` and `Milliseconds`.

### AWS Console metrics walkthrough

1. Confirm the existing Lambda environment variables contain `METRICS_NAMESPACE`,
   `METRICS_FUNCTION_NAME`, and `METRICS_LOOKBACK_MINUTES`.
2. Open CloudWatch > Metrics > All metrics > Lambda > By Function Name.
3. Select `incident-analysis-lambda` and verify `Invocations`, `Errors`, and
   `Duration` datapoints.
4. Invoke the existing Lambda with `{"incidentId":"INC001","transactionId":"TX123"}`.
5. Verify the RCA still identifies `accountNumber` as missing from the transaction
   logs and payment API metadata.
6. Open CloudWatch Logs > Log groups > `/aws/lambda/incident-analysis-lambda`,
   select the recent invocation's log stream, and search for `CloudWatch metric`.
   Check its datapoint entries and `CloudWatch metrics collection completed` summary.
   The AWS request ID associates the entries with the invocation. No metrics are
   fabricated when data is absent or retrieval fails.
7. Inspect the Lambda test response's `cloudWatchMetrics` object. Confirm its
   `status` and values against CloudWatch Metrics for the same function and
   lookback window. A missing or late series can result in `null` values.

The existing log workflow continues to use `INCIDENT_LOG_GROUPS`.
`LOG_GROUP_NAME` is a separate environment setting and is not used by the
Phase 1 implementation unless `INCIDENT_LOG_GROUPS` is changed explicitly.

## Logging

All application classes use SLF4J logging for:

- Initialization
- Method entry and processing steps
- Configuration validation
- AWS SDK calls
- Successful results
- Failures and thrown exceptions

The Lambda uses the AWS Lambda Log4j2 appender and includes the AWS request ID
when available.

Set `AWS_LAMBDA_LOG_LEVEL=DEBUG` for detailed processing logs. Avoid enabling DEBUG
in environments where detailed prompt or incident data should not be retained.

## Build and Test

```shell
mvn test
mvn package
```

The build creates:

```text
target/incident-analysis-platform-1.0.0-SNAPSHOT.jar
```

This is the shaded Lambda deployment artifact.

Run tests with Java 25 and Maven 3.9 or later.

## Unit Tests

Tests cover:

- CloudWatch log extraction and pagination
- S3 metadata deserialization and failures
- Prompt metadata enrichment
- Bedrock structured response parsing
- Incident analysis orchestration
- Lambda configuration
- Lambda handler behavior
- Structured and text logging configuration

The configured JaCoCo bundle line-coverage minimum is `80%`.

## Scope

Included:

- Validation incident analysis
- CloudWatch transaction search
- S3 API metadata enrichment
- Amazon Nova Micro RCA generation
- Structured JSON output
- Production-support logging

Not included:

- Infrastructure provisioning
- Additional Lambda functions
- GitHub repository analysis
- Deployment correlation
- Historical incident correlation
- ServiceNow integration
- Automated remediation
