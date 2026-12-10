package com.company.incident.configuration;

import com.company.incident.model.IncidentRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClientBuilder;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseOutput;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClientBuilder;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilterLogEventsRequest;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilterLogEventsResponse;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LambdaConfigurationTest {
    @ParameterizedTest
    @ValueSource(strings = {"amazon.nova-micro-v1:0", "another-model-id"})
    void passesConfiguredModelIdToBedrock(String modelId) {
        CloudWatchLogsClient cloudWatchClient = mock(CloudWatchLogsClient.class);
        CloudWatchLogsClientBuilder cloudWatchBuilder = mock(CloudWatchLogsClientBuilder.class);
        BedrockRuntimeClient bedrockClient = mock(BedrockRuntimeClient.class);
        BedrockRuntimeClientBuilder bedrockBuilder = mock(BedrockRuntimeClientBuilder.class);
        when(cloudWatchBuilder.build()).thenReturn(cloudWatchClient);
        when(bedrockBuilder.build()).thenReturn(bedrockClient);
        when(cloudWatchClient.filterLogEvents(any(FilterLogEventsRequest.class)))
                .thenReturn(FilterLogEventsResponse.builder().build());
        when(bedrockClient.converse(any(ConverseRequest.class))).thenReturn(ConverseResponse.builder()
                .output(ConverseOutput.builder().message(Message.builder()
                        .content(ContentBlock.builder().text("""
                                {"rootCause":"Missing field","evidence":["Validation error"],\
                                "recommendation":"Include the field","confidence":95}
                                """).build())
                        .build()).build()).build());

        try (var cloudWatchStatic = mockStatic(CloudWatchLogsClient.class);
             var bedrockStatic = mockStatic(BedrockRuntimeClient.class)) {
            cloudWatchStatic.when(CloudWatchLogsClient::builder).thenReturn(cloudWatchBuilder);
            bedrockStatic.when(BedrockRuntimeClient::builder).thenReturn(bedrockBuilder);

            var service = LambdaConfiguration.createAnalysisService(Map.of(
                    "INCIDENT_LOG_GROUPS", "/app/logs", "BEDROCK_MODEL_ID", "  " + modelId + "  "));
            service.analyze(new IncidentRequest("INC123", "TX123"));

            var request = ArgumentCaptor.forClass(ConverseRequest.class);
            verify(bedrockClient).converse(request.capture());
            assertEquals(modelId, request.getValue().modelId());
        }
    }

    @Test
    void requiresConfiguredLogGroups() {
        assertThrows(IllegalStateException.class,
                () -> LambdaConfiguration.createAnalysisService(Map.of("BEDROCK_MODEL_ID", "model-id")));
    }

    @Test
    void requiresConfiguredBedrockModel() {
        assertThrows(IllegalStateException.class,
                () -> LambdaConfiguration.createAnalysisService(Map.of("INCIDENT_LOG_GROUPS", "/app/logs")));
    }

    @Test
    void rejectsEmptyLogGroupList() {
        assertThrows(IllegalStateException.class,
                () -> LambdaConfiguration.createAnalysisService(Map.of(
                        "INCIDENT_LOG_GROUPS", ", ,", "BEDROCK_MODEL_ID", "model-id")));
    }
}
