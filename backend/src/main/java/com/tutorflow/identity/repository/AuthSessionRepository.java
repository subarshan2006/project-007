package com.tutorflow.identity.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.identity.domain.AuthSession;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuthSessionRepository extends JpaRepository<AuthSession, UUID> {
    Optional<AuthSession> findByRefreshTokenHash(String refreshTokenHash);

    Optional<AuthSession> findByPreviousRefreshTokenHash(String previousRefreshTokenHash);

    Optional<AuthSession> findByIdAndTenantIdAndUserId(UUID id, UUID tenantId, UUID userId);

    List<AuthSession> findByTenantIdAndUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(
            UUID tenantId,
            UUID userId,
            Instant now
    );

    List<AuthSession> findByUserIdAndRevokedAtIsNull(UUID userId);

    List<AuthSession> findByTenantIdAndUserIdAndRevokedAtIsNull(UUID tenantId, UUID userId);
}
