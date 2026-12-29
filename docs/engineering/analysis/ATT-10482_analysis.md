# Stage 1: Problem Domain & Root Cause Analysis — ATT-10482: Prevent ANTRunSpeedDevice from Unconditionally Registering and Recording Dead CALORIES = 0 Stream

**Ticket**: `ATT-10482` (`1 SP`, `Bug`, `severity-minor`, `tier-a`) | **Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-14_01_Früh` | **Branch**: `feature/ATT-10482` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-14

---

## 1. Problem Statement & Forensic Root Cause
During a 68-minute run with a Garmin ANT+ Foot Pod (`Run Pod 1`, `ANTRunSpeedDevice`, Workout `8486` / `2026-12-12_135458`), CSV exports and `WorkoutSummaries.db` recorded `CALORIES (Run Pod 1) = 0` and canonical `CALORIES = 0` across all `4,089` 1-Hz rows and persisted `CALORIES` in `AccumulatedSensors`, despite the foot pod never emitting non-zero calorie data.
* **Confirmed Root Cause (`ANTRunSpeedDevice.java:59, 78, 86, 123, 142-145`)**:
  1. `addSensors()` (`:78, :86`) unconditionally instantiates `mCaloriesSensor = new MyIntegerAccumulatorSensor(this, SensorType.CALORIES, true)` and calls `addSensor(mCaloriesSensor)`. Because `MyAccumulatorSensor`'s constructor (`MyAccumulatorSensor.java:164-199`) initializes `mInitialValue = 0`, `mValue = 0`, and `mActivated = true`, `MyANTDevice` transitioning to `TRACKING` (`registerSensors()`) immediately registers `mCaloriesSensor` into `MySensorManager` (`MySensorManager.java:421-483`), adding `SensorType.CALORIES` to `mAccumulatedSensorTypeSet` and exposing a live `ProxySensor(CALORIES)` returning `0`.
  2. `subscribeSpecificEvents()` (`:123`) wires `subscribeCalorieDataEvent((ts, flags, cal) -> mCaloriesSensor.accumulate((int) cal))` unconditionally even when `cal <= 0`.
  3. `TrackerService` (`TrackerService.java:648, 2476, 2843`) records every registered sensor in `getAccumulatedSensorTypeSet()` and writes `WorkoutSummaries.CALORIES = 0` and `4,089` zero-valued sample rows.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
Audited `ANTRunSpeedDevice.java` (`174` LoC), `BTLERunSpeedDevice.java` (`352` LoC), `ANTHeartRateDevice.java` (`409` LoC), `MyDevice.java` (`326` LoC), `MyANTDevice.java` (`494` LoC), `MyAccumulatorSensor.java` (`282` LoC), `MySensorManager.java` (`852` LoC), `DeviceType.java` (`322` LoC), `BANALService.java` (`1,439` LoC), and `TrackerService.java`:
1. **Sibling Counterpart Parity (`BTLERunSpeedDevice.java:104-117`)**: BLE Running Speed & Cadence (`0x1814` / `0x2A53`) carries no calorie field; `BTLERunSpeedDevice` only registers `CADENCE`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, and `DISTANCE_m_LAP`. `ANTRunSpeedDevice` is the **only** class in `banalservice/` instantiating `SensorType.CALORIES`.
2. **Thread-Safety, Lock Ordering & Post-Shutdown Zombie Guard (Blind Spot 1)**: ANT+ PCC `onNewCalorieData` callbacks execute on ANT+ plugin callback threads concurrently with `unregisterSensors()` / `shutDown()` on Main/state-change threads. A naive unsynchronized null-check (`ANTHeartRateDevice.java:301-305`) risks duplicate registration, NPE on concurrent teardown, or resurrecting a zombie `CALORIES` sensor after `shutDown()`. Solution: guard `mCaloriesSensor`, `mHasZeroCalorieBaseline`, and `mIsCaloriesShutDown` under a private leaf lock `mCaloriesLock`, performing `addAndRegisterSensor()`, `mMySensorManager.unregisterSensor()`, `removeSensor()`, and `accumulate()` strictly **outside** `mCaloriesLock` (avoiding lock-order inversions with `MyDevice`, `MySensorManager`, and `MyAccumulatorSensor.mNotificationLock`).
3. **Baseline Delta Accuracy & Workout Resume Parity (Blind Spot 2)**: `MyAccumulatorSensor.accumulate(abs)` anchors `mLastAbsoluteValue = abs` on its first call without incrementing. If a calorie-capable pod emits `0` first and then `5`, blindly discarding `0` would anchor at `5` and drop the initial `5 kcal`; conversely, if a pod starts mid-counter at `120`, anchoring at `120` prevents a phantom `+120 kcal` jump. Recording `mHasZeroCalorieBaseline = true` on `cal == 0` (without creating/registering `mCaloriesSensor`), then seeding `accumulate(0)` before `accumulate((int) cal)` ONLY when `mHasZeroCalorieBaseline` was observed, preserves exact deltas in both cases (`0 -> 5 => 5`, `120 -> 125 => 5`), while rejecting negative/`> Integer.MAX_VALUE` payloads. On crash-recovery/resume (`TrackerService.java:1904`), `BANALService.setInitialSensorValue(SensorType.CALORIES, state.calories)` stores the initial value in `MySensorManager.mInitialValues`, which `MyAccumulatorSensor`'s constructor (`:177-197`) reads automatically upon lazy instantiation.
4. **Disconnect (`unregisterSensors()`) & `onAccumulatorsReset()` Symmetry (Blind Spot 3)**: `MyDevice.unregisterSensors()` only invokes `mMySensorManager.unregisterSensors(getSensors())` when `mSensorsRegistered == true` and does not remove sensors from `mSensorMap`. Explicitly calling `deactivateSensor()`, `mMySensorManager.unregisterSensor(sensor)` (null-guarded), `removeSensor(SensorType.CALORIES)`, and resetting `mHasZeroCalorieBaseline = false` in `unregisterSensors()` (matching `ANTHeartRateDevice.java:374-381`), plus clearing `mHasZeroCalorieBaseline = false` in `onAccumulatorsReset()` and setting `mIsCaloriesShutDown = true` in `shutDown()`, guarantees zero leak and prevents resurrection on reconnect.
5. **Downstream Attribution & Compatibility**: `DeviceType.getDeviceTypeList(CALORIES) == {RUN_SPEED}` (`DeviceTypeSensorMappingTest`), `ActivityType.getSensorTypeArray()` (`ActivityTypeTest`), `BTLERunSpeedDevice`, `MySensorManager`, `TrackerService`, SQLite schemas, and historical workouts remain 100% unchanged and backwards-compatible.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-045` targeting `ANTRunSpeedDevice.java`, extending Rule 52 sensor-presence gating (`ATT-4368`, `docs/coding_standards.md` §1.8), `ANTHeartRateDevice` lazy `RR_INTERVAL` registration (`REQ-CON-027`), and `REQ-SEN-043.4` (`ATT-10471` observed-only session `AccumulatedSensors`).
2. **Historical Origin & Commit Trace**: Legacy `ANTRunSpeedDevice.addSensors()` pre-dates Rule 52; `ATT-10477` (`REQ-SEN-044`) recently added `mDistanceLock` incremental distance handling without altering `mCaloriesSensor`.
3. **Root Reason for Existing Formulation**: Early ANT+ SDM implementation eagerly instantiated all 7 `AntPlusStrideSdmPcc` fields in `addSensors()` assuming every SDM pod populated calories.
4. **Preservation of Core Invariants**: Preserves all 6 core SDM sensors (`CADENCE`, `SPEED_mps`, `PACE_spm`, `DISTANCE_m`, `DISTANCE_m_LAP`, `STRIDES`), `ATT-10477` `RawFootPodDistanceProvider` incremental distance + `mDistanceLock` semantics, `DeviceType.CALORIES -> {RUN_SPEED}`, `TrackerService` resume `setInitialSensorValue(CALORIES, ...)`, `BTLERunSpeedDevice` parity, and `0` DB/UI/string changes.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`1 SP`, `tier-a`, no split)**: Lazy Rule-52 `mCaloriesSensor` registration, thread-safe baseline/lifecycle teardown (`unregisterSensors`, `onAccumulatorsReset`, `shutDown`), and `@VisibleForTesting` hook in `ANTRunSpeedDevice.java`; dedicated `ANTRunSpeedDeviceTest.kt`; SWE.3 `banal_service.md` sync.
* **Out of Scope**: `BTLERunSpeedDevice.java` (already calorie-free), `MyDevice`/`MySensorManager`/`TrackerService` refactors, historical workout DB backfill, UI/string/DB migrations.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Reserves net-new `REQ-SEN-045` / `TST-SEN-045` in `docs/requirements/req_tracking_cockpit_part2.md` & `docs/tests/tst_tracking_cockpit_part1.md`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new Android permissions, hardware profiles, or external APIs; refines ANT+ Stride profile telemetry hygiene under existing `SYSREQ-TRK-001` & `SYSREQ-TRK-003`.
* **Affected Architecture Elements**: `ANTRunSpeedDevice.java` (`174 -> <= 230 / 1,500` LoC), SWE.3 `docs/architecture/detailed_design/banal_service.md` (`REQ-PRO-114`); `BTLERunSpeedDevice.java` (`352`), `MyDevice.java` (`326`), `MySensorManager.java` (`852`), `DeviceType.java` (`322`) strictly untouched.
* **Verification Impact & Test Surface**: New `ANTRunSpeedDeviceTest.kt` (Robolectric + real `MySensorManager`), existing `FootPodCalibratorTest.kt`, `DeviceTypeSensorMappingTest.kt`, `ActivityTypeTest.kt`, `BanalServiceOffMainDbTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a` ANT+ sensor driver)** — concurrency between ANT+ IPC callbacks and disconnect/`shutDown()` teardown plus accumulator baseline/resume parity. Mitigated by leaf `mCaloriesLock` (outside-lock registration/unregistration/accumulation), `mIsCaloriesShutDown` guard, Robolectric end-to-end `MySensorManager` tests, and mandatory Gate 3 sign-off before any `app/src/` edits.
