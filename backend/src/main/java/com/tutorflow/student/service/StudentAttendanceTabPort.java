package com.tutorflow.student.service;

import java.util.UUID;

/**
 * Optional read port implemented by the Attendance module (Sprint 5+) to populate
 * live attendance statistics and recent records on the consolidated student profile
 * without violating ADR-001.
 */
public interface StudentAttendanceTabPort {
    StudentDtos.AttendanceTabSection buildAttendanceTabForStudent(UUID tenantId, UUID studentId);
}
