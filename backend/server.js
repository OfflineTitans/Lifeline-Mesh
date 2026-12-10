'use strict';
// Lifeline Mesh gateway: receives signed envelopes from gateway phones, verifies them, decrypts sealed
// bodies, stores them and serves the responder dashboard. Zero npm dependencies.
const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const lib = require('./lib');

// optional .env loader (no dependency)
try {
  for (const line of fs.readFileSync(path.join(__dirname, '.env'), 'utf8').split(/\r?\n/)) {
    const m = line.match(/^\s*([A-Z_]+)\s*=\s*(.*)\s*$/);
    if (m && process.env[m[1]] === undefined) process.env[m[1]] = m[2];
  }
} catch (_) { /* no .env */ }

const PORT = parseInt(process.env.PORT || '8080', 10);
const GATEWAY_KEY = process.env.GATEWAY_KEY || crypto.randomBytes(9).toString('hex');
const RESPONDER_TOKEN = process.env.RESPONDER_TOKEN || crypto.randomBytes(9).toString('hex');
const DATA_DIR = process.env.DATA_DIR || path.join(__dirname, 'data');
const DATA_FILE = path.join(DATA_DIR, 'messages.json');
const STATUSES = ['RECEIVED', 'ACKNOWLEDGED', 'DISPATCHED', 'RESOLVED'];
fs.mkdirSync(DATA_DIR, { recursive: true });

const keys = lib.loadOrCreateKeys(process.env.KEYS_FILE || path.join(__dirname, 'keys.json'));
const messages = new Map(); // id -> record
try { for (const r of JSON.parse(fs.readFileSync(DATA_FILE, 'utf8'))) messages.set(r.id, r); } catch (_) { /* first start */ }

function persist() {
  const tmp = DATA_FILE + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify([...messages.values()], null, 1));
  fs.renameSync(tmp, DATA_FILE);
}

function ackFor(rec) {
  return { id: rec.id, status: rec.status, sig: lib.signAck(rec.id, rec.status, keys) };
}

function ingest(env, gatewayId) {
  const err = lib.verifyEnvelope(env);
  if (err) return { rejected: { id: String(env && env.id), reason: err } };
  if (messages.has(env.id)) return { duplicate: env.id };
  if (messages.size >= MAX_MESSAGES) return { rejected: { id: env.id, reason: 'store full' } };
  let body = { text: null, lat: null, lon: null };
  let decrypted = false;
  let note = null;
  try {
    if (env.sl) { body = lib.openSealed(env.b, keys); decrypted = true; } else { body = lib.parseBody(env.b); decrypted = true; }
  } catch (e) { note = 'could not decrypt: ' + e.message; }
  const rec = {
    id: env.id, senderId: env.sid, senderName: env.sn, type: env.ty, priority: env.pr, timestamp: env.ts,
    hop: env.hop, ttl: env.ttl, sealed: env.sl, text: body.text, lat: body.lat, lon: body.lon, decrypted, note,
    path: Array.isArray(env.path) ? env.path.slice(0, 16).map((h) => ({ nodeId: String(h.n), name: String(h.nm || ''), ts: Number(h.t) || 0 })) : [],
    receivedAt: Date.now(), gatewayId: String(gatewayId || ''), status: 'RECEIVED',
  };
  messages.set(rec.id, rec);
  return { accepted: rec.id };
}

const SECURITY_HEADERS = {
  'X-Content-Type-Options': 'nosniff',
  'X-Frame-Options': 'DENY',
  'Referrer-Policy': 'no-referrer',
};
const DASHBOARD_CSP = "default-src 'self'; script-src 'self' 'unsafe-inline' https://unpkg.com; style-src 'self' 'unsafe-inline' https://unpkg.com; " +
  "img-src 'self' data: https://tile.openstreetmap.org https://*.tile.openstreetmap.org https://unpkg.com; connect-src 'self'; frame-ancestors 'none'";

