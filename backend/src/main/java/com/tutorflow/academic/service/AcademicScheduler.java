package com.tutorflow.academic.service;

import java.util.List;
import java.util.UUID;

import com.tutorflow.audit.service.BackgroundJobService;
import com.tutorflow.common.config.SchedulerProperties;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Automated background scheduler for due scheduled announcements and daily multi-category
 * reminders across active tuition centres.
 */
@Service
public class AcademicScheduler {

    private static final Logger log = LoggerFactory.getLogger(AcademicScheduler.class);

    private final AnnouncementReminderService announcementReminderService;
    private final TenantService tenantService;
    private final BackgroundJobService jobService;
    private final SchedulerProperties schedulerProperties;

    public AcademicScheduler(
            AnnouncementReminderService announcementReminderService,
            TenantService tenantService,
            BackgroundJobService jobService,
            SchedulerProperties schedulerProperties
    ) {
        this.announcementReminderService = announcementReminderService;
        this.tenantService = tenantService;
        this.jobService = jobService;
        this.schedulerProperties = schedulerProperties;
    }

    @Scheduled(fixedDelayString = "${tutorflow.scheduler.announcements-poll-delay-ms:60000}")
    public void pollDueAnnouncements() {
        if (!schedulerProperties.enabled()) {
            return;
        }
        AcademicDtos.AnnouncementDispatchSummary summary =
                announcementReminderService.dispatchDueScheduledAnnouncements(null, null);
        if (summary.announcementsDispatched() > 0) {
            UUID jobId = jobService.startJob(null, "SCHEDULED_ANNOUNCEMENTS_DISPATCH");
            jobService.completeSuccess(
                    jobId,
                    "dispatched=" + summary.announcementsDispatched()
                            + ", sent=" + summary.sentCount()
                            + ", queued=" + summary.queuedCount()
            );
        }
    }

    @Scheduled(cron = "${tutorflow.scheduler.academic-reminders-cron:0 30 8 * * *}")
    public void scheduledReminderSweep() {
        if (!schedulerProperties.enabled()) {
            return;
        }
        runRemindersForAllActiveCentres();
    }

    public int runRemindersForAllActiveCentres() {
        List<TenantProfileDto> activeCentres = tenantService.listActiveCentres();
        int totalCreated = 0;
        for (TenantProfileDto centre : activeCentres) {
            UUID jobId = jobService.startJob(centre.id(), "ACADEMIC_REMINDERS_DAILY");
            try {
                AcademicDtos.ReminderEvaluationResult res =
                        announcementReminderService.evaluateAndDispatchRemindersForTenant(centre.id(), null, null);
                int count = res.testsReminded() + res.pendingAttendanceReminded()
                        + res.upcomingClassesReminded() + res.unresolvedFeesReminded();
                totalCreated += count;
                jobService.completeSuccess(
                        jobId,
                        "tests=" + res.testsReminded()
                                + ", pendingAtt=" + res.pendingAttendanceReminded()
                                + ", classes=" + res.upcomingClassesReminded()
                                + ", fees=" + res.unresolvedFeesReminded()
                );
            } catch (Exception ex) {
                log.error("Automated reminder sweep failed for tenantId={}", centre.id(), ex);
                jobService.completeFailure(jobId, ex.getMessage());
            }
        }
        return totalCreated;
    }
}
