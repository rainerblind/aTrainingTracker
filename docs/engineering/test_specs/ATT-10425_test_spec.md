# Stage 2: Requirement & Test Specification — ATT-10425

**Ticket**: `ATT-10425` (`2 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-10_03_Nacht` | **Branch**: `feature/ATT-10425`  
**Requirement Mapping**: `REQ-CON-071` (`REQ-CON-071.1`–`.4`) | **Test Spec ID**: `TST-CON-072` (`TST-CON-072.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11

---

## 1. Requirement Specification (`REQ-CON-071`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit
* **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-002`
* **Implementation**: `MyBTLEDevice.java`, `BTLERadarDevice.java`, `DeviceManager.java`
* **Localization Parity**: `N/A - 0 string changes (non-UI BLE GATT reconnect configuration fix)`

### 1.2 Normative Clauses (`ATT-9522` §5.14 `Q1`–`Q4` Compliant)
1. **Per-Connection Service Configuration & Reconnect Idempotency (`REQ-CON-071.1`)**:
   * Whenever a BLE peripheral completes GATT service discovery on a new or newly reconnected GATT session, the BLE device driver SHALL transition to the service-connected state, refresh the persisted device last-active timestamp, register any unregistered sensors without duplicating already-registered sensors, and configure device services plus reconnect Device Information backfill exactly once for that active GATT session, suppressing duplicate configuration calls for repeated service-discovery callbacks on the same already-configured GATT session.
2. **Clean GATT, Queue & Sensor Teardown on Scan-Assist Replacement and Stale Re-Search (`REQ-CON-071.2`)**:
   * Whenever scan-assisted discovery replaces an existing BLE GATT handle or a paired-device search begins on a BLE device still holding a stale connected GATT handle, the BLE device driver SHALL clear pending GATT queues and cached battery characteristic references, unregister previously registered sensors, and close the superseded GATT handle before initiating the replacement connection so stale operations and stale subclass state cannot block or corrupt the replacement session.
3. **Bluetooth Adapter Power-Cycle Teardown Across Active BLE Peripherals (`REQ-CON-071.3`)**:
   * Upon Bluetooth adapter power-off, the sensor management subsystem SHALL tear down active or connected BLE devices (and clear any stale pre-toggle GATT handles or lingering sensor registrations upon Bluetooth power-on) by closing dead GATT handles, clearing queued GATT operations, unregistering active sensors, and resetting radar connection and tail-light state without interrupting active ANT+ searches or idle BLE devices.
4. **Radar Re-Subscription & Cross-Subclass Reconnect Parity (`REQ-CON-071.4`)**:
   * Upon service configuration on a replacement BLE GATT session, cycling radar devices and all other BLE sensor profiles (heart rate, cycling speed/cadence, cycling power, and running speed) SHALL re-establish their active telemetry and control subscriptions with cleared stale radar track history, cancelled stale V2 silence timers, and reset sensor-health or revolution-tracker state while preserving pause/resume and passive workout reconnect behavior.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: New `REQ-CON-071`, refining `REQ-CON-012`, `REQ-CON-070.3`, and `REQ-TRK-093.4` (`MyBTLEDevice.java`, `BTLERadarDevice.java`, `DeviceManager.java`).
2. **Historical Origin & Commit Trace**: `0bc45492` (`ATT-8124`, `pauseGattOperations` sensor unregistration), `43e541e0` (`ATT-8723`, DIS reconnect backfill), `2f53441f` (`ATT-10111`, API 26–30 permission gate), `470b5360` (`ATT-10433`, `REQ-CON-070.3` BT toggle recovery).
3. **Root Reason for Existing Formulation**: Legacy `if (!sensorsRegistered())` prevented duplicate `registerSensors()` and `configureServices()` calls assuming `STATE_DISCONNECTED` always preceded reconnect.
4. **Preservation of Core Invariants**: Preserves single `configureServices(gatt)` per active GATT, zero duplicate `registerSensors()`, null-GATT safety (`MyBTLEDeviceLifecycleTest` TC-2), `REQ-TRK-093.4` pause/resume, `REQ-CON-070.3` ANT+ isolation, `REQ-SET-123` passive workout reconnect, and `REQ-SEN-042` CSC reset.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC1 (Replacement GATT & Same-Handle `autoConnect` Reconnect While `sensorsRegistered() == true`)**: *Given* a `MyBTLEDevice` whose `gatt1` completed `onServicesDiscovered()` (`sensorsRegistered() == true`), *When* `gatt2` completes `onServicesDiscovered()` (or `gatt1` delivers a fresh `STATE_CONNECTED` -> `onServicesDiscovered()` without `STATE_DISCONNECTED`), *Then* `mState == CONNECTED_WITH_SERVICE`, `setLastActive()` runs, `registerSensors()` is NOT duplicated if already registered, and `configureServices(gatt)` + DIS backfill run once; *When* `onServicesDiscovered()` repeats on the same already-configured `BluetoothGatt`, *Then* `configureServices(gatt)` is NOT invoked a second time.
* **AC2 (Scan-Assist Replacement & Stale Connected Re-Search)**: *Given* a `MyBTLEDevice` holding a prior connected `gatt1` with queued/pending GATT ops and registered sensors, *When* scan-assist matches or `startSearching()` runs on the stale connected handle, *Then* queues/battery refs clear, `unregisterSensors()` runs, `gatt1` disconnects/closes outside lock, and `gatt2` configures cleanly without queue deadlock.
* **AC3 (Bluetooth OFF/ON Without `STATE_DISCONNECTED`)**: *Given* connected `MyBTLEDevice` / `BTLERadarDevice` and an active `MyANTDevice`, *When* `DeviceManager.onBluetoothAdapterTurnedOff()` -> `onBluetoothAdapterTurnedOn()` runs with zero `STATE_DISCONNECTED` callbacks, *Then* `MyANTDevice` is untouched, active BLE devices close stale GATT handles, clear queues/radar light state, and unregister sensors, and subsequent reconnect configures services on the new GATT.
* **AC4 (Radar V1/V2/Light Re-Subscription & Subclass Parity)**: *Given* `BTLERadarDevice` reconnecting on `gatt2` while `sensorsRegistered() == true`, *When* `onServicesDiscovered(gatt2)` completes, *Then* stale `mTrackHistory` and `mV2SilenceRunnable` clear and V1 (`6a4e3203`), bonded V2 (`6a4e3204`), and light control (`6a4e3202` / `6a4e2f11`+`6a4e2f14`) re-subscribe cleanly alongside all HR/Bike/Power/RunSpeed regression suites.

---

## 4. Test Specification & Traceability Matrix (`TST-CON-072`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-CON-072.1` | Replacement `gatt2` & same-handle `STATE_CONNECTED` reconnect (clearing stale queue/pending/battery ref) while `sensorsRegistered() == true` execute `configureServices(gatt)`, `setLastActive()`, DIS backfill, and `CONNECTED_WITH_SERVICE` without duplicating `registerSensors()`; duplicate `onServicesDiscovered(sameGatt)` is idempotent (`1` call); stale posted `R1` after concurrent `STATE_CONNECTED` aborts; failed-post & permission-denied rollback + 0-arg TC-2 guard | `MyBTLEDeviceLifecycleTest` | `REQ-CON-071.1` | Planned |
| `TST-CON-072.2` | Scan-assist `onScanResult` replacement and stale connected `startSearching()` (`closeSync = false` FIFO ahead of connect) clear `mGattQueue`/`mGattOperationPending`/`mBatteryCharacteristic`, call `unregisterSensors()` + `onGattTeardownCleanup()`, close `gatt1`, and configure `gatt2` cleanly without stalling CCCDs | `MyBTLEDeviceAddressAndSearchTest`, `MyBTLEDeviceLifecycleTest` | `REQ-CON-071.2` | Planned |
| `TST-CON-072.3` | `DeviceManager.onBluetoothAdapterTurnedOff()`/`On()` without `STATE_DISCONNECTED` tears down active connected & background-reconnecting (`mIsBackgroundReconnecting`) `MyBTLEDevice` / `BTLERadarDevice` (closing GATT, cancelling timers, unregistering sensors, clearing radar state post-`super`) while preserving `MyANTDevice`, idle mocks, & duplicate-`STATE_ON` safety, then re-subscribes cleanly on reconnect | `BluetoothAdapterStateMonitorTest`, `MyBTLEDeviceLifecycleTest` | `REQ-CON-071.3` | Planned |
| `TST-CON-072.4` | `BTLERadarDevice` replacement `gatt2` re-subscribes V1 (`6a4e3203`), bonded V2 (`6a4e3204`), and light control (`6a4e3202` / `6a4e2f11`+`6a4e2f14`) while clearing stale `mTrackHistory` & `mV2SilenceRunnable`, and stale-`startSearching` / post-`super` `STATE_OFF` cleans up `RadarLightController`; full regression across HR/Bike/Power/RunSpeed/Reconnect/Pause/Contract suites | `BTLERadarDeviceTest`, Regression & Governance Contract Suites | `REQ-CON-071.4` | Planned |
