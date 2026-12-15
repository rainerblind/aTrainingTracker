# Living Requirements: Persistence, Migration & Cloud Export (Part 2 of 2)

**Document ID**: `DOC-REQ-MIG-P2`  
**Version**: 1.0.99  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Reviewed (delta since 01b17236)  

**Domain**: `data_migration_export_part2`  
**Prefixes**: `DAT`, `EXP`, `EXT`, `MIG`  
**Scope**: Database schema, backup/restore, migration pipelines, Strava/cloud upload, FIT/GPX export.  
**Total Requirements**: 56

---

### REQ-DAT-033: High-Performance Batch Workout Mapping, Non-Blocking Cluster Equipment Resolution & Consolidated Samples DB Telemetry Loading [Verified]
- **Tests**: `TST-DAT-028`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutDataMapper.kt`, `PeriodsRepository.kt`, `WorkoutClustersTabsScreen.kt`, `WorkoutClustersViewModel.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt`, `WorkoutRepositoryProjectionTest.kt`
- **Rationale**: The system SHALL eliminate synchronous per-workout N+1 database queries, read-time SQLite writes, Main-thread Compose queries, and redundant samples table scans across workout mapping, period analytics, cluster navigation, and Aftermath loading (ATT-4003, ATT-4707, Implemented in: ATT-4003, Status: Verified, amending `REQ-DAT-009` and `REQ-MAP-020`):
1. *Batch Workout Mapping & Expanded Batch Metadata (`REQ-DAT-033.1`)*:
• `PeriodsRepository.getWorkoutsForRange` SHALL extract `RawCursorSnapshot`s and resolve all workouts in a single pass via `fromSnapshot` using `BatchMetadata`, eliminating the $O(N \times 65)$ `fromCursor` query loop.
• `BatchMetadata` SHALL be expanded to pre-fetch and map `SportType` (BSportType, UI name), `EquipmentDbHelper` names, `KnownLocations` start/end names, and athlete metrics (effective FTP and weight).
• `WorkoutDataMapper.fromSnapshot` SHALL NOT execute auxiliary SQLite database queries during cursor iteration.
2. *Decoupled Self-Healing SQLite Writes (`REQ-DAT-033.2`)*:
• Batch cursor reading (`fromSnapshot` / `PeriodsRepository.getWorkoutsForRange`) SHALL evaluate authoritative apex and altitude extrema in-memory without executing synchronous SQLite writes (`updateExtremaValue`) during read loops.
• Self-healing database writes for legacy corrupted records SHALL remain confined to single-item `fromCursor` loading or background migration.
3. *Non-Blocking Cluster Equipment Resolution in Compose (`REQ-DAT-033.3`)*:
• `WorkoutClustersViewModel` SHALL precompute or cache the sport-to-linked-equipment mapping on `Dispatchers.IO` and expose it as in-memory state or lookup (`StateFlow` or cached map).
• `WorkoutClustersTabsScreen` SHALL evaluate cluster equipment filters in-memory on the Android Main thread without invoking synchronous SQLite queries (`getLinkedEquipmentSet`) during layout or recomposition passes upon GPS fix updates.
4. *Consolidated Projected Samples DB Telemetry Loading & Quoted Column Identifiers (`REQ-DAT-033.4`)*:
• `WorkoutRepository.kt`'s track extraction (`getWorkoutTrackPoints`) and zone distribution calculators (`getHeartRateZoneDistribution`, `getPowerZoneDistribution`) SHALL specify explicit column projections (`String[]` projection) rather than unprojected `SELECT *` (`null` projection).
• Every column identifier in the projection passed to SQLite `db.query(...)` in `WorkoutRepository.kt` (`getWorkoutTrackPoints`, `loadWorkoutDetailTelemetry`, `getHeartRateZoneDistribution`, `getPowerZoneDistribution`) SHALL be quoted as a SQL identifier (`"\"${col.replace("\"", "\"\"")}\""`), preventing SQLite syntax errors and invalid function invocations when querying source-qualified location columns with spaces or parentheses (e.g. `LATITUDE (Google Fused)`, `LATITUDE (GPS)`, `LATITUDE (Network)`).
• `TrackOnMapAftermathViewModel` / `WorkoutRepository` SHALL consolidate multi-pass scans of the workout's samples table (`TrackType.entries`, HR/Power zones) so that track points across track types and zone distributions are extracted without redundant full-table re-scans.
5. *Preservation of Core Invariants (`REQ-DAT-033.5`)*:
• Single-item `fromCursor` and batch `fromSnapshot` mapping parity MUST be strictly preserved (Rule 20, `WorkoutDataMappingSymmetryTest`).
• Cluster equipment filtering logic, sorting, and cluster statistics MUST yield 100% identical outputs.
• Telemetry coordinates, elevation calculations, and HR/Power zone distribution percentages MUST yield identical values.
• In SQLite, `SELECT "LATITUDE (Google Fused)"` produces a cursor whose column name matches the unquoted identifier `LATITUDE (Google Fused)`, strictly preserving `cursor.getColumnIndex(...)` lookups.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-DAT-009` (*Authoritative Altitude Extrema Reconciliation & Self-Healing*) and `REQ-MAP-020` (*Authoritative Workout Max Line Distance (Apex) Calculation & Self-Anchored Displacement Integrity*). Targets `WorkoutDataMapper.kt`, `PeriodsRepository.kt`, `WorkoutClustersTabsScreen.kt`, `WorkoutClustersViewModel.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt`, and `WorkoutRepositoryProjectionTest.kt`.
2. *Historical Origin & Commit Trace*: `ATT-508` (`b4f69aef` / `f3122721`) for altitude reconciliation; `ATT-528` (`d4a22c01`) for apex distance/coordinate self-healing; `ATT-359` / `ATT-2309` for batch metadata; `ATT-1402` for cluster equipment filtering. Discovered during code review of `feature/ATT-3921` (`0234bfc0`), tracked in `ATT-4003` (commit `6073cf43`) and hardened in `ATT-4707`.
3. *Root Reason for Existing Formulation*: Lazy self-healing was placed directly in `WorkoutDataMapper` to repair corrupted records on-the-fly when read, and `WorkoutClustersTabsScreen` directly called `viewModel.getLinkedEquipmentSet` in filter lambdas for simplicity. Explicit projections were introduced in `ATT-4003` to eliminate multi-pass table scans, but unquoted column names caused SQLite syntax errors on source-qualified location columns.
4. *Preservation of Core Invariants*: Extrema reconciliation, apex coordinates, single-item/batch mapping symmetry (Rule 20), cluster filtering criteria, unquoted cursor column resolution for `cursor.getColumnIndex`, and zone distribution calculations remain 100% invariant.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a time range containing 300 workouts (e.g. Year view),
• *When* `PeriodsRepository.getWorkoutsForRange` is called,
• *Then* all workouts are loaded via `fromSnapshot` using `BatchMetadata` in a single query pass with zero per-workout N+1 DB queries and zero read-time SQLite writes.
• *Given* the `WorkoutClustersTabsScreen` is displayed,
• *When* new GPS location fixes arrive or the screen recomposes,
• *Then* cluster equipment filtering evaluates in-memory without executing synchronous SQLite queries on the Android Main thread.
• *Given* an activity with recorded samples opened in Aftermath,
• *When* track coordinates and HR/Power zone distributions are loaded,
• *Then* `WorkoutRepository` queries the samples database using explicit column projections without redundant full-table table scans.
• *Given* a workout sample table containing source-qualified location columns (`LATITUDE (Google Fused)`, `LATITUDE (GPS)`, `LATITUDE (Network)`, and matching `LONGITUDE` columns),
• *When* `WorkoutRepository.loadWorkoutDetailTelemetry` or `getWorkoutTrackPoints` queries the samples database,
• *Then* the query executes with quoted column identifiers without throwing `SQLiteException` and returns populated `PathPoint` lists.

**Invariants**: Mapping symmetry (Rule 20), cluster filtering accuracy, telemetry parity, SQLite schema immutability, clean-room 100% test pass rate.

### REQ-DAT-034: Database Performance Optimization, Missing Index Migrations, Routes N+1 Query Elimination & Synchronized Transactional Clustering Engine [Verified]
- **Tests**: `TST-DAT-029`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `RoutesDatabaseManager.kt`, `WorkoutSummariesDatabaseManager.java`, `LapsDatabaseManager.java`, `WorkoutClusterEngine.kt`
- **Rationale**: The system SHALL optimize database performance and thread safety across routes, workout summaries, laps, and route clustering by adding missing database indexes across both fresh creation and upgrades, eliminating N+1 route query amplification, batching historical cluster migrations in SQLite transactions with in-memory cluster candidate caching, and serializing cluster mutations via concurrency synchronization (ATT-4008, Implemented in: ATT-4008, Status: Verified):
1. *Database Schema Version Upgrades & Index Migrations (`REQ-DAT-034.1`)*:
• `RoutesDbHelper` SHALL increment `DB_VERSION` from `10` to `11`. In both `onCreate` and `onUpgrade` (`oldVersion < 11`), index `idx_route_points_route_id` on `route_points(route_id_fk)` SHALL be created.
• `WorkoutSummariesDbHelper` SHALL increment `DB_VERSION` from `25` to `26`. In both `onCreate` and `onUpgrade` (`oldVersion < 26`), composite index `idx_extrema_workout_sensor_extrema` on `ExtremumValues(workoutId, sensorType, extremaType)`, index `idx_summaries_cluster_id` on `WorkoutSummaries(clusterId)`, and case-insensitive index `idx_summaries_file_base_name_nocase` on `WorkoutSummaries(fileBaseName COLLATE NOCASE)` SHALL be created.
• `LapsDbHelper` SHALL increment `DB_VERSION` from `2` to `3`. In both `onCreate` and `onUpgrade` (`oldVersion < 3`), index `idx_laps_workout_id` on `Laps(workoutID)` SHALL be created.
2. *Routes N+1 Query Elimination & Batch Loading (`REQ-DAT-034.2`)*:
• `RoutesDatabaseManager` SHALL provide `getAllRouteSummaries(): List<RouteSummary>` which queries `TABLE_ROUTES` and maps rows directly to `RouteSummary` without issuing queries against `route_points` or `route_waypoints`.
• `RoutesDatabaseManager.getAllRoutes(): List<RouteWithPath>` SHALL fetch route summaries, then load path points and waypoints using batched/grouped queries rather than issuing $1 + 2N$ separate queries per route row.
3. *Transactional Batching & In-Memory Cluster Caching (`REQ-DAT-034.3`)*:
• `WorkoutClusterEngine.migrateHistory` SHALL execute phase 1 (route learning) and phase 2 (workout migration) within explicit SQLite transactions (`beginTransaction() / setTransactionSuccessful() / endTransaction()`) on both `RoutesDatabaseManager` and `WorkoutSummariesDatabaseManager`.
• `migrateHistory` SHALL cache existing clusters in memory at the start of migration and update the local in-memory cluster set upon discovering or modifying clusters, eliminating per-workout $O(N)$ re-queries via `getAllClusters()`.
4. *Thread-Safe Concurrency Serialization (`REQ-DAT-034.4`)*:
• `WorkoutClusterEngine` cluster mutation pathways (`migrateHistory`, `learnFromWorkout`, `learnFromRoute`, `assignClusterToWorkout`) SHALL be serialized via internal synchronization lock (`@Synchronized` or mutex), preventing concurrent execution and race hazards between startup background migration, file imports, and tracker finalization.
5. *Preservation of Core Invariants (`REQ-DAT-034.5`)*:
• Cluster matching mathematics, spatial centroid formulas, and sequential naming (`REQ-SET-064`, `REQ-SET-065`, `REQ-SET-066`, `REQ-SET-067`) MUST remain 100% mathematically and functionally invariant.
• Full backward compatibility across existing SQLite databases across all supported upgrade paths MUST be strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* existing databases at version 10 (`Routes.db`), 25 (`WorkoutSummaries.db`), and 2 (`Laps.db`),
• *When* databases are upgraded to versions 11, 26, and 3,
• *Then* `PRAGMA index_list` confirms `idx_route_points_route_id`, `idx_extrema_workout_sensor_extrema`, `idx_summaries_cluster_id`, `idx_summaries_file_base_name_nocase`, and `idx_laps_workout_id` are created and EXPLAIN QUERY PLAN demonstrates indexed lookups.
• *Given* 50 stored routes,
• *When* `getAllRouteSummaries()` is invoked,
• *Then* exactly 1 query is executed against `TABLE_ROUTES` with zero point/waypoint queries.
• *Given* `WorkoutClusterEngine.migrateHistory()` executing on 500 workouts,
• *When* executed,
• *Then* operations run within SQLite transactions with zero per-row `getAllClusters()` DB scans and thread-safe serial execution.

**Invariants**: Cluster scoring formulas, centroid coordinates, and naming sequences remain strictly unchanged; zero regression in existing database migrations or clean-room test suite.

### REQ-DAT-035: Nullable Altitude Telemetry, Sea-Level Fidelity (0.0 m), Crop Stream Gap Resilience & Extrema Reconciliation Integrity [Verified]
- **Tests**: `TST-DAT-030`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Rationale**: The system SHALL support nullable altitude telemetry (`PathPoint.altitude: Double? = null`) to explicitly decouple missing altitude measurements from valid sea-level altitude ($0.0\text{ m}$), eliminate artificial $0.0\text{ m}$ canyon plunge artifacts during workout cropping and downsampling, protect authoritative extrema reconciliation in `WorkoutDataMapper` from resetting valid positive minimum altitudes to $0.0\text{ m}$ upon stream gaps, and render elevation profiles and aftermath statistics accurately for sea-level and trackless workouts (ATT-4017, Implemented in: ATT-4017, Status: Verified, amending `REQ-DAT-009` and `REQ-UI-332`, refining `REQ-UI-126`):
1. *Nullable Altitude DTO & Track Point Extraction (`MapModels.kt`, `WorkoutRepository.kt`, `REQ-DAT-035.1`)*:
• In `MapModels.kt`, `PathPoint.altitude` SHALL be declared as nullable (`val altitude: Double? = null`), permitting call sites to omit altitude or pass `null` when elevation data is unrecorded.
• In `WorkoutRepository.kt` (`getWorkoutTrackPoints` and `getWorkoutTelemetryPoints`), cursor altitude reading SHALL evaluate: `val alt = if (altIdx != -1 && !cursor.isNull(altIdx)) cursor.getDouble(altIdx) else null`, mapping null database values strictly to `null` rather than `0.0`.
• In `WorkoutRepository.getWorkoutTelemetryPoints`, the sample retention filter SHALL evaluate: `if (hr != null

### REQ-MIG-047: Canonical Destination Resolution, Symlinked Parent Directory Boundary Tolerance & Symlink Rejection Invariant in SecureZipExtractor [Verified]
- **Tests**: `TST-MIG-044`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SecureZipExtractor.kt`, `BackupImportSecurityTest.kt`
- **Rationale**: The system SHALL resolve and canonicalize the destination directory once (`realDestPath = destPath.toRealPath()`) before resolving archive entry paths, resolve all archive entries directly against `realDestPath` (`entryPath = realDestPath.resolve(entryName).normalize()`), terminate ancestor symlink traversal loops at `realDestPath` (`while (ancestor != null && ancestor != realDestPath)`), and validate real paths (`toRealPath(LinkOption.NOFOLLOW_LINKS)`) relative to `realDestPath`, ensuring that pre-existing OS-level parent symlinks (e.g., Android `/data/user/0 -> /data/data`) do not trigger spurious `SecurityException` failures during full restore or incremental backup import, while strictly preserving rejection of any symbolic links inside the archive or within the destination hierarchy (ATT-4592, parent epic ATT-281, status: Verified, amending `REQ-MIG-040`):
1. *Canonical Destination Initialization & Entry Resolution (`SecureZipExtractor.kt`, `REQ-MIG-047.1`)*:
• In `SecureZipExtractor.extractBackupArchive(backupFile, destDir, allowedTopLevelDirs)`, after `Files.createDirectories(destPath)`, the system SHALL resolve canonical destination path `val realDestPath = destPath.toRealPath()` once to collapse any pre-existing symlinks in the parent hierarchy (such as Android `/data/user/0 -> /data/data`).
• Every archive entry SHALL be resolved directly against `realDestPath`: `val entryPath = realDestPath.resolve(entryName).normalize()`, guaranteeing entry paths share the canonical prefix of `realDestPath`.
2. *Parent Boundary Tolerance & Ancestor Loop Termination (`SecureZipExtractor.kt`, `REQ-MIG-047.2`)*:
• Pre-I/O normalized prefix assertion SHALL verify `entryPath.startsWith(realDestPath)`.
• The ancestor symlink walk SHALL traverse `var ancestor: Path? = entryPath` and terminate at `ancestor == realDestPath` (`while (ancestor != null && ancestor != realDestPath)`), verifying that no archive component or newly created subdirectory within `realDestPath` is a symbolic link (`Files.isSymbolicLink(ancestor)`), while ignoring legitimate OS-level parent symlinks located strictly above `realDestPath`.
• Relative path relativization for top-level whitelist evaluation SHALL compute `realDestPath.relativize(entryPath)`.
3. *NOFOLLOW_LINKS Real-Path Boundary Assertions (`SecureZipExtractor.kt`, `REQ-MIG-047.3`)*:
• For directory entries, `entryPath.toRealPath(LinkOption.NOFOLLOW_LINKS)` SHALL verify `realDirPath.startsWith(realDestPath)`.
• For file entries, `parent.toRealPath(LinkOption.NOFOLLOW_LINKS)` and `entryPath.toRealPath(LinkOption.NOFOLLOW_LINKS)` SHALL verify `realParent.startsWith(realDestPath)` and `realFilePath.startsWith(realDestPath)`. Because `entryPath` is rooted at `realDestPath`, `toRealPath(LinkOption.NOFOLLOW_LINKS)` will not fail or diverge due to parent directory symlinks above `realDestPath`.
4. *Preservation of System Invariants (`REQ-MIG-047.4`)*:
• Full restore (`MigrationEngine.kt`, `REQ-MIG-004`, `REQ-MIG-041`) and incremental import (`ImportEngine.kt`, `REQ-MIG-005`, `REQ-MIG-043`) API contracts and rollback mechanisms MUST remain invariant.
• Strict rejection of any symbolic link entries within backup archives (`REQ-MIG-040.2`) MUST remain 100% enforced.
• Top-level directory whitelist (`databases/`, `shared_prefs/`, `datastore/`, `REQ-MIG-040.3`) and Zip-Bomb streaming counting limits (10,000 entries, 512 MB single-file, 1 GB total uncompressed, `REQ-MIG-040.4`) MUST remain 100% enforced.
• Zero SQLite schema migrations.
• Clean-room full test suite pass rate under `./gradlew testDebugUnitTest` SHALL remain 100%.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MIG-040` (*Zip-Slip Path Traversal Protection, Symlink Rejection, Top-Level Whitelist & Bounded Stream Extraction in Backup Operations*). Targets `SecureZipExtractor.kt`, `MigrationEngine.kt`, `ImportEngine.kt`, and `BackupImportSecurityTest.kt`.
2. *Historical Origin & Commit Trace*: Commit `b87593805db6` (`ATT-3982`, Sprint `2026-42.10`, author: Rainer Blind).
3. *Root Reason for Existing Formulation*: `ATT-3982` hardened archive unpacking against CWE-22 and symlink TOCTOU attacks by comparing `toRealPath(LinkOption.NOFOLLOW_LINKS)` against `realDestPath`. However, `entryPath` was resolved against non-canonical `destPath` (`/data/user/0/...`), causing `toRealPath(NOFOLLOW_LINKS)` to retain `/data/user/0` while `realDestPath` was `/data/data`, resulting in false-positive `SecurityException` failures on standard Android storage layouts.
4. *Preservation of Core Invariants*: Resolving against `realDestPath` and terminating ancestor walks at `realDestPath` strictly preserves Zip-Slip containment, internal symlink prohibition, top-level directory whitelisting, and streaming caps while enabling correct execution on Android storage architectures.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an extraction target residing in a directory whose parent hierarchy contains symbolic links (e.g. `/data/user/0 -> /data/data` or `/tmp/symlink_parent/target`),
• *When* `SecureZipExtractor.extractBackupArchive` unpacks a valid backup archive,
• *Then* extraction succeeds cleanly without throwing `SecurityException: Parent real path escapes destination boundary`.
• *Given* an archive containing a symbolic link entry or an entry attempting path traversal (`../../evil.db`),
• *When* `SecureZipExtractor.extractBackupArchive` executes on a target with a symlinked parent,
• *Then* `SecurityException` is thrown and the destination staging directory is purged.
• *Given* an archive with entries outside whitelisted directories (`databases/`, `shared_prefs/`, `datastore/`),
• *When* `SecureZipExtractor.extractBackupArchive` executes,
• *Then* `SecurityException` is thrown and extraction aborts.

**Invariants**: Zero SQLite schema migrations, 100% clean-room test pass rate, and strict rejection of internal symbolic links.

### REQ-DAT-036: SQLite Schema Evolution, `onCreate`/`onUpgrade` Parity & Automated Migration Verification [Verified]
- **Tests**: `TST-DAT-032`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: Mandate symmetrical SQLite schema evolution between onCreate and onUpgrade, safe DEFAULT values for added NOT NULL columns, and automated migration contract tests.
- **Rationale**: The system and engineering coding standards SHALL mandate symmetrical SQLite database schema evolution, non-null column safety, and automated schema migration test coverage across all SQLite database helpers (ATT-3534, Parent Epic ATT-232, refining `REQ-DAT-008` and `REQ-PRO-026`):
1. *Symmetrical Evolution (`docs/coding_standards.md` §2.3)*:
• Whenever a database `DB_VERSION` / `C_DB_VERSION` is incremented, the helper's `onCreate()` (fresh install schema) and `onUpgrade()` (incremental migration path) SHALL be updated symmetrically so fresh installs and upgraded databases yield identical schema definitions.
2. *Non-Null Safe Default Constraint*: Any new `NOT NULL` column added to an existing table via `ALTER TABLE ... ADD COLUMN` SHALL define an explicit safe `DEFAULT` value to prevent migration failures on existing populated databases.
3. *Automated Migration Unit Testing*: Every database schema version increment SHALL be protected by an automated migration contract unit test verifying schema equivalence between a fresh `onCreate()` database and a database migrated through `onUpgrade()`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-DAT-036` under Epic `ATT-232` (*Process*), extending `REQ-DAT-008` (*Atomic Database Upgrades*) and `docs/coding_standards.md` §2.
2. *Historical Origin & Commit Trace*: `REQ-DAT-008` in `ATT-103` (commit `28678082`), `docs/coding_standards.md` §2 in `ATT-3323` (commit `6925d864`).
3. *Root Reason for Existing Formulation*: Prior standards enforced framework transaction wrapping (`REQ-DAT-008`) and `DatabaseSchemaRegistry` version matching (Rule 62), but lacked explicit `onCreate`/`onUpgrade` schema parity, safe defaults, and automated migration test verification.
4. *Preservation of Core Invariants*: Android framework transaction wrapping, single source of truth for version constants, and DTO mapping symmetry remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `docs/coding_standards.md` Section 2,
• *When* inspected,
• *Then* Section 2.3 defines SQLite migration parity, safe default constraints on added `NOT NULL` columns, and automated migration test requirements.
• *Given* any future SQLite schema migration,
• *When* updating a database helper,
• *Then* `onCreate()` and `onUpgrade()` are updated symmetrically with safe defaults and verified by an automated migration contract test.

**Invariants**: DTO mapping symmetry (Rule 20) and DatabaseSchemaRegistry version consistency (Rule 62) preserved.

### REQ-DAT-037: Resilient Google Drive Background Upload Retry, Post-Restore Re-Auth Parity & Stuck Export Recovery [Verified]
- **Tests**: `TST-DAT-033`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `GoogleDriveUploaderTest.kt`, `DropboxUploaderTest.kt`, `GoogleDriveBackupManagerTest.kt`, `AuthCredentialsStoreTest.kt`, `GoogleDriveSettingsDialogTest.kt`, `ExportManagerTest.kt`, `ExportStatusDatabaseManagerTest.kt`, `MainActivityGoogleDriveStartupRecoveryTest.kt`
- **Rationale**: The system SHALL guarantee reliable background cloud workout uploads and backups by attempting silent token acquisition when the cached token is null, preventing zombie connected states post-restore, classifying transient network and rate-limit errors as retryable with WorkManager exponential backoff, and automatically recovering exports previously stuck on credential failures both on re-authentication and asynchronously on application startup (ATT-4922, ATT-5081, Parent Epic ATT-162, amending `REQ-DAT-030` and `REQ-DAT-032`):
1. *Silent Token Acquisition Fallback (`REQ-DAT-037.1`)*:
• When `TrainingApplication.uploadToGoogleDrive()` is enabled (or a signed-in Google account with `DRIVE_FILE_SCOPE` exists) and `TrainingApplication.getGoogleDriveAuthToken()` is null or blank, `GoogleDriveUploader`, `GoogleDriveBackupManager`, `BackupRestoreViewModel`, and `LegacyImportEngine` SHALL attempt silent token refresh via `GoogleDriveAuthManager.refreshTokenSync(context)` before failing with `"Google Drive credential is null or not linked"`.
2. *Post-Restore Zombie-Connected State Elimination (`REQ-DAT-037.2`)*:
• In `AuthCredentialsStore.sanitizeAfterRestore(context)`, the system SHALL verify whether an active Google Sign-In session exists; if unrecoverable or if cloud credentials are wiped without an active session, it SHALL reset `SP_UPLOAD_TO_GOOGLE_DRIVE = false` and `SP_UPLOAD_TO_DROPBOX = false` in default `SharedPreferences` so the UI and `ExportManager` never report cloud providers as connected when credentials have been purged.
• In `GoogleDriveSettingsDialog.kt`, the system SHALL evaluate `isConnected` by checking both `uploadToGoogleDrive()` and credential presence (`getGoogleDriveAuthToken() != null || GoogleSignIn.getLastSignedInAccount(context) != null`), mirroring `DropboxSettingsDialog.kt`.
3. *Transient Error Classification & WorkManager Retry in Cloud Uploaders (`REQ-DAT-037.3`)*:
• In `GoogleDriveUploader.kt`, transient network failures (`IOException`, HTTP 408, HTTP 429, HTTP 5xx, or network-induced null HTTP response code) SHALL return `ExportResult(false, true, ...)` (`shallRetry = true`), allowing `WorkManager` to retry with exponential backoff up to `ExportConfig.MAX_RETRIES`. Non-transient errors (missing local file, unrecoverable 401/403 authorization failures) SHALL return `ExportResult(false, false, ...)` (`shallRetry = false`).
• In `DropboxUploader.java`, transient network errors (`IOException`, `NetworkIOException`, `RetryException`, `ServerException`, `RateLimitException`) SHALL return `ExportResult(false, true, ...)` (`shallRetry = true`), while non-transient errors (missing file, unlinked credential) return `ExportResult(false, false, ...)`.
4. *Stuck Export Recovery & Re-Queueing (`REQ-DAT-037.4`)*:
• When the athlete successfully connects/re-authenticates Google Drive or silent token acquisition succeeds, the system SHALL transition exports stuck in `FINISHED_FAILED` solely with `"Google Drive credential is null or not linked"` back to `WAITING`, ensuring workouts recorded while unlinked are automatically uploaded once connected.
• On application startup (`MainActivityWithNavigation.checkPreferences()`), when `TrainingApplication.uploadToGoogleDrive()` is enabled:
  - If cached token is null/blank and `GoogleSignIn.getLastSignedInAccount(context)` is non-null, the system SHALL silently refresh the token on a background dispatcher via `GoogleDriveAuthManager.refreshTokenSync(context)`.
  - Whenever a valid token is present (or obtained via silent refresh), the system SHALL invoke `ExportManager.recoverStuckGoogleDriveExports(context)` on `ioDispatcher` so any workouts stuck in `FINISHED_FAILED` due to missing credentials automatically recover and re-enqueue in `WorkManager` without requiring manual reconnect (ATT-5081).
5. *Preservation of System Invariants (`REQ-DAT-037.5`)*:
• WorkManager retry limit (`ExportConfig.MAX_RETRIES = 5`) MUST NOT be exceeded.
• OAuth tokens MUST remain strictly confined to `auth_credentials_prefs.xml` (`REQ-DAT-032.1`).
• Non-transient errors MUST never trigger retry loops.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-DAT-030` (*Google Drive Query Escaping, Encapsulated Account Cache, Atomic Download Staging & Transparent Scan Results*) and `REQ-DAT-032` (*OAuth Credential Isolation, Android Auto Backup & Device Transfer Rules, and .attbackup Credential Exclusion Policy*). Targets `MainActivityWithNavigation.kt`, `GoogleDriveUploader.kt`, `DropboxUploader.java`, `GoogleDriveAuthManager.kt`, `GoogleDriveBackupManager.kt`, `BackupRestoreViewModel.kt`, `AuthCredentialsStore.kt`, `GoogleDriveSettingsDialog.kt`, `ExportManager.java`, and `ExportStatusDatabaseManager.kt`.
2. *Historical Origin & Commit Trace*: `931bf45d` (ATT-1306, initial Drive integration); `01b4b49c` & `b2d4e3d6` (ATT-2631, 401 client token refresh); `e3f6de91` (ATT-3995, WorkManager export pipeline & `shallRetry`); `203baa27` (ATT-4023, credential isolation); `8ad50842` (ATT-4459, restore sanitization); `07ac3cd6` (ATT-4666, settings dialog unification); `9a59e825` (ATT-4922, export recovery on reconnect).
3. *Root Reason for Existing Formulation*: Upfront null checks in `GoogleDriveUploader` and `GoogleDriveBackupManager` were defensive guards to prevent unnecessary HTTP attempts without cached tokens, but overlooked that Google Play Services holds valid account sessions capable of silent background token refresh (`GoogleAuthUtil.getToken`). ATT-4922 added recovery during new exports or interactive settings reconnect, but overlooked that previously failed workouts in terminal `FINISHED_FAILED` have no active WorkManager jobs and stay dormant on fresh app launch unless re-queued.
4. *Preservation of Core Invariants*: Credential isolation in `auth_credentials_prefs.xml` (`REQ-DAT-032.1`) and clean re-auth invariant (`REQ-DAT-032.4`) remain inviolate. Permanent errors (missing local file, unrecoverable 401/403) strictly set `shallRetry = false`. Asynchronous dispatch on `ioDispatcher` guarantees zero main-thread blocking on startup.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `uploadToGoogleDrive()` is enabled but cached token is null with an active device Google account,
• *When* `GoogleDriveUploader.doExport()` or `GoogleDriveBackupManager.uploadBackup()` executes,
• *Then* `GoogleDriveAuthManager.refreshTokenSync(context)` is invoked, acquiring a fresh token and proceeding with the upload.
• *Given* a restored backup with wiped credentials and no active Google account,
• *When* `AuthCredentialsStore.sanitizeAfterRestore()` executes,
• *Then* `SP_UPLOAD_TO_GOOGLE_DRIVE` and `SP_UPLOAD_TO_DROPBOX` are reset to `false`, and `GoogleDriveSettingsDialog` displays the disconnected state.
• *Given* a queued Google Drive or Dropbox upload encountering a transient network drop (IOException, HTTP 429, HTTP 5xx),
• *When* the uploader executes,
• *Then* `shallRetry` evaluates to `true`, and `ExportWorker` returns `Result.retry()` up to `MAX_RETRIES`.
• *Given* workouts stuck in `FINISHED_FAILED` with `"Google Drive credential is null or not linked"`,
• *When* Google Drive is connected or re-authenticated,
• *Then* stuck exports are transitioned to `WAITING` and re-queued.
• *Given* the app starts (`MainActivityWithNavigation.checkPreferences()`) with `uploadToGoogleDrive()` enabled and previously stuck `FINISHED_FAILED` exports in `ExportStatus.db`,
• *When* a valid token is present or silently refreshed from an existing Google account,
• *Then* `ExportManager.recoverStuckGoogleDriveExports()` is invoked on `ioDispatcher`, resetting stuck exports to `WAITING` and enqueuing WorkManager upload jobs automatically.

**Invariants**: WorkManager `MAX_RETRIES = 5` cap preserved; credentials isolated in `auth_credentials_prefs.xml`; permanent errors return `shallRetry = false`.

### REQ-MIG-048: Strava Bulk Export Archive Ingestion Pipeline, Bilingual CSV Metadata Enrichment, Transparent GZIP Decompression, Tolerant XML Deserialization, Equipment Sync, and Duplicate Re-Upload Prevention [Verified]
- **Tests**: `TST-MIG-046`, `TST-UI-458`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaBulkExportImporter.kt`, `StravaCsvParser.kt`, `LegacyImportEngine.kt`, `ImportBackupTabsScreen.kt`, `TrackpointModels.kt`, `EquipmentDbHelper.java`, `StravaUploadDbHelper.java`
- **Rationale**: Strava provides users with complete account archives (`export_<id>.zip`) containing an authoritative metadata summary (`activities.csv`), user equipment tables (`bikes.csv`, `shoes.csv`), and compressed activity streams (`activities/*.fit.gz`, `*.tcx.gz`, `*.gpx.gz`). To enable seamless migration into `aTrainingTracker` without gigabyte-scale uncompressed disk bloat or XML parser crashes, the system SHALL ingest Strava export archives via streaming ZIP reading, decode compressed stream files transparently, parse bilingual RFC 4180 metadata, sanitize TCX XML declarations against leading whitespace, synchronize equipment, and register Strava activity IDs to prevent duplicate re-upload loops (ATT-4957, extending `REQ-MIG-030`, `REQ-MIG-031`, `REQ-MIG-037`, `REQ-MIG-038`, and `REQ-MIG-040`):
1. *Streaming ZIP Archive & Transparent GZIP Decompression (`REQ-MIG-048.1`)*:
• The system SHALL accept Strava bulk export archives (`.zip`) in `ImportBackupTabsScreen` and process entries on-the-fly via streaming (`ZipFile` / `ZipInputStream` and `GZIPInputStream`), directly feeding decompressed streams into `FitWorkoutParser`, `TcxWorkoutParser`, or `GpxWorkoutParser` without staging uncompressed activity files to disk storage.
• Every archive entry path SHALL be verified against Zip-Slip path traversal vulnerabilities (`REQ-MIG-040`).
2. *Language-Independent & Multi-Line RFC 4180 CSV Metadata Parser (`REQ-MIG-048.2`)*:
• The system SHALL parse `activities.csv`, `bikes.csv`, and `shoes.csv` independent of athlete export language (FR, ES, IT, NL, PT, PL, JA, etc.) via hybrid column resolution: matching existing German/English aliases when present, auto-detecting the stream filename column via `(?i)^activities/.*` content pattern, and falling back to Strava's fixed canonical column indices (Col 0 ID, Col 1 Date, Col 2 Name, Col 3 Type, Col 4 Description, Col 9 Commute, Col 10 Private Note, Col 11 Gear, Col 12 Filename, Col 102 Media; Col 0 Name, Col 1 Brand, Col 2 Model for gear) (ATT-5471).
• Unused summary telemetry metric columns (`elapsedTime`, `movingTime`, `distance`, `elevationGain`, `calories`, `avgHr`, `maxHr`, `avgWatts`, `maxWatts`) SHALL be pruned from `StravaActivityRow` and `StravaCsvParser.kt`.
• The CSV parser SHALL strictly adhere to RFC 4180, handling multiline quoted fields with embedded commas, newlines, and escaped quotes (`""`).
• Each activity row SHALL be indexed by its relative stream filename under `activities/`.
3. *Tolerant XML Stream Whitespace Sanitization (`REQ-MIG-048.3`)*:
• In `TrackpointModels.kt` (and TCX/GPX stream pre-processing), the system SHALL sanitize stream input by skipping leading ASCII whitespace (` `, `\t`, `\r`, `\n`) before the XML declaration (`<?xml`), preventing `XmlPullParserException: Unexpected token` crashes caused by Strava export files with leading spaces (e.g. `activities/3131550008.tcx.gz`).
4. *Rich Metadata Enrichment, Equipment Matching & Strava Re-Upload Suppression (`REQ-MIG-048.4`)*:
• Parsed workouts SHALL be enriched with metadata from `activities.csv`: custom workout title (`WorkoutSummaries.WORKOUT_NAME`), description (`DESCRIPTION`), private training goal (`GOAL`), commute flag (`COMMUTE`), and sport type mapped to canonical `BSportType` / `SportTypeDatabaseManager`.
• Equipment names from `Activity Gear` / `Aktivitätsausrüstung` and gear tables (`bikes.csv`, `shoes.csv`) SHALL be matched or created in `EquipmentDbHelper` (`Equipment.db`), linking the resolved `EQUIPMENT_ID` into `WorkoutSummaries`.
• The Strava `Activity ID` SHALL be recorded in `StravaUploadDbHelper` (with status `Uploaded`) and `WorkoutSummaries.UPLOAD_TO_STRAVA` set to `0`, ensuring imported workouts are never re-uploaded to Strava.
5. *Deduplication, Granular Progress & Non-Regression Invariants (`REQ-MIG-048.5`)*:
• Pre-existing workouts matching start timestamp and sport type SHALL be skipped via `LegacyImportEngine.isWorkoutExisting()` without data corruption (`DUPLICATE_SKIPPED`).
• Progress updates SHALL be reported through `LegacyImportEngine.ProgressListener` with current index, total count, and activity title.
• Existing standalone FIT, TCX, and GPX file/directory import pipelines MUST remain fully functional and unregressed.
6. *Strava Bulk Export Media & Photo Ingestion (`REQ-MIG-048.6`)*:
• The system SHALL stream and parse the pipe-separated `Medien` / `Media` column in `activities.csv` and photo captions from `media.csv` (`Medien-Dateiname,Medienunterschrift` / `media-filename,caption`) (ATT-43).
• Referenced image files (`media/*`) SHALL be extracted directly into app-private workout media storage (`filesDir/workout_photos/<workout_id>/`) with strict Zip-Slip path sanitization (`REQ-MIG-040`).
• If EXIF capture timestamp and GPS metadata are absent (e.g. stripped by Strava export), the photo SHALL default to the workout start timestamp and the corresponding GPS trackpoint coordinate.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-MIG-048` under Standalone Ticket `ATT-4957` (Sprint `2026-45.6`), extending `REQ-MIG-030` (*Legacy GPX Import*), `REQ-MIG-031` (*Deduplication*), `REQ-MIG-037` (*Streaming XML Parsing*), `REQ-MIG-038` (*ParsedWorkoutData DTO*), and `REQ-MIG-040` (*Secure Zip Extraction*). Targets `StravaZipImportEngine.kt`, `LegacyImportEngine.kt`, `ImportBackupTabsScreen.kt`, `TrackpointModels.kt`, `EquipmentDbHelper.java`, and `StravaUploadDbHelper.java`.
2. *Historical Origin & Commit Trace*: `ATT-314` (commit `4d5b2c1` - Deduplication), `ATT-3982` (commit `b875938` - `REQ-MIG-040` Secure Zip Extraction), `ATT-4008` (commit `69e6b41` - TCX/GPX stream parsers).
3. *Root Reason for Existing Formulation*: Prior import architecture supported only individual standalone files and directory scanning of uncompressed files. It lacked archive entry indexing, bilingual CSV metadata mapping, in-memory GZIP decompression, and TCX leading-whitespace tolerance.
4. *Preservation of Core Invariants*: Mutex-guarded deduplication, transactional compensatory rollback on failure, Zip-Slip path sanitization, and standalone FIT/TCX/GPX import paths remain strictly invariant.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an official Strava export ZIP archive containing `activities.csv` with German or English headers and `.tcx.gz` files with leading whitespace before `<?xml`,
• *When* the athlete selects the archive in `ImportBackupTabsScreen`,
• *Then* `StravaZipImportEngine` decompresses and parses the streams transparently, strips leading whitespace, imports workouts with user titles, descriptions, and gear, and reports completion progress.
• *Given* an activity in the Strava export matching a workout already stored in local databases,
• *When* the archive import executes,
• *Then* the existing workout is detected and skipped without duplicating entries (`DUPLICATE_SKIPPED`).
• *Given* an imported Strava activity with a valid Strava `Activity ID`,
• *When* the import completes,
• *Then* `StravaUploadDbHelper` records the activity ID with status `Uploaded` and `UPLOAD_TO_STRAVA` is set to `0`, preventing duplicate re-uploads to Strava.

**Invariants**: Zip-Slip protection strictly enforced; zero uncompressed multi-gigabyte disk staging; standalone FIT/TCX/GPX imports remain 100% unregressed.

### REQ-DAT-038: Workout Photo Storage, Symmetrical SQLite Schema v27, and EXIF/Trackpoint Interpolation [Verified]
- **Tests**: `TST-DAT-034`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `DatabaseSchemaRegistry.kt`, `WorkoutPhotoManager.kt`, `WorkoutDeletionHelper.java`
- **Rationale**: Athletes capture photos during workouts and export archives containing workout media. To persist photos attached to workouts without ballooning SQLite database size, photo metadata SHALL be stored in a dedicated `workout_photos` table in `WorkoutSummaries.db` (v27) while image binaries are stored in app-private filesystem storage (`filesDir/workout_photos/<workout_id>/`), accompanied by EXIF metadata extraction and GPS trackpoint interpolation (ATT-43):
1. *Symmetrical SQLite Schema v27 & DatabaseSchemaRegistry Parity (`REQ-DAT-038.1`)*:
• `WorkoutSummaries.db` SHALL increment `DB_VERSION` from 26 to 27 and create table `workout_photos` (`_id` INTEGER PRIMARY KEY AUTOINCREMENT, `workout_id` INTEGER NOT NULL, `file_path` TEXT NOT NULL, `taken_at_ms` INTEGER, `latitude` REAL, `longitude` REAL, `caption` TEXT).
• Both `onCreate()` and `onUpgrade()` SHALL define identical table schemas, constraints, and index `idx_workout_photos_workout_id` on `workout_photos (workout_id)` (Rule 2.3).
• `DatabaseSchemaRegistry.kt` SHALL reference `WorkoutSummariesDbHelper.DB_VERSION` directly rather than hardcoding a static integer (Rule 2.2).
2. *EXIF Timestamp & GPS Trackpoint Interpolation (`REQ-DAT-038.2`)*:
• When a photo is attached, the system SHALL extract the EXIF capture timestamp (`TAG_DATETIME_ORIGINAL`) and GPS coordinates.
• If EXIF GPS coordinates are absent but `taken_at_ms` falls within the workout start and end time window, the system SHALL interpolate latitude and longitude by querying adjacent timestamped trackpoints in `WorkoutSamples.db`.
3. *Cascading Deletion & Cleanup Invariants (`REQ-DAT-038.3`)*:
• Deleting a single photo SHALL remove its database record and delete the physical image file from storage.
• Deleting a workout via `WorkoutSummariesDatabaseManager.deleteWorkout` or `WorkoutDeletionHelper` SHALL cascade-delete all associated photo rows in `workout_photos` and delete directory `filesDir/workout_photos/<workout_id>/`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-DAT-038` under Standalone Ticket `ATT-43` (Sprint `2026-45.6`), extending `REQ-DAT-034` (*SQLite Schema Indexing*) and `REQ-MIG-040` (*Secure Storage*). Targets `WorkoutSummariesDatabaseManager.java`, `DatabaseSchemaRegistry.kt`, `WorkoutPhotoManager.kt`, and `WorkoutDeletionHelper.java`.
2. *Historical Origin & Commit Trace*: Sprint 2026-40.16 (`ATT-4008`, commit `69e6b41` - `DB_VERSION = 26`), Sprint 2026-44.1 (`ATT-4592`, `DatabaseSchemaRegistry`).
3. *Root Reason for Existing Formulation*: `WorkoutSummaries.db` previously stored only scalar telemetry aggregates and encoded polylines, lacking media entity association.
4. *Preservation of Core Invariants*: Zero regression on existing workout summaries; symmetrical `onCreate`/`onUpgrade` evolution; cascading disk cleanup; non-blocking background IO.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an upgraded or fresh installation of `aTrainingTracker`,
• *When* `WorkoutSummariesDbHelper` initializes or upgrades from version 26 to 27,
• *Then* table `workout_photos` and index `idx_workout_photos_workout_id` exist identically in both pathways, and `DatabaseSchemaRegistry` validates version 27.
• *Given* a photo taken during a workout without embedded EXIF GPS coordinates,
• *When* attached to the workout,
• *Then* `taken_at_ms` is matched against `WorkoutSamples.db` trackpoints and interpolated latitude/longitude coordinates are stored.
• *Given* an attached photo or complete workout deleted by the athlete,
• *When* deletion is confirmed,
• *Then* all corresponding rows in `workout_photos` and image files on disk are deleted.

**Invariants**: Symmetrical SQLite evolution, safe file deletion, memory-safe bitmap sampling, 100% clean-room test pass rate.

### REQ-MIG-049: Unified Chronological Ascending Ingestion Order for Bulk Imports & Cloud Recovery [Verified]
- **Tests**: `TST-MIG-047`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaBulkExportImporter.kt`, `SafDirectoryScanner.kt`, `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`
- **Rationale**: Historical activities ingested through bulk import pipelines (Strava bulk ZIP export, SAF directory scanning, multi-URI file selection, and Dropbox/Google Drive cloud recovery) must be processed in deterministic chronological ascending order (oldest first). Ingesting newest first causes inverted sequential cluster counter numbering (`#1` assigned to modern workouts and `#350` to older ones in `WorkoutClusterEngine`) and SQLite autoincrement `_id` inversion. The system SHALL re-order activities/URIs/entries across all bulk pipelines prior to sequential processing (ATT-6039, extending `REQ-MIG-048`, `REQ-UI-363`, `REQ-MIG-031`, `REQ-MIG-034`, and `REQ-MIG-035`):
1. *Strava Bulk Export Chronological Re-Ordering (`REQ-MIG-049.1`)*:
• `StravaBulkExportImporter` SHALL sort parsed activities from `activities.csv` ascending by numeric `activityId.toLongOrNull() ?: Long.MAX_VALUE` (falling back to `reversed()` when non-numeric) prior to the sequential import loop, ensuring historical activities are processed from oldest to newest.
2. *SAF Directory Scan Lexicographical/Chronological Order (`REQ-MIG-049.2`)*:
• `SafDirectoryScanner.scanDocumentFile` SHALL sort discovered matching URIs ascending by document filename using `String.CASE_INSENSITIVE_ORDER` before returning the list, guaranteeing deterministic oldest-to-newest processing for standard timestamp-formatted workout files (`YYYY-MM-DD_HHMM...`).
3. *Multi-File Import Pre-Sorting (`REQ-MIG-049.3`)*:
• `BackupRestoreViewModel.importWorkoutFilesInternal` SHALL pre-sort incoming file URIs ascending by resolved display name via `ImportFileValidator.resolveDisplayName` or content resolver query using `String.CASE_INSENSITIVE_ORDER` prior to launching sequential file imports.
4. *Cloud Recovery Entry Chronological Order (`REQ-MIG-049.4`)*:
• `LegacyImportEngine.bulkRecoverFromDropbox` and `LegacyImportEngine.bulkRecoverFromGoogleDrive` SHALL sort deduplicated cloud entries ascending by filename using `String.CASE_INSENSITIVE_ORDER` prior to enqueuing into the worker channel.
5. *Invariants & Cluster Numbering Preservation (`REQ-MIG-049.5`)*:
• Sequential cluster numbering `#1..#N` in `WorkoutClusterEngine.assignClusterToWorkout` SHALL assign `#1` to the oldest ingested workout and increment monotonically towards the newest workout.
• SQLite autoincrement `_id` order in `WorkoutSummaries.db` SHALL align naturally with chronological workout progression.
• Core deduplication (`isWorkoutExisting`), Zip-Slip security (`REQ-MIG-040`), equipment matching, and coroutine cooperative cancellation MUST remain fully intact and unregressed.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-MIG-049` under Ticket `ATT-6039` (Sprint `2026-45.12`), extending `REQ-MIG-048` (*Strava Bulk Export*), `REQ-UI-363` (*SAF Directory Scanner*), and `REQ-MIG-031`/`034`/`035` (*Cloud Recovery & Deduplication*). Targets `StravaBulkExportImporter.kt`, `SafDirectoryScanner.kt`, `BackupRestoreViewModel.kt`, and `LegacyImportEngine.kt`.
2. *Historical Origin & Commit Trace*: `ATT-4957` (commit `69e6b41` - Strava Bulk Export), `ATT-3491` (SAF Directory Scanner), `ATT-2341` (FIT Cloud Recovery).
3. *Root Reason for Existing Formulation*: Prior implementations focused on streaming format decoding and memory efficiency, leaving entry dispatch ordering implicit and dependent on filesystem traversal or export CSV generation order (reverse-chronological in Strava).
4. *Preservation of Core Invariants*: Deduplication logic, Zip-Slip path traversal defense, coroutine cooperative cancellation, and cluster spatial tolerances remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an official Strava bulk export archive with `activities.csv` listing activities in reverse chronological order (newest first),
• *When* the archive is ingested via `StravaBulkExportImporter`,
• *Then* activities are processed chronologically ascending (oldest first), assigning `#1` to the earliest workout in newly formed clusters.
• *Given* multiple workout files in a SAF directory or multi-file picker selection,
• *When* imported via `SafDirectoryScanner` or `BackupRestoreViewModel`,
• *Then* URIs are processed in ascending filename order.
• *Given* discovered files in Dropbox or Google Drive recovery,
• *When* recovery executes in `LegacyImportEngine`,
• *Then* deduplicated entries are enqueued and processed in ascending filename order.

**Invariants**: Standalone imports unregressed, cluster spatial matching untouched, non-blocking coroutine cancellation preserved.

### REQ-MIG-050: In-Memory Existing Workout Deduplication Snapshot & Zero-I/O Fast-Forward for Bulk Importers [Verified]
- **Tests**: `TST-MIG-048`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExistingWorkoutsSnapshot.kt`, `StravaBulkExportImporter.kt`, `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`, `WorkoutSummariesDatabaseManager.java`, `StravaUploadDbHelper.java`
- **Rationale**: When resuming or repeating large bulk imports (Strava bulk ZIP archives, local multi-file/SAF folders, or Dropbox/Google Drive recovery), importers currently perform expensive I/O, file copying to `cacheDir`, and full stream decompression/parsing on already-imported workouts before discovering they already exist in downstream database checks (`isWorkoutExisting`). The system SHALL pre-load an in-memory snapshot of existing workout identifiers and execute zero-I/O upstream pre-filtering to fast-forward bulk imports without stream parsing or file copying (ATT-5902, extending `REQ-MIG-031`, `REQ-MIG-048.5`, and `REQ-MIG-049.5`):
1. *Single-Pass In-Memory Deduplication Snapshot (`REQ-MIG-050.1`)*:
• The system SHALL load an in-memory `ExistingWorkoutsSnapshot` in a single query pass (< 3 ms) prior to executing bulk import batches.
• The snapshot SHALL contain a case-insensitive set of existing `FILE_BASE_NAME`s from `WorkoutSummaries` and existing Strava `ActivityId`s from `StravaUploadDbHelper`.
• Lookups against the snapshot (`containsFileBaseName`, `containsStravaActivityId`) SHALL execute in $O(1)$ time using normalized lowercase comparisons.
2. *Zero-I/O Pre-Filtering & Fast-Forward in Strava Bulk Export (`REQ-MIG-050.2`)*:
• `StravaBulkExportImporter.importArchive` SHALL evaluate `baseFileName` (resolved from filename and activity ID) and `row.activityId` against `ExistingWorkoutsSnapshot` prior to opening archive stream entries, decompressing GZIP (`.gz`) streams, or invoking FIT/TCX/GPX stream parsers.
• Matching pre-existing activities SHALL be fast-forwarded immediately by incrementing `skippedCount` without opening stream I/O or allocating parser buffers.
3. *Zero-Copy Pre-Filtering in Local Multi-File & Folder Imports (`REQ-MIG-050.3`)*:
• `BackupRestoreViewModel.importWorkoutFilesInternal` SHALL evaluate candidate `baseFileName`s resolved from URI display names against `ExistingWorkoutsSnapshot` prior to opening `contentResolver.openInputStream` or writing temporary files into `context.cacheDir`.
• Matching pre-existing files SHALL be skipped immediately without disk I/O, except where filenames start with `legacy_import` (which require stream parsing to determine timestamp-based base names).
4. *In-Memory Deduplication in Cloud Recovery Pipelines (`REQ-MIG-050.4`)*:
• `LegacyImportEngine.bulkRecoverFromDropbox` and `LegacyImportEngine.bulkRecoverFromGoogleDrive` SHALL evaluate entry `baseFileName`s against `ExistingWorkoutsSnapshot` in memory, eliminating per-entry SQLite queries during cloud recovery.
5. *Defense-in-Depth & Non-Regression Invariants (`REQ-MIG-050.5`)*:
• Downstream transactional deduplication (`isWorkoutExisting(summaryDb, ...)`) inside `importMutex.withLock` in `LegacyImportEngine.persistParsedWorkout` MUST remain 100% intact as a defense-in-depth safety net.
• Resuming a bulk import containing 1,000+ already-imported workouts SHALL fast-forward in under 50 ms in memory.
• Deduplication accuracy MUST remain 100% identical to transactional SQLite checks, with zero legitimate workouts erroneously skipped and zero duplicates inserted.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-MIG-050` under Ticket `ATT-5902` (Sprint `2026-45.13`), extending `REQ-MIG-031` (*Multi-Dimensional Workout Deduplication*), `REQ-MIG-048.5` (*Strava Bulk Export Deduplication*), and `REQ-MIG-049.5` (*Bulk Import Invariants*). Targets `ExistingWorkoutsSnapshot.kt`, `StravaBulkExportImporter.kt`, `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`, `WorkoutSummariesDatabaseManager.java`, and `StravaUploadDbHelper.java`.
2. *Historical Origin & Commit Trace*: `ATT-2023` (commit `9b32948` - 3-min same-sport tolerance), `ATT-4957` (commit `33856f04` - Strava bulk export), `ATT-6039` (commit `163e83a6` - chronological ascending order).
3. *Root Reason for Existing Formulation*: Prior deduplication was localized entirely inside `LegacyImportEngine.persistParsedWorkout` to guarantee atomicity and handle fallback derivations (such as timestamps from parsed streams). Pre-filtering was omitted to avoid maintaining cached state across varied entry points.
4. *Preservation of Core Invariants*: Downstream `isWorkoutExisting` in `persistParsedWorkout` is preserved intact. Upstream in-memory snapshot acts as a pure read-only acceleration layer. Workouts requiring stream-derived names (`legacy_import`) safely bypass filename-only pre-filtering.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a Strava bulk export archive containing already-imported activities,
• *When* `StravaBulkExportImporter.importArchive` processes the archive,
• *Then* already-imported activities are fast-forwarded in memory without opening ZIP entry streams, decompressing GZIP streams, or invoking FIT/TCX/GPX parsers.
• *Given* local workout files that already exist in `WorkoutSummaries`,
• *When* imported via `BackupRestoreViewModel.importWorkoutFilesInternal`,
• *Then* duplicate files are identified and skipped via `baseFileName` pre-check without copying bytes into `cacheDir`.
• *Given* Dropbox or Google Drive recovery with previously recovered files,
• *When* recovery executes in `LegacyImportEngine`,
• *Then* known files are filtered in memory using `ExistingWorkoutsSnapshot` without executing per-entry SQLite queries.

**Invariants**: Downstream transactional `isWorkoutExisting` intact, no false-positive skipping of `legacy_import` files, zero duplicate workout rows created.

### REQ-DAT-039: Point-to-Point (A->B) Route Apex Migration, Import Unification & Mapper Parity [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-035`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/migration/LegacyImportEngine.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutDataMapper.kt`
- **Rationale**: While `REQ-SET-097` (`ATT-5899`) introduced non-degenerate elliptical apex calculation (`findApexFromPoints`) for live recordings on point-to-point (A->B) routes ($d(\text{start}, \text{end}) \ge 150\text{ m}$), historical workouts in `TABLE_EXTREMA_VALUES` and historical clusters in `WorkoutClusters.db` still store legacy apex coordinates that collapsed onto the destination point ($P_{\text{apex}} \approx P_{\text{end}}$). Furthermore, premature `< 50f` skip filtering prevented healing realistic commute overshoots. The system SHALL perform a self-healing migration across existing point-to-point database records using bipolar product apex resolution and unify apex calculation across import pipelines and data mappers.
- **Description**:
  1. *Self-Healing Database Apex Migration (`REQ-DAT-039.1`)*:
     - `WorkoutClusterEngine` SHALL provide `healLegacyPointToPointApexes()` to scan all point-to-point workouts ($d(\text{start}, \text{end}) \ge 150\text{ m}$) having valid track points or map polylines without premature distance-to-end filtering.
     - For any workout where `recordedApex == null || distanceBetween(recordedApex, trueApex) > 25f` (with `trueApex` computed via bipolar product `findApexFromPoints(start, points, end)`), the system SHALL recompute non-degenerate apex coordinates and persist the corrected `MAX_LINE_DISTANCE_LAT`, `LNG`, and `LINE_DISTANCE_m` in `TABLE_EXTREMA_VALUES`.
     - The migration SHALL recalculate cluster centroids (`maxDispLat`, `maxDispLng`) for all affected clusters.
  2. *Repository SharedPreferences-Guarded Trigger (`REQ-DAT-039.2`)*:
     - `WorkoutClusterRepository.refreshClusters()` SHALL trigger the self-healing migration asynchronously on `Dispatchers.IO`, guarded by a persistent SharedPreferences flag (`SP_KEY_LAST_APEX_REPAIR = "last_apex_repair_v2"`, executing when stored value `< 2` and saving `2`), ensuring the migration executes strictly once without blocking app startup or UI composition.
  3. *Legacy Import Pipeline Unification (`REQ-DAT-039.3`)*:
     - In `LegacyImportEngine.kt`, apex calculation for imported FIT, TCX, GPX, and Strava streams SHALL use `WorkoutClusterEngine.findApexFromPoints(start, points, end)` instead of raw distance-from-start maximization.
     - Imported workouts SHALL persist `MAX_LINE_DISTANCE_LAT`, `LNG`, and `LINE_DISTANCE_m` in `TABLE_EXTREMA_VALUES` and pass `workoutPolyline = points` into `suggestCluster` for corridor-aware cluster assignment.
  4. *Data Mapper Symmetrical Apex Resolution (`REQ-DAT-039.4`)*:
     - In `WorkoutDataMapper.kt`, `resolveAuthoritativeApex` SHALL accept `endLatLng: LatLng?` and delegate to `findApexFromPoints(start, points, end)`, guaranteeing UI representation parity with database records.
  5. *Preservation of System Invariants (`REQ-DAT-039.5`)*:
     - Closed-loop routes ($d(\text{start}, \text{end}) < 150\text{ m}$) SHALL remain completely untouched and preserve distance-from-start apex calculation; no SQLite DDL schema changes; 100% unit test pass rate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* existing historical point-to-point workouts with degenerated apex coordinates ($P_{\text{apex}} \approx P_{\text{end}}$ or delta > 25m),
• *When* `WorkoutClusterRepository.refreshClusters()` executes with repair flag < 2,
• *Then* `healLegacyPointToPointApexes()` recalculates non-degenerate apex coordinates using bipolar product `findApexFromPoints`, updates `TABLE_EXTREMA_VALUES` and cluster centroids, and records `last_apex_repair_v2 = 2`.
• *Given* an imported FIT/TCX/GPX point-to-point activity in `LegacyImportEngine`,
• *When* imported into the database,
• *Then* its apex coordinates are computed via `findApexFromPoints`, persisted to extrema tables, and forwarded to `suggestCluster` with polyline stations.
• *Given* `WorkoutDataMapper.resolveAuthoritativeApex` called with track points, start, and end,
• *When* evaluated for a point-to-point route,
• *Then* it resolves the non-degenerate mid-corridor apex matching `findApexFromPoints`.

**Invariants**: Closed-loop route ($d < 150\text{ m}$) apex behavior unmodified; no blocking UI threads; transactional SQLite updates; 100% unit test pass rate.

### REQ-DAT-040: TCX Structured DTO Serialization, Parsing Decoupling & Round-Trip Fidelity [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-036`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/tcx/model/`, `app/src/main/java/com/atrainingtracker/trainingtracker/tcx/serializer/`, `app/src/main/java/com/atrainingtracker/trainingtracker/tcx/parser/`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/TCXFileWriter.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/migration/parsers/TcxWorkoutParser.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/routes/parsers/TcxTrackpointParser.kt`
- **Rationale**: To prevent schema sequence violations, escaping bugs, and silent field drops during XML interchange, the system SHALL introduce structured, immutable Data Transfer Objects (DTOs) for the Garmin TCX schema (`TrainingCenterDatabasev2.xsd`), decoupling XML serialization and parsing from internal SQLite database representations and providing bit-exact round-trip fidelity across workout export and re-import.
- **Description**:
  1. *Structured TCX DTO Domain Models (`REQ-DAT-040.1`)*:
     - The system SHALL define strongly-typed, immutable Kotlin data classes representing the TCX Activity and Course schemas (`TcxDocument`, `TcxActivity`, `TcxLap`, `TcxTrackpoint`, `TcxPosition`, `TcxHeartRate`, `TcxExtensions`, `TcxDevice`, `TcxAuthor`, `TcxCourse`, `TcxCoursePoint`).
     - Models SHALL encapsulate all standard TCX elements (`Id`, `Lap`, `Notes`, `Creator`, `Extensions`, `Author`), Course elements (`Courses`, `Course`, `CoursePoint`), and Garmin Trackpoint Extension v2 (`TPX`) elements (`Speed`, `RunCadence`, `Watts`).
  2. *Streaming DTO XML Serializer (`REQ-DAT-040.2`)*:
     - The system SHALL provide a dedicated XML serializer (`TcxSerializer`) supporting both full-document serialization and an incremental streaming writer API (`startDocument`, `startActivity`, `startLap`, `writeTrackpoint`, `endLap`, `endActivity`, `endDocument`) allowing trackpoint emission directly to `Writer` with $O(1)$ memory consumption.
     - The serializer MUST enforce Garmin TCX v2 sequence ordering (`Id` -> `Lap`* -> `Notes`? -> `Creator`? -> `Extensions`? -> `Author`?).
     - The serializer MUST automatically escape XML reserved characters (`&`, `<`, `>`, `"`, `'`) in workout names, lap notes, and descriptions.
     - Integer-only constraints for `<Cadence>`, `<Watts>`, and `<RunCadence>` (`REQ-EXP-001`) MUST be strictly enforced.
  3. *Decoupled DTO XML Parser Bridge & Parser Unification (`REQ-DAT-040.3`)*:
     - The system SHALL provide a streaming parser bridge (`TcxParser`) that constructs `TcxDocument` DTOs from TCX XML input streams using `XmlPullParser`, supporting both Activities and Courses (`Course`, `CoursePoint`).
     - `TcxWorkoutParser` SHALL delegate XML ingestion to `TcxParser` and map the resulting DTOs into `ParsedWorkoutData`, preserving existing database persistence pathways in `LegacyImportEngine`.
     - `TcxTrackpointParser` SHALL delegate TCX stream parsing to `TcxParser` and map parsed activities and courses into `ParsedTcxData`, consolidating duplicate `XmlPullParser` state-machine loops (Rule 36 DRY).
     - Proprietary `att:ActivityExtension` / `att:LapExtension` and bracketed name fallback heuristics (`[Name] Description`) MUST be preserved without regression. When extensions are present (`activity.extensions != null`), `TcxWorkoutParser` SHALL resolve `workoutNotes` strictly from `activity.extensions.customDescription` and SHALL NOT fall back to raw `activity.notes`, preventing bracketed workout names from corrupting workout notes.
  4. *Bidirectional Round-Trip Fidelity (`REQ-DAT-040.4`)*:
     - Exporting an activity via `TCXFileWriter` and re-parsing it via `TcxWorkoutParser` SHALL preserve 100% of activity timestamps, workout names, descriptions, lap boundaries, durations, distances, trackpoint coordinates, heart rate, cadence, speed, and power telemetry. Specifically, activities with a custom name and null/blank description SHALL round-trip with `workoutNotes` remaining null.
  5. *Streaming & Memory Safety Invariant (`REQ-DAT-040.5`)*:
     - TCX serialization and parsing MUST operate in a streaming or batch-friendly fashion, ensuring workouts with 50,000+ trackpoints process without `OutOfMemoryError` or Main Thread blocking, and `TCXFileWriter` serializes trackpoints incrementally via `TcxSerializer` streaming API with $O(1)$ heap overhead.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a recorded or imported workout with custom name, notes, multiple laps, and power/cadence telemetry,
• *When* exported to TCX format via `TCXFileWriter`,
• *Then* the resulting XML validates against Garmin `TrainingCenterDatabasev2.xsd`, with strictly ordered elements, integer watts/cadence values, and escaped XML special characters.
• *Given* a valid TCX XML file exported by `aTrainingTracker` or third-party platforms (Garmin Connect, Strava),
• *When* parsed via `TcxWorkoutParser`,
• *Then* the parser deserializes the XML into structured TCX DTOs and maps them into `ParsedWorkoutData` without loss of metadata or telemetry channels.
• *Given* an exported TCX activity re-imported via `LegacyImportEngine`,
• *When* comparing the original workout entities with the re-imported entities,
• *Then* start time, sport type, active duration, lap count, per-lap metrics, and trackpoint streams match within IEEE floating-point tolerance.

**Invariants**: Zero database schema alterations; zero regression in existing GPX or FIT export/import engines; strict Garmin TCX v2 schema compliance; 100% unit test pass rate.

### REQ-DAT-041: Repository-Only Engine, Exporter & Migration Layer Database Access (Phase B) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-037`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/migration/LegacyImportEngine.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/StravaUploader.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/FitFileWriter.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/TCXFileWriter.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutDeletionHelper.java`
- **Rationale**: Direct instantiation of SQLite database manager singletons (`*DatabaseManager.getInstance()`) inside processing engines, exporters, and migration helpers violates Clean Architecture (SWE.2) and couples core background pipelines directly to low-level SQLite helpers. The system SHALL eliminate all direct database manager references from Phase B components by routing all database operations through domain repositories (`WorkoutRepository`, `SportTypesRepository`, `EquipmentRepository`, `WorkoutClusterRepository`, `KnownLocationsRepository`, `RoutesRepository`, `SegmentsRepository`, `ExportStatusRepository`).
- **Description**:
  1. *WorkoutClusterEngine Decoupling (`REQ-DAT-041.1`)*:
     - `WorkoutClusterEngine.kt` SHALL execute all cluster centroid calculations, candidate route lookups, sport type filtering, and milestone naming through `WorkoutClusterRepository`, `SportTypesRepository`, `KnownLocationsRepository`, `WorkoutRepository`, and `RoutesRepository`.
  2. *LegacyImportEngine Decoupling (`REQ-DAT-041.2`)*:
     - `LegacyImportEngine.kt` SHALL execute workout, lap, sample, cluster, and export status persistence via `WorkoutRepository`, `SportTypesRepository`, `WorkoutClusterRepository`, and `ExportStatusRepository`.
  3. *StravaUploader Decoupling (`REQ-DAT-041.3`)*:
     - `StravaUploader.kt` SHALL route workout metadata queries, segment detection, equipment resolution, and upload state updates through `WorkoutRepository`, `SportTypesRepository`, `EquipmentRepository`, and `SegmentsRepository`.
  4. *FitFileWriter & TCXFileWriter Decoupling (`REQ-DAT-041.4`)*:
     - `FitFileWriter.java` and `TCXFileWriter.java` SHALL retrieve lap, sample, summary, and sport type telemetry via domain repositories while preserving existing constructors for unit test backward compatibility.
  5. *WorkoutDeletionHelper Decoupling (`REQ-DAT-041.5`)*:
     - `WorkoutDeletionHelper.java` SHALL execute cascade deletions through repository delegates while preserving test constructor compatibility.
  6. *Domain Repository Batch & Mutation Delegates (`REQ-DAT-041.6`)*:
     - Target domain repositories SHALL expose any required batch queries and mutations on `Dispatchers.IO` / repository executors.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `WorkoutClusterEngine`, `LegacyImportEngine`, `StravaUploader`, `FitFileWriter`, `TCXFileWriter`, and `WorkoutDeletionHelper`,
• *When* auditing source code and AST references,
• *Then* zero occurrences of `*DatabaseManager.getInstance(...)` exist across all Phase B target files.
• *Given* a recorded workout session exported to FIT or TCX or uploaded to Strava,
• *When* processed via the refactored exporters and engines,
• *Then* file contents, Strava payloads, cluster centroids, and deletion cascades remain 100% bit-exact and functionally identical.
• *Given* a multi-sport TCX or GPX backup archive,
• *When* imported via `LegacyImportEngine`,
• *Then* all workouts, laps, and sensor samples are fully persisted with 100% data integrity via domain repository delegates.

**Invariants**: Phase C (`TrackerService`, `BANALService`) strictly untouched; zero SQLite schema alterations; 100% unit test pass rate.

### REQ-DAT-042: True Repository Encapsulation & SQLite Backdoor Elimination (Phase B Hardening) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-038`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/components/export/ExportStatusRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/repositories/RoutesRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/FitFileWriter.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/TCXFileWriter.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/writer/BaseFileWriter.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/migration/LegacyImportEngine.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutDeletionHelper.java`, `app/src/main/java/com/atrainingtracker/trainingtracker/exporter/uploader/StravaUploader.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterEngine.kt`
- **Rationale**: While ATT-6426 decoupled background engines from direct `*DatabaseManager.getInstance()` calls, repositories introduced public and internal backdoor getters exposing raw database managers, SQLiteDatabase handles, and Cursors. This violates SWE.2 encapsulation and coding standards §2.5. Low-level persistence details, table definitions, and Cursor lifecycle must be strictly encapsulated inside domain repositories.
- **Description**:
  1. *Elimination of Repository Backdoor Getters (`REQ-DAT-042.1`)*:
     - `WorkoutRepository`, `WorkoutClusterRepository`, `ExportStatusRepository`, and `RoutesRepository` SHALL make all internal database managers, database open helpers, `SQLiteDatabase` references, and raw `Cursor` getters `private`. Zero public or internal backdoor getters (`workoutSummariesDatabaseManager`, `workoutSamplesDatabaseManager`, `lapsDatabaseManagerInstance`, `getWorkoutCursor`, `getCursorForAllWorkouts`, `databaseManager`, `stravaHelper`, `getDatabase`) SHALL be exposed to engine, exporter, or UI consumers.
  2. *Encapsulated Sample Streaming API for Exporters (`REQ-DAT-042.2`)*:
     - `WorkoutRepository` SHALL provide a memory-bounded streaming API (e.g. `streamSamples(fileBaseName: String, consumer: SampleConsumer)`) allowing `FitFileWriter` and `TCXFileWriter` to iterate over high-frequency workout point records without loading or materializing entire sample point sets into JVM heap memory ($O(1)$ memory overhead).
  3. *Encapsulated Exporter & Uploader Domain Queries (`REQ-DAT-042.3`)*:
     - `WorkoutRepository` SHALL provide strongly-typed domain DTO getters for export header extraction (`BaseFileWriter`), Strava upload duplicate verification metadata (`StravaUploader`), and lap summaries (`FitFileWriter`, `TCXFileWriter`), eliminating raw `Cursor` projections and SQLite column lookups in exporter layers.
  4. *Transactional Batch Encapsulation for LegacyImportEngine (`REQ-DAT-042.4`)*:
     - `WorkoutRepository` and `ExportStatusRepository` SHALL encapsulate all multi-table insert and update operations required during GPX/TCX file imports (workout summaries, lap insertions, dynamic sample table creation and bulk insertion) within repository-managed transactional boundaries (`beginTransaction`/`endTransaction`) on `Dispatchers.IO`, ensuring full atomicity and thread safety.
  5. *Encapsulated Cascade Deletion Orchestration (`REQ-DAT-042.5`)*:
     - Multi-table workout cascade deletion (samples table drop, laps purge, export status cleanup, climb links, summaries deletion) SHALL be fully encapsulated within `WorkoutRepository.deleteWorkoutCascade()` and `WorkoutRepository.deleteOldWorkoutsCascade()`, deprecating and removing external database manager injections in `WorkoutDeletionHelper`.
  6. *Architectural AST and Reflection Governance Contract (`REQ-DAT-042.6`)*:
     - `RepositoryEngineCleanlinessContractTest` SHALL enforce:
       (a) Zero `android.database.Cursor`, `android.database.sqlite.SQLiteDatabase`, or `*DatabaseManager` imports across Phase B target callers (`FitFileWriter`, `TCXFileWriter`, `BaseFileWriter`, `LegacyImportEngine`, `WorkoutDeletionHelper`, `StravaUploader`, `WorkoutClusterEngine`).
       (b) Reflection inspection of domain repositories verifying that no public methods return `Cursor`, `SQLiteDatabase`, or `*DatabaseManager` instances.

**Acceptance Criteria (Given-When-Then)**:
• *Given* domain repositories `WorkoutRepository`, `WorkoutClusterRepository`, `ExportStatusRepository`, and `RoutesRepository`,
• *When* inspecting public and internal member declarations via reflection and AST,
• *Then* zero public getters or methods return `Cursor`, `SQLiteDatabase`, or `*DatabaseManager` types.
• *Given* high-frequency recorded workouts with up to 20,000+ sample points,
• *When* exported to FIT or TCX via `FitFileWriter` and `TCXFileWriter`,
• *Then* samples are streamed via encapsulated repository callbacks with $O(1)$ heap memory overhead and 100% bitwise export fidelity.
• *Given* a multi-sport TCX/GPX backup archive,
• *When* imported via `LegacyImportEngine`,
• *Then* multi-table sample and summary batch operations persist atomically via repository transaction methods without leaking `SQLiteDatabase` handles.
• *Given* single or batch workout deletion requests,
• *When* triggered through `WorkoutRepository` cascade methods,
• *Then* all associated sample tables, laps, climbs, and export statuses are cleaned up symmetrically in correct dependency order.

**Invariants**: Phase C (`TrackerService`, `BANALService`) strictly untouched; zero SQLite schema alterations; 100% test pass rate across all existing exporter, migration, and repository unit tests.

### REQ-EXP-042: Garmin FIT Radar Threat Alert Events & MyBikeTraffic Developer Fields [Verified]
- **Tests**: `TST-EXP-042`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FitFileWriter.java`
- **Rationale**: Cyclists exporting rides to Garmin FIT format expect compatibility with third-party cycling radar analytics platforms (such as *MyBikeTraffic*). The system SHALL encode standard FIT `EventMesg` (`Event.RADAR_THREAT_ALERT`) upon vehicle overtaking events and define FIT Protocol V2.0 Developer Fields on `RecordMesg` for 1 Hz radar metrics.
- **Description**:
  1. *Native FIT Radar Threat Event*: During sample streaming in `FitFileWriter.java`, upon detecting an overtaking vehicle pass ($\Delta \text{RADAR\_VEHICLE\_COUNT} > 0$), the encoder SHALL emit a standard FIT `EventMesg` with:
     - `Event.RADAR_THREAT_ALERT`
     - `EventType.MARKER`
     - `setRadarThreatCount()` (threat count)
     - `setRadarThreatLevelMax(RadarThreatLevelType)` (peak threat level)
     - `setRadarThreatMaxApproachSpeed()` (peak approach closing speed in m/s)
  2. *MyBikeTraffic Developer Fields on RecordMesg*: `FitFileWriter.java` SHALL declare FIT Developer Fields using `DeveloperDataIdMesg` and `FieldDescriptionMesg`:
     - `radar_current` (uint8, current threat count)
     - `radar_total` (uint16, cumulative vehicles passed)
     - `passing_speed` (uint16, scale 100, closing speed in m/s)
     - `passing_speed_abs` (uint16, scale 100, absolute vehicle speed $v_{\text{rider}} + v_{\text{approach}}$)
  3. *FIT Protocol V2.0 Compliance*: Developer fields SHALL strictly adhere to FIT Protocol V2.0 specifications without corrupting standard FIT record fields. Non-radar workouts SHALL omit radar developer fields with zero performance overhead.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout recorded with active rearview radar,
• *When* exported to Garmin `.fit` format,
• *Then* `EventMesg` messages are emitted with `Event.RADAR_THREAT_ALERT`, and `RecordMesg` records contain valid developer fields parsed cleanly by Garmin FIT SDK.
• *Given* a workout recorded without radar data,
• *When* exported to `.fit`,
• *Then* zero radar events or developer fields are emitted, preserving standard FIT record encoding.

**Invariants**: FIT Protocol V2.0 conformance; zero regressions in standard FIT fields (Speed, Power, HR, Cadence, GPS).

### REQ-RAD-007: Radar Traffic & Close-Pass Summary in Strava Description & Share Intent [Verified]
- **Tests**: `TST-RAD-007`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarTrafficSummaryFormatter.kt`, `StravaUploader.kt`, `ShareUtils.kt`
- **Rationale**: Cyclists recording rides with rearview radar want to document road traffic safety and motorist overtaking behavior in their Strava activity feeds and social shares without manual copy-pasting. The system SHALL provide an opt-in setting to automatically append a concise, standardized Radar Traffic & Close-Pass Summary to Strava activity descriptions and workout share texts.
- **Description**:
  1. *Opt-In Preference & Configuration*: The system SHALL expose an opt-in toggle (`uploadStravaRadarSummary`, default `false`) in Strava settings (`StravaSettingsDialog.kt`, `prefs_strava.xml`) and Radar settings (`RadarSettingsSection.kt`) backed by `SharedPreferences`.
  2. *Standard Radar Summary Formatter (BLE V1 & ANT+)*: When `uploadStravaRadarSummary` is enabled and a workout contains `RADAR_VEHICLE_COUNT > 0`, the system SHALL generate a concise localized summary line:
     `📡 Radar: <N> vehicles passed (<density>/km) • 🚀 Max <max_veh_spd> km/h (+<max_approach_spd> km/h approach)`
  3. *High-Resolution V2 Radar Summary Formatter (Garmin Varia RearVue 820)*: When high-resolution V2 clearance and classification metrics are present (`closePassCount > 0` or `heavyVehicleCount > 0`), the formatter SHALL include close-pass and heavy-vehicle badges:
     `📡 Radar: <N> vehicles passed (<density>/km) • ⚠️ <M> close passes (<1.5m, min <min_dist>m) • 🚛 <K> heavy vehicles • 🚀 Max <max_veh_spd> km/h`
  4. *Non-Destructive Description Composition & Idempotency*: `StravaUploader.kt` SHALL append the formatted summary line to existing user notes (`WorkoutSummaries.DESCRIPTION`) separated by a double newline (`\n\n`). If no user notes exist, only the summary line SHALL be set. Re-uploads, duplicate reconciliation flows, and retries SHALL NOT duplicate the summary line (idempotent prefix/containment check).
  5. *Zero-Vehicle & Non-Radar Suppression*: Workouts recorded without a radar sensor or with `0` vehicle passes SHALL omit the radar summary string entirely.
  6. *Workout Share Sheet Integration*: `ShareUtils.saveAndShare()` and `WorkoutShareBottomSheet.kt` SHALL support attaching the formatted summary line via `Intent.EXTRA_TEXT` alongside share snapshots.
  7. *9-Language Localization Parity*: All summary components and toggle labels SHALL be 100% localized across all 9 supported languages (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `uploadStravaRadarSummary` is enabled and a workout has `114` vehicle passes recorded via BLE V1 or ANT+ radar,
• *When* the workout is uploaded to Strava,
• *Then* `StravaUploader.doUpdate()` appends `📡 Radar: 114 vehicles passed (1.8/km) • 🚀 Max 104 km/h (+68 km/h approach)` to the activity description without altering local or existing user notes.
• *Given* a workout recorded with 0 vehicle passes or without radar sensor,
• *When* uploaded to Strava or shared,
• *Then* zero radar summary text is appended to description or share intent.
• *Given* a workout already containing a radar summary line in description re-uploaded or updated,
• *When* `StravaUploader.doUpdate()` executes,
• *Then* the summary line is not duplicated.

**Invariants**: Zero overwrite or loss of user notes; zero SQLite schema modifications; 100% localization parity across 9 languages.

### REQ-EXP-023: Health Connect Export Status Tracking & Community Display [Verified]
- **Tests**: `TST-EXP-020`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FileFormat.java`, `ExportType.java`, `TrainingApplication.java`, `HealthConnectManager.kt`, `ExportStatusDataProvider.kt`, `ExportStatusRepository.kt`
- **Rationale**: Synchronizing workouts to Android Health Connect must provide athletes with explicit status visibility (waiting, ongoing, success, or failed error inspection) under the Community group alongside Strava on workout cards and the Export Details bottom sheet.
- **Description**:
  1. *FileFormat & Community Target Registration*: The system SHALL define `FileFormat.HEALTH_CONNECT` under `ONLINE_COMMUNITIES` with string resource `R.string.health_connect_title` and register it in `ExportType.COMMUNITY.getExportToFileFormats()`.
  2. *Application Setting Gate*: `TrainingApplication.uploadToCommunity(FileFormat.HEALTH_CONNECT)` SHALL route directly to `TrainingApplication.syncToHealthConnect()`.
  3. *Workout Initialization Lifecycle*: When a new workout is created (`ExportManager.newWorkout`), the system SHALL record an initial `ExportStatus` row for `(ExportType.COMMUNITY, FileFormat.HEALTH_CONNECT)` set to `TRACKING` if Health Connect sync is enabled, or `UNWANTED` if disabled.
  4. *Health Connect Status Recording & Broadcast*: When `HealthConnectManager.syncWorkout()` executes, the system SHALL update `(ExportType.COMMUNITY, FileFormat.HEALTH_CONNECT)` status in `ExportStatusDatabaseManager` (`PROCESSING` / `WAITING` -> `FINISHED_SUCCESS` or `FINISHED_FAILED` with error details in `ANSWER`), and SHALL invoke `ExportStatusChangedBroadcaster.broadcastExportStatusChanged(context, fileBaseName)` to refresh UI flows in real time.
  5. *Legacy Workout Synthesis & UI Display*: `ExportStatusDataProvider` and `ExportStatusRepository` SHALL synthesize missing `HEALTH_CONNECT` rows on legacy workouts as `UNWANTED` and SHALL render `Health Connect` reactively under the `COMMUNITY` group in workout cards, notifications, and `ExportDetailsDialog`.
  6. *Localization Parity*: The system SHALL preserve 100% 9-language localization parity across all resource configurations.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a completed workout and Health Connect sync enabled,
• *When* the workout is synchronized to Health Connect,
• *Then* `ExportStatus.db` contains a row for `(ExportType.COMMUNITY, FileFormat.HEALTH_CONNECT)` with status `FINISHED_SUCCESS` and the Community export group displays Health Connect as succeeded.
• *Given* a Health Connect sync failure due to missing permissions or API error,
• *When* `HealthConnectManager.syncWorkout()` catches the exception,
• *Then* `ExportStatus.db` contains status `FINISHED_FAILED` with the error message in `ANSWER`, and tapping the workout card opens `ExportDetailsDialog` displaying the error answer.
• *Given* an existing historical workout without a `HEALTH_CONNECT` export status row,
• *When* loaded in `ExportStatusDataProvider` or `ExportStatusRepository`,
• *Then* `FileFormat.HEALTH_CONNECT` is synthesized as `UNWANTED` without crashing or corrupting database rows.

**Invariants**: Strava upload behavior, WorkManager worker pipeline, existing DB schema, and 100% 9-language localization parity MUST NOT be broken.

### REQ-MIG-052: Multi-Device Incremental Cloud Auto-Import & Local Health Connect / Strava Relay [Verified]
- **Tests**: `TST-MIG-050`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `BackupRestoreViewModel.kt`, `AutoImportManager.kt`, `HealthConnectWorkoutSyncWorker.kt`, `LegacyImportEngine.kt`, `TrainingApplication.java`
- **Rationale**: Secondary recording devices (e.g., handlebar bike phones) require automatic, seamless forwarding of newly recorded workouts to primary devices (phones/tablets) via cloud storage (Dropbox / Google Drive) without manual bulk recovery initiation or blocking cluster dialogs, with optional relays to local Health Connect and Strava on the receiving device.
- **Description**:
  1. *Dedicated Auto-Import Tab Navigation (`ImportBackupTabsScreen.kt`)*: The system SHALL insert the `Auto-Import` tab at index 1 (second position), maintaining the exact sequence `1. Import | 2. Auto-Import | 3. Backup | 4. Restore`.
  2. *Independent Cloud Source & Format Controls*: The system SHALL provide independent master and source toggles (`auto_import_enabled`, `auto_import_dropbox`, `auto_import_google_drive`), format selection (`.fit`, `.tcx`, `.gpx`, `all` defaulting to `.fit`), and cloud connection status indicators.
  3. *Zero-I/O Pre-Download Deduplication & Non-Interactive Processing*: The incremental cloud sync engine SHALL query configured cloud folders, pre-filter remote file entries against `ExistingWorkoutsSnapshot` before downloading any file bytes, and parse new files non-interactively without interactive route cluster selection dialogs.
  4. *Local Health Connect Relay Worker*: When `syncImportedWorkoutsToHealthConnect` is enabled, the system SHALL enqueue `HealthConnectWorkoutSyncWorker.enqueue(context, workoutId)` to synchronize newly imported workouts to local Android Health Connect and update `(ExportType.COMMUNITY, FileFormat.HEALTH_CONNECT)` status.
  5. *Optional Dual-Account Strava Relay & Manual Trigger*: When `uploadImportedWorkoutsToStrava` is enabled, the system SHALL schedule Strava upload on the receiving device. The tab SHALL display the last sync timestamp/summary and provide an immediate "Sync Now" trigger.
  6. *Cooldown-Gated App & Workout List Trigger*: The system SHALL evaluate Auto-Import on app start / workout list display subject to a cooldown period to prevent excessive cloud polling.
  7. *9-Language Localization Parity*: All Auto-Import controls and status messages SHALL be localized across all 9 supported languages (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Acceptance Criteria (Given-When-Then)**:
• *Given* the user opens `Import & Backup`,
• *When* the screen renders its top tab row,
• *Then* the tabs are ordered `Import` (0), `Auto-Import` (1), `Backup` (2), and `Restore` (3), and selecting `Auto-Import` presents controls for cloud sources, format selection defaulting to `.fit`, Health Connect/Strava relays, and Sync Now.
• *Given* Auto-Import is enabled and a new `.fit` file is available in Dropbox or Google Drive,
• *When* an auto-import cycle executes,
• *Then* only files whose `fileBaseName` is absent from `ExistingWorkoutsSnapshot` are downloaded, imported non-interactively, and repositories (`WorkoutRepository`, `PeriodsRepository`, `WorkoutClusterRepository`) are reactively refreshed.
• *Given* a workout is auto-imported with `syncImportedWorkoutsToHealthConnect` enabled,
• *When* the import transaction completes,
• *Then* `HealthConnectWorkoutSyncWorker.enqueue(context, workoutId)` is invoked and the Health Connect export status is tracked.

**Invariants**: Zero duplicate workout insertion; zero blocking UI dialogs during auto-import; zero network polling when Auto-Import is disabled.

### REQ-MIG-053: Lossless FIT Round-Trip for Workout Metadata, HRV Protocol Tags & Bike Radar Developer Fields [Verified]
- **Tests**: `TST-MIG-051`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FitFileWriter.java`, `FitWorkoutParser.kt`, `ParsedWorkoutData.kt`, `LegacyImportEngine.kt`
- **Rationale**: When workouts recorded on one device are exported to `.fit` and imported on a secondary device (e.g. tablet or replacement phone), workout title, notes, gear assignment, commute/trainer/race flags, HRV protocol tags, and Bike Radar metrics must round-trip with 100% fidelity without loss or corruption.
- **Description**:
  1. *FIT Session Metadata Developer Fields (`FitFileWriter.java`)*: The system SHALL define an application metadata Developer Data ID (`APP_METADATA_DEVELOPER_DATA_ID`) and write Developer Fields onto `SessionMesg`: field 0 `workout_name` (string), field 1 `notes` (string), field 2 `equipment_name` (string), field 3 `method` (string), field 4 `goal` (string), field 5 `is_commute` (uint8), field 6 `is_trainer` (uint8), and field 7 `is_race` (uint8).
  2. *Standard FIT Metric Serialization (`FitFileWriter.java`)*: The system SHALL serialize `normalizedPower`, `trainingStressScore`, `intensityFactor`, and `totalWork` onto `SessionMesg` using standard FIT SDK setters when available in workout data.
  3. *FIT Session Metadata & Developer Field Parsing (`FitWorkoutParser.kt`)*: The parser SHALL decode `workoutName`, `workoutNotes`, `equipmentName`, `method`, `goal`, `isCommute`, `isTrainer`, and `isRace` from `SessionMesg` developer fields into `ParsedWorkoutData`.
  4. *Bike Radar Developer Field Ingestion (`FitWorkoutParser.kt`)*: The parser SHALL decode Garmin FIT V2.0 Developer Fields from `RecordMesg` into `bufferedSamples` and `foundSensors` for field 0 (`radar_current` -> `SensorType.RADAR_THREAT_COUNT`), field 1 (`radar_total` -> `SensorType.RADAR_VEHICLE_COUNT`), field 2 (`passing_speed` -> `SensorType.RADAR_APPROACH_SPEED_mps`), field 4 (`passing_distance` -> `SensorType.RADAR_PASSING_DISTANCE_m`), and field 5 (`large_vehicle_count` -> `SensorType.RADAR_LARGE_VEHICLE_COUNT`).
  5. *Persistence & Equipment Resolution (`LegacyImportEngine.kt`)*: When importing parsed FIT data via `importFromFitResult`, the system SHALL persist `workoutName`, `workoutNotes`, match `equipmentName` against `EquipmentDatabaseManager` to resolve `equipmentId`, persist `isCommute`, `isTrainer`, `isRace`, `method`, and `goal`, register radar sensors in `foundSensors`, and calculate radar extrema.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout recorded with title, description, assigned equipment name, commute/trainer/race flags, and HRV protocol tags,
• *When* exported to `.fit` via `FitFileWriter` and parsed via `FitWorkoutParser`,
• *Then* `ParsedWorkoutData` contains exact matching metadata, flags, and HRV tags.
• *Given* a workout with Bike Radar developer telemetry (`radar_current`, `radar_total`, `passing_speed`, `passing_distance`, `large_vehicle_count`),
• *When* exported to `.fit` and parsed by `FitWorkoutParser`,
• *Then* `bufferedSamples` contains all radar sample values and `foundSensors` contains the corresponding radar `SensorType` entries.
• *Given* a third-party `.fit` file lacking developer fields,
• *When* parsed by `FitWorkoutParser`,
• *Then* the parser completes successfully without exceptions and populates standard telemetry with null metadata fallbacks.

**Invariants**: Third-party FIT file backward compatibility preserved; zero data loss during FIT export/import cycle; Garmin FIT SDK V2.0 Developer Field profile compliance.

### REQ-EXP-043: Standard Garmin FIT Pedal Power Balance, Torque Effectiveness & Pedal Smoothness Serialization and Lossless Round-Trip [Verified]
- **Tests**: `TST-EXP-043`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FitFileWriter.java`, `FitWorkoutParser.kt`, `WorkoutExportHeader.kt`, `WorkoutRepository.kt`
- **Rationale**: Cyclists using dual-sided ANT+ or Bluetooth LE power meters expect recorded Left/Right pedal power balance, torque effectiveness (TE), and pedal smoothness (PS) metrics exported into standard Garmin `.fit` files for analysis on Intervals.icu, Strava, TrainingPeaks, GoldenCheetah, and WKO5, as well as preserved across `.fit` backup/restore cycles without data loss or bilateral inversion.
- **Description**:
  1. *Sample Streaming Extension (`WorkoutExportHeader.kt` & `WorkoutRepository.kt`)*: `WorkoutSampleRecord` SHALL include nullable fields `pedalPowerBalance: Double?`, `torqueEffectivenessL: Double?`, `torqueEffectivenessR: Double?`, `pedalSmoothnessL: Double?`, `pedalSmoothnessR: Double?`, and `pedalSmoothnessCombined: Double?`. `WorkoutRepository.streamSamples(...)` SHALL project `SensorType.PEDAL_POWER_BALANCE`, `TORQUE_EFFECTIVENESS_L`, `TORQUE_EFFECTIVENESS_R`, `PEDAL_SMOOTHNESS_L`, `PEDAL_SMOOTHNESS_R`, and `PEDAL_SMOOTHNESS` while preserving $O(1)$ memory streaming (`REQ-DAT-042.2`) and zero SQLite imports in `FitFileWriter.java` (`REQ-DAT-042.5`).
  2. *Standard FIT Trackpoint Serialization (`FitFileWriter.java`)*: For trackpoint records containing pedal dynamics:
     - `pedalPowerBalance` (normalized Right % `0..100` per `REQ-CON-022`) SHALL be encoded via `record.setLeftRightBalance((short) ((Math.round(clampedRightPct) & LeftRightBalance.MASK) | LeftRightBalance.RIGHT))` where `LeftRightBalance.RIGHT = 0x80` and `LeftRightBalance.MASK = 0x7F`.
     - `torqueEffectivenessL` and `torqueEffectivenessR` (`0.0..100.0%`) SHALL be serialized via `record.setLeftTorqueEffectiveness(Float)` and `record.setRightTorqueEffectiveness(Float)`.
     - `pedalSmoothnessL`, `pedalSmoothnessR`, and combined `pedalSmoothnessCombined` (`0.0..100.0%`) SHALL be serialized via `record.setLeftPedalSmoothness(Float)`, `record.setRightPedalSmoothness(Float)`, and `record.setCombinedPedalSmoothness(Float)`.
  3. *Lap & Session Aggregate Serialization (`FitFileWriter.java`)*: During sample streaming, the exporter SHALL accumulate online sums and counts in $O(1)$ memory. When valid samples exist:
     - `LapMesg` and `SessionMesg` SHALL encode average balance via `setLeftRightBalance(Integer)` using `LeftRightBalance100` (`(Math.round(avgRightPct * 100.0) & LeftRightBalance100.MASK) | LeftRightBalance100.RIGHT`, `LeftRightBalance100.RIGHT = 0x8000`, `LeftRightBalance100.MASK = 0x3FFF`, `0.01%` resolution).
     - `LapMesg` and `SessionMesg` SHALL encode averages via `setAvgLeftTorqueEffectiveness`, `setAvgRightTorqueEffectiveness`, `setAvgLeftPedalSmoothness`, `setAvgRightPedalSmoothness`, and `setAvgCombinedPedalSmoothness`. Workouts lacking these sensors SHALL leave corresponding fields unset (`null`).
  4. *Lossless FIT Ingestion (`FitWorkoutParser.kt`)*: The parser SHALL decode `RecordMesg.getLeftRightBalance()` (extracting Right % when `LeftRightBalance.RIGHT` is set and populating `SensorType.PEDAL_POWER_BALANCE`), `getLeftTorqueEffectiveness()`, `getRightTorqueEffectiveness()`, `getLeftPedalSmoothness()`, `getRightPedalSmoothness()`, and `getCombinedPedalSmoothness()` into `bufferedSamples` and register the corresponding `SensorType` entries in `foundSensors` (`REQ-MIG-053`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a recorded cycling workout containing `PEDAL_POWER_BALANCE = 52.0` (48% L / 52% R), `TORQUE_EFFECTIVENESS_L = 78.5`, `TORQUE_EFFECTIVENESS_R = 81.0`, `PEDAL_SMOOTHNESS_L = 24.0`, and `PEDAL_SMOOTHNESS_R = 25.5`,
• *When* exported to `.fit` via `FitFileWriter` and decoded using Garmin FIT SDK `Decode`,
• *Then* `RecordMesg.getLeftRightBalance()` equals `(52 | LeftRightBalance.RIGHT)`, `getLeftTorqueEffectiveness()` / `getRightTorqueEffectiveness()` equal `78.5f` / `81.0f`, and `getLeftPedalSmoothness()` / `getRightPedalSmoothness()` equal `24.0f` / `25.5f`.
• *Given* a multi-lap workout with recorded L/R balance, TE, and PS samples,
• *When* exported to `.fit`,
• *Then* `LapMesg` and `SessionMesg` populate `left_right_balance` using `LeftRightBalance100` (`0.01%` resolution with `LeftRightBalance100.RIGHT = 0x8000`) and populate average TE and PS fields, while workouts without these sensors omit them cleanly (`null`).
• *Given* a workout with L/R balance, TE, and PS exported to `.fit` by `FitFileWriter`,
• *When* re-imported through `FitWorkoutParser`,
• *Then* `SensorType.PEDAL_POWER_BALANCE`, `TORQUE_EFFECTIVENESS_L/R`, and `PEDAL_SMOOTHNESS_L/R` (or combined `PEDAL_SMOOTHNESS`) are restored into `WorkoutSamples` and `foundSensors` without L/R inversion.

**Invariants**: $O(1)$ heap memory overhead during FIT export stream (`REQ-DAT-042.2`); zero SQLite imports or direct database calls in `FitFileWriter.java` (`REQ-DAT-042.5`); Right-pedal 0..100% normalization preserved (`REQ-CON-022.1`); clean omission for absent sensors without artificial 0% artifacts.

---

### REQ-EXP-044: Polar Raw Sensor Telemetry Sidecar Export & Aftermath Diagnostic ZIP Bundle Sharing (`ATT-8020`) [Verified]
- **Tests**: `TST-EXP-044`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-004`, `SYSREQ-DEX-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `FileFormat.java`, `ExportType.java`, `ExportManager.java`, `TrainingApplication.java`, `RawSensorFileExporter.kt`, `DropboxUploader.java`, `GoogleDriveUploader.kt`, `ExportSettingsDialog.kt`, `SensorDiagnosticBundlePackager.kt`, `SensorDiagnosticShareSheet.kt`, `WorkoutHeader.kt`, `WorkoutDetailTabbedContent.kt`, `docs/architecture.md`
- **Rationale**: Persisting raw sensor telemetry in external `.polar_raw.csv.gz` files (`ATT-8019`) enables algorithm R&D and diagnostic replay; exporting sidecars through `ExportManager` to local public storage, Dropbox, and Google Drive grants data sovereignty, while a 1-tap Aftermath diagnostic bundle share (`.zip`) empowers athletes to report sensor metric discrepancies (e.g., swim turn miscounting, stroke misclassification, running cadence glitches) directly to support with complete raw and computed context and user privacy controls.
- **Description**:
  1. *Multi-Destination Raw Sidecar Export (`REQ-EXP-044.1`)*:
     - `FileFormat.java` SHALL define `RAW_SENSOR("raw_sensor", ".polar_raw.csv.gz", R.string.file_format_raw_sensor)` with MIME type `"application/gzip"`.
     - `ExportManager` SHALL support exporting `RAW_SENSOR` across `ExportType.FILE` (via `RawSensorFileExporter` copying to MediaStore/Public Downloads), `ExportType.DROPBOX`, and `ExportType.GOOGLE_DRIVE`.
     - `TrainingApplication` and `ExportSettingsDialog` SHALL provide an opt-in toggle (`export_raw_sensor`) defaulting to `false`.
     - For workouts lacking a `.polar_raw.csv.gz` sidecar file, `ExportManager`, `DropboxUploader`, and `GoogleDriveUploader` SHALL complete with a graceful skip (status success / skipped) and MUST NOT fail standard FIT/TCX/GPX/CSV exports or crash the export pipeline.
  2. *1-Tap Aftermath Sensor Diagnostic ZIP Packaging (`REQ-EXP-044.2`)*:
     - When a workout has an available `.polar_raw.csv.gz` sidecar (`PolarRawTelemetryPruner.hasSidecar`), Workout Details (*Aftermath*) SHALL present a "Report Raw Sensor Data" action in the header context menu and diagnostic banner.
     - `SensorDiagnosticBundlePackager` SHALL assemble a compressed `.zip` archive inside `cache/diagnostics/` containing:
       (a) the raw `.polar_raw.csv.gz` sidecar stream (`ATT-8019`),
       (b) `workout_summary.json` containing sport, duration, distance, calories, extrema, app version, Android OS version, and sensor model/firmware,
       (c) `laps.json` or `laps.csv` containing computed lap and pool length intervals,
       (d) `samples_1hz.csv` containing 1-Hz computed sensor series from `WorkoutSamplesDatabaseManager`, and
       (e) `diagnostic_metadata.json` including an optional user-entered symptom description note.
  3. *Privacy-Preserving GPS Stripping Toggle (`REQ-EXP-044.3`)*:
     - The diagnostic share sheet SHALL provide an explicit "Include GPS Location" toggle (default `false`).
     - When unchecked, `SensorDiagnosticBundlePackager` SHALL strictly omit latitude and longitude coordinates from `samples_1hz.csv` and `summary.json` prior to zip creation, safeguarding user location privacy.
  4. *Secure FileProvider Sharing & 9-Locale Localization (`REQ-EXP-044.4`)*:
     - `file_paths.xml` SHALL declare `<cache-path name="diagnostics" path="diagnostics/" />`.
     - The diagnostic sheet SHALL dispatch `Intent.ACTION_SEND` (or `mailto:rainer.blind@gmail.com`) granting `FLAG_GRANT_READ_URI_PERMISSION` for the generated `.zip` URI via `FileProvider`.
     - All string resources across all 9 supported locales (`EN`, `DE`, `ES`, `FR`, `IT`, `JA`, `NL`, `PL`, `PT`) SHALL be defined in `strings_export.xml` or `strings_devices.xml` with zero emojis (`Rule 38`, `ATT-5400`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* raw sensor export is enabled in Export Settings and a finished workout has a `.polar_raw.csv.gz` sidecar,
• *When* `ExportManager` executes for Local Folder, Dropbox, or Google Drive,
• *Then* the sidecar is exported to public downloads and cloud storage without altering standard format exports.
• *Given* a workout recorded without a raw sensor sidecar,
• *When* `ExportManager` executes with raw sensor export enabled,
• *Then* raw sensor export gracefully skips without error, and all standard formats export successfully.
• *Given* a workout with an existing `.polar_raw.csv.gz` sidecar viewed in Workout Details,
• *When* the user taps "Report Raw Sensor Data", enters a description note, unchecks "Include GPS Location", and taps "Share Diagnostic Bundle",
• *Then* a valid `.zip` is generated containing the raw sidecar, computed laps, and anonymized 1-Hz series without coordinates, and an `ACTION_SEND` share intent is launched via `FileProvider`.

**Invariants**: Standard exports (`.fit`, `.tcx`, `.gpx`, `.csv`) completely unaffected by sidecar availability; zero BLE or UI thread blocking during diagnostic zip creation; GPS stripping strictly enforced when opted out; `ANT-Android-SDKs` remains untouched at `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`.

---

### REQ-MIG-054: Preserve Explicit Strava Upload Opt-Out (`UPLOAD_TO_STRAVA = 0`) During Inferred Identity Application [Verified]
- **Tests**: `TST-MIG-052`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `TcxImportStravaToggleTest.kt`
- **Rationale**: During TCX/GPX/FIT import with `uploadToStrava = false`, `insertImportedWorkout()` sets `UPLOAD_TO_STRAVA = 0`, while `refreshClusters()` on an empty `RouteClusters.db` triggers `migrateHistory()` -> `assignClusterToWorkout()` -> `applyInferredIdentity()`. Treating `0` as "not yet decided" (`!= 1`) silently overrides explicit opt-outs to `1`.
- **Description**:
  1. *Tri-State Sentinel Guard (`WorkoutSummariesDatabaseManager.applyInferredIdentity()`)*: `applyInferredIdentity()` SHALL query `WorkoutSummaries.UPLOAD_TO_STRAVA` using `try (Cursor ...)` and overwrite `UPLOAD_TO_STRAVA` with `identity.getUploadToStrava()` ONLY when the target row exists AND the cell is undecided (SQL `NULL` via `cursor.isNull(0)` or `-1`, matching DDL `DEFAULT -1`).
  2. *Explicit Decision Preservation*: Existing explicit decisions (`0` = opt-out, `1` = opt-in) MUST NOT be overwritten, while `SPORT_ID`, `B_SPORT`, and `EQUIPMENT_ID` continue to update normally.
  3. *Missing Row Safety & LoC Ceiling*: Non-existent `workoutId` values MUST execute as a safe no-op without throwing, and `WorkoutSummariesDatabaseManager.java` MUST remain `<= 3,148` lines.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an empty `RouteClusters.db` and Strava connected, *When* `LegacyImportEngine.importFromTcxResult(..., uploadToStrava = false)` runs without any cluster seed workaround, *Then* `UPLOAD_TO_STRAVA` remains `0` and zero Strava export jobs are scheduled.
• *Given* a workout row with `UPLOAD_TO_STRAVA = -1` (live default) or SQL `NULL`, *When* `applyInferredIdentity()` runs, *Then* `UPLOAD_TO_STRAVA` updates to `identity.getUploadToStrava()`.
• *Given* a workout row with explicit `0` or `1`, or a non-existent `workoutId`, *When* `applyInferredIdentity()` runs, *Then* `0`/`1` stays unchanged and missing rows are safe no-ops.

**Invariants**: Live workouts (`DEFAULT -1`) still receive inferred `uploadToStrava` (`1` or `0` per `REQ-EXP-006`); explicit `1` opt-ins stay protected (`ATT-1116`); `getInt()` stays unchanged for all other callers; `WorkoutSummariesDatabaseManager.java <= 3,148` LoC.

---

### REQ-MIG-055: Thread- & DST-Safe `java.time` ISO-8601 Timestamp Parsing in GPX/TCX Parsers & `BaseExporter` Column Index-0 Contract (`ATT-6045`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-055`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutTimestampParser.kt`, `GpxWorkoutParser.kt`, `TcxWorkoutParser.kt`, `LegacyImportEngine.kt`, `BaseExporter.java`
- **Rationale**: `GpxWorkoutParser.kt:45` and `TcxWorkoutParser.kt:42` share unsynchronized `SimpleDateFormat` singletons invoked concurrently across 3 `Dispatchers.IO` workers outside `importMutex` (`LegacyImportEngine.kt:215-248,437,560,623,745`), causing race-condition corruption, DST spring-forward `+1h` shifts via local-timezone lenient parsing, truncation at index 19 (`.SSS` & explicit offsets dropped), and per-sample allocations. Meanwhile `BaseExporter.java:304,322` reject valid column index `0` (`index <= 0`), and `LegacyImportEngine.kt:84` retains an unused `tcxTimeFormat` field (`ATT-6045`).
- **Description**:
  1. *Immutable `java.time` ISO-8601 UTC-Wall-Clock Parsing (`REQ-MIG-055.1`)*:
     - `GpxWorkoutParser` and `TcxWorkoutParser` SHALL replace all `SimpleDateFormat` fields and per-sample/per-lap allocations with shared immutable, thread-safe `java.time` (`DateTimeFormatter`, `OffsetDateTime`/`LocalDateTime`, `ZoneOffset.UTC`, `Duration`) helpers (`minSdk 26`).
     - Timestamp normalization SHALL convert offset-aware ISO-8601 strings (`Z`, `+HH:MM`, `-HH:MM`, optional fractional seconds `.SSS`) via `OffsetDateTime` -> `.withOffsetSameInstant(ZoneOffset.UTC)` and bare offset-less ISO timestamps via `LocalDateTime`, formatting identically to `"yyyy-MM-dd HH:mm:ss"` (UTC-Wall-Clock) outside DST gaps with zero DST gap/fall-back offset distortion, while returning the raw input string unchanged on malformed inputs.
     - `GpxWorkoutParser` SHALL compute lap duration from `"yyyy-MM-dd HH:mm:ss"` bounds via `java.time.Duration` in UTC without allocating `SimpleDateFormat`.
  2. *`BaseExporter` Column Index `0` & Dead-Code Cleanup (`REQ-MIG-055.2`)*:
     - `BaseExporter.myGetStringFromCursor` (`:304`) and `myGetBooleanFromCursor` (`:322`) SHALL check `if (index < 0)` (matching `dataValid` at `:279`) so column index `0` is read cleanly while preserving `"" -> null` and `> 0` boolean semantics.
     - Unused `LegacyImportEngine.tcxTimeFormat` (`:84`) SHALL be removed, while `ExportStatusDatabaseManager.getDatabase()` MUST remain intact for `DatabaseConnectionManager.getActiveDatabases()`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* concurrent calls to `GpxWorkoutParser.parse` and `TcxWorkoutParser.parse` across 3+ threads plus timestamps with `Z`, `+02:00`, `-05:00`, `.SSS`, bare local ISO, and DST spring-forward/fall-back times (`2026-03-29T02:30:00Z`, `2026-10-25T02:30:00Z`) under a DST-observing `TimeZone` (e.g., `Europe/Berlin`), *When* parsed, *Then* outputs are deterministic, byte-identical to `"yyyy-MM-dd HH:mm:ss"` UTC-Wall-Clock outside DST gaps with zero `+1h` DST distortion, and malformed strings fall back to raw text.
• *Given* a `Cursor` projecting target string/boolean columns at column index `0` vs missing `-1`, *When* `BaseExporter.myGetStringFromCursor` / `myGetBooleanFromCursor` are invoked, *Then* index `0` returns the non-empty string / `> 0` boolean and index `-1` returns `null` / `false`.
• *Given* the built codebase, *When* inspected, *Then* `LegacyImportEngine.tcxTimeFormat` is removed, `ExportStatusDatabaseManager.getDatabase()` remains preserved, and `ArchitectureConformanceContractTest` bounds remain intact.

**Invariants**: Byte-identical `"yyyy-MM-dd HH:mm:ss"` UTC-Wall-Clock output outside DST gaps; `FitWorkoutParser` local-time contract (`REQ-MIG-038`); raw-string fallback on malformed timestamps; `ExportStatusDatabaseManager.getDatabase()` (`DatabaseConnectionManager.kt:122`); `BaseExporter` empty-string-to-`null` & `> 0` boolean semantics; `Localization Parity: N/A - no new or modified UI strings`.

---

### REQ-DAT-045: Unified `BatchMetadataLoader`, Chunked Export-Status & Strava Batch Queries, and Lossless `fromCursor` Delegation (`ATT-6038`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-041`
- **System Requirement(s)**: Derived (SW-only) — Internal SQLite batch metadata & export-status query optimization and cursor-mapper consolidation without external sensor, REST API, or backup schema changes (refining `REQ-DAT-033` and `REQ-DAT-029.6`)
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `BatchMetadataLoader.kt`, `ExportStatusDatabaseManager.java`, `ExportStatusRepository.kt`, `ExportStatusDataProvider.kt`, `StravaUploadDbHelper.java`, `WorkoutDataMapper.kt`, `WorkoutRepository.kt`, `PeriodsRepository.kt`, `WorkoutClusterRepository.kt`
- **Rationale**: `WorkoutRepository.loadAllWorkouts` triggers `~15–16` SQLite queries per workout (`~750–800` per 50-workout batch): `4x` repeated `healStaleProcessingRows` + `SELECT` via `ExportStatusDataProvider.createGroupData` (`8` queries/workout), plus `fromSnapshot` fallbacks on empty `sportTypes`, `equipmentNames`, `locationNames` (full-table geofence scans), and `athleteMetrics`. Meanwhile `StravaUploadDbHelper.getStravaActivityDataForWorkouts` lacks `<= 999` SQLite bind-arg chunking, `ExportStatusDatabaseManager` retains two dead `getExportStatusMap` overloads, and `WorkoutDataMapper.fromCursor` duplicates `readCursorSnapshot` + `fromSnapshot`.
- **Description**:
  1. *Chunked Batch Export-Status Queries & Dead Overload Removal (`REQ-DAT-045.1`)*:
     - `ExportStatusDatabaseManager` SHALL expose `getExportRowsForWorkouts(Collection<String> fileBaseNames): Map<String, List<ExportRow>>`, executing `healStaleProcessingRows()` at most **once** per batch call and querying `ExportStatusDbHelper.TABLE` via `WHERE file_base_name IN (...)` with SQLite bind-argument chunks `<= 500` (`<= 999` ceiling) and `try (Cursor ...)` safety (`REQ-DAT-043`).
     - `ExportStatusRepository` SHALL encapsulate `getExportRowsForWorkouts` and `healStaleProcessingRows()` without exposing `*DatabaseManager` or `Cursor` getters (`Rule 8.7`). `ExportStatusDataProvider` SHALL provide a preloaded-rows `createGroupData` path used by `WorkoutRepository.loadAllWorkouts` so `4` export types evaluate in memory with zero per-workout export queries.
     - Both dead `ExportStatusDatabaseManager.getExportStatusMap` overloads (`0` callers) SHALL be removed.
  2. *Chunked Strava Batch Query Parity (`REQ-DAT-045.2`)*:
     - `StravaUploadDbHelper.getStravaActivityDataForWorkouts(Collection<String> fileNames)` SHALL chunk `WHERE file_base_name IN (...)` bind arguments at `<= 500` (`<= 999` SQLite limit) while returning identical `Map<String, String>` results.
  3. *Shared `BatchMetadataLoader` in `repositories/` (`REQ-DAT-045.3`)*:
     - `BatchMetadataLoader` SHALL reside in `com.atrainingtracker.trainingtracker.repositories` (preventing net-new `ui/*` DB bindings per `ArchitectureConformanceContractTest` and keeping `WorkoutRepository.kt <= 5,117` LoC) and populate all `WorkoutDataMapper.BatchMetadata` fields (`extrema`, `stravaData`, `clusterNames`, `laps`, `sportTypes`, `equipmentNames`, `locationNames`, `cardioPowerDynamics`, and `athleteMetrics`).
     - Batch `athleteMetrics` resolution SHALL load `FTP_WATTS` and `WEIGHT_KG` history once per batch (`AthleteMetricsDatabaseManager.getEntriesByType`) and resolve each workout's effective values identically to `SettingsDataStoreJavaHelper.resolveEffectiveFtpAt` / `resolveEffectiveWeightKgAt` (`timestamp_ms <= startTimeMs`, fallback to latest entry, fallback to `SettingsDataStore`).
     - `WorkoutRepository.loadAllWorkouts`, `PeriodsRepository` (`getWorkoutsForRange`, `performHierarchicalMigration`), and `WorkoutClusterRepository` (`loadWorkoutsWithBatchMetadata`) SHALL delegate metadata loading to `BatchMetadataLoader`.
  4. *Lossless `fromCursor` -> `fromSnapshot` Delegation (`REQ-DAT-045.4`)*:
     - `WorkoutDataMapper.fromCursor(Cursor)` SHALL delegate to `readCursorSnapshot(cursor)` + `fromSnapshot(snapshot, singleWorkoutBatch, reconcile = true)` via `BatchMetadataLoader.loadForSingleWorkout(snapshot)` (populating the 5 non-fallback/batch maps `extrema`, `stravaData`, `clusterNames`, `laps`, `cardioPowerDynamics` with `hasCardioPowerDynamics = true` and delegating `sportTypes`, `equipmentNames`, `locationNames`, and `athleteMetrics` to `fromSnapshot`'s indexed single-item resolvers), preserving `REQ-DAT-009` / `REQ-MAP-020` self-healing and `ATT-6170` scope boundaries (`loadWorkout` export-status preservation stays out-of-scope).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `N` workouts (including `N > 999`, e.g. `1,200`) passed to `ExportStatusDatabaseManager.getExportRowsForWorkouts` or `StravaUploadDbHelper.getStravaActivityDataForWorkouts`, *When* queried, *Then* bind arguments execute in `<= 500`-item chunks without `SQLiteException`, `healStaleProcessingRows()` executes at most once, and returned maps match single-item queries.
• *Given* `WorkoutRepository.loadAllWorkouts` loading a 50-workout batch, *When* executed, *Then* `BatchMetadataLoader` and `getExportRowsForWorkouts` populate all `BatchMetadata` fields (incl. `athleteMetrics`) and `exportStatuses` with `O(1)` batch queries (`<= 12` total auxiliary queries per 50-workout batch instead of `~750`) and `0` per-workout `fromSnapshot` DB fallbacks.
• *Given* `PeriodsRepository` and `WorkoutClusterRepository` batch workout loads, *When* executed, *Then* both delegate to `BatchMetadataLoader` with all `BatchMetadata` fields populated identically to single-item mapping.
• *Given* a `WorkoutDataMapper.fromCursor(Cursor)` call, *When* mapped, *Then* it delegates to `fromSnapshot(..., reconcile = true)` with a complete single-workout `BatchMetadata`, producing identical `WorkoutData` fields (`WorkoutDataMappingSymmetryTest`) and preserving `ATT-6170` `loadWorkout` boundaries.

**Invariants**: SQLite `IN (...)` bind-arg chunks strictly `<= 500` (`<= 999`); `try (Cursor ...)` safety (`tools/lint_cursor_safety.py`); zero `*DatabaseManager`/`Cursor` getters exposed by repositories (`Rule 8.7`); `WorkoutRepository.kt <= 5,117` LoC & `0` net-new `ui/*` DB callers (`ArchitectureConformanceContractTest`); `reconcile = true` preserved on `fromCursor`, `reconcile = false` preserved on batch loads; `Localization Parity: N/A - no new or modified UI strings`.

---

### REQ-EXP-045: Bounded Crash-Safe Smartphone Raw Sensor Sidecar Recording, Pure-JVM Replay Schema & Multi-File Cloud Export (`ATT-9348`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-045`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-004`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `SmartphoneRawTelemetryRecorder.kt`, `SmartphoneRawSensorCapture.kt`, `PhoneRawTelemetryRow.kt`, `PhoneRawMetadata.kt`, `PhoneRawSidecarRecovery.kt`, `PhoneRawTelemetryReader.kt`, `RawSensorSidecarFiles.kt`, `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_ATTFused.kt`, `TrackerService.java`, `TuningPreferencesDataStore.kt`, `SettingsDataStoreJavaHelper.kt`, `SensorsGpsFilterSection.kt`, `AdvancedTuningScreen.kt`, `AdvancedTuningDialog.kt`, `RawSensorFileExporter.kt`, `BaseExporter.java`, `DropboxUploader.java`, `GoogleDriveUploader.kt`, `PolarRawTelemetryPruner.kt`, `SensorDiagnosticBundlePackager.kt`, `full_backup_content.xml`, `data_extraction_rules.xml`, `strings_devices.xml`
- **Rationale**: Offline validation of `PhoneCarriageClassifier`, `UnicycleOdometryEkf`, `KinematicAltitudeSlopeEkf`, and cadence filters (`ATT-9349`) requires bounded, crash-safe, opt-in recording of raw smartphone IMU, gyroscope, rotation-vector, barometer, step-detector, GNSS, wheel, and sport/carriage state streams alongside workouts with multi-destination export (local Downloads, Dropbox, Google Drive) symmetrical to Polar raw sidecars (`REQ-SET-117`, `REQ-EXP-044`, `REQ-STB-023`, `REQ-STB-025`).
- **Description**:
  1. *Opt-In Bounded Zero-OOM Smartphone Recorder & Sensor Tap (`REQ-EXP-045.1`)*:
     - `TuningPreferencesDataStore` (`<= 2,410` LoC) SHALL persist `recordSmartphoneRawTelemetryEnabled: Boolean` (default `false`, key `tuning_record_smartphone_raw_telemetry`) with a plain-JVM-safe guarded accessor so unit tests without Android DataStore or `filesDir` never throw.
     - When disabled (`false`), `0` files, `0` background writer coroutines, and `0` per-sample recording allocations SHALL occur. When enabled (`true`), `TrackerService` (`<= 3,559` LoC) SHALL start, resume, and stop `SmartphoneRawTelemetryRecorder` symmetrically with `PolarRawTelemetryRecorder` targeting `files/raw_sensor/<fileBaseName>.phone_raw.csv.gz` (active `.phone_raw.csv.gz.tmp`, lazy open on first frame so empty sessions discard cleanly with `0` files).
     - `SmartphoneRawTelemetryRecorder` SHALL buffer frames via `Channel<PhoneRawTelemetryRow>(capacity = 8192, onBufferOverflow = BufferOverflow.DROP_OLDEST, onUndeliveredElement = { droppedFrameCount.incrementAndGet() })` exposing `getDroppedFrameCount(): Long`, drain on `Dispatchers.IO` using a single reusable `StringBuilder` (`appendCsvLine`, **zero `String.format` per row**), periodically flush (`<= 256` rows / `<= 5 s`) into `GZIPOutputStream(..., syncFlush = true)`, and cancel its private `CoroutineScope` after `writeJob?.join()` on `stop()`.
     - `SpeedAndLocationDevice_ATTFused` (`<= 1,500` LoC) SHALL forward `TYPE_ACCELEROMETER`, `TYPE_GYROSCOPE` (registered when `isEffectiveGyroActive || recorderActive` and recorded **before** the `!isEffectiveGyroActive` EKF return guard so EKF gyro opt-out behavior stays intact), `TYPE_GAME_ROTATION_VECTOR`/`TYPE_ROTATION_VECTOR` (`values.size >= 3`, deriving `qw = sqrt(max(0.0, 1.0 - qx*qx - qy*qy - qz*qz))` when `size == 3`), `TYPE_PRESSURE`, `TYPE_STEP_DETECTOR`, GNSS `Location`, `onWheelMeasurement`, and `SportContextHint`/`PhoneCarriageMode` state updates.
  2. *Self-Describing Schema, Crash-Safe `.tmp` Salvage & Pure-JVM `ATT-9349` Reader (`REQ-EXP-045.2`)*:
     - Archives SHALL prepend `# metadata: {"schemaVersion":1,"appVersion":"...","deviceModel":"...","sportId":...,"sessionStartTimeMs":...}` followed by CSV header `elapsedRealtimeNs,epochMs,channel,v0,v1,v2,v3,v4,v5` supporting all 8 channels: `ACC(ax,ay,az)`, `GYRO(gx,gy,gz)`, `ROTVEC(qx,qy,qz,qw)`, `BARO(pressureHpa,altM)`, `STEP()`, `GNSS(lat,lon,altM,speedMps,bearingDeg,accM)`, `WHEEL(speedMps,var)`, `STATE(sportId,bSportCode,carriageCode)`.
     - `PhoneRawSidecarRecovery` SHALL salvage truncated `.phone_raw.csv.gz.tmp` archives via atomic `.salvage` staging, small-chunk `GZIPInputStream` decompression, and strict CSV validation (`PhoneRawTelemetryRow.fromCsvLine`) during both `TrackerService` crash-resume and export-time fallback.
     - Pure-JVM `PhoneRawTelemetryReader` (zero Android framework dependencies) SHALL parse `# metadata` JSON and stream typed `PhoneRawTelemetryRow` entries with graceful truncated-EOF recovery for downstream `ATT-9349`.
  3. *Multi-File `FileFormat.RAW_SENSOR` Export & Cloud Upload Parity (`REQ-EXP-045.3`)*:
     - `FileFormat.RAW_SENSOR` enum constant and SQLite export tables MUST remain unchanged.
     - Shared `RawSensorSidecarFiles.resolveExportableSidecars(context, fileBaseName)` SHALL invoke `.tmp` salvage for both Polar and smartphone sidecars and return all existing non-empty sidecar files (`[.polar_raw.csv.gz, .phone_raw.csv.gz]`).
     - `RawSensorFileExporter` (via `BaseExporter`), `DropboxUploader`, and `GoogleDriveUploader` SHALL export/upload every resolved sidecar (`Polar-only`, `Phone-only`, or `Both`) and return graceful skip/success when neither exists without impacting FIT/TCX/GPX/CSV exports.
  4. *Retention, Cascade Deletion, Diagnostic Bundle Privacy & Auto-Backup Exclusion (`REQ-EXP-045.4`)*:
     - `PolarRawTelemetryPruner` (`hasSidecar`, `deleteSidecar`, `pruneExpiredSidecars`) SHALL recognize and manage BOTH `.polar_raw.csv.gz*` and `.phone_raw.csv.gz*` symmetrically under `RawSensorRetentionPolicy` and workout cascade deletion.
     - `SensorDiagnosticBundlePackager` SHALL include `.phone_raw.csv.gz` ONLY when `includeGps == true` (omitting it when `includeGps == false` so zero GNSS coordinates leak).
     - `full_backup_content.xml` and `data_extraction_rules.xml` (`cloud-backup` and `device-transfer`) SHALL include `<exclude domain="file" path="raw_sensor" />` to protect Android's 25 MB Auto Backup quota.
  5. *Dual-Host Tuning UI & 9-Locale Localization Parity (`REQ-EXP-045.5`)*:
     - `SensorsGpsFilterSection` SHALL expose a `TuningToggleItem` (`design_guidelines.md` §1.4, no raw `Switch`) right above `RawTelemetryRetentionControl`, wired in BOTH `AdvancedTuningScreen` and `AdvancedTuningDialog` with `initial = null` async form hydration (`Rule 82`).
     - All new string keys SHALL be defined across all 9 locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/` in `strings_devices.xml`) with zero emojis.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `recordSmartphoneRawTelemetryEnabled == false` (default), *When* a workout runs on `SpeedAndLocationDevice_ATTFused`, *Then* `0` `.phone_raw.csv.gz*` files, `0` writers, and `0` per-sample recording allocations occur.
• *Given* recording is enabled and `ACC`, `GYRO` (including when `isEffectiveGyroActive == false`), `ROTVEC` (`size == 3` or `4`), `BARO`, `STEP`, `GNSS`, `WHEEL`, and `STATE` frames stream (including `> 8,192` burst overflow), *When* stopped cleanly or killed mid-stream leaving a truncated `.tmp`, *Then* `DROP_OLDEST` retains newest frames with exact `getDroppedFrameCount()`, `.phone_raw.csv.gz` is finalized or salvaged via `.salvage`, and pure-JVM `PhoneRawTelemetryReader` replays metadata and all 8 channels losslessly.
• *Given* a workout with Polar-only, Phone-only, both, or neither sidecar and `export_raw_sensor == true`, *When* exported to Local Downloads, Dropbox, or Google Drive, *Then* every present sidecar is salvaged and exported/uploaded without breaking standard formats, and absent sidecars skip gracefully.
• *Given* a workout with `.phone_raw.csv.gz`, *When* pruned/deleted via `PolarRawTelemetryPruner`, *Then* `.phone_raw.csv.gz*` is removed; *When* packaged with `includeGps == false`, *Then* zero lat/lon coordinates leak; *When* backup XML rules are validated, *Then* `raw_sensor` is excluded from `full_backup_content.xml` and `data_extraction_rules.xml`.

**Invariants**: Polar `.polar_raw.csv.gz` format/path/recovery/export stays 100% byte-compatible (`REQ-SET-117`, `REQ-EXP-044`); `FileFormat.RAW_SENSOR` enum & SQLite schema stay unchanged; `SpeedAndLocationDevice_ATTFused.kt <= 1,500`, `TrackerService.java <= 3,559`, `TuningPreferencesDataStore.kt <= 2,410`, `TrainingApplication.java` untouched; `0` emojis across 9-locale `strings_devices.xml`; `ANT-Android-SDKs` untouched at `160000`.

---

### REQ-EXP-046: Pure-JVM Offline Simulation Replay Harness for Smartphone and Polar Raw Sensor Sidecars (`ATT-9349`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-046`
- **System Requirement(s)**: `SYSREQ-TRK-010`, `SYSREQ-DEX-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `PolarRawMetadata.kt`, `PolarRawTelemetryReader.kt`, `OfflineReplayModels.kt`, `OfflineTelemetryReplayHarness.kt`, `OfflineReplayGroundTruth.kt`, `OfflineReplayCli.kt`, `app/build.gradle`
- **Rationale**: Validating parameter adjustments to `PhoneCarriageClassifier`, `UnicycleOdometryEkf`, `KinematicAltitudeSlopeEkf`, ERTS smoothers, and smartphone/Polar cadence & running-dynamics estimators on real recorded `.phone_raw.csv.gz` and `.polar_raw.csv.gz` sidecars (`REQ-SET-117`, `REQ-EXP-045`) requires a fast, deterministic, pure-JVM offline replay engine runnable via Gradle/CLI without an Android device, emulator, or production APK bloat.
- **Description**:
  1. *Pure-JVM Polar Sidecar Metadata & Chunked Reader (`REQ-EXP-046.1`)*:
     - `PolarRawMetadata.kt` and `PolarRawTelemetryReader.kt` SHALL have zero `android.*` and zero `org.json.*` imports so `.polar_raw.csv.gz` sidecars parse natively on standalone pure JVM (`JavaExec`) as well as Android.
     - `PolarRawMetadata.toJsonString()` and `fromJsonString()` SHALL preserve exact JSON keys (`schemaVersion`, `appVersion`, `sensorModel`, `firmwareVersion`, `streamMode`, `accRateHz`, `gyroRateHz`, `sportId`, optional `poolLength_m`), JSON string escaping/unescaping, and safe default fallback on malformed JSON.
     - `PolarRawTelemetryReader.readStream()` SHALL read small chunks directly from `GZIPInputStream` (mirroring `PhoneRawTelemetryReader`), gracefully handle truncated GZIP EOF, and strictly drop non-newline-terminated trailing bytes.
  2. *Deterministic Chronological Multi-Sidecar Replay Engine (`REQ-EXP-046.2`)*:
     - `OfflineTelemetryReplayHarness` (residing strictly under `app/src/test/java/com/atrainingtracker/banalservice/replay/` so `0` bytes are added to the production APK) SHALL ingest a `.phone_raw.csv.gz` sidecar, one or more `.polar_raw.csv.gz` sidecars (Polar H10 and/or Verity Sense routed via `PolarRawMetadata.sensorModel`), or both together.
     - Cross-sidecar timestamps SHALL align deterministically onto a unified relative elapsed-millisecond axis (`tRelMs`: smartphone `CLOCK_BOOTTIME` `elapsedRealtimeNs` offset vs Polar `elapsedMs`, stably tie-broken by `(tRelMs, sourceOrder, seqIndex)`), feeding exact recorded frames through the production pure-Kotlin classes: `PhoneCarriageClassifier`, `QuaternionGyroProjector`, `SmartphoneImuCadenceEstimator`, `KinematicSportTypeDiscriminator`, `UnicycleOdometryEkf`, `KinematicAltitudeSlopeEkf`, `ExtendedRtsOdometrySmoother`, `ExtendedRtsAltitudeSlopeSmoother`, `PolarLiveRunningCadenceEstimator`, and `PolarH10RunningDynamicsEstimator`.
  3. *Quantitative Scorecard, Before-vs-After Diff, 1-Hz CSV & Ground-Truth Assertions (`REQ-EXP-046.3`)*:
     - The harness SHALL emit a deterministic `OfflineReplayScorecard` reporting: carriage-mode `%` distribution & transition count; cadence statistics (`mean`, `count`, pairwise `MAE` & signed bias across Phone IMU vs Polar H10 vs Polar Verity Sense) plus H10 vertical oscillation (cm) & ground contact time (ms) means; live EKF & ERTS total distance (m), ascent/descent (m), min/max slope (%), and cold-start time-to-motion latency (s).
     - `OfflineReplayDiff` SHALL compute structured before-vs-after deltas between two `OfflineReplayScorecard`s for offline parameter benchmarking.
     - The harness SHALL support optional 1-Hz CSV export (`--csv`) and optional pure-JVM JSON ground-truth sidecar assertions (`--truth`, checking expected dominant carriage mode, min dominant %, max transitions, distance/ascent tolerances, and max cadence MAE) returning explicit `GroundTruthCheckResult` pass/fail violations.
  4. *Lazy Gradle Pure-JVM CLI Task (`REQ-EXP-046.4`)*:
     - `app/build.gradle` SHALL register a lazy `JavaExec` task `:app:replayRawTelemetry` (`tasks.register("replayRawTelemetry", JavaExec)`) executing `OfflineReplayCliKt` against debug + unit-test compiled classes (`-PphoneRaw`, `-PpolarRaw`, `-Ppolar2Raw`, `-PcsvOut`, `-Ptruth`, `-PjsonOut`) without busting Gradle's `Rule 8.6` build cache or requiring Android SDK runtime mocks.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a recorded `.phone_raw.csv.gz` and/or `.polar_raw.csv.gz` (H10 and/or Verity Sense) sidecar, *When* replayed via `OfflineTelemetryReplayHarness` or `./gradlew :app:replayRawTelemetry`, *Then* replay executes deterministically on pure JVM with zero Android device/emulator and produces identical scorecards across repeated runs (carriage mode %, transition count, cadence stats & pairwise MAE/bias, H10 VO/GCT, EKF & ERTS distance/ascent/descent/min-max slope, cold-start latency).
• *Given* a parameter change or alternative replay configuration producing a candidate scorecard, *When* compared via `OfflineReplayDiff`, *Then* exact before-vs-after metric deltas are emitted offline alongside optional 1-Hz CSV output.
• *Given* a JSON ground-truth sidecar defining expected carriage mode, distance, ascent, or cadence bounds, *When* evaluated by `OfflineReplayGroundTruth`, *Then* compliant replays pass with zero violations and out-of-tolerance replays fail with explicit violation descriptions.
• *Given* a `.polar_raw.csv.gz` archive containing special JSON characters or a crash-truncated non-newline trailing line, *When* read via `PolarRawTelemetryReader.readFile()` on plain JVM (without Robolectric), *Then* metadata and complete pre-truncation rows parse cleanly with zero `android.util.Log` or `org.json` runtime errors.

**Invariants**: Zero `android.*`/`org.json.*` dependencies in `PolarRawMetadata.kt`, `PolarRawTelemetryReader.kt`, and `app/src/test/.../replay/`; 100% backward compatibility with `PolarRawTelemetryReaderTest` & `PolarRawTelemetryRecorderTest`; `0` bytes added to release APK; `0` edits to `SpeedAndLocationDevice_ATTFused.kt`, `TrackerService.java`, `TuningPreferencesDataStore.kt`, or `TrainingApplication.java`; `Localization Parity: N/A - pure-JVM developer replay tool with no UI strings`.

---

### REQ-DAT-046: Lossless In-Memory Merge in `WorkoutRepository.loadWorkout` Preserving `exportStatuses` and Transient Cache Fields (`ATT-6170`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-042`
- **System Requirement(s)**: Derived (SW-only) — Internal in-memory repository cache merge in `WorkoutRepository.loadWorkout` without external sensor, REST API, or SQLite schema changes (extending `REQ-DAT-045.4` / `REQ-STB-018.3`).
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutRepository.kt`
- **Rationale**: `WorkoutDataMapper.fromCursor` delegates to `fromSnapshot` (`REQ-DAT-045.4`), which initializes `exportStatuses = emptyList()`. Because `WorkoutRepository.loadWorkout(id)` is invoked both when opening the Edit Workout dialog (`EditWorkoutViewModel.loadWorkoutData`) and directly after `reloadWorkoutData(id)` across cluster actions (`assignClusterToWorkout`, `unassignClusterFromWorkout`, `createNewClusterFromWorkout`, and `WorkoutClusterRepository` move/assign/create/unassign), overwriting `_allWorkouts` via `newList[index] = workout` wipes cached `exportStatuses` chips and transient in-memory fields.
- **Description**:
  1. *Initial Workout Event & Radar Enrichment Preservation (`REQ-DAT-046.1`)*:
     - `WorkoutRepository.loadWorkout(id)` SHALL continue enriching `radarTrafficSummary` when applicable and posting the freshly mapped `WorkoutData` (including refreshed SQLite cluster, sport, equipment, and name fields) to `_initialWorkoutLoaded` for `EditWorkoutViewModel`.
  2. *Surgical Cache Merge via `addOrUpdateWorkout` (`REQ-DAT-046.2`)*:
     - `WorkoutRepository.loadWorkout(id)` SHALL delegate the `_allWorkouts` list update to `addOrUpdateWorkout(workout)` rather than performing `newList[index] = workout`.
     - When `id` already exists in `_allWorkouts`, `addOrUpdateWorkout(workout)` SHALL preserve existing `exportStatuses` (when `workout.exportStatuses.isEmpty()`), `mapPolyline`, `encodedAltitudes`, `encodedDistances`, and `extremaRows` (including per-row `minLatLng`/`maxLatLng`), while propagating all refreshed persisted fields (`clusterId`, `clusterName`, `workoutName`, `description`, `sportId`, `sportName`, `bSportType`, `equipmentId`, `equipmentName`, `stravaSportName`).
  3. *Uncached Insertion, CAS Purity & Scope Boundary (`REQ-DAT-046.3`)*:
     - When `id` is absent from `_allWorkouts`, `addOrUpdateWorkout(workout)` SHALL append `workout` and sort `_allWorkouts` descending by `headerData.startTimeS` under pure functional `_allWorkouts.update` CAS semantics (`REQ-STB-018.3`).
     - Sequential callers (`reloadWorkoutData(id)` followed by `loadWorkout(id)`) remain safe without adding a new per-ID lock (`1 SP` scope boundary); `WorkoutDataMapper.fromSnapshot` SHALL retain `exportStatuses = emptyList()` (`REQ-DAT-045.4`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout cached in `_allWorkouts` with non-empty `exportStatuses`, `mapPolyline`, `encodedAltitudes`, `encodedDistances`, and `extremaRows` (`minLatLng`/`maxLatLng`), *When* SQLite fields (`clusterId`, `clusterName`, `workoutName`, `sportId`, `equipmentId`) change and `WorkoutRepository.loadWorkout(id)` executes (with `fromCursor` returning `exportStatuses = emptyList()`), *Then* `_allWorkouts` preserves all existing `exportStatuses` and transient fields while reflecting the updated SQLite fields, and `_initialWorkoutLoaded` receives the refreshed `WorkoutData`.
• *Given* a workout absent from `_allWorkouts`, *When* `WorkoutRepository.loadWorkout(id)` executes, *Then* `_allWorkouts` inserts it in descending `headerData.startTimeS` order and `_initialWorkoutLoaded` receives it.

**Invariants**: `WorkoutRepository.kt <= 5,117` LoC (`ArchitectureConformanceContractTest`); `_initialWorkoutLoaded` emission preserved (`EditWorkoutViewModel`); `fromSnapshot` `exportStatuses = emptyList()` untouched (`REQ-DAT-045.4`); pure CAS `_allWorkouts.update` (`REQ-STB-018.3`); `0` DB schema or `strings*.xml` edits (`Localization Parity: N/A`).

---

### REQ-MIG-056: Dropbox Remote Filename Path-Traversal Sanitization & `SecureZipExtractor.sanitizeDriveFileName` Hardening (`ATT-6174`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-056`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `SecureZipExtractor.kt`
- **Rationale**: `LegacyImportEngine.bulkRecoverFromGoogleDrive` sanitizes remote filenames via `SecureZipExtractor.sanitizeDriveFileName(entry.name, workerDir)`, whereas `bulkRecoverFromDropbox` passes `entry.name` directly into `File(workerDir, entry.name)` before writing via `FileOutputStream`. Additionally, `SecureZipExtractor.sanitizeDriveFileName` does not explicitly reject null bytes (`\u0000`) or single-dot `"."` before path resolution (`targetPath == workerPath` passes `startsWith(workerPath)`).
- **Description**:
  1. *Dropbox Filename Sanitization Parity (`REQ-MIG-056.1`)*:
     - `LegacyImportEngine.bulkRecoverFromDropbox` SHALL validate every remote `entry.name` via `SecureZipExtractor.sanitizeDriveFileName(entry.name, workerDir)` prior to invoking `downloadFileWithRetry`.
     - Upon `SecurityException`, `bulkRecoverFromDropbox` SHALL log the violation, delete the empty `workerDir`, increment `failedCount`, and skip downloading/importing so zero files are written outside `workerDir`.
  2. *`SecureZipExtractor.sanitizeDriveFileName` Edge-Case Hardening (`REQ-MIG-056.2`)*:
     - `SecureZipExtractor.sanitizeDriveFileName(fileName, workerDir)` SHALL retain its exact function name and signature (preserving `BackupImportSecurityTest` and `bulkRecoverFromGoogleDrive` callers) and SHALL additionally reject null bytes (`\u0000`) and self-referential single-dot paths (`safeName == "."` / `targetPath == workerPath`) with `SecurityException`.
     - Existing rejection of `/`, `\`, `..` (including filenames containing literal `..` such as `ride..fit`), and blank strings SHALL remain preserved, while benign filenames (e.g., `2026-10-18-run.tcx`) resolve strictly inside `workerDir`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a Dropbox entry with traversal, separator, `..`, null-byte (`\u0000`), blank, or `"."` name (e.g., `../../evil.tcx`, `sub/evil.tcx`, `sub\evil.tcx`, `ride..fit`), *When* `bulkRecoverFromDropbox` executes, *Then* `SecurityException` is caught, `failedCount` increments, the violation is logged, empty `workerDir` is cleaned up, `downloadFileWithRetry` is never invoked, and zero files are written outside `workerDir`.
• *Given* a valid filename without path separators, `..`, `\u0000`, or `"."`, *When* `bulkRecoverFromDropbox` or `SecureZipExtractor.sanitizeDriveFileName` executes, *Then* the resolved `File` sits directly inside `workerDir` and imports normally.

**Invariants**: `SecureZipExtractor.sanitizeDriveFileName` signature & `BackupImportSecurityTest` compatibility preserved; `bulkRecoverFromGoogleDrive` parity preserved; `0` DB manager calls in `LegacyImportEngine.kt` (`RepositoryEngineCleanlinessContractTest`); `0` `strings*.xml` edits (`Localization Parity: N/A`).

---

### REQ-DAT-047: Consolidated Database Lifecycle, Schema Introspection, Functional DB/View Combinators & Parameterized Stream Summary Calculation (`ATT-6036`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-043`
- **System Requirement(s)**: Derived (SW-only) — Internal persistence lifecycle, SQLite schema helper, functional combinator, and stream-summary consolidation with zero external hardware, BLE/ANT+, Android FGS/HAL, or cloud API changes (preserving `REQ-DAT-023`, `REQ-DAT-043`, `REQ-TRK-051.1`, `REQ-MIG-041.3`).
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `BaseDatabaseManager.kt`, `SqliteSchemaUtils.kt`, `DatabaseExtensions.kt`, `StreamSummaryCalculator.kt`, `TrackingViewsRepository.kt`, 10 Java `*DatabaseManager.java` classes, 10 `PRAGMA table_info` callers, stream/bounds callers, `docs/architecture.md`
- **Rationale**: Across 10 Java `*DatabaseManager` classes, 10 `PRAGMA table_info` files (23 sites), 25 `TrackingViewsRepository` mutation methods, Kotlin DB transaction loops, and 7+ stream/bounding-box/ascent-descent callers, duplicated boilerplate introduces thread-safety defects (non-`volatile` `mDatabase` in DCL), schema-check drift, and maintenance risk without changing external behavior.
- **Description**:
  1. *Thread-Safe `BaseDatabaseManager<H>` for All 10 Java Database Managers (`REQ-DAT-047.1`)*:
     - `com.atrainingtracker.database.BaseDatabaseManager<H extends SQLiteOpenHelper>` SHALL encapsulate `protected volatile SQLiteDatabase mDatabase` and `protected final H mDbHelper`, implementing double-checked locking `public SQLiteDatabase getDatabase()` with `ATT-289` closed-DB helper close/reopen, `public synchronized void closeDatabase()`, `public synchronized boolean isDatabaseOpen()`, and `@VisibleForTesting public synchronized void setDatabaseForTesting(@Nullable SQLiteDatabase db)`.
     - All 10 Java `*DatabaseManager` classes (`DevicesDatabaseManager`, `SportTypeDatabaseManager`, `KnownLocationsDatabaseManager`, `LapsDatabaseManager`, `TrackingViewsDatabaseManager`, `WorkoutSamplesDatabaseManager`, `WorkoutSummariesDatabaseManager`, `ExportStatusDatabaseManager`, `SegmentsDatabaseManager`, `PebbleDatabaseManager`) SHALL extend `BaseDatabaseManager<H>`, preserving `public getDatabase()` for `DatabaseConnectionManager.getActiveDatabases()` (`REQ-MIG-041.3`), `PebbleDatabaseManager.close()`/`isDatabaseOpen()`, existing singleton reset hooks, and zero DB schema version bumps.
  2. *Centralized `SqliteSchemaUtils` Across All 10 `PRAGMA table_info` Files / 23 Sites (`REQ-DAT-047.2`)*:
     - `com.atrainingtracker.database.SqliteSchemaUtils` SHALL provide `@JvmStatic` helpers `getTableColumnNames(db, tableName): Set<String>` (case-insensitive `TreeSet`, bypassing Android <=14 statement cache staleness with safe double-quoted table identifier escaping per `ATT-4968`/`REQ-TRK-051.1`), `hasColumn(db, tableName, columnName): Boolean`, fail-fast `addColumnIfNotExists(db, tableName, columnName, columnType, defaultValue = null)` (rethrows `ALTER TABLE` exceptions so SQLite `onUpgrade` transactions roll back instead of silently bumping DB version on failure, `RISK-006`), explicit `addColumnIfNotExistsLenient(...)` (catches `Exception` only, never `Throwable`, for legacy best-effort callers such as `onOpen` self-healing in `ExportStatusDatabaseManager` and legacy upgrade helpers in `WorkoutSummariesDatabaseManager` / `WorkoutClusterDatabaseManager`), and `getTableColumnInfos(db, tableName): List<ColumnInfo>` with deterministic `.use` cursor closure (`REQ-DAT-043`).
     - All 10 files (23 `PRAGMA table_info` sites: `ExportStatusDatabaseManager`, `ImportEngine`, `WorkoutRepository`, `WorkoutSummariesDatabaseManager`, `WorkoutClusterDatabaseManager`, `TrackingViewsDatabaseManager`, `MultisportLapCoordinator`, `TrackerService`, `DevicesDatabaseManager`, `SportTypeDatabaseManager`) SHALL delegate to `SqliteSchemaUtils`; `TrackerService.getTableColumnNames` (`@VisibleForTesting public static`) SHALL remain a delegating facade.
  3. *Functional Combinators (`DatabaseExtensions` & `TrackingViewsRepository.mutateViewConfig`) (`REQ-DAT-047.3`)*:
     - `com.atrainingtracker.database.DatabaseExtensions` SHALL provide `Cursor.mapRows(mapper)` (closing the cursor via `.use` and mapping every row) and `SQLiteDatabase.inTransaction(block)` (executing `beginTransaction()` / `setTransactionSuccessful()` / `endTransaction()` with guaranteed rollback on exception), adopted across Kotlin DB managers (`RoutesDatabaseManager`, `AthleteMetricsDatabaseManager`, `ClimbsDatabaseManager`, `ElevationCacheDatabaseManager`, `HrvReadinessDatabaseManager`, `WorkoutRrDatabaseManager`, `ErtsPostWorkoutRecomputer`, `HrvPostWorkoutRecomputer`, `ImportEngine`, `EquipmentReconciliationHelper`, `ClusterWorkoutDataPort`, `WorkoutClusterRepository`) while preserving Java `CursorUtils`.
     - `TrackingViewsRepository.kt` SHALL introduce `private suspend fun <T> mutateViewConfig(block: () -> T): T` unifying all 25 `withContext(Dispatchers.IO)` + `withContext(Dispatchers.Main) { configUpdateTrigger.value++ }` mutation methods while preserving exact return types (`moveTabView(): Int`, `copyTabView(): List<Long>`) and pure read methods.
  4. *Parameterized `StreamSummaryCalculator` with Golden-Value Parity & Architecture Ratchets (`REQ-DAT-047.4`)*:
     - `com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator` SHALL consolidate: (a) spatial bounding-box computation (`GeoBounds` from `List<LatLng>` or encoded polyline), (b) polyline simplification (`PolyUtil.simplify` with configurable tolerance) and encoding, (c) stream downsampling (step-size stride with optional last-element retention, 5-sample legacy stride, and distance-weighted missing-altitude interpolation) + `NumericalEncodingUtils` encoding, and (d) parameterized ascent/descent computation supporting `RAW_DELTA` (both non-null list and nullable-gap-preserving variant) and `MOVING_AVERAGE` (`windowSize = 300`, `ATT-301`).
     - `WorkoutSummariesDatabaseManager` (`updateMapAndStreams`, `migrateSpatialBoundsStatic`, `shiftAltitudeData` Case A & B, `migrateOneWorkout`), `WorkoutRepository.cropWorkout`, `LegacyImportEngine.recalculateStats`, `TrackerService.finalizeLiveSession`, `ErtsPostWorkoutRecomputer`, `RoutesDatabaseManager`, and `SegmentsDatabaseManager` SHALL delegate to `StreamSummaryCalculator`, producing bit-for-bit Golden-Value parity per caller variant (verified by characterization tests prior to refactoring). `LiveWorkoutSession` 1-Hz incremental streaming and ERTS RTS Kalman math remain unchanged.
     - Package layering MUST preserve `0` net-new `database -> ui.*` imports (`ArchitectureConformanceContractTest`), ratchet down any eliminated baseline entries (`ErtsPostWorkoutRecomputer.kt` upward UI import; `WorkoutSamplesDatabaseManager.java` monolith baseline if `<= 1,500` LoC), pass `TryWithResourcesCursorAuditTest`, and synchronize `docs/architecture.md` (`Rule 8.8`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* any of the 10 Java `*DatabaseManager` singletons (including after `DatabaseConnectionManager.quiesceAllDatabases()` closes the underlying DB), *When* `getDatabase()` is called concurrently or after closure, *Then* `BaseDatabaseManager` returns an open `SQLiteDatabase` via `volatile` double-checked locking with `ATT-289` helper close/reopen, and `DatabaseConnectionManager.getActiveDatabases()` resolves every manager cleanly.
• *Given* any of the 10 `PRAGMA table_info` callers (including quoted/dynamic sample tables per `ATT-4968` and full column metadata in `ImportEngine`), *When* column presence, column names, `ColumnInfo`, or idempotent `ALTER TABLE ADD COLUMN` are requested, *Then* `SqliteSchemaUtils` executes the query with closed cursors and identical case-insensitive semantics.
• *Given* `TrackingViewsRepository` mutation calls and Kotlin DB transaction/cursor blocks, *When* mutations run or exceptions occur inside `inTransaction`, *Then* `mutateViewConfig` executes DB writes on `Dispatchers.IO` and increments `configUpdateTrigger` on `Dispatchers.Main` (returning `T`), `mapRows` closes cursors deterministically, and `inTransaction` commits on success and rolls back on exception.
• *Given* recorded GPS, altitude, and distance sequences across `WorkoutSummariesDatabaseManager` (`updateMapAndStreams`, `shiftAltitudeData` Case A & B, `migrateSpatialBoundsStatic`, `migrateOneWorkout`), `WorkoutRepository.cropWorkout`, `LegacyImportEngine.recalculateStats`, `TrackerService.finalizeLiveSession`, `ErtsPostWorkoutRecomputer`, `RoutesDatabaseManager`, and `SegmentsDatabaseManager`, *When* `StreamSummaryCalculator` computes bounds, downsampled/encoded streams, polyline, and caller-specific ascent/descent, *Then* outputs match each caller's pre-refactor Golden-Value baseline identically.

**Invariants**: Zero DB schema version increments (`DatabaseSchemaRegistry` unchanged); `public SQLiteDatabase getDatabase()` preserved on all 10 Java DB managers (`REQ-MIG-041.3`); `PebbleDatabaseManager.close()`/`isDatabaseOpen()` & `TrackerService.getTableColumnNames()` preserved; `TryWithResourcesCursorAuditTest` (`REQ-DAT-043`) & `ArchitectureConformanceContractTest` (`REQ-PRO-050`, `REQ-PRO-129.2`) pass with downward ratchets locked in; `0` UI/string edits (`Localization Parity: N/A`).

---

### REQ-MIG-057: Authoritative `DatabaseSchemaRegistry` Constants, Classpath Parity & Non-Eager `DatabaseConnectionManager` Quiescence (`ATT-8122`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-057`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `DatabaseSchemaRegistry.kt`, `DatabaseConnectionManager.kt`, `MigrationEngine.kt`, `BaseDatabaseManager.kt`, `TrackingSQLiteOpenHelper.kt`, `ExportStatusDatabaseManager.java`, `StravaUploadDbHelper.java`, `EquipmentDbHelper.java`, `ActiveDevicesDbHelper.java`, `WorkoutClusterDatabaseManager.kt`, `SportTypeEquipmentLinkManager.kt`, `RoutesDatabaseManager.kt`, `AthleteMetricsDatabaseManager.kt`, `ClimbsDatabaseManager.kt`, `ElevationCacheDatabaseManager.kt`, `HrvReadinessDatabaseManager.kt`, `WorkoutRrDbHelper.kt`, `PeriodSummariesDatabaseManager.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Hardcoded schema versions and filenames in `DatabaseSchemaRegistry.kt` drifted behind live `SQLiteOpenHelper` constants (`Laps.db` v2 vs v3, `Routes.db` v10 vs v11, `ExportStatus.db` v1 vs v2; wrong `"KnownLocations.db"`/`"Pebble.db"`; missing `"RouteClusters.db"`/`"SportTypeLinks.db"`), causing `MigrationEngine.validateBackupArchive()` to reject valid backups created by the current app, while `DatabaseConnectionManager.getActiveDatabases()` omitted 4 managers (`PeriodSummaries`, `ElevationCache`, `AthleteMetrics`, `Pebble`) and eagerly opened closed `.db` files on disk (`ATT-8122`, refining `REQ-MIG-041.2` & `REQ-MIG-041.3`).
- **Description**:
  1. *Authoritative Constant-Backed `DatabaseSchemaRegistry` (`REQ-MIG-057.1`)*: `DatabaseSchemaRegistry.SUPPORTED_DB_VERSIONS` SHALL reference the authoritative `DB_NAME`/`DATABASE_NAME` and `DB_VERSION`/`DATABASE_VERSION` constants of all 22 production `SQLiteOpenHelper` subclasses directly (zero hardcoded schema version literals), fixing `Laps.db` (v3), `Routes.db` (v11), `ExportStatus.db` (v2), `StartLocation2Altitude.db`, `PebbleView.db`, `RouteClusters.db` (v11), and `SportTypeLinks.db` (v1), while retaining the explicit legacy backup alias `"TrackingViews.db" to TrackingViewsDbHelper.DB_VERSION`.
  2. *Classpath-Driven Drift Prevention Contract (`REQ-MIG-057.2`)*: An automated contract test SHALL discover all concrete production `SQLiteOpenHelper` subclasses from compiled debug classes and verify exact filename and `DB_VERSION` parity against `DatabaseSchemaRegistry`.
  3. *Complete Non-Eager WAL Checkpointing & Quiescence (`REQ-MIG-057.3`)*: `DatabaseConnectionManager.getActiveDatabases(context)` and `quiesceAllDatabases(context, closeConnections)` SHALL track all 22 database managers via weak-referenced open-handle tracking (`OpenDatabaseTracker` across `BaseDatabaseManager` and Kotlin-first `TrackingSQLiteOpenHelper`), returning strictly handles where `db.isOpen == true` and NEVER eagerly instantiating singletons or opening/creating closed `.db` files on disk.
  4. *Unmodified `.attbackup` Restore & Architecture Invariants (`REQ-MIG-057.4`)*: An unmodified `.attbackup` archive created by `BackupManager.createBackup(context)` containing live `Laps.db` (v3), `Routes.db` (v11), `ExportStatus.db` (v2), `StartLocation2Altitude.db`, `RouteClusters.db`, and `SportTypeLinks.db` SHALL pass `MigrationEngine.validateBackupArchive()` and `performFullRestore()` with zero excluded DBs, adding `0` lines to capped Java monoliths (`WorkoutSamplesDatabaseManager.java <= 1,500`) and conforming to `ADR-001`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* all 22 concrete production `SQLiteOpenHelper` subclasses, *When* checked against `DatabaseSchemaRegistry`, *Then* every DB filename and `DB_VERSION` matches exactly and zero current app DBs are rejected.
• *Given* an app process where only a subset of SQLite DBs have been opened, *When* `DatabaseConnectionManager.getActiveDatabases(context)` or `quiesceAllDatabases(context, closeConnections = true)` executes, *Then* all open DBs (including `PeriodSummaries.db`, `ElevationCache.db`, `AthleteMetrics.db`, `PebbleView.db`, `ExportStatus.db`) are checkpointed/closed while unopened DBs are never initialized or created on disk.
• *Given* an unmodified backup from `BackupManager.createBackup(context)` including `Laps.db` v3, `Routes.db` v11, and `ExportStatus.db` v2, *When* restored via `MigrationEngine.performFullRestore`, *Then* validation and restore succeed cleanly.

**Invariants**: Zero DB schema version increments; `ATT-289` transparent reopen post-quiescence preserved; `REQ-STB-024.3` non-opening `PebbleDatabaseManager` preserved; `"TrackingViews.db"` legacy alias preserved; `WorkoutSamplesDatabaseManager.java <= 1,500` LoC; `0` UI/string edits.

---

### REQ-MIG-058: FIT Epoch Lap Lookup & `APP_ID`-Scoped Developer Fields, Allocation-Free HRV Timestamps, GPX Peak `maxSpeed`/XML Escaping & Numeric Health Connect Calories (`ATT-8127`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-058`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `FitWorkoutParser.kt`, `FitFileWriter.kt`, `HrvPostWorkoutRecomputer.kt`, `WorkoutTimestampParser.kt`, `GpxWorkoutParser.kt`, `GPXFileWriter.java`, `HealthConnectRecordMapper.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: In live parsers, exporters, and mappers, unnecessary string round-trips and unscoped field numbers cause severe performance overhead and silent data corruption: `FitWorkoutParser` re-parses lap timestamp strings up to 288k times per file and reads Connect-IQ developer fields on `RecordMesg`/`SessionMesg` without checking `applicationId`, `HrvPostWorkoutRecomputer` allocates up to 57.6k `SimpleDateFormat` objects per 4h workout, `GpxWorkoutParser` stores average lap speed in `maxSpeed`, `GPXFileWriter` emits unescaped XML and runs a dead per-lap SQL query loop, and `HealthConnectRecordMapper` retains a legacy `extremaRows` string-scraping fallback that parses German `"1.250"` as `1.25` kcal (`ATT-8127`, refining `REQ-MIG-038`, `REQ-MIG-053`, `REQ-EXP-022`, `REQ-PER-034.3`, `REQ-SET-101.2`).
- **Description**:
  1. *Epoch-Based FIT Lap Matching & `APP_ID`-Scoped Developer Fields (`REQ-MIG-058.1`)*: `FitWorkoutParser.parse()` SHALL store lap start timestamps as `Long` epoch milliseconds (`Long.MIN_VALUE` sentinel for null) and assign per-record `LAP_NR` via upper-bound binary search (rightmost matching index for duplicate timestamps) when all laps are non-null and sorted, or primitive `LongArray` reverse scan (`lapStart != Long.MIN_VALUE && recordEpoch >= lapStart`) otherwise — with zero `SimpleDateFormat.parse` calls inside the record loop. `FitFileWriter` SHALL expose `RADAR_DEVELOPER_DATA_APP_ID` (`6a4e3200-667b-11e3-949a-0800200c9a66`), encode 16-byte `application_id` values unsigned (`0..255`, preventing Garmin FIT SDK `BASE_TYPE_BYTE` clamping of bytes `>= 0x80` to `0xFF`), and expose `LEGACY_RADAR_DEVELOPER_DATA_APP_ID` for pre-`ATT-8127` backward compatibility alongside `APP_METADATA_DEVELOPER_DATA_ID`. `FitWorkoutParser` SHALL register `DeveloperDataIdMesgListener` (removing stale entries when `applicationId` is invalid), reject `Fit.UINT8_INVALID` / non-16-byte / null-element IDs, prefer per-`MESG_DEF`-bound `devField.appId` over the file-wide `devDataAppIds[devIndex]` fallback (preventing chained/redefined-index spoofing), and interpret `RecordMesg` radar fields strictly for `RADAR_DEVELOPER_DATA_APP_ID` / `LEGACY_RADAR_DEVELOPER_DATA_APP_ID` and `SessionMesg` metadata fields strictly for `APP_METADATA_DEVELOPER_DATA_ID`, ignoring foreign Connect-IQ developer fields.
  2. *Allocation-Free `java.time` Timestamps in `HrvPostWorkoutRecomputer` (`REQ-MIG-058.2`)*: `HrvPostWorkoutRecomputer.parseTimestampMs()` SHALL trim input and use static immutable UTC `java.time.format.DateTimeFormatter` instances (supporting space/fractional, ISO local/UTC/offset, and compact formats) with zero per-sample `SimpleDateFormat` / `TimeZone` allocations.
  3. *True Peak `maxSpeed` in `GpxWorkoutParser` (`REQ-MIG-058.3`)*: `GpxWorkoutParser.parse()` SHALL parse raw ISO-8601 timestamps directly to UTC epoch milliseconds via `WorkoutTimestampParser.parseIsoToEpochMillis()` (preserving sub-second >1 Hz precision without 1-second truncation) and compute `ParsedLap.maxSpeed` via `maxOf` over valid trackpoint `<speed>` (`isFinite() && in 0.0..100.0`), falling back to peak valid intra-lap GPS segment speed (`dtMs > 0L`, `segDistM / (dtMs / 1000.0) in 0.0..100.0`, reusing `Location.distanceBetween` when adjacent and advancing `prevLap*` only when `curEpochMs >= prevLapEpochMs`), returning `null` if unavailable — never writing lap average speed (`distanceMeters / duration`).
  4. *XML-Escaped GPX Export & Dead Lap SQL Removal (`REQ-MIG-058.4`)*: `GPXFileWriter.doExport()` SHALL trim `workoutName`/`description` and reuse `TCXFileWriter.escapeXml` to escape `creator`, `<name>` (`workoutName` if non-blank else `startTime`), and optional `<desc>` (valid GPX 1.1 XSD sequence) and SHALL delete the unused `LapsDatabaseManager` query loop and dead `myGet()` helper.
  5. *Numeric-Only Calories in `HealthConnectRecordMapper` (`REQ-MIG-058.5`)*: `HealthConnectRecordMapper.extractCalories(workoutData)` SHALL read strictly numeric `workoutData.calories` (`> 0 -> toDouble()`, else `0.0`) with zero formatted UI string scraping from `extremaRows`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a multi-lap FIT file with both own `FitFileWriter` fields and foreign Connect-IQ developer fields (`num = 0..7`), *When* `FitWorkoutParser.parse` executes, *Then* `LAP_NR` matches numeric epoch bounds with zero `SimpleDateFormat.parse` calls, foreign fields are ignored, and own radar/metadata fields round-trip losslessly.
• *Given* 1-Hz HRV sample timestamps across all 4 supported formats under `Europe/Berlin`, *When* `HrvPostWorkoutRecomputer.parseTimestampMs` / `recomputeWorkout` executes, *Then* UTC epoch timestamps resolve deterministically with zero `SimpleDateFormat` allocations.
• *Given* a GPX file with varying speeds or a workout with `&`, `<`, `>`, `"`, `'` in name/description, *When* imported via `GpxWorkoutParser` or exported via `GPXFileWriter`, *Then* `ParsedLap.maxSpeed` equals true peak speed and GPX output is well-formed XML with `0` `LapsDatabaseManager` queries.
• *Given* `Locale.GERMANY` (`de_DE`) with `calories = 1250` (or `calories = null` with `"1.250"` extrema string), *When* `HealthConnectRecordMapper.extractRecords` runs, *Then* `1250` produces exact `1250.0` kcal and `null` emits no `TotalCaloriesBurnedRecord` (never `1.25` kcal).

**Invariants**: `FitWorkoutParser` local-time DB string contract (`REQ-MIG-038`) and lossless `FitFileWriter` round-trip (`REQ-MIG-053`, `REQ-EXP-042`) preserved; `GPXFileWriter` cropped-lap `<trkseg>` state machine (`ATT-4013`) preserved and `.java` count unchanged (`JavaCoreMigrationStrategyContractTest`); all files `< 1,500` LoC (`ArchitectureConformanceContractTest`); `0` DB schema or `strings*.xml` edits.

---

### REQ-DAT-048: SQLite Null-Safe Summary Getters, `LIMIT 1`/Single-Pragma Sample Queries, Cursor-Safe/UTC `DevicesDatabaseManager`, `paired = 1` Remote Device Filtering, Route Upgrade/Duplication Hygiene & Locale-Independent Extrema Mapping (`ATT-8128`, refined `ATT-10134`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-044`
- **System Requirement(s)**: `SYSREQ-DEX-005`, `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`, `DevicesDatabaseManager.java`, `LastActiveDateFormatter.kt`, `DeviceStatusRow.kt`, `DeviceSortOrder.kt`, `SensorQuotaReconciliationManager.kt`, `DeviceDataRepository.kt`, `RoutesDatabaseManager.kt`, `ExtremaData.kt`, `WorkoutDataMapper.kt`, `LiveWorkoutCardStateStore.kt`, `WorkoutRepository.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: In live SQLite database managers and aftermath repository/mapper layers, missing `cursor.isNull(idx)` guards silently coerce SQL `NULL` to `0`/`0.0`, `WorkoutSamplesDatabaseManager` loads entire sample tables into a `CursorWindow` for `START`/`END` extrema and fires 10 consecutive `PRAGMA table_info` queries in `pruneAndShiftSamples`, `DevicesDatabaseManager` leaks a fallback `Cursor` in `getCalibrationFactor`, silently drops unknown `setInt` columns, and persists locale-dependent `lastActive` strings that fail parsing across language switches, `DeviceDataRepository.getPairedRemoteDevices` omits `AND paired = 1`, `RoutesDbHelper.onUpgrade` falls through after `onCreate(db)` for `oldVersion < 5` while `duplicateRouteAsLocal` re-queries points/waypoints, `WorkoutDataMapper` scrapes localized `"0,0"`/`"0:00"` strings for `isMinRelevant`, and `WorkoutRepository` matches `ExtremaDataRow` by localized `shortNameId` and triggers duplicate DB reloads on cluster mutations (`ATT-8128`, refining `REQ-DAT-043`, `REQ-DAT-047`, `REQ-STB-021.4`).
- **Description**:
  1. *Null-Safe Summary Getters (`REQ-DAT-048.1`)*: `WorkoutSummariesDatabaseManager` SHALL guard `getDouble(@Nullable String, String)`, `getInt(long, String)`, `getInt(@Nullable String, String)` (also returning `null` on `baseFileName == null`), `getLong(long, String)`, and `getExtremaValue(SQLiteDatabase, long, SensorType, ExtremaType)` with explicit `!cursor.isNull(idx)` checks so SQL `NULL` returns `null` rather than `0`/`0.0`. (`applyInferredIdentity` NULL/`-1` preservation from `ATT-9150` remains intact.)
  2. *`LIMIT 1` Extrema & Single-PRAGMA Crop in `WorkoutSamplesDatabaseManager` (`REQ-DAT-048.2`)*: `calcExtremaValue` for `ExtremaType.START` and `ExtremaType.END` SHALL execute a single-column query `SELECT <col> ... WHERE <col> IS NOT NULL ORDER BY _id ASC|DESC LIMIT 1` (plus safe `time > 0` guard for `AVG` speed). `pruneAndShiftSamples` SHALL fetch table columns once via `SqliteSchemaUtils.getTableColumnNames(db, table)` instead of 10 sequential `existsColumnInTable` calls, while keeping `WorkoutSamplesDatabaseManager.java <= 1,500` LoC.
  3. *Cursor-Safe `DevicesDatabaseManager`, UTC `lastActive` & `paired = 1` Filtering (`REQ-DAT-048.3`)*: `DevicesDatabaseManager.getCalibrationFactor` SHALL close both primary and fallback cursors via `try-with-resources` and fall back cleanly when `CALIBRATION_FACTOR` is missing or SQL `NULL`. `setInt` SHALL validate `key` against an explicit `ALLOWED_INT_COLUMNS` allowlist and throw `IllegalArgumentException` on unsupported keys rather than silently dropping writes. `LastActiveDateFormatter` SHALL persist canonical UTC ISO-8601 (`yyyy-MM-dd'T'HH:mm:ss'Z'`, `Locale.US`, `UTC`) via `ThreadLocal<SimpleDateFormat>` (preserving `REQ-STB-021.4` zero-churn caching) and expose `parseToEpochMillis(lastSeen)` supporting UTC ISO-8601, legacy DB ISO formats, and legacy locale `DateFormat.getDateTimeInstance()` rows for `DeviceStatusRow`, `DeviceSortOrder`, and `SensorQuotaReconciliationManager` (with explicit UTC on extra `'Z'` fallbacks). `DeviceDataRepository.getPairedRemoteDevices(protocol)` SHALL filter SQL directly with `protocol=? AND paired=1`.
  4. *`RoutesDatabaseManager` Upgrade Early-Return & Single-Read Duplication (`REQ-DAT-048.4`, refined `ATT-10134` / `REQ-STB-049.4`)*: `RoutesDbHelper.onUpgrade` SHALL `return` immediately after `onCreate(db)` when `oldVersion < 3` (incompatible pre-v3 schema, without bumping `DB_VERSION` or falling through to `ALTER TABLE`), while `v3`/`v4` (`oldVersion < 5`) upgrades non-destructively preserving user routes/points (`REQ-STB-049.4`); `duplicateRouteAsLocal` SHALL reuse `route.path` and `route.waypoints` already loaded by `getRouteById(routeId)`.
  5. *Numeric `isMinRelevant`, Enum-Keyed `ExtremaDataRow` & Single-Reload Cluster Mutations (`REQ-DAT-048.5`)*: `ExtremaDataRow` SHALL carry an optional trailing `val sensorType: SensorType? = null` populated by `WorkoutDataMapper.createExtremaRow`, `createDerivedPaceRow`, and `LiveWorkoutCardStateStore.upsertLiveExtremaAvgRow`; `isMinRelevant` SHALL evaluate numeric `rawMinVal` (`rawMinVal != null && rawMinVal.isFinite() && rawMinVal > 0.0`, and numeric `speedMax`/`1.0 / speedMax` for pace) instead of `"0"`/`"0.0"`/`"0,0"`/`"0:00"` string checks. `WorkoutRepository.updateExtremaValueInMemory`, `addOrUpdateWorkout`, and `LiveWorkoutCardStateStore.upsertLiveExtremaAvgRow` SHALL match rows by `sensorType` (falling back to localized `sensorLabel`/icon only when `sensorType == null`). `assignClusterToWorkout`, `unassignClusterFromWorkout`, and both `createNewClusterFromWorkout` overloads SHALL execute a single coalesced reload pass (`reloadWorkoutDataInternal(workoutId, notifyInitialLoaded = true)` with `released`-guarded `finally` cleanup) that updates `_allWorkouts` and posts `_initialWorkoutLoaded` (preserving `EditWorkoutViewModel` identity refresh and `reloadWorkoutData(Long)` binary signature) without calling `loadWorkout(workoutId)` a second time.

**Acceptance Criteria (Given-When-Then)**:
• *Given* SQL `NULL` columns in `WorkoutSummaries.db`, a device lacking a calibration factor in `Devices.db`, and both `paired = 1` and `paired = 0` remote devices, *When* the nullable summary getters, `getCalibrationFactor`, and `DeviceDataRepository.getPairedRemoteDevices` are invoked, *Then* `NULL` values return `null` (never `0`/`0.0`), all `Cursor` instances close cleanly, and only `paired = 1` devices are queried/returned.
• *Given* `LastActiveDateFormatter` writing under `Locale.GERMANY` and reading under `Locale.US` (plus a pre-`ATT-8128` legacy locale-formatted `lastActive` string), *When* `setLastActive`, `DeviceSortOrder.parseLastSeenTimestamp`, and `DeviceStatusRow` relative-time parsing run, *Then* UTC ISO-8601 strings parse identically across locales and legacy rows remain backward-compatible.
• *Given* a workout with thousands of samples, a `Routes.db` v2->v11 destructive reset (and v3/v4->v11 non-destructive upgrade), a route duplication, a runtime language switch (`en` -> `de`), and a cluster assignment, *When* `calcExtremaValue(START/END)`, `pruneAndShiftSamples`, `RoutesDbHelper.onUpgrade`, `duplicateRouteAsLocal`, `updateExtremaValueInMemory`, and `assignClusterToWorkout` execute, *Then* `START`/`END` uses single-column `LIMIT 1`, `pruneAndShiftSamples` runs 1 `PRAGMA table_info`, `onUpgrade(2 -> 11)` returns immediately after `onCreate` with 0 `ALTER TABLE`s (while `v3/v4 -> 11` migrates non-destructively), `duplicateRouteAsLocal` executes 0 extra point/waypoint queries, `ExtremaDataRow` matches via `SensorType` across locales, and cluster assignment reads `WorkoutSummaries.db` once while still notifying `initialWorkoutLoaded`.

**Invariants**: Zero SQLite `DB_VERSION` bumps (`DatabaseSchemaRegistryParityContractTest` unchanged); `WorkoutSamplesDatabaseManager.java <= 1,500`, `WorkoutSummariesDatabaseManager.java <= 3,148`, `DevicesDatabaseManager.java <= 1,671`, `WorkoutRepository.kt <= 5,117` LoC (`ArchitectureConformanceContractTest`); `TryWithResourcesCursorAuditTest` & `DetailedDesignParityContractTest` green; `0` `.java` file count change; `0` `strings*.xml` edits.

---

### REQ-EXP-047: Per-Channel GNSS Row Deduplication, Location Provider Tagging (`GNSS` vs `GNSS_FUSED`) & Backwards-Compatible Offline Replay Selection (`ATT-9604`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-047`
- **System Requirement(s)**: `SYSREQ-TRK-010`, `SYSREQ-DEX-001` — Per-channel GNSS row deduplication and provider channel disambiguation (`GNSS` vs `GNSS_FUSED`) extending `REQ-EXP-045` / `REQ-EXP-046` for smartphone raw telemetry sidecar capture and offline replay.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PhoneRawTelemetryRow.kt`, `SmartphoneRawTelemetryRecorder.kt`, `SpeedAndLocationDevice.java`, `SpeedAndLocationDevice_ATTFused.kt`, `OfflineReplayModels.kt`, `OfflineTelemetryReplayHarness.kt`, `OfflineReplayCli.kt`, `app/build.gradle`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: When `SpeedAndLocationDevice_GPS`, `SpeedAndLocationDevice_ATTFused`, and `SpeedAndLocationDevice_GoogleFused` are concurrently paired (`DeviceManager.java:424-462`), both GPS and ATTFused invoke `SmartphoneRawTelemetryRecorder.recordLocation(...)` for the exact same `LocationManager.GPS_PROVIDER` fix (producing 2 consecutive identical `GNSS` rows), while Google Fused interleaves unnormalized WGS84 ellipsoidal fixes into the same untagged `GNSS` channel, distorting offline replay (`:app:replayRawTelemetry`, `ATT-9349`).
- **Description**:
  1. *Provider Channel Disambiguation (`REQ-EXP-047.1`)*:
     - `PhoneRawChannel` SHALL add `GNSS_FUSED` alongside `GNSS` while preserving the exact 9-column CSV schema (`elapsedRealtimeNs,epochMs,channel,v0,v1,v2,v3,v4,v5`), identical `v0..v5` layout (`latDeg,lonDeg,altM,speedMps,bearingDeg,accuracyM`), and `schemaVersion = 1` (`PhoneRawMetadata` untouched).
     - `SpeedAndLocationDevice.onNewLocation()` SHALL tag `DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED` fixes as `PhoneRawChannel.GNSS_FUSED` and `DeviceType.SPEED_AND_LOCATION_GPS` fixes as `PhoneRawChannel.GNSS`; `SpeedAndLocationDevice_ATTFused.onLocationChanged()` SHALL tag pre-EKF raw GPS fixes as `PhoneRawChannel.GNSS` (`+0` net LoC, `<= 1,500` LoC ceiling); `SmartphoneRawTelemetryRecorder.recordLocation(location, epochMs, channel = resolveLocationChannel(location))` SHALL remain backwards-compatible via `@JvmOverloads`, defaulting `"fused"` (case-insensitive) to `GNSS_FUSED` and all other/null providers to `GNSS`.
  2. *Per-Channel Zero-Allocation GNSS Deduplication (`REQ-EXP-047.2`)*:
     - `SmartphoneRawTelemetryRecorder` SHALL maintain an instance-scoped, thread-safe, zero-allocation per-channel deduplication window (4-slot primitive ring buffer per `GNSS` and `GNSS_FUSED` channel) suppressing duplicate fixes with matching hardware `elapsedRealtimeNanos` (`> 0L`) — or matching `(elapsedNs, epochMs)` when `location.elapsedRealtimeNanos <= 0L` — before `Channel.trySend` without incrementing `droppedFrameCount`, so concurrent `GPS` + `ATTFused` callbacks (even with interleaved `GNSS_FUSED` fixes) emit exactly **1** `GNSS` row per fix while preserving single-device pairings (`GPS`-only, `ATTFused`-only, `GoogleFused`-only).
  3. *Backwards-Compatible v1 Parsing & Provider-Selectable Offline Replay (`REQ-EXP-047.3`)*:
     - `PhoneRawTelemetryRow.fromCsvLine()`, `PhoneRawSidecarRecovery`, and `PhoneRawTelemetryReader` SHALL parse and salvage both `GNSS` and `GNSS_FUSED` rows as well as unmodified `v1` sidecars (`2026-11-22_081402.phone_raw.csv.gz`) with zero errors.
     - `ReplayConfig` SHALL add `gnssSource: ReplayGnssSource = ReplayGnssSource.AUTO` (`AUTO`: consume `GNSS` when present, falling back to `GNSS_FUSED` only if zero `GNSS` rows exist; `GPS`: `GNSS` only; `FUSED`: `GNSS_FUSED` only), `OfflineTelemetryReplayHarness` SHALL filter GNSS ingestion to the resolved channel and skip exact consecutive duplicate GNSS rows in legacy v1 archives, and `OfflineReplayCli` / `:app:replayRawTelemetry` SHALL accept optional `--gnss-provider <auto|gps|fused>` / `-PgnssProvider=...` (default `auto`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `SpeedAndLocationDevice_GPS` and `SpeedAndLocationDevice_ATTFused` are both active during a workout (with or without interleaved `SpeedAndLocationDevice_GoogleFused` updates), *When* a 1-Hz GPS `Location` arrives at both listeners, *Then* exactly **1** `GNSS` row is written to `*.phone_raw.csv.gz` for that `elapsedRealtimeNs` and `droppedFrameCount` remains `0`.
• *Given* raw GPS and Google Fused providers both emit updates during a workout, *When* `SmartphoneRawTelemetryRecorder` writes the sidecar, *Then* raw GPS fixes are written on channel `GNSS` and Google Fused fixes are written on channel `GNSS_FUSED` without contaminating `GNSS`.
• *Given* both legacy `v1` sidecars (including consecutive duplicate `GNSS` rows) and new sidecars containing both `GNSS` and `GNSS_FUSED` rows, *When* parsed by `PhoneRawTelemetryReader` and replayed via `OfflineTelemetryReplayHarness` / `:app:replayRawTelemetry`, *Then* both parse cleanly, default `AUTO` replay consumes only raw `GNSS` (falling back to `GNSS_FUSED` on fused-only archives), legacy duplicates are suppressed, and `--gnss-provider gps|fused` selects the requested stream deterministically.

**Invariants**: Exact 9-column `CSV_HEADER` and `schemaVersion = 1` unchanged; `0` overhead/allocations when disabled (`false`); `SpeedAndLocationDevice_ATTFused.kt <= 1,500` LoC (`+0` net LoC); pre-EKF raw capture before feature guards preserved (`ATT-9348`); `0` SQLite/UI/`strings*.xml` edits; `ANT-Android-SDKs` untouched at `160000`.

---

### REQ-EXP-048: Preserve Irreplaceable Raw Sensor Sidecars During `ExportManager.invalidateWorkoutExport` (`ATT-9613`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-048`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-004` — Derived export cache classification in `FileFormat` and `ExportManager.invalidateWorkoutExport` cleanup filtering refining `REQ-DAT-029.4` and protecting `REQ-EXP-044.1` / `REQ-EXP-045.3`–`.4` irreplaceable raw sensor sidecars during re-export and cloud sync.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FileFormat.java`, `ExportManager.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: `ExportManager.invalidateWorkoutExport` (created in `ATT-3274` before `FileFormat.RAW_SENSOR` existed) iterated over all `FileFormat.values()` and deleted `files/<dirName>/<fileBaseName><fileEnding>`, permanently destroying live-recorded, irreplaceable `files/raw_sensor/<fileBaseName>.polar_raw.csv.gz` archives whenever Polar deferred backfill, workout cropping, or swim metric recalculation invalidated cached exports.
- **Description**:
  1. *Derived Export Cache Classification (`REQ-EXP-048.1`)*:
     - `FileFormat` SHALL declare an explicit per-constant boolean property `isDerivedExportFile()` returning `true` strictly for SQLite-regenerable derived export formats (`CSV`, `GC`, `TCX`, `GPX`, `FIT`, `STRAVA`) and `false` for irreplaceable primary-capture sidecars (`RAW_SENSOR`) and non-file sync targets (`HEALTH_CONNECT`), while preserving all existing enum names, `getDirName()`, `getFileEnding()`, `getUiNameId()`, `getMimeType()`, `STANDARD_FILE_FORMATS`, and `ONLINE_COMMUNITIES`.
  2. *Sidecar-Safe Cache Invalidation (`REQ-EXP-048.2`)*:
     - `ExportManager.invalidateWorkoutExport(fileBaseName)` SHALL delete local cached export files strictly for formats where `format.isDerivedExportFile() && !format.getFileEnding().isEmpty()` (when `baseDir != null && !baseDir.getPath().isEmpty()`), and MUST NEVER delete any file inside `files/raw_sensor/` (`.polar_raw.csv.gz`, `.phone_raw.csv.gz`, or `.tmp` crash-recovery streams).
     - `ExportManager.invalidateWorkoutExport(fileBaseName)` SHALL preserve deletion of all 6 derived export caches (`CSV`, `GC`, `TCX`, `GPX`, `FIT`, `STRAVA`), WorkManager task cancellation, `ExportStatus.WAITING` database reset, and status broadcast (`REQ-DAT-029.4`). Authorized raw sidecar deletion SHALL remain restricted strictly to explicit workout deletion (`WorkoutRepository.deleteWorkoutCascade`, `WorkoutSummariesDatabaseManager.deleteWorkout`) and retention pruning (`PolarRawTelemetryPruner`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-DAT-029.4` file-cleanup scope (`ExportManager.invalidateWorkoutExport`) in `req_data_migration_export_part1.md`, protecting `REQ-EXP-044.1` and `REQ-EXP-045.3`–`.4`.
2. *Historical Origin & Commit Trace*: `ATT-3274` (`6ac6e7aa`) & `ATT-3995`, authored before `FileFormat.RAW_SENSOR` (`ATT-8020`, `ATT-9348`).
3. *Root Reason for Existing Formulation*: Every local file under `FileFormat.values()` in `ATT-3274` was a disposable SQLite-derived cache that had to be purged prior to post-crop/post-backfill re-export.
4. *Preservation of Core Invariants*: All 6 derived export caches (`CSV`, `GC`, `TCX`, `GPX`, `FIT`, `STRAVA`) remain purged on invalidation; WorkManager cancellation, `WAITING` status reset, cascade deletion, and retention pruning stay 100% intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with derived export files (`CSV`, `GC`, `TCX`, `GPX`, `FIT`, `STRAVA`) and raw sensor sidecars (`files/raw_sensor/<fileBaseName>.polar_raw.csv.gz`, `*.phone_raw.csv.gz`, and `.tmp` files), *When* `ExportManager.invalidateWorkoutExport(fileBaseName)` runs, *Then* all 6 derived files are deleted, WorkManager tasks are cancelled, DB status resets to `WAITING`, and all `raw_sensor/*` sidecars remain untouched with identical bytes.
• *Given* `ExportManager.invalidateWorkoutExport(fileBaseName)` has completed on a workout with Polar and Phone raw sidecars, *When* `RawSensorFileExporter.export(...)` executes during subsequent re-export, *Then* both sidecars are found intact and exported successfully.

**Invariants**: `FileFormat.RAW_SENSOR` constants (`"raw_sensor"`, `".polar_raw.csv.gz"`, `"application/gzip"`) and `STANDARD_FILE_FORMATS` unchanged; `REQ-DAT-029.4` WorkManager cancellation & `WAITING` reset preserved; explicit deletion (`WorkoutRepository.deleteWorkoutCascade`, `WorkoutSummariesDatabaseManager.deleteWorkout`) & `PolarRawTelemetryPruner` retention unchanged; `0` SQLite/UI/`strings*.xml` edits; `ANT-Android-SDKs` untouched at `160000`.

---

### REQ-EXP-049: Metadata Column Short-Circuit and Nested-Parentheses `SensorType` Parsing in `CSVFileWriter` (`ATT-9245`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-049`
- **System Requirement(s)**: Derived (SW-only) — Internal CSV writer column-name classification without altering external file schemas or cloud APIs.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `CSVFileWriter.java`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: `CSVFileWriter.doExport()` passed SQLite metadata columns (`_id`, `time`) to `EnumUtils.safeValueOfOrNull(SensorType.class, ...)` and used a greedy `(.*)( \(.*\)|...)` regex that matched up to the last `" ("` on device names with nested parentheses such as `ALTITUDE (Topografische Höhe (DEM))` (`"ALTITUDE (Topografische Höhe"`), emitting 3 full `IllegalArgumentException` stack traces per CSV export and defaulting nested-parentheses sensor columns to `SensorValueType.STRING`.
- **Description**:
  1. *Metadata Column Short-Circuit (`REQ-EXP-049.1`)*: `CSVFileWriter.doExport()` SHALL recognize `WorkoutSamplesDbHelper.C_ID` (`"_id"`) and `WorkoutSamplesDbHelper.TIME` (`"time"`) directly as unsourced `SensorValueType.STRING` metadata columns before any source stripping or `EnumUtils.safeValueOfOrNull(SensorType.class, ...)` lookup, preserving cursor encounter order at the start of the CSV header and emitting zero `IllegalArgumentException` warnings.
  2. *First-Delimiter `SensorType` Extraction (`REQ-EXP-049.2`)*: For device-attributed column names (`<SensorType> (<DeviceName>)`), `CSVFileWriter` SHALL extract the canonical `SensorType` name as the substring before the **first** `" ("` (`indexOf(" (") > 0`) before checking location source suffixes (`_gps`, `_network`, `_google_fused`, `_att_fused`), so nested parentheses such as `ALTITUDE (Topografische Höhe (DEM))` resolve to `SensorType.ALTITUDE` (`SensorValueType.DOUBLE`) while preserving alphabetical sorting of sourced columns and RFC-4180 CSV serialization.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a `WorkoutSamples.db` cursor containing `_id`, `time`, `ALTITUDE (Topografische Höhe (DEM))`, and standard/location-suffixed columns, *When* `CSVFileWriter.doExport()` exports the workout, *Then* `_id` and `time` are exported directly in unsourced order, `ALTITUDE (Topografische Höhe (DEM))` resolves cleanly to `SensorType.ALTITUDE` (`SensorValueType.DOUBLE`), sourced columns sort alphabetically after unsourced columns, and zero `IllegalArgumentException` stack traces or `Log.w` warnings are emitted.

**Invariants**: CSV column ordering (unsourced/metadata columns in cursor order followed by alphabetically sorted sourced columns), `SensorValueType` serialization, RFC-4180 escaping, cooperative `isCancelled()` abort/cleanup, and Java retention (`adr_001_java_core_services_migration.md`) preserved; `0` SQLite/UI/`strings*.xml` edits.

---

### REQ-MIG-059: Integrated Export Tab 0 in `ImportBackupTabsScreen` & Consolidated Drawer Entry (`ATT-8103`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-059`
- **System Requirement(s)**: Derived (SW-only) — UI navigation and settings consolidation integrating export format toggles into ImportBackupTabsScreen.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `ExportTabContent.kt`, `ImportBackupTabsScreen.kt`, `AppNavigationDrawer.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `TrainingApplication.java`, `res/values*/strings.xml` (9 locales)
- **Localization Parity**: Updated `import_backup`, `import_backup_summary`, and added `tab_export` across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`).
- **Rationale**: Consolidates all local data transfer and archival features (Export, Import, Auto-Import, Backup, Restore) under a single tabbed hub and eliminates the duplicate standalone Export bottom-sheet entry from the Navigation Drawer (refining `REQ-MIG-011`, `REQ-MIG-052`, `REQ-UI-463`, `REQ-SET-054`).
- **Description**:
  1. *5-Tab `ImportBackupTabsScreen` with Export at Index 0 (`REQ-MIG-059.1`)*: `ImportBackupTabsScreen` SHALL expose 5 ordered tabs (`ImportBackupTabIndex`: `0 = Export`, `1 = Import`, `2 = Auto-Import`, `3 = Backup`, `4 = Restore`) in a `PrimaryScrollableTabRow` with single-line non-wrapping labels and optional `initialTab` parameter (defaulting to `0`). `ExportTabContent` SHALL render all 6 file export toggles (TCX, GPX, Golden Cheetah JSON, CSV, FIT, Raw Sensor Data) in an `ElevatedCard` with `navigationBarsPadding()` and immediate persistence via null-safe `TrainingApplication.setExportTo*()`.
  2. *Navigation Drawer Cleanup, Deep-Link Alias & Zero Dead Islands (`REQ-MIG-059.2`)*: `AppNavigationDrawer.createDrawerGroups()` SHALL omit the separate `R.id.drawer_export` item from `prefsOnlineCommunities` (leaving 5 items ending with `R.id.drawer_backup_restore`). `NavRoutes.fromDrawerItemId(R.id.drawer_export)` SHALL alias to `NavRoutes.BACKUP_RESTORE`, `NavRoutes.toBottomSheetType(R.id.drawer_export)` SHALL return `null`, `isDrawerItemSelected(R.id.drawer_backup_restore, R.id.drawer_export)` SHALL return `true`, and obsolete `SettingsBottomSheetType.EXPORT` / `ExportSettingsDialog.kt` SHALL be removed.
  3. *9-Language Localization Parity (`REQ-MIG-059.3`)*: `import_backup` (drawer & top bar title), `import_backup_summary`, and `tab_export` SHALL be localized consistently across all 9 locales without inline emojis (`TranslationParityTest`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* the Navigation Drawer opened and *Synchronization* expanded, *When* inspecting menu items, *Then* no separate *Export* entry exists and a single renamed entry (*Export, Import & Backup* in EN/DE, localized across all 9 locales) navigates to `ImportBackupTabsScreen` at Tab 0 (*Export*).
• *Given* `ImportBackupTabsScreen` opened at Tab 0, *When* toggling any of the 6 export formats (TCX, GPX, Golden Cheetah JSON, CSV, FIT, Raw Sensor Data) and switching across all 5 tabs (`Export | Import | Auto-Import | Backup | Restore`), *Then* each toggle persists immediately to `TrainingApplication` preferences and all 5 tabs render their respective screens cleanly without wrapping or clipping.

**Invariants**: Existing `SharedPreferences` keys (`SP_EXPORT_*`) and defaults (`TCX = true`, others `false`) remain untouched; `ImportBackupTabsScreen.kt` stays `<= 1,500` LoC; zero dead/unmounted Composable islands remain.

---

### REQ-MIG-060: Silent Default Route Cluster Creation Named After First Workout & Opt-In Import Prompting (`ATT-9013`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-060`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `TuningPreferencesDataStore.kt`, `TrainingApplication.java`, `ClusterTuningContent.kt`, `ClusterTuningSection.kt`, `AdvancedTuningScreen.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`, `WorkoutClusterEngine.kt`, `LegacyImportEngine.kt`, `res/values*/strings_auto_import.xml` (9 locales)
- **Localization Parity**: Added `cluster_tuning_ask_on_new_import_label` and `cluster_tuning_ask_on_new_import_summary` across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`).
- **Rationale**: Prompting via `ClusterNamingDialog` for every unmatched spatial track during bulk Strava/FIT/TCX/GPX imports stalls ingestion behind `Semaphore(3)` while `AutoImportManager` (`listener = null`) left all novel routes unclustered (`ATT-9013`, refining `REQ-MIG-025`, `REQ-MIG-027`, `REQ-MIG-048`, `REQ-MIG-052`, `REQ-SET-075`, `REQ-UI-186`).
- **Description**:
  1. *Global Preference & Default (`REQ-MIG-060.1`)*: `TuningPreferencesDefaults.CLUSTER_ASK_ON_NEW_DURING_IMPORT` SHALL default to `false` (`TuningConfig.askOnNewClusterDuringImport`, `KEY_CLUSTER_ASK_ON_NEW_DURING_IMPORT` in `ALL_KEYS`, null-safe `TrainingApplication.askOnNewClusterDuringImport()`).
  2. *Shared 9-Locale Opt-In Toggle (`REQ-MIG-060.2`)*: `ClusterTuningContent` SHALL expose a `TuningToggleItem` controlling `askOnNewClusterDuringImport`, wired across `PreImportTuningBottomSheet` (`BackupRestoreViewModel.saveClusteringTolerances()`) and `ClusterTuningSection` (`AdvancedTuningScreen`), localized across all 9 locales without inline emojis.
  3. *Silent Auto-Creation & Collision-Safe Naming (`REQ-MIG-060.3`)*: When `suggestCluster(...)` returns `null` during `LegacyImportEngine.recalculateStats()` and `!TrainingApplication.askOnNewClusterDuringImport()`, ingestion SHALL bypass `listener?.onNewClusterCandidate(...)` and invoke `WorkoutClusterEngine.createAutoClusterFromImport(...)` to insert a genuinely new `WorkoutCluster` (never falling back to `learnFromWorkout`'s name-merge lookup), stripping `#N` via `stripHitCount`, resolving collisions via `findUniqueClusterName` (`REQ-PER-041`), falling back to `KnownLocationsRepository`/`WorkoutAutoNamingHelper.generateClusterSeedName` or `R.string.cluster_default_name_format` only when untitled (`workoutName.isNullOrBlank() || workoutName == baseFileName`), preserving `ensureStartingLocationAnchor(start)` (`REQ-UI-186`), and assigning with `forceIdentity = false` so imported workout titles remain intact.
  4. *Auto-Import & Opt-In Parity (`REQ-MIG-060.4`)*: Background `AutoImportManager` SHALL silently create clusters when `!askOnNewClusterDuringImport` and remain non-blocking (`listener == null` skips prompting) when `askOnNewClusterDuringImport == true`; manual/archive imports with `askOnNewClusterDuringImport == true` SHALL present `ClusterNamingDialog` per `REQ-MIG-025`; `BulkImportBatchContext` SHALL continue deferring `refreshClusters()` until post-batch reconciliation (`REQ-STB-021.3`) while SQLite cluster lookups remain immediately visible within the batch.

**Acceptance Criteria (Given-When-Then)**:
• *Given* default settings (`askOnNewClusterDuringImport == false`), *When* importing a Strava archive, FIT/TCX/GPX batch, cloud recovery, or Auto-Import with novel and matching routes, *Then* no `ClusterNamingDialog` appears, distinct routes create collision-safe clusters named after their first workout (or `Lieblingsort`/date fallback if untitled), matching workouts join and preserve custom titles, and `ensureStartingLocationAnchor` seeds missing start locations.
• *Given* the user enables `askOnNewClusterDuringImport = true` in `PreImportTuningBottomSheet` or `ClusterTuningSection`, *When* a manual/archive import encounters a novel route, *Then* `ClusterNamingDialog` is presented per `REQ-MIG-025`, while `AutoImportManager` stays non-blocking.

**Invariants**: `REQ-MIG-025` interactive "Leave Unclustered" (`clusterId = -1L`), `REQ-SET-047` `learnFromWorkout` manual name-merge, `REQ-PER-041` `findUniqueClusterName` suffixing, `REQ-MIG-054` `UPLOAD_TO_STRAVA = 0` guard, and `ImportBackupTabsScreen.kt <= 1,500` LoC remain intact.

---

### REQ-MIG-061: Consolidated Streaming TCX/GPX/FIT Parsers, Shared HRV rMSSD Utility, Zip-Slip-Hardened Cloud/ZIP Auto-Import & Single-Unzip `.attbackup` Staging (`ATT-8135`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-061`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TcxParser.kt`, `GpxTrackpointParser.kt`, `TrackpointModels.kt`, `TCXFileWriter.kt`, `WorkoutParser.kt`, `FitWorkoutParser.kt`, `TcxWorkoutParser.kt`, `GpxWorkoutParser.kt`, `TcxCourseParser.kt`, `GpxRouteImporter.kt`, `StravaBulkExportImporter.kt`, `HrvRmssdCalculator.kt`, `HrvRollingEngine.kt`, `HrvPostWorkoutRecomputer.kt`, `MorningHrvCheckViewModel.kt`, `HrvSignalQualityAnalyzer.kt`, `SecureZipExtractor.kt`, `CloudWorkoutSourceScanner.kt`, `AutoImportManager.kt`, `LegacyImportEngine.kt`, `BackupOrchestrator.kt`, `BackupWorker.kt`, `ImportEngine.kt`, `BackupRestoreViewModel.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Parallel implementations across `migration/`, `routes/parsers/`, `exporter/`, and `hrv/` created redundant intermediate trackpoint lists (`TcxTrackpointParser.kt`), dead writer code (`TCXFileWriter.buildLap`), 4 duplicated HRV rMSSD loops with undocumented threshold differences (`10` vs `3` vs `1`), a path-traversal / Zip-Slip gap and missing retry/backoff in `AutoImportManager`, duplicated Dropbox/Drive bulk recovery channels in `LegacyImportEngine` & `BackupRestoreViewModel`, duplicated backup orchestration between `BackupWorker` & `BackupRestoreViewModel`, and double copying/unzipping of `.attbackup` archives across `analyzeImport` -> `performIncrementalImport` (`ATT-8135`, refining `REQ-MIG-036`, `REQ-MIG-037`, `REQ-MIG-038`, `REQ-MIG-040`, `REQ-MIG-043`, `REQ-DAT-040`, `REQ-MIG-052`, `REQ-MIG-056`).
- **Description**:
  1. *Direct Streaming TCX/GPX Parsing, Dead Code Removal & `WorkoutParser` Interface (`REQ-MIG-061.1`)*: `TcxTrackpointParser.kt` (along with unused `ParsedTcxData` in `TrackpointModels.kt`) and dead `TCXFileWriter.buildLap(...)` SHALL be removed. `TcxParser` and `GpxTrackpointParser` SHALL expose single-pass streaming pull APIs (`parseStreaming(...)`) consumed directly by `TcxWorkoutParser`, `TcxCourseParser`, `GpxWorkoutParser`, and `GpxRouteImporter` without materializing intermediate `RawTrackpoint`/`TcxTrackpoint` lists, while preserving `TcxParser.parse(): Result<TcxDocument>` (`REQ-DAT-040`) and `GpxTrackpointParser.parse()` fidelity. A unified `WorkoutParser` interface (`formatExtension`, `workoutSource`, `parse(File, Context)`, `parse(InputStream, Context)`, `forFormat(...)`) SHALL be implemented by `FitWorkoutParser`, `TcxWorkoutParser`, and `GpxWorkoutParser` and used by `LegacyImportEngine` (retaining existing public/internal `importFrom*` facade shims per `REQ-MIG-038`) and `StravaBulkExportImporter`.
  2. *Canonical `HrvRmssdCalculator` Utility (`REQ-MIG-061.2`)*: Bias-free and raw rMSSD computation SHALL be consolidated into pure-JVM `HrvRmssdCalculator` (`banalservice/devices/hrv/`) with explicit documented `minValidPairs` constants (`LIVE_ROLLING_MIN_VALID_PAIRS = 10` for `HrvRollingEngine`, `POST_WORKOUT_MIN_VALID_PAIRS = 3` for `HrvPostWorkoutRecomputer`, `RESTING_CHECK_MIN_VALID_PAIRS = 1` for `MorningHrvCheckViewModel`, and `computeRawRmssd` for `HrvSignalQualityAnalyzer`).
  3. *Zip-Slip-Hardened Shared Cloud/ZIP Pipeline (`REQ-MIG-061.3`)*: `SecureZipExtractor` SHALL expose `extractWorkoutArchive(zipFile, destDir)` enforcing Zip-Slip normalized prefix bounds, null-byte rejection, symlink rejection, atomic temp writes, `toRealPath` post-checks, and zip-bomb caps (`MAX_ENTRY_COUNT`, `MAX_SINGLE_FILE_BYTES`, `MAX_TOTAL_UNCOMPRESSED_BYTES`) for workout `.zip` archives. `CloudWorkoutSourceScanner` SHALL centralize Dropbox/Google Drive listing, retry with `RateLimitException` backoff, `SecureZipExtractor.sanitizeDriveFileName` (`ATT-6174`), and hardened `.zip` extraction. `AutoImportManager` and `LegacyImportEngine` MUST route all remote downloads and `.zip` entries through this shared hardened pipeline, rejecting traversal/symlink/zip-bomb payloads with zero files escaping staging.
  4. *Consolidated Bulk Cloud Recovery (`REQ-MIG-061.4`)*: `LegacyImportEngine` SHALL consolidate `bulkRecoverFromDropbox` and `bulkRecoverFromGoogleDrive` onto a single `executeBulkCloudRecovery(...)` 3-worker `Channel` pipeline with `ExistingWorkoutsSnapshot` pre-download deduplication, deterministic ascending filename sort (`REQ-MIG-049.4`), sanitized per-job temp directories, `WorkoutParser` dispatch, and cooperative `CancellationException` propagation. `BackupRestoreViewModel` SHALL consolidate `bulkRecoverLegacyData` and `bulkRecoverGoogleDriveData` onto a shared helper preserving Dropbox credential check, Google Drive token refresh precheck, `totalScanned == 0` diagnostic (`R.string.google_drive_scan_empty_diagnostic`), and `BulkImportBatchContext` reconciliation.
  5. *Single-Unzip `.attbackup` Staging Reuse & Shared `BackupOrchestrator` (`REQ-MIG-061.5`)*: `ImportEngine` SHALL expose `analyzeBackupToStaging(...)` and `performIncrementalImportFromStaging(...)` reusing the already-unpacked staging directory without copying or unzipping `.attbackup` a second time, preserving `BackupManager.acquireLock` and atomic SQLite `ATTACH` transactions (`REQ-MIG-043`). `BackupRestoreViewModel` SHALL track `StagedBackupSession` (URI + SHA-256 fingerprint), delete the temporary copied `.attbackup` immediately after extraction, reuse the validated staging directory on matching `performIncrementalImport` (falling back safely on mismatch/eviction), and unconditionally delete staging in `finally`, `clearState()`, and `onCleared()`. `BackupOrchestrator` SHALL unify lock acquisition, `BackupManager.createBackup`, multi-cloud upload dispatch, and `last_backup_*` prefs persistence across `BackupWorker` and `BackupRestoreViewModel.uploadToCloud`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-MIG-036`, `REQ-MIG-037`, `REQ-MIG-038`, `REQ-MIG-040`, `REQ-MIG-043`, `REQ-DAT-040`, `REQ-MIG-052`, and `REQ-MIG-056`.
2. *Historical Origin & Commit Trace*: `TcxTrackpointParser` (`ATT-3362`, `REQ-MIG-037`) pre-dated `TcxParser` (`REQ-DAT-040`); `AutoImportManager` (`ATT-7748`, `REQ-MIG-052`) was implemented independently of `LegacyImportEngine` and omitted `ATT-6174` (`a55af6ac`, `REQ-MIG-056`) sanitization; `ImportEngine` (`ATT-3982`/`ATT-3983`) deleted `import_analysis` in `finally` to prevent stale staging residue.
3. *Root Reason for Existing Formulation*: Independent sprint additions prioritized local isolation and eager temp deletion over shared pipelines and cross-step staging reuse.
4. *Preservation of Core Invariants*: `TcxParser.parse(): Result<TcxDocument>`, `LegacyImportEngine` public/internal facade API (`REQ-MIG-038`), `SecureZipExtractor.sanitizeDriveFileName` signature (`REQ-MIG-056`), `REQ-MIG-043` SQLite `ATTACH` atomicity, `REQ-MIG-060` silent default clustering (`ATT-9013`), `REQ-STB-021.3` `BulkImportBatchContext`, and `BackupWorker`/`BackupRestoreViewModel` prefs parity remain 100% intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a manipulated `.zip` archive with `../` entries or traversal remote filenames in an Auto-Import or Bulk Recovery cloud folder, *When* `AutoImportManager.syncIncremental` or `LegacyImportEngine.bulkRecoverFrom*` executes, *Then* all downloads and `.zip` extractions pass through `CloudWorkoutSourceScanner` and `SecureZipExtractor`, traversal/symlink/zip-bomb payloads are rejected with zero escaped files, `RateLimitException` triggers backoff retry, and valid sibling files import cleanly with accurate counts and cancellation cleanup.
• *Given* a `.attbackup` archive previewed via `BackupRestoreViewModel.analyzeImport` and then imported via `performIncrementalImport` (or cancelled via `clearState()` / `onCleared()`), *When* both steps run, *Then* `SecureZipExtractor.extractBackupArchive` executes **exactly once**, temp `.attbackup` is deleted immediately, and the staging directory is unconditionally purged on completion, error, or cancellation.
• *Given* TCX/GPX/FIT workouts/courses and HRV RR beat lists across live/post-workout/resting callers, *When* parsed or computed, *Then* `TcxTrackpointParser.kt` and `TCXFileWriter.buildLap` are removed, all 3 formats implement `WorkoutParser`, TCX/GPX stream directly without intermediate trackpoint lists, and all 4 HRV callers delegate to `HrvRmssdCalculator`.

**Invariants**: Zero SQLite schema changes; `0` UI/Compose or `strings*.xml` edits; `TcxParser.parse()` & `LegacyImportEngine` facade signatures preserved; `ArchitectureConformanceContractTest` LoC ceilings preserved (`LegacyImportEngine.kt` & `BackupRestoreViewModel.kt` net-reduced); `ATT-6040` Compose UI `sealed interface` work untouched.

---

### REQ-DAT-049: Authoritative Workout Deletion Cascade, Post-Commit `WorkoutMutationEvent` Stream & Reactive Analytics/Cache Invalidation (`ATT-9607`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-045`
- **System Requirement(s)**: Derived (SW-only) — Internal multi-store SQLite/sidecar deletion cascade (`WorkoutSummaries.db`, `ActiveDevices.db`, `.salvage` raw sidecars) and post-commit `WorkoutMutationEvent` reactive cache invalidation across ViewModels without external sensor, cloud API, or `.attbackup` schema changes.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutMutationEvent.kt`, `WorkoutDeletionCoordinator.kt`, `WorkoutRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `ActiveDevicesDbHelper.java`, `RawSensorSidecarFiles.kt`, `WorkoutClusterRepository.kt`, `AthleteProfileViewModel.kt`, `TrackingViewModel.kt`, `EquipmentViewModel.kt`, `SportTypeViewModel.kt`, `SportingJourneyViewModel.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Deleting a simulator-replayed workout left a persistent peak in the Activity-scoped `AthleteProfileViewModel` Banister PMC graph because reloads depended solely on `WorkoutRepository.allWorkouts` finished-key diffs (which silently dropped events whenever `_allWorkouts` was unhydrated or `deleteWorkoutCascade` ran directly). Forensic audit further revealed memory-only pre-delete cluster lookups (`_allWorkouts.value.find`), un-awaited fire-and-forget `deleteWorkout` loops in `deleteOldWorkoutsCascade`, non-transactional multi-table deletes in `WorkoutSummariesDatabaseManager`, leaked `ActiveDevices.db` rows and `.salvage` raw sidecars, and stale in-memory caches in `WorkoutClusterRepository`, `TrackingViewModel.cachedPowerBenchmarks`, `EquipmentViewModel`, `SportTypeViewModel`, and `SportingJourneyViewModel` (`ATT-9607`, refining `REQ-DAT-042.5`, `REQ-STB-018.4`, and `REQ-STB-020.4`).
- **Description**:
  1. *Authoritative Pre-Delete Snapshot, Transactional DB Purge & Complete Persistence Cascade (`REQ-DAT-049.1`)*: `WorkoutSummariesDatabaseManager.deleteWorkout(workoutId)` SHALL wrap its 5 table deletions (`WorkoutSummaries`, `ExtremaValues`, `AccumulatedSensors`, `workout_photos`, `cardio_power_dynamics`) in an explicit SQLite transaction (`beginTransaction`/`setTransactionSuccessful`/`endTransaction`). `ActiveDevicesDbHelper` SHALL expose thread-safe `deleteWorkout(workoutId)` removing rows in `ActiveDevices`. `RawSensorSidecarFiles.getAllSidecarAndTmpFiles()` SHALL include `.polar_raw.csv.gz.tmp.salvage`, `.polar_raw.csv.gz.salvage`, `.phone_raw.csv.gz.tmp.salvage`, and `.phone_raw.csv.gz.salvage` alongside `.gz`/`.tmp`. `WorkoutRepository.deleteWorkoutCascade(workoutId)` (via an extracted `repositories/` cascade coordinator) SHALL resolve an authoritative pre-delete `WorkoutData` snapshot via `getWorkoutDataDirect(workoutId)` (SQLite fallback when `_allWorkouts` is unhydrated), purge all 7 per-workout stores (`WorkoutSummaries.db`, `Laps.db`, `WorkoutRR.db`, `ActiveDevices.db`, `WorkoutSamples.db`, `ExportStatus.db`, `StravaUpload.db`) + WorkManager tasks + photo/raw sidecars, evict `recentHrvThresholdsCache` & `ineligibleCardioPowerWorkoutIds`, tombstone `deletedDuringLoadIds` when loading, clear `LiveWorkoutCardStateStore` if active ID matches, and filter `workoutId` out of `_allWorkouts`.
  2. *Awaited Synchronous Bulk Deletion Cascade (`REQ-DAT-049.2`)*: `WorkoutRepository.deleteOldWorkoutsCascade(daysToKeep, progressCallback)` SHALL delete each matching workout synchronously in-order via the cascade coordinator (NEVER spawning un-awaited fire-and-forget `deleteWorkout` coroutines inside the loop), report accurate `(current, total, workoutId)` progress, batch-remove deleted IDs from `_allWorkouts` once complete, and emit at most ONE `WorkoutMutationEvent.BulkDeleted(deletedIds)` strictly post-commit before returning `true` to `deleteOldWorkouts` for resync (`loadAllWorkouts`, `refreshClusters`, `enrichAllClusterMetadata`).
  3. *Bounded Post-Commit `WorkoutMutationEvent` Stream & Cluster In-Memory Sync (`REQ-DAT-049.3`)*: `WorkoutRepository` SHALL expose `workoutMutationEvents: SharedFlow<WorkoutMutationEvent>` (`replay = 0`, `extraBufferCapacity = 64`, `BufferOverflow.DROP_OLDEST`; sealed events `Deleted`, `BulkDeleted`, `Finalized`), emitting `Deleted` once per committed single delete, `BulkDeleted` once per committed bulk delete, and `Finalized` strictly on finished transitions/saves/crops (NEVER on 1-Hz unfinished live ticks, `REQ-STB-020.4`). On single deletion of a clustered workout (`clusterId != -1L`), the coordinator SHALL invoke `WorkoutClusterEngine.onWorkoutDeleted` using the authoritative pre-delete snapshot AND `WorkoutClusterRepository.syncClusterAfterWorkoutDeletion(clusterId)` to update `_allClusters` and `_clusterStats` in-place from SQLite.
  4. *Reactive Derived-Analytics & Cache Invalidation Across Activity-Scoped ViewModels (`REQ-DAT-049.4`)*: `AthleteProfileViewModel` SHALL subscribe to `workoutRepository.workoutMutationEvents` alongside its finished-workout `allWorkouts` key flow, consolidating PMC (`getWorkoutTrainingLoadRecords()`) and Cardio-Power (`getCardioPowerDynamicsFitnessTrendSamples(0.50)`) reloads into a serialized/conflated `refreshWorkoutAnalytics()` pipeline so single or bulk deletions immediately recalculate PMC (`CTL`/`ATL`/`TSB`), Cardio-Power Trends, and HRV daily training-load overlays even when `_allWorkouts` is unhydrated. `TrackingViewModel` (`cachedPowerBenchmarks`), `EquipmentViewModel` (`loadEquipment()`), `SportTypeViewModel` (`loadSportTypes()`), and `SportingJourneyViewModel` (`loadData()`) SHALL subscribe to `workoutMutationEvents` (`Deleted`, `BulkDeleted`, `Finalized`) to refresh their derived stats without app restart.
  5. *Concurrency, Layering & Monolith Ceiling Invariants (`REQ-DAT-049.5`)*: Preserve `REQ-STB-018.4` / Rule 74 (`_deletionProgress = Idle` prior to `deleteFinishedEvent`), `REQ-STB-020.4` (`0` re-queries on 1-Hz unfinished live ticks), `WorkoutDeletionHelper` delegation & mockability, `@JvmOverloads` single-arg `(Application)` reflective ViewModel constructors, `ArchitectureConformanceContractTest` layering/LoC baselines (`WorkoutRepository <= 4,973`, `TrackingViewModel <= 1,500`, `WorkoutSummariesDatabaseManager <= 3,148`, `WorkoutClusterEngine <= 1,635`), and `DetailedDesignParityContractTest` parity.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-DAT-042.5`, `REQ-STB-018.4`, and `REQ-STB-020.4` across `WorkoutRepository.kt`, `WorkoutDeletionHelper.java`, `AthleteProfileViewModel.kt`, `TrackingViewModel.kt`, `WorkoutClusterRepository.kt`, `EquipmentViewModel.kt`, `SportTypeViewModel.kt`, and `SportingJourneyViewModel.kt`.
2. *Historical Origin & Commit Trace*: `ATT-6698` (`REQ-DAT-042.5`), `1c8e1a68`/`ATT-5565` (`REQ-STB-018.4`), `906504b8` (`ATT-8999`, `REQ-STB-020.4`), `cec4cbc3` (`ATT-8131`, `REQ-PER-056`).
3. *Root Reason for Existing Formulation*: `REQ-STB-020.4` gated `AthleteProfileViewModel` on `allWorkouts.filter { it.finished }` to eliminate 1-Hz live-tracking SQLite OOM churn (`ATT-8999`), and `REQ-DAT-042.5` encapsulated DB managers inside `WorkoutRepository`.
4. *Preservation of Core Invariants*: Zero 1-Hz unfinished live-tick emissions/re-queries (`REQ-STB-020.4`), Rule 74 `Idle`-before-`deleteFinishedEvent` (`REQ-STB-018.4`), `Climbs.db`/`Routes.db`/`AthleteMetrics.db`/`HrvReadiness.db` preservation, `WorkoutDeletionHelper` delegation, `@JvmOverloads` ViewModel constructors, and all LoC/layering ceilings remain strictly intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `AthleteProfileViewModel` displays a PMC peak from a recorded/simulated ride while `WorkoutRepository.allWorkouts` is unhydrated/empty, *When* that workout is deleted via single delete or bulk `deleteOldWorkouts`, *Then* all 7 per-workout SQLite stores (including `ActiveDevices.db`) and sidecars (including `.salvage`) are purged, `WorkoutMutationEvent` fires post-commit, and the PMC peak, Cardio-Power point, and HRV training-load bar disappear immediately without app restart.
• *Given* a clustered workout absent from `_allWorkouts`, *When* `deleteWorkout(id)` or `deleteWorkoutCascade(id)` executes, *Then* its pre-delete snapshot is loaded from SQLite before deletion, `WorkoutClusterEngine.onWorkoutDeleted` and `WorkoutClusterRepository.syncClusterAfterWorkoutDeletion` update `hitCount` and `_clusterStats`, and `_allWorkouts` / `PeriodsRepository` / `KnownLocationsViewModel` / `EquipmentViewModel` / `SportTypeViewModel` / `SportingJourneyViewModel` / `TrackingViewModel.cachedPowerBenchmarks` refresh immediately.
• *Given* 3 old workouts deleted via `deleteOldWorkouts(daysToKeep)`, *When* `deleteOldWorkoutsCascade` returns, *Then* every SQLite row and sidecar for all 3 workouts is committed as deleted before resync starts, emitting exactly 1 `WorkoutMutationEvent.BulkDeleted`.

**Invariants**: Zero SQLite schema migrations; `0` UI/Compose or `strings*.xml` edits; `0` 1-Hz unfinished live-tick re-queries (`REQ-STB-020.4`); Rule 74 (`REQ-STB-018.4`) preserved; `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, and `AndroidViewModelReflectionContractTest` pass 100%.

### REQ-DAT-050: Epic Workout Classification Flag with SQLite Schema v32 Persistence & Lossless Garmin FIT 2.0 Developer Field Round-Trip (`ATT-9021`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-050`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `WorkoutData.kt`, `WorkoutExportHeader.kt`, `WorkoutDataMapper.kt`, `WorkoutRepository.kt`, `EditWorkoutViewModel.kt`, `FitFileWriter.kt`, `ParsedWorkoutData.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Athletes can tag workouts as `Commute`, `Indoor` (`trainer`), or `Race`, but lack an independent `Epic` classification flag for standout, memorable endurance efforts. Persisting `epic` in `WorkoutSummaries.db` (schema v32), exposing it symmetrically across domain models, mappers, repository, and `EditWorkoutViewModel`, and serializing/parsing it via Garmin FIT 2.0 Developer Field `8` (`is_epic`, `developerDataIndex = 1`) ensures the flag survives backups, device migrations, and FIT export/import cycles without data loss (`ATT-9021`, extending `REQ-DAT-036` and `REQ-MIG-053`; UI presentation and filtering belong to `ATT-9022`).
- **Description**:
  1. *SQLite Schema v32 & `onCreate`/`onUpgrade` Parity (`REQ-DAT-050.1`)*: `WorkoutSummariesDatabaseManager.WorkoutSummaries` SHALL define `public static final String EPIC = "epic"`. `WorkoutSummariesDbHelper.DB_VERSION` SHALL increment from `31` to `32` (automatically reflected by `DatabaseSchemaRegistry`). `CREATE_TABLE` SHALL include `WorkoutSummaries.EPIC + " int DEFAULT 0"`, and `onUpgrade(db, oldVersion, newVersion)` (`oldVersion < 32`) SHALL execute `addColumnIfNotExists(db, WorkoutSummaries.TABLE, WorkoutSummaries.EPIC, "int", "0")`, guaranteeing exact `onCreate`/`onUpgrade` parity with existing rows defaulting to `0` (`false`) and zero data loss. `WorkoutSummariesDatabaseManager.updateWorkoutData(WorkoutData)` SHALL persist `values.put(WorkoutSummaries.EPIC, workoutData.getEpic() ? 1 : 0)`.
  2. *Domain Models, Symmetric Cursor Mapping & Repository Persistence (`REQ-DAT-050.2`)*: `WorkoutData`, `WorkoutExportHeader`, and `WorkoutDataMapper.RawCursorSnapshot` SHALL include `val epic: Boolean = false`. `WorkoutDataMapper.readCursorSnapshot(cursor)` SHALL extract `epic` null-safely (`!cursor.isNull(idx) && cursor.getInt(idx) == 1`, defaulting to `false` if column absent) and `fromSnapshot(...)` SHALL forward `epic = snapshot.epic` symmetrically across single-item and batch `fromCursor` pathways (`Rule 20`). `WorkoutRepository` SHALL populate `WorkoutExportHeader.epic` in `getWorkoutExportHeader`, accept `isEpic: Boolean = false` in `insertImportedWorkout` (writing `EPIC = 1` when `true`), and propagate `epic = userEditedWorkout.epic` in `saveWorkout`'s in-memory `_allWorkouts` merge. `EditWorkoutViewModel` SHALL expose `updateIsEpic(isChecked: Boolean)` independently of `commute`/`trainer`/`race`, and `mergeTelemetryPreservingUserEdits` SHALL preserve `epic = current.epic`.
  3. *Garmin FIT 2.0 Developer Field Export & Import Round-Trip (`REQ-DAT-050.3`)*: Under `APP_METADATA_DEVELOPER_DATA_ID` (`developerDataIndex = 1`), `FitFileWriter` SHALL register `FieldDescriptionMesg` with `fieldDefinitionNumber = 8`, `fitBaseTypeId = Fit.BASE_TYPE_UINT8`, and field name `"is_epic"`, and write `DeveloperField(isEpicDesc, metaDevDataIdMesg)` (`1` if `header.epic`, else `0`) onto `SessionMesg`. `ParsedWorkoutData` SHALL include `val isEpic: Boolean = false`. Within the `matchesAppId(..., APP_METADATA_DEVELOPER_DATA_ID)` guard, `FitWorkoutParser` SHALL decode `fieldName == "is_epic" || num == 8` into `ParsedWorkoutData.isEpic` (`(raw ?: 0) > 0`), defaulting to `false` on legacy or third-party FIT files lacking field 8. `LegacyImportEngine.persistParsedWorkout` SHALL pass `isEpic = parsedWorkout.isEpic` into `workoutRepo.insertImportedWorkout(...)`.
  4. *Backward Compatibility, Scope & Governance Invariants (`REQ-DAT-050.4`)*: `COMMUTE`/`TRAINER` mutual exclusion, `RACE` semantics, FIT developer fields `0..7` & Bike Radar fields (`developerDataIndex = 0`), third-party `.fit` parsing without developer fields, `StravaUploader` payload, `DatabaseSchemaRegistry` classpath parity, and `ArchitectureConformanceContractTest` LoC/layering ceilings MUST remain strictly preserved. Zero UI/Compose/resource edits (`ATT-9022` boundary).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Extends `REQ-MIG-053` (*Lossless FIT Round-Trip for Workout Metadata, HRV Protocol Tags & Bike Radar Developer Fields*) and `REQ-DAT-036` (*SQLite Schema Evolution & `onCreate`/`onUpgrade` Parity*) across `WorkoutSummariesDatabaseManager.java`, `FitFileWriter.kt`, `FitWorkoutParser.kt`, `ParsedWorkoutData.kt`, and `LegacyImportEngine.kt`.
2. *Historical Origin & Commit Trace*: `ATT-2005` (`WorkoutSummaries.RACE`, v23), `ATT-7747` (FIT metadata developer fields `0..7`), `ATT-8127` (`APP_METADATA_DEVELOPER_DATA_ID` scoping), `ATT-7919` (`WorkoutSummaries.db` v31).
3. *Root Reason for Existing Formulation*: Preserves backward compatibility with legacy databases and third-party FIT files while allowing lossless app-to-app metadata round-trips under `developerDataIndex = 1`.
4. *Preservation of Core Invariants*: Existing `COMMUTE`/`TRAINER` mutual exclusion, `RACE` semantics, FIT fields `0..7` & radar index `0`, third-party FIT compatibility, `StravaUploader` payload, `onCreate`/`onUpgrade` parity, and `Rule 20` mapping symmetry remain strictly intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an existing `WorkoutSummaries.db` at version `<= 31` lacking the `epic` column, *When* `WorkoutSummariesDbHelper.onUpgrade` upgrades to version `32`, *Then* the `epic` column exists (`int DEFAULT 0`), all existing rows read `0` (`false`) without data loss, and schema matches `onCreate`.
• *Given* a workout marked as `race = true` (or `commute = true` / `trainer = true`), *When* `EditWorkoutViewModel.updateIsEpic(true)` is called, live telemetry refreshes, and `WorkoutRepository.saveWorkout` persists the workout, *Then* both flags remain `true` simultaneously in memory and across SQLite reloads.
• *Given* a workout with `epic = true`, *When* exported to `.fit` via `FitFileWriter` and parsed/imported via `FitWorkoutParser` + `LegacyImportEngine`, *Then* `ParsedWorkoutData.isEpic == true` and the imported SQLite row persists `epic = 1` (`true`); third-party/legacy `.fit` files lacking `is_epic` import cleanly with `isEpic = false`.

**Invariants**: `onCreate` == `onUpgrade` SQLite parity; `DatabaseSchemaRegistry` == `DB_VERSION` (`32`); `Rule 20` cursor symmetry; `COMMUTE`/`TRAINER` mutual exclusion; FIT developer fields `0..7` & radar index `0` untouched; `0` UI/strings edits (`ATT-9022`); `ArchitectureConformanceContractTest` passes 100%.

---

### REQ-MIG-062: Lightweight `PathPreviewMap` in `ClusterNamingDialog`, Bounded Marker Descriptor Reuse & Hoisted/Memoized Polyline Station Sampling in `WorkoutClusterEngine` (`ATT-9019`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-062`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `ImportBackupTabsScreen.kt`, `MapUtils.kt`, `PathPreviewMap.kt`, `WorkoutClusterCorridorDetector.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: During bulk Strava archive import (`3,287` rows on Pixel 10), `ClusterNamingDialog` instantiated a full interactive `GoogleMap` plus 3 uncached `createSensorMarker` bitmaps per modal presentation (`23–46 MB` LOS churn), while `WorkoutClusterEngine.scoreClusters`/`calculateSimilarity` recomputed `samplePolylineStations(workoutPolyline)` `K` times per workout and re-decoded every cluster's `previewPaths` `N_workouts × N_clusters` times (`ATT-9019`, refining `REQ-MAP-022`, `REQ-MAP-068`, `REQ-UI-2789.3`, `REQ-SET-097.3`, `REQ-MIG-060`).
- **Description**:
  1. *Lite-Mode `PathPreviewMap` & Bounded Marker Reuse in `ClusterNamingDialog` (`REQ-MIG-062.1`)*: `ClusterNamingDialog` (`ImportBackupTabsScreen.kt`) SHALL replace its inline interactive `GoogleMap`, manual bounds/camera `LaunchedEffect`, and `DarkMapAntiFlashOverlay` with `PathPreviewMap` (`GoogleMapOptions().liteMode(true)` / inspection `Canvas` fallback), preserving track polyline rendering (`PreviewPolyline`), start/end/apex markers, localized marker titles, dark-mode styling, and queue re-framing. `createSensorMarker` (`MapUtils.kt`) SHALL cache non-null `BitmapDescriptor` results in a bounded thread-safe LRU cache keyed by `(iconResId, pinColorArgb, iconColorArgb, densityBits)` (never caching `null`) to eliminate redundant marker bitmap allocations across consecutive queue items.
  2. *Single-Pass Workout Station Sampling & Invalidated Cluster Preview Station Cache (`REQ-MIG-062.2`)*: `WorkoutClusterEngine.scoreClusters` (and `suggestCluster`/`getClusterScores` delegating to it) SHALL hoist `WorkoutClusterCorridorDetector.samplePolylineStations(workoutPolyline)` to execute at most once per call (`0` times if `workoutPolyline.isNullOrEmpty()` or no candidate cluster has `previewPaths`) and reuse decoded/sampled cluster preview stations from a thread-safe, generation-guarded bounded LRU `ClusterPreviewStationCache` (`WorkoutClusterCorridorDetector.kt`). The cache SHALL validate `previewPaths` equality on read and be explicitly invalidated on cluster insert/update/delete/clear mutations across `WorkoutClusterEngine` and `WorkoutClusterRepository`, preserving 100% identical similarity scores and zero thread-safety races.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-MAP-022`, `REQ-MAP-068`, `REQ-UI-2789.3`, `REQ-SET-097.3`, and `REQ-MIG-060`.
2. *Historical Origin & Commit Trace*: Inline `GoogleMap` in `ClusterNamingDialog` (`ATT-305`/`ATT-1579`/`ATT-2022`) predated `PathPreviewMap` `PreviewPolyline` (`ATT-6041`) and synchronous Lite-Mode bounds/retry (`ATT-8736`); corridor scoring was added inline in `ATT-5899`.
3. *Root Reason for Existing Formulation*: Preserved `CameraUpdateFactory` resilience, `isMapLoaded` queue stability (`ATT-2022`), and lossless `suggestCluster` / `scoreClusters` parity (`ATT-1133`, `REQ-MIG-029`).
4. *Preservation of Core Invariants*: All `ClusterNamingDialog` escape/label/selection contracts, `PathPreviewMap` multi-path/marker/anti-flash contracts, `WorkoutClusterEngine` public `@JvmOverloads` signatures and exact similarity scores, `WorkoutClusterEngine.kt <= 1,635` LoC with `0` `.ui.*` imports, and `ImportBackupTabsScreen.kt <= 1,500` LoC remain strictly intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* interactive cluster prompting is enabled and `ClusterNamingDialog` presents consecutive unmatched workouts, *When* the dialog renders the workout track and start/end/apex markers, *Then* it uses `PathPreviewMap` (Lite Mode) rather than a full interactive `GoogleMap` and reuses cached `BitmapDescriptor` markers without duplicate bitmap allocations.
• *Given* `scoreClusters` or `suggestCluster` evaluates `K` clusters against a non-empty `workoutPolyline` across multiple workouts, *When* similarity scores are calculated (and after a cluster is mutated), *Then* `samplePolylineStations(workoutPolyline)` runs at most once per call, cluster preview stations are cached/reused without repeated `PolyUtil.decode` calls, mutated clusters are invalidated without stale scores, and all similarity scores are 100% identical to uncached evaluation.

**Invariants**: `0` SQLite schema changes; `0` `strings*.xml` edits; identical `WorkoutClusterEngine` public `@JvmOverloads` signatures and exact similarity scores; `WorkoutClusterEngine.kt <= 1,635` LoC (`0` `.ui.*` imports); `ImportBackupTabsScreen.kt <= 1,500` LoC; `ArchitectureConformanceContractTest` passes 100%.

---

### REQ-EXP-050: Strava API v3 Activity Photo Download, Settings Toggle & Local Deduplication (`ATT-8100`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-050`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `StravaPhotoPreferences.kt`, `StravaSettingsDialog.kt`, `prefs_strava.xml`, `StravaActivityData.kt`, `WorkoutPhotoManager.kt`, `StravaUploader.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummary.kt`, `strings_export.xml`
- **Localization Parity**: `9 locales (values, de, es, fr, it, ja, nl, pl, pt)`
- **Rationale**: Complementing offline Strava archive import (`StravaBulkExportImporter.importActivityPhotos`), athletes who attach photos to activities on Strava need an opt-in setting to download activity photos via Strava API v3 (`GET /api/v3/activities/{id}/photos` / `photos_summary`) during `StravaUploader` synchronization while preserving strict privacy-by-default discarding (`REQ-EXP-013`) when disabled (`ATT-8100`, refining `REQ-EXP-013` and `REQ-DAT-038`).
- **Description**:
  1. *Opt-In Strava Settings Toggle & 9-Language Parity (`REQ-EXP-050.1`)*: `StravaPhotoPreferences` SHALL expose `SP_DOWNLOAD_STRAVA_PHOTOS = "downloadStravaPhotos"` (default `false`), null-safe `isDownloadEnabled(context)`, and `setDownloadEnabled(context, enabled)` (backed by `prefs_strava.xml`). `StravaSettingsDialog` SHALL render a localized switch (`R.string.strava_download_photos_title` / `R.string.strava_download_photos_desc` across all 9 `values*/strings_export.xml` locales) staged transactionally via `AppDialogActions.SaveCancel`.
  2. *API Photo Metadata Fetch & Resolution (`REQ-EXP-050.2`)*: When `StravaPhotoPreferences.isDownloadEnabled(context)` is `true`, `StravaUploader.doUpdate` SHALL query `GET /api/v3/activities/{id}/photos?size=2048&photo_sources=true` (skipping the request if `activityJSON` explicitly indicates zero photos; falling back to `photos_summary` if the `/photos` endpoint fails) and parse photo descriptors in-memory via `StravaActivityParser` (`unique_id`, highest-resolution `https://` URL rejecting cleartext `http://`, `caption`, `created_at`, `[lat, lng]` validated via `GeoUtils.isValidGpsCoordinate`). Photo download failures SHALL log a warning without failing `StravaUploader.doUpdate`, and image CDN downloads SHALL enforce HTTPS-only URLs, bounded `30 s` `callTimeout`, safe `uniqueId`/canonical-path bounds, `image/*` `Content-Type`, and SHALL NOT attach the Strava OAuth `Authorization` header.
  3. *Storage, EXIF/Timestamp/Coordinate Parity & Deduplication (`REQ-EXP-050.3`)*: Downloaded photos SHALL be stored in `WorkoutPhotoManager.getWorkoutPhotosDir(context, workoutId)` and registered in `workout_photos` via `WorkoutPhotoManager.registerPhotoFile` with EXIF extraction, `created_at`/workout-start timestamp fallback, Strava `[lat, lng]` or `WorkoutSamples.db` trackpoint coordinate interpolation, and `(0.0, 0.0)` Null-Island rejection. Pre-download deduplication (`strava_<uniqueId>.*` / `<uniqueId>.*` filename match or pre-existing local photo `takenAtMs` within `2,000 ms`) and post-download deduplication (SHA-256 content digest or EXIF `takenAtMs` within `2,000 ms`) SHALL prevent duplicate downloads/rows across repeated syncs, bulk imports, and local camera/gallery photos.
  4. *Privacy Guard When Disabled (`REQ-EXP-050.4`)*: When `StravaPhotoPreferences.isDownloadEnabled(context)` is `false`, `StravaUploader` SHALL NOT issue `/activities/{id}/photos` or image CDN requests, and `StravaActivityParser.minimize()` SHALL continue discarding all third-party `photos` and `photo_count` fields from `StravaUpload.db` (`REQ-EXP-013`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-EXP-013` (*Strava Activity Feedback Data Minimization*) and `REQ-DAT-038` (*Workout Photo Storage & EXIF Interpolation*). Targets `StravaPhotoPreferences.kt`, `StravaSettingsDialog.kt`, `StravaActivityData.kt`, `WorkoutPhotoManager.kt`, `StravaUploader.kt`, and `WorkoutDetailTabbedContent.kt` / `WorkoutSummary.kt`.
2. *Historical Origin & Commit Trace*: `REQ-EXP-013` (`ATT-1190`) stripped `photos` from `StravaUpload.db` v2 JSON; `REQ-DAT-038` (`ATT-43`) added `workout_photos`; `StravaBulkExportImporter.importActivityPhotos` imported offline ZIP media.
3. *Root Reason for Existing Formulation*: Prevented unbounded third-party social/photo JSON blobs from bloating `StravaUpload.db` and protected athlete privacy.
4. *Preservation of Core Invariants*: `StravaActivityParser.minimize()` v2 schema (`REQ-EXP-013`), `Bearer` token safety (`REQ-EXT-011.5`), and `(0.0, 0.0)` Null-Island rejection (`REQ-UI-448.4`) remain 100% invariant.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `downloadStravaPhotos` is toggled on and saved in `StravaSettingsDialog`, *When* `StravaUploader.doUpdate` runs for a synced/uploaded Strava activity with photos, *Then* photos are downloaded into `WorkoutPhotoManager.getWorkoutPhotosDir(context, workoutId)`, registered in `workout_photos` with EXIF/timestamp/coordinate handling, and deduplicated against existing local/bulk-imported/Strava photos.
• *Given* `downloadStravaPhotos` is disabled (default `false`), *When* `StravaUploader.doUpdate` or `StravaActivityParser.minimize` runs, *Then* zero `/photos` or CDN HTTP requests are sent and third-party photo fields remain discarded.

**Invariants**: `0` SQLite schema changes; `REQ-EXP-013` minimized `StravaUpload.db` schema unchanged; `0` `Bearer null` or CDN `Authorization` leaks; `9/9` locale parity (`TranslationParityTest` passes 100%).

---

### REQ-EXP-051: Native Binary FIT Pipeline for Strava Uploads, Creator Metadata & Legacy TCX Queue Fallback (`ATT-8082`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-051`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `FileFormat.java`, `ExportManager.java`, `FitFileWriter.kt`, `StravaUploader.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Migrating the Strava upload pipeline from legacy XML `.tcx` to native binary FIT 2.0 via `FitFileWriter.kt` preserves ambient temperature, L/R cycling pedal dynamics, `HrvMesg` RR intervals, Bike Radar developer fields, and exact `Sport`/`SubSport` enums; reduces payload sizes ~5–10× on mobile networks; replaces raw phone-model TCX creator strings with `"aTrainingTracker"` FIT creator metadata; and preserves pre-upgrade offline `.tcx` queues seamlessly (`ATT-8082`, refining `REQ-EXP-003`, `REQ-EXP-008`, `REQ-EXP-021`, `REQ-EXP-022`).
- **Description**:
  1. *`FileFormat.STRAVA` Binary FIT Extension & MIME Type (`REQ-EXP-051.1`)*: `FileFormat.STRAVA` SHALL define directory `"Strava"`, file ending `".fit"`, `isDerivedExportFile() == true`, and `getMimeType() == "application/vnd.ant.fit"`. `FileFormat.TCX` (`".tcx"`, `"application/vnd.garmin.tcx+xml"`) SHALL remain unchanged.
  2. *`ExportManager` FIT Routing & Residual Legacy `.tcx` Invalidation (`REQ-EXP-051.2`)*: `ExportManager.getExporter()` SHALL route `(ExportType.FILE, FileFormat.STRAVA)` to `FitFileWriter(context)` while keeping `(ExportType.COMMUNITY, FileFormat.STRAVA)` routed to `StravaUploader(context)`. `ExportManager.invalidateWorkoutExport(fileBaseName)` SHALL delete both `Strava/<fileBaseName>.fit` and any residual pre-upgrade `Strava/<fileBaseName>.tcx` while strictly preserving irreplaceable `files/raw_sensor/*` sidecars (`REQ-EXP-048.2`).
  3. *`FitFileWriter` Creator Metadata & Strava Selective-Upload Privacy (`REQ-EXP-051.3`)*: `FitFileWriter.kt` SHALL set `FileIdMesg.setProductName("aTrainingTracker")` and emit a creator `DeviceInfoMesg` (`timestamp = startDate`, `deviceIndex = DeviceIndex.CREATOR`, `manufacturer = Manufacturer.DEVELOPMENT`, `product = 1`, `serialNumber = 1L`, `productName = "aTrainingTracker"`, `softwareVersion` parsed from `BuildConfig.VERSION_NAME` clamped to `[0.0f, 655.34f]` for FIT `UINT16` `scale = 100`). When `exportInfo.fileFormat == FileFormat.STRAVA`, selective-upload opt-outs (`haveHR`/`havePower`/`haveCadence`/`haveAltitude`) SHALL also gate `HrvMesg`, cycling pedal dynamics, and corresponding `SessionMesg` summary fields without altering standard `FileFormat.FIT` exports.
  4. *`StravaUploader` FIT Multipart Upload & Pre-Upgrade Legacy `.tcx` Fallback (`REQ-EXP-051.4`)*: `StravaUploader.doExport()` SHALL prefer non-empty `Strava/<fileBaseName>.fit` and fall back to existing non-empty `Strava/<fileBaseName>.tcx` when `.fit` is absent so offline uploads queued before upgrading never fail. `StravaUploader.uploadToStrava()` SHALL submit multipart `data_type = "fit"` for `.fit` files and `data_type = "tcx"` when `file.name.endsWith(".tcx", ignoreCase = true)`, keeping all post-upload `doUpdate` metadata, radar summary, segment PR, and `ATT-8100` photo sync intact.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-EXP-022` (`FileFormat.STRAVA` MIME type), `REQ-EXP-008` / `REQ-EXP-021` (Strava upload format), and `REQ-EXP-003` (Strava selective upload) across `FileFormat.java`, `ExportManager.java`, `FitFileWriter.kt`, and `StravaUploader.kt`.
2. *Historical Origin & Commit Trace*: `REQ-EXP-022` (`ATT-4013`, `06990c88`), `REQ-EXP-008` (`ATT-902`/`ATT-1105`), `REQ-EXP-021` (`ATT-4012`), `FitFileWriter.kt` (`ATT-1827`/`ATT-7906`, `e40d6a85`).
3. *Root Reason for Existing Formulation*: `FileFormat.STRAVA` predated `FitFileWriter` and shared `TCXFileWriter` (`".tcx"`, `"application/vnd.garmin.tcx+xml"`, `data_type = "tcx"`).
4. *Preservation of Core Invariants*: `FileFormat.TCX` stays `.tcx` / `application/vnd.garmin.tcx+xml`; `BaseFileWriter.onFinished()` continues excluding `STRAVA` from public `Downloads/`; pre-upload duplicate discovery, retry/backoff, `doUpdate` metadata/radar/PR/`ATT-8100` photo sync, and `FitWorkoutParser` round-trip stay 100% invariant.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a finished workout scheduled for Strava upload, *When* `ExportManager` generates the export and `StravaUploader` uploads to `/api/v3/uploads`, *Then* `FitFileWriter` writes `Strava/<fileBaseName>.fit` and the multipart POST sends `data_type = "fit"`.
• *Given* a pre-upgrade queued `ExportInfo(base, STRAVA, COMMUNITY)` with only `Strava/<fileBaseName>.tcx` on disk, *When* `StravaUploader.doExport()` runs after upgrade, *Then* it resolves `Strava/<fileBaseName>.tcx` and sends `data_type = "tcx"` without failing.
• *Given* a `.fit` file exported by `FitFileWriter`, *When* decoded via Garmin FIT SDK `Decode`, *Then* `FileIdMesg.productName == "aTrainingTracker"`, creator `DeviceInfoMesg` carries `DeviceIndex.CREATOR`, `Manufacturer.DEVELOPMENT`, `productName == "aTrainingTracker"`, and bounded `softwareVersion`, `RecordMesg.altitude` is preserved, and Strava selective-upload opt-outs omit corresponding metrics.

**Invariants**: `FileFormat.TCX` unchanged; `BaseFileWriter.onFinished()` skips public `Downloads/` for `STRAVA`; `files/raw_sensor/*` preserved on invalidation (`REQ-EXP-048.2`); `0` SQLite/UI/`strings*.xml` edits; `FitFileWriter.kt` & `StravaUploader.kt` stay `< 1,500` LoC.

---

### REQ-DAT-051: Official Race Results Companion Table (`RaceResults`), Repository CRUD & Backup/FIT 2.0 Persistence (`ATT-9025`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-051`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RaceResultsSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `RaceResult.kt`, `RaceResultsStore.kt`, `WorkoutRepository.kt`, `ImportEngine.kt`, `FitRaceResultCodec.kt`, `FitFileWriter.kt`, `ParsedWorkoutData.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Flagging a workout as `Race` currently stores only a boolean alongside raw GPS/sensor metrics. Persisting official distances, official chip/gun times, placements, finisher counts, age groups, bib numbers, and results URLs in a normalized `RaceResults` companion table (`WorkoutSummaries.db` v33) with nullable `workout_id`, encapsulated repository CRUD, transactional cascade deletion, `.attbackup` backup/merge preservation, and Garmin FIT 2.0 developer fields `9..19` keeps routine `WorkoutSummaries` rows compact while guaranteeing durable round-trip persistence (`ATT-9025`, Epic `ATT-9024`, extending `REQ-DAT-036`, `REQ-DAT-049`, `REQ-DAT-050`, and `REQ-MIG-053`).
- **Description**:
  1. *SQLite `RaceResults` Schema (`DB_VERSION = 33`), `onCreate`/`onUpgrade` Parity & Transactional Cascade Delete (`REQ-DAT-051.1`)*: `RaceResultsSchema` (`database/`) SHALL define table `"RaceResults"` with columns `_id` (`INTEGER PRIMARY KEY AUTOINCREMENT`), `workout_id` (`INTEGER UNIQUE`, nullable), `bSport` (`TEXT`), `sportId` (`INTEGER`), `race_date` (`DATETIME`), `event_name` (`TEXT`), `distance_category` (`TEXT`), `official_distance_m` (`REAL`), `official_time_ms` (`INTEGER`), `place_overall` (`INTEGER`), `total_finishers` (`INTEGER`), `age_group` (`TEXT`), `place_age_group` (`INTEGER`), `total_age_group_finishers` (`INTEGER`), `place_gender` (`INTEGER`), `total_gender_finishers` (`INTEGER`), `bib_number` (`TEXT`), `results_url` (`TEXT`), plus index `idx_race_results_date` on `race_date`. `WorkoutSummariesDbHelper.DB_VERSION` SHALL increment from `32` to `33` (auto-synced in `DatabaseSchemaRegistry`). Both `onCreate` and idempotent `onUpgrade(oldVersion < 33)` SHALL execute identical `CREATE TABLE IF NOT EXISTS` and `CREATE INDEX IF NOT EXISTS` DDL. `WorkoutSummariesDatabaseManager.deleteWorkout(long)` SHALL explicitly delete linked `RaceResults` rows (`workout_id = ?`) inside its existing transaction, guaranteeing zero orphans across `WorkoutDeletionCoordinator` single and bulk deletes while preserving standalone `workout_id IS NULL` rows.
  2. *Domain Model & Encapsulated Repository CRUD (`REQ-DAT-051.2`)*: `ui/aftermath/RaceResult.kt` SHALL define immutable `data class RaceResult` covering all 18 fields with nullable optional fields defaulting to `null` and canonical `RaceDistanceCategory` keys (`5K`, `10K`, `HALF_MARATHON`, `MARATHON`, `CUSTOM`). `repositories/RaceResultsStore.kt` SHALL encapsulate SQLite reads/writes using `.use {}` cursors and explicit SQL `NULL` writes for unset optionals. `WorkoutRepository` SHALL expose `getRaceResultForWorkout(workoutId)`, `upsertRaceResult(raceResult)` (updating in-place by `workout_id` when non-null to preserve `_id`, or by `_id`/insert for standalone rows), `deleteRaceResultForWorkout(workoutId)`, and `getAllRaceResults()` (ordered `race_date DESC, _id DESC`) with zero public `*DatabaseManager`/`Cursor` getters (`Rule 81`).
  3. *`.attbackup` Preservation & Garmin FIT 2.0 Developer Fields `9..19` (`REQ-DAT-051.3`)*: Full `.attbackup` backup/restore (`BackupManager`/`MigrationEngine`) SHALL preserve `RaceResults` as part of `WorkoutSummaries.db`, and incremental `.attbackup` merge (`ImportEngine`) SHALL copy linked `RaceResults` rows (remapping `workout_id` and `sportId`, skipping cleanly on pre-v33 archives). Under `APP_METADATA_DEVELOPER_DATA_ID` (`developerDataIndex = 1`), `FitFileWriter` via `FitRaceResultCodec` SHALL emit `SessionMesg` developer fields sequentially from `9..19` ONLY for non-null values when a `RaceResult` exists: `9: official_distance_m` (`FLOAT64`), `10: official_time_ms` (`UINT32`), `11: distance_category` (`STRING`), `12: place_overall` (`UINT32`), `13: total_finishers` (`UINT32`), `14: age_group` (`STRING`), `15: place_age_group` (`UINT32`), `16: total_age_group_finishers` (`UINT32`), `17: place_gender` (`UINT32`), `18: total_gender_finishers` (`UINT32`), `19: bib_number` (`STRING`). Within `matchesAppId(..., APP_METADATA_DEVELOPER_DATA_ID)`, `FitWorkoutParser` SHALL decode fields `9..19` into `ParsedWorkoutData.raceResult` (`null` when absent), and `LegacyImportEngine.persistParsedWorkout` SHALL persist non-null `raceResult` via `workoutRepo.upsertRaceResult(...)`.
  4. *Backward Compatibility, SWE.2/SWE.3 Sync & Governance Invariants (`REQ-DAT-051.4`)*: Existing `WorkoutSummaries` rows, FIT fields `0..8` & radar index `0`, byte-identical non-race FIT exports, third-party FIT parsing (`raceResult == null`), `DatabaseSchemaRegistry` parity, `ArchitectureConformanceContractTest` layering & monolith LoC ceilings, and `docs/architecture.md` + `workout_repository.md` parity (`Rule 8.8`) MUST remain strictly satisfied.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Extends `REQ-DAT-036`, `REQ-DAT-049`, `REQ-DAT-050`, and `REQ-MIG-053` across `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `ImportEngine.kt`, `FitFileWriter.kt`, `FitWorkoutParser.kt`, `ParsedWorkoutData.kt`, and `LegacyImportEngine.kt`.
2. *Historical Origin & Commit Trace*: `ATT-2005` (`WorkoutSummaries.RACE` v23), `ATT-3904` (`cardio_power_dynamics` v29), `ATT-7747`/`ATT-8127` (FIT dev fields `0..7` & `APP_ID` scoping), `ATT-9607` (`d7711449`, cascade delete), `ATT-9021` (`6a491d84`, v32 + `is_epic` field `8`).
3. *Root Reason for Existing Formulation*: Companion tables keep `WorkoutSummaries` lean, explicit transactional deletes prevent SQLite orphans when `PRAGMA foreign_keys` is disabled, and `APP_METADATA_DEVELOPER_DATA_ID` isolates app FIT extensions.
4. *Preservation of Core Invariants*: Existing summaries & `RACE`/`EPIC` flags untouched; FIT fields `0..8` & radar index `0` untouched; non-race FIT files unchanged; third-party FIT files yield `raceResult == null`; standalone `workout_id IS NULL` rows survive unrelated workout deletions; `0` UI/strings edits; monolith LoC & layering ceilings preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an existing v32 `WorkoutSummaries.db` without `RaceResults`, *When* upgraded to v33, a `RaceResult` is linked to a workout, and the workout is deleted via `WorkoutDeletionCoordinator` / `deleteWorkout(workoutId)`, *Then* `RaceResults` matches fresh `onCreate` schema with zero impact on existing summaries, and deleting the workout cascade-deletes its linked `RaceResults` row cleanly (zero orphans).
• *Given* a workout flagged as `Race`, *When* a `RaceResult` (with optional fields populated or omitted) is upserted and queried via `WorkoutRepository`, *Then* all populated fields round-trip accurately and unset optional fields remain `null`.
• *Given* a workout with an attached `RaceResult`, *When* exported via FIT (`FitFileWriter` fields `9..19`) and re-imported via `FitWorkoutParser` + `LegacyImportEngine`, or backed up/restored via `.attbackup`, *Then* core official race metadata is preserved accurately without colliding with existing dev fields `0..8`.

**Invariants**: `onCreate` == `onUpgrade` SQLite parity; `DatabaseSchemaRegistry` == `DB_VERSION` (`33`); transactional `RaceResults` cascade delete; FIT fields `0..8` & radar index `0` untouched; `0` UI/strings edits; `ArchitectureConformanceContractTest` & `DetailedDesignParityContractTest` pass 100%.

---

### REQ-EXP-052: `:app:replayRawTelemetry` Runtime Jar Dependency & Live-EKF Barometer Bucketing / Ascent Hysteresis Parity (`ATT-9711`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-052`
- **System Requirement(s)**: `SYSREQ-TRK-010`, `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `app/build.gradle`, `OfflineReplayModels.kt`, `OfflineTelemetryReplayHarness.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Under AGP 9.0, `:app:replayRawTelemetry` resolves `testDebugUnitTest.classpath` via `runtime_app_classes_jar/debug/bundleDebugClassesToRuntimeJar/classes.jar`, so omitting `bundleDebugClassesToRuntimeJar` runs stale production bytecode; simultaneously, feeding un-bucketed ~13-Hz raw barometer rows and zero-hysteresis micro-delta ascent into `OfflineTelemetryReplayHarness` diverges sharply from live `AltitudeAndSlopeDevice_ATTFused` (`REQ-FIL-020.2`, `REQ-FIL-026.1`, `REQ-FIL-037.1`, `REQ-FIL-040.1`, `REQ-FIL-040.3`), inflating flat-walk ascent 5–15× (`ATT-9711`, refining `REQ-EXP-046`).
- **Description**:
  1. *AGP 9.0 Runtime Jar Dependency (`REQ-EXP-052.1`)*: `tasks.register("replayRawTelemetry", JavaExec)` in `app/build.gradle` SHALL depend on `"bundleDebugClassesToRuntimeJar"` alongside existing Kotlin/Java compile and resource tasks so edits in `app/src/main/` are always repackaged before CLI replay executes, while remaining lazy and never depending on `testDebugUnitTest`.
  2. *1-Hz Barometric Bucketing, Slew Filtering, Adaptive Carriage Variance & Standstill Pinning (`REQ-EXP-052.2`)*: `OfflineTelemetryReplayHarness` SHALL aggregate `PhoneRawChannel.BARO` via pure-Kotlin `BarometricBucketDispersion` (`BARO_AGGREGATION_WINDOW_MS = 950L`, `> 3_000L` ms gap reset, immediate first-sample init, 1-Hz `emitUpToSecond` tail flush), apply adaptive carriage `rBaroM2` (`alpha = 0.35`, floor `0.1`, preserving non-default `ReplayConfig.altitudeRBaro` overrides) + `BarometricAltitudeFilter.filterSlewOnly(...)`, align `ReplayConfig.altitudeRGps` default to `KinematicAltitudeSlopeEkf.DEFAULT_VAR_GPS` (`64.0`), pass `varBaro = effectiveRBaro + max(0.0, dispersionVarM2)` and `isStandstill = currentMode.profile.forceStationaryPinning || speed < altitudeEkf.standstillSpeedThresholdMps` to `altitudeEkf.updateBarometer(...)` (pinning `advanceAltitudePredict` & ERTS speed to `0.0` during `forceStationaryPinning`), feed the 1-Hz slew-filtered baro altitude into ERTS `rawAltitude1Hz`, and gate both `lastGnssAlt` and `altitudeEkf.updateReferenceAltitude(...)` on `accValid && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS && alt.isFinite()`.
  3. *2.0 m Ascent/Descent Anchor Deadband, Re-Anchor Reset & Startup Grace (`REQ-EXP-052.3`)*: `OfflineTelemetryReplayHarness.recordEkfAltitude()` SHALL defer unanchored 3-state ascent/descent accumulation for `STARTUP_REFERENCE_GRACE_MS = 5_000L`, reset its anchor whenever `updateReferenceAltitude(...)` returns `true` (`reanchored`), and accumulate `ekfAscentM` / `ekfDescentM` strictly via the `2.0 m` anchor hysteresis deadband (`ExtendedRtsAltitudeSlopeSmoother.ASCENT_DESCENT_HYSTERESIS_METERS`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-EXP-046` (`ATT-9349`) across `app/build.gradle` and `OfflineTelemetryReplayHarness.kt`, mirroring `REQ-FIL-020.2`, `REQ-FIL-026.1`, `REQ-FIL-040.1`, and `REQ-FIL-040.3`.
2. *Historical Origin & Commit Trace*: `0db0b557` (`ATT-9349`), `c812c7fa` (`ATT-9604`), `ad12299e` (`ATT-9602`), `af962a05` (`ATT-9712`).
3. *Root Reason for Existing Formulation**: Initial replay loop predated `ATT-9602` `BarometricBucketDispersion` and assumed `compileDebugKotlin` populated AGP 9.0 `testDebugUnitTest.classpath`.
4. *Preservation of Core Invariants*: Pure-JVM execution (`0` Robolectric), bit-exact determinism, `0` `app/src/main/` / APK changes, lazy `:app:replayRawTelemetry` without triggering `testDebugUnitTest`, and intact `ReplayConfig` sweeps & JSON/CSV schemas.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `app/build.gradle` registers `:app:replayRawTelemetry`, *When* executing `:app:replayRawTelemetry` after editing `app/src/main/`, *Then* `:app:bundleDebugClassesToRuntimeJar` runs prior to replay without triggering `testDebugUnitTest`.
• *Given* a 13-Hz synthetic flat walk with ±1.2 m pocket-compression barometer jitter and stationary indoor stop, *When* replayed via `OfflineTelemetryReplayHarness`, *Then* barometer ingestion runs at ~1 Hz with dispersion variance inflation, slew limiting, and standstill pinning (`0.0 m` phantom EKF/ERTS ascent).
• *Given* a synthetic startup QNH offset + ±0.8 m ripples + `+12 m` climb and archived Pixel 10 sessions (`2026-11-22_081402`, `2026-11-23_093732`, `2026-11-23_171814`, `2026-11-23_182416`), *When* replayed, *Then* startup re-anchoring and sub-2.0 m ripples add `0.0 m` ascent and all 4 sessions pass `.truth.json` ascent bounds.

**Invariants**: `0` `app/src/main/` edits; pure-JVM (`0` Robolectric); bit-exact determinism; lazy `:app:replayRawTelemetry` (`0` `testDebugUnitTest` execution); `0` UI/`strings*.xml` edits.

---

### REQ-DAT-052: Historical MMP PR Benchmarks Persistence (`POWER_PEAK_5S/1M/5M/20M`), Spike Rejection & Idempotent Background Backfill (`ATT-9720`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-052`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PowerPhysiologyCalculator.kt`, `WorkoutExportHeader.kt`, `PostWorkoutFinalizer.kt`, `LegacyImportEngine.kt`, `DatabaseBackfillManager.kt`, `SettingsDataStore.kt`, `MigrationEngine.kt`, `ImportEngine.kt`, `WorkoutRepository.kt`, `MainActivityWithNavigation.kt`, `WorkoutSummariesDatabaseManager.java`, `TrackingViewModel.kt`, `WorkoutMmpBenchmarkQueries.kt`, `AthleteMmpBenchmarkQueries.kt`, `WorkoutTimestampParser.kt`, `WorkoutCropExtremaRecomputer.kt`, `WorkoutSensorMergeEngine.kt`, `AthleteProfileViewModel.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: `WorkoutSummariesDatabaseManager.getHistoricalPowerBenchmarks()` queries `ExtremumValues` for `POWER_PEAK_5S`, `POWER_PEAK_1M`, `POWER_PEAK_5M`, and `POWER_PEAK_20M` to render the dashed lifetime PR reference curve and breakthrough badges in `LiveMmpCurveChart` (`REQ-TRK-058.6`), yet neither `PostWorkoutFinalizer` nor `LegacyImportEngine` persists these extrema and legacy power workouts have never been backfilled, leaving 0 rows across 680 real cycling power workouts on Pixel 10 while corrupted sensor spikes (`15126 W`) can pollute historical extrema (`ATT-9720`, fulfilling `REQ-TRK-058.6` and aligning with `REQ-MIG-039.4`, `REQ-MIG-046.3`, `REQ-DAT-049.3`).
- **Description**:
  1. *Shared Pure-Kotlin Gap-Safe & Timestamp-Aware Full-Window MMP Peak Extractor (`REQ-DAT-052.1`)*: `PowerPhysiologyCalculator` (`physiology/`, pure JVM) SHALL define `MAX_PLAUSIBLE_POWER_WATTS = 2500.0`, `DEFAULT_MMP_MAX_GAP_SECONDS = 15L`, and `computeMmpPeakPowers(powerSamplesWatts: List<Double?>, sampleIntervalSec: Double = 1.0, timestampsSec: List<Long?> = emptyList(), maxGapSec: Long = DEFAULT_MMP_MAX_GAP_SECONDS): Map<SensorType, Double>` for `POWER_PEAK_5S` (`5 s`), `POWER_PEAK_1M` (`60 s`), `POWER_PEAK_5M` (`300 s`), and `POWER_PEAK_20M` (`1200 s`). It SHALL NOT collapse streams via `mapNotNull`: `null`/non-finite/`< 0.0`/`> 2500.0` samples SHALL preserve their slot as `0.0 W` without counting as valid power (preventing gap-stitching of non-adjacent sprints), while valid `0.0 W` coasting stays in-place. In fixed-rate mode it uses drift-free $O(N)$ prefix sums strictly over full windows (`n >= requiredSamples`, `> 0` positive samples); in timestamp-aware mode (`ORDER BY _id ASC` projecting `(time, POWER)`) it splits contiguous segments on `null`/non-monotonic/`dt > maxGapSec` gaps in $O(N)$ time & memory (zero unbounded allocation on corrupt dates) and evaluates exact two-pointer time-weighted sliding windows for variable-interval Smart Recording (`3–9 s`) and auto-pause resilience, emitting entries strictly when `0.0 < peakWatts <= 2500.0`.
  2. *Live Workout Finalization Persistence & `AccumulatedSensors` Parity (`REQ-DAT-052.2`)*: `PostWorkoutFinalizer.finalizeLiveSession()` Stage 3 SHALL compute `computeMmpPeakPowers(powerSamples, timestampsSec = samples.timestampsSec)`, persist each emitted benchmark (`ExtremaType.MAX`) via `repository.updateExtremaValue(...)`, and register persisted `POWER_PEAK_*` types in `finalizedPowerAndLineSensors` for `AccumulatedSensors` upsert.
  3. *Import Persistence & `AccumulatedSensors` Parity (`REQ-DAT-052.3`)*: `LegacyImportEngine.recalculateStats()` (shared by FIT, TCX, GPX, Strava Bulk Export, AutoImport, and Cloud Recovery) SHALL compute `computeMmpPeakPowers(powerSamples, timestampsSec = samples.timestampsSec)`, persist each emitted benchmark (`ExtremaType.MAX`) via `workoutRepo.updateExtremaValue(...)`, upsert `workoutRepo.addAccumulatedSensorTypes(workoutId, peaks.keys)`, and call `workoutRepo.notifyHistoricalPowerBenchmarksUpdated(workoutId)` when `>= 1` peak is persisted.
  4. *Idempotent Crash-Safe Batched Background Backfill, Restore Re-Trigger & Reactive Cockpit Refresh (`REQ-DAT-052.4`, `ATT-9911`)*: `SettingsDataStore` SHALL persist `KEY_HISTORICAL_POWER_PEAK_BACKFILL_V2` (`booleanPreferencesKey("historical_power_peak_backfill_v2")`, default `false`, superseding `V1`). `DatabaseBackfillManager` SHALL provide `suspend fun backfillHistoricalPowerPeaksIfPending(...)` (`Dispatchers.IO`, rethrowing `CancellationException`, re-entry-guarded via `AtomicBoolean`, O(1) DataStore bypass, setting flag `true` strictly on clean scan) and synchronous SQLite core `backfillHistoricalPowerPeaksSynchronous(...)` (zero `runBlocking` DataStore calls). The scan targets workouts with non-empty `fileBaseName` missing any valid `ExtremaType.MAX` row among `POWER_PEAK_5S/1M/5M/20M` (`COUNT(DISTINCT sensorType) < 4` with `0 < CAST(value AS REAL) <= 2500`, `ORDER BY w._id ASC`), resolves sample tables case-insensitively (`String.CASE_INSENSITIVE_ORDER`), isolates `getTableName` (`> 64`-char `IllegalArgumentException`) per workout, fast-probes `POWER > 0 AND POWER <= 2500 LIMIT 1`, reads projected `(TRIM(time), POWER)` `ORDER BY _id ASC` with `.use {}` cursors, upserts only missing `POWER_PEAK_*` `ExtremaType.MAX` + `AccumulatedSensors` in batched transactions (`BATCH_SIZE = 25`, preserving pre-existing `MAX` peaks idempotently), and invokes `onBenchmarksUpdated` (`0` upward `database -> ui` imports). Startup execution SHALL trigger from `MainActivityWithNavigation.onCreate()` (`lifecycleScope.launch(ioDispatcher)`) calling `WorkoutRepository.triggerHistoricalPowerPeakBackfillIfPending()` (NOT `WorkoutRepository.init`, keeping Robolectric tests isolated; `WorkoutRepository.resetForTesting()` cancels `INSTANCE?.job`), emitting `WorkoutMutationEvent.Finalized(-1L)` when `>= 1` workout updates. `.attbackup` restore (`MigrationEngine`) and incremental merge (`ImportEngine`) SHALL trigger `markHistoricalPowerPeakBackfillRequiredAfterRestore`. `TrackingViewModel.refreshHistoricalPowerBenchmarks()` SHALL immediately push refreshed `mmpReferencePoints` and `mmpCurveData.referencePoints` into `_uiState` (keeping existing `@Volatile` and `<= 1,500` LoC), and `AthleteProfileViewModel.FinishedWorkoutSyncKey` SHALL include `excludeFromPrs` so PR-exclusion mutations always trigger analytics reload.
  5. *Defense-in-Depth Outlier Guard & Single-Workout / Longitudinal Parity (`REQ-DAT-052.5`, `ATT-9911`)*: `WorkoutSummariesDatabaseManager.getHistoricalPowerBenchmarks()`, `WorkoutMmpBenchmarkQueries`, and `AthleteMmpBenchmarkQueries` SHALL filter `extremumType = 'MAX' AND CAST(value AS REAL) > 0` with duration ceilings (`<= 2500/1200/700/600 W` for PRs, `<= 2500 W` for single-session peaks), `ORDER BY CAST(e.value AS REAL) DESC`, and `strftime('%s', TRIM(w.timeStart))`. Whenever `WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot` reads samples for an empty or partial `persistedPeaks` workout, it SHALL fill missing durations into `sessionPeaks` (preserving existing `MAX` peaks), best-effort persist missing `POWER_PEAK_*` (`MAX`) + `AccumulatedSensors` rows (`healedPersistedPeaks = true`), and notify via `WorkoutRepository.notifyHistoricalPowerBenchmarksUpdated(workoutId)`. `WorkoutRepository.parseTimestampOffset` and `WorkoutCropExtremaRecomputer.parseUtcMillis` SHALL route through `WorkoutTimestampParser.parseIsoToEpochMillis` for ISO `'Z'`/`.SSS`/offset parity, and `WorkoutSensorMergeEngine` SHALL emit `notifyHistoricalPowerBenchmarksUpdated` after persisting merged MMP peaks.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Extends `REQ-TRK-058.6`, `REQ-MIG-039.4`, `REQ-MIG-046.3`, and `REQ-DAT-049.3` across `PowerPhysiologyCalculator.kt`, `PostWorkoutFinalizer.kt`, `LegacyImportEngine.kt`, `DatabaseBackfillManager.kt`, `SettingsDataStore.kt`, `WorkoutRepository.kt`, `WorkoutSummariesDatabaseManager.java`, and `TrackingViewModel.kt`.
2. *Historical Origin & Commit Trace*: `ATT-1298`, `ATT-6688` (`REQ-TRK-058.6`), `ATT-3860` (`REQ-MIG-039.4`), `ATT-4009` (`REQ-MIG-046.3`), `ATT-9607` (`REQ-DAT-049.3`).
3. *Root Reason for Existing Formulation*: `ATT-6688` built the PR query/overlay assuming `POWER_PEAK_*` rows existed; live `SlidingWindowPowerAccumulator` deliberately retains warm-up averages (`Rule 40`) unsuitable for persisted full-window PRs.
4. *Preservation of Core Invariants*: Live `SlidingWindowPowerAccumulator` warm-up semantics unchanged; `WorkoutSummaries.db` remains `DB_VERSION = 33`; passive `onOpen()`; zero upward `database -> ui` imports; pure-JVM `physiology/`; `REQ-STB-020.4` 1-Hz isolation; all monolith LoC ceilings (`TrackingViewModel.kt <= 1,500`) preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a completed 25-minute cycling workout with valid 1-Hz power samples, *When* `PostWorkoutFinalizer.finalizeLiveSession()` executes, *Then* `POWER_PEAK_5S`, `POWER_PEAK_1M`, `POWER_PEAK_5M`, and `POWER_PEAK_20M` (`ExtremaType.MAX`) are persisted in `ExtremumValues` and `AccumulatedSensors` (while a 10-minute ride omits `POWER_PEAK_20M`).
• *Given* an imported FIT/Strava workout containing a synthetic `15000 W` glitch alongside steady `300 W` pedaling, *When* `LegacyImportEngine` imports it, *Then* the glitch is ignored and plausible `POWER_PEAK_5S..20M` extrema (`~300 W`) are persisted.
• *Given* an existing DB with historical cycling power workouts lacking `POWER_PEAK_*` rows, *When* the one-time background backfill runs, *Then* `getHistoricalPowerBenchmarks()` returns accurate lifetime PRs, `workoutMutationEvents` updates `TrackingViewModel._uiState` immediately, and subsequent launches skip DB scans without duplicating rows.
• *Given* `ExtremumValues` containing both `15126.0 W` and `920.0 W` for `POWER_PEAK_5S`, *When* `getHistoricalPowerBenchmarks()` executes, *Then* `920.0 W` is returned (corrupted spike ignored without shadowing valid PR).

**Invariants**: `DB_VERSION = 33` unchanged; passive `onOpen()`; `0` upward `database -> ui` imports; pure-JVM `physiology/`; `0` UI/`strings*.xml` edits; monolith LoC ceilings preserved; `SlidingWindowPowerAccumulator` warm-up semantics unchanged.

---

### REQ-EXP-053: Multi-Device Polar Raw Telemetry Stream Isolation, Hardware Clock-Jump Re-Anchoring & Metadata Enrichment (`ATT-9752`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-053`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-010`, `SYSREQ-DEX-001`, `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarRawMetadata.kt`, `RawTelemetryRow.kt`, `PolarRawTelemetryRecorder.kt`, `PolarRawTelemetryReader.kt`, `PolarRawSidecarRecovery.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `PolarOfflineCapabilityStore.kt`, `BluetoothConstants.java`, `DropboxUploader.java`, `OfflineTelemetryReplayHarness.kt`, `docs/architecture.md`, `docs/architecture/detailed_design/my_btle_device.md`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Live dual-sensor Polar H10 + Verity Sense streaming (`2026-11-26_162202.polar_raw.csv.gz`) exposed three compounding defects: (1) H10 mid-stream `setLocalTime` +7.9-year clock jump permanently corrupted `elapsedMs` across `655,209` `ACC` rows; (2) shared single-device clock anchors + missing `deviceId` interleaved H10 (CET) and Verity Sense (UTC, 1-hour skew) with `3,453` backward jumps and unattributed `2.00 Hz` `HR`; (3) eager `# metadata:` emission in `start()` left `sensorModel`, `firmwareVersion`, `accRateHz`, and `gyroRateHz` blank (`ATT-9752`, refining `REQ-SET-117.1`/`.2`, `REQ-STB-023.4`, `REQ-STB-025.2`, `REQ-EXP-045.3`, and `REQ-EXP-046.1`/`.2`).
- **Description**:
  1. *Per-Device Hardware Clock Anchors & Discontinuity Re-Anchoring (`REQ-EXP-053.1`)*: `PolarRawTelemetryRecorder` SHALL isolate clock anchors per `(deviceId, channel)` via a `ConcurrentHashMap<String, DeviceClockState>` holding 4 atomic `ChannelClockAnchor`s (`acc`, `gyro`, `hr`, `rr`) with zero per-frame key allocation. `ChannelClockAnchor` SHALL detect backward jumps (`hwNs < lastHwNs`), implausible forward jumps (`stepHwMs - stepWallMs > 5_000 ms`, overflow-safe ms deltas), and stalled hardware clock gaps (`stepWallMs - stepHwMs > 15_000 ms`), atomically re-anchoring to `maxOf(lastElapsedMs, wallElapsedMs)` so every `(deviceId, channel)` stream remains strictly monotonic within `[0, sessionDurationMs + tolerance]` across instant jumps and linearly interpolated `setLocalTime` ramps while preserving sub-ms hardware deltas during normal BLE bursts and synthetic fast-forward unit/stress tests.
  2. *Schema v2 `deviceId` Attribution & Pure-JVM Backward-Compatible Reader (`REQ-EXP-053.2`)*: `RawTelemetryRow` SHALL add default-valued `deviceId: String = ""` (sanitized against `,`/`\r`/`\n`/`"`), `CSV_HEADER_V2` (`...,rr_ms,deviceId`, 12 columns), and `appendCsvLine(sb, includeDeviceIdColumn = deviceId.isNotEmpty())` (preserving 11-column `REQ-STB-023.4` parity when `deviceId == ""` and zero `String.format` allocations). `PolarRawTelemetryRecorder` SHALL write `CSV_HEADER_V2` and uniform 12-column rows for all channels (`ACC`, `GYRO`, `HR`, `RR`). `PolarOnlineStreamingBridge.ImuFrameListener` SHALL add default `onRrSample(polarId, event)` dispatched from `dispatchRrBeat()` (removing raw `RrBeatListener` registration for the recorder) so live `RR` rows carry exact `polarId` while `PolarRawTelemetryRecorder.onRrBeat()` stays compatible. Pure-JVM `PolarRawTelemetryReader` (zero `android.*`/`org.json.*`) SHALL parse both legacy 11-column v1 (`deviceId == ""`) and 12-column v2 sidecars losslessly.
  3. *Lazy Open, DIS `0x2A26` Firmware Capture & Live-Enriched Multi-Device Metadata (`REQ-EXP-053.3`)*: `PolarRawMetadata` (pure JVM) SHALL support optional `devices: List<PolarRawDeviceMetadata> = emptyList()` (omitted from JSON when empty for v1 parity; round-tripped when non-empty). `BluetoothConstants` / `PolarOfflineCapabilityStore` / `PolarPmdStreamCoordinator.recordDisCharacteristic()` SHALL persist DIS `0x2A26` firmware revision, and `PolarOnlineStreamingBridge` SHALL track `activeGyroSampleRateHz` and push `PolarRawDeviceMetadata` on attach, connect, DIS update, and ACC/GYRO rate resolution. `PolarRawTelemetryRecorder` SHALL open `tempFile` lazily on first drained row (or salvage on resume) using `GZIPOutputStream(..., syncFlush = true)` with periodic flush (`256` rows / `5 s`), emit populated `# metadata:` at line 1, and emit updated inline `# metadata:` lines whenever `metadataGeneration` advances; `PolarRawTelemetryReader` SHALL apply the latest valid `# metadata:` snapshot.
  4. *Crash-Recovery v1/v2 Salvage, Replay Routing & `DropboxUploader` Parity (`REQ-EXP-053.4`)*: `PolarRawSidecarRecovery.salvageIntoWriter()` SHALL accept v1 and v2 rows, normalize salvaged rows to uniform 12-column v2 under `CSV_HEADER_V2`, preserve mid-stream `# metadata:` updates, and return salvaged `maxElapsedMs` floors so resumed sessions never step `elapsedMs` backward. `OfflineTelemetryReplayHarness` SHALL route v2 multi-device rows per `row.deviceId` via `metadata.devices` (with `GYRO` and v1 fallback). `DropboxUploader.doExport()` SHALL report all uploaded `RAW_SENSOR` paths joined with `", "` (matching `GoogleDriveUploader`), keeping single-file output identical.
  5. *Protected Boundaries, LoC Ceilings & SWE.2/SWE.3 Sync (`REQ-EXP-053.5`)*: Keep `PolarOnlineStreamingBridge.kt <= 1,490 / 1,500` LoC with unchanged pinned public JVM signatures (`InterfaceSignatureDriftContractTest`); preserve `Channel(8192, DROP_OLDEST)`, `onUndeliveredElement`, `scope.cancel()`, empty-session discard (`0` orphans), canonical `<fileBaseName>.polar_raw.csv.gz` path, and 60-min bounded heap (`< 32 MB`); update `docs/architecture.md` and `docs/architecture/detailed_design/my_btle_device.md` (`REQ-PRO-114`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-SET-117.1`/`.2` (`PolarRawTelemetryRecorder.kt`, `PolarRawTelemetryReader.kt`), `REQ-STB-023.4` (`RawTelemetryRow.kt`), `REQ-STB-025.2` (`PolarRawSidecarRecovery.kt`), `REQ-EXP-045.3` (`DropboxUploader.java`), and `REQ-EXP-046.1`/`.2` (`PolarRawMetadata.kt`, `OfflineTelemetryReplayHarness.kt`).
2. *Historical Origin & Commit Trace*: `e8735fcb` (`ATT-8019`), `11778211`, `f8c03d6f` (`ATT-9343`), `4d741c1d` (`ATT-9344`), `b0bf0bc1` (`ATT-9348`), `0db0b557` (`ATT-9349`).
3. *Root Reason for Existing Formulation*: Initial single-sensor sidecar schema and eager header write assumed one Polar sensor with a monotonic pre-synced clock and static startup metadata.
4. *Preservation of Core Invariants*: Canonical `.polar_raw.csv.gz` path, empty-session discard, `Channel(8192, DROP_OLDEST)` flat heap, pure-JVM reader/metadata, full v1 archive readability, `PolarOnlineStreamingBridge.kt <= 1,490/1,500` LoC, and zero DB/UI/string changes stay intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a Polar H10 stream jumping from `599.6e15 ns` to `849.025e15 ns` (instant or 72 interpolated `+6.56e15 ns` steps) or resetting backward, *When* recorded by `PolarRawTelemetryRecorder`, *Then* every `elapsedMs` stays monotonic within `[0, sessionDurationMs + tolerance]` with zero multi-year jumps and resumes smooth hardware deltas post-sync.
• *Given* Polar H10 (CET) and Verity Sense (UTC, `-1 h` skew) streaming `ACC`/`GYRO`/`HR`/`RR` concurrently, *When* recorded and parsed by `PolarRawTelemetryReader`, *Then* every row carries exact `deviceId`, per-device `elapsedMs` is strictly monotonic with zero cross-device backward jumps, and `OfflineTelemetryReplayHarness` routes each sensor's rows accurately.
• *Given* single- or multi-device sessions with DIS `0x2A26` firmware & ACC/GYRO rate resolution, truncated `.tmp` salvage, legacy v1 sidecars, and multi-file Dropbox `RAW_SENSOR` export, *When* finalized/salvaged/parsed/uploaded, *Then* metadata accurately captures sensor model(s), firmware, and rates, v1 archives parse identically, crash salvage preserves monotonicity and metadata, and `DropboxUploader` lists all uploaded paths joined by `", "`.

**Invariants**: Canonical `.polar_raw.csv.gz` filename; pure-JVM zero-`android.*`/zero-`org.json.*` `PolarRawMetadata`/`PolarRawTelemetryReader`; full v1 backward compatibility; `Channel(8192, DROP_OLDEST)` + `scope.cancel()` + empty-session discard; `PolarOnlineStreamingBridge.kt <= 1,490/1,500` LoC; `0` DB schema or `strings*.xml` edits.

### REQ-MIG-063: Duplicate Workout Missing Sensor Stream & RR Interval Merge [Verified]
- **Tests**: `TST-MIG-063`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `FitWorkoutParser.kt`, `WorkoutSensorMergeRepository.kt`, `WorkoutSensorMergeEngine.kt`, `ExistingWorkoutsSnapshot.kt`, `LegacyImportEngine.kt`, `BulkImportBatchContext.kt`, `BackupRestoreViewModel.kt`, `StravaBulkExportImporter.kt`, `AutoImportManager.kt`, `strings.xml`, `strings_auto_import.xml`
- **Rationale**: Duplicate workout imports (FIT, TCX, GPX, Strava bulk ZIP, Dropbox/Google Drive recovery, cloud auto-import) previously hard-skipped incoming files (`DUPLICATE_SKIPPED`), discarding complementary sensor streams (e.g., Power, Cadence, GPS, Cycling/Running Dynamics, Radar, RR/HRV intervals) from dual-device recordings (`ATT-9778`, extending `REQ-MIG-031` and `REQ-MIG-050`).
- **Description**: The system SHALL automatically merge strictly missing sensor streams and missing RR intervals into matched finished workouts while preserving existing telemetry and user-curated metadata:
1. *UTC FIT Parity, Format-Aware Fast-Skip & Finished-Workout Duplicate Resolution (`REQ-MIG-063.1`)*:
• `FitWorkoutParser` SHALL format all FIT timestamps in explicit UTC (`TimeZone.getTimeZone("UTC")`) so non-UTC devices align deterministically with TCX/GPX/`WorkoutSamples.db`.
• `ExistingWorkoutsSnapshot` SHALL track `WorkoutSource` per normalized `fileBaseName` and Strava `activityId` (cross-DB in-memory join, `< 3 ms`) and expose `canFastSkip(baseFileName, incomingSource, stravaActivityId)` (with `StravaBulkExportImporter` resolving `WorkoutParser.forFormat(filename)?.workoutSource` pre-stream): fast-skipping in O(1) only when stored `WorkoutSource == incomingSource` (or legacy sourceless constructor), while passing cross-format duplicates (e.g., `.fit` over `TCX`/`GPX`/`TRACKED`) through to merge evaluation.
• Explicit single-file imports (`importWorkoutFileResult`) SHALL NOT filename-skip prior to parsing.
• Inside `LegacyImportEngine.importMutex.withLock`, `WorkoutSensorMergeRepository.findMatchingWorkout` SHALL resolve finished (`FINISHED = 1`) duplicate targets by `fileBaseName` (case-insensitive), exact `timeStart`, or same `BSportType` within `±180 s`, never mutating unfinished live `TrackerService` workouts (`REQ-STB-020.4`).
2. *All-or-Nothing Missing Stream Detection, `ALTER TABLE`, `±2 s` UTC Alignment & Zero-Write No-Op (`REQ-MIG-063.2`)*:
• `WorkoutSensorMergeEngine` SHALL detect eligible sensor streams (`LATITUDE`+`LONGITUDE` as an atomic pair, `ALTITUDE`, `HR`, `POWER`, `CADENCE`, `SPEED_mps`, `DISTANCE_m`, cycling/running dynamics, `TEMPERATURE`, `RADAR_*`, etc.; excluding structural/timeline columns `TIME_*`, `LAP_NR`, `SENSORS`, `ACCUMULATED_SENSORS`, `PHONE_BATTERY`, `BATTERY_REMAINING_TIME`, `LINE_DISTANCE_m`) having **zero** non-null values in the existing `WorkoutSamples.db` table. Partially populated streams (`>= 1` non-null value) MUST NOT be modified or gap-filled.
• Incoming samples SHALL align strictly onto existing sample rows by nearest UTC `time` within `±2,000 ms` (deterministic tie-break to earlier sample; zero interpolation; zero row insert/delete; Null-Island `(0.0, 0.0)` rejected).
• If no missing columns exist OR zero incoming samples match within `±2 s` (and no overlapping missing RR beats qualify), the engine SHALL execute zero DB writes and return `ImportStatus.DUPLICATE_SKIPPED`.
3. *Atomic Sample & RR/HRV Persistence, HRV Column Provisioning & Cross-DB Rollback (`REQ-MIG-063.3`)*:
• Under `importMutex`, `WorkoutSensorMergeRepository` SHALL use pre-quoted `getTableName(baseFileName)` verbatim, add absent `SensorType` columns via `ALTER TABLE ADD COLUMN` (`INTEGER -> int`, `DOUBLE -> real`, `STRING -> text`), and `UPDATE` matched rows by `_id` within a single `WorkoutSamples.db` SQLite transaction.
• When `WorkoutRrRepository.hasIntervalsForWorkoutBlocking(workoutId)` is `false` and the incoming workout carries overlapping RR beats (`parsedRrBeats` / `rawRrIntervals`), `HRV_DFA_A1`, `HRV_RMSSD`, and `HRV_ARTIFACT_RATE` (`real`) SHALL be provisioned via `SqliteSchemaUtils.addColumnIfNotExists` prior to inserting reconstructed `WorkoutRrInterval` rows into `WorkoutRr.db` and invoking `HrvPostWorkoutRecomputer.recomputeWorkout`. If RR insertion fails after sample updates commit, newly written sample columns SHALL be rolled back to `NULL`.
4. *Persisted-Row Analytics, Metadata-Preserving GPS/Cluster/Export Invalidation & Cache Resync (`REQ-MIG-063.4`)*:
• All user-curated metadata (`workoutName`, `description`, `equipmentId`, `goal`, `commute`, `rpe`, `feel`, `method`, `trainer`, `race`, `epic`, `source`, `sportId`, `bSport`, `StravaUploadDb`) MUST remain strictly untouched.
• Newly merged streams SHALL trigger recalculation of `WorkoutSummaries` extrema (`MIN`/`AVG`/`MAX`) including cycling dynamics (`PEDAL_*`, `TORQUE*`), power/HR analytics (NP, IF, TSS, Work kJ, W/kg, W'bal, EF, Decoupling, MMP peaks `5s..20m`, Cardio-Power Dynamics), `GC_DATA` OR-merge, `AccumulatedSensors`, and persisted-row altitude/distance streams.
• Newly merged GPS (`LATITUDE`/`LONGITUDE`) SHALL rebuild `MAP_POLYLINE`, bounds, and spatial extrema (`START`/`END`/`APEX`) from persisted merged `WorkoutSamples.db` rows, invoke `KnownLocationsRepository.recordWorkoutStart(start, startAlt)` + `reconcileHitCounts()`, extract climbs, and assign/create clusters via `assignClusterPreservingMetadata` (updating ONLY `clusterId` + cluster `hitCount`/`previewPaths`, bypassing `exportName`/`applyInferredIdentity` overwrites).
• Surgical local-file export invalidation SHALL delete cached derived files (`FileFormat.isDerivedExportFile()`, preserving `RAW_SENSOR` per `REQ-EXP-048`) and reset ONLY previously generated `ExportType.FILE` rows (`!= UNWANTED`), never modifying `COMMUNITY`/`STRAVA`/`DROPBOX`/`GOOGLE_DRIVE` or `UNWANTED` statuses.
• Downstream reactive consumers SHALL resync via `WorkoutRepository.reloadWorkoutData` + `notifyHistoricalPowerBenchmarksUpdated` (`WorkoutMutationEvent.Finalized`) or post-batch `reconcileBulkImportBatch` whenever `importedCount > 0 || mergedCount > 0`; `AutoImportManager` SHALL NOT re-enqueue `HealthConnectWorkoutSyncWorker` on `MERGED`.
5. *`ImportStatus.MERGED` & 9-Language Reporting (`REQ-MIG-063.5`)*:
• `LegacyImportEngine.ImportStatus` SHALL add `MERGED`, and `RecoveryResult`, `StravaImportResult`, and `AutoImportManager.SyncResult` SHALL add default-valued `mergedCount: Int = 0` (`totalProcessed` includes `mergedCount`).
• Single-file merge (`totalFiles == 1 && mergedCount == 1`) across ALL formats (FIT/TCX/GPX) SHALL emit `import_single_merged_success` with `lastMergedWorkoutId`; multi-file, Strava ZIP, cloud recovery, and localized `AutoImportManager` (`auto_import_status_success*` with mocked-Context fallback) SHALL report distinct imported, merged, and skipped counts across all 9 locales whenever `mergedCount > 0`, preserving existing strings when `mergedCount == 0`.
6. *Architecture Encapsulation, LoC Ceilings & SWE.2 Sync (`REQ-MIG-063.6`)*:
• `WorkoutSensorMergeRepository` (`repositories/`) SHALL expose zero public `Cursor`/`SQLiteDatabase`/`*DatabaseManager`/`*DbHelper` getters; `LegacyImportEngine.kt` and `WorkoutSensorMergeEngine.kt` SHALL keep zero `*DatabaseManager`/`*DbHelper` imports; `WorkoutRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`, and `WorkoutClusterEngine.kt` SHALL remain within ratcheted LoC ceilings (`+0 LoC`); `docs/architecture.md` SHALL document `WorkoutSensorMergeEngine` & `WorkoutSensorMergeRepository` (Rule 8.8).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Extends `REQ-MIG-031` (`LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`) and `REQ-MIG-050` (`ExistingWorkoutsSnapshot.kt`, `StravaBulkExportImporter.kt`, `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`).
2. *Historical Origin & Commit Trace*: `ATT-2023` (`a65c76df`, `c290a9f7` — 3-min same-sport dedup); `ATT-5902` (`49d026ee` — O(1) in-memory `ExistingWorkoutsSnapshot` fast-forward).
3. *Root Reason for Existing Formulation**: Prevent duplicate summary rows from dual-device recordings offset by 1–3 min and keep 1,000+ identical-format bulk resumes under `< 50 ms` without stream parsing.
4. *Preservation of Core Invariants*: Zero duplicate `WorkoutSummaries` rows; O(1) same-format bulk fast-skip (`< 50 ms`); `importMutex` race guard; differing-sport non-suppression; `legacy_import` bypass.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an existing GPS+HR workout without `POWER`/`CADENCE`, *When* a duplicate `.fit` with `POWER`/`CADENCE`/`HR` offset `<= 2 s` is imported, *Then* `POWER`/`CADENCE` merge onto nearest existing rows (`<= 2 s`), existing `HR` & row count stay untouched, extrema/NP/IF/TSS/W'bal/`GC_DATA`/`AccumulatedSensors` recalculate, and `ImportStatus.MERGED` returns.
• *Given* an existing workout with zero rows in `WorkoutRr.db`, *When* a duplicate `.fit` with RR intervals is imported, *Then* reconstructed `WorkoutRrInterval` rows persist for `workoutId` and HRV summary metrics update.
• *Given* an existing no-GPS workout, *When* a duplicate file with valid GPS (`<= 2 s` overlap) is imported, *Then* `LATITUDE`/`LONGITUDE` (+ missing `ALTITUDE`) merge and `MAP_POLYLINE`, bounds, `KnownLocation` hit counts, climbs, and cluster assignment recompute.
• *Given* an existing workout with custom metadata and partially populated `HR`, *When* a duplicate file with different metadata, full `HR`, and new `POWER` is imported, *Then* only `POWER` merges while `HR` gaps and all user metadata remain unchanged.
• *Given* a duplicate file offering no missing streams OR zero matches within `±2 s`, *When* import runs, *Then* zero DB mutations occur and `ImportStatus.DUPLICATE_SKIPPED` returns.
• *Given* a batch/Strava/cloud import containing `2026-01-01.fit` when `2026-01-01.tcx` exists, *When* bulk import executes, *Then* fast-skip does not drop `.fit` before merge evaluation and all 9 locales report distinct imported, merged, and skipped counts.

**Invariants**: Zero duplicate workout summary rows; existing non-null sample values and user-curated metadata never overwritten; `importMutex` serialization & `REQ-STB-020.4` 1-Hz live tracking isolation (`FINISHED = 1`); `+0 LoC` on monoliths.

---

### REQ-MIG-064: GPX / Workout Import Cold-Start Timestamp Outlier Sanitization & Gap-Bounded `timeActive_s` (`ATT-9820`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-064`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutTimestampSanitizer.kt`, `ParsedWorkoutData.kt`, `GpxWorkoutParser.kt`, `TcxWorkoutParser.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: GPX files (and TCX/FIT files lacking explicit lap active-time metadata) frequently begin with a stale GPS cold-start timestamp before lock (e.g., `2011-02-04 13:45:21` jumping 760 days to `2013-03-05`), or contain mid-ride multi-hour/overnight breaks. Because `GpxWorkoutParser` assigned `parsedLap.totalTimeSeconds = lapLastTime - lapFirstTime` and `LegacyImportEngine.recalculateStats()` copied that wall-clock span directly into `TIME_ACTIVE_s` (and used non-UTC `SimpleDateFormat` for `TIME_TOTAL_s` or `points.size` for timer-less TCX/FIT), a single stale opening timestamp inflated `timeTotal_s` and `timeActive_s` to 760 days (`65,678,870 s`), corrupted `timeStart` and `speedAverage_mps`, and broke speed-based sport inference (`ATT-9820`, extending `REQ-MIG-030`, `REQ-MIG-038`, `REQ-MIG-055`).
- **Description**:
  1. *Shared Pure-JVM Cold-Start Outlier Detection & Stripping (`REQ-MIG-064.1`)*: `WorkoutTimestampSanitizer` (`migration/parsers/`, zero `android.*` imports) SHALL detect isolated opening cold-start timestamp prefixes (`<= 5` samples spanning `<= 120 s` separated by `>= 4 h` from a larger main track `>= 2` samples, or `>= 24 h` for extreme multi-day jumps, across both forward and backward opening jumps), strip those stale leading samples from `bufferedSamples`, fold any all-outlier opening `<trkseg>` distance cleanly into the retained first lap, and re-anchor `firstTime`, `lastTime` (monotonic), and `parsedLaps[].startTime` onto the authentic workout.
  2. *Gap-Bounded Active Moving Time Calculation (`REQ-MIG-064.2`)*: For GPX (always) and TCX/FIT lacking explicit lap timer metadata (`<TotalTimeSeconds>` / `totalTimerTime <= 0`), `WorkoutTimestampSanitizer` SHALL compute `activeTimeSeconds` (`TIME_ACTIVE_s`) by summing consecutive monotonic positive trackpoint deltas strictly within `DEFAULT_MAX_ACTIVE_GAP_MS = 300_000L` (5 minutes), ignoring negative/backward timestamp jitter and excluding multi-hour/multi-day gaps while preserving continuous multi-hour ultra/bikepacking rides and `1 s–300 s` GPS/Smart-Recording/UltraTrac intervals.
  3. *Parser & `LegacyImportEngine` Integration (`REQ-MIG-064.3`)*: `ParsedWorkoutData` and `ParsedLap` SHALL expose default-null `activeTimeSeconds`; `GpxWorkoutParser`, `TcxWorkoutParser`, and `FitWorkoutParser` SHALL track `TimestampSample` anchors directly without reading back `ContentValues`; `GpxWorkoutParser` SHALL feed sanitized `activeTimeSeconds` into `BSportType.UNKNOWN` speed inference; and `LegacyImportEngine.recalculateStats()` SHALL persist sanitized `TIME_ACTIVE_s`, DST-safe UTC `TIME_TOTAL_s` (`WorkoutTimestampParser.computeDurationSeconds`), `SPEED_AVERAGE_mps`, and `Laps.TIME_TOTAL_s`, while leaving explicit TCX `<TotalTimeSeconds>` and FIT `totalTimerTime` untouched.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Fixes defect in `REQ-MIG-030` (`GpxWorkoutParser.kt`), `REQ-MIG-038` (`ParsedWorkoutData.kt`, `LegacyImportEngine.kt`), and `REQ-MIG-055` (`WorkoutTimestampParser.kt`), extending `TcxWorkoutParser.kt` and `FitWorkoutParser.kt`.
2. *Historical Origin & Commit Trace*: `ATT-1116` (GPX import), `ATT-3552` (`LegacyImportEngine` parser split), `ATT-6045` (`WorkoutTimestampParser`), `ATT-8127` (`GpxWorkoutParser` sub-second epoch parsing).
3. *Root Reason for Existing Formulation*: `GpxWorkoutParser` had no pause/timer metadata in GPX XML and computed lap duration strictly from `lapFirstTime` to `lapLastTime`, which `LegacyImportEngine` treated as `activeTime`.
4. *Preservation of Core Invariants*: `ParsedLap.totalTimeSeconds` elapsed semantics in `TST-MIG-055.2` (`300.0`, `9000.0`, `600.0`), malformed raw-timestamp fallback (`"not-a-timestamp"`), `TST-MIG-058.3` peak `maxSpeed`, explicit TCX `<TotalTimeSeconds>`, explicit FIT `totalTimerTime`, and `RepositoryEngineCleanlinessContractTest` (`0` DB manager imports in `LegacyImportEngine`) stay 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a 93 km GPX ride starting with a stale `2011-02-04 13:45:21` GPS cold-start trackpoint followed by 4 hours of `2013-03-05` trackpoints, *When* parsed and imported via `GpxWorkoutParser` / `LegacyImportEngine`, *Then* `TIME_START == "2013-03-05 09:00:00"`, `TIME_ACTIVE_s == 14400`, `TIME_TOTAL_s == 14400`, `SPEED_AVERAGE_mps` reflects `~6.47 m/s`, and `WorkoutSamples` contains zero `2011-02-04` rows.
• *Given* a GPX (or timer-less TCX/FIT) with two 1-hour riding blocks separated by a 2–3 hour pause, and a continuous 12-hour ultra ride at 120 s intervals, *When* imported, *Then* the pause-containing ride records `TIME_ACTIVE_s == 7200` and `TIME_TOTAL_s == 14400`, while the continuous ultra ride preserves `TIME_ACTIVE_s == 43200` and `TIME_TOTAL_s == 43200`.

**Invariants**: Explicit TCX `<TotalTimeSeconds>` and FIT `totalTimerTime` unchanged; `TST-MIG-055.2` `ParsedLap.totalTimeSeconds` and malformed-timestamp fallback unchanged; `0` DB/UI/`strings*.xml` edits; `LegacyImportEngine.kt <= 1,500` LoC.

---

### REQ-DAT-053: MMP PR Benchmark Protection — Duration-Aware Physiological Ceilings, Per-Workout Exclude-from-PRs Flag & Rolling Reference Windows (`ATT-9817`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-DAT-053`
- **System Requirement(s)**: `SYSREQ-TRK-005`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PowerPhysiologyCalculator.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutMmpBenchmarkQueries.kt`, `AthleteMmpBenchmarkQueries.kt`, `WorkoutData.kt`, `WorkoutDataMapper.kt`, `WorkoutMmpRepositoryHelper.kt`, `WorkoutRepository.kt`, `SettingsDataStore.kt`, `MmpSensorFilterHelper.kt`, `TrackingViewModel.kt`, `LiveMmpCurveChart.kt`, `SensorGridScreen.kt`, `TrackingTabGridContent.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`
- **Localization Parity**: `9/9` locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) in `strings_workout_details.xml` & `strings_cockpit.xml`
- **Rationale**: Real-world Pixel 10 PO review of `ATT-9720` revealed 16 legacy Strava Bulk Export TCX rides (`Nov 2015–Mar 2016`) containing ~10× inflated sustained power (`1,200–2,480 W`) that slipped below the flat `2,500 W` per-sample ceiling and dominated lifetime `1m`/`5m`/`20m` PR reference curves and longitudinal peak-density clouds (`ATT-9817`, refining `REQ-DAT-052`, `REQ-TRK-058.6`, `REQ-REV-023`, and `REQ-SET-138`).
- **Description**:
  1. *Duration-Dependent Physiological PR Ceilings (`REQ-DAT-053.1`)*: `PowerPhysiologyCalculator` (`physiology/`, pure JVM) SHALL define canonical duration-aware upper PR ceilings (`5s <= 2,500 W`, `1m <= 1,200 W`, `5m <= 700 W`, `20m <= 600 W`) via `maxPlausiblePrWatts(durationSec)` and `isPlausiblePrPower(durationSec, watts)`. All historical PR & longitudinal peak-distribution SQLite queries (`WorkoutMmpBenchmarkQueries`, `AthleteMmpBenchmarkQueries`, and `WorkoutSummariesDatabaseManager.getHistoricalPowerBenchmarks()`) SHALL enforce these per-duration ceilings in SQL (`CASE sensorType ...`) and Kotlin/Java without shadowing lower valid PRs; `LiveMmpCurveData.getBreakthroughs()` and `WorkoutMmpCurveMath.buildUiModel()` SHALL gate PR breakthrough detection on `isPlausiblePrPower(sec, peak)` so live or recorded spikes above duration ceilings cannot trigger bogus PR badges.
  2. *SQLite v34 `excludeFromPrs` Persistence, Symmetric Mapping & SQL Filtering (`REQ-DAT-053.2`)*: `WorkoutSummariesDbHelper` SHALL increment `DB_VERSION` `33 -> 34` (`DatabaseSchemaRegistry` auto-synced per `Rule 62`), adding `WorkoutSummaries.EXCLUDE_FROM_PRS = "excludeFromPrs"` (`int DEFAULT 0`) symmetrically in `CREATE_TABLE` (`onCreate`), `onUpgrade(oldVersion < 34)` via `addColumnIfNotExists(..., "int", "0")` (`Rule 64`), and `updateWorkoutData(WorkoutData)`. `WorkoutData` and `WorkoutDataMapper` (`RawCursorSnapshot` -> `fromSnapshot`) SHALL map `excludeFromPrs` symmetrically (`Rule 20`). All historical PR & longitudinal density queries SHALL join `WorkoutSummaries w` and filter `AND COALESCE(w.excludeFromPrs, 0) = 0` while keeping `database/` strictly free of `.ui.*` imports (`REQ-PRO-050.5`).
  3. *Per-Workout Exclude-from-PRs UI, Status Indicator & Reactive Refresh (`REQ-DAT-053.3`)*: Athletes SHALL toggle `excludeFromPrs` non-destructively from both `WorkoutMmpCurveCard` (1-tap IO persistence in `TrackOnMapAftermathViewModel.viewModelScope` across all 5 `TrackOnMapScreen` hosts — never `rememberCoroutineScope()` — with `workoutMutationEvents`-driven in-place `workoutMmpSnapshot` refresh and zero `isLoading = true` pager unmount per `§5.9`) and `EditWorkoutScreen` / `EditWorkoutViewModel` (preserved across `mergeTelemetryPreservingUserEdits`). When `excludeFromPrs == true`, `WorkoutMmpCurveCard` SHALL show a clear theme-token status indicator (`Icons.Default.VisibilityOff`, zero inline hex colors) and suppress Gold PR breakthrough badges. Toggling SHALL emit `WorkoutMutationEvent.Finalized(workoutId)` via `WorkoutMmpRepositoryHelper` (`ui/aftermath/`) so `TrackingViewModel` (`LiveMmpCurveChart`) and `AthleteProfileViewModel` (`AthleteMmpCurveCard`) recompute immediately.
  4. *Configurable Rolling Time-Window PR Reference (`REQ-DAT-053.4`)*: `MmpPrReferenceWindow` (`LAST_42_DAYS`, `LAST_90_DAYS`, `LAST_12_MONTHS`, `ALL_TIME`; default `ALL_TIME` with defensive fallback) SHALL be persisted in `SettingsDataStore` (`KEY_MMP_PR_REFERENCE_WINDOW`). `TrackingViewModel` SHALL safely observe `mmpPrReferenceWindowFlow` (mocked-context safe per `§5.5`, preserving 0-arg `WorkoutRepository.getHistoricalPowerBenchmarks()` overload per `Rule 75`), load window-filtered PR benchmarks for `LiveMmpCurveChart` (displaying a concise active-window header badge), and wire `TabToggleActions.onUpdateMmpPrReferenceWindow` through `TrackingTabGridContent` into `SensorGridScreen` Tab Configuration (`36.dp` `SingleChoiceSegmentedButtonRow`, `icon = {}`, `§1.1`). `WorkoutMmpCurveCard` SHALL extend `MmpReferenceMode` across `42d`/`90d`/`12m`/`All-Time` (`MmpCurveLegendRow`, captions, `28.dp` segmented control), layering a nullable local override over `collectAsState(initial = null)` (`Rule 82`).
  5. *9-Locale Parity, LoC Ceilings & SWE.2/SWE.3 Maintenance (`REQ-DAT-053.5`)*: All new string resources SHALL achieve `9/9` locale parity in `values*/strings_workout_details.xml` and `values*/strings_cockpit.xml` with zero inline emojis (`ATT-5400`), indexed format specifiers, and zero mid-word wrapping in `de`/`pl` at `360.dp`/`1.3x`. `WorkoutSummariesDatabaseManager.java <= 3,148`, `WorkoutRepository.kt <= 5,117`, `TrackingViewModel.kt <= 1,500`, `SettingsDataStore.kt <= 1,500`, and `SensorGridScreen.kt <= 1,953` LoC SHALL be preserved, and `docs/architecture.md`, `persistence_managers.md`, and `workout_repository.md` SHALL be synchronized (`Rule 8.8`, `REQ-PRO-114`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-DAT-052.5` (`WorkoutSummariesDatabaseManager.java`, `PowerPhysiologyCalculator.kt`), `REQ-TRK-058.6` (`LiveMmpCurveChart.kt`, `TrackingViewModel.kt`, `SensorGridScreen.kt`), `REQ-REV-023.1`/`.2` (`WorkoutMmpBenchmarkQueries.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`), and `REQ-SET-138.1` (`AthleteMmpBenchmarkQueries.kt`, `AthleteProfileViewModel.kt`).
2. *Historical Origin & Commit Trace*: `ATT-6688`, `ATT-9720` (`77b7d605`), `ATT-9721`/`ATT-9792`, `ATT-9722`/`ATT-9765`, `ATT-9021` (`6a491d84`), `ATT-9819`/`ATT-9821` (`846ade83`).
3. *Root Reason for Existing Formulation*: `ATT-9720` introduced a flat `2,500 W` guard to reject single-sample `15,126 W` spikes without changing `DB_VERSION = 33`; Pixel 10 PO review showed sustained 10× TCX glitches (`1,200–2,480 W`) slip beneath `2,500 W`.
4. *Preservation of Core Invariants*: Single-sample `MAX_PLAUSIBLE_POWER_WATTS = 2500.0` in `computeMmpPeakPowers`/`MmpDensityCalculator` preserved; live `SlidingWindowPowerAccumulator` warm-up unchanged; upgraded rows default to `excludeFromPrs = 0` and `MmpPrReferenceWindow.ALL_TIME`; `Rule 20`/`62`/`64`/`81` and monolith LoC ceilings strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ExtremumValues` containing `1m = 1,450 W`, `5m = 950 W`, `20m = 820 W` alongside valid `1m = 480 W`, `5m = 360 W`, `20m = 295 W`, *When* querying PRs or longitudinal peak distributions, *Then* `480 W`, `360 W`, `295 W` are returned without shadowing while `5s = 2,500 W` remains accepted.
• *Given* a DB upgraded from v33 to v34 with a `340 W` 20m workout and a `300 W` 20m workout, *When* toggling `excludeFromPrs = true` on the `340 W` ride from `WorkoutMmpCurveCard` or `EditWorkoutScreen`, *Then* the workout stays intact, `WorkoutMmpCurveCard` renders the excluded status without Gold PR badges, and `LiveMmpCurveChart` & `AthleteMmpCurveCard` reactively fall back to `300 W` (and toggling `false` restores `340 W`).
• *Given* a `400 W` 20m ride from 2 years ago and a `310 W` 20m ride from 20 days ago, *When* selecting `90d` (`42d`/`12m`), *Then* `SettingsDataStore` persists the window and both `LiveMmpCurveChart` and `WorkoutMmpCurveCard` benchmark against `310 W` (switching back to `All-Time` restores `400 W`).

**Invariants**: `onCreate` == `onUpgrade` SQLite v34 parity (`Rule 64`); `DatabaseSchemaRegistry` == `34` (`Rule 62`); `Rule 20` cursor symmetry; `Rule 66` zero composition state writes; `§5.9` zero pager unmount; `9/9` locale parity; monolith LoC ceilings preserved (`WorkoutSummariesDatabaseManager <= 3,148`, `WorkoutRepository <= 5,117`, `TrackingViewModel <= 1,500`).

---

### REQ-EXP-054: Unified Running Dynamics Domain, SQLite Persistence (`Laps.db` v4) & Lossless Garmin FIT Round-Trip (`ATT-8191`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-054`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `SYSREQ-TRK-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SensorType.java`, `SensorSubCategory.java`, `SensorCategory.java`, `ActivityType.java`, `DeviceType.java`, `MyHelper.java`, `RunningDynamicsMath.kt`, `VerticalOscillationFormatter.kt`, `GroundContactBalanceFormatter.kt`, `StepLengthFormatter.kt`, `VerticalRatioFormatter.kt`, `LapRunningDynamics.kt`, `LapsDatabaseManager.java`, `LapData.kt`, `ImportEngine.kt`, `WorkoutExportHeader.kt`, `WorkoutRepository.kt`, `WorkoutDataMapper.kt`, `WorkoutCropExtremaRecomputer.kt`, `WorkoutSensorMergeEngine.kt`, `WorkoutSensorMergeRepository.kt`, `TrackerService.java`, `FitRunningDynamicsCodec.kt`, `FitFileWriter.kt`, `FitWorkoutParser.kt`, `ParsedWorkoutData.kt`, `LegacyImportEngine.kt`
- **Localization Parity**: `9/9` locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) in `strings_cockpit.xml` & `strings_devices.xml`
- **Rationale**: Extending `ATT-8018` (`VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`), `aTrainingTracker` requires a unified, unit-aware 5-metric Running Dynamics domain (`VO`, `GCT`, `GCT Balance`, `Step Length`, `Vertical Ratio`), persistent 1-Hz/lap/summary SQLite storage, and lossless Garmin FIT SDK `RecordMesg`/`LapMesg`/`SessionMesg` export and import (`ATT-8191`, Epic `ATT-8190`, refining `REQ-TRK-070`, `REQ-TRK-083`, `REQ-SET-116.3`/`.4`).
- **Description**:
  1. *5-Metric Running Dynamics Taxonomy, Unit Formatters & 9-Locale Parity (`REQ-EXP-054.1`)*: `SensorSubCategory` SHALL add `RUNNING_DYNAMICS` (`R.string.sensor_sub_category_running_dynamics`) under `SensorCategory.SPEED_PACE_AND_DISTANCE` grouping all 5 metrics (`VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `GROUND_CONTACT_BALANCE`, `STEP_LENGTH`, `VERTICAL_RATIO`). `SensorType.java` SHALL preserve ordinals `0..67`, append `GROUND_CONTACT_BALANCE` (`DOUBLE`, internal `%` left share, `unitId = units_none`), `STEP_LENGTH` (`DOUBLE`, internal `m`, `unitId = units_distance_basic`), and `VERTICAL_RATIO` (`DOUBLE`, internal `%`, `unitId = units_percent`) with `Internal unit:` Javadocs (`REQ-TRK-083.2`) synced to `docs/architecture/sensor_units.md` (`71` constants), and map all 5 RD metrics in `getIconResId()` to `R.drawable.ic_cadence`. Formatters SHALL render `VerticalOscillationFormatter` (`cm` 1dp / `in` via `/ 2.54` 1dp), `IntegerFormatter` (`ms`), `GroundContactBalanceFormatter` (`49.8% L / 50.2% R` with 9-locale L/R strictly enforcing `0.0..100.0` — rejecting `< 0.0` or `> 100.0` as `"--"` — plus `formatDominant(leftPct)` returning `leftPct% L` when `>= 50.0` and `(100.0 - leftPct)% R` when `< 50.0`), `StepLengthFormatter` (`m` 2dp / `ft` via `/ 0.3048` 2dp), and `VerticalRatioFormatter` (`%` 1dp), returning `"--"` for `null`/`NaN`/negative values; `MyHelper.getUnitsId()`/`getShortUnitsId()` SHALL resolve `VO` (`cm`/`in`) and `STEP_LENGTH` (`m`/`ft`). `ActivityType.RUN_SPEED_AND_CADENCE` SHALL expose all 5 metrics (`BSportType.RUN` only, `Rule 81`); `DeviceType.getDeviceTypeList()` SHALL map `STEP_LENGTH` -> `DeviceType.RUN_SPEED` without altering `DeviceType.HRM` H10 gating; all new keys SHALL pass `9/9` locale parity.
  2. *Automatic `VERTICAL_RATIO` Derivation (`REQ-EXP-054.2`)*: `RunningDynamicsMath.deriveVerticalRatioPct(voCm, stepLengthM)` SHALL compute `voCm / stepLengthM` (`%`, bounded `voCm in 1.0..25.0`, `stepLengthM in 0.2..3.0`, result `in 0.5..30.0`, else `null`) automatically whenever VO and Step Length are present without explicit VR across `FitWorkoutParser`, `FitFileWriter`, `TrackerService` (1-Hz capture & `LiveWorkoutSession`), and `LegacyImportEngine`.
  3. *SQLite Persistence, `Laps.db` v3->v4 Migration & `.attbackup` Symmetry (`REQ-EXP-054.3`)*: `WorkoutSamples.db` SHALL dynamically persist 1-Hz nullable `REAL` columns for all 5 RD metrics (legacy tables reading `null` safely). Workout `MIN`/`MAX`/`AVG` extrema for all 5 RD sensors SHALL persist in `WorkoutSummaries.db` `TABLE_EXTREMA_VALUES` via `TrackerService.IMPORTANT_SENSOR_TYPES`, `WorkoutRepository.streamSamples()`/`calculateAndSaveExtrema()`, `WorkoutSampleRecord`, `WorkoutDataMapper` (`iconResId`, `boldAvg`, `isMinRelevant` guarding `"--"` and `"~~"`), `WorkoutCropExtremaRecomputer`, and `WorkoutSensorMergeEngine`/`Repository` (`+0` LoC on `WorkoutSummariesDatabaseManager.java` & `WorkoutSamplesDatabaseManager.java`). `LapsDbHelper` SHALL increment `DB_VERSION` `3 -> 4`, adding 5 nullable `REAL` columns (`avgVerticalOscillation_cm`, `avgGroundContactTime_ms`, `avgGroundContactBalance_pct`, `avgStepLength_m`, `avgVerticalRatio_pct`) symmetrically in `onCreate` and `onUpgrade(oldVersion < 4)` (`Rule 64`, `DatabaseSchemaRegistry == 4` `Rule 62`), encapsulated via `database.LapRunningDynamics` (zero upward `.ui.*` imports in `LapsDatabaseManager.java`), mapped symmetrically across `LapData` (`@JvmOverloads`), `LapsDatabaseManager` single/batch/save/crop methods (`Rule 20`), a separate thin `WorkoutRepository.saveLap(..., runningDynamics: LapRunningDynamics?)` overload keeping the 8-arg `saveLap` untouched (`Rule 75`), and `ImportEngine.kt` `.attbackup` allowlist.
  4. *Lossless Garmin FIT SDK Export & Import Round-Trip + Multi-Lap Index Integrity (`REQ-EXP-054.4`)*: Shared `FitRunningDynamicsCodec.kt` SHALL encode and decode all 5 metrics across `RecordMesg`, `LapMesg`, and `SessionMesg` using FIT SDK `21.141.0` units (`VO` `cm <-> mm` `* 10.0`, `GCT` `ms`, `GCT Balance` `%`, `Step Length` `m <-> mm` `* 1000.0`, `Vertical Ratio` `%` with VR derivation). `WorkoutRepository.streamSamples()` SHALL preserve non-negative `rawLap >= 0` (defaulting to `1` only when missing/`null`/`< 0`), `TCXFileWriter.kt` SHALL use `Long.MIN_VALUE` as its uninitialized lap sentinel so 0-based FIT-imported workouts emit valid `<Lap>`/`<Track>` XML, and `FitFileWriter.kt` SHALL look up each lap strictly by exact `lap.lapNr` (no off-by-one `lapSeq` stealing across empty-sample laps) matching both `0`-based imported laps (`0, 1, ...`) and `1`-based recorded laps (`1, 2, ...`) without colliding Lap 0 into Lap 1, resolving per-lap RD via `lapRdAcc -> persisted LapData RD` (restricting `sessionRdAcc` fallback strictly to single-lap workouts lacking both `lapRdAcc` and persisted `LapData` RD, never mixing fields across multi-lap or partial-RD laps) and session RD via `sessionRdAcc -> TABLE_EXTREMA_VALUES AVG`. `FitWorkoutParser.kt` & `LegacyImportEngine.kt` SHALL parse and persist all 5 metrics across 1-Hz samples, `Laps.db` v4 lap averages, and `TABLE_EXTREMA_VALUES` session fallback averages within FIT fixed-point quantization tolerances (`<= 0.02 cm` VO, `<= 0.2 ms` GCT, `<= 0.02 %` GCTB/VR, `<= 0.002 m` SL).
  5. *LoC Ceilings & SWE.2/SWE.3 Governance Sync (`REQ-EXP-054.5`)*: All files SHALL remain within monolith/standard LoC ceilings (`WorkoutSummariesDatabaseManager <= 3,148`, `WorkoutSamplesDatabaseManager <= 1,500`, `WorkoutRepository <= 5,110`, `TrackerService <= 3,220`, `FitFileWriter <= 1,500`), and `docs/architecture.md`, `sensor_units.md`, `persistence_managers.md`, `workout_repository.md`, and `tracker_service.md` SHALL be synchronized.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-TRK-070` (`SensorSubCategory.java`, `SensorCategoryAndSelectorContractTest.kt`) and `REQ-SET-116.3`/`.4` (`SensorType.java`, `FitFileWriter.kt`).
2. *Historical Origin & Commit Trace*: `ATT-6726` (`SensorSubCategory` 9-group taxonomy) and `6be4eb31` (`ATT-8018` Polar H10 `VO`/`GCT` with `subCategory = null` & `DefaultNumberFormatter`).
3. *Root Reason for Existing Formulation*: `ATT-8018` added only 2 metrics (`VO`, `GCT`), deferring the 5-metric `RUNNING_DYNAMICS` sub-category and imperial formatting to Epic `ATT-8190`.
4. *Preservation of Core Invariants*: Existing `SensorType` ordinals `0..67` & internal storage units (`cm`, `ms`) stay strictly immutable; metric `VO` still renders 1 decimal; `HrmSensorCapabilityHelper` H10 gating & FIT `cm * 10 -> mm` scaling remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* metric and imperial unit preferences across all 9 supported locales, *When* formatting `VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `GROUND_CONTACT_BALANCE`, `STEP_LENGTH`, and `VERTICAL_RATIO`, *Then* values and units render accurately (`cm`/`in`, `ms`, `% L / % R`, `m`/`ft`, `%`) with `TranslationParityTest` green and `BSportType.RUN`-only scoping.
• *Given* a recorded or imported multi-lap running workout with 1-Hz Running Dynamics samples and lap/session averages (including VO + Step Length without explicit VR and 0-based FIT laps `0, 1`), *When* exported via `FitFileWriter` and re-imported via `FitWorkoutParser` + `LegacyImportEngine`, *Then* all 5 Running Dynamics time-series, distinct `Laps.db` v4 lap averages (zero Lap 0/1 collision), and `TABLE_EXTREMA_VALUES` session averages round-trip within FIT quantization tolerances and `Laps.db` v3->v4 upgrades cleanly without data loss.

**Invariants**: `SensorType` ordinals `0..67` immutable; `Laps.db` v4 `onCreate == onUpgrade` parity (`Rule 64`); `DatabaseSchemaRegistry == 4` (`Rule 62`); zero `.ui.*` imports in `LapsDatabaseManager.java`; 8-arg `WorkoutRepository.saveLap` untouched (`Rule 75`); `Rule 20` single/batch symmetry; `9/9` locale parity; monolith LoC ceilings preserved (`WorkoutSummariesDatabaseManager <= 3,148`, `WorkoutRepository <= 5,110`, `TrackerService <= 3,220`).

---

### REQ-EXP-055: StravaUploader Non-Destructive Error Classification & Cancellable Polling, and StravaEquipmentSync Hardening (`ATT-10193`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-055`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `StravaUploader.kt`, `StravaApiHttpSupport.kt`, `StravaEquipmentSynchronizeThread.java`, `EquipmentRepository.kt`, `StravaEquipmentSyncWorker.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Eliminates critical data-loss and reliability defects identified in Dual-Vendor Code Review `ATT-10185` (`G-03`, `G-09`): blind local Strava record wiping during transient 429/5xx/network errors, non-cancellable zero-backoff polling bursts, null/unminimized JSON persistence, locale-fragile radar dedup, duplicate `trainer`/`commute` flag overwrites, unbounded `HttpURLConnection` timeouts, un-retiring retired gear, fake success timestamps on equipment sync errors, non-atomic sync guards, Activity context leaks, and off-IO token refresh / infinite retries / swallowed `CancellationException` in `StravaEquipmentSyncWorker` (refining `REQ-EXP-008`, `REQ-EXP-013`, `REQ-EXP-016`, `REQ-EXP-017`, `REQ-EXP-019`, `REQ-EXP-021`, `REQ-RAD-007`).
- **Description**:
  1. *Structured HTTP Error Classification & Non-Destructive `doExport()` (`REQ-EXP-055.1`)*: `StravaUploader` SHALL classify Strava activity GET/PUT and upload-status HTTP responses into distinct success, confirmed HTTP `404` not-found, retryable transient (`429` logging `X-RateLimit-*` headers, `500..599`, network I/O), authentication (`401` or missing/blank token), non-retryable client error, and cancelled outcomes, returning `shallRetry = true` strictly for transient errors while deleting the local `StravaUpload.db` record and falling through to discovery/upload recovery strictly upon confirmed HTTP `404`.
  2. *Cooperative Cancellation, Zero-Backoff Burst Prevention & Non-Null JSON Guard (`REQ-EXP-055.2`)*: `StravaUploader` SHALL check cooperative cancellation and thread interruption immediately before and after every backoff wait in both upload-status and sport-type confirmation polling loops, aborting immediately with a non-retryable cancellation result without zero-backoff HTTP bursts while preserving non-throwing interrupt-flag restoration and never overwriting previously persisted valid Strava activity JSON with `null` or blank data.
  3. *Minimized Duplicate JSON, Locale-Agnostic Radar Dedup & Duplicate Cloud Flag Preservation (`REQ-EXP-055.3`)*: `StravaUploader` SHALL persist strictly `REQ-EXP-013` schema-v2 minimized JSON across all duplicate discovery paths, prevent duplicate radar summary appending across all 9 supported locales (including French `"📡 Radar :"` and Japanese `"📡 レーダー:"`) via `StravaApiHttpSupport`, and omit `trainer` and `commute` parameters during duplicate activity updates while preserving both flags on fresh uploads.
  4. *Bounded Equipment Sync Timeouts, Status Validation, Retired Gear, Atomic Exclusion & Application-Context Retention (`REQ-EXP-055.4`)*: `StravaEquipmentSynchronizeThread` SHALL route all Strava athlete and gear HTTP requests through the shared application HTTP pool with explicit bounded timeouts (`15s` connect/read, `20s` call), validate HTTP status codes prior to JSON parsing so `401`/`429`/`5xx` responses never misreport missing `profile:read_all`, preserve Strava's `retired` boolean for bikes and shoes, avoid redundant per-bike `/gear/{id}` calls when inline or cached local `frame_type` is available (halting further gear fetches on `429`/`401` while reusing the single refreshed token), propagate parse or database errors without returning fake success timestamps or overwriting prior valid timestamps, retain the application context to prevent Activity leaks, enforce atomic single-winner synchronization exclusion with guaranteed release on all exit paths, and expose a structured synchronization outcome.
  5. *Off-Caller Equipment Worker Token Refresh, Bounded Retries & Cancellation Propagation (`REQ-EXP-055.5`)*: `StravaEquipmentSyncWorker` SHALL guard against null or blank Strava tokens, execute token refresh and equipment synchronization exclusively on a background I/O worker pool, map retryable synchronization failures and unexpected non-cancellation exceptions to `Result.retry()` strictly while `runAttemptCount < 3` (returning `Result.failure()` at the retry cap or on permanent failures), and propagate coroutine cancellation without swallowing `CancellationException`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-EXP-008` §4 System Invariants (`docs/requirements/req_data_migration_export_part1.md:122`, targeting `StravaUploader.kt:615-616`).
2. *Historical Origin & Commit Trace*: `ATT-902`/`ATT-1105` originally sent `TYPE`/`GEAR_ID`/`TRAINER`/`COMMUTE` on both paths; `ATT-1114` (`REQ-EXP-009`) excluded `TYPE`/`SPORT_TYPE`/`GEAR_ID` on `isDuplicate = true` for Strava cloud authority, leaving `TRAINER`/`COMMUTE` inadvertently unconditional.
3. *Root Reason for Existing Formulation*: Predated `REQ-EXP-009`'s Strava cloud-authority duplicate model when only `NAME` was protected.
4. *Preservation of Core Invariants*: Fresh uploads (`isDuplicate = false`) keep sending `TRAINER`, `COMMUTE`, `NAME` (when meaningful), `TYPE`/`SPORT_TYPE`, `GEAR_ID`, `DESCRIPTION`, and `WORKOUT_TYPE`; duplicates enrich local DB and append opted-in radar summary without overwriting Strava cloud flags.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a locally linked Strava workout where Strava returns HTTP `429`, `503`, `401`, or `IOException` during `doUpdate()`, *When* `doExport()` executes, *Then* `deleteStravaWorkout()` SHALL NOT be called, `uploadToStrava()` SHALL NOT run, and `doExport()` returns `shallRetry = true` for `429`/`5xx`/`IOException` (`false` for `401`); ONLY confirmed HTTP `404` deletes the stale record and falls through.
• *Given* `isCancelled() == true` or thread interruption during upload or sport-type polling, *When* polling runs, *Then* `StravaUploader` aborts immediately with `0` zero-backoff bursts and never overwrites persisted Strava JSON with `null`; duplicate paths persist v2 minimized JSON, omit `trainer`/`commute`, and deduplicate radar summaries across all 9 locales (incl. FR/JA).
• *Given* Strava equipment sync running via `StravaEquipmentSynchronizeThread` or `StravaEquipmentSyncWorker`, *When* HTTP responses return retired gear, `401`/`429`/`5xx`, parse/DB failure, concurrent triggers, `runAttemptCount >= 3`, or coroutine cancellation, *Then* bounded shared HTTP timeouts apply, `retired = true` is preserved, errors never write fake timestamps, atomic exclusion prevents concurrent syncs, `applicationContext` is retained, token refresh runs on the background I/O pool, retries cap at `3`, and `CancellationException` propagates.

**Invariants**: `IF-SWE-08` `StravaUploader`/`BaseExporter` signatures unchanged; `AppHttpClient.shared` pool/dispatcher shared; `sleepStrategy` non-throwing interrupt restoration preserved; `REQ-EXP-013` v2 schema & `REQ-EXP-016`/`017` broadcast/`finally` release preserved; 2-arg `StravaEquipmentSyncWorker` constructor preserved; `0` SQLite schema changes; `0` `strings.xml` changes; LoC caps `<= 1,500`.

---

### REQ-MIG-065: Coroutine-Safe Backup Lock Coordination, WAL-Consistent Snapshot Integrity, Cloud `CancellationException` Propagation & Bounded `BackupWorker` Retries (`ATT-10198`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-065`
- **System Requirement(s)**: `SYSREQ-DEX-004`, `SYSREQ-DEX-005`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BackupManager.kt`, `BackupOrchestrator.kt`, `DropboxBackupManager.kt`, `GoogleDriveBackupManager.kt`, `BackupWorker.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: KW50 Code & Architecture Review (`ATT-10181`, Finding `G-01 [Critical]`) identified a permanent process-lifetime lock leak when `BackupOrchestrator.executeBackupAndUpload()` suspends across cloud uploads while holding thread-affine `BackupManager.jvmLock` (`ReentrantLock`), WAL/integrity/live-file snapshotting gaps in `BackupManager`, swallowed `CancellationException` across all 5 cloud backup `suspend` functions, non-atomic Dropbox downloads and unpersisted refreshed `DbxCredential`, mutating Drive folder creation during read-only restore, and unbounded `BackupWorker` retries with unvalidated `backup_interval_days` parsing (`ATT-10198`, extending `REQ-DAT-031`, `REQ-MIG-036`, `REQ-DAT-030`, and `REQ-MIG-061.5`).
- **Description**:
  1. *Cross-Thread Backup Lock Release & Contention Isolation (`REQ-MIG-065.1`)*: `BackupManager` and `BackupOrchestrator` SHALL coordinate backup exclusion via a non-thread-affine, non-reentrant lock paired with cross-process `backup.lock` file locking so lock closure is idempotent and releases cleanly from any thread after coroutine suspension or cancellation, while rejecting concurrent or duplicate lock acquisitions and allowing the active orchestrator holder to execute local backup creation without self-deadlock.
  2. *WAL-Consistent Database Snapshot Fallback & Unmanaged DB Preservation (`REQ-MIG-065.2`)*: When `VACUUM INTO` fails or unmanaged `.db` files are staged in `BackupManager`, the backup pipeline SHALL synchronize database writes and copy any non-empty companion `-wal` file alongside its `.db` file whenever checkpointing does not fully flush the WAL or a `-wal` file remains on disk.
  3. *Strict Snapshot Integrity Verification & Isolated Preference/DataStore Staging (`REQ-MIG-065.3`)*: `BackupManager` SHALL reject empty, non-`"ok"`, or multi-row `PRAGMA integrity_check` results (recovering and validating WAL-accompanied staged copies completely) and copy `shared_prefs/` and `datastore/` into isolated temporary staging directories excluding `auth_credentials_prefs*` and transient `.bak`/`.tmp`/`.lock` files, unconditionally purging all staging directories before start and on exit.
  4. *Cloud Backup Cancellation Propagation (`REQ-MIG-065.4`)*: All five suspending cloud backup functions across `DropboxBackupManager` (`uploadBackup`, `downloadBackup`, `fetchAccountEmail`) and `GoogleDriveBackupManager` (`uploadBackup`, `downloadBackup`) SHALL rethrow coroutine `CancellationException` without swallowing it or writing `"FAILED"` sync status on cancellation.
  5. *Atomic Dropbox Downloads, Refreshed Credential Persistence & Read-Only Drive Restore (`REQ-MIG-065.5`)*: Cloud backup restoration and token handling SHALL persist SDK-refreshed Dropbox credentials via `TrainingApplication.storeDropboxCredential`, stream Dropbox restore downloads through co-located durable temporary files moved atomically into place with failure cleanup, and resolve the Google Drive `aTrainingTracker/Backups` hierarchy read-only without creating missing folders.
  6. *Bounded `BackupWorker` Retries & Validated Backup Interval Parsing (`REQ-MIG-065.6`)*: `BackupWorker` SHALL cap retry attempts at `MAX_RETRY_ATTEMPTS = 3` (returning terminal failure once `runAttemptCount >= 3` on `LOCK_CONTENTION`, `LOCAL_FAILED`, `CLOUD_FAILED`, or `NO_CLOUD_PROVIDER`) and parse `backup_interval_days` defensively by defaulting malformed values and clamping non-positive intervals to at least `1` day.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Extends `REQ-DAT-031` (`ATT-4011`), `REQ-MIG-036` (`ATT-3472`/`ATT-4518`), `REQ-DAT-030` (`ATT-4011`), and `REQ-MIG-061.5` (`ATT-8135`) via net-new `REQ-MIG-065`.
2. *Historical Origin & Commit Trace*: `ATT-3472` added `ReentrantLock` + `FileLock`; `ATT-4011` added `VACUUM INTO` and `verifySnapshotIntegrity`; `ATT-8135` extracted `BackupOrchestrator` suspending across cloud uploads inside `lock.use`.
3. *Root Reason for Existing Formulation*: `isHeldByCurrentThread` avoided `IllegalMonitorStateException` on thread switches while inadvertently leaking the lock forever; `ensureFolderHierarchy` was copied from upload to download; `BackupWorker` assumed all failures were transient.
4. *Preservation of Core Invariants*: `.attbackup` ZIP schema (`databases/`, `shared_prefs/`, `datastore/`), `O(1)` canonical archive bound, `1.5x` space pre-check, `auth_credentials_prefs*` exclusion (`REQ-DAT-032.3`), `commit = true` `last_backup_*` prefs, `drive.file` scope, and all existing caller/test signatures remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `BackupOrchestrator.executeBackupAndUpload()` acquires a real `BackupManager.BackupLock` on thread $T_A$ and suspends across cloud uploads resuming on thread $T_B \neq T_A$ (or cancels mid-upload), *When* execution completes or cancels, *Then* `BackupLock.close()` unlocks `Mutex` and releases `FileLock` on $T_B$ and a subsequent `BackupManager.acquireLock()` succeeds immediately (zero permanent `LOCK_CONTENTION`), while concurrent callers during an active backup still receive `null` / `LOCK_CONTENTION`.
• *Given* a WAL-mode database where `VACUUM INTO` fails and `checkpointWithRetry` returns `false`, an unmanaged `.db` + `-wal` pair, an empty `PRAGMA integrity_check` cursor, and live `shared_prefs`/`datastore` directories with transient `.bak`/`.tmp` and `auth_credentials_prefs*` files, *When* `BackupManager` snapshots, verifies, and bundles, *Then* WAL frames are preserved and verified, empty/multi-row integrity cursors return `false`, and isolated staged copies exclude credentials and transient files with full `finally` cleanup.
• *Given* coroutine cancellation on all 5 cloud backup `suspend` functions, a failing Dropbox download, an SDK-refreshed `DbxCredential`, a Google Drive restore on a missing folder hierarchy, and `BackupWorker` with `runAttemptCount >= 3` or invalid/`<= 0` `backup_interval_days`, *When* executed, *Then* `CancellationException` propagates in all 5 methods, partial Dropbox downloads leave zero corrupt files, refreshed `DbxCredential` is persisted, Drive restore never creates folders, `BackupWorker` returns `Result.failure()` at retry cap, and `backup_interval_days` clamps safely to `>= 1L`.

**Invariants**: Zero SQLite schema changes; `0` UI/Compose or `strings*.xml` edits; `BackupManager.acquireLock`/`createBackup` 1-arg and 2-arg public signatures & MockK arity preserved (`Rule 75`); `auth_credentials_prefs*` exclusion preserved (`REQ-DAT-032.3`); all 5 target files remain strictly `<= 500` LoC (`<= 1,500` ceiling).

---

### REQ-MIG-066: Atomic, Clobber-Free Full Restore, Non-Destructive Rollback, Durable `RestoreJournalManager`, Fail-Closed Schema Registry & ZIP Ratio/Duplicate Hardening (`ATT-10199`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-066`
- **System Requirement(s)**: `SYSREQ-DEX-005`, `SYSREQ-DEX-006`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MigrationEngine.kt`, `RestoreJournalManager.kt`, `DatabaseSchemaRegistry.kt`, `SecureZipExtractor.kt`, `AuthCredentialsStore.kt`, `DatabaseBackfillManager.kt`, `PeriodsRepository.kt`, `WorkoutRepository.kt`, `WorkoutClimbIngestionCoordinator.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: KW50 Code & Architecture Review (`ATT-10181`, Finding `G-02 [Critical]`) identified four severe data-integrity and security defects across full `.attbackup` restore: (1) post-swap in-process `SharedPreferences` commits/applies (`AuthCredentialsStore.sanitizeAfterRestore`, `PeriodsRepository.cleanupObsoletePeriodDatabases`, and `PREF_CLIMBS_WORKOUT_BACKFILL_V1` removal) flush stale pre-restore `SharedPreferencesImpl` memory caches over newly restored XML files; (2) `performFullRestore()` runs without `BackupManager.acquireLock` or `DatabaseConnectionManager.databaseLock.writeLock()` and without usable disk-space pre-checks; (3) `executeEmergencyRollback()` wipes `databasesDir` without closing open DB handles, ignores `copyRecursively` boolean returns, and deletes `rollbackDir` in `finally` even on copy failure; and (4) `RestoreJournalManager` uses non-atomic un-synced `writeText` and misses `legacyCacheFile` on `clearJournal`, `DatabaseSchemaRegistry.isVersionSupported` fails open for unknown/future `.db` files, and `SecureZipExtractor` lacks duplicate file entry rejection and compression-ratio bomb checks (`ATT-10199`, refining `REQ-MIG-040`, `REQ-MIG-041`, `REQ-DAT-032.3`, `REQ-MAP-066.3`, `REQ-PER-056.4`).
- **Description**:
  1. *Zero Post-Swap `SharedPreferences` Clobber & Pre-Swap Disk-Only Sanitization (`REQ-MIG-066.1`)*: `MigrationEngine.performFullRestore()` SHALL perform zero in-process `SharedPreferences` reads or writes after swapping `shared_prefs/` on disk by evaluating `GoogleSignIn` and executing pre-swap sanitization on `tempDir` before acquiring `databaseLock.writeLock()` via Android Harmony-safe XXE-hardened DOM (`AuthCredentialsStore.sanitizeStagedPreferencesDirectory(stagingPrefsDir, resetGoogleDrive, additionalKeysToRemove)` deleting `auth_credentials_prefs*`, promoting orphan `*.xml.bak` before deleting all `*.xml.bak`, rejecting `<!DOCTYPE`/`<!ENTITY` with `SecurityException` and malformed XML with `IOException`, wrapping `setFeature`/`setAttribute` in `runCatching` with an empty `EntityResolver` and `doc.doctype == null`, stripping `ALL_CREDENTIAL_KEYS_TO_SANITIZE`, resetting `uploadToDropbox="false"` and conditional `uploadToGoogleDrive="false"`, and rewriting via temp + `fd.sync()` + atomic move strictly when `modified == true`) plus disk-only `PeriodsRepository.cleanupObsoletePeriodDatabasesInDirectory(restoredDatabases)`.
  2. *Durable Marker-File Climbs Backfill Trigger (`REQ-MIG-066.2`)*: When restoring an archive lacking `Climbs.db`, `MigrationEngine` and `DatabaseBackfillManager` SHALL trigger post-restore climbs backfill without mutating in-process `SharedPreferences` by stripping `PREF_CLIMBS_WORKOUT_BACKFILL_V1` from staged XML pre-swap and persisting an `fsync`-backed `filesDir` marker (`climbs_backfill_after_restore.flag`, cleared when `Climbs.db` is present) that `WorkoutRepository.triggerHistoricalClimbBackfillIfPending()` and `backfillHistoricalClimbs()` honor even when `PREF_CLIMBS_WORKOUT_BACKFILL_V1 == true` before deleting the marker strictly when `!hadFailure`.
  3. *Synchronized Restore Swap & Usable Disk-Space Pre-Check (`REQ-MIG-066.3`)*: `MigrationEngine.performFullRestore()` SHALL serialize full restores under outer `BackupManager.acquireLock(context)` (returning `false` immediately on contention) and inner `DatabaseConnectionManager.databaseLock.writeLock()` (both released strictly before invoking `appRestarter(context)`), abort cleanly with `false` and untouched live state when usable disk space is below `backupFile.length()` pre-extract or below `(liveBytes * 1.5).toLong()` pre-rollback, verify all rollback and swap `renameTo`-fallback `copyRecursively()` boolean results, and gate emergency rollback strictly behind `swapStarted == true` (set only after full snapshot verification and durable `STAGED`/`SWAPPING` journal persistence).
  4. *Safe Non-Destructive `executeEmergencyRollback()` & Retryable Failure Retention (`REQ-MIG-066.4`)*: `MigrationEngine.executeEmergencyRollback(context)` SHALL select `primaryRollbackDir` only when `File(primaryRollbackDir, "databases").listFiles()?.isNotEmpty() == true` before falling back to `cacheRollbackDir`, acquire `DatabaseConnectionManager.databaseLock.writeLock()`, close all active DB connections via `closeOpenDatabaseConnections(context)` before wiping `databasesDir`, verify every `copyRecursively()` boolean return, delete `rollbackDir` strictly upon complete copy success, and retain both `rollbackDir` and any active `RestoreJournalManager` phase intact on copy failure (preventing `RestoreJournalManager.recoverInterruptedRestoreIfNecessary()` from clearing the journal or purging `backup_rollback`) so recovery retries on subsequent launch.
  5. *Atomic `fsync`-Backed `RestoreJournalManager` & Dual-File Cleanup (`REQ-MIG-066.5`)*: `RestoreJournalManager` SHALL persist non-`IDLE` phases to `primaryFile` (`File(dataDir, "restore_journal.state")`) atomically via co-located temp file + `flush()` + `fd.sync()` + `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)` (with `REPLACE_EXISTING` fallback, deleting `legacyCacheFile` on primary write and exposing throwing `recordPhaseOrThrow()` for pre-swap `STAGED`/`SWAPPING` guards) and delete both `primaryFile` and `legacyCacheFile` (plus any stray `.tmp`) on `clearJournal(context)` and `recordPhase(context, IDLE)`.
  6. *Fail-Closed `DatabaseSchemaRegistry` & `SecureZipExtractor` Duplicate / Ratio Bomb Hardening (`REQ-MIG-066.6`)*: Pre-restore archive validation and extraction SHALL fail closed by rejecting negative or unregistered `.db` filenames in `DatabaseSchemaRegistry.isVersionSupported()` (while explicitly allowlisting retired `PeriodSummaries.db`, `PeriodSummaries_v*.db`, and `PebbleView.db` via `isRetiredLegacyDatabase()` outside `getSupportedDatabases()`/`getMaxSupportedVersion()`), rejecting multi-row `PRAGMA integrity_check` cursors in `MigrationEngine.validateBackupArchive()`, and throwing `SecurityException` (purging `destDir`) in `SecureZipExtractor` on duplicate normalized regular-file entry paths (`!entry.isDirectory`) or compression ratios exceeding `MAX_COMPRESSION_RATIO = 100.0` once decompressed bytes reach `MIN_BYTES_FOR_RATIO_CHECK = 10 MB` via `ZipInputStream(CountingInputStream(BufferedInputStream(FileInputStream(archiveFile))))` with `512L` streaming tolerance and exact post-`closeEntry()` verification.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-MIG-040` (`SecureZipExtractor.kt`), `REQ-MIG-041` (`MigrationEngine.kt`, `RestoreJournalManager.kt`, `DatabaseSchemaRegistry.kt`), `REQ-DAT-032.3` (`AuthCredentialsStore.kt`), `REQ-MAP-066.3` (`MigrationEngine.kt`, `WorkoutRepository.kt`), and `REQ-PER-056.4` (`DatabaseSchemaRegistry.kt`, `PeriodsRepository.kt`, `MigrationEngine.kt`).
2. *Historical Origin & Commit Trace*: `ATT-3982`, `ATT-3989`, `ATT-4023`, `ATT-6691` (`64c23679`), `ATT-8122` (`01f03b20`), `ATT-8130` (`e079ff04`), `ATT-8131` (`cec4cbc3`), and `ATT-9720`.
3. *Root Reason for Existing Formulation*: `DatabaseSchemaRegistry.isVersionSupported` returned `true` on `null` so pre-`ATT-8131`/`ATT-8130` archives containing retired `PeriodSummaries.db`/`PebbleView.db` remained restorable (`TST-PER-056.4`); post-swap `SharedPreferences` calls predated the `ATT-9720` cache-clobber discovery.
4. *Preservation of Core Invariants*: Retired `PeriodSummaries.db`, `PeriodSummaries_v*.db`, and `PebbleView.db` remain restorable and purged without polluting `getSupportedDatabases()`/`getMaxSupportedVersion()`; `AuthCredentialsStore.sanitizeAfterRestore(context)` & `PeriodsRepository.cleanupObsoletePeriodDatabases(context, force)` stay preserved for direct callers/tests; lock order aligns 100% with `ATT-10198` (`BackupManager.acquireLock` -> `databaseLock.writeLock()`); `WorkoutRepository.kt <= 5,117` LoC; `0` UI/string changes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* live in-memory default `SharedPreferences` holding stale values (`athlete_name="Stale"`, `climbs_workout_backfill_v1=true`) and an `.attbackup` archive containing `athlete_name="Restored"`, legacy `stravaToken`, `uploadToDropbox=true`, and `PeriodSummaries.db` (without `Climbs.db`), *When* `MigrationEngine.performFullRestore()` completes, *Then* restored on-disk XML preserves `athlete_name="Restored"`, strips `stravaToken` and `climbs_workout_backfill_v1`, sets `uploadToDropbox="false"`, deletes `auth_credentials_prefs.xml` & `PeriodSummaries.db`, writes `climbs_backfill_after_restore.flag`, and executes zero post-swap `SharedPreferences` commits/applies.
• *Given* an active `BackupManager.acquireLock(context)` OR insufficient usable disk space (`usableSpace < required`), *When* `performFullRestore()` executes, *Then* it returns `false` cleanly with zero mutation to live databases, preferences, or datastore.
• *Given* an active rollback snapshot and an open SQLite handle or failing rollback copy (`ENOSPC`/unwritable target), *When* `executeEmergencyRollback()` or `RestoreJournalManager.recoverInterruptedRestoreIfNecessary()` executes, *Then* open DB handles are closed prior to wipe, successful copy restores data and deletes `rollbackDir`, and failed copy retains `rollbackDir` and active journal intact for retry.
• *Given* `RestoreJournalManager` writing/clearing across `primaryFile` and `legacyCacheFile`, `DatabaseSchemaRegistry` inspecting unknown vs retired legacy `.db` files, and `SecureZipExtractor` reading duplicate file entries or `> 100:1` compression-ratio zip bombs, *When* executed, *Then* journal writes are atomic+`fsync`ed, `clearJournal` removes both files, unknown `.db` files fail closed while `PeriodSummaries.db`/`PebbleView.db` pass, and duplicate entries or ratio bombs throw `SecurityException` and purge `destDir`.

**Invariants**: Lock order `BackupManager.acquireLock` -> `databaseLock.writeLock()` (`ATT-10198` parity); zero post-swap `SharedPreferences` commits/applies; `rollbackDir` & active journal retained on rollback failure; retired legacy DB compatibility (`REQ-PER-056.4`); `DatabaseSchemaRegistryParityContractTest` 100% green; `WorkoutRepository.kt <= 5,117` LoC; `0` UI/string/SQLite schema changes.

---

### REQ-MIG-067: SAF `DISPLAY_NAME` Path-Traversal Hardening, Cancellation-Safe `interactionSemaphore`, `Locale.ROOT` `.FIT` Parity, Decoupled Cloud Tab Gating, Off-Main UI I/O & 9-Locale Migration Strings (`ATT-10200`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MIG-067`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BackupRestoreViewModel.kt`, `SafDirectoryScanner.kt`, `ImportBackupTabsScreen.kt`, `ImportMappingDialog.kt`, `AutoImportTabContent.kt`, `BackupTabContent.kt`, `SecureZipExtractor.kt`
- **Localization Parity**: `33` keys in `app/src/main/res/values*/strings_migration.xml` across all `9` locales (`EN`, `DE`, `ES`, `FR`, `IT`, `JA`, `NL`, `PL`, `PT`), reusing `R.string.restore_failed` & `R.string.unknown`, zero emojis (`ATT-5400`).
- **Rationale**: KW50 Code & Architecture Review (`ATT-10181`, Finding `G-03 [Critical]`) identified critical security, concurrency, locale, threading, crash, and localization defects across the Backup/Restore/Import ViewModel and Compose UI: unsanitized SAF `OpenableColumns.DISPLAY_NAME` path traversal enabling overwrite/deletion of arbitrary app-private files, leaked `.attbackup` restore temp files, permanent `interactionSemaphore` permit leaks & non-atomic `_interactionQueue` mutations on cancellation, Turkish (`tr`) locale `.FIT` matching failures and swallowed `CancellationException`s, Restore/Import/Auto-Import tabs wrongly gated on `uploadBackupTo*()`, IO-thread `onBackupReady` (`startActivity`), `LinearProgressIndicator` `0/0 = NaN` crash, Main-thread Compose/SAF I/O, unkeyed `ImportMappingDialog` `remember` state, `1970` epoch formatting when `timestamp <= 0L`, and ~38 hardcoded English UI strings (`ATT-10200`, extending `REQ-MIG-017`, `REQ-MIG-036`, `REQ-MIG-040`, `REQ-MIG-052`, `REQ-MIG-061`).
- **Description**:
  1. *SAF `DISPLAY_NAME` Path-Traversal Hardening & Guaranteed Temp Cleanup (`REQ-MIG-067.1`)*: `BackupRestoreViewModel` and `SecureZipExtractor` SHALL stage every SAF-imported workout inside a dedicated per-import temporary subdirectory under `cacheDir/import_temp/`, sanitize `OpenableColumns.DISPLAY_NAME` (and fallback format extensions) within per-file error containment rejecting traversal characters (`..`, `/`, `\`), control characters (`0x00..0x1F`, `0x7F`), Windows drive-letter prefixes (`^[A-Za-z]:` while preserving ISO timestamp colons), existing or dangling symbolic links, and canonical-path escapes via `SecurityException`, derive the file extension from the sanitized staged filename, and unconditionally delete both the per-import directory and all `.attbackup` restore staging files (`restoreFromDropbox`, `restoreFromGoogleDrive`, `performFullRestore`) on every success, failure, and cancellation exit path.
  2. *Cancellation-Safe `interactionSemaphore` Release, Atomic Queue Updates & Exception-Safe Restore Flows (`REQ-MIG-067.2`)*: `BackupRestoreViewModel` SHALL protect cluster-candidate interaction awaiting with balanced permit acquisition/release and guaranteed exit removal of the exact `ClusterInteraction` entry, atomically dequeue the head entry in `provideClusterDecision()` before completing its deferred decision, and catch non-cancellation failures across `createBackup`, `restoreFromDropbox`, and `restoreFromGoogleDrive` into localized error states while preserving `Unit` return contracts.
  3. *`Locale.ROOT` Format/Extension Handling & `CancellationException` Propagation (`REQ-MIG-067.3`)*: `BackupRestoreViewModel`, `SafDirectoryScanner`, `ImportBackupTabsScreen`, `AutoImportTabContent`, and `BackupTabContent` SHALL perform all format and extension case conversions using `Locale.ROOT` (preserving `.FIT` imports, scans, and segmented selectors under `Locale("tr")`) and propagate coroutine cancellation across `SafDirectoryScanner` traversal loops (preserving explicit `cancelSignal` early returns) and every exception-handling block in `SafDirectoryScanner` and `BackupRestoreViewModel`.
  4. *Decoupled Cloud Tab Gating, Main-Thread Backup Callback, NaN-Safe Progress & Non-1970 Timestamp (`REQ-MIG-067.4`)*: `ImportBackupTabsScreen`, `BackupRestoreViewModel`, and `BackupTabContent` SHALL decouple account-connection flags for Import, Auto-Import, and Restore from backup-upload flags used by the Backup tab, reset loading state and invoke `createBackup`'s `onBackupReady` callback strictly on the main UI thread, return `0f` when `total <= 0` and clamp positive ratios within `[0, 1]` on `LinearProgressIndicator` (preventing both `0/0 = NaN` crashes and `current > 0, total <= 0` false 100% progress), and guard `timestamp <= 0L` so `1970` epoch timestamps are never displayed.
  5. *Off-Main Compose/SAF I/O, Nullable Async Hydration in `ImportMappingDialog` & 9-Locale String Parity (`REQ-MIG-067.5`)*: `ImportBackupTabsScreen`, `ImportMappingDialog`, `AutoImportTabContent`, and `BackupRestoreViewModel` SHALL execute SAF display-name queries (capturing the active format prior to background dispatch), screen-level automatic backup timestamp refreshes, cluster scoring, and sport/equipment repository reads off the main UI thread, initialize `ImportMappingDialog` sport/equipment lists as unloaded until I/O completes (disabling confirmation until both lists finish loading, keying state to `analysis`/item IDs, and preserving user edits during hydration), and localize all ViewModel status/success/error strings and Auto-Import connected labels across all 9 supported locales in `values*/strings_migration.xml`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Extends `REQ-MIG-017` (`ATT-349`/`ATT-493`), `REQ-MIG-036` (`ATT-3472`/`ATT-4518`), `REQ-MIG-040` (`ATT-3982`), `REQ-MIG-052` (`ATT-7748`), and `REQ-MIG-061` (`ATT-8135`) via net-new `REQ-MIG-067`.
2. *Historical Origin & Commit Trace*: `ATT-349` introduced `Semaphore(3)` without `try/finally`; `ATT-3982` introduced `SecureZipExtractor.sanitizeDriveFileName` for cloud downloads but omitted SAF `DISPLAY_NAME`; `ATT-4588` coupled `uploadBackupTo*()` into shared tab connection flags.
3. *Root Reason for Existing Formulation*: Shared tab connection flags assumed backup and restore required identical settings; `UiState` strings began as English prototypes prior to full 9-locale parity enforcement.
4. *Preservation of Core Invariants*: `@JvmOverloads` `BackupRestoreViewModel` reflective constructor (`AndroidViewModelReflectionContractTest`), `Semaphore(3)` backpressure, `ImportEngine` staging reuse (`REQ-MIG-061.5`), `BackupOrchestrator` backup-upload gating, `auto_import_cloud_connected` resource key, and 5-tab `HorizontalPager` layout remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a SAF URI returning `DISPLAY_NAME = "../databases/WorkoutSummaries.db"` (or `"a\\b.fit"`, `"bad\u0000.fit"`), *When* `importWorkoutFiles` runs, *Then* traversal is rejected via `SecurityException` without writing/deleting outside files and per-import temp dir is deleted in `finally`; failed/cancelled cloud or SAF full restores leave zero `.attbackup` temp files in `cacheDir`.
• *Given* repeated cancellations during `onNewClusterCandidate` `deferred.await()` and concurrent `provideClusterDecision` + enqueue calls, *When* cancelled or completed, *Then* dead entries are removed atomically, all 3 `interactionSemaphore` permits remain available, and zero interactions are dropped.
• *Given* `Locale("tr", "TR")`, connected cloud accounts with `uploadBackupTo* == false`, `createBackup` on background `ioDispatcher`, `UiState.Progress(0, 0, ...)`, `LastBackupInfo(0L, "SUCCESS")`, and switching `AnalysisResult` payloads in `ImportMappingDialog`, *Then* `.FIT` import/scan/UI succeed, `CancellationException` propagates, Restore/Import/Auto-Import remain enabled, `onBackupReady` runs on `Dispatchers.Main`, progress renders finite `0f`, `1970` never appears, `ImportMappingDialog` resets & hydrates off-Main, and all `9/9` locales pass `TranslationParityTest`.

**Invariants**: `@JvmOverloads` constructor preserved (`AndroidViewModelReflectionContractTest`); `0` SQLite schema changes; all modified/extracted files `<= 1,500` LoC; `auto_import_cloud_connected` key preserved; `TranslationParityTest` 100% green across 9 locales.

---

### REQ-EXP-056: Opt-In Synchronized Raw Cycling Radar Telemetry Sidecars (`.radar_raw.csv.gz`) for Offline Analysis (`ATT-10547`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-EXP-056`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-DEX-001`, `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RadarRawTelemetryRecorder.kt`, `RadarRawSidecarRecovery.kt`, `RadarRawTelemetryRow.kt`, `RawSensorSidecarFiles.kt`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, `SensorDiagnosticBundlePackager.kt`
- **Localization Parity**: `N/A — 0 string changes`
- **Rationale**: Recording raw cycling radar frames alongside smartphone raw IMU/GNSS telemetry (`REQ-EXP-045`) on the identical monotonic `CLOCK_BOOTTIME` (`elapsedRealtimeNs`) timebase enables deterministic offline correlation, latency measurement, curve-compensation tuning, static mount-angle analysis, and real-world replay without bloating `WorkoutSamples.db` (`ATT-10547`, Epic `ATT-1286`).
- **Description**:
  1. *Zero-Overhead Opt-In Guard & Bounded Lazy Session Recording (`REQ-EXP-056.1`)*: The radar sidecar recorder SHALL allocate zero background writer resources and create zero `.radar_raw.csv.gz` or `.tmp` files while the existing *"Record Smartphone Raw Telemetry"* opt-in preference (`recordSmartphoneRawTelemetryEnabled`) is disabled (default `false`), and when enabled during an active workout lazily open `files/raw_sensor/<fileBaseName>.radar_raw.csv.gz.tmp` strictly upon the first radar frame (or salvaged resume rows), buffer frames non-blockingly under drop-oldest backpressure with dropped-frame accounting, flush compressed output periodically (at least every `256` rows or `5 s`), and atomically finalize `.tmp` to `.radar_raw.csv.gz` upon session stop while discarding zero-row sessions cleanly.
  2. *Synchronized Multi-Transport Wire & Target Schema (`REQ-EXP-056.2`)*: During active opt-in workout recording, the system SHALL capture incoming cycling radar frames from BLE V2 (`6a4e3204`), BLE V1 (`6a4e3203`), and ANT+ (`0x28` Pages `0x30`/`0x31`) asynchronously without blocking transport callbacks, writing a `# metadata:` header followed by an 18-column CSV schema containing unified `CLOCK_BOOTTIME` (`elapsedRealtimeNs`), wall-clock `epochMs`, monotonic `frameSeq`, protocol tag (`BLE_V2`, `BLE_V1`, `ANT_PLUS`), sanitized `sourceId`, raw wire `payloadHex`, `targetCount`, `targetIndex`, and decoded per-target fields (`targetId`, `rangeMeters`, `lateralOffsetMeters`, `approachSpeedMps`, `lateralSpeedMps`, `widthMeters`, `lengthMeters`, `vehicleSizeCategory`, `threatLevel`, `laneState`).
  3. *Crash Salvage, Export, Retention & Cascade Deletion Parity (`REQ-EXP-056.3`)*: Across workout resume, `FileFormat.RAW_SENSOR` export (Local Downloads, Dropbox, Google Drive), diagnostic bundle packaging, rolling retention pruning, and single/bulk workout cascade deletion, the system SHALL salvage intact validated CSV rows from crash-truncated `.radar_raw.csv.gz.tmp` archives (discarding partial trailing bytes), export finalized `.radar_raw.csv.gz` archives alongside `.polar_raw.csv.gz` and `.phone_raw.csv.gz`, and delete or prune all radar sidecar, `.tmp`, and `.salvage` artifacts symmetrically.
  4. *Mid-Workout Disconnect, Reconnect & Transport-Switch Resilience (`REQ-EXP-056.4`)*: When a cycling radar disconnects and reconnects mid-workout or switches between BLE and ANT+ transports during an active recording session, the workout-scoped radar sidecar session SHALL remain open without crashing or losing the active writer, continue appending subsequent frames with monotonic `frameSeq` and per-frame protocol/source attribution, and finalize a valid RFC-1952 gzip archive upon workout end.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-EXP-056` extending `REQ-EXP-045` (`ATT-9348`, smartphone raw sidecars) and `REQ-EXP-044` (`ATT-8020`, `FileFormat.RAW_SENSOR` export & diagnostic ZIP) across `banalservice/devices/raw/`, `BTLERadarDevice.java`, `ANTBikeRadarDevice.kt`, `TrackerService.java`, `RawSensorSidecarFiles.kt`, and `SensorDiagnosticBundlePackager.kt`.
2. *Historical Origin & Commit Trace*: `ATT-8019`/`ATT-8020` created `files/raw_sensor/`, `FileFormat.RAW_SENSOR`, and `PolarRawTelemetryPruner`; `ATT-9348` introduced `RawSensorSidecarFiles` and `CLOCK_BOOTTIME` `.phone_raw.csv.gz` sidecars; `ATT-9578` (`REQ-SET-131`) added O(1) non-blocking `isRecordSmartphoneRawTelemetryEnabled`; `ATT-10115` (`REQ-SET-147.3`) introduced `RawSidecarAtomicFileMover` and outside-lock session draining.
3. *Root Reason for Existing Formulation*: High-frequency raw telemetry is persisted outside SQLite to prevent `WorkoutSamples.db` bloat, with strict opt-in gating and bounded drop-oldest queues protecting live sensor callbacks.
4. *Preservation of Core Invariants*: Zero SQLite schema changes; zero changes to `.polar_raw.csv.gz` / `.phone_raw.csv.gz` schemas, `FileFormat.RAW_SENSOR` enum, `includeGps` privacy gating for `.phone_raw.csv.gz`, or live radar alert/overlay/1-Hz scalar behavior.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `recordSmartphoneRawTelemetryEnabled` is `false` (default), *When* a workout runs with active BLE V2/V1 or ANT+ radar frames, *Then* zero `.radar_raw.csv.gz` or `.tmp` files are created and zero recorder coroutines/channels/per-frame objects are allocated.
• *Given* `recordSmartphoneRawTelemetryEnabled` is `true` and a workout is actively recording, *When* BLE V2 (`6a4e3204`), BLE V1 (`6a4e3203`), and ANT+ (`0x30`/`0x31`) frames arrive, *Then* frames write asynchronously to `files/raw_sensor/<fileBaseName>.radar_raw.csv.gz` with `elapsedRealtimeNs`, `epochMs`, `frameSeq`, protocol tag, wire hex, and decoded target fields without blocking GATT/ANT callbacks, while non-radar rides leave zero files.
• *Given* a crash-truncated `.radar_raw.csv.gz.tmp` or finalized `.radar_raw.csv.gz`, *When* resume salvage, `RawSensorSidecarFiles.resolveExportableSidecars()`, retention pruning, diagnostic bundling, or workout cascade deletion executes, *Then* intact rows salvage cleanly, finalized radar sidecars export alongside Polar/Phone sidecars, and pruning/cascade deletion removes all `.radar_raw.csv.gz*` artifacts.
• *Given* a radar disconnects/reconnects or switches between BLE and ANT+ mid-workout, *When* recording resumes and stops, *Then* no crash or dropped writer occurs and the finalized gzip archive decompresses cleanly with chronologically valid CSV rows across both transports.

**Invariants**: Zero SQLite schema migrations; zero UI/string changes (`0` localization deltas); zero impact on live radar alerts, overlay, or 1-Hz scalar sensors; `full_backup_content.xml` / `data_extraction_rules.xml` continue excluding `raw_sensor`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.99` | 2026-12-14 | Lane 3 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Promoted `REQ-EXP-056` (`.1`–`.4`) to `[Verified]` after Gate 3 (`ATT-10556`) PASS implementation across `RadarRawTelemetryRow.kt` (`485`), `RadarRawSidecarRecovery.kt` (`278`), `RadarRawTelemetryRecorder.kt` (`611`), `RawSensorSidecarFiles.kt` (`191`), `BTLERadarDevice.java` (`1,489/1,500`), `ANTBikeRadarDevice.kt` (`720`), `TrackerService.java` (`3,205/3,220`), and `SensorDiagnosticBundlePackager.kt` (`240`), `148/148` Tier-1 targeted & contract tests PASS across `10` suites (`0` fail/err/skip), `0` compiler warnings on modified files, live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` (`ATT-10547_emulator_smoke.png`, `0` phantom `raw_sensor` files on default opt-out), SWE.2/SWE.3/SYS.2 doc grounding, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10547/`). |
| `1.0.98` | 2026-12-14 | Lane 1 Author (`ATT-10547`, `--as agent1`) | `ATT-10547` | Added `[Planned]` `REQ-EXP-056` (`.1`–`.4`, `SYSREQ-TRK-001`, `SYSREQ-DEX-001`, `SYSREQ-DEX-004`, Q1–Q5 compliant) for opt-in `CLOCK_BOOTTIME`-synchronized `.radar_raw.csv.gz` sidecar recording across BLE V2 (`6a4e3204`), BLE V1 (`6a4e3203`), and ANT+ (`0x30`/`0x31`), crash `.tmp` salvage, `RAW_SENSOR` export/pruning/cascade-deletion parity, and disconnect/transport-switch resilience (`N/A - 0 string changes`). |
| `1.0.97` | 2026-12-12 | Lane 2 Author (`ATT-10200`, `--as agent1`) | `ATT-10200` | Promoted `REQ-MIG-067` (`.1`–`.5`) to `[Verified]` after Gate 3 (`ATT-10468`) PASS implementation across `SecureZipExtractor.kt` (`429/435`), `SafDirectoryScanner.kt` (`146/150`), `BackupRestoreViewModel.kt` (`1,284/1,290`), `ImportMappingDialog.kt` (`184/185`), `ImportBackupTabsScreen.kt` (`1,305/1,310`), `AutoImportTabContent.kt` (`476/480`), `BackupTabContent.kt` (`395/395`), and 9-locale `values*/strings_migration.xml` (`33` keys), `:app:detekt` `0` findings, `0` production compiler warnings, Tier-1 targeted & localization/contract unit/Compose tests PASS, live `emulator-5554` 4-tab visual verification (`CRASH_LOGCAT_CLEAN`, 4 `Rule 8.5`-inspected screenshots), and `auto_gate.py` SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10200/`). |
| `1.0.96` | 2026-12-12 | Lane 2 Author (`ATT-10200`, `--as agent1`) | `ATT-10200` | Gate 3 (`ATT-10468`) Rev 1 alignment on `[Planned]` `REQ-MIG-067`: added control-char (`0x00..0x1F`, `0x7F`), Windows drive-prefix (`^[A-Za-z]:`, preserving ISO timestamps), and dangling/existing symlink rejection + try-scoped sanitization; balanced semaphore/atomic dequeue & exception-safe `createBackup`/`restoreFrom*` (`Unit` return preserved); `SafDirectoryScanner` active cancellation propagation; `total <= 0 -> 0f` progress guard; and `Rule 82` nullable async hydration with disabled `OK` until loaded in `ImportMappingDialog`. |
| `1.0.95` | 2026-12-12 | Lane 2 Author (`ATT-10200`, `--as agent1`) | `ATT-10200` | Added `[Planned]` `REQ-MIG-067` (`.1`–`.5`, `SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`) for SAF `DISPLAY_NAME` path-traversal sanitization & temp cleanup, cancellation-safe `interactionSemaphore` & atomic queue CAS, `Locale.ROOT` `.FIT` parity & `CancellationException` propagation, decoupled cloud tab gating, Main-thread `onBackupReady`, NaN-safe progress, non-1970 timestamp guard, off-Main Compose/SAF I/O, keyed `ImportMappingDialog`, and 9-locale `strings_migration.xml` parity (`33` keys). |
| `1.0.94` | 2026-12-11 | Lane 1 Author (`ATT-10199`, `--as agent1`) | `ATT-10199` | Promoted `REQ-MIG-066` (`.1`–`.6`) to `[Verified]` after Stage 4–5 implementation across `MigrationEngine.kt` (`501/540` LoC), `RestoreJournalManager.kt` (`176/180` LoC), `DatabaseSchemaRegistry.kt` (`106/115` LoC), `SecureZipExtractor.kt` (`408/435` LoC), `AuthCredentialsStore.kt` (`584/590` LoC), `DatabaseBackfillManager.kt` (`791/795` LoC), `PeriodsRepository.kt` (`660/665` LoC), `WorkoutRepository.kt` (`5,081/5,117` LoC), and `WorkoutClimbIngestionCoordinator.kt` (`220/1,500` LoC), `134/134` Tier-1 targeted & contract tests PASS across `25` suites (`423/423` dependent Android tests across `80` suites + `25/25` Python tests in `auto_gate.py`), `:app:detekt` `0` diff findings, live `emulator-5554` debug install & cold-boot smoke (`0` crashes, `ATT-10199_emulator_smoke.png`), `verify_requirement_governance.py` exit `0`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10199/`). |
| `1.0.93` | 2026-12-11 | Lane 1 Author (`ATT-10199`, `--as agent1`) | `ATT-10199` | Gate 3 (`ATT-10455`) Rev 1 alignment on `[Planned]` `REQ-MIG-066`: added `swapStarted` rollback gate + swap fallback boolean verification + throwing `recordPhaseOrThrow()`, Harmony-safe XXE/DOM + `*.xml.bak` handling + modify-only rewrite, pre-lock `GoogleSignIn`/staging sanitization, `CountingInputStream` layering with `10 MB` ratio floor & regular-file duplicate tracking, non-empty primary rollback selection, and `hadFailure` climbs marker guard. |
| `1.0.92` | 2026-12-11 | Lane 1 Author (`ATT-10199`, `--as agent1`) | `ATT-10199` | Added `[Planned]` `REQ-MIG-066` (`.1`–`.6`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`) for clobber-free pre-swap XML sanitization, durable climbs backfill marker, lock/space-guarded full restore, non-destructive emergency rollback, atomic `fsync` `RestoreJournalManager`, fail-closed `DatabaseSchemaRegistry` with retired legacy DB allowlist, and `SecureZipExtractor` duplicate entry + compression-ratio bomb guards. |
| `1.0.91` | 2026-12-11 | Lane 2 Author (`ATT-10198`, `--as agent1`) | `ATT-10198` | Added and promoted `REQ-MIG-065` (`.1`–`.6`, `SYSREQ-DEX-004`, `SYSREQ-DEX-005`) to `[Verified]` after Gate 3 (`ATT-10454`) PASS implementation across `BackupManager.kt` (`463/470` LoC), `BackupOrchestrator.kt` (`193/205` LoC), `DropboxBackupManager.kt` (`186/190` LoC), `GoogleDriveBackupManager.kt` (`168/175` LoC), and `BackupWorker.kt` (`147/160` LoC), `112/112` Tier-1 targeted & contract tests PASS across `19` suites (`0` fail/err/skip), static baselines clean (`detekt` `8168`, `lint` `128`, `pmd` `60`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10198/`). |
| `1.0.90` | 2026-12-11 | Lane 1 Author (`ATT-10193`, `--as agent1`) | `ATT-10193` | Promoted `REQ-EXP-055` (`.1`–`.5`) to `[Verified]` after Stage 4–5 implementation across `StravaUploader.kt` (`947` LoC), `StravaApiHttpSupport.kt` (`419` LoC), `StravaEquipmentSynchronizeThread.java` (`381` LoC), `EquipmentRepository.kt` (`416` LoC), `StravaEquipmentSyncWorker.kt` (`144` LoC), and `app/pmd-baseline.xml` (`62 -> 60` entries), `132/132` targeted Tier-1 tests PASS across `12` suites (`0` fail/err/skip), `:app:detekt` `0` diff violations, `:app:pmdMain` PASS, `check_static_analysis_baselines.py --require-pmd` PASS, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10193/`). |
| `1.0.89` | 2026-12-11 | Lane 1 Author (`ATT-10193`, `--as agent1`) | `ATT-10193` | Added `[Planned]` `REQ-EXP-055` (`.1`–`.5`, `SYSREQ-DEX-003`) with Chesterton's Fence audit for `StravaUploader` non-destructive error classification/cancellable polling/v2 duplicate persistence/localized radar dedup/duplicate flag preservation and `StravaEquipmentSynchronizeThread`/`EquipmentRepository`/`StravaEquipmentSyncWorker` hardening (`G-03`, `G-09`). |
| `1.0.84` | 2026-12-01 | Lane 3 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Stage 6 Bounce 1/5 & 2/5 heal alignment on `REQ-EXP-054.4`: added `TCXFileWriter.kt` `Long.MIN_VALUE` 0-based lap sentinel, restricted `FitFileWriter.kt` / `FitRunningDynamicsCodec.kt` `sessionRdAcc` fallback strictly to single-lap workouts lacking lap/persisted RD, removed off-by-one `lapSeq` accumulator fallback, and hardened `TrackerService.java` explicit VR validation via `RunningDynamicsMath.resolveVerticalRatioPct`. |
| `1.0.83` | 2026-12-01 | Lane 1 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Promoted `REQ-EXP-054` (`.1`–`.5`) to `[Verified]` after Gate 3 (`ATT-9985`) PASS implementation across all 27 production files (incl. `SensorSubCategory.RUNNING_DYNAMICS`, `SensorType` `68 -> 71` with ordinals `0..67` immutable, 4 unit-aware formatters, `RunningDynamicsMath`, 9-locale parity, `Laps.db` v3->v4 with `database.LapRunningDynamics` & zero `.ui.*` imports, `WorkoutRepository` `5,108/5,110` LoC with `saveLapWithRunningDynamics(workoutId, lap)` preserving 8-arg `saveLap`, `FitRunningDynamicsCodec` `226/260` LoC & 0/1-based multi-lap FIT round-trip, SWE.2/SWE.3 docs), `148/148` targeted Tier-1 unit & contract tests PASS across `22` suites (`0` fail/err/skip), `:app:detekt` `0` unbaselined findings, `:app:pmdMain` `0` new findings, live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` (`ATT-8191_emulator_smoke.png`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-8191/`). |
| `1.0.82` | 2026-12-01 | Lane 1 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Gate 3 (`ATT-9985`) Rev 2 alignment on `[Planned]` `REQ-EXP-054`: added `database.LapRunningDynamics` + thin `WorkoutRepository.saveLap` overload (`Rule 75` MockK arity, `<= 5,110` LoC, zero `.ui.*` imports in `LapsDatabaseManager.java`), preserved `rawLap >= 0` for 0-based multi-lap FIT round-trip without Lap 0/1 collision, wired `SensorType.getIconResId()` -> `ic_cadence`, tightened `GroundContactBalanceFormatter` `0.0..100.0` bounds + `formatDominant(leftPct)` Garmin FIT rule + `WorkoutDataMapper` `"--"` guard, and added `tracker_service.md` SWE.3 sync. |
| `1.0.85` | 2026-12-03 | Lane 1 Author (`ATT-9911`, `--as agent1`) | `ATT-9911` | Amended `REQ-DAT-052.4`/`.5` (`[Verified]`) for single-workout vs longitudinal 20m MMP parity (`ATT-9911`): `KEY_HISTORICAL_POWER_PEAK_BACKFILL_V2` re-run sentinel, broadened candidate selection (partial peaks, missing `POWER` summary extrema, `finished = 0`), per-workout `getTableName` isolation & case-insensitive table resolution, `WorkoutMmpBenchmarkQueries` read-path self-healing (`healedPersistedPeaks`), `WorkoutTimestampParser` ISO/`Z`/`.SSS` unification across `WorkoutRepository`/`WorkoutCropExtremaRecomputer`, `AthleteMmpBenchmarkQueries` `CAST(... AS REAL)` + `TRIM(...)`, `WorkoutSensorMergeEngine` notification, and `AthleteProfileViewModel.FinishedWorkoutSyncKey.excludeFromPrs` (`70/70` targeted tests PASS across 10 suites, `emulator-5554` clean). |
| `1.0.81` | 2026-12-01 | Lane 1 Author (`ATT-8191`, `--as agent1`) | `ATT-8191` | Added `[Planned]` `REQ-EXP-054` (`SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `SYSREQ-TRK-004`, `.1`–`.5`) for unified 5-metric Running Dynamics domain (`SensorSubCategory.RUNNING_DYNAMICS`, 3 appended `SensorType`s, metric/imperial formatters, 9-locale strings, auto-`VERTICAL_RATIO` derivation), `Laps.db` v3->v4 nullable RD migration + `.attbackup`/extrema persistence, and lossless Garmin FIT SDK `RecordMesg`/`LapMesg`/`SessionMesg` round-trip via `FitRunningDynamicsCodec`. |
| `1.0.80` | 2026-11-28 | Lane 2 Author (`ATT-9817`, `--as agent1`) | `ATT-9817` | Promoted `REQ-DAT-053` (`.1`–`.5`) to `[Verified]` after Stage 4–5 implementation, 21/21 targeted Gradle unit/migration/Compose/stress-locale/contract suites PASS (`0` new compiler warnings), live `emulator-5554` v33→v34 migration & Light/Excluded+90d/Dark/`de` screenshot inspection (`Rule 8.5`, `0` crashes/ANRs), and `docs/engineering/test_evidence/tickets/ATT-9817/` evidence bundle. |
| `1.0.79` | 2026-11-28 | Lane 2 Author (`ATT-9817`, `--as agent1`) | `ATT-9817` | Gate 3 (`ATT-9832`) Rev 2 alignment on `[Planned]` `REQ-DAT-053`: isolated DB-only `WorkoutMmpBenchmarkQueries` vs `ui/aftermath/WorkoutMmpRepositoryHelper.kt` (`REQ-PRO-050.5`), budgeted `SettingsDataStore.kt <= 1,500` & `SensorGridScreen.kt <= 1,953`, wired `TrackingTabGridContent.kt` & ViewModel-scoped `TrackOnMapAftermathViewModel` across all 5 hosts, added `LiveMmpCurveData.getBreakthroughs()` ceiling gate & `Rule 82` hydration. |
| `1.0.78` | 2026-11-28 | Lane 2 Author (`ATT-9817`, `--as agent1`) | `ATT-9817` | Added `[Planned]` `REQ-DAT-053` (`SYSREQ-TRK-005`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `.1`–`.5`) for duration-dependent physiological MMP PR ceilings (`5s<=2500W`, `1m<=1200W`, `5m<=700W`, `20m<=600W`), SQLite v34 `excludeFromPrs` column + UI toggle & reactive cache refresh (`WorkoutMmpCurveCard` + `EditWorkoutScreen`), configurable rolling PR reference windows (`42d`/`90d`/`12m`/`All-Time`) across `SettingsDataStore`/`LiveMmpCurveChart`/`WorkoutMmpCurveCard`, 9-locale parity, and SWE.2/SWE.3 doc sync. |
| `1.0.77` | 2026-11-28 | Lane 1 Author (`ATT-9849`, `--as agent1`) | `ATT-9849` | Added explicit `Derived (SW-only)` rationale to `REQ-DAT-049` `System Requirement(s)` (`--check-reverse-sys-trace` 100% pass). |
| `1.0.76` | 2026-11-28 | Lane 1 Author (`ATT-9820`, `--as agent1`) | `ATT-9820` | Added and verified `REQ-MIG-064` (`[Verified]`, `.1`–`.3`) for pure-JVM `WorkoutTimestampSanitizer` opening cold-start outlier stripping (`2011-02-04 -> 2013-03-05`) and gap-bounded `timeActive_s` (`<= 300 s`) across `GpxWorkoutParser`, timer-less `TcxWorkoutParser`/`FitWorkoutParser`, and `LegacyImportEngine.recalculateStats()`, verified by `88/88` targeted tests PASS across `15` suites (`0` fail/err/skip, `0` new compiler warnings). |
| `1.0.75` | 2026-11-27 | Lane 1 Author (`ATT-9778`, `--as agent1`) | `ATT-9778` | Stage 6 Bounce 1/5 heal: coalesced duplicate-timestamp incoming records and switched `WorkoutSensorMergeEngine.alignIncomingSamples` to per-sensor alignment (atomic GPS pair) so sparse missing streams are not shadowed by denser existing streams; removed unconditional `HRV_RMSSD`/`HRV_DFA_A1` insertion into `AccumulatedSensors` (relying on `HrvPostWorkoutRecomputer` conditional gating per `REQ-TRK-084.4`/`Rule 52`); added geodesic cumulative distance derivation (`Location.distanceBetween`) for GPS-only merges onto `0 m` workouts updating `DISTANCE_TOTAL_m`, `SPEED_AVERAGE_mps`, `DISTANCE_STREAM`, `GC_DATA`, and cluster matching; added 4 regression tests (`WorkoutSensorMergeEngineTest` `8/8`, `WorkoutSensorMergeIntegrationTest` `7/7`, `auto_gate.py` `296/296` across `57` suites) and refreshed SHA-256 bundle (`docs/engineering/test_evidence/tickets/ATT-9778/`). |
| `1.0.74` | 2026-11-27 | Lane 1 Author (`ATT-9778`, `--as agent1`) | `ATT-9778` | Promoted `REQ-MIG-063` to `[Verified]` after Gate 3 (`ATT-9781`) PASS implementation (`FitWorkoutParser.kt` UTC fix, `WorkoutSensorMergeRepository.kt` `949/1,500` LoC, `WorkoutSensorMergeEngine.kt` `750/1,500` LoC, format-aware `ExistingWorkoutsSnapshot.kt`, `LegacyImportEngine.kt` `ImportStatus.MERGED` + `FINISHED = 1` merge hook, `BulkImportBatchContext.kt`, `StravaBulkExportImporter.kt`, `AutoImportManager.kt`, `BackupRestoreViewModel.kt`, 9-locale `strings.xml` + `strings_auto_import.xml`, `docs/architecture.md` `v1.0.54`), `73/73` Tier-1 targeted tests PASS across `12` suites + `20/20` architecture/cleanliness contract tests (`0` fail/err/skip), `3/3` safety linters PASS, live `emulator-5554` `installDebug` smoke (`CRASH_LOGCAT_CLEAN`, `ATT-9778_emulator_boot.png`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9778/`). |
| `1.0.73` | 2026-11-27 | Lane 2 Author (`ATT-9778`, `--as agent1`) | `ATT-9778` | Gate 3 (`ATT-9781`) Rev 2 plan/spec hardening: added `FitWorkoutParser` UTC fix, metadata-preserving `assignClusterPreservingMetadata` (`+0 LoC` on `WorkoutClusterEngine.kt`) + `KnownLocationsRepository.recordWorkoutStart`, `HRV_DFA_A1`/`HRV_RMSSD`/`HRV_ARTIFACT_RATE` auto-provisioning, surgical `ExportType.FILE` (`!= UNWANTED`) invalidation, persisted-row summary derivation, cycling-dynamics extrema, all-format single-file merge summary, localized `AutoImportManager` status & Health Connect non-duplication, and cross-DB in-memory Strava join. |
| `1.0.72` | 2026-11-27 | Lane 2 Author (`ATT-9778`, `--as agent1`) | `ATT-9778` | Added `[Planned]` `REQ-MIG-063` (`SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `.1`–`.6`) for format-aware `ExistingWorkoutsSnapshot` fast-skip, `FINISHED = 1` duplicate resolution, all-or-nothing missing stream detection & `±2 s` UTC alignment (`WorkoutSensorMergeEngine` / `WorkoutSensorMergeRepository`), atomic `ALTER TABLE`/sample/`WorkoutRr.db` persistence with rollback, derived analytics/GPS/cluster/cache resync with metadata immutability, and `ImportStatus.MERGED` 9-locale reporting. |
| `1.0.71` | 2026-11-26 | Lane 2 Author (`ATT-9752`, `--as agent1`) | `ATT-9752` | Stage 6 Bounce 1/5 heal: fixed `ChannelClockAnchor.seedFloorElapsedMs` pre-salvage initialized anchor re-anchoring (`anchorElapsedMs = floorMs`, `anchorHwNs = lastHwNs`), propagated legacy v1 wildcard (`"" to channel`) floors via `wildcardChannelFloors` to existing & newly created named device clocks, flushed trailing dirty `# metadata:` snapshots on `stop()` before closing `writer`, added 3 regression tests (`PolarRawTelemetryRecorderTest` `15/15`, Bounce 1/5 targeted `146/146`, `auto_gate.py` `487/487` across `45` suites), and regenerated SHA-256 bundle (`docs/engineering/test_evidence/tickets/ATT-9752/`). |
| `1.0.70` | 2026-11-26 | Lane 2 Author (`ATT-9752`, `--as agent1`) | `ATT-9752` | Promoted `REQ-EXP-053` to `[Verified]` after Gate 3 (`ATT-9768`) PASS implementation (`PolarRawMetadata.kt` pure-JVM `devices[]` & balanced JSON parser, `RawTelemetryRow.kt` 12-col Schema v2 `deviceId` + sanitization & 11-col parity, `PolarRawTelemetryRecorder.kt` per-`(deviceId, channel)` `ChannelClockAnchor` discontinuity re-anchoring + lazy open + inline `# metadata:` updates + `GZIPOutputStream(..., syncFlush = true)`, `BluetoothConstants.java` / `PolarOfflineCapabilityStore.kt` / `PolarPmdStreamCoordinator.kt` DIS `0x2A26` firmware capture, `PolarOnlineStreamingBridge.kt` `1,474/1,500` LoC `ImuFrameListener.onRrSample` + `activeGyroSampleRateHz` + metadata push, `PolarRawSidecarRecovery.kt` v1/v2 12-col salvage & `maxElapsedMs` floor, `PolarRawTelemetryReader.kt` latest valid `# metadata:` snapshot, `OfflineTelemetryReplayHarness.kt` v2 per-device routing, `DropboxUploader.java` multi-sidecar summary parity, SWE.2/SWE.3 doc sync) and `270/270` targeted Tier-1 unit & contract tests PASS across `24` suites (`0` fail/err/skip; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9752/`). |
| `1.0.69` | 2026-11-26 | Lane 3 Author (`ATT-9752`, `--as agent1`) | `ATT-9752` | Added `[Planned]` `REQ-EXP-053` (`SYSREQ-TRK-001`, `SYSREQ-TRK-010`, `SYSREQ-DEX-001`, `SYSREQ-DEX-004`, `.1`–`.5`) for Schema v2 `deviceId` multi-device isolation, per-device atomic `ChannelClockAnchor` discontinuity re-anchoring (`setLocalTime`/backward/stall jumps), DIS `0x2A26` firmware + lazy/inline `# metadata:` enrichment, v1/v2 crash-recovery salvage & replay routing, and `DropboxUploader` multi-sidecar summary parity (`N/A - 0 string changes`). |
| `1.0.68` | 2026-11-26 | Lane 1 Author (`ATT-9720`, `--as agent1`) | `ATT-9720` | Stage 6 Bounce 1/5 heal: replaced `DefaultSharedPreferences` post-restore flag with synchronous `File(filesDir, "power_peak_backfill_after_restore.flag")` (`fd.sync()`) preventing `shared_prefs` XML clobbering before `exit(0)`, wired in-session `backfillHistoricalPowerPeaksAfterIncrementalImport` in `ImportEngine`, added explicit `saveAccumulatedSensorTypes(SQLiteDatabase, ...)` overload + post-`setTransactionSuccessful()` rollback-safe accounting in `DatabaseBackfillManager`, eliminated all 5 Kotlin compiler warnings, and regenerated full `auto_gate.py` JUnit XML SHA-256 bundle (`docs/engineering/test_evidence/tickets/ATT-9720/`). |
| `1.0.67` | 2026-11-26 | Lane 1 Author (`ATT-9720`, `--as agent1`) | `ATT-9720` | Promoted `REQ-DAT-052` to `[Verified]` after Gate 3 (`ATT-9736`) PASS implementation (`PowerPhysiologyCalculator.computeMmpPeakPowers` gap-safe & timestamp-aware $O(N)$ sliding-window extractor with `MAX_PLAUSIBLE_POWER_WATTS = 2500.0`, `WorkoutExportHeader.timestampsSec`, `PostWorkoutFinalizer` & `LegacyImportEngine` `MAX` + `AccumulatedSensors` persistence, `SettingsDataStore` completion flag + `DatabaseBackfillManager` batched `NOT EXISTS` crash-resumable backfill + `.attbackup` restore force-flag in `MigrationEngine`/`ImportEngine`, `MainActivityWithNavigation` startup trigger + `WorkoutRepository.resetForTesting()` job cancel, SQL `extremumType = 'MAX' AND value > 0 AND value <= 2500` guard, and `TrackingViewModel` reactive `_uiState` update at `1,498/1,500` LoC), `139/139` targeted Tier-1 tests PASS across `15` suites (`0` fail/err/skip, `0` new warnings), live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` (`ATT-9720_startup_verify.png`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9720/`). |
| `1.0.66` | 2026-11-26 | Lane 1 Author (`ATT-9720`, `--as agent1`) | `ATT-9720` | Added `[Planned]` `REQ-DAT-052` (`SYSREQ-TRK-005`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `.1`–`.5`) for pure-Kotlin full-window spike-filtered MMP peak extraction (`PowerPhysiologyCalculator.computeMmpPeakPowers`, `0 < W <= 2500`), live finalization (`PostWorkoutFinalizer`) & import (`LegacyImportEngine`) persistence, idempotent batched crash-safe background backfill (`DatabaseBackfillManager` + `SettingsDataStore` completion flag + `WorkoutRepository` startup wiring & `workoutMutationEvents` + `TrackingViewModel` reactive `_uiState` update), and SQL `value > 0 AND value <= 2500` outlier guard in `WorkoutSummariesDatabaseManager.getHistoricalPowerBenchmarks()` (`N/A - 0 string changes`). |
| `1.0.65` | 2026-11-26 | Lane 1 Author (`ATT-9711`, `--as agent1`) | `ATT-9711` | Promoted `REQ-EXP-052` to `[Verified]` after Gate 3 (`ATT-9732`) PASS implementation (`app/build.gradle` `bundleDebugClassesToRuntimeJar`, `OfflineReplayModels.kt` `DEFAULT_VAR_GPS = 64.0`, `OfflineTelemetryReplayHarness.kt` 1-Hz `BarometricBucketDispersion` + `BarometricAltitudeFilter.filterSlewOnly` + adaptive `rBaroM2` + standstill pinning + `acc <= 20 m` GNSS altitude gate + `2.0 m` anchor hysteresis + `reanchored` reset + `5 s` startup grace), `91/91` targeted unit tests PASS across `7` suites (`0` fail/err/skip, `0` new warnings), and live `:app:replayRawTelemetry` PASS across all 4 archived Pixel 10 sessions. |
| `1.0.64` | 2026-11-26 | Lane 1 Author (`ATT-9711`, `--as agent1`) | `ATT-9711` | Added `[Planned]` `REQ-EXP-052` (`SYSREQ-TRK-010`, `SYSREQ-DEX-001`, `.1`–`.3`) for `:app:replayRawTelemetry` `bundleDebugClassesToRuntimeJar` dependency and live-EKF parity in `OfflineTelemetryReplayHarness` (`BarometricBucketDispersion`, `BarometricAltitudeFilter.filterSlewOnly`, adaptive carriage `rBaroM2`, standstill pinning, coarse-GNSS altitude gate, `2.0 m` ascent/descent anchor hysteresis, re-anchor reset, startup grace, and 1-Hz filtered ERTS baro input; `N/A - 0 string changes`). |
| `1.0.63` | 2026-11-25 | Lane 3 Author (`ATT-9025`, `--as agent1`) | `ATT-9025` | Promoted `REQ-DAT-051` to `[Verified]` after Gate 3 (`ATT-9709`) PASS implementation (`RaceResultsSchema.kt`, `WorkoutSummaries.db` v33 `RaceResults` table + `idx_race_results_date` + transactional cascade delete, `RaceResult.kt`, `RaceResultsStore.kt`, `WorkoutRepository` CRUD, `ImportEngine.copyRaceResultRow` with SQL `NULL` `sportId` preservation, `FitRaceResultCodec.kt` fields `9..19` + `FitFileWriter` / `FitWorkoutParser` / `LegacyImportEngine`, SWE.2/SWE.3 updates in `docs/architecture.md` & `workout_repository.md`) and `106/106` targeted Tier-1 tests PASS across `16` suites (`0` fail/err/skip, `0` new compiler warnings). |
| `1.0.62` | 2026-11-25 | Lane 3 Author (`ATT-9025`, `--as agent1`) | `ATT-9025` | Added `[Planned]` `REQ-DAT-051` (`SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `.1`–`.4`) for `WorkoutSummaries.db` v33 `RaceResults` companion table & transactional cascade delete (`RaceResultsSchema.kt`), `RaceResult` DTO & encapsulated `RaceResultsStore`/`WorkoutRepository` CRUD, `.attbackup` backup/incremental merge preservation (`ImportEngine.kt`), and Garmin FIT 2.0 developer fields `9..19` (`FitRaceResultCodec.kt`, `FitFileWriter.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`; `N/A - 0 string changes`). |
| `1.0.61` | 2026-11-25 | Lane 3 Author (`ATT-8082`, `--as agent1`) | `ATT-8082` | Promoted `REQ-EXP-051` to `[Verified]` after Gate 3 (`ATT-9703`) PASS implementation (`FileFormat.STRAVA` `.fit`/`application/vnd.ant.fit`, `ExportManager` `FitFileWriter` routing & residual `.tcx` invalidation cleanup, `FitFileWriter.kt` `FileIdMesg.productName` + creator `DeviceInfoMesg` + Strava selective-upload opt-out gating for `HrvMesg`/pedal dynamics/summaries, `StravaUploader.kt` `data_type="fit"` + non-empty `.tcx` queue fallback) and `251/251` targeted Tier-1 tests PASS across `39` suites (`0` fail/err/skip, `0` new compiler warnings). |
| `1.0.60` | 2026-11-25 | Lane 3 Author (`ATT-8082`, `--as agent1`) | `ATT-8082` | Added `[Planned]` `REQ-EXP-051` (`SYSREQ-DEX-001`, `SYSREQ-DEX-003`, `.1`–`.4`) migrating the Strava workout upload pipeline from TCX to native binary FIT 2.0 (`FileFormat.STRAVA`, `ExportManager`, `FitFileWriter.kt` creator `FileIdMesg`/`DeviceInfoMesg` & selective-upload privacy, `StravaUploader.kt` `data_type="fit"` + legacy `.tcx` queue fallback; `N/A - 0 string changes`). |
| `1.0.59` | 2026-11-25 | Lane 3 Author (`ATT-8100`, `--as agent1`) | `ATT-8100` | Promoted `REQ-EXP-050` to `[Verified]` after implementing `StravaPhotoPreferences`, `prefs_strava.xml`, 9-locale `strings_export.xml`, `StravaSettingsDialog` toggle, `StravaActivityParser` HTTPS-only photo parsing, `WorkoutPhotoManager.registerPhotoFile`/`importStravaPhotos` (HTTPS-only, 30s `callTimeout`, path-traversal & `image/*` `Content-Type` guards), `StravaUploader.downloadAndImportStravaPhotos`, and `WorkoutDetailTabbedContent`/`WorkoutSummary` refresh keys; `112/112` targeted tests PASS across 10 suites (`StravaPhotoDownloadTest` `12/12`, `StravaSettingsDialogComposeTest` `2/2`, `StravaSettingsDialogContractTest` `3/3`, `WorkoutPhotoManagerTest` `11/11`, `StravaUploader*` `48/48`, `StravaActivitySectionTest` `25/25`, `TranslationParityTest` `11/11`; `0` fail/err/skip, `0` new warnings), and live `emulator-5554` verification (`CRASH_LOGCAT_CLEAN`, `Rule 8.5`-inspected screenshot). |
| `1.0.58` | 2026-11-25 | Lane 3 Author (`ATT-8100`, `--as agent1`) | `ATT-8100` | Added `[Planned]` `REQ-EXP-050` (`SYSREQ-DEX-003`, `.1`–`.4`) for opt-in Strava API v3 activity photo download (`StravaSettingsDialog`, `StravaPhotoPreferences`), `StravaUploader` photo fetch, `WorkoutPhotoManager` storage/EXIF/coordinate handling & pre-/post-download deduplication, and 9-locale parity (`strings_export.xml`). |
| `1.0.57` | 2026-11-25 | Lane 1 Author (`ATT-9019`, `--as agent1`) | `ATT-9019` | Promoted `REQ-MIG-062` to `[Verified]` after migrating `ClusterNamingDialog` (`ImportBackupTabsScreen.kt`) to Lite-Mode `PathPreviewMap` + bounded LRU `createSensorMarker` descriptor cache (`MapUtils.kt`), hoisting single-pass `samplePolylineStations` + thread-safe generation-guarded `ClusterPreviewStationCache` (`WorkoutClusterCorridorDetector.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`), passing `95/95` targeted unit & Compose tests across 16 suites (`0` fail/err/skip, `0` new warnings), live `emulator-5554` verification (`ATT-9019_import_backup_screen.png`, `CRASH_LOGCAT_CLEAN`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9019/`). |
| `1.0.56` | 2026-11-25 | Lane 1 Author (`ATT-9019`, `--as agent1`) | `ATT-9019` | Added `[Planned]` `REQ-MIG-062` (`SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `.1`–`.2`) for Lite-Mode `PathPreviewMap` + bounded `createSensorMarker` descriptor caching in `ClusterNamingDialog`, and single-pass `samplePolylineStations` hoisting + thread-safe mutation-invalidated `ClusterPreviewStationCache` in `WorkoutClusterEngine` (`N/A - 0 string changes`). |
| `1.0.55` | 2026-11-23 | Lane 1 Author (`ATT-9021`, `--as agent1`) | `ATT-9021` | Promoted `REQ-DAT-050` to `[Verified]` after Gate 3 (`ATT-9672`) PASS implementation (`WorkoutSummaries.db` v32 `EPIC` column + `onCreate`/`onUpgrade` parity + `updateWorkoutData`, `WorkoutData`/`WorkoutExportHeader`/`WorkoutDataMapper`/`WorkoutRepository`/`EditWorkoutViewModel.updateIsEpic` + `mergeTelemetryPreservingUserEdits` 20-field preservation, FIT 2.0 field `8` `is_epic` export/parse/import round-trip), `120/120` targeted Tier-1 unit & contract tests PASS across 14 suites (`0` fail/err/skip, `0` new warnings), `3/3` safety linters PASS, live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` (`PRAGMA user_version = 32`, `epic` column verified, `ATT-9021_emulator_smoke.png`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9021/`). |
| `1.0.54` | 2026-11-23 | Lane 1 Author (`ATT-9021`, `--as agent1`) | `ATT-9021` | Added `[Planned]` `REQ-DAT-050` (`SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `SYSREQ-DEX-005`, `.1`–`.4`) for `WorkoutSummaries.db` v32 `EPIC` column (`int DEFAULT 0`), symmetric `WorkoutData`/`WorkoutExportHeader`/`WorkoutDataMapper`/`WorkoutRepository`/`EditWorkoutViewModel.updateIsEpic` persistence, and Garmin FIT 2.0 Developer Field `8` (`is_epic`, `UINT8`, `developerDataIndex = 1`) export/import round-trip (`N/A - 0 string changes`). |
| `1.0.53` | 2026-11-23 | Lane 1 Author (`ATT-9607`, `--as agent1`) | `ATT-9607` | Promoted `REQ-DAT-049` to `[Verified]` after Gate 3 (`ATT-9666`) PASS implementation incorporating all 6 guardrails (`.tmp.salvage` + `.gz.salvage` sidecars, private DB providers in `WorkoutDeletionCoordinator`, zero production mock catchers per `ATT-8136`, transactional 5-table `WorkoutSummariesDatabaseManager.deleteWorkout` + `ActiveDevicesDbHelper.deleteWorkout`, synchronous bulk `deleteOldWorkoutsCascade`, bounded `workoutMutationEvents`, and reactive refresh across all 5 ViewModels & `WorkoutClusterRepository`), `250/250` targeted Tier-1 tests PASS across 54 suites (`0` fail/err/skip, `0` new warnings), `3/3` safety linters PASS, live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` (`ATT-9607_emulator_smoke.png`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9607/`). |
| `1.0.52` | 2026-11-23 | Lane 1 Author (`ATT-9607`, `--as agent1`) | `ATT-9607` | Added `[Planned]` `REQ-DAT-049` (`Derived (SW-only)`, `.1`–`.5`) for authoritative pre-delete DB snapshot, transactional `WorkoutSummaries.db` + `ActiveDevices.db` + `.salvage` sidecar purge, synchronous awaited `deleteOldWorkoutsCascade`, bounded post-commit `WorkoutMutationEvent` stream, `WorkoutClusterRepository.syncClusterAfterWorkoutDeletion`, and reactive refresh across `AthleteProfileViewModel`, `TrackingViewModel`, `EquipmentViewModel`, `SportTypeViewModel`, and `SportingJourneyViewModel` (`N/A - 0 string changes`). |
| `1.0.50` | 2026-11-23 | Lane 1 Author (`ATT-8135`, `--as agent1`) | `ATT-8135` | Promoted `REQ-MIG-061` to `[Verified]` after Gate 3 (`ATT-9660`) PASS implementation incorporating all 6 guardrails (direct streaming `TcxParser`/`GpxTrackpointParser`, deleted `TcxTrackpointParser.kt`/`ParsedTcxData`/`TCXFileWriter.buildLap`, `WorkoutParser`, `HrvRmssdCalculator` NaN guard, Windows-backslash/root-entry-hardened `SecureZipExtractor.extractWorkoutArchive`, `CloudWorkoutSourceScanner` in `AutoImportManager` & `LegacyImportEngine.executeBulkCloudRecovery` `-280` LoC, `BackupOrchestrator`, and SHA-256 single-unzip `StagedBackupSession` reuse in `ImportEngine`/`BackupRestoreViewModel`), `386/386` focused Tier-1 tests PASS across 70 suites (`0` fail/err/skip, `0` new warnings), `3/3` safety linters PASS, live `emulator-5554` boot smoke `CRASH_LOGCAT_CLEAN` (`ATT-8135_emulator_smoke.png`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-8135/`). |
| `1.0.49` | 2026-11-23 | Lane 1 Author (`ATT-8135`, `--as agent1`) | `ATT-8135` | Added `[Planned]` `REQ-MIG-061` (`SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `SYSREQ-DEX-005`, `SYSREQ-DEX-006`, `.1`–`.5`) for direct streaming TCX/GPX parsing + `TcxTrackpointParser`/`TCXFileWriter.buildLap` removal + `WorkoutParser`, canonical `HrvRmssdCalculator`, Zip-Slip-hardened `CloudWorkoutSourceScanner`/`SecureZipExtractor.extractWorkoutArchive` in `AutoImportManager` & `LegacyImportEngine`, consolidated bulk cloud recovery, and single-unzip `.attbackup` staging reuse + shared `BackupOrchestrator` (`N/A - 0 string changes`). |
| `1.0.48` | 2026-11-23 | Lane 2 Author (`ATT-9013`, `--as agent1`) | `ATT-9013` | Promoted `REQ-MIG-060` to `[Verified]` after implementing silent default import cluster creation + 9-locale `askOnNewClusterDuringImport` opt-in toggle across `ClusterTuningContent`, `ClusterTuningSection`, `AdvancedTuningScreen`, `PreImportTuningBottomSheet`, `WorkoutClusterEngine`, and `LegacyImportEngine`, passing `132/132` targeted Tier-1 tests across 27 suites (`SilentImportClusterCreationTest` `4/4`, `TranslationParityTest` `11/11`, `TuningPreferencesDataStoreRoundTripTest` `3/3`, `0` fail/err/skip), `3/3` safety linters PASS, live `emulator-5554` verification (`ATT-9013_cluster_tuning.png`, `ATT-9013_cluster_tuning_enabled.png`, `0` crash logcat), and `auto_gate.py` SHA-256 bundle (`docs/engineering/test_evidence/tickets/ATT-9013/`). |
| `1.0.47` | 2026-11-23 | Lane 2 Author (`ATT-9013`, `--as agent1`) | `ATT-9013` | Added `[Planned]` `REQ-MIG-060` (`SYSREQ-DEX-002`, `SYSREQ-DEX-004`, `.1`–`.4`) for default silent route cluster creation named after first workout, collision-safe `findUniqueClusterName` & `KnownLocations`/date fallback, `forceIdentity = false` title preservation, `AutoImportManager` parity, and 9-locale opt-in toggle in `ClusterTuningContent`. |
| `1.0.46` | 2026-11-23 | Lane 2 Author (`ATT-8103`, `--as agent1`) | `ATT-8103` | Promoted `REQ-MIG-059` to `[Verified]` after implementing `ExportTabContent.kt` at Tab 0 of `ImportBackupTabsScreen`, removing separate `drawer_export` / `ExportSettingsDialog` island with deep-link aliasing, updating 9 locales, passing `124/124` targeted Tier-1 tests across 16 suites (`TranslationParityTest` `11/11`, `ExportTabContentTest` `4/4`), `:app:compileDebugAndroidTestKotlin`, and live `emulator-5554` verification (`ATT-8103_drawer.png`, `ATT-8103_export_tab.png`, `CRASH_LOGCAT_CLEAN`). |
| `1.0.45` | 2026-11-23 | Lane 2 Author (`ATT-8103`, `--as agent1`) | `ATT-8103` | Added `[Planned]` `REQ-MIG-059` (`Derived (SW-only)`, `.1`–`.3`) integrating `ExportTabContent` as Tab 0 of `ImportBackupTabsScreen`, removing separate `drawer_export` / `ExportSettingsDialog` island with deep-link aliasing, and renaming `import_backup` + adding `tab_export` across all 9 locales. |
| `1.0.44` | 2026-11-23 | Lane 2 Author (`ATT-9245`, `--as agent1`) | `ATT-9245` | Promoted `REQ-EXP-049` to `[Verified]` after implementing `CSVFileWriter.isMetadataColumn` / `extractSourcedSensorTypeName` (`_id`/`time` short-circuit + first-`" ("` prefix extraction), `9/9` targeted Tier-1 unit tests PASS (`CSVFileWriterTest` `6/6`, `TrackerServiceDeviceNameQuotingTest` `3/3`, `0` fail/err/skip, `0` new warnings). |
| `1.0.43` | 2026-11-23 | Lane 2 Author (`ATT-9245`, `--as agent1`) | `ATT-9245` | Added `[Planned]` `REQ-EXP-049` (`Derived (SW-only)`, `.1`–`.2`) for `_id`/`time` metadata column short-circuiting and first-`" ("` `SensorType` prefix extraction on nested-parentheses device names (`ALTITUDE (Topografische Höhe (DEM))`) in `CSVFileWriter` (`N/A - 0 string changes`). |
| `1.0.42` | 2026-11-23 | Lane 2 Author (`ATT-9613`, `--as agent1`) | `ATT-9613` | Promoted `REQ-EXP-048` to `[Verified]` after Gate 3 (`ATT-9658`) PASS implementation (`FileFormat.isDerivedExportFile()`, null-safe `basePath` & derived-only deletion guard in `ExportManager.invalidateWorkoutExport`), `45/45` targeted Tier-1 unit & contract tests PASS across 8 suites (`0` fail, `0` err, `0` skip, `0` new warnings), and `tools/auto_gate.py` SHA-256 evidence bundle. |
| `1.0.41` | 2026-11-23 | Lane 2 Author (`ATT-9613`, `--as agent1`) | `ATT-9613` | Added `[Planned]` `REQ-EXP-048` (`Derived (SW-only)`, `.1`–`.2`) classifying derived vs. irreplaceable export formats via `FileFormat.isDerivedExportFile()` and protecting `files/raw_sensor/*` sidecars (`.polar_raw.csv.gz`, `.phone_raw.csv.gz`, `.tmp`) during `ExportManager.invalidateWorkoutExport` (`N/A - 0 string changes`). |
| `1.0.39` | 2026-11-23 | Lane 2 Author (`ATT-9604`, `--as agent1`) | `ATT-9604` | Promoted `REQ-EXP-047` to `[Verified]` after Gate 3 (`ATT-9649`) PASS implementation incorporating all 5 guardrails (`PhoneRawChannel.GNSS_FUSED`, 4-slot `filledCount`-guarded `LocationDedupRingBuffer`, authoritative `DeviceType` tagging, `SpeedAndLocationDevice_ATTFused.kt` `1,495/1,500` LoC, `ReplayGnssSource` + v1 dedup + `--gnss-provider` CLI), `88/88` targeted unit & contract tests PASS across 8 suites (`0` fail, `0` err, `0` skip, `0` new warnings), and live `:app:replayRawTelemetry` smoke PASS. |
| `1.0.38` | 2026-11-22 | Lane 2 Author (`ATT-9604`, `--as agent1`) | `ATT-9604` | Added `[Planned]` `REQ-EXP-047` (`Derived (SW-only)`, `.1`–`.3`) for per-channel GNSS row deduplication, `GNSS` vs `GNSS_FUSED` provider channel tagging, and backwards-compatible v1/provider-selectable offline replay (`N/A - 0 string changes`). |
| `1.0.37` | 2026-11-22 | Lane 2 Author (`ATT-8128`, `--as agent1`) | `ATT-8128` | Stage 6 Bounce 1/5 heal: delegated `SensorQuotaReconciliationManager.parseLastSeenTimestamp` to `LastActiveDateFormatter` (fixing non-UTC ranking inversion), guarded `WorkoutRepository.reloadWorkoutDataInternal` `finally` with `released` flag, and added `SensorType`-first matching/population in `LiveWorkoutCardStateStore.upsertLiveExtremaAvgRow` (`163/163` targeted Bounce 1/5 tests PASS across 30 suites, `0` new warnings). |
| `1.0.36` | 2026-11-22 | Lane 2 Author (`ATT-8128`, `--as agent1`) | `ATT-8128` | Promoted `REQ-DAT-048` to `[Verified]` after Stage 4–5 implementation incorporating all 6 Gate 3 (`ATT-9646`) guardrails (`WorkoutSamplesDatabaseManager.java` shrunk to `1,472/1,500` LoC, `WorkoutRepository.kt` `4,975/5,117` LoC with `pendingNotifyInitialLoadedIds` coalescing), `215/215` targeted Tier-1 unit & contract tests PASS across 41 suites (`0` fail, `0` err, `0` skip, `0` new compiler warnings), and `INSTALL_REQUIRED=true` live `emulator-5554` boot smoke (`CRASH_LOGCAT_CLEAN`, `Rule 8.5` PNG inspected). |
| `1.0.35` | 2026-11-22 | Lane 2 Author (`ATT-8128`, `--as agent1`) | `ATT-8128` | Added `[Planned]` `REQ-DAT-048` (`Derived (SW-only)`, `.1`–`.5`) for SQLite null-safe summary getters, `LIMIT 1`/single-PRAGMA sample queries, cursor-safe `getCalibrationFactor` + fail-fast `setInt` + UTC ISO-8601 `LastActiveDateFormatter` (backward-compatible parsing), `paired = 1` remote-device filtering, `RoutesDbHelper.onUpgrade` early return & single-read `duplicateRouteAsLocal`, numeric `isMinRelevant`, `SensorType`-keyed `ExtremaDataRow`, and single-reload cluster mutations (`N/A - 0 string changes`). |
| `1.0.34` | 2026-11-22 | Lane 2 Author (`ATT-8127`, `--as agent1`) | `ATT-8127` | Stage 6 Bounce 1/5 heal: prioritized `MESG_DEF`-bound `devField.appId` + stale `devDataAppIds.remove(devIndex)` in `FitWorkoutParser`, switched `GpxWorkoutParser` to sub-second `WorkoutTimestampParser.parseIsoToEpochMillis()`, expanded unit coverage (`106/106` PASS across 14 suites, `0` new warnings), and verified live `emulator-5554` boot smoke (`INSTALL_REQUIRED=true`, `0` crashes, `Rule 8.5` PNG inspected). |
| `1.0.33` | 2026-11-22 | Lane 2 Author (`ATT-8127`, `--as agent1`) | `ATT-8127` | Promoted `REQ-MIG-058` to `[Verified]` after Stage 4–5 implementation (incl. unsigned FIT `application_id` encoding fixing Garmin SDK `0xFF` high-byte clamping + legacy pre-`ATT-8127` radar compatibility) and `98/98` targeted unit/contract tests PASS across 13 suites (`0` fail, `0` err, `0` skip, `0` new compiler warnings). |
| `1.0.32` | 2026-11-22 | Lane 2 Author (`ATT-8127`, `--as agent1`) | `ATT-8127` | Added `[Planned]` `REQ-MIG-058` (`SYSREQ-DEX-001`, `SYSREQ-DEX-002`, `.1`–`.5`) for FIT epoch lap matching & `APP_ID`-scoped developer fields (`RecordMesg` Radar + `SessionMesg` Metadata), allocation-free `java.time` timestamps in `HrvPostWorkoutRecomputer`, true peak `maxSpeed` in `GpxWorkoutParser`, XML-escaped GPX export with dead Lap SQL removal in `GPXFileWriter`, and numeric-only calories in `HealthConnectRecordMapper` (`N/A - 0 string changes`). |
| `1.0.30` | 2026-11-22 | Lane 3 Author (`ATT-8122`, `--as agent1`) | `ATT-8122` | Promoted `REQ-MIG-057` to `[Verified]` after Stage 4–5 implementation (`OpenDatabaseTracker` + `TrackingSQLiteOpenHelper`, 22-DB constant-backed `DatabaseSchemaRegistry`, empty-`databasesDir` rollback guard in `MigrationEngine`), `94/94` targeted unit/contract tests PASS across 19 suites (`0` fail, `0` skip, `0` new compiler warnings), and live `emulator-5554` boot smoke (`0` crashes). |
| `1.0.29` | 2026-11-22 | Lane 3 Author (`ATT-8122`, `--as agent1`) | `ATT-8122` | Added `[Planned]` `REQ-MIG-057` (`SYSREQ-DEX-005`, `.1`–`.4`) for authoritative constant-backed `DatabaseSchemaRegistry` across all 22 `SQLiteOpenHelper` subclasses, classpath drift-prevention contract, and non-eager `OpenDatabaseTracker` / `TrackingSQLiteOpenHelper` WAL quiescence in `DatabaseConnectionManager` (`N/A - 0 string changes`). |
| `1.0.28` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Promoted `REQ-DAT-047` to `[Verified]` in Stage 5 Bounce 1 after Gate 4 Bounce 1 (`ATT-9592`, `107/107` PASS), Kotlin-first `BaseDatabaseManager.kt` conversion (`ADR-001` / `JavaCoreMigrationStrategyContractTest` `5/5` PASS), `416/416` targeted Tier-1 unit/contract tests PASS, `auto_gate.py` `PASS` bundle (`docs/engineering/test_evidence/tickets/ATT-6036/`), and live `emulator-5554` boot smoke (`0` crashes). |
| `1.0.27` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Stage 6 Bounce 1 heal (`[Implemented]`): made `SqliteSchemaUtils.addColumnIfNotExists` fail-fast by default (rethrows `ALTER TABLE` exceptions for `DevicesDatabaseManager` / `SportTypeDatabaseManager`), added explicit `addColumnIfNotExistsLenient` (catching `Exception`, never `Throwable`) for `ExportStatus`/`WorkoutSummaries`/`WorkoutCluster`, and fixed orphaned KDoc in `TrackingViewsRepository.kt`. |
| `1.0.26` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Promoted `REQ-DAT-047` to `[Verified]` in Rule 7.5 Stage 5 reusing Gate 4 (`ATT-9588`) independently verified `262/262` PASS across 36 suites (`0` fail, `0` skip), `3/3` safety linters PASS, `auto_gate.py` `PASS` bundle (`docs/engineering/test_evidence/tickets/ATT-6036/`), and live `emulator-5554` boot smoke (`0` crashes). |
| `1.0.25` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Promoted `REQ-DAT-047` to `[Implemented]` (`BaseDatabaseManager.java`, `SqliteSchemaUtils.kt`, `DatabaseExtensions.kt`, `StreamSummaryCalculator.kt`, 10 Java DB managers, 23 `PRAGMA` sites, `TrackingViewsRepository.mutateViewConfig`, stream/bounds callers, and `ArchitectureConformanceContractTest` ratchets). |
| `1.0.24` | 2026-11-22 | Lane 1 Author (`ATT-6036`, `--as agent1`) | `ATT-6036` | Added `[Planned]` `REQ-DAT-047` (`Derived (SW-only)`) specifying `BaseDatabaseManager<H>` (`volatile` DCL + `ATT-289` reopen across 10 Java DB managers), `SqliteSchemaUtils` (10 files / 23 `PRAGMA table_info` sites incl. `ATT-4968`), `DatabaseExtensions` (`mapRows`/`inTransaction`) + `TrackingViewsRepository.mutateViewConfig`, and parameterized `StreamSummaryCalculator` with per-caller Golden-Value parity. |
| `1.0.23` | 2026-11-21 | Sprint Coordinator (`ATT-6174`) | `ATT-6174` | Aligned `REQ-MIG-056` `System Requirement(s)` to `SYSREQ-DEX-004` (Cloud Storage Sync parity with `REQ-MIG-054`/`REQ-MIG-055`) to prevent `Derived (SW-only)` + Change-History `SYSREQ-*` double-count in `TST-PRO-103.2`. |
| `1.0.22` | 2026-11-21 | Lane 2 Author (`ATT-6174`, `--as agent1`) | `ATT-6174` | Promoted `REQ-MIG-056` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9555`) independently verified `30/30` PASS across 4 suites (`0` fail, `0` skip) + `4/4` linters PASS @ `993be8d5`. |
| `1.0.21` | 2026-11-21 | Lane 2 Author (`ATT-6174`, `--as agent1`) | `ATT-6174` | Promoted `REQ-MIG-056` to `[Implemented]` (`SecureZipExtractor.sanitizeDriveFileName` `\u0000`/`"."` hardening + `LegacyImportEngine.sanitizeRemoteTempFile` in `bulkRecoverFromDropbox` & `bulkRecoverFromGoogleDrive`). |
| `1.0.20` | 2026-11-21 | Lane 2 Author (`ATT-6174`, `--as agent1`) | `ATT-6174` | Added `[Planned]` `REQ-MIG-056` (`Derived (SW-only)`) specifying `SecureZipExtractor.sanitizeDriveFileName` enforcement in `LegacyImportEngine.bulkRecoverFromDropbox` and `\u0000`/`"."` `SecurityException` hardening. |
| `1.0.19` | 2026-11-21 | Lane 2 Author (`ATT-6170`, `--as agent1`) | `ATT-6170` | Promoted `REQ-DAT-046` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9533`) independently verified `25/25` PASS across 4 suites (`0` fail, `0` skip) + `4/4` linters PASS @ `36609fff`. |
| `1.0.18` | 2026-11-21 | Lane 2 Author (`ATT-6170`, `--as agent1`) | `ATT-6170` | Promoted `REQ-DAT-046` to `[Implemented]` (`WorkoutRepository.loadWorkout` delegates `_allWorkouts` updates to `addOrUpdateWorkout`). |
| `1.0.17` | 2026-11-21 | Lane 2 Author (`ATT-6170`, `--as agent1`) | `ATT-6170` | Added `[Planned]` `REQ-DAT-046` (`Derived (SW-only)`) specifying lossless `addOrUpdateWorkout` merge in `WorkoutRepository.loadWorkout` preserving `exportStatuses` and transient cache fields while keeping `_initialWorkoutLoaded` and descending insertion intact. |
| `1.0.0` | 2026-11-18 | AI Agent (`ATT-8206`) | `ATT-8206` | Split oversized shard into compliant sub-shard (<= 4,000 lines, `REQ-PRO-093.4`, `REQ-PRO-127.3`). |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Linked refined `REQ-*` entries in-place to net-new `SYSREQ-TRK-007..013` and `SYSREQ-DEX-007..008`. |
| `1.0.2` | 2026-11-20 | Lane A Flash (`ATT-9150`, `--as agent1`) | `ATT-9150` | Added `REQ-MIG-054` (`[Planned]`, `SYSREQ-DEX-004`) preserving explicit `UPLOAD_TO_STRAVA = 0` opt-outs and `1` opt-ins while resolving undecided `-1`/SQL `NULL` rows. |
| `1.0.3` | 2026-11-20 | Lane A Flash (`ATT-9150`, `--as agent1`) | `ATT-9150` | Promoted `REQ-MIG-054` to `[Implemented]` (`WorkoutSummariesDatabaseManager.applyInferredIdentity()` tri-state SQL `NULL`/`-1` guard, `<= 3,148` LoC). |
| `1.0.4` | 2026-11-20 | Lane A Flash (`ATT-9150`, `--as agent1`) | `ATT-9150` | Promoted `REQ-MIG-054` to `[Verified]` reusing Gate 4 verified SHA `aa9a407c` (`46/46` PASS across 7 suites, `Rule 7.5`). |
| `1.0.5` | 2026-11-21 | Lane B Flash (`ATT-6045`, `--as agent1`) | `ATT-6045` | Added `[Planned]` `REQ-MIG-055` (`SYSREQ-DEX-004`) for thread-/DST-safe `java.time` parsing in GPX/TCX parsers, dead `LegacyImportEngine.tcxTimeFormat` removal, and `BaseExporter` `< 0` index-0 fix (`ExportStatusDatabaseManager.getDatabase()` preserved). |
| `1.0.6` | 2026-11-21 | Lane B Flash (`ATT-6045`, `--as agent1`) | `ATT-6045` | Promoted `REQ-MIG-055` to `[Implemented]` following Stage 4 implementation (`WorkoutTimestampParser.kt`, `GpxWorkoutParser.kt`, `TcxWorkoutParser.kt`, `LegacyImportEngine.kt`, `BaseExporter.java`). |
| `1.0.7` | 2026-11-21 | Lane B Flash (`ATT-6045`, `--as agent1`) | `ATT-6045` | Promoted `REQ-MIG-055` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9420`) `89/89` PASS across 20 suites + `4/4` linters PASS @ `529a9ee8`, `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-6045_walkthrough.md`. |
| `1.0.8` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Added `[Planned]` `REQ-DAT-045` for `BatchMetadataLoader` (`repositories/`), `<= 500`-chunked `getExportRowsForWorkouts` & `StravaUploadDbHelper`, dead `getExportStatusMap` removal, and lossless `fromCursor` -> `fromSnapshot` delegation. |
| `1.0.9` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Promoted `REQ-DAT-045` to `[Implemented]` (`BatchMetadataLoader.kt`, `ExportStatusDatabaseManager.java`, `ExportStatusRepository.kt`, `ExportStatusDataProvider.kt`, `StravaUploadDbHelper.java`, `WorkoutDataMapper.kt`, `WorkoutRepository.kt`, `PeriodsRepository.kt`, `WorkoutClusterRepository.kt`). |
| `1.0.10` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Promoted `REQ-DAT-045` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9452`) `99/99` PASS across 18 suites @ `df4b48ee`. |
| `1.0.11` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Stage 6 Bounce 1 remediation: aligned `REQ-DAT-045.3`/`.4` with `PeriodsRepository.performHierarchicalMigration` & `BatchMetadataLoader.loadForSingleWorkout`, set `[Implemented]` for Gate 4 Bounce 1 re-verification. |
| `1.0.12` | 2026-11-21 | Lane C Author (`ATT-6038`, `--as agent1`) | `ATT-6038` | Promoted `REQ-DAT-045` to `[Verified]` in Rule 7.5 doc-only Stage 5 Bounce 1 reusing Gate 4 (`ATT-9463`) `33/33` PASS (`0` warnings) @ `34ef13d5` + `99/99` PASS @ `df4b48ee`. |
| `1.0.13` | 2026-11-21 | Lane B Author (`ATT-9348`, `--as agent1`) | `ATT-9348` | Added & verified `REQ-EXP-045` (`SYSREQ-DEX-001`, `SYSREQ-DEX-004`, `SYSREQ-TRK-010`) for opt-in bounded crash-safe smartphone raw sensor sidecar (`SmartphoneRawTelemetryRecorder`, `SmartphoneRawSensorCapture`, `PhoneRawSidecarRecovery`, `PhoneRawTelemetryReader`, `RawSensorSidecarFiles`), unified `CLOCK_BOOTTIME`, multi-file `RAW_SENSOR` export, pruner/privacy/backup exclusions, and 9-locale dual-host tuning UI (`141/141` PASS @ `94e7f204`). |
| `1.0.14` | 2026-11-21 | Lane B Author (`ATT-9349`, `--as agent1`) | `ATT-9349` | Added `[Planned]` `REQ-EXP-046` (`SYSREQ-TRK-010`, `SYSREQ-DEX-001`) for pure-JVM `PolarRawMetadata`/`PolarRawTelemetryReader`, deterministic multi-sidecar offline replay harness, scorecard/diff/CSV/ground-truth verifier, and lazy Gradle `JavaExec` CLI task `:app:replayRawTelemetry`. |
| `1.0.15` | 2026-11-21 | Lane B Author (`ATT-9349`, `--as agent1`) | `ATT-9349` | Promoted `REQ-EXP-046` to `[Implemented]` following Stage 4 implementation (`PolarRawMetadata.kt`, `PolarRawTelemetryReader.kt`, `app/src/test/.../replay/` harness + CLI, lazy `:app:replayRawTelemetry` task in `app/build.gradle`, `55/55` PASS + live CLI smoke PASS/FAIL). |
| `1.0.16` | 2026-11-21 | Lane B Author (`ATT-9349`, `--as agent1`) | `ATT-9349` | Promoted `REQ-EXP-046` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9476`) independently verified `56/56` PASS across 9 suites (`0` warnings) @ `d889e9ca` + live `:app:replayRawTelemetry` PASS (`9s`) / FAIL (`4s`). |
| `1.0.40` | 2026-11-23 | Sprint Coordinator (`ATT-9648`) | `ATT-9648` | Tier-2 traceability reconciliation: linked `REQ-DAT-048` (`ATT-8128`) to `SYSREQ-DEX-005`, `SYSREQ-TRK-001` (`TST-PRO-102.3` / `TST-PRO-103.2`). |
| `1.0.86` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Pruned over-broad `SYSREQ-TRK-004` / dual-derived links to authentic `SYSREQ-*` parents or explicit `Derived (SW-only)` rationales for exact bidirectional `SYS <-> SWE` traceability (Finding `C-07`). |
| `1.0.87` | 2026-12-09 | Lane 1 Author (`ATT-10134`, `--as agent1`) | `ATT-10134` | Refined `REQ-DAT-048.4` (`[Planned]`, Gate 3 `ATT-10341` Chesterton's Fence): narrowed destructive `RoutesDbHelper.onUpgrade` early-return threshold from `oldVersion < 5` to incompatible `oldVersion < 3` (preserving immediate `return` after `onCreate` with zero `ALTER TABLE` fallthrough on `< 3`) so `v3`/`v4` user routes migrate non-destructively (`REQ-STB-049.4`). |
| `1.0.88` | 2026-12-09 | Lane 1 Author (`ATT-10134`, `--as agent1`) | `ATT-10134` | Re-promoted `REQ-DAT-048` (`REQ-DAT-048.4` refined) to `[Verified]` after `RoutesDatabaseManagerTTLTest` (`6/6` PASS incl. `testOnUpgradeFromVersion2_callsOnCreateAndReturnsWithoutRedundantAlterTable_TST_DAT_044_4`) and `159/159` Tier-1 tests PASS across `23` suites (`docs/engineering/test_evidence/tickets/ATT-10134/`). |
