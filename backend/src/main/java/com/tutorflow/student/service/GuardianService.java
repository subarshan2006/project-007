package com.tutorflow.student.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import com.tutorflow.common.web.PageResponse;
import com.tutorflow.student.domain.Guardian;
import com.tutorflow.student.domain.GuardianConsentStatus;
import com.tutorflow.student.domain.GuardianRelationship;
import com.tutorflow.student.domain.GuardianStatus;
import com.tutorflow.student.domain.PhoneValidator;
import com.tutorflow.student.domain.Student;
import com.tutorflow.student.domain.StudentGuardian;
import com.tutorflow.student.repository.GuardianRepository;
import com.tutorflow.student.repository.StudentGuardianRepository;
import com.tutorflow.student.repository.StudentRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Domain service managing tenant-scoped guardians, messaging consent, phone validation,
 * and many-to-many student-guardian relationships (siblings and multi-guardian links).
 */
@Service
public class GuardianService {

    private final GuardianRepository guardianRepository;
    private final StudentRepository studentRepository;
    private final StudentGuardianRepository studentGuardianRepository;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public GuardianService(
            GuardianRepository guardianRepository,
            StudentRepository studentRepository,
            StudentGuardianRepository studentGuardianRepository,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.guardianRepository = guardianRepository;
        this.studentRepository = studentRepository;
        this.studentGuardianRepository = studentGuardianRepository;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    @Transactional
    public StudentDtos.GuardianDto createGuardian(CreateGuardianCommand cmd) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();
        Guardian saved = persistNewGuardian(tenantId, context.userId(), cmd);
        return StudentDtos.GuardianDto.from(saved, List.of());
    }

