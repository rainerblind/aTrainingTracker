# Stage 3 Implementation Plan: `ATT-9750` (Rev 1 — Gate 3 Revision Addressed)

**Ticket**: `ATT-9750` (`1 SP`, `tier-a`) | **Requirements**: `REQ-FIL-053` | **Tests**: `TST-FIL-053` | **Base**: `sprint/2026-11-26_03_Nacht` (`5c34ce1e`)

## 1. SWE.2 Architectural Decomposition & File Scope
- **Minimal blast radius**: Strictly `1` production file (`PhoneCarriageClassifier.kt`); `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `OfflineTelemetryReplayHarness.kt`, `KinematicSportTypeDiscriminator.kt`, `SmartphoneImuCadenceEstimator.kt`, or any UI/DB/strings files (`0` `SWE.2`/`SWE.3`/`SYS.2`/`SYS.3` structural changes).
- **Exact modified files (3)**:
  1. `app/src/main/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifier.kt` (**LoC budget: `1,491 -> 1,496 / 1,500` LoC**, strictly `<= 1,500`; `@JvmOverloads` ABI unchanged).
  2. `app/src/test/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifierTest.kt`: add `TST-FIL-053.1` & `TST-FIL-053.2` unit tests (all existing tests untouched).
  3. `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarnessTest.kt`: add `TST-FIL-053.3` synthetic indoor-arrival walk + conditional Pixel 10 `2026-11-25_223826` replay test.

## 2. Atomic Implementation Steps
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**:
   - Execute `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-9779` and confirm `exit 0` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 2 — Gate `lastGnssSpeedMps` & `gnssSpeedSamples` Admission + Clear Stale Buffer in `ingestGnssSpeed()` (`REQ-FIL-053.1`, `lines 372–379`, `+6` LoC)**:
   - Compute `val accTrusted = isAccuracyTrusted(accuracyMeters)` once and reuse it for both speed state and `positionSamples`:
     ```kotlin
     val isNewerOrEqualGnss = lastGnssTimestampMs == Long.MIN_VALUE || timestampMs >= lastGnssTimestampMs
     val accTrusted = isAccuracyTrusted(accuracyMeters)
     if (isNewerOrEqualGnss && speedMps.isFinite() && speedMps >= 0.0) {
         lastGnssTimestampMs = timestampMs
         lastGnssAccuracyMeters = accuracyMeters
         if (accTrusted) {
             lastGnssSpeedMps = speedMps
             gnssSpeedSamples.addLast(SpeedSample(timestampMs, speedMps))
         } else {
             lastGnssSpeedMps = null
             gnssSpeedSamples.removeIf { it.speedMps >= SportSpeedPriors.MIN_BIKE_SPEED_FLOOR_MPS }
         }
     }
     if (accTrusted &&
     ```
   - Keeps `lastGnssTimestampMs` and `lastGnssAccuracyMeters` updated monotonically (`poorGnssAccuracy` preserved; lagged older packets still rejected by `isNewerOrEqualGnss`), preserves `isAccuracyTrusted(null) == true` (`triggerDecayTick` & legacy callers), and prunes only `>= SportSpeedPriors.MIN_BIKE_SPEED_FLOOR_MPS` (`1.8 m/s`) from `gnssSpeedSamples` on `!accTrusted` so a pre-outage `19.9 m` `2.98 m/s` fix cannot blend into `< 2 s` resumed walking fixes while preserving authentic `< 1.8 m/s` walking baselines across interleaved legacy coarse fixes (`2026-11-23_171814`).
3. **Step 3 — Guard Sub-Walking-Step `UNKNOWN` Return, Reset `candidateSinceMs`, & Compact KDoc (`REQ-FIL-053.1`, `lines 497–500` `+1` LoC, `line 654` `+0` LoC, `lines 1320–1324` `-2` LoC)**:
   - In `classify()` (`line 497`, `+1` LoC): add `candidateSinceMs = Long.MIN_VALUE` inside `if (rawCandidate == PhoneCarriageMode.UNKNOWN)` alongside `nonStationarySinceMs = Long.MIN_VALUE`.
   - In `evaluateRawCandidate()` (`line 654`, `+0` LoC): widen the no-speed guard to:
     ```kotlin
     if (effectiveSpeed == null && (effectiveRunStepFreqHz == null || effectiveRunStepFreqHz < 1.15)) {
     ```
     so active walkers WITH `TYPE_STEP_DETECTOR` taking slow indoor doorway steps (`0.40..<1.15 Hz`) under untrusted GNSS (`effectiveSpeed == null`) never bypass line 654 into Section 3 (`BIKE_FRONT_POCKET` under `UNKNOWN` or `RUN_WAIST_HIP` under `RUNNING`), while preserving `walkingStepBand` (`1.15..2.30 Hz`) and `hasActiveRunningCadence` (`>= 2.25 Hz`) when `effectiveSpeed == null`.
   - Compact the 4-line KDoc above `isAccuracyTrusted()` (`lines 1320–1324`) into 2 concise lines citing `REQ-FIL-043.2`, `REQ-FIL-043.3`, and `REQ-FIL-053.1` (`-2` LoC).
   - Verify exact LoC: `wc -l PhoneCarriageClassifier.kt` = **`1,496 / 1,500` LoC** (strictly `<= 1,500` LoC).
4. **Step 4 — Author `TST-FIL-053.1`–`.3` Unit & Replay Tests (`REQ-FIL-053.1`–`.3`)**:
   - In `PhoneCarriageClassifierTest.kt`:
     - `testIndoorUntrustedGnssSpeedSpikes_excludedFromSpeedBufferAndHoldWalking_tstFil053_1`: covers (a) zero-step walk (`UNKNOWN` & `RUNNING`, non-quiet IMU) entering `29.1–65.3 m` (`2.18–4.45 m/s`) + `0.0`/`-1.0`/`NaN`/`+Inf` multipath after `19.9 m` `2.98 m/s` -> `0` `BIKE_FRONT_POCKET`/`RUN_*` flips and clean `STATIONARY` once quiet; (b) active `TYPE_STEP_DETECTOR` slow doorway steps (`~0.80 Hz < 1.15 Hz`) under `acc = 39.8 m` (both `UNKNOWN` & `RUNNING`) -> holds `WALKING_TRANSITION` (`0` `BIKE_FRONT_POCKET`/`RUN_WAIST_HIP` flips); (c) `< 2 s` post-multipath trusted `1.5–1.65 m/s` walk resumption after `19.9 m` `2.98 m/s` + `29.1 m` blip -> stays `WALKING_TRANSITION` (proving `gnssSpeedSamples.clear()`).
     - `testUntrustedGnssUnknownGap_resetsCandidateDwellAndPreservesCanopyWheelAndNullAccuracy_tstFil053_2`: verifies `UNKNOWN` gap resets `candidateSinceMs`, `BIKE_FRONT_POCKET` holds across 6 s `acc = 35 m` canopy, active wheel (`4.5 m/s`) bypasses `acc = 45 m` GNSS, `accuracyMeters = null` (`0.0 m/s`) stays trusted, and lagged older untrusted fixes are ignored without clearing `gnssSpeedSamples`.
   - In `OfflineTelemetryReplayHarnessTest.kt`:
     - `replay_indoorArrivalUntrustedGnssWalkAndArchivedPixel10Walk_zeroBikePocketFlips_tstFil053_3`: synthetic indoor-arrival walk + conditional Pixel 10 `2026-11-25_223826.phone_raw.csv.gz` (probing both Dropbox `raw_sensor/` and `aTrainingTracker_raw_telemetry/`) asserting `0 s` `BIKE_FRONT_POCKET` and `0 s` `RUN_*` in `t = 1658–1669 s`, plus zero regressions on `2026-11-22_081402` / `2026-11-23_*` / `2026-11-26_162202`.

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: `PhoneCarriageClassifier.kt <= 1,500` LoC (`1,496/1,500`); `@JvmOverloads` ABI unchanged; `isAccuracyTrusted(null) == true`; `poorGnssAccuracy` stationary immunity (`TST-FIL-043.3`) intact; active wheel & `>= 1.15 Hz` step paths intact; `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, UI, DB, or strings.
- **Stage 4/5 Verification Commands** (via `--verify-warm`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-9750 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*PhoneCarriageClassifierTest*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*SpeedAndLocationDevice_ATTFusedTest*" --tests "*KinematicSportTypeDiscriminatorTest*" --tests "*MultisportTransitionDetectorTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*"`
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-9750 -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:replayRawTelemetry -PphoneRaw=/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-25_223826.phone_raw.csv.gz`
  - `python3 tools/auto_gate.py --ticket ATT-9750 --tier tier-a --write-bundle --advance-jira`
- **Rollback**: Single atomic `git revert` on `feature/ATT-9750`; zero persistence/schema risk.
