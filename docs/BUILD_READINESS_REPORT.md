# Final build-readiness report

Date: 2026-12-07. Environment of the authors: Node 22, JRE 21 (no Android SDK, no Kotlin compiler, no Gradle, no network).
Everything under "Verified by actual execution" really ran; everything else is labelled as what it is.

## 1. Verified by actual execution
| What | How | Result |
|---|---|---|
| Backend: 36 checks (RFC 7748 / 8032 / 5869 / 8439 known answers, shared interop vectors, auth, dedup, sealed boxes, status updates, 429 lock-out, 413/400 handling, CSP/headers, persistence, dashboard has no `innerHTML`) | `cd backend && npm test` | **36/36 passed** (docs/BACKEND_TEST_REPORT.md) |
| Interop vectors regenerate byte-identically and match the copy used by the Android test | `node backend/scripts/make-vectors.js`, `cmp` | identical |
| Backend starts with `GATEWAY_KEY`/`RESPONDER_TOKEN` env vars; `/api/health`, dashboard `GET /`, authenticated list, wrong key -> 401 | `node server.js` + `curl` | worked |
| `gradlew` checksum guard: wrong checksum refused and file deleted, override flag works, no-network/no-gradle gives a clear error, `sh -n` OK | executed with a fake jar served from `file://` | worked |
| CI YAML syntax | `yaml.safe_load` | parses (workflow itself NOT run) |
| Dependency script list mode | `sh tools/verify_dependencies.sh --list` | lists 21 coordinates + 3 plugins (online check NOT run) |
| Web verification that the dependency versions exist | official Google pages/release notes, Maven Central, osmdroid README, Tink docs, org.json on Central | see docs/DEPENDENCY_VERIFICATION.md (not the same as a Gradle resolve) |

## 2. Checked by static analysis (no compiler)
| What | Tool | Result |
|---|---|---|
| 40 Kotlin files: balanced braces, project imports resolve, used types imported, known library functions imported, `by` delegates have `getValue/setValue`, every implementation overrides its interface (`MeshTransport`, `TransportListener`, `MessageStore`, `Identity`, `LocationSource`, `SettingsSource`) | `python3 tools/static_check.py` (mutation-tested: catches deleted import, missing override, bad import path, extra brace) | no findings |
| Manual line-by-line trace of all 16 `MeshEngineTest` cases and the interop test against the engine code, including thread ordering of fake-radio callbacks | reading | consistent; the one real defect found earlier (HELLO racing `onConnected`) was fixed |
| Replaced the one Tink call I could not confirm (`newKeyPairFromSeed`) | grep | no longer used |

Static analysis cannot see type errors, wrong parameter names/overloads, nullability, Compose rules, Room/KSP validation or Gradle resolution.

## 3. Written but NOT executed (needs a machine with the Android SDK or CI)
| What | Command |
|---|---|
| Compile + debug APK | `gradle :app:assembleDebug` (or `./gradlew ...`, or Android Studio *Run*) |
| 16 mesh-engine tests: relay A->B->C without A-C traffic, hops/TTL/path, every node stores+forwards, triangle dedup, TTL expiry, priority order, store-carry-forward, failed-transfer retry, reconnect without resend, forged/tampered rejection, 48 h expiry, rate limit, sealed bodies, verified/forged/open-mode acks | `./gradlew :app:testDebugUnitTest --tests "com.offlinetitans.lifeline.MeshEngineTest"` |
| Interop, Android side (Tink signature byte-identical to Node, canonical bytes, X25519/HKDF values, Tink opens Node's sealed box, ack signature) + writes `app/build/interop/android-vector.json` | `./gradlew :app:testDebugUnitTest --tests "com.offlinetitans.lifeline.CryptoInteropTest"` |
| Interop, reverse direction (Node opens the envelope sealed by Tink) | `node backend/scripts/verify-android-vector.js` (run after the line above) |
| Envelope tests | `./gradlew :app:testDebugUnitTest --tests "com.offlinetitans.lifeline.EnvelopeTest"` |
| All JVM tests at once | `./gradlew :app:testDebugUnitTest` (HTML report: `app/build/reports/tests/testDebugUnitTest/index.html`) |
| Room DAO tests (real SQL) | `./gradlew :app:connectedDebugAndroidTest` with a phone/emulator attached |
| CI that does all of the above | push to GitHub, Actions tab, workflow `ci` |
Known risks when you run them for the first time: a compile error somewhere in ~7,000 lines of never-compiled Kotlin; the Java signatures of Tink's `X25519`/`Hkdf` (written from memory); Compose/Room/KSP annotation validation.

## 4. Requires physical phone testing (nothing below has been done)
Nearby Connections discovery/connection/payload exchange; the A->B->C relay on three phones (docs/THREE_PHONE_TOPOLOGY.md, docs/DEVICE_TEST_CHECKLIST.md); permissions on Android 8-14; foreground service lifetime and OEM battery killers; reconnect behaviour; the runtime `enforceFilter()` path; GPS tagging; gateway sync over Wi-Fi; battery use; maximum group size.

## Verdict
**Ready to be built, not yet proven to build.** All version pins are now backed by an official source, the wrapper is checksum-guarded, the tests exist and are traced by hand, and CI is prepared. The first compile is the next real milestone; send me the exact Gradle/Kotlin errors and I will fix them.
