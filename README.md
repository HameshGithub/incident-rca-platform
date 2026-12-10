# AI-Powered Incident Analysis Platform

Phase 1 accepts an incident and transaction ID, searches configured CloudWatch
Log Groups for matching events, extracts validation-related findings, and asks
Amazon Nova Micro on Amazon Bedrock to return a structured RCA.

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
| `BEDROCK_MODEL_ID` | Yes | Bedrock model ID or inference profile; set to `amazon.nova-micro-v1:0` for Nova Micro |
| `AWS_LAMBDA_LOG_FORMAT` | No | Lambda log format: `TEXT` (default) or `JSON` |
| `AWS_LAMBDA_LOG_LEVEL` | No | Log4j root level, such as `INFO` (default) or `DEBUG` |

Set the AWS region and credentials using the standard AWS Lambda execution
environment. The execution role needs `logs:FilterLogEvents` for the configured
Log Groups and `bedrock:InvokeModel` for the configured model. The model must be
available to the account in the configured AWS region.

Application logs use the AWS Lambda Log4j2 appender. They include the Lambda
request ID when available; JSON output uses the Lambda library's layout. INFO
logs include the incident request and generated RCA response, which may contain
sensitive incident information. Restrict access to the Lambda's log group and
choose an appropriate retention period. Raw CloudWatch events and the Bedrock
prompt are not included in application progress logs.
Set `AWS_LAMBDA_LOG_LEVEL` to `DEBUG` to see additional processing details,
including the configured log group names and Bedrock model ID. DEBUG also
enables debug logging for dependencies, which may produce additional output.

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
