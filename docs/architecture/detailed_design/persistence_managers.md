# Detailed Design: SQLite Persistence Managers & Schema Lifecycle (ASPICE SWE.3)

**Document ID**: `DOC-ARC-DD-PERSIST`  
**Version**: 1.0.12  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Reviewed (delta since 01b17236)  

**Units**: `BaseDatabaseManager` (`app/src/main/java/com/atrainingtracker/database/BaseDatabaseManager.kt`, 131 LOC), `WorkoutSummariesDatabaseManager` (`app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutSummariesDatabaseManager.java`, 3,100 LOC), `WorkoutSummariesSchemaAndAltitudeHelper` (`app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutSummariesSchemaAndAltitudeHelper.kt`, 146 LOC), `WorkoutSamplesDatabaseManager` (`WorkoutSamplesDatabaseManager.java`, 1,459 LOC), `WorkoutSamplesHrRrBackfillHelper` (`app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutSamplesHrRrBackfillHelper.kt`, 335 LOC), `ErtsRunningDynamicsRecomputer` (`app/src/main/java/com/atrainingtracker/trainingtracker/database/ErtsRunningDynamicsRecomputer.kt`, 278 LOC), `LapsDatabaseManager` (`LapsDatabaseManager.java`, 738 LOC), `WorkoutClusterDatabaseManager` (`WorkoutClusterDatabaseManager.kt`, 863 LOC), `DevicesDatabaseManager` (`app/src/main/java/com/atrainingtracker/banalservice/database/DevicesDatabaseManager.java`, 1,648 LOC), `DevicesDatabaseMigrationV17Helper` (`app/src/main/java/com/atrainingtracker/banalservice/database/DevicesDatabaseMigrationV17Helper.kt`, 293 LOC), `DevicesDatabaseMigrationV18Helper` (`app/src/main/java/com/atrainingtracker/banalservice/database/DevicesDatabaseMigrationV18Helper.kt`, 227 LOC)  
**Collaborators**: `DatabaseConnectionManager`, `OpenDatabaseTracker`, `SqliteSchemaUtils`, `DatabaseSchemaRegistry`, `DatabaseExtensions.kt`, `LapRunningDynamics`, `ErtsPostWorkoutRecomputer`, `AttFusedStepLengthEstimator`, `RaceResultsSchema`, `RaceResultsStore`, `WorkoutPauseSchema`, `WorkoutPauseStore`, `WorkoutPauseRepository`, `WorkoutMmpBenchmarkQueries`, `AthleteMmpBenchmarkQueries`, `WorkoutRrDatabaseManager`, `WorkoutRrRepository`, `WorkoutRepository`, `WorkoutClusterRepository`, `DeviceDataRepository`, `ItpmsSessionCoordinator`  
**SWE.2 Alignment**: `docs/architecture.md` §1.1, §2, §4.1, §4.3, §4.9, §5.1 (`IF-SWE-06`, `ADR-004`)  
**Requirement Trace**: `REQ-DAT-025`, `REQ-DAT-034`, `REQ-DAT-045`, `REQ-DAT-047`, `REQ-DAT-049`, `REQ-DAT-051`, `REQ-DAT-053`, `REQ-EXP-054`, `REQ-FIL-065`, `REQ-FIL-072`, `REQ-FIL-075`, `REQ-MIG-041`, `REQ-MIG-046`, `REQ-MIG-057`, `REQ-NFR-010`, `REQ-NFR-011`, `REQ-PRO-114`, `REQ-PRO-129.2`, `REQ-REV-026`, `REQ-REV-027`, `REQ-SEN-036`, `REQ-SET-141`, `REQ-STB-046`, `REQ-STB-047`, `REQ-TRK-026`, `REQ-WKO-041`, `REQ-WKO-042`

---

