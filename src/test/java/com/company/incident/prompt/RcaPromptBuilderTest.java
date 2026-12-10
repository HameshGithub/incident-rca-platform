package com.company.incident.prompt;

import com.company.incident.model.BedrockRequest;
import com.company.incident.model.ApiMetadata;
import com.company.incident.model.CloudWatchAnalysisResult;
import org.junit.jupiter.api.Test;

import java.util.List;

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
        assertTrue(prompt.contains("Return only a JSON object"));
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
}
