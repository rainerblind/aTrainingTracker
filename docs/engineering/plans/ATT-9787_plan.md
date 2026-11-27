# Stage 3 Implementation Plan: `ATT-9787`

**Ticket**: `ATT-9787` (`2 SP`, `tier-a`) | **Requirements**: `REQ-FIL-056` | **Tests**: `TST-FIL-056` | **Base**: `sprint/2026-11-27_02_Spät` (`11d07ca1`)

## 1. SWE.2 Architectural Decomposition & File Scope
- **Minimal blast radius**: Strictly `1` production file (`PhoneCarriageClassifier.kt:896–968`); `0` edits to `SmartphoneImuCadenceEstimator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, `OfflineTelemetryReplayHarness.kt`, `KinematicSportTypeDiscriminator.kt`, UI, DB, or `strings*.xml` (`0` `SWE.2`/`SWE.3`/`SYS.2`/`SYS.3` structural changes).
- **Exact modified files (3)**:
  1. `app/src/main/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifier.kt` (**LoC budget: `1,496 -> 1,497 / 1,500` LoC**, strictly `<= 1,500`; `@JvmOverloads` constructor ABI unchanged; Detekt clean with `@Suppress("MagicNumber", "TooManyFunctions", "ComplexMethod", "ReturnCount")` already present).
  2. `app/src/test/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifierTest.kt`: add `TST-FIL-056.1` & `TST-FIL-056.2` unit tests (all existing tests untouched).
  3. `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarnessTest.kt`: add `TST-FIL-056.3` synthetic flat-handlebar round-trip + conditional Pixel 10 `2026-11-27_060307` & `2026-11-26_202109` replay test.

## 2. Atomic Implementation Steps
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**:
   - Execute `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate <GATE3_SUBTASK>` and confirm `exit 0` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 2 — Recalibrate `scoreBikeHandlebar()`, `scoreBikeJerseyBack()`, and `scoreBikeFrontPocket()` in `PhoneCarriageClassifier.kt:896–968` (`REQ-FIL-056.1`, `+1` net LoC -> `1,497 / 1,500` LoC)**:
   - **`scoreBikeHandlebar()` (`lines 896–915`, `20 -> 28` LoC)**:
     ```kotlin
     if (o != null) {
         score += if (o.swingSdDeg < 3.8) 3.0 else if (o.swingSdDeg < 5.5) 1.5 else -2.5
         score += when {
             o.meanInclinationDeg < 18.0 && o.swingSdDeg < 8.5 -> 3.2
             o.meanInclinationDeg < 28.0 && o.swingSdDeg < 4.5 -> 2.0
             o.meanInclinationDeg < 35.0 && o.swingSdDeg < 2.0 -> 0.8
             o.meanInclinationDeg >= 42.0 -> -1.8
             else -> 0.0
         }
     }
     if (yawResidualRms != null) {
         score += if (yawResidualRms < 0.12) 2.2 else if (yawResidualRms < 0.32) 1.4
             else if (yawResidualRms < 0.45) 0.2 else -2.0
     }
     if (baroStepRms != null) {
         score += if (baroStepRms < 0.22) 1.8 else if (baroStepRms < 0.35) 1.0
             else if (baroStepRms < 0.55) 0.0 else -1.5
     }
     if (speedMps != null && speedMps > 2.2) score += 0.3
     ```
   - **`scoreBikeJerseyBack()` (`lines 917–946`, `30 -> 22` LoC by replacing verbose 3-branch `when` blocks with single-line `if / else if` matching sibling scorers)**:
     ```kotlin
     if (o != null) {
         score += when {
             o.meanInclinationDeg in 28.0..75.0 -> 2.0
             o.meanInclinationDeg >= 20.0 && o.meanInclinationDeg < 28.0 -> 0.4
             o.meanInclinationDeg < 18.0 -> -2.5
             else -> 0.0
         }
         score += if (o.swingSdDeg in 1.2..8.5) 2.0 else if (o.swingSdDeg < 1.2) 0.4 else -2.0
     }
     if (yawResidualRms != null) {
         score += if (yawResidualRms in 0.06..0.28) 2.2 else if (yawResidualRms < 0.06) 0.4 else -1.5
     }
     if (baroStepRms != null) {
         score += if (baroStepRms in 0.15..0.34) 2.0 else if (baroStepRms < 0.15) 0.2 else -1.0
     }
     ```
   - **`scoreBikeFrontPocket()` (`lines 948–968`, `20 -> 21` LoC)**:
     - Inside `if (o != null)`, append `if (o.meanInclinationDeg < 18.0 && o.swingSdDeg < 8.5) score -= 2.5`.
   - Verify exact LoC: `wc -l PhoneCarriageClassifier.kt` = **`1,497 / 1,500` LoC** (`<= 1,500`).
3. **Step 3 — Author `TST-FIL-056.1`–`.3` Unit & Replay Regression Tests (`REQ-FIL-056.1`–`.3`)**:
   - In `PhoneCarriageClassifierTest.kt`:
     - `testFlatHandlebarZumBaecker63Envelope_classifiesHandlebarAndSuppressesPhantomCadence_tstFil056_1`: feeds flat-handlebar outbound (`inc = 3.4°`, `swingSd ≈ 2.8°`, `yawResRms ≈ 0.22`, `baroStepRms ≈ 0.27`) and return (`inc = 3.6°–4.4°`, `swingSd ≈ 3.5°–3.8°`, `yawResRms ≈ 0.28`, `baroStepRms ≈ 0.30–0.32`) telemetry through `PhoneCarriageClassifier` AND forwards every tick's mode + realistic handlebar vibration into `SmartphoneImuCadenceEstimator`, asserting `BIKE_HANDLEBAR` (`> 95%` of post-warmup ticks, `0` `BIKE_JERSEY_BACK`) and `0` non-null cadence emissions.
     - `testCyclingMountSeparation_angledStemJerseyBackFrontPocketAndFlatGust_tstFil056_2`: asserts angled stem (`20°`, `sd = 2.0°`, `yaw = 0.18`, `baro = 0.22`) -> `BIKE_HANDLEBAR`; flat corner/wind gust (`5°`, `sd = 4.5°`, `yaw = 0.40`, `baro = 0.50`) -> `BIKE_HANDLEBAR`; upright `BIKE_JERSEY_BACK` (`35°`, `45°`, `65°`, `sd = 3.0°–6.5°`, `yaw = 0.15–0.25`, `baro = 0.18–0.30`) -> `BIKE_JERSEY_BACK`; and `BIKE_FRONT_POCKET` (`50°–55°`, `sd = 6.0°–10.0°`, `baro = 1.0–2.5`) -> `BIKE_FRONT_POCKET`.
   - In `OfflineTelemetryReplayHarnessTest.kt`:
     - `replay_flatHandlebarRoundTripAndPixel10ZumBaecker63_classifiesHandlebarZeroJerseyBack_tstFil056_3`: synthetic flat-handlebar outbound + stop + return sidecar AND conditional Pixel 10 `2026-11-27_060307.phone_raw.csv.gz` (probing both Dropbox `raw_sensor/` and `aTrainingTracker_raw_telemetry/`) asserting `> 95%` `BIKE_HANDLEBAR` and `0.0%` `BIKE_JERSEY_BACK` across both riding legs (`t = 33..196 s`, `t = 458..618 s`), plus conditional `2026-11-26_202109.phone_raw.csv.gz` (`Norma #10`) asserting `0.0%` `BIKE_HANDLEBAR`.

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: `PhoneCarriageClassifier.kt <= 1,500` LoC (`1,497/1,500`); `@JvmOverloads` constructor ABI unchanged; `100%` pass on existing `PhoneCarriageClassifierTest`, `SmartphoneImuCadenceEstimatorTest`, `SpeedAndLocationDevice_ATTFusedTest`, and archived replays; `0` edits to `SmartphoneImuCadenceEstimator.kt`, `SpeedAndLocationDevice_ATTFused.kt`, UI, DB, or strings.
- **Stage 4/5 Verification Commands** (via `--verify-warm` / `parallel_sprint_lock.py`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-9787 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*PhoneCarriageClassifierTest*" --tests "*SmartphoneImuCadenceEstimatorTest*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*SpeedAndLocationDevice_ATTFusedTest*" --tests "*KinematicSportTypeDiscriminatorTest*" --tests "*MultisportTransitionDetectorTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*"`
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-9787 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:replayRawTelemetry -PphoneRaw=/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-27_060307.phone_raw.csv.gz`
  - `python3 tools/auto_gate.py --ticket ATT-9787 --tier tier-a --write-bundle --advance-jira`
- **Rollback**: Single atomic `git revert` on `feature/ATT-9787`; zero DB/schema risk.
