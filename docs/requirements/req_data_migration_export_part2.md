# Living Requirements: Persistence, Migration & Cloud Export (Part 2 of 2)

**Document ID**: `DOC-REQ-MIG-P2`  
**Version**: 1.0.143  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

**Domain**: `data_migration_export_part2`  
**Prefixes**: `DAT`, `EXP`, `MIG`, `RAD`  
**Scope**: Database performance, repository encapsulation, schema migrations, backup/restore hardening, multi-format import/export, raw sensor sidecars, replay harness, and Health Connect/Strava sync (Feature-Structured Q1–Q5 Spec — `ATT-10445`).  
**Total Requirements**: 72

---

## 1. Persistence Architecture, Batch Mapping, Schema Evolution & Deletion Cascades
*Batch workout metadata mapping, SQLite indexing, repository encapsulation, schema registry, race/epic/MMP/photo persistence, and reactive post-delete cache invalidation.*

### REQ-DAT-033: High-Performance Batch Workout Mapping, Non-Blocking Cluster Equipment Resolution & Consolidated Samples DB Telemetry Loading [Verified]
- **Tests**: `TST-DAT-028`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutDataMapper.kt`, `PeriodsRepository.kt`, `WorkoutClustersTabsScreen.kt`, `WorkoutClustersViewModel.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt` (`Dispatchers.IO`, `StateFlow`)
- **Rationale**: Eliminate synchronous per-workout N+1 database queries, read-time SQLite writes, main-thread Compose queries, and redundant samples table scans across workout mapping, period analytics, cluster navigation, and Aftermath loading (`ATT-4003`, `ATT-4707`).
- **Description**:
  - **REQ-DAT-033.1** (*Single-Pass Batch Workout Mapping*): `PeriodsRepository.getWorkoutsForRange()` SHALL resolve all workouts in a single pass via `WorkoutDataMapper.fromSnapshot()` using pre-fetched `BatchMetadata` (`SportType`, `EquipmentDbHelper`, `KnownLocations`, and athlete metrics) without issuing per-workout auxiliary queries.
  - **REQ-DAT-033.2** (*Read-Loop Self-Healing Write Isolation*): Batch cursor mapping (`fromSnapshot`) SHALL evaluate apex and altitude extrema in memory without executing database writes during batch reads, keeping self-healing persistence confined to single-item `fromCursor()` or background migration.
  - **REQ-DAT-033.3** (*Non-Blocking Cluster Equipment Resolution*): `WorkoutClustersViewModel` SHALL precompute sport-to-linked-equipment mappings off the main UI thread so `WorkoutClustersTabsScreen` evaluates cluster equipment filters purely in memory during recomposition.
  - **REQ-DAT-033.4** (*Explicit Quoted Sample Projections*): `WorkoutRepository` telemetry and zone-distribution queries (`getWorkoutTrackPoints`, `loadWorkoutDetailTelemetry`, `getHeartRateZoneDistribution`, `getPowerZoneDistribution`) SHALL project strictly required columns using SQL-quoted identifiers (`"\"...\""`) and consolidate multi-pass table scans without changing mapping symmetry or telemetry values.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-DAT-009` and `REQ-MAP-020` across `WorkoutDataMapper.kt`, `PeriodsRepository.kt`, `WorkoutClustersTabsScreen.kt`, `WorkoutClustersViewModel.kt`, `WorkoutRepository.kt`, and `TrackOnMapAftermathViewModel.kt`.
2. *Preservation of Core Invariants*: Single-item/batch mapping symmetry (Rule 20), cluster filtering accuracy, unquoted cursor `getColumnIndex` lookups, and zone calculations remain preserved.

### REQ-DAT-034: Database Performance Optimization, Missing Index Migrations, Routes N+1 Query Elimination & Synchronized Transactional Clustering Engine [Verified]
- **Tests**: `TST-DAT-029`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `RoutesDatabaseManager.kt`, `WorkoutSummariesDatabaseManager.java`, `LapsDatabaseManager.java`, `WorkoutClusterEngine.kt` (`@Synchronized`)
- **Rationale**: Optimize database query performance and thread safety across routes, workout summaries, laps, and clustering (`ATT-4008`).
- **Description**:
  - **REQ-DAT-034.1** (*Schema Index Migrations*): `RoutesDbHelper` (`DB_VERSION >= 11`), `WorkoutSummariesDbHelper` (`DB_VERSION >= 26`), and `LapsDbHelper` (`DB_VERSION >= 3`) SHALL create `idx_route_points_route_id`, `idx_extrema_workout_sensor_extrema`, `idx_summaries_cluster_id`, `idx_summaries_file_base_name_nocase`, and `idx_laps_workout_id` symmetrically in `onCreate` and `onUpgrade`.
  - **REQ-DAT-034.2** (*Batched Route Summary & Path Loading*): `RoutesDatabaseManager.getAllRouteSummaries()` SHALL query `TABLE_ROUTES` with zero point/waypoint queries while `getAllRoutes()` loads path points and waypoints via batched queries rather than $1 + 2N$ per-route queries.
  - **REQ-DAT-034.3** (*Transactional Cluster History Migration*): `WorkoutClusterEngine.migrateHistory()` SHALL wrap route learning and workout migration in database transactions and cache clusters in memory to avoid per-workout `getAllClusters()` scans.
  - **REQ-DAT-034.4** (*Serialized Cluster Mutations*): `WorkoutClusterEngine` mutation pathways (`migrateHistory`, `learnFromWorkout`, `learnFromRoute`, `assignClusterToWorkout`) SHALL serialize concurrent access across startup migration, imports, and workout finalization while preserving matching math and naming sequences.

### REQ-DAT-035: Nullable Altitude Telemetry, Sea-Level Fidelity (0.0 m), Crop Stream Gap Resilience & Extrema Reconciliation Integrity [Verified]
- **Tests**: `TST-DAT-030`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapModels.kt`, `WorkoutRepository.kt`, `WorkoutDataMapper.kt`, `TrackOnMapScreen.kt`, `ElevationProfile.kt`
- **Rationale**: Decouple absent altitude telemetry (`null`) from valid sea-level elevation (`0.0 m`) to prevent artificial `0.0 m` plunges during cropping, downsampling, and extrema reconciliation (`ATT-4017`, amending `REQ-DAT-009` and `REQ-UI-332`).
- **Description**:
  - **REQ-DAT-035.1** (*Nullable PathPoint Altitude*): `PathPoint.altitude` in `MapModels.kt` SHALL be nullable (`Double? = null`), mapping SQL `NULL` altitudes to `null` rather than `0.0` in `WorkoutRepository` while retaining valid `0.0 m` sea-level rows.
  - **REQ-DAT-035.2** (*Gap-Safe Crop Stream & Extrema Reconciliation*): `WorkoutRepository.cropWorkout` and `WorkoutDataMapper.reconcileAltitudeExtrema` SHALL avoid injecting `0.0` for missing altitude gaps so positive minimum altitudes are preserved while genuine `0.0 m` sea-level workouts still reconcile and render elevation profiles cleanly.

### REQ-DAT-036: SQLite Schema Evolution, `onCreate`/`onUpgrade` Parity & Automated Migration Verification [Verified]
- **Tests**: `TST-DAT-032`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `docs/coding_standards.md` (§2.3), `DatabaseSchemaRegistry.kt`, SQLite migration contract tests
- **Rationale**: Mandate symmetrical `onCreate()` / `onUpgrade()` schema definitions, safe `DEFAULT` constraints on added `NOT NULL` columns, and automated migration tests (`ATT-3534`, refining `REQ-DAT-008`).
- **Description**:
  - **REQ-DAT-036.1** (*Symmetrical `onCreate`/`onUpgrade` Evolution*): Whenever a database `DB_VERSION` increments, `onCreate()` and `onUpgrade()` SHALL produce identical table, column, and index definitions with explicit safe `DEFAULT` values for any added `NOT NULL` columns.
  - **REQ-DAT-036.2** (*Automated Migration Contract Verification*): Every SQLite schema version increment SHALL include an automated migration unit test verifying schema equivalence between fresh `onCreate()` and upgraded `onUpgrade()` databases.

### REQ-DAT-045: Unified `BatchMetadataLoader`, Chunked Export-Status & Strava Batch Queries, and Lossless `fromCursor` Delegation (`ATT-6038`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-041`
- **System Requirement(s)**: Derived (SW-only) — Internal SQLite batch metadata & export-status query optimization and cursor-mapper consolidation without external sensor, REST API, or backup schema changes (refining `REQ-DAT-033` and `REQ-DAT-029.6`)
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `BatchMetadataLoader.kt`, `ExportStatusDatabaseManager.java`, `ExportStatusRepository.kt`, `ExportStatusDataProvider.kt`, `StravaUploadDbHelper.java`, `WorkoutDataMapper.kt`, `WorkoutRepository.kt`, `PeriodsRepository.kt`, `WorkoutClusterRepository.kt` (`WorkoutRepository.kt <= 5,117` LoC)
- **Rationale**: Eliminate `~750–800` per-50-workout batch queries in `WorkoutRepository.loadAllWorkouts`, enforce `<= 999` SQLite bind-arg chunking, remove dead `getExportStatusMap` overloads, and unify `fromCursor` -> `fromSnapshot` mapping (`ATT-6038`).
- **Description**:
  - **REQ-DAT-045.1** (*Chunked Export-Status Batch Queries*): `ExportStatusDatabaseManager.getExportRowsForWorkouts()` SHALL run `healStaleProcessingRows()` at most once per batch call, query `IN (...)` in bind-argument chunks `<= 500`, and be encapsulated through `ExportStatusRepository` and `ExportStatusDataProvider` with both unused `getExportStatusMap` overloads removed.
  - **REQ-DAT-045.2** (*Chunked Strava Batch Query Parity*): `StravaUploadDbHelper.getStravaActivityDataForWorkouts()` SHALL chunk `WHERE file_base_name IN (...)` bind arguments at `<= 500` items while returning identical maps.
  - **REQ-DAT-045.3** (*Shared `BatchMetadataLoader` in `repositories/`*): `BatchMetadataLoader` SHALL populate all `WorkoutDataMapper.BatchMetadata` fields (including single-pass `athleteMetrics` resolution matching `SettingsDataStoreJavaHelper`) for `WorkoutRepository.loadAllWorkouts`, `PeriodsRepository`, and `WorkoutClusterRepository`.
  - **REQ-DAT-045.4** (*Lossless `fromCursor` to `fromSnapshot` Delegation*): `WorkoutDataMapper.fromCursor(Cursor)` SHALL delegate to `readCursorSnapshot(cursor)` and `fromSnapshot(snapshot, singleWorkoutBatch, reconcile = true)` via `BatchMetadataLoader.loadForSingleWorkout(snapshot)`, preserving `REQ-DAT-009` / `REQ-MAP-020` self-healing and `ATT-6170` boundaries.

**Invariants**: SQLite `IN (...)` bind-arg chunks strictly `<= 500`; `try (Cursor ...)` safety; zero `*DatabaseManager`/`Cursor` getters exposed by repositories (`Rule 8.7`); `WorkoutRepository.kt <= 5,117` LoC; `reconcile = true` on `fromCursor`, `reconcile = false` on batch loads.

