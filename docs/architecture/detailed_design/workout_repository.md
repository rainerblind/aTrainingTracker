# Detailed Design: WorkoutRepository (ASPICE SWE.3)

**Document ID**: `DOC-ARC-DD-WKO`  
**Version**: 1.0.29  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Reviewed (delta since d05af810)  

**Unit**: `WorkoutRepository` (`app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt`, 5,112 LOC)  
**Collaborators**: `WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, `LapsDatabaseManager`, `LapSplitAndMoveCalculator`, `LapRunningDynamics`, `ErtsRunningDynamicsRecomputer`, `ActiveDevicesDbHelper`, `WorkoutDeletionHelper`, `WorkoutDeletionCoordinator`, `WorkoutMutationEvent`, `RaceResultsStore`, `RaceResult`, `WorkoutPauseRepository`, `WorkoutPauseStore`, `WorkoutMmpRepositoryHelper`, `WorkoutMmpBenchmarkQueries`, `WorkoutPowerOutlierQueries`, `PowerOutlierBackfillHelper`, `MultisportLapSamplesRepositoryHelper`, `WorkoutCropExtremaRecomputer`, `VehicleDrivingTrimMath`, `RadarTrafficSummaryCalculator`, `WorkoutRrRepository`, `WorkoutClusterRepository`, `ExportManager`, `StravaUploadDbHelper`, `CropCoordinator`, `WorkoutMultiSourceSampleDiscovery`, `ActivityCarriageTimelineCalculator`, `HrvDurabilityCalculator`, `WorkoutClimbIngestionCoordinator`, `LiveClimbsRepository`, `DatabaseBackfillManager`, `CoroutineSafety`, `tracker.model` (`TrackerBroadcastContracts`, `ResumedWorkoutState`, `ExtremaUpdate`, `StreamIncrement`, `AltitudeStatsSnapshot`, `PostProcessingExportDeferralBridge`, `LiveWorkoutCardStateStore`)  
**SWE.2 Alignment**: `docs/architecture.md` §1, §3.3, §4.1, §4.9, §5.1 (`IF-SWE-02`, `IF-SWE-05`, `IF-SWE-06`, `IF-SWE-07`)  
**Requirement Trace**: `REQ-ARC-009`, `REQ-PRO-114`, `REQ-PRO-129.2`, `REQ-PRO-130.1`, `REQ-DAT-042`, `REQ-DAT-049`, `REQ-DAT-051`, `REQ-DAT-053`, `REQ-DAT-054`, `REQ-EXP-054`, `REQ-FIL-075`, `REQ-MIG-066.2`, `REQ-SET-139`, `REQ-UI-449`, `REQ-UI-450`, `REQ-UI-454`, `REQ-WKO-035`, `REQ-WKO-040`, `REQ-WKO-041`, `REQ-WKO-042`, `REQ-WKO-044`, `REQ-PER-038`, `REQ-PER-045`, `REQ-STB-021.3`, `REQ-STB-021.5`, `REQ-STB-038`, `REQ-STB-039`, `REQ-STB-043`, `REQ-TRK-091`

---

## 1. Composite State Model & Singleton Lifecycle
`WorkoutRepository` is the centralized reactive single source of truth bridging legacy SQLite database managers and Jetpack Compose ViewModels:
1. **Singleton Lifecycle (`INSTANCE`, `getInstance`, `resetForTesting`)**: Double-checked volatile singleton bound to `Application` / `applicationContext`, supporting deterministic test isolation via `@VisibleForTesting fun resetForTesting(...)`.
2. **Reactive Store & Live Events**:
   - `_allWorkouts` / `allWorkouts` (`MutableStateFlow<List<WorkoutData>>` / `StateFlow<List<WorkoutData>>`), `getWorkoutById(id)`, and `getWorkoutDataDirect(workoutId)`.
   - `initialWorkoutLoaded` (`SingleLiveEvent<WorkoutData>`), `deletionProgress` (`MutableLiveData<DeletionProgress>`), `saveFinishedEvent` (`SingleLiveEvent<Pair<Long, Boolean>>`), and bounded `workoutMutationEvents` (`SharedFlow<WorkoutMutationEvent>`, `replay = 0`, `extraBufferCapacity = 64`, `BufferOverflow.DROP_OLDEST`).
3. **Concurrency & Anti-Stale-Load Guards**:
   - `isListLoading` (`AtomicBoolean`): single-flight gate protecting `loadAllWorkouts()`.
   - `deletedDuringLoadIds` (`ConcurrentHashMap.newKeySet<Long>()`): tombstones workouts deleted while `loadAllWorkouts()` is in flight so progressive batch appends never resurrect deleted items.
   - `activeReloadWorkoutIds` & `dirtyReloadWorkoutIds` (`ConcurrentHashMap.newKeySet<Long>()`): coalesces overlapping `refreshWorkout(workoutId)` requests into sequential re-reads.
   - `cropMutex` (`CropCoordinator.mutex`): serializes destructive `cropWorkout(workoutId, startIndex, endIndex)` mutations.

---

## 2. Dynamic State Machine (`stateDiagram-v2`)

```mermaid
stateDiagram-v2
    [*] --> IDLE: getInstance(context) initializes _allWorkouts=[]
    IDLE --> LOADING_LIST: loadAllWorkouts() [isListLoading CAS false->true]
    LOADING_LIST --> LOADING_LIST: deleteWorkout(id) records id in deletedDuringLoadIds
    LOADING_LIST --> IDLE: All summary batches emitted (minus deletedDuringLoadIds) -> isListLoading=false
    IDLE --> REFRESHING_WORKOUT: refreshWorkout(id) [activeReloadWorkoutIds.add(id)]
    REFRESHING_WORKOUT --> REFRESHING_WORKOUT: Concurrent refreshWorkout(id) sets dirtyReloadWorkoutIds
    REFRESHING_WORKOUT --> IDLE: Re-read & _allWorkouts.update complete [dirtyReloadWorkoutIds empty]
    IDLE --> CROPPING: cropWorkout(id, start, end) acquires cropMutex
    CROPPING --> IDLE: Samples/Summaries/Laps updated & refreshWorkout(id) -> cropMutex unlocked
    IDLE --> DELETING: deleteWorkout(id) / deleteWorkoutCascade(id)
    DELETING --> IDLE: Summary/Samples/Laps/Sidecar purged & _allWorkouts filtered
