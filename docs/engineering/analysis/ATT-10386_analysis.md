# Stage 1: Problem Domain & Root Cause Analysis - ATT-10386: Suppress Polar H10 Vertical Oscillation During Walking (< 130 spm)

**Ticket**: `ATT-10386` (`2 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-5910` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-09_03_Nacht` | **Branch**: `feature/ATT-10386` (base `f4fb4f32`) | **Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-10

---

## 1. Problem Domain, Root Cause Analysis & Codebase Audit
In `PolarH10RunningDynamicsEstimator.kt` (`546 / 1,500` LoC), `analyzeCompletedStancePeak()` (`L312-336`) computes `stepCadenceSpm = 60_000.0 / stepIntervalMs` blended with `externalCadenceStepsPerMin` (`0.5 * (external + step)` when `external > 0.0`, else `step`) and calls `suppressGct()` whenever `effectiveCadenceSpm < WALKING_CADENCE_CUTOFF_SPM` (`130.0 spm`).
* **Root Cause — Missing Walking Cadence Gate in `onNewStepPeak()` (`L248-261`)**: `onNewStepPeak(peakIdx)` invokes `integrateVerticalOscillationCm(prevStepPeakSampleIdx, peakIdx)` (`L253-258`) unconditionally with no `< 130.0 spm` cadence gate. During walking (`92–108 spm`, `~0.55–0.65 s` step period), detrended double-integration amplifies low-frequency vertical displacement (`6.6–8.3 cm` observed on Pixel 10 workout `#8473`), while Polar H10 `GROUND_CONTACT_TIME` and ATT Fused (`SmartphoneRunningDynamicsEstimator.kt:320`, `AttFusedStepLengthEstimator.kt:54`) cleanly suppress to `null`.
* **Production Caller Audit (`PolarOnlineStreamingBridge.kt`)**: Only one production caller exists (`L234-239`, `L1272-1274`, `L1365`, `L1396`). `onVerticalOscillation = { voCm -> mVerticalOscillationSensor?.newValue(voCm) }` already handles `null` identically to `onGroundContactTime(null)` and `clearStandstill()` (verified by `PolarOnlineStreamingBridgeTest.kt:1986`).

---

## 2. Independent Peer Review & Verification (4-Augen-Prinzip — Rules 69 & 70)
1. **Living-Doc Traceability Correction**: `docs/requirements/req_settings_profiles.md:2762-2763` maps `REQ-SET-116` (`ATT-8018`) to **`TST-SET-118`** (`docs/tests/tst_settings_profiles.md:1527`), whereas `TST-SET-116` belongs to `REQ-SET-114` (`ATT-8017` `PolarLiveRunningCadenceEstimator`). Stage 2 must update `REQ-SET-116` and **`TST-SET-118`** (not `TST-SET-116`).
2. **Ring-Buffer & Interval Parity (`onNewStepPeak` vs `analyzeCompletedStancePeak`)**: Before reading `historyTsMs[prevStepPeakSampleIdx % HISTORY_CAPACITY]`, `onNewStepPeak()` must guard `totalPushed - prevStepPeakSampleIdx < HISTORY_CAPACITY` (preventing wrapped timestamp reads) and evaluate `stepIntervalMs in MIN_STEP_INTERVAL_MS..MAX_STEP_INTERVAL_MS` (`240L..900L`), matching both `analyzeCompletedStancePeak()` (`L314-319`) and `SmartphoneRunningDynamicsEstimator.onNewStepPeak()` (`L319-328`).
3. **DRY Cadence Helper & Non-Spam Suppression**: Extract `computeEffectiveCadenceSpm(stepIntervalMs: Long): Double` shared by `onNewStepPeak()` and `analyzeCompletedStancePeak()` (`coding_standards.md` §1.1). Add `suppressVo()` mirroring `suppressGct()` (`L413-419`): capture `val hadValue = latestVerticalOscillationCm != null`, call `clearVoWindow()` (`voHead = 0; voCount = 0; latestVerticalOscillationCm = null`), and emit `onVerticalOscillation(null)` only when `hadValue` is true — preventing redundant `null` callback spam across consecutive walking steps while ensuring zero stale walking samples survive into post-walk 6-step recovery.
4. **Boundary & Standstill Invariance**: Strict `< WALKING_CADENCE_CUTOFF_SPM` (`130.0`) suppresses `129.9 spm` and publishes `130.0 spm`, works identically with or without `externalCadenceStepsPerMin > 0.0`, and leaves `clearStandstill()` (`>= 2.5 s`), `reset()`, `resetForGap()`, `5.0..13.0 cm` bounds, and `200 Hz` (`avgDtMs <= 7.5 ms`) guards untouched.

---

## 3. Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)
1. **Original Requirement ID & Target**: Refines `REQ-SET-116` (`REQ-SET-116.2`, `docs/requirements/req_settings_profiles.md:2772-2775`) and `TST-SET-118` (`TST-SET-118.2`, `docs/tests/tst_settings_profiles.md:1535-1536`) targeting `PolarH10RunningDynamicsEstimator.kt`.
2. **Historical Origin & Commit Trace**: `6be4eb31` (`ATT-8018` initial Polar H10 200 Hz Running Dynamics), `4ad3b70a` (`ATT-9346` 100->200 Hz late-RUN renegotiation), `3551f839` (`ATT-9970` ATT Fused smartphone RD gating both VO & GCT on `>= 130 spm`).
3. **Root Reason for Existing Formulation**: `ATT-8018` originally added `< 130 spm` walking suppression only to GCT (where double-support invalidates flight-phase stance detection) before field telemetry (`#8473`) and `ATT-9970` demonstrated that walking double-integration also produces invalid inflated VO values.
4. **Preservation of Core Invariants**: `200 Hz` H10-only `BSportType.RUN` activation, `~0.25 Hz` gravity alignment, `5.0..13.0 cm` VO & `140..400 ms` GCT bounds, 6-step rolling windows, `>= 2.5 s` standstill clearing, `FitFileWriter` `cm * 10f -> mm` scaling, `PolarLiveRunningCadenceEstimator`, DB schemas, and 9-locale strings remain unchanged.

---

## 4. Scope Bounding & Complexity Assessment (`ATT-1250`, `REQ-PRO-029`)
* **In Scope (`2 SP`, `tier-a`)**: Walking `< 130.0 spm` VO suppression + shared `computeEffectiveCadenceSpm()` + `suppressVo()` + KDoc sync in `PolarH10RunningDynamicsEstimator.kt`; comprehensive JVM unit tests in `PolarH10RunningDynamicsEstimatorTest.kt`; `REQ-SET-116`/`TST-SET-118` + `docs/architecture.md` wording sync.
* **Out of Scope**: UI/Compose, `values*/strings*.xml`, SQLite schema/backfill, `PolarOnlineStreamingBridge.kt`, `PolarLiveRunningCadenceEstimator.kt`, `ATT-10361` VO calibration/damping.

---

## Change-Request Impact Analysis
* **Affected Requirements**: Refines `REQ-SET-116` (`REQ-SET-116.2`) and `TST-SET-118` (`TST-SET-118.2`) in `req_settings_profiles.md` / `tst_settings_profiles.md`. **SYS.2/SYS.3 Impact**: Zero new sensors, RF/PMD channels, FGS types, or external interfaces; existing `SYSREQ-*` traceability unchanged.
* **Affected Architecture Elements**: `PolarH10RunningDynamicsEstimator.kt` (`546 -> <= 580` LoC, zero allocations); 1-line clarification in `docs/architecture.md:180`. Zero edits to `PolarOnlineStreamingBridge`, DB, FIT writer, or UI.
* **Verification Impact & Test Surface**: Extend `PolarH10RunningDynamicsEstimatorTest` (`TST-SET-118.2`) for walking VO suppression (with & without `externalCadenceStepsPerMin`), exact `129.9` vs `130.0 spm` boundary, non-redundant null emission, clean post-walk 6-step recovery, and standstill/running invariance; regression-run `PolarOnlineStreamingBridgeTest` and `PolarDualImuBoundedHeapStressTest`.
* **Risk Assessment & Invariants**: **HIGH (`tier-a`)** — 200 Hz real-time BLE sensor DSP. Mitigated by shared `computeEffectiveCadenceSpm()`, ring-buffer validity guard, zero-allocation `suppressVo()`, Gate 3 plan review, and Stage 6 Cold Review.
