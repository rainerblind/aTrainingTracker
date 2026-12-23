# Living Requirements: Persistence, Migration & Cloud Export (Part 1 of 2)

**Document ID**: `DOC-REQ-MIG-P1`  
**Version**: 1.0.10  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Reviewed (delta since d05af810)  

**Domain**: `data_migration_export_part1`  
**Prefixes**: `DAT`, `EXP`, `EXT`, `MIG`  
**Scope**: Database schema, sample persistence, barometric/DEM reference elevation, backup/restore, credential isolation, Strava/cloud sync, FIT/GPX/TCX/GC export, and workout import pipelines (Feature-Structured Q1–Q5 Spec — `ATT-10445`).  
**Total Requirements**: 114

---

## 1. Workout Sample Persistence, Cursor Safety, Schema Evolution & Lifecycle Deletion
*Per-second sensor sample storage, encoded route/scalar streams, cursor/mapper contracts, schema upgrades, provenance tracking, and workout/period deletion cascades.*

### REQ-DAT-001: Store per-second sensor samples and extrema [Implemented]
- **Tests**: `TST-STR-001`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`
- **Rationale**: Preserve granular 1 Hz sensor data and peak performance extrema per recorded workout.
- **Description**: `WorkoutSamplesDatabaseManager` SHALL persist per-second sensor samples in per-workout tables alongside session extrema (`MIN`, `MAX`, `AVG`, `START`, `END`) in `WorkoutSummariesDatabaseManager`.

### REQ-DAT-004: Encoded polylines and streams for storage/map [Verified]
- **Tests**: `TST-UNT-001`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EncodingUtils.kt` (`NumericalEncodingUtils`)
- **Rationale**: Optimize database footprint and map/chart UI rendering performance via fixed-point delta encoding.
- **Description**: `NumericalEncodingUtils` SHALL delta-encode double telemetry streams (altitude and distance) and coordinate paths into compact variable-length ASCII strings and decode them losslessly back to `Double` lists.

### REQ-DAT-023: Workout Route Preview Map Simplification via Douglas-Peucker & Compact Scalar Streams [Verified]
- **Tests**: `TST-DAT-018`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `LegacyImportEngine.kt`, `LiveWorkoutSession.java`, `TrackerService.java`, `PolyUtil`
- **Rationale**: Generate high-fidelity, compact workout route previews (`MAP_POLYLINE`) and scalar elevation/distance streams (`ALTITUDE_STREAM`, `DISTANCE_STREAM`) without jank or corner-cutting (`ATT-2667`).
- **Description**:
  - **REQ-DAT-023.1** (*Imported Route Douglas-Peucker Simplification*): In `LegacyImportEngine.recalculateStats()`, the system SHALL simplify parsed trackpoints using Ramer-Douglas-Peucker (`PolyUtil.simplify(points, 10.0)`) before polyline encoding, returning points unchanged when fewer than 3 coordinates exist.
  - **REQ-DAT-023.2** (*Scalar Stream Downsampling*): In `LegacyImportEngine.recalculateStats()`, the system SHALL downsample parsed altitudes and distances at `ENCODING_STEP_SIZE = 20` intervals (falling back to the final element when fewer than 20 points exist) prior to `NumericalEncodingUtils.encodeDoubles` encoding.
  - **REQ-DAT-023.3** (*Live-Tracked Raw Point Accumulation*): `LiveWorkoutSession` SHALL accumulate every valid 1 Hz GPS fix into `rawLatLngs` via `addRawLatLng` and `getRawLatLngs()`, while preserving incremental 20-second `StreamIncrement` updates during active tracking.
  - **REQ-DAT-023.4** (*Live Session Finalization Simplification*): In `TrackerService.finalizeLiveSession()`, the system SHALL simplify `mLiveSession.getRawLatLngs()` with a `10.0` m tolerance (falling back to `getSampledLatLngs()` only if empty) and persist the encoded polyline to `WorkoutSummaries.MAP_POLYLINE` and `WorkoutRepository`.
  - **REQ-DAT-023.5** (*Bounding Box & Raw Sample Invariants*): Spatial bounding boxes (`BOUND_MIN_LAT`, `BOUND_MAX_LAT`, `BOUND_MIN_LNG`, `BOUND_MAX_LNG`) SHALL continue to be computed from unsimplified raw GPS coordinates while preserving full-resolution 1 Hz samples in `WorkoutSamples`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-DAT-004`, targeting `LegacyImportEngine.kt`, `TrackerService.java`, and `LiveWorkoutSession.java` (`ATT-2667`).
2. *Preservation of Core Invariants*: Full-resolution 1 Hz `WorkoutSamples` storage, 20 s incremental stream updates, raw GPS bounding boxes, and `DB_VERSION` schema stability remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an imported workout with ~7,000 1 Hz trackpoints or a live session finalized via `TrackerService`, *When* `MAP_POLYLINE` is generated, *Then* `PolyUtil.simplify(..., 10.0)` reduces vertex count cleanly while preserving curve fidelity and raw bounding boxes.

### REQ-DAT-005: Dynamic database schema evolution [Implemented]
- **Tests**: `TST-STR-001`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSamplesDatabaseManager.java`, `TrackerService.java`
- **Rationale**: Support newly introduced hardware sensor types without requiring SQLite database schema migrations.
- **Description**: `WorkoutSamplesDatabaseManager.createNewTable()` SHALL dynamically define columns from the session's active `SensorType` list so new hardware sensors persist telemetry without static schema migrations.

### REQ-DAT-006: Eager Internal Sensor Registration [Implemented]
- **Tests**: `TST-BUG-011`, `TST-BUG-008`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceManager.java`, `DevicesDatabaseManager.java`
- **Rationale**: Guarantee internal smartphone sensors (e.g., pressure sensor) always have a valid database identity for auditing and UI pairing.
- **Description**: `DeviceManager` SHALL register all detectable internal sensors in `DevicesDatabaseManager` prior to any pairing checks or device instantiations.

### REQ-DAT-008: Atomic Database Upgrades [Verified]
- **Tests**: `TST-UNT-014`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`
- **Rationale**: Rely on the Android framework's automatic upgrade transaction wrapper to prevent `IllegalStateException` and partial migration corruption.
- **Description**: `WorkoutSummariesDatabaseManager` SHALL NOT invoke manual transaction completion (`setTransactionSuccessful`) inside `SQLiteOpenHelper.onUpgrade` callbacks, relying on the framework's outer migration transaction.

### REQ-DAT-009: Authoritative Altitude Extrema Reconciliation & Self-Healing [Verified]
- **Tests**: `TST-DAT-003`, `TST-DAT-028`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutDataMapper.kt`, `WorkoutSummariesDatabaseManager.java`
- **Rationale**: Automatically repair corrupted historical min/max altitude extrema from decoded altitude streams (`REQ-DAT-033` decouples writes from batch read loops).
- **Description**: When mapping a workout containing a non-empty `ALTITUDE_STREAM` whose persisted `minAltitude` or `maxAltitude` deviates from the decoded stream envelope (`storedMin > streamMin`, `storedMin < streamMin - 15.0`, `storedMax < streamMax`, or `storedMax > streamMax + 15.0`), `WorkoutDataMapper` SHALL reconcile the extrema to the decoded stream bounds and trigger idempotent persistence of the corrected extrema.

**Acceptance Criteria**:
• *Given* a workout with corrupted summary altitude extrema and a valid `ALTITUDE_STREAM`, *When* mapped by `WorkoutDataMapper`, *Then* true extrema are derived from the stream and persisted without rewriting valid workouts.

### REQ-DAT-017: Workout Origin Source Provenance Attribute [Verified]
- **Tests**: `TST-DAT-012`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-TRK-011`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSource.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutData.kt`, `WorkoutHeaderData.kt`, `WorkoutDataMapper.kt`, `LegacyImportEngine.kt`, `WorkoutHeader.kt`
- **Rationale**: Store, maintain, and display whether each workout originated from live tracking or an imported file format (TCX, GPX, FIT).
- **Description**:
  - **REQ-DAT-017.1** (*WorkoutSource Domain Enum*): The system SHALL define `WorkoutSource` (`TRACKED`, `TCX`, `GPX`, `FIT`) with `fromString(value: String?)` defaulting to `TRACKED` for null, blank, or unrecognized values.
  - **REQ-DAT-017.2** (*Schema v24 Provenance Column*): `WorkoutSummariesDatabaseManager` (`DB_VERSION >= 24`) SHALL define and idempotently migrate column `source text DEFAULT 'TRACKED'` on `workout_summaries` and persist it via `updateWorkoutData()`.
  - **REQ-DAT-017.3** (*Ingestion Pipeline Tagging*): Live tracking, TCX, GPX, and FIT importers SHALL persist `SOURCE` (`"TRACKED"`, `"TCX"`, `"GPX"`, `"FIT"`), while backup restoration preserves existing `SOURCE` values.
  - **REQ-DAT-017.4** (*Domain Mapping Propagation*): `WorkoutData`, `WorkoutHeaderData`, `WorkoutDataMapper`, and `WorkoutRepository.saveWorkout` SHALL map and preserve `source: WorkoutSource` with fallback to `TRACKED`.
  - **REQ-DAT-017.5** (*Header Origin Badge*): `WorkoutHeader` SHALL render a Material 3 tonal origin badge in Row A when `data.source != WorkoutSource.TRACKED` and omit the badge for live-tracked workouts.
  - **REQ-DAT-017.6** (*9-Locale Origin String Parity*): Origin label resources (`workout_source_tracked`, `workout_source_tcx`, `workout_source_gpx`, `workout_source_fit`) SHALL maintain 100% 9-locale parity across EN, DE, ES, FR, IT, JA, NL, PL, and PT.

### REQ-DAT-021: Workout Origin Source Batch Mapping Symmetry and Cursor Snapshot Propagation [Verified]
- **Tests**: `TST-DAT-016`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutDataMapper.kt`, `WorkoutData.kt`, `WorkoutHeader.kt`
- **Rationale**: Enforce Rule 20 mapping symmetry so batch-loaded workouts retain exact origin provenance alongside single-row queries (`ATT-2387`).
- **Description**:
  - **REQ-DAT-021.1** (*RawCursorSnapshot Provenance Field*): `WorkoutDataMapper.RawCursorSnapshot` SHALL declare `source: WorkoutSource = WorkoutSource.TRACKED`.
  - **REQ-DAT-021.2** (*Snapshot Cursor Extraction*): `WorkoutDataMapper.readCursorSnapshot()` SHALL extract `WorkoutSummaries.SOURCE` via `WorkoutSource.fromString(...)` defaulting to `WorkoutSource.TRACKED`.
  - **REQ-DAT-021.3** (*Symmetric Snapshot-to-Domain Mapping*): `WorkoutDataMapper.fromSnapshot()` and `fromCursor()` SHALL populate `WorkoutData.source` from `snapshot.source`.
  - **REQ-DAT-021.4** (*Contract Test Symmetry Guard*): Automated contract verification SHALL confirm that all cursor-mapped properties on `WorkoutData` are present in `RawCursorSnapshot`, extracted in `readCursorSnapshot`, and mapped in `fromSnapshot`.
  - **REQ-DAT-021.5** (*Batch-Loaded Header Badge Parity*): Batch-loaded `TCX`, `GPX`, and `FIT` workouts in `WorkoutRepository`, `PeriodsRepository`, and `WorkoutClusterRepository` SHALL display their origin source badge in `WorkoutHeader` and workout list cards.

### REQ-DAT-025: Authoritative Database Cursor Row and Batch Mappers for Route and Cluster Repositories [Verified]
- **Tests**: `TST-DAT-020`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RoutesDatabaseManager.kt`, `WorkoutClusterDatabaseManager.kt`, `WorkoutClusterRepository.kt`
- **Rationale**: Eliminate duplicated inline cursor column extractions across route and cluster persistence layers (`ATT-3366`, Rules 20 & 36).
- **Description**:
  - **REQ-DAT-025.1** (*Row Mapper Non-Advancement Invariant*): Row-level `fromCursor` mappers SHALL read strictly from the cursor's current row without advancing, resetting, or closing the cursor.
  - **REQ-DAT-025.2** (*Batch Mapper Iteration Invariant*): Batch `fromCursorBatch` mappers SHALL iterate from `moveToFirst()` through `moveToNext()` into an immutable list while leaving cursor closure to the caller.
  - **REQ-DAT-025.3** (*Routes Database Mappers*): `RoutesDatabaseManager` SHALL expose centralized row and batch mappers for `RouteWaypoint`, `PathPoint`, and `RouteSummary`.
  - **REQ-DAT-025.4** (*Route Query Delegation*): `getWaypointsForRoute()` and `getRoutePath()` SHALL delegate cursor mapping exclusively to those centralized mappers.
  - **REQ-DAT-025.5** (*One-Time Column Index Caching*): Batch mappers SHALL resolve column indices once per query via immutable index holders (`WaypointIndices`, `PathPointIndices`) rather than per-row lookups.
  - **REQ-DAT-025.6** (*Cluster Database & Batch Key Mappers*): `WorkoutClusterDatabaseManager` and `WorkoutClusterRepository` SHALL expose `fromCursor`, `fromCursorBatch`, `WorkoutBatchKey.fromCursor`, and `fromCursorBatchKeys` preserving `WaypointType.GENERIC` and `altitude = 0.0` fallbacks.

### REQ-DAT-044: Authoritative Cursor Mappers for Workout Cluster Engine and Equipment Data Provider Architecture [Verified]
- **Tests**: `TST-DAT-040`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterEngine.kt`, `EquipmentDataProvider.kt`, `WorkoutClusterRepository.kt`, `WorkoutClusterDatabaseManager.kt`
- **Rationale**: Complete Rule 20 DTO mapper centralization in clustering and equipment providers (`ATT-3577`).
- **Description**:
  - **REQ-DAT-044.1** (*WorkoutBoundsDto Mapper*): `WorkoutBoundsDto.fromCursor` SHALL extract nullable bounding coordinates (`BOUND_MIN_LAT`, `BOUND_MIN_LNG`, `BOUND_MAX_LAT`, `BOUND_MAX_LNG`) with `hasPoints` for `WorkoutClusterEngine.recalculateClusterAnchors`.
  - **REQ-DAT-044.2** (*ClusterWorkoutCandidateDto Mapper*): `ClusterWorkoutCandidateDto.fromCursor` SHALL extract candidate workout metadata for `WorkoutClusterEngine.clusterExistingWorkouts`.
  - **REQ-DAT-044.3** (*WorkoutEquipmentDto Mapper*): `WorkoutEquipmentDto.fromCursor` SHALL extract `SPORT_ID` and `EQUIPMENT_ID` for `EquipmentDataProvider.getEquipmentData` while preserving `equipmentId > 0` short-circuiting.
  - **REQ-DAT-044.4** (*Centralized Batch Key Extraction*): `WorkoutClusterDatabaseManager` SHALL own `WorkoutBatchKey` and `fromCursorBatchKeys` with zero direct `getColumnIndex` / `getColumnIndexOrThrow` calls in `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, or `EquipmentDataProvider.kt`.
  - **REQ-DAT-044.5** (*Repository Scratch File Hygiene*): Stray scratch and backlog files from `4f39e595` (`docs/attachments/`, `docs/engineering/backlog/`) SHALL remain absent from the repository tree.

### REQ-DAT-043: Deterministic Resource Management via Try-With-Resources and Bounds Checking on SQLite Cursors Across Legacy Database Managers [Verified]
- **Tests**: `TST-DAT-039`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `ExportStatusDatabaseManager.java`, `DevicesDatabaseManager.java`, `SportTypeDatabaseManager.java`, `TrackingViewsDatabaseManager.java`, `BaseFileWriter.kt`, `tools/lint_cursor_safety.py`
- **Rationale**: Eliminate cursor leaks and `CursorIndexOutOfBoundsException` crashes across Java database managers and exporters (`ATT-3550`).
- **Description**:
  - **REQ-DAT-043.1** (*Automatic Cursor Resource Closing*): All internally consumed query cursors across Java database managers, helpers, and file writers SHALL use `try-with-resources` (`AutoCloseable`), while public/protected `Cursor` provider methods leave returned cursors open for their callers.
  - **REQ-DAT-043.2** (*Bounds-Checked Navigation & Canonical Sentinels*): All cursor navigations (`moveToFirst`, `moveToLast`, `moveToNext`) SHALL verify row availability before column reads and return canonical empty-state sentinels (`emptyList()`, `null`, `-1L`, `0`/`0.0`, `false`) on empty results.
  - **REQ-DAT-043.3** (*Automated Static Cursor Audit*): Static cursor safety verification (`tools/lint_cursor_safety.py`) SHALL verify zero unshielded local cursor allocations in Java database managers while whitelisting intentional `Cursor` provider signatures.

### REQ-DAT-026: Targeted Single-Row Query and Bounds-Checked Resume Reconstruction in TrackerService [Verified]
- **Tests**: `TST-DAT-021`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`
- **Rationale**: Prevent CursorWindow memory exhaustion and empty-table crashes during interrupted workout resumption (`ATT-3549`).
- **Description**:
  - **REQ-DAT-026.1** (*Targeted 7-Column Single-Row Projection*): `TrackerService.recreateValuesWhenResuming()` SHALL query strictly the 7 required scalar columns (`FILE_BASE_NAME`, `C_ID`, `TIME_TOTAL_s`, `TIME_ACTIVE_s`, `CALORIES`, `LAPS`, `DISTANCE_TOTAL_m`) ordered by `_id DESC LIMIT 1`.
  - **REQ-DAT-026.2** (*Scoped Cursor & Bounds-Checked Extraction*): `recreateValuesWhenResuming()` SHALL wrap the query cursor in `try-with-resources`, check `cursor != null && cursor.moveToFirst()`, validate column indices, and extract `mWorkoutID` as a 64-bit `long`.
  - **REQ-DAT-026.3** (*Empty-Table Resilience*): When no summary record exists, `recreateValuesWhenResuming()` SHALL log a warning and preserve canonical sentinel defaults (`mWorkoutID = -1L`, `mBaseFileName = ""`, zero counters) without crashing.
  - **REQ-DAT-026.4** (*Resumed Telemetry Parity*): When a valid summary row exists, `recreateValuesWhenResuming()` SHALL restore session fields and invoke `BANALService.setInitialSensorValue(...)` with exact parity.

### REQ-DAT-002: Support automatic deletion of old workouts [Implemented]
- **Tests**: `TST-MAN-001`
- **System Requirement(s)**: Derived (SW-only) — Internal software persistence, indexing, or aftermath aggregation optimization
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutDeletionHelper.java`, `WorkoutRepository.kt`
- **Rationale**: Manage device storage automatically by pruning expired workout histories.
- **Description**: `WorkoutDeletionHelper.deleteOldWorkouts()` SHALL delegate retention-based deletion (`daysToKeep`) to `WorkoutRepository.deleteOldWorkoutsCascade()` with progress callback notifications.

### REQ-DAT-010: Bulk Workout Deletion & Relational Storage Purge [Verified]
- **Tests**: `TST-DAT-004`
- **System Requirement(s)**: Derived (SW-only) — Internal software persistence, indexing, or aftermath aggregation optimization
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutRepository.kt`, `WorkoutDeletionHelper.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`, `LapsDatabaseManager.java`
- **Rationale**: Ensure age-based bulk deletion purges all relational workout artifacts (summaries, samples tables, laps, extrema, and export status) consistently.
- **Description**: `WorkoutRepository.deleteOldWorkoutsCascade()` SHALL select workouts older than the configured retention threshold ($D \ge 0$ days) and purge their summary rows, relational sample tables, laps, extrema, and export status records.

