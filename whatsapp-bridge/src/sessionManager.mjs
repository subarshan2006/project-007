import fs from 'node:fs/promises';
import path from 'node:path';
import pino from 'pino';
import QRCode from 'qrcode';
import makeWASocket, {
  DisconnectReason,
  fetchLatestBaileysVersion,
  useMultiFileAuthState,
} from '@whiskeysockets/baileys';

const TENANT_ID_PATTERN = /^[a-zA-Z0-9_-]{1,80}$/;

/**
 * Extracts an E.164-formatted phone number from a Baileys JID like "919876543210:12@s.whatsapp.net".
 */
export function extractPhoneFromJid(jid) {
  if (!jid || typeof jid !== 'string') {
    return null;
  }
  const userPart = jid.split('@')[0] || '';
  const digits = userPart.split(':')[0].replace(/\D/g, '');
  return digits ? `+${digits}` : null;
}

/**
 * Normalizes a phone string into digits suitable for WhatsApp JID construction.
 */
export function normalizePhoneDigits(phone) {
  if (!phone || typeof phone !== 'string') {
    return '';
  }
  return phone.replace(/\D/g, '');
}

/**
 * Extracts a country calling prefix (e.g., "91") from a linked E.164 phone when it has >10 digits.
 */
export function extractCountryCode(linkedPhone, fallback = '91') {
  const digits = normalizePhoneDigits(linkedPhone);
  if (digits.length > 10) {
    return digits.slice(0, digits.length - 10);
  }
  return fallback;
}

/**
 * Builds ordered candidate digit strings for WhatsApp lookup/delivery.
 * Handles 10-digit local numbers (or 0-prefixed 11-digit numbers) by prepending the centre's country code.
 */
export function buildCandidateDigits(rawPhone, linkedPhone, defaultCountryCode = '91') {
  const trimmed = typeof rawPhone === 'string' ? rawPhone.trim() : '';
  const digits = normalizePhoneDigits(trimmed);
  if (!digits) {
    return [];
  }
  const hasPlus = trimmed.startsWith('+');
  const candidates = [];
  const cc = extractCountryCode(linkedPhone, defaultCountryCode);

  if (!hasPlus && digits.length === 11 && digits.startsWith('0') && cc) {
    candidates.push(`${cc}${digits.slice(1)}`);
  } else if (!hasPlus && digits.length === 10 && cc) {
    candidates.push(`${cc}${digits}`);
  }
  if (!candidates.includes(digits)) {
    candidates.push(digits);
  }
  return candidates;
}

/**
 * Maps Baileys WAMessageStatus numeric/string values to Meta-compatible webhook status strings.
 */
export function mapWaStatusToWebhookStatus(waStatus) {
  if (waStatus === 2 || waStatus === 'SERVER_ACK') return 'sent';
  if (waStatus === 3 || waStatus === 'DELIVERY_ACK') return 'delivered';
  if (waStatus === 4 || waStatus === 'READ' || waStatus === 5 || waStatus === 'PLAYED') return 'read';
  if (waStatus === 0 || waStatus === 'ERROR') return 'failed';
  return null;
}

/**
 * Creates the default Baileys socket factory backed by multi-file auth state on disk.
 */
export function createBaileysSocketFactory({ sessionsDir, logger }) {
  const baseLogger = logger || pino({ level: process.env.LOG_LEVEL || 'warn' });

  return async function openBaileysSocket(tenantId, handlers) {
    const authDir = path.join(sessionsDir, tenantId);
    await fs.mkdir(authDir, { recursive: true });
    const { state, saveCreds } = await useMultiFileAuthState(authDir);

    let version;
    try {
      const latest = await fetchLatestBaileysVersion();
      version = latest.version;
    } catch {
      version = undefined;
    }

    const sock = makeWASocket({
      ...(version ? { version } : {}),
      auth: state,
      logger: baseLogger.child({ tenantId }),
      printQRInTerminal: false,
      browser: ['TutorFlow', 'Chrome', '1.0.0'],
      syncFullHistory: false,
    });

    sock.ev.on('creds.update', saveCreds);
    sock.ev.on('connection.update', (update) => handlers.onConnectionUpdate(update));
    sock.ev.on('messages.update', (updates) => handlers.onMessagesUpdate?.(updates));
    sock.ev.on('messages.upsert', (upsert) => handlers.onMessagesUpsert?.(upsert));

    return sock;
  };
}

/**
 * Manages per-tenant WhatsApp Web QR sessions, reconnection, and outbound text delivery.
 */