```

---

## 3. Events, Guards & Transitions

| Trigger / Event | Pre-State & Guard | Transition / Side Effect | Target State |
| :--- | :--- | :--- | :--- |
| `loadAllWorkouts()` | `isListLoading.compareAndSet(false, true)` | Clears `deletedDuringLoadIds`, streams summary pages on `Dispatchers.IO`, filters tombstoned IDs, resets `isListLoading=false` in `finally` | `IDLE` |
| `refreshWorkout(workoutId)` | `synchronized(activeReloadWorkoutIds)` | If already active, adds to `dirtyReloadWorkoutIds` and returns; otherwise loops until `dirtyReloadWorkoutIds.remove(workoutId)` is false, updating `_allWorkouts` | `IDLE` |
| `recordLiveSample(...)` | Valid `samplesDb` & `summariesDb` | Runs dual-DB transaction (`samplesDb` + `summariesDb`), proactively provisions missing columns via `samplesManager.ensureColumnsForInsert(...)` before `insertOrThrow()`, retains `handleMissingColumns()` fallback & invalidates table cache on rollback/exception, updates extrema and encoded streams | `IDLE` |
| `cropWorkout(workoutId, startIndex, endIndex)` | `cropMutex.withLock` | Trims 1-Hz samples, adjusts laps/extrema/streams atomically on `Dispatchers.IO`, refreshes in-memory cache | `IDLE` |
| `deleteWorkout(id)` | `isListLoading.get()` check | Records tombstone in `deletedDuringLoadIds` when loading; delegates to `WorkoutDeletionHelper` / `WorkoutDeletionCoordinator` (`deleteWorkoutCascade(id)`), checks primary `summariesManager.deleteWorkout` truthiness (aborting before secondary stores on `false`/error), isolates all 8 secondary store/sidecar cleanups post-primary commit, syncs cluster repo, filters `_allWorkouts`, and emits post-commit `WorkoutMutationEvent.Deleted` (bulk `deleteOldWorkoutsCascade` guards non-empty `deletedIds` & emits single `BulkDeleted`) | `IDLE` |

---

## 4. Interfaces, Threading & Error Handling

### 4.1 Interfaces (`IF-SWE-02`, `IF-SWE-05`, `IF-SWE-06`, `IF-SWE-07`)
| Interface | Direction | Contract / Symbols |
| :--- | :--- | :--- |
| `IF-SWE-02` | ViewModels <-> `WorkoutRepository` | Exposes `allWorkouts`, `getWorkoutById`, `getWorkoutDataDirect`, `initialWorkoutLoaded`, `deletionProgress`, `saveFinishedEvent`, `loadAllWorkouts`, `refreshWorkout`, `cropWorkout`, `deleteWorkout`, `hasWorkoutOnDate`, `raceResultsVersion`, `saveWorkoutWithRaceResult`, `getRaceResultForWorkout`, `loadRaceResultForWorkout`, `upsertRaceResult`, `deleteRaceResultForWorkout`, `getAllRaceResults`, `getHistoricalPowerBenchmarks`, `setWorkoutExcludedFromPrs`, `dismissSoftPowerAnomaly`, `applyHardPowerOutlierIfNotOverridden`, `onHistoricalPowerOutliersExcluded` |
| `IF-SWE-05` | `WorkoutRepository` -> Domain | Invokes `ZoneDistributionCalculator`, `PowerHrDynamicsCalculator`, `ClimbDetector`, `WorkoutClimbIngestionCoordinator` (`extractAndPersistClimbsFromWorkout`, `extractAndPersistClimbsWithoutRefresh`, `backfillHistoricalClimbs`), `WorkoutClusterEngine`, `WorkoutMultiSourceSampleDiscovery` (`discoverNamedSourceColumns`, `discoverMultiSourceOverlayColumns`), `ActivityCarriageTimelineCalculator` (`WorkoutDetailTelemetry.activityCarriageTimeline` pre-decimation 1-Hz cursor coalescing), `HrvDurabilityCalculator` (`WorkoutDetailTelemetry.hrvTelemetryPath` & `WorkoutDetailTelemetry.hrvDurabilityResult` pre-simplification 1-Hz HRV extraction) |
| `IF-SWE-06` | `TrackerService` / Repo -> SQLite | Executes `recordLiveSample`, `handleMissingColumns`, `getResumedWorkoutState`, `markWorkoutFinishedBlocking`, `getLaps`, `deleteWorkoutCascade` against `WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, `LapsDatabaseManager` |
| `IF-SWE-07` | `WorkoutRepository` -> Exporters | Coordinates `ExportManager` and `StravaUploadDbHelper` post-finalization |

