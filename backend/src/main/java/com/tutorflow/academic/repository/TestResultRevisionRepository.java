package com.tutorflow.academic.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.domain.TestResultRevision;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TestResultRevisionRepository extends JpaRepository<TestResultRevision, UUID> {
    List<TestResultRevision> findByTenantIdAndTestIdOrderByCreatedAtDesc(UUID tenantId, UUID testId);
}
