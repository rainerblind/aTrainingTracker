# Stage 3: Implementation Plan - ATT-10322: Preserve BLE Wheel Distance Accumulation Across Mid-Workout GATT Disconnects

**Ticket**: `ATT-10322` (`2 SP`, `Bug`, `tier-a`, `severity-major`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-08_01_Früh` | **Branch**: `feature/ATT-10322` (base `be313d38`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-08  
**Requirement Mapping**: `REQ-SEN-042` (`REQ-SEN-042.1`–`.4`) | **Test Mapping**: `TST-SEN-042` (`TST-SEN-042.1`–`.4`)

---

## 1. Architecture, API Design, Concurrency & LoC Budgets (`SWE.2` / `SWE.3`)
* **Decoupled Incremental Wheel Distance (`CscRevolutionTracker` -> `BTLEBikeDevice.applyWheelSample`)**:
  * Add `IGNORED_OUT_OF_RANGE` to `CscRevolutionTracker.WheelStatus`; extend `WheelUpdate` (preserving all existing defaults/order for ABI compatibility) with `val deltaDistanceMeters: Double = 0.0` and `val timeDiff: Long = 0L`.
  * Add companion bounds: `MAX_PLAUSIBLE_WHEEL_SPEED_MPS = 70.0` (`252 km/h`) and `MAX_PLAUSIBLE_WHEEL_REV_DIFF = 10_000L` (blocks `UINT32` battery-pull rollbacks `444 -> 0` / `1 -> 0` even when `calibrationFactor == 0.0`, while preserving legitimate `UINT32` wraps `0xFFFFFFFE -> 2` and `<= 64 s` sprints).
  * In `CscRevolutionTracker.processWheel(...)`: when `timeDiff > 0L`, compute `revDiff = (maskedRevs - lastWheelRevolutions) and UINT32_MASK`, `deltaDistanceMeters = calibrationFactor * revDiff`, and `speedMps = deltaDistanceMeters * wheelTimeResolution / timeDiff`. If `revDiff > MAX_PLAUSIBLE_WHEEL_REV_DIFF || !deltaDistanceMeters.isFinite() || deltaDistanceMeters < 0.0 || !speedMps.isFinite() || speedMps < 0.0 || speedMps > MAX_PLAUSIBLE_WHEEL_SPEED_MPS`, re-anchor `initWheelRevolutions = maskedRevs` and return `WheelUpdate(status = WheelStatus.IGNORED_OUT_OF_RANGE, speedMps = speedMps, deltaDistanceMeters = 0.0, revDiff = revDiff, timeDiff = timeDiff)` (still updating `lastWheelRevolutions`, `lastWheelEventTime`, `lastWheelRevolutionsValid = true` unconditionally). Otherwise return `WheelStatus.COMPUTED` with both `distanceMeters` and `deltaDistanceMeters` + `timeDiff`.
  * In `BTLEBikeDevice.applyWheelSample(...)` (shared by `BTLEBikeSpeedDevice`, `BTLEBikeSpeedAndCadenceDevice`, and `BTLEBikePowerDevice` — zero island code, `Rule 81`): on `COMPUTED`, guard `Double.isFinite(deltaDistanceMeters) && deltaDistanceMeters >= 0.0` and call `distanceSensor.increment(deltaDistanceMeters)` and `lapDistanceSensor.increment(deltaDistanceMeters)` (preserving `0.0` ticks when `revDiff == 0` for `WheelDistanceSynchronizer` freshness) instead of `accumulate(update.getDistanceMeters())`. On `IGNORED_OUT_OF_RANGE`, log `Log.w(tag, ...)` and emit zero updates to speed/pace/distance/lapDistance/`notifyWheelRevolutions`.
* **Concurrency, Dispatcher Ownership & Performance**:
  * `MyBTLEDevice` dispatches `measurementCharacteristicUpdate()` on Main Looper `mHandler`, whereas `onConnectionStateChange(STATE_DISCONNECTED)` invokes `unregisterSensors()` -> `mCscRevolutionTracker.reset()` on the BLE Binder thread. Annotate `processWheel()`, `processCrank()`, and `reset()` in `CscRevolutionTracker.kt` with `@Synchronized` (strictly leaf-only monitor, zero external callbacks, ~5 ns uncontended) so disconnect reset and queued notifications never race.
  * `MyAccumulatorSensor.increment()` executes under its own `synchronized (this)` and notifies `mSensorListeners` (`MySensorManager` -> `ItpmsLocationBridge`/`AttFusedHorizontalController`) strictly outside the lock; zero main-thread/1-Hz overhead and zero new allocations beyond `WheelUpdate`.
* **Failure, Rollback & Living SWE.3 Docs (`REQ-PRO-114`)**: Non-finite/out-of-range packets fail closed (`IGNORED_OUT_OF_RANGE`, re-anchored cleanly for the next packet); zero DB/schema edits; rollback is a 2-file revert. Update `docs/architecture/detailed_design/my_btle_device.md` (`REQ-SEN-042` trace + §4.3/§5 notes).

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `com/atrainingtracker/banalservice/devices/bluetooth_le/CscRevolutionTracker.kt` | 209 | <= 260 | Add `WheelStatus.IGNORED_OUT_OF_RANGE`, `WheelUpdate.deltaDistanceMeters` & `timeDiff`, `MAX_PLAUSIBLE_WHEEL_SPEED_MPS`/`MAX_PLAUSIBLE_WHEEL_REV_DIFF` guard with `initWheelRevolutions` re-anchor, leaf `@Synchronized` |
| `com/atrainingtracker/banalservice/devices/bluetooth_le/BTLEBikeDevice.java` | 259 | <= 275 | Switch `applyWheelSample()` distance/lapDistance updates from `accumulate()` to `increment(deltaDistanceMeters)` + handle `IGNORED_OUT_OF_RANGE` |

---

## 2. UI Consistency, Sibling Parity & Upgrade-Path Behaviour (§5.6)
* **UI Consistency**: `N/A` — zero UI/Compose/resource edits (`Localization Parity: N/A`).
* **Sibling & Upgrade-Path Parity**: `BTLEBikeSpeedDevice`, `BTLEBikeSpeedAndCadenceDevice`, and `BTLEBikePowerDevice` all receive the fix via shared `applyWheelSample()`. `BTLEBikePowerDevice.java` (`425` LoC), `MyAccumulatorSensor.java` (`235` LoC), `MyBTLEDevice.java` (`1,498` LoC), `BTLERunSpeedDevice.java`, and ANT+ drivers stay untouched. Existing cyclists experience zero negative-increment drops on reconnect, workout start, or `newLap()` with no data migration.

---

## 3. System Invariants & Preserved Contracts
1. `BTLEBikeDevice.unregisterSensors()` & `BTLEBikePowerDevice.unregisterSensors()` retain `mCscRevolutionTracker.reset()` (`REQ-CON-024.4`, `REQ-SET-124.3`).
2. `1024 Hz` CSC / `2048 Hz` CPS wheel resolutions, `crankTimeResolution = 1024`, `MAX_IDENTICAL = 4`, crank `0.0..250.0 rpm`, `revDiff == 0` null pace, `UINT16` timer rollover, `UINT32` wheel wrap, `BTLEBikeDevice`-only `notifyWheelRevolutions`, `BTLEBikeCadenceDevice` null-sensor safety, and `MyAccumulatorSensor` `mRespectPause` / silent `deactivateSensor()` remain 100% intact.
3. **Strict Code Lock (`Rule 4.1`)**: Zero `app/src/main/` edits in Stages 1–3; Stage 4 begins strictly after `check-gate <GATE3_KEY>` exits `0`.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Verification (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate <GATE3_KEY>` and confirm `GATE_PASSED` (`exit 0`) before editing any `app/src/` file.
* **Step 1 — `CscRevolutionTracker.kt` (`REQ-SEN-042.1`, `.3`)**: Add `WheelStatus.IGNORED_OUT_OF_RANGE`, `deltaDistanceMeters` + `timeDiff` fields on `WheelUpdate`, `MAX_PLAUSIBLE_WHEEL_SPEED_MPS = 70.0` & `MAX_PLAUSIBLE_WHEEL_REV_DIFF = 10_000L` plausibility guard with `initWheelRevolutions = maskedRevs` re-anchoring, and leaf `@Synchronized` on `processWheel`/`processCrank`/`reset`.
* **Step 2 — `BTLEBikeDevice.java` (`REQ-SEN-042.1`, `.2`, `.3`, `.4`)**: Switch `applyWheelSample()` to `distanceSensor.increment(deltaDistanceMeters)` & `lapDistanceSensor.increment(deltaDistanceMeters)` (finite `>= 0.0` guard), and add `case IGNORED_OUT_OF_RANGE:` warning branch skipping sensor & `notifyWheelRevolutions` updates.
* **Step 3 — Unit Tests & `@Tst` Linkage (`TST-SEN-042.1`–`.4`)**:
  * `CscRevolutionTrackerTest.kt`: add `@Tst("TST-SEN-042.2")` tests for `deltaDistanceMeters`, `> 70.0 m/s` rejection vs `70.0 m/s` boundary, mid-connection battery-pull rollback (`444 -> 0`, `1 -> 0`, `calibrationFactor = 0.0`) re-anchoring & next-packet recovery, `UINT32` wrap (`0xFFFFFFFE -> 2`), `revDiff == 0` (`delta = 0.0`, `pace = null`), and non-finite/negative `calibrationFactor` rejection.
  * `BTLEMeasurementParsingTest.kt`: update lines 796/839 (`2.096 * 2 -> 2.096 * 3` for zero dropped initial packet) and add `@Tst("TST-SEN-042.1")`–`@Tst("TST-SEN-042.3")` tests covering `BTLEBikeSpeedDevice`, `BTLEBikeSpeedAndCadenceDevice`, and `BTLEBikePowerDevice` mid-workout disconnect/reconnect (`948.384 -> 954.792 m`, `verify(exactly = 0) { Log.w("MyAccumulatorSensor", any<String>()) }`, `mLapDistanceSensor` parity), `> 64 s`/`> 32 s` aliased timer rollover reconnect, battery-pull reset to `0` (both across disconnect and mid-connection without `notifyWheelRevolutions`), paused/not-tracking (`6.408 m` post-reconnect) & auto-paused gating, and `newLap()` before/after disconnect.
  * Run locked incremental Gradle (`Rule 7.5`, never `--rerun-tasks`):
    `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.CscRevolutionTrackerTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEMeasurementParsingTest" --tests "com.atrainingtracker.banalservice.sensor.MyAccumulatorSensorTest" --tests "com.atrainingtracker.banalservice.sensor.AccumulatorTest" --tests "com.atrainingtracker.trainingtracker.integration.HardwareHalIngestionIntegrationTest" --tests "*ArchitectureConformanceContractTest" --tests "*InterfaceSignatureDriftContractTest" --tests "*DetailedDesignParityContractTest" :app:detekt :app:assembleDebug`
* **Step 4 — Living SWE.3 Doc, Evidence Bundle & Stage 5**: Update `docs/architecture/detailed_design/my_btle_device.md`, run `tools/auto_gate.py --ticket ATT-10322 --tier tier-a --write-bundle --advance-jira`, promote `REQ-SEN-042`/`TST-SEN-042` to `[Verified]`, sync indexes, and author `docs/engineering/walkthroughs/ATT-10322_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-SEN-042.1` | Steps 1, 2 | `CscRevolutionTracker.kt`, `BTLEBikeDevice.java` | `TST-SEN-042.1` | `BTLEMeasurementParsingTest` |
| `REQ-SEN-042.2` | Step 2 | `BTLEBikeDevice.java`, `BTLEBikePowerDevice.java` | `TST-SEN-042.2` | `CscRevolutionTrackerTest`, `BTLEMeasurementParsingTest` |
| `REQ-SEN-042.3` | Steps 1, 2 | `CscRevolutionTracker.kt`, `BTLEBikeDevice.java` | `TST-SEN-042.2` | `CscRevolutionTrackerTest`, `BTLEMeasurementParsingTest` |
| `REQ-SEN-042.4` | Steps 2, 3, 4 | `BTLEBikeDevice.java`, `my_btle_device.md`, Living Docs | `TST-SEN-042.3`, `TST-SEN-042.4` | `BTLEMeasurementParsingTest`, `MyAccumulatorSensorTest`, `AccumulatorTest`, `HardwareHalIngestionIntegrationTest`, Governance Contracts |
