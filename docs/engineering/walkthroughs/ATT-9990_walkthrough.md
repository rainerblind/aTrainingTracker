# Stage 5: Verification & Walkthrough - ATT-9990: Tighten `BIKE_JERSEY_BACK` vs `BIKE_FRONT_POCKET` Separation

**Ticket**: `ATT-9990` (`2 SP`, `Verbesserung`, `tier-a`) | **Parent Epic**: `ATT-166` | **Target Release**: `V5.0.0`  
**Active Sprint**: `2026-12-02_01_Früh` (carryover from `2026-12-01_03_Nacht`) | **Branch**: `feature/ATT-9990` | **Gate 3**: `ATT-9995` (`Erledigt`)  
**Requirements Verified**: `REQ-FIL-068` (`REQ-FIL-068.1`–`.3`) | **Tests Verified**: `TST-FIL-068` (`TST-FIL-068.1`–`.3`)  
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9990/manifest.json`](file:///home/rainer/AndroidStudioProjects/aTrainingTracker/docs/engineering/test_evidence/tickets/ATT-9990/manifest.json)  
**Author**: AI Agent 1 (`agent1`) | **Date**: 2026-12-02

---

## 1. Summary of Implemented Changes & Architecture Compliance
* **`PhoneCarriageClassifier.kt` (`1,498 / 1,500` LoC, `<= 120` chars/line on all edited lines, `0` compiler warnings, `0` Detekt findings)**:
  * Passed the existing zero-allocation 6 s 3D gyroscope magnitude RMS (`rawGyroRms`, fed $\sqrt{\omega_x^2+\omega_y^2+\omega_z^2}$ by live `AttFusedHorizontalController` and `OfflineTelemetryReplayHarness`) from `evaluateRawCandidate()` into `scoreBikeJerseyBack()` and `scoreBikeFrontPocket()`, contributing `0.0` when `rawGyroRms == null` (graceful gyro-free degradation).
  * Recalibrated `scoreBikeJerseyBack()`: strengthened flat-handlebar guard (`meanInclinationDeg < 18.0 -> -4.5`), softened the torso-sway/bump band (`<= 7.5 -> +2.8`, `<= 11.5 -> +1.4`, `<= 13.5 -> -1.2`), widened `yawResidualRms` (`<= 0.35 -> +2.4`, `<= 0.50 -> +1.0`), and applied zero-inflation `rawGyroRms` penalties (`>= 1.45 -> -3.2`, `>= 1.15 -> -1.2`, `< 1.15 -> 0.0`) preserving `scoreBikeHandlebar()` dominance.
  * Recalibrated `scoreBikeFrontPocket()`: raised `swingSdDeg` floor (`>= 15.0 -> +4.6`, `>= 12.5 -> +3.0`, `>= 11.0 -> +0.8`, `>= 9.0 -> -1.2`, `< 9.0 -> -2.8`), raised `yawResidualRms` thresholds (`>= 0.50 / 0.38 / 0.28`), gated `dominantFreqHz` at `swingSdDeg >= 11.0`, and added symmetric `rawGyroRms` separation (`>= 1.45 -> +2.8`, `>= 1.15 -> +1.2`, `< 1.00 -> -2.8`, else `-1.0`).
  * Preserved `@JvmOverloads` constructor/public ABI, `scoreBikeHandlebar()`, `scoreRun*()`, and `PhoneCarriageMode` codes `-1..7`. Zero UI, string (`N/A - 0 string changes`), or SQLite schema edits.
* **SWE.3 & Living Documentation**: Synchronized `docs/architecture/detailed_design/fusion_ekf.md` (`v1.0.8`), promoted `REQ-FIL-068` (`req_tracking_cockpit_part3.md` `v1.0.130`, `docs/requirements.md` `v1.0.281`) and `TST-FIL-068` (`tst_tracking_cockpit_part2.md` `v1.0.140`, `docs/tests.md` `v1.0.280`) to `[Verified]`.

---

## 2. Verification Matrix (Tier-1 Targeted + 16-Session Corpus + Emulator Smoke)
**Explicit Scope**: Tier-1 targeted unit, integration, 16-session archived corpus replay, and architecture/ABI/SWE.3 contract suites (`10` Android suites, `159/159` PASS, `0` fail, `0` err, `0` skip) + `:app:detekt` (`0` findings on touched files) + `:app:assembleDebug` + live `emulator-5554` smoke + `tools/verify_requirement_governance.py` + `tools/auto_gate.py --ticket ATT-9990 --tier tier-a --write-bundle`.

| Suite / Verification Target | Result | Coverage & Invariants |
| :--- | :---: | :--- |
| `PhoneCarriageClassifierTest` | **39 / 39 PASS** | `@Tst("TST-FIL-068.1")` (sustained `10 s` jersey sway/turns `8.5–11.3°` at low 3D gyro + flat-handlebar hard turn), `@Tst("TST-FIL-068.2")` (front-pocket `161214`/`081402` envelopes, gyro-free fallback, non-finite guard), coasting/upgrade & handlebar invariants |
| `OfflineTelemetryReplayHarnessTest` | **28 / 28 PASS** | `@Tst("TST-FIL-068.3")` synthetic 3D-gyro/gyro-free replays + **all 16 archived Pixel 10 corpus sessions** (see Section 3) + aligned `tstFil057_3` accel-ACF guard |
| `SpeedAndLocationDevice_ATTFusedTest` / `*BANALServiceIntegrationTest` | **47 / 47 PASS** | 43 unit + 4 service-integration regression tests (`seedPocketEvidence`, cadence/strides gating, IMU lifecycle) |
| `KinematicSportTypeDiscriminatorTest` / `MultisportTransitionDetectorTest` | **23 / 23 PASS** | 11 + 12 adjacent odometry/sport-mode regression tests |
| `ArchitectureConformance` / `InterfaceSignatureDrift` / `DetailedDesignParity` / `AdrCompleteness` | **22 / 22 PASS** | `PhoneCarriageClassifier.kt` `1,498 / 1,500` LoC, `@JvmOverloads` ABI parity, `fusion_ekf.md` `v1.0.8` parity (`14+3+3+2`) |
| `:app:detekt` | **PASS (`0`)** | `0` violations/warnings across all 4 modified Kotlin files |
| `:app:assembleDebug` + `emulator-5554` smoke | **PASS (`0` crashes)** | Streamed install `app-debug.apk` inside `agent_emulator.py exec --ensure`; cold launch `MainActivityWithNavigation` `Status: ok`, `PID=4987`, `CRASH_FATAL_COUNT=0` |

---

## 3. 16-Session Archived Pixel 10 Corpus & Acceptance Criteria Sign-Off
All 16 archived `.phone_raw.csv.gz` sessions in `/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/` executed and passed inside `OfflineTelemetryReplayHarnessTest` (`28/28` PASS):
* **AC-1 (`2026-12-01_155709` *zum Metzger*)**: **MET** — `>= 90%` cycling `BIKE_JERSEY_BACK`, `0` mid-ride `BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET` swaps, `0.0%` `BIKE_HANDLEBAR` (plus `0` swaps on synthetic 3D-gyro & gyro-free `>= 95%` `JB` replays).
* **AC-2 (`2026-12-01_161214` *Zum andern Metzger* & `2026-11-22_081402` *Zum Bäcker #60*)**: **MET** — `>= 85%` (`161214`) and `>= 90%` (`081402`) cycling `BIKE_FRONT_POCKET` dominance with `0.0%` `BIKE_JERSEY_BACK`.
* **AC-3 (Remaining 13 Archived Corpus Sessions)**: **MET** — Zero regressions across 3 jersey rides (`11-26_202109`, `11-28_090621`, `11-28_114905`), 4 handlebar rides (`11-27_060307`, `11-29_092819`, `11-30_060556`, `12-01_060535` `>= 95%` `HB`), 2 runs (`11-26_162202` `RUN_WH`, `11-30_180637` `RUN_HH` `0` `BIKE_*`), 3 walks (`11-23_093732`, `11-23_171814`, `11-25_223826`), and 1 stationary (`11-23_182416`).
* **AC-4 (Architecture LoC/ABI/Detekt Contracts & Handoff)**: **MET** — `PhoneCarriageClassifier.kt` `1,498 / 1,500` LoC, `0` Detekt issues, `@JvmOverloads` ABI intact, branch `feature/ATT-9990` preserved intact for Stage 6 Cold Final Review (`Final Review (Agent)`).
