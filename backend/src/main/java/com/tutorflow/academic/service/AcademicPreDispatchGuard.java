package com.tutorflow.academic.service;

import java.util.Optional;
import java.util.UUID;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.Announcement;
import com.tutorflow.academic.domain.AnnouncementStatus;
import com.tutorflow.academic.domain.RemarkApprovalStatus;
import com.tutorflow.academic.domain.TestResult;
import com.tutorflow.academic.domain.TestStatus;
import com.tutorflow.academic.domain.TutorRemark;
import com.tutorflow.academic.repository.AcademicTestRepository;
import com.tutorflow.academic.repository.AnnouncementRepository;
import com.tutorflow.academic.repository.TestResultRepository;
import com.tutorflow.academic.repository.TutorRemarkRepository;
import com.tutorflow.notification.service.NotificationPreDispatchGuard;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ensures queued or retried academic remarks, announcements, and test results are cancelled
 * automatically if approval is revoked, an announcement is cancelled, or a test is unpublished/cancelled.
 */
@Component
public class AcademicPreDispatchGuard implements NotificationPreDispatchGuard {

    private final TutorRemarkRepository remarkRepository;
    private final AnnouncementRepository announcementRepository;
    private final TestResultRepository testResultRepository;
    private final AcademicTestRepository testRepository;

    public AcademicPreDispatchGuard(
            TutorRemarkRepository remarkRepository,
            AnnouncementRepository announcementRepository,
            TestResultRepository testResultRepository,
            AcademicTestRepository testRepository
    ) {
        this.remarkRepository = remarkRepository;
        this.announcementRepository = announcementRepository;
        this.testResultRepository = testResultRepository;
        this.testRepository = testRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> checkCancellationReason(
            UUID tenantId,
            String eventType,
            String referenceType,
            UUID referenceId
    ) {
        if (referenceId == null) {
            return Optional.empty();
        }
        if ("TUTOR_REMARK".equals(referenceType)) {
            Optional<TutorRemark> remarkOpt = remarkRepository.findByIdAndTenantId(referenceId, tenantId);
            if (remarkOpt.isEmpty()) {
                return Optional.of("REMARK_NOT_FOUND: Academic remark no longer exists.");
            }
            TutorRemark remark = remarkOpt.get();
            if (remark.getApprovalStatus() != RemarkApprovalStatus.APPROVED || !remark.isParentVisible()) {
                return Optional.of("REMARK_NOT_APPROVED: Academic remark is no longer approved for parent delivery.");
            }
        }
        if ("ANNOUNCEMENT".equals(referenceType)) {
            Optional<Announcement> annOpt = announcementRepository.findByIdAndTenantId(referenceId, tenantId);
            if (annOpt.isEmpty() || annOpt.get().getStatus() == AnnouncementStatus.CANCELLED) {
                return Optional.of("ANNOUNCEMENT_CANCELLED: Announcement was cancelled before WhatsApp dispatch.");
            }
        }
        if ("TEST_RESULT".equals(referenceType)) {
            Optional<TestResult> resultOpt = testResultRepository.findByIdAndTenantId(referenceId, tenantId);
            if (resultOpt.isEmpty()) {
                return Optional.of("TEST_RESULT_NOT_FOUND: Test result no longer exists.");
            }
            Optional<AcademicTest> testOpt = testRepository.findByIdAndTenantId(resultOpt.get().getTestId(), tenantId);
            if (testOpt.isEmpty() || testOpt.get().getStatus() != TestStatus.PUBLISHED) {
                return Optional.of("TEST_NOT_PUBLISHED: Test is cancelled or no longer published.");
            }
        }
        return Optional.empty();
    }
}
