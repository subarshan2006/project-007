package com.tutorflow.notification.service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.notification.config.WhatsAppProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Meta WhatsApp Business Cloud API adapter using server-side credentials with
 * built-in sandbox mode for offline development and automated verification.
 */
@Service
public class WhatsAppCloudApiGateway implements WhatsAppGateway {

    private final WhatsAppProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public WhatsAppCloudApiGateway(
            WhatsAppProperties properties,
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this(
                properties,
                restClientBuilder
                        .baseUrl(StringUtils.hasText(properties.apiBaseUrl())
                                ? properties.apiBaseUrl().trim()
                                : "https://graph.facebook.com/v21.0")
                        .build(),
                objectMapper,
                clock
        );
    }

    WhatsAppCloudApiGateway(
            WhatsAppProperties properties,
            RestClient restClient,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public SendResult sendTemplate(SendTemplateCommand command) {
        if (!properties.isCloudApiMode()) {
            return SendResult.accepted(200, "wamid.sandbox." + UUID.randomUUID());
        }

        if (!StringUtils.hasText(properties.accessToken()) || !StringUtils.hasText(properties.phoneNumberId())) {
            return SendResult.permanentFailure(
                    401,
                    "INVALID_CREDENTIALS",
                    "WhatsApp Cloud API access token or phoneNumberId is not configured."
            );
        }

        Map<String, Object> body = buildCloudApiPayload(command);
        try {
            ResponseEntity<JsonNode> response = restClient.post()
                    .uri("/{phoneNumberId}/messages", properties.phoneNumberId().trim())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.accessToken().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toEntity(JsonNode.class);

            JsonNode payload = response.getBody();
            String messageId = payload != null && payload.has("messages") && payload.get("messages").isArray()
                    && !payload.get("messages").isEmpty()
                    ? payload.get("messages").get(0).path("id").asText(null)
                    : null;

            return SendResult.accepted(
                    response.getStatusCode().value(),
                    StringUtils.hasText(messageId) ? messageId : "wamid.cloud." + UUID.randomUUID()
            );
        } catch (RestClientResponseException ex) {
            return classifyHttpFailure(ex);
        } catch (ResourceAccessException ex) {
            return SendResult.transientFailure(
                    503,
                    "PROVIDER_OUTAGE",
                    "WhatsApp Cloud API unreachable: " + ex.getMessage(),
                    null
            );
        }
    }

    private SendResult classifyHttpFailure(RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        Instant retryAfterAt = parseRetryAfter(ex.getResponseHeaders());
        Integer metaErrorCode = null;
        String metaErrorMessage = ex.getMessage();

        try {
            String raw = ex.getResponseBodyAsString();
            if (StringUtils.hasText(raw)) {
                JsonNode root = objectMapper.readTree(raw);
                JsonNode error = root.path("error");
                if (error.has("code")) {
                    metaErrorCode = error.get("code").asInt();
                }
                if (error.has("message")) {
                    metaErrorMessage = error.get("message").asText();
                }
            }
        } catch (Exception ignored) {
            // Keep raw exception message when body isn't JSON
        }

        if (status == 429) {
            return SendResult.transientFailure(status, "RATE_LIMITED", metaErrorMessage, retryAfterAt);
        }
        if (status >= 500) {
            return SendResult.transientFailure(status, "PROVIDER_OUTAGE", metaErrorMessage, retryAfterAt);
        }
        if (status == 401 || status == 403 || (metaErrorCode != null && metaErrorCode == 190)) {
            return SendResult.permanentFailure(status, "INVALID_CREDENTIALS", metaErrorMessage);
        }
        if (metaErrorCode != null && (metaErrorCode == 132001 || metaErrorCode == 132012)) {
            return SendResult.permanentFailure(status, "UNAPPROVED_TEMPLATE", metaErrorMessage);
        }
        if (metaErrorCode != null && (metaErrorCode == 131026 || metaErrorCode == 131030)) {
            return SendResult.permanentFailure(status, "NO_WHATSAPP_ACCOUNT", metaErrorMessage);
        }
        return SendResult.permanentFailure(status, "PROVIDER_REJECTED", metaErrorMessage);
    }

    private Instant parseRetryAfter(HttpHeaders headers) {
        if (headers == null) {
            return null;
        }
        String raw = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            long seconds = Long.parseLong(raw.trim());
            return clock.instant().plusSeconds(Math.max(seconds, 1));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Map<String, Object> buildCloudApiPayload(SendTemplateCommand command) {
        List<Map<String, Object>> textParams = command.bodyParameters().stream()
                .map(value -> Map.<String, Object>of("type", "text", "text", value != null ? value : ""))
                .toList();

        Map<String, Object> template = new LinkedHashMap<>();
        template.put("name", command.providerTemplateName());
        template.put("language", Map.of("code", command.languageCode()));
        if (!textParams.isEmpty()) {
            template.put("components", List.of(Map.of("type", "body", "parameters", textParams)));
        }

        String normalizedTo = command.recipientPhone() != null
                ? command.recipientPhone().replace("+", "")
                : "";

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("messaging_product", "whatsapp");
        payload.put("recipient_type", "individual");
        payload.put("to", normalizedTo);
        payload.put("type", "template");
        payload.put("template", template);
        return payload;
    }
}
