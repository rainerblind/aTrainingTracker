# Stage 3 Implementation Plan: `ATT-9710`

**Ticket**: `ATT-9710` (`2 SP`, `tier-a`) | **Requirements**: `REQ-FIL-050` | **Tests**: `TST-FIL-050` | **Base**: `sprint/2026-11-25_03_Nacht` (`8c72e53f`)

## 1. SWE.2 Architectural Decomposition & File Scope
- **Minimal blast radius**: Strictly `1` production file (`PhoneCarriageClassifier.kt`), `0` edits to `SpeedAndLocationDevice_ATTFused.kt` (`1,495/1,500`), `OfflineTelemetryReplayHarness.kt`, `MultisportTransitionDetector.kt`, or `SmartphoneImuCadenceEstimator.kt`.
- **Exact modified files (3)**:
  1. `app/src/main/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifier.kt` (`1,388 -> ~1,455 / 1,500` LoC; `@JvmOverloads` constructor ABI unchanged).
  2. `app/src/test/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifierTest.kt`: add `TST-FIL-050.1` & `TST-FIL-050.2` unit tests.
  3. `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarnessTest.kt`: add `TST-FIL-050.3` synthetic downhill-coasting + conditional archived Pixel 10 (`2026-11-22_081402`, `_093732`, `_171814`, `_182416`) verification test.

## 2. Atomic Implementation Steps
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**:
   - Execute `python3 tools/jira_util.py check-gate <GATE3_SUBTASK>` (`exit 0`).
2. **Step 2 — Add Constants, State & Shared `GravityShiftWindow` Helper in `PhoneCarriageClassifier.kt` (`REQ-FIL-050.1`)**:
   - Add companion constants:
     - `HANDLING_GYRO_PEAK_RAD_PER_SEC = 5.5`
     - `HANDLING_GRAVITY_SHIFT_DEG = 40.0`
     - `HANDLING_GRAVITY_ONLY_SHIFT_DEG = 45.0`
     - `HANDLING_RIGID_MOUNT_SHIFT_DEG = 52.0` / `HANDLING_RIGID_MOUNT_SD_DEG = 2.5` / `HANDLING_RIGID_MOUNT_MAX_INCLINATION_DEG = 15.0`
     - `HANDLING_SETTLED_SD_DEG = 8.0`
     - `HANDLING_BURST_WINDOW_MS = 4_000L`
     - `HANDLING_DEBOUNCE_MS = 700L`
     - `HANDLING_MEMORY_MS = 15_000L`
     - `STARTUP_REFINEMENT_WINDOW_MS = 10_000L`
     - `const val UNLIKELY_TRANSITION_FALLBACK_DWELL_MS = 60_000L`
   - Add private state fields `lastHandlingEventMs: Long = Long.MIN_VALUE`, `hasSeenGyro: Boolean = false`, `hasSeenRotVec: Boolean = false` (all reset in `reset()`), plus `@VisibleForTesting @Synchronized internal fun lastHandlingEventMsForTest(): Long = lastHandlingEventMs`.
   - Set `hasSeenRotVec = true` in `ingestRotationVector` and `hasSeenGyro = true` in `ingestGyro`.
   - Extract `private data class GravityShiftWindow(val deltaDeg: Double, val recInclinationDeg: Double, val prevInclinationDeg: Double, val recSdDeg: Double, val isCyclicOscillation: Boolean)` and `private fun computeGravityShiftWindow(nowMs: Long): GravityShiftWindow?` encapsulating lines `1273-1348` verbatim (DRY reuse across both `detectGlanceShift` and `detectHandlingShift`, saving ~50 lines to protect the `1,500`-LoC ceiling).
   - Add `private fun maxRecentRawGyroMag(nowMs: Long): Double` scanning `gyroSamples` over `ageMs in 0L..HANDLING_BURST_WINDOW_MS`.
   - Implement `private fun detectHandlingShift(nowMs: Long, precomputedShift: GravityShiftWindow? = null)`:
     - Guard `if (nowMs < 0L || nowMs == Long.MIN_VALUE) return` and monotonic/debounce `if (lastHandlingEventMs > Long.MIN_VALUE && (nowMs < lastHandlingEventMs || (nowMs - lastHandlingEventMs) < HANDLING_DEBOUNCE_MS)) return`.
     - Fire (`lastHandlingEventMs = nowMs`) when:
       - `hasSeenGyro && hasSeenRotVec`: `maxRecentRawGyroMag(nowMs) >= HANDLING_GYRO_PEAK_RAD_PER_SEC && shift != null && !shift.isCyclicOscillation && shift.deltaDeg >= HANDLING_GRAVITY_SHIFT_DEG`
       - `!hasSeenGyro && hasSeenRotVec`: `shift != null && !shift.isCyclicOscillation && shift.deltaDeg >= HANDLING_GRAVITY_ONLY_SHIFT_DEG && shift.recSdDeg <= HANDLING_SETTLED_SD_DEG`
       - `hasSeenGyro && !hasSeenRotVec`: `gyroSamples.size >= 6 && maxRecentRawGyroMag(nowMs) >= HANDLING_GYRO_PEAK_RAD_PER_SEC`
   - Invoke `val shift = computeGravityShiftWindow(timestampMs); detectGlanceShift(timestampMs, shift); detectHandlingShift(timestampMs, shift)` at the end of `ingestRotationVector`, and invoke `if (abs(rawGyroMagRadPerSec) >= HANDLING_GYRO_PEAK_RAD_PER_SEC) detectHandlingShift(timestampMs)` at the end of `ingestGyro`.
