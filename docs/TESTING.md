# Testing guide

## 0. Before anything: backend self-test (works anywhere)
`cd backend && npm test` → expect `36 backend checks passed` (RFC known-answer tests, shared interop vectors, auth, dedup, hardening). It does **not** exercise the Android code; see docs/BUILD_VERIFICATION.md for the Android tests (`./gradlew testDebugUnitTest`) and docs/DEVICE_TEST_CHECKLIST.md for the three-phone procedure.

## 1. Build
Open in Android Studio → Sync → Run on a physical phone (never compiled by the authors; expect to fix small errors). First compile errors (if any) are most likely small API/import
mismatches; fix them and tell us the messages. Run `Build > Make Project` on all three phones' installs (same APK).

## 2. Phone preparation (each phone)
* Android 8+ with Google Play Services, **Bluetooth ON, Location (GPS) ON**, Wi-Fi ON (it does not need to be connected).
* Install the app, accept **all** permission prompts (Nearby devices, Location, Notifications). Keep the app open for the first test.
* Settings → give each phone a distinct display name: `Phone-A`, `Phone-B`, `Phone-C`. Tap *Save*, then turn mesh OFF/ON on Home.
* Disable battery optimisation for the app if a phone kills the service.
* Turn **mobile data and internet off** (airplane mode, then Bluetooth + Wi-Fi back on) to prove it works offline.

## 3. Test cases
| # | Steps | Expected |
|---|---|---|
| T1 | Launch app | Home shows MESH ON, "Searching…", OFFLINE chip |
| T2 | Deny location, tap SOS | Message created without GPS; appears in History as Pending |
| T3 | A and B close together, wait ≤30 s | Both show the other as *Connected* on Nearby |
| T4 | A taps SOS | B gets it (History → Received); A's status becomes *Relayed ×1* (hop ack) |
| T5 | Restart nothing; A sends the same again? | New message id each time; no duplicates on B |
| T6 | Reconnect A–B (toggle mesh on B) | Nearby "Duplicates dropped" may rise; History shows no duplicate cards |
| T7 | **Relay**: place A and C far apart (>~30 m or different rooms), B between; all three mesh ON | See demo script. C receives A's SOS; detail shows path A → B |
| T8 | Move A away, C still holds message | C keeps the message (store-carry) and forwards to any new device |
| T9 | Set TTL=1 on A, repeat T7 | B receives (ttl 0) but does NOT forward to C |
| T10 | Switch B off mid-transfer, back on | Reconnects automatically within ~10–20 s; pending message resent |
| T11 | Gateway: start backend, give phone B the URL+key, connect it to the same Wi-Fi, tap *Sync* | Message appears on dashboard; phone A/B/C status → *Delivered* after ack floods back |
| T12 | Dashboard: set status DISPATCHED, press *Sync* on gateway phone | Detail screen shows responder status DISPATCHED on all phones holding the message |
| T13 | Paste responder key on all phones, send SOS | B/C show "🔒 Encrypted for responders"; dashboard shows the text + position |
| T14 | Airplane mode with only Bluetooth allowed | Mesh still works (Nearby falls back to BLE/Classic) |

## 4. Verifying the relay really happened
Open the message on Phone C → **Message journey** lists `Origin: Phone-A`, `Relayed by: Phone-B`, `Stored on this device`.
Phone B's Detail → *Relay log* shows `← received from Phone-A`, `→ sent to Phone-C`, `✔ confirmed by Phone-C`.
To force A and C apart: use two rooms/floors or ~40+ m, check on Nearby that A does **not** list C.

## 5. Troubleshooting
* Nothing is discovered: check Bluetooth + Location are ON (required on Android 11/12), permissions granted, same app version, all phones have mesh ON; the red `⚠` text on Home/Nearby shows Nearby error codes.
* Discovery works but connect fails: toggle the mesh switch; wait 20 s (the second phone retries after ~8 s).
* Service stops after minutes: disable battery optimisation; keep the notification.
* Gateway sync fails: `adb logcat` plus the Settings status line; the phone must reach `http://<laptop-ip>:8080` (same Wi-Fi, firewall open). The app allows cleartext HTTP for this demo only.
* Use `adb logcat -s MeshEngine NearbyTransport` to watch frames.
