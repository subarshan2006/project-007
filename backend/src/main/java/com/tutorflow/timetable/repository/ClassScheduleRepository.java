package com.tutorflow.timetable.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.timetable.domain.ClassSchedule;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClassScheduleRepository extends JpaRepository<ClassSchedule, UUID> {
    Optional<ClassSchedule> findByIdAndTenantId(UUID id, UUID tenantId);

    List<ClassSchedule> findByTenantIdAndBatchIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(
            UUID tenantId,
            UUID batchId
    );

    List<ClassSchedule> findByTenantIdAndBatchIdOrderByDayOfWeekAscStartTimeAsc(
            UUID tenantId,
            UUID batchId
    );

    List<ClassSchedule> findByTenantIdAndBatchIdInAndActiveTrue(UUID tenantId, Collection<UUID> batchIds);
}
