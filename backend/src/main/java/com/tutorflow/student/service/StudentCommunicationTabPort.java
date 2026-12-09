package com.tutorflow.student.service;

import java.util.UUID;

/**
 * Optional read port implemented by the Notification module (Sprint 6+) to populate
 * live WhatsApp communication logs on the consolidated student profile without violating ADR-001.
 */
public interface StudentCommunicationTabPort {
    StudentDtos.CommunicationTabSection buildCommunicationTabForStudent(UUID tenantId, UUID studentId);
}
