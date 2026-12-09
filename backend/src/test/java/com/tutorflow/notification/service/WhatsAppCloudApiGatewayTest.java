package com.tutorflow.notification.service;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorflow.notification.config.WhatsAppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Unit tests for {@link WhatsAppCloudApiGateway} covering sandbox mode,
 * Meta Graph API template payload serialization, and HTTP/provider error classification.
 */
class WhatsAppCloudApiGatewayTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void sandboxModeReturnsAcceptedWithoutHttpCall() {
        WhatsAppProperties props = new WhatsAppProperties(
                "SANDBOX", "https://graph.facebook.com/v21.0", "", "", "", "", false, 3, 30
        );
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        WhatsAppCloudApiGateway gateway = new WhatsAppCloudApiGateway(props, builder, new ObjectMapper(), FIXED_CLOCK);

        WhatsAppGateway.SendResult result = gateway.sendTemplate(sampleCommand());

        assertThat(result.accepted()).isTrue();
        assertThat(result.httpStatus()).isEqualTo(200);
        assertThat(result.providerMessageId()).startsWith("wamid.sandbox.");
        server.verify();
    }

    @Test
    void cloudApiSendsBearerTokenAndTemplatePayloadAndParsesMessageId() {
        WhatsAppProperties props = new WhatsAppProperties(
                "CLOUD_API", "https://graph.facebook.com/v21.0", "phone-123", "secret-token", "app-sec", "verify",
                false, 3, 30
        );
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        WhatsAppCloudApiGateway gateway = new WhatsAppCloudApiGateway(props, builder, new ObjectMapper(), FIXED_CLOCK);

        server.expect(requestTo("https://graph.facebook.com/v21.0/phone-123/messages"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer secret-token"))
                .andExpect(jsonPath("$.messaging_product", is("whatsapp")))
                .andExpect(jsonPath("$.to", is("919876543210")))
                .andExpect(jsonPath("$.type", is("template")))
                .andExpect(jsonPath("$.template.name", is("tutorflow_absent_alert")))
                .andExpect(jsonPath("$.template.language.code", is("en")))
                .andExpect(jsonPath("$.template.components[0].parameters[0].text", is("Aarav")))
                .andRespond(withSuccess(
                        "{\"messaging_product\":\"whatsapp\",\"messages\":[{\"id\":\"wamid.HBgMOTE5ODc2NTQzMjEw\"}]}",
                        MediaType.APPLICATION_JSON
                ));

        WhatsAppGateway.SendResult result = gateway.sendTemplate(sampleCommand());

        assertThat(result.accepted()).isTrue();
        assertThat(result.providerMessageId()).isEqualTo("wamid.HBgMOTE5ODc2NTQzMjEw");
        server.verify();
    }

    @Test
    void cloudApiMissingCredentialsReturnsPermanentInvalidCredentials() {
        WhatsAppProperties props = new WhatsAppProperties(
                "CLOUD_API", "https://graph.facebook.com/v21.0", "", "", "app-sec", "verify", false, 3, 30
        );
        WhatsAppCloudApiGateway gateway = new WhatsAppCloudApiGateway(
                props, RestClient.builder(), new ObjectMapper(), FIXED_CLOCK
        );

        WhatsAppGateway.SendResult result = gateway.sendTemplate(sampleCommand());

        assertThat(result.accepted()).isFalse();
        assertThat(result.retryable()).isFalse();
        assertThat(result.errorCode()).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void cloudApiClassifiesRateLimitAndOutageAsTransientAndMetaCodesAsPermanent() {
        WhatsAppProperties props = new WhatsAppProperties(
                "CLOUD_API", "https://graph.facebook.com/v21.0", "phone-123", "secret-token", "app-sec", "verify",
                false, 3, 30
        );
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        WhatsAppCloudApiGateway gateway = new WhatsAppCloudApiGateway(props, builder, new ObjectMapper(), FIXED_CLOCK);

        HttpHeaders rateHeaders = new HttpHeaders();
        rateHeaders.set(HttpHeaders.RETRY_AFTER, "45");
        server.expect(requestTo("https://graph.facebook.com/v21.0/phone-123/messages"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .headers(rateHeaders)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":80007,\"message\":\"Rate limit exceeded\"}}"));

        server.expect(requestTo("https://graph.facebook.com/v21.0/phone-123/messages"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        server.expect(requestTo("https://graph.facebook.com/v21.0/phone-123/messages"))
                .andRespond(withException(new IOException("Connection timed out")));

        server.expect(requestTo("https://graph.facebook.com/v21.0/phone-123/messages"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":190,\"message\":\"Invalid OAuth access token\"}}"));

        server.expect(requestTo("https://graph.facebook.com/v21.0/phone-123/messages"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":132001,\"message\":\"Template name does not exist in translation\"}}"));

        server.expect(requestTo("https://graph.facebook.com/v21.0/phone-123/messages"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"error\":{\"code\":131026,\"message\":\"Message undeliverable\"}}"));

        WhatsAppGateway.SendResult r429 = gateway.sendTemplate(sampleCommand());
        assertThat(r429.retryable()).isTrue();
        assertThat(r429.errorCode()).isEqualTo("RATE_LIMITED");
        assertThat(r429.retryAfterAt()).isEqualTo(FIXED_CLOCK.instant().plusSeconds(45));

        WhatsAppGateway.SendResult r503 = gateway.sendTemplate(sampleCommand());
        assertThat(r503.retryable()).isTrue();
        assertThat(r503.errorCode()).isEqualTo("PROVIDER_OUTAGE");

        WhatsAppGateway.SendResult rNet = gateway.sendTemplate(sampleCommand());
        assertThat(rNet.retryable()).isTrue();
        assertThat(rNet.errorCode()).isEqualTo("PROVIDER_OUTAGE");

        WhatsAppGateway.SendResult r401 = gateway.sendTemplate(sampleCommand());
        assertThat(r401.retryable()).isFalse();
        assertThat(r401.errorCode()).isEqualTo("INVALID_CREDENTIALS");

        WhatsAppGateway.SendResult rTpl = gateway.sendTemplate(sampleCommand());
        assertThat(rTpl.retryable()).isFalse();
        assertThat(rTpl.errorCode()).isEqualTo("UNAPPROVED_TEMPLATE");

        WhatsAppGateway.SendResult rNoWa = gateway.sendTemplate(sampleCommand());
        assertThat(rNoWa.retryable()).isFalse();
        assertThat(rNoWa.errorCode()).isEqualTo("NO_WHATSAPP_ACCOUNT");

        server.verify();
    }

    private WhatsAppGateway.SendTemplateCommand sampleCommand() {
        return new WhatsAppGateway.SendTemplateCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "+919876543210",
                "tutorflow_absent_alert",
                "en",
                List.of("Aarav", "Maths Core", "2026-12-08", "Beacon Academy")
        );
    }
}
