package com.tutorflow.identity.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.identity.domain.TenantMembership;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TenantMembershipRepository extends JpaRepository<TenantMembership, UUID> {
    Optional<TenantMembership> findByTenantIdAndUserId(UUID tenantId, UUID userId);
}
