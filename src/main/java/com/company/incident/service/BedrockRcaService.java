package com.company.incident.service;

import com.company.incident.exception.BedrockInvocationException;
import com.company.incident.model.BedrockRequest;
import com.company.incident.model.ApiMetadata;
import com.company.incident.model.CloudWatchAnalysisResult;
import com.company.incident.model.CloudWatchMetricsResult;
import com.company.incident.model.RcaResponse;
import com.company.incident.prompt.RcaPromptBuilder;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.InferenceConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.SystemContentBlock;

import java.util.List;

public final class BedrockRcaService {
    private static final Logger logger = LoggerFactory.getLogger(BedrockRcaService.class);
    private static final String SYSTEM_PROMPT =
            "You generate incident root cause analyses grounded only in supplied evidence.";

    private final BedrockRuntimeClient bedrockRuntimeClient;
    private final String modelId;
    private final RcaPromptBuilder promptBuilder;
    private final ObjectMapper objectMapper;

    public BedrockRcaService(
            BedrockRuntimeClient bedrockRuntimeClient,
            String modelId,
            RcaPromptBuilder promptBuilder,
            ObjectMapper objectMapper
    ) {
        this.bedrockRuntimeClient = bedrockRuntimeClient;
        this.modelId = modelId;
        this.promptBuilder = promptBuilder;
        this.objectMapper = objectMapper;
        logger.info("BedrockRcaService initialized with model {}", modelId);
    }

    public RcaResponse analyze(BedrockRequest request) {
        logger.debug("Preparing Bedrock RCA request");
        if (request == null) {
            logger.error("Bedrock RCA validation failed: request is null");
            throw new BedrockInvocationException("Unable to generate RCA for a null Bedrock request", null);
        }
        String prompt = promptBuilder.build(request);
        ConverseRequest converseRequest = ConverseRequest.builder()
                .modelId(modelId)
                .system(SystemContentBlock.builder().text(SYSTEM_PROMPT).build())
                .messages(Message.builder()
                        .role("user")
                        .content(ContentBlock.builder().text(prompt).build())
                        .build())
                .inferenceConfig(InferenceConfiguration.builder()
                        .maxTokens(1024)
                        .temperature(0.2f)
                        .build())
                .build();

        try {
            logger.info("Calling Bedrock model: {}", modelId);
            ConverseResponse response = bedrockRuntimeClient.converse(converseRequest);
            if (response == null || response.output() == null || response.output().message() == null) {
                throw new IllegalArgumentException("Bedrock returned no message output");
            }

            String responseText = response.output().message().content().stream()
                    .map(ContentBlock::text)
                    .filter(text -> text != null && !text.isBlank())
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Bedrock returned no text content"));
            RcaResponse rcaResponse = parseResponse(responseText);
            validate(rcaResponse);
            logger.debug("Bedrock RCA response validated with {} evidence entries", rcaResponse.evidence().size());
            logger.atInfo()
                    .addKeyValue("incidentId", request.incidentId())
                    .log("Bedrock RCA generated: {}", rcaResponse);
            return rcaResponse;
        } catch (SdkException | JsonProcessingException | IllegalArgumentException exception) {
            logger.atError()
                    .addKeyValue("incidentId", request.incidentId())
                    .setCause(exception)
                    .log("Bedrock RCA generation failed");
            throw new BedrockInvocationException(
                    "Unable to generate RCA for incidentId=" + request.incidentId(), exception);
        }
    }

    public RcaResponse generateRca(
            CloudWatchAnalysisResult analysis,
            ApiMetadata metadata
    ) {
        return generateRca(analysis, metadata, null);
    }

    public RcaResponse generateRca(
            CloudWatchAnalysisResult analysis,
            ApiMetadata metadata,
            CloudWatchMetricsResult metrics
    ) {
        return analyze(new BedrockRequest(null, analysis, metadata, metrics));
    }

    public RcaResponse analyze(
            CloudWatchAnalysisResult analysis,
            ApiMetadata metadata
    ) {
        return generateRca(analysis, metadata);
    }

    private RcaResponse parseResponse(String responseText) throws JsonProcessingException {
        JsonNode response = objectMapper.readTree(responseText);
        if (!(response instanceof ObjectNode object)
                || !(object.get("evidence") instanceof ArrayNode evidence)) {
            throw new IllegalArgumentException("Bedrock response must contain an evidence array");
        }
        object.remove("cloudWatchMetrics");
        boolean normalized = false;
        for (int index = 0; index < evidence.size(); index++) {
            JsonNode item = evidence.get(index);
            if (item.isObject() && !item.isEmpty()) {
                evidence.set(index, objectMapper.getNodeFactory().textNode(objectMapper.writeValueAsString(item)));
                normalized = true;
            } else if (!item.isTextual()) {
                throw new IllegalArgumentException("Bedrock evidence entries must be strings or non-empty objects");
            }
        }
        if (normalized) {
            logger.warn("Bedrock returned object evidence entries; preserved them as JSON strings");
        }
        return objectMapper.treeToValue(object, RcaResponse.class);
    }

    private static void validate(RcaResponse response) {
        logger.debug("Validating Bedrock RCA response");
        if (response.rootCause() == null || response.rootCause().isBlank()) {
            throw new IllegalArgumentException("Bedrock response rootCause must not be blank");
        }
        if (response.recommendation() == null || response.recommendation().isBlank()) {
            throw new IllegalArgumentException("Bedrock response recommendation must not be blank");
        }
        if (response.evidence() == null || response.evidence().isEmpty()
                || response.evidence().stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("Bedrock response evidence must contain non-blank values");
        }
        if (response.confidence() < 0 || response.confidence() > 100) {
            throw new IllegalArgumentException("Bedrock response confidence must be between 0 and 100");
        }
        logger.debug("Bedrock RCA response validation passed");
    }
}
