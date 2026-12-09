# Stage 3 Implementation Plan: `ATT-10295` (Gate 3 Rev 1)

**Ticket**: `ATT-10295` (`2 SP`, `tier-a`, `severity-major`) | **Requirements**: `REQ-SET-145` | **Tests**: `TST-SET-146` | **Base**: `sprint/2026-12-09_01_Früh` (`e94355b7`) | **Target Release**: `V5.0.0`

## 1. SWE.2 Architectural Decomposition, Concurrency & LoC Budgets (`Rule 8.8`, `REQ-PRO-114`, `REQ-PRO-129.2`)
- **Pure-JVM Sensor-Local DSP (`PolarLiveRunningCadenceEstimator.kt`)**:
  - Keep the fix strictly inside `PolarLiveRunningCadenceEstimator.kt` (zero GPS/phone-carriage coupling -> preserves `REQ-SET-114` treadmill running with a stationary smartphone) and reuse existing `findFundamentalLagResult` in `ImuCadenceDsp.kt` (`0` edits to `ImuCadenceDsp.kt` or `PolarOnlineStreamingBridge.kt`).
  - **Exact State Fields Added** (private primitives, zero heap allocations, all reset in `reset()` and `triggerStandstillZero()`):
    - `private var consecutiveAcfMisses = 0`, `private var pendingVerityCadenceSpm: Double? = null`, `private var pendingVerityStrides = 0`
  - **Exact Companion Constants Added**:
    - `VERITY_MIN_SECOND_CYCLE_CORRELATION = 0.25`, `VERITY_MIN_SECOND_CYCLE_OVERLAP = 20`, `VERITY_SECOND_CYCLE_TOLERANCE_LAGS = 2`
    - `VERITY_CONFIRM_TOLERANCE_SPM = 8.0`, `MAX_ACF_HOLD_MISSES = 2`, `MAX_PENDING_VERITY_STRIDES = 6`
  - **Exact Algorithm Deltas**:
    1. **Stream-Fresh GYRO Helpers & `useAccSteps` Gate (`REQ-SET-145.1`)**:
       - `isGyroStreamPresent(evalTsMs: Long): Boolean = latestGyroGridMs > 0L && (evalTsMs - latestGyroGridMs) <= VERITY_STREAM_LEAD_GRACE_MS`
       - `isGyroAbsentForFallback(evalTsMs: Long): Boolean = if (latestGyroGridMs == 0L) firstSampleTsMs > 0L && (evalTsMs - firstSampleTsMs) >= VERITY_STREAM_LEAD_GRACE_MS else (evalTsMs - latestGyroGridMs) > VERITY_STREAM_LEAD_GRACE_MS`
       - `isGyroActive(evalTsMs: Long): Boolean = isGyroStreamPresent(evalTsMs) && gyroVecRing.size >= MOTION_RMS_WINDOW && gyroVecRing.recentRms(MOTION_RMS_WINDOW) >= VERITY_GYRO_RMS_DPS` (ignores frozen `gyroVecRing` on mid-run `GYRO` dropout `> 1.5 s` so live `ACC` drives cadence & standstill!).
       - In `processUniformAccTick()`: gate `val useAccSteps = mode == Mode.H10_CHEST || isGyroAbsentForFallback(tMs)` (replaces `!isGyroActive()`, eliminating stationary ACC tap stride leaks under active quiet GYRO).
       - In `computeCurrentCadenceStridesPerMin(evalTsMs)`: `Mode.VERITY_SENSE_ARM -> estimateVerityCadenceFromAcf(evalTsMs) ?: if (isGyroAbsentForFallback(evalTsMs)) estimateH10CadenceFromAcf() else null`.
    2. **H10 Energy Guard (`REQ-SET-145.1`)**: Guard `estimateH10CadenceFromAcf()` entry with `if (h10Ring.recentRms(MOTION_RMS_WINDOW) < H10_MOTION_RMS_MG) return null`.
    3. **Multi-Cycle `R(2T)` Periodicity Gate (`REQ-SET-145.2`)**: In `estimateVerityCadenceFromAcf(evalTsMs)`, use `isGyroActive(evalTsMs)`, extract `corrAt: (Int) -> Double`, call `findFundamentalLagResult(...)`, compute `lag2 = (lagSamples * 2.0).roundToInt()`, and require `lag2 + VERITY_MIN_SECOND_CYCLE_OVERLAP <= available` and `hasSecondCyclePeriodicity(lag2, available, corrAt)` (`max_{d in -2..2} corrAt(lag2 + d) >= 0.25`).
    4. **Bounded Hold, Cold-Start Confirmation & Standstill Reset (`REQ-SET-145.2`, `REQ-SET-145.3`)**:
       - In `evaluateEmissionAndStandstill(tMs)`: on non-null `estimated`, reset `consecutiveAcfMisses = 0`; when `mode == Mode.VERITY_SENSE_ARM && smoothedCadenceSpm <= 0.0`, confirm on 2nd consecutive 1-Hz tick within `<= VERITY_CONFIRM_TOLERANCE_SPM` (`8.0 spm`), flushing `pendingVerityStrides` sequentially `+1` per `onStride` callback; on `null`, clear `pendingVerityCadenceSpm`, increment `consecutiveAcfMisses`, bridge `<= MAX_ACF_HOLD_MISSES` (`2`), else zero `smoothedCadenceSpm = 0.0`, `currentAcfIntervalMs = null`, `pendingVerityStrides = 0`, and emit `0.0`.
       - In `triggerStandstillZero(tMs)`: additionally reset `h10StepCount = 0`, `h10LastPeakTsMs = 0L`, `armLastPeakTsMs = 0L`, `consecutiveAcfMisses = 0`, `pendingVerityCadenceSpm = null`, `pendingVerityStrides = 0`.
    5. **Unconfirmed Verity Stride Buffering (`REQ-SET-145.3`)**: In `updateArmAxisAndDetectStridePeak()`, emit `totalStrides++; onStride(totalStrides)` immediately when `smoothedCadenceSpm > 0.0`, else buffer `pendingVerityStrides = min(pendingVerityStrides + 1, MAX_PENDING_VERITY_STRIDES)`.