3. **Step 3 — Enforce Asymmetric Handling-Gated Transition Matrix in `classify()` (`REQ-FIL-050.2`, `REQ-FIL-050.3`)**:
   - Add `private fun isUnlikelyDirectSwap(from: PhoneCarriageMode, to: PhoneCarriageMode): Boolean` returning `true` strictly for `BIKE_FRONT_POCKET -> BIKE_JERSEY_BACK`, `BIKE_FRONT_POCKET <-> BIKE_HANDLEBAR`, `BIKE_JERSEY_BACK <-> BIKE_HANDLEBAR`, and `RUN_WAIST_HIP <-> RUN_BICEP_ARM` (leaving `BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET` `false`).
   - In `classify()` (`lines 511-516`):
     - Compute `baseDwellMs = requiredDwellMs(committedMode, rawCandidate)`.
     - If `isUnlikelyDirectSwap(committedMode, rawCandidate)`:
       - Allow normal `baseDwellMs` during initial cold-warmup refinement (`candidateSinceMs - firstSampleTimestampMs <= STARTUP_REFINEMENT_WINDOW_MS`).
       - Otherwise check `handlingRecent = lastHandlingEventMs > Long.MIN_VALUE && effectiveNowMs >= lastHandlingEventMs && (effectiveNowMs - lastHandlingEventMs) <= HANDLING_MEMORY_MS`: if `handlingRecent`, require `effectiveNowMs - maxOf(candidateSinceMs, lastHandlingEventMs) >= baseDwellMs`; else require `effectiveNowMs - candidateSinceMs >= maxOf(baseDwellMs, UNLIKELY_TRANSITION_FALLBACK_DWELL_MS)`.
     - Else: unchanged `effectiveNowMs - candidateSinceMs >= baseDwellMs`.
4. **Step 4 — Author `TST-FIL-050.1`–`.3` Tests & Verify Replay + Contracts**:
   - Add unit tests in `PhoneCarriageClassifierTest.kt` and replay test in `OfflineTelemetryReplayHarnessTest.kt`.

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: `PhoneCarriageClassifier.kt <= 1,500` LoC; `@JvmOverloads` constructor ABI unchanged; `detectGlanceShift()` invariant; `0` edits to `SpeedAndLocationDevice_ATTFused.kt`; `0` regressions on all 4 Pixel 10 sidecars (`2026-11-22_081402` `BIKE_JERSEY_BACK == 0.0%`).
- **Stage 4/5 Commands** (always `-Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m`, under `parallel_sprint_lock.py`, NEVER `--rerun-tasks`):
  - `./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*PhoneCarriageClassifierTest*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*SpeedAndLocationDevice_ATTFusedTest*" --tests "*MultisportTransitionDetectorTest*" --tests "*KinematicSportTypeDiscriminatorTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*"`
  - Live CLI check: `./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:replayRawTelemetry -PphoneRaw=/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/2026-11-22_081402.phone_raw.csv.gz`
- **Rollback**: Single atomic `git revert` on `feature/ATT-9710`; zero DB/schema risk.
