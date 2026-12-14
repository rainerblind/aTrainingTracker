# Stage 5 Verification Walkthrough: ATT-10482 — Prevent ANTRunSpeedDevice from Unconditionally Registering and Recording Dead CALORIES = 0 Stream

**Ticket**: [ATT-10482](https://atrainingtracker.atlassian.net/browse/ATT-10482) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-SEN-045` (`.1`–`.3`, `[Verified]`) | **Tests**: `TST-SEN-045` (`.1`–`.3`, `[Verified]`) | **Gate 3**: `ATT-10540` (`PASS`)  
**Branch**: `feature/ATT-10482` | **Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-14  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10482/`](../test_evidence/tickets/ATT-10482/evidence_summary.json)

---

## 1. Implementation Summary
* **`app/src/main/java/com/atrainingtracker/banalservice/devices/ant_plus/ANTRunSpeedDevice.java`** (`174 -> 232 / 255` LoC budget; cap `1,500`):
  * Removed unconditional `mCaloriesSensor` instantiation and `addSensor(mCaloriesSensor)` from `addSensors()`, retaining all 6 core SDM sensors (`CADENCE`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `DISTANCE_m_LAP`, `STRIDES`) and `ATT-10477` `RawFootPodDistanceProvider` / `mDistanceLock` intact.
  * Added leaf lock `mCaloriesLock` guarding `mHasZeroCalorieBaseline`, `mCaloriesRegistrationAllowed` (enabled in `registerSensors()` after `super.registerSensors()` strictly when `!mIsCaloriesShutDown`), `mIsCaloriesShutDown`, and monotonic `mCaloriesLifecycleGen`.
  * Implemented `processCalorieMeasurement(long)` wired from `subscribeCalorieDataEvent`: drops negative/`> Integer.MAX_VALUE` and disconnected/post-shutdown packets; records `mHasZeroCalorieBaseline = true` on `cal == 0` without creating/registering a sensor; on first `cal > 0`, pre-seeds the unescaped local `MyIntegerAccumulatorSensor(this, SensorType.CALORIES, true)` (`0` listeners; lock-free resumed initial-value read) strictly before publishing `mCaloriesSensor` and calling `addAndRegisterSensor()` outside `mCaloriesLock`, with post-register `mCaloriesLifecycleGen` rollback on concurrent teardown.
  * Implemented symmetric `clearCaloriesSensor(boolean)` + `deactivateUnregisterAndRemoveCaloriesSensor()` + `synchronized (this)` `removeCaloriesSensorIfSame()` across `unregisterSensors()` and `shutDown()`, plus baseline reset in `onAccumulatorsReset()`, and `@VisibleForTesting onCalorieDataForTesting(long)`.
* **Untouched Parity & SWE.3 Sync**:
  * `BTLERunSpeedDevice.java` (`352` LoC), `MyDevice.java` (`326` LoC), `MySensorManager.java` (`852` LoC), `DeviceType.java` (`322` LoC), `ActivityType.java`, DB schemas, UI, and 9-locale strings strictly untouched (`0` diff; `N/A - 0 string changes`).
  * Updated SWE.3 living detailed design [`docs/architecture/detailed_design/banal_service.md`](../../architecture/detailed_design/banal_service.md) (`v1.0.41`).

---

## 2. Acceptance Criteria Verification Matrix
| AC | Requirement / Test | Verdict | Evidence |
| :--- | :--- | :---: | :--- |
| **AC-1** | `REQ-SEN-045.1` / `TST-SEN-045.1` | **MET** | `ANTRunSpeedDeviceTest`: connect + repeated `0`/negative/overflow callbacks via real PCC receiver never register `CALORIES` in `ANTRunSpeedDevice` or `MySensorManager` (`getAccumulatedSensorTypeSet()` excludes `CALORIES`), keep all 6 core SDM sensors active, and leave co-registered external `CALORIES` sources unmasked. |
| **AC-2** | `REQ-SEN-045.1`, `.2` / `TST-SEN-045.2` | **MET** | `ANTRunSpeedDeviceTest`: `0 -> 5 -> 12` registers with pre-seeded `5` immediately (zero transient `0` push) then `12`; pre-populated `100 -> 115` anchors cleanly (`0` -> `15`, zero `+100` jump); `PAUSED` suppresses increment (`respectPause = true`); `0 -> 3` counter reset re-anchors safely; `setInitialValue(CALORIES, 250)` rehydrates `257`. |
| **AC-3** | `REQ-SEN-045.3` / `TST-SEN-045.3` | **MET** | `ANTRunSpeedDeviceTest`: `unregisterSensors()` deactivates, unregisters, unbinds `ProxySensor`, removes `CALORIES`, drops late disconnected `cal > 0` & `0` packets, and prevents reconnect resurrection; `onAccumulatorsReset()` clears zero-baseline & resets active `CALORIES`; `shutDown()` blocks late callbacks; 80-iter concurrent callback/teardown stress passes NPE- & zombie-free. |

---

## 3. Tier 1 Targeted Verification Scope & Results
* **Non-UI Backend ANT+ Driver Scope**: No UI/Compose/Activity/Fragment/Manifest/resource/Service files modified; APK emulator deployment skipped per `stage5-verification` §2 & `Rule 3.3`.
* **Tier 1 Targeted Unit & Contract Execution** (`./gradlew :app:testDebugUnitTest --rerun --tests ... :app:detekt` — **52/52 PASS**, `0` failures, `0` errors, `0` skipped, `0` compiler warnings on `ANTRunSpeedDevice*`, `0` Detekt findings):
  * `ANTRunSpeedDeviceTest`: `7/7` PASS (`TST-SEN-045.1`–`.3`)
  * `BTLERunSpeedDeviceTest`: `5/5` PASS | `FootPodCalibratorTest`: `5/5` PASS | `DeviceTypeSensorMappingTest`: `5/5` PASS | `ActivityTypeTest`: `7/7` PASS
  * `BanalServiceOffMainDbTest#testDeviceManager_searchDispatchRunsDbOnDbExecutorAndStartSearchingOnMainExecutor_tstCon076_1`: `1/1` PASS *(note: 2 unrelated `BANALService.onDestroy()` tests in `BanalServiceOffMainDbTest` fail pre-existingly on `sprint/2026-12-14_01_Früh` via `BANALService.java:1151-1152` `FootPodCalibrationSessionCoordinator.getInstance(this)` NPE from `ATT-10477`, tracked separately as `ATT-10541`, out of scope for `ATT-10482`)*
  * `ArchitectureConformanceContractTest`: `16/16` PASS | `DetailedDesignParityContractTest`: `3/3` PASS | `InterfaceSignatureDriftContractTest`: `3/3` PASS
* **Governance & Static Baselines**: `verify_requirement_governance.py` (`PASS`), `check_static_analysis_baselines.py --require-pmd` (`PASS`), `auto_gate.py --ticket ATT-10482 --tier tier-a --reuse-junit-xmls --write-bundle` (**PASS**: `377/377` Android unit tests across `42` suites incl. `ANTRunSpeedDeviceTest 7/7` + `25/25` Python tests, `detekt_diff` `0` findings, all static/LoC/governance checks PASS; `1` unrelated `ATT-10477` `FootPodCalibrationSessionCoordinatorTest` same-commit flake logged to `flake_register.jsonl`; pre-existing isolated-JVM `BANALService.onDestroy()` NPE tracked separately as `ATT-10541`).
