package com.tutorflow.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Controls automated background schedulers for fee reminders, scheduled announcements,
 * and multi-category academic reminders.
 */
@ConfigurationProperties(prefix = "tutorflow.scheduler")
public record SchedulerProperties(
        boolean enabled,
        long announcementsPollDelayMs,
        String feeRemindersCron,
        String academicRemindersCron
) {
}
