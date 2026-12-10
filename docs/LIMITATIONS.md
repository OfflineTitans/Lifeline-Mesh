# Remaining limitations

**Verification gaps (this delivery)**
- Android code never compiled or run; no APK; Kotlin/Compose/Room/Nearby API usage is reviewed by reading only.
- Unit/instrumented tests are written but unexecuted. Tink-side interop is unexecuted (Node side verified with RFC vectors).
- `gradle-wrapper.jar` not shipped (downloaded and SHA-256 checked by `gradlew` on first run, or created by Android Studio / `gradle wrapper`). The pinned jar checksum was quoted from a public bot PR and should be compared once with gradle.org/release-checksums.
- Dependency versions were verified by reading official pages, not by a Gradle resolve (`sh tools/verify_dependencies.sh` does the online check). osmdroid is archived (no updates). Java signatures of Tink `X25519`/`Hkdf` unverified until the first compile.
- The test-topology filter trusts the node ID a phone advertises; it is a test tool, not security.

**Protocol / architecture**
- Flooding with TTL, not routing: battery and bandwidth grow with crowd size. Nearby limits simultaneous links per phone; behaviour with dozens of phones is untested.
- Nearby Connections picks the radio (BLE / Bluetooth / Wi-Fi); there is no custom Wi-Fi Direct or raw BLE mesh. Requires Google Play Services (not usable on Huawei/AOSP-only devices); no iOS.
- Open mesh: any nearby phone can connect and relay. Spam is limited by signatures, validation and a 200 frames/min limit only. No peer reputation, no revocation.
- `ttl`, `hop`, `path` are unsigned (they must change per hop): a malicious relay can falsify them or drop messages. Hop acks are unauthenticated.
- Identities are trust-on-first-use; there is no PKI. Responder acks are authenticated only when the responder key is configured; otherwise accepted unverified (they then never stop forwarding).
- Without a responder key, text and location are readable by every relay (open mode). With a key, metadata (type, priority, sender id/name, time, hop path) is still visible to relays.
- Android restricts background work: the foreground notification must stay; OEM battery savers can still kill it.
- Messages older than 48 h are not forwarded; phones with wrong clocks may drop/reject messages (future-dated > 24 h rejected).
- Peer counters live in memory and reset with the app process; display-name changes need a mesh restart.
- Delivery is at-least-once, best-effort ordering by priority; Nearby does not guarantee payload order.

**Maps** Cached tiles only offline; no bundled region and no bulk downloader (OSM tile policy). Markers always draw.
**Backend** Single-process JSON file storage, no TLS (use a reverse proxy), single shared gateway key and responder token (no user accounts), dashboard map needs internet and Leaflet from a CDN without SRI.
**Not implemented** iOS, LoRa, battery/crowd-aware routing, multilingual UI, Firebase/push, automated UI tests.
