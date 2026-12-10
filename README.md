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
│   ├── IncidentRequest.java
│   └── RcaResponse.java
├── prompt
│   └── RcaPromptBuilder.java
└── service
    ├── BedrockRcaService.java
    ├── CloudWatchAnalysisService.java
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

1. Root Cause
2. Supporting Evidence
3. Recommendation
4. Confidence Score

It includes the CloudWatch error and API metadata as untrusted evidence:

```text
You are a Senior Production Support Engineer.

Analyse the production incident.

CloudWatch Error:
{{ERROR}}

API Metadata:
{{METADATA}}

Provide:
1. Root Cause
2. Supporting Evidence
3. Recommendation
4. Confidence Score

Return valid JSON only.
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

## Environment Configuration

| Environment variable | Required | Description |
| --- | --- | --- |
| `INCIDENT_LOG_GROUPS` | Yes | Comma-separated CloudWatch Log Group names |
| `BEDROCK_MODEL_ID` | Yes | Bedrock model ID, such as `amazon.nova-micro-v1:0` |
| `API_METADATA_BUCKET` | No | S3 metadata bucket; default is `ai-incident-analysis-metadata` |
| `API_METADATA_KEY` | No | S3 metadata key; default is `payment-api-metadata.json` |
| `AWS_LAMBDA_LOG_FORMAT` | No | `TEXT` or `JSON` |
| `AWS_LAMBDA_LOG_LEVEL` | No | Log4j level, such as `INFO` or `DEBUG` |

AWS region and credentials must be supplied through the standard AWS SDK provider
chain. Configure the existing Lambda execution role with:

- `logs:FilterLogEvents` for configured CloudWatch log groups
- `s3:GetObject` for the API metadata object
- `bedrock:InvokeModel` for the configured Amazon Nova Micro model

No Terraform, CDK, CloudFormation, SAM, or additional Lambda resources are created
by this application.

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
