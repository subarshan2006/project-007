package com.tutorflow.student.service;

import java.util.UUID;

/**
 * Decoupled port populating the Daily Study history tab in the Student Profile view.
 */
public interface StudentDailyStudyTabPort {
    StudentDtos.DailyStudyTabSection buildDailyStudyTabForStudent(UUID tenantId, UUID studentId);
}
