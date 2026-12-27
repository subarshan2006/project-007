package com.tutorflow.academic.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.HomeworkAssignment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HomeworkAssignmentRepository extends JpaRepository<HomeworkAssignment, UUID> {

    List<HomeworkAssignment> findTop100ByTenantIdOrderByDueDateDescCreatedAtDesc(UUID tenantId);

    Optional<HomeworkAssignment> findByIdAndTenantId(UUID id, UUID tenantId);
}
