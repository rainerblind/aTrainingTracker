# Dual-Vendor Holistic Code & Architecture Review: `repositories/` (2026-KW49 / KW52 Claude-Completion)

**Date**: 2026-12-05 *(Pass A)* · 2026-12-28 *(Pass B Claude-Completion)*  
**Jira Tickets**: [ATT-10092](https://rainerblind.atlassian.net/browse/ATT-10092) *(KW49 Pass A)* · [ATT-10984](https://rainerblind.atlassian.net/browse/ATT-10984) *(KW52 Claude-Completion Pass B)*  
**Standard**: ASPICE 4.0 `SWE.2`, `SWE.3.BP4`, `SWE.4.BP2`, `SUP.1.BP1/BP3`  
**Requirement**: `REQ-PRO-095` (`ATT-8213`, `ATT-8426`, `ATT-10095`, `ATT-10516`, `Rule 3.5`)  
**Target Subsystem**: `app/src/main/java/com/atrainingtracker/trainingtracker/repositories/`  
**Target Test Suite**: `app/src/test/java/com/atrainingtracker/trainingtracker/repositories/`  
**Audited Baseline Commit**: `d09cf20cf01ce868e2196b951ea3249738832c20` (`sprint/2026-12-05_02_Spät`) *(with post-`d09cf20c` HEAD delta verified at `f1bff78a`, `sprint/2026-12-28_01_Früh`)*  
**Scope Size**: 16 production files (6,746 LoC) + 18 unit test files (6,383 LoC; 118 test methods) at `d09cf20c` *(grew to 25 production files / 10,512 LoC + 27 unit test files / 12,350 LoC at `f1bff78a`)*  
**Review Status**: **`AUDITED`** *(True blind dual-vendor evaluation completed via `ATT-10984` Claude-Completion at `d09cf20c` + `f1bff78a` HEAD delta verification)*

---

## 1. Dual-Vendor Provenance & Blind Isolation Record (`REQ-PRO-095.1`, `ATT-8426`, `ATT-10516`)

| Role | Vendor & Model | Provenance / Verification | Outcome |
| :--- | :--- | :--- | :--- |
| **Pass A (Independent Blind Audit)** | Google `Gemini 4 Neon High` (`gemini-4-neon-high`) | Lane 3 Author (`--as agent1`, conv `27ba7e7f-e335-46fc-891d-2865f50494cb`); audited all 16/16 production files and all 18/18 unit test files + static/baseline/KW49 scans at `d09cf20c`; finding list `G-01`–`G-11` frozen **before** inspecting Pass B state | **COMPLETED** (11 consolidated findings: 3 Critical, 7 Major, 1 Minor) |
| **Pass B (KW49 Initial Attempt)** | Anthropic `Claude Opus 5.5 High` (`MODEL_PLACEHOLDER_M402`) | Top-level read-only conversation (`conv_id = 9569db15-5ca7-493c-9874-d3b34d9e7365`, `createdAt = 2026-12-05T19:41:31Z`) | **SKIPPED (`claude_quota_exhausted`)** in KW49 — queued for Claude-Completion |
| **Pass B (KW52 Blind Claude-Completion)** | Anthropic `Claude Sonnet 5.5 High` (`claude-sonnet-5-5-high` / `MODEL_PLACEHOLDER_M405`) | Independent top-level read-only conversation spawned via `agentapi new-conversation --model=claude-sonnet-5-5-high` (`conv_id = 9362eb85-de2b-4399-aa8c-5054c1a16247`, verified `planModel = MODEL_PLACEHOLDER_M405` via `agentapi get-conversation-metadata`). Audited all 16/16 production files + targeted/grep scans of all 18/18 test files at `d09cf20c` via `git archive` and checked post-`d09cf20c` delta at `f1bff78a`. **Sections 1–5 frozen in `/tmp/att10984_claude_pass_b.md` strictly BEFORE reading Pass A (`G-01`–`G-11`).** | **COMPLETED** (36 blind findings at `d09cf20c`: 0 Critical, 20 Major, 16 Minor + 1 Positive Control `C-14` + 8 `f1bff78a` HEAD delta items `N-01`–`N-08`) |

> [!NOTE]
> **Blind Dual-Vendor Integrity (`ATT-8426`, `ATT-10516`, `Rule 3.5`)**:
> Pass A (`Gemini 4 Neon High`, `27ba7e7f-e335-46fc-891d-2865f50494cb`) was completed and frozen in KW49 (`2026-12-05`) without any Claude input. Pass B (`Anthropic Claude Sonnet 5.5 High`, `MODEL_PLACEHOLDER_M405`, `conv_id = 9362eb85-de2b-4399-aa8c-5054c1a16247`) was executed in KW52 (`2026-12-28`) under strict blind isolation (`docs/engineering/code_reviews/` remained unread until Sections 1–5 of `/tmp/att10984_claude_pass_b.md` were written and frozen), followed by cross-vendor reconciliation at `d09cf20c` and post-remediation delta verification at `f1bff78a`.

---

## 2. Executive Summary & Static / Test / Coverage Baseline (`2026-KW49`)

### 2.1 Finding Distribution & Ticket Coverage

| Severity | Findings Identified | Mapped to Consolidated Jira Tickets | Unmapped / Adjudicated |
| :--- | :---: | :---: | :---: |
| **Critical** | 3 (`G-01`–`G-03`) | 3 (`ATT-10141`, `ATT-10142`) | 0 |
| **Major** | 7 (`G-04`–`G-10`) | 7 (`ATT-10141`, `ATT-10143`, `ATT-10144`, `ATT-10145`) | 0 |
| **Minor** | 1 (`G-11`) | 1 (`ATT-10145`) | 0 |
| **Total** | **11 (`G-01`–`G-11`)** | **11 / 11 (100% traceability)** | **0 unmapped** |

* **Consolidated Product Backlog Tickets Filed** (`Rule 5.1`, `add_to_sprint=False`, deduplicated against `ATT-10134`–`ATT-10140` & `ATT-10111`–`ATT-10115`, zero edits to `app/src/`): **5 tickets** totaling **23 SP** (`3× tier-a`, `2× tier-b`):
  * **`ATT-10141`** (`Bug`, `5 SP`, `tier-a`, Critical, Epic `ATT-235`) — Harden `BANALServiceRepository` & `ItpmsSessionCoordinator`: guard 1-Hz observation loop, fix rehydration/binding/cache races, sparkline hash collision, Null-Island GPS & Case B altitude drift.
  * **`ATT-10142`** (`Bug`, `5 SP`, `tier-a`, Critical, Epic `ATT-235`) — Fix `KnownLocationsRepository` DB-thread network starvation & executor leak, and `RoutesRepository` Strava pagination truncation, unchecked `-1L` insert, Main-thread `init` I/O & unsafe stream parsing.
  * **`ATT-10143`** (`Bug`, `5 SP`, `tier-a`, Major, Epic `ATT-235`) — Fix `RaceResultsStore` standalone-to-workout duplicate bug, `WorkoutSensorMergeRepository` non-transactional 72-scan summary & `0L` null-timestamp match, and non-atomic `WorkoutDeletionCoordinator` / `EquipmentRepository` mutations.
  * **`ATT-10144`** (`Bug`, `3 SP`, `tier-b`, Major, Epic `ATT-235`) — Fix `BatchMetadataLoader` single-vs-batch asymmetry & unchunked `IN`-clauses (complementing `ATT-10138`), `WorkoutCropExtremaRecomputer` Null-Island/`NaN` propagation, and `WorkoutPauseRepository` `SELECT *` / `closePause` duration.
  * **`ATT-10145`** (`Verbesserung`, `5 SP`, `tier-b`, Major, Epic `ATT-232`) — Decouple `repositories/` upward `ui.*` layer inversions & monoliths, replace §5.4 source-grep `BANALServiceRepositoryTest` with behavioral tests, add missing unit suites & Kover package floor, and burn down Detekt debt.

### 2.2 KW49 Baseline Test, Static Analysis & Coverage Diagnostics

All 16 production files and 18 test files under `repositories/` are **100% unchanged** between the KW49 Weekly Full Test Suite baseline (`dd707a1f`, `docs/engineering/test_evidence/weekly_2026_KW49.md` / `.json`, captured `2026-12-05T18:03:48Z`) and audited commit `d09cf20c` (`git log dd707a1f..HEAD -- app/src/.../repositories/` = empty):

| Diagnostic Check | Result (`repositories/` Slice) | Notes |
| :--- | :--- | :--- |
| **KW49 Unit Tests (`com.atrainingtracker.trainingtracker.repositories.*`)** | **PASS — 18 test classes, 118/118 methods PASS** (0 failures, 0 skipped) | Extracted from `weekly_2026_KW49.json` (`9,762/9,762` global unit tests PASS) |
| **KW49 Global Kover Coverage** | **89.34% Line / 69.67% Branch** | **Governance Gap (`G-10`)**: `com.atrainingtracker.trainingtracker.repositories` is NOT registered in `critical_packages` (only `tracking`, `filters`, `sensors` have package floors) |
| **`tools/lint_cursor_safety.py`** | **PASS** | 100% of `Cursor` allocations use `.use {}` / try-with-resources |
| **`tools/lint_lifecycle_safety.py` & `tools/lint_safe_enum.py`** | **PASS** | 0 unguarded violations |
| **`app/detekt-baseline.xml` (`repositories/` entries)** | **140 baselined findings** | `MaxLineLength` (52), `MagicNumber` (29), `CyclomaticComplexMethod` (10), `NestedBlockDepth` (9), `ReturnCount` (9), `TooGenericExceptionCaught` (9), `LongMethod` (7), `ComplexCondition` (4), `LongParameterList` (3), `NewLineAtEndOfFile` (3), `MayBeConst` (2), `LargeClass` (1), `LoopWithTooManyJumpStatements` (1), `TooManyFunctions` (1) |
| **`app/lint-baseline.xml` & `app/pmd-baseline.xml`** | **0 baselined findings** | Clean for `repositories/` |
| **Upward Layer & §2.5 Encapsulation Audit** | **7/16 files import `ui.*`; 2 §2.5/confinement bypasses** | `BANALServiceRepository`, `BANALServiceModels`, `ItpmsSessionCoordinator`, `BatchMetadataLoader`, `RaceResultsStore`, `RoutesRepository`, `WorkoutDeletionCoordinator`; `KnownLocationsRepository:338-362` & `RoutesRepository:649-658` (`G-09`) |
| **Test Anti-Pattern Scan (18 test files)** | **8 §5.4 source-grep tests; 1 `Thread.sleep`; 43 reflection hits (8 files); 5 uncovered prod files** | All 8/8 `@Test`s in `BANALServiceRepositoryTest.kt` use `File.readText()` + `content.contains(...)`; `BANALServiceRepositoryHotpathTest.kt:140` uses `Thread.sleep(2)`; `KnownLocationsRepositoryTest.kt:63-65` leaks single-thread executor (`G-10`). *Note*: Pass B counted 25 reflection lines across 9 files (`WorkoutCropExtremaRecomputerTest` includes a `TrainingApplication` field reflection). |

### 2.3 KW52 Claude-Completion Reconciliation & `d09cf20c..f1bff78a` Delta Status

* **Prior KW49 Tickets Remediated (`Erledigt` at `f1bff78a`)**:
  * **`ATT-10141` (`Erledigt`)** — Resolved `BANALServiceRepository` 1-Hz loop protection (`try/catch` + `rethrowIfCancellation`), `trackSessionGeneration` + `AtomicBoolean` rehydration guard, bind ref-count decrement on `bindService == false`, `unregisterAllReceivers()` in `resetForTesting`, atomic wheel-cache swaps (`wheelCacheLock` + generation), `matchesSensorData` sparkline matching + `isFinite`, `GeoUtils.isValidGpsCoordinate`, timestamp-aware Case B altitude correction, and `postValue(null)` in `clearLapEvent()`.
  * **`ATT-10142` (`Erledigt`)** — Moved `KnownLocationsRepository` HTTP/Geocoder RPCs off `KnownLocationsDB-Thread` onto `ioDispatcher`, added `source.id == target.id` self-merge guard, closed owned dispatcher on reset; fixed `RoutesRepository` Strava multi-page pagination + `paginationComplete` prune gate, `-1L` insert guards, `parseValidLatLng` / `GeoUtils.isValidGpsCoordinate`, null altitude preservation, off-Main `init` pruning, `deleteRoute` nav/climb cleanup, and `refreshMutex`.
  * **`ATT-10143` (`Erledigt`)** — Fixed `RaceResultsStore` standalone-to-workout duplicate row + `rethrowIfCancellation` error wrapping, `WorkoutSensorMergeRepository` `inTransaction` summary/cluster updates + `maxDeltaMs` window logic, `WorkoutDeletionCoordinator` `summaryDeleted` gating + `return false` propagation, and `EquipmentRepository` `setWheelSensorLinkAtomic` (`wheelLinkLock`).
  * **`ATT-10144` (`Erledigt`)** — Added `chunked(SQLITE_IN_CHUNK_SIZE)` + `hasEquipmentNames` symmetry in `BatchMetadataLoader`, finite lat/lng + series guards in `WorkoutCropExtremaRecomputer`, and persisted `START_TIME_MS` usage in `WorkoutPauseStore`.
* **Still Open (`Zu erledigen`) & Updated with KW52 Delta**:
  * **`ATT-10145` (`Zu erledigen`, `tier-b`, `5 SP`, Epic `ATT-232`)** — Updated via Jira comment with Claude Pass B `f1bff78a` findings: upward `ui.*` imports grew `7/16 -> 13/25` files (`N-01`), monoliths grew (`BANALServiceRepository` `1,412 -> 1,525` LoC; `WorkoutSensorMergeRepository` `1,008 -> 1,140` LoC; `N-02`), `EquipmentRepository` & `SportTypesRepository` still inherit `CoroutineScope`, `RoutesRepository` still exposes synchronous DB proxies (`:763-767`) and `KnownLocationsRepository` synchronous accessors (`:412-439`), and test hygiene regressed (`8/8` source-grep tests remain, reflection `25 -> 41` lines, `Thread.sleep` `1 -> 7` loops, `MultisportLapSamplesRepositoryHelper` still has 0 direct tests; `N-03`).
* **Net-New Consolidated Stability Ticket Filed (`Rule 5.1`, `Rule 3.5`)**:
  * **`ATT-11001` (`Bug`, `tier-b`, `2 SP`, Epic `ATT-235`, `Zu erledigen`)** — Fix residual `repositories/` stability & error-handling defects open at `f1bff78a`: `RoutesRepository` uncaught `launch {}` process crash (`:103, 232, 488`), `FootPodCalibrationSessionCoordinator.launchIoTask` orphan `CoroutineScope` (`:329-332`), `BANALServiceRepository.bindLocked()` missing `unbindService` on `bindService == false` (`:562-578`), and `TrainingLoadThresholdResolver` / `KnownLocationsRepository` silent `catch (_: Throwable)` error swallowing.

---

## 3. Detailed Technical Findings (`G-01` – `G-11`)

### 3.1 Critical Findings (Telemetry Freeze, Thread Starvation/Leaks, Data Loss & Sync Crashes)

#### `G-01` [Critical] — Uncaught Exceptions Permanently Kill `BANALServiceRepository`'s 1-Hz Observation Loop, Plus Rehydration Resurrection Race & Binding/Receiver Leaks
* **Location**: `BANALServiceRepository.kt:483-575`, `:612-768` (`startObservingBANALService`), `:1175-1243` (`checkAndTriggerRehydration`, `rehydrateActiveWorkoutTelemetry`), `:1379-1409` (`resetForTesting`)
* **Root Cause**:
  1. Inside `startObservingBANALService()`, `repositoryScope.launch { _serviceBinder.collectLatest { ... while (true) { ... } } }` has **zero exception handling** around `binder.*` reads (`allFilteredSensorData`, `availableSensorTypeSet`, `activeDevicesIncludingSpeedAndLocationDevices`, etc.). Any runtime exception (`DeadObjectException`, `ConcurrentModificationException`, `IllegalStateException`) kills the entire `collectLatest` coroutine permanently — even across future service rebinds — freezing all live cockpit UI telemetry until process restart.
  2. `checkAndTriggerRehydration()` performs a non-atomic check-then-act on `@Volatile Boolean isRehydrating` (instead of `AtomicBoolean.compareAndSet`). Worse, `rehydrateActiveWorkoutTelemetry()` merges `historicalTrack + _currentTrack.value` without checking a session generation or verifying that `TrackingMode` did not return to `READY` (`clearBreadcrumbs()`) while the `Dispatchers.IO` SQLite query was in flight — resurrecting cleared workout breadcrumbs, elevation profiles, and sparklines into the idle or next workout, without deduplicating overlapping points.
  3. In `bindToBANALService()`, `bindReferenceCount` is incremented at `:525` before `bindService()` (`:539`) and is never decremented if `bindService()` returns `false` or throws, permanently leaking the binding; `unbindService()` runs outside `connectionLock` (`:497`, `:570`), allowing a late unbind to detach a concurrent re-bind; and `resetForTesting()` never unregisters the 6 `BroadcastReceiver`s registered in `init` (`:416-444`), leaking receivers across Robolectric/test cycles.
* **Mapped Ticket**: **`ATT-10141`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-02` [Critical] — Blocking Network/Geocoder RPCs Starve `KnownLocationsRepository`'s Single-Threaded DB Executor + Permanent `KnownLocationsDB-Thread` OS Thread Leak
* **Location**: `KnownLocationsRepository.kt:88-90`, `:104-114`, `:120-131`, `:241-265`, `:287-336`, `:385-388`
* **Root Cause**:
  1. `KnownLocationsRepository` confines all SQLite reads/writes to a single-threaded executor (`KnownLocationsDB-Thread`). However, both `refreshDem()` (`:287-300`, Open-Meteo HTTP `elevationService.fetchElevation` + Android `Geocoder` `LocationNameResolver.resolveLocationName`) and startup `init { healLegacyNames() }` (`:307-331`, looping `LocationNameResolver.resolveLocationName` for every placeholder location) execute blocking network/IPC RPCs **inside `withContext(dbDispatcher)`**, completely starving every SQLite read/write (`loadLocations`, `addLocation`, `updateLocation`, `deleteLocation`, `mergeLocations`) during slow or offline network timeouts.
  2. Default `Executors.newSingleThreadExecutor(...).asCoroutineDispatcher()` (`:88-90`) is never closed in `cancelScopeForTesting()` (`:334`) or `resetForTesting()` (`:386`), and `resetForTesting()` does not even cancel `INSTANCE?.repositoryScope`, permanently leaking live JVM threads and background coroutines.
  3. Broad `catch (_: Throwable)` / `catch (t: Throwable)` blocks inside `init`, `reconcileHitCounts()`, and `healLegacyNames()` swallow `CancellationException`; `mergeLocations()` omits a `source.id != target.id` guard and unconditionally returns `true`.
* **Mapped Ticket**: **`ATT-10142`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-03` [Critical] — `RoutesRepository` Sync Data-Loss & Crash Bugs: Single-Page Strava Fetch (`per_page=100`) Prunes Routes #101+, Unchecked `-1L` Insert Orphans Climbs, Main-Thread `init` SQLite I/O & Unsafe Stream JSON Parsing
* **Location**: `RoutesRepository.kt:122-127`, `:160-189`, `:194-266`, `:377-388`, `:410-556`, `:587-638`
* **Root Cause**:
  1. `syncRoutesFromStrava()` fetches strictly page 1 (`GET .../routes?per_page=100`, `:433`) without pagination and then calls `routesDb.pruneOrphanStravaRoutes(activeExtIds)` (`:544`) — silently deleting cached Strava routes #101+ for athletes with >100 routes.
  2. Neither `insertRoute()` (`:242`) nor `syncRoutesFromStrava()` (`:521`) checks `newId == -1L`, propagating `id = -1L` into `WorkoutClusterEngine.learnFromRoute()`, `updateRouteSummary()`, and `ClimbDetector.detectClimbs(..., routeId = -1L)` (inserting orphan climbs with `route_id = -1`). Additionally, `deleteRoute()` (`:385-388`) neither clears `_activeNavigatedRouteId` when the actively navigated route is deleted nor cleans up associated climbs.
  3. `fetchRouteStreams()` (`:626-635`) indexes `latLngStream.data[i].jsonArray` (`coords[0].jsonPrimitive.double`, `coords[1].jsonPrimitive.double`) without length, `JsonNull`, `isFinite()`, or Null-Island guards (crashing sync on malformed stream points) and re-calls `StravaHelper.getRefreshedAccessToken()` on every route in the loop (`:588`); polyline fallback (`:501`) substitutes `altitude = 0.0` instead of `null`.
  4. `init {}` (`:124`) and `pruneExpiredRoutes()` (`:227`) run synchronous SQLite `DELETE` on the caller/Main thread; 11 suspend methods hardcode `withContext(Dispatchers.IO)` ignoring injected `ioDispatcher` (`:74`); `insertRoute`/`syncRoutesFromStrava` bypass injected `climbsDb` via `ClimbsDatabaseManager.getInstance(context)` (`:258`, `:536`); 7 `catch` blocks swallow `CancellationException`; and unserialized `refreshRoutes()` (`:182-189`) allows out-of-order overwrites of `_allRoutes` while issuing N+1 `TuningPreferencesDataStore` reads in `enrichRouteWithClimbs()` (`:162`).
* **Mapped Ticket**: **`ATT-10142`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

---

### 3.2 Major Findings (Concurrency, Persistence Atomicity, Data Integrity, Architecture & Tests)

#### `G-04` [Major] — Non-Atomic Wheel-Cache Swaps, Sparkline Hash-Only Matching, Null-Island GPS, Altitude Case B & iTPMS Concurrency Gaps
* **Location**: `BANALServiceRepository.kt:347`, `:680-686`, `:771-797`, `:925-960`, `:1110-1162`; `ItpmsSessionCoordinator.kt:187`, `:204-206`, `:419-438`, `:554-556`
* **Root Cause**:
  1. `refreshWheelPositionsCache()` calls `clear(); putAll(...)` on `cachedScopedWheelPositions` and `cachedActiveWheelPositions` (`:939-955`), creating an empty-map window where concurrent `onDualWheelClockTick` calls fail `resolveCachedWheelPosition` and break dual-wheel iTPMS segments; concurrent refreshes lack a monotonic generation guard (same in `refreshActiveSportTypeId`, `:771-797`); and `catch (t: Throwable)` (`:956`) swallows `CancellationException`.
  2. Live GPS ingestion (`:681`) accepts `NaN`/`Infinity` and Null-Island `(0.0, 0.0)` coordinates (`coding_standards.md §5.9`); `updateSparklineBuffers()` (`:1120-1124`) matches solely on 32-bit `Objects.hash(...)` without field equality checks and lacks `numericVal.isFinite()`; `applyRetroactiveAltitudeCorrection()` Case B (`:1152-1159`) ignores `t0Ms`/`t1Ms` and linearly shifts all path points from index 0; `clearLapEvent()` (`:347`) calls main-thread-only `_lapEvent.value = null` while `:341` uses `postValue`.
  3. `ItpmsSessionCoordinator.loadAndApplyBaseline()` (`:555`) swallows `CancellationException` inside `runCatching { withContext(...) }`; `persistConvergedCircumferences()` (`:426`) clears pending snapshots before DB persistence succeeds (losing converged circumferences on failure or unresolved equipment); `processSingleWheelGnssTick` / `processDualWheelTick` omit `isFinite()` checks on `dist`/`fDist`/`rDist`.
* **Mapped Ticket**: **`ATT-10141`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-05` [Major] — `WorkoutSensorMergeRepository` Non-Transactional 72-Scan Summary Recomputation, `0L` Null-Timestamp False-Match Bug & Cross-DB Cluster Lock Bypass
* **Location**: `WorkoutSensorMergeRepository.kt:374`, `:518-663`, `:670-704`, `:717-769`, `:813-817`
* **Root Cause**:
  1. `recomputeMergedSummaries()` executes the `WorkoutSummaries` update (`:609`), up to `24 × 3 = 72` full-table scans via `samplesManager.calcExtremaValue()` paired with individual non-transactional `updateExtremaValue()` writes (`:628-642`), spatial extrema writes (`:648-654`), and `saveAccumulatedSensorTypes()` (`:659`) completely outside a SQLite transaction — risking half-committed summaries on crash and heavy O(sensors × rows) I/O.
  2. `queryClosestWindowTarget()` (`:813-817`) assigns `delta = 0L` whenever `targetMs == null || candidateMs == null`, causing rows with unparseable timestamps to score as exact 0 ms matches and beat genuine candidates.
  3. `assignClusterPreservingMetadata()` (`:670-704`) mutates `WorkoutSummaries.db` and `RouteClusters.db` (`hitCount`, `previewPaths`) without a transaction or `WorkoutClusterEngine`'s `clusterLock`, racing with concurrent cluster mutations.
  4. `applyMergedSamplesAtomically()` (`:374`) binds raw `Double` without `isFinite()`; `recomputeMergedSummaries()` (`:652`) omits `maxDisp.isFinite()`; `invalidateDerivedFileExportsPreservingCommunityStatus()` uses broad `catch (_: Throwable)` including an empty catch block (`:764`).
* **Mapped Ticket**: **`ATT-10143`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-06` [Major] — `RaceResultsStore.upsertRaceResult` Duplicate-Row Data Bug on Standalone-to-Workout Linking & Uncaught Persistence Exceptions
* **Location**: `RaceResultsStore.kt:69-110`
* **Root Cause**: When an existing standalone historical race entry (`id > 0L, workoutId == null`) is linked to a workout (`raceResult.copy(workoutId = X)`), `upsertRaceResult()` enters `if (linkedWorkoutId != null)` (`:75`), queries strictly `WHERE workout_id = X` (`:79`), finds no row (`existingId = -1L`), and calls `db.insertOrThrow(...)` (`:96`) — inserting a **duplicate row** while leaving the original standalone row (`workout_id IS NULL`) orphaned in `RaceResults`. Furthermore, `upsertRaceResult()` is the only method in `RaceResultsStore` lacking `try/catch` around SQLite writes (`insertOrThrow`), inconsistent with the defensive error contract of all other methods.
* **Mapped Ticket**: **`ATT-10143`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-07` [Major] — Non-Atomic Multi-Store Mutations & Partial Cascade Aborts in `WorkoutDeletionCoordinator` and `EquipmentRepository`
* **Location**: `WorkoutDeletionCoordinator.kt:65-153`, `:180-225`; `EquipmentRepository.kt:179-205`, `:235-240`, `:365-375`
* **Root Cause**:
  1. `WorkoutDeletionCoordinator` ignores `summariesManager.deleteWorkout(workoutId)`'s boolean return value and unconditionally returns `true` (`:104`, `:152`); `lapsDatabaseManager.deleteWorkout()` (`:182`) and `samplesManager.deleteWorkout()` (`:208`) are unguarded so an exception after `:181` aborts mid-cascade (skipping `ExportStatus`, `StravaUpload`, `PolarRawTelemetryPruner`, cluster sync, cache eviction, and `WorkoutMutationEvent.Deleted` after the summary row is already gone). Gating `:196` on `ExportStatusDatabaseManager.isValidFileBaseName(fileBaseName)` skips deleting `WorkoutSamples` and `StravaUpload` for legacy filenames failing strict validation, and 8 `catch (t: Throwable)` blocks mask `Error`s.
  2. `EquipmentRepository.setWheelSensorLink()` (`:179-205`) reads existing positions then issues two separate DB writes (`updateDeviceLinkWheelPosition` + `setDeviceLink`) without a transaction/lock (TOCTOU race allowing duplicate `FRONT`/`REAR` assignments); `deleteEquipment()` (`:235-240`) spans 3 stores non-atomically and omits `notifyCircumferenceHistoryChanged(equipmentId)`; `resetForTesting()` (`:365-375`) is unsynchronized, never cancels `job` (`SupervisorJob`), and never resets `_isSyncing`.
* **Mapped Ticket**: **`ATT-10143`** (`Bug`, `tier-a`, `5 SP`, Epic `ATT-235`)

#### `G-08` [Major] — `BatchMetadataLoader` Single-vs-Batch Asymmetry (`§2.1`) & Unchunked `IN (...)`, `WorkoutCropExtremaRecomputer` Null-Island/`NaN` Gaps, and `WorkoutPauseRepository` / `WorkoutPauseStore` Issues
* **Location**: `BatchMetadataLoader.kt:86-188`, `:260-293`; `WorkoutCropExtremaRecomputer.kt:176-178`, `:265`; `WorkoutPauseRepository.kt:186-222`; `WorkoutPauseStore.kt:88-106`
* **Root Cause**:
  1. `BatchMetadataLoader.loadForSingleWorkout()` (`:153-188`) omits 4 of 9 maps (`sportTypes`, `equipmentNames`, `locationNames`, `athleteMetrics`) populated by `loadForSnapshots()`, breaking single-vs-batch mapping symmetry (`§2.1`); `loadForSnapshots()` passes unchunked `chunkIds`/`chunkNames`/`chunkClusterIds` into SQLite `IN (...)` queries (`> 999` bind-limit crash on `StravaUploadDbHelper` & `LapsDatabaseManager`, complementing `ATT-10138`); `resolveEffectiveFtp`/`resolveEffectiveWeight` omit `entry.value.isFinite()` (`Double.POSITIVE_INFINITY.roundToInt()` yields `Int.MAX_VALUE`); `safeCall` (`:290`) swallows `Throwable`.
  2. `WorkoutCropExtremaRecomputer.Cols.latLng()` (`:265`) accepts Null-Island `(0.0, 0.0)` and `NaN`/`Infinity` coordinates (`§5.9`); `readRow()` (`:176-178`) appends unfiltered `NaN`/`Infinity` values to `speedList`/`hrList`/`powerList` consumed by `PowerPhysiologyCalculator` / `PowerHrDynamicsCalculator`.
  3. `WorkoutPauseRepository.loadSamplesForWorkout()` (`:186`) runs `SELECT *` across all ~30+ sensor columns when only 6 columns are read and omits `isFinite()` validation on `latitude`/`longitude`/`distanceM`; `WorkoutPauseStore.closePause()` (`:88-106`) trusts caller-supplied `startTimeMs` instead of persisted `START_TIME_MS` when computing `DURATION_SEC`.
* **Mapped Ticket**: **`ATT-10144`** (`Bug`, `tier-b`, `3 SP`, Epic `ATT-235`)

#### `G-09` [Major] — Upward Architectural Layer Inversions (7 `repositories/` Files Importing `ui.*`), Monoliths (>1,000 LoC), Unconfined DB Bypasses & `CoroutineScope` Inheritance Anti-Pattern
* **Location**:
  * Upward `ui.*` imports (7/16 files): `BANALServiceRepository.kt:58-60, 274, 749, 753, 1223, 1231`, `BANALServiceModels.kt:25`, `ItpmsSessionCoordinator.kt:32, 35, 284` (plus hardcoded `Locale.US` UI alert formatting), `BatchMetadataLoader.kt:36`, `RaceResultsStore.kt:27`, `RoutesRepository.kt:40`, `WorkoutDeletionCoordinator.kt:37-40`.
  * §2.5 & Thread-Confinement bypasses: `KnownLocationsRepository.kt:338-362` (4 synchronous unconfined getters returning raw `KnownLocationsDatabaseManager.MyLocation` entities, violating `KnownLocationsDB-Thread` confinement); `RoutesRepository.kt:645-658` (`runInTransaction` calling `routesDb.getDatabase()` + raw sync DB proxies).
  * Monoliths & `CoroutineScope` inheritance: `BANALServiceRepository.kt` (1,412 LoC) and `WorkoutSensorMergeRepository.kt` (1,008 LoC) exceed 1,000 LoC; `EquipmentRepository.kt:46` and `SportTypesRepository.kt:45` implement `CoroutineScope` directly with unused/uncancelled `SupervisorJob()`s.
* **Mapped Ticket**: **`ATT-10145`** (`Verbesserung`, `tier-b`, `5 SP`, Epic `ATT-232`)

#### `G-10` [Major] — Severe Test Validity Violation (`§5.4` Source-Grep Suite), Uncovered Stores/Coordinators, Flaky `Thread.sleep`, Reflection Coupling & Kover Governance Gap
* **Location**:
  * **§5.4 Source-Grep Anti-Pattern**: `BANALServiceRepositoryTest.kt:54-200` — all **8/8 `@Test` methods** read source files with `File.readText()` and assert literal substrings (`content.contains(...)`) without executing a single line of production code while claiming coverage of `TST-TRK-049.1/2`, `TST-TRK-080.1/2/4`, and `TST-MAP-047`.
  * **Direct Unit Test Blind Spots**: Zero dedicated unit suites in `repositories/` for `RaceResultsStore` (missing `G-06`), `SportTypesRepository`, `WorkoutDeletionCoordinator`, `WorkoutSensorMergeRepository`, and `MultisportLapSamplesRepositoryHelper`.
  * **Test Hygiene & Resource Leaks**: `KnownLocationsRepositoryTest.kt:63-65` leaks a single-thread `ExecutorService` per test method (`testDispatcher.close()` omitted in `@After`); `BANALServiceRepositoryHotpathTest.kt:140` uses `Thread.sleep(2)`; **8 of 18 test files** rely on **43 private-field reflection calls** (`getDeclaredField`/`isAccessible`).
  * **Kover Governance Gap**: `com.atrainingtracker.trainingtracker.repositories` is absent from weekly Kover `critical_packages`.
* **Mapped Ticket**: **`ATT-10145`** (`Verbesserung`, `tier-b`, `5 SP`, Epic `ATT-232`)

---

### 3.3 Minor Findings (Static Analysis Debt & Code Hygiene)

#### `G-11` [Minor] — Detekt Baseline Debt (140 Entries), Unchecked Cast, Locale-Dependent Timestamp Persistence & Minor Query/SQL Hygiene
* **Location**:
  * `app/detekt-baseline.xml`: 140 baselined findings across `repositories/` (`MaxLineLength` 52, `MagicNumber` 29, `CyclomaticComplexMethod` 10, `NestedBlockDepth` 9, `ReturnCount` 9, `TooGenericExceptionCaught` 9, `LongMethod` 7, `ComplexCondition` 4, `LongParameterList` 3, `NewLineAtEndOfFile` 3, `MayBeConst` 2, `LargeClass` 1, `LoopWithTooManyJumpStatements` 1, `TooManyFunctions` 1).
  * `EquipmentRepository.kt:55`: unchecked cast `as List<EquipmentDbHelper.EquipmentData>`.
  * `RoutesRepository.kt:547`: locale-dependent `DateFormat.getDateTimeInstance().format(Date())` persisted into `SharedPreferences`.
  * `SportTypesRepository.kt:100-105, 153-164`: `isIndoorSportType(sportId)` issues 3 separate SQLite queries for one sport ID; `isIndoorName` covers EN/DE keywords only.
  * `MultisportLapSamplesRepositoryHelper.kt:77, 113-139`: `catch (t: Throwable)` in `queryLastFiniteAltitude`; unquoted `$table` identifier interpolation in `applyTransitionWindowsToTable`.
* **Mapped Ticket**: **`ATT-10145`** (`Verbesserung`, `tier-b`, `5 SP`, Epic `ATT-232`)

---

### 3.4 Pass B Blind Audit (`Claude Sonnet 5.5 High`, `MODEL_PLACEHOLDER_M405`), Reconciliation & Adjudication

* **Pass B Blind Metadata**: `conv_id = 9362eb85-de2b-4399-aa8c-5054c1a16247`, `model = claude-sonnet-5-5-high`, `planModel = MODEL_PLACEHOLDER_M405`, audited all 16 production files (6,746 LoC) + 18 unit test files (6,383 LoC) at `d09cf20c` plus delta check against `f1bff78a` (`HEAD`, 25 prod files / 10,512 LoC; 27 test files / 12,350 LoC).
* **Blind Pass B Tally (`d09cf20c`)**: `0 Critical`, `20 Major` (`C-01`–`C-05`, `C-15`–`C-17`, `C-19`–`C-27`, `C-34`–`C-36`), `16 Minor` (`C-06`–`C-13`, `C-18`, `C-28`–`C-33`, `C-37`), `1 Positive Control` (`C-14`: 0 `Cursor`/`SQLiteStatement` leaks across scope).
* **Unique Blind Catches (`Net-New B` vs Pass A at `d09cf20c`)**:
  * `C-03`: Uncaught `launch {}` blocks without `CoroutineExceptionHandler` in `RoutesRepository` (`:93, 183, 399` -> still open at `f1bff78a` `:103, 232, 488` $\to$ **`ATT-11001`**).
  * `C-05` (part): Missing `unbindService` call after `bindService(...)` returns `false` (`BANALServiceRepository:523-550` $\to$ still open at `f1bff78a:562-578` $\to$ **`ATT-11001`**).
  * `C-07`: Uncancelled `refreshActiveSportTypeId` jobs & stale-publish TOCTOU (`BANALServiceRepository:771-797`, resolved at `f1bff78a:812, 827`).
  * `C-08` (part): Undocumented synchronous caller-thread SQLite/SharedPreferences I/O in `ItpmsSessionCoordinator.persistConvergedCircumferences`/`persistLearnedDeviceBaselines` (`:410-460`) and unpruned generation maps (`:78-81`).
  * `C-12`: `cachedRehydrationSamples` retaining full active workout sample list (`BANALServiceRepository:107, 1213, 1230`).
  * `C-18`: Production test seams (`SDK_INT == 0`, `@VisibleForTesting` mutators, `testOverride`) alongside hard-coded `Dispatchers.IO` & `ClimbsDatabaseManager.getInstance` DI bypasses.
  * `C-19` (part): 2xx null response body coerced to `"[]"` then pruning all Strava routes (`RoutesRepository:447, 544`, resolved at `f1bff78a`).
  * `C-24` (part): Bulk `deleteOldWorkoutsCascade` loop lacking per-item error isolation (`WorkoutDeletionCoordinator:125-151`).
  * `C-27`: Inconsistent sentinel contracts (`-1L` vs `null` vs `false` vs throwing) across `BatchMetadataLoader`, `RaceResultsStore`, `WorkoutPauseStore`.
  * `C-30` (part): `WorkoutPauseStore.closePause` floors duration at 1s (`:94`) while `pruneOrClampSinglePause` (`:201`) deletes `< 1s` pauses (`f1bff78a:112, 161` minor inconsistency logged); `closeOpenPauseRows` lacks `END_TIME_MS IS NULL`.
  * `C-36` (part): `ItpmsSessionCoordinator` had zero direct tests at `d09cf20c` (closed by `ItpmsSessionCoordinatorResilienceTest` at `f1bff78a`).
* **Net-New Defects Spotted at `f1bff78a` (`HEAD`)**:
  * `N-01` [Major]: Layer inversion expanded (`7/16 -> 13/25` files importing `ui.*` / `banalservice.ui.*`, incl. `BanalServiceLifecycleCoordinator`, `StoppingWorkoutStateCoordinator`, `NonCausalAutoPauseSampleStore`, `WorkoutPolarBackfillAdapter`, `TrainingLoadThresholdResolver`, `PowerMeterControlRepository`) $\to$ **`ATT-10145`** updated.
  * `N-02` [Major]: Monoliths grew (`BANALServiceRepository` `1,412 -> 1,525` LoC; `WorkoutSensorMergeRepository` `1,008 -> 1,140` LoC) $\to$ **`ATT-10145`** updated.
  * `N-03` [Major]: Test hygiene regressed (reflection `25 -> 41` lines; `Thread.sleep` `1 -> 7` polling loops in `ResilienceTest`; 8 source-grep tests remain) $\to$ **`ATT-10145`** updated.
  * `N-04` [Minor/Stability]: `FootPodCalibrationSessionCoordinator.kt:329-332` (`launchIoTask`) allocates orphan `CoroutineScope(SupervisorJob() + ioDispatcher)` when `observerScope == null` $\to$ **`ATT-11001`**.
  * `N-05` [Minor/Stability]: `TrainingLoadThresholdResolver.kt:88, 114, 118, 161, 166, 308` silently catches `Throwable`/`Exception` with zero logging $\to$ **`ATT-11001`**.
  * `N-06` [Minor]: `NonCausalAutoPauseSampleStore.kt:73-74` couples private `DbContext` (`SQLiteDatabase`) and `ui.aftermath.WorkoutRepository.LiveSampleFailureCallback` in a 540-LoC class (logged in `ATT-10145` / architectural note).
  * `N-07` [Major/Stability]: Residual bare `launch {}` without `CoroutineExceptionHandler` in `RoutesRepository.kt:103, 232, 488` $\to$ **`ATT-11001`**.
  * `N-08` [Minor]: `ItpmsSessionCoordinator.kt:36` still imports `ui.WorkoutNavigationEvents` and formats UI strings with `R.string` / `Locale.US` (tracked in `ATT-10145`).

#### Cross-Vendor Severity Conflict Adjudication & Factual Corrections (`ATT-10131`)

| Topic / Finding | Pass A (Gemini) | Pass B (Claude) | Adjudicated Verdict | Technical Rationale & `f1bff78a` Status |
| :--- | :---: | :---: | :---: | :--- |
| **`G-01` / `C-01` 1-Hz observation loop death** | Critical | Major | **Critical (Retained)** | Live cockpit freezes silently for the remainder of the process while `BANALService` keeps recording; combined with rehydration resurrection & bind ref-count leak (`G-01`), Critical severity is retained. **Resolved (`ATT-10141`, `f1bff78a`)**. |
| **`G-02` / `C-04` DB-thread starvation** | Critical | Major | **Major (Adjudicated Down)** | Causes UI/DB latency and stalls, not silent data corruption or process crash. **Network starvation resolved (`ATT-10142`); sync accessors remain (`ATT-10145`)**. |
| **`G-03` / `C-03, C-19..C-22` Routes composite** | Critical | Major (per item) / Critical (composite) | **Critical (Composite)** | Malformed Strava stream JSON crashes the process via uncaught `launch` (`C-21` + `C-03`), and `per_page=100` + `pruneOrphanStravaRoutes` deletes routes #101+ (and null body wipes cache). **Sync/pagination/JSON bugs resolved (`ATT-10142`); bare `launch {}` remains (`ATT-11001`)**. *(Factual correction: only 2 `catch` blocks at `:163, :281` wrapped suspend points at `d09cf20c`, not 7.)* |
| **`G-05` / `C-31` `0L` null-timestamp delta** | Major (in `G-05`) | Minor | **Major (Tx) / Minor (`0L` tie-break)** | Non-transactional 72-scan summary recompute is **Major** (`C-25`), whereas `0L` null-timestamp delta (`:813-817`) only affects tie-breaking inside the SQL `±180s` window (**Minor**). **Resolved (`ATT-10143`)**. |
| **`G-08` / `C-28` `IN (...)` >999 bind-limit claim** | Major | Minor | **Minor (Factual Correction)** | `StravaUploadDbHelper` (`:322-336`) and `LapsDatabaseManager` (`:307-342`) already chunked at 500 at `d09cf20c`; `WorkoutSummariesDatabaseManager` interpolated literal IDs (not bind variables), so it was a SQL-length smell rather than a 999 bind crash. **Chunking standardized in `ATT-10144`**. |
| **`G-11` unquoted `$table` interpolation** | Minor | Withdrawn | **Withdrawn** | `WorkoutSamplesDatabaseManager.getTableName()` (`:1322-1341`) already escapes quotes and wraps `$table` in `"..."`. |

---

## 4. Complete Finding-to-Ticket Traceability Matrix (100% Mapped)

| Finding ID | Severity (Adjudicated) | Primary Subsystem / File(s) | Gemini Pass A (`d09cf20c`) | Claude Pass B (`d09cf20c` / `f1bff78a`) | Mapped Jira Ticket & Status (`f1bff78a`) | Risk Tier / SP |
| :--- | :---: | :--- | :---: | :---: | :--- | :---: |
| `G-01` | **Critical** | `BANALServiceRepository.kt` (1-Hz loop, rehydration, binding/receivers) | Found | Confirmed + Expanded (`C-01, C-05, C-06, C-11`) | **`ATT-10141`** (`Erledigt`; residual `unbindService` $\to$ **`ATT-11001`**) | `tier-a` / 5 SP |
| `G-02` | **Major** *(adj. from Critical)* | `KnownLocationsRepository.kt` (DB-thread starvation, executor leak) | Found | Confirmed (`C-04, C-13`) | **`ATT-10142`** (`Erledigt`; `catch(Throwable)` $\to$ **`ATT-11001`**) | `tier-a` / 5 SP |
| `G-03` | **Critical** *(composite)* | `RoutesRepository.kt` (Strava pagination, `-1L` insert, init I/O, JSON, bare `launch`) | Found | Confirmed + Expanded (`C-03, C-19..C-22, C-27`) | **`ATT-10142`** (`Erledigt`; bare `launch` $\to$ **`ATT-11001`**) | `tier-a` / 5 SP |
| `G-04` | **Major** | `BANALServiceRepository.kt`, `ItpmsSessionCoordinator.kt` | Found | Confirmed (`C-02, C-08, C-10, C-23`) | **`ATT-10141`** (`Erledigt`) | `tier-a` / 5 SP |
| `G-05` | **Major** *(tx)* / **Minor** *(`0L`)* | `WorkoutSensorMergeRepository.kt` | Found | Confirmed (`C-25, C-31`) | **`ATT-10143`** (`Erledigt`) | `tier-a` / 5 SP |
| `G-06` | **Major** | `RaceResultsStore.kt` | Found | Net-New A + `C-27` contract | **`ATT-10143`** (`Erledigt`) | `tier-a` / 5 SP |
| `G-07` | **Major** | `WorkoutDeletionCoordinator.kt`, `EquipmentRepository.kt` | Found | Confirmed + Expanded (`C-24, C-26`) | **`ATT-10143`** (`Erledigt`) | `tier-a` / 5 SP |
| `G-08` | **Minor** *(adj. from Major)* | `BatchMetadataLoader.kt`, `WorkoutCropExtremaRecomputer.kt`, `WorkoutPauseRepository.kt`, `WorkoutPauseStore.kt` | Found | Confirmed + Corrected (`C-28..C-30`) | **`ATT-10144`** (`Erledigt`; 1s floor minor logged) | `tier-b` / 3 SP |
| `G-09` | **Major** | `ui.*` imports (`7/16 -> 13/25`), monoliths, `KnownLocations`/`Routes`/`Equipment`/`SportTypes` | Found | Confirmed + Expanded (`C-09, C-15..C-18, N-01, N-02, N-06, N-08`) | **`ATT-10145`** (`Zu erledigen`, updated) | `tier-b` / 5 SP |
| `G-10` | **Major** | `BANALServiceRepositoryTest.kt` (§5.4), missing suites, `Thread.sleep`, reflection, Kover floor | Found | Confirmed + Expanded (`C-34..C-37, N-03`) | **`ATT-10145`** (`Zu erledigen`, updated) | `tier-b` / 5 SP |
| `G-11` | **Minor** | 140 Detekt baseline entries, `EquipmentRepository`, `RoutesRepository`, `SportTypesRepository`, `MultisportLapSamplesRepositoryHelper` (`$table` withdrawn) | Found | Confirmed (`C-17, C-32, C-33`; `$table` corrected) | **`ATT-10145`** (`Zu erledigen`) | `tier-b` / 5 SP |
| `N-04, N-05, N-07, C-05` | **Major** *(stability)* | `RoutesRepository` uncaught `launch`, `FootPodCalibrationSessionCoordinator` orphan scope, `BANALServiceRepository` `bindService(false)` unbind, `TrainingLoadThresholdResolver` silent `catch` | — | **Net-New B / Open at `f1bff78a`** | **`ATT-11001`** (`Zu erledigen`, newly filed under `ATT-235`) | `tier-b` / 2 SP |

* **Unmapped Findings**: **0** (100% of Pass A and Pass B findings are traced to Jira tickets or explicitly adjudicated/withdrawn).
* **Follow-Up Rotation**: `repositories/` is now promoted to **`AUDITED`** in `docs/engineering/code_reviews/coverage_matrix.md`; `NEXT` advances to `ui/tracking/` (`AUDITED_GEMINI_ONLY`, `2026-12-05`).
