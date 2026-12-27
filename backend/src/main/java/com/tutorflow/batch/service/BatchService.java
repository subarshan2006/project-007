package com.tutorflow.batch.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.domain.AssignmentStatus;
import com.tutorflow.batch.domain.Batch;
import com.tutorflow.batch.domain.BatchStatus;
import com.tutorflow.batch.domain.BatchStudent;
import com.tutorflow.batch.domain.EnrollmentStatus;
import com.tutorflow.batch.domain.TutorBatchAssignment;
import com.tutorflow.batch.domain.TutorProfile;
import com.tutorflow.batch.repository.BatchRepository;
import com.tutorflow.batch.repository.BatchStudentRepository;
import com.tutorflow.batch.repository.TutorBatchAssignmentRepository;
import com.tutorflow.batch.repository.TutorProfileRepository;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.common.web.PageResponse;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentBatchFilterPort;
import com.tutorflow.student.service.StudentBatchTabPort;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantService;
import jakarta.persistence.criteria.Predicate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Owns batch CRUD, activation lifecycle, student enrollment (including multi-batch and capacity checks),
 * mid-month transfers with effective dates, and session eligibility lookups.
 */
@Service
public class BatchService implements StudentBatchTabPort, StudentBatchFilterPort {

    private final BatchRepository batchRepository;
    private final TutorProfileRepository tutorRepository;
    private final TutorBatchAssignmentRepository assignmentRepository;
    private final BatchStudentRepository batchStudentRepository;
    private final TutorDirectoryService tutorDirectoryService;
    private final StudentService studentService;
    private final TenantService tenantService;
    private final AuditRecorder auditRecorder;
    private final ObjectProvider<ScheduleConflictChecker> conflictCheckerProvider;
    private final ObjectProvider<TutorSessionCleanupPort> sessionCleanupPortProvider;
    private final ObjectProvider<TutorAcademicCleanupPort> academicCleanupPortProvider;
    private final Clock clock;

    public BatchService(
            BatchRepository batchRepository,
            TutorProfileRepository tutorRepository,
            TutorBatchAssignmentRepository assignmentRepository,
            BatchStudentRepository batchStudentRepository,
            TutorDirectoryService tutorDirectoryService,
            StudentService studentService,
            TenantService tenantService,
            AuditRecorder auditRecorder,
            ObjectProvider<ScheduleConflictChecker> conflictCheckerProvider,
            ObjectProvider<TutorSessionCleanupPort> sessionCleanupPortProvider,
            ObjectProvider<TutorAcademicCleanupPort> academicCleanupPortProvider,
            Clock clock
    ) {
        this.batchRepository = batchRepository;
        this.tutorRepository = tutorRepository;
        this.assignmentRepository = assignmentRepository;
        this.batchStudentRepository = batchStudentRepository;
        this.tutorDirectoryService = tutorDirectoryService;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.auditRecorder = auditRecorder;
        this.conflictCheckerProvider = conflictCheckerProvider;
        this.sessionCleanupPortProvider = sessionCleanupPortProvider;
        this.academicCleanupPortProvider = academicCleanupPortProvider;
        this.clock = clock;
    }

    @Transactional
    public BatchDtos.BatchDto createBatch(CreateBatchCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        String trimmedName = cmd.name().trim();

        if (batchRepository.existsByTenantIdAndNameIgnoreCase(tenantId, trimmedName)) {
            throw new ApiException(ErrorCode.CONFLICT, "A batch with this name already exists in your centre.");
        }
        if (cmd.capacity() != null && cmd.capacity() < 1) {
            throw validationError("capacity", "Capacity must be at least 1 when specified.");
        }

        TutorProfile assignedTutor = cmd.assignedTutorId() != null
                ? tutorDirectoryService.requireActiveTutor(tenantId, cmd.assignedTutorId())
                : null;

        Batch batch = new Batch();
        batch.setTenantId(tenantId);
        batch.setName(trimmedName);
        batch.setCode(StringUtils.hasText(cmd.code()) ? cmd.code().trim().toUpperCase(Locale.ROOT) : null);
        batch.setSubjects(normalizeSubjects(cmd.subjects()));
        batch.setGrade(cmd.grade().trim());
        batch.setCapacity(cmd.capacity());
        batch.setAssignedTutorId(assignedTutor != null ? assignedTutor.getId() : null);
        batch.setDefaultRoom(StringUtils.hasText(cmd.defaultRoom()) ? cmd.defaultRoom().trim() : null);
        batch.setStatus(BatchStatus.ACTIVE);
        batch.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);

        Batch saved = batchRepository.save(batch);

