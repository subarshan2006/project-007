package com.tutorflow.batch.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.batch.domain.BatchStudent;
import com.tutorflow.batch.domain.EnrollmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BatchStudentRepository extends JpaRepository<BatchStudent, UUID> {
    List<BatchStudent> findByTenantId(UUID tenantId);

    List<BatchStudent> findByTenantIdAndBatchIdOrderByEnrolledFromDescCreatedAtDesc(UUID tenantId, UUID batchId);

    List<BatchStudent> findByTenantIdAndBatchIdAndStatus(UUID tenantId, UUID batchId, EnrollmentStatus status);

    List<BatchStudent> findByTenantIdAndBatchIdInAndStatus(
            UUID tenantId,
            Collection<UUID> batchIds,
            EnrollmentStatus status
    );

    List<BatchStudent> findByTenantIdAndStudentIdOrderByEnrolledFromDescCreatedAtDesc(UUID tenantId, UUID studentId);

    List<BatchStudent> findByTenantIdAndStudentIdAndStatus(UUID tenantId, UUID studentId, EnrollmentStatus status);

    Optional<BatchStudent> findByTenantIdAndBatchIdAndStudentIdAndStatus(
            UUID tenantId,
            UUID batchId,
            UUID studentId,
            EnrollmentStatus status
    );

    long countByTenantIdAndBatchIdAndStatus(UUID tenantId, UUID batchId, EnrollmentStatus status);
}
