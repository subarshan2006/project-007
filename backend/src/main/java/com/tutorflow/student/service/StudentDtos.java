package com.tutorflow.student.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.student.domain.Guardian;
import com.tutorflow.student.domain.GuardianConsentStatus;
import com.tutorflow.student.domain.GuardianRelationship;
import com.tutorflow.student.domain.GuardianStatus;
import com.tutorflow.student.domain.Student;
import com.tutorflow.student.domain.StudentGuardian;
import com.tutorflow.student.domain.StudentStatus;

/**
 * Canonical Student & Guardian read/write contracts.
 */
public final class StudentDtos {

    private StudentDtos() {
    }

    public record LinkedGuardianSummary(
            UUID guardianId,
            String fullName,
            GuardianRelationship relationship,
            String primaryPhone,
            String secondaryPhone,
            String email,
            boolean whatsappEnabled,
            String whatsappNumber,
            GuardianConsentStatus consentStatus,
            Instant consentUpdatedAt,
            String consentSource,
            String preferredLanguage,
            boolean primaryContact,
            boolean receivesNotifications,
            int totalLinkedStudents
    ) {
        public static LinkedGuardianSummary from(
                StudentGuardian link,
                Guardian guardian,
                int totalLinkedStudents
        ) {
            return new LinkedGuardianSummary(
                    guardian.getId(),
                    guardian.getFullName(),
                    link.getRelationship(),
                    guardian.getPrimaryPhone(),
                    guardian.getSecondaryPhone(),
                    guardian.getEmail(),
                    guardian.isWhatsappEnabled(),
                    guardian.getWhatsappNumber(),
                    guardian.getConsentStatus(),
                    guardian.getConsentUpdatedAt(),
                    guardian.getConsentSource(),
                    guardian.getPreferredLanguage(),
                    link.isPrimaryContact(),
                    link.isReceivesNotifications(),
                    totalLinkedStudents
            );
        }
    }

    public record StudentDto(
            UUID id,
            String fullName,
            String admissionNumber,
            String schoolName,
            String educationBoard,
            String grade,
            List<String> subjects,
            UUID assignedTutorId,
            LocalDate joiningDate,
            LocalDate dateOfBirth,
            String alternativeContactNumber,
            String preferredLanguage,
            Map<String, Boolean> notificationPreferences,
            StudentStatus status,
            String notes,
            BigDecimal monthlyFeeAmount,
            Integer feeDueDay,
            boolean autoGenerateFee,
            Instant deactivatedAt,
            Instant archivedAt,
            Instant rejoinedAt,
            Instant createdAt,
            Instant updatedAt,
            List<LinkedGuardianSummary> guardians
    ) {
        public static StudentDto from(Student student, List<LinkedGuardianSummary> guardians) {
            return new StudentDto(
                    student.getId(),
                    student.getFullName(),
                    student.getAdmissionNumber(),
                    student.getSchoolName(),
                    student.getEducationBoard(),
                    student.getGrade(),
                    List.copyOf(student.getSubjects()),
                    student.getAssignedTutorId(),
                    student.getJoiningDate(),
                    student.getDateOfBirth(),
                    student.getAlternativeContactNumber(),
                    student.getPreferredLanguage(),
                    student.getNotificationPreferences() != null
                            ? Map.copyOf(student.getNotificationPreferences())
                            : Student.defaultNotificationPreferences(),
                    student.getStatus(),
                    student.getNotes(),
                    student.getMonthlyFeeAmount(),
                    student.getFeeDueDay(),
                    student.isAutoGenerateFee(),
                    student.getDeactivatedAt(),
                    student.getArchivedAt(),
                    student.getRejoinedAt(),
                    student.getCreatedAt(),
                    student.getUpdatedAt(),
                    guardians
            );
        }
    }

    public record StudentBrief(
            UUID id,
            String fullName,
            String admissionNumber,
            String grade,
            StudentStatus status
    ) {
        public static StudentBrief from(Student student) {
            return new StudentBrief(
                    student.getId(),
                    student.getFullName(),
                    student.getAdmissionNumber(),
                    student.getGrade(),
                    student.getStatus()
            );
        }
    }

    public record LinkedStudentBrief(
            UUID studentId,
            String fullName,
            String admissionNumber,
            String grade,
            StudentStatus status,
            GuardianRelationship relationship,
            boolean primaryContact,
            boolean receivesNotifications
    ) {
    }

    public record GuardianDto(
            UUID id,
            String fullName,
            String primaryPhone,
            String secondaryPhone,
            String email,
            boolean whatsappEnabled,
            String whatsappNumber,
            GuardianConsentStatus consentStatus,
            Instant consentUpdatedAt,
            String consentSource,
            String preferredLanguage,
            GuardianStatus status,
            Instant createdAt,
            Instant updatedAt,
            List<LinkedStudentBrief> students
    ) {
        public static GuardianDto from(Guardian guardian, List<LinkedStudentBrief> students) {
            return new GuardianDto(
                    guardian.getId(),
                    guardian.getFullName(),
                    guardian.getPrimaryPhone(),
                    guardian.getSecondaryPhone(),
                    guardian.getEmail(),
                    guardian.isWhatsappEnabled(),
                    guardian.getWhatsappNumber(),
                    guardian.getConsentStatus(),
                    guardian.getConsentUpdatedAt(),
                    guardian.getConsentSource(),
                    guardian.getPreferredLanguage(),
                    guardian.getStatus(),
                    guardian.getCreatedAt(),
                    guardian.getUpdatedAt(),
                    students
            );
        }
    }

    public record BatchTabSection(String sprintTarget, List<MapItem> items) {
    }

    public record AttendanceTabSection(
            String sprintTarget,
            int totalSessions,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            List<MapItem> records
    ) {
    }

    public record FeeTabSection(
            String sprintTarget,
            String currencyCode,
            BigDecimal totalBilled,
            BigDecimal totalPaid,
            BigDecimal outstandingBalance,
            List<MapItem> invoices
    ) {
    }

    public record AcademicTabSection(
            String sprintTarget,
            int testsCount,
            List<MapItem> results,
            List<MapItem> remarks
    ) {
    }

    public record DailyStudyTabSection(
            int entriesCount,
            List<MapItem> entries
    ) {
    }

    public record CommunicationTabSection(
            String sprintTarget,
            int notificationsCount,
            List<MapItem> messages
    ) {
    }

    public record MapItem(String id, String title, String status, String timestamp) {
    }

    public record DuplicateCandidate(
            UUID studentId,
            String fullName,
            String admissionNumber,
            String grade,
            StudentStatus status,
            String matchedOn
    ) {
    }

    public record ImportErrorRow(int rowNumber, String studentName, String reason) {
    }

    public record ImportStudentsResponse(
            int totalRows,
            int createdCount,
            int skippedDuplicatesCount,
            int errorCount,
            List<StudentDto> createdStudents,
            List<ImportErrorRow> errors
    ) {
    }

    public record StudentProfileResponse(
            StudentDto student,
            List<LinkedGuardianSummary> guardians,
            List<AuditRecorder.AuditLogView> lifecycleHistory,
            BatchTabSection batches,
            AttendanceTabSection attendance,
            DailyStudyTabSection dailyStudy,
            HomeworkTabSection homework,
            FeeTabSection fees,
            AcademicTabSection academics,
            CommunicationTabSection communications
    ) {
    }

    public record HomeworkTabSection(
            int totalCount,
            List<MapItem> items
    ) {
    }
}
