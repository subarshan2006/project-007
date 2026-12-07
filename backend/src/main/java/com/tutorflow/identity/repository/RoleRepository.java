package com.tutorflow.identity.repository;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.identity.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleRepository extends JpaRepository<Role, UUID> {
    Optional<Role> findByCode(String code);
}
