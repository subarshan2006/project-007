package com.tutorflow;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.academic.service.AcademicScheduler;
import com.tutorflow.fee.service.FeeScheduler;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import com.tutorflow.notification.service.WhatsAppGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 13 integration tests covering scheduled announcement dispatch (due vs future + post-schedule
 * deactivation skip), automated FeeScheduler & AcademicScheduler sweeps with background_job_logs,
 * and genuine multi-category reminder evaluation without fake SENT pending-attendance rows.
 */
class Sprint13SchedulersAndRemindersIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private FeeScheduler feeScheduler;

    @Autowired
    private AcademicScheduler academicScheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private WhatsAppGateway whatsAppGateway;

    private AtomicInteger msgSeq;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
        reset(whatsAppGateway);
        msgSeq = new AtomicInteger(1);
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.s13." + msgSeq.getAndIncrement())
        );
    }

    @Test
    void dispatchesDueScheduledAnnouncementsRunsAutomatedSchedulersAndAvoidsFakeSentRows() throws Exception {
        String adminToken = registerActivateAndLogin(
                "Sprint13 Academy", "Owner S13", "s13.admin@tutorflow.test", "+91 9813000001"
        );
        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        UUID batchId = createBatch(adminToken, "Chemistry S13", "Grade 11");
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        String joined = today.minusDays(10).toString();

        UUID sActive = createStudent(
                adminToken, "Ananya S13", "S13-001", "Parent Ananya", "+919813100001", "OPTED_IN"
        );
        UUID sWillDeactivate = createStudent(
                adminToken, "Rohan S13", "S13-002", "Parent Rohan", "+919813100002", "OPTED_IN"
        );
        enrollStudent(adminToken, batchId, sActive, joined);
        enrollStudent(adminToken, batchId, sWillDeactivate, joined);

        // 1. Schedule future announcement (+2h) and due announcement (-2m)
        Instant futureAt = Instant.now().plusSeconds(7200);
        Instant dueAt = Instant.now().minusSeconds(120);

        mockMvc.perform(post("/api/v1/announcements")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Future Notice",
                                  "messageBody": "Scheduled for later.",
                                  "audienceScope": "BATCH",
                                  "batchId": "%s",
                                  "category": "GENERAL",
                                  "scheduledFor": "%s",
                                  "dispatchNow": false
                                }
                                """.formatted(batchId, futureAt)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SCHEDULED"));

        MvcResult dueAnnRes = mockMvc.perform(post("/api/v1/announcements")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Due Notice",
                                  "messageBody": "Lab starts early tomorrow.",
                                  "audienceScope": "BATCH",
                                  "batchId": "%s",
                                  "category": "CLASS_REMINDER",
                                  "scheduledFor": "%s",
                                  "dispatchNow": false
                                }
                                """.formatted(batchId, dueAt)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andReturn();
        String dueAnnId = objectMapper.readTree(dueAnnRes.getResponse().getContentAsString()).get("id").asText();

        // Zero WhatsApp sent yet while both announcements are SCHEDULED
        verify(whatsAppGateway, times(0)).sendTemplate(any());

        // Deactivate second student BEFORE scheduled dispatch runs
        mockMvc.perform(post("/api/v1/students/" + sWillDeactivate + "/deactivate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Left tuition\"}"))
                .andExpect(status().isOk());

        // Dispatch due announcements -> processes only Due Notice (sActive SENT, sWillDeactivate SKIPPED_INACTIVE)
        mockMvc.perform(post("/api/v1/announcements/dispatch-due")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.announcementsDispatched").value(1))
                .andExpect(jsonPath("$.sentCount").value(1));

        verify(whatsAppGateway, times(1)).sendTemplate(any());

        mockMvc.perform(get("/api/v1/announcements")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id=='" + dueAnnId + "')].status").value("DISPATCHED"))
                .andExpect(jsonPath("$[?(@.id=='" + dueAnnId + "')].sentCount").value(1))
                .andExpect(jsonPath("$[?(@.id=='" + dueAnnId + "')].skippedInactiveCount").value(1));

        // Second dispatch-due call is a no-op (future announcement still not due)
        mockMvc.perform(post("/api/v1/announcements/dispatch-due")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.announcementsDispatched").value(0));

        // 2. Automated FeeScheduler sweep -> sends due invoice reminder and logs background_job_logs
        createCustomInvoice(adminToken, sActive, today, "1800.00", "Chemistry Fee");

        int feeEvaluated = feeScheduler.runForAllActiveCentres();
        assertThat(feeEvaluated).isGreaterThanOrEqualTo(1);
        Integer sActiveFeeNotifsAfterFirst = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE student_id = ? AND event_type LIKE 'FEE_REMINDER_%' AND status = 'SENT'",
                Integer.class,
                sActive
        );
        assertThat(sActiveFeeNotifsAfterFirst).isEqualTo(1);

        // Re-running FeeScheduler same day creates zero duplicates for sActive
        feeScheduler.runForAllActiveCentres();
        Integer sActiveFeeNotifsAfterSecond = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE student_id = ? AND event_type LIKE 'FEE_REMINDER_%' AND status = 'SENT'",
                Integer.class,
                sActive
        );
        assertThat(sActiveFeeNotifsAfterSecond).isEqualTo(1);

        Integer feeJobSuccess = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM background_job_logs WHERE job_name = 'FEE_REMINDERS_DAILY' AND status = 'SUCCEEDED'",
                Integer.class
        );
        assertThat(feeJobSuccess).isGreaterThanOrEqualTo(1);

        // 3. Genuine multi-category reminder evaluation:
        //    - Upcoming published test (today + 1) -> WhatsApp SENT (dispatchedCount = 1)
        //    - Past unmarked session (today - 1) -> INTERNAL_STAFF PENDING_ACTION (dispatchedCount = 0, NOT fake SENT!)
        //    - Upcoming session (today + 1) -> WhatsApp SENT (dispatchedCount = 1)
        //    - Same-day invoice already reminded by FeeScheduler -> skipped duplicate (unresolvedFeesReminded = 0)
        mockMvc.perform(post("/api/v1/academics/tests")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "subjectName": "Chemistry",
                                  "title": "Organic Quiz",
                                  "testDate": "%s",
                                  "maxMarks": 50,
                                  "passingMarks": 20,
                                  "gradingPolicy": "PERCENTAGE",
                                  "publishImmediately": true
                                }
                                """.formatted(batchId, today.plusDays(1))))
                .andExpect(status().isCreated());

        createOneOffSession(adminToken, batchId, today.minusDays(1).toString(), "09:00", "10:00");
        createOneOffSession(adminToken, batchId, today.plusDays(1).toString(), "11:00", "12:00");

        mockMvc.perform(post("/api/v1/announcements/reminders/evaluate?targetDate=" + today)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.testsReminded").value(1))
                .andExpect(jsonPath("$.pendingAttendanceReminded").value(1))
                .andExpect(jsonPath("$.upcomingClassesReminded").value(1))
                .andExpect(jsonPath("$.unresolvedFeesReminded").value(0));

        // 2 new WhatsApps sent to sActive: 1 for TEST + 1 for CLASS
        Integer sActiveScheduleNotifs = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notifications WHERE student_id = ? AND event_type IN ('SCHEDULE_REMINDER_TEST', 'SCHEDULE_REMINDER_CLASS') AND status = 'SENT'",
                Integer.class,
                sActive
        );
        assertThat(sActiveScheduleNotifs).isEqualTo(2);

        mockMvc.perform(get("/api/v1/announcements/reminders")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.reminderKind=='PENDING_ATTENDANCE')].status").value("PENDING_ACTION"))
                .andExpect(jsonPath("$[?(@.reminderKind=='PENDING_ATTENDANCE')].channel").value("INTERNAL_STAFF"))
                .andExpect(jsonPath("$[?(@.reminderKind=='PENDING_ATTENDANCE')].dispatchedCount").value(0))
                .andExpect(jsonPath("$[?(@.reminderKind=='TEST')].status").value("SENT"))
                .andExpect(jsonPath("$[?(@.reminderKind=='TEST')].dispatchedCount").value(1))
                .andExpect(jsonPath("$[?(@.reminderKind=='CLASS')].status").value("SENT"))
                .andExpect(jsonPath("$[?(@.reminderKind=='CLASS')].dispatchedCount").value(1));

        // Verify AcademicScheduler sweep runs cleanly and records ACADEMIC_REMINDERS_DAILY job log
        academicScheduler.runRemindersForAllActiveCentres();
        Integer academicJobSuccess = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM background_job_logs WHERE job_name = 'ACADEMIC_REMINDERS_DAILY' AND status = 'SUCCEEDED'",
                Integer.class
        );
        assertThat(academicJobSuccess).isGreaterThanOrEqualTo(1);
    }

    private String registerActivateAndLogin(String centreName, String ownerName, String email, String phone)
            throws Exception {
        String ip = "10.113." + Math.abs(email.hashCode() % 200) + ".1";
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "%s",
                                  "ownerFullName": "%s",
                                  "email": "%s",
                                  "phone": "%s",
                                  "address": "13 Learning Lane, Bengaluru",
                                  "password": "Password123!",
                                  "timezone": "Asia/Kolkata",
                                  "currencyCode": "INR"
                                }
                                """.formatted(centreName, ownerName, email, phone)))
                .andExpect(status().isCreated());

        String token = tokenDeliveryService.findLatestCaptured(email, AuthTokenType.EMAIL_ACTIVATION)
                .orElseThrow().rawToken();
        mockMvc.perform(post("/api/v1/auth/activate")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"Password123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(loginRes.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private UUID createBatch(String token, String name, String grade) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "grade": "%s",
                                  "subjects": ["Chemistry"]
                                }
                                """.formatted(name, grade)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createStudent(
            String token, String fullName, String admissionNumber,
            String guardianName, String phone, String consentStatus
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "admissionNumber": "%s",
                                  "grade": "Grade 11",
                                  "joiningDate": "%s",
                                  "guardians": [
                                    {
                                      "relationship": "MOTHER",
                                      "primaryContact": true,
                                      "receivesNotifications": true,
                                      "newGuardian": {
                                        "fullName": "%s",
                                        "primaryPhone": "%s",
                                        "whatsappEnabled": true,
                                        "whatsappNumber": "%s",
                                        "consentStatus": "%s",
                                        "consentSource": "ADMISSION_FORM",
                                        "preferredLanguage": "en"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(
                                fullName, admissionNumber, LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(15),
                                guardianName, phone, phone, consentStatus
                        )))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsString());
        return UUID.fromString(root.get("id").asText());
    }

    private void enrollStudent(String token, UUID batchId, UUID studentId, String enrolledFrom) throws Exception {
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/enrollments")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "enrolledFrom": "%s"
                                }
                                """.formatted(studentId, enrolledFrom)))
                .andExpect(status().isCreated());
    }

    private UUID createCustomInvoice(String token, UUID studentId, LocalDate dueDate, String amount, String desc)
            throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/fees/invoices/custom")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentId": "%s",
                                  "issueDate": "%s",
                                  "dueDate": "%s",
                                  "items": [
                                    { "description": "%s", "quantity": 1, "unitAmount": %s }
                                  ]
                                }
                                """.formatted(studentId, dueDate, dueDate, desc, new BigDecimal(amount))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private void createOneOffSession(String token, UUID batchId, String date, String start, String end) throws Exception {
        mockMvc.perform(post("/api/v1/batches/" + batchId + "/sessions/one-off")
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
                .andExpect(status().isCreated());
    }
}
