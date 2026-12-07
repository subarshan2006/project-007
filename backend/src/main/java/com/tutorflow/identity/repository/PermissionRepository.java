package com.tutorflow.identity.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.identity.domain.Permission;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PermissionRepository extends JpaRepository<Permission, UUID> {
    Optional<Permission> findByCode(String code);
}
