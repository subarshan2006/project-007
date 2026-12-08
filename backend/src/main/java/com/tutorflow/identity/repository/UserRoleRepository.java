package com.tutorflow.identity.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.identity.domain.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRoleRepository extends JpaRepository<UserRole, UUID> {
    List<UserRole> findByTenantIdAndUserId(UUID tenantId, UUID userId);

    List<UserRole> findByTenantIdOrderByAssignedAtAsc(UUID tenantId);

    @Modifying
    @Query("DELETE FROM UserRole ur WHERE ur.tenantId = :tenantId AND ur.userId = :userId")
    void deleteByTenantIdAndUserId(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId);
}
