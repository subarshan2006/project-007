package com.tutorflow.academic.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

@Entity
@Table(name = "syllabus_entries")
public class SyllabusEntry extends BaseTenantEntity {

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "education_board", nullable = false, length = 32)
    private EducationBoard educationBoard = EducationBoard.STATE_BOARD;

    @Column(name = "subject", nullable = false, length = 120)
    private String subject;

    @Column(name = "chapter_name", nullable = false, length = 200)
    private String chapterName;

    @Column(name = "topics", columnDefinition = "TEXT")
    private String topics;

    @Column(name = "completion_pct", nullable = false)
    private int completionPct = 0;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private SyllabusStatus status = SyllabusStatus.NOT_STARTED;

    @Column(name = "completed_date")
    private LocalDate completedDate;

    @Column(name = "revision_count", nullable = false)
    private int revisionCount = 0;

    @Column(name = "last_revised_at")
    private Instant lastRevisedAt;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    public UUID getBatchId() {
        return batchId;
    }

    public void setBatchId(UUID batchId) {
        this.batchId = batchId;
    }

    public EducationBoard getEducationBoard() {
        return educationBoard;
    }

    public void setEducationBoard(EducationBoard educationBoard) {
        this.educationBoard = educationBoard;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getChapterName() {
        return chapterName;
    }

    public void setChapterName(String chapterName) {
        this.chapterName = chapterName;
    }

    public String getTopics() {
        return topics;
    }

    public void setTopics(String topics) {
        this.topics = topics;
    }

    public int getCompletionPct() {
        return completionPct;
    }

    public void setCompletionPct(int completionPct) {
        this.completionPct = Math.max(0, Math.min(100, completionPct));
    }

    public SyllabusStatus getStatus() {
        return status;
    }

    public void setStatus(SyllabusStatus status) {
        this.status = status;
    }

    public LocalDate getCompletedDate() {
        return completedDate;
    }

    public void setCompletedDate(LocalDate completedDate) {
        this.completedDate = completedDate;
    }

    public int getRevisionCount() {
        return revisionCount;
    }

    public void setRevisionCount(int revisionCount) {
        this.revisionCount = revisionCount;
    }

    public Instant getLastRevisedAt() {
        return lastRevisedAt;
    }

    public void setLastRevisedAt(Instant lastRevisedAt) {
        this.lastRevisedAt = lastRevisedAt;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }
}
