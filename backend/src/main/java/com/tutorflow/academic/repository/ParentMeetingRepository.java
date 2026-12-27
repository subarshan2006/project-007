package com.tutorflow.academic.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.ParentMeeting;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ParentMeetingRepository extends JpaRepository<ParentMeeting, UUID> {
    List<ParentMeeting> findTop100ByTenantIdOrderByScheduledDateDescStartTimeAsc(UUID tenantId);

    Optional<ParentMeeting> findByIdAndTenantId(UUID id, UUID tenantId);
}
