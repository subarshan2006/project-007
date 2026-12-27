package com.tutorflow.notification.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.notification.domain.StudentLeaveRequest;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StudentLeaveRequestRepository extends JpaRepository<StudentLeaveRequest, UUID> {
    List<StudentLeaveRequest> findTop50ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
