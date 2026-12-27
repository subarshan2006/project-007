package com.tutorflow.academic.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.tutorflow.academic.domain.AcademicTest;
import com.tutorflow.academic.domain.HomeworkAssignment;
import com.tutorflow.academic.domain.HomeworkSubmission;
import com.tutorflow.academic.domain.SessionUpdate;
import com.tutorflow.academic.domain.SessionUpdateEntry;
import com.tutorflow.academic.domain.TestResult;
import com.tutorflow.academic.repository.AcademicTestRepository;
import com.tutorflow.academic.repository.HomeworkAssignmentRepository;
import com.tutorflow.academic.repository.HomeworkSubmissionRepository;
import com.tutorflow.academic.repository.SessionUpdateEntryRepository;
import com.tutorflow.academic.repository.SessionUpdateRepository;
import com.tutorflow.academic.repository.TestResultRepository;
import com.tutorflow.notification.service.ChatbotAcademicPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AcademicChatbotAdapter implements ChatbotAcademicPort {

    private final HomeworkSubmissionRepository homeworkSubmissionRepository;
    private final HomeworkAssignmentRepository homeworkAssignmentRepository;
    private final SessionUpdateEntryRepository sessionUpdateEntryRepository;
    private final SessionUpdateRepository sessionUpdateRepository;
    private final TestResultRepository testResultRepository;
    private final AcademicTestRepository testRepository;

    public AcademicChatbotAdapter(
            HomeworkSubmissionRepository homeworkSubmissionRepository,
            HomeworkAssignmentRepository homeworkAssignmentRepository,
            SessionUpdateEntryRepository sessionUpdateEntryRepository,
            SessionUpdateRepository sessionUpdateRepository,
            TestResultRepository testResultRepository,
            AcademicTestRepository testRepository
    ) {
        this.homeworkSubmissionRepository = homeworkSubmissionRepository;
        this.homeworkAssignmentRepository = homeworkAssignmentRepository;
        this.sessionUpdateEntryRepository = sessionUpdateEntryRepository;
        this.sessionUpdateRepository = sessionUpdateRepository;
        this.testResultRepository = testResultRepository;
        this.testRepository = testRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public String summarizeHomework(UUID tenantId, UUID studentId, String preferredLanguage) {
        List<HomeworkSubmission> subs = homeworkSubmissionRepository
                .findTop100ByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        if (subs.isEmpty()) {
            return "ta".equalsIgnoreCase(preferredLanguage)
                    ? "தற்போது வீட்டுப்பாடம் எதுவும் இல்லை."
                    : "No homework assignments currently logged.";
        }
        Set<UUID> hwIds = subs.stream().limit(5).map(HomeworkSubmission::getHomeworkId).collect(Collectors.toSet());
        Map<UUID, HomeworkAssignment> hwMap = homeworkAssignmentRepository.findAllById(hwIds).stream()
                .collect(Collectors.toMap(HomeworkAssignment::getId, h -> h));
        StringBuilder sb = new StringBuilder();
        for (HomeworkSubmission s : subs.stream().limit(4).toList()) {
            HomeworkAssignment hw = hwMap.get(s.getHomeworkId());
            if (hw != null) {
                sb.append("- ").append(hw.getSubject()).append(": ").append(hw.getTitle())
                        .append(" [").append(s.getStatus()).append(", Due ").append(hw.getDueDate()).append("]\n");
            }
        }
        return sb.toString().trim();
    }

    @Override
    @Transactional(readOnly = true)
    public String summarizeTodayStudy(UUID tenantId, UUID studentId, String preferredLanguage) {
        List<SessionUpdateEntry> entries = sessionUpdateEntryRepository
                .findTop50ByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        if (entries.isEmpty()) {
            return "ta".equalsIgnoreCase(preferredLanguage)
                    ? "இன்றைய வகுப்பு விவரம் இன்னும் பதிவு செய்யப்படவில்லை."
                    : "No daily study entries recorded yet.";
        }
        SessionUpdateEntry latest = entries.getFirst();
        SessionUpdate hdr = sessionUpdateRepository.findByIdAndTenantId(latest.getSessionUpdateId(), tenantId).orElse(null);
        LocalDate date = hdr != null ? hdr.getUpdateDate() : null;
        if ("ta".equalsIgnoreCase(preferredLanguage) && latest.getTamilTopics() != null) {
            return (date != null ? "தேதி " + date + ": " : "")
                    + latest.getTamilTopics() + " — "
                    + (latest.getTamilSessionCovered() != null ? latest.getTamilSessionCovered() : latest.getSessionCovered());
        }
        return (date != null ? "Date " + date + ": " : "")
                + latest.getTopics() + " — " + latest.getSessionCovered()
                + (latest.getHomework() != null ? " | HW: " + latest.getHomework() : "");
    }

    @Override
    @Transactional(readOnly = true)
    public String summarizeExamResults(UUID tenantId, UUID studentId, String preferredLanguage) {
        List<TestResult> results = testResultRepository.findByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
        if (results.isEmpty()) {
            return "ta".equalsIgnoreCase(preferredLanguage)
                    ? "தேர்வு மதிப்பெண்கள் எதுவும் இல்லை."
                    : "No published examination marks found yet.";
        }
        Set<UUID> testIds = results.stream().limit(4).map(TestResult::getTestId).collect(Collectors.toSet());
        Map<UUID, AcademicTest> tests = testRepository.findAllById(testIds).stream()
                .collect(Collectors.toMap(AcademicTest::getId, t -> t));
        StringBuilder sb = new StringBuilder();
        for (TestResult r : results.stream().limit(4).toList()) {
            AcademicTest t = tests.get(r.getTestId());
            String title = t != null ? t.getSubjectName() + " - " + t.getTitle() : "Test";
            String score = r.getMarksObtained() != null && t != null
                    ? r.getMarksObtained() + "/" + t.getMaxMarks() + " (" + r.getPercentage() + "%)"
                    : r.getAttendanceStatus().name();
            sb.append("- ").append(title).append(": ").append(score).append("\n");
        }
        return sb.toString().trim();
    }

    @Override
    @Transactional(readOnly = true)
    public String summarizeMonthlyReport(UUID tenantId, UUID studentId, String preferredLanguage) {
        String study = summarizeTodayStudy(tenantId, studentId, preferredLanguage);
        String exams = summarizeExamResults(tenantId, studentId, preferredLanguage);
        return "Latest Study: " + study + "\nRecent Exams:\n" + exams;
    }
}
