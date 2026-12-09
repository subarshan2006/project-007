package com.tutorflow.dashboard.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import com.tutorflow.academic.service.AcademicService;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.domain.BatchStatus;
import com.tutorflow.batch.domain.TutorStatus;
import com.tutorflow.batch.service.BatchDtos;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.batch.service.TutorDirectoryService;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.fee.service.FeeBillingService;
import com.tutorflow.fee.service.FeeDtos;
import com.tutorflow.notification.service.NotificationDtos;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.repository.StudentRepository;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.service.TimetableDtos;
import com.tutorflow.timetable.service.TimetableService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aggregates live tenant-wide metrics for Admin Mode and strictly assigned-scope metrics for Tutor Mode.
 */
@Service
public class DashboardService {

    private final TenantService tenantService;
    private final StudentRepository studentRepository;
    private final BatchService batchService;
    private final TutorDirectoryService tutorDirectoryService;
    private final TimetableService timetableService;
    private final FeeBillingService feeBillingService;
    private final NotificationService notificationService;
    private final AcademicService academicService;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public DashboardService(
            TenantService tenantService,
            StudentRepository studentRepository,
            BatchService batchService,
            TutorDirectoryService tutorDirectoryService,
            TimetableService timetableService,
            FeeBillingService feeBillingService,
            NotificationService notificationService,
            AcademicService academicService,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.tenantService = tenantService;
        this.studentRepository = studentRepository;
        this.batchService = batchService;
        this.tutorDirectoryService = tutorDirectoryService;
        this.timetableService = timetableService;
        this.feeBillingService = feeBillingService;
        this.notificationService = notificationService;
        this.academicService = academicService;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AdminDashboardDto getAdminDashboard() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = todayInZone(centre.timezone());

        long totalStudents = studentRepository.countByTenantId(tenantId);
        long activeStudents = studentRepository.countByTenantIdAndStatus(tenantId, StudentStatus.ACTIVE);
        long inactiveStudents = studentRepository.countByTenantIdAndStatus(tenantId, StudentStatus.INACTIVE);
        long archivedStudents = studentRepository.countByTenantIdAndStatus(tenantId, StudentStatus.ARCHIVED);

        List<BatchDtos.BatchDto> allBatches = batchService
                .listBatches(null, null, null, null, null, 0, 100)
                .items();

        long activeBatches = allBatches.stream().filter(b -> b.status() == BatchStatus.ACTIVE).count();
        long inactiveBatches = allBatches.stream().filter(b -> b.status() == BatchStatus.INACTIVE).count();
        List<BatchDtos.BatchDto> unassignedBatches = allBatches.stream()
                .filter(b -> b.status() == BatchStatus.ACTIVE && b.assignedTutor() == null)
                .toList();
        int totalActiveEnrollments = allBatches.stream().mapToInt(BatchDtos.BatchDto::activeEnrollmentCount).sum();

        int activeTutorsCount = tutorDirectoryService.listTutors(TutorStatus.ACTIVE).size();

        List<TimetableDtos.ClassSessionDto> sessionsWindow = timetableService.listSessions(
                null,
                null,
                null,
                today.minusDays(7),
                today.plusDays(7),
                null
        );

        List<TimetableDtos.ClassSessionDto> todayClasses = sessionsWindow.stream()
                .filter(s -> today.equals(s.sessionDate()) && s.status() != SessionStatus.CANCELLED)
                .toList();

        List<TimetableDtos.ClassSessionDto> upcomingClasses = sessionsWindow.stream()
                .filter(s -> s.sessionDate().isAfter(today) && s.status() == SessionStatus.SCHEDULED)
                .limit(10)
                .toList();

        long pendingAttendanceCount = sessionsWindow.stream()
                .filter(s -> !s.sessionDate().isAfter(today)
                        && s.status() == SessionStatus.SCHEDULED
                        && !s.attendanceFinalized())
                .count();

        List<AuditRecorder.AuditLogView> recentActivity = auditRecorder
                .findTenantAuditLogs(tenantId, 0, 8)
                .items();

        FeeDtos.FeeDashboardSummary feeSummary = feeBillingService.computeDashboardSummary(tenantId);
        NotificationDtos.DeliveryStatusCounts notifCounts = notificationService.computeStatusCounts(tenantId);
        int queuedAlerts = (int) (notifCounts.pending() + notifCounts.queued());

        return new AdminDashboardDto(
                new CentreSummary(centre.id(), centre.code(), centre.name(), centre.currencyCode(), centre.timezone()),
                new StudentStats(totalStudents, activeStudents, inactiveStudents, archivedStudents),
                new BatchStats(
                        allBatches.size(),
                        activeBatches,
                        inactiveBatches,
                        unassignedBatches.size(),
                        totalActiveEnrollments
                ),
                new TutorStats(activeTutorsCount, todayClasses.size(), pendingAttendanceCount),
                todayClasses,
                upcomingClasses,
                unassignedBatches,
                new AdminHooks(
                        new AttendanceHook("Sprint 5", pendingAttendanceCount, todayClasses.size(), true),
                        new FeeHook("Sprint 7", centre.currencyCode(), feeSummary.pendingInvoicesCount(), feeSummary.overdueAmount(), true),
                        new NotificationHook("Sprint 6", queuedAlerts, true)
                ),
                recentActivity
        );
    }

