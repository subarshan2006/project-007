package com.tutorflow.notification.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.notification.domain.WebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {
    boolean existsByProviderAndProviderEventKey(String provider, String providerEventKey);

    Optional<WebhookEvent> findByProviderAndProviderEventKey(String provider, String providerEventKey);
}
