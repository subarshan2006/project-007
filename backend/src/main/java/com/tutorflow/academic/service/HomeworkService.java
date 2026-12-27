package com.tutorflow.academic.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.HomeworkAssignment;
import com.tutorflow.academic.domain.HomeworkStatus;
import com.tutorflow.academic.domain.HomeworkSubmission;
import com.tutorflow.academic.repository.HomeworkAssignmentRepository;
import com.tutorflow.academic.repository.HomeworkSubmissionRepository;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.domain.Batch;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.notification.service.NotificationService;
import com.tutorflow.notification.service.NotificationWorkerService;
import com.tutorflow.notification.service.TamilTranslationService;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentDtos;
import com.tutorflow.student.service.StudentHomeworkTabPort;
import com.tutorflow.student.service.StudentService;
import com.tutorflow.tenant.service.TenantProfileDto;
import com.tutorflow.tenant.service.TenantService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class HomeworkService implements StudentHomeworkTabPort {

    private static final String HOMEWORK_TEMPLATE_CODE = "HOMEWORK_UPDATE_V1";
    private static final String HOMEWORK_BODY_EN =
            "Hello, Homework update for {{1}} ({{2}}): {{3}} — Status: {{4}}, Due: {{5}}.{{6}} ({{7}})";

    private final HomeworkAssignmentRepository assignmentRepository;
    private final HomeworkSubmissionRepository submissionRepository;
    private final BatchService batchService;
    private final StudentService studentService;
    private final TenantService tenantService;
    private final NotificationService notificationService;
    private final NotificationWorkerService workerService;
    private final TamilTranslationService tamilTranslationService;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public HomeworkService(
            HomeworkAssignmentRepository assignmentRepository,
            HomeworkSubmissionRepository submissionRepository,
            BatchService batchService,
            StudentService studentService,
            TenantService tenantService,
            NotificationService notificationService,
            NotificationWorkerService workerService,
            TamilTranslationService tamilTranslationService,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.assignmentRepository = assignmentRepository;
        this.submissionRepository = submissionRepository;
        this.batchService = batchService;
        this.studentService = studentService;
        this.tenantService = tenantService;
        this.notificationService = notificationService;
        this.workerService = workerService;
        this.tamilTranslationService = tamilTranslationService;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    public record SubmissionDto(
            UUID id,
            UUID homeworkId,
            UUID studentId,
            String studentName,
            String admissionNumber,
            HomeworkStatus status,
            String tutorRemarks,
            Instant completedAt,
            Instant lastNotifiedAt
    ) {
    }

    public record HomeworkAssignmentDto(
            UUID id,
            UUID batchId,
            String batchName,
            UUID studentId,
            String studentName,
            String subject,
            String title,
            String description,
            LocalDate dueDate,
            boolean overdue,
            boolean notifyParents,
            int totalStudents,
            int completedCount,
            int pendingCount,
            Instant createdAt,
            List<SubmissionDto> submissions
    ) {
    }

    public record CreateHomeworkCommand(
            UUID batchId,
            UUID studentId,
            String subject,
            String title,
            String description,
            LocalDate dueDate,
            boolean notifyParents
    ) {
    }

    public record UpdateSubmissionCommand(
            UUID submissionId,
            HomeworkStatus status,
            String tutorRemarks,
            boolean notifyParent
    ) {
    }

    @Transactional
    public HomeworkAssignmentDto createHomework(CreateHomeworkCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (cmd.batchId() == null && cmd.studentId() == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Select either a Batch or an individual Student.");
        }
        if (!StringUtils.hasText(cmd.subject()) || !StringUtils.hasText(cmd.title()) || cmd.dueDate() == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Subject, title, and due date are required.");
        }

        List<UUID> targetStudents = new ArrayList<>();
        String targetBatchName = null;
        if (cmd.studentId() != null) {
            StudentDtos.StudentBrief brief = studentService.findStudentBriefsForTenant(tenantId, Set.of(cmd.studentId()))
                    .get(cmd.studentId());
            if (brief == null || brief.status() != StudentStatus.ACTIVE) {
                throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Active student not found.");
            }
            targetStudents.add(cmd.studentId());
        } else {
            Batch batch = batchService.requireAccessibleBatch(tenantId, cmd.batchId());
            targetBatchName = batch.getName();
            Set<UUID> enrolled = batchService.findActiveEnrolledStudentIdsForBatch(tenantId, cmd.batchId());
            Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, enrolled);
            for (UUID sId : enrolled) {
                StudentDtos.StudentBrief b = briefs.get(sId);
                if (b != null && b.status() == StudentStatus.ACTIVE) {
                    targetStudents.add(sId);
                }
            }
        }

        HomeworkAssignment hw = new HomeworkAssignment();
        hw.setTenantId(tenantId);
        hw.setBatchId(cmd.batchId());
        hw.setStudentId(cmd.studentId());
        hw.setCreatedByUserId(ctx.userId());
        hw.setSubject(cmd.subject().trim());
        hw.setTitle(cmd.title().trim());
        hw.setDescription(StringUtils.hasText(cmd.description()) ? cmd.description().trim() : null);
        hw.setDueDate(cmd.dueDate());
        hw.setNotifyParents(cmd.notifyParents());
        HomeworkAssignment saved = assignmentRepository.saveAndFlush(hw);

        List<HomeworkSubmission> createdSubs = new ArrayList<>(targetStudents.size());
        for (UUID sId : targetStudents) {
            HomeworkSubmission sub = new HomeworkSubmission();
            sub.setTenantId(tenantId);
            sub.setHomeworkId(saved.getId());
            sub.setStudentId(sId);
            sub.setStatus(HomeworkStatus.ASSIGNED);
            createdSubs.add(submissionRepository.save(sub));
        }

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "HOMEWORK_ASSIGNED",
                "HOMEWORK",
                saved.getId().toString(),
                null,
                Map.of("title", saved.getTitle(), "subject", saved.getSubject(), "studentsCount", createdSubs.size())
        );

        if (cmd.notifyParents() && !createdSubs.isEmpty()) {
            TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
            String centreName = centre != null ? centre.name() : "TutorFlow Centre";
            Map<UUID, StudentDtos.StudentBrief> briefs = studentService.findStudentBriefsForTenant(tenantId, new LinkedHashSet<>(targetStudents));
            for (HomeworkSubmission sub : createdSubs) {
                StudentDtos.StudentBrief sb = briefs.get(sub.getStudentId());
                if (sb != null) {
                    enqueueHomeworkWhatsApp(tenantId, centreName, saved, sub, sb.fullName());
                    sub.setLastNotifiedAt(Instant.now(clock));
                    submissionRepository.save(sub);
                }
            }
        }

        return buildAssignmentDtos(tenantId, List.of(saved), targetBatchName != null ? Map.of(cmd.batchId(), targetBatchName) : Map.of())
                .getFirst();
    }

    @Transactional(readOnly = true)
    public List<HomeworkAssignmentDto> listHomework(UUID batchId, HomeworkStatus filterStatus) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        boolean viewAll = ctx.hasPermission("ACADEMICS_MANAGE") || ctx.hasPermission("BATCH_VIEW_ALL");
        Set<UUID> allowedBatchIds = viewAll
                ? null
                : new LinkedHashSet<>(batchService.findAssignedBatchIdsForUser(tenantId, ctx.userId()));

        List<HomeworkAssignment> all = assignmentRepository.findTop100ByTenantIdOrderByDueDateDescCreatedAtDesc(tenantId)
                .stream()
                .filter(h -> batchId == null || batchId.equals(h.getBatchId()))
                .filter(h -> allowedBatchIds == null || (h.getBatchId() != null && allowedBatchIds.contains(h.getBatchId())))
                .toList();

        if (all.isEmpty()) {
            return List.of();
        }
        Set<UUID> batchIds = all.stream().map(HomeworkAssignment::getBatchId).filter(id -> id != null).collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchIds.isEmpty() ? Map.of() : batchService.findBatchNamesByIds(tenantId, batchIds);
        List<HomeworkAssignmentDto> dtos = buildAssignmentDtos(tenantId, all, batchNames);
        if (filterStatus == null) {
            return dtos;
        }
        return dtos.stream()
                .filter(d -> d.submissions().stream().anyMatch(s -> s.status() == filterStatus))
                .toList();
    }

    @Transactional
    public SubmissionDto updateSubmissionStatus(UpdateSubmissionCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        HomeworkSubmission sub = submissionRepository.findByIdAndTenantId(cmd.submissionId(), tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Homework submission not found."));
        HomeworkAssignment hw = assignmentRepository.findByIdAndTenantId(sub.getHomeworkId(), tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Homework assignment not found."));

        sub.setStatus(cmd.status());
        sub.setTutorRemarks(StringUtils.hasText(cmd.tutorRemarks()) ? cmd.tutorRemarks().trim() : null);
        if (cmd.status() == HomeworkStatus.COMPLETED) {
            sub.setCompletedAt(Instant.now(clock));
        }
        if (cmd.notifyParent()) {
            TenantProfileDto centre = tenantService.findSummary(tenantId).orElse(null);
            String centreName = centre != null ? centre.name() : "TutorFlow Centre";
            StudentDtos.StudentBrief sb = studentService.findStudentBriefsForTenant(tenantId, Set.of(sub.getStudentId()))
                    .get(sub.getStudentId());
            if (sb != null) {
                enqueueHomeworkWhatsApp(tenantId, centreName, hw, sub, sb.fullName());
                sub.setLastNotifiedAt(Instant.now(clock));
            }
        }
        HomeworkSubmission saved = submissionRepository.save(sub);
        StudentDtos.StudentBrief sb = studentService.findStudentBriefsForTenant(tenantId, Set.of(saved.getStudentId()))
                .get(saved.getStudentId());
        return new SubmissionDto(
                saved.getId(),
                saved.getHomeworkId(),
                saved.getStudentId(),
                sb != null ? sb.fullName() : "Student",
                sb != null ? sb.admissionNumber() : "",
                saved.getStatus(),
                saved.getTutorRemarks(),
                saved.getCompletedAt(),
                saved.getLastNotifiedAt()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDtos.HomeworkTabSection buildHomeworkTabForStudent(UUID tenantId, UUID studentId) {
        List<HomeworkSubmission> subs = submissionRepository.findTop100ByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        if (subs.isEmpty()) {
            return new StudentDtos.HomeworkTabSection(0, List.of());
        }
        Set<UUID> hwIds = subs.stream().map(HomeworkSubmission::getHomeworkId).collect(Collectors.toSet());
        Map<UUID, HomeworkAssignment> hwMap = assignmentRepository.findAllById(hwIds).stream()
                .collect(Collectors.toMap(HomeworkAssignment::getId, h -> h));

        List<StudentDtos.MapItem> items = subs.stream()
                .map(s -> {
                    HomeworkAssignment hw = hwMap.get(s.getHomeworkId());
                    String title = hw != null
                            ? hw.getSubject() + ": " + hw.getTitle() + (StringUtils.hasText(s.getTutorRemarks()) ? " (" + s.getTutorRemarks() + ")" : "")
                            : "Homework";
                    String due = hw != null ? "Due " + hw.getDueDate() : s.getCreatedAt().toString();
                    return new StudentDtos.MapItem(s.getId().toString(), title, s.getStatus().name(), due);
                })
                .toList();
        return new StudentDtos.HomeworkTabSection(items.size(), items);
    }

    private void enqueueHomeworkWhatsApp(
            UUID tenantId,
            String centreName,
            HomeworkAssignment hw,
            HomeworkSubmission sub,
            String studentName
    ) {
        String remarksEn = StringUtils.hasText(sub.getTutorRemarks()) ? " Remarks: " + sub.getTutorRemarks() : "";
        String remarksTa = StringUtils.hasText(sub.getTutorRemarks())
                ? " குறிப்பு: " + tamilTranslationService.translateToTamil(sub.getTutorRemarks())
                : "";
        List<String> enParams = List.of(
                studentName,
                hw.getSubject(),
                hw.getTitle(),
                sub.getStatus().name(),
                hw.getDueDate().toString(),
                remarksEn,
                centreName
        );
        List<String> taParams = List.of(
                studentName,
                tamilTranslationService.translateToTamil(hw.getSubject()),
                tamilTranslationService.translateToTamil(hw.getTitle()),
                sub.getStatus().name(),
                hw.getDueDate().toString(),
                remarksTa,
                centreName
        );
        UUID outboxId = notificationService.enqueueStudentWhatsApp(new NotificationService.EnqueueWhatsAppCommand(
                tenantId,
                sub.getStudentId(),
                "HOMEWORK",
                "HOMEWORK",
                HOMEWORK_TEMPLATE_CODE,
                "Homework Update",
                HOMEWORK_BODY_EN,
                enParams,
                taParams,
                "HOMEWORK_SUBMISSION",
                sub.getId()
        ));
        workerService.processOutboxEventAndDeliverNow(outboxId);
    }

    private List<HomeworkAssignmentDto> buildAssignmentDtos(
            UUID tenantId,
            List<HomeworkAssignment> assignments,
            Map<UUID, String> batchNames
    ) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Kolkata")));
        List<UUID> hwIds = assignments.stream().map(HomeworkAssignment::getId).toList();
        Map<UUID, List<HomeworkSubmission>> subsByHw = submissionRepository.findByTenantIdAndHomeworkIdIn(tenantId, hwIds)
                .stream()
                .collect(Collectors.groupingBy(HomeworkSubmission::getHomeworkId));

        Set<UUID> studentIds = subsByHw.values().stream()
                .flatMap(List::stream)
                .map(HomeworkSubmission::getStudentId)
                .collect(Collectors.toSet());
        for (HomeworkAssignment h : assignments) {
            if (h.getStudentId() != null) studentIds.add(h.getStudentId());
        }
        Map<UUID, StudentDtos.StudentBrief> briefs = studentIds.isEmpty()
                ? Map.of()
                : studentService.findStudentBriefsForTenant(tenantId, studentIds);

        List<HomeworkAssignmentDto> out = new ArrayList<>(assignments.size());
        for (HomeworkAssignment hw : assignments) {
            List<HomeworkSubmission> rawSubs = subsByHw.getOrDefault(hw.getId(), List.of());
            boolean isPastDue = hw.getDueDate().isBefore(today);
            List<SubmissionDto> subDtos = new ArrayList<>(rawSubs.size());
            int completed = 0;
            int pending = 0;
            for (HomeworkSubmission sub : rawSubs) {
                HomeworkStatus effectiveStatus = (isPastDue && (sub.getStatus() == HomeworkStatus.ASSIGNED || sub.getStatus() == HomeworkStatus.PENDING))
                        ? HomeworkStatus.OVERDUE
                        : sub.getStatus();
                if (effectiveStatus == HomeworkStatus.COMPLETED) completed++;
                else pending++;
                StudentDtos.StudentBrief sb = briefs.get(sub.getStudentId());
                subDtos.add(new SubmissionDto(
                        sub.getId(),
                        sub.getHomeworkId(),
                        sub.getStudentId(),
                        sb != null ? sb.fullName() : "Student",
                        sb != null ? sb.admissionNumber() : "",
                        effectiveStatus,
                        sub.getTutorRemarks(),
                        sub.getCompletedAt(),
                        sub.getLastNotifiedAt()
                ));
            }
            StudentDtos.StudentBrief targetStu = hw.getStudentId() != null ? briefs.get(hw.getStudentId()) : null;
            out.add(new HomeworkAssignmentDto(
                    hw.getId(),
                    hw.getBatchId(),
                    hw.getBatchId() != null ? batchNames.getOrDefault(hw.getBatchId(), "Batch") : null,
                    hw.getStudentId(),
                    targetStu != null ? targetStu.fullName() : null,
                    hw.getSubject(),
                    hw.getTitle(),
                    hw.getDescription(),
                    hw.getDueDate(),
                    isPastDue && pending > 0,
                    hw.isNotifyParents(),
                    subDtos.size(),
                    completed,
                    pending,
                    hw.getCreatedAt(),
                    subDtos
            ));
        }
        return out;
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }
}
