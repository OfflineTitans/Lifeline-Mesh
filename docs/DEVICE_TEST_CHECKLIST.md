# Android physical-device test checklist

Fill the **Result** column yourself. Nothing here has been executed by the authors. Devices: 3 phones, Android 8+ (API 26+),
Google Play Services, same APK. Note model + Android version for each.

| Phone | Model | Android | Name set in app | Node ID (Settings) |
|---|---|---|---|---|
| A | | | Phone-A | |
| B | | | Phone-B | |
| C | | | Phone-C | |

## 0. Preparation
- [ ] Install the debug APK on all phones; accept Nearby devices, Location, Notifications permissions.
- [ ] Bluetooth ON, Location ON, battery optimisation disabled for the app.
- [ ] Set display names, note each Node ID. Mobile data off / airplane mode + Bluetooth + Wi-Fi back on (proves "offline").

## 1. Single phone
| # | Test | Expected | Result | Notes |
|---|---|---|---|---|
| 1.1 | Launch | Home shows MESH ON, OFFLINE chip, no crash | | |
| 1.2 | Deny location, tap SOS | Message created, Pending, no GPS shown | | |
| 1.3 | Allow location, tap SOS | Message shows 📍, coordinates in detail | | |
| 1.4 | Turn Bluetooth off | Home shows Bluetooth warning within ~3 s | | |
| 1.5 | Kill app from recents with mesh ON | Notification stays, mesh keeps running | | |
| 1.6 | Switch mesh OFF, swipe app away | Service stops, no notification | | |

## 2. Two phones (A-B)
| # | Test | Expected | Result | Notes |
|---|---|---|---|---|
| 2.1 | Both mesh ON, within 2 m | Nearby lists the other as Connected within ~30 s | | time taken: |
| 2.2 | A sends SOS | B shows it under Received; A status becomes "Relayed x1" | | |
| 2.3 | B sends "Safe" | A receives it | | |
| 2.4 | Toggle mesh off/on on B | reconnects, no duplicate cards, "Duplicates dropped" may rise | | |
| 2.5 | Walk apart until disconnected, send SOS on A, return | Pending then delivered after reconnect | | |

## 3. Three-phone relay (the PS03 demo)
Force the chain with the exact procedure in docs/THREE_PHONE_TOPOLOGY.md (A allows only B; B allows A and C; C allows only B). Home shows the orange TEST FILTER ACTIVE chip.
| # | Test | Expected | Result | Notes |
|---|---|---|---|---|
| 3.1 | Nearby on A | lists B only, never C | | |
| 3.2 | Nearby on B | lists A and C Connected | | |
| 3.3 | A sends SOS "relay test" | C receives it; detail on C: journey Phone-A -> Phone-B -> this device, hop 2, TTL = default-2 | | latency: |
| 3.4 | Relay log on B | received from A, sent to C, confirmed by C | | |
| 3.5 | A status | "Relayed x1" | | |
| 3.6 | Set TTL=1 on A, send | B receives (ttl 0), C does NOT | | |
| 3.7 | Switch B off, A sends, switch B on | message reaches C after B returns | | |
| 3.8 | Send 5 messages of different types quickly from A | C shows all 5, SOS/Medical first in arrival order | | |
| 3.9 | Remove the filter on all, put all three in one room | no duplicates in history | | |

## 4. Security
| # | Test | Expected | Result |
|---|---|---|---|
| 4.1 | Paste the backend responder key on A, B, C; A sends SOS | B and C show "Encrypted for responders"; detail says sealed | |
| 4.2 | Same message on dashboard | text + position visible | |
| 4.3 | Detail screen | Signature valid (Ed25519) | |
| 4.4 | Paste a wrong key on C only | C rejects responder acks (Rejected counter rises), still relays messages | |

## 5. Gateway and dashboard
Backend: `cd backend && GATEWAY_KEY=... RESPONDER_TOKEN=... node server.js`; laptop and gateway phone on the same Wi-Fi/hotspot; Settings > Backend URL `http://<laptop-ip>:8080` + gateway key.
| # | Test | Expected | Result |
|---|---|---|---|
| 5.1 | Press "Sync now" on B | status line says uploaded N message(s); dashboard lists them with path | |
| 5.2 | Press "Sync now" again | "Nothing to sync"/no duplicates on dashboard | |
| 5.3 | Dashboard: set DISPATCHED, Sync on B | A and C detail show DISPATCHED within seconds (if still in range) | |
| 5.4 | Wrong gateway key | status "HTTP 401", nothing uploaded | |
| 5.5 | Wi-Fi without internet but with laptop reachable | upload works (LAN) | |

## 6. Robustness
- [ ] Android 11/12 phone with Location OFF: confirm discovery fails and the Home warning explains why.
- [ ] Android 13/14 phone: foreground notification appears; no crash on start.
- [ ] Battery: note % per hour with mesh ON, screen off.
- [ ] 4+ phones: does the chain still converge? Record the largest working group.

Attach `adb logcat -s MeshEngine NearbyTransport` output for any failure.
