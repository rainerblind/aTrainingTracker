# Detailed Design: TrackerService (ASPICE SWE.3)

**Document ID**: `DOC-ARC-DD-TRK`  
**Version**: 1.0.21  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Unit**: `TrackerService` (`app/src/main/java/com/atrainingtracker/trainingtracker/tracker/TrackerService.java`, 3,052 LOC)  
**Collaborators**: `TrackingMode` (`TrackingMode.kt`), `AutoPauseManager` / `AutoPauseState` (`AutoPauseManager.kt`), `WorkoutPauseRecorder` (`WorkoutPauseRecorder.kt`), `SampleClockSynchronizer` (`SampleClockSynchronizer.kt`), `ClockTickSnapshot` / `ClockTickListener` (`ClockTickSnapshot.kt`), `LiveWorkoutBroadcastTracker` (`LiveWorkoutBroadcastTracker.kt`), `TrackerBroadcastContracts`, `ResumedWorkoutState`, `ExtremaUpdate`, `StreamIncrement`, `AltitudeStatsSnapshot`, `PostProcessingExportDeferralBridge`, `LiveWorkoutCardStateStore`, `DebugHeapWatchdog` (`DebugHeapWatchdog.kt`), `MultisportLapCoordinator` (`MultisportLapCoordinator.kt`), `LapTelemetryExtractor` (`LapTelemetryExtractor.kt`), `PostWorkoutFinalizer` (`PostWorkoutFinalizer.kt`), `PostWorkoutPhysiologyRecomputer` (`PostWorkoutPhysiologyRecomputer.kt`), `WorkoutPostProcessingCoordinator` (`WorkoutPostProcessingCoordinator.kt`), `WorkoutPostProcessingService` (`WorkoutPostProcessingService.kt`), `WorkoutPostProcessingNotificationManager` (`WorkoutPostProcessingNotificationManager.kt`), `VehicleDrivingStopTrimCoordinator` (`VehicleDrivingStopTrimCoordinator.kt`), `RadarLightController` (`RadarLightController.kt`), `TrainingApplication`, `BANALServiceComm`, `LiveWorkoutSession`, `WorkoutRepository`  
**SWE.2 Alignment**: `docs/architecture.md` §3.1, §3.3, §4.2, §4.9 (`IF-SWE-03`, `IF-SWE-05`, `IF-SWE-06`)  
**Requirement Trace**: `REQ-PRO-114.1`, `REQ-ARC-008.1`, `REQ-CON-056.2`, `REQ-CON-065`, `REQ-FIL-046.1`, `REQ-STB-020.1`, `REQ-STB-020.2`, `REQ-STB-022.1`, `REQ-STB-022.2`, `REQ-STB-025.1`, `REQ-STB-025.2`, `REQ-STB-025.3`, `REQ-STB-034.1`, `REQ-STB-034.2`, `REQ-STB-034.3`, `REQ-STB-034.4`, `REQ-TRK-009`, `REQ-TRK-010`, `REQ-TRK-018`, `REQ-TRK-026`, `REQ-TRK-033`, `REQ-TRK-034`, `REQ-TRK-076`, `REQ-TRK-090`, `REQ-TRK-091`, `REQ-TRK-093`, `REQ-TRK-094`, `REQ-TRK-095`, `REQ-TRK-096`, `REQ-TRK-099`, `REQ-WKO-041`

---

## 1. Composite State Model
`TrackerService` does not hold a single monolithic enum; its runtime behavior is governed by:
1. **Application Session State (`TrackingMode`)**: `IDLE`, `READY`, `TRACKING`, `PAUSED` (`TrainingApplication.getTrackingMode()`, `isTracking()`, `isPaused()`).
2. **Auto-Pause Sub-State (`AutoPauseState`)**: `TRACKING`, `PAUSE_DEBOUNCE_PENDING`, `AUTO_PAUSED`, `MANUAL_PAUSED`, `SENSOR_LOST` (`mAutoPauseManager` in `AutoPauseManager.kt`).
3. **Service Entry Mode (`TrackerService.StartType`)**: `START_NORMAL`, `RESUME_BY_USER`, `RESUME_AUTOMATICALLY`, `RESUME_SERVICE_RECREATION`.
4. **Lifecycle & Concurrency Flags**:
   - `mIsStopping` (`volatile boolean`): gates `tracker` 1-Hz sampling, suppresses duplicate `handleActionStop()`, and guards teardown.
   - `mTrackingInterrupted` (`volatile boolean`): suppresses `endWorkout()` finalization on permission/FGS/resume aborts.
   - `mIsRehydrating` (`volatile boolean`): blocks premature `mLiveSession` mutation during async resume rehydration.
   - `mSearching` (`volatile boolean`), `mBanalBound` (`volatile boolean`), `mReceiversRegistered` (`volatile boolean`), `mIsForegroundPromoted` (`volatile boolean`), `mSessionGeneration` (`AtomicInteger`), plus static FGS handshake flags `sFgsStartPending` / `sPendingStopBeforeStart` (`AtomicBoolean`, coordinating `TrainingApplication.startTracking()`/`stopTracking()` and `promoteForegroundForStart()` per `REQ-TRK-095.1`).
   - `mTableInitializationFuture` & `mFinalizationFuture` (`CompletableFuture<Void>`): asynchronous barrier gates on `mDbExecutor`.
   - `mBroadcastTracker` (`LiveWorkoutBroadcastTracker`): tracks `lastPausedState` so `WORKOUT_UPDATED_INTENT` is emitted strictly on discrete lifecycle edges (`START_NORMAL`/resume init, `TRACKING <-> PAUSED` edge, live `saveLap`, sport change) with zero 1-Hz active/paused emissions (`REQ-STB-020.1`, `REQ-STB-020.2`).

