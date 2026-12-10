# Stage 3 Implementation Plan: `ATT-10387`

**Ticket**: `ATT-10387` (`1 SP`, `tier-a`, Verbesserung) | **Requirements**: `REQ-FIL-075` | **Tests**: `TST-FIL-075` | **Base**: `sprint/2026-12-10_01_Früh` | **Target Release**: `V5.0.0`

## 1. SWE.2 Architectural Decomposition, Caller Audit & LoC Budgets (`REQ-PRO-114`, `REQ-PRO-129.2`)
- **Single Source of Truth Edit**: Lower `AttFusedStepLengthEstimator.MIN_SPEED_MPS` from `1.2` to `1.0` (`app/src/main/java/com/atrainingtracker/banalservice/odometry/AttFusedStepLengthEstimator.kt:60`), keeping all other constants (`STEPS_PER_STRIDE = 2.0`, `MIN_CADENCE_STEPS_PER_MIN = 130.0`, `MIN_CADENCE_STRIDES_PER_MIN = 65.0`, `MIN_STEP_LENGTH_M = 0.40`, `MAX_STEP_LENGTH_M = 2.50`, `SMOOTHING_WINDOW_SIZE = 3`) unchanged.
- **Automatic Caller & Sibling Propagation (`0` edits required)**:
  - Live tracking: `AttFusedStepLengthController.kt` (`203 / 1,500` LoC) delegates directly to `estimator.evaluate(...)`; both `AttFusedDevice.kt` (`641 / 1,500` LoC) and legacy `SpeedAndLocationDevice_ATTFused.kt` (`515 / 1,500` LoC) route authoritative post-`onNewLocation` speed to `stepLengthController.onLocationSpeedSample(...)` and suppress unconditionally in `triggerDecayTick()`.
  - Post-workout ERTS: `ErtsRunningDynamicsRecomputer.kt` (`295 / 1,500` LoC, line `139`) references `AttFusedStepLengthEstimator.MIN_SPEED_MPS` directly before calling `AttFusedStepLengthEstimator.recomputeBatch(...)`, guaranteeing 1:1 live/ERTS threshold parity.
- **Explicitly Untouched**: All unrelated `1.2 m/s` constants (`ExtendedRtsAltitudeSlopeSmoother`, `KinematicAltitudeSlopeEkf`, `ExtendedRtsOdometrySmoother`, `VehicleDrivingDetector`, `PhoneCarriageClassifier`), `Laps.db` v4 schema (`0` migrations), UI/Compose, and `values*/strings*.xml` (`0` edits).
- **UI Consistency**: `N/A — 0 UI/Compose or string changes`.
- **SWE.3 Living Detailed Design (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.26 -> v1.0.27`, updating `>= 1.2 m/s` to `>= 1.0 m/s` in §5 Verification table + Change History). `docs/architecture.md` requires zero edits (no added/removed components or interfaces).

| Target File | Change Summary | Current -> Target LoC |
| :--- | :--- | :---: |
| `AttFusedStepLengthEstimator.kt` (`banalservice/odometry/`) | Lower `MIN_SPEED_MPS` from `1.2` to `1.0` (`:60`) | `171 -> 171 / 1,500` |
| `AttFusedStepLengthEstimatorTest.kt` (`test/.../odometry/`) | Update `< 1.2` check (`:84`) to `< 1.0` + add `testSteepUphillJoggingBoundary_*_tstFil075_1` | `119 -> <= 165 / 1,500` |
| `AttFusedStepLengthControllerTest.kt` (`test/.../devices/`) | Add `testSteepUphillJoggingLiveController_*_tstFil075_1` (`1.08 m/s` emit, `0.95 m/s` unregister) | `275 -> <= 315 / 1,500` |
| `ErtsRunningDynamicsRecomputerTest.kt` (`test/.../database/`) | Update `:465` comment + add `testErtsSteepUphillJoggingParity_*_tstFil075_3` | `552 -> <= 635 / 1,500` |
| `docs/architecture/detailed_design/fusion_ekf.md` | Sync `>= 1.0 m/s` in §5 Verification table & Change History (`v1.0.27`) | `157 -> <= 160` |

## 2. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` (`exit 0`, `GATE_PASSED`) before modifying any file in `app/src/`.
2. **Step 2 — Threshold Update (`REQ-FIL-075.1`)**: Update `AttFusedStepLengthEstimator.kt:60` from `const val MIN_SPEED_MPS: Double = 1.2` to `const val MIN_SPEED_MPS: Double = 1.0`.
3. **Step 3 — Unit & Integration Tests (`TST-FIL-075.1`, `TST-FIL-075.3`)**:
   - `AttFusedStepLengthEstimatorTest.kt`: update `:80/:84` (`1.19` -> `0.99`/`0.95 m/s` `< 1.0`) and add `@Tst("TST-FIL-075.1")` `testSteepUphillJoggingBoundary_emitsAt1_0To1_19MpsAndSuppressesBelow1_0Mps_tstFil075_1` (`1.08 m/s @ 77.5 rpm -> 0.4181 m` + derived `VR`, `#8473` `1.06..1.19 m/s` sequence, exact `1.00 m/s @ 75.0 rpm -> 0.4000 m`, `1.00 m/s @ 77.5 rpm -> 0.387 m < 0.40 m -> null`, `0.99 m/s @ 70.0 rpm -> null` + ring reset).
   - `AttFusedStepLengthControllerTest.kt`: add `@Tst("TST-FIL-075.1")` `testSteepUphillJoggingLiveController_emitsAt1_08MpsAndSuppressesBelow1_0Mps_tstFil075_1` verifying live `AttFusedDevice` registration/values at `1.08 m/s @ 77.5 rpm` (`VO = 7.5 cm`) and immediate unregistration at `0.95 m/s` with 1:1 parity against `recomputeBatch(...)`.
   - `ErtsRunningDynamicsRecomputerTest.kt`: update `:465` comment (`< 1.0 m/s`) and add `@Tst("TST-FIL-075.3")` `testErtsSteepUphillJoggingParity_emits1_0To1_19MpsAndSuppressesBelow1_0Mps_tstFil075_3` verifying `ErtsPostWorkoutRecomputer` emits `SL`/`VR` across `1.06–1.19 m/s` uphill ticks (matching live controller 1:1 across `WorkoutSamples.db`, `WorkoutSummaries.db`, and `Laps.db`) and suppresses `< 1.0 m/s` (`0.95 m/s`).
4. **Step 4 — SWE.3 Sync, Tier-1 Verification & Stage 5 Evidence (`TST-FIL-075.4`)**:
   - Sync `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.27`).
   - Run Tier-1 targeted tests (`--rerun`, zero `--rerun-tasks`), `:app:detekt`, `:app:pmdMain`, and `tools/auto_gate.py --ticket ATT-10387 --tier tier-a --write-bundle --advance-jira`.
   - Promote `REQ-FIL-075` & `TST-FIL-075` from `[Planned]` to `[Verified]`, sync master indexes (`verify_requirement_governance.py --sync-indexes`), and author `docs/engineering/walkthroughs/ATT-10387_walkthrough.md`.

