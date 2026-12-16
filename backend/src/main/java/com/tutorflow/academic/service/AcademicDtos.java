package com.tutorflow.academic.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.Announcement;
import com.tutorflow.academic.domain.AnnouncementCategory;
import com.tutorflow.academic.domain.AnnouncementRecipient;
import com.tutorflow.academic.domain.AnnouncementScope;
import com.tutorflow.academic.domain.AnnouncementStatus;
import com.tutorflow.academic.domain.GradingPolicy;
import com.tutorflow.academic.domain.RecipientDeliveryStatus;
import com.tutorflow.academic.domain.RemarkApprovalStatus;
import com.tutorflow.academic.domain.ReminderKind;
import com.tutorflow.academic.domain.ScheduledReminder;
import com.tutorflow.academic.domain.ScheduledReminderStatus;
import com.tutorflow.academic.domain.Subject;
import com.tutorflow.academic.domain.TestAttendanceStatus;
import com.tutorflow.academic.domain.TestResult;
import com.tutorflow.academic.domain.TestResultRevision;
import com.tutorflow.academic.domain.TestStatus;
import com.tutorflow.academic.domain.TutorRemark;

/**
 * Canonical Sprint 9 DTOs for subjects, tests, marks revisions, academic analytics,
 * tutor remarks & AI approval gate, announcements, and multi-category reminders.
 */
public final class AcademicDtos {

    private AcademicDtos() {
    }

    public record SubjectDto(
            UUID id,
            String code,
            String name,
            boolean active
    ) {
        public static SubjectDto from(Subject s) {
            return new SubjectDto(s.getId(), s.getCode(), s.getName(), s.isActive());
        }
    }

    public record TestDto(
            UUID id,
            UUID batchId,
            String batchName,
            UUID subjectId,
            String subjectName,
            String title,
            LocalDate testDate,
            BigDecimal maxMarks,
            BigDecimal passingMarks,
            GradingPolicy gradingPolicy,
            TestStatus status,
            UUID assignedTutorId,
            String cancelReason,
            int recordedResultsCount,
            int passedCount,
            double classAveragePercentage,
            int version,
            Instant publishedAt,
            Instant cancelledAt,
            Instant createdAt
    ) {
        public static TestDto from(
                AcademicTest t,
                String batchName,
                int recordedResultsCount,
                int passedCount,
                double classAveragePercentage
        ) {
            return new TestDto(
                    t.getId(),
                    t.getBatchId(),
                    batchName,
                    t.getSubjectId(),
                    t.getSubjectName(),
                    t.getTitle(),
                    t.getTestDate(),
                    t.getMaxMarks(),
                    t.getPassingMarks(),
                    t.getGradingPolicy(),
                    t.getStatus(),
                    t.getAssignedTutorId(),
                    t.getCancelReason(),
                    recordedResultsCount,
                    passedCount,
                    classAveragePercentage,
                    t.getVersion(),
                    t.getPublishedAt(),
                    t.getCancelledAt(),
                    t.getCreatedAt()
            );
        }
    }

    public record TestResultDto(
            UUID id,
            UUID testId,
            UUID studentId,
            String studentName,
            String admissionNumber,
            TestAttendanceStatus attendanceStatus,
            BigDecimal marksObtained,
            BigDecimal maxMarks,
            BigDecimal percentage,
            String gradeLabel,
            Boolean passed,
            String remarks,
            int revisionCount,
            Instant updatedAt
    ) {
        public static TestResultDto from(
                TestResult r,
                String studentName,
                String admissionNumber,
                BigDecimal maxMarks
        ) {
            return new TestResultDto(
                    r.getId(),
                    r.getTestId(),
                    r.getStudentId(),
                    studentName,
                    admissionNumber,
                    r.getAttendanceStatus(),
                    r.getMarksObtained(),
                    maxMarks,
                    r.getPercentage(),
                    r.getGradeLabel(),
                    r.getPassed(),
                    r.getRemarks(),
                    r.getRevisionCount(),
                    r.getUpdatedAt()
            );
        }
    }

    public record TestResultRevisionDto(
            UUID id,
            UUID testResultId,
            UUID testId,
            UUID studentId,
            String studentName,
            BigDecimal previousMarks,
            BigDecimal newMarks,
            TestAttendanceStatus previousAttendanceStatus,
            TestAttendanceStatus newAttendanceStatus,
            String revisionReason,
            Instant createdAt
    ) {
        public static TestResultRevisionDto from(TestResultRevision rev, String studentName) {
            return new TestResultRevisionDto(
                    rev.getId(),
                    rev.getTestResultId(),
                    rev.getTestId(),
                    rev.getStudentId(),
                    studentName,
                    rev.getPreviousMarks(),
                    rev.getNewMarks(),
                    rev.getPreviousAttendanceStatus(),
                    rev.getNewAttendanceStatus(),
                    rev.getRevisionReason(),
                    rev.getCreatedAt()
            );
        }
    }

    public record StudentProgressSummaryRow(
            UUID studentId,
            String fullName,
            String admissionNumber,
            int testsAppeared,
            int testsAbsent,
            int testsExempt,
            int passedTests,
            double averagePercentage,
            double attendancePercentage,
            String trendLabel,
            List<StudentTestTrendPoint> testHistory
    ) {
    }

    public record StudentTestTrendPoint(
            UUID testId,
            String title,
            String subjectName,
            LocalDate testDate,
            TestAttendanceStatus attendanceStatus,
            BigDecimal marksObtained,
            BigDecimal maxMarks,
            BigDecimal percentage,
            String gradeLabel,
            Boolean passed
    ) {
    }

