import http from 'node:http';
import crypto from 'node:crypto';

function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    'Content-Type': 'application/json',
    'Content-Length': Buffer.byteLength(body),
  });
  res.end(body);
}

async function readJsonBody(req) {
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    total += chunk.length;
    if (total > 1024 * 1024) {
      const err = new Error('Payload too large');
      err.statusCode = 413;
      err.code = 'PAYLOAD_TOO_LARGE';
      throw err;
    }
    chunks.push(chunk);
  }
  const raw = Buffer.concat(chunks).toString('utf8').trim();
  if (!raw) {
    return {};
  }
  try {
    return JSON.parse(raw);
  } catch {
    const err = new Error('Invalid JSON payload');
    err.statusCode = 400;
    err.code = 'INVALID_JSON';
    throw err;
  }
}

function isSecretValid(expectedSecret, providedSecret) {
  if (!expectedSecret) {
    return true;
  }
  if (!providedSecret || typeof providedSecret !== 'string') {
    return false;
  }
  const a = Buffer.from(expectedSecret, 'utf8');
  const b = Buffer.from(providedSecret, 'utf8');
  if (a.length !== b.length) {
    return false;
  }
  return crypto.timingSafeEqual(a, b);
}

/**
 * Creates the HTTP server exposing per-tenant QR linking and message sending endpoints.
 */
export function createBridgeServer({ sessionManager, bridgeSecret = '' }) {
  return http.createServer(async (req, res) => {
    const url = new URL(req.url || '/', 'http://127.0.0.1');
    const pathname = url.pathname;

    if (req.method === 'GET' && pathname === '/health') {
      return sendJson(res, 200, { ok: true, service: 'tutorflow-whatsapp-bridge' });
    }

    if (!isSecretValid(bridgeSecret, req.headers['x-bridge-secret'])) {
      return sendJson(res, 401, {
        ok: false,
        code: 'UNAUTHORIZED',
        message: 'Invalid or missing X-Bridge-Secret header.',
      });
    }

    const match = pathname.match(/^\/sessions\/([^/]+)\/(connect|status|disconnect|send)$/);
    if (!match) {
      return sendJson(res, 404, { ok: false, code: 'NOT_FOUND', message: 'Route not found.' });
    }

    const tenantId = decodeURIComponent(match[1]);
    const action = match[2];

    try {
      if (action === 'connect' && req.method === 'POST') {
        const result = await sessionManager.connect(tenantId);
        return sendJson(res, 200, result);
      }
      if (action === 'status' && req.method === 'GET') {
        const result = sessionManager.getStatus(tenantId);
        return sendJson(res, 200, result);
      }
      if (action === 'disconnect' && req.method === 'POST') {
        const result = await sessionManager.disconnect(tenantId);
        return sendJson(res, 200, result);
      }
      if (action === 'send' && req.method === 'POST') {
        const payload = await readJsonBody(req);
        const result = await sessionManager.sendMessage(tenantId, payload);
        return sendJson(res, 200, result);
      }
      return sendJson(res, 405, { ok: false, code: 'METHOD_NOT_ALLOWED', message: 'Method not allowed.' });
    } catch (err) {
      const status = err?.statusCode || err?.output?.statusCode || 500;
      return sendJson(res, status, {
        ok: false,
        code: err?.code || 'BRIDGE_ERROR',
        message: err?.message || 'Internal bridge error.',
      });
    }
  });
}
