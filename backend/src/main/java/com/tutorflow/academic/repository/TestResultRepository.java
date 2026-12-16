package com.tutorflow.academic.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.TestResult;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TestResultRepository extends JpaRepository<TestResult, UUID> {
    Optional<TestResult> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<TestResult> findByTenantIdAndTestIdAndStudentId(UUID tenantId, UUID testId, UUID studentId);

    List<TestResult> findByTenantIdAndTestIdOrderByCreatedAtAsc(UUID tenantId, UUID testId);

    List<TestResult> findByTenantIdAndStudentIdOrderByCreatedAtDesc(UUID tenantId, UUID studentId);

    List<TestResult> findByTenantIdAndTestIdIn(UUID tenantId, Collection<UUID> testIds);
}
