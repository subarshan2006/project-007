package com.tutorflow;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.util.HexFormat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.tutorflow.identity.domain.AuthTokenType;
import com.tutorflow.identity.security.RateLimiterService;
import com.tutorflow.identity.service.AuthTokenDeliveryService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL + Flyway V14 integration test verifying:
 * 1. WhatsApp QR connection lifecycle (connect -> QR_READY -> CONNECTED -> disconnect)
 * 2. RBAC & tenant isolation on QR endpoints
 * 3. Direct test-send over linked QR session
 * 4. Real queue dispatch (attendance absent -> outbox -> NotificationService -> WhatsAppRoutingGateway -> QR Bridge)
 */
class WhatsAppQrQueueIntegrationTest extends AbstractPostgresIntegrationTest {

    private static final String BRIDGE_SECRET = "test-qr-bridge-secret";
    private static final Pattern SESSION_ROUTE = Pattern.compile("^/sessions/([^/]+)/(connect|status|disconnect|send)$");

    private static HttpServer bridgeServer;
    private static final ObjectMapper STATIC_MAPPER = new ObjectMapper();
    private static final Map<String, SimulatedBridgeSession> BRIDGE_SESSIONS = new ConcurrentHashMap<>();
    private static final List<CapturedBridgeSend> CAPTURED_SENDS = new CopyOnWriteArrayList<>();
    private static final AtomicInteger MSG_SEQ = new AtomicInteger(1);

    @DynamicPropertySource
    static void registerBridgeProperties(DynamicPropertyRegistry registry) {
        ensureBridgeStarted();
        registry.add("tutorflow.whatsapp.mode", () -> "SANDBOX");
        registry.add("tutorflow.whatsapp.bridge.enabled", () -> "true");
        registry.add("tutorflow.whatsapp.bridge.base-url",
                () -> "http://127.0.0.1:" + bridgeServer.getAddress().getPort());
        registry.add("tutorflow.whatsapp.bridge.secret", () -> BRIDGE_SECRET);
        registry.add("tutorflow.whatsapp.bridge.timeout-seconds", () -> "5");
    }

    private static synchronized void ensureBridgeStarted() {
        if (bridgeServer != null) {
            return;
        }
        try {
            bridgeServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            bridgeServer.createContext("/", WhatsAppQrQueueIntegrationTest::handleBridgeRequest);
            bridgeServer.start();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to start embedded test QR bridge server", ex);
        }
    }

    @AfterAll
    static void stopBridge() {
        if (bridgeServer != null) {
            bridgeServer.stop(0);
            bridgeServer = null;
        }
    }

    private static void handleBridgeRequest(HttpExchange exchange) throws IOException {
        String providedSecret = exchange.getRequestHeaders().getFirst("X-Bridge-Secret");
        if (!BRIDGE_SECRET.equals(providedSecret)) {
            writeJson(exchange, 401, Map.of("ok", false, "code", "UNAUTHORIZED", "message", "Bad bridge secret"));
            return;
        }

        Matcher m = SESSION_ROUTE.matcher(exchange.getRequestURI().getPath());
        if (!m.matches()) {
            writeJson(exchange, 404, Map.of("ok", false, "code", "NOT_FOUND", "message", "Route not found"));
            return;
        }

        String tenantId = m.group(1);
        String action = m.group(2);
        SimulatedBridgeSession session = BRIDGE_SESSIONS.computeIfAbsent(
                tenantId, k -> new SimulatedBridgeSession(tenantId)
        );

        switch (action) {
            case "connect" -> {
                if (!"CONNECTED".equals(session.status)) {
                    session.status = "QR_READY";
                    session.qrCodeDataUrl = "data:image/png;base64,SIMULATED_QR_" + tenantId;
                }
                writeJson(exchange, 200, session.toMap());
            }
            case "status" -> writeJson(exchange, 200, session.toMap());
            case "disconnect" -> {
                session.status = "DISCONNECTED";
                session.phoneNumber = null;
                session.displayName = null;
                session.qrCodeDataUrl = null;
                writeJson(exchange, 200, session.toMap());
            }
            case "send" -> {
                if (!"CONNECTED".equals(session.status)) {
                    writeJson(exchange, 503, Map.of(
                            "ok", false,
                            "code", "WHATSAPP_QR_NOT_CONNECTED",
                            "message", "WhatsApp QR session is not connected."
                    ));
                    return;
                }
                byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
                JsonNode reqJson = STATIC_MAPPER.readTree(bodyBytes);
                String to = reqJson.path("to").asText("");
                String message = reqJson.path("message").asText("");
                String messageId = "waqr.it." + MSG_SEQ.getAndIncrement();
                CAPTURED_SENDS.add(new CapturedBridgeSend(tenantId, to, message, messageId));
                writeJson(exchange, 200, Map.of("ok", true, "messageId", messageId));
            }
            default -> writeJson(exchange, 404, Map.of("ok", false, "code", "NOT_FOUND"));
        }
    }

