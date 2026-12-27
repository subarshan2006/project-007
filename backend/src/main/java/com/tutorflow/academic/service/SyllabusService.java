package com.tutorflow.academic.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.EducationBoard;
import com.tutorflow.academic.domain.SyllabusEntry;
import com.tutorflow.academic.domain.SyllabusStatus;
import com.tutorflow.academic.repository.SyllabusEntryRepository;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.batch.domain.Batch;
import com.tutorflow.batch.service.BatchService;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class SyllabusService {

    private final SyllabusEntryRepository syllabusRepository;
    private final BatchService batchService;
    private final AuditRecorder auditRecorder;
    private final Clock clock;

    public SyllabusService(
            SyllabusEntryRepository syllabusRepository,
            BatchService batchService,
            AuditRecorder auditRecorder,
            Clock clock
    ) {
        this.syllabusRepository = syllabusRepository;
        this.batchService = batchService;
        this.auditRecorder = auditRecorder;
        this.clock = clock;
    }

    public record SyllabusEntryDto(
            UUID id,
            UUID batchId,
            String batchName,
            EducationBoard educationBoard,
            String subject,
            String chapterName,
            String topics,
            int completionPct,
            SyllabusStatus status,
            LocalDate completedDate,
            int revisionCount,
            Instant lastRevisedAt,
            String notes
    ) {
    }

    public record SubjectProgressSummaryDto(
            String subject,
            int totalChapters,
            int completedChapters,
            int revisionChapters,
            double completionPercentage
    ) {
    }

    public record SyllabusOverviewDto(
            double overallCompletionPercentage,
            List<SubjectProgressSummaryDto> subjectSummaries,
            List<SyllabusEntryDto> entries
    ) {
    }

    public record CreateSyllabusCommand(
            UUID batchId,
            EducationBoard educationBoard,
            String subject,
            String chapterName,
            String topics,
            Integer completionPct,
            SyllabusStatus status,
            String notes
    ) {
    }

    public record UpdateSyllabusCommand(
            EducationBoard educationBoard,
            String chapterName,
            String topics,
            Integer completionPct,
            SyllabusStatus status,
            LocalDate completedDate,
            Boolean logRevision,
            String notes
    ) {
    }

    @Transactional(readOnly = true)
    public SyllabusOverviewDto listSyllabus(UUID batchId, EducationBoard boardFilter) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        boolean viewAll = ctx.hasPermission("ACADEMICS_MANAGE") || ctx.hasPermission("BATCH_VIEW_ALL");
        Set<UUID> allowedBatchIds = viewAll
                ? null
                : new LinkedHashSet<>(batchService.findAssignedBatchIdsForUser(tenantId, ctx.userId()));

        List<SyllabusEntry> raw = (batchId != null
                ? syllabusRepository.findByTenantIdAndBatchIdOrderBySubjectAscCreatedAtAsc(tenantId, batchId)
                : syllabusRepository.findByTenantIdOrderBySubjectAscCreatedAtAsc(tenantId))
                .stream()
                .filter(e -> allowedBatchIds == null || allowedBatchIds.contains(e.getBatchId()))
                .filter(e -> boardFilter == null || e.getEducationBoard() == boardFilter)
                .toList();

        Set<UUID> batchIds = raw.stream().map(SyllabusEntry::getBatchId).collect(Collectors.toSet());
        Map<UUID, String> batchNames = batchIds.isEmpty() ? Map.of() : batchService.findBatchNamesByIds(tenantId, batchIds);

        List<SyllabusEntryDto> dtos = raw.stream()
                .map(e -> toDto(e, batchNames.getOrDefault(e.getBatchId(), "Batch")))
                .toList();

        Map<String, List<SyllabusEntry>> bySubject = new LinkedHashMap<>();
        for (SyllabusEntry e : raw) {
            bySubject.computeIfAbsent(e.getSubject(), k -> new java.util.ArrayList<>()).add(e);
        }

        List<SubjectProgressSummaryDto> summaries = bySubject.entrySet().stream()
                .map(entry -> {
                    List<SyllabusEntry> list = entry.getValue();
                    int total = list.size();
                    int completed = (int) list.stream()
                            .filter(x -> x.getStatus() == SyllabusStatus.COMPLETED || x.getStatus() == SyllabusStatus.REVISION || x.getCompletionPct() == 100)
                            .count();
                    int revised = (int) list.stream().filter(x -> x.getRevisionCount() > 0 || x.getStatus() == SyllabusStatus.REVISION).count();
                    double pct = list.stream().mapToInt(SyllabusEntry::getCompletionPct).average().orElse(0.0);
                    return new SubjectProgressSummaryDto(
                            entry.getKey(),
                            total,
                            completed,
                            revised,
                            Math.round(pct * 10.0) / 10.0
                    );
                })
                .toList();

        double overall = raw.isEmpty()
                ? 0.0
                : Math.round(raw.stream().mapToInt(SyllabusEntry::getCompletionPct).average().orElse(0.0) * 10.0) / 10.0;

        return new SyllabusOverviewDto(overall, summaries, dtos);
    }

    @Transactional
    public SyllabusEntryDto createChapter(CreateSyllabusCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        if (cmd.batchId() == null || !StringUtils.hasText(cmd.subject()) || !StringUtils.hasText(cmd.chapterName())) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Batch, subject, and chapter name are required.");
        }
        Batch batch = batchService.requireAccessibleBatch(tenantId, cmd.batchId());

        SyllabusEntry entry = new SyllabusEntry();
        entry.setTenantId(tenantId);
        entry.setBatchId(batch.getId());
        entry.setEducationBoard(cmd.educationBoard() != null ? cmd.educationBoard() : EducationBoard.STATE_BOARD);
        entry.setSubject(cmd.subject().trim());
        entry.setChapterName(cmd.chapterName().trim());
        entry.setTopics(StringUtils.hasText(cmd.topics()) ? cmd.topics().trim() : null);
        SyllabusStatus status = cmd.status() != null ? cmd.status() : SyllabusStatus.NOT_STARTED;
        int pct = cmd.completionPct() != null
                ? cmd.completionPct()
                : (status == SyllabusStatus.COMPLETED || status == SyllabusStatus.REVISION ? 100 : (status == SyllabusStatus.IN_PROGRESS ? 50 : 0));
        entry.setCompletionPct(pct);
        entry.setStatus(status);
        if (pct == 100 || status == SyllabusStatus.COMPLETED) {
            entry.setCompletedDate(LocalDate.now(clock.withZone(ZoneId.of("Asia/Kolkata"))));
        }
        entry.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);
        SyllabusEntry saved = syllabusRepository.save(entry);

        auditRecorder.record(tenantId, ctx.userId(), "SYLLABUS_CHAPTER_CREATED", "SYLLABUS",
                saved.getId().toString(), null, Map.of("chapter", saved.getChapterName(), "board", saved.getEducationBoard().name()));

        return toDto(saved, batch.getName());
    }

    @Transactional
    public SyllabusEntryDto updateChapter(UUID entryId, UpdateSyllabusCommand cmd) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        SyllabusEntry entry = syllabusRepository.findByIdAndTenantId(entryId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Syllabus chapter not found."));
        Batch batch = batchService.requireAccessibleBatch(tenantId, entry.getBatchId());

        if (cmd.educationBoard() != null) entry.setEducationBoard(cmd.educationBoard());
        if (StringUtils.hasText(cmd.chapterName())) entry.setChapterName(cmd.chapterName().trim());
        if (cmd.topics() != null) entry.setTopics(StringUtils.hasText(cmd.topics()) ? cmd.topics().trim() : null);
        if (cmd.notes() != null) entry.setNotes(StringUtils.hasText(cmd.notes()) ? cmd.notes().trim() : null);

        if (cmd.completionPct() != null) {
            entry.setCompletionPct(cmd.completionPct());
        }
        if (cmd.status() != null) {
            entry.setStatus(cmd.status());
            if ((cmd.status() == SyllabusStatus.COMPLETED || cmd.status() == SyllabusStatus.REVISION)
                    && entry.getCompletionPct() < 100 && cmd.completionPct() == null) {
                entry.setCompletionPct(100);
            }
        }
        if (cmd.completedDate() != null) {
            entry.setCompletedDate(cmd.completedDate());
        } else if (entry.getStatus() == SyllabusStatus.COMPLETED && entry.getCompletedDate() == null) {
            entry.setCompletedDate(LocalDate.now(clock.withZone(ZoneId.of("Asia/Kolkata"))));
        }

        if (Boolean.TRUE.equals(cmd.logRevision())) {
            entry.setRevisionCount(entry.getRevisionCount() + 1);
            entry.setLastRevisedAt(Instant.now(clock));
            entry.setStatus(SyllabusStatus.REVISION);
            entry.setCompletionPct(100);
        }

        SyllabusEntry saved = syllabusRepository.save(entry);
        return toDto(saved, batch.getName());
    }

    @Transactional
    public void deleteChapter(UUID entryId) {
        TenantContext ctx = requireContext();
        UUID tenantId = ctx.tenantId();
        SyllabusEntry entry = syllabusRepository.findByIdAndTenantId(entryId, tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Syllabus chapter not found."));
        batchService.requireAccessibleBatch(tenantId, entry.getBatchId());
        syllabusRepository.delete(entry);
    }

    private static SyllabusEntryDto toDto(SyllabusEntry e, String batchName) {
        return new SyllabusEntryDto(
                e.getId(),
                e.getBatchId(),
                batchName,
                e.getEducationBoard(),
                e.getSubject(),
                e.getChapterName(),
                e.getTopics(),
                e.getCompletionPct(),
                e.getStatus(),
                e.getCompletedDate(),
                e.getRevisionCount(),
                e.getLastRevisedAt(),
                e.getNotes()
        );
    }

    private static TenantContext requireContext() {
        return TenantContextHolder.get()
                .orElseThrow(() -> new IllegalStateException("Authenticated tenant context is missing."));
    }
}
