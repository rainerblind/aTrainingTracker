# Stage 2: Requirement & Test Specification - ATT-10386: Suppress Polar H10 Vertical Oscillation During Walking (< 130 spm)

**Ticket**: `ATT-10386` (`2 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-09_03_Nacht` | **Branch**: `feature/ATT-10386` (base `f4fb4f32`)  
**Requirement Mapping**: `REQ-SET-116` (`REQ-SET-116.2`) | **Test Spec ID**: `TST-SET-118` (`TST-SET-118.2`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-10

---

## 1. Requirement Specification (`REQ-SET-116.2` Refinement)
* **Priority**: High | **Type**: Functional | **Verification Method**: Unit / Integration
* **Implementation**: `PolarH10RunningDynamicsEstimator.kt` | **Localization Parity**: `N/A - 0 UI or string changes`
* **Normative Clauses**:
  1. **Unified Walking Cadence Computation & Ring-Buffer Safety (`REQ-SET-116.2`)**: In `onNewStepPeak(peakIdx)` (when `prevStepPeakSampleIdx >= 0 && totalPushed - prevStepPeakSampleIdx < HISTORY_CAPACITY`) and `analyzeCompletedStancePeak(peakIdx)`, `PolarH10RunningDynamicsEstimator` SHALL compute `effectiveCadenceSpm` via a single shared helper `computeEffectiveCadenceSpm(stepIntervalMs)` over `stepIntervalMs in 240L..900L` (`MIN_STEP_INTERVAL_MS..MAX_STEP_INTERVAL_MS`): `0.5 * (externalCadenceStepsPerMin + 60_000.0 / stepIntervalMs)` when `externalCadenceStepsPerMin > 0.0`, else `60_000.0 / stepIntervalMs`.
  2. **Symmetric `< 130.0 spm` Walking VO Suppression (`REQ-SET-116.2`)**: Whenever `effectiveCadenceSpm < WALKING_CADENCE_CUTOFF_SPM` (`130.0 spm`), `onNewStepPeak()` SHALL invoke `suppressVo()` which clears the 6-step rolling VO window (`voHead = 0`, `voCount = 0`, `latestVerticalOscillationCm = null`) and emits `onVerticalOscillation(null)` **strictly once** if `latestVerticalOscillationCm != null` (mirroring `suppressGct()`, preventing redundant `null` spam across consecutive walking steps).
  3. **Clean Post-Walk Recovery & Invariant Preservation (`REQ-SET-116.2`)**: When `effectiveCadenceSpm >= 130.0 spm` resumes, `onNewStepPeak()` SHALL integrate and publish fresh running VO samples into the cleared 6-step window with zero stale walking samples. Running VO (`5.0..13.0 cm`), GCT (`140..400 ms`), standstill (`>= 2.5 s`) clearing, `200 Hz` (`avgDtMs <= 7.5 ms`) guard, `reset()`/`resetForGap()`, `PolarOnlineStreamingBridge`, `FitFileWriter`, and DB/UI/strings MUST remain unchanged.

---

## 2. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `REQ-SET-116` (`REQ-SET-116.2`, `req_settings_profiles.md:2772-2775`) and `TST-SET-118` (`TST-SET-118.2`, `tst_settings_profiles.md:1535-1536`) in `PolarH10RunningDynamicsEstimator.kt`.
2. **Historical Origin & Commit Trace**: `6be4eb31` (`ATT-8018` initial Polar H10 200 Hz RD), `4ad3b70a` (`ATT-9346` 100->200 Hz renegotiation), `3551f839` (`ATT-9970` ATT Fused walking VO+GCT `< 130 spm` gate).
3. **Root Reason for Existing Formulation**: `ATT-8018` gated only GCT on `< 130 spm` (double-support invalidates stance detection) before real field data (`#8473`) showed walking double-integration also inflates Polar H10 VO (`6.6–8.3 cm` vs `5.3–5.5 cm` uphill run).
4. **Preservation of Core Invariants**: `WALKING_CADENCE_CUTOFF_SPM = 130.0`, `5.0..13.0 cm` VO / `140..400 ms` GCT bounds, 6-step rolling window, `>= 2.5 s` standstill, `200 Hz` guard, `PolarLiveRunningCadenceEstimator`, `FitFileWriter` (`cm * 10f -> mm`), DB schemas, and 9-locale strings stay untouched.

---

## 3. Acceptance Criteria (Given-When-Then)
* **AC-1 (Immediate Walking VO Suppression — With & Without External Cadence)**: *Given* active running VO (`>= 130.0 spm`), *When* cadence drops below `130.0 spm` (both with `setCurrentCadenceStepsPerMin(108.0)` and standalone `externalCadenceStepsPerMin == 0.0`), *Then* `latestVerticalOscillationCm` becomes `null`, the 6-step VO window clears, and `onVerticalOscillation(null)` fires once (zero redundant `null` emissions on subsequent walking steps).
* **AC-2 (Exact `129.9` vs `130.0 spm` Cutoff Boundary)**: *Given* running VO and steps at `500 ms` (`120.0 spm` step cadence), *When* `externalCadenceStepsPerMin = 139.8` (`effective = 129.9 < 130.0`), *Then* VO suppresses to `null`; *When* `externalCadenceStepsPerMin = 140.0` (`effective = 130.0 >= 130.0`), *Then* VO continues publishing valid `5.0..13.0 cm` values.
* **AC-3 (Clean Post-Walk 6-Step Recovery)**: *Given* VO suppressed during high-amplitude walking (`108 spm`, synthetic `11.5 cm` displacement), *When* running resumes at `175 spm` (`7.0 cm`), *Then* recovered VO reflects fresh `~7.0 cm` running samples with zero stale walking samples in `voWindow`.
* **AC-4 (Running, Standstill & Low-Rate Invariance)**: *Given* existing `TST-SET-118.1/.2` and `TST-SET-124.3` running (`150–195 spm`), tilted-chest, standstill (`>= 2.5 s`), `50/100 Hz` fallback, and `PolarOnlineStreamingBridge` suites, *When* executed, *Then* 100% pass unchanged.

---

## 4. Test Specification & Traceability Matrix (`TST-SET-118`)
| Test Case | Scope & Concrete Assertions | Target Test Suite(s) | Requirement | Status |
| :--- | :--- | :--- | :---: | :---: |
| `TST-SET-118.1` | Running `150–195 spm` drift-free VO (`5.0..13.0 cm`), `5 ms` GCT (`140..400 ms`), and tilted chest alignment unchanged | `PolarH10RunningDynamicsEstimatorTest` | `REQ-SET-116.2` | Implemented |
| `TST-SET-118.2` | Walking `< 130.0 spm` suppresses **both** VO & GCT (with & without `externalCadenceStepsPerMin`), exact `129.9` vs `130.0 spm` boundary, single `null` transition (no spam), clean post-walk 6-step recovery (zero stale walking samples), standstill (`>= 2.5 s`) & low-rate resets unchanged | `PolarH10RunningDynamicsEstimatorTest`, `PolarOnlineStreamingBridgeTest`, `PolarDualImuBoundedHeapStressTest` | `REQ-SET-116.2` | Implemented |
