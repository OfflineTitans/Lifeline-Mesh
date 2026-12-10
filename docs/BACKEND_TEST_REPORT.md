# Backend test report

Run in the build sandbox: Node v22 (no npm packages, no network), `cd backend && npm test`.
Date of run: 2026-12-07. Result: **36 / 36 checks passed**. The output below is the real, unedited console output.

What this proves: the Node.js backend and its crypto behave as specified, and its primitives are the standard ones
(RFC known-answer tests). What it does **not** prove: that the Android code produces/accepts the same bytes. That half is
`app/src/test/.../CryptoInteropTest.kt`, which reads the same `interop-vectors.json`, and is **written but not executed**
(no Android/Kotlin toolchain here). After the first successful Gradle run, execute
`node backend/scripts/verify-android-vector.js` to check the reverse direction (Tink-sealed envelope opened by Node).

```
A. Standard known-answer tests
  ✔ X25519 matches RFC 7748 section 6.1
  ✔ Ed25519 matches RFC 8032 test 1 (deterministic signatures)
  ✔ HKDF-SHA256 matches RFC 5869 test case 1
  ✔ HKDF-SHA256 with empty salt matches RFC 5869 test case 3
  ✔ ChaCha20-Poly1305 matches RFC 8439 section 2.8.2
B. Shared interop vectors (same file as the Android unit test)
  ✔ plain vector: signature + sender-id verify
  ✔ canonical signed bytes (unicode name, pipe, emoji) are stable
  ✔ sealed vector: signature verifies
  ✔ sealed vector opens to the expected plaintext
  ✔ sealed layout = ephPub(32) || nonce(12) || ct || tag(16)
  ✔ ack signature is reproducible
  ✔ 64-byte responder key string = X25519 pub || Ed25519 pub
  ✔ tampering detected; ttl/hop/path may change in transit
  ✔ wrong responder key cannot open the sealed box
  ✔ modified ciphertext is rejected (AEAD tag)
C. HTTP API
  ✔ health + security headers
  ✔ dashboard served with CSP
  ✔ dashboard never uses innerHTML/eval (message text is untrusted)
  ✔ public key endpoint returns 64 bytes
  ✔ upload without gateway key -> 401
  ✔ upload: 3 valid accepted (incl. the shared vector), forged rejected
  ✔ duplicate upload is not stored twice (idempotent)
  ✔ ack returned to the gateway phone is signed by the responder key
  ✔ dashboard API needs the responder token
  ✔ sealed message decrypted server-side and listed
  ✔ shared vector stored with exact unicode sender name
  ✔ responder can set status
  ✔ invalid status rejected
  ✔ unknown message -> 404
  ✔ gateway phone receives the updated status on its next sync
  ✔ malformed JSON -> 400
  ✔ oversized body -> 413
  ✔ garbage envelopes are rejected, not crashing
  ✔ repeated wrong tokens -> 429 (brute-force protection)
  ✔ lock-out also blocks the right token during the window
  ✔ messages persisted to disk

36 backend checks passed
```

## Coverage map
| Area | Checks |
|---|---|
| Primitives vs RFCs | X25519 (RFC 7748), Ed25519 (RFC 8032), HKDF-SHA256 incl. empty salt (RFC 5869 case 1 and 3), ChaCha20-Poly1305 (RFC 8439) |
| Shared vectors | canonical signed bytes with unicode/pipe/emoji sender name, signature + sender-id binding, sealed-box layout and decryption, ack signature, 64-byte responder key, tamper + wrong-key + modified-ciphertext rejection |
| Auth | gateway key required, responder token required, 5 wrong tokens -> 429 lock-out (also blocks the right token inside the window) |
| Sync | accept / duplicate / reject classification, idempotent re-upload, signed acks, status updates visible on the next gateway sync, unknown ids ignored |
| Robustness | malformed JSON 400, oversize 413, garbage envelopes, persistence to disk, no `innerHTML`/`eval` in the dashboard, CSP + security headers |

## Not covered
Concurrent uploads from several gateways, HTTPS (terminate TLS in a reverse proxy), long-running memory growth (store capped at 50 000 messages), the dashboard UI in a real browser.
