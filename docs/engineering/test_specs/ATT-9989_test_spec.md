# Stage 2: Requirement & Test Specification - ATT-9989: Block-Based 95% CI Calibration Lock for iTPMS GNSS Baseline

**Ticket**: `ATT-9989` (`3 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-02_01_Früh` | **Branch**: `feature/ATT-9989` (base `af9871f6`)  
**Requirement Mapping**: `REQ-SEN-039` (`REQ-SEN-039.1`–`.4`) | **Test Spec ID**: `TST-SEN-039` (`TST-SEN-039.1`–`.4`)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-02

---

## 1. Requirement Specification (`REQ-SEN-039`)

### 1.1 Attributes
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit
* **System Requirement(s)**: `SYSREQ-TRK-004`, `SYSREQ-TRK-010`
* **Implementation**: `IndirectTpmsEstimator.kt`
* **Localization Parity**: `N/A - 0 UI or string changes (pure IndirectTpmsEstimator Phase 1 calibration algorithm)`

### 1.2 Normative Clauses
1. **Quasi-Independent Equal-Distance Block Aggregation & Telemetry Sanity Guards (`REQ-SEN-039.1`)**:
   * `IndirectTpmsEstimator` Phase 1 **SHALL** aggregate gated straight-line steps `(dist3dMeters, wheelRevDelta)` into fixed equal-distance blocks of `CALIBRATION_BLOCK_DISTANCE_METERS = 250.0` m via proportional boundary splitting so every completed block spans `250.0 m` without losing distance or revolutions.
   * `processTelemetry()` **MUST** reject non-finite inputs (`lat`, `lon`, `bearingDeg`, `accuracyMeters`, `speedMps`, `wheelDistanceMeters`, `calibrationFactorMeters`, optional `elevationMeters`) by clearing `prev*` without poisoning state, reject `accuracyMeters < 0.0`, and reject physically implausible GNSS teleports (`dist3d >= CALIBRATION_BLOCK_DISTANCE_METERS` or `dist3d / dtSec > MAX_PLAUSIBLE_SPEED_MPS = 45.0` m/s) prior to `onGatedStep()`.
   * `onGatedStep()` **MUST** reject non-finite or `<= 0.0` step inputs, and **MUST** discard any completed block whose circumference `C_i = d_i / r_i` is non-finite or outside `0.5..4.0 m`.
2. **Bounded Rolling Block Ring Buffer & Exact Student-t 95% CI Gate (`REQ-SEN-039.2`)**:
   * `IndirectTpmsEstimator` **SHALL** maintain the most recent `MAX_CALIBRATION_BLOCKS = 32` (`8.0 km`) valid block circumferences `C_i` in a pre-allocated primitive `DoubleArray(32)` ring buffer (O(1) memory, zero per-tick heap allocations).
   * On each completed valid block (`n >= 2`), Phase 1 **SHALL** compute two-pass numerically stable mean `mean`, unbiased variance `s^2 = sum((C_i - mean)^2) / (n - 1)`, standard error `SE = sqrt(s^2 / n)`, two-sided 95% Student-t half-width `h_95 = t_{0.975, n-1} * SE` (exact precomputed table for `df = 1..31`, e.g., `t_{0.975, 7} = 2.364624`, `t_{0.975, 31} = 2.039513`), and relative half-width `r_95 = h_95 / mean`.
   * Phase 1 **SHALL** lock `startCircumferenceMeters = mean` and `isStartLocked = true` strictly when `n >= MIN_CALIBRATION_BLOCKS` (`8` blocks = `2.0 km`), `mean in 0.5..4.0`, and `r_95 <= MAX_CALIBRATION_CI_HALF_WIDTH_RATIO` (`0.002` = `0.20%`).
3. **Adaptive Extension, Urban-Start Recovery & Non-Convergence Protection (`REQ-SEN-039.3`)**:
   * Clean open-sky (or uniform) riding **SHALL** lock right at `8` blocks (`2.0 km`); moderately noisy riding **SHALL** defer locking past `2.0 km` until `r_95 <= 0.20%`.
   * When an initially noisy urban/forest start transitions onto open road, the `32`-block ring buffer **SHALL** evict old noisy blocks so calibration converges cleanly once open-sky blocks fill the window.
   * Under persistent severe multipath noise (`σ >= 1.2%` / 2D `pos_sigma >= 2.5 m`) or progressive mid-calibration tire deflation, Phase 1 **MUST NOT** force-lock (`isStartLocked == false`), preventing false `LowPressure` alerts and preventing `ItpmsSessionCoordinator` from persisting poisoned baselines into `Devices.db` or `Equipment.db`.
4. **Diagnostic Observability, Reset Parity, ABI Preservation & LoC Budget (`REQ-SEN-039.4`)**:
   * `IndirectTpmsEstimator` **SHALL** expose read-only `calibrationBlockCount`, `totalCalibrationBlocksCompleted`, `calibrationCiHalfWidthMeters`, and `calibrationCiRelativeHalfWidth`, reset cleanly alongside the ring buffer and active block accumulators in `resetSession()`.
   * `GATED_DISTANCE_START_LOCK_METERS = 2000.0`, `isBaselineCalibrated`, `isStartLocked`, `startCircumferenceMeters`, `IF-SWE-03` `onGatedStep(Double, Double)`, Phase 2 CUSUM, `REQ-SEN-036.1` suppression, `DualWheelTpmsEstimator`, `ItpmsSessionCoordinator`, SQLite schemas, and 9-locale UI strings **MUST** remain intact; `IndirectTpmsEstimator.kt <= 430` LoC (`<= 120` chars/line, `0` Detekt findings, `0` new `src/main` reads per `REQ-PRO-049.1`).

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Net-new `REQ-SEN-039`, refining `REQ-TRK-050.2` (`req_tracking_cockpit_part1.md:2898`) and `REQ-SEN-036.1` (`req_tracking_cockpit_part3.md:2675`) in `IndirectTpmsEstimator.kt`.
2. **Historical Origin & Commit Trace**: `e7cc0f39` (`ATT-4880`), `980d9564` (`ATT-6035`), `164a2247` (`ATT-9948`).
3. **Root Reason for Existing Formulation**: `ATT-4880` gated Phase 1 lock on fixed `2.0 km` cumulative distance before `ATT-9948` permanently persisted `startCircumferenceMeters` into `Devices.db.baselineCircumference`.
4. **Preservation of Core Invariants**: Clean/uniform rides still lock at `8 × 250 m = 2.0 km`; `LOW_PRESSURE_THRESHOLD_RATIO = 0.006`, `SLOW_PUNCTURE_THRESHOLD_RATIO = 0.010`, Phase 2 CUSUM, `isBaselineCalibrated` suppression, `IF-SWE-03` ABI, `DualWheelTpmsEstimator`, `ItpmsSessionCoordinator`, `Devices.db` v17, and `Equipment.db` v5 remain 100% intact.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Clean Lock Parity & Teleport/Finite Safety)**: *Given* clean straight-line riding (or uniform steps) at constant circumference `2.105 m`, *When* `8 × 250 m = 2.0 km` completes, *Then* `r_95 <= 0.20%` and `isStartLocked` locks at `2.0 km`; *When* `processTelemetry()` receives `NaN`/`Infinity`, negative accuracy, or a `>= 250 m` / `> 45 m/s` GNSS teleport, *Then* the tick is rejected without poisoning `prev*` or fabricating blocks.
* **AC-2 (Exact Student-t 95% CI Boundary & Adaptive Extension)**: *Given* `8` blocks whose analytical two-sided Student-t (`t_{0.975, 7} = 2.364624`) relative half-width is `> 0.20%`, *When* evaluated at `2.0 km`, *Then* `isStartLocked` remains `false`; *When* additional consistent `250 m` blocks narrow `r_95 <= 0.20%`, *Then* `isStartLocked` locks with exact `mean` and `calibrationCiRelativeHalfWidth <= 0.002`.
* **AC-3 (Urban-Start Recovery & Non-Convergence Protection)**: *Given* `2.0 km` of noisy urban blocks (`σ = 1.5%`) followed by clean open-sky blocks, *When* riding continues, *Then* noisy blocks evict from the `32`-block ring and calibration locks accurately; *Given* persistent `σ = 1.5%` multipath over `15+ km` (or mid-calibration `-1.5%` deflation), *Then* `isStartLocked` remains `false`, zero alerts fire, and `persistConvergedCircumferences()` writes nothing.
* **AC-4 (Reset Parity & Legacy Compatibility)**: *Given* a locked or partially accumulated estimator, *When* `resetSession()` runs, *Then* all block/CI state resets cleanly; all existing `TST-TRK-050`, `TST-SEN-034`, `TST-SEN-036`, `TST-SEN-037`, `TST-SEN-038`, and `IF-SWE-03` tests remain 100% green.

