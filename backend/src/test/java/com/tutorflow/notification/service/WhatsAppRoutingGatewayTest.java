package com.tutorflow.notification.service;

import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.audit.service.AuditRecorder;
import com.tutorflow.notification.config.WhatsAppBridgeProperties;
import com.tutorflow.notification.config.WhatsAppProperties;
import com.tutorflow.notification.domain.WhatsAppConnectionStatus;
import com.tutorflow.notification.domain.WhatsAppSession;
import com.tutorflow.notification.repository.WhatsAppSessionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Unit tests for {@link WhatsAppRoutingGateway} verifying mode-based routing
 * between Sandbox, connected WhatsApp QR Bridge, and Meta Cloud API.
 */
class WhatsAppRoutingGatewayTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);

    @Test
    void sandboxWithConnectedQrRoutesRenderedMessageToBridge() {
        UUID tenantId = UUID.randomUUID();
        WhatsAppProperties waProps = new WhatsAppProperties(
                "SANDBOX", "https://graph.facebook.com/v21.0", "", "", "", "", false, 3, 30
        );
        WhatsAppBridgeProperties bridgeProps = new WhatsAppBridgeProperties(true, "http://localhost:3001", "", 10);

        RestClient.Builder bridgeBuilder = RestClient.builder().baseUrl(bridgeProps.resolvedBaseUrl());
        MockRestServiceServer bridgeServer = MockRestServiceServer.bindTo(bridgeBuilder).build();
        WhatsAppBridgeClient bridgeClient = new WhatsAppBridgeClient(bridgeProps, bridgeBuilder.build(), new ObjectMapper());
        WhatsAppCloudApiGateway cloudGateway = new WhatsAppCloudApiGateway(waProps, RestClient.builder(), new ObjectMapper(), FIXED_CLOCK);

        WhatsAppSessionService sessionService = stubSessionService(tenantId, true, bridgeClient, bridgeProps, waProps);

        bridgeServer.expect(requestTo("http://localhost:3001/sessions/" + tenantId + "/send"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.to", is("+919876543210")))
                .andExpect(jsonPath("$.message", is("Hello Aarav absent today.")))
                .andRespond(withSuccess("{\"ok\":true,\"messageId\":\"waqr.test.1\"}", MediaType.APPLICATION_JSON));

        WhatsAppRoutingGateway gateway = new WhatsAppRoutingGateway(waProps, cloudGateway, bridgeClient, sessionService);
        WhatsAppGateway.SendResult res = gateway.sendTemplate(new WhatsAppGateway.SendTemplateCommand(
                tenantId,
                UUID.randomUUID(),
                "+919876543210",
                "tutorflow_absent_alert",
                "en",
                List.of("Aarav"),
                "Hello Aarav absent today."
        ));

        assertThat(res.accepted()).isTrue();
        assertThat(res.providerMessageId()).isEqualTo("waqr.test.1");
        bridgeServer.verify();
    }

    @Test
    void sandboxWithoutConnectedQrFallsBackToSandboxGateway() {
        UUID tenantId = UUID.randomUUID();
        WhatsAppProperties waProps = new WhatsAppProperties(
                "SANDBOX", "https://graph.facebook.com/v21.0", "", "", "", "", false, 3, 30
        );
        WhatsAppBridgeProperties bridgeProps = new WhatsAppBridgeProperties(true, "http://localhost:3001", "", 10);

        WhatsAppBridgeClient bridgeClient = new WhatsAppBridgeClient(bridgeProps, RestClient.builder().build(), new ObjectMapper());
        WhatsAppCloudApiGateway cloudGateway = new WhatsAppCloudApiGateway(waProps, RestClient.builder(), new ObjectMapper(), FIXED_CLOCK);
        WhatsAppSessionService sessionService = stubSessionService(tenantId, false, bridgeClient, bridgeProps, waProps);

        WhatsAppRoutingGateway gateway = new WhatsAppRoutingGateway(waProps, cloudGateway, bridgeClient, sessionService);
        WhatsAppGateway.SendResult res = gateway.sendTemplate(new WhatsAppGateway.SendTemplateCommand(
                tenantId, UUID.randomUUID(), "+919876543210", "tpl", "en", List.of("Aarav"), "Body"
        ));

        assertThat(res.accepted()).isTrue();
        assertThat(res.providerMessageId()).startsWith("wamid.sandbox.");
    }

    @Test
    void qrBridgeModeAlwaysRoutesThroughBridge() {
        UUID tenantId = UUID.randomUUID();
        WhatsAppProperties waProps = new WhatsAppProperties(
                "QR_BRIDGE", "https://graph.facebook.com/v21.0", "", "", "", "", false, 3, 30
        );
        WhatsAppBridgeProperties bridgeProps = new WhatsAppBridgeProperties(true, "http://localhost:3001", "", 10);

        RestClient.Builder bridgeBuilder = RestClient.builder().baseUrl(bridgeProps.resolvedBaseUrl());
        MockRestServiceServer bridgeServer = MockRestServiceServer.bindTo(bridgeBuilder).build();
        WhatsAppBridgeClient bridgeClient = new WhatsAppBridgeClient(bridgeProps, bridgeBuilder.build(), new ObjectMapper());
        WhatsAppCloudApiGateway cloudGateway = new WhatsAppCloudApiGateway(waProps, RestClient.builder(), new ObjectMapper(), FIXED_CLOCK);
        WhatsAppSessionService sessionService = stubSessionService(tenantId, false, bridgeClient, bridgeProps, waProps);

        bridgeServer.expect(requestTo("http://localhost:3001/sessions/" + tenantId + "/send"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.message", is("Aarav Math")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"WHATSAPP_QR_NOT_CONNECTED\",\"message\":\"Not linked\"}"));

        WhatsAppRoutingGateway gateway = new WhatsAppRoutingGateway(waProps, cloudGateway, bridgeClient, sessionService);
        WhatsAppGateway.SendResult res = gateway.sendTemplate(new WhatsAppGateway.SendTemplateCommand(
                tenantId, UUID.randomUUID(), "+919876543210", "tpl", "en", List.of("Aarav", "Math")
        ));

        assertThat(res.accepted()).isFalse();
        assertThat(res.retryable()).isTrue();
        assertThat(res.errorCode()).isEqualTo("WHATSAPP_QR_NOT_CONNECTED");
        bridgeServer.verify();
    }

    @Test
    void cloudApiModeAlwaysRoutesThroughCloudApiGateway() {
        UUID tenantId = UUID.randomUUID();
        WhatsAppProperties waProps = new WhatsAppProperties(
                "CLOUD_API", "https://graph.facebook.com/v21.0", "pid", "tok", "sec", "ver", false, 3, 30
        );
        WhatsAppBridgeProperties bridgeProps = new WhatsAppBridgeProperties(true, "http://localhost:3001", "", 10);

        RestClient.Builder cloudBuilder = RestClient.builder();
        MockRestServiceServer cloudServer = MockRestServiceServer.bindTo(cloudBuilder).build();
        WhatsAppCloudApiGateway cloudGateway = new WhatsAppCloudApiGateway(waProps, cloudBuilder, new ObjectMapper(), FIXED_CLOCK);
        WhatsAppBridgeClient bridgeClient = new WhatsAppBridgeClient(bridgeProps, RestClient.builder().build(), new ObjectMapper());
        WhatsAppSessionService sessionService = stubSessionService(tenantId, true, bridgeClient, bridgeProps, waProps);

        cloudServer.expect(requestTo("https://graph.facebook.com/v21.0/pid/messages"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        "{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.cloud.1\"}]}",
                        MediaType.APPLICATION_JSON
                ));

        WhatsAppRoutingGateway gateway = new WhatsAppRoutingGateway(waProps, cloudGateway, bridgeClient, sessionService);
        WhatsAppGateway.SendResult res = gateway.sendTemplate(new WhatsAppGateway.SendTemplateCommand(
                tenantId, UUID.randomUUID(), "+919876543210", "tpl", "en", List.of("Aarav"), "Body"
        ));

        assertThat(res.accepted()).isTrue();
        assertThat(res.providerMessageId()).isEqualTo("wamid.cloud.1");
        cloudServer.verify();
    }

    private static WhatsAppSessionService stubSessionService(
            UUID targetTenantId,
            boolean connected,
            WhatsAppBridgeClient bridgeClient,
            WhatsAppBridgeProperties bridgeProps,
            WhatsAppProperties waProps
    ) {
        WhatsAppSessionRepository repo = (WhatsAppSessionRepository) Proxy.newProxyInstance(
                WhatsAppSessionRepository.class.getClassLoader(),
                new Class<?>[]{WhatsAppSessionRepository.class},
                (proxy, method, args) -> {
                    if ("findByTenantId".equals(method.getName()) && args != null && targetTenantId.equals(args[0])) {
                        WhatsAppSession s = new WhatsAppSession();
                        s.setTenantId(targetTenantId);
                        s.setStatus(connected ? WhatsAppConnectionStatus.CONNECTED : WhatsAppConnectionStatus.DISCONNECTED);
                        return Optional.of(s);
                    }
                    return Optional.empty();
                }
        );
        return new WhatsAppSessionService(repo, bridgeClient, bridgeProps, waProps, (AuditRecorder) null, FIXED_CLOCK) {
            @Override
            public boolean isTenantQrConnected(UUID tenantId) {
                return connected && targetTenantId.equals(tenantId);
            }
        };
    }
}
