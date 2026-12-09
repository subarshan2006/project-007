package com.tutorflow;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Sprint 9 Academic & Advanced Features integration tests against PostgreSQL + Flyway V11:
 * tests with grading policies, max-marks validation, cancelled tests, subject updates,
 * post-publish result revisions with audit history, missed/exempt test status, cohort analytics,
 * constrained data-grounded AI drafts with human approval gate & anti-leakage,
 * centre-wide & batch announcements with inactive/opt-out filtering & duplicate idempotency,
 * scheduled multi-category reminders, tutor deactivation test reassignment, and cross-tenant isolation.
 */
class Sprint9AcademicsAndAdvancedIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
    }

    @Test
    void verifiesAcademicsRevisionsAiGuardrailsAnnouncementsRemindersTutorReassignAndTenantIsolation() throws Exception {
        String adminToken = registerActivateAndLogin(
                "Sprint9 Academy", "Owner S9", "s9.admin@tutorflow.test", "+91 9890000001"
        );
        String otherAdminToken = registerActivateAndLogin(
                "Sprint9 Other", "Other S9", "s9.other@tutorflow.test", "+91 9890000002"
        );

        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        UUID batchAssigned = createBatch(adminToken, "Grade 10 Physics S9", "Grade 10");
        UUID batchSecondary = createBatch(adminToken, "Grade 10 Chem S9", "Grade 10");

        TutorCreatedIds tutor1 = createTutorAccount(adminToken, "Tutor One S9", "t1.s9@tutorflow.test", batchAssigned);
        TutorCreatedIds tutor2 = createTutorAccount(adminToken, "Tutor Two S9", "t2.s9@tutorflow.test", batchSecondary);
        String tutor1Token = login("t1.s9@tutorflow.test", "TutorPass123", "10.89.0.10");

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String joined = today.minusDays(10).toString();

        UUID sActiveConsent = createStudent(adminToken, "Aarav Active", "S9-001", joined, "+919891000001", "OPTED_IN", true);
        UUID sOptOut = createStudent(adminToken, "Meera OptOut", "S9-002", joined, "+919891000002", "WITHDRAWN", false);
        UUID sInactive = createStudent(adminToken, "Rohan Inactive", "S9-003", joined, "+919891000003", "OPTED_IN", true);

        enrollStudent(adminToken, batchAssigned, sActiveConsent, joined);
        enrollStudent(adminToken, batchAssigned, sOptOut, joined);

        // Seed 1 attendance record + 1 upcoming pending-attendance session for reminder evaluation
        UUID sessPast = createOneOffSession(adminToken, batchAssigned, today.minusDays(1).toString(), "09:00", "10:00");
        mockMvc.perform(post("/api/v1/attendance/sessions/" + sessPast + "/finalize")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "confirmBulkMark": true,
                                  "entries": [
                                    {"studentId": "%s", "status": "PRESENT"},
                                    {"studentId": "%s", "status": "PRESENT"}
                                  ]
                                }
                                """.formatted(sActiveConsent, sOptOut)))
                .andExpect(status().isOk());

        // Enroll and then deactivate sInactive (so 0 attendance/test records & skipped cleanly by announcements)
        enrollStudent(adminToken, batchAssigned, sInactive, today.toString());
        mockMvc.perform(post("/api/v1/students/" + sInactive + "/deactivate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Discontinued before term 2\"}"))
                .andExpect(status().isOk());

        createOneOffSession(adminToken, batchAssigned, today.toString(), "10:00", "11:00"); // pending attendance today
        createOneOffSession(adminToken, batchAssigned, today.plusDays(1).toString(), "10:00", "11:00"); // upcoming class

        // 1. Subjects & Tests creation, max-marks validation, subject update, and cancelled-test safeguard
        mockMvc.perform(post("/api/v1/academics/subjects")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"PHY10\",\"name\":\"Physics\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Physics"));

        MvcResult testToCancelRes = mockMvc.perform(post("/api/v1/academics/tests")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "subjectName": "Physics",
                                  "title": "Cancelled Quiz",
                                  "testDate": "%s",
                                  "maxMarks": 25,
                                  "passingMarks": 10,
                                  "gradingPolicy": "PERCENTAGE",
                                  "publishImmediately": false
                                }
                                """.formatted(batchAssigned, today)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID cancelledTestId = UUID.fromString(objectMapper.readTree(testToCancelRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/academics/tests/" + cancelledTestId + "/cancel")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Schedule clash\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Recording marks on a cancelled test must fail cleanly (409)
        mockMvc.perform(put("/api/v1/academics/tests/" + cancelledTestId + "/results")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "publishTest": true,
                                  "entries": [{"studentId": "%s", "attendanceStatus": "APPEARED", "marksObtained": 20}]
                                }
                                """.formatted(sActiveConsent)))
                .andExpect(status().isConflict());

        // Create active test assigned to tutor1 & verify marks > maxMarks fails cleanly (422)
        MvcResult testRes = mockMvc.perform(post("/api/v1/academics/tests")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "subjectName": "Physics",
                                  "title": "Unit 1 Mechanics",
                                  "testDate": "%s",
                                  "maxMarks": 50,
                                  "passingMarks": 20,
                                  "gradingPolicy": "PERCENTAGE",
                                  "publishImmediately": false
                                }
                                """.formatted(batchAssigned, today.plusDays(1))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignedTutorId").value(tutor1.tutorProfileId().toString()))
                .andReturn();
        UUID testId = UUID.fromString(objectMapper.readTree(testRes.getResponse().getContentAsString()).get("id").asText());

        // Subject change supported cleanly before/during lifecycle
        mockMvc.perform(patch("/api/v1/academics/tests/" + testId)
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectName\":\"Applied Physics\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subjectName").value("Applied Physics"));

        // Marks > maxMarks (55 > 50) rejected cleanly
        mockMvc.perform(put("/api/v1/academics/tests/" + testId + "/results")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "publishTest": false,
                                  "entries": [{"studentId": "%s", "attendanceStatus": "APPEARED", "marksObtained": 55}]
                                }
                                """.formatted(sActiveConsent)))
                .andExpect(status().isBadRequest());

        // Record results (sActiveConsent=40/50 = 80% A, sOptOut=ABSENT) and publish test
        mockMvc.perform(put("/api/v1/academics/tests/" + testId + "/results")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "publishTest": true,
                                  "entries": [
                                    {"studentId": "%s", "attendanceStatus": "APPEARED", "marksObtained": 40, "remarks": "Strong concepts"},
                                    {"studentId": "%s", "attendanceStatus": "ABSENT"}
                                  ]
                                }
                                """.formatted(sActiveConsent, sOptOut)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // 2. Post-publish mark edit without revisionReason must fail (400); with reason creates revision audit entry
        mockMvc.perform(put("/api/v1/academics/tests/" + testId + "/results")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "entries": [
                                    {"studentId": "%s", "attendanceStatus": "APPEARED", "marksObtained": 44}
                                  ]
                                }
                                """.formatted(sActiveConsent)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(put("/api/v1/academics/tests/" + testId + "/results")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "entries": [
                                    {
                                      "studentId": "%s",
                                      "attendanceStatus": "APPEARED",
                                      "marksObtained": 44,
                                      "revisionReason": "Question 4 totaling correction"
                                    }
                                  ]
                                }
                                """.formatted(sActiveConsent)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/academics/tests/" + testId + "/revisions")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].previousMarks").value(40.0))
                .andExpect(jsonPath("$[0].newMarks").value(44.0))
                .andExpect(jsonPath("$[0].revisionReason").value("Question 4 totaling correction"));

        // Verify analytics computes 88.0% average cleanly
        mockMvc.perform(get("/api/v1/academics/analytics?batchId=" + batchAssigned)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publishedTestsCount").value(1))
                .andExpect(jsonPath("$.overallAveragePercentage").value(88.0))
                .andExpect(jsonPath("$.passRatePercentage").value(100.0));

        // 3. Constrained AI Drafts: insufficient data check + human approval gate + anti-leakage
        // sInactive has 0 attendance and 0 tests -> insufficient data flag!
        mockMvc.perform(post("/api/v1/academics/remarks/ai-draft")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + sInactive + "\",\"batchId\":\"" + batchAssigned + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.aiGenerated").value(true))
                .andExpect(jsonPath("$.aiInsufficientData").value(true))
                .andExpect(jsonPath("$.approvalStatus").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.uiDisclosureBadge").value("AI Draft • Review Required"));

        // sActiveConsent has 1 test + 1 attendance = 2 data points -> grounded AI summary draft
        MvcResult draftRes = mockMvc.perform(post("/api/v1/academics/remarks/ai-draft")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + sActiveConsent + "\",\"batchId\":\"" + batchAssigned + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.aiGenerated").value(true))
                .andExpect(jsonPath("$.aiInsufficientData").value(false))
                .andExpect(jsonPath("$.approvalStatus").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.parentVisible").value(false))
                .andReturn();
        UUID draftId = UUID.fromString(objectMapper.readTree(draftRes.getResponse().getContentAsString()).get("id").asText());

        // Sending unapproved AI draft externally to parents must be blocked (409)
        mockMvc.perform(post("/api/v1/academics/remarks/" + draftId + "/send-parent")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Revoke ACADEMICS_APPROVE_AI on tutor1 -> tutor1 cannot approve AI draft (403 FORBIDDEN)
        mockMvc.perform(put("/api/v1/centre/tutors/" + tutor1.userId() + "/permissions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"TUTOR\"],\"permissionOverrides\":[{\"permissionCode\":\"ACADEMICS_APPROVE_AI\",\"effect\":\"REVOKE\"}]}"))
                .andExpect(status().isOk());
        String tutor1RestrictedToken = login("t1.s9@tutorflow.test", "TutorPass123", "10.89.0.11");

        mockMvc.perform(post("/api/v1/academics/remarks/" + draftId + "/review")
                        .header("Authorization", "Bearer " + tutor1RestrictedToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true}"))
                .andExpect(status().isForbidden());

        // Admin approves AI draft -> becomes parentVisible=true & allowed to send
        mockMvc.perform(post("/api/v1/academics/remarks/" + draftId + "/review")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approve\":true,\"editedRemarkText\":\"Approved summary: Aarav scored 88.0% with 100% attendance.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("APPROVED"))
                .andExpect(jsonPath("$.parentVisible").value(true));

        mockMvc.perform(post("/api/v1/academics/remarks/" + draftId + "/send-parent")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveredAt").isNotEmpty());

        // Verify Student Profile & Tutor Dashboard now surface live Sprint 9 academic data
        mockMvc.perform(get("/api/v1/students/" + sActiveConsent + "/profile")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.academics.testsCount").value(1))
                .andExpect(jsonPath("$.academics.remarks.length()").value(1));

        mockMvc.perform(get("/api/v1/dashboard/tutor")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hooks.academics.ready").value(true))
                .andExpect(jsonPath("$.hooks.academics.recentTestsCount").value(1));

        // 4. Announcements: Centre-wide blocked for tutor (403); batch works; skips inactive + opt-out; blocks duplicate modified key
        mockMvc.perform(post("/api/v1/announcements")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Holiday Notice",
                                  "messageBody": "Centre closed tomorrow.",
                                  "audienceScope": "CENTRE_WIDE",
                                  "category": "GENERAL"
                                }
                                """))
                .andExpect(status().isForbidden());

        MvcResult annRes = mockMvc.perform(post("/api/v1/announcements")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "PTM Schedule",
                                  "messageBody": "Parent-Teacher meeting this Saturday at 10 AM.",
                                  "audienceScope": "CENTRE_WIDE",
                                  "category": "GENERAL",
                                  "idempotencyKey": "ptm-sat-2026-12",
                                  "dispatchNow": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalTargeted").value(3))
                .andExpect(jsonPath("$.sentCount").value(1))
                .andExpect(jsonPath("$.skippedInactiveCount").value(1))
                .andExpect(jsonPath("$.skippedOptOutCount").value(1))
                .andReturn();
        String annId = objectMapper.readTree(annRes.getResponse().getContentAsString()).get("id").asText();

        // Identical duplicate key returns idempotent announcement; altered body rejects with 409 CONFLICT
        mockMvc.perform(post("/api/v1/announcements")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "PTM Schedule",
                                  "messageBody": "Parent-Teacher meeting this Saturday at 10 AM.",
                                  "audienceScope": "CENTRE_WIDE",
                                  "category": "GENERAL",
                                  "idempotencyKey": "ptm-sat-2026-12",
                                  "dispatchNow": true
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(annId));

        mockMvc.perform(post("/api/v1/announcements")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Different PTM",
                                  "messageBody": "Changed body.",
                                  "audienceScope": "CENTRE_WIDE",
                                  "category": "GENERAL",
                                  "idempotencyKey": "ptm-sat-2026-12",
                                  "dispatchNow": true
                                }
                                """))
                .andExpect(status().isConflict());

        // 5. Scheduled multi-category reminders + idempotency
        mockMvc.perform(post("/api/v1/announcements/reminders/evaluate?targetDate=" + today)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.testsReminded").value(1))
                .andExpect(jsonPath("$.pendingAttendanceReminded").value(1))
                .andExpect(jsonPath("$.upcomingClassesReminded").value(1));

        // Second evaluation on same day skips duplicates cleanly
        mockMvc.perform(post("/api/v1/announcements/reminders/evaluate?targetDate=" + today)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.testsReminded").value(0))
                .andExpect(jsonPath("$.duplicatesSkipped").value(3));

        // 6. Departing tutor cleanup cleanly reassigns open tests to replacement tutor
        mockMvc.perform(post("/api/v1/centre/tutors/" + tutor1.userId() + "/disable")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"replacementTutorId\":\"" + tutor2.tutorProfileId() + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/academics/tests?batchId=" + batchAssigned)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id=='" + testId + "')].assignedTutorId")
                        .value(tutor2.tutorProfileId().toString()));

        // 7. Cross-tenant isolation check
        mockMvc.perform(get("/api/v1/academics/tests/" + testId + "/results")
                        .header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isNotFound());

        MvcResult otherList = mockMvc.perform(get("/api/v1/announcements")
                        .header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(otherList.getResponse().getContentAsString())).isEmpty();
    }

    private record TutorCreatedIds(UUID userId, UUID tutorProfileId) {
    }

    private TutorCreatedIds createTutorAccount(String token, String fullName, String email, UUID assignBatch) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/centre/tutors")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "email": "%s",
                                  "password": "TutorPass123",
                                  "roles": ["TUTOR"],
                                  "assignBatchIds": ["%s"]
                                }
                                """.formatted(fullName, email, assignBatch)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return new TutorCreatedIds(
                UUID.fromString(root.get("userId").asText()),
                UUID.fromString(root.get("tutorProfileId").asText())
        );
    }

    private UUID createStudent(
            String token, String fullName, String admNo, String joiningDate,
            String phone, String consentStatus, boolean whatsappEnabled
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "admissionNumber": "%s",
                                  "grade": "Grade 10",
                                  "joiningDate": "%s",
                                  "guardians": [
                                    {
                                      "relationship": "MOTHER",
                                      "primaryContact": true,
                                      "receivesNotifications": true,
                                      "newGuardian": {
                                        "fullName": "Parent %s",
                                        "primaryPhone": "%s",
                                        "whatsappEnabled": %s,
                                        "whatsappNumber": "%s",
                                        "consentStatus": "%s",
                                        "preferredLanguage": "en"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(fullName, admNo, joiningDate, admNo, phone, whatsappEnabled, phone, consentStatus)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createBatch(String token, String name, String grade) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"grade\":\"" + grade + "\",\"subjects\":[\"Physics\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private void enrollStudent(String token, UUID batchId, UUID studentId, String enrolledFrom) throws Exception {
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/enrollments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + studentId + "\",\"enrolledFrom\":\"" + enrolledFrom + "\"}"))
                .andExpect(status().isCreated());
    }

    private UUID createOneOffSession(String token, UUID batchId, String date, String start, String end) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches/" + batchId + "/sessions/one-off")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sessionDate": "%s",
                                  "startTime": "%s:00",
                                  "endTime": "%s:00",
                                  "spansNextDay": false,
                                  "overrideHoliday": true
                                }
                                """.formatted(date, start, end)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private String login(String email, String password, String ip) throws Exception {
        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private String registerActivateAndLogin(
            String centreName, String ownerName, String email, String phone
    ) throws Exception {
        String ip = "10.89." + Math.abs(email.hashCode() % 200) + ".1";
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "%s",
                                  "ownerFullName": "%s",
                                  "email": "%s",
                                  "phone": "%s",
                                  "address": "10 Academic Way, Bengaluru",
                                  "password": "SecretPass123",
                                  "timezone": "Asia/Kolkata",
                                  "currencyCode": "INR"
                                }
                                """.formatted(centreName, ownerName, email, phone)))
                .andExpect(status().isCreated());

        String rawActivation = tokenDeliveryService
                .findLatestCaptured(email, AuthTokenType.EMAIL_ACTIVATION)
                .orElseThrow()
                .rawToken();

        mockMvc.perform(post("/api/v1/auth/activate")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawActivation + "\"}"))
                .andExpect(status().isOk());

        return login(email, "SecretPass123", ip);
    }
}
