package com.tutorflow.academic.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.TestStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AcademicTestRepository extends JpaRepository<AcademicTest, UUID> {
    Optional<AcademicTest> findByIdAndTenantId(UUID id, UUID tenantId);

    List<AcademicTest> findByTenantIdOrderByTestDateDescCreatedAtDesc(UUID tenantId);

    List<AcademicTest> findByTenantIdAndBatchIdInOrderByTestDateDescCreatedAtDesc(UUID tenantId, Collection<UUID> batchIds);

    List<AcademicTest> findByTenantIdAndAssignedTutorIdAndStatusNot(UUID tenantId, UUID tutorId, TestStatus excludedStatus);

    List<AcademicTest> findByTenantIdAndTestDateBetweenAndStatus(UUID tenantId, LocalDate from, LocalDate to, TestStatus status);
}