### REQ-DAT-003: Provide period-based statistics (W/M/Y) [Implemented]
- **Tests**: `TST-MAN-001`, `TST-PERF-004`, `TST-BUG-002`
- **System Requirement(s)**: Derived (SW-only) — Internal software persistence, indexing, or aftermath aggregation optimization
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodsViewModel.kt`, `PeriodsRepository.kt`, `PeriodData.kt`
- **Rationale**: Enable long-term training volume analysis across Day, Week, Month, and Year aggregations via reactive in-memory projection (`REQ-PER-056`, `ATT-8131`).
- **Description**: `PeriodsRepository` (`groupedPeriods`) and `PeriodsViewModel` SHALL project finished workout metrics into in-memory Day, Week, Month, and Year `PeriodSummary` aggregations.

### REQ-DAT-011: Period Cache Synchronization & Resynchronization upon Bulk Deletion [Verified]
- **Tests**: `TST-DAT-005`, `TST-UI-392`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodsRepository.kt`, `PeriodData.kt`, `WorkoutRepository.kt`
- **Rationale**: Keep period aggregates consistent immediately after bulk workout deletions (`ATT-296`, evolved onto stateless reactive `PeriodsRepository.groupedPeriods` under `ATT-8131` / `REQ-PER-056`).
- **Description**:
  - **REQ-DAT-011.1** (*Purged Period Removal*): Following bulk workout deletion in `WorkoutRepository`, `PeriodsRepository` SHALL omit all Day, Week, Month, and Year groups (`getPeriodSortKey`) retaining zero surviving finished workouts.
  - **REQ-DAT-011.2** (*Boundary Period Recalculation*): Boundary periods spanning the retention cutoff date SHALL be recalculated cleanly strictly from surviving workouts (`WorkoutData` duration, distance, geographic bounds, and sport breakdowns).
  - **REQ-DAT-011.3** (*Surviving Foreign Reference Integrity*): Period longest-workout and spatial-extremum references SHALL resolve strictly to surviving workout IDs or absent values without dangling deleted IDs.

---

## 2. Barometric Reference Elevation Calibration & Known Location Management
*Geofenced start-location altitude storage, Open-Meteo DEM reference lookup, locked-location immutability, and self-healing workout start counts.*

### REQ-DAT-007: Automated Altitude Reference Discovery & Stable Reference Elevation Preservation [Verified]
- **Tests**: `TST-DAT-001`, `TST-DAT-002`, `TST-DAT-009`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KnownLocationsDatabaseManager.java`, `KnownLocationsRepository.kt`, `AttFusedDevice.kt`, `ElevationService.kt`
- **Rationale**: Maintain `StartLocation2Altitude.db` reference altitudes without corrupting them via atmospheric pressure drift.
- **Description**:
  - **REQ-DAT-007.1** (*Zero Altitude Mutation on Match*): `KnownLocationsDatabaseManager.learnLocation()` SHALL NOT overwrite the stored `altitude` of an existing known location within the `200 m` geofence radius.
  - **REQ-DAT-007.2** (*Hit Count Frequency Increment*): When matching an existing known location (including `is_locked = 1`), `learnLocation()` SHALL increment `hitCount` while preserving stored coordinates and altitude.
  - **REQ-DAT-007.3** (*Synchronous Uncalibrated Insert Protection*): When no known location matches at workout start, `KnownLocationsDatabaseManager` and barometric calibration (`AttFusedDevice` / `ElevationService`) SHALL request asynchronous DEM elevation rather than synchronously inserting raw barometric pressure as an authoritative reference.
  - **REQ-DAT-007.4** (*Atomic Geofence Upsert Transaction*): Geofence lookups and row creations/updates in `KnownLocationsDatabaseManager` SHALL execute inside explicit atomic database transactions to prevent duplicate spatial rows under concurrent resolution.

### REQ-DAT-014: Internet Digital Elevation Model (DEM) Reference Altitude Retrieval, Spatial Caching & Legacy Location Healing [Verified]
- **Tests**: `TST-DAT-008`
- **System Requirement(s)**: `SYSREQ-DEX-002`, `SYSREQ-DEX-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ElevationService.kt`, `ElevationSource.kt`, `KnownLocationsDatabaseManager.java`, `AttFusedDevice.kt`, `AttFusedDemResolver.kt`
- **Rationale**: Ground barometric calibration in authoritative Open-Meteo DEM elevation while remaining resilient offline (`Dispatchers.IO`).
- **Description**:
  - **REQ-DAT-014.1** (*Asynchronous Open-Meteo DEM Query*): `ElevationService` SHALL query Open-Meteo (`https://api.open-meteo.com/v1/elevation`) asynchronously on a background worker without blocking sensor dispatch or UI threads.
  - **REQ-DAT-014.2** (*5-Decimal Coordinate Quantization*): Coordinates submitted to the DEM API and persisted in `StartLocation2Altitude.db` SHALL be rounded to 5 decimal places ($\approx 1.1\text{ m}$ precision).
  - **REQ-DAT-014.3** (*200 m Spatial Geofence Caching*): Workouts starting within `200 m` of an existing cached location SHALL reuse the stored reference altitude without issuing network requests.
  - **REQ-DAT-014.4** (*Schema v5 Migration*): `KnownLocationsDatabaseManager` (`DB_VERSION >= 5`) SHALL add `is_locked` (`DEFAULT 0`) and `source` (`DEFAULT 'LEGACY_RAW'`) using framework-managed atomic upgrades (`REQ-DAT-008`).
  - **REQ-DAT-014.5** (*Locked Location Immutability*): Known locations with `is_locked == 1` SHALL NOT be modified by automated learning or DEM batch healing.
  - **REQ-DAT-014.6** (*Timeout & Offline GPS Fallback*): HTTP requests SHALL enforce a 5-second timeout and, on offline state, HTTP 429, or 5xx failure, fall back gracefully to GPS altitude (`source = GPS_FALLBACK`, `is_locked = 0`) with circuit-breaker protection.
  - **REQ-DAT-014.7** (*Unlocked Legacy Batch Healing*): Upon connectivity after V4-to-V5 upgrade, the system SHALL asynchronously query DEM elevation for unlocked `LEGACY_RAW` locations and update them to `INTERNET_DEM` without modifying locked rows.

### REQ-DAT-015: Decoupled Barometric Altimeter Calibration and Authoritative Workout Start Counting [Verified]
- **Tests**: `TST-DAT-010`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AttFusedDevice.kt`, `KnownLocationsRepository.kt`, `KnownLocationsDatabaseManager.java`, `TrackerService.java`
- **Rationale**: Ensure location start counts reflect actual initiated workouts rather than passive app cold starts (`ATT-1447`).
- **Description**:
  - **REQ-DAT-015.1** (*Read-Only Warmup Calibration*): During sensor calibration (`AttFusedDevice.calibrateAltimeter` / `KnownLocationsRepository.getMyLocation`), known-location lookups SHALL read stored altitude without incrementing `hitCount` or mutating database rows.
  - **REQ-DAT-015.2** (*Atomic Workout Start Recording*): `KnownLocationsDatabaseManager.recordWorkoutStart()` SHALL atomically increment `hitCount` for an existing `200 m` geofence match or insert a new location with `hitCount = 1`, geocoded name, and reference altitude.
  - **REQ-DAT-015.3** (*Single-Shot New Session Trigger*): `TrackerService` SHALL invoke `recordWorkoutStart()` asynchronously once per `START_NORMAL` session upon acquiring the first valid GPS fix (`mWorkoutStartLocationRecorded`), suppressing increments on `RESUME_BY_USER` and `RESUME_SERVICE_RECREATION`.
  - **REQ-DAT-015.4** (*Historical Hit Count Preservation*): Existing `hitCount` records in `StartLocation2Altitude.db` SHALL be preserved without destructive resets.

### REQ-DAT-016: Authoritative Workout Start Count Self-Healing Reconciliation & Reactive Presentation [Verified]
- **Tests**: `TST-DAT-011`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `KnownLocationsDatabaseManager.java`, `KnownLocationsRepository.kt`, `RoutesDatabaseManager.kt`, `RoutesRepository.kt`, `WorkoutDeletionCoordinator.kt`, `KnownLocationsViewModel.kt`, `KnownLocationsScreen.kt`
- **Rationale**: Reconcile bloated or orphaned 0-start location records while preserving manual pins, locked/home locations, and `REQ-UI-186` route start anchors (`ATT-1734`, `ATT-10487`).
- **Description**:
  - **REQ-DAT-016.1** (*Authoritative Start Location Extraction*): `WorkoutSummariesDatabaseManager.getAllWorkoutStartLocations()` SHALL return recorded workout start coordinates from `TABLE_EXTREMA_VALUES` (`LATITUDE`, `START`) and propagate query or unavailability failures rather than returning an empty list.
  - **REQ-DAT-016.2** (*Zero-Corruption Elevation Healing*): `KnownLocationsDatabaseManager.upsertLocationByGeofence()` SHALL NOT increment `hitCount` during DEM elevation updates or healing.
  - **REQ-DAT-016.3** (*Self-Healing Reconciliation & Route-Safe Pruning*): `KnownLocationsRepository.reconcileHitCounts()` and `reconcileHitCountsWithWorkoutSummaries()` SHALL run off the main UI thread on init and after workout/route deletions, updating each `hitCount` to its matching workout start count (`d <= loc.radius`), pruning rows strictly when `count == 0 && !loc.isHome && loc.source != ElevationSource.MANUAL_USER && !loc.isLocked` with zero stored route starts within `d <= loc.radius`, and skipping all deletions when summary or route databases fail.
  - **REQ-DAT-016.4** (*Reactive UI Starts Map*): `KnownLocationsViewModel` SHALL observe `WorkoutRepository.allWorkouts` to compute `startsByLocationId` (`d <= location.radius`) and sort `KnownLocationSortOrder.STARTS` accordingly.
  - **REQ-DAT-016.5** (*Card & Filter Count Parity*): `KnownLocationCard` SHALL display `startsCount = uiState.startsByLocationId[item.id] ?: item.hitCount`, matching `WorkoutFilterCriteria` 1:1.
  - **REQ-DAT-016.6** (*Manual Location Creation Start Count*): Manual location creation via `+` FAB or Cockpit calibration SHALL initialize `HIT_COUNT = 0` and immediately reconcile against existing workout starts.

---

## 3. Multi-Format File Export Pipelines & Export Resilience
*TCX, GPX, CSV, GoldenCheetah JSON, and binary FIT export writers, background export resilience, and legacy exporter decommissioning.*

### REQ-EXP-001: Export Interoperability [Implemented]
- **Tests**: `TST-REG-003`, `TST-EXP-004`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `writer/`, `TCXFileWriter.kt`, `GPXFileWriter.java`, `CSVFileWriter.java`, `GCFileWriter.java`, `FitFileWriter.kt`
- **Rationale**: Ensure exported activity files interoperate cleanly with external analytical platforms.
- **Description**:
  - **REQ-EXP-001.1** (*Multi-Format Export Support*): The export subsystem SHALL support exporting workouts to GPX, TCX, CSV, GoldenCheetah JSON, and FIT file formats.
  - **REQ-EXP-001.2** (*TCX v2 Integer Telemetry Formatting*): `TCXFileWriter` SHALL adhere to the TCX Version 2.0 schema by formatting `<Cadence>`, `<Watts>`, and `<RunCadence>` values as integers.

### REQ-EXP-022: GPX/TCX Export XML Well-Formedness, Garmin Schema Compliance, Downloads MIME Type & Privacy Protection [Verified]
- **Tests**: `TST-EXP-019`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `GPXFileWriter.java`, `TCXFileWriter.kt`, `BaseExporter.java`, `BaseFileWriter.kt`, `FileFormat.java` (`SimpleDateFormat` replaced by `DateTimeFormatter`)
- **Rationale**: Guarantee schema-compliant XML exports, thread-safe UTC formatting, per-format MediaStore MIME types, and zero privacy leaks of internal community upload files into shared `Downloads/` (`ATT-4013`).
- **Description**:
  - **REQ-EXP-022.1** (*GPX Track Segment State Machine*): `GPXFileWriter` SHALL track `isSegmentOpen` so `<trkseg>` and `</trkseg>` tags balance across empty workouts, single-lap tracks, and cropped initial laps (`lap > 0`).
  - **REQ-EXP-022.2** (*TCX `<Creator>` Placement & Child Elements*): `TCXFileWriter` SHALL emit `<Creator xsi:type="Device_t">` strictly inside `<Activity>` (after `<Notes>` and before `<Extensions>`) with `<Name>`, `<UnitId>`, `<ProductID>`, and `<Version>`.
  - **REQ-EXP-022.3** (*TCX `<Author>` Child Elements*): `TCXFileWriter` SHALL populate `<Author xsi:type="Application_t">` under `<TrainingCenterDatabase>` with `<Name>`, `<Build>/<Version>`, `<LangID>`, and `<PartNumber>`.
  - **REQ-EXP-022.4** (*Thread-Safe UTC Timestamp Formatting*): `GPXFileWriter` and `TCXFileWriter` SHALL format XML timestamps using immutable thread-safe `DateTimeFormatter` instances anchored to `ZoneOffset.UTC`.
  - **REQ-EXP-022.5** (*Explicit File Downloads Copy*): `BaseFileWriter` and `BaseExporter` SHALL copy user-initiated file exports (`ExportType.FILE`) to the public `Downloads/` directory on Android 10+.
  - **REQ-EXP-022.6** (*Internal Upload Privacy Isolation*): `BaseFileWriter` SHALL NOT copy internal temporary community upload files (`FileFormat.STRAVA` or `ExportType.COMMUNITY`) to the public `Downloads/` directory.
  - **REQ-EXP-022.7** (*Per-Format MIME Type Resolution*): `FileFormat.getMimeType()` SHALL supply standard per-format MIME types (`GPX`, `TCX`/`STRAVA`, `FIT`, `CSV`, `GC`) for `copyFileToDownloads`.
  - **REQ-EXP-022.8** (*Null-Safe MediaStore Insertion Guard*): `copyFileToDownloads` SHALL guard against null `targetUri` without throwing `NullPointerException`.

### REQ-DAT-012: TCX Lap Information (Name and Description) Bidirectional Export & Import [Verified]
- **Tests**: `TST-DAT-006`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TCXFileWriter.kt`, `TcxWorkoutParser.kt`, `TcxParser.kt`, `LegacyImportEngine.kt`, `LapsDatabaseManager.java`
- **Rationale**: Preserve custom lap labels, quick tags, and coaching notes across TCX export/import round trips.
- **Description**:
  - **REQ-DAT-012.1** (*TCX Lap Notes & Extension Export*): `TCXFileWriter` SHALL serialize each lap's non-empty `name`/`description` after `</Track>` and before `</Lap>` via human-readable `<Notes>` (`[Name] Description`, `[Name]`, or `Description`) and lossless `<Extensions>/<att:LapExtension>`.
  - **REQ-DAT-012.2** (*TCX Activity Notes & XML Escaping*): `TCXFileWriter` SHALL serialize overall `WorkoutSummaries.DESCRIPTION` under `<Activity><Notes>` before `<Creator>` and XML-escape all text content (`&amp;`, `&lt;`, `&gt;`, `&quot;`, `&apos;`).
  - **REQ-DAT-012.3** (*Single-Query Lap Pre-Load*): `TCXFileWriter` SHALL pre-load all workout laps in a single `LapsDatabaseManager.getLaps(workoutID)` query before trackpoint streaming.
  - **REQ-DAT-012.4** (*TCX Lap Notes & Extension Parsing*): `LegacyImportEngine` and `TcxWorkoutParser` (`TcxParser`) SHALL isolate lap `<Notes>` from activity `<Notes>`, parse `<att:LapExtension>` tags or bracketed/unbracketed `<Notes>` into `ParsedLap.name` and `ParsedLap.description`, and persist them in `LapsDatabaseManager`.

### REQ-DAT-013: TCX Workout Name & Description Bidirectional Export & Import [Verified]
- **Tests**: `TST-DAT-007`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BaseFileWriter.kt`, `TCXFileWriter.kt`, `LegacyImportEngine.kt`, `WorkoutClusterEngine.kt`
- **Rationale**: Preserve custom workout names and descriptions across TCX export/import cycles without cluster-name overwriting.
- **Description**:
  - **REQ-DAT-013.1** (*Header Name Loading*): `BaseFileWriter.getHeaderData()` SHALL load `workoutName` from `WorkoutSummaries.WORKOUT_NAME`.
  - **REQ-DAT-013.2** (*Activity Notes & Extension Serialization*): `TCXFileWriter` SHALL serialize `<Activity><Notes>` (`[Workout Name] Description`, `[Workout Name]`, or `Description`) and `<Activity><Extensions><att:ActivityExtension>` with XML-escaped `<att:Name>` and `<att:Description>`.
  - **REQ-DAT-013.3** (*TCX Workout Name & Notes Import*): `LegacyImportEngine` SHALL extract `workoutName` and `workoutNotes` from `<att:ActivityExtension>`, `<Training><Plan><Name>`, or activity `<Notes>` and persist `WORKOUT_NAME` in `WorkoutSummaries` (falling back to `baseFileName` only when absent) so custom names are preserved against cluster-name overwrites.

### REQ-DAT-018: Full-Telemetry FIT Workout Exporter via Garmin FIT SDK (`FitFileWriter`) [Verified]
- **Tests**: `TST-DAT-013`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FitFileWriter.kt`, `ExportSportMapper.kt`, `FileFormat.java`, `ExportManager.java`, `TrainingApplication.java`, `ExportTabContent.kt`
- **Rationale**: Provide compact, industry-standard binary `.fit` activity export using the official Garmin FIT SDK (`ATT-1827`, `ATT-10079`).
- **Description**:
  - **REQ-DAT-018.1** (*FIT V2.0 Binary Encoding*): `FitFileWriter` SHALL encode CRC-protected binary `.fit` activity files using `com.garmin.fit.FileEncoder` with `Fit.ProtocolVersion.V2_0`.
  - **REQ-DAT-018.2** (*FIT Activity & Session Hierarchy*): `FitFileWriter` SHALL write `FileIdMesg`, `ActivityMesg`, and `SessionMesg` with canonical `sport`/`subSport` resolved via `ExportSportMapper` (including indoor trainer precedence, Gravel, MTB, Hike, Swim, Bike, Run, Walk), totals, and session extrema.
  - **REQ-DAT-018.3** (*FIT Lap & Record Streaming*): `FitFileWriter` SHALL encode `LapMesg` entries from `LapsDatabaseManager` and sequential 1 Hz `RecordMesg` entries with semicircle coordinates (`degrees * (2^31 / 180.0)`), altitude, distance, speed, HR, cadence, power, and temperature when present.
  - **REQ-DAT-018.4** (*Export Architecture & Settings Integration*): `FileFormat`, `ExportManager`, `TrainingApplication`, and `ExportTabContent` SHALL register `FIT` across local exports, Dropbox uploads, preference toggles, and non-translatable `R.string.FIT`.

