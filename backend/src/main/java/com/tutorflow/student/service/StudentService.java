package com.tutorflow.student.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.audit.service.IdempotencyService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.common.web.PageResponse;
import com.tutorflow.student.domain.Guardian;
import com.tutorflow.student.domain.GuardianRelationship;
import com.tutorflow.student.domain.Student;
import com.tutorflow.student.domain.StudentGuardian;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.repository.GuardianRepository;
import com.tutorflow.student.repository.StudentGuardianRepository;
import com.tutorflow.student.repository.StudentRepository;
import com.tutorflow.tenant.service.TenantProfileDto;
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
 * Domain service owning student CRUD, tenant-scoped admission uniqueness, search/filter,
 * lifecycle transitions (deactivate, archive, rejoin), and consolidated student profile views.
 */
@Service
public class StudentService {

    private static final String OP_CREATE_STUDENT = "CREATE_STUDENT";

    private final StudentRepository studentRepository;
    private final GuardianRepository guardianRepository;
    private final StudentGuardianRepository studentGuardianRepository;
    private final GuardianService guardianService;
    private final TenantService tenantService;
    private final AuditRecorder auditRecorder;
    private final IdempotencyService idempotencyService;
    private final ObjectProvider<StudentBatchTabPort> batchTabPortProvider;
    private final ObjectProvider<StudentBatchFilterPort> batchFilterPortProvider;
    private final ObjectProvider<StudentFeeFilterPort> feeFilterPortProvider;
    private final ObjectProvider<StudentAttendanceTabPort> attendanceTabPortProvider;
    private final ObjectProvider<StudentDailyStudyTabPort> dailyStudyTabPortProvider;
    private final ObjectProvider<StudentHomeworkTabPort> homeworkTabPortProvider;
    private final ObjectProvider<StudentCommunicationTabPort> communicationTabPortProvider;
    private final ObjectProvider<StudentFeeTabPort> feeTabPortProvider;
    private final ObjectProvider<StudentFeeRegistrationPort> feeRegistrationPortProvider;
    private final ObjectProvider<StudentAcademicTabPort> academicTabPortProvider;
    private final Clock clock;

    public StudentService(
            StudentRepository studentRepository,
            GuardianRepository guardianRepository,
            StudentGuardianRepository studentGuardianRepository,
            GuardianService guardianService,
            TenantService tenantService,
            AuditRecorder auditRecorder,
            IdempotencyService idempotencyService,
            ObjectProvider<StudentBatchTabPort> batchTabPortProvider,
            ObjectProvider<StudentBatchFilterPort> batchFilterPortProvider,
            ObjectProvider<StudentFeeFilterPort> feeFilterPortProvider,
            ObjectProvider<StudentAttendanceTabPort> attendanceTabPortProvider,
            ObjectProvider<StudentDailyStudyTabPort> dailyStudyTabPortProvider,
            ObjectProvider<StudentHomeworkTabPort> homeworkTabPortProvider,
            ObjectProvider<StudentCommunicationTabPort> communicationTabPortProvider,
            ObjectProvider<StudentFeeTabPort> feeTabPortProvider,
            ObjectProvider<StudentFeeRegistrationPort> feeRegistrationPortProvider,
            ObjectProvider<StudentAcademicTabPort> academicTabPortProvider,
            Clock clock
    ) {
        this.studentRepository = studentRepository;
        this.guardianRepository = guardianRepository;
        this.studentGuardianRepository = studentGuardianRepository;
        this.guardianService = guardianService;
        this.tenantService = tenantService;
        this.auditRecorder = auditRecorder;
        this.idempotencyService = idempotencyService;
        this.batchTabPortProvider = batchTabPortProvider;
        this.batchFilterPortProvider = batchFilterPortProvider;
        this.feeFilterPortProvider = feeFilterPortProvider;
        this.attendanceTabPortProvider = attendanceTabPortProvider;
        this.dailyStudyTabPortProvider = dailyStudyTabPortProvider;
        this.homeworkTabPortProvider = homeworkTabPortProvider;
        this.communicationTabPortProvider = communicationTabPortProvider;
        this.feeTabPortProvider = feeTabPortProvider;
        this.feeRegistrationPortProvider = feeRegistrationPortProvider;
        this.academicTabPortProvider = academicTabPortProvider;
        this.clock = clock;
    }

    @Transactional
    public StudentDtos.StudentDto createStudent(CreateStudentCommand cmd, String idempotencyKey) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();

        Optional<StudentDtos.StudentDto> replay = idempotencyService.findReplayResponse(
                tenantId,
                OP_CREATE_STUDENT,
                idempotencyKey,
                cmd,
                StudentDtos.StudentDto.class
        );
        if (replay.isPresent()) {
            return replay.get();
        }

