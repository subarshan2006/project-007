package com.tutorflow.fee.service;

import java.time.LocalDate;
import java.time.LocalTime;

import com.tutorflow.fee.domain.ReminderStage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeeReminderScheduleAndChatbotTest {

    @Test
    void followsExactTwoDaysBeforeOnDueDateAndTwoDaysAfterScheduleAndQuietHours() {
        LocalDate dueDate = LocalDate.of(2026, 12, 10);

        // 3 days before -> no reminder
        assertNull(FeeReminderService.resolveReminderStage(LocalDate.of(2026, 12, 7), dueDate, 2, 2));
        // 2 days before -> UPCOMING
        assertEquals(ReminderStage.UPCOMING,
                FeeReminderService.resolveReminderStage(LocalDate.of(2026, 12, 8), dueDate, 2, 2));
        // On due date -> DUE_DATE
        assertEquals(ReminderStage.DUE_DATE,
                FeeReminderService.resolveReminderStage(LocalDate.of(2026, 12, 10), dueDate, 2, 2));
        // 1 day after due date -> wait until 2 days after
        assertNull(FeeReminderService.resolveReminderStage(LocalDate.of(2026, 12, 11), dueDate, 2, 2));
        // 2 days after due date -> OVERDUE
        assertEquals(ReminderStage.OVERDUE,
                FeeReminderService.resolveReminderStage(LocalDate.of(2026, 12, 12), dueDate, 2, 2));

        // Overnight quiet hours 21:00 - 08:00
        assertTrue(FeeReminderService.isWithinQuietHours(LocalTime.of(22, 30), "21:00", "08:00"));
        assertTrue(FeeReminderService.isWithinQuietHours(LocalTime.of(6, 45), "21:00", "08:00"));
        assertFalse(FeeReminderService.isWithinQuietHours(LocalTime.of(9, 15), "21:00", "08:00"));
    }
}
