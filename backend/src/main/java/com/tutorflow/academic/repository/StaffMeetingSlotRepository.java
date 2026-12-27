package com.tutorflow.academic.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.domain.StaffMeetingSlot;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StaffMeetingSlotRepository extends JpaRepository<StaffMeetingSlot, UUID> {
    List<StaffMeetingSlot> findByTenantIdOrderByDayOfWeekAscStartTimeAsc(UUID tenantId);
}
