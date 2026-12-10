'use strict';
// Backend test-suite (no dependencies):  node scripts/selftest.js      (or: npm test)
//  A. standard known-answer tests (RFC 7748, 8032, 5869, 8439) prove Node's primitives are the standard ones that Tink also implements
//  B. shared interop vectors (the SAME file the Android unit test reads): backend verifies/opens them
//  C. HTTP API tests against the real server (auth, dedup, signatures, sealed boxes, status updates, hardening)
// It does NOT execute any Android code. The Android half is app/src/test/.../CryptoInteropTest.kt.
const assert = require('assert');
const crypto = require('crypto');
const http = require('http');
const os = require('os');
const path = require('path');
const fs = require('fs');

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'lifeline-'));
process.env.DATA_DIR = path.join(tmp, 'data');
process.env.KEYS_FILE = path.join(tmp, 'keys.json');
process.env.MAX_AUTH_FAILS = '5';
const lib = require('../lib');
const vectors = require('../testvectors/interop-vectors.json');

let passed = 0;
const ok = (name) => { passed++; console.log('  ✔', name); };
const hex = (s) => Buffer.from(s.replace(/\s+/g, ''), 'hex');
const X_SPKI = Buffer.from('302a300506032b656e032100', 'hex');
const X_PKCS8 = Buffer.from('302e020100300506032b656e04220420', 'hex');

function call(port, method, url, body, headers = {}, raw = false) {
  return new Promise((resolve, reject) => {
    const data = body === undefined ? null : (raw ? body : JSON.stringify(body));
    const req = http.request({ port, method, path: url, headers: { 'Content-Type': 'application/json', ...headers } }, (res) => {
      let d = ''; res.on('data', (c) => (d += c));
      res.on('end', () => { let json = {}; try { json = JSON.parse(d || '{}'); } catch (_) { json = { raw: d }; } resolve({ code: res.statusCode, json, headers: res.headers, text: d }); });
    });
    req.on('error', reject);
    if (data) req.write(data);
    req.end();
  });
}

function phoneEnvelope({ text, lat, lon, sealed, responderXPublicB64, name = 'PhoneA' }) {
  const ed = crypto.generateKeyPairSync('ed25519');
  const pubRaw = ed.publicKey.export({ type: 'spki', format: 'der' }).subarray(12);
  const plain = JSON.stringify({ t: text, la: lat, lo: lon });
  let body = plain;
  if (sealed) {
    const eph = crypto.generateKeyPairSync('x25519');
    const ephPub = eph.publicKey.export({ type: 'spki', format: 'der' }).subarray(12);
    const shared = crypto.diffieHellman({ privateKey: eph.privateKey, publicKey: lib.pubObj(X_SPKI, Buffer.from(responderXPublicB64, 'base64')) });
    const k = Buffer.from(crypto.hkdfSync('sha256', shared, Buffer.alloc(0), 'lifeline-v1', 32));
    const nonce = crypto.randomBytes(12);
    const c = crypto.createCipheriv('chacha20-poly1305', k, nonce, { authTagLength: 16 });
    c.setAAD(ephPub);
    const ct = Buffer.concat([c.update(Buffer.from(plain)), c.final()]);
    body = Buffer.concat([ephPub, nonce, ct, c.getAuthTag()]).toString('base64');
  }
  const e = { id: crypto.randomUUID(), sid: lib.nodeIdOf(pubRaw), sn: name, ty: 'SOS', pr: 3, ts: Date.now(), ttl: 8, hop: 2, sl: !!sealed, b: body, pk: pubRaw.toString('base64'), sig: '', path: [{ n: 'aaaa', nm: 'PhoneA', t: 1 }] };
  e.sig = crypto.sign(null, lib.signedBytes(e), ed.privateKey).toString('base64');
  return e;
}