- **Concurrency & Dispatcher Ownership**: Single-owner stateful DSP invoked from `PolarOnlineStreamingBridge` (`Dispatchers.IO` PMD collectors) strictly under `cadenceEstimatorLock` (`L3` in the 5-level acyclic Polar lock DAG, `my_btle_device.md` §4.1); `0` new locks, `0` coroutines, `0` Android framework dependencies. `Rule 81` reachability verified: `PolarOnlineStreamingBridge.kt:218–233, 1270, 1296` is the live production caller.
- **SWE.2 / SWE.3 Maintenance (`REQ-PRO-114`)**: Sync `docs/architecture.md` §3.4 one-line summary for `REQ-SET-145`; `docs/architecture/detailed_design/my_btle_device.md` requires `0` edits because `PolarOnlineStreamingBridge` state/locks/interfaces are untouched (verify via `DetailedDesignParityContractTest`).

| Target Production File | Role / Key Symbols | Current -> Target LoC Budget |
| :--- | :--- | :---: |
| `PolarLiveRunningCadenceEstimator.kt` (`banalservice/devices/bluetooth_le/polar/`) | `isGyroStreamPresent`, `isGyroAbsentForFallback`, `isGyroActive(evalTsMs)`, `hasSecondCyclePeriodicity`, `flushPendingVerityStrides`, `processUniformAccTick`, `estimateH10CadenceFromAcf`, `estimateVerityCadenceFromAcf`, `evaluateEmissionAndStandstill`, `triggerStandstillZero`, `updateArmAxisAndDetectStridePeak` (`<= 120` chars/line) | `494 -> <= 575 / 1,500` |

- **Explicitly Untouched**: `PolarOnlineStreamingBridge.kt` (`1,494 / 1,500` LoC), `ImuCadenceDsp.kt`, `PolarH10RunningDynamicsEstimator.kt`, `PhoneCarriageClassifier.kt`, `MySensorManager.java`, `FitFileWriter.kt`, SQLite schemas, UI, and `strings*.xml` (`0` edits; non-UI ticket).

## 2. Atomic Implementation Steps (Execute Strictly After Gate 3 `PASS`)
1. **Step 1 — Verify Gate 3 Sign-Off (`Rule 4.1`)**: Run `python3 /home/rainer/AndroidStudioProjects/aTrainingTracker/tools/jira_util.py check-gate ATT-10343` and confirm exit `0` (`GATE_PASSED`) before modifying any file under `app/src/`.
2. **Step 2 — Implement All 5 DSP Gates in `PolarLiveRunningCadenceEstimator.kt` (`REQ-SET-145.1`–`.3`)**:
   - Wire `isGyroStreamPresent`, `isGyroAbsentForFallback`, `isGyroActive(evalTsMs)`, `useAccSteps = mode == Mode.H10_CHEST || isGyroAbsentForFallback(tMs)`, `H10_MOTION_RMS_MG` guard, `R(2T)` gate, bounded hold + Verity cold-start confirmation, `pendingVerityStrides` buffering/flush, and `triggerStandstillZero()` reset of `h10StepCount`/`h10LastPeakTsMs`/`armLastPeakTsMs`/pending state.
