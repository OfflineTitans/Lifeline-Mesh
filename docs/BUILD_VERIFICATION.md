# Build verification report (honest)

> Superseded for the final status by docs/BUILD_READINESS_REPORT.md. Kept for the history of fixes.

## Result in one line
**The Android project was NOT compiled, NOT unit-tested and NOT run on any device in this delivery. No APK exists.**
The sandbox had: Node 22, a JRE 21 with the `jdk.compiler` module, no Android SDK, no Kotlin compiler, no Gradle,
no wrapper JAR, no Maven caches and no network. Anything that needs those is listed under "Not done".

## What was actually executed
| Check | Tool | Result |
|---|---|---|
| Backend self-test (36 checks incl. RFC vectors, shared interop vectors, auth, dedup, hardening) | `node backend/scripts/selftest.js` | passed (see BACKEND_TEST_REPORT.md) |
| Interop vectors regenerate byte-identically and are identical in `backend/testvectors` and `app/src/test/resources` | `make-vectors.js`, `cmp` | passed |
| README commands for the backend (`npm test`, `node server.js` with env vars, `/api/health`, dashboard `GET /`, wrong key -> 401, `genkeys`) | executed by hand | worked |
| `gradlew` offline failure mode (no jar, no network, no gradle) | executed | exits with a clear message, does not hang; `sh -n` syntax OK |
| Kotlin static sanity check (40 files): balanced braces, project imports resolve, used types imported, well-known functions imported, `by` delegates have `getValue/setValue`, every implementation overrides its interface members | `python3 tools/static_check.py` | no problems found |
| Mutation test of that checker (deleted import, un-overridden member, bad import path, extra brace) | executed | all 4 mutations detected, sources restored |

`tools/static_check.py` is a heuristic **not a compiler**. It cannot see type errors, wrong parameter names, wrong
overloads, nullability, Compose rules or Room/KSP validation. Expect a handful of compile errors on first build.

## Manual code review done in this pass (fixes made)
1. **Testability refactor (no behaviour removed):** `MeshEngine` now depends on interfaces (`MeshTransport`, `MessageStore`, `Identity`, `LocationSource`, `SettingsSource`) instead of Android classes, so the production engine is unit-tested on the JVM. Crypto without Android dependencies moved to `security/Crypto.kt`; `android.util.Base64` replaced by `java.util.Base64`.
2. **Race fixed:** a HELLO that arrived before the `onConnected` callback used to be discarded; `onConnected` no longer resets peer state and pushes immediately if the HELLO is already known. `ackSent` is now cleared on disconnect.
3. **Reconnect collisions:** reconnect after a drop now uses the same smaller-node-id-first tie-break as the first connection.
4. **Mesh test topology filter** (Settings > "Only connect to these node IDs"): refuses connections from other phones so a real A-B-C chain can be forced when all phones are in one room. Still real radio traffic; a red "TEST FILTER ACTIVE" chip is shown.
5. **Manifest/network:** blanket `usesCleartextTraffic` removed. Release = HTTPS only (`network_security_config`), debug builds override it to allow the LAN demo backend.
6. **Lifecycle:** sticky restarts of `MeshService` no longer revive a mesh the user switched off; Home screen now warns when Bluetooth or Location is off (silent discovery killers) with buttons to the settings pages.
7. **Backend hardening:** auth-failure rate limit (429), CSP + security headers, store cap, graceful 413 handling, persist on SIGINT/SIGTERM.
8. **Dependencies re-verified against official sources in the second pass:** see docs/DEPENDENCY_VERIFICATION.md (nearby changed to 19.3.0; location 21.3.0, tink-android 1.13.0, osmdroid 6.1.18 confirmed). The old note below is superseded: AGP 8.5.2 / Gradle 8.7 / Kotlin 1.9.24 / Compose compiler 1.5.14 / KSP 1.9.24-1.0.20 / Compose BOM 2024.06.00 / Room 2.6.1 / Navigation 2.7.7 / Lifecycle 2.8.3 are a known compatible set. (old text) four versions were unverified: now verified, see the new document.

## Tests written (but not executed here)
| File | Runs with | What it checks |
|---|---|---|
| `app/src/test/.../MeshEngineTest.kt` (16 tests) | `./gradlew testDebugUnitTest` | real engine: A->B->C relay without A-C traffic, hop/ttl/path, every node stores+forwards, duplicate drop in a triangle, TTL expiry, priority order, store-carry-forward across time, failed-transfer retry, reconnect without resend, forged/tampered/malformed rejection, 48 h expiry, rate limit, sealed bodies hidden from relays, verified acks (flood, stop forwarding, status update), forged acks, open-mode acks |
| `.../CryptoInteropTest.kt` | same | Tink signature byte-identical to Node, canonical bytes identical, X25519/HKDF values identical, Tink opens Node's sealed box, ack signature identical, writes `build/interop/android-vector.json` for Node to verify |
| `.../EnvelopeTest.kt` | same | JSON round trip, validation limits, which fields are signed |
| `app/src/androidTest/.../MessageDaoTest.kt` | `./gradlew connectedDebugAndroidTest` (device) | the real Room SQL: ordering, ttl/age/ack filters, hop-ack and expiry transitions, ack idempotence |

Test doubles replace only the **radio** (`FakeTransport`) and the **database** (`InMemoryMessageStore`, which mirrors the SQL). They prove the logic, not Nearby Connections.
I traced each test against the engine code by hand; that is not the same as running them.

## Not done (cannot be done in this environment)
- Compile (`assembleDebug`) -> **no APK**.
- Run any Kotlin test, including the Tink-based interop test (Tink was not available offline).
- Ship `gradle-wrapper.jar` (a binary I cannot generate). `gradlew`/`gradlew.bat` are included and fetch the official jar for tag v8.7.0 on first use, or fall back to `gradle wrapper`. Android Studio does not need them.
- Any physical-phone test. **No claim of a successful phone test is made anywhere.**

## How to get real verification quickly
1. Android Studio: open folder, Sync, `Run`. Fix compile errors, run `./gradlew testDebugUnitTest`.
2. Or push the folder to GitHub: `.github/workflows/ci.yml` (also untested) compiles, runs unit tests, runs the Android->Node interop check and uploads the debug APK.
3. Then follow `docs/DEVICE_TEST_CHECKLIST.md` with three phones.
