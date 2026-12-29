# Stage 5 Walkthrough: `ATT-9711` — Replay Task Runtime Jar Dependency & Live-EKF Barometer/Ascent Parity

**Ticket**: `ATT-9711` (`2 SP`, `tier-a`, Bug) | **Target Release**: `V5.0.0` | **Branch**: `feature/ATT-9711`
**Requirements**: `REQ-EXP-052` `[Verified]` | **Tests**: `TST-EXP-052` `[Verified]` | **Gate 3**: `ATT-9732` (`PASS`)
**Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9711/`](../test_evidence/tickets/ATT-9711/)

## 1. Summary of Implemented Changes
1. **AGP 9.0 Runtime Jar Dependency (`app/build.gradle`, `REQ-EXP-052.1`)**:
   - Added `"bundleDebugClassesToRuntimeJar"` to `tasks.register("replayRawTelemetry", JavaExec)` `dependsOn(...)` so edits in `app/src/main/` are always repackaged into `runtime_app_classes_jar/debug/bundleDebugClassesToRuntimeJar/classes.jar` before CLI replay runs, while staying lazy and never depending on `testDebugUnitTest`.
2. **Live-Parity Barometer Bucketing, Slew Clamping, Adaptive Variance & GNSS Gate (`OfflineTelemetryReplayHarness.kt`, `OfflineReplayModels.kt`, `REQ-EXP-052.2`)**:
   - Routed `PhoneRawChannel.BARO` through pure-Kotlin `BarometricBucketDispersion` (`950 ms` window, `> 3,000 ms` gap reset, immediate first-sample init, 1-Hz `emitUpToSecond` tail flush) and `BarometricAltitudeFilter.filterSlewOnly(...)` with adaptive carriage `rBaroM2` (`alpha = 0.35`, floor `0.1`, preserving custom `ReplayConfig.altitudeRBaro` overrides).
   - Aligned `ReplayConfig.altitudeRBaro` / `altitudeRGps` defaults to `KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO` (`0.25`) / `DEFAULT_VAR_GPS` (`64.0`, `REQ-FIL-037.1`).
   - Incorporated all 3 Gate 3 (`ATT-9732`) watchpoints: gated both `lastGnssAlt` and `updateReferenceAltitude` on `accValid && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS && alt.isFinite()`; pinned `advanceAltitudePredict` & ERTS speed to `0.0` when `forceStationaryPinning` is true; fed 1-Hz slew-filtered `lastFilteredBaroAltM` into ERTS `rawAltitude1Hz`.
   - Zero edits to `app/src/main/` (`0` production APK bytes); `OfflineTelemetryReplayHarness.kt` = `993/1,500` LoC (incl. Stage 6 Bounce 1/5 monotonic `lastAltStepMs` guard in `advanceAltitudePredict`).
3. **2.0 m Ascent/Descent Hysteresis, Re-Anchor Reset & Startup Grace (`OfflineTelemetryReplayHarness.kt`, `REQ-EXP-052.3`)**:
   - Replaced micro-delta accumulation with `2.0 m` anchor deadband (`ExtendedRtsAltitudeSlopeSmoother.ASCENT_DESCENT_HYSTERESIS_METERS`), `5,000 ms` unanchored 3-state startup grace, and `ekfAscentDescentAnchorAlt = Double.NaN` reset on `updateReferenceAltitude(...) == true`.

## 2. Verification Evidence (`92/92` Targeted PASS + Live `:app:replayRawTelemetry` PASS)
- **Targeted Pure-JVM & Robolectric Suites (`92/92` PASS, `0` fail, `0` err, `0` skip, `0` new compiler warnings)**:
  - `OfflineTelemetryReplayHarnessTest`: `17/17` PASS (incl. `TST-EXP-052.2` 13-Hz pocket jitter/stationary/coarse-GNSS + discriminative `altitudeRBaro` `0.05` vs `25.0` sweep + climb BARO-dropout monotonic `lastAltStepMs` regression + `TST-EXP-052.3` startup re-anchor/hysteresis + all 4 archived Pixel 10 sessions)
  - `OfflineReplayCliTest`: `5/5` PASS (incl. `TST-EXP-052.1` Gradle `bundleDebugClassesToRuntimeJar` contract)
  - `AltitudeAndSlopeDevice_ATTFusedTest`: `26/26` PASS | `KinematicAltitudeSlopeEkfTest`: `19/19` PASS | `ExtendedRtsAltitudeSlopeSmootherTest`: `14/14` PASS | `BarometricAltitudeFilterTest`: `7/7` PASS | `BarometricBucketDispersionTest`: `4/4` PASS
- **Live `:app:replayRawTelemetry` End-to-End Verification (`> Task :app:bundleDebugClassesToRuntimeJar` verified in task graph, exit `0`)**:

| Archived Pixel 10 Session | `.truth.json` Ascent | Live EKF Ascent (Slope) | ERTS Ascent | Result |
| :--- | :---: | :---: | :---: | :---: |
| `2026-11-22_081402` (Bike pocket) | `18.0 ± 10.0 m` | `31.0 m` (`[-5.3%, 7.5%]`) | `21.4 m` | PASS |
| `2026-11-23_093732` (Walk 1) | `4.0 ± 6.0 m` | `4.0 m` (`[-2.9%, 4.0%]`) | `2.0 m` | PASS |
| `2026-11-23_171814` (Walk 2) | `3.0 ± 6.0 m` | `12.0 m` (`[-11.1%, 4.5%]`) | `4.2 m` | PASS |
| `2026-11-23_182416` (2.7 h Essen gehen) | `6.0 ± 10.0 m` | `14.2 m` (`[-10.0%, 3.0%]`) | `4.3 m` | PASS |

- **Governance & Device Check**: `verify_requirement_governance.py --base sprint/2026-11-25_03_Nacht` PASS; `check-install-required` reports `INSTALL_REQUIRED=true` solely due to the 1-line `app/build.gradle` host-only `replayRawTelemetry` task edit (`0` `app/src/main/`, APK, UI, SQLite, or `strings*.xml` impact).