---

## 2. Dynamic State Machine (`stateDiagram-v2`)

### 2.1 Session & Service Lifecycle State Machine

```mermaid
stateDiagram-v2
    [*] --> READY: App init (TrackingMode.READY)
    READY --> INITIALIZING: onStartCommand(START_NORMAL)
    INITIALIZING --> TRACKING_ACTIVE: mDbExecutor createNewWorkout + createSamplesTable -> initFuture.complete
    INITIALIZING --> ABORTED: Missing permission / FGS SecurityException / DB init failure
    TRACKING_ACTIVE --> PAUSED_SUBSTATE: REQUEST_PAUSE_TRACKING or AutoPauseState.AUTO_PAUSED / MANUAL_PAUSED
    PAUSED_SUBSTATE --> TRACKING_ACTIVE: onStartCommand(RESUME_BY_USER / RESUME_AUTOMATICALLY) or AutoPause resume
    TRACKING_ACTIVE --> REHYDRATING: onStartCommand(intent == null -> RESUME_SERVICE_RECREATION)
    PAUSED_SUBSTATE --> REHYDRATING: onStartCommand(RESUME_BY_USER with dead mLiveSession)
    REHYDRATING --> TRACKING_ACTIVE: applyResumedState + rehydrateLiveSession complete (Tier 3)
    REHYDRATING --> PAUSED_SUBSTATE: applyResumedState complete (Tier 1 MANUAL_PAUSED / Tier 2 AUTO_PAUSED)
    REHYDRATING --> ABORTED: Invalid mBaseFileName or missing summary record
    TRACKING_ACTIVE --> STOPPING: onStartCommand(ACTION_STOP) -> handleActionStop()
    PAUSED_SUBSTATE --> STOPPING: onStartCommand(ACTION_STOP) -> handleActionStop()
    STOPPING --> TRACKING_ACTIVE: Concurrent onStartCommand resets mIsStopping=false & increments mSessionGeneration
    STOPPING --> FINALIZED: mDbExecutor endWorkout() + mSessionGeneration match -> performStopSelf() -> onDestroy()
    ABORTED --> [*]: handleTrackingAborted() + performStopSelf()
    FINALIZED --> [*]: mScheduler.shutdownNow() + mDbExecutor.shutdown()
```

### 2.2 Auto-Pause Sub-State Machine (`AutoPauseState`)

```mermaid
stateDiagram-v2
    [*] --> TRACKING
    TRACKING --> MANUAL_PAUSED: manualPauseLocked == true
    PAUSE_DEBOUNCE_PENDING --> MANUAL_PAUSED: manualPauseLocked == true
    AUTO_PAUSED --> MANUAL_PAUSED: manualPauseLocked == true
    SENSOR_LOST --> MANUAL_PAUSED: manualPauseLocked == true
    MANUAL_PAUSED --> TRACKING: manualPauseLocked == false
    TRACKING --> PAUSE_DEBOUNCE_PENDING: speedMps < pauseThresholdMps (debounceCounter < sportDebounceSec)
    PAUSE_DEBOUNCE_PENDING --> TRACKING: speedMps >= pauseThresholdMps
    PAUSE_DEBOUNCE_PENDING --> AUTO_PAUSED: debounceCounter >= sportDebounceSec (triggerPause=true)
    TRACKING --> AUTO_PAUSED: sportDebounceSec <= 1 and speedMps < pauseThresholdMps
    AUTO_PAUSED --> TRACKING: fresh speedMps >= pauseThresholdMps for sportResumeDebounceSec (triggerResume=true)
    AUTO_PAUSED --> TRACKING: onManualResume(manualPauseLocked=false)
    TRACKING --> SENSOR_LOST: isSpeedCorrupt / !hasSpeedSource / in-motion stale > 5000ms
    PAUSE_DEBOUNCE_PENDING --> SENSOR_LOST: isSpeedCorrupt / !hasSpeedSource / in-motion stale > 5000ms
    AUTO_PAUSED --> SENSOR_LOST: !hasSpeedSource (triggerResume=true)
    SENSOR_LOST --> TRACKING: 2 consecutive fresh valid speed ticks (SENSOR_LOST_RECOVERY_TICKS)
```

---

## 3. Events, Guards & Transitions

