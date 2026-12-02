# Stage 3: Implementation Plan - ATT-9989: Block-Based 95% CI Calibration Lock for iTPMS GNSS Baseline

**Ticket**: `ATT-9989` (`3 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-02_01_Früh` | **Branch**: `feature/ATT-9989` (base `af9871f6`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-02  
**Requirement Mapping**: `REQ-SEN-039` (`REQ-SEN-039.1`–`.4`) | **Test Mapping**: `TST-SEN-039` (`TST-SEN-039.1`–`.4`)

---

## 1. Architecture, Mathematical Design & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **Layering & 1-Hz Zero-Allocation Compliance**: Pure-JVM stateful signal processing strictly inside `IndirectTpmsEstimator.kt` (called under `ItpmsSessionCoordinator.itpmsLock`). Uses a pre-allocated `DoubleArray(MAX_CALIBRATION_BLOCKS)` (`32 × 8 = 256` bytes) ring buffer and a `private val STUDENT_T_95_TWO_SIDED` exact lookup table (`df = 1..31`, Cornish-Fisher fallback for `df >= 32`) — **O(1) memory, zero heap allocations per 1-Hz tick**, `< 200 ns` CI evaluation once per `250 m` (~30 s).
* **Exact Constants & Student-t Math**:
  * `CALIBRATION_BLOCK_DISTANCE_METERS = 250.0`, `MIN_CALIBRATION_BLOCKS = 8` (`8 × 250 m = 2,000 m == GATED_DISTANCE_START_LOCK_METERS`), `MAX_CALIBRATION_BLOCKS = 32` (`8.0 km` rolling ring), `MAX_CALIBRATION_CI_HALF_WIDTH_RATIO = 0.002` (`0.20%`, `3×` tighter than `LOW_PRESSURE_THRESHOLD_RATIO = 0.006`), `MAX_PLAUSIBLE_SPEED_MPS = 45.0`, `MIN_VALID_CIRCUMFERENCE_METERS = 0.5`, `MAX_VALID_CIRCUMFERENCE_METERS = 4.0`, `private const val BLOCK_DISTANCE_EPSILON = 1e-6`.
  * Two-pass variance over `n = calibrationBlockCount` active ring entries: `mean = sum(C_i) / n`, `sumSq = sum((C_i - mean)^2)`, `se = sqrt(sumSq / (n * (n - 1)))`, `h95 = studentTCrit95(n - 1) * se`, `r95 = h95 / mean`. Lock when `n >= 8 && mean.isFinite() && mean in 0.5..4.0 && r95.isFinite() && r95 <= 0.002`.
* **Living Architecture & Interface Parity (`REQ-PRO-114`, `REQ-PRO-115`)**: `IF-SWE-03` (`IndirectTpmsEstimator.onGatedStep(Double, Double): TpmsAlertResult?`) is 100% unchanged; zero edits to `DualWheelTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `BANALServiceRepository.kt`, SQLite schemas, or `docs/architecture/interfaces.md`. `SYSREQ-TRK-004`/`SYSREQ-TRK-010` already synchronized in Stage 2.

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `com/atrainingtracker/banalservice/tpms/IndirectTpmsEstimator.kt` | 285 | <= 430 | Equal-distance `250 m` proportional block accumulator, `32`-block primitive ring buffer, exact `t_{0.975, df}` table + two-pass 95% CI lock (`N_min = 8`, `r_95 <= 0.20%`), read-only CI diagnostics, IEEE-754 & GNSS teleport guards |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (§5.6)
* **UI Consistency**: `N/A` — zero Compose, View, drawable, or string modifications (`Localization Parity: N/A`).
* **Upgrade-Path Behaviour**: Zero persisted data, DB schema (`Devices.db` v17, `Equipment.db` v5), or preference migrations. Existing cyclists with clean open-sky GPS continue locking `C_start` at `2.0 km` identically; cyclists starting in urban canyons or dense forest automatically defer lock until GNSS 95% CI narrows to `<= 0.20%` (avoiding false `LowPressure` reminders and poisoned `Devices.db` baselines).

---

## 3. System Invariants & Preserved Contracts
1. `GATED_DISTANCE_START_LOCK_METERS = 2000.0`, `LOW_PRESSURE_THRESHOLD_RATIO = 0.006`, `SLOW_PUNCTURE_THRESHOLD_RATIO = 0.010`, `CUSUM_SLACK = 0.003`, `CUSUM_THRESHOLD = 0.007`, and Phase 2 sliding-window CUSUM (`REQ-TRK-050.3`) remain untouched.
2. `isBaselineCalibrated` uncalibrated alert suppression (`REQ-SEN-036.1`), `IF-SWE-03` `onGatedStep(Double, Double)` ABI, `DualWheelTpmsEstimator.kt` (`ATT-9949`), `ItpmsSessionCoordinator.kt` (`ATT-9948`/`ATT-9951`), and `WheelCircumferenceCalibrator.kt` remain untouched.
3. All existing tests calling `onGatedStep(2050.0, ...)` or uniform 1-Hz ticks (`IndirectTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, `PostWorkoutFinalizerItpmsTest`) continue to pass with zero regressions.
4. **Strict Code Lock (`Rule 4.1`)**: Zero `app/src/` edits in Stages 1–3; Stage 4 begins strictly after `check-gate ATT-9997` exits `0`.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Code Lock Verification (`Rule 4.1`)**: Execute `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-9997` and confirm `GATE_PASSED` (`exit 0`) before touching any file in `app/src/`.
* **Step 1 — Harden `processTelemetry()` & Implement Block-Based 95% CI Phase 1 Lock in `IndirectTpmsEstimator.kt` (`REQ-SEN-039.1`–`.4`)**:
  * Add companion constants (`CALIBRATION_BLOCK_DISTANCE_METERS = 250.0`, `MIN_CALIBRATION_BLOCKS = 8`, `MAX_CALIBRATION_BLOCKS = 32`, `MAX_CALIBRATION_CI_HALF_WIDTH_RATIO = 0.002`, `MAX_PLAUSIBLE_SPEED_MPS = 45.0`, `MIN_VALID_CIRCUMFERENCE_METERS = 0.5`, `MAX_VALID_CIRCUMFERENCE_METERS = 4.0`, `BLOCK_DISTANCE_EPSILON = 1e-6`) and `STUDENT_T_95_TWO_SIDED` (`df = 0..31` exact 6-decimal table + Cornish-Fisher helper for `df >= 32`).
  * In `processTelemetry()`: validate `isFinite()` on all numeric args (including `elevationMeters?.isFinite() != false`) BEFORE mutating `prev*` — on non-finite input, call `clearPreviousTelemetry()` and return `null` so `prev*` is never poisoned; reject `accuracyMeters < 0.0`; after computing `dist3d`, reject `!dist3d.isFinite() || dist3d <= 0.0 || dist3d >= CALIBRATION_BLOCK_DISTANCE_METERS || (dist3d / dtSec) > MAX_PLAUSIBLE_SPEED_MPS`.
  * Replace raw Phase 1 totals with: `currentBlockDistanceMeters`, `currentBlockRevolutions`, `private val calibrationBlocks = DoubleArray(MAX_CALIBRATION_BLOCKS)`, `calibrationRingWriteIndex`, and read-only `calibrationBlockCount`, `totalCalibrationBlocksCompleted`, `calibrationCiHalfWidthMeters` (`Double.NaN`), `calibrationCiRelativeHalfWidth` (`Double.NaN`).
  * In `onGatedStep(dist3dMeters, wheelRevDelta)`: guard `isFinite() && > 0.0`; while `!isStartLocked`, proportionally slice `(dist3dMeters, wheelRevDelta)` across `250.0 m` boundaries (`BLOCK_DISTANCE_EPSILON = 1e-6`), invoke `onCompletedCalibrationBlock(blockDist, blockRevs)` per completed block (discarding non-finite or out-of-`0.5..4.0 m` ratios, pushing valid `C_i` into the `32`-slot ring, evaluating two-pass Student-t 95% CI when `calibrationBlockCount >= 2`, and locking + checking `LowPressure` once `calibrationBlockCount >= 8 && r95 <= 0.002`), returning immediately on the lock tick (not leaking Phase 1 tail into Phase 2).
  * Update `resetSession()` to clear `prev*`, block accumulators, ring buffer (`fill(0.0)`), counters, and CI diagnostics (`Double.NaN`). Keep `IndirectTpmsEstimator.kt <= 430` LoC, `<= 120` chars/line, `0` Detekt issues.
* **Step 2 — Targeted Unit & Coordinator Wiring Tests (`TST-SEN-039.1`–`.4`)**:
  * Extend `IndirectTpmsEstimatorTest.kt` with `@Tst("TST-SEN-039.1")`–`@Tst("TST-SEN-039.4")` tests: (1) irregular/boundary-crossing step slicing & `2.0 km` clean lock + `NaN`/`Infinity`/`acc < 0`/GNSS teleport/out-of-range block rejection; (2) exact analytical Student-t `t_{0.975, 7}` boundary (`> 0.20%` vs `<= 0.20%`) + moderate noise (`σ = 0.35%–0.50%`) adaptive extension past `2.0 km`; (3) urban noisy burst (`8 × σ=1.5%`) eviction & open-road recovery + persistent `σ=1.5%` multipath (`15+ km`), 2D AR(1) `pos_sigma=3.0 m`, and progressive `-1.5%` deflation non-convergence; (4) `resetSession()` full CI/ring state clear.
  * Extend `BANALServiceRepositoryItpmsWiringTest.kt` with `@Tst("TST-SEN-039.3")` verifying noisy non-converged GNSS rides leave `isStartLocked == false` and persist `0` `Devices.db` baseline or `Equipment.db` history rows via `persistConvergedCircumferences()`.
  * Execute locked incremental Gradle (`Rule 7.5`, never `--rerun-tasks`):
    ```bash
    ./gradlew :app:testDebugUnitTest --rerun \
      --tests "com.atrainingtracker.banalservice.tpms.*" \
      --tests "com.atrainingtracker.trainingtracker.repositories.BANALServiceRepositoryItpmsWiringTest" \
      --tests "com.atrainingtracker.trainingtracker.repositories.BANALServiceRepositoryMultiWheelTpmsTest" \
      --tests "com.atrainingtracker.trainingtracker.tracker.PostWorkoutFinalizerItpmsTest" \
      --tests "*InterfaceSignatureDriftContractTest" --tests "*ArchitectureConformanceContractTest" \
      --tests "*DetailedDesignParityContractTest" --tests "*SourceTextReadingAuditContractTest" \
      --tests "*SystemLiveTrackingRequirementsContractTest" :app:detekt :app:assembleDebug
    ```
* **Step 3 — Evidence Bundle, Living Docs Promotion & Walkthrough**: Run `tools/auto_gate.py --ticket ATT-9989 --tier tier-a --write-bundle --advance-jira`, promote `REQ-SEN-039`/`TST-SEN-039` to `[Verified]`, sync indexes, and author `docs/engineering/walkthroughs/ATT-9989_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-SEN-039.1` | Step 1 | `IndirectTpmsEstimator.kt` | `TST-SEN-039.1` | `IndirectTpmsEstimatorTest` |
| `REQ-SEN-039.2` | Step 1 | `IndirectTpmsEstimator.kt` | `TST-SEN-039.2` | `IndirectTpmsEstimatorTest` |
| `REQ-SEN-039.3` | Steps 1, 2 | `IndirectTpmsEstimator.kt` | `TST-SEN-039.3` | `IndirectTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest` |
| `REQ-SEN-039.4` | Steps 1, 2, 3 | `IndirectTpmsEstimator.kt`, Living Docs | `TST-SEN-039.4` | `IndirectTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, `PostWorkoutFinalizerItpmsTest`, `DualWheelTpmsEstimatorTest`, Governance Contracts |
