package com.company.incident.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;
import com.company.incident.service.IncidentAnalysisService;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IncidentAnalysisLambdaHandlerTest {
    @Test
    void invokesAnalysisServiceAndReturnsItsResponse() {
        IncidentAnalysisService service = mock(IncidentAnalysisService.class);
        IncidentAnalysisLambdaHandler handler = new IncidentAnalysisLambdaHandler(service);
        IncidentRequest request = new IncidentRequest("INC123", "TX123");
        RcaResponse response = new RcaResponse("Missing field", List.of("event"), "Send the field", 95);
        when(service.analyze(request)).thenReturn(response);

        assertEquals(response, handler.handleRequest(request, null));
    }

    @Test
    void scopesRequestIdToInvocationEvenOnFailure() {
        IncidentAnalysisService service = mock(IncidentAnalysisService.class);
        IncidentAnalysisLambdaHandler handler = new IncidentAnalysisLambdaHandler(service);
        IncidentRequest request = new IncidentRequest("INC123", "TX123");
        Context context = mock(Context.class);
        when(context.getAwsRequestId()).thenReturn("request-123");
        when(service.analyze(request)).thenAnswer(invocation -> {
            assertEquals("request-123", ThreadContext.get("AWSRequestId"));
            throw new IllegalStateException("failure");
        });

        assertThrows(IllegalStateException.class, () -> handler.handleRequest(request, context));
        assertNull(ThreadContext.get("AWSRequestId"));
    }
}
