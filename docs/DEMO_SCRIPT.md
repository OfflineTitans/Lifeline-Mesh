# Hackathon demo script (≈5 minutes)

**Setup (before judges arrive):** rehearse first; nothing here has been run on phones by the authors. To guarantee A and C never talk directly use Settings > "Only connect to these node IDs" (see README section 4). 3 phones with the app, names Phone-A/B/C, mesh ON, airplane mode + Bluetooth/Location ON.
Laptop runs `node server.js` + dashboard open on the projector (fullscreen). Phone B has the backend URL/key set but is not on Wi-Fi yet.
Paste the responder key on all phones if you want to show encryption (optional; skip for the simplest story).

1. **Problem (30 s).** "Tower down, no internet. Show the phones: OFFLINE chip on every screen."
2. **Mesh forms (45 s).** Show Nearby on Phone B: Phone-A and Phone-C *Connected*. Stress: A and C are in different spots and are NOT connected (show Nearby on A: only B).
3. **SOS (30 s).** On Phone A tap *Medical*/*SOS* with description "Two people trapped, ground floor". Status chip: Pending → *Relayed ×1*.
4. **Relay (60 s).** Phone C receives the alert (History → Received). Open it → **Message journey**: Origin Phone-A → Relayed by Phone-B → this device. Open Phone B → Relay log shows receive/send/confirm.
5. **Resilience (45 s).** Send a second SOS while B's Bluetooth is off (stays Pending), switch B back on: delivery resumes. Mention TTL/dedup counters on the Nearby screen.
6. **Security (30 s).** Point out signature = valid, and "Rejected (invalid)" counter. (With the responder key: C shows 🔒; the dashboard shows the text.)
7. **Gateway (60 s).** Connect Phone B to the laptop's Wi-Fi hotspot, tap *Sync*. Dashboard shows the message with its path; set status DISPATCHED; Sync again; Phone A's detail shows *Delivered · DISPATCHED*.
8. **Close (15 s).** Roadmap: BLE-only low-power mode, LoRa relays, regional languages, pilots.

**Rehearse once** with the exact phones; Nearby discovery usually needs 10–30 s after launch. Never claim more than the FEATURES list says.