(async () => {
  console.log('A. Standard known-answer tests');
  // RFC 7748 6.1 (X25519)
  const aPriv = lib.privObj(X_PKCS8, hex('77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a'));
  const bPub = lib.pubObj(X_SPKI, hex('de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f'));
  assert.strictEqual(crypto.diffieHellman({ privateKey: aPriv, publicKey: bPub }).toString('hex'), '4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742'); ok('X25519 matches RFC 7748 section 6.1');
  // RFC 8032 7.1 test 1 (Ed25519, empty message)
  const edPriv = lib.privObj(lib.PKCS8_ED25519, hex('9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60'));
  assert.strictEqual(crypto.sign(null, Buffer.alloc(0), edPriv).toString('hex'), 'e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b'); ok('Ed25519 matches RFC 8032 test 1 (deterministic signatures)');
  // RFC 5869 test cases 1 and 3 (HKDF-SHA256); case 3 = EMPTY salt, the case our protocol uses
  const ikm = Buffer.alloc(22, 0x0b);
  assert.strictEqual(Buffer.from(crypto.hkdfSync('sha256', ikm, hex('000102030405060708090a0b0c'), hex('f0f1f2f3f4f5f6f7f8f9'), 42)).toString('hex'), '3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865'); ok('HKDF-SHA256 matches RFC 5869 test case 1');
  assert.strictEqual(Buffer.from(crypto.hkdfSync('sha256', ikm, Buffer.alloc(0), Buffer.alloc(0), 42)).toString('hex'), '8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8'); ok('HKDF-SHA256 with empty salt matches RFC 5869 test case 3');
  // RFC 8439 2.8.2 (ChaCha20-Poly1305 AEAD)
  const key = hex('808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f');
  const c = crypto.createCipheriv('chacha20-poly1305', key, hex('070000004041424344454647'), { authTagLength: 16 });
  c.setAAD(hex('50515253c0c1c2c3c4c5c6c7'));
  const pt = Buffer.from("Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, sunscreen would be it.");
  const ct = Buffer.concat([c.update(pt), c.final()]);
  assert.ok(ct.toString('hex').startsWith('d31a8d34648e60db7b86afbc53ef7ec2a4aded51296e08fea9e2b5a736ee62d6'));
  assert.strictEqual(c.getAuthTag().toString('hex'), '1ae10b594f09e26a7e902ecbd0600691'); ok('ChaCha20-Poly1305 matches RFC 8439 section 2.8.2');

  console.log('B. Shared interop vectors (same file as the Android unit test)');
  const keys = { x25519Private: vectors.responder.x25519PrivateB64, x25519Public: vectors.responder.x25519PublicB64, ed25519Private: vectors.responder.ed25519SeedB64, ed25519Public: vectors.responder.ed25519PublicB64 };
  assert.strictEqual(lib.verifyEnvelope(vectors.plainEnvelope), null); ok('plain vector: signature + sender-id verify');
  assert.strictEqual(lib.signedBytes(vectors.plainEnvelope).toString('hex'), vectors.plainSignedBytesHex); ok('canonical signed bytes (unicode name, pipe, emoji) are stable');
  assert.strictEqual(lib.signedBytes(vectors.sealedEnvelope).toString('hex'), vectors.sealedSignedBytesHex);
  assert.strictEqual(lib.verifyEnvelope(vectors.sealedEnvelope), null); ok('sealed vector: signature verifies');
  const opened = lib.openSealed(vectors.sealedEnvelope.b, keys);
  assert.deepStrictEqual(opened, { text: 'Two people trapped \u2014 2nd floor', lat: 26.7606, lon: 83.3732 }); ok('sealed vector opens to the expected plaintext');
  assert.strictEqual(vectors.sealed.sealedBodyB64, vectors.sealedEnvelope.b);
  const rawSealed = Buffer.from(vectors.sealed.sealedBodyB64, 'base64');
  assert.strictEqual(rawSealed.subarray(0, 32).toString('base64'), vectors.sealed.ephemeralPublicB64);
  assert.strictEqual(rawSealed.subarray(32, 44).toString('hex'), vectors.sealed.nonceHex); ok('sealed layout = ephPub(32) || nonce(12) || ct || tag(16)');
  assert.strictEqual(lib.signAck(vectors.ack.id, vectors.ack.status, keys), vectors.ack.sigB64); ok('ack signature is reproducible');
  assert.strictEqual(vectors.responder.publicKeyB64, lib.responderPublicKey(keys)); ok('64-byte responder key string = X25519 pub || Ed25519 pub');
  assert.strictEqual(lib.verifyEnvelope({ ...vectors.plainEnvelope, ty: 'SAFE' }), 'bad signature');
  assert.strictEqual(lib.verifyEnvelope({ ...vectors.plainEnvelope, ttl: 1, hop: 9, path: [] }), null); ok('tampering detected; ttl/hop/path may change in transit');
  assert.throws(() => lib.openSealed(vectors.sealedEnvelope.b, lib.generateKeys())); ok('wrong responder key cannot open the sealed box');
  const flipped = Buffer.from(rawSealed); flipped[flipped.length - 20] ^= 1;
  assert.throws(() => lib.openSealed(flipped.toString('base64'), keys)); ok('modified ciphertext is rejected (AEAD tag)');

  console.log('C. HTTP API');
  const srv = require('../server');
  await new Promise((r) => srv.server.listen(0, '127.0.0.1', r));
  const port = srv.server.address().port;
  const gw = { 'x-gateway-key': srv.GATEWAY_KEY };
  const auth = { Authorization: 'Bearer ' + srv.RESPONDER_TOKEN };

  let r = await call(port, 'GET', '/api/health'); assert.strictEqual(r.code, 200); assert.strictEqual(r.headers['x-content-type-options'], 'nosniff'); ok('health + security headers');
  r = await call(port, 'GET', '/'); assert.strictEqual(r.code, 200); assert.ok(r.headers['content-security-policy'].includes("frame-ancestors 'none'")); ok('dashboard served with CSP');
  assert.ok(!/innerHTML|document\.write|eval\(/.test(fs.readFileSync(path.join(__dirname, '..', 'public', 'index.html'), 'utf8'))); ok('dashboard never uses innerHTML/eval (message text is untrusted)');
  r = await call(port, 'GET', '/api/public-key'); const pubKey = r.json.responderPublicKey;
  const raw = Buffer.from(pubKey, 'base64'); assert.strictEqual(raw.length, 64); ok('public key endpoint returns 64 bytes');
  const serverEdPub = lib.pubObj(lib.SPKI_ED25519, raw.subarray(32, 64));

  const plainEnv = phoneEnvelope({ text: 'two people trapped', lat: 26.76, lon: 83.37 });
  const sealedEnv = phoneEnvelope({ text: 'water needed', lat: 20.1, lon: 85.2, sealed: true, responderXPublicB64: raw.subarray(0, 32).toString('base64') });
  const forged = { ...plainEnv, b: plainEnv.b.replace('trapped', 'FAKE') };
  r = await call(port, 'POST', '/api/messages', { messages: [] }); assert.strictEqual(r.code, 401); ok('upload without gateway key -> 401');
  r = await call(port, 'POST', '/api/messages', { gatewayId: 'g1', messages: [plainEnv, sealedEnv, forged, vectors.plainEnvelope] }, gw);
  assert.strictEqual(r.code, 200); assert.strictEqual(r.json.accepted.length, 3); assert.strictEqual(r.json.rejected.length, 1); assert.strictEqual(r.json.rejected[0].reason, 'bad signature'); ok('upload: 3 valid accepted (incl. the shared vector), forged rejected');
  r = await call(port, 'POST', '/api/messages', { messages: [plainEnv], check: [] }, gw);
  assert.strictEqual(r.json.accepted.length, 0); assert.strictEqual(r.json.duplicates.length, 1); ok('duplicate upload is not stored twice (idempotent)');
  const ack = r.json.acks[0];
  assert.ok(crypto.verify(null, Buffer.from(`LLM-ACK|${ack.id}|${ack.status}`), serverEdPub, Buffer.from(ack.sig, 'base64'))); ok('ack returned to the gateway phone is signed by the responder key');

  assert.strictEqual((await call(port, 'GET', '/api/responder/messages')).code, 401); ok('dashboard API needs the responder token');
  const list = (await call(port, 'GET', '/api/responder/messages', undefined, auth)).json.messages;
  assert.strictEqual(list.length, 3);
  assert.ok(list.find((m) => m.text === 'water needed' && m.lat === 20.1 && m.sealed && m.decrypted)); ok('sealed message decrypted server-side and listed');
  assert.ok(list.find((m) => m.id === vectors.plainEnvelope.id && m.senderName === vectors.plainEnvelope.sn && m.text === 'water & medicine needed')); ok('shared vector stored with exact unicode sender name');
  const id = plainEnv.id;
  r = await call(port, 'POST', `/api/responder/messages/${id}/status`, { status: 'DISPATCHED' }, auth); assert.strictEqual(r.code, 200); ok('responder can set status');
  assert.strictEqual((await call(port, 'POST', `/api/responder/messages/${id}/status`, { status: 'HACKED' }, auth)).code, 400); ok('invalid status rejected');
  assert.strictEqual((await call(port, 'POST', '/api/responder/messages/does-not-exist/status', { status: 'RESOLVED' }, auth)).code, 404); ok('unknown message -> 404');
  r = await call(port, 'POST', '/api/messages', { messages: [], check: [id, 'unknown-id'] }, gw);
  assert.strictEqual(r.json.acks.length, 1); assert.strictEqual(r.json.acks[0].status, 'DISPATCHED'); ok('gateway phone receives the updated status on its next sync');

  assert.strictEqual((await call(port, 'POST', '/api/messages', '{not json', gw, true)).code, 400); ok('malformed JSON -> 400');
  assert.strictEqual((await call(port, 'POST', '/api/messages', JSON.stringify({ messages: [], pad: 'x'.repeat(1100000) }), gw, true)).code, 413); ok('oversized body -> 413');
  r = await call(port, 'POST', '/api/messages', { messages: [{ id: 'x' }, null, 5, 'str'] }, gw); assert.strictEqual(r.json.rejected.length, 4); ok('garbage envelopes are rejected, not crashing');

  let last = 0;
  for (let i = 0; i < 8; i++) last = (await call(port, 'GET', '/api/responder/messages', undefined, { Authorization: 'Bearer wrong' })).code;
  assert.strictEqual(last, 429); ok('repeated wrong tokens -> 429 (brute-force protection)');
  assert.strictEqual((await call(port, 'GET', '/api/responder/messages', undefined, auth)).code, 429); ok('lock-out also blocks the right token during the window');
  srv.fails.clear();
  assert.strictEqual((await call(port, 'GET', '/api/responder/messages', undefined, auth)).code, 200);

  const persisted = JSON.parse(fs.readFileSync(path.join(process.env.DATA_DIR, 'messages.json'), 'utf8'));
  assert.strictEqual(persisted.length, 3); ok('messages persisted to disk');

  srv.server.close();
  console.log(`\n${passed} backend checks passed`);
  process.exit(0);
})().catch((e) => { console.error('FAILED after', passed, 'checks:', e); process.exit(1); });
