# Stage 5 Walkthrough & Verification: ATT-9787 - Recalibrate `PhoneCarriageClassifier` Flat Handlebar Scoring vs `BIKE_JERSEY_BACK`

**Ticket**: [ATT-9787](https://rainerblind.atlassian.net/browse/ATT-9787) | **Gate 3**: [ATT-9805](https://rainerblind.atlassian.net/browse/ATT-9805) (`Erledigt`) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166) (*Sensor Filtering & Fusion*)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-27_02_Spät` | **Branch**: `feature/ATT-9787` | **Date**: 2026-11-27  
**Requirements & Tests**: `REQ-FIL-056` (`req_tracking_cockpit_part3.md` `v1.0.89`) $\leftrightarrow$ `TST-FIL-056` (`tst_tracking_cockpit_part2.md` `v1.0.96`) -> **`[Verified]`**  
**Code Commit**: `6ce86ab7` (rebased onto `sprint/2026-11-27_02_Spät` `08c8a07c`) | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9787/`](../test_evidence/tickets/ATT-9787/)

---

## 1. Implementation Summary
1. **`PhoneCarriageClassifier.kt` (`1,496 -> 1,498 / 1,500` LoC, max edited line `104 <= 120`, `@JvmOverloads` ABI unchanged, `0` new Detekt findings)**:
   - Added single-`when` helper `handlebarInclinationScore(inc, sd)` (`inc < 18° && sd < 8.5° -> +3.2`, `< 28° && sd < 4.5° -> +2.0`, `< 35° && sd < 2.0° -> +0.8`, `>= 42° -> -1.8`, else `0.0`) keeping cyclomatic complexity strictly `<= 15`.
   - Recalibrated `scoreBikeHandlebar()` outdoor tolerances (`swingSdDeg < 3.8/+3.0, < 5.5/+1.5, else -2.5`; `yawResidualRms < 0.12/+2.2, < 0.32/+1.4, < 0.45/+0.2, else -2.0`; `baroStepRms < 0.22/+1.8, < 0.35/+1.0, < 0.55/0.0, else -1.5`).
   - Recalibrated `scoreBikeJerseyBack()` with explicit flat-orientation penalty (`< 18° -> -2.5`, `20°..<28° -> +0.4`, `28°..75° -> +2.0`) and added flat low-swing guard (`inc < 18° && sd < 8.5° -> -2.5`) in `scoreBikeFrontPocket()`.
   - Zero edits to `SmartphoneImuCadenceEstimator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, UI, DB, or `strings*.xml`.
2. **Unit & Replay Tests (`PhoneCarriageClassifierTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`)**:
   - Added `testFlatHandlebarZumBaecker63Envelope_classifiesHandlebarAndSuppressesPhantomCadence_tstFil056_1`, `testCyclingMountSeparation_angledStemJerseyBackFrontPocketAndFlatGust_tstFil056_2`, and `replay_flatHandlebarRoundTripAndPixel10ZumBaecker63_classifiesHandlebarZeroJerseyBack_tstFil056_3`.

---

## 2. Empirical Pixel 10 Replay Verification (`2026-11-27_060307.phone_raw.csv.gz`)
Executed `:app:replayRawTelemetry -PphoneRaw=/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-27_060307.phone_raw.csv.gz` (`657.0 s`, `135,411` events):
- **Carriage Mode Distribution**: **`BIKE_HANDLEBAR = 50.7%`** (both outbound & return riding legs `> 95%`), **`BIKE_JERSEY_BACK = 0.0%`**, **`BIKE_FRONT_POCKET = 0.0%`**, `STATIONARY = 41.2%`, `WALKING_TRANSITION = 7.8%`, `UNKNOWN = 0.3%` (`9` transitions).
- **Phantom Handlebar Cadence**: **`phone=n/a (n=0, strides=0)`** (eliminated all `116` fabricated `~60.3 spm` cadence samples).
- **Cross-Ride Preservation**: `2026-11-26_202109` (`Norma #10`) verified `0.0%` committed `BIKE_HANDLEBAR`; archived front-pocket/walking/running sidecars (`2026-11-22_081402`, `2026-11-23_*`, `2026-11-25_223826`, `2026-11-26_162202`) passed with zero regressions.

---

## 3. Tier-1 Targeted Verification Matrix (`147/147` PASS, `0` failed, `0` skipped)
*Scope: Tier-1 incremental `--rerun` across 8 dependent/contract suites (SHA-256 manifest in `docs/engineering/test_evidence/tickets/ATT-9787/`, bound to `6ce86ab7`); `:app:detekt` confirmed **`0` new findings** across all 3 touched files (`PhoneCarriageClassifier.kt`, `PhoneCarriageClassifierTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`) after Stage 6 Bounce 1/5 test-helper refactor.*

| Test Suite (`app/src/test/...`) | Count | Result | Verified `TST-FIL-056` Scope |
| :--- | :---: | :---: | :--- |
| `PhoneCarriageClassifierTest` | `31/31` | **PASS** | `TST-FIL-056.1`/`.2` flat/angled handlebar, jersey back, front pocket, flat gust + all legacy suites |
| `SmartphoneImuCadenceEstimatorTest` | `13/13` | **PASS** | `TST-FIL-056.3` `BIKE_HANDLEBAR` strict cadence suppression (`null`) & cycling/running cadence parity |
| `OfflineTelemetryReplayHarnessTest` | `23/23` | **PASS** | `TST-FIL-056.3` synthetic + Pixel 10 `2026-11-27_060307` & `2026-11-26_202109` + archived replays |
| `SpeedAndLocationDevice_ATTFusedTest` | `43/43` | **PASS** | `TST-FIL-056.3` live `BIKE_HANDLEBAR` `GCData[5] = '-'` suppression & pocket cadence integration |
| `KinematicSportTypeDiscriminatorTest` | `11/11` | **PASS** | Cycling/running sport discrimination parity |
| `MultisportTransitionDetectorTest` | `12/12` | **PASS** | Multisport transition parity |
| `ArchitectureConformanceContractTest` | `11/11` | **PASS** | `PhoneCarriageClassifier.kt = 1,498 / 1,500` LoC monolith ceiling |
| `InterfaceSignatureDriftContractTest` | `3/3` | **PASS** | `@JvmOverloads` constructor & public ABI invariance |

---

## 4. Emulator Smoke, Governance & Scope Invariants
- **Emulator Verification (`Rule 7.6` / `Rule 8.5`)**: `agent_emulator.py check-install-required` reported `INSTALL_REQUIRED=true` (`banalservice` runtime package). Deployed `installDebug` onto `emulator-5554` inside `agent_emulator.py exec --ensure`, cold-launched `com.atrainingtracker.debug/...MainActivityWithNavigation` (`0` crashes in `logcat -b crash -d`), and visually verified [`img/ATT-9787_emulator_smoke.png`](img/ATT-9787_emulator_smoke.png) via `read_file`.
- **UI Consistency**: `No UI changes.` | **Localization Parity**: `N/A - 0 string changes`.
- **Governance & Hygiene**: `verify_requirement_governance.py --sync-indexes` exit `0`; `feature/ATT-9787` preserved intact for Stage 6 Cold Review (no premature `--merge-ticket`).
