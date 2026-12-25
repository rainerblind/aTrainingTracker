# Stage 3: Implementation Plan — ATT-10888: Short-Window Hysteresis Rolling-Terrain Ascent/Descent & Asymmetric `[-8000, +3000] m/h` VAM Bounds

**Ticket**: `ATT-10888` (`3 SP`, `Bug`, `tier-a`, `severity-major`) | **Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-24_03_Nacht` | **Requirements**: `REQ-FIL-102` (refining `REQ-FIL-012`, `REQ-FIL-021`, `REQ-FIL-092`) | **Test Specs**: `TST-FIL-102` (updating `TST-FIL-004`, `TST-FIL-021`, `TST-FIL-092`)  
**Branch**: `feature/ATT-10888` | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-24

---

## 1. Architectural Design, File Signatures & Target LoC Budgets (`REQ-PRO-129.2`)
Zero net-new production classes, zero DB schema changes, zero Repository `*DatabaseManager` exposure, and zero UI/string edits (`UI Consistency`: N/A; `Localization Parity`: `N/A - 0 string changes`). `KinematicAltitudeSlopeEkf.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt`, `BarometricAltitudeFilter.kt`, and `VehicleDrivingDetector.kt` remain untouched.

| Target File | Current LoC | Target LoC Budget | Exact Planned API & Mathematical Changes |
| :--- | :---: | :---: | :--- |
| `SensorType.java` | `656` | `<= 665` (`/ 1,500`) | Add canonical Single-Source-of-Truth constants `public static final double MIN_VERTICAL_SPEED_MPH = -8000.0;` and `public static final double MAX_VERTICAL_SPEED_MPH = 3000.0;`. Update `VERTICAL_SPEED` Javadoc (`L383`) from `[-3000, 3000]` to `[-8000, 3000]` retaining `ATT-8577` + adding `ATT-10888`. |
| `VerticalSpeedAndSlopeDevice.java` | `817` | `<= 810` (`/ 1,500`) | Remove 300 s `cAltitudeSuperFilter`, `mLastSlewSuperAltitude`, and `mPendingSuperGlitchAltitude` (removing `createFilter`/`shiftFilter`/`reseedFilter`/`getFilteredSensorData` calls for `cAltitudeSuperFilter`; prevents `FilterManager` `hashKey` collision & double-shift). Add `public static final double ASCENT_DESCENT_HYSTERESIS_METERS = 2.5;` (setting `STATIONARY_ASCENT_DESCENT_HYSTERESIS_METERS = ASCENT_DESCENT_HYSTERESIS_METERS` for API compat), `private int mAscentDescentTrend = 0;`, and `private boolean mWasStationary = false;`. Feed `updateAscentAndDescent(mLastHistoryAltitude, speed_mps, minSpeed)` from the single slew-guarded `21 s` `cAltitudeFilter` output (`mLastHistoryAltitude`, skipped when `rejectedSingleSampleSpike` is true) with `2.5 m` peak-tracking hysteresis and moving-to-stationary trend reset (`if (isStationary && !mWasStationary) mAscentDescentTrend = 0;`). Clamp `calculateVam()` (`L367`) to `[SensorType.MIN_VERTICAL_SPEED_MPH, SensorType.MAX_VERTICAL_SPEED_MPH]`. Preserve `@VisibleForTesting` `getLastAltitudeSuperFiltered()`/`setLastAltitudeSuperFiltered()` backed by the hysteresis anchor (with setter resetting `mAscentDescentTrend = 0`). |
| `AttFusedVerticalController.kt` | `654` | `<= 658` (`/ 1,500`) | Import `SensorType`; replace `private const val MAX_VAM_MPH = 3000.0` (`L90`) and `L629` symmetric clamp with `ekf.getVamMph(speedMps).coerceIn(SensorType.MIN_VERTICAL_SPEED_MPH, SensorType.MAX_VERTICAL_SPEED_MPH)` (zero Detekt `MagicNumber`, preserves `@Synchronized` leaf lock). |
| `ErtsPostWorkoutRecomputer.kt` | `1,489` | `<= 1,490` (`/ 1,492`) | Replace `L1071` `.coerceIn(-3000.0, 3000.0)` with `.coerceIn(SensorType.MIN_VERTICAL_SPEED_MPH, SensorType.MAX_VERTICAL_SPEED_MPH)` (`SensorType` already imported $\rightarrow$ **`+0` net LoC**, strictly below `1,492` SWE.3 ceiling and `1,500` `ArchitectureConformanceContractTest` limit; zero Detekt/PMD delta). |
| `docs/architecture/sensor_units.md` & `fusion_ekf.md` | N/A | Living SWE.3 (`REQ-PRO-114`) | Update `sensor_units.md` (`L68, L95`, `v1.0.4 -> v1.0.5`) to `[-8000, 3000] m/h` (retaining `ATT-8577` token + `ATT-10888` + `AttFusedVerticalController.kt`); update `fusion_ekf.md` (`AttFusedVerticalController.calculateMetrics` asymmetric `[-8000, +3000] m/h`, `ErtsPostWorkoutRecomputer.kt` `1,489 / 1,492`, `REQ-FIL-102`/`TST-FIL-102`, `DetailedDesignParityContractTest`). |

---

## 2. Mathematical & Lifecycle Invariants (Pause / Resume / Reset / Calibration)
1. **Peak-Tracking Schmitt Hysteresis (`21 s` `cAltitudeFilter`, `H = 2.5 m`)**:
   * `trend == 0`: `delta >= H -> ascent += delta, anchor = alt, trend = +1`; `delta <= -H -> descent += -delta, anchor = alt, trend = -1`.
   * `trend == +1`: `delta > 0 -> ascent += delta, anchor = alt`; `delta <= -H -> descent += -delta, anchor = alt, trend = -1`.
   * `trend == -1`: `delta < 0 -> descent += -delta, anchor = alt`; `delta >= H -> ascent += delta, anchor = alt, trend = +1`.
   * Moving $\rightarrow$ stationary edge (`isStationary && !mWasStationary`): resets `trend = 0` so post-climb traffic-light pocket squeezes (`+18 m` slew-clamped to `+1.2 m < 2.5 m`) book `0.0 m`, while sustained slow indoor stairs (`+0.3 m/s` x `21 s`) trigger `trend = +1` at `+2.7 m` and book exact `6.30 m`. On 1–4 min rolling hills (`385 m`), attenuation drops from `-42%..-72%` (`300 s`) to `-0.8%` smooth / `-8.6%` worst-case sawtooth (`±15%` AC1).
2. **Pause / Resume / Reset / Source-Switch / Calibration Parity**:
   * `onAccumulatorsReset()`: clears `mLastAltitudeSuperFiltered = null`, `mAscentDescentTrend = 0`, `mWasStationary = false`, `mLastHistoryAltitude = null`, `mPendingGlitchAltitude = null`, ring buffer.
   * `resetOnPauseResumeLocked()`: clears `mLastAltitudeSuperFiltered = null`, `mAscentDescentTrend = 0`, `mWasStationary = false`, reseeds `cAltitudeFilter` (`21 s`) to `rawAlt` and `cSpeedFilter` to `null`, arms `POST_PAUSE_MIN_MOVING_SAMPLES = 5`, emits `0%` / `0 m/h`.
   * `reseedAltitudeFilters(rawAlt)`: reseeds `cAltitudeFilter` (`21 s`), sets `mLastAltitudeSuperFiltered = rawAlt`, `mAscentDescentTrend = 0`, clears `mLastHistoryAltitude`/`mPendingGlitchAltitude`, refills `mAltitudeHistory[]`.
   * `mAltitudeCorrectionReceiver.onReceive()`: shifts `mLastAltitudeSuperFiltered`, `mLastAltitude`, `mLastHistoryAltitude`, `mPendingGlitchAltitude`, `mAltitudeHistory[]`, and `cAltitudeFilter` uniformly by `delta` while **preserving** `mAscentDescentTrend` (`alt - anchor` is shift-invariant).

---

## 3. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants & Reachability (`Rule 81`)**: All 3 VAM consumers (`VerticalSpeedAndSlopeDevice`, `AttFusedVerticalController`, `ErtsPostWorkoutRecomputer`) reference `SensorType.MIN_VERTICAL_SPEED_MPH`/`MAX_VERTICAL_SPEED_MPH` directly (zero duplicated literals, zero island helpers); `REQ-FIL-012` deadbands (`> 20 m`, `< 150`/`35 m/h`), `REQ-FIL-092` pause/spike guards, ERTS raw-column immutability, UI, strings, and DB schemas stay intact.
* **Concurrency & Dispatcher Ownership**: `VerticalSpeedAndSlopeDevice` mutates all fields strictly under `synchronized (VerticalSpeedAndSlopeDevice.this)` (`VerticalSpeedAndSlope-1Hz` daemon scheduler + broadcast receivers); `AttFusedVerticalController` mutates strictly under leaf `@Synchronized` preserving `REQ-FIL-064.2` 3-level hierarchy; `ErtsPostWorkoutRecomputer` executes strictly on `Dispatchers.IO` (`0` Main-Thread I/O).
* **Failure, Non-Finite & Rollback Behavior**: `Double.isFinite` guards preserved before slew/hysteresis/VAM/SQLite binding (`NaN`/`null` $\rightarrow$ SQLite `NULL` in ERTS, early return in `VerticalSpeedAndSlopeDevice`); isolated `feature/ATT-10888` supports clean single-commit `git revert`.
* **Explicit Test Contract & `@Tst` Linkage**: Maps `REQ-FIL-102.1`–`.3` + updated `REQ-FIL-012`/`021`/`092` 1:1 to `5` `@Tst("TST-FIL-102.*")` methods across `VerticalSpeedAndSlopeDeviceTest`, `AttFusedDeviceTest`, `ErtsPostWorkoutRecomputerTest`, and `SensorTypeUnitsContractTest`.

---

## 4. Atomic Stage 4 Implementation Sequence (Deferred Until Gate 3 `PASS` — Rule 4.1)
1. **Step 0 (`Rule 4.1` Gate Check)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm exit `0` (`GATE_PASSED`) before modifying any file in `app/src/`.
2. **Step 1 (`REQ-FIL-102.2`–`.3` — Canonical Bounds & Unit Dictionary)**: Add `MIN_VERTICAL_SPEED_MPH = -8000.0` / `MAX_VERTICAL_SPEED_MPH = 3000.0` + Javadoc update in `SensorType.java` (`<= 665` LoC); sync `docs/architecture/sensor_units.md`; add `@Tst("TST-FIL-102.3")` in `SensorTypeUnitsContractTest.kt`.
3. **Step 2 (`REQ-FIL-102.1`–`.2` — `VerticalSpeedAndSlopeDevice`)**: Retire `300 s` `cAltitudeSuperFilter`, wire `21 s` `cAltitudeFilter` + `2.5 m` peak-tracking hysteresis & stop-edge trend reset, and switch `calculateVam()` to `SensorType` bounds (`<= 810` LoC); update existing `300.0`/`-3000`/`+0.15*20s` assertions and add `@Tst("TST-FIL-102.1")` & `@Tst("TST-FIL-102.2")` in `VerticalSpeedAndSlopeDeviceTest.kt`.
4. **Step 3 (`REQ-FIL-102.2`–`.3` — `AttFusedVerticalController`, `ErtsPostWorkoutRecomputer` & SWE.3)**: Switch `AttFusedVerticalController.kt` (`<= 658` LoC) and `ErtsPostWorkoutRecomputer.kt` (`1,489 / 1,492` LoC) to `SensorType.MIN_VERTICAL_SPEED_MPH`/`MAX_VERTICAL_SPEED_MPH`; update `ErtsPostWorkoutRecomputerTest.kt` (`-3.0 m/s -> -8000L`) and add `@Tst("TST-FIL-102.2")` in `AttFusedDeviceTest.kt` & `ErtsPostWorkoutRecomputerTest.kt`; sync `docs/architecture/detailed_design/fusion_ekf.md`.
5. **Step 4 (Targeted Verification & Evidence Bundle)**: Run under `parallel_sprint_lock.py`:
   ```bash
   ./gradlew :app:testDebugUnitTest --rerun \
     --tests "com.atrainingtracker.banalservice.devices.VerticalSpeedAndSlopeDeviceTest" \
     --tests "com.atrainingtracker.banalservice.devices.AttFusedDeviceTest" \
     --tests "com.atrainingtracker.banalservice.devices.BarometricAltitudeFilterTest" \
     --tests "com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkfTest" \
     --tests "com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmootherTest" \
     --tests "com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputerTest" \
     --tests "com.atrainingtracker.banalservice.sensor.SensorTypeUnitsContractTest" \
     --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" \
     --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" \
     --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest"
   ```
   followed by `:app:detekt`, `python3 tools/check_static_analysis_baselines.py --require-pmd`, `python3 tools/verify_requirement_governance.py`, and `python3 tools/auto_gate.py --ticket ATT-10888 --tier tier-a --write-bundle`.
