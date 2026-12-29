# Stage 3 Implementation Plan — ATT-9712: Prevent `KinematicSportTypeDiscriminator` Stationary `UNKNOWN -> BIKE` Flip on Coarse Indoor GNSS Glitches

- **Ticket**: `ATT-9712` (`1 SP`, Bug, `tier-a`, `severity-minor`, Epic `ATT-166`) | **Target Release**: `V5.0.0` | **Risk Rating**: `HIGH`
- **Traceability**: `REQ-FIL-049` (`REQ-FIL-049.1`–`.3`, `SYSREQ-TRK-003`, `SYSREQ-TRK-006`, `SYSREQ-TRK-010`) <-> `TST-FIL-049` (`TST-FIL-049.1`–`.3`)
- **Database / Schema / UI / String Impact**: `0` SQLite schema migrations; `0` UI/resource edits (`Localization Parity: N/A - 0 string changes`); `0` `BANALService`/`TrackerService`/`MyBTLEDevice` state-machine edits (`docs/architecture.md` & `docs/architecture/detailed_design/*.md` unaffected).

## 1. SWE.2 Architectural Decomposition & Concurrency Model

- **Layer 1 — Pure-JVM `KinematicSportTypeDiscriminator.kt` (`app/src/main/java/com/atrainingtracker/banalservice/odometry/KinematicSportTypeDiscriminator.kt`, `555 -> ~590 / 1,500` LoC, all mutations `@Synchronized`)**:
  - Add fields `lastExternalBikeSpeedTimestampMs: Long = Long.MIN_VALUE` and `lastExternalBikeSpeedMps: Double = 0.0` (both reset in `reset()`), plus helper `hasActiveExternalBikeHardware(nowMs: Long): Boolean` checking `nowMs >= 0L && lastExternalBikeSpeedTimestampMs != Long.MIN_VALUE && abs(nowMs - lastExternalBikeSpeedTimestampMs) <= SPEED_STALE_MS && lastExternalBikeSpeedMps > MovingSpeedHistogram.MIN_MOVING_SPEED_MPS` (tolerating `10–500 ms` cross-sensor IMU/GNSS lag vs. wheel `elapsedRealtime`).
  - Extend `onSpeedSample` with `@JvmOverloads @Synchronized fun onSpeedSample(speedMps: Double, timestampMs: Long, accuracyMeters: Double? = null, isExternalBikeHardware: Boolean = false): BSportType`:
    1. Reject non-finite / negative `speedMps` or `timestampMs < 0L`.
    2. If `!isExternalBikeHardware && accuracyMeters != null && (!accuracyMeters.isFinite() || accuracyMeters <= 0.0 || accuracyMeters > UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS)` -> return `committedSportType` immediately (zero state mutation).
    3. If `isExternalBikeHardware && (lastExternalBikeSpeedTimestampMs == Long.MIN_VALUE || timestampMs >= lastExternalBikeSpeedTimestampMs)` -> record `lastExternalBikeSpeedMps = speedMps` and `lastExternalBikeSpeedTimestampMs = timestampMs`.
    4. Compute `activeBikeHw = hasActiveExternalBikeHardware(timestampMs)`; if `!isExternalBikeHardware && activeBikeHw` -> return `committedSportType` immediately so valid `0.0 m/s` indoor GNSS fixes cannot overwrite active moving wheel speed or clear `coastingStreakStartMs`.
    5. If `lastCarriageMode == PhoneCarriageMode.STATIONARY && !activeBikeHw` -> clear `coastingStreakStartMs = Long.MIN_VALUE; coastingCreditedInStreak = false`; if `speedMps <= MovingSpeedHistogram.MIN_MOVING_SPEED_MPS` and timestamp is monotonic, update `lastSpeedMps`/`lastSpeedTimestampMs`; never record into `movingHistogram` and never overwrite `lastSpeedMps` with a moving multipath spike; return `committedSportType`.
    6. Otherwise (moving/non-`STATIONARY` or active external bike hardware): update `lastSpeedMps`/`lastSpeedTimestampMs` monotonically; inside the monotonic guard, if `speedMps <= COASTING_MIN_SPEED_MPS`, clear `coastingStreakStartMs = Long.MIN_VALUE; coastingCreditedInStreak = false` immediately (breaking interleaved `0.0 m/s` coasting bridges while ignoring delayed older packets); call `movingHistogram.recordThrottled(speedMps, timestampMs)` and `evaluateIfDue(timestampMs)`.
  - In `onCarriageMode(mode, timestampMs)`: guard `if (timestampMs < 0L) return committedSportType`; set `lastCarriageMode = mode`; if `mode == PhoneCarriageMode.STATIONARY && !hasActiveExternalBikeHardware(timestampMs)`, clear `coastingStreakStartMs`/`coastingCreditedInStreak` immediately before calling `evaluateIfDue(timestampMs)`.
  - In `evaluateIfDue(timestampMs, force)`: expand line `:376` stationary early-return to `if ((lastCarriageMode == PhoneCarriageMode.STATIONARY && !hasActiveExternalBikeHardware(timestampMs)) || speedMps == null || speedMps <= MovingSpeedHistogram.MIN_MOVING_SPEED_MPS)` returning `committedSportType` with zero drift before coasting/step/high-speed/commit logic.
