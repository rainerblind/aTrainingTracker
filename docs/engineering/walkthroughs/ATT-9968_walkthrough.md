# Walkthrough: ATT-9968 — Calibrate `RUN_HANDHELD` vs `RUN_BICEP_ARM` / `RUN_WAIST_HIP` in `PhoneCarriageClassifier`

**Ticket**: `ATT-9968` (`tier-a`, `3 SP`, Bug, Epic `ATT-166`, Target Release `V5.0.0`, Gate 3 `ATT-10025` PASSED)  
**Requirements / Tests**: `REQ-FIL-073` (`.1`–`.4`) `[Verified]` / `TST-FIL-073` (`.1`–`.4`) `[Verified]`  
**Branch**: `feature/ATT-9968` (rebased cleanly onto `sprint/2026-12-03_02_Spät`)

---

## 1. Summary of Changes
1. **Zero-Allocation World-Z Sub-Harmonic Arm-Swing DFT & Phase-Safe Ring Hygiene (`REQ-FIL-073.1`)**:
   - Added `internal inline fun DoubleRingBuffer.forEachChronologicalIndexed` in `ImuCadenceDsp.kt` (`519/525` LoC).
   - Extracted `internal object PhoneCarriageModeScorer` into `PhoneCarriageModeScorer.kt` (`351/360` LoC, `0` Android imports), bringing `PhoneCarriageClassifier.kt` down from `1,498` to `1,368/1,380` LoC (cap `1,500`) while keeping 100% public/`@VisibleForTesting`/`@JvmOverloads` ABI intact.
   - Projected 50-Hz `accResampler` output onto fresh `ROTVEC` unit world `+Z` into `worldZRing` (`250` samples / `5.0 s`), clearing cleanly on `reset()`, `> 6_000L` ms staleness, `gridTsMs <= lastWorldZTimestampMs`, and `gridTsMs - lastWorldZTimestampMs > GRID_STEP_MS` (`20L` ms, preventing `2.02–2.50 s` `ROTVEC` dropout phase-splicing) with overflow-safe `Long.MIN_VALUE` guards.
   - Implemented DC-subtracted, Hann-windowed coherent-gain DFT (`2.0 * hypot(re, im) / wSum`) at `0.5 * f_step` vs `1.0 * f_step` (`isPelvisLocked`, `isArmSwingCorroborated`) with graceful `ROTVEC`/`GYRO`-free fallbacks.
2. **Strict Option `4A` Rear-Hip Glance Corroboration Guard (`REQ-FIL-073.2`)**:
   - In `PhoneCarriageClassifier.classify()`, blocked `0 ms` `isGlanceActive` bypass unconditionally while `committedMode == RUN_WAIST_HIP` (preserving `detectGlanceShift()`/`isGlanceActive()` and `RUN_BICEP_ARM -> RUN_HANDHELD` `0 ms` fast glance).
   - Suppressed `effectiveGlanceCount = 0` while in `RUN_WAIST_HIP` unless corroborated by `isArmSwingCorroborated` or `(isHandlingRecent && worldZArmSwing?.isPelvisLocked != true)` (`2.0 s` `dismountHysteresisMs` commit vs `>= 10.0 s` uncorroborated chatter dwell).
3. **Steady-State Running Scorer Recalibration & SWE.2/SWE.3 Sync (`REQ-FIL-073.3`, `REQ-FIL-073.4`)**:
   - Removed `-1.8` steady non-glancing penalty & inverted `baroStepRms` curve from `scoreRunHandheld()`, added `worldZArmSwing` + 3D `rawGyroRms` (incl. `worldZArmSwing == null && yawResidualRms < 0.55` planar-bicep disambiguation) across `scoreRunWaistHip()`/`scoreRunBicepArm()`/`scoreRunHandheld()`, and kept all `scoreBike*()` math byte-identical.
   - Registered `PhoneCarriageModeScorer` in `docs/architecture.md` §2 (`v1.0.82`) and synchronized `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.15`); `0` UI/string/DB edits.

---

