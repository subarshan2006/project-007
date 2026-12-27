package com.tutorflow.fee.domain;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "fee_reminder_configs")
public class FeeReminderConfig extends BaseTenantEntity {

    @Column(name = "reminders_enabled", nullable = false)
    private boolean remindersEnabled = true;

    @Column(name = "upcoming_days_before", nullable = false)
    private int upcomingDaysBefore = 2;

    @Column(name = "overdue_repeat_days", nullable = false)
    private int overdueRepeatDays = 2;

    @Column(name = "max_reminders_per_invoice", nullable = false)
    private int maxRemindersPerInvoice = 6;

    @Column(name = "quiet_hours_start", nullable = false, length = 5)
    private String quietHoursStart = "21:00";

    @Column(name = "quiet_hours_end", nullable = false, length = 5)
    private String quietHoursEnd = "08:00";

    public boolean isRemindersEnabled() {
        return remindersEnabled;
    }

    public void setRemindersEnabled(boolean remindersEnabled) {
        this.remindersEnabled = remindersEnabled;
    }

    public int getUpcomingDaysBefore() {
        return upcomingDaysBefore;
    }

    public void setUpcomingDaysBefore(int upcomingDaysBefore) {
        this.upcomingDaysBefore = upcomingDaysBefore;
    }

    public int getOverdueRepeatDays() {
        return overdueRepeatDays;
    }

    public void setOverdueRepeatDays(int overdueRepeatDays) {
        this.overdueRepeatDays = overdueRepeatDays;
    }

    public int getMaxRemindersPerInvoice() {
        return maxRemindersPerInvoice;
    }

    public void setMaxRemindersPerInvoice(int maxRemindersPerInvoice) {
        this.maxRemindersPerInvoice = maxRemindersPerInvoice;
    }

    public String getQuietHoursStart() {
        return quietHoursStart;
    }

    public void setQuietHoursStart(String quietHoursStart) {
        this.quietHoursStart = quietHoursStart;
    }

    public String getQuietHoursEnd() {
        return quietHoursEnd;
    }

    public void setQuietHoursEnd(String quietHoursEnd) {
        this.quietHoursEnd = quietHoursEnd;
    }
}
