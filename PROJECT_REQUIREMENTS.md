# AI-Powered Incident Analysis & Root Cause Investigation Platform

## Objective
Build Phase 1 of an AI-Powered Incident Analysis Platform. The platform will analyse production incidents and generate a Root Cause Analysis (RCA) using AWS Bedrock.

For the initial phase, the platform should focus only on validation-related incidents such as:
- Missing mandatory request fields
- Invalid payload values
- Request contract violations

The platform should not perform:
- GitHub repository analysis
- Deployment analysis
- Historical incident correlation
- ServiceNow updates

These features will be added in later phases.

---

# Technology Stack
- Java 25
- Maven
- AWS Lambda
- AWS Bedrock (Amazon Nova Micro)
- AWS CloudWatch Logs
- AWS SDK v2
- Jackson
- JUnit 5

Architecture should follow:
- Clean Architecture
- SOLID principles
- Constructor Injection
- Immutability where possible

---

# Phase 1 Scope
The platform receives:
```json
{
  "incidentId": "INC123",
  "transactionId": "TX123"
}
```

The system should:
1. Query CloudWatch Logs
2. Retrieve log messages related to transactionId
3. Extract:
   - exception
   - validation error
   - endpoint
4. Send findings to AWS Bedrock
5. Generate Root Cause Analysis
6. Return RCA response

---

# Expected Example

**Input:**
```json
{
  "incidentId": "INC123",
  "transactionId": "TX123"
}
```

**CloudWatch Log:**
```text
ValidationException: accountNumber is mandatory
```

**Expected Output:**
```json
{
  "rootCause": "Mandatory field accountNumber is missing",
  "evidence": [
    "ValidationException found in CloudWatch logs"
  ],
  "recommendation": "Send accountNumber in request payload",
  "confidence": 95
}
```

---

# Project Structure
```text
incident-analysis-platform
src/main/java/com/company/incident
├── handler
├── service
├── client
├── model
├── prompt
├── exception
├── configuration
└── util
```

---

# Required Components

## Lambda Handler
Create: `IncidentAnalysisLambdaHandler`

Responsibilities:
- Receive incident request
- Validate input
- Invoke analysis service

---

## CloudWatch Service
Create: `CloudWatchAnalysisService`

Responsibilities:
- Query CloudWatch Logs
- Retrieve messages by transactionId
- Extract validation failures

Return: `CloudWatchAnalysisResult`

---

## Bedrock Service
Create: `BedrockRcaService`

Responsibilities:
- Build RCA prompt
- Call the AWS Bedrock model configured by `BEDROCK_MODEL_ID` (for Nova Micro, `amazon.nova-micro-v1:0`)
- Parse response

Return: `RcaResponse`

---

## Prompt Builder
Create: `RcaPromptBuilder`

Responsibilities:
Generate structured prompts.

Template:
```text
You are an experienced Production Support Engineer.
Analyse the provided production incident.

Provide:
1. Root Cause
2. Supporting Evidence
3. Recommendation
4. Confidence Score

Log Data:
{{LOG_DATA}}
```

---

# Data Models
Create:
- `IncidentRequest`
- `CloudWatchAnalysisResult`
- `BedrockRequest`
- `RcaResponse`

Use Java Records where applicable.

---

# Error Handling
Create custom exceptions:
- `CloudWatchQueryException`
- `BedrockInvocationException`
- `IncidentAnalysisException`

---

# Unit Tests
Create unit tests for:
- `CloudWatchAnalysisService`
- `BedrockRcaService`
- `RcaPromptBuilder`

Coverage target: 80%+

---

# Non Functional Requirements
- Thread Safe
- Production Ready
- Structured Logging
- SLF4J Logging
- Low Coupling
- High Cohesion
- Clean Code

---

# Future Phases (Do Not Implement)

**Phase 2:**
- API Metadata Analysis
- Knowledge Base Integration

**Phase 3:**
- GitHub Commit Analysis
- Deployment Correlation

**Phase 4:**
- ServiceNow Integration
- Automated Remediation

Only implement Phase 1.
