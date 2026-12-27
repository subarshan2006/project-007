package com.tutorflow.student.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Tenant-owned student profile. Students never log in; records remain soft-archived
 * so historical attendance, fees, and academics are preserved.
 */
@Entity
@Table(name = "students")
public class Student extends BaseTenantEntity {

    @Column(name = "full_name", nullable = false, length = 160)
    private String fullName;

    @Column(name = "admission_number", nullable = false, length = 64)
    private String admissionNumber;

    @Column(name = "school_name", length = 160)
    private String schoolName;

    @Column(name = "education_board", length = 48)
    private String educationBoard;

    @Column(name = "grade", nullable = false, length = 64)
    private String grade;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "subjects", nullable = false, columnDefinition = "jsonb")
    private List<String> subjects = new ArrayList<>();

    @Column(name = "assigned_tutor_id")
    private UUID assignedTutorId;

    @Column(name = "joining_date", nullable = false)
    private LocalDate joiningDate;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    @Column(name = "alternative_contact_number", length = 32)
    private String alternativeContactNumber;

    @Column(name = "preferred_language", nullable = false, length = 16)
    private String preferredLanguage = "en";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "notification_preferences", nullable = false, columnDefinition = "jsonb")
    private Map<String, Boolean> notificationPreferences = defaultNotificationPreferences();

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private StudentStatus status = StudentStatus.ACTIVE;

    @Column(name = "notes", length = 500)
    private String notes;

    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "rejoined_at")
    private Instant rejoinedAt;

    @Column(name = "monthly_fee_amount", precision = 12, scale = 2)
    private BigDecimal monthlyFeeAmount;

    @Column(name = "fee_due_day")
    private Integer feeDueDay;

    @Column(name = "auto_generate_fee", nullable = false)
    private boolean autoGenerateFee = true;

    public static Map<String, Boolean> defaultNotificationPreferences() {
        Map<String, Boolean> defaults = new LinkedHashMap<>();
        defaults.put("attendance", true);
        defaults.put("dailyStudy", true);
        defaults.put("fees", true);
        defaults.put("exams", true);
        defaults.put("announcements", true);
        return defaults;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getAdmissionNumber() {
        return admissionNumber;
    }

    public void setAdmissionNumber(String admissionNumber) {
        this.admissionNumber = admissionNumber;
    }

    public String getSchoolName() {
        return schoolName;
    }

    public void setSchoolName(String schoolName) {
        this.schoolName = schoolName;
    }

    public String getEducationBoard() {
        return educationBoard;
    }

    public void setEducationBoard(String educationBoard) {
        this.educationBoard = educationBoard;
    }

    public String getGrade() {
        return grade;
    }

    public void setGrade(String grade) {
        this.grade = grade;
    }

    public List<String> getSubjects() {
        return subjects;
    }

    public void setSubjects(List<String> subjects) {
        this.subjects = subjects != null ? new ArrayList<>(subjects) : new ArrayList<>();
    }

    public UUID getAssignedTutorId() {
        return assignedTutorId;
    }

    public void setAssignedTutorId(UUID assignedTutorId) {
        this.assignedTutorId = assignedTutorId;
    }

    public LocalDate getJoiningDate() {
        return joiningDate;
    }

    public void setJoiningDate(LocalDate joiningDate) {
        this.joiningDate = joiningDate;
    }

    public LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    public void setDateOfBirth(LocalDate dateOfBirth) {
        this.dateOfBirth = dateOfBirth;
    }

    public String getAlternativeContactNumber() {
        return alternativeContactNumber;
    }

    public void setAlternativeContactNumber(String alternativeContactNumber) {
        this.alternativeContactNumber = alternativeContactNumber;
    }

    public String getPreferredLanguage() {
        return preferredLanguage;
    }

    public void setPreferredLanguage(String preferredLanguage) {
        this.preferredLanguage = preferredLanguage != null && !preferredLanguage.isBlank()
                ? preferredLanguage.trim().toLowerCase()
                : "en";
    }

    public Map<String, Boolean> getNotificationPreferences() {
        return notificationPreferences;
    }

    public void setNotificationPreferences(Map<String, Boolean> notificationPreferences) {
        Map<String, Boolean> merged = defaultNotificationPreferences();
        if (notificationPreferences != null) {
            merged.putAll(notificationPreferences);
        }
        this.notificationPreferences = merged;
    }

    public StudentStatus getStatus() {
        return status;
    }

    public void setStatus(StudentStatus status) {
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

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public void setArchivedAt(Instant archivedAt) {
        this.archivedAt = archivedAt;
    }

    public Instant getRejoinedAt() {
        return rejoinedAt;
    }

    public void setRejoinedAt(Instant rejoinedAt) {
        this.rejoinedAt = rejoinedAt;
    }

    public BigDecimal getMonthlyFeeAmount() {
        return monthlyFeeAmount;
    }

    public void setMonthlyFeeAmount(BigDecimal monthlyFeeAmount) {
        this.monthlyFeeAmount = monthlyFeeAmount;
    }

    public Integer getFeeDueDay() {
        return feeDueDay;
    }

    public void setFeeDueDay(Integer feeDueDay) {
        this.feeDueDay = feeDueDay;
    }

    public boolean isAutoGenerateFee() {
        return autoGenerateFee;
    }

    public void setAutoGenerateFee(boolean autoGenerateFee) {
        this.autoGenerateFee = autoGenerateFee;
    }
}
