# Living Test Specification: Post-Workout Analytics & Periods

**Document ID**: `DOC-TST-PERIODS`  
**Version**: 1.0.154  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Reviewed (delta since d05af810)  

**Domain**: `aftermath_periods`  
**Prefixes**: `PER`, `PERF`, `RAD`, `SPT`  
**Scope**: Post-workout analytics, period statistics, zone distributions, graphs and visual scrubbers.  
**Total Tests**: 105

---

### TST-PERF-001: **Heatmap Memory Scalability** [Verified]
- **Requirement(s)**: `REQ-MAP-017`
- **Component**: `PeriodMapUtils.kt`, `PeriodsRepository.kt`, `PolylineHeatmapTileProvider.kt`, `PeriodVertexBudgetTest.kt`, `PeriodsRepositoryMemoryTest.kt`, `MapPolylineMemoryStabilityTest.kt`
- **Jira**: ``ATT-319``
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Test Description**: Given 500+ historical workouts with multi-vertex polylines, verify `PeriodsRepository.enrich` clears eager `workoutIdToPathMap` and caps summary thumbnails at `MAX_SUMMARY_THUMBNAIL_TRACKS` (8), `PeriodMapUtils.prepareCardMapPreview` bounds the LRU preview cache to 64 entries, and `simplifyPathMapToBudget` constrains total card (`<= 2,000`, `MAX_CARD_MINI_MAP_VERTICES`) and detail (`<= 8,000`, `MAX_DETAILED_MAP_VERTICES`) heatmap vertices.

### TST-PERF-002: **Cluster Detail Loading Speed** [Verified]
- **Requirement(s)**: `REQ-PER-001`
- **Component**: `WorkoutClustersViewModel.kt`, `WorkoutClustersViewModelTest.kt`
- **Jira**: ``ATT-362``
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Given a cluster with > 30 recorded workouts, verify `WorkoutClustersViewModel.selectCluster(cluster)` immediately transitions `ClusterMapState.isLoading = true`, asynchronously populates `tracks`, decoded `heatmapPaths`, and `memberMarkers`, clears `isLoading = false` upon completion, and cancels superseded jobs on rapid re-selection.

### TST-PERF-003: **Initial Cluster Loading Progress** [Verified]
- **Requirement(s)**: `REQ-PER-003`
- **Component**: `WorkoutClusterRepository.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterRepositoryTest.kt`, `WorkoutClustersViewModelTest.kt`
- **Jira**: ``ATT-366``
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Given an empty or un-enriched cluster store (`previewPaths.isEmpty()`), verify `WorkoutClusterRepository.refreshClusters()` emits `MigrationStatus` loading/healing/enrichment progress updates propagated through `WorkoutClustersViewModel.migrationStatus` and resets `migrationStatus` to `null` upon completion.

### TST-PERF-004: **Incremental Period Visibility** [Verified]
- **Requirement(s)**: `REQ-PER-001`, `REQ-DAT-003`
- **Component**: `PeriodsRepository.kt`, `PeriodReactiveProjectionTest.kt` (superseding decommissioned `PeriodSummariesDbTest.kt` per `ATT-8131`)
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodReactiveProjectionTest.kt::PeriodReactiveProjectionTest::testReactiveProjection_5000WorkoutsCompletesQuicklyInMemory_TST_PER_056_2`
- **Jira**: ``ATT-374``
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Given finished workouts spanning multiple months, verify `PeriodsRepository.resyncAllPeriods()` commits transactions per month bucket and emits intermediate growing `_groupedPeriods` snapshots alongside `Syncing [Month]` `MigrationStatus` updates prior to final year rollup.

### TST-PERF-005: **Dual-Phase Sync Efficiency** [Verified]
- **Requirement(s)**: `REQ-PER-004`
- **Component**: `PeriodsRepository.kt`, `PeriodReactiveProjectionTest.kt` (superseding decommissioned `PeriodSummariesDbTest.kt` per `ATT-8131`)
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodReactiveProjectionTest.kt::PeriodReactiveProjectionTest::testPeriodSummariesDatabaseManagerExcised_andRegistryExcludesIt_TST_PER_056_1`
- **Jira**: ``ATT-380``
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Verify `PeriodsRepository.resyncAllPeriods()` emits monotonic dual-phase `MigrationStatus` updates: Phase 1 (`Reading` progress `0..1f`) transitions strictly into Phase 2 (`phase1Finished = 1.0f` + `Syncing [Month]` -> `Finalizing 0.99f` -> `null`) without regressing to Phase 1, while `_groupedPeriods` grows after each month update.

### TST-PERF-006: **Multi-Phase Progress Feedback** [Verified]
- **Requirement(s)**: `REQ-PER-005`
- **Component**: `MigrationStatus.kt`, `PeriodsTabsScreen.kt`, `PeriodsProgressAndEmptyStateUiTest.kt`
- **Jira**: ``ATT-383``
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**: Using `createComposeRule()` with `isPlayServiceAvailable = false` (isolated from Play Services `GoogleMap`), verify `PeriodsTabsScreen` renders the `MigrationStatus` card displaying `title`, Phase 1/2 formatted labels (`migration_phase_label`), distinct active/completed progress bar `ProgressBarRangeInfo` semantics (`1.0f` vs `0.45f`), and hides the card when `migrationStatus == null`.

### TST-PERF-007: **Workout Cluster Migration Progress** [Verified]
- **Requirement(s)**: `REQ-PER-006`
- **Component**: `WorkoutClusterRepository.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClustersTabsScreen.kt`, `WorkoutClusterRepositoryTest.kt`, `WorkoutClustersViewModelTest.kt`
- **Jira**: ``ATT-393``
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Verify `WorkoutClusterRepository.recalculateClustersWithProgress()` and `WorkoutClustersViewModel.recalculateClusters()` emit multi-phase `MigrationStatus` updates (Phase 1 route grouping -> Phase 1 `1.0f` + Phase 2 metadata enrichment -> `null`), toggle `isRecalculating`, and emit `recalculationFinished`.

### TST-PERF-008: **Reactive Period Detail Verification** [Verified]
- **Requirement(s)**: `REQ-PER-007`
- **Component**: `PeriodsViewModel.kt`, `PeriodsRepository.kt`, `PeriodsViewModelTest.kt`
- **Jira**: ``ATT-442``
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Given a `PeriodSummary` opened via `PeriodsViewModel.showPeriodMap(summary)` while background rollup is incomplete (empty/partial `workoutIdToPolylineMap`), verify `mapState.isLoading` sets `true` and reactively hydrates all in-range `tracks` and `workoutIdToHeatmapPathMap` directly via `periodsRepo.getWorkoutsForRange(...)`.

### TST-PERF-009: **Silent Cluster Refresh** [Verified]
- **Requirement(s)**: `REQ-PER-006`
- **Component**: `WorkoutClusterRepository.kt`, `WorkoutClusterRepositoryTest.kt`
- **Jira**: ``ATT-441``
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Verify `WorkoutClusterRepository.refreshClusters(forceShowProgress = false)` leaves `migrationStatus` strictly `null` when persisted `previewPaths` already exist (silent revisit), while `recalculateClustersWithProgress()` and `refreshClusters(forceShowProgress = true)` actively emit non-null `MigrationStatus`.

### TST-PERF-010: **Persistent Previews Audit** [Verified]
- **Requirement(s)**: `REQ-PER-006`
- **Component**: `WorkoutClusterRepository.kt`, `WorkoutClusterDatabaseManager.kt`, `WorkoutClusterPreviewPersistenceTest.kt`
- **Jira**: ``ATT-441``
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Using Robolectric real SQLite (`@Config(sdk = [34], application = Application::class)`), verify `WorkoutClusterRepository.refreshClusters()` persists enriched `previewPaths` to SQLite so a subsequent repository reload/simulated restart finds `previewPaths.isNotEmpty()` and refreshes silently (`migrationStatus == null`).

### TST-PER-009: **Precise Sport Filtering** [Verified]
- **Requirement(s)**: `REQ-PER-008`
- **Component**: `PeriodsFragment.kt`, `WorkoutSummariesListFragment.kt`, `WorkoutSummariesViewModel.kt`, `WorkoutSummariesViewModelFilterTest.kt`, `PeriodsNavigationFilterTest.kt`
- **Jira**: ``ATT-459``
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Verify `WorkoutSummariesViewModel.getFilteredWorkouts(bSportType, startTimeS, endTimeS)` restricts emitted workouts strictly to matching `BSportType` AND `[startTimeS, endTimeS]` temporal bounds, and verify `PeriodsFragment.startWorkoutSummaryList(periodSummary, bSportType)` attaches exact `ARG_BSPORT_TYPE`, `ARG_START_S`, `ARG_END_S` bundle arguments to `WorkoutSummariesListFragment`.

### TST-PER-010: **Heatmap Toggle Removal** [Verified]
- **Requirement(s)**: `REQ-UI-120`
- **Component**: `PeriodsTabsScreen.kt`, `PeriodMapScreen.kt`, `PeriodsViewModel.kt`, `PeriodsProgressAndEmptyStateUiTest.kt`, `PeriodsViewModelTest.kt`
- **Jira**: ``ATT-460``
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**: Verify via Robolectric Compose UI semantics (`PeriodsTabsScreen` isolated from `GoogleMap`) that no interactive `Whatshot`/heatmap toggle control exists in the header bar while only canonical sport filter icons (`BIKE`, `RUN`, `UNKNOWN`) appear, and verify `PeriodsViewModel.showPeriodMap(...)` unconditionally populates `workoutIdToHeatmapPathMap` deterministically.

### TST-PER-012: **Period Map Sport Filtering** [Verified]
- **Requirement(s)**: `REQ-PER-009`
- **Component**: `PeriodsViewModel.kt`, `PeriodMapScreen.kt`, `PeriodsViewModelTest.kt`
- **Jira**: ``ATT-466``
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**: Verify `PeriodsViewModel.toggleSportFilter` and `filterPeriodSummary` symmetrically filter `tracks`, `workoutIdToHeatmapPathMap`, `polylines`, and `extremaMarkers` by active `BSportType` so switching between sports (`BIKE` vs `RUN`) updates both vector overlays and heatmap path sets deterministically.

### TST-PER-013: **Uniform Heatmap & Visual Transparency** [Verified]
- **Requirement(s)**: `REQ-PER-010`
- **Component**: **Uniform Heatmap & Visual Transparency**
- **Jira**: ``ATT-531``
- **Test Description**: 1. Open a Period summary (Month or Year) with > 20 workouts. 2. Verify that ALL workouts across the entire period contribute to the heatmap without geographic truncation. 3. Inspect the heatmap overlay over satellite/terrain maps and verify roads and landmarks remain legible through the translucent gradient.

### TST-PER-014: **Longest Workout Metrics & Period Header** [Verified]
- **Requirement(s)**: `REQ-PER-011`
- **Component**: **Longest Workout Metrics & Period Header**
- **Jira**: ``ATT-532``
- **Test Description**: 1. Open the Period summary list. 2. Verify Period Card headers display duration and workout count. 3. Expand a sport summary row to inspect the Longest Workout highlight.

### TST-PER-015: **Period Longest Workout Metric Integrity & Cross-Season Week Keys** [Verified]
- **Requirement(s)**: `REQ-PER-011`
- **Component**: **Period Longest Workout Metric Integrity & Cross-Season Week Keys**
- **Jira**: ``ATT-536``
- **Test Description**: 1. Execute `PeriodsTemporalKeyTest`. 2. Verify week start calculations across winter/summer DST transitions. 3. Verify real metrics hydrated for weekly summaries in UI without zero fallthrough.

### TST-PER-016: **Multi-Workout Period Longest Workout Selection Integrity** [Verified]
- **Requirement(s)**: `REQ-PER-011`
- **Component**: **Multi-Workout Period Longest Workout Selection Integrity**
- **Jira**: ``ATT-579``
- **Test Description**: 1. Execute `PeriodsAggregationTest`. 2. Verify that in multi-workout periods (such as January 2015), the workout with the true maximum duration and distance (day 31) is selected as longest workout regardless of stale database IDs.

### TST-PER-017: **Period Empty State Placeholder Verification** [Verified]
- **Requirement(s)**: `REQ-UI-125`
- **Component**: `PeriodList.kt`, `EmptyStatePlaceholder.kt`, `strings.xml`, `PeriodsProgressAndEmptyStateUiTest.kt`, `TranslationParityTest.kt`
- **Jira**: ``ATT-488``
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**: Using `createComposeRule()` isolated from Play Services (`isPlayServiceAvailable = false`), verify `PeriodList(periods = emptyList())` renders `EmptyStatePlaceholder` displaying `R.string.no_periods_available` and `R.string.no_periods_available_hint`, omits them when `periods` is non-empty, and `TranslationParityTest` verifies 9-locale parity for `no_periods_available` and `no_periods_available_hint`.

### TST-PER-018: **Period Map Scalability, Memory Budget & Adaptive Layering Invariant** [Verified]
- **Requirement(s)**: `REQ-PER-012`
- **Component**: **Period Map Scalability, Memory Budget & Adaptive Layering Invariant**
- **Jira**: ``ATT-1107``
- **Test Description**: 1. Verify `AndroidManifest.xml` declares `android:largeHeap="true"`. 2. Execute unit tests verifying that when a period contains > 30 workouts, individual member vector tracks (`memberTracks`) and member markers (`memberMarkers`) are suppressed, while aggregate `heatmapPaths` and `anchorTracks` remain active. 3. Verify that when workouts <= 30 (or filtered by sport to <= 30), member tracks and markers are fully populated. 4. Verify that tapping/peeking any individual session within a high-volume period populates `peekedTracks` with a single focused vector line without background vector explosion.

### TST-PER-019: **Multi-Region Period Map Viewport Partitioning & Navigation Verification** [Verified]
- **Requirement(s)**: `REQ-PER-013`
- **Component**: **Multi-Region Period Map Viewport Partitioning & Navigation Verification**
- **Jira**: ``ATT-1151` / `ATT-1221``
- **Test Description**:
  1. *Unit Test Single-Region Fast-Path & Invariance*:
  • Provide a list of workouts within a local geographic territory (e.g. within 30 km to 50 km diagonal span).
  • Verify `SpatialRegionEngine.detectRegions()` returns exactly 1 region whose bounds match the global coordinate extrema.
  • Verify camera bounds in `InteractivePeriodMap` and `PeriodSummaryCard` are 100% identical to legacy calculations.
  2. *Unit Test Multi-Continent Partitioning & Dominant Ranking*:
  • Provide a period with 100 workouts in Europe (~9°E) and 10 workouts in the USA (~-122°W).
  • Verify `SpatialRegionEngine.detectRegions()` partitions workouts into exactly 2 distinct regions.
  • Verify European region is ranked as primary (`isPrimary = true`, index 0) based on workout frequency.
  • Verify secondary tie-breaking logic (distance, recency) when workout counts are equal.
  • Verify European bounds tightly enclose European workouts and USA bounds tightly enclose USA workouts, with the North Atlantic Ocean completely excluded.
  3. *Unit Test Antimeridian Crossing Normalization*:
  • Provide workouts spanning across the $180^\circ$ meridian (e.g., $+179^\circ$ and $-179^\circ$, with $2^\circ$ geodesic separation).
  • Verify `SpatialRegionEngine` merges workouts into a single connected region and constructs wrapped `LatLngBounds(southwest, northeast)` where `southwest.longitude > northeast.longitude` without constructing an erroneous $358^\circ$ world-spanning box.
  4. *Unit Test Fast-Path Boundary Sensitivity*:
  • Test boundary workouts spanning $45\text{ km}$ diagonal envelope (assert fast-path returns 1 region).
  • Test workouts separated by $110\text{ km}$ ($> \text{REGION\_CLUSTER\_THRESHOLD\_METERS} = 75\text{ km}$) without intermediate bridging (assert 2 distinct regions are returned).
  5. *Unit Test Non-GPS & Corrupted Coordinate Resilience*:
  • Provide workouts with null coordinates, empty polylines, or `(0.0, 0.0)` sentinel coordinates.
  • Verify engine bypasses non-GPS workouts during clustering without NPE or crash while preserving workout metrics.
  6. *Unit Test `PeriodsViewModel` State Persistence & Threading*:
  • Verify `SpatialRegionEngine.detectRegions()` executes off the main thread (`Dispatchers.Default`).
  • Verify `selectedRegionId` is saved and restored via `SavedStateHandle` across configuration changes.
  7. *Compose UI Interaction & Overflow Verification*:
  • Verify `PeriodMapScreen` renders horizontally scrollable chip bar (`Modifier.horizontalScroll(rememberScrollState())`) when `regions.size > 1` and hides the chip bar completely when `regions.size <= 1`.
  • Verify clicking a region chip updates `selectedRegionId` and animates the camera to that region's bounds.
  • Verify clicking \"All Regions\" animates camera to global aggregate bounds.
  8. *Localization Parity Audit*:
  • Verify all new region chip text strings are defined across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  9. *Clean-Room Regression*:
  • Execute `./gradlew testDebugUnitTest` with 0 failures and 0 regressions.

### TST-PER-020: **Immediate Period View Reactive Synchronization on Workout Finalization Verification** [Verified]
- **Requirement(s)**: `REQ-PER-014`
- **Component**: **Immediate Period View Reactive Synchronization on Workout Finalization Verification**
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepositorySyncTest.kt::PeriodsRepositorySyncTest::testPeriodsViewModel_loadPeriods_triggersWorkoutLoad` & `PeriodReactiveProjectionTest.kt::PeriodReactiveProjectionTest::testReactiveProjection_cropEditSportChangeDeleteAndNonPeriodDedup_TST_PER_056_3` (`ATT-8131`)
- **Jira**: ``ATT-3056``
- **Test Description**:
  1. *Fresh Install Direct Broadcast Reception & Period Emission Unit Test (`PeriodsRepositorySyncTest.kt`)*:
  • Initialize `PeriodsRepository` on an empty database (`isSyncFinished == false`, 0 workouts).
  • Verify initial `_groupedPeriods.value` contains empty period lists.
  • Simulate `TrackerService` broadcasting `TRACKING_FINISHED_INTENT` with valid `workoutId`.
  • Verify `PeriodsRepository` processes broadcast, executes `onWorkoutFinished()`, updates `PeriodSummaries.db`, marks `isSyncFinished(true)`, and immediately emits updated Day and Week periods into `groupedPeriods`..
  2. *Concurrency & Mutex Serialization Test (`PeriodsRepositorySyncTest.kt`)*:
  • Invoke `onWorkoutFinished()` concurrently while `performHierarchicalMigration()` is running.
  • Verify execution is serialized via `rebuildMutex.withLock` and no records are wiped or corrupted..
  3. *Unfinished Workout Exclusion Query Test (`WorkoutSummariesDatabaseManagerTest.java` / `PeriodsRepositorySyncTest.kt`)*:
  • Insert an in-progress workout with `FINISHED = 0`.
  • Verify `getWorkoutsInRangeCursor()` / `fetchWorkoutsInDay()` strictly excludes it from period rollups..
  4. *PeriodsViewModel Active Reconcile Test (`PeriodsViewModelTest.kt`)*:
  • Verify `loadPeriods()` triggers `periodsRepo.checkIntegrityAndSync()`..
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate with zero regressions.

### TST-PER-021: **Calendar-Aware Period Aggregation Boundaries, Sentinel Epoch Symmetry & Local-Day PMC Bucketing Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-015`
- **Component**: **Calendar-Aware Period Aggregation Boundaries, Sentinel Epoch Symmetry & Local-Day PMC Bucketing Verification Suite**
- **Jira**: ``ATT-4016``
- **Test Description**:
  1. *Calendar-Aware DST Day and Week Boundary Unit Tests (`TST-PER-021.1`, `PeriodsAggregationDstTest.kt` / `PeriodsRepositoryTest.kt`)*:
  • In `Europe/Berlin`, verify 23h spring-forward Sunday (e.g. 2026-03-29) ends at `23:59:59` (82,799s length) and does not overshoot into Monday.
  • In `Europe/Berlin`, verify 25h fall-back Sunday (e.g. 2026-10-25) ends at `23:59:59` (89,999s length) and includes late workouts recorded between 23:00 and 23:59:59.
  • Verify week range queries in spring-forward (167h) and fall-back (169h) weeks match exact calendar Monday 00:00:00 to Sunday 23:59:59.
  2. *WorkoutDataMapper Epoch-Zero Sentinel & Invalid Timestamp Gating Unit Tests (`TST-PER-021.2`, `WorkoutDataMapperTest.kt`)*:
  • Verify `formatDateTime` on malformed date string returns `timestampS = 0L` and `localDateTime = LocalDateTime.ofInstant(Instant.EPOCH, zoneId)`.
  • Verify `PeriodsRepository` ignores workouts with `timestampS <= 0L` during aggregation, preventing period pollution.
  3. *Local-Timezone PMC Day Bucketing Unit Tests (`TST-PER-021.3`, `PowerPhysiologyCalculatorTest.kt`)*:
  • Verify `computePerformanceManagementChart` with `ZoneId.of("Europe/Berlin")` places sample at 2026-07-15 00:30 local (2026-07-14 22:30 UTC) into local day 2026-07-15.
  • Verify `computePerformanceManagementChart` with `ZoneId.of("America/New_York")` places sample at 2026-07-15 21:00 local (2026-07-16 01:00 UTC) into local day 2026-07-15.
  • Verify default parameter `zoneId = ZoneId.systemDefault()` maintains full backward compatibility for existing callers.
  4. *Clean-Room Regression Suite Execution (`TST-PER-021.4`)*:
  • Execute targeted unit tests and `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-PER-022: **Period Rebuild Flow Projection, Single-Owner Tracking Finalization Orchestration & Shared Mapper Instance Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-016`
- **Component**: **Period Rebuild Flow Projection, Single-Owner Tracking Finalization Orchestration & Shared Mapper Instance Verification Suite**
- **Jira**: ``ATT-4019``
- **Test Description**:
  1. *Period Flow Projection & Deduplication Unit Tests (`TST-PER-022.1`, `PeriodsRepositoryFlowTest.kt` / `PeriodsRepositorySyncTest.kt`)*:
  • Emit workout updates modifying solely non-period fields (e.g. `notes`, `title`, `stravaStatus`, `fileExportStatus`); verify `PeriodsRepository` skips collection and `loadFromDatabase()` is not triggered.
  • Emit 50-item progressive streaming chunks or rapid emissions; verify period rebuild is debounced/deduplicated rather than re-querying SQLite 4 times per chunk.
  2. *Single-Owner Tracking Finalization Orchestration Unit Tests (`TST-PER-022.2`, `PeriodsRepositorySyncTest.kt`)*:
  • Verify `WorkoutRepository` invokes `PeriodsRepository.onWorkoutFinished(workoutData)` exactly once upon workout completion.
  • Verify direct dual `BroadcastReceiver` registrations (`LocalBroadcastManager` + `ContextCompat.registerReceiver`) are removed from `PeriodsRepository`, eliminating duplicate onReceive triggers.
  • Verify `PeriodsRepository.onWorkoutFinished` idempotency guard prevents double processing when identical workout ID is supplied consecutively.
  3. *Shared WorkoutDataMapper Instance Invariant Tests (`TST-PER-022.3`, `PeriodsRepositoryMapperTest.kt`)*:
  • Verify `PeriodsRepository` uses a single shared/reusable `WorkoutDataMapper` instance across all cursor mapping routines instead of allocating ad-hoc instances and redundant DB helper singletons.
  4. *Clean-Room Regression Suite Execution (`TST-PER-022.4`)*:
  • Execute targeted unit tests and `./gradlew testDebugUnitTest` verifying 100% test pass rate with zero regressions.

### TST-PER-023: **Period Line-Density Heatmap Visuals & Allocation-Free Tile Rendering Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-017`
- **Component**: **Period Heatmap Visuals**
- **Jira**: `ATT-4480`
- **Test Description**:
  1. Verify in `PeriodMapVisualsTest` that `getPeriodMapVisuals(PeriodType.DAY, ...)` returns `heatmapProvider = null`.
  2. Verify that `PeriodType.WEEK`, `MONTH`, and `YEAR` return non-null `PolylineHeatmapTileProvider` instances with calibrated opacity.
  3. Verify that empty path input returns `heatmapProvider = null`.
  4. Run targeted unit test suite `com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*` verifying 100% pass rate.

### TST-PER-024: **PeriodBarGraph Timeline Gap Interpolation, Sub-Hour Formatting, Sport Stacking & Metric Mode Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-018`
- **Component**: **Period Timeline Bar Graph**
- **Jira**: `ATT-4478`
- **Test Description**:
  1. *Timeline Gap Interpolation Unit Tests (`TST-PER-024.1`, `PeriodBarGraphTest.kt`)*:
  • Given non-consecutive periods (e.g. Day 1 and Day 4 with Day 2-3 missing), verify continuous timeline generation inserts zero-volume rest buckets for Day 2 and Day 3.
  • Verify zero-volume rest items have 0 metric values and render with subtle baseline tick height (2 dp).
  2. *Sub-Hour Duration & Value Formatting Tests (`TST-PER-024.2`, `PeriodBarGraphTest.kt`)*:
  • Verify duration `< 60s` formats as `<1m`.
  • Verify duration `45 * 60` (45 min) formats as `45m` (not empty, not `0h`).
  • Verify duration `90 * 60` (1.5 h) formats as `1.5h`.
  • Verify duration `12 * 3600` (12 h) formats as `12h`.
  • Verify distance and ascent metric value formatting for compact display.
  3. *Metric Switching & Proportional Scaling Tests (`TST-PER-024.3`, `PeriodBarGraphTest.kt`)*:
  • Verify bar height fractions scale dynamically relative to max duration in Duration mode, max distance in Distance mode, and max ascent in Ascent mode.
  4. *Sport Breakdown Proportions Tests (`TST-PER-024.4`, `PeriodBarGraphTest.kt`)*:
  • For periods with multiple sports (BIKE, RUN, OTHER), verify stacked segment height fractions match sport proportional contributions.
  5. *Empty & Boundary Protection Tests (`TST-PER-024.5`, `PeriodBarGraphTest.kt`)*:
  • Verify empty period list renders nothing without crashing.
  • Verify single period list renders correctly with height fraction 1.0f.
  6. *Clean-Room Regression Suite Execution (`TST-PER-024.6`)*:
  • Run targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` verifying 100% pass rate.

### TST-PER-025: **PeriodCardMapState Background Pipeline, Douglas-Peucker Decimation & Full-Period Route Coverage Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-017`, `REQ-PER-019`
- **Component**: **PeriodCardMapState Pipeline**
- **Jira**: `ATT-4477`
- **Test Description**:
  1. *Full-Period Route Ingestion & Truncation Elimination Tests (`TST-PER-025.1`, `PeriodCardMapStateTest.kt`)*:
  • Given a Month period with 25 workouts and a Year period with 100 workouts, verify that `buildPeriodCardMapState` processes all available polylines instead of truncating to `MAX_SUMMARY_THUMBNAIL_TRACKS = 8`.
  • Verify that `primaryRegionPathsCount` reflects the total routes in the primary region.
  2. *Douglas-Peucker Adaptive Decimation Tests (`TST-PER-025.2`, `PeriodCardMapStateTest.kt`)*:
  • Verify that simplification tolerance scales by period type: `DAY` (5.0m), `WEEK` (15.0m), `MONTH` (35.0m), and `YEAR` (75.0m).
  • Verify that unsimplified polylines with 1,000+ raw GPS coordinates are decimated to bounded vertex counts while preserving start, apex, and boundary extrema.
  3. *Spatial Region Clustering & Framing Offload Tests (`TST-PER-025.3`, `PeriodCardMapStateTest.kt`)*:
  • For multi-region periods (e.g. Europe and California), verify that `PeriodCardMapState` identifies multiple regions, designates the dominant cluster as primary (`isPrimary = true`), and bounds the camera tightly to the primary region envelope.
  • Verify that single-region periods return a single region envelope without cross-continental camera centering.
  4. *PolylineHeatmapTileProvider Integration Tests (`TST-PER-025.4`, `PeriodCardMapStateTest.kt`)*:
  • Verify that for `WEEK`, `MONTH`, and `YEAR` cards, `PeriodCardMapState.visuals.heatmapProvider` is an active non-null `PolylineHeatmapTileProvider` containing all simplified primary region paths.
  • Verify that for `DAY` cards, `heatmapProvider` is `null`.
  5. *Empty & Malformed GPS Resilience Tests (`TST-PER-025.5`, `PeriodCardMapStateTest.kt`)*:
  • Verify that empty polyline maps or empty lists return `isReady = true`, `primaryPaths = emptyList()`, and `bounds = null` without throwing exceptions.
  • Verify that malformed encoded strings are skipped safely without crashing the background worker.
  6. *Clean-Room Regression Suite Execution (`TST-PER-025.6`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` verifying 100% pass rate.
  7. *Adaptive Vector Polyline Suppression & Source Priority Tests (`TST-PER-025.7`, `PeriodCardMapStateTest.kt`)*:
  • Given a summary with $> 30$ workouts and a non-null heatmap provider, verify that `PeriodCardMapState.renderVectorPolylines` evaluates to `false`.
  • Given a summary with $\le 30$ workouts (e.g. 1, 5, 20, 30 workouts) and a non-null heatmap provider, verify that `PeriodCardMapState.renderVectorPolylines` evaluates to `true`.
  • Given a Day summary (`PeriodType.DAY`) with any number of workouts (null heatmap provider), verify that `PeriodCardMapState.renderVectorPolylines` evaluates to `true`.
  • Given a summary with both `summary.polylines` and `summary.workoutIdToPolylineMap` populated, verify that `prepareCardMapPreviewSync` prioritizes `summary.polylines`.

### TST-PER-026: **Self-Contained Period Persistence, Zero-N+1 Batch Loading & Bidirectional Sync Healing Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-020`
- **Component**: **Period Summaries Database & Repository Sync** (`PeriodSummaries.db` decommissioned in `ATT-8131`; superseded by reactive in-memory `PeriodsRepository` projection)
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodReactiveProjectionTest.kt::PeriodReactiveProjectionTest::testReactiveProjection_cropEditSportChangeDeleteAndNonPeriodDedup_TST_PER_056_3` & `PeriodsRepositorySyncTest.kt::PeriodsRepositorySyncTest::testPeriodsRepository_hasZeroReceiverOrDatabaseManagerFields`
- **Jira**: `ATT-4476`
- **Test Description**:
  1. *Zero-N+1 Batch Query Budget Tests (`TST-PER-026.1`, `PeriodSummariesDatabaseManagerTest.kt`)*:
  • Given multiple periods with multiple sports and detailed stats, verify `getPeriodsByType()` executes strictly 3 batch queries total and populates complete `SportStats.longestWorkout` and `detailedStatsMap` without issuing per-row queries.
  2. *Self-Contained LongestWorkout Persistence Tests (`TST-PER-026.2`, `PeriodSummariesDatabaseManagerTest.kt`)*:
  • Save a period with complete `LongestWorkout` metadata (`name`, `duration`, `distanceMeters`, `ascentMeters`).
  • Read the period back from SQLite and assert that `longestWorkout` is fully populated without requiring `WorkoutRepository` in RAM.
  3. *SQLite v26 to v27 Migration Parity Contract Tests (`TST-PER-026.3`, `PeriodSummariesMigrationTest.kt`)*:
  • Create a v26 database populated with sample periods and sport stats.
  • Execute `onUpgrade` to v27; assert table schema (column names, types, default values) is 100% identical to fresh `onCreate` v27 database (Coding Standards §2.1, §2.2, §2.3, Rule 64).
  • Assert pre-existing data in v26 remains intact with default values applied to new columns.
  4. *Bidirectional Deletion Integrity Healing Tests (`TST-PER-026.4`, `PeriodsRepositorySyncTest.kt`)*:
  • Given `finishedWorkouts < periodWorkouts` (simulating workout deletion), assert `checkIntegrityAndSync()` triggers resynchronization.
  • Verify that when `finishedWorkouts == periodWorkouts`, no resynchronization is triggered.
  5. *Gated Legacy File Cleanup Tests (`TST-PER-026.5`, `PeriodSummariesDatabaseManagerTest.kt`)*:
  • Assert that when `legacy_period_dbs_cleaned` preference is false, legacy DB file check executes and sets preference to true.
  • Assert that on subsequent initializations with preference true, file scans are bypassed.
  6. *Clean-Room Regression Suite Execution (`TST-PER-026.6`)*:
  • Execute targeted unit tests and `./gradlew testDebugUnitTest` verifying 100% test pass rate with zero regressions.

### TST-PER-027: **InteractivePeriodMap UI-Thread Decoupling, Deduplication & Large-Period Spatial Hit-Testing Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-021`
- **Component**: **Interactive Period Map & Spatial Hit-Testing**
- **Jira**: `ATT-4475`
- **Test Description**:
  1. *Spatial Anchor Scope Isolation Tests (`TST-PER-027.1`)*:
  • Given a period with 25 workouts, verify `PeriodsRepository.enrich()` restricts `summary.workoutIdToPolylineMap` strictly to the $\le 5$ spatial anchor workouts (North, South, East, West, Longest).
  2. *Interactive Map Track Deduplication Tests (`TST-PER-027.2`)*:
  • Given `mapState.isLoading == false`, verify `InteractivePeriodMap` suppresses or deduplicates `anchorTracks` so member tracks are rendered exactly once.
  3. *Zero-UI-Thread Polyline Decoding Tests (`TST-PER-027.3`)*:
  • Verify that polyline decoding for member and anchor tracks is dispatched exclusively on `Dispatchers.Default` and not executed synchronously within Compose `remember`.
  4. *Large-Period Route Visualization & Spatial Tap Hit-Testing Tests (`TST-PER-027.4`)*:
  • Given a period with $> 30$ workouts (e.g. 50 workouts), verify routes are visualized via `PolylineHeatmapTileProvider` without instantiating 50+ Google Maps `Polyline` vector objects.
  • Given a map tap at coordinates near a workout path, verify spatial hit-testing (`PolyUtil.isLocationOnPath`) resolves the matching `workoutId` and triggers workout selection/peeking.
  5. *Clean-Room Regression Suite Execution (`TST-PER-027.5`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` verifying 100% pass rate.

### TST-PER-028: **Periods Sport Type Header Filtering & Multi-Sport Projections Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-018`, `REQ-PER-022`
- **Component**: **Periods Header Sport Filter & ViewModel Projection**
- **Jira**: `ATT-4770, ATT-5828`
- **Test Description**:
  1. *Default Filter Set & Empty Guard Tests (`TST-PER-028.1`, `PeriodsViewModelTest.kt`)*:
  • Assert initial `selectedSports` contains `setOf(BSportType.BIKE, BSportType.RUN)`.
  • In `PeriodsViewModelTest.kt`, all `PeriodsViewModel` instantiations use `createViewModel` with injected `testDispatcher` for both `ioDispatcher` and `defaultDispatcher`, preventing `UncaughtExceptionsBeforeTest` (ATT-5828).
  • Toggle `BSportType.RUN`: verify `selectedSports` becomes `setOf(BSportType.BIKE)`.
  • Toggle `BSportType.BIKE`: verify toggle is ignored and `selectedSports` remains `setOf(BSportType.BIKE)` (empty set prevention).
  • Toggle `BSportType.UNKNOWN`: verify `selectedSports` becomes `setOf(BSportType.BIKE, BSportType.UNKNOWN)`.
  2. *Reactive In-Memory Period Projection Tests (`TST-PER-028.2`, `PeriodsViewModelTest.kt`)*:
  • Given a period with 2 Bike workouts (1h, 20km), 1 Run workout (30m, 5km), and 1 Other workout (45m, 0km).
  • Under default `[Bike, Run]`: assert period has `totalWorkouts = 3`, `totalDurationSec = 5400L`, `totalDistance = 25000.0`, and `sportStats` contains only BIKE and RUN.
  • Under `[Bike]`: assert period has `totalWorkouts = 2`, `totalDurationSec = 3600L`, `totalDistance = 20000.0`.
  • Given a period with only "Other" workouts: assert it is omitted from `filteredGroupedPeriods` when `UNKNOWN` is deselected.
  • Toggle `UNKNOWN` on: assert the period appears in `filteredGroupedPeriods`.
  3. *Map Preview & Polylines Filtering Tests (`TST-PER-028.3`, `PeriodsViewModelTest.kt`)*:
  • Given a period with `workoutIdToAllPolylinesMap` containing tracks for Bike (ID 1), Run (ID 2), and Other (ID 3).
  • Under `[Bike]`: assert projected `polylines` and `workoutIdToPolylineMap` retain only ID 1.
  • Assert projected `extremaMarkers` retain only markers matching selected sports.
  4. *Header UI Layout & Canonical Sport Ordering Tests (`TST-PER-028.4`, `PeriodsTabsScreenTest.kt`)*:
  • Verify 3 sport toggle buttons render in canonical order `[BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN]` (Rule 57: `Other` on far right).
  • Verify selected buttons render in `onPrimaryContainer` and deselected buttons render in `onPrimaryContainer.copy(alpha = TTAlpha.Disabled)`.
  • Verify content descriptions match localized sport strings (`R.string.sport_type_bike`, `R.string.sport_type_run`, `R.string.sport_type_other`).
  5. *Clean-Room Regression Suite Execution (`TST-PER-028.5`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` verifying 100% pass rate.

### TST-PER-029: **PeriodBarGraph Distance & Imperial Unit Parity Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-023`, `REQ-PER-018`
- **Component**: **PeriodBarGraph Unit Parity & Formatting**
- **Jira**: `ATT-4771`
- **Test Description**:
  1. *Metric Distance Formatting Unit Tests (`TST-PER-029.1`, `PeriodBarGraphTest.kt`)*:
  • Given `unit = MyUnits.METRIC`:
    - Value `500.0` (500m) formats as `"500m"`.
    - Value `999.0` (999m) formats as `"999m"`.
    - Value `1000.0` (1km) formats as `"1.0km"`.
    - Value `8500.0` (8.5km) formats as `"8.5km"`.
    - Value `9949.0` (9.9km) formats as `"9.9km"`.
    - Value `10000.0` (10km) formats as `"10km"`.
    - Value `42195.0` (42.195km) formats as `"42km"`.
  2. *Imperial Distance Formatting Unit Tests (`TST-PER-029.2`, `PeriodBarGraphTest.kt`)*:
  • Given `unit = MyUnits.IMPERIAL`:
    - Value `100.0` (~0.062mi) formats as `"<0.1mi"`.
    - Value `1609.344` (1.0mi) formats as `"1.0mi"`.
    - Value `8530.0` (~5.3mi) formats as `"5.3mi"`.
    - Value `16093.44` (10.0mi) formats as `"10mi"`.
    - Value `42195.0` (~26.2mi) formats as `"26mi"`.
  3. *Ascent Unit Parity Unit Tests (`TST-PER-029.3`, `PeriodBarGraphTest.kt`)*:
  • For `PeriodBarMetric.ASCENT`:
    - Given `unit = MyUnits.METRIC`: value `250.0` formats as `"250m"`.
    - Given `unit = MyUnits.IMPERIAL`: value `250.0` (~820ft) formats as `"820ft"`.
  4. *Application Preference Fallback Tests (`TST-PER-029.4`, `PeriodBarGraphTest.kt`)*:
  • Verify that when `unit` parameter is defaulted, `formatMetricValue` queries `TrainingApplication.getUnit()`.
  • Verify `TrainingApplication.setUnitForTesting(MyUnits.IMPERIAL)` switches output format without explicit parameter.
  5. *Geometry & Bar Layout Integrity Tests (`TST-PER-029.5`, `PeriodBarGraphTest.kt`)*:
  • Verify `barWidth` for `DAY` is `24.dp`, `WEEK` is `32.dp`, and spacing is `6.dp`.
  6. *Clean-Room Full Suite Regression Execution (`TST-PER-029.6`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` verifying 100% test pass rate with zero regressions.


### TST-PER-030: **Route-Frequency Heatmap Unification, Tolerance Calibration & Region Propagation Test Suite** [Verified]
- **Requirement(s)**: `REQ-PER-024`
- **Component**: `PolylineHeatmapTileProviderTest.kt`, `PeriodCardMapStateTest.kt`, `InteractivePeriodMapTest.kt`, `PeriodsViewModelTest.kt`
- **Jira**: `ATT-4833`
- **Test Description**:
  1. *ThermalColorLut High-Contrast Progression Test (`TST-PER-030.1`, `PolylineHeatmapTileProviderTest.kt`)*:
  • Verify `ThermalColorLut` progression: Stop 0 base alpha is ~140 (~55%), Stop 1 base alpha is ~204 (~80%), and Stop 2 high intensity alpha at opacity 1.0 is 255 (100%).
  2. *Adaptive Corridor Frequency Normalization Test (`TST-PER-030.2`, `PolylineHeatmapTileProviderTest.kt`)*:
  • Verify `PolylineHeatmapTileProvider` dynamically calculates `stepIntensity` based on workout count: 2 passes to saturation for $\le 3$ workouts, 3 passes for $\le 10$ workouts, 5 passes for $\le 35$ workouts, 8 passes for $\le 100$ workouts, and 12 passes for $> 100$ workouts.
  3. *Corridor Overlap Tolerance Calibration Test (`TST-PER-030.3`, `PeriodCardMapStateTest.kt`)*:
  • Verify `getPeriodSimplificationToleranceMeters` returns $5.0\text{m}$ for Day, $5.0\text{m}$ for Week, $6.0\text{m}$ for Month, and $8.0\text{m}$ for Year.
  4. *Heatmap-Primary Visualization & Track Suppression Test (`TST-PER-030.4`, `InteractivePeriodMapTest.kt`)*:
  • Verify that when `peekedTracks` is empty (no workout selected), `InteractivePeriodMap` and `PeriodMapScreen` suppress vector polylines, anchor lines, and start/stop markers.
  • Verify that when a workout is peeked, only the peeked track is rendered with high alpha and markers.
  5. *Region State Propagation Test (`TST-PER-030.5`, `PeriodsViewModelTest.kt`)*:
  • Verify `showPeriodMap(summary, initialRegionId)` initializes `selectedRegionId` with `initialRegionId`.
  6. *Clean-Room Full Suite Regression Execution (`TST-PER-030.6`)*:
  • Execute targeted unit tests verifying 100% test pass rate with zero regressions.

### TST-PER-031: **Yearly Activity Contribution Grids Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-025`
- **Component**: `YearlyContributionGridTest.kt`, `PeriodsViewModelTest.kt`, `PeriodSummaryCardTest.kt`, `YearlyContributionLocalizationTest.kt`
- **Jira**: `ATT-4849`, `ATT-5076`, `ATT-5194`, `ATT-5193`
- **Test Description**:
  1. *Daily Aggregation & Calendar Matrix Mapping Test (`TST-PER-031.1`, `YearlyContributionGridTest.kt`)*:
  • Verify that daily workout totals for a given calendar year map deterministically to a 7-row (Mon–Sun) by 53-column (ISO weeks 1..53) calendar day matrix for both standard (365-day) and leap (366-day) years.
  2. *Quartile Calculation & Level Assignment Test (`TST-PER-031.2`, `YearlyContributionGridTest.kt`)*:
  • Verify that positive volume values are partitioned into quartiles $Q_1, Q_2, Q_3, Q_4$, yielding levels 1..4 (with level 0 for zero/rest days) across all supported metrics (`DURATION`, `DISTANCE`, `ASCENT`).
  3. *Multi-Sport Separation & Canonical Order Test (`TST-PER-031.3`, `YearlyContributionGridTest.kt`)*:
  • Verify that distinct contribution grids are instantiated per active `BSportType` with sport-specific color ramps (`TTColor.BikeSportBarColor`, `RunSportBarColor`, `OtherSportBarColor`), ordered according to Rule 57 (`[Bike, Run, Other]`).
  4. *Master Selector Slaving & Filter Reactivity Test (`TST-PER-031.4`, `PeriodsViewModelTest.kt`)*:
  • Verify that `PeriodsViewModel` exposes `selectedMetric: StateFlow<PeriodBarMetric>` slaving both `PeriodBarGraph` and contribution grids; verify that toggling `selectedSports` reactively shows/hides the respective sport contribution grids.
  5. *Interactive Day Cell Selection & Drill-Down Contract Test (`TST-PER-031.5`, `YearlyContributionGridTest.kt`)*:
  • Verify that tapping an active day cell emits that day's start/end epoch second timestamps, sport type, and workout metadata for drill-down into `WorkoutSummariesListFragment`.
  6. *9-Language Localization Parity Audit (`TST-PER-031.6`, `YearlyContributionLocalizationTest.kt`)*:
  • Verify that all added string resources (`workout_periods__yearly_activity_grid`, `workout_periods__no_activity`) exist with matching keys across all 9 supported locales.
  7. *Targeted Regression Verification (`TST-PER-031.7`)*:
  • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` to verify 100% clean-room test pass rate.
  8. *Embedded SportStatsRow Placement & Seamless Styling Test (`TST-PER-031.8`)*:
  • Verify that for `PeriodType.YEAR`, `YearlyContributionGrid` is rendered inside `SportStatsRow` between the header row and sub-sports divider with `showCard = false` and `showSportHeader = false`, omitting redundant outer container borders and sport titles (ATT-5076).
  9. *Initial Viewport Auto-Scroll Alignment Unit Test (`TST-PER-031.9`, `YearlyContributionGridTest.kt`)*:
  • Verify pure helper functions `calculateTargetColumn` and `calculateInitialScrollOffset` across past years, early year, mid year, late year, and leap years, confirming offset clamping to `[0, maxValue]` and alignment of the target week at the right edge (ATT-5194).
  10. *Day-of-Week Label Cadence & Sunday Anchor Unit Test (`TST-PER-031.10`, `YearlyContributionGridTest.kt`)*:
  • Verify `shouldShowDayOfWeekLabel` returns true for row indices 0 (Mon), 2 (Wed), 4 (Fri), and 6 (Sun), and false for indices 1 (Tue), 3 (Thu), and 5 (Sat), confirming the complete 2-day cadence (ATT-5193).

### TST-PER-032: **Master Sport Filter Heatmap & Region Clustering Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-024` (`REQ-PER-024.5`)
- **Component**: `PeriodsViewModelTest.kt`, `PeriodCardMapStateTest.kt`, `InteractivePeriodMapTest.kt`
- **Jira**: `ATT-4935`
- **Test Description**:
  1. *Symmetric DTO Polyline Sport Filtering Unit Test (`TST-PER-032.1`, `PeriodsViewModelTest.kt`)*:
  • Verify that `filterPeriodSummary()` filters `workoutIdToAllPolylinesMap` and `workoutIdToPathMap` symmetrically alongside `workoutIdToPolylineMap` according to `selectedSports`, preventing route leaking into card previews.
  2. *PeriodMapScreen / InteractivePeriodMap Sport-Filtered Track & Heatmap Decoupling Test (`TST-PER-032.2`, `PeriodsViewModelTest.kt` / `InteractivePeriodMapTest.kt`)*:
  • Verify that `selectPeriodForMap()` filters workouts using `selectedSports.value` prior to spatial clustering and heatmap path map generation, ensuring excluded sports never appear in the map's route collection.
  3. *Spatial Region Clustering Sport Sensitivity & Workout Count Accuracy Test (`TST-PER-032.3`, `PeriodsViewModelTest.kt`)*:
  • Verify that region detection (`detectRegions`) and resulting `Hauptregion` / region chips reflect the sport-filtered subset, matching the selected sport's geographic distribution and workout counts.
  4. *Corridor Frequency Calibration on Sport-Filtered Path Set Test (`TST-PER-032.4`, `PeriodCardMapStateTest.kt`)*:
  • Verify that `estimateMaxCorridorPassCount` and `PolylineHeatmapTileProvider` intensity normalization (`ATT-4929` / `ATT-4932`) compute strictly on the filtered routes without skew from hidden sports.
  5. *Clean-Room Targeted Regression Execution (`TST-PER-032.5`)*:
  • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*" --tests "com.atrainingtracker.trainingtracker.ui.map.*"` to verify 100% test pass rate with zero regressions.

### TST-PER-033: **Region Place Name Resolution, Hierarchy Fallback, Caching & Chip Ellipsis Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-026` (`REQ-PER-026.1`..`REQ-PER-026.5`)
- **Component**: `RegionNameResolverTest.kt`, `PeriodsViewModelTest.kt`, `PeriodCardMapStateTest.kt`, `PeriodMapScreenTest.kt`
- **Jira**: `ATT-4934`
- **Test Description**:
  1. *Priority 1 Known Location Resolution Test (`TST-PER-033.1`, `RegionNameResolverTest.kt`)*:
  • Verify that when a non-placeholder `MyLocation` exists within 10 km of the region center, its name is returned immediately without querying `Geocoder`.
  • Verify that placeholder names (e.g. "Startort", "Auto-learned") are ignored.
  2. *Priority 2 Geocoder Macro-Locality Resolution Test (`TST-PER-033.2`, `RegionNameResolverTest.kt`)*:
  • Verify that when no known location exists within 10 km, `Geocoder` macro-locality (`locality ?: subLocality ?: subAdminArea`) is resolved and returned.
  3. *Priority 3 Localized Fallback Test (`TST-PER-033.3`, `RegionNameResolverTest.kt`)*:
  • Verify that when both known location and Geocoder fail or are offline, the resolver returns the localized fallback `"Region n"`.
  4. *Two-Tier Cache Hit & Offline Retention Test (`TST-PER-033.4`, `RegionNameResolverTest.kt`)*:
  • Verify that a resolved name is persisted to both memory and `SharedPreferences` cache and returned on subsequent lookups without triggering `Geocoder`.
  5. *Hauptregion Semantics & Long Name Ellipsis Test (`TST-PER-033.5`, `PeriodMapScreenTest.kt` / `PeriodSummaryCardTest.kt`)*:
  • Verify that primary region chips format with "Hauptregion: ..." / "Primary: ..." and secondary chips format with place name and workout count.
  • Verify that long place names enforce single-line layout (`maxLines = 1`) and `TextOverflow.Ellipsis`.
  6. *9-Language Localization Parity Audit (`TST-PER-033.6`, `TranslationParityTest.kt`)*:
  • Verify that `workout_periods__named_region_format` and `workout_periods__primary_named_region_format` exist with valid `%1$s` and `%2$d` tokens across all 9 locales.
  7. *Clean-Room Targeted Regression Execution (`TST-PER-033.7`)*:
  • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*" --tests "com.atrainingtracker.trainingtracker.location.*"` to verify 100% test pass rate with zero regressions.

### TST-PER-034: **Dual Vertex Budget Enforcement & Adaptive Decimation Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-019` (`REQ-PER-019.2`), `REQ-PER-024` (`REQ-PER-024.3`)
- **Component**: `PeriodMapUtilsTest.kt`, `PeriodCardMapStateTest.kt`, `PeriodsViewModelTest.kt`
- **Jira**: `ATT-4930`
- **Test Description**:
  1. *Card Mini-Map Hard Vertex Budget Test (`TST-PER-034.1`, `PeriodMapUtilsTest.kt`)*:
  • Given a synthetic Year period with 300 workouts (each containing 200 GPS vertices, totaling 60,000 raw coordinates), verify that `simplifyPathsToBudget` or `prepareCardMapPreviewSync` bounds total vertices to $\le 2,000$ points (`MAX_CARD_MINI_MAP_VERTICES`).
  2. *Detailed Map Hard Vertex Budget Test (`TST-PER-034.2`, `PeriodMapUtilsTest.kt`)*:
  • Given a synthetic Year period with 300 workouts, verify that detailed map simplification bounds total vertices to $\le 8,000$ points (`MAX_DETAILED_MAP_VERTICES`).
  3. *Base Tolerance Preservation Under Moderate Volume Test (`TST-PER-034.3`, `PeriodMapUtilsTest.kt`)*:
  • Given a period where total vertices at base tolerance (5.0m Day/Week, 6.0m Month, 8.0m Year) are below budget, verify that base tolerances are preserved without unnecessary coarsening, maintaining 100% shared-corridor pixel overlap.
  4. *Adaptive Escalation Convergence Test (`TST-PER-034.4`, `PeriodMapUtilsTest.kt`)*:
  • Given pathological GPS paths with extreme point density, verify that the adaptive decimation algorithm converges within finite passes and never returns an empty path or throws an exception.
  5. *Clean-Room Targeted Regression Execution (`TST-PER-034.5`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` verifying 100% test pass rate with zero regressions.

### TST-PER-035: **Daily Activity Mini-Bar Strip for Months & Weeks Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-027`
- **Component**: `DailyActivityStripTest.kt`, `PeriodsRepositoryTest.kt`, `PeriodsViewModelTest.kt`, `PeriodSummaryCardTest.kt`, `DailyActivityStripLocalizationTest.kt`
- **Jira**: `ATT-5195`, `ATT-5280`
- **Test Description**:
  1. *Daily Activity Aggregation & Hydration Unit Test (`TST-PER-035.1`, `PeriodsRepositoryTest.kt`)*:
  • Verify that `PeriodsRepository.enrich()` correctly aggregates daily per-sport activity buckets and peak daily metrics into `dailySportContributions` for `PeriodType.WEEK` and `PeriodType.MONTH`, while leaving `PeriodType.YEAR` and `PeriodType.DAY` untouched.
  2. *7-Day Week & Month Day Matrix Mapping Unit Test (`TST-PER-035.2`, `DailyActivityStripTest.kt`)*:
  • Verify that `DailyActivityStrip` maps 7 days (Monday..Sunday) for `PeriodType.WEEK` and the exact day count (28, 29, 30, or 31) for `PeriodType.MONTH` (including leap years), with rest days rendering baseline tracks and workout days rendering proportional bars.
  3. *Proportional Bar Height & Quartile Calculation Test (`TST-PER-035.3`, `DailyActivityStripTest.kt`)*:
  • Verify that mini-bar fill heights scale proportionally ($0.15 \le \text{ratio} \le 1.0$) according to the active metric value vs. max daily value, and sport semantic colors (`TTColor.BikeSportBarColor`, `RunSportBarColor`, `OtherSportBarColor`) are applied per sport.
  • Contract test verifying that mini-bar shape geometry in `DailyActivityStrip.kt` applies rounded top corners and sharp flat bottom corners without outer container bottom-corner clipping per Rule 69 (ATT-5280).
  4. *Sport Filter Propagation & Decoupling Test (`TST-PER-035.4`, `PeriodsViewModelTest.kt`)*:
  • Verify that `PeriodsViewModel.filterPeriodSummary()` filters `dailySportContributions` symmetrically according to `selectedSports`, without data leakage across unselected sports.
  5. *Interactive Day Selection & Drill-Down Contract Test (`TST-PER-035.5`, `DailyActivityStripTest.kt`)*:
  • Verify that tapping a day bar emits the selected date and activity, displaying the selection banner with canonical formatted metrics and firing `onDayCellClick` for navigation on active days.
  6. *Embedded SportStatsRow Placement & M3 Styling Test (`TST-PER-035.6`, `PeriodSummaryCardTest.kt`)*:
  • Verify that `DailyActivityStrip` renders inside `SportStatsRow` for `WEEK` and `MONTH` below header totals and above sub-sports/longest workout dividers, without extra outer card borders.
  7. *9-Language Localization Parity Audit (`TST-PER-035.7`, `DailyActivityStripLocalizationTest.kt`)*:
  • Verify that all added/referenced string resources (`workout_periods__daily_activity_strip`, `workout_periods__no_activity`) maintain 100% localization parity across all 9 supported locales.
  8. *Targeted Regression Verification (`TST-PER-035.8`)*:
  • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` to verify 100% clean-room test pass rate.

### TST-PER-036: **Period Date Range & Bar Graph Metric Decimal Localization Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-028` (`REQ-PER-028.1`..`REQ-PER-028.4`)
- **Component**: `PeriodBarGraphTest.kt`, `DateTimeUtilsTest.kt`, `PeriodsRepositoryTest.kt`, `PeriodSummaryCardTest.kt`
- **Jira**: `ATT-5836`
- **Test Description**:
  1. *Weekly Date Range Active Locale Formatting Unit Test (`TST-PER-036.1`, `DateTimeUtilsTest.kt` / `PeriodsRepositoryTest.kt`)*:
  • Verify that weekly date range formatting outputs day before month for German (`de_DE`, e.g. `"2. Nov. – 8. Nov."` or `"2. Nov. - 8. Nov."`) and month before day for US English (`en_US`, e.g. `"Nov 2 – Nov 8"` or `"Nov. 2 - Nov. 8"`).
  2. *PeriodBarGraph Metric Value Decimal Localization Unit Test (`TST-PER-036.2`, `PeriodBarGraphTest.kt`)*:
  • Verify that `formatMetricValue` with duration (e.g. 6120s = 1.7h) produces localized decimal comma `"1,7h"` for `Locale.GERMANY` and dot `"1.7h"` for `Locale.US`.
  • Verify that `formatMetricValue` with distance (e.g. 5400m = 5.4km / 8530m = 5.3mi) produces localized decimal comma (`"5,4km"`, `"5,3mi"`) for `Locale.GERMANY` and dot (`"5.4km"`, `"5.3mi"`) for `Locale.US`.
  3. *Dynamic Date Range Resolution for Cached Periods (`TST-PER-036.3`, `PeriodSummaryCardTest.kt` / `PeriodsRepositoryTest.kt`)*:
  • Verify that cached `PeriodSummary` instances with valid start/end timestamps dynamically resolve and render localized date ranges when evaluated under German vs US English locales.
  4. *Non-Decimal & Edge Duration Preserving Unit Test (`TST-PER-036.4`, `PeriodBarGraphTest.kt`)*:
  • Verify that non-decimal durations (`<1m`, `45m`, `12h`) and exact integer distances/ascents (`250m`, `820ft`, `15km`) preserve existing formatting across all locales.
  5. *Clean-Room Targeted Regression Execution (`TST-PER-036.5`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*" --tests "com.atrainingtracker.trainingtracker.ui.theme.ThemeColorCentralizationAuditTest"` verifying 100% clean-room test pass rate.

### TST-PER-037: **WorkoutShareBottomSheet Option A Automated Snapshot & Share Delegation Suite** [Verified]
- **Requirement(s)**: `REQ-PER-029` (`REQ-PER-029.1`..`REQ-PER-029.4`)
- **Component**: `WorkoutShareBottomSheetTest.kt`, `WorkoutDetailTabbedContentTest.kt`, `MapDetailLayoutTest.kt`, `WorkoutSummaryTest.kt`
- **Jira**: `ATT-6208`
- **Test Description**:
  1. *MapDetailLayout Programmatic Snapshot Trigger Contract Test (`TST-PER-037.1`, `MapDetailLayoutTest.kt`)*:
  • Verify that `MapDetailLayout` accepts `externalSnapshotTrigger` and `onSnapshotComplete`, triggering `shouldTakeSnapshot = true` and invoking `onSnapshotComplete` after capture.
  2. *WorkoutDetailTabbedContent Option A Automated Handoff Contract Test (`TST-PER-037.2`, `WorkoutDetailTabbedContentTest.kt`)*:
  • Verify that selecting Option A in `WorkoutShareBottomSheet` navigates/scrolls to `mapTabIndex` and activates `externalSnapshotTrigger = true`.
  3. *WorkoutSummary List-to-Detail Auto-Share Bridge Contract Test (`TST-PER-037.3`, `WorkoutSummaryTest.kt`)*:
  • Verify that `WorkoutSummary` Option A selection invokes `onShareMapSnapshot` with `initialAutoShareSnapshot = true` for seamless detail navigation and automated snapshot capture.
  4. *Floating Share Button & Top-End Actions Invariant Audit (`TST-PER-037.4`, `MapDetailLayoutTest.kt`)*:
  • Verify that `showFloatingShareButton: Boolean = workoutData == null` is preserved intact and top-end actions dock at `16.dp` without duplicate buttons or layout regressions (REQ-UI-500).
  5. *Clean-Room Targeted Regression Execution (`TST-PER-037.5`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.map.*" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.*" --tests "com.atrainingtracker.trainingtracker.ui.theme.ThemeColorCentralizationAuditTest"` verifying 100% clean-room test pass rate.

### TST-PER-038: **Morning HRV Readiness Database Persistence, Backup Parity & Per-Posture SWC Baseline Calculator Suite** [Verified]
- **Requirement(s)**: `REQ-PER-030` (`REQ-PER-030.1`..`REQ-PER-030.5`)
- **Component**: `HrvReadinessEntryTest.kt`, `HrvReadinessDatabaseManagerTest.kt`, `HrvReadinessCalculatorTest.kt`, `HrvReadinessRepositoryTest.kt`, `TranslationParityTest.kt`, `DatabaseSchemaRegistryTest.kt`, `BackupManagerHrvReadinessTest.kt`
- **Jira**: `ATT-3545`, `ATT-6718`
- **Test Description**:
  1. *Schema Creation & DTO Cursor Mapping Symmetry Unit Test (`TST-PER-038.1`, `HrvReadinessEntryTest.kt` / `HrvReadinessDatabaseManagerTest.kt`)*:
  • Verify `HrvReadiness.db` schema creation (`DB_VERSION = 1`) with all 14 columns, type constraints, and indexes.
  • Verify symmetric mapping between single-item `fromCursor(Cursor)` and batch `fromCursorBatch(Cursor)` over identical SQLite cursor rows per Rule 20.
  2. *Transactional Primary-Day Deduplication & Pin Promotion Test (`TST-PER-038.2`, `HrvReadinessDatabaseManagerTest.kt`)*:
  • Verify that multiple readings on the same `(date_iso, posture)` designate the earliest valid reading as primary (`is_primary_for_day = 1`).
  • Verify that toggling a manual pin promotes the selected reading to primary and demotes previous readings transactionally.
  • Verify that attempting to pin an entry exceeding `MAX_VALID_ARTIFACT_RATE_PCT` (`> 5.0%`) is rejected/ignored, preserving the earlier valid reading as primary.
  • Verify that deleting the primary reading promotes the next earliest valid reading for that calendar day.
  3. *DatabaseSchemaRegistry & Backup Integration Parity Test (`TST-PER-038.3`, `DatabaseSchemaRegistryTest.kt` / `BackupManagerHrvReadinessTest.kt`)*:
  • Verify that `DatabaseSchemaRegistry.getMaxSupportedVersion("HrvReadiness.db")` matches `HrvReadinessDatabaseManager.DB_VERSION` directly per Rule 62.
  • Verify that `DatabaseConnectionManager.getActiveDatabases(context)` includes `HrvReadiness.db`.
  • Verify that `.attbackup` export snapshots `HrvReadiness.db` via `VACUUM INTO` and restores it completely intact.
  4. *Per-Posture Isolation, Artifact Gate & Localized Calibration Progress Test (`TST-PER-038.4`, `HrvReadinessCalculatorTest.kt` / `TranslationParityTest.kt`)*:
  • Verify complete isolation across `SUPINE`, `SEATED`, and `STANDING` posture baselines.
  • Verify that readings with `artifact_rate_pct > 5.0%` are excluded from 7-day and 60-day baseline averages.
  • Verify that $< 14$ baseline days in 60d returns `CalibrationProgressState.BASELINE_60D` and $< 3$ days in 7d returns `CalibrationProgressState.WEEKLY_7D`.
  • Verify 100% translation parity across all 9 locales in `strings_hrv.xml` for calibration progress messages with zero hardcoded English literals.
  5. *Bessel-Corrected Sample SD & SWC Corridor Classification Test (`TST-PER-038.5`, `HrvReadinessCalculatorTest.kt`)*:
  • Verify that $\sigma_{60d}$ evaluates unbiased sample standard deviation with $N-1$ denominator over daily $\ln(\text{rMSSD})$.
  • Verify SWC corridor calculation $[\mu_{60d} - 0.5\sigma_{60d}, \mu_{60d} + 0.5\sigma_{60d}]$.
  • Verify threshold classifications: `OPTIMAL` when inside corridor, `FATIGUED_LOW` when below, and `ABOVE_NORMAL` when above.
  6. *Bounded Window Query Execution Test (`TST-PER-038.6`, `HrvReadinessRepositoryTest.kt`)*:
  • Verify that `HrvReadinessRepository.calculateReadiness()` queries only the bounded `[D-59, D]` date window via `getPrimaryEntriesInWindow()`.
  7. *Tier 1 Clean-Room Targeted Regression Execution (`TST-PER-038.7`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.database.hrv.*" --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest" --tests "com.atrainingtracker.trainingtracker.ui.hrv.*"` verifying 100% clean-room test pass rate.

### TST-PER-039: **Android Health Connect Morning & Overnight Resting HRV Ingestion Suite** [Verified]
- **Requirement(s)**: `REQ-PER-031` (`REQ-PER-031.1`..`REQ-PER-031.5`)
- **Component**: `HealthConnectHrvImporterTest.kt`, `HealthConnectManagerTest.kt`, `HrvReadinessCalculatorTest.kt`, `HrvReadinessRepositoryTest.kt`
- **Jira**: `ATT-4981`
- **Test Description**:
  1. *Permission & Opt-In Gating Contract Test (`TST-PER-039.1`, `HealthConnectHrvImporterTest.kt`)*:
  • Verify that `HealthConnectHrvImporter` halts sync and modifies zero database records when permissions are missing or `isHealthConnectHrvImportEnabled` is false.
  • Verify that `READ_HEART_RATE_VARIABILITY` and `READ_RESTING_HEART_RATE` permissions are declared in `AndroidManifest.xml`.
  2. *Log-Normal Multi-Epoch Aggregation & Date Attribution Unit Test (`TST-PER-039.2`, `HealthConnectHrvImporterTest.kt`)*:
  • Verify that multiple nocturnal `HeartRateVariabilityRmssdRecord` epochs (e.g. 30.0, 40.0, 50.0 ms) aggregate to log-normal mean $\text{ln\_rmssd} = \frac{1}{M}\sum \ln(\text{rMSSD}_i)$ and geometric mean $\text{rmssd\_ms} = \exp(\text{ln\_rmssd})$.
  • Verify that sleep records before midnight (e.g. 23:00) attribute to the waking date `date_iso`, and records after midnight (e.g. 05:00) attribute to the current waking date.
  3. *Isolated Cohort Persistence & Idempotency Test (`TST-PER-039.3`, `HealthConnectHrvImporterTest.kt` / `HrvReadinessRepositoryTest.kt`)*:
  • Verify that imported measurements persist with `posture = HrvPosture.OVERNIGHT_WEARABLE` and `artifactRatePct = null`.
  • Verify that repeated imports do not produce duplicate rows for the same `(date_iso, OVERNIGHT_WEARABLE)` and preserve user pins.
  4. *Posture Isolation in SWC Baseline Calculator Contract Test (`TST-PER-039.4`, `HrvReadinessCalculatorTest.kt`)*:
  • Verify complete baseline isolation between `OVERNIGHT_WEARABLE` and waking postures (`SUPINE`, `SEATED`, `STANDING`).
  5. *Tier 1 Clean-Room Targeted Regression Execution (`TST-PER-039.5`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.database.hrv.*" --tests "com.atrainingtracker.trainingtracker.cloud.healthconnect.*" --tests "com.atrainingtracker.trainingtracker.build.*"` verifying 100% clean-room test pass rate.

### TST-PER-040: **Guided Morning Resting HRV Measurement & Waking Protocol Suite** [Verified]
- **Requirement(s)**: `REQ-PER-032` (`REQ-PER-032.1`..`REQ-PER-032.6`)
- **Component**: `MorningHrvLayoutStabilityUiTest.kt`, `MorningHrvAutoStartAndProgressTest.kt`, `MorningHrvAutoStartAndProgressUiTest.kt`, `MorningHrvCheckViewModelTest.kt`, `MorningHrvAdaptiveExtensionViewModelTest.kt`, `MorningHrvAdaptiveExtensionUiTest.kt`, `MorningHrvCheckScreenTest.kt`, `MorningHrvAutoSaveScreenTest.kt`, `MorningHrvCompactHeaderAndPinnedBarUiTest.kt`, `HrvInfoBottomSheetTest.kt`, `HrvReadinessRepositoryTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-3556`, `ATT-6719`, `ATT-9797`, `ATT-10003`, `ATT-10004`, `ATT-10096`, `ATT-10165`, `ATT-10325`, `ATT-10349`
- **Test Description**:
  1. *Measurement Lifecycle State Machine, One-Shot Auto-Start, Editable `STABILIZING`, Locked `Posture · Duration` Continuity, Unified Progress Bar, Adaptive Extension UI, Unified 5-Phase Fixed-Height Pinned Bar, Persistent Scroll Container & Viewport-Anchored Scroll Compensation (`TST-PER-040.1`, `MorningHrvLayoutStabilityUiTest#testWellnessCardTopInvariant_acrossStabilizingMeasuringWarningsDropoutAndExtending_TST_PER_040_1`, `MorningHrvLayoutStabilityUiTest#testPostureDurationCard_autoCollapsesAndLocksOnMeasuringEntry_zeroVerticalShift_TST_PER_040_1`, `MorningHrvLayoutStabilityUiTest#testActiveInfoSlot_rendersAboveWellnessWithoutBelowFoldDuplicates_andAutoSavedBannerShiftFree_TST_PER_040_1`, `MorningHrvLayoutStabilityUiTest#testScrolledDownFullLifecycle_preservesScrollViewportPositionAndTextFocus_TST_PER_040_1`, `MorningHrvLayoutStabilityUiTest#testScrolledDownFullLifecycleWithDismissedProtocolHint_preservesScrollAndFocus_TST_PER_040_1`, `MorningHrvLayoutStabilityUiTest#testUnscrolledTransitionToCompleted_naturallyRevealsExpandedReadinessResultCardAtTop_TST_PER_040_1`, `MorningHrvLayoutStabilityUiTest#testPureWellnessAndHrvOnlyModes_remainUnchangedByUnifiedPinnedScaffold_TST_PER_040_1`, `MorningHrvAutoStartAndProgressTest#testAutoStart_onFirstValidRrBeatInFullHrvMode_transitionsDirectlyToStabilizing_TST_PER_040_1`, `MorningHrvAutoStartAndProgressTest#testAutoStart_firesOnlyOnce_afterCancelDiscardOrCompletionRequiresManualStart_TST_PER_040_1`, `MorningHrvAutoStartAndProgressTest#testDelayedFullHrvConfigHydration_autoStartsImmediatelyWhenRrAlreadyReady_TST_PER_040_1`, `MorningHrvAutoStartAndProgressTest#testEditablePostureAndDurationDuringStabilizing_updatesCountdownAndRatioWithoutReset_andLocksInMeasuring_TST_PER_040_1`, `MorningHrvAutoStartAndProgressTest#testComputeUnifiedProgressSegments_continuousAcrossStabilizingMeasuringExtending_TST_PER_040_1`, `MorningHrvAutoStartAndProgressUiTest#testStabilizingPinnedLayout_editsPostureDurationUpdatesUnifiedCountdownAndLocksInMeasuring_AC4_AC5`, `MorningHrvAutoStartAndProgressUiTest#testStabilizingAndMeasuringNonWellnessLayout_showsEditableControlsUnifiedCountdownAndProgressBar_AC4_AC5`, `MorningHrvCheckViewModelTest.kt`, `MorningHrvAdaptiveExtensionViewModelTest#testCleanMeasurementAtTargetSec_completesImmediatelyWithoutExtending_TST_PER_040_1`, `MorningHrvAdaptiveExtensionViewModelTest#testCancelDuringExtension_abortsToReadyWithoutSavingHrvAndPreservesEditedWellness_TST_PER_040_1`, `MorningHrvAdaptiveExtensionViewModelTest#testFinishExtensionNowFollowedByCancelBeforeCoroutineRuns_doesNotEmitNoRrError_TST_PER_040_1`, `MorningHrvAdaptiveExtensionUiTest#testExtendingHrvOnlyMode_showsExtendingBadgeTimerArtifactRateAndCancelFinishButtons_TST_PER_040_1`, `MorningHrvAdaptiveExtensionUiTest#testExtendingPinnedLiveBarMode_showsExtendingBannerArtifactRateButtonsAndScrollsWellness_TST_PER_040_1`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testDismissProtocolHint_persistsAcrossViewModelInstances_TST_PER_040_1`, `MorningHrvCompactHeaderAndPinnedBarUiTest#testReadyCompactHeader_bringsWellnessAboveTheFoldAndExpandsDismissesControls_TST_PER_040_1`, `MorningHrvCompactHeaderAndPinnedBarUiTest#testPinnedLiveHrvBar_staysPinnedWhileScrollingWellnessInStabilizingAndMeasuring_TST_PER_040_1`, `MorningHrvCompactHeaderAndPinnedBarUiTest#testHrvOnlyMode_preservesCenteredMeasurementPacingCardInStabilizingAndMeasuring_TST_PER_040_1`)*:
  • Verify transition lifecycle: one-shot auto-start `READY` -> `STABILIZING` on initial `RR_READY` in full HRV mode (gated on DataStore hydration or `forceFullHrv`, never re-firing after Cancel/Discard/Completed/dropout), `STABILIZING` -> `MEASURING` -> [`EXTENDING` ->] `COMPLETED`, with clean readings (`<= 5.0%`) completing immediately without entering `EXTENDING`.
  • Verify Posture & Duration remain editable throughout `STABILIZING` (persisting sticky posture, dynamically adjusting unified countdown `75s <-> 135s` and `UnifiedHrvProgressBar` segment proportions without resetting stabilization) in both pinned wellness and HRV-only layouts, and lock once `MEASURING` begins.
  • Verify `UnifiedHrvProgressBar` (Canvas multi-segment, zero M3 stop-dots) advances continuously from 0% to 100% across `STABILIZING` -> `MEASURING` -> `EXTENDING` with unified countdown (`75s`/`135s -> 0s`) in both `PinnedLiveHrvBar` and `MeasurementPacingCard`.
  • Verify cancel and reset behavior (including during `EXTENDING`) returns state machine cleanly to `READY` without saving HRV while preserving edited wellness.
  • Verify compact 1-line protocol hint expand/dismiss persistence (`SP_HRV_PROTOCOL_HINT_DISMISSED`), collapsed-by-default 1-line Posture & Duration summary expanding inline (`SingleChoiceSegmentedButtonRow`), and above-the-fold visibility of **Morning Sleep & Wellness** on `360x800.dp`.
  • Verify unified 5-phase pinned scaffold (`ATT-10349`): across `READY -> STABILIZING -> MEASURING -> EXTENDING -> COMPLETED -> READY` when `!isPureWellnessMode && enableMorningSleepAndWellness == true`, `PinnedLiveHrvBar` maintains constant height (`<= 2.dp`, `0 dp` target), `ActiveMeasurementInfoSlot` covers `READY` sensor states (`NO_HR_SENSOR`, `HR_CONNECTED_NO_RR`, `RR_READY`) + all active states at strictly constant height (`0 dp` shift on `READY -> STABILIZING`), scrolled-down transitions into `MorningWellnessSection` never reset `scrollState` to `0`, keep visible lower wellness controls stationary (`<= 2.dp`) via synchronous viewport-anchored `Δheight` compensation (both `active -> COMPLETED` and `COMPLETED -> READY`), preserve active text-field focus (`morning_hrv_sick_note_field`), reveal full `ReadinessResultCard` + warnings on scroll-up, and keep unscrolled (`scrollState == 0`) `active -> COMPLETED` naturally displaying `ReadinessResultCard` at the top. Pure Wellness Mode and HRV-only mode (`enableMorningSleepAndWellness == false`) remain unchanged.
  2. *Sticky Posture & Duration Preference Contract Test (`TST-PER-040.2`, `MorningHrvCheckViewModelTest.kt`)*:
  • Verify that selecting `SEATED` or `STANDING` persists to `SP_HRV_LAST_POSTURE` and reloads on new ViewModel instances.
  • Verify duration selection (60s vs. 120s) configuration.
  3. *Cold-Start Sensor Search, Ingestion & Scoping Test (`TST-PER-040.3`, `MorningHrvCheckViewModelTest.kt`)*:
  • Verify that `MorningHrvCheckViewModel` invokes `banalServiceRepository.startSearchingForPairedDevices()` on initialization.
  • Verify that `onCleared()` detaches `rrBeatListener` without calling `unbindFromBANALService()`.
  • Verify zero workout generation in `WorkoutSummaries.db`.
  4. *Live Causal Filtering, Adaptive Auto-Extension (`> 5.0%` -> `< 4.0%`, `5 s` Dropout Abort), Live Extension ETA (`~Xs`) & Post-Hoc Centered Filter Test (`TST-PER-040.4`, `MorningHrvAutoStartAndProgressTest#testComputeEstimatedExtensionRemainingSec_exactFormulaFallbackAndCap_TST_PER_040_4`, `MorningHrvAutoStartAndProgressTest#testExtendingLiveEta_updatesAt1HzAndClearsOnCompletion_TST_PER_040_4`, `MorningHrvAutoStartAndProgressUiTest#testExtendingBothLayouts_displayEstimatedRemainingEtaAndProportionalAmberProgress_AC6`, `MorningHrvCheckViewModelTest.kt`, `MorningHrvAdaptiveExtensionViewModelTest#testHighArtifactAtTargetSec_entersExtendingAndExitsEarlyBelowFourPercent_persistingActualDuration_TST_PER_040_4`, `MorningHrvAdaptiveExtensionViewModelTest#testSensorDropoutDuringExtension_abortsAfter5sToReadyWithMessageAndPreservesWellness_TST_PER_040_4`, `MorningHrvAdaptiveExtensionViewModelTest#testCompleteHrSensorDisconnectDuringExtension_abortsCleanlyToReady_TST_PER_040_4`, `MorningHrvAdaptiveExtensionViewModelTest#testHighArtifactWithStaleRrAtTargetSec_doesNotEnterExtending_TST_PER_040_4`, `MorningHrvAdaptiveExtensionViewModelTest#testCompleteMeasurementEntryPhaseGuard_ignoresStaleCallAfterDropoutAbort_TST_PER_040_4`)*:
  • Verify `computeEstimatedExtensionRemainingSec` formula (`N_target = 25 * A + 1`, `deltaBeats = max(0, N_target - N)`, `estRemainingSec = min(ceil(deltaBeats / beatsPerSec), maxExtensionSec - extensionElapsedSec)` with `N / elapsedMeasuringSec` fallback), 1-Hz live `~Xs` updates and proportional amber segment during `EXTENDING` across both `PinnedLiveHrvBar` and `MeasurementPacingCard`, and clearing upon completion/cancel.
  • Verify that `handleRrBeat` evaluates `RrArtifactFilter.filterLiveCausal` live during `MEASURING`, surfacing `artifactRatePct` while suppressing `highArtifactWarning` below warmup (`< 20` evaluated input beats or `< 2` flagged input artifacts), transitioning cleanly at the exact `19 -> 20` evaluated-beat threshold (`>= 2` artifacts, `> 5.0%`), clearing when cumulative rate drops `<= 5.0%`, and emitting post-warmup warnings on sustained physiological outliers (`testLiveArtifactWarningWarmupGate_suppressesBelowWarmupAndTransitionsAtExactThreshold_TST_PER_040_4`, `testLiveArtifactWarningWarmupGate_singleArtifactAtThresholdStaysSuppressed_andPostWarmupOutliersTrigger_TST_PER_040_4`).
  • Verify that reaching `t = targetSec` with bidirectional artifact rate `> 5.0%` and live RR enters `EXTENDING`, exits early and auto-saves immediately as soon as bidirectional rate drops `< 4.0%` (persisting actual `durationSec`, e.g., `78 s`), aborts immediately to `READY` with `morning_hrv_extension_aborted_dropout` + resilient wellness save on `> 5 s` RR dropout or HR disconnect, and skips `EXTENDING` when RR is already stale at `t = targetSec`.
  • Verify that completed measurement runs post-hoc `RrArtifactFilter.filterBidirectional` and `HrvSignalQualityAnalyzer` unconditionally as the single source of truth for persisted metrics and final quality verdicts (`highArtifactWarning`, `HrvSignalQualityStatus`), even on `< 20`-beat high-artifact sessions, while clean full sessions with an early RSA fluctuation finish `VALID` (`testLiveArtifactWarningWarmupGate_preservesFinalMeasurementQualityVerdict_TST_PER_040_4`).
  • Verify that `cancelMeasurement()` and `resetMeasurement()` (discard) clear `highArtifactWarning`, `artifactRatePct`, `computedEntry`, `readinessResult`, and `isSaved` on transition back to `MorningHrvPhase.READY` (`testCancelAndResetMeasurement_clearsHighArtifactWarningAndResults_TST_PER_040_4`).
  5. *Auto-Save Clean Completion, `+60 s` Extension Cap & Manual Finish, Poor-Quality / `INSUFFICIENT_DATA` Guard, `NonCancellable` Discard/Save/Done-Flush & Explicit `isAutoSaved` Test (`TST-PER-040.5`, `MorningHrvAdaptiveExtensionViewModelTest#testHardCapAtPlus60s_finalizesAndAutoSavesIfAtOrBelow5Percent_TST_PER_040_5`, `MorningHrvAdaptiveExtensionViewModelTest#testHardCapAtPlus60s_finalizesWithHighArtifactWarningIfStillAbove5Percent_TST_PER_040_5`, `MorningHrvAdaptiveExtensionViewModelTest#testManualFinishExtensionNow_finalizesImmediatelyWithActualDuration_TST_PER_040_5`, `MorningHrvAdaptiveExtensionViewModelTest#testFinishExtensionNowDuringInFlightCapFinalization_doesNotCancelOrFreezeExtending_TST_PER_040_5`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testCleanCompletion_autoSavesWithNullWellness_emitsMutationAndAutoSavedEvent_TST_PER_040_5`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testDiscardAutoSavedReading_deletesRowRecomputesPrimaryEmitsMutationAndResetsToReady_TST_PER_040_5`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testInsufficientDataDropouts_doNotAutoSave_andManualSaveMarksNonAutoSaved_TST_PER_040_5`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testDiscardAndWellnessSave_surviveCallerScopeCancellationViaNonCancellable_TST_PER_040_5`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testOnDoneClicked_withUnsavedPostCompletionWellnessEdits_persistsInPlaceBeforeFinishingAndGuardsDoubleTap_TST_PER_040_5`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testOnDoneClicked_withoutUnsavedWellnessEdits_invokesOnFinishedImmediatelyWithoutExtraWrite_TST_PER_040_5`, `MorningHrvLayoutStabilityUiTest#testPinnedDoneButton_dispatchesDedicatedOnDoneCallbackDistinctFromTopBarBack_TST_PER_040_5`, `MorningHrvAutoSaveScreenTest#testCompletedCleanAutoSaved_placesSavedIndicatorAndDiscardAboveWellness_TST_PER_040_5`, `MorningHrvAutoSaveScreenTest#testCompletedManualSave_showsSavedNotAutoSavedBanner_TST_PER_040_5`, `MorningHrvCheckViewModelTest#testPreSaveReadinessPreviewInMemory_TST_PER_040_5`)*:
  • Verify clean completion (`artifactRatePct <= 5.0%`, `signalQualityStatus == VALID`, `rmssdMs > 0.0`) immediately auto-saves to `HrvReadinessRepository` with all 5 wellness columns `null`, sets `savedEntryId`, `isSaved = true`, & `isAutoSaved = true`, emits `readinessMutationEvents` + `autoSavedEvents` + `toastMessageResEvents`, and displays `morning_hrv_auto_saved_indicator` + *"Discard"* directly beneath `ReadinessResultCard` above the wellness section.
  • Verify `+60 s` extension hard cap auto-saves when final bidirectional rate `<= 5.0%` (`durationSec = targetSec + 60`) and falls back to unsaved `COMPLETED` with high-artifact warning + Save/Discard when still `> 5.0%`; verify manual `finishExtensionNow()` finalizes immediately (idempotent on rapid double-tap) with actual recorded `durationSec`.
  • Verify poor-quality or dropout completions (`artifactRatePct > 5.0%`, `SMOOTHED_STREAM`/`QUANTIZED_SYNTHETIC`/`HIGH_ARTIFACTS`, `INSUFFICIENT_DATA` 1-beat / 15-beat `< 30`-beat dropout, or `rmssdMs <= 0.0`) do **not** auto-save (`isSaved = false`, `isAutoSaved = false`, `recommendDiscard = true`), preview `ReadinessStatus` in-memory, and show primary filled *"Discard"* + secondary outlined *"Save"* directly beneath `ReadinessResultCard`; manual save sets `isSaved = true, isAutoSaved = false` and renders *"Saved"* (not *"Automatically saved"*).
  • Verify tapping *"Discard"*, *"Save"*, *"Save Morning Wellness"*, or the pinned `COMPLETED` *"Done"* CTA completes SQLite mutations via ViewModel-owned `viewModelScope` + `withContext(NonCancellable)` even when a caller coroutine cancels immediately: `onDoneClicked(onFinished)` persists unsaved post-completion Sleep/Wellness/Tags/Notes edits in-place into `savedEntryId` before invoking `onFinished` once (with double-tap guard), invokes `onFinished` immediately when no unsaved edits exist, and `MorningHrvCheckContent` dispatches the pinned `Done` button strictly to `onDone` distinct from top-bar `onNavigateBack`.
  6. *Localization Parity, Expanded `(i)` Info Sheet, Stress Locales & Semantic Color Audit (`TST-PER-040.6`, `MorningHrvLayoutStabilityUiTest#testPinnedLiveBarAndActiveInfoSlot_stressLocales_360dp_fontScale1_0And1_3_TST_PER_040_6`, `MorningHrvLayoutStabilityUiTest#testCaptureUnifiedReadyAndActiveDeLightDarkScreenshot_ATT_10349`, `MorningHrvLayoutStabilityUiTest#testCaptureCompletedUnscrolledVsScrolledDeLightDarkScreenshot_ATT_10349`, `MorningHrvLayoutStabilityUiTest#testCaptureReadyAndCompletedStress1_3xDePlScreenshot_ATT_10349`, `MorningHrvLayoutStabilityUiTest#testCaptureNominalVsWarningSlotEnLightDarkScreenshot_ATT_10325`, `MorningHrvLayoutStabilityUiTest#testCaptureNominalVsWarningSlotDeLightDarkScreenshot_ATT_10325`, `MorningHrvLayoutStabilityUiTest#testCaptureNominalVsWarningSlotPlStressScreenshot_ATT_10325`, `MorningHrvAutoStartAndProgressUiTest#testStabilizingPinnedWithExpandedControls_stressLocales_360dp_fontScale1_3_zeroMidWordWrap_Rule8_5`, `MorningHrvAutoStartAndProgressUiTest#testCaptureStabilizingPinnedDeLightDarkScreenshot_ATT_10096`, `MorningHrvAutoStartAndProgressUiTest#testCaptureMeasuringAndExtendingUnifiedProgressDeLightDarkScreenshot_ATT_10096`, `MorningHrvAdaptiveExtensionUiTest#testExtendingControls_stressLocales_360dp_fontScale1_3_zeroMidWordWrap_TST_PER_040_6`, `MorningHrvAdaptiveExtensionUiTest#testExtendingPacingCardButtons_stressLocales_360dp_fontScale1_3_zeroMidWordWrap_TST_PER_040_6`, `MorningHrvCompactHeaderAndPinnedBarUiTest#testExpandedInfoSheet_displaysMorningProtocolAndWellnessSections_TST_PER_040_6`, `MorningHrvCompactHeaderAndPinnedBarUiTest#testPinnedLiveBarAndAutoSavedBanner_stressLocales_360dp_fontScale1_3_TST_PER_040_6`, `HrvInfoBottomSheetTest#testNineLocaleLocalizationParity_allHrvInfoStringsPresentInStringsHrvXml`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`)*:
  • Verify 100% translation parity across all 9 locales in `strings_hrv.xml` with zero hardcoded English, inline emojis, or `Locale.US` formatters, including ATT-10004 adaptive extension strings, ATT-10165 pinned in-place phase/warning/lock strings, and ATT-10325 fixed-height active info/warning slot strings (`morning_hrv_active_slot_*`), verifying zero clipping, overlap, ellipsis, height growth, or mid-word orphan breaks across all 7 active states on `en`/`de`/`pl`/`fr`/`es` at `360.dp @ 1.0x/1.3x`.
  • Verify `morning_hrv_instructions_desc` across all 9 locales does not contain bladder emptying phrasing and verifies rest phrasing (`TranslationParityTest.kt`).
  • Verify zero raw `Color.White` literals on readiness pills, adhering to `TTColor.ReadinessOnStatus`.
  7. *Tier 1 Clean-Room Targeted Regression Execution (`TST-PER-040.7`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.hrv.*" --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest" --tests "com.atrainingtracker.trainingtracker.build.*"` verifying 100% clean-room test pass rate.

### TST-PER-041: **Longitudinal HRV Readiness Trend, Posture SWC Corridor & Periods Integration Suite** [Verified]
- **Requirement(s)**: `REQ-PER-033` (`REQ-PER-033.1`..`REQ-PER-033.6`)
- **Component**: `HrvReadinessTrendMathTest.kt`, `HrvReadinessTrendCardTest.kt`, `HrvReadinessTrendCardUiTest.kt`, `HrvReadinessRepositoryTest.kt`, `AthleteProfileViewModelHrvTest.kt`, `PeriodsViewModelTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-3557`, `ATT-6721`, `ATT-9908`, `ATT-9909`, `ATT-9910`, `ATT-10520`
- **Test Description**:
  1. *Posture Filtering, Deduplication & Series Calculation Test (`TST-PER-041.1`, `HrvReadinessTrendMathTest#testResolveAvailablePostures_excludesStandaloneWellnessRowsWithoutHrvMetrics_TST_PER_041`, `HrvReadinessRepositoryTest#readinessMutationEvents_sharedAcrossSeparateRepositoryInstances_TST_PER_041`)*:
  • Verify that `HrvReadinessTrendMath.calculateTrendSeries` segregates entries by posture, selects daily primary readings (`is_primary_for_day` then timestamp), and filters out artifact rate > 5.0%.
  • Verify `resolveAvailablePostures` excludes standalone wellness-only rows lacking HRV metrics (`rmssdMs == null`) and picks the posture with the highest count of valid HRV readings.
  • Verify `HrvReadinessRepository.readinessMutationEvents` propagates inserts, updates, and deletes immediately across separate repository instances.
  • Verify retention of daily training loads on days without morning HRV readings, and calendar-day epoch projection.
  2. *7-Day Rolling Mean & 60-Day Bessel-Corrected SWC Corridor Test (`TST-PER-041.2`, `HrvReadinessTrendMathTest.kt`)*:
  • Verify 7-day rolling window: null if $N_{7d} < 3$, mean of daily $\ln(\text{rMSSD})$ when $N_{7d} \ge 3$.
  • Verify 60-day baseline corridor: null if $N_{60d} < 14$, $\mu_{60d} \pm 0.5\sigma_{60d}$ with $N-1$ Bessel denominator when $N_{60d} \ge 14$.
  • Verify status classification: `OPTIMAL`, `FATIGUED_LOW`, `ABOVE_NORMAL`, `CALIBRATING`.
  3. *Half-Day Training Load Geometry, Unique Nice-Step Y-Axis Ticks, Touch Scrubbing & Compose Stress-Locale Layout Test (`TST-PER-041.3`, `HrvReadinessTrendMathTest#testComputeXAxisGeometry_trainingLoadCenteredAtExactHalfDayMidpointBetweenConsecutiveDays_TST_PER_041`, `HrvReadinessTrendMathTest#testComputeXAxisGeometry_rightEdgePaddingPreventsClippingOnFinalDayLoadBar_TST_PER_041`, `HrvReadinessTrendMathTest#testComputeXAxisGeometry_multiDayGapPreservesCalendarHalfDayOffset_TST_PER_041`, `HrvReadinessTrendMathTest#testComputeXAxisGeometry_singleDayWithAndWithoutLoad_TST_PER_041`, `HrvReadinessTrendMathTest#testFindNearestPoint_withTrainingLoadAssociatesDayDLoadBarWithDayD_TST_PER_041`, `HrvReadinessTrendMathTest#testComputeYAxisSpec_narrowLnRmssdSpanProducesUniqueTwoDecimalLocaleTicks_TST_PER_041`, `HrvReadinessTrendMathTest#testComputeYAxisSpec_wideLnRmssdAndRmssdSpansProduceCleanUniqueNiceSteps_TST_PER_041`, `HrvReadinessTrendMathTest#testComputeXAxisGeometry_sparseTwoPointHorizontalPaddingPreservesHalfDayLoadCentering_TST_PER_041`, `HrvReadinessTrendCardUiTest#testHrvReadinessTrendCard_rendersHalfDayLoadBarsAndSupportsHorizontalScrub_TST_PER_041`, `HrvReadinessTrendCardUiTest#testFormatHrvTrendTooltipLines_associatesDayDTrainingLoadWithDayDInEnAndDe_TST_PER_041`, `HrvReadinessTrendCardUiTest#testHrvReadinessTrendChart_rendersSingleDayAndMultiDayGapWithLoad_TST_PER_041`, `HrvReadinessTrendCardUiTest#testHrvReadinessTrendCard_stressLocales360dpFontScale1_3RenderWithoutClipping_TST_PER_041`, `HrvReadinessTrendCardUiTest#testHrvReadinessTrendCard_dedicatedLoadRowCompactCohortBadgesAndInlineLegendInGerman_TST_PER_041`)*:
  • Verify `HrvReadinessTrendMath.computeXAxisGeometry` centers every Day `D` training-load bar at `D + 0.5` (`0.5 * (x(hrv, D) + x(hrv, D + 1))`), preserves proportional calendar offset across multi-day gaps and single-day windows, reserves trailing domain/pixel clearance preventing clipping on `D_last + 0.5` and dense 180-day windows, and applies subtle symmetric horizontal plot edge padding (`12.dp` base, `8%` sparse inset on 2–3 day series) so sparse 2-point data never hugs the left/right edges.
  • Verify `HrvReadinessTrendMath.computeYAxisSpec` produces enclosing nice-step ticks with strictly unique locale-formatted labels across narrow (`< 0.4` -> 2 decimal places, e.g., `2,40..2,60`), wide, ultra-narrow, degenerate flat, and `rMSSD` spans in `de` and `en`.
  • Verify feature-aware `findNearestPoint` and `scrubCursorX` associate Day `D`'s training-load bar unambiguously with Day `D` (including workout-only days), highlight Day `D`'s bar, and format localized Day `D` training load in `formatHrvTrendTooltipLines` (`en` and `de`).
  • Verify Compose Robolectric rendering of `HrvReadinessTrendCard` & `HrvReadinessTrendChart` across horizontal scrub gestures, compact single-row cohort `FlowRow` (`Sitzend` + `Optisches PPI`), dedicated `Trainingsbelastung` compact switch row strictly below full-width `ln(rMSSD) | rMSSD (ms)` without right-edge clipping, passive inline `FlowRow` legend, single-day/multi-day gaps, and `360.dp @ 1.3x` stress locales (`de`, `pl`).
  4. *Reactive Trend Refresh, Training Load Parity & Graceful Empty State Test (`TST-PER-041.4`, `AthleteProfileViewModelHrvTest#testAutoSavedMorningHrvFromSeparateRepository_immediatelyRefreshesTrendSeriesAcrossPostureAndModality_TST_PER_041`, `AthleteProfileViewModelHrvTest#testMutationReload_doesNotBlockLocalHrvRefreshBehindHealthConnectSync_TST_PER_041`, `AthleteProfileViewModelHrvTest#testHrvTrainingLoad_walkWithoutPowerHrOrRpeContributesZeroLoad_TST_PER_041`, `AthleteProfileViewModelHrvTest#testHrvTrainingLoad_hrRunAndRideResolveSportSpecificHrTss_TST_PER_041`, `AthleteProfileViewModelHrvTest#testHrvTrainingLoad_rpeOnlyWorkoutUsesCalculateRpeTss_TST_PER_041`, `AthleteProfileViewModelHrvTest#testHrvTrainingLoad_matchesPmcSummaryDailyTssDayByDay_TST_PER_041`, `AthleteProfileViewModelHrvTest#testHrvTrainingLoad_reactivelyRecomputesWhenThresholdsChange_TST_PER_041`, `PeriodsViewModelTest.kt`)*:
  • Verify `AthleteProfileViewModel` refreshes `hrvTrendSeries` immediately upon `readinessMutationEvents` emitted by a separate `HrvReadinessRepository` instance without blocking behind Health Connect sync, focusing newly inserted or in-place merged morning HRV readings across posture (`SUPINE` vs `OVERNIGHT_WEARABLE`) and sensor modality (`OPTICAL_PPI` vs `ECG`).
  • Verify `AthleteProfileViewModel.dailyTrainingLoadsFlow` derives daily TSS via `PowerPhysiologyCalculator.resolveWorkoutTrainingLoad()` (`0.0` for workouts lacking power/HR/RPE, sport-specific `hrTSS`, `calculateRpeTss` for RPE-only, exact day-by-day parity with `pmcSummaryFlow`, and reactive recomputation on `FTP`/`HR_REST`/`HR_MAX`/`LTHR` changes).
  • Verify `PeriodsViewModel` operates cleanly without `HrvReadinessRepository` dependencies (`REQ-UI-513.3`).
  5. *9-Language Localization Parity Test (`TST-PER-041.5`, `TranslationParityTest.kt`)*:
  • Verify all new HRV readiness trend strings in `strings_hrv.xml` match 100% across all 9 locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) with valid format specifiers.
  6. *Tier 1 Clean-Room Targeted Regression Execution (`TST-PER-041.6`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*" --tests "com.atrainingtracker.trainingtracker.database.hrv.*" --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest" --tests "com.atrainingtracker.trainingtracker.build.*"` verifying 100% clean-room test pass rate.

### TST-PER-042: **Lossless WorkoutRrIntervals, Centered Recompute & Garmin FIT HrvMesg Suite** [Verified]
- **Requirement(s)**: `REQ-PER-034` (`REQ-PER-034.1`..`REQ-PER-034.6`)
- **Component**: `WorkoutRrDatabaseManagerTest.kt`, `RrBeatTimestampReconstructionTest.kt`, `HrvPostWorkoutRecomputerTest.kt`, `FitFileWriterHrvTest.kt`, `LegacyImportEngineFitHrvTest.kt`, `TrackerServiceTest.kt`
- **Jira**: `ATT-3543`, `ATT-6716`, `ATT-10834`
- **Test Description**:
  1. *WorkoutRrDatabaseManager & Schema Integrity Test (`TST-PER-042.1`, `WorkoutRrDatabaseManagerTest.kt`)*:
  • Verify creation of table `workout_rr_intervals` with columns `workout_id`, `beat_index`, `beat_timestamp_ms`, `rr_ms`, `artifact_flag`, `gap_beats`.
  • Verify `UNIQUE(workout_id, beat_index)` index in `WorkoutRrDbHelper` v2 and upgrade path from v1.
  • Verify batch insertion, conflict handling, and query by `workout_id` ordered by `beat_index`.
  • Verify cascading deletion via `WorkoutDeletionHelper` when parent workout is removed.
  • Verify registration in `DatabaseSchemaRegistry`.
  2. *Beat Timestamp Reconstruction & Incremental Flushing Test (`TST-PER-042.2`, `RrBeatTimestampReconstructionTest.kt`, `TrackerServiceTest.kt`)*:
  • Verify cumulative timestamp progression $t_k = t_{k-1} + \text{rr\_ms}_k$ preserves exact interval durations.
  • Verify drift resynchronization when $|t_{\text{pkt}} - t_{\text{beat}}| > 2000\text{ ms}$.
  • Verify gating in `TrackerService`: ignore pre-start and paused beats (`workoutId <= 0`).
  • Verify periodic batched flushing to SQLite and restoration of `mRrBeatIndexCounter` to `MAX(beat_index) + 1` on workout resume.
  3. *Two-Pointer 5s Grid Recomputation & Session SDNN Test (`TST-PER-042.3`, `HrvPostWorkoutRecomputerTest.kt`, updated `ATT-10834`)*:
  • Verify two-pointer centered sliding window evaluation for DFA $\alpha_1$ ($t \pm 60\text{s}$) and $\text{rMSSD}$ ($t \pm 30\text{s}$) on a 5s grid, step-latching values to intermediate 1-Hz samples.
  • Verify existing virtual `HRV_* (HRV metrics)` columns (`HRV_DFA_A1`, `HRV_RMSSD`, `HRV_ARTIFACT_RATE`, `HRV_SDNN`, and `DeviceType.HRV_METRICS` DB-resolved aliases) are updated identically to zero-phase primary `HRV_*` and `HRV_* (Polar H10)` columns, without fabricating absent `HRV metrics` columns on legacy tables or overwriting sibling physical HRM columns (`Garmin HRM-Pro`) / ambiguous multi-H10 columns.
  • Verify $O(N)$ computational scaling on multi-hour synthetic datasets.
  • Verify calculation and persistence of unbiased session `SDNN` into `WorkoutSummaries` session extrema.
  • Verify clean sequencing after `endWorkout()` summary extrema and dispatch of `WorkoutRepository.refreshWorkout(workoutId)`.
  4. *Garmin FIT HrvMesg Export Interleaving Test (`TST-PER-042.4`, `FitFileWriterHrvTest.kt`)*:
  • Verify `FitFileWriter` exports standard `HrvMesg` messages interleaved with `RecordMesg` trackpoints when RR data exists.
  • Verify time intervals are scaled in fractional seconds (FIT standard).
  • Verify workouts without RR intervals write zero `HrvMesg` messages.
  5. *Multi-Minute Garmin FIT Import & Anchor Reconstruction Test (`TST-PER-042.5`, `LegacyImportEngineFitHrvTest.kt`)*:
  • Verify `FitWorkoutParser` associates `HrvMesg` intervals with chronological `RecordMesg` timestamp anchors (`FitRrBeat(rrMs, anchorTimestampMs)`).
  • Verify `LegacyImportEngine` passes active anchor timestamps to reconstructor, preventing false 2000 ms collapse across multi-minute workouts.
  • Verify extracted beats are persisted in `WorkoutRr.db` and non-null post-workout centered HRV streams are recomputed across the entire workout duration.
  6. *Tier 1 Clean-Room Targeted Regression Execution (`TST-PER-042.6`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.database.hrv.*" --tests "com.atrainingtracker.trainingtracker.exporter.writer.*" --tests "com.atrainingtracker.trainingtracker.migration.*" --tests "com.atrainingtracker.trainingtracker.tracker.*" --tests "com.atrainingtracker.trainingtracker.build.*"` verifying 100% clean-room test pass rate.

### TST-PER-043: **Interactive DFA a1/rMSSD Charts & a1 Scatter Plot Suite** [Verified]
- **Requirement(s)**: `REQ-PER-035` (`REQ-PER-035.1`..`REQ-PER-035.6`)
- **Component**: `TelemetryMetricGraphHrvTest.kt`, `HrvAlpha1ScatterChartTest.kt`, `HrvPathPointEnrichmentTest.kt`, `ThemeColorCentralizationAuditTest`, `TranslationParityTest`
- **Jira**: `ATT-3544`, `ATT-6717`, `ATT-10311`
- **Test Description**:
  1. *PathPoint HRV Enrichment Unit Test (`TST-PER-043.1`, `HrvPathPointEnrichmentTest.kt`)*:
  • Verify `WorkoutRepository` enriches `PathPoint` instances with `hrvDfaA1`, `hrvRmssd`, and `hrvArtifactRate` from `WorkoutSamples.db`.
  • Verify `@JvmOverloads` constructor backwards compatibility when HRV parameters are omitted (defaults to null).
  2. *TelemetryMetricGraph DFA a1 & rMSSD Tracks (`TST-PER-043.2`, `TelemetryMetricGraphHrvTest.kt`)*:
  • Verify `TelemetryMetricGraph` renders continuous paths for `TelemetryMetricType.HRV_DFA_A1` and `TelemetryMetricType.HRV_RMSSD`.
  • Verify horizontal plot bounds (`startPadding = 50.dp`) match `ElevationProfile` and other telemetry graphs per Rule 64.
  • Verify dashed horizontal threshold lines and Y-axis labels at athlete-configured `dfaA1ThresholdT1` and `dfaA1ThresholdT2` (defaulting to 0.75 and 0.50) when `metricType == HRV_DFA_A1`.
  • Verify Y-axis clamped within $[0.2, 1.4]$ for DFA $\alpha_1$.
  3. *Artifact Gap & Non-Interpolation Hatching Test (`TST-PER-043.3`, `TelemetryMetricGraphHrvTest.kt`)*:
  • Verify path breaks and does NOT draw continuous line segments across dropouts where `hrvArtifactRate > 5.0%` or `hrvDfaA1 == null`.
  • Verify hatched background path overlay is rendered across artifact-suppressed regions.
  4. *HrvAlpha1ScatterChart Dynamics & Regression Line Test (`TST-PER-043.4`, `HrvAlpha1ScatterChartTest.kt`)*:
  • Verify scatter points are plotted for $(\text{HR}, \alpha_1)$, $(\text{Power}, \alpha_1)$, and $(\text{Pace}, \alpha_1)$ strictly within valid transition domain $\alpha_1 \in [0.35, 1.15]$ and artifact rate $\le 5\%$ with 5-second sample decimation.
  • Verify ordinary least squares linear regression slope ($m$) and intercept ($b$) calculation with athlete-configured threshold intersection estimates.
  • Verify graceful fallback/empty state when zero valid points exist.
  5. *9-Language Localization & Color Centralization Audit (`TST-PER-043.5`)*:
  • Execute `TranslationParityTest` verifying all 9 locales match with 100% parity for new `strings_hrv.xml` keys.
  • Execute `ThemeColorCentralizationAuditTest` verifying all chart and card colors use centralized `TTColor` tokens.
  6. *Tier 1 Clean-Room Targeted Regression Execution (`TST-PER-043.6`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.map.*" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.*" --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest" --tests "com.atrainingtracker.trainingtracker.ui.theme.ThemeColorCentralizationAuditTest" --tests "com.atrainingtracker.trainingtracker.build.*"` verifying 100% clean-room test pass rate.
  7. *Deduplicated Rendering & Wrapper Cleanliness (`TST-PER-043.7`)*:
  • Verify canonical invocation in `WorkoutDetailTabbedContent.kt`, removal from `MapDetailLayout.kt`, and zero references to `ui.aftermath.hrv.*`.
  8. *Slow-to-Fast Pace X-Axis Auto-Scaling, Physiological Gating, Dynamic Subtitles & Non-Breaking Tile Layout (`TST-PER-043.8`, `HrvAlpha1ScatterChartTest.kt`, `HrvAlpha1ScatterChartUiTest.kt`)*:
  • Verify `HrvScatterMath.filterScatterPoints(..., PACE)` emits `speedMps` (`m/s`) so slower pace maps left and faster pace maps right, and `HrvScatterMath.calculateAxisDomain` applies modality-specific padding/minimum span (`HR: ±5 / 15 bpm`, `Power: ±10 / 25 W`, `Pace: ±0.25 m/s / 0.8 m/s`, running floor preventing `0:00` or `166:39 min/km`) in Metric and Imperial units.
  • Verify `HrvScatterMath.calculateLinearRegression` enforces negative slope (`slope < -1e-6`), `R² >= 0.10`, observed $\alpha_1$ span gating (`T1: [T1-0.10, T1+0.10]`, `T2: [T2-0.05, T2+0.10]`), and plausible non-extrapolated bounds, emitting `null` (`--`) and suppressing vertical marker lines when gated while preserving raw scatter points.
  • Verify `HrvAlpha1ScatterCard` displays modality-accurate subtitles (no `"Cycling Power"` on power-free runs), single `>5%` artifact footnote across all 9 locales, unbroken `(α1 = 0.75)` / `(α1 = 0.50)` labels, and synchronized mode switching via hoisted `selectedMode`/`onSelectMode`.

### TST-PER-044: **Confidence-Gated HRVT1/HRVT2 Threshold Estimation & Summary Card Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-036` (`REQ-PER-036.1`..`REQ-PER-036.6`)
- **Component**: `HrvThresholdEstimatorTest.kt`, `HrvThresholdSummaryCardTest.kt`, `TranslationParityTest`
- **Jira**: `ATT-3554`, `ATT-10311`
- **Test Description**:
  1. *Fresh-Window Telemetry Filtering Test (`TST-PER-044.1`, `HrvThresholdEstimatorTest.kt`)*:
  • Verify `HrvThresholdEstimator` ignores samples before $t = 600\text{ s}$ and after $t = 3600\text{ s}$ for free workouts.
  • Verify samples with artifact rate $> 5.0\%$ or $\alpha_1$ outside $[0.35, 1.15]$ are discarded.
  2. *Decimated Grid Decorrelation & R² Calculation Test (`TST-PER-044.2`, `HrvThresholdEstimatorTest.kt`)*:
  • Verify samples are decimated into 60s window averages ($N_{\text{eff}} = \lfloor K / 12 \rfloor$).
  • Verify $R^2$ is computed against decimated points rather than 5s raw points, preventing autocorrelation bias.
  • Verify continuous ramp Mean Response Time correction ($\tau_{\text{MRT}} = 45\text{ s}$) shifts timestamps accurately.
  3. *Independent Span Gating & Extrapolation Prevention Test (`TST-PER-044.3`, `HrvThresholdEstimatorTest.kt`)*:
  • Verify session with $\alpha_1 \in [0.60, 1.05]$ emits valid $HRVT_1$ and returns $HRVT_2 = \text{null}$ with diagnostic reason `INSUFFICIENT_SPAN`.
  • Verify session with $\alpha_1 \in [0.45, 0.60]$ emits valid $HRVT_2$ and returns $HRVT_1 = \text{null}$ with diagnostic reason `INSUFFICIENT_SPAN`.
  • Verify out-of-span linear extrapolation is strictly prevented.
  4. *Three-Tier Confidence Classification & Diagnostic Reasons Test (`TST-PER-044.4`, `HrvThresholdEstimatorTest.kt`)*:
  • Verify `HIGH` confidence assignment when span met, $R^2 \ge 0.70$, artifact rate $\le 3\%$, and $N_{\text{eff}} \ge 10$.
  • Verify `MEDIUM` confidence assignment when span met, $R^2 \ge 0.55$, artifact rate $\le 5\%$, and $N_{\text{eff}} \ge 8$.
  • Verify `LOW` confidence assignment when $R^2 < 0.55$, artifact rate $> 5\%$, or $N_{\text{eff}} < 8$, with accurate localized diagnostic messages.
  5. *HrvThresholdSummaryCard Compose Rendering Test (`TST-PER-044.5`, `HrvThresholdSummaryCardTest.kt`)*:
  • Verify card displays estimated $HRVT_1$ and $HRVT_2$ values with appropriate units (bpm, W, min/km).
  • Verify protocol provenance badge (`FREE_WORKOUT`, `GUIDED_STEP`, `GUIDED_RAMP`) and confidence chip rendering.
  • Verify graceful omission when workout lacks HRV data.
  6. *9-Language Localization Parity Test (`TST-PER-044.6`, `TranslationParityTest`)*:
  • Verify all new strings in `strings_hrv.xml` exist across all 9 language directories with identical XML keys, parameter specifiers, and literal `\n` linebreaks.
  7. *Tier 1 Clean-Room Targeted Regression Execution (`TST-PER-044.7`)*:
  • Execute targeted unit tests `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.*" --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest" --tests "com.atrainingtracker.trainingtracker.build.*"` verifying 100% clean-room test pass rate.
  8. *Low-`R²` Noise Gating, Synchronized Modality State, Stress-Locale Clearance & Provenance Copy (`TST-PER-044.8`, `HrvThresholdEstimatorTest.kt`, `HrvAlpha1ScatterChartUiTest.kt`, `HrvThresholdSummaryCardTest.kt`)*:
  • Verify `HrvThresholdEstimator` suppresses threshold intensities (`null`) with `ThresholdConfidence.LOW` whenever `R² < 0.10` or Pace exceeds `1.0 s/m` (`16:40 min/km`), matching Card 1 `--` output on noisy flat scatter.
  • Verify hoisted `selectedMode` / `onSelectMode` keeps `HrvAlpha1ScatterCard` and `HrvThresholdSummaryCard` synchronized in lockstep with unified default modality and modality-appropriate threshold labels.
  • Verify `FlowRow` confidence row maintains `>= 8.dp` clearance between confidence badge and `N: ...` stats across `en`, `de`, `pl` at `360.dp @ 1.3x` via `StressLocaleComposeTestHelper`, and verify `values-de` renders `"Frischefenster"` and `values-pl` renders `"świeże okno 10–60 min"`.

### TST-RAD-005: **Workout Traffic Persistence, Summary Model & Card Rendering Contract Test** [Verified]
- **Requirement(s)**: `REQ-RAD-005` (`REQ-RAD-005.1`, `REQ-RAD-005.2.1`..`.2.3`, `REQ-RAD-005.3`)
- **Component**: `WorkoutExportHeader.kt`, `WorkoutRepository.kt`, `WorkoutDataMapper.kt`, `RadarTrafficSummaryCalculator.kt`, `RadarTrafficSummaryCalculatorTest.kt`, `RadarTrafficSummaryCard.kt`, `RadarTrafficSummaryCardTest.kt`, `RadarTrafficSummaryTest.kt`, `RadarTrafficSummaryFormatter.kt`, `RadarTrafficSummaryFormatterTest.kt`, `WorkoutRepositoryTelemetryTest.kt`, `StravaUploaderRadarSummaryTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-5088`, `ATT-10551`, `ATT-10732`
- **Test Description**:
  1. *Sample Streaming, Radar-Presence & Persistence Contract Test (`TST-RAD-005.1`, `WorkoutRepositoryTelemetryTest.kt`)*: Verify `WorkoutSampleRecord` parses latched radar metrics (`radarThreatCount`, `radarClosestDistanceM`, `radarApproachSpeedMps`, `radarVehicleCount`, `radarPassingDistanceM`, `radarLargeVehicleCount`) with zero SQLite schema migrations, and verify `WorkoutRepository.hasRadarData()` returns `true` for `RADAR_VEHICLE_COUNT == 0.0` extrema, `RADAR_APPROACH_SPEED_mps` extrema, mid-ride radar connects (row 1 `NULL`, later row non-`NULL`), or `RADAR_CLOSEST_DISTANCE_m`-only non-`NULL` samples while returning `false` on empty 0-row tables and non-radar tables whose pre-created 6 radar columns are all `NULL`.
  2. *Event-Based High-Threat Pass, Zero-Overtake Radar Presence, Clearance Plausibility & Spike-Resistant Speed Summary Tests (`TST-RAD-005.2`, `RadarTrafficSummaryCalculatorTest.kt`, `RadarTrafficSummaryTest.kt`, `WorkoutRepositoryTelemetryTest.kt`, `RadarTrafficSummaryFormatterTest.kt`, `StravaUploaderRadarSummaryTest.kt`)*: Verify `RadarTrafficSummaryCalculator`, `WorkoutRepository.computeRadarTrafficSummaryFromSamples()`, and `WorkoutDataMapper.resolveRadarTrafficSummary()` return `null` when no radar telemetry is recorded (or `totalVehiclesVal < 0.0` / non-finite), return a valid finite `RadarTrafficSummary` with `totalVehicles == 0`, `0.0` densities, recorded trailing approach/vehicle speeds, and `minPassingDistanceM == null` on `0`-overtake radar workouts, preserve event-based `highThreatPassCount`, `0.0..4.0 m` plausible clearance bounds, and isolated-spike rejection, and confirm Strava/share `RadarTrafficSummaryFormatter.format()` cleanly returns `null` without crashes or `NaN` when `totalVehicles == 0`.
  3. *Summary Card Rendering, Zero-Overtake Statistics & Non-Radar Omission Compose UI Test (`TST-RAD-005.3`, `RadarTrafficSummaryCardTest.kt`)*: Verify via Robolectric `createComposeRule()` that `RadarTrafficSummaryCard` renders nothing when `summary == null`, renders full statistics cleanly when `summary.totalVehicles == 0` (`0`, `0.0`/`0,0`, finite speeds, `–` for `minPassingDistanceM == null`, `0` close/heavy/high-threat passes), and passes DE stress-locale (`360.dp`, `100%`/`130%`) wrapping checks and `Rule 8.5` visual inspection.
  4. *9-Language Localization Parity Audit (`TST-RAD-005.4`)*: Verify 100% translation parity across all 9 supported locales in `strings_radar.xml` for all traffic summary card string keys.















### TST-PER-045: **HRV Threshold Training Zone Comparison, Consensus Gating & Power Zone Update Suite** [Verified]
- **Requirement(s)**: `REQ-PER-037` (`REQ-PER-037.1`..`REQ-PER-037.7`)
- **Component**: `HrvZoneComparisonMathTest.kt`, `HrvThresholdSummaryCardTest.kt`, `TranslationParityTest`
- **Jira**: `ATT-3555`, `ATT-7310`, `ATT-10311`, `ATT-10229`
- **Test Description**:
  1. *Power Zone Delta & Ceiling Calculation Test (`TST-PER-045.1`, `HrvZoneComparisonMathTest.kt`)*:
  • Verify `HrvZoneComparisonMath` computes $\Delta P_{\text{T1}} = P_{\text{HRVT1,ss}} - z2Max$ where $z2Max = \text{round}(0.75 \times FTP)$.
  • Verify $\Delta P_{\text{T2}} = P_{\text{HRVT2,ss}} - FTP$ against configured Functional Threshold Power.
  • Verify delta fields evaluate to `null` gracefully when threshold estimates are absent, unestimated (`INSUFFICIENT_SPAN`), or configured FTP is outside `[50, 600]` W (`< 50 W` or `> 600 W`).
  2. *Informational Heart Rate Comparison & Non-Overwrite Invariant Test (`TST-PER-045.2`, `HrvZoneComparisonMathTest.kt`)*:
  • Verify $\Delta \text{HR}_{\text{T1}} = \text{HR}_{\text{HRVT1}} - z2Max$ and $\% HR_{\max} = \text{round}(100 \times \text{HR}_{\text{HRVT1}} / HR_{\max})$ calculation.
  • Verify $\Delta \text{HR}_{\text{T2}} = \text{HR}_{\text{HRVT2}} - z4Max$ and $\% HR_{\max}$ calculation.
  • Verify heart rate comparisons produce zero mutations or suggestions to overwrite $HR_{\max}$ or configured HR zones.
  3. *Multi-Session Consensus & Guided Test Gating Logic Test (`TST-PER-045.3`, `HrvZoneComparisonMathTest.kt`)*:
  • Verify consensus gate unlocks (`ConsensusGateStatus.UNLOCKED`) when session protocol is `GUIDED_STEP` or `GUIDED_RAMP` with `Confidence.HIGH`.
  • Verify consensus gate unlocks when $M \ge 3$ distinct recent sessions (within 30 days of current workout timestamp) with `HIGH` or `MEDIUM` confidence have $HRVT_2$ power values within $\pm 10\text{ W}$ ($\max(P) - \min(P) \le 10\text{ W}$).
  • Verify consensus gate locks (`ConsensusGateStatus.LOCKED`) for single free workouts, sessions with `Confidence.LOW`, sessions $> 30$ days old, sessions with spread $> 10\text{ W}$, or when `recentSessions` duplicates the current workout (`workoutId` match or `workoutId == 0L` timestamp match) leaving $< 3$ distinct sessions.
  • Verify `computeComparison()` forwards `currentWorkoutId` and historical `currentTimestampMs` accurately.
  4. *Median FTP Consensus Aggregation Test (`TST-PER-045.4`, `HrvZoneComparisonMathTest.kt`)*:
  • Verify suggested FTP is computed as the statistical median of qualifying sessions (e.g. median of $\{278\text{ W}, 280\text{ W}, 284\text{ W}\} = 280\text{ W}$).
  5. *UI Rendering of Zone Comparison Section & Delta Badges (`TST-PER-045.5`, `HrvThresholdSummaryCardTest.kt`)*:
  • Verify `HrvThresholdSummaryCard` renders Training Zone Comparison section when configured zones exist.
  • Verify power and HR delta chips display formatted $+/-$ deltas and $\% HR_{\max}$ values.
  • Verify "Update Power Zones" button is enabled when unlocked and disabled with explanatory lock reason when locked.
  6. *Confirmation Dialog & SettingsDataStore FTP Update Test (`TST-PER-045.6`, `HrvThresholdSummaryCardTest.kt`)*:
  • Verify clicking "Update Power Zones" launches confirmation dialog displaying target FTP, protocol provenance, ramp slope & MRT adjustment, and MLSS warning.
  • Verify confirming updates `SettingsDataStore.setFtp` and triggers Coggan power zone recalculation while leaving HR zones untouched.
  7. *9-Language Localization Parity Test (`TST-PER-045.7`, `TranslationParityTest`)*:
  • Verify all 18 zone comparison and consensus gating string keys exist with 100% parity across all 9 `strings_hrv.xml` files.
  8. *Threshold-Anchored HR Zone Boundary Calculation Test (`TST-PER-045.8`, `ZoneCalculationMathTest.kt`)*:
  • Verify `calculateThresholdAnchoredHeartRateZones` anchors $Z_2 = HRVT_1$ and $Z_4 = HRVT_2$.
  • Verify $Z_3 = \text{round}((HRVT_1 + HRVT_2)/2.0)$ and $Z_1$ calculation with and without $HR_{\text{rest}}$.
  • Verify integer monotonicity $Z_1 < Z_2 < Z_3 < Z_4 < HR_{\max}$.
  9. *Heart Rate Consensus Gating & Median Aggregation Test (`TST-PER-045.9`, `HrvZoneComparisonMathTest.kt`)*:
  • Verify consensus unlocks on `Confidence.HIGH` Guided Ramp/Step Test or $M \ge 3$ distinct sessions within 30 days of current workout timestamp agreeing within $\le 6\text{ bpm}$.
  • Verify consensus locks on spread $> 6\text{ bpm}$, $< 3$ distinct sessions, or duplicate `currentWorkoutId`/timestamp sessions in `recentSessions`.
  • Verify median calculation for $HRVT_1$ and $HRVT_2$.
  10. *Summary Card HR Zone Update UI & Modal Confirmation Flow Contract Test (`TST-PER-045.10`, `HrvThresholdSummaryCardTest.kt`, `TrackOnMapAftermathViewModelTest.kt`)*:
  • Verify `HrvThresholdSummaryCard` renders "Update HR Zones" button with correct enabled/disabled status.
  • Verify modal confirmation dialog renders current vs new boundaries and triggers `updateHrZones` on confirm.
  • Verify `TrackOnMapAftermathViewModel.updateHrZones` saves zones via `SettingsDataStore.saveCalculatedHeartRateZones(method = "HRVT_ANCHORS")`.
  11. *9-Language Localization Parity for HR Consensus & Confirmation Dialog Test (`TST-PER-045.11`, `TranslationParityTest`)*:
  • Verify all newly added HR zone comparison, consensus gating, and confirmation dialog string keys exist with 100% parity across all 9 `strings_hrv.xml` files.
  12. *Modality-Scoped Zone Comparison Subtitle/Visibility & Aligned HR Tooltip Test (`TST-PER-045.12`, `HrvAlpha1ScatterChartUiTest.kt`, `HrvThresholdSummaryCardTest.kt`, `TranslationParityTest`)*:
  • Verify `HrvThresholdSummaryCard` displays the HR-only zone comparison subtitle (zero `"Coggan Power"` mention) when `!showPowerComparison`, displays the Power-only subtitle when `!showHrComparison`, and omits the HR/Power zone comparison block while inspecting `PACE` mode.
  • Verify `hrv_zone_comparison_hr_tooltip` across all 9 locales aligns with `onUpdateHrZones` / `"Update HR Zones"` and no longer claims HR zones cannot be updated/overwritten.
 (ATT-3555: [Verbesserung] Compare estimated HRVT1/HRVT2 against configured training zones with multi-session consensus and anchor-based updates (ZoneCalculationMath))
 (ATT-7310: [Feature] Enable anchor-based Heart Rate training zone updates from HRVT1/HRVT2 consensus)

### TST-PER-046: **DFA a1 Autonomic Durability, Two-Tier Regimes, Pace Formatting & Drift Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-038` (`REQ-PER-038.1`..`REQ-PER-038.6`)
- **Component**: `HrvDurabilityCalculatorTest.kt`, `HrvDurabilityCardTest.kt`, `WorkoutDataMapperDurabilityTest.kt`, `WorkoutRepositoryTelemetryTest.kt`, `TrackOnMapAftermathViewModelTest.kt`, `TranslationParityTest`
- **Jira**: `ATT-4970`, `ATT-10309`, `ATT-10351`
- **Test Description**:
  1. *Two-Tier Duration Regime Window Selection & Non-Overlap Test (`TST-PER-046.1`, `HrvDurabilityCalculatorTest.kt`)*:
  • Verify Long Endurance (`>= 70 min` / `>= 4,200 s`) bounds fresh baseline to `[900, 2700] s` (`15–45m`), late segment to `> 3600 s` (`>60m`), exposes `LONG_ENDURANCE` metadata (`15..45`, `60..null`), and rejects artifact rate `> 5.0%`.
  • Verify Medium Endurance (`40–70 min` / `2,400..4,199 s`, including `40 min`, `45 min`, `61 min`, `69m55s`) excludes `0–10 min` warmup, compares `10–25m` (`[600, 1500] s`) against strictly non-overlapping final `15 min` `(T - 900, T]`, and exposes `MEDIUM_ENDURANCE` metadata (`10..25`, `46..61` for `61 min`).
  • Verify `< 40 min` (`35 min`, `39m55s`) returns `INSUFFICIENT_DURATION` with `null` drift metrics.
  2. *Iso-Intensity Matched-Power & Pace Bin Filtering Test (`TST-PER-046.2`, `HrvDurabilityCalculatorTest.kt`)*:
  • Verify median reference intensity ($P_{\text{ref}}$ or $v_{\text{ref}}$) computation over the active fresh baseline.
  • Verify sample filtering strictly matches $[0.90 \cdot I_{\text{ref}}, 1.10 \cdot I_{\text{ref}}]$ and applies normalization $\alpha_{1,\text{norm}} = \alpha_1 \cdot (I / I_{\text{ref}})$.
  3. *Autonomic Durability Drift, Tiered Minimum Data Guards & Drift Classification Test (`TST-PER-046.3`, `HrvDurabilityCalculatorTest.kt`)*:
  • Verify drift calculation $\Delta\alpha_{1,\%} = ((\overline{\alpha}_{1,\text{late}} - \overline{\alpha}_{1,\text{fresh}}) / \overline{\alpha}_{1,\text{fresh}}) \times 100\%$.
  • Verify Long Endurance requires `>= 600 s` (`10 min`) and Medium Endurance requires `>= 300 s` (`5 min`) matched samples in both windows; returning `INSUFFICIENT_MATCHED_DATA` (`null` drift) when either window falls short.
  • Verify `classifyDrift` classifies decline `< 10%` as `STABLE`, `10–20%` as `MODERATE_DRIFT`, and `> 20%` as `HIGH_DRIFT`.
  4. *15-Minute Slice Trajectory Aggregation Test (`TST-PER-046.4`, `HrvDurabilityCalculatorTest.kt`)*:
  • Verify mean normalized $\alpha_1$ aggregates across 15-minute slices (`0–15m`, `15–30m`, `30–45m`, `45–60m`, ... for Medium Endurance; `15–30m`, `30–45m`, ... `105–120m` preserved for Long Endurance).
  • Verify slices with zero valid matched points evaluate to `null`.
  5. *ExtremaType Dynamic Persistence & WorkoutData Mapping Test (`TST-PER-046.5`, `WorkoutDataMapperDurabilityTest.kt`)*:
  • Verify `ExtremaType.DFA_A1_FRESH_BASELINE`, `DFA_A1_LATE_MEAN`, and `DFA_A1_DRIFT_PCT` map cleanly to `WorkoutData` with zero SQLite schema migration and retain parameterless `ExtremaType` string resources.
  6. *Behavioral Robolectric Compose UI Rendering, Pace/Power Units & Visual Audit (`TST-PER-046.6`, `HrvDurabilityCardTest.kt`)*:
  • Verify `HrvDurabilityCard` renders dynamic window headers (`Fresh (10–25m)` vs. `Late (46–61m)` for `61 min` run; `Fresh (15–45m)` vs. `Late (>60m)` for `>= 70 min` workout), decoupling classification badges (`Stable (<10%)`, `Moderate Drift (10–20%)`, `High Drift (>20%)`), and 15-minute slice trajectory chips.
  • Verify running workouts format reference intensity via `PaceFormatter().format_with_units(1.0 / refInt)` (`min/km` Metric, `min/mile` Imperial, never raw `m/s`, guarding non-positive/non-finite `refInt`), while cycling power workouts continue displaying `W`.
  • Verify `< 40 min` and non-HRV workouts suppress `HrvDurabilityCard` cleanly.
  • Capture PNG screenshots across Light, Dark, and AMOLED themes and `en`, `de`, `pl` locales (`360.dp`, `GoldenScreenshotOutput`) for mandatory `Rule 8.5` `read_file` visual inspection.
  7. *9-Language Localization Parity Test (`TST-PER-046.7`, `TranslationParityTest`)*:
  • Verify all `hrv_durability_*` string keys exist with 100% parity and positional format specifiers across all 9 `values*/strings_hrv.xml` files.
  8. *Pre-Simplification Time-Series Telemetry, Per-Sample `dt` Integration & Pause-Gap Capping Suite (`TST-PER-046.8`, `HrvDurabilityCalculatorTest.kt`, `HrvDurabilityCardTest.kt`, `WorkoutRepositoryTelemetryTest.kt`, `TrackOnMapAftermathViewModelTest.kt`)*:
  • Verify Monday 61-min run (`3,661` 1-Hz rows: `397 s` fresh matched, `486 s` late matched, `7:43 min/km` / `2.161 m/s`) evaluates `VALID` both at full 1-Hz resolution and on `395` spatially simplified irregular vertices (`~9.3 s` spacing) via per-sample `dt` integration without `<= 5.0 s` clamping.
  • Verify irregular `dt` intervals cap pause/dropout gaps at `MAX_SAMPLE_DT_SEC = 30 s`, assign `0 s` to duplicate timestamps, and compute `dt` on the full timeline prior to artifact/intensity filtering so unmatched intervals never inflate matched duration.
  • Verify `WorkoutRepository.loadWorkoutDetailTelemetry` extracts pre-simplification `hrvTelemetryPath` (`<= 800` uniformly time-sampled HRV points, including non-GPS rows) and precomputed full-resolution `hrvDurabilityResult` in its single pass without allocation on non-HRV workouts.
  • Verify `TrackOnMapAftermathViewModel` preserves pre-simplification `hrvTelemetryPath` and `hrvDurabilityResult` in `AftermathMapUIState` even when `PolyUtil.simplify` collapses `tracks[BEST]` to sparse corner vertices, and `HrvDurabilityCard` renders full-resolution `referenceIntensity` and `slices` both with and without persisted DB scalar summaries.
  (ATT-4970, ATT-10309, ATT-10351)


### TST-PER-047: **PeriodsRepository Memory Footprint, Bounded LRU Cache & Lite Mode Map Verification Suite** [Verified]
- **Requirement(s)**: `REQ-PER-039` (`REQ-PER-039.1`..`REQ-PER-039.4`)
- **Component**: `PeriodsRepository.kt`, `PeriodSummaryCard.kt`, `PeriodMapUtils.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepositoryMemoryTest.kt`
- **Jira**: `ATT-7666`
- **Test Description**:
  1. *Empty workoutIdToPathMap in Singleton StateFlow Test (`TST-PER-047.1`, `PeriodsRepositoryMemoryTest.kt`)*:
     • Load and enrich period summaries with simulated workout polylines.
     • Assert `summary.workoutIdToPathMap.isEmpty()` in `_groupedPeriods` to verify zero eager `LatLng` allocation.
  2. *Bounded polylines Count Test (`TST-PER-047.2`, `PeriodsRepositoryMemoryTest.kt`)*:
     • Enrich a period containing > 10 workouts with polylines.
     • Assert `summary.polylines.size <= 8` (`MAX_SUMMARY_THUMBNAIL_TRACKS`), verifying full collection duplication is eliminated.
  3. *LRU Preview Cache Hit & Eviction Test (`TST-PER-047.3`, `PeriodMapUtilsTest.kt`)*:
     • Invoke `prepareCardMapPreviewSync` repeatedly for the same period summary.
     • Verify cache hit returns identical `PeriodCardMapState` without re-running `PolyUtil.decode`.
     • Verify LRU capacity bounds storage to 64 items.
  4. *GoogleMap Lite Mode Configuration Audit (`TST-PER-047.4`, `PeriodSummaryCardTest.kt`)*:
     • Verify `GoogleMapOptions().liteMode(true)` is provided to `GoogleMap` in `PeriodSummaryCard` when rendering vector polylines.
  5. *Tier 1 Targeted Package Regression Execution (`TST-PER-047.5`)*:
     • `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` asserting 100% pass rate.


### TST-PER-048: **RouteCluster In-Memory Propagation, Filter Chip & Bidirectional Route Sync Test Suite** [Verified]
- **Requirement(s)**: `REQ-PER-040` (`REQ-PER-040.1`..`REQ-PER-040.4`)
- **Component**: `WorkoutClusterRepository.kt`, `WorkoutRepository.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClustersScreen.kt`, `PeriodsViewModel.kt`, `WorkoutSummariesViewModel.kt`, `RoutesRepository.kt`
- **Jira**: `ATT-7758`
- **Test Description**:
  1. *Cluster Rename, Delete, Merge & Split Propagation Test (`TST-PER-048.1`)*:
     • Verify that `WorkoutClusterRepository.updateCluster()`, `deleteCluster()`, `mergeClusters()`, and `splitCluster()` propagate `clusterId`/`clusterName` immediately to `WorkoutRepository._allWorkouts` without mutating `WorkoutData.workoutName`.
     • Verify that `WorkoutClustersViewModel._clusterWorkouts`, `_peekedWorkoutDataWithTrack`, and `_selectedCluster` reflect mutations immediately.
  2. *Periods Peek Sheet Reactive Reconciliation Test (`TST-PER-048.2`)*:
     • Verify that `PeriodsViewModel._peekedWorkoutDataWithTrack` reconciles immediately when `WorkoutRepository.allWorkouts` emits an updated `WorkoutData`.
  3. *Active Filter Chip & Filter Criteria Live Synchronization Test (`TST-PER-048.3`)*:
     • Verify that `WorkoutSummariesViewModel.filterCriteria` updates `clusterName` on rename, clears on delete, and transitions on merge.
  4. *Bidirectional Non-Recursive Route-Cluster Name Sync Test (`TST-PER-048.4`)*:
     • Verify that `WorkoutClusterRepository.updateCluster()` syncs linked routes in `RoutesRepository` without infinite recursion, and `RoutesRepository.updateRouteSummary()` refreshes `WorkoutClusterRepository` and propagates to `WorkoutRepository`.
  5. *Plain JVM Isolation & Targeted Regression Test (`TST-PER-048.5`)*:
     • Verify all unit tests pass under plain JVM without `PreferenceManager`/IO leaks (`coding_standards.md` §5.5).


### TST-PER-049: **RouteCluster Whitespace Normalization & Startup/Refresh Self-Healing Test Suite** [Verified]
- **Requirement(s)**: `REQ-PER-041` (`REQ-PER-041.1`, `REQ-PER-041.2`)
- **Component**: `WorkoutClusterDatabaseManager.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `WorkoutClustersViewModel.kt`, `EditWorkoutViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `RoutesRepository.kt`
- **Jira**: `ATT-7757`
- **Test Description**:
  1. *Write, Lookup & Auto-Naming Whitespace Normalization Test (`TST-PER-049.1`)*:
     • Verify that `updateClusterIdentity`, `addManualCluster`, `executeClusterSplit`, `EditWorkoutViewModel.createNewCluster`, `manuallyCreateCluster`, `syncRouteNameChange`, `splitCluster`, `insertCluster`, `updateCluster`, `isNameTaken`, `findUniqueClusterName`, and `formatClusterWorkoutName` trim leading/trailing whitespace, reject blank-only names, and never emit `"  #N"` double spaces.
  2. *Startup & Refresh Self-Healing & Collision Propagation Test (`TST-PER-049.2`)*:
     • Verify that `WorkoutClusterRepository.loadAllClustersLightweight()` and `refreshClusters()` normalize untrimmed rows (e.g. `"  Kurze Runde  "`), resolve collisions cleanly (`"Kurze Runde var 2"` when `"Kurze Runde"` exists), persist healed names in SQLite, and propagate healed names to `WorkoutRepository.onClusterRenamed`, `RoutesRepository.syncClusterNameChange`, and `clusterMutationEvents`.
  3. *Localization & Regression Isolation Check (`TST-PER-049.3`)*:
     • Verify `TranslationParityTest` and targeted unit tests pass cleanly under plain JVM without unmocked Android/IO dependencies (`coding_standards.md` §5.5).


---

### TST-SPT-005: Retrospective Filtering, Cluster Math, Lifetime Evaluation, Archetype & Full-Screen Route Tests [Verified]
- **Target Requirement**: `REQ-SPT-001`, `REQ-SPT-002`, `REQ-SPT-003`
- **Target Verification Component**: `SportingJourneyRepositoryTest.kt`, `SportingJourneyCalculatorTest.kt`, `SportingJourneyViewModelTest.kt`, `SportingJourneyScreenUiTest.kt`, `SportingJourneyComponentsTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testDeriveAthleteArchetype_dawnClimber`, `SportingJourneyRepositoryTest.kt::SportingJourneyRepositoryTest::testArchetypeDerivation_endToEndFromSqlite`, `SportingJourneyScreenUiTest.kt::SportingJourneyScreenUiTest::testFullScreenScaffold_topBarActionsZeroCancelAndWorkoutDrillDown`
- **Verification Type**: Automated Unit, Compose UI & State Machine Verification
- **Test Description**:
  1. *Recurring Route Cluster Math Test (`TST-SPT-005.1`, `SportingJourneyRepositoryTest.kt`)*:
  • Verify that clusters with repeat visits $\ge 3$ are counted as recurring routes (`favoriteRoutesCount = 1`, `recurringRoutesCount = 1`).
  • Verify that singleton clusters and clusters with $< 3$ visits are excluded from favorite routes.
  • Verify that ritual workouts count only workouts in recurring clusters, while all remaining workouts evaluate as explorer workouts.
  2. *Sport Inclusivity & Running Cadence Suppression Test (`TST-SPT-005.2`, `SportingJourneyRepositoryTest.kt`)*:
  • Verify that under `SportingSportFilter.ALL`, all finished workouts across all recorded sports (`BIKE`, `RUN`, `SWIM`, `UNKNOWN`) are aggregated into total workouts and distance.
  • Verify that when `sportFilter == SportingSportFilter.RUNNING`, bicycle pedal revolutions and cadence ride counts are strictly suppressed to 0.
  • Verify that under `ALL`, pedal revolutions are aggregated exclusively from cycling sessions.
  3. *Global Lifetime History & Full Year Range Test (`TST-SPT-005.3`, `SportingJourneyRepositoryTest.kt`)*:
  • Verify that under `SportingHorizon.Year(2026)`, `daysSinceFirstWorkout` evaluates globally from the earliest database record (e.g. 2012) and unlocks the `Pioneer Athlete` badge ($> 365$ days).
  • Verify that `availableYears` returns all distinct years without artificial `.take(5)` truncation.
  4. *ViewModel State Keying & Cancellation Test (`TST-SPT-005.4`, `SportingJourneyViewModelTest.kt`)*:
  • Verify that `setHorizon` and `setSportFilter` immediately key `uiState.horizon` and `uiState.sportFilter` with `isLoading = true`.
  • Verify that rapid filter changes cancel obsolete in-flight repository coroutine jobs.
  5. *Deterministic Athlete Archetype & Full-Screen Destination Tests (`TST-SPT-005.5`, `SportingJourneyCalculatorTest.kt`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyScreenUiTest.kt`, `ATT-9835`)*:
  • Verify `SportingJourneyCalculator.deriveAthleteArchetype` returns `null` for `0` workouts and deterministically classifies `DAWN_CLIMBER`, `WATT_ENGINE`, `ALL_WEATHER_EXPLORER`, `RITUAL_CENTURION`, and `ENDURANCE_VOYAGER` with exact metric ratios.
  • Verify end-to-end SQLite archetype derivation in `SportingJourneyRepositoryTest`.
  • Verify `SportingJourneyScreenContent` renders full-screen `TopAppBar` (Back + Share, zero `Cancel` button) and invokes `onWorkoutClick` drill-down callbacks (`NavRoutes.sportingJourney(pushed = true)`).
  (ATT-7321, ATT-9835)


---

### TST-SPT-006: SportingJourney Editorial UI, Conditional Gating, Grid Layout, Theme & Locale Formatting Tests [Verified]
- **Target Requirement**: `REQ-SPT-001`, `REQ-SPT-004`, `REQ-SPT-005`
- **Target Verification Component**: `SportingJourneyScreenUiTest.kt`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyComponentsTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `SportingJourneyShareHelperTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyScreenUiTest.kt::SportingJourneyScreenUiTest::testStressLocales_singleRowYearAndSportSwitcherNoOverflowAt130Percent`, `SportingJourneyScreenUiTest.kt::SportingJourneyScreenUiTest::testConditionalTelemetryGating_runnerWithoutPowerOmitsCranksAndPowerCards`, `SportingJourneyRepositoryTest.kt::SportingJourneyRepositoryTest::testMilestones_imperialUnitsAndGermanLocaleFormatting`, `SportingJourneyRepositoryTest.kt::SportingJourneyRepositoryTest::testMilestones_nullOrBlankWorkoutNameUsesLocalizedFormattedDate`
- **Verification Type**: Automated Unit, Compose UI & Contract Verification
- **Test Description**:
  1. *Terminology & Zero-Emoji XML Parity Contract Test (`TST-SPT-006.1`, `SportingJourneyLocalizationContractTest.kt`)*:
  • Verify that `strings_sporting_journey.xml` across all 9 supported locales contains zero decorative inline Unicode emojis matching the ATT-5400 regex pattern `[\x{1F300}-\x{1F64F}\x{1F680}-\x{1F6FF}\x{2600}-\x{26FF}\x{2700}-\x{27BF}]`.
  • Verify zero occurrences of Strava trademark "Local Legend", zero developer jargon "SQLite", and zero prototype phrases "Season Wrapped".
  2. *Achievement Grid Layout, Conditional Gating & Header Weighting Test (`TST-SPT-006.2`, `SportingJourneyComponentsTest.kt`, `SportingJourneyScreenUiTest.kt`)*:
  • Verify that chunked 2-column grid layout (`TROPHY_GRID_COLUMNS == 2`) pads incomplete final rows with equal-weight spacers, preventing stretched cards.
  • Verify `shouldShowCranksGem` and `shouldShowPowerGem` omit cycling crank-revolution and kWh power-plant cards for runners or athletes with `0` cadence/power sessions, verified via Compose UI tags.
  3. *Locale.getDefault() & Imperial Unit Formatting Test (`TST-SPT-006.3`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyShareHelperTest.kt`)*:
  • Verify that milestone values (`first_workout`, `longest_workout`, `highest_climb`, `busiest_month`), UI cards, and share passport respect `Locale.getDefault()` and `MyUnits.IMPERIAL` (`mi`/`ft`) via `BANALService` conversion factors.
  4. *Single-Row Year/Sport Switcher, Theme Parity & Stress-Locale Verification (`TST-SPT-006.4`, `SportingJourneyScreenUiTest.kt`, `ATT-9835`)*:
  • Verify via `createComposeRule()` that 13+ years render in a single compact `LazyRow` (`<= 44.dp`), `SingleChoiceSegmentedButtonRow` (`All`/`Cycling`/`Running`) and `TopAppBar` title render single-line with zero overflow across `de`, `pl`, `es`, `fr` at `130%` font scale (`360.dp`), and Light/Dark/AMOLED editorial surfaces capture clean PNG screenshots.
  (ATT-7323, ATT-9835)

---

### TST-SPT-007: Athlete Passport PNG Card Renderer, FileProvider Dispatch, Cache Cleanup & Preview Sheet UI Tests [Verified]
- **Target Requirement**: `REQ-SPT-004`, `REQ-SPT-006`
- **Target Verification Component**: `SportingJourneyCardRendererTest.kt`, `SportingJourneyShareDispatchTest.kt`, `SportingJourneyShareSheetUiTest.kt`, `SportingJourneyShareHelperTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyCardRendererTest.kt::SportingJourneyCardRendererTest::testRenderBitmap_darkObsidianAndCleanLightProduceDistinct1080x1350Cards`, `SportingJourneyCardRendererTest.kt::SportingJourneyCardRendererTest::testRenderBitmap_yearInSportGermanLocaleAndImperialUnits`, `SportingJourneyCardRendererTest.kt::SportingJourneyCardRendererTest::testRenderBitmap_emptyOptionalMetricsAndCircadianFallbackNeverCrash`, `SportingJourneyShareDispatchTest.kt::SportingJourneyShareDispatchTest::testWritePassportPngToCache_cleansStaleFilesAndWritesDecodablePng`, `SportingJourneyShareDispatchTest.kt::SportingJourneyShareDispatchTest::testSharePassportImage_dispatchesFileProviderUriWithReadGrantAndClipData`, `SportingJourneyShareDispatchTest.kt::SportingJourneyShareDispatchTest::testSharePassportImage_ioFailureFallsBackGracefullyToPlainText`, `SportingJourneyShareDispatchTest.kt::SportingJourneyShareDispatchTest::testSharePassportImage_cancellationExceptionRethrowsWithoutTextFallback`, `SportingJourneyShareSheetUiTest.kt::SportingJourneyShareSheetUiTest::testShareSheetBody_togglesThemeAndTriggersImageAndTextActions`, `SportingJourneyShareSheetUiTest.kt::SportingJourneyShareSheetUiTest::testShareSheetBody_stressLocalesDeAndPlAt130PercentZeroOverflow`
- **Verification Type**: Automated Unit, Robolectric Canvas & Compose UI Verification
- **Test Description**:
  1. *Deterministic `1080 × 1350` Canvas Rendering (`TST-SPT-007.1`, `SportingJourneyCardRendererTest.kt`)*:
  • Verify `SportingJourneyCardRenderer.renderBitmap(...)` produces distinct `1080 × 1350` Dark Obsidian (`luma < 0.2`) and Clean Light (`luma > 0.85`) PNG bitmaps, formats German + Imperial Year-in-Sport cards cleanly, and handles empty optional metrics and circadian fallback with zero crashes.
  2. *`FileProvider` URI, `ClipData`, Stale Cache Hygiene & Fallback (`TST-SPT-007.2`, `SportingJourneyShareDispatchTest.kt`, `SportingJourneyShareHelperTest.kt`)*:
  • Verify `writePassportPngToCache(...)` deletes stale files in `cacheDir/shared_journey/` and writes a decodable `1080 × 1350` PNG.
  • Verify `sharePassportImage(...)` resolves a `content://` `FileProvider` URI under `shared_journey/athlete_passport.png`, attaches `image/png`, `FLAG_GRANT_READ_URI_PERMISSION`, `ClipData`, and localized `EXTRA_TEXT`, and falls back gracefully to `text/plain` when PNG export throws `IOException`.
  3. *Preview Sheet Compose UI & `de`/`pl` `130%` Stress-Locale Checks (`TST-SPT-007.3`, `SportingJourneyShareSheetUiTest.kt`)*:
  • Verify via `createComposeRule()` that `SingleChoiceSegmentedButtonRow` toggles Dark/Light preview, primary *"Share Image"* and secondary *"Share as Text"* CTAs stack vertically and dispatch callbacks, and `de`/`pl` at `130%` font scale (`360.dp`) exhibit zero wrapping or clipping.
  (ATT-9842)

---

### TST-SPT-008: Trophy Gallery 2-Column Layout, Progress Rings, Sport-Adaptive & Race/Epic Catalog, and Exhaustive Icon Mapping Tests [Verified]
- **Target Requirement**: `REQ-SPT-003`, `REQ-SPT-005`
- **Target Verification Component**: `SportingJourneyTrophyGalleryUiTest.kt`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyCalculatorTest.kt`, `SportingJourneyComponentsTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyTrophyGalleryUiTest.kt::SportingJourneyTrophyGalleryUiTest::testTwoColumnTrophyGallery_lightProgressRingsAndWorkoutDrillDown`, `SportingJourneyTrophyGalleryUiTest.kt::SportingJourneyTrophyGalleryUiTest::testLockedTrophyFromRealBadgeCatalog_neverDisplaysUnlockedInDetailCard`, `SportingJourneyTrophyGalleryUiTest.kt::SportingJourneyTrophyGalleryUiTest::testTwoColumnTrophyGallery_darkAndAmoledThemesWithImperialRemaining`, `SportingJourneyTrophyGalleryUiTest.kt::SportingJourneyTrophyGalleryUiTest::testTwoColumnTrophyGallery_amoledImperialCapturesCleanly`, `SportingJourneyTrophyGalleryUiTest.kt::SportingJourneyTrophyGalleryUiTest::testTwoColumnTrophyGallery_stressLocalesDeAndPlAt130PercentZeroOverflow`, `SportingJourneyRepositoryTest.kt::SportingJourneyRepositoryTest::testEverestLockedProgress_7000Of8848Shows79PercentAndRemainingInMetricAndImperial`, `SportingJourneyRepositoryTest.kt::SportingJourneyRepositoryTest::testSportAdaptiveAndRaceEpicBadges_runningExcludesCyclingAndUnlocksRunPodiumEpicWithDrillDown`, `SportingJourneyRepositoryTest.kt::SportingJourneyRepositoryTest::testCenturyRiderUnderAll_ignores105KmRunAndHidesCyclingBadgesForPureRunner`, `SportingJourneyRepositoryTest.kt::SportingJourneyRepositoryTest::testPodiumPlacementLocalization_usesLocalizedResourcesAcrossLocales`, `SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testProgressFractionAndPercent_everest7000Of8848AndBoundaries`, `SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testLongestConsecutiveWeeks_handlesYearBoundaryDuplicatesAndGaps`, `SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testOfficialPodiumOrTopTen_evaluatesOverallAgeGroupAndBoundaries`, `SportingJourneyComponentsTest.kt::SportingJourneyComponentsTest::testBadgeTypeIconMapping_exhaustiveDistinctAndZeroFallbackStars`
- **Verification Type**: Automated Unit, SQLite Repository & Robolectric Compose UI Verification
- **Test Description**:
  1. *Spacious 2-Column Layout, Progress Rings & Workout Drill-Down UI Tests (`TST-SPT-008.1`, `SportingJourneyTrophyGalleryUiTest.kt`)*:
  • Verify via `createComposeRule()` that `AchievementRoomSection` renders equal-width 2-column rows, publishes `ProgressBarRangeInfo` (`~0.79`) and Metric/Imperial remaining captions on locked Everest trophies, triggers `onWorkoutClick` via *"View Workout"* on unlocked workout-backed badges, and renders cleanly across Light, Dark, AMOLED, and `de`/`pl` `130%` `360.dp` stress locales with zero clipping or orphan breaks.
  2. *Progress Fraction, Consecutive-Week Streak & Podium/Top-10% Math (`TST-SPT-008.2`, `SportingJourneyCalculatorTest.kt`)*:
  • Verify `calculateProgressFraction`/`calculateProgressPercent` (`7,000 / 8,848 m` -> `0.7911`, `79%`), `calculateLongestConsecutiveWeeks` across year transitions/duplicates/gaps, and `isOfficialPodiumOrTopTen` overall/age-group boundaries.
  3. *Sport-Adaptive & Race/Podium/Epic SQLite Catalog Evaluation (`TST-SPT-008.3`, `SportingJourneyRepositoryTest.kt`)*:
  • Verify `RUNNING` excludes cycling-only badges (*Century Rider*, *Million Cranks*, *Human Power Plant*), unlocks *Half-Marathon*, *Marathon*, *Consistency Streak* (`12` weeks), *Race Competitor*, *Podium / Top 10%* (`RaceResults` `#2 AG`), and *Epic Adventurer* (`EPIC = 1`) with exact `workoutId` drill-down, and formats locked Everest remaining gain in both Metric (`1,848 m`) and Imperial (`6,063 ft`).
  4. *Exhaustive Typed `SportingBadgeType` Icon Mapping (`TST-SPT-008.4`, `SportingJourneyComponentsTest.kt`)*:
  • Verify every `SportingBadgeType` entry maps to a distinct Material vector icon with zero `Icons.Default.Star` fallbacks and legacy string-ID aliases (`"human_powerplant"`, `"halfway_world"`) resolve to `Icons.Default.Bolt` and `Icons.Default.Public`.
  (ATT-9841)

---

### TST-SPT-009: Cross-Database Personal Insights, Races & Epics Spotlight, Geographic Footprint Polar Radar & Photo Memories Tests [Verified]
- **Target Requirement**: `REQ-SPT-007`
- **Target Verification Component**: `SportingJourneyCalculatorTest.kt`, `SportingJourneyComponentsTest.kt`, `SportingJourneyInsightsRepositoryTest.kt`, `SportingJourneyInsightsUiTest.kt`, `SportingJourneyPolarRadarUiTest.kt`, `PolarRadarMultiWorkoutDrillDownUiTest.kt`, `PolarRadarRouteClusterGroupingUiTest.kt`, `WorkoutFilterCriteriaClusterTest.kt`, `WorkoutSummariesViewModelFilterTest.kt`, `ActiveFilterChipsRowClusterTest.kt`, `ActiveFilterChipsRowClearAllContractTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testConsistencyStreaks_leapYearMonthAndYearBoundariesAndActiveStatus`, `SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testConsistencyStreaks_futureDatedOutlierPreservesCurrentActiveStreak`, `SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testCommuteCo2TemperatureBoundsAndGeographicSpan`, `SportingJourneyComponentsTest.kt::SportingJourneyComponentsTest::testPolarRadarMath_logRadiusFlatMapBearingZonesRingScalingAndMagneticSnap`, `SportingJourneyComponentsTest.kt::SportingJourneyComponentsTest::testPolarRadarSourceAndZoneFilterState_composesAndAvoidsDeadEnds`, `SportingJourneyComponentsTest.kt::SportingJourneyComponentsTest::testPolarRadarBubbleZOrder_activeBubblesAlwaysDrawAboveDimmedColocatedBubbles`, `SportingJourneyInsightsRepositoryTest.kt::SportingJourneyInsightsRepositoryTest::testEmptyOptionalInsights_omitsAllAbsentCardsCleanly`, `SportingJourneyInsightsRepositoryTest.kt::SportingJourneyInsightsRepositoryTest::testRacesAndEpicsSpotlight_resolvesOfficialPrsStandalonePodiumsAndEpicPhotos`, `SportingJourneyInsightsRepositoryTest.kt::SportingJourneyInsightsRepositoryTest::testGearCommuteClimbsWeatherHomeTurfAndPhotos_respectHorizonAndSportFilters`, `SportingJourneyInsightsRepositoryTest.kt::SportingJourneyInsightsRepositoryTest::testRaceDateLocalTimezoneAndEmptyStringFallback_underNegativeUtcOffset`, `SportingJourneyInsightsRepositoryTest.kt::SportingJourneyInsightsRepositoryTest::testPolarRadarClustering_preservesIsolatedOutlierAmong2500LocalWorkoutsAndNoHomeMedianFallback`, `SportingJourneyInsightsRepositoryTest.kt::SportingJourneyInsightsRepositoryTest::testPolarRadarClustering_capturesExactMemberWorkoutIdsForMultiAndSingleClusters`, `SportingJourneyInsightsRepositoryTest.kt::SportingJourneyInsightsRepositoryTest::testPolarRadarClustering_groupsByLieblingsstreckenAndIsolatesUnlinkedAndOrphanedWorkouts`, `SportingJourneyInsightsRepositoryTest.kt::SportingJourneyInsightsRepositoryTest::testBuildGeographicFootprint_readsClusterIdFromSqlAndSeparatesRoutesFromUnlinked`, `SportingJourneyInsightsUiTest.kt::SportingJourneyInsightsUiTest::testAllSixInsightPillars_renderInteractiveDrillDownAndCaptureLightScreenshots`, `SportingJourneyInsightsUiTest.kt::SportingJourneyInsightsUiTest::testConditionalOmission_zeroOptionalDataRendersZeroPlaceholderCards`, `SportingJourneyInsightsUiTest.kt::SportingJourneyInsightsUiTest::testDarkAndAmoledImperialThemes_renderFahrenheitAndCrispContrast`, `SportingJourneyInsightsUiTest.kt::SportingJourneyInsightsUiTest::testAmoledImperialWeatherAndHomeTurf_rendersFahrenheitAndMiles`, `SportingJourneyInsightsUiTest.kt::SportingJourneyInsightsUiTest::testStressLocalesDeAndPlAt130Percent_captureTopAndScrolledScreenshots`, `SportingJourneyInsightsUiTest.kt::SportingJourneyInsightsUiTest::testColocatedFootprintCanvas_centersDotCleanly`, `SportingJourneyPolarRadarUiTest.kt::SportingJourneyPolarRadarUiTest::testPolarRadar_stepperZoneChipMagneticTapAndReadoutWorkoutClick`, `SportingJourneyPolarRadarUiTest.kt::SportingJourneyPolarRadarUiTest::testFavoriteRouteRow_dispatchesClusterNavigationInsteadOfWorkoutAndHidesEmptyOuterZones`, `SportingJourneyPolarRadarUiTest.kt::SportingJourneyPolarRadarUiTest::testPolarRadar_verticalSwipeScrollsLazyColumnWithoutTrapping`, `SportingJourneyPolarRadarUiTest.kt::SportingJourneyPolarRadarUiTest::testPolarRadar_zeroValidGpsOmitsCanvasAndEmptyFootprintOmitsCard`, `SportingJourneyPolarRadarUiTest.kt::SportingJourneyPolarRadarUiTest::testPolarRadar_captureLightDarkAmoledNoHomeAndStressLocalesDePl130Pct`, `SportingJourneyPolarRadarUiTest.kt::SportingJourneyPolarRadarUiTest::testPolarRadar_captureDarkThemeZoneHighlighted`, `SportingJourneyPolarRadarUiTest.kt::SportingJourneyPolarRadarUiTest::testPolarRadar_captureAmoledImperialNoHomeFallback`, `SportingJourneyPolarRadarUiTest.kt::SportingJourneyPolarRadarUiTest::testPolarRadar_stressLocalesDeAndPlAt130PercentZeroClipping`, `PolarRadarMultiWorkoutDrillDownUiTest.kt::PolarRadarMultiWorkoutDrillDownUiTest::testPolarRadar_singleWorkoutOpensDetailAndMultiWorkoutOpensFilteredList`, `PolarRadarMultiWorkoutDrillDownUiTest.kt::PolarRadarMultiWorkoutDrillDownUiTest::testFilteredWorkoutsList_lightThemeChipDismissalAndBackAction`, `PolarRadarMultiWorkoutDrillDownUiTest.kt::PolarRadarMultiWorkoutDrillDownUiTest::testFilteredWorkoutsList_darkAndAmoledThemes`, `PolarRadarMultiWorkoutDrillDownUiTest.kt::PolarRadarMultiWorkoutDrillDownUiTest::testFilteredWorkoutsList_amoledUnnamedChipFallback`, `PolarRadarMultiWorkoutDrillDownUiTest.kt::PolarRadarMultiWorkoutDrillDownUiTest::testFilteredWorkoutsList_stressLocalesDeAndPlAt130PercentZeroWrapping`, `PolarRadarRouteClusterGroupingUiTest.kt::PolarRadarRouteClusterGroupingUiTest::testPolarRadar_sourceFilterChipsDistinguishRoutesAndUnlinkedAndComposeWithZones`, `PolarRadarRouteClusterGroupingUiTest.kt::PolarRadarRouteClusterGroupingUiTest::testPolarRadar_singleSourceDisablesEmptyChipAndUnnamedUnlinkedUsesUnlinkedFallback`, `PolarRadarRouteClusterGroupingUiTest.kt::PolarRadarRouteClusterGroupingUiTest::testPolarRadar_singularPluralsAndDefaultRouteFallbackInEnDeAndPl`, `PolarRadarRouteClusterGroupingUiTest.kt::PolarRadarRouteClusterGroupingUiTest::testPolarRadar_captureLightRoutesVsUnlinked360dp`, `PolarRadarRouteClusterGroupingUiTest.kt::PolarRadarRouteClusterGroupingUiTest::testPolarRadar_captureDarkUnlinkedFiltered360dp`, `PolarRadarRouteClusterGroupingUiTest.kt::PolarRadarRouteClusterGroupingUiTest::testPolarRadar_captureAmoledImperialRoutesFiltered360dp`, `PolarRadarRouteClusterGroupingUiTest.kt::PolarRadarRouteClusterGroupingUiTest::testPolarRadar_captureStressLocalesDeAndPlAt130Percent360dp`, `WorkoutFilterCriteriaClusterTest.kt::WorkoutFilterCriteriaClusterTest::testWorkoutIdsFilter_matchesCountAndJsonRoundTrip`, `WorkoutSummariesViewModelFilterTest.kt::WorkoutSummariesViewModelFilterTest::testWorkoutsFlow_filteredByPolarRadarWorkoutIdsAndClearedCleanly`
- **Verification Type**: Automated Unit, Cross-DB SQLite & Robolectric Compose UI Verification
- **Test Description**:
  1. *Deterministic Consistency Streaks, CO₂, Temperature & Haversine Math (`TST-SPT-009.1`, `SportingJourneyCalculatorTest.kt`)*:
  • Verify ISO calendar week and local daily streaks across month boundaries, leap years (`2024-02-29`), year boundaries (`Dec 31 -> Jan 1`), duplicate same-day workouts, and active-vs-broken streak status; verify commute CO₂ (`160 g/km`), `°C -> °F`, `-30..55 °C` outdoor range filtering, and Haversine geographic span.
  2. *Cross-Database SQLite Aggregation, RouteCluster-First Polar Grouping & Conditional Omission (`TST-SPT-009.2`, `SportingJourneyInsightsRepositoryTest.kt`)*:
  • Verify workout-linked and standalone `RaceResults` PRs/podiums, `EPIC = 1` callouts + attached photos, `EquipmentDbHelper` #1 gear companion, `COMMUTE = 1` CO₂ avoided, `ClimbsDatabaseManager` categorized climbs (`UNCATEGORIZED` excluded, spatial horizon filtering & workout click-through), `ExtremumValues` temperature bounds (`-45°C`/`+70°C` rejected), `KnownLocations` + `RouteClusters` Home Turf with Null-Island `(0.0, 0.0)` exclusion, primary Polar Radar grouping by linked `CLUSTER_ID` (authoritative *Lieblingsstrecke* name, zero cross-route or unlinked merging, zero zone-boundary splitting) with separate distance-adaptive clustering for unlinked/orphaned workouts and 100% outlier preservation, `workout_photos` ordering + missing-file filtering, and complete omission when optional data is absent.
  3. *Behavioral Compose UI, Polar Radar Exploration, Route vs. Unlinked Source Filtering, Multi-Workout List Drill-Down, Cluster Navigation, Themes & Stress Locales (`TST-SPT-009.3`, `SportingJourneyInsightsUiTest.kt`, `SportingJourneyPolarRadarUiTest.kt`, `PolarRadarMultiWorkoutDrillDownUiTest.kt`, `PolarRadarRouteClusterGroupingUiTest.kt`, `WorkoutFilterCriteriaClusterTest.kt`, `WorkoutSummariesViewModelFilterTest.kt`)*:
  • Verify via `createComposeRule()` that all 6 insight pillars render and dispatch `onWorkoutClick` / `onNavigateToRacesAndEpics` / `onClusterClick` / `onFootprintWorkoutsClick`, empty `SportingPersonalInsights()` omits every optional card cleanly, logarithmic Polar Radar renders 1:1 square rings + localized cardinals + distinct solid (*Lieblingsstrecken*) vs. hollow-ring (unlinked) bubbles + 2-column `Favorite Routes`/`Unlinked` source filter chips composing with *Heimrevier-Spektrum* zone chips + `Route`/`Unlinked` readout metadata + `◀`/`▶` stepper + magnetic-snap tap + branching readout drill-down (`1×` opens single workout detail; `> 1×` opens pushed Workouts list filtered strictly to `workoutIds` with dismissible M3 chip, `Clear all`, JSON round-trip, and clean Back clearing) + vertical `LazyColumn` scroll non-trapping + no-Home fallback + zero-GPS omission, *Lieblingsstrecke* routes to `clusterId` instead of `latestWorkoutId`, and Light/Dark/AMOLED-Imperial (`°F`/`mi`) and `de`/`pl` `130%` `360.dp` scrolled views render cleanly with zero wrapping/clipping defects.
  (ATT-9840, ATT-10473, ATT-10558, ATT-10634)

---

### TST-SPT-010: Custom Canvas Data Visualizations (Circadian Clock Dial, Rhythm Chart & Alpine Elevation Silhouette) Tests [Verified]
- **Target Requirement**: `REQ-SPT-008`
- **Target Verification Component**: `SportingJourneyCalculatorTest.kt`, `SportingJourneyChartsRepositoryTest.kt`, `SportingJourneyChartsUiTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testComputeDayPeriodSplit_partitions24HoursDeterministically`, `SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testBuildElevationProfileData_scalesAcrossAllFiveTiersAndOmitsZero`, `SportingJourneyCalculatorTest.kt::SportingJourneyCalculatorTest::testComputeNiceAxisMax_andGeometryHelpers`, `SportingJourneyChartsRepositoryTest.kt::SportingJourneyChartsRepositoryTest::testCircadianHourlyAndWeekdayDistribution_respectsHorizonAndSportFilter`, `SportingJourneyChartsRepositoryTest.kt::SportingJourneyChartsRepositoryTest::testRhythmSeries_switchesBetween12MonthsInYearModeAndChronologicalYearsInAllTime`, `SportingJourneyChartsRepositoryTest.kt::SportingJourneyChartsRepositoryTest::testElevationProfile_queriesPlausibleMaxAltitudeAndOmitsZeroAscent`, `SportingJourneyChartsUiTest.kt::SportingJourneyChartsUiTest::testAllThreeCharts_yearMode_metricToggleTapTooltipAndSummitClick_capturesLightScreenshots`, `SportingJourneyChartsUiTest.kt::SportingJourneyChartsUiTest::testAllTimeYearlyMode_darkAndAmoledImperial_capturesScreenshots`, `SportingJourneyChartsUiTest.kt::SportingJourneyChartsUiTest::testAmoledImperialMode_rendersMilesAndFeetAndCapturesScreenshot`, `SportingJourneyChartsUiTest.kt::SportingJourneyChartsUiTest::testZeroElevation_omitsAlpineElevationCardCleanly_AC3`, `SportingJourneyChartsUiTest.kt::SportingJourneyChartsUiTest::testVerticalScrollOverRhythmChart_isNeverTrapped_AC4`, `SportingJourneyChartsUiTest.kt::SportingJourneyChartsUiTest::testStressLocalesDeAndPlAt130Percent_captureAllThreeCharts`
- **Verification Type**: Automated Unit, SQLite Aggregation & Robolectric Compose UI Verification
- **Test Description**:
  1. *Day-Period Split, 5-Tier Landmark Scaling & Geometry Math (`TST-SPT-010.1`, `SportingJourneyCalculatorTest.kt`)*:
  • Verify deterministic Dawn/Day/Dusk/Night 24-hour partitioning, 5-tier elevation benchmark auto-scaling (`0 m` omission, Mont Blanc, Mt. Everest, Commercial Cruise, Stratosphere, Kármán Line, `N× Everest` with `>= 15%` vertical separation), nice Y-axis bounds, polar dial tap-angle mapping, and multi-year X-axis label thinning.
  2. *Offline SQLite Aggregation & Plausibility Bounds (`TST-SPT-010.2`, `SportingJourneyChartsRepositoryTest.kt`)*:
  • Verify `SportingJourneyChartQueries` hourly (`0..23`) and weekday (`0..6`) distributions respecting horizon/sport, 12-month vs chronological yearly rhythm switching, `MAX(ALTITUDE)` from `ExtremumValues` rejecting implausible `> 9,000 m` glitches, and `null` elevation profile when `totalElevationM == 0`.
  3. *Behavioral Compose UI, Gestures, Themes & Stress Locales (`TST-SPT-010.3`, `SportingJourneyChartsUiTest.kt`)*:
  • Verify via `createComposeRule()` that Circadian Clock Dial tap inspection, Rhythm Chart `SingleChoiceSegmentedButtonRow` metric switching + tap tooltip + vertical swipe disambiguation (`ChartGestureDisambiguator`), Alpine Elevation Silhouette summit drill-down + `0 m` omission (AC3), Light/Dark/AMOLED-Imperial (`mi`/`ft`), and `de`/`pl` `130%` `360.dp` views render cleanly without overlap or mid-word wrapping.
  (ATT-9839)

---

### TST-SPT-011: Around the World, Multi-Lap Equator Progress Bar & Progressive Multi-Tier Trophy Levels Tests [Verified]
- **Target Requirement**: `REQ-SPT-003`, `REQ-SPT-005`, `REQ-SPT-006`
- **Target Verification Component**: `SportingJourneyProgressiveTierTest.kt`, `SportingJourneyTrophyGalleryUiTest.kt`, `SportingJourneyCardRendererTest.kt`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testEquatorLapProgress_boundariesAndVeteranMultiLap`, `SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testRemainingSingularPlural_podiumsLoopsStartsRacesAndEpics`, `SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testEquatorBadgePill_sanitizesNaNAndNegativeInHeroAndShareCard`, `SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testWorldDistanceBadge_progressesFromHalfWorldThroughAroundWorldToMoonAndMaxOut`, `SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testAllElevenCumulativeBadges_multiTierProgressionZeroCardSprawlAndTier1Preservation`, `SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testShareCardRenderer_veteran114PercentEquatorRendersFractionalLap2BarNotClampedAt100`, `SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testVeteranHeroAndMultiTierGallery_lightThemeFractionalBarAndDetailTransitions`, `SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testVeteranHeroAndMultiTierGallery_darkAndAmoledImperialThemes`, `SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testVeteranHeroAndMultiTierGallery_amoledImperialCapturesCleanly`, `SportingJourneyProgressiveTierTest.kt::SportingJourneyProgressiveTierTest::testStressLocalesDeAndPlAt130Percent_multiLapHeroAndMultiTierGalleryZeroOverflow`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyLocalizationContractTest.kt::SportingJourneyLocalizationContractTest::testAllLocales_progressiveTierLabelsOmitDenominator`
- **Verification Type**: Automated Unit, Robolectric Canvas & Compose UI Verification
- **Test Description**:
  1. *Multi-Lap Equator Math & Share Card PNG Parity (`TST-SPT-011.1`, `SportingJourneyProgressiveTierTest.kt`)*:
  • Verify `SportingJourneyTierCatalog.calculateEquatorLapProgress` across `0%`, negative, `51.2%`, exact `100.0%`, veteran `114.0%` (`1× Equator`, `14%` along Lap `2`), and `275.5%` (`2× Equator`, `76%` along Lap `3`).
  • Verify pixel-level rendering of `SportingJourneyCardRenderer` (`1080 × 1350`) at `114.0%` Equator confirms fractional `14%` Lap-2 fill (accent at `3%`, progressTrack at `50%`, never clamped solid at `100%`) in Dark Obsidian (`en`) and Clean Light (`de`).
  2. *Progressive Multi-Tier Trophy Catalog Across All 11 Cumulative Categories (`TST-SPT-011.2`, `SportingJourneyProgressiveTierTest.kt`)*:
  • Verify `HALF_WAY_WORLD` upgrades dynamically from `Half-Way Around World` (`0.5×`) through `Around the World` (`1×`, DE: `Einmal um die Welt`), `2×/3×/5× Around the World`, to maxed-out `To the Moon` (`384,400 km` / Imperial `mi`, `Max · Tier 6` without `/Y`).
  • Verify all 11 cumulative categories evaluate exact milestone tiers, zero card sprawl (`14` unique cards), single-tier preservation on single-workout badges, and backwards-compatible Tier-1 unlock (`DAWN_PATROL >= 1`, `LOCAL_LEGEND >= 5` clusters).
  3. *Behavioral Compose UI, Themes, Metric/Imperial & Stress-Locale Ergonomics (`TST-SPT-011.3`, `SportingJourneyProgressiveTierTest.kt`)*:
  • Verify via `createComposeRule()` that `HeroTotalsCard` publishes `ProgressBarRangeInfo` (`0.14f`), unlocked multi-tier cards render `Tier k` / `Max · Tier N` pills (omitting `/Y` across all 9 locales per `SportingJourneyLocalizationContractTest.testAllLocales_progressiveTierLabelsOmitDenominator`) + next-tier Canvas progress rings, detail card switches cleanly between next-tier progress and maxed-out mastery (`Highest tier mastered`), and Light/Dark/AMOLED-Imperial + `de`/`pl` `360.dp @ 1.3x` views render with zero clipping or mid-word wrapping.
  (ATT-10017, ATT-10190)

---

### TST-SPT-012: aTrainingTracker Blue Brand Palette, Non-Orange Semantic Contrast & 9-Locale Anti-Competitor Wording Tests [Verified]
- **Target Requirement**: `REQ-SPT-005`, `REQ-SPT-006`
- **Target Verification Component**: `SportingJourneyBrandIdentityTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `TranslationParityTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyBrandIdentityTest.kt::SportingJourneyBrandIdentityTest::testSportingJourneyPalette_blueBrandIdentityNonOrangeAndWcagContrastAcrossAllThemes`, `SportingJourneyBrandIdentityTest.kt::SportingJourneyBrandIdentityTest::testShareCardRenderer_rendersBlueIdentityAndTrainingReviewTitleFor2026`, `SportingJourneyBrandIdentityTest.kt::SportingJourneyBrandIdentityTest::testSportingJourneyScreen_lightThemeRendersBlueIdentityAndPassport`, `SportingJourneyBrandIdentityTest.kt::SportingJourneyBrandIdentityTest::testSportingJourneyShareSheet_conciseDarkLightLabelsAndBlueAccent`, `SportingJourneyBrandIdentityTest.kt::SportingJourneyBrandIdentityTest::testSportingJourneyScreen_darkThemeRendersCleanBlueIdentity`, `SportingJourneyBrandIdentityTest.kt::SportingJourneyBrandIdentityTest::testSportingJourneyScreen_amoledThemeRendersCleanBlueIdentity`, `SportingJourneyBrandIdentityTest.kt::SportingJourneyBrandIdentityTest::testStressLocalesDeAndPlAt130Percent_annualTrainingReviewZeroOverflow`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyLocalizationContractTest.kt::SportingJourneyLocalizationContractTest::testAllLocales_zeroEmojisAndZeroJargon`, `SportingJourneyLocalizationContractTest.kt::SportingJourneyLocalizationContractTest::testAllLocales_keyParity`, `SportingJourneyLocalizationContractTest.kt::SportingJourneyLocalizationContractTest::testAllLocales_allTimeSubtitleFactualNoFloweryCopy`
- **Verification Type**: Automated Unit, Robolectric Canvas & Compose UI Verification
- **Test Description**:
  1. *aTrainingTracker Blue Brand Palette & WCAG Contrast Audit (`TST-SPT-012.1`, `SportingJourneyBrandIdentityTest.kt`)*:
  • Verify `TTColor.resolveSportingJourneyPalette` across Light, Dark, and AMOLED surfaces resolves blue-dominant `accent` (`b > r`), crisp non-orange `accentContainer`/`onAccentContainer` (`>= 7.0:1` WCAG AAA), `accent` on surface (`>= 4.5:1` WCAG AA), distinct non-orange Violet `powerAccent`, and `>= 4.5:1` contrast across all 4 semantic data-viz accents (`biologicalAccent`, `powerAccent`, `circadianAccent`, `explorerAccent`) plus `JourneyPassport*` tokens.
  2. *9-Locale Anti-Strava/Garmin/Wrapped & Factual All-Time Subtitle Contract (`TST-SPT-012.2`, `SportingJourneyLocalizationContractTest.kt`)*:
  • Verify all 9 locales of `strings_sporting_journey.xml` contain zero emojis, zero `"Local Legend"`, zero `"Year in Sport"`, zero `"Sportjahr"`, zero `"Wrapped"` (case-insensitive across keys and values), zero `"Strava"`, zero `"Garmin"`, zero `"SQLite"`, 100% key parity including `sporting_journey_subtitle_year` and `sporting_journey_card_year_title`, and concise factual `sporting_journey_subtitle_all_time` wording (`%1$s`, `%2$d`, zero flowery `"tells a story"` phrasing).
  3. *Share Card PNG Blue Identity & Multi-Theme / Stress-Locale Compose UI Verification (`TST-SPT-012.3`, `SportingJourneyBrandIdentityTest.kt`)*:
  • Verify via Robolectric Canvas rendering (`1080 × 1350`) that Dark and Light Share Cards render aTrainingTracker Blue accents (zero orange pixels on Equator fill and peak rhythm bar) and `"2026 Training Review"` / localized annual review headers, and verify via `createComposeRule()` that Light, Dark, AMOLED, and `de`/`pl` `130%` `360.dp` views (including scrolled `AthletePassportShareCard` and `SportingJourneyShareSheet`) render cleanly without clipping or mid-word wrapping.
  (ATT-10076, ATT-10189)

---

### TST-SPT-013: Technical Sensor Telemetry & Longitudinal Physiology Evolution Verification [Verified]
- **Target Requirement**: `REQ-SPT-009`
- **Target Verification Component**: `SportingJourneyTelemetryRepositoryTest.kt`, `SportingJourneyTelemetryUiTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `ArchitectureConformanceContractTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `TranslationParityTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyTelemetryRepositoryTest.kt::SportingJourneyTelemetryRepositoryTest::testEmptySensorAndPhysiologyBackingData_omitsBothSectionsCleanly`, `SportingJourneyTelemetryRepositoryTest.kt::SportingJourneyTelemetryRepositoryTest::testMultiProtocolTelemetryAndPhysiologyEvolution_aggregatesAuthenticallyAcrossDatabases`, `SportingJourneyTelemetryRepositoryTest.kt::SportingJourneyTelemetryRepositoryTest::testOutlierResilientBoundsAndUnitFormatters_clampAnomaliesAndRespectImperialUnits`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyTelemetryUiTest.kt::SportingJourneyTelemetryUiTest::testTelemetryAndPhysiology_lightThemeInteractiveTrendSwitchingAndScreenshots`, `SportingJourneyTelemetryUiTest.kt::SportingJourneyTelemetryUiTest::testTelemetryAndPhysiology_darkThemeRendersCleanBlueIdentity`, `SportingJourneyTelemetryUiTest.kt::SportingJourneyTelemetryUiTest::testTelemetryAndPhysiology_amoledImperialRunningUnits`, `SportingJourneyTelemetryUiTest.kt::SportingJourneyTelemetryUiTest::testStressLocalesDeAndPlAt130Percent_zeroOverflowOrMidWordWrap`, `SportingJourneyTelemetryUiTest.kt::SportingJourneyTelemetryUiTest::testEmptyTelemetryAndPhysiology_completelyOmittedFromScreenTree`
- **Verification Type**: Automated Unit, SQLite Repository & Robolectric Compose UI Verification
- **Test Description**:
  1. *Sensor Telemetry & Physiology SQLite/Math Engine (`TST-SPT-013.1`, `SportingJourneyTelemetryRepositoryTest.kt`)*:
  • Verify read-only `Devices4`, `ActiveDevices`, `WorkoutSummaries`, `ExtremumValues`, and `HrvReadiness` aggregation computes accurate `ANT+`/`BLE`/`ATT-Fused` protocol counts, average sensors per session, per-channel coverage percentages (`HR`, `Power`, `Cadence`, `Barometer`, `Radar`), multi-sensor fidelity, Radar approaching/large vehicle counts & max approach speed, HRV RMSSD & Resting HR baselines/deltas (filtering high-artifact rows `> 5%`), Aerobic Efficiency (`EF`) Power & Speed fallback formulas, Cardio/Output baselines, IQR outlier-resilient Y-axis bounds, horizon/sport filtering, and clean empty-state omission.
  2. *Non-Gamified Telemetry & Physiology Compose UI, Chart Interaction & Omission (`TST-SPT-013.2`, `SportingJourneyTelemetryUiTest.kt`)*:
  • Verify via Robolectric `createComposeRule()` that `SportingJourneyTelemetryCard` and `SportingJourneyPhysiologyCard` render accurately across Light, Dark, AMOLED, Imperial, and `de`/`pl` `130%` `360.dp` stress locales, switch longitudinal trend series via `SingleChoiceSegmentedButtonRow`, omit absent sub-metrics/sections completely when backing data is empty, and pass `Rule 8.5` PNG visual self-inspection with zero clipping or mid-word wrapping.
  3. *Architecture, Theme Centralization & 9-Locale Localization Parity (`TST-SPT-013.3`, `ArchitectureConformanceContractTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `TranslationParityTest.kt`)*:
  • Verify zero net-new `*DatabaseManager`/`*DbHelper` references outside allowlisted `SportingJourneyRepository.kt`, zero hardcoded UI colors outside `TTColor`, and 100% 9-locale key parity with zero decorative emojis or competitor/SQLite jargon.
  (ATT-10077)

---

### TST-SPT-014: Sporting Journey Bitmap Lifecycle, Atomic PNG Export, Localized Share Text, ViewModel Loading-Trap & Cancellable SQLite Verification [Verified]
- **Target Requirement**: `REQ-SPT-010`
- **Target Verification Component**: `SportingJourneyShareSheetUiTest.kt`, `SportingJourneyCardRendererTest.kt`, `SportingJourneyPhotoStripTest.kt`, `SportingJourneyShareDispatchTest.kt`, `SportingJourneyShareHelperTest.kt`, `SportingJourneyViewModelTest.kt`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyTelemetryRepositoryTest.kt`, `SportingJourneyInsightsRepositoryTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Verification Type**: Automated Unit, Robolectric Canvas/SQLite & Compose UI Verification
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Bitmap Recycling, Bounded `LruCache` Ref-Counting, Drawable `.mutate()` & Preview Error State (`TST-SPT-014.1`, `SportingJourneyShareSheetUiTest.kt`, `SportingJourneyPhotoStripTest.kt`, `SportingJourneyCardRendererTest.kt`)*:
  • Verify `SportingJourneyShareSheet` recycles superseded bitmaps on Dark/Light toggle and on dismissal while deferring recycling during in-flight export, renders localized preview-error + Retry UI (leaving *"Share as Text"* enabled) when rendering fails, and captures `Rule 8.5` error-state & `de`/`pl` `130%` `360.dp` PNG screenshots.
  • Verify `SportingJourneyPhotoThumbnailCache` reuses cached thumbnails across scroll-out/in, never recycles pinned bitmaps while displayed, recycles unpinned evicted/cleared bitmaps, and propagates `CancellationException` while recycling cancelled decodes.
  • Verify `SportingJourneyCardRenderer.drawTierEmblem` invokes `.mutate()` before `setBounds(...)` so shared drawable state is never corrupted.
  2. *Atomic PNG Cache Write, Unit/Locale Forwarding & 9-Locale Share Text (`TST-SPT-014.2`, `SportingJourneyShareDispatchTest.kt`, `SportingJourneyShareHelperTest.kt`, `TranslationParityTest.kt`, `SportingJourneyLocalizationContractTest.kt`)*:
  • Verify `writePassportPngToCache` writes atomically via temp+rename, preserves any existing valid `athlete_passport.png` and leaves zero `.tmp` debris when compression throws, and cleans stale files after successful swap.
  • Verify `SportingJourneyShareSheet` forwards `isImperial` and Compose `locale` into both `sharePassportImage` and `sharePassport` (including `text/plain` fallback), and `buildShareText()` resolves localized `sporting_journey_tier_*`, `sporting_journey_horizon_all_time`, `" h"` active-time unit, and canonical `DistanceFormatter`/`AltitudeFormatter` output across `en`/`de`/`pl`/`ja` and Metric/Imperial with 100% 9-locale parity (`TranslationParityTest`).
  3. *ViewModel Loading-Trap/Snapshot Guard, `ensureActive()` Cancellation, Chunked `ActiveDevices` & Consolidated SQLite Parity (`TST-SPT-014.3`, `SportingJourneyViewModelTest.kt`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyTelemetryRepositoryTest.kt`, `SportingJourneyInsightsRepositoryTest.kt`)*:
  • Verify `SportingJourneyViewModel.loadData()` clears `isLoading = false` when `repository.loadJourneyData` throws, snapshots `(horizon, sportFilter)` before launching, and never lets a cancelled superseded job clear a newer active load's `isLoading = true`.
  • Verify `SportingJourneyRepository.loadJourneyData()` aborts promptly on cancelled coroutine contexts (`ensureActive()`), propagates `CancellationException` and `Error` (zero `catch (_: Throwable)` across `ui/sportingjourney/`), filters `ActiveDevices` via chunked SQL `WHERE workoutID IN (...)` (including `> 500` workout IDs), and produces identical Hero, Hidden Gems, Badges, Streaks, Temperature, Channel Fidelity, Radar, EF, and CardioOutput aggregates after consolidating duplicate `ExtremumValues` and `DISTINCT date(...)` scans.
  (ATT-10269)
- **Verification Evidence**:
  - `SportingJourneyShareSheetUiTest#testShareSheet_recyclesSupersededAndDismissedBitmapsAndShowsErrorRetry_tstSpt014_1` (`@Tst("TST-SPT-014.1")`)
  - `SportingJourneyShareSheetUiTest#testShareSheetErrorState_visualAuditLightDarkAmoledAndStressLocales_tstSpt014_1` (`@Tst("TST-SPT-014.1")`)
  - `SportingJourneyShareSheetUiTest#testShareSheetErrorState_stressLocalesDeAndPlAt130PercentZeroOverflow_tstSpt014_1` (`@Tst("TST-SPT-014.1")`)
  - `SportingJourneyPhotoStripTest#testPhotoThumbnailCache_refCountsEvictsAndPropagatesCancellation_tstSpt014_1` (`@Tst("TST-SPT-014.1")`)
  - `SportingJourneyCardRendererTest#testDrawTierEmblem_mutatesDrawableWithoutMutatingSharedState_tstSpt014_1` (`@Tst("TST-SPT-014.1")`)
  - `SportingJourneyShareDispatchTest#testWritePassportPngToCache_atomicFailurePreservesExistingAndCleansTemp_tstSpt014_2` (`@Tst("TST-SPT-014.2")`)
  - `SportingJourneyShareHelperTest#testBuildShareText_usesLocalizedTierHorizonAndCanonicalUnitsAcrossLocales_tstSpt014_2` (`@Tst("TST-SPT-014.2")`)
  - `SportingJourneyViewModelTest#testLoadData_failureClearsLoadingAndSupersededCancelNeverClobbersActiveLoad_tstSpt014_3` (`@Tst("TST-SPT-014.3")`)
  - `SportingJourneyRepositoryTest#testLoadJourneyData_respectsCancellationPropagatesErrorAndPreservesConsolidatedMetrics_tstSpt014_3` (`@Tst("TST-SPT-014.3")`)
  - Regression & Contract Suites (`190/190` PASS across `25` suites incl. all `ui.sportingjourney.*`, `TranslationParityTest`, `ArchitectureConformanceContractTest`; `:app:detekt` `0` issues; `Rule 8.5` PNGs & live `emulator-5554` verified; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10269/`).

---

### TST-SPT-015: Sporting Journey Standalone RaceResults Parity, Canvas coerceIn & Finite Math Safety, EF Cohort Visibility, Reactive Units & Stable Pointer Gestures Verification [Verified]
- **Target Requirement**: `REQ-SPT-011`
- **Target Verification Component**: `SportingJourneyRepositoryTest.kt`, `SportingJourneyInsightsRepositoryTest.kt`, `SportingJourneyCalculatorTest.kt`, `SportingJourneyTelemetryRepositoryTest.kt`, `SportingJourneyTelemetryUiTest.kt`, `SportingJourneyChartsUiTest.kt`, `SportingJourneyViewModelTest.kt`, `SportingJourneyScreenUiTest.kt`, `SpeedFormatterTest.kt`, `PaceFormatterTest.kt`, `DistanceFormatterTest.kt`, `SportingJourneyLocalizationContractTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Verification Type**: Automated Unit, Robolectric SQLite/Canvas & Compose UI Verification
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Standalone `RaceResults` Badge Parity & Shared `evaluateRacePlacement` Verification (`TST-SPT-015.1`, `SportingJourneyRepositoryTest.kt`, `SportingJourneyInsightsRepositoryTest.kt`, `SportingJourneyCalculatorTest.kt`)*:
  • `SportingJourneyRepositoryTest#testRaceBadges_includeStandaloneRaceResultsWithHorizonAndSportParity_tstSpt015_1` (`@Tst("TST-SPT-015.1")`): Verified `SportingJourneyBadgeQueries.queryRaceBadgeStats` `UNION ALL` counts standalone `RaceResults` (`workout_id IS NULL`) alongside workout-linked and `RACE=1` tagged workouts across `AllTime`/`Year` horizons and `ALL`/`CYCLING`/`RUNNING` filters, deduplicates `"w:$wId"` vs `"r:$rId"` separately, preserves newest standalone `latestRaceName` (`workoutId == null`) via `raceCount == 1`, and matches `queryRaceResultsSnapshot`.
  • `SportingJourneyCalculatorTest#testEvaluateRacePlacement_sharedRankingPriorityAndTieBreaking_tstSpt015_1` (`@Tst("TST-SPT-015.1")`): Verified shared `evaluateRacePlacement` & `isBetterRacePlacement` priority (`Overall Podium > AG Podium > Overall Top 10% > AG Top 10%`) and tie-breaking for both nullable and linked `workoutId`.
  2. *Canvas `coerceIn` Empty-Range Safety, `NaN`/`Infinity` Math Guards & Dual EF Cohort Visibility (`TST-SPT-015.2`, `SportingJourneyChartsUiTest.kt`, `SportingJourneyTelemetryUiTest.kt`, `SportingJourneyCalculatorTest.kt`, `SportingJourneyTelemetryRepositoryTest.kt`)*:
  • `SportingJourneyChartsUiTest#testRhythmAndElevationCanvas_compactHeightAnd130PctFontScaleZeroCoerceInCrash_tstSpt015_2` (`@Tst("TST-SPT-015.2")`): Verified `TrainingRhythmChartCard` and `AlpineElevationSilhouetteCard` render cleanly at compact heights (`24.dp`/`48.dp`) and `130%` font scale in `de` `360.dp` with zero `coerceIn` crashes (`04_compact_rhythm_elevation_de_130pct.png`).
  • `SportingJourneyTelemetryUiTest#testPhysiologyCanvasAndEfCohortSwitcher_compactHeight130PctAndPowerSpeedToggle_tstSpt015_2` & `#testPhysiologyEfCohortSwitcher_stressLocalesDeAndPlAt130Pct_tstSpt015_2` (`@Tst("TST-SPT-015.2")`): Verified compact-height `PhysiologyTrendCanvas` safety, synced Power/Speed EF cohort tile + trend chart switching via `SingleChoiceSegmentedButtonRow` (`icon = {}`), `pointerInput(Unit)` scrubbing stability, and Light/Dark/AMOLED `en`/`de`/`pl` `360.dp @ 130%` rendering (`01_`–`03b_` PNGs).
  • `SportingJourneyCalculatorTest#testCalculatorFunctions_nonFiniteInputsReturnSafeFallbacksWithoutCrash_tstSpt015_2` & `SportingJourneyTelemetryRepositoryTest#testPhysiologyQueriesAndFormatters_nonFiniteSafetyAndDualEfCohortsUnderAll_tstSpt015_2` (`@Tst("TST-SPT-015.2")`): Verified `NaN`/`±Infinity` safety across calculator, telemetry queries, and formatters, plus dual Power+Speed EF cohort preservation (`secondaryCohort`) under `ALL`.
  3. *Reactive `SP_UNITS` Observation, Canonical Formatters, `pointerInput(Unit)` Stability & Ritual Clamping (`TST-SPT-015.3`, `SportingJourneyViewModelTest.kt`, `SportingJourneyScreenUiTest.kt`, `SpeedFormatterTest.kt`, `PaceFormatterTest.kt`, `DistanceFormatterTest.kt`, `TranslationParityTest.kt`)*:
  • `SportingJourneyViewModelTest#testUnitPreferenceChange_reactivelyUpdatesIsImperialAndReloadsJourney_tstSpt015_3` (`@Tst("TST-SPT-015.3")`): Verified live `SP_UNITS` changes reactively update `SportingJourneyViewModel.isImperial` (with strong listener ref unregistered in `onCleared`) and reload formatted badges/milestones.
  • `SportingJourneyScreenUiTest#testReactiveUnitsAndCanonicalFormatters_liveToggleUpdatesScreenAndStandaloneCards_tstSpt015_3` & `#testExplorerRitualGemCard_clampsOutOfRangeRitualPercentageTo0To100_tstSpt015_3` (`@Tst("TST-SPT-015.3")`): Verified live `rememberIsImperial()` recomposition on `SP_UNITS` toggle and `0..100` clamping for `135` and `-15` in `ExplorerRitualGemCard`.
  - Regression & Contract Suites (`211/211` PASS across `28` suites incl. all `ui.sportingjourney.*`, `SpeedFormatterTest`, `PaceFormatterTest`, `DistanceFormatterTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`; `:app:detekt` `0` issues; `5` Compose + `2` live `emulator-5554` PNGs `read_file`-audited; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10270/`).
  (ATT-10270)

---

### TST-WKO-035: Workout Summaries Database Migration & Column Constants Verification [Verified]
- **Target Requirement**: `REQ-WKO-035`
- **Target Verification Component**: `WorkoutRpeFeelTest.kt`, `WorkoutSummariesDatabaseTest.kt`
- **Verification Type**: Unit
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**:
  1. *Database Schema & Column Constants Test (`TST-WKO-035`)*:
  • Verify `DB_VERSION = 31`, `WorkoutSummaries.RPE = "rpe"`, and `WorkoutSummaries.FEEL = "feel"` constants and table creation/upgrade parity.

---

### TST-WKO-036: RPE & Feel Anchors, Emojis and Settings Toggle Verification [Verified]
- **Target Requirement**: `REQ-WKO-036`
- **Target Verification Component**: `WorkoutRpeFeelTest.kt`
- **Verification Type**: Unit
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**:
  1. *Borg CR10 and Feel Sentiment Anchors Test (`TST-WKO-036`)*:
  • Verify Borg CR10 string resource anchors (1..10), feel emojis (1..5), sentiment vector icons, and UI test tags constants.

---

### TST-WKO-037: Reorderable Section Defaults & Overview Tab Configuration Verification [Verified]
- **Target Requirement**: `REQ-WKO-037`
- **Target Verification Component**: `WorkoutRpeFeelTest.kt`, `TrackOnMapScreenSectionSlottingContractTest.kt`
- **Verification Type**: Unit
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**:
  1. *Section Ordering and Tab Slotting Test (`TST-WKO-037`)*:
  • Verify `WorkoutSectionType.DEFAULT_ORDER[0] == RPE_AND_FEEL` and `Overview` tab contains `RPE_AND_FEEL` at slot 0.

---

### TST-WKO-038: Foster Session-RPE Score Calculation Verification [Verified]
- **Target Requirement**: `REQ-WKO-038`
- **Target Verification Component**: `WorkoutRpeFeelTest.kt`
- **Verification Type**: Unit
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**:
  1. *Session-RPE Math Test (`TST-WKO-038`)*:
  • Verify `PowerPhysiologyCalculator.calculateSessionRpe()` returns exact scores for 60 min at RPE 7 (420.0), 45 min at RPE 4 (180.0), and 0.0 for out-of-range inputs.

---

### TST-WKO-039: Standard 7d/28d EWMA ACWR (Floor 20), Raw Aufbauphase Ratio & Tier-4 TSS-Normalized Session-RPE Fallback Verification (`ATT-9360`, `ATT-10870`) [Verified]
- **Requirement(s)**: `REQ-WKO-039` (`REQ-WKO-039.1`–`REQ-WKO-039.3`)
- **Component**: `PowerPhysiologyCalculator.kt`, `PowerPhysiologyCalculatorTest.kt`, `WorkoutRpeFeelTest.kt`
- **Jira**: `ATT-6879`, `ATT-9360`, `ATT-10870` | **Priority**: High | **Type**: Functional | **Verification Method**: Unit
- **Test Description**:
  1. *Standard 7d/28d EWMA ACWR, Floor 20 Gate & Raw Aufbauphase Ratio Test (`TST-WKO-039.1`, `PowerPhysiologyCalculatorTest#computePerformanceManagementChart_gatesAcwrStrictlyAtMinChronicLoad20AndExposesRawAcwr_tstWko039_1`, `PowerPhysiologyCalculatorTest#computePerformanceManagementChart_computesCtlAtlTsbAcwrRampRateAndZones`)*: Verify `computePerformanceManagementChart()` computes `chronicLoad28d` with `CHRONIC_ACWR_TAU_DAYS = 28.0` alongside unchanged `CTL (42d)`, `ATL (7d)`, and `TSB`, populates `currentChronicLoad28d`, emits `rawAcwr == null` when `chronicLoad28d <= 0.5` and `rawAcwr == atl / chronicLoad28d` when `chronicLoad28d > 0.5`, emits `acwr == null` and `acwrZone == null` for `chronicLoad28d < 20.0` (including exact boundary `19.99`), and emits active `acwr == atl / chronicLoad28d` with exact Gabbett `AcwrZone` (`< 0.80 / <= 1.30 / <= 1.50 / > 1.50`) at and above `chronicLoad28d >= 20.0` (`MIN_CHRONIC_LOAD_FOR_ACWR`).
  2. *Tier-4 RPE-to-TSS Scale & Foster sRPE Preservation Test (`TST-WKO-039.2`, `PowerPhysiologyCalculatorTest#calculateRpeTss_mapsAllTenBorgCr10LevelsScalesLinearlyAndGuardsInvalidInputs_tstWko039_2`, `PowerPhysiologyCalculatorTest#calculateHrTss_andResolveWorkoutTrainingLoad_followThreeTierHierarchy`, `WorkoutRpeFeelTest#testTier4TrainingLoadFallback`, `WorkoutRpeFeelTest#testSessionRpeCalculation`)*: Verify `calculateRpeTss()` maps all 10 Borg CR10 levels (`1..10`) to `20, 30, 40, 50, 60, 70, 80, 100, 120, 140` TSS/h scaled proportionally by duration (`1800 s` = `0.5x`), returns `0.0` for invalid RPE (`0, -2, 11`) or non-positive/non-finite durations (`0.0, -60.0, NaN, Infinity`), `resolveWorkoutTrainingLoad()` resolves Tier-4 to TSS scale (`1h @ RPE 8 == 100.0`, `RPE 7 == 80.0`, `RPE 6 == 70.0`) while preserving Tier 1–3 precedence, and `calculateSessionRpe(7, 3600.0)` still returns `420.0` (`REQ-WKO-038`).
- **Verified Evidence (`ATT-10870`, `78/78` Tier-1 PASS, `docs/engineering/test_evidence/tickets/ATT-10870/`)**: `PowerPhysiologyCalculatorTest#computePerformanceManagementChart_gatesAcwrStrictlyAtMinChronicLoad20AndExposesRawAcwr_tstWko039_1`, `PowerPhysiologyCalculatorTest#computePerformanceManagementChart_computesCtlAtlTsbAcwrRampRateAndZones`, `PowerPhysiologyCalculatorTest#calculateRpeTss_mapsAllTenBorgCr10LevelsScalesLinearlyAndGuardsInvalidInputs_tstWko039_2`, `PowerPhysiologyCalculatorTest#calculateHrTss_andResolveWorkoutTrainingLoad_followThreeTierHierarchy`.

---

### TST-WKO-040: Expandable Official Race Result Form & Workout Detail Summary Verification (`ATT-9026`, `ATT-10733`) [Verified]
- **Requirement(s)**: `REQ-WKO-040` (`REQ-WKO-040.1`–`REQ-WKO-040.4`)
- **Component**: `RaceResultFormState.kt`, `DurationInput.kt`, `OfficialRaceResultFormCard.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`, `OfficialRaceResultSummaryCard.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutRepository.kt`, `DurationInputTest.kt`
- **Jira**: `ATT-9026`, `ATT-10031`, `ATT-10733` | **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Form Math, Sport-Specific Presets, Time Parsing & Validation (`TST-WKO-040.1`, `RaceResultFormStateTest`, `DurationInputTest`)*: Verify exact canonical metric preset distances (`Run`: `5K`/`10K`/`Half Marathon`/`Marathon`; `Bike`: `40K_TT`/`100K`/`150K`/`200K`; `Other`: `5K`/`10K`/`Custom`), `presetsForSport`/`isSupportedFor`/`reconcilePresetForSport` across `METRIC`/`IMPERIAL` units, decimal-comma custom distance conversion, `MM:SS(.ss)`/`HH:MM:SS(.ss)` time parsing/formatting & centisecond rollover, `DurationSegments` smart paste (`"1:28:42"`, `"10:45:12"`, `"03:25"`, `"42:18.5"`), blank-`HH` `< 1h` serialization (`"02:45"` -> `165,000 ms`), `MM/SS >= 60` & `00:00:00` rejection, placement bounds (`place <= total`), `http(s)` URL validation, percentile formatting (`14 / 320 -> 4.4`), tracked value pre-fill, and lossless round-trip mapping.
  2. *ViewModel Persistence, Sport-Switch Reconciliation, Non-Destructive Untoggle & Clear (`TST-WKO-040.2`, `EditWorkoutRaceResultViewModelTest`)*: Verify `10K` preset + time + Overall/AG placements persist atomically via `WorkoutRepository.saveWorkoutWithRaceResult`, switching sport (`Run -> Bike`) reconciles incompatible `Marathon` preset to `PRESET_CUSTOM` clearing stale auto-filled distance text, hydrating a legacy Bike race with `HALF_MARATHON` preserves distance `"21.098"` as `PRESET_CUSTOM`, toggling `Race` OFF preserves any saved `RaceResult` in DB (`deleteRaceResult = false`) and restores fields on re-enable, explicit `clearRaceResult()` + Save deletes the row (`deleteRaceResult = true`), and validation blocks Save only while `race == true`.
  3. *Compose UI Expandable Form, Segmented Duration Input, Sport-Specific Chips & Workout Detail Summary (`TST-WKO-040.3`, `OfficialRaceResultUiTest`, `DurationInputTest`)*: Verify `OfficialRaceResultFormCard` expands on `Race` toggle, renders segmented `HH:MM:SS` `DurationInput` synchronized with tracked pre-fill, clear, and untouched legacy sub-second hydration, renders sport-specific chips (`Bike`: `40K_TT`/`100K`/`150K`/`200K`/`Custom` hiding `Half Marathon`/`Marathon`; `Other`: `5K`/`10K`/`Custom`), `10K`/`100K` preset / tracked pre-fill / clear interactions, `OfficialRaceResultSummaryCard` rendering for both running pace (`10K`, `42:18`, `4:13 min/km`, `#14 / 320 Overall (Top 4.4%)`, `#3 / 45 M40-44 (Top 6.7%)`, `#11 / 190 Gender (Top 5.8%)`, `Bib #1482`, clickable `resultsUrl`) and cycling speed (`BSportType.BIKE`, `40 km`, `1:00:00` -> `40 km/h`, `testOfficialRaceResultSummaryCard_displaysCyclingSpeedInKmPerHour`), and strict hiding inside `WorkoutDetailTabbedContent` when `workoutData.race == false` or `loadedRaceResult.workoutId != workoutData.id`.
  4. *Localization, Theme, Architecture & Visual Verification (`TST-WKO-040.4`, `DurationInputTest`)*: Verify 9/9 locales in `strings_race_results.xml`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, and `360dp @ 1.3x` `de`/`en`/`pl` Light/Dark/AMOLED screenshots inspected via `read_file` (`Rule 8.5`).
- **Verified Evidence (`ATT-9026` + `ATT-10031` + `ATT-10733`)**: `ATT-10733` targeted 7-suite run `53/53 PASS` (`DurationInputTest` `6/6`, `OfficialRaceResultUiTest` `7/7`, `RaceResultFormStateTest` `9/9`, `EditWorkoutRaceResultViewModelTest` `7/7`, `ManualRaceEntryTest` `8/8`, `ManualRaceEntryUiTest` `9/9`, `TriathlonRaceUiTest` `7/7`; `:app:detekt` `0` issues; `0` compiler warnings in touched files) + `Rule 8.5` `de` `360dp @ 1.3x` Light & `en` Dark/AMOLED PNGs inspected via `read_file` (`docs/engineering/test_evidence/tickets/ATT-10733/`), extending `ATT-10031` (`docs/engineering/test_evidence/tickets/ATT-10031/`) and `ATT-9026` (`docs/engineering/test_evidence/tickets/ATT-9026/`).

---

### TST-HRV-038: Morning Sleep & Wellness Settings Progressive Disclosure Verification [Implemented]
- **Target Requirement**: `REQ-HRV-038`
- **Target Verification Component**: `SettingsDataStoreTest.kt`, `PhysiologyModelsSectionTest.kt`
- **Verification Type**: Unit
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**:
  1. *Settings Progressive Disclosure Test (`TST-HRV-038`)*:
  • Verify default `OFF`, subordinate toggle visibility gating, and preference persistence round-trip.

---

### TST-HRV-039: Morning Readiness Database Migration V1->V2 & Symmetric Mapping Verification [Implemented]
- **Target Requirement**: `REQ-HRV-039`
- **Target Verification Component**: `HrvReadinessDatabaseManagerTest.kt`, `HrvReadinessEntryTest.kt`
- **Verification Type**: Unit
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**:
  1. *Schema V2 Evolution & Symmetric Mapping Test (`TST-HRV-039`)*:
  • Verify `onUpgrade` from V1 preserves legacy records and adds 5 nullable columns; verify `onCreate` equals `onUpgrade` schema and DTO mapping symmetry.

---

### TST-HRV-040: Standalone No-Strap, Resilient Morning Wellness Auto-Save & Newest-First History Backfill Verification (`ATT-7034`, `ATT-10003`, `ATT-10005`) [Verified]
- **Target Requirement**: `REQ-HRV-040`
- **Target Verification Component**: `MorningHrvCheckViewModelTest.kt`, `MorningHrvAutoSaveAndWellnessDecouplingTest.kt`, `MorningHrvCompactHeaderAndPinnedBarUiTest.kt`, `AthleteProfileViewModelHrvTest.kt`, `MorningHrvHistoryEditDialogTest.kt`
- **Verification Type**: Unit, Integration
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Standalone & Resilient Wellness Auto-Save Tests (`TST-HRV-040`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testCancelMeasurement_autoSavesEditedWellnessOnlyWhenEdited_andMergesLaterHrv_TST_HRV_040`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testZeroRrFailureAndHighArtifactAndSmoothed_autoSaveEditedWellnessStandalone_TST_HRV_040`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testDiscardSavedHrvWithEarlierPrimaryHrvAndEditedWellness_preservesEarlierPrimaryAndWellness_TST_HRV_040`)*:
  • Verify saving with no HR connection inserts entry with null `rmssdMs`; SWC baseline query excludes standalone entries.
  • Verify resilient standalone wellness auto-save when `hasUserEditedWellness == true` on HRV cancel (`cancelMeasurement`), zero-RR failure, high-artifact/smoothed-signal manual-save path, and HRV discard (preserving earlier primary HRV flag, emitting localized confirmation banner and toast, and retaining manual Wellness Save CTA).
  2. *Newest-First Morning HRV History & HRV-Only Retroactive Backfill Tests (`ATT-10005`, `AthleteProfileViewModelHrvTest#testHrvHistorySortedNewestFirst_whileHrvAndWellnessChartsStayChronological_TST_HRV_040`, `MorningHrvHistoryEditDialogTest#draftFromHrvOnlyEntry_seedsSensibleDefaultsPerSleepInputMode_TST_HRV_040`, `MorningHrvHistoryEditDialogTest#hrvHistoryList_rendersNewestFirst_andEditsExistingWellnessOnSave_Criterion1And2_TST_HRV_040`, `MorningHrvHistoryEditDialogTest#hrvOnlyEntry_backfillsWellnessAndReflectsImmediatelyOnRow_Criterion3_TST_HRV_040`)*:
  • Verify Morning HRV History displays newest-first (`dateIso` desc, `timestampMs` desc) while `hrvTrendSeries` and `wellnessTrendSeries` stay strictly ascending oldest-to-newest left-to-right, and verify tapping an HRV-only row seeds defaults (`5/5` Fresh for Muscle Feel) and persists backfilled wellness onto the existing row with immediate display on `HrvHistoryEntryRow`.
  3. *Unified 1..5 Muscle Feel Conversion, Left/Right Anchor Labels & Expert Settings Wording Tests (`ATT-10009`, `HrvReadinessEntryTest#muscleFeel1To5_andConversionHelpers_roundTripAndClampBounds_TST_HRV_040`, `MorningHrvCheckViewModelTest#testStandaloneWellnessSave_persistsRecordAndSetsSaved_TST_HRV_038`, `MorningHrvCheckViewModelTest#testWellnessInputSetters_updateUiState_TST_HRV_040`, `MorningWellnessScaleAndAnchorsUiTest#morningWellnessInputCard_displaysAnchorLabelsAndUnifiedMuscleFeelDefault5_Criterion1_TST_HRV_040`, `MorningWellnessScaleAndAnchorsUiTest#all9Locales_at360dpAnd1_3xFontScale_renderAnchorsSingleLineWithoutOverlapOrClipping_Rule8_5_TST_HRV_040`, `MorningWellnessScaleAndAnchorsUiTest#expertSettingsMorningCheckSection_displaysUpdatedMuscleFeelWordingAndPreservesToggle_Criterion4_TST_HRV_040`, `TranslationParityTest`)*:
  • Verify exact `1..5 <-> 5..1` conversion and `1..5` clamping in `HrvReadinessEntry`, Muscle Feel default `5` (Fresh) persisting `muscle_soreness_1_5 = 1`, compact left/right anchor labels rendering single-line without clipping or overlap across all 9 locales at `360.dp @ 1.3x`, updated Expert Settings -> Morning Check wording, and 100% 9-locale parity.
- **Verification Evidence**: `ATT-10009`: `420/420` PASS across 64 targeted/UI/parity/contract suites (`HrvReadinessEntryTest` `8/8`, `MorningHrvCheckViewModelTest` `30/30`, `MorningWellnessScaleAndAnchorsUiTest` `3/3`, `MorningHrvHistoryEditDialogTest` `9/9`, `MorningWellnessTrendProjectorTest` `7/7`, `MorningWellnessTrendUiTest` `6/6`, `TranslationParityTest` `12/12`, plus full `ui.hrv.*`, `ui.athleteprofile.*`, `ui.settings.tuning.*`), `:app:detekt` `0` issues, `0` new Kotlin warnings, live `emulator-5554` DE Light & Dark verification (`CRASH_LOG_LEN=0`, 6 Rule 8.5 audited PNGs), SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10009/`.

---

### TST-HRV-041: Decoupled Morning Wellness Save, Explicit Edit Tracking & In-Place HRV Record Merge / History Editing Verification (`ATT-7034`, `ATT-9833`, `ATT-10003`, `ATT-10005`, `ATT-10902`) [Verified]
- **Target Requirement**: `REQ-HRV-041`
- **Target Verification Component**: `MorningHrvAutoSaveAndWellnessDecouplingTest.kt`, `MorningHrvAutoSaveScreenTest.kt`, `MorningHrvCheckViewModelTest.kt`, `MorningHrvCheckScreenTest.kt`, `MorningHrvSleepViewModelTest.kt`, `MorningHrvStructuredTagsViewModelTest.kt`, `AthleteProfileViewModelHrvTest.kt`, `MorningHrvHistoryEditDialogTest.kt`, `TranslationParityTest.kt`
- **Verification Type**: Unit, Integration
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Decoupled In-Place Wellness Merge, Explicit Edit Tracking & Untouched-Default Protection Test (`TST-HRV-041`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testCleanCompletionWithEditedWellnessDuringCountdown_autoMergesIntoSingleRow_TST_HRV_041`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testInPlaceWellnessMergeAfterAutoSave_andEditResetsSavedState_noDuplicates_TST_HRV_041`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testWellnessSavedInReady_thenCleanHrvCompletes_mergesIntoSameRowWithoutDuplicates_TST_HRV_041`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testUntouchedWellnessDefaultsNeverPersistedSilentlyOnNavigateAway_TST_HRV_041`, `MorningHrvAutoSaveScreenTest#testCompletedAutoSavedControls_stressLocales_360dp_fontScale1_3_TST_HRV_041`, `MorningHrvCheckViewModelTest#testSaveReading_persistsAlcoholPortionsWithHrvMetrics_TST_HRV_054_2`, `TranslationParityTest`)*:
  • Verify clean HRV auto-save leaves all 5 wellness columns `null` when `hasUserEditedWellness == false` (untouched defaults never silently saved), and automatically merges edited Sleep & Wellness into the same `HrvReadinessEntry` row (`isWellnessSaved = true`, zero duplicates) when `hasUserEditedWellness == true`.
  • Verify tapping *"Save Morning Wellness"* after auto-save updates `savedEntryId` in-place via `updateEntry` preserving all HRV metrics with exactly 1 DB row, and editing any wellness input resets `isWellnessSaved = false` for in-place re-save.
  • Verify saving standalone wellness during `READY` and subsequently completing HRV merges HRV metrics into `savedWellnessEntryId` in-place with zero duplicate rows, while Pure Wellness Mode (`REQ-HRV-043`), `forceFullHrv` (`REQ-HRV-045`), `360.dp` @ `1.3x` stress-locale single-line layout (`de`/`pl`/`es`/`pt`), and 9-locale string parity remain intact.
  2. *Morning HRV History Edit Dialog, Legacy Muscle Feel Inversion, Expert Settings Filtering, Cancel/Delete Independence & Stress-Locale Verification (`ATT-10005`, `ATT-10009`, `AthleteProfileViewModelHrvTest#testUpdateHrvEntryWellness_preservesMeasuredHrvAndRefreshesHistoryAndWellness_TST_HRV_041`, `AthleteProfileViewModelHrvTest#testMorningCheckEditConfig_mirrorsExpertSettingsAndLastSleepTimes_TST_HRV_041`, `MorningHrvHistoryEditDialogTest#applyWellnessEdit_preservesMeasuredHrvAndDisabledFieldsUntouched_TST_HRV_041`, `MorningHrvHistoryEditDialogTest#realSqliteRepository_updatesRowInPlaceWithZeroDuplicates_TST_HRV_041`, `MorningHrvHistoryEditDialogTest#editDialog_respectsExpertSettingsTogglesAndSleepInputMode_Criterion4_TST_HRV_041`, `MorningHrvHistoryEditDialogTest#cancelPerformsZeroSave_andDeleteIconTriggersOnlyDeleteConfirmation_Criterion5_TST_HRV_041`, `MorningHrvHistoryEditDialogTest#stressLocales_deAndPl_360dp_fontScale1_3_singleLineActionsAndZeroOverflow_TST_HRV_041`, `MorningHrvHistoryEditDialogTest#editDialogAndHistoryRow_invertLegacyMuscleSorenessRowsAndRoundTrip_ATT10009_TST_HRV_041`)*:
  • Verify `MorningHrvHistoryEditDialog` loads `entry.muscleFeel1To5` (defaulting HRV-only backfill to `5`), converts back via `muscleFeelToSoreness` on Save while preserving `original.muscleSoreness1To5` untouched when disabled, displays DRY left/right anchor labels, updates rows in-place in real SQLite (`HrvReadinessRepository.updateEntry`) with zero duplicate rows, displays `Muscle feel: <muscleFeel1To5>/5` in `HrvHistoryRatingsSummaryRow`, respects Expert Settings toggles & `SleepInputMode`, reactively refreshes HRV History and Wellness trends, performs zero DB writes on Cancel/dismiss, keeps the row Delete `IconButton` strictly independent, passes `de`/`pl` `360.dp @ 1.3x` single-line layout checks, and maintains 9-locale string parity.
  3. *Complete Same-Day Morning Wellness Hydration, Manual-Edit Precedence & Standalone Re-Entry Duplicate Prevention (`ATT-10902`, `MorningHrvSleepViewModelTest#testSameDayHydration_restoresAllStoredWellnessFieldsIncludingRatingsAndStructuredContextTags_TST_HRV_041`, `MorningHrvSleepViewModelTest#testSameDayHydration_hrvBearingEntryHydratesAllFieldsWhileKeepingHasUserEditedFalseAndIdsUnbound_TST_HRV_041`, `MorningHrvSleepViewModelTest#testSameDayHydration_manualEditsBeforeAsyncHydrationCompletesAreNeverOverwritten_TST_HRV_041`, `MorningHrvSleepViewModelTest#testSameDayHydration_noWellnessTodayPreservesDefaultsHcPrefillAndPriorDayCarryOver_andTodayTagOverridesYesterday_TST_HRV_041`, `MorningHrvAutoSaveAndWellnessDecouplingTest#testReenterAfterStandaloneWellness_modifyResaveHrvMergeAndDiscard_preventsDuplicatesAndConflicts_TST_HRV_041`, `MorningHrvSleepUiTest#testHydratedMorningWellnessCard_displaysStoredValuesAndCapturesVisualPng_TST_HRV_041`)*:
  • Verified full same-day hydration of stored sleep, ratings (`sleepQuality1To5`, `morningEnergy1To5`, `muscleFeel1To5`), and context tags (`alcoholPortions`, structured `Injured`/`Sick`), `hasUserEditedWellness == false`, unbound `savedWellnessEntryId`/`savedEntryId` for prior HRV-bearing rows, per-field manual-edit precedence before async hydration completes, unchanged defaults/HC/prior-day carry-over when no wellness exists today (and today's structured tag overriding yesterday's carry-over), duplicate-free in-place re-save, HRV merge, and discard preservation on re-entering standalone rows, plus visual Compose rendering of hydrated values (`Rule 8.5` PNG audited via `read_file`).
- **Verification Evidence**: `ATT-10902`: `92/92` targeted PASS (`0` fail, `0` err, `0` skip) across 7 MorningHrv suites (`MorningHrvSleepViewModelTest` `14/14`, `MorningHrvAutoSaveAndWellnessDecouplingTest` `18/18`, `MorningHrvStructuredTagsViewModelTest` `4/4`, `MorningHrvCheckViewModelTest` `35/35`, `MorningHrvAutoStartAndProgressTest` `8/8`, `MorningHrvAdaptiveExtensionViewModelTest` `12/12`, `MorningHrvSleepUiTest` hydrated UI screenshot `1/1`); `0` compiler warnings & `0` Detekt issues on modified files; SHA-256 evidence bundle at `docs/engineering/test_evidence/tickets/ATT-10902/`. (Prior `ATT-10009`: `420/420` PASS across 64 suites at `docs/engineering/test_evidence/tickets/ATT-10009/`.)

---

### TST-HRV-042: Health Connect Sleep Prefill & Localization Parity Verification [Implemented]
- **Target Requirement**: `REQ-HRV-042`
- **Target Verification Component**: `HealthConnectManagerTest.kt`, `TranslationParityTest.kt`
- **Verification Type**: Unit
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Test Description**:
  1. *Health Connect Prefill & Localization Test (`TST-HRV-042`)*:
  • Verify graceful fallback when Health Connect permission is absent and 100% string parity across all 9 locales.

---

### TST-PER-050: **Multi-Sensor Telemetry Chart Overlays & Session Mean Comparison Verification Suite** (`ATT-8096`) [Verified]
- **Requirement(s)**: `REQ-PER-042` (`REQ-PER-042.1`..`REQ-PER-042.4`)
- **Component**: `MapModels.kt`, `WorkoutRepository.kt`, `TelemetryMetricGraph.kt`, `TelemetryMetricUtils.kt`, `TelemetryGraphColorPreferences.kt`, `MapDetailLayout.kt`, `WorkoutRepositoryTelemetryTest.kt`, `TelemetryMetricUtilsTest.kt`, `TelemetryGraphColorPreferencesTest.kt`, `TelemetryMetricGraphOverlayTest.kt`, `TelemetryMetricGraphMultiSourceUiTest.kt`, `MapDetailLayoutScrubSynchronizationTest.kt`, `MultiSensorChartsScreenshotTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-8096`
- **Status**: Verified
- **Test Description**:
  1. *Strict Source-Column Discovery & Dotted Device Name Lookup (`TST-PER-050.1`, `WorkoutRepositoryTelemetryTest.kt`)*:
  • Verify `"^${type.name} \\((.+)\\)$"` discovery against `cursor.columnNames` ignores canonical `ProxySensor` (`"HR"`) so `1` named column (`"HR (H10)"`) produces `<= 1` source, while `>= 2` named columns (including dotted `"POWER (KICKR v5.0)"`) resolve all named streams and session means across both `loadWorkoutDetailTelemetry` (GPS) and `getWorkoutTelemetryPoints` (trackless indoor).
  2. *`TelemetryMetricType.CADENCE` & Color Preference Key Invariance (`TST-PER-050.2`, `TelemetryMetricUtilsTest.kt`, `TelemetryGraphColorPreferencesTest.kt`)*:
  • Verify `PathPoint.cadence` extraction, `TelemetryMetricType.CADENCE` metric resolution/formatting (`rpm`), and `TelemetryGraphColorPreferences` persistence mapping to existing `telemetry_graph_color_SENSOR_CADENCE` (`THEME_DEFAULT` default).
  3. *Progressive-Disclosure `Layers` UI, Mean Legend & Zero-Clutter Gating (`TST-PER-050.3`, `TelemetryMetricGraphOverlayTest.kt`)*:
  • Verify `<= 1` named source hides the `Layers` toggle and comparison legend, whereas `>= 2` named sources show the toggle, secondary curve(s), and compact `Ø` mean comparison readout (`Ø %1$d bpm`, `Ø %1$d W`, `Ø %1$d rpm`).
  4. *Synchronized X-Axis Scrubbing Across Distance & Time (`TST-PER-050.4`, `MapDetailLayoutScrubSynchronizationTest.kt`)*:
  • Verify horizontal scrubbing in `DISTANCE` and `TIME` domains (both GPS and trackless workouts) updates overlaid source readout values synchronously while preserving `Rule 64` plot alignment.
  5. *9-Locale Parity & Rule 8.5 Compose PNG (`TST-PER-050.5`, `TranslationParityTest.kt`, `MultiSensorChartsScreenshotTest.kt`)*:
  • Verify 100% 9-locale parity (`EN/DE/ES/FR/IT/JA/NL/PL/PT`) with zero emojis (`ATT-5400`) and inspect rendered `docs/engineering/walkthroughs/img/ATT-8096_multisensor_charts.png` (Light + Dark) via `read_file` (`Rule 8.5`).


---

### TST-PER-051: **Eager Init-Order Safety Verification for PeriodsViewModel & Sibling** (`ATT-8569`) [Verified]
- **Requirement(s)**: `REQ-PER-043` (`REQ-PER-043.1`, `REQ-PER-043.2`)
- **Component**: `PeriodsViewModel.kt`, `WorkoutClustersViewModel.kt`, `PeriodsViewModelTest.kt`, `WorkoutClustersViewModelTest.kt`
- **Jira**: `ATT-8569`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Localization Parity**: `N/A - no UI strings`
- **Test Description**:
  1. *`PeriodsViewModel` Eager `UnconfinedTestDispatcher` Init & Reconciliation (`TST-PER-051.1`, `PeriodsViewModelTest.kt`)*:
     • Override `Dispatchers.setMain(UnconfinedTestDispatcher())` (simulating `Dispatchers.Main.immediate`) and instantiate `PeriodsViewModel` with both an empty `MutableStateFlow<List<WorkoutData>>(emptyList())` and a populated `MutableStateFlow` holding `WorkoutData` entries; assert construction succeeds without throwing `NullPointerException`, then select a workout for peek (`selectWorkoutForPeek`) and emit a cluster-renamed `WorkoutData` on `allWorkouts` to verify `peekedWorkoutDataWithTrack` reconciles `clusterName` while preserving `workoutName` (`REQ-PER-040.2`).
  2. *`WorkoutClustersViewModel` Defensive Eager Init (`TST-PER-051.2`, `WorkoutClustersViewModelTest.kt`)*:
     • Verify `WorkoutClustersViewModel` initializes `_peekedWorkoutDataWithTrack` prior to `init` (`observeClusterMutations()`), succeeding without `NullPointerException` under `UnconfinedTestDispatcher()` even if `clusterMutationEvents` emits synchronously at subscription time.
  3. *Emulator UI Launch Smoke Check (`TST-PER-051.3`, `emulator-5554`)*:
     • Install debug APK onto `emulator-5554`, launch `com.atrainingtracker.debug`, navigate to the **Periods** hub, verify the screen renders cleanly without crashing (`logcat` free of `FATAL EXCEPTION` / `PeriodsViewModel`), and capture UI/screenshot verification.
  4. *Tier 1 Targeted Unit Test Regression (`TST-PER-051.4`)*:
     • Run `./gradlew :app:testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsViewModelTest" --tests "com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersViewModelTest"` asserting 100% pass rate (`N/A - no UI strings`).

---

### TST-HRV-043: **Pure Wellness Mode & HRV Fallback Verification Suite** (`ATT-8598`) [Verified]
- **Requirement(s)**: `REQ-HRV-043` (`REQ-HRV-043.1`..`REQ-HRV-043.4`)
- **Component**: `MorningHrvCheckViewModel.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvCheckViewModelTest.kt`, `MorningHrvCheckScreenTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-8598`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**:
  1. *ViewModel `showMorningCheckOnStartScreen` Reactive Mapping (`TST-HRV-043.1`, `MorningHrvCheckViewModelTest.kt`)*:
     • Update `TuningPreferencesDataStore` (`showMorningCheckOnStartScreen = false`, `enableMorningSleepAndWellness = true`) and verify `MorningHrvCheckViewModel.uiState` reflects `showMorningCheckOnStartScreen == false` and `enableMorningSleepAndWellness == true`, while `saveStandaloneWellness()` persists with `rmssdMs == null` and sets `isWellnessSaved == true`.
  2. *Compose UI Pure Wellness Mode & Empty-State Verification (`TST-HRV-043.2`, `MorningHrvCheckScreenTest.kt`)*:
     • Render `MorningHrvCheckContent` with `showMorningCheckOnStartScreen = false`, `enableMorningSleepAndWellness = true`, `phase = READY`: assert wellness TopAppBar title/subtitle, `MorningWellnessInputCard` visibility, promoted primary `Save Morning Wellness` button (plus green `Saved` state when `isWellnessSaved = true`), and absence of `WakingProtocolChecklistCard`, `PostureAndDurationCard`, `MeasurementPacingCard`, HRV info button, and `Start Measurement` button.
     • Render with all 4 wellness sub-toggles `false`: assert `morning_hrv_wellness_empty_hint` is displayed.
  3. *Compose UI Enabled HRV & Fallback Verification (`TST-HRV-043.3`, `MorningHrvCheckScreenTest.kt`)*:
     • Verify full HRV layout (TopAppBar HRV title/info icon, protocol/posture/duration/pacing cards, `Start Measurement` button) renders when (a) `showMorningCheckOnStartScreen = true`, (b) `showMorningCheckOnStartScreen = false && enableMorningSleepAndWellness = false` (Athlete Profile fallback), and (c) `phase = MEASURING` (active measurement protection).
  4. *9-Locale Parity & Rule 8.5 Light/Dark Compose PNG (`TST-HRV-043.4`, `TranslationParityTest.kt`, `MorningHrvCheckScreenTest.kt`)*:
     • Verify `morning_hrv_wellness_subtitle` and `morning_hrv_wellness_empty_hint` across all 9 locales (`EN/DE/ES/FR/IT/JA/NL/PL/PT`) with zero emojis, and inspect captured Light & Dark PNG (`docs/engineering/walkthroughs/img/ATT-8598_morning_wellness_mode.png`) via `read_file`.
  5. *Tier 1 Targeted Regression Suite (`TST-HRV-043.5`)*:
     • Run `./gradlew :app:testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvCheckViewModelTest" --tests "com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvCheckScreenTest" --tests "com.atrainingtracker.trainingtracker.localization.TranslationParityTest" --tests "com.atrainingtracker.trainingtracker.ui.theme.ThemeColorCentralizationAuditTest"`.

### TST-HRV-044: **DFA alpha 1 Zone Graph, Margin Coordination & Scatter Parity Verification Suite** (`ATT-8710`) [Verified]
- **Requirement(s)**: `REQ-HRV-044` (`REQ-HRV-044.1`..`REQ-HRV-044.5`)
- **Component**: `TelemetryZoneMath.kt`, `TelemetryMetricGraph.kt`, `TelemetryMetricUtils.kt`, `HrvAlpha1ScatterChart.kt`, `TelemetryZoneMathTest.kt`, `TelemetryMetricGraphHrvTest.kt`, `HrvAlpha1ScatterChartTest.kt`
- **Jira**: `ATT-8710`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no UI strings`
- **Test Description**:
  1. *Inverted 3-Zone Math & Threshold Dash Filtering (`TST-HRV-044.1`, `TelemetryZoneMathTest.kt`)*:
     • Verify `calculateHrvDfaA1ZoneBands` clamps `[dataMin, dataMax]` (`[0.2, 1.4]`) into Anaerob (`Zone4`, top `[dataMin, T2]` per inverted effort Y-axis refined in `TST-HRV-046` / `ATT-8953`), Schwelle (`Zone3`, middle `[T2, T1]`), and Aerob (`Zone2`, bottom `[T1, dataMax]`) across default (`0.75`/`0.50`) and custom (`T1 = 1.50f` `MAX_DFA_A1_THRESHOLD`, `T2 = 0.15f`) inputs.
     • Verify `determineHrvDfaA1Zone` preserves `α1 > T1 -> Zone2`, `T2 <= α1 <= T1 -> Zone3` (`α1 == T1 -> Zone3`), `α1 < T2 -> Zone4`; verify `calculateHrvDfaA1ThresholdDashes` excludes out-of-range thresholds (`>= dataMax` or `<= dataMin`).
  2. *Scatter Dot Dynamic Threshold Parity (`TST-HRV-044.2`, `HrvAlpha1ScatterChartTest.kt`)*:
     • Render/evaluate `HrvAlpha1ScatterChart` with custom `t1`/`t2` (e.g., `t1 = 0.85f`, `t2 = 0.60f`) and assert scatter point colors match `HrvZoneIndicator.calculateZoneColor(p.alpha1, t1, t2)` rather than hardcoded defaults.
  3. *Compose UI Render, Margin Disjointness & Rule 8.5 Light/Dark PNGs (`TST-HRV-044.3`, `TelemetryMetricGraphHrvTest.kt`)*:
     • Using `createComposeRule()` (Robolectric, zero `src/main` file reads per `REQ-PRO-049.1`), render `TelemetryMetricGraph` (`HRV_DFA_A1`) with artifact gap (`> 5.0%`), scrubbing `currentDistance`, custom `T1`/`T2`, and `nonZonedHistogram` in Light & Dark themes; assert pixel colors reflect `Zone2`/`Zone3`/`Zone4` bands/curve/cursor, right-margin labels do not collide with `nonZonedHistogram`, `HEART_RATE` regression remains solid `accentColor`, and inspect captured Light/Dark PNGs via `read_file`.
  4. *Tier 1 Targeted Regression (`TST-HRV-044.4`)*:
     • Run `./gradlew :app:testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryZoneMathTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricGraphHrvTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricGraphZoneTest" --tests "com.atrainingtracker.trainingtracker.ui.map.TelemetryMetricGraphColorTest" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvAlpha1ScatterChartTest" --tests "com.atrainingtracker.trainingtracker.ui.tracking.TrackingHrvZoneIndicatorTest"`.

---

### TST-PER-052: **Multi-Source Track Layers, Elevation/Speed/Slope Overlays, Single-Source Attribution & Per-Chart Visibility Verification Suite** (`ATT-8080`, `ATT-10484`, `ATT-10581`, `ATT-10834`) [Verified]
- **Requirement(s)**: `REQ-PER-044` (`REQ-PER-044.1`..`REQ-PER-044.6`), `REQ-MAP-011`, `REQ-MAP-012`
- **Component**: `MapModels.kt`, `WorkoutMultiSourceSampleDiscovery.kt`, `WorkoutRepository.kt`, `MyPreferenceManager.kt`, `TelemetryGraphColorPreferences.kt`, `TelemetryMetricUtils.kt`, `TelemetryOverlayComponents.kt`, `TelemetryMetricGraph.kt`, `ElevationProfileOverlayComponents.kt`, `ElevationProfile.kt`, `TelemetryChartStack.kt`, `MapDetailLayout.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `TrackOnMapAftermathViewModel.kt`, `WorkoutMultiSourceSampleDiscoveryTest.kt`, `SingleSourceAttributionUiTest.kt`, `WorkoutRepositoryProjectionTest.kt`, `WorkoutRepositoryTelemetryTest.kt`, `TrackOnMapAftermathViewModelTest.kt`, `TelemetryMetricUtilsTest.kt`, `TelemetryGraphColorPreferencesTest.kt`, `ElevationProfileOverlayTest.kt`, `TelemetryMetricGraphOverlayTest.kt`, `ChartHeaderInlineAlignmentUiTest.kt`, `MapDetailLayoutScrubSynchronizationTest.kt`, `TelemetryChartStackVisibilityTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`
- **Jira**: `ATT-8080`, `ATT-9714`, `ATT-10484`, `ATT-10581`, `ATT-10834`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**:
  1. *`TrackType.ATT_FUSED`, Alias Resolution & `NETWORK` Removal (`TST-PER-052.1`, `WorkoutRepositoryProjectionTest.kt`, `WorkoutRepositoryTelemetryTest.kt`, `TelemetryChartStackVisibilityTest.kt`)*:
     • Verify `TrackType.entries` contains `BEST`, `GPS`, `FUSED`, `ATT_FUSED` (no `NETWORK`), `ATT_FUSED` extracts `LATITUDE_att_fused`/`LONGITUDE_att_fused`, `GPS`/`FUSED` resolve both `"LATITUDE (GPS)"` / `"LATITUDE (Google Fused)"`, underscore `_gps`/`_google_fused`, and localized device column names (`"Phone GPS (Satellite)"`, `"Smartphone GPS (Satellit)"`), legacy `"NETWORK"` entries in DataStore `enabled_track_types` are ignored safely, and `PeriodMapScreen`/`WorkoutClusterHeatmapScreen`/`WorkoutClustersScreen` wire `showTechnicalTracks = true` and `multiSensorOverlays`.
  2. *Generic Column Discovery & Negative/Zero Value Retention (`TST-PER-052.2`, `WorkoutRepositoryTelemetryTest.kt`)*:
     • Verify `discoverNamedSourceColumns` / `discoverMultiSourceOverlayColumns` resolve `<SENSOR> (<name>)` (including `"ALTITUDE (att_fused_altitude_slope)"` and `"ALTITUDE (Topografische Höhe (DEM))"`) and `_(gps|google_fused|att_fused)` (`SPEED_mps_att_fused`, `ALTITUDE_att_fused`) while excluding `_network` and preserving `ATT-8096` `HR`/`POWER`/`CADENCE` behavior (`>= 2` sources).
     • Verify `OverlaySeriesAccumulator` retains negative `SLOPE` (`-8.0%`), `0.0%` flat, and `<= 0.0 m` sea-level `ALTITUDE` samples across GPS and trackless workouts while maintaining `> 0` gating for `HR`/`CADENCE` and `>= 0` for `POWER`/`SPEED_mps`.
  3. *`ElevationProfile` Overlays, Inline Chart Header Alignment, `SPEED`/`PACE` Unit Conversion & `SLOPE` Graph (`TST-PER-052.3`, refined by `ATT-9714`, `TelemetryMetricUtilsTest.kt`, `TelemetryGraphColorPreferencesTest.kt`, `ElevationProfileOverlayTest.kt`, `TelemetryMetricGraphOverlayTest.kt`, `ChartHeaderInlineAlignmentUiTest.kt`, `MapDetailLayoutScrubSynchronizationTest.kt`, `TelemetryChartStackVisibilityTest.kt`)*:
     • Verify `TelemetryMetricType.SLOPE` (`%` formatting, `telemetry_graph_color_SENSOR_SLOPE` key), `SPEED`/`PACE` m/s -> user-unit (`km/h`/`mi/h`) and inverted-pace (`min/km`/`min/mi`) overlay conversion, `ElevationProfile` `Layers` toggle (`<= 1` hidden, `>= 2` shows curves + `Ø` mean legend), and synchronized `DISTANCE`/`TIME` scrubbing across `ElevationProfile`, `SPEED`/`PACE`, `SLOPE`, `HR`, `POWER`, and `CADENCE`.
     • Verify single-row inline header alignment (`ChartHeaderInlineAlignmentUiTest.kt`, `ATT-9714`): `ElevationProfile` aligns heading, `Layers` (`>= 2` sources), and `(i)` inline on one `ChartHeaderRow` with matched `36.dp` targets / `20.dp` icons, right-edge parity with `TelemetryMetricGraph` `Layers`, compact vertical gap above plots, non-overlapping long German scrub readouts, unobstructed Portrait scrubbing badge layout, and Landscape `GlobalTelemetryZoomToolbar` top clearance (`ElevationProfileSection(applyLandscapeToolbarTopPadding = ...)`).
  4. *Persisted Per-Chart Visibility Toggles, Canonical Order & `Rule 64` Alignment (`TST-PER-052.4`, `TelemetryChartStackVisibilityTest.kt`, refined by `ATT-9355`)*:
     • Verify DataStore `hidden_telemetry_charts` defaults to all charts enabled and decodes by enum `.name`, toggling individual charts updates `CHARTS` immediately and persists across sessions, filter trigger remains accessible when all charts are hidden, `Rule 64` horizontal plot alignment holds, and both rendered graphs and `"Visible Charts"` dropdown items follow `SPEED_PACE -> SLOPE -> CADENCE -> POWER -> HEART_RATE -> W_PRIME_BAL -> HRV_DFA_A1 -> HRV_RMSSD` (`testTelemetryChartStack_ordersCadenceBeforePowerAndHeartRateAfterPower_att9355`, `testCaptureCadenceHeartRateOrderLightAndDarkScreenshot_att9355`).
  5. *9-Locale Parity, LoC Ceilings & `Rule 8.5` PNG (`TST-PER-052.5`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`, `DetailedDesignParityContractTest.kt`, `TelemetryChartStackVisibilityTest.kt`)*:
     • Verify 100% 9-locale parity (`track_type_att_fused`, `graph_heading_slope`, `chart_single_source_cd`, visibility/overlay strings, zero `track_type_network`, zero emojis), pass `ArchitectureConformanceContractTest` (`WorkoutRepository.kt <= 5,117`, `TelemetryMetricGraph.kt <= 1,965`, `MapDetailLayout.kt <= 1,500`, `ElevationProfile.kt <= 1,500`) and `DetailedDesignParityContractTest`, and inspect `docs/engineering/walkthroughs/img/ATT-8080_multisource_charts_visibility.png` (Light & Dark) via `read_file`.
  6. *Single-Source Sensor Attribution Discovery, Repository Propagation & Compose UI Verification (`TST-PER-052.6`, `ATT-10484`, extended to HRV by `ATT-10581`, refined by `ATT-10834`)*:
     • Pure-JVM discovery & repository tests verify `0` named columns -> `null` (legacy/imported canonical-only, incl. canonical-only `HRV_DFA_A1`/`HRV_RMSSD` and canonical + virtual `HRV metrics`), `1` named physical column -> normalized display name (`"GROUND_CONTACT_BALANCE (Polar H10)"`, `"HRV_DFA_A1 (Polar H10)"`, `"HRV_RMSSD (Polar H10)"` even alongside `"HRV_* (HRV metrics)"` -> `"Polar H10"`, `"STEP_LENGTH_att_fused"` -> `"ATT Fused"`, `"VERTICAL_RATIO_att_fused"` -> `"ATT Fused"`, `"ALTITUDE (att_fused_altitude_slope)"` -> `"ATT Fused (Alt/Slope)"`, excluding `_network`), `>= 2` valid physical sources -> multi-source overlays with zero single-source collision and zero redundant virtual `HRV metrics` overlay (incl. `Polar H10` + `Polar Verity Sense` + `HRV metrics`), and `>= 2` physical schema columns with only `1` active non-null source alongside `HRV metrics` -> single-source fallback (`"Polar H10"`) across GPS and trackless paths.
     • Robolectric Compose UI tests verify non-interactive single-source attribution pill rendering on `HRV_DFA_A1`, `HRV_RMSSD`, `GROUND_CONTACT_BALANCE`, `STEP_LENGTH`, `VERTICAL_RATIO`, `HEART_RATE`, `SPEED`/`PACE`, and `ElevationProfile`, interactive `Layers` + `Ø` mean legend rendering on `>= 2`-source `HRV_DFA_A1`/`HRV_RMSSD` and `GROUND_CONTACT_TIME`, zero attribution pill on `0`-source legacy charts (incl. canonical-only HRV), and clean non-overlapping layout in `en` (`360.dp`, `100%`) and `de` stress locale (`360.dp`, `130%`) with `read_file` PNG inspection.
- **Verification Evidence**: Verified (`ATT-10834`, Tier-1 targeted `:app:testDebugUnitTest --rerun` `79/79 PASS` across `6` suites, `0` failures, `0` errors, `0` skips, `:app:detekt` `0` weighted issues, `0` production compiler warnings on touched files, `N/A - 0 string changes`, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10834/`): `HrvPostWorkoutRecomputerTest` (`17/17`, incl. `recomputeWorkout_updatesVirtualHrvMetricsColumnsWithoutLag_andPreservesLegacyAndNonH10_ATT10834`), `WorkoutMultiSourceSampleDiscoveryTest` (`6/6`, incl. `hrvMetricsVirtualComposite_isSuppressedWhenPhysicalOrPrimaryExists_andDualPhysicalRetained_ATT10834`), `WorkoutRepositoryTelemetryTest` (`26/26`), `SingleSourceAttributionUiTest` (`11/11`, incl. `hrvCharts_suppressVirtualHrvMetricsAlongsidePolarH10_andCaptureVerificationScreenshot_ATT10834`), `ArchitectureConformanceContractTest` (`16/16`), `DetailedDesignParityContractTest` (`3/3`), and `Rule 8.5` PNG (`01_hrv_dedup_single_source_en_360dp.png`) audited via `read_file`.

---

### TST-PER-053: **Activity & Phone Carriage Mode Timeline Coalescing, ViewModel Propagation & Behavioral Compose UI Suite** (`ATT-8916`) [Verified]
- **Requirement(s)**: `REQ-PER-045` (`REQ-PER-045.1`..`REQ-PER-045.5`)
- **Component**: `ActivityCarriageTimeline.kt`, `ActivityCarriageTimelineCalculator.kt`, `ActivityCarriageTimelineCard.kt`, `Color.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `ActivityCarriageTimelineCalculatorTest.kt`, `WorkoutRepositoryTelemetryTest.kt`, `TrackOnMapAftermathViewModelTest.kt`, `ActivityCarriageTimelineCardTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `TranslationParityTest.kt`, `UiReflectionOnlyTestAuditContractTest.kt`, `SourceTextReadingAuditContractTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-8916`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Test Description**:
  1. *Pure-JVM Coalescing, Sliver Absorption & Edge Math (`TST-PER-053.1`, `ActivityCarriageTimelineCalculatorTest.kt`)*:
     • Verify bakery-tour sequence (`UNKNOWN(2s)` warmup -> `BIKE_FRONT_POCKET` -> `WALKING_TRANSITION` -> `STATIONARY` -> `WALKING_TRANSITION` -> `BIKE_FRONT_POCKET`) absorbs `<= 5s` `UNKNOWN` into adjacent active span, preserves all 5 chronological segments (`startTimeSec`, `endTimeSec`, `durationSec`, `distanceMeters`), and aggregates per-mode summaries (`durationPercentage` sums to `100%`).
     • Verify genuine `1–5s` active transitions (`0..7`) are NEVER debounced away, `> 5s` `UNKNOWN(-1)` gaps are retained as distinct `UNKNOWN` segments included in `totalDurationSec`, pause gaps (`dt > 5s`) clamp `dt <= 5s`, and zero-distance indoor/stationary workouts produce `totalDistanceMeters == 0.0`, `distancePercentage == 0f` (no `NaN`), and strictly positive duration weights.
  2. *Repository Pre-Decimation Extraction & Legacy/All-`UNKNOWN` Omission (`TST-PER-053.2`, `WorkoutRepositoryTelemetryTest.kt`)*:
     • Verify `WorkoutRepository.loadWorkoutDetailTelemetry` returns `activityCarriageTimeline = null` for legacy tables without `ACTIVITY_AND_CARRIAGE_MODE` AND for tables containing exclusively `NULL`/`UNKNOWN(-1)` rows.
     • Verify `> 800`-row GPS and trackless (`hasCarriageMode`-only or scalar+carriage) workouts preserve brief mid-workout `WALKING_TRANSITION` / `STATIONARY` segments without decimation loss.
  3. *ViewModel Reset, Dual GPS/Trackless Forwarding & All-5-Host Wiring (`TST-PER-053.3`, `TrackOnMapAftermathViewModelTest.kt`)*:
     • Verify `TrackOnMapAftermathViewModel.loadAftermathData` resets `activityCarriageTimeline = null` when switching workouts (`!isSameWorkout`), and propagates `telemetry.activityCarriageTimeline` in both the GPS `fullTracks.isNotEmpty()` path AND the trackless `else` fallback path.
  4. *Behavioral Compose UI (`createComposeRule()`), Graceful Omission & `Rule 8.5` Light/Dark PNG (`TST-PER-053.4`, `ActivityCarriageTimelineCardTest.kt`)*:
     • Using `createComposeRule()` with strictly `0` `src/main` file reads (`SourceTextReadingAuditContractTest`, `UiReflectionOnlyTestAuditContractTest`), verify `ActivityCarriageTimelineCard` (standalone and inside `WorkoutDetailTabbedContent` `DETAILS` section): renders proportional timeline bar + summary mode labels (`PhoneCarriageMode.labelResId`), handles zero-distance stationary/indoor timelines without `Modifier.weight(<= 0f)` crashes, toggles expandable chronological phase breakdown rows on tap, and renders nothing when `timeline == null` or empty. Capture and visually inspect Light & Dark PNG (`docs/engineering/walkthroughs/img/ATT-8916_carriage_timeline.png`) via `read_file`.
  5. *9-Locale Parity, Theme Color & Build Contracts (`TST-PER-053.5`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `WorkoutDetailTabsTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Verify 100% 9-locale parity in `values*/strings_workout_details.xml` (zero emojis), `0` `Color(0x...)` outside `Color.kt`, `"v3|"` & `14`-entry `WorkoutDetailSectionType` intact, `WorkoutSamplesDatabaseManager.java == 1,533` LoC, and `WorkoutRepository.kt <= 5,117` LoC.

---

### TST-HRV-045: **Full HRV Route Override (`forceFullHrv`) & Pure Wellness Regression Suite** (`ATT-8846`) [Verified]
- **Requirement(s)**: `REQ-HRV-045` (`REQ-HRV-045.1`..`REQ-HRV-045.4`)
- **Component**: `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `MorningHrvCheckScreen.kt`, `SingleActivityNavigationTest.kt`, `MorningHrvCheckScreenTest.kt`, `ArchitectureConformanceContractTest.kt`, `SourceTextReadingAuditContractTest.kt`, `DeadCodeEliminationContractTest.kt`
- **Jira**: `ATT-8846`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no UI strings`
- **Test Description**:
  1. *Parameterized Route & Drawer Query-Stripping Runtime Unit Tests (`TST-HRV-045.1`, `SingleActivityNavigationTest.kt`)*:
     • Strictly zero `src/main` file reads (`SourceTextReadingAuditContractTest`). Verify `NavRoutes.MORNING_HRV == "morning_hrv"`, `NavRoutes.ARG_FORCE_FULL_HRV == "forceFullHrv"`, `NavRoutes.MORNING_HRV_PATTERN == "morning_hrv?forceFullHrv={forceFullHrv}"`, `NavRoutes.morningHrv() == "morning_hrv"`, `NavRoutes.morningHrv(false) == "morning_hrv"`, `NavRoutes.morningHrv(true) == "morning_hrv?forceFullHrv=true"`, `NavRoutes.fromDrawerItemId(R.id.drawer_morning_hrv) == NavRoutes.MORNING_HRV`, and `NavRoutes.toDrawerItemId("morning_hrv?forceFullHrv=true") == R.id.drawer_morning_hrv`.
  2. *Compose UI `forceFullHrv = true` Override Verification (`TST-HRV-045.2`, `MorningHrvCheckScreenTest.kt`)*:
     • Using `createComposeRule()`, render `MorningHrvCheckContent` with `forceFullHrv = true`, `showMorningCheckOnStartScreen = false`, `enableMorningSleepAndWellness = true`, `phase = MorningHrvPhase.READY`: assert TopAppBar displays `morning_hrv_title`, `morning_hrv_subtitle`, and clickable `morning_hrv_info_button` opening `HrvInfoBottomSheet`; assert `morning_hrv_protocol_card`, `morning_hrv_posture_duration_card`, `morning_hrv_wellness_card`, `morning_hrv_pacing_card`, `morning_hrv_start_button`, and `morning_hrv_save_wellness_secondary_button` are displayed while `morning_hrv_save_wellness_primary_button` does not exist.
     • Render `MorningHrvCheckContent` with `forceFullHrv = true`, `showMorningCheckOnStartScreen = false`, `enableMorningSleepAndWellness = false`, `phase = MorningHrvPhase.READY`: assert full HRV measurement UI is displayed while `morning_hrv_wellness_card` and wellness save buttons do not exist.
  3. *Compose UI Pure Wellness Mode Regression (`TST-HRV-045.3`, `MorningHrvCheckScreenTest.kt`)*:
     • Render `MorningHrvCheckContent` with `forceFullHrv = false` (default), `showMorningCheckOnStartScreen = false`, `enableMorningSleepAndWellness = true`, `phase = MorningHrvPhase.READY` (Start Screen / Drawer entry): assert pure wellness mode (`REQ-HRV-043`) remains strictly preserved (HRV cards, info button, and `morning_hrv_start_button` absent; `morning_hrv_save_wellness_primary_button` displayed).
  4. *Rule 8.5 Light/Dark Compose PNG & Live `emulator-5554` E2E Verification (`TST-HRV-045.4`, `MorningHrvCheckScreenTest.kt`, `emulator-5554`)*:
     • Capture side-by-side Light & Dark PNG (`docs/engineering/walkthroughs/img/ATT-8846_morning_hrv_force_full.png`) rendering `MorningHrvCheckContent` with `forceFullHrv = true`, `showMorningCheckOnStartScreen = false`, `enableMorningSleepAndWellness = true` and inspect via `read_file` against the 4-point Visual Self-Inspection Checklist.
     • Deploy debug APK onto `emulator-5554` and verify with `showMorningCheckOnStartScreen = false` & `enableMorningSleepAndWellness = true` that tapping Start Screen *"Morning Check"* opens pure wellness mode while tapping *Athlete Profile -> HRV* tab *"Measure Morning HRV"* opens full HRV measurement UI with clean `logcat`.
  5. *Tier 1 Targeted Regression & Architecture Contracts (`TST-HRV-045.5`)*:
     • Run `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.ui.hrv.MorningHrvCheckScreenTest" --tests "com.atrainingtracker.trainingtracker.ui.navigation.SingleActivityNavigationTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest" --tests "com.atrainingtracker.trainingtracker.build.SourceTextReadingAuditContractTest" --tests "com.atrainingtracker.trainingtracker.build.DeadCodeEliminationContractTest"` verifying `MorningHrvCheckScreen.kt <= 1,500` LoC, `AthleteProfileScreen.kt == 1,975` LoC (`0` edits), `private fun` `@Preview`s, and `0` `src/main` reads in tests.

---

### TST-HRV-046: **Inverted DFA alpha 1 Y-Axis Mapping, Gradient Stops & Spatial Pixel Verification Suite** (`ATT-8953`) [Verified]
- **Requirement(s)**: `REQ-HRV-046` (`REQ-HRV-046.1`..`REQ-HRV-046.4`)
- **Component**: `TelemetryZoneMath.kt`, `TelemetryMetricGraph.kt`, `TelemetryZoneMathTest.kt`, `TelemetryMetricGraphHrvUiTest.kt`, `TelemetryMetricGraphHrvTest.kt`, `HrvAlpha1ScatterChartUiTest.kt`, `ArchitectureConformanceContractTest.kt`, `DeadCodeEliminationContractTest.kt`, `SourceTextReadingAuditContractTest.kt`
- **Jira**: `ATT-8953`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no UI strings`
- **Test Description**:
  1. *Shared Y-Inversion Helper & Inverted Gradient Boundary Unit Tests (`TST-HRV-046.1`, `TelemetryZoneMathTest.kt`)*:
     • Verify `isInvertedTelemetryYAxis` returns `true` for `PACE` and `HRV_DFA_A1` and `false` for `HEART_RATE`, `POWER`, `SPEED`, `SLOPE`, `HRV_RMSSD`.
     • Verify `mapTelemetryValueToY` maps `0.20 -> top`, `0.50 -> 25%`, `0.75 -> 45.83%`, `1.40 -> bottom` when inverted.
     • Verify `buildHrvDfaA1VerticalGradientStops` produces monotonically non-decreasing stops in `[0f, 1f]` with `0f = Zone4` (Anaerob top) -> `1f = Zone2` (Aerob bottom) for default (`0.75/0.50`), degenerate (`T1 == T2 = 0.70`), exact boundary (`T2 = 0.20`, `T1 = 1.40`), and out-of-range (`T1 = 1.50f`/`T2 = 0.50f`, `T1 = 1.50f`/`T2 = 0.15f`) thresholds.
  2. *Spatial Top-vs-Bottom Compose UI Pixel Verification — Portrait & Landscape (`TST-HRV-046.2`, `TelemetryMetricGraphHrvUiTest.kt`)*:
     • Using `createComposeRule()` (`0` `src/main` reads), render `TelemetryMetricGraph(HRV_DFA_A1)` in portrait (`isLandscape = false`) and landscape (`isLandscape = true` with `AlignedMarginalLinearDistribution`): assert top band of plot & marginal histogram renders `Zone4` red (and NOT `Zone2` green) while bottom band renders `Zone2` green (and NOT `Zone4` red).
  3. *Rule 8.5 Light/Dark PNG Capture & Historical Asset Integrity (`TST-HRV-046.3`, `TelemetryMetricGraphHrvUiTest.kt`)*:
     • Preserve `docs/engineering/walkthroughs/img/ATT-8710_dfa_a1_zone_graph.png` untouched; capture deterministic side-by-side Light & Dark PNG to `docs/engineering/walkthroughs/img/ATT-8953_dfa_a1_inverted_yaxis.png` and inspect via `read_file` against the 4-point Rule 8.5 checklist.
  4. *Out-of-Range Thresholds, Heart Rate & Scatter Orientation Invariance (`TST-HRV-046.4`, `TelemetryMetricGraphHrvUiTest.kt`, `HrvAlpha1ScatterChartUiTest.kt`)*:
     • Assert `T1 = 1.50f` emits `Zone4` top / `Zone3` bottom without `Zone2`, `HEART_RATE` preserves solid `CRIMSON` stroke, and `HrvAlpha1ScatterChart` keeps standard Cartesian orientation (`REQ-PER-035.4`).
  5. *Tier 1 Targeted Regression & Architecture Contracts (`TST-HRV-046.5`)*:
     • Run `./gradlew :app:testDebugUnitTest --rerun --tests "*TelemetryZoneMathTest" --tests "*TelemetryMetricGraphHrvUiTest" --tests "*TelemetryMetricGraphHrvTest" --tests "*TelemetryMetricGraphZoneTest" --tests "*HrvAlpha1ScatterChartUiTest" --tests "*ArchitectureConformanceContractTest" --tests "*DeadCodeEliminationContractTest" --tests "*SourceTextReadingAuditContractTest"` verifying `TelemetryMetricGraph.kt <= 1,965` LoC, `private fun` `@Preview`s, and `0` `src/main` reads.

---

### TST-HRV-047: **Dynamic Outlier-Resilient rMSSD Y-Axis Bounds, Labels & Spatial Spread Verification Suite** (`ATT-9171`) [Verified]
- **Requirement(s)**: `REQ-HRV-047` (`REQ-HRV-047.1`..`REQ-HRV-047.4`)
- **Component**: `TelemetryZoneMath.kt`, `TelemetryMetricGraph.kt`, `TelemetryZoneMathTest.kt`, `TelemetryMetricGraphHrvUiTest.kt`, `TelemetryMetricGraphHrvTest.kt`, `TelemetryMetricGraphZoneTest.kt`, `ArchitectureConformanceContractTest.kt`, `DeadCodeEliminationContractTest.kt`, `SourceTextReadingAuditContractTest.kt`
- **Jira**: `ATT-9171`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no UI strings`
- **Test Description**:
  1. *Dynamic Bounds, Outlier Guard & Axis Label Unit Tests (`TST-HRV-047.1`, `TelemetryZoneMathTest.testCalculateHrvRmssdYAxisBounds_dynamicOutlierResilientAndEdgeCases_TST_HRV_047`, `TelemetryZoneMathTest.testFormatHrvRmssdAxisLabel_cleanIntegerFractionalAndDefensive_TST_HRV_047`)*:
     • Verify `calculateHrvRmssdYAxisBounds` across exercise `1.89-5.64 ms -> (0.0, 7.0)`, moderate `8-45 ms -> (0.0, 60.0)`, transient spike `45 ms` over `2-6 ms` steady-state (`N >= 5`) -> `(0.0, 7.0)`, genuine resting `40-120 ms -> (0.0, 140.0)` (`>= max * 1.15`) and `120-180 ms -> (0.0, 220.0)`, empty/zero/single-value `[3.2] -> (0.0, 5.0)` & `[120.0] -> (0.0, 140.0)`, `NaN`/`Infinity`/negative filtering, and `Double.MAX_VALUE` overflow safety.
     • Verify `formatHrvRmssdAxisLabel` (`0.0 -> "0"`, `-0.0 -> "0"`, `7.0 -> "7"`, `6.5 -> "6.5"`/`"6,5"`, `NaN`/`Infinity -> "0"`).
  2. *Portrait & Landscape Spatial Spread + Artifact/Spike Resilience Compose UI Verification (`TST-HRV-047.2`, `TelemetryMetricGraphHrvUiTest.testRmssdGraph_dynamicYAxisLightDarkPngAndSpatialSpread_TST_HRV_047`, `TelemetryMetricGraphHrvUiTest.testRmssdGraph_landscapeHistogramAndRestingScaling_TST_HRV_047`)*:
     • Using `createComposeRule()` (`0` `src/main` reads), render `TelemetryMetricGraph(HRV_RMSSD)` for exercise `1.89-5.64 ms` and spike-contaminated (`2-6 ms` + `45 ms` warmup/artifact spike) streams in portrait (`isLandscape = false`) and landscape (`isLandscape = true` with `AlignedMarginalLinearDistribution`): assert TEAL curve and marginal histogram pixels span upper-middle/upper vertical chart regions (not flattened along bottom 10%) and populate multiple histogram bins, while resting `40-120 ms` renders cleanly with zero clipping.
  3. *Rule 8.5 Light/Dark PNG Capture & Legacy Asset Integrity (`TST-HRV-047.3`, `TelemetryMetricGraphHrvUiTest.testRmssdGraph_dynamicYAxisLightDarkPngAndSpatialSpread_TST_HRV_047`)*:
     • Preserve `docs/engineering/walkthroughs/img/ATT-8710_dfa_a1_zone_graph.png` and `ATT-8953_dfa_a1_inverted_yaxis.png` untouched; capture deterministic side-by-side Light & Dark PNG (`1.89-5.64 ms` exercise rMSSD) strictly to `docs/engineering/walkthroughs/img/ATT-9171_rmssd_dynamic_yaxis.png` and inspect via `read_file` against the 4-point Rule 8.5 checklist.
  4. *Tier 1 Targeted Regression & Architecture Contracts (`TST-HRV-047.4`)*:
     • Run `./gradlew :app:testDebugUnitTest --rerun --tests "*TelemetryZoneMathTest" --tests "*TelemetryMetricGraphHrvUiTest" --tests "*TelemetryMetricGraphHrvTest" --tests "*TelemetryMetricGraphZoneTest" --tests "*ArchitectureConformanceContractTest" --tests "*DeadCodeEliminationContractTest" --tests "*SourceTextReadingAuditContractTest"` verifying `TelemetryMetricGraph.kt <= 1,965` LoC, `private fun` `@Preview`s, `0` `src/main` reads, and zero regressions on `HRV_DFA_A1` and `HEART_RATE`.

---

### TST-HRV-048: **WorkoutRr.db Beat-Level Artifact Flag Persistence & Live vs Post-Workout HRV Reconciliation Suite** (`ATT-9160`) [Verified]
- **Requirement(s)**: `REQ-HRV-048` (`REQ-HRV-048.1`..`REQ-HRV-048.4`)
- **Component**: `RrArtifactFilter.kt`, `WorkoutRrDatabaseManager.kt`, `WorkoutRrRepository.kt`, `HrvPostWorkoutRecomputer.kt`, `HRVMetricsDevice.kt`, `RrArtifactFilterTest.kt`, `HrvGoldenOracleTest.kt`, `WorkoutRrDatabaseManagerTest.kt`, `WorkoutRrRepositoryTest.kt`, `HrvPostWorkoutRecomputerTest.kt`, `HRVMetricsDeviceTest.kt`, `DfaCalculatorTest.kt`, `ArchitectureConformanceContractTest.kt`, `DeadCodeEliminationContractTest.kt`, `SourceTextReadingAuditContractTest.kt`
- **Jira**: `ATT-9160`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no UI strings`
- **Test Description**:
  1. *1:1 Input Artifact/Gap Metadata & NeuroKit2 Golden Parity (`TST-HRV-048.1`, `RrArtifactFilterTest.testInputArtifactFlagsAndGapBeats_aligned1To1AcrossArtifactsAndHardwareGaps_TST_HRV_048`, `HrvGoldenOracleTest.kt`, `DfaCalculatorTest.kt`)*:
     • Verify `inputArtifactFlags`/`inputGapBeats` size equals input `beats.size` across clean, ectopic (`1`, `gap=0`), merged short pair (both indices `2`, `gap=0`), missed `779.3 ms` amidst `385 ms` (`4`, `gap=1`), unflagged `5196 ms` gap (`5`, `gap>=5`), hardware `ARTIFACT_GAP` (`max(event.gapBeats, gapCount - 1)` preserved), and stale-flag reset (`-> 0`); verify `HrvGoldenOracleTest` stays within NeuroKit2 `0.2.10` tolerances (`|ΔrMSSD| <= 0.5 ms`, `|Δα1| <= 0.02`/`0.03`).
  2. *Delta-Batched DB Flag Persistence, Idempotency & Configurable Gate Threshold (`TST-HRV-048.2`, `WorkoutRrDatabaseManagerTest.updateBeatQualityFlags_updatesTargetBeatsTransactionallyAndCountsModifiedRows_TST_HRV_048`, `WorkoutRrRepositoryTest.repository_updateBeatQualityFlags_persistsAndClearsFlags_TST_HRV_048`, `HrvPostWorkoutRecomputerTest.recomputeWorkout_persistsArtifactFlagsIdempotentlyAndResetsAfterCleanBackfill_TST_HRV_048`, `HrvPostWorkoutRecomputerTest.recomputeWorkout_andComputeSessionSdnn_honorClampedArtifactGateThreshold_TST_HRV_048`)*:
     • Verify `updateBeatQualityFlags` updates `(artifact_flag, gap_beats)` transactionally by `(workout_id, beat_index)` without mutating `rr_ms`/`beat_timestamp_ms`.
     • Verify `HrvPostWorkoutRecomputer.recomputeWorkout` persists flags on `275.39 ms`/`779.30 ms`/`5196 ms` outliers, performs `0` DB writes on idempotent re-run, resets stale flags to `(0, 0)` after clean backfill, and honors configurable `artifactGateThresholdPercent` clamped to `[3.0, 5.0]` for DFA $\alpha_1$ and `computeSessionSdnn`.
  3. *180s Causal Filter Context, Drain-to-Null, Signal Quality Scope & Phase-Aligned Reconciliation (`TST-HRV-048.3`, `HRVMetricsDeviceTest.test180sFilterContext_preservesTrailingQuartileAccuracyAnd120sSignalQualityScope_TST_HRV_048`, `HRVMetricsDeviceTest.testEmptyActiveDfaWindowAfterLookaheadTrim_emitsZeroArtifactRateAndNullDfa_TST_HRV_048`, `HrvPostWorkoutRecomputerTest.recomputeWorkout_phaseAlignedReconciliationWithLive180sContext_TST_HRV_048`)*:
     • Verify 180s context supplies full 91-beat trailing quartile windows across rolling 120s ticks without inflating leading-edge artifacts; verify `+150 s` drain clears all 3 sensors to `null`; verify empty `dfaWindowBeats` (all active beats in 5-beat lookahead tail) emits `artifactRate = 0.0`, `dfaAlpha1 = null`; verify `signalQualityResult.beatCount` reflects the 120s `dfaWindowBeats` slice; verify phase-aligned live `[T - 120s, T]` vs recomputed `T - 60s` reconcile tightly on steady-state streams.
  4. *Tier 1 Targeted Regression & Architecture Contracts (`TST-HRV-048.4`)*:
     • Run locked incremental `./gradlew :app:testDebugUnitTest --rerun --tests "*RrArtifactFilterTest" --tests "*HrvGoldenOracleTest" --tests "*HRVMetricsDeviceTest" --tests "*WorkoutRrDatabaseManagerTest" --tests "*WorkoutRrRepositoryTest" --tests "*HrvPostWorkoutRecomputerTest" --tests "*DfaCalculatorTest" --tests "*ArchitectureConformanceContractTest" --tests "*DeadCodeEliminationContractTest" --tests "*SourceTextReadingAuditContractTest"` with hyphenated `TST-HRV-048` code tags for clean-checkout `REQ-PRO-099.3` parity.

---

### TST-HRV-049: **Polar Verity Sense Optical PPI Morning HRV Check, DB v3 Provenance & Baseline Isolation Suite** (`ATT-9177`, refined `ATT-10472`) [Verified]
- **Requirement(s)**: `REQ-HRV-049` (`REQ-HRV-049.1`..`REQ-HRV-049.4`)
- **Component**: `RrBeatEvent.kt`, `HrvSignalQualityAnalyzer.kt`, `HrvSensorModality.kt`, `HrvReadinessEntry.kt`, `HrvReadinessDatabaseManager.kt`, `HrvReadinessCalculator.kt`, `HrvReadinessRepository.kt`, `MorningHrvUiState.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvHeaderComponents.kt`, `MorningHrvOpticalCards.kt`, `HrvReadinessTrendMath.kt`, `HrvReadinessTrendCard.kt`, `res/values*/strings_hrv.xml`, `HrvSignalQualityAnalyzerTest.kt`, `HrvReadinessEntryTest.kt`, `HrvReadinessDatabaseManagerTest.kt`, `DatabaseSchemaRegistryHrvTest.kt`, `HrvReadinessCalculatorTest.kt`, `HrvReadinessRepositoryTest.kt`, `MorningHrvCheckViewModelTest.kt`, `MorningHrvOpticalPpiUiTest.kt`, `MorningHrvCheckScreenTest.kt`, `HrvReadinessTrendMathTest.kt`, `HrvReadinessTrendCardTest.kt`, `ControlTrackingViewModelTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`, `DeadCodeEliminationContractTest.kt`, `SourceTextReadingAuditContractTest.kt`
- **Jira**: `ATT-9177`, `ATT-10472`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `9-locale verified (en, de, es, fr, it, ja, nl, pl, pt)` in `res/values*/strings_hrv.xml` via `TranslationParityTest`
- **Test Description**:
  1. *Optical PPI Contract & Signal Quality Mode (`TST-HRV-049.1`, `HrvSignalQualityAnalyzerTest.testOpticalPpiMode_bypassesSmoothedAndQuantizedFlagsWhileEnforcingArtifactAndBeatGates_TST_HRV_049`)*:
     • Verify `@JvmOverloads` `RrBeatEvent` defaults `isOpticalPpi = false`, 6-arg Java `copy(...)` preserves `isOpticalPpi`, and Java callers (`ANTHeartRateDevice.java`, `DeviceManager.java`) compile unchanged.
     • Verify `HrvSignalQualityAnalyzer.analyze`/`analyzeBeats(..., isOpticalPpi = true)` returns `VALID` on low-variance/integer-ms optical PPI streams (no `QUANTIZED_SYNTHETIC` or `SMOOTHED_STREAM` false positives) while still enforcing `INSUFFICIENT_DATA` (`< 30` beats) and `HIGH_ARTIFACTS` (`> 5.0%`), and preserving existing ECG checks when `isOpticalPpi = false`.
  2. *Non-Sticky Morning HRV Optical UX, Conditional Baseline Guidance, Start-Screen Eligibility, Rule 8.5 PNG & 9-Locale Parity (`TST-HRV-049.2`, `HrvReadinessDatabaseManagerTest.hasEcgMorningHrvHistory_filtersOpticalWellnessAndOvernightRows_TST_HRV_049`, `HrvReadinessRepositoryTest.hasEcgMorningHrvHistory_delegatesOffMainThread_TST_HRV_049`, `MorningHrvCheckViewModelTest.testOpticalPpiNonStickyMode_andIsolatedPersistenceWithoutSmoothedEcgFalsePositive_TST_HRV_049`, `MorningHrvCheckViewModelTest.testHasEcgBaselineHistory_hydratesInitiallyAndRefreshesReactivelyOnMutations_TST_HRV_049`, `MorningHrvCheckViewModelTest.testOpticalPpiHighArtifactSession_triggersHighArtifactWarning_TST_HRV_049`, `MorningHrvOpticalPpiUiTest.testOpticalPpiMorningHrv_showsGuidanceProvenanceAndOpticalArtifactAdvice_TST_HRV_049`, `MorningHrvOpticalPpiUiTest.testOpticalGuidance_hidesSeparateBaselineNoteWhenNoEcgHistoryAndRetainsWhenPresent_TST_HRV_049`, `MorningHrvOpticalPpiUiTest.testActiveSlotOpticalGuidance_conditionsBaselineCopyOnEcgHistoryInEnAndDe_TST_HRV_049`, `MorningHrvOpticalPpiUiTest.testCaptureOpticalPpiMorningHrvLightDarkPng_TST_HRV_049`, `ControlTrackingViewModelTest.isMorningHrvCheckVisible_whenPolarVeritySensePaired_remainsEligibleAndHidesAfterOpticalSave_TST_HRV_049`, `HrvReadinessTrendCardTest.testNineLocaleLocalizationParity_allHrvReadinessTrendStringsPresent`, `TranslationParityTest`)*:
     • Verify `HrvReadinessDatabaseManager.hasEcgMorningHrvHistory()` and `HrvReadinessRepository.hasEcgMorningHrvHistory()` return `false` when DB is empty or contains only `OPTICAL_PPI`, standalone wellness (`rmssd_ms IS NULL`), or `OVERNIGHT_WEARABLE` rows, and return `true` when at least one `ECG` morning HRV row (`rmssd_ms > 0`, `posture != OVERNIGHT_WEARABLE`) exists.
     • Verify `MorningHrvCheckViewModel` toggles `isOpticalPpiSession` non-stickily in `READY`/`STABILIZING`, hydrates `hasEcgBaselineHistory` off Main thread on init, reactively flips `hasEcgBaselineHistory` `false -> true -> false` on `readinessMutationEvents` (ECG insert/delete) while ignoring optical-only/wellness inserts, completes and persists `HrvSensorModality.OPTICAL_PPI` entries without smoothed-ECG alerts, and flags `highArtifactWarning` when optical artifacts exceed `5.0%`.
     • Verify `MorningHrvCheckScreen` behavioral Compose UI renders strictly stillness/snug-contact copy (`morning_hrv_optical_guidance_desc_optical_only` and `morning_hrv_active_slot_optical_body_optical_only`) with zero baseline/ECG mention when `hasEcgBaselineHistory == false`, retains `morning_hrv_optical_guidance_desc` and `morning_hrv_active_slot_optical_body` when `hasEcgBaselineHistory == true`, keeps `morning_hrv_optical_guidance_title`, optical armband artifact advice, and `OpticalPpiProvenanceBadge` unchanged, and captures Rule 8.5 PNGs (`en` + `de` stress locale) with `private fun` `@Preview`s and `0` `src/main` reads.
     • Verify `ControlTrackingViewModel` keeps the Morning HRV Start-screen CTA eligible for a paired Polar Verity Sense (`DeviceType.HRM`) and hides it after an optical morning check is saved; verify `TranslationParityTest` and `HrvReadinessTrendCardTest` pass across all 9 locales including both new `_optical_only` string keys.
  3. *SQLite v2->v3 Migration, `.attbackup` Parity & Per-Modality Primary Isolation (`TST-HRV-049.3`, `HrvReadinessEntryTest.sensorModality_roundTripsSymmetricallyAndDefaultsLegacyCursorToEcg_TST_HRV_049`, `HrvReadinessDatabaseManagerTest.schemaUpgrade_v1ToV3_and_v2ToV3_matchOnCreateV3ExactParity_TST_HRV_049`, `HrvReadinessDatabaseManagerTest.sameDayEcgAndOpticalEntries_maintainIndependentPrimariesAndFilteredWindowQueries_TST_HRV_049`, `DatabaseSchemaRegistryHrvTest.databaseSchemaRegistry_referencesHrvReadinessDbVersionDirectly_Rule62`, `HrvReadinessRepositoryTest.repositoryCalculateReadiness_isolatesOpticalFromEcgCohort_TST_HRV_049`)*:
     • Verify `v1 -> v3`, `v2 -> v3`, and `onCreate (v3)` exact schema parity (`Rule 64`), legacy rows defaulting to `ECG`, symmetric `toContentValues`/`fromCursor`/`fromCursorBatch` (`Rule 20`), and `DatabaseSchemaRegistryHrvTest` (`v3` supported, `v4` rejected for `.attbackup`).
     • Verify same-day `ECG` and `OPTICAL_PPI` entries retain independent `is_primary_for_day = 1` flags, `updateEntry` recomputes the old `(dateIso, posture, sensorModality)` cohort when keys change, and `getPrimaryEntriesInWindow(..., sensorModality)` filters strictly by `AND sensor_modality = ?`.
  4. *ECG vs Optical SWC Baseline Isolation, Trend Card Segmented Selector & Architecture Contracts (`TST-HRV-049.4`, `HrvReadinessCalculatorTest.calculateReadiness_strictlyIsolatesEcgAndOpticalPpiSwcBaselines_TST_HRV_049`, `HrvReadinessTrendMathTest.calculateTrendSeries_isolatesEcgAndOpticalCohortsAndDefaultsOpticalOnlyAthletes_TST_HRV_049`, `MorningHrvOpticalPpiUiTest.testTrendCard_segmentedModalitySelectorSwitchesBetweenEcgAndOpticalCohorts_TST_HRV_049`, `ArchitectureConformanceContractTest`, `DeadCodeEliminationContractTest`, `SourceTextReadingAuditContractTest`)*:
     • Verify `HrvReadinessCalculator` and `HrvReadinessTrendMath` isolate 7d rolling average and 60d SWC corridors by `(posture, sensorModality)`, default optical-only athletes to `OPTICAL_PPI`, and render a `SingleChoiceSegmentedButtonRow` (`icon = {}`) cohort selector + provenance badge in `HrvReadinessTrendCard` without modifying `AthleteProfileScreen.kt` (`1,975/1,975` LoC) while keeping `MorningHrvCheckScreen.kt <= 1,450` LoC and tagging all new tests with hyphenated `TST-HRV-049` comments (`REQ-PRO-099.3`).

---

### TST-HRV-050: **Per-Device HRV Source Selection, Parallel Live Calculation & Rolling SDNN Suite** (`ATT-8990`) [Verified]
- **Requirement(s)**: `REQ-HRV-050` (`REQ-HRV-050.1`..`REQ-HRV-050.4`)
- **Component**: `DeviceType.java`, `MySensorManager.java`, `HrvRollingEngine.kt`, `HrvTelemetryProvider.kt`, `PerDeviceHrvController.kt`, `HRVMetricsDevice.kt`, `BTLEHeartRateDevice.java`, `ANTHeartRateDevice.java`, `PolarOnlineStreamingBridge.kt`, `SensorFieldState.kt`, `TrackingViewModel.kt`, `SensorFieldView.kt`, `EditSensorFieldDialog.kt`, `HrvRampTestViewModel.kt`, `SensorTypeHrvTest.kt`, `MySensorManagerHrvPriorityTest.kt`, `HrvRollingEngineTest.kt`, `HRVMetricsDeviceTest.kt`, `HrvGoldenOracleTest.kt`, `PerDeviceHrvControllerTest.kt`, `BTLEHeartRateDeviceTest.kt`, `ANTHeartRateDeviceTest.kt`, `PolarOnlineStreamingBridgeTest.kt`, `TrackingViewModelHrvTest.kt`, `HrvRampTestViewModelTest.kt`, `ArchitectureConformanceContractTest.kt`, `DeadCodeEliminationContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `SourceTextReadingAuditContractTest.kt`
- **Jira**: `ATT-8990`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no UI strings`
- **Test Description**:
  1. *`DeviceType.HRM` Mapping, `MySensorManager` `HRV_PRIORITY` & `FilterManager` Routing (`TST-HRV-050.1`, `SensorTypeHrvTest.testHrvRmssdProperties`, `SensorTypeHrvTest.testHrvDfaA1Properties`, `SensorTypeHrvTest.testHrvArtifactRateProperties`, `SensorTypeHrvTest.testHrvSdnnProperties`, `MySensorManagerHrvPriorityTest.testHrvPriorityArray_prefersHrvMetricsOverHrmForAllFourHrvTypes_TST_HRV_050_1`, `MySensorManagerHrvPriorityTest.testBestSensorResolution_remainsOnHrvMetricsEvenWhenHrmRegistersFirst_TST_HRV_050_1`, `MySensorManagerPriorityTest`, `FilterManagerRebindTest`)*:
     • Verify `DeviceType.getDeviceTypeList()` maps `HRV_RMSSD`, `HRV_DFA_A1`, `HRV_ARTIFACT_RATE`, and `HRV_SDNN` to `DeviceType.HRM` while retaining `DeviceType.HRV_METRICS` enum constant for global `HRVMetricsDevice`.
     • Verify `MySensorManager` `HRV_PRIORITY = { HRV_METRICS, HRM }` keeps `"Bester Sensor"` (`deviceName == null`) bound to global arbitrated `HRVMetricsDevice` even when `HRM` devices register HRV sensors first; verify `FilterManager.resolveSensor()` routes pinned `deviceName` to the named HRM device and `null` to `HRVMetricsDevice`.
  2. *Shared `HrvRollingEngine`, Live Rolling `HRV_SDNN` & NeuroKit2 Golden Parity (`TST-HRV-050.2`, `HrvRollingEngineTest.testRollingSdnn_computesUnbiasedSampleStdDevOver120sWindow_TST_HRV_050_2`, `HrvRollingEngineTest.testRollingSdnn_suppressedBelowMinBeatsAndAboveArtifactGateAndOnDrain_TST_HRV_050_2`, `HrvRollingEngineTest.testEmptyLookaheadTrimmedActiveWindow_emitsZeroArtifactRateAndNullSdnn_TST_HRV_050_2`, `HRVMetricsDeviceTest.testLiveRollingSdnnAndTelemetryProviderExposure_TST_HRV_050_2`, `HrvGoldenOracleTest`)*:
     • Verify `HrvRollingEngine` and `HRVMetricsDevice.getHrvSdnnSensor()` compute unbiased $N-1$ rolling `HRV_SDNN` over active 120s non-artifact NN intervals (`>= 10` valid beats), suppress `HRV_SDNN` to `null` when artifact rate exceeds configured `[3.0, 5.0]%` gate or `< 10` valid beats or `+150 s` drained, expose `latestArtifactRatePercent` and `signalQualityResult` via `HrvTelemetryProvider`, and keep `HrvGoldenOracleTest` bit-identical.
  3. *Lazy Per-Device HRV Lifecycle, Disconnect Stale-Value Guard & Parallel HRMs (`TST-HRV-050.3`, `PerDeviceHrvControllerTest.testLazySingleBatchRegistration_andDisconnectNullWhileActivatedGuard_TST_HRV_050_3`, `PerDeviceHrvControllerTest.testOnAccumulatorsReset_pushesNullKeepsSensorsRegisteredAndPausesScheduler_TST_HRV_050_3`, `PerDeviceHrvControllerTest.testConcurrentBeatsCalculateAndReset_remainsThreadSafeWithoutExceptions_TST_HRV_050_3`, `PerDeviceHrvControllerTest.testRacingOnRrBeatVsShutDown_leavesZeroOrphanedSensors_TST_HRV_050_3`, `PerDeviceHrvControllerTest.testRacingOnDisconnectVsReconnectOnRrBeat_neverClobbersReconnectSensors_TST_HRV_050_3`, `PerDeviceHrvControllerTest.testDelayedOnAccumulatorsReset_afterFreshPostResetBeatsDoesNotOverwriteValidMetricsWithNull_TST_HRV_050_3`, `PerDeviceHrvControllerTest.testRacingColdStartOnRrBeatVsOnAccumulatorsReset_neverWedgesSensorsUnregistered_TST_HRV_050_3`, `BTLEHeartRateDeviceTest.testPerDeviceHrv_parallelBtleDevicesComputeDistinctValuesAndClearOnDisconnectAndReset_TST_HRV_050_3`, `ANTHeartRateDeviceTest.testPerDeviceHrv_antHeartRateRegistersLazilyCalculatesAndClearsOnDisconnectAndReset_TST_HRV_050_3`, `PolarOnlineStreamingBridgeTest.testPerDeviceHrv_polarBridgeRegistersLazilyCalculatesAndClearsOnDisconnectAndReset_TST_HRV_050_3`)*:
     • Verify Rule 52 lazy single-batch registration of all 4 HRV `MySensor`s on first RR beat across `BTLEHeartRateDevice`, `ANTHeartRateDevice`, and `PolarOnlineStreamingBridge` (single `SENSORS_CHANGED` broadcast, zero sensors/scheduler before first RR beat).
     • Verify two concurrent HRMs produce independent live `HRV_DFA_A1`, `HRV_RMSSD`, `HRV_ARTIFACT_RATE`, and `HRV_SDNN` values; verify `unregisterSensors()`, `onAccumulatorsReset()`, and `shutDown()` push `newValue(null)` while still activated before deactivation/unregistration, cancel the scheduler cleanly, re-arm on reconnect, unify all lifecycle mutations (`onRrBeat` cold-start/reconnect, `onAccumulatorsReset`, `onDisconnect`, `shutDown`) under `publishLock -> lock` with defense-in-depth rollback (zero orphaned sensors, zero reconnect clobber, zero permanent-wedge trap), prevent delayed accumulator resets from overwriting fresh post-reset metrics, and remain thread-safe across concurrent beat/calculate/reset calls.
  4. *Per-Device Cockpit Isolation, `HRV_SDNN` Disclaimer, Ramp-Test Guard & Architecture Contracts (`TST-HRV-050.4`, `TrackingViewModelHrvTest.testSideBySidePinnedHrvTiles_isolateSignalQualityZoneColorAndArtifactGatingWithoutCoLocatedArtifactTile_TST_HRV_050_4`, `HrvRampTestViewModelTest.testRampTestIgnoresPinnedPerDeviceHrvTelemetry_TST_HRV_050_4`, `ArchitectureConformanceContractTest`, `DeadCodeEliminationContractTest`, `InterfaceSignatureDriftContractTest`, `SourceTextReadingAuditContractTest`)*:
     • Verify side-by-side pinned `HRV_DFA_A1` tiles isolate `hrvSignalQualityStatus`, zone suppression, and `isArtifactGated` per `sourceDeviceName` (including without a co-located `HRV_ARTIFACT_RATE` tile via `HrvDeviceLookup`); verify `EditSensorFieldDialog` resolves per-device `signalQualityStatus` and includes `HRV_SDNN` alongside `SensorFieldView` in `isHrvMetric`; verify `HrvRampTestViewModel` ignores `deviceName != null`; verify `0` LoC added to `DeviceManager.java` (`1,707/1,708`), `TrackerService.java` (`3,538/3,559`), and `DevicesDatabaseManager.java` (`1,669/1,671`) and hyphenated `TST-HRV-050` tags (`REQ-PRO-099.3`).
- **Verification Evidence**: Gate 4 Bounce 2 (`ATT-9263`) verified SHA `0f641afc` (`Rule 7.5`, `0` `app/` code drift) — `:app:compileDebugKotlin` & `:app:compileDebugUnitTestKotlin` `0` warnings + `141/141 PASS` (`0` failed, `0` skipped) across all 17 suites (`PerDeviceHrvControllerTest` `7/7` including `testRacingOnRrBeatVsShutDown_leavesZeroOrphanedSensors_TST_HRV_050_3`, `testRacingOnDisconnectVsReconnectOnRrBeat_neverClobbersReconnectSensors_TST_HRV_050_3`, `testDelayedOnAccumulatorsReset_afterFreshPostResetBeatsDoesNotOverwriteValidMetricsWithNull_TST_HRV_050_3`, `testRacingColdStartOnRrBeatVsOnAccumulatorsReset_neverWedgesSensorsUnregistered_TST_HRV_050_3`); `4/4` Python safety linters PASS; clean-checkout `verify_requirement_governance.py` EXIT `0`.

---

### TST-HRV-051: **Polar Verity Sense Optical PPI Streaming, Hardware Gating & Workout DFA alpha 1 Isolation Suite** (`ATT-9176`) [Verified]
- **Requirement(s)**: `REQ-HRV-051` (`REQ-HRV-051.1`..`REQ-HRV-051.4`)
- **Component**: `PolarPpiStreamProcessor.kt`, `PolarOnlineStreamingBridge.kt`, `HrvRollingEngine.kt`, `HRVMetricsDevice.kt`, `PerDeviceHrvController.kt`, `TrackerService.java`, `PolarPpiStreamProcessorTest.kt`, `PolarOnlineStreamingBridgeTest.kt`, `HrvRollingEngineTest.kt`, `HRVMetricsDeviceTest.kt`, `PerDeviceHrvControllerTest.kt`, `HrvGoldenOracleTest.kt`, `HrvSignalQualityAnalyzerTest.kt`, `RrArtifactFilterTest.kt`, `TrackerServiceRrOpticalIsolationTest.kt`, `TrackerServiceRrFlushTest.kt`, `ArchitectureConformanceContractTest.kt`, `SystemLiveTrackingRequirementsContractTest.kt`, `DeadCodeEliminationContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `SourceTextReadingAuditContractTest.kt`
- **Jira**: `ATT-9176`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no UI strings`
- **Test Description**:
  1. *Pure-JVM Optical PPI Filtering, Hardware Artifact Stamping & Reset (`TST-HRV-051.1`, `PolarPpiStreamProcessorTest.testValidSamples_reconstructMonotonicTimestampsTaggedOpticalPpi_TST_HRV_051_1`, `PolarPpiStreamProcessorTest.testNonPositivePpiDropped_andHardwareArtifactsStampedGapPreservingTimeline_TST_HRV_051_1`, `PolarPpiStreamProcessorTest.testCleanReferenceRrNotMutatedByHardwareArtifact_andGapBeatsAccurateForSubsequentOutOfRange_TST_HRV_051_1`, `PolarPpiStreamProcessorTest.testHardwareArtifactsSurviveRrArtifactFilterAndNeverEnterCleanRmssdPairs_TST_HRV_051_1`)*:
     • Verify valid `PolarPpiSample` batches (`ppi > 0`, `!blockerBit`, skin contact OK or unsupported) reconstruct monotonic UTC timestamps with `isOpticalPpi = true` and `ARTIFACT_NORMAL`.
     • Verify `ppi <= 0` samples are dropped completely; verify `blockerBit == true` and `(skinContactSupported && !skinContactStatus)` samples preserve monotonic timeline spacing, are stamped `RrBeatEvent.ARTIFACT_GAP` (`gapBeats = 0` when physiological, `isOpticalPpi = true`), never mutate `lastNormalRrMs`, preserve clean-reference `physGap` for `i > 0` out-of-range beats, survive `RrArtifactFilter.filterLiveCausal` & `filterBidirectionalBeats` as artifacts, and never enter clean `rMSSD` beat pairs.
     • Verify `PolarPpiStreamProcessor.reset()` clears monotonic timestamp, reference RR, and packet counter state.
  2. *Decoupled Verity Sense PPI Lifecycle, H10 Guard, Atomic Re-Entrancy & `mRrIntervalSensor` Precision (`TST-HRV-051.2`, `PolarOnlineStreamingBridgeTest.testVeritySensePpiStreaming_decoupledLifecycleAtomicReentrancyAndTeardown_TST_HRV_051_2`, `PolarOnlineStreamingBridgeTest.testPolarH10_neverProbesStartsOrStopsOpticalPpiStreaming_TST_HRV_051_2`, `PolarOnlineStreamingBridgeTest.testVeritySensePpi_lateDisIdentificationAndExceptionIsolation_TST_HRV_051_2`, `PolarOnlineStreamingBridgeTest.testVeritySensePpi_syncAlreadyOpenSessionLaunchesPpiIndependently_TST_HRV_051_2`)*:
     • Verify Verity Sense probes `getAvailableOnlineStreamDataTypes` and launches `startPpiStreaming` independently of `accJob`/`gyroJob` across all 3 readiness hooks (`bleSdkFeatureReady(FEATURE_POLAR_ONLINE_STREAMING)`, `syncAlreadyOpenSessionIfReady()`, and late DIS/`FEATURE_POLAR_OFFLINE_RECORDING` identification).
     • Verify Polar H10 (`isVeritySense == false`) NEVER probes or calls `startPpiStreaming` or `stopStreaming(PmdMeasurementType.PPI)`.
     • Verify rapid duplicate readiness callbacks trigger strictly one `startPpiStreaming` subscription via atomic `isPpiStreamingActive.compareAndSet(false, true)` + `CoroutineStart.LAZY` + job-identity `finally` cleanup (zero PMD `ERROR_ALREADY_IN_STATE` races, full non-cancellation exception isolation).
     • Verify `ARTIFACT_GAP` optical PPI samples dispatch to `perDeviceHrvController` and `RrBeatListener`s WITHOUT updating `mRrIntervalSensor`; verify `deviceDisconnected`, `blePowerStateChanged(false)`, `onAccumulatorsReset()`, and `shutDown()` cancel `ppiJob`, reset `PolarPpiStreamProcessor`, and invoke `stopStreaming(streamId, PmdMeasurementType.PPI)` on `shutDown()` without disrupting `HR`/`ACC`/`GYRO`.
  3. *Dual Live Workout `DFA alpha-1` Isolation & Optical Signal Quality Mode (`TST-HRV-051.3`, `HrvRollingEngineTest.testOpticalPpiSuppressesDfaAlpha1_preservesRmssdSdnnOpticalQuality_andRecoversNonStickilyOnEcg_TST_HRV_051_3`, `HRVMetricsDeviceTest.testOpticalPpiSuppressesLiveDfaAlpha1AndResumesOnEcg_TST_HRV_051_3`, `PerDeviceHrvControllerTest.testPerDeviceOpticalPpiSuppressesDfaAlpha1WhileComputingRmssdAndSdnn_TST_HRV_051_3`, `HrvGoldenOracleTest`, `HrvSignalQualityAnalyzerTest`, `RrArtifactFilterTest`)*:
     • Verify `isOpticalPpi = true` beats suppress `HRV_DFA_A1` to `null` in `HrvRollingEngine`, global `HRVMetricsDevice`, and pinned `PerDeviceHrvController` while `HRV_RMSSD`, `HRV_SDNN`, `HRV_ARTIFACT_RATE`, and optical `HrvSignalQualityAnalyzer` status continue evaluating accurately.
     • Verify non-sticky recovery: when ECG beats (`isOpticalPpi = false`) replace the active `120 s` window (or after `resetSession()`), `HRV_DFA_A1` resumes computing and emitting normal values; verify `HrvGoldenOracleTest` remains bit-identical.
  4. *`WorkoutRr.db` Isolation & Architecture/System Governance Contracts (`TST-HRV-051.4`, `TrackerServiceRrOpticalIsolationTest.testOpticalPpiBeatsExcludedFromWorkoutRrQueue_whileEcgBeatsPersistNormally_TST_HRV_051_4`, `TrackerServiceRrFlushTest`, `ArchitectureConformanceContractTest`, `SystemLiveTrackingRequirementsContractTest`, `DeadCodeEliminationContractTest`, `InterfaceSignatureDriftContractTest`, `SourceTextReadingAuditContractTest`)*:
     • Verify `TrackerService.mRrBeatListener` drops `isOpticalPpi == true` beats during `AutoPauseState.TRACKING` (`mWorkoutID > 0`) while queuing ECG beats (`isOpticalPpi == false`) normally into `WorkoutRr.db`.
     • Verify all architecture LoC caps (`DeviceManager.java` `1,707/1,708`, `DevicesDatabaseManager.java` `1,669/1,671`, `TrackerService.java` `3,538/3,559`, `PolarOnlineStreamingBridge.kt` `1,301/1,500`), `SystemLiveTrackingRequirementsContractTest`, dead-code/signature/source-read contracts, and hyphenated `TST-HRV-051` tags (`REQ-PRO-099.3`).
- **Verification Evidence**: Gate 4 (`ATT-9277`) independently verified SHA `13416d59` (`Rule 7.5`, `0` `app/` code drift) — `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin`, and `:app:assembleDebug` PASS with `0` new Kotlin compiler warnings + `121/121 PASS` (`0` failed, `0` errors, `0` skipped) across all 15 suites; `4/4` Python safety linters PASS (`check_secrets_hygiene.py`, `lint_cursor_safety.py`, `lint_lifecycle_safety.py`, `lint_safe_enum.py`); clean-checkout `verify_requirement_governance.py` EXIT `0`.

---

### TST-PER-054: **Authoritative Period Primary Region Selection, Sport-Aware Preview Curation & Bounded Caching Verification** (`ATT-8664`) [Verified]
- **Requirement(s)**: `REQ-PER-046`
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodPrimaryRegionSelectionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepositoryMemoryTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepositorySyncTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodCardMapStateTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsViewModelTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/SpatialRegionEngineTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodSummaryCardUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodVertexBudgetTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodMapVisualsTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodMapAdaptiveLayeringTest.kt`
- **Jira**: `ATT-8664`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Localization Parity**: `N/A - no UI strings`
- **Test Description**:
  1. *Authoritative Primary-Region Ranking & Extrema Outlier Immunity (`TST-PER-054.1`, `PeriodPrimaryRegionSelectionTest#testMultiRegionExtremaOutliers_selectsTrueHomePrimaryRegionWithTrueCount_tstPer054_1`)*:
     • Enrich a multi-region period (`159` home workouts + `2` outlier vacation workouts defining `northId`/`westId`), pass through `PeriodsViewModel.filterPeriodSummary(..., {BIKE, RUN})` and `PeriodMapUtils.prepareCardMapPreviewSync()`, and assert home region is selected as Primary (`regionCount == 2`, `primaryRegionPathsCount == 159`, `activeRegionId == "region_0"`, `polylines.size == 8` all in home region), matching `SpatialRegionEngine.detectRegions()` 1:1.
  2. *Sport-Toggle Re-Ranking, Timestamp Ordering & Indoor Isolation (`TST-PER-054.2`, `PeriodPrimaryRegionSelectionTest#testSportToggleRerankingAndIndoorIsolation_updatesPrimaryRegionAndPolylines_tstPer054_2`, `PeriodsViewModelTest.kt`)*:
     • Verify toggling `{BIKE, RUN}` -> `{BIKE}` -> `{RUN}` -> `{UNKNOWN}` re-ranks surviving regions (`filteredCount > 0`), merges up to `8` newest genuine matching-sport polylines (`startTimeS DESC`), returns `emptyList()` for 100%-indoor sports without leaking tracks, and preserves `workoutIdToAllPolylinesMap == emptyMap()`.
  3. *Cache Key Invalidation & Geocoding Center Parity (`TST-PER-054.3`, `PeriodPrimaryRegionSelectionTest#testCacheInvalidationOnRegionCountChangeAndCenterGeocodingParity_tstPer054_3`, `PeriodCardMapStateTest.kt`, `PeriodSummaryCardUiTest.kt`)*:
     • Verify distinct LRU cache entries when `primaryRegionWorkoutCount` or `detectedRegionCount` changes under identical preview polylines, and verify both `prepareCardMapPreviewSync()` and `prepareCardMapPreview()` geocode using `primaryRegionSummary.center`.
  4. *`REQ-PER-039` Memory Bounds, Legacy Fallback & Governance Contracts (`TST-PER-054.4`, `PeriodPrimaryRegionSelectionTest#testHighVolume520Workouts_preservesReqPer039MemoryBoundsAndLegacyFallback_tstPer054_4`, `PeriodsRepositoryMemoryTest.kt`, `SpatialRegionEngineTest.kt`, Contracts)*:
     • Verify 520-workout multi-region enrichment preserves `workoutIdToPathMap == emptyMap()`, `workoutIdToAllPolylinesMap == emptyMap()`, `workoutIdToPolylineMap.size <= 5`, `polylines.size <= 8`, legacy synthetic `PeriodSummary` fallback, and all architecture/dead-code/source-read contracts (`0` monolith edits, `0` new `src/main` reads).
- **Verification Evidence**: Gate 4 (`ATT-9311`) independently verified SHA `a68fb43a` (`Rule 7.5`, `0` `app/` code drift) — `:app:compileDebugKotlin`, `:app:compileDebugUnitTestKotlin`, and `:app:assembleDebug` PASS with `0` new Kotlin compiler warnings + `99/99 PASS` (`0` failed, `0` errors, `0` skipped) across all 13 suites (`PeriodPrimaryRegionSelectionTest` `4/4`, `PeriodsRepositoryMemoryTest` `6/6`, `PeriodsRepositorySyncTest` `8/8`, `PeriodCardMapStateTest` `11/11`, `PeriodsViewModelTest` `16/16`, `SpatialRegionEngineTest` `8/8`, `PeriodSummaryCardUiTest` `1/1`, `PeriodVertexBudgetTest` `6/6`, `PeriodMapVisualsTest` `7/7`, `PeriodMapAdaptiveLayeringTest` `9/9`, `ArchitectureConformanceContractTest` `11/11`, `DeadCodeEliminationContractTest` `6/6`, `SourceTextReadingAuditContractTest` `6/6`); `4/4` Python safety linters PASS (`check_secrets_hygiene.py`, `lint_cursor_safety.py`, `lint_lifecycle_safety.py`, `lint_safe_enum.py`); clean-checkout `verify_requirement_governance.py` EXIT `0`.

---

### TST-PER-055: **Live Active Workout Card StateFlow, Card-Scoped Recomposition & 3,600-Tick Zero-OOM Verification** (`ATT-9069`) [Verified]
- **Requirement(s)**: `REQ-PER-047`
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/tracker/LiveWorkoutCardStateStoreTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/tracker/LiveWorkoutBroadcastTrackerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutSummaryLiveUpdateUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutSummaryCompactMenuTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutSummarySectionsTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutSummaryClickContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutMarkFinishedTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-9069`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no new UI strings`
- **Test Description**:
  1. *O(1) StateStore Lifecycle, Overlay & Card-Scoped Compose Collection (`TST-PER-055.1`, `LiveWorkoutCardStateStoreTest#activeTicksPausedTicksLapsAndClear_lifecycleIsDeterministic_TST_PER_055_1`, `LiveWorkoutCardStateStoreTest#onLiveSamplePersisted_extractsCanonicalAndNamedSensorSamples_TST_PER_055_1`, `LiveWorkoutCardStateStoreTest#onLiveSamplePersisted_ignoresSiblingDerivedColumnsOnSensorDropout_TST_PER_055_1`, `LiveWorkoutCardStateStoreTest#applyLiveSnapshot_guardsFinishedAndMismatchedCardsAndPreservesVerticalOscillation_TST_PER_055_1`, `WorkoutSummaryLiveUpdateUiTest#workoutSummaryFullCard_updatesLiveMetricsAndFinishedCardNeverSubscribes_TST_PER_055_1`, `WorkoutSummaryLiveUpdateUiTest#workoutSummaryCompact_updatesActiveCardOnlyAndNeverSubscribesFinished_TST_PER_055_1`)*:
     • Verify 1-Hz active ticks, authoritative extrema average resync, pause ticks updating total time without advancing active time, lap deduplication, post-`clear()` drain suppression, canonical/named/provider-suffixed sensor extraction with sibling derived column (`POWER_PEAK_5S`/`POWER_TO_WEIGHT`/`POWER_5S`) dropout immunity, finished/mismatched card reference identity, and `0` `subscriptionCount` on finished `WorkoutSummary`/`WorkoutSummaryCompact` cards.
  2. *3,600-Tick Zero-OOM Stress Invariant (`TST-PER-055.2`, `LiveWorkoutCardStateStoreTest#stressTest_3600TicksWith2200HistoricalWorkouts_zeroAllWorkoutsAndDownstreamChurn_TST_PER_055_2`)*:
     • Simulate 3,600 1-Hz ticks (active + paused + 3 live laps) alongside 2,200 historical workouts in `_allWorkouts` with attached downstream observers (`PeriodsRepository`, `AthleteProfileViewModel`, `KnownLocationsViewModel`), asserting `0` `_allWorkouts` emissions, `0` steady-state 1-Hz broadcasts (only start + pause/resume edges = 3 total), `0` downstream recalculations, exact final snapshot values, and `null` reset on `reset()`.
  3. *Light & Dark/AMOLED Visual Verification (`TST-PER-055.3`, `WorkoutSummaryLiveUpdateUiTest#renderLiveActiveWorkoutCard_lightAndDarkVisualShowcase_TST_PER_055_3`)*:
     • Capture and inspect `docs/engineering/test_evidence/tickets/ATT-9069/screenshots/att9069_live_active_workout_card_light_dark.png` showing active live-updating `WorkoutSummary` and `WorkoutSummaryCompact` cards alongside a finished card in Light and Dark/AMOLED themes.
- **Verification Evidence**: `44/44` PASS (`0` failed, `0` errors, `0` skipped) across all 8 suites (`LiveWorkoutCardStateStoreTest` `5/5`, `LiveWorkoutBroadcastTrackerTest` `3/3`, `WorkoutSummaryLiveUpdateUiTest` `3/3`, `WorkoutSummaryCompactMenuTest` `4/4`, `WorkoutSummarySectionsTest` `8/8`, `WorkoutSummaryClickContractTest` `3/3`, `WorkoutMarkFinishedTest` `7/7`, `ArchitectureConformanceContractTest` `11/11`) with `0` new Kotlin compiler warnings, `0` edits to `TrackerService.java`, and `Rule 8.5` Light/Dark PNG visually verified.

---

### TST-PER-056: **Reactive In-Memory Period Projection, Crop/Edit Instant Consistency & PeriodSummaries.db Decommissioning** (`ATT-8131`) [Verified]
- **Requirement(s)**: `REQ-PER-056`
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodReactiveProjectionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepositorySyncTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsRepositoryMemoryTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/periodlist/PeriodsAggregationDstTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/migration/DatabaseSchemaRegistryParityContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/migration/TcxImportPeriodAndClusterIntegrationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-8131`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no new UI strings`
- **Test Description**:
  1. *`PeriodSummaries.db` Decommissioning & Contract Ratchets (`TST-PER-056.1`, `PeriodReactiveProjectionTest#testPeriodSummariesDatabaseManagerExcised_andRegistryExcludesIt_TST_PER_056_1`, `PeriodsRepositorySyncTest#testPeriodsRepository_hasZeroReceiverOrDatabaseManagerFields`, `DatabaseSchemaRegistryParityContractTest#testAllProductionSqliteOpenHelpers_registeredWithExactVersionInDatabaseSchemaRegistry_TST_MIG_057_1`, `ArchitectureConformanceContractTest#testBaseline_containsExpectedCount`)*:
     • Verify `PeriodSummariesDatabaseManager` is absent from runtime classpath (`ClassNotFoundException`), `DatabaseSchemaRegistry` excludes `"PeriodSummaries.db"` with `>= 20` production `SQLiteOpenHelper` subclasses, `PeriodsRepository` declares zero DB/mapper/receiver fields, and `ArchitectureConformanceContractTest` ratchets `BASELINE_ALLOWED_UI_DB_CALLERS` to `20`.
  2. *In-Memory Projection Parity, Empty Periods & Performance (`TST-PER-056.2`, `PeriodReactiveProjectionTest#testReactiveProjection_multiSportMultiYearDstLocaleEmptyGapsAndRange_TST_PER_056_2`, `PeriodReactiveProjectionTest#testReactiveProjection_5000WorkoutsCompletesQuicklyInMemory_TST_PER_056_2`)*:
     • Verify reactive projection of multi-sport/multi-year workouts across DST boundaries on `Dispatchers.Default` produces exact `[DAY, WEEK, MONTH, YEAR]` `sortKey DESC` summaries, `sportStats`/`DetailedStats`/`LongestWorkout`, primary region & `<= 8` `polylines`, `<= 5` spatial anchors, empty `workoutIdToPathMap`/`workoutIdToAllPolylinesMap`, `yearlySportContributions`/`dailySportContributions`, `PeriodBarGraph.interpolateTimelineGaps` empty rest-bucket parity, `migrationStatus == null`, `getWorkoutsForRange` parity, and fast 5,000-workout projection.
  3. *Instant Crop/Edit Consistency & Zero-Rebuild Live Guards (`TST-PER-056.3`, `PeriodReactiveProjectionTest#testReactiveProjection_cropEditSportChangeDeleteAndNonPeriodDedup_TST_PER_056_3`, `PeriodsRepositorySyncTest#testPeriodsRepository_unfinishedLiveWorkout3600Ticks_triggersZeroRebuilds_TST_STB_020_2_and_4`, `TcxImportPeriodAndClusterIntegrationTest#testTST_MIG_023_reactivePeriodProjection_syncsImportedWorkoutsAutomatically`)*:
     • Emit workout crop (unchanged workout count, modified distance/duration/ascent/polyline), sport-type change, and deletion on `WorkoutRepository.allWorkouts`, asserting immediate exact Day/Week/Month/Year sum updates; emit non-period edits (`workoutName`, `description`, `clusterId`) and `3,600` 1-Hz unfinished ticks, asserting `0` recomputations followed by immediate inclusion when `finished` flips `true`.
  4. *One-Time Obsolete Disk Cleanup & Legacy `.attbackup` Restore Compatibility (`TST-PER-056.4`, `PeriodReactiveProjectionTest#testObsoletePeriodSummariesDiskCleanup_deletesAllVariantsOnceEvenWithLegacyPref_TST_PER_056_4`, `PeriodReactiveProjectionTest#testObsoletePeriodSummariesDiskCleanup_doesNotSetPrefFlagWhenDeleteFails_TST_PER_056_4`, `PeriodReactiveProjectionTest#testLegacyAttBackupContainingPeriodSummariesDb_validatesRestoresAndPurges_TST_PER_056_4`)*:
     • Seed `PeriodSummaries.db`, `-wal`, `-shm`, `-journal`, and `PeriodSummaries_v25.db` with legacy `legacy_period_dbs_cleaned = true`; verify one-time cleanup deletes all `PeriodSummaries*` files while preserving unrelated DBs and sets `period_summaries_db_decommissioned_cleaned = true`, and verify failed deletions do NOT persist the flag so subsequent retries succeed; validate and restore an older `.attbackup` archive containing `PeriodSummaries.db` (v27) via `MigrationEngine.performFullRestore` (with `appRestarter` stubbed cleanly in test isolation) without schema errors and confirm restored `PeriodSummaries*` files are purged post-swap.
- **Verification Evidence**: `612/612` PASS (`0` failed, `0` errors, `0` skipped) across `123` JUnit XML suites (including standalone `PeriodReactiveProjectionTest` `7/7` PASS, `0` skipped) + `:app:assembleDebug` + `:app:compileDebugAndroidTestKotlin` (`0` new warnings); live `emulator-5554` (`Pixel_8_Android_15`) Periods screen verification (`0` crashes, `0` `PeriodSummaries*` files in `databases/`, `att8131_periods_screen.png` & `att8131_periods_months_tab.png` inspected via `read_file`); SHA-256 evidence bundle at `docs/engineering/test_evidence/tickets/ATT-8131/`.

### TST-PER-057: **WorkoutClusterRepository Init Lightweight Load vs refreshClusters Concurrency & Progress Determinism** [Verified]
- **Requirement(s)**: `REQ-PER-057`
- **Component**: `WorkoutClusterRepository.kt`, `WorkoutClusterPreviewPersistenceTest.kt`, `WorkoutClusterRepositoryTest.kt`
- **Jira**: ``ATT-9580``
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - no new UI strings`
- **Test Description**: Deterministically verify cold preview-enrichment progress gating, stale lightweight non-clobbering, exception/cancellation cleanup, and zero-flakiness `TST-PERF-010` execution across 4 sub-suites:
  1. *Cold Enrichment Progress After Completed Lightweight Init & Warm Restart Silence (`TST-PER-057.1`, `WorkoutClusterPreviewPersistenceTest#refreshClusters_persistsEnrichedPreviewsToSqlite_andReloadsSilentlyAfterRestart_TST_PERF_010`, `WorkoutClusterRepositoryTest#testRefreshClusters_initialEnrichmentEmitsProgress_thenSilentOnRevisit_TST_PERF_003_009`)*:
     • Seed Robolectric SQLite with an un-enriched cluster (`previewPaths = emptyList()`, `hitCount = 1`) and workout polyline. Inject `ioDispatcher = Dispatchers.Unconfined` and collect `migrationStatus` on `Dispatchers.Unconfined`; verify `init`'s `loadAllClustersLightweight()` has ALREADY hydrated `_allClusters.value` with empty `previewPaths` prior to `refreshClusters()`, then execute `refreshClusters()` and assert non-null `MigrationStatus` updates emit deterministically (via `yield()`), `previewPaths` persist to SQLite, and `migrationStatus` clears to `null`. Reset singletons for simulated restart (`TST-PERF-010`) and assert warm `refreshClusters()` emits zero non-null `MigrationStatus` updates.
  2. *Version-Guarded Non-Clobber, Stale SQLite Writeback Guard & Bounded Empty-Cache Retry (`TST-PER-057.2`, `WorkoutClusterRepositoryTest#testLoadAllClustersLightweight_staleReadAbortsWritebackAndDoesNotClobberRefresh_TST_PER_057_2`, `WorkoutClusterRepositoryTest#testLoadAllClustersLightweight_respectsDeletionSyncAndRetriesOnceWhenEmpty_TST_PER_057_2`)*:
     • Interleave `loadAllClustersLightweight()` reading stale un-enriched/untrimmed or pre-deletion rows while `refreshClusters()` (and `ATT-9607`'s `syncClusterAfterWorkoutDeletion()`) commits fresher state; verify `loadAllClustersLightweight()` aborts stale SQLite writebacks (`clusterDb.updateCluster` not called with stale rows) and discards stale `_allClusters`/`_clusterStats` writes. Also verify that when `clusterStateVersion` advances while `_allClusters` is empty (`!hasCompletedFullRefresh`), `loadAllClustersLightweight()` performs 1 bounded retry and hydrates fresh rows instead of returning `emptyList()`.
  3. *Indoor Un-Enrichable Revisit Silence & Failure/Cancellation `finally` Progress Cleanup (`TST-PER-057.3`, `WorkoutClusterRepositoryTest#testRefreshClusters_indoorUnenrichableClusterSilentOnRevisit_TST_PER_057_3`, `WorkoutClusterRepositoryTest#testRefreshClusters_exceptionAndCancellationClearMigrationStatusAndPreserveRetryProgress_TST_PER_057_3`)*:
     • Verify an un-enrichable indoor cluster (`hitCount > 0`, no polylines) emits progress on 1st `refreshClusters()` and remains strictly silent (`0` non-null emissions) on 2nd same-session `refreshClusters()`; inject an exception during Phase 1 and coroutine cancellation at a `yield()` checkpoint when `showProgress == true`, asserting `finally` resets `migrationStatus` to `null` while leaving `hasCompletedFullRefresh == false` so retry emits progress.
  4. *Multi-Run Real-`Dispatchers.IO` State-Invariant Stress & Adjacent Regression Suite (`TST-PER-057.4`, `WorkoutClusterPreviewPersistenceTest#refreshClusters_realIoStress_enrichesWithoutStaleOverwrite_andRestartsSilently_TST_PER_057_4`, `WorkoutDeletionCascadeIntegrationTest`, `WorkoutClusterDeleteTest`, `WorkoutClustersViewModelTest`, `ArchitectureConformanceContractTest`, `SourceTextReadingAuditContractTest`, `RepositoryEngineCleanlinessContractTest#testTST_DAT_038_1_repositoryReflection_zeroPublicDatabaseBackdoors`)*:
     • Execute 8 back-to-back real-`Dispatchers.IO` cold/warm persistence runs asserting deterministic state/persistence invariants (`previewPaths` enriched, persisted in SQLite, and published in `_allClusters.value` without stale overwrite; `migrationStatus.value == null` on exit; warm restart strictly silent) alongside `TST-PERF-003`/`007`/`009`/`010`, `ATT-9607` deletion cascade, and architecture contracts.
- **Verification Evidence**: `62/62` PASS (`0` fail, `0` err, `0` skip, `0` new compiler warnings) across 8 Tier-1 targeted & contract suites (`WorkoutClusterPreviewPersistenceTest` `2/2`, `WorkoutClusterRepositoryTest` `14/14`, `WorkoutDeletionCascadeIntegrationTest` `6/6`, `WorkoutClusterDeleteTest` `2/2`, `WorkoutClustersViewModelTest` `20/20`, `ArchitectureConformanceContractTest` `11/11`, `SourceTextReadingAuditContractTest` `6/6`, `RepositoryEngineCleanlinessContractTest#testTST_DAT_038_1` `1/1`); `3/3` static safety linters PASS; live `emulator-5554` (`Pixel_8_Android_15`) install & cold start (`0` crashes, `ATT-9580_emulator_smoke.png` inspected via `read_file`); SHA-256 evidence bundle at `docs/engineering/test_evidence/tickets/ATT-9580/`.

---

### TST-HRV-052: **Morning HRV Check 3-State HR/RR-PPI Readiness Gate, One-Shot Auto-Start, Live Dropout Guidance & Standalone Wellness Verification** (`ATT-9323`, refined `ATT-9738`, `ATT-10096`) [Verified]
- **Requirement(s)**: `REQ-HRV-052` (`REQ-HRV-052.1`..`REQ-HRV-052.5`)
- **Component**: `MorningHrvCheckViewModel.kt`, `MorningHrvUiState.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvCheckPreviews.kt`, `MorningHrvAutoStartAndProgressTest.kt`, `MorningHrvCheckViewModelTest.kt`, `MorningHrvCheckScreenTest.kt`, `MorningHrvOpticalPpiUiTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-9323`, `ATT-9738`, `ATT-10096`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: morning_hrv_state_no_sensor, morning_hrv_no_sensor_hint, morning_hrv_state_no_rr, morning_hrv_rr_waiting_short, morning_hrv_no_rr_hint, morning_hrv_rr_dropout_title, morning_hrv_rr_dropout_hint)`
- **Test Description**:
  1. *ViewModel 3-State Readiness, One-Shot Auto-Start vs. Pure Wellness Blocking, `5s` RR Freshness Watchdog, Mid-Measurement Dropout & Disconnect Reset (`TST-HRV-052.1`, `MorningHrvAutoStartAndProgressTest#testPureWellnessMode_neverAutoStartsEvenWithDelayedDataStoreHydration_andForceFullHrvOverrides_TST_HRV_052`, `MorningHrvAutoStartAndProgressTest#testAutoStart_onFirstValidRrBeatInFullHrvMode_transitionsDirectlyToStabilizing_TST_PER_040_1`, `MorningHrvCheckViewModelTest#testStartMeasurement_blockedWhenNoHrSensorAvailable_andStandaloneWellnessStillSaves_TST_HRV_052`, `MorningHrvCheckViewModelTest#testSensorAvailability_reactsToRepositoryActiveSensorsFilteredHrAndDisconnect_TST_HRV_052`, `MorningHrvCheckViewModelTest#testHrConnectedWithoutRr_stalenessWindowRecoveryAndStandaloneWellness_TST_HRV_052`, `MorningHrvCheckViewModelTest#testMidMeasurementRrDropout_surfacesLiveSignalLostAndRecovers_TST_HRV_052`, `MorningHrvCheckViewModelTest#testOpticalPpiBeat_enablesStartMeasurement_andInvalidRrBeatDoesNot_TST_HRV_052`, `MorningHrvCheckViewModelTest#testMidMeasurementDisconnect_zeroBeatCompleteMeasurementClearsStaleHrOpticalAndRemainingSec_TST_HRV_052`, `MorningHrvCheckViewModelTest#testConcurrentMultiThreadedRrBeatBurst_andGenerationGuardPreventStaleClobber_TST_HRV_052`)*:
     • Verify initial `MorningHrvUiState` reports `NO_HR_SENSOR` and `canStartMeasurement == false`; verify `SensorType.HR`/`RR_INTERVAL` or positive HR BPM alone transitions to `HR_CONNECTED_NO_RR` (refreshing live BPM while keeping `canStartMeasurement == false` and blocking `startMeasurement()`), and verify hardware-blocked `ARTIFACT_GAP` or non-positive RR beats do not unlock `RR_READY`.
     • Verify valid non-gap ECG/optical PPI beats unlock `RR_READY`, that stalling beyond `RR_STREAM_STALE_TIMEOUT_MS` (`5_000L`) degrades cleanly back to `HR_CONNECTED_NO_RR` (when HR stays connected) or `NO_HR_SENSOR`, and that clean beats restore `RR_READY`.
     • Verify RR stall or disconnect during `STABILIZING`/`MEASURING` immediately sets `isRrSignalLostDuringMeasurement == true` (clearing upon beat recovery), verify standalone wellness saving stays operational in both `NO_HR_SENSOR` and `HR_CONNECTED_NO_RR`, and verify 0-beat `completeMeasurement()` / `cancelMeasurement()` reset stale fields cleanly.
  2. *Compose UI 3-State Guidance, Live Dropout Banner, Standalone Wellness & German `360.dp` Stress Check (`TST-HRV-052.2`, `MorningHrvCheckScreenTest#testNoHrSensorConnected_disablesStartShowsGuidanceAndKeepsStandaloneWellnessEnabled_TST_HRV_052`, `MorningHrvCheckScreenTest#testHrSensorConnectedWithoutRrIntervals_disablesStartShowsAmberGuidanceAndKeepsWellnessEnabled_TST_HRV_052`, `MorningHrvCheckScreenTest#testHrSensorAvailable_enablesStartAndHidesDisconnectedGuidance_TST_HRV_052`, `MorningHrvCheckScreenTest#testMidMeasurementRrDropout_showsLiveGuidanceInStabilizingAndMeasuring_TST_HRV_052`, `MorningHrvCheckScreenTest#testHrConnectedNoRrAndDropout_compactGerman360dp_noMidWordWrapOrOverflow_ATT_9738`, `MorningHrvCheckScreenTest#testCaptureHrNoRrAndDropoutLightDarkScreenshot_ATT_9738`)*:
     • Verify `NO_HR_SENSOR` shows `morning_hrv_state_no_sensor` + `morning_hrv_no_sensor_guidance`, `HR_CONNECTED_NO_RR` shows `morning_hrv_state_no_rr` + live BPM + `morning_hrv_rr_waiting_subtitle` + `morning_hrv_no_rr_guidance` with disabled `morning_hrv_start_button` and enabled `morning_hrv_save_wellness_secondary_button`, and `RR_READY` shows `"Ready to Measure"` with enabled Start CTA.
     • Verify `STABILIZING` and `MEASURING` with `!isRrStreamAvailable` immediately display `morning_hrv_rr_dropout_guidance` and hide it once beats resume.
     • Verify German (`de`) at compact `360.dp` width renders `"Kein RR/PPI-Signal"` on strictly 1 line with zero ellipsizing/overflow, guidance fits card bounds, and Pure Wellness (`REQ-HRV-043`), `forceFullHrv` (`REQ-HRV-045`), and Optical PPI (`REQ-HRV-049`) regressions stay green.
  3. *9-Language Localization, Architecture & Theme Contracts & Live `emulator-5554` Visual Inspection (`TST-HRV-052.3`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `ThemeColorCentralizationAuditTest`, `Rule 8.5`)*:
     • Verify `TranslationParityTest` (`11/11` PASS) across all 9 locales for all 7 `REQ-HRV-052` strings, `ThemeColorCentralizationAuditTest` (`5/5` PASS, `LightWarningAction` `#6D3B00` WCAG AAA contrast), and `ArchitectureConformanceContractTest` (`11/11` PASS) confirming `MorningHrvCheckScreen.kt` (`1,463/1,500` LoC), `MorningHrvCheckViewModel.kt` (`775/1,500` LoC), and `MorningHrvCheckPreviews.kt` (`249/1,500` LoC).
     • Verify live on `emulator-5554` in both `en` and `de` (top + below-the-fold scrolled views) confirming disabled Start CTA, enabled standalone wellness below the fold, clean `logcat` (`0` crashes/ANRs/exceptions), and `read_file` visual audit of all 5 PNG screenshots (`ATT-9738_rr_readiness_states_light_dark.png`, `ATT-9738_emulator_en_top.png`, `ATT-9738_emulator_en_scrolled.png`, `ATT-9738_emulator_de_top.png`, `ATT-9738_emulator_de_scrolled.png`).
- **Verification Evidence**: `76/76` cumulative PASS (`0` fail, `0` err, `0` skip, `0` new Kotlin compiler warnings) across 6 targeted/localization/theme/contract suites (`MorningHrvCheckViewModelTest` `24/24`, `MorningHrvCheckScreenTest` `22/22`, `MorningHrvOpticalPpiUiTest` `3/3`, `TranslationParityTest` `11/11`, `ArchitectureConformanceContractTest` `11/11`, `ThemeColorCentralizationAuditTest` `5/5`); live `emulator-5554` (`Pixel_8_Android_15`) install & interactive `en`/`de` scrolled verification (`0` crashes/ANRs, all 5 PNGs visually audited via `read_file`); SHA-256 evidence bundle at `docs/engineering/test_evidence/tickets/ATT-9738/`.

---

### TST-HRV-053: **Polar Verity Sense Resting Optical PPI Recovery After `recoverHrStream()` Verification Suite** (`ATT-9739`) [Verified]
- **Requirement(s)**: `REQ-HRV-053` (`REQ-HRV-053.1`..`REQ-HRV-053.3`)
- **Component**: `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `PolarOnlineStreamingBridgeTest.kt`, `PolarPmdStreamCoordinatorTest.kt`, `PolarHrStreamHealthMonitorTest.kt`, `ArchitectureConformanceContractTest.kt`, `InterfaceSignatureDriftContractTest.kt`, `DetailedDesignParityContractTest.kt`
- **Jira**: `ATT-9739`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - 0 string changes`
- **Test Description**:
  1. *Resting `READY`/`IDLE` Delayed Verity Sense PPI Recovery & `ERROR_ALREADY_IN_STATE` Resilience (`TST-HRV-053.1`, `PolarOnlineStreamingBridgeTest#testRecoverHrStream_inReadyAndIdle_restartsVerityPpiAfterSettleDelayAndRecoversAlreadyInState_TST_HRV_053_1`, `PolarOnlineStreamingBridgeTest#testRecoverHrStream_fromInCollectorProcessHrDataFlatline_survivesHrSlotSelfCancelAndRestartsPpi_TST_HRV_053_1`)*:
     • Verify `recoverHrStream()` triggered in `READY`/`IDLE` via both `evaluateHrStaleness` (>15 s silence) and in-collector `processHrData` flatline stops PPI (`stopStreaming(PPI)`), clears latched `RR_INTERVAL`, immediately restarts `startHrStreaming`, waits the `500 ms` settle delay, restarts `startPpiStreaming` (recovering cleanly when attempt 1 throws `ERROR_ALREADY_IN_STATE`), and delivers fresh `RrBeatEvent`s & `RR_INTERVAL`.
     • Verify Polar H10 (`!isVeritySense`), Verity Sense prior to `FEATURE_POLAR_ONLINE_STREAMING` readiness, and stale post-disconnect `FEATURE_POLAR_ONLINE_STREAMING` callbacks never poison readiness or schedule/launch PPI on `recoverHrStream()`.
  2. *Workout Isolation, Mid-Delay Cancellation, Dekker Yield Deferral & Coordinator Guards (`TST-HRV-053.2`, `PolarOnlineStreamingBridgeTest#testRecoverHrStream_inTrackingPausedH10PrePmdAndStaleCallback_neverRestartsPpi_TST_HRV_053_2`, `PolarOnlineStreamingBridgeTest#testRecoverHrStream_midSettleDelayModeFlipDisconnectBtOffShutdownAndSupersede_cancelsPendingPpi_TST_HRV_053_2`, `PolarOnlineStreamingBridgeTest#testRecoverHrStream_midSettleDelayOfflineGattYield_defersAndResumesRestingOrSuppressesIfTrackingOrDisconnected_TST_HRV_053_2`, `PolarPmdStreamCoordinatorTest#testOneShotTimer_cancelAndReportActive_reportsTrueOnlyWhenPending_TST_HRV_053_2`, `PolarPmdStreamCoordinatorTest#testYieldAwareDelayedRestart_dekkerRacesPauseResumeAndCancel_TST_HRV_053_2`, `PolarPmdStreamCoordinatorTest#testCollectPmdAlreadyInStateRecovery_abortsOnShouldContinueAtLoopEntryPreRetryAndPostBackoff_TST_HRV_053_2`)*:
     • Verify `recoverHrStream()` in `TRACKING`/`PAUSED` force-stops orphaned firmware PPI and restarts HR while scheduling `0` PPI restarts (`0` `startPpiStreaming` calls).
     • Verify mid-delay `READY -> TRACKING` (both broadcast `syncVerityPpiForTrackingMode` and silent mode flip TOCTOU), `deviceDisconnected`, `blePowerStateChanged(false)`, `shutDown()`, disconnected `resumeAfterOfflineSync()` cleanup, and repeated `recoverHrStream()` cancel/supersede pending PPI restart cleanly (`0` late `startPpiStreaming` calls).
     • Verify `pauseForOfflineSync()` mid-delay suppresses PPI during yield and `resumeAfterOfflineSync()` resumes resting PPI post-yield (or stays suppressed if `TrackingMode` became `TRACKING` or bridge disconnected during yield).
     • Verify `PolarPmdStreamCoordinator.YieldAwareDelayedRestart` Dekker races (yield flipping during `schedule()`, yield ending mid-`schedule()`/`onElapsed()`, `pauseForYield` + `resumeAfterYield`), `OneShotTimer.cancelAndReportActive()`, and `collectPmdWithAlreadyInStateRecovery(shouldContinue)` abort cleanly at loop entry, pre-retry, and post-backoff.
  3. *Monolith Ceilings, Lock DAG, Public Signature Pin & Detailed Design Parity (`TST-HRV-053.3`, `PolarHrStreamHealthMonitorTest`, `ArchitectureConformanceContractTest`, `InterfaceSignatureDriftContractTest`, `DetailedDesignParityContractTest`)*:
     • Verify `PolarOnlineStreamingBridge.kt <= 1,490/1,500` LoC (`1,483/1,500`), `PolarPmdStreamCoordinator.kt <= 1,500` LoC (`718/1,500`), zero public JVM signature drift, `my_btle_device.md` (`v1.0.17`) parity & `gattActionLock -> OneShotTimer.lock -> offlineYieldLock` DAG documentation PASS, and zero regressions in `REQ-SET-126`/`REQ-HRV-051` tests.
- **Verification Evidence**: `102/102` PASS (`0` fail, `0` err, `0` skip, `0` new Kotlin compiler warnings) across 6 Tier-1 & contract suites (`PolarOnlineStreamingBridgeTest` `63/63`, `PolarPmdStreamCoordinatorTest` `15/15`, `PolarHrStreamHealthMonitorTest` `7/7`, `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`, `DetailedDesignParityContractTest` `3/3`); `:app:assembleDebug` PASS + live `emulator-5554` (`Pixel_8_Android_15`) install & smoke launch (`CRASH_LOG_LEN=0`, `ATT-9739_emulator_smoke.png` visually audited via `read_file`); SHA-256 evidence bundle at `docs/engineering/test_evidence/tickets/ATT-9739/`.

---

### TST-HRV-054: **Morning HRV Check Alcohol Portions & Structured Injured/Sick Context Tags Verification Suite** (`ATT-9796`, refined in `ATT-9978`) [Verified]
- **Requirement(s)**: `REQ-HRV-054` (`REQ-HRV-054.1`..`REQ-HRV-054.8`)
- **Component**: `HrvContextTagCodec.kt`, `HrvReadinessEntry.kt`, `MorningHrvContextTagCoordinator.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `MorningHrvStructuredTagComponents.kt`, `MorningHrvContextComponents.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvHistoryEditDialog.kt`, `AthleteProfileScreen.kt`, `HrvReadinessTrendMath.kt`, `HrvReadinessTrendCard.kt`, `HrvContextTagCodecTest.kt`, `HrvReadinessEntryTest.kt`, `MorningHrvStructuredTagsViewModelTest.kt`, `MorningHrvStructuredTagsUiTest.kt`, `MorningHrvHistoryEditDialogTest.kt`, `MorningHrvCheckViewModelTest.kt`, `MorningHrvCheckScreenTest.kt`, `HrvReadinessTrendMathTest.kt`, `HrvReadinessTrendCardTest.kt`, `TranslationParityTest.kt`, `ArchitectureConformanceContractTest.kt`, `ChipRowWrappingAuditContractTest.kt`
- **Jira**: `ATT-9796`, `ATT-9978`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: morning_hrv_tag_alcohol_with_portions, morning_hrv_alcohol_portions_label, morning_hrv_tag_injured, morning_hrv_tag_with_severity, morning_hrv_tag_severity_*, morning_hrv_injured_*, morning_hrv_sick_*, morning_hrv_tag_detail_other, morning_hrv_tag_note_label, tuning_morning_context_tags_title)`
- **Test Description**:
  1. *Codec Serialization, Legacy Parsing, Cursor Symmetry & Trend Propagation (`TST-HRV-054.1`, `HrvContextTagCodecTest#encode_serializesAlcoholPortionsAndSortsDeterministically_TST_HRV_054_1`, `HrvContextTagCodecTest#parse_handlesLegacyPlainAlcoholAndQuantifiedPortions_TST_HRV_054_1`, `HrvContextTagCodecTest#parse_defensivelyHandlesBlankAndMalformedTokens_TST_HRV_054_1`, `HrvContextTagCodecTest#roundTrip_encodeThenParsePreservesAllPortionOptions_TST_HRV_054_1`, `HrvContextTagCodecTest#extractAlcoholPortions_resolvesNonNullCountAcrossDuplicateAlcoholTokens_TST_HRV_054_1`, `HrvReadinessEntryTest#contextTags_withAlcoholPortionsAndLegacyPlainAlcohol_roundTripSymmetrically_TST_HRV_054_1`, `HrvReadinessTrendMathTest#calculateTrendSeries_preservesQuantifiedAndLegacyContextTagsOnPoints_TST_HRV_054_1`)*:
     • Verify `HrvContextTagCodec.encode()` produces `Alcohol:1`, `Alcohol:2`, `Alcohol:3`, `Alcohol:4+` (sorted with sibling tags) and `null` when empty, while `parse()` decodes quantified tokens (`Alcohol:2`, `Alcohol:4+`, `Alcohol:5`), legacy plain `"Alcohol"`, custom legacy tokens (`REST_DAY,GOOD_SLEEP`), and malformed/blank tokens safely.
     • Verify `HrvReadinessEntry` single & batch cursor symmetry (`Rule 20`), `parsedContextTags` / `alcoholPortions` accessors, and `HrvReadinessTrendMath` `HrvTrendPoint.contextTags` propagation.
  2. *ViewModel Default/Adjust/Clear State Machine & SQLite Persistence (`TST-HRV-054.2`, `MorningHrvCheckViewModelTest#testAlcoholPortions_toggleDefaultAdjustClearAndPersistence_TST_HRV_054_2`, `MorningHrvCheckViewModelTest#testSaveReading_persistsAlcoholPortionsWithHrvMetrics_TST_HRV_054_2`)*:
     • Verify toggling `Alcohol` ON initializes `alcoholPortions = 1`, `setAlcoholPortions()` clamps to `1..4` and is ignored while unselected, deselecting clears to `null` (re-selecting resets to `1`), and both `saveStandaloneWellness()` (`Alcohol:2,Travel`) and `saveReading()` (`Alcohol:4+`) persist to `HrvReadiness.db` and reload via `HrvReadinessRepository`.
  3. *Compose UI Progressive Disclosure, `360.dp` @ `1.3x` Stress Locales, History Badges, Trend Tooltips & Live Emulator Verification (`TST-HRV-054.3`, `MorningHrvCheckScreenTest#testAlcoholPortionSelector_progressiveDisclosureSelectionAndDeselectClear_TST_HRV_054_3`, `MorningHrvCheckScreenTest#testAlcoholPortionSelector_stressLocales_360dp_fontScale1_3_TST_HRV_054_3`, `MorningHrvCheckScreenTest#testContextTagHistoryBadgesAndTrendTooltip_quantifiedAndLegacyAlcohol_TST_HRV_054_3`, `MorningHrvCheckScreenTest#testAthleteProfileHrvHistoryRow_displaysQuantifiedAndLegacyAlcoholTags_TST_HRV_054_3`, `HrvReadinessTrendCardTest#testNineLocaleLocalizationParity_allHrvReadinessTrendStringsPresent`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `ChipRowWrappingAuditContractTest`)*:
     • Verify inline `SingleChoiceSegmentedButtonRow` (`1 / 2 / 3 / 4+`) stays hidden until `Alcohol` is toggled ON, updates chip readout (`Alcohol (1)` -> `Alcohol (2)` -> `Alcohol (4+)`), hides & clears on deselect, renders strictly single-line with zero overflow across `de`/`pl`/`es`/`pt` at `360.dp` @ `1.3x` fontScale, renders quantified & legacy tags in `AthleteProfileContent` `HrvHistoryEntryRow` and `formatHrvTrendTooltipLines`, and passes `TranslationParityTest`, `ArchitectureConformanceContractTest`, and `ChipRowWrappingAuditContractTest`.
  4. *Structured `Injured` & `Sick` Codec, Delimiter/Unicode Escaping, Cursor Symmetry & Formula Invariance (`TST-HRV-054.4`, `ATT-9978` — `HrvContextTagCodecTest#encodeAndParse_structuredInjuredAndSick_preservesSeverityAllCanonicalKeysAndSiblingTags_TST_HRV_054_4`, `HrvContextTagCodecTest#roundTrip_notesWithDelimitersQuotesPercentAndUnicode_neverCorruptsTokenSplitting_TST_HRV_054_4`, `HrvContextTagCodecTest#parse_legacyPlainSickAndMalformedStructuredPayloads_behaveDefensively_TST_HRV_054_4`, `HrvContextTagCodecTest#hrvReadinessCalculator_formulaIsInvariantToInjuredAndSickTags_TST_HRV_054_4`, `HrvReadinessEntryTest#structuredInjuredAndSickTags_roundTripSymmetricallyAcrossSingleAndBatchCursors_TST_HRV_054_4`)*:
     • Verify all 10 injured body regions, 7 sick symptoms (`other` last), severities `1..3`, RFC 3986 UTF-8 percent-escaped note round-trips (commas, colons, semicolons, pipes, equals, percent signs, quotes, German/Polish/Japanese Unicode), defensive malformed-token handling, legacy plain `"Sick"` preservation, `HrvReadinessEntry` single/batch cursor symmetry (`DB_VERSION = 4`), and 100% `HrvReadinessCalculator` formula invariance.
  5. *ViewModel Multi-Day Carry-Over, Real SQLite Persistence & History Edit Dialog Parity (`TST-HRV-054.5`, `ATT-9978` — `MorningHrvStructuredTagsViewModelTest#testStructuredInjuredAndSick_defaultMildMultiSelectNotePersistenceAndReload_TST_HRV_054_5`, `MorningHrvStructuredTagsViewModelTest#testMultiDayCarryOver_prefillsYesterdayInjuredDetailsAndAllowsOneTapAdjustment_TST_HRV_054_5`, `MorningHrvStructuredTagsViewModelTest#testMultiDayCarryOver_breaksOnHealthyPriorDayAndDoesNotOverrideExistingEntryLoad_TST_HRV_054_5`, `MorningHrvStructuredTagsViewModelTest#testMultiDayCarryOver_togglingBeforePreloadCompletesAppliesLateCarryOverCleanly_TST_HRV_054_5`, `MorningHrvHistoryEditDialogTest#editDialog_loadsAndEditsStructuredInjuredAndSickTagsDirectlyWithoutCarryOver_TST_HRV_054_5`)*:
     • Verify 1-tap `Mild` default, multi-select + punctuation note persistence & SQLite reload, yesterday-to-today carry-over (both preloaded and late-hydration), healthy-day carry-over break, direct existing-entry load (`loadExistingEntryContextTags` & `MorningHrvHistoryEditDialog`), and legacy plain `"Sick"` preservation on untouched edit.
  6. *Progressive-Disclosure Panels, Compact Badge Formatting, `360.dp @ 1.3x` `de`/`pl` Stress Locales & Live `emulator-5554` (`TST-HRV-054.6`, `ATT-9978` — `MorningHrvStructuredTagsUiTest#testProgressiveDisclosure_injuredAndSickPanelsExpandSelectAndCollapse_TST_HRV_054_6`, `MorningHrvStructuredTagsUiTest#testHrvContextTagFormatterAndBadgesRow_formatsStructuredAndLegacyTagsCleanly_TST_HRV_054_6`, `MorningHrvStructuredTagsUiTest#testStructuredTagPanels_stressLocalesDeAndPl_360dp_fontScale1_3_zeroMidWordWrap_TST_HRV_054_6`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `ChipRowWrappingAuditContractTest`)*:
     • Verify progressive `AnimatedVisibility` panels for `Injured` and `Sick`, `Injured (Moderate)` / `Sick (Mild)` formatting in `HrvContextTagFormatter` & `HrvContextTagBadgesRow`, zero single-line wrapping/overflow across `de`/`pl` at `360.dp @ 1.3x` for all segmented buttons and region/symptom chips, `9/9` locale parity, `:app:detekt` (`0` issues), and live `emulator-5554` verification (`EN Light`, `DE Light`, `DE Dark`, live carry-over, `CRASH_LOG_LEN=0`, 6 PNGs audited via `read_file`).
- **Verification Evidence**: `ATT-9978`: `125/125` PASS (`0` fail, `0` err, `0` skip, `0` new Kotlin compiler warnings, `:app:detekt` `0` issues) across 11 targeted/UI/parity/contract suites (`HrvContextTagCodecTest` `9/9`, `HrvReadinessEntryTest` `9/9`, `MorningHrvStructuredTagsViewModelTest` `4/4`, `MorningHrvStructuredTagsUiTest` `3/3`, `MorningHrvCheckViewModelTest` `30/30`, `MorningHrvCheckScreenTest` `27/27`, `MorningHrvHistoryEditDialogTest` `10/10`, `MorningWellnessTrendProjectorTest` `7/7`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `14/14`, `ChipRowWrappingAuditContractTest`); live `emulator-5554` EN Light, DE Light & DE Dark verification (`CRASH_LOG_LEN=0`, live carry-over verified, 6 PNG screenshots in `docs/engineering/walkthroughs/img/ATT-9978_*.png` audited via `read_file`); SHA-256 evidence bundle at `docs/engineering/test_evidence/tickets/ATT-9978/` (and historical `ATT-9796` bundle at `docs/engineering/test_evidence/tickets/ATT-9796/`).

---

### TST-WKO-041: **One-Tap "Stop & Trim" Car-Driving Tail Removal Verification Suite (`ATT-9837`, `ATT-10073`, `ATT-10074`)** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-WKO-041` (`REQ-WKO-041.1`–`REQ-WKO-041.7`)
- **Component**: `VehicleDrivingTrimMath.kt`, `WorkoutCropExtremaRecomputer.kt`, `VehicleDrivingStopTrimCoordinator.kt`, `WorkoutRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRrDatabaseManager.kt`, `WorkoutRrRepository.kt`, `WorkoutPostProcessingCoordinator.kt`, `PostProcessingPendingStore.kt`, `PostWorkoutFinalizer.kt`, `PostTrimMetadataRecomputer.kt`, `EditWorkoutViewModel.kt`, `PathPreviewMap.kt`, `OfflineOsmPreviewCanvas.kt`, `BANALService.java`, `TrackerService.java`, `VehicleDrivingAlertManager.kt`, `VehicleDrivingAlertStateRepository.kt`, `VehicleDrivingAlertBanner.kt`, `TrackingTabsScreen.kt`, `MainActivityWithNavigation.kt`, `values*/strings_cockpit.xml`
- **Jira**: `ATT-9837`, `ATT-10073`, `ATT-10074` | **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `9/9 locales (values*/strings_cockpit.xml: vehicle_driving_action_stop_and_trim, vehicle_driving_action_stop_only, vehicle_driving_trim_applied_feedback, vehicle_driving_trim_fallback_feedback)`
- **Test Description**:
  1. *Pure-JVM Anchor Eligibility & Consistent `timeActiveS`-Fallback Index Resolution (`TST-WKO-041.1` — `VehicleDrivingTrimMathTest`)*:
     • `VehicleDrivingTrimMathTest#testIsAnchorEligibleForLiveTrim_validAnchorAndTail_returnsTrue_tstWko041_1`, `testIsAnchorEligibleForLiveTrim_rejectsNullShortLowActiveOrNonIncreasingAnchors_tstWko041_1`, `testResolveTailTrimEndIndex_exactAndGapBoundaryMatches_tstWko041_1`, `testResolveTailTrimEndIndex_zeroTimeTotalFallsBackToTimeActiveConsistently_tstWko041_1`, `testResolveTailTrimEndIndex_ineligibleShortRetainedNoTailOrShortStream_tstWko041_1`.
  2. *Session-Bound One-Shot Handoff, Pre-Export Sequencing & Notification Actions (`TST-WKO-041.2` — `VehicleDrivingStopTrimCoordinatorTest`, `TrackerServiceFinalizationTest`, `WorkoutPostProcessingCoordinatorTest`, `VehicleDrivingAlertManagerTest`)*:
     • `VehicleDrivingStopTrimCoordinatorTest#testSessionBoundPendingAnchor_consumesOnceAndRejectsCrossWorkoutGeneration_tstWko041_2`, `testNewSessionStandardStopAndDismiss_alwaysClearPendingAnchor_tstWko041_2`, `testRealSessionBoundaryRace_onSessionStartedPreservesQueuedTrimAndNewSessionAnchor_tstWko041_2`, `testRequestStopAndTrim_ineligibleAnchorDoesNotArm_tstWko041_2`, `testExecuteTailTrim_validSamplesCropsWithoutExportAndPublishesAppliedFeedback_tstWko041_2`, `testExecuteTailTrim_ineligibleOrCropFailurePublishesFallbackAndNeverThrows_tstWko041_2`.
     • `TrackerServiceFinalizationTest#testDuplicateActionStopPreservesTrimAnchorAndCapturesStoppingGeneration_tstWko041_2` (drives real `onStartCommand` session N -> arm -> `handleActionStop` -> duplicate stop -> real `onStartCommand` session N+1 -> queued finalization).
     • `WorkoutPostProcessingCoordinatorTest#testTrimToAnchor_clampsPolarEndTimeAndRunsTrimStrictlyBeforeHrvErtsAndExport_tstWko041_2`.
     • `VehicleDrivingAlertManagerTest#testDrivingDetected_whenEnabledAndTracking_postsHighPriorityNotificationAudioTtsAndBanner_tstTrk100_1`, `testDrivingDetected_ineligibleAnchorPostsTwoActionNotification_tstWko041_4`, `testStopAndTrimBroadcastAndClose_armsAndClearsPendingTrimAnchor_tstWko041_2`.
  3. *Transactional Truncation, `lapOffset` Fix, Non-Destructive Dynamic Extrema/`CALORIES`/`count`, RR Pruning & Rollback (`TST-WKO-041.3` — `WorkoutCropExtremaRecomputerTest`, `WorkoutRepositoryCropTest`, `WorkoutRrDatabaseManagerTest`)*:
     • `WorkoutCropExtremaRecomputerTest#testCropWorkoutTailTrim_recomputesAllExtremaCaloriesLapsRrAndSkipsExport_tstWko041_3` (asserts radar `RADAR_VEHICLE_COUNT`/`RADAR_LARGE_VEHICLE_COUNT`/`RADAR_APPROACH_SPEED_mps`/`RADAR_PASSING_DISTANCE_m`, `W_PRIME_BAL` `MIN`/`END`, `PEDAL_POWER_BALANCE` `AVG`+`count`, and non-sample-column `LIVE_HR_DRIFT` preservation; `Climbs.db` global catalog & Aftermath cluster scope documented in `REQ-WKO-041.3`), `testCropWorkoutTailTrim_deletesExtremaForSensorsWithZeroRetainedSamples_tstWko041_3`, `testCropWorkoutHeadTrim_lapOffsetReindexesWithoutMergingLaps_tstWko041_3`, `testCropWorkout_insufficientStorageReturnsCropStorageExceptionAndPreservesDb_tstWko041_3`.
     • `WorkoutRrDatabaseManagerTest#deleteIntervalsAfterTimestamp_prunesTailOnlyForTargetWorkout_tstWko041_3` & `WorkoutRepositoryCropTest` (`8/8`).
  4. *3-Action Compose Banner, `360dp` Stress Locales & Visual Inspection (`TST-WKO-041.4` — `VehicleDrivingAlertBannerTest`)*:
     • `VehicleDrivingAlertBannerTest#testThreeActionTrimBanner_invokesCallbacksAndEnforces48dpTargets_tstWko041_4`, `testTwoActionFallbackBanner_hidesStopAndTrimWhenIneligible_tstWko041_4`, `testThreeActionTrimBanner_stacksSecondaryButtonsAtHighFontScale_tstWko041_5`, `testCaptureTrimBannerThemesScreenshot_lightDarkAmoled_tstWko041_5`, `testGerman360dpStressLocaleTrimBanner_capturesPng_tstWko041_5`, `testPolish360dpStressLocaleTrimBanner_capturesPng_tstWko041_5`.
  5. *9-Locale Parity, LoC/Architecture Contracts & Live Emulator (`TST-WKO-041.5` — `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`, `TrackerServiceStateMachineCharacterisationTest`, `TrackerServiceFinalizationTest`, `TrackerServiceResilienceTest`)*:
     • Verified `149/149` PASS across all 16 Tier-1/contract suites, `:app:pmdMain` clean, LoC ceilings intact, and live `emulator-5554` German (`de-DE`) Stop & Trim flow (`ATT-9837_emulator_stop_trim_live.png`, `ATT-9837_emulator_after_trim.png`, `CRASH_LOG_LEN=0`).
  6. *Post-Trim Metadata Recomputation, Zero `hitCount` Double-Increment, Trim-Failure Fallback & Live `EditWorkoutViewModel` Refresh (`TST-WKO-041.6`, `ATT-10073` — `PostWorkoutFinalizerTest`, `VehicleDrivingStopTrimCoordinatorTest`, `PostProcessingPendingStoreTest`, `WorkoutPostProcessingCoordinatorTest`, `TrackerServiceFinalizationTest`, `EditWorkoutViewModelTest`, `EditWorkoutPostTrimRefreshUiTest`)*:
     • `PostWorkoutFinalizerTest#finalizeLiveSession_whenDeferMetadataToPostTrimTrue_skipsStages4To6WhilePersistingStreamsAndExtrema_TST_WKO_041_6`, `recomputeMetadataAfterTailTrim_usesTrimmedLocationAEndpointsAndDistanceForAutoNaming_TST_WKO_041_6`, `recomputeMetadataAfterTailTrim_matchesTrimmedClusterOnceUnassignsStaleAndGuardsCustomName_TST_WKO_041_6`, `recomputeMetadataAfterTailTrim_skipsApplyInferredIdentityWhenUserAlreadyAssignedCluster_TST_WKO_041_6` (`17/17` PASS).
     • `TrackerServiceFinalizationTest#testEndWorkout_stopAndTrimUsesAuthoritativeBSportTypeIgnoringCarKinematicBike_TST_WKO_041_6` (`42/42` PASS).
     • `VehicleDrivingStopTrimCoordinatorTest#testExecuteTailTrim_recomputesPostTrimMetadataOnSuccessAndFallsBackOnFailureWhenDeferred_TST_WKO_041_6` (`10/10` PASS).
     • `PostProcessingPendingStoreTest#serializeAndDeserialize_preservesPostTrimSportHintsAndClearTrimAnchorClearsDeferredFlag_TST_WKO_041_6` (`8/8` PASS) & `WorkoutPostProcessingCoordinatorTest#testEnqueueFromEndWorkout_forwardsPostTrimMetadataHintsAndDeferralFlag_TST_WKO_041_6` (`11/11` PASS).
     • `EditWorkoutViewModelTest#testAsyncPostTrimRefresh_adoptsRefreshedAutoNameSportClusterAndCommuteWhenUntouched_TST_WKO_041_6`, `testAsyncPostTrimRefresh_preservesManualUserNameSportClusterAndCommuteEdits_TST_WKO_041_6`, `testAsyncPostTrimRefresh_syncsSuggestedEquipmentWhenSportUnchangedAndPreservesManualEdit_TST_WKO_041_6`, `testAsyncPostTrimRefresh_recomputesClusterSuggestionsWhenGeometryChangesWithSameNameAndSport_TST_WKO_041_6` (`24/24` PASS) & `EditWorkoutPostTrimRefreshUiTest#editWorkoutScreen_liveAdoptsPostTrimNameAndSportAndCapturesBeforeAfterPng_TST_WKO_041_6` (`1/1` PASS, `Rule 8.5` PNG audited via `read_file`).
     • Adjacent & contract verification: `ArchitectureConformanceContractTest` (`14/14`), `EditWorkoutClusteringTest` (`7/7`), `EditWorkoutEquipmentTest` (`7/7`) — `127/127` core PASS (`0` fail, `0` skip, `0` Kotlin warnings on touched files); SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10073/`.
  7. *Post-Trim Map Preview Camera Re-Fit & Boundary-Null GPS Extrema Recomputation (`TST-WKO-041.7`, `ATT-10074` — `PathPreviewMapBoundsTest`, `OfflineOsmPreviewCanvasComposeTest`, `WorkoutCropExtremaRecomputerTest`, `WorkoutSummaryMapMemoizationTest`, `ArchitectureConformanceContractTest`)*:
     • `PathPreviewMapBoundsTest#syncPreviewCameraPosition_updatesNonZeroZoomCameraOnPostTrimBoundsShrink_TST_WKO_041_7`, `applyPreviewBoundsToMap_usesClampedPaddingSinglePointFallbackAndRetrySignal_TST_WKO_041_7` (`10/10` PASS), `PathPreviewMapOfflineInvariantTest` (`1/1` PASS), and `WorkoutSummaryMapMemoizationTest` (`2/2` PASS).
     • `OfflineOsmPreviewCanvasComposeTest#workoutPathPreviewMap_offlineOsmReFramesInPlaceOnAsyncPostTrimShrinkAndCapturesBeforeAfterPng_TST_WKO_041_7` (`10/10` PASS; `tileZoom 11 -> 14`, `Rule 8.5` Before/After PNG `ATT-10074_post_trim_preview_reframe.png` audited via `read_file`).
     • `WorkoutCropExtremaRecomputerTest#testComputeRetainedGeoExtrema_filtersNullAndNullIslandAndComputesStartEndApex_TST_WKO_041_7`, `testCropWorkoutTailTrim_boundaryNullAndNullIslandRecomputeStartEndAndApex_TST_WKO_041_7`, `testCropWorkoutTailTrim_zeroValidRetainedGpsClearsStaleExtremaBoundsAndPolyline_TST_WKO_041_7` (`8/8` PASS), `WorkoutRepositoryCropTest` (`8/8` PASS), and `ArchitectureConformanceContractTest` (`14/14` PASS) — `53/53` core PASS (`0` fail, `0` skip, `:app:detekt` `0` issues, `0` new Kotlin warnings); SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10074/`.

---

### TST-WKO-042: **Workout Detail Map Pause Locations, Durations & Hybrid Pause Repository Verification Suite (`ATT-9895`)** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-WKO-042` (`REQ-WKO-042.1`–`REQ-WKO-042.5`)
- **Component**: `WorkoutPauseModels.kt`, `SampleGapPauseDetector.kt`, `WorkoutPauseSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `ImportEngine.kt`, `ErtsPostWorkoutRecomputer.kt`, `WorkoutPauseStore.kt`, `WorkoutPauseRepository.kt`, `WorkoutPauseRecorder.kt`, `TrackerService.java`, `WorkoutRepository.kt`, `MyPreferenceManager.kt`, `Color.kt`, `WorkoutPauseMapLayer.kt`, `MapMemoryTrimHelper.kt`, `MapContentScope.kt`, `TrackOnMapScreen.kt`, `FullScreenWorkoutMapOverlay.kt`, `values*/strings_workout_details.xml`
- **Jira**: `ATT-9895` | **Priority**: High | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `9/9 locales (values*/strings_workout_details.xml: workout_map_layer_pauses, workout_pause_type_auto, workout_pause_type_manual, workout_pause_type_unknown, workout_pause_callout_started_at, workout_pause_callout_close)`
- **Verification Evidence**:
  - `WorkoutSummariesPauseMigrationTest`: `testDbVersion35_onUpgradeCreatesWorkoutPausesAndRegistryMatches_TST_WKO_042_1`, `testDeleteWorkout_cascadesWorkoutPausesRows_TST_WKO_042_1`, `testPruneOrClampPausesToWindow_shiftsDistanceAndDropsSubSecondStubs_TST_WKO_042_1`, `testImportEngineCopyWorkoutPauses_copiesRemappedV35AndSkipsLegacyV34_TST_WKO_042_1`, `testWorkoutPauseStore_nullIslandSanitizedToNullOnInsert_TST_WKO_042_1`, `testUnfinishedFinalizationPaths_closeOpenWorkoutPausesRows_TST_WKO_042_1` (`6/6` PASS)
  - `WorkoutPauseRecorderTest`: `testAutoAndManualPauseLifecycle_andZeroDbWritesOnSteadyState_TST_WKO_042_2`, `testAutoToManualEscalation_upgradesUnderOneSecondAndSplitsAtOrAboveOneSecond_TST_WKO_042_2`, `testProcessKillRecovery_reattachesOpenRowOrClosesOnTier3Tracking_TST_WKO_042_2`, `testRapidSessionRestart_onWorkoutStoppedGuardedByWorkoutIdAndDispatchesOffMain_TST_WKO_042_2`, `testStopTeardownRace_ignoresNonTrackingAndUnlockedPauseTicks_TST_WKO_042_2` (`5/5` PASS)
  - `WorkoutPauseModelsAndDetectorTest` (`5/5`) & `WorkoutPauseRepositoryTest` (`3/3`): `testFormatPillDuration_formatsSecondsMinutesAndHours_TST_WKO_042_3`, `testGeoSanitizer_rejectsNullIslandNaNAndOutOfBounds_TST_WKO_042_3`, `testSampleGapPauseDetector_detectsTimeTotalActiveDivergenceAndWallGaps_TST_WKO_042_3`, `testSampleGapPauseDetector_returnsNullCoordsWhenNoValidGpsAtGap_TST_WKO_042_3`, `testSampleGapPauseDetector_returnsEmptyForContinuousActiveStream_TST_WKO_042_3`, `testGetPausesForWorkout_prefersExplicitPersistedPausesOverSamples_TST_WKO_042_3`, `testGetPausesForWorkout_fallsBackToRetroactiveSamplesWhenNoExplicitRows_TST_WKO_042_3`, `testRepositoryEncapsulation_noPublicDatabaseManagerOrCursorGetters_TST_WKO_042_3`
  - `WorkoutPauseMapUiTest` (`9/9`): `testInlineLayersMenu_hidesTechnicalTracksWhenShowTechnicalTracksFalse_TST_WKO_042_4`, `testFullscreenWorkoutMap_showsLayersForPausesAndDismissesCalloutOnToggleOff_TST_WKO_042_4`, `testPauseCalloutCard_rendersDistinctTypesAndInvokesCloseCallback_TST_WKO_042_4`, `testPillBitmapRenderer_andMemoryTrimEviction_TST_WKO_042_4`, `testCapturePauseCalloutThemesScreenshot_lightDarkAmoled_TST_WKO_042_4`, `testCapturePauseCalloutGerman360dp_TST_WKO_042_4`, `testCapturePauseCalloutPolish360dp_TST_WKO_042_4`, `testRememberWorkoutDetailPauses_reloadsOnCropSignatureAndMutationEvent_TST_WKO_042_4`, `testTrackOnMapScreen_hidesLayersButtonDuringAutoShareSnapshot_TST_WKO_042_4`
  - Adjacent & contract suites (`228/228` PASS across 19 suites incl. `DatabaseMigrationIndexTest`, `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `TranslationParityTest`, `ErtsPostWorkoutRecomputerTest`, `LegacyImportEngine*`, `TrackerService*`, `FullScreenWorkoutMapUiTest`, `TrackOnMapLayersUiTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`), `0` Detekt issues on ATT-9895 files, live `emulator-5554` verification (`0` crashes, 8 PNGs inspected via `read_file`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9895/`.
- **Test Description**:
  1. *SQLite v34->v35 Migration, `.attbackup` Full & Incremental Merge Parity, Delete Cascade & Crop Shift (`TST-WKO-042.1` — `WorkoutSummariesPauseMigrationTest`, `SqliteSchemaParityContractTest`, `DatabaseMigrationIndexTest`, `DatabaseSchemaRegistryParityContractTest`)*:
     • Verify fresh `onCreate()` vs incremental `onUpgrade(30 -> 35)` table/index parity, `DatabaseSchemaRegistry` version `35`, incremental `.attbackup` merge (`ImportEngine.copyWorkoutPauses` remapping `workout_id` for `>= v35` and skipping cleanly for `<= v34`), `WorkoutPauseStore` CRUD, `deleteWorkout` cascade deletion, and `cropWorkout` `[retainedStartMs, retainedEndMs]` clamping + `< 1 s` stub drop + `-startSample.distanceTotalM` shift.
  2. *Live Pause Recording, Main-Thread Isolation & Crash Recovery (`TST-WKO-042.2` — `WorkoutPauseRecorderTest`, `TrackerServiceStateMachineCharacterisationTest`, `TrackerServiceCrashRecoveryCharacterisationTest`, `TrackerServiceFinalizationTest`)*:
     • Verify `AUTO`/`MANUAL` pause persistence, `mDbExecutor` self-dispatch on `onSessionInitialized` (zero Main-Thread SQLite I/O), pre-return paused-tick GPS+distance snapshot capture, `workoutId`-guarded stop reset across rapid `N -> N+1` restarts, `Start in Auto-Pause`, `AUTO -> MANUAL` escalation (`< 1 s` in-place upgrade vs `>= 1 s` close+open), `RESUME_SERVICE_RECREATION` open-row re-attach & Tier-3 closure, Null-Island/no-GPS nullable coordinates, and zero SQLite writes on steady-state 1-Hz ticks.
  3. *Shared Hybrid `WorkoutPauseRepository` & Retroactive Sample-Gap Detection (`TST-WKO-042.3` — `WorkoutPauseModelsAndDetectorTest`, `WorkoutPauseRepositoryTest`)*:
     • Verify `WorkoutPauseDurationFormatter`, `hasValidLocation` Null-Island/NaN rejection, `SampleGapPauseDetector` delegation to `ErtsPostWorkoutRecomputer.reconstructTimingWithPauses()` across wall-clock & `TIME_TOTAL`/`TIME_ACTIVE` gaps, and `WorkoutPauseRepository` explicit-over-retroactive precedence with zero public DB/Cursor getters.
  4. *Workout Detail Map Toggle, Callout Clearance, Cache Eviction & Theme/Stress-Locale Visuals (`TST-WKO-042.4` — `WorkoutPauseMapUiTest`, `FullScreenWorkoutMapUiTest`, `TrackOnMapLayersUiTest`)*:
     • Verify inline `TrackLayersMenuButton` (keeping `TrackType.entries` hidden when `showTechnicalTracks == false` and `hasMappablePauses == true`) & fullscreen `WorkoutMapLayersSheet` (`hasOptionalTechnicalTracks || hasMappablePauses`), `WorkoutPauseCalloutCard` (`effectiveMapBottomPadding + 12.dp` clearance, `onMapClick`/`BackHandler` dismissal, `initialAutoShareSnapshot` suppression, `AUTO`/`MANUAL`/`UNKNOWN` accents/distance, `MapMemoryTrimHelper` cache eviction, Light/Dark/AMOLED + `de`/`pl` `360dp` PNG audit per `Rule 8.5`), and exclusion from live tracking map.
  5. *9-Locale Parity, Architecture/LoC Contracts & Live Emulator (`TST-WKO-042.5` — `TranslationParityTest`, `ui.theme.ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `DetailedDesignParityContractTest`, `emulator-5554`)*:
     • Verify 9/9 localization parity, centralized `TTColor` pause accents, monolith LoC ceilings (`WorkoutSummariesDatabaseManager <= 3,148`, `TrackerService <= 3,220`, `WorkoutRepository <= 5,117`), SWE.2/SWE.3 living doc parity, `:app:detekt`/`:app:assembleDebug` clean, and live `emulator-5554` seeded workout detail inline + fullscreen map verification (`0` crashes, PNGs audited via `read_file`).

---

### TST-WKO-043: **Workout Details Pauses Tab, Pause Statistics & Quasi-Logarithmic Duration Distribution Verification Suite (`ATT-9904`)** [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-WKO-043` (`REQ-WKO-043.1`–`REQ-WKO-043.5`)
- **Component**: `WorkoutPauseStatistics.kt`, `WorkoutPausesSection.kt`, `WorkoutDetailTabConfig.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutDetailTabsConfigSheet.kt`, `TrackOnMapScreen.kt`, `values*/strings_workout_details.xml`
- **Jira**: `ATT-9904` | **Priority**: Medium | **Type**: Functional | **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `9/9 locales (values*/strings_workout_details.xml: 23 new ATT-9904 pause tab, KPI, bucket, and list string keys)`
- **Verification Evidence**:
  - `WorkoutPauseStatisticsTest` (`6/6` PASS): `testCalculate_emptyPausesReturnsNull_TST_WKO_043_1`, `testCalculate_singlePause_minMedianMeanMaxAndPercent_TST_WKO_043_1`, `testCalculate_oddAndEvenCountMedians_andChronologicalSort_TST_WKO_043_1`, `testCalculate_elapsedPercentFallbacksAndClamping_TST_WKO_043_1`, `testQuasiLogBucketBoundaries_allSevenBucketsExact_TST_WKO_043_1`, `testBucketAggregation_shortTrafficLightsAndLongErrandSeparateCleanly_TST_WKO_043_1`
  - `WorkoutDetailTabsTest` (`25/25` PASS, incl. `testV5ToV6Migration_preservesCustomLayoutsAndRespectsV6PausesRelocationOrRemoval_TST_WKO_043_2`), `WorkoutDetailTabsConfigFocusUiTest` (`3/3`), `ActivityCarriageSyncBarUiTest` (`8/8`), `AdvancedTuningAccordionTest` (`17/17`), `WorkoutDetailPowerCurveTabUiTest` (`4/4`), `HrvThresholdSummaryCardTest` (`11/11`), `WorkoutPauseMapUiTest` (`9/9`)
  - `WorkoutDetailPausesTabUiTest` (`5/5` PASS): `testWorkoutWithExplicitPauses_showsPausesTabKpisChartToggleAndList_TST_WKO_043_4`, `testWorkoutWithZeroPauses_hidesPausesTabAndMovedSection_TST_WKO_043_3`, `testRetroactiveUnknownPauses_omitsAutoManualSplitAndHandlesNullDistance_TST_WKO_043_4`, `testGerman360dpStressLocale_zeroWrappingAndCapturesLightDarkPng_TST_WKO_043_5`, `testPolish360dpStressLocale_zeroWrappingAndCapturesDarkPng_TST_WKO_043_5`
  - Contract & localization suites: `TranslationParityTest` (`12/12`), `ThemeColorCentralizationAuditTest` (`5/5`) — total `105/105` PASS (`0` fail, `0` skip); live `emulator-5554` verification (`CRASH_LOG_LEN=0`, 5 live EN/DE Light/Dark/scrolled PNGs + 2 Robolectric `360dp` DE/PL PNGs audited via `read_file`); SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9904/`.
- **Test Description**:
  1. *Pure-JVM Pause Statistics & Quasi-Logarithmic Bucketing (`TST-WKO-043.1` — `WorkoutPauseStatisticsTest`)*:
     • Verify empty input returns `null`; single pause (`min == median == mean == max`); odd-count & even-count median accuracy; `AUTO`/`MANUAL`/`UNKNOWN` split and `hasExplicitTypes`; total paused time & `%` of elapsed time (normal, `totalElapsed == 0` fallback to `active + paused`, both zero -> `null`, clamping `<= 100%`); chronological numeric sort `(startTimeMs, id)`; and exact boundary bucketing across all 7 quasi-log intervals (`0s`, `14s`, `15s`, `29s`, `30s`, `59s`, `60s`, `119s`, `120s`, `299s`, `300s`, `899s`, `900s`, `1200s`) with per-bucket count/type/duration aggregation.
  2. *Customizable Tab, Section Enum & Backward-Compatible `v5| -> v6|` Migration (`TST-WKO-043.2` — `WorkoutDetailTabsTest`, `WorkoutDetailTabsConfigFocusUiTest`, `ActivityCarriageSyncBarUiTest`, `AdvancedTuningAccordionTest`)*:
     • Verify 7-tab `DEFAULT_TABS` (`tab_pauses` at index 6), 17 `WorkoutDetailSectionType` entries (`PAUSES.toWorkoutSectionTypeOrNull() == null`), `v6|` serialization round-trip, `v1|`–`v5|` custom-layout migration preserving all user tabs/titles/sections while inserting `tab_pauses`, and `v6|` persistence of relocating `PAUSES` into another tab or deleting `tab_pauses`.
  3. *Auto-Hide When Empty & Section Relocation Visibility (`TST-WKO-043.3` — `WorkoutDetailPausesTabUiTest`)*:
     • Verify zero pauses hides `tab_pauses` from `PrimaryScrollableTabRow` and hides `PAUSES` when moved into another tab; non-empty explicit or retroactive pauses reveal `tab_pauses` and render `WorkoutPausesSection`.
  4. *Pauses Tab Compose UI, Chart Mode Switch & Chronological List (`TST-WKO-043.4` — `WorkoutDetailPausesTabUiTest`)*:
     • Verify Summary KPI values (total count, Auto/Manual breakdown shown for explicit pauses and omitted for retroactive `UNKNOWN` pauses, total paused time & `%`, min/median/avg/max), 7-bucket distribution chart (`<15s`..`>15m`) switching between `Count` and `Time` via `SingleChoiceSegmentedButtonRow`, short (`20s`) + long (`20m`) pauses clearly represented in separate buckets, and chronological pause list displaying start time, optional `LocalMetricFormatter` distance, duration, and pause type.
  5. *9-Locale Parity, `360dp` Stress Locales, Architecture Contracts & Live `emulator-5554` (`TST-WKO-043.5` — `WorkoutDetailPausesTabUiTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `emulator-5554`)*:
     • Verify 9/9 localization parity, centralized `TTColor` tokens, zero single-line wrapping/ellipsizing on `360dp` `de`/`pl` viewports, Light/Dark/AMOLED Compose snapshots, and live `emulator-5554` `en` & `de` Light & Dark screenshots (including scrolled chronological pause list) inspected via `read_file` with `0` crashes.

### TST-WKO-044: **TrackerService Main-Thread SQLite Offload, Durable Post-Processing, Finalizer Isolation & Coordinator/Alert Hardening** (`ATT-9943`) [Verified]
- **Requirement(s)**: `REQ-WKO-044` (`REQ-WKO-044.1`–`REQ-WKO-044.5`)
- **Component**: `TrackerService.java`, `WorkoutRepository.kt`, `WorkoutExportHeader.kt`, `MultisportLapSamplesRepositoryHelper.kt`, `MultisportLapCoordinator.kt`, `PostProcessingPendingStore.kt`, `WorkoutPostProcessingCoordinator.kt`, `MainActivityWithNavigation.kt`, `PostWorkoutFinalizer.kt`, `PostWorkoutPhysiologyRecomputer.kt`, `VehicleDrivingAlertManager.kt`, `VehicleDrivingAlertPlatformHelper.kt`, `VehicleDrivingStopTrimCoordinator.kt`, `TrackerServiceMainThreadSqlOffloadTest.kt`, `PostProcessingPendingStoreTest.kt`, `WorkoutPostProcessingCoordinatorTest.kt`, `PostWorkoutFinalizerTest.kt`, `PostWorkoutPhysiologyRecomputerTest.kt`, `MultisportLapCoordinatorTest.kt`, `VehicleDrivingAlertManagerTest.kt`, `VehicleDrivingStopTrimCoordinatorTest.kt`, `DetailedDesignParityContractTest.kt`
- **Jira**: `ATT-9943`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Verification Evidence**:
  - `TrackerServiceMainThreadSqlOffloadTest` (`5/5` PASS): `testReceiversAndSportAndResumeCallbacks_performZeroMainThreadSqliteIo_TST_WKO_044_1`, `testIsResumingStateGate_blocksUnseededOneHzTicksUntilSeedingFinishes_TST_WKO_044_1`, `testQueryLastFiniteAltitude_boundsScanTo300RowsAndSkipsNonFiniteTail_TST_WKO_044_1`, `testOnStartCommand_offloadsSqliteAndPreservesExplicitExtraIndoorOverride_TST_WKO_044_1`, `testApplyResumedState_liveReuseExecutorRejectionCompletesFutureExceptionally_TST_WKO_044_1`
  - `PostProcessingPendingStoreTest` (`7/7` PASS): `testPendingStore_roundTripAndCorruptKeyEviction_TST_WKO_044_2`, `testStartupRecovery_oneShotSkipsLiveOwnedEvictsOrphansAndPoisonPills_TST_WKO_044_2`, `testCancellationException_retainsDurablePendingEntry_TST_WKO_044_2`, `testSynchronousLaunchThrow_resetsIsDrainingAndStopsOrphanedFgs_TST_WKO_044_2`, `testArmedStageFalse_flagsWarningWhileDataOptionalHrvErtsFalseDoesNot_TST_WKO_044_2`, `testRecoveryOfCrashedH10Workout_preservesDeferredPhysiologyRecompute_TST_WKO_044_2`, `testStoreRmwRaces_savePreservesDeferredExportAndCompletePreventsResurrection_TST_WKO_044_2`
  - `PostWorkoutFinalizerTest` (`10/10` PASS, incl. `finalizeLiveSession_stage5FailureStillExecutesStage6MilestoneWithFallbackSport_TST_WKO_044_3`), `PostWorkoutPhysiologyRecomputerTest` (`5/5` PASS, incl. `recomputeAfterHrBackfill_preservesHrPeakCoordinatesAndFallsBackToExistingPosition_TST_WKO_044_3`, `computeAndPersistAerobicAndDynamics_sharedHelperPersistsEfficiencyAndDynamics_TST_WKO_044_3`)
  - `MultisportLapCoordinatorTest` (`14/14` PASS, incl. `emptySplitDuringActiveMultisportLeg_preservesAnchorAndLegMetadata_TST_WKO_044_4`, `asyncRapidUnnamedSplits_preserveImmutableStartUtcAndFifoOrder_TST_WKO_044_4`, `coordinatorEncapsulatesSqlBehindWorkoutRepository_TST_WKO_044_4`)
  - `VehicleDrivingAlertManagerTest` (`15/15` PASS, incl. `constructorWithServiceContext_retainsOnlyAppContextAndClosesOnStartFailure_TST_WKO_044_5`, `onTrackingStopped_releasesTtsAndStaleOnTtsInitializedDoesNotCorruptNewInstance_TST_WKO_044_5`, `ttsMonotonicUtteranceId_ignoresStaleCompletion_andRunsPlatformCallbacksLockFree_TST_WKO_044_5`, `configCollector_rethrowsCancellationExceptionWithoutWarning_TST_WKO_044_5`, `synchronousOnTtsInitSuccessInsideFactory_configuresTtsAndSpeaksQueuedPrompt_TST_WKO_044_5`), `VehicleDrivingStopTrimCoordinatorTest` (`8/8` PASS, incl. `executeTailTrim_logsWarningWhenRrDeletionThrowsAndStillReturnsApplied_TST_WKO_044_5`, `executeTailTrim_rethrowsCancellationExceptionFromRrDeletion_TST_WKO_044_5`)
  - Adjacent, dependent & contract suites: `auto_gate.py` 186 Android suites + 15 Python tests PASS (`0` fail, `0` skip), `:app:detekt` = `0` findings in ATT-9943 files, `:app:pmdMain` = `0` new findings, live `emulator-5554` smoke (`CRASH_LOG_LEN=0`, `ATT-9943_emulator_smoke.png` audited via `read_file`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9943/`.
- **Test Description**:
  1. *Zero Main-Thread SQLite I/O, Resume-Seeding Gate, FIFO Scheduling & Bounded Altitude Scan (`TST-WKO-044.1` — `TrackerServiceMainThreadSqlOffloadTest`, `TrackerServiceResumeTest`, `TrackerServiceLapTest`, `TrackerServiceWorkoutStartTest`)*:
     • Verify via Robolectric Main Looper / StrictMode disk-policy checks and thread-asserting repositories that `mLapSummaryReceiver.onReceive`, `recreateValuesWhenResuming()`, `applyResumedState()` (both live-reuse early-return AND cold-rehydrate paths), `mBanalConnection.onServiceConnected()`, `onStartCommand()`, `onSearchingFinished()`, and `onUserSelectedSportTypeChanged()` perform zero SQLite reads/writes on the Main Thread; verify `mIsResumingState` blocks unseeded 1-Hz ticks until `setInitialSensorValue` finishes; verify `SampleClockSynchronizer.enqueueAfterInit` FIFO ordering for `createNewLap()` and lap persistence; verify `WorkoutRepository.queryLastFiniteAltitude` issues `ORDER BY _id DESC LIMIT 300` without full-table scan and skips non-finite tail rows.
  2. *Durable `POST_PROCESSING_PENDING` Store, One-Shot Poison-Pill-Safe Recovery, Safe `isDraining`/FGS & Armed-Stage Warnings (`TST-WKO-044.2` — `PostProcessingPendingStoreTest`, `WorkoutPostProcessingCoordinatorTest`, `WorkoutRepositoryDeferredExportTest`, `MainActivityLifecycleTest`)*:
     • Verify `PostProcessingPendingStore` JSON round-trip and corrupt-key eviction in `loadAll()`; verify per-process one-shot `recoverPendingWorkouts(context)` skips live-process `markedInProcess`/`activeWorkouts`, deletes orphaned entries for missing workouts (`getBaseFileName`), evicts poison-pill entries after `MAX_RECOVERY_ATTEMPTS = 3`, and retains durable entry on `CancellationException`; verify 2-arg `deferExportIfPostProcessing` commits outside `stateLock`; verify synchronous `startForegroundHost`/`CoroutineScope.launch` throw resets `isDraining = false` AND stops foreground host under `hostLock`; verify armed-stage `false` (`H10`/`Verity`/`TailTrim`/`Physiology`) sets `hadWarning = true` while `HRV`/`ERTS == false` keeps `hadWarning = false`.
  3. *Independent Stage 6 Fault Isolation & Shared Physiology Helper Preserving HR Peak Coordinates (`TST-WKO-044.3` — `PostWorkoutFinalizerTest`, `PostWorkoutPhysiologyRecomputerTest`)*:
     • Verify Stage 5 exception still invokes Stage 6 `MilestoneAutoNamingManager.evaluateAndApplyMilestone` with fallback sport ID/type; verify `PostWorkoutPhysiologyRecomputer.recomputeAfterHrBackfill` preserves exact backfilled HR `MIN`/`MAX` sample `LatLng` (filtering `(0.0, 0.0)` null-island and falling back to `getExtremaPosition`), `updateExtremaValueInMemory` does not overwrite `minLatLng`/`maxLatLng` with `null`, and both Stage 3 and backfill delegate to `computeAndPersistAerobicAndDynamics`.
  4. *Pre-Mutation Empty-Split Guard, Immutable UTC & §2.5 Repository Encapsulation (`TST-WKO-044.4` — `MultisportLapCoordinatorTest`, `TrackerServiceMultisportMonotonicLapTest`, `ArchitectureConformanceContractTest`)*:
     • Verify empty `LAP_SUMMARY` (`lapTime=0, lapDistance=0.0`) leaves `currentLapStartAnchor`, `activeLegStartTimeUtc`, and `activeLegName` unmodified; verify rapid back-to-back unnamed laps pass immutable pre-mutation `resolvedStartUtc` through `enqueueAfterInit` without cross-thread clobber; verify `WorkoutRepository.applyMultisportTransitionLapWindows` preserves missing `LAP_NR` `ALTER TABLE`, dual `TIME_TOTAL`/`time` fallback, and strict monotonic `LAP_NR` upgrades; verify literally zero `WorkoutSamplesDatabaseManager`/`SQLiteDatabase` imports in `MultisportLapCoordinator.kt`.
  5. *`VehicleDrivingAlertManager` Hardening, RR Trim Logging & Contracts (`TST-WKO-044.5` — `VehicleDrivingAlertManagerTest`, `VehicleDrivingStopTrimCoordinatorTest`, `DetailedDesignParityContractTest`, `InterfaceSignatureDriftContractTest`, `:app:detekt`, `:app:pmdMain`, `emulator-5554`)*:
     • Verify zero `Service` context retained (including nullable `stopTrackingDispatcher`), `createAndStart` closing on `start()` failure, `CancellationException` rethrow in `configJob`, monotonic TTS utterance IDs ignoring stale `onDone(oldId)`, monotonic `ttsGeneration` ignoring stale `onTtsInitialized` after `onTrackingStopped()`, lock-free Binder IPC (including `configureTts` + `speak`), `executeTailTrim` logging RR deletion failure + rethrowing `CancellationException`, LoC caps (`TrackerService.java <= 3,220`, `WorkoutRepository.kt <= 5,117`, `MultisportLapCoordinator.kt < 800`, `VehicleDrivingAlertManager.kt < 800`), `:app:detekt` (`0`), `:app:pmdMain`, SWE.3 parity, and live `emulator-5554` smoke (`0` crashes).

---

### TST-WKO-045: **Cadence- and Movement-Aware Retroactive Pause Filtering Verification Suite** (`ATT-10559`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-WKO-045` (`REQ-WKO-045.1`–`REQ-WKO-045.3`)
- **Component**: `SampleGapPauseDetector.kt`, `WorkoutPauseModelsAndDetectorTest.kt`, `WorkoutPauseRepositoryTest.kt`
- **Jira**: `ATT-10559`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Localization Parity**: `N/A - 0 UI string changes`
- **Verification Evidence**:
  - `WorkoutPauseModelsAndDetectorTest` (`12/12` PASS, incl. `testSampleGapPauseDetector_smartRecordedGpxContinuousRun7To9s_emitsZeroPauses_TST_WKO_045_1`, `testSampleGapPauseDetector_smartRecordedGpx5sCadence_emitsZeroPauses_TST_WKO_045_1`, `testSampleGapPauseDetector_smartRecordedGpxWith120sWaterBreak_emitsSingle120sPause_TST_WKO_045_1`, `testSampleGapPauseDetector_smartRecordedHaversineFallbackWhenDistanceNull_TST_WKO_045_1`, `testSampleGapPauseDetector_standard1HzGenuine6To15sPause_detectedCleanly_TST_WKO_045_2`, `testSampleGapPauseDetector_explicitClockSplitAlwaysDetectedOnSparseCadence_TST_WKO_045_2`, `testSampleGapPauseDetector_edgeCasesZeroOneSamplesMissingCoordsAndStationaryJitter_TST_WKO_045_3`)
  - `WorkoutPauseStatisticsTest` (`6/6` PASS) & `WorkoutPauseRepositoryTest` (`6/6` PASS, incl. `testGetPausesForWorkout_sparseGpxFallbackSuppresses7To9sIntervalsAndKeepsWaterBreak_TST_WKO_045_1`) — `24/24` PASS (`0` failures, `0` skipped)
- **Test Description**:
  1. *Smart-Recorded Sparse GPX Stream & Genuine Stationary Break (`TST-WKO-045.1` — `WorkoutPauseModelsAndDetectorTest`, `WorkoutPauseRepositoryTest`)*:
     • Verify a smart-recorded `7–9 s` GPX stream with continuous running movement (`~3 m/s`, `21–27 m` per interval, `timeTotalSec == null` and equal `timeTotalSec == timeActiveSec`) yields `0` false pauses; verify a `7–9 s` stream with one `120 s` stationary water break (`0–5 m` displacement) emits strictly `1` `UNKNOWN` pause (`durationSec = 120`, exact raw wall-clock bounds), including repository fallback in `WorkoutPauseRepositoryTest` and geodesic Haversine fallback when `distanceM` is null.
  2. *1-Hz Pause Regression Parity & Explicit Clock-Split Precedence (`TST-WKO-045.2` — `WorkoutPauseModelsAndDetectorTest`)*:
     • Verify standard 1-Hz recordings with genuine `6–15 s` stationary or missing-coordinate gaps still detect pauses cleanly (`REQ-WKO-042.3`); verify explicit clock-split gaps (`deltaTotal - deltaActive > 0`) are always detected regardless of nominal cadence or movement.
  3. *Edge Cases & GPS Jitter Discrimination (`TST-WKO-045.3` — `WorkoutPauseModelsAndDetectorTest`)*:
     • Verify `0` and `1` samples return empty, missing coordinates/distance sanitize to `null` coordinates without crash, and `< 5 m` stationary GPS jitter over `7 s` emits a pause on a 1-Hz recording while returning `0` pauses on a `7–9 s` sparse recording.

---

### TST-WKO-046: **Workout List Prepend Scroll Retention & Post-Tracking Edit Dismissal Verification Suite** (`ATT-10871`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-WKO-046` (`REQ-WKO-046.1`–`REQ-WKO-046.3`)
- **Component**: `WorkoutTabsScreen.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutListScrollBehaviorUiTest.kt`
- **Jira**: `ATT-10871`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Localization Parity**: `N/A - 0 string changes`
- **Verification Evidence**:
  - `WorkoutListScrollBehaviorUiTest` (`4/4` PASS: `prependAtTop_underDateSort_keepsFirstVisibleItemIndexZeroAcrossTabs`, `postTrackingEditDismissal_afterAsyncPrepend_scrollsToTopAndCapturesScreenshot`, `postTrackingEditDismissal_whenStartedAtTop_doesNotShiftToSecondWorkout`, `manualMidListEdit_preservesScrollPositionOnClose_andScrolledPrependStaysAnchored`)
  - `WorkoutSummariesLowBatteryAlertUiTest` (`8/8` PASS), `WorkoutSummariesTabbedScreenTest` (`5/5` PASS), `CollapsingTabHeaderScaffoldTest` (`2/2` PASS) — `19/19` PASS (`0` fail, `0` skipped, `0` warnings on touched production files)
  - Live `emulator-5554` (`com.atrainingtracker.debug`, `PID=16995`, `CRASH_LOG=0`) + `Rule 8.5` PNGs audited via `read_file`
- **Test Description**:
  1. *Prepend While at Top Stays at Index 0 (`TST-WKO-046.1` — `WorkoutListScrollBehaviorUiTest`)*:
     • Given `WorkoutTabsScreen` under `WorkoutSortOrder.DATE` positioned at `firstVisibleItemIndex == 0` (`offset == 0`) with initial workouts `[W2, W1]`, when `[W3, W2, W1]` is emitted (prepending `W3` at index `0`), verify `LazyListState.firstVisibleItemIndex == 0` and `W3` is displayed at the top of the viewport across active and sibling tabs instead of shifting to index `1`.
  2. *Post-Tracking Edit Dismissal Scrolls to Index 0 (`TST-WKO-046.2` — `WorkoutListScrollBehaviorUiTest`)*:
     • Given `WorkoutSummariesTabbedScreen` launched with `WorkoutNavigationEvents.triggerEdit(W3.id)` (including when the list was scrolled down to `index > 0` before `EditWorkoutScreen` opened and `W3` was prepended asynchronously), when `EditWorkoutScreen` is dismissed/saved under `WorkoutSortOrder.DATE`, verify `LazyListState.firstVisibleItemIndex == 0` (and `allListState.firstVisibleItemIndex == 0`), displaying `W3` at the top, and `WorkoutNavigationEvents.navigateToEdit` is reset.
  3. *Manual Mid-List Edit & Scrolled Prepend Preserve Scroll Position (`TST-WKO-046.3` — `WorkoutListScrollBehaviorUiTest`)*:
     • Given the user scrolls down to `index > 0` and opens `EditWorkoutScreen` manually via card `onEditWorkout` (or receives a prepend while scrolled past `prevTopId`), when `EditWorkoutScreen` closes, verify the `LazyListState` preserves the user's scrolled position (`firstVisibleItemIndex > 0`) without jumping to `0`.

---

### TST-WKO-047: **Multi-Sport Training Load, Flame Icon, Hourly Rate & Secondary HR Load Verification Suite** (`ATT-10896`, `ATT-10906`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-WKO-047` (`REQ-WKO-047.1`–`REQ-WKO-047.5`)
- **Component**: `PowerPhysiologyCalculator.kt`, `TrainingLoadThresholdResolver.kt`, `BatchMetadataLoader.kt`, `WorkoutDataMapper.kt`, `WorkoutDetails.kt`, `TrainingLoadRow.kt`, `WorkoutSummaryCompact.kt`, `PowerPhysiologyCalculatorTest.kt`, `BatchMetadataLoaderTest.kt`, `WorkoutDataMapperTrainingLoadTest.kt`, `TrainingLoadWorkoutDetailsUiTest.kt`, `TranslationParityTest.kt`
- **Jira**: `ATT-10896`, `ATT-10906`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Localization Parity**: `9/9 locales (values*/strings_workout_details.xml: training_load_source_power, training_load_source_hr, training_load_source_rpe, training_load_primary_format, training_load_secondary_hr_format, training_load_per_hour_label, training_load_per_hour_format)`
- **Verification Evidence**:
  - `TrainingLoadWorkoutDetailsUiTest` (`7/7`: `computeTrainingLoadPerHour_coversPowerHrRpeAndDurationGuards_TST_WKO_047_4`, `workoutDetailsAndCompactCard_renderDualPowerHrSingleHrRpeAndOmitZeroLoad_TST_WKO_047_3`, `shortOrZeroDuration_gracefullyOmitsLoadPerHourColumn_TST_WKO_047_4`, `zeroLoadWorkout_cleanlyOmitsTrainingLoadRow_TST_WKO_047_3`, `stressLocaleDeDarkAndLightAt130FontScale_zeroOverflowZeroMidWordWrap_TST_WKO_047_5`, `stressLocalePlLightAt130FontScale_zeroOverflowZeroMidWordWrap_TST_WKO_047_5`, `allNineLocales_dualLoadAndLoadPerHourRenderWithoutClippingOrMidWordWrap_TST_WKO_047_5`), `WorkoutDetailsLayoutTest` (`9/9`), `WorkoutDetailsAndMetricUiTest` (`1/1`), `PowerMetricSlotResolutionTest` (`8/8`), `TranslationParityTest` (`12/12`) — `37/37` PASS (`0` fail, `0` skip); SHA-256 evidence bundle at `docs/engineering/test_evidence/tickets/ATT-10906/`
  - 3 `Rule 8.5` PNGs (`01_en_light_workout_details_and_compact.png`, `02_de_dark_130pct_360dp_dual_and_hr.png`, `03_pl_light_130pct_360dp_dual_power_hr.png`, all `<= 720px`, `141–202 KB`) audited via `read_file` against the 4-point Visual Self-Inspection Checklist.
- **Test Description**:
  1. *4-Tier Structured Load & Secondary HR Resolution (`TST-WKO-047.1` — `PowerPhysiologyCalculatorTest`)*:
     • Verify `resolveWorkoutTrainingLoadDetails()` across all 4 tiers (stored Power TSS, derived Power TSS, Banister `hrTSS` incl. 1h58m @ 142.2 bpm bike ride matching PMC, Session-RPE fallback), verifying `secondaryHrLoad` is populated strictly when `primarySource == POWER` with positive `hrTSS`, omitted when HR is absent or non-positive, returns `null` when resolved load is `<= 0.0`, and matches `resolveWorkoutTrainingLoad()` scalar output across every tier.
  2. *Sport- & Date-Specific Threshold Hydration & Single-vs-Batch Parity (`TST-WKO-047.2` — `BatchMetadataLoaderTest`, `WorkoutDataMapperTrainingLoadTest`)*:
     • Verify `BatchMetadataLoader` resolves historical sport-specific `HRmax`/`LTHR` + `HRrest` + `FTP` symmetrically between `loadForSingleWorkout` and `loadForSnapshots`, and `WorkoutDataMapper.fromSnapshot()` populates `WorkoutData.trainingLoad` for non-power bike rides, runs, dual Power+HR rides, RPE-only workouts, and omits it (`null`) for zero-load workouts while keeping `WorkoutData.tss` power-only.
  3. *Workout Summary, Compact Card, Flame Icon & Workout Details UI Rendering (`TST-WKO-047.3` — `TrainingLoadWorkoutDetailsUiTest`, `PowerMetricSlotResolutionTest`)*:
     • Verify `WorkoutDetails` (`TrainingLoadRow`) and `WorkoutSummaryCompact` render the outlined flame icon (`LocalFireDepartment`) visually distinct from the `Effizienz` heart icon, display localized `R.string.tss` (never `"TSS"`), primary load + localized source (`93 (HR)`, `112 (Power)`, `60 (RPE)`), dimmed secondary HR load alongside primary Power (`· (98 HR)`), deduplicate `PowerMetricSlot.TSS` when `trainingLoad != null`, and omit Training Load when `null`.
  4. *Hourly Training Load Rate Math, Guards & Balanced 2-Column Layout (`TST-WKO-047.4` — `TrainingLoadWorkoutDetailsUiTest`)*:
     • Verify `computeTrainingLoadPerHour(primaryLoad, activeTimeSec)` across Power, HR, and RPE sources (`95` / `7102 s` -> `48`, `112.4` / `7080 s` -> `57`, `100.0` / `3600 s` -> `100`, boundary `60 s` valid), verify omission for `activeTimeSec <= 0`, `< 60 s` (`59 s`), non-finite load, or `<= 0` rounded rate, and verify the right-hand `Load / h` column renders top-aligned beside Training Load in `WorkoutDetails` and is omitted when active duration is invalid.
  5. *9-Locale Parity, `de`/`pl` `360.dp @ 130%` Stress Check & Visual Verification (`TST-WKO-047.5` — `TranslationParityTest`, `TrainingLoadWorkoutDetailsUiTest`)*:
     • Verify `TranslationParityTest` passes across all 9 locales including `training_load_per_hour_label` & `training_load_per_hour_format`, and capture & visually inspect via `read_file` Light/Dark/`en`/`de`/`pl` `360.dp @ 130%` PNGs (`<= 720px`, `<= 250 KB`) showing `TrainingLoadRow` alongside sibling rows (`Zeit aktiv | Distanz`, `Hoch | Runter`, `Effizienz`) with zero clipping or mid-word wraps.

---

### TST-HRV-055: **Morning Check Bedtime & Wake-up Sleep Input, Smart Defaults, Health Connect Prefill & SQLite v4 Migration Suite** (`ATT-9971`, `ATT-10003`, `ATT-10902`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-HRV-055` (`REQ-HRV-055.1`–`REQ-HRV-055.5`)
- **Component**: `SleepInputMode.kt`, `SleepScheduleMath.kt`, `MorningHrvSleepCoordinator.kt`, `MorningHrvSleepComponents.kt`, `HrvReadinessDatabaseManager.kt`, `HrvReadinessEntry.kt`, `HrvReadinessRepository.kt`, `HealthConnectManager.kt`, `TuningPreferencesDefaults.kt`, `TuningPreferencesDataStore.kt`, `MorningCheckSection.kt`, `AdvancedTuningScreen.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvContextComponents.kt`, `MorningHrvCheckScreen.kt`, `AthleteProfileScreen.kt`, `values*/strings_hrv.xml`
- **Jira**: `ATT-9971`, `ATT-10003`, `ATT-10902`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: tuning_morning_sleep_input_mode_title, tuning_morning_sleep_input_mode_bedtime, tuning_morning_sleep_input_mode_slider, morning_hrv_sleep_bedtime_label, morning_hrv_sleep_wakeup_label, morning_hrv_sleep_step_minus_5m, morning_hrv_sleep_step_plus_5m, morning_hrv_sleep_picker_bedtime_title, morning_hrv_sleep_picker_wakeup_title, morning_hrv_sleep_summary_with_range, morning_hrv_sleep_summary_duration_only)`
- **Test Description**:
  1. *Pure-JVM Wrap-Around Math, Stepping, Rounding & Smart Default Fallback (`TST-HRV-055.1` — `SleepScheduleMathTest`, 5/5 PASS)*:
     • Verified `SleepScheduleMathTest#testComputeDurationMinutes_midnightWrapAndEqualTime_TST_HRV_055_1`, `testStepMinutes_wrapsCleanlyAcrossMidnight_TST_HRV_055_1`, `testRoundToNearest5Minutes_roundsAndWraps2358To0000_TST_HRV_055_1`, `testResolveSmartDefaultWakeMin_cutoff14hAndZeroGuards_TST_HRV_055_1`, and `testFormatters_hhmmDurationAndRange_TST_HRV_055_1`.
  2. *SQLite v3→v4 Migration, Cursor Symmetry & Schema Registry Parity (`TST-HRV-055.2` — `HrvReadinessDatabaseManagerTest` 16/16, `HrvReadinessEntryTest` 7/7, `DatabaseSchemaRegistryHrvTest` 3/3, `DatabaseSchemaRegistryParityContractTest` 2/2)*:
     • Verified `HrvReadinessDatabaseManagerTest#migrationV3ToV4_preservesHistoricalRowsAndMatchesFreshOnCreateSchema_TST_HRV_055_2`, `schemaUpgrade_v1ToV3_and_v2ToV3_matchOnCreateV3ExactParity_TST_HRV_049`, `HrvReadinessEntryTest#sleepBedtimeAndWake_roundTripSymmetricallyAndDefaultNullOnLegacyCursor_TST_HRV_055_2`, and v1..v4/v5 `DatabaseSchemaRegistry` parity.
  3. *Health Connect Session Extraction, DataStore Mode/Last-Sleep Persistence & ViewModel Precedence (`TST-HRV-055.3` — `HealthConnectSyncTest` 8/8, `MorningHrvSleepViewModelTest` 14/14, `MorningHrvCheckViewModelTest` 35/35, `MorningHrvAutoSaveAndWellnessDecouplingTest` 18/18)*:
     • Verified `HealthConnectSyncTest#testGetLastNightSleepSession_extractsBedtimeWakeAndDuration_TST_HRV_055_3`, `MorningHrvSleepViewModelTest#testSmartDefaults_beforeCutoffAfterCutoffAndOver14hFallback_TST_HRV_055_3`, `testHealthConnectPrefill_appliesWhenUneditedAndBlockedByManualEdit_TST_HRV_055_3`, `testHydratedTodayEntry_blocksSmartDefaultAndHcWithoutBindingHrvRow_TST_HRV_055_3`, `testSameDayHydration_durationSliderModeRestoresStoredDurationAndBlocksHcAndSmartDefault_TST_HRV_055_3`, `testSaveBedtimeWakePersistsColumnsAndLastSleepTimes_unclobberedBySaveTuningConfig_TST_HRV_055_3`, `testSwitchToDurationSlider_nullsBedtimeWakeOnExistingRowAndSkipsLastSleepSave_TST_HRV_055_3`, `testDurationSliderMode_preservesDefault450At0100AcrossBothEmissionOrderings_TST_HRV_055_3`, `testSaveStandaloneWellness_persistsLastSleepTimesBeforeReturningWithoutExtraAdvance_TST_HRV_055_3`, and `testSleepPrefillAndSmartDefault_keepHasUserEditedWellnessFalseUntilManualEdit_TST_HRV_055_3`.
  4. *Compose UI Steppers, `AppModalBottomSheet` M3 `TimePicker`, Settings Toggle, Summary Range & `Rule 8.5` Multi-Surface Audit (`TST-HRV-055.4` — `MorningHrvSleepUiTest` 7/7, `MorningHrvCheckScreenTest` 27/27, `MorningHrvAutoSaveScreenTest` 7/7, `MorningCheckCutoffScreenshotTest` 2/2)*:
     • Verified `MorningHrvSleepUiTest#testBedtimeWakeSteppersAndAppModalBottomSheetTimePicker_TST_HRV_055_4`, `testDurationSliderModeAndOutOfRangeCoercion_TST_HRV_055_4`, `testResultAndHistorySummaryRangeDisplay_andCaptureLightDarkPngs_TST_HRV_055_4`, `testMorningCheckSection_subordinateToggleAndStressLocales360dp_TST_HRV_055_4`, `testStressLocales360dpFontScale1_3_settingsAndBedtimeSteppers_TST_HRV_055_4`, `testSleepTimePickerBottomSheet_rendersLightPng_TST_HRV_055_4`, and `testSleepTimePickerBottomSheet_rendersDarkPng_TST_HRV_055_4`.
  5. *9-Locale Parity, Architecture Contracts & Live `emulator-5554` Verification (`TST-HRV-055.5` — `TranslationParityTest` 12/12, `ArchitectureConformanceContractTest` 14/14, `ChipRowWrappingAuditContractTest` 4/4, `:app:detekt` 0 issues, live `emulator-5554`)*:
     • Verified 158/158 unit/UI/migration/contract tests across 16 suites, 0 Detekt issues, `9/9` locale parity in `values*/strings_hrv.xml`, and live `emulator-5554` verification of expanded `MorningCheckSection`, scrolled below-the-fold Morning Check with live `03:28 → 03:30` smart default, and full `AppModalBottomSheet` M3 `TimePicker` (`CRASH_LOG_LEN=0`, 6 PNGs audited via `read_file`).

---

### TST-HRV-056: **Fitness & Physiology Wellness Tab, 3-Lane Morning Wellness Chart & 9-Locale Stress Verification Suite** (`ATT-9952`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-HRV-056` (`REQ-HRV-056.1`–`REQ-HRV-056.5`)
- **Component**: `MorningWellnessTrendModel.kt`, `MorningWellnessTrendChart.kt`, `MorningWellnessTrendCard.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `ATrainingTrackerApp.kt`, `Color.kt`, `values*/strings_hrv.xml`
- **Jira**: `ATT-9952`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: fitness_tab_wellness, wellness_log_morning_cta, wellness_trend_title, wellness_trend_subtitle, wellness_range_7d, wellness_range_14d, wellness_range_28d, wellness_lane_sleep, wellness_lane_ratings, wellness_lane_tags, wellness_legend_sleep_duration, wellness_legend_sleep_target, wellness_legend_sleep_quality, wellness_legend_morning_feeling, wellness_legend_muscle_soreness, wellness_legend_alcohol_scale, wellness_readout_no_entry, wellness_readout_score_fmt, wellness_readout_scrub_hint, wellness_empty_onboarding_title, wellness_empty_onboarding_desc, wellness_empty_window_title, wellness_empty_window_desc)`
- **Test Description**:
  1. *Dedicated Wellness Tab Ordering & Isolated ViewModel State (`TST-HRV-056.1` — `AthleteProfileContractAndLocalizationTest` 8/8, `AthleteProfileViewModelHrvTest` 6/6, `AthleteProfileTabFlowIsolationTest` 4/4)*:
     • Verified `AthleteProfileContractAndLocalizationTest#resolveFitnessHubTabs resolves exact tab ordering and conditional presence for all permutations (REQ-UI-513_4, REQ-SET-138_2, REQ-HRV-056_1, TST-UI-513_3a)` places `R.string.fitness_tab_wellness` immediately after `R.string.fitness_tab_hrv` across all 8 permutations; verified `AthleteProfileViewModelHrvTest#testWellnessState_projectsPureWellnessEntriesAndSwitchesTimeRange_TST_HRV_056_1` projects pure-wellness entries without HRV and switches `7d/14d/28d`; verified `AthleteProfileTabFlowIsolationTest` confirms zero cross-tab PMC recomputation.
  2. *7d / 14d / 28d Calendar Grid, X-Axis Ticks & Segmented Range Switching (`TST-HRV-056.2` — `MorningWellnessTrendProjectorTest` 6/6, `MorningWellnessTrendUiTest` 5/5)*:
     • Verified `MorningWellnessTrendProjectorTest#buildSeries generates exact 7d, 14d, and 28d calendar slots with sparse gaps (TST-HRV-056_2, TST-HRV-056_3)` and `slot hit-testing, X-axis ticks, and dynamic sleep Y-axis ceiling behave cleanly (TST-HRV-056_2, TST-HRV-056_4)` (`7/14/28` slots, evenly spaced X-axis ticks `[0,2,4,6]`, `[0,4,8,13]`, `[0,9,18,27]`, dynamic sleep ceiling `10h -> 12h`); verified `MorningWellnessTrendUiTest#Wellness tab renders in AthleteProfileContent and switches 7d, 14d, 28d cleanly (TST-HRV-056_1, TST-HRV-056_2)`.
  3. *Settings-Driven Filtering, Pure-Wellness Support & Daily Deduplication (`TST-HRV-056.3` — `MorningWellnessTrendProjectorTest`, `MorningWellnessTrendUiTest`)*:
     • Verified `MorningWellnessTrendProjectorTest#pure wellness entries without HRV sensor fields are projected and detected (TST-HRV-056_3)`, `settings visibility filters disabled lanes and metrics out cleanly (TST-HRV-056_3)`, and `daily deduplication prefers primary wellness entry over HRV-only stub on same day (TST-HRV-056_3)`; verified `MorningWellnessTrendUiTest#settings filtering hides disabled lanes and sparse pure-wellness renders cleanly without HRV (TST-HRV-056_3)`.
  4. *Quantified Alcohol `1..4+`, Context Tags, Unified Upward-Is-Better Muscle Feel & Tap/Scrub Readout Header (`TST-HRV-056.4`, refined in `ATT-10009` — `MorningWellnessTrendProjectorTest` 7/7, `MorningWellnessTrendUiTest` 6/6)*:
     • Verified `MorningWellnessTrendProjectorTest#alcohol portion counts 1 to 4+ and legacy Alcohol map to mild, moderate, high tiers (TST-HRV-056_4)` (`Alcohol`, `Alcohol:1..4+`, `Sick`, `Travel`, `Rest`) and `MorningWellnessTrendProjectorTest#muscleFeel projects upward-is-better with legacy soreness inversion (TST-HRV-056_3, TST-HRV-056_4)` (`muscle_soreness_1_5 = 1 -> muscleFeel1To5 = 5`, `5 -> 1`); verified `MorningWellnessTrendUiTest#tap and scrub updates day readout header with bedtime-wake range, scores, and context tags (TST-HRV-056_4)` and `MorningWellnessTrendUiTest#wellness trend card displays Muscle Feel 5_5 for soreness 1 and 1_5 for soreness 5 (ATT-10009, TST-HRV-056_4)`.
  5. *9-Locale Parity, Theme Color Audit, Stress-Locale `360.dp @ 1.3x` & Live `emulator-5554` Verification (`TST-HRV-056.5` — `TranslationParityTest` 12/12, `ThemeColorCentralizationAuditTest` 5/5, `ArchitectureConformanceContractTest` 14/14, `MorningWellnessTrendUiTest`, `:app:detekt` 0 issues, live `emulator-5554`)*:
     • Verified `60/60` PASS (`0` fail, `0` skip) across all 8 suites + `:app:detekt` (`0` issues); verified `MorningWellnessTrendUiTest#stress locales de, pl, es, fr at 360dp and 1_3x font scale have zero mid-word wrapping (TST-HRV-056_5)` and `dark theme 28d capture verifies high-contrast dark palette on 360dp portrait (TST-HRV-056_5)`; verified live `emulator-5554` (`Pixel_8_Android_15`) install, pure-wellness DB seeding, navigation to *Fitness & Physiology -> Wellness*, `7d/14d/28d` switching, `CRASH_COUNT=0 MAIN_FATAL=0`, and `read_file` visual inspection of all 9 PNG screenshots in `docs/engineering/test_evidence/tickets/ATT-9952/screenshots/`.

---

### TST-HRV-057: **HRV Readiness Trend Optional Morning Resting HR (RHR) Overlay, Secondary `bpm` Y-Axis, Persisted Preference & 9-Locale Stress Verification Suite** (`ATT-10042`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-HRV-057` (`REQ-HRV-057.1`–`REQ-HRV-057.4`)
- **Component**: `HrvReadinessTrendMath.kt`, `HrvReadinessTrendCanvas.kt`, `HrvReadinessTrendCard.kt`, `HrvReadinessTrendChart.kt`, `SettingsDataStore.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `MorningHrvHistoryEditDialog.kt`, `values*/strings_hrv.xml`
- **Jira**: `ATT-10042`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: hrv_readiness_trend_title_with_rhr, hrv_readiness_toggle_resting_hr, hrv_readiness_rhr_axis_unit)`
- **Test Description**:
  1. *RHR Propagation, Posture/Modality Isolation, Integer Nice-Step Axis & `ATT-9909` Geometry Invariance (`HrvReadinessTrendMathTest` 24/24)*:
     • Verified `HrvReadinessTrendMathTest#testCalculateTrendSeries_propagatesRestingHrBpmWithPostureAndModalityIsolation_TST_HRV_057` (positive `restingHrBpm` propagation, `0`/missing normalization to `null`, ECG vs. Optical-PPI & posture cohort isolation), `HrvReadinessTrendMathTest#testComputeRhrYAxisSpec_uniqueIntegerNiceStepTicksAcrossNarrowWideSingleAndOutlierSpans_TST_HRV_057` (null on empty, single-day, narrow `47..56`, wide `42..88`, Rule 48 IQR clamping on `140 bpm` outlier), and `HrvReadinessTrendMathTest#testRestingHrDayDAlignment_preservesHalfDayTrainingLoadGeometryAndRightPadInvariance_TST_HRV_057` (Day `D` RHR alignment, `D + 0.5` load centering, trailing clearance, synchronized `resolveHrvCanvasRightPadDp`).
  2. *Persisted Preference & Reactive ViewModel State (`AthleteProfileViewModelHrvTest` 12/12)*:
     • Verified `AthleteProfileViewModelHrvTest#testHrvPostureAndMetricModeSelection` (default `false`, toggle updates `uiState`/`hrvUiState` and invokes `SettingsDataStore.setHrvTrendShowRestingHr`) and `AthleteProfileViewModelHrvTest#testHrvRestingHrPreference_restoresPersistedStateFromSettingsDataStore_TST_HRV_057` (restores persisted `true` from `hrvTrendShowRestingHrFlow` on startup and writes back on toggle).
  3. *Behavioral Compose UI Toggle, Dynamic Title, Legend Swatch, Scrub Tooltip, Light/Dark/AMOLED & `360.dp @ 1.3x` Stress-Locale Bitmaps (`HrvReadinessTrendCardUiTest` 8/8, `HrvReadinessTrendCardTest` 2/2, `TranslationParityTest` 12/12)*:
     • Verified `HrvReadinessTrendCardUiTest#testHrvReadinessTrendCard_restingHrToggleUpdatesTitleLegendAndScrubTooltipInEnDeEs_TST_HRV_057`, `HrvReadinessTrendCardUiTest#testHrvReadinessTrendCard_restingHrStressLocales360dpFontScale1_3EnDePlNoClipping_TST_HRV_057`, and `HrvReadinessTrendCardUiTest#testHrvReadinessTrendCard_rendersRhrPixelsAndCaptures360dpStressLocaleBitmaps_TST_HRV_057` (visible RHR overlay pixels on Light EN/DE/PL, Dark DE, AMOLED DE, RHR OFF vs. ON pixel delta, zero mid-word wrapping, zero clipping); verified `9/9` locale parity in `HrvReadinessTrendCardTest` & `TranslationParityTest` (`12/12`).
  4. *Static Hygiene, Reclaimed Width & Weekend Shading Verification (`ATT-10072`), Live `emulator-5554` Verification & `Rule 8.5` Visual Inspection*:
     • Verified `58/58` targeted/UI/parity PASS (`ATT-10042`), `:app:detekt` `0` issues, `0` Kotlin compiler warnings on touched files, live `emulator-5554` (`Pixel_8_Android_15`) install + seeded `HrvReadiness.db` + deterministic `uiautomator` toggle `OFF -> ON` + `am force-stop` cold-restart persistence verification (`CRASH_LOG_LEN=0`), and `read_file` visual inspection of all 9 PNGs under `docs/engineering/test_evidence/tickets/ATT-10042/screenshots/`.
     • Extended in `ATT-10072`: verified `HrvReadinessTrendMathTest#testComputeHrvWeekendBands_shadesSatSunClampedToPlotAcrossMonthYearAndMultiWeekSpans_TST_HRV_057` (pure weekday empty, Sat–Fri PO span enclosing Sat/Sun `D + 0.5` load bars, Sunday-start clamping to `plotLeft`, month/year-crossing & multi-week spans, single-day Sat/Wed), `testRestingHrDayDAlignment_preservesHalfDayTrainingLoadGeometryAndRightPadInvariance_TST_HRV_057` (reclaimed `resolveHrvCanvasLeftPadDp` / `resolveHrvCanvasRightPadDp` at `1.0x`/`1.3x`), and `HrvReadinessTrendCardUiTest#testHrvReadinessTrendCard_reclaimsHorizontalWidthAndPaintsWeekendShadingAcrossThemes_TST_HRV_057` (flush CTA-to-card edge alignment, reclaimed canvas width, Light/Dark/AMOLED weekend pixel shading, and `Rule 8.5` `read_file` audit of 8 PNGs across `412.dp @ 1.0x` and `360.dp @ 1.3x` `en`/`de`/`pl` under `docs/engineering/test_evidence/tickets/ATT-10072/screenshots/`).

---

### TST-HRV-058: **Morning HRV Check Done -> Athlete Profile HRV & Readiness Semantic Tab Navigation Suite** (`ATT-10430`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-HRV-058` (`REQ-HRV-058.1`–`REQ-HRV-058.4`)
- **Component**: `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `AthleteProfileScreen.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvActionComponents.kt`, `NavRoutesClusterTest.kt`, `AthleteProfileSemanticTabNavigationTest.kt`
- **Jira**: `ATT-10430`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `N/A - no UI strings (reuses existing 9-locale fitness_tab_hrv and morning_hrv_pinned_btn_done)`
- **Test Description**:
  1. *Semantic Route Building & Drawer Mapping (`TST-HRV-058.1`)*: Verified `NavRoutesClusterTest#testAthleteProfileRoute_parameterizedAndDrawerMapping_TST_HRV_058_1` (`6/6` PASS: bare `NavRoutes.athleteProfile()`, `"athlete_profile?tab=hrv"`, `ATHLETE_PROFILE_PATTERN`, `fromDrawerItemId`, and `toDrawerItemId`).
  2. *Semantic `"hrv"` Tab Resolution Across All 8 Conditional Permutations, Async `hasLoadedTuningConfig` Hydration, Manual Switch Preservation, Rotation Restoration & `singleTop` Re-Navigation (`TST-HRV-058.2`)*: Verified `AthleteProfileSemanticTabNavigationTest#resolveFitnessHubTabIndex_selectsHrvSemanticallyAcrossAllEightConditionalTabPermutations`, `AthleteProfileSemanticTabNavigationTest#athleteProfileContent_semanticHrvTab_survivesAsyncConditionalTabArrivalWithoutOverridingManualSwitch`, `AthleteProfileSemanticTabNavigationTest#athleteProfileContent_semanticHrvTab_survivesAsyncTuningHydrationPrependingPmc_whileNullTabLandsOnPmc`, `AthleteProfileSemanticTabNavigationTest#athleteProfileContent_nullSemanticTab_preservesAtt10431PmcLandingOnAsyncTuningHydration`, `AthleteProfileSemanticTabNavigationTest#athleteProfileContent_singleTopRepeatedHrvNavigationRequest_switchesBackFromManualTab`, `AthleteProfileSemanticTabNavigationTest#athleteProfileContent_stateRestorationAfterManualTabSwitch_preservesManualTabWithoutSnappingToHrv`, and `AthleteProfileSemanticTabNavigationTest#captureRule85_hrvDoneAndAthleteProfileHrvTabLightDarkScreenshot_ATT_10430` alongside `AthleteProfileContractAndLocalizationTest` (`8/8`) and `AthleteMmpCurveCardTest` (`12/12`).
  3. *Post-Flush Done Navigation & Backstack Pop Behavior (`TST-HRV-058.3`)*: Verified `AthleteProfileSemanticTabNavigationTest#navHost_morningHrvDone_fromStartAndFromAthleteProfile_popsMorningHrvAndAvoidsDuplicates` and `AthleteProfileSemanticTabNavigationTest#morningHrvCheckScreen_wiresDoneToHrvEvaluationViaViewModelFlush_andSeparatesTopBarBackAndDiscard` alongside `MorningHrvAutoSaveAndWellnessDecouplingTest` (`16/16`, including `testOnDoneClicked_flushesUnsavedWellnessEditsBeforePopAndGuardsDoubleTap_TST_PER_040_5`), `MorningHrvAutoSaveScreenTest` (`7/7`), `MorningHrvLayoutStabilityUiTest` (`15/15`), `ATrainingTrackerAppNavigationTest` (`5/5`), and `SingleActivityNavigationTest` (`16/16`).
  4. *Back, Discard, Pure Wellness Preservation & Live Emulator Smoke (`TST-HRV-058.4`)*: Verified `AthleteProfileSemanticTabNavigationTest#morningHrvCheckScreen_pureWellnessModeSaveWellness_staysOnScreenWithoutNavigating`, `AthleteProfileSemanticTabNavigationTest#hrvOnlyCompletedDiscardAndDoneButtons_stressLocales360dpFontScale1_3_singleLineNoOverflow`, `MorningHrvCheckScreenTest` (`27/27`), `ArchitectureConformanceContractTest` (`15/15`), `:app:detekt` (`0` issues), live `emulator-5554` (`Pixel_8_Android_15`) install + Drawer -> Fitness & Physiology -> HRV & Readiness -> Measure Morning HRV -> Back (`APP_PID=13001`, `CRASHES=NONE`), and `Rule 8.5` `read_file` audit of 3 PNGs under `docs/engineering/test_evidence/tickets/ATT-10430/screenshots/`.

---

### TST-HRV-059: **Prominent Done (Fertig) CTAs in Unified Morning HRV Check Verification Suite** (`ATT-10448`) [Verified]
- **Target Release**: `V5.0.0`
- **Requirement(s)**: `REQ-HRV-059` (`REQ-HRV-059.1`–`REQ-HRV-059.3`)
- **Component**: `MorningHrvCheckScreen.kt`, `MorningHrvActionComponents.kt`, `MorningHrvCheckScreenTest.kt`, `MorningHrvAutoSaveScreenTest.kt`, `MorningHrvLayoutStabilityUiTest.kt`, `MorningHrvAutoSaveAndWellnessDecouplingTest.kt`, `AthleteProfileSemanticTabNavigationTest.kt`
- **Jira**: `ATT-10448`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Localization Parity**: `N/A - no UI strings (reuses existing 9-locale morning_hrv_pinned_btn_done)`
- **Test Description**:
  1. *Dual Prominent Done CTA Placement, Ordering, Touch Height & Multi-Locale Stress Checks (`TST-HRV-059.1`)*: Verified `MorningHrvCheckScreenTest#testUnifiedCompletedSaved_rendersProminentDoneNearResultAndBottomOfWellness_TST_HRV_059_1`, `MorningHrvCheckScreenTest#testUnifiedProminentDoneCtas_stressLocales360dpFontScale1_3_singleLineNoOverflow_TST_HRV_059_1`, `MorningHrvCheckScreenTest#testCaptureUnifiedCompletedProminentDoneTopLightDarkDe_ATT_10448`, and `MorningHrvCheckScreenTest#testCaptureUnifiedCompletedProminentDoneBottomLightDarkDe_ATT_10448` (`33/33` PASS) alongside `MorningHrvLayoutStabilityUiTest` (`15/15` PASS, verifying single-line non-overflow across `morning_hrv_pinned_done_button`, `morning_hrv_result_done_button`, and `morning_hrv_wellness_done_button` at `360.dp @ 1.0x/1.3x` in `en`/`de`/`pl`/`es`/`fr` and `<= 1 dp` scroll stability across all 5 phases) and `MorningHrvAutoSaveScreenTest` (`7/7` PASS).
  2. *Shared Post-Flush Done Dispatch & Concurrent Tap Safety (`TST-HRV-059.2`)*: Verified `MorningHrvCheckScreenTest#testUnifiedProminentDoneCtas_dispatchViewModelOnDoneClickedToHrvEvaluation_TST_HRV_059_2` and `MorningHrvAutoSaveAndWellnessDecouplingTest#testOnDoneClicked_crossCtaConcurrentTrigger_flushesWellnessOnceAndNavigatesOnce_TST_HRV_059_2` (`17/17` PASS) alongside `AthleteProfileSemanticTabNavigationTest` (`11/11` PASS) confirming both prominent Done CTAs flush unsaved Sleep & Wellness edits in-place before invoking `onDoneNavigateToHrvEvaluation` once with concurrent cross-CTA double-tap protection.
  3. *Warning Emphasis, Active-Phase Gating, Non-Unified Mode Preservation & Visual/Emulator Verification (`TST-HRV-059.3`)*: Verified `MorningHrvCheckScreenTest#testUnifiedProminentDoneCtas_hiddenInActiveUnsavedWarningPureWellnessAndHrvOnly_TST_HRV_059_3`, `MorningHrvCompactHeaderAndPinnedBarUiTest` (`6/6` PASS), `ArchitectureConformanceContractTest` (`15/15` PASS), `:app:detekt` (`0` issues), live `emulator-5554` (`Pixel_8_Android_15`) install + Drawer -> Fitness & Physiology -> HRV & Readiness -> Measure Morning HRV + scroll (`APP_PID=6881`, `CRASHES=NONE`), and `Rule 8.5` `read_file` visual inspection of all 4 PNGs under `docs/engineering/test_evidence/tickets/ATT-10448/screenshots/`.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-TST-PERIODS` work-product control header and Change History. |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8710`) | `ATT-8710` | Added `TST-HRV-044` [Planned] covering DFA alpha 1 zone math, Compose UI rendering, Rule 8.5 Light/Dark PNGs, and scatter threshold parity. |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8710`) | `ATT-8710` | Integrated `TST-HRV-044` [Verified] post-`ATT-8206` (`v1.0.1`) shard reconciliation. |
| `1.0.3` | 2026-11-18 | AI Agent (`ATT-8080`) | `ATT-8080` | Added and verified (`[Verified]`) `TST-PER-052` for `ATT-8080` multi-source tracks, elevation/speed/slope overlays, and per-chart visibility toggles. |
| `1.0.4` | 2026-11-18 | AI Agent (`ATT-8916`, `--as agent1`) | `ATT-8916` | Added `TST-PER-053` (`[Planned]`, `.1`–`.5`) covering pure-JVM coalescing, pre-decimation DB extraction, dual ViewModel propagation, behavioral `createComposeRule()` UI, and contract parity. |
| `1.0.5` | 2026-11-18 | AI Agent (`ATT-8916`, `--as agent1`) | `ATT-8916` | Promoted `TST-PER-053` to `[Implemented]` with all 5 verification tiers green (`102/102` tests) and `Rule 8.5` PNG (`ATT-8916_carriage_timeline.png`) verified. |
| `1.0.6` | 2026-11-18 | AI Agent (`ATT-8916`, `--as agent1`) | `ATT-8916` | Promoted `TST-PER-053` to `[Verified]` following Stage 5 targeted unit/contract/Compose verification, `emulator-5554` smoke launch, and governance parity check. |
| `1.0.7` | 2026-11-19 | Lane A Flash (`ATT-8324`, `--as agent1`) | `ATT-8324` | Updated `Component`, metadata (`Priority`/`Type`/`Verification Method`), and executable `Test Description` contracts for all 14 legacy Aftermath/Periods specs (`TST-PERF-001..010`, `TST-PER-009`, `TST-PER-010`, `TST-PER-012`, `TST-PER-017`) while keeping `[Implemented]` status pending Stage 4/5 execution. |
| `1.0.8` | 2026-11-19 | Lane A Flash (`ATT-8324`, `--as agent1`) | `ATT-8324` | Promoted all 14 Aftermath/Periods test specs (`TST-PERF-001..010`, `TST-PER-009`, `TST-PER-010`, `TST-PER-012`, `TST-PER-017`) to `[Verified]` reusing Gate 4 verified evidence (`Rule 7.5`: `93/93 PASS` across 12 suites, `0` `app/` edits since Gate 4 `3fc8ccf6`). |
| `1.0.9` | 2026-11-19 | Lane A Flash (`ATT-8324`, `--as agent1`) | `ATT-8324` | Stage 6 Bounce 1/3 heal: aligned `TST-PERF-001` card vertex budget to `<= 2,000` (`MAX_CARD_MINI_MAP_VERTICES`) and added `ProgressBarRangeInfo` (`1.0f` vs `0.45f`) Compose assertions in `PeriodsProgressAndEmptyStateUiTest` matching `TST-PERF-006`. |
| `1.0.10` | 2026-11-19 | Lane B Author (`ATT-8846`, `--as agent1`) | `ATT-8846` | Added `TST-HRV-045` (`[Planned]`, `.1`–`.5`) covering parameterized `NavRoutes.morningHrv`, `MorningHrvCheckContent` `forceFullHrv` override/regression, Rule 8.5 Light/Dark PNG, `emulator-5554` verification, and architecture contracts. |
| `1.0.11` | 2026-11-19 | Lane B Author (`ATT-8846`, `--as agent1`) | `ATT-8846` | Promoted `TST-HRV-045` to `[Implemented]` with `MorningHrvCheckScreenTest` `10/10`, `SingleActivityNavigationTest` `16/16`, `ArchitectureConformanceContractTest` `11/11`, `SourceTextReadingAuditContractTest` `6/6` PASS, and Rule 8.5 Light/Dark PNG (`ATT-8846_morning_hrv_force_full.png`) inspected. |
| `1.0.12` | 2026-11-19 | Lane B Author (`ATT-8846`, `--as agent1`) | `ATT-8846` | Promoted `TST-HRV-045` to `[Verified]` in Stage 5 reusing Gate 4 `43/43 PASS` evidence (`Rule 7.5`, `0` `app/` code drift since `c7c6cc76`), Rule 8.5 PNG certification, and governance parity check atop `6927b2f8`. |
| `1.0.13` | 2026-11-19 | Lane B Author (`ATT-8953`, `--as agent1`) | `ATT-8953` | Added `TST-HRV-046` (`[Planned]`, `.1`–`.5`) for inverted DFA alpha 1 Y-axis unit math, portrait+landscape spatial pixel verification, Rule 8.5 Light/Dark PNG, and architecture contracts; reconciled `TST-HRV-044.1` top/bottom band order. |
| `1.0.14` | 2026-11-19 | Lane B Author (`ATT-8953`, `--as agent1`) | `ATT-8953` | Promoted `TST-HRV-046` to `[Implemented]` with 100% PASS across all 8 suites (`56/56`) and Rule 8.5 Light/Dark PNG (`ATT-8953_dfa_a1_inverted_yaxis.png`) inspected. |
| `1.0.15` | 2026-11-19 | Lane B Author (`ATT-8953`, `--as agent1`) | `ATT-8953` | Promoted `TST-HRV-046` to `[Verified]` in Stage 5 reusing Gate 4 verified `56/56 PASS` evidence across all 8 suites (`Rule 7.5`, `0` `app/` code drift since `c152801d`), Rule 8.5 PNG certification, and governance sync atop `2d7f1489`. |
| `1.0.16` | 2026-11-19 | Lane B Author (`ATT-9171`, `--as agent1`) | `ATT-9171` | Added `TST-HRV-047` (`[Planned]`, `.1`–`.4`) covering dynamic rMSSD bounds/outlier guard/label unit tests, portrait & landscape spatial spread, Rule 8.5 Light/Dark PNG, and architecture contracts. |
| `1.0.17` | 2026-11-19 | Lane B Author (`ATT-9171`, `--as agent1`) | `ATT-9171` | Promoted `TST-HRV-047` to `[Implemented]` with 100% PASS across all 7 targeted/contract suites (`59/59`) and Rule 8.5 Light/Dark PNG (`ATT-9171_rmssd_dynamic_yaxis.png`) inspected. |
| `1.0.18` | 2026-11-19 | Lane B Author (`ATT-9171`, `--as agent1`) | `ATT-9171` | Promoted `TST-HRV-047` to `[Verified]` in Stage 5 reusing Gate 4 verified `59/59 PASS` evidence across all 7 suites (`Rule 7.5`, `0` `app/` code drift since `c2979843`), Rule 8.5 PNG certification, and governance sync. |
| `1.0.19` | 2026-11-20 | Lane B Author (`ATT-9160`, `--as agent1`) | `ATT-9160` | Added `TST-HRV-048` (`[Planned]`, `.1`–`.4`) covering 1:1 input artifact/gap metadata, idempotent delta DB persistence, 180s causal filter context & phase-aligned reconciliation, and unified artifact gate thresholds. |
| `1.0.20` | 2026-11-20 | Lane B Author (`ATT-9160`, `--as agent1`) | `ATT-9160` | Promoted `TST-HRV-048` to `[Implemented]` with 100% PASS across all 10 unit/DB/golden/contract test suites and static `TST-HRV-048` code tag verification. |
| `1.0.21` | 2026-11-20 | Lane B Author (`ATT-9160`, `--as agent1`) | `ATT-9160` | Promoted `TST-HRV-048` to `[Verified]` in Stage 5 reusing Gate 4 verified `76/76 PASS` evidence across all 10 suites (`Rule 7.5`, `0` `app/` code drift since `f6f7bb41`), clean-checkout `TST-HRV-048` traceability parity, and governance sync. |
| `1.0.22` | 2026-11-20 | Lane B Author (`ATT-9177`, `--as agent1`) | `ATT-9177` | Added `TST-HRV-049` (`[Planned]`, `.1`–`.4`) covering `@JvmOverloads` optical PPI contract & signal quality mode, non-sticky Morning HRV optical UX/Rule 8.5 PNG/9-locale parity, SQLite v2->v3 `.attbackup` & primary isolation, and SWC baseline isolation with `SingleChoiceSegmentedButtonRow` trend selector. |
| `1.0.23` | 2026-11-20 | Lane B Author (`ATT-9177`, `--as agent1`) | `ATT-9177` | Promoted `TST-HRV-049` to `[Implemented]` with `133/133 PASS` across all 16 targeted/contract/localization/UI suites, static `TST-HRV-049` code tag verification, and Rule 8.5 Light/Dark PNG (`ATT-9177_morning_hrv_optical_ppi.png`) inspected. |
| `1.0.24` | 2026-11-20 | Lane B Author (`ATT-9177`, `--as agent1`) | `ATT-9177` | Promoted `TST-HRV-049` to `[Verified]` in Stage 5 reusing Gate 4 verified `133/133 PASS` evidence across all 16 suites (`Rule 7.5`, `0` `app/` code drift since `88c46b60`), Rule 8.5 PNG certification, verbatim test method citations, clean-checkout `TST-HRV-049` traceability parity, and governance sync. |
| `1.0.25` | 2026-11-20 | Lane B Author (`ATT-8990`, `--as agent1`) | `ATT-8990` | Added `TST-HRV-050` (`[Planned]`, `.1`–`.4`) covering `DeviceType.HRM` mapping & `HRV_PRIORITY`, shared `HrvRollingEngine` + rolling `HRV_SDNN`, lazy `PerDeviceHrvController` lifecycle & disconnect stale-value guard across BLE/ANT+/Polar, and isolated cockpit/ramp-test HRV lookup + contracts. |
| `1.0.26` | 2026-11-20 | Lane B Author (`ATT-8990`, `--as agent1`) | `ATT-8990` | Promoted `TST-HRV-050` to `[Implemented]` with `137/137 PASS` across all 17 targeted/contract suites (`SensorTypeHrvTest`, `MySensorManagerHrvPriorityTest`, `MySensorManagerPriorityTest`, `FilterManagerRebindTest`, `HrvRollingEngineTest`, `HRVMetricsDeviceTest`, `HrvGoldenOracleTest`, `PerDeviceHrvControllerTest`, `BTLEHeartRateDeviceTest`, `ANTHeartRateDeviceTest`, `PolarOnlineStreamingBridgeTest`, `TrackingViewModelHrvTest`, `HrvRampTestViewModelTest`, `ArchitectureConformanceContractTest`, `DeadCodeEliminationContractTest`, `InterfaceSignatureDriftContractTest`, `SourceTextReadingAuditContractTest`) and static `TST-HRV-050` tag parity. |
| `1.0.27` | 2026-11-20 | Lane B Author (`ATT-8990`, `--as agent1`) | `ATT-8990` | Promoted `TST-HRV-050` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9247`) verified `137/137 PASS` evidence across all 17 suites + `:app:assembleDebug` (`Rule 7.5`, `0` `app/` code drift since `7a7b387a`), verbatim test method citations, `4/4` Python safety linters PASS, clean-checkout `TST-HRV-050` traceability parity, and governance sync. |
| `1.0.28` | 2026-11-20 | Lane B Author (`ATT-8990`, `--as agent1`) | `ATT-8990` | Stage 6 Bounce 1 heal: updated `TST-HRV-050` citations & `Verification Evidence` to Gate 4 Bounce 1 (`ATT-9255`) verified SHA `88ed018b` (`140/140 PASS`, `0` Kotlin compiler warnings, `PerDeviceHrvControllerTest` `6/6` adding 3 deterministic race tests). |
| `1.0.29` | 2026-11-20 | Lane B Author (`ATT-8990`, `--as agent1`) | `ATT-8990` | Stage 6 Bounce 2 heal: updated `TST-HRV-050` citations & `Verification Evidence` to Gate 4 Bounce 2 (`ATT-9263`) verified SHA `0f641afc` (`141/141 PASS`, `0` Kotlin compiler warnings, `PerDeviceHrvControllerTest` `7/7` adding `testRacingColdStartOnRrBeatVsOnAccumulatorsReset_neverWedgesSensorsUnregistered_TST_HRV_050_3`). |
| `1.0.30` | 2026-11-20 | Lane B Author (`ATT-9176`, `--as agent1`) | `ATT-9176` | Added `TST-HRV-051` (`[Planned]`, `.1`–`.4`) covering pure-JVM `PolarPpiStreamProcessor` filtering/artifact stamping/reset, decoupled Verity Sense PPI lifecycle/H10 guard/atomic re-entrancy/`mRrIntervalSensor`, dual live `DFA alpha-1` suppression, and `TrackerService` `WorkoutRr.db` optical exclusion + contracts. |
| `1.0.31` | 2026-11-20 | Lane B Author (`ATT-9176`, `--as agent1`) | `ATT-9176` | Promoted `TST-HRV-051` to `[Implemented]` following Stage 4 implementation and 100% PASS across all 15 targeted & contract suites (`PolarPpiStreamProcessorTest`, `PolarOnlineStreamingBridgeTest`, `HrvRollingEngineTest`, `HRVMetricsDeviceTest`, `PerDeviceHrvControllerTest`, `HrvGoldenOracleTest`, `HrvSignalQualityAnalyzerTest`, `RrArtifactFilterTest`, `TrackerServiceRrOpticalIsolationTest`, `TrackerServiceRrFlushTest`, `ArchitectureConformanceContractTest`, `SystemLiveTrackingRequirementsContractTest`, `DeadCodeEliminationContractTest`, `InterfaceSignatureDriftContractTest`, `SourceTextReadingAuditContractTest`) with `0` Kotlin compiler warnings. |
| `1.0.32` | 2026-11-20 | Lane B Author (`ATT-9176`, `--as agent1`) | `ATT-9176` | Promoted `TST-HRV-051` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9277`) verified `121/121 PASS` evidence across all 15 suites + `:app:assembleDebug` + `0` new warnings (`Rule 7.5`, `0` `app/` code drift since `13416d59`), exact verbatim method citations, `4/4` Python safety linters PASS, and governance sync. |
| `1.0.33` | 2026-11-20 | AI Agent (`ATT-8664`, `--as agent1`) | `ATT-8664` | Added `TST-PER-054` `[Planned]` (`TST-PER-054.1`–`.4`, strictly symmetric `REQ-PER-046`) covering full-period primary-region selection vs extrema outliers, sport-toggle re-ranking & indoor isolation, primary-region-keyed LRU/`produceState` cache invalidation & center geocoding parity, and `REQ-PER-039` memory bounds & contracts (`Localization Parity: N/A - no UI strings`). |
| `1.0.34` | 2026-11-20 | AI Agent (`ATT-8664`, `--as agent1`) | `ATT-8664` | Promoted `TST-PER-054` to `[Implemented]` with exact verbatim `PeriodPrimaryRegionSelectionTest` method citations (`4/4 PASS`) and `99/99 PASS` across all 13 targeted/contract suites + `:app:assembleDebug` + `0` new Kotlin compiler warnings. |
| `1.0.35` | 2026-11-20 | AI Agent (`ATT-8664`, `--as agent1`) | `ATT-8664` | Promoted `TST-PER-054` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9311`) verified `99/99 PASS` evidence across all 13 suites + `:app:assembleDebug` + `0` new warnings (`Rule 7.5`, `0` `app/` code drift since `a68fb43a`), verbatim `TestClass#testMethod` citations, `4/4` Python safety linters PASS, and clean-checkout governance sync. |
| `1.0.36` | 2026-11-21 | Single-Lane Author (`ATT-9360`, `--as agent1`) | `ATT-9360` | Refined `TST-WKO-039` (`[Planned]`, `.1`–`.2`) covering `MIN_CTL_FOR_ACWR = 15.0` low-CTL gating, all 10 `calculateRpeTss` levels (`20..140` TSS/h) + invalid/non-finite guards, Tier-4 TSS equivalence (`1h @ RPE 8 == 100.0`), and `REQ-WKO-038` Foster sRPE preservation. |
| `1.0.37` | 2026-11-21 | Single-Lane Author (`ATT-9360`, `--as agent1`) | `ATT-9360` | Promoted `TST-WKO-039` to `[Implemented]` with exact verbatim `PowerPhysiologyCalculatorTest` and `WorkoutRpeFeelTest` method citations. |
| `1.0.38` | 2026-11-21 | Single-Lane Author (`ATT-9360`, `--as agent1`) | `ATT-9360` | Promoted `TST-WKO-039` to `[Verified]` in Stage 5 (`Rule 7.5` Doc-Only Fast Path reusing Gate 4 `ATT-9534` @ `51ce6830`: `67/67 PASS` across 7 suites, `0` `app/` drift, `3/3` safety linters PASS, `--check-verified-evidence` `exit 0`). |
| `1.0.39` | 2026-11-22 | Lane 2 Author (`ATT-9355`, `--as agent1`) | `ATT-9355` | Updated `TST-PER-052.4` (`[Verified]`) adding behavioral Compose UI bounds & dropdown order tests + Light/Dark PNG (`TelemetryChartStackVisibilityTest.kt`) for swapped `CADENCE`/`HEART_RATE` order (`SPEED_PACE → SLOPE → CADENCE → POWER → HEART_RATE → W_PRIME_BAL → HRV_DFA_A1 → HRV_RMSSD`). |
| `1.0.40` | 2026-11-22 | Lane 2 Author (`ATT-9069`, `--as agent1`) | `ATT-9069` | Added and verified (`[Verified]`) `TST-PER-055` (`.1`–`.3`) covering `LiveWorkoutCardStateStoreTest` (including 3,600-tick zero-OOM stress test with 2,200 workouts), `WorkoutSummaryLiveUpdateUiTest` (card-scoped recomposition/subscription isolation + Light/Dark AMOLED `Rule 8.5` PNG), and 6 adjacent suites (`43/43` PASS, `0` new warnings). |
| `1.0.41` | 2026-11-22 | Lane 2 Author (`ATT-9069`, `--as agent1`) | `ATT-9069` | Stage 6 Bounce 1 heal: added `onLiveSamplePersisted_ignoresSiblingDerivedColumnsOnSensorDropout_TST_PER_055_1` regression test + `LiveWorkoutBroadcastTrackerTest` `@After` cleanup (`44/44` PASS across 8 suites, `0` new warnings). |
| `1.0.42` | 2026-11-23 | Lane 1 Author (`ATT-8131`, `--as agent1`) | `ATT-8131` | Added `TST-PER-056` (`[Planned]`, `.1`–`.4`) covering `PeriodSummaries.db` decommissioning & contract ratchets, reactive in-memory projection parity & 5,000-workout perf, crop/edit instant refresh & 3,600-tick zero-rebuild guards, one-time obsolete disk cleanup, and legacy `.attbackup` restore compatibility. |
| `1.0.43` | 2026-11-23 | Lane 1 Author (`ATT-8131`, `--as agent1`) | `ATT-8131` | Promoted `TST-PER-056` to `[Verified]` with verbatim `PeriodReactiveProjectionTest`, `PeriodsRepositorySyncTest`, `TcxImportPeriodAndClusterIntegrationTest`, `DatabaseSchemaRegistryParityContractTest`, and `ArchitectureConformanceContractTest` citations (`611/611` PASS across 123 suites, live `emulator-5554` PNGs & `0` crashes, SHA-256 evidence bundle). |
| `1.0.44` | 2026-11-23 | Lane 1 Author (`ATT-8131`, `--as agent1`) | `ATT-8131` | Stage 6 Bounce 1/5 heal: stubbed `MigrationEngine.appRestarter` in `PeriodReactiveProjectionTest` for standalone JVM safety, added `testObsoletePeriodSummariesDiskCleanup_doesNotSetPrefFlagWhenDeleteFails_TST_PER_056_4` (`7/7` standalone PASS, `612/612` total across 123 suites), and grounded `MigrationEngine.performFullRestore`. |
| `1.0.45` | 2026-11-23 | Sprint Coordinator (`ATT-9648`) | `ATT-9648` | Tier-2 evidence grounding: updated `TST-PERF-004`, `TST-PERF-005`, `TST-PER-020`, `TST-PER-026` citations to `PeriodReactiveProjectionTest.kt` & `PeriodsRepositorySyncTest.kt` following `PeriodSummaries.db` decommissioning (`ATT-8131`, `TST-PRO-101`). |
| `1.0.46` | 2026-11-23 | Lane 2 Author (`ATT-9580`, `--as agent1`) | `ATT-9580` | Added `TST-PER-057` (`[Planned]`, `.1`–`.4`) covering cold enrichment progress after lightweight init & warm restart silence (`TST-PERF-010`), version-guarded non-clobber vs `refreshClusters()` / `ATT-9607` `syncClusterAfterWorkoutDeletion()`, indoor revisit silence & failure `finally` cleanup, and real-`Dispatchers.IO` regression verification. |
| `1.0.47` | 2026-11-24 | Lane 2 Author (`ATT-9580`, `--as agent1`) | `ATT-9580` | Gate 3 (`ATT-9671`) revision: aligned `TST-PER-057.1`–`.4` with `yield()` progress delivery, stale SQLite writeback guard & 1-attempt empty-cache retry, cancellation `finally` cleanup, and deterministic real-`Dispatchers.IO` state-invariant stress assertions. |
| `1.0.48` | 2026-11-24 | Lane 2 Author (`ATT-9580`, `--as agent1`) | `ATT-9580` | Promoted `TST-PER-057` to `[Verified]` with verbatim test method citations (`62/62` PASS across 8 Tier-1 & contract suites, `0` fail, `0` skip, `0` new warnings), `3/3` static linters PASS, live `emulator-5554` smoke (`0` crashes, `ATT-9580_emulator_smoke.png` inspected), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9580/`). |
| `1.0.49` | 2026-11-24 | Lane 1 Author (`ATT-9323`, `--as agent1`) | `ATT-9323` | Added `TST-HRV-052` (`[Planned]`, `.1`–`.3`) covering Morning HRV Check HR/HRV sensor availability gating, defense-in-depth start guard, disconnect clearing, disconnected Compose UI guidance, standalone wellness preservation, 9-locale parity, and live `emulator-5554` verification. |
| `1.0.50` | 2026-11-24 | Lane 1 Author (`ATT-9323`, `--as agent1`) | `ATT-9323` | Promoted `TST-HRV-052` to `[Verified]` with verbatim `MorningHrvCheckViewModelTest` and `MorningHrvCheckScreenTest` citations (`58/58` PASS across 5 suites, `0` new warnings), live `emulator-5554` Light/Dark PNG verification (`Rule 8.5`, `0` crashes/ANRs), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9323/`). |
| `1.0.51` | 2026-11-24 | Lane 1 Author (`ATT-9323`, `--as agent1`) | `ATT-9323` | Stage 6 Bounce 1/5 heal: added `testMidMeasurementDisconnect_zeroBeatCompleteMeasurementClearsStaleHrOpticalAndRemainingSec_TST_HRV_052` (`MorningHrvCheckViewModelTest` `21/21`, `59/59` total PASS across 5 suites, `0` new warnings) verifying 0-beat `completeMeasurement()` clears `remainingSec`, stale BPM, and optical PPI flag alongside `MeasurementPacingCard` `!isSensorMissingInReady` pulse-scale guard. |
| `1.0.52` | 2026-11-25 | Lane 3 Author (`ATT-9026`, `--as agent1`) | `ATT-9026` | Added and verified (`[Verified]`) `TST-WKO-040` (`.1`–`.4`) with verbatim `RaceResultFormStateTest` (`6/6`), `EditWorkoutRaceResultViewModelTest` (`4/4`), `OfficialRaceResultUiTest` (`3/3`), sibling/governance contracts (`74/74` PASS across 11 suites, `0` new warnings), and live `emulator-5554` Light/Dark PNG verification (`Rule 8.5`, `0` crashes/ANRs). |
| `1.0.53` | 2026-11-26 | Lane 3 Author (`ATT-9714`, `--as agent1`) | `ATT-9714` | Refined `TST-PER-052` / `TST-PER-052.3` (`[Verified]`) to cite `ChartHeaderInlineAlignmentUiTest.kt` & `WorkoutDetailTabbedContent.kt` verifying inline single-row `ElevationProfile`/`TelemetryMetricGraph` header icon alignment, compact vertical gap, German long-label non-overlap, Portrait scrubbing clearance, and Landscape `GlobalTelemetryZoomToolbar` clearance. |
| `1.0.54` | 2026-11-26 | Lane 3 Author (`ATT-9739`, `--as agent1`) | `ATT-9739` | Added `TST-HRV-053` (`[Planned]`, `.1`–`.3`, symmetric `REQ-HRV-053`) covering delayed resting Verity Sense PPI restart after `recoverHrStream()`, `TRACKING`/`PAUSED` & mid-delay cancellation/offline-yield deferral, `OneShotTimer.cancelAndReportActive()` + `collectPmdWithAlreadyInStateRecovery(shouldContinue)`, and monolith/signature/detailed-design contracts (`N/A - 0 string changes`). |
| `1.0.55` | 2026-11-26 | Lane 3 Author (`ATT-9739`, `--as agent1`) | `ATT-9739` | Promoted `TST-HRV-053` to `[Verified]` with verbatim `TestClass#testMethod` citations (`102/102` PASS across 6 suites, `0` new warnings, `PolarOnlineStreamingBridge.kt = 1,483/1,500`, `PolarPmdStreamCoordinator.kt = 718/1,500`, `emulator-5554` smoke `CRASH_LOG_LEN=0`, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-9739/`). |
| `1.0.56` | 2026-11-26 | Lane 3 Author (`ATT-9738`, `--as agent1`) | `ATT-9738` | Refined `TST-HRV-052` (`[Verified]`, `.1`–`.3`) with verbatim `MorningHrvCheckViewModelTest` (`23/23`) and `MorningHrvCheckScreenTest` (`22/22`, incl. `de` `360.dp` overflow check & Light/Dark PNG) citations (`70/70` PASS across 5 suites, `0` new warnings), live `emulator-5554` `en`/`de` scrolled verification (`0` crashes/ANRs, all 5 PNGs inspected via `read_file`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9738/`). |
| `1.0.57` | 2026-11-27 | Lane 3 Author (`ATT-9797`, `--as agent1`) | `ATT-9797` | Refined `TST-PER-040.4` (`[Verified]`) with verbatim `MorningHrvCheckViewModelTest` (`27/27`) citations covering below-warmup suppression (`< 20` evaluated input beats / `< 2` artifacts), exact `19 -> 20` boundary transition, post-warmup sustained outlier emission & clean recovery, and unconditional post-hoc `completeMeasurement()` quality verdict preservation (`92/92` PASS across 8 `*MorningHrvCheck*` / `*HrvReadiness*` suites). |
| `1.0.58` | 2026-11-27 | Lane 3 Author (`ATT-9797`, `--as agent1`) | `ATT-9797` | Stage 6 Bounce 1/5 heal: added `testCancelAndResetMeasurement_clearsHighArtifactWarningAndResults_TST_PER_040_4` verifying cancel/discard cleanup in `MorningHrvCheckViewModelTest` alongside `MorningHrvCheckScreen` `MEASURING`/`COMPLETED` phase guard. |
| `1.0.59` | 2026-11-27 | Lane 3 Author (`ATT-9796`, `--as agent1`) | `ATT-9796` | Added and verified (`[Verified]`) `TST-HRV-054` (`.1`–`.3`) with verbatim citations across 12 targeted/localization/contract suites (`128/128` PASS, `0` fail, `0` skip, `0` new warnings), `MorningHrvCheckScreen.kt` `1,291/1,500` LoC, live `emulator-5554` EN Light & DE Dark verification (`0` crashes/ANRs, 4 PNGs audited via `read_file`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9796/`). |
| `1.0.60` | 2026-11-27 | Lane 3 Author (`ATT-9796`, `--as agent1`) | `ATT-9796` | Stage 6 Bounce 1/5 heal: switched `HrvContextTagCodec.extractAlcoholPortions()` to `firstNotNullOfOrNull` for duplicate Alcohol tokens (`"Alcohol,Alcohol:2"`), added `extractAlcoholPortions_resolvesNonNullCountAcrossDuplicateAlcoholTokens_TST_HRV_054_1` (`HrvContextTagCodecTest` `5/5`, `129/129` cumulative PASS), grounded `ATT-9796.md` Files Touched, and restored collateral legacy PNGs. |
| `1.0.61` | 2026-11-28 | Lane 1 Author (`ATT-9833`, `--as agent1`) | `ATT-9833` | Updated `TST-PER-040.5` and promoted `TST-HRV-041` (`[Verified]`) with verbatim `MorningHrvAutoSaveAndWellnessDecouplingTest` (`7/7`) & `MorningHrvAutoSaveScreenTest` (`5/5`) citations (`115/115` PASS across 9 suites, live `emulator-5554` EN Light & DE Dark verified with `0` crashes, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9833/`). |
| `1.0.62` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Added `[Planned]` `TST-WKO-041` (`.1`–`.5`, symmetric with `REQ-WKO-041`) covering pure-JVM anchor/index resolution, one-shot `AtomicReference` handoff & strict pre-export post-processing order, transactional SQLite tail-trim + complete extrema/PR recomputation + `CropStorageException` rollback, 3-action `360dp` `de`/`pl` banner/notification UX, 9-locale parity, and LoC/SWE.2/SWE.3 contracts. |
| `1.0.63` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Gate 3 (`ATT-9923`) Rev 2 alignment on `[Planned]` `TST-WKO-041` (`.1`–`.5`): added session-generation cross-workout stale-anchor & early-stop/`finally`/`close()` clear checks, `if (triggerExport)` `invalidateWorkoutExport` gating, multi-lap `lapOffset = startLap - 1` preservation, zero-`timeTotalS` `timeActiveS` fallback parity, `CALORIES`/`ExtremaUpdateRecord.count`/`WorkoutRr.db` tail pruning/Polar H10 `endTimeMs` clamp/cluster `hitCount` non-doubling checks, and `360dp` `en`/`de`/`pl`/`fr`/`pt` zero-clipping checks. |
| `1.0.64` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Promoted `TST-WKO-041` (`.1`–`.5`) to `[Verified]` with verbatim `TestClass#testMethod` citations (`121/121` PASS across 15 Tier-1/contract suites), `Rule 8.5` PNG audit (`ATT-9837_banner_trim_themes.png`, `ATT-9837_banner_trim_de_360dp.png`, `ATT-9837_banner_trim_pl_360dp.png`), live `emulator-5554` smoke (`CRASH_LOG_LEN=0`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9837/`). |
| `1.0.65` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Stage 6 Bounce 1/5 heal: expanded `WorkoutCropExtremaRecomputerTest` to assert `RADAR_VEHICLE_COUNT`/`RADAR_LARGE_VEHICLE_COUNT`/`RADAR_APPROACH_SPEED_mps`/`RADAR_PASSING_DISTANCE_m`/`W_PRIME_BAL` (`MIN`/`END`)/`PEDAL_POWER_BALANCE` recomputation & `LIVE_HR_DRIFT` preservation across tail crop, added generation-mismatch `FallbackUnmodified` & `clearPendingTrimAnchorForGeneration` assertions in `VehicleDrivingStopTrimCoordinatorTest`, and captured live `emulator-5554` Stop & Trim alert banner screenshot (`ATT-9837_emulator_stop_trim_live.png`). |
| `1.0.66` | 2026-11-30 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Stage 6 Bounce 2/5 heal: added real session-boundary race test (`testRealSessionBoundaryRace_onSessionStartedPreservesQueuedTrimAndNewSessionAnchor_tstWko041_2`), upgraded `TrackerServiceFinalizationTest#testDuplicateActionStopPreservesTrimAnchorAndCapturesStoppingGeneration_tstWko041_2` to drive real `onStartCommand` across sessions N -> N+1 without reflection, and added `WorkoutCropExtremaRecomputerTest#testCropWorkoutTailTrim_deletesExtremaForSensorsWithZeroRetainedSamples_tstWko041_3` (`149/149` PASS across 16 suites). |
| `1.0.67` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Added `[Planned]` `TST-WKO-042` (`.1`–`.5`, symmetric with `REQ-WKO-042`) covering v34->v35 migration/`.attbackup`/delete/crop parity, `WorkoutPauseRecorder` live/nested/crash-recovery persistence, hybrid `WorkoutPauseRepository` + `SampleGapPauseDetector` delegation, inline/fullscreen map toggle & callout Compose UI (`Rule 8.5` Light/Dark/AMOLED & `de`/`pl` `360dp`), 9-locale parity, LoC/SWE.2/SWE.3 contracts, and live `emulator-5554` verification. |
| `1.0.68` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Gate 3 (`ATT-9945`) Rev 2 alignment on `[Planned]` `TST-WKO-042` (`.1`–`.5`): added `ImportEngine.copyWorkoutPauses` incremental `.attbackup` merge test, `mDbExecutor` self-dispatch + pre-return capture + `workoutId`-guarded stop checks, `cropWorkout` `-startSample.distanceTotalM` shift & `< 1 s` stub drop, `showTechnicalTracks` menu gating, fullscreen callout padding/`onMapClick`/`BackHandler`/`initialAutoShareSnapshot`, `MapMemoryTrimHelper` cache eviction, and verified FQCNs (`FullScreenWorkoutMapUiTest`, `TrackOnMapLayersUiTest`, `ui.theme.ThemeColorCentralizationAuditTest`). |
| `1.0.69` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Promoted `TST-WKO-042` (`.1`–`.5`) to `[Verified]` with verbatim `TestClass#testMethod` citations (`24/24` across 5 new ATT-9895 suites; `228/228` PASS across 19 targeted/contract suites + `143/143` final re-run PASS post-Detekt/isolation fixes), `0` Detekt issues on ATT-9895 code, live `emulator-5554` verification (`0` crashes, 8 PNGs audited via `read_file`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9895/`). |
| `1.0.70` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Stage 6 Bounce 1/5 heal: added 4 regression tests (`testStopTeardownRace_ignoresNonTrackingAndUnlockedPauseTicks_TST_WKO_042_2`, `testUnfinishedFinalizationPaths_closeOpenWorkoutPausesRows_TST_WKO_042_1`, `testRememberWorkoutDetailPauses_reloadsOnCropSignatureAndMutationEvent_TST_WKO_042_4`, `testTrackOnMapScreen_hidesLayersButtonDuringAutoShareSnapshot_TST_WKO_042_4`; `28/28` across 5 ATT-9895 suites, `56/56` targeted PASS) and migrated evidence bundle to compact `ATT-9896` `junit_summary.json`. |
| `1.0.71` | 2026-11-30 | Lane 2 Author (`ATT-9904`, `--as agent1`) | `ATT-9904` | Added and verified (`[Verified]`) `TST-WKO-043` (`.1`–`.5`, symmetric with `REQ-WKO-043`) with verbatim test method citations (`105/105` PASS across 11 suites: `WorkoutPauseStatisticsTest` `6/6`, `WorkoutDetailPausesTabUiTest` `5/5`, `WorkoutDetailTabsTest` `25/25`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `5/5`, and adjacent tab suites), live `emulator-5554` EN/DE Light/Dark verification (`0` crashes, 5 live PNGs + 2 `360dp` DE/PL PNGs audited via `read_file`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9904/`). |
| `1.0.72` | 2026-11-30 | Lane 2 Author (`ATT-9943`, `--as agent1`) | `ATT-9943` | Added `[Planned]` `TST-WKO-044` (`.1`–`.5`, symmetric with `REQ-WKO-044`) covering StrictMode/Main-Looper zero-SQLite offload & `LIMIT 300` altitude query, `PostProcessingPendingStore` crash-recovery & `isDraining`/armed-stage `false` checks, Stage 6 fault isolation & HR peak coordinate preservation, `MultisportLapCoordinator` pre-guard & §2.5 encapsulation, and `VehicleDrivingAlertManager` / `VehicleDrivingStopTrimCoordinator` lifecycle, lock-free IPC & logging checks. |
| `1.0.73` | 2026-11-30 | Lane 2 Author (`ATT-9943`, `--as agent1`) | `ATT-9943` | Gate 3 (`ATT-9962`) Rev 2 alignment on `[Planned]` `TST-WKO-044` (`.1`–`.5`): added dual-path `applyResumedState` offload, `mIsResumingState` 1-Hz gate, `enqueueAfterInit` FIFO & immutable `resolvedStartUtc`, one-shot recovery + `markedInProcess` + corrupt/orphan/poison-pill eviction + `CancellationException` retention + orphaned-FGS stop, nullable `stopTrackingDispatcher`, monotonic `ttsGeneration`, lock-free `configureTts`/`speak`, and zero `WorkoutSamplesDatabaseManager` import checks. |
| `1.0.74` | 2026-11-30 | Lane 2 Author (`ATT-9943`, `--as agent1`) | `ATT-9943` | Promoted `TST-WKO-044` (`.1`–`.5`) to `[Verified]` with verbatim `TestClass#testMethod` citations for all 20 `@Tst("TST-WKO-044.*")` methods and `177/177` PASS across 18 targeted/contract suites (`0` fail, `0` skip, `0` Detekt issues, `0` new PMD issues), live `emulator-5554` smoke (`CRASH_LOG_LEN=0`, `ATT-9943_emulator_smoke.png` audited via `read_file`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9943/`). |
| `1.0.75` | 2026-12-01 | Lane 2 Author (`ATT-9943`, `--as agent1`) | `ATT-9943` | Stage 6 Bounce 1/5 heal: added 5 targeted regression tests (`testRecoveryOfCrashedH10Workout_preservesDeferredPhysiologyRecompute_TST_WKO_044_2`, `testStoreRmwRaces_savePreservesDeferredExportAndCompletePreventsResurrection_TST_WKO_044_2`, `testOnStartCommand_offloadsSqliteAndPreservesExplicitExtraIndoorOverride_TST_WKO_044_1`, `testApplyResumedState_liveReuseExecutorRejectionCompletesFutureExceptionally_TST_WKO_044_1`, `synchronousOnTtsInitSuccessInsideFactory_configuresTtsAndSpeaksQueuedPrompt_TST_WKO_044_5` — 25 `@Tst("TST-WKO-044.*")` methods total) and fixed 3 `VehicleDrivingAlertManagerTest` compiler warnings. |
| `1.0.76` | 2026-12-01 | Lane 3 Author (`ATT-9971`, `--as agent1`) | `ATT-9971` | Added `[Planned]` `TST-HRV-055` (`.1`–`.5`, symmetric with `REQ-HRV-055`) covering pure-JVM wrap-around sleep math & smart defaults, `HrvReadiness.db` v3→v4 migration & `Rule 20` cursor symmetry & `DatabaseSchemaRegistry` v4/v5, Health Connect session prefill & ViewModel manual-edit guard, Compose bedtime/wake steppers & M3 `TimePicker` & `MorningCheckSection` `TuningSegmentedButtonRow` & `360dp` `de`/`pl` stress locales, 9-locale parity, LoC contracts, and live `emulator-5554` verification. |
| `1.0.77` | 2026-12-01 | Lane 3 Author (`ATT-9971`, `--as agent1`) | `ATT-9971` | Gate 3 (`ATT-9975`) Rev 2 alignment on `[Planned]` `TST-HRV-055` (`.1`, `.3`, `.4`): added `Math.floorMod` & `bed==wake -> 0` / `23:58 -> 00:00` assertions, `Manual Edit > Hydrated Entry > HC Prefill > Smart Default` precedence + injected `ioDispatcher` + non-binding HRV-row hydration + `DURATION_SLIDER` nulling/`coerceIn(180f, 720f)` + `setSleepDurationMinutes(480)` parity, `AppModalBottomSheet` M3 `TimePicker`, and explicit multi-surface `Rule 8.5` scrolled/expanded PNG inspection plan. |
| `1.0.78` | 2026-12-01 | Lane 3 Author (`ATT-9971`, `--as agent1`) | `ATT-9971` | Promoted `TST-HRV-055` (`.1`–`.5`) to `[Verified]` with verbatim test citations across 16 suites (`158/158` PASS), `:app:detekt` (0 issues), `Rule 8.5` multi-surface PNG inspections, and live `emulator-5554` verification (`CRASH_LOG_LEN=0`). |
| `1.0.79` | 2026-12-01 | Lane 2 Author (`ATT-9971`, `--as agent1`) | `ATT-9971` | Stage 6 Bounce 1/5 heal: added `MorningHrvSleepViewModelTest#testDurationSliderMode_preservesDefault450At0100AcrossBothEmissionOrderings_TST_HRV_055_3` and `testSaveStandaloneWellness_persistsLastSleepTimesBeforeReturningWithoutExtraAdvance_TST_HRV_055_3` (`7/7` PASS), strengthened clamped `"3h 00m"` header assertion in `MorningHrvSleepUiTest#testDurationSliderModeAndOutOfRangeCoercion_TST_HRV_055_4`, isolated test DataStore/`ioDispatcher` in `MorningHrvAutoSaveAndWellnessDecouplingTest` (`9/9`) & `MorningHrvCheckViewModelHelpers`, and verified `85/85` targeted PASS + `:app:detekt` (`0` issues). |
| `1.0.80` | 2026-12-01 | Lane 3 Author (`ATT-9952`, `--as agent1`) | `ATT-9952` | Added and verified (`[Verified]`) `TST-HRV-056` (`.1`–`.5`, symmetric with `REQ-HRV-056`) with verbatim test citations across 8 targeted/localization/theme/architecture suites (`60/60` PASS, `0` fail, `0` skip, `:app:detekt` `0` issues), `Rule 8.5` Light/Dark/AMOLED & `360.dp` `de`/`pl` `1.3x` PNG visual audits, live `emulator-5554` verification (`CRASH_COUNT=0 MAIN_FATAL=0`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9952/`). |
| `1.0.81` | 2026-12-02 | Lane 1 Author (`ATT-9842`, `--as agent1`) | `ATT-9842` | Added and verified (`[Verified]`) `TST-SPT-007` (`.1`–`.3`) targeting `REQ-SPT-004` & `REQ-SPT-006` with verbatim test citations (`SportingJourneyCardRendererTest` `3/3`, `SportingJourneyShareDispatchTest` `3/3`, `SportingJourneyShareSheetUiTest` `2/2`, `SportingJourneyShareHelperTest` `3/3`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `5/5`; `68/68` total PASS, `:app:detekt` `0` issues), `9` PNGs audited via `read_file` (`Rule 8.5`), live `emulator-5554` verification (`CRASH_LOG=<CLEAN>`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9842/`). |
| `1.0.83` | 2026-12-02 | Lane 1 Author (`ATT-9841`, `--as agent1`) | `ATT-9841` | Added and verified (`[Verified]`) `TST-SPT-008` (`.1`–`.4`) targeting `REQ-SPT-003` & `REQ-SPT-005` (and updated `TST-SPT-006.2` to `chunked(2)`) with verbatim test citations (`SportingJourneyTrophyGalleryUiTest` `4/4`, `SportingJourneyRepositoryTest` `12/12`, `SportingJourneyCalculatorTest` `17/17`, `SportingJourneyComponentsTest` `6/6`, `SportingJourneyScreenUiTest` `5/5`, `SportingJourneyLocalizationContractTest` `2/2`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`; `80/80` total PASS, `:app:detekt` `0` issues), `9` PNGs audited via `read_file` (`Rule 8.5`, incl. `de`/`pl` `130%` `360.dp` & live `emulator-5554`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9841/`). |
| `1.0.84` | 2026-12-02 | Lane 1 Author (`ATT-9840`, `--as agent1`) | `ATT-9840` | Added and verified (`[Verified]`) `TST-SPT-009` (`.1`–`.3`) targeting `REQ-SPT-007` with verbatim test citations (`SportingJourneyCalculatorTest` `19/19`, `SportingJourneyInsightsRepositoryTest` `3/3`, `SportingJourneyInsightsUiTest` `5/5`, `SportingJourneyRepositoryTest` `14/14`, `SportingJourneyTrophyGalleryUiTest` `5/5`, `SportingJourneyScreenUiTest` `5/5`, `SportingJourneyComponentsTest` `6/6`, `SportingJourneyLocalizationContractTest` `2/2`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`, `ArchitectureConformanceContractTest` `14/14`; `107/107` total PASS, `:app:detekt` `0` issues), `13` PNGs audited via `read_file` (`Rule 8.5`, incl. Light/Dark/AMOLED-Imperial, `de`/`pl` `130%` `360.dp` scrolled views, and live `emulator-5554` `CRASH_LOG=<CLEAN>`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9840/`). |
| `1.0.85` | 2026-12-02 | Lane 1 Author (`ATT-9840`, `--as agent1`) | `ATT-9840` | Stage 6 Bounce 1/5 heal: shortened long-locale `sporting_journey_races_epics_cta` & enabled 2-line centered CTA + non-breaking unit wrapping in `EpicHighlightRow`, centered co-located/narrow `FootprintScatterCanvas` coordinates via `normalizeFootprintPoints`, fixed `RaceResults.race_date` local-timezone parsing + `NULLIF(TRIM(...), '')` empty-string fallback, anchored `calculateCurrentActiveRun` to `<= referenceUnit` against future-dated outliers, removed 5 unnecessary `!!` warnings (`0` Kotlin compiler warnings), added 4 regression tests (`111/111` total PASS across 16 suites, `:app:detekt` `0` issues), and audited all `17` PNGs via `read_file` (every insight card visible across EN Light/Dark/AMOLED, `de`/`pl` `130%` `360.dp`, co-located Footprint, and live `emulator-5554` `CRASH_LOG=<CLEAN>`). |
| `1.0.86` | 2026-12-02 | Lane 1 Author (`ATT-9839`, `--as agent1`) | `ATT-9839` | Added and verified (`[Verified]`) `TST-SPT-010` (`.1`–`.3`) targeting `REQ-SPT-008` with verbatim test citations (`SportingJourneyCalculatorTest` `23/23`, `SportingJourneyChartsRepositoryTest` `3/3`, `SportingJourneyChartsUiTest` `6/6`, `SportingJourneyInsightsRepositoryTest` `4/4`, `SportingJourneyInsightsUiTest` `6/6`, `SportingJourneyRepositoryTest` `14/14`, `SportingJourneyTrophyGalleryUiTest` `5/5`, `SportingJourneyScreenUiTest` `5/5`, `SportingJourneyComponentsTest` `7/7`, `SportingJourneyCardRendererTest` `3/3`, `SportingJourneyShareDispatchTest` `4/4`, `SportingJourneyShareHelperTest` `3/3`, `SportingJourneyShareSheetUiTest` `2/2`, `SportingJourneyViewModelTest` `4/4`, `SportingJourneyLocalizationContractTest` `2/2`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`, `ArchitectureConformanceContractTest` `14/14`; `123/123` total PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files), `15` PNGs audited via `read_file` (`Rule 8.5`, incl. Light/Dark/AMOLED-Imperial, `de`/`pl` `130%` `360.dp`, and live `emulator-5554` `CRASH_LOG=<CLEAN>`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9839/`). |
| `1.0.87` | 2026-12-03 | Lane 2 Author (`ATT-10003`, `--as agent1`) | `ATT-10003` | Updated `TST-PER-040`, `TST-HRV-040`, `TST-HRV-041`, and `TST-HRV-055` (`[Implemented]`) for compact `READY` Morning HRV header, expanded 9-locale `HrvInfoBottomSheet`, pinned live HRV bar, `hasUserEditedWellness` clean auto-merge, and resilient standalone wellness auto-save verification. |
| `1.0.88` | 2026-12-03 | Lane 2 Author (`ATT-10003`, `--as agent1`) | `ATT-10003` | Promoted `TST-PER-040`, `TST-HRV-040`, `TST-HRV-041`, and `TST-HRV-055` to `[Verified]` with verbatim method citations (`132/132` PASS across 11 targeted/UI/parity/contract suites, `:app:detekt` `0` issues, live `emulator-5554` DE Light & Dark `CRASH_LOG_LEN=0`, 6 Rule 8.5 audited PNGs, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10003/`). |
| `1.0.89` | 2026-12-03 | Lane 2 Author (`ATT-10012`, `--as agent1`) | `ATT-10012` | Aligned `TST-HRV-056.1` (`[Verified]`): re-verified `AthleteProfileContractAndLocalizationTest` 8-permutation `resolveFitnessHubTabs` order with `R.string.fitness_tab_mmp` at index `1` directly after `R.string.fitness_tab_body` while `R.string.fitness_tab_wellness` remains immediately after `R.string.fitness_tab_hrv`. |
| `1.0.91` | 2026-12-03 | Lane 3 Author (`ATT-10005`, `--as agent1`) | `ATT-10005` | Updated and verified (`[Verified]`) `TST-HRV-040` and `TST-HRV-041` with verbatim method citations for newest-first Morning HRV History ordering, ascending HRV/Wellness charts, HRV-only backfill, `MorningHrvHistoryEditDialog` Expert Settings filtering, real SQLite in-place `updateEntry` (zero duplicates), Cancel/Delete independence, and `de`/`pl` `360.dp @ 1.3x` stress layout (`81/81` PASS across 8 suites, `:app:detekt` `0` issues, live `emulator-5554` DE Light & Dark `CRASH_LOG_LEN=0`, 4 Rule 8.5 audited PNGs, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10005/`). |
| `1.0.92` | 2026-12-03 | Lane 3 Author (`ATT-10009`, `--as agent1`) | `ATT-10009` | Updated and verified (`[Verified]`) `TST-HRV-040`, `TST-HRV-041`, and `TST-HRV-056.4` with verbatim method citations for zero-migration `HrvReadinessEntry` Muscle Feel conversion (`1..5 <-> 5..1` + range guards), compact left/right anchor labels across all 9 locales at `360.dp @ 1.3x` (`MorningWellnessScaleAndAnchorsUiTest`), unified upward-is-better Wellness Trend Graph & readout, Edit Dialog/History Row legacy round-trip, and Expert Settings wording (`420/420` PASS across 64 suites, `:app:detekt` `0` issues, `0` new Kotlin warnings, live `emulator-5554` DE Light & Dark `CRASH_LOG_LEN=0`, 6 Rule 8.5 audited PNGs, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10009/`). |
| `1.0.93` | 2026-12-03 | Lane 3 Author (`ATT-9908`, `--as agent1`) | `ATT-9908` | Updated and verified (`[Verified]`) `TST-PER-041` (`.1`, `.4`) with verbatim method citations covering cross-instance `HrvReadinessRepository.readinessMutationEvents`, standalone wellness exclusion in `resolveAvailablePostures`, non-blocking serialized local HRV reload on mutation events, and immediate posture/modality focus in `AthleteProfileViewModel` (`403/403` PASS across 51 suites, `0` new Kotlin warnings, live `emulator-5554` Light & Dark `CRASH_LOG_LEN=0`, 2 Rule 8.5 audited PNGs, SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9908/`). |
| `1.0.94` | 2026-12-03 | Lane 3 Author (`ATT-9909`, `--as agent1`) | `ATT-9909` | Updated and verified (`[Verified]`) `TST-PER-041.3` with verbatim `@Tst("TST-PER-041.3")` method citations across `HrvReadinessTrendMathTest` (5 new geometry/hit-testing tests) and `HrvReadinessTrendCardUiTest` (4 new Robolectric Compose UI tests incl. `360.dp @ 1.3x` `de`/`pl` stress locales), `38/38` targeted PASS (`0` Kotlin warnings on touched files), live `emulator-5554` EN/DE Light/Dark + active scrub (`CRASH_LOG_LEN=0`, 4 Rule 8.5 audited PNGs), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9909/`. |
| `1.0.95` | 2026-12-03 | Lane 3 Author (`ATT-9910`, `--as agent1`) | `ATT-9910` | Updated and verified (`[Verified]`) `TST-PER-041.3` with verbatim `@Tst("TST-PER-041.3")` method citations across `HrvReadinessTrendMathTest` (3 new Y-axis nice-step uniqueness & 2-point horizontal plot padding tests) and `HrvReadinessTrendCardUiTest` (new German `360.dp @ 1.0x/1.3x` geometric assertions for dedicated `Trainingsbelastung` row, compact `Sitzend`+`Optisches PPI` cohort `FlowRow`, and passive inline legend), `42/42` targeted PASS, `:app:detekt` `0` findings (`0` Kotlin warnings on touched files), live `emulator-5554` EN/DE Light/Dark + exact Pixel 10 sparse 2-point narrow-span (`CRASH_LOG_LEN=0`, 4 Rule 8.5 audited PNGs), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9910/`. |
| `1.0.96` | 2026-12-03 | Lane 3 Author (`ATT-9978`, `--as agent1`) | `ATT-9978` | Updated and verified (`[Verified]`) `TST-HRV-054` (`.4`–`.6`) with verbatim `@Tst("TST-HRV-054.4".."TST-HRV-054.6")` method citations across `HrvContextTagCodecTest` (`9/9`), `HrvReadinessEntryTest` (`9/9`), `MorningHrvStructuredTagsViewModelTest` (`4/4`), `MorningHrvStructuredTagsUiTest` (`3/3`, incl. `360.dp @ 1.3x` `de`/`pl` stress locales), `MorningHrvHistoryEditDialogTest` (`10/10`), `MorningHrvCheckViewModelTest` (`30/30`), `MorningHrvCheckScreenTest` (`27/27`), `MorningWellnessTrendProjectorTest` (`7/7`), `TranslationParityTest` (`12/12`), `ArchitectureConformanceContractTest` (`14/14`), and `ChipRowWrappingAuditContractTest` (`125/125` PASS, `:app:detekt` `0` findings, `0` Kotlin warnings on touched files), live `emulator-5554` EN/DE Light/Dark verification (`CRASH_LOG_LEN=0`, live carry-over confirmed, 6 Rule 8.5 audited PNGs), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-9978/`. |
| `1.0.97` | 2026-12-04 | Lane 2 Author (`ATT-10042`, `--as agent1`) | `ATT-10042` | Added and verified (`[Verified]`) `TST-HRV-057` with verbatim `@Tst("TST-HRV-057")` citations across `HrvReadinessTrendMathTest` (`24/24`), `HrvReadinessTrendCardTest` (`2/2`), `HrvReadinessTrendCardUiTest` (`8/8`, incl. `360.dp @ 1.3x` Light/Dark/AMOLED `en`/`de`/`pl` captures), `AthleteProfileViewModelHrvTest` (`12/12`, incl. `SettingsDataStore` persistence restoration), and `TranslationParityTest` (`12/12`) — `58/58` PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files, live `emulator-5554` toggle + cold-restart persistence (`CRASH_LOG_LEN=0`), 9 Rule 8.5 audited PNGs, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10042/`. |
| `1.0.98` | 2026-12-04 | Lane 1 Author (`ATT-10017`, `--as agent1`) | `ATT-10017` | Added and verified (`[Verified]`) `TST-SPT-011` (`.1`–`.3`) targeting `REQ-SPT-003`, `REQ-SPT-005`, and `REQ-SPT-006` with verbatim method citations (`SportingJourneyProgressiveTierTest` `8/8`, `SportingJourneyTrophyGalleryUiTest` `5/5`, `SportingJourneyCardRendererTest` `3/3`, `SportingJourneyRepositoryTest` `14/14`, `SportingJourneyCalculatorTest` `26/26`, `SportingJourneyScreenUiTest` `5/5`, `SportingJourneyComponentsTest` `7/7`, `SportingJourneyLocalizationContractTest` `2/2`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`, plus remaining `SportingJourney*` suites; `121/121` PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files), `12` PNGs audited via `read_file` (`Rule 8.5`, incl. Light/Dark/AMOLED-Imperial, `de`/`pl` `130%` `360.dp`, veteran `114%` Share PNGs, and live `emulator-5554` `CRASH_LOG=<CLEAN>`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10017/`). |
| `1.0.99` | 2026-12-05 | Lane 1 Author (`ATT-10096`, `--as agent1`) | `ATT-10096` | Updated and verified (`[Verified]`) `TST-PER-040` (`.1`, `.4`, `.6`) and `TST-HRV-052` (`.1`) with verbatim method citations (`MorningHrvAutoStartAndProgressTest` `8/8`, `MorningHrvAutoStartAndProgressUiTest` `6/6`, `MorningHrvCheckViewModelTest` `31/31`, `MorningHrvCheckScreenTest` `27/27`, `MorningHrvAdaptiveExtensionViewModelTest` `12/12`, `MorningHrvAdaptiveExtensionUiTest` `6/6`, `MorningHrvCompactHeaderAndPinnedBarUiTest` `6/6`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `14/14`, plus all adjacent `ui.hrv.*` suites; `200/200` PASS, `0` fail, `0` err, `0` skip, `0` production Kotlin warnings), `Rule 8.5` Light/Dark `de` & `360.dp @ 1.3x` stress-locale + live `emulator-5554` PNG verification, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10096/`). |
| `1.0.100` | 2026-12-05 | Lane 2 Author (`ATT-10031`, `--as agent1`) | `ATT-10031` | Expanded and verified (`[Verified]`) `TST-WKO-040` (`.1`–`.4`) for sport-specific distance presets (`Run`/`Bike`/`Other`), sport-switch preset reconciliation, and legacy Bike row hydration across `RaceResultFormStateTest` (`8/8`), `EditWorkoutRaceResultViewModelTest` (`6/6`), `OfficialRaceResultUiTest` (`5/5`), and `TranslationParityTest` (`12/12`) (`60/60` targeted PASS across 8 suites, `0` warnings in touched files), plus 10 live `emulator-5554` `de`/`en` PNGs inspected via `read_file` (`CRASH_LOG=<EMPTY>`) and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10031/`). |
| `1.0.101` | 2026-12-06 | Lane 3 Author (`ATT-10072`, `--as agent1`) | `ATT-10072` | Extended and verified (`[Verified]`) `TST-HRV-057` for reclaimed horizontal card/canvas width (`resolveHrvCanvasLeftPadDp`/`resolveHrvCanvasRightPadDp` at `1.0x`/`1.3x`, flush CTA alignment) and subtle Sat–Sun weekend shading (`computeHrvWeekendBands`, `TTColor.resolveChartWeekendBandColor`) across `HrvReadinessTrendMathTest` (`25/25`), `HrvReadinessTrendCardTest` (`2/2`), `HrvReadinessTrendCardUiTest` (`9/9`), and `MorningHrvOpticalPpiUiTest` (`3/3`) — `39/39` PASS (`0` warnings on touched files), 8 `Rule 8.5` audited PNGs (`412.dp @ 1.0x` + `360.dp @ 1.3x` Light/Dark/AMOLED `en`/`de`/`pl`), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10072/`. |
| `1.0.102` | 2026-12-06 | Lane 1 Author (`ATT-10073`, `--as agent1`) | `ATT-10073` | Expanded and verified (`[Verified]`) `TST-WKO-041` (appended `TST-WKO-041.6`) with verbatim `@Tst("TST-WKO-041.6")` method citations across `PostWorkoutFinalizerTest` (`17/17`), `TrackerServiceFinalizationTest` (`42/42`), `VehicleDrivingStopTrimCoordinatorTest` (`10/10`), `PostProcessingPendingStoreTest` (`8/8`), `WorkoutPostProcessingCoordinatorTest` (`11/11`), `EditWorkoutViewModelTest` (`24/24`), `EditWorkoutPostTrimRefreshUiTest` (`1/1`, `Rule 8.5` PNG audited), and `ArchitectureConformanceContractTest` (`14/14`) — `127/127` PASS (`0` fail, `0` skip, `0` warnings on touched files) and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10073/`. |
| `1.0.103` | 2026-12-06 | Lane 3 Author (`ATT-10076`, `--as agent1`) | `ATT-10076` | Added and verified (`[Verified]`) `TST-SPT-012` (`.1`–`.3`) targeting `REQ-SPT-005` and `REQ-SPT-006` with verbatim method citations across `SportingJourneyBrandIdentityTest` (`7/7`), `SportingJourneyLocalizationContractTest` (`2/2`), `ThemeColorCentralizationAuditTest` (`6/6`), `TranslationParityTest` (`12/12`), and all 15 sibling `SportingJourney*` suites (`131/131` PASS, `0` failed, `0` skipped; `:app:detekt` `0` issues), `11` Rule 8.5 audited PNGs (Light, Dark, AMOLED, `de`/`pl` `130%` `360.dp`, Share Sheet, and Dark/Light `1080 × 1350` Share Card PNGs), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10076/`). |
| `1.0.104` | 2026-12-06 | Lane 3 Author (`ATT-10077`, `--as agent1`) | `ATT-10077` | Added and verified (`[Verified]`) `TST-SPT-013` (`.1`–`.3`) targeting `REQ-SPT-009` with verbatim method citations across `SportingJourneyTelemetryRepositoryTest` (`3/3`), `SportingJourneyTelemetryUiTest` (`5/5`), `SportingJourneyLocalizationContractTest` (`2/2`), `ArchitectureConformanceContractTest` (`14/14`), `ThemeColorCentralizationAuditTest` (`6/6`), `TranslationParityTest` (`12/12`), and all 16 sibling `SportingJourney*` suites (`153/153` PASS, `0` failed, `0` skipped; `:app:detekt` `0` issues), `10/10` Rule 8.5 audited PNGs (Light, Dark, AMOLED Imperial Running, `de`/`pl` `130%` `360.dp`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10077/`). |
| `1.0.105` | 2026-12-06 | Lane 1 Author (`ATT-10074`, `--as agent1`) | `ATT-10074` | Expanded and verified (`[Verified]`) `TST-WKO-041` (appended `TST-WKO-041.7`) with verbatim `@Tst("TST-WKO-041.7")` method citations across `PathPreviewMapBoundsTest` (`10/10`), `PathPreviewMapOfflineInvariantTest` (`1/1`), `OfflineOsmPreviewCanvasComposeTest` (`10/10`, `tileZoom 11 -> 14`, `Rule 8.5` Before/After PNG `ATT-10074_post_trim_preview_reframe.png` audited via `read_file`), `WorkoutSummaryMapMemoizationTest` (`2/2`), `WorkoutCropExtremaRecomputerTest` (`8/8`), `WorkoutRepositoryCropTest` (`8/8`), and `ArchitectureConformanceContractTest` (`14/14`) — `53/53` PASS (`0` fail, `0` skip, `:app:detekt` `0` issues, `0` new Kotlin warnings) and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10074/`. |
| `1.0.106` | 2026-12-07 | Lane 3 Author (`ATT-10165`, `--as agent1`) | `ATT-10165` | Updated and verified (`[Verified]`) `TST-PER-040` (`.1`, `.6`) with verbatim `@Tst("TST-PER-040.1")` / `@Tst("TST-PER-040.6")` citations in `MorningHrvLayoutStabilityUiTest` (`7/7`), `MorningHrvAutoStartAndProgressUiTest` (`6/6`), `MorningHrvAdaptiveExtensionUiTest` (`6/6`), `MorningHrvCompactHeaderAndPinnedBarUiTest` (`6/6`), `MorningHrvCheckScreenTest` (`27/27`), `TranslationParityTest` (`12/12`), and all sibling `ui.hrv.*` suites (`193/193` PASS, `0` fail, `0` err, `0` skip, `0` production Kotlin warnings), 3 `Rule 8.5` audited EN/DE Light/Dark & scrolled below-wellness PNGs, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10165/`). |
| `1.0.107` | 2026-12-08 | Lane 3 Author (`ATT-10325`, `--as agent1`) | `ATT-10325` | Updated and verified (`[Verified]`) `TST-PER-040` (`.1`, `.6`) with verbatim `@Tst("TST-PER-040.1")` / `@Tst("TST-PER-040.6")` citations in `MorningHrvLayoutStabilityUiTest` (`7/7`), `MorningHrvAutoStartAndProgressUiTest` (`6/6`), `MorningHrvAdaptiveExtensionUiTest` (`6/6`), `MorningHrvCompactHeaderAndPinnedBarUiTest` (`6/6`), `MorningHrvCheckScreenTest` (`27/27`), `TranslationParityTest` (`12/12`), and all sibling `ui.hrv.*` suites (`193/193` PASS across 20 suites, `0` fail, `0` err, `0` skip, `0` Kotlin warnings in `ui/hrv/`), live `emulator-5554` verification (`CRASH_LOG_LEN=0`), 4 `Rule 8.5` audited PNGs (`en`, `de`, `pl @ 1.3x`, live emulator), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10325/`). |
| `1.0.108` | 2026-12-08 | Lane 3 Author (`ATT-10311`, `--as agent1`) | `ATT-10311` | Refined and verified (`[Verified]`) `TST-PER-043` (`.8`), `TST-PER-044` (`.8`), and `TST-PER-045` (`.12`) with verbatim `@Tst` method citations across `HrvAlpha1ScatterChartTest` (`6/6`), `HrvAlpha1ScatterChartUiTest` (`5/5`), `HrvThresholdEstimatorTest` (`12/12`), `HrvThresholdSummaryCardTest` (`12/12`), `HrvThresholdSummaryCardNonFiniteUiTest` (`1/1`), `HrvZoneComparisonMathTest` (`18/18`), `TranslationParityTest` (`12/12`), and `ChipRowWrappingAuditContractTest` (`4/4`) — `70/70` PASS (`0` fail, `0` err, `0` skip; `:app:detekt` `0` issues), 5 `Rule 8.5` audited Light/Dark/AMOLED `en`/`de`/`pl` Metric/Imperial PNGs, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10311/`). |
| `1.0.109` | 2026-12-09 | Lane 2 Author (`ATT-10309`, `--as agent1`) | `ATT-10309` | Refined and verified (`[Verified]`) `TST-PER-046` (`.1`–`.7`) with verbatim `@Tst("TST-PER-046.*")` citations across `HrvDurabilityCalculatorTest` (`13/13`), `HrvDurabilityCardTest` (`6/6`, behavioral Robolectric Compose UI + Metric/Imperial `PaceFormatter` + Power `W` + dynamic headers/badges/slices + `< 40m` suppression), `WorkoutDataMapperDurabilityTest` (`3/3`), and `TranslationParityTest` (`12/12`) — `34/34` PASS (`0` fail, `0` err, `0` skip; `:app:detekt` `0` issues; `0` Kotlin warnings on modified files), 5 `Rule 8.5` audited Light/Dark/AMOLED `en`/`de`/`pl` PNGs (`docs/engineering/walkthroughs/img/ATT-10309_*.png`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10309/`). |
| `1.0.111` | 2026-12-10 | Lane 3 Author (`ATT-10349`, `--as agent1`) | `ATT-10349` | Updated and verified (`[Verified]`) `TST-PER-040` (`.1`, `.6`) with verbatim `@Tst("TST-PER-040.1")` / `@Tst("TST-PER-040.6")` citations in `MorningHrvLayoutStabilityUiTest` (`14/14`), `MorningHrvCheckScreenTest` (`27/27`), `MorningHrvAutoSaveScreenTest` (`7/7`), `MorningHrvCompactHeaderAndPinnedBarUiTest` (`6/6`), `MorningHrvAutoStartAndProgressUiTest` (`6/6`), `MorningHrvAdaptiveExtensionUiTest` (`6/6`), `TranslationParityTest` (`12/12`), and all sibling `ui.hrv.*` suites (`200/200` PASS across 20 suites, `0` fail, `0` err, `0` skip, `0` Kotlin warnings in `ui/hrv/`), live `emulator-5554` verification (`CRASH_LOG_LEN=0`), 5 `Rule 8.5` audited PNGs (`de`, `pl @ 1.3x`, unscrolled/scrolled `COMPLETED`, live emulator), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10349/`). |
| `1.0.112` | 2026-12-10 | Lane 3 Author (`ATT-10351`, `--as agent1`) | `ATT-10351` | Added and verified (`[Verified]`) `TST-PER-046.8` with verbatim `@Tst("TST-PER-046.8")` citations across `HrvDurabilityCalculatorTest` (`16/16`), `HrvDurabilityCardTest` (`7/7`), `WorkoutRepositoryTelemetryTest` (`20/20`), `TrackOnMapAftermathViewModelTest` (`15/15`), `TrackOnMapViewModelTelemetryTest` (`2/2`), `WorkoutDataMapperDurabilityTest` (`3/3`), `HrvAlpha1ScatterChartTest` (`6/6`), `HrvAlpha1ScatterChartUiTest` (`5/5`), `HrvThresholdEstimatorTest` (`12/12`), `HrvThresholdSummaryCardTest` (`12/12`), `ArchitectureConformanceContractTest` (`15/15`), and `DetailedDesignParityContractTest` (`3/3`) — `116/116` PASS (`0` fail, `0` skip, `:app:detekt` `0` issues), `Rule 8.5` PNG (`docs/engineering/walkthroughs/img/ATT-10351_monday_61m_run_precomputed.png`) audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10351/`). |
| `1.0.113` | 2026-12-11 | Lane 3 Author (`ATT-10431`, `--as agent1`) | `ATT-10431` | Aligned `TST-HRV-056.1` (`[Verified]`): re-verified `AthleteProfileContractAndLocalizationTest` 8-permutation `resolveFitnessHubTabs` order and semantic Wellness tab lookup in `MorningWellnessTrendUiTest` with `R.string.fitness_tab_wellness` immediately after `R.string.fitness_tab_hrv` inside daily-workflow order `[PMC, HRV, Wellness, Body, MMP, Cardio-Power]`. |
| `1.0.114` | 2026-12-11 | Lane 2 Author (`ATT-10430`, `--as agent1`) | `ATT-10430` | Added and verified (`[Verified]`) `TST-HRV-058` (`.1`–`.4`, symmetric with `REQ-HRV-058`) with verbatim method citations across 11 suites (`476` auto-gate tests across `69` suites PASS, incl. `AthleteProfileSemanticTabNavigationTest` `10/10` covering `ATT-10431` `hasLoadedTuningConfig` PMC-prepend hydration interaction, `:app:detekt` `0` issues, live `emulator-5554` smoke `CRASHES=NONE`, 3 `Rule 8.5` PNGs audited via `read_file`, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10430/`). |
| `1.0.115` | 2026-12-11 | Lane 1 Author (`ATT-10448`, `--as agent1`) | `ATT-10448` | Added and verified (`[Verified]`) `TST-HRV-059` (`.1`–`.3`, symmetric with `REQ-HRV-059`) with verbatim method citations across 7 targeted/UI/contract suites (`104/104` PASS, `0` fail, `0` err, `0` skip, `:app:detekt` `0` issues, live `emulator-5554` `APP_PID=6881` `CRASHES=NONE`, 4 `Rule 8.5` PNGs audited via `read_file`, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10448/`). |
| `1.0.116` | 2026-12-11 | Lane 3 Author (`ATT-10189`, `--as agent1`) | `ATT-10189` | Updated `TST-SPT-012.2` (`[Verified]`) with `testAllLocales_allTimeSubtitleFactualNoFloweryCopy` enforcing factual 9-locale `sporting_journey_subtitle_all_time` wording (`%1$s`, `%2$d`, zero `"tells a story"` copy) alongside `TranslationParityTest` and `SportingJourneyScreenUiTest` verification. |
| `1.0.117` | 2026-12-11 | Lane 3 Author (`ATT-10190`, `--as agent1`) | `ATT-10190` | Updated `TST-SPT-011.2`/`.3` (`[Verified]`) and `SportingJourneyLocalizationContractTest.testAllLocales_progressiveTierLabelsOmitDenominator` to verify `/Y` denominator omission across Trophy Gallery tier pills (`Tier X` / `Stufe X`, `Max · Tier X` / `Max · Stufe X`), `Highest tier mastered`, and 9-locale parity. |
| `1.0.118` | 2026-12-13 | Lane 3 Author (`ATT-10472`, `--as agent1`) | `ATT-10472` | Updated and verified (`[Verified]`) `TST-HRV-049.2` with DB/Repository `hasEcgMorningHrvHistory`, ViewModel `hasEcgBaselineHistory` hydration & reactive `readinessMutationEvents` refresh, behavioral Compose UI assertions for both `hasEcgBaselineHistory = false` and `true` across `OpticalPpiGuidanceCard` & `ActiveMeasurementInfoSlot` (`en` + `de` `360.dp` stress locale), 9-locale parity for `_optical_only` strings (`110/110` targeted PASS), Rule 8.5 PNG inspection, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10472/`). |
| `1.0.119` | 2026-12-14 | Lane 1 Author (`ATT-10473`, `--as agent1`) | `ATT-10473` | Extended and verified (`[Verified]`) `TST-SPT-009` with verbatim method citations for all-workout adaptive clustering (`2,500+` local + `9,420 km` outlier, median no-Home origin fallback, Null-Island exclusion), logarithmic Polar Radar math & magnetic snap (`SportingJourneyComponentsTest`), behavioral Compose UI / gestures / zone chips / stepper / vertical `LazyColumn` scroll safety / *Lieblingsstrecke* `onClusterClick` (`SportingJourneyPolarRadarUiTest`, `SportingJourneyInsightsUiTest`), 9-locale parity (`TranslationParityTest`, `SportingJourneyLocalizationContractTest`), theme centralization (`ThemeColorCentralizationAuditTest`), and architecture conformance (`ArchitectureConformanceContractTest`) — `65/65` PASS (`0` failed, `0` skipped, `:app:detekt` `0` issues), 5 `Rule 8.5` PNGs audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10473/`). |
| `1.0.120` | 2026-12-14 | Lane 3 Author (`ATT-10484`, `--as agent1`) | `ATT-10484` | Refined and verified (`[Verified]`) `TST-PER-052` (added `TST-PER-052.6` and registered `WorkoutMultiSourceSampleDiscoveryTest.kt`, `SingleSourceAttributionUiTest.kt`, and `TrackOnMapAftermathViewModelTest.kt` in `Component:`) with verbatim `@Tst("TST-PER-052.6")` method citations across `WorkoutMultiSourceSampleDiscoveryTest` (`4/4`), `WorkoutRepositoryTelemetryTest` (`22/22`, incl. trackless non-GPS table), `SingleSourceAttributionUiTest` (`6/6`, incl. visible `SPEED_PACE` `PACE -> SPEED` attribution), `TelemetryMetricGraphMultiSourceUiTest` (`2/2`), `AftermathExtendedTelemetryChartsTest` (`6/6`), `ChartHeaderInlineAlignmentUiTest` (`5/5`), `ElevationProfileOverlayTest` (`5/5`), `TrackOnMapAftermathViewModelTest` (`16/16`, incl. trackless propagation & `!isSameWorkout` reset), `TranslationParityTest` (`12/12`), and `ArchitectureConformanceContractTest` (`16/16`) — `94/94` PASS (`0` fail, `0` err, `0` skip), live `emulator-5554` (`APP_PID=6426`, `CRASH_LOG_LEN=0`), 3 `Rule 8.5` PNGs audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10484/`). |
| `1.0.121` | 2026-12-15 | Lane 3 Author (`ATT-10520`, `--as agent1`) | `ATT-10520` | Extended and verified (`[Verified]`) `TST-PER-041.4` with 5 `@Tst("TST-PER-041")` methods in `AthleteProfileViewModelHrvTest` (`18/18` PASS) verifying `PowerPhysiologyCalculator.resolveWorkoutTrainingLoad()` parity, `0.0` load for non-power/HR/RPE walks, sport-specific `hrTSS`, RPE-only `calculateRpeTss`, exact day-by-day `pmcSummaryFlow` parity, and reactive threshold recomputation (`FTP`/`HR_REST`/`HR_MAX`/`LTHR`) alongside `PowerPhysiologyCalculatorTest` (`22/22`) and dependent `AthleteProfile*` / reflection / navigation suites, `:app:detekt` `0` issues, and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10520/`. |
| `1.0.122` | 2026-12-15 | Lane 2 Author (`ATT-10581`, `--as agent1`) | `ATT-10581` | Extended and verified (`[Verified]`) `TST-PER-052.6` with `@Tst("TST-PER-052.6")` methods for `HRV_DFA_A1` & `HRV_RMSSD` across `WorkoutMultiSourceSampleDiscoveryTest` (`5/5`), `WorkoutRepositoryTelemetryTest` (`23/23`), and `SingleSourceAttributionUiTest` (`10/10`) — `38/38` PASS (`0` fail, `0` skip), compressed `Rule 8.5` PNG (`720x552`, `66 KB`) audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10581/`). |
| `1.0.123` | 2026-12-16 | Lane 3 Author (`ATT-10559`, `--as agent1`) | `ATT-10559` | Added `[Planned]` `TST-WKO-045` (`.1`–`.3`, symmetric with `REQ-WKO-045`) covering smart-recorded `7–9 s` continuous GPX suppression (`0` false pauses), `120 s` stationary break detection (`1` pause), `1-Hz` `6–15 s` pause preservation, explicit clock-split precedence, missing-coords/0-1 sample edge cases, and `< 5 m` GPS jitter discrimination (`N/A - 0 string changes`). |
| `1.0.124` | 2026-12-16 | Lane 3 Author (`ATT-10559`, `--as agent1`) | `ATT-10559` | Promoted `TST-WKO-045` (`.1`–`.3`) to `[Verified]` with verbatim `TestClass#testMethod` citations across `WorkoutPauseModelsAndDetectorTest` (`12/12`), `WorkoutPauseStatisticsTest` (`6/6`), and `WorkoutPauseRepositoryTest` (`6/6`) — `24/24` PASS (`0` fail, `0` skip, `0` new warnings). |
| `1.0.125` | 2026-12-16 | Lane 1 Author (`ATT-10558`, `--as agent1`) | `ATT-10558` | Extended and verified (`[Verified]`) `TST-SPT-009` with verbatim method citations for exact per-cluster `workoutIds` capture (`SportingJourneyInsightsRepositoryTest`), `WorkoutFilterCriteria` exact-ID matching & JSON round-trip (`WorkoutFilterCriteriaClusterTest`), `WorkoutSummariesViewModel` reactive filtering & echo stability (`WorkoutSummariesViewModelFilterTest`), branching `1×` vs `> 1×` Polar Radar drill-down + filtered Workouts list M3 chip dismissal/Light/Dark/AMOLED/`de`/`pl` `130%` `360.dp` (`PolarRadarMultiWorkoutDrillDownUiTest`, `SportingJourneyPolarRadarUiTest`), `ActiveFilterChipsRowClearAllContractTest`, `SportingJourneyLocalizationContractTest`, `TranslationParityTest`, and `ThemeColorCentralizationAuditTest` — `70/70` PASS (`0` failed, `0` skipped, `:app:detekt` `0` issues), 6 `Rule 8.5` PNGs audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10558/`). |
| `1.0.126` | 2026-12-16 | Lane 1 Author (`ATT-10551`, `--as agent1`) | `ATT-10551` | Refined `TST-RAD-005` (`.2`, `[Planned]`, symmetric with `REQ-RAD-005` `v1.0.115`) for event-based `highThreatPassCount`, `0.0..4.0 m` plausible passing clearance filtering, and spike-resistant speed extrema in `computeRadarTrafficSummaryFromSamples()` (`N/A - 0 string changes`). |
| `1.0.127` | 2026-12-16 | Lane 1 Author (`ATT-10551`, `--as agent1`) | `ATT-10551` | Promoted `TST-RAD-005` (`.2`, symmetric with `REQ-RAD-005` `v1.0.116`) to `[Verified]` (`RadarTrafficSummaryCalculatorTest 3/3`, `RadarTrafficSummaryTest 6/6`, `WorkoutRepositoryTelemetryTest 24/24` within `153/153` Tier-1 PASS; `:app:detekt` `0` issues; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10551/`; `N/A - 0 string changes`). |
| `1.0.128` | 2026-12-16 | Lane 2 Author (`ATT-10229`, `--as agent1`) | `ATT-10229` | Refined `TST-PER-045` (`[Planned]`, `.1`/`.3`/`.9`, symmetric with `REQ-PER-037` `v1.0.118`): added `[50, 600]` W FTP range-check tests, duplicate `workoutId` / `workoutId == 0L` timestamp-fallback deduplication tests in `evaluateConsensusGate()` and `evaluateHrConsensusGate()`, and historical `currentTimestampMs` consensus windowing tests in `HrvZoneComparisonMathTest.kt`. |
| `1.0.129` | 2026-12-16 | Lane 2 Author (`ATT-10229`, `--as agent1`) | `ATT-10229` | Promoted `TST-PER-045` to `[Verified]` (`HrvZoneComparisonMathTest` `22/22`, `HrvThresholdSummaryCardTest` `12/12`, `HrvThresholdSummaryCardNonFiniteUiTest` `1/1`, `WorkoutRepositoryHrvConsensusTest` `3/3`, `TrackOnMapAftermathViewModelTest` `16/16` within `200/200` Tier-1 PASS; live `emulator-5554` `CRASH_LOG_LINES=0`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10229/`). |
| `1.0.130` | 2026-12-20 | Lane 3 Author (`ATT-10634`, `--as agent1`) | `ATT-10634` | Refined `TST-SPT-009` (`[Planned]`, `.2`/`.3`, symmetric with `REQ-SPT-007` `v1.0.120`): specified SQLite & clustering verification for *Lieblingsstrecken*-first Polar Radar grouping + separate unlinked/orphaned clustering, plus behavioral Compose UI & `Rule 8.5` screenshot verification for solid vs. hollow-ring bubbles, 2-column `Favorite Routes` / `Unlinked` source filter chips, and `Route`/`Unlinked` readout metadata across Light/Dark/AMOLED and `de`/`pl` `130%` `360.dp`. |
| `1.0.131` | 2026-12-20 | Lane 3 Author (`ATT-10634`, `--as agent1`) | `ATT-10634` | Promoted `TST-SPT-009` (`.2`/`.3`, symmetric with `REQ-SPT-007` `v1.0.121`) to `[Verified]` with verbatim method citations (`PolarRadarRouteClusterGroupingUiTest` `6/6`, `SportingJourneyComponentsTest` `8/8`, `SportingJourneyInsightsRepositoryTest` `9/9`, `SportingJourneyPolarRadarUiTest` `8/8`, `PolarRadarMultiWorkoutDrillDownUiTest` `5/5`, `SportingJourneyLocalizationContractTest` `4/4`, `TranslationParityTest` `12/12` — `52/52` Tier-1 targeted PASS, `0` warnings), 5 `Rule 8.5` Light/Dark/AMOLED/`de`/`pl` `130%` `360.dp` PNGs audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10634/`). |
| `1.0.132` | 2026-12-21 | Lane 3 Author (`ATT-10634`, `--as agent1`) | `ATT-10634` | Stage 6 Bounce 1/5 heal: added Z-order test (`SportingJourneyComponentsTest.testPolarRadarBubbleZOrder_activeBubblesAlwaysDrawAboveDimmedColocatedBubbles`), 9-locale `<plurals>` singular & Polish `few` (`3 trasy`/`3 obszary`) + `DefaultRadarReadout` unnamed unlinked fallback test (`PolarRadarRouteClusterGroupingUiTest.testPolarRadar_singularPluralsAndDefaultRouteFallbackInEnDeAndPl`), re-verified `TranslationParityTest` + `150/150` `auto_gate` PASS, and re-audited re-captured Screenshot 05 via `read_file`. |
| `1.0.133` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Refined `TST-RAD-005` (`.1`–`.3`, `[Planned]`, symmetric with `REQ-RAD-005` `v1.0.122`) to verify `hasRadar=false` (`null`, card hidden) vs `hasRadar=true, totalVehicles=0` (full finite statistics, clean `–` when `minPassingDistanceM == null`, DE `360.dp` `Rule 8.5` screenshot, and safe zero-vehicle Strava/share suppression). |
| `1.0.134` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Promoted `TST-RAD-005` (`.1`–`.4`, symmetric with `REQ-RAD-005` `v1.0.123`) to `[Verified]` (`RadarTrafficSummaryCalculatorTest 6/6`, `RadarTrafficSummaryTest 8/8`, `RadarTrafficSummaryCardTest 13/13`, `RadarTrafficSummaryFormatterTest 7/7`, `WorkoutRepositoryTelemetryTest 26/26`, `StravaUploaderRadarSummaryTest 7/7`, `WorkoutRepositoryMarkerTest 5/5`, `WorkoutRepositoryExportStatusTest 3/3`, `SpeedFormatterTest 3/3` — `78/78` PASS; DE `360.dp` `Rule 8.5` PNG audited via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10732/`). |
| `1.0.135` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Stage 6 Bounce 1/5 heal on `TST-RAD-005.1`: expanded `WorkoutRepositoryTelemetryTest#testHasRadarData_recognizesNonNullZeroOvertakeAndMidRideRadar_andRejectsAllNullOrEmptyTables` for pre-created all-`NULL` 6-column non-radar tables, 0-row tables, mid-ride radar connects, and `RADAR_CLOSEST_DISTANCE_m`-only rides. |
| `1.0.136` | 2026-12-22 | Lane 2 Author (`ATT-10834`, `--as agent1`) | `ATT-10834` | Refined `TST-PER-042.3` and `TST-PER-052.6` (`[Planned]`): added verification for zero-lag centered recomputation of existing `HRV_* (HRV metrics)` columns without fabricating absent columns or touching sibling physical HRM columns, and suppression of the redundant virtual `HRV metrics` overlay in `WorkoutMultiSourceSampleDiscoveryTest` and `SingleSourceAttributionUiTest`. |
| `1.0.137` | 2026-12-22 | Lane 2 Author (`ATT-10834`, `--as agent1`) | `ATT-10834` | Promoted `TST-PER-042` and `TST-PER-052` to `[Verified]` following Tier-1 targeted verification (`79/79 PASS` across `HrvPostWorkoutRecomputerTest` `17/17`, `WorkoutMultiSourceSampleDiscoveryTest` `6/6`, `WorkoutRepositoryTelemetryTest` `26/26`, `SingleSourceAttributionUiTest` `11/11`, `ArchitectureConformanceContractTest` `16/16`, `DetailedDesignParityContractTest` `3/3`; `:app:detekt` `0` issues; `0` production warnings; `Rule 8.5` PNG audited via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10834/`). |
| `1.0.138` | 2026-12-23 | Lane 2 Author (`ATT-10733`, `--as agent1`) | `ATT-10733` | Refined `TST-WKO-040` (`.1`, `.3`, `.4`, `[Planned]`, symmetric with `REQ-WKO-040` `v1.0.127`): added `DurationInputTest.kt` covering segmented `HH:MM:SS` input, smart paste, blank `< 1h` hours, `MM/SS >= 60` & `00:00:00` validation, tracked/clear/sub-second hydration sync in `OfficialRaceResultFormCard`, and `360dp @ 1.3x` visual checks (`N/A - 0 string changes`). |
| `1.0.139` | 2026-12-23 | Lane 2 Author (`ATT-10733`, `--as agent1`) | `ATT-10733` | Promoted `TST-WKO-040` (`.1`, `.3`, `.4`, symmetric with `REQ-WKO-040` `v1.0.128`) to `[Verified]` following `53/53` targeted tests PASS across 7 suites (`DurationInputTest` `6/6`, `OfficialRaceResultUiTest` `7/7`, `RaceResultFormStateTest` `9/9`, `EditWorkoutRaceResultViewModelTest` `7/7`, `ManualRaceEntryTest` `8/8`, `ManualRaceEntryUiTest` `9/9`, `TriathlonRaceUiTest` `7/7`), `:app:detekt` `0` issues, `Rule 8.5` PNGs inspected via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10733/`). |
| `1.0.140` | 2026-12-23 | Lane 2 Author (`ATT-10733`, `--as agent1`) | `ATT-10733` | Stage 6 Bounce 1/5 heal re-verified (`TST-WKO-040` `[Verified]`): managed `TextFieldValue` cursor-at-end hydration/Backspace focus + `28.dp` `DurationTrailingFocusSpacer` + selection-aware non-empty smart paste in `DurationInput.kt` (`997` LoC); `DurationInputTest` expanded `6/6 -> 8/8` (`55/55` targeted PASS across 7 suites, `:app:detekt` `0` issues), live `emulator-5554` verified (EN + DE stress locale, `LOGCAT crash_len=0`, `4` PNGs `read_file`-inspected), and refreshed SHA-256 bundle (`docs/engineering/test_evidence/tickets/ATT-10733/`). |
| `1.0.141` | 2026-12-23 | Lane 1 Author (`ATT-10871`, `--as agent1`) | `ATT-10871` | Added `[Planned]` `TST-WKO-046` (`.1`–`.3`, symmetric with `REQ-WKO-046`) specifying behavioral Robolectric Compose UI verification (`WorkoutListScrollBehaviorUiTest.kt`) for top-anchored `DATE` prepend retention, post-tracking `EditWorkoutScreen` dismissal scroll-to-top, and manual mid-list edit scroll preservation (`N/A - 0 string changes`). |
| `1.0.142` | 2026-12-23 | Lane 1 Author (`ATT-10871`, `--as agent1`) | `ATT-10871` | Promoted `TST-WKO-046` (`.1`–`.3`) to `[Verified]` with verbatim `WorkoutListScrollBehaviorUiTest` (`4/4`) + `WorkoutSummariesLowBatteryAlertUiTest` (`8/8`) + `WorkoutSummariesTabbedScreenTest` (`5/5`) + `CollapsingTabHeaderScaffoldTest` (`2/2`) citations (`19/19` PASS, `0` warnings on touched production files), `Rule 8.5` PNG & live `emulator-5554` (`PID=16995`, `CRASH_LOG=0`) verification, and SHA-256 bundle (`docs/engineering/test_evidence/tickets/ATT-10871/`). |
| `1.0.143` | 2026-12-23 | Lane 1 Author (`ATT-10870`, `--as agent1`) | `ATT-10870` | Refined `TST-WKO-039` (`TST-WKO-039.1`, `[Planned]`, symmetric with `REQ-WKO-039` `v1.0.131`): updated verification spec for `7d/28d` EWMA ACWR, `MIN_CHRONIC_LOAD_FOR_ACWR = 20.0` gate (`19.99` vs `20.0`), `rawAcwr` (`C28 > 0.5`), and `currentChronicLoad28d`. |
| `1.0.144` | 2026-12-23 | Lane 1 Author (`ATT-10870`, `--as agent1`) | `ATT-10870` | Promoted `TST-WKO-039` (`TST-WKO-039.1`, symmetric with `REQ-WKO-039` `v1.0.132`) to `[Verified]` with verbatim passing `PowerPhysiologyCalculatorTest` citations (`22/22` PASS within `78/78` targeted Tier-1 PASS), `:app:detekt` `0` issues, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10870/`). |
| `1.0.145` | 2026-12-23 | Lane 3 Author (`ATT-10896`, `--as agent1`) | `ATT-10896` | Added `[Planned]` `TST-WKO-047` (`.1`–`.4`, symmetric with `REQ-WKO-047`) covering 4-tier structured load + secondary HR math, sport/date-specific threshold batch hydration, WorkoutDetails/WorkoutSummaryCompact Compose UI rendering, 9-locale parity, `de`/`pl` `360.dp @ 130%` screenshots, and live `emulator-5554` verification. |
| `1.0.146` | 2026-12-24 | Lane 3 Author (`ATT-10896`, `--as agent1`) | `ATT-10896` | Promoted `TST-WKO-047` (`.1`–`.4`, symmetric with `REQ-WKO-047` `v1.0.134`) to `[Verified]` with verbatim passing citations (`88/88` PASS across 10 suites incl. `TranslationParityTest`), 4 `Rule 8.5` PNGs audited via `read_file`, and live `emulator-5554` verification (`APP_PID=3863`, `CRASH_LINES=0`). |
| `1.0.147` | 2026-12-24 | Lane 3 Author (`ATT-10906`, `--as agent1`) | `ATT-10906` | Refined `TST-WKO-047` (`.1`–`.5`, `[Planned]`, symmetric with `REQ-WKO-047` `v1.0.135`): added `TST-WKO-047.4` covering `computeTrainingLoadPerHour` rate math/guards (`< 60 s`, `<= 0`, non-finite, Power/HR/RPE) and balanced 2-column `Load / h` layout, and updated `TST-WKO-047.3` & `.5` for `LocalFireDepartment` icon contrast and 9-locale `360.dp @ 130%` visual verification. |
| `1.0.148` | 2026-12-24 | Lane 3 Author (`ATT-10906`, `--as agent1`) | `ATT-10906` | Promoted `TST-WKO-047` (`.1`–`.5`, symmetric with `REQ-WKO-047` `v1.0.136`) to `[Verified]` with verbatim passing citations (`37/37` PASS across 5 suites incl. 9-locale `360.dp @ 130%` checks & `TranslationParityTest`), 3 `Rule 8.5` PNGs audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10906/`). |
| `1.0.149` | 2026-12-24 | Lane 1 Author (`ATT-10902`, `--as agent1`) | `ATT-10902` | Refined `TST-HRV-041` (added `.3`) and `TST-HRV-055` (`.3`) (`[Planned]`, symmetric with `REQ-HRV-041`/`REQ-HRV-055` `v1.0.139`) specifying verification for complete same-day wellness hydration, `DURATION_SLIDER` duration restoration, `hasUserEditedWellness == false`, HRV-row unbinding, manual-edit precedence, no-entry fallback preservation, and duplicate-free standalone re-entry editing/HRV-merging (`N/A - 0 string changes`). |
| `1.0.150` | 2026-12-24 | Lane 1 Author (`ATT-10902`, `--as agent1`) | `ATT-10902` | Promoted `TST-HRV-041` and `TST-HRV-055` (symmetric with `REQ-HRV-041`/`REQ-HRV-055` `v1.0.140`) to `[Verified]` with verbatim passing citations (`91/91` PASS across 6 MorningHrv ViewModel suites, `0` fail, `0` skip, `0` compiler warnings on modified files, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10902/`). |
| `1.0.151` | 2026-12-26 | Lane 1 Author (`ATT-10269`, `--as agent1`) | `ATT-10269` | Added `[Planned]` `TST-SPT-014` (`.1`–`.3`, symmetric with `REQ-SPT-010` `v1.0.141`) specifying unit, Robolectric Canvas/SQLite, Compose UI, and 9-locale parity verification for SportingJourney bitmap lifecycle/LruCache, `.mutate()` emblem bounds, preview error recovery, atomic PNG export, localized share text, ViewModel loading-trap & filter snapshotting, `ensureActive()` cancellation, chunked `ActiveDevices` SQL `WHERE`, and consolidated query parity. |
| `1.0.152` | 2026-12-26 | Lane 1 Author (`ATT-10269`, `--as agent1`) | `ATT-10269` | Promoted `TST-SPT-014` (`.1`–`.3`, symmetric with `REQ-SPT-010` `v1.0.142`) to `[Verified]` with verbatim passing `@Tst("TST-SPT-014.*")` citations across `SportingJourneyShareSheetUiTest` (`5/5`), `SportingJourneyPhotoStripTest` (`1/1`), `SportingJourneyCardRendererTest` (`5/5`), `SportingJourneyShareDispatchTest` (`5/5`), `SportingJourneyShareHelperTest` (`5/5`), `SportingJourneyViewModelTest` (`5/5`), `SportingJourneyRepositoryTest` (`15/15`), all sibling `ui.sportingjourney.*`, `TranslationParityTest` (`12/12`), and `ArchitectureConformanceContractTest` (`17/17`) — `190/190` PASS across `25` suites (`0` fail, `0` skip, `:app:detekt` `0` issues), `7` `Rule 8.5` & live `emulator-5554` PNGs audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10269/`). |
| `1.0.153` | 2026-12-26 | Lane 1 Author (`ATT-10270`, `--as agent1`) | `ATT-10270` | Added `[Planned]` `TST-SPT-015` (`.1`–`.3`, symmetric with `REQ-SPT-011` `v1.0.143`) specifying unit, Robolectric SQLite/Canvas, Compose UI, and 9-locale parity verification for standalone `RaceResults` badge parity, shared `evaluateRacePlacement`, compact-height/`130%` Canvas `coerceIn` safety, `NaN`/`Infinity` guards, Power+Speed EF cohort visibility/switcher, reactive `SP_UNITS` observation, canonical formatters, `pointerInput(Unit)` stability, and `ExplorerRitualGemCard` clamping. |
| `1.0.154` | 2026-12-26 | Lane 1 Author (`ATT-10270`, `--as agent1`) | `ATT-10270` | Promoted `TST-SPT-015` (`.1`–`.3`, symmetric with `REQ-SPT-011` `v1.0.144`) to `[Verified]` with verbatim passing `@Tst("TST-SPT-015.*")` citations across `SportingJourneyRepositoryTest` (`16/16`), `SportingJourneyCalculatorTest` (`28/28`), `SportingJourneyTelemetryRepositoryTest` (`4/4`), `SportingJourneyChartsUiTest` (`8/8`), `SportingJourneyTelemetryUiTest` (`7/7`), `SportingJourneyViewModelTest` (`6/6`), `SportingJourneyScreenUiTest` (`7/7`), sibling `ui.sportingjourney.*`, `SpeedFormatterTest` (`3/3`), `PaceFormatterTest` (`5/5`), `DistanceFormatterTest` (`3/3`), `TranslationParityTest` (`12/12`), and `ArchitectureConformanceContractTest` (`17/17`) — `211/211` PASS across `28` suites (`0` fail, `0` skip, `:app:detekt` `0` issues), `7` `Rule 8.5` Compose + live `emulator-5554` PNGs audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10270/`). |
