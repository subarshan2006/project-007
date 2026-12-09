package com.tutorflow.academic.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.Subject;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SubjectRepository extends JpaRepository<Subject, UUID> {
    Optional<Subject> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Subject> findByTenantIdAndNameIgnoreCase(UUID tenantId, String name);

    List<Subject> findByTenantIdOrderByNameAsc(UUID tenantId);
}
