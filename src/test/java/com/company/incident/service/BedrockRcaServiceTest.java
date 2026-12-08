package com.company.incident.service;

import com.company.incident.exception.BedrockInvocationException;
import com.company.incident.model.BedrockRequest;
import com.company.incident.model.CloudWatchAnalysisResult;
import com.company.incident.prompt.RcaPromptBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseOutput;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BedrockRcaServiceTest {
    private final BedrockRuntimeClient client = mock(BedrockRuntimeClient.class);
    private final BedrockRcaService service =
            new BedrockRcaService(client, "test-sonnet-model", new RcaPromptBuilder(), new ObjectMapper());
    private final BedrockRequest request = new BedrockRequest(
            "INC123",
            new CloudWatchAnalysisResult("TX123", List.of("ValidationException"), null, null, null)
    );

    @Test
    void parsesStructuredRcaResponse() {
        when(client.converse(any(ConverseRequest.class))).thenReturn(response("""
                {"rootCause":"Missing accountNumber","evidence":["ValidationException found"],\
                "recommendation":"Include accountNumber","confidence":95}
                """));

        var result = service.analyze(request);

        assertEquals("Missing accountNumber", result.rootCause());
        assertEquals(List.of("ValidationException found"), result.evidence());
        assertEquals("Include accountNumber", result.recommendation());
        assertEquals(95, result.confidence());
    }

    @Test
    void rejectsMalformedModelResponse() {
        when(client.converse(any(ConverseRequest.class))).thenReturn(response("not json"));

        assertThrows(BedrockInvocationException.class, () -> service.analyze(request));
    }

    private static ConverseResponse response(String text) {
        return ConverseResponse.builder()
                .output(ConverseOutput.builder()
                        .message(Message.builder()
                                .content(ContentBlock.builder().text(text).build())
                                .build())
                        .build())
                .build();
    }
}
