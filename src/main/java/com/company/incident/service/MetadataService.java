package com.company.incident.service;

import com.company.incident.exception.MetadataReadException;
import com.company.incident.model.ApiMetadata;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

import java.io.IOException;

public final class MetadataService {
    public static final String DEFAULT_BUCKET = "ai-incident-analysis-metadata";
    public static final String DEFAULT_KEY = "payment-api-metadata.json";

    private static final Logger logger = LoggerFactory.getLogger(MetadataService.class);

    private final S3Client s3Client;
    private final String bucketName;
    private final String objectKey;
    private final ObjectMapper objectMapper;

    public MetadataService(S3Client s3Client) {
        this(s3Client, DEFAULT_BUCKET, DEFAULT_KEY, new ObjectMapper());
    }

    public MetadataService(S3Client s3Client, ObjectMapper objectMapper) {
        this(s3Client, DEFAULT_BUCKET, DEFAULT_KEY, objectMapper);
    }

    public MetadataService(S3Client s3Client, String bucketName, String objectKey) {
        this(s3Client, bucketName, objectKey, new ObjectMapper());
    }

    public MetadataService(S3Client s3Client, String bucketName, String objectKey, ObjectMapper objectMapper) {
        this.s3Client = s3Client;
        this.bucketName = requireText(bucketName, "bucketName");
        this.objectKey = requireText(objectKey, "objectKey");
        this.objectMapper = objectMapper;
        logger.info("MetadataService initialized for s3://{}/{}", this.bucketName, this.objectKey);
    }

    public ApiMetadata getMetadata() {
        GetObjectRequest request = GetObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .build();
        try {
            logger.info("Reading API metadata from s3://{}/{}", bucketName, objectKey);
            ResponseBytes<GetObjectResponse> response = s3Client.getObjectAsBytes(request);
            if (response == null) {
                logger.error("S3 metadata read returned no response");
                throw new IllegalArgumentException("S3 returned no metadata response");
            }
            ApiMetadata metadata = objectMapper.readValue(response.asByteArray(), ApiMetadata.class);
            validate(metadata);
            return metadata;
        } catch (SdkException | IOException | IllegalArgumentException exception) {
            logger.atError()
                    .addKeyValue("bucket", bucketName)
                    .addKeyValue("key", objectKey)
                    .setCause(exception)
                    .log("Unable to read API metadata");
            throw new MetadataReadException(
                    "Unable to read API metadata from s3://" + bucketName + "/" + objectKey, exception);
        }
    }

    private static void validate(ApiMetadata metadata) {
        logger.debug("Validating API metadata");
        if (metadata == null
                || metadata.apiName() == null || metadata.apiName().isBlank()
                || metadata.requestClass() == null || metadata.requestClass().isBlank()
                || metadata.mandatoryFields() == null || metadata.mandatoryFields().isEmpty()
                || metadata.mandatoryFields().stream().anyMatch(field -> field == null || field.isBlank())) {
            throw new IllegalArgumentException("API metadata must contain apiName, requestClass, and mandatoryFields");
        }
        logger.debug("API metadata validation passed");
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            logger.error("MetadataService configuration invalid: {} is blank", name);
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.trim();
    }
}