    @Transactional(readOnly = true)
    public TutorDashboardDto getTutorDashboard() {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        TenantProfileDto centre = tenantService.getCurrentCentre();
        LocalDate today = todayInZone(centre.timezone());

        UUID callerTutorId = batchService.resolveTutorIdForUser(tenantId, ctx.userId()).orElse(null);
        BatchDtos.TutorDto tutorProfile = callerTutorId != null
                ? tutorDirectoryService.mapTutorsByUserId(tenantId).get(ctx.userId())
                : null;

        List<BatchDtos.BatchDto> assignedBatches = callerTutorId != null
                ? batchService.listBatches(null, BatchStatus.ACTIVE, null, null, "ASSIGNED", 0, 100).items()
                : List.of();

        int assignedStudentCount = callerTutorId != null
                ? batchService.findAssignedStudentIdsForUser(tenantId, ctx.userId()).size()
                : 0;

        List<TimetableDtos.ClassSessionDto> sessionsWindow = callerTutorId != null
                ? timetableService.listSessions(
                        null,
                        callerTutorId,
                        null,
                        today.minusDays(14),
                        today.plusDays(7),
                        "ASSIGNED"
                )
                : List.of();

        List<TimetableDtos.ClassSessionDto> todayClasses = sessionsWindow.stream()
                .filter(s -> today.equals(s.sessionDate()) && s.status() != SessionStatus.CANCELLED)
                .toList();

        List<TimetableDtos.ClassSessionDto> pendingAttendanceSessions = sessionsWindow.stream()
                .filter(s -> !s.sessionDate().isAfter(today)
                        && s.status() == SessionStatus.SCHEDULED
                        && !s.attendanceFinalized())
                .toList();

        List<TimetableDtos.ClassSessionDto> upcomingClasses = sessionsWindow.stream()
                .filter(s -> s.sessionDate().isAfter(today) && s.status() == SessionStatus.SCHEDULED)
                .limit(10)
                .toList();

        boolean canSwitchToAdmin = ctx.hasRole("CENTRE_ADMIN") || ctx.hasAnyPermission(
                "CENTRE_MANAGE",
                "USERS_MANAGE_TUTORS",
                "SETTINGS_MANAGE",
                "STUDENT_VIEW_ALL",
                "BATCH_VIEW_ALL",
                "REPORTS_VIEW_ALL"
        );

        return new TutorDashboardDto(
                new CentreSummary(centre.id(), centre.code(), centre.name(), centre.currencyCode(), centre.timezone()),
                tutorProfile != null,
                tutorProfile,
                canSwitchToAdmin,
                new TutorSummary(
                        assignedBatches.size(),
                        assignedStudentCount,
                        todayClasses.size(),
                        upcomingClasses.size(),
                        pendingAttendanceSessions.size()
                ),
                assignedBatches,
                todayClasses,
                pendingAttendanceSessions,
                upcomingClasses,
                new TutorHooks(
                        new AttendanceHook("Sprint 5", pendingAttendanceSessions.size(), todayClasses.size(), true),
                        liveAcademicHook(tenantId),
                        new NotificationHook("Sprint 6", 0, false)
                )
        );
    }

    private AcademicHook liveAcademicHook(UUID tenantId) {
        AcademicService.AcademicDashboardSummary summary = academicService.computeDashboardSummary(tenantId);
        return new AcademicHook(
                "Sprint 9",
                summary.publishedTestsCount(),
                summary.pendingAiReviewsCount(),
                true
        );
    }

    private LocalDate todayInZone(String timezone) {
        return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    public record CentreSummary(UUID id, String code, String name, String currencyCode, String timezone) {
    }

    public record StudentStats(long total, long active, long inactive, long archived) {
    }

    public record BatchStats(
            long total,
            long active,
            long inactive,
            long unassignedActiveCount,
            int totalActiveEnrollments
    ) {
    }

    public record TutorStats(long activeTutors, long todayClassesCount, long pendingAttendanceCount) {
    }

    public record AttendanceHook(
            String sprintTag,
            long pendingAttendanceSessions,
            long todaySessionsTotal,
            boolean ready
    ) {
    }

    public record FeeHook(
            String sprintTag,
            String currencyCode,
            int pendingInvoicesCount,
            String overdueAmount,
            boolean ready
    ) {
    }

    public record NotificationHook(String sprintTag, int queuedCount, boolean ready) {
    }

    public record AcademicHook(
            String sprintTag,
            int recentTestsCount,
            int pendingRemarksCount,
            boolean ready
    ) {
    }

    public record AdminHooks(
            AttendanceHook attendance,
            FeeHook fees,
            NotificationHook notifications
    ) {
    }

    public record AdminDashboardDto(
            CentreSummary centre,
            StudentStats studentStats,
            BatchStats batchStats,
            TutorStats tutorStats,
            List<TimetableDtos.ClassSessionDto> todayClasses,
            List<TimetableDtos.ClassSessionDto> upcomingClasses,
            List<BatchDtos.BatchDto> unassignedBatches,
            AdminHooks hooks,
            List<AuditRecorder.AuditLogView> recentActivity
    ) {
    }

    public record TutorSummary(
            int assignedBatchCount,
            int assignedStudentCount,
            int todayClassesCount,
            int upcomingClassesCount,
            int pendingAttendanceCount
    ) {
    }

    public record TutorHooks(
            AttendanceHook attendance,
            AcademicHook academics,
            NotificationHook notifications
    ) {
    }

    public record TutorDashboardDto(
            CentreSummary centre,
            boolean hasTutorProfile,
            BatchDtos.TutorDto tutorProfile,
            boolean canSwitchToAdmin,
            TutorSummary summary,
            List<BatchDtos.BatchDto> assignedBatches,
            List<TimetableDtos.ClassSessionDto> todayClasses,
            List<TimetableDtos.ClassSessionDto> pendingAttendanceSessions,
            List<TimetableDtos.ClassSessionDto> upcomingClasses,
            TutorHooks hooks
    ) {
    }
}
