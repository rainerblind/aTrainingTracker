# Stage 5: Verification & Walkthrough - ATT-10386: Suppress Polar H10 Vertical Oscillation During Walking (< 130 spm)

**Ticket**: `ATT-10386` (`2 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-10_01_Früh` (carryover from `2026-12-09_03_Nacht`) | **Branch**: `feature/ATT-10386` (base `710526f0`) | **Gate 3**: `ATT-10396` (`PASS`)  
**Requirement Mapping**: `REQ-SET-116` (`REQ-SET-116.2`, `[Verified]`) | **Test Mapping**: `TST-SET-118` (`TST-SET-118.1`, `TST-SET-118.2`, `[Verified]`) | **Date**: 2026-12-10

---

## 1. Implementation Summary
* **`PolarH10RunningDynamicsEstimator.kt` (`566 / 580` LoC, `0` Detekt issues, `0` new Kotlin warnings)**:
  * Extracted shared zero-allocation `computeEffectiveCadenceSpm(stepIntervalMs: Long): Double` (`0.5 * (externalCadenceStepsPerMin + stepCadenceSpm)` when `externalCadenceStepsPerMin > 0.0`, else `stepCadenceSpm`) reused by both VO and GCT paths (`coding_standards.md` §1.1).
  * Extracted `analyzeCompletedVoStep(prevPeakIdx, peakIdx)` invoked from `onNewStepPeak(peakIdx)` with ring-buffer wrap guard (`totalPushed - prevPeakIdx < HISTORY_CAPACITY`) and `stepIntervalMs in MIN_STEP_INTERVAL_MS..MAX_STEP_INTERVAL_MS` (`240L..900L`) parity with `analyzeCompletedStancePeak()` and ATT Fused (`SmartphoneRunningDynamicsEstimator`).
  * Added `suppressVo()` mirroring `suppressGct()`: clears the 6-step `voWindow` (`voHead = 0; voCount = 0; latestVerticalOscillationCm = null`) and emits `onVerticalOscillation(null)` strictly once if a value was previously active (preventing redundant `null` spam across consecutive walking steps while ensuring clean post-walk 6-step recovery).
  * Synchronized KDocs (`L36-41`, `L91`, `L101`) and `docs/architecture.md` (`v1.0.100`, §3.4). Zero UI, DB, `strings*.xml`, `PolarOnlineStreamingBridge`, or `FitFileWriter` edits.

---

## 2. Verification & Evidence (`TST-SET-118.1`, `TST-SET-118.2`)
* **Machine-Generated Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10386/`](../test_evidence/tickets/ATT-10386/evidence_summary.json) (generated via `tools/auto_gate.py --ticket ATT-10386 --tier tier-a --base-ref sprint/2026-12-10_01_Früh --write-bundle --advance-jira`).
* **Tier 1 Targeted Unit, Contract & Static Verification (`111/111 PASS`, `0` fail/err/skip)**:

| Suite / Check | Result | Verified Scope |
| :--- | :---: | :--- |
| `PolarH10RunningDynamicsEstimatorTest` | `8/8 PASS` | Walking `< 130.0 spm` VO+GCT suppression with & without `externalCadenceStepsPerMin`, exact `129.9` vs `130.0 spm` boundary, single `null` transition (no spam), clean walk->run 6-step recovery without stale walking samples, `150–195 spm` running, tilt alignment, standstill (`>= 2.5 s`), `50/100 Hz` fallback (`TST-SET-118.1`, `TST-SET-118.2`, `TST-SET-124.3`) |
| `PolarOnlineStreamingBridgeTest` | `81/81 PASS` | H10 `200 Hz` PMD wiring, `newValue(null)` disconnect/sport-switch parity |
| `PolarDualImuBoundedHeapStressTest` | `1/1 PASS` | Zero-allocation / bounded-heap 200 Hz IMU stress invariance |
| `ArchitectureConformanceContractTest` | `15/15 PASS` | LoC caps, layering, `docs/architecture.md` symbol grounding |
| `DetailedDesignParityContractTest` & `InterfaceSignatureDriftContractTest` | `6/6 PASS` | Zero ABI or detailed-design drift |
| `:app:detekt` & `:app:assembleDebug` | `PASS` | `0` Detekt issues (`NestedBlockDepth` resolved), clean debug APK build |
| `verify_requirement_governance.py` | `PASS` | `REQ-SET-116` / `TST-SET-118` `[Verified]`, master index parity, Chesterton's Fence 4-field audit |

* **Emulator / UI Verification (`Rule 3.3` / `Rule 7.6`)**: Non-UI pure-Kotlin DSP change (`0` UI/Compose/Activity/Fragment/Manifest/resource/Service edits); `agent_emulator.py check-install-required` reports `INSTALL_REQUIRED=true` solely due to `PolarH10RunningDynamicsEstimator.kt` residing in `banalservice` runtime package.

---

## 3. Acceptance Criteria & Invariants Sign-Off
* **AC-1 (Immediate Walking VO Suppression)**: Verified (`testWalkingBelow130Spm_suppressesGctCleanly`, `testWalkingBelow130Spm_withoutExternalCadence_suppressesVoAndGctCleanly_TST_SET_118_2`): clears 6-step `voWindow`, sets `latestVerticalOscillationCm == null`, emits `onVerticalOscillation(null)` exactly once.
* **AC-2 (Boundary `129.9` vs `130.0 spm`)**: Verified (`testWalkingCadenceBoundary_129Point9SuppressesAnd130Point0PublishesVo_TST_SET_118_2`): `129.9 spm` suppresses, `130.0 spm` publishes in `5.0..13.0 cm`.
* **AC-3 (Clean Post-Walk 6-Step Recovery)**: Verified (`testWalkToRunRecovery_clearsVoRollingWindowWithoutStaleWalkingSamples_TST_SET_118_2`): `resumedVos[2]` (`< 6`-step window) and steady VO converge cleanly to `~6.5 cm` with zero stale `9.5/12.0 cm` walking contamination.
* **AC-4 (Preserved Invariants)**: `150–195 spm` running, tilt alignment, `>= 2.5 s` standstill, `200 Hz` guard, `PolarOnlineStreamingBridge`, DB, FIT writer, and 9-locale strings completely unchanged.
