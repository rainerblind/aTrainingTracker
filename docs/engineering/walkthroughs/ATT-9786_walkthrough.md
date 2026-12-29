# Stage 5 Walkthrough & Verification: ATT-9786 - Guard `PhoneCarriageClassifier` Cycling Footstrike Suppression Against Road-Vibration Accel ACF Spikes

**Ticket**: [ATT-9786](https://rainerblind.atlassian.net/browse/ATT-9786) | **Gate 3**: [ATT-9811](https://rainerblind.atlassian.net/browse/ATT-9811) (`Erledigt`) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-27_02_Spät` | **Branch**: `feature/ATT-9786` | **Date**: 2026-11-27  
**Requirements & Tests**: `REQ-FIL-057` (`req_tracking_cockpit_part3.md` `v1.0.91`) $\leftrightarrow$ `TST-FIL-057` (`tst_tracking_cockpit_part2.md` `v1.0.98`) -> **`[Verified]`**  
**Code Commit**: `6354fea5` | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9786/`](../test_evidence/tickets/ATT-9786/)

---

## 1. Implementation Summary
1. **`PhoneCarriageClassifier.kt` (`1,498 -> 1,496 / 1,500` LoC, max edited line `115 <= 120`, `@JvmOverloads` ABI unchanged, `0` new Detekt findings across main & test)**:
   - Added `ACCEL_ONLY_CYCLING_GUARD_SPEED_MPS = 4.5` and pure helper `isAccelOnlyFootstrikeBlocked(effectiveSpeed, bikeSpeedEvalMps)` blocking accel-only ACF admission when (a) `stepDetectorRegistered && effectiveSpeed >= maxOf(5.5, priors.maxRunSpeedMps)` OR (b) active cycling context (`committedMode.isCyclingMode() || (sportHint == CYCLING && !committedMode.isRunningMode() && committedMode != WALKING_TRANSITION)`) holds with either `stepDetectorRegistered` OR `(bikeSpeedEvalMps ?: effectiveSpeed) >= minOf(priors.maxRunSpeedMps, 4.5)`.
   - Gated `admittedRunStepFreqHz` and `hasActiveRunningCadence` in `evaluateRawCandidate()` (covering `suppressCyclingForFootstrikes`, `runningPrior += 5.0`, `allowGlance`, and `scoreRunWaistHip`/`scoreRunBicepArm`), while preserving `stepDetectorActiveAndZero`, `highRunningImpact`, and unconditional hardware `TYPE_STEP_DETECTOR` authority.
   - Applied symmetric `maxOf(effSpd, susSpd)` speed parity in `hasActiveRunFootstrike(nowMs)` (Gate 3 Watchpoint 2) and condensed `lines 831–869` in-place (`-20` LoC offset, Gate 3 Watchpoint 1).
   - Zero edits to `SmartphoneImuCadenceEstimator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `SportSpeedPriors.kt`, UI, DB, or `strings*.xml`.
2. **Unit & Replay Tests (`PhoneCarriageClassifierTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`, `0` new Detekt findings)**:
   - Added `TST-FIL-057.1` (`testCyclingRoadVibrationAccelAcf_doesNotSuppressBikeFrontPocketOrFlipToRun_tstFil057_1`), `TST-FIL-057.2` (`testAccelFootstrikeGuard_preservesDeniedPermRunnersHardwareStepsAndT2Dismount_tstFil057_2`), and `TST-FIL-057.3` (`replay_norma10RoadVibrationAndCyclingAccelBursts_zeroRunFlips_tstFil057_3`).

---

## 2. Empirical Pixel 10 Replay Verification (`Norma #10`, `2026-11-26_202109.phone_raw.csv.gz`)
Executed `:app:replayRawTelemetry -PphoneRaw=/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-26_202109.phone_raw.csv.gz` (`689.2 s`, `135,364` events, `0` hardware `STEP` rows):
- **Carriage Mode Distribution**: **`BIKE_FRONT_POCKET = 48.6%`**, `WALKING_TRANSITION = 43.6%`, `STATIONARY = 7.4%`, `UNKNOWN = 0.4%`, **`RUN_WAIST_HIP = 0.0%` (`0` ticks)**, **`BIKE_JERSEY_BACK = 0.0%`**, **`BIKE_HANDLEBAR = 0.0%`** (`15` transitions, `0` false flips across all `39 s` of road-vibration accel-ACF spikes including `t=520..545 s`).
- **Cross-Ride Preservation**: `2026-11-27_060307` (`Zum Bäcker #63`) and all archived running/walking/cycling replays in `OfflineTelemetryReplayHarnessTest` (`24/24`) passed with zero regressions.

---

## 3. Tier-1 Targeted Verification Matrix (`150/150` PASS, `0` failed, `0` skipped)
*Scope: Tier-1 incremental `--rerun` across 8 dependent/contract suites (SHA-256 manifest in `docs/engineering/test_evidence/tickets/ATT-9786/`); `:app:detekt` confirmed **`0` new findings** across all 3 touched files (`PhoneCarriageClassifier.kt`, `PhoneCarriageClassifierTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`).*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-FIL-057` Scope |
| :--- | :---: | :---: | :--- |
| `PhoneCarriageClassifierTest` | `33/33` | **PASS** | `TST-FIL-057.1`/`.2` road-vibration guard (`stepReg=true/false`, cold-start) + preserved `tstFil034_4`/`039_1`/`044_2` |
| `SmartphoneImuCadenceEstimatorTest` | `13/13` | **PASS** | Cycling & running cadence parity |
| `OfflineTelemetryReplayHarnessTest` | `24/24` | **PASS** | `TST-FIL-057.3` synthetic burst + Pixel 10 `Norma #10` `0` `RUN_*` flips + `Zum Bäcker #63` & archived replays |
| `SpeedAndLocationDevice_ATTFusedTest` | `43/43` | **PASS** | Live carriage & multisport `hasActiveRunFootstrike` integration |
| `KinematicSportTypeDiscriminatorTest` | `11/11` | **PASS** | Cycling/running sport discrimination parity |
| `MultisportTransitionDetectorTest` | `12/12` | **PASS** | Multisport T1/T2 transition parity |
| `ArchitectureConformanceContractTest` | `11/11` | **PASS** | `PhoneCarriageClassifier.kt = 1,496 / 1,500` LoC monolith ceiling |
| `InterfaceSignatureDriftContractTest` | `3/3` | **PASS** | `@JvmOverloads` constructor & public ABI invariance |

---

## 4. Emulator Smoke, Governance & Scope Invariants
- **Emulator Verification (`Rule 7.6` / `Rule 8.5`)**: Installed `:app:assembleDebug` APK on `emulator-5554` inside `agent_emulator.py exec --ensure`, cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`0` crashes in `logcat -b crash -d`), and visually verified [`img/ATT-9786_emulator_smoke.png`](img/ATT-9786_emulator_smoke.png) via `read_file`.
- **UI Consistency**: `No UI changes.` | **Localization Parity**: `N/A - 0 string changes`.
- **Governance & Hygiene**: `verify_requirement_governance.py --sync-indexes` exit `0`; `feature/ATT-9786` preserved intact for Stage 6 Cold Review (no premature `--merge-ticket`).
