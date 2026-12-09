# Stage 3 Implementation Plan: ATT-10293 — Prevent ERTS Distance Freeze, ±35% Slope Spikes & Indoor-Stop Inflation

**Ticket**: [ATT-10293](https://atrainingtracker.atlassian.net/browse/ATT-10293) | **Parent Epic**: [ATT-166](https://atrainingtracker.atlassian.net/browse/ATT-166) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a`  
**Requirements**: `REQ-FIL-077` (`.1`–`.3`) | **Tests**: `TST-FIL-077` (`.1`–`.3`) | **Code Lock**: Active (`0` edits in `app/src/` until Gate 3 `PASS`)  
**Author**: AI Agent 1 (Lane 3 Author) | **Date**: 2026-12-09

---

## 1. SWE.2 / SWE.3 Architectural Decomposition & Exact File:Line Changes
* **1A. `ExtendedRtsOdometrySmoother.kt` (`REQ-FIL-077.1`)**:
  * **Constants (`:90-111`)**: Add `private const val MAX_DOPPLER_GNSS_ACCURACY_METERS = 50.0` (matching live `ReplayConfig.gnssMaxAccuracyM`).
  * **Accuracy-Gated Stationary Pinning & Dismount Override (`:139-147`, `:575-580`)**:
    * Add `private fun isGnssSpeedTrusted(s: RawOdometrySample): Boolean = validAccuracy(s).let { it == null || it <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS }`.
    * In `isStationarySample(sample)` (`:143-146`), gate speed overrides on `gnssTrusted`: `wheelStop = sample.wheelStoppedConfirmed && (!gnssTrusted || speed == null || speed <= WHEEL_STOPPED_MAX_GNSS_SPEED_MPS)` and `carriageStop = sample.carriageMode == STATIONARY && (!gnssTrusted || speed == null || speed <= 0.25)`.
    * In `dismountOverride` (`:575-579`), require `isGnssSpeedTrusted(effSample)` so indoor multipath (`acc > 20 m`) never discards `wheel = 0.0` while preserving outdoor `TST-FIL-070.3` dismount walking (`acc <= 20 m`).
  * **Shared Doppler Accuracy Gate (`:139-147`, `:513-517`, `:543-547`, `:587`, `:685-688`, `:704-713`)**:
    * Add `private fun isDopplerSpeedTrusted(s: RawOdometrySample): Boolean`: using `val acc = validAccuracy(s) ?: return true` (`it.isFinite() && it > 0.0`), return `acc <= MAX_GNSS_ACCURACY_METERS || (acc <= MAX_DOPPLER_GNSS_ACCURACY_METERS && (s.carriageMode.isRunningMode() || s.carriageMode.isCyclingMode()))`. At `:587`, replace raw `takeIf { it.isFinite() }` with `val acc = validAccuracy(sample) ?: 10.0` (rejecting `acc <= 0.0`).
    * Apply `isDopplerSpeedTrusted(effSample)` consistently to ALL 4 sites: (1) `trustedDopplerSpeed = validSpeed?.takeIf { isDopplerSpeedTrusted(effSample) }` in `ekf.updateSpeed` (`:685-688`), (2) `hasDirectSpeed` (`:513-517`), (3) `initialGatedSpeed` (`:543-547`, gated on `isDopplerSpeedTrusted(effectiveSamples[0])`, else fresh `wheelSpeedMps`, else `0.0`), and (4) `updateDopplerHeading` / `updateOfflineHeading` (`:704-713`, using `trustedDopplerSpeed`). Prevents velocity freeze on coarse-GPS non-wheel segments, tick-0 multipath `initialSpeed` seeding (`acc = 80–120 m`), and untrusted `bearingDeg` leaks.
  * **Direct-Speed Block-Diagonal `[E, N, ψ, b_ωz] ⊕ [v]` Decoupling (`:153-167`, `:201-232`, `:295-300`, `:513-517`, `:693-700`, `:741-747`)**:
    * In `copyAndDecoupleVelocityPosition(src, dst, symmetric)` (`:153-167`), when `symmetric == true`, zero ALL velocity cross-covariances `dst[i][2] = 0.0; dst[2][i] = 0.0` for `i != 2` (`0, 1, 3, 4` — SPD-preserving block diagonal, preventing `150°` heading snaps from leaking via `P[2][3..4]` into `x[2]`); when `symmetric == false` (`fNext`), zero `dst[0][2] = 0.0; dst[1][2] = 0.0`.
    * Compute `val hasDirectSpeed = effectiveSamples.indices.any { i -> !stationaryMask[i] && (effectiveSamples[i].wheelSpeedMps?.isFinite() == true || (gatedSpeeds[i].isFinite() && isDopplerSpeedTrusted(effectiveSamples[i]))) }`.
    * Pass `decoupleVelocity = isDiscontinuity || wheelActive || hasDirectSpeed` to forward `ekf.updateGnssPosition(...)` (`:699`).
    * Extend `@JvmOverloads fun smoothSnapshots(..., velocityDecoupled: Boolean = false)` (appended defaulted param preserves all JVM overloads) and `RtsBackwardMasks`; in `isBoundaryDecoupled()` (`:295-300`), return `masks.velocityDecoupled || stat || disc || wheel`. No-speed (lat/lon-only) & coarse-untrusted-GPS non-wheel segments keep `hasDirectSpeed == false` and retain coupled `[E, N] <-> v` estimation.
* **1B. `ExtendedRtsAltitudeSlopeSmoother.kt` (`REQ-FIL-077.2`)**:
  * **Constants (`:74-129`)**: Add `STANDSTILL_TRANSITION_GUARD_MS = 5_000L`, `STANDSTILL_TRANSITION_BARO_VAR_MULTIPLIER = 6.0`, `MAX_ADAPTIVE_VAR_BARO = 25.0`, `JITTER_D2_THRESHOLD_M = 0.20`, `JITTER_RESIDUAL_NOISE_FLOOR_M = 0.15`, `JITTER_ATTACK_ALPHA = 0.35`, `JITTER_DECAY_ALPHA = 0.10`.
  * **Baro-Before-Ref Initial QNH Seeding (`:387-399`)**: Resolve `initialAlt` from `samples.firstNotNullOfOrNull { it.referenceAltitudeM?.takeIf(Double::isFinite) } ?: samples.firstNotNullOfOrNull { it.rawAltitudeM.takeIf(Double::isFinite) } ?: fallbackInitialAlt`; seed `x[2] = if (hasReference && firstSample.rawAltitudeM.isFinite()) firstSample.rawAltitudeM - initialAlt else 0.0` (keeps `p[0][0] = 400.0`, `p[2][2] = 400.0`, and `isInitialBaroLock` when tick-0 baro is `NaN`).
  * **Unanchored Standstill `p[2][2]` & `isInitialBaroLock` Protection (`:539-584`)**: Execute standstill `hVec = [0, 0, 1]` bias update strictly when `hasSeenReference`; set `hasSeenBarometer = true` ONLY when a barometer update is actually applied (anchored standstill or moving — NEVER on a skipped unanchored standstill tick, preserving `isInitialBaroLock` when tick 0 is `NaN`); after anchored standstill `josephCovarianceUpdate3x3`, floor `p[2][2] = max(p[2][2], p[0][0])` (parity with `KinematicAltitudeSlopeEkf.kt:436-443`).
  * **`O(N)` Overflow-Safe `±5 s` Standstill-Boundary Pocket Guard & Cyclic Baro Jitter Variance (`:412-436`, `:559-584`)**: Precompute `isStandstillMask = BooleanArray(samples.size)` once (reused in forward loop) and compute `nearStandstillTransition: BooleanArray` via a 2-pass `O(N)` forward/backward timestamp sweep using overflow-safe `!exceedsWindowMs(...)` (`:1060`, preserving `< 100 ms` 14,400-sample budget & `TST-FIL-045.3` `Long` overflow safety). Track cyclic sign-reversing baro jitter via `updateAdaptiveJitterVariance()` with explicit tracker reset on `isStandstill`, `isBaroResetStep`, `isInitialBaroLock`, and `!sample.rawAltitudeM.isFinite()` (`0.0` on monotonic climbs). Compute `effectiveVarBaro = varBaro * brakingVarScale * (if (nearStandstillTransition[k]) 6.0 else 1.0) + jitterVar` (bypassed on `isInitialBaroLock`).
* **1C. `OfflineTelemetryReplayHarness.kt` (`REQ-FIL-077.3`, test-only)**:
  * Track `lastGnssMs`, `lastGnssAltMs`, `lastGnssAltAcc` on GNSS ingestion (`:750-771`).
  * In `emitUpToSecond()` (`:481-514`): emit `null` GNSS fields when `lastGnssMs == Long.MIN_VALUE || (secMs - lastGnssMs) > MAX_ACTIVE_SAMPLE_GAP_MS`; emit `wheelSpeedMps = when { wheelEvalEmit.isAnyWheelFreshlyMoving -> lastWheelSpeed; wheelEvalEmit.isWheelConfirmedStationary -> 0.0; else -> null }` and `wheelStoppedConfirmed = wheelEvalEmit.isWheelConfirmedStationary`; use `freshRef` (not stale `lastGnssAlt`) for baro-free `altInput` fallback (`:495-500`) and emit `RawAltitudeSample` with `referenceAltitudeM = freshRef`, `referenceIsGps = freshRef != null`, and `referenceAccuracyMeters = if (freshRef != null) lastGnssAltAcc else null`.
* **Living SWE.3 Sync (`REQ-PRO-114`)**: Update `docs/architecture/detailed_design/fusion_ekf.md` in Stage 4/5. **UI Consistency**: `N/A` (`0` UI/string edits).

## 2. Target LoC Budgets & File Plan (`REQ-PRO-129.2`)
| File (`app/src/...`) | Current LoC | Target LoC Ceiling | Planned Responsibility |
| :--- | ---: | :--- | :--- |
| `main/.../odometry/ExtendedRtsOdometrySmoother.kt` | `1,139` | `<= 1,195` (cap `1,500`) | Accuracy-gated `isStationarySample`/`dismountOverride`, Doppler multipath gate, block-diagonal `[E, N, ψ, b_ωz] ⊕ [v]` decoupling |
| `main/.../odometry/ExtendedRtsAltitudeSlopeSmoother.kt` | `1,096` | `<= 1,175` (cap `1,500`) | Baro-before-Ref QNH seeding, unanchored standstill `p[2][2]` guard, `±5 s` pocket-extraction & cyclic jitter variance |
| `test/.../replay/OfflineTelemetryReplayHarness.kt` | `1,242` | `<= 1,275` (test-only) | Stale `> 5 s` GNSS/wheel suppression, `wheelStoppedConfirmed` & fresh `referenceIsGps`/`referenceAccuracyMeters` wiring |
| `main/.../database/ErtsPostWorkoutRecomputer.kt` | `1,479` | `1,479` (`0` edits) | Already populates `accuracyM`, `carriageMode`, `wheelStoppedConfirmed`, `referenceIsGps`, `referenceAccuracyMeters` |

## 3. Atomic Implementation Sequence (Stage 4 — Strictly Post-Gate-3 `PASS`)
1. **Step 0 (Gate 3 Lock Check)**: Run `python3 tools/jira_util.py check-gate <IMPL_PLAN_SUBTASK_KEY>` and confirm `GATE_PASSED`.
2. **Step 1 (Odometry ERTS — `REQ-FIL-077.1`)**: Implement accuracy-gated `isStationarySample`/`dismountOverride`, shared `isDopplerSpeedTrusted` across all 4 sites (`:513-517`, `:543-547`, `:685-688`, `:704-713`) + `validAccuracy` at `:587`, and block-diagonal direct-speed decoupling in `ExtendedRtsOdometrySmoother.kt`. Add `4` `@Tst("TST-FIL-077.1")` tests in `ExtendedRtsOdometrySmootherTest.kt` (incl. coarse-GPS non-wheel velocity-freeze / tick-0 multipath-seed / bearing-leak immunity).
3. **Step 2 (Altitude/Slope ERTS — `REQ-FIL-077.2`)**: Implement delayed-ref QNH seeding, unanchored standstill `p[2][2]` & deferred `hasSeenBarometer` protection, `O(N)` overflow-safe `±5 s` standstill-boundary pocket guard, and cyclic baro jitter variance with 4-event reset in `ExtendedRtsAltitudeSlopeSmoother.kt`. Add `3` `@Tst("TST-FIL-077.2")` tests in `ExtendedRtsAltitudeSlopeSmootherTest.kt` (incl. tick-0-`NaN` unanchored-standstill `isInitialBaroLock` preservation).
4. **Step 3 (Replay Harness Parity — `REQ-FIL-077.3`)**: Update `OfflineTelemetryReplayHarness.kt` freshness & GPS-ref tagging. Add `2` `@Tst("TST-FIL-077.3")` tests in `OfflineTelemetryReplayHarnessTest.kt` and run `:app:replayRawTelemetry` on all 3 archived datasets (`GROUND TRUTH: PASS`).
5. **Step 4 (SWE.3 Sync & Tier-1 Verification)**: Update `docs/architecture/detailed_design/fusion_ekf.md`, run Tier-1 targeted tests (`--rerun`), `:app:detekt`, `:app:pmdMain`, `verify_requirement_governance.py`, and `tools/auto_gate.py --ticket ATT-10293 --tier tier-a --write-bundle`.

## 4. Invariants, Concurrency, Failure/Rollback & Test Contract (`ATT-10186`)
* **Concurrency & Dispatcher Ownership**: `ExtendedRtsOdometrySmoother` & `ExtendedRtsAltitudeSlopeSmoother` are stateless pure-Kotlin `object`s executing off-main-thread on `Dispatchers.IO` (`ErtsPostWorkoutRecomputer`) or plain JVM (`OfflineTelemetryReplayHarness`); all buffers/arrays are call-local (zero shared mutable state, zero locks).
* **Failure & Rollback**: Non-finite/null inputs sanitized safely; `ErtsPostWorkoutRecomputer.isSmoothedOutputSane()` guards SQLite commits; isolated on `feature/ATT-10293` until Stage 6 `PASS`.
* **Non-Negotiable Invariants**: Zero regressions on `ExtendedRtsOdometrySmootherTest`, `ExtendedRtsAltitudeSlopeSmootherTest`, `ErtsPostWorkoutRecomputerTest`, `OfflineTelemetryReplayHarnessTest`; lat/lon-only segments preserve `[E, N] <-> v` coupling; monotonic climbs preserve `adaptiveBaroJitterVar == 0.0`; `REQ-FIL-017.3` device-column immutability; `< 100 ms` 14,400-sample benchmark; `Rule 81` live reachability (`ErtsPostWorkoutRecomputer` directly invokes both smoothers); `0` UI/string/DB/monolith edits.
* **Verification Commands (`9` `@Tst("TST-FIL-077.*")` methods + 3 field replays + contracts)**:
  ```bash
  ./gradlew :app:testDebugUnitTest --rerun \
    --tests "com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmootherTest" \
    --tests "com.atrainingtracker.banalservice.odometry.ExtendedRtsAltitudeSlopeSmootherTest" \
    --tests "com.atrainingtracker.trainingtracker.database.ErtsPostWorkoutRecomputerTest" \
    --tests "com.atrainingtracker.banalservice.replay.OfflineTelemetryReplayHarnessTest" \
    --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.DetailedDesignParityContractTest" \
    --tests "com.atrainingtracker.trainingtracker.build.InterfaceSignatureDriftContractTest"
  ```
  Plus `:app:replayRawTelemetry` with `.truth.json` on `2026-12-07_173436`, `2026-12-05_090645`, and `2026-12-06_094746` (`3/3 GROUND TRUTH: PASS`).