    private static void writeJson(HttpExchange exchange, int status, Object payload) throws IOException {
        byte[] bytes = STATIC_MAPPER.writeValueAsBytes(payload);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static final class SimulatedBridgeSession {
        final String tenantId;
        volatile String status = "DISCONNECTED";
        volatile String qrCodeDataUrl;
        volatile String phoneNumber;
        volatile String displayName;

        SimulatedBridgeSession(String tenantId) {
            this.tenantId = tenantId;
        }

        Map<String, Object> toMap() {
            return Map.of(
                    "tenantId", tenantId,
                    "status", status,
                    "qrCodeDataUrl", qrCodeDataUrl != null ? qrCodeDataUrl : "",
                    "phoneNumber", phoneNumber != null ? phoneNumber : "",
                    "displayName", displayName != null ? displayName : ""
            );
        }
    }

    private record CapturedBridgeSend(String tenantId, String to, String message, String messageId) {
    }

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
        BRIDGE_SESSIONS.clear();
        CAPTURED_SENDS.clear();
        MSG_SEQ.set(1);
    }

    @Test
    void connectsWhatsAppViaQrAndDeliversQueuedNotificationAndTestSendThroughBridge() throws Exception {
        String runSuffix = UUID.randomUUID().toString().substring(0, 6);
        String phoneDigits = String.valueOf(100000 + Math.abs(runSuffix.hashCode() % 899999));
        String adminToken = registerActivateAndLogin(
                "QR Academy " + runSuffix, "Owner QR", "qr.admin." + runSuffix + "@tutorflow.test", "+91 9870" + phoneDigits
        );
        String otherAdminToken = registerActivateAndLogin(
                "Other QR Academy " + runSuffix, "Other Owner", "qr.other." + runSuffix + "@tutorflow.test", "+91 9871" + phoneDigits
        );

        String tenantId = fetchCurrentCentreId(adminToken);

        UUID batchId = createBatch(adminToken, "Chemistry QR", "Grade 12");
        createTutorAccount(adminToken, "Tutor QR", "tutor.qr." + runSuffix + "@tutorflow.test", batchId);
        String tutorToken = login("tutor.qr." + runSuffix + "@tutorflow.test", "TutorPass123", "10.98.0.10");

        // 1. RBAC: Tutor cannot connect, disconnect, or send test WhatsApp messages
        mockMvc.perform(post("/api/v1/notifications/whatsapp/connect")
                        .header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/notifications/whatsapp/disconnect")
                        .header("Authorization", "Bearer " + tutorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/notifications/whatsapp/test-send")
                        .header("Authorization", "Bearer " + tutorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipientPhone\":\"+919876543210\",\"message\":\"Hi\"}"))
                .andExpect(status().isForbidden());

        // 2. Initial status is DISCONNECTED
        mockMvc.perform(get("/api/v1/notifications/whatsapp/status")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISCONNECTED"))
                .andExpect(jsonPath("$.bridgeEnabled").value(true))
                .andExpect(jsonPath("$.bridgeAvailable").value(true));

        // 3. Connect WhatsApp QR -> returns QR_READY and scannable qrCodeDataUrl
        mockMvc.perform(post("/api/v1/notifications/whatsapp/connect")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QR_READY"))
                .andExpect(jsonPath("$.qrCodeDataUrl").value("data:image/png;base64,SIMULATED_QR_" + tenantId));

        // 4. Simulate user scanning QR on phone -> bridge transitions session to CONNECTED
        SimulatedBridgeSession sim = BRIDGE_SESSIONS.get(tenantId);
        assertThat(sim).isNotNull();
        sim.status = "CONNECTED";
        sim.phoneNumber = "+919876500001";
        sim.displayName = "Owner QR Phone";
        sim.qrCodeDataUrl = null;

        // Polling status syncs CONNECTED + phoneNumber into PostgreSQL
        mockMvc.perform(get("/api/v1/notifications/whatsapp/status")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONNECTED"))
                .andExpect(jsonPath("$.phoneNumber").value("+919876500001"))
                .andExpect(jsonPath("$.displayName").value("Owner QR Phone"));

        // Tenant isolation: other centre remains DISCONNECTED
        mockMvc.perform(get("/api/v1/notifications/whatsapp/status")
                        .header("Authorization", "Bearer " + otherAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISCONNECTED"));

        // 5. Direct test-send works through linked WhatsApp QR number
        mockMvc.perform(post("/api/v1/notifications/whatsapp/test-send")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipientPhone\":\"+919876543210\",\"message\":\"QR Test Ping\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(true))
                .andExpect(jsonPath("$.recipientPhone").value("+919876543210"))
                .andExpect(jsonPath("$.providerMessageId").value("waqr.it.1"));

        // 6. Enable WhatsApp automation and queue an attendance ABSENT alert
        mockMvc.perform(patch("/api/v1/centre")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"whatsappEnabled\":true}"))
                .andExpect(status().isOk());

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        UUID studentId = createStudentWithInlineGuardian(
                adminToken, "Rohan QR", "QR-001", "Parent Rohan", "+919876543211"
        );
        enrollStudent(adminToken, batchId, studentId, today.minusDays(3).toString());
        UUID sessionId = createOneOffSession(adminToken, batchId, today.toString(), "10:00", "11:00");
        finalizeSingleStudentAttendance(adminToken, sessionId, studentId, "ABSENT");

        // 7. Process WhatsApp Queue -> must pass and deliver real rendered message via QR bridge!
        mockMvc.perform(post("/api/v1/notifications/dispatch-now")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outboxEventsProcessed").value(1))
                .andExpect(jsonPath("$.notificationsCreated").value(1))
                .andExpect(jsonPath("$.sentCount").value(1))
                .andExpect(jsonPath("$.failedCount").value(0));

        // Verify notification is SENT with bridge messageId
        mockMvc.perform(get("/api/v1/notifications?studentId=" + studentId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.sent").value(1))
                .andExpect(jsonPath("$.items[0].status").value("SENT"))
                .andExpect(jsonPath("$.items[0].providerMessageId").value("waqr.it.2"));

        // Verify bridge received both test-send and the queued attendance alert text
        assertThat(CAPTURED_SENDS).hasSize(2);
        CapturedBridgeSend queuedSend = CAPTURED_SENDS.get(1);
        assertThat(queuedSend.tenantId()).isEqualTo(tenantId);
        assertThat(queuedSend.to()).isEqualTo("+919876543211");
        assertThat(queuedSend.message()).contains("Rohan QR").contains("Chemistry QR").contains("QR Academy");

        // 8. Per-student manual queue -> separate QUEUED per student -> SENT -> DELIVERED webhook
        UUID student2Id = createStudentWithInlineGuardian(
                adminToken, "Meera QR", "QR-002", "Parent Meera", "+919876543212"
        );
        mockMvc.perform(post("/api/v1/notifications/queue-students")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "studentIds": ["%s", "%s"],
                                  "message": "Dear {{guardian}}, reminder for {{student}} from {{centre}}."
                                }
                                """.formatted(studentId, student2Id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestedCount").value(2))
                .andExpect(jsonPath("$.queuedCount").value(2))
                .andExpect(jsonPath("$.failedCount").value(0));

        // Still only 2 sends captured before dispatch-now; 2 new items are in QUEUED state
        assertThat(CAPTURED_SENDS).hasSize(2);
        mockMvc.perform(get("/api/v1/notifications?eventType=MANUAL_STUDENT_MESSAGE&status=QUEUED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.queued").value(2))
                .andExpect(jsonPath("$.items.length()").value(2));

        // Dispatch queue -> sends 2 separate WhatsApp messages to each parent number
        mockMvc.perform(post("/api/v1/notifications/dispatch-now")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentCount").value(2))
                .andExpect(jsonPath("$.failedCount").value(0));

        assertThat(CAPTURED_SENDS).hasSize(4);
        CapturedBridgeSend sendStudent1 = CAPTURED_SENDS.get(2);
        CapturedBridgeSend sendStudent2 = CAPTURED_SENDS.get(3);
        assertThat(sendStudent1.to()).isEqualTo("+919876543211");
        assertThat(sendStudent1.message()).contains("Parent Rohan").contains("Rohan QR");
        assertThat(sendStudent2.to()).isEqualTo("+919876543212");
        assertThat(sendStudent2.message()).contains("Parent Meera").contains("Meera QR");

        // Simulate WhatsApp bridge forwarding DELIVERY_ACK webhook -> transitions SENT to DELIVERED
        String deliveryWebhook = """
                {
                  "object": "whatsapp_business_account",
                  "entry": [{
                    "id": "whatsapp-qr-bridge",
                    "changes": [{
                      "field": "messages",
                      "value": {
                        "messaging_product": "whatsapp",
                        "statuses": [
                          { "id": "%s", "status": "delivered", "timestamp": "1797597001" },
                          { "id": "%s", "status": "delivered", "timestamp": "1797597002" }
                        ]
                      }
                    }]
                  }]
                }
                """.formatted(sendStudent1.messageId(), sendStudent2.messageId());
        mockMvc.perform(post("/api/v1/webhooks/whatsapp")
                        .header("X-Hub-Signature-256", signHmac(deliveryWebhook))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(deliveryWebhook))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedUpdates").value(2));

        mockMvc.perform(get("/api/v1/notifications?eventType=MANUAL_STUDENT_MESSAGE&status=DELIVERED")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.delivered").value(2))
                .andExpect(jsonPath("$.items.length()").value(2));

        // 9. Disconnect clears session
        mockMvc.perform(post("/api/v1/notifications/whatsapp/disconnect")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISCONNECTED"));
    }

    private static String signHmac(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("test-whatsapp-webhook-secret-32-chars".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] digest = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        return "sha256=" + HexFormat.of().formatHex(digest);
    }

    private String fetchCurrentCentreId(String token) throws Exception {
        MvcResult res = mockMvc.perform(get("/api/v1/centre")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText();
    }

    private UUID createBatch(String token, String name, String grade) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/batches")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"grade\":\"" + grade + "\",\"subjects\":[\"Chemistry\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private void createTutorAccount(String token, String fullName, String email, UUID batchId) throws Exception {
        mockMvc.perform(post("/api/v1/centre/tutors")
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
                                """.formatted(fullName, email, batchId)))
                .andExpect(status().isCreated());
    }

    private UUID createStudentWithInlineGuardian(
            String token,
            String fullName,
            String admissionNo,
            String guardianName,
            String phone
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "%s",
                                  "admissionNumber": "%s",
                                  "grade": "Grade 12",
                                  "joiningDate": "2026-12-01",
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
                                        "consentStatus": "OPTED_IN",
                                        "consentSource": "ADMISSION_FORM",
                                        "preferredLanguage": "en"
                                      }
                                    }
                                  ]
                                }
                                """.formatted(fullName, admissionNo, guardianName, phone, phone)))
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

    private void finalizeSingleStudentAttendance(
            String token,
            UUID sessionId,
            UUID studentId,
            String attStatus
    ) throws Exception {
        mockMvc.perform(post("/api/v1/attendance/sessions/" + sessionId + "/finalize")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "expectedVersion": 0,
                                  "entries": [
                                    { "studentId": "%s", "status": "%s" }
                                  ]
                                }
                                """.formatted(studentId, attStatus)))
                .andExpect(status().isOk());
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
        String ip = "10.98." + Math.abs(email.hashCode() % 200) + ".1";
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
