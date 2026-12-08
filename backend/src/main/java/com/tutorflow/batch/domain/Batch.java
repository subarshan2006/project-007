package com.tutorflow.batch.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Represents a scheduled teaching group (class batch) within a tuition centre.
 */
@Entity
@Table(name = "batches")
public class Batch extends BaseTenantEntity {

    @Column(name = "name", nullable = false, length = 160)
    private String name;

    @Column(name = "code", length = 64)
    private String code;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "subjects", nullable = false, columnDefinition = "jsonb")
    private List<String> subjects = new ArrayList<>();

    @Column(name = "grade", nullable = false, length = 64)
    private String grade;

    @Column(name = "capacity")
    private Integer capacity;

    @Column(name = "assigned_tutor_id")
    private UUID assignedTutorId;

    @Column(name = "default_room", length = 120)
    private String defaultRoom;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private BatchStatus status = BatchStatus.ACTIVE;

    @Column(name = "notes", length = 500)
    private String notes;

    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public List<String> getSubjects() {
        return subjects;
    }

    public void setSubjects(List<String> subjects) {
        this.subjects = subjects != null ? new ArrayList<>(subjects) : new ArrayList<>();
    }

    public String getGrade() {
        return grade;
    }

    public void setGrade(String grade) {
        this.grade = grade;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public UUID getAssignedTutorId() {
        return assignedTutorId;
    }

    public void setAssignedTutorId(UUID assignedTutorId) {
        this.assignedTutorId = assignedTutorId;
    }

    public String getDefaultRoom() {
        return defaultRoom;
    }

    public void setDefaultRoom(String defaultRoom) {
        this.defaultRoom = defaultRoom;
    }

    public BatchStatus getStatus() {
        return status;
    }

    public void setStatus(BatchStatus status) {
        this.status = status;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public Instant getDeactivatedAt() {
        return deactivatedAt;
    }

    public void setDeactivatedAt(Instant deactivatedAt) {
        this.deactivatedAt = deactivatedAt;
    }
}
