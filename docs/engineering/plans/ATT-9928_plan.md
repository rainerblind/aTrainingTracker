# Stage 3: Implementation Plan — ATT-9928 (Rev 1 — Gate 3 `ATT-10027` Hardening)

**Ticket**: `ATT-9928` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-5908` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-03_02_Spät` (Sprint 505) | **Branch**: `feature/ATT-9928` (base `4a921e35`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-03  
**Traceability**: `REQ-CON-068` (`.1`–`.4`) <-> `TST-CON-068` (`.1`–`.4`) | **SWE.3 Anchor (`REQ-PRO-114`)**: `docs/architecture/detailed_design/banal_service.md`

---

## 1. Architecture Decomposition, Thread Safety & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **GATT Teardown, Session Generation & `HashMap` Synchronization (`BTSearchForNewDevicesEngine.java`)**:
  * **Leaf Lock (`synchronized (this)`)**: Guard ALL reads/writes of `mSessionGeneration`, `mHandledAddresses`, `mBTGatts`, `mReadCharacteristicQueue`, `mConnectedGattProbes`, `mMatchedCscDevices`, `mBikePowerFeatureMap`, `mNameMap`, `mManufacturerMap`, `mBatteryPercentage`, and `mInformedDevices` under `synchronized (this)`. Never hold `synchronized (this)` across `BluetoothGatt` Binder IPC (`connectGatt`/`discoverServices`/`readCharacteristic`/`disconnect`/`close`) or `mCallbackInterface.onNewDeviceFound()` (snapshot `(name, manufacturer, battery)` inside `synchronized (this)` in `newDeviceFound(address)` and invoke callback strictly outside the lock).
  * **Monotonic `mSessionGeneration` Stale-Runnable Guard**: Increment `mSessionGeneration++` in `resetTrackingState()`. In `onScanResult()` and `probeAlreadyConnectedGattDevices()`, capture `final long sessionGen` while claiming `address` in `mHandledAddresses`; inside posted `mHandler` runnables, re-check `sessionGen == mSessionGeneration && mHandledAddresses.contains(address) && !mBTGatts.containsKey(address)` before `connectGatt(...)`, and re-check `sessionGen == mSessionGeneration && mHandledAddresses.contains(address)` after `connectGatt(...)`—immediately calling `closeGattSafely(gatt, address)` outside lock if stale (prevents post-`stopAsyncSearch()` zombie GATTs while preserving `testScanResult_onApi23Plus_connectsGattWithTransportLe` at `sessionGen == 0L`).
  * **Identity Guards & Probe-Error Recovery**: Check `mBTGatts.get(address) == gatt` under `synchronized (this)` inside `onConnectionStateChange(STATE_CONNECTED)` (routing `status != GATT_SUCCESS` to failed-probe cleanup; catching `RuntimeException` on `discoverServices()` without tearing down on `false` return to preserve relaxed-mock `testOnCharacteristicReadAndDeviceName_stripsNulBytesFromDisAndGap_TST_CON_060_1`), `onServicesDiscovered()` (routing `status != GATT_SUCCESS` to failed-probe cleanup), and `readNextCharacteristic()`'s posted `readCharacteristic()` runnable (`try/catch (RuntimeException)` -> advance queue). On failed probe while `mBTGatts.get(address) == gatt`, remove/close dead handle and remove `address` from `mHandledAddresses` strictly if `!mInformedDevices.containsKey(address)`.
  * **Deferred Queue-Drain Release & Leak-Free `closeGattSafely()`**: Defer CSC (`mMatchedCscDevices`) and Power (`mBikePowerFeatureMap`) handoff from `onCharacteristicRead()` to empty-queue drain in `readNextCharacteristic(address)`: evaluate all `gatt.getService(...)` checks BEFORE closing `gatt`, call `releaseDiscoveryGatt(address)` unconditionally (`try { gatt.disconnect(); } catch (RuntimeException) {} finally { try { gatt.close(); } catch (RuntimeException) {} }`), then invoke `newDeviceFound(address)` (and `putBikePowerSensorFlags` for `BIKE_POWER`).
* **Queue-Safe Auto-Pair Recovery & Service Shutdown Ordering (`DeviceManager.java`, `BANALService.java`)**:
  * In `DeviceManager.pairingChanged(deviceId, true)`, replace `1` with `Math.max(1, TrainingApplication.getNumberOfSearchTries())` and wrap `!isSearchingForARemoteDevice() -> searchForNextRemoteDevice()` in `synchronized (mSearchQueue)`.
  * In `DeviceManager.stopSearchForNewRemoteDevices()`, deduplicate & snapshot `new LinkedHashSet<>(mNewlyFoundDevices)`, clear `mNewlyFoundDevices`, stop `antEngine` & `btEngine`, then invoke `requeueStrandedNewlyFoundDevices(newlyFoundSnapshot)` strictly when `!mIsShutDown && !newlyFoundSnapshot.isEmpty() && TrainingApplication.getTrackingMode() != TrackingMode.TRACKING`:
    - Skip any `deviceId` where `!mDeviceDataRepository.isPaired(deviceId)` or `existing != null && existing.isReceivingData()`.
    - Under `synchronized (mSearchQueue)`, exclude `existing != null && (existing == cMyRemoteDeviceCurrentlySearchingFor || mSearchQueue.contains(existing))` from "stranded" (preventing duplicate enqueue stalling `searchForNextRemoteDevice():900-903`).
    - If idle (`!isSearchingForARemoteDevice()`), call `startSearchForPairedDevices()` and return.
    - If mid-search: for `existing == null`, enforce Free-tier `MAX_FREE_EXTERNAL_PAIRED_DEVICES`, call `createRemoteDevice(deviceId)` strictly **outside** `synchronized (mSearchQueue)` (do NOT call `mSearchQueue.addLast()`—`createNewANTDevice:1375`/`createNewBluetoothLEDevice:1446` already call `mSearchQueue.addFirst()`), and seed `mMyRemoteDeviceTries.put(recreated, tries)`; for existing idle disconnected device, under `synchronized (mSearchQueue)` re-check `!existing.isReceivingData() && existing != cMyRemoteDeviceCurrentlySearchingFor && !mSearchQueue.contains(existing)`, seed `mMyRemoteDeviceTries.put(existing, tries)`, and call `mSearchQueue.addLast(existing)`.
    - Always finish with `synchronized (mSearchQueue) { if (!isSearchingForARemoteDevice() && !mSearchQueue.isEmpty()) searchForNextRemoteDevice(); }` to close the mid-search -> idle TOCTOU window.
  * In `BANALService.onDestroy():916`, remove the redundant `deviceManager.stopSearchForNewRemoteDevices()` line right before `deviceManager.shutDown()` (which sets `mIsShutDown = true` at `:750` before calling `stopSearchForNewRemoteDevices()` at `:755`), preventing `onDestroy()` from triggering `startSearchForPairedDevices()`.

| Target Production File (`app/src/main/java/...`) | Action | Current LoC | Max LoC Cap | Change Summary |
| :--- | :---: | :---: | :---: | :--- |
| `banalservice/devices/bluetooth_le/search_new/BTSearchForNewDevicesEngine.java` | Edit | 706 | `<= 840` | Add `mSessionGeneration`, `mHandledAddresses`/`mMatchedCscDevices`/`mBikePowerFeatureMap`, leaf `synchronized (this)` map guards, `releaseDiscoveryGatt()`/`closeGattSafely()`, deferred CSC/Power handoff, identity & probe-error guards (cap `1,500`) |
| `banalservice/devices/DeviceManager.java` | Edit | 1,605 | `<= 1,665` | Use `Math.max(1, getNumberOfSearchTries())` + `synchronized (mSearchQueue)` in `pairingChanged()`; add queue-safe `requeueStrandedNewlyFoundDevices()` (`LinkedHashSet`, outside-lock `createRemoteDevice`, TOCTOU re-check) in `stopSearchForNewRemoteDevices()` (cap `1,708`) |
| `banalservice/BANALService.java` | Edit | 1,195 | `<= 1,194` | Remove redundant pre-shutdown `deviceManager.stopSearchForNewRemoteDevices()` at `:916` before `deviceManager.shutDown()` (cap `1,500`) |
| `banalservice/devices/bluetooth_le/MyBTLEDevice.java` | None | 1,498 | `1,498` | Untouched (`0` diff) |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (`Coding Standards §5.6`)
* **UI Consistency**: `N/A` — zero UI/Compose/XML/string changes (`Localization Parity: N/A - 0 string edits`).
* **Upgrade-Path Behaviour (`§5.6`)**: Zero SQLite schema or preference changes; existing paired sensors and `TrainingApplication.getNumberOfSearchTries()` defaults (`3`) remain untouched.

---

## 3. System Invariants & Strict Code Lock
1. **Code Lock (`Rule 4.1`)**: Zero `app/src/` edits in Stages 1–3; Stage 4 begins strictly after `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-10027` exits `0`.
2. **Preserved Contracts**: `IBTSearchForNewDevicesEngineInterface` ABI unchanged; `TrackingMode.TRACKING` workout isolation (`REQ-SEN-020`); Free-tier quota (`REQ-SET-084.7`); Polar DIS/connected-GATT discovery (`REQ-CON-049`/`REQ-CON-054.2`/`REQ-CON-060`); Radar 4-filter discovery (`REQ-CON-028.3`); all existing `BTSearchForNewDevicesEngineTest` & `BANALServiceLifecycleTest` contracts; `0` new compiler/PMD warnings.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Check (`Rule 4.1`)**: Confirm `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-10027` exits `0`.
* **Step 1 — `BTSearchForNewDevicesEngine.java` (`REQ-CON-068.1`, `REQ-CON-068.2`)**: Add `mSessionGeneration`, `mHandledAddresses`, `mMatchedCscDevices`, `mBikePowerFeatureMap`; guard all internal maps under `synchronized (this)` with snapshot-before-callback in `newDeviceFound()`; extract `closeGattSafely()` & `releaseDiscoveryGatt()`; defer CSC/Power handoff to empty-queue drain strictly after `releaseDiscoveryGatt()`; add `mSessionGeneration` checks around `connectGatt()`, `mBTGatts.get(address) == gatt` identity guards in `onConnectionStateChange`/`onServicesDiscovered`/`readNextCharacteristic`, and probe-error cleanup; clear all state & increment `mSessionGeneration` in `resetTrackingState()`.
* **Step 2 — `DeviceManager.java` & `BANALService.java` (`REQ-CON-068.3`, `REQ-CON-068.4`)**: Update `DeviceManager.pairingChanged(deviceId, true)` (`Math.max(1, getNumberOfSearchTries())` + `synchronized (mSearchQueue)`) and `stopSearchForNewRemoteDevices()` (`LinkedHashSet<Long>` snapshot + `requeueStrandedNewlyFoundDevices()` with active/queued exclusion, outside-lock `createRemoteDevice`, Free-tier cap, and final `synchronized (mSearchQueue)` TOCTOU re-check); remove redundant `deviceManager.stopSearchForNewRemoteDevices()` at `BANALService.java:916`.
* **Step 3 — Unit Tests & SWE.3 Living Doc Sync (`REQ-CON-068.1`–`.4`)**: Add `TST-CON-068.1`–`.2` tests in `BTSearchForNewDevicesEngineTest.kt`, `TST-CON-068.3`–`.4` tests in `DeviceManagerDiscoveryTest.kt`, and `onDestroy()` safety-net suppression test in `BANALServiceLifecycleTest.kt`; update `docs/architecture/detailed_design/banal_service.md` (§1, §3 incl. `onDestroy()` row, §4.4, §5, Change History). Run locked incremental Gradle (`Rule 7.5`, never `--rerun-tasks`):
  ```bash
  ./gradlew :app:pmdMain :app:testDebugUnitTest --rerun \
    --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.search_new.BTSearchForNewDevicesEngineTest" \
    --tests "com.atrainingtracker.banalservice.devices.DeviceManagerDiscoveryTest" \
    --tests "com.atrainingtracker.banalservice.BANALServiceLifecycleTest" \
    --tests "com.atrainingtracker.banalservice.devices.DeviceManagerSearchQueueTest" \
    --tests "com.atrainingtracker.banalservice.devices.DeviceManagerQuotaClampingTest" \
    --tests "com.atrainingtracker.banalservice.devices.DeviceManagerTeardownTest" \
    --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDeviceLifecycleTest" \
    --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.MyBTLEDeviceAddressAndSearchTest" \
    --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest" :app:assembleDebug
  ```
* **Step 4 — Stage 5 Verification, Evidence Bundle & Doc Promotion**: Run `python3 tools/auto_gate.py --ticket ATT-9928 --tier tier-a --write-bundle --advance-jira`, verify live `emulator-5554` launch smoke (`0` crashes), promote `REQ-CON-068` / `TST-CON-068` to `[Verified]`, and author `docs/engineering/walkthroughs/ATT-9928_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-CON-068.1` | Steps 1, 3 | `BTSearchForNewDevicesEngine.java` | `TST-CON-068.1` | `BTSearchForNewDevicesEngineTest` |
| `REQ-CON-068.2` | Steps 1, 3 | `BTSearchForNewDevicesEngine.java` | `TST-CON-068.2` | `BTSearchForNewDevicesEngineTest` |
| `REQ-CON-068.3` | Steps 2, 3 | `DeviceManager.java` | `TST-CON-068.3` | `DeviceManagerDiscoveryTest` |
| `REQ-CON-068.4` | Steps 2, 3, 4 | `DeviceManager.java`, `BANALService.java`, `BTSearchForNewDevicesEngine.java`, `banal_service.md` | `TST-CON-068.4` | `DeviceManagerDiscoveryTest`, `BANALServiceLifecycleTest`, `DeviceManager*Test`, `MyBTLEDevice*Test`, Contract Suites |