### REQ-DAT-028: UTC-Anchored Binary FIT Export, Transient Lap Synthesis, Fail-Fast Stream Error Propagation, and Application Context Lifetime [Verified]
- **Tests**: `TST-DAT-023`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `FitFileWriter.kt` (`SimpleDateFormat` replaced by `DateTimeFormatter`)
- **Rationale**: Eliminate timezone-offset corruption, unsegmented FIT validation failures, silent truncation on errors, and Activity leaks in FIT export (`ATT-3994`).
- **Description**:
  - **REQ-DAT-028.1** (*UTC-Anchored Timestamp Conversion*): `FitFileWriter` SHALL convert all database timestamps using thread-safe `DateTimeFormatter` instances anchored to `ZoneOffset.UTC` so local device timezones do not shift encoded FIT epochs.
  - **REQ-DAT-028.2** (*Transient Single-Lap Synthesis*): When `LapsDatabaseManager.getLaps()` is empty or null, `FitFileWriter` SHALL encode one transient in-memory `LapMesg` matching session `totalElapsedTime`, `totalTimerTime` (supporting pauses), distance, and sport metadata with `sessionMesg.numLaps = 1` without mutating `Laps.db`.
  - **REQ-DAT-028.3** (*Fail-Fast Error Handling & Partial File Cleanup*): Upon invalid `startTime`, negative duration, or sample-query failure, `FitFileWriter` SHALL abort immediately, close `FileEncoder`, delete any partial `.fit` file, and return `ExportResult(false, false, ...)`.
  - **REQ-DAT-028.4** (*Application Context Lifetime*): `FitFileWriter` SHALL pass `context.getApplicationContext()` to `BaseExporter` to prevent Activity lifecycle leaks.

### REQ-DAT-027: GoldenCheetah JSON File Export Format and Data Integrity Verification [Verified]
- **Tests**: `TST-DAT-022`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `GCFileWriter.java`, `ExportSportMapper.kt`
- **Rationale**: Produce locale-independent, precision-preserving GoldenCheetah Ride JSON files (`ATT-2169`, `ATT-10079`).
- **Description**:
  - **REQ-DAT-027.1** (*Locale-Independent Numeric JSON Samples*): `GCFileWriter` SHALL serialize all `SAMPLES` metrics as raw JSON numbers (`Double` or `Int`, never locale-formatted strings with decimal commas).
  - **REQ-DAT-027.2** (*GPS Double-Precision Validation*): `GCFileWriter` SHALL validate both `LATITUDE` and `LONGITUDE` via `dataValid(...)` and extract both at full 64-bit `double` precision.
  - **REQ-DAT-027.3** (*INTERVALS Lap Array*): When laps exist in `LapsDatabaseManager`, `GCFileWriter` SHALL serialize an `"INTERVALS"` array under `"RIDE"` containing `NAME`, `START`, and `STOP` integer seconds.
  - **REQ-DAT-027.4** (*Canonical Sport & SubSport TAGS*): `GCFileWriter` SHALL populate `"TAGS"."Sport"` (`"Bike"`, `"Run"`, `"Walk"`, `"Swim"`, custom `gcName`, or `""` for `OTHER`) and conditional `"SubSport"` via `ExportSportMapper` alongside workout title, notes, device, and data tags.
  - **REQ-DAT-027.5** (*UTC Start Time & Resource Cleanup*): `GCFileWriter` SHALL format `STARTTIME` in UTC (`"yyyy/MM/dd HH:mm:ss UTC"`, `Locale.US`) and manage writers and cursors inside `try-with-resources`.

### REQ-EXP-018: FIT Format Support in Detailed Export Report, Safe Database Upsert & Workout Header Export Menu Integration [Verified]
- **Tests**: `TST-EXP-015`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExportStatusDatabaseManager.java`, `ExportStatusDataProvider.kt`, `ExportStatusRepository.kt`, `WorkoutHeader.kt`, `strings.xml` (all 9 locales)
- **Rationale**: Expose FIT export status in `ExportDetailsDialog` (including legacy workouts) and offer direct on-demand FIT export in `WorkoutHeader` (`ATT-2310`).
- **Description**:
  - **REQ-EXP-018.1** (*Safe Export Status Upsert*): `ExportStatusDatabaseManager.updateExportStatus()` SHALL insert missing rows (defaulting `EXPORT_STATUS` to `UNWANTED`) when an `UPDATE` affects 0 rows, handling `exportType == null` across all supported export types for the format.
  - **REQ-EXP-018.2** (*Missing Format Row Synthesis in Details*): `ExportStatusDataProvider` and `ExportStatusRepository` SHALL synthesize missing `exportType.exportToFileFormats` entries (such as `FIT` on legacy workouts) with status `UNWANTED` in canonical format order.
  - **REQ-EXP-018.3** (*Workout Header FIT Menu Entry*): `WorkoutHeader` SHALL expose `FileFormat.FIT` (`R.string.fitWrite`) in its overflow export menu to trigger on-demand FIT export.
  - **REQ-EXP-018.4** (*9-Locale FIT Menu Label Parity*): `fitWrite` SHALL maintain 100% 9-locale parity across EN, DE, ES, FR, IT, JA, NL, PL, and PT.

### REQ-DAT-029: Resilient Background Export & Upload Pipeline, Attempt Capping, Cooperative Cancellation, Transactional Upload Remediation, and Stuck State Recovery [Verified]
- **Tests**: `TST-DAT-024`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BaseExporter.java`, `ExportWorker.kt`, `ExportManager.java`, `ExportStatusDatabaseManager.java`, `WorkoutDeletionHelper.java`
- **Rationale**: Prevent infinite retries, stuck `PROCESSING` rows, and dangling upload tasks across background exports (`ATT-3995`).
- **Description**:
  - **REQ-DAT-029.1** (*Deterministic vs. Retryable Error Classification*): `BaseExporter.export()` SHALL catch all `Throwable`s and classify deterministic errors (`ParseException`, `JSONException`, `IllegalArgumentException`, `NullPointerException`, `IllegalStateException`, `RuntimeException`) as non-retryable while permitting transient `IOException` retries.
  - **REQ-DAT-029.2** (*Retry Capping at 3 Attempts*): `ExportWorker` (`MAX_RETRIES = 3`) SHALL return `Result.retry()` while `result.shallRetry() && runAttemptCount < MAX_RETRIES`, and permanently fail (`informOthersFailed()`, `Result.failure()`) thereafter.
  - **REQ-DAT-029.3** (*Cooperative Cancellation & Resource Cleanup*): `BaseExporter` and all file writers SHALL poll `CancellationSignal` at loop starts and after blocking I/O, throwing `CancellationException`, closing streams/cursors, and deleting partial output files cleanly.
  - **REQ-DAT-029.4** (*Unique Work Naming*): `ExportManager` SHALL enqueue unique work via `getUniqueWorkName(fileBaseName, fileFormat)` tagged with `fileBaseName` and `exportInfo.toString()`.
  - **REQ-DAT-029.5** (*Synchronized Invalidation Cancellation*): `invalidateWorkoutExport()` SHALL synchronously cancel WorkManager tasks by tag and unique name before resetting status.
  - **REQ-DAT-029.6** (*Transactional Dependent Upload Remediation*): When an `ExportType.FILE` job fails permanently, `ExportWorker` SHALL mark the file row `FINISHED_FAILED` and transactionally mark dependent `WAITING` cloud upload rows (`markDependentUploadsFailed`) as `FINISHED_FAILED`.
  - **REQ-DAT-029.7** (*Entry Sanitation, Heartbeat & 3-Phase Stuck-State Recovery*): `ExportManager` and `ExportStatusDatabaseManager` SHALL reject blank/`"null"` `fileBaseName` inputs, refresh `last_updated` every 15 s / 1,000 samples during active export, and execute non-blocking 3-phase recovery (`> 15 min + 30 s` grace) verifying worker liveness and matching `last_updated`/`run_attempt_count` before transitioning stranded rows to `FINISHED_FAILED`.

### REQ-EXP-020: Decommission Obsolete Runkeeper and TrainingPeaks Legacy Exporters, Activities, and Retain Google Maps Legacy Platform Library [Verified]
- **Tests**: `TST-EXP-017`
- **System Requirement(s)**: `SYSREQ-DEX-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/build.gradle`, `AndroidManifest.xml`, `app/proguard-rules.pro`, `MyHelper.java`, `ExportManager.java`, `TrainingApplication.java`, `BaseFileWriter.kt`, `FileFormat.java`, `ExportType.java`, `SportTypeDatabaseManager.java`
- **Rationale**: Remove unmaintained Runkeeper/TrainingPeaks integrations and standalone Apache HttpClient dependencies while retaining `<uses-library android:name="org.apache.http.legacy" android:required="false" />` required by Google Maps dynamic modules (`ATT-3551`, `ATT-5561`).
- **Description**:
  - **REQ-EXP-020.1** (*Legacy Exporter & Activity Excision*): Obsolete Runkeeper and TrainingPeaks token activities, uploaders, file writers, and their `<activity>` manifest declarations SHALL remain absent from the codebase.
  - **REQ-EXP-020.2** (*Apache Dependency Removal*): Standalone `org.apache.httpcomponents` Gradle dependencies SHALL remain excluded from `app/build.gradle`.
  - **REQ-EXP-020.3** (*Google Maps Legacy Library Retention*): `<uses-library android:name="org.apache.http.legacy" android:required="false" />` in `AndroidManifest.xml` and `-dontwarn org.apache.http.**` in `proguard-rules.pro` SHALL be retained for Google Maps SDK compatibility.
  - **REQ-EXP-020.4** (*Dead Elevation & Apache Import Purge*): `MyHelper.java` and `app/src/main/` SHALL omit obsolete `getAltitudeFromUSGS` / `getElevationFromGoogleMaps` helpers and contain zero `org.apache.http` source imports.
  - **REQ-EXP-020.5** (*Living Class Constant & Case Cleanup*): `ExportManager`, `BaseFileWriter`, `FileFormat`, `ExportType`, and `TrainingApplication` SHALL omit commented-out or dead Runkeeper/TrainingPeaks branches and preference constants.
  - **REQ-EXP-020.6** (*Schema & Active Exporter Preservation*): `SportType.RUNKEEPER_NAME` in `SportTypeDatabaseManager` SHALL remain intact for SQLite backward compatibility alongside all active exporters (Strava, Dropbox, Google Drive, TCX, GPX, FIT, CSV, GC).

---

## 4. Strava Cloud Synchronization, OAuth Security & API Compliance
*Strava activity upload, duplicate reconciliation, segment PB/sync, route/equipment sync, data minimization, OAuth CSRF/scheme scoping, 7-day TTL cache compliance, and branding.*

### REQ-EXP-002: Cloud Synchronization [Implemented]
- **Tests**: `TST-REG-003`, `TST-REG-008`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ExportManager.java`, `StravaUploader.kt`, `DropboxUploader.java`, `GoogleDriveUploader.kt`, `StravaSettingsDialog.kt`, `DropboxSettingsDialog.kt`, `GoogleDriveSettingsDialog.kt`
- **Rationale**: Automate workout uploads to connected cloud services and reflect connection state consistently across restarts.
- **Description**:
  - **REQ-EXP-002.1** (*Automated Cloud Upload Dispatch*): `ExportManager` SHALL enqueue automated background workout uploads for enabled cloud services (Strava, Dropbox, and Google Drive) upon workout completion.
  - **REQ-EXP-002.2** (*Persistent Connection State Reflection*): Cloud settings dialogs (`StravaSettingsDialog`, `DropboxSettingsDialog`, `GoogleDriveSettingsDialog`) SHALL persist and display authorized vs. disconnected state across app restarts and navigation.

### REQ-EXP-003: Selective Upload (exclude specific data) [Implemented]
- **Tests**: `TST-MAN-001`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `ExportManager.java`, `StravaUploader.kt`
- **Rationale**: Provide athletes control over which workouts are uploaded to Strava.
- **Description**: `ExportManager` and `WorkoutSummariesDatabaseManager` (`UPLOAD_TO_STRAVA`) SHALL allow excluding individual workouts from Strava upload while retaining local storage and file exports.

### REQ-EXP-005: Exponential backoff for Strava uploads [Implemented]
- **Tests**: `TST-STR-001`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaUploader.kt`
- **Rationale**: Poll Strava's asynchronous upload processing endpoint without saturating API rate limits.
- **Description**: `StravaUploader` SHALL poll Strava upload status using exponential backoff (`INITIAL_WAITING_TIME = 1000 ms`, multiplier `1.4`, up to `MAX_REQUESTS = 10` attempts).

### REQ-EXP-006: Explicit "No upload" option for Strava mapping [Verified]
- **Tests**: `TST-UNT-006`, `TST-UNT-007`, `TST-INT-002`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SportTypeDatabaseManager.java`, `EditSportTypeDialog.kt`, `StravaApiHttpSupport.kt`
- **Rationale**: Allow athletes to opt out of Strava sync for specific custom sport types via `"- No upload -"`.
- **Description**: `SportTypeDatabaseManager`, `EditSportTypeDialog`, and `StravaApiHttpSupport` SHALL support an explicit `"- No upload -"` (`@string/no_upload`) Strava mapping that suppresses Strava metadata updates and automatic uploads for that sport type.

### REQ-EXP-007: Support latest Strava sport types [Implemented]
- **Tests**: `TST-INT-003`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `arrays.xml`, `SportTypeDatabaseManager.java`, `ExportSportMapper.kt`
- **Rationale**: Ensure compatibility with modern Strava sport classifications (such as Trail Run, Gravel Ride, Mountain Bike Ride, Virtual Ride/Run).
- **Description**: `arrays.xml` (`Strava_Sport_Types_Strava_Names` and 9-locale `Strava_Sport_Types_UI_Names`) and `SportTypeDatabaseManager` SHALL support current Strava sport classifications including `TrailRun`, `GravelRide`, `MountainBikeRide`, `VirtualRide`, `VirtualRun`, and `EBikeRide`.

### REQ-EXP-008: Smart Asymmetric Workout Naming Strategy & Pre-Upload Duplicate Discovery for Strava [Verified]
- **Tests**: `TST-EXP-005`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaUploader.kt`, `StravaApiHttpSupport.kt`, `StravaUploadDbHelper.java`
- **Rationale**: Prevent duplicate Strava feed activities on re-import/re-upload while preserving Strava custom titles without overwriting local custom names with Strava's generic time-of-day defaults.
- **Description**:
  - **REQ-EXP-008.1** (*Pre-Upload Duplicate Discovery*): Before uploading an activity file to `POST /api/v3/uploads`, `StravaUploader` SHALL query `GET /api/v3/athlete/activities` around the workout start window and, when an existing matching activity is found, bypass file upload, record its Strava `activity_id`, and enter duplicate reconciliation.
  - **REQ-EXP-008.2** (*Duplicate Cloud Title Authority*): When reconciling an existing Strava activity (`isDuplicate == true`), `StravaUploader` SHALL NOT submit the `name` parameter to Strava's update API, preserving Strava's existing title as authoritative.
  - **REQ-EXP-008.3** (*Local Name Enrichment vs. Default Template Preservation*): During duplicate reconciliation, if the Strava title matches a localized Strava default template (e.g., `"Morning Ride"`, `"Radfahrt am Morgen"`), the app SHALL preserve its local `WORKOUT_NAME`; otherwise, updating `WorkoutSummaries.WORKOUT_NAME` with Strava's custom title.
  - **REQ-EXP-008.4** (*Regex Duplicate Fallback*): In `checkAndUpdateDuplicate()`, `StravaUploader` SHALL inspect both `error` and `status` upload responses for `"duplicate of.*?(\\d+)"` as a fallback when pre-upload discovery was bypassed.
  - **REQ-EXP-008.5** (*Fresh Upload Name Serialization*): For newly uploaded Strava activities (`isDuplicate == false`), `StravaUploader` SHALL include `name` in the metadata update payload only when `workoutName` is non-blank and differs from `fileBaseName`, leaving default/blank names for Strava auto-naming.
  - **REQ-EXP-008.6** (*Metadata Sync Invariant*): `sport_type`/`type`, `gear_id`, `description`, `trainer`, and `commute` metadata SHALL continue to sync on fresh uploads without altering TCX serialization (`REQ-DAT-013`) or spatial route clustering (`REQ-ROU-001`).

### REQ-EXP-009: Strava Duplicate Reconciliation Equipment, Retired Gear & Detailed Sport Type Enrichment [Verified]
- **Tests**: `TST-EXP-006`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaUploader.kt`, `EquipmentDbHelper.java`, `SportTypeDatabaseManager.java`, `WorkoutRepository.kt`
- **Rationale**: Enrich local imported workouts with gear and detailed sport types discovered on matching existing Strava activities without overwriting Strava cloud metadata.
- **Description**:
  - **REQ-EXP-009.1** (*Duplicate Cloud Metadata Authority*): On `isDuplicate == true`, `StravaUploader` SHALL NOT overwrite Strava's `type`/`sport_type` or `gear_id` via `doUpdate`.
  - **REQ-EXP-009.2** (*Equipment Retired Column & Reverse Lookup*): `Equipment.db` SHALL maintain column `Retired` (`INTEGER DEFAULT 0`) and `EquipmentDbHelper.getIdFromStravaId(stravaId)`.
  - **REQ-EXP-009.3** (*Lazy Gear Fetch on Missing Strava Gear ID*): When a duplicate Strava activity references a `gear_id` absent from `Equipment.db`, `StravaUploader` SHALL query `GET /api/v3/gear/{gear_id}` and persist its name, `strava_id`, `frame_type`, sport type, and `Retired` status locally.
  - **REQ-EXP-009.4** (*Local Workout Equipment Enrichment*): When a duplicate activity's `gear_id` resolves to a local equipment ID, `WorkoutSummaries.EQUIPMENT_ID` SHALL be updated accordingly.
  - **REQ-EXP-009.5** (*Detailed Sport Type Enrichment*): `SportTypeDatabaseManager.getSportTypeIdFromStravaName()` SHALL resolve detailed Strava `sport_type`/`type` strings (e.g., `MountainBikeRide` -> MTB) with `BSportType` fallback and update `WorkoutSummaries.SPORT_ID`.
  - **REQ-EXP-009.6** (*Reactive Cache Reload*): `WorkoutRepository.reloadExportStatusesFor()` SHALL refresh `sportId`, `sportName`, `bSportType`, and `equipmentId` in memory after duplicate enrichment.

### REQ-EXP-010: Strava Segment Personal Best Update & Achievement Presentation [Verified]
- **Tests**: `TST-EXP-007`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaUploader.kt`, `SegmentsDatabaseManager.java`, `SegmentsRepository.kt`, `StravaActivitySection.kt`
- **Rationale**: Update local starred segment Personal Best records from Strava post-upload activity feedback and surface new PR achievements in the workout summary.
- **Description**:
  - **REQ-EXP-010.1** (*Segment Effort PR Detection*): When `StravaUploader` retrieves detailed activity feedback (`getStravaActivity`), it SHALL parse `segment_efforts` for valid segment IDs, positive `elapsed_time`, and PR/KOM indicators (`pr_rank == 1`, `kom_rank == 1`, or achievement `rank == 1`).
  - **REQ-EXP-010.2** (*Conditional Faster-PR Persistence*): `SegmentsDatabaseManager.updateSegmentPrTime(stravaSegmentId, newPrTimeSeconds)` SHALL update the segment's stored PR strictly when the segment exists in `StarredSegmentsTable` and `newPrTimeSeconds` is faster than the stored PR (returning `false` otherwise).
  - **REQ-EXP-010.3** (*Reactive Segment Repository Update*): Upon a `true` database update, `StravaUploader` SHALL notify `SegmentsRepository.updateSegmentPr()` so `SegmentListViewModel` and `LiveSegmentsRepository` observe the new PR immediately without restart.
  - **REQ-EXP-010.4** (*Achievement Presentation*): `StravaActivitySection` SHALL display new segment personal best achievements (`prRank == 1`) prominently in the workout summary.

