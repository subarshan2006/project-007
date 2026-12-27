package com.tutorflow.notification.domain;

import java.time.Instant;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "chatbot_sessions")
public class ChatbotSession extends BaseTenantEntity {

    @Column(name = "guardian_id", nullable = false, updatable = false)
    private UUID guardianId;

    @Column(name = "guardian_phone", nullable = false, length = 32)
    private String guardianPhone;

    @Column(name = "selected_student_id")
    private UUID selectedStudentId;

    @Column(name = "state", nullable = false, length = 32)
    private String state = "MENU";

    @Column(name = "last_command", length = 64)
    private String lastCommand;

    @Column(name = "handover_open", nullable = false)
    private boolean handoverOpen = false;

    @Column(name = "handover_note", columnDefinition = "TEXT")
    private String handoverNote;

    @Column(name = "handover_resolved_by_user_id")
    private UUID handoverResolvedByUserId;

    @Column(name = "handover_resolved_at")
    private Instant handoverResolvedAt;

    public UUID getGuardianId() {
        return guardianId;
    }

    public void setGuardianId(UUID guardianId) {
        this.guardianId = guardianId;
    }

    public String getGuardianPhone() {
        return guardianPhone;
    }

    public void setGuardianPhone(String guardianPhone) {
        this.guardianPhone = guardianPhone;
    }

    public UUID getSelectedStudentId() {
        return selectedStudentId;
    }

    public void setSelectedStudentId(UUID selectedStudentId) {
        this.selectedStudentId = selectedStudentId;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getLastCommand() {
        return lastCommand;
    }

    public void setLastCommand(String lastCommand) {
        this.lastCommand = lastCommand;
    }

    public boolean isHandoverOpen() {
        return handoverOpen;
    }

    public void setHandoverOpen(boolean handoverOpen) {
        this.handoverOpen = handoverOpen;
    }

    public String getHandoverNote() {
        return handoverNote;
    }

    public void setHandoverNote(String handoverNote) {
        this.handoverNote = handoverNote;
    }

    public UUID getHandoverResolvedByUserId() {
        return handoverResolvedByUserId;
    }

    public void setHandoverResolvedByUserId(UUID handoverResolvedByUserId) {
        this.handoverResolvedByUserId = handoverResolvedByUserId;
    }

    public Instant getHandoverResolvedAt() {
        return handoverResolvedAt;
    }

    public void setHandoverResolvedAt(Instant handoverResolvedAt) {
        this.handoverResolvedAt = handoverResolvedAt;
    }
}
