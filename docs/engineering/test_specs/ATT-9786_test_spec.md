# Stage 2 Test Specification: ATT-9786 - Cycling Road-Vibration Accel-ACF Footstrike Guard

**Ticket**: [ATT-9786](https://rainerblind.atlassian.net/browse/ATT-9786) | **Parent Epic**: [ATT-166](https://rainerblind.atlassian.net/browse/ATT-166)  
**Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`1 SP`) | **Date**: 2026-11-27  
**Traceability**: `REQ-FIL-057` (`docs/requirements/req_tracking_cockpit_part3.md` `v1.0.90`) $\leftrightarrow$ `TST-FIL-057` (`docs/tests/tst_tracking_cockpit_part2.md` `v1.0.97`) | **SYSREQs**: `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`  
**Localization Parity**: `N/A - 0 string changes`

---

## 1. Formal Requirements Summary (`REQ-FIL-057` `[Planned]`)
- **`REQ-FIL-057.1` (Accel-Only Cycling Road-Vibration Guard in `evaluateRawCandidate`)**: When hardware step cadence is absent (`stepFreqHz == null`), `PhoneCarriageClassifier` SHALL block accel-only ACF footstrike admission (`isAccelOnlyFootstrikeBlocked`) whenever:
  1. Active cycling context holds (`committedMode.isCyclingMode() || (sportHint == SportContextHint.CYCLING && !committedMode.isRunningMode() && committedMode != PhoneCarriageMode.WALKING_TRANSITION)`) AND either `stepDetectorRegistered == true` OR `(bikeSpeedEvalMps ?: effectiveSpeed) >= minOf(sportSpeedPriors.maxRunSpeedMps, 4.5 m/s)`; OR
  2. `stepDetectorRegistered == true` AND `effectiveSpeed != null && effectiveSpeed >= maxOf(5.5, sportSpeedPriors.maxRunSpeedMps)`.
  When blocked, `admittedRunStepFreqHz` SHALL resolve to `null`, preventing `hasActiveRunningCadence`, `suppressCyclingForFootstrikes`, `runningPrior += 5.0`, `allowHandheldGlanceBonus`, and `scoreRunWaistHip`/`scoreRunBicepArm` step bonuses from evicting `BIKE_*` modes.
- **`REQ-FIL-057.2` (Hardware-Step Authority, `hasActiveRunFootstrike` Parity & Runner/T2 Preservation)**: Hardware `TYPE_STEP_DETECTOR` cadence (`stepFreqHz >= 2.25 Hz`) SHALL remain unconditionally authoritative across all speeds/contexts. `hasActiveRunFootstrike(nowMs)` SHALL apply the identical `isAccelOnlyFootstrikeBlocked` guard on its accel-only fallback path. Permission-denied runners (`UNKNOWN`, `3.2 m/s` and `5.6 m/s`), `UNKNOWN`/`RUNNING` active-footstrike cycling masks, high-impact trail step-batching gaps (`impactRms >= 1.8`), and Triathlon T2 dismount joggers (`2.0 m/s`, `WALKING_TRANSITION -> RUN_*`) SHALL remain unaffected (`REQ-FIL-034.4`, `REQ-FIL-039.1`, `REQ-FIL-044.2`).
- **`REQ-FIL-057.3` (LoC, Detekt & Replay Integrity)**: `PhoneCarriageClassifier.kt` SHALL remain strictly `<= 1,500` LoC with unchanged `@JvmOverloads` ABI and `0` new Detekt findings across main & test; archived Pixel 10 `Norma #10` (`2026-11-26_202109.phone_raw.csv.gz`) replay SHALL emit `0` `RUN_WAIST_HIP` flips during cycling road-vibration bursts (`t=520..545 s`) and preserve `0.0%` `BIKE_HANDLEBAR` and `Zum Bäcker #63` (`2026-11-27_060307`) handlebar parity.

---

## 2. Verification Test Cases (`TST-FIL-057` `[Planned]`)