export class WhatsAppSessionManager {
  constructor({
    sessionsDir,
    socketFactory,
    qrGenerator = (qrText) => QRCode.toDataURL(qrText, { width: 280, margin: 2 }),
    onMessageStatusUpdate = null,
    onInboundMessage = null,
    defaultCountryCode = process.env.DEFAULT_COUNTRY_CODE || '91',
    logger = console,
    reconnectDelayMs = 1500,
    loggedOutCode = DisconnectReason.loggedOut,
  }) {
    this.sessionsDir = sessionsDir;
    this.socketFactory = socketFactory;
    this.qrGenerator = qrGenerator;
    this.onMessageStatusUpdate = onMessageStatusUpdate;
    this.onInboundMessage = onInboundMessage;
    this.defaultCountryCode = defaultCountryCode;
    this.logger = logger;
    this.reconnectDelayMs = reconnectDelayMs;
    this.loggedOutCode = loggedOutCode;
    this.sessions = new Map();
  }

  validateTenantId(tenantId) {
    if (!tenantId || !TENANT_ID_PATTERN.test(tenantId)) {
      const err = new Error('Invalid tenantId format.');
      err.statusCode = 400;
      err.code = 'INVALID_TENANT_ID';
      throw err;
    }
  }

  getOrInitState(tenantId) {
    this.validateTenantId(tenantId);
    let entry = this.sessions.get(tenantId);
    if (!entry) {
      entry = {
        tenantId,
        status: 'DISCONNECTED',
        qrCodeDataUrl: null,
        qrRaw: null,
        phoneNumber: null,
        displayName: null,
        lastError: null,
        updatedAt: new Date().toISOString(),
        sock: null,
        manualDisconnect: false,
        reconnectTimer: null,
        connectingPromise: null,
      };
      this.sessions.set(tenantId, entry);
    }
    return entry;
  }

  toPublicStatus(entry) {
    return {
      tenantId: entry.tenantId,
      status: entry.status,
      qrCodeDataUrl: entry.qrCodeDataUrl,
      phoneNumber: entry.phoneNumber,
      displayName: entry.displayName,
      lastError: entry.lastError,
      updatedAt: entry.updatedAt,
    };
  }

  getStatus(tenantId) {
    const entry = this.getOrInitState(tenantId);
    return this.toPublicStatus(entry);
  }