### 4.2 Threading & Concurrency Contract
* **`coroutineContext` (`defaultDispatcher + SupervisorJob()`)**: Repository-owned `CoroutineScope` (`job`) with injectable `ioDispatcher` / `defaultDispatcher` (`REQ-STB-038.4`, defaulting to `Dispatchers.IO` / `Dispatchers.Default`) hosting lifecycle-independent background refreshes.
* **`ioDispatcher` (`Dispatchers.IO`)**: Offloads SQLite queries, `loadAllWorkouts()`, `cropWorkout()`, `deleteWorkoutCascade()`, and multi-source overlay decoding (`MAX_OVERLAY_POINTS = 800`, `parseTimestampOffset`, `quoteSqlIdentifier`, `getSamplesTableName`).
* **Receiver Lifecycle & Teardown**: `init` isolates `workoutUpdateReceiver` (`LocalBroadcastManager`) and `exportStatusUpdateReceiver` (`ContextCompat.registerReceiver`) registration independently; `unregisterReceivers()` (invoked by `resetForTesting()`) unregisters both cleanly.
* **Synchronized / Lock-Free Coordination**: `cropMutex` serializes crop transactions; `activeReloadWorkoutIds` / `dirtyReloadWorkoutIds` coalesce concurrent single-workout refreshes; `isListLoading` + `deletedDuringLoadIds` guarantee tombstone consistency.

