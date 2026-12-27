import crypto from 'node:crypto';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import pino from 'pino';
import { createBaileysSocketFactory, WhatsAppSessionManager } from './sessionManager.mjs';
import { createBridgeServer } from './server.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const port = Number(process.env.PORT || 3001);
const host = process.env.HOST || '127.0.0.1';
const sessionsDir = process.env.WHATSAPP_SESSIONS_DIR || path.resolve(__dirname, '../sessions');
const bridgeSecret = process.env.WHATSAPP_BRIDGE_SECRET || '';
const backendBaseUrl = (process.env.TUTORFLOW_BACKEND_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');
const webhookSecret = process.env.TUTORFLOW_WHATSAPP_APP_SECRET || 'dev-whatsapp-webhook-secret';

const logger = pino({ level: process.env.LOG_LEVEL || 'info' });

async function forwardStatusWebhook({ messageId, status, timestamp }) {
  const payload = JSON.stringify({
    object: 'whatsapp_business_account',
    entry: [
      {
        id: 'whatsapp-qr-bridge',
        changes: [
          {
            field: 'messages',
            value: {
              messaging_product: 'whatsapp',
              statuses: [
                {
                  id: messageId,
                  status,
                  timestamp,
                },
              ],
            },
          },
        ],
      },
    ],
  });

  const signature =
    'sha256=' +
    crypto.createHmac('sha256', webhookSecret).update(payload, 'utf8').digest('hex');

  const res = await fetch(`${backendBaseUrl}/api/v1/webhooks/whatsapp`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'X-Hub-Signature-256': signature,
    },
    body: payload,
  });

  if (!res.ok) {
    const body = await res.text().catch(() => '');
    logger.warn({ status: res.status, messageId, waStatus: status, body }, 'Backend webhook returned non-2xx');
  }
}

async function forwardInboundWebhook({ messageId, fromPhone, textBody, timestamp }) {
  const payload = JSON.stringify({
    object: 'whatsapp_business_account',
    entry: [
      {
        id: 'whatsapp-qr-bridge',
        changes: [
          {
            field: 'messages',
            value: {
              messaging_product: 'whatsapp',
              messages: [
                {
                  id: messageId,
                  from: fromPhone,
                  timestamp,
                  type: 'text',
                  text: { body: textBody },
                },
              ],
            },
          },
        ],
      },
    ],
  });

  const signature =
    'sha256=' +
    crypto.createHmac('sha256', webhookSecret).update(payload, 'utf8').digest('hex');

  const res = await fetch(`${backendBaseUrl}/api/v1/webhooks/whatsapp`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'X-Hub-Signature-256': signature,
    },
    body: payload,
  });

  if (!res.ok) {
    const body = await res.text().catch(() => '');
    logger.warn({ status: res.status, fromPhone, body }, 'Backend inbound chatbot webhook returned non-2xx');
  }
}

const socketFactory = createBaileysSocketFactory({ sessionsDir, logger });
const sessionManager = new WhatsAppSessionManager({
  sessionsDir,
  socketFactory,
  onMessageStatusUpdate: forwardStatusWebhook,
  onInboundMessage: forwardInboundWebhook,
  logger,
});
const server = createBridgeServer({ sessionManager, bridgeSecret });

server.listen(port, host, async () => {
  logger.info({ host, port, sessionsDir, backendBaseUrl }, 'TutorFlow WhatsApp QR Bridge listening');
  const restored = await sessionManager.restorePersistedSessions();
  if (restored.length > 0) {
    logger.info({ restored }, 'Restored persisted WhatsApp QR sessions');
  }
});
