# Stage 2: Requirement & Test Specification — ATT-10422

**Ticket**: `ATT-10422` (`2 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_01_Früh` | **Branch**: `feature/ATT-10422`  
**Requirement Mapping**: `REQ-CON-074` (`REQ-CON-074.1`–`.4`) | **Test Spec ID**: `TST-CON-075` (`TST-CON-075.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11

---

## 1. Requirement Specification (`REQ-CON-074`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit
* **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
* **Implementation**: `BleGattServiceValidator.kt`, `MyBTLEDevice.java`
* **Localization Parity**: `N/A - 0 string changes (non-UI BLE GATT target-service validation fix)`

### 1.2 Normative Clauses (`ATT-9522` §5.14 `Q1`–`Q4` Compliant)
1. **Target GATT Service & Measurement Characteristic Validation Prior to Activation (`REQ-CON-074.1`)**:
   * Upon GATT service discovery completion for a paired BLE device, the BLE device driver SHALL verify that service discovery succeeded (`GATT_SUCCESS`) and that the discovered GATT table exposes the device profile's required target GATT service UUID and at least one primary measurement characteristic for that profile (including either V1 or V2 measurement characteristics for cycling radar profiles) before reading or subscribing to optional services (Battery Service, Device Information Service), transitioning to `CONNECTED_WITH_SERVICE`, updating the persisted last-active timestamp, registering sensors, or invoking subclass service configuration.
2. **Clean Mismatched-GATT Teardown & Late-Disconnect Suppression (`REQ-CON-074.2`)**:
   * Whenever service discovery fails (`status != GATT_SUCCESS`), fails to initiate (`discoverServices()` returns `false`), times out before completion, or discovers a GATT table lacking the device's required target service or measurement characteristic, the BLE device driver SHALL synchronously disconnect and close the mismatched GATT handle outside locks, clear queued GATT operations and cached battery references, unregister any registered sensors, invoke subclass teardown cleanup, return to `DISCONNECTED` without holding the ACL link open, and suppress late disconnect callbacks emitted for that rejected GATT handle from triggering spurious reconnect scheduling.
3. **Deferred Search-Match Notification & Non-Poisoning Session Reconnect Behavior (`REQ-CON-074.3`)**:
   * The BLE device driver SHALL defer marking a paired BLE device as session-connected, resetting its reconnect backoff delay, and emitting a positive search-completion notification until target GATT service validation succeeds, emitting a negative search-completion notification (`success = false`) when an active search encounters a missing or failed target service so device search management advances or terminates cleanly, and ensuring a never-matched mismatched peripheral neither schedules background reconnect loops nor re-opens passive `autoConnect` handles while a previously session-matched peripheral backs off exponentially without holding the mismatched ACL link open.
4. **Multi-Service, Legacy & Subclass Compatibility Preservation (`REQ-CON-074.4`)**:
   * Target GATT service validation SHALL support all paired BLE sensor profiles (heart rate, cycling power, cycling speed, cycling cadence, cycling speed-and-cadence, running speed/footpod, and V1/V2 cycling radar) without requiring optional services (Battery, Device Information, rear light control, or vendor streaming services), permit co-hosted multi-service peripherals exposing multiple BLE profiles on a single MAC address, and preserve per-GATT reconnect configuration (`REQ-CON-071`), null-GATT safety, pause/resume coordination (`REQ-TRK-093.4`), and passive workout convergence (`REQ-SET-123`).

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: New `REQ-CON-074`, refining `REQ-CON-012` (`MyBTLEDevice.java`), `REQ-CON-051`, `REQ-CON-071` (`ATT-10425`), and `REQ-SET-123`.
2. **Historical Origin & Commit Trace**: `216a71e6` (`ATT-10425`), `7bf3e686` (`ATT-8998`), `43e541e0` (`ATT-8723`), `2f53441f` (`ATT-10111`).
3. **Root Reason for Existing Formulation**: Legacy BLE logic assumed each paired MAC served one static profile, so `STATE_CONNECTED` emitted `notifyStopSearching(true)` early and `onServicesDiscovered()` unconditionally subscribed to Battery and registered sensors.
4. **Preservation of Core Invariants**: Preserves `ATT-10425` per-GATT `configureServices()` & idempotency, TC-2 null-GATT safety, `REQ-TRK-093.4` sync pause/resume, `REQ-CON-051` `CONNECTED_TO_GATT` timeout abort, `REQ-CON-062` DIS backfill, `REQ-SET-123` passive workout upgrade post-service-match, `REQ-CON-070` ANT+ isolation, and ABI stability.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC1 (Missing Target Service / Failed Discovery)**: *Given* a paired `MyBTLEDevice` connecting to a peripheral exposing only Battery (`0x180F`) and/or another profile's GATT service (or `status != GATT_SUCCESS`, `discoverServices() == false`, or discovery timeout), *When* discovery finishes or fails, *Then* `0` Battery reads/notifications, `0` `setLastActive()`, `0` `registerSensors()`, `0` `configureServices()` execute; `mState == DISCONNECTED`; `gatt.disconnect()` + `gatt.close()` run synchronously; and a late `STATE_DISCONNECTED` for that rejected GATT schedules `0` reconnects.
* **AC2 (Deferred Search Match & Reconnect Policy)**: *Given* an active search (`isSearching() == true`) on a never-matched device hitting a missing target service, *When* `STATE_CONNECTED` -> `onServicesDiscovered()` runs, *Then* `notifyStopSearching(true)` is NOT emitted on `STATE_CONNECTED`, `notifyStopSearching(false)` fires on mismatch, `mHasConnectedInSession` remains `false`, and `0` `mReconnectRunnable` or `autoConnect` handles are armed; for a previously matched device (`mHasConnectedInSession == true`), BOTH during active re-search (`hadConnectedPreviously && wasSearching`) AND background reconnect, GATT closes immediately, `notifyStopSearching(false)` fires if searching, and backed-off `mReconnectRunnable` (`1s -> 2s -> 4s`, no `autoConnect = true`) schedules independently without stranding or holding the ACL link open.
* **AC3 (All 7 Profiles, Legacy & Multi-Service Parity)**: *Given* legacy single-service sensors (no Battery/DIS), V1-only/V2-only/V1+V2 radars, or co-hosted multi-service peripherals (e.g. CPS+CSC on one MAC), *When* `onServicesDiscovered(GATT_SUCCESS)` runs, *Then* matching devices transition to `CONNECTED_WITH_SERVICE`, mark `mHasConnectedInSession = true`, update `lastActive`, register sensors, emit `notifyStopSearching(true)`, and configure services once per GATT handle.

---

## 4. Test Specification & Traceability Matrix (`TST-CON-075`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-CON-075.1` | `BleGattServiceValidator` validates all 7 BLE `DeviceType`s (incl. Radar V1-only/V2-only/V1+V2), allows legacy sensors without Battery/DIS and co-hosted multi-service peripherals, and rejects absent service, absent measurement char, or null inputs | `BleGattServiceValidatorTest` | `REQ-CON-074.1`, `REQ-CON-074.4` | Planned |
| `TST-CON-075.2` | Missing target service (Battery+Radar on HRM/Power), `status != GATT_SUCCESS`, `discoverServices() == false`, discovery timeout, and direct `readNextCharacteristic(gatt)` reject without Battery/sensors/`lastActive`/`configureServices`, synchronously close GATT, invoke `onGattTeardownCleanup()`, and ignore late `STATE_DISCONNECTED` for `mRejectedMismatchGatt` | `MyBTLEDeviceLifecycleTest` | `REQ-CON-074.1`, `REQ-CON-074.2` | Planned |
| `TST-CON-075.3` | `STATE_CONNECTED` defers `mHasConnectedInSession`, backoff reset, and `notifyStopSearching(true)` until validated; never-matched mismatch emits `notifyStopSearching(false)` with `0` reconnect/`autoConnect`; previously-matched mismatch (both `hadConnectedPreviously && wasSearching` and `!wasSearching`) closes GATT, fires `notifyStopSearching(false)` if searching, AND independently schedules backed-off `mReconnectRunnable` (`1s -> 2s -> 4s`, no `autoConnect`) without resetting backoff on `STATE_CONNECTED` | `BLEReconnectRobustnessTest` | `REQ-CON-074.3` | Planned |
| `TST-CON-075.4` | Valid legacy & multi-service peripherals complete search-match (`CONNECTED_WITH_SERVICE`, `notifyStopSearching(true)`, `configureServices()` + DIS backfill once per GATT); full regression across BLE/Radar/HR/Reconnect/DeviceManager/Contract suites | `MyBTLEDeviceLifecycleTest`, Regression & Governance Contract Suites | `REQ-CON-074.4` | Planned |
