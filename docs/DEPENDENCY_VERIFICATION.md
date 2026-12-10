# Dependency verification (checked 2026-12-07 against official sources)

My build sandbox has no internet, so the existence checks below were done by reading official pages through web search/fetch.
**Nothing here was resolved by Gradle.** To let you confirm all of it in one command, run on any machine with internet:

```
sh tools/verify_dependencies.sh          # HEAD-requests every pinned .pom on Google Maven / Maven Central / Gradle plugin portal
sh tools/verify_dependencies.sh --list   # offline: shows what would be checked
```
`gradle --no-daemon :app:dependencies --configuration debugRuntimeClasspath` is the authoritative check once Gradle can sync.

## The four dependencies you asked about

| Artifact | Pinned | Repository (Gradle block) | Evidence found | Newer, also verified |
|---|---|---|---|---|
| `com.google.android.gms:play-services-nearby` | **19.3.0** (was 19.1.0) | Google Maven: `google()` ; browse https://maven.google.com/web/index.html#com.google.android.gms:play-services-nearby | Listed as the Nearby artifact in Google's official "Set up Google Play services" dependency table (developers.google.com/android/guides/setup). Google's release notes (developers.google.com/android/guides/releases) confirm later releases **19.4.0, 19.5.0 and 19.5.1 (mid/late 2026; exact dates: see that page)** on maven.google.com. 19.1.0 appeared only in an old Nearby *Messages* snippet, so it was replaced by the documented 19.3.0 | 19.5.1 |
| `com.google.android.gms:play-services-location` | **21.3.0** | Google Maven (`google()`) | It is the version used in Google's official setup guide sample (`implementation 'com.google.android.gms:play-services-location:21.3.0'`) and in the dependency table. Release notes confirm **21.4.0 (June 2026)** | 21.4.0 |
| `com.google.crypto.tink:tink-android` | **1.13.0** | Maven Central: `mavenCentral()` | Indirect but consistent: the NuGet binding `Xamarin.Google.Crypto.Tink.Android 1.13.0` was published 2024-04-16 (bindings mirror upstream versions), Ecosyste.ms lists `tink-android` on repo1.maven.org (27 versions). Tink's official docs show **1.20.0** as the current `tink-android` | 1.20.0 |
| `org.osmdroid:osmdroid-android` | **6.1.18** | Maven Central | osmdroid's own README: "Current Release: 6.1.18, Jan 1, 2024" with `mavenCentral()` and `implementation 'org.osmdroid:osmdroid-android:<VERSION>'`. The GitHub releases page also lists a 6.1.19 changelog. **The project was archived on 2024-11-20 and gets no further updates** | 6.1.19 (changelog seen; not confirmed on Central) |

**Repositories:** `settings.gradle.kts` declares `google()` and `mavenCentral()`, which cover all four (Tink and osmdroid come from Central, the two Play services from Google Maven). Nothing else (JitPack, Sonatype snapshots) is needed.

### Compatibility notes (reasoned, not executed)
* **Core-library desugaring:** Google's notes say `play-services-base/basement/tasks 18.7.0` (April 2025) required `isCoreLibraryDesugaringEnabled = true`, removed again in 18.7.1 (July 2025). Nearby 19.5.0 states it no longer requires it. Our pins (nearby 19.3.0, location 21.3.0) predate that window and nothing else in the project requests base 18.7.0, so no desugaring should be needed. **If Gradle ever reports "requires coreLibraryDesugaringEnabled"**, the fix is exactly: add `implementation("com.google.android.gms:play-services-base:<any version >= 18.7.1 listed in the release notes>")` *or* use the newer pair nearby 19.5.1 + location 21.4.0.
* **minSdk:** play-services-base/basement 18.11+/18.12+ raised their minSdk to 24; the project's minSdk is 26, so even the newer pair is fine.
* **Tink API surface used:** `com.google.crypto.tink.subtle.{Ed25519Sign, Ed25519Verify, X25519, Hkdf, ChaCha20Poly1305}`. Confirmed from Tink's source: `ChaCha20Poly1305` returns `nonce || ciphertext || tag` with a random 12-byte nonce (this is the format the Node backend parses); `new Ed25519Sign(privateKey)` takes the 32-byte seed; `Ed25519Sign.KeyPair.newKeyPair()/getPublicKey()/getPrivateKey()` exist (seen in Tink 1.4.0 source). `X25519.generatePrivateKey/publicFromPrivate/computeSharedSecret` and `Hkdf.computeHkdf(macAlgorithm, ikm, salt, info, size)` exist in the Go/C++ counterparts that I could read; the **Java** signatures were written from memory and were *not* independently re-read, so the CI compile is the real proof. `Ed25519Sign.KeyPair.newKeyPairFromSeed` could not be confirmed, so the project no longer uses it anywhere.
* **osmdroid** is unmaintained; it still works on current Android but will not get fixes. A drop-in alternative later is MapLibre (different API, not done here).
* **Test-only:** `org.json:json:20240303` verified on Maven Central (central.sonatype.com page for that exact version); `junit:junit:4.13.2`, `androidx.test.ext:junit:1.1.5`, `androidx.test:runner:1.5.2` are long-standing releases that I did **not** re-check in this session.

## Not re-verified in this pass (kept from the first delivery)
AGP 8.5.2, Gradle 8.7 (distribution checksum *is* verified, see below), Kotlin 1.9.24, KSP 1.9.24-1.0.20, Compose compiler 1.5.14, Compose BOM 2024.06.00, Room 2.6.1, Navigation 2.7.7, Lifecycle 2.8.3, Activity 1.9.0, core-ktx 1.13.1, WorkManager 2.9.0, coroutines 1.8.1. These are a coherent set that existed in mid-2024 and are what `tools/verify_dependencies.sh` will confirm for you. If you prefer fewer unknowns, use Android Studio's own "Update Gradle/AGP" assistant instead of editing versions by hand.

## Gradle wrapper facts
* `distributionSha256Sum=544c35d6bd849ae8a5ed0bcea39ba677dc40f49df7d1835561582da2009b961d` for `gradle-8.7-bin.zip` was found in two independent public repositories' wrapper files/PR checks that quote Gradle's published value. The wrapper itself enforces it when it downloads Gradle.
* Wrapper **JAR** SHA-256 `cb0da6751c2b753a16ac168bb354870ebb1e162e9083f116729cec9c781156b8` was quoted in a "Update Gradle Wrapper to 8.7" bot PR (dated the day after the 8.7 release). I could not open gradle.org/release-checksums, so please compare once at https://gradle.org/release-checksums/ . `gradlew` refuses a downloaded jar that does not match (override: `LIFELINE_SKIP_WRAPPER_CHECKSUM=1`).