### REQ-EXP-011: Strava Segments Mandatory Daily Automated Synchronization [Verified]
- **Tests**: `TST-EXP-008`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaSettingsDialog.kt`, `StravaSegmentsSyncWorker.kt`, `TrainingApplication.java`, `SegmentsRepository.kt`
- **Rationale**: Keep starred Strava segments fresh within Strava's 7-day cache window via automatic background WorkManager sync (`ATT-913`, `ATT-1178`).
- **Description**:
  - **REQ-EXP-011.1** (*Periodic Daily Segment Worker Scheduling*): When Strava is authenticated, `StravaSegmentsSyncWorker.schedule(context)` SHALL enqueue unique periodic work `automated_strava_segments_sync_work` with connected-network and battery-not-low constraints.
  - **REQ-EXP-011.2** (*Disconnect Cancellation*): When Strava is disconnected, `StravaSegmentsSyncWorker.schedule(context)` SHALL cancel `automated_strava_segments_sync_work`.
  - **REQ-EXP-011.3** (*TTL Pruning & Segment Sync Execution*): In `doWork()`, `StravaSegmentsSyncWorker` SHALL execute 7-day TTL cache pruning, sync starred segments via `SegmentsRepository`, and update `last_update_time_of_strava_segments`.
  - **REQ-EXP-011.4** (*Manual Segment Sync Card*): `StravaSettingsDialog` SHALL display the manual segment synchronization card (`@string/updateStravaSegments`) with the formatted last-sync timestamp.

### REQ-EXP-012: Strava Routes Mandatory Daily Automated Synchronization [Verified]
- **Tests**: `TST-EXP-009`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaSettingsDialog.kt`, `StravaRoutesSyncWorker.kt`, `TrainingApplication.java`, `RoutesRepository.kt`
- **Rationale**: Keep Strava routes synchronized automatically within Strava's 7-day cache window (`ATT-914`, `ATT-1178`).
- **Description**:
  - **REQ-EXP-012.1** (*Periodic Daily Route Worker Scheduling*): When Strava is authenticated, `StravaRoutesSyncWorker.schedule(context)` SHALL enqueue unique periodic work `automated_strava_routes_sync_work` with connected-network and battery-not-low constraints.
  - **REQ-EXP-012.2** (*Disconnect Cancellation*): When Strava is disconnected, `StravaRoutesSyncWorker.schedule(context)` SHALL cancel `automated_strava_routes_sync_work`.
  - **REQ-EXP-012.3** (*TTL Pruning & Route Sync Execution*): In `doWork()`, `StravaRoutesSyncWorker` SHALL execute 7-day TTL cache pruning, sync routes via `RoutesRepository.syncRoutesFromStrava()`, and update `lastUpdateTimeOfStravaRoutes`.
  - **REQ-EXP-012.4** (*Manual Route Sync Card*): `StravaSettingsDialog` SHALL display the manual route synchronization card (`@string/updateStravaRoutes`) with the formatted last-sync timestamp.

### REQ-EXP-019: Automated Background Synchronization for Strava Segments, Routes, and Equipment [Verified]
- **Tests**: `TST-EXP-016`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrainingApplication.java`, `StravaSegmentsSyncWorker.kt`, `StravaRoutesSyncWorker.kt`, `StravaEquipmentSyncWorker.kt`, `StravaDataPurgeManager.kt`, `strings.xml` (all 9 locales)
- **Rationale**: Extend automated background synchronization to Strava equipment, honor configurable sync toggles/intervals, and prevent cold-start preference race cancellations (`ATT-3478`, amending `REQ-EXP-011` and `REQ-EXP-012`).
- **Description**:
  - **REQ-EXP-019.1** (*Startup Preference Initialization Order*): `TrainingApplication.onCreate()` SHALL initialize default preferences prior to scheduling WorkManager workers so `getStravaAccessToken()` never reads uninitialized nulls and cancels valid periodic sync jobs.
  - **REQ-EXP-019.2** (*Sync Preference Accessors*): `TrainingApplication` SHALL expose automated sync boolean toggles (default `true`) and interval-day string settings (default `"1"`) for Strava segments, routes, and equipment.
  - **REQ-EXP-019.3** (*Equipment Sync Worker Lifecycle*): `StravaEquipmentSyncWorker` SHALL schedule `automated_strava_equipment_sync_work` with `ExistingPeriodicWorkPolicy.UPDATE`, refresh OAuth credentials via `StravaHelper.getRefreshedAccessToken()`, run `StravaEquipmentSynchronizeThread`, and cancel the work when disconnected or disabled.
  - **REQ-EXP-019.4** (*Configurable Intervals & Toggle Checks*): `StravaSegmentsSyncWorker`, `StravaRoutesSyncWorker`, and `StravaEquipmentSyncWorker` SHALL schedule using the configured interval days, cancel work if disabled, and verify enabled/connected status before network calls in `doWork()`.
  - **REQ-EXP-019.5** (*Purge Worker Cancellation*): `StravaDataPurgeManager.executeLocalDataPurge()` SHALL cancel `automated_strava_equipment_sync_work` alongside segment and route workers.
  - **REQ-EXP-019.6** (*9-Locale Equipment Sync Strings*): `automated_strava_equipment_sync`, `automated_strava_equipment_sync_summary`, and `strava_equipment_sync_interval` SHALL maintain 100% 9-locale parity across EN, DE, ES, FR, IT, JA, NL, PL, and PT.

### REQ-EXP-013: Strava Activity Feedback Data Minimization to Athlete Achievements [Verified]
- **Tests**: `TST-EXP-010`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaActivityData.kt`, `StravaUploader.kt`, `StravaUploadDbHelper.java`, `StravaActivitySection.kt`
- **Rationale**: Minimize persisted Strava activity payloads strictly to athlete-owned achievements and preserve read-only Command-Query Separation (`ATT-1190`).
- **Description**:
  - **REQ-EXP-013.1** (*Achievement-Only Payload Minimization*): Before persisting Strava activity feedback, `StravaActivityParser.minimize` / `StravaUploader` SHALL extract strictly `"v": 2`, `id`, `segment_efforts`, and `best_efforts`, discarding social/profile/map/partner fields.
  - **REQ-EXP-013.2** (*Null & Inactive Field Omission*): In minimized `"v": 2` JSON, null, empty, non-positive, or false optional fields SHALL be omitted rather than serialized as explicit nulls.
  - **REQ-EXP-013.3** (*Read-Only Query Separation*): `StravaUploadDbHelper.getStravaActivityData()` and query methods SHALL remain strictly read-only without implicit database writes during reads.
  - **REQ-EXP-013.4** (*Backward-Compatible Fault-Tolerant Parsing*): `StravaActivityParser.parse()` SHALL decode both v1 and v2 payloads and safely return `null` on malformed or truncated JSON without throwing unhandled exceptions.

### REQ-EXP-014: Reactive Strava Segment Synchronization Progress Indicator & Transient State Decoupling [Verified]
- **Tests**: `TST-EXP-011`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SegmentsRepository.kt`, `StravaSettingsDialog.kt`, `strings.xml` (all 9 locales) (`StateFlow`)
- **Rationale**: Decouple transient `"now"` sync progress text from `SharedPreferences` (`ATT-1219`).
- **Description**:
  - **REQ-EXP-014.1** (*Reactive Segment Sync Indicator*): `SegmentsRepository` SHALL expose an in-memory `isSyncing` observable stream that becomes `true` during `syncStarredSegments` and resets to `false` in `finally` on completion or error.
  - **REQ-EXP-014.2** (*Per-Sport Refresh Cleanup*): `syncStarredSegmentsWorker` SHALL clear `_refreshingSports` inside `try ... finally` even when network or JSON exceptions occur.
  - **REQ-EXP-014.3** (*SharedPreferences Timestamp Isolation*): `SharedPreferences` (`SP_LAST_UPDATE_TIME_OF_STRAVA_SEGMENTS`) SHALL persist only formatted historical completion timestamps without storing transient `"now"` / `"jetzt"` strings.
  - **REQ-EXP-014.4** (*Debounced Sync Card & 9-Locale `"now"` Label*): `StravaSettingsDialog` SHALL render localized `@string/lastUpdateOfSegmentsNow` (across all 9 locales) and ignore duplicate taps while `isSyncing` is `true`.

### REQ-EXP-015: Reactive Strava Route Synchronization Progress Indicator & Transient State Decoupling [Verified]
- **Tests**: `TST-EXP-012`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RoutesRepository.kt`, `StravaSettingsDialog.kt`, `strings.xml` (all 9 locales) (`StateFlow`)
- **Rationale**: Decouple transient route sync status from `SharedPreferences` (`ATT-1230`).
- **Description**:
  - **REQ-EXP-015.1** (*Reactive Route Sync Indicator*): `RoutesRepository` SHALL expose an in-memory `isSyncing` observable stream that becomes `true` during `syncRoutesFromStrava` under `syncMutex` and resets to `false` in `finally`.
  - **REQ-EXP-015.2** (*SharedPreferences Timestamp Isolation*): `SharedPreferences` (`SP_LAST_UPDATE_TIME_OF_STRAVA_ROUTES`) SHALL persist only formatted completion timestamps without storing transient `"now"` / `"jetzt"` strings.
  - **REQ-EXP-015.3** (*Debounced Sync Card & 9-Locale `"now"` Label*): `StravaSettingsDialog` SHALL render localized `@string/lastUpdateOfRoutesNow` (across all 9 locales) and ignore duplicate taps while `isSyncing` is `true`.

### REQ-EXP-016: Reactive Strava Equipment Synchronization Progress Indicator & Transient State Decoupling [Verified]
- **Tests**: `TST-EXP-013`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EquipmentRepository.kt`, `StravaEquipmentSynchronizeThread.java`, `StravaSettingsDialog.kt`, `strings.xml` (all 9 locales) (`StateFlow`)
- **Rationale**: Decouple transient equipment sync status from `SharedPreferences` (`ATT-1231`).
- **Description**:
  - **REQ-EXP-016.1** (*Reactive Equipment Sync Indicator*): `EquipmentRepository` SHALL expose an in-memory `isSyncing` observable stream that transitions to `true` during `StravaEquipmentSynchronizeThread` execution and resets to `false` in `finally`.
  - **REQ-EXP-016.2** (*UI Sync Debounce Guard*): `StravaSettingsDialog` SHALL ignore taps on "Update Strava Equipment" while `EquipmentRepository` reports active syncing.
  - **REQ-EXP-016.3** (*Worker Sync Debounce Guard*): `StravaEquipmentSynchronizeThread.run()` SHALL exit early if `EquipmentRepository` already reports active syncing.
  - **REQ-EXP-016.4** (*SharedPreferences Timestamp Isolation*): `SharedPreferences` (`SP_LAST_UPDATE_TIME_OF_STRAVA_EQUIPMENT`) SHALL persist only formatted completion timestamps without storing transient `"now"` / `"jetzt"` strings.
  - **REQ-EXP-016.5** (*9-Locale `"now"` Label Parity*): `StravaSettingsDialog` SHALL render localized `@string/lastUpdateOfEquipmentNow` across all 9 supported application locales while syncing.

### REQ-EXP-017: Non-Blocking Strava Equipment Background Synchronization & Modal Dialog Elimination [Verified]
- **Tests**: `TST-EXP-014`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaEquipmentSynchronizeThread.java`, `StravaSettingsDialog.kt`, `EquipmentRepository.kt`, `strings.xml` (all 9 locales)
- **Rationale**: Run Strava equipment synchronization strictly in the background without deprecated modal `ProgressDialog` windows (`ATT-1242`).
- **Description**:
  - **REQ-EXP-017.1** (*Dialog-Free Background Worker*): `StravaEquipmentSynchronizeThread` SHALL accept a generic `Context` without requiring an `Activity` token, omitting modal progress dialogs and main-thread progress updates.
  - **REQ-EXP-017.2** (*Completion Broadcast & Timestamp Persistence*): Upon completion, `StravaEquipmentSynchronizeThread` SHALL update `lastUpdateTimeOfStravaEquipment` and broadcast `SYNCHRONIZE_EQUIPMENT_STRAVA_FINISHED` scoped to the app package.
  - **REQ-EXP-017.3** (*Non-Blocking Compose Launch*): Tapping "Update Strava Equipment" in `StravaSettingsDialog` while idle SHALL start `StravaEquipmentSynchronizeThread` asynchronously without blocking Compose interactions.

### REQ-EXP-021: Strava Upload Transient Error Resilient Retry, Polling Fault Tolerance & Pre-Upload Duplicate False-Start Protection [Verified]
- **Tests**: `TST-EXP-018`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `StravaUploader.kt`, `StravaApiHttpSupport.kt`, `StravaUploadDbHelper.java`, `StravaHelper.kt`
- **Rationale**: Harden Strava upload HTTP status classification, polling resilience, duplicate false-start filtering, and SQL query safety (`ATT-4012`).
- **Description**:
  - **REQ-EXP-021.1** (*HTTP Error Retry Classification*): `StravaUploader.uploadToStrava()` SHALL classify HTTP `429` (logging `X-RateLimit-*` headers) and `5xx` responses as retryable (`ExportResult(false, true, ...)`) and `4xx` client errors (`400`, `403`, `404`, `422`) as non-retryable, refreshing once on `401`.
  - **REQ-EXP-021.2** (*Polling Transient Fault Tolerance*): During status polling (`getStravaUploadStatus`), a single transient null or network error SHALL NOT abort the loop prior to exhausting `MAX_REQUESTS`, returning retryable timeout only if `MAX_REQUESTS` expires without terminal status.
  - **REQ-EXP-021.3** (*Pre-Upload Duplicate Timestamp, Sport & Duration Guards*): `findExistingStravaActivity` SHALL skip candidates with unparseable `start_date`, require compatible `BSportType` (when known), and reject candidates whose `elapsed_time` diverges by more than $\pm 25\%$ (or $\pm 900\text{ s}$) when `TIME_TOTAL > 0`.
  - **REQ-EXP-021.4** (*Null-Safe Response Reads*): `StravaUploader` SHALL read HTTP response bodies null-safely without unsafe non-null assertions.
  - **REQ-EXP-021.5** (*Parameterized SQL & Atomic Upsert*): `StravaUploadDbHelper` SHALL use parameterized `IN (?, ...)` bind arguments in `getStravaActivityDataForWorkouts` and atomic `CONFLICT_REPLACE` upserts in `updateOrInsert`.

### REQ-EXT-001: "Powered by Strava" branding on all Strava data [Implemented]
- **Tests**: `TST-REG-002`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PoweredByStrava.kt`, `StravaActivitySection.kt`, `SegmentList.kt`, `SegmentDetails.kt`, `RouteSummaryHeader.kt`
- **Rationale**: Comply with Strava API brand attribution guidelines across all screens showing Strava data.
- **Description**: `PoweredByStrava` SHALL render official `"Powered by Strava"` attribution graphics on UI screens displaying Strava-sourced activities, segments, or routes.

### REQ-EXT-002: Official Strava Assets [Implemented]
- **Tests**: `TST-REG-002`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ConnectWithStravaButton.kt`, `StravaConnectionHeader.kt`, `SegmentList.kt`
- **Rationale**: Comply with Strava brand guidelines for authentication triggers.
- **Description**: `ConnectWithStravaButton` SHALL render official Strava `"Connect with Strava"` button graphics on Strava authentication surfaces.

### REQ-EXT-003: Display logo contextually within lists/headers [Implemented]
- **Tests**: `TST-REG-002`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SegmentList.kt`, `RouteSummaryHeader.kt`, `PoweredByStrava.kt`
- **Rationale**: Maintain Strava brand compliance without cluttering workout and segment lists.
- **Description**: `SegmentList` and `RouteSummaryHeader` SHALL display the compact `PoweredByStrava` attribution contextually inside section headers and list cards.

### REQ-EXT-004: Integrated Strava Authorization [Verified]
- **Tests**: `TST-EXT-001`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaHelper.kt`, `StravaOAuthCallbackActivity.kt`, `StravaSettingsDialog.kt`
- **Rationale**: Provide in-app Strava OAuth authorization without switching away into an uncontrolled standalone browser flow.
- **Description**: `StravaHelper` SHALL launch Strava OAuth authorization via Chrome Custom Tabs and complete redirect handling through `StravaOAuthCallbackActivity`.

### REQ-EXT-005: Reactive OAuth Feedback [Verified]
- **Tests**: `TST-EXT-002`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaOAuthCallbackActivity.kt`, `StravaAuthRepository.kt`, `StravaSettingsDialog.kt`
- **Rationale**: Provide immediate loading, success, and error feedback during Strava OAuth token exchange.
- **Description**: `StravaAuthRepository` and `StravaSettingsDialog` SHALL publish and render reactive `StravaAuthState` transitions (`Loading`, `Success`, `Error`) throughout OAuth callback token exchange.

### REQ-EXT-006: Strava Profile Scope & Equipment Synchronization Integrity [Verified]
- **Tests**: `TST-EXT-003`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaHelper.kt`, `StravaEquipmentSynchronizeThread.java`, `EquipmentViewModel.kt`, `EquipmentTabsScreen.kt`, `EquipmentRepository.kt`
- **Rationale**: Ensure athlete bikes and shoes are readable from `/api/v3/athlete` and synced without creating duplicate unlinked rows.
- **Description**:
  - **REQ-EXT-006.1** (*Profile Read Scope Request*): `StravaHelper` SHALL request `profile:read_all` alongside `read`, `read_all`, `activity:read_all`, and `activity:write` during Strava OAuth authorization.
  - **REQ-EXT-006.2** (*Authenticated Bike/Shoe Extraction & Dedup*): `StravaEquipmentSynchronizeThread` SHALL verify a valid access token, import `bikes` and `shoes` into `EquipmentDbHelper` without duplicating existing unlinked equipment sharing the same name, and log a warning if gear arrays are absent.
  - **REQ-EXT-006.3** (*Equipment List Sync Refresh*): Upon `StravaEquipmentSynchronizeThread` emitting `SYNCHRONIZE_EQUIPMENT_STRAVA_FINISHED`, `EquipmentViewModel` and `EquipmentRepository` SHALL reload `EquipmentTabsScreen` cleanly upon Strava sync completion.

