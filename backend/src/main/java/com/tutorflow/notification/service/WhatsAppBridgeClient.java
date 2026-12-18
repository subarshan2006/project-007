package com.tutorflow.notification.service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.notification.config.WhatsAppBridgeProperties;
import com.tutorflow.notification.domain.WhatsAppConnectionStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * HTTP client for the WhatsApp Web QR bridge service ({@code whatsapp-bridge}).
 */
@Service
public class WhatsAppBridgeClient {

    private static final String HEADER_BRIDGE_SECRET = "X-Bridge-Secret";

    private final WhatsAppBridgeProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public WhatsAppBridgeClient(
            WhatsAppBridgeProperties properties,
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper
    ) {
        this(properties, buildClient(restClientBuilder, properties), objectMapper);
    }

    WhatsAppBridgeClient(
            WhatsAppBridgeProperties properties,
            RestClient restClient,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    private static RestClient buildClient(RestClient.Builder builder, WhatsAppBridgeProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        int timeoutMs = properties.resolvedTimeoutSeconds() * 1000;
        requestFactory.setConnectTimeout((int) Duration.ofSeconds(5).toMillis());
        requestFactory.setReadTimeout(timeoutMs);
        return builder
                .baseUrl(properties.resolvedBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    public BridgeSessionPayload connect(UUID tenantId) {
        ensureBridgeEnabled();
        try {
            RestClient.RequestBodySpec req = restClient.post()
                    .uri("/sessions/{tenantId}/connect", tenantId.toString());
            applySecretHeader(req);
            ResponseEntity<BridgeSessionPayload> response = req.retrieve().toEntity(BridgeSessionPayload.class);
            return requireBody(response.getBody());
        } catch (RestClientResponseException ex) {
            throw mapBridgeApiException(ex);
        } catch (ResourceAccessException ex) {
            throw new ApiException(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "WhatsApp QR bridge is unreachable at " + properties.resolvedBaseUrl()
                            + ". Start the whatsapp-bridge service and retry."
            );
        }
    }

    public BridgeSessionPayload getStatus(UUID tenantId) {
        ensureBridgeEnabled();
        try {
            RestClient.RequestHeadersSpec<?> req = restClient.get()
                    .uri("/sessions/{tenantId}/status", tenantId.toString());
            applySecretHeader(req);
            ResponseEntity<BridgeSessionPayload> response = req.retrieve().toEntity(BridgeSessionPayload.class);
            return requireBody(response.getBody());
        } catch (RestClientResponseException ex) {
            throw mapBridgeApiException(ex);
        } catch (ResourceAccessException ex) {
            throw new ApiException(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "WhatsApp QR bridge is unreachable at " + properties.resolvedBaseUrl() + "."
            );
        }
    }

    public BridgeSessionPayload disconnect(UUID tenantId) {
        ensureBridgeEnabled();
        try {
            RestClient.RequestBodySpec req = restClient.post()
                    .uri("/sessions/{tenantId}/disconnect", tenantId.toString());
            applySecretHeader(req);
            ResponseEntity<BridgeSessionPayload> response = req.retrieve().toEntity(BridgeSessionPayload.class);
            return requireBody(response.getBody());
        } catch (RestClientResponseException ex) {
            throw mapBridgeApiException(ex);
        } catch (ResourceAccessException ex) {
            throw new ApiException(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "WhatsApp QR bridge is unreachable at " + properties.resolvedBaseUrl() + "."
            );
        }
    }

    public WhatsAppGateway.SendResult sendText(UUID tenantId, String recipientPhone, String message) {
        if (!properties.enabled()) {
            return WhatsAppGateway.SendResult.permanentFailure(
                    503,
                    "WHATSAPP_BRIDGE_DISABLED",
                    "WhatsApp QR bridge is disabled in server configuration."
            );
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("to", recipientPhone);
        body.put("message", message);

        try {
            RestClient.RequestBodySpec req = restClient.post()
                    .uri("/sessions/{tenantId}/send", tenantId.toString())
                    .contentType(MediaType.APPLICATION_JSON);
            applySecretHeader(req);

            ResponseEntity<JsonNode> response = req.body(body).retrieve().toEntity(JsonNode.class);
            JsonNode payload = response.getBody();
            String messageId = payload != null ? payload.path("messageId").asText(null) : null;
            return WhatsAppGateway.SendResult.accepted(
                    response.getStatusCode().value(),
                    StringUtils.hasText(messageId) ? messageId : "waqr." + UUID.randomUUID()
            );
        } catch (RestClientResponseException ex) {
            return classifySendError(ex);
        } catch (ResourceAccessException ex) {
            return WhatsAppGateway.SendResult.transientFailure(
                    503,
                    "WHATSAPP_BRIDGE_UNREACHABLE",
                    "WhatsApp QR bridge unreachable: " + ex.getMessage(),
                    null
            );
        }
    }

    private WhatsAppGateway.SendResult classifySendError(RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        ParsedBridgeError parsed = parseErrorBody(ex.getResponseBodyAsString(), ex.getMessage());

        if (status == 404 || "NO_WHATSAPP_ACCOUNT".equals(parsed.code())) {
            return WhatsAppGateway.SendResult.permanentFailure(status, "NO_WHATSAPP_ACCOUNT", parsed.message());
        }
        if (status == 400) {
            String errCode = StringUtils.hasText(parsed.code()) ? parsed.code() : "INVALID_RECIPIENT_PHONE";
            return WhatsAppGateway.SendResult.permanentFailure(status, errCode, parsed.message());
        }
        if (status == 401 || status == 403) {
            return WhatsAppGateway.SendResult.permanentFailure(status, "BRIDGE_UNAUTHORIZED", parsed.message());
        }
        if (status == 503 || status >= 500) {
            String errCode = StringUtils.hasText(parsed.code()) ? parsed.code() : "WHATSAPP_QR_NOT_CONNECTED";
            return WhatsAppGateway.SendResult.transientFailure(status, errCode, parsed.message(), null);
        }
        return WhatsAppGateway.SendResult.permanentFailure(status, parsed.code(), parsed.message());
    }

    private ApiException mapBridgeApiException(RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        ParsedBridgeError parsed = parseErrorBody(ex.getResponseBodyAsString(), ex.getMessage());
        if (status == 401 || status == 403) {
            return new ApiException(ErrorCode.UNAUTHORIZED, "WhatsApp QR bridge rejected credentials: " + parsed.message());
        }
        if (status == 400) {
            return new ApiException(ErrorCode.VALIDATION_ERROR, parsed.message());
        }
        return new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "WhatsApp QR bridge error: " + parsed.message());
    }

    private ParsedBridgeError parseErrorBody(String raw, String fallbackMessage) {
        if (!StringUtils.hasText(raw)) {
            return new ParsedBridgeError("BRIDGE_ERROR", fallbackMessage);
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            String code = root.path("code").asText("BRIDGE_ERROR");
            String message = root.path("message").asText(fallbackMessage);
            return new ParsedBridgeError(code, message);
        } catch (Exception ignored) {
            return new ParsedBridgeError("BRIDGE_ERROR", fallbackMessage);
        }
    }

    private void applySecretHeader(RestClient.RequestHeadersSpec<?> req) {
        if (StringUtils.hasText(properties.secret())) {
            req.header(HEADER_BRIDGE_SECRET, properties.secret().trim());
        }
    }

    private void ensureBridgeEnabled() {
        if (!properties.enabled()) {
            throw new ApiException(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "WhatsApp QR bridge is disabled in server configuration."
            );
        }
    }

    private BridgeSessionPayload requireBody(BridgeSessionPayload body) {
        if (body == null) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "Empty response from WhatsApp QR bridge.");
        }
        return body;
    }

    private record ParsedBridgeError(String code, String message) {
    }

    public record BridgeSessionPayload(
            String tenantId,
            WhatsAppConnectionStatus status,
            String qrCodeDataUrl,
            String phoneNumber,
            String displayName,
            String lastError,
            String updatedAt
    ) {
    }
}