## 3. Architectural Self-Check: Invariants, Concurrency, Failure/Rollback & Test Contract (`ATT-10186`)
- **Invariants & `Rule 81` Reachability**: Preserves `STEPS_PER_STRIDE = 2.0`, `MIN_CADENCE_STRIDES_PER_MIN = 65.0` (`130.0 spm`), `MIN_STEP_LENGTH_M = 0.40`, `MAX_STEP_LENGTH_M = 2.50`, `SMOOTHING_WINDOW_SIZE = 3`, `RunningDynamicsMath` `VR in [0.5, 30.0] %`, hardware priority `RUN_SPEED > HRM > ATT_FUSED`, `Laps.db` `DB_VERSION = 4` (`0` migrations), zero `.ui.*` imports in `database/`, and live production reachability (`AttFusedDevice` & `ErtsPostWorkoutRecomputer` -> `ErtsRunningDynamicsRecomputer` -> `AttFusedStepLengthEstimator`).
- **Concurrency & Dispatcher Ownership**: `AttFusedStepLengthEstimator` is pure-Kotlin, zero-allocation (`DoubleArray(3)`), and lock-free. Live calls execute strictly inside `AttFusedStepLengthController.slLock` (strict leaf lock below `AttFusedDevice (this)` -> `AttFusedHorizontalController`, with `MySensorManager` reads before `slLock` and `MySensor` mutations flushed outside `slLock` via `applyOutputsSynchronized`); post-workout ERTS (`recomputeBatch`) creates a fresh local `AttFusedStepLengthEstimator()` per invocation on the `WorkoutPostProcessingService` / `Dispatchers.IO` background worker with zero shared state.
- **Failure & Rollback Behavior**: Non-finite values, `speedMps < 1.0`, `cadenceStridesPerMin < 65.0`, `isStationary == true`, non-`RUN` sport, or raw `SL` outside `0.40..2.50 m` immediately reset the 3-sample ring and return `StepLengthEstimate(null, null)` (unregistering live virtual sensors / writing `NULL` & clearing stale lap RD columns atomically within existing SQLite transactions). Rollback is a single atomic `git revert` on `feature/ATT-10387` with zero DB/API/UI migration risk.
- **Verification Command & `@Tst` Contract**:
  - `python3 tools/parallel_sprint_lock.py -- ./gradlew :app:testDebugUnitTest --rerun --tests "*AttFusedStepLength*" --tests "*ErtsRunningDynamicsRecomputerTest*" --tests "*AttFusedDeviceTest*" --tests "*SpeedAndLocationDevice_ATTFusedTest*" --tests "*ErtsPostWorkoutRecomputerTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*" --tests "*DetailedDesignParityContractTest*"` + `:app:detekt` + `:app:pmdMain` + `python3 tools/verify_requirement_governance.py` + `python3 tools/auto_gate.py --ticket ATT-10387 --tier tier-a --write-bundle --advance-jira`.
