package com.tutorflow.identity.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.identity.domain.AuthToken;
import com.tutorflow.identity.domain.AuthTokenType;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuthTokenRepository extends JpaRepository<AuthToken, UUID> {
    Optional<AuthToken> findByTokenHashAndTokenType(String tokenHash, AuthTokenType tokenType);

    List<AuthToken> findByUserIdAndTokenTypeAndConsumedAtIsNull(UUID userId, AuthTokenType tokenType);
}
