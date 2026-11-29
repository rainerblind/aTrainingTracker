# Stage 1 Analysis: `ATT-9856` — Fix Jacket Back Pocket Misclassification as `BIKE_FRONT_POCKET` Under Clothing Baro Noise

**Ticket**: `ATT-9856` (`2 SP`, `tier-a`, Bug, `severity-major`) | **Target Release**: `V5.0.0` | **Epic**: `ATT-166`

## 1. Problem Domain & Code-Grounded Forensic Root Cause Analysis
Across three Pixel 10 jacket-back-pocket cycling sessions (`2026-11-28_114905`, `2026-11-28_090621`, `2026-11-26_202109`), `PhoneCarriageClassifier` misclassifies `74%–100%` of moving cycling ticks as `BIKE_FRONT_POCKET (4)` instead of `BIKE_JERSEY_BACK (3)`. Independent 1-Hz feature extraction across all 5 archived Pixel 10 cycling sessions confirms sharp kinematic separation alongside complete barometric overlap:

| Archived Session (Ground Truth) | `inc` (p10–p90) | `swingSd` (p25 / p50 / p75) | `yawRes` (p25 / p50 / p75) | `baro1Hz` (p25 / p50 / p90) |
| :--- | :---: | :---: | :---: | :---: |
| `2026-11-28_114905` (`BIKE_JERSEY_BACK`) | `50.3–57.7°` | `2.60 / 3.52 / 4.95°` | `0.21 / 0.25 / 0.37 rad/s` | `1.85 / 2.67 / 4.91 m/s` |
| `2026-11-28_090621` (`BIKE_JERSEY_BACK`) | `50.7–60.3°` | `2.17 / 2.88 / 3.78°` | `0.19 / 0.24 / 0.30 rad/s` | `1.37 / 1.84 / 3.04 m/s` |
| `2026-11-26_202109` (`BIKE_JERSEY_BACK`) | `47.2–56.0°` | `2.44 / 3.35 / 4.86°` | `0.20 / 0.25 / 0.33 rad/s` | `1.17 / 1.55 / 2.66 m/s` |
| `2026-11-22_081402` (`BIKE_FRONT_POCKET`) | `37.8–68.2°` | `17.03 / 17.68 / 19.10°` | `0.59 / 0.71 / 0.81 rad/s` | `2.28 / 3.73 / 7.89 m/s` |
| `2026-11-27_060307` (`BIKE_HANDLEBAR`) | `1.5–6.4°` | `2.25 / 2.75 / 3.69°` | `0.17 / 0.23 / 0.29 rad/s` | `0.19 / 0.25 / 0.52 m/s` |

### Verified Failure Chain (`Rule 8.7`)
| Stage / File | Verified Location | Exact Mechanism |
| :--- | :--- | :--- |
| Baro Over-Weighting | `PhoneCarriageClassifier.kt:942-943, 961-963` | `scoreBikeJerseyBack()` rewards `baroStepRms in 0.15..0.34` (`+2.0`) and penalizes `> 0.34` (`-1.0`), while `scoreBikeFrontPocket()` rewards `>= 0.35` (`+2.6`) — a `3.6`-point baro swing against every winter-jacket back-pocket second (`baro1Hz = 0.93–4.91 m/s`). |
| Stale Global Startup Refinement | `PhoneCarriageClassifier.kt:572` | `inStartupRefinement` compares `candidateSinceMs - firstSampleTimestampMs <= 10_000L` (anchored at workout `t = 0`). After walking/standing (`t >= 29 s`) or shop stops (`t = 81 s`, `253 s`, `487 s`), mount-up swing (`sd = 10–15°`, `yaw = 0.6–0.8`) lingers in the 6 s window, committing `BIKE_FRONT_POCKET` first; `3–13 s` later when torso kinematics settle to `BIKE_JERSEY_BACK`, `inStartupRefinement` is already `false`, trapping the leg in `60 s` `UNLIKELY_TRANSITION_FALLBACK_DWELL_MS`. |
| Asymmetric `JB -> FP` Ratchet | `PhoneCarriageClassifier.kt:597-606, 616-626` | `isUnlikelyDirectSwap(FP, JB) == true` (`60 s`) while `isUnlikelyDirectSwap(JB, FP) == false` (`4 s` `mountHysteresisMs`), so a `4 s` bump flips `JB -> FP` and any `2 s` corner resets the `60 s` escape timer. |
| Tight `BIKE_JERSEY_BACK` Baro Profile | `PhoneCarriageMode.kt:148-157` | `BIKE_JERSEY_BACK.profile` sets `baroMedianWindowSize = 5`, `baroMaxSlewRateMps = 1.0`, `rBaroM2 = 0.6`, `ertsBaroVarianceM2 = 0.6` — too tight for real `1.5–3.5 m/s` jacket baro pumping once rides classify accurately. |