### 4.3 Error Handling & Fault Recovery
* **Live Schema Self-Healing (`handleMissingColumns`) & Proactive Pre-Insert Cache (`REQ-DAT-054`)**: Invokes `samplesManager.ensureColumnsForInsert()` before `insertOrThrow()` to provision missing columns proactively without `E/SQLiteLog` errors; retains `handleMissingColumns()` as defensive `SQLException` (`no such table`, `no such column`, `has no column named`) fallback and invalidates the table cache whenever `samplesDb` fails to commit or throws `SQLException`.
* **Deletion Tombstone Protection**: Concurrent `deleteWorkout(id)` during `loadAllWorkouts()` records `id` in `deletedDuringLoadIds`, preventing stale in-memory batches from re-introducing deleted workouts.
* **Cancellation Safety & Delegate Persistence Isolation (`REQ-STB-038.4`, `REQ-STB-043.2`–`.3`)**: All coroutine `catch` / `runCatching` blocks route through `util/CoroutineSafety.kt` (`rethrowIfCancellation()`, `runCatchingCancellable`) so `CancellationException` and JVM `Error`s always propagate cleanly; `RaceResultsStore.upsertRaceResult()` updates existing `id > 0L` standalone rows in place on workout linking (atomically pruning orphaned standalone rows on `workout_id` collisions) and returns `-1L` on non-cancellation SQLite exceptions; `WorkoutDeletionCoordinator` isolates every secondary store cleanup independently after primary summary deletion succeeds and returns truthful status.

* **Post-Restore Climbs Backfill Durability (`REQ-MIG-066.2`)**: `triggerHistoricalClimbBackfillIfPending()` and `backfillHistoricalClimbs()` honor `DatabaseBackfillManager.hasPendingClimbsBackfillAfterRestore(application)` even when `PREF_CLIMBS_WORKOUT_BACKFILL_V1` is already `true`, and clear the durable marker (`clearClimbsBackfillAfterRestoreMarker`) + set `PREF_CLIMBS_WORKOUT_BACKFILL_V1 = true` strictly when `!hadFailure` across both query and per-workout climb extraction.

### 4.4 Resource Constraints
* **Memory & Cache Ceilings (`REQ-PRO-130.1`)**: `_allWorkouts` retains encoded polylines/scalars only (lazy track loading, zero eager `LatLng` lists); multi-source overlays decimated to `MAX_OVERLAY_POINTS = 800`; `recentHrvThresholdsCache` capped via `LruCache(64)` (`HRV_THRESHOLD_CACHE_SIZE = 64`); `_workoutMutationEvents` bounded to `replay = 0`, `extraBufferCapacity = 64`, `BufferOverflow.DROP_OLDEST` (`REQ-DAT-049.3`).
* **Unit LoC Ceiling**: `WorkoutRepository.kt` bounded at `5,112 / 5,117` LoC (`RadarTrafficSummaryCalculator.kt` `244 / 480` LoC, `ArchitectureConformanceContractTest`).

---

## 5. Verification & Unit Test Traceability

