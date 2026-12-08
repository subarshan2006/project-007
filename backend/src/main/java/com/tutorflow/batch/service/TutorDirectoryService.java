package com.tutorflow.batch.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.domain.TutorProfile;
import com.tutorflow.batch.domain.TutorStatus;
import com.tutorflow.batch.repository.TutorProfileRepository;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Manages tenant-scoped tutor profiles used for batch ownership and schedule overlap checks.
 */
@Service
public class TutorDirectoryService {

    private final TutorProfileRepository tutorRepository;
    private final AuditRecorder auditRecorder;

    public TutorDirectoryService(TutorProfileRepository tutorRepository, AuditRecorder auditRecorder) {
        this.tutorRepository = tutorRepository;
        this.auditRecorder = auditRecorder;
    }

    @Transactional
    public BatchDtos.TutorDto createTutor(CreateTutorCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();

        if (cmd.userId() != null
                && tutorRepository.findByTenantIdAndUserId(tenantId, cmd.userId()).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, "A tutor profile for this user already exists.");
        }

        TutorProfile tutor = new TutorProfile();
        tutor.setTenantId(tenantId);
        tutor.setUserId(cmd.userId());
        tutor.setFullName(cmd.fullName().trim());
        tutor.setEmail(StringUtils.hasText(cmd.email()) ? cmd.email().trim().toLowerCase(Locale.ROOT) : null);
        tutor.setPhone(StringUtils.hasText(cmd.phone()) ? cmd.phone().trim() : null);
        tutor.setSubjects(normalizeSubjects(cmd.subjects()));
        tutor.setStatus(TutorStatus.ACTIVE);

        TutorProfile saved = tutorRepository.save(tutor);

        auditRecorder.record(
                tenantId,
                ctx.userId(),
                "TUTOR_PROFILE_CREATED",
                "TUTOR_PROFILE",
                saved.getId().toString(),
                null,
                Map.of("fullName", saved.getFullName(), "status", saved.getStatus().name())
        );

        return BatchDtos.TutorDto.from(saved);
    }

    @Transactional
    public BatchDtos.TutorDto findOrCreateTutorForUser(CreateTutorCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (cmd.userId() != null) {
            var existing = tutorRepository.findByTenantIdAndUserId(tenantId, cmd.userId());
            if (existing.isPresent()) {
                TutorProfile tutor = existing.get();
                boolean reactivated = tutor.getStatus() != TutorStatus.ACTIVE;
                if (reactivated) {
                    tutor.setStatus(TutorStatus.ACTIVE);
                }
                if (StringUtils.hasText(cmd.fullName())) {
                    tutor.setFullName(cmd.fullName().trim());
                }
                if (StringUtils.hasText(cmd.email())) {
                    tutor.setEmail(cmd.email().trim().toLowerCase(Locale.ROOT));
                }
                if (cmd.phone() != null) {
                    tutor.setPhone(StringUtils.hasText(cmd.phone()) ? cmd.phone().trim() : null);
                }
                if (cmd.subjects() != null && !cmd.subjects().isEmpty()) {
                    tutor.setSubjects(normalizeSubjects(cmd.subjects()));
                }
                TutorProfile saved = tutorRepository.save(tutor);
                if (reactivated) {
                    auditRecorder.record(
                            tenantId,
                            ctx.userId(),
                            "TUTOR_PROFILE_REACTIVATED",
                            "TUTOR_PROFILE",
                            saved.getId().toString(),
                            Map.of("status", TutorStatus.INACTIVE.name()),
                            Map.of("status", TutorStatus.ACTIVE.name())
                    );
                }
                return BatchDtos.TutorDto.from(saved);
            }
        }
        return createTutor(cmd);
    }

    @Transactional(readOnly = true)
    public List<BatchDtos.TutorDto> listTutors(TutorStatus status) {
        UUID tenantId = TenantContextHolder.requireTenantId();
        List<TutorProfile> list = status != null
                ? tutorRepository.findByTenantIdAndStatusOrderByFullNameAsc(tenantId, status)
                : tutorRepository.findByTenantIdOrderByFullNameAsc(tenantId);
        return list.stream().map(BatchDtos.TutorDto::from).toList();
    }

    @Transactional(readOnly = true)
    public Map<UUID, BatchDtos.TutorDto> mapTutorsByUserId(UUID tenantId) {
        Map<UUID, BatchDtos.TutorDto> map = new LinkedHashMap<>();
        for (TutorProfile tutor : tutorRepository.findByTenantIdOrderByFullNameAsc(tenantId)) {
            if (tutor.getUserId() != null) {
                map.put(tutor.getUserId(), BatchDtos.TutorDto.from(tutor));
            }
        }
        return map;
    }

    @Transactional(readOnly = true)
    public TutorProfile requireActiveTutor(UUID tenantId, UUID tutorId) {
        TutorProfile tutor = tutorRepository.findByIdAndTenantId(tutorId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Tutor profile not found."));
        if (tutor.getStatus() != TutorStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, "Cannot assign an inactive tutor to a batch.");
        }
        return tutor;
    }

    private static List<String> normalizeSubjects(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Map<String, String> unique = new LinkedHashMap<>();
        for (String item : raw) {
            if (StringUtils.hasText(item)) {
                String trimmed = item.trim();
                unique.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
            }
        }
        return List.copyOf(unique.values());
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }

    public record CreateTutorCommand(
            UUID userId,
            String fullName,
            String email,
            String phone,
            List<String> subjects
    ) {
    }
}
