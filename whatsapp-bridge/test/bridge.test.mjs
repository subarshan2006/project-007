import test from 'node:test';
import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import QRCode from 'qrcode';
import {
  buildCandidateDigits,
  extractPhoneFromJid,
  mapWaStatusToWebhookStatus,
  normalizePhoneDigits,
  WhatsAppSessionManager,
} from '../src/sessionManager.mjs';
import { createBridgeServer } from '../src/server.mjs';

function createFakeSocketHarness() {
  const socketsByTenant = new Map();

  const socketFactory = async (tenantId, handlers) => {
    const ev = new EventEmitter();
    const sentMessages = [];
    let lookupResult = [{ exists: true, jid: null }];

    const sock = {
      user: null,
      sentMessages,
      setLookupResult(res) {
        lookupResult = res;
      },
      async onWhatsApp(digits) {
        return lookupResult.map((entry) => ({
          exists: entry.exists,
          jid: entry.jid || `${digits}@s.whatsapp.net`,
        }));
      },
      async sendMessage(jid, content) {
        sentMessages.push({ jid, content });
        return { key: { id: `waqr.msg.${sentMessages.length}` } };
      },
      async logout() {
        sock.loggedOut = true;
      },
      end() {
        sock.ended = true;
      },
      emitConnectionUpdate(update) {
        handlers.onConnectionUpdate(update);
      },
      emitMessagesUpdate(updates) {
        handlers.onMessagesUpdate?.(updates);
      },
      ev,
    };

    socketsByTenant.set(tenantId, sock);
    return sock;
  };

  return { socketFactory, socketsByTenant };
}

test('extractPhoneFromJid, normalizePhoneDigits, and buildCandidateDigits handle local 10-digit numbers', () => {
  assert.equal(extractPhoneFromJid('919876500001:12@s.whatsapp.net'), '+919876500001');
  assert.equal(extractPhoneFromJid('invalid'), null);
  assert.equal(normalizePhoneDigits('+91 98765-43210'), '919876543210');
  assert.deepEqual(buildCandidateDigits('8610669887', '+918610669887', '91'), ['918610669887', '8610669887']);
  assert.deepEqual(buildCandidateDigits('+919944562022', '+918610669887', '91'), ['919944562022']);
  assert.equal(mapWaStatusToWebhookStatus(3), 'delivered');
  assert.equal(mapWaStatusToWebhookStatus(4), 'read');
});

test('QR session lifecycle connects, generates scannable PNG QR data URL, sends message, and disconnects', async () => {
  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), 'tf-wa-bridge-'));
  const harness = createFakeSocketHarness();
  const manager = new WhatsAppSessionManager({
    sessionsDir: tmpDir,
    socketFactory: harness.socketFactory,
    qrGenerator: (qr) => QRCode.toDataURL(qr, { width: 200, margin: 1 }),
    reconnectDelayMs: 50,
    loggedOutCode: 401,
  });

  const tenantId = 'tenant-001';

  // Initial status is DISCONNECTED
  assert.equal(manager.getStatus(tenantId).status, 'DISCONNECTED');

  // Connect creates socket in CONNECTING state
  const connecting = await manager.connect(tenantId);
  assert.equal(connecting.status, 'CONNECTING');
  const sock = harness.socketsByTenant.get(tenantId);
  assert.ok(sock);

  // Sending while not connected fails with 503 WHATSAPP_QR_NOT_CONNECTED
  await assert.rejects(
    () => manager.sendMessage(tenantId, { to: '+919876543210', message: 'Hello' }),
    (err) => err.statusCode === 503 && err.code === 'WHATSAPP_QR_NOT_CONNECTED'
  );

  // Socket emits QR string -> status becomes QR_READY with PNG data URL
  sock.emitConnectionUpdate({ qr: '2@fake-whatsapp-qr-payload' });
  await new Promise((r) => setTimeout(r, 30));
  const qrReady = manager.getStatus(tenantId);
  assert.equal(qrReady.status, 'QR_READY');
  assert.ok(qrReady.qrCodeDataUrl.startsWith('data:image/png;base64,'));

  // User scans QR -> socket emits connection open
  sock.user = { id: '919876500001:4@s.whatsapp.net', name: 'Beacon Academy' };
  sock.emitConnectionUpdate({ connection: 'open' });
  const connected = manager.getStatus(tenantId);
  assert.equal(connected.status, 'CONNECTED');
  assert.equal(connected.phoneNumber, '+919876500001');
  assert.equal(connected.displayName, 'Beacon Academy');
  assert.equal(connected.qrCodeDataUrl, null);

  // Send message succeeds and uses WhatsApp JID
  const sendRes = await manager.sendMessage(tenantId, {
    to: '+91 98765 43210',
    message: 'Hello, Aarav was marked absent for Maths Core.',
  });
  assert.equal(sendRes.ok, true);
  assert.equal(sendRes.messageId, 'waqr.msg.1');
  assert.equal(sock.sentMessages.length, 1);
  assert.equal(sock.sentMessages[0].jid, '919876543210@s.whatsapp.net');
  assert.equal(sock.sentMessages[0].content.text, 'Hello, Aarav was marked absent for Maths Core.');

  // Non-WhatsApp number returns 404 NO_WHATSAPP_ACCOUNT
  sock.setLookupResult([{ exists: false }]);
  await assert.rejects(
    () => manager.sendMessage(tenantId, { to: '+919999900000', message: 'Test' }),
    (err) => err.statusCode === 404 && err.code === 'NO_WHATSAPP_ACCOUNT'
  );

  // Disconnect clears socket and resets state
  const disconnected = await manager.disconnect(tenantId);
  assert.equal(disconnected.status, 'DISCONNECTED');
  assert.equal(disconnected.phoneNumber, null);
  assert.equal(sock.loggedOut, true);

  await fs.rm(tmpDir, { recursive: true, force: true });
});

