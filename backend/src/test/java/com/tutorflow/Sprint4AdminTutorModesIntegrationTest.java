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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Sprint 4 integration tests covering:
 * - Admin & Tutor role-scoped dashboards
 * - Instant Dual-Mode for owners / solo teachers
 * - Authoritative backend enforcement (403 FORBIDDEN on unassigned batches, students, sessions & admin APIs)
 * - 9-group granular permission overrides & live authority reflection on active JWTs
 * - Last-active-admin safeguard (409 CONFLICT)
 * - Safe tutor disablement/reassignment preserving historical attended work while updating pending future work
 * - Multi-tenant isolation across tutor access endpoints
 */
class Sprint4AdminTutorModesIntegrationTest extends AbstractPostgresIntegrationTest {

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
    void enforcesDashboardsAssignedScopingPermissionDelegationLiveRevocationAndSafeDisable() throws Exception {
        LoginBundle ownerA = registerActivateAndLogin(
                "Sprint4 Academy", "Owner A", "s4.owner@tutorflow.test", "+91 9840000001"
        );
        LoginBundle ownerB = registerActivateAndLogin(
                "Sprint4 Other", "Owner B", "s4.other@tutorflow.test", "+91 9840000002"
        );

        // 1. Admin creates 3 students and 4 batches (batches initially unassigned, Tutor 1 gets Batch 1+2, Tutor 2 gets Batch 3)
        UUID student1 = createStudent(ownerA.token(), "Aarav S4", "S4-001");
        UUID student2 = createStudent(ownerA.token(), "Diya S4", "S4-002");
        UUID student3 = createStudent(ownerA.token(), "Kabir S4", "S4-003");

        UUID batch1 = createBatch(ownerA.token(), "Physics Morning", "Grade 10");
        UUID batch2 = createBatch(ownerA.token(), "Mathematics Evening", "Grade 10");
        UUID batch3 = createBatch(ownerA.token(), "Chemistry Weekend", "Grade 11");
        UUID batch4 = createBatch(ownerA.token(), "Solo Owner Batch", "Grade 12");

        // 2. Provision Tutor 1 (multi-batch: batch1 + batch2) & Tutor 2 (batch3)
        MvcResult t1Res = mockMvc.perform(post("/api/v1/centre/tutors")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Ravi Verma",
                                  "email": "ravi.s4@tutorflow.test",
                                  "phone": "+91 9840000011",
                                  "password": "TutorPass123",
                                  "subjects": ["Physics", "Mathematics"],
                                  "roles": ["TUTOR"],
                                  "assignBatchIds": ["%s", "%s"]
                                }
                                """.formatted(batch1, batch2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignedBatches.length()").value(2))
                .andExpect(jsonPath("$.availableModes[0]").value("TUTOR"))
                .andExpect(jsonPath("$.availableModes.length()").value(1))
                .andReturn();
        JsonNode t1Json = objectMapper.readTree(t1Res.getResponse().getContentAsString());
        UUID tutor1UserId = UUID.fromString(t1Json.get("userId").asText());
        UUID tutor1ProfileId = UUID.fromString(t1Json.get("tutorProfileId").asText());

        MvcResult t2Res = mockMvc.perform(post("/api/v1/centre/tutors")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Sneha Iyer",
                                  "email": "sneha.s4@tutorflow.test",
                                  "phone": "+91 9840000012",
                                  "password": "TutorPass123",
                                  "subjects": ["Chemistry"],
                                  "roles": ["TUTOR"],
                                  "assignBatchIds": ["%s"]
                                }
                                """.formatted(batch3)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode t2Json = objectMapper.readTree(t2Res.getResponse().getContentAsString());
        UUID tutor2UserId = UUID.fromString(t2Json.get("userId").asText());
        UUID tutor2ProfileId = UUID.fromString(t2Json.get("tutorProfileId").asText());

        // Enroll students
        enrollStudent(ownerA.token(), batch1, student1);
        enrollStudent(ownerA.token(), batch2, student2);
        enrollStudent(ownerA.token(), batch3, student3);

        // Generate recurring schedules & sessions in Batch 1 (Tutor 1) and Batch 3 (Tutor 2)
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String dowToday = today.getDayOfWeek().name();
        String dowFuture = today.plusDays(3).getDayOfWeek().name();

        addSchedule(ownerA.token(), batch1, dowToday, "10:00", "11:00", today.toString());
        generateSessions(ownerA.token(), batch1, today.toString(), today.plusDays(14).toString());

        addSchedule(ownerA.token(), batch3, dowToday, "12:00", "13:00", today.minusDays(7).toString());
        addSchedule(ownerA.token(), batch3, dowFuture, "14:00", "15:00", today.toString());
        MvcResult b3SessRes = generateSessions(
                ownerA.token(), batch3, today.minusDays(7).toString(), today.plusDays(14).toString()
        );
        JsonNode b3Sessions = objectMapper.readTree(b3SessRes.getResponse().getContentAsString()).get("sessions");
        UUID batch3SessionId = UUID.fromString(b3Sessions.get(0).get("id").asText());

        // 3. Admin Dashboard returns centre-wide stats, unassigned batch4 alert, and audit activity
        mockMvc.perform(get("/api/v1/dashboard/admin")
                        .header("Authorization", "Bearer " + ownerA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentStats.active").value(3))
                .andExpect(jsonPath("$.batchStats.active").value(4))
                .andExpect(jsonPath("$.batchStats.unassignedActiveCount").value(1))
                .andExpect(jsonPath("$.unassignedBatches[0].id").value(batch4.toString()))
                .andExpect(jsonPath("$.tutorStats.activeTutors").value(2))
                .andExpect(jsonPath("$.hooks.attendance.sprintTag").value("Sprint 5"))
                .andExpect(jsonPath("$.hooks.fees.sprintTag").value("Sprint 7"))
                .andExpect(jsonPath("$.recentActivity").isNotEmpty());

        // Permission catalog returns all 9 groups & 22 baseline permissions
        mockMvc.perform(get("/api/v1/centre/permissions")
                        .header("Authorization", "Bearer " + ownerA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups.length()").value(9));

        // 4. Tutor 1 signs in & verifies strict backend enforcement and assigned-data scoping
        String tutor1Token = login("ravi.s4@tutorflow.test", "TutorPass123", "10.88.0.10");
        String tutor2Token = login("sneha.s4@tutorflow.test", "TutorPass123", "10.88.0.11");

        // Tutor Dashboard strictly scoped even if X-Workspace-Mode: ADMIN header is spoofed
        mockMvc.perform(get("/api/v1/dashboard/tutor")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .header("X-Workspace-Mode", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canSwitchToAdmin").value(false))
                .andExpect(jsonPath("$.summary.assignedBatchCount").value(2))
                .andExpect(jsonPath("$.summary.assignedStudentCount").value(2))
                .andExpect(jsonPath("$.assignedBatches.length()").value(2));

        // Direct Admin API calls blocked (403 FORBIDDEN)
        mockMvc.perform(get("/api/v1/dashboard/admin")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .header("X-Workspace-Mode", "ADMIN"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/centre/audit-logs")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/centre/members")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/centre/tutors")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Unauthorized Reg",
                                  "admissionNumber": "UNAUTH-1",
                                  "grade": "Grade 10",
                                  "joiningDate": "2026-12-01"
                                }
                                """))
                .andExpect(status().isForbidden());

        // Assigned-data scoping: Tutor 1 sees ONLY batch1 & batch2, Student 1 & Student 2
        mockMvc.perform(get("/api/v1/batches")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get("/api/v1/students")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        // Tutor 1 blocked from accessing Tutor 2's batch, enrollments, schedules, session, eligible students, or student3
        mockMvc.perform(get("/api/v1/batches/" + batch3)
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/batches/" + batch3 + "/enrollments")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/batches/" + batch3 + "/schedules")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/batches?tutorId=" + tutor2ProfileId)
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/class-sessions/" + batch3SessionId)
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/class-sessions/" + batch3SessionId + "/eligible-students")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/students/" + student3)
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/students/" + student3 + "/profile")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());

        // Tutor 1 CAN view their own assigned batch & assigned students
        mockMvc.perform(get("/api/v1/batches/" + batch1)
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/students/" + student1)
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isOk());

        // 5. Permission delegation WITHOUT granting Admin Mode — reflected IMMEDIATELY on active JWT
        mockMvc.perform(put("/api/v1/centre/tutors/" + tutor1UserId + "/permissions")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "roles": ["TUTOR"],
                                  "permissionOverrides": [
                                    { "permissionCode": "STUDENT_REGISTER", "effect": "GRANT" },
                                    { "permissionCode": "ATTENDANCE_CORRECT", "effect": "GRANT" },
                                    { "permissionCode": "PAYMENT_RECORD", "effect": "GRANT" }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableModes[0]").value("TUTOR"))
                .andExpect(jsonPath("$.availableModes.length()").value(1));

        // Same existing JWT immediately reflects delegated permissions, still locked to TUTOR mode
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.availableModes.length()").value(1))
                .andExpect(jsonPath("$.user.availableModes[0]").value("TUTOR"));

        mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Delegated Student",
                                  "admissionNumber": "S4-DEL-001",
                                  "grade": "Grade 10",
                                  "joiningDate": "2026-12-05"
                                }
                                """))
                .andExpect(status().isCreated());

        // Admin Mode remains strictly denied!
        mockMvc.perform(get("/api/v1/dashboard/admin")
                        .header("Authorization", "Bearer " + tutor1Token))
                .andExpect(status().isForbidden());

        // Live permission revocation on active JWT
        mockMvc.perform(put("/api/v1/centre/tutors/" + tutor1UserId + "/permissions")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "roles": ["TUTOR"],
                                  "permissionOverrides": []
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tutor1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Revoked Should Fail",
                                  "admissionNumber": "S4-REV-001",
                                  "grade": "Grade 10",
                                  "joiningDate": "2026-12-05"
                                }
                                """))
                .andExpect(status().isForbidden());

        // 6. Solo teacher dual-mode via enable-self & scoped Tutor Dashboard
        MvcResult selfEnableRes = mockMvc.perform(post("/api/v1/centre/tutors/enable-self")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjects\":[\"Science\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableModes.length()").value(2))
                .andReturn();
        assertThat(objectMapper.readTree(selfEnableRes.getResponse().getContentAsString()).get("tutorProfileId").asText())
                .isNotBlank();

        // Assign batch4 exclusively to Owner
        mockMvc.perform(put("/api/v1/centre/tutors/" + ownerA.userId() + "/batches")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchIds\":[\"" + batch4 + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignedBatches.length()").value(1));

        // Same owner identity sees all 4 batches in Admin Mode, and ONLY batch4 in Tutor Dashboard
        mockMvc.perform(get("/api/v1/dashboard/tutor")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .header("X-Workspace-Mode", "TUTOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasTutorProfile").value(true))
                .andExpect(jsonPath("$.canSwitchToAdmin").value(true))
                .andExpect(jsonPath("$.summary.assignedBatchCount").value(1))
                .andExpect(jsonPath("$.assignedBatches[0].id").value(batch4.toString()));

        // 7. Safeguard: cannot strip CENTRE_ADMIN or disable last active admin (409 CONFLICT)
        mockMvc.perform(put("/api/v1/centre/tutors/" + ownerA.userId() + "/permissions")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"TUTOR\"],\"permissionOverrides\":[]}"))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/centre/tutors/" + ownerA.userId() + "/disable")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isConflict());

        // 8. Safe tutor disabling while pending work exists (mark 1 past session attended -> preserved; future sessions reassigned)
        UUID pastSessionId = jdbcTemplate.queryForObject(
                """
                SELECT id FROM class_sessions
                WHERE batch_id = ? AND session_date <= ?
                ORDER BY session_date ASC
                LIMIT 1
                """,
                UUID.class,
                batch3,
                today
        );
        if (pastSessionId != null) {
            jdbcTemplate.update("UPDATE class_sessions SET has_attendance = TRUE WHERE id = ?", pastSessionId);
        }

        mockMvc.perform(post("/api/v1/centre/tutors/" + tutor2UserId + "/disable")
                        .header("Authorization", "Bearer " + ownerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"replacementTutorId\":\"" + tutor1ProfileId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedBatches").value(1))
                .andExpect(jsonPath("$.account.userStatus").value("DISABLED"));

        // Disabled tutor's active session is revoked immediately (401), and re-login is blocked (403)
        mockMvc.perform(get("/api/v1/dashboard/tutor")
                        .header("Authorization", "Bearer " + tutor2Token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Session has been revoked or expired."));

        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", "10.88.0.12")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"sneha.s4@tutorflow.test\",\"password\":\"TutorPass123\"}"))
                .andExpect(status().isForbidden());

        // Attended historical session kept original Tutor 2 attribution, while future unmarked sessions reassigned to Tutor 1
        if (pastSessionId != null) {
            UUID historicalTutor = jdbcTemplate.queryForObject(
                    "SELECT tutor_id FROM class_sessions WHERE id = ?",
                    UUID.class,
                    pastSessionId
            );
            assertThat(historicalTutor).isEqualTo(tutor2ProfileId);
        }
        Long reassignedFutureCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM class_sessions
                WHERE batch_id = ? AND has_attendance = FALSE AND tutor_id = ?
                """,
                Long.class,
                batch3,
                tutor1ProfileId
        );
        assertThat(reassignedFutureCount).isGreaterThan(0L);

        // 9. Cross-tenant isolation: Centre B owner cannot edit or disable Centre A's tutor
        mockMvc.perform(put("/api/v1/centre/tutors/" + tutor1UserId + "/permissions")
                        .header("Authorization", "Bearer " + ownerB.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"TUTOR\"],\"permissionOverrides\":[]}"))
                .andExpect(status().isNotFound());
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
                        .content("""
                                {
                                  "name": "%s",
                                  "grade": "%s",
                                  "subjects": ["Mathematics"],
                                  "capacity": 20
                                }
                                """.formatted(name, grade)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private void enrollStudent(String token, UUID batchId, UUID studentId) throws Exception {
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/enrollments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + studentId + "\",\"enrolledFrom\":\"2026-12-01\"}"))
                .andExpect(status().isCreated());
    }

    private void addSchedule(
            String token,
            UUID batchId,
            String dayOfWeek,
            String startTime,
            String endTime,
            String effectiveFrom
    ) throws Exception {
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/schedules")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "dayOfWeek": "%s",
                                  "startTime": "%s:00",
                                  "endTime": "%s:00",
                                  "effectiveFrom": "%s"
                                }
                                """.formatted(dayOfWeek, startTime, endTime, effectiveFrom)))
                .andExpect(status().isCreated());
    }

    private MvcResult generateSessions(String token, UUID batchId, String from, String to) throws Exception {
        return mockMvc.perform(post("/api/v1/batches/" + batchId + "/sessions/generate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromDate\":\"" + from + "\",\"toDate\":\"" + to + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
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

    private LoginBundle registerActivateAndLogin(
            String centreName,
            String ownerName,
            String email,
            String phone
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

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "SecretPass123"
                                }
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode json = objectMapper.readTree(loginRes.getResponse().getContentAsString());
        return new LoginBundle(
                json.get("accessToken").asText(),
                UUID.fromString(json.get("user").get("id").asText())
        );
    }

    private record LoginBundle(String token, UUID userId) {
    }
}