        String admissionNumber = StringUtils.hasText(cmd.admissionNumber())
                ? cmd.admissionNumber().trim()
                : generateNextStudentId(tenantId);
        if (studentRepository.existsByTenantIdAndAdmissionNumberIgnoreCase(tenantId, admissionNumber)) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Admission number '" + admissionNumber + "' is already registered in this centre."
            );
        }

        validateDates(cmd.joiningDate(), cmd.dateOfBirth());
        validateFeeConfig(cmd.monthlyFeeAmount(), cmd.feeDueDay());

        Student student = new Student();
        student.setTenantId(tenantId);
        student.setFullName(cmd.fullName().trim());
        student.setAdmissionNumber(admissionNumber);
        student.setSchoolName(StringUtils.hasText(cmd.schoolName()) ? cmd.schoolName().trim() : null);
        student.setEducationBoard(StringUtils.hasText(cmd.educationBoard()) ? cmd.educationBoard().trim() : null);
        student.setGrade(cmd.grade().trim());
        student.setSubjects(normalizeSubjects(cmd.subjects()));
        student.setAssignedTutorId(cmd.assignedTutorId());
        student.setJoiningDate(cmd.joiningDate());
        student.setDateOfBirth(cmd.dateOfBirth());
        student.setAlternativeContactNumber(StringUtils.hasText(cmd.alternativeContactNumber())
                ? cmd.alternativeContactNumber().trim() : null);
        student.setPreferredLanguage(normalizeLanguage(cmd.preferredLanguage()));
        if (cmd.notificationPreferences() != null) {
            student.setNotificationPreferences(cmd.notificationPreferences());
        }
        student.setStatus(StudentStatus.ACTIVE);
        student.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);
        student.setMonthlyFeeAmount(cmd.monthlyFeeAmount() != null
                ? cmd.monthlyFeeAmount().setScale(2, RoundingMode.HALF_UP)
                : null);
        student.setFeeDueDay(cmd.feeDueDay() != null
                ? cmd.feeDueDay()
                : (cmd.monthlyFeeAmount() != null ? Math.min(cmd.joiningDate().getDayOfMonth(), 28) : null));
        student.setAutoGenerateFee(cmd.autoGenerateFee() == null || cmd.autoGenerateFee());

        Student savedStudent = studentRepository.save(student);

        if (cmd.guardians() != null) {
            for (InitialGuardianAttachment attachment : cmd.guardians()) {
                Guardian guardian;
                if (attachment.existingGuardianId() != null) {
                    guardian = guardianRepository.findByIdAndTenantId(attachment.existingGuardianId(), tenantId)
                            .orElseThrow(() -> new ApiException(
                                    ErrorCode.RESOURCE_NOT_FOUND,
                                    "Referenced guardian not found in this centre."
                            ));
                } else if (attachment.newGuardian() != null) {
                    guardian = guardianService.persistNewGuardian(
                            tenantId, context.userId(), attachment.newGuardian());
                } else {
                    throw new ApiException(
                            ErrorCode.VALIDATION_ERROR,
                            "Guardian attachment must specify either existingGuardianId or newGuardian details."
                    );
                }
                guardianService.createLinkInternal(
                        tenantId,
                        context.userId(),
                        savedStudent,
                        guardian,
                        attachment.relationship(),
                        attachment.primaryContact(),
                        attachment.receivesNotifications()
                );
            }
        }

        auditRecorder.record(
                tenantId,
                context.userId(),
                "STUDENT_CREATED",
                "STUDENT",
                savedStudent.getId().toString(),
                null,
                snapshot(savedStudent)
        );

        if (savedStudent.isAutoGenerateFee()
                && savedStudent.getMonthlyFeeAmount() != null
                && savedStudent.getMonthlyFeeAmount().compareTo(BigDecimal.ZERO) > 0) {
            StudentFeeRegistrationPort feePort = feeRegistrationPortProvider != null
                    ? feeRegistrationPortProvider.getIfAvailable()
                    : null;
            if (feePort != null) {
                feePort.ensureInitialMonthlyInvoiceForStudent(
                        tenantId,
                        context.userId(),
                        savedStudent.getId(),
                        savedStudent.getMonthlyFeeAmount(),
                        savedStudent.getFeeDueDay(),
                        savedStudent.getJoiningDate()
                );
            }
        }

        StudentDtos.StudentDto response = StudentDtos.StudentDto.from(
                savedStudent,
                loadLinkedGuardiansMap(tenantId, List.of(savedStudent.getId()))
                        .getOrDefault(savedStudent.getId(), List.of())
        );

        idempotencyService.recordResponse(tenantId, OP_CREATE_STUDENT, idempotencyKey, cmd, 201, response);
        return response;
    }

    @Transactional(readOnly = true)
    public PageResponse<StudentDtos.StudentDto> listStudents(
            String query,
            StudentStatus status,
            String grade,
            String subject,
            int page,
            int size
    ) {
        return listStudents(query, status, grade, subject, null, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<StudentDtos.StudentDto> listStudents(
            String query,
            StudentStatus status,
            String grade,
            String subject,
            String scope,
            int page,
            int size
    ) {
        return listStudents(query, status, grade, subject, null, null, null, scope, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<StudentDtos.StudentDto> listStudents(
            String query,
            StudentStatus status,
            String grade,
            String subject,
            UUID batchId,
            UUID tutorId,
            String feeStatus,
            String scope,
            int page,
            int size
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Pageable pageable = PageResponse.boundedPageable(page, size, Sort.by(Sort.Direction.ASC, "fullName"));

        Set<UUID> constrainedIds = resolveScopedStudentIdsIfRestricted(tenantId, scope);
        if (constrainedIds != null && constrainedIds.isEmpty()) {
            return PageResponse.from(Page.empty(pageable));
        }

        if (batchId != null) {
            StudentBatchFilterPort batchFilter = batchFilterPortProvider != null
                    ? batchFilterPortProvider.getIfAvailable()
                    : null;
            if (batchFilter != null) {
                constrainedIds = intersectIds(constrainedIds, batchFilter.findStudentIdsInBatch(tenantId, batchId));
                if (constrainedIds.isEmpty()) {
                    return PageResponse.from(Page.empty(pageable));
                }
            }
        }

        if (tutorId != null) {
            Set<UUID> tutorMatchingIds = new LinkedHashSet<>();
            studentRepository.findByTenantIdOrderByFullNameAsc(tenantId).stream()
                    .filter(s -> tutorId.equals(s.getAssignedTutorId()))
                    .map(Student::getId)
                    .forEach(tutorMatchingIds::add);
            StudentBatchFilterPort batchFilter = batchFilterPortProvider != null
                    ? batchFilterPortProvider.getIfAvailable()
                    : null;
            if (batchFilter != null) {
                tutorMatchingIds.addAll(batchFilter.findStudentIdsForTutor(tenantId, tutorId));
            }
            constrainedIds = intersectIds(constrainedIds, tutorMatchingIds);
            if (constrainedIds.isEmpty()) {
                return PageResponse.from(Page.empty(pageable));
            }
        }

        if (StringUtils.hasText(feeStatus)) {
            StudentFeeFilterPort feeFilter = feeFilterPortProvider != null
                    ? feeFilterPortProvider.getIfAvailable()
                    : null;
            if (feeFilter != null) {
                constrainedIds = intersectIds(constrainedIds, feeFilter.findStudentIdsByFeeStatus(tenantId, feeStatus));
                if (constrainedIds.isEmpty()) {
                    return PageResponse.from(Page.empty(pageable));
                }
            }
        }

        List<UUID> subjectFilteredIds = null;
        if (StringUtils.hasText(subject)) {
            String subjectPattern = "%" + subject.trim().toLowerCase(Locale.ROOT) + "%";
            subjectFilteredIds = studentRepository.findIdsByTenantIdAndSubjectLike(tenantId, subjectPattern);
            if (subjectFilteredIds.isEmpty()) {
                return PageResponse.from(Page.empty(pageable));
            }
        }
        final Set<UUID> finalConstrainedIds = constrainedIds;
        final List<UUID> matchingSubjectIds = subjectFilteredIds;

        Specification<Student> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            if (finalConstrainedIds != null) {
                predicates.add(root.get("id").in(finalConstrainedIds));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (StringUtils.hasText(grade)) {
                predicates.add(cb.equal(cb.lower(root.get("grade")), grade.trim().toLowerCase(Locale.ROOT)));
            }
            if (matchingSubjectIds != null) {
                predicates.add(root.get("id").in(matchingSubjectIds));
            }
            if (StringUtils.hasText(query)) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("fullName")), pattern),
                        cb.like(cb.lower(root.get("admissionNumber")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("schoolName"), "")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<Student> pageResult = studentRepository.findAll(spec, pageable);
        Map<UUID, List<StudentDtos.LinkedGuardianSummary>> guardiansByStudent =
                loadLinkedGuardiansMap(tenantId, pageResult.getContent().stream().map(Student::getId).toList());

        return PageResponse.from(pageResult.map(s ->
                StudentDtos.StudentDto.from(s, guardiansByStudent.getOrDefault(s.getId(), List.of()))
        ));
    }

    @Transactional(readOnly = true)
    public List<StudentDtos.DuplicateCandidate> findDuplicateCandidates(String fullName, String phone) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Map<UUID, StudentDtos.DuplicateCandidate> matches = new LinkedHashMap<>();
        String normalizedName = StringUtils.hasText(fullName)
                ? fullName.trim().toLowerCase(Locale.ROOT) : null;

        if (normalizedName != null && normalizedName.length() >= 2) {
            for (Student s : studentRepository.findByTenantIdOrderByFullNameAsc(tenantId)) {
                if (s.getFullName().trim().equalsIgnoreCase(normalizedName)) {
                    matches.put(s.getId(), new StudentDtos.DuplicateCandidate(
                            s.getId(), s.getFullName(), s.getAdmissionNumber(), s.getGrade(),
                            s.getStatus(), "Matching student name"
                    ));
                }
            }
        }

        if (StringUtils.hasText(phone)) {
            String digits = phone.replaceAll("[^0-9]", "");
            if (digits.length() >= 8) {
                String tail = digits.length() > 10 ? digits.substring(digits.length() - 10) : digits;
                List<Guardian> matchingGuardians = guardianRepository.findAll((root, cq, cb) -> cb.and(
                        cb.equal(root.get("tenantId"), tenantId),
                        cb.like(root.get("normalizedPrimaryPhone"), "%" + tail)
                ));
                if (!matchingGuardians.isEmpty()) {
                    List<UUID> gIds = matchingGuardians.stream().map(Guardian::getId).toList();
                    List<StudentGuardian> links = studentGuardianRepository.findByTenantIdAndGuardianIdIn(tenantId, gIds);
                    if (!links.isEmpty()) {
                        Set<UUID> stuIds = links.stream().map(StudentGuardian::getStudentId).collect(Collectors.toSet());
                        for (Student s : studentRepository.findByTenantIdAndIdIn(tenantId, stuIds)) {
                            matches.putIfAbsent(s.getId(), new StudentDtos.DuplicateCandidate(
                                    s.getId(), s.getFullName(), s.getAdmissionNumber(), s.getGrade(),
                                    s.getStatus(), "Matching parent WhatsApp/phone"
                            ));
                        }
                    }
                }
            }
        }

        return List.copyOf(matches.values());
    }

    @Transactional(readOnly = true)
    public StudentDtos.StudentDto getStudent(UUID studentId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Student student = requireStudent(studentId, tenantId);
        assertCanReadStudent(tenantId, studentId);
        List<StudentDtos.LinkedGuardianSummary> guardians =
                loadLinkedGuardiansMap(tenantId, List.of(studentId)).getOrDefault(studentId, List.of());
        return StudentDtos.StudentDto.from(student, guardians);
    }

    @Transactional(readOnly = true)
    public StudentDtos.StudentBrief requireStudentBrief(UUID studentId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        return StudentDtos.StudentBrief.from(requireStudent(studentId, tenantId));
    }

    @Transactional(readOnly = true)
    public List<BillingStudentBrief> findActiveBillingStudentsForTenant(UUID tenantId, LocalDate periodEnd) {
        return studentRepository
                .findByTenantIdAndStatusAndJoiningDateLessThanEqualOrderByFullNameAsc(
                        tenantId, StudentStatus.ACTIVE, periodEnd
                )
                .stream()
                .map(s -> new BillingStudentBrief(
                        s.getId(),
                        s.getFullName(),
                        s.getAdmissionNumber(),
                        s.getJoiningDate(),
                        s.getMonthlyFeeAmount(),
                        s.getFeeDueDay(),
                        s.isAutoGenerateFee()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ReportStudentBrief> findAllStudentsSummaryForTenant(UUID tenantId) {
        return studentRepository.findByTenantIdOrderByFullNameAsc(tenantId).stream()
                .map(s -> new ReportStudentBrief(
                        s.getId(), s.getFullName(), s.getAdmissionNumber(),
                        s.getGrade(), s.getJoiningDate(), s.getStatus()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<UUID, StudentDtos.StudentBrief> findStudentBriefs(Collection<UUID> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return Map.of();
        }
        return findStudentBriefsForTenant(TenantContextHolder.requireTenantId(), studentIds);
    }

    @Transactional(readOnly = true)
    public Map<UUID, StudentDtos.StudentBrief> findStudentBriefsForTenant(
            UUID tenantId,
            Collection<UUID> studentIds
    ) {
        if (tenantId == null || studentIds == null || studentIds.isEmpty()) {
            return Map.of();
        }
        return studentRepository.findByTenantIdAndIdIn(tenantId, studentIds).stream()
                .collect(Collectors.toMap(Student::getId, StudentDtos.StudentBrief::from));
    }

    @Transactional
    public StudentDtos.StudentDto updateStudent(UUID studentId, UpdateStudentCommand cmd) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();
        Student student = requireStudent(studentId, tenantId);

        Map<String, Object> before = snapshot(student);

        if (StringUtils.hasText(cmd.fullName())) {
            student.setFullName(cmd.fullName().trim());
        }
        if (StringUtils.hasText(cmd.admissionNumber())) {
            String nextAdm = cmd.admissionNumber().trim();
            if (studentRepository.existsByTenantIdAndAdmissionNumberIgnoreCaseAndIdNot(tenantId, nextAdm, studentId)) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Admission number '" + nextAdm + "' is already assigned to another student in this centre."
                );
            }
            student.setAdmissionNumber(nextAdm);
        }
        if (cmd.schoolName() != null) {
            student.setSchoolName(StringUtils.hasText(cmd.schoolName()) ? cmd.schoolName().trim() : null);
        }
        if (cmd.educationBoard() != null) {
            student.setEducationBoard(StringUtils.hasText(cmd.educationBoard()) ? cmd.educationBoard().trim() : null);
        }
        if (StringUtils.hasText(cmd.grade())) {
            student.setGrade(cmd.grade().trim());
        }
        if (cmd.subjects() != null) {
            student.setSubjects(normalizeSubjects(cmd.subjects()));
        }
        if (cmd.assignedTutorId() != null) {
            student.setAssignedTutorId(cmd.assignedTutorId());
        }
        LocalDate nextJoining = cmd.joiningDate() != null ? cmd.joiningDate() : student.getJoiningDate();
        LocalDate nextDob = cmd.dateOfBirth() != null ? cmd.dateOfBirth() : student.getDateOfBirth();
        validateDates(nextJoining, nextDob);
        student.setJoiningDate(nextJoining);
        student.setDateOfBirth(nextDob);
        if (cmd.alternativeContactNumber() != null) {
            student.setAlternativeContactNumber(StringUtils.hasText(cmd.alternativeContactNumber())
                    ? cmd.alternativeContactNumber().trim() : null);
        }
        if (StringUtils.hasText(cmd.preferredLanguage())) {
            student.setPreferredLanguage(normalizeLanguage(cmd.preferredLanguage()));
        }
        if (cmd.notificationPreferences() != null) {
            student.setNotificationPreferences(cmd.notificationPreferences());
        }

        if (cmd.notes() != null) {
            student.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);
        }
        validateFeeConfig(cmd.monthlyFeeAmount(), cmd.feeDueDay());
        if (cmd.monthlyFeeAmount() != null) {
            student.setMonthlyFeeAmount(cmd.monthlyFeeAmount().setScale(2, RoundingMode.HALF_UP));
        }
        if (cmd.feeDueDay() != null) {
            student.setFeeDueDay(cmd.feeDueDay());
        }
        if (cmd.autoGenerateFee() != null) {
            student.setAutoGenerateFee(cmd.autoGenerateFee());
        }

        Student saved = studentRepository.save(student);
        auditRecorder.record(
                tenantId,
                context.userId(),
                "STUDENT_UPDATED",
                "STUDENT",
                saved.getId().toString(),
                before,
                snapshot(saved)
        );

        List<StudentDtos.LinkedGuardianSummary> guardians =
                loadLinkedGuardiansMap(tenantId, List.of(studentId)).getOrDefault(studentId, List.of());
        return StudentDtos.StudentDto.from(saved, guardians);
    }

    @Transactional
    public StudentDtos.StudentDto deactivateStudent(UUID studentId, String reason) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();
        Student student = requireStudent(studentId, tenantId);

        if (student.getStatus() == StudentStatus.ARCHIVED) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Archived student cannot be deactivated; use rejoin to restore active status."
            );
        }
        if (student.getStatus() == StudentStatus.INACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Student is already inactive.");
        }

        Map<String, Object> before = Map.of("status", student.getStatus().name());
        student.setStatus(StudentStatus.INACTIVE);
        student.setDeactivatedAt(clock.instant());
        if (StringUtils.hasText(reason)) {
            student.setNotes(reason.trim());
        }
        Student saved = studentRepository.save(student);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", StudentStatus.INACTIVE.name());
        if (StringUtils.hasText(reason)) {
            after.put("reason", reason.trim());
        }
        auditRecorder.record(
                tenantId,
                context.userId(),
                "STUDENT_DEACTIVATED",
                "STUDENT",
                saved.getId().toString(),
                before,
                after
        );

        List<StudentDtos.LinkedGuardianSummary> guardians =
                loadLinkedGuardiansMap(tenantId, List.of(studentId)).getOrDefault(studentId, List.of());
        return StudentDtos.StudentDto.from(saved, guardians);
    }

    @Transactional
    public StudentDtos.StudentDto archiveStudent(UUID studentId, String reason) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();
        Student student = requireStudent(studentId, tenantId);

        if (student.getStatus() == StudentStatus.ARCHIVED) {
            throw new ApiException(ErrorCode.CONFLICT, "Student is already archived.");
        }

        Map<String, Object> before = Map.of("status", student.getStatus().name());
        student.setStatus(StudentStatus.ARCHIVED);
        student.setArchivedAt(clock.instant());
        if (StringUtils.hasText(reason)) {
            student.setNotes(reason.trim());
        }
        Student saved = studentRepository.save(student);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", StudentStatus.ARCHIVED.name());
        after.put("historyPreserved", true);
        if (StringUtils.hasText(reason)) {
            after.put("reason", reason.trim());
        }
        auditRecorder.record(
                tenantId,
                context.userId(),
                "STUDENT_ARCHIVED",
                "STUDENT",
                saved.getId().toString(),
                before,
                after
        );

        List<StudentDtos.LinkedGuardianSummary> guardians =
                loadLinkedGuardiansMap(tenantId, List.of(studentId)).getOrDefault(studentId, List.of());
        return StudentDtos.StudentDto.from(saved, guardians);
    }

    @Transactional
    public StudentDtos.StudentDto anonymizeStudent(UUID studentId, String reason) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();
        Student student = requireStudent(studentId, tenantId);

        Map<String, Object> before = snapshot(student);
        String shortTag = student.getId().toString().substring(0, 8);
        student.setFullName("Anonymized Student " + shortTag);
        student.setSchoolName(null);
        student.setDateOfBirth(null);
        student.setStatus(StudentStatus.ARCHIVED);
        if (student.getArchivedAt() == null) {
            student.setArchivedAt(clock.instant());
        }
        student.setNotes(StringUtils.hasText(reason)
                ? "PII anonymized: " + reason.trim()
                : "PII anonymized per privacy retention request.");
        Student saved = studentRepository.save(student);

        List<StudentGuardian> guardianLinks =
                studentGuardianRepository.findByTenantIdAndStudentIdOrderByPrimaryContactDescCreatedAtAsc(tenantId, studentId);
        if (!guardianLinks.isEmpty()) {
            studentGuardianRepository.deleteAll(guardianLinks);
        }

        auditRecorder.record(
                tenantId,
                context.userId(),
                "STUDENT_PII_ANONYMIZED",
                "STUDENT",
                saved.getId().toString(),
                before,
                Map.of(
                        "status", StudentStatus.ARCHIVED.name(),
                        "unlinkedGuardians", guardianLinks.size(),
                        "ledgerPreserved", true
                )
        );
        return StudentDtos.StudentDto.from(saved, List.of());
    }

    @Transactional
    public StudentDtos.StudentDto rejoinStudent(UUID studentId, LocalDate rejoinDate, String reason) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();
        Student student = requireStudent(studentId, tenantId);

        if (student.getStatus() == StudentStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Student is already active.");
        }

        Map<String, Object> before = Map.of("status", student.getStatus().name());
        student.setStatus(StudentStatus.ACTIVE);
        student.setRejoinedAt(clock.instant());
        if (rejoinDate != null) {
            validateDates(rejoinDate, student.getDateOfBirth());
        }
        if (StringUtils.hasText(reason)) {
            student.setNotes(reason.trim());
        }
        Student saved = studentRepository.save(student);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", StudentStatus.ACTIVE.name());
        after.put("rejoinedAt", saved.getRejoinedAt().toString());
        if (rejoinDate != null) {
            after.put("rejoinDate", rejoinDate.toString());
        }
        if (StringUtils.hasText(reason)) {
            after.put("reason", reason.trim());
        }
        auditRecorder.record(
                tenantId,
                context.userId(),
                "STUDENT_REJOINED",
                "STUDENT",
                saved.getId().toString(),
                before,
                after
        );

        List<StudentDtos.LinkedGuardianSummary> guardians =
                loadLinkedGuardiansMap(tenantId, List.of(studentId)).getOrDefault(studentId, List.of());
        return StudentDtos.StudentDto.from(saved, guardians);
    }

    @Transactional(readOnly = true)
    public StudentDtos.StudentProfileResponse getStudentProfile(UUID studentId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Student student = requireStudent(studentId, tenantId);
        assertCanReadStudent(tenantId, studentId);
        List<StudentDtos.LinkedGuardianSummary> guardians =
                loadLinkedGuardiansMap(tenantId, List.of(studentId)).getOrDefault(studentId, List.of());
        StudentDtos.StudentDto studentDto = StudentDtos.StudentDto.from(student, guardians);

        List<AuditRecorder.AuditLogView> lifecycleHistory = auditRecorder
                .findEntityAuditLogs(tenantId, "STUDENT", studentId.toString(), 0, 50)
                .items();

        TenantProfileDto centre = tenantService.getCurrentCentre();

        StudentBatchTabPort batchTabPort = batchTabPortProvider != null ? batchTabPortProvider.getIfAvailable() : null;
        List<StudentDtos.MapItem> batchItems = batchTabPort != null
                ? batchTabPort.findBatchSummariesForStudent(tenantId, studentId)
                : List.of();

        StudentAttendanceTabPort attendanceTabPort = attendanceTabPortProvider != null
                ? attendanceTabPortProvider.getIfAvailable()
                : null;
        StudentDtos.AttendanceTabSection attendanceTab = attendanceTabPort != null
                ? attendanceTabPort.buildAttendanceTabForStudent(tenantId, studentId)
                : new StudentDtos.AttendanceTabSection("Sprint 5", 0, 0, 0, 0, 0, List.of());

        StudentCommunicationTabPort communicationTabPort = communicationTabPortProvider != null
                ? communicationTabPortProvider.getIfAvailable()
                : null;
        StudentDtos.CommunicationTabSection communicationTab = communicationTabPort != null
                ? communicationTabPort.buildCommunicationTabForStudent(tenantId, studentId)
                : new StudentDtos.CommunicationTabSection("Sprint 6", 0, List.of());

        StudentFeeTabPort feeTabPort = feeTabPortProvider != null ? feeTabPortProvider.getIfAvailable() : null;
        StudentDtos.FeeTabSection feeTab = feeTabPort != null
                ? feeTabPort.buildFeeTabForStudent(tenantId, studentId, centre.currencyCode())
                : new StudentDtos.FeeTabSection(
                        "Sprint 7",
                        centre.currencyCode(),
                        BigDecimal.ZERO.setScale(2),
                        BigDecimal.ZERO.setScale(2),
                        BigDecimal.ZERO.setScale(2),
                        List.of()
                );

        StudentAcademicTabPort academicTabPort = academicTabPortProvider != null
                ? academicTabPortProvider.getIfAvailable()
                : null;
        StudentDtos.AcademicTabSection academicTab = academicTabPort != null
                ? academicTabPort.buildAcademicTabForStudent(tenantId, studentId)
                : new StudentDtos.AcademicTabSection("Academics", 0, List.of(), List.of());

        StudentDailyStudyTabPort dailyStudyTabPort = dailyStudyTabPortProvider != null
                ? dailyStudyTabPortProvider.getIfAvailable()
                : null;
        StudentDtos.DailyStudyTabSection dailyStudyTab = dailyStudyTabPort != null
                ? dailyStudyTabPort.buildDailyStudyTabForStudent(tenantId, studentId)
                : new StudentDtos.DailyStudyTabSection(0, List.of());

        StudentHomeworkTabPort homeworkTabPort = homeworkTabPortProvider != null
                ? homeworkTabPortProvider.getIfAvailable()
                : null;
        StudentDtos.HomeworkTabSection homeworkTab = homeworkTabPort != null
                ? homeworkTabPort.buildHomeworkTabForStudent(tenantId, studentId)
                : new StudentDtos.HomeworkTabSection(0, List.of());

        return new StudentDtos.StudentProfileResponse(
                studentDto,
                guardians,
                lifecycleHistory,
                new StudentDtos.BatchTabSection("Batches", batchItems),
                attendanceTab,
                dailyStudyTab,
                homeworkTab,
                feeTab,
                academicTab,
                communicationTab
        );
    }

    private Set<UUID> resolveScopedStudentIdsIfRestricted(UUID tenantId, String requestedScope) {
        TenantContext ctx = TenantContextHolder.get().orElse(null);
        if (ctx == null) {
            return null;
        }
        boolean restrictToAssigned = !ctx.hasPermission("STUDENT_VIEW_ALL")
                || "ASSIGNED".equalsIgnoreCase(requestedScope);
        if (!restrictToAssigned) {
            return null;
        }
        StudentBatchTabPort batchTabPort = batchTabPortProvider != null ? batchTabPortProvider.getIfAvailable() : null;
        return batchTabPort != null ? batchTabPort.findAssignedStudentIdsForUser(tenantId, ctx.userId()) : Set.of();
    }

    private void assertCanReadStudent(UUID tenantId, UUID studentId) {
        TenantContext ctx = TenantContextHolder.get().orElse(null);
        if (ctx != null && !ctx.hasPermission("STUDENT_VIEW_ALL")) {
            StudentBatchTabPort batchTabPort = batchTabPortProvider != null ? batchTabPortProvider.getIfAvailable() : null;
            Set<UUID> allowed = batchTabPort != null
                    ? batchTabPort.findAssignedStudentIdsForUser(tenantId, ctx.userId())
                    : Set.of();
            if (!allowed.contains(studentId)) {
                throw new ApiException(
                        ErrorCode.FORBIDDEN,
                        "You can only view students enrolled in your assigned batches."
                );
            }
        }
    }

    private Student requireStudent(UUID studentId, UUID tenantId) {
        return studentRepository.findByIdAndTenantId(studentId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Student not found."));
    }

    private Map<UUID, List<StudentDtos.LinkedGuardianSummary>> loadLinkedGuardiansMap(
            UUID tenantId,
            Collection<UUID> studentIds
    ) {
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        List<StudentGuardian> links = studentGuardianRepository.findByTenantIdAndStudentIdIn(tenantId, studentIds);
        if (links.isEmpty()) {
            return Map.of();
        }
        Set<UUID> guardianIds = links.stream().map(StudentGuardian::getGuardianId).collect(Collectors.toSet());
        Map<UUID, Guardian> guardianMap = guardianRepository.findByTenantIdAndIdIn(tenantId, guardianIds).stream()
                .collect(Collectors.toMap(Guardian::getId, g -> g));

        // Count how many students each guardian is linked to (sibling awareness)
        List<StudentGuardian> allGuardianLinks =
                studentGuardianRepository.findByTenantIdAndGuardianIdIn(tenantId, guardianIds);
        Map<UUID, Long> siblingCounts = allGuardianLinks.stream()
                .collect(Collectors.groupingBy(StudentGuardian::getGuardianId, Collectors.counting()));

        Map<UUID, List<StudentDtos.LinkedGuardianSummary>> result = new LinkedHashMap<>();
        for (StudentGuardian link : links) {
            Guardian guardian = guardianMap.get(link.getGuardianId());
            if (guardian != null) {
                int totalLinked = siblingCounts.getOrDefault(guardian.getId(), 1L).intValue();
                result.computeIfAbsent(link.getStudentId(), k -> new ArrayList<>())
                        .add(StudentDtos.LinkedGuardianSummary.from(link, guardian, totalLinked));
            }
        }
        return result;
    }

    private void validateDates(LocalDate joiningDate, LocalDate dateOfBirth) {
        if (joiningDate == null) {
            throw new ApiException(
                    ErrorCode.VALIDATION_ERROR,
                    "One or more request fields failed validation.",
                    null,
                    List.of(new GlobalExceptionHandler.FieldViolation("joiningDate", "Joining date is required."))
            );
        }
        if (dateOfBirth != null) {
            LocalDate todayUtc = LocalDate.now(clock);
            if (!dateOfBirth.isBefore(todayUtc)) {
                throw new ApiException(
                        ErrorCode.VALIDATION_ERROR,
                        "One or more request fields failed validation.",
                        null,
                        List.of(new GlobalExceptionHandler.FieldViolation(
                                "dateOfBirth", "Date of birth must be in the past."
                        ))
                );
            }
            if (dateOfBirth.isAfter(joiningDate)) {
                throw new ApiException(
                        ErrorCode.VALIDATION_ERROR,
                        "One or more request fields failed validation.",
                        null,
                        List.of(new GlobalExceptionHandler.FieldViolation(
                                "dateOfBirth", "Date of birth cannot be after joining date."
                        ))
                );
            }
        }
    }

    private static List<String> normalizeSubjects(List<String> rawSubjects) {
        if (rawSubjects == null || rawSubjects.isEmpty()) {
            return List.of();
        }
        Map<String, String> uniqueByLower = new LinkedHashMap<>();
        for (String item : rawSubjects) {
            if (StringUtils.hasText(item)) {
                String trimmed = item.trim();
                uniqueByLower.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
            }
        }
        return List.copyOf(new LinkedHashSet<>(uniqueByLower.values()));
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    String generateNextStudentId(UUID tenantId) {
        long seq = studentRepository.countByTenantId(tenantId) + 1;
        String candidate = String.format("ST%03d", seq);
        while (studentRepository.existsByTenantIdAndAdmissionNumberIgnoreCase(tenantId, candidate)) {
            seq++;
            candidate = String.format("ST%03d", seq);
        }
        return candidate;
    }

    private static Set<UUID> intersectIds(Set<UUID> existing, Set<UUID> next) {
        if (existing == null) {
            return next != null ? new LinkedHashSet<>(next) : Set.of();
        }
        if (next == null || next.isEmpty()) {
            return Set.of();
        }
        Set<UUID> intersection = new LinkedHashSet<>(existing);
        intersection.retainAll(next);
        return intersection;
    }

    private static String normalizeLanguage(String lang) {
        if (!StringUtils.hasText(lang)) {
            return "en";
        }
        String norm = lang.trim().toLowerCase(Locale.ROOT);
        if ("ta".equals(norm) || "tamil".equals(norm)) {
            return "ta";
        }
        if ("tanglish".equals(norm)) {
            return "tanglish";
        }
        return "en";
    }

    private static Map<String, Object> snapshot(Student s) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("fullName", s.getFullName());
        map.put("admissionNumber", s.getAdmissionNumber());
        map.put("schoolName", s.getSchoolName());
        map.put("grade", s.getGrade());
        map.put("subjects", s.getSubjects());
        map.put("joiningDate", s.getJoiningDate().toString());
        map.put("dateOfBirth", s.getDateOfBirth() != null ? s.getDateOfBirth().toString() : null);
        map.put("status", s.getStatus().name());
        map.put("monthlyFeeAmount", s.getMonthlyFeeAmount() != null ? s.getMonthlyFeeAmount().toPlainString() : null);
        map.put("feeDueDay", s.getFeeDueDay());
        map.put("autoGenerateFee", s.isAutoGenerateFee());
        return map;
    }

    private static void validateFeeConfig(BigDecimal monthlyFeeAmount, Integer feeDueDay) {
        if (monthlyFeeAmount != null && monthlyFeeAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new ApiException(
                    ErrorCode.VALIDATION_ERROR,
                    "One or more request fields failed validation.",
                    null,
                    List.of(new GlobalExceptionHandler.FieldViolation(
                            "monthlyFeeAmount", "Monthly fee amount cannot be negative."
                    ))
            );
        }
        if (feeDueDay != null && (feeDueDay < 1 || feeDueDay > 28)) {
            throw new ApiException(
                    ErrorCode.VALIDATION_ERROR,
                    "One or more request fields failed validation.",
                    null,
                    List.of(new GlobalExceptionHandler.FieldViolation(
                            "feeDueDay", "Fee due day must be between 1 and 28."
                    ))
            );
        }
    }

    public record BillingStudentBrief(
            UUID studentId,
            String fullName,
            String admissionNumber,
            LocalDate joiningDate,
            BigDecimal monthlyFeeAmount,
            Integer feeDueDay,
            boolean autoGenerateFee
    ) {
    }

    public record ReportStudentBrief(
            UUID studentId,
            String fullName,
            String admissionNumber,
            String grade,
            LocalDate joiningDate,
            StudentStatus status
    ) {
    }

    public record InitialGuardianAttachment(
            UUID existingGuardianId,
            GuardianService.CreateGuardianCommand newGuardian,
            GuardianRelationship relationship,
            boolean primaryContact,
            boolean receivesNotifications
    ) {
    }

    public record CreateStudentCommand(
            String fullName,
            String admissionNumber,
            String schoolName,
            String educationBoard,
            String grade,
            List<String> subjects,
            UUID assignedTutorId,
            LocalDate joiningDate,
            LocalDate dateOfBirth,
            String alternativeContactNumber,
            String preferredLanguage,
            Map<String, Boolean> notificationPreferences,
            String notes,
            BigDecimal monthlyFeeAmount,
            Integer feeDueDay,
            Boolean autoGenerateFee,
            List<InitialGuardianAttachment> guardians
    ) {
        public CreateStudentCommand(
                String fullName,
                String admissionNumber,
                String schoolName,
                String grade,
                List<String> subjects,
                LocalDate joiningDate,
                LocalDate dateOfBirth,
                String notes,
                BigDecimal monthlyFeeAmount,
                Integer feeDueDay,
                Boolean autoGenerateFee,
                List<InitialGuardianAttachment> guardians
        ) {
            this(fullName, admissionNumber, schoolName, null, grade, subjects, null,
                    joiningDate, dateOfBirth, null, "en", null, notes,
                    monthlyFeeAmount, feeDueDay, autoGenerateFee, guardians);
        }

        public CreateStudentCommand(
                String fullName,
                String admissionNumber,
                String schoolName,
                String grade,
                List<String> subjects,
                LocalDate joiningDate,
                LocalDate dateOfBirth,
                String notes,
                List<InitialGuardianAttachment> guardians
        ) {
            this(fullName, admissionNumber, schoolName, null, grade, subjects, null,
                    joiningDate, dateOfBirth, null, "en", null, notes,
                    null, null, Boolean.TRUE, guardians);
        }
    }

    public record UpdateStudentCommand(
            String fullName,
            String admissionNumber,
            String schoolName,
            String educationBoard,
            String grade,
            List<String> subjects,
            UUID assignedTutorId,
            LocalDate joiningDate,
            LocalDate dateOfBirth,
            String alternativeContactNumber,
            String preferredLanguage,
            Map<String, Boolean> notificationPreferences,
            String notes,
            BigDecimal monthlyFeeAmount,
            Integer feeDueDay,
            Boolean autoGenerateFee
    ) {
        public UpdateStudentCommand(
                String fullName,
                String admissionNumber,
                String schoolName,
                String grade,
                List<String> subjects,
                LocalDate joiningDate,
                LocalDate dateOfBirth,
                String notes,
                BigDecimal monthlyFeeAmount,
                Integer feeDueDay,
                Boolean autoGenerateFee
        ) {
            this(fullName, admissionNumber, schoolName, null, grade, subjects, null,
                    joiningDate, dateOfBirth, null, null, null, notes,
                    monthlyFeeAmount, feeDueDay, autoGenerateFee);
        }
    }
}