## 1. Composite State Model
All persistent workout, telemetry-series, cluster, and sensor-pairing SQLite stores share a unified open/quiesce/reopen and schema-migration lifecycle (`ADR-004`):
1. **Singleton & Handle Lifecycle (`BaseDatabaseManager` & `OpenDatabaseTracker`)**:
   - All 10 legacy Java `*DatabaseManager` singletons extend `BaseDatabaseManager<H : SQLiteOpenHelper>` (double-checked `@Volatile` `cInstance` + `@Volatile var mDatabase: SQLiteDatabase?`, registered in `OpenDatabaseTracker`).
   - `WorkoutClusterDatabaseManager` manages `WorkoutClusterDbHelper` (`DB_NAME = "RouteClusters.db"`, `DB_VERSION = 11`, table `RouteClusters` via `WorkoutClusterContract`) using matching `@Volatile instance` + `mDatabase` DCL.
2. **Schema Versions & Registry Parity (`DatabaseSchemaRegistry`)**:
   - `WorkoutSummariesDbHelper`: `DB_NAME = "WorkoutSummaries.db"`, `DB_VERSION = 38` (tables: `WorkoutSummaries` incl. `excludeFromPrs`, `ExtremumValues` with `UNIQUE` `idx_extrema_workout_sensor_extrema` via `WorkoutSummariesSchemaAndAltitudeHelper.migrateToV38`, `AccumulatedSensors`, `workout_photos`, `cardio_power_dynamics`, `RaceResults` 27 columns incl. `notes` & 8 nullable Triathlon Swim/T1/Bike/T2/Run split columns via `RaceResultsSchema.migrateToV37`, `workout_pauses` via `WorkoutPauseSchema`).
   - `WorkoutSamplesDbHelper`: `DB_NAME = "WorkoutSamples.db"`, `DB_VERSION = 1` (dynamic per-workout tables `"<fileBaseName>"` generated via `getTableName()` & `makeColumns()`).
   - `LapsDbHelper`: `DB_NAME = "Laps.db"`, `DB_VERSION = 4` (table `Laps` with 5 nullable `REAL` Running Dynamics average columns `avgVerticalOscillation_cm`, `avgGroundContactTime_ms`, `avgGroundContactBalance_pct`, `avgStepLength_m`, `avgVerticalRatio_pct`; zero `.ui.*` imports via `database.LapRunningDynamics`).
   - `WorkoutClusterDatabaseManager`: `DB_NAME = "RouteClusters.db"`, `DB_VERSION = 11` (`WorkoutClusterDbHelper`).
   - `DevicesDbHelper`: `DB_NAME = "Devices.db"` (exact `DB_NAME`), `DB_VERSION = 18` (tables: `Devices4`, `BTSpecific`, `BikePowerSensorFlags`; strictly 3 Smartphone rows on fresh install: `SPEED_AND_LOCATION_GPS`, `SPEED_AND_LOCATION_GOOGLE_FUSED`, `ATT_FUSED`).
   - `DatabaseSchemaRegistry.SUPPORTED_DB_VERSIONS` references each helper's `DB_VERSION` constant directly (zero duplicated integer literals, `Rule 62`).
3. **Backup Quiescence State (`DatabaseConnectionManager`)**:
   - `quiesceAllDatabases(context, closeConnections)` checkpoints WAL logs via `checkpointWithRetry(..., mode = "TRUNCATE")` under `databaseLock` (`ReentrantReadWriteLock`) and closes active handles cleanly without opening closed databases (`getActiveDatabases()` -> `OpenDatabaseTracker.getOpenDatabases()`).

---

## 2. Dynamic State Machine (`stateDiagram-v2`)

### 2.1 Database Handle, Quiescence & Reopen Lifecycle
```mermaid
stateDiagram-v2
    [*] --> UNINITIALIZED: Singleton instantiated [mDatabase == null]
    UNINITIALIZED --> OPEN: getDatabase() -> mDbHelper.writableDatabase [onCreate / onUpgrade]
    OPEN --> OPEN: Query / WAL Transaction [mDatabase.isOpen == true]
    OPEN --> QUIESCED_CLOSED: DatabaseConnectionManager.quiesceAllDatabases() -> checkpointWithRetry(TRUNCATE) + close()
    OPEN --> QUIESCED_CLOSED: closeDatabase()
    QUIESCED_CLOSED --> REOPENED: getDatabase() [ATT-289: mDbHelper.close() then writableDatabase]
    REOPENED --> OPEN: mDatabase updated and registered in OpenDatabaseTracker
```