3. **Step 3 — Author `TST-SET-146.1`–`.4` Synthetic & Raw-Trace Unit Tests in `PolarLiveRunningCadenceEstimatorTest.kt` (`REQ-SET-145.1`–`.4`)**:
   - Preserve all 5 existing `TST-SET-116` tests unchanged and add `@Tst("TST-SET-146", "TST-SET-146.x")` methods:
     - `testVeritySense_activeGyroSuppressesFallbackAndAccTapLeaksAndMidRunDropoutFallsBack_TST_SET_146_1` (`TST-SET-146.1`: active quiet `GYRO` + `< 30 mG` ringing & `>= 100 mG` stationary ACC taps -> `0.0` cadence & `0` strides + `h10StepCount` standstill reset; `ACC`-only Verity -> `85.0 ± 1.5`; mid-run `GYRO` dropout `> 1.5 s` ignores stale `gyroVecRing` and tracks `90 -> 70 spm` / standstill on live `ACC`; H10 quiet ringing -> `0.0`).
     - `testVeritySense_stationaryArmGesturesRejectedAndFullSpeedRangePreserved_TST_SET_146_2` (`TST-SET-146.2`: `1.0–2.5` cyc @ `60 spm` & `1.0–3.0` cyc @ `96 spm` stationary gestures across `40–120 deg/s` -> `0.0` cadence & `0` strides; steady `50/65/70/90/105 spm` rotated 3D -> `±1.5 spm` with monotonic `+1` startup stride flush).
     - `testCadenceBoundedHold_dropsOnPostRunFidgetingBridgesWatchGlanceAndRecoversOnRestart_TST_SET_146_3` (`TST-SET-146.3`: post-run non-periodic fidgeting drops on 3rd miss & clears `pendingVerityStrides`; `1.4 s` glance bridges without `0.0`; restart locks within `<= 4.5 s`).
     - `testVeritySense_archived20261207ForestRun_rejectsPhoneHandlingSpikesAndPreservesH10Mae_TST_SET_146_4` (`TST-SET-146.4`: `Assume.assumeTrue` on archived `2026-12-07_173436.polar_raw.csv.gz`, full replay via `PolarRawTelemetryReader` asserting `0` Verity non-zero samples & `0` strides in `t = 2214..2260 s`, `V_max <= 88.0`, and H10 `MAE <= 0.50` across `n > 3,400 s`).
4. **Step 4 — Sync `docs/architecture.md` §3.4 & Stage 5 Verification**:
   - Update `docs/architecture.md` §3.4 with `REQ-SET-145`, run Tier-1 targeted tests + `:app:detekt` + `tools/auto_gate.py --ticket ATT-10295 --tier tier-a --write-bundle --advance-jira`, promote `REQ-SET-145`/`TST-SET-146` to `[Verified]`, and author `docs/engineering/walkthroughs/ATT-10295_walkthrough.md`.

## 3. Invariants, Failure/Rollback Behavior & Verification Commands
- **Invariants & Failure Handling**: Non-finite/NaN/zero-energy samples return `null` from ACF without corrupting `smoothedCadenceSpm`/`pendingVerityCadenceSpm`; mid-run `GYRO` dropout (`> 1.5 s`) clears `isGyroActive(evalTsMs)` and falls back cleanly to live `ACC`; treadmill running (`SPEED == 0.0`, `PhoneCarriageMode.STATIONARY`) unaffected; `PolarLiveRunningCadenceEstimator.kt <= 575 / 1,500` LoC; `0` ABI drift, `0` UI/DB/string changes, `0` new compiler/Detekt warnings.
- **Rollback**: Single atomic `git revert` on `feature/ATT-10295`; zero DB, API, or UI rollback risk.
- **Stage 4/5 Verification Commands** (`--verify-warm`, NEVER `--rerun-tasks`):
  - `python3 tools/parallel_sprint_lock.py --verify-warm --ref feature/ATT-10295 -- ./gradlew :app:testDebugUnitTest --rerun --tests "*PolarLiveRunningCadenceEstimatorTest*" --tests "*PolarOnlineStreamingBridgeTest*" --tests "*PolarDualImuBoundedHeapStressTest*" --tests "*OfflineTelemetryReplayHarnessTest*" --tests "*ArchitectureConformanceContractTest*" --tests "*InterfaceSignatureDriftContractTest*" --tests "*DetailedDesignParityContractTest*"`
  - `python3 tools/auto_gate.py --ticket ATT-10295 --tier tier-a --write-bundle --advance-jira`
