# Stage 5 Verification & Walkthrough: ATT-10546 — Carriage-Aware & Trajectory-Course Curvature Gating for Foot Pod Auto-Calibration

**Ticket**: [ATT-10546](https://atrainingtracker.atlassian.net/browse/ATT-10546) | **Parent Epic**: [ATT-5910](https://atrainingtracker.atlassian.net/browse/ATT-5910) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-SEN-047` (`.1`–`.3`, `[Verified]`) | **Tests**: `TST-SEN-047` (`.1`–`.3`, `[Verified]`) | **Gate 3**: `ATT-10570` (`PASS`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10546/`](../test_evidence/tickets/ATT-10546/)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-15

---

## 1. Summary of Changes
1. **`FootPodCalibrator.kt` (`279` -> `364 / 380` LoC, cap `1,500`)**:
   - Added zero-allocation `16`-slot unwrapped bearing ring (`COURSE_RATE_WINDOW_MS = 3_000L`) computing trajectory course-change rate when `yawRateRadPerSec == null` across `±180°` and `0°↔360°` boundaries without U-turn aliasing while preserving explicit `yawRateRadPerSec` precedence for rigid mounts.
   - Enforced Gate 3 Guardrails 1–3: (1) inside the `deltaPod == 0.0` branch, clears bearing ring, `prevBearingDeg`, and pending segment when `effSpeed < MIN_RUNNING_SPEED_MPS` while preserving `prevBearingDeg` on delayed moving pod packets with `dist2d < 1.0 m`; (2) handles `5–10 Hz` ring wrap cleanly (`head` advance), `windowDtSec > 1e-6`, `> 5 s` ring staleness reset, and continuous ring synchronization across `yawRateRadPerSec != null <-> null` mode switches; (3) exposes immutable `@Synchronized getDiagnosticsSnapshot(): DiagnosticsSnapshot` whose rejection counters persist across `breakSegment()` and reset exclusively in `reset()`.
2. **Online Carriage-Aware Yaw Gating (`REQ-SEN-047.2`)**:
   - `PhoneCarriageMode.kt` (`256` -> `262 / 268` LoC): added `isRigidChassisMount(): Boolean = this == BIKE_HANDLEBAR`.
   - `ItpmsLocationBridge.kt` (`258` -> `266 / 275` LoC): added lock-free `readActiveCarriageMode()` reading `SensorType.ACTIVITY_AND_CARRIAGE_MODE` strictly in `dispatchFootPodRawGnssSample()` (cycling iTPMS/wheel paths `0` diff).
   - `FootPodCalibrationSessionCoordinator.kt` (`352` -> `356 / 370` LoC): added default-arg `carriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN` on `onRawGnssSample()`, suppressing raw IMU `WORLD_YAW_RATE_radps` for all non-rigid body and `UNKNOWN` modes while retaining IMU yaw gating for `BIKE_HANDLEBAR`.
3. **Post-Workout ERTS Trajectory-Only Curvature & Diagnostics (`REQ-SEN-047.3`)**:
   - `FootPodPostWorkoutCalibrator.kt` (`592` -> `633 / 650` LoC): passes `yawRateRadPerSec = null` in shared `runCalibratorOnTrajectory()` (healing both `calibrateSingleDevice()` persistence and `estimateRefinedFactorInMemory()` ERTS Pass-2) and emits structured `Locale.US` `Log.i` / `Log.d` convergence & gate-rejection diagnostics.
4. **SWE.3 & SYS Traceability**: Updated `banal_service.md` (`v1.0.45`), `fusion_ekf.md` (`v1.0.46`), `persistence_managers.md` (`v1.0.17`, refreshing `FootPodPostWorkoutCalibrator.kt` `627 / 1,500` LoC), `sysreq_live_tracking.md` (`v2.0.44`), and `system_software_traceability.md` (`v2.0.46`). Zero DB schema, UI, or string changes (`N/A - 0 string changes`).

---

## 2. Verification Evidence (Tier 1 Targeted Suites, Static Analysis & Governance)
*Non-UI odometry/calibration domain logic (`0` Compose/Activity/Fragment/Manifest/resource edits): emulator APK deploy skipped per Rule 3.3 / Stage 5 §2; verified via targeted JVM unit/replay/contract suites, Detekt, static analysis baselines, and `auto_gate.py --write-bundle`.*

| Suite / Check | Scope / `@Tst` Coverage | Result |
| :--- | :--- | :--- |
| `FootPodCalibratorTest` | `TST-SEN-047.1` (`±180°`/`0°↔360°`, GNSS jitter, `>= 5°/s` & `120°/s` U-turns, Guardrails 1–3) + `TST-SEN-044.1` | **7/7 PASS** |
| `FootPodCalibrationSessionCoordinatorTest` | `TST-SEN-047.2` (`RUN_WAIST_HIP`/`BICEP_ARM`/`HANDHELD`/`FRONT_POCKET`/`UNKNOWN` vs `BIKE_HANDLEBAR`, `ItpmsLocationBridge` live mode) + `TST-SEN-044.2` | **8/8 PASS** |
| `FootPodPostWorkoutCalibratorTest` | `TST-SEN-047.3` (`2026-12-14_164520` trail replay, `Saucony Trail` `FootPodCalibrationFactors`/`History`, Pass-2, `ShadowLog` `Log.i`/`Log.d`) + `TST-SEN-044.2` | **5/5 PASS** |
| `ErtsFootPodOdometryHelperTest` | `TST-SEN-047.3` (`maybeBuildPass2Rows` trigger on waist-mounted sway) + `TST-FIL-086.3` | **2/2 PASS** |
| `ItpmsLocationBridgeAndSyncTest` | Cycling wheel/iTPMS zero-regression verification (`TST-SEN-040`) | **4/4 PASS** |
| `ErtsPostWorkoutRecomputerTest` | End-to-end ERTS recomputation regression | **32/32 PASS** |
| `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest` | LoC ceilings, SWE.3 code-grounding & enum parity, public ABI stability (`16/16` + `3/3` + `3/3`) | **22/22 PASS** |
| **Tier 1 Targeted Total** | `./gradlew :app:testDebugUnitTest --rerun --tests ...` (9 suites via warm verify cache) | **80/80 PASS (0 fail, 0 skip)** |
| Static Analysis & Governance | `verify_requirement_governance.py` (`Q1`–`Q5`, `SYS <-> SWE`), `check_static_analysis_baselines.py --require-pmd`, `auto_gate.py --tier tier-a --write-bundle` (`:app:detekt` `0` new) | **PASS (exit 0)** |

---

## 3. Acceptance Criteria Verification (`REQ-SEN-047.1`–`.3`)
1. **`REQ-SEN-047.1` (Unwrapped 3 s course rate & Guardrails 1–3)**: Verified by `FootPodCalibratorTest#windowedBearingCourseRate_absorbsGnssJitterAcrossWrapBoundaries_andRejectsTurnsAndUTurns` and `#guardrails_stationaryDeltaPodZeroTurn_highRateRingOverflow_modeSwitch_andDiagnosticsLifecycle`.
2. **`REQ-SEN-047.2` (Online body-mount sway suppression & `BIKE_HANDLEBAR` preservation)**: Verified by `FootPodCalibrationSessionCoordinatorTest#onlineBodyMountedCarriageModes_suppressImuYawSwayAndPersist_whileBikeHandlebarEnforcesImuYaw`, `#itpmsLocationBridge_readsLiveCarriageModeSensor_suppressesWaistYawAndEnforcesHandlebarYaw`, and `ItpmsLocationBridgeAndSyncTest` (`4/4` cycling untouched).
3. **`REQ-SEN-047.3` (Post-workout ERTS `2026-12-14_164520` convergence, Pass-2 & `ShadowLog` diagnostics)**: Verified by `FootPodPostWorkoutCalibratorTest#postWorkoutErts_20261214TrailProfile_convergesUnderWaistYawSwayPersistsSauconyTrailAndLogsDiagnostics` (`Saucony Trail` `~1.024` persisted in both tables) and `ErtsFootPodOdometryHelperTest#testMaybeBuildPass2Rows_triggersOnWaistMountedBodyYawSwayRun`.
