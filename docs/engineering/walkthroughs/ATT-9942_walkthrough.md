# Stage 5 Walkthrough: ATT-9942 - Harden LiveWorkoutSession, AutoPauseManager/RR Capture & SampleClockSynchronizer

**Ticket**: [ATT-9942](https://atrainingtracker.atlassian.net/browse/ATT-9942) | **Parent Epic**: [ATT-235](https://atrainingtracker.atlassian.net/browse/ATT-235) (*Crash-Free Resilience*) | **Risk Tier**: `tier-a` (`5 SP`, `Bug`, `severity-major`)  
**Target Release**: `V5.0.0` | **Active Sprint**: `2026-11-30_02_Spät` (Sprint 496) | **Branch**: `feature/ATT-9942` | **Gate 3**: `ATT-9961` (`PASS`)  
**Requirements & Tests**: `REQ-STB-034` (`.1`–`.4`) $\leftrightarrow$ `TST-STB-034` (`.1`–`.4`) `[Verified]` | **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-9942/`](../test_evidence/tickets/ATT-9942/)

---

## 1. Summary of Implemented Changes (All 4 Clusters + Gate 3 Precision Notes)
1. **`LiveWorkoutSession.java` (`REQ-STB-034.1`, `751 / 1,500` LoC)**:
   - Guarded `addSample()` and `RunningStats.addValue()` with `Double.isFinite(value)` (checking `if (immutable)` before `Double.isFinite` per Gate 3 Note #4) so `NaN`/`+/-Infinity` never poison `min`/`max`/`sum`/`avg`/`last` or spatial anchors.
   - Hardened `recordStreamPoint()` and `addRawLatLng()` with `isFiniteLatLng()` (guarding both `rawLatLngs` and `sampledLatLngs` per Gate 3 Note #4), rejected out-of-range (`< -500` / `> 9000` m) or non-finite initial altitude when `sampledAltitudes.isEmpty()` (holding last valid once non-empty), and guarded finite `distance`.
   - Guarded `applyRetroactiveAltitudeCorrection()` against `!Double.isFinite(offset)` and added `altStats.last += offset` in unbounded Case A (`!epochBounded || epochStartAltCount == 0`) when samples exist.
   - Added detached immutable `RunningStats.snapshot()` (`isImmutable()`, throwing `UnsupportedOperationException` on `addValue`/`rehydrate`), updated `getSensorStats()` to deep-copy snapshots, and added O(1) `getSensorStatsSnapshot(SensorType)`.
2. **`AutoPauseManager.kt` (`REQ-STB-034.2`, `REQ-STB-034.3`, `697 / 1,500` LoC)**:
   - Added `AutoPauseState.isPaused()` (`AUTO_PAUSED || MANUAL_PAUSED`), annotated `currentState` and companion state fields `@Volatile`, removed `@Synchronized` from `evaluateTick()` (decomposing pure in-memory transitions into Detekt-clean `@Synchronized evaluateTickLocked()` helpers), and dispatched `audioNotifier.playTone()` strictly outside the monitor.
3. **`TrackerService.java` (`REQ-STB-034.2`, `REQ-STB-034.4`, `3,217 / 3,220` LoC — net `-1` LoC)**:
   - Switched `mLastRrFlushTimeMs` to `AtomicLong`; gated `mRrBeatListener.onRrBeat()` and `maybeFlushLiveRrQueue()` on `!mIsStopping && state != null && !state.isPaused()`; captured single `final long workoutId = mWorkoutID` snapshots in `onRrBeat()` and `flushLiveRrQueueAsync()`.
   - Unified fault-isolated `detachRrBeatListener()` in `stopTrackingControllersAndTransientState()` and `safeUnbindBanalService()`, guarded `onServiceConnected()` attachment on `!mIsStopping`, and placed idempotent `addRrBeatListener()` re-attach post-`switch (startType)` in `onStartCommand()` (Gate 3 Note #3).
   - Snapshotted `initFuture = mTableInitializationFuture` once in `sampleAndWriteToDb()` so both the stationary sample write and `REQUEST_PAUSE_TRACKING` enter the exact same FIFO bucket (Gate 3 Note #2); routed `mAltitudeCorrectionReceiver`, `onSearchingFinished`, `onUserSelectedSportTypeChanged`, `recordWorkoutStart`, and `mMultisportTransitionReceiver` through `mSampleClockSynchronizer.enqueueAfterInit()`, and guarded `START_NORMAL` DB init (`submitSafely`) and `applyResumedState` (`executeOrRunInline`).
4. **`SampleClockSynchronizer.kt` (`356 / 1,500` LoC) & `MultisportLapCoordinator.kt` (`809 / 1,500` LoC, class body `< 800` LoC)**:
   - Replaced single `trackedInitFuture` with per-future `IdentityHashMap<CompletableFuture<Void>, PendingInitBucket>` and serialized lock-free `drainBucketLoop()` (removing bucket strictly on the next iteration when `removeFirstOrNull() == null` with `finally` isolation per Gate 3 Note #1), plus `executeSafely()`, `submitSafely()`, and `executeOrRunInline()`.
   - Extended `MultisportLapCoordinator.onMultisportTransitionIntent()` with `@JvmOverloads sampleClockSynchronizer: SampleClockSynchronizer? = null`, extracted `scheduleTransitionPersistence()` (Detekt `LongMethod`-clean), and guarded the legacy `null`-synchronizer fallback with `executeSafely()`.
5. **SWE.3 Living Detailed Design**: Updated [`docs/architecture/detailed_design/tracker_service.md`](../../architecture/detailed_design/tracker_service.md) (`v1.0.20`, verified by `DetailedDesignParityContractTest`).

---

## 2. Verification Evidence & Gate Summary
| Check | Scope & Command | Result |
| :--- | :--- | :---: |
| **Tier-1 Targeted JVM/Robolectric & Contract Tests** | `./gradlew :app:testDebugUnitTest --rerun --tests ...` across **15 targeted suites**: `LiveWorkoutSessionTest` (`10/10`), `LiveWorkoutSessionAltitudeDriftTest` (`6/6`), `AutoPauseManagerTest` (`31/31`), `ClockTrackerSynchronizationTest` (`8/8`), `TrackerServiceRrOpticalIsolationTest` (`2/2`), `TrackerServiceRrFlushTest` (`5/5`), `TrackerServiceWorkoutStartTest` (`4/4`), `TrackerServiceAsyncInitTest` (`6/6`), `TrackerServiceResumeTest` (`18/18`), `TrackerServiceFinalizationTest` (`37/37`), `TrackerServiceResilienceTest` (`7/7`), `TrackerServiceStateMachineCharacterisationTest` (`9/9`), `MultisportLapCoordinatorTest` (`11/11`), `ArchitectureConformanceContractTest` (`13/13`), `DetailedDesignParityContractTest` (`3/3`) | **170 / 170 PASS** (`0` failures, `0` errors, `0` skipped) |
| **Java Static Analysis (`:app:pmdMain`)** | `./gradlew :app:pmdMain` (`LiveWorkoutSession.java`, `TrackerService.java`) | **PASS (`0` new issues)** |
| **Kotlin Static Analysis (`:app:detekt`)** | `./gradlew :app:detekt --continue` filtered to all touched `.kt` files (`AutoPauseManager.kt`, `SampleClockSynchronizer.kt`, `MultisportLapCoordinator.kt`, and all 6 modified test files) | **PASS (`0` issues on all touched files)** |
| **Live Emulator Smoke (`emulator-5554`, `Pixel_8_Android_15`)** | `agent_emulator.py exec --ensure`: `:app:installDebug` → cold launch (`Status: ok`, `7848 ms`) → `Start Tracking` (`TrackerService` `isForeground=true foregroundId=1`) → `Pause Tracking` → `Resume Tracking` (`active 0:00:46`) → `Pause Tracking` → `Stop Tracking` (`TRACKER_SERVICE_STOPPED_CLEANLY`) | **PASS** (`logcat -b crash -d` empty; `0` FATAL / ANR / `ForgottenCoroutineScopeException` / `RejectedExecutionException`) |
| **Requirement Governance** | `python3 tools/verify_requirement_governance.py --base-ref sprint/2026-11-30_02_Spät` | **PASS (exit `0`)** |
| **Automated Evidence Gate** | `python3 tools/auto_gate.py --ticket ATT-9942 --tier tier-a --base-ref sprint/2026-11-30_02_Spät --write-bundle --advance-jira --as agent1` (`441` Android unit tests across `56` JUnit XMLs + `15` Python tests + `detekt_diff` `0` findings + `static_safety_linters` + `deliverable_lint` + `loc_budgets` + `conflict_markers`) | **PASS** (`docs/engineering/test_evidence/tickets/ATT-9942/`) |

- **Localization Parity**: `N/A - 0 UI string changes`.
- **Branch State**: Preserved intact on `feature/ATT-9942` (not squashed onto `sprint/2026-11-30_02_Spät`), ready for independent Stage 6 Cold Review.
