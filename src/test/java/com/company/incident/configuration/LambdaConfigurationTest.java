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
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClientBuilder;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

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
        S3Client s3Client = mock(S3Client.class);
        S3ClientBuilder s3Builder = mock(S3ClientBuilder.class);
        CloudWatchClient metricsClient = mock(CloudWatchClient.class);
        CloudWatchClientBuilder metricsBuilder = mock(CloudWatchClientBuilder.class);
        when(cloudWatchBuilder.build()).thenReturn(cloudWatchClient);
        when(bedrockBuilder.build()).thenReturn(bedrockClient);
        when(s3Builder.build()).thenReturn(s3Client);
        when(metricsBuilder.build()).thenReturn(metricsClient);
        when(cloudWatchClient.filterLogEvents(any(FilterLogEventsRequest.class)))
                .thenReturn(FilterLogEventsResponse.builder().build());
        when(s3Client.getObjectAsBytes(any(GetObjectRequest.class))).thenReturn(ResponseBytes.fromByteArray(
                GetObjectResponse.builder().build(),
                """
                        {"apiName":"Payment API","requestClass":"PaymentRequest","mandatoryFields":["customerId","accountNumber"]}
                        """.getBytes()
        ));
        when(bedrockClient.converse(any(ConverseRequest.class))).thenReturn(ConverseResponse.builder()
                .output(ConverseOutput.builder().message(Message.builder()
                        .content(ContentBlock.builder().text("""
                                {"rootCause":"Missing field","evidence":["Validation error"],\
                                "recommendation":"Include the field","confidence":95}
                                """).build())
                        .build()).build()).build());

        try (var cloudWatchStatic = mockStatic(CloudWatchLogsClient.class);
             var bedrockStatic = mockStatic(BedrockRuntimeClient.class);
             var s3Static = mockStatic(S3Client.class);
             var metricsStatic = mockStatic(CloudWatchClient.class)) {
            cloudWatchStatic.when(CloudWatchLogsClient::builder).thenReturn(cloudWatchBuilder);
            bedrockStatic.when(BedrockRuntimeClient::builder).thenReturn(bedrockBuilder);
            s3Static.when(S3Client::builder).thenReturn(s3Builder);
            metricsStatic.when(CloudWatchClient::builder).thenReturn(metricsBuilder);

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
