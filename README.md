# Lifeline Mesh: PS03 Digital Survivor (Team OfflineTitans)

Offline-first emergency messenger for Android. Phones create signed SOS messages, store them locally and relay them hop by
hop (store-carry-forward) over **Google Nearby Connections** with no internet or cellular. Any phone that gets a network
becomes a **gateway** and uploads to a Node.js backend with a responder dashboard.

> ## Read this first: verification status
> * The **Node.js backend was executed**: `npm test` = 36/36 checks passed (docs/BACKEND_TEST_REPORT.md).
> * Final status in one page: docs/BUILD_READINESS_REPORT.md.
> * The **Android app has never been compiled, unit-tested or run on a phone** (the build sandbox had no Android SDK, Kotlin
>   compiler, Gradle or network). **There is no APK** and no `gradle-wrapper.jar` in this ZIP.
> * Real tests for the Android logic are written (`app/src/test`, `app/src/androidTest`) but unexecuted.
> * Expect to fix a few compile errors on first build. See docs/BUILD_VERIFICATION.md for exactly what was and was not verified.

## 1. Build the Android app
Requirements: Android Studio Koala (2024.1) or newer, JDK 17 (bundled), internet for the first Gradle sync.

**Android Studio (recommended):** `File > Open` the `LifelineMesh` folder, wait for the Gradle sync (it downloads Gradle 8.7 from
`gradle/wrapper/gradle-wrapper.properties`), then run the `app` configuration on a **real phone** (Android 8+, Google Play Services; emulators cannot do Nearby/Bluetooth).

**Command line:** `./gradlew :app:assembleDebug` (Windows: `gradlew.bat :app:assembleDebug`). If `gradle/wrapper/gradle-wrapper.jar` is missing the script downloads
the official one for Gradle v8.7.0 once, or runs `gradle wrapper --gradle-version 8.7` if Gradle is installed.
Output: `app/build/outputs/apk/debug/app-debug.apk`.

**No local setup:** push the folder to GitHub; `.github/workflows/ci.yml` (never run by the authors) builds the debug APK, runs the unit tests and the Android->Node interop check, and uploads the APK.

**Check the dependency versions first (needs internet):** `sh tools/verify_dependencies.sh`. Pinned and sourced versions: docs/DEPENDENCY_VERIFICATION.md (`play-services-nearby 19.3.0`, `play-services-location 21.3.0`, `tink-android 1.13.0`, `osmdroid-android 6.1.18`).

**Gradle wrapper:** `gradle-wrapper.properties` pins Gradle 8.7 with its SHA-256. The binary `gradle-wrapper.jar` is not in the ZIP; `./gradlew` downloads the official one from the Gradle repository (tag v8.7.0) and verifies its SHA-256, or you run `gradle wrapper --gradle-version 8.7` once, or just use Android Studio.

Rename the app: change `appName` in `gradle.properties`. Package: `com.offlinetitans.lifeline`.

## 2. Run the automated tests
```
python3 tools/static_check.py                  # heuristic Kotlin sanity check (not a compiler), runs anywhere
cd backend && npm test                         # backend: 36 checks, Node 18+, no npm install needed
./gradlew :app:testDebugUnitTest              # Android JVM tests: 16 engine tests, crypto interop, envelope (needs the Android SDK)
./gradlew :app:testDebugUnitTest --tests "com.offlinetitans.lifeline.MeshEngineTest"      # only the engine tests
./gradlew :app:testDebugUnitTest --tests "com.offlinetitans.lifeline.CryptoInteropTest"   # only the Android half of the interop
node backend/scripts/verify-android-vector.js  # AFTER the line above: Node opens an envelope sealed by the Android code
./gradlew :app:connectedDebugAndroidTest       # Room DAO tests on a connected phone/emulator
```
Run `node backend/scripts/make-vectors.js` only if you change the wire format; it rewrites `backend/testvectors/interop-vectors.json` and `app/src/test/resources/interop-vectors.json`.

## 3. Run the backend + dashboard
```
cd backend
GATEWAY_KEY=mykey RESPONDER_TOKEN=mytoken node server.js      # Windows PowerShell: $env:GATEWAY_KEY="mykey"; $env:RESPONDER_TOKEN="mytoken"; node server.js
```
Unset keys are generated randomly and printed. The server prints the **responder public key**: paste it into each phone (Settings) to
encrypt text + location. Dashboard: `http://<laptop-ip>:8080/` (sign in with the responder token). Phone: Settings > Backend URL
`http://<laptop-ip>:8080`, Gateway key, *Save*, *Sync with gateway now*. Plain `http` works in **debug builds only**; release builds require HTTPS.
`npm run genkeys` prints the responder key again; private keys live in `backend/keys.json` (git-ignored).

