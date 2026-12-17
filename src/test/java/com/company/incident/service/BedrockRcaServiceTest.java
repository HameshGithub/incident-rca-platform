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
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    @Test
    void ignoresMetricsInventedByModel() {
        when(client.converse(any(ConverseRequest.class))).thenReturn(response("""
                {"rootCause":"Missing accountNumber","evidence":["ValidationException found"],
                 "recommendation":"Include accountNumber","confidence":80,
                 "cloudWatchMetrics":{"namespace":"invented","invocations":999}}
                """));
        var result = service.analyze(request);
        org.junit.jupiter.api.Assertions.assertNull(result.cloudWatchMetrics());
    }

    @Test
    void preservesObjectEvidenceAsJsonStringsWithoutChangingResponseSchema() throws Exception {
        when(client.converse(any(ConverseRequest.class))).thenReturn(response("""
                {"rootCause":"Missing accountNumber",
                 "evidence":[{"source":"CloudWatch Logs","detail":"accountNumber is mandatory",\
                 "context":{"endpoint":"/payments"}},"PaymentRequest requires accountNumber"],
                 "recommendation":"Include accountNumber","confidence":80}
                """));

        var result = service.analyze(request);

        var mapper = new ObjectMapper();
        assertEquals(mapper.readTree("""
                {"source":"CloudWatch Logs","detail":"accountNumber is mandatory",\
                "context":{"endpoint":"/payments"}}
                """), mapper.readTree(result.evidence().get(0)));
        assertEquals("PaymentRequest requires accountNumber", result.evidence().get(1));
        var json = mapper.valueToTree(result);
        assertTrue(json.path("evidence").get(0).isTextual());
        assertTrue(json.path("evidence").get(1).isTextual());
        assertEquals("Missing accountNumber", json.path("rootCause").asText());
        assertEquals("Include accountNumber", json.path("recommendation").asText());
        assertEquals(80, json.path("confidence").asInt());
        assertEquals(4, json.size());
    }

    @Test
    void rejectsUnsupportedOrMissingEvidence() {
        for (String evidence : List.of("null", "42", "[null]", "[{}]", "[123]", "[[]]", "[\" \"]", "[]")) {
            when(client.converse(any(ConverseRequest.class))).thenReturn(response("""
                    {"rootCause":"Missing field","evidence":%s,
                     "recommendation":"Include the field","confidence":80}
                    """.formatted(evidence)));
            assertThrows(BedrockInvocationException.class, () -> service.analyze(request), evidence);
        }
        when(client.converse(any(ConverseRequest.class))).thenReturn(response("""
                {"rootCause":"Missing field","recommendation":"Include the field","confidence":80}
                """));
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
