package com.tutorflow.notification.service;

import java.util.UUID;

public interface ChatbotAcademicPort {
    String summarizeHomework(UUID tenantId, UUID studentId, String preferredLanguage);

    String summarizeTodayStudy(UUID tenantId, UUID studentId, String preferredLanguage);

    String summarizeExamResults(UUID tenantId, UUID studentId, String preferredLanguage);

    String summarizeMonthlyReport(UUID tenantId, UUID studentId, String preferredLanguage);
}