### REQ-DAT-046: Lossless In-Memory Merge in `WorkoutRepository.loadWorkout` Preserving `exportStatuses` and Transient Cache Fields (`ATT-6170`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-042`
- **System Requirement(s)**: Derived (SW-only) — Internal in-memory repository cache merge in `WorkoutRepository.loadWorkout` without external sensor, REST API, or SQLite schema changes (extending `REQ-DAT-045.4` / `REQ-STB-018.3`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutRepository.kt` (`_allWorkouts.update` CAS, `<= 5,117` LoC)
- **Rationale**: Prevent `WorkoutRepository.loadWorkout(id)` from overwriting cached `exportStatuses` chips and transient polyline/stream/extrema fields when `fromCursor` delegates to `fromSnapshot` (`ATT-6170`).
- **Description**:
  - **REQ-DAT-046.1** (*Initial Event & Radar Enrichment Preservation*): `WorkoutRepository.loadWorkout(id)` SHALL enrich `radarTrafficSummary` when applicable and post the refreshed `WorkoutData` to `_initialWorkoutLoaded` for `EditWorkoutViewModel`.
  - **REQ-DAT-046.2** (*Surgical Merge via `addOrUpdateWorkout`*): `WorkoutRepository.loadWorkout(id)` SHALL update `_allWorkouts` through `addOrUpdateWorkout(workout)` so existing entries retain `exportStatuses` (when empty), `mapPolyline`, `encodedAltitudes`, `encodedDistances`, and `extremaRows` while refreshing persisted fields.
  - **REQ-DAT-046.3** (*Uncached Chronological Insertion*): When `id` is absent from `_allWorkouts`, `addOrUpdateWorkout(workout)` SHALL insert it and sort `_allWorkouts` descending by `headerData.startTimeS`, keeping `fromSnapshot` `exportStatuses = emptyList()`.

### REQ-DAT-047: Consolidated Database Lifecycle, Schema Introspection, Functional DB/View Combinators & Parameterized Stream Summary Calculation (`ATT-6036`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-043`
- **System Requirement(s)**: Derived (SW-only) — Internal persistence lifecycle, SQLite schema helper, functional combinator, and stream-summary consolidation with zero external hardware, BLE/ANT+, Android FGS/HAL, or cloud API changes (preserving `REQ-DAT-023`, `REQ-DAT-043`, `REQ-TRK-051.1`, `REQ-MIG-041.3`).
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `BaseDatabaseManager.kt`, `SqliteSchemaUtils.kt`, `DatabaseExtensions.kt`, `StreamSummaryCalculator.kt`, `TrackingViewsRepository.kt`, all 10 domain SQLite database manager classes (`Dispatchers.IO`, `Dispatchers.Main`, `WorkoutSamplesDatabaseManager.java <= 1,500` LoC)
- **Rationale**: Consolidate duplicated DB open/close DCL boilerplate, `PRAGMA table_info` queries across 23 sites, `TrackingViewsRepository` dispatchers, and stream/bounds/ascent-descent calculators (`ATT-6036`).
- **Description**:
  - **REQ-DAT-047.1** (*Thread-Safe `BaseDatabaseManager<H>`*): All 10 Java `*DatabaseManager` singletons SHALL extend `BaseDatabaseManager<H>` providing thread-safe `getDatabase()`, `closeDatabase()`, `isDatabaseOpen()`, `ATT-289` closed-DB reopen, and `@VisibleForTesting setDatabaseForTesting()`.
  - **REQ-DAT-047.2** (*Centralized `SqliteSchemaUtils`*): All 10 `PRAGMA table_info` callers (23 sites) SHALL delegate column inspection, double-quoted table escaping, and fail-fast vs. lenient `addColumnIfNotExists` to `SqliteSchemaUtils` with deterministic cursor closure and `TrackerService.getTableColumnNames` compatibility preserved.
  - **REQ-DAT-047.3** (*Functional DB & View Combinators*): Kotlin database managers SHALL use `Cursor.mapRows` and `inTransaction` from `DatabaseExtensions`, routing `TrackingViewsRepository`'s 25 mutation methods through `mutateViewConfig` on background I/O followed by main-thread `configUpdateTrigger` updates.
  - **REQ-DAT-047.4** (*Parameterized `StreamSummaryCalculator`*): `StreamSummaryCalculator` SHALL consolidate bounding-box, polyline simplification, stream downsampling/encoding, and `RAW_DELTA` / `MOVING_AVERAGE` ascent-descent calculation across summary, crop, import, live-finalization, ERTS, route, and segment callers with bit-for-bit Golden-Value parity and zero upward `database -> ui` imports.

### REQ-MIG-057: Authoritative `DatabaseSchemaRegistry` Constants, Classpath Parity & Non-Eager `DatabaseConnectionManager` Quiescence (`ATT-8122`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-057`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `DatabaseSchemaRegistry.kt`, `DatabaseConnectionManager.kt`, `MigrationEngine.kt`, `BaseDatabaseManager.kt`, `TrackingSQLiteOpenHelper.kt` (`WorkoutSamplesDatabaseManager.java <= 1,500` LoC)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Replace drifted hardcoded schema versions/filenames in `DatabaseSchemaRegistry` with authoritative helper constants and prevent `DatabaseConnectionManager.getActiveDatabases()` from eagerly opening closed `.db` files (`ATT-8122`, refining `REQ-MIG-041.2` & `.3`).
- **Description**:
  - **REQ-MIG-057.1** (*Constant-Backed `DatabaseSchemaRegistry`*): `DatabaseSchemaRegistry.SUPPORTED_DB_VERSIONS` SHALL reference the authoritative `DB_NAME` and `DB_VERSION` constants of all 22 production `SQLiteOpenHelper` subclasses directly (plus the `"TrackingViews.db"` legacy alias).
  - **REQ-MIG-057.2** (*Classpath Parity Contract*): Automated contract verification SHALL discover all concrete production `SQLiteOpenHelper` subclasses and assert exact filename and `DB_VERSION` parity with `DatabaseSchemaRegistry`.
  - **REQ-MIG-057.3** (*Non-Eager WAL Quiescence*): `DatabaseConnectionManager.getActiveDatabases()` and `quiesceAllDatabases()` SHALL track all 22 managers via weak-referenced `OpenDatabaseTracker` handles, operating strictly on currently open databases without instantiating unopened singletons or creating `.db` files on disk.
  - **REQ-MIG-057.4** (*Unmodified Archive Restore Compatibility*): Valid `.attbackup` archives produced by `BackupManager.createBackup()` SHALL pass `MigrationEngine.validateBackupArchive()` and `performFullRestore()` with zero false version rejections.

### REQ-DAT-048: SQLite Null-Safe Summary Getters, `LIMIT 1`/Single-Pragma Sample Queries, Cursor-Safe/UTC `DevicesDatabaseManager`, `paired = 1` Remote Device Filtering, Route Upgrade/Duplication Hygiene & Locale-Independent Extrema Mapping (`ATT-8128`, refined `ATT-10134`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-044`
- **System Requirement(s)**: `SYSREQ-DEX-005`, `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`, `DevicesDatabaseManager.java`, `LastActiveDateFormatter.kt`, `DeviceDataRepository.kt`, `RoutesDatabaseManager.kt`, `ExtremaData.kt`, `WorkoutDataMapper.kt`, `LiveWorkoutCardStateStore.kt`, `WorkoutRepository.kt` (`WorkoutSamplesDatabaseManager <= 1,500`, `WorkoutSummariesDatabaseManager <= 3,148`, `DevicesDatabaseManager <= 1,671`, `WorkoutRepository <= 5,117`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminate SQL `NULL`-to-`0` coercion, unbounded `START`/`END` sample scans, 10x repeated `PRAGMA table_info` calls, leaked fallback cursors, locale-fragile `lastActive` timestamps, un-filtered `paired = 0` devices, and localized UI string scraping in `isMinRelevant` / `updateExtremaValueInMemory` (`ATT-8128`, `ATT-10134`).
- **Description**:
  - **REQ-DAT-048.1** (*Null-Safe Summary Getters*): `WorkoutSummariesDatabaseManager` nullable getters (`getDouble`, `getInt`, `getLong`, `getExtremaValue`) SHALL check `!cursor.isNull(idx)` and return `null` on SQL `NULL` or null `baseFileName`.
  - **REQ-DAT-048.2** (*`LIMIT 1` Extrema & Single-PRAGMA Crop*): `WorkoutSamplesDatabaseManager.calcExtremaValue` for `START`/`END` SHALL query a single column with `ORDER BY _id ASC|DESC LIMIT 1` while `pruneAndShiftSamples` fetches table columns in a single `SqliteSchemaUtils.getTableColumnNames` call.
  - **REQ-DAT-048.3** (*Cursor-Safe `DevicesDatabaseManager`, UTC `lastActive` & `paired = 1`*): `DevicesDatabaseManager` SHALL close fallback cursors in `getCalibrationFactor`, validate `setInt` keys against `ALLOWED_INT_COLUMNS`, persist UTC ISO-8601 `lastActive` timestamps (with legacy parse compatibility), and filter `DeviceDataRepository.getPairedRemoteDevices()` via `paired = 1`.
  - **REQ-DAT-048.4** (*Route Upgrade Early-Return & Single-Read Duplication*): `RoutesDbHelper.onUpgrade` SHALL return immediately after `onCreate` for `oldVersion < 3` (migrating `v3`/`v4` non-destructively), reusing `route.path` and `route.waypoints` from `getRouteById` in `duplicateRouteAsLocal()`.
  - **REQ-DAT-048.5** (*Numeric `isMinRelevant` & `SensorType`-Keyed Extrema*): `ExtremaDataRow` SHALL carry `sensorType` so `isMinRelevant` evaluates numeric `rawMinVal`/`speedMax` rather than formatted strings and extrema row updates match by `sensorType`.
  - **REQ-DAT-048.6** (*Coalesced Cluster Mutation Reloads*): Cluster assignment mutations (`assignClusterToWorkout`, `unassignClusterFromWorkout`, `createNewClusterFromWorkout`) SHALL perform a single coalesced reload notifying `initialWorkoutLoaded`.

### REQ-DAT-049: Authoritative Workout Deletion Cascade, Post-Commit `WorkoutMutationEvent` Stream & Reactive Analytics/Cache Invalidation (`ATT-9607`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-045`
- **System Requirement(s)**: Derived (SW-only) — Internal multi-store SQLite/sidecar deletion cascade (`WorkoutSummaries.db`, `ActiveDevices.db`, `.salvage` raw sidecars) and post-commit `WorkoutMutationEvent` reactive cache invalidation across ViewModels without external sensor, cloud API, or `.attbackup` schema changes.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutMutationEvent.kt`, `WorkoutDeletionCoordinator.kt`, `WorkoutRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `ActiveDevicesDbHelper.java`, `RawSensorSidecarFiles.kt`, `WorkoutClusterRepository.kt`, `AthleteProfileViewModel.kt`, `TrackingViewModel.kt`, `EquipmentViewModel.kt`, `SportTypeViewModel.kt`, `SportingJourneyViewModel.kt` (`@JvmOverloads`, `SharedFlow`, `WorkoutRepository <= 4,973`, `TrackingViewModel <= 1,500`, `WorkoutSummariesDatabaseManager <= 3,148`, `WorkoutClusterEngine <= 1,635`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Ensure single and bulk workout deletions purge all 7 relational stores and `.salvage` sidecars transactionally and emit post-commit mutation events so Activity-scoped analytics caches recalculate even when `_allWorkouts` is unhydrated (`ATT-9607`).
- **Description**:
  - **REQ-DAT-049.1** (*Transactional Multi-Store Deletion Cascade*): `WorkoutDeletionCoordinator` SHALL load an authoritative pre-delete snapshot (`getWorkoutDataDirect`), purge all 7 workout stores (wrapping `WorkoutSummariesDatabaseManager.deleteWorkout` in a transaction, removing `ActiveDevicesDbHelper` rows, and deleting `.salvage` sidecars via `RawSensorSidecarFiles`), cancel WorkManager tasks, evict caches, and update `_allWorkouts`.
  - **REQ-DAT-049.2** (*Synchronous Awaited Bulk Deletion*): `WorkoutRepository.deleteOldWorkoutsCascade` SHALL await each matching workout deletion synchronously in order, report progress, batch-update `_allWorkouts`, and emit at most one `WorkoutMutationEvent.BulkDeleted` post-commit before triggering resync.
  - **REQ-DAT-049.3** (*Post-Commit `WorkoutMutationEvent` Stream & Cluster Sync*): `WorkoutRepository` SHALL emit `Deleted`, `BulkDeleted`, and `Finalized` events strictly post-commit (never on 1-Hz unfinished live ticks) and update cluster counts and `_clusterStats` in place using the pre-delete snapshot.
  - **REQ-DAT-049.4** (*Reactive Analytics & Cache Refresh*): `AthleteProfileViewModel`, `TrackingViewModel`, `EquipmentViewModel`, `SportTypeViewModel`, and `SportingJourneyViewModel` SHALL subscribe to `workoutMutationEvents` to refresh PMC, Cardio-Power trends, HRV load overlays, power benchmarks, and summary counts immediately without restart.

### REQ-DAT-050: Epic Workout Classification Flag with SQLite Schema v32 Persistence & Lossless Garmin FIT 2.0 Developer Field Round-Trip (`ATT-9021`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-050`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `WorkoutData.kt`, `WorkoutExportHeader.kt`, `WorkoutDataMapper.kt`, `WorkoutRepository.kt`, `EditWorkoutViewModel.kt`, `FitFileWriter.kt`, `ParsedWorkoutData.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Persist an independent `Epic` workout classification flag in `WorkoutSummaries.db` v32 and Garmin FIT 2.0 Developer Field `8` (`is_epic`) across export, import, and backups (`ATT-9021`).
- **Description**:
  - **REQ-DAT-050.1** (*Schema v32 `epic` Column & Parity*): `WorkoutSummariesDbHelper` (`DB_VERSION >= 32`) SHALL define `epic int DEFAULT 0` symmetrically in `onCreate` and `onUpgrade` and persist `EPIC` in `updateWorkoutData()`.
  - **REQ-DAT-050.2** (*Symmetric Domain, Mapper & Edit State*): `WorkoutData`, `WorkoutExportHeader`, `WorkoutDataMapper`, `WorkoutRepository`, and `EditWorkoutViewModel.updateIsEpic()` SHALL map and preserve `epic` independently of `commute`/`trainer`/`race`.
  - **REQ-DAT-050.3** (*Garmin FIT `is_epic` Developer Field Round-Trip*): `FitFileWriter` SHALL emit `SessionMesg` developer field `8` (`is_epic`) under `APP_METADATA_DEVELOPER_DATA_ID` for decoding and persistence by `FitWorkoutParser` and `LegacyImportEngine` while defaulting absent/third-party fields to `false`.

### REQ-DAT-051: Official Race Results Companion Table (`RaceResults`), Repository CRUD & Backup/FIT 2.0 Persistence (`ATT-9025`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-051`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RaceResultsSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `RaceResult.kt`, `RaceResultsStore.kt`, `WorkoutRepository.kt`, `ImportEngine.kt`, `FitRaceResultCodec.kt`, `FitFileWriter.kt`, `ParsedWorkoutData.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Store official race distances, chip/gun times, placements, age groups, bibs, and results URLs in a normalized `RaceResults` companion table (`DB_VERSION = 33`) with FIT 2.0 developer fields `9..19` and backup/merge support (`ATT-9025`).
- **Description**:
  - **REQ-DAT-051.1** (*SQLite v33 `RaceResults` Table & Cascade Delete*): `WorkoutSummariesDbHelper` (`DB_VERSION >= 33`) SHALL define table `"RaceResults"` and `idx_race_results_date` identically in `onCreate` and `onUpgrade` while `deleteWorkout` transactionally deletes linked `RaceResults` rows and preserves standalone (`workout_id IS NULL`) rows.
  - **REQ-DAT-051.2** (*Encapsulated `RaceResult` CRUD*): `RaceResultsStore` and `WorkoutRepository` SHALL expose `getRaceResultForWorkout`, `upsertRaceResult`, `deleteRaceResultForWorkout`, and `getAllRaceResults` with nullable optional fields stored as SQL `NULL` and zero exposed database handles.
  - **REQ-DAT-051.3** (*`.attbackup` Incremental Merge*): `ImportEngine` SHALL merge linked `RaceResults` rows remapping `workout_id` and `sportId`.
  - **REQ-DAT-051.4** (*Garmin FIT Developer Fields `9..19` Round-Trip*): `FitRaceResultCodec` / `FitFileWriter` SHALL emit non-null `SessionMesg` developer fields `9..19` under `APP_METADATA_DEVELOPER_DATA_ID` for `FitWorkoutParser` / `LegacyImportEngine` decoding without altering fields `0..8` or third-party FIT parsing.

### REQ-DAT-052: Historical MMP PR Benchmarks Persistence (`POWER_PEAK_5S/1M/5M/20M`), Spike Rejection & Idempotent Background Backfill (`ATT-9720`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-052`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PowerPhysiologyCalculator.kt`, `WorkoutExportHeader.kt`, `PostWorkoutFinalizer.kt`, `LegacyImportEngine.kt`, `DatabaseBackfillManager.kt`, `SettingsDataStore.kt`, `MigrationEngine.kt`, `ImportEngine.kt`, `WorkoutRepository.kt`, `MainActivityWithNavigation.kt`, `WorkoutSummariesDatabaseManager.java`, `TrackingViewModel.kt`, `WorkoutMmpBenchmarkQueries.kt`, `AthleteMmpBenchmarkQueries.kt`, `WorkoutTimestampParser.kt`, `WorkoutCropExtremaRecomputer.kt`, `WorkoutSensorMergeEngine.kt`, `AthleteProfileViewModel.kt` (`AtomicBoolean`, `Dispatchers.IO`, `booleanPreferencesKey`, `TrackingViewModel.kt <= 1,500` LoC)
- **Rationale**: Populate missing historical `POWER_PEAK_5S/1M/5M/20M` extrema across live finalization, imports, and one-time background backfill while rejecting corrupted power spikes (`ATT-9720`, `ATT-9911`).
- **Description**:
  - **REQ-DAT-052.1** (*Gap-Safe Full-Window MMP Peak Extractor*): `PowerPhysiologyCalculator.computeMmpPeakPowers()` SHALL reject samples outside `[0.0, 2500.0]` W without collapsing time slots, split contiguous segments at `dt > 15 s` gaps, and compute exact full-window `5 s`, `1 m`, `5 m`, and `20 m` peak powers in $O(N)$ time.
  - **REQ-DAT-052.2** (*Live Finalization & Import Peak Persistence*): `PostWorkoutFinalizer` and `LegacyImportEngine.recalculateStats()` SHALL compute `computeMmpPeakPowers`, persist `ExtremaType.MAX` benchmarks and `AccumulatedSensors`, and notify historical benchmark listeners when peaks are stored.
  - **REQ-DAT-052.3** (*Idempotent Batched Background Backfill & Restore Re-Trigger*): `DatabaseBackfillManager` SHALL scan unpopulated power workouts in crash-safe batches off the main UI thread (triggered on startup, `.attbackup` restore, and incremental merge), upserting missing `POWER_PEAK_*` `MAX` rows without overwriting pre-existing peaks, and notifying `TrackingViewModel` and `AthleteProfileViewModel`.
  - **REQ-DAT-052.4** (*Outlier Guard & On-Read Self-Healing*): `WorkoutSummariesDatabaseManager`, `WorkoutMmpBenchmarkQueries`, and `AthleteMmpBenchmarkQueries` SHALL filter `CAST(value AS REAL) > 0` below duration ceilings, fill partial/empty `persistedPeaks` on snapshot reads, and normalize timestamp parsing via `WorkoutTimestampParser`.

### REQ-DAT-053: MMP PR Benchmark Protection — Duration-Aware Physiological Ceilings, Workout-Level Outlier Detection, Per-Workout Exclude-from-PRs Override & Rolling Reference Windows (`ATT-9817`, `ATT-10641`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-053`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PowerPhysiologyCalculator.kt`, `PowerOutlierClassifier.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutSummariesSchemaAndAltitudeHelper.kt`, `WorkoutMmpBenchmarkQueries.kt`, `WorkoutPowerOutlierQueries.kt`, `PowerOutlierBackfillHelper.kt`, `DatabaseBackfillManager.kt`, `AthleteMmpBenchmarkQueries.kt`, `PostWorkoutFinalizer.kt`, `LegacyImportEngine.kt`, `WorkoutSensorMergeEngine.kt`, `WorkoutCropExtremaRecomputer.kt`, `MigrationEngine.kt`, `ImportEngine.kt`, `WorkoutData.kt`, `WorkoutDataMapper.kt`, `WorkoutMmpRepositoryHelper.kt`, `WorkoutRepository.kt`, `SettingsDataStore.kt`, `MmpSensorFilterHelper.kt`, `TrackingViewModel.kt`, `LiveMmpCurveChart.kt`, `SensorGridScreen.kt`, `TrackingTabGridContent.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`, `PowerOutlierBanner.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummariesTabbedScreen.kt`, `PeriodMapScreen.kt`, `RacesAndEpicsScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClustersScreen.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`
- **Localization Parity**: `9/9` locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) in `strings_workout_details.xml` & `strings_cockpit.xml`
- **Rationale**: Exclude sustained legacy power-glitch and miscalibrated (e.g. 2x/10x) rides from personal-best reference curves via duration-dependent ceilings, two-tier workout-level outlier classification (cascading hard ceilings + EF bounds + personal-baseline soft anomaly suggestions), persistent user-override flags, idempotent historical backfill, and configurable rolling PR reference windows without mutating raw power streams (`ATT-9817`, `ATT-10641`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-DAT-053` (`docs/requirements/req_data_migration_export_part2.md`), extending `REQ-DAT-053.1`–`.4` with `REQ-DAT-053.5`–`.8`.
  2. *Historical Origin & Commit Trace*: `ATT-9817` (`145038ff`) introduced per-duration ceilings (`2500/1200/700/600 W`), SQLite v34 `excludeFromPrs`, manual toggle UI, and rolling PR windows.
  3. *Root Reason for Existing Formulation*: Prevent implausible individual duration peaks from polluting MMP PR curves while allowing non-destructive manual exclusion.
  4. *Preservation of Core Invariants*: All `REQ-DAT-053.1`–`.4` per-duration ceilings, `COALESCE(excludeFromPrs, 0) = 0` queries, rolling reference windows, and non-destructive raw stream invariants remain unchanged while adding workout-level cascading taint, user-override persistence, backfill, and detail banners.
- **Description**:
  - **REQ-DAT-053.1** (*Duration-Aware Physiological PR Ceilings*): `PowerPhysiologyCalculator` (`5s <= 2,500 W`, `1m <= 1,200 W`, `5m <= 700 W`, `20m <= 600 W`), SQLite benchmark queries, and `LiveMmpCurveData` / `WorkoutMmpCurveMath` breakthrough checks SHALL reject power values exceeding per-duration physiological ceilings without shadowing valid lower PRs.
  - **REQ-DAT-053.2** (*SQLite v34 `excludeFromPrs` Persistence & Query Filtering*): `WorkoutSummariesDbHelper` (`DB_VERSION >= 34`) SHALL persist `excludeFromPrs int DEFAULT 0` symmetrically across `onCreate`, `onUpgrade`, `WorkoutData`, and `WorkoutDataMapper`, filtering historical PR/density queries to rows where `COALESCE(excludeFromPrs, 0) = 0`.
  - **REQ-DAT-053.3** (*Per-Workout Exclude-from-PRs UI & Reactive Refresh*): Athletes SHALL toggle `excludeFromPrs` from `WorkoutMmpCurveCard` (without resetting scroll/pager state) and `EditWorkoutScreen`, rendering a visibility-off indicator and suppressing PR badges while triggering `WorkoutMutationEvent.Finalized` updates in `TrackingViewModel` and `AthleteProfileViewModel`.
  - **REQ-DAT-053.4** (*Configurable Rolling Time-Window PR Reference*): `SettingsDataStore` (`MmpPrReferenceWindow`: `LAST_42_DAYS`, `LAST_90_DAYS`, `LAST_12_MONTHS`, `ALL_TIME`), `SensorGridScreen`, `LiveMmpCurveChart`, and `WorkoutMmpCurveCard` SHALL allow selecting and displaying window-filtered PR benchmarks across all 9 locales without inline emojis or mid-word wrapping.
  - **REQ-DAT-053.5** (*Tier 1 Hard Physiological Outlier Classification & Cascading Taint*): `PowerOutlierClassifier` SHALL classify a workout as a hard physiological outlier without mutating raw power samples whenever any sustained peak exceeds absolute ceilings (`1m > 1,200 W`, `5m > 700 W`, `20m > 600 W`, or plausible average power `> 600 W` over active duration `>= 600 s`), raw power contamination reaches both `>= 5` samples and `> 0.5%` of non-zero samples above `2,500 W`, or Efficiency Factor (`NP` or average power divided by average HR) exceeds `5.0 W/bpm` over active duration `>= 600 s` with average HR `>= 100 bpm`, while keeping elite athlete profiles and isolated spikes (`< 5` samples or `<= 0.5%` above `2,500 W`) untainted.
  - **REQ-DAT-053.6** (*Tier 2 Personal-Baseline Soft Power Anomaly Detection*): For non-excluded workouts passing Tier 1 with active duration `>= 600 s`, average HR `>= 100 bpm`, and no prior user override or dismissal, the system SHALL flag a non-destructive soft anomaly suggestion without auto-excluding the workout when at least `5` other non-excluded qualifying power workouts exist and the workout's Efficiency Factor exceeds `2.2` times the athlete's historical median Efficiency Factor.
  - **REQ-DAT-053.7** (*SQLite v39 Override Persistence, Ingestion Auto-Exclusion & Idempotent Historical Backfill*): `WorkoutSummariesDbHelper` (`DB_VERSION >= 39`), workout ingestion/finalization/recomputation pipelines, and the idempotent background outlier backfill SHALL persist per-workout outlier and explicit user-override states symmetrically across schema creation, upgrade, and cursor mapping, auto-excluding Tier 1 hard outliers (`excludeFromPrs = 1`, excluding all durations including `5s` from PR/MMP benchmarks) and refreshing PR caches while preserving explicit user re-inclusion overrides across subsequent backfill runs and unrelated metadata edits.
  - **REQ-DAT-053.8** (*Workout Detail Outlier Banners & 9-Locale Parity*): The workout detail view across all host screens SHALL present a calm warning banner with a one-tap `"Include anyway"` action for auto-excluded Tier 1 workouts (setting `excludeFromPrs = false` and recording an explicit user override) and a dismissible suggestion banner with `"Exclude from PRs"` and `"Dismiss"` actions for Tier 2 soft anomalies, localized across all 9 supported application locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) without inline decorative emojis or mid-word wrapping.

### REQ-DAT-038: Workout Photo Storage, Symmetrical SQLite Schema v27, and EXIF/Trackpoint Interpolation [Verified]
- **Tests**: `TST-DAT-034`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `DatabaseSchemaRegistry.kt`, `WorkoutPhotoManager.kt`, `WorkoutDeletionHelper.java`
- **Rationale**: Persist workout photo metadata in SQLite (`DB_VERSION = 27`) while storing image binaries in app-private storage with EXIF/trackpoint coordinate interpolation and cascade cleanup (`ATT-43`).
- **Description**:
  - **REQ-DAT-038.1** (*Symmetrical Schema v27 `workout_photos` Table*): `WorkoutSummariesDbHelper` (`DB_VERSION >= 27`) SHALL define `workout_photos` and `idx_workout_photos_workout_id` identically in `onCreate` and `onUpgrade` while referencing `DB_VERSION` in `DatabaseSchemaRegistry`.
  - **REQ-DAT-038.2** (*EXIF & Trackpoint Coordinate Interpolation*): `WorkoutPhotoManager` SHALL extract EXIF timestamps and coordinates for attached photos and interpolate missing GPS coordinates from `WorkoutSamples.db` when `taken_at_ms` falls within workout bounds.
  - **REQ-DAT-038.3** (*Cascading Photo Deletion*): Deleting a photo or deleting a workout SHALL remove corresponding `workout_photos` rows and delete stored image files under `filesDir/workout_photos/<workout_id>/`.

### REQ-DAT-054: Proactive In-Memory WorkoutSamples Table Column Cache & Pre-Insert DDL Provisioning (`ATT-10720`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-054`
- **System Requirement(s)**: Derived (SW-only) — Internal per-table SQLite column-set caching and proactive pre-insert `ALTER TABLE ADD COLUMN` provisioning in `WorkoutSamplesDatabaseManager` / `WorkoutRepository`, refining `REQ-TRK-051.1` and `REQ-DAT-047.2` with zero external hardware, BLE/ANT+, Android FGS/HAL, or cloud API changes.
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSamplesDatabaseManager.java`, `WorkoutSamplesColumnCache.kt`, `WorkoutRepository.kt`, `SqliteSchemaUtils.kt`, `MultisportLapSamplesRepositoryHelper.kt` (`WorkoutSamplesDatabaseManager.java <= 1,500`, `WorkoutRepository.kt <= 5,117`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates repeated `E/SQLiteLog` missing-column errors, failed native `SQLiteException` insert compiles, and lock contention (`Long db operation`) on the 1-Hz workout recording hot path when fused or device-qualified sensor columns appear dynamically (`ATT-10720`).
- **Description**:
  - **REQ-DAT-054.1** (*Eager Initialization & Lazy Crash-Recovery Hydration*): For every workout sample table, the sample-persistence cache SHALL initialize known columns upon table creation and lazily hydrate existing column metadata via `PRAGMA table_info` on the first post-recovery write when uncached, without caching empty results for non-existent tables.
  - **REQ-DAT-054.2** (*Proactive Pre-Insert Column Provisioning*): Before inserting a 1-Hz workout sample row, the persistence layer SHALL diff incoming unquoted column identifiers case-insensitively against the cached column set and provision any missing columns via double-quoted `ALTER TABLE ADD COLUMN` statements before executing the single insert.
  - **REQ-DAT-054.3** (*Defensive Fallback & Transactional Cache Invalidation*): The persistence layer SHALL retain the reactive missing-column and missing-table recovery fallback and invalidate or re-synchronize the affected table cache entry whenever a sample transaction fails to commit or encounters a schema exception.
  - **REQ-DAT-054.4** (*Thread-Safe Lifecycle & Deletion Cleanup*): The per-table column cache SHALL enforce thread-safe access across concurrent executors and evict or synchronize cached entries upon table drop, workout deletion, database closure, and out-of-band lap/kinematics column additions.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-TRK-051.1` (`req_tracking_cockpit_part1.md`, `ATT-4968`) and `REQ-DAT-047.2` (`SqliteSchemaUtils`, `ATT-6036`), preserving `REQ-TRK-029.1`/`.2` (`ATT-3985`) and `REQ-TRK-026.4` (`ATT-3980`).
  2. *Historical Origin & Commit Trace*: `ATT-4968` introduced `PRAGMA table_info` discovery in `handleMissingColumns()` to bypass `SQLiteConnection.mPreparedStatementCache` staleness on Android `<= 14`; `ATT-7909` / `ATT-9944` relocated `handleMissingColumns()` to `WorkoutRepository` without proactive pre-insert caching.
  3. *Root Reason for Existing Formulation*: Reactive `PRAGMA table_info` recovery prevented duplicate-column crashes and self-healed missing tables after process death, but catching `SQLiteException` per newly observed sensor column generated noisy `E/SQLiteLog` errors and wasted SQLite compiles.
  4. *Preservation of Core Invariants*: Preserves `PRAGMA table_info` truth source, double-quoted `"..."` / `""` identifier escaping, case-insensitive column matching, missing-table self-healing (`createNewTable`), decoupled `WorkoutSummaries` commits (`REQ-TRK-051.2`), and existing `IF-SWE-06` signatures.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a newly started or crash-recovered workout session where dynamic sensor columns (such as `ALTITUDE_att_fused`, `PACE_spm (endurance rear)`, or `RADAR_CLOSEST_DISTANCE_m (RearVue8)`) appear mid-workout, *When* 1-Hz sample rows are persisted, *Then* missing columns are provisioned via `ALTER TABLE ADD COLUMN` before `INSERT` with zero missing-column `SQLiteException` throws, zero duplicate-column errors, and clean cache eviction on table deletion or database closure.
- **Invariants**: Preserves `PRAGMA table_info` schema truth, SQL double-quote identifier escaping, case-insensitive column lookups, missing-table self-healing, decoupled `WorkoutSummaries` transactions (`REQ-TRK-051.2`), `WorkoutSamplesDatabaseManager.java <= 1,500` LoC, `WorkoutRepository.kt <= 5,117` LoC, and zero UI string changes.

### REQ-DAT-055: Database Layer Isolation, Repository Encapsulation, Monolith Decomposition & Persistence DTO Integrity (`ATT-10139`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-055`
- **System Requirement(s)**: Derived (SW-only) — Internal persistence-layer dependency inversion, repository relocation, monolith decomposition, baseline remediation, and DTO/reconstructor hardening across `trainingtracker/database/` and `banalservice/database/`, refining `REQ-PRO-050.5`, `REQ-PRO-130.3`, `REQ-PRO-129.2`, `REQ-DAT-042`, `REQ-SET-068`, `REQ-PER-030.4`, `REQ-PER-034.1`, `REQ-PER-034.2`, and `REQ-UI-391.2` with zero external hardware, BLE/ANT+, Android FGS/HAL, or cloud API changes.
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `DetailedDesignParityContractTest.kt`, `repositories/WorkoutClusterRepository.kt`, `repositories/HrvReadinessRepository.kt`, `repositories/WorkoutDeletionHelper.java`, `repositories/KnownLocationsGeometryMath.kt`, `physiology/HrvDurabilityCalculator.kt`, `database/WorkoutSummariesDatabaseManager.java` (`<= 2,200` LoC, removed from `MAX_MONOLITH_FILE_LOC_BASELINE`), `database/TrackingViewsDatabaseManager.java` (`<= 1,480` LoC), `database/WorkoutClusterEngine.kt` (`<= 1,100` LoC), `database/ErtsPostWorkoutRecomputer.kt` (`<= 950` LoC), `database/WorkoutSamplesDatabaseManager.java` (`<= 1,200` LoC), `database/ExtremaType.java`, `database/WorkoutAutoNamingHelper.kt`, `banalservice/sensor/formater/DistanceFormatter.kt`, `database/WorkoutClusterStats.kt`, `ui/clusters/WorkoutClusterRecencyFormatter.kt`, `database/hrv/HrvReadinessCalculator.kt`, `database/AthleteMetricsDatabaseManager.kt`, `database/hrv/WorkoutRrRepository.kt`, `database/hrv/RrBeatTimestampReconstructor.kt`, `database/EquipmentDbHelper.java`, `database/EquipmentReconciliationHelper.kt`, `banalservice/database/SportTypeDatabaseManager.java`, `app/pmd-baseline.xml`, `app/detekt-baseline.xml`, `docs/architecture.md`, `docs/architecture/interfaces.md`, `docs/architecture/detailed_design/persistence_managers.md`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates upward dependency inversions (`18` files in `trainingtracker/database/` plus `1` in `banalservice/database/`) identified by dual-vendor database architecture reviews (`ATT-10093`, `ATT-10317`), enforces a fail-closed persistence layering guard, retires raw cursor backdoors (`§2.5`), decouples persistence DTOs from Android UI/Application singletons, decomposes oversized persistence monoliths, burns down static-analysis debt, and closes cursor-mapping, coroutine-dispatcher, and RR-dropout edge defects (`ATT-10139`).
- **Description**:
  - **REQ-DAT-055.1** (*Zero Upward Persistence Dependencies & Automated Layer Guard*): Persistence modules under the database layer SHALL contain zero imports or fully-qualified references to presentation UI, repository, exporter, or cloud packages, enforced deterministically by automated architecture conformance verification.
  - **REQ-DAT-055.2** (*Repository Layer Relocation*): Domain repository coordinators SHALL reside in the repository layer outside the database package.
  - **REQ-DAT-055.3** (*Encapsulated Summary Queries & External Handle Ratchet*): Workout summary queries SHALL encapsulate cursor lifecycles internally without exposing raw cursor handles to external callers while ratcheting down external direct database-handle invocations.
  - **REQ-DAT-055.4** (*UI-Decoupled Persistence Models & Canonical Formatting*): Persistence enumerations, naming helpers, cluster statistics models, and readiness calculators SHALL remain decoupled from global Android application singletons, hardcoded English UI strings, and duplicate unit-conversion logic while computing relative cluster recency by calendar days.
  - **REQ-DAT-055.5** (*Persistence Monolith Decomposition, Dead Code Removal & Baseline Burn-Down*): Oversized persistence managers and post-workout recomputers SHALL be decomposed into cohesive single-responsibility collaborators with unused legacy schema constants, deprecated altitude sanitization routines, and database-layer static-analysis baseline violations removed.
  - **REQ-DAT-055.6** (*Symmetric Unknown-Enum Cursor Mapping*): Single-row and batch cursor mappers for athlete metrics and zone snapshots SHALL handle unrecognized persisted enum tokens identically without silently substituting default enum values.
  - **REQ-DAT-055.7** (*Injectable Workout RR Dispatcher & Narrowed Context Resolution*): Workout RR repository suspend operations SHALL execute on an injectable coroutine dispatcher while narrowing singleton context-resolution error handling away from broad `Throwable` catches.
  - **REQ-DAT-055.8** (*Overflow-Safe Wall-Clock RR Dropout Gap Estimation*): Beat timestamp reconstruction SHALL estimate wall-clock dropout gaps via the last normal RR interval when an arriving interval is non-positive while clamping gap beat counts within signed 32-bit integer bounds.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-050.5` / `REQ-PRO-130.3` (`ArchitectureConformanceContractTest.kt`), `REQ-PRO-129.2` (`MAX_MONOLITH_FILE_LOC_BASELINE`), `REQ-DAT-042` (`§2.5` repository encapsulation), `REQ-SET-068` (`WorkoutClusterStats`), `REQ-PER-030.4` (`HrvReadinessCalculator`), `REQ-PER-034.1`/`.2` (`WorkoutRrRepository`, `RrBeatTimestampReconstructor`), and `REQ-UI-391.2` (`AthleteMetricsDatabaseManager`).
  2. *Historical Origin & Commit Trace*: `ATT-6734` (`fd1c481e`) & `ATT-8202` (`REQ-PRO-130.3`) established a ratcheting `.ui.*` import allowlist for `database/`; `ATT-6698` (`REQ-DAT-042`) encapsulated Phase B repositories; `ATT-10093` & `ATT-10317` (`bc1b5d48`) documented upward inversion regression (`11 -> 18` files), `4` remaining `@CursorProvider` methods, `5` monoliths `> 1,400` LoC, `8` PMD / `471` Detekt baseline entries, and 3 minor DTO/reconstructor defects.
  3. *Root Reason for Existing Formulation*: Legacy allowlists prevented breaking CI while DTOs (`WorkoutData`, `ViewSize`, `PathPoint`, `StravaActivityPhoto`) and repositories (`WorkoutClusterRepository`, `HrvReadinessRepository`) still resided across inverted packages; `CREATE_*_V*` constants stayed in production because migration tests referenced them directly.
  4. *Preservation of Core Invariants*: Preserves all 15 SQLite database schemas (`0` `DB_VERSION` bumps), `onCreate == onUpgrade` parity, `DatabaseSchemaRegistry` parity, `TryWithResourcesCursorAuditTest` cursor safety, `IF-SWE-05`/`IF-SWE-06`/`IF-SWE-08` reflection contracts, pure-JVM HRV/physiology DSP isolation (`ATT-10844`), and zero localization string edits.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `trainingtracker/database/` and `banalservice/database/`, *When* `ArchitectureConformanceContractTest` executes against the live tree and negative tripwire inputs for `.ui.*`, `.repositories.*`, `.exporter.*`, `.cloud.*`, and FQCN references, *Then* `0` upward dependencies exist in production database packages and every negative tripwire fails deterministically.
  • *Given* relocated `WorkoutClusterRepository` and `HrvReadinessRepository` plus refactored `WorkoutSummariesDatabaseManager`, *When* targeted repository, database, and contract suites execute, *Then* `0` `@CursorProvider` methods remain in `trainingtracker/database/`, `WorkoutSummariesDatabaseManager.java` is removed from `MAX_MONOLITH_FILE_LOC_BASELINE`, external UI->DB and direct `.getDatabase()` baselines strictly decrease, and all `8` PMD plus burned-down Detekt `database/` entries are pruned cleanly.
  • *Given* decoupled `ExtremaType`, `WorkoutAutoNamingHelper`, `WorkoutClusterStats`, `HrvReadinessCalculator`, and hardened `AthleteMetricsDatabaseManager`, `WorkoutRrRepository`, and `RrBeatTimestampReconstructor`, *When* unit tests exercise midnight calendar-day recency, unknown-enum single/batch cursors, injected `TestDispatcher`, non-positive `rrMs` dropout gaps, and huge epoch jumps, *Then* every behavioral assertion passes without `TrainingApplication` mocks, enum misattribution, or integer overflow.
- **Invariants**: Zero SQLite `DB_VERSION` bumps or schema changes across all 15 databases; `onCreate == onUpgrade` migration parity preserved (legacy test DDL preserved in test fixtures); zero `strings*.xml` edits; `TryWithResourcesCursorAuditTest`, `DatabaseSchemaRegistryParityContractTest`, `InterfaceSignatureDriftContractTest`, and `DetailedDesignParityContractTest` pass `100%`; `ANT-Android-SDKs` untouched.

---

## 2. Backup, Restore Security & Cloud Recovery Pipelines
*Symlink-tolerant canonical path containment, durable `RestoreJournalManager`, clobber-free pre-swap restore, coroutine-safe backup locks, SAF filename sanitization, and unified Import/Backup tab navigation.*

### REQ-MIG-047: Canonical Destination Resolution, Symlinked Parent Directory Boundary Tolerance & Symlink Rejection Invariant in SecureZipExtractor [Verified]
- **Tests**: `TST-MIG-044`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SecureZipExtractor.kt`
- **Rationale**: Tolerate legitimate Android OS parent symlinks (such as `/data/user/0 -> /data/data`) above destination directories while strictly rejecting internal symlinks and Zip-Slip escapes (`ATT-4592`, amending `REQ-MIG-040`).
- **Description**:
  - **REQ-MIG-047.1** (*Canonical Destination Path Resolution*): `SecureZipExtractor.extractBackupArchive()` SHALL canonicalize `realDestPath = destPath.toRealPath()` once after creating `destPath` and resolve every archive entry against `realDestPath`.
  - **REQ-MIG-047.2** (*Bounded Ancestor Symlink & `NOFOLLOW_LINKS` Checks*): `SecureZipExtractor` SHALL check normalized prefix containment, stop ancestor symlink walks at `realDestPath` (ignoring OS parent symlinks above it), evaluate top-level whitelists via `realDestPath.relativize()`, and assert `toRealPath(LinkOption.NOFOLLOW_LINKS)` stays within `realDestPath` while preserving internal symlink rejection and zip-bomb caps.

### REQ-DAT-037: Resilient Google Drive Background Upload Retry, Post-Restore Re-Auth Parity & Stuck Export Recovery [Verified]
- **Tests**: `TST-DAT-033`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `GoogleDriveUploader.kt`, `DropboxUploader.java`, `GoogleDriveAuthManager.kt`, `GoogleDriveBackupManager.kt`, `BackupRestoreViewModel.kt`, `AuthCredentialsStore.kt`, `GoogleDriveSettingsDialog.kt`, `ExportManager.java`, `ExportStatusDatabaseManager.java`, `MainActivityWithNavigation.kt`
- **Rationale**: Attempt silent Google token acquisition when cached tokens are missing, clear post-restore zombie connected states, classify transient cloud errors for WorkManager retry, and automatically recover stuck Drive exports on startup and reconnect (`ATT-4922`, `ATT-5081`).
- **Description**:
  - **REQ-DAT-037.1** (*Silent Token Acquisition Fallback*): When `uploadToGoogleDrive()` is enabled (or a signed-in Drive account exists) with a null/blank cached token, Drive upload/backup/import callers SHALL attempt `GoogleDriveAuthManager.refreshTokenSync(context)` before failing.
  - **REQ-DAT-037.2** (*Post-Restore Connected-State Parity*): `AuthCredentialsStore.sanitizeAfterRestore()` SHALL reset `SP_UPLOAD_TO_GOOGLE_DRIVE` and `SP_UPLOAD_TO_DROPBOX` when no valid session/credential exists so `GoogleDriveSettingsDialog` evaluates `isConnected` from both toggle and credential/account presence.
  - **REQ-DAT-037.3** (*Transient Cloud Error Retry Classification*): `GoogleDriveUploader` and `DropboxUploader` SHALL return `shallRetry = true` on transient network/rate-limit/server errors (`IOException`, HTTP `408`/`429`/`5xx`, `RateLimitException`, `ServerException`) and `shallRetry = false` on missing files or permanent authorization errors.
  - **REQ-DAT-037.4** (*Automatic Stuck Export Recovery*): On Google Drive reconnect and asynchronous app startup (`MainActivityWithNavigation.checkPreferences()`), the system SHALL invoke `ExportManager.recoverStuckGoogleDriveExports()` to reset credential-failed rows back to `WAITING` and re-enqueue uploads.

### REQ-MIG-056: Dropbox Remote Filename Path-Traversal Sanitization & `SecureZipExtractor.sanitizeDriveFileName` Hardening (`ATT-6174`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-056`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `SecureZipExtractor.kt`
- **Rationale**: Extend cloud remote filename sanitization parity from Google Drive to Dropbox recovery and reject null bytes and `"."` segments (`ATT-6174`).
- **Description**:
  - **REQ-MIG-056.1** (*Dropbox Filename Sanitization Parity*): `LegacyImportEngine.bulkRecoverFromDropbox` SHALL validate every remote `entry.name` through `SecureZipExtractor.sanitizeDriveFileName(entry.name, workerDir)` before downloading, incrementing `failedCount` and cleaning empty `workerDir` on `SecurityException`.
  - **REQ-MIG-056.2** (*Null-Byte & Self-Dot Rejection*): `SecureZipExtractor.sanitizeDriveFileName()` SHALL preserve its public signature while additionally rejecting null bytes (`\u0000`) and single-dot `"."` filenames alongside `/`, `\`, `..`, and blank inputs.

### REQ-MIG-065: Coroutine-Safe Backup Lock Coordination, WAL-Consistent Snapshot Integrity, Cloud `CancellationException` Propagation & Bounded `BackupWorker` Retries (`ATT-10198`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-065`
- **System Requirement(s)**: `SYSREQ-DEX-004`, `SYSREQ-DEX-005`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BackupManager.kt`, `BackupOrchestrator.kt`, `DropboxBackupManager.kt`, `GoogleDriveBackupManager.kt`, `BackupWorker.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminate permanent cross-thread lock leaks across coroutine suspensions, preserve WAL frames on fallback snapshots, enforce strict `PRAGMA integrity_check`, propagate cancellation across cloud suspend functions, and cap `BackupWorker` retries (`ATT-10198`, Finding `G-01`).
- **Description**:
  - **REQ-MIG-065.1** (*Cross-Thread Backup Lock Coordination*): `BackupManager` and `BackupOrchestrator` SHALL use a non-thread-affine mutual-exclusion lock paired with cross-process `backup.lock` so lock release succeeds cleanly across coroutine thread switches and cancellations while blocking concurrent callers without self-deadlock.
  - **REQ-MIG-065.2** (*WAL-Consistent Fallback & Integrity Validation*): When `VACUUM INTO` fails or unmanaged `.db` files are staged, `BackupManager` SHALL copy non-empty companion `-wal` files, reject empty or multi-row `PRAGMA integrity_check` results, stage `shared_prefs`/`datastore` without credentials or `.bak`/`.tmp`/`.lock` files, and purge staging folders unconditionally.
  - **REQ-MIG-065.3** (*Cloud Cancellation Propagation & Atomic Downloads*): Suspending cloud backup methods in `DropboxBackupManager` and `GoogleDriveBackupManager` SHALL rethrow `CancellationException`, persist refreshed `DbxCredential`s, stage Dropbox restore downloads atomically via co-located temp files, and resolve Drive `Backups` read-only without creating missing folders.
  - **REQ-MIG-065.4** (*Bounded `BackupWorker` Retries & Interval Clamping*): `BackupWorker` SHALL cap retries at `MAX_RETRY_ATTEMPTS = 3` (`Result.failure()` once `runAttemptCount >= 3`) and clamp malformed or non-positive `backup_interval_days` values to at least `1` day.

### REQ-MIG-066: Atomic, Clobber-Free Full Restore, Non-Destructive Rollback, Durable `RestoreJournalManager`, Fail-Closed Schema Registry & ZIP Ratio/Duplicate Hardening (`ATT-10199`, `ATT-10990`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-066`
- **System Requirement(s)**: `SYSREQ-DEX-005`, `SYSREQ-DEX-006`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MigrationEngine.kt`, `RestoreJournalManager.kt`, `DatabaseSchemaRegistry.kt`, `SecureZipExtractor.kt`, `AuthCredentialsStore.kt`, `DatabaseBackfillManager.kt`, `PeriodsRepository.kt`, `WorkoutRepository.kt`, `WorkoutClimbIngestionCoordinator.kt` (`WorkoutRepository.kt <= 5,117` LoC)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevent in-memory `SharedPreferences` caches from clobbering restored XML files, serialize full restores under backup/DB locks with disk-space checks, prevent destructive rollback failures, atomically persist restore journals, fail closed on unknown DBs or ratio/duplicate zip bombs, and tolerate Android `libcore` `setXIncludeAware` `UnsupportedOperationException` during pre-swap XML sanitization (`ATT-10199`, `ATT-10990`, Finding `G-02`).
- **Description**:
  - **REQ-MIG-066.1** (*Pre-Swap Disk-Only Preferences Sanitization*): `MigrationEngine.performFullRestore()` SHALL execute zero post-swap `SharedPreferences` reads or commits, sanitizing `tempDir` pre-swap via XXE-hardened DOM (`AuthCredentialsStore.sanitizeStagedPreferencesDirectory`), cleaning obsolete period DBs on disk, and writing an `fsync`-backed `climbs_backfill_after_restore.flag` when `Climbs.db` is absent.
  - **REQ-MIG-066.2** (*Synchronized Space-Guarded Restore Swap & Safe Rollback*): Full restore SHALL acquire `BackupManager` and `DatabaseConnectionManager` write locks, verify usable disk space pre-extract and pre-rollback, verify `copyRecursively` results, gate emergency rollback on `swapStarted`, close open DB handles prior to rollback wipe, and retain rollback/journal state if emergency copy fails.
  - **REQ-MIG-066.3** (*Atomic `RestoreJournalManager`*): `RestoreJournalManager` SHALL persist non-`IDLE` phases atomically with `fd.sync()` and delete both `primaryFile` and `legacyCacheFile` on clear.
  - **REQ-MIG-066.4** (*Fail-Closed Registry & Archive Validation*): `DatabaseSchemaRegistry.isVersionSupported()` SHALL reject unknown `.db` files while allowing retired legacy DBs (`PeriodSummaries*.db`, `PebbleView.db`), rejecting multi-row integrity checks in `validateBackupArchive()`.
  - **REQ-MIG-066.5** (*Duplicate Entry & Compression-Ratio Bomb Defense*): `SecureZipExtractor` SHALL reject duplicate regular entries and compression ratios $> 100.0$ past `10 MB` with `SecurityException` and staging cleanup.
  - **REQ-MIG-066.6** (*Android `libcore`-Compatible XXE-Hardened XML Sanitization*): `AuthCredentialsStore.sanitizeStagedPreferencesDirectory()` SHALL tolerate XML parsers that throw `UnsupportedOperationException` when disabling XInclude awareness on Android `libcore` while continuing to disable XInclude on supporting parsers and rejecting `<!DOCTYPE` / `<!ENTITY` payloads with `SecurityException`.
- **Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)**:
  1. *Original Requirement ID & Target*: Amends `REQ-MIG-066` (`REQ-MIG-066.1`) in `docs/requirements/req_data_migration_export_part2.md` targeting `AuthCredentialsStore.kt:517`.
  2. *Historical Origin & Commit Trace*: Introduced in `5e66b2fa` (`ATT-10199`) to replace fragile regex stripping with XXE-hardened DOM preference XML sanitization.
  3. *Root Reason for Existing Formulation*: Explicitly disabled XInclude alongside DTD/external-entity features to prevent XXE/XInclude injection during restore.
  4. *Preservation of Core Invariants*: Guarding `isXIncludeAware = false` keeps XInclude disabled on supporting parsers (Xerces) and preserves all DTD/entity feature flags, regex rejection, empty `EntityResolver`, and `doc.doctype != null` fail-closed checks while unblocking real Android `libcore` restores.

### REQ-MIG-067: SAF `DISPLAY_NAME` Path-Traversal Hardening, Cancellation-Safe `interactionSemaphore`, `Locale.ROOT` `.FIT` Parity, Decoupled Cloud Tab Gating, Off-Main UI I/O & 9-Locale Migration Strings (`ATT-10200`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-067`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BackupRestoreViewModel.kt`, `SafDirectoryScanner.kt`, `ImportBackupTabsScreen.kt`, `ImportMappingDialog.kt`, `AutoImportTabContent.kt`, `BackupTabContent.kt`, `SecureZipExtractor.kt` (`@JvmOverloads`, `Dispatchers.Main`)
- **Localization Parity**: `33` keys in `app/src/main/res/values*/strings_migration.xml` across all `9` locales (`EN`, `DE`, `ES`, `FR`, `IT`, `JA`, `NL`, `PL`, `PT`), reusing `R.string.restore_failed` & `R.string.unknown`, zero emojis (`ATT-5400`).
- **Rationale**: Eliminate SAF filename path traversal, semaphore permit leaks on cancellation, Turkish-locale `.FIT` matching bugs, wrong backup-toggle gating on Import/Restore tabs, NaN progress bars, main-thread Compose I/O, and hardcoded English migration strings (`ATT-10200`, Finding `G-03`).
- **Description**:
  - **REQ-MIG-067.1** (*SAF Filename Sanitization & Temp Cleanup*): `BackupRestoreViewModel` and `SecureZipExtractor` SHALL stage SAF imports into isolated `cacheDir/import_temp/` subdirectories, reject traversal, control chars, drive-letter prefixes, symlinks, and escapes via `SecurityException`, and clean up import and `.attbackup` restore temp files on all exit paths.
  - **REQ-MIG-067.2** (*Cancellation-Safe Semaphore & Queue Dequeue*): `BackupRestoreViewModel` SHALL balance `interactionSemaphore` permits on cancellation, atomically dequeue resolved `ClusterInteraction` items, and map non-cancellation restore/backup failures to localized errors.
  - **REQ-MIG-067.3** (*`Locale.ROOT` Case Conversion & Cancellation Propagation*): Format/extension comparisons across migration ViewModel, scanner, and Compose screens SHALL use `Locale.ROOT` and propagate `CancellationException` cleanly.
  - **REQ-MIG-067.4** (*Decoupled Cloud Gating, Main-Thread Callbacks & Safe Progress/Timestamps*): Import, Auto-Import, and Restore tabs SHALL gate on account connection rather than backup-upload toggles, invoke `onBackupReady` on the main UI thread, clamp `LinearProgressIndicator` ratios against `0/0` NaN, and hide `1970` timestamps when `timestamp <= 0L`.
  - **REQ-MIG-067.5** (*Off-Main UI I/O, Hydrated Mapping Dialog & 9-Locale Parity*): SAF queries, backup timestamp checks, cluster scoring, and `ImportMappingDialog` sport/equipment hydration SHALL execute off the main UI thread (disabling dialog confirmation until loaded) with all 33 strings localized across 9 locales.

### REQ-MIG-069: App-Owned Database Allowlist in `.attbackup` Creation & Backward-Compatible Third-Party SDK Database Discard on Restore (`ATT-10678`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-069`
- **System Requirement(s)**: `SYSREQ-DEX-005`, `SYSREQ-DEX-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `DatabaseSchemaRegistry.kt`, `BackupManager.kt`, `MigrationEngine.kt` (`DatabaseSchemaRegistry <= 160 / 1,500`, `BackupManager <= 500 / 1,500`, `MigrationEngine <= 540 / 1,500` LoC)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevent `.attbackup` creation from bundling third-party SDK databases and sidecars (`google_app_measurement_local.db`, `ue3.db`, `androidx.work.workdb`, `com.google.android.datatransport.events`) and allow legacy archives containing known third-party SDK databases to restore cleanly while keeping fail-closed rejection for unknown or forward-version databases (`ATT-10678`, Pixel 10 `V5.0.0` Beta Systemtest `ATT-8434` / `SYS-VRF-008`).
- **Description**:
  - **REQ-MIG-069.1** (*App-Owned Backup Database Allowlist & Sidecar Exclusion*): During `.attbackup` creation across both primary snapshot and fallback copy paths as well as pre-backup database size calculation, the backup subsystem SHALL include strictly registered app-owned databases and their non-empty companion WAL files while excluding all third-party SDK databases, unrecognized database files, and third-party WAL, SHM, and journal sidecars.
  - **REQ-MIG-069.2** (*Backward-Compatible Legacy SDK Database Ignore & Pre-Swap Purge*): During full `.attbackup` restoration, the migration pipeline SHALL skip exact-matched known third-party SDK databases (`google_app_measurement_local.db`, `google_app_measurement.db`, `ue3.db`, `gmm_myplaces.db`, `gmm_storage.db`, `gmm_offline.db`, `google_analytics_v4.db`, `androidx.work.workdb`, `com.google.android.datatransport.events`) during read-only pre-restore validation and delete all matching SDK databases and their `-wal`, `-shm`, and `-journal` sidecars during pre-swap staging sanitization so live app storage never receives third-party SDK artifacts.
  - **REQ-MIG-069.3** (*Fail-Closed Unknown Database & Forward-Version Preservation*): Schema validation and pre-restore archive checks SHALL continue to reject any unrecognized or arbitrary database file (such as `malicious.db`), any archive lacking `WorkoutSummaries.db`, any negative schema version, and any registered app database whose `user_version` exceeds the supported maximum without mutating live application directories.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-MIG-041.2` (`req_data_migration_export_part1.md`), `REQ-MIG-065.2`, and `REQ-MIG-066.4` (`req_data_migration_export_part2.md`) targeting `DatabaseSchemaRegistry.kt`, `BackupManager.kt`, and `MigrationEngine.kt`.
  2. *Historical Origin & Commit Trace*: `ATT-3989` introduced `REQ-MIG-041.2` schema validation; `ATT-8122` (`REQ-MIG-057`) enforced reflection parity of all concrete `SQLiteOpenHelper` DBs; `ATT-10198` (`f7ec321f`) hardened WAL snapshot integrity; `ATT-10199` (`5e66b2fa`, `REQ-MIG-066.4`) made `DatabaseSchemaRegistry.isVersionSupported()` fail-closed for unknown DBs while carving out `RETIRED_LEGACY_DB_NAMES`.
  3. *Root Reason for Existing Formulation*: Prevent `SQLiteDowngradeException` boot loops from future-version databases and block arbitrary or tampered `.db` injection into live storage.
  4. *Preservation of Core Invariants*: Exact-match SDK allowlist never uses wildcards, never pollutes `getSupportedDatabases()` or `getMaxSupportedVersion()`, and leaves `isVersionSupported()` fail-closed (`false`) for SDK, unknown, negative-version, and forward-version databases; `WorkoutSummaries.db` remains mandatory.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a device `databases/` directory containing registered app databases alongside `google_app_measurement_local.db`, `ue3.db`, `androidx.work.workdb-wal`, and `com.google.android.datatransport.events-wal`, *When* a `.attbackup` archive is created via primary or fallback snapshot paths, *Then* all registered app databases are included and zero third-party SDK databases or sidecars appear in the archive.
  - *Given* a legacy `.attbackup` archive containing valid app databases plus `databases/google_app_measurement_local.db`, `databases/ue3.db`, and their `-wal`/`-shm`/`-journal` sidecars, *When* full restore validates and installs it, *Then* pre-validation succeeds, all SDK database artifacts are purged before swap, and live `databases/` contains only restored app databases.
  - *Given* a `.attbackup` archive containing an unrecognized database (`malicious.db`), missing `WorkoutSummaries.db`, or an app database with `user_version` exceeding the registry maximum, *When* archive validation runs, *Then* restore is rejected fail-closed with zero live data mutation.
- **Invariants**: `DatabaseSchemaRegistry.getSupportedDatabases()` remains exact (`discoveredDbNames + "TrackingViews.db"`, `DatabaseSchemaRegistryParityContractTest`); `BackupManager` -> `databaseLock` lock ordering and zero post-swap `SharedPreferences` reads remain unchanged; zero SQLite schema version bumps and zero UI string changes.

### REQ-MIG-072: Separated Multi-GB `.attbackup` Extraction Ceilings, Dynamic Storage Headroom Bounding & Tight Workout `.zip` Retention (`ATT-10677`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-072`
- **System Requirement(s)**: `SYSREQ-DEX-005`, `SYSREQ-DEX-006`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SecureZipExtractor.kt` (`MAX_BACKUP_SINGLE_FILE_BYTES = 4 GiB`, `MAX_BACKUP_TOTAL_UNCOMPRESSED_BYTES = 8 GiB`, `MAX_SINGLE_FILE_BYTES = 512 MiB`, `MAX_TOTAL_UNCOMPRESSED_BYTES = 1 GiB`, `STORAGE_SAFETY_HEADROOM_BYTES = 64 MiB`, trailing `@JvmOverloads` defaults, `<= 490 / 1,500` LoC), `MigrationEngine.kt`, `ImportEngine.kt`, `CloudWorkoutSourceScanner.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Unblock real-world multi-year athlete `.attbackup` restores and selective imports whose `WorkoutSamples.db` exceeds `512 MiB` (observed `1.17 GiB` single file / `1.22 GiB` total at `4.12:1` compression during Pixel 10 `V5.0.0` Beta Systemtest `ATT-8434` / `SYS-VRF-008`) while keeping untrusted workout `.zip` extraction strictly bounded and preserving all Zip-Bomb and sandbox defenses (`ATT-10677`).
- **Description**:
  - **REQ-MIG-072.1** (*Separated `.attbackup` Multi-GB Ceilings & Tight Workout `.zip` Retention*): Full backup archive extraction SHALL permit uncompressed single-file entries up to `4 GiB` (`4,294,967,296` B) and total uncompressed archive sizes up to `8 GiB` (`8,589,934,592` B) across full restore and selective backup import while standalone workout `.zip` extraction retains the tighter `512 MiB` single-file and `1 GiB` total uncompressed ceilings.
  - **REQ-MIG-072.2** (*Dynamic Destination Storage Headroom Bounding*): Backup archive extraction SHALL dynamically bound its effective uncompressed byte limit by the destination filesystem's reported usable space minus a safety headroom (`min(64 MiB, usableSpace / 10)` whenever `usableSpace > 0`), aborting with `SecurityException` and recursively purging the staging directory before exhausting device storage.
  - **REQ-MIG-072.3** (*Preserved Zip-Bomb, Sandbox & Cleanup Security Invariants*): Archive extraction SHALL continue to enforce Zip-Slip canonical path boundary validation, symbolic link rejection, `.attbackup` top-level directory whitelisting (`databases/`, `shared_prefs/`, `datastore/`), duplicate regular-file rejection, the `10,000`-entry count ceiling, and the `100.0:1` compression-ratio Zip-Bomb guard above the `10 MiB` floor, recursively purging the destination staging directory on any security or I/O failure.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-MIG-040.4` (`req_data_migration_export_part1.md:1061`), preserving `REQ-MIG-040.1`–`.3`/`.5`–`.6`, `REQ-MIG-056`, `REQ-MIG-061.3`, and `REQ-MIG-066.5` (`req_data_migration_export_part2.md:355`) targeting `SecureZipExtractor.kt`.
  2. *Historical Origin & Commit Trace*: `ATT-3982` introduced `REQ-MIG-040.4` (`512 MB` single file / `1,024 MB` total); `ATT-8135` (`43b95a58`, `REQ-MIG-061.3`) added `extractWorkoutArchive` reusing those constants; `ATT-10199` (`5e66b2fa`, `REQ-MIG-066.5`) added duplicate-file and `100.0:1` ratio bomb defense above `10 MB`; `ATT-10445` (`8e7c5866`) structured requirements to Q1–Q5.
  3. *Root Reason for Existing Formulation*: Prevent Zip-Bomb decompression DoS (`CWE-409`) from exhausting device storage before streaming ratio detection existed.
  4. *Preservation of Core Invariants*: Workout `.zip` extraction retains `512 MiB` / `1 GiB`; `.attbackup` extraction enforces `4 GiB` / `8 GiB` dynamically bounded by usable storage headroom alongside `100.0:1` ratio detection, `10,000`-entry cap, Zip-Slip, symlink, whitelist, duplicate-file, and staging-purge defenses.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a valid `.attbackup` archive with `databases/WorkoutSamples.db` larger than `512 MiB` (e.g., `1,258,962,944` B) and total uncompressed size larger than `1 GiB` (e.g., `1,314,237,286` B) at normal SQLite compression (`< 100.0:1`), *When* `SecureZipExtractor.extractBackupArchive()` extracts it with sufficient usable storage, *Then* extraction succeeds without throwing `SecurityException`.
  - *Given* a malicious archive exceeding `100.0:1` compression ratio above `10 MiB`, exceeding the `4 GiB` single-file / `8 GiB` total ceiling, exceeding dynamic usable storage headroom, exceeding `10,000` entries, or containing Zip-Slip / symlink / duplicate / non-whitelisted entries, *When* `SecureZipExtractor.extractBackupArchive()` runs, *Then* extraction throws `SecurityException` and recursively purges the destination staging directory.
  - *Given* a workout `.zip` archive exceeding `512 MiB` single-file or `1 GiB` total uncompressed bytes, *When* `SecureZipExtractor.extractWorkoutArchive()` runs, *Then* extraction continues to throw `SecurityException` and purges the staging directory.
- **Invariants**: `MAX_SINGLE_FILE_BYTES = 512 MiB`, `MAX_TOTAL_UNCOMPRESSED_BYTES = 1 GiB`, `MAX_ENTRY_COUNT = 10_000`, `MAX_COMPRESSION_RATIO = 100.0`, `MIN_BYTES_FOR_RATIO_CHECK = 10 MiB`, all 2..5-arg `@JvmOverloads` signatures of `extractBackupArchive()`, `MigrationEngine` 2-call `usableSpaceProvider` contract, and `0` SQLite/UI/`strings*.xml` changes remain strictly preserved.

### REQ-DAT-056: Cross-Variant Default `SharedPreferences` Remapping & Stale-Variant Cleanup on `.attbackup` Restore (`ATT-11014`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-056`
- **System Requirement(s)**: `SYSREQ-DEX-005`, `SYSREQ-DEX-006`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MigrationEngine.kt`, `AuthCredentialsStore.kt` (`MigrationEngine.kt <= 600 / 1,500` LoC)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Restoring a `.attbackup` archive created by one build variant (such as `com.atrainingtracker.debug`) into another variant (such as Play Release `com.atrainingtracker` or `com.atrainingtracker.opensource`) previously left the archived `*_preferences.xml` orphaned under the source package filename, losing all default user settings and re-triggering completed one-shot migrations (`ATT-11014`, Pixel 10 `V5.0.0` `ATT-8434` / `SYS-VRF-008`).
- **Description**:
  - **REQ-DAT-056.1** (*Deterministic Cross-Variant Default Preferences Remapping*): When restoring a full backup whose staged `shared_prefs` directory lacks a non-empty default preferences file (`.xml` or `.xml.bak`) for the active application package, the restore pipeline SHALL deterministically promote the highest-priority non-empty canonical aTrainingTracker variant default preferences file (`com.atrainingtracker_preferences.xml`, `com.atrainingtracker.debug_preferences.xml`, `com.atrainingtracker.opensource_preferences.xml`, or `com.atrainingtracker.opensource.debug_preferences.xml`, falling back to its `.xml.bak` companion) to `${packageName}_preferences.xml` prior to preference sanitization and atomic swap.
  - **REQ-DAT-056.2** (*Same-Variant Preservation & Stale Other-Variant Removal*): During pre-swap staged preferences preparation, the restore pipeline SHALL preserve any existing non-empty target-package default preferences file intact while deleting all stale canonical other-variant default preferences `.xml` and `.xml.bak` files without modifying non-canonical preference files.
  - **REQ-DAT-056.3** (*Post-Remap Credential Sanitization & Pre-Swap Fail-Closed Protection*): Following cross-variant default preferences remapping and stale-variant removal, the restore pipeline SHALL execute disk-only credential stripping, cloud-flag reset, and XXE-hardened XML validation on the remapped target preferences file before live directory swap, aborting without modifying live storage if any remap, deletion, or validation operation fails.
- **Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)**:
  1. *Original Requirement ID & Target*: Refines `REQ-MIG-066.1` (`req_data_migration_export_part2.md:351`) and `REQ-DAT-032.3` targeting `MigrationEngine.kt:377-390`.
  2. *Historical Origin & Commit Trace*: `5e66b2fa` (`ATT-10199`) moved preference sanitization to pre-swap disk-only DOM via `AuthCredentialsStore.sanitizeStagedPreferencesDirectory`; `ATT-10990` guarded `isXIncludeAware` for Android `libcore`.
  3. *Root Reason for Existing Formulation*: Eliminate post-swap in-memory `SharedPreferencesImpl` cache clobbering and enforce XXE-hardened credential stripping on disk prior to directory swap.
  4. *Preservation of Core Invariants*: Executing variant remapping strictly on disk in `tempDir/shared_prefs` before `AuthCredentialsStore.sanitizeStagedPreferencesDirectory` and before `swapStarted = true` preserves zero post-swap `SharedPreferences` writes, XXE fail-closed behavior, credential stripping, and atomic pre-swap abort.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a `.attbackup` archive containing `shared_prefs/com.atrainingtracker.debug_preferences.xml` with user preferences, `migration_workout_clusters_v2=true`, `stravaToken`, and `uploadToDropbox=true`, *When* `MigrationEngine.performFullRestore()` executes in package `com.atrainingtracker`, *Then* live `shared_prefs/com.atrainingtracker_preferences.xml` preserves user settings and `migration_workout_clusters_v2=true`, strips `stravaToken`, resets `uploadToDropbox=false`, and deletes `com.atrainingtracker.debug_preferences.xml`.
  - *Given* cross-variant restores across `play -> opensource`, `opensource -> play`, and `opensource.debug -> play`, or an archive with multiple canonical variant files or an orphan other-variant `.xml.bak`, *When* full restore executes, *Then* the target `${packageName}_preferences.xml` is populated deterministically and zero stale other-variant canonical `.xml`/`.xml.bak` files remain.
  - *Given* a same-variant archive whose `${packageName}_preferences.xml` already exists alongside a non-canonical preference file and/or a stale other-variant canonical file, *When* full restore executes, *Then* the target file and non-canonical file remain preserved while only stale other-variant canonical files are deleted.
  - *Given* a cross-variant archive whose source variant XML contains `<!DOCTYPE`/`<!ENTITY` or malformed XML, *When* full restore executes, *Then* sanitization fails closed pre-swap leaving live `shared_prefs/` unmodified.
- **Invariants**: Exact 4-variant canonical list only (never wildcard non-default `shared_prefs/*.xml`); zero post-swap `SharedPreferences` reads/writes; `BackupManager.createBackup()` archive format unchanged; `0` SQLite schema, UI, or `strings*.xml` changes.

### REQ-DAT-057: Workout & Period Repository Relocation, Domain Decomposition, `§2.5` SQLite/Cursor Encapsulation & `SettingsDataStore` Backfill Flags (`ATT-10157`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-057`
- **System Requirement(s)**: Derived (SW-only) — Internal repository relocation, monolith decomposition, `§2.5` raw SQLite/`Cursor` encapsulation, `PreferenceManager` removal, and deduplication across `ui/aftermath/` and `repositories/`, refining `REQ-ARC-009`, `REQ-PRO-050.3`, `REQ-PRO-114`, `REQ-PRO-129.2`, and `REQ-DAT-055.2` with zero external hardware, BLE/ANT+, Android FGS/HAL, or cloud API changes.
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `repositories/WorkoutRepository.kt`, `repositories/WorkoutLiveIngestionService.kt`, `repositories/WorkoutTelemetryStreamService.kt`, `repositories/WorkoutCropTransactionService.kt`, `repositories/WorkoutLapMutationService.kt`, `repositories/WorkoutBackfillAndRaceService.kt`, `repositories/PeriodsRepository.kt`, `repositories/WorkoutDataMapper.kt`, `repositories/WorkoutMmpRepositoryHelper.kt`, `repositories/WorkoutMultiSourceSampleDiscovery.kt`, `repositories/EquipmentDataProvider.kt`, `repositories/SportDataProvider.kt`, `repositories/WorkoutClusterRepository.kt`, `database/WorkoutSummariesRepositoryDao.kt`, `database/WorkoutSamplesRepositoryDao.kt`, `settings/SettingsDataStore.kt`, `app/detekt-baseline.xml`, `docs/architecture.md`, `docs/architecture/detailed_design/workout_repository.md`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Resolves `ATT-10090` Finding `G-07 [Major]` and the `2026-12-17` audit findings by moving the `5,113`-LoC `WorkoutRepository` monolith, `PeriodsRepository`, and 6 co-located data/mapping helpers out of `ui/aftermath/` into `repositories/`, splitting `WorkoutRepository` along domain seams (`< 1,000` LoC per class), closing all raw `SQLiteDatabase`/`Cursor`/`.database` and `PreferenceManager` backdoors, removing duplicated cluster mutations and timestamp-offset loops, and burning down all `327` Detekt baseline entries across the 8 targeted files within a bounded `< 35`-file slice (`ATT-10157`).
- **Description**:
  - **REQ-DAT-057.1** (*Repository Relocation & Backward-Compatible Facade*): The persistence layer SHALL relocate `WorkoutRepository`, `PeriodsRepository`, `WorkoutDataMapper`, `WorkoutMmpRepositoryHelper`, `WorkoutMultiSourceSampleDiscovery`, `EquipmentDataProvider`, `SportDataProvider`, and `WorkoutPathCursorExtractor` out of `ui/aftermath/` into `repositories/` (or `database/` for pure cursor extraction), retaining zero-DB Kotlin `typealias` shims in `ui/aftermath/` for Kotlin callers while updating Java callers (`TrackerService.java`, `WorkoutDeletionHelper.java`, `TrainingApplication.java`) directly and ratcheting `ArchitectureConformanceContractTest.BASELINE_ALLOWED_UI_DB_CALLERS` downward (`<= 5`).
  - **REQ-DAT-057.2** (*Cohesive Domain Decomposition & Injected Dispatchers*): `WorkoutRepository` SHALL decompose its responsibilities into a thin reactive facade delegating to five cohesive domain collaborators (`WorkoutLiveIngestionService`, `WorkoutTelemetryStreamService`, `WorkoutCropTransactionService`, `WorkoutLapMutationService`, `WorkoutBackfillAndRaceService`) with injectable coroutine dispatchers, retiring the legacy repository monolith ceiling while preserving all detailed-design reflection contracts.
  - **REQ-DAT-057.3** (*Persistence Layer Encapsulation (`§2.5`)*): The relocated repository components and extracted collaborators SHALL contain zero direct database-connection or raw row-cursor accesses, delegating all persistence queries and transactions through dedicated `database/` data-access objects (`WorkoutSummariesRepositoryDao`, `WorkoutSamplesRepositoryDao`) with zero upward layer imports and retiring all duplicated ad-hoc column-lookup wrappers.
  - **REQ-DAT-057.4** (*`SettingsDataStore` Backfill Flag Migration with Upgrade Carry-Over*): `WorkoutRepository` (via `WorkoutBackfillAndRaceService`) and `PeriodsRepository` SHALL replace all `PreferenceManager.getDefaultSharedPreferences(...)` accesses with `SettingsDataStore` methods backed by one-time legacy `SharedPreferences` carry-over migration (`§5.6`) and mocked-context-safe plain-JVM isolation (`§5.5`), preserving `MigrationEngine` / `DatabaseBackfillManager` post-restore re-trigger parity.
  - **REQ-DAT-057.5** (*Workaround Consolidation & Detekt Burn-Down*): The refactored repositories SHALL consolidate all 6 duplicated timestamp-offset loops (including `getOrComputeCardioPowerDynamics`, replacing its `cursor.position` fallback with shared `parseTimestampOffset`), eliminate the test-only `pendingDeleteCascadeFlag` `ThreadLocal` hook, deduplicate `WorkoutClusterRepository.kt:1055–1106` cluster mutations to a single SQLite reload per change, and burn down all Detekt baseline entries for the 8 targeted files in `app/detekt-baseline.xml` with `0` unbaselined `:app:detekt` findings.
- **Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)**:
  1. *Original Requirement ID & Target*: Refines `REQ-ARC-009` (`req_process_stability_part1.md`), `REQ-PRO-050.3`, `REQ-PRO-114`, `REQ-PRO-129.2`, and `REQ-DAT-055.2` (`req_data_migration_export_part2.md`) targeting the 8 `ui/aftermath/` repository/data files and `WorkoutClusterRepository.kt`.
  2. *Historical Origin & Commit Trace*: `ATT-8203` established `workout_repository.md` and the `5,117`-LoC ceiling; `ATT-9607` added `WorkoutDeletionCoordinator` and `pendingDeleteCascadeFlag`; `ATT-8131` converted `PeriodsRepository` to a reactive projection; `ATT-10139` established the zero-upward `database/` layer and external `.getDatabase()` ratchet (`ceiling = 14`).
  3. *Root Reason for Existing Formulation*: `WorkoutRepository` accumulated 16+ responsibilities in `ui/aftermath/` because incremental features avoided moving 78 Kotlin callers; `pendingDeleteCascadeFlag` was added to reconcile mocked `WorkoutDeletionHelper` tests; `WorkoutClusterRepository` duplicated mutations to stay below `WorkoutRepository.kt`'s `5,117`-LoC cap.
  4. *Preservation of Core Invariants*: Backward-compatible Kotlin `typealias` shims preserve all 78 Kotlin callers and 189 tests; `database/` DAOs keep `summariesManager.database` / `samplesManager.database` inside `/database/` so existing unit mocks remain intact; `SettingsDataStore` one-time migration preserves legacy user backfill/cleanup flags; SQLite schemas, public method signatures, `DetailedDesignParityContractTest` symbols, and `Rule 66` test isolation remain 100% unchanged.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `ui/aftermath/` and `repositories/`, *When* compiled and verified via `ArchitectureConformanceContractTest` and `WorkoutRepositoryDecompositionContractTest`, *Then* `WorkoutRepository`, `PeriodsRepository`, and all extracted collaborators reside in `repositories/` (`< 1,000` LoC each, injected `CoroutineDispatcher`s), `BASELINE_ALLOWED_UI_DB_CALLERS` ratchets down to `<= 5`, `BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS` ratchets down to `<= 13`, and `WorkoutRepository.kt` is removed from `MAX_MONOLITH_FILE_LOC_BASELINE`.
  - *Given* all 8 targeted files and extracted collaborators under `repositories/`, *When* audited statically and compiled, *Then* zero direct `SQLiteDatabase`, raw `Cursor`, `.database`/`.getDatabase()`, `PreferenceManager.getDefaultSharedPreferences`, `fun col(`, or `pendingDeleteCascadeFlag` occurrences remain, and `database/WorkoutSummariesRepositoryDao.kt` + `database/WorkoutSamplesRepositoryDao.kt` contain zero upward `ui.*`/`repositories.*` imports.
  - *Given* a workout with non-1-Hz ISO timestamps processed by `getOrComputeCardioPowerDynamics`, *When* timestamps are extracted via the shared timestamp-offset resolver, *Then* relative elapsed seconds match `parseTimestampOffset` rather than raw `cursor.position`.
  - *Given* a cluster mutation invoked via `WorkoutClusterRepository` (`moveOrAssignWorkoutToCluster`, `createNewClusterFromWorkout`, `unassignWorkoutFromCluster`), *When* executed, *Then* `WorkoutRepository` reloads the workout at most once (eliminating back-to-back `reloadWorkoutData` + `loadWorkout` double reads).
  - *Given* an existing upgraded install whose legacy `SharedPreferences` already recorded `climbs_workout_backfill_v1=true` or `period_summaries_db_decommissioned_cleaned=true`, *When* `SettingsDataStore` initializes and `WorkoutRepository`/`PeriodsRepository` check completion, *Then* the legacy flag is carried over without re-running completed backfills or cleanups, and `:app:detekt` passes with `0` unbaselined findings and `0` remaining baseline entries for the 8 targeted files.
- **Invariants**: Zero SQLite schema version changes (`WorkoutSummaries.db`, `WorkoutSamples.db`, `Laps.db`, `WorkoutClusters.db`); zero UI layout or `strings*.xml` edits; `< 35` files touched; `DetailedDesignParityContractTest` 100% green; `Rule 66` plain-JVM mocked-context safety preserved.

### REQ-DAT-058: `TrackingViewsRepository` Relocation, `§2.5` SQLite/Cursor Encapsulation, Singleton/Concurrency Hardening & Batch Device-Name Lookup (`ATT-10152`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-058`
- **System Requirement(s)**: Derived (SW-only) — Internal repository relocation, `§2.5` raw SQLite/`Cursor` encapsulation, singleton context-leak & concurrency hardening, batch device-name lookup, and `newSourceDeviceName` persistence across `repositories/TrackingViewsRepository.kt` and `database/TrackingViewsDatabaseManager.java`, refining `REQ-ARC-009`, `REQ-PRO-050.3`, `REQ-DAT-047.3`, and `REQ-DAT-055.2` with zero external hardware, BLE/ANT+, Android FGS/HAL, cloud API, or SQLite schema changes.
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `repositories/TrackingViewsRepository.kt`, `ui/tracking/TrackingViewsModels.kt`, `database/TrackingViewsDatabaseManager.java`, `database/TrackingViewsQueryHelper.kt`, `activities/MainActivityWithNavigation.kt`, `ui/tracking/trackingtabs/TrackingTabsViewModel.kt`, `ui/tracking/tracking/TrackingViewModel.kt`, `ui/tracking/editsensorfield/EditSensorFieldDialog.kt`, `ui/tracking/editsensorfield/EditSensorFieldViewModel.kt`, `app/detekt-baseline.xml`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Resolves `ATT-10091` Finding `G-07 [Major]` (Slice 1 of 3) by relocating `TrackingViewsRepository` out of `ui/tracking/` into `repositories/`, eliminating all 5 raw `database.query(...)`/`Cursor` backdoors (`§2.5`) and the duplicated ~60-line cursor mapper (`§2.1`), fixing the singleton Activity context leak and incomplete double-checked locking, injecting coroutine dispatchers, replacing non-atomic `configUpdateTrigger.value++` with CAS atomic updates, eliminating N+1 `devicesDbManager.getDeviceName()` lookups via batch lookup, honoring `newSourceDeviceName`, and retiring all `39` `TrackingViewsRepository.kt` Detekt baseline entries (`ATT-10152`).
- **Description**:
  - **REQ-DAT-058.1** (*Repository Relocation & Zero-DB UI DTO Split*): The persistence layer SHALL relocate `TrackingViewsRepository` from `ui/tracking/` into `repositories/TrackingViewsRepository.kt`, extract pure zero-DB UI/domain models (`ElevationProfileScope`, `TrackingViewInfo`, `SectionDividerInfo`, `SensorFieldConfig`, `DeviceIdAndNameLists`, `ScreenMode`) into `ui/tracking/TrackingViewsModels.kt`, update all production and test callers cleanly, ratchet `ArchitectureConformanceContractTest.BASELINE_ALLOWED_UI_DB_CALLERS` downward (`<= 4`), and retire all `TrackingViewsRepository.kt` Detekt baseline entries.
  - **REQ-DAT-058.2** (*Typed Database Delegation & `§2.1` Mapper Symmetry*): `TrackingViewsRepository` SHALL contain zero direct database-connection or raw row-cursor accesses, delegating all 5 query pathways (`getTrackingView`, `getTrackingViews`, `getSensorFieldRecordsForView`, `getSensorFieldRecord`, `hasAnyViewWithMmpCurve`) to typed methods on `TrackingViewsDatabaseManager` backed by single shared `TrackingViewRecord`/`SensorFieldRecord` row mappers with zero upward layer imports and ratcheting `BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS` downward (`<= 11`).
  - **REQ-DAT-058.3** (*Activity-Leak-Free Singleton, Injected Dispatchers & Atomic Reactive Trigger*): `TrackingViewsRepository` SHALL retain only application-scoped context (never a raw Activity context), synchronize singleton initialization with thread-safe double-checked locking, accept injectable background I/O and main-thread execution dispatchers with sensible production defaults, and increment `configUpdateTrigger` atomically on every configuration mutation without lost updates under concurrency.
  - **REQ-DAT-058.4** (*Batch Device-Name Resolution & `newSourceDeviceName` Persistence*): `TrackingViewsRepository` SHALL resolve pinned device names across all sensor fields of a view in at most one batch query (`DevicesDatabaseManager.getAllDeviceNames()`, issuing `0` queries when all fields use Best Sensor) rather than per-row `getDeviceName()` N+1 lookups, while honoring non-blank `newSourceDeviceName` in `insertSensorFieldConfig`/`updateSensorFieldConfig` by resolving and persisting the matching device ID when no explicit positive `newSourceDeviceId` is provided.
- **Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)**:
  1. *Original Requirement ID & Target*: Refines `REQ-ARC-009` (`req_process_stability_part1.md`), `REQ-PRO-050.3`, `REQ-DAT-047.3`, and `REQ-DAT-055.2` (`req_data_migration_export_part2.md`) targeting `TrackingViewsRepository` and `TrackingViewsDatabaseManager`.
  2. *Historical Origin & Commit Trace*: `ee6c52f6` split `TrackingViewsRepository` inside `ui/tracking/`; `ATT-6036` introduced `mutateViewConfig` (`REQ-DAT-047.3`); `ATT-9511` added locale-aware tab title resolution; `ATT-9719` added `hasAnyViewWithMmpCurve()`; `ATT-10139` established the zero-upward `database/` and external `.getDatabase()` ratchets.
  3. *Root Reason for Existing Formulation*: `TrackingViewsRepository` originally co-located with `ScreenMode` and cockpit DTOs in `ui/tracking/` and queried `viewsDbManager.database` directly prior to `§2.5` enforcement.
  4. *Preservation of Core Invariants*: Keeping `ScreenMode` and cockpit DTOs in `ui/tracking/TrackingViewsModels.kt` preserves `InterfaceSignatureDriftContractTest` (`com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode`) and avoids touching Slices 2/3 monoliths; `context.applicationContext ?: context` preserves Robolectric `createConfigurationContext` locale resolution while eliminating Activity leaks; `TrackingViewsDbHelper.DB_VERSION` stays `22`; `DevicesDatabaseManager.getAllDeviceNames()` is reused without modifying `banalservice/`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `TrackingViewsRepository` relocated to `repositories/`, *When* compiled and verified via `ArchitectureConformanceContractTest` and `InterfaceSignatureDriftContractTest`, *Then* `ui/tracking/` has `0` `DatabaseManager`/`DbHelper` references, `BASELINE_ALLOWED_UI_DB_CALLERS` ratchets `5 -> 4`, `BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS` ratchets `12 -> 11`, `TrackingViewsRepository.kt` has `0` `Cursor`/`.database` usages and `0` Detekt baseline entries, and `TrackingViewsDatabaseManager.java` has `0` upward imports.
  - *Given* an `Activity` context passed to `TrackingViewsRepository.getInstance(activity)` concurrently from multiple threads, *When* inspected and exercised, *Then* all callers receive the identical singleton instance holding `applicationContext` (not the `Activity`), injected test dispatchers execute I/O and trigger updates deterministically, and concurrent `mutateViewConfig` calls increment `configUpdateTrigger` without lost updates.
  - *Given* a view with multiple device-pinned tiles, *When* `getSensorFieldConfigsForView` executes, *Then* `DevicesDatabaseManager.getAllDeviceNames()` is called once (`0` per-row `getDeviceName()` N+1 calls), and calling `insertSensorFieldConfig`/`updateSensorFieldConfig` with `newSourceDeviceName` resolves and persists the device ID cleanly round-trip.
- **Invariants**: Zero SQLite schema version changes (`TrackingViewsDbHelper.DB_VERSION = 22`); zero `banalservice/` modifications; zero UI layout or `strings*.xml` edits; `ScreenMode` FQCN preserved; MockK parameter arity on `insertSensorFieldConfig`/`updateSensorFieldConfig` preserved.

### REQ-MIG-059: Integrated Export Tab 0 in `ImportBackupTabsScreen` & Consolidated Drawer Entry (`ATT-8103`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-059`
- **System Requirement(s)**: Derived (SW-only) — UI navigation and settings consolidation integrating export format toggles into ImportBackupTabsScreen.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `ExportTabContent.kt`, `ImportBackupTabsScreen.kt`, `AppNavigationDrawer.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `TrainingApplication.java`, `res/values*/strings.xml` (9 locales) (`ImportBackupTabsScreen.kt <= 1,500` LoC)
- **Localization Parity**: Updated `import_backup`, `import_backup_summary`, and added `tab_export` across all 9 supported locales.
- **Rationale**: Consolidate Export, Import, Auto-Import, Backup, and Restore into a single 5-tab navigation hub and eliminate the redundant drawer Export item (`ATT-8103`).
- **Description**:
  - **REQ-MIG-059.1** (*5-Tab `ImportBackupTabsScreen` Hub*): `ImportBackupTabsScreen` SHALL present 5 ordered tabs (`0 = Export`, `1 = Import`, `2 = Auto-Import`, `3 = Backup`, `4 = Restore`) with `ExportTabContent` exposing all 6 file export toggles persisted immediately via `TrainingApplication`.
  - **REQ-MIG-059.2** (*Consolidated Drawer Route & 9-Locale Labels*): `AppNavigationDrawer` and `NavRoutes` SHALL remove `R.id.drawer_export` (aliasing it to `BACKUP_RESTORE` and retiring legacy standalone export dialogs), maintaining 9-locale parity for `import_backup`, `import_backup_summary`, and `tab_export`.

### REQ-MIG-074: Chunked Dropbox Upload Sessions for `.attbackup` Archives Exceeding 150 MB (`ATT-11023`) [Verified]
- **Target Release**: `V5.0.x`
- **Tests**: `TST-MIG-074`
- **System Requirement(s)**: `SYSREQ-DEX-004`, `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DropboxBackupManager.kt` (`DEFAULT_UPLOAD_CHUNK_SIZE_BYTES = 8L * 1024 * 1024`, `@VisibleForTesting internal var uploadChunkSizeBytes`, `DbxUserFilesRequests.uploadSessionStart` / `uploadSessionAppendV2` / `uploadSessionFinish`, `UploadSessionCursor`, `CommitInfo.newBuilder(DROPBOX_BACKUP_PATH).withMode(WriteMode.OVERWRITE)`, `DbxUploader.uploadAndFinish(InputStream, long)`, `currentCoroutineContext().ensureActive()`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminate `NetworkIOException: Broken pipe` failures when manual or scheduled `.attbackup` archives exceed Dropbox's `150 MB` single-shot `/2/files/upload` ceiling (e.g., `318 MB` archives observed on Pixel 10) while keeping heap usage `O(1)` (`ATT-11023`, refining `REQ-MIG-065.3`).
- **Description**:
  - **REQ-MIG-074.1** (*Small & Empty Archive Single-Shot Fast-Path*): When uploading a backup archive whose byte length does not exceed the configured chunk ceiling (`<= 8 MiB` default, including `0`-byte archives), `DropboxBackupManager` SHALL transfer the archive in a single overwrite upload request.
  - **REQ-MIG-074.2** (*Streaming Chunked Upload Session & Exact-Multiple Boundary Handling*): When uploading a backup archive larger than the configured chunk ceiling (including archives exceeding `150 MB` and exact multiples of the chunk size), `DropboxBackupManager` SHALL stream bounded chunks sequentially from disk in constant heap memory across session start, zero or more cursor-tracked session append steps, and an atomic overwrite session finish commit without issuing empty `0`-byte chunks.
  - **REQ-MIG-074.3** (*Atomic Sync-Timestamp Guard & Clean Failure Return*): When any chunk or commit step in a Dropbox backup upload session fails with an exception, `DropboxBackupManager` SHALL return `false` without updating the persisted Dropbox last-sync timestamp or committing partial remote data.
  - **REQ-MIG-074.4** (*Inter-Chunk Cooperative Cancellation & Credential Refresh Persistence*): Across multi-chunk Dropbox backup upload sessions, `DropboxBackupManager` SHALL enforce cooperative coroutine cancellation checks between chunks, rethrow `CancellationException` unswallowed, and persist any refreshed Dropbox OAuth credential in `finally`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a local `.attbackup` file `<= uploadChunkSizeBytes` (including `0` bytes), *When* `DropboxBackupManager.uploadBackup()` runs, *Then* it executes single-shot `uploadBuilder(DROPBOX_BACKUP_PATH).withMode(WriteMode.OVERWRITE).uploadAndFinish(inputStream)`, updates `setDropboxLastSyncTimestamp`, and returns `true`.
  - *Given* a local `.attbackup` file `> uploadChunkSizeBytes` (including exact multiples `k * chunkSize` and `> 150 MB` chunk schedules), *When* `DropboxBackupManager.uploadBackup()` runs, *Then* it streams directly from `FileInputStream` with `O(1)` buffering through `uploadSessionStart` -> N × `uploadSessionAppendV2(UploadSessionCursor(sessionId, offset))` -> `uploadSessionFinish(UploadSessionCursor(sessionId, offset), CommitInfo(DROPBOX_BACKUP_PATH, WriteMode.OVERWRITE))`, sends zero empty chunks, updates `setDropboxLastSyncTimestamp` strictly post-finish, and returns `true`.
  - *Given* a mid-session `DbxException`/`IOException` or inter-chunk coroutine cancellation during `uploadSessionAppendV2` or `uploadSessionFinish`, *When* `uploadBackup()` aborts, *Then* errors return `false` without updating `setDropboxLastSyncTimestamp`, cancellations rethrow `CancellationException`, and refreshed `DbxCredential` state is persisted via `storeDropboxCredential`.
- **Invariants**: Public `suspend fun uploadBackup(context: Context, backupFile: File): Boolean` signature unchanged; `DropboxBackupManager.downloadBackup` and `fetchAccountEmail` behavior unchanged; `DropboxUploader.java` unchanged; `0` SQLite schema, UI, or `strings*.xml` edits.
- **Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)**:
  1. *Original Requirement ID & Target*: Refines `REQ-MIG-065.3` (`req_data_migration_export_part2.md:367`) targeting `DropboxBackupManager.kt:60-87`.
  2. *Historical Origin & Commit Trace*: `83054539` introduced single-shot `uploadBuilder` backup uploads; `f7ec321f` (`ATT-10198`, `REQ-MIG-065.3`) added `CancellationException` propagation and `persistCredentialIfRefreshed` in `finally`.
  3. *Root Reason for Existing Formulation*: Initial backups were small SQLite bundles well below Dropbox's `150 MB` `/2/files/upload` limit, making single-shot upload simplest.
  4. *Preservation of Core Invariants*: Small files retain the single-shot fast-path, `CancellationException` propagation and `finally` credential persistence (`REQ-MIG-065.3`) remain intact across all chunks, and `setDropboxLastSyncTimestamp` remains strictly gated on final commit success.

---

## 3. Multi-Format Workout Import, Streaming Parsers & Deduplication
*Streaming TCX/GPX/FIT parsers, Strava bulk archive ingestion, chronological ascending order, in-memory deduplication snapshots, duplicate missing-stream merging, cold-start timestamp sanitization, and cluster resolution.*

### REQ-MIG-048: Strava Bulk Export Archive Ingestion Pipeline, Bilingual CSV Metadata Enrichment, Transparent GZIP Decompression, Tolerant XML Deserialization, Equipment Sync, and Duplicate Re-Upload Prevention [Verified]
- **Tests**: `TST-MIG-046`, `TST-UI-458`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaBulkExportImporter.kt`, `StravaCsvParser.kt`, `LegacyImportEngine.kt`, `ImportBackupTabsScreen.kt`, `TrackpointModels.kt`, `EquipmentDbHelper.java`, `StravaUploadDbHelper.java`
- **Rationale**: Import official Strava `export_<id>.zip` archives via streaming decompression, multilingual RFC 4180 CSV metadata parsing, leading-whitespace-tolerant XML parsing, gear linking, media import, and re-upload suppression (`ATT-4957`, `ATT-5471`, `ATT-43`).
- **Description**:
  - **REQ-MIG-048.1** (*Streaming ZIP/GZIP Decompression*): `StravaBulkExportImporter` SHALL stream `.zip` archives and nested `.fit.gz`/`.tcx.gz`/`.gpx.gz` activity files directly into workout parsers with Zip-Slip protection (`REQ-MIG-040`) and zero multi-gigabyte disk staging.
  - **REQ-MIG-048.2** (*Multilingual RFC 4180 CSV & Whitespace-Tolerant XML*): `StravaCsvParser` SHALL parse `activities.csv`, `bikes.csv`, and `shoes.csv` across languages using header aliases, filename pattern detection, and canonical column fallbacks, while XML parsers tolerate leading whitespace before `<?xml`.
  - **REQ-MIG-048.3** (*Metadata, Equipment, Media & Re-Upload Suppression*): Imported Strava activities SHALL receive custom titles, notes, goals, commute flags, matched/created equipment links, extracted `media/*` photos (`filesDir/workout_photos/<workout_id>/` with start-time/trackpoint GPS fallback), and `StravaUploadDbHelper` registration with `UPLOAD_TO_STRAVA = 0`.
  - **REQ-MIG-048.4** (*Deduplication & Progress Reporting*): Pre-existing workouts SHALL be skipped (`DUPLICATE_SKIPPED`) while reporting index, total, and title progress without regressing standalone file imports.

### REQ-MIG-049: Unified Chronological Ascending Ingestion Order for Bulk Imports & Cloud Recovery [Verified]
- **Tests**: `TST-MIG-047`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaBulkExportImporter.kt`, `SafDirectoryScanner.kt`, `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`
- **Rationale**: Process historical bulk imports oldest-first so sequential cluster `#1..#N` counters and autoincrement `_id`s match chronological progression (`ATT-6039`).
- **Description**: `StravaBulkExportImporter` (ascending numeric `activityId`), `SafDirectoryScanner`, `BackupRestoreViewModel.importWorkoutFilesInternal`, and `LegacyImportEngine` cloud recovery (`String.CASE_INSENSITIVE_ORDER` ascending filename) SHALL sort discovered entries oldest-first before sequential ingestion.

### REQ-MIG-050: In-Memory Existing Workout Deduplication Snapshot & Zero-I/O Fast-Forward for Bulk Importers [Verified]
- **Tests**: `TST-MIG-048`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExistingWorkoutsSnapshot.kt`, `StravaBulkExportImporter.kt`, `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`, `WorkoutSummariesDatabaseManager.java`, `StravaUploadDbHelper.java`
- **Rationale**: Skip already-imported workouts in memory in $O(1)$ time before opening archive entries, copying SAF streams to cache, or downloading cloud files (`ATT-5902`).
- **Description**:
  - **REQ-MIG-050.1** (*Single-Pass In-Memory Snapshot*): `ExistingWorkoutsSnapshot` SHALL load case-insensitive `FILE_BASE_NAME`s and Strava `ActivityId`s in a single query pass for $O(1)$ lookups.
  - **REQ-MIG-050.2** (*Zero-I/O Bulk Pre-Filtering*): `StravaBulkExportImporter`, `BackupRestoreViewModel` (excluding `legacy_import` stream-derived names), and `LegacyImportEngine` cloud recovery SHALL skip matching pre-existing entries before stream decompression, cache copying, or remote downloads while retaining transactional `isWorkoutExisting` checks inside `persistParsedWorkout()`.

### REQ-DAT-039: Point-to-Point (A->B) Route Apex Migration, Import Unification & Mapper Parity [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-035`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `LegacyImportEngine.kt`, `WorkoutDataMapper.kt` (`Dispatchers.IO`)
- **Rationale**: Repair legacy collapsed point-to-point apex coordinates (`d(start, end) >= 150 m`) using bipolar product `findApexFromPoints` and unify import/mapper apex resolution (`ATT-5899`).
- **Description**:
  - **REQ-DAT-039.1** (*One-Time Point-to-Point Apex Healing*): `WorkoutClusterEngine.healLegacyPointToPointApexes()` (triggered once off the main UI thread via `WorkoutClusterRepository.refreshClusters()` guarded by `last_apex_repair_v2`) SHALL recompute `MAX_LINE_DISTANCE_LAT`/`LNG` and `LINE_DISTANCE_m` via `findApexFromPoints` for point-to-point workouts ($d \ge 150\text{ m}$) differing by $> 25\text{ m}$.
  - **REQ-DAT-039.2** (*Cluster Centroid Recalculation*): `healLegacyPointToPointApexes()` SHALL update `maxDispLat` and `maxDispLng` centroids for all affected clusters without altering closed-loop ($d < 150\text{ m}$) apex behavior.
  - **REQ-DAT-039.3** (*Import & Mapper Apex Parity*): `LegacyImportEngine` and `WorkoutDataMapper.resolveAuthoritativeApex` SHALL compute apexes via `findApexFromPoints(start, points, end)` and forward `workoutPolyline` to `suggestCluster`.

### REQ-DAT-040: TCX Structured DTO Serialization, Parsing Decoupling & Round-Trip Fidelity [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-036`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `tcx/model/`, `TcxSerializer.kt`, `TcxParser.kt`, `TCXFileWriter.kt`, `TcxWorkoutParser.kt`, `TcxCourseParser.kt`, `LegacyImportEngine.kt`
- **Rationale**: Decouple TCX XML generation and parsing from SQLite persistence using strongly typed DTOs, streaming serialization, and schema-compliant round-trip fidelity (`ATT-6040`).
- **Description**:
  - **REQ-DAT-040.1** (*Immutable TCX DTO Models*): The `tcx/model/` package SHALL define immutable Kotlin DTOs covering Garmin `TrainingCenterDatabasev2.xsd` Activity, Course, and `TPX` extension schemas.
  - **REQ-DAT-040.2** (*Streaming Schema-Compliant `TcxSerializer`*): `TcxSerializer` SHALL stream TCX documents in $O(1)$ memory enforcing Garmin v2 element ordering, XML escaping, and integer `<Cadence>` / `<Watts>` / `<RunCadence>` values.
  - **REQ-DAT-040.3** (*Unified `TcxParser` & Extension Fidelity*): `TcxParser` SHALL parse Activities and Courses via `XmlPullParser` for `TcxWorkoutParser`, preserving `att:ActivityExtension` / `att:LapExtension` (`workoutNotes` strictly from `customDescription` when extensions exist) and bracketed `[Name] Description` fallbacks.
  - **REQ-DAT-040.4** (*Lossless TCX Round-Trip & Large-Track Streaming*): Exporting via `TCXFileWriter` and re-parsing via `TcxWorkoutParser` SHALL preserve timestamps, titles, null/non-null notes, laps, and telemetry across 50,000+ trackpoints without `OutOfMemoryError` or main-thread blocking.

### REQ-DAT-041: Repository-Only Engine, Exporter & Migration Layer Database Access (Phase B) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-037`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterEngine.kt`, `LegacyImportEngine.kt`, `StravaUploader.kt`, `FitFileWriter.kt`, `TCXFileWriter.kt`, `WorkoutDeletionHelper.java` (`Dispatchers.IO`)
- **Rationale**: Decouple Phase B engines, exporters, and importers from direct `*DatabaseManager.getInstance()` SQLite singletons via domain repositories.
- **Description**:
  - **REQ-DAT-041.1** (*Cluster & Import Engine Delegation*): `WorkoutClusterEngine` and `LegacyImportEngine` SHALL execute persistence through `WorkoutRepository`, `SportTypesRepository`, `KnownLocationsRepository`, `RoutesRepository`, `WorkoutClusterRepository`, and `ExportStatusRepository`.
  - **REQ-DAT-041.2** (*Exporter & Uploader Delegation*): `StravaUploader`, `FitFileWriter`, `TCXFileWriter`, and `WorkoutDeletionHelper` SHALL delegate database queries and deletions through domain repositories off the main UI thread while preserving existing unit-test constructors.

### REQ-DAT-042: True Repository Encapsulation & SQLite Backdoor Elimination (Phase B Hardening) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-038`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutRepository.kt`, `WorkoutClusterRepository.kt`, `ExportStatusRepository.kt`, `RoutesRepository.kt`, `FitFileWriter.kt`, `TCXFileWriter.kt`, `BaseFileWriter.kt`, `LegacyImportEngine.kt`, `WorkoutDeletionHelper.java`, `StravaUploader.kt`, `WorkoutClusterEngine.kt` (`Dispatchers.IO`, `SQLiteDatabase`)
- **Rationale**: Eliminate public/internal database manager, `SQLiteDatabase`, and `Cursor` getters from repositories and replace them with encapsulated domain streaming and transactional APIs.
- **Description**:
  - **REQ-DAT-042.1** (*Private Database Handle Encapsulation*): `WorkoutRepository`, `WorkoutClusterRepository`, `ExportStatusRepository`, and `RoutesRepository` SHALL keep all internal database managers, helpers, raw database handles, and cursors private with zero public or internal backdoor getters.
  - **REQ-DAT-042.2** (*$O(1)$ Streaming & Domain DTO Queries*): `WorkoutRepository` SHALL expose `streamSamples()` for $O(1)$-heap file export and typed DTO getters (`WorkoutExportHeader`, Strava duplicate metadata, lap summaries) for exporters and uploaders.
  - **REQ-DAT-042.3** (*Transactional Import & Deletion Encapsulation*): `WorkoutRepository` and `ExportStatusRepository` SHALL encapsulate multi-table import transactions and cascade deletions (`deleteWorkoutCascade`, `deleteOldWorkoutsCascade`) internally.
  - **REQ-DAT-042.4** (*Automated Cleanliness Contract Guard*): Automated architectural contract verification SHALL reject cursor or database manager backdoor imports in Phase B callers and zero public repository methods returning cursors or database managers.

### REQ-MIG-052: Multi-Device Incremental Cloud Auto-Import & Local Health Connect / Strava Relay [Verified]
- **Tests**: `TST-MIG-050`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `AutoImportTabContent.kt`, `BackupRestoreViewModel.kt`, `AutoImportManager.kt`, `HealthConnectWorkoutSyncWorker.kt`, `LegacyImportEngine.kt`, `TrainingApplication.java`
- **Rationale**: Automatically forward workouts recorded on secondary devices via Dropbox or Google Drive onto primary devices without blocking cluster dialogs, with optional Health Connect and Strava relays (`ATT-7748`).
- **Description**:
  - **REQ-MIG-052.1** (*Auto-Import Controls & Source Toggles*): `AutoImportTabContent` SHALL expose master/source toggles (`auto_import_enabled`, `auto_import_dropbox`, `auto_import_google_drive`), format selector (`.fit`, `.tcx`, `.gpx`, `all`, defaulting to `.fit`), sync summary, and `"Sync Now"` button.
  - **REQ-MIG-052.2** (*Non-Interactive Deduplicated Cloud Sync*): `AutoImportManager` SHALL run cooldown-gated on app start / workout list display, pre-filter entries against `ExistingWorkoutsSnapshot` before downloading, and import non-interactively without cluster dialogs.
  - **REQ-MIG-052.3** (*Health Connect & Strava Relays + 9-Locale Parity*): Newly auto-imported workouts SHALL trigger `HealthConnectWorkoutSyncWorker` and Strava upload when enabled, with all controls and status strings localized across all 9 locales.

### REQ-MIG-053: Lossless FIT Round-Trip for Workout Metadata, HRV Protocol Tags & Bike Radar Developer Fields [Verified]
- **Tests**: `TST-MIG-051`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FitFileWriter.kt`, `FitWorkoutParser.kt`, `ParsedWorkoutData.kt`, `LegacyImportEngine.kt`
- **Rationale**: Preserve workout title, notes, equipment, method, goal, commute/trainer/race flags, power summaries, and Bike Radar developer fields across `.fit` export and import (`ATT-7747`).
- **Description**:
  - **REQ-MIG-053.1** (*Session Metadata & Standard Power Serialization*): `FitFileWriter` SHALL write `SessionMesg` developer fields `0..7` (`workout_name`, `notes`, `equipment_name`, `method`, `goal`, `is_commute`, `is_trainer`, `is_race`) under `APP_METADATA_DEVELOPER_DATA_ID` alongside standard `normalizedPower`, `trainingStressScore`, `intensityFactor`, and `totalWork`.
  - **REQ-MIG-053.2** (*Metadata & Radar Developer Field Ingestion*): `FitWorkoutParser` and `LegacyImportEngine` SHALL decode `SessionMesg` metadata fields `0..7` and `RecordMesg` radar developer fields (`radar_current`, `radar_total`, `passing_speed`, `passing_distance`, `large_vehicle_count`), resolve equipment by name, and persist radar extrema.

### REQ-MIG-054: Preserve Explicit Strava Upload Opt-Out (`UPLOAD_TO_STRAVA = 0`) During Inferred Identity Application [Verified]
- **Tests**: `TST-MIG-052`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java` (`WorkoutSummariesDatabaseManager.java <= 3,148` LoC)
- **Rationale**: Prevent `applyInferredIdentity()` from overwriting explicit `UPLOAD_TO_STRAVA = 0` import opt-outs with `1` when clusters initialize on an empty `RouteClusters.db`.
- **Description**:
  - **REQ-MIG-054.1** (*Tri-State `UPLOAD_TO_STRAVA` Sentinel Guard*): `WorkoutSummariesDatabaseManager.applyInferredIdentity()` SHALL overwrite `UPLOAD_TO_STRAVA` strictly when the existing row is undecided (`NULL` or `-1`).
  - **REQ-MIG-054.2** (*Explicit Opt-Out/Opt-In & Missing Row Safety*): Explicit `0` opt-outs and `1` opt-ins SHALL remain untouched while updating `SPORT_ID`, `B_SPORT`, and `EQUIPMENT_ID`, executing missing `workoutId` calls as safe no-ops.

### REQ-MIG-055: Thread- & DST-Safe `java.time` ISO-8601 Timestamp Parsing in GPX/TCX Parsers & `BaseExporter` Column Index-0 Contract (`ATT-6045`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-055`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutTimestampParser.kt`, `GpxWorkoutParser.kt`, `TcxWorkoutParser.kt`, `LegacyImportEngine.kt`, `BaseExporter.java` (`Dispatchers.IO`, `SimpleDateFormat` replaced by `DateTimeFormatter`)
- **Rationale**: Eliminate concurrent `SimpleDateFormat` race corruption, DST spring-forward `+1h` shifts, and `BaseExporter` index-`0` rejection (`ATT-6045`).
- **Description**:
  - **REQ-MIG-055.1** (*Immutable `java.time` UTC-Wall-Clock Parsing*): `WorkoutTimestampParser`, `GpxWorkoutParser`, and `TcxWorkoutParser` SHALL parse offset-aware and bare ISO-8601 timestamps and lap durations using immutable thread-safe `java.time` formatters in UTC without DST shifts, returning malformed strings unchanged.
  - **REQ-MIG-055.2** (*`BaseExporter` Index-0 Contract & Dead Field Removal*): `BaseExporter.myGetStringFromCursor()` and `myGetBooleanFromCursor()` SHALL accept column index `0` (`if (index < 0)`), omitting unused `LegacyImportEngine.tcxTimeFormat` while preserving `ExportStatusDatabaseManager.getDatabase()`.

### REQ-MIG-058: FIT Epoch Lap Lookup & `APP_ID`-Scoped Developer Fields, Allocation-Free HRV Timestamps, GPX Peak `maxSpeed`/XML Escaping & Numeric Health Connect Calories (`ATT-8127`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-058`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `FitWorkoutParser.kt`, `FitFileWriter.kt`, `HrvPostWorkoutRecomputer.kt`, `WorkoutTimestampParser.kt`, `GpxWorkoutParser.kt`, `GPXFileWriter.java`, `HealthConnectRecordMapper.kt` (`SimpleDateFormat` replaced by `DateTimeFormatter`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminate per-sample string-date parsing in FIT/HRV, isolate Garmin FIT developer fields by `applicationId`, compute true peak lap `maxSpeed` in GPX, XML-escape GPX headers, and read numeric calories in Health Connect (`ATT-8127`).
- **Description**:
  - **REQ-MIG-058.1** (*Epoch FIT Lap Matching & `APP_ID`-Scoped Developer Fields*): `FitWorkoutParser` SHALL match record `LAP_NR` via numeric `Long` epoch binary search/reverse scan and decode radar/metadata developer fields strictly when bound to `RADAR_DEVELOPER_DATA_APP_ID`/`LEGACY_RADAR_DEVELOPER_DATA_APP_ID` or `APP_METADATA_DEVELOPER_DATA_ID`, ignoring foreign Connect-IQ fields.
  - **REQ-MIG-058.2** (*Allocation-Free HRV & Sub-Second GPX `maxSpeed`*): `HrvPostWorkoutRecomputer` SHALL parse timestamps using static UTC `DateTimeFormatter` instances while `GpxWorkoutParser` computes `ParsedLap.maxSpeed` from peak valid trackpoint/segment speed (`0.0..100.0` m/s) rather than lap average speed.
  - **REQ-MIG-058.3** (*XML-Escaped GPX Export & Numeric Health Connect Calories*): `GPXFileWriter` SHALL XML-escape `creator`, `<name>`, and `<desc>` without querying `LapsDatabaseManager`, reading numeric `workoutData.calories` in `HealthConnectRecordMapper` without scraping formatted UI strings.

### REQ-MIG-060: Silent Default Route Cluster Creation Named After First Workout & Opt-In Import Prompting (`ATT-9013`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-060`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `TuningPreferencesDataStore.kt`, `TrainingApplication.java`, `ClusterTuningContent.kt`, `ClusterTuningSection.kt`, `AdvancedTuningScreen.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`, `WorkoutClusterEngine.kt`, `LegacyImportEngine.kt`, `res/values*/strings_auto_import.xml` (9 locales)
- **Localization Parity**: Added `cluster_tuning_ask_on_new_import_label` and `cluster_tuning_ask_on_new_import_summary` across all 9 locales.
- **Rationale**: Avoid stalling bulk archive imports on hundreds of modal cluster-naming prompts by silently auto-creating collision-safe clusters unless the athlete opts into prompting (`ATT-9013`).
- **Description**:
  - **REQ-MIG-060.1** (*Opt-In Cluster Prompt Preference & 9-Locale Toggle*): `TuningPreferencesDataStore` SHALL default `askOnNewClusterDuringImport` to `false`, exposed via a 9-locale `TuningToggleItem` in `PreImportTuningBottomSheet` and `ClusterTuningSection`.
  - **REQ-MIG-060.2** (*Silent Auto-Cluster Creation & Opt-In Prompting*): When `suggestCluster` returns `null` and `askOnNewClusterDuringImport == false` (or in background `AutoImportManager`), ingestion SHALL call `WorkoutClusterEngine.createAutoClusterFromImport` with collision-safe naming while preserving `ClusterNamingDialog` when opted in for manual/archive imports.

### REQ-MIG-061: Consolidated Streaming TCX/GPX/FIT Parsers, Shared HRV rMSSD Utility, Zip-Slip-Hardened Cloud/ZIP Auto-Import & Single-Unzip `.attbackup` Staging (`ATT-8135`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-061`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TcxParser.kt`, `GpxTrackpointParser.kt`, `WorkoutParser.kt`, `HrvRmssdCalculator.kt`, `SecureZipExtractor.kt`, `CloudWorkoutSourceScanner.kt`, `AutoImportManager.kt`, `LegacyImportEngine.kt`, `BackupOrchestrator.kt`, `BackupWorker.kt`, `ImportEngine.kt`, `BackupRestoreViewModel.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Consolidate streaming TCX/GPX/FIT parsers, centralize HRV rMSSD calculation, close Zip-Slip/backoff gaps in cloud auto-import, unify cloud bulk recovery and backup orchestration, and eliminate double `.attbackup` unzipping (`ATT-8135`).
- **Description**:
  - **REQ-MIG-061.1** (*Direct Streaming Parsers & `WorkoutParser` Interface*): `TcxParser` and `GpxTrackpointParser` SHALL stream directly into `TcxWorkoutParser`, `TcxCourseParser`, `GpxWorkoutParser`, and `GpxRouteImporter` via the shared `WorkoutParser` interface without intermediate trackpoint lists.
  - **REQ-MIG-061.2** (*Canonical `HrvRmssdCalculator`*): Live rolling (`minValidPairs = 10`), post-workout (`3`), resting (`1`), and raw rMSSD calculations SHALL delegate to pure-JVM `HrvRmssdCalculator`.
  - **REQ-MIG-061.3** (*Zip-Slip-Hardened Cloud/ZIP Pipeline*): `SecureZipExtractor.extractWorkoutArchive`, `CloudWorkoutSourceScanner`, `AutoImportManager`, and `LegacyImportEngine` SHALL enforce normalized boundary, null-byte, symlink, and zip-bomb checks with `RateLimitException` backoff across all cloud downloads and `.zip` entries.
  - **REQ-MIG-061.4** (*Consolidated Bulk Cloud Recovery & Orchestration*): `LegacyImportEngine` and `BackupRestoreViewModel` SHALL share one bulk cloud recovery pipeline alongside unified `BackupOrchestrator` scheduled/manual cloud backups.
  - **REQ-MIG-061.5** (*Single-Unzip `.attbackup` Staging Reuse*): `ImportEngine` and `BackupRestoreViewModel` SHALL reuse `analyzeBackupToStaging` via `StagedBackupSession` so `.attbackup` archives unzip once with guaranteed staging cleanup.

### REQ-MIG-062: Lightweight `PathPreviewMap` in `ClusterNamingDialog`, Bounded Marker Descriptor Reuse & Hoisted/Memoized Polyline Station Sampling in `WorkoutClusterEngine` (`ATT-9019`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-062`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `ImportBackupTabsScreen.kt`, `MapUtils.kt`, `PathPreviewMap.kt`, `WorkoutClusterCorridorDetector.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt` (`@JvmOverloads`, `WorkoutClusterEngine.kt <= 1,635`, `ImportBackupTabsScreen.kt <= 1,500`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminate `23–46 MB` LOS bitmap churn and redundant polyline station decoding during bulk cluster scoring and `ClusterNamingDialog` presentations (`ATT-9019`).
- **Description**:
  - **REQ-MIG-062.1** (*Lite-Mode `PathPreviewMap` & Cached Marker Descriptors*): `ClusterNamingDialog` SHALL render tracks using lightweight `PathPreviewMap` while `createSensorMarker` reuses non-null `BitmapDescriptor` entries from a bounded thread-safe LRU cache.
  - **REQ-MIG-062.2** (*Hoisted Station Sampling & Invalidated Cluster Preview Cache*): `WorkoutClusterEngine.scoreClusters` SHALL sample `workoutPolyline` at most once per call and reuse decoded cluster preview stations from a bounded cache invalidated on every cluster mutation with identical similarity scores.

### REQ-MIG-063: Duplicate Workout Missing Sensor Stream & RR Interval Merge [Verified]
- **Tests**: `TST-MIG-063`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `FitWorkoutParser.kt`, `WorkoutSensorMergeRepository.kt`, `WorkoutSensorMergeEngine.kt`, `ExistingWorkoutsSnapshot.kt`, `LegacyImportEngine.kt`, `BulkImportBatchContext.kt`, `BackupRestoreViewModel.kt`, `StravaBulkExportImporter.kt`, `AutoImportManager.kt`, `strings.xml`, `strings_auto_import.xml` (`SQLiteDatabase`)
- **Rationale**: Merge complementary missing sensor streams and RR intervals from cross-format dual-device recordings (such as `.fit` over `.tcx`/`.gpx`/`TRACKED`) into finished workouts while keeping existing telemetry and user-curated metadata untouched (`ATT-9778`).
- **Description**:
  - **REQ-MIG-063.1** (*Format-Aware Fast-Skip & Finished Duplicate Resolution*): `ExistingWorkoutsSnapshot.canFastSkip` SHALL fast-skip strictly when `WorkoutSource` matches (paired with UTC `FitWorkoutParser` timestamps), resolving only finished (`FINISHED = 1`) target workouts inside `importMutex` via `WorkoutSensorMergeRepository.findMatchingWorkout`.
  - **REQ-MIG-063.2** (*All-or-Nothing Missing Stream Detection & `±2 s` Alignment*): `WorkoutSensorMergeEngine` SHALL align incoming samples onto existing rows within `±2,000 ms` strictly for eligible sensor columns having zero non-null values (atomic `LATITUDE`+`LONGITUDE` pair; never modifying partial streams or structural columns), returning `DUPLICATE_SKIPPED` with zero DB writes when nothing qualifies.
  - **REQ-MIG-063.3** (*Atomic Sample & RR Persistence with Rollback*): `WorkoutSensorMergeRepository` SHALL add absent `SensorType` columns and update matched rows transactionally, and insert missing RR intervals (`WorkoutRr.db`) with HRV recomputation and column rollback on RR failure.
  - **REQ-MIG-063.4** (*Metadata-Preserving Analytics, Export Invalidation & `ImportStatus.MERGED` Reporting*): Merged workouts SHALL preserve all user-curated metadata, recalculate summary extrema/analytics/GPS polyline/bounds/clusters, invalidate strictly derived `ExportType.FILE` caches, emit reactive refreshes, and report distinct imported, merged (`ImportStatus.MERGED`), and skipped counts across all 9 locales without re-triggering `HealthConnectWorkoutSyncWorker`.

### REQ-MIG-064: GPX / Workout Import Cold-Start Timestamp Outlier Sanitization & Gap-Bounded `timeActive_s` (`ATT-9820`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-064`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutTimestampSanitizer.kt`, `ParsedWorkoutData.kt`, `GpxWorkoutParser.kt`, `TcxWorkoutParser.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt` (`ContentValues`, `LegacyImportEngine.kt <= 1,500` LoC)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Strip stale GPS cold-start prefix timestamps (e.g. 2011 -> 2013 jumps) and compute gap-bounded active moving time (`<= 300 s` gaps) for GPX and timer-less TCX/FIT imports (`ATT-9820`).
- **Description**:
  - **REQ-MIG-064.1** (*Cold-Start Prefix Outlier Stripping*): `WorkoutTimestampSanitizer` SHALL strip isolated stale leading trackpoint prefixes (`<= 5` samples spanning `<= 120 s` separated by `>= 4 h` or `>= 24 h` jump) and re-anchor `firstTime`, `lastTime`, and initial lap timestamps onto the authentic track.
  - **REQ-MIG-064.2** (*Gap-Bounded `timeActive_s` & Parser Integration*): For GPX and timer-less TCX/FIT laps, `WorkoutTimestampSanitizer` SHALL sum monotonic deltas `<= 300,000 ms` into `activeTimeSeconds` and persist sanitized `TIME_ACTIVE_s`, UTC `TIME_TOTAL_s`, and `SPEED_AVERAGE_mps` in `LegacyImportEngine` while leaving explicit TCX/FIT timers unchanged.

### REQ-MIG-068: Streaming Legacy TCX Missing Opening `<Lap><Track>` Header Repair (`ATT-10640`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-068`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TcxParser.kt`, `LegacyTcxLapRepairInputStream.kt`, `TcxWorkoutParser.kt`, `StravaBulkExportImporter.kt`, `TCXFileWriter.kt` (bounded $O(1)$-memory streaming `InputStream` prefix wrapper after `stripBomAndLeadingWhitespace`, XML attribute escaping, multi-`<Activity>` state reset)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Repair legacy aTrainingTracker TCX archives returned verbatim in Strava bulk exports where `<Activity><Id>...</Id>` is followed immediately by `<Trackpoint>` with missing opening `<Lap>`/`<Track>` tags while closing `</Track></Lap>` tags remain present (`ATT-10640`).
- **Description**:
  - **REQ-MIG-068.1** (*O(1)-Memory Streaming Header Repair*): `TcxParser.parseStreaming()` SHALL wrap the BOM-stripped `InputStream` in a bounded-memory streaming repair filter that injects `<Lap StartTime="..."><Track>` (XML-escaping `<Id>`, or `<Lap><Track>` when `<Id>` is absent or blank) immediately before the first `<Trackpoint` inside an `<Activity>` lacking an intervening `<Lap` or `<Track` opening tag while preserving `REQ-MIG-061.1` constant-memory streaming.
  - **REQ-MIG-068.2** (*Multi-Lap, Multi-Activity & XML Edge-Case Resilience*): The streaming repair filter SHALL reset per-`</Activity>` state, tolerate XML comments, CDATA sections, whitespace, namespace prefixes, and element attributes before `<Trackpoint>`, enforce `<Trackpoint` tag boundaries without matching `<Trackpoints>`, preserve trailing `<Notes>`, `<Creator>`, `<Author>`, and `<att:ActivityExtension>` elements, and leave valid `<Lap><Track>`, multi-lap continuations, and `<Course>` streams unmodified.
  - **REQ-MIG-068.3** (*Workout Telemetry, Active-Time & Strava Bulk Import Parity*): `TcxWorkoutParser` and `StravaBulkExportImporter` SHALL ingest repaired legacy single-lap and multi-lap TCX streams with `inLap == true`, preserving all trackpoint sensor telemetry and computing active time via `WorkoutTimestampSanitizer` when `<TotalTimeSeconds>` is absent.
  - **REQ-MIG-068.4** (*Current `TCXFileWriter` Lap-0 Export Invariant*): `TCXFileWriter` SHALL emit explicit opening `<Lap>` and `<Track>` tags prior to `<Trackpoint>` elements for 0-based initial laps (`lap_nr = 0`).
- **Invariants**: Valid TCX activity files, `<Course>` route files (`TcxCourseParser`), UTF-8 multi-byte character boundaries, BOM/leading-whitespace tolerance (`REQ-MIG-048.2`), and zero intermediate trackpoint DTO allocations (`REQ-MIG-061.1`) remain unchanged; zero `strings*.xml` edits.

### REQ-MIG-070: Truly Incremental, Newest-First & Foreground-Triggered Cloud Auto-Import (Live Sync) (`ATT-10859`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-070`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `AutoImportManager.kt`, `AutoImportSyncStateStore.kt`, `AutoImportForegroundObserver.kt`, `CloudWorkoutSourceScanner.kt`, `GoogleDriveClient.kt`, `GoogleDriveQueryBuilder.kt`, `TrainingApplication.java` (`ProcessLifecycleOwner` `ON_START`, `Mutex` single-flight guard, `Dispatchers.IO`, atomic `noBackupFilesDir` JSON store, zero periodic `WorkManager`, `TrainingApplication.java <= 2,050` LoC)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminate multi-minute full cloud re-listings and repeated cross-format/ZIP re-downloads in Live Sync Auto-Import, deliver newly exported workouts first, and trigger cooldown-throttled sync automatically when returning to the foreground (`ATT-10859`, refining `REQ-MIG-052`, `REQ-DAT-030`, `REQ-MIG-061`, and `REQ-MIG-063`).
- **Description**:
  - **REQ-MIG-070.1** (*Incremental Google Drive Watermark Listing*): During steady-state cloud Auto-Import, the Google Drive listing query SHALL filter non-folder children by `modifiedTime` greater than the persisted server-clock watermark minus a `10 min` safety overlap while preserving subfolder traversal and ordering by `modifiedTime` descending, falling back to a full listing only when no watermark exists or after invalidation and advancing the watermark solely after a complete zero-failure source scan.
  - **REQ-MIG-070.2** (*Incremental Dropbox Cursor Listing & Reset Recovery*): During steady-state cloud Auto-Import, Dropbox discovery SHALL persist per-path folder cursors, query deltas via `listFolderContinue` ignoring non-file entries such as folders and deletions, commit updated cursors solely after a complete zero-failure source scan, and reset the path cursor to fall back to a full `listFolder` listing upon a Dropbox cursor-reset error.
  - **REQ-MIG-070.3** (*Persisted Processed Remote-File Ledger & Cache Invalidation*): Cloud Auto-Import SHALL persist a bounded device-local processed ledger keyed by `(source, remoteFileId)` with remote `modifiedTime` or `rev` version metadata, skipping unchanged previously evaluated files (including cross-format `TRACKED` vs `.fit`/`.tcx`/`.gpx` and `.zip` archives) prior to download, re-evaluating entries whose remote version changes, omitting transiently failed entries, and clearing the corresponding source ledger and sync watermark or cursor upon cloud account disconnect, account switch, or Auto-Import format change.
  - **REQ-MIG-070.4** (*Newest-First Live Sync Ordering & Bulk Import Preservation*): Cloud Auto-Import SHALL process candidate remote entries newest-first ordered by remote modification timestamp descending with case-insensitive filename descending tie-breaking while preserving oldest-first ascending ordering and cross-format sensor merging for full Bulk Import.
  - **REQ-MIG-070.5** (*Foreground-Resume Auto-Import Trigger & Cooldown Throttling*): When Auto-Import is enabled with at least one connected cloud source, transitioning the application to the foreground SHALL invoke `AutoImportManager.triggerSyncIfNeeded` honoring the `15 min` cooldown interval and single-flight synchronization guard without scheduling periodic background timers.
- **Invariants**: `LegacyImportEngine` Bulk Import oldest-first ordering (`CloudWorkoutSourceScanner.deduplicateAndSort`) and cross-format merge (`ExistingWorkoutsSnapshot.canFastSkip`, `REQ-MIG-063`) remain strictly unchanged; Zip-Slip/traversal protections (`REQ-MIG-061.3`) remain intact; device-local sync state is excluded from `.attbackup` and Android Auto Backup; zero `strings*.xml` edits.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Extends `[Verified]` `REQ-MIG-052`, `REQ-DAT-030`, `REQ-MIG-061`, and `REQ-MIG-063` across `AutoImportManager.kt`, `CloudWorkoutSourceScanner.kt`, `GoogleDriveClient.kt`, and `GoogleDriveQueryBuilder.kt`.
2. *Historical Origin & Commit Trace*: `ATT-7748` (`REQ-MIG-052`), `ATT-8135` (`43b95a58`, `REQ-MIG-061.3`), `ATT-9778` (`REQ-MIG-063.1`), and `ATT-10445` (`8e7c5866`).
3. *Root Reason for Existing Formulation*: Same-source `canFastSkip()` ensured Bulk Import evaluates cross-format `.fit` sensor merges over `TRACKED`/`TCX`/`GPX`, while ascending sort preserved chronological training-load history during full migrations.
4. *Preservation of Core Invariants*: Full Bulk Import retains ascending sort and cross-format `canFastSkip()` untouched; Auto-Import evaluates unseen or modified cross-format files once and skips unchanged remote versions in $O(1)$ via its own persisted ledger.

### REQ-MIG-071: Guided Strava Bulk Export Request Sheet & Browser-Only Account Settings Launcher (`ATT-10637`, `ATT-10904`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-071`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ImportBackupTabsScreen.kt`, `StravaBulkExportGuideBottomSheet.kt`, `StravaBulkExportBrowserLauncher.kt`, `AndroidManifest.xml` (`<queries>` browser visibility), `strings_migration.xml` (`ImportBackupTabsScreen.kt <= 1,500` LoC, `AppModalBottomSheet`, `CustomTabsIntent` / `CATEGORY_APP_BROWSER` excluding `com.strava`)
- **Localization Parity**: `9/9 locales` (`en, de, es, fr, it, ja, nl, pl, pt`) in `app/src/main/res/values*/strings_migration.xml` (zero inline Unicode emojis)
- **Rationale**: Remove onboarding friction for athletes migrating history via *Import Strava Bulk Export (ZIP)* (`REQ-MIG-048`), since Strava does not offer bulk export in its mobile app and hosts web account export at `https://www.strava.com/account` under *Download or Delete Your Account* (`ATT-10637`, updated from dead `/settings/account` in `ATT-10904`).
- **Description**:
  - **REQ-MIG-071.1** (*Import Card Secondary Guidance Action*): `StravaArchiveImportCard` on the *Import* tab SHALL display a secondary guidance action alongside the *Select Strava Archive (ZIP)* button that opens the Strava bulk export guidance sheet without interfering with an active import job and without duplicating the entry point into `StravaSettingsDialog` or `TipsGuideScreen`.
  - **REQ-MIG-071.2** (*Three-Step Guidance Bottom Sheet & Non-Deletion Reassurance*): Tapping the guidance action SHALL open a modal guidance sheet displaying three numbered steps directing the athlete to `strava.com/account` and *Download or Delete Your Account → Get Started → Request Your Archive*, an explicit reassuring note that requesting the archive does not delete the Strava account, instructions to save the emailed `.zip` archive and select it via *Select Strava Archive (ZIP)*, a primary *Open Strava in Browser* CTA, and a secondary *Close* CTA.
  - **REQ-MIG-071.3** (*Browser-Only Launch Guard Excluding `com.strava`*): Tapping *Open Strava in Browser* SHALL launch `https://www.strava.com/account` via a web browser or Custom Tab explicitly excluding `com.strava` so Android App Links do not hijack the URL into the Strava mobile app.
  - **REQ-MIG-071.4** (*Crash-Safe Fallback & Missing-Browser Toast*): Browser launch attempts SHALL catch `ActivityNotFoundException` and `SecurityException`, falling back cleanly to a generic `ACTION_VIEW` browser intent and displaying a localized error Toast (`https://www.strava.com/account` fallback URL) when no web browser is available without crashing.
  - **REQ-MIG-071.5** (*Nine-Language Localization Parity*): All user-facing button, bottom sheet, step, non-deletion note, and fallback Toast strings SHALL be localized across all 9 supported application locales (`en, de, es, fr, it, ja, nl, pl, pt`) with consistent `strava.com/account` URLs, zero inline Unicode emojis, and zero mid-word wrapping in compact/stress locales.
- **Invariants**: `StravaArchiveImportCard` remains declared in `ImportBackupTabsScreenKt`; `ImportBackupTabsScreen.kt` stays `< 1,500` LoC with zero `*DatabaseManager` references; `REQ-MIG-048.1`–`.4` ZIP ingestion, `REQ-UI-458` action-verb card titles, `StravaSettingsDialog`, and `TipsGuideScreen` remain untouched.

### REQ-MIG-073: Zero-Basing Non-Zero Initial Distance Offsets on TCX/GPX/FIT Import & Idempotent Local DB Backfill (`ATT-10735`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-073`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutDistanceNormalizer.kt` (new pure-JVM helper), `TcxWorkoutParser.kt`, `GpxWorkoutParser.kt`, `FitWorkoutParser.kt`, `GpxTrackpointParser.kt`, `WorkoutTimestampSanitizer.kt`, `LegacyImportEngine.kt`, `WorkoutSensorMergeRepository.kt`, `DistanceOffsetBackfillHelper.kt` (new DB-only helper, `0` `.ui.*` imports), `DatabaseBackfillManager.kt`, `WorkoutMmpRepositoryHelper.kt`, `MigrationEngine.kt`, `ImportEngine.kt` (`filesDir` markers `distance_offset_backfill_v1.done` and `distance_offset_backfill_after_restore.flag`; `0` schema version changes; `WorkoutRepository.kt` `+0` LoC)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Legacy TCX/GPX/FIT exports (including older aTrainingTracker builds and Strava Bulk Export archives) embed un-zeroed cumulative sensor distance accumulators on the first trackpoint and in `<Lap><DistanceMeters>` headers (e.g., `203.47 km -> 210.81 km` producing `210.81 km` and `261 km/h` average speed), corrupting imported summaries, lap distances, elevation-profile distance streams, and already-imported local workout history (`ATT-10735`).
- **Description**:
  - **REQ-MIG-073.1** (*Uniform Pure-JVM Import Distance Zero-Basing & Zero-Origin Invariance*): TCX, GPX, and FIT workout ingestion SHALL normalize cumulative sample distances to start at `0.0 m` by subtracting the initial finite distance offset across all trackpoints (clamped to `>= 0.0 m`) whenever the first trackpoint carries a positive distance (`> 0.0 m`) or the first non-null sample distance following missing opening distances is `>= 50.0 m` (or follows stripped cold-start outlier samples), while leaving zero-origin files (`0.0 m`), lap-only files lacking sample distances, and sub-`50.0 m` genuine post-null first-sample steps byte/value-identical.
  - **REQ-MIG-073.2** (*Consistent Multi-Lap Partition, Summary Totals, Speed Extrema & Anchor-Preserving Distance Stream*): Whenever an imported workout is zero-based, the import pipeline SHALL discard inflated lap header distances, partition per-lap distances monotonically from the zero-based sample stream so lap distances sum to the corrected total workout distance, recompute `distanceTotal_m`, `speedAverage_mps` (`distanceTotal_m / timeActive_s`), and `ExtremumValues` `SPEED_mps` `AVG` before sport inference, and encode `distanceStream` starting at `0.0 m` and ending at the final zero-based distance.
  - **REQ-MIG-073.3** (*One-Time Idempotent Off-Main-Thread Local DB Backfill & Post-Restore Re-Trigger*): A background database backfill running off the Main thread on app startup, full `.attbackup` restore, and incremental `.attbackup` merge SHALL identify historical workouts whose first non-null `WorkoutSamples` `DISTANCE_m` value is `>= 50.0 m` (falling back to summary `distanceStream` only when no sample table exists and the opening value is both `>= 50.0 m` and exceeds `1.5x` the first step delta), transactionally repair `WorkoutSummaries` (`distanceTotal_m`, `speedAverage_mps`, `distanceStream`, and aligned `altitudeStream`), `ExtremumValues` (`SPEED_mps` `AVG` and any existing `PACE_spm` `AVG`), `Laps`, and `WorkoutSamples` (`DISTANCE_m` and any offset device-attributed `DISTANCE_m (...)` columns) in crash-safe order, and execute as a strict no-op on subsequent runs.
  - **REQ-MIG-073.4** (*Non-Destructive Preservation of Zero-Distance Stubs & Healthy Live Workouts*): The local database backfill SHALL preserve workouts whose zero-based distance becomes `0.0 m` non-destructively in `WorkoutSummaries`, `Laps`, and `WorkoutSamples` with `distanceTotal_m = 0.0` and `speedAverage_mps = 0.0` without deleting any workout row while leaving live-recorded and previously imported healthy workouts whose first sample distance is `0.0 m` or `< 50.0 m` untouched.
- **Invariants**: Normal `0.0 m`-origin TCX/GPX/FIT files and lap-only summary fixtures remain byte/value-identical; live workout recording distance accumulators remain unchanged; `StreamSummaryCalculator.subsampleLegacyStride` retains its existing signature and behavior; zero `strings*.xml` edits and zero SQLite `DB_VERSION` bumps.
- **Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)**:
  1. *Original Requirement ID & Target*: Extends `[Verified]` `REQ-MIG-038`, `REQ-MIG-061`, and `REQ-MIG-064` across `TcxWorkoutParser.kt`, `GpxWorkoutParser.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`, and `DatabaseBackfillManager.kt`.
  2. *Historical Origin & Commit Trace*: `REQ-MIG-061` (`ATT-8135`) consolidated streaming workout parsers; `REQ-MIG-064` (`ATT-9820`, `f13c6a1e`) added `WorkoutTimestampSanitizer` for opening cold-start timestamp outliers.
  3. *Root Reason for Existing Formulation*: Streaming ingestion preserved exact raw sensor samples and lap totals without DOM allocation overhead while sanitizing opening timestamp anomalies.
  4. *Preservation of Core Invariants*: Zero-origin files remain untouched via immediate no-op short-circuit; `WorkoutTimestampSanitizer` active-time rules, multi-lap ordering, and live recording accumulators remain 100% preserved.

---

## 4. Multi-Format Export, Strava Upload & Health Connect Sync
*Garmin FIT radar/cycling-dynamics/running-dynamics serialization, CSV nested-parentheses column parsing, binary FIT Strava upload migration, Strava error/photo/radar-summary handling, and Health Connect status tracking.*

### REQ-EXP-042: Garmin FIT Radar Threat Alert Events & MyBikeTraffic Developer Fields [Verified]
- **Tests**: `TST-EXP-042`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FitFileWriter.kt`
- **Rationale**: Provide Garmin FIT `Event.RADAR_THREAT_ALERT` events and MyBikeTraffic-compatible `RecordMesg` developer fields for cycling radar analytics platforms.
- **Description**:
  - **REQ-EXP-042.1** (*Native FIT Radar Threat Event*): Upon detecting an overtaking vehicle pass ($\Delta \text{RADAR\_VEHICLE\_COUNT} > 0$), `FitFileWriter` SHALL emit a FIT `EventMesg` (`Event.RADAR_THREAT_ALERT`, `EventType.MARKER`) carrying threat count, peak threat level, and peak closing speed.
  - **REQ-EXP-042.2** (*MyBikeTraffic Developer Fields*): `FitFileWriter` SHALL declare and populate FIT V2.0 `RecordMesg` developer fields (`radar_current`, `radar_total`, `passing_speed`, `passing_speed_abs`) for radar workouts while omitting them cleanly on non-radar workouts.

### REQ-EXP-043: Standard Garmin FIT Pedal Power Balance, Torque Effectiveness & Pedal Smoothness Serialization and Lossless Round-Trip [Verified]
- **Tests**: `TST-EXP-043`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FitFileWriter.kt`, `FitWorkoutParser.kt`, `WorkoutExportHeader.kt`, `WorkoutRepository.kt`
- **Rationale**: Export and re-import bilateral cycling pedal power balance, torque effectiveness, and pedal smoothness in standard Garmin FIT fields (`REQ-DAT-042.2`, `REQ-CON-022`).
- **Description**:
  - **REQ-EXP-043.1** (*$O(1)$ Cycling Dynamics Stream Projection*): `WorkoutSampleRecord` and `WorkoutRepository.streamSamples()` SHALL stream `PEDAL_POWER_BALANCE`, `TORQUE_EFFECTIVENESS_L`, `TORQUE_EFFECTIVENESS_R`, `PEDAL_SMOOTHNESS_L`, `PEDAL_SMOOTHNESS_R`, and `PEDAL_SMOOTHNESS` in $O(1)$ heap memory.
  - **REQ-EXP-043.2** (*Record, Lap & Session FIT Encoding*): `FitFileWriter` SHALL encode `LeftRightBalance` (7-bit right-pedal percentage on `RecordMesg`), `LeftRightBalance100` (0.01% resolution on `LapMesg`/`SessionMesg`), and torque effectiveness / pedal smoothness fields, leaving absent sensors unset (`null`).
  - **REQ-EXP-043.3** (*Lossless FIT Ingestion*): `FitWorkoutParser` SHALL decode `LeftRightBalance`, torque effectiveness, and pedal smoothness fields back into `bufferedSamples` and `foundSensors` without L/R inversion.

### REQ-EXP-049: Metadata Column Short-Circuit and Nested-Parentheses `SensorType` Parsing in `CSVFileWriter` (`ATT-9245`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-049`
- **System Requirement(s)**: Derived (SW-only) — Internal CSV writer column-name classification without altering external file schemas or cloud APIs.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `CSVFileWriter.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminate `IllegalArgumentException` stack-trace noise on `_id`/`time` columns and misparsing of nested parentheses in device-attributed sensor names (`ATT-9245`).
- **Description**:
  - **REQ-EXP-049.1** (*Metadata Column Short-Circuit*): `CSVFileWriter.doExport()` SHALL classify `_id` and `time` directly as unsourced `SensorValueType.STRING` metadata columns prior to `SensorType` enum lookups.
  - **REQ-EXP-049.2** (*First-Delimiter `SensorType` Extraction*): For device-attributed columns (`<SensorType> (<DeviceName>)`), `CSVFileWriter` SHALL extract the `SensorType` prefix before the first `" ("` delimiter so nested parentheses (e.g., `ALTITUDE (Topografische Höhe (DEM))`) resolve cleanly to `SensorType.ALTITUDE`.

### REQ-EXP-051: Native Binary FIT Pipeline for Strava Uploads, Creator Metadata & Legacy TCX Queue Fallback (`ATT-8082`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-051`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `FileFormat.java`, `ExportManager.java`, `FitFileWriter.kt`, `StravaUploader.kt` (`FitFileWriter.kt <= 1,500`, `StravaUploader.kt <= 1,500`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Migrate Strava activity uploads from legacy `.tcx` to compact binary `.fit` preserving temperature, pedal dynamics, HRV RR intervals, and radar fields while keeping pre-upgrade `.tcx` queues restorable (`ATT-8082`).
- **Description**:
  - **REQ-EXP-051.1** (*`FileFormat.STRAVA` Binary FIT Configuration*): `FileFormat.STRAVA` SHALL use `".fit"` and `"application/vnd.ant.fit"` (`isDerivedExportFile() == true`) while keeping `FileFormat.TCX` unchanged.
  - **REQ-EXP-051.2** (*FIT Routing & Legacy `.tcx` Invalidation*): `ExportManager` SHALL route `(FILE, STRAVA)` to `FitFileWriter` and `(COMMUNITY, STRAVA)` to `StravaUploader` while `invalidateWorkoutExport` deletes both `Strava/<fileBaseName>.fit` and residual `Strava/<fileBaseName>.tcx` and preserves `files/raw_sensor/*`.
  - **REQ-EXP-051.3** (*Creator Metadata & Selective-Upload Gating*): `FitFileWriter` SHALL emit `"aTrainingTracker"` creator metadata (`FileIdMesg`, `DeviceInfoMesg`) and gate `HrvMesg`, cycling pedal dynamics, and summaries on Strava selective-upload flags when `fileFormat == FileFormat.STRAVA`.
  - **REQ-EXP-051.4** (*FIT Upload & Pre-Upgrade `.tcx` Fallback*): `StravaUploader` SHALL prefer non-empty `Strava/<fileBaseName>.fit` (`data_type = "fit"`) and fall back to existing `Strava/<fileBaseName>.tcx` (`data_type = "tcx"`) while keeping `doUpdate`, radar, PR, and photo sync intact.

### REQ-EXP-054: Unified Running Dynamics Domain, SQLite Persistence (`Laps.db` v4) & Lossless Garmin FIT Round-Trip (`ATT-8191`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-054`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SensorType.java`, `SensorSubCategory.java`, `ActivityType.java`, `DeviceType.java`, `MyHelper.java`, `RunningDynamicsMath.kt`, `VerticalOscillationFormatter.kt`, `GroundContactBalanceFormatter.kt`, `StepLengthFormatter.kt`, `VerticalRatioFormatter.kt`, `LapRunningDynamics.kt`, `LapsDatabaseManager.java`, `LapData.kt`, `ImportEngine.kt`, `WorkoutRepository.kt`, `FitRunningDynamicsCodec.kt`, `FitFileWriter.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`, `TCXFileWriter.kt`, `TrackerService.java` (`@JvmOverloads`, `WorkoutSummariesDatabaseManager <= 3,148`, `WorkoutSamplesDatabaseManager <= 1,500`, `WorkoutRepository <= 5,110`, `TrackerService <= 3,220`)
- **Localization Parity**: `9/9` locales in `strings_cockpit.xml` & `strings_devices.xml`
- **Rationale**: Unify all 5 Running Dynamics metrics (`VO`, `GCT`, `GCT Balance`, `Step Length`, `Vertical Ratio`), 1-Hz/lap/summary SQLite persistence (`Laps.db` v4), and lossless FIT SDK round-trip (`ATT-8191`).
- **Description**:
  - **REQ-EXP-054.1** (*5-Metric Running Dynamics Taxonomy & 9-Locale Formatters*): `SensorSubCategory.RUNNING_DYNAMICS`, `SensorType` (preserving ordinals `0..67` and appending `GROUND_CONTACT_BALANCE`, `STEP_LENGTH`, `VERTICAL_RATIO`), metric/imperial formatters (`cm`/`in`, `ms`, `% L / % R` within `0.0..100.0`, `m`/`ft`, `%`), `ActivityType.RUN_SPEED_AND_CADENCE`, and `DeviceType.RUN_SPEED` mappings SHALL operate with 9-locale parity.
  - **REQ-EXP-054.2** (*Automatic `VERTICAL_RATIO` Derivation*): `RunningDynamicsMath.deriveVerticalRatioPct()` SHALL derive `voCm / stepLengthM` within physiological bounds whenever VO and Step Length exist without explicit VR.
  - **REQ-EXP-054.3** (*1-Hz, Summary & `Laps.db` v4 Persistence*): `WorkoutSamples.db`, `WorkoutSummaries` extrema, `LapsDbHelper` (`DB_VERSION >= 4` symmetrical `onCreate`/`onUpgrade`), `LapData`, and `ImportEngine` SHALL persist and merge all 5 RD metrics without `.ui.*` imports in `LapsDatabaseManager`.
  - **REQ-EXP-054.4** (*Lossless FIT Round-Trip & Multi-Lap Index Integrity*): `FitRunningDynamicsCodec`, `FitFileWriter`, `FitWorkoutParser`, `LegacyImportEngine`, and `TCXFileWriter` SHALL encode and decode all 5 RD metrics across `RecordMesg`, `LapMesg`, and `SessionMesg` using exact `lap.lapNr` lookup (preventing 0-based vs. 1-based lap collisions) within FIT quantization tolerances.

### REQ-EXP-055: StravaUploader Non-Destructive Error Classification & Cancellable Polling, and StravaEquipmentSync Hardening (`ATT-10193`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-055`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `StravaUploader.kt`, `StravaApiHttpSupport.kt`, `StravaEquipmentSynchronizeThread.java`, `EquipmentRepository.kt`, `StravaEquipmentSyncWorker.kt` (`@JvmOverloads`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Fix blind `StravaUpload.db` wipes on transient errors, non-cancellable polling loops, null JSON overwrites, locale-fragile radar deduplication, duplicate `trainer`/`commute` overwrites, unbounded equipment sync timeouts, fake sync timestamps on failure, and Activity context leaks (`ATT-10193`, Findings `G-03`, `G-09`).
- **Description**:
  - **REQ-EXP-055.1** (*Non-Destructive HTTP Outcome Classification*): `StravaUploader` SHALL wipe local `StravaUpload.db` links strictly on confirmed HTTP `404` and return `shallRetry = true` strictly on transient `429`/`5xx`/network I/O failures.
  - **REQ-EXP-055.2** (*Cancellable Polling & Non-Null JSON Guard*): `StravaUploader` SHALL check cancellation/interruption before and after every backoff wait and never overwrite stored valid Strava activity JSON with null or blank payloads.
  - **REQ-EXP-055.3** (*Minimized Duplicate JSON, Locale-Agnostic Radar Dedup & Cloud Flags*): Duplicate paths SHALL persist `REQ-EXP-013` v2 JSON, deduplicate radar summaries across all 9 locales (including FR/JA), and omit `trainer`/`commute` on duplicate updates while keeping both on fresh uploads.
  - **REQ-EXP-055.4** (*Hardened Equipment Sync Lifecycle*): `StravaEquipmentSynchronizeThread` SHALL use the shared bounded-timeout HTTP pool, validate HTTP status codes before JSON parsing, preserve `retired` gear, reuse inline/cached `frame_type`, propagate failures without writing fake timestamps, retain application context, and enforce atomic exclusion.
  - **REQ-EXP-055.5** (*Off-Caller Equipment Worker Retries & Cancellation*): `StravaEquipmentSyncWorker` SHALL run token refresh and sync on a background I/O pool, cap `Result.retry()` at `runAttemptCount < 3`, and propagate `CancellationException`.

### REQ-EXP-057: `SegmentsRepository` Non-Destructive Strava Sync, Off-Main-Thread Lifecycle, Safe Stream Parsing, Cancellation & Cache Serialization (`ATT-10247`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-057`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `SegmentsRepository.kt`, `StravaSegmentsSyncWorker.kt`, `StravaActivitySection.kt`, `StravaUploader.kt`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: Weekly `segments & climbs` code review (`ATT-10184`, Findings `G-01`..`G-04`) identified four critical/major defects: (1) `fetchStarredSegmentsFromStrava()` returns `"[]"` on null OAuth tokens, non-2xx HTTP errors, and `IOException`, causing `syncStarredSegmentsWorker()` to delete all locally cached starred segments and overwrite `last_update_time_of_strava_segments`, while `BSportType.UNKNOWN` fetches every page twice and never prunes `UNKNOWN`-typed stale segments; (2) `SegmentsRepository.init` (`:155`), `syncStarredSegments()` (`:228`), `allSegmentSummaries`, `pruneExpiredSegments()`, and `updateSegmentPrTime()` execute blocking SQLite I/O on the caller/Main thread (violating `REQ-NFR-018`); (3) `fetchAndInsertStream()` omits HTTP status checks, crashes on unequal companion stream lengths or missing `latlng` streams, fabricates `0.0 m` altitude instead of `null`, and catch blocks in `SegmentsRepository` and `StravaSegmentsSyncWorker.doWork()` swallow `CancellationException` while the worker runs token refresh off-IO, returns `Result.success()` on token failure, and duplicates TTL pruning and timestamp writes; (4) `refreshSegments()` mutates cached segments unserialized against `syncStarredSegments()` and `clearSegmentsCache()` (resurrecting purged data), and `resetForTesting()` never cancels the repository coroutine scope.
- **Description**:
  - **REQ-EXP-057.1.1** (*Non-Destructive Strava Sync Error Handling*): `SegmentsRepository.syncStarredSegments()` SHALL distinguish an authentic empty `2xx` starred-segment list from missing or blank OAuth tokens, non-`2xx` HTTP responses, network exceptions, or JSON decoding errors, preserving all locally cached segments and leaving `last_update_time_of_strava_segments` unmodified whenever any page fails or pagination reaches its page limit.
  - **REQ-EXP-057.1.2** (*Single-Pass All-Sport Sync & Complete Stale Pruning*): When synchronizing with `BSportType.UNKNOWN`, `SegmentsRepository.syncStarredSegments()` SHALL fetch each `/segments/starred` page at most once per sync cycle, signal active refresh for both cycling and running lists, and prune stale cached segments across all sport types including `BSportType.UNKNOWN` strictly after complete `2xx` pagination.
  - **REQ-EXP-057.2.1** (*Off-Main-Thread Initialization & Segment Persistence*): `SegmentsRepository` SHALL perform zero synchronous database reads or writes on the caller thread during construction or `allSegmentSummaries` snapshot access and execute startup TTL pruning, `getAllSegmentSummaries()`, `pruneExpiredSegments()`, `refreshSegments()`, `syncStarredSegments()`, and `updateSegmentPrTime()` on its background I/O executor.
  - **REQ-EXP-057.2.2** (*Background Worker I/O Offload, Retry & Deduplication*): `StravaSegmentsSyncWorker.doWork()` SHALL execute OAuth token refresh on its background I/O executor, return `Result.retry()` when token refresh or segment synchronization fails while enforcing 7-day TTL pruning, and delegate connected sync TTL pruning and last-sync timestamp updates solely to `SegmentsRepository.syncStarredSegments()` without duplication.
  - **REQ-EXP-057.3.1** (*Validated Segment Stream Ingestion with Nullable Altitude*): `SegmentsRepository` stream ingestion SHALL verify HTTP `2xx` status before decoding, handle unequal companion stream lengths and missing or malformed `latlng` elements without throwing uncaught exceptions, reject non-finite, out-of-range, or Null-Island `(0.0, 0.0)` coordinates, and store `null` altitude when elevation data is absent or invalid rather than substituting `0.0`.
  - **REQ-EXP-057.3.2** (*Structured Coroutine Cancellation Propagation*): Every exception handler in `SegmentsRepository` and `StravaSegmentsSyncWorker.doWork()` SHALL propagate `CancellationException` without logging spurious sync errors or converting cancelled background work into `Result.retry()`.
  - **REQ-EXP-057.4.1** (*Serialized Cache Publication & Purge Non-Resurrection*): `SegmentsRepository` SHALL serialize `refreshSegments()`, `syncStarredSegments()`, `pruneExpiredSegments()`, and `clearSegmentsCache()` so in-flight loads or syncs cannot overwrite newer cache states or resurrect purged segments after `clearSegmentsCache()`.
  - **REQ-EXP-057.4.2** (*Test Teardown Scope Cancellation*): `SegmentsRepository.resetForTesting()` SHALL swap the singleton reference atomically and cancel the replaced repository instance's background coroutine scope so background work does not leak across tests.
- **Invariants**: Zero DB schema version bumps; `AppHttpClient.shared` production default preserved (`REQ-UI-2793.9`); `allSegmentSummaries` property preserved as non-blocking snapshot (`REQ-UI-510.2`); `SegmentsRepository.kt <= 750` LoC, `StravaSegmentsSyncWorker.kt <= 125` LoC, `StravaActivitySection.kt <= 615` LoC, `StravaUploader.kt <= 955` LoC; `0` `strings*.xml` edits; `0` new Detekt/PMD/compiler warnings.

### REQ-EXP-058: Synchronized Dropbox OAuth Token Refresh, Persistence & `DbxOAuthException` Retry Classification (`ATT-10626`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-058`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `DropboxUploader.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminate concurrent Dropbox OAuth token-refresh races across parallel `ExportWorker` jobs, persist refreshed short-lived access tokens back to `TrainingApplication` storage, classify transient vs permanent `DbxOAuthException` errors accurately, and prevent `"DropboxException: null"` diagnostics (`ATT-10626`).
- **Description**:
  - **REQ-EXP-058.1** (*Synchronized Single-Refresh Serialization*): When multiple Dropbox upload jobs run concurrently against an expiring or expired short-lived access token with a refresh token, `DropboxUploader` SHALL serialize OAuth token refresh behind a process-wide lock with a double-checked expiry test so the refresh runs at most once while waiting workers reuse the freshly refreshed credential without racing.
  - **REQ-EXP-058.2** (*Refreshed Credential Persistence*): Whenever a Dropbox OAuth token refresh succeeds during pre-upload preparation or lazy SDK refresh during upload, `DropboxUploader` SHALL persist the updated `DbxCredential` to `TrainingApplication.storeDropboxCredential()` so subsequent upload jobs read the valid token without triggering redundant refreshes.
  - **REQ-EXP-058.3** (*Transient vs Permanent `DbxOAuthException` Classification*): When a `DbxOAuthException` occurs during refresh or upload, `DropboxUploader` SHALL inspect `DbxOAuthException.getDbxOAuthError()` and return `shallRetry = false` for permanent revocation or non-refreshable credential errors (`invalid_grant`, `unsupported_grant_type`, or `invalid_request` lacking a refresh token) while returning `shallRetry = true` for transient OAuth refresh failures.
  - **REQ-EXP-058.4** (*Non-Null Diagnostic Error Formatting*): Whenever `DropboxUploader` catches a `DbxException` or `IOException` during refresh or upload, `DropboxUploader` SHALL format a non-null, non-blank diagnostic error message containing the exception class name and OAuth error code or description when `getMessage()` is null or blank rather than emitting `"DropboxException: null"`.
- **Invariants**: Refresh lock is never held during file upload network I/O; null or stale credentials never overwrite fresher persisted credentials; existing `DropboxUploader` contracts (`REQ-EXP-044.1`, `REQ-EXP-045.3`, `REQ-EXP-053.4`, `REQ-TST-001.4`) and `TrainingApplication.setDropboxLastSyncTimestamp()` behavior remain unchanged; `DropboxUploader.java <= 300` LoC; `0` `strings*.xml` edits.

### REQ-EXP-050: Strava API v3 Activity Photo Download, Settings Toggle & Local Deduplication (`ATT-8100`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-050`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `StravaPhotoPreferences.kt`, `StravaSettingsDialog.kt`, `prefs_strava.xml`, `StravaActivityData.kt`, `WorkoutPhotoManager.kt`, `StravaUploader.kt`, `strings_export.xml`
- **Localization Parity**: `9` locales (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Allow athletes to opt into downloading Strava activity photos during activity sync while preserving `REQ-EXP-013` privacy discarding when disabled (`ATT-8100`).
- **Description**:
  - **REQ-EXP-050.1** (*Opt-In Toggle & 9-Locale Settings*): `StravaPhotoPreferences` (`downloadStravaPhotos`, default `false`) and `StravaSettingsDialog` SHALL expose a 9-locale staged toggle persisted via `SaveCancel`.
  - **REQ-EXP-050.2** (*HTTPS Photo Fetch & Non-Fatal Error Isolation*): When enabled, `StravaUploader.doUpdate` SHALL fetch `/activities/{id}/photos` (with `photos_summary` fallback), download highest-resolution `https://` `image/*` CDN assets without Strava `Authorization` headers, and log warnings without failing `doUpdate` on image errors.
  - **REQ-EXP-050.3** (*Deduplicated Photo Registration & Disabled Privacy*): Downloaded photos SHALL register in `workout_photos` with timestamp/GPS fallback and filename/SHA-256/timestamp deduplication, while disabled mode issues zero photo HTTP calls and discards `photos` fields in `StravaActivityParser.minimize()`.

### REQ-RAD-007: Radar Traffic & Close-Pass Summary in Strava Description & Share Intent [Verified]
- **Tests**: `TST-RAD-007`, `TST-SET-159`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarTrafficSummaryFormatter.kt`, `StravaUploader.kt`, `ShareUtils.kt`, `RadarSettingsSection.kt`
- **Rationale**: Append an opt-in localized road-traffic and close-pass summary to Strava activity descriptions and workout share text without duplicating or overwriting user notes.
- **Description**:
  - **REQ-RAD-007.1** (*Single Authoritative Opt-In Summary Preference — `ATT-10256`*): `RadarSettingsSection` SHALL expose the single authoritative opt-in `uploadStravaRadarSummary` preference defaulting to `false` (`docs/design_guidelines.md §3.2`, `REQ-SET-157.2`), with `StravaSettingsDialog` omitting any competing duplicate toggle.
  - **REQ-RAD-007.2** (*Standard & V2 Clearance Formatting*): When enabled and `RADAR_VEHICLE_COUNT > 0`, `RadarTrafficSummaryFormatter` SHALL format localized traffic density, max speed, and V2 close-pass/heavy-vehicle counts across all 9 locales, omitting output when zero vehicles or no radar exist.
  - **REQ-RAD-007.3** (*Idempotent Strava & Share Integration*): `StravaUploader` and `ShareUtils` / `WorkoutShareBottomSheet` SHALL append the summary non-destructively and idempotently to activity descriptions and share intents when enabled.
- **Requirement Archaeology & Chesterton's Fence Audit (`ATT-10256`)**: (1) *Original Requirement ID & Target*: `REQ-RAD-007.1` targeting `StravaSettingsDialog.kt` and `RadarSettingsSection.kt`; (2) *Historical Origin & Commit Trace*: `ATT-5122` introduced the toggle in both dialogs before `ATT-10254` (`REQ-SET-157.2`) made `RadarSettingsSection` staged & resettable in `AdvancedTuningScreen`; (3) *Root Reason for Existing Formulation*: Initial rollout exposed the toggle on both Radar and Strava settings before `§3.2` single-surface deduplication (`ATT-10182` `G-13`); (4) *Preservation of Core Invariants*: Preserves `TrainingApplication.uploadStravaRadarSummary()` default `false`, `REQ-SET-157.2` staged Save/Cancel/Reset semantics in `RadarSettingsSection`, and `REQ-RAD-007.2`/`.3` Strava/share formatting.

### REQ-EXP-023: Health Connect Export Status Tracking & Community Display [Verified]
- **Tests**: `TST-EXP-020`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FileFormat.java`, `ExportType.java`, `TrainingApplication.java`, `HealthConnectManager.kt`, `ExportStatusDataProvider.kt`, `ExportStatusRepository.kt`
- **Rationale**: Surface Android Health Connect workout sync state (waiting, ongoing, succeeded, failed with error details) alongside Strava in the Community export group.
- **Description**:
  - **REQ-EXP-023.1** (*Community Target Registration & Initialization*): `FileFormat.HEALTH_CONNECT` SHALL be registered in `ExportType.COMMUNITY` (`TrainingApplication.uploadToCommunity(HEALTH_CONNECT)` -> `syncToHealthConnect()`) and initialized to `TRACKING` or `UNWANTED` in `ExportManager.newWorkout`.
  - **REQ-EXP-023.2** (*Sync Status Recording, Synthesis & 9-Locale Display*): `HealthConnectManager` SHALL persist `PROCESSING`/`FINISHED_SUCCESS`/`FINISHED_FAILED` outcomes and broadcast updates, while `ExportStatusDataProvider` and `ExportStatusRepository` synthesize missing legacy rows as `UNWANTED` and render Health Connect across 9 locales.

---

## 5. Raw Sensor Sidecar Recording, Replay Harness & Diagnostic Bundles
*Opt-in compressed `.polar_raw.csv.gz`, `.phone_raw.csv.gz`, and `.radar_raw.csv.gz` sidecar recording, multi-device clock isolation, pure-JVM offline replay, sidecar preservation on export invalidation, and diagnostic ZIP sharing.*

### REQ-EXP-044: Polar Raw Sensor Telemetry Sidecar Export & Aftermath Diagnostic ZIP Bundle Sharing (`ATT-8020`) [Verified]
- **Tests**: `TST-EXP-044`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-004`, `SYSREQ-DEX-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `FileFormat.java`, `ExportType.java`, `ExportManager.java`, `TrainingApplication.java`, `RawSensorFileExporter.kt`, `DropboxUploader.java`, `GoogleDriveUploader.kt`, `SensorDiagnosticBundlePackager.kt`, `SensorDiagnosticShareSheet.kt`, `WorkoutHeader.kt`, `WorkoutDetailTabbedContent.kt`, `file_paths.xml`, `strings_export.xml`, `strings_devices.xml`
- **Rationale**: Grant athletes data sovereignty over raw sensor sidecars and provide a 1-tap privacy-safe diagnostic ZIP share flow in Workout Details (`ATT-8020`).
- **Description**:
  - **REQ-EXP-044.1** (*Opt-In Multi-Destination Sidecar Export*): `FileFormat.RAW_SENSOR` (`".polar_raw.csv.gz"`, `"application/gzip"`) SHALL support opt-in (`export_raw_sensor`, default `false`) export across Local Downloads, Dropbox, and Google Drive while skipping absent sidecars gracefully without breaking standard formats.
  - **REQ-EXP-044.2** (*1-Tap Aftermath Diagnostic ZIP Bundling*): When a sidecar exists, Workout Details SHALL allow assembling a `.zip` in `cache/diagnostics/` containing raw sidecar(s), `workout_summary.json`, laps, `samples_1hz.csv`, and `diagnostic_metadata.json`.
  - **REQ-EXP-044.3** (*GPS-Stripping Privacy Toggle*): The diagnostic share sheet SHALL default `"Include GPS Location"` to `false` and strip latitude/longitude coordinates when unchecked.
  - **REQ-EXP-044.4** (*FileProvider Sharing & 9-Locale Parity*): `SensorDiagnosticShareSheet` SHALL share the `.zip` via `FileProvider` (`diagnostics/` path) using 9-locale string resources free of inline emojis.

### REQ-EXP-045: Bounded Crash-Safe Smartphone Raw Sensor Sidecar Recording, Pure-JVM Replay Schema & Multi-File Cloud Export (`ATT-9348`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-045`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-004`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `SmartphoneRawTelemetryRecorder.kt`, `SmartphoneRawSensorCapture.kt`, `PhoneRawTelemetryRow.kt`, `PhoneRawMetadata.kt`, `PhoneRawSidecarRecovery.kt`, `PhoneRawTelemetryReader.kt`, `RawSensorSidecarFiles.kt`, `SpeedAndLocationDevice.java`, `AttFusedDevice.kt`, `AttFusedHorizontalController.kt`, `AttFusedVerticalController.kt`, `TrackerService.java`, `TuningPreferencesDataStore.kt`, `SensorsGpsFilterSection.kt`, `AdvancedTuningScreen.kt`, `RawSensorFileExporter.kt`, `DropboxUploader.java`, `GoogleDriveUploader.kt`, `PolarRawTelemetryPruner.kt`, `SensorDiagnosticBundlePackager.kt`, `full_backup_content.xml`, `data_extraction_rules.xml`, `strings_devices.xml` (`Dispatchers.IO`, `AttFusedDevice.kt`, `TrackerService.java <= 3,559`, `TuningPreferencesDataStore.kt <= 2,410`)
- **Rationale**: Capture opt-in bounded smartphone IMU, gyro, rotation vector, barometer, step detector, GNSS, wheel, and carriage-state streams alongside workouts for offline algorithm replay (`ATT-9348`).
- **Description**:
  - **REQ-EXP-045.1** (*Zero-Allocation Opt-In Guard & Bounded Recorder*): `SmartphoneRawTelemetryRecorder` SHALL allocate zero files, writer coroutines, or sample objects when `recordSmartphoneRawTelemetryEnabled` is `false` and, when enabled, lazily open `files/raw_sensor/<fileBaseName>.phone_raw.csv.gz.tmp`, buffer under drop-oldest backpressure (`8,192` capacity), flush gzip periodically, and join/cancel cleanly on stop.
  - **REQ-EXP-045.2** (*8-Channel Sensor Tap & `.tmp` Salvage*): `AttFusedDevice` and `SpeedAndLocationDevice` SHALL forward pre-guard `ACC`, `GYRO`, `ROTVEC`, `BARO`, `STEP`, `GNSS`, `WHEEL`, and `STATE` frames while `PhoneRawSidecarRecovery` salvages truncated `.tmp` archives.
  - **REQ-EXP-045.3** (*Pure-JVM Reader*): Pure-JVM `PhoneRawTelemetryReader` SHALL parse `# metadata` and all 8 channels with zero Android framework dependencies.
  - **REQ-EXP-045.4** (*Multi-File Export, Retention & Privacy*): `RawSensorSidecarFiles`, `PolarRawTelemetryPruner`, `SensorDiagnosticBundlePackager`, and backup XML rules SHALL export/prune both Polar and phone sidecars while excluding `raw_sensor` from Auto Backup and gating `.phone_raw.csv.gz` diagnostic sharing on `includeGps == true`.
  - **REQ-EXP-045.5** (*Tuning UI & 9-Locale Parity*): `SensorsGpsFilterSection` inside `AdvancedTuningScreen` SHALL expose a `TuningToggleItem` for raw telemetry recording with 9-locale `strings_devices.xml` parity and zero emojis.

### REQ-EXP-046: Pure-JVM Offline Simulation Replay Harness for Smartphone and Polar Raw Sensor Sidecars (`ATT-9349`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-046`
- **System Requirement(s)**: `SYSREQ-TRK-010`, `SYSREQ-DEX-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarRawMetadata.kt`, `PolarRawTelemetryReader.kt`, `app/build.gradle` (replay harness classes in `app/src/test/.../banalservice/replay/`)
- **Rationale**: Enable deterministic pure-JVM offline replay and parameter benchmarking over real `.phone_raw.csv.gz` and `.polar_raw.csv.gz` recordings via Gradle CLI without an emulator (`ATT-9349`).
- **Description**:
  - **REQ-EXP-046.1** (*Pure-JVM Polar Metadata & Chunked Reader*): `PolarRawMetadata` and `PolarRawTelemetryReader` SHALL have zero `android.*` or `org.json.*` dependencies while parsing JSON metadata and truncated GZIP streams cleanly.
  - **REQ-EXP-046.2** (*Chronological Multi-Sidecar Replay Engine*): The offline telemetry replay engine (`app/src/test/.../banalservice/replay/`) SHALL align `.phone_raw.csv.gz` and Polar H10/Verity Sense `.polar_raw.csv.gz` frames chronologically onto `tRelMs` and drive production carriage, projector, EKF, ERTS, cadence, and running-dynamics estimators.
  - **REQ-EXP-046.3** (*Scorecards, Diffs, Ground-Truth Checks & Lazy Gradle Task*): The replay CLI task (`:app:replayRawTelemetry` in `app/build.gradle`) SHALL emit deterministic scorecard metrics, before/after comparison diffs, optional 1-Hz CSV, and ground-truth pass/fail violation diagnostics.

### REQ-EXP-047: Per-Channel GNSS Row Deduplication, Location Provider Tagging (`GNSS` vs `GNSS_FUSED`) & Backwards-Compatible Offline Replay Selection (`ATT-9604`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-047`
- **System Requirement(s)**: `SYSREQ-TRK-010`, `SYSREQ-DEX-001` — Per-channel GNSS row deduplication and provider channel disambiguation (`GNSS` vs `GNSS_FUSED`) extending `REQ-EXP-045` / `REQ-EXP-046` for smartphone raw telemetry sidecar capture and offline replay.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PhoneRawTelemetryRow.kt`, `SmartphoneRawTelemetryRecorder.kt`, `SpeedAndLocationDevice.java`, `AttFusedDevice.kt`, `app/build.gradle` (`@JvmOverloads`, replay harness in `app/src/test/.../banalservice/replay/`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevent duplicate `GNSS` rows when concurrent `GPS` and `AttFusedDevice` providers fire on the same fix and isolate `GoogleFused` fixes on `GNSS_FUSED` for clean offline replay (`ATT-9604`).
- **Description**:
  - **REQ-EXP-047.1** (*`GNSS` vs. `GNSS_FUSED` Channel Tagging*): `PhoneRawChannel` SHALL add `GNSS_FUSED` under the existing 9-column CSV schema, tagging `GOOGLE_FUSED` fixes as `GNSS_FUSED` and `GPS`/`AttFusedDevice` fixes as `GNSS`.
  - **REQ-EXP-047.2** (*Per-Channel GNSS Deduplication*): `SmartphoneRawTelemetryRecorder` SHALL deduplicate matching `elapsedRealtimeNanos` (or `(elapsedNs, epochMs)`) per channel via a bounded 4-slot ring buffer before enqueueing without incrementing `droppedFrameCount`.
  - **REQ-EXP-047.3** (*Provider-Selectable Offline Replay*): `PhoneRawTelemetryReader` and `:app:replayRawTelemetry` SHALL parse `v1` and `GNSS_FUSED` sidecars, filter replay streams deterministically by selected GNSS source (`AUTO`/`GPS`/`FUSED`), and skip consecutive duplicate GNSS rows in legacy `v1` archives.

### REQ-EXP-048: Preserve Irreplaceable Raw Sensor Sidecars During `ExportManager.invalidateWorkoutExport` (`ATT-9613`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-048`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-004` — Derived export cache classification in `FileFormat` and `ExportManager.invalidateWorkoutExport` cleanup filtering refining `REQ-DAT-029.4` and protecting `REQ-EXP-044.1` / `REQ-EXP-045.3`–`.4` irreplaceable raw sensor sidecars during re-export and cloud sync.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FileFormat.java`, `ExportManager.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Prevent workout cropping or backfill invalidation from destroying irreplaceable live-captured `files/raw_sensor/*` sidecars (`ATT-9613`, refining `REQ-DAT-029.4`).
- **Description**:
  - **REQ-EXP-048.1** (*Derived Export File Classification*): `FileFormat.isDerivedExportFile()` SHALL return `true` strictly for SQLite-regenerable formats (`CSV`, `GC`, `TCX`, `GPX`, `FIT`, `STRAVA`) and `false` for `RAW_SENSOR` and `HEALTH_CONNECT`.
  - **REQ-EXP-048.2** (*Sidecar-Safe Cache Invalidation*): `ExportManager.invalidateWorkoutExport()` SHALL delete cached files strictly where `format.isDerivedExportFile()` without deleting `files/raw_sensor/*` sidecars, reserving raw sidecar removal for explicit workout deletion and `PolarRawTelemetryPruner`.

### REQ-EXP-052: `:app:replayRawTelemetry` Runtime Jar Dependency & Live-EKF Barometer Bucketing / Ascent Hysteresis Parity (`ATT-9711`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-052`
- **System Requirement(s)**: `SYSREQ-TRK-010`, `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `app/build.gradle`, `BarometricAltitudeFilter.kt`, `KinematicAltitudeSlopeEkf.kt` (replay harness in `app/src/test/.../banalservice/replay/`)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Ensure `:app:replayRawTelemetry` repackages fresh `app/src/main/` bytecode under AGP 9.0 and aligns barometer bucketing, adaptive variance, standstill pinning, and 2.0 m ascent hysteresis with live `AttFusedDevice` / `AttFusedVerticalController` (`ATT-9711`).
- **Description**:
  - **REQ-EXP-052.1** (*AGP 9.0 Runtime Jar Dependency*): `:app:replayRawTelemetry` in `app/build.gradle` SHALL depend on `bundleDebugClassesToRuntimeJar` without triggering `testDebugUnitTest`.
  - **REQ-EXP-052.2** (*1-Hz Barometric Bucketing, Slew Filter & Standstill Pinning*): The offline replay engine (`app/src/test/.../banalservice/replay/`) SHALL aggregate `BARO` frames via `BarometricBucketDispersion` (`950 ms` window), apply adaptive carriage variance, `BarometricAltitudeFilter.filterSlewOnly`, standstill pinning, and GNSS accuracy gating matching live EKF/ERTS behavior.
  - **REQ-EXP-052.3** (*2.0 m Ascent/Descent Anchor Hysteresis*): `recordEkfAltitude()` in the offline replay engine SHALL defer unanchored accumulation for `5,000 ms`, reset its anchor on GNSS re-anchor, and accumulate ascent/descent using the `2.0 m` anchor hysteresis deadband.

### REQ-EXP-053: Multi-Device Polar Raw Telemetry Stream Isolation, Hardware Clock-Jump Re-Anchoring & Metadata Enrichment (`ATT-9752`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-053`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-010`, `SYSREQ-DEX-001`, `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarRawMetadata.kt`, `RawTelemetryRow.kt`, `PolarRawTelemetryRecorder.kt`, `PolarRawTelemetryReader.kt`, `PolarRawSidecarRecovery.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `PolarOfflineCapabilityStore.kt`, `BluetoothConstants.java`, `DropboxUploader.java` (`PolarOnlineStreamingBridge.kt <= 1,490` LoC)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Isolate dual-sensor Polar H10 + Verity Sense timestamps and `deviceId` streams, re-anchor hardware `setLocalTime` clock jumps, and emit live-enriched `# metadata:` with DIS `0x2A26` firmware (`ATT-9752`, Findings `G-01`/`G-02` precursor).
- **Description**:
  - **REQ-EXP-053.1** (*Per-Device Clock Anchors & Jump Re-Anchoring*): `PolarRawTelemetryRecorder` SHALL isolate `(deviceId, channel)` clock anchors and atomically re-anchor backward, >5 s forward, and >15 s stalled hardware clock jumps so `elapsedMs` stays strictly monotonic.
  - **REQ-EXP-053.2** (*Schema v2 `deviceId` Attribution & v1 Reader Parity*): `RawTelemetryRow`, `PolarRawTelemetryRecorder`, and `PolarOnlineStreamingBridge` SHALL tag `ACC`, `GYRO`, `HR`, and `RR` rows with `deviceId` (`CSV_HEADER_V2`), while pure-JVM `PolarRawTelemetryReader` parses both 11-column v1 and 12-column v2 archives.
  - **REQ-EXP-053.3** (*DIS `0x2A26` Firmware Capture & Lazy Enriched Metadata*): `PolarRawTelemetryRecorder` SHALL open lazily on first row, record DIS `0x2A26` firmware and ACC/GYRO rates in `# metadata:` (`PolarRawMetadata.devices`), and emit updated inline metadata lines when enriched.
  - **REQ-EXP-053.4** (*v1/v2 Crash Salvage & Replay Routing*): `PolarRawSidecarRecovery` SHALL normalize salvaged rows to 12-column v2 with `maxElapsedMs` floor propagation while offline replay routes v2 rows by `deviceId`.
  - **REQ-EXP-053.5** (*Dropbox Multi-Sidecar Summary Parity*): `DropboxUploader` SHALL report all uploaded `RAW_SENSOR` paths joined with `", "`.

### REQ-EXP-056: Opt-In Synchronized Raw Cycling Radar Telemetry Sidecars (`.radar_raw.csv.gz`) for Offline Analysis (`ATT-10547`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-056`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-DEX-001`, `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RadarRawTelemetryRecorder.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRow.kt`, `RawSensorSidecarFiles.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, `SensorDiagnosticBundlePackager.kt` (`BTLERadarDevice.java <= 1,500`, `TrackerService.java <= 3,220`)
- **Localization Parity**: `N/A — 0 string changes`
- **Rationale**: Capture raw BLE V2, BLE V1, and ANT+ cycling radar frames synchronized on `CLOCK_BOOTTIME` (`elapsedRealtimeNs`) alongside phone IMU/GNSS sidecars for offline curve/latency/angle tuning without bloating `WorkoutSamples.db` (`ATT-10547`).
- **Description**:
  - **REQ-EXP-056.1** (*Zero-Overhead Opt-In Guard & Lazy Session Recording*): `RadarRawTelemetryRecorder` SHALL allocate zero resources when `recordSmartphoneRawTelemetryEnabled == false` and, when enabled, lazily open `files/raw_sensor/<fileBaseName>.radar_raw.csv.gz.tmp`, buffer under drop-oldest backpressure, flush periodically, and atomically finalize `.radar_raw.csv.gz` while discarding empty sessions.
  - **REQ-EXP-056.2** (*Synchronized 18-Column Multi-Transport Schema*): Incoming BLE V2 (`6a4e3204`), BLE V1 (`6a4e3203`), and ANT+ (`0x28` Pages `0x30`/`0x31`) frames SHALL be captured asynchronously with `# metadata:` and 18 CSV columns (`elapsedRealtimeNs`, `epochMs`, `frameSeq`, protocol tag, `sourceId`, `payloadHex`, target counts/indices, and decoded target metrics).
  - **REQ-EXP-056.3** (*Crash Salvage & Export/Deletion Parity*): Truncated `.radar_raw.csv.gz.tmp` rows SHALL salvage on resume/export, exporting finalized archives alongside `.polar_raw.csv.gz`/`.phone_raw.csv.gz` under `FileFormat.RAW_SENSOR` and diagnostic ZIP bundles while `PolarRawTelemetryPruner` / cascade deletion removes all radar artifacts symmetrically.
  - **REQ-EXP-056.4** (*Disconnect, Reconnect & Transport-Switch Resilience*): Mid-workout radar disconnects, reconnects, and BLE/ANT+ transport switches SHALL keep the workout-scoped radar sidecar writer open with monotonic `frameSeq` and produce a valid finalized gzip archive.

### REQ-EXP-059: Single Finalized Polar Raw Header with Negotiated Hz and Unambiguous Dual-Sidecar Sport Metadata (`ATT-10625`, `ATT-10753`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-059`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolarRawMetadata.kt`, `PolarRawTelemetryRecorder.kt`, `PolarRawSidecarRecovery.kt`, `PhoneRawMetadata.kt`, `SmartphoneRawTelemetryRecorder.kt`, `PhoneRawSidecarRecovery.kt`, `RadarRawTelemetryRecorder.kt`, `RawSidecarAtomicFileMover.kt`, `RawSensorSidecarFiles.kt`, `TrackerService.java`, `PostTrimMetadataRecomputer.kt` (streaming GZIP rewrite to temp file + atomic rename; `TrackerService.java <= 3,220` LoC)
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminate stale `0 Hz` line-1 headers and mid-body `# metadata:` comment lines emitted during asynchronous Polar PMD stream negotiation, and disambiguate raw sidecar `sportId` values from `WorkoutSummaries.db` primary keys via explicit `bSportType` and `sportDbId` fields across Polar, smartphone, and radar sidecars (`ATT-10625`, `ATT-10753`, refining `REQ-EXP-053`, `REQ-EXP-056`, and `REQ-EXP-045`).
- **Description**:
  - **REQ-EXP-059.1** (*Single Finalized Polar Raw Header*): Upon clean session finalization or abandoned temporary-file recovery, the Polar raw sidecar exporter SHALL emit strictly one `# metadata:` JSON line on line 1 containing the final negotiated non-zero `accRateHz` and `gyroRateHz` values at both top-level and per-device entries with zero `# metadata:` lines inside the CSV data body.
  - **REQ-EXP-059.2** (*Bounded-Memory Header Finalization*): Polar, smartphone, and radar raw sidecar finalization SHALL rewrite headers using constant-memory line streaming rather than loading full multi-megabyte sidecar archives into heap memory while preserving crash-safe temporary-file capture during recording.
  - **REQ-EXP-059.3** (*Unambiguous Sidecar Sport Metadata*): Polar, smartphone, and radar raw sidecar metadata headers SHALL serialize the resolved workout `"sportId"` (plus `"bSportType"` and `"sportDbId"` on Polar and smartphone sidecars) matching finalized workout sport resolution.
  - **REQ-EXP-059.4** (*Backwards-Compatible Legacy Sidecar Parsing*): Polar, smartphone, and radar sidecar readers and crash-recovery helpers SHALL parse legacy archives containing multiple `# metadata:` lines or lacking `"bSportType"` and `"sportDbId"` fields without throwing errors.
  - **REQ-EXP-059.5** (*Teardown & Late-Resolution Sport Idempotence*): Workout stop teardown and late post-stop metadata synchronization SHALL NOT emit spurious default-sport (`1` or `3`) `STATE` rows or revert an already-resolved workout `sportId` in smartphone or radar sidecar headers.
- **Invariants**: Existing 11/12-column Polar CSV and 9-column smartphone CSV data schemas remain unchanged; 4-argument `PolarRawTelemetryRecorder.resumeOrStartActiveSession` signature remains binary- and MockK-compatible; zero `strings*.xml` edits.

### REQ-EXP-060: Typed Export Status Details, Functional Failed-Export Retry, Google Drive & API 28–32 Notification Resilience, and Off-Main-Thread Bounded Export Status Repository (`ATT-10258`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-060`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-004`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `ExportStatusGroupData.kt`, `ExportStatusGroup.kt`, `ExportStatusDataProvider.kt`, `ExportStatusRepository.kt` (`Dispatchers.IO`, `BroadcastReceiver` + `Channel.CONFLATED`), `ExportNotificationManager.kt` (`BuildConfig.DEBUG` log gate, `stateLock`), `ExportManager.java` (`retryFailedExportsAsync`), `WorkoutSummary.kt`, `WorkoutDetailTabbedContent.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Resolve `ATT-10178` critical findings `G-01`–`G-03` eliminating the broken localized-vs-raw status comparison and no-op `"Force Re-Export"` CTA in `ExportDetailsDialog`, restoring Google Drive and Android 9–12 export notifications while closing `activeExports` leaks and lock-held I/O/IPC in `ExportNotificationManager`, and eliminating Main-thread SQLite I/O, unbounded `statusFlows` caching, and 130-line DRY divergence in `ExportStatusRepository` (`ATT-10258`, refining `REQ-EXP-018`, `REQ-UI-149`, `REQ-UI-407`, and `REQ-NFR-018`).
- **Description**:
  - **REQ-EXP-060.1** (*Typed `ExportDetail` Status & Functional Failed-Export Retry CTA*): `ExportDetail` and `ExportDetailsDialog` SHALL separate typed `exportStatus: ExportStatus` and `fileFormat: FileFormat?` from localized display `status: String`, evaluating failure state strictly on `ExportStatus.FINISHED_FAILED` and rendering the single-line `"Force Re-Export"` action exclusively when a non-null retry handler is supplied so tapping it dispatches off-Main-thread retries across `FILE`, `DROPBOX`, `GOOGLE_DRIVE`, and `COMMUNITY` (`STRAVA` and `HEALTH_CONNECT`) before dismissing.
  - **REQ-EXP-060.2** (*`ExportNotificationManager` Google Drive Parity & Android 9–12 Permission Gate*): `ExportNotificationManager` SHALL include `ExportType.GOOGLE_DRIVE` in its canonical export type ordering (`FILE`, `DROPBOX`, `GOOGLE_DRIVE`, `COMMUNITY`) for expanded notifications and active-summary text while restricting `POST_NOTIFICATIONS` permission checks strictly to Android 13+ (`SDK_INT >= 33`) so Android 9–12 (API 28–32) devices deliver export notifications uninterrupted.
  - **REQ-EXP-060.3** (*Lock-Free `ExportNotificationManager` Snapshotting, `activeExports` Eviction & Debug-Only Logging*): `ExportNotificationManager` SHALL confine internal synchronization strictly to in-memory `activeExports` mutation and immutable snapshot capture — evicting empty `ExportType` and `fileBaseName` keys upon completion while preserving finished summary text — performing single-query database reads and notification posting outside the lock and emitting verbose active-export diagnostics solely in debug builds.
  - **REQ-EXP-060.4** (*Off-Main-Thread `ExportStatusRepository` SQLite Dispatch, Bounded/Evicted `statusFlows` & Single-Source-of-Truth Formatting*): `ExportStatusRepository` SHALL execute all database status reads (initial load and coalesced asynchronous status-change broadcasts) strictly off the Main Thread on an I/O dispatcher, evicting cached flows on upstream unsubscribe and workout deletion under a bounded `<= 64`-entry LRU ceiling while delegating all group and detail formatting exclusively to `ExportStatusDataProvider` with dead `getRunningLine` helpers removed.
- **Invariants**: Preserves `REQ-EXP-018.2` missing-format synthesis, `REQ-UI-407` smart auto-collapse, `REQ-UI-452.2` `ic_stat_notify_logo`, `REQ-DAT-045` zero-DB preloaded mapping, `REQ-DAT-038` zero public DB/Cursor getters on `ExportStatusRepository`, and `ExportStatusDatabaseManager.resetForTesting` test compatibility; zero `strings*.xml` edits.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-EXP-018`, `REQ-UI-149`, `REQ-UI-407`, and `REQ-NFR-018`.
2. *Historical Origin & Commit Trace*: `43919672` (`ATT-6038`), `3193e8ba` (`ATT-6697`), `9d7e1096` (`ATT-6698`), `2685fd4d` (`ATT-6426`), `8fa4ffd4` (`ATT-5477`).
3. *Root Reason for Existing Formulation*: `ExportStatusRepository` duplicated formatting inline during reactive flow introduction (diverging on raw `row.status.name`); `ExportNotificationManager` predated Google Drive export and Android 13 `POST_NOTIFICATIONS`; `"Force Re-Export"` was stubbed to `onDismiss` during bottom-sheet migration.
4. *Preservation of Core Invariants*: All existing export status synthesis, smart collapse, notification icon, and repository encapsulation contracts remain strictly preserved.

---

## 6. Retired & Superseded Requirements (Traceability Archive)
*Terminal archive preserving 100% `@Req`, `TST-*`, and `SYSREQ-*` traceability for excised capabilities (`[Retired]`) and consolidated duplicate/delta requirements (`[Superseded]`) per `docs/coding_standards.md` §5.14 (`REQ-PRO-161`). Currently no `part2` requirements are retired or superseded.*

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.143` | 2027-01-01 | Lane 1 Author (`ATT-11023`, `--as agent1`) | `ATT-11023` | Promoted `REQ-MIG-074` (`REQ-MIG-074.1`–`.4`) to `[Verified]` after implementing chunked Dropbox Upload Sessions in `DropboxBackupManager.kt` (`DEFAULT_UPLOAD_CHUNK_SIZE_BYTES = 8 MiB`, `uploadSessionStart` -> `uploadSessionAppendV2` -> `uploadSessionFinish`), passing `53/53` Tier-1 targeted tests across `8` suites (`CloudBackupResilienceTest` `9/9`, `DropboxSyncTimestampTest` `4/4`, `BackupCloudProviderUnificationTest` `13/13`, `BackupOrchestrator*` `6/6`, `BackupWorker*` `21/21`; `0` fail/err/skip, `0` compiler warnings on modified files), and generating SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-11023/`). |
| `1.0.142` | 2027-01-01 | Lane 1 Author (`ATT-11023`, `--as agent1`) | `ATT-11023` | Added `[Planned]` `REQ-MIG-074` (`REQ-MIG-074.1`–`.4`, `SYSREQ-DEX-004`, `SYSREQ-DEX-005`, Q1–Q5 atomic single-`SHALL` with 4-field Chesterton's Fence audit) for streaming chunked Dropbox Upload Sessions (`uploadSessionStart` -> `uploadSessionAppendV2` -> `uploadSessionFinish`) on `.attbackup` files `> chunkSize` (`> 150 MB`) with `O(1)` streaming, exact-multiple handling, atomic sync-timestamp gating, inter-chunk cancellation, and credential refresh persistence (`N/A - 0 string changes`). |
| `1.0.141` | 2026-12-31 | Lane 2 Author (`ATT-10152`, `--as agent1`) | `ATT-10152` | Stage 6 Bounce 1/5 heal: removed `repoFile.readText()` from `TrackingViewsRepositoryTest.kt` (`§5.4` / `SourceTextReadingAuditContractTest` `0` violations), added `database/TrackingViewsQueryHelper.kt` to `REQ-DAT-058` `Implementation:`, and synced post-`ATT-10145` `BASELINE_ALLOWED_EXTERNAL_GET_DATABASE_CALLERS` ratchet (`12 -> 11` / `<= 11`). |
| `1.0.140` | 2026-12-31 | Lane 2 Author (`ATT-10152`, `--as agent1`) | `ATT-10152` | Promoted `REQ-DAT-058` (`REQ-DAT-058.1`–`.4`) to `[Verified]` after relocating `TrackingViewsRepository.kt` (`468` LoC) to `repositories/` + `ui/tracking/TrackingViewsModels.kt` (`102` LoC) + `database/TrackingViewsQueryHelper.kt` (`254` LoC) & `TrackingViewsDatabaseManager.java` (`1,373` LoC), `171/171` targeted unit/contract tests PASS across `11` suites (`0` fail/err/skip), `:app:detekt` `0` unbaselined issues (`app/detekt-baseline.xml` `5,028 -> 4,989`, `-39`), `UI->DB` ratchet `5 -> 4`, `External->getDatabase` ratchet `12 -> 11`, and live `emulator-5554` smoke verification (`CRASH_LOG_LEN=0`, `ATT-10152_emulator_smoke.png`, `ATT-10152_emulator_default_tab.png`). |
| `1.0.139` | 2026-12-31 | Lane 2 Author (`ATT-10152`, `--as agent1`) | `ATT-10152` | Added `[Planned]` `REQ-DAT-058` (`REQ-DAT-058.1`–`.4`, `Derived (SW-only)`, Q1–Q5 atomic single-`SHALL` with 4-field Chesterton's Fence audit) for relocating `TrackingViewsRepository` to `repositories/` with zero-DB `ui/tracking/TrackingViewsModels.kt`, closing all 5 `§2.5` raw SQLite/`Cursor` backdoors via typed `TrackingViewsDatabaseManager` queries & single shared mappers (`§2.1`), fixing singleton Activity leak & `@Volatile` DCL, injecting dispatchers, atomic `configUpdateTrigger.update { it + 1 }`, batch `getAllDeviceNames()` lookup, `newSourceDeviceName` persistence, and `39`-entry Detekt burn-down (`N/A - 0 string changes`). |
| `1.0.138` | 2026-12-30 | Lane 2 Author (`ATT-10157`, `--as agent1`) | `ATT-10157` | Promoted `REQ-DAT-057` (`REQ-DAT-057.1`–`.5`) to `[Verified]` after rebase onto `sprint/2026-12-30_02_Spät` (`ATT-10976` finalization/discard hardening preserved), targeted JVM/Robolectric/contract unit tests PASS (`0` compiler warnings in touched files), Detekt baseline burn-down (`-327`, `5,377 -> 5,050`), and live `emulator-5554` cold-launch smoke check (`CRASH_LOG_LEN=0`, `ATT-10157_emulator_smoke.png`). |
| `1.0.136` | 2026-12-30 | Lane 2 Author (`ATT-10157`, `--as agent1`) | `ATT-10157` | Added `[Planned]` `REQ-DAT-057` (`REQ-DAT-057.1`–`.5`, `Derived (SW-only)`, Q1–Q5 atomic single-`SHALL` with 4-field Chesterton's Fence audit) for relocating & decomposing `WorkoutRepository` + `PeriodsRepository` + 6 helpers into `repositories/` (`< 1,000` LoC each, injected dispatchers), closing `§2.5` raw `SQLiteDatabase`/`Cursor` and `PreferenceManager` backdoors, removing 4 "Balkönchen" workarounds, and burning down `327` Detekt baseline entries (`N/A - 0 string changes`). |
| `1.0.135` | 2026-12-29 | Lane 3 Author (`ATT-10139`, `--as agent1`) | `ATT-10139` | Promoted `REQ-DAT-055` (`REQ-DAT-055.1`–`.8`) to `[Verified]` after eliminating all `19` upward `database/` dependencies (`0` Compose/`ui.*`/`repositories.*`/`exporter.*`/`cloud.*` imports or FQCNs), relocating `WorkoutClusterRepository` (`1,149` LoC + `WorkoutClusterPreviewQueryHelper`), `HrvReadinessRepository` (`197` LoC), `WorkoutDeletionHelper` (`96` LoC), `KnownLocationsGeometryMath` (`161` LoC) to `repositories/` and `HrvDurabilityCalculator` (`537` LoC) to `physiology/`, retiring all `4` `@CursorProvider` backdoors & ratcheting `BASELINE_ALLOWED_UI_DB_CALLERS` (`15 -> 9`) and external `.getDatabase()` (`ceiling = 14`), decomposing all `5` `> 1,400` LoC monoliths (`WorkoutSummariesDatabaseManager` `2,113` removed from `MAX_MONOLITH_FILE_LOC_BASELINE`, `TrackingViewsDatabaseManager` `1,290`, `WorkoutClusterEngine` `1,088`, `ErtsPostWorkoutRecomputer` `595`, `WorkoutSamplesDatabaseManager` `1,192`) + deleting `16` unused `CREATE_*_V*` constants & dead `sanitizeCorruptedAltitudeWorkouts`, decoupling `ExtremaType`/`WorkoutAutoNamingHelper`/`WorkoutClusterRecencyFormatter`/`HrvReadinessCalculator`, fixing `AthleteMetricsDatabaseManager`/`WorkoutRrRepository`/`RrBeatTimestampReconstructor`, pruning `8` PMD (`58 -> 50`) and `103` `database/` Detekt (`5,746 -> 5,643`) baseline entries, passing `184/184` Tier-1 targeted & contract tests across `19` suites + `:app:detekt` (`0` unbaselined findings), and generating SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10139/`). |
| `1.0.134` | 2026-12-28 | Lane 3 Author (`ATT-10139`, `--as agent1`) | `ATT-10139` | Added `[Planned]` `REQ-DAT-055` (`REQ-DAT-055.1`–`.8`, `Derived (SW-only)`, Q1–Q5 atomic single-`SHALL` with 4-field Chesterton's Fence audit) for zero upward `database/` -> `ui.*`/`repositories.*`/`exporter.*`/`cloud.*` imports & FQCNs with automated contract guard, repository relocation & `@CursorProvider` retirement, UI-decoupled persistence models & calendar-day recency, 5-monolith decomposition & dead-code/baseline burn-down, and `AthleteMetrics`/`WorkoutRrRepository`/`RrBeatTimestampReconstructor` hardening (`N/A - 0 string changes`). |
| `1.0.133` | 2026-12-29 | Lane 1 Author (`ATT-11014`, `--as agent1`) | `ATT-11014` | Promoted `REQ-DAT-056` (`REQ-DAT-056.1`–`.3`) to `[Verified]` after Gate 3 (`ATT-11020`) PASS implementation in `MigrationEngine.kt` (`599/600` LoC, `0` compiler warnings), SWE.3 `persistence_managers.md` (`v1.0.33`), `27/27` targeted JVM & contract unit tests PASS across `6` suites (`MigrationEngineCrossVariantPrefsRemapTest` `4/4`, `MigrationEnginePostRestorePrefsPreservationTest` `5/5`, `MigrationEngineCredentialSanitizationTest` `2/2`, `MigrationEngineLockSpaceRollbackTest` `5/5`, `BackupMigrationCycleTest` `8/8`, `DetailedDesignParityContractTest` `3/3`), `3/3` real Android ART `libcore` instrumented tests PASS on `emulator-5554` (`XmlParserLibcoreCompatAndroidTest`, `0` crash logcat, `G52-04`), `:app:compileOpensourceDebugKotlin` PASS, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-11014/`. |
| `1.0.132` | 2026-12-29 | Lane 1 Author (`ATT-11014`, `--as agent1`) | `ATT-11014` | Added `[Planned]` `REQ-DAT-056` (`REQ-DAT-056.1`–`.3`, `SYSREQ-DEX-005`/`SYSREQ-DEX-006`, Q1–Q5 atomic single-`SHALL` with 4-field Chesterton's Fence audit) for deterministic pre-sanitization cross-variant default `*_preferences.xml` remapping, same-variant preservation, stale other-variant `.xml`/`.xml.bak` cleanup, and fail-closed post-remap sanitization in `MigrationEngine.kt` (`N/A - 0 string changes`). |
| `1.0.131` | 2026-12-28 | Lane 1 Author (`ATT-10990`, `--as agent1`) | `ATT-10990` | Promoted `REQ-MIG-066` (`REQ-MIG-066.6`) to `[Verified]` after guarding `isXIncludeAware = false` in `AuthCredentialsStore.kt` (`587/600` LoC), `32/32` targeted JVM unit tests PASS across `5` suites, `2/2` real Android ART `libcore` tests PASS (`XmlParserLibcoreCompatAndroidTest` on `emulator-5554`, `0` crash logcat), `:app:compileOpensourceDebugKotlin` PASS, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10990/`. |
| `1.0.130` | 2026-12-28 | Lane 1 Author (`ATT-10990`, `--as agent1`) | `ATT-10990` | Amended `REQ-MIG-066` (`[Planned]`, added `REQ-MIG-066.6` with 4-field Chesterton's Fence audit, `SYSREQ-DEX-005`/`SYSREQ-DEX-006`) for Android `libcore`-compatible `setXIncludeAware` guarding in `AuthCredentialsStore.kt:517` while preserving XXE rejection (`N/A - 0 string changes`). |
| `1.0.129` | 2026-12-25 | Lane 1 Author (`ATT-10258`, `--as agent1`) | `ATT-10258` | Promoted `REQ-EXP-060` (`REQ-EXP-060.1`–`.4`) to `[Verified]` after Gate 3 (`ATT-10940`) PASS implementation across `ExportStatusGroupData.kt` (`114/125` LoC), `ExportStatusGroup.kt` (`323/330` LoC), `ExportStatusDataProvider.kt` (`212/220` LoC), `ExportStatusRepository.kt` (`221/225` LoC), `ExportNotificationManager.kt` (`324/330` LoC, `0` DB refs, `1×` `ic_stat_notify_logo`), `ExportManager.java` (`675/685` LoC), `WorkoutSummary.kt` (`894/895` LoC), and `WorkoutDetailTabbedContent.kt` (`1,473/1,475` LoC; `WorkoutRepository.kt` `+0` LoC), `71/71` Tier-1 Play Debug unit/Compose/contract tests PASS across `11` suites (`0` fail/err/skip), `:app:compileOpensourceDebugKotlin` PASS, `:app:detekt` `0` unbaselined issues, `Rule 8.5` EN/DE-130% Compose PNGs + live `emulator-5554` smoke (`CRASH_LOGCAT_CLEAN`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10258/`). |
| `1.0.128` | 2026-12-25 | Lane 1 Author (`ATT-10258`, `--as agent1`) | `ATT-10258` | Added `[Planned]` `REQ-EXP-060` (`REQ-EXP-060.1`–`.4`, `SYSREQ-DEX-001`, `SYSREQ-DEX-004`, Q1–Q5 atomic single-`SHALL` with 4-field Chesterton's Fence audit) for typed `ExportDetail` status & wired `ExportManager.retryFailedExportsAsync` retry CTA, `ExportNotificationManager` Google Drive parity / API 28–32 permission gate / lock-free eviction / `DEBUG` log gating, and `ExportStatusRepository` `Dispatchers.IO` SQLite offload / bounded evicted `statusFlows` / single-source-of-truth formatting consolidation (`N/A - 0 string changes`). |
| `1.0.127` | 2026-12-24 | Lane 3 Author (`ATT-10904`, `--as agent1`) | `ATT-10904` | Refined and promoted `REQ-MIG-071` (`REQ-MIG-071.2`, `.3`, `.4`, `.5`) to `[Verified]`: updated dead `https://www.strava.com/settings/account` target in `StravaBulkExportBrowserLauncher.kt` (`268 / 1,500` LoC) and 9-locale guidance/Toast strings (`strings_migration.xml`) to `https://www.strava.com/account` (`0` stale `/settings/account` hits; `StravaBulkExportGuideUiAndLauncherTest` `9/9` + `TranslationParityTest` `12/12` PASS). |
| `1.0.126` | 2026-12-23 | Lane 3 Author (`ATT-10735`, `--as agent1`) | `ATT-10735` | Promoted `REQ-MIG-073` (`REQ-MIG-073.1`–`.4`) to `[Verified]` after Gate 3 (`ATT-10874`) PASS implementation across `WorkoutDistanceNormalizer.kt` (`191 / 220` LoC), `DistanceOffsetBackfillHelper.kt` (`520 / 520` LoC, `0` `.ui.*` imports), `TcxWorkoutParser.kt`, `GpxWorkoutParser.kt`, `FitWorkoutParser.kt`, `GpxTrackpointParser.kt`, `WorkoutTimestampSanitizer.kt`, `StreamSummaryCalculator.kt`, `LegacyImportEngine.kt`, `WorkoutSensorMergeRepository.kt`, `DatabaseBackfillManager.kt`, `WorkoutMmpRepositoryHelper.kt`, `MigrationEngine.kt`, and `ImportEngine.kt` (`WorkoutRepository.kt` `+0` LoC, `SettingsDataStore.kt` `+0` LoC, `0` compiler warnings on modified files, `:app:detekt` `0` findings), SWE.3 `persistence_managers.md` (`v1.0.28`), `175/175` Tier-1 targeted & contract `:app:testPlayDebugUnitTest --rerun` PASS across `27` suites (`0` fail/err/skip), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10735/`). |
| `1.0.125` | 2026-12-23 | Lane 3 Author (`ATT-10735`, `--as agent1`) | `ATT-10735` | Added `[Planned]` `REQ-MIG-073` (`REQ-MIG-073.1`–`.4`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, Q1–Q5 atomic single-`SHALL` with 4-field Chesterton's Fence audit) for shared pure-JVM TCX/GPX/FIT initial distance offset zero-basing, monotonic multi-lap distance partitioning, anchor-preserving `distanceStream` encoding, and one-time idempotent non-destructive off-Main-thread local DB backfill (`N/A - 0 string changes`). |
| `1.0.124` | 2026-12-23 | Lane 3 Author (`ATT-10677`, `--as agent1`) | `ATT-10677` | Promoted `REQ-MIG-072` (`.1`–`.3`) to `[Verified]` after Gate 3 (`ATT-10872`) PASS implementation in `SecureZipExtractor.kt` (`487 / 490` LoC, `0` compiler warnings, `0` Detekt issues), SWE.3 `persistence_managers.md` (`v1.0.27`), `174/174` Tier-1 targeted & contract `:app:testPlayDebugUnitTest --rerun` PASS across `32` suites (`SecureZipExtractorBackupLimitsTest` `3/3`, `BackupImportSecurityTest` `15/15`, `RestoreJournalAndSecurityHardeningTest` `4/4`, `BackupStagingReuseTest` `4/4`, `MigrationEngineLockSpaceRollbackTest` `5/5`, `0` fail/err/skip), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10677/`). |
| `1.0.123` | 2026-12-23 | Lane 3 Author (`ATT-10677`, `--as agent1`) | `ATT-10677` | Added `[Planned]` `REQ-MIG-072` (`.1`–`.3`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`, Q1–Q5 atomic single-`SHALL` with 4-field Chesterton's Fence audit) separating `.attbackup` extraction ceilings (`4 GiB` single file / `8 GiB` total uncompressed, dynamically bounded by destination usable space headroom) from tight workout `.zip` limits (`512 MiB` / `1 GiB`) while preserving all Zip-Bomb, Zip-Slip, whitelist, symlink, duplicate, and staging-purge security invariants (`N/A - 0 string changes`). |
| `1.0.122` | 2026-12-23 | Lane 3 Author (`ATT-10637`, `--as agent1`) | `ATT-10637` | Promoted `REQ-MIG-071` (`REQ-MIG-071.1`–`.5`) to `[Verified]` across `ImportBackupTabsScreen.kt` (`1,397 / 1,500` LoC), `StravaBulkExportGuideBottomSheet.kt` (`287` LoC), `StravaBulkExportBrowserLauncher.kt` (`268` LoC), `AndroidManifest.xml`, and `9/9` `strings_migration.xml` locales (`en, de, es, fr, it, ja, nl, pl, pt`), `63/63` Tier-1 targeted & contract tests PASS across `7` suites (`0` fail/err/skip), `:app:detekt` `0` weighted issues, live `emulator-5554` verification (`CRASH_LOGCAT_CLEAN`) + `4` `Rule 8.5`-inspected screenshots (`en`/`de` `1.3x` + live emulator), and SHA-256 bundle (`docs/engineering/test_evidence/tickets/ATT-10637/`). |
| `1.0.121` | 2026-12-23 | Lane 3 Author (`ATT-10637`, `--as agent1`) | `ATT-10637` | Added `[Planned]` `REQ-MIG-071` (`REQ-MIG-071.1`–`.5`, `SYSREQ-DEX-005`, Q1–Q5 atomic single-`SHALL`) for the guided Strava Bulk Export request `AppModalBottomSheet`, browser-only `strava.com/settings/account` launcher excluding `com.strava`, crash-safe fallback Toast, and 9-locale parity (`en, de, es, fr, it, ja, nl, pl, pt`). |
| `1.0.120` | 2026-12-23 | Lane 3 Author (`ATT-10859`, `--as agent1`) | `ATT-10859` | Promoted `REQ-MIG-070` (`REQ-MIG-070.1`–`.5`) to `[Verified]` after Gate 3 (`ATT-10864`) PASS implementation across `AutoImportSyncStateStore.kt` (`340` LoC), `AutoImportForegroundObserver.kt` (`108` LoC), `GoogleDriveQueryBuilder.kt` (`70` LoC), `GoogleDriveClient.kt` (`705` LoC), `CloudWorkoutSourceScanner.kt` (`603` LoC), `AutoImportManager.kt` (`553` LoC), and `TrainingApplication.java` (`2,041 / 2,042` LoC), `95/95` Tier-1 targeted & contract tests PASS across `15` suites (`0` fail/err/skip), `:app:compileOpensourceDebugKotlin` PASS, PMD/Detekt/Lint baselines PASS, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10859/`). |
| `1.0.119` | 2026-12-22 | Lane 3 Author (`ATT-10859`, `--as agent1`) | `ATT-10859` | Added `[Planned]` `REQ-MIG-070` (`REQ-MIG-070.1`–`.5`, `SYSREQ-DEX-004`, Q1–Q5 atomic single-`SHALL` with 4-field Chesterton's Fence audit) for incremental Google Drive `modifiedTime` watermark + folder-preserving query, Dropbox per-path `listFolderContinue` cursor + `reset` fallback, bounded persisted `(source, remoteFileId)` processed ledger + disconnect/format invalidation, newest-first Live Sync ordering preserving oldest-first Bulk Import, and foreground-resume `15 min` cooldown trigger (`N/A - 0 string changes`). |
| `1.0.118` | 2026-12-22 | Lane 3 Author (`ATT-10753`, `--as agent1`) | `ATT-10753` | Stage 6 Bounce 1/5 heal on `REQ-EXP-059` (`[Verified]`): extended `RawSensorSidecarFiles.syncFinalizedSidecarsSportMetadata` (`285 / 295` LoC) with `.polar_raw.csv.gz` parity and non-clobbering `bSportType` preservation when `null`/`BSportType.UNKNOWN` (`PostTrimMetadataRecomputer.kt`), switched `RawSidecarAtomicFileMover.rewriteHeaderIfChanged` staging suffix to `.recovered.tmp`, synchronized `RadarRawTelemetryRecorder` metadata updates under `sessionLock` + `metadataLock` with salvaged-header preservation and `> 1L -> <= 1L` anti-downgrade, and verified `224/224` targeted tests across `15` suites (`TrackerService.java` `3,219 / 3,220` LoC). |
| `1.0.117` | 2026-12-21 | Lane 3 Author (`ATT-10753`, `--as agent1`) | `ATT-10753` | Extended `REQ-EXP-059.2`–`.5` (`[Verified]`, `Q1`–`Q5` compliant) across `RadarRawTelemetryRecorder.kt`, `RawSensorSidecarFiles.kt` (`246` LoC), `RawSidecarAtomicFileMover.kt`, `SmartphoneRawTelemetryRecorder.kt`, `PostTrimMetadataRecomputer.kt`, and `TrackerService.java` (`3,219/3,220` LoC) for `.radar_raw.csv.gz` live/post-trim `sportId` header synchronization and stop-teardown non-reversion (`194/194` targeted unit & contract tests PASS across `13` suites; `N/A - 0 string changes`). |
| `1.0.116` | 2026-12-21 | Lane 2 Author (`ATT-10678`, `--as agent1`) | `ATT-10678` | Promoted `REQ-MIG-069` (`.1`–`.3`) to `[Verified]` after Gate 3 (`ATT-10822`) PASS implementation across `DatabaseSchemaRegistry.kt` (`150/160` LoC), `BackupManager.kt` (`482/500` LoC), `MigrationEngine.kt` (`530/540` LoC), SWE.3 `persistence_managers.md`, `98/98` Tier-1 targeted & contract tests PASS across `23` suites (`BackupAndRestoreSdkDbFilteringTest` `4/4`, `BackupManagerWalAndIntegrityTest` `4/4`, `DatabaseSchemaRegistryParityContractTest` `2/2`, `0` fail/err/skip, `0` compiler warnings on modified files), PMD/Detekt/Lint baselines PASS, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10678/`). |
| `1.0.115` | 2026-12-21 | Lane 2 Author (`ATT-10678`, `--as agent1`) | `ATT-10678` | Added `[Planned]` `REQ-MIG-069` (`.1`–`.3`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`, Q1–Q5 compliant with 4-field Chesterton's Fence audit) for app-owned `.attbackup` database allowlist (excluding third-party SDK DBs & `-wal`/`-shm`/`-journal` sidecars), backward-compatible legacy SDK DB ignore & pre-swap staging purge, and preserved fail-closed rejection of unknown/forward-version DBs (`N/A - 0 string changes`). |
| `1.0.114` | 2026-12-19 | Lane 3 Author (`ATT-10720`, `--as agent1`) | `ATT-10720` | Added and promoted `REQ-DAT-054` (`.1`–`.4`, `Q1`–`Q5` compliant with Chesterton's Fence audit, `Derived (SW-only)`) to `[Verified]` across `WorkoutSamplesColumnCache.kt` (`208 / 1,500`), `WorkoutSamplesDatabaseManager.java` (`1,480 / 1,500`), `WorkoutRepository.kt` (`5,057 / 5,117`), `SqliteSchemaUtils.kt` (`289`), `MultisportLapSamplesRepositoryHelper.kt` (`221`), SWE.3 `persistence_managers.md` & `workout_repository.md`, `99/99` Tier-1 targeted & contract tests PASS across `15` suites (`WorkoutSamplesColumnCacheTest` `6/6`, `0` fail/err/skip, `0` warnings on modified files), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10720/` (`N/A - 0 string changes`). |
| `1.0.113` | 2026-12-18 | Lane 3 Author (`ATT-10641`, `--as agent1`) | `ATT-10641` | Promoted `REQ-DAT-053` (`.5`–`.8`) to `[Verified]` after Gate 3 (`ATT-10698`) PASS implementation across `PowerOutlierClassifier.kt` (`384`), `WorkoutPowerOutlierQueries.kt` (`365`), `PowerOutlierBackfillHelper.kt` (`538`), `PowerOutlierBanner.kt` (`324`), SQLite v39 migration (`WorkoutSummariesDatabaseManager.java` `3,082/3,148`), `WorkoutRepository.kt` (`5,052/5,117`), `9/9` locale parity in `strings_workout_details.xml`, `134/134` Tier-1 targeted unit/migration/Compose/contract tests PASS (`0` fail/err/skip), live `emulator-5554` v38->v39 migration + `power_outlier_backfill_v1.done` verification (`CRASH_LOGCAT_CLEAN`), `read_file` visual inspection of EN & DE `1.3x` Light/Dark banners (`Rule 8.5`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10641/`). |
| `1.0.112` | 2026-12-18 | Lane 3 Author (`ATT-10641`, `--as agent1`) | `ATT-10641` | Refined `REQ-DAT-053` (`[Planned]`, added `REQ-DAT-053.5`–`REQ-DAT-053.8`, `REQ-PRO-161` `Q1`–`Q5` compliant with Chesterton's Fence audit) for two-tier workout-level power outlier detection (Tier 1 cascading hard physiological ceilings/raw contamination/EF `> 5.0 W/bpm` + Tier 2 `2.2x` personal-median EF soft anomaly), SQLite v39 `powerOutlierState` user-override persistence, ingestion/finalization/idempotent backfill auto-exclusion, and 9-locale workout detail banners (`en, de, es, fr, it, ja, nl, pl, pt`). |
| `1.0.111` | 2026-12-18 | Lane 2 Author (`ATT-10640`, `--as agent1`) | `ATT-10640` | Promoted `REQ-MIG-068` (`REQ-MIG-068.1`–`.4`) to `[Verified]` across `LegacyTcxLapRepairInputStream.kt` (`549` LoC) and `TcxParser.kt` (`760` LoC) (`114/114` targeted tests PASS across `33` suites incl. `TcxParserTest` `8/8`, `TcxWorkoutParserTest` `8/8`, `TcxCourseParserTest` `6/6`, `StravaBulkExportImporterTest` `7/7`, `TCXFileWriterLapTest` `5/5`, `ArchitectureConformanceContractTest` `16/16`; `:app:detekt` `0` findings; `0` compiler warnings on modified files). |
| `1.0.110` | 2026-12-18 | Lane 2 Author (`ATT-10640`, `--as agent1`) | `ATT-10640` | Added `[Planned]` `REQ-MIG-068` (`REQ-MIG-068.1`–`.4`, `SYSREQ-DEX-002`, Q1–Q5 atomic single-`SHALL`) for O(1)-memory streaming legacy TCX missing `<Lap><Track>` header repair, XML edge-case & multi-lap/Course preservation, `TcxWorkoutParser`/`StravaBulkExportImporter` ingestion, and `TCXFileWriter` lap-0 regression contract (`N/A - 0 string changes`). |
| `1.0.109` | 2026-12-17 | Lane 1 Author (`ATT-10625`, `--as agent1`) | `ATT-10625` | Promoted `REQ-EXP-059` (`REQ-EXP-059.1`–`.4`) to `[Verified]` after targeted warm verification (`PolarRawTelemetryRecorderTest` `19/19`, `PolarRawTelemetryReaderTest` `10/10`, `SmartphoneRawTelemetryRecorderTest` `13/13`, `PhoneRawTelemetryReaderTest` `5/5`, `PhoneRawSidecarRecoveryTest` `4/4`, `RawTelemetryRecorderConcurrencyTest` `4/4`, `TrackerServiceFinalizationTest` `45/45`, `TrackerServiceCrashRecoveryCharacterisationTest` `7/7`, `TrackerServiceErtsFinalizationTest` `2/2` = `109/109` PASS, `0` fail/err/skip; `:app:detekt` `0` findings). |
| `1.0.108` | 2026-12-17 | Lane 1 Author (`ATT-10625`, `--as agent1`) | `ATT-10625` | Promoted `REQ-EXP-059` (`REQ-EXP-059.1`–`.4`) to `[Implemented]` across `RawSidecarAtomicFileMover.kt`, `PolarRawMetadata.kt`, `PolarRawTelemetryRecorder.kt`, `PolarRawSidecarRecovery.kt`, `PhoneRawMetadata.kt`, `SmartphoneRawTelemetryRecorder.kt`, `RawSensorSidecarFiles.kt`, and `TrackerService.java` (`:app:detekt` `0` findings). |
| `1.0.107` | 2026-12-17 | Lane 1 Author (`ATT-10625`, `--as agent1`) | `ATT-10625` | Added `[Planned]` `REQ-EXP-059` (`REQ-EXP-059.1`–`.4`, `SYSREQ-DEX-001`, Q1–Q5 atomic single-`SHALL`) for single finalized `polar_raw.csv.gz` metadata header with negotiated Hz, streaming bounded-memory header rewrite, unambiguous `bSportType`/`sportDbId` fields across both Polar and phone sidecars, and backwards-compatible legacy reading (`N/A - 0 string changes`). |
| `1.0.106` | 2026-12-17 | Lane 1 Author (`ATT-10626`, `--as agent1`) | `ATT-10626` | Stage 6 Bounce 1/5 heal alignment on `[Verified]` `REQ-EXP-058`: guarded `resolveAndRefreshCredential()` post-refresh re-read against mid-refresh disconnect resurrection & cross-account switch, enforced `refreshToken` identity and non-null `candidateExp` in `shouldPersistOver()` (`DropboxUploader.java` `296/300` LoC), and added Bounce 1 regression tests (`35/35` Tier-1 targeted PASS across `6` suites). |
| `1.0.105` | 2026-12-17 | Lane 1 Author (`ATT-10626`, `--as agent1`) | `ATT-10626` | Promoted `REQ-EXP-058` (`REQ-EXP-058.1`–`.4`) to `[Verified]` after `DropboxUploader.java` (`277/300` LoC) implementation, `33/33` Tier-1 targeted & contract tests PASS across `6` suites (`0` fail/err/skip, `0` compiler warnings on modified files), and `auto_gate.py` SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10626/`). |
| `1.0.104` | 2026-12-17 | Lane 1 Author (`ATT-10626`, `--as agent1`) | `ATT-10626` | Added `[Planned]` `REQ-EXP-058` (`REQ-EXP-058.1`–`.4`, `SYSREQ-DEX-004`, Q1–Q5 atomic single-`SHALL`) for synchronized Dropbox OAuth token refresh, refreshed credential persistence, transient vs permanent `DbxOAuthException` retry classification, and non-null diagnostic error formatting (`N/A - 0 string changes`). |
| `1.0.103` | 2026-12-16 | Lane 1 Author (`ATT-10247`, `--as agent1`) | `ATT-10247` | Stage 6 Bounce 1/5 heal alignment on `[Verified]` `REQ-EXP-057`: wired `StravaActivitySection.kt` (`610/615` LoC) to `getAllSegmentSummaries()` + `rethrowIfCancellation()`, synchronized `fetchAndInsertStream()`/`addOrUpdateSegmentOnDb()` with `clearSegmentsCache()` under `dbWriteLock` + `CountDownLatch` regression test, linked `REQ-EXP-057` under `SYSREQ-DEX-003` in `system_software_traceability.md` & `sysreq_data_exchange.md`, and synced exact LoC (`SegmentsRepository.kt` `744/750`, `StravaSegmentsSyncWorker.kt` `113/125`, `StravaActivitySection.kt` `610/615`, `StravaUploader.kt` `950/955`). |
| `1.0.102` | 2026-12-16 | Lane 1 Author (`ATT-10247`, `--as agent1`) | `ATT-10247` | Promoted `REQ-EXP-057` (`REQ-EXP-057.1.1`–`.4.2`) to `[Verified]` after Gate 3 (`ATT-10616`) PASS implementation across `SegmentsRepository.kt` (`717/750` LoC), `StravaSegmentsSyncWorker.kt` (`109/125` LoC), `StravaActivitySection.kt` (`609/615` LoC), and `StravaUploader.kt` (`950/955` LoC), `122/122` Tier-1 targeted & contract tests PASS across `15` suites (`0` fail/err/skip), `0` new compiler warnings on modified files, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10247/`). |
| `1.0.101` | 2026-12-16 | Lane 1 Author (`ATT-10247`, `--as agent1`) | `ATT-10247` | Added `[Planned]` `REQ-EXP-057` (`REQ-EXP-057.1.1`–`.4.2`, `SYSREQ-DEX-003`) re-homed from `STB` to `EXP` for `SegmentsRepository` non-destructive Strava error handling, single-pass `BSportType.UNKNOWN` sync, off-Main-thread `init`/persistence, `StravaSegmentsSyncWorker` I/O offload/retry/dedup, validated stream parsing with nullable altitude, `CancellationException` propagation, serialized cache/purge fencing, and `resetForTesting()` scope cancellation (`ATT-10184` *G-01*..*G-04*). |
| `1.0.99` | 2026-12-14 | Lane 3 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Promoted `REQ-EXP-056` (`.1`–`.4`) to `[Verified]` after Gate 3 (`ATT-10556`) PASS implementation across `RadarRawTelemetryRow.kt` (`485`), `RadarRawSidecarRecovery.kt` (`278`), `RadarRawTelemetryRecorder.kt` (`611`), `RawSensorSidecarFiles.kt` (`191`), `BTLERadarDevice.java` (`1,489/1,500`), `ANTBikeRadarDevice.kt` (`720`), `TrackerService.java` (`3,205/3,220`), and `SensorDiagnosticBundlePackager.kt` (`240`), `148/148` Tier-1 targeted & contract tests PASS across `10` suites (`0` fail/err/skip), `0` compiler warnings on modified files, live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` (`ATT-10547_emulator_smoke.png`, `0` phantom `raw_sensor` files on default opt-out), SWE.2/SWE.3/SYS.2 doc grounding, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10547/`). |
| `1.0.98` | 2026-12-14 | Lane 1 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Added `[Planned]` `REQ-EXP-056` (`.1`–`.4`, `SYSREQ-TRK-001`, `SYSREQ-DEX-001`, `SYSREQ-DEX-004`, Q1–Q5 compliant) for opt-in `CLOCK_BOOTTIME`-synchronized `.radar_raw.csv.gz` sidecar recording across BLE V2 (`6a4e3204`), BLE V1 (`6a4e3203`), and ANT+ (`0x30`/`0x31`), crash `.tmp` salvage, `RAW_SENSOR` export/pruning/cascade-deletion parity, and disconnect/transport-switch resilience (`N/A - 0 string changes`). |
| `1.0.97` | 2026-12-12 | Lane 2 Author (`ATT-10200`, `--as agent1`) | `ATT-10200` | Promoted `REQ-MIG-067` (`.1`–`.5`) to `[Verified]` after Gate 3 (`ATT-10468`) PASS implementation and `auto_gate.py` SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10200/`). |
| `1.0.94` | 2026-12-11 | Lane 1 Author (`ATT-10199`, `--as agent1`) | `ATT-10199` | Promoted `REQ-MIG-066` (`.1`–`.6`) to `[Verified]` (`docs/engineering/test_evidence/tickets/ATT-10199/`). |
| `1.0.91` | 2026-12-11 | Lane 2 Author (`ATT-10198`, `--as agent1`) | `ATT-10198` | Added and promoted `REQ-MIG-065` (`.1`–`.6`) to `[Verified]` (`docs/engineering/test_evidence/tickets/ATT-10198/`). |
| `1.0.90` | 2026-12-11 | Lane 1 Author (`ATT-10193`, `--as agent1`) | `ATT-10193` | Promoted `REQ-EXP-055` (`.1`–`.5`) to `[Verified]` (`docs/engineering/test_evidence/tickets/ATT-10193/`). |
| `1.0.100` | 2026-12-16 | Lane 3 Author (`ATT-10445`, `--as agent1`) | `ATT-10445` | Wave 2 feature-structured `Q1`–`Q5` restructuring (`REQ-PRO-161` / `ATT-9522`): organized all `56` REQs into `5` functional capability sections + `1` archive section, backfilled all `10` missing `- **Description**:` blocks grounded in `app/src/main/`, decomposed all `98` bundled multi-`SHALL`/`MUST` clauses into atomic single-`SHALL` numbered sub-requirements, relocated all `35` implementation/process-constraint leakages out of normative `- **Description**:` clauses into `- **Implementation**:`/`- **Invariants**:`, eliminated unverifiable `etc.` phrasing (`Q4`), and preserved 100% of `REQ-*`, `TST-*`, and `SYSREQ-*` traceability links. |
| `1.0.134` | 2026-12-29 | Lane 1 Author (`ATT-10256`, `--as agent1`) | `ATT-10256` | Refined `REQ-RAD-007.1` with 4-field Chesterton's Fence audit (`docs/design_guidelines.md §3.2`, `ATT-10182` `G-13`): designated `RadarSettingsSection` as the single authoritative opt-in configuration surface for `uploadStravaRadarSummary` and retired the competing duplicate toggle from `StravaSettingsDialog`. |
