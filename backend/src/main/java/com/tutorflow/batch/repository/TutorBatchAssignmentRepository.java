package com.tutorflow.batch.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.batch.domain.AssignmentStatus;
import com.tutorflow.batch.domain.TutorBatchAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TutorBatchAssignmentRepository extends JpaRepository<TutorBatchAssignment, UUID> {
    List<TutorBatchAssignment> findByTenantIdAndBatchIdAndStatus(
            UUID tenantId,
            UUID batchId,
            AssignmentStatus status
    );
}
