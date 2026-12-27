package com.tutorflow.attendance.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.attendance.domain.AttendanceCorrection;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.timetable.service.TimetableDtos;

/**
 * Canonical Sprint 5 DTOs for session attendance sheets, draft/finalization responses,
 * correction audit entries, daily summaries, and batch/student history views.
 */
public final class AttendanceDtos {

    private AttendanceDtos() {
    }

    public record AttendanceRecordDto(
            UUID id,
            UUID classSessionId,
            UUID batchId,
            UUID studentId,
            LocalDate sessionDate,
            AttendanceStatus status,
            String remarks,
            String arrivalTime,
            String departureTime,
            boolean earlyDeparture,
            boolean lateArrival,
            UUID markedByUserId,
            Instant markedAt,
            boolean finalized,
            Instant finalizedAt,
            long version
    ) {
        public static AttendanceRecordDto from(AttendanceRecord r) {
            return new AttendanceRecordDto(
                    r.getId(),
                    r.getClassSessionId(),
                    r.getBatchId(),
                    r.getStudentId(),
                    r.getSessionDate(),
                    r.getStatus(),
                    r.getRemarks(),
                    r.getArrivalTime(),
                    r.getDepartureTime(),
                    r.isEarlyDeparture(),
                    r.isLateArrival(),
                    r.getMarkedByUserId(),
                    r.getMarkedAt(),
                    r.isFinalized(),
                    r.getFinalizedAt(),
                    r.getVersion()
            );
        }
    }

    public record CorrectionDto(
            UUID id,
            UUID attendanceRecordId,
            UUID classSessionId,
            UUID studentId,
            String studentName,
            AttendanceStatus oldStatus,
            AttendanceStatus newStatus,
            String oldRemarks,
            String newRemarks,
            UUID actorUserId,
            String reason,
            boolean alertSuperseded,
            Instant correctedAt
    ) {
        public static CorrectionDto from(AttendanceCorrection c, String studentName) {
            return new CorrectionDto(
                    c.getId(),
                    c.getAttendanceRecordId(),
                    c.getClassSessionId(),
                    c.getStudentId(),
                    studentName,
                    c.getOldStatus(),
                    c.getNewStatus(),
                    c.getOldRemarks(),
                    c.getNewRemarks(),
                    c.getActorUserId(),
                    c.getReason(),
                    c.isAlertSuperseded(),
                    c.getCorrectedAt()
            );
        }
    }

    public record SessionStudentRowDto(
            UUID recordId,
            UUID studentId,
            String fullName,
            String admissionNumber,
            String grade,
            LocalDate enrolledFrom,
            LocalDate enrolledTo,
            AttendanceStatus status,
            String remarks,
            String arrivalTime,
            String departureTime,
            boolean earlyDeparture,
            boolean lateArrival,
            boolean finalized,
            Long version,
            Instant markedAt,
            Instant finalizedAt
    ) {
    }

    public record SessionAttendanceSheetDto(
            TimetableDtos.ClassSessionDto session,
            String attendanceLatePolicy,
            String attendanceLeavePolicy,
            long attendanceVersion,
            boolean finalized,
            Instant finalizedAt,
            UUID finalizedByUserId,
            boolean canMark,
            boolean canCorrect,
            int eligibleCount,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            int unmarkedCount,
            long absentOutboxQueuedCount,
            List<SessionStudentRowDto> rows,
            List<CorrectionDto> corrections
    ) {
    }

    public record SubmitSessionAttendanceResponse(
            UUID classSessionId,
            boolean finalized,
            long attendanceVersion,
            Instant savedAt,
            int totalProcessed,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            int absentOutboxEventsQueued,
            SessionAttendanceSheetDto sheet
    ) {
    }

    public record CorrectionResultDto(
            AttendanceRecordDto record,
            CorrectionDto correction,
            boolean outboxNotificationQueued,
            boolean alertSuperseded
    ) {
    }

    public record AttendanceSummaryStats(
            int totalMarked,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            double attendancePercentage,
            String attendanceLatePolicy,
            String attendanceLeavePolicy
    ) {
    }

    public record DailySessionSummaryRow(
            TimetableDtos.ClassSessionDto session,
            int eligibleCount,
            int markedCount,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            boolean missingAttendance
    ) {
    }

    public record DailyAttendanceSummaryDto(
            LocalDate date,
            int totalSessions,
            int finalizedSessions,
            int draftSessions,
            int pendingSessions,
            int cancelledSessions,
            List<DailySessionSummaryRow> sessions
    ) {
    }

    public record BatchAttendanceHistoryDto(
            BatchDtos.BatchDto batch,
            LocalDate fromDate,
            LocalDate toDate,
            AttendanceSummaryStats summary,
            List<DailySessionSummaryRow> sessions
    ) {
    }

    public record StudentAttendanceRecordRow(
            UUID recordId,
            UUID classSessionId,
            UUID batchId,
            String batchName,
            LocalDate sessionDate,
            Instant startsAt,
            Instant endsAt,
            AttendanceStatus status,
            String remarks,
            boolean finalized,
            Instant finalizedAt,
            long version
    ) {
    }

    public record StudentAttendanceHistoryDto(
            UUID studentId,
            String studentName,
            String admissionNumber,
            String grade,
            LocalDate fromDate,
            LocalDate toDate,
            AttendanceSummaryStats summary,
            List<StudentAttendanceRecordRow> records,
            List<CorrectionDto> corrections
    ) {
    }
}
