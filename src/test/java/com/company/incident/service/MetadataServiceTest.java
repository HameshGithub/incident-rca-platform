package com.company.incident.service;

import com.company.incident.exception.MetadataReadException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MetadataServiceTest {
    private final S3Client s3Client = mock(S3Client.class);
    private final MetadataService service =
            new MetadataService(s3Client, "metadata-bucket", "payment-api-metadata.json", new ObjectMapper());

    @Test
    void deserializesApiMetadata() {
        when(s3Client.getObjectAsBytes(any(GetObjectRequest.class))).thenReturn(ResponseBytes.fromByteArray(
                GetObjectResponse.builder().build(),
                """
                        {"apiName":"Payment API","requestClass":"PaymentRequest","mandatoryFields":["customerId","accountNumber"]}
                        """.getBytes()
        ));

        var metadata = service.getMetadata();

        assertEquals("Payment API", metadata.apiName());
        assertEquals("PaymentRequest", metadata.requestClass());
        assertEquals(java.util.List.of("customerId", "accountNumber"), metadata.mandatoryFields());
    }

    @Test
    void wrapsS3Failures() {
        when(s3Client.getObjectAsBytes(any(GetObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder().message("Missing metadata").build());

        assertThrows(MetadataReadException.class, service::getMetadata);
    }
}
