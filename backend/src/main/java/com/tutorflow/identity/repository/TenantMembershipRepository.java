package com.tutorflow.identity.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.identity.domain.MembershipStatus;
import com.tutorflow.identity.domain.TenantMembership;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TenantMembershipRepository extends JpaRepository<TenantMembership, UUID> {
    Optional<TenantMembership> findByTenantIdAndUserId(UUID tenantId, UUID userId);

    List<TenantMembership> findByUserId(UUID userId);

    List<TenantMembership> findByUserIdAndStatus(UUID userId, MembershipStatus status);

    List<TenantMembership> findByTenantIdOrderByJoinedAtAsc(UUID tenantId);

    long countByTenantIdAndOwnerTrueAndStatus(UUID tenantId, MembershipStatus status);
}