### REQ-EXT-007: Automated & On-Demand Strava Route Synchronization [Verified]
- **Tests**: `TST-EXT-004`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaSettingsDialog.kt`, `RoutesRepository.kt`, `TrainingApplication.java`
- **Rationale**: Import Strava athlete routes and high-resolution streams on authorization and on demand without disturbing local routes.
- **Description**:
  - **REQ-EXT-007.1** (*Post-Auth & On-Demand Trigger*): The system SHALL trigger Strava route synchronization automatically upon `StravaAuthState.Success` and on demand from `StravaSettingsDialog` while displaying the last-sync timestamp.
  - **REQ-EXT-007.2** (*Stream Persistence & Clustering Seed*): `RoutesRepository` SHALL fetch high-resolution route streams (with polyline decoding fallback), persist `RouteSource.STRAVA` routes and bounds in `RoutesDatabaseManager`, update the sync timestamp, and seed routes into `WorkoutClusterEngine` while preserving non-Strava routes.

### REQ-EXT-008: Automated Community Upload for Imported Workouts [Verified]
- **Tests**: `TST-EXT-005`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `ExportManager.java`, `BackupRestoreViewModel.kt`
- **Rationale**: Allow imported workouts to queue background Strava uploads without blocking local database insertion or recalculation.
- **Description**: When Strava upload is requested for an imported workout, `LegacyImportEngine` SHALL set `UPLOAD_TO_STRAVA` (`1` when requested, `-1` default) and enqueue an asynchronous community upload via `ExportManager` without blocking local parsing or stats calculation on network execution.

### REQ-EXT-009: Strava Data Deletion on Token Invalidation, Deauthorization & Reauthorization Integrity [Verified]
- **Tests**: `TST-EXT-006`, `TST-SEC-038`
- **System Requirement(s)**: `SYSREQ-DEX-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StravaAuthRepository.kt`, `StravaAuthViewModel.kt`, `StravaSettingsDialog.kt`, `StravaDeauthorizationThread.java`, `StravaDataPurgeManager.kt`, `StravaHelper.kt`, `TrainingApplication.java`, `StravaUploadDbHelper.java`, `SegmentsDatabaseManager.java`, `SegmentsRepository.kt`, `RoutesDatabaseManager.kt`, `RoutesRepository.kt`, `EquipmentDbHelper.java`
- **Rationale**: Comply with Strava API Policy Section 7.4 deletion obligations on deauthorization or token revocation while preserving native athlete workouts and hardware sensor links (`ATT-1078`).
- **Description**:
  - **REQ-EXT-009.1** (*Comprehensive Strava Data Purge*): Upon explicit disconnect or unrecoverable refresh revocation, `StravaDataPurgeManager` SHALL clear Strava OAuth tokens/toggles, delete `StravaUpload.db` activity details, delete starred Strava segments, delete `RouteSource.STRAVA` routes, unlink `StravaId`/`StravaName` in `Equipment.db`, cancel Strava sync workers, and update UI to disconnected.
  - **REQ-EXT-009.2** (*Best-Effort Remote Deauthorization*): User-initiated disconnect SHALL issue `/oauth/deauthorize` via `OkHttpClient` and still execute local data purging even if the network request fails.
  - **REQ-EXT-009.3** (*Serialized Idempotent Reauthorization*): Upon subsequent reauthorization, `StravaEquipmentSynchronizeThread` SHALL match unlinked equipment by name without duplicating rows while `RoutesRepository` and `SegmentsRepository` serialize concurrent syncs (`Mutex`) and idempotently deduplicate Strava records.
  - **REQ-EXT-009.4** (*9-Locale Disconnect Confirmation Dialog*): Initiating disconnect in `StravaSettingsDialog` SHALL present a 9-locale modal confirmation dialog before executing deauthorization and purge.
  - **REQ-EXT-009.5** (*Native Athlete Data Preservation*): Native workouts (`WorkoutSummaries`, `WorkoutSamples`, `Laps`), local non-Strava routes, hardware sensor pairings, and custom sport types SHALL remain untouched during Strava purge.

### REQ-EXT-010: Strava Route & Segment 7-Day TTL Cache Retention, Orphan Pruning & Route Preservation [Verified]
- **Tests**: `TST-EXT-007`
- **System Requirement(s)**: `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RoutesDatabaseManager.kt`, `RoutesRepository.kt`, `SegmentsDatabaseManager.java`, `SegmentsRepository.kt`, `StravaRoutesSyncWorker.kt`, `StravaSegmentsSyncWorker.kt`
- **Rationale**: Comply with Strava API Agreement Section 6.2 7-day cache retention limit while offering athlete-owned local route duplication.
- **Description**:
  - **REQ-EXT-010.1** (*7-Day Sync Timestamping*): `Routes.db` and `Segments.db` (`Schema v8`) SHALL maintain `synced_at` timestamps updated to `System.currentTimeMillis()` whenever Strava routes or starred segments are synced.
  - **REQ-EXT-010.2** (*Automated 7-Day TTL Eviction*): `RoutesRepository` and `SegmentsRepository` SHALL evict Strava records where `currentTimeMillis() - synced_at > 604_800_000 ms` (cascade-deleting segment streams) on init, during background workers, and on demand.
  - **REQ-EXT-010.3** (*Remote Orphan & Tombstone Pruning*): During Strava sync, local `RouteSource.STRAVA` routes and starred segments absent from the active remote API response SHALL be pruned.
  - **REQ-EXT-010.4** (*Save as Local Route Duplication*): Athletes SHALL be able to duplicate a Strava route as an athlete-owned `RouteSource.LOCAL_GPX` copy with Strava IDs cleared so it is exempt from TTL eviction and orphan pruning, without altering native workouts or clusters.

### REQ-EXT-011: Resilient Strava Token Refresh Concurrency, Expiry Margin, Precise Revocation Discrimination & Safe Header Construction [Verified]
- **Tests**: `TST-EXT-008`
- **System Requirement(s)**: `SYSREQ-DEX-006`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `StravaHelper.kt`, `StravaUploader.kt`
- **Rationale**: Prevent accidental Strava data wipes on application-config HTTP 400 errors, serialize concurrent token refreshes, and eliminate `"Authorization: Bearer null"` requests (`ATT-3996`).
- **Description**:
  - **REQ-EXT-011.1** (*Precise Refresh-Token Revocation Discrimination*): `StravaHelper.getRefreshedAccessToken()` SHALL invoke `StravaDataPurgeManager.purgeAllStravaData()` strictly when structured JSON error parsing confirms refresh-token revocation (`"invalid_grant"` without client-credential mismatch, or `RefreshToken` error entry), never on `client_id`/`client_secret`/`Application` configuration errors.
  - **REQ-EXT-011.2** (*Thread-Safe Double-Checked Token Refresh*): `StravaHelper.getRefreshedAccessToken()` SHALL serialize concurrent refresh callers under a lock and return the freshly updated token without duplicate HTTP requests when another thread already refreshed it.
  - **REQ-EXT-011.3** (*300-Second Preemptive Expiry Margin*): `StravaHelper` SHALL refresh the cached access token whenever remaining validity is $\le 300\text{ s}$.
  - **REQ-EXT-011.4** (*Shared HTTP Client Reuse*): `StravaHelper` SHALL reuse a singleton `OkHttpClient` configured with 15-second connect and read timeouts.
  - **REQ-EXT-011.5** (*Null-Safe Authorization Guard*): `StravaUploader` SHALL skip HTTP requests and return `null` whenever `getRefreshedAccessToken()` is null or blank, preventing `"Authorization: Bearer null"` headers.

### REQ-EXT-012: Strava OAuth 2.0 State Parameter CSRF Protection, Structured Repository Scope Exchange, Application ID Scheme Callback Scoping, and Legacy Callback Deletion [Verified]
- **Tests**: `TST-EXT-009`, `TST-EXT-012`
- **System Requirement(s)**: `SYSREQ-DEX-006`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `AndroidManifest.xml`, `StravaHelper.kt`, `StravaOAuthCallbackActivity.kt`, `StravaOAuthStateManager.kt`, `StravaAuthRepository.kt` (`Dispatchers.IO`)
- **Rationale**: Protect Strava OAuth against Login CSRF, scope callback schemes by `applicationId` to prevent release/debug chooser collisions, and use structured `StravaAuthRepository` coroutines (`ATT-4022`, `ATT-4668`, `ATT-4706`).
- **Description**:
  - **REQ-EXT-012.1** (*Cryptographic State & 10-Minute Expiry*): `StravaOAuthStateManager` SHALL generate a 128-bit `SecureRandom` 32-char hex `state` token with a 600,000 ms TTL, persist it, and attach it to the Strava authorization URL.
  - **REQ-EXT-012.2** (*Constant-Time Single-Use State Validation*): `StravaOAuthStateManager.validateAndConsumeState()` SHALL validate presence, TTL, and constant-time equality (`MessageDigest.isEqual`) while clearing stored state so `StravaOAuthCallbackActivity` rejects invalid callbacks without exchanging the authorization code.
  - **REQ-EXT-012.3** (*OAuth Callback Error Handling*): When the redirect URI carries an `error` parameter, `StravaOAuthCallbackActivity` SHALL clear stored state, emit `StravaAuthState.Error`, and finish cleanly.
  - **REQ-EXT-012.4** (*Structured Repository Scope Exchange*): `StravaAuthRepository.exchangeCodeForTokenAsync()` SHALL execute token exchange within its internal supervised background scope without unstructured background leaks.
  - **REQ-EXT-012.5** (*Single Modern OAuth Callback Invariant*): Strava OAuth callback handling SHALL execute exclusively through `StravaOAuthCallbackActivity` with legacy unverified callback classes remaining deleted (`ATT-4706`).
  - **REQ-EXT-012.6** (*Application-ID Scoped URI Scheme*): `StravaHelper.getRedirectUri()`, `AndroidManifest.xml`, and `StravaOAuthCallbackActivity` SHALL scope the OAuth callback URI scheme to `strava.${applicationId}://rainerblind.github.io` so co-installed release and debug variants route unambiguously without system app-chooser dialogs.

---

## 5. Google Drive Cloud Integration & Directory Organization
*Native Google Play Services Sign-In (`drive.file`), OAuth token refresh, concurrent folder-hierarchy caching, format-scoped subdirectories, query escaping, and atomic download staging.*

### REQ-DAT-020: Google Drive Integration for Automated Workout Export and Database Backup [Verified]
- **Tests**: `TST-DAT-015`, `TST-UI-395`
- **System Requirement(s)**: `SYSREQ-DEX-004`, `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `GoogleDriveClient.kt`, `GoogleDriveUploader.kt`, `GoogleDriveBackupManager.kt`, `GoogleDriveSettingsDialog.kt`, `GoogleDriveAuthManager.kt`, `ExportManager.java`, `BackupWorker.kt`, `BackupRestoreViewModel.kt` (`Dispatchers.IO`)
- **Rationale**: Integrate Google Drive cloud storage for automated workout export and `.attbackup` database backups using least-privilege `drive.file` scope (`ATT-1306`).
- **Description**:
  - **REQ-DAT-020.1** (*Native Sign-In & Least-Privilege Scope*): `GoogleDriveAuthManager` SHALL authenticate via Google Play Services Sign-In requesting strictly the `https://www.googleapis.com/auth/drive.file` scope and acquire verified OAuth2 Bearer tokens off the main thread without manual credential input fallbacks.
  - **REQ-DAT-020.2** (*Verified Connection & Full Disconnect Cleanup*): Google Drive SHALL transition to connected (`uploadToGoogleDrive = true`) only once a verified token and email are obtained, while disconnecting signs out, revokes access, clears cached tokens, and purges stored credentials (returning `null` safely when unlinked).
  - **REQ-DAT-020.3** (*Idempotent Folder Hierarchy*): `GoogleDriveClient` SHALL idempotently resolve or create `aTrainingTracker/` and its subfolders (`Workouts/`, `Backups/`, and format subdirectories).
  - **REQ-DAT-020.4** (*Automated Workout Export & Wi-Fi Gating*): `GoogleDriveUploader` (`ExportType.GOOGLE_DRIVE`) SHALL support `CSV`, `GC`, `GPX`, `TCX`, and `FIT`, enqueued on workout finalization with `NetworkType.UNMETERED` when `googleDriveOnlyWifi == true`.
  - **REQ-DAT-020.5** (*Automated & Manual Backup/Restore*): `GoogleDriveBackupManager`, `BackupWorker`, and `BackupRestoreViewModel` SHALL upload `aTrainingTracker_backup.attbackup` to `aTrainingTracker/Backups/` and restore it via `MigrationEngine.performFullRestore()` independently of Dropbox.
  - **REQ-DAT-020.6** (*Connection-Gated Settings Sheet & Localized Diagnostics*): `GoogleDriveSettingsDialog` SHALL hide or disable sync toggles when disconnected, display a localized error message across all 9 locales on sign-in failure (including dedicated `DEVELOPER_ERROR` status 10 guidance), and wire `R.id.drawer_google_drive` to `SettingsBottomSheetType.GOOGLE_DRIVE`.

### REQ-DAT-022: Google Drive Background Token Refresh, 401 Re-Authentication, Folder Hierarchy Resolution Resilience & Concurrency Synchronization [Verified]
- **Tests**: `TST-DAT-017`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `GoogleDriveAuthManager.kt`, `GoogleDriveClient.kt`, `GoogleDriveUploader.kt`, `GoogleDriveBackupManager.kt`, `strings.xml` (all 9 locales) (`Dispatchers.IO`)
- **Rationale**: Ensure automatic OAuth token refresh on HTTP 401, duplicate-free concurrent folder creation across WorkManager workers, and localized failure guidance (`ATT-2631`).
- **Description**:
  - **REQ-DAT-022.1** (*Synchronous & Suspending Token Renewal*): `GoogleDriveAuthManager.refreshTokenSync()` (and suspending `refreshToken()`) SHALL clear expired Play Services tokens, fetch a fresh Bearer token, and persist it via `TrainingApplication.storeGoogleDriveCredential()`.
  - **REQ-DAT-022.2** (*Automatic 401 Retry & Failure Diagnostics*): `GoogleDriveClient` SHALL invoke `tokenRefresher` upon HTTP 401, retry the request once with the refreshed token, and record `lastHttpCode` and `lastErrorMessage`.
  - **REQ-DAT-022.3** (*Concurrent Folder Creation Serialization*): `GoogleDriveClient.ensureFolderHierarchy()` SHALL synchronize folder resolution and reuse cached/first-discovered folder IDs across parallel workers to prevent duplicate Drive folders.
  - **REQ-DAT-022.4** (*Canonical Root & Child Folder Payloads*): `GoogleDriveClient.createFolder()` SHALL omit `parents` when `parentId` is `"root"` or blank and pass `parents: [parentId]` for nested folders.
  - **REQ-DAT-022.5** (*Backup Token Refresher Wiring*): `GoogleDriveBackupManager` and `GoogleDriveUploader` SHALL supply `tokenRefresher` to `GoogleDriveClient` so both backup and workout uploads renew expired tokens automatically.
  - **REQ-DAT-022.6** (*9-Locale Actionable Drive Error Messages*): `GoogleDriveUploader` SHALL emit 9-locale localized messages for expired auth (`google_drive_error_auth_expired`), disabled API HTTP 403 (`google_drive_error_api_disabled`), and folder hierarchy failures (`google_drive_error_folder_hierarchy`).

### REQ-DAT-024: Google Drive Format-Specific Directory Organization for Workout Exports and Imports (FIT, TCX, GPX, CSV, GC) [Verified]
- **Tests**: `TST-DAT-019`
- **System Requirement(s)**: `SYSREQ-DEX-004`, `SYSREQ-DEX-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `GoogleDriveUploader.kt`, `LegacyImportEngine.kt`
- **Rationale**: Align Google Drive workout folders (`FIT/`, `TCX/`, `GPX/`, `CSV/`, `GC/`) with Dropbox while preserving fallback discovery of legacy `Workouts/` (`ATT-3168`).
- **Description**:
  - **REQ-DAT-024.1** (*Format-Specific Upload Subdirectories*): `GoogleDriveUploader.doExport()` SHALL upload workouts to `["aTrainingTracker", exportInfo.fileFormat.dirName]` (falling back to `"Workouts"` if blank).
  - **REQ-DAT-024.2** (*Format-Scoped & Legacy Fallback Discovery*): `LegacyImportEngine.bulkRecoverFromGoogleDrive()` SHALL prioritize format-specific folders (`FIT`, `TCX`, `GPX`) followed by legacy `Workouts/` and root `aTrainingTracker/`.
  - **REQ-DAT-024.3** (*Cross-Directory Deduplication*): Discovered entries across format-specific and legacy Google Drive folders SHALL be deduplicated by normalized base filename per `REQ-MIG-031`, while keeping backups isolated in `aTrainingTracker/Backups/`.

### REQ-DAT-030: Google Drive Query Escaping, Encapsulated Account Cache, Atomic Download Staging & Transparent Scan Results [Verified]
- **Tests**: `TST-DAT-025`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `GoogleDriveClient.kt`, `GoogleDriveQueryBuilder.kt`, `GoogleDriveFolderCache.kt`, `GoogleDriveUploader.kt`, `GoogleDriveBackupManager.kt`, `LegacyImportEngine.kt`
- **Rationale**: Harden Google Drive query escaping, account-isolated folder caching, 404 self-healing, atomic download staging, and scan completeness reporting (`ATT-4014`).
- **Description**:
  - **REQ-DAT-030.1** (*Escaped Drive API Queries*): `GoogleDriveQueryBuilder` SHALL escape backslashes and single quotes for all `GoogleDriveClient` folder, file, and children search queries.
  - **REQ-DAT-030.2** (*Account-Scoped Encapsulated Folder Cache*): `GoogleDriveFolderCache` SHALL isolate cached folder IDs per account email (or token fingerprint in test harnesses) with thread-safe `evictFolder` and `invalidateHierarchy` operations.
  - **REQ-DAT-030.3** (*Single-Retry 404 Folder Recreation*): Upon HTTP 404 during upload, `GoogleDriveUploader` and `GoogleDriveBackupManager` SHALL evict the stale folder ID, recreate the hierarchy, and retry once (`maxAttempts = 1`).
  - **REQ-DAT-030.4** (*Atomic Download Staging & 24h Orphan Cleanup*): `GoogleDriveClient.downloadFileById()` SHALL stream into a co-located `.part_*` file, flush via `fd.sync()`, verify `contentLength`, atomically move to `destinationFile`, delete partial files in `finally`, and prune bounded orphaned `.part_*` files older than 24 h.
  - **REQ-DAT-030.5** (*Transparent Recursive Scan Result*): `GoogleDriveClient.listFilesRecursivelyResult()` SHALL surface `isComplete` and `error` alongside accumulated entries so `LegacyImportEngine` logs and reports incomplete scans.

---

## 6. Backup, Restore, OAuth Credential Isolation & Migration Security
*`.attbackup` creation, atomic local/cloud backup scheduling, zip-slip/symlink/rollback restore defense, OAuth credential isolation, SQLite ATTACH import atomicity, schema upgrade hardening, and Robolectric SQLite migration testing.*

### REQ-MIG-001: State Bundling [Verified]
- **Tests**: `TST-MIG-001`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BackupManager.kt`
- **Rationale**: Bundle all internal SQLite databases and preferences into a single portable `.attbackup` archive.
- **Description**: `BackupManager` SHALL package internal SQLite databases, shared preferences, and DataStore files into a portable `.attbackup` zip archive.

