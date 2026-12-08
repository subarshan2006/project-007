package com.tutorflow.timetable.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.timetable.domain.Holiday;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HolidayRepository extends JpaRepository<Holiday, UUID> {
    Optional<Holiday> findByIdAndTenantId(UUID id, UUID tenantId);

    List<Holiday> findByTenantIdAndHolidayDateBetweenOrderByHolidayDateAsc(
            UUID tenantId,
            LocalDate from,
            LocalDate to
    );

    List<Holiday> findByTenantIdAndHolidayDateOrderByCreatedAtAsc(UUID tenantId, LocalDate date);

    Optional<Holiday> findByTenantIdAndHolidayDateAndBatchIdIsNull(UUID tenantId, LocalDate date);

    Optional<Holiday> findByTenantIdAndHolidayDateAndBatchId(UUID tenantId, LocalDate date, UUID batchId);
}