    public record AcademicAnalyticsDto(
            UUID batchId,
            int publishedTestsCount,
            int totalAppearedEntries,
            double overallAveragePercentage,
            double passRatePercentage,
            List<StudentProgressSummaryRow> studentProgress
    ) {
    }

    public record TutorRemarkDto(
            UUID id,
            UUID studentId,
            String studentName,
            UUID batchId,
            String authorName,
            String remarkText,
            boolean aiGenerated,
            boolean aiInsufficientData,
            int aiDataPointsCount,
            String aiTrendFlag,
            String uiDisclosureBadge,
            RemarkApprovalStatus approvalStatus,
            String approvedByName,
            Instant approvedAt,
            String rejectionReason,
            boolean parentVisible,
            Instant deliveredAt,
            int version,
            Instant createdAt
    ) {
        public static TutorRemarkDto from(TutorRemark tr, String studentName) {
            return new TutorRemarkDto(
                    tr.getId(),
                    tr.getStudentId(),
                    studentName,
                    tr.getBatchId(),
                    tr.getAuthorName(),
                    tr.getRemarkText(),
                    tr.isAiGenerated(),
                    tr.isAiInsufficientData(),
                    tr.getAiDataPointsCount(),
                    tr.getAiTrendFlag(),
                    tr.isAiGenerated() ? "AI Draft \u2022 Review Required" : "Tutor Remark",
                    tr.getApprovalStatus(),
                    tr.getApprovedByName(),
                    tr.getApprovedAt(),
                    tr.getRejectionReason(),
                    tr.isParentVisible(),
                    tr.getDeliveredAt(),
                    tr.getVersion(),
                    tr.getCreatedAt()
            );
        }
    }

    public record AnnouncementRecipientDto(
            UUID id,
            UUID studentId,
            String studentName,
            UUID guardianId,
            String recipientPhone,
            RecipientDeliveryStatus deliveryStatus,
            UUID notificationId,
            String skipReason
    ) {
        public static AnnouncementRecipientDto from(AnnouncementRecipient ar, String studentName) {
            return new AnnouncementRecipientDto(
                    ar.getId(),
                    ar.getStudentId(),
                    studentName,
                    ar.getGuardianId(),
                    ar.getRecipientPhone(),
                    ar.getDeliveryStatus(),
                    ar.getNotificationId(),
                    ar.getSkipReason()
            );
        }
    }

    public record AnnouncementDto(
            UUID id,
            String title,
            String messageBody,
            AnnouncementScope audienceScope,
            UUID batchId,
            String batchName,
            AnnouncementCategory category,
            Instant scheduledFor,
            AnnouncementStatus status,
            Instant dispatchedAt,
            int totalTargeted,
            int sentCount,
            int skippedInactiveCount,
            int skippedOptOutCount,
            int failedCount,
            List<AnnouncementRecipientDto> recipients,
            Instant createdAt
    ) {
        public static AnnouncementDto from(
                Announcement a,
                String batchName,
                List<AnnouncementRecipientDto> recipients
        ) {
            int sent = (int) recipients.stream().filter(r -> r.deliveryStatus() == RecipientDeliveryStatus.SENT).count();
            int skipInactive = (int) recipients.stream()
                    .filter(r -> r.deliveryStatus() == RecipientDeliveryStatus.SKIPPED_INACTIVE).count();
            int skipOptOut = (int) recipients.stream()
                    .filter(r -> r.deliveryStatus() == RecipientDeliveryStatus.SKIPPED_OPT_OUT).count();
            int failed = (int) recipients.stream().filter(r -> r.deliveryStatus() == RecipientDeliveryStatus.FAILED).count();
            return new AnnouncementDto(
                    a.getId(),
                    a.getTitle(),
                    a.getMessageBody(),
                    a.getAudienceScope(),
                    a.getBatchId(),
                    batchName,
                    a.getCategory(),
                    a.getScheduledFor(),
                    a.getStatus(),
                    a.getDispatchedAt(),
                    recipients.size(),
                    sent,
                    skipInactive,
                    skipOptOut,
                    failed,
                    recipients,
                    a.getCreatedAt()
            );
        }
    }

    public record ScheduledReminderDto(
            UUID id,
            ReminderKind reminderKind,
            UUID referenceId,
            UUID batchId,
            UUID studentId,
            LocalDate targetDate,
            String messageSummary,
            ScheduledReminderStatus status,
            String channel,
            int dispatchedCount,
            Instant createdAt
    ) {
        public static ScheduledReminderDto from(ScheduledReminder sr) {
            return new ScheduledReminderDto(
                    sr.getId(),
                    sr.getReminderKind(),
                    sr.getReferenceId(),
                    sr.getBatchId(),
                    sr.getStudentId(),
                    sr.getTargetDate(),
                    sr.getMessageSummary(),
                    sr.getStatus(),
                    sr.getChannel(),
                    sr.getDispatchedCount(),
                    sr.getCreatedAt()
            );
        }
    }

    public record ReminderEvaluationResult(
            LocalDate evaluatedDate,
            int testsReminded,
            int pendingAttendanceReminded,
            int upcomingClassesReminded,
            int unresolvedFeesReminded,
            int duplicatesSkipped,
            List<ScheduledReminderDto> reminders
    ) {
    }

    public record TestResultNotificationSummary(
            UUID testId,
            int eligibleCount,
            int sentCount,
            int queuedCount,
            int skippedOrFailedCount
    ) {
    }

    public record AnnouncementDispatchSummary(
            int announcementsDispatched,
            int sentCount,
            int queuedCount,
            int skippedCount,
            int failedCount
    ) {
    }
}
