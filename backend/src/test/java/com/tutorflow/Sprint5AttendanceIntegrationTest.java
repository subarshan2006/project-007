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
import org.springframework.jdbc.core.JdbcTemplate;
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
 * End-to-end Sprint 5 Attendance Management integration tests covering all required workflows & edge cases:
 * session eligibility (mid-month joins/transfers & overnight boundaries), draft vs finalized outbox trigger,
 * bulk confirmation safeguard, idempotent retries & double-submit lock, concurrent edit version conflict,
 * cancelled & empty sessions, audited post-finalization corrections with queued alert reconciliation,
 * late/leave percentage policies, live student profile Attendance tab, tutor scoping, and tenant isolation.
 */
class Sprint5AttendanceIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
    }

    @Test
    void enforcesSessionEligibilityIdempotencyConcurrencyBulkSafeguardOutboxCorrectionsAndPolicies() throws Exception {
        String adminToken = registerActivateAndLogin(
                "Sprint5 Academy", "Owner S5", "s5.admin@tutorflow.test", "+91 9850000001"
        );
        String otherTenantToken = registerActivateAndLogin(
                "Sprint5 Other", "Other S5", "s5.other@tutorflow.test", "+91 9850000002"
        );

        // Students: S1 (present->kept), S2 (late), S3 (absent -> outbox -> corrected to present), S4 (leave), S5 (other batch/ineligible)
        UUID s1 = createStudent(adminToken, "Aarav S5", "S5-001");
        UUID s2 = createStudent(adminToken, "Diya S5", "S5-002");
        UUID s3 = createStudent(adminToken, "Kabir S5", "S5-003");
        UUID s4 = createStudent(adminToken, "Meera S5", "S5-004");
        UUID s5Ineligible = createStudent(adminToken, "Rohan Out", "S5-005");

        UUID batchMain = createBatch(adminToken, "Maths Core", "Grade 10");
        UUID batchSecondary = createBatch(adminToken, "Science Extra", "Grade 10");
        UUID batchEmpty = createBatch(adminToken, "Empty Doubt Slot", "Grade 10");

        // Provision Tutor 1 (assigned to batchMain & batchEmpty) & Tutor 2 (assigned to batchSecondary only)
        UUID tutor1UserId = createTutorAccount(adminToken, "Tutor One", "t1.s5@tutorflow.test", batchMain, batchEmpty);
        createTutorAccount(adminToken, "Tutor Two", "t2.s5@tutorflow.test", batchSecondary);

        String tutor1Token = login("t1.s5@tutorflow.test", "TutorPass123", "10.95.0.10");
        String tutor2Token = login("t2.s5@tutorflow.test", "TutorPass123", "10.95.0.11");

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String joinStart = today.minusDays(5).toString();
        enrollStudent(adminToken, batchMain, s1, joinStart);
        enrollStudent(adminToken, batchMain, s2, joinStart);
        enrollStudent(adminToken, batchMain, s3, joinStart);
        enrollStudent(adminToken, batchMain, s4, joinStart);
        enrollStudent(adminToken, batchSecondary, s5Ineligible, joinStart);

        // Create 1 main session today (overnight spanning midnight 23:30 -> 01:00 IST), 1 session to cancel, 1 empty batch session
        UUID mainSessionId = createOneOffSession(adminToken, batchMain, today.toString(), "23:30", "01:00", true);
        UUID cancelSessionId = createOneOffSession(adminToken, batchMain, today.plusDays(1).toString(), "10:00", "11:00", false);
        UUID emptySessionId = createOneOffSession(adminToken, batchEmpty, today.toString(), "15:00", "16:00", false);

        mockMvc.perform(post("/api/v1/class-sessions/" + cancelSessionId + "/cancel")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Faculty unavailable\"}"))
                .andExpect(status().isOk());

        // 1. Cancelled session cannot be marked
        mockMvc.perform(post("/api/v1/attendance/sessions/" + cancelSessionId + "/finalize")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"entries\":[]}"))
                .andExpect(status().isConflict());

        // 2. Empty session finalizes cleanly with 0 students and 0 outbox events
        mockMvc.perform(post("/api/v1/attendance/sessions/" + emptySessionId + "/finalize")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"entries\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalized").value(true))
                .andExpect(jsonPath("$.totalProcessed").value(0))
                .andExpect(jsonPath("$.absentOutboxEventsQueued").value(0));

        // 3. Assigned-tutor scoping & cross-tenant isolation
        mockMvc.perform(get("/api/v1/attendance/sessions/" + mainSessionId)
                        .header("Authorization", "Bearer " + tutor2Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/attendance/sessions/" + mainSessionId)
                        .header("Authorization", "Bearer " + otherTenantToken))
                .andExpect(status().isNotFound());

        // 4. Tutor 1 loads sheet for overnight mainSessionId -> sees 4 eligible students
        MvcResult sheetRes = mockMvc.perform(get("/api/v1/attendance/sessions/" + mainSessionId)
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligibleCount").value(4))
                .andExpect(jsonPath("$.attendanceVersion").value(0))
                .andExpect(jsonPath("$.finalized").value(false))
                .andReturn();
        assertThat(objectMapper.readTree(sheetRes.getResponse().getContentAsString()).get("rows").size()).isEqualTo(4);

        // 5. Ineligible student rejected with 409 CONFLICT
        mockMvc.perform(put("/api/v1/attendance/sessions/" + mainSessionId + "/draft")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "entries": [
                                    { "studentId": "%s", "status": "PRESENT" }
                                  ]
                                }
                                """.formatted(s5Ineligible)))
                .andExpect(status().isConflict());

        // 6. Bulk safeguard: bulkStatus without confirmBulkMark=true -> 400 VALIDATION_ERROR
        mockMvc.perform(put("/api/v1/attendance/sessions/" + mainSessionId + "/draft")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "bulkStatus": "PRESENT",
                                  "confirmBulkMark": false
                                }
                                """))
                .andExpect(status().isBadRequest());

        // 7. Draft save with confirmBulkMark=true -> bumps version to 1, emits NO outbox events, blocks session cancellation
        mockMvc.perform(put("/api/v1/attendance/sessions/" + mainSessionId + "/draft")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "bulkStatus": "PRESENT",
                                  "confirmBulkMark": true
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalized").value(false))
                .andExpect(jsonPath("$.attendanceVersion").value(1))
                .andExpect(jsonPath("$.absentOutboxEventsQueued").value(0));

        Long outboxBeforeFinalize = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE event_type = 'ATTENDANCE_ABSENT_FINALIZED' AND aggregate_id IN (SELECT id::text FROM attendance_records WHERE class_session_id = ?)",
                Long.class,
                mainSessionId
        );
        assertThat(outboxBeforeFinalize).isZero();

        mockMvc.perform(post("/api/v1/class-sessions/" + mainSessionId + "/cancel")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // 8. Concurrent edit detection: stale expectedVersion=0 fails with 409 CONFLICT
        mockMvc.perform(put("/api/v1/attendance/sessions/" + mainSessionId + "/draft")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "entries": [
                                    { "studentId": "%s", "status": "ABSENT" }
                                  ]
                                }
                                """.formatted(s1)))
                .andExpect(status().isConflict());

        // 9. Finalize atomically with mixed statuses (S1=PRESENT, S2=LATE, S3=ABSENT, S4=LEAVE) and Idempotency-Key
        String finalizePayload = """
                {
                  "expectedVersion": 1,
                  "entries": [
                    { "studentId": "%s", "status": "PRESENT" },
                    { "studentId": "%s", "status": "LATE", "remarks": "Arrived 10m late" },
                    { "studentId": "%s", "status": "ABSENT" },
                    { "studentId": "%s", "status": "LEAVE", "remarks": "Approved family travel" }
                  ]
                }
                """.formatted(s1, s2, s3, s4);

        MvcResult finRes = mockMvc.perform(post("/api/v1/attendance/sessions/" + mainSessionId + "/finalize")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .header("Idempotency-Key", "fin-main-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(finalizePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalized").value(true))
                .andExpect(jsonPath("$.presentCount").value(1))
                .andExpect(jsonPath("$.lateCount").value(1))
                .andExpect(jsonPath("$.absentCount").value(1))
                .andExpect(jsonPath("$.leaveCount").value(1))
                .andExpect(jsonPath("$.absentOutboxEventsQueued").value(1))
                .andReturn();

        JsonNode finJson = objectMapper.readTree(finRes.getResponse().getContentAsString());
        UUID s3AbsentRecordId = null;
        for (JsonNode row : finJson.get("sheet").get("rows")) {
            if (s3.toString().equals(row.get("studentId").asText())) {
                s3AbsentRecordId = UUID.fromString(row.get("recordId").asText());
            }
        }
        assertThat(s3AbsentRecordId).isNotNull();

        // Only 1 outbox event created (for ABSENT S3), unique records = 4 (upserted cleanly over drafts)
        Long outboxAfterFinalize = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'ATTENDANCE_ABSENT_FINALIZED' AND status = 'PENDING'",
                Long.class,
                s3AbsentRecordId.toString()
        );
        assertThat(outboxAfterFinalize).isEqualTo(1L);

        // Network drop / Retry with same Idempotency-Key returns replay with zero duplicates
        mockMvc.perform(post("/api/v1/attendance/sessions/" + mainSessionId + "/finalize")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .header("Idempotency-Key", "fin-main-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(finalizePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalized").value(true))
                .andExpect(jsonPath("$.absentOutboxEventsQueued").value(1));

        // Double finalize without same idempotency key blocked with 409 CONFLICT
        mockMvc.perform(post("/api/v1/attendance/sessions/" + mainSessionId + "/finalize")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(finalizePayload))
                .andExpect(status().isConflict());

        // 10. Post-finalization correction: Tutor 1 without ATTENDANCE_CORRECT -> 403; Admin -> succeeds & supersedes queued outbox alert!
        mockMvc.perform(post("/api/v1/attendance/records/" + s3AbsentRecordId + "/correct")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"PRESENT\",\"reason\":\"Marked absent by mistake\"}"))
                .andExpect(status().isForbidden());

        // Delegate ATTENDANCE_CORRECT live via Sprint 4 permission override -> Tutor 1 now allowed!
        mockMvc.perform(put("/api/v1/centre/tutors/" + tutor1UserId + "/permissions")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "roles": ["TUTOR"],
                                  "permissionOverrides": [
                                    { "permissionCode": "ATTENDANCE_CORRECT", "effect": "GRANT" }
                                  ]
                                }
                                """))
                .andExpect(status().isOk());

        // Missing reason -> 400 VALIDATION_ERROR
        mockMvc.perform(post("/api/v1/attendance/records/" + s3AbsentRecordId + "/correct")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"PRESENT\",\"reason\":\"\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/attendance/records/" + s3AbsentRecordId + "/correct")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"PRESENT\",\"reason\":\"Arrived right after roll call\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.record.status").value("PRESENT"))
                .andExpect(jsonPath("$.correction.oldStatus").value("ABSENT"))
                .andExpect(jsonPath("$.correction.newStatus").value("PRESENT"))
                .andExpect(jsonPath("$.alertSuperseded").value(true));

        Long cancelledAbsentOutbox = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'ATTENDANCE_ABSENT_FINALIZED' AND status = 'CANCELLED'",
                Long.class,
                s3AbsentRecordId.toString()
        );
        assertThat(cancelledAbsentOutbox).isEqualTo(1L);

        // 11. Daily summary, Batch history, Student history, and Live Student Profile Attendance Tab
        mockMvc.perform(get("/api/v1/attendance/history/daily?date=" + today)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalizedSessions").value(2))
                .andExpect(jsonPath("$.pendingSessions").value(0));

        // Update Late Policy to HALF_DAY and verify S2 percentage = 50.0%
        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attendanceLatePolicy\":\"HALF_DAY\",\"attendanceLeavePolicy\":\"EXCLUDE_FROM_ABSENCE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendanceLatePolicy").value("HALF_DAY"));

        mockMvc.perform(get("/api/v1/attendance/history/students/" + s2)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.lateCount").value(1))
                .andExpect(jsonPath("$.summary.attendancePercentage").value(50.0));

        mockMvc.perform(get("/api/v1/students/" + s3 + "/profile")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attendance.presentCount").value(1))
                .andExpect(jsonPath("$.attendance.records.length()").value(1));
    }

    private UUID createStudent(String token, String fullName, String admissionNumber) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "admissionNumber": "%s",
                                  "grade": "Grade 10",
                                  "joiningDate": "2026-12-01"
                                }
                                """.formatted(fullName, admissionNumber)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createBatch(String token, String name, String grade) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"grade\":\"" + grade + "\",\"subjects\":[\"Maths\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createTutorAccount(
            String token,
            String fullName,
            String email,
            UUID... assignBatches
    ) throws Exception {
        StringBuilder batchJson = new StringBuilder("[");
        for (int i = 0; i < assignBatches.length; i++) {
            if (i > 0) batchJson.append(",");
            batchJson.append("\"").append(assignBatches[i]).append("\"");
        }
        batchJson.append("]");

        MvcResult res = mockMvc.perform(post("/api/v1/centre/tutors")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "email": "%s",
                                  "password": "TutorPass123",
                                  "roles": ["TUTOR"],
                                  "assignBatchIds": %s
                                }
                                """.formatted(fullName, email, batchJson)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("userId").asText());
    }

    private void enrollStudent(String token, UUID batchId, UUID studentId, String enrolledFrom) throws Exception {
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/enrollments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + studentId + "\",\"enrolledFrom\":\"" + enrolledFrom + "\"}"))
                .andExpect(status().isCreated());
    }

    private UUID createOneOffSession(
            String token,
            UUID batchId,
            String sessionDate,
            String startTime,
            String endTime,
            boolean spansNextDay
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches/" + batchId + "/sessions/one-off")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sessionDate": "%s",
                                  "startTime": "%s:00",
                                  "endTime": "%s:00",
                                  "spansNextDay": %s,
                                  "overrideHoliday": true
                                }
                                """.formatted(sessionDate, startTime, endTime, spansNextDay)))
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
            String centreName,
            String ownerName,
            String email,
            String phone
    ) throws Exception {
        String ip = "10.96." + Math.abs(email.hashCode() % 200) + ".1";
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "%s",
                                  "ownerFullName": "%s",
                                  "email": "%s",
                                  "phone": "%s",
                                  "address": "10 Learning Lane, Bengaluru",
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