## 2. Independent Peer Review & Verification (4-Augen-Prinzip)
1. **Scoring Recalibration Alone Leaves `114905` at `0%` `BIKE_JERSEY_BACK`**: Simulating kinematics-anchored scoring alone raises raw `JB` win rate to `82.6%–94.3%` across all 3 jacket rides, yet committed `114905` remains `0.0%` `BIKE_JERSEY_BACK` because workout-global `STARTUP_REFINEMENT_WINDOW_MS` (`:572`) expired before leg mount-up (`t = 29 s`). Adding per-leg `cyclingRegimeSinceMs` (`POST_MOUNT_REFINEMENT_WINDOW_MS = 15_000L`, set strictly on non-`UNKNOWN`, non-cycling -> cycling entry) raises committed cycling `BIKE_JERSEY_BACK` to `85.2%` (`114905`), `97.8%` (`090621`), and `90.1%` (`202109`) while keeping `081402` at `100.0%` cycling `BIKE_FRONT_POCKET` (`0.0%` `JB`) and `060307` at `100.0%` cycling `BIKE_HANDLEBAR` (`0.0%` `JB`).
2. **Chesterton's Fence on `tstFil050_2` (`ATT-9710`) & `tstFil056_2` (`ATT-9787`)**:
   - Making `isUnlikelyDirectSwap(JB, FP) = true` (`60 s`) would break `tstFil050_2` Subtest 3 (`PhoneCarriageClassifierTest.kt:2455-2468`, which asserts `JB -> FP` upgrades in `9 s` without handling burst when sustained thigh pedaling begins after coasting). Raising `requiredDwellMs(JB, FP)` to `maxOf(mountHysteresisMs, 6_000L)` rejects `4 s` bumps while passing `tstFil050_2` (`candidateSinceMs` forms at `t = 14 s`, commits at `t = 20 s < 21 s`). Keeping `cyclingRegimeSinceMs = Long.MIN_VALUE` on cold `UNKNOWN -> BIKE_*` preserves `tstFil050_2` Subtest 1 (`coastClf` `25 s` coasting immunity).
   - `PhoneCarriageClassifierTest.kt:3109` (`fp_50`: `sd = 6.22°`, `yaw = 0.269`, `baro = 0.88`) encoded the pre-`ATT-9856` baro-driven boundary (identical kinematics to `jb_65` at `:3095`: `sd = 6.36°`, `yaw = 0.247`, `baro = 0.23`); aligning `fp_50` to genuine front-pocket kinematics (`sd >= 9°`, `yaw >= 0.35`) reconciles `TST-FIL-056.2` with `REQ-FIL-061`.
3. **LoC Headroom Constraint**: `PhoneCarriageClassifier.kt` is currently `1,496 / 1,500` LoC (`ArchitectureConformanceContractTest`). Consolidating the 4 repeated `committedMode = ...` blocks (`:517, :533, :555, :585`) into one `commitMode(newMode, nowMs)` helper keeps `PhoneCarriageClassifier.kt <= 1,498 / 1,500` LoC.

