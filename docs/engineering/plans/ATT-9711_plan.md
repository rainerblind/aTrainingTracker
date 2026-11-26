# Stage 3 Implementation Plan: `ATT-9711`

**Ticket**: `ATT-9711` (`2 SP`, `tier-a`) | **Requirements**: `REQ-EXP-052` | **Tests**: `TST-EXP-052` | **Base**: `sprint/2026-11-25_03_Nacht` (`af962a05`)

## 1. SWE.2 Architectural Decomposition & File Scope
- **Zero production APK impact**: `0` edits to `app/src/main/` (`AltitudeAndSlopeDevice_ATTFused.kt`, `BarometricBucketDispersion.kt`, `BarometricAltitudeFilter.kt`, `KinematicAltitudeSlopeEkf.kt`, `ExtendedRtsAltitudeSlopeSmoother.kt` are reused directly as read-only pure-Kotlin production engines).
- **Exact modified files (5)**:
  1. `app/build.gradle` (lines `432-454`): add `"bundleDebugClassesToRuntimeJar"` to `replayRawTelemetry` `dependsOn(...)`.
  2. `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineReplayModels.kt`: align `ReplayConfig.altitudeRBaro` / `altitudeRGps` defaults to `KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO` (`0.25`) / `DEFAULT_VAR_GPS` (`64.0`, `REQ-FIL-037.1` live parity).
  3. `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarness.kt` (`873 -> ~970` LoC, well under `1,500` LoC cap): add live-parity 1-Hz barometric bucketing, slew limiting, adaptive carriage `rBaroM2`, standstill pinning (`advanceAltitudePredict` & `updateBarometer`), `acc <= 20 m` GNSS altitude gating (for both `lastGnssAlt` and `updateReferenceAltitude`), `2.0 m` anchor hysteresis, re-anchor reset, startup reference grace, and 1-Hz filtered ERTS baro input.
  4. `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarnessTest.kt`: add `TST-EXP-052.2` & `TST-EXP-052.3` pure-JVM synthetic + conditional archived Pixel 10 verification tests.
  5. `app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineReplayCliTest.kt`: add `TST-EXP-052.1` contract check verifying `replayRawTelemetry` `dependsOn` includes `bundleDebugClassesToRuntimeJar` and never depends on `testDebugUnitTest`.

## 2. Atomic Implementation Steps
1. **Step 1 — Verify Gate 3 & Fix `:app:replayRawTelemetry` Runtime Jar Dependency (`REQ-EXP-052.1`)**:
   - Run `python3 tools/jira_util.py check-gate <GATE3_SUBTASK>` (`exit 0`).
   - Edit `app/build.gradle` inside `tasks.register("replayRawTelemetry", JavaExec)` `dependsOn(...)` to add `"bundleDebugClassesToRuntimeJar"` immediately after `"compileDebugJavaWithJavac"`. Keep `doFirst` lazy classpath resolution untouched and never depend on `testDebugUnitTest`.
