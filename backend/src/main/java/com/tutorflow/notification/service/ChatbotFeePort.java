package com.tutorflow.notification.service;

import java.util.UUID;

public interface ChatbotFeePort {
    String summarizeStudentFees(UUID tenantId, UUID studentId, String preferredLanguage);
}