## 4. Test on three phones
See `docs/THREE_PHONE_TOPOLOGY.md` (exact steps to make A and C unable to connect while B reaches both), `docs/DEVICE_TEST_CHECKLIST.md` (blank result table) and `docs/DEMO_SCRIPT.md`.
In short: Settings shows each phone's Node ID; set the filter to **A: `idB`, B: `idA,idC`, C: `idB`**, save, switch the mesh off/on. Real radio traffic; the app refuses other phones; an orange TEST FILTER ACTIVE chip is shown.

## 5. Layout
```
app/src/main/java/com/offlinetitans/lifeline/
  LifelineApp.kt, Graph.kt, MainActivity.kt      start-up, service locator, permissions + navigation scaffold
  ui/ (theme, screens, components, MainViewModel, Permissions, SystemStatus)   Compose + Material 3, MVVM
  navigation/                    routes + NavHost
  models/ database/ repository/  models; Room entities+DAOs; MessageStore interface + Room implementation
  communication/                 MeshTransport interface, NearbyTransport (Nearby Connections), PeerFilter
  mesh/                          Envelope (wire format), Ports (interfaces), MeshEngine (store-carry-forward)
  security/                      Crypto (pure JVM: Ed25519/X25519/HKDF/ChaCha20-Poly1305 via Tink), CryptoManager (Keystore identity)
  location/ background/ backend/ GPS; foreground service, WorkManager, network monitor; gateway sync client
app/src/test, app/src/androidTest  unit + instrumented tests
backend/  server.js lib.js public/index.html scripts/ testvectors/
docs/     BUILD_VERIFICATION, BACKEND_TEST_REPORT, DEVICE_TEST_CHECKLIST, LIMITATIONS, FEATURES, TESTING, DEMO_SCRIPT
tools/static_check.py
```

## 6. How the mesh works
* Every phone **advertises and discovers at once** (`Strategy.P2P_CLUSTER`), auto-accepts connections (unless the test filter is set). The phone with the smaller node id initiates, the other retries after ~8 s; reconnects use the same rule.
* On connect, phones exchange `HELLO` (ids they hold). Each side sends what the other lacks, **highest priority first**. The receiver verifies signature + limits, stores, answers a hop-ack (`HACK`), and immediately forwards to its *other* neighbours. The same code runs on every phone, so each one independently receives, stores and forwards.
* **Dedup:** `messageId` is the primary key; duplicates are dropped (still hop-acked) and counted. **TTL/hops:** each forward sends `ttl-1`, `hop+1`; at `ttl 0` the phone keeps but never forwards. Messages older than 48 h are not forwarded. 200 frames/min/peer rate limit.
* **Carry:** messages wait in Room until a neighbour appears; a 30 s sweep retries failed transfers.
* **Acks:** hop-ack -> status *Sent*; backend ack (signed by the responder key) floods back -> *Delivered* + responder status (ACKNOWLEDGED/DISPATCHED/RESOLVED).
* **Topology actually used:** a dynamic cluster / partial mesh of short-range links with flooding, no routing tables. A two-phone link is a store-and-forward demo; the relay claim needs three phones (see tests).

## 7. Security architecture
| Goal | Mechanism |
|---|---|
| Link | Nearby Connections encrypts each link; connections are not authenticated (open mesh) |
| Integrity + authenticity | Ed25519 signature over id, sender id/name, type, priority, timestamp, sealed flag, body (length-prefixed canonical bytes). Node id = first 8 bytes of SHA-256(public key). Forged/tampered messages are rejected and counted |
| Confidentiality | Optional sealed box to the responder key: ephemeral X25519 -> HKDF-SHA256 (info `lifeline-v1`, empty salt) -> ChaCha20-Poly1305, layout `ephPub(32)‖nonce(12)‖ct‖tag(16)`. Relays see metadata only |
| Key storage | Ed25519 seed wrapped with an AES-256-GCM key in the Android Keystore; no secrets in source or repo |
| Location privacy | Inside the (sealed) body; optional ~1 km rounding in open mode; GPS never required |
| Backend | Gateway key + responder token (env), constant-time compare, 429 lock-out, CSP, signature verification, signed acks |
Library: Google Tink instead of libsodium (same algorithms, no native packaging). Limits are listed in docs/LIMITATIONS.md.

## 8. Offline maps
osmdroid/OpenStreetMap: tiles you viewed online are cached 30 days; markers always render. No bulk downloader (OSM tile policy forbids it).
For guaranteed offline tiles put an osmdroid archive in the app's `files/osmdroid/` folder (not automated).

Firebase is not used. See docs/FEATURES.md for the implemented / tested / not-implemented matrix.
