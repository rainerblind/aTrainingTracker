# Stage 3 Implementation Plan: ATT-10627 — Improve Smartphone Hip-Belt GCT Step-to-Step Correlation & Calibrate Waist-vs-Chest VO Offset

**Ticket**: [ATT-10627](https://atrainingtracker.atlassian.net/browse/ATT-10627) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-079` (`.1`–`.2`), `REQ-FIL-087` (`.1`, `.3`) | **Tests**: `TST-FIL-079` (`.1`–`.3`), `TST-FIL-087` (`.1`, `.3`) | **Code Lock**: Active (`0` edits in `app/src/`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-17

---

## 1. SWE.2 / SWE.3 Architectural Decomposition & Mathematical Design
* **1A. Shared Carriage-Rigidity Transfer & Exact-Period Cavagna GCT (`SmartphoneRunningDynamicsDsp.kt`, `REQ-FIL-079.2`, `REQ-FIL-087.1`)**:
  * Extract zero-alloc `computeStepHarmonicRatio(historyDynMps2, startIdx, count): Double` (exact `n = count - 1` Parseval DFT) shared by VO and GCT (`coding_standards.md` §1.1 DRY), keeping `dampElasticBeltWhipVo` & `computeStanceBoundaryThreshold` intact for direct unit-test compatibility.
  * Add `computeWhipRegimeWeight(hiRatioEma: Double): Double`: `C^0` linear ramp over `[0.72, 0.84] -> [0.0, 1.0]` (`0.0` on non-finite inputs).
  * Add `calibrateWaistVoCm(rawVoCm: Double, stepHiRatio: Double, hiRatioEma: Double): Double`: blends `(1 - w) * (rawVoCm * 1.070) + w * (rawVoCm / (1.0 + 0.94 * max(0.0, stepHiRatio - 0.60)))` (`Double.NaN` on non-finite inputs). Rigid front belts (`hiEma <= 0.72`) receive `+7.0%` pelvis-to-sternum calibration without whip clipping; loose rear pockets (`hiEma >= 0.84`) retain `ATT-10361`'s gentle instantaneous whip slope.
  * Extend `detectStanceDuration(...)` with backward-compatible default params (`stepIntervalMs: Double = approxStepSamples * GRID_STEP_MS.toDouble()`, `whipRegimeWeight: Double = 0.0`): compute physical Cavagna positive-impulse GCT directly from exact `stepIntervalMs` (`whipDiv = 1.0 + w * 0.55`, `gEff = g + (1.0 - w) * min(1.0, 0.80 * max(0.0, -floor - g))`, `impGctMs = stepIntervalMs - (0.83 / whipDiv) * 1000.0 * (posImpulse / gEff)`), eliminating asymmetric `0.95/0.42` threshold-switching variance while keeping `outBalanceResult` (`0.12`-relative & `0.30` mid-flank) 100% decoupled for `SmartphoneGroundContactBalanceEstimator`.
* **1B. Growing-to-150-Step Carriage-Rigidity EMA Wiring (`SmartphoneRunningDynamicsEstimator.kt`, `REQ-FIL-079.2`, `REQ-FIL-087.1`)**:
  * Track `hiRatioEma`, `hiRatioCount` (`alpha = 1.0 / min(hiRatioCount, 150)`, input clamped `<= 1.35`) per valid running step (`>= 130 spm`), resetting both cleanly on `resetStreamState()`, standstill (`>= 2.5 s`), carriage exit, and walking `< 130 spm` so re-pocketing re-anchors immediately. Wire exact `stepIntervalMs.toDouble()` and `computeWhipRegimeWeight(hiRatioEma)` into `detectStanceDuration(...)` and `calibrateWaistVoCm(...)` (`Rule 61`).
* **1C. Harmonized 200-Hz Cavagna Positive-Impulse GCT (`PolarH10RunningDynamicsEstimator.kt`, `REQ-FIL-079.1`)**:
  * Add zero-alloc `stanceLpf = BiquadSection.lowPass(FS_200_HZ, 8.0)` and `historyStanceLpfMps2 = DoubleArray(HISTORY_CAPACITY)` (reset in `resetStreamState()`).
  * In `detectStanceDurationMs(peakIdx, stepIntervalMs, approxStepSamples)`: retain existing `0.168`-relative `historySmoothMps2` crossings (`lastStanceIcIdx`/`lastStanceToIdx` + `rawBalanceGctMs`) exclusively for `balanceTracker.onStance(...)` (`TST-SET-149` untouched), and compute harmonized physical GCT from `historyStanceLpfMps2` positive impulse around the local 8-Hz peak in `[peakIdx - 20 .. peakIdx + 8]`: `stepIntervalMs - 0.745 * 1000.0 * (posImpulse / g)` (finite-guarded, `MIN_STANCE_AMPLITUDE_MPS2 = 6.0`, `140..400 ms`).
* **1D. SWE.3 Living Detailed Design Sync (`docs/architecture/detailed_design/fusion_ekf.md`)**: Update `SmartphoneRunningDynamicsDsp`, `SmartphoneRunningDynamicsEstimator`, and Polar H10 GCT parity notes + Change History (`REQ-PRO-114`, `DetailedDesignParityContractTest`). **UI Consistency**: `N/A - 0 UI/string/DB changes`.

---

## 2. Zero-Overfitting Cross-Session Empirical Validation (6 Paired Pixel 10 + Polar H10 Runs)
| Session (Carriage) | GCT Bias | GCT MAE | GCT `r(P,H)` | `rV / rSlp` | VO Bias | VO MAE | VO `r(P,H)` |
| :--- | ---: | ---: | ---: | :---: | ---: | ---: | ---: |
| `2026-12-16_182445` (front belt, primary) | `+0.8 ms` | `6.0 ms` | **`+0.908`** | `−0.58/+0.40` | `−0.06 cm` | `0.38 cm` | **`0.899`** |
| `2026-12-14_164520` (front belt, **held-out**) | `−1.7 ms` | `4.8 ms` | **`+0.960`** | `−0.54/+0.62` | `−0.02 cm` | `0.35 cm` | **`0.941`** |
| `2026-12-12_135458` (`8486` front belt) | `+5.5 ms` | `6.6 ms` | **`+0.901`** | `−0.56/+0.42` | `−0.44 cm` | `0.50 cm` | **`0.923`** |
| `2026-12-09_195501` (`#9` front pocket) | `−0.5 ms` | `3.9 ms` | **`+0.972`** | `−0.48/+0.53` | `−0.06 cm` | `0.28 cm` | **`0.957`** |
| `2026-12-07_173436` (`#8` rear whip pocket) | `−0.6 ms` | `6.7 ms` | **`+0.855`** | `−0.25/+0.42` | `+0.52 cm` | `0.61 cm` | **`0.835`** |
| `2026-11-26_162202` (`#55` vs static CSV) | `+3.1 ms` | `14.2 ms` | `mean 256 ms` | `−0.55/+0.50` | `+0.13 cm` | `0.32 cm` | **`0.942`** |

---

## 3. Target LoC Budgets & Detekt Compliance (`REQ-PRO-129.2`, 1 File Per Row)
| File (`app/src/main/...`) | Current LoC | Target LoC Ceiling | Planned Responsibility & Detekt Margin |
| :--- | ---: | :--- | :--- |
| `banalservice/odometry/SmartphoneRunningDynamicsDsp.kt` | `525` | `<= 565` (cap `1,500`) | Shared `computeStepHarmonicRatio`, `computeWhipRegimeWeight`, `calibrateWaistVoCm`, exact-period Cavagna GCT (`<= 27/30` funcs) |
| `banalservice/odometry/SmartphoneRunningDynamicsEstimator.kt` | `526` | `<= 560` (cap `1,500`) | Growing-to-150 `hiRatioEma` tracking/resets + exact `stepIntervalMs` / `whipRegimeWeight` wiring (`<= 13/30` funcs) |
| `banalservice/devices/bluetooth_le/polar/PolarH10RunningDynamicsEstimator.kt` | `636` | `<= 685` (cap `1,500`) | Zero-alloc `8.0 Hz` `stanceLpf` + Cavagna positive-impulse GCT decoupled from `balanceTracker` (`<= 4/30` funcs) |
| `banalservice/odometry/SmartphoneGroundContactBalanceEstimator.kt` *(untouched)* | `402` | `<= 402` (strict `0` diff) | Preserves Mode A / Mode B-Sym GCTB |
| `banalservice/devices/bluetooth_le/polar/PolarH10GroundContactBalanceTracker.kt` *(untouched)* | `228` | `<= 228` (strict `0` diff) | Preserves `TST-SET-149` H10 GCTB |
| `banalservice/odometry/PhoneCarriageClassifier.kt` *(untouched)* | `1,434` | `<= 1,434` (strict `0` diff) | Preserves `RUN_WAIST_HIP` & `0` leaks |

---

## 4. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (Gate 3 Lock Check — `Rule 4.1`)**: Run `python3 tools/jira_util.py check-gate <GATE3_SUBTASK_KEY>` and confirm exit `0` (`GATE_PASSED`) before any `app/src/` edits.
2. **Step 1 (`SmartphoneRunningDynamicsDsp.kt` & `SmartphoneRunningDynamicsEstimator.kt`)**: Implement `computeStepHarmonicRatio`, `computeWhipRegimeWeight`, `calibrateWaistVoCm`, exact-period Cavagna `detectStanceDuration` (preserving `outBalanceResult` & `computeStanceBoundaryThreshold`), and growing-to-150 `hiRatioEma` with clean resets.
3. **Step 2 (`PolarH10RunningDynamicsEstimator.kt`)**: Add zero-alloc `8.0 Hz` `stanceLpf` + `historyStanceLpfMps2` (reset in `resetStreamState()`) and harmonized Cavagna positive-impulse GCT (`0.745`) while routing decoupled `0.168`-relative `rawBalanceGctMs` + `lastStanceIcIdx`/`lastStanceToIdx` to `balanceTracker.onStance(...)`.
4. **Step 3 (Unit Tests — `SmartphoneRunningDynamicsEstimatorTest.kt`, `PolarH10RunningDynamicsEstimatorTest.kt`)**: Update `TST-FIL-079.2` & `TST-FIL-087.1` assertions for carriage-rigidity VO calibration, exact-period Cavagna GCT, whip scaling, and reset hygiene; add `@Tst("TST-FIL-079.1")` Polar H10 uphill/downhill Cavagna impulse & decoupled-balance test; confirm all existing `TST-FIL-067`, `TST-FIL-080`, `TST-FIL-087.2`, `TST-FIL-089`, `TST-SET-118`, `TST-SET-124`, `TST-SET-149` tests pass.
5. **Step 4 (Corpus Replay — `OfflineTelemetryReplayHarnessTest.kt`)**: Extend `@Tst("TST-FIL-087.3")` with conditional `2026-12-16_182445` & `2026-12-14_164520` (`GCT r >= 0.55`, `MAE <= 8.0 ms`, `|bias| <= 5.0 ms`, `VO |bias| <= 0.40 cm`, `MAE <= 0.55 cm`, `r >= 0.89`, `0` leaks) and tightened `r >= 0.55` on `#8`/`#9`/`12-12`.
6. **Step 5 (SWE.3 Sync, Static Analysis & Evidence Bundle)**: Sync `docs/architecture/detailed_design/fusion_ekf.md`, run Tier-1 `--rerun` unit/corpus/contract suites + `:app:detekt` (`0`) + `verify_requirement_governance.py`, and generate SHA-256 bundle via `tools/auto_gate.py --ticket ATT-10627 --tier tier-a --write-bundle`.

---

## 5. Pre-Submission Architectural Self-Check (`ATT-10186`)
* **Invariants**: `STANCE_LPF_HZ = 8.0 Hz`, zero-alloc `100 Hz`/`200 Hz` hotpaths, `MIN_STANCE_AMPLITUDE_MPS2 = 6.0`, `140..400 ms` GCT / `5.0..13.0 cm` VO bounds, `RUN_WAIST_HIP` + `>= 130 spm` double gate (`0` leaks across walking/stationary/cycling/handheld/armband), `180°` yaw invariance (`<= 0.5 ms`), decoupled `outBalanceResult` & `PolarH10GroundContactBalanceTracker` (`0` GCTB regression), and `0` UI/string/DB edits preserved; zero island components (`Rule 81`).
* **Concurrency & Dispatcher Ownership**: `SmartphoneRunningDynamicsDsp` remains a stateless zero-alloc Kotlin `object`; `SmartphoneRunningDynamicsEstimator` (`hiRatioEma`/`hiRatioCount`) executes strictly under caller's `AttFusedRunningDynamicsController.rdLock` leaf lock; `PolarH10RunningDynamicsEstimator` (`stanceLpf`/`historyStanceLpfMps2`) executes strictly on the serialized Polar ACC stream callback (zero nested locks or dispatcher hops).
* **Failure & Rollback Behavior**: Any non-finite sample, `stepIntervalMs <= 0`, `amplitude < 6.0 m/s²`, or out-of-range `VO`/`GCT` returns `Double.NaN` / `false` without mutating rolling windows or `hiRatioEma`; standstill (`>= 2.5 s`), walking (`< 130 spm`), gap (`> 500 ms`), or carriage exit resets `hiRatioEma`/`hiRatioCount` cleanly; isolated to `feature/ATT-10627` for trivial revert.
* **Explicit Test Contract & `@Tst` Linkage (`TST-FIL-079.*`, `TST-FIL-087.*` + RD/H10/GCTB/corpus/contract suites)**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.banalservice.odometry.SmartphoneRunningDynamicsEstimatorTest" --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10RunningDynamicsEstimatorTest" --tests "com.atrainingtracker.banalservice.devices.AttFusedRunningDynamicsTest" --tests "com.atrainingtracker.banalservice.replay.OfflineTelemetryReplayHarnessTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest"`
