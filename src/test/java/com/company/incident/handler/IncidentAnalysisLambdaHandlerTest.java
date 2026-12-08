package com.company.incident.handler;

import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;
import com.company.incident.service.IncidentAnalysisService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