  async connect(tenantId) {
    const entry = this.getOrInitState(tenantId);
    if (entry.status === 'CONNECTED' && entry.sock) {
      return this.toPublicStatus(entry);
    }
    if (entry.status === 'QR_READY' && entry.qrCodeDataUrl && entry.sock) {
      return this.toPublicStatus(entry);
    }
    if (entry.connectingPromise) {
      await entry.connectingPromise;
      return this.toPublicStatus(entry);
    }

    entry.manualDisconnect = false;
    entry.lastError = null;
    entry.status = 'CONNECTING';
    entry.updatedAt = new Date().toISOString();

    entry.connectingPromise = this.#openSocket(entry).finally(() => {
      entry.connectingPromise = null;
    });

    await entry.connectingPromise;
    return this.toPublicStatus(entry);
  }

  async #openSocket(entry) {
    if (entry.reconnectTimer) {
      clearTimeout(entry.reconnectTimer);
      entry.reconnectTimer = null;
    }

    const oldSock = entry.sock;
    if (oldSock && typeof oldSock.end === 'function') {
      try {
        oldSock.end(undefined);
      } catch {
        // Ignore cleanup errors on previous socket
      }
    }

    try {
      const sock = await this.socketFactory(entry.tenantId, {
        onConnectionUpdate: (update) => {
          void this.#handleConnectionUpdate(entry, sock, update);
        },
        onMessagesUpdate: (updates) => {
          void this.#handleMessagesUpdate(entry, updates);
        },
        onMessagesUpsert: (upsert) => {
          void this.#handleMessagesUpsert(entry, upsert);
        },
      });
      entry.sock = sock;
    } catch (err) {
      entry.status = 'ERROR';
      entry.lastError = err?.message || 'Failed to initialize WhatsApp Web socket.';
      entry.updatedAt = new Date().toISOString();
    }
  }

  async #handleMessagesUpdate(entry, updates) {
    if (!this.onMessageStatusUpdate || !Array.isArray(updates)) {
      return;
    }
    for (const item of updates) {
      const key = item?.key;
      const waStatus = item?.update?.status;
      if (!key?.fromMe || !key?.id || waStatus === undefined || waStatus === null) {
        continue;
      }
      const mappedStatus = mapWaStatusToWebhookStatus(waStatus);
      if (!mappedStatus) {
        continue;
      }
      try {
        await this.onMessageStatusUpdate({
          tenantId: entry.tenantId,
          messageId: key.id,
          status: mappedStatus,
          timestamp: String(Math.floor(Date.now() / 1000)),
        });
      } catch (err) {
        this.logger.warn?.({ tenantId: entry.tenantId, messageId: key.id, err: err?.message }, 'Failed forwarding message status update');
      }
    }
  }

  async #handleMessagesUpsert(entry, upsert) {
    if (!this.onInboundMessage || !upsert || upsert.type !== 'notify' || !Array.isArray(upsert.messages)) {
      return;
    }
    for (const msg of upsert.messages) {
      const key = msg?.key;
      const remoteJid = key?.remoteJid || '';
      if (!key || key.fromMe || !remoteJid || remoteJid.endsWith('@g.us') || remoteJid === 'status@broadcast') {
        continue;
      }
      const textBody =
        msg?.message?.conversation ||
        msg?.message?.extendedTextMessage?.text ||
        '';
      if (!textBody || !textBody.trim()) {
        continue;
      }
      const senderPhone = extractPhoneFromJid(remoteJid);
      if (!senderPhone) {
        continue;
      }
      try {
        await this.onInboundMessage({
          tenantId: entry.tenantId,
          messageId: key.id || `in-${Date.now()}`,
          fromPhone: senderPhone,
          textBody: textBody.trim(),
          timestamp: String(msg.messageTimestamp || Math.floor(Date.now() / 1000)),
        });
      } catch (err) {
        this.logger.warn?.({ tenantId: entry.tenantId, fromPhone: senderPhone, err: err?.message }, 'Failed forwarding inbound parent WhatsApp message');
      }
    }
  }

  async #handleConnectionUpdate(entry, sock, update) {
    if (entry.sock !== sock) {
      return;
    }
    const { connection, lastDisconnect, qr } = update || {};

    if (qr) {
      try {
        const dataUrl = await this.qrGenerator(qr);
        entry.status = 'QR_READY';
        entry.qrRaw = qr;
        entry.qrCodeDataUrl = dataUrl;
        entry.lastError = null;
        entry.updatedAt = new Date().toISOString();
      } catch (err) {
        entry.status = 'ERROR';
        entry.lastError = 'Failed to generate QR code: ' + (err?.message || 'unknown error');
        entry.updatedAt = new Date().toISOString();
      }
    }

    if (connection === 'open') {
      entry.status = 'CONNECTED';
      entry.qrCodeDataUrl = null;
      entry.qrRaw = null;
      entry.phoneNumber = extractPhoneFromJid(sock?.user?.id) || entry.phoneNumber;
      entry.displayName = sock?.user?.name || entry.displayName;
      entry.lastError = null;
      entry.updatedAt = new Date().toISOString();
    } else if (connection === 'close') {
      const statusCode = lastDisconnect?.error?.output?.statusCode;
      const isLoggedOut = statusCode === this.loggedOutCode;
      const reasonMsg = lastDisconnect?.error?.message || null;

      entry.sock = null;
      entry.qrCodeDataUrl = null;
      entry.qrRaw = null;

      if (entry.manualDisconnect || isLoggedOut) {
        entry.status = 'DISCONNECTED';
        entry.phoneNumber = null;
        entry.displayName = null;
        entry.lastError = isLoggedOut && !entry.manualDisconnect
          ? 'WhatsApp device was logged out. Scan QR again to reconnect.'
          : null;
        entry.updatedAt = new Date().toISOString();
        if (isLoggedOut) {
          await this.#clearAuthDir(entry.tenantId);
        }
      } else {
        entry.status = 'CONNECTING';
        entry.lastError = reasonMsg;
        entry.updatedAt = new Date().toISOString();
        entry.reconnectTimer = setTimeout(() => {
          if (!entry.manualDisconnect) {
            void this.#openSocket(entry);
          }
        }, this.reconnectDelayMs);
        if (typeof entry.reconnectTimer.unref === 'function') {
          entry.reconnectTimer.unref();
        }
      }
    }
  }

  async disconnect(tenantId) {
    const entry = this.getOrInitState(tenantId);
    entry.manualDisconnect = true;
    if (entry.reconnectTimer) {
      clearTimeout(entry.reconnectTimer);
      entry.reconnectTimer = null;
    }

    const sock = entry.sock;
    entry.sock = null;
    if (sock) {
      try {
        if (typeof sock.logout === 'function') {
          await sock.logout();
        }
      } catch {
        // Ignore logout error if socket already closed
      }
      try {
        if (typeof sock.end === 'function') {
          sock.end(undefined);
        }
      } catch {
        // Ignore end error
      }
    }

    await this.#clearAuthDir(tenantId);

    entry.status = 'DISCONNECTED';
    entry.qrCodeDataUrl = null;
    entry.qrRaw = null;
    entry.phoneNumber = null;
    entry.displayName = null;
    entry.lastError = null;
    entry.updatedAt = new Date().toISOString();
    return this.toPublicStatus(entry);
  }

  async sendMessage(tenantId, { to, message }) {
    const entry = this.getOrInitState(tenantId);
    if (entry.status !== 'CONNECTED' || !entry.sock) {
      const err = new Error('WhatsApp QR session is not connected for this centre.');
      err.statusCode = 503;
      err.code = 'WHATSAPP_QR_NOT_CONNECTED';
      throw err;
    }

    const candidates = buildCandidateDigits(to, entry.phoneNumber, this.defaultCountryCode);
    const digits = candidates[0] || '';
    if (digits.length < 8 || digits.length > 15) {
      const err = new Error('Recipient phone number is invalid.');
      err.statusCode = 400;
      err.code = 'INVALID_RECIPIENT_PHONE';
      throw err;
    }

    if (!message || typeof message !== 'string' || !message.trim()) {
      const err = new Error('Message body must not be empty.');
      err.statusCode = 400;
      err.code = 'EMPTY_MESSAGE';
      throw err;
    }

    let targetJid = `${digits}@s.whatsapp.net`;
    if (typeof entry.sock.onWhatsApp === 'function') {
      let resolved = false;
      let explicitNotFound = false;
      for (const candidate of candidates) {
        try {
          const lookup = await entry.sock.onWhatsApp(candidate);
          this.logger.info?.({ tenantId, candidate, lookup }, 'WhatsApp onWhatsApp lookup result');
          if (Array.isArray(lookup) && lookup.length > 0) {
            if (lookup[0].exists === true) {
              targetJid = (lookup[0].jid && lookup[0].jid.endsWith('@s.whatsapp.net'))
                ? lookup[0].jid
                : `${candidate}@s.whatsapp.net`;
              resolved = true;
              break;
            }
            if (lookup[0].exists === false) {
              explicitNotFound = true;
            }
          }
        } catch (err) {
          this.logger.warn?.({ tenantId, candidate, err: err?.message }, 'onWhatsApp lookup failed for candidate');
        }
      }
      if (!resolved && explicitNotFound) {
        const err = new Error(`Phone number +${digits} is not registered on WhatsApp.`);
        err.statusCode = 404;
        err.code = 'NO_WHATSAPP_ACCOUNT';
        throw err;
      }
    }

    try {
      const sent = await entry.sock.sendMessage(targetJid, { text: message.trim() });
      const messageId = sent?.key?.id || `waqr.${Date.now()}`;
      return {
        ok: true,
        messageId,
        recipientJid: targetJid,
      };
    } catch (err) {
      this.logger.error?.(
        {
          tenantId,
          targetJid,
          errMessage: err?.message,
          errData: err?.data,
          errOutput: err?.output,
          errStack: err?.stack,
        },
        'Failed to send WhatsApp message via Baileys'
      );
      throw err;
    }
  }

  async restorePersistedSessions() {
    if (!this.sessionsDir) {
      return [];
    }
    let entries;
    try {
      entries = await fs.readdir(this.sessionsDir, { withFileTypes: true });
    } catch {
      return [];
    }

    const restored = [];
    for (const dir of entries) {
      if (!dir.isDirectory() || !TENANT_ID_PATTERN.test(dir.name)) {
        continue;
      }
      const credsPath = path.join(this.sessionsDir, dir.name, 'creds.json');
      try {
        await fs.access(credsPath);
        await this.connect(dir.name);
        restored.push(dir.name);
      } catch {
        // No creds.json yet — skip
      }
    }
    return restored;
  }

  async #clearAuthDir(tenantId) {
    if (!this.sessionsDir) {
      return;
    }
    const authDir = path.join(this.sessionsDir, tenantId);
    try {
      await fs.rm(authDir, { recursive: true, force: true });
    } catch (err) {
      this.logger.warn?.(`Failed to clear auth directory for ${tenantId}:`, err?.message);
    }
  }
}