- **Layer 2 — `SpeedAndLocationDevice_ATTFused.kt` (`app/src/main/java/com/atrainingtracker/banalservice/devices/SpeedAndLocationDevice_ATTFused.kt`, `1,495 -> 1,495 / 1,500` LoC, `+0` net LoC, zero nested locks)**:
  - In `onLocationChanged()` (lines `:510-511`): reorder `val activeCarriageMode = updateCarriageClassification(timestampMs, forceClassify = true)` BEFORE speed ingestion, and gate GNSS speed forwarding on `accValid`:
    `if (accValid) publishInferredSportTelemetry(sportDiscriminator.onSpeedSample(speedForClassifier, timestampMs, acc), timestampMs)`.
  - In `onWheelMeasurement()` (line `:736`): tag external bike hardware speed via `sportDiscriminator.onSpeedSample(speedMps, monoMs, isExternalBikeHardware = true)` (`+0` LoC).
- **Layer 3 — Offline Replay Parity (`app/src/test/java/com/atrainingtracker/banalservice/replay/OfflineTelemetryReplayHarness.kt`)**:
  - In `PhoneRawChannel.GNSS` / `GNSS_FUSED` (lines `:553-555`): run `updateCarriageIfDue(tMs, force = true)` BEFORE `sportDiscriminator.onSpeedSample`, and gate ingestion on `if (accValid)` passing `accuracyMeters = acc`.
  - In `PhoneRawChannel.WHEEL` (line `:604`): pass `isExternalBikeHardware = true`.

## 2. Atomic Implementation Steps

| Step | Target File(s) | Atomic Change | Req / Test |
|---|---|---|---|
| **1** | `KinematicSportTypeDiscriminator.kt` | Add `@JvmOverloads` `accuracyMeters`/`isExternalBikeHardware` parameters, `hasActiveExternalBikeHardware(nowMs)` + `reset()` cleanup, coarse-accuracy rejection, `STATIONARY` zero-drift/no-histogram/no-leak guards in `onCarriageMode`/`onSpeedSample`/`evaluateIfDue`, and immediate `<= COASTING_MIN_SPEED_MPS` streak reset. | `REQ-FIL-049.1` / `TST-FIL-049.1` |
| **2** | `SpeedAndLocationDevice_ATTFused.kt`, `OfflineTelemetryReplayHarness.kt` | Classify carriage mode before feeding `sportDiscriminator`, gate GNSS `onSpeedSample(..., acc)` on `accValid`, and pass `isExternalBikeHardware = true` from `onWheelMeasurement` / `PhoneRawChannel.WHEEL` keeping `SpeedAndLocationDevice_ATTFused.kt <= 1,500` LoC (`+0` net LoC). | `REQ-FIL-049.2` / `TST-FIL-049.2` |
| **3** | `KinematicSportTypeDiscriminatorTest.kt`, `SpeedAndLocationDevice_ATTFusedTest.kt`, `OfflineTelemetryReplayHarnessTest.kt` | Author `TST-FIL-049.1`–`.3` pure-JVM unit, device, and replay tests (including `>= 2 h` coarse/stationary spike immunity, interleaved `0.0 m/s` streak break, external wheel bypass vs `0.0 m/s`/stale, and archived Pixel 10 `2026-11-23_182416` / `093732` / `171814` / `2026-11-22_081402` replay assertions). | `REQ-FIL-049.1`–`.3` / `TST-FIL-049.1`–`.3` |

## 3. Invariants, Rollback & Stage 4 Verification Commands

- **Existing Users & Invariants**: Stationary/walking sessions with indoor stops never flip `UNKNOWN -> BIKE` or pollute `MovingSpeedSummary` on indoor GNSS glitches. Real cycling (`2026-11-22_081402`, coasting, handlebar, `2.0 m/s` uphill MTB, `RUN -> BIKE`, errand stops preserving already-committed `BIKE`), active wheel-sensor bike detection, `5.6 m/s` budget-phone runner, 2-arg `onSpeedSample` ABI compatibility, `BANALService.getAuthoritativeBSportType()` anti-circularity, and `SpeedAndLocationDevice_ATTFused.kt <= 1,500` LoC remain strictly preserved. Clean git revert restores baseline.
- **Stage 4 Targeted Unit & Contract Command**:
  `./gradlew :app:testDebugUnitTest --rerun --tests "*KinematicSportTypeDiscriminatorTest*" --tests "*SpeedAndLocationDevice_ATTFusedTest*" --tests "*SpeedAndLocationDevice_ATTFusedBANALServiceIntegrationTest*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*OfflineReplayCliTest*" --tests "*PhoneCarriageClassifierTest*" --tests "*MultisportTransitionDetectorTest*" --tests "*BANALServiceSportInferenceTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*"`
- **Stage 4 Offline Replay Command** (repeated for `2026-11-23_182416`, `2026-11-23_093732`, `2026-11-23_171814`, `2026-11-22_081402`):
  `./gradlew :app:replayRawTelemetry -PphoneRaw=/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/<SESSION>.phone_raw.csv.gz -Ptruth=/home/rainer/AndroidStudioProjects/aTrainingTracker_raw_telemetry/<SESSION>.truth.json`