### REQ-MIG-002: Multi-Destination Backup [Verified]
- **Tests**: `TST-MIG-001`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BackupManager.kt`, `DropboxBackupManager.kt`, `GoogleDriveBackupManager.kt`, `BackupRestoreViewModel.kt`
- **Rationale**: Support both local Storage Access Framework export and cloud backup upload.
- **Description**: The backup subsystem SHALL support saving `.attbackup` archives locally via Android Storage Access Framework and uploading them to connected cloud providers (Dropbox and Google Drive).

### REQ-MIG-003: Regular Cloud Backups [Verified]
- **Tests**: `TST-MIG-003`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BackupWorker.kt`
- **Rationale**: Automate periodic disaster-recovery backups to configured cloud accounts.
- **Description**: `BackupWorker` SHALL execute scheduled periodic `.attbackup` creation and upload to enabled cloud providers.

### REQ-MIG-004: Full Migration Mode [Verified]
- **Tests**: `TST-MIG-001`, `TST-MIG-037`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MigrationEngine.kt`
- **Rationale**: Replace local state completely from a `.attbackup` archive with an application restart to ensure clean reinitialization.
- **Description**: `MigrationEngine.performFullRestore()` SHALL validate and replace local databases, preferences, and DataStore state from a `.attbackup` archive and trigger a clean application restart upon completion.

### REQ-MIG-006: State Lockdown [Verified]
- **Tests**: `TST-MIG-001`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `BackupRestoreViewModel.kt`
- **Rationale**: Prevent database corruption from concurrent tracking writes during backup or restore execution.
- **Description**: `ImportBackupTabsScreen` and `BackupRestoreViewModel` SHALL disable backup and restore execution while an active workout tracking session is running.

### REQ-MIG-007: Full Restore Confirmation [Verified]
- **Tests**: `TST-MIG-004`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `RestoreTabContent.kt`
- **Rationale**: Protect athletes against accidental destructive overwrite of local workout data.
- **Description**: `RestoreTabContent` SHALL require explicit user confirmation via modal alert dialog before executing a destructive full restore.

### REQ-MIG-008: Informative Dashboard Labels [Verified]
- **Tests**: `TST-MIG-005`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BackupTabContent.kt`, `RestoreTabContent.kt`
- **Rationale**: Clearly communicate the scope and impact of backup, merge, and destructive restore actions.
- **Description**: `BackupTabContent` and `RestoreTabContent` SHALL display clear localized labels and descriptive summaries distinguishing cloud backup, incremental merge, and destructive full restore actions.

### REQ-MIG-009: Default Backup Interval [Verified]
- **Tests**: `TST-MIG-006`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `prefs_dropbox.xml`, `BackupWorker.kt`
- **Rationale**: Maximize data safety for new installations via daily backup cadence by default.
- **Description**: `BackupWorker` and backup preferences SHALL default the automated backup interval to 1 day.

### REQ-MIG-010: Enable Backups by Default [Verified]
- **Tests**: `TST-MIG-007`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `prefs_dropbox.xml`, `BackupWorker.kt`
- **Rationale**: Ensure automated local/cloud rolling backups operate out of the box on new installations.
- **Description**: `BackupWorker` and backup preferences SHALL enable automated periodic backups by default (`true`) on fresh installations.

### REQ-MIG-011: Tabbed Import & Backup UI [Verified]
- **Tests**: `TST-MIG-008`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`
- **Rationale**: Present import, backup, and restore workflows inside a consistent three-tab horizontal pager interface.
- **Description**: `ImportBackupTabsScreen` SHALL organize data management into three horizontal-pager tabs (`Import`, `Backup`, `Restore`) titled `"Import & Backup"`.

### REQ-MIG-036: Automated Background Backup WorkManager Scheduling, Monotonic Timer Preservation, Conditional Network Constraints, Status Diagnostics, Unified Manual Cloud Backup, and Dynamic Automated Subtitles [Verified]
- **Tests**: `TST-MIG-033`, `TST-MIG-036`, `TST-DAT-031`, `TST-MIG-045`, `TST-MIG-037`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BackupWorker.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`, `BackupTabContent.kt`, `RestoreTabContent.kt`, `BackupManager.kt`, `values*/strings.xml`
- **Rationale**: Preserve monotonic backup timers across cold starts, guarantee bounded atomic local backups offline, dynamically adapt network constraints, and unify provider-aware backup/restore UI (`ATT-3472`, `ATT-4458`, `ATT-4518`, `ATT-4587`, `ATT-4664`).
- **Description**:
  - **REQ-MIG-036.1** (*Monotonic Periodic Scheduling & Preference Ordering*): `BackupWorker.schedule()` SHALL enqueue `automated_backup_work` using `ExistingPeriodicWorkPolicy.UPDATE` after `SharedPreferences` defaults (`automated_backups` default `true`) are initialized so cold starts never reset the periodic countdown.
  - **REQ-MIG-036.2** (*Atomic $O(1)$ Local Rolling Backup*): `BackupManager.createBackup()` SHALL clean stale `.tmp` files, stage in `cacheDir`, and atomically replace the single canonical `aTrainingTracker_backup.attbackup` under mutex and file lock (`Result.retry()` on contention).
  - **REQ-MIG-036.3** (*Conditional Network Constraints & Retry Policy*): `BackupWorker` SHALL require `UNMETERED` network only when cloud backup is enabled, `NOT_REQUIRED` for local-only backups, record `LOCAL_SUCCESS`/`SUCCESS`/`PARTIAL_SUCCESS` and per-target `last_backup_targets`, and retry only if all enabled cloud uploads fail.
  - **REQ-MIG-036.4** (*Localized Diagnostics & Direct Rolling Restore*): `BackupTabContent` SHALL render localized status colors and per-target badges alongside a direct confirmation-guarded restore action in `RestoreTabContent` for non-empty `filesDir/backups/aTrainingTracker_backup.attbackup`.
  - **REQ-MIG-036.5** (*Unified Provider-Aware Cloud Backup & Subtitles*): `BackupTabContent` and `BackupRestoreViewModel.uploadToCloud()` SHALL adapt manual upload button labels (with centered `\n` wrapping when both providers are connected), automated subtitles across 9 locales, and disconnected-provider guidance dialogs.
  - **REQ-MIG-036.6** (*Unified Restore Buttons, Icons & Disconnected Dialogs*): `RestoreTabContent` SHALL standardize all four restore button labels across 9 locales, use `Icons.Default.CloudDownload` for Dropbox, keep Google Drive restore visible in dimmed styling when disconnected, and display disconnected dialogs without launching destructive confirmation.

### REQ-DAT-031: Atomic Concurrent-Safe Database Backup Snapshots, Storage Verification, and Singleton Helper Lifecycle [Verified]
- **Tests**: `TST-DAT-026`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BackupManager.kt`, `DatabaseConnectionManager.kt`, `StravaUploadDbHelper.java`, `EquipmentDbHelper.java`, `ActiveDevicesDbHelper.java`
- **Rationale**: Guarantee consistent, non-torn database backup snapshots during active concurrent writes and eliminate unmanaged helper instances (`ATT-4011`).
- **Description**:
  - **REQ-DAT-031.1** (*1.5x Storage Pre-Verification*): Before snapshotting, `BackupManager.createBackup()` SHALL verify `filesDir.usableSpace >= 1.5 * totalDbAndWalBytes` and abort cleanly returning `null` with listener error if insufficient.
  - **REQ-DAT-031.2** (*API 30+ `VACUUM INTO` Snapshots*): On Android 11+, `BackupManager` SHALL snapshot each active database into staging using `VACUUM INTO` without blocking concurrent tracking or export writers.
  - **REQ-DAT-031.3** (*API 26–29 Synchronized WAL Checkpoint Fallback*): On Android 8.0–10, `BackupManager` SHALL acquire `DatabaseConnectionManager.databaseLock`, run `PRAGMA wal_checkpoint(FULL)` (up to 3 retries on `BUSY`), and copy database and non-empty `-wal` files.
  - **REQ-DAT-031.4** (*Thread-Safe Singleton Helpers*): `StravaUploadDbHelper`, `EquipmentDbHelper`, and `ActiveDevicesDbHelper` SHALL expose double-checked `getInstance(context)` bound to application context plus `@VisibleForTesting resetForTesting()`, replacing ad-hoc helper allocations.
  - **REQ-DAT-031.5** (*Integrity Verification & Staging Cleanup*): `BackupManager` SHALL verify each staged snapshot with `PRAGMA integrity_check`, package verified snapshots into `.attbackup` via atomic rename, and purge `temp_db_snapshot/` in `finally`.

### REQ-DAT-032: OAuth Credential Isolation, Android Auto Backup & Device Transfer Rules, and .attbackup Credential Exclusion Policy [Verified]
- **Tests**: `TST-DAT-027`, `TST-DAT-031`
- **System Requirement(s)**: `SYSREQ-DEX-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrainingApplication.java`, `AuthCredentialsStore.kt`, `ExportManager.java`, `BackupManager.kt`, `MigrationEngine.kt`, `BackupWorker.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`, `DropboxUploader.java`, `DropboxBackupManager.kt`, `MainActivityWithNavigation.kt`, `AndroidManifest.xml`, `file_paths.xml`, `full_backup_content.xml`, `data_extraction_rules.xml`
- **Rationale**: Isolate OAuth tokens and account emails out of `.attbackup` archives and Android Auto Backup while preserving seamless legacy migration and granular Dropbox sync controls (`ATT-4023`, `ATT-4459`, `ATT-4665`).
- **Description**:
  - **REQ-DAT-032.1** (*Isolated Credential Store & Legacy Key Migration*): `AuthCredentialsStore` (`PREFS_FILE_NAME`) SHALL store all Strava, Google Drive, and Dropbox tokens/emails in isolated auth-credential preferences, migrating canonical and legacy preference keys out of default preferences on startup.
  - **REQ-DAT-032.2** (*Auto Backup & Device Transfer Exclusions*): `data_extraction_rules.xml` and `full_backup_content.xml` SHALL exclude `AuthCredentialsStore` credential preference files from cloud backup and device transfers.
  - **REQ-DAT-032.3** (*`.attbackup` Export Exclusion*): `BackupManager` SHALL exclude `AuthCredentialsStore.PREFS_NAME` files and legacy credential keys from `.attbackup` archives.
  - **REQ-DAT-032.4** (*Restore Sanitization & Re-Auth Invariant*): `MigrationEngine` SHALL discard archived credential files and sanitize staged preferences so restored devices require clean re-authentication.
  - **REQ-DAT-032.5** (*Scoped FileProvider Paths*): Root `<cache-path path="." />` exposure and legacy custom file providers SHALL remain absent, limiting `file_paths.xml` strictly to `images/` and `backups/`.
  - **REQ-DAT-032.6** (*Credential-Gated Cloud Checks & Self-Healing*): `BackupWorker` and `MainActivityWithNavigation.checkPreferences()` SHALL require valid credentials alongside `uploadToDropbox` and reset orphaned `uploadToDropbox = true` flags when credentials are missing.
  - **REQ-DAT-032.7** (*Granular Dropbox Sync Preferences & Wi-Fi Constraints*): `TrainingApplication`, `ExportManager`, `BackupWorker`, `DropboxUploader`, and `DropboxBackupManager` SHALL honor `uploadWorkoutsToDropbox`, `uploadBackupToDropbox`, `uploadToDropboxOnlyOnWifi` (`UNMETERED` vs `CONNECTED`), and persist `dropboxLastSyncTimestamp` safely.

### REQ-MIG-040: Zip-Slip Path Traversal Protection, Symlink Rejection, Top-Level Whitelist & Bounded Stream Extraction in Backup Operations [Verified]
- **Tests**: `TST-MIG-037`, `TST-MIG-038`, `TST-MIG-044`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `SecureZipExtractor.kt`, `MigrationEngine.kt`, `ImportEngine.kt`, `LegacyImportEngine.kt`
- **Rationale**: Defend `.attbackup` restore/import and remote downloads against Zip Slip (CWE-22), symlink attacks, arbitrary file writes, and zip bombs (`ATT-3982`).
- **Description**:
  - **REQ-MIG-040.1** (*Canonical Path Boundary Validation*): `SecureZipExtractor` SHALL normalize every archive entry against destination directory boundaries and abort with `SecurityException` plus partial cleanup on any traversal outside target root.
  - **REQ-MIG-040.2** (*Symlink Prohibition*): Archive extraction SHALL reject symbolic link entries and symbolic link parent directories with `SecurityException`.
  - **REQ-MIG-040.3** (*Top-Level Archive Directory Whitelist*): `.attbackup` extraction SHALL accept only entries under `databases/`, `shared_prefs/`, or `datastore/`, rejecting all other paths with `SecurityException`.
  - **REQ-MIG-040.4** (*Bounded Counting Stream Zip-Bomb Defense*): Extraction SHALL enforce maximums of 10,000 entries, 512 MiB per entry, and 1 GiB total uncompressed bytes for workout `.zip` extraction (`.attbackup` archive ceilings refined by `REQ-MIG-072` to `4 GiB` / `8 GiB` dynamically bounded by usable storage headroom), aborting with `SecurityException` if exceeded.
  - **REQ-MIG-040.5** (*Remote Filename Sanitization*): `LegacyImportEngine` SHALL restrict downloaded Google Drive filenames to simple base names inside `workerDir`.
  - **REQ-MIG-040.6** (*Fail-Safe Staging Cleanup*): Restore and import operations SHALL delete temporary staging directories recursively on any security or I/O failure.

### REQ-MIG-041: Pre-Restore Backup Validation, Schema Version Bounds, Connection Teardown, and Atomic Rollback Snapshot [Verified]
- **Tests**: `TST-MIG-038`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `MigrationEngine.kt`, `SecureZipExtractor.kt`, `TrainingApplication.java`
- **Rationale**: Guarantee all-or-nothing atomicity and prevent `SQLiteDowngradeException` boot loops during full restore (`ATT-3989`).
- **Description**:
  - **REQ-MIG-041.1** (*Pre-Restore Structure Validation*): Before altering live directories, `MigrationEngine.performFullRestore()` SHALL unpack into staging and verify `databases/` exists and contains `WorkoutSummaries.db`.
  - **REQ-MIG-041.2** (*Integrity & Schema Version Bounds Check*): Every staged `.db` SHALL pass read-only `PRAGMA quick_check` (`"ok"`) and `PRAGMA user_version <= supportedVersion` before live files are touched.
  - **REQ-MIG-041.3** (*Connection Teardown & Atomic Rollback Snapshot*): `MigrationEngine` SHALL checkpoint and close singleton DB connections, move live `databases/`, `shared_prefs/`, and `datastore/` into `backup_rollback/`, and automatically restore `backup_rollback/` on any replacement error.
  - **REQ-MIG-041.4** (*Staging & Interrupted Rollback Cleanup*): Temporary `restore_temp` and `backup_rollback` folders SHALL be deleted on completion/error and purged by `SecureZipExtractor.purgeStaleStagingDirs` on `TrainingApplication.onCreate()`.

### REQ-MIG-043: Atomic Cross-Database Import via SQLite ATTACH, Dedicated Scoped Connection, Shared ReentrantLock, Non-Destructive Orphan Repair, insertOrThrow Enforcement & Cooperative Coroutine Responsiveness [Verified]
- **Tests**: `TST-MIG-040`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `ImportEngine.kt`, `LegacyImportEngine.kt`, `BackupManager.kt`, `DatabaseConnectionManager.kt`, `OrphanDataDiagnosticHelper.kt` (`ReentrantLock`)
- **Rationale**: Enforce cross-database ACID atomicity across summaries, laps, and samples without lock contention or silent `-1` orphan inserts (`ATT-3992`).
- **Description**:
  - **REQ-MIG-043.1** (*Dedicated Scoped ATTACH Transaction*): `ImportEngine` SHALL open a dedicated scoped connection (validated canonical paths for `ATTACH DATABASE` `lapsDb` and `samplesDb`), execute each workout's summary, related rows, laps, and sample table creation inside one transaction, and unconditionally `DETACH` and close in `finally`.
  - **REQ-MIG-043.2** (*Shared Import/Backup Concurrency Lock*): `ImportEngine`, `LegacyImportEngine`, and `BackupManager` SHALL serialize multi-database `ATTACH` and backup windows under a shared lock (`DatabaseConnectionManager.databaseLock`) to prevent `SQLiteDatabaseLockedException`.
  - **REQ-MIG-043.3** (*Non-Destructive Orphan Diagnostics*): Startup SHALL NOT drop unreferenced tables automatically; instead `OrphanDataDiagnosticHelper` scans and reports unreferenced sample tables or invalid `workout_id <= 0` rows and verifies backup presence before repair.
  - **REQ-MIG-043.4** (*Strict `insertOrThrow` & Positive ID Assertion*): `ImportEngine` and `LegacyImportEngine` SHALL use `insertOrThrow()` and assert `newId > 0`, preventing downstream copies with `workout_id = -1`.
  - **REQ-MIG-043.5** (*Whitelisted Schema Mapping & `NOT NULL` Defaults*): `copyRelatedRows` and `copyLaps` SHALL whitelist known target columns and supply safe `NOT NULL` defaults when missing from older archives.
  - **REQ-MIG-043.6** (*Transactional Staging & Cooperative Cancellation*): `LegacyImportEngine` SHALL validate `firstTime != null` before DB writes, create summary and sample tables transactionally, rethrow `CancellationException`, call `ensureActive()`, and replace blocking thread sleeps with suspending `delay()`.

### REQ-MIG-044: Non-Destructive SportType Schema Upgrade, Custom Sport Preservation, Post-v2 Data Healing Reconciliation, Placeholder Flagging & Strict Downgrade Guard [Verified]
- **Tests**: `TST-MIG-041`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SportTypeDatabaseManager.java`, `SportTypeReconciliationHelper.kt`, `SportTypeSelector.kt`, `SportTypesRepository.kt`
- **Rationale**: Preserve user-defined custom sport types across `SportType.db` upgrades and heal post-v2 orphaned IDs without primary key collisions (`ATT-3993`).
- **Description**:
  - **REQ-MIG-044.1** (*Non-Destructive Schema v3 Upgrade*): `SportTypeDbHelper.onUpgrade()` (`DB_VERSION = 3`) SHALL migrate `WALK` to `RUN`, add `is_placeholder INTEGER DEFAULT 0` idempotently, and preserve all custom sport types (`_id >= 6`) without dropping `SportTypes`.
  - **REQ-MIG-044.2** (*Orphan Sport ID Resurrection*): `SportTypeDatabaseManager.reconcileOrphanSportTypes()` SHALL scan `WorkoutSummaries`, `Equipment`, and `WorkoutClusters` for referenced IDs $> 5$ missing from `SportTypes` and insert flagged placeholder rows (`is_placeholder = 1`) at their original `_id`.
  - **REQ-MIG-044.3** (*Transactional `sqlite_sequence` Sync*): Placeholder resurrection SHALL atomically update `sqlite_sequence` inside the same transaction to `max(SportTypes._id, WorkoutSummaries.sportId, 5)` to prevent primary-key collisions.
  - **REQ-MIG-044.4** (*Picker Isolation & Settings Graduation*): Active workout sport pickers (`SportTypeSelector` / `SportTypesRepository`) SHALL hide `is_placeholder == 1` rows while workout history renders safely and editing/saving in Sport Types settings promotes `is_placeholder` to `0`.
  - **REQ-MIG-044.5** (*Strict Downgrade Rejection*): `SportTypeDbHelper.onDowngrade()` SHALL throw `SQLiteException` rather than dropping tables.

