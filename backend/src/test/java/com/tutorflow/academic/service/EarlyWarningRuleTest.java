package com.tutorflow.academic.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.HomeworkAssignment;
import com.tutorflow.academic.domain.HomeworkStatus;
import com.tutorflow.academic.domain.HomeworkSubmission;
import com.tutorflow.academic.domain.TestAttendanceStatus;
import com.tutorflow.academic.domain.TestResult;
import com.tutorflow.academic.domain.TestStatus;
import com.tutorflow.academic.service.EarlyWarningService.AlertConfigDto;
import com.tutorflow.academic.service.EarlyWarningService.AlertRuleType;
import com.tutorflow.academic.service.EarlyWarningService.StudentAlertDto;
import com.tutorflow.attendance.domain.AttendanceRecord;
import com.tutorflow.attendance.domain.AttendanceStatus;
import com.tutorflow.student.domain.StudentStatus;
import com.tutorflow.student.service.StudentService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EarlyWarningRuleTest {

    @Test
    void triggersFactualAlertsAcrossAllFourConfigurableRules() {
        UUID tenantId = UUID.randomUUID();
        UUID s1 = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        LocalDate today = LocalDate.of(2026, 12, 27);

        AlertConfigDto cfg = new AlertConfigDto(3, 2, 2, 15, 30);

        StudentService.ReportStudentBrief stu = new StudentService.ReportStudentBrief(
                s1, "ST001", "Subarshan", "10", today.minusMonths(2), StudentStatus.ACTIVE
        );

        // 3 consecutive absences (today, today-1, today-2) + 2 late arrivals earlier
        AttendanceRecord a1 = att(s1, batchId, today, AttendanceStatus.ABSENT, false);
        AttendanceRecord a2 = att(s1, batchId, today.minusDays(1), AttendanceStatus.ABSENT, false);
        AttendanceRecord a3 = att(s1, batchId, today.minusDays(2), AttendanceStatus.ABSENT, false);
        AttendanceRecord l1 = att(s1, batchId, today.minusDays(4), AttendanceStatus.LATE, true);
        AttendanceRecord l2 = att(s1, batchId, today.minusDays(6), AttendanceStatus.PRESENT, true);

        // 2 incomplete/overdue homework entries
        HomeworkAssignment hw1 = new HomeworkAssignment();
        hw1.setId(UUID.randomUUID());
        hw1.setDueDate(today.minusDays(2));
        HomeworkAssignment hw2 = new HomeworkAssignment();
        hw2.setId(UUID.randomUUID());
        hw2.setDueDate(today.plusDays(1));

        HomeworkSubmission sub1 = new HomeworkSubmission();
        sub1.setStudentId(s1);
        sub1.setHomeworkId(hw1.getId());
        sub1.setStatus(HomeworkStatus.ASSIGNED); // past due -> OVERDUE
        HomeworkSubmission sub2 = new HomeworkSubmission();
        sub2.setStudentId(s1);
        sub2.setHomeworkId(hw2.getId());
        sub2.setStatus(HomeworkStatus.PARTIALLY_COMPLETED);

        // Declining marks in comparable Maths tests (85% -> 65% = 20% drop >= 15%)
        AcademicTest t1 = new AcademicTest();
        t1.setId(UUID.randomUUID());
        t1.setTenantId(tenantId);
        t1.setSubjectName("Mathematics");
        t1.setTestDate(today.minusDays(20));
        t1.setStatus(TestStatus.PUBLISHED);

        AcademicTest t2 = new AcademicTest();
        t2.setId(UUID.randomUUID());
        t2.setTenantId(tenantId);
        t2.setSubjectName("Mathematics");
        t2.setTestDate(today.minusDays(5));
        t2.setStatus(TestStatus.PUBLISHED);

        TestResult r1 = new TestResult();
        r1.setStudentId(s1);
        r1.setTestId(t1.getId());
        r1.setAttendanceStatus(TestAttendanceStatus.APPEARED);
        r1.setPercentage(new BigDecimal("85.00"));

        TestResult r2 = new TestResult();
        r2.setStudentId(s1);
        r2.setTestId(t2.getId());
        r2.setAttendanceStatus(TestAttendanceStatus.APPEARED);
        r2.setPercentage(new BigDecimal("65.00"));

        EarlyWarningService service = new EarlyWarningService(null, null, null, null, null, null, null, null, null, null);
        List<StudentAlertDto> alerts = service.evaluateDeterministicAlerts(
                cfg,
                today,
                Map.of(s1, stu),
                List.of(a1, a2, a3, l1, l2),
                List.of(sub1, sub2),
                Map.of(hw1.getId(), hw1, hw2.getId(), hw2),
                List.of(t1, t2),
                List.of(r1, r2)
        );

        assertEquals(4, alerts.size());
        assertTrue(alerts.stream().anyMatch(a -> a.ruleType() == AlertRuleType.CONTINUOUS_ABSENCE));
        assertTrue(alerts.stream().anyMatch(a -> a.ruleType() == AlertRuleType.REPEATED_LATE_ARRIVAL));
        assertTrue(alerts.stream().anyMatch(a -> a.ruleType() == AlertRuleType.INCOMPLETE_HOMEWORK));
        assertTrue(alerts.stream().anyMatch(a -> a.ruleType() == AlertRuleType.DECLINING_EXAM_MARKS));
    }

    private static AttendanceRecord att(UUID stuId, UUID batchId, LocalDate date, AttendanceStatus st, boolean lateArr) {
        AttendanceRecord rec = new AttendanceRecord();
        rec.setStudentId(stuId);
        rec.setBatchId(batchId);
        rec.setSessionDate(date);
        rec.setStatus(st);
        rec.setLateArrival(lateArr);
        return rec;
    }
}