    @Transactional
    public Guardian persistNewGuardian(UUID tenantId, UUID actorUserId, CreateGuardianCommand cmd) {
        String normalizedPrimary = PhoneValidator.normalizeRequired(cmd.primaryPhone(), "primaryPhone");
        String normalizedSecondary = PhoneValidator.normalizeOptional(cmd.secondaryPhone(), "secondaryPhone");
        String normalizedWhatsapp = PhoneValidator.normalizeOptional(cmd.whatsappNumber(), "whatsappNumber");

        if (guardianRepository.findByTenantIdAndNormalizedPrimaryPhone(tenantId, normalizedPrimary).isPresent()) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "A guardian with this primary phone number already exists in your centre."
            );
        }

        boolean whatsappEnabled = cmd.whatsappEnabled() == null || cmd.whatsappEnabled();
        GuardianConsentStatus consentStatus = cmd.consentStatus() != null
                ? cmd.consentStatus()
                : GuardianConsentStatus.NOT_ASKED;
        Instant now = clock.instant();

        Guardian guardian = new Guardian();
        guardian.setTenantId(tenantId);
        guardian.setFullName(cmd.fullName().trim());
        guardian.setPrimaryPhone(cmd.primaryPhone().trim());
        guardian.setNormalizedPrimaryPhone(normalizedPrimary);
        guardian.setSecondaryPhone(normalizedSecondary);
        guardian.setEmail(StringUtils.hasText(cmd.email()) ? cmd.email().trim().toLowerCase(Locale.ROOT) : null);
        guardian.setWhatsappEnabled(whatsappEnabled);
        guardian.setWhatsappNumber(whatsappEnabled ? normalizedWhatsapp : null);
        guardian.setConsentStatus(consentStatus);
        if (consentStatus != GuardianConsentStatus.NOT_ASKED || StringUtils.hasText(cmd.consentSource())) {
            guardian.setConsentUpdatedAt(now);
            guardian.setConsentSource(StringUtils.hasText(cmd.consentSource())
                    ? cmd.consentSource().trim()
                    : "ADMISSION_FORM");
        }
        guardian.setPreferredLanguage(StringUtils.hasText(cmd.preferredLanguage())
                ? cmd.preferredLanguage().trim()
                : "en");
        guardian.setStatus(GuardianStatus.ACTIVE);

        Guardian saved = guardianRepository.save(guardian);

        auditRecorder.record(
                tenantId,
                actorUserId,
                "GUARDIAN_CREATED",
                "GUARDIAN",
                saved.getId().toString(),
                null,
                snapshot(saved)
        );
        return saved;
    }

    @Transactional(readOnly = true)
    public PageResponse<StudentDtos.GuardianDto> listGuardians(
            String query,
            GuardianConsentStatus consentStatus,
            Boolean whatsappEnabled,
            int page,
            int size
    ) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Pageable pageable = PageResponse.boundedPageable(page, size, Sort.by(Sort.Direction.ASC, "fullName"));

        Specification<Guardian> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));
            if (consentStatus != null) {
                predicates.add(cb.equal(root.get("consentStatus"), consentStatus));
            }
            if (whatsappEnabled != null) {
                predicates.add(cb.equal(root.get("whatsappEnabled"), whatsappEnabled));
            }
            if (StringUtils.hasText(query)) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("fullName")), pattern),
                        cb.like(cb.lower(root.get("primaryPhone")), pattern),
                        cb.like(cb.lower(root.get("normalizedPrimaryPhone")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("secondaryPhone"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("email"), "")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<Guardian> pageResult = guardianRepository.findAll(spec, pageable);
        Map<UUID, List<StudentDtos.LinkedStudentBrief>> linkedByGuardian =
                loadLinkedStudentsMap(tenantId, pageResult.getContent().stream().map(Guardian::getId).toList());

        return PageResponse.from(pageResult.map(g ->
                StudentDtos.GuardianDto.from(g, linkedByGuardian.getOrDefault(g.getId(), List.of()))
        ));
    }

    @Transactional(readOnly = true)
    public StudentDtos.GuardianDto getGuardian(UUID guardianId) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        Guardian guardian = guardianRepository.findByIdAndTenantId(guardianId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Guardian not found."));
        Map<UUID, List<StudentDtos.LinkedStudentBrief>> linkedMap =
                loadLinkedStudentsMap(tenantId, List.of(guardianId));
        return StudentDtos.GuardianDto.from(guardian, linkedMap.getOrDefault(guardianId, List.of()));
    }

    @Transactional
    public StudentDtos.GuardianDto updateGuardian(UUID guardianId, UpdateGuardianCommand cmd) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();
        Guardian guardian = guardianRepository.findByIdAndTenantId(guardianId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Guardian not found."));

        Map<String, Object> before = snapshot(guardian);

        if (StringUtils.hasText(cmd.fullName())) {
            guardian.setFullName(cmd.fullName().trim());
        }
        if (StringUtils.hasText(cmd.primaryPhone())) {
            String normalizedPrimary = PhoneValidator.normalizeRequired(cmd.primaryPhone(), "primaryPhone");
            if (guardianRepository.existsByTenantIdAndNormalizedPrimaryPhoneAndIdNot(
                    tenantId, normalizedPrimary, guardianId)) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "Another guardian in this centre already uses this primary phone number."
                );
            }
            guardian.setPrimaryPhone(cmd.primaryPhone().trim());
            guardian.setNormalizedPrimaryPhone(normalizedPrimary);
        }
        if (cmd.secondaryPhone() != null) {
            guardian.setSecondaryPhone(PhoneValidator.normalizeOptional(cmd.secondaryPhone(), "secondaryPhone"));
        }
        if (cmd.email() != null) {
            guardian.setEmail(StringUtils.hasText(cmd.email()) ? cmd.email().trim().toLowerCase(Locale.ROOT) : null);
        }
        if (cmd.whatsappEnabled() != null) {
            guardian.setWhatsappEnabled(cmd.whatsappEnabled());
            if (!cmd.whatsappEnabled()) {
                guardian.setWhatsappNumber(null);
            }
        }
        if (cmd.whatsappNumber() != null && guardian.isWhatsappEnabled()) {
            guardian.setWhatsappNumber(PhoneValidator.normalizeOptional(cmd.whatsappNumber(), "whatsappNumber"));
        }
        if (cmd.consentStatus() != null) {
            guardian.setConsentStatus(cmd.consentStatus());
            guardian.setConsentUpdatedAt(clock.instant());
            guardian.setConsentSource(StringUtils.hasText(cmd.consentSource())
                    ? cmd.consentSource().trim()
                    : "ADMIN_UPDATE");
        } else if (StringUtils.hasText(cmd.consentSource())) {
            guardian.setConsentSource(cmd.consentSource().trim());
            guardian.setConsentUpdatedAt(clock.instant());
        }
        if (StringUtils.hasText(cmd.preferredLanguage())) {
            guardian.setPreferredLanguage(cmd.preferredLanguage().trim());
        }
        if (cmd.status() != null) {
            guardian.setStatus(cmd.status());
        }

        Guardian saved = guardianRepository.save(guardian);
        auditRecorder.record(
                tenantId,
                context.userId(),
                "GUARDIAN_UPDATED",
                "GUARDIAN",
                saved.getId().toString(),
                before,
                snapshot(saved)
        );

        Map<UUID, List<StudentDtos.LinkedStudentBrief>> linkedMap =
                loadLinkedStudentsMap(tenantId, List.of(guardianId));
        return StudentDtos.GuardianDto.from(saved, linkedMap.getOrDefault(guardianId, List.of()));
    }

    @Transactional
    public StudentDtos.LinkedGuardianSummary linkGuardianToStudent(
            UUID studentId,
            LinkGuardianCommand cmd
    ) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();

        Student student = studentRepository.findByIdAndTenantId(studentId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Student not found."));
        Guardian guardian = guardianRepository.findByIdAndTenantId(cmd.guardianId(), tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Guardian not found."));

        StudentGuardian link = createLinkInternal(
                tenantId,
                context.userId(),
                student,
                guardian,
                cmd.relationship(),
                cmd.primaryContact(),
                cmd.receivesNotifications()
        );
        int totalStudents = studentGuardianRepository
                .findByTenantIdAndGuardianIdOrderByCreatedAtAsc(tenantId, guardian.getId())
                .size();
        return StudentDtos.LinkedGuardianSummary.from(link, guardian, totalStudents);
    }

    @Transactional
    public StudentGuardian createLinkInternal(
            UUID tenantId,
            UUID actorUserId,
            Student student,
            Guardian guardian,
            GuardianRelationship relationship,
            boolean primaryContact,
            boolean receivesNotifications
    ) {
        if (studentGuardianRepository.findByTenantIdAndStudentIdAndGuardianId(
                tenantId, student.getId(), guardian.getId()).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, "This guardian is already linked to the student.");
        }

        if (primaryContact) {
            demoteExistingPrimaryContacts(tenantId, student.getId(), null);
        }

        StudentGuardian link = new StudentGuardian();
        link.setTenantId(tenantId);
        link.setStudentId(student.getId());
        link.setGuardianId(guardian.getId());
        link.setRelationship(relationship);
        link.setPrimaryContact(primaryContact);
        link.setReceivesNotifications(receivesNotifications);
        StudentGuardian saved = studentGuardianRepository.save(link);

        auditRecorder.record(
                tenantId,
                actorUserId,
                "GUARDIAN_LINKED",
                "STUDENT",
                student.getId().toString(),
                null,
                Map.of(
                        "guardianId", guardian.getId().toString(),
                        "guardianName", guardian.getFullName(),
                        "relationship", relationship.name(),
                        "primaryContact", primaryContact
                )
        );
        return saved;
    }

    @Transactional
    public StudentDtos.LinkedGuardianSummary updateStudentGuardianLink(
            UUID studentId,
            UUID guardianId,
            UpdateGuardianLinkCommand cmd
    ) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();

        StudentGuardian link = studentGuardianRepository
                .findByTenantIdAndStudentIdAndGuardianId(tenantId, studentId, guardianId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Student-guardian link not found."));
        Guardian guardian = guardianRepository.findByIdAndTenantId(guardianId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Guardian not found."));

        if (cmd.relationship() != null) {
            link.setRelationship(cmd.relationship());
        }
        if (cmd.primaryContact() != null) {
            if (cmd.primaryContact()) {
                demoteExistingPrimaryContacts(tenantId, studentId, link.getId());
            }
            link.setPrimaryContact(cmd.primaryContact());
        }
        if (cmd.receivesNotifications() != null) {
            link.setReceivesNotifications(cmd.receivesNotifications());
        }
        StudentGuardian saved = studentGuardianRepository.save(link);

        auditRecorder.record(
                tenantId,
                context.userId(),
                "GUARDIAN_LINK_UPDATED",
                "STUDENT",
                studentId.toString(),
                null,
                Map.of(
                        "guardianId", guardianId.toString(),
                        "relationship", saved.getRelationship().name(),
                        "primaryContact", saved.isPrimaryContact(),
                        "receivesNotifications", saved.isReceivesNotifications()
                )
        );

        int totalStudents = studentGuardianRepository
                .findByTenantIdAndGuardianIdOrderByCreatedAtAsc(tenantId, guardianId)
                .size();
        return StudentDtos.LinkedGuardianSummary.from(saved, guardian, totalStudents);
    }

    @Transactional
    public void unlinkGuardianFromStudent(UUID studentId, UUID guardianId) {
        TenantContext context = requireContext();
        UUID tenantId = context.tenantId();

        StudentGuardian link = studentGuardianRepository
                .findByTenantIdAndStudentIdAndGuardianId(tenantId, studentId, guardianId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Student-guardian link not found."));

        studentGuardianRepository.delete(link);
        auditRecorder.record(
                tenantId,
                context.userId(),
                "GUARDIAN_UNLINKED",
                "STUDENT",
                studentId.toString(),
                Map.of("guardianId", guardianId.toString(), "relationship", link.getRelationship().name()),
                null
        );
    }

    private void demoteExistingPrimaryContacts(UUID tenantId, UUID studentId, UUID excludedLinkId) {
        List<StudentGuardian> existingLinks = studentGuardianRepository
                .findByTenantIdAndStudentIdOrderByPrimaryContactDescCreatedAtAsc(tenantId, studentId);
        for (StudentGuardian existing : existingLinks) {
            if (existing.isPrimaryContact() && !existing.getId().equals(excludedLinkId)) {
                existing.setPrimaryContact(false);
                studentGuardianRepository.save(existing);
            }
        }
    }

    private Map<UUID, List<StudentDtos.LinkedStudentBrief>> loadLinkedStudentsMap(
            UUID tenantId,
            Collection<UUID> guardianIds
    ) {
        if (guardianIds.isEmpty()) {
            return Map.of();
        }
        List<StudentGuardian> links = studentGuardianRepository.findByTenantIdAndGuardianIdIn(tenantId, guardianIds);
        if (links.isEmpty()) {
            return Map.of();
        }
        Set<UUID> studentIds = links.stream().map(StudentGuardian::getStudentId).collect(Collectors.toSet());
        Map<UUID, Student> studentMap = studentRepository.findByTenantIdAndIdIn(tenantId, studentIds).stream()
                .collect(Collectors.toMap(Student::getId, s -> s));

        Map<UUID, List<StudentDtos.LinkedStudentBrief>> result = new LinkedHashMap<>();
        for (StudentGuardian link : links) {
            Student student = studentMap.get(link.getStudentId());
            if (student != null) {
                result.computeIfAbsent(link.getGuardianId(), k -> new ArrayList<>())
                        .add(new StudentDtos.LinkedStudentBrief(
                                student.getId(),
                                student.getFullName(),
                                student.getAdmissionNumber(),
                                student.getGrade(),
                                student.getStatus(),
                                link.getRelationship(),
                                link.isPrimaryContact(),
                                link.isReceivesNotifications()
                        ));
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<GuardianMessagingTarget> findMessagingTargetsForStudent(UUID tenantId, UUID studentId) {
        List<StudentGuardian> links = studentGuardianRepository
                .findByTenantIdAndStudentIdOrderByPrimaryContactDescCreatedAtAsc(tenantId, studentId);
        if (links.isEmpty()) {
            return List.of();
        }
        List<UUID> guardianIds = links.stream().map(StudentGuardian::getGuardianId).toList();
        Map<UUID, Guardian> guardianMap = guardianRepository.findByTenantIdAndIdIn(tenantId, guardianIds)
                .stream()
                .collect(Collectors.toMap(Guardian::getId, g -> g));

        List<GuardianMessagingTarget> targets = new ArrayList<>(links.size());
        for (StudentGuardian link : links) {
            Guardian g = guardianMap.get(link.getGuardianId());
            if (g != null) {
                targets.add(new GuardianMessagingTarget(
                        g.getId(),
                        g.getFullName(),
                        g.getPrimaryPhone(),
                        g.getNormalizedPrimaryPhone(),
                        g.isWhatsappEnabled(),
                        g.getWhatsappNumber(),
                        g.getConsentStatus(),
                        g.getStatus(),
                        g.getPreferredLanguage(),
                        link.isPrimaryContact(),
                        link.isReceivesNotifications()
                ));
            }
        }
        return targets;
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    private static Map<String, Object> snapshot(Guardian g) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("fullName", g.getFullName());
        map.put("primaryPhone", g.getPrimaryPhone());
        map.put("secondaryPhone", g.getSecondaryPhone());
        map.put("email", g.getEmail());
        map.put("whatsappEnabled", g.isWhatsappEnabled());
        map.put("whatsappNumber", g.getWhatsappNumber());
        map.put("consentStatus", g.getConsentStatus().name());
        map.put("consentSource", g.getConsentSource());
        map.put("status", g.getStatus().name());
        return map;
    }

    public record CreateGuardianCommand(
            String fullName,
            String primaryPhone,
            String secondaryPhone,
            String email,
            Boolean whatsappEnabled,
            String whatsappNumber,
            GuardianConsentStatus consentStatus,
            String consentSource,
            String preferredLanguage
    ) {
    }

    public record UpdateGuardianCommand(
            String fullName,
            String primaryPhone,
            String secondaryPhone,
            String email,
            Boolean whatsappEnabled,
            String whatsappNumber,
            GuardianConsentStatus consentStatus,
            String consentSource,
            String preferredLanguage,
            GuardianStatus status
    ) {
    }

    public record LinkGuardianCommand(
            UUID guardianId,
            GuardianRelationship relationship,
            boolean primaryContact,
            boolean receivesNotifications
    ) {
    }

    public record UpdateGuardianLinkCommand(
            GuardianRelationship relationship,
            Boolean primaryContact,
            Boolean receivesNotifications
    ) {
    }

    public record GuardianMessagingTarget(
            UUID guardianId,
            String fullName,
            String primaryPhone,
            String normalizedPrimaryPhone,
            boolean whatsappEnabled,
            String whatsappNumber,
            GuardianConsentStatus consentStatus,
            GuardianStatus status,
            String preferredLanguage,
            boolean primaryContact,
            boolean receivesNotifications
    ) {
    }
}
