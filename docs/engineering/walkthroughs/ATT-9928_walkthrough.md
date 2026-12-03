# Stage 5: Verification & Walkthrough — ATT-9928: Per-Device Discovery GATT Release & Resilient BLE Auto-Pair Handoff

**Ticket**: `ATT-9928` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-5908` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-03_02_Spät` (Sprint 505) | **Branch**: `feature/ATT-9928` (base `4a921e35`) | **Gate 3**: `ATT-10027` (`Erledigt`)  
**Traceability**: `REQ-CON-068` (`.1`–`.4`) <-> `TST-CON-068` (`.1`–`.4`) | **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-9928/`  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-03

---

## 1. Delivered Changes & LoC Compliance
| File | Action | Final LoC / Cap | Summary |
| :--- | :---: | :---: | :--- |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/search_new/BTSearchForNewDevicesEngine.java` | Edit | `828 / 840` (max `1,500`) | Added `mSessionGeneration`, `mHandledAddresses`, `mMatchedCscDevices`, `mBikePowerFeatureMap`, leaf `synchronized (this)` map guards with outside-lock callback snapshots in `newDeviceFound()`, DRY `connectDiscoveryGattAsync()` + `closeGattSafely()` (`try { disconnect(); } finally { close(); }`) + atomic `releaseDiscoveryGatt(address, expectedGatt)` strictly gating `newDeviceFound()`, deferred CSC/Power queue-drain handoff, `mBTGatts.get(addr) == gatt` identity guards across `onConnectionStateChange`/`onServicesDiscovered`/`onCharacteristicRead`/`readNextCharacteristic`/`closeNonMatchingConnectedProbe`, and failed-probe recovery |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/DeviceManager.java` | Edit | `1,657 / 1,665` (max `1,708`) | Replaced hardcoded `1` with `Math.max(1, TrainingApplication.getNumberOfSearchTries())` + `synchronized (mSearchQueue)` start in `pairingChanged(id, true)`; added `LinkedHashSet<Long>` snapshot + `requeueStrandedNewlyFoundDevices()` safety net in `stopSearchForNewRemoteDevices()` (active/queued/streaming/unpaired skip, outside-lock `createRemoteDevice()`, Free-tier clamping, mid-search -> idle TOCTOU re-check, `!mIsShutDown` & `!= TRACKING` guards) |
| `app/src/main/java/com/atrainingtracker/banalservice/BANALService.java` | Edit | `1,194 / 1,194` (max `1,500`) | Removed redundant pre-shutdown `deviceManager.stopSearchForNewRemoteDevices()` in `onDestroy()` before `deviceManager.shutDown()` (`mIsShutDown = true` set first at `DeviceManager.java:750`) |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/MyBTLEDevice.java` | Untouched | `1,498 / 1,498` | `0` diff — existing `startScanAssistance` + `TRANSPORT_LE` connects cleanly on first post-teardown advertisement |
| `docs/architecture/detailed_design/banal_service.md` | Edit (`v1.0.22`) | — | Synced `BTSearchForNewDevicesEngine` (`828` LoC), `DeviceManager.stopSearchForNewRemoteDevices()`, `BANALService.onDestroy()`, LoC ceilings, and §5 `TST-CON-068` traceability (`REQ-PRO-114`) |

---

## 2. Verification Summary & Test Evidence (`101/101` Targeted Unit/Contract PASS)
| Test Suite | Result | Verified Coverage (`TST-CON-068`) |
| :--- | :---: | :--- |
| `BTSearchForNewDevicesEngineTest` | **24/24 PASS** | `TST-CON-068.1` (`testPerDeviceDiscoveryGattRelease_strictlyBeforeOnNewDeviceFound_acrossAllBleTypes_TST_CON_068_1`): strict `disconnect() -> close() -> onNewDeviceFound()` across `BIKE_SPEED` (deferred CSC + Battery/DIS), `BIKE_POWER` (deferred + `putBikePowerSensorFlags`), `BIKE_RADAR` (matching & missing-service `0`-callback close), `HRM` (Polar PMD/PFTP `getService()` strictly before close), `RUN_SPEED` (`disconnect()` exception `finally { close(); }`), mismatched CSC close; `TST-CON-068.2` (`testMultiSensorScanContinuity_sessionGenerationAndProbeRecovery_TST_CON_068_2`): 2-sensor scan continuity (`isScanning() == true`), `mHandledAddresses` re-probe suppression, duplicate rapid scan dedup, GATT 133 recovery, stale `onConnectionStateChange` & delayed `onCharacteristicRead(staleGatt)` rejection, concurrent `resetTrackingState()` / next-session GATT zombie-callback immunity, `mSessionGeneration` guards, Gate 3 watchpoint on `probeAlreadyConnectedGattDevices()` |
| `DeviceManagerDiscoveryTest` | **9/9 PASS** | `TST-CON-068.3` (`testAutoPairRetryBudgetAndPostDiscoverySafetyNet_TST_CON_068_3`): `getNumberOfSearchTries()` (`3`), engine-stop-before-`startSearchForPairedDevices()` ordering, `LinkedHashSet` dedup, active/queued/streaming/unpaired skip, Free-tier clamping, mid-search stranded recreation/re-enqueue without duplicate queue entry, mid-search -> idle TOCTOU start; `TST-CON-068.4` (`testStopSearchForNewRemoteDevices_trackingModeAndShutDownSuppressRecovery_TST_CON_068_4`) |
| `BANALServiceLifecycleTest` | **4/4 PASS** | `TST-CON-068.4` (`serviceLifecycle_onDestroy_withNewlyFoundDisconnectedPairedDevice_doesNotTriggerPairedSearch_TST_CON_068_4`): `BANALService.onDestroy()` launches `0` paired searches |
| `DeviceManagerSearchQueueTest`, `DeviceManagerQuotaClampingTest`, `DeviceManagerTeardownTest` | **17/17 PASS** | Regression parity across search queue, Free-tier quota, and Polar Live-IMU teardown |
| `MyBTLEDeviceLifecycleTest`, `MyBTLEDeviceAddressAndSearchTest` | **27/27 PASS** | Regression parity across BLE GATT lifecycle, Random Static MAC & scan-assist |
| `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest` | **20/20 PASS** | Monolith LoC ratchets, SWE.3 `banal_service.md` symbol/test parity, and ABI stability (`IBTSearchForNewDevicesEngineInterface` unchanged) |

