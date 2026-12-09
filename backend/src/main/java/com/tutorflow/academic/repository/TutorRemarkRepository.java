package com.tutorflow.academic.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.RemarkApprovalStatus;
import com.tutorflow.academic.domain.TutorRemark;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TutorRemarkRepository extends JpaRepository<TutorRemark, UUID> {
    Optional<TutorRemark> findByIdAndTenantId(UUID id, UUID tenantId);

    List<TutorRemark> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);

    List<TutorRemark> findByTenantIdAndStudentIdOrderByCreatedAtDesc(UUID tenantId, UUID studentId);

    long countByTenantIdAndApprovalStatus(UUID tenantId, RemarkApprovalStatus status);

    long countByTenantId(UUID tenantId);
}
