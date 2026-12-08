package com.tutorflow.timetable.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.SessionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClassSessionRepository extends JpaRepository<ClassSession, UUID> {
    Optional<ClassSession> findByIdAndTenantId(UUID id, UUID tenantId);

    List<ClassSession> findByTenantIdAndIdIn(UUID tenantId, java.util.Collection<UUID> ids);

    Optional<ClassSession> findByTenantIdAndScheduleIdAndSessionDate(
            UUID tenantId,
            UUID scheduleId,
            LocalDate sessionDate
    );

    List<ClassSession> findByTenantIdAndSessionDateBetweenOrderByStartsAtAsc(
            UUID tenantId,
            LocalDate from,
            LocalDate to
    );

    List<ClassSession> findByTenantIdAndBatchIdAndSessionDateBetweenOrderByStartsAtAsc(
            UUID tenantId,
            UUID batchId,
            LocalDate from,
            LocalDate to
    );

    List<ClassSession> findByTenantIdAndScheduleIdAndSessionDateGreaterThanEqualAndStatusAndHasAttendanceFalse(
            UUID tenantId,
            UUID scheduleId,
            LocalDate fromDate,
            SessionStatus status
    );

    List<ClassSession> findByTenantIdAndTutorIdAndStatusAndEndsAtAfterAndStartsAtBefore(
            UUID tenantId,
            UUID tutorId,
            SessionStatus status,
            Instant candidateStart,
            Instant candidateEnd
    );

    List<ClassSession> findByTenantIdAndBatchIdAndStatusAndEndsAtAfterAndStartsAtBefore(
            UUID tenantId,
            UUID batchId,
            SessionStatus status,
            Instant candidateStart,
            Instant candidateEnd
    );

    List<ClassSession> findByTenantIdAndSessionDateAndStatus(
            UUID tenantId,
            LocalDate sessionDate,
            SessionStatus status
    );

    List<ClassSession> findByTenantIdAndTutorIdAndSessionDateGreaterThanEqualAndStatusAndHasAttendanceFalse(
            UUID tenantId,
            UUID tutorId,
            LocalDate fromDate,
            SessionStatus status
    );

    List<ClassSession> findByTenantIdAndBatchIdAndSessionDateGreaterThanEqualAndStatusAndHasAttendanceFalse(
            UUID tenantId,
            UUID batchId,
            LocalDate fromDate,
            SessionStatus status
    );

    long countByTenantIdAndTutorIdAndSessionDateGreaterThanEqualAndStatusAndHasAttendanceFalse(
            UUID tenantId,
            UUID tutorId,
            LocalDate fromDate,
            SessionStatus status
    );

    List<ClassSession> findByTenantIdAndBatchIdAndSessionDateAndStatus(
            UUID tenantId,
            UUID batchId,
            LocalDate sessionDate,
            SessionStatus status
    );

    List<ClassSession> findByTenantIdAndBatchIdAndStatusAndStartsAtAfter(
            UUID tenantId,
            UUID batchId,
            SessionStatus status,
            Instant after
    );
}