function send(res, code, obj) {
  const body = JSON.stringify(obj);
  res.writeHead(code, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store', ...SECURITY_HEADERS });
  res.end(body);
}

// Brute-force protection: after MAX_FAILS wrong keys/tokens from one address within the window, answer 429 for that window.
const MAX_FAILS = parseInt(process.env.MAX_AUTH_FAILS || '10', 10);
const FAIL_WINDOW_MS = 60 * 1000;
const fails = new Map(); // ip -> { n, since }
function blocked(ip) {
  const f = fails.get(ip);
  if (!f) return false;
  if (Date.now() - f.since > FAIL_WINDOW_MS) { fails.delete(ip); return false; }
  return f.n >= MAX_FAILS;
}
function recordFail(ip) {
  const f = fails.get(ip);
  if (!f || Date.now() - f.since > FAIL_WINDOW_MS) fails.set(ip, { n: 1, since: Date.now() }); else f.n++;
}
const MAX_MESSAGES = parseInt(process.env.MAX_MESSAGES || '50000', 10);

function readJson(req, limit = 1024 * 1024) {
  return new Promise((resolve, reject) => {
    let size = 0; let tooBig = false; const chunks = [];
    req.on('data', (c) => {
      size += c.length;
      if (size > limit) { tooBig = true; chunks.length = 0; } else if (!tooBig) chunks.push(c); // keep draining so the client can read our 413
    });
    req.on('end', () => {
      if (tooBig) return reject(new Error('payload too large'));
      try { resolve(JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}')); } catch (e) { reject(new Error('invalid JSON')); }
    });
    req.on('error', reject);
  });
}

const bearer = (req) => (req.headers.authorization || '').replace(/^Bearer\s+/i, '');

const server = http.createServer(async (req, res) => {
  try {
    const url = new URL(req.url, 'http://localhost');
    if (req.method === 'GET' && url.pathname === '/api/health') return send(res, 200, { ok: true, messages: messages.size });
    if (req.method === 'GET' && url.pathname === '/api/public-key') return send(res, 200, { responderPublicKey: lib.responderPublicKey(keys) });

    // ---- gateway phones upload here ----
    const ip = req.socket.remoteAddress || '?';
    if (req.method === 'POST' && url.pathname === '/api/messages') {
      if (blocked(ip)) return send(res, 429, { error: 'too many failed attempts, retry later' });
      if (!lib.safeEqual(req.headers['x-gateway-key'] || '', GATEWAY_KEY)) { recordFail(ip); return send(res, 401, { error: 'bad gateway key' }); }
      const b = await readJson(req);
      const out = { accepted: [], duplicates: [], rejected: [], acks: [] };
      const ack = new Set();
      for (const env of Array.isArray(b.messages) ? b.messages.slice(0, 100) : []) {
        const r = ingest(env, b.gatewayId);
        if (r.accepted) { out.accepted.push(r.accepted); ack.add(r.accepted); }
        else if (r.duplicate) { out.duplicates.push(r.duplicate); ack.add(r.duplicate); }
        else out.rejected.push(r.rejected);
      }
      for (const id of Array.isArray(b.check) ? b.check.slice(0, 300) : []) if (messages.has(id)) ack.add(id);
      for (const id of ack) out.acks.push(ackFor(messages.get(id)));
      if (out.accepted.length) persist();
      return send(res, 200, out);
    }

    // ---- responder dashboard API ----
    if (url.pathname.startsWith('/api/responder/')) {
      if (blocked(ip)) return send(res, 429, { error: 'too many failed attempts, retry later' });
      if (!lib.safeEqual(bearer(req), RESPONDER_TOKEN)) { recordFail(ip); return send(res, 401, { error: 'bad responder token' }); }
      if (req.method === 'GET' && url.pathname === '/api/responder/messages') {
        const list = [...messages.values()].sort((a, b) => b.priority - a.priority || b.timestamp - a.timestamp);
        return send(res, 200, { messages: list });
      }
      const m = url.pathname.match(/^\/api\/responder\/messages\/([0-9a-zA-Z-]+)\/status$/);
      if (req.method === 'POST' && m) {
        const rec = messages.get(m[1]);
        if (!rec) return send(res, 404, { error: 'unknown message' });
        const b = await readJson(req);
        if (!STATUSES.includes(b.status)) return send(res, 400, { error: 'status must be one of ' + STATUSES.join(', ') });
        rec.status = b.status; persist();
        return send(res, 200, { ok: true, ack: ackFor(rec) });
      }
      return send(res, 404, { error: 'not found' });
    }

    // ---- static dashboard ----
    if (req.method === 'GET' && (url.pathname === '/' || url.pathname === '/index.html')) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Content-Security-Policy': DASHBOARD_CSP, 'Cache-Control': 'no-store', ...SECURITY_HEADERS });
      return res.end(fs.readFileSync(path.join(__dirname, 'public', 'index.html')));
    }
    send(res, 404, { error: 'not found' });
  } catch (e) {
    send(res, e.message === 'payload too large' ? 413 : 400, { error: e.message });
  }
});

if (require.main === module) {
  server.listen(PORT, '0.0.0.0', () => {
    console.log(`Lifeline gateway listening on http://0.0.0.0:${PORT}`);
    console.log(`  Gateway key (phones, Settings > Gateway key): ${GATEWAY_KEY}`);
    console.log(`  Responder token (dashboard login):             ${RESPONDER_TOKEN}`);
    console.log(`  Responder public key (phones, Settings > Responder key):\n  ${lib.responderPublicKey(keys)}`);
  });
}
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, () => { try { persist(); } catch (_) { /* ignore */ } process.exit(0); });
module.exports = { server, messages, keys, GATEWAY_KEY, RESPONDER_TOKEN, fails };
