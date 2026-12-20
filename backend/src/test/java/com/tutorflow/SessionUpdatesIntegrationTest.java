package com.tutorflow;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.common.config.TranslationProperties;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import com.tutorflow.notification.repository.TranslationCacheRepository;
import com.tutorflow.notification.service.TamilTranslationService;
import com.tutorflow.notification.service.WhatsAppGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration test for End-of-Session Updates:
 * batch-wise dispatch, per-student dispatch, image sheet extraction, and Tamil/English parent routing.
 */
class SessionUpdatesIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AuthTokenDeliveryService tokenDeliveryService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private TranslationCacheRepository translationCacheRepository;

    @Autowired
    private ObjectProvider<PlatformTransactionManager> txManagerProvider;

    @MockitoBean
    private WhatsAppGateway whatsAppGateway;

    @BeforeEach
    void setUp() {
        rateLimiterService.clearAll();
        reset(whatsAppGateway);
        when(whatsAppGateway.sendTemplate(any())).thenAnswer(invocation ->
                WhatsAppGateway.SendResult.accepted(200, "wamid.su." + UUID.randomUUID())
        );
    }

    @Test
    void supportsBatchWiseStudentWiseAndImageSheetSessionUpdatesInParentLanguage() throws Exception {
        String runTag = UUID.randomUUID().toString().substring(0, 6);
        String adminToken = registerActivateAndLogin(
                "Session Academy " + runTag,
                "Owner",
                "su.admin." + runTag + "@tutorflow.test",
                "+91 9841000001"
        );

        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        UUID batchId = createBatch(adminToken, "Maths 10A " + runTag, "Grade 10");

        UUID stuTa = createStudent(
                adminToken, "Iniya Kumar", "SU-TA-" + runTag, today,
                "Kumar P", "+91 9841000101", "ta"
        );
        UUID stuEn = createStudent(
                adminToken, "Rohan Verma", "SU-EN-" + runTag, today,
                "Verma S", "+91 9841000102", "en"
        );

        enrollStudent(adminToken, batchId, stuTa, today.toString());
        enrollStudent(adminToken, batchId, stuEn, today.toString());

        // 1. Context loads batch roster with parent language
        mockMvc.perform(get("/api/v1/session-updates/context?batchId=" + batchId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batchRoster.length()").value(2));

        // 2. Batch-wise update with ONLY English input -> auto-translates topics & summary for Tamil parent
        mockMvc.perform(post("/api/v1/session-updates/batch")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "updateDate": "%s",
                                  "topics": "Quadratic Equations",
                                  "sessionCovered": "Completed Exercise 3.2",
                                  "homework": "Homework sums 9 and 10"
                                }
                                """.formatted(batchId, today)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("BATCH_WISE"))
                .andExpect(jsonPath("$.sentCount").value(2))
                .andExpect(jsonPath("$.failedCount").value(0));

        // 2b. Preview Tamil endpoint works for English input
        mockMvc.perform(post("/api/v1/session-updates/preview-tamil")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "topics": "Quadratic Equations",
                                  "sessionCovered": "Completed Exercise 3.2"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tamilTopics").value("இருபடிச் சமன்பாடுகள்"))
                .andExpect(jsonPath("$.tamilSessionCovered").value("முடிக்கப்பட்டது பயிற்சி 3.2"));

        ArgumentCaptor<WhatsAppGateway.SendTemplateCommand> batchCaptor =
                ArgumentCaptor.forClass(WhatsAppGateway.SendTemplateCommand.class);
        verify(whatsAppGateway, atLeastOnce()).sendTemplate(batchCaptor.capture());
        List<WhatsAppGateway.SendTemplateCommand> sentBatch = batchCaptor.getAllValues();

        assertThat(sentBatch).anySatisfy(cmd -> {
            assertThat(cmd.recipientPhone()).isEqualTo("+919841000101");
            assertThat(cmd.languageCode()).isEqualTo("ta");
            assertThat(cmd.resolvedTextMessage()).contains("இன்றைய வகுப்பு விவரம்");
            assertThat(cmd.resolvedTextMessage()).contains("இருபடிச் சமன்பாடுகள்");
        });
        assertThat(sentBatch).anySatisfy(cmd -> {
            assertThat(cmd.recipientPhone()).isEqualTo("+919841000102");
            assertThat(cmd.languageCode()).isEqualTo("en");
            assertThat(cmd.resolvedTextMessage()).contains("Quadratic Equations");
        });

        // 3. Upload session update image (multipart) -> returns draft rows for review
        MockMultipartFile imageFile = new MockMultipartFile(
                "file",
                "session-sheet.png",
                "image/png",
                new byte[] { 1, 2, 3, 4 }
        );
        MvcResult extractRes = mockMvc.perform(multipart("/api/v1/session-updates/extract-image?batchId=" + batchId)
                        .file(imageFile)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(2))
                .andReturn();

        JsonNode extracted = objectMapper.readTree(extractRes.getResponse().getContentAsString());
        assertThat(extracted.get("extractionMode").asText()).isEqualTo("MANUAL_REVIEW");

        // 4. Confirm & send extracted image rows (mode = IMAGE_SHEET)
        mockMvc.perform(post("/api/v1/session-updates/students")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "batchId": "%s",
                                  "updateDate": "%s",
                                  "mode": "IMAGE_SHEET",
                                  "entries": [
                                    {
                                      "studentId": "%s",
                                      "extractedStudentName": "Iniya",
                                      "topics": "Trigonometry Basics",
                                      "sessionCovered": "Completed sin/cos identity notes",
                                      "tamilTopics": "முக்கோணவியல் அடிப்படை",
                                      "tamilSessionCovered": "sin/cos சூத்திரங்கள் முடிந்தது",
                                      "confidenceScore": 0.94
                                    }
                                  ]
                                }
                                """.formatted(batchId, today, stuTa)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("IMAGE_SHEET"))
                .andExpect(jsonPath("$.sentCount").value(1));

        // 5. History returns both updates
        mockMvc.perform(get("/api/v1/session-updates")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void translationCachePersistsInIsolatedTransactionEvenInsideReadOnlyCaller() {
        String phrase = "Unique regression phrase " + UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(org.hamcrest.Matchers.containsString("translate.googleapis.com")))
                .andRespond(withSuccess("[[[\"சோதனை மொழிபெயர்ப்பு\",\"" + phrase + "\"]]]", MediaType.APPLICATION_JSON));

        TamilTranslationService svc = new TamilTranslationService(
                translationCacheRepository,
                new TranslationProperties(true, 2000, "/opt/homebrew/bin/tesseract", false),
                builder.build(),
                objectMapper,
                txManagerProvider.getObject()
        );

        TransactionTemplate readOnlyCaller = new TransactionTemplate(txManagerProvider.getObject());
        readOnlyCaller.setReadOnly(true);

        String translated = readOnlyCaller.execute(status -> svc.translateToTamil(phrase));
        assertThat(translated).isEqualTo("சோதனை மொழிபெயர்ப்பு");
        // Second call hits DB cache cleanly without read-only transaction failure
        String second = readOnlyCaller.execute(status -> svc.translateToTamil(phrase));
        assertThat(second).isEqualTo("சோதனை மொழிபெயர்ப்பு");
        server.verify();
    }

    private String registerActivateAndLogin(String centreName, String fullName, String email, String phone)
            throws Exception {
        String ip = "10.97.0." + Math.abs(email.hashCode() % 200 + 1);
        mockMvc.perform(post("/api/v1/auth/register-centre")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "centreName": "%s",
                                  "ownerFullName": "%s",
                                  "email": "%s",
                                  "phone": "%s",
                                  "address": "15 Session Lane, Chennai",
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

    private UUID createBatch(String token, String name, String grade) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "grade": "%s",
                                  "subjects": ["Maths"]
                                }
                                """.formatted(name, grade)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createStudent(
            String token,
            String fullName,
            String admissionNumber,
            LocalDate joiningDate,
            String guardianName,
            String phone,
            String lang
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
                                      "relationship": "FATHER",
                                      "primaryContact": true,
                                      "receivesNotifications": true,
                                      "newGuardian": {
                                        "fullName": "%s",
                                        "primaryPhone": "%s",
                                        "whatsappEnabled": true,
                                        "whatsappNumber": "%s",
                                        "consentStatus": "OPTED_IN",
                                        "consentSource": "ADMISSION_FORM",
                                        "preferredLanguage": "%s"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(fullName, admissionNumber, joiningDate, guardianName, phone, phone, lang)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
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
}