| Trigger / Event | Pre-State & Guard | Transition / Side Effect | Target State |
| :--- | :--- | :--- | :--- |
| `onStartCommand(START_NORMAL)` | `mIsStopping` reset if true | Increment `mSessionGeneration`; `acquireWakeLock()`; bind `BANALService`; schedule 1-Hz `tracker`; submit `createNewWorkout()` + `createSamplesTable()` on `mDbExecutor`; seed `LiveWorkoutBroadcastTracker` & dispatch initial `WORKOUT_UPDATED_INTENT`; `performStartForeground()` | `TRACKING_ACTIVE` |
| `onStartCommand(intent == null)` | `!hasBackgroundLocationPermission()` | Set `mTrackingInterrupted=true`; `showTrackingInterruptedNotification()`; `performStopSelf()` | `ABORTED` |
| `onStartCommand(intent == null)` | `hasBackgroundLocationPermission()` | Set `StartType.RESUME_SERVICE_RECREATION`; restore Tier 1 `MANUAL_PAUSED` / Tier 2 `AUTO_PAUSED` / Tier 3 `TRACKING`; `recreateValuesWhenResuming()` -> `applyResumedState()` (seed `LiveWorkoutBroadcastTracker` & `LAP_NR` without `mZeroValue` double-count, silently re-anchor live barometers via `BANALService.reanchorBarometricAltitudeOnResume`, and salvage/resume raw sidecar via `PolarRawTelemetryRecorder.resumeOrStartActiveSession`) | `REHYDRATING` |
| `onServiceConnected` (`mBanalConnection`) | `mResumeFromPausedWhenConnectedToBanalService` or `mResumeTrackingWhenConnectedToBanalService` | Call `recreateValuesWhenResuming()`; if `!BANALService.isSearching()` call `onSearchingFinished()`; evaluate `AutoPauseManager.shouldStartInAutoPause` | `TRACKING_ACTIVE` or `AUTO_PAUSED` |
| 1-Hz `tracker` tick | `!mIsStopping && mBanalService != null` | Run `sampleAndWriteToDb(banalService)` -> `evaluateAutoPauseTick`, check `LiveWorkoutBroadcastTracker` for `TRACKING <-> PAUSED` edge (0 steady-state `WORKOUT_UPDATED_INTENT` & 0 `updateExtremaValueInMemory` calls; if paused still call `updateWorkoutTotalTime` per `REQ-TRK-009`), update `mLiveSession` if `!mIsRehydrating`, queue `mMultisportLapCoordinator.enforceMonotonicLapNr` + `recordLiveSample` behind `mTableInitializationFuture` on `mDbExecutor` (`REQ-TRK-096.1`), `maybeFlushLiveRrQueue()` | Unchanged or `AUTO_PAUSED` |
| Discrete live edge (`LAP_SUMMARY` / `SPORT_TYPE_CHANGED` / pause edge) | `!mIsStopping && workout active` | Persist lap (`saveLap` outside `endWorkout`) or sport update (`BANALService` / DB), and invoke `LiveWorkoutBroadcastTracker` to emit a single `WORKOUT_UPDATED_INTENT` (also preserving altitude calibration broadcast) | `TRACKING_ACTIVE` or `PAUSED_SUBSTATE` |
| `onStartCommand(ACTION_STOP)` | `!mIsStopping && (mWorkoutID > 0 \|\| mBaseFileName != null)` | `handleActionStop()`: set `mIsStopping=true`, capture `BanalFinalizationSnapshot` & `stoppingGeneration`, stop `SampleClockSynchronizer` (`cancelTrackerHandle`), enqueue `endWorkout()` on `mDbExecutor`, gate fault-isolated `performIdempotentMainThreadTeardown(true)` (`safeUnbindBanalService`, `mBanalService=null`, `releaseWakeLock`, `performStopForeground`, `performStopSelf`) on `mSessionGeneration.get() == stoppingGeneration && mIsStopping` (`REQ-TRK-034.3`, `REQ-TRK-076.3`) | `STOPPING` -> `FINALIZED` |
| External `onDestroy()` while stopping | `mIsStopping == true` | Non-blocking `< 100 ms` exit: `mScheduler.shutdownNow()`, `mRrFlushExecutor.shutdown()`, `mDbExecutor.shutdown()` (`REQ-TRK-076.1`); zero `mFinalizationFuture.get(...)` wait and zero premature unbind/WakeLock release while `!mFinalizationFuture.isDone()` (delegated to posted Main-Thread cleanup Runnable; defensive idempotent cleanup only if `mFinalizationFuture == null \|\| isDone()`) (`REQ-TRK-034.4`, `REQ-TRK-033.2`) | `FINALIZED` |
| `endWorkout(...)` | `!mTrackingInterrupted` | `createNewLap`, `mMultisportLapCoordinator.reconcileWorkoutSamplesOnFinalization` (`REQ-TRK-096.2`, `0` DB queries on single-sport workouts), record active devices, `flushLiveRrQueueSync`, `markWorkoutFinishedBlocking` (`FINISHED=1`), capture single `h10Armed` snapshot and pass explicitly to 5-arg `finalizeLiveSession(..., h10Armed)` (preserving immediate NP/IF/TSS), `PolarRawTelemetryRecorder.stopActiveSession`, consume session-bound trim anchor via `VehicleDrivingStopTrimCoordinator.consumePendingTrimAnchor` and call `WorkoutPostProcessingCoordinator.enqueueFromEndWorkout` (async `shortService` Polar backfill with `runPostBackfillRecompute=false` -> single-pass `PostWorkoutPhysiologyRecomputer` + HRV/ERTS -> `reloadWorkoutData` -> `ExportManager.workoutFinished` -> deferred `exportWorkout`), immediately broadcast `TRACKING_FINISHED_INTENT` (`REQ-TRK-091`, `REQ-TRK-093`, `REQ-PRO-143.4`) | `FINALIZED` |

---

## 4. Interfaces, Threading & Error Handling

