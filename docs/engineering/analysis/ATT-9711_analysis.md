# Stage 1 Analysis: `ATT-9711` — Replay Task Runtime Jar Dependency & Live-EKF Barometer/Ascent Parity

**Ticket**: `ATT-9711` (`2 SP`, `tier-a`, `severity-major`, Bug) | **Target Release**: `V5.0.0` | **Epic**: `ATT-166`

## 1. Root Cause & Forensic Evidence
1. **Stale Runtime Classes in `:app:replayRawTelemetry` (`app/build.gradle:432-454`)**:
   - `tasks.register("replayRawTelemetry", JavaExec)` declares `dependsOn("compileDebugKotlin", "compileDebugJavaWithJavac", "compileDebugUnitTestKotlin", "compileDebugUnitTestJavaWithJavac", "processDebugJavaRes", "processDebugUnitTestJavaRes")` and resolves `classpath = files(tasks.named("testDebugUnitTest", Test).get().classpath.files)` in `doFirst`.
   - Under AGP 9.0, `testDebugUnitTest.classpath` reads `app/build/intermediates/runtime_app_classes_jar/debug/bundleDebugClassesToRuntimeJar/classes.jar`, NOT raw `compileDebugKotlin` class directories. Wrapping `.files` strips implicit task-producer dependencies and omits `bundleDebugClassesToRuntimeJar`, causing `:app:replayRawTelemetry` to execute stale production bytecode or throw `NoSuchMethodError` after `app/src/main/` edits until `testDebugUnitTest` happens to run.
2. **Un-Bucketed ~13-Hz Barometer Ingestion (`OfflineTelemetryReplayHarness.kt:484-499`)**:
   - Replay feeds every raw `PhoneRawChannel.BARO` row (~13 Hz on Pixel 10) directly into `altitudeEkf.updateBarometer(altM, varBaro = config.altitudeRBaro, isStandstill = speed < 0.3 && hasPrevEkfPos, speedMps = speed)`.
   - Live `AltitudeAndSlopeDevice_ATTFused.kt:286-373` (`REQ-FIL-026.1`, `REQ-FIL-040.1`) instead aggregates sub-second barometer events over `BARO_AGGREGATION_WINDOW_MS = 950L` via pure-Kotlin `BarometricBucketDispersion`, resets on `> 3_000L` ms gaps, adapts `effectiveRBaro` (`alpha = 0.35`, floor `0.1`) + `BarometricAltitudeFilter.setFilterParameters(...)` per `PhoneCarriageMode.profile`, runs `baroFilter.filterSlewOnly(representativeAlt, tMs, if (dispersionVarM2 > 0.0) 0.0 else speed)`, adds `dispersionVarM2` to `varBaro`, and pins standstill via `currentMode.profile.forceStationaryPinning || speed < altitudeEkf.standstillSpeedThresholdMps`.
   - Bypassing this pipeline feeds ~13× raw pocket-compression and sensor noise directly into EKF and ERTS (`rawAltitude1Hz` at lines `317-333`, `689-694`).
3. **Zero-Hysteresis Micro-Delta Ascent Accumulation (`OfflineTelemetryReplayHarness.kt:416-425,593-597`)**:
   - `recordEkfAltitude()` sums every `curAlt - prevEkfAlt` micro-delta directly into `ekfAscentM` / `ekfDescentM`, inflating flat/pocket walks by 5–15× (`60–110+ m` vs. live `3–6 m` and `.truth.json` bounds `3–18 m`).
   - Live `AltitudeAndSlopeDevice_ATTFused.kt:506-542` (`REQ-FIL-020.2`, `REQ-FIL-040.3`) enforces `ASCENT_DESCENT_HYSTERESIS_METERS = 2.0` anchor deadband, resets the anchor on `updateReferenceAltitude(...) == true` (`reanchored`), and defers unanchored 3-state publication for `STARTUP_REFERENCE_GRACE_MS = 5_000L`.

