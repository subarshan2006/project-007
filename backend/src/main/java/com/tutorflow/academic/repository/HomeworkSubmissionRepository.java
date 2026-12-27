package com.tutorflow.academic.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.HomeworkSubmission;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HomeworkSubmissionRepository extends JpaRepository<HomeworkSubmission, UUID> {

    List<HomeworkSubmission> findByTenantIdAndHomeworkIdIn(UUID tenantId, Collection<UUID> homeworkIds);

    List<HomeworkSubmission> findByTenantIdAndHomeworkIdOrderByCreatedAtAsc(UUID tenantId, UUID homeworkId);

    List<HomeworkSubmission> findTop100ByTenantIdAndStudentIdOrderByCreatedAtDesc(UUID tenantId, UUID studentId);

    List<HomeworkSubmission> findByTenantId(UUID tenantId);

    Optional<HomeworkSubmission> findByIdAndTenantId(UUID id, UUID tenantId);
}
