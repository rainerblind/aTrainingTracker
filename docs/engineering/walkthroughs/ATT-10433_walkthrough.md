# Stage 5 Verification Walkthrough: ATT-10433

- **Ticket**: `ATT-10433` (`Bug`, `3 SP`, `tier-a`, Target Release `V5.0.0`, Epic `ATT-5910`)
- **Requirements / Tests**: `REQ-CON-070` (`REQ-CON-070.1`–`.4`) [Verified] / `TST-CON-071` (`TST-CON-071.1`–`.4`) [Verified]
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10433/`
- **Localization Parity**: `N/A - 0 string changes`

## 1. Summary of Implemented Architecture
1. **Shared BLE Discovery Coordinator & Unified 4-in-30s Quota (`BleScanCoordinator.kt`, `443/450` LoC)**:
   - Consolidated paired-sensor BLE scanning and the monotonic 4-in-30s rate limiter (`quotaLock`, L5 leaf) across `MyBTLEDevice.java` (`1,476/1,500`), `PolarSearchPreScanCoordinator.kt` (`383/390`), and `BTSearchForNewDevicesEngine.java` (`845/1,500`).
   - `beginPairedSearchSessionForDevices()` filters to eligible unconnected BLE targets (`0` scans if empty), launches `1` filtered OS `startScan()` for all paired BLE sensors (`20 s` advertisement cache replayed strictly outside locks), stops underlying scan outside locks prior to Polar connect (`stopUnderlyingScanOnMatch = true`), and lazily resumes the session scan for remaining queued BLE sensors.
   - `BTSearchForNewDevicesEngine.startAsyncSearch()` suspends paired scanning (`suspendForNewDeviceDiscovery()`), enforces unified quota (`scanning = false` abort while still running zero-scan `probeAlreadyConnectedGattDevices()` per `REQ-CON-054.2`), and rolls back quota on `startScan()` failure.
2. **Learned String-Token Address-Type Store (`BleAddressTypeStore.kt`, `177/210` LoC)**:
   - Lock-free `ConcurrentHashMap` + `"ble_address_types_v1"` `SharedPreferences` persisting `"PUBLIC"`/`"RANDOM"` tokens via `.apply()` (immune to relaxed MockK `getInt() == 0`).
   - Learns strictly `PUBLIC (0)`/`RANDOM (1)` on API 35+ `getAddressType()` or confirmed direct `getRemoteLeDevice()` connects without poisoning on API 33–34 scan-assist connects or pure scan-assist timeouts (`mBluetoothGatt == null`).
   - Retains `REQ-CON-023.1` heuristic on Try 1 and alternates `RANDOM <-> PUBLIC` after direct-connect failures so public-MAC peripherals in `0xC0..0xFF` (`D0:C6:37:33:67:AA`) connect and persist `PUBLIC` (also honored by `RadarBluetoothBondingHelper.kt`, `154/165`).
3. **Bluetooth `ACTION_STATE_CHANGED` Recovery & Outside-Lock Dispatch (`BluetoothAdapterStateMonitor.kt`, `131/150` LoC; `DeviceManager.java`, `1,685/1,708`; `DeviceSearchPeriodicRetryCoordinator.kt`, `292/305`; `PolarOnlineStreamingBridge.kt`, `1,499/1,500`)**:
   - `BluetoothAdapterStateMonitor` (`RECEIVER_EXPORTED`, `SDK_INT == 0` safe) cancels pending recovery and unwinds active BLE-only search slots (`Protocol.BLUETOOTH_LE`, preserving `MyANTDevice`) on `STATE_TURNING_OFF`/`STATE_OFF`, immediately calling `searchForNextRemoteDevice()` outside `mSearchQueue` so queued `MyANTDevice` advances without stranding and BLE-only queues emit `SEARCHING_FINISHED_FOR_ALL_INTENT`.
   - On debounced (`300 ms`) `STATE_ON`, cancels periodic retries, resets disconnected `MyBTLEDevice` backoffs/stale GATT handles and `PolarOnlineStreamingBridge.resetBackoffForBluetoothStateOn()` (`bleEnabled.set(true)`), and starts paired search strictly when `!mIsShutDown && !isSearchingForNewRemoteDevices() && !isSearchingForARemoteDevice()`.
   - `DeviceManager.searchForNextRemoteDevice()` and all 6 outer callers release `mSearchQueue` before invoking `next.startSearching()` or `BleScanCoordinator.endPairedSearchSession()`, and `MyBTLEDevice.triggerGattConnect()` / `handleScanAssistMatched()` execute `dev.connectGatt()` strictly outside `mGattLock` on `mHandler` (zero L1->L1 nesting; zero BLE Binder IPC under locks).

## 2. Verification & Static Analysis Results
- **Stage 6 Bounce 1/5 Heal (`add6ace6` rebase)**: Resolved all 4 Cold Review findings — package-private `MyBTLEDevice` quota constants (`0` PMD violations in `MyBTLEDevice.java`), outside-`mGattLock` `connectGatt` in `triggerGattConnect()` + `mHandler.post` in `handleScanAssistMatched()`, `DeviceManager.onBluetoothAdapterTurnedOff()` outside-lock `searchForNextRemoteDevice()` advancement, and quota-exhausted zero-scan `probeAlreadyConnectedGattDevices()`.
- **Targeted Unit & Architecture Contract Suites (`80/80` `auto_gate.py` fan-out suites + `25/25` Python tests; `12` `@Tst("TST-CON-071.*")` methods)**:
  - `BleScanCoordinatorTest`, `BleAddressTypeStoreTest`, `BluetoothAdapterStateMonitorTest`, `MyBTLEDeviceAddressAndSearchTest`, `MyBTLEDeviceLifecycleTest`, `BLEReconnectRobustnessTest`, `PolarSearchPreScanCoordinatorTest`, `PolarOnlineStreamingBridgeTest`, `BTSearchForNewDevicesEngineTest`, `DeviceManagerSearchQueueTest`, `DeviceManagerDiscoveryTest`, `DeviceManagerTeardownTest`, `RadarBluetoothBondingHelperTest`, `Api26To30PermissionBoundaryMatrixTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest` (plus 2 stale `ATT-10115` test-mock alignments in `RepositoryServiceCleanlinessContractTest` and `TrackerServiceRadarCyclingTest` unblocking Tier-2 fan-out).
- **Static Analysis & Build**:
  - `:app:compileDebugKotlin`: `0` errors, `0` warnings on all touched Kotlin files.
  - `:app:detekt`: `0` issues.
  - `:app:pmdMain`: `0` new violations on touched Java files (`MyBTLEDevice.java`, `BTSearchForNewDevicesEngine.java`, `DeviceManager.java`; 3 pre-existing sprint baseline items untouched).
  - `:app:assembleDebug`: `BUILD SUCCESSFUL`.
- **Live Emulator Verification (`emulator-5554`)**:
  - Installed debug APK via `agent_emulator.py exec --ensure`, cold-launched `MainActivityWithNavigation` (`TotalTime=5470 ms`, `APP_PID=7655`, `CRASHES=NONE`).
  - Captured and visually inspected `docs/engineering/walkthroughs/img/ATT-10433_emulator_smoke.png` via `read_file` (cockpit Start screen, sensor icons, `+ Pair Sensor`, `Select Route`, and `Morning Check` rendered cleanly).
- **SWE.2 / SWE.3 & Requirement Governance**:
  - Synced `docs/architecture.md` (`v1.0.103`), `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.31`), `docs/architecture/detailed_design/banal_service.md` (`v1.0.31`), `docs/system/system_software_traceability.md` (`v2.0.11`), `docs/system/sysreq_live_tracking.md` (`v2.0.11`), `docs/requirements.md`, and `docs/tests.md`.
  - `verify_requirement_governance.py --base-ref sprint/2026-12-10_03_Nacht` & `--check-req-quality`: `0` violations.
