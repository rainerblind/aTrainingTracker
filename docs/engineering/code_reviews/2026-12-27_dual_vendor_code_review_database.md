# Weekly Dual-Vendor Code & Architecture Review: `database/` (`2026-KW52` / `ATT-10317`)

**Document ID**: `DOC-REV-CODE-2026-12-27-DATABASE`  
**Version**: `1.0.0`  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

- **Date**: `2026-12-27`
- **Governing Ticket**: [ATT-10317](https://atrainingtracker.atlassian.net/browse/ATT-10317) (*[Verbesserung] Weekly Dual-Vendor Gemini and Claude Code Review - database/ (2026-KW50)*, Epic `ATT-232`, `tier-b`, `2 SP`)
- **Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3` | **Requirement**: `REQ-PRO-095` (`ATT-8213`, `ATT-8426`, `ATT-10095`, `Rule 3.5`)
- **Audited Subsystem**: `app/src/main/java/com/atrainingtracker/trainingtracker/database/` (including `database/hrv/`)
  - **Production**: **70 / 70 files** (`34,335 LoC`, **15** `SQLiteOpenHelper` subclasses; `+12` files / `+6,306 LoC` vs KW49 baseline `8ba2a9ab`)
  - **Unit Tests**: **122 / 122 files** (`47,884 LoC`; `+15` files / `+11,169 LoC` vs `8ba2a9ab`)
- **Audited Commit SHA**: `bc1b5d48` (`sprint/2026-12-26_03_Nacht`; delta since prior `AUDITED_GEMINI_ONLY` review: `8ba2a9ab..bc1b5d48`)
- **Gemini Model (Pass A)**: `Google Gemini 4 Neon High` (`MODEL_PLACEHOLDER_M532`, `conv_id=13e529ca-723c-4e63-aa5e-cb7785dba9b7`)
- **Claude Model (Pass B)**: `Anthropic Claude Sonnet 5.5 High` (`MODEL_PLACEHOLDER_M405`, `conv_id=1fe88f2e-dd61-4454-b3f6-4f6d328797d2`)
- **Review Status**: **`AUDITED`** *(True blind dual-vendor evaluation completed by both Google Gemini and Anthropic Claude)*

---

## 1. Dual-Vendor Provenance & Blind Isolation Record (`REQ-PRO-095.1`, `ATT-8426`, `Rule 3.5`)

| Pass | Vendor & Model | Provenance & Execution Scope | Blind Isolation Guarantee | Raw Finding Tally |
| :--- | :--- | :--- | :--- | :--- |
| **Pass A (Blind Audit)** | **Google Gemini 4 Neon High** (`MODEL_PLACEHOLDER_M532`) | Lane 1 Author (`--as agent1`, `conv_id=13e529ca-723c-4e63-aa5e-cb7785dba9b7`) on `feature/ATT-10317` (`bc1b5d48`). Line-by-line manual audit of all **70 / 70** production files (`34,335 LoC`), full scan of all **122** test files (`47,884 LoC`), targeted `:app:detekt` + `:app:testPlayDebugUnitTest --tests "com.atrainingtracker.trainingtracker.database.*"` execution, static baseline diffs, and safety linter runs. Output frozen in `/tmp/att10317_gemini_pass_a.md`. | Pass A completed and frozen strictly **before** reading `/tmp/att10317_claude_pass_b.md`. | **18 findings**: `2 Critical`, `11 Major`, `5 Minor` (`G-01`–`G-18`) |
| **Pass B (Blind Audit)** | **Anthropic Claude Sonnet 5.5 High** (`MODEL_PLACEHOLDER_M405`) | Independent read-only top-level conversation (`conv_id=1fe88f2e-dd61-4454-b3f6-4f6d328797d2`) auditing `bc1b5d48` via `git archive` into `/tmp/b_audit` (zero repo writes). Combined whole-tree scripted scans across all 70 prod files (cursor lifecycle, catch blocks, SQL concat, singleton/concurrency, schema/PRAGMA, imports, test coverage) with deep manual reads of core managers and cross-boundary callers (`TrackerService`, `WorkoutRepository`, `LocationNameResolver`). Output frozen in `/tmp/att10317_claude_pass_b.md`. | Zero Pass A notes or `ATT-10317` drafts were accessible or read by Pass B. | **23 findings**: `0 Critical`, `6 Major` (`M-1`–`M-6`), `17 Minor` (`m-1`–`m-13`, `T-1`–`T-4`) |

---

## 2. Delta Since KW49 (`8ba2a9ab..bc1b5d48`) & Automated Verification Evidence

### 2.1 Prior KW49 (`ATT-10093`) Remediation Status
- **Resolved (`Erledigt`)**:
  - `ATT-10134` — TrackingViews cross-sport layout corruption, v4 duplicate-row upgrade bug, swallowed `onUpgrade` DDL exceptions.
  - `ATT-10135` — 7 unclosed `SQLiteStatement` leaks, blocking Geocoder RPC inside SQLite locks/transactions (moved outside monitor/tx, though Pass B `M-1` revealed it still blocks `TrackerService.mDbExecutor`), cross-DB Equipment/Cluster tx.
  - `ATT-10136` — SQLite TEXT timestamp `CAST` fixes, SQL interpolation hardening, EXIF `SimpleDateFormat`, Turkish locale safety.
  - `ATT-10138` — `CancellationException` propagation, chunked `IN (...)` (`SqliteSchemaUtils.chunkLongIdsAsStrings`), hot-path `PRAGMA`/N+1 cleanup.
- **Still Open (`Zu erledigen`)**:
  - `ATT-10139` (`Verbesserung`, `5 SP`, `tier-b`) — Upward layer inversions, God-class decomposition, `§2.5` `.getDatabase()`/`@CursorProvider` encapsulation, static-analysis/DTO cleanup. *(Updated via comment with KW52 delta: upward inversions regressed from 11 -> 18 files!)*
  - `ATT-10140` (`Verbesserung`, `3 SP`, `tier-c`) — Test & Kover governance gaps (`WorkoutClusterReconciler`, `SqliteSchemaParityContractTest` 15-DB parity, `§5.4` source-grep cleanup, Kover `CRITICAL_SUBSYSTEMS`, `resetForTesting` handle leaks). *(Updated via comment with KW52 delta.)*

### 2.2 Verification, Safety Linter & Static Baseline Evidence (`bc1b5d48`)

| Diagnostic Check | Command / Source | Result (`bc1b5d48`) | Delta vs `8ba2a9ab` |
| :--- | :--- | :--- | :--- |
| **Targeted Detekt + Database Unit Tests** | `python3 tools/parallel_sprint_lock.py --verify-warm --ref sprint/2026-12-26_03_Nacht -- ./gradlew :app:detekt :app:testPlayDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.database.*" --max-workers=2` | **PASS** (`BUILD SUCCESSFUL` in 3m 1s; `:app:detekt` **PASS**; **121 test suites, 785/785 tests passed, 0 failures, 0 errors, 0 skipped**) | +109 test methods (+16.1%) |
| **Cursor / Lifecycle / Safe-Enum Linters** | `tools/lint_cursor_safety.py`, `tools/lint_lifecycle_safety.py`, `tools/lint_safe_enum.py` | **PASS** (100% cursor closure, 0 lifecycle/enum violations; independently confirmed by Claude's multi-line cursor analyser) | Clean |
| **`app/detekt-baseline.xml` (`database/`)** | Baseline XML slice | **471 / 7,241** entries (`MaxLineLength`: 203, `MagicNumber`: 84, `ReturnCount`: 46, `CyclomaticComplexMethod`: 31, `ComplexCondition`: 26, `LongMethod`: 26, `NestedBlockDepth`: 15, `TooGenericExceptionCaught`: 14, `LoopWithTooManyJumpStatements`: 7, `LongParameterList`: 4, `SwallowedException`: 4, `TooManyFunctions`: 3, `LargeClass`: 2, `UnusedPrivateProperty`: 2, other: 4) | -1 entry (472 -> 471) |
| **`app/lint-baseline.xml` (`database/`)** | Baseline XML slice | **0** entries | **-2** (cleaned from 2 -> 0) |
| **`app/pmd-baseline.xml` (`database/`)** | Baseline XML slice | **8** entries (4× `CompareObjectsWithEquals`, 1× `UnusedLocalVariable` `showBarIdx`, 3× `UnusedPrivateField`) | Unchanged |
| **KW51 Full Evidence Context** | `docs/engineering/test_evidence/weekly_2026_KW51.json` (`922d6e2c`) | 12,146 total tests PASS; `database/` & `database/hrv/` still absent from `CRITICAL_SUBSYSTEMS` (`tools/generate_test_evidence.py:510-562`) | Unchanged (tracked in `ATT-10140`) |
| **Schema Registry Parity** | `DatabaseSchemaRegistry.kt` + `DatabaseSchemaRegistryParityContractTest.kt` | All 15 `database/` `SQLiteOpenHelper` subclasses registered with live `DB_VERSION` parity; `OpenDatabaseTracker` covers all managers/helpers | Verified clean |

---

## 3. Independent Vendor Summaries

### 3.1 Pass A — Google Gemini 4 Neon High (`G-01`–`G-18`)
- **Concurrency & Atomicity**: Caught unsynchronized/non-atomic 3-DB `WorkoutClusterRepository.deleteCluster` and inverted 3-DB transaction commit order in `WorkoutClusterEngine.mergeClusters`/`splitCluster` (`G-01`), out-of-band `ALTER TABLE` bypassing `WorkoutSamplesColumnCache` (`G-03`), nested cross-DB cursors/locks & blocking DataStore I/O in `TrackingViewsDbHelper.onUpgrade` v18 & `Dispatchers.Default` SQLite I/O (`G-04`), unsynchronized `backfillSynchronous` + ignored marker write failures + TOCTOU pre-reads outside transactions (`G-05`).
- **Data Integrity & Error Handling**: Caught `EquipmentDbHelper` `catch (Throwable)` silently wiping `FRONT`/`REAR` wheel calibration positions & `KnownLocationsDatabaseManager.upsertLocationByGeofence` boolean short-circuit overwriting valid location names with coordinate placeholders (`G-02`), unchecked `-1L` inserts / `Routes:920` `NULL->0L` clusterId / unhandled `PolyUtil.decode` / `RrBeatTimestampReconstructor` 32-bit `Int` overflow (`G-06`), `moveSensorField` section-divider desync / `MAX(strftime)` TEXT compare / `WorkoutMmpBenchmarkQueries:185` `LEFT JOIN` orphan PRs / unsorted HRV anchor (`G-08`), residual `WorkoutPhotoManager.importStravaPhotos` `CancellationException` & `catch (Throwable)` (`G-10`), deprecated `sanitizeCorruptedAltitudeWorkouts` (`G-14`).
- **Resource Leaks, Architecture & Tests**: Caught raw `Context` constructors & 8 `resetForTesting` leaks (`G-09`), `WorkoutClusterDbHelper` lenient DDL in `onUpgrade` + `oldVersion == 9` skip + missing WAL/`busy_timeout` (`G-07`), upward layer inversion regression `11 -> 18` files (`G-11`), 8 God-classes > 1,000 LoC (`G-12`), 8/15 DBs missing from `SqliteSchemaParityContractTest`, Kover exclusion & two `§5.4` source-grep tests (`G-13`).

### 3.2 Pass B — Anthropic Claude Sonnet 5.5 High (`M-1`–`M-6`, `m-1`–`m-13`, `T-1`–`T-4`)
- **Cross-Boundary Concurrency & Stability**: Uniquely discovered `M-1` — `KnownLocationsDatabaseManager.recordWorkoutStart`/`learnLocation` (and `WorkoutClusterEngine.ensureStartingLocationAnchor`) running blocking `LocationNameResolver.resolveLocationNameBlocking(...)` directly on `TrackerService.mDbExecutor` (single-thread 1 Hz sample writer), capable of stalling live sample persistence and finalization during slow/hung geocoder calls!
- **Silent Failure & Crop Integrity**: Uniquely discovered `M-2` — `WorkoutSummariesDatabaseManager.setWorkoutFinished` & `discardOrFinishUnfinishedWorkout` swallowing SQLite exceptions (leaving recorded workouts invisible in `FINISHED = 1` queries) and bulk-finishing all rows without excluding an active recording; independently caught and elevated `M-6` (`WorkoutSamplesDatabaseManager.pruneAndShiftSamples` reading NULL/missing baseline cumulatives as `0` with a row-count-only checksum); independently caught `M-3` (swallowed `onUpgrade` v11/migration exceptions).
- **Unique Resource, Lifecycle & Hygiene Catches**: Uniquely caught `m-1` (`WorkoutSamplesDatabaseManager.java:67` passing raw `context` to `new WorkoutSamplesDbHelper(context)`), `m-3` (always-no-op `vacuumIfFragmented` checking unset `auto_vacuum == 2`), `m-5` (non-transactional `createNewTable` `DROP`+`CREATE` + artificial 64-char limit), `m-8` (`DatabaseBackfillManager` stale DB handles across backup quiesce), `m-12` (`getCursorForAllWorkouts*` `SELECT *` pulling large polyline/stream blobs into 2 MB `CursorWindow`s), `m-13` (`WorkoutClusterRepository.deleteClusterSync`/`deleteAllClustersSync` skipping `clearClusterLink`), plus `m-2` (`onDowngrade`), `m-7` (`RoutesDatabaseManager:845` NULL altitude -> `0.0` & `AthleteMetrics` silent catch), and `T-2`/`T-3` (omnibus tests & contention test gap).
- **Verified Clean by Both Vendors**: Zero cursor leaks across all 70 files; parameterized SQL bind-arg discipline and identifier quoting verified sound (no SQL injection); `AUTOINCREMENT` prevents ID reuse; `DatabaseSchemaRegistry` version parity is exact across all 15 DBs.

---

## 4. Reconciled Findings, Severity Adjudication & Action Items (`Rule 5.1`, `Rule 8.3`)

### 4.1 Cross-Vendor Severity Conflict Adjudication (`C49-10` / `ATT-10131`)

| Topic | Pass A (Gemini) | Pass B (Claude) | Reconciled Severity | Technical Rationale |
| :--- | :--- | :--- | :--- | :--- |
| **Overall Critical Count (`G-01`, `G-02`)** | **2 Critical** (`G-01` cross-DB cluster corruption/races; `G-02` silent wheel-calibration wipe & location-name overwrite) | `0 Critical` (Pass B noted `m-13` `deleteClusterSync` dangling links as Minor; did not audit `EquipmentDbHelper:288` or `upsertLocationByGeofence:619`) | **2 Critical** (`R-01`, `R-02`) | Both `G-01` (combined with Claude's `m-13`) and `G-02` cause **silent, unrecoverable user data corruption** (permanent dangling `clusterId`s on crash/sync delete, wiped FRONT/REAR wheel calibration bindings, and overwritten user location names). Retaining **Critical** is warranted; both are grouped into `tier-a` Bug **`ATT-10975`**. |
| **`pruneAndShiftSamples` NULL Baseline (`G-15` vs `M-6`)** | Minor (nested in `G-15` cursor null-check hygiene) | **Major (`M-6`)** | **Major (`R-05`)** | Claude's deep trace proved that NULL/missing `startRowId` cumulatives silently commit un-rebased odometer/time streams while passing the row-count-only checksum, causing DB/summary divergence after crop. **Elevated to Major** in `tier-a` Bug **`ATT-10976`**. |
| **`WorkoutSamplesDatabaseManager` Raw Context (`G-09` vs `m-1`)** | Missed `:67` (caught `EquipmentDbHelper` & `TrackingViewsDbHelper` as Major `G-09`) | Minor (`m-1`, noted no current offending Activity caller) | **Major (`R-11`)** | Process-lifetime singleton pinning a raw `Context` via `new WorkoutSamplesDbHelper(context)` is a latent Activity/Service leak identical in class to `EquipmentDbHelper`/`TrackingViewsDbHelper`. Consolidated as **Major** in **`ATT-10978`**. |
| **Missing `onDowngrade` (`m-2`)** | Not flagged separately | Minor (`m-2`) | **Minor (in `R-09`)** | `DatabaseSchemaRegistry.isVersionSupported()` already fail-closes forward-incompatible `.attbackup` archives prior to restore, reducing real-world blast radius strictly to sideloaded APK downgrades. Kept as **Minor**, folded into **`ATT-10977`**. |
| **Missing WAL / `busy_timeout` (`G-07` vs `m-4`)** | Major (part of `G-07`) | Minor (`m-4`, relies on Android P+ default Compatibility WAL) | **Major (`R-09`)** | Multi-coroutine 1 Hz writes, backfills, and UI reads contend on `WorkoutSamples.db`/`WorkoutSummaries.db` with default 0 ms `busy_timeout`, risking transient `SQLITE_BUSY` failures (which compound `M-2` swallowed finalization writes!). Kept **Major** in **`ATT-10977`**. |
| **External `.getDatabase()` Scope (`G-11` vs `M-4`)** | 80 call sites across 17 files (strictly `trainingtracker.database.*` managers) | 259 files repo-wide (all `.getDatabase()`/`.database`/`.writableDatabase` across all packages incl. `banalservice`/`exporter`) | **Major (`R-13`)** | Both metrics are accurate for their respective denominators; both reported transparently under existing **`ATT-10139`**. |

### 4.2 Consolidated Reconciled Findings & Action Items Table (100% Traceability)

| ID | Reconciled Finding Summary | Severity | Consensus | Source IDs | Action / Jira Ticket |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`R-01`** | **Non-Atomic Cross-DB Cluster Mutations, Sync Unlink Omission & Inverted 3-DB Commit Order** (`WorkoutClusterRepository.deleteCluster` / `deleteClusterSync` / `deleteAllClustersSync` / `refreshClusters` / `updateCluster`; `WorkoutClusterEngine.mergeClusters` / `splitCluster`) | **Critical** | **Both** | `G-01`, `m-13` | **`ATT-10975`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-8119`) |
| **`R-02`** | **Silent User Data Corruption in `EquipmentDbHelper` & `KnownLocationsDatabaseManager`** (`catch (Throwable)` wiping FRONT/REAR wheel positions at `:288-306,1073-1091`; `upsertLocationByGeofence:619-626` overwriting real location names with coordinate placeholders) | **Critical** | Gemini | `G-02` | **`ATT-10975`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-8119`) |
| **`R-03`** | **Blocking Network Geocoding on `TrackerService.mDbExecutor`** (`KnownLocationsDatabaseManager:429,473` & `WorkoutClusterEngine:315` stalling 1 Hz sample writer & finalization) + **Unmanaged Raw Threads / One-Shot Healing Latch** (`KnownLocations:759-770`, `DatabaseBackfillManager:334-337`) | **Major** | **Both** | `M-1`, `G-05`, `m-10` | **`ATT-10975`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-8119`) |
| **`R-04`** | **Workout Finalization Swallows SQLite Errors & Bulk-Finishes Active Recordings** (`WorkoutSummariesDatabaseManager:1288-1320` `setWorkoutFinished` & `discardOrFinishUnfinishedWorkout`) | **Major** | Claude | `M-2` | **`ATT-10976`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-8119`) |
| **`R-05`** | **Crop `pruneAndShiftSamples` Reads NULL/Missing Baselines as 0 & Checks Only Row Count** (`WorkoutSamplesDatabaseManager:443-545`: un-rebased cumulatives, SQL string concat, stale non-GPS `LINE_DISTANCE_m`) | **Major** | **Both** | `M-6`, `G-15` | **`ATT-10976`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-8119`) |
| **`R-06`** | **Out-of-Band `ALTER TABLE` Bypassing `WorkoutSamplesColumnCache` & Unsorted HRV Fallback Anchor** (`WorkoutSamplesHrRrBackfillHelper:189-190`, `ErtsRunningDynamicsRecomputer:165`, `HrvPostWorkoutRecomputer:164,180-199`, `WorkoutSamplesDatabaseManager:1030,1048,1343`) | **Major** | Gemini | `G-03`, `G-08` | **`ATT-10976`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-8119`) |
| **`R-07`** | **Unchecked `-1L` Inserts, `NULL->0L` Cluster Sentinel, Polyline Crash, Int Overflow, Divider Desync & Query Bugs** (`Routes:231-248,920`; `KnownLocations:148`; `TrackingViews:713,741-795,1946`; `WorkoutRr:96`; `ClusterCorridorDetector:292,327`; `WorkoutClusterDb:389,706`; `RrBeatTimestampReconstructor:66,74-75`; `ClusterEngine:1215`; `KnownLocationsGeometryMath:93`; `WorkoutSummaries:423,498,1209,1781,2009,2194`; `WorkoutMmpBenchmarkQueries:185`; `EquipmentDbHelper:342,802,1015,1409`; `EquipmentDiscovery:652`) | **Major** | Gemini | `G-06`, `G-08` | **`ATT-10976`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-8119`) |
| **`R-08`** | **Swallowed `onUpgrade` Exceptions, `oldVersion == 9` Skip, Non-Idempotent DDL, Heavy `onUpgrade` Work & Missing `onDowngrade`** (`WorkoutSummariesDbHelper:2585,2707,2730-2765,2919-3075`; `WorkoutClusterDbHelper:809,839,845`; `EquipmentDbHelper:1364,1370`; `HrvReadinessDbHelper:121-131`; `RoutesDbHelper:1149,1214`) | **Major** | **Both** | `M-3`, `G-07`, `m-2`, `m-11` | **`ATT-10977`** (`Bug`, `tier-b`, `3 SP`, Epic `ATT-8119`) |
| **`R-09`** | **No Explicit WAL / `PRAGMA busy_timeout` Configuration** (`BaseDatabaseManager.kt`, `TrackingSQLiteOpenHelper.kt` — 0 occurrences repo-wide) | **Major** | **Both** | `G-07`, `m-4` | **`ATT-10977`** (`Bug`, `tier-b`, `3 SP`, Epic `ATT-8119`) |
| **`R-10`** | **Backfill Lock/Marker/Handle Races, TOCTOU Pre-Reads & Nested Cross-DB Locks** (`DistanceOffsetBackfillHelper:152,193`; `PowerOutlierBackfillHelper:177,235`; `DatabaseBackfillManager:449`; `TrackingViews:1056,1118,2216`; `WorkoutSummaries:325,398`; `ElevationCache:451,607`; `WorkoutClusterRepository:744`; `ErtsPostWorkoutRecomputer:289,1441`; `FootPodPostWorkoutCalibrator:354`; `HrvPostWorkoutRecomputer:359`) | **Major** | **Both** | `G-04`, `G-05`, `m-8` | **`ATT-10977`** (`Bug`, `tier-b`, `3 SP`, Epic `ATT-8119`) |
| **`R-11`** | **Raw `Context` Retention Leaks & Unsafe `applicationContext` / Singleton Scope Contracts** (`WorkoutSamplesDatabaseManager:66-67`, `EquipmentDbHelper:141-145`, `TrackingViewsDbHelper:1728-1733`, `FootPodPostWorkoutCalibrator:88,200`, `ErtsFootPodOdometryHelper:143,171`, `WorkoutClusterRepository:292-300`) | **Major** | **Both** | `G-09`, `m-1`, `m-6` | **`ATT-10978`** (`Bug`, `tier-b`, `3 SP`, Epic `ATT-8119`) |
| **`R-12`** | **Residual Swallowed `CancellationException` / `Throwable` & Silent `saveLap` Failure** (`WorkoutPhotoManager:506` suspend catch; 10+ `catch (Throwable)` sites across `database/`; `LapsDatabaseManager:169-173`) | **Major** | Gemini | `G-10` | **`ATT-10978`** (`Bug`, `tier-b`, `3 SP`, Epic `ATT-8119`) |
| **`R-13`** | **Upward Layer Inversions Regressed (11 -> 18 Files), God-Class Bloat (8 Files > 1,000 LoC, 471 Detekt Suppressions), `§2.5` Raw Handle Leakage & Lifecycle Fragmentation** | **Major** | **Both** | `G-11`, `G-12`, `M-4`, `M-5`, `m-9`, `G-16` | **Reused Open `ATT-10139`** (`Verbesserung`, `tier-b`, `5 SP`, Epic `ATT-232` — delta comment posted) |
| **`R-14`** | **Test & Kover Governance Gaps: 8/15 DBs Missing from Schema Parity, `database/` Omitted from Kover `CRITICAL_SUBSYSTEMS`, Two `§5.4` Source-Grep Tests, 8 `resetForTesting` Handle Leaks, & Coverage/Contention Gaps** (`WorkoutClusterReconciler`, `AthleteMetricsDatabaseManager`, `EquipmentClusterIdentityRefiner`, 32 reflection calls, `Thread.sleep(25L)`) | **Major** | **Both** | `G-13`, `G-09`, `m-6`, `T-1`–`T-4` | **Reused Open `ATT-10140`** (`Verbesserung`, `tier-c`, `3 SP`, Epic `ATT-232` — delta comment posted) |
| **`R-15`** | **Hazardous Dead Code & Operational Hygiene** (`@Deprecated sanitizeCorruptedAltitudeWorkouts` 97 LoC; always-no-op `vacuumIfFragmented`; non-transactional `createNewTable` `DROP`+`CREATE` & 64-char cap; `getCursorForAllWorkouts*` `SELECT *` `CursorWindow` bloat) | **Minor** | **Both** | `G-14`, `m-3`, `m-5`, `m-12` | **`ATT-10978`** (`Bug`, `tier-b`, `3 SP`, Epic `ATT-8119`) |
| **`R-16`** | **Minor Code Hygiene & Non-Critical Edge Polish** (`RoutesDatabaseManager:845` NULL altitude -> `0.0`; `AthleteMetrics:660` unlogged catch; `HrvContextTagCodec:214` case-sensitive encode; `HrvReadinessCalculator` zero-variance epsilon; `WorkoutRrRepository` hardcoded `Dispatchers.IO`; `TrackingViewsDbHelper.ensurePowerTabExistsForBikePower` Power+ parity; unbatched legacy migration loops; 8 PMD baseline entries; cursor index / `Enum.valueOf` style nits) | **Minor** | **Both** | `G-15`–`G-18`, `m-7` | **No standalone Jira ticket** (`ATT-10666` pragmatic hygiene — fix opportunistically alongside `ATT-10976`/`ATT-10977`/`ATT-10139`) |

**Reconciled Summary**: **16 consolidated findings** (**2 Critical**, **12 Major**, **2 Minor**; **11 / 16 Both** — including unique Claude sub-findings `M-1`, `m-1`, `m-3`, `m-5`, `m-12`, `m-13` folded into consensus rows — **4 Gemini-unique**, **1 Claude-unique** (`R-04` / `M-2`)). **4 new Backlog Bug tickets filed** (`ATT-10975`, `ATT-10976`, `ATT-10977`, `ATT-10978`; total **16 SP**, `add_to_sprint=False`, zero edits to `app/src/`) + **2 existing open Backlog tickets updated** (`ATT-10139`, `ATT-10140`).

---

## 5. Coverage Matrix Update

Updated `docs/engineering/code_reviews/coverage_matrix.md` (`v1.0.15`):
- Promoted `database/` from `AUDITED_GEMINI_ONLY` (`8ba2a9ab`, `2026-12-05`) to **`AUDITED`** (`bc1b5d48`, `2026-12-27`, `Gemini 4 Neon High` + `Claude Sonnet 5.5 High (conv 1fe88f2e-dd61-4454-b3f6-4f6d328797d2)`).
- Cleared `NEXT` on `database/` and advanced `NEXT` to **`repositories/`** (next oldest incomplete `AUDITED_GEMINI_ONLY` slice per `jira_util.get_next_review_subsystem()` priority order).