| Test Class (`app/src/test/...`) | Verified Behavior & Invariants |
| :--- | :--- |
| `WorkoutRepositoryConcurrencyTest`, `WorkoutRepositoryStressTest` | Coalesced `refreshWorkout` (`activeReloadWorkoutIds` / `dirtyReloadWorkoutIds`), `isListLoading` single-flight guard, and `deletedDuringLoadIds` tombstone consistency |
| `WorkoutRepositoryDeleteTest`, `WorkoutDeletionCoordinatorTest`, `WorkoutDeletionCascadeIntegrationTest`, `WorkoutRepositoryCropTest`, `WorkoutCropExtremaRecomputerTest` | Cascade deletion (`deleteWorkoutCascade`, `deleteOldWorkoutsCascade`, `WorkoutDeletionCoordinator`, primary failure guard, isolated secondary cleanup, `WorkoutMutationEvent`), `cropMutex` serialization, pre-commit `WorkoutCropExtremaRecomputer`, `triggerExport` gating, `lapOffset`, `WorkoutRrRepository` tail pruning, and extrema/lap consistency (`TST-WKO-041.3`, `TST-STB-043.3`) |
| `WorkoutRepositoryBoundaryMoveTest`, `WorkoutRepositoryLapSplitTest`, `WorkoutRepositoryLapUpdateTest`, `WorkoutRepositoryLapDeleteTest` | Lap boundary mutations, splits, updates, and deletions |
| `WorkoutRepositoryStreamTest`, `WorkoutRepositoryTelemetryTest`, `WorkoutRepositoryProjectionTest`, `WorkoutRepositoryTimestampFallbackTest`, `ActivityCarriageTimelineCalculatorTest` | Named source column discovery, overlay decimation (`MAX_OVERLAY_POINTS`), projection decoding, `parseTimestampOffset` fallback, and pre-decimation 1-Hz carriage-mode timeline coalescing |
| `WorkoutRepositoryCardioPowerBackfillTest`, `WorkoutRepositoryExportStatusTest`, `WorkoutRepositoryHistoricalZoneTest`, `WorkoutRepositoryHrvConsensusTest`, `WorkoutRepositoryMapMarkerApexTest`, `WorkoutRepositoryMarkerTest`, `WorkoutRepositorySaveClusteringTest`, `WorkoutClimbIngestionTest`, `WorkoutHistoricalClimbBackfillTest`, `WorkoutSummariesRaceResultsMigrationTest`, `RaceResultsStoreTest` | Backfill, export status, zone/HRV consensus, map markers, cluster save integration, batch-deferred historical climb extraction (`WorkoutClimbIngestionCoordinator`), and `RaceResults` v33 migration / `RaceResultsStore` in-place standalone linking & CRUD (`REQ-DAT-051`, `TST-STB-043.2`) |

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-18 | AI Agent (`ATT-8203`) | `ATT-8203` | Initial SWE.3 living detailed design specification for `WorkoutRepository` (`REQ-PRO-129.2`). |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8080`) | `ATT-8080` | Delegated track alias & multi-source sample discovery (`ATT_FUSED`, `ALTITUDE`, `SPEED_mps`, `SLOPE`) to `WorkoutMultiSourceSampleDiscovery` while retaining `WorkoutRepository` companion delegates (`REQ-PER-044.2`). |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8916`, `--as agent1`) | `ATT-8916` | Documented pre-decimation 1-Hz `ACTIVITY_AND_CARRIAGE_MODE` cursor coalescing via `ActivityCarriageTimelineCalculator` and trailing `WorkoutDetailTelemetry.activityCarriageTimeline` field (`REQ-PER-045`). |
| `1.0.3` | 2026-11-19 | AI Agent (`ATT-9018`, `--as agent1`) | `ATT-9018` | Delegated climb DEM validation and `Climbs.db` persistence to `WorkoutClimbIngestionCoordinator` (`climbs/`, keeping `WorkoutRepository` at `4,931` LOC), added `extractAndPersistClimbsWithoutRefresh` for `BulkImportBatchContext` & single-refresh `backfillHistoricalClimbs`, and linked `WorkoutClimbIngestionTest` / `WorkoutHistoricalClimbBackfillTest` (`REQ-STB-021.3`, `REQ-STB-021.5`). |
| `1.0.4` | 2026-11-20 | Lane A Author (`ATT-9154`, `--as agent1`) | `ATT-9154` | Added direct SQLite cursor reader `loadFreshWorkoutForExport(workoutId)`, immediate `rpe`/`feel` in-memory parity in `saveWorkout()`, and atomic `WorkoutPostProcessingCoordinator.deferExportIfPostProcessing(workoutId)` gating (`4,953 / 5,117` LOC, `REQ-TRK-091.2`). |
| `1.0.5` | 2026-11-23 | Lane 1 Author (`ATT-9607`, `--as agent1`) | `ATT-9607` | Extracted `WorkoutDeletionCoordinator` (`repositories/`), added bounded post-commit `workoutMutationEvents` (`SharedFlow<WorkoutMutationEvent>`, `extraBufferCapacity = 64`), synchronous awaited `deleteOldWorkoutsCascade`, `ActiveDevices.db` & `.tmp.salvage` sidecar purge, and `WorkoutDeletionCascadeIntegrationTest` (`4,971 / 5,117` LOC, `REQ-DAT-049`). |
| `1.0.6` | 2026-11-25 | Lane 3 Author (`ATT-9025`, `--as agent1`) | `ATT-9025` | Delegated `RaceResults` companion table CRUD (`getRaceResultForWorkout`, `upsertRaceResult`, `deleteRaceResultForWorkout`, `getAllRaceResults`) to `RaceResultsStore` (`repositories/`) and linked `WorkoutSummariesRaceResultsMigrationTest` (`5,031 / 5,117` LOC, `REQ-DAT-051`). |
| `1.0.7` | 2026-11-25 | Lane 3 Author (`ATT-9026`, `--as agent1`) | `ATT-9026` | Added reactive `raceResultsVersion` (`StateFlow<Long>`), suspend `loadRaceResultForWorkout`, and atomic `saveWorkoutWithRaceResult` (persisting `RaceResults` strictly before FIT export) (`5,060 / 5,117` LOC, `REQ-WKO-040`). |
| `1.0.8` | 2026-11-27 | Lane 2 Author (`ATT-9523`, `--as agent1`) | `ATT-9523` | Removed dangling `REQ-WKO-016` citation (replaced with `REQ-WKO-035`, `REQ-WKO-040`), updated LoC (`5,113 / 5,117`), and added explicit §4.4 `Resource Constraints`. |
| `1.0.9` | 2026-11-27 | Lane 1 Author (`ATT-9789`, `--as agent1`) | `ATT-9789` | Wired `WorkoutClusterRepository.refreshClusters()` post-commit in `assignClusterToWorkout()` and both `createNewClusterFromWorkout()` overloads for reactive cluster cache parity (`5,116 / 5,117` LoC, `REQ-SET-139.1`). |
| `1.0.10` | 2026-11-28 | Lane 3 Author (`ATT-9798`, `--as agent1`) | `ATT-9798` | Added suspend `hasWorkoutOnDate(localDate, zoneId)` (`IF-SWE-02`) delegating local-day UTC-epoch bounds to `WorkoutSummariesDatabaseManager` (`5,115 / 5,117` LoC, `REQ-UI-525.3`). |
| `1.0.11` | 2026-11-28 | Lane 2 Author (`ATT-9817`, `--as agent1`) | `ATT-9817` | Extracted `WorkoutMmpRepositoryHelper` (`ui/aftermath/`) for power-peak backfill & `setWorkoutExcludedFromPrs(workoutId, excluded)` (`WorkoutMutationEvent.Updated`), added window-aware `getHistoricalPowerBenchmarks(window)` preserving 0-arg overload, and propagated `excludeFromPrs` in `saveWorkoutWithRaceResult` (`5,100 / 5,117` LoC, `REQ-DAT-053`). |
| `1.0.12` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Hardened `cropWorkout(workoutId, startIndex, endIndex, triggerExport)` with pre-commit `WorkoutCropExtremaRecomputer` (dynamic all-numeric-sensor scan incl. radar, W'bal, pedal/running dynamics + `CALORIES`, `NP`/`IF`/`TSS`/`MMP`, `CardioPowerDynamics`, and selective stale-sensor clear preserving non-sample-column extrema), `lapOffset = (startLap - 1).coerceAtLeast(0)`, `triggerExport`-gated `invalidateWorkoutExport`/`exportWorkout`, `WorkoutRrRepository` tail pruning, and idempotent climb/cluster refresh (`5,083 / 5,117` LoC, `REQ-WKO-041`). |
| `1.0.13` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Wired `WorkoutPauseRepository.pruneOrClampPausesForCrop(workoutId, retainedStartMs, retainedEndMs, startSample.distanceTotalM)` into `cropWorkout()` to clamp retained pauses, drop `< 1 s` stubs, and shift `distance_m` consistently with `pruneAndShiftSamples()` (`5,092 / 5,117` LoC, `REQ-WKO-042.1`). |
| `1.0.14` | 2026-11-30 | Lane 1 Author (`ATT-9944`, `--as agent1`) | `ATT-9944` | Decoupled `WorkoutRepository` from `com.atrainingtracker.trainingtracker.tracker.*` via acyclic `tracker.model` (`TrackerBroadcastContracts`, `ResumedWorkoutState`, `ExtremaUpdate`, `StreamIncrement`, `AltitudeStatsSnapshot`, `PostProcessingExportDeferralBridge`, `LiveWorkoutCardStateStore`) and moved `LiveWorkoutCardStateStore.Default.onLiveSamplePersisted()` strictly post-transaction (`5,103 / 5,117` LoC, `REQ-PRO-143.4`). |
| `1.0.15` | 2026-12-01 | Lane 2 Author (`ATT-9943`, `--as agent1`) | `ATT-9943` | Extracted `MultisportLapSamplesRepositoryHelper` (`repositories/`) behind `applyMultisportTransitionLapWindows(baseFileName, windows)` (§2.5), bounded `queryLastFiniteAltitude` to `ORDER BY _id DESC LIMIT 300`, populated null-island-filtered `positions` in `getPowerSpeedHrSamples`, and made `updateExtremaValueInMemory` non-wiping on `position == null` (`5,095 / 5,117` LoC, `REQ-WKO-044.1`, `REQ-WKO-044.3`, `REQ-WKO-044.4`). |
| `1.0.16` | 2026-12-01 | Lane 1 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Extended `streamSamples()` to read all 5 Running Dynamics columns & preserve `rawLap >= 0` (preventing 0-based imported FIT lap collisions), added 3 new RD sensors to `calculateAndSaveExtrema()`, and added thin `saveLapWithRunningDynamics(..., runningDynamics: LapRunningDynamics?)` keeping the 8-arg `saveLap()` signature untouched (`5,108 / 5,117` LoC, `REQ-EXP-054.3`, `REQ-EXP-054.4`). |
| `1.0.17` | 2026-12-04 | Lane 3 Author (`ATT-10011`, `--as agent1`) | `ATT-10011` | Added 9-arg `saveLapWithRunningDynamics(workoutId, lapNr, timeStart, lapTime, lapDistance, avgSpeed, name, description, runningDynamics)` (preserving both 8-arg `saveLap()` and 2-arg `saveLapWithRunningDynamics(workoutId, LapData)`) and `syncLapRunningDynamicsFromSamples(workoutId, baseFileName)` delegating to `ErtsRunningDynamicsRecomputer.refreshLapRunningDynamicsFromSamples()` (`5,114 / 5,117` LoC, `REQ-FIL-075.3`). |
| `1.0.18` | 2026-12-06 | Lane 1 Author (`ATT-10154`, `--as agent1`) | `ATT-10154` | Hardened all coroutine catch/`runCatching` sites via shared `util/CoroutineSafety.kt`, injected `ioDispatcher`/`defaultDispatcher` (replacing 42+ hardcoded `Dispatchers.IO`/`Default` calls), isolated `init` receiver registrations + `unregisterReceivers()`, and delegated `cleanupCorruptedWorkoutClimbs`/`deduplicateHistoricalClimbs` bodies to `WorkoutClimbIngestionCoordinator` (`5,038 / 5,117` LoC, `REQ-STB-038.4`). |
| `1.0.19` | 2026-12-06 | Lane 1 Author (`ATT-10153`, `--as agent1`) | `ATT-10153` | Hardened `getCropSamplePoints()` with `WorkoutCropExtremaRecomputer.isValidRetainedCoordinate` Null-Island filtering (`§5.9`), delegated `WorkoutCropExtremaRecomputer.computeRetainedGeoExtrema()` apex calculation to pure `WorkoutClusterEngine.Companion.findApexFromPoints()` (`§2.4`), and switched `cropWorkout()` backup persistence to `org.json.JSONObject` via `serializeCropBackupJson()` (`5,047 / 5,117` LoC, `REQ-STB-039.2`). |
| `1.0.20` | 2026-12-07 | Lane 2 Author (`ATT-10143`, `--as agent1`) | `ATT-10143` | Documented `RaceResultsStore.upsertRaceResult` in-place `id > 0L` standalone-to-workout linking, `workout_id` collision orphan cleanup & cancellation-safe `-1L` error handling, and `WorkoutDeletionCoordinator` truthful primary failure guard + isolated secondary cleanup (`+0 LoC` on `WorkoutRepository.kt` `5,047 / 5,117`, `REQ-STB-043.2`–`.3`, `RaceResultsStoreTest`, `WorkoutDeletionCoordinatorTest`). |
| `1.0.21` | 2026-12-10 | Lane 3 Author (`ATT-10351`, `--as agent1`) | `ATT-10351` | Documented single-pass pre-simplification HRV telemetry extraction (`WorkoutDetailTelemetry.hrvTelemetryPath <= 800` uniform time-domain samples & full-resolution `WorkoutDetailTelemetry.hrvDurabilityResult` via `HrvDurabilityCalculator`, zero allocation on non-HRV workouts) (`5,066 / 5,117` LoC, `REQ-PER-038.1`). |
| `1.0.22` | 2026-12-11 | Lane 1 Author (`ATT-10199`, `--as agent1`) | `ATT-10199` | Wired durable post-restore marker `DatabaseBackfillManager.hasPendingClimbsBackfillAfterRestore()` into `triggerHistoricalClimbBackfillIfPending()` / `backfillHistoricalClimbs()` and guarded `clearClimbsBackfillAfterRestoreMarker()` + `PREF_CLIMBS_WORKOUT_BACKFILL_V1` persistence strictly behind `!hadFailure` (`5,076 / 5,117` LoC, `REQ-MIG-066.2`). |
| `1.0.23` | 2026-12-16 | Lane 1 Author (`ATT-10551`, `--as agent1`) | `ATT-10551` | Delegated `computeRadarTrafficSummaryFromSamples()` to pure-JVM `O(1)` streaming `RadarTrafficSummaryCalculator` (`150 / 480` LoC, shrinking `WorkoutRepository.kt` to `5,021 / 5,117` LoC) for event-based `highThreatPassCount` (`radarApproachSpeedMps >= 15.0 m/s` per `radarVehicleCount` increment with 4-tick clear carry), `0.0..4.0 m` plausible passing clearance bounds, and isolated-spike (`>= 35.0 m/s` with `0.0` boundary neighbors) rejection (`REQ-RAD-005`, `TST-RAD-005.2`, `REQ-PRO-114`). |
| `1.0.24` | 2026-12-16 | Lane 1 Author (`ATT-10226`, `--as agent1`) | `ATT-10226` | Hardened `splitLapAtSample`, `moveLapBoundary`, and `deleteLap` (`5,026 / 5,117` LoC): passed explicit `splitLapNr = splitPoint.lapNr` and `workoutId` to `LapSplitAndMoveCalculator` (preserving shifted custom lap metadata and eliminating `rowId`-as-`workoutId` fallback with conserved boundary intervals) and replaced `removedBoundaryLapNr >= existingLaps.size` with an adjacent-pair existence check supporting non-contiguous lap merges (`REQ-UI-449`, `REQ-UI-450`, `REQ-UI-454`, `REQ-PRO-114`). |
| `1.0.25` | 2026-12-18 | Lane 3 Author (`ATT-10641`, `--as agent1`) | `ATT-10641` | Delegated `dismissSoftPowerAnomaly`, `applyHardPowerOutlierIfNotOverridden`, `onHistoricalPowerOutliersExcluded`, and sequential post-peak outlier backfill to `WorkoutMmpRepositoryHelper` (`5,052 / 5,117` LoC), propagated `powerOutlierState` in `saveWorkoutWithRaceResult`, and wired post-crop Tier 1 hard outlier auto-exclusion in `cropWorkout` (`REQ-DAT-053.7`). |
| `1.0.26` | 2026-12-19 | Lane 3 Author (`ATT-10720`, `--as agent1`) | `ATT-10720` | Wired `samplesManager.ensureColumnsForInsert()` proactively before `insertOrThrow()` in `recordLiveSample()` with rollback/exception cache invalidation and shared `SqliteSchemaUtils` identifier helpers (`5,057 / 5,117` LoC, `REQ-DAT-054`). |
| `1.0.27` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Updated `hasRadarData()` (`5,071 / 5,117` LoC) and `RadarTrafficSummaryCalculator` (`241 / 480` LoC, adding `fromExtrema()`/`RADAR_PRESENCE_COLUMNS`) to recognize finite `0`-overtake radar extrema (`RADAR_VEHICLE_COUNT >= 0.0`, `RADAR_APPROACH_SPEED_mps >= 0.0`) and radar sample columns while omitting non-radar workouts (`REQ-RAD-005.1`, `REQ-RAD-005.2.1`, `TST-RAD-005`). |
| `1.0.28` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Stage 6 Bounce 1/5 heal: tightened `hasRadarData()` (`5,101 / 5,117` LoC) to verify at least one non-`NULL` finite value across all 6 `RADAR_PRESENCE_COLUMNS` (`244 / 480` LoC) via row-1 fast path + `WHERE col IS NOT NULL LIMIT 1` mid-ride fallback, rejecting empty and pre-created all-`NULL` non-radar sample tables. |
| `1.0.29` | 2026-12-25 | Lane 2 Author (`ATT-10915`, `--as agent1`) | `ATT-10915` | Added 3-arg `assignClusterToWorkout(workoutId, clusterId, customWorkoutName)` overload preserving the 2-arg signature and forwarding `customWorkoutName` to `WorkoutClusterEngine.assignClusterToWorkout()` (`<= 5,117` LoC ceiling preserved, `REQ-SET-059.7`). |