| ID | Test Class & Method | Scenario & Assertions (Given-When-Then) |
| :--- | :--- | :--- |
| **`TST-FIL-057.1`** | `PhoneCarriageClassifierTest#testCyclingRoadVibrationAccelAcf_doesNotSuppressBikeFrontPocketOrFlipToRun_tstFil057_1` | **Given** established `BIKE_FRONT_POCKET` (`sportHint = CYCLING`, `speed = 5.15–5.55 m/s`, `0` hardware steps) under BOTH `stepDetectorRegistered = true` (live Pixel 10) and `false` (replay/permission-denied), **When** a `6 s` `3.45 Hz` road-vibration accel burst (`rms ~2.5 m/s²`, `acf >= 0.55`) hits, **Then** `0` ticks classify `RUN_*` or `BIKE_JERSEY_BACK`, `currentMode == BIKE_FRONT_POCKET`, `hasActiveRunFootstrike == false`, and downstream `SmartphoneImuCadenceEstimator` emits no `> 90 spm` running cadence spike. Also verifies cold-start `UNKNOWN` cyclist at `5.8 m/s` (`stepDetectorRegistered = true`, `0` steps, `3.5 Hz` bumps) stays `BIKE_*`. |
| **`TST-FIL-057.2`** | `PhoneCarriageClassifierTest#testAccelFootstrikeGuard_preservesDeniedPermRunnersHardwareStepsAndT2Dismount_tstFil057_2` | **Given** (a) permission-denied runner (`UNKNOWN`, `stepDetectorRegistered = false`, `3.2 m/s` & `5.6 m/s`, `2.8–3.0 Hz` accel), (b) active cyclist (`CYCLING`, `BIKE_FRONT_POCKET`) with authentic hardware `TYPE_STEP_DETECTOR` (`2.8 Hz` steps), and (c) T2 dismount (`BIKE_FRONT_POCKET -> WALKING_TRANSITION -> 2.8 m/s` jog, `hint = CYCLING`, `stepDetectorRegistered = false`, `2.7 Hz` accel), **When** classified, **Then** all three classify `RUN_*` with `hasActiveRunFootstrike == true`. |
| **`TST-FIL-057.3`** | `OfflineTelemetryReplayHarnessTest#replay_norma10RoadVibrationAndCyclingAccelBursts_zeroRunFlips_tstFil057_3` + `ArchitectureConformanceContractTest` + `InterfaceSignatureDriftContractTest` | **Given** a synthetic front-pocket cycling ride (`5.3 m/s`, `0` steps, `6 s` `3.5 Hz` accel burst) AND archived Pixel 10 `2026-11-26_202109.phone_raw.csv.gz` (`Norma #10`, if present on host), **When** replayed via `OfflineTelemetryReplayHarness`, **Then** synthetic burst emits `0` `RUN_*` ticks (`100% BIKE_FRONT_POCKET`), `Norma #10` emits `0` `RUN_*` ticks across `t=520..545 s` and `0.0%` `BIKE_HANDLEBAR` overall, `Zum Bäcker #63` (`2026-11-27_060307`) retains `> 95%` `BIKE_HANDLEBAR` + `0` phantom cadence, and `PhoneCarriageClassifier.kt <= 1,500` LoC with `0` ABI drift and `0` new Detekt findings. |

---

## 3. Regression & Hygiene Scope
- Existing suites executed with `--rerun` (never `--rerun-tasks`): `PhoneCarriageClassifierTest`, `SmartphoneImuCadenceEstimatorTest`, `OfflineTelemetryReplayHarnessTest`, `SpeedAndLocationDevice_ATTFusedTest`, `KinematicSportTypeDiscriminatorTest`, `MultisportTransitionDetectorTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`.
- Detekt hygiene: all new test methods `<= 45` lines (`LongMethod <= 60`), cyclomatic complexity `<= 10` (`<= 15`), nesting depth `<= 2`, `0` destructuring `> 3`, every added/modified line `<= 120` chars.
