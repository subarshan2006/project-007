package com.tutorflow.attendance.repository;

import java.util.List;
import java.util.UUID;

import com.tutorflow.attendance.domain.AttendanceCorrection;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AttendanceCorrectionRepository extends JpaRepository<AttendanceCorrection, UUID> {
    List<AttendanceCorrection> findByTenantIdAndClassSessionIdOrderByCorrectedAtDesc(
            UUID tenantId,
            UUID classSessionId
    );

    List<AttendanceCorrection> findByTenantIdAndStudentIdOrderByCorrectedAtDesc(
            UUID tenantId,
            UUID studentId
    );

    List<AttendanceCorrection> findByTenantIdAndAttendanceRecordIdOrderByCorrectedAtDesc(
            UUID tenantId,
            UUID attendanceRecordId
    );
}
