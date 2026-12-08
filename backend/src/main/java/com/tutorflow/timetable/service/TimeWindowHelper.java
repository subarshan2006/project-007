package com.tutorflow.timetable.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.timetable.domain.ClassSchedule;

/**
 * Pure time-range, timezone boundary, and weekly schedule overlap utilities.
 */
public final class TimeWindowHelper {

    private static final int MINUTES_PER_DAY = 1440;
    private static final int MINUTES_PER_WEEK = 7 * MINUTES_PER_DAY;
    private static final int MIN_DURATION_MINUTES = 15;
    private static final int MAX_OVERNIGHT_DURATION_MINUTES = 12 * 60;

    private TimeWindowHelper() {
    }

    public static UtcTimeBounds computeUtcBounds(
            LocalDate sessionDate,
            LocalTime startTime,
            LocalTime endTime,
            boolean spansNextDay,
            ZoneId zone
    ) {
        validateTimePair(startTime, endTime, spansNextDay);
        ZonedDateTime startZdt = ZonedDateTime.of(sessionDate, startTime, zone);
        LocalDate endDate = spansNextDay ? sessionDate.plusDays(1) : sessionDate;
        ZonedDateTime endZdt = ZonedDateTime.of(endDate, endTime, zone);
        return new UtcTimeBounds(startZdt.toInstant(), endZdt.toInstant());
    }

    public static void validateTimePair(LocalTime startTime, LocalTime endTime, boolean spansNextDay) {
        if (startTime == null || endTime == null) {
            throw validationError("startTime", "Start time and end time are required.");
        }
        int durationMinutes = durationMinutes(startTime, endTime, spansNextDay);
        if (!spansNextDay) {
            if (!endTime.isAfter(startTime)) {
                throw validationError(
                        "endTime",
                        "End time must be after start time (or enable spansNextDay for overnight sessions)."
                );
            }
        } else {
            if (!endTime.isBefore(startTime) && !endTime.equals(LocalTime.MIDNIGHT)) {
                throw validationError(
                        "endTime",
                        "Overnight classes must end on the next morning after midnight."
                );
            }
            if (durationMinutes > MAX_OVERNIGHT_DURATION_MINUTES) {
                throw validationError("endTime", "Overnight session duration cannot exceed 12 hours.");
            }
        }
        if (durationMinutes < MIN_DURATION_MINUTES) {
            throw validationError("endTime", "Session duration must be at least 15 minutes.");
        }
    }

    public static int durationMinutes(LocalTime startTime, LocalTime endTime, boolean spansNextDay) {
        int startMin = startTime.getHour() * 60 + startTime.getMinute();
        int endMin = endTime.getHour() * 60 + endTime.getMinute();
        if (spansNextDay) {
            return (MINUTES_PER_DAY - startMin) + endMin;
        }
        return endMin - startMin;
    }

    public static boolean schedulesOverlap(
            ClassSchedule a,
            ClassSchedule b,
            LocalDate minimumEffectiveDate
    ) {
        LocalDate aStart = maxDate(a.getEffectiveFrom(), minimumEffectiveDate);
        LocalDate bStart = maxDate(b.getEffectiveFrom(), minimumEffectiveDate);
        LocalDate aEnd = a.getEffectiveTo();
        LocalDate bEnd = b.getEffectiveTo();

        if (!dateRangesOverlap(aStart, aEnd, bStart, bEnd)) {
            return false;
        }

        int aWeekStart = (a.getDayOfWeek().getValue() - 1) * MINUTES_PER_DAY
                + a.getStartTime().getHour() * 60 + a.getStartTime().getMinute();
        int aWeekEnd = aWeekStart + durationMinutes(a.getStartTime(), a.getEndTime(), a.isSpansNextDay());

        int bWeekStart = (b.getDayOfWeek().getValue() - 1) * MINUTES_PER_DAY
                + b.getStartTime().getHour() * 60 + b.getStartTime().getMinute();
        int bWeekEnd = bWeekStart + durationMinutes(b.getStartTime(), b.getEndTime(), b.isSpansNextDay());

        for (int offset : new int[]{-MINUTES_PER_WEEK, 0, MINUTES_PER_WEEK}) {
            if (aWeekStart < (bWeekEnd + offset) && (bWeekStart + offset) < aWeekEnd) {
                return true;
            }
        }
        return false;
    }

    public static boolean utcIntervalsOverlap(Instant s1, Instant e1, Instant s2, Instant e2) {
        return s1.isBefore(e2) && s2.isBefore(e1);
    }

    public static boolean dateRangesOverlap(LocalDate aStart, LocalDate aEnd, LocalDate bStart, LocalDate bEnd) {
        if (aEnd != null && bStart != null && aEnd.isBefore(bStart)) {
            return false;
        }
        return bEnd == null || aStart == null || !bEnd.isBefore(aStart);
    }

    private static LocalDate maxDate(LocalDate d1, LocalDate d2) {
        if (d1 == null) return d2;
        if (d2 == null) return d1;
        return d1.isAfter(d2) ? d1 : d2;
    }

    private static ApiException validationError(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                "One or more request fields failed validation.",
                null,
                List.of(new GlobalExceptionHandler.FieldViolation(field, message))
        );
    }

    public record UtcTimeBounds(Instant startsAt, Instant endsAt) {
        public long durationMinutes() {
            return Duration.between(startsAt, endsAt).toMinutes();
        }
    }
}