### 2.2 Dynamic Per-Workout Sample Table Lifecycle (`WorkoutSamplesDatabaseManager`)
```mermaid
stateDiagram-v2
    [*] --> ABSENT: New workout session created
    ABSENT --> CREATED: createNewTable(workoutName, sensorTypes) [getTableName + makeColumns]
    CREATED --> RECORDING_1HZ: TrackerService / WorkoutRepository.recordLiveSample()
    RECORDING_1HZ --> SCHEMA_HEALED: SQLException missing column -> WorkoutRepository.handleMissingColumns() ALTER TABLE ADD COLUMN
    SCHEMA_HEALED --> RECORDING_1HZ: Retry sample insert
    RECORDING_1HZ --> FINALIZED_READABLE: markWorkoutFinishedBlocking() [FINISHED = 1]
    FINALIZED_READABLE --> DELETED: deleteWorkout(baseFileName) DROP TABLE IF EXISTS
    DELETED --> [*]
```

---

## 3. Events, Guards & Transitions

| Trigger / Event | Pre-State & Guard | Transition / Side Effect | Target State |
| :--- | :--- | :--- | :--- |
| `getDatabase()` (`BaseDatabaseManager`) | `mDatabase == null \|\| !mDatabase.isOpen` | Synchronize on `this`; if stale `mDatabase != null` (closed externally by `quiesceAllDatabases`), call `mDbHelper.close()` (`ATT-289`); open `mDbHelper.writableDatabase`; register in `OpenDatabaseTracker` | `OPEN` |
| `onCreate(db)` / `onUpgrade(db, oldVersion, newVersion)` | Fresh install or `oldVersion < DB_VERSION` | Execute `CREATE TABLE` / `CREATE INDEX IF NOT EXISTS` symmetrically; non-destructive `SqliteSchemaUtils.addColumnIfNotExistsLenient()` (`PRAGMA table_info` + quoted identifier safety) with explicit safe `DEFAULT` values on `NOT NULL` columns; zero synchronous heavy backfills inside `onUpgrade` (`REQ-MIG-046.2`) | `OPEN` (current schema) |
| `WorkoutSamplesDatabaseManager.createNewTable(workoutName, sensorTypes)` | Valid `workoutName` (`!null`, `!blank`, `!= "null"`, `escaped.length <= 64`) | Build quoted SQLite table via `getTableName(workoutName)` and typed columns via `makeColumns(sensorTypes)` (`INTEGER` -> `int`, `DOUBLE` -> `real`, `STRING` -> `text`) | `CREATED` |
| `DatabaseConnectionManager.quiesceAllDatabases(context, closeConnections)` | Backup / `.attbackup` restore quiescence | Fetch open handles via `OpenDatabaseTracker.getOpenDatabases()`; run `checkpointWithRetry(db, "TRUNCATE", maxRetries = 3)` (`10/25/50 ms` backoff); close handles when `closeConnections == true` | `QUIESCED_CLOSED` |
| `WorkoutSummariesDatabaseManager.updateWorkoutData(workoutData)` | Valid `WorkoutData` | Write summary columns (`WORKOUT_NAME`, `SPORT_ID`, `B_SPORT`, `EQUIPMENT_ID`, `RACE`, `EPIC`, `EXCLUDE_FROM_PRS`, `RPE`, `FEEL`, `CLUSTER_ID`, spatial bounds, etc.) to `WorkoutSummaries` | `OPEN` |
| `WorkoutSamplesDatabaseManager.patchMissingHeartRateSamples(...)` / `patchMissingHrAndRrSamples(...)` (`WorkoutSamplesHrRrBackfillHelper`) | Valid `baseFileName` & samples | Align 1-Hz offline Polar HR/RR samples (`<= 5_000 ms`) into strictly `NULL`/`<= 0` cells of main `HR`, main `RR_INTERVAL` (when RR exists), and existing Polar H10 per-device `"HR (<dev>)"`/`"RR_INTERVAL (<dev>)"` columns via `PRAGMA table_info`, double-quote escaping, and missingness-flag no-op skip inside one SQLite transaction (`REQ-SET-141.1`) | `FINALIZED_READABLE` |
| `DevicesDatabaseManager.onUpgrade(..., 17)` / `DevicesDatabaseMigrationV17Helper` | `oldVersion < 17` | Atomically unify legacy `SPEED_AND_LOCATION_ATT_FUSED` + `ALTITUDE_AND_SLOPE_ATT_FUSED` rows into one canonical `DeviceType.ATT_FUSED` row, preserve partial-pairing intent in `AttFusedPreferences`, and schema-guardedly remap retired IDs across `FlexibleGenericView.db`/`TrackingViews.db`, `ActiveDevices.db`, and `Equipment.db` (`REQ-FIL-065.2`) | `OPEN` (v17) |
| `DevicesDatabaseManager.onUpgrade(..., 18)` / `DevicesDatabaseMigrationV18Helper` | `oldVersion < 18` | Atomically absorb & delete retired `ALTITUDE_FROM_PRESSURE` and `ALTITUDE_FROM_POSITION` rows into canonical `DeviceType.ATT_FUSED`, carry over pairing intent into `AttFusedPreferences`/`AttFusedAltitudePreferences` (handling chained `v16 -> v18` `.attbackup` restores and position-only `ATT_FUSED` + DEM-only cases), and DRY-reuse `DevicesDatabaseMigrationV17Helper.remapCrossDatabaseDeviceIds()` (`REQ-FIL-072.1`) | `OPEN` (v18) |
| `DevicesDatabaseManager.resetBaselineCircumference(deviceID)` | `deviceID > 0` | Persist three-state iTPMS sentinel `BASELINE_PENDING_RECALIBRATION = -1.0` into `Devices4.baselineCircumference` (zero schema bump; `> 0.0` calibrated, `0.0` legacy/new unset eligible for one-time `SOURCE_GNSS_AUTO` backfill, `-1.0` explicit reset armed for silent GNSS learning without history backfill; `REQ-SEN-036.4`) | `OPEN` (v18) |

