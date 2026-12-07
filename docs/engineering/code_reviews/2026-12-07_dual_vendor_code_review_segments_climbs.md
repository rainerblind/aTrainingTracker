# Weekly Dual-Vendor Code & Architecture Review: `segments & climbs` (`2026-KW50`)

**Document ID**: `DOC-REV-CODE-2026-12-07-SEGMENTS-CLIMBS`  
**Version**: `1.0.0`  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

- **Date**: `2026-12-07`
- **Governing Ticket**: [ATT-10184](https://rainerblind.atlassian.net/browse/ATT-10184) (*[Verbesserung] Dual-Vendor Gemini and Claude Code Review - segments & climbs (2026-KW50)*, Epic `ATT-232`, `tier-b`, `2 SP`)
- **Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3` | **Requirement**: `REQ-PRO-095`
- **Audited Subsystems**:
  - `app/src/main/java/com/atrainingtracker/trainingtracker/segments/` (**5 files, 2,002 LoC**)
  - `app/src/main/java/com/atrainingtracker/trainingtracker/climbs/` (**5 files, 1,538 LoC**)
  - **Total Production Audited**: **10 / 10 files (`3,540 LoC`)** + **15 / 15 direct unit test files (`4,098 LoC`)** + recent 20 commits (`1fefffbd..e7ece674`)
- **Audited Commit SHA**: `6c42a700` (`sprint/2026-12-07_01_Früh`)
- **Gemini Model**: `Google Gemini 4 Neon (High)` (`gemini-4-neon-high`)
- **Claude Model**: `PENDING / EXTERNAL HANDOFF REQUIRED (Schicht-wide RISK-011 Anthropic upstream outage: claude-opus-5-5-high probe 9df38fd0-72b6-4270-b013-a98502107de8 stalled at step_index=0 >85m despite 100% quota)`
- **Review Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

---

## 1. Dual-Vendor Provenance & Claude Non-Simulation Protocol (`Rule 3.5` / `ATT-8426` / `ATT-10095`)

| Pass | Vendor | Model | Status | Verifiable Provenance |
| :--- | :--- | :--- | :--- | :--- |
| **Pass A (Blind Audit)** | Google | **Gemini 4 Neon High** (`gemini-4-neon-high`) | `COMPLETED` | Lane 2 Author (`--as agent1`) on `sprint/2026-12-07_01_Früh` (`6c42a700`, conversation `3bccc4e8-47df-4f30-959e-bd8d913429a5`). Complete 100% line-by-line blind audit of all **10 / 10** production files (`3,540 LoC`) and all **15 / 15** direct unit test files (`4,098 LoC`), plus caller-site encapsulation checks (`§2.5`), yielding **16** code-grounded findings (`G-01`..`G-16`: `7 Critical`, `6 Major`, `3 Minor`) grouped into **5** deduplicated Product Backlog tickets (`ATT-10247`..`ATT-10251`). |
| **Pass B (Independent Audit)** | Anthropic | **Claude Opus 5.5 High** (`claude-opus-5-5-high` / `MODEL_PLACEHOLDER_M402`) | **`PENDING / EXTERNAL HANDOFF REQUIRED`** | Schicht 516's live Anthropic Claude Opus 5.5 High probe (`9df38fd0-72b6-4270-b013-a98502107de8`, spawned `2026-12-07 07:17 CET`) remained stalled at `step_index=0` `>85m` despite `100%` weekly quota (sustained Schicht-wide upstream Anthropic outage `RISK-011`). Per `Rule 3.5`, `ATT-8426`, and `ATT-10095`, **zero** Claude findings were simulated or fabricated, and status is truthfully recorded as **`PENDING / EXTERNAL HANDOFF REQUIRED`** (NOT `AUDITED_GEMINI_ONLY`, which is reserved strictly for verified `0%` Claude quota exhaustion). |

> **Severity Conflict Adjudication (`C49-10` / `ATT-10131`)**: Zero cross-vendor severity conflicts occurred because Pass B (Anthropic Claude) did not produce findings due to the sustained `RISK-011` upstream outage (`PENDING / EXTERNAL HANDOFF REQUIRED`). All 16 Gemini findings (`7 Critical`, `6 Major`, `3 Minor`) carry explicit impact/severity rationales below and will be cross-adjudicated once an external Claude pass is attached.

---

## 2. Audited Scope, Static Analysis Baselines & Test Evidence (`2026-KW50`)

### 2.1 Audited Production & Direct Test File Inventory (`10` Production Files / `3,540 LoC`, `15` Direct Test Files / `4,098 LoC`)
- **`segments/` Production (`5` files, `2,002 LoC`)**: `SegmentsDatabaseManager.java` (767), `SegmentsRepository.kt` (548), `LiveSegmentsRepository.kt` (526), `StravaSegmentsSyncWorker.kt` (99), `SegmentHelper.java` (62).
- **`climbs/` Production (`5` files, `1,538 LoC`)**: `LiveClimbsRepository.kt` (483), `ClimbDeduplicator.kt` (299), `ClimbDetector.kt` (279), `Climb.kt` (259), `WorkoutClimbIngestionCoordinator.kt` (218).
- **Direct Unit Tests (`15` files, `4,098 LoC`)**:
  - `segments/` (`9` files, `2,124 LoC`): `LiveSegmentsRepositoryTest.kt` (520), `StravaSegmentsSyncWorkerTest.kt` (259), `SegmentsRepositorySyncTest.kt` (244), `SegmentsDatabaseManagerPrTest.kt` (223), `SegmentsDatabaseManagerDeduplicationTest.kt` (211), `SegmentsDatabaseManagerTTLTest.kt` (203), `LiveSegmentsRepositoryImmutabilityTest.kt` (202), `LiveSegmentsRepositoryConcurrencyTest.kt` (196), `LiveSegmentsRepositoryContractTest.kt` (66).
  - `climbs/` (`6` files, `1,974 LoC`): `LiveClimbsRepositoryTest.kt` (553), `LiveClimbsBoundedOverviewTest.kt` (457), `ClimbDeduplicatorTest.kt` (384), `ClimbDetectorTest.kt` (302), `ClimbNormalizationTest.kt` (162), `ClimbCategorizationFormulaTest.kt` (116).
- **Recent Delta Commits (`20` commits `1fefffbd..e7ece674`)**: `ATT-10154` (aftermath SQLite & cancellation), `ATT-9891` (Detekt burn-down), `ATT-9827` (bounded climb overview downsampling & lazy 1-Hz hydration), `ATT-8133` (`GeoMath` polyline projection consolidation), `ATT-9603` (`LiveSegmentsRepository` logcat flood elimination), `ATT-6034` (`StravaSyncScheduler`), `ATT-6036` (`BaseDatabaseManager` & `StreamSummaryCalculator`), `ATT-6037` (shared `OkHttpClient`), `ATT-9018` (lazy `Climbs.db` dedup & batch deferral), `ATT-7523` (`GeoBoundingBox` pre-filter), `ATT-7311` (overlapping climb deduplication), `ATT-7162` (FIETS vs. Strava/Garmin categorization formulas), `ATT-7159` (barometer/GPS spike rejection & DEM validation), `ATT-7160` (null-bearing stationary approach guard), `ATT-6692` (`allStoredClimbs` StateFlow), `ATT-6697` / `ATT-6426` (repository encapsulation), `ATT-6172` (atomic `_liveSegments.update` & `LiveSegmentMath` immutability), `ATT-2766` (Climbs.db population), `ATT-6165` (`syncSegmentsAsync` exception handling).

### 2.2 Static Analysis Baselines, Safety Linters & KW49/KW50 Test Evidence
- **Automated Safety Linters (`tools/lint_*.py`, `check_secrets_hygiene.py`)**:
  - `lint_cursor_safety.py`: **PASS**
  - `lint_lifecycle_safety.py`: **PASS**
  - `lint_safe_enum.py`: **PASS**
  - `check_secrets_hygiene.py`: **PASS** (`13,142` tracked files clean)
- **Static Analysis Baselines (Exact Slice Counts)**:
  - **`app/detekt-baseline.xml`**: **139 / 8,168** entries (**`1.7%`** of repo-wide Detekt debt) across all 8 Kotlin production files (`MagicNumber`: 43, `MaxLineLength`: 27, `ConstructorParameterNaming`: 21, `ReturnCount`: 8, `CyclomaticComplexMethod`: 7, `LongMethod`: 6, `MayBeConst`: 6, `ComplexCondition`: 4, `LoopWithTooManyJumpStatements`: 3, `NestedBlockDepth`: 3, `TooGenericExceptionCaught`: 3, `NewLineAtEndOfFile`: 2, `VariableNaming`: 2, `WildcardImport`: 2, `InstanceOfCheckForException`: 1, `LongParameterList`: 1). Per file: `LiveSegmentsRepository.kt` (41), `SegmentsRepository.kt` (23), `ClimbDetector.kt` (16), `Climb.kt` (16), `ClimbDeduplicator.kt` (15), `LiveClimbsRepository.kt` (14), `WorkoutClimbIngestionCoordinator.kt` (11), `StravaSegmentsSyncWorker.kt` (3).
  - **`app/lint-baseline.xml`**: **0 / 128** entries in `segments/` & `climbs/`.
  - **`app/pmd-baseline.xml`**: **2 / 62** entries in `segments/` (`UnusedPrivateField`: `SegmentHelper.java#DEBUG`, `SegmentHelper.java#TAG`), **0** in `climbs/`.
- **KW49 Global Test & Kover Baseline (`docs/engineering/test_evidence/weekly_2026_KW49.md` / `.json`, `2026-12-05`)**:
  - Global unit suite: **9,762 / 9,762 PASS** (`0` failures, `0` errors, `0` skipped); global Kover: **`89.34%` Line / `69.67%` Branch**.
  - **Kover Governance Blindspot (`G-14`)**: Neither `segments/` nor `climbs/` is gated in `critical_packages` in `weekly_2026_KW49.json` (only `tracker`, `filters`, `devices`/`sensor` are gated).
- **Direct Slice Verification (`--verify-warm` Targeted Unit Tests on `sprint/2026-12-07_01_Früh` at `6c42a700`)**:
  - Command: `python3 tools/parallel_sprint_lock.py --timeout 1800 --verify-warm --ref sprint/2026-12-07_01_Früh -- ./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.segments.*" --tests "com.atrainingtracker.trainingtracker.climbs.*" --max-workers=2`
  - Result: **PASS — 15 suites, 101 / 101 tests passed** (`0` failures, `0` errors, `0` skipped; `BUILD SUCCESSFUL in 56s`: `segments/` `9` suites / `51` tests + `climbs/` `6` suites / `50` tests).

---

## 3. Independent Vendor Findings Summary

### 3.1 Google Gemini Findings (`gemini-4-neon-high`) — **16 Findings (`7 Critical`, `6 Major`, `3 Minor`)**

#### Cluster 1 — Strava Segment Sync Data Loss, Main-Thread SQLite Blocking & Stream Parse Crashes (`ATT-10247`)

- **`G-01` [Critical] — `SegmentsRepository.syncStarredSegmentsWorker()` Destructive Wipe of All Local Starred Segments on Transient HTTP/Auth/Network Error**:
  - **Files**: `segments/SegmentsRepository.kt:229-237, :272-281, :333-343, :350-380`
  - **Details**: `fetchStarredSegmentsFromStrava(page)` catches null/empty OAuth tokens, non-2xx HTTP responses (e.g., 401/429/5xx), and `IOException`s and returns `"[]"`. `syncStarredSegmentsWorker()` decodes `"[]"` as an empty Strava starred list (`newIds = emptySet()`, or partial `newIds` if page 2 fails) and unconditionally executes `val toDelete = oldIds - newIds; toDelete.forEach { deleteSegment(it) }`, wiping all cached local Strava segments and their streams on a single transient error while still overwriting `setLastUpdateTimeOfStravaSegments()`. In addition, `BSportType.UNKNOWN` executes `BIKE` and `RUN` sequentially (`:229-231`), fetching every `/segments/starred` page twice (doubling Strava API quota) and never pruning `UNKNOWN`-typed stale rows.
- **`G-02` [Critical] — Synchronous Main-Thread SQLite Disk I/O & Write Transactions in `SegmentsRepository.init` and Synchronous Getters**:
  - **Files**: `segments/SegmentsRepository.kt:138-139, :152-156, :172-178, :420-426`
  - **Details**: `SegmentsRepository.getInstance(context)` is invoked synchronously on the Main Thread from ViewModel constructors (`MapFragmentWithTrackViewModel.kt:71`, `TrackOnMapAftermathViewModel.kt:107`, `TrackingViewModel.kt:1402`, `TrackingTabsViewModel.kt:155`). Its `init` block (`:155`) synchronously calls `segmentsDb.pruneExpiredSegments(7d)`, opening `Segments.db`, executing a `SELECT`, and running N write transactions directly on the UI thread (violating `REQ-NFR-018`). `allSegmentSummaries`, `pruneExpiredSegments()`, and `updateSegmentPrTime()` similarly perform unguarded synchronous SQLite I/O on the caller's thread.
- **`G-03` [Critical] — `SegmentsRepository.fetchAndInsertStream()` Unchecked HTTP Status, Unequal Stream `IOOBE`, Missing `latlng` NPE, Fabricated `0.0m` Altitude & Swallowed `CancellationException`**:
  - **Files**: `segments/SegmentsRepository.kt:376, :444, :462-515`, `segments/StravaSegmentsSyncWorker.kt:47, :56-60, :64-67, :71-74`
  - **Details**: `fetchAndInsertStream()` never checks `response.isSuccessful` (`:463`), assumes every parallel stream matches `streams.first().data.size` and `coords.size >= 2` (uncaught `IndexOutOfBoundsException`/`NumberFormatException`), passes nullable Java `Double` (`row.getAsDouble(LATITUDE/LONGITUDE)`) into non-null `LatLng(Double, Double)` (`:506` — NPE if `latlng` is omitted), and fabricates `0.0m` altitude instead of `null` when altitude is absent (`:508`). Four catch blocks in `SegmentsRepository` (`:376, :444, :464, :472`) and `StravaSegmentsSyncWorker.doWork():71-74` swallow `CancellationException` (turning WorkManager cancellation into `Result.retry()`). `StravaSegmentsSyncWorker.doWork()` also invokes blocking network `StravaHelper.getRefreshedAccessToken()` without `Dispatchers.IO` (`:56`), returns `Result.success()` on transient refresh failure (skipping sync for up to 7 days), and duplicates `pruneExpiredSegments()` (`:47` + `:228`) and `setLastUpdateTimeOfStravaSegments()` (`:67` + `:237`).
- **`G-04` [Major] — `SegmentsRepository` Unserialized `refreshSegments()` vs. `syncStarredSegments()` / `clearSegmentsCache()` StateFlow Race & Uncancelled `repositoryScope`**:
  - **Files**: `segments/SegmentsRepository.kt:143, :183-192, :296-327, :526-528, :544-546`
  - **Details**: `refreshSegments()` writes `_allSegmentsWithPath.value = loaded` without acquiring `syncMutex`, racing with `syncStarredSegments()` incremental `_allSegmentsWithPath.update` calls and `clearSegmentsCache()` (capable of resurrecting purged segments after Strava disconnect/purge). `resetForTesting()` (`:544-546`) never cancels `repositoryScope`, leaking background coroutines across tests.
- **Remediation**: `ATT-10247` (`Bug`, `critical`, `tier-a`, `3 SP`, Epic `ATT-2582`).

#### Cluster 2 — `SegmentsDatabaseManager` Schema/Index Integrity, DTO Mapping Asymmetry (`§2.1`), Non-Atomic Operations & Dead Code (`ATT-10248`)

- **`G-05` [Major] — `SegmentsDatabaseManager` & `StravaSegment.toSummary()` DTO Mapping Asymmetry (`§2.1`) & Nullable Platform-Type NPE Risk**:
  - **Files**: `segments/SegmentsDatabaseManager.java:151-188, :241-278`, `segments/SegmentsRepository.kt:93-126`
  - **Details**: `getSegmentSummary(long)` omits `syncedAt` (defaults to `0L` vs. `getAllSegmentSummaries()` reading `Segments.SYNCED_AT`) and passes nullable `polyline` directly to non-null Kotlin `SegmentSummary.map_polyline` (`:152, :182`, unlike `:243-245`); neither path guards `name == null`. `StravaSegment.toSummary()` omits persisted spatial bounds (`minLat..maxLng = null`) and `syncedAt` (`0L`), and formats `prTime == 0` as `"0:00"` instead of `""` (asymmetric with DB `prTimeSeconds > 0`).
- **`G-06` [Major] — Missing `SegmentId` Indexes / `UNIQUE` Constraint, Non-Atomic PR/Prune/Drop Operations & Swallowed Migration/Write Exceptions**:
  - **Files**: `segments/SegmentsDatabaseManager.java:338-373, :384-416, :447-497, :507-553, :563-580, :640-678, :721-738`
  - **Details**: `TABLE_STARRED_SEGMENTS` lacks a `UNIQUE` index on `SegmentId` and `TABLE_SEGMENT_STREAMS` lacks an index on `SegmentId` (full table scan on every `getSegmentPath()` / `deleteSegment()`). `updateSegmentPrTime()` performs non-transactional read-then-write (TOCTOU race with `addOrUpdateSegment()`). `pruneExpiredSegments()` and `pruneOrphanSegments()` run N separate per-row transactions and swallow query errors. `deleteAllTables()` runs `mDbHelper.onCreate(db)` outside the drop transaction. `addOrUpdateSegment()` and `insertSegmentStreams()` silently swallow `Exception`. `onUpgrade()` (`:723-737`) catches generic `Exception` on `ALTER TABLE`/`UPDATE`, allowing `DB_VERSION` to silently advance to 9 on migration failure (`§2.3`).
- **`G-07` [Minor] — `SegmentsDatabaseManager.insertSegmentStreams()` Unconditional `haveTime = false` Dead Code & Caller `ContentValues` Mutation**:
  - **Files**: `segments/SegmentsDatabaseManager.java:507-545`
  - **Details**: Line `:510` unconditionally overwrites `haveTime = false;`, making lines `:519-539` permanently dead code while still mutating the caller's `ContentValues` rows in place (`row.put(...)`).
- **Remediation**: `ATT-10248` (`Bug`, `major`, `tier-a`, `3 SP`, Epic `ATT-2582`).

#### Cluster 3 — `LiveSegmentsRepository` Stale PR/StaticData Freeze, Stationary False Approach, Wall-Clock Drift & State Machine Bugs (`ATT-10249`)

- **`G-08` [Critical] — `LiveSegmentsRepository.reconcileSegments()` Permanently Freezes Stale `staticData` / `prTime_raw` After Sync or PR Updates**:
  - **Files**: `segments/LiveSegmentsRepository.kt:140-157, :418-429`, `segments/SegmentsRepository.kt:394`
  - **Details**: When `stravaId` already exists in `currentLive`, `reconcileSegments()` returns `currentLive[stravaId]` unchanged (`:149`), discarding updated `SegmentWithPath` metadata (`prTime_raw`, `name`, `distance_raw`, `path`). Contrary to `SegmentsRepository.updateSegmentPr()` KDoc (`:394`), updated PR times never propagate into `LiveSegmentsRepository` until restart, causing `prDeltaSeconds`/`prDeltaFormatted` to compare against stale PR values.
- **`G-09` [Critical] — Stationary `0.0°` Bearing Fallback, Wall-Clock `currentTimeMillis()` Drift & `APPROACHING` Gate-Crossing Trap**:
  - **Files**: `segments/LiveSegmentsRepository.kt:124-126, :236, :270-295, :281, :358, :410`
  - **Details**: Null `currentBearing` defaults to `0.0` (due North, `:125`), triggering false `APPROACHING` banners when stationary/indoors near North-bound segments (same bug `ATT-7160` fixed in `LiveClimbsRepository`). Elapsed time uses wall-clock `System.currentTimeMillis()` (`:281, :358, :410`) instead of monotonic `SystemClock.elapsedRealtime()`, risking negative/jumped segment times on NTP sync. In `APPROACHING`, `:277-294` uses two sequential `if` blocks instead of `if / else if`, and crossing the start gate at `50m < distanceToStart <= 250m` flips `start_cross_loc` without entering `ON_SEGMENT`, trapping the segment in `APPROACHING`. `endGate` fallback (`:236`) assigns `segmentStartBearing` instead of finish bearing.
- **`G-10` [Major] — 1-Hz `FAR_FAR_AWAY` Allocation/Emission Churn, Missing Finite/Null-Island Guards, `"-0:00"` Tie Format & Dead Code**:
  - **Files**: `segments/LiveSegmentsRepository.kt:29-30, :39, :84, :206-212, :421-425, :461-475, :479-489`
  - **Details**: Every 1-Hz GPS tick allocates new `LiveSegment`/`LiveSegmentMath` copies for all `FAR_FAR_AWAY` segments (`:471-473`) and emits a new `StateFlow` list even when zero segments are nearby. Missing Null-Island `(0.0, 0.0)` and `.isFinite()` guards on location/bearing/distance. Exact PR tie (`0s`) formats as `"-0:00"` via hardcoded `Locale.US` `String.format` (`:421-425`, omitting hours for `>= 60m` deltas). Dead code: `LiveSegmentMath.indexOfDistance`, unused private `crossProduct()`/`getBearingDifference()`, unused imports `PolyUtil`/`SphericalUtil`/`collect`.
- **Remediation**: `ATT-10249` (`Bug`, `critical`, `tier-a`, `3 SP`, Epic `ATT-2582`).

#### Cluster 4 — `LiveClimbsRepository` & `WorkoutClimbIngestionCoordinator` Concurrency, `NaN`/State-Machine Bugs, Wrong DEM Formula & OOM Cleanup (`ATT-10250`)

- **`G-11` [Critical] — `WorkoutClimbIngestionCoordinator` Uses Legacy `Strava/Garmin` Formula After DEM Calibration, Leaves Stale `Climb.name` & Risks OOM in `cleanupCorruptedWorkoutClimbs`**:
  - **Files**: `climbs/WorkoutClimbIngestionCoordinator.kt:43-55, :79-107, :132-161, :197-217`
  - **Details**: After DEM ground-truth calibration (`:91-98`), `extractAndPersistClimbs()` assigns `category = ClimbCategory.fromScore(climb.distanceMeters * demAvgGrade)` (legacy Strava/Garmin instead of default `FIETS` via `ClimbCategory.fromFietsIndex(climb.distanceMeters, demGain, endDem)` used in `ClimbDetector.kt:192`) and leaves `climb.name` with the pre-DEM barometric average grade. `cleanupCorruptedWorkoutClimbs()` (`:146-151`) loads all full 1-Hz polylines into RAM via `climbsDb.getAllClimbs()` (reintroducing the OOM vector fixed in `ATT-9018`/`ATT-9827`), deletes rows in N separate transactions, lacks DB error handling, and leaves 12 declared constants (`:48-55`) unused in `extractAndPersistClimbs` where raw literals appear (`:79-107`).
- **`G-12` [Critical] — `LiveClimbsRepository` Zero-Distance `NaN` Coercion Bypass, Premature `APPROACHING -> FINISHED` Jump, Non-Atomic StateFlow / Route-Index Races & Wall-Clock Hold**:
  - **Files**: `climbs/LiveClimbsRepository.kt:54, :68, :106, :116-135, :153, :157-176, :208, :239-249, :270-354, :367-453`
  - **Details**: (1) `evaluateClimbProgress()` divides by `climb.distanceMeters` (`:402, :443`) without guarding `> 0.0` / `.isFinite()`, producing `NaN` that bypasses Kotlin `.coerceIn(0.0, 1.0)`. (2) `evaluateClimbProgress()` evaluates `distToSummit <= 35m` (`:367`) *before* `current.status == APPROACHING` (`:384`), allowing loop/short approaches near a summit to jump directly `APPROACHING -> FINISHED` without entering `ON_CLIMB`. (3) `applyFormula()` (`:116-135`) mutates `_allStoredClimbs`/`_allClimbs`/`_activeLiveClimb` without `refreshMutex`/`.update`, racing with `refreshClimbs()`; `setActiveLiveClimb()` (`:165-169`) silently reverts concurrent `applyFormula()` category changes and resets `lastSegmentIndex` on ticks racing with hydration; `updateTracking()` reads `_allClimbs.value` (`:271`) and `routesRepository.activeNavigatedRouteId.value` (`:309`) separately, risking stale `"Climb X of N"` route indices during route transitions. (4) Non-`@Volatile` wall-clock `activeClimbStartTimeMs` (`:68, :291, :347, :369, :386`) is overloaded for both climb start and 5s `FINISHED` hold. Four catch blocks catch `Throwable` (catching JVM `Error`). Missing Null-Island `(0.0, 0.0)` / `.isFinite()` guard on `location`.
- **Remediation**: `ATT-10250` (`Bug`, `critical`, `tier-a`, `3 SP`, Epic `ATT-2565`).

#### Cluster 5 — Climb Math Hardening, Legacy `SegmentHelper` / Encapsulation / Detekt & PMD Debt & Test Coverage Gaps (`ATT-10251`)

- **`G-13` [Major] — `ClimbDetector`, `ClimbDeduplicator` & `Climb` Mathematical Edge-Case Hazards (`NaN` Altitude, Negative FIETS Gain, Antipodal Haversine `NaN`, Antimeridian Wrap & Locale-Frozen Titles)**:
  - **Files**: `climbs/ClimbDetector.kt:67, :111-116, :131-173, :193-196`, `climbs/ClimbDeduplicator.kt:46-52, :86-112, :241-269`, `climbs/Climb.kt:44-53, :96-141, :197-223`
  - **Details**: `ClimbDetector.detectClimbs()` filters `altitude != null` (`:67`) without `.isFinite()` on altitude/distance; negative `deltaDist` corrupts `dipDistance`; a single summit spike/snap skips `[startIdx, peakIdx]` discarding valid sub-climbs (`:136, :165, :172`); `createClimb()` bakes locale/unit-frozen `DistanceFormatter` + `String.format(Locale.getDefault(), "%.1f%%", avgGrade)` strings into persisted `Climb.name` (`§1.1`). `ClimbCategory.calculateFietsIndex()` (`Climb.kt:101-112`) squares negative `elevationGainMeters` (`(-H)^2 > 0`), categorizing descents as positive climbs, and omits `.isFinite()` guards. `ClimbDeduplicator.computeDistanceMeters()` (`:50`) computes `sqrt(1.0 - a)` without `a.coerceIn(0.0, 1.0)` (`NaN` on antipodal floating-point rounding); `GeoBoundingBox` / corridor bounds ignore `±180°` antimeridian wraparound; `Climb.normalizedPathPoints` (`:217-223`) recomputes a mapped list copy on every access.
- **`G-14` [Major] — Direct Unit Test Gaps (`WorkoutClimbIngestionCoordinator` & `SegmentHelper`), `0%` `@Tst` Annotation Coverage, Reflection/Source-Grep Test Debt (`§5.4`) & Missing Kover Gate**:
  - **Files**: `app/src/test/java/com/atrainingtracker/trainingtracker/segments/` (`9` files), `climbs/` (`6` files), `docs/engineering/test_evidence/weekly_2026_KW49.json`
  - **Details**: **2 / 10** production files have zero direct unit tests: `WorkoutClimbIngestionCoordinator.kt` (218 LoC — only mocked out in `CoroutineSafetyAndCancellationTest.kt`) and `SegmentHelper.java` (62 LoC). `SegmentsRepositorySyncTest.kt` never exercises `fetchAndInsertStream()` JSON decoding, pagination, or error-triggered segment deletion (`G-01`/`G-03`). **0 / 15 (`0%`)** direct test files carry `@Tst(...)` annotations (only plain comments in 3 files). `LiveSegmentsRepositoryContractTest.kt` (`:33-65`) uses raw `File.readText()` source-text grep (`§5.4`); `SegmentsDatabaseManagerPrTest.kt`, `LiveClimbsRepositoryTest.kt`, and `LiveClimbsBoundedOverviewTest.kt` rely on reflection (`getDeclaredConstructor`/`declaredFields`) instead of `internal` test constructors. Neither `segments/` nor `climbs/` is gated in Kover `critical_packages`.
- **`G-15` [Minor] — `SegmentHelper.java` Legacy Java Utility (2 PMD Violations, Unused `SegmentType` Enum) & Repository Encapsulation (`§2.5`) / Inline Formatting (`§1.1`)**:
  - **Files**: `segments/SegmentHelper.java:32-33, :60`, `segments/SegmentsDatabaseManager.java:176-177, :265-266`, `segments/SegmentsRepository.kt:118-119`, `onlinecommunities/strava/StravaDataPurgeManager.kt:116`, `database/ElevationCacheDatabaseManager.kt:464`
  - **Details**: `SegmentHelper.java` carries **2 / 62** PMD baseline violations (`UnusedPrivateField`: `TAG`, `DEBUG`), an unused `SegmentType` enum (`0` callers), and duplicates degree-to-meter math already in `GeoMath` / `Climb.kt` / `ClimbDeduplicator.kt`. `StravaDataPurgeManager` and `ElevationCacheDatabaseManager` bypass `SegmentsRepository` to call `SegmentsDatabaseManager.getInstance()` directly (`§2.5`), and `SegmentsDatabaseManager`/`SegmentsRepository` inline `"Ø %.1f%%"` / `"%.1f%% Max"` formatting (`§1.1`).
- **`G-16` [Minor] — `139` Detekt Baseline Entries (`1.7%` of Repo) Across `segments/` & `climbs/`**:
  - **Files**: `app/detekt-baseline.xml` (`139 / 8,168`)
  - **Details**: `LiveSegmentsRepository.kt` (41), `SegmentsRepository.kt` (23), `ClimbDetector.kt` (16), `Climb.kt` (16), `ClimbDeduplicator.kt` (15), `LiveClimbsRepository.kt` (14), `WorkoutClimbIngestionCoordinator.kt` (11), `StravaSegmentsSyncWorker.kt` (3) — including 43 `MagicNumber`, 27 `MaxLineLength`, 21 `ConstructorParameterNaming`, 8 `ReturnCount`, 7 `CyclomaticComplexMethod`, 6 `LongMethod`, 3 `TooGenericExceptionCaught`, 2 `NewLineAtEndOfFile`.
- **Remediation**: `ATT-10251` (`Verbesserung`, `tier-b`, `3 SP`, Epic `ATT-6033`).

### 3.2 Anthropic Claude Findings
- **Status**: **`PENDING / EXTERNAL HANDOFF REQUIRED`** — Schicht 516's live Anthropic Claude Opus 5.5 High probe (`9df38fd0-72b6-4270-b013-a98502107de8`, `MODEL_PLACEHOLDER_M402`, spawned `2026-12-07 07:17 CET`) remained stalled at `step_index=0` `>85m` despite `100%` weekly quota (sustained Schicht-wide upstream Anthropic outage `RISK-011`). Per `Rule 3.5` / `ATT-8426` / `ATT-10095`, zero Claude findings were simulated.

---

## 4. 100% Finding-to-Ticket Traceability Matrix (Zero Unmapped Findings)

All **16 / 16** findings (`7 Critical`, `6 Major`, `3 Minor`) are deduplicated against open Sprint/Backlog tickets (`0` overlapping open remediation tickets found via Jira search) and mapped **100%** to **5** grouped Product Backlog tickets (`Rule 5.1`, `Relates`-linked to `ATT-10184`, canonical Fibonacci SP `<= 5 SP`, explicit `customfield_10206` risk tiers, `add_to_sprint=False`):

| Finding ID | Severity | Vendor | Adjudication (`C49-10`) | Remediation Ticket | Type | Tier | SP | Epic | Cross-Refs |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| **`G-01`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10247`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-02`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10247`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-03`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10247`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-04`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10247`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-05`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10248`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-06`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10248`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-07`** | Minor | Gemini | Gemini-only (Pass B pending) | **`ATT-10248`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-08`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10249`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-09`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10249`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-10`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10249`** | Bug | `tier-a` | 3 | `ATT-2582` | — |
| **`G-11`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10250`** | Bug | `tier-a` | 3 | `ATT-2565` | — |
| **`G-12`** | Critical | Gemini | Gemini-only (Pass B pending) | **`ATT-10250`** | Bug | `tier-a` | 3 | `ATT-2565` | — |
| **`G-13`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10251`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |
| **`G-14`** | Major | Gemini | Gemini-only (Pass B pending) | **`ATT-10251`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |
| **`G-15`** | Minor | Gemini | Gemini-only (Pass B pending) | **`ATT-10251`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |
| **`G-16`** | Minor | Gemini | Gemini-only (Pass B pending) | **`ATT-10251`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |

**Unmapped Findings**: **0 / 16 (`100%` mapped)**.

---

## 5. Coverage Matrix Update
- Updated `segments & climbs` in `docs/engineering/code_reviews/coverage_matrix.md` (`v1.0.5` -> `v1.0.6`, `Status: Reviewed`) to `PENDING / EXTERNAL HANDOFF REQUIRED` (`2026-12-07`, SHA `6c42a700`, `Gemini 4 Neon High`, `Claude Model: PENDING / EXTERNAL HANDOFF REQUIRED (Schicht-wide RISK-011 Anthropic upstream outage: claude-opus-5-5-high probe 9df38fd0-72b6-4270-b013-a98502107de8 stalled at step_index=0 >85m despite 100% quota)`) and moved `NEXT` to `ui/settings/`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-07 | Lane 2 Author (`--as agent1`, Gemini 4 Neon High) | `ATT-10184` | Initial KW50 Code & Architecture Review for `segments & climbs` (`10` production files / `3,540 LoC`, `15` direct unit test files / `4,098 LoC`, `101/101` targeted unit tests PASS), `16` Gemini findings (`7 Critical`, `6 Major`, `3 Minor`) mapped 100% to `ATT-10247`..`ATT-10251`, and truthful `PENDING / EXTERNAL HANDOFF REQUIRED` provenance for sustained Schicht-wide `RISK-011` Anthropic Claude outage (`9df38fd0-72b6-4270-b013-a98502107de8` stalled at `step_index=0` `>85m` despite `100%` quota). |
