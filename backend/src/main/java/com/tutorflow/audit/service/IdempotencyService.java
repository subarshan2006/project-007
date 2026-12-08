package com.tutorflow.audit.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.audit.domain.IdempotencyRecord;
import com.tutorflow.audit.repository.IdempotencyRecordRepository;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Reusable tenant-scoped idempotency ledger preventing duplicate writes on client retries.
 */
@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyRecordRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public <T> Optional<T> findReplayResponse(
            UUID tenantId,
            String operation,
            String idempotencyKey,
            Object requestPayload,
            Class<T> responseType
    ) {
        if (!StringUtils.hasText(idempotencyKey)) {
            return Optional.empty();
        }
        String trimmedKey = idempotencyKey.trim();
        Optional<IdempotencyRecord> existingOpt = repository
                .findByTenantIdAndOperationAndIdempotencyKey(tenantId, operation, trimmedKey);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }

        IdempotencyRecord existing = existingOpt.get();
        if (existing.getExpiresAt().isBefore(Instant.now())) {
            return Optional.empty();
        }

        String incomingHash = hashRequest(requestPayload);
        if (!existing.getRequestHash().equals(incomingHash)) {
            throw new ApiException(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "Idempotency-Key was already used with a different request payload."
            );
        }

        if (existing.getResponseBody() == null) {
            throw new ApiException(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "A request with this Idempotency-Key is currently in progress."
            );
        }

        return Optional.of(objectMapper.convertValue(existing.getResponseBody(), responseType));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordResponse(
            UUID tenantId,
            String operation,
            String idempotencyKey,
            Object requestPayload,
            int statusCode,
            Object responseBody
    ) {
        if (!StringUtils.hasText(idempotencyKey)) {
            return;
        }
        String trimmedKey = idempotencyKey.trim();
        String requestHash = hashRequest(requestPayload);
        Map<String, Object> serializedBody = objectMapper.convertValue(
                responseBody,
                new TypeReference<>() {}
        );

        IdempotencyRecord record = repository
                .findByTenantIdAndOperationAndIdempotencyKey(tenantId, operation, trimmedKey)
                .orElseGet(IdempotencyRecord::new);

        record.setTenantId(tenantId);
        record.setOperation(operation);
        record.setIdempotencyKey(trimmedKey);
        record.setRequestHash(requestHash);
        record.setResponseStatus(statusCode);
        record.setResponseBody(serializedBody);
        record.setExpiresAt(Instant.now().plus(24, ChronoUnit.HOURS));
        repository.save(record);
    }

    private String hashRequest(Object payload) {
        try {
            byte[] jsonBytes = objectMapper.writeValueAsBytes(payload);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(jsonBytes));
        } catch (NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Unable to compute idempotency request hash", ex);
        }
    }
}
