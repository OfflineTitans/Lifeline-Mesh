'use strict';
// Crypto + validation shared by the server and the self-test. Uses only Node's built-in `crypto`.
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const SPKI_X25519 = Buffer.from('302a300506032b656e032100', 'hex');
const SPKI_ED25519 = Buffer.from('302a300506032b6570032100', 'hex');
const PKCS8_X25519 = Buffer.from('302e020100300506032b656e04220420', 'hex');
const PKCS8_ED25519 = Buffer.from('302e020100300506032b657004220420', 'hex');

const pubObj = (prefix, raw) => crypto.createPublicKey({ key: Buffer.concat([prefix, raw]), format: 'der', type: 'spki' });
const privObj = (prefix, raw) => crypto.createPrivateKey({ key: Buffer.concat([prefix, raw]), format: 'der', type: 'pkcs8' });

function generateKeys() {
  const x = crypto.generateKeyPairSync('x25519');
  const e = crypto.generateKeyPairSync('ed25519');
  return {
    x25519Public: x.publicKey.export({ type: 'spki', format: 'der' }).subarray(12).toString('base64'),
    x25519Private: x.privateKey.export({ type: 'pkcs8', format: 'der' }).subarray(16).toString('base64'),
    ed25519Public: e.publicKey.export({ type: 'spki', format: 'der' }).subarray(12).toString('base64'),
    ed25519Private: e.privateKey.export({ type: 'pkcs8', format: 'der' }).subarray(16).toString('base64'),
  };
}

function loadOrCreateKeys(file) {
  if (fs.existsSync(file)) return JSON.parse(fs.readFileSync(file, 'utf8'));
  const k = generateKeys();
  fs.writeFileSync(file, JSON.stringify(k, null, 2), { mode: 0o600 });
  return k;
}

/** The string pasted into the phone: base64(x25519Public(32) || ed25519Public(32)). */
function responderPublicKey(keys) {
  return Buffer.concat([Buffer.from(keys.x25519Public, 'base64'), Buffer.from(keys.ed25519Public, 'base64')]).toString('base64');
}

// Same canonical form as Envelope.signedBytes() in Kotlin: each field as "<utf16 length>:<value>".
function signedBytes(e) {
  const fields = ['LLM1', e.id, e.sid, e.sn, e.ty, String(e.pr), String(e.ts), String(e.sl), e.b];
  return Buffer.from(fields.map((f) => `${f.length}:${f}`).join(''), 'utf8');
}

function nodeIdOf(pubRaw) {
  return crypto.createHash('sha256').update(pubRaw).digest('hex').slice(0, 16);
}

/** Returns null if OK, else a rejection reason. */
function verifyEnvelope(e, now = Date.now()) {
  if (!e || typeof e !== 'object') return 'not an object';
  for (const k of ['id', 'sid', 'sn', 'ty', 'b', 'pk', 'sig']) if (typeof e[k] !== 'string') return `missing ${k}`;
  for (const k of ['pr', 'ts', 'ttl', 'hop']) if (!Number.isInteger(e[k])) return `missing ${k}`;
  if (typeof e.sl !== 'boolean') return 'missing sl';
  if (e.id.length < 8 || e.id.length > 40 || !/^[0-9a-zA-Z-]+$/.test(e.id)) return 'bad id';
  if (e.sn.length > 40) return 'name too long';
  if (e.b.length > 6000) return 'body too large';
  if (e.pr < 0 || e.pr > 3) return 'bad priority';
  if (e.ts > now + 24 * 3600 * 1000) return 'timestamp in the future';
  const pk = Buffer.from(e.pk, 'base64');
  if (pk.length !== 32) return 'bad public key';
  if (nodeIdOf(pk) !== e.sid) return 'sender id does not match key';
  let ok = false;
  try { ok = crypto.verify(null, signedBytes(e), pubObj(SPKI_ED25519, pk), Buffer.from(e.sig, 'base64')); } catch (_) { ok = false; }
  return ok ? null : 'bad signature';
}

/** Opens the sealed body: ephPub(32) || nonce(12) || ciphertext || tag(16). Returns {text, lat, lon}. */
function openSealed(bodyB64, keys) {
  const raw = Buffer.from(bodyB64, 'base64');
  if (raw.length < 32 + 12 + 16) throw new Error('sealed body too short');
  const ephPub = raw.subarray(0, 32);
  const nonce = raw.subarray(32, 44);
  const tag = raw.subarray(raw.length - 16);
  const ct = raw.subarray(44, raw.length - 16);
  const shared = crypto.diffieHellman({
    privateKey: privObj(PKCS8_X25519, Buffer.from(keys.x25519Private, 'base64')),
    publicKey: pubObj(SPKI_X25519, ephPub),
  });
  const key = Buffer.from(crypto.hkdfSync('sha256', shared, Buffer.alloc(0), 'lifeline-v1', 32));
  const d = crypto.createDecipheriv('chacha20-poly1305', key, nonce, { authTagLength: 16 });
  d.setAAD(ephPub);
  d.setAuthTag(tag);
  const plain = Buffer.concat([d.update(ct), d.final()]).toString('utf8');
  return parseBody(plain);
}

function parseBody(json) {
  const o = JSON.parse(json);
  const hasLoc = typeof o.la === 'number' && typeof o.lo === 'number' && Math.abs(o.la) <= 90 && Math.abs(o.lo) <= 180;
  return { text: typeof o.t === 'string' ? o.t.slice(0, 500) : null, lat: hasLoc ? o.la : null, lon: hasLoc ? o.lo : null };
}

/** Signature over the responder acknowledgement; phones verify it with the Ed25519 half of the responder key. */
function signAck(id, status, keys) {
  return crypto.sign(null, Buffer.from(`LLM-ACK|${id}|${status}`, 'utf8'), privObj(PKCS8_ED25519, Buffer.from(keys.ed25519Private, 'base64'))).toString('base64');
}

function safeEqual(a, b) {
  const ha = crypto.createHash('sha256').update(String(a)).digest();
  const hb = crypto.createHash('sha256').update(String(b)).digest();
  return crypto.timingSafeEqual(ha, hb);
}

module.exports = { generateKeys, loadOrCreateKeys, responderPublicKey, signedBytes, nodeIdOf, verifyEnvelope, openSealed, parseBody, signAck, safeEqual, pubObj, privObj, SPKI_ED25519, PKCS8_ED25519 };