---

## 4. Interfaces, Threading, Resource Constraints & Error Handling

### 4.1 Interfaces (`IF-SWE-06`, `ADR-004`)
| Interface | Direction | Contract / Symbols |
| :--- | :--- | :--- |
| `IF-SWE-06` | `TrackerService` / Repositories -> SQLite Managers | `WorkoutSamplesDatabaseManager` (`createNewTable`, `deleteWorkout`, `calcExtremaValue`, `existsTable`, `getTableName`, `patchMissingHeartRateSamples`, `pruneAndShiftSamples`), `WorkoutSummariesDatabaseManager` (`updateWorkoutData`, `getWorkoutCursor`, `getCursorForAllWorkouts`, `getWorkoutClusterStatsForAllClusters`, `setPolarSyncPending`, `clearPolarSyncPending`), `WorkoutClusterDatabaseManager` (`mapCursorToCluster`, `fromCursorBatchKeys`, `getClusterNamesForIds`, `isNameTaken`, `deleteAllClusters`), `DevicesDatabaseManager` (`getAllDevicesForCache`, `getDeviceCursor`, `getCursorForAllDevices`, `isANTDeviceInDB`) |
| Quiescence & Migration | `BackupOrchestrator` / `ImportEngine` -> `DatabaseConnectionManager` | `BaseDatabaseManager` (`getDatabase`, `closeDatabase`, `isDatabaseOpen`), `checkpointAll`, `quiesceAllDatabases`, `checkpointWithRetry`, `getActiveDatabases` + `DatabaseSchemaRegistry.getMaxSupportedVersion()` |
| Repository Encapsulation (`Rule 81`) | UI / ViewModels -> Repositories (`IF-SWE-02`) | New UI/ViewModel code MUST consume `WorkoutRepository`, `WorkoutClusterRepository`, and `DeviceDataRepository` rather than calling `*DatabaseManager` or `Cursor` getters directly |

