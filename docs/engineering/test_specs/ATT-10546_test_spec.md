# Stage 2 Requirement & Test Specification: ATT-10546 — Carriage-Aware & Trajectory-Course Curvature Gating for Foot Pod Auto-Calibration

**Ticket**: [ATT-10546](https://atrainingtracker.atlassian.net/browse/ATT-10546) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Reserved IDs**: `REQ-SEN-047` (`.1`–`.3`), `TST-SEN-047` (`.1`–`.3`) | **Localization Parity**: `N/A - 0 string changes`  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-15

---

## 1. Formal Requirement Specification (`REQ-SEN-047`)
- **Title**: Carriage-Aware & Trajectory-Course Curvature Gating for Foot Pod Auto-Calibration (`ATT-10546`) `[Planned]`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-003`, `SYSREQ-TRK-010`
- **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration
- **Implementation**: `FootPodCalibrator.kt`, `PhoneCarriageMode.kt`, `ItpmsLocationBridge.kt`, `FootPodCalibrationSessionCoordinator.kt`, `FootPodPostWorkoutCalibrator.kt`

### Normative Clauses
1. **Multi-Second Unwrapped Trajectory Course-Change Rate & Low-Speed Noise Isolation (`REQ-SEN-047.1`)**: When `yawRateRadPerSec` is absent (`null`), `FootPodCalibrator` SHALL compute path turn rate from an unwrapped multi-second trajectory bearing window (`>= 3.0 s` nominal span once warmed up, growing from initial samples) handling `±180°` and `0°/360°` wrap-around seamlessly, rejecting sustained curves `>= 4.0 deg/s` and fast `>= 180°` U-turns without aliasing, absorbing single-sample GNSS heading jitter (`<= 11.9°`) without wiping the `45.0 m` accumulator, and clearing bearing history on pauses, time gaps, or sub-running speeds (`< 1.5 m/s`), while retaining explicit `yawRateRadPerSec` precedence for rigid mounts.
2. **Carriage-Aware Online Yaw Gating & Body-Mount Immunity (`REQ-SEN-047.2`)**: `ItpmsLocationBridge` and `FootPodCalibrationSessionCoordinator` SHALL read live `ACTIVITY_AND_CARRIAGE_MODE` (`PhoneCarriageMode`) and suppress raw 1-Hz body-mounted `WORLD_YAW_RATE_radps` for all non-rigid carriage modes (`RUN_WAIST_HIP`, `RUN_BICEP_ARM`, `RUN_HANDHELD`, `BIKE_FRONT_POCKET`, `BIKE_JERSEY_BACK`, `WALKING_TRANSITION`, `STATIONARY`, and pre-convergence `UNKNOWN`) so straight running with `3–10 deg/s` body sway converges (`>= 5` updates, `>= 400 m`) and persists `ONLINE_GNSS` to `FootPodCalibrationFactors` & `FootPodCalibrationHistory`, while forwarding IMU `WORLD_YAW_RATE_radps` strictly for rigid `BIKE_HANDLEBAR` mounts and leaving cycling iTPMS/wheel calibration unchanged.
3. **Post-Workout ERTS Trajectory-Only Curvature Gating, Pass-2 Parity & Diagnostics (`REQ-SEN-047.3`)**: `FootPodPostWorkoutCalibrator` (`calibrateSingleDevice` and `estimateRefinedFactorInMemory`) SHALL gate turns strictly from the ERTS-smoothed trajectory (`odom.bearingDeg` / chord heading, passing `yawRateRadPerSec = null`) rather than raw `row.yawRateRadPerSec` so `2026-12-14_164520`-profile waist-belt trail runs converge (`>= 5` updates, `>= 400 m`) and persist `POST_WORKOUT_ERTS` to `FootPodCalibrationFactors` & `FootPodCalibrationHistory`, and SHALL emit structured `Log.i` / `Log.d` diagnostic summaries (updates, qualified distance, factor, converged/reason).

### Chesterton's Fence (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines turn/curvature gating semantics under `REQ-SEN-044.1` & `REQ-SEN-044.2` (`FootPodCalibrator.kt`, `FootPodCalibrationSessionCoordinator.kt`, `FootPodPostWorkoutCalibrator.kt`, `ItpmsLocationBridge.kt`) without altering `REQ-SEN-044`.
2. **Historical Origin & Commit Trace**: `770c7987` (`ATT-10477`, `FootPodCalibrator` modeled on `WheelCircumferenceCalibrator`), `2d95ab65` (`ATT-10478`, ERTS Pass-2 `estimateRefinedFactorInMemory`).
3. **Root Reason for Existing Formulation**: `WheelCircumferenceCalibrator` (`REQ-FIL-010`) gated turns on `WORLD_YAW_RATE_radps` because bike handlebar phones share rigid chassis yaw; body-mounted running phones oscillate `3–10 deg/s` per stride.
4. **Preservation of Core Invariants**: Bike wheel/iTPMS untouched (`0` diff); `FootPodCalibrator` Kalman parameters (`[0.75, 1.30]`, `>= 5` updates, `>= 400 m`, `var < 5e-4`, `speed >= 1.5 m/s`, `cadence >= 65 spm`, `|slope| <= 3.5%`, `|turnRate| < 4.0 deg/s`), rigid `BIKE_HANDLEBAR` IMU gate, `Auto-Calibrate OFF`, idempotency, staleness guards, and `0` DB/UI/string changes preserved.

---

## 2. 9-Language Localization Parity
`N/A - 0 string changes` (pure odometry/calibration domain logic and technical logcat diagnostics using `Locale.US`).

---

## 3. Acceptance Criteria Mapping & Traceability Matrix (`TST-SEN-047`)
| Test ID | Target Suite (`app/src/test/...`) | Verification Scope (`@Tst` Methods & ACs) | Maps To |
| :--- | :--- | :--- | :--- |
| `TST-SEN-047.1` | `FootPodCalibratorTest.kt` | Straight runs crossing `±180°` (`179°↔-179°`) & `0°↔360°` (`359°↔1°`) with single-sample GNSS jitter (`±6–10°`) converge (`< 0.5%`); sustained curves (`>= 5°/s`) & fast `180°/360°` U-turns yield `0` updates; sub-running stop (`< 1.5 m/s`) + stationary spin clears bearing history cleanly; explicit `yawRateRadPerSec = 0.15` still rejects turns. | `REQ-SEN-047.1` |
| `TST-SEN-047.2` | `FootPodCalibrationSessionCoordinatorTest.kt`, `ItpmsLocationBridgeAndSyncTest.kt` | Online `onRawGnssSample` & `ItpmsLocationBridge` with realistic `3–10°/s` waist/body yaw sway across `RUN_WAIST_HIP`, `RUN_BICEP_ARM`, `RUN_HANDHELD`, `BIKE_FRONT_POCKET`, `UNKNOWN` converges (`>= 5` updates, `>= 400 m`) and persists `ONLINE_GNSS` to `FootPodCalibrationFactors` & `FootPodCalibrationHistory`; `BIKE_HANDLEBAR` preserves IMU yaw rejection; cycling wheel routing unchanged. | `REQ-SEN-047.2` |
| `TST-SEN-047.3` | `FootPodPostWorkoutCalibratorTest.kt`, `ErtsFootPodOdometryHelperTest.kt`, `ErtsPostWorkoutRecomputerTest.kt`, Contract Suites | `2026-12-14_164520`-profile trail replay (`RUN_WAIST_HIP`, `Saucony Trail`, `Run Pod 1`, `ERTS/pod = 1.024`, `31%` `|WORLD_YAW_RATE| >= 4°/s`, `40%` `|slope| > 3.5%`, real switchbacks `>= 10°/s`) converges (`>= 5` updates, `>= 400 m`, `~1.024`), persists `FootPodCalibrationFactors` & `FootPodCalibrationHistory`, triggers ERTS Pass-2 (`estimateRefinedFactorInMemory`), and emits `ShadowLog`-verified `Log.i`/`Log.d` summaries (converged & non-converged reasons); `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`. | `REQ-SEN-047.3` |