### 4.1 Interfaces (`IF-SWE-03`, `IF-SWE-05`, `IF-SWE-06`)
| Interface | Direction | Contract / Symbols |
| :--- | :--- | :--- |
| `IF-SWE-03` | `TrackerService` <-> `BANALService` | Binds `BANALServiceComm` via `mBanalConnection`; consumes `getBestSensorData`, `getAllSensorData`, `getSportTypeId`, `getBSportType`, `setResolvedBSportType`, `addRrBeatListener`, `SEARCHING_FINISHED_FOR_ALL_INTENT`, `LAP_SUMMARY`, `SPORT_TYPE_CHANGED_BY_USER_INTENT` |
| `IF-SWE-05` | `TrackerService` -> Domain | Synchronous calls to `AutoPauseManager.evaluateTick`, `AutoPauseManager.onManualResume`, `AutoPauseManager.shouldStartInAutoPause`, `LiveWorkoutSession.addSample` |
| `IF-SWE-06` | `TrackerService` -> SQLite | Asynchronous writes via `WorkoutRepository` (`createSamplesTable`, `recordLiveSample`, `updateWorkoutTotalTime`, `markWorkoutFinishedBlocking`, `getResumedWorkoutState`), `WorkoutRrRepository`, `KnownLocationsRepository` |

### 4.2 Threading & Concurrency Contract
* **Main Looper**: `onCreate`, `onStartCommand`, `handleActionStop`, `onDestroy`, `runOnMainThread`, `mBanalConnection`, `BroadcastReceiver` callbacks, and `performStartForeground` / `performStopSelf` teardown checks.
* **`mScheduler` (`Executors.newScheduledThreadPool(1)`)**: Executes 1-Hz `runSamplingTick(clockSnapshot)` tasks dispatched non-blockingly by `SampleClockSynchronizer` from `ClockDevice`'s authoritative monotonic 1-Hz `ClockTickListener` (replacing the legacy independent `scheduleAtFixedRate` loop to eliminate dual-timer `{0, 2}` phase beating, `REQ-TRK-099.2`). `SampleClockSynchronizer` attaches idempotently in `onStartCommand()` and at the end of `onServiceConnected()` (guarded by `isSamplingActive && !mIsStopping`), detaches in `cancelTrackerHandle()`, `onServiceDisconnected()`, and `safeUnbindBanalService()`, syncs `mTimeTotal_s`/`mTimeActive_s` pre-pause, stamps explicit capture-time UTC `WorkoutSamplesDbHelper.TIME` (`yyyy-MM-dd HH:mm:ss`) plus atomic clock columns into `samplingValues`/`summaryValues`, and queues pending startup writes strictly FIFO per `CompletableFuture<Void>` (`IdentityHashMap` + serialized lock-free `drainBucketLoop` with `RejectedExecutionException` handling, `REQ-TRK-099.3`, `REQ-STB-034.4`). `AutoPauseManager` marks `currentState` `@Volatile` and invokes `ToneGenerator` IPC strictly outside its monitor (`REQ-STB-034.3`). `mScheduler.shutdownNow()` remains deferred to `onDestroy()`.
* **`mDbExecutor` (`Executors.newSingleThreadExecutor()`)**: Serializes `createNewWorkout`, `createSamplesTable` (guarded by `SampleClockSynchronizer.executeSafely`), `rehydrateLiveSession` (`executeOrRunInline`), `MultisportLapCoordinator.enforceMonotonicLapNr` + `recordLiveSample` + `REQUEST_PAUSE_TRACKING` + altitude/sport/multisport updates (all routed FIFO via `SampleClockSynchronizer.enqueueAfterInit`, `REQ-TRK-096.1`, `REQ-STB-034.4`), `recordWorkoutStart`, and `endWorkout` (incl. `reconcileWorkoutSamplesOnFinalization`). `MultisportLapCoordinator`'s monitor is a pure in-memory leaf lock (zero nested BANAL/SQLite calls, zero AB-BA deadlocks, `REQ-TRK-096.3`). Shut down strictly in `onDestroy()`.
* **`mRrFlushExecutor` (`Executors.newSingleThreadExecutor()`)**: Drains lock-free `mLiveRrQueue` (`ConcurrentLinkedQueue`) every `>= 100` beats (`RR_FLUSH_BATCH_THRESHOLD = 100`) or `30000 ms` (`AtomicLong mLastRrFlushTimeMs`) across all non-paused `AutoPauseState` values (`!state.isPaused() && !mIsStopping`, single `workoutId` snapshot, detached in `stopTrackingControllersAndTransientState()` and re-attached post-`switch` in `onStartCommand()`, `REQ-STB-034.2`), plus synchronous drain in `flushLiveRrQueueSync(workoutId)` during `endWorkout()` with `RejectedExecutionException` inline fallback (`submitOrInsertRrBatch`) when `onDestroy()` concurrently shuts down `mRrFlushExecutor`.
* **`DebugHeapWatchdog` (`mDebugHeapWatchdog` / `getDebugHeapWatchdog()`)**: Strictly `BuildConfig.DEBUG`-only (`REQ-STB-022`); dispatches 30-second heap CSV logging, one-shot `>= 70%` `.hprof` dumping, and pruning onto its own lazily created daemon `ExecutorService` (`"DebugHeapWatchdog"`), isolated from UI, `mScheduler`, and `mDbExecutor` (`stopSession()` in `handleActionStop()`, `shutdown()` in `onDestroy()`).

