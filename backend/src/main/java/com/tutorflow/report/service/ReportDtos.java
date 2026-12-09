package com.tutorflow.report.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.report.domain.ExportFormat;
import com.tutorflow.report.domain.ReportJob;
import com.tutorflow.report.domain.ReportJobStatus;
import com.tutorflow.report.domain.ReportType;

/**
 * Canonical Sprint 8 DTOs for Daily Attendance, Monthly Attendance, Finance,
 * Centre Administration, Individual Student reports, Tabular Export Models, and Async Snapshot Jobs.
 */
public final class ReportDtos {

    private ReportDtos() {
    }

    public record NotificationBreakdownDto(
            int totalAbsentAlerts,
            int sentCount,
            int deliveredCount,
            int readCount,
            int failedCount,
            int queuedCount,
            int cancelledCount
    ) {
    }

    public record DailySessionReportRow(
            UUID sessionId,
            UUID batchId,
            String batchName,
            String subject,
            String tutorName,
            Instant startsAt,
            Instant endsAt,
            String sessionStatus,
            boolean finalized,
            int eligibleCount,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            int unmarkedCount,
            double attendanceRate,
            NotificationBreakdownDto notifications
    ) {
    }

    public record DailyBatchBreakdownRow(
            UUID batchId,
            String batchName,
            int scheduledSessions,
            int finalizedSessions,
            int cancelledSessions,
            int eligibleTotal,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            double attendanceRate
    ) {
    }

    public record DailyAttendanceReportDto(
            LocalDate date,
            String timezone,
            String scope,
            String latePolicy,
            String leavePolicy,
            int scheduledSessions,
            int finalizedSessions,
            int cancelledSessions,
            int totalEligible,
            int totalPresent,
            int totalAbsent,
            int totalLate,
            int totalLeave,
            double overallAttendanceRate,
            NotificationBreakdownDto notificationSummary,
            List<DailySessionReportRow> sessions,
            List<DailyBatchBreakdownRow> batchBreakdown
    ) {
    }

    public record DailyTrendPoint(
            LocalDate date,
            int sessionsCount,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            double attendanceRate
    ) {
    }

    public record BatchComparisonRow(
            UUID batchId,
            String batchName,
            int activeSessions,
            int totalMarked,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            double attendanceRate
    ) {
    }

    public record StudentAttendanceComparisonRow(
            UUID studentId,
            String fullName,
            String admissionNumber,
            String grade,
            int eligibleMarkedCount,
            int presentCount,
            int absentCount,
            int lateCount,
            int leaveCount,
            double attendanceRate
    ) {
    }

    public record MonthlyAttendanceReportDto(
            String billingMonth,
            LocalDate fromDate,
            LocalDate toDate,
            String timezone,
            String scope,
            String latePolicy,
            String leavePolicy,
            int totalActiveSessions,
            int cancelledSessions,
            int totalMarkedRecords,
            double overallAttendanceRate,
            List<DailyTrendPoint> absenceTrend,
            List<BatchComparisonRow> batchComparison,
            List<StudentAttendanceComparisonRow> studentComparison
    ) {
    }

    public record CollectionTrendPoint(
            String period,
            int invoiceCount,
            BigDecimal billedAmount,
            BigDecimal collectedNetAmount,
            BigDecimal refundedAmount
    ) {
    }

    public record InvoiceReportRow(
            UUID invoiceId,
            String invoiceNumber,
            UUID studentId,
            String studentName,
            String billingMonth,
            LocalDate issueDate,
            LocalDate dueDate,
            String status,
            BigDecimal totalAmount,
            BigDecimal discountAmount,
            BigDecimal lateFeeAmount,
            BigDecimal waivedAmount,
            BigDecimal netCollectedAmount,
            BigDecimal refundedAmount,
            BigDecimal balanceAmount
    ) {
    }

    public record FinanceReportDto(
            LocalDate fromDate,
            LocalDate toDate,
            String timezone,
            String currencyCode,
            int totalInvoices,
            int overdueInvoicesCount,
            BigDecimal totalBilled,
            BigDecimal totalDiscounts,
            BigDecimal totalLateFees,
            BigDecimal totalWaived,
            BigDecimal totalCollectedGross,
            BigDecimal totalRefunded,
            BigDecimal netCollected,
            BigDecimal totalOutstanding,
            BigDecimal overdueAmount,
            boolean reconciled,
            List<CollectionTrendPoint> collectionTrend,
            List<InvoiceReportRow> invoices
    ) {
    }

    public record TutorActivityReportRow(
            UUID tutorId,
            String tutorName,
            String status,
            int assignedBatchesCount,
            int totalSessionsInPeriod,
            int completedSessionsInPeriod,
            int cancelledSessionsInPeriod,
            int attendanceRecordsMarked
    ) {
    }

    public record BatchAdminReportRow(
            UUID batchId,
            String batchName,
            String grade,
            String assignedTutorName,
            String status,
            Integer capacity,
            int activeEnrollmentCount
    ) {
    }

    public record CentreAdminReportDto(
            LocalDate fromDate,
            LocalDate toDate,
            String timezone,
            int totalStudents,
            int activeStudents,
            int newAdmissionsInPeriod,
            int inactiveStudents,
            int archivedStudents,
            int activeBatches,
            int inactiveBatches,
            int unassignedActiveBatches,
            int activeTutors,
            List<BatchAdminReportRow> batches,
            List<TutorActivityReportRow> tutorActivity
    ) {
    }

    public record StudentIndividualReportDto(
            UUID studentId,
            String fullName,
            String admissionNumber,
            String grade,
            String status,
            LocalDate joiningDate,
            LocalDate fromDate,
            LocalDate toDate,
            String timezone,
            String currencyCode,
            int attendanceMarked,
            int attendancePresent,
            int attendanceAbsent,
            int attendanceLate,
            int attendanceLeave,
            double attendancePercentage,
            BigDecimal totalBilled,
            BigDecimal totalPaid,
            BigDecimal outstandingBalance,
            int recordedTestsCount,
            int tutorRemarksCount,
            int whatsappNotificationsSent,
            List<String> enrolledBatchNames,
            List<InvoiceReportRow> invoices
    ) {
    }

    public record ReportJobDto(
            UUID id,
            ReportType reportType,
            ExportFormat exportFormat,
            String scope,
            ReportJobStatus status,
            String errorMessage,
            int rowCount,
            Instant startedAt,
            Instant completedAt,
            Instant createdAt,
            Map<String, Object> parameters
    ) {
        public static ReportJobDto from(ReportJob job) {
            return new ReportJobDto(
                    job.getId(),
                    job.getReportType(),
                    job.getExportFormat(),
                    job.getScope(),
                    job.getStatus(),
                    job.getErrorMessage(),
                    job.getRowCount(),
                    job.getStartedAt(),
                    job.getCompletedAt(),
                    job.getCreatedAt(),
                    job.getParameters() != null ? job.getParameters() : Map.of()
            );
        }
    }

    public record ExportTableModel(
            String title,
            String subtitle,
            String centreName,
            String timezone,
            List<String> summaryLines,
            List<String> headers,
            List<List<Object>> rows
    ) {
    }
}