2. **Step 2 — Wire Pure-Kotlin Barometric Bucketing, Slew Filtering & Adaptive Variance (`REQ-EXP-052.2`)**:
   - In `OfflineTelemetryReplayHarness.kt`, add private pure-JVM constants mirroring `AltitudeAndSlopeDevice_ATTFused`: `BARO_AGGREGATION_WINDOW_MS = 950L`, `STARTUP_REFERENCE_GRACE_MS = 5_000L`, `ASCENT_DESCENT_HYSTERESIS_METERS = ExtendedRtsAltitudeSlopeSmoother.ASCENT_DESCENT_HYSTERESIS_METERS` (`2.0`).
   - Instantiate `val baroBucket = BarometricBucketDispersion()` and `val baroFilter = BarometricAltitudeFilter()` alongside state `firstBaroMs = -1L`, `lastBaroEmitMs = -1L`, `lastBaroBucketMs = -1L`, `effectiveRBaro = config.altitudeRBaro`, `lastFilteredBaroAltM = Double.NaN`, `ekfAscentDescentAnchorAlt = Double.NaN`, `val useAdaptiveCarriageRBaro = config.altitudeRBaro == KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO`.
   - Extract local helper `ingestFilteredBaro(repAltM, tMs, dispersionVarM2)`:
     - Update `effectiveRBaro` via `alpha = 0.35`, `if (abs(target - effectiveRBaro) < 0.01) target`, `max(0.1, effectiveRBaro)` when `useAdaptiveCarriageRBaro`, and call `baroFilter.setFilterParameters(profile.baroMaxSlewRateMps, profile.baroMedianWindowSize)`.
     - Compute `speed = odometryEkf.speedMps.coerceAtLeast(0.0)`, `slewSpeed = if (dispersionVarM2 > 0.0) 0.0 else speed`, `slewAlt = baroFilter.filterSlewOnly(repAltM, tMs, slewSpeed)`, `lastFilteredBaroAltM = slewAlt`.
     - Compute `isStandstill = currentMode.profile.forceStationaryPinning || speed < altitudeEkf.standstillSpeedThresholdMps`, `varBaro = effectiveRBaro + max(0.0, dispersionVarM2)`.
     - Call `advanceAltitudePredict(tMs)`, `altitudeEkf.updateBarometer(slewAlt, varBaro, isStandstill, speed)`, `recordEkfAltitude(tMs)`.
   - In `PhoneRawChannel.BARO`: record `firstBaroMs`, keep `classifier.ingestBarometerAltitude(altM, tMs)` at full raw rate, immediately init/flush on `lastBaroEmitMs < 0L || !altitudeEkf.isInitialized || tMs < lastBaroEmitMs`, reset bucket on gap `> BarometricBucketDispersion.MULTI_SECOND_WINDOW_MS`, accumulate into `baroBucket`, and flush/ingest when `tMs - lastBaroEmitMs >= BARO_AGGREGATION_WINDOW_MS`.
   - In `emitUpToSecond(targetSec)`: mirror `calculateMetrics` tail flush when `!baroBucket.isBucketEmpty && lastBaroEmitMs >= 0L && secMs - lastBaroEmitMs >= BARO_AGGREGATION_WINDOW_MS` (resetting if `secMs - lastBaroBucketMs > MULTI_SECOND_WINDOW_MS`); feed `lastFilteredBaroAltM` (fallback `lastBaroAltM` / `lastGnssAlt`) and `isStandstill = currentMode.profile.forceStationaryPinning || speed < 0.3` into `rawAltitude1Hz` (and preserve `s.carriageMode.profile.forceStationaryPinning || sSpeed < 0.3` at line `692`).
3. **Step 3 — Enforce 2.0 m Anchor Hysteresis, Re-Anchor Reset, Startup Grace & GNSS Altitude Gate (`REQ-EXP-052.3`)**:
   - In `recordEkfAltitude(tMs)`: return early if `!altitudeEkf.isInitialized` or unanchored within startup grace (`altitudeEkf.is3StateMode && !altitudeEkf.hasReferenceAnchor && firstBaroMs >= 0L && (tMs - firstBaroMs) in 0L until STARTUP_REFERENCE_GRACE_MS`); otherwise apply `2.0 m` anchor deadband (`delta >= 2.0` / `delta <= -2.0`).
   - In `PhoneRawChannel.GNSS` / `GNSS_FUSED`: gate `updateReferenceAltitude` on `accValid && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS && alt.isFinite()`; if `updateReferenceAltitude(alt, config.altitudeRGps)` returns `true`, set `ekfAscentDescentAnchorAlt = Double.NaN` before `recordEkfAltitude(tMs)`.
4. **Step 4 — Author `TST-EXP-052.1`–`.3` Unit Tests & Verify Live `:app:replayRawTelemetry`**:
   - Add pure-JVM synthetic + conditional archived Pixel 10 tests in `OfflineTelemetryReplayHarnessTest.kt` and Gradle dependency check in `OfflineReplayCliTest.kt`.

## 3. Invariants, Verification Commands & Rollback
- **Invariants**: `0` `app/src/main/` edits; `0` Robolectric imports in `replay/`; bit-exact replay determinism; `0` regressions across existing `OfflineTelemetryReplayHarnessTest`, `OfflineReplayCliTest`, and `AltitudeAndSlopeDevice_ATTFusedTest`.
- **Stage 4/5 Commands** (always under `parallel_sprint_lock.py` with `-Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m`; NEVER `--rerun-tasks`):
  - `./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:testDebugUnitTest --rerun --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*OfflineReplayCliTest*" --tests "*AltitudeAndSlopeDevice_ATTFusedTest*" --tests "*BarometricBucketDispersionTest*" --tests "*KinematicAltitudeSlopeEkfTest*"`
  - Live CLI verification: `./gradlew -Pkotlin.daemon.jvmargs=-Xmx3072m -Dorg.gradle.jvmargs=-Xmx4096m :app:replayRawTelemetry -PphoneRaw=/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/<session>.phone_raw.csv.gz -Ptruth=/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/<session>.truth.json` for all 4 Pixel 10 sessions (verifying `:app:bundleDebugClassesToRuntimeJar` runs in task graph and exit `0`).
- **Rollback**: Single atomic `git revert` on `feature/ATT-9711`; zero schema/data migration risk.