### 4.2 Threading & Synchronization
* **No Main-Thread SQLite I/O**: Live 1-Hz inserts serialize on `TrackerService.mDbExecutor`; repository queries, crop/delete cascades, and imports execute on `Dispatchers.IO`; `KnownLocationsRepository` uses single-threaded `dbDispatcher`.
* **Monitor & Read/Write Locks**: `BaseDatabaseManager.getDatabase()` uses `@Volatile` DCL + `synchronized (this)`; `closeDatabase()` and `setDatabaseForTesting()` are `@Synchronized`; `DatabaseConnectionManager.databaseLock` (`ReentrantReadWriteLock`) coordinates backup/restore quiescence.
* **Passive `onOpen`**: `WorkoutSummariesDbHelper.onOpen()` is strictly passive (zero mutations, zero background thread allocations per `REQ-CON-017`).

### 4.3 Error Handling & Fault Recovery
* **Transparent Backup Reopen (`ATT-289`)**: When `quiesceAllDatabases` closes an active `SQLiteDatabase`, the next `getDatabase()` call detects `!db.isOpen`, closes `mDbHelper` cleanly, and opens a fresh writable connection instead of throwing `IllegalStateException`.
* **Identifier & Schema Defensive Guards**: `WorkoutSamplesDatabaseManager.getTableName()` rejects `null`, blank, literal `"null"`, or `> 64`-char names (`REQ-TRK-026.2`); `SqliteSchemaUtils.hasColumn()` & `addColumnIfNotExistsLenient()` inspect `PRAGMA table_info` with deterministic `.use` cursor closure; `TryWithResourcesCursorAuditTest` enforces zero cursor leaks across all managers.
* **Corrupt / Unrecognized Enum Tolerance**: `DevicesDatabaseManager.getAllDevicesForCache()` and `WorkoutClusterDatabaseManager.mapCursorToCluster()` use `EnumUtils.safeValueOfOrNull` / `safeEnumValueOf` so unknown persisted enum strings degrade safely rather than crashing (`SafeEnumDeserializationAuditTest`).

### 4.4 Resource Constraints
* **Write Latency & Storage Budgets**: `< 30 ms` p99 1-Hz sample insert latency (`REQ-NFR-010`, `MeasuredNfrBenchmarkTest`); `~360 KB/h` storage growth (`~3.6 MB` per 10h session, `REQ-NFR-011`) enabled by dynamic per-workout column pruning (`makeColumns`) and `ENCODING_STEP_SIZE = 20` s downsampled summary polylines/streams.
* **Identifier & Checkpoint Ceilings**: SQLite sample table names capped at `64` chars (`getTableName()`); `checkpointWithRetry` bounded to `3` retries (`10/25/50 ms` backoff); `WorkoutSummariesDatabaseManager` batch cluster stats use `GROUP BY` single-pass queries instead of $N+1$ lookups (`REQ-DAT-045`).
* **Unit LoC Ceilings**: `WorkoutSummariesDatabaseManager.java` (`3,100 / 3,148` LoC), `WorkoutSummariesSchemaAndAltitudeHelper.kt` (`146 / 1,500` LoC), `DevicesDatabaseManager.java` (`1,648 / 1,671` LoC), `DevicesDatabaseMigrationV17Helper.kt` (`293 / 300` LoC), `DevicesDatabaseMigrationV18Helper.kt` (`227 / 260` LoC), `WorkoutSamplesDatabaseManager.java` (`1,459 / 1,500` LoC), `WorkoutSamplesHrRrBackfillHelper.kt` (`335 / 350` LoC), `WorkoutClusterDatabaseManager.kt` (`863 / 1,500` LoC), `BaseDatabaseManager.kt` (`131 / 1,500` LoC) (`ArchitectureConformanceContractTest`).

---

## 5. Verification & Unit Test Traceability

