package com.tutorflow.student.service;

import java.util.UUID;

public interface StudentHomeworkTabPort {
    StudentDtos.HomeworkTabSection buildHomeworkTabForStudent(UUID tenantId, UUID studentId);
}
