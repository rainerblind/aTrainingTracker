# Stage 2 Requirement & Test Specification: `ATT-9855`

**Ticket**: `ATT-9855` (`1 SP`, `tier-a`, Bug, `severity-minor`) | **Target Release**: `V5.0.0` | **Requirements**: `REQ-FIL-062` | **Tests**: `TST-FIL-062`
**System Requirement(s)**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` (`SYS.2`/`SYS.3` unchanged; refines `REQ-FIL-057.1`, `REQ-FIL-057.2`)
**Localization Parity**: `N/A - 0 string changes`

## 1. Formal Requirements (`REQ-FIL-062` `[Planned]`)
- **Attributes**: `Priority: Medium` | `Type: Functional` | `Verification Method: Unit`
- **`REQ-FIL-062.1` (Post-Pause `WALKING_TRANSITION` Remount Coverage in `isAccelOnlyFootstrikeBlocked()`)**:
  - `PhoneCarriageClassifier.isAccelOnlyFootstrikeBlocked(effectiveSpeed, bikeSpeedEvalMps)` SHALL define `cyclingGuard = committedMode.isCyclingMode() || (sportHint == SportContextHint.CYCLING && !committedMode.isRunningMode())`, removing the `committedMode != PhoneCarriageMode.WALKING_TRANSITION` exclusion.
  - Under `sportHint == SportContextHint.CYCLING` and `committedMode == PhoneCarriageMode.WALKING_TRANSITION` with `stepFreqHz == null`, accel-only footstrike admission SHALL be blocked whenever `stepDetectorRegistered == true` OR `(bikeSpeedEvalMps ?: effectiveSpeed) >= minOf(sportSpeedPriors.maxRunSpeedMps, ACCEL_ONLY_CYCLING_GUARD_SPEED_MPS)` (`4.5 m/s`), ensuring both `evaluateRawCandidate()` (`suppressCyclingForFootstrikes` / `runningPrior`) and `hasActiveRunFootstrike()` transition cleanly to `BIKE_*` without emitting `RUN_WAIST_HIP`.
- **`REQ-FIL-062.2` (Hardware-Step, Non-Cycling Sport & Triathlon T2 Preservation)**:
  - Transitions from `WALKING_TRANSITION -> RUN_*` SHALL remain unchanged when:
    1. `sportHint == SportContextHint.RUNNING` or `SportContextHint.UNKNOWN` (with `stepDetectorRegistered == false` or `true` below `runMaskSpeed`),
    2. Genuine hardware `TYPE_STEP_DETECTOR` running cadence (`stepFreqHz >= ACTIVE_FOOTSTRIKE_MIN_HZ` = `2.25 Hz`) is present (even when `sportHint == SportContextHint.CYCLING`), OR
    3. `sportHint == SportContextHint.CYCLING` with `stepDetectorRegistered == false` at running speeds `< minOf(sportSpeedPriors.maxRunSpeedMps, 4.5)` (preserving Triathlon T2 permission-denied accel-only joggers in `TST-FIL-044.2` at `2.0 m/s` and `TST-FIL-057.2` at `2.8 m/s`).
- **`REQ-FIL-062.3` (LoC Ceiling, ABI & SWE.3 Parity)**:
  - `PhoneCarriageClassifier.kt` SHALL remain strictly `<= 1,498 / 1,500` LoC (`1,494 -> 1,493` LoC), preserving `@JvmOverloads` ABI, `PhoneCarriageMode` codes `-1..7`, `0` new Detekt/compiler warnings, `0` UI/string/DB edits, and synchronized `docs/architecture/detailed_design/fusion_ekf.md` (`REQ-PRO-114`).

## 2. Acceptance Criteria (Given-When-Then)
- **AC-1 (Post-pause `WALKING_TRANSITION` cycling remount with `stepDetectorRegistered = true`, `0` HW steps)**: *Given* `sportHint == CYCLING`, `committedMode == WALKING_TRANSITION`, `stepDetectorRegistered == true` with `0` hardware steps (`stepFreqHz == null`), and post-pause acceleration from `3.4 -> 5.4 m/s` over bumpy pavement (`3.5–3.8 Hz` accel-ACF bursts, RMS `>= 1.5 m/s²`), *When* `PhoneCarriageClassifier` evaluates the transition, *Then* `isAccelOnlyFootstrikeBlocked()` returns `true`, `hasActiveRunFootstrike()` returns `false`, and mode transitions directly to `BIKE_*` without emitting `RUN_WAIST_HIP`.
- **AC-2 (Cycling-band `WALKING_TRANSITION` remount with `stepDetectorRegistered = false`, `>= 4.5 m/s`)**: *Given* `sportHint == CYCLING`, `committedMode == WALKING_TRANSITION`, `stepDetectorRegistered == false`, and acceleration at `4.65 -> 5.43 m/s` (`>= speedGuard = 4.5 m/s`) over bumpy pavement, *When* evaluated, *Then* accel-only footstrike suppression is blocked and mode transitions cleanly to `BIKE_*` with `0` `RUN_WAIST_HIP` ticks.
- **AC-3 (Preserved `WALKING_TRANSITION -> RUN_*` transitions)**: *Given* `sportHint == RUNNING` or `UNKNOWN` (with `stepDetectorRegistered == false` or `true`), OR `sportHint == CYCLING` with genuine hardware `TYPE_STEP_DETECTOR` events (`>= 2.25 Hz`), OR `sportHint == CYCLING` with `stepDetectorRegistered == false` at `2.0–2.8 m/s` (`< 4.5 m/s`), *When* accelerating from `WALKING_TRANSITION` to running speed (`2.8–4.0 m/s`, or `2.0 m/s` T2), *Then* `WALKING_TRANSITION -> RUN_*` and `hasActiveRunFootstrike() == true` continue working unchanged.
- **AC-4 (Zero regressions & LoC/ABI/SWE.3 contracts)**: *Given* existing odometry/replay/contract suites, *When* executed, *Then* `100%` pass with `PhoneCarriageClassifier.kt <= 1,498 / 1,500` LoC (`1,493`), `0` Detekt regressions, and `fusion_ekf.md` parity.

## 3. Verification Matrix (`TST-FIL-062` `[Planned]`)
| Test ID | Target Suite | Scope & Assertions |
| :--- | :--- | :--- |
| `TST-FIL-062.1` | `PhoneCarriageClassifierTest.kt` | AC-1 & AC-2: Reproduce `2026-11-28_090621` `TT 636..644` -> `230 s` pause -> `TT 874..883` (`CYCLING`, `WALKING_TRANSITION`, bumpy `3.5–3.8 Hz` accel ACF, `0` HW steps) for (a) `stepDetectorRegistered = true` (`3.4 -> 5.4 m/s`) and (b) `stepDetectorRegistered = false` (`4.65 -> 5.43 m/s >= 4.5 m/s`); assert `hasActiveRunFootstrike() == false`, direct `WALKING_TRANSITION -> BIKE_*`, and `0` `RUN_WAIST_HIP` ticks. |
| `TST-FIL-062.2` | `PhoneCarriageClassifierTest.kt` | AC-3: Verify `WALKING_TRANSITION -> RUN_*` & `hasActiveRunFootstrike() == true` at `2.8–4.0 m/s` for `RUNNING` (`stepReg = false/true`), `UNKNOWN` (`stepReg = false/true`), `CYCLING` with HW `TYPE_STEP_DETECTOR >= 2.25 Hz`, plus unchanged `TST_FIL_044_2` (`2.0 m/s`) & `tstFil057_2` (`2.8 m/s`) T2 dismounts. |
| `TST-FIL-062.3` | `PhoneCarriageClassifierTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`, Regression & Contract Suites | AC-4: Execute `PhoneCarriageClassifierTest`, `OfflineTelemetryReplayHarnessTest`, `SpeedAndLocationDevice_ATTFusedTest`, `SmartphoneImuCadenceEstimatorTest`, `KinematicSportTypeDiscriminatorTest`, `MultisportTransitionDetectorTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`; confirm `PhoneCarriageClassifier.kt <= 1,498 / 1,500` LoC and `0` new Detekt/compiler warnings. |
