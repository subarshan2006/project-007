package com.tutorflow.timetable.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import com.tutorflow.common.error.ApiException;
import com.tutorflow.timetable.domain.ClassSchedule;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TimeWindowHelperTest {

    @Test
    void handlesTimezoneBoundariesBackToBackSlotsAndOvernightWraparound() {
        // Back-to-back schedules on Monday do NOT overlap
        ClassSchedule monMorning = schedule(DayOfWeek.MONDAY, LocalTime.of(17, 0), LocalTime.of(18, 0), false);
        ClassSchedule monEvening = schedule(DayOfWeek.MONDAY, LocalTime.of(18, 0), LocalTime.of(19, 0), false);
        assertThat(TimeWindowHelper.schedulesOverlap(monMorning, monEvening, null)).isFalse();

        // Overnight Monday 23:00-01:00 overlaps Tuesday 00:30-01:30
        ClassSchedule monOvernight = schedule(DayOfWeek.MONDAY, LocalTime.of(23, 0), LocalTime.of(1, 0), true);
        ClassSchedule tueEarly = schedule(DayOfWeek.TUESDAY, LocalTime.of(0, 30), LocalTime.of(1, 30), false);
        assertThat(TimeWindowHelper.schedulesOverlap(monOvernight, tueEarly, null)).isTrue();

        // Timezone boundary: 01:00 IST on Dec 10 is 2026-12-09T19:30:00Z in UTC
        TimeWindowHelper.UtcTimeBounds bounds = TimeWindowHelper.computeUtcBounds(
                LocalDate.of(2026, 12, 10),
                LocalTime.of(1, 0),
                LocalTime.of(2, 0),
                false,
                ZoneId.of("Asia/Kolkata")
        );
        assertThat(bounds.startsAt().toString()).isEqualTo("2026-12-09T19:30:00Z");
        assertThat(bounds.durationMinutes()).isEqualTo(60);

        // End before start without spansNextDay rejected
        assertThatThrownBy(() -> TimeWindowHelper.validateTimePair(LocalTime.of(18, 0), LocalTime.of(17, 0), false))
                .isInstanceOf(ApiException.class);
    }

    private static ClassSchedule schedule(
            DayOfWeek dow,
            LocalTime start,
            LocalTime end,
            boolean spansNextDay
    ) {
        ClassSchedule cs = new ClassSchedule();
        cs.setDayOfWeek(dow);
        cs.setStartTime(start);
        cs.setEndTime(end);
        cs.setSpansNextDay(spansNextDay);
        cs.setEffectiveFrom(LocalDate.of(2026, 12, 1));
        return cs;
    }
}