        if (assignedTutor != null) {
            createTutorAssignment(tenantId, saved.getId(), assignedTutor.getId(), todayInCentreZone());
        }

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "BATCH_CREATED",
                "BATCH",
                saved.getId().toString(),
                null,
                snapshot(saved)
        );

        return BatchDtos.BatchDto.from(
                saved,
                assignedTutor != null ? BatchDtos.AssignedTutorBrief.from(assignedTutor) : null,
                0
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<BatchDtos.BatchDto> listBatches(
            String query,
            BatchStatus status,
            String grade,
            UUID tutorId,
            int page,
            int size
    ) {
        return listBatches(query, status, grade, tutorId, null, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<BatchDtos.BatchDto> listBatches(
            String query,
            BatchStatus status,
            String grade,
            UUID tutorId,
            String scope,
            int page,
            int size
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        Pageable pageable = PageResponse.boundedPageable(page, size, Sort.by(Sort.Direction.ASC, "name"));

        boolean restrictToAssigned = !ctx.hasPermission("BATCH_VIEW_ALL")
                || "ASSIGNED".equalsIgnoreCase(scope);
        UUID effectiveTutorFilter = tutorId;
        if (restrictToAssigned) {
            UUID callerTutorId = resolveTutorIdForUser(tenantId, ctx.userId()).orElse(null);
            if (!ctx.hasPermission("BATCH_VIEW_ALL")
                    && tutorId != null
                    && (callerTutorId == null || !callerTutorId.equals(tutorId))) {
                throw new ApiException(
                        ErrorCode.FORBIDDEN,
                        "You can only view batches assigned to you."
                );
            }
            if (callerTutorId == null) {
                return PageResponse.from(Page.empty(pageable));
            }
            effectiveTutorFilter = callerTutorId;
        }
        final UUID finalTutorFilter = effectiveTutorFilter;

        Specification<Batch> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (StringUtils.hasText(grade)) {
                predicates.add(cb.equal(cb.lower(root.get("grade")), grade.trim().toLowerCase(Locale.ROOT)));
            }
            if (finalTutorFilter != null) {
                predicates.add(cb.equal(root.get("assignedTutorId"), finalTutorFilter));
            }
            if (StringUtils.hasText(query)) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("code"), "")), pattern),
                        cb.like(cb.lower(root.get("grade")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<Batch> batchPage = batchRepository.findAll(spec, pageable);
        List<Batch> batches = batchPage.getContent();
        if (batches.isEmpty()) {
            return PageResponse.from(batchPage.map(b -> BatchDtos.BatchDto.from(b, null, 0)));
        }

        Set<UUID> tutorIds = batches.stream()
                .map(Batch::getAssignedTutorId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, TutorProfile> tutorMap = tutorIds.isEmpty()
                ? Map.of()
                : tutorRepository.findByTenantIdAndIdIn(tenantId, tutorIds).stream()
                        .collect(Collectors.toMap(TutorProfile::getId, t -> t));

        List<UUID> batchIds = batches.stream().map(Batch::getId).toList();
        Map<UUID, Long> activeCounts = batchStudentRepository
                .findByTenantIdAndBatchIdInAndStatus(tenantId, batchIds, EnrollmentStatus.ACTIVE)
                .stream()
                .collect(Collectors.groupingBy(BatchStudent::getBatchId, Collectors.counting()));

        return PageResponse.from(batchPage.map(b -> {
            TutorProfile tutor = b.getAssignedTutorId() != null ? tutorMap.get(b.getAssignedTutorId()) : null;
            int count = activeCounts.getOrDefault(b.getId(), 0L).intValue();
            return BatchDtos.BatchDto.from(
                    b,
                    tutor != null ? BatchDtos.AssignedTutorBrief.from(tutor) : null,
                    count
            );
        }));
    }

    @Transactional(readOnly = true)
    public BatchDtos.BatchDto getBatch(UUID batchId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Batch batch = requireAccessibleBatch(tenantId, batchId);
        return toDto(tenantId, batch);
    }

    @Transactional
    public BatchDtos.BatchDto updateBatch(UUID batchId, UpdateBatchCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        Batch batch = requireBatch(tenantId, batchId);
        Map<String, Object> before = snapshot(batch);

        if (StringUtils.hasText(cmd.name())) {
            String nextName = cmd.name().trim();
            if (batchRepository.existsByTenantIdAndNameIgnoreCaseAndIdNot(tenantId, nextName, batchId)) {
                throw new ApiException(ErrorCode.CONFLICT, "Another batch with this name already exists.");
            }
            batch.setName(nextName);
        }
        if (cmd.code() != null) {
            batch.setCode(StringUtils.hasText(cmd.code()) ? cmd.code().trim().toUpperCase(Locale.ROOT) : null);
        }
        if (cmd.subjects() != null) {
            batch.setSubjects(normalizeSubjects(cmd.subjects()));
        }
        if (StringUtils.hasText(cmd.grade())) {
            batch.setGrade(cmd.grade().trim());
        }
        if (cmd.clearCapacity()) {
            batch.setCapacity(null);
        } else if (cmd.capacity() != null) {
            if (cmd.capacity() < 1) {
                throw validationError("capacity", "Capacity must be at least 1.");
            }
            long currentActive = batchStudentRepository
                    .countByTenantIdAndBatchIdAndStatus(tenantId, batchId, EnrollmentStatus.ACTIVE);
            if (cmd.capacity() < currentActive) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Capacity cannot be less than current active enrollments (" + currentActive + ")."
                );
            }
            batch.setCapacity(cmd.capacity());
        }
        if (cmd.defaultRoom() != null) {
            batch.setDefaultRoom(StringUtils.hasText(cmd.defaultRoom()) ? cmd.defaultRoom().trim() : null);
        }
        if (cmd.notes() != null) {
            batch.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);
        }

        if (cmd.clearAssignedTutor()) {
            applySingleBatchTutorChange(tenantId, batch, null, todayInCentreZone(), false);
        } else if (cmd.assignedTutorId() != null && !cmd.assignedTutorId().equals(batch.getAssignedTutorId())) {
            applySingleBatchTutorChange(tenantId, batch, cmd.assignedTutorId(), todayInCentreZone(), true);
        }

        Batch saved = batchRepository.save(batch);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "BATCH_UPDATED",
                "BATCH",
                saved.getId().toString(),
                before,
                snapshot(saved)
        );
        return toDto(tenantId, saved);
    }

    @Transactional
    public BatchDtos.BatchDto deactivateBatch(UUID batchId, String reason) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        Batch batch = requireBatch(tenantId, batchId);
        if (batch.getStatus() == BatchStatus.INACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Batch is already inactive.");
        }
        batch.setStatus(BatchStatus.INACTIVE);
        batch.setDeactivatedAt(clock.instant());
        if (StringUtils.hasText(reason)) {
            batch.setNotes(reason.trim());
        }
        Batch saved = batchRepository.save(batch);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "BATCH_DEACTIVATED",
                "BATCH",
                saved.getId().toString(),
                Map.of("status", BatchStatus.ACTIVE.name()),
                Map.of("status", BatchStatus.INACTIVE.name())
        );
        return toDto(tenantId, saved);
    }

    @Transactional
    public BatchDtos.BatchDto activateBatch(UUID batchId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        Batch batch = requireBatch(tenantId, batchId);
        if (batch.getStatus() == BatchStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Batch is already active.");
        }
        batch.setStatus(BatchStatus.ACTIVE);
        batch.setDeactivatedAt(null);
        Batch saved = batchRepository.save(batch);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "BATCH_ACTIVATED",
                "BATCH",
                saved.getId().toString(),
                Map.of("status", BatchStatus.INACTIVE.name()),
                Map.of("status", BatchStatus.ACTIVE.name())
        );
        return toDto(tenantId, saved);
    }

    @Transactional
    public BatchDtos.EnrollmentDto enrollStudent(
            UUID batchId,
            UUID studentId,
            LocalDate enrolledFrom,
            String notes,
            boolean allowScheduleConflict
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        Batch batch = requireBatch(tenantId, batchId);
        if (batch.getStatus() != BatchStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Cannot enroll students into an inactive batch.");
        }

        StudentDtos.StudentBrief student = studentService.requireStudentBrief(studentId);
        if (student.status() != StudentStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Only active students can be enrolled in a batch.");
        }

        if (batchStudentRepository.findByTenantIdAndBatchIdAndStudentIdAndStatus(
                tenantId, batchId, studentId, EnrollmentStatus.ACTIVE).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, "Student is already actively enrolled in this batch.");
        }

        if (batch.getCapacity() != null) {
            long currentCount = batchStudentRepository
                    .countByTenantIdAndBatchIdAndStatus(tenantId, batchId, EnrollmentStatus.ACTIVE);
            if (currentCount >= batch.getCapacity()) {
                throw new ApiException(ErrorCode.CONFLICT, "Batch capacity (" + batch.getCapacity() + ") reached.");
            }
        }

        LocalDate effectiveStart = enrolledFrom != null ? enrolledFrom : todayInCentreZone();
        ScheduleConflictChecker conflictChecker = conflictCheckerProvider != null
                ? conflictCheckerProvider.getIfAvailable() : null;
        if (!allowScheduleConflict && conflictChecker != null) {
            conflictChecker.assertNoStudentScheduleConflictOnEnrollment(
                    tenantId, studentId, batchId, effectiveStart, null
            );
        }

        BatchStudent enrollment = new BatchStudent();
        enrollment.setTenantId(tenantId);
        enrollment.setBatchId(batchId);
        enrollment.setStudentId(studentId);
        enrollment.setEnrolledFrom(effectiveStart);
        enrollment.setStatus(EnrollmentStatus.ACTIVE);
        enrollment.setNotes(StringUtils.hasText(notes) ? notes.trim() : null);

        BatchStudent saved = batchStudentRepository.save(enrollment);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "STUDENT_ENROLLED_BATCH",
                "BATCH",
                batchId.toString(),
                null,
                Map.of(
                        "studentId", studentId.toString(),
                        "studentName", student.fullName(),
                        "enrolledFrom", effectiveStart.toString()
                )
        );

        return BatchDtos.EnrollmentDto.from(saved, student.fullName(), student.admissionNumber(), student.grade());
    }

    @Transactional
    public BatchDtos.EnrollmentDto withdrawStudent(
            UUID batchId,
            UUID studentId,
            LocalDate effectiveTo,
            String notes
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        requireBatch(tenantId, batchId);

        BatchStudent enrollment = batchStudentRepository
                .findByTenantIdAndBatchIdAndStudentIdAndStatus(tenantId, batchId, studentId, EnrollmentStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Active enrollment for student in this batch was not found."
                ));

        LocalDate endDate = effectiveTo != null ? effectiveTo : todayInCentreZone();
        if (endDate.isBefore(enrollment.getEnrolledFrom())) {
            throw validationError("effectiveTo", "Withdrawal date cannot be earlier than enrolledFrom date.");
        }

        enrollment.setStatus(EnrollmentStatus.WITHDRAWN);
        enrollment.setEnrolledTo(endDate);
        if (StringUtils.hasText(notes)) {
            enrollment.setNotes(notes.trim());
        }
        BatchStudent saved = batchStudentRepository.save(enrollment);

        StudentDtos.StudentBrief student = studentService.requireStudentBrief(studentId);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "STUDENT_WITHDRAWN_BATCH",
                "BATCH",
                batchId.toString(),
                Map.of("status", EnrollmentStatus.ACTIVE.name()),
                Map.of("studentId", studentId.toString(), "enrolledTo", endDate.toString())
        );

        return BatchDtos.EnrollmentDto.from(saved, student.fullName(), student.admissionNumber(), student.grade());
    }

    @Transactional
    public BatchDtos.EnrollmentDto transferStudent(
            UUID fromBatchId,
            UUID targetBatchId,
            UUID studentId,
            LocalDate effectiveDate,
            String notes,
            boolean allowScheduleConflict
    ) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        if (fromBatchId.equals(targetBatchId)) {
            throw validationError("targetBatchId", "Target batch must be different from source batch.");
        }

        requireBatch(tenantId, fromBatchId);
        Batch targetBatch = requireBatch(tenantId, targetBatchId);
        if (targetBatch.getStatus() != BatchStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Target batch must be active for transfer.");
        }

        BatchStudent source = batchStudentRepository
                .findByTenantIdAndBatchIdAndStudentIdAndStatus(tenantId, fromBatchId, studentId, EnrollmentStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Student does not have an active enrollment in source batch."
                ));

        if (effectiveDate.isBefore(source.getEnrolledFrom())) {
            throw validationError("effectiveDate", "Transfer effective date cannot be before source joining date.");
        }

        if (batchStudentRepository.findByTenantIdAndBatchIdAndStudentIdAndStatus(
                tenantId, targetBatchId, studentId, EnrollmentStatus.ACTIVE).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, "Student is already actively enrolled in target batch.");
        }

        if (targetBatch.getCapacity() != null) {
            long targetActive = batchStudentRepository
                    .countByTenantIdAndBatchIdAndStatus(tenantId, targetBatchId, EnrollmentStatus.ACTIVE);
            if (targetActive >= targetBatch.getCapacity()) {
                throw new ApiException(ErrorCode.CONFLICT, "Target batch capacity reached.");
            }
        }

        ScheduleConflictChecker conflictChecker = conflictCheckerProvider != null
                ? conflictCheckerProvider.getIfAvailable() : null;
        if (!allowScheduleConflict && conflictChecker != null) {
            conflictChecker.assertNoStudentScheduleConflictOnEnrollment(
                    tenantId, studentId, targetBatchId, effectiveDate, fromBatchId
            );
        }

        source.setStatus(EnrollmentStatus.TRANSFERRED);
        source.setEnrolledTo(effectiveDate.minusDays(1));
        source.setTransferTargetBatchId(targetBatchId);
        if (StringUtils.hasText(notes)) {
            source.setNotes(notes.trim());
        }
        batchStudentRepository.save(source);

        BatchStudent targetEnrollment = new BatchStudent();
        targetEnrollment.setTenantId(tenantId);
        targetEnrollment.setBatchId(targetBatchId);
        targetEnrollment.setStudentId(studentId);
        targetEnrollment.setEnrolledFrom(effectiveDate);
        targetEnrollment.setStatus(EnrollmentStatus.ACTIVE);
        targetEnrollment.setNotes(StringUtils.hasText(notes) ? notes.trim() : null);
        BatchStudent savedTarget = batchStudentRepository.save(targetEnrollment);

        StudentDtos.StudentBrief student = studentService.requireStudentBrief(studentId);
        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "STUDENT_TRANSFERRED_BATCH",
                "STUDENT",
                studentId.toString(),
                Map.of("fromBatchId", fromBatchId.toString()),
                Map.of(
                        "targetBatchId", targetBatchId.toString(),
                        "effectiveDate", effectiveDate.toString()
                )
        );

        return BatchDtos.EnrollmentDto.from(
                savedTarget, student.fullName(), student.admissionNumber(), student.grade()
        );
    }

    @Transactional(readOnly = true)
    public List<BatchDtos.EnrollmentDto> listBatchEnrollments(UUID batchId, EnrollmentStatus statusFilter) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        requireAccessibleBatch(tenantId, batchId);
        List<BatchStudent> rows = statusFilter != null
                ? batchStudentRepository.findByTenantIdAndBatchIdAndStatus(tenantId, batchId, statusFilter)
                : batchStudentRepository.findByTenantIdAndBatchIdOrderByEnrolledFromDescCreatedAtDesc(tenantId, batchId);

        if (rows.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = rows.stream().map(BatchStudent::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefs(studentIds);

        return rows.stream()
                .map(bs -> {
                    StudentDtos.StudentBrief brief = briefs.get(bs.getStudentId());
                    return BatchDtos.EnrollmentDto.from(
                            bs,
                            brief != null ? brief.fullName() : "Unknown Student",
                            brief != null ? brief.admissionNumber() : "",
                            brief != null ? brief.grade() : ""
                    );
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BatchDtos.EligibleStudentDto> findEligibleStudentsForBatchOnDate(
            UUID tenantId,
            UUID batchId,
            LocalDate sessionDate
    ) {
        requireBatch(tenantId, batchId);
        List<BatchStudent> allEnrollments = batchStudentRepository
                .findByTenantIdAndBatchIdOrderByEnrolledFromDescCreatedAtDesc(tenantId, batchId);
        List<BatchStudent> eligibleRows = allEnrollments.stream()
                .filter(bs -> bs.isEligibleOn(sessionDate))
                .toList();
        if (eligibleRows.isEmpty()) {
            return List.of();
        }
        Set<UUID> studentIds = eligibleRows.stream().map(BatchStudent::getStudentId).collect(Collectors.toSet());
        Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefs(studentIds);

        return eligibleRows.stream()
                .map(bs -> {
                    StudentDtos.StudentBrief brief = briefs.get(bs.getStudentId());
                    if (brief == null) {
                        return null;
                    }
                    return new BatchDtos.EligibleStudentDto(
                            brief.id(),
                            brief.fullName(),
                            brief.admissionNumber(),
                            brief.grade(),
                            bs.getEnrolledFrom(),
                            bs.getEnrolledTo(),
                            bs.getStatus()
                    );
                })
                .filter(Objects::nonNull)
                .toList();
    }

    @Transactional(readOnly = true)
    public Batch requireBatch(UUID tenantId, UUID batchId) {
        return batchRepository.findByIdAndTenantId(batchId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Batch not found."));
    }

    @Transactional(readOnly = true)
    public Batch requireAccessibleBatch(UUID tenantId, UUID batchId) {
        Batch batch = requireBatch(tenantId, batchId);
        assertCanAccessBatch(tenantId, batch);
        return batch;
    }

    @Transactional(readOnly = true)
    public Optional<UUID> resolveTutorIdForUser(UUID tenantId, UUID userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return tutorRepository.findByTenantIdAndUserId(tenantId, userId)
                .filter(t -> t.getStatus() == com.tutorflow.batch.domain.TutorStatus.ACTIVE)
                .map(TutorProfile::getId);
    }

    public void assertCanAccessBatch(UUID tenantId, Batch batch) {
        TenantContext ctx = TenantContextHolder.get().orElse(null);
        if (ctx != null && !ctx.hasPermission("BATCH_VIEW_ALL")) {
            UUID callerTutorId = resolveTutorIdForUser(tenantId, ctx.userId()).orElse(null);
            if (callerTutorId == null || !callerTutorId.equals(batch.getAssignedTutorId())) {
                throw new ApiException(
                        ErrorCode.FORBIDDEN,
                        "You can only access batches assigned to you."
                );
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> findAssignedStudentIdsForUser(UUID tenantId, UUID userId) {
        List<UUID> batchIds = findAssignedBatchIdsForUser(tenantId, userId);
        if (batchIds.isEmpty()) {
            return Set.of();
        }
        return batchStudentRepository
                .findByTenantIdAndBatchIdInAndStatus(tenantId, batchIds, EnrollmentStatus.ACTIVE)
                .stream()
                .map(BatchStudent::getStudentId)
                .collect(Collectors.toSet());
    }

    @Transactional(readOnly = true)
    public List<UUID> findAssignedBatchIdsForUser(UUID tenantId, UUID userId) {
        Optional<UUID> tutorId = resolveTutorIdForUser(tenantId, userId);
        if (tutorId.isEmpty()) {
            return List.of();
        }
        return findBatchIdsForTutor(tenantId, tutorId.get());
    }

    @Transactional(readOnly = true)
    public Set<UUID> findActiveEnrolledStudentIdsForBatch(UUID tenantId, UUID batchId) {
        return batchStudentRepository
                .findByTenantIdAndBatchIdAndStatus(tenantId, batchId, EnrollmentStatus.ACTIVE)
                .stream()
                .map(BatchStudent::getStudentId)
                .collect(Collectors.toSet());
    }

    @Transactional
    public void syncTutorBatches(UUID tenantId, UUID tutorId, Collection<UUID> desiredBatchIds) {
        TutorProfile tutor = tutorDirectoryService.requireActiveTutor(tenantId, tutorId);
        Set<UUID> desired = desiredBatchIds == null ? Set.of() : new LinkedHashSet<>(desiredBatchIds);
        LocalDate today = todayInCentreZone();
        TenantContext ctx = requireContext();
        TutorSessionCleanupPort cleanup = sessionCleanupPortProvider != null
                ? sessionCleanupPortProvider.getIfAvailable()
                : null;

        List<Batch> currentlyAssigned = batchRepository.findByTenantIdAndAssignedTutorId(tenantId, tutor.getId());
        for (Batch existing : currentlyAssigned) {
            if (!desired.contains(existing.getId())) {
                Map<String, Object> before = snapshot(existing);
                endActiveTutorAssignments(tenantId, existing.getId());
                existing.setAssignedTutorId(null);
                Batch saved = batchRepository.save(existing);
                if (cleanup != null) {
                    cleanup.assignBatchFutureUnmarkedSessions(tenantId, saved.getId(), null, today);
                }
                auditRecorder.record(
                        tenantId,
                        ctx.userId(),
                        "BATCH_TUTOR_UNASSIGNED",
                        "BATCH",
                        saved.getId().toString(),
                        before,
                        snapshot(saved)
                );
            }
        }

        assignBatchesToTutor(tenantId, tutor.getId(), desired);
    }

    @Transactional
    public void assignBatchesToTutor(UUID tenantId, UUID tutorId, Collection<UUID> batchIds) {
        if (batchIds == null || batchIds.isEmpty()) {
            return;
        }
        TutorProfile tutor = tutorDirectoryService.requireActiveTutor(tenantId, tutorId);
        LocalDate today = todayInCentreZone();
        TenantContext ctx = requireContext();
        for (UUID batchId : batchIds) {
            Batch batch = requireBatch(tenantId, batchId);
            if (Objects.equals(batch.getAssignedTutorId(), tutor.getId())) {
                continue;
            }
            Map<String, Object> before = snapshot(batch);
            applySingleBatchTutorChange(tenantId, batch, tutor.getId(), today, true);
            Batch saved = batchRepository.save(batch);
            auditRecorder.record(
                    tenantId,
                    ctx.userId(),
                    "BATCH_TUTOR_ASSIGNED",
                    "BATCH",
                    saved.getId().toString(),
                    before,
                    snapshot(saved)
            );
        }
    }

    @Transactional(readOnly = true)
    public Map<UUID, List<BatchDtos.AssignedBatchBrief>> mapAssignedBatchesByTutor(UUID tenantId) {
        List<Batch> all = batchRepository.findByTenantIdOrderByNameAsc(tenantId);
        List<Batch> assigned = all.stream().filter(b -> b.getAssignedTutorId() != null).toList();
        if (assigned.isEmpty()) {
            return Map.of();
        }
        List<UUID> batchIds = assigned.stream().map(Batch::getId).toList();
        Map<UUID, Long> activeCounts = batchStudentRepository
                .findByTenantIdAndBatchIdInAndStatus(tenantId, batchIds, EnrollmentStatus.ACTIVE)
                .stream()
                .collect(Collectors.groupingBy(BatchStudent::getBatchId, Collectors.counting()));

        Map<UUID, List<BatchDtos.AssignedBatchBrief>> byTutor = new LinkedHashMap<>();
        for (Batch batch : assigned) {
            byTutor.computeIfAbsent(batch.getAssignedTutorId(), k -> new ArrayList<>())
                    .add(new BatchDtos.AssignedBatchBrief(
                            batch.getId(),
                            batch.getName(),
                            batch.getGrade(),
                            batch.getStatus(),
                            activeCounts.getOrDefault(batch.getId(), 0L).intValue()
                    ));
        }
        return byTutor;
    }

    @Transactional(readOnly = true)
    public long countPendingSessionsForTutor(UUID tenantId, UUID tutorId) {
        TutorSessionCleanupPort cleanup = sessionCleanupPortProvider != null
                ? sessionCleanupPortProvider.getIfAvailable()
                : null;
        if (cleanup == null || tutorId == null) {
            return 0L;
        }
        return cleanup.countFutureScheduledSessionsForTutor(tenantId, tutorId, todayInCentreZone());
    }

    private void applySingleBatchTutorChange(
            UUID tenantId,
            Batch batch,
            UUID nextTutorId,
            LocalDate effectiveDate,
            boolean checkScheduleConflict
    ) {
        if (nextTutorId != null) {
            tutorDirectoryService.requireActiveTutor(tenantId, nextTutorId);
            if (checkScheduleConflict) {
                ScheduleConflictChecker conflictChecker = conflictCheckerProvider != null
                        ? conflictCheckerProvider.getIfAvailable() : null;
                if (conflictChecker != null) {
                    conflictChecker.assertNoTutorConflictOnBatchAssignment(tenantId, nextTutorId, batch.getId());
                }
            }
        }
        endActiveTutorAssignments(tenantId, batch.getId());
        batch.setAssignedTutorId(nextTutorId);
        if (nextTutorId != null) {
            createTutorAssignment(tenantId, batch.getId(), nextTutorId, effectiveDate);
        }
        TutorSessionCleanupPort cleanup = sessionCleanupPortProvider != null
                ? sessionCleanupPortProvider.getIfAvailable()
                : null;
        if (cleanup != null) {
            cleanup.assignBatchFutureUnmarkedSessions(tenantId, batch.getId(), nextTutorId, effectiveDate);
        }
    }

    @Transactional
    public TutorDisableOutcome deactivateAndReassignTutor(UUID tenantId, UUID userId, UUID replacementTutorId) {
        Optional<TutorProfile> maybeTutor = tutorRepository.findByTenantIdAndUserId(tenantId, userId);
        if (maybeTutor.isEmpty()) {
            return new TutorDisableOutcome(null, 0, 0);
        }
        TutorProfile tutor = maybeTutor.get();
        if (replacementTutorId != null) {
            if (replacementTutorId.equals(tutor.getId())) {
                throw new ApiException(ErrorCode.CONFLICT, "Replacement tutor must differ from the tutor being disabled.");
            }
            tutorDirectoryService.requireActiveTutor(tenantId, replacementTutorId);
        }

        tutor.setStatus(com.tutorflow.batch.domain.TutorStatus.INACTIVE);
        tutorRepository.save(tutor);

        LocalDate today = todayInCentreZone();
        TenantContext ctx = requireContext();
        List<Batch> assignedBatches = batchRepository.findByTenantIdAndAssignedTutorId(tenantId, tutor.getId());
        for (Batch batch : assignedBatches) {
            Map<String, Object> before = snapshot(batch);
            endActiveTutorAssignments(tenantId, batch.getId());
            batch.setAssignedTutorId(replacementTutorId);
            if (replacementTutorId != null) {
                createTutorAssignment(tenantId, batch.getId(), replacementTutorId, today);
            }
            batchRepository.save(batch);
            auditRecorder.record(
                    tenantId,
                    ctx.userId(),
                    replacementTutorId != null ? "BATCH_TUTOR_REASSIGNED" : "BATCH_TUTOR_UNASSIGNED",
                    "BATCH",
                    batch.getId().toString(),
                    before,
                    snapshot(batch)
            );
        }

        TutorSessionCleanupPort cleanup = sessionCleanupPortProvider != null
                ? sessionCleanupPortProvider.getIfAvailable()
                : null;
        int sessionsHandled = cleanup != null
                ? cleanup.reassignOrClearFutureUnmarkedSessions(tenantId, tutor.getId(), replacementTutorId, today)
                : 0;
        TutorAcademicCleanupPort academicCleanup = academicCleanupPortProvider != null
                ? academicCleanupPortProvider.getIfAvailable()
                : null;
        if (academicCleanup != null) {
            academicCleanup.reassignTestsForDepartedTutor(tenantId, tutor.getId(), replacementTutorId);
        }

        return new TutorDisableOutcome(tutor.getId(), assignedBatches.size(), sessionsHandled);
    }

    public record TutorDisableOutcome(
            UUID deactivatedTutorProfileId,
            int updatedBatches,
            int updatedFutureSessions
    ) {
    }

    @Transactional(readOnly = true)
    public List<UUID> findBatchIdsForTutor(UUID tenantId, UUID tutorId) {
        return batchRepository.findByTenantIdAndAssignedTutorId(tenantId, tutorId).stream()
                .map(Batch::getId)
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<UUID, String> findBatchNamesByIds(UUID tenantId, Collection<UUID> batchIds) {
        if (batchIds == null || batchIds.isEmpty()) {
            return Map.of();
        }
        return batchRepository.findByTenantIdAndIdIn(tenantId, batchIds).stream()
                .collect(Collectors.toMap(Batch::getId, Batch::getName));
    }

    @Transactional(readOnly = true)
    public List<UUID> findActiveBatchIdsForStudent(UUID tenantId, UUID studentId) {
        return batchStudentRepository
                .findByTenantIdAndStudentIdAndStatus(tenantId, studentId, EnrollmentStatus.ACTIVE)
                .stream()
                .map(BatchStudent::getBatchId)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BatchStudent> findActiveEnrollmentsForStudent(UUID tenantId, UUID studentId) {
        return batchStudentRepository.findByTenantIdAndStudentIdAndStatus(
                tenantId, studentId, EnrollmentStatus.ACTIVE);
    }

    @Transactional(readOnly = true)
    public List<BillingEnrollmentBrief> findEnrollmentsOverlappingPeriod(
            UUID tenantId,
            LocalDate periodStart,
            LocalDate periodEnd
    ) {
        List<BatchStudent> all = batchStudentRepository.findByTenantId(tenantId);
        if (all.isEmpty()) {
            return List.of();
        }
        List<BatchStudent> overlapping = all.stream()
                .filter(bs -> bs.getEnrolledFrom() != null && !bs.getEnrolledFrom().isAfter(periodEnd)
                        && (bs.getEnrolledTo() == null || !bs.getEnrolledTo().isBefore(periodStart)))
                .toList();
        if (overlapping.isEmpty()) {
            return List.of();
        }
        Set<UUID> batchIds = overlapping.stream().map(BatchStudent::getBatchId).collect(Collectors.toSet());
        Map<UUID, String> batchNames = findBatchNamesByIds(tenantId, batchIds);
        return overlapping.stream()
                .map(bs -> new BillingEnrollmentBrief(
                        bs.getId(),
                        bs.getBatchId(),
                        batchNames.getOrDefault(bs.getBatchId(), "Batch"),
                        bs.getStudentId(),
                        bs.getEnrolledFrom(),
                        bs.getEnrolledTo(),
                        bs.getStatus()
                ))
                .toList();
    }

    public record BillingEnrollmentBrief(
            UUID enrollmentId,
            UUID batchId,
            String batchName,
            UUID studentId,
            LocalDate enrolledFrom,
            LocalDate enrolledTo,
            EnrollmentStatus status
    ) {
    }

    @Override
    @Transactional(readOnly = true)
    public List<StudentDtos.MapItem> findBatchSummariesForStudent(UUID tenantId, UUID studentId) {
        List<BatchStudent> enrollments = batchStudentRepository
                .findByTenantIdAndStudentIdOrderByEnrolledFromDescCreatedAtDesc(tenantId, studentId);
        if (enrollments.isEmpty()) {
            return List.of();
        }
        Set<UUID> batchIds = enrollments.stream().map(BatchStudent::getBatchId).collect(Collectors.toSet());
        Map<UUID, Batch> batchMap = batchRepository.findByTenantIdAndIdIn(tenantId, batchIds).stream()
                .collect(Collectors.toMap(Batch::getId, b -> b));

        return enrollments.stream()
                .map(e -> {
                    Batch b = batchMap.get(e.getBatchId());
                    String title = b != null ? b.getName() + " (" + b.getGrade() + ")" : "Batch " + e.getBatchId();
                    String range = e.getEnrolledTo() != null
                            ? e.getEnrolledFrom() + " → " + e.getEnrolledTo()
                            : "From " + e.getEnrolledFrom();
                    return new StudentDtos.MapItem(
                            e.getBatchId().toString(),
                            title,
                            e.getStatus().name(),
                            range
                    );
                })
                .toList();
    }

    private BatchDtos.BatchDto toDto(UUID tenantId, Batch batch) {
        TutorProfile tutor = batch.getAssignedTutorId() != null
                ? tutorRepository.findByIdAndTenantId(batch.getAssignedTutorId(), tenantId).orElse(null)
                : null;
        int activeCount = (int) batchStudentRepository
                .countByTenantIdAndBatchIdAndStatus(tenantId, batch.getId(), EnrollmentStatus.ACTIVE);
        return BatchDtos.BatchDto.from(
                batch,
                tutor != null ? BatchDtos.AssignedTutorBrief.from(tutor) : null,
                activeCount
        );
    }

    private void createTutorAssignment(UUID tenantId, UUID batchId, UUID tutorId, LocalDate effectiveFrom) {
        TutorBatchAssignment assignment = new TutorBatchAssignment();
        assignment.setTenantId(tenantId);
        assignment.setBatchId(batchId);
        assignment.setTutorId(tutorId);
        assignment.setEffectiveFrom(effectiveFrom);
        assignment.setPrimary(true);
        assignment.setStatus(AssignmentStatus.ACTIVE);
        assignmentRepository.save(assignment);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> findStudentIdsInBatch(UUID tenantId, UUID batchId) {
        if (tenantId == null || batchId == null) {
            return Set.of();
        }
        return batchStudentRepository.findByTenantIdAndBatchIdAndStatus(tenantId, batchId, EnrollmentStatus.ACTIVE)
                .stream()
                .map(BatchStudent::getStudentId)
                .collect(Collectors.toSet());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> findStudentIdsForTutor(UUID tenantId, UUID tutorId) {
        if (tenantId == null || tutorId == null) {
            return Set.of();
        }
        List<UUID> tutorBatchIds = batchRepository.findByTenantIdOrderByNameAsc(tenantId).stream()
                .filter(b -> tutorId.equals(b.getAssignedTutorId()))
                .map(Batch::getId)
                .toList();
        if (tutorBatchIds.isEmpty()) {
            return Set.of();
        }
        return batchStudentRepository.findByTenantIdAndBatchIdInAndStatus(tenantId, tutorBatchIds, EnrollmentStatus.ACTIVE)
                .stream()
                .map(BatchStudent::getStudentId)
                .collect(Collectors.toSet());
    }

    private void endActiveTutorAssignments(UUID tenantId, UUID batchId) {
        LocalDate today = todayInCentreZone();
        List<TutorBatchAssignment> active = assignmentRepository
                .findByTenantIdAndBatchIdAndStatus(tenantId, batchId, AssignmentStatus.ACTIVE);
        for (TutorBatchAssignment item : active) {
            item.setStatus(AssignmentStatus.ENDED);
            item.setEffectiveTo(today);
        }
        assignmentRepository.saveAll(active);
    }

    private LocalDate todayInCentreZone() {
        ZoneId zone = ZoneId.of(tenantService.getCurrentCentre().timezone());
        return LocalDate.now(clock.withZone(zone));
    }

    private static List<String> normalizeSubjects(Collection<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Map<String, String> unique = new LinkedHashMap<>();
        for (String s : raw) {
            if (StringUtils.hasText(s)) {
                String trimmed = s.trim();
                unique.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
            }
        }
        return List.copyOf(unique.values());
    }

    private static Map<String, Object> snapshot(Batch b) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", b.getName());
        map.put("code", b.getCode());
        map.put("grade", b.getGrade());
        map.put("subjects", b.getSubjects());
        map.put("capacity", b.getCapacity());
        map.put("assignedTutorId", b.getAssignedTutorId() != null ? b.getAssignedTutorId().toString() : null);
        map.put("defaultRoom", b.getDefaultRoom());
        map.put("status", b.getStatus().name());
        return map;
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    private static ApiException validationError(String field, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_ERROR,
                "One or more request fields failed validation.",
                null,
                List.of(new GlobalExceptionHandler.FieldViolation(field, message))
        );
    }

    public record CreateBatchCommand(
            String name,
            String code,
            List<String> subjects,
            String grade,
            Integer capacity,
            UUID assignedTutorId,
            String defaultRoom,
            String notes
    ) {
    }

    public record UpdateBatchCommand(
            String name,
            String code,
            List<String> subjects,
            String grade,
            Integer capacity,
            boolean clearCapacity,
            UUID assignedTutorId,
            boolean clearAssignedTutor,
            String defaultRoom,
            String notes
    ) {
    }
}