| Test Class (`app/src/test/...`) | Verified Behavior & Invariants |
| :--- | :--- |
| `WorkoutSummariesDatabaseManagerTest`, `WorkoutSummariesRealSqliteMigrationTest`, `WorkoutSummariesRaceResultsMigrationTest`, `WorkoutSummariesEpicMigrationTest`, `WorkoutSummariesExcludePrMigrationTest`, `WorkoutSummariesDatabaseManagerMigrationV31Test`, `DatabaseIntegrityConcurrencyAndLocaleTest` | `WorkoutSummaries.db` v38 `onCreate`/`onUpgrade` parity (`UNIQUE` `idx_extrema_workout_sensor_extrema`, `excludeFromPrs`), `RaceResults` cascade/CRUD, `EXTREMA_VALUES` race-free upsert, numeric `CAST(strftime('%s', ...) AS INTEGER)` & SQL binding, Case B `[t0Ms, t1Ms]` + `AVG` drift, `PolarPendingSyncData`, cluster stats (`REQ-DAT-051`, `REQ-DAT-053`, `REQ-MIG-046`, `REQ-STB-047`) |
| `WorkoutSamplesDatabaseManagerTest`, `WorkoutSamplesDatabaseManagerEscapingTest`, `WorkoutSamplesHrBackfillTest` | Dynamic per-workout table creation (`getTableName` 64-char/null guard, `makeColumns`), 1-Hz HR backfill, `att_fused` / `ATT Fused` retroactive altitude drift correction (`REQ-FIL-072.3`), crop/lap sample mutations (`REQ-TRK-026`, `REQ-SET-130`) |
| `WorkoutClusterRealSqliteMigrationTest`, `WorkoutClusterDatabaseConnectionTest`, `WorkoutClusterMapperTest` | `RouteClusters.db` v11 `onCreate`/`onUpgrade` parity, `WorkoutCluster` & `WorkoutBatchKeys` cursor mapping symmetry (`REQ-DAT-025`) |
| `DevicesDatabaseManagerTest`, `DevicesDatabaseManagerMigrationTest`, `DevicesDatabaseManagerMigrationV16Test`, `DevicesDatabaseManagerMigrationV17Test`, `DevicesDatabaseManagerMigrationV18Test`, `BleDisStringSanitizerTest` | `Devices.db` v18 `onCreate`/`onUpgrade` parity, unified `ATT_FUSED` merge & standalone Baro/DEM retirement + cross-DB ID remap, `.attbackup` v16/v17 restore upgrade, Polar offline/live IMU flags, NUL-byte sanitization (`REQ-CON-060`, `REQ-FIL-065.2`, `REQ-FIL-072.1`) |
| `DatabaseSchemaRegistryParityContractTest`, `PersistenceSqliteIntegrationTest`, `TryWithResourcesCursorAuditTest`, `LapsDbRunningDynamicsMigrationTest`, `LapsDatabaseManagerTest`, `ErtsRunningDynamicsRecomputerTest` | `DatabaseSchemaRegistry` `DB_VERSION` parity (`Rule 62`), `Laps.db` v3 -> v4 symmetric `onCreate`/`onUpgrade`, `.attbackup` & transactional `syncLapRunningDynamics` (`lapCount == 1` fallback, stale-channel nulling, non-RD no-op), post-ERTS `SL`/`VR` refresh preserving hardware columns (`REQ-EXP-054.3`, `REQ-FIL-075.3`), WAL quiescence/reopen (`ATT-289`), `IF-SWE-06` SQLite integration (`INT-SWE-06`), zero cursor leaks |

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | Lane 2 Author (`ATT-9523`, `--as agent1`) | `ATT-9523` | Initial SWE.3 living detailed design specification for SQLite Persistence Managers (`BaseDatabaseManager`, `WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager`, `WorkoutClusterDatabaseManager`, `DevicesDatabaseManager`) and schema/quiescence lifecycle (Finding C-09 AC 2). |
| `1.0.1` | 2026-11-28 | Lane 2 Author (`ATT-9817`, `--as agent1`) | `ATT-9817` | Bumped `WorkoutSummariesDbHelper.DB_VERSION = 34` with symmetric `EXCLUDE_FROM_PRS` (`excludeFromPrs int DEFAULT 0`) migration/persistence, delegated historical MMP benchmark queries to `WorkoutMmpBenchmarkQueries`, updated LoC (`3,126 / 3,148`), and linked `WorkoutSummariesExcludePrMigrationTest` (`REQ-DAT-053`). |
| `1.0.2` | 2026-11-29 | Lane 2 Author (`ATT-9860`, `--as agent1`) | `ATT-9860` | Bumped `DevicesDbHelper.DB_VERSION = 17` (`case 17:` in `onCreate()`), added `DevicesDatabaseMigrationV17Helper.kt` (`293 / 300` LoC) for atomic `ATT_FUSED` unification + partial-pairing master-toggle preservation + schema-guarded cross-DB ID remap, added `getAttFusedDeviceId()` & `.canonical()` fallback in `DevicesDatabaseManager.java` (`1,649 / 1,671` LoC), and linked `DevicesDatabaseManagerMigrationV17Test` (`REQ-FIL-065.2`). |
| `1.0.3` | 2026-11-30 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Extended `WorkoutSummariesDatabaseManager.ExtremaUpdateRecord` with optional `@Nullable Integer count` (5-arg overload preserving 4-arg ABI), hardened `updateCroppedWorkoutSummary()` (4-arg overload preserving 3-arg ABI) to selectively clear only stale derived sensors + `EFFICIENCY_FACTOR`/`AEROBIC_DECOUPLING` while preserving non-sample-column extrema, and added `WorkoutRrDatabaseManager.deleteIntervalsAfterTimestamp()` for atomic tail-trim RR pruning (`3,136 / 3,148` LoC, `REQ-WKO-041`). |
| `1.0.4` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Bumped `WorkoutSummariesDbHelper.DB_VERSION = 35` adding `workout_pauses` & `idx_workout_pauses_workout_start` symmetrically via `WorkoutPauseSchema` (`onCreate`/`onUpgrade < 35`), transactional `deleteWorkout` cascade, `ImportEngine.copyWorkoutPauses` incremental `.attbackup` merge parity, and encapsulated `WorkoutPauseStore` / `WorkoutPauseRepository` (`3,143 / 3,148` LoC, `REQ-WKO-042`). |
| `1.0.5` | 2026-12-01 | Lane 2 Author (`ATT-9948`, `--as agent1`) | `ATT-9948` | Added `DevicesDatabaseManager.BASELINE_PENDING_RECALIBRATION = -1.0` and updated `resetBaselineCircumference(deviceID)` to arm silent GNSS recalibration without a schema bump (`Devices.db` v17 unchanged, `1,655 / 1,671` LoC, `REQ-SEN-036.4`). |
| `1.0.6` | 2026-12-01 | Lane 1 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Bumped `LapsDbHelper.DB_VERSION = 4` (`675 / 760` LoC, zero `.ui.*` imports) adding 5 nullable `REAL` Running Dynamics columns symmetrically (`onCreate`/`onUpgrade < 4`, `DatabaseSchemaRegistry`, `ImportEngine.ALLOWED_LAPS_COLUMNS`), added `database.LapRunningDynamics`, mapped single/batch/save/crop symmetrically (`Rule 20`), and linked `LapsDbRunningDynamicsMigrationTest` (`REQ-EXP-054.3`). |
| `1.0.7` | 2026-12-03 | Lane 1 Author (`ATT-9957`, `--as agent1`) | `ATT-9957` | Bumped `DevicesDbHelper.DB_VERSION = 18` (`case 18:` in `onCreate()`), removed standalone Baro/DEM seeding from `addLocationDevicesToDb()`, added `DevicesDatabaseMigrationV18Helper.kt` (`227 / 260` LoC) for atomic Baro/DEM retirement + preference carry-over + cross-DB ID remap, added `att_fused`/`ATT Fused` resolution in `WorkoutSamplesDatabaseManager.resolveBarometricDeviceNames()` (`1,481 / 1,500` LoC), and linked `DevicesDatabaseManagerMigrationV18Test` (`REQ-FIL-072`). |
| `1.0.8` | 2026-12-03 | Lane 3 Author (`ATT-10007`, `--as agent1`) | `ATT-10007` | Extracted `WorkoutSamplesHrRrBackfillHelper.kt` (`335 / 350` LoC) for single-transaction multi-column gap-only HR/RR & existing Polar H10 per-device column backfill (`COALESCE(?, col)`, missingness-flag exact counting, SQL double-quote escaping, `hasMissingPerDeviceOrRrSamples`), delegating `WorkoutSamplesDatabaseManager.java` (`1,426 / 1,500` LoC, `REQ-SET-141`). |
| `1.0.9` | 2026-12-04 | Lane 3 Author (`ATT-10011`, `--as agent1`) | `ATT-10011` | Added `ErtsRunningDynamicsRecomputer.kt` (`280 / 280` LoC, zero `.ui.*` imports) for post-workout ERTS `STEP_LENGTH`/`VERTICAL_RATIO` refresh preserving hardware columns + `WorkoutSummaries` `MIN`/`MAX`/`AVG` (`count`) & `saveAccumulatedSensorTypes` + `refreshLapRunningDynamicsFromSamples()`, added transactional `LapsDatabaseManager.syncLapRunningDynamics()` (`729 / 760` LoC, strict `lapCount == 1` fallback, `putFiniteDoubleOrNull` stale-channel clearing, zero-write no-op on unmatched/non-RD laps), kept `WorkoutSummariesDatabaseManager.java` untouched (`3,146 / 3,148` LoC), and linked `ErtsRunningDynamicsRecomputerTest` (`REQ-FIL-075.3`). |
| `1.0.10` | 2026-12-05 | Lane 2 Author (`ATT-10011`, `--as agent1`) | `ATT-10011` | Stage 6 Bounce 1/5 heal: replaced pre-`ALTER TABLE` `SELECT *` in `ErtsRunningDynamicsRecomputer.preparePlan()` (`278 / 280` LoC) with `SqliteSchemaUtils.getTableColumnNames` + explicit quoted projection, added 4-arg `LapsDatabaseManager.syncLapRunningDynamics(..., clearedLapNrs)` (`738 / 745` LoC, preserving 3-arg ABI) to clear stale pre-ERTS `Laps.db` RD columns to `NULL` on both single-lap and multi-lap ERTS suppression while keeping unmatched laps untouched (`REQ-FIL-075.3`). |
| `1.0.11` | 2026-12-05 | Lane 2 Author (`ATT-10032`, `--as agent1`) | `ATT-10032` | Bumped `WorkoutSummariesDbHelper.DB_VERSION = 37` (`3,147 / 3,148` LoC, delegating via 1-line `RaceResultsSchema.migrateToV37(db)`), adding 8 nullable Triathlon split columns (`swim_time_ms`, `swim_distance_m`, `t1_time_ms`, `bike_time_ms`, `bike_distance_m`, `t2_time_ms`, `run_time_ms`, `run_distance_m`; `27` total `RaceResults` columns) symmetrically with `onCreate`, `RaceResultsStore`, `ImportEngine.ALLOWED_RACE_RESULTS_COLUMNS`, and optional `FitRaceResultCodec` fields `20..28` (`REQ-REV-027.1`). |
| `1.0.12` | 2026-12-08 | Lane 1 Author (`ATT-10136`, `--as agent1`) | `ATT-10136` | Bumped `WorkoutSummariesDbHelper.DB_VERSION = 38` (`3,100 / 3,148` LoC, delegating v38 dedup + `UNIQUE` `idx_extrema_workout_sensor_extrema` and Case B `[t0Ms, t1Ms]` + `AVG` shift to `WorkoutSummariesSchemaAndAltitudeHelper.kt` `146 / 1,500` LoC), hardened G-07 numeric `CAST(strftime('%s', ...) AS INTEGER)` & parameterized/allowlisted SQL in `WorkoutSummariesDatabaseManager` and `WorkoutSamplesDatabaseManager` (`1,459 / 1,500` LoC), added open-first `deleteWorkout` & row-0 `migrateOneWorkout`, bumped `EquipmentDbHelper.DB_VERSION = 6` with symmetric `UNIQUE` indexes & `ImportEngine.copyRelatedRows` `CONFLICT_REPLACE`, and linked `DatabaseIntegrityConcurrencyAndLocaleTest` (`REQ-STB-047`). |
