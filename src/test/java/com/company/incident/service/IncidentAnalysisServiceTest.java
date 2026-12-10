package com.company.incident.service;

import com.company.incident.model.BedrockRequest;
import com.company.incident.model.ApiMetadata;
import com.company.incident.model.CloudWatchAnalysisResult;
import com.company.incident.model.IncidentRequest;
import com.company.incident.model.RcaResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IncidentAnalysisServiceTest {
    private final CloudWatchAnalysisService cloudWatch = mock(CloudWatchAnalysisService.class);
    private final BedrockRcaService bedrock = mock(BedrockRcaService.class);
    private final IncidentAnalysisService service = new IncidentAnalysisService(cloudWatch, bedrock);

    @Test
    void coordinatesLogAnalysisAndRcaGeneration() {
        var findings = new CloudWatchAnalysisResult("TX123", List.of("event"), null, null, null);
        var expectedResponse = new RcaResponse("Missing field", List.of("event"), "Send the field", 95);
        when(cloudWatch.analyze("TX123")).thenReturn(findings);
        when(bedrock.analyze(any(BedrockRequest.class))).thenReturn(expectedResponse);

        var response = service.analyze(new IncidentRequest("INC123", "TX123"));

        assertEquals(expectedResponse, response);
        verify(bedrock).analyze(new BedrockRequest("INC123", findings));
    }

    @Test
    void coordinatesMetadataAndRcaGeneration() {
        var cloudWatch = mock(CloudWatchAnalysisService.class);
        var metadataService = mock(MetadataService.class);
        var bedrock = mock(BedrockRcaService.class);
        var findings = new CloudWatchAnalysisResult("TX123", List.of("event"), null, null, null);
        var metadata = new ApiMetadata("Payment API", "PaymentRequest", List.of("accountNumber"));
        var expectedResponse = new RcaResponse("Missing field", List.of("event"), "Send the field", 95);
        var service = new IncidentAnalysisService(cloudWatch, metadataService, bedrock);
        when(cloudWatch.analyze("TX123")).thenReturn(findings);
        when(metadataService.getMetadata()).thenReturn(metadata);
        when(bedrock.generateRca(findings, metadata)).thenReturn(expectedResponse);

        var response = service.analyze(new IncidentRequest("INC123", "TX123"));

        assertEquals(expectedResponse, response);
        verify(metadataService).getMetadata();
        verify(bedrock).generateRca(findings, metadata);
    }

    @Test
    void rejectsMissingIncidentRequest() {
        assertThrows(IllegalArgumentException.class, () -> service.analyze(null));
    }

    @Test
    void rejectsBlankIncidentAndTransactionIds() {
        assertThrows(IllegalArgumentException.class,
                () -> service.analyze(new IncidentRequest(" ", "TX123")));
        assertThrows(IllegalArgumentException.class,
                () -> service.analyze(new IncidentRequest("INC123", " ")));
    }
}
