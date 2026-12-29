# Stage 5: Verification Walkthrough — ATT-10422

**Ticket**: `ATT-10422` (`2 SP`, `Bug`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-11_02_Spät` (carried over from `2026-12-11_01_Früh`, rebased onto `sprint/2026-12-11_02_Spät`) | **Branch**: `feature/ATT-10422` | **Gate 3**: `ATT-10451` (`PASS`)  
**Requirements / Tests**: `REQ-CON-074` (`.1`–`.4`) `[Verified]` <-> `TST-CON-075` (`.1`–`.4`) `[Verified]`  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-11

---

## 1. Summary of Implemented Changes & LoC Budgets
| File | Action | LoC / Ceiling | Key Behavioral Changes |
| :--- | :---: | :---: | :--- |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/BleGattServiceValidator.kt` | New | `83 / 120` | Validates required primary GATT service + measurement characteristic across all 7 BLE `DeviceType`s (incl. Radar V1/V2); optional Battery/DIS never required; multi-service peripherals supported; `0` Detekt issues. |
| `app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/MyBTLEDevice.java` | Edit | `1,432 / 1,500` | Pre-Battery target-service & `GATT_SUCCESS` check in `onServicesDiscovered()` (preserving `ATT-10112` `SecurityException` & `BleGattTeardownCoordinator` guards) + `readNextCharacteristic()`; deferred `mHasConnectedInSession`, backoff reset, and `notifyStopSearching(true)` post-validation; guarded `R_discover` + TOCTOU-locked `mServiceDiscoveryTimeoutRunnable`; synchronous `rejectMismatchedOrFailedDiscovery()` with non-stranding independent `hadConnectedPreviously` backoff + `notifyStopSearching(false)` and `mRejectedMismatchGatt` late-disconnect suppression; `0` new PMD violations (`60 <= 62` baseline). |
| `docs/architecture/detailed_design/my_btle_device.md` | Sync | `v1.0.35` | Updated state machine, transition table, lock discipline (`mRejectedMismatchGatt`), LoC budgets (`1,432 / 1,500`), and `TST-CON-075` traceability alongside `ATT-10112` (`DetailedDesignParityContractTest 3/3`). |
| `docs/system/sysreq_live_tracking.md`, `system_software_traceability.md` | Sync | `v2.0.18` | Symmetric `SYSREQ-TRK-001` / `SYSREQ-TRK-002` <-> `REQ-CON-074` parity + `Rule 8.7` grounding of `BleGattServiceValidator.kt` (`SystemLiveTrackingRequirementsContractTest 5/5`). |

*(Unchanged monoliths: `BTLERadarDevice.java` `1,495/1,500`, `DeviceManager.java` `1,681/1,705`; `Localization Parity: N/A - 0 string changes`.)*

---

## 2. Verification & Evidence Bundle (`docs/engineering/test_evidence/tickets/ATT-10422/`)
* **Tier-1 Targeted & `auto_gate.py` Dependent Suites (`--rerun`, tested SHA `d325350a`)**: **`793 / 793 Android PASS`** across **`71` suites** + **`25 / 25 Python PASS`** across **`2` suites** (`0` failures, `0` errors, `0` skips; `133 / 133` across the 6 targeted BLE suites) + `:app:detekt` (`0` findings across `7` modified `.kt` files) + `:app:pmdMain` (`60 <= 62` baseline, `0` new violations):
  * `BleGattServiceValidatorTest` (`1/1`, `@Tst("TST-CON-075.1")`): all 7 BLE `DeviceType`s, V1/V2 Radar, legacy no-Battery/DIS, co-hosted multi-service CPS+CSC, and ATT RDR simulator mismatch.
  * `MyBTLEDeviceLifecycleTest` (`22/22`, `@Tst("TST-CON-075.2")`, `@Tst("TST-CON-075.4")`, plus preserved `ATT-10112` `TST-CON-073.1`/`.2`): Battery-only/Radar mismatch teardown (`0` Battery/sensors/`lastActive`/`configureServices`), late `STATE_DISCONNECTED` suppression, `GATT_FAILURE`, `discoverServices() == false`, discovery timeout, direct `readNextCharacteristic(gatt)`, `R_discover` guard, legacy HRM, and co-hosted multi-service CPS+CSC.
  * `BLEReconnectRobustnessTest` (`20/20`, `@Tst("TST-CON-075.3")`): deferred `STATE_CONNECTED` match, never-matched mismatch `notifyStopSearching(false)` + `0` reconnect, `mRejectedMismatchGatt` preservation across null-GATT `startSearching()`, and non-stranding `hadConnectedPreviously && wasSearching` + `!wasSearching` exponential backoff (`1s -> 2s -> 4s`).
  * Adjacent BLE/Polar & Governance Contracts: `MyBTLEDeviceAddressAndSearchTest` (`14/14`), `BluetoothAdapterStateMonitorTest` (`2/2`), `BTLERadarDeviceTest` (`74/74`), `ArchitectureConformanceContractTest` (`15/15`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), `SystemLiveTrackingRequirementsContractTest` (`5/5`), plus `61` adjacent BLE/Polar/Tracker/governance suites (`MeasuredNfrBenchmarkTest` deferred per `ATT-10404`).
* **Live `emulator-5554` Smoke (`Rule 7.6`, `Rule 9.3`)**: Installed `app-debug.apk` onto `emulator-5554` (physical `Pixel 10` untouched), cold-launched `com.atrainingtracker.debug/.MainActivityWithNavigation` (`7,682 ms`, `APP_PID=9958`, `CRASHES=NONE`), and visually inspected [`ATT-10422_emulator_smoke.png`](img/ATT-10422_emulator_smoke.png) via `read_file` (`Control`/`Start` screen clean, zero crash/clipping).
* **Machine Evidence Bundle (`ATT-9544`)**: [`docs/engineering/test_evidence/tickets/ATT-10422/`](../test_evidence/tickets/ATT-10422/evidence_summary.json) (`junit_summary.json`, `python_junit_summary.json`, `evidence_summary.json`, `manifest.json`, `screenshots/ATT-10422_emulator_smoke.png`).
* **Governance & Static Baselines**: `python3 tools/verify_requirement_governance.py` (`100% PASS`) & `python3 tools/check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-11_02_Spät` (`100% PASS`); `ANT-Android-SDKs` submodule mode `160000` intact.

---

## 3. Traceability Matrix
| Requirement | Test Spec | Verified `@Tst` Method | Status |
| :--- | :---: | :--- | :---: |
| `REQ-CON-074.1` | `TST-CON-075.1` | `BleGattServiceValidatorTest#allBleDeviceTypes_requirePrimaryServiceAndMeasurementChar_andAllowMultiServiceOrLegacyWithoutBattery_tstCon075_1` | Verified |
| `REQ-CON-074.2` | `TST-CON-075.2` | `MyBTLEDeviceLifecycleTest#missingTargetServiceOrFailedDiscovery_tearsDownGattWithoutBatterySensorsLastActiveOrLateReconnect_tstCon075_2` | Verified |
| `REQ-CON-074.3` | `TST-CON-075.3` | `BLEReconnectRobustnessTest#mismatchedTargetService_defersSessionMatchNotifiesSearchFailureAndPreventsReconnectStorm_tstCon075_3` | Verified |
| `REQ-CON-074.4` | `TST-CON-075.4` | `MyBTLEDeviceLifecycleTest#validTargetServiceAndMultiServicePeripherals_completeSearchMatchAndPreserveSubclassParity_tstCon075_4` | Verified |
