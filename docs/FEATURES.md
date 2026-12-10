# Feature checklist (honest)

Legend: **EXEC** = executed and passing in this delivery · **WRITTEN** = code exists, never compiled/run · **TEST-WRITTEN** = automated test exists, not executed · **PARTIAL** · **NO** = not implemented

| Feature | Implementation | Tests | Physical phones |
|---|---|---|---|
| Gradle project (AGP 8.5.2, Kotlin 1.9.24, Compose BOM 2024.06) | WRITTEN | static check only | not built |
| Gradle wrapper | scripts + properties (Gradle 8.7 + SHA-256 pinned); jar downloaded and checksum-verified on first run | `gradlew` checksum guard + offline failure EXEC | n/a |
| Dependency versions | pinned to documented releases | verified by reading official pages; `tools/verify_dependencies.sh` for the online check | n/a |
| Runtime test-topology filter (`enforceFilter`) | WRITTEN | none | not run |
| Compose UI: SOS home, quick buttons, Nearby, History + 7 filters, Detail/journey, Map, Settings, dark/light | WRITTEN | none (no UI tests) | not run |
| SOS / medical / rescue / food-water / safe messages, optional text | WRITTEN | engine tests TEST-WRITTEN | not run |
| GPS tag (optional, never required) | WRITTEN | via fake location, TEST-WRITTEN | not run |
| Room storage + dedup by primary key | WRITTEN | DAO tests TEST-WRITTEN (device) | not run |
| Nearby Connections transport (advertise + discover, auto-connect, tie-break, reconnect, test filter) | WRITTEN | none possible without radios | **not run** |
| Store-carry-forward, HELLO have-list, priority order, retry | WRITTEN | TEST-WRITTEN (real engine, fake radio) | not run |
| Multi-hop A->B->C relay, TTL, hop count, path | WRITTEN | TEST-WRITTEN | **not run** |
| Hop acks, responder acks (verified/unverified), status flood | WRITTEN | TEST-WRITTEN | not run |
| Ed25519 signing, Keystore-wrapped identity | WRITTEN | interop TEST-WRITTEN | not run |
| Sealed boxes (X25519 + HKDF + ChaCha20-Poly1305) | WRITTEN | backend side EXEC; Android side TEST-WRITTEN | not run |
| Cross-platform byte-compat (signatures, canonical bytes, sealed layout) | both sides | Node EXEC; Kotlin TEST-WRITTEN | n/a |
| Foreground service, permissions API 26-34, WorkManager sync, Bluetooth/location warnings | WRITTEN | none | not run |
| Gateway sync client | WRITTEN | server side EXEC | not run |
| Node.js backend (auth, verification, dedup, acks, status API, rate limit, headers) | **EXEC** | 36 checks EXEC | n/a |
| Responder dashboard | WRITTEN (XSS-safe checked by test) | static test EXEC | not opened in a browser here |
| Offline map | PARTIAL (cache + always-visible markers; no bundled tiles) | none | not run |
| Wi-Fi Direct / raw BLE custom mesh | NO (Nearby chooses the radio) | | |
| libsodium | NO (Tink, same algorithms) | | |
| Firebase, iOS, LoRa, i18n, battery-aware routing | NO | | |
| Debug APK | **NO** (cannot be built here) | | |

See docs/LIMITATIONS.md and docs/BUILD_VERIFICATION.md.
