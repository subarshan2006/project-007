package com.tutorflow.fee.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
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
 * Automated daily scheduler that refreshes overdue invoice statuses/late fees and dispatches
 * idempotent fee reminders across all active tuition centres in each centre's configured timezone.
 */
@Service
public class FeeScheduler {

    private static final Logger log = LoggerFactory.getLogger(FeeScheduler.class);
    private static final int DEFAULT_UPCOMING_WINDOW_DAYS = 2;
    private static final int NEXT_MONTH_PREGEN_DAYS = 7;

    private final TenantService tenantService;
    private final FeeBillingService billingService;
    private final FeeReminderService reminderService;
    private final BackgroundJobService jobService;
    private final SchedulerProperties schedulerProperties;
    private final Clock clock;

    public FeeScheduler(
            TenantService tenantService,
            FeeBillingService billingService,
            FeeReminderService reminderService,
            BackgroundJobService jobService,
            SchedulerProperties schedulerProperties,
            Clock clock
    ) {
        this.tenantService = tenantService;
        this.billingService = billingService;
        this.reminderService = reminderService;
        this.jobService = jobService;
        this.schedulerProperties = schedulerProperties;
        this.clock = clock;
    }

    @Scheduled(cron = "${tutorflow.scheduler.fee-reminders-cron:0 15 8 * * *}")
    public void scheduledFeeReminderSweep() {
        if (!schedulerProperties.enabled()) {
            return;
        }
        runForAllActiveCentres();
    }

    public int runForAllActiveCentres() {
        List<TenantProfileDto> activeCentres = tenantService.listActiveCentres();
        int totalProcessed = 0;
        for (TenantProfileDto centre : activeCentres) {
            UUID jobId = jobService.startJob(centre.id(), "FEE_REMINDERS_DAILY");
            try {
                LocalDate centreToday = LocalDate.now(clock.withZone(ZoneId.of(centre.timezone())));
                YearMonth currentYm = YearMonth.from(centreToday);
                int generatedCount = billingService.generateMonthlyInvoicesForTenant(
                        centre.id(), null, currentYm.toString(), centreToday
                ).invoicesCreated();

                YearMonth lookaheadYm = YearMonth.from(centreToday.plusDays(NEXT_MONTH_PREGEN_DAYS));
                if (lookaheadYm.isAfter(currentYm)) {
                    generatedCount += billingService.generateMonthlyInvoicesForTenant(
                            centre.id(), null, lookaheadYm.toString(), centreToday
                    ).invoicesCreated();
                }

                int overdueRefreshed = billingService.refreshOverdueAndApplyLateFeesForTenant(
                        centre.id(), null, null
                );
                FeeDtos.ReminderRunSummary summary = reminderService.runDueRemindersForTenant(
                        centre.id(), null, null, DEFAULT_UPCOMING_WINDOW_DAYS
                );
                totalProcessed += summary.invoicesEvaluated();
                jobService.completeSuccess(
                        jobId,
                        "generated=" + generatedCount
                                + ", overdueRefreshed=" + overdueRefreshed
                                + ", evaluated=" + summary.invoicesEvaluated()
                                + ", sent=" + summary.sentCount()
                                + ", skipped=" + summary.skippedCount()
                );
            } catch (Exception ex) {
                log.error("Automated fee reminder run failed for tenantId={}", centre.id(), ex);
                jobService.completeFailure(jobId, ex.getMessage());
            }
        }
        return totalProcessed;
    }
}
