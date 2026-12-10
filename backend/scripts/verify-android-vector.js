'use strict';
// Reverse interop check: verifies an envelope PRODUCED BY THE ANDROID CODE (Tink) with the backend's lib.js.
//   1. ./gradlew testDebugUnitTest      (writes app/build/interop/android-vector.json)
//   2. node backend/scripts/verify-android-vector.js [path-to-android-vector.json]
const fs = require('fs');
const path = require('path');
const assert = require('assert');
const lib = require('../lib');

const file = process.argv[2] || path.join(__dirname, '..', '..', 'app', 'build', 'interop', 'android-vector.json');
if (!fs.existsSync(file)) {
  console.error(`Not found: ${file}\nRun the Android unit tests first (./gradlew testDebugUnitTest), or pass the path.`);
  process.exit(2);
}
const android = JSON.parse(fs.readFileSync(file, 'utf8'));
const vectors = require('../testvectors/interop-vectors.json');
const keys = { x25519Private: vectors.responder.x25519PrivateB64, x25519Public: vectors.responder.x25519PublicB64,
  ed25519Private: vectors.responder.ed25519SeedB64, ed25519Public: vectors.responder.ed25519PublicB64 };

assert.strictEqual(lib.verifyEnvelope(android.envelope), null, 'signature / sender id of the Android-produced envelope must verify');
console.log('  ✔ Android-signed envelope verifies (Ed25519, canonical bytes, sender id bound to key)');
assert.strictEqual(android.envelope.sl, true);
const opened = lib.openSealed(android.envelope.b, keys);
const expected = JSON.parse(android.plaintextJson);
assert.deepStrictEqual({ text: opened.text, lat: opened.lat, lon: opened.lon }, { text: expected.t, lat: expected.la, lon: expected.lo });
console.log('  ✔ Backend decrypted the Tink-sealed body:', JSON.stringify(opened));
console.log('Android -> backend interop OK');
