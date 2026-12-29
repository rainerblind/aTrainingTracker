# Stage 3 Implementation Plan: `ATT-9751`

**Ticket**: `ATT-9751` (`2 SP`, `tier-a`) | **Requirements**: `REQ-FIL-052` | **Tests**: `TST-FIL-052` | **Base**: `sprint/2026-11-26_02_Spät` (`92f6c69e`)

## 1. SWE.2 Architectural Decomposition & File Scope
- **Minimal blast radius**: Strictly `1` production file (`PhoneCarriageClassifier.kt`); `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `SmartphoneImuCadenceEstimator.kt`, `OfflineTelemetryReplayHarness.kt`, `PolarRawTelemetryRecorder.kt`, or any UI/DB/strings files (`0` `SWE.2`/`SWE.3`/`SYS.2`/`SYS.3` structural changes).
- **Exact modified files (3)**:
  1. `app/src/main/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifier.kt` (`1,476 -> ~1,486 / 1,500` LoC; `@JvmOverloads` constructor ABI unchanged).
  2. `app/src/test/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifierTest.kt`: add `TST-FIL-052.1` & `TST-FIL-052.2` unit tests (all existing tests untouched).
  3. `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarnessTest.kt`: add `TST-FIL-052.3` synthetic waist-belt tilt-drift + conditional archived Pixel 10 `2026-11-26_162202` replay test.

## 2. Atomic Implementation Steps
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**:
   - Execute `python3 tools/jira_util.py check-gate <GATE3_SUBTASK>` and confirm `exit 0` (`GATE_PASSED`) prior to touching any file under `app/src/`.
2. **Step 2 — Update Glance Constants & Parameterize `maxRecentRawGyroMag` in `PhoneCarriageClassifier.kt` (`REQ-FIL-052.1`)**:
   - Update companion constants (`lines 76-78`, `+4` net LoC):
     - `GLANCE_SHIFT_THRESHOLD_DEG = 24.0` *(was `15.0`; still `<= HANDLING_GRAVITY_SHIFT_DEG = 40.0`, so shared `computeGravityShiftWindow()` early-exit remains exact for `detectHandlingShift()`)*
     - `GLANCE_MAX_VIEWING_INCLINATION_DEG = 45.0` *(was `60.0`)*
     - `GLANCE_MIN_INCLINATION_DROP_DEG = 20.0` *(was `10.0`)*
     - `private const val GLANCE_GYRO_WINDOW_MS = 2_500L`
     - `private const val GLANCE_MIN_GYRO_PEAK_RAD_PER_SEC = 4.5`
     - `private const val GLANCE_SETTLED_VIEWING_INCLINATION_DEG = 36.0`
     - `private const val GLANCE_SETTLED_MAX_SD_DEG = 3.5`
   - Parameterize existing `maxRecentRawGyroMag` (`line 1396`, `+0` net LoC):
     - `private fun maxRecentRawGyroMag(nowMs: Long, windowMs: Long = HANDLING_BURST_WINDOW_MS): Double` scanning `ageMs in 0L..windowMs`. Existing `detectHandlingShift()` calls keep default `HANDLING_BURST_WINDOW_MS` (`4_000L`) unchanged.
3. **Step 3 — Harden `detectGlanceShift()` with Geometry, Dual-Path Corroboration & Monotonic Guards (`REQ-FIL-052.1`, `REQ-FIL-052.2`)**:
   - In `detectGlanceShift(nowMs: Long, shift: GravityShiftWindow)` (`lines 1382-1394`, `+6` net LoC):
     - Guard `if (nowMs < 0L || nowMs == Long.MIN_VALUE) return` and monotonic/debounce `if (lastGlanceEventMs > Long.MIN_VALUE && (nowMs < lastGlanceEventMs || (nowMs - lastGlanceEventMs) < GLANCE_DEBOUNCE_MS)) return`.
     - Reject unless `shift.deltaDeg >= GLANCE_SHIFT_THRESHOLD_DEG && shift.recInclinationDeg <= GLANCE_MAX_VIEWING_INCLINATION_DEG && (shift.prevInclinationDeg - shift.recInclinationDeg) >= GLANCE_MIN_INCLINATION_DROP_DEG && !shift.isCyclicOscillation`.
     - Require deliberate-viewing corroboration:
       ```kotlin
       val corroborated = (hasSeenGyro && maxRecentRawGyroMag(nowMs, GLANCE_GYRO_WINDOW_MS) >= GLANCE_MIN_GYRO_PEAK_RAD_PER_SEC) ||
           (shift.recInclinationDeg <= GLANCE_SETTLED_VIEWING_INCLINATION_DEG && shift.recSdDeg <= GLANCE_SETTLED_MAX_SD_DEG)
       if (!corroborated) return
       ```
     - Record `lastGlanceEventMs = nowMs` and `glanceTimestampsMs.addLast(nowMs)`.
   - Verify `wc -l PhoneCarriageClassifier.kt` stays `<= 1,500` (`~1,486 / 1,500`).
4. **Step 4 — Author `TST-FIL-052.1`–`.3` Unit & Replay Tests (`REQ-FIL-052.1`–`.3`)**:
   - In `PhoneCarriageClassifierTest.kt`: add `testWaistBeltTiltDriftRejectedAndMonotonicGlanceGuard_tstFil052_1` (belt drift `80°->55°`, `68°->48°`, `75°->42°` with `recSd ~5°` & `gyro = 3.2 rad/s`, `0` glances & steady `RUN_WAIST_HIP`, plus negative/backward timestamp guards) and `testGenuineWristGlances_gyroBurstAndSettledHoldPathsPreserved_tstFil052_2` (Path A `75°->40°` + `recSd ~7°` + `5.2 rad/s` gyro burst; Path B `70°->30°` settled hold with & without gyro).
   - In `OfflineTelemetryReplayHarnessTest.kt`: add `replay_waistBeltTiltDriftAndArchivedPixel10Run_eliminatesPhantomRunHandheldBursts_tstFil052_3` (synthetic waist-belt tilt-drift run + conditional Pixel 10 `2026-11-26_162202` asserting `RUN_HANDHELD < 3%`, `RUN_WAIST_HIP` dominant, and `WALKING_TRANSITION` detected in `1375–1623 s` & `2540–2586 s`).

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: `PhoneCarriageClassifier.kt <= 1,500` LoC; `@JvmOverloads` constructor ABI unchanged; `detectHandlingShift()` (`REQ-FIL-050.1`) invariant; all `7` legacy glance unit tests unchanged & passing; `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `PolarRawTelemetryRecorder.kt`, or `MorningHrvCheckScreen`; `0` DB/schema/string changes.
- **Stage 4/5 Verification Commands** (under `parallel_sprint_lock.py`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*PhoneCarriageClassifierTest*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*SpeedAndLocationDevice_ATTFusedTest*" --tests "*KinematicSportTypeDiscriminatorTest*" --tests "*MultisportTransitionDetectorTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*"`
  - Live replay check: `python3 tools/parallel_sprint_lock.py -- ./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:replayRawTelemetry -PphoneRaw=/home/rainer/Dropbox/apps/Workouts/raw_sensor/2026-11-26_162202.phone_raw.csv.gz`
  - Automated gate & bundle: `python3 tools/auto_gate.py --ticket ATT-9751 --tier tier-a --write-bundle --advance-jira`
- **Rollback**: Single atomic `git revert` on `feature/ATT-9751`; zero persistence/schema risk.
