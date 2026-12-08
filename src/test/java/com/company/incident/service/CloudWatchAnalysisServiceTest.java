package com.company.incident.service;

import com.company.incident.exception.CloudWatchQueryException;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilterLogEventsRequest;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilterLogEventsResponse;
import software.amazon.awssdk.services.cloudwatchlogs.model.FilteredLogEvent;
import software.amazon.awssdk.services.cloudwatchlogs.model.ResourceNotFoundException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CloudWatchAnalysisServiceTest {
    private final CloudWatchLogsClient client = mock(CloudWatchLogsClient.class);
    private final CloudWatchAnalysisService service =
            new CloudWatchAnalysisService(client, List.of("/app/production"));

    @Test
    void extractsValidationFailureAndEndpoint() {
        when(client.filterLogEvents(any(FilterLogEventsRequest.class))).thenReturn(FilterLogEventsResponse.builder()
                .events(FilteredLogEvent.builder()
                        .message("TX123 POST endpoint=/accounts ValidationException: accountNumber is mandatory")
                        .build())
                .build());

        var result = service.analyze("TX123");

        assertEquals(1, result.logMessages().size());
        assertEquals("ValidationException: accountNumber is mandatory", result.exception());
        assertEquals("accountNumber is mandatory", result.validationError());
        assertEquals("/accounts", result.endpoint());
    }

    @Test
    void followsPaginationTokens() {
        when(client.filterLogEvents(any(FilterLogEventsRequest.class)))
                .thenReturn(FilterLogEventsResponse.builder()
                        .events(FilteredLogEvent.builder().message("TX123 first").build())
                        .nextToken("next-page")
                        .build())
                .thenReturn(FilterLogEventsResponse.builder()
                        .events(FilteredLogEvent.builder().message("TX123 second").build())
                        .build());

        var result = service.analyze("TX123");

        assertEquals(List.of("TX123 first", "TX123 second"), result.logMessages());
    }

    @Test
    void wrapsCloudWatchClientFailures() {
        when(client.filterLogEvents(any(FilterLogEventsRequest.class)))
                .thenThrow(ResourceNotFoundException.builder().message("Log Group not found").build());

        assertThrows(CloudWatchQueryException.class, () -> service.analyze("TX123"));
    }
}
