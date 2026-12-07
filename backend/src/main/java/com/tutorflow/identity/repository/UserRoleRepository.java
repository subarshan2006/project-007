package com.tutorflow.identity.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.identity.domain.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRoleRepository extends JpaRepository<UserRole, UUID> {
    List<UserRole> findByTenantIdAndUserId(UUID tenantId, UUID userId);
}