test('HTTP bridge server enforces X-Bridge-Secret and serves connect/status/send/disconnect', async () => {
  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), 'tf-wa-http-'));
  const harness = createFakeSocketHarness();
  const manager = new WhatsAppSessionManager({
    sessionsDir: tmpDir,
    socketFactory: harness.socketFactory,
    qrGenerator: async (qr) => `data:image/png;base64,${Buffer.from(qr).toString('base64')}`,
    reconnectDelayMs: 50,
    loggedOutCode: 401,
  });

  const server = createBridgeServer({ sessionManager: manager, bridgeSecret: 'secret-123' });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}`;

  try {
    // Health endpoint is open
    const healthRes = await fetch(`${baseUrl}/health`);
    assert.equal(healthRes.status, 200);

    // Missing secret returns 401
    const unauthRes = await fetch(`${baseUrl}/sessions/t1/status`);
    assert.equal(unauthRes.status, 401);

    // Connect with valid secret
    const connectRes = await fetch(`${baseUrl}/sessions/t1/connect`, {
      method: 'POST',
      headers: { 'X-Bridge-Secret': 'secret-123' },
    });
    assert.equal(connectRes.status, 200);
    const sock = harness.socketsByTenant.get('t1');
    sock.emitConnectionUpdate({ qr: 'qr-abc' });
    await new Promise((r) => setTimeout(r, 20));

    const statusRes = await fetch(`${baseUrl}/sessions/t1/status`, {
      headers: { 'X-Bridge-Secret': 'secret-123' },
    });
    const statusJson = await statusRes.json();
    assert.equal(statusJson.status, 'QR_READY');
    assert.ok(statusJson.qrCodeDataUrl.startsWith('data:image/png;base64,'));

    // Mark open and send
    sock.user = { id: '919876500002:1@s.whatsapp.net', name: 'Test User' };
    sock.emitConnectionUpdate({ connection: 'open' });

    const sendRes = await fetch(`${baseUrl}/sessions/t1/send`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Bridge-Secret': 'secret-123',
      },
      body: JSON.stringify({ to: '+919811112222', message: 'Queue test message' }),
    });
    assert.equal(sendRes.status, 200);
    const sendJson = await sendRes.json();
    assert.equal(sendJson.ok, true);
    assert.equal(sendJson.messageId, 'waqr.msg.1');

    // Disconnect
    const discRes = await fetch(`${baseUrl}/sessions/t1/disconnect`, {
      method: 'POST',
      headers: { 'X-Bridge-Secret': 'secret-123' },
    });
    assert.equal(discRes.status, 200);
    const discJson = await discRes.json();
    assert.equal(discJson.status, 'DISCONNECTED');
  } finally {
    server.close();
    await fs.rm(tmpDir, { recursive: true, force: true });
  }
});

test('10-digit local phone resolves with centre country code and messages.update forwards delivered/read status', async () => {
  const tmpDir = await fs.mkdtemp(path.join(os.tmpdir(), 'tf-wa-dlv-'));
  const harness = createFakeSocketHarness();
  const forwarded = [];
  const manager = new WhatsAppSessionManager({
    sessionsDir: tmpDir,
    socketFactory: harness.socketFactory,
    onMessageStatusUpdate: async (evt) => forwarded.push(evt),
    defaultCountryCode: '91',
    reconnectDelayMs: 50,
    loggedOutCode: 401,
  });

  await manager.connect('t-dlv');
  const sock = harness.socketsByTenant.get('t-dlv');
  sock.user = { id: '918610669887:29@s.whatsapp.net', name: 'Centre' };
  sock.emitConnectionUpdate({ connection: 'open' });

  const sendRes = await manager.sendMessage('t-dlv', {
    to: '8610669887',
    message: 'Separate student message',
  });
  assert.equal(sendRes.recipientJid, '918610669887@s.whatsapp.net');

  sock.emitMessagesUpdate([
    { key: { fromMe: true, id: sendRes.messageId }, update: { status: 3 } },
    { key: { fromMe: true, id: sendRes.messageId }, update: { status: 4 } },
  ]);
  await new Promise((r) => setTimeout(r, 20));

  assert.equal(forwarded.length, 2);
  assert.equal(forwarded[0].status, 'delivered');
  assert.equal(forwarded[1].status, 'read');

  await fs.rm(tmpDir, { recursive: true, force: true });
});
