# Stage 3: Implementation Plan - ATT-10386: Suppress Polar H10 Vertical Oscillation During Walking (< 130 spm)

**Ticket**: `ATT-10386` (`2 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-09_03_Nacht` | **Branch**: `feature/ATT-10386` (base `f4fb4f32`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-10  
**Requirement Mapping**: `REQ-SET-116` (`REQ-SET-116.2`) | **Test Mapping**: `TST-SET-118` (`TST-SET-118.1`, `TST-SET-118.2`)

---

## 1. Architecture, DSP Design & Machine-Checkable LoC Budgets (`SWE.2` / `SWE.3`)
* **Layering & 200 Hz Zero-Allocation Compliance**: Pure-Kotlin DSP strictly inside `PolarH10RunningDynamicsEstimator.kt` (invoked under `PolarOnlineStreamingBridge.cadenceEstimatorLock`). Both `computeEffectiveCadenceSpm(stepIntervalMs: Long)` and `suppressVo()` perform O(1) primitive arithmetic with **zero heap allocations** and **zero public API changes** (`PolarOnlineStreamingBridge.kt:236` already forwards `null` via `mVerticalOscillationSensor?.newValue(voCm)`).
* **Unified Walking Gate & Edge-Case Semantics**:
  * Extract shared `private fun computeEffectiveCadenceSpm(stepIntervalMs: Long): Double`: computes `stepCadenceSpm = MILLIS_PER_MINUTE / stepIntervalMs.toDouble()`, returning `0.5 * (externalCadenceStepsPerMin + stepCadenceSpm)` when `externalCadenceStepsPerMin > 0.0`, else `stepCadenceSpm`.
  * In `onNewStepPeak(peakIdx: Int)`: guard `prevStepPeakSampleIdx >= 0 && totalPushed - prevStepPeakSampleIdx < HISTORY_CAPACITY` (preventing wrapped ring-buffer timestamps), compute `stepIntervalMs = historyTsMs[peakIdx % HISTORY_CAPACITY] - historyTsMs[prevStepPeakSampleIdx % HISTORY_CAPACITY]`, and when `stepIntervalMs in MIN_STEP_INTERVAL_MS..MAX_STEP_INTERVAL_MS` (`240L..900L`, matching `analyzeCompletedStancePeak()` and ATT Fused `SmartphoneRunningDynamicsEstimator.onNewStepPeak()`): if `computeEffectiveCadenceSpm(stepIntervalMs) < WALKING_CADENCE_CUTOFF_SPM` (`130.0`), call `suppressVo()`, else call `integrateVerticalOscillationCm(prevStepPeakSampleIdx, peakIdx)?.let(::publishRollingVo)`.
  * Add `private fun suppressVo()` mirroring `suppressGct()` (`L413-419`): capture `val hadValue = latestVerticalOscillationCm != null`, call `clearVoWindow()` (`voHead = 0; voCount = 0; latestVerticalOscillationCm = null`), and invoke `onVerticalOscillation(null)` strictly `if (hadValue)` — ensuring immediate single `null` transition without redundant `null` callback spam across consecutive walking steps, and guaranteeing an empty 6-step `voWindow` for clean post-walk recovery.
  * Reuse `computeEffectiveCadenceSpm(stepIntervalMs)` inside `analyzeCompletedStancePeak(peakIdx)` (`L321-326`) for single-source-of-truth parity (`coding_standards.md` §1.1).
* **Living Architecture & Detailed Design (`REQ-PRO-114`, `Rule 8.8`)**: Zero edits to `docs/architecture/detailed_design/*.md` or `interfaces.md` (`PolarH10RunningDynamicsEstimator` public ABI unchanged); clarify `< 130 spm` VO+GCT walking suppression in `docs/architecture.md:180`.

| Target Production File (`app/src/main/java/...`) | Current LoC | Target LoC Cap | Change Summary |
| :--- | :---: | :---: | :--- |
| `com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarH10RunningDynamicsEstimator.kt` | 546 | <= 580 | Shared `computeEffectiveCadenceSpm()`, ring-guarded `< 130.0 spm` VO gate in `onNewStepPeak()`, symmetric `suppressVo()`, KDoc sync |

---

## 2. UI Consistency (`docs/design_guidelines.md`) & Upgrade-Path Behaviour (§5.6)
* **UI Consistency**: `N/A` — zero Compose, View, drawable, or string edits (`Localization Parity: N/A`).
* **Upgrade-Path Behaviour**: Zero SQLite schema changes or historical workout recomputation. Live Polar H10 runs immediately suppress `VERTICAL_OSCILLATION` to `null` (`--` in cockpit, clean gap in graph) during walking (`< 130.0 spm`), matching Polar H10 GCT and ATT Fused.

---

## 3. System Invariants & Preserved Contracts
1. Running (`>= 130.0 spm`) VO (`5.0..13.0 cm` bounds, 6-step rolling window, drift-free detrended double integration) and GCT (`140..400 ms`) outputs remain bit-for-bit identical.
2. Standstill clearing (`>= 2.5 s`, `clearStandstill()`), `reset()`, `resetForGap()`, `200 Hz` (`avgDtMs <= 7.5 ms`) guard, `PolarOnlineStreamingBridge`, `PolarLiveRunningCadenceEstimator`, `FitFileWriter` (`cm * 10f -> mm`), DB schemas, and 9-locale strings remain untouched.
3. **Strict Code Lock (`Rule 4.1`)**: Zero `app/src/` modifications until Gate 3 passes and `check-gate <IMPL_PLAN_SUBTASK_KEY>` exits `0`.

---

## 4. Atomic Stage 4 Implementation Sequence
* **Step 0 — Gate 3 Code Lock Verification (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm `GATE_PASSED` (`exit 0`) before touching `app/src/`.
* **Step 1 — Walking VO Suppression in `PolarH10RunningDynamicsEstimator.kt` (`REQ-SET-116.2`)**:
  * Add `computeEffectiveCadenceSpm(stepIntervalMs: Long): Double` and `suppressVo()` (mirroring `suppressGct()`).
  * Update `onNewStepPeak()` with `totalPushed - prevStepPeakSampleIdx < HISTORY_CAPACITY`, `stepIntervalMs in MIN_STEP_INTERVAL_MS..MAX_STEP_INTERVAL_MS`, and `< WALKING_CADENCE_CUTOFF_SPM` -> `suppressVo()` gate; refactor `analyzeCompletedStancePeak()` to call `computeEffectiveCadenceSpm()`.
  * Update class/property KDocs (`L36-41`, `L91`, `L101`) and clarify `docs/architecture.md:180` (`Version` bump + Change History). Keep `PolarH10RunningDynamicsEstimator.kt <= 580` LoC, `<= 120` chars/line, `0` Detekt issues.
* **Step 2 — Comprehensive JVM Unit Tests (`PolarH10RunningDynamicsEstimatorTest.kt`, `TST-SET-118.2`)**:
  * Extend existing `testWalkingBelow130Spm_suppressesGctCleanly` (or add focused `@Test` methods tagged `// TST-SET-118.2`) verifying: (1) immediate VO + GCT suppression below `130.0 spm` WITH `setCurrentCadenceStepsPerMin(108.0)` and WITHOUT external cadence (`externalCadenceStepsPerMin == 0.0`); (2) single `onVerticalOscillation(null)` emission on run->walk transition with **zero redundant `null` emissions** across subsequent walking steps; (3) exact cutoff boundary `129.9 spm` (suppressed, e.g., `500 ms` step `120.0` + external `139.8`) vs `130.0 spm` (published, `500 ms` step `120.0` + external `140.0`); (4) clean post-walk 6-step recovery (high-amplitude `11.5 cm` walk suppressed -> resumed `175 spm`, `7.0 cm` run converges immediately to `~7.0 cm` with zero stale walking bias); (5) standstill (`>= 2.5 s`) and running (`150–195 spm`) invariance.
  * Run locked incremental Tier 1 Gradle verification (`Rule 7.5`, never `--rerun-tasks`):
    ```bash
    ./gradlew :app:testDebugUnitTest --rerun \
      --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarH10RunningDynamicsEstimatorTest" \
      --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOnlineStreamingBridgeTest" \
      --tests "com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarDualImuBoundedHeapStressTest" \
      --tests "*ArchitectureConformanceContractTest" --tests "*InterfaceSignatureDriftContractTest" \
      --tests "*DetailedDesignParityContractTest" :app:detekt :app:assembleDebug
    ```
* **Step 3 — Stage 5 Evidence Bundle, Living Docs Promotion & Walkthrough**: Run `tools/auto_gate.py --ticket ATT-10386 --tier tier-a --write-bundle --advance-jira`, promote `REQ-SET-116` & `TST-SET-118` to `[Verified]` with verbatim test evidence, sync indexes, and write `docs/engineering/walkthroughs/ATT-10386_walkthrough.md`.

---

## 5. Requirement-to-Step & Test Traceability Matrix
| Requirement | Plan Step(s) | Target File(s) | Test Case | Test Suite(s) |
| :--- | :---: | :--- | :---: | :--- |
| `REQ-SET-116.2` (Running VO/GCT & tilt invariance) | Steps 1, 2 | `PolarH10RunningDynamicsEstimator.kt` | `TST-SET-118.1` | `PolarH10RunningDynamicsEstimatorTest` |
| `REQ-SET-116.2` (`< 130.0 spm` VO+GCT suppression, boundary, recovery & standstill) | Steps 1, 2, 3 | `PolarH10RunningDynamicsEstimator.kt`, `docs/architecture.md`, Living Docs | `TST-SET-118.2` | `PolarH10RunningDynamicsEstimatorTest`, `PolarOnlineStreamingBridgeTest`, `PolarDualImuBoundedHeapStressTest`, Contract Suites |
