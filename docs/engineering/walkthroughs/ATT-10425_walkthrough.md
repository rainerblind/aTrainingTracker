# Stage 5 Verification Walkthrough: ATT-10425

- **Ticket**: `ATT-10425` (`Bug`, `2 SP`, `tier-a`, Target Release `V5.0.0`, Epic `ATT-5910`)
- **Requirements / Tests**: `REQ-CON-071` (`REQ-CON-071.1`–`.4`) [Verified] / `TST-CON-072` (`TST-CON-072.1`–`.4`) [Verified]
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-10425/`
- **Localization Parity**: `N/A - 0 string changes`

## 1. Summary of Implemented Changes
1. **Per-GATT Configuration Identity & Reconnect Idempotency (`MyBTLEDevice.java`, `1,472 / 1,500` LoC)**:
   - Added `mConfiguredGatt` (guarded by `mGattLock`) and decoupled `configureServices(gatt)` + `setLastActive()` + `BleDisReconnectBackfillHelper.enqueueMissingManufacturerRead()` from `!sensorsRegistered()` inside `readNextCharacteristic(@Nullable BluetoothGatt expectedGatt)`.
   - Reconnecting on a replacement `BluetoothGatt` (or reconnected same-handle `autoConnect = true` GATT whose `onConnectionStateChange(GATT_SUCCESS, STATE_CONNECTED)` clears `mConfiguredGatt`, `mGattQueue`, `mGattOperationPending`, `mBatteryCharacteristic`, `mReadCharacteristicQueue`, and stale callbacks) now transitions to `CONNECTED_WITH_SERVICE`, updates `lastActive`, avoids duplicate `registerSensors()`, and runs `configureServices(gatt)` exactly once per active GATT while suppressing duplicate `onServicesDiscovered()` on an already-configured handle.
   - Hardened posted `configureTask` (`R1`) to verify `!mIsShutDown && !mIsGattPaused && mState == State.CONNECTED_WITH_SERVICE && mConfiguredGatt == gatt` and roll back `mConfiguredGatt` via `rollbackConfiguredGatt()` on failed `mHandler.post()` or denied `BLUETOOTH_CONNECT` permission (preserving TC-2 null-GATT safety).
2. **Unified Teardown on Scan-Assist Replacement, Stale Re-Search & Bluetooth `STATE_OFF`/`STATE_ON` (`MyBTLEDevice.java`; `DeviceManager.java`, `1,690 / 1,708` LoC)**:
   - Consolidated lock-internal state clearing into `clearGattTrackingLocked()` and outside-lock cleanup into `finishGattTeardownOutsideLock()` + subclass hook `onGattTeardownCleanup()` across `handleScanAssistMatched()`, `startSearching()` (`closeSync = false` FIFO ahead of connect), `pauseGattOperations()`, `disconnectFromGattInternal()` (preserving `REQ-CON-050.1` `onGattClosed` `try/finally`), `resetSessionConnectionState()`, `onBluetoothAdapterTurnedOff()`, and `onBluetoothAdapterTurnedOn()`.
   - Added `public boolean hasActiveGattOrRegisteredSensors()` on `MyBTLEDevice` and wired `DeviceManager.onBluetoothAdapterTurnedOff()` outside `mSearchQueue` to tear down all active/connected/background-reconnecting BLE devices without disturbing `MyANTDevice` searches, idle BLE mocks, or duplicate-`STATE_ON` safety.
3. **Radar Re-Subscription & Post-`super` Teardown (`BTLERadarDevice.java`, `1,495 / 1,500` LoC)**:
   - Updated `configureServices(gatt)` to cancel pending `mV2SilenceRunnable` and clear stale `mTrackHistory` before re-subscribing V1 (`6a4e3203`), bonded V2 (`6a4e3204` + MTU `247`), and light control (`6a4e3202` legacy & `6a4e2f11`/`6a4e2f14` RearVue 820).
   - Overrode `onGattTeardownCleanup()` -> `resetConnectionState()` and `onBluetoothAdapterTurnedOff()` so `super.onBluetoothAdapterTurnedOff()` commits `DISCONNECTED` and teardown first before publishing `RadarConnectionState.DISCONNECTED` + clearing light state & sensors.

## 2. Verification & Static Analysis Results
- **Tier 1 Targeted Unit & Contract Suites (`581/581` PASS, `0` failed, `0` skipped across `42` suites; `4` `@Tst("TST-CON-072.*")` methods)**:
  - `MyBTLEDeviceLifecycleTest` (`18/18` incl. `TST-CON-072.1`), `MyBTLEDeviceAddressAndSearchTest` (`14/14` incl. `TST-CON-072.2`), `BluetoothAdapterStateMonitorTest` (`2/2` incl. `TST-CON-072.3`), `BTLERadarDeviceTest` (`74/74` incl. `TST-CON-072.4`), `DeviceManagerSearchQueueTest` (`10/10`), `BLEReconnectRobustnessTest` (`19/19`), `BTLEHeartRateDeviceTest` (`20/20`), `BTLEMeasurementParsingTest` (`25/25`), `BTLERunSpeedDeviceTest` (`5/5`), `MyBTLEDeviceQueueTest` (`9/9`), `BleDisReconnectBackfillHelperTest` (`4/4`), `ArchitectureConformanceContractTest` (`15/15`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), plus `28` adjacent BLE/Polar suites (`com.atrainingtracker.banalservice.devices.bluetooth_le.*`).
- **Static Analysis & Build**:
  - `:app:detekt`: `0` issues.
  - `:app:pmdMain` & `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-11_01_Früh`: PASS (`0` new PMD violations across `MyBTLEDevice.java`, `BTLERadarDevice.java`, and `DeviceManager.java`; baseline counts unchanged).
  - `:app:compileDebugUnitTestKotlin`: `0` new compiler warnings on added test code.
  - `:app:assembleDebug`: `BUILD SUCCESSFUL`.
- **Live Emulator Smoke (`emulator-5554`)**:
  - Installed debug APK via `agent_emulator.py exec --ensure`, cold-launched `MainActivityWithNavigation` (`TotalTime=7970 ms`, `APP_PID=4033`, `CRASHES=NONE`).
  - Visually inspected `docs/engineering/walkthroughs/img/ATT-10425_emulator_smoke.png` via `read_file` (cockpit Start screen, sensor bar icons, `+ Pair Sensor`, `Start Tracking`, `Select Route`, and `Morning Check` rendered cleanly).
- **SWE.3 & Requirement Governance**:
  - Synced `docs/architecture/detailed_design/my_btle_device.md` (`v1.0.32`), `docs/architecture/detailed_design/banal_service.md` (`v1.0.32`), `docs/requirements.md`, and `docs/tests.md` (`verify_requirement_governance.py --sync-indexes` + `--check-req-quality`: `0` violations).
