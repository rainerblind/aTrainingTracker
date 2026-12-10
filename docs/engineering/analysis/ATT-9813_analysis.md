# Stage 1 Analysis: ATT-9813 — Radar V2 Bonding Prompt (PO-Rejection Follow-Up RCA)

**Ticket**: [ATT-9813](https://issue-tracker/ATT-9813) | **Parent Epic**: [ATT-1286](https://issue-tracker/ATT-1286) (*Cycling Rearview Radar*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-12-09_03_Nacht` (`524`) | **Branch**: `feature/ATT-9813`  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-10 | **Risk Tier**: `tier-b -> tier-a` Escalation Required (`Rule 8.3`, 2 SP)

---

## 1. Problem Statement & PO Rejection Context
During live Pixel 10 verification (`2026-11-28`, Build `5.0.0-dev-bd4ea5ad`) with the BLE Radar Simulator switched to **RearVue 820 (unbonded, V2-capable)**, `ATT-9813` was rejected (`n.i.O.`):
* **Neither** `RadarV2BondingPromptOverlay` (on Tracking READY / Devices) **nor** `RadarV2BondingHintCard` inside the newly created `"ATT-Rdr v2"` `EditDeviceDialog` appeared.
* Pixel 10 logcat proved `BTLERadarDevice.configureServices()` hit the exact unbonded V2→V1 fallback path and stayed connected with zero GATT disconnect:
  * `19:36:04.931 W BTLERadarDevice: Garmin Varia V2 requires LESC bonding, but device is not bonded (bondState=10). Falling back to V1.`
  * `19:36:04.933 D BluetoothGatt: setCharacteristicNotification() - uuid: 6a4e3203-... enable: true`
  * `19:36:04.935 I RadarLightController: Registered radar device (lightSupported=true, isStvzo=false, hasHardwareBrake=false)`

## 2. Forensic Root Cause Analysis & Independent Verification
Because **both** `RadarV2BondingPromptOverlay` (which reads `_pendingV2BondingPrompt`) **and** `EditDeviceDialog` (`RadarV2BondingHintCard`, which reads `observeV2BondingStatus()` independently of `consumedBondingPromptKey`) remained hidden, `RadarStateRepository._threatState.value.isV2BondingRequired` was cleared back to `false` shortly after `19:36:04.931` despite `"ATT-Rdr v2"` never disconnecting. End-to-end audit from `BTLERadarDevice.java:476` through `RadarStateRepository.kt` to both UI surfaces uncovered **two primary defects** and **one defensive hardening gap**:

1. **Primary Root Cause — Multi-Paired BLE Radar Slot Clobbering (`BTLERadarDevice.java` L245/269/275/329–355/802/809–816 + `RadarStateRepository.kt` L116–148/322–360)**:
   * On Pixel 10, `"ATT-Rdr v2"` (`MAC_2`) was newly created alongside an existing paired offline BLE radar (`MAC_1`, e.g., physical RearVue 820 or prior simulator).
   * When `"ATT-Rdr v2"` connects (`onConnectionStateChange(STATE_CONNECTED)` → `notifyStopSearching(true)`), `DeviceManager.mSearchingStoppedForOneReceiver` immediately polls the next device (`MAC_1`, offline) from `mSearchQueue` and calls `radar1.startSearching()`.
   * `BTLERadarDevice.startSearching()` (L329–338) checks only `currentState.connectionState == DISCONNECTED_ERROR` (not `CONNECTED`) and unconditionally writes `RadarThreatState(CONNECTING, source=BLE)` into the single shared `sourceStates[RadarSource.BLE]` slot. `RadarStateRepository.updateThreatLocked()` (L324–333) treats `CONNECTING` as non-`CONNECTED` BLE and wipes `isV2BondingRequired = false`, `v2BondingDeviceAddress = null`, and `consumedBondingPromptKey = null`.
   * ~150 ms later, `"ATT-Rdr v2"` (`MAC_2`) receives a 7 Hz V1 notification and calls `processTargets()` → `updateThreatState(CONNECTED, isV2BondingRequired=false)`. Because `previousSourceState` was clobbered to `CONNECTING(isV2BondingRequired=false)`, sticky preservation (`RadarStateRepository.kt:334`) evaluates `false` — permanently erasing `isV2BondingRequired` while `"ATT-Rdr v2"` stays connected with zero disconnect!
   * Compounding this: `radar1.notifyStopSearching(false)` (L345–354) unconditionally writes `DISCONNECTED` over `CONNECTED`; `radar1.unregisterSensors()` (L802), `radar1.deactivateBondSession()` (L245), and `radar1.shutDown()` (L823, invoked by `DeviceSearchPeriodicRetryCoordinator` when tries expire at `DeviceManager.java:153`) call `RadarStateRepository.setV2BondingRequired(false, null)` (wildcard clear wiping `MAC_2`); and `radar1.disconnectFromGatt()` (L809–816) unconditionally clears both `sourceStates[BLE]` and `RadarStateRepository.updateLightState(OFF, false)`.
2. **Secondary Root Cause — Transient 3.5 s Watchdog Recovery Without Re-Asserting Bonding (`BTLERadarDevice.java` L175–191, L404, L689–705)**:
   * `configureServices()` arms `mWatchdogRunnable` (`3500 ms`) while Battery read/CCCD + V1 CCCD + Control CCCDs drain serially (`GATT_OP_TIMEOUT_MS = 2500 ms`). If `mWatchdogRunnable` fires once (setting `DISCONNECTED_ERROR` + calling `deactivateBondSession(false)` without disconnecting GATT), subsequent V1 packets in `processTargets()` restore `CONNECTED` with `isV2BondingRequired = false` forever.
3. **Defensive Hardening (`TrackingTabsScreen.kt:1190`)**:
   * `isAllowedToShow = (trackingMode == TrackingMode.READY)` suppresses/consumes the prompt if `trackingMode` transiently observes `TrackingMode.IDLE` during service startup; widening to `trackingMode == TrackingMode.READY || trackingMode == TrackingMode.IDLE` aligns with `ControlTrackingViewModel.kt:315` (`TRACKING`/`PAUSED` remain strictly silent).

## 3. Scope Grounding, Non-Goals & `Rule 8.3` Tier Escalation
* **In-Scope**:
  1. Address-scoped BLE ownership in `RadarStateRepository.kt` (`activeBleOwnerKey`, `updateBleDeviceThreatState(deviceAddress, newState)` guarding `CONNECTED`/`DISCONNECTED_ERROR` against non-owner `BTLERadarDevice` instances, and address-scoped `setV2BondingRequired(false, deviceAddress)` preserving `null` wildcard compatibility).
  2. `BTLERadarDevice.java` (`<= 1,500` LoC, currently `1,497`): route threat/connection updates through `updateBleDeviceThreatState(mAddress, ...)`, pass `mAddress` on all `setV2BondingRequired(false, mAddress)` clears, guard light-state reset in `disconnectFromGatt()` on ownership, and track `mUnbondedV2FallbackActive` + `mWatchdogStarved` so V1 recovery re-asserts bonding iff still unbonded (while keeping normal 4–8 Hz frames zero-resurrection after external `ALREADY_BONDED` clears).
  3. `RadarBluetoothBondingHelper.kt:97`: pass `normalizedMac` to `setV2BondingRequired(false, normalizedMac)`; `TrackingTabsScreen.kt:1190`: allow `READY || IDLE`.
  4. End-to-end regression tests reproducing the exact multi-radar unbonded RearVue 820 V2→V1 flow from `BTLERadarDevice` through `RadarStateRepository` to BOTH `RadarV2BondingPromptOverlay` and `EditDeviceDialog` (`RadarV2BondingHintCard`), plus watchdog recovery & `Rule 8.5` visual verification.
* **Out-of-Scope**: Forcing mid-session GATT reconnect post-bonding; modifying `MyBTLEDevice.java` or `DeviceManager.java`; SQLite schema or string resource changes (`0` new strings).
* **`Rule 8.3` Mandatory Escalation (`tier-b -> tier-a`)**: Because the root-cause fix modifies BLE sensor lifecycle/protocol code in `BTLERadarDevice.java` (`1,497/1,500` LoC) alongside concurrent `RadarStateRepository` ownership arbitration, `Rule 8.3` mandates upward escalation to **`tier-a`** with **Gate 3 (`Rule 4.1`)** before any production code edits.

### Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
* **Original Requirement ID & Target**: `REQ-CON-061` (`.1` SSoT V2 bonding lifecycle, `.3` `EditDeviceDialog` hint & `RadarV2BondingPromptOverlay`) in `docs/requirements/req_tracking_cockpit_part3.md`.
* **Historical Origin & Commit Trace**: Introduced in `ATT-8731` (`54813693`); UI prompt redesigned in `ATT-9813` (`fbd7449c`), rejected on Pixel 10 (`2026-11-28`, `bd4ea5ad`).
* **Root Reason for Existing Formulation**: Keeping `RadarStateRepository` as SSoT prevented 4–8 Hz V1 frames from resurrecting `isV2BondingRequired` after `ALREADY_BONDED` clears, while `startSearching`/`notifyStopSearching` tracked single-radar search status.
* **Preservation of Core Invariants**: Single-radar `CONNECTING`/`DISCONNECTED`/`DISCONNECTED_ERROR` transitions, zero 4–8 Hz resurrection after external `ALREADY_BONDED` clear, `TRACKING`/`PAUSED` silence without burning the latch, `BLE > ANT_PLUS` arbitration (`REQ-CON-041`), and `v2Char == null` / `radar_v1_only_override` silence remain 100% preserved.

## 5. Change-Request Impact Analysis (SUP.10)
* **Affected Requirements**: Refines `REQ-CON-061.1` & `REQ-CON-061.3` (`SYSREQ-TRK-002`); zero `SYS.2`/`SYS.3` changes.
* **Affected Architecture Elements**: `BTLERadarDevice.java` (`1,497 -> ~1,492/1,500` LoC), `RadarStateRepository.kt` (`447 -> ~505/1,500` LoC), `RadarBluetoothBondingHelper.kt` (`158/1,500`), `TrackingTabsScreen.kt` (`1,489/1,500`, `+0` LoC).
* **Verification Impact & Test Surface**: `TST-CON-061.1` & `TST-CON-061.3` across `BTLERadarDeviceTest.kt`, `RadarStateRepositoryTest.kt`, `RadarBluetoothBondingHelperTest.kt`, `EditDeviceDialogRadarBondingTest.kt`, `ArchitectureConformanceContractTest.kt`, `ThemeColorCentralizationAuditTest.kt`, plus live `emulator-5554` verification & `Rule 8.5` PNG inspection.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — BLE sensor multi-instance isolation and lock-safe `RadarStateRepository` ownership arbitration; strictly obeys existing leaf `threatLock` / `mBondReceiverLock` hierarchy (zero nested lock cycles).