### 4.3 Error Handling & Fault Recovery
* **Startup / FGS Failure**: `performStartForeground` catching `SecurityException`/`IllegalStateException` cancels `mTableInitializationFuture`, stops `SampleClockSynchronizer` via `cancelTrackerHandle()`, sets `mTrackingInterrupted = true`, shows `showTrackingInterruptedNotification()`, and stops self.
* **DB Init Failure**: `mDbExecutor` catch in `START_NORMAL` logs into `mDiagnosticCollector` (`WorkoutRecordingErrorCollector`), completes `mTableInitializationFuture` exceptionally, calls `runOnMainThread(this::handleTrackingAborted)`, and stops self.
* **Resumed Session Generation Guard**: `mSessionGeneration` prevents stale `handleActionStop()` teardown from calling `performStopSelf()` if a new `onStartCommand()` session began before `endWorkout()` finished.
* **Tick Exception Isolation**: `tracker` catches `Throwable`, increments `mSamplingErrorCount`, and rate-limits logging via `shouldLogSampleInsertFailure()` so 1-Hz tracking continues.

### 4.4 Resource Constraints
* **CPU, Tick Latency & Heap**: `< 50 ms` 1-Hz tick execution (`REQ-NFR-003`), `< 5%` single-core CPU (`REQ-NFR-004`), `< 40 MB` dedicated heap footprint (`REQ-NFR-005`), and `BuildConfig.DEBUG`-only `DebugHeapWatchdog` (`>= 70%` one-shot `.hprof` trigger, `REQ-STB-022`).
* **Battery & WakeLock**: `PARTIAL_WAKE_LOCK` (`aTrainingTracker:TrackingLock`) strictly acquired via `acquireWakeLock()` and released via `releaseWakeLock()` (`REQ-NFR-009`), supporting `< 5%/h` screen-off / `<= 8.0%/h` mixed / `<= 12.0%/h` screen-on endurance budgets (`REQ-NFR-006`).
* **Teardown & Batching Ceilings**: Non-blocking `< 100 ms` `onDestroy()` shutdown (`REQ-TRK-076.1`); `RR_FLUSH_BATCH_THRESHOLD = 100` beats / `30_000 ms` flush window; `TrackerService.java` bounded at `3,052 / 3,220` LoC (`ArchitectureConformanceContractTest`).

---

## 5. Verification & Characterisation Test Traceability (`ATT-7902`)

