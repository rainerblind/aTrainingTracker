# Stage 3 Implementation Plan: ATT-10480 — Fix Smartphone Waist-Belt `GROUND_CONTACT_TIME` Uphill/Low-Amplitude Collapse & Inverted Speed/Slope Correlation

**Ticket**: [ATT-10480](https://atrainingtracker.atlassian.net/browse/ATT-10480) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-087` (`.1`–`.3`) | **Tests**: `TST-FIL-087` (`.1`–`.3`) | **Revision**: `Rev 1` (Gate 3 `ATT-10543` R1–R3 resolved) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Author**: AI Agent 1 (Lane 2 Author) | **Date**: 2026-12-14

---

## 1. SWE.2 / SWE.3 Architectural Decomposition & Mathematical Design
* **1A. Physically Anchored Free-Fall Stance Boundary Detector (`SmartphoneRunningDynamicsDsp.kt`, `REQ-FIL-087.1`, `.2`)**:
  * Retain `STANCE_LPF_HZ = 8.0 Hz` (`5.7 g` hip-belt heel-strike spike rejection & rear-hip mid-stance bridging), zero-allocation 100-Hz hotpath, `MIN_STANCE_AMPLITUDE_MPS2 = 6.0`, `MIN_VALID_GCT_MS..MAX_VALID_GCT_MS` (`140.0..400.0 ms`), `StanceDetectionResult` (`icIdx`, `peakIdx`, `toIdx`, `gctMs`, `valid`), and `integrateVerticalOscillationCm` (`VO` untouched).
  * Replace amplitude-coupled `STANCE_BOUNDARY_FRACTION = 0.12` (`floor + 0.12 * amplitude`) with named physical constants and a pure, zero-allocation helper `computeStanceBoundaryThreshold(aPeak: Double, floor: Double): Double`:
    * `STANCE_PHYSICAL_FLOOR_FRACTION = 0.755` (`targetThreshold = 0.755 * effectiveFloor`, strictly independent of `aPeak`),
    * `STANCE_SUB_FREEFALL_WHIP_DAMPING = 0.62` (`effectiveFloor = -GRAVITY_MPS2` for `floor >= -GRAVITY_MPS2`; `-GRAVITY_MPS2 + (1.0 - 0.62) * (floor + GRAVITY_MPS2)` for `floor < -GRAVITY_MPS2` — `C^0`-continuous at `-g`, preventing shallow uphill troughs from lifting threshold and preventing sub-freefall downhill/elastic-whip troughs from dragging threshold downward),
    * `STANCE_MIN_FLOOR_MARGIN_FRACTION = 0.060` (`minReachable = floor + 0.060 * (aPeak - floor)`, ensuring clean IC/TO crossing on extreme low-flight uphill waveforms),
    * `STANCE_PEAK_CLEARANCE_MPS2 = 0.5` (`maxReachable = aPeak - 0.5`, unconditionally ensuring `threshold < aPeak`),
    * **Direct-Caller Non-Finite & Clamp-Interval Guard (`R1`)**: Return `Double.NaN` whenever `!aPeak.isFinite() || !floor.isFinite()`, `amplitude = aPeak - floor` is non-finite (overflow), or `minReachable > maxReachable` (covering both `aPeak <= floor` and degenerate `amplitude < 0.5 / 0.94 ≈ 0.5319 m/s²`); otherwise `return max(minReachable, min(targetThreshold, maxReachable))`.
  * Harden `detectStanceDuration()` with Detekt `ComplexCondition`-compliant (`<= 3`-operand, `R2`) finite/amplitude guards (`val inputsFinite = aPeak.isFinite() && floor.isFinite() && amplitude.isFinite(); if (!inputsFinite || amplitude < MIN_STANCE_AMPLITUDE_MPS2) return false`) plus `!threshold.isFinite()` prior to crossing search, preserving sub-sample linear interpolation (`interpolateLeftCrossingMs` / `interpolateRightCrossingMs`) and `[icIdx..peakIdx..toIdx]` population for `SmartphoneGroundContactBalanceEstimator`.
* **1B. Estimator KDoc & SWE.3 Living Detailed Design Sync (`SmartphoneRunningDynamicsEstimator.kt`, `docs/architecture/detailed_design/fusion_ekf.md`)**:
  * Update `SmartphoneRunningDynamicsEstimator.kt` class KDoc (`line 38`) to document the physically anchored free-fall (`-g`) stance threshold (`REQ-FIL-087.1`, `0` runtime/behavioral changes to cadence/carriage/ROTVEC/VO/GCTB logic).
  * Update `docs/architecture/detailed_design/fusion_ekf.md` (`REQ-PRO-114`, `R3`): add `REQ-FIL-087` to `Requirement Trace`, update `SmartphoneRunningDynamicsDsp` unit LoC, **explicitly replace stale `STANCE_BOUNDARY_FRACTION = 0.12` on `fusion_ekf.md:117` with `computeStanceBoundaryThreshold` (`0.755`, `0.62`, `0.060`, `0.5`)** and add `TST-FIL-087.1`–`.3` to the verification row, and append Change History entry (`DetailedDesignParityContractTest` parity).
  * **UI Consistency**: `N/A - 0 UI/string/DB changes`.

---

## 2. Target LoC Budgets & Detekt Compliance (`REQ-PRO-129.2`, 1 File Per Row)
| File (`app/src/main/...`) | Current LoC | Target LoC Ceiling | Planned Responsibility & Detekt Margin |
| :--- | ---: | :--- | :--- |
| `banalservice/odometry/SmartphoneRunningDynamicsDsp.kt` | `468` | `<= 495` (cap `1,500`) | `computeStanceBoundaryThreshold()` + physical constants + finite guards (`12/30` non-private funcs) |
| `banalservice/odometry/SmartphoneRunningDynamicsEstimator.kt` | `524` | `<= 526` (cap `1,500`) | KDoc sync only (`0` new functions, `0` runtime diff) |
| `banalservice/odometry/SmartphoneGroundContactBalanceEstimator.kt` *(untouched)* | `314` | `<= 314` (strict `0` diff) | Preserves Mode A/B GCTB & `StanceDetectionResult` consumer |
| `banalservice/devices/AttFusedRunningDynamicsController.kt` *(untouched)* | `262` | `<= 262` (strict `0` diff) | Preserves leaf-locked `rdLock` & Rule-52 registration |
| `banalservice/devices/bluetooth_le/polar/PolarH10RunningDynamicsEstimator.kt` *(untouched)* | `636` | `<= 636` (strict `0` diff) | Preserves 200-Hz Polar H10 ground truth (`0.168`) |
| `banalservice/odometry/PhoneCarriageClassifier.kt` *(untouched)* | `1,434` | `<= 1,434` (strict `0` diff) | Preserves `RUN_WAIST_HIP` classification & `0` leaks |
| `trainingtracker/database/ErtsRunningDynamicsRecomputer.kt` *(untouched)* | `295` | `<= 295` (strict `0` diff) | Preserves ERTS RD & per-lap aggregation |

---

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (Gate 3 Lock Verification — `Rule 4.1`)**: Execute `python3 tools/jira_util.py check-gate ATT-10543` and confirm exit `0` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 1 (Physics-Anchored Threshold in `SmartphoneRunningDynamicsDsp.kt` & KDoc in `SmartphoneRunningDynamicsEstimator.kt` — `REQ-FIL-087.1`)**: Implement `computeStanceBoundaryThreshold(aPeak, floor)` with `R1` `Double.NaN` contract (`!finite`, overflow, `minReachable > maxReachable`), constants (`0.755`, `0.62`, `0.060`, `0.5`), and `R2` decomposed `<= 3`-operand finite guards in `detectStanceDuration()`; sync KDoc in `SmartphoneRunningDynamicsEstimator.kt`.
3. **Step 2 (Unit, Hilly-Trail & 180° Yaw Tests in `SmartphoneRunningDynamicsEstimatorTest.kt` — `REQ-FIL-087.1`, `.2`)**: Add `@Tst("TST-FIL-087.1")` (`computeStanceBoundaryThreshold` continuity/pinning/whip-damping/clamps + direct `Double.NaN` assertions for non-finite inputs, `aPeak - floor` overflow, `aPeak <= floor`, and degenerate `amplitude < 0.5 / 0.94`) and `@Tst("TST-FIL-087.2")` (9-segment synthetic hilly trail uphill `235..265 ms`, `rV < -0.50`, `rSlp > +0.50`, `rTruth > +0.80`, plus 180° inward/outward yaw `|ΔGCT| <= 0.5 ms`, `|ΔVO| <= 0.1 cm`).
4. **Step 3 (Multi-Carriage Paired Corpus Replay in `OfflineTelemetryReplayHarnessTest.kt` — `REQ-FIL-087.3`)**: Add `@Tst("TST-FIL-087.3")` verifying always-on synthetic hilly trail replay + conditional real paired captures `#9` (`2026-12-09_195501`), `#8` (`2026-12-07_173436`), `#55` (`2026-11-26_162202`), and `2026-12-12_135458`, plus existing `#47`/`#46`/GCTB assertions.
5. **Step 4 (SWE.3 Sync, Static Analysis & Evidence Bundle)**: Sync `docs/architecture/detailed_design/fusion_ekf.md` (explicitly replacing `STANCE_BOUNDARY_FRACTION = 0.12` on `fusion_ekf.md:117` with `computeStanceBoundaryThreshold` `0.755 / 0.62 / 0.060 / 0.5`, `R3`), run Tier-1 `--rerun` tests + `:app:detekt` + `verify_requirement_governance.py`, and generate SHA-256 bundle via `tools/auto_gate.py --ticket ATT-10480 --tier tier-a --write-bundle`.

---

## 4. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: Uphill/low-amplitude minimal-flight (`floor > -g`, `VO ~ 6–7 cm`) stays in `235..265 ms` without collapsing; physiological speed (`r < 0`) and slope (`r > 0`) signs hold across front and rear waist belts; 180° inward/outward yaw invariance (`|ΔGCT| <= 0.5 ms`) preserved; `STANCE_LPF_HZ = 8.0 Hz`, zero-alloc 100-Hz hotpath, `MIN_STANCE_AMPLITUDE_MPS2 = 6.0`, `140..400 ms` bounds, `RUN_WAIST_HIP` + `>= 130 spm` double gate, `0` `nonWaistLeaks`, `VO` (`integrateVerticalOscillationCm`), `GCTB` (`StanceDetectionResult`), `PolarH10RunningDynamicsEstimator`, `PhoneCarriageClassifier`, and `0` UI/string/DB edits preserved; zero island components (`Rule 81`, single live caller `SmartphoneRunningDynamicsEstimator.kt:403`).
* **Concurrency & Dispatcher Ownership**: `SmartphoneRunningDynamicsDsp` is a stateless pure-Kotlin `object` with zero mutable fields or allocations; `detectStanceDuration()` executes strictly synchronously on the caller's sensor thread inside `AttFusedRunningDynamicsController.rdLock` (leaf lock, zero nested locks or dispatcher switches).
* **Failure & Rollback Behavior**: Any non-finite `aPeak`, `floor`, `amplitude`, `threshold`, or `rawGctMs`, sub-threshold `amplitude < 6.0 m/s²`, or out-of-range `rawGctMs !in 140.0..400.0` clears `outResult` and returns `false` without mutating `gctWindow` or publishing stale values; changes are isolated to `feature/ATT-10480` for trivial single-commit revert.
* **Explicit Test Contract & `@Tst` Linkage (`3` `@Tst("TST-FIL-087.*")` methods + existing RD/H10/GCTB/corpus/contract suites)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsEstimatorTest" --tests "com.atrainingtracker.banalservice.devices.AttFusedRunningDynamicsTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10RunningDynamicsEstimatorTest" --tests "com.atrainingtracker.banalservice.replay.OfflineTelemetryReplayHarnessTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest"`
