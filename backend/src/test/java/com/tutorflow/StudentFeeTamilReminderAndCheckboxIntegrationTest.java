package com.tutorflow;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import com.tutorflow.notification.service.WhatsAppGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration tests for:
 * 1) Per-student monthly fee & due-day capture during student creation (with auto initial invoice),
 * 2) Exact 3-stage reminder cadence (2 days early, paying day, overdue),
 * 3) Tamil ("ta") guardian language routing across fee reminders and payment receipts,
 * 4) Checkbox bulk mark-paid endpoint preserving immutable ledger reconciliation.
 */
class StudentFeeTamilReminderAndCheckboxIntegrationTest extends AbstractPostgresIntegrationTest {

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

    @MockitoBean
    private WhatsAppGateway whatsAppGateway;

    private AtomicInteger msgSeq;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
        reset(whatsAppGateway);
        msgSeq = new AtomicInteger(1);
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.tamil." + UUID.randomUUID())
        );
    }

    @Test
    void supportsStudentFeeOnRegistrationThreeStageRemindersTamilMessagesAndCheckboxMarkPaid() throws Exception {
        String runTag = UUID.randomUUID().toString().substring(0, 6);
        String adminToken = registerActivateAndLogin(
                "Tamil Academy " + runTag, "Principal", "tamil.admin." + runTag + "@tutorflow.test", "+91 9840000001"
        );

        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        YearMonth nextMonth = YearMonth.from(today).plusMonths(1);
        LocalDate nextMonthDueDate = nextMonth.atDay(10);

        // 1. Register Tamil-speaking parent student with monthlyFeeAmount = 1500.00, feeDueDay = 10
        MvcResult sTaRes = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Kavin Selvam",
                                  "admissionNumber": "TA-001",
                                  "grade": "Grade 10",
                                  "subjects": ["Maths", "Science"],
                                  "joiningDate": "%s",
                                  "monthlyFeeAmount": 1500.00,
                                  "feeDueDay": 10,
                                  "autoGenerateFee": true,
                                  "guardians": [
                                    {
                                      "relationship": "FATHER",
                                      "primaryContact": true,
                                      "receivesNotifications": true,
                                      "newGuardian": {
                                        "fullName": "Selvam R",
                                        "primaryPhone": "+91 9840000101",
                                        "whatsappEnabled": true,
                                        "whatsappNumber": "+91 9840000101",
                                        "consentStatus": "OPTED_IN",
                                        "consentSource": "ADMISSION_FORM",
                                        "preferredLanguage": "ta"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(today)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.monthlyFeeAmount").value(1500.00))
                .andExpect(jsonPath("$.feeDueDay").value(10))
                .andExpect(jsonPath("$.autoGenerateFee").value(true))
                .andExpect(jsonPath("$.guardians[0].preferredLanguage").value("ta"))
                .andReturn();
        UUID studentTaId = UUID.fromString(objectMapper.readTree(sTaRes.getResponse().getContentAsString()).get("id").asText());

        // 2. Register English-speaking parent student with monthlyFeeAmount = 2000.00, feeDueDay = 10
        MvcResult sEnRes = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Aarav Nair",
                                  "admissionNumber": "EN-001",
                                  "grade": "Grade 10",
                                  "subjects": ["Maths"],
                                  "joiningDate": "%s",
                                  "monthlyFeeAmount": 2000.00,
                                  "feeDueDay": 10,
                                  "autoGenerateFee": true,
                                  "guardians": [
                                    {
                                      "relationship": "MOTHER",
                                      "primaryContact": true,
                                      "receivesNotifications": true,
                                      "newGuardian": {
                                        "fullName": "Meera Nair",
                                        "primaryPhone": "+91 9840000102",
                                        "whatsappEnabled": true,
                                        "whatsappNumber": "+91 9840000102",
                                        "consentStatus": "OPTED_IN",
                                        "consentSource": "ADMISSION_FORM",
                                        "preferredLanguage": "en"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(today)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.guardians[0].preferredLanguage").value("en"))
                .andReturn();
        UUID studentEnId = UUID.fromString(objectMapper.readTree(sEnRes.getResponse().getContentAsString()).get("id").asText());

        // Verify initial current-month invoices were automatically created for both students
        String currentMonthStr = YearMonth.from(today).toString();
        MvcResult currInvRes = mockMvc.perform(get("/api/v1/fees/invoices?billingMonth=" + currentMonthStr)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andReturn();

        JsonNode currItems = objectMapper.readTree(currInvRes.getResponse().getContentAsString()).get("items");
        UUID invTaCurrId = null;
        UUID invEnCurrId = null;
        for (JsonNode item : currItems) {
            if (studentTaId.toString().equals(item.get("studentId").asText())) {
                invTaCurrId = UUID.fromString(item.get("id").asText());
            } else if (studentEnId.toString().equals(item.get("studentId").asText())) {
                invEnCurrId = UUID.fromString(item.get("id").asText());
            }
        }
        assertThat(invTaCurrId).isNotNull();
        assertThat(invEnCurrId).isNotNull();

        // Mark current-month invoices paid using the new checkbox bulk-mark-paid API
        mockMvc.perform(post("/api/v1/fees/invoices/mark-paid")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceIds": ["%s", "%s"],
                                  "paymentMethod": "UPI",
                                  "sendWhatsAppReceipt": true
                                }
                                """.formatted(invTaCurrId, invEnCurrId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.markedCount").value(2))
                .andExpect(jsonPath("$.skippedCount").value(0))
                .andExpect(jsonPath("$.totalCollected").value(3500.00));

        // Calling mark-paid again on settled invoices is idempotent
        mockMvc.perform(post("/api/v1/fees/invoices/mark-paid")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceIds": ["%s", "%s"],
                                  "paymentMethod": "CASH"
                                }
                                """.formatted(invTaCurrId, invEnCurrId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.markedCount").value(0))
                .andExpect(jsonPath("$.skippedCount").value(2));

        // Verify payment receipt for Tamil parent was sent in Tamil
        ArgumentCaptor<WhatsAppGateway.SendTemplateCommand> receiptCaptor =
                ArgumentCaptor.forClass(WhatsAppGateway.SendTemplateCommand.class);
        verify(whatsAppGateway, atLeastOnce()).sendTemplate(receiptCaptor.capture());
        List<WhatsAppGateway.SendTemplateCommand> receiptCalls = receiptCaptor.getAllValues();
        assertThat(receiptCalls).anySatisfy(cmd -> {
            assertThat(cmd.recipientPhone()).isEqualTo("+919840000101");
            assertThat(cmd.languageCode()).isEqualTo("ta");
            assertThat(cmd.resolvedTextMessage()).contains("பெறப்பட்டது");
        });

        // 3. Generate next month's invoices using per-student monthly fees and test 3-stage reminder cadence
        mockMvc.perform(post("/api/v1/fees/invoices/generate-monthly")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "billingMonth": "%s"
                                }
                                """.formatted(nextMonth.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicesCreated").value(2))
                .andExpect(jsonPath("$.totalAmountBilled").value(3500.00));

        reset(whatsAppGateway);
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.rem." + UUID.randomUUID())
        );

        // 3a. 3 days before due date -> NO upcoming reminder yet
        mockMvc.perform(post("/api/v1/fees/reminders/run?asOfDate=" + nextMonthDueDate.minusDays(3))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(0));

        // 3b. 2 days early -> UPCOMING reminder sent (Tamil for Selvam, English for Meera)
        mockMvc.perform(post("/api/v1/fees/reminders/run?asOfDate=" + nextMonthDueDate.minusDays(2))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(2))
                .andExpect(jsonPath("$.reminders[0].reminderType").value("UPCOMING"));

        // 3c. 1 day early -> NO duplicate UPCOMING reminder
        mockMvc.perform(post("/api/v1/fees/reminders/run?asOfDate=" + nextMonthDueDate.minusDays(1))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(0));

        // 3d. Fees paying day -> DUE_DATE reminder sent
        mockMvc.perform(post("/api/v1/fees/reminders/run?asOfDate=" + nextMonthDueDate)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(2))
                .andExpect(jsonPath("$.reminders[0].reminderType").value("DUE_DATE"));

        // 3e. Crossed due date -> OVERDUE notice sent on +1, throttled on +2
        mockMvc.perform(post("/api/v1/fees/reminders/run?asOfDate=" + nextMonthDueDate.plusDays(1))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(2))
                .andExpect(jsonPath("$.reminders[0].reminderType").value("OVERDUE"));

        mockMvc.perform(post("/api/v1/fees/reminders/run?asOfDate=" + nextMonthDueDate.plusDays(2))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(0));

        // Verify all 3 Tamil reminder messages went out in Tamil with stage-specific Tamil text
        ArgumentCaptor<WhatsAppGateway.SendTemplateCommand> remCaptor =
                ArgumentCaptor.forClass(WhatsAppGateway.SendTemplateCommand.class);
        verify(whatsAppGateway, atLeastOnce()).sendTemplate(remCaptor.capture());
        List<WhatsAppGateway.SendTemplateCommand> tamilReminders = remCaptor.getAllValues().stream()
                .filter(c -> "+919840000101".equals(c.recipientPhone()))
                .toList();
        assertThat(tamilReminders).hasSize(3);
        assertThat(tamilReminders).allSatisfy(c -> assertThat(c.languageCode()).isEqualTo("ta"));
        assertThat(tamilReminders.get(0).resolvedTextMessage()).contains("இன்னும் 2 நாட்கள் உள்ளன");
        assertThat(tamilReminders.get(1).resolvedTextMessage()).contains("கட்டணம் செலுத்தும் நாள்");
        assertThat(tamilReminders.get(2).resolvedTextMessage()).contains("தாமத அறிவிப்பு");

        // Verify reconciliation remains 100% accurate
        mockMvc.perform(get("/api/v1/fees/reconciliation")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciled").value(true))
                .andExpect(jsonPath("$.netCollected").value(3500.00))
                .andExpect(jsonPath("$.totalOutstanding").value(3500.00));
    }

    private String registerActivateAndLogin(String centreName, String fullName, String email, String phone)
            throws Exception {
        String ip = "10.99.0." + Math.abs(email.hashCode() % 200 + 1);
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "%s",
                                  "ownerFullName": "%s",
                                  "email": "%s",
                                  "phone": "%s",
                                  "address": "13 Tamil Academy Road, Chennai",
                                  "password": "Password123!",
                                  "timezone": "Asia/Kolkata",
                                  "currencyCode": "INR"
                                }
                                """.formatted(centreName, fullName, email, phone)))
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
}