## 3. Scope Boundaries & Chesterton's Fence (`REQ-PRO-022`)
- **In Scope**: `PhoneCarriageClassifier.kt`, `PhoneCarriageMode.kt`, `PhoneCarriageClassifierTest.kt`, `OfflineTelemetryReplayHarnessTest.kt`, `ExtendedRtsAltitudeSlopeSmootherTest.kt`, and SWE.3 `docs/architecture/detailed_design/fusion_ekf.md`.
- **Out of Scope**: `scoreBikeHandlebar()`, `SmartphoneImuCadenceEstimator.kt`, `AltitudeAndSlopeDevice_ATTFused.kt`, `ErtsPostWorkoutRecomputer.kt`, `PhoneCarriageMode` integer codes `-1..7`, SQLite schemas, UI, and `strings*.xml` (`0` edits).
- **Chesterton's Fence (`REQ-PRO-022`)**:
  1. *Original Requirement ID & Target*: Refines `REQ-FIL-028.1`/`.3`, `REQ-FIL-050.2`/`.3`, `REQ-FIL-056.1`/`.2` (`fp_50` test envelope) via net-new `REQ-FIL-061` in `PhoneCarriageClassifier.kt` and `PhoneCarriageMode.kt`.
  2. *Historical Origin & Commit Trace*: `fee3e805` (`ATT-8890`), `fb010da7` (`ATT-9710`), `709e6796` (`ATT-9787`), `9e2c2087` (`ATT-9786`).
  3. *Root Reason for Existing Formulation*: Early scoring assumed quiet jersey baro (`<= 0.34 m/s`); `ATT-9710` gated `FP -> JB` globally against `t = 0` for `081402` downhill coasting before multi-stop jacket-pocket telemetry existed.
  4. *Preservation of Core Invariants*: Preserves flat/angled/aero `BIKE_HANDLEBAR` (`REQ-FIL-056`), downhill coasting `60 s` immunity & handling-gated swaps (`REQ-FIL-050`), `JB -> FP` no-handling upgrade, road-vibration footstrike guard (`REQ-FIL-057`), `PhoneCarriageMode` codes `-1..7`, `@JvmOverloads` ABI, and `PhoneCarriageClassifier.kt <= 1,500` LoC.

## 4. Change Impact Analysis (`REQ-PRO-064` / ASPICE SUP.10)
- **Affected Requirements**: Adds `REQ-FIL-061` (`.1`–`.4`) under `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010` (`0` external sensor/HAL/RF/cloud API changes -> `SYS.2`/`SYS.3` unchanged).
- **Affected Architecture Elements**: `PhoneCarriageClassifier.kt` (`1,496 -> <= 1,498 / 1,500` LoC), `PhoneCarriageMode.kt` (`256 -> 256 / 1,500` LoC), SWE.3 `docs/architecture/detailed_design/fusion_ekf.md` (`REQ-PRO-114`). Downstream consumers (`AltitudeAndSlopeDevice_ATTFused`, `ExtendedRtsAltitudeSlopeSmoother`, `ErtsPostWorkoutRecomputer`, `SmartphoneImuCadenceEstimator`) read `PhoneCarriageMode.profile` dynamically with zero code edits.
- **Verification Impact & Test Surface**: `TST-FIL-061.1`–`.3` in `PhoneCarriageClassifierTest.kt`, `ExtendedRtsAltitudeSlopeSmootherTest.kt`, `OfflineTelemetryReplayHarnessTest.kt` + regression on `ErtsPostWorkoutRecomputerTest`, `SmartphoneImuCadenceEstimatorTest`, `AltitudeAndSlopeDevice_ATTFusedTest`, `SpeedAndLocationDevice_ATTFusedTest`, and build contract suites.
- **Risk Assessment & Invariants**: `HIGH` (`tier-a`, core sensor-fusion carriage classifier & EKF/ERTS barometric noise profile); `2 SP` (Fibonacci) confirmed. Invariants: pure-JVM math, unchanged `@JvmOverloads` ABI & enum codes `-1..7`, `0` UI/string/DB edits, `<= 1,500` LoC caps, `0` new Detekt/compiler warnings.
