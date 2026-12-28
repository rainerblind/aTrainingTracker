# Stage 5 Walkthrough: ATT-10977 - Harden `database/` Migrations, WAL/busy_timeout & Backfill/Transaction Concurrency

**Ticket**: [ATT-10977](https://atrainingtracker.atlassian.net/browse/ATT-10977) | **Parent Epic**: [ATT-8119](https://atrainingtracker.atlassian.net/browse/ATT-8119) | **Target Release**: `V5.0.0` | **Risk Tier**: `tier-a` (`3 SP`)  
**Requirements & Tests**: `REQ-STB-060` (`.1`–`.4`) $\leftrightarrow$ `TST-STB-060` (`.1`–`.4`) `[Verified]` | **Gate 3**: [ATT-11009](https://atrainingtracker.atlassian.net/browse/ATT-11009) (`PASS`) | **Branch**: `feature/ATT-10977` | **Date**: 2026-12-28

---

## 1. Summary of Implemented Changes
1. **Explicit WAL, `PRAGMA busy_timeout = 5000` & Fail-Closed `onDowngrade` (`REQ-STB-060.2`, `.1`)**:
   - Added `SqliteConnectionConfig` in `TrackingSQLiteOpenHelper.kt` (`230 / 235` LoC) applying `setWriteAheadLoggingEnabled(true)` for file-backed DBs, `rawQuery("PRAGMA busy_timeout = 5000")` + WAL check on open/reopen (`BaseDatabaseManager.kt` `133/160` LoC, `TrackingSQLiteOpenHelper.kt`, and direct `database/` helpers `WorkoutSummariesDbHelper`, `WorkoutSamplesDbHelper`, `LapsDbHelper`, `KnownLocationsDbHelper`, `TrackingViewsDbHelper`), and logged fail-closed `onDowngrade` (`SQLiteException`), preserving passive `WorkoutSummariesDbHelper.onOpen` (`REQ-CON-017`), disabled `WorkoutSummaries.db` `PRAGMA foreign_keys` (explicit cascade), and `StravaUploadDbHelper.onDowngrade`.
2. **Fail-Fast Idempotent `onUpgrade`, Schema Parity & Aligned Stream Helpers (`REQ-STB-060.1`)**:
   - `WorkoutSummariesDatabaseManager.java` (`3,145 / 3,148` LoC): changed `oldVersion == 9` $\rightarrow$ `oldVersion < 10` (guarded on `WorkoutNamePatterns` existence), removed swallowing `catch` blocks in v11, and refactored `migrateSpatialBoundsStatic`, `migrateExtremaPositions`, `migrateExistingWorkouts`, and `migrateOneWorkout` to close cursors before cross-DB reads/transactions, verify unquoted `baseFileName` in `sqlite_master`, and emit strictly aligned finite `(altitude, distance)` pairs.
   - `WorkoutClusterDatabaseManager.kt` (`895 / 1,500`), `EquipmentDbHelper.java` (`1,422 / 1,500`), `HrvReadinessDatabaseManager.kt` (`669 / 1,500`): replaced lenient/raw `ALTER TABLE` with fail-fast idempotent `SqliteSchemaUtils.addColumnIfNotExists` and aligned `RouteClusters.b_sport_type` to `DEFAULT 'UNKNOWN'`.
   - `RoutesDatabaseManager.kt` (`1,259 / 1,500`): replaced quadratic N+1 `migrateRouteBounds` loop with a single-pass `GROUP BY route_id_fk` SQL aggregate.
3. **Backfill Serialization, Durable Markers & Per-Batch Reopen (`REQ-STB-060.3`)**:
   - `DistanceOffsetBackfillHelper.kt` (`582 / 1,500`), `PowerOutlierBackfillHelper.kt` (`620 / 1,500`), `DatabaseBackfillManager.kt` (`906 / 1,500`): serialized `backfillSynchronous` under the shared `isRunning` lock, gated `restoreFile` deletion strictly on `writeMarkerFile(doneFile) == true` (terminating loop on failure without spinning), and re-fetched DB handles per batch (`ATT-289` quiescence-reopen resilient).
4. **Transaction Scope, Pre-Tx DataStore, Cursor/Lock Hygiene, `ioDispatcher`, Static UTC Parser & Dual-DB Rollback (`REQ-STB-060.4.1`–`.4.6`)**:
   - `TrackingViewsDatabaseManager.java` (`2,622 / 2,631`): moved `beginTransaction()` ahead of pre-reads in `moveTabView` / `copyTabViewToActivityTypes` and pre-loaded v18 DataStore zone options in `onConfigure` strictly while `!db.inTransaction()` (`0 < version < 18`).
   - `WorkoutSummariesDatabaseManager.java` & `HrvPostWorkoutRecomputer.kt` (`667 / 1,500`): wrapped `applyInferredIdentity`, `reassignWorkoutsToCluster`, and HRV durability extrema writes in single transactions.
   - `ElevationCacheDatabaseManager.kt` (`653 / 1,500`): removed `@Synchronized` from `seedFromRoutes`/`seedFromSegments`, closed external cursors before writing, and preserved `<= SEED_BATCH_SIZE` (`500`) chunking.
   - `WorkoutClusterRepository.kt` (`1,192 / 1,500`): switched `repairClusterMetadata()` to `ioDispatcher`.
   - `ErtsPostWorkoutRecomputer.kt` (`1,487 / 1,492`) + `ErtsFootPodOdometryHelper.kt` (`595 / 1,500`): pre-resolved wheel/foot-pod metadata before opening the samples cursor, closed the cursor prior to post-processing, and delegated `parseTimestampMs` to `HrvPostWorkoutRecomputer.parseTimestampMs` (static `DateTimeFormatter`s).
   - `FootPodPostWorkoutCalibrator.kt` (`648 / 1,500`): added compensating `Devices.db` `calibrationFactor` rollback and skipped `CALIBRATION_FACTOR_CHANGED` broadcast when `EquipmentRepository.recordFootPodCalibration` throws or returns `<= 0L`.
5. **SWE.3 Detailed Design & Living Docs**:
   - Updated `docs/architecture/detailed_design/persistence_managers.md` (`v1.0.31`), promoted `REQ-STB-060` (`v1.0.154`) and `TST-STB-060` (`v1.0.280`) to `[Verified]`, and added `DatabaseMigrationWalAndConcurrencyHardeningTest.kt` (`@Tst("TST-STB-060.1"`–`.4")`).

---

## 2. Verification & Machine Evidence Bundle
- **Evidence Bundle**: [`docs/engineering/test_evidence/tickets/ATT-10977/manifest.json`](../test_evidence/tickets/ATT-10977/manifest.json) (generated by `tools/auto_gate.py --ticket ATT-10977 --tier tier-a --base-ref sprint/2026-12-28_02_Spät --write-bundle --advance-jira --as agent1`).
- **Tier-1 Targeted Unit & Contract Suites (`:app:testPlayDebugUnitTest --rerun`, `204/204 PASS`, `0` failed, `0` skipped across `20` suites)**:
  | Suite | Result | Suite | Result |
  | :--- | :---: | :--- | :---: |
  | `DatabaseMigrationWalAndConcurrencyHardeningTest` (`@Tst("TST-STB-060.1"`–`.4")`) | `4/4 PASS` | `BaseDatabaseManagerTest` | `5/5 PASS` |
  | `DatabaseSchemaMigrationAndLayoutIntegrityTest` | `7/7 PASS` | `SqliteSchemaParityContractTest` | `13/13 PASS` |
  | `RoutesRealSqliteMigrationTest` | `1/1 PASS` | `WorkoutClusterRealSqliteMigrationTest` | `1/1 PASS` |
  | `DistanceOffsetBackfillHelperTest` | `3/3 PASS` | `PowerOutlierBackfillTest` | `3/3 PASS` |
  | `DatabaseBackfillManagerTest` | `9/9 PASS` | `TrackingViewsDatabaseManagerTest` | `34/34 PASS` |
  | `ElevationCacheDatabaseManagerTest` | `15/15 PASS` | `ErtsPostWorkoutRecomputerTest` | `40/40 PASS` |
  | `FootPodPostWorkoutCalibratorTest` | `5/5 PASS` | `HrvPostWorkoutRecomputerTest` | `17/17 PASS` |
  | `WorkoutDeletionCascadeIntegrationTest` | `6/6 PASS` | `DatabaseIntegrityConcurrencyAndLocaleTest` | `13/13 PASS` |
  | `TryWithResourcesCursorAuditTest` | `5/5 PASS` | `DatabaseSchemaRegistryParityContractTest` | `2/2 PASS` |
  | `DetailedDesignParityContractTest` | `3/3 PASS` | `ArchitectureConformanceContractTest` | `18/18 PASS` |
- **Static Analysis & Governance**:
  - `:app:detekt`: **PASS** (`0` unbaselined findings; `detekt-baseline.xml` untouched).
  - `:app:pmdMain`: **0 new/unbaselined violations** in all touched `ATT-10977` Java files (3 pre-existing baseline deltas in unrelated `BTLEBikeDevice.java`, `BTLEBikePowerDevice.java`, `TrackerService.java`).
  - `python3 tools/verify_requirement_governance.py --sync-indexes`: **PASS** (exit `0`).
- **On-Device / UI Scope**: `N/A — Non-UI backend SQLite persistence/migration/concurrency hardening (0 UI, Compose, Activity, Fragment, Manifest, Service, or strings.xml changes; 0 DB_VERSION bumps)`.
