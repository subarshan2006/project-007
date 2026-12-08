package com.tutorflow;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Sprint 3 integration tests verifying batches, empty/unassigned batches,
 * tutor & student schedule overlap prevention, capacity, mid-month enrollments & transfers,
 * deterministic session generation, holiday conflicts, historical schedule stability,
 * attended-session cancellation protection, reschedule collision, timezone boundaries, and tenant isolation.
 */
class Sprint3BatchTimetableIntegrationTest extends AbstractPostgresIntegrationTest {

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
    void enforcesBatchCapacityTransfersOverlapsMidMonthEligibilityAndTenantIsolation() throws Exception {
        String tokenA = registerActivateAndLogin(
                "Sprint3 Centre A", "Owner A", "s3.a@tutorflow.test", "+91 9812000001"
        );
        String tokenB = registerActivateAndLogin(
                "Sprint3 Centre B", "Owner B", "s3.b@tutorflow.test", "+91 9822000002"
        );

        UUID tutor1Id = createTutor(tokenA, "Prof. Arvind Rao");
        UUID tutor2Id = createTutor(tokenA, "Prof. Neha Verma");

        UUID student1Id = createStudent(tokenA, "Aarav One", "S3-001");
        UUID student2Id = createStudent(tokenA, "Diya Two", "S3-002");

        // 1. Empty batch with NO tutor assigned works cleanly
        UUID emptyUnassignedBatchId = createBatch(tokenA, "Open Study Group", "Grade 10", null, null);

        // 2. Batch A (capacity 1, Tutor 1, Mon 17:00-18:00), Batch B (Tutor 2, Tue 17:00-18:00), Batch C (Tutor 2, Mon 17:30-18:30)
        UUID batchAId = createBatch(tokenA, "Batch A Maths", "Grade 10", 1, tutor1Id);
        UUID batchBId = createBatch(tokenA, "Batch B Physics", "Grade 10", 10, tutor2Id);
        UUID batchCId = createBatch(tokenA, "Batch C Chem", "Grade 10", 10, tutor2Id);

        addSchedule(tokenA, batchAId, "MONDAY", "17:00", "18:00", false, "2026-12-01");
        addSchedule(tokenA, batchBId, "TUESDAY", "17:00", "18:00", false, "2026-12-01");
        addSchedule(tokenA, batchCId, "MONDAY", "17:30", "18:30", false, "2026-12-01");

        // Tutor schedule overlap: cannot reassign Batch C (Mon 17:30-18:30) to Tutor 1 (has Mon 17:00-18:00)
        mockMvc.perform(patch("/api/v1/batches/" + batchCId)
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignedTutorId\":\"" + tutor1Id + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("CONFLICT"));

        // Tutor schedule overlap when adding a new overlapping slot to another batch of Tutor 1
        UUID batchDId = createBatch(tokenA, "Batch D Extra", "Grade 10", 10, tutor1Id);
        mockMvc.perform(post("/api/v1/batches/" + batchDId + "/schedules")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "dayOfWeek": "MONDAY",
                                  "startTime": "17:30:00",
                                  "endTime": "18:30:00",
                                  "effectiveFrom": "2026-12-01"
                                }
                                """))
                .andExpect(status().isConflict());

        // 3. Enroll Student 1 into Batch A (fills capacity 1) and Batch B (multi-batch allowed)
        mockMvc.perform(post("/api/v1/batches/" + batchAId + "/enrollments")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + student1Id + "\",\"enrolledFrom\":\"2026-12-01\"}"))
                .andExpect(status().isCreated());

        // Student 2 blocked by Batch A capacity (1)
        mockMvc.perform(post("/api/v1/batches/" + batchAId + "/enrollments")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + student2Id + "\",\"enrolledFrom\":\"2026-12-01\"}"))
                .andExpect(status().isConflict());

        // Student 1 enrolled in Batch B (Tuesday, non-overlapping) -> allowed
        mockMvc.perform(post("/api/v1/batches/" + batchBId + "/enrollments")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + student1Id + "\",\"enrolledFrom\":\"2026-12-01\"}"))
                .andExpect(status().isCreated());

        // Student 1 blocked from simultaneous Batch C (Mon 17:30-18:30 overlaps Batch A Mon 17:00-18:00)
        mockMvc.perform(post("/api/v1/batches/" + batchCId + "/enrollments")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + student1Id + "\",\"enrolledFrom\":\"2026-12-01\"}"))
                .andExpect(status().isConflict());

        // Mid-month enrollment for Student 2 into Batch B effective 2026-12-15
        mockMvc.perform(post("/api/v1/batches/" + batchBId + "/enrollments")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"" + student2Id + "\",\"enrolledFrom\":\"2026-12-15\"}"))
                .andExpect(status().isCreated());

        // Student profile shows both active batch enrollments
        mockMvc.perform(get("/api/v1/students/" + student1Id + "/profile")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batches.items.length()").value(2));

        // 4. Generate sessions for Batch A & Batch B (2026-12-07 to 2026-12-22)
        MvcResult genARes = generateSessions(tokenA, batchAId, "2026-12-07", "2026-12-22");
        JsonNode genAJson = objectMapper.readTree(genARes.getResponse().getContentAsString());
        assertThat(genAJson.get("createdCount").asInt()).isEqualTo(3); // Dec 7, Dec 14, Dec 21
        UUID batchADec14Id = UUID.fromString(genAJson.get("sessions").get(1).get("id").asText());
        UUID batchADec21Id = UUID.fromString(genAJson.get("sessions").get(2).get("id").asText());

        MvcResult genBRes = generateSessions(tokenA, batchBId, "2026-12-07", "2026-12-22");
        JsonNode genBJson = objectMapper.readTree(genBRes.getResponse().getContentAsString());
        assertThat(genBJson.get("createdCount").asInt()).isEqualTo(3); // Dec 8, Dec 15, Dec 22
        UUID batchBDec08Id = UUID.fromString(genBJson.get("sessions").get(0).get("id").asText());
        UUID batchBDec15Id = UUID.fromString(genBJson.get("sessions").get(1).get("id").asText());

        // Mid-month joining eligibility: Dec 8 only has Student 1; Dec 15 has Student 1 & Student 2
        mockMvc.perform(get("/api/v1/class-sessions/" + batchBDec08Id + "/eligible-students")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].studentId").value(student1Id.toString()));

        mockMvc.perform(get("/api/v1/class-sessions/" + batchBDec15Id + "/eligible-students")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        // Empty batch session generation & eligible students returns []
        addSchedule(tokenA, emptyUnassignedBatchId, "WEDNESDAY", "15:00", "16:00", false, "2026-12-01");
        MvcResult emptyGen = generateSessions(tokenA, emptyUnassignedBatchId, "2026-12-07", "2026-12-10");
        UUID emptySessId = UUID.fromString(
                objectMapper.readTree(emptyGen.getResponse().getContentAsString())
                        .get("sessions").get(0).get("id").asText()
        );
        mockMvc.perform(get("/api/v1/class-sessions/" + emptySessId + "/eligible-students")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // 5. Batch Transfer with effective date: transfer Student 1 from Batch A to Batch C effective 2026-12-15
        mockMvc.perform(post("/api/v1/batches/" + batchAId + "/enrollments/" + student1Id + "/transfer")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetBatchId\":\"" + batchCId + "\",\"effectiveDate\":\"2026-12-15\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchId").value(batchCId.toString()))
                .andExpect(jsonPath("$.enrolledFrom").value("2026-12-15"));

        // On Dec 14 Student 1 is still eligible in Batch A; on Dec 21 Student 1 is NO LONGER eligible in Batch A
        mockMvc.perform(get("/api/v1/class-sessions/" + batchADec14Id + "/eligible-students")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get("/api/v1/class-sessions/" + batchADec21Id + "/eligible-students")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // 6. Strict cross-tenant isolation: Centre B gets 404 on Centre A's batches, schedules, sessions, tutors
        mockMvc.perform(get("/api/v1/batches/" + batchAId)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/batches/" + batchAId + "/sessions/generate")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromDate\":\"2026-12-07\",\"toDate\":\"2026-12-14\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/class-sessions/" + batchADec14Id)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
    }

    @Test
    void verifiesDeterministicGenerationHolidaysHistoricalStabilityAttendedCancellationRescheduleCollisionAndMidnight()
            throws Exception {
        String token = registerActivateAndLogin(
                "Timetable Lab", "Owner TT", "s3.tt@tutorflow.test", "+91 9833000003"
        );
        UUID tutorId = createTutor(token, "Dr. Kavita Iyer");
        UUID batchId = createBatch(token, "Late Night Physics", "Grade 12", 20, tutorId);
        UUID otherBatchId = createBatch(token, "Afternoon Chemistry", "Grade 12", 20, tutorId);

        // Schedule 1: Friday overnight 23:30 - 01:00 IST (timezone boundary / spans midnight)
        UUID schedId = addSchedule(token, batchId, "FRIDAY", "23:30", "01:00", true, "2026-12-01");
        addSchedule(token, otherBatchId, "SATURDAY", "14:00", "15:30", false, "2026-12-01");

        // Declare holiday BEFORE generating on 2026-12-18 (Friday)
        mockMvc.perform(post("/api/v1/holidays")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"holidayDate\":\"2026-12-18\",\"name\":\"Annual Day\"}"))
                .andExpect(status().isCreated());

        // Generate 2026-12-01 to 2026-12-26 -> Fridays are Dec 4, Dec 11, Dec 18 (holiday), Dec 25 -> 3 created, 1 skipped
        MvcResult gen1 = generateSessions(token, batchId, "2026-12-01", "2026-12-26");
        JsonNode gen1Json = objectMapper.readTree(gen1.getResponse().getContentAsString());
        assertThat(gen1Json.get("createdCount").asInt()).isEqualTo(3);
        assertThat(gen1Json.get("skippedHolidayCount").asInt()).isEqualTo(1);

        // Dec 11 IST 23:30 = 2026-12-11T18:00:00Z -> Dec 12 IST 01:00 = 2026-12-11T19:30:00Z
        JsonNode dec11Sess = gen1Json.get("sessions").get(1);
        assertThat(dec11Sess.get("sessionDate").asText()).isEqualTo("2026-12-11");
        assertThat(dec11Sess.get("startsAt").asText()).isEqualTo("2026-12-11T18:00:00Z");
        assertThat(dec11Sess.get("endsAt").asText()).isEqualTo("2026-12-11T19:30:00Z");

        UUID dec04SessionId = UUID.fromString(gen1Json.get("sessions").get(0).get("id").asText());
        String dec04OriginalStartsAt = gen1Json.get("sessions").get(0).get("startsAt").asText();
        UUID dec11SessionId = UUID.fromString(dec11Sess.get("id").asText());
        UUID dec25SessionId = UUID.fromString(gen1Json.get("sessions").get(2).get("id").asText());

        // Idempotent re-run creates 0 new sessions and recognizes 3 existing
        MvcResult gen2 = generateSessions(token, batchId, "2026-12-01", "2026-12-26");
        JsonNode gen2Json = objectMapper.readTree(gen2.getResponse().getContentAsString());
        assertThat(gen2Json.get("createdCount").asInt()).isZero();
        assertThat(gen2Json.get("alreadyExistingCount").asInt()).isEqualTo(3);

        // One-off session on holiday blocked unless overridden
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/sessions/one-off")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionDate\":\"2026-12-18\",\"startTime\":\"10:00:00\",\"endTime\":\"11:00:00\"}"))
                .andExpect(status().isConflict());

        // Mark Dec 04 session as having attendance -> cannot cancel, AND holiday on Dec 04 blocked!
        jdbcTemplate.update("UPDATE class_sessions SET has_attendance = TRUE WHERE id = ?", dec04SessionId);

        mockMvc.perform(post("/api/v1/class-sessions/" + dec04SessionId + "/cancel")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/holidays")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"holidayDate\":\"2026-12-04\",\"name\":\"Retroactive Holiday\"}"))
                .andExpect(status().isConflict());

        // Add holiday AFTER generation on Dec 25 (no attendance) -> automatically cancels Dec 25 session
        mockMvc.perform(post("/api/v1/holidays")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"holidayDate\":\"2026-12-25\",\"name\":\"Christmas\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cancelledSessionsCount").value(1));

        mockMvc.perform(get("/api/v1/class-sessions/" + dec25SessionId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Reschedule collision: generate Saturday Dec 12 14:00-15:30 for otherBatch (same tutor),
        // then try rescheduling Dec 11 session onto Dec 12 14:30-15:30 -> 409 CONFLICT
        generateSessions(token, otherBatchId, "2026-12-12", "2026-12-12");

        mockMvc.perform(post("/api/v1/class-sessions/" + dec11SessionId + "/reschedule")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newDate\":\"2026-12-12\",\"newStartTime\":\"14:30:00\",\"newEndTime\":\"15:30:00\"}"))
                .andExpect(status().isConflict());

        // Valid reschedule onto Dec 13 10:00-11:30 succeeds & keeps Dec 11 as RESCHEDULED
        mockMvc.perform(post("/api/v1/class-sessions/" + dec11SessionId + "/reschedule")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newDate\":\"2026-12-13\",\"newStartTime\":\"10:00:00\",\"newEndTime\":\"11:30:00\",\"room\":\"Lab 2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessionDate").value("2026-12-13"))
                .andExpect(jsonPath("$.sessionType").value("RESCHEDULED_REPLACEMENT"))
                .andExpect(jsonPath("$.rescheduledFromSessionId").value(dec11SessionId.toString()));

        // Edit recurring schedule after generation (regenerateFuture = true) -> Dec 04 historical session stays intact!
        mockMvc.perform(patch("/api/v1/schedules/" + schedId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "dayOfWeek": "FRIDAY",
                                  "startTime": "19:00:00",
                                  "endTime": "20:30:00",
                                  "spansNextDay": false,
                                  "regenerateFuture": true
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/class-sessions/" + dec04SessionId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startsAt").value(dec04OriginalStartsAt));
    }

    private UUID createTutor(String token, String fullName) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/tutors")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"" + fullName + "\",\"subjects\":[\"Mathematics\",\"Physics\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createStudent(String token, String fullName, String admNo) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "admissionNumber": "%s",
                                  "grade": "Grade 10",
                                  "subjects": ["Mathematics", "Physics"],
                                  "joiningDate": "2026-11-01"
                                }
                                """.formatted(fullName, admNo)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createBatch(String token, String name, String grade, Integer capacity, UUID tutorId) throws Exception {
        String capJson = capacity != null ? String.valueOf(capacity) : "null";
        String tutorJson = tutorId != null ? "\"" + tutorId + "\"" : "null";
        MvcResult res = mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "grade": "%s",
                                  "subjects": ["Mathematics"],
                                  "capacity": %s,
                                  "assignedTutorId": %s,
                                  "defaultRoom": "Room 101"
                                }
                                """.formatted(name, grade, capJson, tutorJson)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID addSchedule(
            String token,
            UUID batchId,
            String dayOfWeek,
            String startTime,
            String endTime,
            boolean spansNextDay,
            String effectiveFrom
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches/" + batchId + "/schedules")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "dayOfWeek": "%s",
                                  "startTime": "%s:00",
                                  "endTime": "%s:00",
                                  "spansNextDay": %s,
                                  "effectiveFrom": "%s"
                                }
                                """.formatted(dayOfWeek, startTime, endTime, spansNextDay, effectiveFrom)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private MvcResult generateSessions(String token, UUID batchId, String from, String to) throws Exception {
        return mockMvc.perform(post("/api/v1/batches/" + batchId + "/sessions/generate")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fromDate\":\"" + from + "\",\"toDate\":\"" + to + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private String registerActivateAndLogin(
            String centreName,
            String ownerName,
            String email,
            String phone
    ) throws Exception {
        String ip = "10.77." + Math.abs(email.hashCode() % 200) + ".1";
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

        return objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
