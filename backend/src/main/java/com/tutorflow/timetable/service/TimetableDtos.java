package com.tutorflow.timetable.service;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.tutorflow.timetable.domain.ClassSchedule;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.Holiday;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.domain.SessionType;

/**
 * Canonical Sprint 3 DTOs for Recurring Schedules, Holidays, and Materialized Class Sessions.
 */
public final class TimetableDtos {

    private TimetableDtos() {
    }

    public record ScheduleDto(
            UUID id,
            UUID batchId,
            DayOfWeek dayOfWeek,
            LocalTime startTime,
            LocalTime endTime,
            boolean spansNextDay,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            String room,
            boolean active,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static ScheduleDto from(ClassSchedule schedule) {
            return new ScheduleDto(
                    schedule.getId(),
                    schedule.getBatchId(),
                    schedule.getDayOfWeek(),
                    schedule.getStartTime(),
                    schedule.getEndTime(),
                    schedule.isSpansNextDay(),
                    schedule.getEffectiveFrom(),
                    schedule.getEffectiveTo(),
                    schedule.getRoom(),
                    schedule.isActive(),
                    schedule.getCreatedAt(),
                    schedule.getUpdatedAt()
            );
        }
    }

    public record ClassSessionDto(
            UUID id,
            UUID batchId,
            String batchName,
            UUID scheduleId,
            UUID tutorId,
            String tutorName,
            LocalDate sessionDate,
            Instant startsAt,
            Instant endsAt,
            String timezone,
            String subject,
            String room,
            SessionType sessionType,
            SessionStatus status,
            String cancellationReason,
            UUID rescheduledFromSessionId,
            boolean hasAttendance,
            boolean attendanceFinalized,
            Instant attendanceFinalizedAt,
            long attendanceVersion
    ) {
        public static ClassSessionDto from(ClassSession s, String batchName, String tutorName) {
            return new ClassSessionDto(
                    s.getId(),
                    s.getBatchId(),
                    batchName,
                    s.getScheduleId(),
                    s.getTutorId(),
                    tutorName,
                    s.getSessionDate(),
                    s.getStartsAt(),
                    s.getEndsAt(),
                    s.getTimezone(),
                    s.getSubject(),
                    s.getRoom(),
                    s.getSessionType(),
                    s.getStatus(),
                    s.getCancellationReason(),
                    s.getRescheduledFromSessionId(),
                    s.isHasAttendance(),
                    s.isAttendanceFinalized(),
                    s.getAttendanceFinalizedAt(),
                    s.getAttendanceVersion()
            );
        }
    }

    public record SessionGenerationResult(
            UUID batchId,
            LocalDate fromDate,
            LocalDate toDate,
            int createdCount,
            int alreadyExistingCount,
            int skippedHolidayCount,
            List<ClassSessionDto> sessions
    ) {
    }

    public record HolidayDto(
            UUID id,
            LocalDate holidayDate,
            String name,
            UUID batchId,
            String notes,
            int cancelledSessionsCount,
            Instant createdAt
    ) {
        public static HolidayDto from(Holiday h, int cancelledCount) {
            return new HolidayDto(
                    h.getId(),
                    h.getHolidayDate(),
                    h.getName(),
                    h.getBatchId(),
                    h.getNotes(),
                    cancelledCount,
                    h.getCreatedAt()
            );
        }
    }
}
