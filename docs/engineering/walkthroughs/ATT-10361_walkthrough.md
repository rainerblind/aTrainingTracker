# Stage 5 Verification & Walkthrough: ATT-10361 — Harmonize Smartphone vs Polar H10 VO & GCT Calibration, Damp Waist-Belt VO Whip & Prevent Brief `RUN_HANDHELD` Dropouts

**Ticket**: [ATT-10361](https://atrainingtracker.atlassian.net/browse/ATT-10361) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-079` (`.1`–`.3`) `[Verified]` | **Tests**: `TST-FIL-079` (`.1`–`.3`) `[Verified]` | **Gate 3**: `ATT-10417` (`PASSED`, Rev 1)  
**Author**: AI Agent 1 (Lane 1 Author) | **Date**: 2026-12-10 | **UI / Localization**: `N/A - 0 UI/string changes`

---

## 1. Delivered Changes (`app/src/main/` & SWE.3 Parity)
| File | Final LoC / Cap | Summary of Verified Implementation |
| :--- | :--- | :--- |
| [SmartphoneRunningDynamicsDsp.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/odometry/SmartphoneRunningDynamicsDsp.kt) | `372 / 1,500` | `STANCE_BOUNDARY_FRACTION = 0.12` (retaining `STANCE_LPF_HZ = 8.0 Hz`), zero-alloc `quaternionWorldUpX/Y/Z`, Schmitt-trigger `updateRotVecAlignmentLatch()` (`0.95/0.92`, `0.15/0.18`), and exact single-period (`n = count - 1`) `1*f_step` Parseval DFT `dampElasticBeltWhipVo()` (`hiThr = 0.60`, `k = 0.90`). |
| [SmartphoneRunningDynamicsEstimator.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/odometry/SmartphoneRunningDynamicsEstimator.kt) | `455 / 1,500` | Zero-alloc `0.25 Hz` `rotUp` LPF + `useRotVecAligned` Schmitt latch; complete LPF & latch reset hygiene inside `resetStreamState()` (re-pocketing/`> 500 ms` gaps/`reset()`), `clearCachedRotVec()`, and `!rotFresh` (`> 2 s`). |
| [PolarH10RunningDynamicsEstimator.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/devices/bluetooth_le/polar/PolarH10RunningDynamicsEstimator.kt) | `587 / 1,500` | Added `!amplitude.isFinite()` guard and linear sub-sample crossing interpolation (`findLeftCrossingMs`/`findRightCrossingMs`) calibrated at `STANCE_BOUNDARY_FRACTION = 0.168`. |
| [PhoneCarriageClassifier.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifier.kt) | `1,434 / 1,500` | Zero-alloc `0.25 Hz` `accGrav`/`rotGrav` + `worldZUseRotVec` Schmitt latch (`0.92/0.86`) strictly inside the outer `WORLD_Z_ROTVEC_STALENESS_MS` gate with complete resets across `reset()`, `> 6 s` staleness, `> 500 ms` / phase-splice gaps, and `!rotFresh` (`> 2 s`). |
| [PhoneCarriageModeScorer.kt](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/app/src/main/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageModeScorer.kt) | `353 / 1,500` | Guarded `scoreRunWaistHip()` `-3.6` `subHarmonicRatio >= 0.30` branch with `armSwingAmpMps2 >= PELVIS_LOCKED_MAX_AMP_MPS2` (`1.35 m/s²`). |
| [fusion_ekf.md](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/architecture/detailed_design/fusion_ekf.md) | `v1.0.28` | Synced exact unit LoCs, `REQ-FIL-079` trace, and `TST-FIL-079` verification table (`DetailedDesignParityContractTest` `3/3` PASS). |

*Unchanged invariants*: `AttFusedRunningDynamicsController.kt` (`198` LoC, untouched), strict `RUN_WAIST_HIP` + `>= 130 spm` double gate & `0` `nonWaistLeaks`, Rule-52 lazy registration, `RUN_SPEED > HRM > ATT_FUSED` precedence, `0` UI/string/DB edits.

---

## 2. Empirical Pixel 10 + Polar H10 Telemetry Verification (`OfflineTelemetryReplayHarnessTest`)
| Capture (`aTrainingTracker_raw_telemetry`) | Key Verified Metrics (`REQ-FIL-079.1`–`.3`) | Acceptance Target | Result |
| :--- | :--- | :--- | :---: |
| **`2026-12-07_173436`** (Rauskommen `#8`, paired Phone + Polar H10, 61 min rear hip) | `RUN_WAIST_HIP = 96.0%`, `RUN_HANDHELD = 0.0%` (`tr = 5`, `0` `nonWaistLeaks`); paired GCT (`n = 3,500`): phone `246.3 ms` vs H10 `246.5 ms` (**`bias = -0.21 ms`**, `MAE = 8.35 ms`); paired VO (`n = 3,502`): phone `8.51 cm` vs H10 `8.03 cm` (**`bias = +0.481 cm`**, **`MAE = 0.574 cm`**, **`r = 0.880`**) | `WH >= 90%`, `HH < 3%`, `0` leaks, `|GCT bias| <= 3.0 ms`, `|VO bias| <= 0.60 cm`, `MAE <= 0.80 cm`, `r >= 0.80` | **PASS** |
| **`2026-11-26_162202`** (`#55`, rigid Salomon front hip belt vs Polar H10 CSV) | `RUN_WAIST_HIP = 92.2%`, `RUN_HANDHELD = 0.0%`, `0` leaks; VO (`n = 2,322`): `bias = -0.551 cm`, `MAE = 0.582 cm`, `r = 0.919`; GCT (`n = 2,302`): `bias = -10.35 ms`, `MAE = 15.66 ms` | `WH >= 90%`, `HH < 3%`, `|VO bias| <= 1.0`, `MAE <= 1.0`, `r >= 0.85`, `|GCT bias| <= 15 ms` (`REQ-FIL-067.4`) | **PASS** |
| **`2026-11-30_180637`** (`#46`, handheld run) | `RUN_HANDHELD = 97.3%`, `RUN_WAIST_HIP = 0.0%`, `tr = 3`, **`phoneVo = 0`**, **`phoneGct = 0`** | `HH >= 80%`, `WH < 5%`, `0` RD leaks | **PASS** |
| **`2026-12-02_190618`** (`#47`, rear hip) & **`2026-12-02_060348`** (bike) + 14 walk/bike captures | `#47`: `RUN_WAIST_HIP = 97.3%`, `RUN_HANDHELD = 0.0%`; `060348`: `BIKE_FRONT_POCKET 59.8%`, `0` RD; 14 walk/bike captures: `0` VO/GCT | `WH >= 90%`, `HH < 5%`, `0` non-running RD | **PASS** |

---

## 3. Tier-1 Verification & Static Analysis Summary
- **Targeted Unit & Contract Suites (`81/81` PASS + `3/3` Corpus Replay Benchmarks PASS, `0` new Kotlin compiler warnings)**:
  - `SmartphoneRunningDynamicsEstimatorTest`: `7/7` (`TST-FIL-079.1`, `TST-FIL-079.2`, `TST-FIL-067.*`)
  - `PolarH10RunningDynamicsEstimatorTest`: `9/9` (`TST-FIL-079.1`, `TST-SET-118.*`, `TST-SET-124.*`)
  - `PhoneCarriageClassifierTest`: `42/42` (`TST-FIL-079.3`, `TST-FIL-073.*`, `TST-FIL-057.*`, `TST-FIL-044.*`, etc.; aligned unphysical unrotated accel in legacy fixtures `feedFrontPocketStep` & `TST_FIL_044_2` to physically consistent `ingestWorldVerticalAccel`)
  - `AttFusedRunningDynamicsTest`: `2/2` (`TST-FIL-067.3`)
  - `OfflineTelemetryReplayHarnessTest`: `3/3` corpus & paired benchmarks (`replay_pairedRauskommen8PhoneVsPolarH10_*`, `replay_smartphoneHipBeltRunningDynamics_*`, `replay_handheldRearHipFrontHipAndNonRunningCorpusCalibration_*`)
  - Governance Contracts: `ArchitectureConformanceContractTest` `15/15`, `DetailedDesignParityContractTest` `3/3`, `InterfaceSignatureDriftContractTest` `3/3`.
- **Static Analysis & Automated Evidence Bundle**:
  - `:app:detekt`: **`0` findings** across all modified Kotlin files.
  - `verify_requirement_governance.py --sync-indexes`: `REQ-FIL-079` & `TST-FIL-079` synced `[Verified]` across `docs/requirements.md`, `docs/tests.md`, `docs/system/sysreq_live_tracking.md`, and `docs/system/system_software_traceability.md`.
  - SHA-256 verified evidence bundle generated by `tools/auto_gate.py --ticket ATT-10361 --tier tier-a --base-ref sprint/2026-12-10_01_Früh --write-bundle`: `docs/engineering/test_evidence/tickets/ATT-10361/`.
