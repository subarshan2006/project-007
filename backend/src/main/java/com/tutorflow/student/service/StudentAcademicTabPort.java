package com.tutorflow.student.service;

import java.util.UUID;

/**
 * Port implemented by the Sprint 9 Academic module so StudentService
 * can populate StudentProfileResponse.academics without module coupling.
 */
public interface StudentAcademicTabPort {

    StudentDtos.AcademicTabSection buildAcademicTabForStudent(UUID tenantId, UUID studentId);
}
