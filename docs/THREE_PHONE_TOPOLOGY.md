# Forcing a real A -> B -> C relay (A and C can never connect)

All three phones can be on the same desk. The app has a **test-topology filter** (Settings > "Only connect to these node IDs").
It is real radio traffic, only the choice of *who may connect* is restricted in the app: the phone ignores other phones during discovery,
refuses their connection requests (`rejectConnection`), and drops existing links that are no longer allowed.

## Step by step
1. Install the same debug APK on phones A, B, C. Open the app, grant the permissions, keep Bluetooth + Location ON.
2. On each phone open **Settings** and write down the **Node ID** (16 hex characters, e.g. `3fa9c2d41b07e855`). Call them `idA`, `idB`, `idC`. Also set names `Phone-A/B/C`. *Save*.
3. Enter the filter exactly like this, then press **Save settings** on each phone:

| Phone | "Only connect to these node IDs" |
|---|---|
| **A** | `idB` |
| **B** | `idA,idC` |
| **C** | `idB` |

   (commas or spaces both work; case does not matter; no `0x`; node IDs are shown in Settings of the same phone.)
4. On every phone the Home screen now shows the orange chip **TEST FILTER ACTIVE**. Saving also drops connections that are no longer allowed.
   To be safe switch the mesh **OFF and ON** once on each phone (Home screen switch).
5. Wait 10-30 s. Check **Nearby**:
   * A lists only Phone-B; C lists only Phone-B; B lists Phone-A and Phone-C (both *Connected*).
   * If A ever lists Phone-C, the filter is wrong (typo in an ID) or not saved.
6. Send an SOS on A. Expected on C: the message arrives with hop count 2, journey `Phone-A -> Phone-B -> this device`.
   B's relay log shows `received from Phone-A`, `sent to Phone-C`, `confirmed by Phone-C`.

## How you can prove A and C never talked
* A's **Nearby** screen never contains Phone-C, and vice versa.
* C's message **path** is exactly `[A, B]` and its hop count is 2 (a direct delivery would be hop 1 with path `[A]`).
* `adb logcat -s NearbyTransport MeshEngine` on A shows no `connect`/`HELLO` involving C's node ID.
* Optional extra proof: turn B off. A's SOS must NOT reach C. Turn B on again; it arrives (store-carry-forward).

## Honest limits of this method
* The filter checks the node ID that a phone *claims* in its advertised name. It is a **test tool**, not a security feature (anyone could claim any ID). The messages themselves stay signed.
* The radios of A and C can still *hear* each other's advertisements; the app just does not act on them. If you need physical isolation as well, put A and C in different rooms/floors or shield one phone; the filter is the easy default.
* Changing the filter takes effect for new connections immediately and drops disallowed existing links via `enforceFilter()`. This runtime path is written but untested; the "mesh OFF/ON" step above is the fallback.
* Clearing app data creates a new identity (new Node ID): re-enter the filters.
* Remove the filter (empty field, Save) to return to normal open-mesh behaviour.