| Test Class (`app/src/test/...`) | Verified Behavior & Transitions |
| :--- | :--- |
| `TrackerServiceStateMachineCharacterisationTest` | `TrackingMode` (`READY`/`TRACKING`/`PAUSED`), `mIsStopping` tick gate, `sampleAndWriteToDb` active & paused, `AutoPauseManager` transition + `REQUEST_RESUME_FROM_PAUSED`, `endWorkout()` Polar backfill -> HRV -> refresh -> `ExportManager.workoutFinished` ordering (`TST-ARC-008.1`) |
| `TrackerServiceCrashRecoveryCharacterisationTest` | `StartType` startup recovery tiers, `applyResumedState` valid & invalid `mBaseFileName`, `recreateValuesWhenResuming` missing record, `handleTrackingAborted`, monotonic continuity across crash recovery (`TST-ARC-008.2`) |
| `TrackerServiceIntegrationTest` | End-to-end start/pause/resume/auto-pause/stop SQLite persistence (`INT-SWE-03`, `INT-SWE-06`) |
| `TrackerServiceFinalizationTest`, `TrackerServiceResilienceTest`, `TrackerServiceAsyncInitTest`, `TrackerServiceResumeTest`, `TrackerServiceRrFlushTest`, `TrackerServiceExportGatingTest`, `PostWorkoutFinalizerTest`, `LapTelemetryExtractorTest`, `PostWorkoutPhysiologyRecomputerTest`, `WorkoutPostProcessingCoordinatorTest` | `handleActionStop` vs `onDestroy` parameterized shared shutdown (`stopTrackingControllersAndTransientState` / `enqueueAsyncFinalization`), `mSessionGeneration` / `mDbExecutor` invariants, non-blocking external `onDestroy()` & fault-isolated idempotent post-`endWorkout` cleanup (`TST-TRK-092`), `flushLiveRrQueueSync` TOCTOU fallback, single `h10Armed` snapshot deferral & post-backfill `PostWorkoutPhysiologyRecomputer` ordering (`TST-TRK-093`), extracted 7-stage `PostWorkoutFinalizer` & `LapTelemetryExtractor` (`TST-TRK-094`), async DB init abort, `mLiveRrQueue` flush, and export gating |
| `LiveWorkoutBroadcastTrackerTest` | Discrete `WORKOUT_UPDATED_INTENT` edge dispatch (`START_NORMAL`/resume, `TRACKING <-> PAUSED`, live `saveLap`, sport change), session `reset()`, and 3,600-tick steady-state broadcast suppression (`TST-STB-020.1`) |
| `DebugHeapWatchdogTest`, `TrackerServiceHeapWatchdogTest` | `BuildConfig.DEBUG`-only release no-op, 30 s CSV logging + 20-file pruning, one-shot 2-sample `>= 70%` `.hprof` capture + disk/restart/error/2-file guards, and `TrackerService` lifecycle hooks (`TST-STB-022.1`–`TST-STB-022.4`) |
| `MultisportLapCoordinatorTest`, `TrackerServiceMultisportMonotonicLapTest` | Retroactive multisport named laps, UTC `TIME_START`, committed transition window monotonic `LAP_NR` / decoupled `WorkoutSummaries.LAPS` enforcement on `mDbExecutor`, dual-column `TIME_TOTAL IS NULL` + UTC fallback SQL, multi-threaded concurrency stress, and `endWorkout()` finalization reconciliation (`TST-FIL-031`, `TST-TRK-090`, `TST-TRK-096`) |
| `ClockDeviceResilienceTest`, `ClockTrackerSynchronizationTest` | Single-authority monotonic `ClockDevice` scheduling, suspend-aware UTC quantization (awake GC burst `+1 s` & `60 s` deep-sleep recovery), `350`-tick phase-locked `ClockDevice -> SampleClockSynchronizer -> TrackerService` recording across pause/resume edges, `onServiceConnected()` zombie-listener guard, and `10`-row burst-flush UTC `Samples.TIME` integrity (`TST-TRK-099`) |
| `TrackerServiceRadarCyclingTest` | Bind-race-safe `onStartCommand(START_NORMAL)` cycling activation with `mBanalService == null` & live `BANALService == BIKE`, post-bind/post-search/multisport/post-`mSearching == false` `updateActiveSessionDevices()` radar sync across active & paused ticks, and `CONFLICT` / Tier-1 non-cycling preservation (`TST-CON-065.2`) |
| `VehicleDrivingStopTrimCoordinatorTest` | Session-generation-bound one-shot pending trim anchor handoff (`onSessionStarted`, `clearPendingTrimAnchor`, `consumePendingTrimAnchor`) and `executeTailTrim` (`TST-WKO-041.2`, `TST-PRO-142.4`) |

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-ARC-DD-TRK` work-product control header and Change History. |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8999`, `--as agent1`) | `ATT-8999` | Documented `LiveWorkoutBroadcastTracker` discrete-edge `WORKOUT_UPDATED_INTENT` dispatch (`START_NORMAL`/resume, `TRACKING <-> PAUSED`, live `saveLap`, sport change), removal of 1-Hz `updateExtremaValueInMemory` & steady-state active/paused broadcasts, and `<= 3,559`-LOC ceiling (`REQ-STB-020.1`, `REQ-STB-020.2`). |
| `1.0.2` | 2026-11-19 | AI Agent (`ATT-8917`, `--as agent1`) | `ATT-8917` | Delegated `mLapSummaryReceiver`, `mMultisportTransitionReceiver` (`BANALService.MULTISPORT_TRANSITION_INTENT`), session anchor reset (placed after in-memory `mLiveSession` reuse early-return so pause/resume preserves ongoing multisport leg state), and final-leg anchored naming/UTC `TIME_START` to `MultisportLapCoordinator` (keeping `TrackerService.java` at `3,538 LOC`, `0` main-thread SQLite, `0` edits to `WorkoutSamplesDatabaseManager.java`) with `MultisportLapCoordinatorTest` & `TrackerServiceResumeTest` parity (`REQ-FIL-031.3`, `REQ-PRO-114`). |
| `1.0.3` | 2026-11-20 | AI Agent (`ATT-9159`, `--as agent1`) | `ATT-9159` | Updated `TrackerService.saveLap` (`3,539 LOC`, `+1` LOC) to resolve actual UTC lap start timestamp via `MultisportLapCoordinator.consumeLapStartTimeUtc(lapTime)` (preserving 4-/5-arg signatures, pre-mutation manual-split anchor capture, pause neutrality, and UTC `now - lapTime` fallback) (`REQ-TRK-090`). |
| `1.0.4` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Decoupled stop-workout Polar backfill, HRV/ERTS recompute, and `ExportManager.workoutFinished()` out of synchronous `endWorkout()` into `WorkoutPostProcessingCoordinator` / `WorkoutPostProcessingService` (`shortService`) / `WorkoutPostProcessingNotificationManager` (`ID 8047` progress, `ID 8048` warning), shrinking `TrackerService.java` to `3,511 LOC` (`-28 LOC`) so `TRACKING_FINISHED_INTENT` -> `EditWorkoutScreen` fires immediately (`REQ-TRK-091`). |
| `1.0.5` | 2026-11-21 | Lane C Flash (`ATT-9352`, `--as agent1`) | `ATT-9352` | Wired `DebugHeapWatchdog` (`BuildConfig.DEBUG`-only headless periodic CSV & one-shot HPROF watchdog) into `TrackerService` (`3,537 LOC`, `<= 3,559` ceiling) with isolated daemon executor and `DebugHeapWatchdogTest` / `TrackerServiceHeapWatchdogTest` traceability (`REQ-STB-022`). |
| `1.0.6` | 2026-11-21 | Lane A Neon (`ATT-9344`, `--as agent1`) | `ATT-9344` | Extended `ResumedWorkoutState` (`lastAltitudeM`, preserving legacy constructors) and `applyResumedState()` (`3,537 LOC`, `+0` net) to re-anchor live barometers silently via `BANALService.reanchorBarometricAltitudeOnResume` and salvage/resume Polar sidecars via `PolarRawTelemetryRecorder.resumeOrStartActiveSession` (`REQ-STB-025`). |
| `1.0.7` | 2026-11-21 | Lane B Author (`ATT-9348`, `--as agent1`) | `ATT-9348` | Wired opt-in `SmartphoneRawTelemetryRecorder` start/resume/stop symmetrically alongside `PolarRawTelemetryRecorder` in `TrackerService.java` (`3,540 LOC`, `+3` net, `<= 3,559` ceiling) (`REQ-EXP-045.1`). |
| `1.0.8` | 2026-11-22 | Lane 1 Author (`ATT-6178`, `--as agent1`) | `ATT-6178` | Removed blocking 2-s `mFinalizationFuture.get(...)` wait and premature unbind/stopForeground from `onDestroy()`'s `mIsStopping` branch, introduced fault-isolated `performIdempotentMainThreadTeardown(boolean)` + synchronized/guarded `releaseWakeLock()` + isolated `removeRrBeatListener`, and hardened `flushLiveRrQueueSync()` / `flushLiveRrQueueAsync()` via `submitOrInsertRrBatch` `RejectedExecutionException` inline fallback (`TrackerService.java` `3,550 / 3,559 LOC`, `REQ-TRK-034.4`, `REQ-TRK-033.2`, `REQ-TRK-076.1`, `TST-TRK-092`). |
| `1.0.9` | 2026-11-22 | Lane 1 Author (`ATT-8124`, `--as agent1`) | `ATT-8124` | Added `PostWorkoutPhysiologyRecomputer`, captured a single `h10Armed` snapshot in `endWorkout()` to defer pre-backfill EF/Decoupling/Dynamics in `finalizeLiveSession()` via `mDeferHrPhysiologyToPostProcessing` (preserving NP/IF/TSS and 1-/2-/4-arg signatures), forwarded `PolarH10OfflineController.getEffectiveAnchorStartTimeMs()` & `workoutEndMs` into `WorkoutPostProcessingCoordinator`, and eliminated duplicate HRV recomputation (`TrackerService.java` `3,555 / 3,559 LOC`, `REQ-TRK-093`, `TST-TRK-093`). |
| `1.0.10` | 2026-11-22 | Lane 1 Author (`ATT-6034`, `--as agent1`) | `ATT-6034` | Deduplicated `handleActionStop()` and `onDestroy()` via parameterized `stopTrackingControllersAndTransientState(boolean)` & `enqueueAsyncFinalization(boolean, Integer)` (preserving `ATT-6178` non-blocking `onDestroy` and radar simulator split), extracted `LapTelemetryExtractor.kt` (type-safe finite `Number` extraction across `TrackerService` & `BANALService`), and extracted 7-stage `PostWorkoutFinalizer.kt` with lazy `knownLocationsRepository`/`activeSessionDeviceIds` (`ConcurrentHashMap.newKeySet()`)/`sportTypeId` providers (`TrackerService.java` `3,180 / 3,220 LOC`, `-375 LOC`, `REQ-TRK-094`, `TST-TRK-094`). |
| `1.0.11` | 2026-11-22 | Lane 1 Author (`ATT-9498`, `--as agent1`) | `ATT-9498` | Added `sFgsStartPending`/`sPendingStopBeforeStart`/`mIsForegroundPromoted` handshake (`markForegroundStartRequested`, `requestStopIfForegroundStartPending`, early `promoteForegroundForStart()` before `mDbExecutor.submit()`, stale-teardown `!sFgsStartPending` guard, FIFO `mWorkoutID` resolution in `enqueueAsyncFinalization()`) and generation-guarded `WorkoutPostProcessingService` FGS lifecycle (`TrackerService.java` `3,207 / 3,220 LOC`, `REQ-TRK-095`, `TST-TRK-095`). |
| `1.0.12` | 2026-11-23 | Lane 1 Author (`ATT-8132`, `--as agent1`) | `ATT-8132` | Removed stale `mCachedAutoPauseConfig` 5-s cache & `invalidateAutoPauseCache()` so `getAutoPauseConfig()` reads directly from in-memory `TuningPreferencesDataStore` `StateFlow` via `SettingsDataStoreJavaHelper.getAutoPauseConfig(this)` (`TrackerService.java` `3,184 / 3,220 LOC`, `REQ-CON-056.2`). |
| `1.0.13` | 2026-11-24 | Lane 2 Author (`ATT-9468`, `--as agent1`) | `ATT-9468` | Wired `mMultisportLapCoordinator.enforceMonotonicLapNr(mBaseFileName, samplingValues, summaryValues)` on `mDbExecutor` immediately before `recordLiveSample()` and `reconcileWorkoutSamplesOnFinalization(getSafeContext(), baseFileName)` in `endWorkout()`, eliminating the retroactive multisport `LAP_NR` backfill race with leaf-only lock ordering (`TrackerService.java` `3,186 / 3,220 LOC`, `REQ-TRK-096`, `TST-TRK-096`). |
| `1.0.14` | 2026-11-25 | Lane 3 Author (`ATT-9695`, `--as agent1`) | `ATT-9695` | Propagated auto-resolved `BSportType` (`propagateResolvedBSportType()` -> `BANALServiceComm.setResolvedBSportType()` / `BANALService.updateActiveResolvedBSportType()`) in `createNewWorkout()`, `onSearchingFinished()`, and `applyResumedState()` so phone-only walks (`Spaziergang` -> `RUN`) activate `SpeedAndLocationDevice_ATTFused` walking `CADENCE`/`STRIDES` (`TrackerService.java` `3,193 / 3,220 LOC`, `REQ-FIL-046.1`, `TST-FIL-046.1`). |
| `1.0.15` | 2026-11-27 | Lane 3 Author (`ATT-9788`, `--as agent1`) | `ATT-9788` | Replaced independent `mScheduler.scheduleAtFixedRate(tracker, 0, 1, SECONDS)` with single-authority `ClockDevice` -> `ClockTickListener` -> `SampleClockSynchronizer` non-blocking `mScheduler.execute` dispatch (`isSamplingActive && !mIsStopping` `onServiceConnected()` guard, pre-pause `mTimeTotal_s`/`mTimeActive_s` sync, atomic `TIME_TOTAL`/`TIME_ACTIVE`/`TIME_LAP`/`TIME_OF_DAY` snapshot application leaving `LAP_NR` untouched, and explicit capture-time UTC `WorkoutSamplesDbHelper.TIME` stamping; `TrackerService.java` `<= 3,220` LOC, `REQ-TRK-099`, `TST-TRK-099`). |
| `1.0.16` | 2026-11-27 | Lane 2 Author (`ATT-9523`, `--as agent1`) | `ATT-9523` | Added explicit §4.4 `Resource Constraints` (`REQ-NFR-003`..`006`, `REQ-NFR-009`, `3,213 / 3,220` LoC ceiling). |
| `1.0.17` | 2026-11-28 | Lane 3 Author (`ATT-9814`, `--as agent1`) | `ATT-9814` | Routed `onStartCommand()`, `mBanalConnection.onServiceConnected()`, `onSearchingFinished()`, `mMultisportTransitionReceiver`, `onUserSelectedSportTypeChanged()`, `updateActiveSessionDevices()` (newly added remote device post-`mSearching == false`), and `sampleAndWriteToDb()` through `RadarLightController.resolveIsCycling()` & `onActiveSportTypeChanged()` (`TrackerService.java` `3,210 / 3,220` LOC, `-3` net, `REQ-CON-065`, `TST-CON-065.2`). |
| `1.0.18` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Wired session-generation-bound `VehicleDrivingStopTrimCoordinator` (`onSessionStarted`, not-tracking early-stop clear while leaving duplicate `mIsStopping` stops no-op, `ThreadLocal<Integer> mFinalizationSessionGeneration` propagation of captured `stoppingGeneration` into 4-arg `endWorkout()` -> `enqueuePostProcessing`, and generation-scoped `finally` cleanup) so one-tap `"Stop & Trim"` forwards `trimToAnchor` to `WorkoutPostProcessingCoordinator` before HRV/ERTS/export (`TrackerService.java` `3,211 / 3,220` LOC, `REQ-WKO-041`, `TST-WKO-041.2`). |
| `1.0.19` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Delegated live `AUTO`/`MANUAL` pause persistence, `AUTO -> MANUAL` escalation, stop-while-paused closure, and `RESUME_SERVICE_RECREATION` open-row re-attachment/closure to `WorkoutPauseRecorder` (`mDbExecutor`-serialized with O(1) zero-SQLite steady-state ticks, pre-return paused-tick snapshot capture, and `workoutId`-guarded stop reset; `TrackerService.java` `3,218 / 3,220` LOC, `REQ-WKO-042.2`, `TST-WKO-042.2`). |
| `1.0.20` | 2026-11-30 | Lane 3 Author (`ATT-9942`, `--as agent1`) | `ATT-9942` | Hardened `LiveWorkoutSession` (`Double.isFinite` guards, initial altitude bounds, Case A `last` shift, immutable `RunningStats.snapshot()`), `AutoPauseManager` (`@Volatile` state, `AutoPauseState.isPaused()`, lock-free `ToneGenerator` IPC), `TrackerService` RR capture (`!state.isPaused() && !mIsStopping`, single `workoutId` snapshot, `AtomicLong` flush timestamp, stop detach + post-switch re-attach), and `SampleClockSynchronizer` (per-future `IdentityHashMap` lock-free FIFO drainer + `executeSafely`/`executeOrRunInline` across `REQUEST_PAUSE_TRACKING` and all init-gated DB writes; `TrackerService.java` `3,217 / 3,220` LOC, `REQ-STB-034`, `TST-STB-034`). |
| `1.0.21` | 2026-11-30 | Lane 3 Author (`ATT-9944`, `--as agent1`) | `ATT-9944` | Excised dead `handleMissingColumns()`, `hasColumnInCursor()`, `mTrackerHandle`, duplicated Javadoc, and mutable `mDeferHrPhysiologyToPostProcessing` (replaced with explicit 5-arg `finalizeLiveSession` parameter), extracted acyclic `tracker.model` DTOs (`ResumedWorkoutState`, `ExtremaUpdate`, `TrackerBroadcastContracts`, `AltitudeStatsSnapshot`, `LiveWorkoutCardStateStore`), and moved Polar/ERTS request assembly into `WorkoutPostProcessingCoordinator.enqueueFromEndWorkout()` (`TrackerService.java` `3,053 / 3,220` LOC, `REQ-PRO-143`, `TST-PRO-142`). |
