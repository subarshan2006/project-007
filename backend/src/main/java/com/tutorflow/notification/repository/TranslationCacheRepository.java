package com.tutorflow.notification.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.notification.domain.TranslationCache;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TranslationCacheRepository extends JpaRepository<TranslationCache, UUID> {
    Optional<TranslationCache> findBySourceHashAndTargetLang(String sourceHash, String targetLang);
}
