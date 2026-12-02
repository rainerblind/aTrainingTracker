# Stage 5: Verification Walkthrough - ATT-9989: Block-Based 95% CI Calibration Lock for iTPMS GNSS Baseline

**Ticket**: `ATT-9989` (`3 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-02_01_Früh` | **Branch**: `feature/ATT-9989` (base `af9871f6`, Gate 3 `ATT-9997` PASS)  
**Requirement Mapping**: `REQ-SEN-039` (`.1`–`.4`) [Verified] | **Test Mapping**: `TST-SEN-039` (`.1`–`.4`) [Verified]  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-02 | **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-9989/`

---

## 1. Implementation Summary & Gate 3 Guardrails
* **`app/src/main/java/com/atrainingtracker/banalservice/tpms/IndirectTpmsEstimator.kt`** (`285 -> 417 / 430` LoC, `<= 120` chars/line, `0` compiler warnings, `:app:detekt` `0` findings):
  * Replaced fixed `2.0 km` cumulative Phase 1 lock with equal-distance `CALIBRATION_BLOCK_DISTANCE_METERS = 250.0` m proportional block aggregation stored in a pre-allocated `DoubleArray(MAX_CALIBRATION_BLOCKS = 32)` (`8.0 km`, 256 bytes O(1), zero per-tick allocations) and unboxed primitive telemetry anchor fields (`hasPreviousAnchor`, `prevLat..prevWheelDistanceMeters`).
  * Implemented exact two-sided Student-t 95% CI evaluation (`STUDENT_T_95_TWO_SIDED` exact 6-decimal table for `df = 1..31` + Cornish-Fisher fallback) with two-pass numerically stable variance, locking `startCircumferenceMeters = mean` strictly when `calibrationBlockCount >= MIN_CALIBRATION_BLOCKS` (`8` blocks = `2.0 km`), `mean in 0.5..4.0 m`, and relative half-width `r_95 <= MAX_CALIBRATION_CI_HALF_WIDTH_RATIO` (`0.002` = `0.20%`, 3x tighter than `0.6%` `LowPressure`).
  * Exposed read-only CI diagnostics (`calibrationBlockCount`, `totalCalibrationBlocksCompleted`, `calibrationCiHalfWidthMeters`, `calibrationCiRelativeHalfWidth`) cleared cleanly in `resetSession()`.
  * **Gate 3 Guardrail #1**: Guarded `accumulateCalibrationPhase()` against pathological finite mega-steps (`1e300`, `1e9`) via strict progress check (`nextDist < remainingDist`) AND per-call slice cap (`MAX_SLICES_PER_STEP = MAX_CALIBRATION_BLOCKS + 1`).
  * **Gate 3 Guardrail #2**: Validated `accuracyMeters >= 0.0` alongside IEEE-754 finiteness pre-checks in `processTelemetry()`, clearing `prev*` on invalid inputs, and rejecting GNSS teleports (`dist3d >= 250.0 m` or `dist3d / dtSec > 45.0 m/s`) and out-of-range block ratios (`!in 0.5..4.0 m`).
  * Preserved `IF-SWE-03` `onGatedStep(Double, Double)` ABI, `GATED_DISTANCE_START_LOCK_METERS = 2000.0`, Phase 2 CUSUM, `REQ-SEN-036.1` uncalibrated suppression, `DualWheelTpmsEstimator`, `ItpmsSessionCoordinator`, SQLite schemas, and 9-locale strings (`Localization Parity: N/A`).

---

## 2. Targeted Tier-1 Verification Results (88/88 PASS)
Executed incrementally (`--rerun`, zero `--rerun-tasks`) in warm verify worktree (`dcba7651`) + archived SHA-256 JUnit XML bundle in `docs/engineering/test_evidence/tickets/ATT-9989/`:

| Test Suite | Scope | Result |
| :--- | :--- | :---: |
| `IndirectTpmsEstimatorTest` | Legacy `TST-TRK-050`/`TST-SEN-036.1` + 5 new `@Tst("TST-SEN-039.1".."TST-SEN-039.4")` tests | **16/16 PASS** |
| `DualWheelTpmsEstimatorTest` | Untouched GPS-free dual-wheel iTPMS regression (`TST-SEN-036.2`, `TST-SEN-037`) | **15/15 PASS** |
| `BANALServiceRepositoryItpmsWiringTest` | Legacy `TST-SEN-034`/`036`/`037`/`038` + new `@Tst("TST-SEN-039.3")` multipath persistence guard | **23/23 PASS** |
| `BANALServiceRepositoryMultiWheelTpmsTest` | Multi-wheel estimator routing & persistence (`TST-SEN-030.2`) | **3/3 PASS** |
| `PostWorkoutFinalizerItpmsTest` | End-to-end post-workout Front/Rear history persistence (`TST-SEN-038.1`) | **1/1 PASS** |
| `ArchitectureConformanceContractTest` | Monolith LoC ratchet & architecture conformance | **14/14 PASS** |
| `InterfaceSignatureDriftContractTest` | `IF-SWE-03` (`IndirectTpmsEstimator.onGatedStep`) ABI parity | **3/3 PASS** |
| `DetailedDesignParityContractTest` | SWE.3 detailed design parity | **3/3 PASS** |
| `SourceTextReadingAuditContractTest` | `REQ-PRO-049.1` zero new `src/main` reads | **6/6 PASS** |
| `SystemLiveTrackingRequirementsContractTest` | `SYSREQ-TRK-004` / `SYSREQ-TRK-010` traceability parity | **4/4 PASS** |
| **Static Analysis & Build** | `:app:detekt` (`0` findings), `:app:assembleDebug` (PASS), `verify_requirement_governance.py` (PASS) | **PASS** |

---

## 3. Emulator Verification & Governance Audit
* **Live `emulator-5554` Smoke (`INSTALL_REQUIRED=true` — `banalservice/tpms/` runtime class)**: Installed freshly built `app-debug.apk` on `emulator-5554` (`Pixel_8_Android_15`) via `tools/agent_emulator.py exec --ensure`, cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`Status: ok`, `LaunchState: COLD`), confirmed live PID and **0 crash lines** in `logcat -b crash`.
* **Living Docs & Automated Gate**: Promoted `REQ-SEN-039` and `TST-SEN-039` to `[Verified]` with verbatim method citations (`docs/requirements/req_tracking_cockpit_part3.md` `v1.0.132`, `docs/tests/tst_tracking_cockpit_part2.md` `v1.0.142`), synced `docs/requirements.md` & `docs/tests.md`, and passed `verify_requirement_governance.py` and `tools/auto_gate.py --ticket ATT-9989 --tier tier-a --write-bundle --advance-jira`.
* **Branch Hygiene (`REQ-PRO-125`)**: All changes remain cleanly committed on `feature/ATT-9989` awaiting Stage 6 Cold Review; `sprint/2026-12-02_01_Früh` is untouched.
