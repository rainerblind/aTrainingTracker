# Stage 3: Implementation Plan — ATT-10112

**Ticket**: `ATT-10112` (`5 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-235` | **Target Release**: `V5.0.0`  
**Branch**: `feature/ATT-10112` (rebased on post-`ATT-10425` `216a71e6`) | **Author**: `agent1` | **Date**: 2026-12-11  
**SWE.3 Living Design**: `docs/architecture/detailed_design/my_btle_device.md`, `docs/architecture/detailed_design/banal_service.md`

---

## 1. SWE.2/SWE.3 Architecture, Locking Order & LoC Budgets (`REQ-PRO-114`, `REQ-PRO-129.2`)

| Target File | Live LoC (`216a71e6`) | Target Budget | Responsibility & PMD/Detekt Notes |
| :--- | :---: | :---: | :--- |
| `bluetooth_le/BleGattTeardownCoordinator.kt` | `0` | `<= 140` | Create: `IdentityHashMap` pending-close claims, idempotent `shutdownStarted`/`teardownCompleted` callback queue, `try/finally` `closeGattSafely` |
| `bluetooth_le/MyBTLEDevice.java` | `1,472` | `<= 1,495` | Edit (cap `1,500`): delegate teardown claims/callbacks, pre-scan-assist null-GATT rejection, guard 4 GATT callbacks & `onServicesDiscovered` |
| `bluetooth_le/BTLEHeartRateDevice.java` | `583` | `<= 615` | Edit: injectable clock, multi-stage `nextCheckDelayMs()`, `mHrStalenessRunnable == thisTask`, `!isGattPaused()`-gated `reenableHrCccdNotifications()` |
| `search_new/BTSearchForNewDevicesEngine.java` | `845` | `<= 870` | Edit: `volatile scanning`, null-adapter & revoked-`BLUETOOTH_SCAN` teardown, sync `byte[]` clone, `BIKE_RADAR` Garmin Member parity |
| `ant_plus/MyANTDevice.java` | `459` | `<= 495` | Edit: remove duplicate `DEAD` `notifyStopSearching(false)`, `volatile mIsShutDown` + `mPccLock` across `startSearching`/`onDeviceStateChangeHandler`/`onNew*CommonPccFound`/`shutDown` |
| `devices/MyRemoteDevice.java` | `186` | `<= 205` | Edit: leaf `mSearchingLock` idempotent `notifyStopSearching(boolean)` (preserving `mSearching` & `mEverConnectedInSession`) |
| `devices/DeviceManager.java` | `1,692` | `<= 1,705` | Edit (cap `1,708`): `mIsShutDown` guards, disjoint location shutdown, `mSearchQueue` lock/dedup, instance-scoped search field, remove dead `mLiveImuHandoffGenerations` + unused `AtomicLong` |
| `banalservice/BANALService.java` | `1,314` | `<= 1,320` | Edit: route `BANALService.isSearching()` via `cDeviceManager != null && cDeviceManager.isSearchingForARemoteDevice()` |
| `devices/DeviceSearchPeriodicRetryCoordinator.kt` | `292` | `<= 320` | Edit: split in-lock registry removal from returned give-up `MyRemoteDevice?` for post-lock `detachIfRrBeatSource` + `shutDown()` |
| `radar/RadarLightController.kt` | `1,081` | `<= 1,086` | Edit: rethrow `CancellationException` before `catch (_: Throwable)` in `hydrateFromPreferencesAsync()` (keep `ATT-9813` `!wasActive`) |

* **Acyclic Concurrency & State Machines**:
  - **BLE Teardown (`MyBTLEDevice` + `BleGattTeardownCoordinator`)**: `mGattLock` (L1) -> `BleGattTeardownCoordinator.lock` (L2 leaf). Pending-close tracking uses `IdentityHashMap<BluetoothGatt, Boolean>` with atomic `trackPendingClose(gatt)`, `claimPendingClose(gatt): Boolean`, and `drainPendingCloses(): List<BluetoothGatt>` across ALL deferred close paths (`disconnectFromGattInternal()` AND `ATT-10425`'s `finishGattTeardownOutsideLock()` used by `startSearching`, `resetSessionConnectionState`, `onBluetoothAdapterTurnedOff`, `onBluetoothAdapterTurnedOn`), guaranteeing at-most-once `closeGattSafely()` (`if (hasConnectPermission) disconnect()` in `try`, unconditional `close()` in `finally` with `SecurityException`/`RuntimeException` containment). `beginShutdown(cb)` implements an idempotent `shutdownStarted`/`teardownCompleted` state machine: if `teardownCompleted`, dispatch `cb` immediately outside lock; else enqueue `cb` FIFO; if `shutdownStarted` is already `true`, return `false` without re-calling `mHandler.removeCallbacksAndMessages(null)` (preventing deletion of queued `teardownRunnable1`, leaked GATTs, or dropped `cb1`/`cb2`); only the first caller runs `mHandler.removeCallbacksAndMessages(null)`, drains pending + active GATTs, closes all handles, marks `teardownCompleted`, and invokes all queued callbacks (synchronously if `mHandler.post` returns `false`).
  - **BLE Stale Callbacks & HR Staleness**: In `onConnectionStateChange(STATE_CONNECTED)` (`MyBTLEDevice.java:554-570`), first check `currentGatt = mBluetoothGatt` under `mGattLock`; if `currentGatt == null || gatt != currentGatt`, close stale `gatt` outside lock and return **before** `stopScanAssistance()` (preventing late null-GATT callbacks from aborting active scan-assist). Only for matching `gatt == currentGatt` call `stopScanAssistance()` outside lock (preserving `pauseInsideStopScan` TOCTOU test), then re-acquire `mGattLock` and re-check `!mIsShutDown && !mIsGattPaused && mBluetoothGatt != null && gatt == mBluetoothGatt`. `onCharacteristicRead`/`onDescriptorWrite`/`onCharacteristicWrite`/`onMtuChanged` require active `mBluetoothGatt != null && gatt == mBluetoothGatt && !mIsShutDown && !mIsGattPaused` before `onGattOperationCompleted()`. `BTLEHeartRateDevice` gates `reenableHrCccdNotifications(mBluetoothGatt)` (timer tick & `parseHeartRateMeasurement` `shouldTriggerRecovery`) on `!isGattPaused()` (`REQ-TRK-093.4`) and checks `mHrStalenessRunnable == thisTask` on each tick.
  - **ANT+ (`MyANTDevice` + `MyRemoteDevice`)**: `MyRemoteDevice` uses leaf `mSearchingLock` strictly for `mSearching` CAS (broadcasting outside lock). `MyANTDevice` guards `startSearching()`, `onDeviceStateChangeHandler()`, `onNewCommonPccFound()`, `onNewLegacyCommonPccFound()`, and `shutDown()` with `volatile mIsShutDown` + leaf `mPccLock` (snapping/swapping `pccReleaseHandle`/`mCommonPcc`/`mLegacyCommonPcc` inside lock; calling `.close()`/`.releaseAccess()`/`requestAccess()`/`registerSensors()`/`unregisterSensors()`/`notifyStopSearching()` strictly outside `mPccLock`, releasing any late PCC/handle immediately if `mIsShutDown`).
  - **`DeviceManager` Shutdown & Queue Locking**: Strict acyclic hierarchy **`mRemoteDeviceLifecycleLock` (L1) -> `mSearchQueue` (L2)**; **`synchronized (this)` (L1 disjoint)** guards location devices (`mSpeedAndLocationDevice_GPS`, `mSpeedAndLocationDevice_GoogleFused`, `mAttFusedDevice`). `shutDown()`: (a) under `mRemoteDeviceLifecycleLock -> mSearchQueue`, set `mIsShutDown = true`, snapshot **only** non-location local + remote devices (NOT `getMyDeviceList()`), clear `mMyRemoteDevices`/`mSearchQueue`/`mMyRemoteDeviceTries`/`mNewlyFoundDevices`/`cMyRemoteDeviceCurrentlySearchingFor = null`; (b) strictly **after** releasing `mRemoteDeviceLifecycleLock`, enter disjoint `synchronized (this)` to snapshot and nullify all 3 location devices; (c) call `shutDown()` on both snapshots outside all locks (zero lock nesting, zero double-shutdown). Guard `createRemoteDevice`, `createNewANTDevice`, `createNewBluetoothLEDevice`, `createPairedRemoteDevices`, `searchForNextRemoteDevice` (inside `synchronized (mSearchQueue)` & before `startSearching()`/`SEARCHING_FINISHED_FOR_ALL_INTENT`), `startSearchForNewRemoteDevices` (including post-publish `mIsShutDown` TOCTOU stop of any engine created concurrently), and ANT+/BLE `onNewDeviceFound()` on `!mIsShutDown`. `executeStartSearchForPairedDevicesOnDbThread()` & `registerCreatedRemoteDevice()` hold `mRemoteDeviceLifecycleLock -> mSearchQueue` with deduplication. `DeviceSearchPeriodicRetryCoordinator` splits in-lock registry removal from returned give-up `MyRemoteDevice?` so `mSearchingStoppedForOneReceiver`, `onDisabledGiveUp`, and `enqueueDeviceForPeriodicResearch` call `detachIfRrBeatSource` + `shutDown()` outside `synchronized (mSearchQueue)`. Instance-scope `cMyRemoteDeviceCurrentlySearchingFor` & `isSearchingForARemoteDevice()` (exact names kept for `DetailedDesignParityContractTest`). Zero new PMD/Detekt issues.

---

## 2. Invariants, Rollback & Strict Code Lock (`Rule 4.1`)
* **Invariants**: `ATT-10425` `mConfiguredGatt` & BT-toggle teardown intact; `REQ-CON-050.1` async teardown callback ordering; `REQ-STB-051.3` API 26–30 & API 31+ `disconnect`/`connectGatt`/`discoverServices`/`configureServices`/`readCharacteristic` gating; `REQ-TRK-093.4` PFTP pause yield; `REQ-CON-061.1` multi-radar isolation; `REQ-CON-068`/`069`/`070` scan/discovery parity; `UI/DB/Strings`: `N/A - 0 UI/string/SQLite changes`.
* **Failure & Rollback**: All `close()`/`disconnect()`/`releaseAccess()`/callbacks isolated in `try/catch` (`CancellationException` rethrown in Kotlin); failed `mHandler.post` falls back synchronously; atomic ticket commit enables clean revert.
* **Strict Code Lock (`Rule 4.1`)**: Zero `app/src/` edits until `python3 tools/jira_util.py check-gate ATT-10449` exits `0`.

---

## 3. Atomic Stage 4 Implementation Sequence & Verification
* **Step 0 — Gate 3 Check**: Confirm `python3 tools/jira_util.py check-gate ATT-10449` exits `0` (`GATE_PASSED`).
* **Step 1 — BLE Teardown, Stale Callbacks, HR Staleness & Discovery (`REQ-CON-072.1`–`.2`)**: Create `BleGattTeardownCoordinator.kt`; update `MyBTLEDevice.java`, `BTLEHeartRateDevice.java`, `BTSearchForNewDevicesEngine.java`.
* **Step 2 — ANT+ Single-Broadcast `DEAD` & PCC Shutdown (`REQ-CON-072.3`)**: Update `MyRemoteDevice.java` and `MyANTDevice.java`.
* **Step 3 — `DeviceManager` Lifecycle/Queue/Instance Hardening & Radar Cancellation (`REQ-CON-072.4`–`.5`)**: Update `DeviceManager.java`, `BANALService.java`, `DeviceSearchPeriodicRetryCoordinator.kt`, `RadarLightController.kt`.
* **Step 4 — Author `@Tst("TST-CON-073.*")` Tests & Align Existing Call Sites**: Add all `9` `@Tst("TST-CON-073.*")` tests; align `MyBTLEDeviceLifecycleTest` (TC-6 `L344` & `TST-STB-051.3` `L920`), `DeviceSearchPeriodicRetryCoordinatorTest` (`L197-283` in-lock remove vs post-lock give-up contract), and 4 static `DeviceManager` test sites (`DeviceManagerDiscoveryTest`, `DeviceManagerSearchQueueTest`, `DeviceManagerQuotaClampingTest:132-135`, `BANALServiceLifecycleTest`; `BluetoothAdapterStateMonitorTest` already uses `dm`).
* **Step 5 — Sync SWE.3 & SYS.2 Docs (`REQ-PRO-114`, `Rule 8.7`) & Tier-1 Verification (`Rule 7.5`)**: Update `my_btle_device.md`, `banal_service.md`, and ground `BleGattTeardownCoordinator.kt` in `sysreq_live_tracking.md` / `system_software_traceability.md`; run:
  ```bash
  ./gradlew :app:pmdMain :app:detekt :app:testDebugUnitTest --rerun \
    --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.*" \
    --tests "com.atrainingtracker.banalservice.devices.ant_plus.ANTDeviceLifecycleTest" \
    --tests "com.atrainingtracker.banalservice.devices.DeviceManager*" \
    --tests "com.atrainingtracker.banalservice.devices.DeviceSearchPeriodicRetryCoordinatorTest" \
    --tests "com.atrainingtracker.banalservice.BANALServiceLifecycleTest" \
    --tests "com.atrainingtracker.banalservice.devices.radar.RadarLightControllerTest" \
    --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" :app:assembleDebug
  ```
* **Step 6 — Stage 5 Verification & Promotion**: Run `python3 tools/auto_gate.py --ticket ATT-10112 --tier tier-a --write-bundle --advance-jira`, live `emulator-5554` smoke (`0` crashes), promote `REQ-CON-072`/`TST-CON-073` to `[Verified]`, and author `docs/engineering/walkthroughs/ATT-10112_walkthrough.md`.

---

## 4. Requirement-to-Step & Test Traceability Matrix
| Requirement | Step(s) | Target File(s) | Test ID | `@Tst` Method Target |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-CON-072.1` | 1, 4 | `BleGattTeardownCoordinator.kt`, `MyBTLEDevice.java` | `TST-CON-073.1` | `MyBTLEDeviceLifecycleTest#queuedGattClosesDrainOnShutDown_tryFinallyCloseAndMultiCallbackOrdering_tstCon073_1` |
| `REQ-CON-072.2` | 1, 4 | `MyBTLEDevice.java`, `BTLEHeartRateDevice.java`, `BTSearchForNewDevicesEngine.java` | `TST-CON-073.2` | `MyBTLEDeviceLifecycleTest#nullGattStateConnected_..._tstCon073_2`, `MyBTLEDeviceQueueTest#staleGattCallbacks_..._tstCon073_2`, `BTLEHeartRateDeviceTest#stalenessTimer_..._tstCon073_2`, `BTSearchForNewDevicesEngineTest#stopWithoutScanPermission..._tstCon073_2` |
| `REQ-CON-072.3` | 2, 4 | `MyRemoteDevice.java`, `MyANTDevice.java` | `TST-CON-073.3` | `ANTDeviceLifecycleTest#deadStateDuringSearch_emitsSingleStoppedBroadcastAndGuardsPostShutdownPcc_tstCon073_3` |
| `REQ-CON-072.4` | 3, 4 | `DeviceManager.java`, `BANALService.java`, `DeviceSearchPeriodicRetryCoordinator.kt` | `TST-CON-073.4` | `DeviceManagerTeardownTest#lateCallbacksAfterShutDown_..._tstCon073_4`, `DeviceManagerSearchQueueTest#pairedSearchQueueLocking..._tstCon073_4` |
| `REQ-CON-072.5` | 3–6 | `RadarLightController.kt`, SWE.3/SYS.2 docs | `TST-CON-073.5` | `RadarLightControllerTest#nonActiveUnregisterPreservesLiveLightAndHydrateAsyncRethrowsCancellation_tstCon073_5` + Contracts |
