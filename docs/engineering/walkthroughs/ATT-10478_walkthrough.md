# Stage 5 Walkthrough: ATT-10478 — Fuse Auto-Calibrated Foot Pod (`RUN_SPEED`) into ATT Fused Live EKF & ERTS Post-Workout Smoother

**Ticket**: [ATT-10478](https://atrainingtracker.atlassian.net/browse/ATT-10478) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-086` (`.1`–`.4`, `[Verified]`) | **Tests**: `TST-FIL-086` (`.1`–`.4`, `[Verified]`) | **Gate 3**: `ATT-10538` (`GATE_PASSED`)  
**Author**: AI Agent 1 (Lane 2 Author, `--as agent1`) | **Date**: 2026-12-14 | **UI / Localization / Schema**: `N/A - 0 UI/string/DB changes`

---

## 1. Delivered Implementation & Invariant Verification
* **Isolated Foot-Pod Listener (`MySensorManager.java`)**: Added `FootPodMeasurementListener` and `isFootPodDevice(DeviceType.RUN_SPEED)` with `Number`-safe `SPEED_mps`/`DISTANCE_m`/`CADENCE` hooks, outside-lock `onFootPodSensorRemoved()` dispatch, and `shutDown()` cleanup while leaving `isWheelDevice()`, `WheelMeasurementListener`, `ItpmsLocationBridge.kt` (`0` diff), and `WheelCircumferenceCalibrator` 100% untouched (`REQ-FIL-086.1`, `.4`).
* **Pure-Kotlin Freshness & Coordinator (`FootPodSpeedFreshnessTracker.kt`, `AttFusedFootPodCoordinator.kt`)**: Zero-allocation 8-slot leaf-locked tracker with `C^0` grade-scaled variance (`0.08` flat `0–4%`, `0.24` at `12%`, `0.36` at `>= 15%`), `> 12 m/s` / 1-tick spike rejection, per-slot `hasDistanceTelemetry`-armed `> 3,500 ms` flat-distance stall guard (`R5`), GNSS (`> 1.2 m/s`) + IMU zero-packet fault veto, standstill ZUPT, and wall-clock-normalized `isZeroVetoedAt()` (`resolveWheelTimestampMs()`). Keeping `AttFusedHorizontalController.kt` at `28/30` non-private functions (`993 / 995` LoC, `0` new `@Suppress`, `R2`).
* **Live EKF, `extStationary` Veto & Indoor/GNSS-Absent Mode (`AttFusedDevice.kt`, `AttFusedHorizontalController.kt`, `AttFusedDeviceHardwareHelper.kt`, `SpeedAndLocationDevice.java`)**: Wired `AttFusedHardwareBinder.syncFootPodListener()`, lock-free `@Volatile verticalController.ekf.slope` readout, bike-over-pod precedence, preserved `DirectedGnssBaselineEstimator.kt` (`0` diff) canopy Doppler ramp, `shouldIgnoreExternalSpeedStationary()` override (`R1`), and `hasIndoorExternalSpeedSource()` / decay / outage-ZUPT / pre-GNSS `KinematicDistanceIntegrator` double-count / 4-sensor `mIndoorFootPodSensorsRegistered` teardown guards (`R3`) while preserving `ATT-10463` stationary ZUPT (`REQ-FIL-086.1`, `.2`, `.4`).
* **Post-Workout ERTS & Pass-2 Refinement (`ErtsFootPodOdometryHelper.kt`, `ExtendedRtsOdometrySmoother.kt`, `RawSidecarPdrRtsRefiner.kt`, `ErtsPostWorkoutRecomputer.kt`, `FootPodPostWorkoutCalibrator.kt`)**: Added `RawOdometrySample` foot-pod fields (`0.08 (m/s)^2`), all 6 `R4` wheel-parity sites, preserved running 1-Hz yaw anti-aliasing (`validWheelSpeed == null`), sidecar PDR skip, `BSportType.RUN` discovery/timeline re-scaling, and bounded Pass-2 odometry + altitude re-sync verified by `isSmoothedOutputSane()` before SQLite commit (`ALLOWED_CANONICAL_COLUMNS` immutable). Also fixed a production double-quoting bug in `FootPodPostWorkoutCalibrator.readDeviceAttributedSeries()` when passed already-quoted `WorkoutSamplesDatabaseManager.getTableName()` identifiers so post-commit `POST_WORKOUT_ERTS` calibration persists cleanly (`REQ-FIL-086.3`).

---

## 2. Verified File LoC & Static Quality Summary
| File (`app/src/main/...`) | Final LoC | Plan Ceiling | Status |
| :--- | ---: | :--- | :--- |
| `banalservice/odometry/FootPodSpeedFreshnessTracker.kt` *(new)* | `317` | `<= 320` (cap `800`) | PASS |
| `banalservice/devices/AttFusedFootPodCoordinator.kt` *(new)* | `141` | `<= 220` (cap `800`) | PASS |
| `trainingtracker/database/ErtsFootPodOdometryHelper.kt` *(new)* | `339` | `<= 340` (cap `800`) | PASS |
| `banalservice/sensor/MySensorManager.java` | `937` | `<= 940` (cap `1,500`) | PASS |
| `banalservice/devices/SpeedAndLocationDevice.java` | `969` | `<= 980` (cap `1,500`) | PASS |
| `banalservice/devices/AttFusedDevice.kt` | `753` | `<= 755` (cap `1,500`) | PASS |
| `banalservice/devices/AttFusedDeviceHardwareHelper.kt` | `556` | `<= 565` (cap `1,500`) | PASS |
| `banalservice/devices/AttFusedHorizontalController.kt` | `993` | `<= 995` (cap `1,500`) | PASS (`28/30` funcs) |
| `banalservice/odometry/ExtendedRtsOdometrySmoother.kt` | `1,262` | `<= 1,285` (cap `1,500`) | PASS |
| `banalservice/odometry/RawSidecarPdrRtsRefiner.kt` | `650` | `<= 650` (cap `1,500`) | PASS |
| `trainingtracker/database/ErtsPostWorkoutRecomputer.kt` | `1,441` | `<= 1,490` (cap `1,500`) | PASS |
| `trainingtracker/database/FootPodPostWorkoutCalibrator.kt` | `592` | `<= 595` (cap `1,500`) | PASS |
| `UnicycleOdometryEkf.kt` / `ItpmsLocationBridge.kt` / `DirectedGnssBaselineEstimator.kt` | `998` / `258` / `259` | Strict `0` diff | PASS (`0` diff) |

---

## 3. Verification Evidence (`125 / 125 PASS`, `:app:detekt` `0` issues)
* **Targeted Incremental Run** (`./gradlew :app:testPlayDebugUnitTest --rerun --tests ... :app:detekt`): **125 / 125 PASSED, 0 FAILED, 0 SKIPPED** across all **11** suites (including every diff-added/modified `*Test*.kt` class and **10** `@Tst("TST-FIL-086.*")` methods):
  * `FootPodSpeedFreshnessTrackerTest` (`2/2`), `MySensorManagerFootPodListenerTest` (`1/1`), `AttFusedDeviceTest` (`29/29`, incl. `ATT-10463` ZUPT & `TST-FIL-086.1/.2/.4`), `ExtendedRtsOdometrySmootherTest` (`31/31`), `RawSidecarPdrRtsRefinerTest` (`3/3`), `ErtsFootPodOdometryHelperTest` (`1/1`), `ErtsPostWorkoutRecomputerTest` (`32/32`), `FootPodPostWorkoutCalibratorTest` (`4/4`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`).
* **Static Analysis & Governance**: `:app:detekt` **0 issues**; zero new Kotlin compiler warnings; SWE.2/SWE.3 (`docs/architecture.md`, `fusion_ekf.md`, `banal_service.md`) and SYS.2/living docs (`REQ-FIL-086`, `TST-FIL-086`) promoted to `[Verified]` and synced via `verify_requirement_governance.py --sync-indexes`.
* **Automated Evidence Bundle**: Verified via `tools/auto_gate.py --ticket ATT-10478 --tier tier-a --base-ref sprint/2026-12-14_01_Früh --write-bundle --advance-jira` and `tools/verify_requirement_governance.py --check-ticket-evidence ATT-10478 --base-ref sprint/2026-12-14_01_Früh` (`docs/engineering/test_evidence/tickets/ATT-10478/`).