---

## 4. Test Specification & Traceability Matrix (`TST-SEN-039`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-SEN-039.1` | Irregular/boundary-crossing steps slice proportionally into exact `250 m` blocks & lock clean rides at `2.0 km`; `NaN`/`Infinity`, `acc < 0`, GNSS teleports (`>= 250 m` / `> 45 m/s`), and out-of-range block ratios (`< 0.5` / `> 4.0 m`) rejected cleanly | `IndirectTpmsEstimatorTest` | `REQ-SEN-039.1` | Planned |
| `TST-SEN-039.2` | Exact Student-t `t_{0.975, 7}` boundary (`> 0.20%` stays unlocked, `<= 0.20%` locks) matches analytical two-pass math; moderately noisy blocks (`σ = 0.35%–0.50%`) defer lock past `2.0 km` and converge accurately (`< 0.6%` error, `0` false `LowPressure`) | `IndirectTpmsEstimatorTest` | `REQ-SEN-039.2` | Planned |
| `TST-SEN-039.3` | Urban noisy start (`8 × σ=1.5%`) evicts from `32`-block ring and locks on open road; persistent `σ=1.5%` multipath (`15+ km`), 2D AR(1) `pos_sigma=3.0 m`, and progressive `-1.5%` deflation stay unlocked (`0` alerts, `0` persisted `Devices.db`/`Equipment.db` rows) | `IndirectTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest` | `REQ-SEN-039.3` | Planned |
| `TST-SEN-039.4` | `resetSession()` clears all block/CI state; 100% legacy `TST-TRK-050`/`TST-SEN-034`/`TST-SEN-036`/`TST-SEN-037`/`TST-SEN-038` pass; `IF-SWE-03`, LoC `<= 430`, `:app:detekt` `0`, and `0` new `src/main` reads PASS | `IndirectTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, `PostWorkoutFinalizerItpmsTest`, `DualWheelTpmsEstimatorTest`, Governance Contracts | `REQ-SEN-039.4` | Planned |
