package com.tutorflow.notification.service;

import com.tutorflow.notification.config.WhatsAppProperties;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * Primary {@link WhatsAppGateway} routing queued messages to:
 * <ul>
 *     <li>Meta Cloud API when {@code tutorflow.whatsapp.mode=CLOUD_API}</li>
 *     <li>WhatsApp Web QR Bridge when {@code tutorflow.whatsapp.mode=QR_BRIDGE}
 *         or when the centre has an active {@code CONNECTED} QR session in {@code SANDBOX} mode</li>
 *     <li>Built-in offline sandbox when {@code SANDBOX} mode has no connected QR session</li>
 * </ul>
 */
@Primary
@Service
public class WhatsAppRoutingGateway implements WhatsAppGateway {

    private final WhatsAppProperties properties;
    private final WhatsAppCloudApiGateway cloudApiGateway;
    private final WhatsAppBridgeClient bridgeClient;
    private final WhatsAppSessionService sessionService;

    public WhatsAppRoutingGateway(
            WhatsAppProperties properties,
            WhatsAppCloudApiGateway cloudApiGateway,
            WhatsAppBridgeClient bridgeClient,
            WhatsAppSessionService sessionService
    ) {
        this.properties = properties;
        this.cloudApiGateway = cloudApiGateway;
        this.bridgeClient = bridgeClient;
        this.sessionService = sessionService;
    }

    @Override
    public SendResult sendTemplate(SendTemplateCommand command) {
        if (properties.isCloudApiMode()) {
            return cloudApiGateway.sendTemplate(command);
        }

        boolean explicitQrBridgeMode = "QR_BRIDGE".equalsIgnoreCase(properties.mode());
        if (explicitQrBridgeMode || sessionService.isTenantQrConnected(command.tenantId())) {
            return bridgeClient.sendText(
                    command.tenantId(),
                    command.recipientPhone(),
                    command.resolvedTextMessage()
            );
        }

        return cloudApiGateway.sendTemplate(command);
    }
}