### REQ-MIG-045: Real SQLite In-Memory & Fixture Migration Testing Framework via Robolectric [Verified]
- **Tests**: `TST-MIG-042`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `app/build.gradle` (test harness suites under `app/src/test/java/.../database/`)
- **Rationale**: Exercise authentic SQLite DDL/DML/PRAGMA upgrade chains on JVM via Robolectric (`ATT-4005`, `ATT-9890`).
- **Description**:
  - **REQ-MIG-045.1** (*Robolectric SQLite Test Dependencies*): `app/build.gradle` SHALL include Robolectric and AndroidX Test dependencies under `testImplementation` while preserving `maxHeapSize = "1536m"` and prohibiting `returnDefaultValues = true`.
  - **REQ-MIG-045.2** (*Isolated Migration Test Harness*): Automated SQLite migration tests SHALL scaffold arbitrary older database schema versions, execute `onUpgrade`, and assert column metadata via `PRAGMA table_info` and row preservation.
  - **REQ-MIG-045.3** (*Core Helper Upgrade Suites*): Automated JVM Robolectric migration suites SHALL verify `WorkoutSummariesDbHelper`, `SportTypeDbHelper`, `EquipmentDbHelper`, `RoutesDbHelper`, and `TrackingViewsDbHelper` upgrade chains without requiring an emulator.

### REQ-MIG-046: Legacy SQLite Upgrade DDL Hardening, Synchronous onUpgrade Excision, and Idempotent Cross-Database Backfill Architecture [Verified]
- **Tests**: `TST-MIG-043`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `WorkoutClusterDatabaseManager.kt`, `DatabaseBackfillManager.kt`
- **Rationale**: Fix legacy `DEFAULT ???` upgrade syntax crashes, keep `onUpgrade` fast pure-DDL (`< 10 ms`), and run backfills idempotently in the background (`ATT-4009`).
- **Description**:
  - **REQ-MIG-046.1** (*Legacy DDL & Column Existence Hardening*): `WorkoutSummariesDbHelper` and `WorkoutClusterDbHelper` SHALL quote `DEFAULT '???'` in `oldVersion < 11`, inspect `sqlite_master` / `PRAGMA table_info` before querying legacy `"sport"` columns, and replace silent empty `catch` blocks with `addColumnIfNotExists`.
  - **REQ-MIG-046.2** (*Pure-DDL `onUpgrade` Execution*): `WorkoutSummariesDbHelper.onUpgrade` and `WorkoutClusterDbHelper.onUpgrade` SHALL execute strictly DDL operations without synchronous cross-database DML backfills so database open completes in $< 10\text{ ms}$.
  - **REQ-MIG-046.3** (*Idempotent Background Backfill & DAL Fallback*): `DatabaseBackfillManager` SHALL asynchronously populate unmigrated spatial bounds, extrema coordinates, streams, and cluster anchors (`IS NULL` / empty predicates), while Data Access queries degrade gracefully on demand during the backfill window.

---

## 7. Workout Import Pipelines (TCX, GPX, FIT), Deduplication & Cluster Resolution
*Streaming XML/binary parsers, sparse sensor tables, multi-dimensional deduplication, cluster auto-matching & user resolution, post-import navigation, and offline power metrics persistence.*

### REQ-MIG-005: Incremental Import [Verified]
- **Tests**: `TST-MIG-002`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportEngine.kt`, `LegacyImportEngine.kt`
- **Rationale**: Merge external backups and workout files into existing history without duplicating already recorded workouts.
- **Description**: `ImportEngine` and `LegacyImportEngine` SHALL merge backups and activity files into existing local databases while skipping duplicates keyed by `FILE_BASE_NAME`.

### REQ-MIG-012: Responsive Pre-Import Workout Cluster Tuning Bottom Sheet [Verified]
- **Tests**: `TST-MIG-009`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `ClusterTuningContent.kt`, `ClusterTuningSection.kt`, `ClusterInfoDialog.kt`, `BackupRestoreViewModel.kt`
- **Rationale**: Allow athletes to review and tune clustering tolerances before executing single or bulk workout imports.
- **Description**:
  - **REQ-MIG-012.1** (*Pre-Import Modal Bottom Sheet Layout*): Before single or bulk TCX/GPX/FIT import, the UI SHALL present a Material 3 `ModalBottomSheet` displaying title (`cluster_tuning_title`), Info icon button, explanatory guidance, scrollable `ClusterTuningContent`, and confirmation/dismissal actions.
  - **REQ-MIG-012.2** (*Info Dialog & Tolerance Persistence*): Tapping the Info button SHALL open `ClusterInfoDialog` without dismissing the tuning sheet, persisting user-selected tolerances to `SharedPreferences` upon confirmation.
  - **REQ-MIG-012.3** (*Import Trigger on Confirm*): Confirming the tuning sheet SHALL commence file importing with the persisted cluster tolerances.

### REQ-MIG-013: Idempotent Recovery [Verified]
- **Tests**: `TST-MIG-010`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`
- **Rationale**: Avoid re-prompting athletes to classify workouts that already exist or already have clusters assigned.
- **Description**: `LegacyImportEngine` SHALL suppress route-clustering prompts for workouts that already exist in the database or already have an assigned cluster.

### REQ-MIG-014: Queued User Interaction [Implemented]
- **Tests**: `TST-MIG-017`, `TST-PRO-004`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: Keep background cloud downloading and file parsing moving while the user resolves cluster-naming prompts.
- **Description**: `LegacyImportEngine` and `BackupRestoreViewModel` SHALL decouple cluster-naming interaction prompts from background import workers so subsequent files continue downloading and parsing concurrently while progress indicators remain visible.

### REQ-MIG-015: Efficient Legacy Recovery [Verified]
- **Tests**: `TST-MIG-011`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`
- **Rationale**: Save network bandwidth and import time by checking local existence prior to cloud file downloads.
- **Description**: `LegacyImportEngine` SHALL skip already imported workouts before downloading their files from remote cloud storage.

### REQ-MIG-016: Paginated & Recursive Cloud Recovery [Verified]
- **Tests**: `TST-MIG-012`, `TST-MIG-018`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`
- **Rationale**: Discover all workout files across nested and large paginated Dropbox folders.
- **Description**: `LegacyImportEngine` SHALL scan cloud folders recursively with pagination (`listFolderContinue()`), error recovery, and `FILE_BASE_NAME` deduplication regardless of folder size.

### REQ-MIG-017: Limited Interaction Queue & Backpressure [Verified]
- **Tests**: `TST-MIG-013`, `TST-MIG-017`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`
- **Rationale**: Bound memory and UI queue depth during large bulk imports with unresolved route prompts.
- **Description**: `LegacyImportEngine` SHALL bound concurrent pending UI cluster interactions to a maximum of 3 via semaphore (`interactionSemaphore(3)`), suspending further worker admissions until queued items are resolved.

### REQ-MIG-018: Sparse Data Import [Verified]
- **Tests**: `TST-MIG-014`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `WorkoutSamplesDatabaseManager.java`
- **Rationale**: Prevent misleading zero-filled sensor streams when imported files lack HR, cadence, or power telemetry.
- **Description**: `LegacyImportEngine` SHALL detect sensors actually present in each imported activity file and create sample columns and summary metrics only for observed sensors without zero-filling absent streams.

### REQ-MIG-019: Dropbox Wait Feedback [Verified]
- **Tests**: `TST-MIG-015`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`
- **Rationale**: Inform the athlete while waiting on remote Dropbox API scans or downloads.
- **Description**: `LegacyImportEngine` and `BackupRestoreViewModel` SHALL emit explicit status updates whenever the import pipeline is scanning Dropbox folders or downloading files.

### REQ-MIG-020: Positive Import Branding [Verified]
- **Tests**: `TST-MIG-016`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `strings.xml`
- **Rationale**: Present workout importing as a first-class device migration capability without negative "Legacy"/"Recovery" framing.
- **Description**: `ImportBackupTabsScreen` and `strings.xml` SHALL present workout importing using positive, feature-oriented wording without `"Legacy"` or `"Recovery"` qualifiers or redundant intro clutter.

### REQ-MIG-021: Informative Import Summary [Verified]
- **Tests**: `TST-MIG-018`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `BackupRestoreViewModel.kt`, `LegacyImportEngine.kt`, `strings.xml`
- **Rationale**: Give clear post-import accounting of imported, skipped, and scanned files.
- **Description**: Upon completing a bulk import, `BackupRestoreViewModel` SHALL display an accurately formatted summary reporting newly imported workouts, skipped existing workouts, and total scanned files.

### REQ-MIG-022: Preserve Original Filename During Import [Verified]
- **Tests**: `TST-MIG-019`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`
- **Rationale**: Maintain deterministic deduplication and file-identity correspondence with original source filenames.
- **Description**: `LegacyImportEngine` SHALL store the exact source filename (without extension) in `WorkoutSummaries.FILE_BASE_NAME` without altering it via temporary staging prefixes or worker counters.

### REQ-MIG-023: Unlinked Cloud Feature Deactivation [Verified]
- **Tests**: `TST-MIG-020`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `TrainingApplication.java`, `BackupRestoreViewModel.kt`, `DropboxUploader.java`
- **Rationale**: Visually indicate disabled cloud actions when unauthenticated and guard credential readers from null exceptions.
- **Description**:
  - **REQ-MIG-023.1** (*Muted Unlinked Cloud Controls*): When Dropbox is disconnected, `ImportBackupTabsScreen` SHALL render cloud import, backup, and restore controls in a muted style and display an informational disconnected dialog when tapped.
  - **REQ-MIG-023.2** (*Null-Safe Unlinked Credential Reads*): Credential queries and background jobs SHALL handle missing cloud credentials without throwing `NullPointerException`.

### REQ-MIG-024: High-Fidelity TCX Telemetry & Multi-Lap Structure Import [Verified]
- **Tests**: `TST-MIG-021`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `LapsDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`
- **Rationale**: Preserve Garmin TrackpointExtension speed/cadence, multi-lap boundaries, active duration, calories, and notes on TCX import.
- **Description**:
  - **REQ-MIG-024.1** (*TrackpointExtension Speed & Cadence*): `LegacyImportEngine` SHALL parse `<Speed>` and `<RunCadence>` from Garmin TrackpointExtension v2 elements into `SensorType.SPEED` and `SensorType.CADENCE`.
  - **REQ-MIG-024.2** (*Multi-Lap Preservation & Sample Tagging*): Each `<Lap>` element SHALL be persisted as a separate lap row in `LapsDatabaseManager` and tagged onto its trackpoint samples via `SensorType.LAP_NR`.
  - **REQ-MIG-024.3** (*Active Duration, Calories & Activity Notes*): `LegacyImportEngine` SHALL sum `<TotalTimeSeconds>` across laps for active duration, aggregate `<Calories>`, and persist activity `<Notes>`/`<Name>`.

### REQ-MIG-025: TCX Import Cluster Decision Integrity & Unclustered Workout Preservation [Verified]
- **Tests**: `TST-MIG-022`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `WorkoutClusterEngine.kt`, `WorkoutRepository.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: Respect athlete cluster choices (`Leave Unclustered`) and persist edited workout names during import resolution (`ATT-741`, `ATT-5560`).
- **Description**:
  - **REQ-MIG-025.1** (*Unclustered Sovereignty*): Selecting or dismissing `"Leave Unclustered"` in `ClusterNamingDialog` SHALL keep `WorkoutSummaries.CLUSTER_ID = -1L` and list the workout under the Unclustered tab without creating a fallback cluster.
  - **REQ-MIG-025.2** (*Prohibition of Fallback Re-Clustering*): `WorkoutClusterEngine.onWorkoutFinished()` and `WorkoutRepository.reloadWorkoutData()` SHALL NOT auto-generate or assign fallback clusters to workouts left unclustered (`clusterId == -1L`).
  - **REQ-MIG-025.3** (*Custom Workout Name Editing & Propagation*): `ClusterNamingDialog` SHALL allow editing `customWorkoutName` (with new-cluster name pre-filled via `stripHitCount`) and propagate `ClusterDecision(clusterId, newClusterName, customWorkoutName)` into `WorkoutSummaries.WORKOUT_NAME` whether clustered or left unclustered.

### REQ-MIG-026: TCX Import Reactive Period Aggregation, Direct Pipeline Notification & Self-Healing Period Sync [Verified]
- **Tests**: `TST-MIG-023`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `WorkoutRepository.kt`, `PeriodsRepository.kt`, `BackupRestoreViewModel.kt`
- **Rationale**: Ensure imported workouts appear immediately in Day/Week/Month/Year periods and remain coherent reactively (`ATT-8131`).
- **Description**:
  - **REQ-MIG-026.1** (*Direct Repository & Period Pipeline*): After `recalculateStats()`, `LegacyImportEngine` SHALL refresh `WorkoutRepository.reloadWorkoutData()` so `PeriodsRepository.groupedPeriods` aggregates Day, Week, Month, and Year periods reactively.
  - **REQ-MIG-026.2** (*Reactive Period Consistency*): `PeriodsRepository` SHALL derive Day, Week, Month, and Year summaries cleanly from finished workouts in `WorkoutRepository.allWorkouts` without stale SQLite cache drift.
  - **REQ-MIG-026.3** (*Post-Import Batch Refresh*): On import/recovery completion, `BackupRestoreViewModel` SHALL refresh `PeriodsRepository`, `WorkoutRepository`, and `WorkoutClusterRepository`.

### REQ-MIG-027: TCX Import Cluster Assignment, Multi-Sport Heuristics & In-Memory Cache Refresh [Verified]
- **Tests**: `TST-MIG-024`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `WorkoutClustersViewModel.kt`, `BackupRestoreViewModel.kt`
- **Rationale**: Avoid false cluster mismatches on imported workouts with unknown sport tags and refresh cluster caches reactively.
- **Description**:
  - **REQ-MIG-027.1** (*Unknown-Sport Candidate Inference*): When `bSportType == BSportType.UNKNOWN`, `LegacyImportEngine` SHALL infer candidate sport types via `EquipmentAndSportTypeDiscoveryManager.getCandidateBSportTypes()` (or `emptySet()`) rather than passing `UNKNOWN` alone.
  - **REQ-MIG-027.2** (*Workout Name Heuristic & Sport Persistence*): `LegacyImportEngine` SHALL pass extracted `workoutName` into `suggestCluster` (enabling the 50% name-match discount) and persist `WorkoutSummaries.B_SPORT` alongside `SPORT_ID`.
  - **REQ-MIG-027.3** (*Reactive Cluster Cache Refresh*): After assigning or creating a cluster on import, `WorkoutClusterRepository.refreshClusters()` SHALL be invoked so `WorkoutClustersViewModel` updates immediately.

### REQ-MIG-028: Optional Strava Upload on TCX Import [Verified]
- **Tests**: `TST-MIG-025`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `TrainingApplication.java`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: Prevent unintentional historical Strava feed flooding on import by defaulting Strava auto-upload to `false` with pre-import toggle control.
- **Description**:
  - **REQ-MIG-028.1** (*Opt-In Default Configuration*): `TrainingApplication` SHALL persist `SP_IMPORT_TCX_UPLOAD_TO_STRAVA` defaulting to `false`.
  - **REQ-MIG-028.2** (*Connection-Gated Pre-Import Toggle*): `PreImportTuningBottomSheet` SHALL display and persist the Strava upload toggle only when Strava is connected.
  - **REQ-MIG-028.3** (*Engine Flag & Upload Dispatch*): `LegacyImportEngine` SHALL accept `uploadToStrava`, store `UPLOAD_TO_STRAVA` (`1` vs `0`), and enqueue `ExportManager` Strava upload strictly when `true` and connected while leaving manual upload available.

### REQ-MIG-029: TCX Import & Spatial Route Cluster Auto-Matching Parity & Lossless Candidate Discovery [Verified]
- **Tests**: `TST-MIG-026`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterEngine.kt`, `LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: Keep automatic import cluster matching symmetric with the interactive cluster picker (`ClusterNamingDialog`).
- **Description**:
  - **REQ-MIG-029.1** (*Lossless Candidate Scoring*): `WorkoutClusterEngine.suggestCluster()` SHALL evaluate all clusters from `dbManager.getAllClusters()` rather than prematurely pruning candidates by bounding-box heuristics whose composite score is $< 1.0$.
  - **REQ-MIG-029.2** (*Picker Parameter Symmetry*): `LegacyImportEngine`, `BackupRestoreViewModel.ClusterInteraction`, and `ClusterNamingDialog` SHALL pass identical `workoutName`, `candidateSportTypes`, `minAltPos`, and `maxAltPos` into `scoreClusters()`.
  - **REQ-MIG-029.3** (*Deterministic Auto-Match Threshold*): `suggestCluster()` SHALL auto-assign the lowest-scoring cluster when `< 1.0` and present `ClusterNamingDialog` only when all candidate scores are $\ge 1.0$.

### REQ-MIG-030: High-Fidelity GPX Workout Import & Full Telemetry Ingestion Parity [Verified]
- **Tests**: `TST-MIG-027`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: Achieve feature parity between `.gpx` and `.tcx` activity imports across single-file and Dropbox recovery workflows.
- **Description**:
  - **REQ-MIG-030.1** (*GPX Track, Extension & Multi-Lap Parsing*): `LegacyImportEngine` SHALL parse `<trkpt>`/`<rtept>` coordinates, elevations, timestamps, cumulative geodesic distance, Garmin TPX extensions (`hr`, `cad`, `speed`, `atemp`, `power`/`watts` without zero-filling absent streams), and distinct `<trkseg>` laps.
  - **REQ-MIG-030.2** (*GPX Sport, Metadata & Pipeline Parity*): `LegacyImportEngine` and `ImportBackupTabsScreen` SHALL detect sport types and activity titles/notes from GPX metadata, accept `.gpx` in local pickers and Dropbox recovery, and execute deduplication, clustering, period sync, and optional Strava upload identically to TCX.

