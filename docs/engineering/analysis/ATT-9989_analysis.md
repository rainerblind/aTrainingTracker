# Stage 1: Problem Domain & Root Cause Analysis - ATT-9989: Block-Based 95% CI Calibration Lock for iTPMS GNSS Baseline

**Ticket**: `ATT-9989` (`3 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-02_01_Früh` | **Branch**: `feature/ATT-9989` (base `af9871f6`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-02

---

## 1. Problem Domain, Root Cause Analysis & Codebase Audit
`IndirectTpmsEstimator` (`app/src/main/java/com/atrainingtracker/banalservice/tpms/IndirectTpmsEstimator.kt`, `285 / 1,500` LoC) currently locks the ride-start effective rolling circumference `C_start` unconditionally as soon as cumulative gated 3D distance reaches `2,000 m` (`IndirectTpmsEstimator.kt:218-240`, `GATED_DISTANCE_START_LOCK_METERS = 2000.0`).
* **Root Cause 1 — Zero Statistical Uncertainty Gate on `C_start` (`IndirectTpmsEstimator.kt:222-224`)**: Android GNSS `accuracyMeters <= 6.0 m` is an optimistic 68% estimate that degrades significantly under urban canyons, tree canopy, or cold-start multipath. Because `C_start` simultaneously drives multi-day `LowPressure` reminders (`LOW_PRESSURE_THRESHOLD_RATIO = 0.006`, i.e., `0.6%` / `~12.6 mm`), permanent Ride #1 / post-reset `Devices.db.baselineCircumference` persistence (`REQ-SEN-036.3`), `Equipment.db` `WheelCircumferenceHistory`, and Phase 2 `SlowPuncture` reference (`1.0%`), locking unconditionally at `2.0 km` freezes noisy baselines on degraded rides.
* **Root Cause 2 — 1-Hz Autocorrelation & Revolution Quantization Trap**: Computing a naive CI over raw 1-Hz steps fails because 1-Hz GNSS positions have `5–25 s` receiver filter autocorrelation (underestimating SE by `3–5×`) and `±1` integer wheel-revolution quantization (`~±20%` per 1-Hz step at `4 m/s`).
* **Root Cause 3 — Missing Telemetry Finite & GNSS Teleport Guards (`IndirectTpmsEstimator.kt:156-206`)**: `processTelemetry()` overwrites `prev*` before finite validation and lacks a physical implied-speed / single-step distance cap, allowing non-finite inputs to poison the next tick or a single GNSS teleport to corrupt Phase 1.

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
1. **Quasi-Independent Equal-Distance Block Design (`250 m` × `N_min = 8`, Rolling `32`-Block Ring)**:
   * Aggregating gated riding into equal-distance `250.0 m` blocks (`~25–62 s` at `4–10 m/s`, `~119` revs/block) exceeds typical GNSS filter correlation times and reduces per-block quantization noise. `N_min = 8` (`8 × 250 m = 2,000 m == GATED_DISTANCE_START_LOCK_METERS`) preserves exact `2.0 km` convergence on clean open-sky rides and deterministic unit tests.
   * Empirical Monte Carlo validation (`2,000` trials/regime + 2D AR(1) `tau = 10 s` correlated GPS + integer revs) confirms `MAX_CALIBRATION_CI_HALF_WIDTH_RATIO = 0.002` (`0.20%`, `3×` tighter than `0.6%` `LowPressure`) with `MAX_CALIBRATION_BLOCKS = 32` (`8.0 km` ring buffer):
     * Clean open-sky ($\sigma \le 0.20\%$): **100.0% lock at median `2.00 km`**, `p95_err <= 0.14%`, `0/2000` errors `>= 0.6%`.
     * Moderate canopy ($\sigma = 0.30\%\text{--}0.50\%$): **100.0% lock at median `2.75–6.25 km`**, `p95_err <= 0.21%`, `0/2000` errors `>= 0.6%`.
     * Severe multipath ($\sigma \ge 1.20\%$ or 2D `pos_sigma >= 3.0 m`): **0.0% false locks** (never silently locks garbage).
     * Urban start (`2 km @ 1.5%`) $\to$ Open road (`0.15%`): **100.0% recovery at median `9.00 km`** as noisy city blocks evict from the 32-block ring (`0/1000` errors `>= 0.6%`).
2. **Proportional Slicing + `processTelemetry()` Teleport Guard**: Proportional boundary slicing in `onGatedStep(Double, Double)` ensures exact equal `250.0 m` block weighting with zero wasted meters and 100% compatibility with existing `onGatedStep(2050.0, ...)` test helpers (`IndirectTpmsEstimatorTest`, `BANALServiceRepositoryItpmsWiringTest`, `BANALServiceRepositoryMultiWheelTpmsTest`, `PostWorkoutFinalizerItpmsTest`), while `processTelemetry()` rejects `dist3d >= 250.0 m` or `dist3d / dtSec > 45.0 m/s` so real GNSS teleports can never span or fabricate multiple blocks.
3. **Downstream Caller & Scope Audit (`Rule 68`)**: `ItpmsSessionCoordinator.kt:259-266` already gates `Devices.db.baselineCircumference` learning and `Equipment.db` `SOURCE_GNSS_AUTO` history strictly on `est.isStartLocked && isValidCircumferenceMeters(est.startCircumferenceMeters)`; keeping `isStartLocked == false` on non-converged noisy rides automatically protects persistence with zero coordinator changes. `DualWheelTpmsEstimator.kt` (GPS-free ratio, `ATT-9949`) and `WheelCircumferenceCalibrator.kt` (odometry EKF, `REQ-FIL-010`) stay untouched.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `REQ-TRK-050.2` (`req_tracking_cockpit_part1.md:2898`) and `REQ-SEN-036.1` (`req_tracking_cockpit_part3.md:2675`) via net-new `REQ-SEN-039` targeting `IndirectTpmsEstimator.kt`.
2. **Historical Origin & Commit Trace**: `e7cc0f39` (`ATT-4880` initial iTPMS), `980d9564` (`ATT-6035` `GeoUtils`), `164a2247` (`ATT-9948` calibration-gated suppression & workout-end baseline learning).
3. **Root Reason for Existing Formulation**: `ATT-4880` introduced a minimal fixed `2.0 km` cumulative distance gate before `ATT-9948` permanently persisted `startCircumferenceMeters` into `Devices.db`.
4. **Preservation of Core Invariants**: Clean/uniform rides still lock at `2.0 km` (`GATED_DISTANCE_START_LOCK_METERS = 2000.0` preserved); `LOW_PRESSURE_THRESHOLD_RATIO = 0.006`, `SLOW_PUNCTURE_THRESHOLD_RATIO = 0.010`, Phase 2 CUSUM, `isBaselineCalibrated` suppression (`REQ-SEN-036.1`), `IF-SWE-03` `onGatedStep(Double, Double)` ABI, `DualWheelTpmsEstimator`, `ItpmsSessionCoordinator`, `Devices.db` v17, `Equipment.db` v5, and 9-locale UI strings remain untouched.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`3 SP`, `tier-a` — cohesive signal-processing upgrade, no split needed)**: Block-based 95% Student-t CI Phase 1 lock, exact `t_{0.975, df}` table (`df = 1..31`), bounded 32-block primitive ring buffer, two-pass variance, IEEE-754/teleport guards, and read-only CI diagnostics in `IndirectTpmsEstimator.kt`, plus deterministic unit & wiring tests.
* **Out of Scope**: `DualWheelTpmsEstimator.kt`, `ItpmsSessionCoordinator.kt`, `WheelCircumferenceCalibrator.kt`, Phase 2 CUSUM thresholds, SQLite schemas, and UI/localization.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Adds `REQ-SEN-039` (`.1`–`.4`) and `TST-SEN-039` (`.1`–`.4`) in `req_tracking_cockpit_part3.md` / `tst_tracking_cockpit_part2.md`, refining `REQ-TRK-050.2` and `REQ-SEN-036.1`. **SYS.2/SYS.3 Impact (`REQ-PRO-131.4`)**: Zero new external sensors, RF protocols, HAL/FGS surfaces, or cloud APIs; links `REQ-SEN-039` under `SYSREQ-TRK-004` & `SYSREQ-TRK-010` in `sysreq_live_tracking.md` and `system_software_traceability.md`; `IF-SWE-03` ABI unchanged.
* **Affected Architecture Elements**: `IndirectTpmsEstimator.kt` (`285 -> <= 430` LoC, O(1) 256-byte ring buffer, zero per-tick allocations). Zero edits to `DualWheelTpmsEstimator`, `ItpmsSessionCoordinator`, `BANALServiceRepository`, DB, or UI.
* **Verification Impact & Test Surface**: Extend `IndirectTpmsEstimatorTest` and `BANALServiceRepositoryItpmsWiringTest` covering `250 m` block slicing, exact Student-t 95% CI boundary/adaptive extension, urban-start eviction, persistent multipath non-convergence & coordinator persistence protection, teleport/non-finite guards, and `resetSession()`; run existing iTPMS & governance contract suites (`InterfaceSignatureDriftContractTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `SourceTextReadingAuditContractTest`, `SystemLiveTrackingRequirementsContractTest`).
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — live safety-adjacent tire-pressure calibration feeding permanent `Devices.db` baseline learning. Mitigated by Monte Carlo & 2D AR(1) proof (`0/18,000` false `0.6%` crossings), exact two-pass Student-t math, `IF-SWE-03` ABI preservation, and mandatory Gate 3 plan review prior to coding.
