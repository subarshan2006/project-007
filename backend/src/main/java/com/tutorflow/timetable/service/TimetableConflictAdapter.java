package com.tutorflow.timetable.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.tutorflow.batch.domain.BatchStudent;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.batch.service.ScheduleConflictChecker;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.timetable.domain.ClassSchedule;
import com.tutorflow.timetable.domain.ClassSession;
import com.tutorflow.timetable.domain.SessionStatus;
import com.tutorflow.timetable.repository.ClassScheduleRepository;
import com.tutorflow.timetable.repository.ClassSessionRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implements {@link ScheduleConflictChecker} for the Batch module so tutor reassignments
 * and student enrollments validate recurring timetable and session overlaps cleanly.
 */
@Component
public class TimetableConflictAdapter implements ScheduleConflictChecker {

    private final BatchService batchService;
    private final ClassScheduleRepository scheduleRepository;
    private final ClassSessionRepository sessionRepository;
    private final Clock clock;

    public TimetableConflictAdapter(
            BatchService batchService,
            ClassScheduleRepository scheduleRepository,
            ClassSessionRepository sessionRepository,
            Clock clock
    ) {
        this.batchService = batchService;
        this.scheduleRepository = scheduleRepository;
        this.sessionRepository = sessionRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public void assertNoTutorConflictOnBatchAssignment(UUID tenantId, UUID tutorId, UUID batchId) {
        List<UUID> otherTutorBatchIds = batchService.findBatchIdsForTutor(tenantId, tutorId).stream()
                .filter(id -> !id.equals(batchId))
                .toList();
        if (otherTutorBatchIds.isEmpty()) {
            return;
        }

        List<ClassSchedule> targetSchedules = scheduleRepository
                .findByTenantIdAndBatchIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(tenantId, batchId);
        List<ClassSchedule> otherSchedules = scheduleRepository
                .findByTenantIdAndBatchIdInAndActiveTrue(tenantId, otherTutorBatchIds);

        for (ClassSchedule target : targetSchedules) {
            for (ClassSchedule existing : otherSchedules) {
                if (TimeWindowHelper.schedulesOverlap(target, existing, null)) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Tutor already has an overlapping recurring schedule on "
                                    + existing.getDayOfWeek() + " (" + existing.getStartTime()
                                    + " - " + existing.getEndTime() + ")."
                    );
                }
            }
        }

        Instant now = clock.instant();
        List<ClassSession> upcomingBatchSessions = sessionRepository
                .findByTenantIdAndBatchIdAndStatusAndStartsAtAfter(tenantId, batchId, SessionStatus.SCHEDULED, now);
        for (ClassSession candidate : upcomingBatchSessions) {
            List<ClassSession> overlapping = sessionRepository
                    .findByTenantIdAndTutorIdAndStatusAndEndsAtAfterAndStartsAtBefore(
                            tenantId, tutorId, SessionStatus.SCHEDULED, candidate.getStartsAt(), candidate.getEndsAt()
                    )
                    .stream()
                    .filter(s -> !s.getBatchId().equals(batchId))
                    .toList();
            if (!overlapping.isEmpty()) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Tutor already has a conflicting scheduled class session on " + candidate.getSessionDate() + "."
                );
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void assertNoStudentScheduleConflictOnEnrollment(
            UUID tenantId,
            UUID studentId,
            UUID targetBatchId,
            LocalDate enrolledFrom,
            UUID excludedClosingBatchId
    ) {
        List<BatchStudent> otherEnrollments = batchService.findActiveEnrollmentsForStudent(tenantId, studentId).stream()
                .filter(e -> !e.getBatchId().equals(targetBatchId))
                .filter(e -> excludedClosingBatchId == null || !e.getBatchId().equals(excludedClosingBatchId))
                .toList();

        if (otherEnrollments.isEmpty()) {
            return;
        }

        List<ClassSchedule> targetSchedules = scheduleRepository
                .findByTenantIdAndBatchIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(tenantId, targetBatchId);
        if (targetSchedules.isEmpty()) {
            return;
        }

        List<UUID> otherBatchIds = otherEnrollments.stream().map(BatchStudent::getBatchId).toList();
        List<ClassSchedule> otherSchedules = scheduleRepository
                .findByTenantIdAndBatchIdInAndActiveTrue(tenantId, otherBatchIds);

        for (ClassSchedule target : targetSchedules) {
            for (ClassSchedule existing : otherSchedules) {
                LocalDate effectiveOverlapStart = enrolledFrom;
                for (BatchStudent bs : otherEnrollments) {
                    if (bs.getBatchId().equals(existing.getBatchId())
                            && effectiveOverlapStart != null
                            && bs.getEnrolledFrom().isAfter(effectiveOverlapStart)) {
                        effectiveOverlapStart = bs.getEnrolledFrom();
                    }
                }
                if (TimeWindowHelper.schedulesOverlap(target, existing, effectiveOverlapStart)) {
                    throw new ApiException(
                            ErrorCode.CONFLICT,
                            "Student has an overlapping active batch schedule on "
                                    + existing.getDayOfWeek() + " (" + existing.getStartTime()
                                    + " - " + existing.getEndTime() + ")."
                    );
                }
            }
        }
    }
}
