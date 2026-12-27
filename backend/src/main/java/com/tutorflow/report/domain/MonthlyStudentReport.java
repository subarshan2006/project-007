package com.tutorflow.report.domain;

import java.math.BigDecimal;
import java.util.UUID;

import com.tutorflow.common.domain.BaseTenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "monthly_student_reports")
public class MonthlyStudentReport extends BaseTenantEntity {

    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    @Column(name = "reporting_month", nullable = false, length = 7)
    private String reportingMonth;

    @Column(name = "preferred_language", nullable = false, length = 16)
    private String preferredLanguage = "en";

    @Column(name = "tutor_remarks", columnDefinition = "TEXT")
    private String tutorRemarks;

    @Column(name = "next_month_goals", columnDefinition = "TEXT")
    private String nextMonthGoals;

    @Column(name = "attendance_percentage", nullable = false, precision = 5, scale = 2)
    private BigDecimal attendancePercentage = BigDecimal.ZERO;

    @Column(name = "total_sums", nullable = false)
    private int totalSums = 0;

    @Column(name = "total_questions", nullable = false)
    private int totalQuestions = 0;

    @Column(name = "total_chapters", nullable = false)
    private int totalChapters = 0;

    @Column(name = "delivery_status", nullable = false, length = 24)
    private String deliveryStatus = "GENERATED";

    @Column(name = "notification_id")
    private UUID notificationId;

    @Column(name = "generated_by_user_id")
    private UUID generatedByUserId;

    public UUID getStudentId() { return studentId; }
    public void setStudentId(UUID studentId) { this.studentId = studentId; }
    public String getReportingMonth() { return reportingMonth; }
    public void setReportingMonth(String reportingMonth) { this.reportingMonth = reportingMonth; }
    public String getPreferredLanguage() { return preferredLanguage; }
    public void setPreferredLanguage(String preferredLanguage) { this.preferredLanguage = preferredLanguage; }
    public String getTutorRemarks() { return tutorRemarks; }
    public void setTutorRemarks(String tutorRemarks) { this.tutorRemarks = tutorRemarks; }
    public String getNextMonthGoals() { return nextMonthGoals; }
    public void setNextMonthGoals(String nextMonthGoals) { this.nextMonthGoals = nextMonthGoals; }
    public BigDecimal getAttendancePercentage() { return attendancePercentage; }
    public void setAttendancePercentage(BigDecimal attendancePercentage) { this.attendancePercentage = attendancePercentage; }
    public int getTotalSums() { return totalSums; }
    public void setTotalSums(int totalSums) { this.totalSums = totalSums; }
    public int getTotalQuestions() { return totalQuestions; }
    public void setTotalQuestions(int totalQuestions) { this.totalQuestions = totalQuestions; }
    public int getTotalChapters() { return totalChapters; }
    public void setTotalChapters(int totalChapters) { this.totalChapters = totalChapters; }
    public String getDeliveryStatus() { return deliveryStatus; }
    public void setDeliveryStatus(String deliveryStatus) { this.deliveryStatus = deliveryStatus; }
    public UUID getNotificationId() { return notificationId; }
    public void setNotificationId(UUID notificationId) { this.notificationId = notificationId; }
    public UUID getGeneratedByUserId() { return generatedByUserId; }
    public void setGeneratedByUserId(UUID generatedByUserId) { this.generatedByUserId = generatedByUserId; }
}
