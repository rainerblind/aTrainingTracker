# Dual-Vendor Holistic Code & Architecture Review: `database/` (2026-KW49)

**Date**: 2026-12-05  
**Jira Ticket**: [ATT-10093](https://rainerblind.atlassian.net/browse/ATT-10093)  
**Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3`  
**Requirement**: `REQ-PRO-095` (`ATT-8213`, `ATT-8426`, `ATT-10095`, `Rule 3.5`)  
**Target Subsystem**: `app/src/main/java/com/atrainingtracker/trainingtracker/database/` (including `database/hrv/`)  
**Target Test Suite**: `app/src/test/java/com/atrainingtracker/trainingtracker/database/` (including `database/hrv/`)  
**Audited Baseline Commit**: `8ba2a9ab82d4341dc7c1300d00e3e0c62f1a1e08` (`sprint/2026-12-05_02_Spät`)  
**Scope Size**: 58 production files (28,029 LoC; 15 `SQLiteOpenHelper` schemas) + 107 unit test files (36,715 LoC; 676 test methods)  
**Review Status**: `AUDITED_GEMINI_ONLY` *(Rule 3.5 / `ATT-10095` quota-verified fallback — Claude revisit queued automatically by `get_next_review_subsystem()`)*

---

## 1. Dual-Vendor Provenance & Blind Isolation Record (`REQ-PRO-095.1`, `ATT-8426`, `ATT-10095`)

| Role | Vendor & Model | Provenance / Verification | Outcome |
| :--- | :--- | :--- | :--- |
| **Pass A (Independent Blind Audit)** | Google `Gemini 4 Neon High` (`gemini-4-neon-high`) | Lane 3 Author (`--as agent1`, conv `77dded35-6612-44a9-b71c-58797de72523`); audited all 58/58 production files + static/baseline/test scans; finding list `G-01`–`G-16` frozen **before** inspecting Pass B state | **COMPLETED** (16 consolidated findings: 6 Critical, 9 Major, 1 Minor) |
| **Pass B (Independent Blind Audit)** | Anthropic `Claude Opus 5.5 High` (`SKIPPED (claude_quota_exhausted)`) | Top-level read-only conversation spawned via `agentapi new-conversation --model=claude-opus-5-5-high` (`conv_id = 34a7208d-8b05-453f-9ade-4ad47eaa112c`, `createdAt = 2026-12-05T19:12:16.903939995Z`, verified `planModel = MODEL_PLACEHOLDER_M402` via `agentapi get-conversation-metadata`) | **ABORTED — HTTP 429 `RESOURCE_EXHAUSTED`** at `2026-12-05T19:17:14Z` (49 steps + 8 parallel research subagents launched; Anthropic third-party quota exhausted: `Third-party quota reached. Please switch to Gemini models or upgrade your subscription to increase your limits. Resets in 4h16m50s.`) |

> [!IMPORTANT]
> **Claude Non-Simulation Compliance (`ATT-8426`, `ATT-10095`, `Rule 3.5`)**:
> No Anthropic Claude evaluation was simulated, reconstructed, or fabricated. Per `Rule 3.5` (`v1.0.34`), because Anthropic third-party quota was empirically exhausted (`HTTP 429 RESOURCE_EXHAUSTED`, reset in `4h16m50s`) mid-run inside genuine `MODEL_PLACEHOLDER_M402` conversation `34a7208d-8b05-453f-9ade-4ad47eaa112c` (task log: `34a7208d-8b05-453f-9ade-4ad47eaa112c/.system_generated/tasks/task-17.log`), this review records **`Claude Model: SKIPPED (claude_quota_exhausted)`** and **`Status: AUDITED_GEMINI_ONLY`** in both this report and `docs/engineering/code_reviews/coverage_matrix.md`. Consequently, `jira_util.py`'s `get_next_review_subsystem()` will automatically schedule Anthropic Claude to revisit `database/` ahead of any previously dual-audited slices once all remaining `UNREVIEWED` subsystems complete their first pass.
> *(Note: Prior to hitting HTTP 429 at Step 50, Claude's Step 48/49 spot-check confirmed zero callers across `app/src/` for `ErtsPostWorkoutRecomputer.recomputeWorkoutBlocking` and `HrvPostWorkoutRecomputer.recomputeWorkoutBlocking` — independently verified by Gemini grep and folded into `G-09`.)*

---

## 2. Executive Summary & Static / Test / Coverage Baseline (`2026-KW49`)

### 2.1 Finding Distribution & Ticket Coverage

| Severity | Findings Identified | Mapped to Consolidated Jira Tickets | Unmapped / Adjudicated |
| :--- | :---: | :---: | :---: |
| **Critical** | 6 (`G-01`–`G-06`) | 6 (`ATT-10134`, `ATT-10135`) | 0 |
| **Major** | 9 (`G-07`–`G-15`) | 9 (`ATT-10134`, `ATT-10135`, `ATT-10136`, `ATT-10138`, `ATT-10139`, `ATT-10140`) | 0 |
| **Minor** | 1 (`G-16`) | 1 (`ATT-10139`) | 0 |
| **Total** | **16 (`G-01`–`G-16`)** | **16 / 16 (100% traceability)** | **0 unmapped** |

* **Consolidated Product Backlog Tickets Filed** (`Rule 5.1`, `add_to_sprint=False`, zero edits to `app/src/`): **6 tickets** totaling **24 SP** (`3× tier-a`, `2× tier-b`, `1× tier-c`):
  * **`ATT-10134`** (`Bug`, `5 SP`, `tier-a`, Critical, Epic `ATT-235`) — TrackingViews cross-sport layout corruption, v4 duplicate-row upgrade bug, swallowed `onUpgrade` DDL exceptions & schema parity drift.
  * **`ATT-10135`** (`Bug`, `5 SP`, `tier-a`, Critical, Epic `ATT-235`) — 7 unclosed `SQLiteStatement` leaks, blocking Geocoder RPC inside SQLite transactions/locks, and non-atomic cross-DB Equipment & Cluster mutations.
  * **`ATT-10136`** (`Bug`, `3 SP`, `tier-a`, Major, Epic `ATT-235`) — SQLite TEXT timestamp comparison, SQL interpolation hazards, thread-unsafe EXIF `SimpleDateFormat`, manager TOCTOU/DCL races, and data integrity / Turkish-locale bugs.
  * **`ATT-10138`** (`Bug`, `3 SP`, `tier-b`, Major, Epic `ATT-235`) — Swallowed `CancellationException` in suspend functions, dead `runBlocking` wrappers, `CoroutineScope` leak, unbounded SQLite `IN (...)` clauses, and hot-path `PRAGMA`/N+1 bottlenecks.
  * **`ATT-10139`** (`Verbesserung`, `5 SP`, `tier-b`, Major, Epic `ATT-232`) — Upward layer inversions (`ui.*`/`repositories.*`/`exporter.*` imports), God-class decomposition, §2.5 `.getDatabase()` / `@CursorProvider` encapsulation, and static-analysis / DTO cleanup.
  * **`ATT-10140`** (`Verbesserung`, `3 SP`, `tier-c`, Major, Epic `ATT-232`) — Test & Kover governance gaps (`WorkoutClusterReconciler` 0% coverage, §5.4 source-grep test, 9/15 DB helpers missing from `SqliteSchemaParityContractTest`, adding `database/` to Kover `critical_packages`, `resetForTesting` handle leaks).

### 2.2 KW49 Baseline Test, Static Analysis & Coverage Diagnostics

All production and test files under `database/` are **100% unchanged** between the KW49 Weekly Full Test Suite baseline (`dd707a1f`, `docs/engineering/test_evidence/weekly_2026_KW49.md` / `.json`, captured `2026-12-05T18:03:48Z`) and audited commit `8ba2a9ab` (`git log dd707a1f..HEAD -- app/src/.../database/` = empty):

| Diagnostic Check | Result (`database/` Slice) | Notes |
| :--- | :--- | :--- |
| **KW49 Unit Tests (`com.atrainingtracker.trainingtracker.database.*`)** | **PASS — 107 test classes, 676/676 methods PASS** (0 failures, 0 skipped) | Extracted from `weekly_2026_KW49.json` (`9,762/9,762` global unit tests PASS) |
| **KW49 Global Kover Coverage** | **89.34% Line / 69.67% Branch** | **Governance Gap (`G-15`)**: `com.atrainingtracker.trainingtracker.database` is NOT registered in `critical_packages` (only `tracking`, `filters`, `sensors` have package floors) |
| **`tools/lint_cursor_safety.py`** | **PASS** | 100% of `Cursor` allocations use try-with-resources / `.use {}` or `@CursorProvider` (however `lint_cursor_safety.py` does NOT check `SQLiteStatement` closure — missing the 7 leaks in `G-03`!) |
| **`tools/lint_lifecycle_safety.py` & `tools/lint_safe_enum.py`** | **PASS** | 0 unguarded violations |
| **`app/detekt-baseline.xml` (`database/` entries)** | **472 baselined findings** | `MaxLineLength` (203), `MagicNumber` (84), `ReturnCount` (47), `CyclomaticComplexMethod` (31), `ComplexCondition` (26), `LongMethod` (26), `NestedBlockDepth` (15), `TooGenericExceptionCaught` (14), `LoopWithTooManyJumpStatements` (7), `LongParameterList` (4), `SwallowedException` (4), `TooManyFunctions` (3), `LargeClass` (2), `UnusedPrivateProperty` (2), `NewLineAtEndOfFile` (1) |
| **`app/lint-baseline.xml` (`database/` entries)** | **2 baselined findings** | `StaticFieldLeak` on `WorkoutSamplesDatabaseManager.java:40` and `WorkoutSummariesDatabaseManager.java:44` |
| **`app/pmd-baseline.xml` (`database/` entries)** | **8 baselined findings** | 4× `CompareObjectsWithEquals` in `resetForTesting`/`setInstanceForTesting`, 1× `UnusedLocalVariable` (`TrackingViewsDbHelper.onUpgrade#showBarIdx`), 3× `UnusedPrivateField` (`TrackingViewsDbHelper#mHavePressureSensor`, `WorkoutDeletionHelper#DEBUG`, `WorkoutDeletionHelper#mContext`) |
| **`DatabaseSchemaRegistry.kt` (Rule 62)** | **PASS — 15/15 DB helpers registered** | All 15 `SQLiteOpenHelper` subclasses in `database/` reference `DB_VERSION` directly in `DatabaseSchemaRegistry` |
| **§2.5 Encapsulation Audit (External `.getDatabase()` / `@CursorProvider`)** | **88 external files / 4 `@CursorProvider` backdoors** | 88 production files outside `database/` call `.getDatabase()` or `.database` directly (`G-13`) |
| **Test Anti-Pattern Scan (107 test files)** | `0` `Thread.sleep`; `0` `Class.forName`; `1` §5.4 source-grep violation; `21` reflection files (46 hits); `1` untested prod file | `WorkoutClusterApexMigrationTest.kt:474-492` (§5.4 violation); `WorkoutClusterReconciler.kt` (248 LoC) has 0 test references (`G-15`) |

---

## 3. Detailed Technical Findings (`G-01` – `G-16`)

### 3.1 Critical Findings (Data Corruption, Resource Leaks, Deadlocks, Schema Drift)

#### `G-01` [Critical] — Cross-`ActivityType` Tab Layout Corruption & Non-Transactional Mutations in `TrackingViewsDatabaseManager`
* **Location**: `TrackingViewsDatabaseManager.java:853-870` (`deleteTabView`), `:872-905` (`addEmptyTabView`), `:550-569` (`deleteSensorField`)
* **Root Cause**:
  1. Both `deleteTabView` and `addEmptyTabView` shift sibling tab ordering using `UPDATE ViewsTable SET LayoutNr = LayoutNr - 1 WHERE LayoutNr > ?` (or `+ 1`) **without filtering by `AND ActivityType = ?`**. Adding or deleting a single tab in one sport profile silently corrupts `LayoutNr` across **every other `ActivityType`** in `FlexibleGenericView.db`.
  2. In `deleteTabView`, if `viewId` does not exist, `getLayoutNr(viewId)` returns `-1`, causing `WHERE LayoutNr > -1` to decrement **every tab in the entire database**.
  3. Multi-statement mutations in `deleteTabView`, `addEmptyTabView`, and `deleteSensorField` run without SQLite transactions, risking torn state on mid-operation failures.
* **Mapped Ticket**: **`ATT-10134`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-02` [Critical] — `TrackingViewsDbHelper.onUpgrade` (`oldVersion < 4`) Inserts Corrupt Duplicate Rows
* **Location**: `TrackingViewsDatabaseManager.java:1854-1875` (specifically `:1869`)
* **Root Cause**: Inside the cursor loop migrating `ROWS_TABLE` from pre-v4 schemas, `onUpgrade` calls `db.update(ROWS_TABLE, contentValues, ...)` and then immediately calls `db.insert(ROWS_TABLE, null, contentValues)` using the partial `ContentValues` (containing only the migrated fields), inserting a corrupt duplicate row with `NULL` `ViewId` and `NULL` `SensorType` for every migrated tile.
* **Mapped Ticket**: **`ATT-10134`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-03` [Critical] — 7 Unclosed `SQLiteStatement` Native Resource Leaks
* **Location**:
  * `WorkoutSamplesDatabaseManager.java:568` (`incrementLapNumbersFromSample`), `:608` (`decrementLapNumbersAbove`), `:647` (`updateLapNumberForSampleRange`), `:1167` & `:1218` (`applySwimKinematicsIntervals`)
  * `ErtsPostWorkoutRecomputer.kt:999` (`writeStreamsToSamplesDb`)
  * `WorkoutRrDatabaseManager.kt:87` (`insertIntervals`) *(contrast with `:121` in the same file, which properly wraps `db.compileStatement(sql).use { ... }`)*
* **Root Cause**: Compiled `SQLiteStatement` objects hold native SQLite prepared statement handles and must be closed deterministically (`try-with-resources` in Java / `.use {}` in Kotlin). None of these 7 call sites close their statement, leaking native handles until finalization and risking `SQLiteDatabaseLockedException` / backup quiescence contention. (`tools/lint_cursor_safety.py` inspects `Cursor` only and misses `SQLiteStatement`.)
* **Mapped Ticket**: **`ATT-10135`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-04` [Critical] — Blocking Network Geocoder RPC Inside `synchronized` & Active SQLite Write Transactions + 3-DB Lock Chain
* **Location**:
  * `KnownLocationsDatabaseManager.java:387-413` (`learnLocation`), `:428-458` (`recordWorkoutStart`), `:611-629` (`healLegacyLocations`)
  * `WorkoutClusterEngine.kt:682-683` (`migrateHistory` -> `ensureStartingLocationAnchor` -> `recordWorkoutStart`)
* **Root Cause**:
  1. `learnLocation` and `recordWorkoutStart` execute `LocationNameResolver.resolveLocationNameBlocking(...)` (network/IPC geocoder call) **while holding both `synchronized (this)` AND an active exclusive SQLite write transaction (`db.beginTransaction()`)**. Any slow/hanging network call locks out all readers/writers on `KnownLocations.db`.
  2. `healLegacyLocations` holds `synchronized (this)` across up to 50 sequential blocking Geocoder RPCs.
  3. `WorkoutClusterEngine.migrateHistory` compounds this into a 3-database lock chain: holding `clusterLock` + nested transactions on `WorkoutSummaries.db` AND `RouteClusters.db` while calling `KnownLocationsDatabaseManager.recordWorkoutStart(...)` (3rd DB + blocking network RPC).
* **Mapped Ticket**: **`ATT-10135`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-05` [Critical] — Swallowed `onUpgrade` DDL Exceptions Advancing `user_version` With Missing Schema
* **Location**:
  * `WorkoutSummariesDatabaseManager.java:2905-2940` (`workout_photos`, `cardio_power_dynamics`, `RaceResults`, `workout_pauses`, `excludeFromPrs`, `workoutSource`)
  * `LapsDatabaseManager.java:705-724` (Running Dynamics v4 columns)
  * `RoutesDatabaseManager.kt:964-1012` (`route_waypoints`, indexes, columns)
  * `TrackingViewsDatabaseManager.java:1941-1998` (`SectionDividersTable`, columns)
* **Root Cause**: Catching broad `Exception` around `CREATE TABLE`, `ALTER TABLE`, and `CREATE INDEX` statements inside `onUpgrade` prevents SQLite from rolling back the upgrade transaction. `SQLiteOpenHelper` proceeds to bump `PRAGMA user_version` to the latest version even when tables or columns failed to create, causing permanent unrecoverable `SQLiteException: no such table/column` crashes on every subsequent launch (directly violating `SqliteSchemaUtils.addColumnIfNotExists`'s fail-fast `RISK-006` contract).
* **Mapped Ticket**: **`ATT-10134`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-06` [Critical] — Nested Cross-DB `onUpgrade` Open, Non-Atomic 3-DB Reconciliation, Dropped `WHEEL_POSITION` & Orphaned `WheelCircumferenceHistory`
* **Location**:
  * `EquipmentDbHelper.java:1119-1121` (`onUpgrade` `oldVersion < 3`)
  * `EquipmentReconciliationHelper.kt:157-205` (`reconcileAndDeduplicateEquipment`), `:315-359` (`migrateEquipmentLinks`)
* **Root Cause**:
  1. `EquipmentDbHelper.onUpgrade` synchronously opens `WorkoutSummaries.db` and `SportTypeLinks.db` inside `Equipment.db`'s upgrade lock (deadlock/ANR risk; cross-DB migrations belong off-upgrade in `DatabaseBackfillManager`).
  2. `EquipmentReconciliationHelper` mutates `SportTypeLinks.db` and `WorkoutSummaries.db` inside `eDb.inTransaction { ... }`. If `Equipment.db` rolls back after those calls, the other two databases remain permanently mutated pointing to rolled-back equipment IDs.
  3. `migrateEquipmentLinks` (:315-359) copies `(EQUIPMENT_ID, ANT_DEVICE_ID)` while silently dropping `WHEEL_POSITION`.
  4. Reconciliation completely omits updating `WheelCircumferenceHistory.equipment_id`, orphaning wheel calibration records whenever duplicate bikes are merged.
* **Mapped Ticket**: **`ATT-10135`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

---

### 3.2 Major Findings (SQL Safety, Concurrency, Coroutines, Data Integrity, Architecture, Performance, Tests)

#### `G-07` [Major] — SQLite `strftime('%s', ...)` TEXT-vs-TEXT Comparison Bug & Raw SQL Interpolation Hazards
* **Location**:
  * `WorkoutSummariesDatabaseManager.java:667-670` (`getWorkoutsInRangeCursor`), `:2356-2357` (`getStatsForPeriod`)
  * `WorkoutSummariesDatabaseManager.java:1846` (`getStartTime`, `'"+timeZone+"'`), `:2355` (`public getStatsForPeriod`, unvalidated `column`)
  * `WorkoutSamplesDatabaseManager.java:735, 824` (`applyAltitudeDriftCorrection`, unvalidated `samplesTable`)
* **Root Cause**: SQLite's `strftime('%s', timeStart)` returns a `TEXT` value, and `String.valueOf(startTimeS)` binds a `TEXT` parameter. Comparing them without `CAST(strftime('%s', ...) AS INTEGER)` performs lexicographical string comparison (failing whenever digit lengths differ, e.g., `"0"` or 9-digit epochs vs `"1700000000"`). Meanwhile, `getStartTime`, `getStatsForPeriod`, and `applyAltitudeDriftCorrection` interpolate raw caller strings directly into SQL without allowlisting or identifier validation.
* **Mapped Ticket**: **`ATT-10136`** (`Bug`, `tier-a`, `3 SP`, Epic `ATT-235`)

#### `G-08` [Major] — Thread-Unsafe Static `SimpleDateFormat` & Temp File Leak in `WorkoutPhotoManager`
* **Location**: `WorkoutPhotoManager.kt:58-60` (`EXIF_DATE_FORMAT`), `:350` (`addPhoto`)
* **Root Cause**: `EXIF_DATE_FORMAT` is a shared mutable `SimpleDateFormat` field on Kotlin `object WorkoutPhotoManager` invoked concurrently from `Dispatchers.IO` coroutines; concurrent `parse()`/`format()` calls corrupt timestamps or throw `NumberFormatException`/`ArrayIndexOutOfBoundsException`, and the formatter caches only the process-launch `TimeZone.getDefault()`. Additionally, if `registerPhotoFile` throws after copying the image, `destFile` is leaked on disk.
* **Mapped Ticket**: **`ATT-10136`** (`Bug`, `tier-a`, `3 SP`, Epic `ATT-235`)

#### `G-09` [Major] — Swallowed `CancellationException` in Suspend Functions, Dead `runBlocking` Wrappers & Per-Call `CoroutineScope` Leak
* **Location**:
  * Swallowed `CancellationException`: `WorkoutSamplesRepository.kt:122`, `WorkoutPhotoManager.kt:350`, `WorkoutClusterRepository.kt:125, 137, 154, 201, 222, 824`, `ErtsPostWorkoutRecomputer.kt:238`, `HrvPostWorkoutRecomputer.kt:391`
  * Dead/blocking `runBlocking`: `ErtsPostWorkoutRecomputer.kt:159-160` (0 callers), `HrvPostWorkoutRecomputer.kt:85-90` (0 callers), `MilestoneAutoNamingManager.kt:138` (`runBlocking` DataStore read)
  * Scope leak: `WorkoutClusterRepository.kt:268-270` (`getInstance(context)` constructs a new `CoroutineScope(SupervisorJob())` on every call)
* **Root Cause**: Broad `catch (e: Exception)` / `catch (t: Throwable)` blocks inside `suspend fun`s catch and suppress `kotlinx.coroutines.CancellationException`, breaking structured concurrency. `WorkoutClusterRepository.getInstance` allocates an uncancelled `CoroutineScope` on every call instead of reusing the singleton instance's scope.
* **Mapped Ticket**: **`ATT-10138`** (`Bug`, `tier-b`, `3 SP`, Epic `ATT-235`)

#### `G-10` [Major] — Non-Atomic Multi-Step Mutations & Destructive Rebuild Ordering in `WorkoutClusterEngine` & `ErtsPostWorkoutRecomputer`
* **Location**:
  * `WorkoutClusterEngine.kt:1249-1252` (`recalculateHistory`), `:1348-1437` (`mergeClusters`), `:1462-1540` (`splitCluster`), `:288, 1054, 1135, 1516` (`insertCluster` return unchecked)
  * `ErtsPostWorkoutRecomputer.kt:1151-1210` (4 separate summary writes)
* **Root Cause**: `recalculateHistory` calls `deleteAllClusters()` outside `clusterLock` and outside any transaction (a process kill or exception wipes all clusters permanently). `mergeClusters` spans 3 databases with zero SQLite transactions; `splitCluster` omits a `RouteClusters.db` transaction; 4 call sites ignore `insertCluster(...) == -1L` (storing `-1L`, which silently unassigns workouts). `ErtsPostWorkoutRecomputer` persists map/streams, summary scalars, extrema, and laps across 4 separate non-atomic writes.
* **Mapped Ticket**: **`ATT-10135`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-11` [Major] — Concurrency, TOCTOU, Unsynchronized DCL, Missing `UNIQUE` Constraints & Destructive Upgrades Across Managers
* **Location**:
  * `RoutesDatabaseManager.kt:90-113` (non-`@Volatile mDatabase` DCL), `:784-795` (non-atomic `deleteRoute`), `:952-961` (destructive `DROP TABLE` `< 5` + `cluster_id DEFAULT -1` onCreate/onUpgrade parity drift vs `:867`)
  * `ClimbsDatabaseManager.kt:96-100` (public constructor leaks raw `context` + duplicate helper), `:120-142` (`insertClimbWithDeduplication` TOCTOU race), `:231` (`deduplicateExistingClimbs` writes outside tx)
  * `ActiveDevicesDbHelper.java:89-96` (destructive `DROP TABLE` `onUpgrade`, missing index on `workoutID`, missing `UNIQUE(workoutID, deviceDbId)`)
  * `EquipmentDbHelper.java:296-301` (`updateEquipment` swallows exceptions & fires `notifyEquipmentLinksChanged` on rollback), `:351-376` (`addDeviceLink` TOCTOU), `:863-897` (`setEquipmentLinks` reads outside tx & inserts `EQUIPMENT_ID = -1` for unknown names), `:1000-1041` (`addOrUpdateStravaGear` TOCTOU), `:1071-1076` (`addEquipment` leaves `SPORT_TYPE = NULL` for out-of-range `frameType`)
  * `WorkoutSummariesDatabaseManager.java:1357-1377` (`updateExtremaValue` lacks `UNIQUE(workoutID, sensorType, extremumType)`)
  * `DatabaseBackfillManager.kt:254-274` (race between `backfillHistoricalPowerPeaksIfPending` and `backfillHistoricalPowerPeaksAfterIncrementalImport` can delete post-restore marker before scanning restored workouts)
* **Mapped Tickets**: Schema defects (`RoutesDbHelper`, `ActiveDevicesDbHelper`) -> **`ATT-10134`** (`tier-a`); runtime TOCTOU/DCL/concurrency defects -> **`ATT-10136`** (`tier-a`)

#### `G-12` [Major] — Data Integrity, Non-Finite Values & Turkish-Locale Enum Parsing Defects
* **Location**:
  * `ElevationCacheDatabaseManager.kt:176-178` (`toE5`/`putElevation` crashes on `NaN`/`Infinity`), `:323-341` (`putBatchElevations` uses `CONFLICT_REPLACE`, violating `DEM_CACHE > ROUTE_SEED > SEGMENT_SEED` priority), `seedFromRoutes`/`seedFromSegments` (loads entire tables into unbounded RAM)
  * `WorkoutSummariesDatabaseManager.java:1510-1545` (`shiftAltitudeData` Case B ignores `t0Ms`/`t1Ms` and leaves stale `AVG` altitude), `:1881, 1907` (`deleteWorkout` returns `true` when DB is closed), `:2778` (`onUpgrade < 10` creates orphan `WorkoutNamePatterns` table absent from `onCreate`), `:3114` (`migrateOneWorkout` skips rows `0..18`, producing empty streams for workouts `< 20s`)
  * `KnownLocationsDatabaseManager.java:385, 446` (guards `isNaN()` but misses `Double.isInfinite`, allowing `Math.round(Infinity)` -> `Long.MAX_VALUE`)
  * `HrvReadinessCalculator.kt:105` (omits `lnRmssd.isFinite()`; `NaN`/`Infinity` poisons SWC and silently returns `ReadinessStatus.OPTIMAL`)
  * `EquipmentAndSportTypeDiscoveryManager.kt:353, 375-379` (unguarded `.first()` `NoSuchElementException` + duplicate `getLinkedSportTypeIds` call)
  * `WorkoutSource.kt:53` & `WheelPosition.kt:34` (plus `WorkoutClusterSimilarityMath.kt:100`, `EquipmentReconciliationHelper.kt:298,300`, `WorkoutClusterRepository.kt:1017`): `.uppercase()` / `.lowercase()` without `Locale.ROOT` — on Turkish locales (`tr-TR`), `"fit".uppercase()` becomes `"FİT"`, causing `WorkoutSource.fromString("fit")` to silently misclassify FIT imports as `TRACKED`!
* **Mapped Tickets**: Orphan `WorkoutNamePatterns` schema drift -> **`ATT-10134`** (`tier-a`); all runtime integrity & locale bugs -> **`ATT-10136`** (`tier-a`)

#### `G-13` [Major] — Upward Architectural Layer Inversions & §2.5 Repository Encapsulation Violations
* **Location**:
  * 11 `database/` files importing upward into `ui.*`, `repositories.*`, or `exporter.*`: `WorkoutClusterRepository.kt` (entire repository + 8 upward imports resides inside `database/`), `WorkoutSummariesDatabaseManager.java` (`ui.aftermath.WorkoutData`), `WorkoutDeletionHelper.java` (`ui.aftermath.WorkoutRepository`), `LapsDatabaseManager.java` (`ui.aftermath.LapData`), `TrackingViewsDatabaseManager.java` (`ui.tracking.ViewSize`), `RoutesDatabaseManager.kt` & `ClimbsDatabaseManager.kt` (`ui.map.PathPoint`), `WorkoutClusterCorridorDetector.kt` (`ui.aftermath.WorkoutData`), `HrvPostWorkoutRecomputer.kt` (`ui.aftermath.WorkoutRepository`, `ui.map.TrackType`), `EquipmentDbHelper.java` (`repositories.EquipmentRepository`), `WorkoutPhotoManager.kt` (`ui.aftermath.StravaActivityPhoto`, `ui.map.PathPoint`).
  * 88 external production files outside `database/` invoke `.getDatabase()` / `.database` directly, bypassing repository encapsulation (`docs/coding_standards.md §2.5`), alongside 4 remaining `@CursorProvider` backdoors.
  * Domain/UI coupling in DB value objects: `ExtremaType.java:49` (`TrainingApplication.getAppContext()`), `WorkoutAutoNamingHelper.kt:33-52` (manual `String.format` distance conversion violating §1.1 `DistanceFormatter`), `WorkoutClusterStats.kt:57-78` (Android `Context` UI recency formatting using `diffS / 86400L` instead of calendar days), `HrvReadinessCalculator.kt:184-191` (hardcoded English `calibrationProgressMessage` strings).
* **Mapped Ticket**: **`ATT-10139`** (`Verbesserung`, `tier-b`, `5 SP`, Epic `ATT-232`)

#### `G-14` [Major] — Unbounded SQLite `IN (...)` Clauses (>999 Bind Limit) & Hot-Path `PRAGMA`/N+1 Query Storms
* **Location**:
  * Unbounded `IN (?, ?, ...)`: `WorkoutSummariesDatabaseManager.java:1168` (`getExtremaForWorkouts`), `:2143` (`getCardioPowerDynamicsForWorkouts`), `WorkoutClusterDatabaseManager.kt:674` (`getClusterNamesForIds`) — throws `SQLiteException: too many SQL variables` when histories exceed 999 IDs.
  * Hot-path `PRAGMA table_info`: `TrackingViewsDatabaseManager.java` (4× per tile edit), `WorkoutMmpBenchmarkQueries.kt` (`loadWorkoutMmpSnapshot`: 4× `PRAGMA table_info` + 6 separate table scans).
  * N+1 queries & missing index: `WorkoutClusterRepository.kt:407` (Phase 2 N+1 full-route loads), `WorkoutClusterReconciler.kt` (7 SQL queries per member), `ClusterWorkoutDataPort.kt` (4 separate queries for bounds), `SportTypeEquipmentLinkManager.kt` (missing index on `equipment_id` + missing `CONFLICT_IGNORE`).
* **Mapped Ticket**: **`ATT-10138`** (`Bug`, `tier-b`, `3 SP`, Epic `ATT-235`)

#### `G-15` [Major] — Scenario Gaps, Test Validity (§5.4), Schema Parity Blind Spots & Kover Governance Gap
* **Location**:
  * **Zero unit test coverage**: `WorkoutClusterReconciler.kt` (248 LoC) has **0 references** across all of `app/src/test/`.
  * **§5.4 Source-grep anti-pattern**: `WorkoutClusterApexMigrationTest.kt:474-492` (`testLegacyImportEngine_usesUnifiedApexAndForwardsPolyline`) reads `LegacyImportEngine.kt` with `File.readText()` and asserts literal substring presence instead of executing production behavior.
  * **Schema parity blind spots (`SqliteSchemaParityContractTest.kt`)**: Tests only 6 of 15 `database/` DB helpers (omitting `WorkoutClusterDbHelper`, `KnownLocationsDbHelper`, `ClimbsDbHelper`, `ActiveDevicesDbHelper`, `ElevationCacheDbHelper`, `AthleteMetricsDbHelper`, `SportTypeEquipmentLinkManager.LinkDbHelper`, `HrvReadinessDbHelper`, `WorkoutRrDbHelper`), seeds `TrackingViewsDbHelper` at `DB_VERSION - 1` via `onCreate(db)` (missing `oldVersion < 4` duplicate-row bug `G-02`), tests only `v10 -> v11` on `RoutesDbHelper` (missing `cluster_id` default mismatch), and does not assert `notnull` / `dflt_value` parity.
  * **Kover governance gap**: `com.atrainingtracker.trainingtracker.database` is absent from weekly Kover `critical_packages`, leaving the persistence layer without a package-level line/branch floor.
  * **Test-reset handle leaks & reflection smell**: `resetForTesting` neither synchronizes nor closes `dbHelper` in `RoutesDatabaseManager`, `ElevationCacheDatabaseManager`, `HrvReadinessDatabaseManager`, `WorkoutRrDatabaseManager`, and `HrvReadinessRepository`; `AthleteMetricsDatabaseManager` has no `close()`/`resetForTesting()` seam, contributing to 21 test files (46 hits) relying on private field reflection (`getDeclaredField`/`setAccessible`).
* **Mapped Ticket**: **`ATT-10140`** (`Verbesserung`, `tier-c`, `3 SP`, Epic `ATT-232`)

---

### 3.3 Minor Findings (Maintainability, Monolith Complexity, Static Analysis Debt & Edge Hardening)

#### `G-16` [Minor] — God-Class Monoliths, Static Analysis Baselines, Dead Code & Minor DTO/Reconstructor Inconsistencies
* **Location**:
  * 5 monoliths exceeding 1,400 LoC: `WorkoutSummariesDatabaseManager.java` (3,146 LoC), `TrackingViewsDatabaseManager.java` (2,464 LoC, including 14 deprecated `CREATE_*_V*` constants), `WorkoutClusterEngine.kt` (1,596 LoC), `ErtsPostWorkoutRecomputer.kt` (1,492 LoC), `WorkoutSamplesDatabaseManager.java` (1,426 LoC).
  * Dead code: `@Deprecated sanitizeCorruptedAltitudeWorkouts` (`WorkoutSummariesDatabaseManager.java:1608`).
  * Static-analysis baseline debt in `database/`: 472 Detekt entries, 2 Lint `StaticFieldLeak` entries (`WorkoutSummariesDatabaseManager.java:44`, `WorkoutSamplesDatabaseManager.java:40`), 8 PMD entries.
  * Minor edge/DTO inconsistencies: `AthleteMetricsDatabaseManager.kt:126` vs `:153` and `:218` vs `:241` (`fromCursor` vs `fromCursorBatch` asymmetric handling on unknown enum values); `WorkoutRrRepository.kt:52-88, 98` (hardcoded `Dispatchers.IO` instead of injectable dispatcher, broad `catch (_: Throwable)`); `RrBeatTimestampReconstructor.kt:74-75` (skips wall-clock dropout gap estimation when `rrMs <= 0` and unguarded `roundToLong().toInt()` overflow).
* **Mapped Ticket**: **`ATT-10139`** (`Verbesserung`, `tier-b`, `5 SP`, Epic `ATT-232`)

---

## 4. Complete Finding-to-Ticket Traceability Matrix (100% Mapped)

| Finding ID | Severity | Primary Subsystem / File(s) | Gemini Pass A | Claude Pass B (`ATT-10095`) | Mapped Jira Ticket | Risk Tier / SP |
| :--- | :---: | :--- | :---: | :---: | :---: | :---: |
| `G-01` | **Critical** | `TrackingViewsDatabaseManager.java` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10134`** | `tier-a` / 5 SP |
| `G-02` | **Critical** | `TrackingViewsDatabaseManager.java` (`onUpgrade < 4`) | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10134`** | `tier-a` / 5 SP |
| `G-03` | **Critical** | `WorkoutSamplesDatabaseManager`, `ErtsPostWorkoutRecomputer`, `WorkoutRrDatabaseManager` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10135`** | `tier-a` / 5 SP |
| `G-04` | **Critical** | `KnownLocationsDatabaseManager`, `WorkoutClusterEngine` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10135`** | `tier-a` / 5 SP |
| `G-05` | **Critical** | `WorkoutSummaries`, `Laps`, `Routes`, `TrackingViews` `onUpgrade` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10134`** | `tier-a` / 5 SP |
| `G-06` | **Critical** | `EquipmentDbHelper`, `EquipmentReconciliationHelper` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10135`** | `tier-a` / 5 SP |
| `G-07` | **Major** | `WorkoutSummariesDatabaseManager`, `WorkoutSamplesDatabaseManager` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10136`** | `tier-a` / 3 SP |
| `G-08` | **Major** | `WorkoutPhotoManager.kt` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10136`** | `tier-a` / 3 SP |
| `G-09` | **Major** | `WorkoutSamplesRepository`, `WorkoutPhotoManager`, `WorkoutClusterRepository`, `Erts/HrvPostWorkoutRecomputer`, `MilestoneAutoNamingManager` | Found | `SKIPPED (claude_quota_exhausted)` *(pre-429 spot-check confirmed dead `recomputeWorkoutBlocking`)* | **`ATT-10138`** | `tier-b` / 3 SP |
| `G-10` | **Major** | `WorkoutClusterEngine`, `ErtsPostWorkoutRecomputer` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10135`** | `tier-a` / 5 SP |
| `G-11` | **Major** | `Routes`, `Climbs`, `ActiveDevices`, `Equipment`, `WorkoutSummaries`, `DatabaseBackfillManager` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10134`** (schema) + **`ATT-10136`** (runtime) | `tier-a` |
| `G-12` | **Major** | `ElevationCache`, `WorkoutSummaries`, `KnownLocations`, `HrvReadinessCalculator`, `EquipmentDiscovery`, `WorkoutSource`, `WheelPosition` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10134`** (schema) + **`ATT-10136`** (runtime) | `tier-a` |
| `G-13` | **Major** | 11 `database/` files + 88 external `.getDatabase()` callers + `ExtremaType`/`WorkoutAutoNamingHelper`/`WorkoutClusterStats` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10139`** | `tier-b` / 5 SP |
| `G-14` | **Major** | `WorkoutSummaries`, `WorkoutCluster*`, `TrackingViews`, `WorkoutMmpBenchmarkQueries`, `SportTypeEquipmentLinkManager` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10138`** | `tier-b` / 3 SP |
| `G-15` | **Major** | `WorkoutClusterReconciler`, `WorkoutClusterApexMigrationTest`, `SqliteSchemaParityContractTest`, Kover `critical_packages`, `resetForTesting` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10140`** | `tier-c` / 3 SP |
| `G-16` | **Minor** | 5 monoliths, Detekt/Lint/PMD baselines, `AthleteMetricsDatabaseManager`, `WorkoutRrRepository`, `RrBeatTimestampReconstructor` | Found | `SKIPPED (claude_quota_exhausted)` | **`ATT-10139`** | `tier-b` / 5 SP |

* **Unmapped Findings**: **0** (100% of Critical, Major, and Minor findings are traced to deduplicated Product Backlog tickets).
* **Follow-Up Rotation**: Because `database/` is recorded as `AUDITED_GEMINI_ONLY`, `jira_util.py`'s `get_next_review_subsystem()` will automatically rotate Anthropic Claude back to `database/` after remaining `UNREVIEWED` packages receive their initial pass (`repositories/` is now `NEXT`).