### REQ-DAT-019: External FIT Workout Importer with Duplicate Detection & Sport Mapping [Verified]
- **Tests**: `TST-DAT-014`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `FitWorkoutParser.kt`, `FitSportMapper.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`, `strings.xml` (9 locales)
- **Rationale**: Import binary Garmin `.fit` workouts with CRC validation, sport mapping, deduplication, and multi-file UI selection (`ATT-1828`, `ATT-10079`).
- **Description**:
  - **REQ-DAT-019.1** (*FIT Binary Decoding & Telemetry Mapping*): `FitWorkoutParser` / `LegacyImportEngine` SHALL decode `.fit` streams via `com.garmin.fit.Decode` and `MesgBroadcaster`, converting semicircle positions to decimal degrees and mapping records, laps, and session summaries into `WorkoutSamples`, `Laps`, and `WorkoutSummaries` with `SOURCE = "FIT"`.
  - **REQ-DAT-019.2** (*FIT Sport & SubSport Mapping*): `FitSportMapper` SHALL map FIT `Sport` and `SubSport` enums (including `CYCLING`, `RUNNING`, `WALKING`, `HIKING`, `SWIMMING`) to `BSportType` and resolve `SPORT_ID` via `SportTypeDatabaseManager`.
  - **REQ-DAT-019.3** (*Deduplication & Multi-File UI*): `LegacyImportEngine` SHALL deduplicate FIT files under `importMutex` (`DUPLICATE_SKIPPED`), supporting `OpenMultipleDocuments` `.fit` batch import in `BackupRestoreViewModel` / `ImportBackupTabsScreen` with 9-locale summary strings.

### REQ-MIG-031: Multi-Dimensional Workout Deduplication & Concurrent Worker Race Condition Guard in TCX/GPX Import with Extended 3-Minute Same-Sport Tolerance Window (Option 2) [Verified]
- **Tests**: `TST-MIG-028`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`
- **Rationale**: Prevent duplicate imports from dual-device recordings offset up to 3 minutes and eliminate concurrent worker race inserts (`ATT-2023`).
- **Description**:
  - **REQ-MIG-031.1** (*180-Second Same-Sport Deduplication Query*): `LegacyImportEngine.isWorkoutExisting(summaryDb, fileBaseName, timeStart, bSportType)` SHALL classify a file as duplicate on matching `FILE_BASE_NAME`, matching `TIME_START`, or matching `B_SPORT` (or any sport when unknown) within $\pm 180\text{ s}$ of `TIME_START`.
  - **REQ-MIG-031.2** (*Mutex-Guarded Worker Check & Summary Counting*): `importFromTcxInternal` and `importFromGpxInternal` SHALL invoke `isWorkoutExisting` inside `importMutex.withLock`, return `ImportStatus.DUPLICATE_SKIPPED` without creating tables on match, deduplicate cloud queues by base name, and increment `skippedCount`.

### REQ-MIG-032: Interactive Post-Import Workout Navigation & Decoupled List Auto-Focus [Verified]
- **Tests**: `TST-MIG-029`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`, `WorkoutNavigationEvents.kt`, `WorkoutSummariesTabbedScreen.kt`, `MainActivityWithNavigation.kt`
- **Rationale**: Let athletes jump directly from a successful import banner to the newly imported workout while preserving existing boolean/status wrappers (`ATT-2337`).
- **Description**:
  - **REQ-MIG-032.1** (*ImportResult & Backward-Compatible Wrappers*): `LegacyImportEngine` SHALL expose `importFromTcxResult`, `importFromGpxResult`, and `importFromFitResult` returning `ImportResult(status, workoutId)` while keeping legacy `Boolean`/`ImportStatus` wrappers unchanged.
  - **REQ-MIG-032.2** (*Actionable Success Banner & Navigation Bus*): `StateOverlaySection` SHALL show `[View]` (`action_view_workout`, 9-locale parity) and `[OK]` when `importedWorkoutId != null`, triggering `WorkoutNavigationEvents` on `[View]` and dismissing passively on `[OK]`.
  - **REQ-MIG-032.3** (*Sport Tab Switching & Animated Auto-Scroll*): `MainActivityWithNavigation` and `WorkoutSummariesTabbedScreen` SHALL navigate to `R.id.drawer_workouts`, select the matching sport tab, and scroll directly to the imported workout.

### REQ-MIG-033: Enhanced Altitude & Speed Telemetry Ingestion Parity in FIT Workout Import [Verified]
- **Tests**: `TST-MIG-030`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `FitWorkoutParser.kt`, `LegacyImportEngine.kt`
- **Rationale**: Support FIT SDK 21.x+ `enhancedAltitude` / `enhancedSpeed` fields with physical plausibility validation and legacy fallback (`ATT-2338`).
- **Description**:
  - **REQ-MIG-033.1** (*Enhanced Altitude Precedence & Bounds*): `FitWorkoutParser` / `LegacyImportEngine` SHALL prefer non-null `enhancedAltitude` over `altitude`, discard values outside `[-500.0, 10000.0]` m, and populate `ALTITUDE` samples and extrema.
  - **REQ-MIG-033.2** (*Enhanced Speed Precedence & Bounds*): Record speed SHALL prefer `enhancedSpeed` over `speed` within `[0.0, 100.0]` m/s (with lap max speed preferring `enhancedMaxSpeed` over `maxSpeed`).
  - **REQ-MIG-033.3** (*Session Ascent/Descent Reference Fallback*): Non-null `SessionMesg.totalAscent` and `totalDescent` SHALL be used as reference totals when sample elevation is flat or absent, preserving legacy FIT/TCX/GPX behavior.

### REQ-MIG-034: Google Drive Historical Workout File Discovery, Top-Level Candidates & Bulk Recovery (.fit, .tcx, .gpx) [Verified]
- **Tests**: `TST-MIG-031`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `GoogleDriveClient.kt`, `LegacyImportEngine.kt`, `BackupRestoreViewModel.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: Support bulk historical recovery of `.fit`, `.tcx`, and `.gpx` workouts from Google Drive with `drive.file` empty-scan guidance (`ATT-2346`, `ATT-3315`).
- **Description**:
  - **REQ-MIG-034.1** (*Paginated Recursive Drive File Listing*): `GoogleDriveClient.listFilesRecursively` SHALL paginate via `nextPageToken`, filter `.fit`/`.tcx`/`.gpx` files, and download by file ID under `drive.file` scope.
  - **REQ-MIG-034.2** (*Prioritized Folder Scan, Dedup & Routing*): `LegacyImportEngine.bulkRecoverFromGoogleDrive()` SHALL scan prioritized nested and top-level format folders, deduplicate by base name, skip existing workouts before download, route by extension across up to 3 bounded workers, and delete temporary files in `finally`.
  - **REQ-MIG-034.3** (*Zero-Result Scope Diagnostic & Connection Gating*): `ImportTabContent` and `BackupRestoreViewModel` SHALL mute `"Scan Google Drive"` when disconnected, emit 9-locale `google_drive_scan_empty_diagnostic` when `totalScanned == 0`, and reconcile `WorkoutRepository`, `PeriodsRepository`, and `WorkoutClusterRepository` after imports.

### REQ-MIG-035: Dropbox Historical Workout File Discovery & Bulk Recovery for FIT (.fit) [Verified]
- **Tests**: `TST-MIG-032`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`
- **Rationale**: Extend Dropbox bulk recovery to discover and import `.fit` files alongside `.tcx` and `.gpx` (`ATT-2341`).
- **Description**: `LegacyImportEngine.bulkRecoverFromDropbox()` SHALL scan `/FIT`, `/apps/Workouts/FIT`, and `/Workouts/FIT` for `.fit` files (both for `format = "fit"` and `"all"`), skip existing workouts before downloading, route `.fit` payloads to `importFromFitInternal`, and clean temporary staging artifacts.

### REQ-MIG-037: Unified Streaming TCX and GPX XML Trackpoint Parsing Engine (Rule 36) [Verified]
- **Tests**: `TST-MIG-034`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackpointModels.kt`, `GpxTrackpointParser.kt`, `TcxParser.kt`, `TcxModels.kt`, `TcxWorkoutParser.kt`, `LegacyImportEngine.kt`, `TcxCourseParser.kt`, `GpxRouteImporter.kt`
- **Rationale**: Eliminate duplicate XML pull-parser loops between workout imports and route imports (`ATT-3362`, Rule 36; consolidated onto `TcxParser` / `TrackpointModels` under `REQ-MIG-061`).
- **Description**:
  - **REQ-MIG-037.1** (*Shared Trackpoint DTOs*): `TrackpointModels.kt` SHALL define shared DTOs (`RawTrackpoint`, `RawCoursePoint`, `RawLap`, `ParsedGpxData`) alongside `TcxModels.kt` (`TcxDocument`, `TcxActivity`, `TcxCourse`, `TcxLap`).
  - **REQ-MIG-037.2** (*Unified TCX & GPX Streaming Parsers*): `TcxParser` (`parseStreaming` / `TcxWorkoutParser`) and `GpxTrackpointParser` SHALL extract coordinates, elevation, timestamps, telemetry extensions, laps, and waypoints/course points in a unified streaming parser layer.
  - **REQ-MIG-037.3** (*Workout & Route Importer Delegation*): `LegacyImportEngine`, `TcxCourseParser`, and `GpxRouteImporter` SHALL delegate XML parsing to `TcxWorkoutParser` / `TcxParser` and `GpxTrackpointParser` without duplicate inline loops.

### REQ-MIG-038: Modular Workout Format Parsers for TCX, GPX, and FIT Ingestion & LegacyImportEngine Architectural Facade [Verified]
- **Tests**: `TST-MIG-035`
- **System Requirement(s)**: `SYSREQ-DEX-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ParsedWorkoutData.kt`, `TcxWorkoutParser.kt`, `GpxWorkoutParser.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`
- **Rationale**: Decompose `LegacyImportEngine` into single-responsibility format parsers and a unified persistence pipeline while keeping the facade API stable (`ATT-3552`).
- **Description**:
  - **REQ-MIG-038.1** (*Format-Specific Parsers & ParsedWorkoutData*): `TcxWorkoutParser`, `GpxWorkoutParser`, and `FitWorkoutParser` under `migration/parsers/` SHALL return `Result<ParsedWorkoutData>` encapsulating parsed metadata, telemetry samples, laps, and extrema.
  - **REQ-MIG-038.2** (*Unified Persistence Pipeline & Facade Compatibility*): `LegacyImportEngine` SHALL consolidate database insertion, deduplication, clustering, stats recalculation, and Strava scheduling into `persistParsedWorkout()` while preserving all existing public/internal import and cloud recovery method signatures.

### REQ-MIG-039: Offline Power Training Metrics Calculation, Historical Athlete Threshold Resolution, and Import/Finalization Extrema Persistence [Verified]
- **Tests**: `TST-MIG-049`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PowerPhysiologyCalculator.kt`, `AthleteMetricsDatabaseManager.kt`, `SettingsDataStoreJavaHelper.kt`, `ParsedWorkoutData.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`, `TrackerService.java`, `CyclingPowerMetricsDevice.java`
- **Rationale**: Compute and persist Normalized Power, Intensity Factor, TSS, Mechanical Work (kJ), Power-to-Weight, and Variability Index consistently across imports and live tracking (`ATT-3860`).
- **Description**:
  - **REQ-MIG-039.1** (*Canonical Power Training Calculator*): `PowerPhysiologyCalculator` SHALL provide pure functions computing $\text{IF}$, $\text{TSS}$, $\text{Work (kJ)}$, $\text{W/kg}$, $\text{VI}$, and `computePowerTrainingMetrics(...)`.
  - **REQ-MIG-039.2** (*Historical Effective Threshold Lookup*): `AthleteMetricsDatabaseManager.getEntryEffectiveAt()` and `SettingsDataStoreJavaHelper` (`resolveEffectiveFtpAt`, `resolveEffectiveWeightKgAt`) SHALL resolve athlete FTP and weight effective at workout timestamp with fallback to current defaults.
  - **REQ-MIG-039.3** (*FIT Session Summary Extraction*): `FitWorkoutParser` SHALL extract optional `SessionMesg` power summaries into `ParsedWorkoutData`.
  - **REQ-MIG-039.4** (*Import & Finalization Extrema Persistence*): `LegacyImportEngine.recalculateStats()` and `TrackerService.finalizeLiveSession()` SHALL persist `NORMALIZED_POWER`, `INTENSITY_FACTOR`, `TSS`, `WORK_KJ`, and `POWER_TO_WEIGHT` extrema in `TABLE_EXTREMA_VALUES` with zero SQLite schema changes.

### REQ-MIG-042: Samples Table Name Escaping, Case-Insensitive Deduplication, Deterministic Disambiguation & Structural DDL Construction [Verified]
- **Tests**: `TST-MIG-039`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSamplesDatabaseManager.java`, `ImportEngine.kt`, `LegacyImportEngine.kt`, `WorkoutSummariesDatabaseManager.java`
- **Rationale**: Prevent SQL injection, case-variant `DROP TABLE` data loss, and malicious external DDL execution during backup imports (`ATT-3991`).
- **Description**:
  - **REQ-MIG-042.1** (*SQL-92 Table Identifier Escaping*): `WorkoutSamplesDatabaseManager.getTableName()` SHALL reject blank/null/`"null"` names with `IllegalArgumentException` and escape embedded double quotes (`"` -> `""`) inside double-quoted identifiers.
  - **REQ-MIG-042.2** (*Case-Insensitive Duplicate vs. Collision Disambiguation*): `ImportEngine` and `LegacyImportEngine` SHALL compare `FILE_BASE_NAME` using `COLLATE NOCASE`, skipping matching timestamps as duplicates and disambiguating distinct-timestamp case collisions (`${baseFileName}_${epochSeconds}` with sub-second counter) without dropping existing tables.
  - **REQ-MIG-042.3** (*Structural DDL Whitelist*): `ImportEngine.copySamplesTable` SHALL construct `CREATE TABLE IF NOT EXISTS` strictly from `PRAGMA table_info` with validated identifiers and whitelisted SQLite types (never executing archive DDL).
  - **REQ-MIG-042.4** (*Upgrade Case-Collision Healing*): `WorkoutSummariesDatabaseManager` SHALL deterministically heal pre-existing case collisions on upgrade.

---

## 8. Retired & Superseded Requirements (Traceability Archive)
*Terminal archive preserving 100% `@Req`, `TST-*`, and `SYSREQ-*` traceability for excised capabilities (`[Retired]`) and consolidated duplicate/delta requirements (`[Superseded]`) per `docs/coding_standards.md` §5.14 (`REQ-PRO-161`).*

### REQ-MIG-051: Sparse Data Import [Superseded]
- **Tests**: `TST-MIG-014`
- **System Requirement(s)**: `SYSREQ-DEX-002`
- **Superseded By**: `REQ-MIG-018` (`ATT-6123` / `ATT-10445`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LegacyImportEngine.kt`, `WorkoutSamplesDatabaseManager.java`
- **Rationale**: Historical stray duplicate of `REQ-MIG-018` renumbered to `REQ-MIG-051` in `ATT-6123` and formally archived under `Q5` while preserving `TST-MIG-014` / `SYSREQ-DEX-002` traceability.
- **Description**: Superseded by `REQ-MIG-018` (sparse sensor column and summary detection during activity file import without zero-filling absent streams).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-18 | AI Agent (`ATT-8206`) | `ATT-8206` | Split oversized shard into compliant sub-shard (<= 4,000 lines, `REQ-PRO-093.4`, `REQ-PRO-127.3`). |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Linked refined `REQ-*` entries in-place to net-new `SYSREQ-TRK-007..013` and `SYSREQ-DEX-007..008`. |
| `1.0.2` | 2026-11-19 | AI Agent (`ATT-8325`) | `ATT-8325` | Promoted 24 eligible Data Migration & Export requirements to `[Verified]` after Stage 4 deterministic test verification (holding `REQ-EXP-001` & `REQ-MIG-014` at `[Implemented]` per multi-TST guard). |
| `1.0.3` | 2026-11-20 | Lane A Flash (`ATT-8330`, `--as agent1`) | `ATT-8330` | Promoted `REQ-DAT-008` to `[Verified]` (`TST-UNT-014`, Gate 4 `3e20473b`); preserved `REQ-EXP-006` (`[Verified]`). |
| `1.0.5` | 2026-11-30 | Lane 2 (`ATT-9890`, `--as agent1`) | `ATT-9890` | Aligned `REQ-MIG-045.1` worker `maxHeapSize` reference (`768m` -> `1536m`) with `REQ-PRO-025`. |
| `1.0.6` | 2026-12-08 | Lane 3 Author (`ATT-10079`, `--as agent1`) | `ATT-10079` | Refined and verified `REQ-DAT-027`, `REQ-DAT-018`, and `REQ-DAT-019` (`[Verified]`) for canonical GoldenCheetah `Sport`/`SubSport` tags, FIT Gravel/MTB/Hike sport/subsport mapping, `Sport.HIKING` FIT import symmetry, 9-locale `GC_Sport_Types`/`TCX_Sport_Types`/UI aliases, and `VirtualRide`/`VirtualRun` indoor precedence (`ExportSportMapper.kt`, `48/48` targeted tests PASS across 5 suites, `:app:detekt` `0` findings, plus `auto_gate.py` dependent regression gate). |
| `1.0.7` | 2026-12-14 | Lane 1 Author (`ATT-10487`, `--as agent1`) | `ATT-10487` | Refined `REQ-DAT-016` (`[Planned]`): added lightweight `RoutesDatabaseManager.getAllRouteStartLocations()`, fail-safe 0-start orphan pruning with Route start-point exemption (`REQ-UI-186`), non-swallowing `WorkoutSummariesDatabaseManager.getAllWorkoutStartLocations()`, post-workout/route deletion reconciliation triggers (`WorkoutDeletionCoordinator`, `RoutesRepository`), and `HIT_COUNT = 0` + immediate start-count reconciliation on manual creation (`+` FAB / Cockpit calibration). |
| `1.0.8` | 2026-12-14 | Lane 1 Author (`ATT-10487`, `--as agent1`) | `ATT-10487` | Promoted `REQ-DAT-016` to `[Verified]` after Stage 4–5 implementation & verification (`139/139` PASS across 15 targeted unit/Robolectric/Compose/contract suites, `:app:lintDebug` + `:app:detekt` `0` findings, Light/Dark emulator verification `LOGCAT_CRASH_LEN=0`, and `auto_gate.py` evidence bundle). |
| `1.0.9` | 2026-12-16 | Lane 3 Author (`ATT-10445`, `--as agent1`) | `ATT-10445` | Wave 2 feature-structured `Q1`–`Q5` restructuring (`REQ-PRO-161` / `ATT-9522`): organized all `114` REQs into `7` functional capability sections + `1` traceability archive (`REQ-MIG-051` archived as `[Superseded]` by `REQ-MIG-018`), backfilled all `101` missing `- **Description**:` blocks grounded in `app/src/main/`, decomposed bundled multi-`SHALL` descriptions into atomic single-`SHALL` numbered sub-requirements, relocated implementation/process leakage out of normative descriptions, and preserved 100% of `REQ-*`, `TST-*`, and `SYSREQ-*` traceability links. |
| `1.0.10` | 2026-12-23 | Lane 3 Author (`ATT-10677`, `--as agent1`) | `ATT-10677` | Cross-referenced `REQ-MIG-072` in `REQ-MIG-040.4` clarifying that workout `.zip` extraction retains `512 MiB` / `1 GiB` while `.attbackup` archive ceilings are governed by `REQ-MIG-072` (`4 GiB` / `8 GiB` dynamically bounded by usable storage headroom). |
