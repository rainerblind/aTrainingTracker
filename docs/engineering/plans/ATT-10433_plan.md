# Stage 3: Implementation Plan — ATT-10433 (Rev 1 — Gate 3 `ATT-10440` Hardening)

**Ticket**: `ATT-10433` (`3 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-10_03_Nacht` | **Branch**: `feature/ATT-10433` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-10  
**Traceability**: `REQ-CON-070` (`.1`–`.4`) <-> `TST-CON-071` (`.1`–`.4`) | **SWE.3 Anchors (`REQ-PRO-114`)**: `my_btle_device.md`, `banal_service.md`

---

## 1. SWE.2 / SWE.3 Architectural Decomposition, Concurrency & LoC Budgets (`REQ-PRO-114`, `REQ-PRO-129.2`)
1. **New `BleScanCoordinator.kt` (`banalservice/devices/bluetooth_le/`, `<= 450 / 1,500` LoC)**:
   * **Single Process-Wide Monotonic 30s Scan Quota (`quotaLock`, L5 leaf)**: Enforces `MAX_SCANS_IN_WINDOW = 4` / `30_000 ms` via injectable monotonic `elapsedRealtime()` (`currentTimeMillis()` JVM fallback) with `tryAcquireQuotaSlot()` / `rollbackQuotaSlot()` shared across `BleScanCoordinator`, `PolarSearchPreScanCoordinator`, and `BTSearchForNewDevicesEngine`. Bridges `MyBTLEDevice` static test hooks (normalizing wall-clock epoch timestamps for Robolectric/JVM parity).
   * **Eligible-Target Shared Session, Lazy Resumption & Filter Coverage (`scanStateLock`, L4)**: `beginPairedSearchSessionForDevices(context, devices, sportType, searchOnlySportSpecific, sdkInt)` filters strictly to **eligible unconnected BLE targets** (excluding `isReceivingData()`, `PolarOnlineStreamingBridge` on `sdkInt < 33`, and sport-filtered-out devices); if `0` qualify, starts **`0` scans** (`pairedSessionActive = false`). Otherwise normalizes MACs (`.trim().uppercase(Locale.ROOT)`, pure-JVM regex) inside per-filter `try/catch`, builds deduplicated non-empty combined `ScanFilter`s (+ `UUID_SERVICE_HEART_RATE` if any eligible Polar target), acquires `1` quota slot, pre-registers `ActiveScan`, and calls `scanner.startScan()` strictly **outside** locks (rolling back `activeScan` + quota on throw + post-start generation leak guard). `subscribe(...)`: (a) checks fresh (`<= 20_000 ms`) cached `ScanResult` under `scanStateLock`, releasing all locks before dispatch (for Polar `stopUnderlyingScanOnMatch = true`, detaches `activeScan` under lock and runs `stopScanSafely()` strictly outside locks before `onTargetMatched`; for `MyBTLEDevice`, posts `connectGatt` onto `mHandler` — never synchronous under lock); (b) if `pairedSessionActive && activeScan == null` (e.g., stopped by an earlier Polar match), **lazily resumes** the combined session scan (<= 1 quota slot); (c) checks `isCoveredByActiveFilters(target)` for **both** `MyBTLEDevice` and `PolarSearchPreScanCoordinator` — if uncovered (mid-session `pairingChanged` / `requeueStrandedNewlyFoundDevices`), restarts with union filters or falls back via quota instead of subscribing blindly. `suspendForNewDeviceDiscovery()` clears `pairedSessionActive = false` and stops any active scan outside locks.
2. **New `BleAddressTypeStore.kt` (`banalservice/devices/bluetooth_le/`, `<= 210 / 1,500` LoC)**:
   * Lock-free `ConcurrentHashMap` + `"ble_address_types_v1"` `SharedPreferences` storing explicit **string tokens (`"PUBLIC"` / `"RANDOM"`)** via `getString(key, null)` / `prefs.all` + `.apply()` (never `getInt()` which collides with relaxed-MockK `0 == ADDRESS_TYPE_PUBLIC`; never `.commit()`; all prefs calls in `try/catch`; `@VisibleForTesting fun clearForTesting(context)`).
   * `recordFromBluetoothDevice(context, device, sdkInt)` runs strictly on `sdkInt >= VANILLA_ICE_CREAM (35)` with `BLUETOOTH_CONNECT`, accepts strictly `ADDRESS_TYPE_PUBLIC (0)` or `ADDRESS_TYPE_RANDOM (1)` (ignoring `UNKNOWN`/`ANONYMOUS`), guarded for `SecurityException`/`LinkageError`. `resolveAddressTypeForConnect(context, mac)` prefers confirmed token, else `REQ-CON-023.1` heuristic on Try 1, alternating `RANDOM <-> PUBLIC` after `recordDirectConnectFailure()` for unconfirmed MACs.
3. **New `BluetoothAdapterStateMonitor.kt` (`banalservice/devices/bluetooth_le/`, `<= 150 / 1,500` LoC)**:
   * Registers `ACTION_STATE_CHANGED` via `ContextCompat.registerReceiver(..., RECEIVER_EXPORTED)` (`sdkInt == 0` guarded per `coding_standards.md` §5.9) and unregisters via `LifecycleUtils.safeUnregisterReceiver()` on `shutDown()`. On `STATE_TURNING_OFF`/`STATE_OFF`, cancels pending debounce and calls `DeviceManager.onBluetoothAdapterTurnedOff()`; on `STATE_ON`, dispatches debounced (`300 ms`, injectable) `DeviceManager.onBluetoothAdapterTurnedOn()`.
4. **Targeted Caller Refactoring & Acyclic Lock DAG (Zero Binder IPC Under Locks)**:
   * **`DeviceManager.java` (`1,632 -> <= 1,680 / 1,708`) & `DeviceSearchPeriodicRetryCoordinator.kt` (`291 -> <= 305 / 1,500`)**: Refactor `searchForNextRemoteDevice()` and all 6 outer callers (`mSearchingStoppedForOneReceiver`, `pairingChanged`, `onLiveImuTeardownComplete`, `removeAndStopRemoteDevice`, `requeueStrandedNewlyFoundDevices`, `enqueueDeviceForPeriodicResearch`) so `mSearchQueue` is released strictly **before** invoking `next.startSearching()` or `BleScanCoordinator.endPairedSearchSession()` + `SEARCHING_FINISHED_FOR_ALL_INTENT` (guarding entry with `if (cMyRemoteDeviceCurrentlySearchingFor != null) return` under `mSearchQueue`). Add `onBluetoothAdapterTurnedOff()` calling `BleScanCoordinator.onBluetoothAdapterOff()` and unwinding `cMyRemoteDeviceCurrentlySearchingFor` strictly for **BLE-only** devices (`getProtocol() == BLUETOOTH_LE`, never `MyANTDevice`). On `onBluetoothAdapterTurnedOn()`, reset disconnected BLE backoffs + stale GATT handles and call `startSearchForPairedDevices()` strictly when `!mIsShutDown && !isSearchingForNewRemoteDevices() && !isSearchingForARemoteDevice()`.
   * **`MyBTLEDevice.java` (`1,493 -> <= 1,455 / 1,500`)**: Offload scanner/quota to `BleScanCoordinator` while preserving `getScanCallbackForTesting()` (wired to `MyBTLEDevice` match/fail callbacks) and static quota test shims; post scan-match `connectGatt` onto `mHandler`. Track `mLastDirectConnectAddressType` (`UNKNOWN = -1`, `@SuppressLint("NewApi")` using injectable `getBuildVersionSdkInt() >= TIRAMISU`): set ONLY on direct `getRemoteLeDevice()`, reset to `UNKNOWN` on scan-resolved `ScanResult.getDevice()` connect; on `STATE_CONNECTED` always call `recordFromBluetoothDevice()` (API 35+) and call `recordConfirmedAddressType()` ONLY when `mLastDirectConnectAddressType != UNKNOWN`; call `recordDirectConnectFailure()` ONLY when `mBluetoothGatt != null && mLastDirectConnectAddressType != UNKNOWN` (never on pure scan-assist timeout). In `onBluetoothAdapterTurnedOn()`, synchronously capture/null stale disconnected `mBluetoothGatt` under `mGattLock` (`!mIsShutDown && !mIsGattPaused && mState == DISCONNECTED`) before posting `closeGattSafely`.
   * **`PolarSearchPreScanCoordinator.kt` (`319 -> <= 390 / 1,500`) & `PolarOnlineStreamingBridge.kt` (`1,488 -> <= 1,496 / 1,500`)**: Delegate quota & shared-session subscription (checking `isCoveredByActiveFilters` + `stopUnderlyingScanOnMatch = true`) to `BleScanCoordinator` while preserving `scannerProvider` seam. `resetBackoffForBluetoothStateOn()` sets `bleEnabled.set(true)`, cancels `reconnectJob`, resets `currentReconnectDelayMs`, and clears `idleTornDownAfterSession` (`0` public/ctor ABI change).
   * **`BTSearchForNewDevicesEngine.java` (`828 -> <= 860 / 1,500`) & `RadarBluetoothBondingHelper.kt` (`158 -> <= 165 / 1,500`)**: Call `BleScanCoordinator.suspendForNewDeviceDiscovery()`, acquire unified quota slot (aborting cleanly with `scanning = false`, `0` `startScan()`, still calling `probeAlreadyConnectedGattDevices()` when `null`; rolling back on `startScan()` throw), and call `BleAddressTypeStore.recordFromBluetoothDevice()`. `RadarBluetoothBondingHelper` calls `BleAddressTypeStore.resolveAddressTypeForConnect()`.
   * **Acyclic Lock DAG (`0` Binder IPC under any lock)**: **L1** `{gattActionLock, mSearchQueue, mGattLock}` (mutually non-nesting!) -> **L2** `apiLock` -> **L3** `{OneShotTimer.lock, slotLock, sensorStateLock, reconnectLock, searchTimeoutLock, cadenceEstimatorLock, BluetoothAdapterStateMonitor.lock}` -> **L4** `{accLock, offlineYieldLock, PolarSearchPreScanCoordinator.scanLock, BleScanCoordinator.scanStateLock, MyDevice(this)}` -> **L5 (leaves)** `{BleScanCoordinator.quotaLock, aliasLock, MySensorManager(this)}`.

| Target Production File (`app/src/main/java/...`) | Action | Current LoC | Max LoC Cap | Target Constraint |
| :--- | :---: | :---: | :---: | :--- |
| `BleScanCoordinator.kt` / `BleAddressTypeStore.kt` / `BluetoothAdapterStateMonitor.kt` | Add | 0 | `<= 450` / `210` / `150` | New BLE helpers (`<= 1,500` each) |
| `MyBTLEDevice.java` / `PolarSearchPreScanCoordinator.kt` / `PolarOnlineStreamingBridge.kt` | Edit | `1,493`/`319`/`1,488` | `<= 1,455`/`390`/`1,496` | Under `1,500` cap (`0` ABI drift) |
| `BTSearchForNewDevicesEngine.java` / `RadarBluetoothBondingHelper.kt` | Edit | `828` / `158` | `<= 860` / `165` | Under `1,500` cap |
| `DeviceManager.java` / `DeviceSearchPeriodicRetryCoordinator.kt` | Edit | `1,632` / `291` | `<= 1,680` / `305` | Under `1,708` / `1,500` cap |
| `DevicesDatabaseManager.java` / `strings*.xml` | None | `1,659` | Unchanged | `0` diff (no SQLite / UI edits) |

---

## 2. UI Consistency, Upgrade Path, Failure/Rollback & Invariants
* **UI Consistency & Upgrade Path (`§5.6`)**: `N/A - 0 UI/Compose/string/SQLite changes`. Existing paired sensors keep DB records; `0xC0..0xFF` public-MAC peripherals learn `"PUBLIC"` on first API 35+ scan or Try 2 direct alternation.
* **Failure & Rollback**: Quota exhaustion skips scan cleanly (`UNAVAILABLE` / `scanning = false`) and falls back to alternating direct connect; `startScan()` throw rolls back `activeScan` + quota; `STATE_OFF` cleans up without throwing; reverting atomic commit restores prior state.
* **Strict Code Lock (`Rule 4.1`)**: Zero `app/src/` edits until `python3 tools/jira_util.py check-gate ATT-10440` exits `0`.

---

## 3. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Check (`Rule 4.1`)**: Confirm `python3 tools/jira_util.py check-gate ATT-10440` exits `0` (`GATE_PASSED`).
* **Step 1 — Create Core BLE Helpers (`REQ-CON-070.1`–`.3`)**: Implement `BleAddressTypeStore.kt`, `BleScanCoordinator.kt`, and `BluetoothAdapterStateMonitor.kt` (`0` Detekt findings, strict acyclic lock DAG).
* **Step 2 — Refactor Callers & Outside-Lock Dispatch (`REQ-CON-070.1`–`.4`)**: Update `DeviceManager.java`, `DeviceSearchPeriodicRetryCoordinator.kt`, `MyBTLEDevice.java`, `PolarSearchPreScanCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `BTSearchForNewDevicesEngine.java`, and `RadarBluetoothBondingHelper.kt`.
* **Step 3 — Author `@Tst("TST-CON-071.*")` Tests (`TST-CON-071.1`–`.4`)**: Add `BleScanCoordinatorTest`, `BleAddressTypeStoreTest`, `BluetoothAdapterStateMonitorTest`; extend `MyBTLEDeviceAddressAndSearchTest`, `PolarSearchPreScanCoordinatorTest`, `BTSearchForNewDevicesEngineTest` (resetting quota in `@Before`), `DeviceManagerSearchQueueTest`, `PolarOnlineStreamingBridgeTest`, `RadarBluetoothBondingHelperTest`.
* **Step 4 — Sync SWE.2/SWE.3 & System Grounding (`Rule 8.7`, `Rule 8.8`, `REQ-PRO-114`)**: Update `docs/architecture.md` (§2, §3.4, §4.5), `my_btle_device.md`, `banal_service.md`, and ground `.kt` filenames in `system_software_traceability.md` / `sysreq_live_tracking.md`. Run Tier-1 Gradle (`Rule 7.5`, `--rerun`) + `:app:detekt` + `:app:assembleDebug`:
  ```bash
  ./gradlew :app:detekt :app:testDebugUnitTest --rerun \
    --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.*" \
    --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarSearchPreScanCoordinatorTest" \
    --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOnlineStreamingBridgeTest" \
    --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.search_new.BTSearchForNewDevicesEngineTest" \
    --tests "com.atrainingtracker.banalservice.devices.DeviceManagerSearchQueueTest" \
    --tests "com.atrainingtracker.banalservice.devices.radar.RadarBluetoothBondingHelperTest" \
    --tests "com.atrainingtracker.trainingtracker.Api26To30PermissionBoundaryMatrixTest" \
    --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" :app:assembleDebug
  ```
* **Step 5 — Stage 5 Verification & Promotion**: Run `python3 tools/auto_gate.py --ticket ATT-10433 --tier tier-a --write-bundle --advance-jira`, `emulator-5554` smoke (`0` crashes), promote `REQ-CON-070`/`TST-CON-071` to `[Verified]`, author `ATT-10433_walkthrough.md`.

---

## 4. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | `@Tst` Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-CON-070.1` | Steps 1–3 | `BleScanCoordinator.kt`, `MyBTLEDevice.java`, `PolarSearchPreScanCoordinator.kt`, `BTSearchForNewDevicesEngine.java`, `DeviceManager.java` | `TST-CON-071.1` | `BleScanCoordinatorTest`, `PolarSearchPreScanCoordinatorTest`, `BTSearchForNewDevicesEngineTest`, `DeviceManagerSearchQueueTest` |
| `REQ-CON-070.2` | Steps 1–3 | `BleAddressTypeStore.kt`, `MyBTLEDevice.java`, `BTSearchForNewDevicesEngine.java`, `RadarBluetoothBondingHelper.kt` | `TST-CON-071.2` | `BleAddressTypeStoreTest`, `MyBTLEDeviceAddressAndSearchTest`, `RadarBluetoothBondingHelperTest` |
| `REQ-CON-070.3` | Steps 1–3 | `BluetoothAdapterStateMonitor.kt`, `DeviceManager.java`, `DeviceSearchPeriodicRetryCoordinator.kt`, `MyBTLEDevice.java`, `PolarOnlineStreamingBridge.kt` | `TST-CON-071.3` | `BluetoothAdapterStateMonitorTest`, `DeviceManagerSearchQueueTest`, `MyBTLEDeviceLifecycleTest`, `PolarOnlineStreamingBridgeTest` |
| `REQ-CON-070.4` | Steps 1–5 | All touched files, `architecture.md`, `my_btle_device.md`, `banal_service.md` | `TST-CON-071.4` | Regression & Governance Contract Suites, `:app:detekt` |