* **Static Analysis**: `:app:pmdMain` reported **0** violations in `BTSearchForNewDevicesEngine.java`, `DeviceManager.java`, and `BANALService.java`; **0** new compiler warnings; `Localization Parity: N/A - 0 string edits`.
* **Live `emulator-5554` Smoke Verification**: Installed `app/build/outputs/apk/debug/app-debug.apk` cleanly (`Performing Streamed Install: Success`), cold-launched `MainActivityWithNavigation` (`APP_PID=8490`, `TotalTime=8291 ms`), verified `0` crashes/exceptions/ANRs (`CRASH_CHECK_LEN=0`), and visually inspected live screenshot via `read_file`.
* **Machine Evidence Bundle & Governance**: Verified via `tools/auto_gate.py --ticket ATT-9928 --tier tier-a --base-ref sprint/2026-12-03_02_Spät --reuse-junit-xmls --write-bundle --advance-jira --as agent1` (`docs/engineering/test_evidence/tickets/ATT-9928/`) and `python3 tools/verify_requirement_governance.py` (`exit 0`).

---

## 3. Acceptance Criteria Sign-Off (`ATT-9928`)
* **AC1 (Immediate Live Telemetry on BLE Auto-Pair)**: PASS — Discovery GATT disconnected & closed strictly before `onNewDeviceFound()` across all BLE device types (`TST-CON-068.1`).
* **AC2 (Multi-Sensor Discovery Continuity)**: PASS — Active scan continues across `>= 2` BLE sensors while `mHandledAddresses` prevents re-probing already-handled peripherals (`TST-CON-068.2`).
* **AC3 (Retry Resilience & Post-Discovery Safety Net)**: PASS — `pairingChanged()` uses `Math.max(1, getNumberOfSearchTries())` and `stopSearchForNewRemoteDevices()` recovers stranded paired sensors both when idle and mid-search (`TST-CON-068.3`).
* **AC4 (Active Workout & Service Teardown Isolation)**: PASS — `TrackingMode.TRACKING`, `DeviceManager.shutDown()`, and `BANALService.onDestroy()` suppress all recovery searches (`TST-CON-068.4`).

---

## 4. Stage 6 Bounce 1/5 Heal Summary
* **Stale GATT Identity & Atomic Release (`BTSearchForNewDevicesEngine.java`, `828/840` LoC)**: Added `mBTGatts.get(address) == gatt` guard at entry of `onCharacteristicRead()`, atomic `boolean releaseDiscoveryGatt(address, expectedGatt)` strictly gating `newDeviceFound(address)` in `readNextCharacteristic()`'s empty-queue branch (eliminating zombie callbacks / next-session GATT clobber on concurrent `resetTrackingState()`), and `mBTGatts.get(address) == expectedGatt` guard in `closeNonMatchingConnectedProbe()`.
* **Spec/Test Parity (`BTSearchForNewDevicesEngineTest.kt`)**: Added explicit assertions for `BIKE_RADAR` (matching & missing-service), `HRM` Polar PMD/PFTP pre-close evaluation, delayed `onCharacteristicRead(staleGatt)`, and concurrent `resetTrackingState()` + next-session GATT protection; updated `testOnServicesDiscovered_hrm_persistsDisModelSerialAndPolarServiceUuids` to keep `mockSerialChar` queued during sequential reads; synced `banal_service.md` (`v1.0.22`) and refreshed SHA-256 evidence bundle.
