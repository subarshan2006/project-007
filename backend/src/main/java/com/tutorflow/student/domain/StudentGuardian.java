package com.tutorflow.student.domain;

import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * Many-to-many association between students and guardians within the same tuition centre.
 */
@Entity
@Table(name = "student_guardians")
public class StudentGuardian extends BaseTenantEntity {

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Column(name = "guardian_id", nullable = false, updatable = false)
    private UUID guardianId;

    @Enumerated(EnumType.STRING)
    @Column(name = "relationship", nullable = false, length = 48)
    private GuardianRelationship relationship;

    @Column(name = "is_primary_contact", nullable = false)
    private boolean primaryContact = false;

    @Column(name = "receives_notifications", nullable = false)
    private boolean receivesNotifications = true;

    public UUID getStudentId() {
        return studentId;
    }

    public void setStudentId(UUID studentId) {
        this.studentId = studentId;
    }

    public UUID getGuardianId() {
        return guardianId;
    }

    public void setGuardianId(UUID guardianId) {
        this.guardianId = guardianId;
    }

    public GuardianRelationship getRelationship() {
        return relationship;
    }

    public void setRelationship(GuardianRelationship relationship) {
        this.relationship = relationship;
    }

    public boolean isPrimaryContact() {
        return primaryContact;
    }

    public void setPrimaryContact(boolean primaryContact) {
        this.primaryContact = primaryContact;
    }

    public boolean isReceivesNotifications() {
        return receivesNotifications;
    }

    public void setReceivesNotifications(boolean receivesNotifications) {
        this.receivesNotifications = receivesNotifications;
    }
}
