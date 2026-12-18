package com.tutorflow.notification.service;

import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.common.error.ApiException;
import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.notification.config.WhatsAppBridgeProperties;
import com.tutorflow.notification.domain.WhatsAppConnectionStatus;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Unit tests for {@link WhatsAppBridgeClient} covering QR session lifecycle,
 * X-Bridge-Secret header propagation, and send error classification.
 */
class WhatsAppBridgeClientTest {

    @Test
    void connectStatusSendAndDisconnectForwardSecretHeaderAndParsePayloads() {
        UUID tenantId = UUID.randomUUID();
        WhatsAppBridgeProperties props = new WhatsAppBridgeProperties(true, "http://localhost:3001", "bridge-sec", 10);
        RestClient.Builder builder = RestClient.builder().baseUrl(props.resolvedBaseUrl());
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        WhatsAppBridgeClient client = new WhatsAppBridgeClient(props, builder.build(), new ObjectMapper());

        server.expect(requestTo("http://localhost:3001/sessions/" + tenantId + "/connect"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Bridge-Secret", "bridge-sec"))
                .andRespond(withSuccess(
                        """
                        {"tenantId":"%s","status":"QR_READY","qrCodeDataUrl":"data:image/png;base64,AAA"}
                        """.formatted(tenantId),
                        MediaType.APPLICATION_JSON
                ));

        server.expect(requestTo("http://localhost:3001/sessions/" + tenantId + "/status"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Bridge-Secret", "bridge-sec"))
                .andRespond(withSuccess(
                        """
                        {"tenantId":"%s","status":"CONNECTED","phoneNumber":"+919876500001","displayName":"Beacon Academy"}
                        """.formatted(tenantId),
                        MediaType.APPLICATION_JSON
                ));

        server.expect(requestTo("http://localhost:3001/sessions/" + tenantId + "/send"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Bridge-Secret", "bridge-sec"))
                .andExpect(jsonPath("$.to", is("+919876543210")))
                .andExpect(jsonPath("$.message", is("Hello, Aarav was marked absent.")))
                .andRespond(withSuccess(
                        "{\"ok\":true,\"messageId\":\"waqr.12345\"}",
                        MediaType.APPLICATION_JSON
                ));

        server.expect(requestTo("http://localhost:3001/sessions/" + tenantId + "/disconnect"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Bridge-Secret", "bridge-sec"))
                .andRespond(withSuccess(
                        """
                        {"tenantId":"%s","status":"DISCONNECTED"}
                        """.formatted(tenantId),
                        MediaType.APPLICATION_JSON
                ));

        WhatsAppBridgeClient.BridgeSessionPayload connectRes = client.connect(tenantId);
        assertThat(connectRes.status()).isEqualTo(WhatsAppConnectionStatus.QR_READY);
        assertThat(connectRes.qrCodeDataUrl()).isEqualTo("data:image/png;base64,AAA");

        WhatsAppBridgeClient.BridgeSessionPayload statusRes = client.getStatus(tenantId);
        assertThat(statusRes.status()).isEqualTo(WhatsAppConnectionStatus.CONNECTED);
        assertThat(statusRes.phoneNumber()).isEqualTo("+919876500001");

        WhatsAppGateway.SendResult sendRes = client.sendText(tenantId, "+919876543210", "Hello, Aarav was marked absent.");
        assertThat(sendRes.accepted()).isTrue();
        assertThat(sendRes.providerMessageId()).isEqualTo("waqr.12345");

        WhatsAppBridgeClient.BridgeSessionPayload discRes = client.disconnect(tenantId);
        assertThat(discRes.status()).isEqualTo(WhatsAppConnectionStatus.DISCONNECTED);

        server.verify();
    }

    @Test
    void classifiesNotConnectedAsTransientAndNoWhatsAppAccountAsPermanent() {
        UUID tenantId = UUID.randomUUID();
        WhatsAppBridgeProperties props = new WhatsAppBridgeProperties(true, "http://localhost:3001", "", 10);
        RestClient.Builder builder = RestClient.builder().baseUrl(props.resolvedBaseUrl());
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        WhatsAppBridgeClient client = new WhatsAppBridgeClient(props, builder.build(), new ObjectMapper());

        server.expect(requestTo("http://localhost:3001/sessions/" + tenantId + "/send"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"WHATSAPP_QR_NOT_CONNECTED\",\"message\":\"Scan QR first\"}"));

        server.expect(requestTo("http://localhost:3001/sessions/" + tenantId + "/send"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"NO_WHATSAPP_ACCOUNT\",\"message\":\"Not on WhatsApp\"}"));

        WhatsAppGateway.SendResult notConnected = client.sendText(tenantId, "+919876543210", "Hi");
        assertThat(notConnected.accepted()).isFalse();
        assertThat(notConnected.retryable()).isTrue();
        assertThat(notConnected.errorCode()).isEqualTo("WHATSAPP_QR_NOT_CONNECTED");

        WhatsAppGateway.SendResult noAccount = client.sendText(tenantId, "+919876543210", "Hi");
        assertThat(noAccount.accepted()).isFalse();
        assertThat(noAccount.retryable()).isFalse();
        assertThat(noAccount.errorCode()).isEqualTo("NO_WHATSAPP_ACCOUNT");

        server.verify();
    }

    @Test
    void disabledBridgeRejectsConnectAndSendCleanly() {
        UUID tenantId = UUID.randomUUID();
        WhatsAppBridgeProperties props = new WhatsAppBridgeProperties(false, "http://localhost:3001", "", 10);
        WhatsAppBridgeClient client = new WhatsAppBridgeClient(props, RestClient.builder().build(), new ObjectMapper());

        assertThatThrownBy(() -> client.connect(tenantId))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));

        WhatsAppGateway.SendResult res = client.sendText(tenantId, "+919876543210", "Hi");
        assertThat(res.accepted()).isFalse();
        assertThat(res.errorCode()).isEqualTo("WHATSAPP_BRIDGE_DISABLED");
    }
}
