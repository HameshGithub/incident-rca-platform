# AI-Powered Incident Analysis Platform

Phase 1 accepts an incident and transaction ID, searches configured CloudWatch
Log Groups for matching events, extracts validation-related findings, and asks
an Amazon Bedrock Claude Sonnet model to return a structured RCA.

## Requirements

- Java 25
- Maven 3.9+
- AWS credentials and region supplied through the standard AWS SDK provider chain
- CloudWatch Logs and Amazon Bedrock Runtime permissions for the Lambda execution role

## Build and test

```shell
mvn test
mvn package
```

The shaded Lambda deployment artifact is `target/incident-analysis-platform-1.0.0-SNAPSHOT.jar`.
Configure the Lambda handler as
`com.company.incident.handler.IncidentAnalysisLambdaHandler::handleRequest`.

## Lambda configuration

| Environment variable | Required | Description |
| --- | --- | --- |
| `INCIDENT_LOG_GROUPS` | Yes | Comma-separated CloudWatch Log Group names to search |
| `BEDROCK_MODEL_ID` | Yes | Bedrock inference profile or model ID for Claude Sonnet |

Set the AWS region and credentials using the standard AWS Lambda execution
environment. The execution role needs `logs:FilterLogEvents` for the configured
Log Groups and `bedrock:InvokeModel` for the configured model.

## Request and response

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
  "evidence": ["ValidationException found in CloudWatch logs"],
  "recommendation": "Send accountNumber in request payload",
  "confidence": 95
}
```

Only Phase 1 validation incident analysis is included. GitHub/deployment
analysis, historical correlation, ServiceNow, and automated remediation are
intentionally out of scope.
