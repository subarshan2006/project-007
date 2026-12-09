package com.tutorflow.attendance.repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.tutorflow.attendance.domain.AttendanceRecord;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AttendanceRecordRepository extends JpaRepository<AttendanceRecord, UUID> {
    Optional<AttendanceRecord> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<AttendanceRecord> findByTenantIdAndClassSessionIdAndStudentId(
            UUID tenantId,
            UUID classSessionId,
            UUID studentId
    );

    List<AttendanceRecord> findByTenantIdAndClassSessionId(UUID tenantId, UUID classSessionId);

    List<AttendanceRecord> findByTenantIdAndClassSessionIdIn(UUID tenantId, Collection<UUID> sessionIds);

    List<AttendanceRecord> findByTenantIdAndStudentIdOrderBySessionDateDescCreatedAtDesc(
            UUID tenantId,
            UUID studentId
    );

    List<AttendanceRecord> findByTenantIdAndStudentIdAndSessionDateBetweenOrderBySessionDateDescCreatedAtDesc(
            UUID tenantId,
            UUID studentId,
            LocalDate fromDate,
            LocalDate toDate
    );

    List<AttendanceRecord> findByTenantIdAndBatchIdAndSessionDateBetweenOrderBySessionDateDescCreatedAtDesc(
            UUID tenantId,
            UUID batchId,
            LocalDate fromDate,
            LocalDate toDate
    );

    List<AttendanceRecord> findByTenantIdAndSessionDateOrderByCreatedAtAsc(UUID tenantId, LocalDate sessionDate);

    List<AttendanceRecord> findByTenantIdAndSessionDateBetweenOrderBySessionDateAscCreatedAtAsc(
            UUID tenantId,
            LocalDate fromDate,
            LocalDate toDate
    );
}