## 2. Independent Peer Review (4-Augen-Prinzip) Blind Spots
- **Pure-JVM Purity**: `OfflineTelemetryReplayHarness.kt` runs without Robolectric. Reuse pure-Kotlin `BarometricBucketDispersion` and `BarometricAltitudeFilter` directly (`0` Android imports), keeping `950L`, `5_000L`, and `ExtendedRtsAltitudeSlopeSmoother.ASCENT_DESCENT_HYSTERESIS_METERS` (`2.0`) pure-JVM without referencing Android-bound `AltitudeAndSlopeDevice_ATTFused`.
- **Tail-Bucket Flush on 1-Hz Tick**: Mirror `AltitudeAndSlopeDevice_ATTFused.calculateMetrics:410-425` inside `emitUpToSecond()` so sparse/end-of-stream barometer buckets flush cleanly and gaps `> 3_000L` ms reset stale dispersion state.
- **`ReplayConfig.altitudeRBaro` Sweep Compatibility**: Use adaptive carriage `effectiveRBaro + max(0.0, dispersionVarM2)` at default `config.altitudeRBaro == KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO` (`0.25`), while honoring explicit custom `config.altitudeRBaro + max(0.0, dispersionVarM2)` for parameter sweeps.
- **ERTS & Coarse GNSS Altitude Parity**: Feed slew-filtered 1-Hz `lastFilteredBaroAltM` and `carriageMode.profile.forceStationaryPinning || sSpeed < 0.3` into `rawAltitude1Hz`, and gate `altitudeEkf.updateReferenceAltitude` on `accValid && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS && alt.isFinite()` so `> 20 m` indoor GNSS glitches cannot corrupt altitude or trigger false re-anchors.

## 3. Requirement Archaeology & Chesterton's Fence Audit
1. **Original Requirement ID & Target**: Refines `REQ-EXP-046` (`ATT-9349`) across `app/build.gradle` (`replayRawTelemetry`) and `OfflineTelemetryReplayHarness.kt`, aligning with live `REQ-FIL-020.2`, `REQ-FIL-026.1`, `REQ-FIL-040.1`, and `REQ-FIL-040.3`.
2. **Historical Origin & Commit Trace**: `0db0b557` (`ATT-9349` replay harness + `:app:replayRawTelemetry`), `c812c7fa` (`ATT-9604` GNSS provider dedup), `ad12299e` (`ATT-9602` `BarometricBucketDispersion` + `STARTUP_REFERENCE_GRACE_MS`), `af962a05` (`ATT-9712`).
3. **Root Reason for Existing Formulation**: `ATT-9349` shipped a minimal first-pass barometer loop before `ATT-9602` introduced `BarometricBucketDispersion` and omitted `bundleDebugClassesToRuntimeJar` assuming `compileDebugKotlin` populated `testDebugUnitTest.classpath`.
4. **Preservation of Core Invariants**: `:app:replayRawTelemetry` stays lazy and never executes `testDebugUnitTest`; replay stays 100% pure-JVM, deterministic, and bit-exact; `0` production APK bytes (`app/src/main/` untouched); `OfflineReplayScorecard` JSON/CSV schemas, `ReplayConfig` sweepability, and existing tests remain intact.

## 4. Change Impact Analysis
- **Functional & Behavioral**: `:app:replayRawTelemetry` always runs fresh production bytecode; replay `ekfAscentM`/`ekfDescentM` and ERTS altitude match live `AltitudeAndSlopeDevice_ATTFused` within `.truth.json` bounds across flat walks, stationary indoor stops, and hilly rides.
- **Architectural & Coupling**: `app/build.gradle` + test-only `OfflineTelemetryReplayHarness.kt`; `0` changes to `app/src/main/`, `SYS.2`, or `SYS.3` (refines existing `REQ-EXP-046` under `SYSREQ-TRK-010` / `SYSREQ-DEX-001`).
- **Persistence / Migration / Serialization**: `0` SQLite/FIT/CSV/JSON schema changes; `0` `strings*.xml` edits.
- **Testing / Performance / UX / Security**: Negligible CPU overhead (1-Hz bucket reduces EKF updates ~13×); pure-JVM synthetic + archived Pixel 10 replay tests + live `:app:replayRawTelemetry` smoke verification; `0` UI/security surface changes.
