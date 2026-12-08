package com.tutorflow.identity.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.identity.domain.UserPermissionOverride;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserPermissionOverrideRepository extends JpaRepository<UserPermissionOverride, UUID> {

    @Query("""
            SELECT o
            FROM UserPermissionOverride o
            JOIN FETCH o.permission p
            WHERE o.tenantId = :tenantId AND o.userId = :userId
            ORDER BY p.permissionGroup ASC, p.code ASC
            """)
    List<UserPermissionOverride> findByTenantIdAndUserIdWithPermission(
            @Param("tenantId") UUID tenantId,
            @Param("userId") UUID userId
    );

    @Query("""
            SELECT o
            FROM UserPermissionOverride o
            JOIN FETCH o.permission p
            WHERE o.tenantId = :tenantId
            """)
    List<UserPermissionOverride> findByTenantIdWithPermission(@Param("tenantId") UUID tenantId);

    @Modifying
    @Query("DELETE FROM UserPermissionOverride o WHERE o.tenantId = :tenantId AND o.userId = :userId")
    void deleteByTenantIdAndUserId(@Param("tenantId") UUID tenantId, @Param("userId") UUID userId);
}