## 2. Verification, Stage 6 Bounce 1/5 Heals & Corpus Evidence
- **Stage 6 Bounce 1/5 Heals**:
  1. Tightened `worldZRing` phase-splice guard to `gridTsMs <= lastWorldZTimestampMs || gridTsMs - lastWorldZTimestampMs > ImuCadenceDspConstants.GRID_STEP_MS` (`20L` ms) and added explicit `2.3 s` `ROTVEC` dropout test (`PhoneCarriageClassifierTest#testWorldZArmSwingDftWrappedRingGapHygieneAndFourPositions_tstFil073_1`).
  2. Removed undocumented `waistSettledHoldFallback` & `lastGlanceWasSettledHold` bypasses completely (`0` Option `4A` exceptions) and aligned legacy synthetic handheld/wrist glance fixtures (`tstFil039_2`, `TST_FIL_044_2`, `tstFil028_3`) without relaxing any assertions.
  3. Reconciled `REQ-FIL-073.1`/`.3` (`req_tracking_cockpit_part3.md` `v1.0.157`, `ATT-9968_test_spec.md`) 1:1 with `PhoneCarriageModeScorer.kt` (`351` LoC).
  4. Synced every `PhoneCarriageClassifier.kt` (`1,368`) & `PhoneCarriageModeScorer.kt` (`351`) LoC citation across `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.15`, lines 8, 99, 110, 139–140).
- **Static Analysis & Targeted Suites (`--rerun`, `0` fail, `0` skip, `:app:detekt` `0` findings, `0` new warnings)**:
  - **Bounce 1/5 Fresh Targeted Run (`157/157` PASS across `12` Android suites)**: `PhoneCarriageClassifierTest` (`41/41`), `OfflineTelemetryReplayHarnessTest#replay_handheldRearHipFrontHipAndNonRunningCorpusCalibration_tstFil073_3` (`1/1`; full `30/30` suite verified prior with `0` non-running regressions), `SpeedAndLocationDevice_ATTFusedTest` (`48/48`), `SpeedAndLocationDevice_ATTFusedBANALServiceIntegrationTest` (`4/4`), `SmartphoneImuCadenceEstimatorTest` (`13/13`), `MultisportTransitionDetectorTest` (`12/12`), `KinematicSportTypeDiscriminatorTest` (`11/11`), `SmartphoneRunningDynamicsEstimatorTest` (`5/5`), `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `InterfaceSignatureDriftContractTest` (`3/3`), `AdrCompletenessContractTest` (`2/2`).
  - `python3 tools/verify_requirement_governance.py`: **PASS** (`exit 0`).

### Archived Pixel 10 Field Corpus Measurements (`TST-FIL-073.3`, Re-Verified Post-Bounce 1/5)
| Session | Placement | Observed Result | Acceptance Criterion |
| :--- | :--- | :--- | :--- |
| `2026-11-30_180637` (*#46*) | Handheld Run | **`96.6%`** `RUN_HANDHELD`, **`0.7%`** `RUN_WAIST_HIP`, `tr=5`, `vo=40`/`gct=39` (**`-93.3%`** false RD) | `>= 80%` HH, `< 5%` WH, `> 85%` cut (**PASS**) |
| `2026-12-02_190618` (*#47*) | Rear Hip Belt | **`96.4%`** `RUN_WAIST_HIP`, **`0.9%`** `RUN_HANDHELD`, `tr=6` | `>= 90%` WH, `< 5%` HH (**PASS**) |
| `2026-11-26_162202` (*#55*) | Front Hip Belt | **`92.2%`** `RUN_WAIST_HIP`, **`0.0%`** `RUN_HANDHELD`, `tr=16` | `>= 90%` WH, `< 3%` HH (**PASS**) |
| `2026-12-02_060348` (*#31*) | Cycling Pocket | Dominant **`BIKE_FRONT_POCKET`** (`59.8%`), `vo=0`, `gct=0` | Dominant preserved, `0` false RD (**PASS**) |

---

## 3. Live `emulator-5554` Verification & Evidence Bundle
- `check-install-required` reported `INSTALL_REQUIRED=true` (3 runtime `.kt` files under `banalservice/odometry/`): deployed `:app:installDebug` inside `agent_emulator.py exec --ensure` on `Pixel_8_Android_15(AVD) - 15`, launched `com.atrainingtracker.debug/MainActivityWithNavigation` (`APP_PID=23039`), visually verified rendered UI via `read_file`, and confirmed clean `logcat -b crash -d` (`0` crashes/ANRs).
- **Evidence Bundle**: `docs/engineering/test_evidence/tickets/ATT-9968/` (SHA-256 `manifest.json` + JUnit XMLs + `evidence_summary.json` refreshed post-Bounce 1/5 via `tools/auto_gate.py`).
