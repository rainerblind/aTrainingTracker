# Living Requirements: Post-Workout Analytics & Periods

**Document ID**: `DOC-REQ-PERIODS`  
**Version**: 1.0.152  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

**Domain**: `aftermath_periods`  
**Prefixes**: `PER`, `PERF`, `RAD`, `SPT`  
**Scope**: Post-workout analytics, period statistics, zone distributions, graphs and visual scrubbers (Feature-Structured Q1–Q5 Spec — `ATT-10445`).  
**Total Requirements**: 97

---

## 1. Period Summary Projection, Filtering & Timeline Analytics
*Stateless reactive projection of finished workouts into calendar-aware Day/Week/Month/Year periods, multi-sport header filtering, timeline bar charts, yearly contribution grids, and daily activity strips.*

### REQ-PER-004: Dual-Phase Hierarchical Periods Aggregation Strategy [Verified]
- **Tests**: `TST-PERF-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodsRepository.kt`, `PeriodData.kt`
- **Rationale**: Eliminates database lock contention and $O(N^2)$ re-grouping overhead to ensure sub-second startup and immediate period visibility (later superseded from SQLite caching to stateless in-memory projection under `REQ-PER-056`).
- **Description**: `PeriodsRepository` SHALL execute hierarchical `DAY`, `WEEK`, `MONTH`, and `YEAR` period aggregation in linear $O(N)$ pass complexity from finished workout summaries with bucketized incremental emission to the UI state flow.

---

### REQ-PER-005: Migration Status Progress Notification Labels [Verified]
- **Tests**: `TST-PERF-006`
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodsRepository.kt`, `MigrationStatus.kt`, `PeriodsTabsScreen.kt`
- **Rationale**: Enhances user transparency during complex background period processing tasks.
- **Description**: `PeriodsRepository.migrationStatus` and `PeriodsTabsScreen` SHALL expose a descriptive `MigrationStatus` model providing high-level operation titles and explicit Phase 1 (Reading) and Phase 2 (Syncing) labels whenever background period processing reports progress.

---

### REQ-PER-007: Reactive Period-Workout Association [Verified]
- **Tests**: `TST-PERF-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodsViewModel.kt`, `PeriodsRepository.kt`
- **Rationale**: Keeps Period List and Detail Map views synchronized automatically while workout records load or update in the background so no sessions are omitted due to partial loading states.
- **Description**: `PeriodsRepository` and `PeriodsViewModel` SHALL reactively project all finished workouts into their matching `DAY`, `WEEK`, `MONTH`, and `YEAR` period summaries and automatically emit updated period associations whenever backing workout collections load or change.

---

### REQ-PER-008: Precise Period Filtering [Verified]
- **Tests**: `TST-PER-009`, `TST-UNT-012`, `TST-UNT-013`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodsTabsScreen.kt`, `WorkoutSummariesViewModel.kt`, `WorkoutFilterCriteria.kt`
- **Rationale**: Ensures analytical depth when drilling down from a period sport highlight into the filtered Workouts list.
- **Description**: Navigating from a period summary highlight (`BSportType` or sub-sport) into `WorkoutSummariesViewModel` SHALL apply strict filtering honoring both the exact temporal start/end bounds of the selected period and the selected sport identity.

---

### REQ-PER-011: Longest Workout Metric Display [Verified]
- **Tests**: `TST-PER-014`, `TST-PER-015`, `TST-PER-016`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodsRepository.kt`, `PeriodSummaryCard.kt`, `PeriodData.kt`
- **Rationale**: Surfaces each sport group's standout longest workout directly on period summary cards alongside aggregate duration and workout count (grounded in `PeriodsRepository.groupedPeriods` after `REQ-PER-056` decommissioned `PeriodSummaries.db`).
- **Description**:
  - **REQ-PER-011.1** (*Longest Workout Highlight & Header Totals*): `PeriodsRepository` and `PeriodSummaryCard` SHALL display total duration and workout count in card headers alongside the longest finished workout's name, active duration, total distance, and total ascent formatted in the athlete's active localized unit system.
- **Invariants**: All displayed metrics preserve active Metric/Imperial unit parity (`Rule 36`).

---

### REQ-PER-014: Immediate Period View Reactive Synchronization on Workout Finalization [Verified]
- **Tests**: `TST-PER-020`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodsRepository.kt`, `PeriodsViewModel.kt`, `WorkoutRepository.kt`
- **Rationale**: Guarantees newly finished workouts appear immediately across Day, Week, Month, and Year analytics views even on fresh profiles without requiring app restart (`ATT-3056`, evolved via `REQ-PER-056` reactive projection).
- **Description**:
  - **REQ-PER-014.1** (*Reactive Finalization Emission & Finished-Only Gating*): `PeriodsRepository.groupedPeriods` SHALL reactively recompute affected `DAY`, `WEEK`, `MONTH`, and `YEAR` summaries immediately upon finished-workout updates in `WorkoutRepository.allWorkouts`, strictly excluding unfinished workouts (`!finished`) and rendering populated period cards on clean profiles without app restart.
- **Invariants**: Exclusion of unfinished workouts (`FINISHED = 1` / `it.finished`), `O(1)` reactive consistency (`REQ-PER-056`), and non-blocking execution preserved.

---

### REQ-PER-015: Calendar-Aware Period Boundaries Across DST Transitions, Sentinel Epoch Symmetry, and Local Day PMC Bucketing [Verified]
- **Tests**: `TST-PER-021`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodsRepository.kt`, `WorkoutDataMapper.kt`, `PowerPhysiologyCalculator.kt`
- **Rationale**: Eliminates 1-hour overlap/omission across DST transitions (`23h`/`25h` days), establishes sentinel `timestampS = 0L` symmetry on date-parse errors, and buckets daily TSS strictly by the athlete's local calendar day (`ATT-4016`).
- **Description**:
  1. *Calendar-Aware Local Timezone Period Boundaries (`REQ-PER-015.1`)*: `PeriodsRepository` SHALL evaluate inclusive day and week end boundaries via local timezone calendar arithmetic (`plusDays(1)` / `plusWeeks(1)` at start-of-day minus `1s`), terminating at `82,799s` on 23-hour spring-forward days and `89,999s` on 25-hour fall-back days while preserving `getPeriodSortKey` lexicographical string contracts (`yyyy-MM-dd`, `yyyy-Www`, `yyyy-MM`, `yyyy`).
  2. *WorkoutDataMapper Epoch-Zero Sentinel Parity & Invalid Timestamp Guarding (`REQ-PER-015.2`)*: On invalid or unparseable start-time strings, `WorkoutDataMapper.formatDateTime` SHALL pair sentinel `timestampS = 0L` with `Instant.EPOCH` in `ZoneId.systemDefault()` while `PeriodsRepository` excludes any workout with `timestampS <= 0L`.
  3. *Local-Timezone Day Bucketing in PMC Evolution (`REQ-PER-015.3`)*: `PowerPhysiologyCalculator.computePerformanceManagementChart` SHALL bucket each workout sample and `nowDayIndex` to the athlete's local calendar epoch day via an injectable `zoneId: ZoneId = ZoneId.systemDefault()`.
  4. *Invariant Preservation (`REQ-PER-015.4`)*: `getPeriodSortKey` lexicographical formatting and Banister/Coggan EWMA impulse-response equations (`CTL` $\tau=42$, `ATL` $\tau=7$, `TSB`) SHALL remain unchanged.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `Europe/Berlin` spring-forward (`23h`) and fall-back (`25h`) DST transitions, *Then* day bounds end at `+82,799s` and `+89,999s` respectively without missing 23:30 workouts or pulling Monday 00:15 workouts into Sunday.

---

### REQ-PER-016: Period Rebuild Flow Projection, Single-Owner Tracking Finalization Orchestration & Shared Metadata Mapping [Verified]
- **Tests**: `TST-PER-022`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodsRepository.kt`, `WorkoutRepository.kt`
- **Rationale**: Eliminates redundant period rebuilds triggered by non-period workout updates (export status edits, notes/title edits, progressive chunk loads) and establishes single-owner finalization dispatch (`ATT-4019`, preserved under `REQ-PER-056`).
- **Description**:
  1. *Period-Relevant Flow Projection & Deduplication (`REQ-PER-016.1`)*: `PeriodsRepository` SHALL project and deduplicate `WorkoutRepository.allWorkouts` using `distinctUntilChangedBy` over period-relevant workout fields (`id`, `startTimeS`, `activeTimeSec`, spatial bounds, sport, and aggregates) so non-period updates trigger zero redundant period recomputations.
  2. *Single-Owner Finalization Orchestration (`REQ-PER-016.2`)*: `WorkoutRepository` SHALL serve as the single authoritative orchestrator propagating finalized sessions without duplicate direct finish listeners in `PeriodsRepository`.
- **Invariants**: Immediate period update on workout completion (`REQ-PER-014`) and zero redundant rebuilds on export/note mutations (`REQ-STB-020.3`) preserved.

---

### REQ-PER-018: Continuous Timeline PeriodBarGraph, Sub-Hour Value Formatting & Sport/Metric Modes [Verified]
- **Tests**: `TST-PER-024`, `TST-PER-028`, `TST-PER-029`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodBarGraph.kt`, `PeriodsTabsScreen.kt`
- **Rationale**: Renders continuous chronological timelines including rest buckets, legible sub-hour labels, sport-stacked proportions, and bidirectional list synchronization (`ATT-4478`).
- **Description**:
  1. *Timeline Gap Interpolation & Rest Buckets (`REQ-PER-018.1`)*: `PeriodBarGraph` SHALL generate continuous chronological buckets with non-interactive baseline ticks (`2.dp` height, disabled tint) for zero-volume rest periods across Days, Weeks, and Months.
  2. *Sub-Hour Duration & Period Axis Formatting (`REQ-PER-018.2`)*: `PeriodBarGraph` SHALL format durations `< 60s` as `<1m`, `< 60m` as `${m}m`, `1h..10h` with one decimal or integer hours, and `> 10h` as `${h}h`, pairing each bar with a compact X-axis identifier (`W42`, month, year).
  3. *Sport-Stacked Proportions & Metric Switching (`REQ-PER-018.3`)*: `PeriodBarGraph` SHALL color proportional stacked segments by `BSportType` (`BIKE`, `RUN`, `OTHER`) and dynamically scale bar heights across `Duration`, `Distance`, and `Ascent` metric modes.
  4. *Bidirectional Scroll & Navigation Synchronization (`REQ-PER-018.4`)*: Tapping an active bar SHALL scroll the period list to the corresponding card while list scrolling keeps `PeriodBarGraph` centered on the active visible period.
  5. *Empty-List Resilience & Localization Parity (`REQ-PER-018.5`)*: `PeriodBarGraph` SHALL render safely without crashing on empty or single-item period lists with 9-locale parity for all metric and accessibility labels.

---

### REQ-PER-022: Periods Sport Type Header Filtering & Multi-Sport Projections [Verified]
- **Tests**: `TST-PER-028`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodsTabsScreen.kt`, `PeriodsViewModel.kt`, `PeriodData.kt`, `PeriodsRepository.kt`
- **Rationale**: Allows athletes to isolate Bike, Run, or Other discipline summaries consistently across bar graphs, cards, and map previews while preventing empty-selection blank screens (`ATT-4770`, `ATT-5828`).
- **Description**:
  1. *Canonical Sport Header Buttons (`REQ-PER-022.1`)*: `PeriodsTabsScreen` SHALL display compact toggleable sport icon buttons in canonical order `[BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN]` (`Other` far right, `Rule 57`) with full-opacity active and dimmed inactive states.
  2. *Default Selection & Non-Empty Guard (`REQ-PER-022.2`)*: `PeriodsViewModel` SHALL initialize selected sports to `{BIKE, RUN}` and ignore deselection of the final active sport so the active filter set never becomes empty.
  3. *Reactive Multi-Sport Summary Projection (`REQ-PER-022.3`)*: `PeriodsViewModel.filterPeriodSummary()` SHALL recompute `sportStats`, aggregate totals (`totalWorkouts`, `totalDurationSec`, `totalDistance`), preview tracks, and extrema markers strictly for selected sports and omit periods with zero matching workouts.
  4. *Synchronized Downstream Rendering (`REQ-PER-022.4`)*: `PeriodsTabsScreen`, `PeriodBarGraph`, `PeriodSummaryCard`, and `PeriodMapScreen` SHALL observe filtered period summaries and update immediately upon filter toggles without redundant database re-queries.
  5. *Test Determinism (`REQ-PER-022.5`)*: `PeriodsViewModel` SHALL accept injectable background dispatchers so reactive projections preserve 9-locale parity and deterministic verification without uncleaned background coroutines.

---

### REQ-PER-023: PeriodBarGraph Full Distance & Imperial Unit Parity [Verified]
- **Tests**: `TST-PER-029`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodBarGraph.kt`
- **Rationale**: Replaces cramped `"k"` shorthand with explicit SI/Imperial units and expanded Day/Week bar spacing to avoid label overlap (`ATT-4771`).
- **Description**:
  1. *Standard Metric Distance Formatting (`REQ-PER-023.1`)*: Under `MyUnits.METRIC`, `PeriodBarGraph` SHALL format distances `< 1000 m` as `${m}m`, `1000 m..<10 km` with 1 decimal `km`, and `>= 10 km` as rounded integer `km`.
  2. *Imperial Distance Formatting (`REQ-PER-023.2`)*: Under `MyUnits.IMPERIAL` (`1609.344 m/mi`), `PeriodBarGraph` SHALL format distances `< 0.1 mi` as `<0.1mi`, `0.1..<10 mi` with 1 decimal `mi`, and `>= 10 mi` as rounded integer `mi`.
  3. *Ascent Unit Parity (`REQ-PER-023.3`)*: In `PeriodBarMetric.ASCENT` mode, `PeriodBarGraph` SHALL format elevation gain as `${m}m` under Metric and `${ft}ft` (`0.3048 m/ft`) under Imperial.
  4. *Non-Overlapping Bar Geometry (`REQ-PER-023.4`)*: `PeriodBarGraph` SHALL allocate `24.dp` Day bar width, `32.dp` Week bar width, and `6.dp` inter-bar spacing so full `"km"` and `"mi"` labels remain centered without adjacent collisions.
  5. *Duration Format Preservation (`REQ-PER-023.5`)*: Distance and ascent unit updates SHALL preserve `<1m`, `${m}m`, and `${h}h` duration formatting unchanged.

---

### REQ-PER-025: GitHub-Style Yearly Activity Contribution Grids per BSportType in Periods (Years) [Verified]
- **Tests**: `TST-PER-031`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `YearlyContributionGrid.kt`, `PeriodSummaryCard.kt`, `PeriodsTabsScreen.kt`, `PeriodsViewModel.kt`, `PeriodBarGraph.kt`
- **Rationale**: Visualizes seasonal consistency, volume blocks, and rest windows inside `PeriodType.YEAR` cards slaved to the master sport/metric controls (`ATT-4849`, `ATT-5076`, `ATT-5193`, `ATT-5194`).
- **Description**:
  1. *Year-Only Scope (`REQ-PER-025.1`)*: `YearlyContributionGrid` SHALL render exclusively on `PeriodSummaryCard` instances where `periodType == PeriodType.YEAR`.
  2. *Master Metric & Sport Authority (`REQ-PER-025.2`)*: `YearlyContributionGrid` SHALL slave cell intensity to the hoisted master `PeriodBarMetric` (`DURATION`, `DISTANCE`, `ASCENT`) and filter visible grids strictly by active `selectedSports`.
  3. *Matrix Mapping & 2-Day Axis Label Cadence (`REQ-PER-025.3`)*: `YearlyContributionGrid` SHALL render a `7 x 53` Mon–Sun ISO week matrix with `Jan..Dec` column headers and unclipped narrow day labels on Monday, Wednesday, Friday, and Sunday (`shouldShowDayOfWeekLabel`).
  4. *Canonical Multi-Sport Ordering (`REQ-PER-025.4`)*: One embedded contribution grid SHALL render per enabled sport having `>= 1` workout in that year in canonical `[Bike, Run, Other]` order.
  5. *Quartile Shading & Sport Color Ramps (`REQ-PER-025.5`)*: Each matrix cell SHALL render muted Level 0 for rest days and quartile Levels `1..4` tinted with the sport's canonical `TTColor` palette (`BikeSportBarColor`, `RunSportBarColor`, `OtherSportBarColor`).
  6. *Interactive Day Drill-Down (`REQ-PER-025.6`)*: Tapping an active day cell SHALL highlight the day, display its unit-formatted metric total, and support navigating to that day's workout list.
  7. *In-Memory Storage & 9-Locale Parity (`REQ-PER-025.7`)*: Yearly daily contribution matrices SHALL compute in memory on `PeriodSummary` with 9-locale string parity.
  8. *Borderless Embedded Placement (`REQ-PER-025.8`)*: Each sport's contribution grid SHALL embed directly inside its `SportStatsRow` below the main summary header without duplicate borders or sport headers while keeping the intensity legend.
  9. *Initial Viewport Auto-Scroll & Free Manual Scroll (`REQ-PER-025.9`)*: Upon initial composition, the grid SHALL scroll current calendar years to align the current ISO week at the trailing edge and past years to the end of the year, while permitting unrestricted manual bidirectional scrolling thereafter.

---

### REQ-PER-027: Embedded Daily Activity Intensity / Mini-Bar Strip for Months & Weeks in SportStatsRow [Verified]
- **Tests**: `TST-PER-035`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DailyActivityStrip.kt`, `PeriodSummaryCard.kt`, `PeriodData.kt`, `PeriodsRepository.kt`, `PeriodsViewModel.kt`
- **Rationale**: Brings daily pattern visibility to Month and Week `SportStatsRow` panels matching `YearlyContributionGrid`'s sport palette and drill-down behavior (`ATT-5195`, `ATT-5280`).
- **Description**:
  1. *Month & Week Temporal Scope (`REQ-PER-027.1`)*: `DailyActivityStrip` SHALL render inside each sport's `SportStatsRow` strictly when `periodType == PeriodType.MONTH` or `periodType == PeriodType.WEEK`.
  2. *In-Memory Hydration & Sport Filtering (`REQ-PER-027.2`)*: `PeriodsRepository` SHALL compute per-sport daily contribution totals in memory for `PeriodsViewModel.filterPeriodSummary()` to filter according to active `selectedSports`.
  3. *Week 7-Column & Month Calendar-Day Layout (`REQ-PER-027.3`)*: `DailyActivityStrip` SHALL render 7 Mon–Sun columns with localized day initials for Week periods and non-scrolling columns for all `28..31` calendar days with milestone labels (`1`, `10`, `20`, last day) for Month periods.
  4. *Proportional Scaling & Rounded-Top / Sharp-Bottom Geometry (`REQ-PER-027.4`)*: Active bars SHALL scale proportionally against the sport's period peak metric (`clamp(V_day / V_max, 0.15, 1.0)`) with rounded top corners (`2.dp`/`3.dp`) and flat flush sharp bottom corners (`Rule 69`) without outer container bottom clipping.
  5. *Semantic Sport Palette (`REQ-PER-027.5`)*: Active daily bars SHALL render using `TTColor.BikeSportBarColor`, `RunSportBarColor`, and `OtherSportBarColor` with muted baseline tracks on zero-volume rest days.
  6. *Interactive Day Selection & Drill-Down (`REQ-PER-027.6`)*: Tapping a day bar SHALL toggle a formatted day metric banner (`TimeFormatter`, `DistanceFormatter`, `AltitudeFormatter`) whose tap navigates to that day's workout list.
  7. *Borderless Embedded Placement (`REQ-PER-027.7`)*: `DailyActivityStrip` SHALL embed directly inside `SportStatsRow` below sport totals and above sub-sport / longest-workout dividers without extra outer borders.
  8. *9-Language Localization Parity (`REQ-PER-027.8`)*: All user-facing labels and accessibility semantics in `DailyActivityStrip` SHALL maintain 100% 9-locale parity.

---

### REQ-PER-028: Period Summary Date Range & Chart Metric Label Active Locale Formatting [Verified]
- **Tests**: `TST-PER-036`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodBarGraph.kt`, `PeriodsRepository.kt`, `DateTimeUtils.kt`, `PeriodSummaryCard.kt`
- **Rationale**: Eliminates hardcoded US date orders and decimal dots in German/European locales across weekly headers and bar graph labels (`ATT-4476`, `ATT-4771`).
- **Description**:
  1. *Active-Locale Weekly Date Range Formatting (`REQ-PER-028.1`)*: Weekly `periodDateRange` headers SHALL format day/month order according to the active `Locale` (`2. Nov. – 8. Nov.` in `de_DE` vs `Nov 2 – Nov 8` in `en_US`).
  2. *Dynamic UI Locale Resolution (`REQ-PER-028.2`)*: `PeriodSummaryCard` and `PeriodMapScreen` SHALL dynamically resolve weekly range strings from `startTimestampS` and `endTimestampS` using the current locale whenever available so locale switches update headers immediately.
  3. *Locale-Aware Decimal Separators (`REQ-PER-028.3`)*: `PeriodBarGraph.formatMetricValue` SHALL format decimal duration (`1h..10h`) and distance (`km`/`mi`) labels using the active locale's `DecimalFormatSymbols` separator.
  4. *Non-Decimal & Key Invariance (`REQ-PER-028.4`)*: Non-decimal labels (`<1m`, `${m}m`, integer `${h}h`, integer km/mi) and period sort keys SHALL remain unchanged.

---

### REQ-PER-043: Safe Eager ViewModel Initialization Order for Periods & Route Clusters (`ATT-8569`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Safe eager ViewModel init-order initialization for Periods and Route Clusters
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PER-051`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `PeriodsViewModel.kt`, `WorkoutClustersViewModel.kt`
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Eager synchronous `StateFlow` emission during construction (`Dispatchers.Main.immediate`) previously dereferenced `_peekedWorkoutDataWithTrack` before property initialization ran (`ATT-8569`).
- **Description**:
  1. *`PeriodsViewModel` Pre-Init Property Initialization (`REQ-PER-043.1`)*: `PeriodsViewModel` SHALL initialize `_peekedWorkoutDataWithTrack` and every property referenced during initialization strictly before running `init` collectors while continuing to reconcile peeked workout headers in-place without mutating `WorkoutData.workoutName`.
  2. *`WorkoutClustersViewModel` Pre-Init Safety (`REQ-PER-043.2`)*: `WorkoutClustersViewModel` SHALL initialize `_peekedWorkoutDataWithTrack` and all backing properties prior to executing `init` refresh and mutation-observation subscriptions.

---

### REQ-PER-056: Stateless Reactive In-Memory Period Projection & PeriodSummaries.db Decommissioning [Verified]
- **Tests**: `TST-PER-056`
- **Tickets**: `ATT-8131`
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodsRepository.kt`, `PeriodsViewModel.kt`, `WorkoutRepository.kt`, `DatabaseSchemaRegistry.kt`, `MigrationEngine.kt`, `BulkImportBatchContext.kt`, `TrainingApplication.java`
- **Localization Parity**: `N/A - no new UI strings`
- **Rationale**: `WorkoutRepository.allWorkouts` already holds workout summaries in memory, whereas materialized `PeriodSummaries.db` (`519` LoC, `DB_VERSION = 27`) caused stale totals after `cropWorkout` or edits at unchanged workout counts and duplicated mapping logic (`ATT-8131`).
- **Description**:
  1. *Decommission Materialized Period Cache (`REQ-PER-056.1`)*: `PeriodSummaries.db` and its SQLite database manager SHALL remain removed from production code and `DatabaseSchemaRegistry`, leaving `PeriodsRepository` with zero SQLite or `WorkoutDataMapper` dependencies.
  2. *Reactive In-Memory Period Projection (`REQ-PER-056.2`)*: `PeriodsRepository.groupedPeriods` SHALL project finished workouts (`finished && startTimeS > 0L`) from `WorkoutRepository.allWorkouts` onto a background worker dispatcher deduplicated via `toPeriodProjectionKey()`, emitting `[DAY, WEEK, MONTH, YEAR]` sorted `sortKey DESC` with DST-safe bounds, active-locale headers, `sportStats`/`LongestWorkout`, spatial anchors (`<= 5`), `regionSummaries`/`primaryRegionSummary`/`<= 8` preview tracks, contribution matrices, and `migrationStatus = null`.
  3. *Instant Crop/Edit Consistency & Live Guard (`REQ-PER-056.3`)*: Finished-workout mutations (`cropWorkout`, edits, sport changes, deletions, imports, completion) SHALL trigger immediate recomputation of all period tiers while non-period edits and 1-Hz unfinished live ticks trigger zero recomputations.
  4. *Obsolete Disk Cleanup & Legacy Backup Restore (`REQ-PER-056.4`)*: App startup SHALL asynchronously delete obsolete `PeriodSummaries*` database files (persisting completion only when all deletions succeed without I/O error) while legacy `.attbackup` restores containing `PeriodSummaries.db` succeed cleanly and purge restored `PeriodSummaries*` files post-swap.
- **Invariants**: Exact `PeriodSummary` UI contracts, `REQ-PER-015` DST bounds, `REQ-PER-016.1` projection dedup, `REQ-PER-039` memory bounds, `REQ-PER-046` primary region selection, and `REQ-MIG-041` backup restore parity preserved.

---

## 2. Period Spatial Heatmaps, Multi-Region Detection & Route Clusters
*Adaptive period map scalability, spatial multi-region partitioning and place-name geocoding, line-density route-frequency heatmaps, lazy bounded path caching, and route-cluster in-memory synchronization.*

### REQ-PER-001: Cluster Detail Visualization Loading Latency [Implemented]
- **Tests**: `TST-PERF-002`, `TST-PERF-004`, `TST-BUG-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClustersViewModel.kt`, `WorkoutClusterRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutClusterHeatmapScreen.kt`
- **Rationale**: Ensures responsive interactive exploration when analyzing recurring route families.
- **Description**: `WorkoutClustersViewModel`, `WorkoutClusterRepository`, and `WorkoutClusterHeatmapScreen` SHALL load and render the Heatmap and workout list of a Workout Cluster within `1 second` for route families containing up to `50` sessions.

---

### REQ-PER-002: Cluster Map State Latest-Selection Synchronization [Implemented]
- **Tests**: `TST-BUG-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Implementation**: `WorkoutClustersViewModel.kt`
- **Rationale**: Guarantees data consistency and prevents stale map overlays during rapid navigation between clusters.
- **Description**: `WorkoutClustersViewModel` SHALL ensure that only the map state (heatmap, tracks, and markers) belonging to the most recently selected Workout Cluster is retained and displayed, preventing out-of-order race overwrites during rapid navigation.

---

### REQ-PER-003: Cluster Initial Loading Progress Notification [Verified]
- **Tests**: `TST-PERF-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClustersViewModel.kt`, `WorkoutClustersTabsScreen.kt`, `WorkoutClusterRepository.kt`
- **Rationale**: Provides immediate transparent feedback during cold Route Cluster loading and self-healing.
- **Description**: `WorkoutClusterRepository` and `WorkoutClustersTabsScreen` SHALL display a detailed `MigrationStatus` progress card during initial loading and self-healing of Workout Clusters so users observe active background progress.

---

### REQ-PER-006: Cluster Recalculation Multi-Phase Progress Notification [Verified]
- **Tests**: `TST-PERF-007`, `TST-PERF-009`, `TST-PERF-010`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `WorkoutClustersViewModel.kt`
- **Rationale**: Keeps full route-cluster recalculation transparent and consistent with progressive background feedback patterns.
- **Description**: `WorkoutClusterEngine` and `WorkoutClusterRepository` SHALL report multi-phase progress updates (`MigrationStatus`) throughout full recalculation or migration of Workout Clusters.

---

### REQ-PER-009: Detail Map Sport Filtering [Verified]
- **Tests**: `TST-PER-012`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodMapScreen.kt`, `InteractivePeriodMap.kt`, `PeriodsViewModel.kt`
- **Rationale**: Focuses period detail map tracks, markers, and heatmaps on the athlete's selected disciplines (`REQ-PER-024.5` master sport filter).
- **Description**: `PeriodMapScreen` and `InteractivePeriodMap` SHALL filter displayed tracks, markers, and heatmaps according to the active sport selection without leaving stale tracks or markers visible.

---

### REQ-PER-010: Uniform Period Heatmap Visualization [Verified]
- **Tests**: `TST-PER-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapUtils.kt`, `PeriodMapUtils.kt`, `InteractivePeriodMap.kt`, `PolylineHeatmapTileProvider.kt`
- **Rationale**: Preserves legibility of underlying terrain and labels while visualizing spatial training coverage across the entire period within memory bounds.
- **Description**: `PeriodMapUtils` and `InteractivePeriodMap` SHALL render a translucent period heatmap representing all recorded workout paths across the period within configured memory point limits while keeping base map features legible.

---

### REQ-PER-012: Period Map Scalability, Memory Budget & Adaptive Layering Invariant [Verified]
- **Tests**: `TST-PER-018`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodsViewModel.kt`, `PeriodMapScreen.kt`, `InteractivePeriodMap.kt`, `AndroidManifest.xml`
- **Rationale**: Prevents OOM crashes and map-layer stalls across multi-year periods containing hundreds of workouts.
- **Description**:
  1. *Adaptive Vector vs. Heatmap Layering (`REQ-PER-012.1`)*: When a period exceeds `MAX_VECTOR_WORKOUTS = 30`, `InteractivePeriodMap` SHALL suppress full-member vector polylines/markers and render the raster heatmap alongside prominent spatial anchor tracks and extrema markers.
  2. *Interactive Single-Track Inspection (`REQ-PER-012.2`)*: Tapping or peeking an individual workout inside a large period SHALL render that single workout's interactive highlighted vector polyline (`peekedTracks`) without promoting background sessions to vector paths.
  3. *Small-Period Vector Detail (`REQ-PER-012.3`)*: When active displayed workouts are within `<= 30` (e.g., Day periods or narrow sport filters), individual member vector tracks and markers SHALL render according to `REQ-PER-024` layering rules.
  4. *Memory-Budgeted Path Decoding (`REQ-PER-012.4`)*: `PeriodsViewModel` SHALL enforce point budgets on decoded period paths to avoid duplicate in-memory track graphs.
  5. *Process Large-Heap Headroom (`REQ-PER-012.5`)*: `AndroidManifest.xml` SHALL declare `android:largeHeap="true"` so high-resolution GIS tile overlays and heatmaps retain sufficient heap headroom.

---

### REQ-PER-013: Multi-Region Period Map Viewport Detection & Adaptive Bounding [Verified]
- **Tests**: `TST-PER-019`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SpatialRegionEngine.kt`, `PeriodsViewModel.kt`, `InteractivePeriodMap.kt`, `PeriodMapScreen.kt`, `PeriodSummaryCard.kt`
- **Rationale**: Avoids framing intercontinental period maps over empty oceans between distant training locations (e.g., Europe vs California) by partitioning sessions into regional clusters and focusing on the dominant training region (`ATT-1151`).
- **Description**:
  1. *Haversine Connected-Component Clustering & Fast-Path (`REQ-PER-013.1`)*: `SpatialRegionEngine.detectRegions()` SHALL partition GPS workouts using `REGION_CLUSTER_THRESHOLD_METERS = 75 km` while returning a single region in $O(1)$ whenever the global envelope diagonal is `< 60 km` or `<= 1` GPS workout exists.
  2. *Deterministic Dominant Region Ranking (`REQ-PER-013.2`)*: When multiple regions exist, `SpatialRegionEngine` SHALL rank regions deterministically by `(workoutCount DESC, totalDistanceMeters DESC, mostRecentTimestampS DESC)` and designate index `0` as `isPrimary = true`.
  3. *Primary Region Initial Framing (`REQ-PER-013.3`)*: `PeriodSummaryCard` thumbnails and `InteractivePeriodMap` detail maps SHALL frame their initial viewport strictly onto the primary region's bounds.
  4. *Antimeridian & Polar Normalization (`REQ-PER-013.4`)*: For regions crossing `180°` longitude, `SpatialRegionEngine` SHALL construct wrapped `LatLngBounds` spanning the local `< 180°` corridor while clamping latitudes to `[-85°, 85°]`.
  5. *Interactive Region Switcher Row (`REQ-PER-013.5`)*: When `regions.size > 1`, `PeriodMapScreen` SHALL display a horizontally scrollable region switcher row (primary, secondary regions, and `"All Regions"`) animating the camera to selected bounds, and hide the bar completely when `regions.size <= 1`.
  6. *Off-Main-Thread Clustering & Saved-State Persistence (`REQ-PER-013.6`)*: `PeriodsViewModel` SHALL execute region detection off the main UI thread on a background worker dispatcher and preserve `selectedRegionId` in `SavedStateHandle` across configuration changes.
- **Invariants**: Single-region camera framing, `<= 30` vector threshold (`REQ-PER-012`), and 9-locale chip string parity preserved.

---

### REQ-PER-017: True Line-Density Period Heatmap Visualization [Verified]
- **Tests**: `TST-PER-023`, `TST-PER-025`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodMapUtils.kt`, `PeriodSummaryCard.kt`, `PolylineHeatmapTileProvider.kt`
- **Rationale**: Replaces 2D point-cloud Gaussian heatmap downsampling (`maxPoints`) with crisp additive polyline tile rasterization (`ATT-4480`, `ATT-4594`).
- **Description**:
  1. *Generic `TileProvider` & True Line-Density Rasterization (`REQ-PER-017.1`)*: `PeriodMapVisuals` and `PeriodMapUtils.getPeriodMapVisuals` SHALL construct `PolylineHeatmapTileProvider` across Week, Month, and Year periods using simplified paths directly without `densifyPath()` point clouds.
  2. *Calibrated Per-Period Dynamic Range (`REQ-PER-017.2`)*: Intensity scaling and translucency SHALL adapt per `PeriodType` (Week lighter, Month balanced, Year high dynamic range) to keep underlying street labels legible.
  3. *Day-Period Null Heatmap (`REQ-PER-017.3`)*: Day periods (`PeriodType.DAY`) SHALL return `heatmapProvider = null` so single-day vector tracks render directly.

---

### REQ-PER-019: Full-Period Asynchronous Mini-Map Preview & Background Simplification Pipeline [Verified]
- **Tests**: `TST-PER-025`, `TST-PER-034`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodSummaryCard.kt`, `PeriodMapUtils.kt`, `PeriodsRepository.kt`
- **Rationale**: Keeps `LazyColumn` scrolling smooth at 60 fps while preserving shared-corridor resolution and hard aggregate vertex bounds (`ATT-4477`, `ATT-4772`, `ATT-4930`).
- **Description**:
  1. *Background Polyline Decoding & Clustering (`REQ-PER-019.1`)*: Polyline decoding, Douglas-Peucker simplification, spatial region clustering, and tile provider instantiation for `PeriodCardMapState` SHALL execute exclusively on background worker threads with zero main-thread decoding during list scrolling.
  2. *Adaptive Douglas-Peucker Vertex Budgets (`REQ-PER-019.2`)*: Simplification SHALL start from calibrated base tolerances (`DAY 5.0m`, `WEEK 5.0m`, `MONTH 6.0m`, `YEAR 8.0m`) and escalate tolerance adaptively so aggregate vertices remain `<= 2,000` (`MAX_CARD_MINI_MAP_VERTICES`) on summary cards and `<= 8,000` (`MAX_DETAILED_MAP_VERTICES`) on detail maps.
  3. *Background Multi-Region Framing & Badge Counts (`REQ-PER-019.3`)*: `PeriodCardMapState` SHALL resolve multi-region clusters (`> 75 km`) off the UI thread, framing the thumbnail on the primary region and exposing distinct region and primary-track counts.
  4. *Heatmap Preference & Vector Polyline Suppression (`REQ-PER-019.4`)*: For periods exceeding `MAX_PERIOD_VECTOR_TRACKS = 30` with an active heatmap provider, `PeriodSummaryCard` SHALL suppress individual vector polylines (`renderVectorPolylines = false`) and prioritize `summary.polylines` when building `PeriodCardMapState`.
  5. *Empty-GPS Graceful Degradation (`REQ-PER-019.5`)*: When a period has empty or invalid GPS data, the preview pipeline SHALL emit an empty ready state without exceptions so cards display the localized no-GPS fallback.

---

### REQ-PER-021: InteractivePeriodMap Double-Rendering Elimination, UI-Thread Decoupling & Large-Period Spatial Hit-Testing [Verified]
- **Tests**: `TST-PER-027`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `InteractivePeriodMap.kt`, `PeriodMapUtils.kt`, `PeriodsRepository.kt`, `PeriodsViewModel.kt`
- **Rationale**: Eliminates duplicate anchor/member polyline rendering, moves decoding off the Compose UI thread, and keeps individual route selection interactive on `> 30`-workout periods via tap hit-testing (`ATT-4475`).
- **Description**:
  1. *Spatial Anchor Bound Isolation (`REQ-PER-021.1`)*: `PeriodsRepository` SHALL restrict eager `PeriodSummary.workoutIdToPolylineMap` entries to `<= 5` spatial anchor workouts and defer full member track loading until `PeriodsViewModel.showPeriodMap()`.
  2. *Anchor/Member Double-Rendering Elimination (`REQ-PER-021.2`)*: `InteractivePeriodMap` SHALL hide anchor tracks once `mapState.isLoading == false` so identical routes are never drawn twice.
  3. *Off-Main-Thread Detail Track Decoding (`REQ-PER-021.3`)*: `PeriodsViewModel` SHALL decode interactive period map polylines exclusively on background worker threads with zero synchronous `PolyUtil.decode` inside `InteractivePeriodMap` composition.
  4. *Large-Period Heatmap & Tap Hit-Testing (`REQ-PER-021.4`)*: On periods exceeding `MAX_PERIOD_VECTOR_TRACKS = 30`, `InteractivePeriodMap` SHALL render `PolylineHeatmapTileProvider` and resolve map taps via `PolyUtil.isLocationOnPath()` spatial hit-testing to highlight and peek the tapped workout.
  5. *Instant Framing Preservation (`REQ-PER-021.5`)*: Period map interaction updates SHALL preserve immediate geographic framing via region bounds and anchor extrema markers.

---

### REQ-PER-024: Route-Frequency Heatmap Unification, Tolerance Calibration & Region Propagation [Verified]
- **Tests**: `TST-PER-030`, `TST-PER-032`, `TST-PER-034`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ThermalColorLut.kt`, `PolylineHeatmapTileProvider.kt`, `PeriodMapUtils.kt`, `PeriodSummaryCard.kt`, `PeriodMapScreen.kt`, `InteractivePeriodMap.kt`, `PeriodsViewModel.kt`
- **Rationale**: Unifies heatmap-first rendering across cards and full-screen period maps, tightens Douglas-Peucker tolerances so repeated road passes stack additively, calibrates thermal LUT contrast, and slaves full-screen maps strictly to the master sport filter (`ATT-4833`, `ATT-4935`).
- **Description**:
  1. *Heatmap-Primary Rendering & Peek-Only Vector Highlight (`REQ-PER-024.1`)*: Both `PeriodSummaryCard` (when heatmap is active) and `InteractivePeriodMap` (when no workout is peeked) SHALL render the route-frequency heatmap without cluttering member/anchor polylines, drawing crisp vector polylines and markers strictly for an actively peeked workout.
  2. *Card-to-Map Region Propagation (`REQ-PER-024.2`)*: Tapping a period card mini-map SHALL pass its active `activeRegionId` into `PeriodsViewModel.showPeriodMap()` so `PeriodMapScreen` opens on the exact same geographic region.
  3. *Shared-Corridor Decimation Calibration (`REQ-PER-024.3`)*: Base Douglas-Peucker simplification tolerances SHALL stay calibrated to `5.0m` (`DAY`/`WEEK`), `6.0m` (`MONTH`), and `8.0m` (`YEAR`) so repeated sessions align onto shared road corridors.
  4. *Adaptive Pass Normalization & Thermal LUT Contrast (`REQ-PER-024.4`)*: `PolylineHeatmapTileProvider` SHALL adapt target saturation passes (`2`..`12` based on workout count) paired with `ThermalColorLut` alpha contrast mapping (`140 -> 204 -> 255`).
  5. *Master Sport Filter Authority (`REQ-PER-024.5`)*: `PeriodsViewModel` SHALL slave all card previews, `selectPeriodForMap()` path loading, spatial region clustering, region chip counts, and heatmap corridor normalization strictly to the Periods header `selectedSports` master filter without detached local toggles in `PeriodMapScreen`.

---

### REQ-PER-026: Periods Map Region Place Name Resolution, Fallback Hierarchy & Persistent Caching [Verified]
- **Tests**: `TST-PER-033`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RegionNameResolver.kt`, `SpatialRegionEngine.kt`, `PeriodMapScreen.kt`, `PeriodSummaryCard.kt`, `PeriodsViewModel.kt`, `PeriodMapUtils.kt`
- **Rationale**: Replaces opaque `"Region 1"` / `"Region 2"` chips with meaningful human-readable place names derived deterministically from Known Locations or Geocoder macro-localities (`ATT-4934`).
- **Description**:
  1. *3-Tier Place Name Resolution Hierarchy (`REQ-PER-026.1`)*: `RegionNameResolver` SHALL resolve a region center via (1) closest non-placeholder Known Location within `10 km`, (2) Android `Geocoder` macro-locality (`locality ?: subLocality ?: subAdminArea`), and (3) localized generic fallback `"Region n"`.
  2. *Background Off-Main-Thread Geocoding (`REQ-PER-026.2`)*: Place-name resolution SHALL execute strictly on background I/O worker threads during `showPeriodMap()` and `prepareCardMapPreview()`.
  3. *Two-Tier Quantized Cell Caching (`REQ-PER-026.3`)*: `RegionNameResolver` SHALL cache resolved place names by `~0.04°` (`~4 km`) quantized grid cell in both an in-memory map and persistent `SharedPreferences` (`period_region_names`) for instant scrolling and offline reuse.
  4. *Chip Formatting & Single-Line Ellipsis (`REQ-PER-026.4`)*: `PeriodMapScreen` and `PeriodSummaryCard` SHALL format primary (`Hauptregion:` / `Primary:`) and secondary region chips using single-line ellipsized layout (`maxLines = 1`).
  5. *9-Language Localization Parity (`REQ-PER-026.5`)*: Region name format strings (`workout_periods__named_region_format`, `workout_periods__primary_named_region_format`) SHALL maintain 100% parity across all 9 supported locales.

---

### REQ-PER-039: Lazy Decoded Path Resolution, Bounded Period Mini-Map Caching and Lite Mode Rendering [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PER-047`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodsRepository.kt`, `PeriodSummaryCard.kt`, `PeriodMapUtils.kt`
- **Rationale**: Prevents 512 MB heap exhaustion and OpenGL thread churn when scrolling periods lists by keeping singleton paths undecoded, capping preview tracks, LRU-caching card previews, and using Lite Mode (`ATT-7666`).
- **Description**:
  1. *Zero Eager Path Decoding in Singleton (`REQ-PER-039.1`)*: `PeriodsRepository` SHALL keep `PeriodSummary.workoutIdToPathMap` empty in the long-lived singleton state so decoded `LatLng` graphs are resolved lazily on demand.
  2. *Bounded Preview Polyline Collections (`REQ-PER-039.2`)*: `PeriodSummary.polylines` SHALL stay bounded to `<= MAX_SUMMARY_THUMBNAIL_TRACKS` (`8`) while `workoutIdToAllPolylinesMap` remains empty in singleton period tiers.
  3. *Bounded LRU Preview Cache (`REQ-PER-039.3`)*: `PeriodMapUtils` SHALL cache computed `PeriodCardMapState` previews in a thread-safe `64`-entry LRU cache keyed by period sort key and primary region state.
  4. *Google Maps Lite Mode Card Thumbnails (`REQ-PER-039.4`)*: `PeriodSummaryCard` SHALL configure map thumbnails with `GoogleMapOptions().liteMode(true)` when vector polylines render without a heatmap overlay while preserving tap-to-open navigation to interactive `PeriodMapScreen`.

---

### REQ-PER-040: Immediate In-Memory Propagation of RouteCluster Rename, Merge, Delete & Split and Bidirectional Route Sync [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PER-048`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterRepository.kt`, `WorkoutRepository.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClustersScreen.kt`, `PeriodsViewModel.kt`, `WorkoutSummariesViewModel.kt`, `RoutesRepository.kt`
- **Rationale**: Eliminates stale in-memory cluster names/IDs across workouts, filter chips, peek sheets, and linked routes after cluster rename, merge, delete, or split (`ATT-7758`).
- **Description**:
  1. *In-Memory Workout Cluster Propagation (`REQ-PER-040.1`)*: `WorkoutClusterRepository` mutations (`updateCluster`, `deleteCluster`, `mergeClusters`, `splitCluster`) SHALL immediately propagate updated `clusterId` and `clusterName` values across `WorkoutRepository._allWorkouts` without mutating `WorkoutData.workoutName`.
  2. *ViewModel & Peek Sheet Reconciliation (`REQ-PER-040.2`)*: `WorkoutClustersViewModel`, `WorkoutClustersScreen`, and `PeriodsViewModel` SHALL observe cluster and workout updates reactively so active lists, inspected selections, and peeked workout headers reflect cluster mutations immediately.
  3. *Filter Chip Live Synchronization (`REQ-PER-040.3`)*: `WorkoutSummariesViewModel` filter criteria SHALL update `clusterName` on rename, clear on delete, and switch to target ID/name on merge so active filter chips stay accurate.
  4. *Non-Recursive Bidirectional Route-Cluster Name Sync (`REQ-PER-040.4`)*: `WorkoutClusterRepository.updateCluster()` and `RoutesRepository.updateRouteSummary()` SHALL synchronize linked route and cluster renames bidirectionally while guarding against recursive update cycles.

---

### REQ-PER-041: WorkoutCluster Name Whitespace Normalization and Startup/Refresh Self-Healing [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PER-049`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterDatabaseManager.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `WorkoutClustersViewModel.kt`, `EditWorkoutViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `RoutesRepository.kt`
- **Rationale**: Prevents trailing soft-keyboard autocomplete spaces from producing double spaces (`"Name  #2"`), bypassing duplicate-name checks, or misaligning chip padding (`ATT-7757`).
- **Description**:
  1. *Write, Lookup & Formatting Normalization (`REQ-PER-041.1`)*: All cluster creation, rename, split, route-sync, uniqueness-check, and `#N` workout-name formatting paths SHALL trim leading and trailing whitespace and reject blank-only names while preserving internal spaces.
  2. *Startup & Refresh In-Place Self-Healing (`REQ-PER-041.2`)*: `WorkoutClusterRepository` startup and refresh loads SHALL detect legacy `RouteClusters` rows with leading or trailing whitespace, normalize them to collision-free names in SQLite, and propagate healed names to linked routes and cached workouts.

---

### REQ-PER-046: Authoritative Full-Period Primary Region Selection, Sport-Aware Preview Curation & Bounded Card Caching (`ATT-8664`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PER-054`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodData.kt`, `PeriodsRepository.kt`, `PeriodsViewModel.kt`, `PeriodMapUtils.kt`, `PeriodSummaryCard.kt`
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Prevents a 2-workout vacation outlier holding spatial extrema (`northId`/`westId`) from hijacking the Primary Region badge and card preview away from a 150+-workout home region (`ATT-8664`).
- **Description**:
  1. *Authoritative Full-Period Primary-Region Ranking (`REQ-PER-046.1`)*: `PeriodsRepository` and `PeriodsViewModel.filterPeriodSummary()` SHALL compute `regionSummaries` (`PeriodRegionPreview`) via `SpatialRegionEngine.detectRegions()` without eager polyline decoding, rank surviving regions by `(workoutCount DESC, totalDistanceMeters DESC, mostRecentTimestampS DESC)`, and curate up to `8` preview tracks strictly from the winning Primary Region.
  2. *Sport-Toggle Consistency & Indoor Isolation (`REQ-PER-046.2`)*: `PeriodsViewModel.filterPeriodSummary()` SHALL re-rank surviving regions across active sports, keep `workoutIdToAllPolylinesMap` empty when input is empty, and emit an empty preview track list when all matching workouts lack GPS tracks without leaking tracks from excluded sports.
  3. *Primary-Region Cache Keys & Geocoding Center Parity (`REQ-PER-046.3`)*: `PeriodMapUtils` and `PeriodSummaryCard` SHALL key preview caches and async state on `summary.primaryRegionSummary`, rendering primary-region bounds/counts and resolving region names from `primaryRegionSummary.center`.
  4. *Memory & Scope Guardrails (`REQ-PER-046.4`)*: Primary-region curation SHALL preserve empty `workoutIdToPathMap`, `<= 5` spatial anchor tracks, `<= 8` preview polylines, `<= 64` LRU cache entries, and zero SQLite schema changes.
- **Invariants**: `workoutIdToPathMap == emptyMap()`; `workoutIdToAllPolylinesMap == emptyMap()`; `<= 5` anchor tracks; `<= 8` preview polylines; `0` `PolyUtil.decode()` calls during `enrich()`.

---

### REQ-PER-057: Deterministic Cold Cluster Preview Enrichment Progress & Version-Guarded Lightweight Hydration [Verified]
- **Tests**: `TST-PER-057`
- **Tickets**: `ATT-9580`, `ATT-9671`
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterRepository.kt`
- **Localization Parity**: `N/A - no new UI strings`
- **Rationale**: Eliminates a cold-start race where async lightweight hydration populated `_allClusters` before `refreshClusters()` ran, silently suppressing enrichment progress (`TST-PERF-010`) and risking stale overwrites of deletion-synced clusters (`ATT-9580`).
- **Description**:
  1. *Decoupled Cold-Enrichment Progress Gate (`REQ-PER-057.1`)*: `WorkoutClusterRepository` SHALL gate enrichment progress visibility (`MigrationStatus`) on `!hasCompletedFullRefresh` (set strictly upon normal `refreshClusters()` completion, never by lightweight startup loads), emitting cooperative progress transitions on cold un-enriched loads while remaining silent on warm persisted-preview restarts and repeat same-session visits.
  2. *Version-Guarded State Publication & Bounded Retry (`REQ-PER-057.2`)*: `WorkoutClusterRepository` SHALL serialize in-memory `_allClusters`/`_clusterStats` publication with a monotonic state version counter outside blocking SQLite I/O so stale lightweight loads abort outdated SQLite writebacks and never overwrite newer enriched or deletion-synced state.
  3. *Guaranteed Progress Cleanup on Failure (`REQ-PER-057.3`)*: `WorkoutClusterRepository.refreshClusters()` SHALL clear `migrationStatus` to `null` inside a `finally` block only after executing the silent fast-path guard, leaving `hasCompletedFullRefresh` false if interrupted so subsequent retries still surface progress.
  4. *Injectable Background Worker Dispatcher (`REQ-PER-057.4`)*: `WorkoutClusterRepository` SHALL accept an injectable internal background worker dispatcher across initialization and refresh entry points while preserving all existing singleton `getInstance` signatures verbatim.

---

## 3. Workout Detail Telemetry Overlays, Timelines, Pauses & Snapshots
*Multi-sensor telemetry overlays, single-source attribution pills, per-chart visibility, activity/carriage-mode timeline, radar traffic summary, live card updates, hybrid pause detection/map/tab analytics, and snapshot sharing.*

### REQ-PER-029: WorkoutShareBottomSheet Option A ('Karten- & Analyse-Snapshot') Automated Capture & Share Delegation [Verified]
- **Tests**: `TST-PER-037`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutShareBottomSheet.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummary.kt`, `TrackOnMapScreen.kt`, `MapDetailLayout.kt`, `ShareUtils.kt`
- **Rationale**: Makes selecting *"Karten- & Analyse-Snapshot"* immediately navigate to the Map tab, capture the composite snapshot, and open the Android system Share sheet (`ATT-5809`).
- **Description**:
  1. *Programmatic Snapshot Trigger in `MapDetailLayout` (`REQ-PER-029.1`)*: `MapDetailLayout` SHALL accept an external snapshot trigger and completion callback, automatically capturing the composite map/header/analytics snapshot and launching `combineWorkoutAndShare` without duplicate concurrent captures.
  2. *Detail Tab Automated Handoff (`REQ-PER-029.2`)*: Selecting Option A inside `WorkoutDetailTabbedContent` SHALL dismiss `WorkoutShareBottomSheet`, switch to the Map tab, and arm the composite snapshot capture once active.
  3. *List-to-Detail Auto-Share Bridge (`REQ-PER-029.3`)*: Selecting Option A from a workout card in `WorkoutSummary` SHALL navigate to `WorkoutDetailTabbedContent` with auto-share intent (`initialAutoShareSnapshot = true`), opening directly on the Map tab and dispatching the system Share sheet.
  4. *Map Tab Controls Preservation (`REQ-PER-029.4`)*: `MapDetailLayout` SHALL keep `showFloatingShareButton` defaulting to `workoutData == null` and preserve top-end action placement without duplicate floating Share controls.

---

### REQ-PER-042: Multi-Sensor Telemetry Chart Overlays & Session Mean Comparison for HR, Power, and Cadence (`ATT-8096`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Post-workout multi-sensor telemetry overlay visualization and session mean comparison
- **Tests**: `TST-PER-050`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapModels.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt`, `TelemetryMetricGraph.kt`, `TelemetryMetricUtils.kt`, `TelemetryGraphColorPreferences.kt`, `MapDetailLayout.kt`, `WorkoutDetailTabbedContent.kt`, `res/values*/strings.xml`
- **Rationale**: Surfaces parallel source-qualified `HR`, `POWER`, and `CADENCE` streams recorded in `WorkoutSamples.db` for athletes running multiple sensors simultaneously without cluttering single-sensor rides (`ATT-8096`).
- **Description**:
  1. *Multi-Source Column Discovery & Dotted Device Name Lookup (`REQ-PER-042.1`)*: `WorkoutRepository` SHALL discover source-qualified columns (`^<TYPE> \((.+)\)$`) for `HR`, `POWER`, and `CADENCE` across GPS and trackless workouts by exact column-name lookup (supporting dotted device names like `"KICKR v5.0"`) and activate overlay UI strictly when `>= 2` distinct named sources exist.
  2. *`PathPoint.cadence` & `TelemetryMetricType.CADENCE` Support (`REQ-PER-042.2`)*: `PathPoint` and `TelemetryMetricGraph` SHALL support `CADENCE` telemetry curves wired through `TelemetryGraphColorPreferences` using the existing `telemetry_graph_color_SENSOR_CADENCE` preference key.
  3. *Progressive `Layers` Overlay, `Ø` Mean Comparison & Synchronized Scrubbing (`REQ-PER-042.3`)*: When `>= 2` named sources exist, `TelemetryMetricGraph` SHALL expose a `Layers` toggle rendering distinct secondary device curves, a compact `Ø` session-mean comparison legend, and coordinated `DISTANCE`/`TIME` scrubbing while keeping single-source (`<= 1`) charts free of overlay controls and preserving `Rule 64` plot paddings.
  4. *9-Locale Parity & Visual Compose Verification (`REQ-PER-042.4`)*: All multi-source overlay headings, toggle labels, and `Ø` mean strings SHALL maintain 100% 9-locale parity with zero decorative emojis (`ATT-5400`).

---

### REQ-PER-044: Multi-Source Track Layers, Elevation/Speed/Slope Overlays, Single-Source Attribution & Per-Chart Visibility in Workout Details (`ATT-8080`, `ATT-10484`, `ATT-10581`, `ATT-10834`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Post-workout multi-source track/elevation/telemetry overlays, single-source sensor attribution, and per-chart visibility selection in Workout Details
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PER-052`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapModels.kt`, `WorkoutMultiSourceSampleDiscovery.kt`, `WorkoutRepository.kt`, `MyPreferenceManager.kt`, `TelemetryGraphColorPreferences.kt`, `TelemetryMetricUtils.kt`, `TelemetryOverlayComponents.kt`, `TelemetryMetricGraph.kt`, `ElevationProfileOverlayComponents.kt`, `ElevationProfile.kt`, `TelemetryChartStack.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `TrackOnMapAftermathViewModel.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummariesTabbedScreen.kt`, `RacesAndEpicsScreen.kt`, `PeriodMapScreen.kt`, `PeriodsViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClustersScreen.kt`
- **Rationale**: Unifies multi-source track-layer switching (`Best`, `GPS`, `Google Fused`, `ATT Fused`), generic telemetry overlay discovery (extending to Running Dynamics and HRV metrics), single-source non-interactive attribution pills (`ATT-10484`, `ATT-10581`), and persisted per-chart visibility preferences (`ATT-8080`, `ATT-9355`, `ATT-9714`).
- **Description**:
  1. *Multi-Source Track Layers & Localized Alias Resolution (`REQ-PER-044.1`)*: The workout map track-layer selector SHALL support `Best`, `GPS`, `Google Fused`, and `ATT Fused` tracks (resolving underscore and localized column aliases while excluding deprecated `Network` tracks) consistently across full-screen Workout Details and bottom-sheet workout hosts.
  2. *Generic Multi-Source Discovery & Metric-Aware Accumulation (`REQ-PER-044.2`, refined by `ATT-10581`, `ATT-10834`)*: Multi-source telemetry discovery SHALL resolve parenthesized (`<SENSOR> (<deviceName>)`) and technical-suffix (`<SENSOR>_(gps|google_fused|att_fused)`, excluding `_network`) columns across both GPS and trackless workouts for all overlay-eligible metrics including `HRV_DFA_A1` and `HRV_RMSSD`, suppressing the redundant virtual `HRV metrics` composite column whenever canonical `HRV_*` or a real per-device physical HRV column exists while applying metric-aware sample validation whenever `>= 2` distinct physical sources exist.
  3. *Multi-Source Overlays & Inline Chart Header Actions (`REQ-PER-044.3`, refined by `ATT-9714`, `ATT-10581`)*: Whenever `>= 2` named sources exist for elevation, speed/pace, slope, heart rate, power, cadence, `HRV_DFA_A1`, `HRV_RMSSD`, temperature, or Running Dynamics metrics, the chart header SHALL present an inline `Layers` toggle aligned with the heading (and `(i)` legend action on Elevation Profile) to overlay distinct secondary curves with unit conversion, `Ø` session mean comparison, aligned `DISTANCE`/`TIME` scrubbing, and shared horizontal plot alignment.
  4. *Persisted Per-Chart Visibility Selection & Canonical Order (`REQ-PER-044.4`, refined by `ATT-9355`)*: Workout Details SHALL persist per-chart visibility preferences (defaulting to all recorded charts visible) and render charts and visibility controls in canonical vertical order (`SPEED_PACE`, `SLOPE`, `CADENCE`, `POWER`, `HEART_RATE`, `W_PRIME_BAL`, `HRV_DFA_A1`, `HRV_RMSSD`, Running Dynamics, Temperature) while keeping the visibility menu accessible even when all charts are hidden.
  5. *9-Locale Localization Parity (`REQ-PER-044.5`, refined by `ATT-10484`)*: All user-facing track-layer, chart-visibility, overlay source alias, mean comparison, and single-source attribution accessibility strings SHALL maintain 100% parity across all 9 supported locales with positional format specifiers and zero decorative inline Unicode emojis.
  6. *Single-Source Sensor Attribution Label (`REQ-PER-044.6`, `ATT-10484`, extended to HRV by `ATT-10581`, refined by `ATT-10834`)*: When a telemetry metric (including `HRV_DFA_A1` and `HRV_RMSSD`) has exactly `1` active named physical source with valid samples (excluding the redundant virtual `HRV metrics` column), Aftermath telemetry graphs SHALL render a compact non-interactive source attribution pill (`"Polar H10"`, `"ATT Fused"`, `"GPS"`) without interactive comparison controls or `"Unknown"` fabrication for 0-source legacy charts, wrapping cleanly without mid-word breaks at `360.dp` `130%` font scale.

---

### REQ-PER-045: Segmented Activity & Phone Carriage Mode Timeline Bar & Phase Breakdown in Workout Details [Verified]
- **System Requirement(s)**: Derived (SW-only) — Post-workout timeline visualization of existing `SensorType.ACTIVITY_AND_CARRIAGE_MODE` 1-Hz telemetry (`REQ-FIL-028.2`, zero `SYS.2`/`SYS.3` external/sensor changes)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PER-053`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ActivityCarriageTimeline.kt`, `ActivityCarriageTimelineCalculator.kt`, `ActivityCarriageTimelineCard.kt`, `Color.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutClustersScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `PeriodMapScreen.kt`, `res/values*/strings_workout_details.xml`, `docs/architecture/detailed_design/workout_repository.md`
- **Rationale**: Surfaces the 1-Hz `SensorType.ACTIVITY_AND_CARRIAGE_MODE` classifications (`REQ-FIL-028`) already recorded in `WorkoutSamples.db` as an interactive post-workout timeline bar and phase breakdown while omitting the card on legacy/non-`ATT_FUSED` sessions (`ATT-8916`).
- **Description**:
  1. *Pure-JVM 1-Hz Segment Coalescing & Sliver/Pause Rules (`REQ-PER-045.1`)*: `ActivityCarriageTimelineCalculator` SHALL coalesce full-resolution 1-Hz `(timeSec, distanceMeters, rawCode)` tuples (`NULL` -> `UNKNOWN`, clamping per-row `dt` to `1..5s`, absorbing transient `UNKNOWN` slivers `<= 5s` while retaining `> 5s` `UNKNOWN` gaps and all active `0..7` transitions `>= 1s`) into contiguous segments and mode totals whose duration shares sum to `100%` (with `distancePercentage = 0f` when total distance is zero).
  2. *Legacy & All-`UNKNOWN` Graceful Omission (`REQ-PER-045.2`)*: When `ACTIVITY_AND_CARRIAGE_MODE` is absent from sample table columns or contains zero active `0..7` samples, timeline resolution SHALL return `null` without executing invalid SQL or showing an empty placeholder.
  3. *Pre-Decimation Single-Pass Loading & Host Propagation (`REQ-PER-045.3`)*: `WorkoutRepository.loadWorkoutDetailTelemetry()` SHALL project `ACTIVITY_AND_CARRIAGE_MODE` before `800`-point track simplification or trackless decimation and propagate `activityCarriageTimeline` (resetting on workout switch across both GPS and trackless paths) to all `TrackOnMapScreen` Workout Detail hosts.
  4. *Segmented Timeline Ribbon, Phase Breakdown & `"v3|"` Preservation (`REQ-PER-045.4`)*: `ActivityCarriageTimelineCard` SHALL render in `WorkoutDetailSectionType.DETAILS` strictly when non-empty segments exist—leaving existing 14-section tab schemas untouched—with a duration-weighted proportional segmented ribbon (`1.dp` dividers), localized per-mode summary chips reusing `PhoneCarriageMode.labelResId`, and an expandable chronological phase breakdown list.
  5. *Color Centralization & 9-Locale Parity (`REQ-PER-045.5`)*: All carriage mode segment colors SHALL resolve from centralized theme tokens (`TTColor`) with WCAG non-text contrast `>= 3.0:1` across Light/Dark/AMOLED and 100% 9-locale parity in `strings_workout_details.xml`.
- **Invariants**: Existing `PhoneCarriageMode` `-1..7` keys unchanged; `"v3|"` & 14-entry tab schema preserved; zero `WorkoutSamples.db` schema changes; `WorkoutSamplesDatabaseManager.java` & `WorkoutRepository.kt` LoC ceilings respected.

---

### REQ-PER-047: Live-Updating Active Workout Card via O(1) In-Memory State Projection [Verified]
- **Tests**: `TST-PER-055`
- **Tickets**: `ATT-9069`
- **Target Release**: `V5.0.0`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, Review
- **Implementation**: `LiveWorkoutCardStateStore.kt`, `LiveWorkoutBroadcastTracker.kt`, `WorkoutRepository.kt`, `WorkoutSummary.kt`, `WorkoutSummaryCompact.kt`
- **Localization Parity**: `N/A - no new UI strings`
- **Rationale**: Keeps the active unfinished workout card updating at ~1 Hz without SQLite reloads, 1-Hz broadcasts, or downstream repository churn (`REQ-STB-020`, `ATT-9069`).
- **Description**:
  1. *O(1) Dedicated Snapshot Stream & Lifecycle Gating (`REQ-PER-047.1`)*: `LiveWorkoutCardStateStore` SHALL maintain an O(1) in-memory active workout snapshot updated on active ticks, paused ticks, and lap saves, armed on session initialization and cleared atomically on reset or finalization so post-stop executor tasks cannot resurrect stale snapshots.
  2. *Card-Scoped Lifecycle-Aware Collection (`REQ-PER-047.2`)*: Unfinished workout cards (`WorkoutSummary` and `WorkoutSummaryCompact` where `!workoutData.finished`) SHALL subscribe to the live snapshot stream strictly filtered by `workoutId` while finished cards perform zero live subscriptions and zero 1-Hz recompositions.
  3. *Canonical Live Overlay & Formatter Parity (`REQ-PER-047.3`)*: Applying the live snapshot onto an unfinished card SHALL overlay live scalar metrics, deduplicated laps, and live HR/Speed/Pace/Power/Cadence extrema averages formatted via canonical unit formatters while preserving unrelated extrema rows and active-session delete protection.
- **Invariants**: Zero `TrackerService.java` edits; zero SQLite reloads, `WORKOUT_UPDATED_INTENT` broadcasts, or `_allWorkouts` clones per 1-Hz tick.

---

### REQ-RAD-005: Workout Traffic Persistence, Session Totals & Aftermath Summary Card [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-RAD-005`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutExportHeader.kt`, `WorkoutRepository.kt`, `WorkoutDataMapper.kt`, `RadarTrafficSummaryCalculator.kt`, `WorkoutSummariesDatabaseManager.java`, `RadarTrafficSummaryCard.kt`, `WorkoutDetailTabbedContent.kt`, `strings.xml`
- **Rationale**: Gives cyclists accurate post-workout traffic analytics (vehicles passed, density, spike-resistant speeds, event-based high-threat passes, and plausible lateral clearances) with zero SQLite schema migrations—including quiet radar-recorded rides with `0` overtaking vehicles so athletes can confirm radar recording succeeded (`ATT-5088`, `ATT-10551`, `ATT-10732`).
- **Description**:
  - **REQ-RAD-005.1** (*Sample Streaming, Radar-Presence Detection & Zero-Migration Persistence*): `WorkoutSampleRecord`, `WorkoutRepository.streamSamples()`, and `WorkoutRepository.hasRadarData()` SHALL expose latched 1-Hz radar metrics (`radarThreatCount`, `radarClosestDistanceM`, `radarApproachSpeedMps`, `radarVehicleCount`, `radarPassingDistanceM`, `radarLargeVehicleCount`) from `WorkoutSamples.db` with zero SQLite schema migrations and classify a workout as radar-present strictly when finite non-negative radar extrema (`RADAR_VEHICLE_COUNT >= 0.0` or `RADAR_APPROACH_SPEED_mps >= 0.0`) or at least one non-`NULL` finite sample value across the 6 radar columns exists, returning `false` on empty tables or pre-created all-`NULL` radar columns.
  - **REQ-RAD-005.2.1** (*Session Totals, Density & Spike-Resistant Speeds*): Post-workout traffic aggregation (`RadarTrafficSummaryCalculator` and `WorkoutDataMapper.resolveRadarTrafficSummary`) SHALL return `null` only when no radar telemetry is recorded (or vehicle counts are negative/non-finite) and otherwise compute finite total passed vehicles (`>= 0`), traffic density (`vehiclesPerKm`, `vehiclesPerHour`), heavy-vehicle count, max approach speed, and max absolute vehicle speed ($v_{\text{rider}} + v_{\text{approach}}$) while rejecting non-finite, implausible (`> 55.0 m/s`), and isolated uncorroborated single-sample (`>= 35.0 m/s` flanked by `< 15.0 m/s`) speed spikes.
  - **REQ-RAD-005.2.2** (*Event-Based High-Threat Pass Count*): Post-workout traffic aggregation SHALL compute `highThreatPassCount` by counting distinct `radarVehicleCount` overtaking increments associated with a fast closing speed (`radarApproachSpeedMps >= 15.0 m/s`, retaining approach speed across up to `4` clear samples for disappearance-grace alignment) rather than counting 1-Hz ticks with `radarThreatCount > 1`.
  - **REQ-RAD-005.2.3** (*Plausible Passing Clearance & Close-Pass Counting*): Post-workout traffic aggregation SHALL restrict `minPassingDistanceM` and `closePassCount` (`< closePassThresholdM`) to finite plausible lateral passing clearances (`0.0 <= passingDistanceM <= 4.0 m`), ignoring stray `> 4.0 m` lateral samples.
  - **REQ-RAD-005.3** (*Aftermath Traffic Summary Card & Non-Radar Omission*): `RadarTrafficSummaryCard` SHALL render the full statistics layout in Workout Details whenever a non-null `RadarTrafficSummary` is present (including `totalVehicles == 0` with `0.0` densities, finite speeds, and `"–"` when `minPassingDistanceM == null`) localized across all 9 canonical locales (`EN`, `DE`, `ES`, `FR`, `IT`, `JA`, `NL`, `PL`, `PT`), and omit the card with zero layout shift when `summary == null` (non-radar workouts).

---

### REQ-WKO-042: Workout Detail Map Pause Locations, Durations & Hybrid Pause Repository (`ATT-9895`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-WKO-042`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-006` — SW-only refinement adding persistent live pause tracking, retroactive sample-gap detection, and Workout Detail map pause markers without new external hardware, RF, or cloud interfaces.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutPauseModels.kt`, `SampleGapPauseDetector.kt`, `WorkoutPauseSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `ImportEngine.kt`, `ErtsPostWorkoutRecomputer.kt`, `WorkoutPauseStore.kt`, `WorkoutPauseRepository.kt`, `WorkoutPauseRecorder.kt`, `TrackerService.java`, `WorkoutRepository.kt`, `MyPreferenceManager.kt`, `Color.kt`, `WorkoutPauseMapLayer.kt`, `MapMemoryTrimHelper.kt`, `MapContentScope.kt`, `TrackOnMapScreen.kt`, `FullScreenWorkoutMapOverlay.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: `9/9 locales (values*/strings_workout_details.xml: workout_map_layer_pauses, workout_pause_type_auto, workout_pause_type_manual, workout_pause_type_unknown, workout_pause_callout_started_at, workout_pause_callout_close)`
- **Rationale**: Surfaces where and how long an athlete paused along a workout route via persisted live `AUTO`/`MANUAL` pause rows, retroactive gap fallback for historical/imported files, and a shared `WorkoutPauseRepository` (`ATT-9895`).
- **Description**:
  1. *SQLite `workout_pauses` Schema, Migration, `.attbackup` Merge & Crop Hygiene (`REQ-WKO-042.1`)*: `WorkoutSummaries.db` `DB_VERSION = 35` (`WorkoutPauseSchema.kt`, zero UI imports) SHALL maintain `workout_pauses` (`workout_id`, `pause_type`, timestamps, `duration_sec`, nullable GPS coordinates, `distance_m`) and `idx_workout_pauses_workout_start` symmetrically across `onCreate()`, `onUpgrade()`, `.attbackup` full/incremental restores, cascade `deleteWorkout()`, and `cropWorkout()` boundary clamping (`< 1s` stubs dropped, distance shifted by `-startSample.distanceTotalM`).
  2. *Live Pause Recording, Main-Thread Isolation & Crash Recovery (`REQ-WKO-042.2`)*: `WorkoutPauseRecorder` SHALL persist `AUTO` and `MANUAL` pauses (including `AUTO -> MANUAL` escalation, stop-while-paused closure, and service-kill recovery) asynchronously off the Main Thread with validated coordinates (storing `NULL` for absent, non-finite, or Null-Island coordinates) and zero SQLite writes on steady-state 1-Hz ticks.
  3. *Shared Hybrid `WorkoutPauseRepository` & Retroactive Sample-Gap Detection (`REQ-WKO-042.3`)*: `WorkoutPauseRepository` SHALL return explicit closed `workout_pauses` when present or fall back to retroactive `UNKNOWN` gap detection (`SampleGapPauseDetector`) for historical and imported workouts.
  4. *Workout Detail Map Duration Pills, Tap Callout, Layer Toggle & Memory Trim (`REQ-WKO-042.4`)*: Inline and fullscreen Workout Detail maps—never the live tracking or General map—SHALL display compact LRU-cached duration pill markers (`45s`, `3:12`, `1:05:12`, cleared on memory trim), an opaque tap callout card with persisted `Pauses` layer visibility (`showWorkoutMapPausesFlow`, default `true`), and clean dismissal via tap, Back, close control, or layer toggle-off.
  5. *Localization & Architecture Parity (`REQ-WKO-042.5`)*: All 6 pause map strings SHALL maintain 100% 9-locale parity (`%1$s`, zero emojis) across Light, Dark, AMOLED, and `360dp` stress viewports.

---

### REQ-WKO-043: Workout Details Pauses Tab, Pause Statistics & Quasi-Logarithmic Duration Distribution (`ATT-9904`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-WKO-043`
- **System Requirement(s)**: `SYSREQ-TRK-006` — SW-only post-workout analytics UI consuming the shared `WorkoutPauseRepository` (`REQ-WKO-042.3`) without new external hardware, RF, or cloud interfaces.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutPauseStatistics.kt`, `WorkoutPausesSection.kt`, `WorkoutDetailTabConfig.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutDetailTabsConfigSheet.kt`, `TrackOnMapScreen.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: `9/9 locales (values*/strings_workout_details.xml: workout_detail_tab_pauses, workout_detail_section_pauses, workout_pauses_summary_title, workout_pauses_total_count, workout_pauses_total_time, workout_pauses_elapsed_share, workout_pauses_min, workout_pauses_median, workout_pauses_avg, workout_pauses_max, workout_pauses_distribution_title, workout_pauses_mode_count, workout_pauses_mode_time, workout_pauses_list_title, workout_pauses_bucket_under_15s, workout_pauses_bucket_15_30s, workout_pauses_bucket_30_60s, workout_pauses_bucket_1_2m, workout_pauses_bucket_2_5m, workout_pauses_bucket_5_15m, workout_pauses_bucket_over_15m, workout_pauses_auto_short, workout_pauses_manual_short)`
- **Rationale**: Aggregates explicit and retroactively detected pauses into a dedicated Workout Details tab with KPI summary, 7-bucket quasi-logarithmic distribution, and chronological pause list (`ATT-9904`).
- **Description**:
  1. *Pure-JVM Pause Statistics & Quasi-Logarithmic Bucketing (`REQ-WKO-043.1`)*: `WorkoutPauseStatisticsCalculator` SHALL sort pauses chronologically, return `null` when empty, compute count/type totals, elapsed-time percentage, min/exact-median/mean/max durations, and bin durations into 7 quasi-logarithmic buckets (`<15s`, `15–30s`, `30–60s`, `1–2m`, `2–5m`, `5–15m`, `>15m`) tracking per-bucket counts and cumulative durations.
  2. *Customizable Tab & Backward-Compatible `v5| -> v6|` Migration (`REQ-WKO-043.2`)*: `WorkoutDetailTabConfig` SHALL provide detail-only `WorkoutDetailSectionType.PAUSES` (`WorkoutDetailTabPreset.PAUSES`) serialized under wire version `v6|` while migrating legacy `v1|..v5|` user tab layouts non-destructively and honoring explicit user removals or relocations.
  3. *Auto-Hide When Empty (`REQ-WKO-043.3`)*: `WorkoutDetailSectionAvailability` SHALL expose `hasPauses` backed by `WorkoutPauseRepository.getPausesForWorkout()` so both the `PAUSES` tab and relocated `PAUSES` sections hide completely on 0-pause workouts.
  4. *Pauses Tab Compose UI (`REQ-WKO-043.4`)*: `WorkoutPausesSection` SHALL render Summary KPI, 7-column Count/Time duration distribution (`Rule 69` rounded-top / sharp-bottom bars), and chronological pause list cards using centralized `TTColor` pause accents.
  5. *Localization & Visual Ergonomics (`REQ-WKO-043.5`)*: All new Pauses tab strings SHALL maintain 100% 9-locale parity across Light, Dark, AMOLED, and `360dp` `de`/`pl` viewports.

---

### REQ-WKO-045: Cadence- and Movement-Aware Retroactive Pause Filtering for Sparse and Smart-Recorded Sample Streams (`ATT-10559`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-WKO-045`
- **System Requirement(s)**: Derived (SW-only) refining `REQ-WKO-042.3` under `SYSREQ-TRK-001` and `SYSREQ-TRK-006` (retroactive pause filtering for sparse GPX/FIT/TCX sample streams without external hardware, RF, or SQLite schema changes)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SampleGapPauseDetector.kt`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: Smart-recorded and sparse GPX/FIT/TCX imports often record trackpoints at `7–9 s` intervals without `TIME_TOTAL`/`TIME_ACTIVE`; applying a fixed 1-Hz `> 5–6 s` threshold flags every continuous moving interval as a pause (`ATT-10559`), while ERTS 1-Hz segmentation (`REQ-FIL-045.1`) must remain untouched.
- **Description**:
  1. *Explicit Clock-Split Pause Preservation (`REQ-WKO-045.1`)*: Whenever consecutive samples carry valid `timeTotalSec` and `timeActiveSec` readings whose difference `deltaTotal - deltaActive` is strictly positive (`>= 1 s`) on a flagged gap, retroactive pause detection SHALL emit an `UNKNOWN` pause with duration `deltaTotal - deltaActive` regardless of nominal sampling cadence or spatial displacement.
  2. *Sparse Cadence & Continuous-Movement Filtering (`REQ-WKO-045.2`)*: When explicit clock-split divergence is absent (`timeTotalSec`/`timeActiveSec` missing or equal), retroactive pause detection SHALL suppress false pause markers on normal sparse/smart-recorded sampling intervals (`nominalCadenceSec >= 3.0 s` with raw interval `< max(5.0 s, 3.0 * nominalCadenceSec)`) and on intervals exhibiting continuous moving speed (`impliedSpeedMps >= 0.8 m/s` from cumulative distance or geodesic Haversine fallback), while continuing to detect genuine stationary or missing-coordinate `>= 6 s` pauses on 1-Hz streams and genuine stationary breaks (`>= max(5.0 s, 3.0 * nominalCadenceSec)`) on sparse streams.
  3. *Raw Wall-Clock Pause Bounds (`REQ-WKO-045.3`)*: When both endpoints of a non-clock-split genuine pause carry strictly increasing `wallTimestampMs`, retroactive pause detection SHALL compute pause start, end, and whole-second duration from the raw wall timestamps rather than compacted 1-Hz timestamps, returning an empty list for fewer than two samples and `null` coordinates when neither endpoint carries a valid non-Null-Island GPS fix.

---

## 4. Subjective Exertion (RPE/Feel), Race Results & Post-Workout Finalization
*RPE/Feel rating persistence, Foster session-RPE & Tier-4 TSS normalization, official race result editing/display, Stop & Trim car-drive tail removal, and durable off-main-thread post-workout finalization.*

### REQ-WKO-035: Workout RPE & Feel Database Schema, Persistence & Default Configuration [Implemented]
- **Tests**: `TST-WKO-035`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `WorkoutDataMapper.kt`
- **Rationale**: Enables subjective exertion (`rpe 1..10`) and feel (`feel 1..5`) persistence in `WorkoutSummaries.db` with symmetric migration and mapping parity (`ATT-6879`).
- **Description**: `WorkoutSummariesDatabaseManager` SHALL support `DB_VERSION >= 31` nullable `rpe` (`INTEGER`, `1..10`) and `feel` (`INTEGER`, `1..5`) columns with identical schema across fresh creation and upgrades alongside symmetric `WorkoutData` and `WorkoutDataMapper` persistence.

---

### REQ-WKO-036: RPE Borg CR10 Scale & Subjective Feel Anchors, Vector Icons & Emojis [Implemented]
- **Tests**: `TST-WKO-036`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EditWorkoutScreen.kt`, `WorkoutRpeFeelSection.kt`, `strings_rpe_feel.xml`
- **Rationale**: Provides intuitive Borg CR10 verbal anchors and subjective feel ratings across all 9 supported locales (`ATT-6879`, `ATT-7320`).
- **Description**: `EditWorkoutScreen` and `WorkoutRpeFeelSection` SHALL present localized Borg CR10 scale anchors (`1..10`) and subjective feel ratings (`1..5`) mapped to Material 3 sentiment icons across all 9 locales with section preferences defaulting to disabled.

---

### REQ-WKO-037: Reorderable Section Hierarchy, Section Slotting & Overview Tab Slotting [Implemented]
- **Tests**: `TST-WKO-037`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutRpeFeelSection.kt`, `WorkoutSectionType.kt`, `WorkoutDetailTabConfig.kt`
- **Rationale**: Supports customizable layout ordering placing RPE & Feel at index `0` of the Overview tab above the workout description (`ATT-6879`, `ATT-7320`).
- **Description**: `WorkoutSectionType`, `WorkoutDetailSectionType`, and `WorkoutDetailTabConfig.DEFAULT_TABS` SHALL declare `RPE_AND_FEEL` at index `0` in default ordering so subjective exertion renders cleanly above the workout description.

---

### REQ-WKO-038: Foster Session-RPE Training Load Score Calculation [Implemented]
- **Tests**: `TST-WKO-038`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PowerPhysiologyCalculator.kt`, `WorkoutRpeFeelSection.kt`
- **Rationale**: Quantifies subjective training load via validated Foster Session-RPE (`sRPE = RPE x minutes`, `ATT-6879`).
- **Description**: `PowerPhysiologyCalculator.calculateSessionRpe()` SHALL compute Foster Session-RPE as `RPE * (activeTimeSeconds / 60.0)` for `RPE` in `1..10` and positive active duration, returning `0.0` for out-of-range or non-positive inputs.

---

### REQ-WKO-039: Standard 7d/28d EWMA ACWR (Floor 20), Raw Aufbauphase Ratio & Tier-4 TSS-Normalized Session-RPE Fallback (`ATT-9360`, `ATT-10870`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-WKO-039`
- **System Requirement(s)**: Derived (SW-only — pure physiology training-load & ACWR math in `PowerPhysiologyCalculator.kt`)
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PowerPhysiologyCalculator.kt`, `FitFileWriter.kt`
- **Localization Parity**: `N/A - domain math only (UI localization covered in REQ-UI-2792 and REQ-UI-2814)`
- **Rationale**: Aligns ACWR with the sports-science Gabbett (2016) / Williams et al. (2017) `7d` acute / `28d` chronic EWMA formulation (`tau = 28.0` days) with a `C28 >= 20.0` chronic floor so ramp-ups no longer stall in false *Danger Zone* alarms, exposes `chronicLoad28d` and un-gated `rawAcwr` (`C28 > 0.5`) for Aufbauphase trend visualization, and preserves `4–5x`-inflation-free Tier-4 TSS-normalized RPE fallback (`ATT-9360`, `ATT-10870`).
- **Description**:
  1. *Standard 7d/28d EWMA ACWR & Minimum Chronic Load Floor (`REQ-WKO-039.1`, refined by `ATT-10870`)*: `PowerPhysiologyCalculator.computePerformanceManagementChart()` SHALL compute a 28-day chronic EWMA (`CHRONIC_ACWR_TAU_DAYS = 28.0`) alongside Banister `CTL` (`42.0d`), `ATL` (`7.0d`), and `TSB` (`prevCtl - prevAtl`), expose `chronicLoad28d: Double` and `rawAcwr: Double?` (`atl / chronicLoad28d` when `chronicLoad28d > 0.5`, else `null`) on `PmcDailyPoint` plus `currentChronicLoad28d: Double` on `PmcSummaryResult`, define `MIN_CHRONIC_LOAD_FOR_ACWR = 20.0`, emit active `acwr = atl / chronicLoad28d` and Gabbett `acwrZone` (`< 0.80` `UNDER_TRAINING`, `0.80..1.30` `SWEET_SPOT`, `1.30..1.50` `HIGH_LOAD_CAUTION`, `> 1.50` `DANGER_ZONE`) strictly when `chronicLoad28d >= 20.0`, and emit `null` for `acwr`, `acwrZone`, `currentAcwr`, and `currentAcwrZone` whenever `chronicLoad28d < 20.0`.
  2. *Tier-4 RPE-to-TSS Normalization (`REQ-WKO-039.2`)*: `PowerPhysiologyCalculator.calculateRpeTss(rpe, activeTimeSeconds)` SHALL map Borg CR10 `rpe 1..10` to `20.0, 30.0, 40.0, 50.0, 60.0, 70.0, 80.0, 100.0, 120.0, 140.0` TSS/hour scaled by `activeTimeSeconds / 3600.0`, returning `0.0` on invalid RPE or non-finite/non-positive duration.
  3. *Tier-4 Resolution & Foster sRPE Isolation (`REQ-WKO-039.3`)*: `resolveWorkoutTrainingLoad()` SHALL delegate Tier 4 (no power or HR) to `calculateRpeTss(rpe, activeSec)` while preserving Tier 1–3 precedence, `FitFileWriter` RPE/feel serialization, and unmodified authentic Foster sRPE in `calculateSessionRpe()` (`REQ-WKO-038`).
- **Requirement Archaeology & Chesterton's Fence Audit (`ATT-10870`)**:
  1. *Original Requirement ID & Target*: Refines `REQ-WKO-039.1` (`ATT-9360`) in `PowerPhysiologyCalculator.kt`.
  2. *Historical Origin & Commit Trace*: `ATT-3859` introduced Banister PMC with `ATL(7d)/CTL(42d)` ACWR; `ATT-9360` added `MIN_CTL_FOR_ACWR = 15.0` to suppress cold-start spikes.
  3. *Root Reason for Existing Formulation*: `CTL(42d)` was initially reused as the ACWR denominator to avoid a third EWMA accumulator, and `15.0` was the first empirical floor before longitudinal real-athlete data showed `42d` lag keeping ACWR elevated `> 1.8` during mild `+3/wk` builds.
  4. *Preservation of Core Invariants*: Preserves Banister `CTL (42d)`, `ATL (7d)`, `TSB = prevCtl - prevAtl`, `AGGRESSIVE_RAMP_RATE_THRESHOLD (+8.0/wk)`, Gabbett zone cutoffs (`0.80 / 1.30 / 1.50`), local-timezone bucketing, `REQ-WKO-039.2`/`.3` Tier-4 RPE-to-TSS normalization, and `REQ-WKO-038` `calculateSessionRpe()`.

---

### REQ-WKO-040: Expandable Official Race Result Form in Edit Workout & Result Summary Card in Workout Detail (`ATT-9026`, `ATT-10733`) [Verified]
- **Tests**: `TST-WKO-040`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **System Allocation**: `Derived (SW-only)` extending `SYSREQ-TRK-004`
- **Implementation**: `RaceResultFormState.kt`, `DurationInput.kt`, `OfficialRaceResultFormCard.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`, `OfficialRaceResultSummaryCard.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutRepository.kt`, `values*/strings_race_results.xml`
- **Rationale**: Lets athletes log official distances, chip times via rapid segmented numeric `HH:MM:SS` input, placements, bib numbers, and results URLs contextually when `Race` is active and view an official result card in Workout Detail (`ATT-9026`, `ATT-10031`, `ATT-10733`).
- **Description**:
  1. *Contextual Expandable Form (`REQ-WKO-040.1`)*: `EditWorkoutScreen` SHALL smoothly expand `OfficialRaceResultFormCard` directly beneath `WorkoutClassificationSection` whenever `workoutData.race == true` and collapse it when `workoutData.race == false`.
  2. *Sport-Specific Distance Presets, Segmented Duration Input, Validation & Tracked Pre-Fill (`REQ-WKO-040.2`, refined by `ATT-10031`, `ATT-10733`)*: `RaceResultFormState` and `OfficialRaceResultFormCard` SHALL provide sport-specific canonical distance presets (`Run`: `5K`, `10K`, `Half Marathon`, `Marathon`, `Custom`; `Bike`: `40 km TT`, `100 km`, `150 km`, `200 km`, `Custom`; `Other`: `5K`, `10K`, `Custom`), coerce incompatible presets cleanly on sport changes or legacy hydration without losing persisted distance text, capture Official Time via the shared numeric segmented `HH:MM:SS` duration input (supporting auto-advance, empty-segment backspace focus return, optional blank hours for `< 1h` durations, smart paste normalization, `MM`/`SS < 60` and non-zero validation, untouched legacy sub-second preservation, and responsive `360dp @ 1.3x` layout while preserving `MM:SS(.ss)`/`HH:MM:SS(.ss)` parser compatibility), validate placements (`1 <= place <= total`) and `http(s)` URLs, offer one-tap tracked time/distance pre-fill updating the segmented display, and block Save on validation errors while `race == true`.
  3. *Non-Destructive Untoggle & Atomic Persistence (`REQ-WKO-040.3`)*: `EditWorkoutViewModel` and `WorkoutRepository.saveWorkoutWithRaceResult()` SHALL persist `RaceResults` changes before FIT export, preserving existing `RaceResult` rows hidden in SQLite when `Race` is toggled OFF so re-enabling restores them intact and deleting rows only on explicit **"Clear result"** + Save or workout deletion.
  4. *Workout Detail Result Summary Card & 9-Locale Parity (`REQ-WKO-040.4`)*: `WorkoutDetailTabbedContent` SHALL render `OfficialRaceResultSummaryCard` (displaying distance/preset, chip time, derived pace/speed, placements/percentiles, bib pill, and clickable URL) at the top of `DETAILS` strictly when `workoutData.race == true` and a displayable `RaceResult` exists, with 100% 9-locale parity in `strings_race_results.xml`.
- **Invariants**: `0` DB schema migrations; `RaceResults` v33 unchanged; `WorkoutRepository.kt` LoC ceiling & `9/9` locale parity preserved.

---

### REQ-WKO-041: One-Tap "Stop & Trim" Car-Driving Tail Removal Using Pre-Drive Exit Anchor (`ATT-9837`, `ATT-10073`, `ATT-10074`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-WKO-041`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-DEX-001` — Extends live car-driving alerts (`REQ-TRK-100`) and transactional workout cropping (`REQ-UI-368`, `REQ-TRK-091`) to allow one-tap post-driving tail truncation before cloud/file export, including post-trim recomputation of auto-naming, route cluster matching, identity arbitration, commute/trainer classification, and edit-safe live `EditWorkoutViewModel` refresh (`ATT-10073`), plus immediate post-trim map preview camera re-fit and boundary-null GPS `START`/`END`/`APEX` extrema recomputation (`ATT-10074`).
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `VehicleDrivingTrimMath.kt`, `WorkoutCropExtremaRecomputer.kt`, `VehicleDrivingStopTrimCoordinator.kt`, `WorkoutRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRrDatabaseManager.kt`, `WorkoutRrRepository.kt`, `WorkoutPostProcessingCoordinator.kt`, `PostProcessingPendingStore.kt`, `PostWorkoutFinalizer.kt`, `PostTrimMetadataRecomputer.kt`, `EditWorkoutViewModel.kt`, `PathPreviewMap.kt`, `OfflineOsmPreviewCanvas.kt`, `BANALService.java`, `TrackerService.java`, `VehicleDrivingAlertManager.kt`, `VehicleDrivingAlertStateRepository.kt`, `VehicleDrivingAlertBanner.kt`, `TrackingTabsScreen.kt`, `TrackingTabsViewModel.kt`, `ControlTrackingViewModel.kt`, `MainActivityWithNavigation.kt`, `values*/strings_cockpit.xml`
- **Localization Parity**: `9/9 locales (values*/strings_cockpit.xml: vehicle_driving_action_stop_and_trim, vehicle_driving_action_stop_only, vehicle_driving_trim_applied_feedback, vehicle_driving_trim_fallback_feedback)`
- **Rationale**: Allows explicit one-tap truncation of an accidental car-driving tail back to `preDriveExitAnchor` inside `WorkoutPostProcessingCoordinator` prior to HRV/ERTS recompute and export while preserving manual Aftermath crops (`ATT-9837`, `ATT-10073`, `ATT-10074`).
- **Description**:
  1. *Pure-JVM Anchor Eligibility & `timeActiveS`-Fallback Index Resolution (`REQ-WKO-041.1`)*: `VehicleDrivingTrimMath` SHALL validate live trim anchor eligibility (`totalTimeS >= 30`, `activeTimeS >= 15`, confirmed post-exit advance, non-negative finite distance) and deterministically resolve the truncated last sample index using identical active-time fallback and `CropWorkoutMath.isCropValid` checks as `WorkoutRepository.cropWorkout()`.
  2. *Generation-Keyed One-Shot Stop-&-Trim Handoff (`REQ-WKO-041.2`)*: `VehicleDrivingStopTrimCoordinator` and `TrackerService` SHALL isolate pending `"Stop & Trim"` anchors by session generation (preventing cross-session races across rapid `N -> N+1` restarts and emitting fallback feedback on dropped anchors), executing tail truncation strictly after Polar backfill and strictly before HRV/ERTS recompute and export.
  3. *Transactional Tail Truncation & Non-Destructive Dynamic Extrema Recompute (`REQ-WKO-041.3`)*: `WorkoutRepository.cropWorkout()` and `WorkoutCropExtremaRecomputer` SHALL gate export invalidation/re-export on `triggerExport`, adjust `lapOffset`, recompute summary scalars, all persisted numeric `SensorType` extrema, PRs, `CALORIES`, and `WorkoutRr.db` beats (`<= cutoffTimestampMs`) atomically before sample pruning, selectively clearing only stale derived power and tail-only empty-column extrema while preserving untouched data on any failure.
  4. *3-Action Banner/Notification UX & Trim Feedback (`REQ-WKO-041.4`)*: `VehicleDrivingAlertBanner` and notification `8050` SHALL expose 3 localized actions (`Stop & Trim`, `Stop only`, `I'm not driving`) strictly when the pre-drive anchor is eligible (falling back to 2 actions otherwise) with responsive `360dp` stacking and one-shot `VehicleDrivingTrimFeedback` notifications.
  5. *9-Locale Parity & Architecture Hygiene (`REQ-WKO-041.5`)*: All 4 Stop-&-Trim user-facing strings SHALL maintain 100% 9-locale parity (`strings_cockpit.xml`, zero emojis) with zero SQLite schema migrations.
  6. *Post-Trim Metadata Recomputation & Edit-Safe Editor Refresh (`REQ-WKO-041.6`, `ATT-10073`)*: When a live trim anchor is armed, `PostWorkoutFinalizer` SHALL defer commute/trainer, cluster matching (`hitCount` incremented at most once), identity arbitration, auto-naming, and milestone evaluation until tail truncation commits (using untainted Tier-1/Tier-2 sport hints and falling back cleanly on trim failure), while `EditWorkoutViewModel` adopts refreshed untrimmed-tail metadata strictly for unedited fields without overwriting manual user edits.
  7. *Immediate Preview Re-Fit & Boundary-Null GPS Extrema Recomputation (`REQ-WKO-041.7`, `ATT-10074`)*: Both Google Maps Lite Mode and Offline OSM preview maps (`PathPreviewMap`) SHALL immediately re-fit camera bounds when async post-trim updates shrink `resolvedBounds`, while cropped geo extrema (`START`, `END`, `LINE_DISTANCE_m`, bounds) are recomputed from valid non-Null-Island retained samples even when boundary indices lack GPS fixes.
- **Invariants**: `0` DB schema migrations; manual Aftermath `cropWorkout()` remains non-destructive to user-curated names/clusters; monolith LoC ceilings and `docs/` SWE.2/SWE.3 synchronization preserved.

---

### REQ-WKO-044: TrackerService Main-Thread Offload, Durable Post-Processing, Finalizer Isolation & Coordinator/Alert Hardening (`ATT-9943`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-WKO-044`
- **System Requirement(s)**: `SYSREQ-TRK-001`, `SYSREQ-TRK-005` — SW-only concurrency, persistence durability, fault isolation, and lifecycle hardening with zero new external hardware, RF, or cloud interfaces.
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TrackerService.java`, `WorkoutRepository.kt`, `WorkoutExportHeader.kt`, `MultisportLapSamplesRepositoryHelper.kt`, `MultisportLapCoordinator.kt`, `PostProcessingPendingStore.kt`, `WorkoutPostProcessingCoordinator.kt`, `MainActivityWithNavigation.kt`, `PostWorkoutFinalizer.kt`, `PostWorkoutPhysiologyRecomputer.kt`, `VehicleDrivingAlertManager.kt`, `VehicleDrivingAlertPlatformHelper.kt`, `VehicleDrivingStopTrimCoordinator.kt`
- **Localization Parity**: `N/A - 0 UI string changes`
- **Rationale**: Eliminates Main-Thread SQLite ANR risks, lost post-workout processing queues across process kill/`shortService` timeout, wiped HR peak coordinates, pre-guard multisport lap-anchor mutations, and `VehicleDrivingAlertManager` audio/lifecycle races (`ATT-9943`).
- **Description**:
  1. *Zero Main-Thread SQLite I/O, Resume Gate, FIFO Scheduling & Bounded Altitude Scan (`REQ-WKO-044.1`)*: `TrackerService` SHALL offload all SQLite reads/writes on resume, lap summary, binding, start, search-finish, and sport-change paths off the Main Looper, gate 1-Hz sampling during state resumption, serialize deferred lap creation in FIFO order post-initialization, and bound resume altitude tail queries to the most recent `300` rows.
  2. *Durable Post-Processing Queue, Poison-Pill Recovery & Armed-Stage Warnings (`REQ-WKO-044.2`)*: `WorkoutPostProcessingCoordinator` SHALL durably persist pending `PostProcessingRequest` records (`PostProcessingPendingStore`), replay interrupted pending work once per process start up to `MAX_RECOVERY_ATTEMPTS = 3` (skipping active sessions and purging corrupt/orphaned records), safely reset draining/foreground host state on launch errors, and flag warnings strictly when requested armed stages return `false`.
  3. *Independent Stage 6 Fault Isolation & HR Extrema Position Preservation (`REQ-WKO-044.3`)*: `PostWorkoutFinalizer` SHALL isolate milestone evaluation into an independent top-level failure guard outside Stage 5, route aerobic/dynamics recomputation through one shared `PostWorkoutPhysiologyRecomputer` helper, and preserve existing valid extrema coordinates when post-backfill updates omit positions.
  4. *Pre-Mutation Empty-Split Guard & Repository Encapsulation in `MultisportLapCoordinator` (`REQ-WKO-044.4`)*: `MultisportLapCoordinator` SHALL evaluate empty-split guards prior to mutating lap/leg anchors, capture an immutable pre-mutation start timestamp per lap task, and delegate multisport `LAP_NR` backfill exclusively through `MultisportLapSamplesRepositoryHelper` with zero direct database-manager imports.
  5. *`VehicleDrivingAlertManager` Lifecycle Hardening & RR Trim Logging (`REQ-WKO-044.5`)*: `VehicleDrivingAlertManager` SHALL retain application-scoped context only, cancel/release TTS and tone generators deterministically across stops, isolate Binder IPC outside locks with monotonic utterance/TTS-generation guards, propagate cancellation cleanly, and log non-fatal RR trim deletion errors.

---

### REQ-WKO-046: Workout List Top-Anchored Prepend Retention & Post-Tracking Edit Scroll-to-Top (`ATT-10871`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-WKO-046`
- **System Requirement(s)**: Derived (SW-only) refining `REQ-UI-159` under `SYSREQ-TRK-006` (Compose Workout List scroll-state retention and post-tracking edit dismissal positioning without external hardware, RF, or SQLite schema changes)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `WorkoutTabsScreen.kt`, `WorkoutSummariesTabbedScreen.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: When tracking stops, `TrainingApplication.trackingStopped()` emits `WorkoutNavigationEvents.triggerEdit(mWorkoutID)` while `WorkoutRepository.reloadWorkoutData()` asynchronously prepends the newly finished workout at index `0` of `WorkoutList` (`key = { it.id }`), causing Jetpack Compose key-anchored scroll preservation to shift `LazyListState.firstVisibleItemIndex` from `0` to `1` and hiding the newly finished workout above the viewport after `EditWorkoutScreen` closes (`ATT-10871`).
- **Description**:
  1. *Top-Anchored Prepend Retention (`REQ-WKO-046.1`)*: When `sortOrder == WorkoutSortOrder.DATE` and a new top workout (`newFirstId != prevTopId` with `prevTopId` shifted to `prevTopNewIndex > 0`) is prepended onto any Workout List tab (`All`, `Bike`, `Run`, `Other`) whose `LazyListState` is anchored on `prevTopId` at scroll offset `0` (`(firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0)` pre-layout or `(firstVisibleItemIndex == prevTopNewIndex && firstVisibleItemScrollOffset == 0)` with `prevTopId` at `prevTopNewIndex` in `visibleItemsInfo` post-layout), `WorkoutTabsScreen` SHALL scroll that tab's `LazyListState` to index `0` so the newly prepended workout stays visible at the top of the viewport.
  2. *Post-Tracking Edit Dismissal Scroll-to-Top (`REQ-WKO-046.2`)*: When `EditWorkoutScreen` was launched via post-tracking `WorkoutNavigationEvents.navigateToEdit` (`isPostTrackingEdit == true`) and closes while `sortOrder == WorkoutSortOrder.DATE`, `WorkoutSummariesTabbedScreen` SHALL scroll the active tab's `LazyListState` and `allListState` to index `0` (re-expanding a collapsed header if needed) while clearing the sticky navigation event.
  3. *Manual Mid-List Edit Scroll Preservation (`REQ-WKO-046.3`)*: When `EditWorkoutScreen` is opened manually from a workout card or detail view (`isPostTrackingEdit == false`), or when a user is scrolled past the top (`firstVisibleItemScrollOffset > 0` or `index > 0` below `prevTopId`), `WorkoutSummariesTabbedScreen` and `WorkoutTabsScreen` SHALL preserve the existing `LazyListState` scroll position upon prepend or `EditWorkoutScreen` dismissal.

---

### REQ-WKO-047: Multi-Sport Training Load with Source Indicator, Flame Icon & Hourly Rate in Workout Summary & Details (`ATT-10896`, `ATT-10906`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-WKO-047`
- **System Requirement(s)**: Derived (SW-only) refining `REQ-UI-401`, `REQ-UI-402`, and `REQ-UI-424` under `SYSREQ-TRK-006` (multi-sport post-workout Training Load projection and Compose presentation without external sensor, RF protocol, or SQLite schema changes)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `PowerPhysiologyCalculator.kt`, `TrainingLoadThresholdResolver.kt`, `BatchMetadataLoader.kt`, `WorkoutData.kt`, `WorkoutDataMapper.kt`, `WorkoutDetailsData.kt`, `PowerMetricSlot.kt`, `WorkoutDetails.kt`, `TrainingLoadRow.kt`, `WorkoutCardUiState.kt`, `WorkoutSummaryCompact.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: `9/9 locales (values*/strings_workout_details.xml: training_load_source_power, training_load_source_hr, training_load_source_rpe, training_load_primary_format, training_load_secondary_hr_format, training_load_per_hour_label, training_load_per_hour_format; reuses existing R.string.tss across all 9 locales)`
- **Rationale**: *Fitness & Ermüdung* (PMC) already evaluates every workout's load across all sports via the 4-tier hierarchy (stored Power TSS -> Power-derived TSS -> `hrTSS` -> Session-RPE), whereas `WorkoutDataMapper` only exposed power-only `WorkoutData.tss` and `WorkoutDetails` hid Training Load whenever Normalized Power or Coggan Power was absent (`ATT-10896`). Replacing the duplicate heart icon with a distinct outlined flame icon and pairing Training Load with a balanced right-hand hourly load rate column aligns the row visually with adjacent two-column summary rows and communicates workout intensity density uniformly across Power, HR, and RPE sources (`ATT-10906`).
- **Description**:
  1. *Structured 4-Tier Multi-Sport Load & Secondary HR Resolution (`REQ-WKO-047.1`)*: Multi-sport workout load resolution SHALL resolve any workout into a primary load and source (`POWER`, `HR`, or `RPE`) using the identical 4-tier hierarchy as PMC (stored Power load, derived Power load, heart-rate load, Session-RPE), populating a secondary heart-rate load strictly when primary source is Power and valid HR telemetry yields a positive load, and returning no load when resolved load is `<= 0.0`.
  2. *Sport- and Date-Specific Threshold Hydration (`REQ-WKO-047.2`)*: Workout loading and post-edit recomputation SHALL resolve historical sport- and date-effective `FTP`, `HRrest`, `HRmax`, and `LTHR` thresholds symmetrically across single and batch queries while preserving power-only `TSS` fields and FIT export behavior.
  3. *Multi-Sport Training Load Presentation & Dual Power+HR Layout (`REQ-WKO-047.3`)*: The Workout Summary, Workout Details, and Compact Workout Summary views SHALL display the localized Training Load label (never trademarked `"TSS"`) with an outlined flame icon visually distinct from the adjacent Efficiency heart icon, show the rounded integer primary load with its localized source indicator (and dimmed secondary HR load beside Power load when both exist), avoid duplicate load slots in the Power row, and omit the Training Load row whenever primary load is absent or rounds to `<= 0`.
  4. *Balanced Hourly Training Load Rate Column (`REQ-WKO-047.4`)*: Whenever a workout displays Training Load in Workout Summary / Details and active duration is at least `60` seconds with a finite rate rounding to `> 0`, the right-hand column of the Training Load row SHALL display the localized `Load / h` label and rounded hourly rate (`primaryLoad / (activeTimeSec / 3600.0)`) aligned with sibling two-column metric rows across Power, HR, and RPE sources, gracefully omitting the right-hand column when active duration is `< 60` seconds, non-positive, or yields a non-finite or `<= 0` rounded rate.
  5. *9-Language Parity, 130% Font Scale & Zero Mid-Word Wrapping (`REQ-WKO-047.5`)*: All Training Load source, hourly-rate label, and value format strings SHALL maintain 100% parity across all 9 supported locales (`en, de, es, fr, it, ja, nl, pl, pt`) with positional format specifiers (`%1$d`, `%2$s`) and render both dual Power+HR load and `Load / h` cleanly on `360 dp` viewports at `130%` font scale in stress locales (`de`, `pl`) across Light, Dark, and AMOLED themes without clipping or mid-word wrapping.

---

## 5. Morning Resting HRV, Sleep & Subjective Wellness
*Dedicated Morning Readiness database & Health Connect ingestion, guided waking check & optical PPI support, 3-state sensor readiness, adaptive extension, bedtime/wake-up capture, context tags, trend visualization, and Wellness tab.*

### REQ-PER-030: Morning HRV Readiness Database Persistence, Backup Parity & Per-Posture SWC Baseline Calculator [Verified]
- **Tests**: `TST-PER-038`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `HrvReadinessDatabaseManager.kt`, `HrvReadinessRepository.kt`, `HrvReadinessEntry.kt`, `HrvPosture.kt`, `ReadinessStatus.kt`, `HrvReadinessCalculator.kt`, `MorningHrvCheckScreen.kt`, `DatabaseSchemaRegistry.kt`, `DatabaseConnectionManager.kt`, `strings_hrv.xml`
- **Rationale**: Persists daily waking HRV measurements (`ln(rMSSD)`) in isolated `HrvReadiness.db`, integrates `.attbackup` backup/restore, deduplicates same-day readings transactionally, and computes per-posture Smallest Worthwhile Change (SWC) baselines (`ATT-3545`, `ATT-6718`).
- **Description**:
  1. *Dedicated SQLite Persistence & Symmetric Mapping (`REQ-PER-030.1`)*: `HrvReadinessDatabaseManager` SHALL persist morning readiness records in `HrvReadiness.db` (`hrv_readiness_entries` with timestamps, local `date_iso`, timezone, `resting_hr_bpm`, `rmssd_ms`, `ln_rmssd`, `hrv_score_100 = 20 * ln(rMSSD)`, `sdnn_ms`, `artifact_rate_pct`, `duration_sec`, `posture`, `is_primary_for_day`, and `notes`) with symmetric single-row and batch cursor mapping in `HrvReadinessEntry`.
  2. *Schema Registry & Backup Integration (`REQ-PER-030.2`)*: `HrvReadiness.db` SHALL register in `DatabaseSchemaRegistry` and `DatabaseConnectionManager` for atomic `.attbackup` creation and full restore (`REQ-DAT-031`).
  3. *Daily Deduplication, Artifact Gating & Transactional Pinning (`REQ-PER-030.3`)*: `HrvReadinessDatabaseManager` SHALL key daily aggregation by `(date_iso, posture)`, reject readings with `artifact_rate_pct > 5.0%` from primary baseline selection or pinning, and maintain `is_primary_for_day` transactionally via earliest-valid or explicitly pinned precedence.
  4. *Per-Posture SWC Baseline Calculator & Bounded Window Queries (`REQ-PER-030.4`)*: `HrvReadinessCalculator` and `HrvReadinessRepository.calculateReadiness()` SHALL query strictly the `[D-59, D]` posture-partitioned window, compute $\mu_{7d}$ (`>= 3` valid days in `[D-6, D]`), $\mu_{60d}$ and Bessel sample $\sigma_{60d}$ (`>= 14` valid days in `[D-59, D]`), evaluate the SWC corridor $[\mu_{60d} - 0.5\sigma_{60d},\; \mu_{60d} + 0.5\sigma_{60d}]$, and expose structured 9-locale `CalibrationProgressState` progress messages.
  5. *Workout Database Isolation (`REQ-PER-030.5`)*: `HrvReadiness.db` operations and pure Kotlin readiness math SHALL introduce zero coupling or locking dependencies onto workout, sensor, or lap databases.
- **Invariants**: Posture cohort isolation, sample thresholds (`>= 3` days for 7d, `>= 14` days for 60d), and 9-locale progress string parity preserved.

---

### REQ-PER-031: Android Health Connect Overnight Recovery Ingestion (HRV, Resting HR & Sleep) [Verified]
- **Tests**: `TST-PER-039`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `HealthConnectHrvImporter.kt`, `HealthConnectManager.kt`, `HrvPosture.kt`, `HrvReadinessDatabaseManager.kt`, `HrvReadinessRepository.kt`, `HrvReadinessTrendMath.kt`, `HrvReadinessTrendCard.kt`, `MorningHrvHistoryEditDialog.kt`, `MorningWellnessTrendModel.kt`, `HealthConnectSettingsDialog.kt`, `HealthConnectSettingsSections.kt`, `AndroidManifest.xml`
- **Rationale**: Ingests passive nocturnal wearable `HeartRateVariabilityRmssdRecord`, `RestingHeartRateRecord`, and `SleepSessionRecord` metrics from Android Health Connect under an isolated `OVERNIGHT_WEARABLE` cohort—including standalone Resting HR and overnight Sleep sessions when wearables such as Polar Loop / Polar Flow do not publish HRV—without contaminating waking spot-check baselines or hiding waking Morning Check prompts (`ATT-4981`, `ATT-6712`, `ATT-11027`, `ATT-11026`).
- **Description**:
  1. *Per-Permission Multi-Signal Gating & Bounded Pagination (`REQ-PER-031.1`, refined in `ATT-11027`, `ATT-11026`)*: `HealthConnectManager`, `HealthConnectSettingsDialog`, and `HealthConnectHrvImporter` SHALL expose unified `RECOVERY_READ_PERMISSIONS` (`READ_HEART_RATE_VARIABILITY`, `READ_RESTING_HEART_RATE`, `READ_SLEEP`) with partial-grant opt-in persistence (`isHealthConnectHrvImportEnabled` remains enabled when `>= 1` recovery read permission is granted), inspecting `client.permissionController.getGrantedPermissions()` to return `Result.success(0)` cleanly when disabled or `0/3` permissions are granted and paginating strictly the granted record types under bounded page-count/cycle guards (rethrowing `CancellationException`) without issuing unauthorized `readRecords` calls or throwing `SecurityException`.
  2. *Nocturnal Date Attribution & Multi-Signal Aggregation (`REQ-PER-031.2`, refined in `ATT-11026`)*: `HealthConnectHrvImporter` SHALL iterate over the sorted union of waking `date_iso` values across all fetched external HRV, Resting HR, and Sleep records (attributing `18:00..11:59` HRV/RHR samples via `attributeDate()`, and attributing nocturnal `SleepSessionRecord` sessions to their waking `date_iso` by selecting the longest overnight session with DST/midnight-wrap-around-safe `sleepBedtimeMin`, `sleepWakeMin`, and `sleepDurationMin` while excluding daytime naps), aggregating log-normal HRV ($\ln\text{rMSSD}$, geometric mean $\exp(\ln\text{rMSSD})$) when HRV records exist (`null` when absent) and averaging positive `beatsPerMinute > 0` (`null` when absent, never synthetic `0`).
  3. *Isolated `OVERNIGHT_WEARABLE` Cohort & Null-HRV UI/Completion Safety (`REQ-PER-031.3`, refined in `ATT-11026`)*: `HrvReadinessRepository`, `HrvReadinessDatabaseManager`, `HrvReadinessCalculator`, `HrvReadinessTrendMath`, `MorningHrvHistoryEditDialog`, and `MorningWellnessTrendModel` SHALL persist imported nocturnal entries under `HrvPosture.OVERNIGHT_WEARABLE` (`artifact_rate_pct = null`), isolate them strictly from waking postures in SWC/trend baselines and `hasCompletedMorningCheck()`, omit null/non-positive/non-finite `rmssdMs` rows from HRV trend series without synthetic `0.0 ms` plots, render Resting HR and Sleep cleanly in history/edit views without `0 ms`/`0 bpm`/`NaN` artifacts, and prioritize waking entries over `OVERNIGHT_WEARABLE` on same-day Wellness chart dates while falling back to `OVERNIGHT_WEARABLE` sleep on unlogged days.
  4. *Idempotent Ingestion & Non-Destructive In-Place Enrichment (`REQ-PER-031.4`, refined in `ATT-11026`)*: `HealthConnectHrvImporter` SHALL deduplicate by `(date_iso, OVERNIGHT_WEARABLE)` with deterministic `HealthConnect:<packages>` provenance in `notes`, updating Health Connect–originated rows in-place with non-destructive signal merge (`newSignal ?: existingSignal`) whenever HRV, Resting HR, Sleep, or provenance improves while never overwriting non-HealthConnect user-created/pinned rows or creating duplicate daily entries.
  5. *Background Opt-In Safety (`REQ-PER-031.5`)*: `HealthConnectHrvImporter` SHALL perform zero unprompted background sync writes when Health Connect recovery import is disabled.

---

### REQ-PER-032: Guided Morning Resting HRV Measurement Screen & Waking Protocol [Verified]
- **Tests**: `TST-PER-040`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MorningHrvCheckScreen.kt`, `MorningHrvHeaderComponents.kt`, `MorningHrvProgressBar.kt`, `MorningHrvUiState.kt`, `MorningHrvActionComponents.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvExtensionCoordinator.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `HrvInfoBottomSheet.kt`, `HrvReadinessRepository.kt`, `RrArtifactFilter.kt`, `ATrainingTrackerApp.kt`, `TrainingApplication.java`, `Color.kt`, `strings_hrv.xml`
- **Rationale**: Guides standardized waking resting HRV capture (`60s`/`120s`) with minimal morning friction (`one-shot` auto-start, adaptive `+60s` extension, unified pinned live bar keeping Morning Sleep & Wellness stationary above the fold) and resilient quality gating (`ATT-3556`, `ATT-6719`, `ATT-9797`, `ATT-9833`, `ATT-10003`, `ATT-10004`, `ATT-10096`, `ATT-10165`, `ATT-10325`, `ATT-10349`).
- **Description**:
  1. *Protocol State Machine, One-Shot Auto-Start, Fixed-Height Pinned Bar & Persistent Scroll Container (`REQ-PER-032.1`, refined in `ATT-10003`, `ATT-10004`, `ATT-10096`, `ATT-10165`, `ATT-10325`, `ATT-10349`)*: `MorningHrvCheckViewModel` and `MorningHrvCheckScreen` SHALL execute the `READY -> STABILIZING -> MEASURING -> [EXTENDING ->] COMPLETED` lifecycle (`15s` stabilization + `60s`/`120s` segmented duration, one-shot auto-start once per entry upon `RR_READY` strictly when full HRV mode is active and preferences are hydrated, persistent constant-height 2-row `PinnedLiveHrvBar` + continuous `UnifiedHrvProgressBar` above a scroll-compensated `MorningWellnessSection`, and constant-height `ActiveMeasurementInfoSlot` transitioning cleanly to `ReadinessResultCard` while preserving `keepScreenOn` across active phases).
  2. *Posture Stickiness & Standardization (`REQ-PER-032.2`, refined in `ATT-10096`, `ATT-10165`, `ATT-10349`)*: `MorningHrvCheckScreen` SHALL provide a collapsible waking posture selector (`SUPINE`, `SEATED`, `STANDING`, editable during `READY` and `STABILIZING`, auto-collapsed to a locked 1-line summary during `MEASURING`, `EXTENDING`, and `COMPLETED`) persisted across app sessions via `SP_HRV_LAST_POSTURE`.
  3. *Cold-Start Sensor Discovery & Workout Isolation (`REQ-PER-032.3`)*: `MorningHrvCheckViewModel` SHALL ingest beat-to-beat intervals via `BANALServiceRepository` without starting `TrackerService` or creating workout database rows, trigger cold-start paired sensor search on entry, and detach listeners cleanly on clear without unbinding the shared repository singleton.
  4. *Live Causal Filtering, Adaptive Auto-Extension (`> 5.0% -> < 4.0%`, `+60s` Cap) & Live ETA (`REQ-PER-032.4`, refined in `ATT-9797`, `ATT-10004`, `ATT-10096`)*: `MorningHrvCheckViewModel` and `MorningHrvExtensionCoordinator` SHALL suppress live `highArtifactWarning` during initial `< 20`-beat / `< 2`-artifact warmup (`>= 20` beats, `>= 2` artifacts, and `> 5.0%`), extend up to `+60 s` with live `~Xs` ETA (`N_target = 25 * A + 1`) when `targetSec` ends above `5.0%` until `< 4.0%` (supporting manual early finish or `5 s` dropout abort), and unconditionally compute final persisted metrics via centered post-hoc `RrArtifactFilter.filterBidirectionalBeats` (`DURATION = targetSec + extensionElapsedSec`).
  5. *Auto-Save on Clean Completion, Poor-Quality Guard & Non-Interruptible Discard/Save/Done-Flush (`REQ-PER-032.5`, refined in `ATT-9833`, `ATT-10004`, `ATT-10349`)*: `MorningHrvCheckViewModel` SHALL immediately auto-save clean validated completions (`artifactRatePct <= 5.0%`, `VALID`, `rmssdMs > 0`, merging user-edited wellness in-place), keep high-artifact/smoothed/insufficient readings unsaved with explicit Discard/Save actions, and execute Save, Discard (`savedEntryId` deletion), and double-tap-guarded Done (`onDoneClicked` pre-pop flush) reliably until completion.
  6. *Localization, Waking Instruction Hygiene, `(i)` Info Sheet & Theme Tokens (`REQ-PER-032.6`, refined in `ATT-10003`, `ATT-10096`, `ATT-10325`, `ATT-10349`)*: All pinned controls, active/ready info slot warnings, expanded `(i)` protocol/wellness explanations (`HrvInfoBottomSheet`), waking stillness/breathing instructions (free of clinical voiding terms and inline emojis), and centralized `TTColor` status/progress tokens SHALL maintain 100% 9-locale parity with zero overflow or wrapping at `360.dp @ 1.3x`.
- **Invariants**: Zero workout database rows created; `<= 5.0%` clean measurements never extend; post-hoc `filterBidirectionalBeats` as single metric truth; poor-quality readings never auto-save; `<= 2.dp` (`0 dp` target) wellness scroll stability across active state transitions.

---

### REQ-PER-033: Longitudinal HRV Readiness Trend, Posture-Matched 60-Day SWC Corridor & Training Load Overlay [Verified]
- **Tests**: `TST-PER-041`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `HrvReadinessTrendCard.kt`, `HrvReadinessTrendMath.kt`, `HrvReadinessRepository.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `strings_hrv.xml`
- **Rationale**: Lets athletes inspect daily morning HRV alongside their 7-day rolling curve, 60-day SWC baseline corridor, and cause-and-effect training load overlay inside *Fitness & Physiology* (`ATT-3557`, `ATT-6712`, `ATT-6721`, `ATT-9908`, `ATT-9909`, `ATT-9910`).
- **Description**:
  1. *Posture Isolation, Provenance Badge & Reactive Mutation Refresh (`REQ-PER-033.1`, refined in `ATT-9908`)*: `HrvReadinessTrendCard` and `HrvReadinessTrendMath` SHALL isolate trends, 7-day averages, and 60-day SWC corridors strictly per posture (`SUPINE`, `SEATED`, `STANDING`, localized `OVERNIGHT_WEARABLE`), ignore wellness-only rows lacking HRV metrics, display Health Connect source badges, and refresh immediately via the process-wide `HrvReadinessRepository.readinessMutationEvents` bus focusing newly recorded waking measurements.
  2. *Daily Scatter, 7-Day Rolling Trend & 60-Day SWC Corridor (`REQ-PER-033.2`)*: For the selected posture, `HrvReadinessTrendCard` SHALL plot daily primary resting $\ln(\text{rMSSD})$ / $\text{rMSSD}$ points, the continuous 7-day rolling curve ($\mu_{7d}$ when valid days $\ge 3$), and the shaded 60-day SWC baseline corridor ($\ge 14$ valid days) colored by readiness classification.
  3. *Half-Day `D + 0.5` Training Load Context Overlay (`REQ-PER-033.3`, refined in `ATT-9909`)*: When toggled ON, `HrvTrendXAxisGeometry` SHALL plot Day `D` training load (TSS) bars across all calendar days in range centered at half-day calendar offset `D + 0.5` between Day `D` and Day `D + 1` HRV points with guaranteed trailing domain/edge clearance (`D_last + 0.5` strictly inside bounds).
  4. *Feature-Aware Touch Scrubbing & Gesture Disambiguation (`REQ-PER-033.4`, refined in `ATT-9909`)*: Touch scrubbing (`findNearestPoint` + `ChartGestureDisambiguator`) SHALL distinguish Day `D` HRV points from `D + 0.5` load bars, highlight scrubbed bars, show localized HRV/SWC/load/tag readouts in a clamped `inverseSurface` tooltip, and release vertical drags to parent scrolling.
  5. *Graceful Empty Omission (`REQ-PER-033.5`)*: When zero valid HRV entries exist across all postures, `HrvReadinessTrendCard` SHALL omit completely without rendering empty placeholder chrome.
  6. *Nice-Step Axis Scaling & Responsive Controls (`REQ-PER-033.6`, refined in `ATT-9909`, `ATT-9910`)*: `HrvReadinessTrendCard` SHALL render true calendar-epoch X ticks, unique locale-formatted nice-step Y ticks (`computeYAxisSpec`), combined posture/provenance chips, a full-width `ln(rMSSD) | rMSSD (ms)` segmented toggle above a compact load-overlay switch row, `Rule 69` rounded-top/sharp-bottom load bars, and passive inline legend swatches across `360.dp @ 1.3x` stress locales.

---

### REQ-HRV-038: Morning Sleep & Wellness Settings Progressive Disclosure [Implemented]
- **Tests**: `TST-HRV-038`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TuningPreferencesDataStore.kt`, `PhysiologyModelsSection.kt`, `MorningCheckSection.kt`
- **Rationale**: Exposes configurable progressive-disclosure settings in Advanced Settings for subjective sleep and wellness tracking (`ATT-7034`).
- **Description**: `TuningPreferencesDataStore`, `PhysiologyModelsSection`, and `MorningCheckSection` SHALL provide master preference `enableMorningSleepAndWellness` defaulting to `false` along with subordinate toggles for sleep duration/quality, morning energy, muscle feel, and context tags.

---

### REQ-HRV-039: Morning Readiness SQLite Schema Evolution & Parity [Implemented]
- **Tests**: `TST-HRV-039`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `HrvReadinessDatabaseManager.kt`, `HrvReadinessEntry.kt`
- **Rationale**: Supports standalone subjective wellness entries alongside autonomic HRV metrics in `HrvReadiness.db` (`ATT-7034`).
- **Description**: `HrvReadinessDbHelper` (`HrvReadinessDatabaseManager`) SHALL support `DB_VERSION >= 2` with nullable HRV metric columns and nullable `sleep_duration_min`, `sleep_quality_1_5`, `morning_energy_1_5`, `muscle_soreness_1_5`, and `context_tags` columns maintaining symmetric fresh-install creation and upgrade parity.

---

### REQ-HRV-040: Standalone No-Strap Morning Wellness Logging, Unified 1..5 Scale Anchors, Resilient Auto-Save & Newest-First Day-Grouped History Backfill (`ATT-7034`, refined in `ATT-10003`, `ATT-10005`, `ATT-10009`, `ATT-11132`) [Verified]
- **System Requirement(s)**: Derived (SW-only) extending `SYSREQ-TRK-012` (standalone, resilient, unified-polarity, day-grouped, and retroactively backfillable morning wellness persistence)
- **Tests**: `TST-HRV-040`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Target**: `HrvReadinessEntry.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `MorningHrvContextComponents.kt`, `MorningCheckSection.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `AthleteProfileTabCollectors.kt`, `MorningHrvHistoryModel.kt`, `MorningHrvHistoryEditDialog.kt`, `values*/strings_hrv.xml`
- **Implementation**: `HrvReadinessEntry.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvHeaderComponents.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `MorningHrvContextComponents.kt`, `MorningCheckSection.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `AthleteProfileTabCollectors.kt`, `MorningHrvHistoryModel.kt`, `MorningHrvHistoryEditDialog.kt`, `HrvReadinessTrendCard.kt`, `values*/strings_hrv.xml`
- **Rationale**: Allows logging subjective wellness without a chest strap (`ATT-7034`), auto-preserves edited wellness values if HRV measurement aborts/cancels/discards (`ATT-10003`), displays newest-first day-grouped history without repeated date headings or empty placeholder lines with retroactive wellness backfill (`ATT-10005`, `ATT-11132`), and aligns all three `1..5` ratings on an intuitive higher = better scale (`ATT-10009`).
- **Description**:
  1. *Standalone No-Strap Wellness Persistence (`REQ-HRV-040.1`)*: `MorningHrvCheckScreen` SHALL permit entering Sleep Duration/Quality (`1..5`, default `3`), Morning Energy (`1..5`, default `3`), Muscle Feel (`1..5`, default `5`), and Context Tags and saving directly as standalone entries (`rmssd_ms = null`, `ln_rmssd = null`) without requiring an HR sensor or altering SWC HRV baselines.
  2. *Unified Higher-Is-Better `1..5` Scale Anchors & Zero-Migration Muscle Feel Mapping (`REQ-HRV-040.2`, `ATT-10009`)*: `MorningRatingSegmentedRow` and `MorningCheckSection` SHALL display 9-locale left/right `1..5` anchor captions (`Poor..Excellent`, `Exhausted..Energized`, `Very sore..Fresh`) with updated Muscle Feel titles while `HrvReadinessEntry` maps `muscleFeel1To5 <-> muscle_soreness_1_5` (`6 - x.coerceIn(1, 5)`) without migrating `HrvReadiness.db`.
  3. *Resilient Standalone Auto-Save on Cancel/Discard/Abort (`REQ-HRV-040.3`, `ATT-10003`)*: Whenever `hasUserEditedWellness == true` and an HRV session cancels, aborts on zero RR, enters manual high-artifact/smoothed save, or discards a saved HRV reading, `MorningHrvCheckViewModel` SHALL automatically persist the edited Sleep & Wellness entry non-cancellably under mutex protection and show a localized confirmation banner and toast.
  4. *Newest-First Day-Grouped Morning HRV History, Populated-Only Biometrics & Retroactive Wellness Backfill (`REQ-HRV-040.4`, `ATT-10005`, refined in `ATT-11132`)*: `AthleteProfileViewModel`, `HrvTabPageContent`, and `MorningHrvHistoryModel` (`groupHrvHistoryByDay`) SHALL order and group Morning HRV History entries newest-first by calendar day (`dateIso DESC`) under a single date heading inside `HrvHistoryDayCard` (while keeping charts chronological oldest-to-newest), ordering waking checks ahead of `OVERNIGHT_WEARABLE` imports (`timestampMs DESC`, `id DESC`), labeling each sub-entry with posture and optional Health Connect provenance (`formatHealthConnectProvenanceOrNull`), omitting empty biometric placeholder lines completely whenever neither finite HRV nor positive resting HR is present (rendering only populated metrics without `--` placeholders for partial entries), and allowing athletes to tap any sub-entry row to backfill wellness values onto that exact entry via `MorningHrvHistoryEditDialog`.

---

### REQ-HRV-041: Decoupled Morning Wellness Save, Explicit Edit Tracking & In-Place HRV Record Merge / History Editing (`ATT-7034`, `ATT-9833`, refined in `ATT-10003`, `ATT-10005`, `ATT-10902`, `ATT-11026`, `ATT-11132`) [Verified]
- **System Requirement(s)**: Derived (SW-only) extending `SYSREQ-TRK-012` (decoupled morning HRV auto-save, same-day wellness hydration, in-place wellness merge, and retroactive manual wellness editing)
- **Tests**: `TST-HRV-041`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Target**: `MorningHrvCheckScreen.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvSleepCoordinator.kt`, `MorningHrvContextTagCoordinator.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `MorningHrvContextComponents.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `AthleteProfileTabCollectors.kt`, `MorningHrvHistoryModel.kt`, `MorningHrvHistoryEditDialog.kt`, `values*/strings_hrv.xml`
- **Implementation**: `MorningHrvCheckScreen.kt`, `MorningHrvHeaderComponents.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvSleepCoordinator.kt`, `MorningHrvContextTagCoordinator.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `MorningHrvCheckPreviews.kt`, `MorningHrvContextComponents.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `AthleteProfileTabCollectors.kt`, `MorningHrvHistoryModel.kt`, `MorningHrvHistoryEditDialog.kt`, `values*/strings_hrv.xml`
- **Rationale**: Keeps untouched wellness defaults from polluting `HrvReadiness.db`, auto-merges user-edited wellness into clean HRV entries without duplicates, hydrates today's stored wellness fields cleanly on screen re-entry without resetting to defaults, and enables safe in-place editing of individual historical Morning Check sub-entries (`ATT-9833`, `ATT-10003`, `ATT-10005`, `ATT-10902`, `ATT-11132`).
- **Description**:
  1. *Continuous Interactive Wellness Card (`REQ-HRV-041.1`)*: When `enableMorningSleepAndWellness == true`, `MorningWellnessInputCard` SHALL remain interactive across `READY`, `STABILIZING`, `MEASURING`, `EXTENDING`, and `COMPLETED` with an explicit *"Save Morning Wellness"* CTA.
  2. *Explicit Edit Tracking (`REQ-HRV-041.2`)*: `MorningHrvCheckViewModel` SHALL mark `hasUserEditedWellness = true` strictly upon interactive user modification of Sleep, Wellness, or Context Tag controls—never from initial defaults, smart sleep defaults, Health Connect prefill, or same-day DB hydration.
  3. *Null-Safe Auto-Merge on Clean HRV Save (`REQ-HRV-041.3`)*: Upon clean HRV completion (`completeMeasurement()`), `MorningHrvCheckViewModel` SHALL leave all 5 wellness columns `null` when `hasUserEditedWellness == false` and no prior standalone wellness row exists, or merge edited enabled wellness fields into the single HRV row in-place (`isWellnessSaved = true`) without duplicates.
  4. *Duplicate-Free Manual Re-Save (`REQ-HRV-041.4`)*: Invoking *"Save Morning Wellness"* while a session HRV or standalone wellness entry exists SHALL update that exact entry in-place via `HrvReadinessRepository.updateEntry()`, resetting `isWellnessSaved = false` on subsequent edits while leaving Pure Wellness and `forceFullHrv` behavior intact.
  5. *Day-Grouped Sub-Entry Inspection & In-Place `MorningHrvHistoryEditDialog` (`REQ-HRV-041.5`, `ATT-10005`, refined in `ATT-11132`)*: In `AthleteProfileScreen`, tapping any individual sub-entry inside `HrvHistoryDayCard` (strictly distinct from that sub-entry's independent `>= 48.dp` Delete button) SHALL open `MorningHrvHistoryEditDialog` for that exact `HrvReadinessEntry` with populated-only read-only biometric summary (zero `--` placeholders, or `Wellness-only entry` badge when no biometrics exist) and settings-filtered `MorningWellnessInputFields`, saving enabled edits in-place while preserving measured HRV fields and disabled wellness fields untouched and emitting zero writes on cancel/dismiss across all 9 locales (`hrv_history_metric_hr_fmt`).
  6. *Complete Same-Day Morning Wellness Hydration, Waking-Only Isolation & Duplicate-Free Standalone Re-Entry (`REQ-HRV-041.6`, `ATT-10902`, refined in `ATT-11026`)*: When re-entering the Morning Check screen on the same local calendar day after persisting morning wellness values, the screen SHALL hydrate all stored non-null wellness fields (sleep duration/bedtime/wake-up, sleep quality, morning energy, muscle feel, and context tags including alcohol portions and structured `Injured`/`Sick` details) strictly from the latest waking (`posture != HrvPosture.OVERNIGHT_WEARABLE`) wellness-bearing entry of that day without overwriting earlier manual edits, setting `hasUserEditedWellness = true`, or binding to prior HRV-bearing or `OVERNIGHT_WEARABLE` rows, while also excluding `OVERNIGHT_WEARABLE` rows from prior-day `Injured`/`Sick` carry-over and binding only hydrated waking standalone wellness rows so subsequent edits, saves, HRV completions, or HRV discards preserve wellness in-place without duplicate, clobbered, or echo-looped rows.

---

### REQ-HRV-042: Health Connect Sleep Auto-Prefill & 9-Language Localization [Implemented]
- **Tests**: `TST-HRV-042`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `HealthConnectManager.kt`, `strings_hrv.xml`
- **Rationale**: Reduces manual morning sleep logging effort by reading recent Android Health Connect sleep sessions (`ATT-7034`).
- **Description**: `HealthConnectManager` SHALL optionally read and prefill sleep duration from the latest `SleepSessionRecord` within the trailing 24 hours when Health Connect sleep permissions are granted, maintaining 100% 9-locale string parity.

---

### REQ-HRV-043: Pure Wellness Mode Gating & HRV Fallback on MorningHrvCheckScreen (`ATT-8598`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Pure morning sleep & wellness UI gating and HRV fallback on MorningHrvCheckScreen (refining `REQ-HRV-040` and `REQ-PER-032`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-043`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MorningHrvCheckViewModel.kt`, `MorningHrvCheckScreen.kt`, `res/values*/strings_hrv.xml`
- **Rationale**: Simplifies `MorningHrvCheckScreen` into a distraction-free subjective logging view when athletes enable Morning Wellness while hiding the Start Screen HRV prompt (`ATT-8598`).
- **Description**:
  1. *Pure Wellness Flag & State Derivation (`REQ-HRV-043.1`)*: `MorningHrvUiState` SHALL collect `showMorningCheckOnStartScreen` from `TuningPreferencesDataStore` and derive `isPureWellnessMode = true` strictly when `!showMorningCheckOnStartScreen && enableMorningSleepAndWellness && phase == MorningHrvPhase.READY`.
  2. *Pure Wellness UI & Empty-Toggle Hint (`REQ-HRV-043.2`)*: In pure wellness mode, `MorningHrvCheckScreen` SHALL hide HRV protocol, posture/duration, pacing cards, TopAppBar HRV info button, and Start CTA, adapt TopAppBar titles to Morning Check wellness copy, promote *Save Morning Wellness* as the primary filled button, and display `morning_hrv_wellness_empty_hint` when all 4 wellness dimensions are disabled.
  3. *Full HRV Layout Preservation (`REQ-HRV-043.3`)*: Whenever `showMorningCheckOnStartScreen == true`, `!enableMorningSleepAndWellness`, or `phase != MorningHrvPhase.READY`, `MorningHrvCheckScreen` SHALL display the full HRV measurement UI and controls unchanged.
  4. *9-Locale Parity & Theme Previews (`REQ-HRV-043.4`)*: `morning_hrv_wellness_subtitle` and `morning_hrv_wellness_empty_hint` SHALL maintain 100% 9-locale parity (zero emojis) paired with Light/Dark/AMOLED Compose previews covering pure wellness, full HRV+wellness, and active states.

---

### REQ-HRV-045: Preserve Full HRV Measurement UI via Route Override from AthleteProfile HRV Tab (`ATT-8846`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Parameterized `NavRoutes.MORNING_HRV` route override (`forceFullHrv`) preserving full HRV measurement UI when launched from `AthleteProfileScreen` HRV tab (refining `REQ-HRV-043`, `REQ-PER-032`, `REQ-HRV-040`, and `REQ-UI-525`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-045`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `MorningHrvCheckScreen.kt`
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Allows athletes who disable Start-screen HRV prompts (Pure Wellness Mode) to still run on-demand Morning HRV measurements directly from *Athlete Profile -> HRV* (`ATT-8846`).
- **Description**:
  1. *Parameterized Route & Drawer Symmetry (`REQ-HRV-045.1`)*: `NavRoutes` SHALL define `ARG_FORCE_FULL_HRV = "forceFullHrv"` and `morningHrv(forceFullHrv: Boolean = false)` returning `"morning_hrv"` when false and `"morning_hrv?forceFullHrv=true"` when true while keeping bare `MORNING_HRV` and navigation drawer IDs backward compatible.
  2. *Entry-Source Route Wiring (`REQ-HRV-045.2`)*: `ATrainingTrackerApp` SHALL parse boolean `forceFullHrv` (default `false`), navigating with `forceFullHrv = true` from *Athlete Profile -> HRV* and `forceFullHrv = false` from Start Screen and Drawer entries.
  3. *Full HRV Override & Pure Wellness Regression Guard (`REQ-HRV-045.3`)*: `MorningHrvCheckScreen` SHALL derive `isPureWellnessMode = !forceFullHrv && !uiState.showMorningCheckOnStartScreen && uiState.enableMorningSleepAndWellness && uiState.phase == MorningHrvPhase.READY`, rendering full HRV measurement controls whenever `forceFullHrv == true` while preserving Pure Wellness Mode when `forceFullHrv == false`.
  4. *Screen Structural & Preview Hygiene (`REQ-HRV-045.4`)*: Route override support SHALL maintain private Compose previews and introduce zero new UI strings while keeping `AthleteProfileScreen` and `MorningHrvCheckViewModel` decoupled.
- **Invariants**: `AthleteProfileScreen.kt` and `MorningHrvCheckViewModel.kt` unmodified; `MorningHrvCheckScreen.kt <= 1,500` LoC; `NavRoutes.MORNING_HRV` & drawer mapping backward compatible.

---

### REQ-HRV-049: Polar Verity Sense Optical PPI Support in Morning HRV Check, Provenance Persistence & Baseline Isolation (`ATT-9177`, refined `ATT-10472`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Backward-compatible optical PPI beat flag, optical-aware morning HRV guidance (conditioned on ECG morning HRV history per `ATT-10472`) and signal-quality gating, SQLite v2->v3 modality provenance with `.attbackup` parity, and isolated ECG vs Optical PPI 60-day SWC baselines (refining `REQ-PER-030`, `REQ-PER-032`, `REQ-PER-033`, and `REQ-TRK-067`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-049`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RrBeatEvent.kt`, `HrvSignalQualityAnalyzer.kt`, `HrvSensorModality.kt`, `HrvReadinessEntry.kt`, `HrvReadinessDatabaseManager.kt`, `HrvReadinessCalculator.kt`, `HrvReadinessRepository.kt`, `MorningHrvUiState.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvHeaderComponents.kt`, `MorningHrvOpticalCards.kt`, `HrvReadinessTrendMath.kt`, `HrvReadinessTrendCard.kt`, `res/values*/strings_hrv.xml`
- **Rationale**: Enables slip-on Polar Verity Sense optical PPI morning rMSSD checks while suppressing misleading ECG smoothed-stream warnings, tailoring baseline wording to ECG history (`ATT-10472`), and isolating optical SWC baselines from ECG strap trends (`ATT-9177`).
- **Description**:
  1. *Backward-Compatible Optical PPI Contract & Signal Quality Mode (`REQ-HRV-049.1`)*: `RrBeatEvent` and `HrvSignalQualityAnalyzer` SHALL carry an optional `isOpticalPpi: Boolean = false` flag so optical PPI streams bypass ECG-specific `QUANTIZED_SYNTHETIC` and `SMOOTHED_STREAM` gates while strictly enforcing `INSUFFICIENT_DATA` (`< 30` beats) and `HIGH_ARTIFACTS` (`> 5.0%`).
  2. *Non-Sticky Optical Guidance Conditioned on ECG History (`REQ-HRV-049.2`, refined `ATT-10472`)*: `MorningHrvCheckViewModel`, `MorningHrvOpticalCards`, and `MorningHrvHeaderComponents` SHALL track optical sessions non-stickily (`hasEcgMorningHrvHistory()` reactive via mutation bus, excluding wellness-only and `OVERNIGHT_WEARABLE` rows), rendering strictly stillness/contact guidance when `hasEcgBaselineHistory == false` while retaining the separate-optical-baseline note when `hasEcgBaselineHistory == true` across all 9 locales.
  3. *`HrvSensorModality` Schema Migration, Backup & Primary Flag Isolation (`REQ-HRV-049.3`)*: `HrvReadinessDatabaseManager` (`v2 -> v3`, `sensor_modality TEXT NOT NULL DEFAULT 'ECG'`) and `HrvReadinessEntry` SHALL persist `HrvSensorModality` (`ECG` / `OPTICAL_PPI`) symmetrically across creation, upgrade, `.attbackup`, and `(date_iso, posture, sensor_modality)` primary-reading isolation.
  4. *ECG vs Optical SWC Baseline Isolation & Trend Cohort Selector (`REQ-HRV-049.4`)*: `HrvReadinessCalculator`, `HrvReadinessRepository`, `HrvReadinessTrendMath`, and `HrvReadinessTrendCard` SHALL isolate 7-day rolling curves and 60-day SWC corridors strictly by `(posture, sensorModality)`, default optical-only athletes to `OPTICAL_PPI`, and render an optical provenance badge plus modality segmented selector when both cohorts exist for the active posture.

---

### REQ-HRV-052: Morning HRV Check 3-State HR/RR-PPI Readiness Gate, One-Shot Auto-Start, Live Dropout Guidance & Standalone Wellness Preservation (`ATT-9323`, refined `ATT-9738`, `ATT-10096`) [Verified]
- **System Requirement(s)**: `SYSREQ-TRK-012` (Live HRV / RR-Interval Streaming & DFA Alpha-1 Threshold Estimation — 3-state live HR & beat-to-beat RR/PPI readiness gating, one-shot auto-start in full HRV mode, and mid-measurement dropout guidance in `MorningHrvCheckScreen` and `MorningHrvCheckViewModel`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-052`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MorningHrvCheckViewModel.kt`, `MorningHrvUiState.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvCheckPreviews.kt`, `values*/strings_hrv.xml`
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: morning_hrv_state_no_sensor, morning_hrv_no_sensor_hint, morning_hrv_state_no_rr, morning_hrv_rr_waiting_short, morning_hrv_no_rr_hint, morning_hrv_rr_dropout_title, morning_hrv_rr_dropout_hint)`
- **Rationale**: Prevents empty 0-beat HRV recordings by distinguishing `NO_HR_SENSOR`, `HR_CONNECTED_NO_RR`, and `RR_READY` via live non-gap RR/PPI beat freshness (`ATT-9323`, `ATT-9738`, `ATT-10096`).
- **Description**:
  1. *3-State Live Readiness & 5-Second Stale Watchdog (`REQ-HRV-052.1`, refined `ATT-10096`)*: `MorningHrvUiState` and `MorningHrvCheckViewModel` SHALL model `MorningHrvSensorReadiness` (`NO_HR_SENSOR`, `HR_CONNECTED_NO_RR`, `RR_READY`), unlocking `RR_READY` and enabling auto-start (`!isPureWellnessMode` once preferences hydrate) strictly upon receiving valid finite non-gap `RrBeatEvent` beats while degrading back after a `5_000L` ms beat stall or sensor disconnect and flagging `isRrSignalLostDuringMeasurement` during active phases.
  2. *Defense-in-Depth Start & One-Shot Auto-Start Guard (`REQ-HRV-052.2`, refined `ATT-10096`)*: `MorningHrvCheckViewModel.startMeasurement()` SHALL reject execution whenever `!canStartMeasurement` (`NO_HR_SENSOR` or `HR_CONNECTED_NO_RR`), mark `autoStartConsumed = true`, arm the 5-second watchdog, and require an explicit manual Start tap after cancel, discard, dropout abort, or completion.
  3. *3-State Guidance & Unblocked Standalone Wellness (`REQ-HRV-052.3`)*: `MorningHrvCheckScreen` SHALL bind Start button enablement to `canStartMeasurement`, render readiness-specific guidance (`errorContainer` for `NO_HR_SENSOR`, amber for `HR_CONNECTED_NO_RR`, clean ready state for `RR_READY`), and keep standalone Morning Sleep & Wellness saving 100% enabled in all 3 states.
  4. *Live Mid-Measurement RR/PPI Dropout Guidance (`REQ-HRV-052.4`)*: Whenever `isRrSignalLostDuringMeasurement` triggers during `STABILIZING`, `MEASURING`, or `EXTENDING`, `MorningHrvCheckScreen` SHALL immediately show localized dropout guidance and clear it automatically if live RR/PPI beats resume.
  5. *9-Locale Parity & Compact Ergonomics (`REQ-HRV-052.5`)*: All 7 `REQ-HRV-052` string keys SHALL maintain 100% 9-locale parity (`strings_hrv.xml`) without mid-word wrapping or overflow at `360.dp`.
- **Invariants**: `MorningHrvCheckScreen.kt` / `MorningHrvCheckViewModel.kt <= 1,500` LoC; `0` DB migrations; `0` workout creation side effects.

---

### REQ-HRV-053: Polar Verity Sense Resting Optical PPI Recovery After `recoverHrStream()` (`ATT-9739`) [Verified]
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-012` (BLE sensor stream health recovery and Polar Verity Sense resting optical PPI continuity for Morning HRV Check)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-053`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `docs/architecture/detailed_design/my_btle_device.md`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: Restores Verity Sense resting optical PPI streaming automatically after `recoverHrStream()` restarts HR in `READY`/`IDLE` mode while preserving active-workout suppression and offline GATT yield locks (`ATT-9739`).
- **Description**:
  1. *Delayed Resting Verity Sense PPI Restart (`REQ-HRV-053.1`)*: After `PolarOnlineStreamingBridge.recoverHrStream()` stops Verity Sense PPI and restarts HR collection on a connected non-yielded Verity Sense in resting `READY`/`IDLE` mode with PMD online streaming ready, `PolarOnlineStreamingBridge` SHALL schedule a single-flight cancellable sibling settle timer (`500 ms`) via `PolarPmdStreamCoordinator.YieldAwareDelayedRestart` to restart `startPpiCollection()` with `ERROR_ALREADY_IN_STATE` recovery.
  2. *Workout Isolation, Yield Coexistence & Teardown Cancellation (`REQ-HRV-053.2`)*: `PolarOnlineStreamingBridge` and `PolarPmdStreamCoordinator` SHALL suppress PPI scheduling during active/paused workouts, on ECG sensors, on disconnect/shutdown, and across `pauseForOfflineSync()`/`resumeAfterOfflineSync()` yield windows, atomically cancelling pending PPI restarts on disconnect, teardown, or state transitions.
  3. *Acyclic Locking & Structural Parity (`REQ-HRV-053.3`)*: `PolarOnlineStreamingBridge` and `PolarPmdStreamCoordinator` SHALL preserve the acyclic lock order (`gattActionLock -> OneShotTimer.lock -> offlineYieldLock`), existing public JVM signatures, and aligned detailed design documentation (`my_btle_device.md`).
- **Invariants**: `PolarOnlineStreamingBridge.kt <= 1,490/1,500` LoC; `0` edits to `DeviceManager.java`, `TrackerService.java`, `MyBTLEDevice.java`, `PolarHrStreamHealthMonitor.kt`, `PolarVeritySenseOfflineController.kt`; `0` string changes.

---

### REQ-HRV-054: Morning HRV Check Quantified Alcohol Portions & Structured Injured/Sick Context Tags (`ATT-9796`, refined in `ATT-9978`) [Verified]
- **System Requirement(s)**: Derived (SW-only) extending `SYSREQ-TRK-012` (morning HRV wellness context quantification & structured health tags)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-054`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `HrvContextTagCodec.kt`, `HrvReadinessEntry.kt`, `MorningHrvContextTagCoordinator.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `MorningHrvStructuredTagComponents.kt`, `MorningHrvContextComponents.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvHistoryEditDialog.kt`, `AthleteProfileScreen.kt`, `HrvReadinessTrendMath.kt`, `HrvReadinessTrendCard.kt`, `values*/strings_hrv.xml`
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: morning_hrv_tag_alcohol_with_portions, morning_hrv_alcohol_portions_label, morning_hrv_tag_injured, morning_hrv_tag_with_severity, morning_hrv_tag_severity_*, morning_hrv_injured_*, morning_hrv_sick_*, morning_hrv_tag_detail_other, morning_hrv_tag_note_label, tuning_morning_context_tags_title)`
- **Rationale**: Enables quantifying alcohol portions (`1..4+`) and logging structured `Injured` / `Sick` severity, body regions/symptoms, and notes with progressive disclosure and prior-day carry-over (`ATT-9796`, `ATT-9978`).
- **Description**:
  1. *Backward-Compatible Alcohol Portion Codec (`REQ-HRV-054.1`)*: `HrvContextTagCodec` SHALL encode quantified alcohol portions (`Alcohol:1`..`Alcohol:4+`) alongside sorted sibling tags inside `context_tags` with zero DB migration while parsing both legacy plain `"Alcohol"` and arbitrary `"Alcohol:N"` tokens safely without exceptions.
  2. *ViewModel Alcohol Portion State Lifecycle (`REQ-HRV-054.2`)*: `MorningHrvCheckViewModel` SHALL initialize `alcoholPortions = 1` on Alcohol selection, clamp selections to `1..4`, clear on deselection, and persist encoded tags via `HrvContextTagCodec.encode()`.
  3. *Progressive Inline Alcohol Selector (`REQ-HRV-054.3`)*: `MorningHrvContextComponents` SHALL reveal a 1-row `SingleChoiceSegmentedButtonRow` (`1 / 2 / 3 / 4+`) strictly when `Alcohol` is selected, updating chip readout counts (`Alcohol (2)`) cleanly across `360.dp @ 1.3x` stress locales.
  4. *History & Trend Tooltip Display (`REQ-HRV-054.4`)*: `HrvContextTagFormatter` and `HrvContextTagBadgesRow` SHALL render localized portion and severity tags across History rows, Result cards, and HRV Trend tooltips with 100% 9-locale parity and zero decorative emojis.
  5. *Structured `Injured` & `Sick` Delimiter-Safe Codec (`REQ-HRV-054.5`, `ATT-9978`)*: `HrvContextTagCodec` SHALL encode `Injured` and `Sick` structured details (`severity 1..3`, 10 injury regions / 7 sick symptoms, and UTF-8 percent-escaped note) losslessly inside `context_tags` (`DB_VERSION = 4` unchanged) with 100% legacy backward compatibility and zero readiness score impact.
  6. *Progressive-Disclosure `Injured` & `Sick` UI Panels (`REQ-HRV-054.6`, `ATT-9978`)*: `MorningContextTagsSection` and `StructuredContextTagDetailPanel` SHALL render a 5-tag row (`Sick`, `Injured`, `Alcohol`, `Travel`, `Rest`), expanding severity (`Mild` default), region/symptom multi-select chips, and single-line note input strictly when selected across both Morning Check and `MorningHrvHistoryEditDialog`.
  7. *Multi-Day Carry-Over & Direct Existing-Entry Load (`REQ-HRV-054.7`, `ATT-9978`)*: `MorningHrvContextTagCoordinator` SHALL preload the latest prior calendar day's `Injured`/`Sick` structured details asynchronously on fresh Morning Check toggles before manual detail edits (clearing carry-over on healthy prior days) while loading persisted entry details directly when editing an existing record.
  8. *9-Locale Parity & Stress-Viewport Ergonomics (`REQ-HRV-054.8`, `ATT-9978`)*: All structured context-tag resources (`29` keys + `tuning_morning_context_tags_title`) SHALL achieve 100% 9-locale parity with non-wrapping single-line severity chips across `360.dp @ 1.3x` in `de` and `pl`.
- **Invariants**: `0` DB schema migrations; `MorningHrvCheckScreen.kt <= 1,500` LoC; `HrvReadinessCalculator` baseline math unchanged.

---

### REQ-HRV-055: Morning Check Sleep Duration Input via Bedtime & Wake-up Time with Smart Defaults & SQLite v4 Persistence (`ATT-9971`, refined in `ATT-10003`, `ATT-10902`) [Verified]
- **System Requirement(s)**: Derived (SW-only) extending `SYSREQ-TRK-012` (morning HRV sleep bedtime/wake-up capture & SQLite v4 persistence)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-055`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `SleepInputMode.kt`, `SleepScheduleMath.kt`, `MorningHrvSleepCoordinator.kt`, `MorningHrvSleepComponents.kt`, `HrvReadinessDatabaseManager.kt`, `HrvReadinessEntry.kt`, `HrvReadinessRepository.kt`, `HealthConnectManager.kt`, `TuningPreferencesDefaults.kt`, `TuningPreferencesDataStore.kt`, `MorningCheckSection.kt`, `AdvancedTuningScreen.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvContextComponents.kt`, `MorningHrvCheckScreen.kt`, `AthleteProfileScreen.kt`, `values*/strings_hrv.xml`
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: tuning_morning_sleep_input_mode_title, tuning_morning_sleep_input_mode_bedtime, tuning_morning_sleep_input_mode_slider, morning_hrv_sleep_bedtime_label, morning_hrv_sleep_wakeup_label, morning_hrv_sleep_step_minus_5m, morning_hrv_sleep_step_plus_5m, morning_hrv_sleep_picker_bedtime_title, morning_hrv_sleep_picker_wakeup_title, morning_hrv_sleep_summary_with_range, morning_hrv_sleep_summary_duration_only)`
- **Rationale**: Eliminates mental sleep-hour subtraction via direct Bedtime/Wake-up `-5m`/`+5m`/TimePicker inputs and smart morning defaults while keeping the legacy 3h–12h slider selectable and hydrated across same-day re-entries (`ATT-9971`, `ATT-10003`, `ATT-10902`).
- **Description**:
  1. *Settings Mode Preference & Independent Last-Sleep Persistence (`REQ-HRV-055.1`)*: `TuningPreferencesDataStore` SHALL persist `sleepInputMode: SleepInputMode` (`BEDTIME_AND_WAKE` default vs `DURATION_SLIDER` legacy) and independent last-used bedtime/wake-up minutes (`23:00` / `06:30` initial defaults) without clobbering across tuning saves, surfaced conditionally in `MorningCheckSection`.
  2. *Wrap-Around Sleep Math & Source Precedence (`REQ-HRV-055.2`, refined `ATT-10902`)*: Sleep scheduling logic SHALL normalize midnight wrap-around minutes (`Math.floorMod`, equal times yielding `0`), apply strict precedence **`Manual Edit > Hydrated Entry > HC Prefill > Smart Default`** across both `BEDTIME_AND_WAKE` and `DURATION_SLIDER` modes (restoring persisted `sleepDurationMin` even when bedtime and wake-up columns are `null`, while constraining smart defaults to `BEDTIME_AND_WAKE`, pre-cutoff hours, and `1..840` min spans), keep hydrated prior HRV-bearing rows unbound, and null bedtime/wake-up columns when saving in `DURATION_SLIDER` mode.
  3. *Health Connect Sleep Session Prefill (`REQ-HRV-055.3`)*: `HealthConnectManager.getLastNightSleepSession()` SHALL extract local bedtime, wake-up time, and duration from the trailing 24h `SleepSessionRecord` off the Main Thread and apply prefill strictly when `!hasUserEditedSleep && !hasHydratedEntrySleep`.
  4. *SQLite v4 Migration & Summary Range Display (`REQ-HRV-055.4`)*: `HrvReadinessDatabaseManager` (`DB_VERSION = 4`) SHALL persist nullable `sleep_bedtime_min` and `sleep_wake_min` symmetrically across creation, upgrade, and cursor mapping, displaying `HH:MM – HH:MM` beside sleep duration in Result and History rows when populated.
  5. *Material 3 Stepper/TimePicker Sheet & 9-Locale Ergonomics (`REQ-HRV-055.5`)*: `MorningHrvSleepComponents` SHALL provide `-5m` / `[ HH:MM ]` / `+5m` controls opening Material 3 `TimePicker` inside `AppModalBottomSheet` (and preserve the `3h–12h` slider in `DURATION_SLIDER` mode) with 100% 9-locale parity across `360.dp @ 1.3x` stress viewports.
- **Invariants**: `HrvReadiness.db` v4 parity across `onCreate`/`onUpgrade` and `DatabaseSchemaRegistry`; `MorningHrvCheckScreen.kt <= 1,500` LoC; `TuningPreferencesDataStore.kt <= 2,410` LoC; `AthleteProfileScreen.kt <= 1,975` LoC.

---

### REQ-HRV-056: Fitness & Physiology Wellness Tab with 3-Lane Sleep, Subjective Ratings, and Quantified Context-Tag Charts (`ATT-9952`) [Verified]
- **System Requirement(s)**: Derived (SW-only) extending `SYSREQ-TRK-012` (longitudinal morning wellness visualization in Fitness & Physiology)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-056`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MorningWellnessTrendModel.kt`, `MorningWellnessTrendChart.kt`, `MorningWellnessTrendCard.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `ATrainingTrackerApp.kt`, `Color.kt`, `values*/strings_hrv.xml`
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: fitness_tab_wellness, wellness_log_morning_cta, wellness_trend_title, wellness_trend_subtitle, wellness_range_7d, wellness_range_14d, wellness_range_28d, wellness_lane_sleep, wellness_lane_ratings, wellness_lane_tags, wellness_legend_sleep_duration, wellness_legend_sleep_target, wellness_legend_sleep_quality, wellness_legend_morning_feeling, wellness_legend_muscle_soreness, wellness_legend_alcohol_scale, wellness_readout_no_entry, wellness_readout_score_fmt, wellness_readout_scrub_hint, wellness_empty_onboarding_title, wellness_empty_onboarding_desc, wellness_empty_window_title, wellness_empty_window_desc)`
- **Rationale**: Visualizes sleep, subjective `1..5` ratings, and quantified context tags longitudinally in *Fitness & Physiology*—including for Pure Wellness users with zero HRV strap records (`ATT-9952`, `ATT-10009`, `ATT-10012`, `ATT-10431`).
- **Description**:
  1. *Dedicated Wellness Tab & Isolated ViewModel State (`REQ-HRV-056.1`, refined `ATT-10012`, `ATT-10431`)*: `resolveFitnessHubTabs` and `AthleteProfileScreen` SHALL include a dedicated **Wellness** tab immediately after **HRV & Readiness** (`[conditional PMC, HRV & Readiness, Wellness, Body & Thresholds, conditional MMP, conditional Cardio-Power]`), backed by isolated `wellnessUiState` refreshed reactively on readiness mutations and navigating to `NavRoutes.morningHrv(forceFullHrv = false)`.
  2. *Dedicated `7d / 14d / 28d` Time-Range Selector (`REQ-HRV-056.2`)*: `MorningWellnessTrendCard` SHALL render a Material 3 `SingleChoiceSegmentedButtonRow` (`icon = {}`) switching between `7d`, `14d` (default), and `28d` windows with non-overlapping horizontally clamped date ticks.
  3. *Settings-Driven Visibility, Pure-Wellness Support & Sparse Data (`REQ-HRV-056.3`)*: `MorningWellnessTrendProjector` SHALL filter visible lanes/series by active Morning Check settings, include pure-wellness rows (`rmssdMs == null && lnRmssd == null`, deduplicated deterministically per day), and render unlogged calendar slots cleanly as gaps.
  4. *Aligned 3-Lane Chart, Upward-Is-Better Ratings & Gesture-Safe Scrubbing (`REQ-HRV-056.4`, refined in `ATT-10009`)*: `MorningWellnessTrendCanvas` SHALL plot Sleep Duration (`7.5h` target), upward-is-better `1..5` ratings (`Sleep Quality`, `Morning Feeling`, `Muscle Feel` via `muscleFeel1To5`), and responsive Quantified Alcohol / Context-Tag strips on one shared X-axis with horizontal `ChartGestureDisambiguator` tap/scrub readout updating the header synchronously.
  5. *9-Locale Parity & Centralized Theme Tokens (`REQ-HRV-056.5`)*: All Wellness strings and Light/Dark/AMOLED `TTColor` tokens SHALL maintain 100% 9-locale parity with zero mid-word wrapping across `360.dp @ 1.3x`.

---

### REQ-HRV-057: HRV Readiness Trend Optional Morning Resting HR (RHR) Overlay, Secondary `bpm` Y-Axis & Persisted Preference (`ATT-10042`) [Verified]
- **System Requirement(s)**: Derived (SW-only) extending `SYSREQ-TRK-012` & `REQ-PER-033` (longitudinal autonomic readiness interpretation pairing Morning HRV with Morning Resting HR)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-057`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `HrvReadinessTrendMath.kt`, `HrvReadinessTrendCanvas.kt`, `HrvReadinessTrendCard.kt`, `HrvReadinessTrendChart.kt`, `SettingsDataStore.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `MorningHrvHistoryEditDialog.kt`, `values*/strings_hrv.xml`
- **Localization Parity**: `9/9 locales (values*/strings_hrv.xml: hrv_readiness_trend_title_with_rhr, hrv_readiness_toggle_resting_hr, hrv_readiness_rhr_axis_unit)`
- **Rationale**: Lets athletes pair Morning HRV trends with an optional Day `D` Morning Resting HR curve on an independent right-hand `bpm` axis to disambiguate acute illness/stress from parasympathetic saturation (`ATT-10042`, `ATT-10072`).
- **Description**:
  1. *Isolated `restingHrBpm` Series & Nice-Step Secondary `bpm` Y-Axis (`REQ-HRV-057.1`)*: `HrvReadinessTrendMath` SHALL propagate positive `restingHrBpm` per posture/modality cohort and compute an outlier-resilient (`Rule 48` IQR-clamped when `N >= 4`) secondary right-hand integer `bpm` Y-axis specification (`null` when no positive RHR exists).
  2. *Persisted Optional Toggle, Dynamic Title & Inline Legend (`REQ-HRV-057.2`)*: `HrvReadinessTrendCard` SHALL expose a persisted `Resting HR (bpm)` switch (`SettingsDataStore.KEY_HRV_TREND_SHOW_RESTING_HR`, default `false`), switching the header dynamically to the HRV+RHR title and rendering a dashed+hollow-ring legend swatch whenever active with RHR data.
  3. *Day `D` RHR Overlay, Weekend Shading & Synchronized Hit-Testing (`REQ-HRV-057.3`, refined in `ATT-10072`)*: `HrvReadinessTrendCanvas` SHALL draw subtle Saturday–Sunday weekend bands (`computeHrvWeekendBands`), plot dashed hollow-ring RHR at Day `D` against the right-hand `bpm` spine using shared font-scale-aware padding aligned with horizontal scrub hit-testing and localized tooltip readouts while preserving `D + 0.5` training-load bars.
  4. *9-Locale Parity & Stress-Viewport Ergonomics (`REQ-HRV-057.4`)*: All new RHR strings and Light/Dark/AMOLED tokens SHALL maintain 100% 9-locale parity across `360.dp @ 1.3x` (`en`/`de`/`pl`) with zero wrapping or clipping.

---

### REQ-HRV-058: Navigate to Athlete Profile HRV & Readiness Tab on Morning HRV Check Done (`ATT-10430`) [Verified]
- **System Requirement(s)**: Derived (SW-only) extending `SYSREQ-TRK-012` (direct post-measurement navigation from Morning HRV Check to longitudinal HRV & Readiness evaluation)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-058`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `AthleteProfileScreen.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvActionComponents.kt`
- **Localization Parity**: `N/A - no UI strings (reuses existing 9-locale fitness_tab_hrv and morning_hrv_pinned_btn_done)`
- **Rationale**: Takes the athlete directly to their updated **HRV & Readiness** trend and history upon tapping **Done** after a Morning HRV Check (`ATT-10430`).
- **Description**:
  1. *Semantic Athlete Profile Tab Route (`REQ-HRV-058.1`)*: The Athlete Profile navigation destination SHALL accept an optional semantic tab argument identifying `"hrv"` while preserving bare default route compatibility and navigation drawer mapping for all existing callers.
  2. *Dynamic Tab Resolution & Manual Switch Preservation (`REQ-HRV-058.2`)*: When opened with semantic tab `"hrv"`, Fitness & Physiology SHALL select the **HRV & Readiness** tab by semantic tab identity regardless of preceding conditional tabs or asynchronous tab loading, without overriding subsequent manual user tab switches and without pushing duplicate Athlete Profile entries when already open on the backstack.
  3. *Post-Flush Done Navigation & Backstack Hygiene (`REQ-HRV-058.3`)*: Upon tapping **Done** after a saved Morning HRV measurement (auto-saved or manually saved after a high-artifact warning), the application SHALL persist any unsaved Sleep & Wellness edits first, remove Morning HRV Check from the backstack, and open Fitness & Physiology directly on the **HRV & Readiness** tab so system Back never returns to the finished measurement screen.
  4. *Unchanged Back, Discard & Pure Wellness Flows (`REQ-HRV-058.4`)*: Tapping top-bar Back, system Back, or Discard on Morning HRV Check, or saving in Pure Wellness mode, SHALL preserve existing behavior without navigating to Fitness & Physiology.

---

### REQ-HRV-059: Prominent Done (Fertig) CTAs Near Messergebnis and Bottom of Morning Sleep & Wellness (`ATT-10448`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Morning HRV Check unified-layout CTA placement without altering hardware/sensor acquisition interfaces
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-059`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MorningHrvCheckScreen.kt`, `MorningHrvActionComponents.kt`
- **Localization Parity**: `N/A - no UI strings (reuses existing 9-locale morning_hrv_pinned_btn_done)`
- **Rationale**: Adds prominent full-width **Done** (`Fertig`) buttons directly beneath **Messergebnis** (`ReadinessResultCard`) and at the bottom of **Morning Sleep & Wellness** so athletes never have to hunt for the compact pinned **Done** button (`ATT-10448`).
- **Description**:
  1. *Prominent Done CTA Near Messergebnis & Bottom of Morning Sleep & Wellness (`REQ-HRV-059.1`)*: In unified pinned Morning HRV Check mode (`!isPureWellnessMode && enableMorningSleepAndWellness`), whenever `phase == COMPLETED` and `isSaved == true` (auto-saved or manually saved), the screen SHALL display two full-width filled Material 3 **Done** (`R.string.morning_hrv_pinned_btn_done`) primary action buttons (`heightIn(min = 52.dp)`, `RoundedCornerShape(12.dp)`, single-line non-wrapping text across `360.dp @ 1.3x` stress locales): one directly below `ReadinessResultCard` inside `UnifiedInfoOrResultSlot` (`morning_hrv_result_done_button`) and one at the bottom of `MorningWellnessSection` below the standalone wellness save button (`morning_hrv_wellness_done_button`), while retaining the pinned bar's `morning_hrv_pinned_done_button` and `<= 1 dp` scroll stability across phase transitions.
  2. *Shared Post-Flush Done Dispatch & Double-Tap Safety (`REQ-HRV-059.2`)*: Tapping either `morning_hrv_result_done_button` or `morning_hrv_wellness_done_button` SHALL invoke the shared ViewModel-owned `onDoneClicked(onDoneNavigateToHrvEvaluation)` flow so unsaved Sleep & Wellness edits persist in-place before navigating to Fitness & Physiology's **HRV & Readiness** tab (`REQ-HRV-058.3`) and concurrent or repeated taps across any **Done** button execute completion strictly once while persistence is in flight.
  3. *Warning Emphasis & Non-Unified Mode Preservation (`REQ-HRV-059.3`)*: Both prominent unified **Done** buttons SHALL remain absent during non-completed phases (`READY`, `STABILIZING`, `MEASURING`, `EXTENDING`), during unsaved completed warning states (`phase == COMPLETED && !isSaved`, preserving Discard vs. Save emphasis), and in Pure Wellness (`REQ-HRV-043`) and HRV-only (`REQ-HRV-058`) layouts.

---

### REQ-HRV-060: Morning HRV Coroutine Cancellation Hygiene, Lossless Wellness Merge, Bounded Incremental Beat Processing, Non-Fabricating History Edit & Wellness `Injured` Tag Chart Parity (`ATT-10264`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — refines `SYSREQ-TRK-012` (Morning HRV concurrency, persistence integrity, pure-JVM DSP efficiency, and wellness chart completeness; non-medical sports & wellness boundary per `DOC-PRO-MEDTECH` Class B)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-060`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `RrArtifactFilter.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvSleepCoordinator.kt`, `MorningHrvContextTagCoordinator.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `MorningHrvExtensionCoordinator.kt`, `MorningHrvHistoryEditDialog.kt`, `MorningWellnessTrendModel.kt`, `MorningWellnessTrendChart.kt`, `MorningWellnessTrendCard.kt`, `Color.kt`
- **Localization Parity**: `N/A - 0 new string keys (reuses existing 9/9 localized morning_hrv_tag_injured, morning_hrv_error_no_rr, morning_hrv_extension_aborted_dropout; removes hardcoded English errorMessage fallbacks)`
- **Rationale**: Remediates Dual-Vendor Code Review `ATT-10177` Critical Findings `G-04`, `G-05`, and `G-06` across Morning HRV concurrency, in-place wellness persistence, BLE beat ingestion, retroactive history editing, and Wellness chart `Injured` tag visibility (`ATT-10264`).
- **Description**:
  1. *Coroutine Cancellation Propagation, Service Unbind & Transient Carry-Over Recovery (`REQ-HRV-060.1`)*: Morning HRV orchestration SHALL propagate coroutine cancellation across all asynchronous sleep, Health Connect, and context-tag operations without swallowing cancellation, release its sensor-service binding on lifecycle clearance, and keep prior-day carry-over retryable rather than permanently latched whenever a lookup fails or is cancelled.
  2. *Lossless Disabled-Column Merge, Physiological RR Bounds, Bounded Incremental Causal Filtering & Localized Error Reporting (`REQ-HRV-060.2`)*: Morning HRV persistence and live beat ingestion SHALL preserve previously stored disabled wellness columns during in-place row merges, reject non-finite or out-of-range RR intervals (`< 250 ms` or `> 2500 ms`) prior to BPM and SDNN computation, evaluate live causal artifact status in bounded per-beat work inside the pure-JVM DSP layer without per-beat full-buffer copies or full-series re-filtering, and emit error states strictly via localized string resource IDs without hardcoded English fallback literals.
  3. *Non-Fabricating History Backfill, Stable Edit Drafts, Verbatim Unknown-Tag Preservation & Locale-Safe Formatting (`REQ-HRV-060.3`)*: The Morning HRV history editor SHALL track explicitly modified wellness dimensions so saving an edit on an HRV-only or partially populated entry never fabricates untouched sleep or subjective rating values, retain unsaved edits across live configuration updates, preserve non-canonical context tags verbatim with any structured suffixes intact, and format biometric readouts using the active Compose configuration locale.
  4. *First-Class `Injured` Tag Chart & Legend Parity (`REQ-HRV-060.4`)*: The Morning Wellness trend model, Canvas chart, and legend SHALL project and render the `Injured` structured context tag with a distinct centralized Light/Dark/AMOLED theme token, dedicated chart glyph and compact-mode dot layout, and localized legend entry across all 9 supported languages without clipping or mid-word wrapping.
- **Invariants**: `0` DB schema migrations (`HrvReadiness.db` v4 unchanged); `REQ-HRV-055.2` `DURATION_SLIDER` bedtime/wake nulling preserved when sleep is enabled; pure-JVM `android.*`-free DSP segregation in `RrArtifactFilter.kt` (`DOC-PRO-MEDTECH` §3.2); strictly non-medical sports & wellness copy (`0` CE/EU MDR/FDA/"medical-grade"/diagnostic claims).

---

## 6. Post-Workout & Live HRV, DFA alpha 1 Thresholds & Autonomic Durability
*Lossless RR interval persistence, post-workout centered HRV & beat-artifact recomputation, DFA alpha 1 / rMSSD graphs, HRVT1/HRVT2 estimation & zone anchoring, autonomic durability drift, and per-device / optical workout HRV isolation.*

### REQ-PER-034: Lossless WorkoutRrIntervals Persistence, Centered Recompute & Garmin FIT HrvMesg [Verified]
- **Tests**: `TST-PER-042`, `TST-TRK-085`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutRrDatabaseManager.kt`, `WorkoutRrRepository.kt`, `WorkoutRrInterval.kt`, `HrvPostWorkoutRecomputer.kt`, `FitFileWriter.kt`, `FitWorkoutParser.kt`, `LegacyImportEngine.kt`, `TrackerService.java`
- **Rationale**: Eliminates ~60s causal trailing phase lag in exercise HRV metrics via post-workout centered-window recomputation and enables bidirectional Garmin FIT `HrvMesg` interoperability (`ATT-3543`).
- **Description**:
  1. *Lossless RR Schema Integrity (`REQ-PER-034.1`)*: `WorkoutRrDatabaseManager` and `WorkoutRrRepository` SHALL persist raw beat-to-beat intervals in `WorkoutRr.db` (`workout_rr_intervals` with `UNIQUE(workout_id, beat_index)` at `DB_VERSION >= 2`), registered in `DatabaseSchemaRegistry` and cascaded on workout deletion via `WorkoutDeletionHelper`.
  2. *Incremental Batched Flushing & Monotonic Reconstruction (`REQ-PER-034.2`)*: `TrackerService` SHALL gate beat ingestion strictly on active tracking (`mWorkoutID > 0`), reconstruct monotonic beat timestamps with `> 2000 ms` drift resynchronization, flush batches periodically in transactions, and resume `mRrBeatIndexCounter` collision-free after pause/restart.
  3. *Two-Pointer 5s Grid Centered Recompute & Session SDNN (`REQ-PER-034.3`, refined by `ATT-10834`)*: `HrvPostWorkoutRecomputer` SHALL evaluate centered DFA $\alpha_1$ ($t \pm 60\text{s}$) and rMSSD ($t \pm 30\text{s}$) via an $O(N)$ two-pointer sliding window on a 5-second grid alongside unbiased session `SDNN`, updating primary `HRV_*` columns, existing disambiguated Polar H10 columns, and existing virtual `HRV_* (HRV metrics)` composite columns without fabricating absent columns or overwriting unrelated physical sensors, and refreshing the workout strictly after summary finalization.
  4. *Garmin FIT `HrvMesg` Export (`REQ-PER-034.4`)*: `FitFileWriter` SHALL interleave standard Garmin FIT `HrvMesg` records (packing up to 5 RR intervals in seconds) with `RecordMesg` trackpoints solely when RR data exists.
  5. *Garmin FIT `HrvMesg` Import & Anchor Reconstruction (`REQ-PER-034.5`)*: `FitWorkoutParser` and `LegacyImportEngine` SHALL carry chronological `RecordMesg` anchor timestamps alongside `HrvMesg` intervals into `RrBeatTimestampReconstructor`, persisting reconstructed beats into `WorkoutRr.db` and triggering centered recomputation.
  6. *Non-HRV Zero Overhead & Asynchronous Execution (`REQ-PER-034.6`)*: Workouts without RR data SHALL incur zero `WorkoutRr.db` writes and zero `HrvMesg` records while centered recomputation executes asynchronously off the UI thread.

---

### REQ-PER-035: Interactive Workout Details DFA a1/rMSSD Charts & a1 Scatter Plot [Verified]
- **Tests**: `TST-PER-043`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TelemetryMetricGraph.kt`, `HrvAlpha1ScatterChart.kt`, `HrvAlpha1ScatterCard.kt`, `MapModels.kt`, `WorkoutRepository.kt`, `MapDetailLayout.kt`, `WorkoutDetailTabbedContent.kt`
- **Rationale**: Lets athletes inspect post-workout DFA $\alpha_1$ and rMSSD telemetry curves plus workload-vs-$\alpha_1$ scatter plots with synchronized scrubbing and artifact gap masking (`ATT-3544`, `ATT-6717`, `ATT-10311`).
- **Description**:
  1. *DFA $\alpha_1$ and rMSSD Telemetry Tracks (`REQ-PER-035.1`)*: `TelemetryMetricGraph` and `MapDetailLayout` SHALL support `HRV_DFA_A1` and `HRV_RMSSD` curves sharing canonical plot padding (`Rule 64`) and time/distance scrubbing alignment.
  2. *Artifact Suppression & Hatched Dropouts (`REQ-PER-035.2`)*: Wherever `hrvDfaA1` is null or `hrvArtifactRate > 5.0%`, `TelemetryMetricGraph` SHALL break the curve rather than interpolating and render diagonal gap hatching across suppressed intervals.
  3. *Threshold Reference Lines & Y-Axis Clamping (`REQ-PER-035.3`)*: DFA $\alpha_1$ graphs SHALL draw dashed threshold guides at the athlete's configured `dfaA1ThresholdT1`/`T2` (`0.75`/`0.50` defaults) within `[0.2, 1.4]` clamped outlier-resilient bounds (`Rule 48`).
  4. *Intensity Scatter Plot, Pace Scaling, Hoisted Mode Sync & Physiological Gating (`REQ-PER-035.4`, refined `ATT-10311`)*: `HrvAlpha1ScatterCard` SHALL render strictly once under `WorkoutDetailSectionType.HRV`, plotting 5s-decimated valid ($\le 5\%$ artifact) $\alpha_1$ points against HR, Power, or slow-to-fast Running speed (`PaceFormatter`), sharing hoisted `selectedMode` with `HrvThresholdSummaryCard` and enforcing negative slope, `R² >= 0.10`, and crossing-span gating before rendering T1/T2 vertical markers.
  5. *Non-HRV Graceful Omission (`REQ-PER-035.5`)*: Workouts lacking valid HRV trackpoints SHALL completely omit HRV telemetry graphs and `HrvAlpha1ScatterCard` with zero layout shift.
  6. *Touch Disambiguation & 9-Locale Parity (`REQ-PER-035.6`)*: Horizontal chart scrubbing SHALL yield vertical drags via `ChartGestureDisambiguator` and maintain 100% 9-locale parity across all labels and descriptions.

---

### REQ-PER-036: Confidence-Gated HRVT1/HRVT2 Threshold Estimation & Summary Card [Verified]
- **Tests**: `TST-PER-044`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `HrvThresholdEstimator.kt`, `HrvThresholdSummaryCard.kt`, `WorkoutDetailTabbedContent.kt`, `strings_hrv.xml`
- **Rationale**: Estimates physiologically validated $HRVT_1$ and $HRVT_2$ thresholds using fresh-window selection, 60s decorrelation, lag compensation, and explicit confidence gating without out-of-span extrapolation (`ATT-3554`, `ATT-10311`).
- **Description**:
  1. *Fresh-Window Telemetry Selection (`REQ-PER-036.1`)*: `HrvThresholdEstimator` SHALL restrict free-progression regression to active time `600..3600 s` (`10–60 min`, artifact `<= 5.0%`, excluding pauses) and guided step/ramp sessions (`ATT-4969`) to their post-warmup monotonic stage.
  2. *Decimated Grid Regression & MRT Lag Compensation (`REQ-PER-036.2`)*: `HrvThresholdEstimator` SHALL compute regressions on 60s decimated averages (`N_eff = floor(K / 12)`) or discrete step means, subtracting $\tau_{\text{MRT}} = 45\text{ s}$ on continuous ramps prior to intensity mapping.
  3. *Independent Span Gating & Extrapolation Prevention (`REQ-PER-036.3`, refined `ATT-10311`)*: `HrvThresholdEstimator` SHALL emit $HRVT_1$ (`>= 0.85 .. <= 0.65`) and $HRVT_2$ (`>= 0.60 .. <= 0.45`) independently when span criteria pass, returning `null` with diagnostic `LOW` confidence whenever span, negative slope, `R² >= 0.10`, or physiological intensity bounds fail.
  4. *Unified Three-Tier Confidence Classification (`REQ-PER-036.4`)*: Threshold quality SHALL classify into `HIGH` ($R^2 \ge 0.70$, artifact $\le 3.0\%$, $N_{\text{eff}} \ge 10$ or $\ge 5$ steps), `MEDIUM` ($R^2 \ge 0.55$, artifact $\le 5.0\%$, $N_{\text{eff}} \ge 8$ or $\ge 4$ steps), or `LOW` / `INSUFFICIENT_SPAN` (informational only, blocked from zone updates).
  5. *`HrvThresholdSummaryCard` Presentation (`REQ-PER-036.5`, refined `ATT-10311`)*: `HrvThresholdSummaryCard` SHALL share hoisted `selectedMode` via `SingleChoiceSegmentedButtonRow` under `WorkoutDetailSectionType.HRV`, displaying modality-appropriate threshold titles, protocol badges, non-colliding `FlowRow` confidence/stats rows ($R^2$, $N_{\text{eff}}$, artifact %), and localized diagnostic explanations.
  6. *9-Locale Parity & Non-HRV Omission (`REQ-PER-036.6`)*: All threshold summary labels and diagnostics SHALL maintain 100% 9-locale parity and omit cleanly on workouts without valid HRV telemetry.

---

### REQ-PER-037: HRV Threshold Training Zone Comparison, Multi-Session Consensus Gating & Anchor-Based Power/HR Zone Updates [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PER-045`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `HrvZoneComparisonMath.kt`, `HrvThresholdSummaryCard.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapAftermathViewModel.kt`, `ZoneCalculationMath.kt`, `SettingsDataStore.kt`, `strings_hrv.xml`
- **Rationale**: Compares estimated $HRVT_1$/$HRVT_2$ against configured Power and Heart Rate zones and supports gated, user-confirmed zone recalibration from guided high-confidence tests or 30-day multi-session consensus (`ATT-3555`, `ATT-7310`, `ATT-10311`, `ATT-10229`).
- **Description**:
  1. *Power Zone Delta & Coggan Anchor Comparison (`REQ-PER-037.1`, refined `ATT-10229`)*: `HrvZoneComparisonMath` SHALL compare estimated $P_{\text{HRVT1,ss}}$ against Coggan `z2Max` (`round(0.75 * ftp)`) and $P_{\text{HRVT2,ss}}$ against configured `FTP`, omitting deltas whenever configured `FTP` lies outside `[50, 600]` W or a threshold is unavailable.
  2. *Heart Rate Comparison & Non-Overwrite Safeguard (`REQ-PER-037.2`, refined `ATT-7310`, `ATT-10311`)*: `HrvZoneComparisonMath` SHALL compare $\text{HR}_{\text{HRVT1}}$ against `z2Max` and $\text{HR}_{\text{HRVT2}}$ against `z4Max` alongside `% HRmax` with an explanatory 9-locale HR-anchor tooltip, prohibiting any silent or automatic overwrite of configured Heart Rate zones or $HR_{\max}$ without explicit athlete confirmation.
  3. *Multi-Session Consensus & Guided Test Power Gate (`REQ-PER-037.3`, refined `ATT-10229`)*: `HrvZoneComparisonMath.evaluateConsensusGate()` SHALL unlock Power Zone updates strictly for a `HIGH`-confidence guided step/ramp test or `M >= 3` deduplicated qualifying sessions (deduplicated by `workoutId`, or timestamp fallback when `workoutId <= 0`) within 30 days of the current workout's authentic start timestamp whose $HRVT_2$ powers agree within `<= 10 W` (proposing their median as FTP), locking single unverified or divergent sessions.
  4. *Zone Comparison UI in `HrvThresholdSummaryCard` (`REQ-PER-037.4`, refined `ATT-10311`)*: `HrvThresholdSummaryCard` SHALL display modality-aware Zone Comparison chips, consensus lock status, and the Power Zone update button (disabled with inline diagnostic explanation when locked) whenever non-`PACE` zones apply.
  5. *User-Confirmed Power Zone Update Flow (`REQ-PER-037.5`)*: Tapping unlocked **"Update Power Zones"** SHALL open a confirmation dialog showing target FTP, protocol provenance (plus ramp slope/MRT note), and an MLSS cautionary note, persisting updated FTP and Coggan zones to `SettingsDataStore` strictly upon confirmation.
  6. *Mader-Heck Calibration Link & 9-Locale Parity (`REQ-PER-037.6`)*: `HrvThresholdSummaryCard` SHALL support forwarding validated $(P_{\text{HRVT1}}, P_{\text{HRVT2}})$ pairs via `onCalibrateMader` to Zone Settings (`PhysiologicalThresholdsCard` / `ZoneSettingsScreen`) while maintaining 100% 9-locale parity across all comparison/dialog strings.
  7. *Anchor-Based Heart Rate Zone Recalibration & Consensus Gate (`REQ-PER-037.7`, `ATT-7310`, refined `ATT-10229`)*: `ZoneCalculationMath.calculateThresholdAnchoredHeartRateZones()` and `evaluateHrConsensusGate()` SHALL compute strictly monotonic HR zones anchored to `z2Max = hrvt1`, `z4Max = hrvt2`, midpoint `z3Max`, and resting-scaled `z1Max`, unlocking **"Update HR Zones"** strictly on a valid `HIGH`-confidence guided test (`HRVT2 >= HRVT1 + 5 bpm`) or `M >= 3` deduplicated sessions (by `workoutId`, or timestamp fallback when `workoutId <= 0`) within 30 days of the current workout's authentic start timestamp agreeing within `<= 6 bpm` on both thresholds and persisting `HRVT_ANCHORS` via modal confirmation only.

---

### REQ-PER-038: Model DFA a1 Autonomic Durability, Two-Tier Duration Regimes, Drift & Iso-Intensity Pace/Power Bins [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-PER-046`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `HrvDurabilityCalculator.kt`, `ExtremaType.java`, `HrvPostWorkoutRecomputer.kt`, `WorkoutData.kt`, `WorkoutDataMapper.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `HrvDurabilityCard.kt`, `WorkoutDetailTabbedContent.kt`, `strings_hrv.xml`
- **Rationale**: Quantifies autonomic fatigue drift ($\Delta\alpha_{1,\%}$) across both `>= 70 min` and `40–70 min` endurance sessions from pre-simplification time-domain telemetry with matched intensity normalization and zero DB migration (`ATT-4970`, `ATT-10309`, `ATT-10351`).
- **Description**:
  1. *Two-Tier Duration Regimes & Pre-Simplification Telemetry (`REQ-PER-038.1`, refined `ATT-10309`, `ATT-10351`)*: `HrvDurabilityCalculator` and `WorkoutRepository.loadWorkoutDetailTelemetry()` SHALL evaluate full-resolution pre-simplification artifact-clean (`<= 5.0%`) telemetry across `LONG_ENDURANCE` (`>= 4200 s`, `15–45m` vs `> 60m`, `>= 600 s` matched), `MEDIUM_ENDURANCE` (`2400..4199 s`, `10–25m` vs final `15m`, `>= 300 s` matched), or `INSUFFICIENT_DURATION` (`< 2400 s`), exposing regime window metadata alongside uniformly time-sampled `hrvTelemetryPath` (`<= 800` pts).
  2. *Iso-Intensity Matched Power & Pace Binning (`REQ-PER-038.2`, refined `ATT-10351`)*: `HrvDurabilityCalculator` SHALL compute the `dt`-weighted median reference power or speed during the fresh baseline, retain baseline and late samples strictly within `[0.90 * I_ref, 1.10 * I_ref]`, and average efficiency-normalized $\alpha_{1,\text{norm}} = \alpha_1 \cdot (I / I_{\text{ref}})$ using `dt` weights.
  3. *Durability Drift, `dt` Pause-Gap Capping & Classification (`REQ-PER-038.3`, refined `ATT-10309`, `ATT-10351`)*: `HrvDurabilityCalculator` SHALL integrate chronological per-sample elapsed `dt` capped at `MAX_SAMPLE_DT_SEC = 30 s` prior to filtering, return `INSUFFICIENT_MATCHED_DATA` (`null` drift) when either window lacks its regime minimum seconds, compute $\Delta\alpha_{1,\%}$, and classify decline severity as `Stable` (`< 10%`), `Moderate Drift` (`10–20%`), or `High Drift` (`> 20%`).
  4. *15-Minute Slice Trajectory Analysis (`REQ-PER-038.4`)*: `HrvDurabilityCalculator` SHALL compute `dt`-weighted mean normalized $\alpha_1$ across consecutive 15-minute workout slices where matched samples exist.
  5. *Zero-Migration Extrema Persistence (`REQ-PER-038.5`)*: `ExtremaType`, `HrvPostWorkoutRecomputer`, `WorkoutData`, and `WorkoutDataMapper` SHALL persist and hydrate `DFA_A1_FRESH_BASELINE`, `DFA_A1_LATE_MEAN`, and `DFA_A1_DRIFT_PCT` via `TABLE_EXTREMA_VALUES` with zero SQLite schema version bump.
  6. *`HrvDurabilityCard` Presentation, Unit-Aware Pace & 9-Locale Parity (`REQ-PER-038.6`, refined `ATT-10309`, `ATT-10351`)*: `HrvDurabilityCard` SHALL render precomputed durability metrics under `WorkoutDetailSectionType.HRV` with dynamic regime window headers, severity badge, unit-aware `PaceFormatter` running reference intensity (`W` for power, omitting `< 40 min`/non-HRV/unmatched sessions cleanly), and 100% 9-locale parity across Light, Dark, and AMOLED themes.
- **Invariants**: `>= 70 min` windows unchanged; zero SQLite schema migrations; `refInt > 0 && isFinite()` pace formatting guard; 9-locale parity preserved.

---

### REQ-HRV-044: DFA alpha 1 Zone-Colored Graph, Dynamic Thresholds & Scatter Parity (`ATT-8710`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Workout Details DFA $\alpha_1$ 3-zone graph coloring, margin coordination, threshold filtering, and scatter parity (refining `REQ-PER-035.1` and `REQ-PER-035.3`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-044`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TelemetryZoneMath.kt`, `TelemetryMetricGraph.kt`, `TelemetryMetricUtils.kt`, `HrvAlpha1ScatterChart.kt`
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Brings 3-zone visual bands, vertical gradient stroke/fill/cursor coloring, disjoint `52.dp` end-margin rendering, and dynamic `T1`/`T2` threshold parity to `TelemetryMetricGraph(HRV_DFA_A1)` and `HrvAlpha1ScatterChart` (`ATT-8710`).
- **Description**:
  1. *Inverted 3-Zone DFA $\alpha_1$ Bands & Gradient Coloring (`REQ-HRV-044.1`, aligned `REQ-HRV-046`)*: `TelemetryZoneMath` and `TelemetryMetricGraph` SHALL partition `[dataMin, dataMax]` into Anaerob (`Zone4` top), Schwelle (`Zone3` middle, preserving `α1 == T1 -> Zone3`), and Aerob (`Zone2` bottom) bands, rendering background zone bands, vertical gradient curve/fill with `> 5.0%` gap breaks, cursor dots, and histogram bin coloring.
  2. *Right-Margin `52.dp` Layout Coordination (`REQ-HRV-044.2`)*: In portrait `TelemetryMetricGraph`, right-margin zone labels SHALL render strictly when `zoneDistribution == null && nonZonedHistogram.isEmpty()` so axis labels and histogram bars never collide inside `endPadding = 52.dp`.
  3. *Dynamic `T1`/`T2` Propagation & Scatter Parity (`REQ-HRV-044.3`)*: `TelemetryMetricGraph`, `TelemetryZoneMath`, and `HrvAlpha1ScatterChart` SHALL propagate configured `dfaA1ThresholdT1`/`T2` into graph bands, gradients, cursor dots, and scatter dot colors via `HrvZoneIndicator.calculateZoneColor()`.
  4. *Threshold Dash Range Filtering (`REQ-HRV-044.4`)*: `TelemetryZoneMath.calculateHrvDfaA1ThresholdDashes()` SHALL include `T1`/`T2` strictly within `(dataMin, dataMax)` so out-of-range thresholds (`1.50f > 1.4`) never render off-axis dashes.
  5. *Sibling Metric & Polarity Invariance (`REQ-HRV-044.5`)*: Existing solid curves (`HEART_RATE`, `POWER`), `Rule 64` margins (`50.dp`/`52.dp`), and `α1 == T1 -> Zone3` boundary polarity SHALL remain unchanged without adding new UI strings.

---

### REQ-HRV-046: Inverted Y-Axis Orientation for Workout Details DFA alpha 1 Graph (`ATT-8953`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Inverted Y-axis mapping (`0.20` Anaerob top -> `1.40` Aerob bottom) for `TelemetryMetricGraph` (`HRV_DFA_A1`) and aligned marginal histograms (refining `REQ-HRV-044.1` and `REQ-PER-035.3`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-046`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TelemetryZoneMath.kt`, `TelemetryMetricGraph.kt`
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Maps higher anaerobic effort (lower $\alpha_1$) upward like Heart Rate, Power, and inverted Pace across stacked telemetry graphs (`ATT-8953`).
- **Description**:
  1. *Shared Inverted Y-Axis Mapping (`REQ-HRV-046.1`)*: `TelemetryZoneMath` SHALL provide shared helpers (`isInvertedTelemetryYAxis` for `PACE`/`HRV_DFA_A1` and `mapTelemetryValueToY`) mapping `dataMin` (`0.20` Anaerob) to top and `dataMax` (`1.40` Aerob) to bottom across graph and marginal histogram canvases.
  2. *Inverted Vertical Gradient Stops (`REQ-HRV-046.2`)*: `TelemetryZoneMath.buildHrvDfaA1VerticalGradientStops()` SHALL emit monotonically non-decreasing gradient stops from `0f` (`dataMin`, `Zone4` top) to `1f` (`dataMax`, `Zone2` bottom), safely handling exact bounds, `T1 == T2`, and out-of-range thresholds.
  3. *Inverted Labels, Bands, Fill & Scatter Invariance (`REQ-HRV-046.3`)*: `TelemetryMetricGraph(HRV_DFA_A1)` SHALL render `0.20` at the top Y-axis tick and `1.40` at the bottom tick aligned 1:1 across bands, gradient curve/fill, threshold dashes, cursor dots, and marginal histograms while keeping `HrvAlpha1ScatterChart` in standard Cartesian orientation (`REQ-PER-035.4`).
  4. *Sibling Metric & Visual Asset Integrity (`REQ-HRV-046.4`)*: Inversion SHALL leave `HEART_RATE`, `POWER`, `PACE`, `SLOPE`, and `HRV_RMSSD` untouched alongside private Compose previews and Light/Dark verification captures (`ATT-8953_dfa_a1_inverted_yaxis.png`).

---

### REQ-HRV-047: Dynamic Outlier-Resilient Y-Axis Scaling for Workout Details rMSSD Graph (`ATT-9171`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Dynamic, outlier-resilient Y-axis bounds and clean axis labels for `TelemetryMetricGraph` (`HRV_RMSSD`) and aligned marginal histograms (refining `REQ-PER-035.1`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-047`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TelemetryZoneMath.kt`, `TelemetryMetricGraph.kt`
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Replaces the hardcoded `100.0 ms` floor that squashed low exercise `rMSSD` traces (`2–15 ms`) along zero (`ATT-9171`).
- **Description**:
  1. *Dynamic Outlier-Resilient Y-Axis Bounds (`REQ-HRV-047.1`)*: `TelemetryZoneMath.calculateHrvRmssdYAxisBounds()` SHALL return `0.0 to 5.0` on empty inputs, gate isolated warmup/artifact spikes using P95 ratio gating (`N >= 5`), compute `(base * 1.15).coerceAtLeast(5.0)` overflow-safely, and round upward cleanly (`1/2/5/10/20` nice steps) without clipping genuine recordings.
  2. *Artifact Exclusion, Memoization Keys & Clean Axis Labels (`REQ-HRV-047.2`)*: `TelemetryMetricGraph` SHALL exclude `> 5.0%` primary artifact samples when computing dynamic `HRV_RMSSD` bounds, key bound memoization on active points/values, and format Y-axis min/max labels via `formatHrvRmssdAxisLabel` (suppressing `-0.0` and `.0` on exact integers).
  3. *Rescaled Curve, Multi-Bin Histograms & Metric Isolation (`REQ-HRV-047.3`)*: Both portrait and landscape `HRV_RMSSD` curves and marginal histograms SHALL plot against the dynamic `(0.0, dataMax)` domain without affecting any sibling metric scaling.
  4. *Verification Hygiene (`REQ-HRV-047.4`)*: Dynamic rMSSD scaling SHALL introduce zero new UI strings while keeping Light/Dark verification snapshots isolated (`ATT-9171_rmssd_dynamic_yaxis.png`).

---

### REQ-HRV-048: Beat-Level Artifact Flag Persistence in WorkoutRr.db & Live vs Post-Workout HRV Stream Reconciliation (`ATT-9160`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Post-workout persistence of Lipponen & Tarvainen beat-level `artifact_flag`/`gap_beats` into `WorkoutRr.db`, 180s causal trailing quartile filter context in `HRVMetricsDevice`, and unified artifact gate threshold plumbing in `HrvPostWorkoutRecomputer` (refining `REQ-PER-034.3`, `REQ-TRK-060.2`/`.4`/`.5`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-048`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RrArtifactFilter.kt`, `WorkoutRrDatabaseManager.kt`, `WorkoutRrRepository.kt`, `HrvPostWorkoutRecomputer.kt`, `HRVMetricsDevice.kt`
- **Localization Parity**: `N/A - no UI strings`
- **Rationale**: Persists Mode B `artifact_flag`/`gap_beats` back into `WorkoutRr.db`, aligns live vs post-workout 91-beat filter context (`180 s`), and wires configurable artifact gate thresholds cleanly (`ATT-9160`).
- **Description**:
  1. *1:1 Per-Input-Beat Artifact & Gap Metadata (`REQ-HRV-048.1`)*: `RrArtifactFilter.FilterResult` SHALL emit 1:1 `inputArtifactFlags` and `inputGapBeats` aligned with input beats (preserving gap counts on `ARTIFACT_GAP`, computing freshly for split/missed beats, zeroing normal/unsplit beats for idempotent backfill resets, and precomputing deviations once in $O(N)$).
  2. *Idempotent Delta-Batched `WorkoutRr.db` Write-Back (`REQ-HRV-048.2`)*: `WorkoutRrRepository` and `HrvPostWorkoutRecomputer` SHALL update strictly changed `(artifact_flag, gap_beats)` rows transactionally by `(workout_id, beat_index)` (`DB_VERSION = 2` unchanged) yielding zero writes on idempotent re-runs.
  3. *`180s` Filter Context & `120s` Active Window Scope (`REQ-HRV-048.3`)*: `HRVMetricsDevice` SHALL retain a `180_000L` ms beat context buffer for 91-beat quartile stability while draining all 3 metrics and resetting signal quality to `INSUFFICIENT_DATA` on a `120 s` beat stall and evaluating `HRV_ARTIFACT_RATE`, `HRV_DFA_A1`, and `HrvSignalQualityAnalyzer` strictly on `[now - 120_000L, now]`.
  4. *Unified Artifact Gate Threshold Plumbing (`REQ-HRV-048.4`)*: `HrvPostWorkoutRecomputer` SHALL resolve optional `artifactGateThresholdPercent` against `TuningPreferencesDataStore.hrvArtifactGateThresholdPercent` clamped to `[3.0, 5.0]` (`5.0` fallback) while leaving `DfaCalculator`, `TrackerService.java`, and `MIN_RMSSD_PAIRS = 3` unchanged.

---

### REQ-HRV-050: Per-Device HRV Source Selection, Parallel Live Calculation & Rolling SDNN (`ATT-8990`) [Verified]
- **System Requirement(s)**: Derived (SW-only) — Per-device HRV source mapping (`DeviceType.HRM`), `MySensorManager` best-sensor `HRV_PRIORITY`, lazy per-device live HRV calculation (`HRV_DFA_A1`, `HRV_RMSSD`, `HRV_ARTIFACT_RATE`, rolling `HRV_SDNN`), and isolated cockpit telemetry lookup (refining `SYSREQ-TRK-012`, `REQ-TRK-060.1`/`.5`, `REQ-TRK-061`, and `REQ-HRV-048.3`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-050`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `DeviceType.java`, `MySensorManager.java`, `HrvRollingEngine.kt`, `HrvTelemetryProvider.kt`, `PerDeviceHrvController.kt`, `HRVMetricsDevice.kt`, `BTLEHeartRateDevice.java`, `ANTHeartRateDevice.java`, `PolarOnlineStreamingBridge.kt`, `SensorFieldState.kt`, `TrackingViewModel.kt`, `SensorFieldView.kt`, `EditSensorFieldDialog.kt`, `HrvRampTestViewModel.kt`
- **Localization Parity**: `N/A - no new UI strings`
- **Rationale**: Allows side-by-side per-sensor HRV tiles (e.g., Polar H10 vs Verity Sense) plus live rolling `HRV_SDNN` without altering `"Bester Sensor"` arbitration or inflating protected Java monoliths (`ATT-8990`).
- **Description**:
  1. *`DeviceType.HRM` Source Mapping & Best-Sensor Arbitration (`REQ-HRV-050.1`)*: `DeviceType` and `MySensorManager` (`HRV_PRIORITY = { HRV_METRICS, HRM }`) SHALL expose all paired HR sensors for `HRV_RMSSD`, `HRV_DFA_A1`, `HRV_ARTIFACT_RATE`, and `HRV_SDNN` source selection while keeping `"Bester Sensor"` (`deviceName == null`), `getBestSensorData()`, and workout recording strictly bound to `ECG > ANT+ > PPG` arbitrated `HRVMetricsDevice`.
  2. *Shared `HrvRollingEngine`, Rolling `HRV_SDNN` & `HrvTelemetryProvider` (`REQ-HRV-050.2`)*: `HrvRollingEngine` SHALL encapsulate the shared 180s-context causal evaluator plus unbiased sample `HRV_SDNN` over `[120 s]` valid NN intervals (`>= 10` valid beats and within the `[3.0, 5.0]%` artifact gate), exposed uniformly by `HRVMetricsDevice` and `PerDeviceHrvController` via `HrvTelemetryProvider` / `HrvDeviceLookup`.
  3. *Lazy Per-Device HRV Registration & Clean Teardown (`REQ-HRV-050.3`)*: `PerDeviceHrvController` (`BTLEHeartRateDevice`, `ANTHeartRateDevice`, `PolarOnlineStreamingBridge`) SHALL allocate zero HRV sensors/timers before first beat (`Rule 52`), batch-register all 4 HRV sensors on first beat, clear all 4 sensor values to `null` before deactivation on disconnect/reset/shutdown (`Rule 51`), and cancel scheduled evaluations thread-safely without leaks.
  4. *Per-Device Cockpit Isolation, `HRV_SDNN` Disclaimer & Ramp-Test Guard (`REQ-HRV-050.4`)*: `TrackingViewModel`, `SensorFieldView`, `EditSensorFieldDialog`, and `HrvRampTestViewModel` SHALL resolve artifact gating and `HrvSignalQualityStatus` per `sourceDeviceName` (isolating concurrent sensors), include `HRV_SDNN` under the HRV medical disclaimer, and ignore non-arbitrated device-specific emissions during Ramp Tests.

---

### REQ-HRV-051: Polar Verity Sense Optical PPI Streaming & Workout DFA alpha 1 Isolation (`ATT-9176`, refined `ATT-10903`) [Verified]
- **System Requirement(s)**: `SYSREQ-TRK-012` (Live HRV / RR-Interval Streaming & DFA Alpha-1 Threshold Estimation — Polar BLE SDK PMD optical PPI acquisition on `SYS-EL-02` and strict isolation of optical PPI from workout `DFA alpha-1`)
- **Target Release**: `V5.0.0`
- **Tests**: `TST-HRV-051`, `TST-SET-155`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarPpiStreamProcessor.kt`, `PolarOnlineStreamingBridge.kt`, `HrvRollingEngine.kt`, `TrackerService.java`
- **Localization Parity**: `N/A - no new UI strings`
- **Rationale**: Streams optical PPI intervals from Polar Verity Sense via Polar BLE SDK (`8.6.0`) for Morning HRV Check while shielding exercise `DFA alpha-1` thresholds and `WorkoutRr.db` from PPG damping/motion artifacts (`ATT-9176`).
- **Description**:
  1. *Pure-JVM Optical PPI Processing & Artifact Gating (`REQ-HRV-051.1`)*: `PolarPpiStreamProcessor` SHALL drop `ppi <= 0` samples, preserve monotonic timestamps while stamping hardware blocker or missing-skin-contact samples as `ARTIFACT_GAP` (`isOpticalPpi = true`), and emit clean beats only to `mRrIntervalSensor`, resetting state cleanly on unregister and accumulator resets (`Rule 51`).
  2. *Decoupled Verity Sense PPI Lifecycle (`REQ-HRV-051.2`)*: `PolarOnlineStreamingBridge` SHALL launch optical PPI collection exclusively for Verity Sense when `polarPpiEnabled` is `true` across all readiness hooks (independently of `polarLiveImuEnabled` and ACC/GYRO streams, guarded against duplicate concurrent launches and cancelled on disconnect/BT-off/shutdown) without ever probing PPI on Polar H10.
  3. *Live Workout `DFA alpha-1` Non-Sticky Isolation (`REQ-HRV-051.3`)*: `HrvRollingEngine` SHALL suppress live `HRV_DFA_A1` to `null` and evaluate `HrvSignalQualityAnalyzer` in optical mode whenever active `120 s` window beats contain `isOpticalPpi == true`, automatically resuming `HRV_DFA_A1` once pure ECG beats fill the window.
  4. *`WorkoutRr.db` & Post-Workout Optical Exclusion (`REQ-HRV-051.4`)*: `TrackerService.mRrBeatListener` SHALL ignore optical PPI beats (`!event.isOpticalPpi()`) so optical beats never persist to `WorkoutRr.db` or trigger `HrvPostWorkoutRecomputer` exercise `DFA alpha-1` curves.

---

## 7. My Sporting Journey (Trophy Vault, Insights & Custom Canvas Visualizations)
*Full-screen Material 3 retrospective hub, route cluster & athlete archetype engine, multi-tier achievements, Athlete Passport PNG export, cross-DB insights + logarithmic Home-Turf Polar Radar, and Canvas Circadian/Rhythm/Alpine charts.*

### REQ-SPT-001: The Trophy Vault & Sporting Journey Entry & Architecture [Verified]
- **Tests**: `TST-SPT-005`, `TST-SPT-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `SportingJourneyScreen.kt`, `SportingJourneyViewModel.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `TrackingTabsScreen.kt`
- **Rationale**: Hosts *My Sporting Journey* as a dedicated Material 3 full-screen destination from `TrackingTabsScreen` without modal bottom-sheet chrome or duplicate banners on `SupporterScreen` (`ATT-7022`, `ATT-7321`, `ATT-9808`).
- **Description**:
  - **REQ-SPT-001.1** (*Full-Screen Route & Primary Navigation Entry*): `SportingJourneyScreen` (`NavRoutes.SPORTING_JOURNEY`) SHALL render as a full-screen Material 3 `Scaffold` (Back, Supporter Tier emblem, localized title, Share action, and `navigationBarsPadding()`) launched from `TrackingTabsScreen` via `LocalOpenSportingJourney`, supporting direct drill-down into `NavRoutes.workouts(pushed = true, workoutId = id)` while keeping `SupporterScreen` free of duplicate vault cards (`REQ-SET-086.7`).

---

### REQ-SPT-002: Retrospective Filtering, Cluster Aggregation & Lifetime Engine [Verified]
- **Tests**: `TST-SPT-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Target**: `SportingJourneyRepository.kt`, `SportingJourneyModels.kt`, `SportingJourneyCalculator.kt`, `SportingJourneyViewModel.kt`, `SportingJourneyComponents.kt`
- **Implementation**: `SportingJourneyRepository.kt`, `SportingJourneyModels.kt`, `SportingJourneyCalculator.kt`, `SportingJourneyViewModel.kt`, `SportingJourneyComponents.kt`
- **Rationale**: Provides exact sport-faithful cluster aggregation, multi-year filter range, global inception tracking, and deterministic Athlete Archetype classification across All-Time and Annual horizons (`ATT-7022`, `ATT-7321`, `ATT-9835`).
- **Description**:
  1. *Recurring Route Cluster Classification (`REQ-SPT-002.1`)*: `SportingJourneyRepository` SHALL classify clusters with `>= 3` visits inside the active query scope as recurring ritual routes (`ritualWorkoutsCount`, exposing exact `favoriteRoutesCount`/`recurringRoutesCount`) and classify all remaining sessions as explorer workouts (`explorerWorkoutsCount`).
  2. *Inclusive Multi-Sport Aggregation (`REQ-SPT-002.2`)*: Under `SportingSportFilter.ALL`, `SportingJourneyRepository` SHALL aggregate all finished workouts (`FINISHED = 1`) across all recorded sports rather than restricting to Bike and Run.
  3. *Cycling-Scoped Cadence Metrics (`REQ-SPT-002.3`)*: `SportingJourneyRepository` SHALL suppress pedal revolutions and cadence ride counts to zero under `RUNNING` and aggregate them strictly from `BIKE` sessions under `ALL`.
  4. *Unbounded Historical Year Strip (`REQ-SPT-002.4`)*: `SportingJourneyRepository` and `SportingJourneyFilters` SHALL expose every distinct calendar year (`availableYears`) present in recorded workout history without truncation.
  5. *Global Lifetime History & Immediate Cancellation (`REQ-SPT-002.5`)*: `SportingJourneyRepository` and `SportingJourneyViewModel` SHALL evaluate global inception date (`MIN(timeStart)`) across all finished sessions regardless of selected year while keying queries on `(horizon, sportFilter)` and cancelling superseded requests.
  6. *Deterministic Athlete Archetype Engine (`REQ-SPT-002.6`, `ATT-9835`)*: `SportingJourneyCalculator.deriveAthleteArchetype()` SHALL deterministically classify an athlete's filtered telemetry ratios into one of 5 mutually exclusive archetypes (`DAWN_CLIMBER`, `WATT_ENGINE`, `ALL_WEATHER_EXPLORER`, `RITUAL_CENTURION`, `ENDURANCE_VOYAGER`, or `null` on `0` workouts).

---

### REQ-SPT-003: Hidden Gems, Signature Milestones & Achievement Room Telemetry [Verified]
- **Tests**: `TST-SPT-005`, `TST-SPT-008`, `TST-SPT-011`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SportingJourneyModels.kt`, `SportingJourneyCalculator.kt`, `SportingJourneyTierCatalog.kt`, `SportingJourneyWorldBadgeBuilder.kt`, `SportingJourneyRepository.kt`, `SportingJourneyBadgeCatalog.kt`, `SportingJourneyBadgeQueries.kt`, `SportingJourneyComponents.kt`, `SportingJourneyTrophyGallery.kt`
- **Rationale**: Evaluates biological/mechanical Hidden Gems, standout milestones, and sport-adaptive multi-tier trophies with localized remaining-delta progress from local SQLite telemetry (`ATT-7022`, `ATT-7321`, `ATT-9841`, `ATT-10017`).
- **Description**:
  1. *Normalized Progress & Remaining-Delta Labels (`REQ-SPT-003.1`, `ATT-9841`)*: `SportingJourneyBadgeCatalog` SHALL produce strongly typed `SportingAchievement` items carrying `SportingBadgeType`, clamped `progressFraction` (`0f..1f`), and unit/locale-formatted `progressLabel`.
  2. *Sport-Adaptive Trophy Filtering (`REQ-SPT-003.2`, `ATT-9841`)*: `SportingJourneyBadgeCatalog` SHALL exclude cycling-only trophies (*Century Rider*, *Million Cranks*, *Human Power Plant*) under `RUNNING` (or for Bike-free athletes) while keeping *Century Rider* strictly scoped to `BIKE` distance.
  3. *Races & Epics Trophies with Workout Drill-Down (`REQ-SPT-003.3`, `ATT-9841`)*: `SportingJourneyBadgeQueries` and `SportingJourneyBadgeCatalog` SHALL evaluate *Race Competitor*, *Podium / Top 10%*, and *Epic Adventurer* (`EPIC = 1`) with linked `workoutId` navigation and omit unlocked suffixes on locked trophies.
  4. *Progressive Multi-Tier Cumulative Trophies Without Card Sprawl (`REQ-SPT-003.4`, `ATT-10017`)*: Keeping strictly 1 card per badge category (`14` categories), `SportingJourneyTierCatalog` SHALL progress all 11 cumulative trophies across ascending veteran tiers while exposing highest unlocked tier, `nextTierTitle`, `nextTierProgressFraction`/`Label`, and `isMaxTier`.

---

### REQ-SPT-004: Athlete Passport Card & Native Social Sharing [Verified]
- **Tests**: `TST-SPT-006`, `TST-SPT-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SportingJourneyShareHelper.kt`, `SportingJourneyComponents.kt`, `SportingJourneyShareSheet.kt`
- **Rationale**: Lets athletes share retrospective Athlete Passport summaries natively without third-party analytics (`ATT-7022`, `ATT-7323`, `ATT-9842`).
- **Description**: `SportingJourneyShareHelper` SHALL format and dispatch Athlete Passport summaries via `Intent.ACTION_SEND`, supporting explicit `text/plain` sharing (*"Share as Text"*) and automatic `text/plain` fallback if PNG image export encounters an I/O failure.

---

### REQ-SPT-005: SportingJourney UI & UX Redesign, M3 Hierarchy, Grid Layout & Locale Formatting [Verified]
- **Tests**: `TST-SPT-006`, `TST-SPT-008`, `TST-SPT-011`, `TST-SPT-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Target**: `SportingJourneyScreen.kt`, `SportingJourneyHeroSection.kt`, `SportingJourneyComponents.kt`, `SportingJourneyTrophyGallery.kt`, `SportingJourneyBadgeCatalog.kt`, `SportingJourneyRepository.kt`, `SportingJourneyShareHelper.kt`, `Color.kt`, `strings_sporting_journey.xml`
- **Implementation**: `SportingJourneyScreen.kt`, `SportingJourneyHeroSection.kt`, `SportingJourneyComponents.kt`, `SportingJourneyTrophyGallery.kt`, `SportingJourneyBadgeCatalog.kt`, `SportingJourneyRepository.kt`, `SportingJourneyShareHelper.kt`, `Color.kt`, `strings_sporting_journey.xml`
- **Rationale**: Presents an authentic Material 3 Blue hierarchy across Light/Dark/AMOLED with compact filters, weighted 2-column Trophy Gallery grid, Canvas tier rings, and 9-locale Imperial parity (`ATT-7323`, `ATT-9835`, `ATT-9841`, `ATT-10017`, `ATT-10076`, `ATT-10190`).
- **Description**:
  1. *Authentic aTrainingTracker Terminology & De-Jargonization (`REQ-SPT-005.1`, refined by `ATT-10076`)*: `strings_sporting_journey.xml` across all 9 locales SHALL eliminate competitor/technical jargon (`"Local Legend"`, `"Year in Sport"`, `"Sportjahr"`, `"Wrapped"`, `"Strava"`, `"Garmin"`, `"SQLite"`) in favor of authentic aTrainingTracker copy (`"Route Master"`, `"%1$d Training Review"`, `"Offline Sensor Insights"`, `"Dark"`/`"Light"`).
  2. *Zero Decorative Emojis & Exhaustive Typed Vector Icons (`REQ-SPT-005.2`, refined by `ATT-9841`)*: `SportingJourneyTrophyGallery` and `strings_sporting_journey.xml` SHALL omit inline decorative Unicode emojis and map all 14 `SportingBadgeType` categories exhaustively to Material 3 vector icons.
  3. *Row Layout Weighting & Anti-Wrapping Stability (`REQ-SPT-005.3`)*: `SportingJourneyHeroSection`, `SportingJourneyComponents`, and `SportingJourneyTrophyGallery` SHALL apply weighted header sizing so titles and trailing chips/actions never clip or orphan-wrap.
  4. *Spacious 2-Column Trophy Gallery & Tier Progression (`REQ-SPT-005.4`, refined by `ATT-9841`, `ATT-10017`, `ATT-10190`)*: `AchievementRoomSection` SHALL render a balanced 2-column equal-height grid across `360.dp @ 1.3x` stress locales (`de`/`pl`), showing verified check badges, concise `Tier k` / `Max · Tier k` pills (without `/Y` denominators), Canvas tier/progress rings with accessibility range semantics, and workout drill-down rows when backed by `workoutId`.
  5. *Locale-Default & Imperial Unit Parity (`REQ-SPT-005.5`, extended by `ATT-9841`)*: All UI metrics, milestones, trophy captions, and shared summaries SHALL format numbers using `Locale.getDefault()` and honor `MyUnits.IMPERIAL` (`mi` and `ft`).
  6. *Compact Filters, aTrainingTracker Blue Palette & Conditional Gems (`REQ-SPT-005.6`, `ATT-9835`, `ATT-10017`, `ATT-10076`)*: `SportingJourneyFilters`, `HeroTotalsCard`, `AthleteArchetypeCard`, and `HiddenGemsSection` SHALL render single-row Year/Sport controls with aTrainingTracker Blue `TTColor` Light/Dark/AMOLED tokens, multi-lap Equator progress, and conditional omission of cadence/power gems when absent or filtered out.

---

### REQ-SPT-006: High-Resolution Shareable Athlete Passport PNG Graphic Card & FileProvider Dispatch [Verified]
- **Tests**: `TST-SPT-007`, `TST-SPT-011`, `TST-SPT-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Target**: `SportingJourneyCardRenderer.kt`, `SportingJourneyShareSheet.kt`, `SportingJourneyShareHelper.kt`, `SportingJourneyScreen.kt`, `SportingJourneyModels.kt`, `SportingJourneyRepository.kt`, `file_paths.xml`, `strings_sporting_journey.xml`
- **Implementation**: `SportingJourneyCardRenderer.kt`, `SportingJourneyShareSheet.kt`, `SportingJourneyShareHelper.kt`, `SportingJourneyScreen.kt`, `SportingJourneyModels.kt`, `SportingJourneyRepository.kt`, `file_paths.xml`, `strings_sporting_journey.xml`
- **Rationale**: Renders an offline `1080 x 1350` editorial Athlete Passport PNG card in Dark/Light themes with preview sheet and `FileProvider` sharing (`ATT-9842`, `ATT-10017`, `ATT-10076`).
- **Description**:
  1. *Deterministic Off-Screen `1080 x 1350` Passport PNG Renderer (`REQ-SPT-006.1`)*: `SportingJourneyCardRenderer` SHALL deterministically render a `1080 x 1350` `ARGB_8888` bitmap off the Main Thread in `DARK_OBSIDIAN` and `CLEAN_LIGHT` aTrainingTracker Blue themes displaying Supporter Tier, horizon/sport scope, Archetype, Hero Distance with multi-lap Equator bar, Elevation/Hours/Workouts/Trophies, compact rhythm/circadian accent, and offline watermark honoring Imperial units and `Locale.getDefault()`.
  2. *In-App Preview & Theme Switcher Sheet (`REQ-SPT-006.2`)*: Tapping Share in `SportingJourneyScreen` SHALL open `SportingJourneyShareSheet` with thumbnail preview, Dark/Light `SingleChoiceSegmentedButtonRow`, and full-width **"Share Image"** and **"Share as Text"** actions fit cleanly across `360.dp @ 1.3x`.
  3. *`FileProvider` Image Dispatch & Text Fallback (`REQ-SPT-006.3`)*: `SportingJourneyShareHelper` SHALL purge stale files in `cacheDir/shared_journey/`, write `athlete_passport.png` exposed via `file_paths.xml`, dispatch `Intent.ACTION_SEND` (`image/png`, URI grant, `ClipData`), and fall back cleanly to `text/plain` on I/O errors.
- **Invariants**: Rendering runs off the UI thread (`Dispatchers.Default`); zero SQLite migrations; 9-locale parity; zero inline emojis or hardcoded hex literals.

---

### REQ-SPT-007: Cross-Database Personal Insights, Races & Epics Spotlight, Geographic Footprint & Photo Memories [Verified]
- **Tests**: `TST-SPT-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Target**: `SportingJourneyInsightModels.kt`, `SportingJourneyModels.kt`, `SportingJourneyCalculator.kt`, `SportingJourneyPolarRadarMath.kt`, `SportingJourneyInsightQueries.kt`, `SportingJourneySpatialQueries.kt`, `SportingJourneyRepository.kt`, `SportingJourneyRacesAndEpicsSection.kt`, `SportingJourneyInsightsSections.kt`, `SportingJourneyHomeTurfSection.kt`, `SportingJourneyPolarRadarCanvas.kt`, `SportingJourneyPolarRadarControls.kt`, `SportingJourneyPolarRadarSpectrum.kt`, `SportingJourneyPhotoStrip.kt`, `SportingJourneyComponents.kt`, `SportingJourneyScreen.kt`, `ATrainingTrackerApp.kt`, `WorkoutFilterCriteria.kt`, `ActiveFilterChipsRow.kt`, `RemovableFilterChip.kt`, `strings_sporting_journey.xml`
- **Implementation**: `SportingJourneyInsightModels.kt`, `SportingJourneyModels.kt`, `SportingJourneyCalculator.kt`, `SportingJourneyPolarRadarMath.kt`, `SportingJourneyInsightQueries.kt`, `SportingJourneySpatialQueries.kt`, `SportingJourneyRepository.kt`, `SportingJourneyRacesAndEpicsSection.kt`, `SportingJourneyInsightsSections.kt`, `SportingJourneyHomeTurfSection.kt`, `SportingJourneyPolarRadarCanvas.kt`, `SportingJourneyPolarRadarControls.kt`, `SportingJourneyPolarRadarSpectrum.kt`, `SportingJourneyPhotoStrip.kt`, `SportingJourneyComponents.kt`, `SportingJourneyScreen.kt`, `ATrainingTrackerApp.kt`, `WorkoutFilterCriteria.kt`, `ActiveFilterChipsRow.kt`, `RemovableFilterChip.kt`, `strings_sporting_journey.xml`
- **Rationale**: Surfaces races, epics, streaks, gear, categorized climbs, outdoor temperatures, RouteCluster-first logarithmic Home-Turf Polar Radar geography with clear unlinked-workout separation, and downsampled photo memories from existing local SQLite databases with zero migrations (`ATT-9840`, `ATT-10473`, `ATT-10558`, `ATT-10634`).
- **Description**:
  1. *Official Race PRs, Podiums & Epic Spotlight (`REQ-SPT-007.1`)*: `SportingJourneyInsightQueries` and `SportingJourneyRacesAndEpicsSection` SHALL surface official chip-time PRs (`5K`/`10K`/`Half Marathon`/`Marathon`), podium counts/placements, standout `EPIC = 1` workouts with drill-down, and navigation to `RacesAndEpicsScreen`.
  2. *Deterministic Consistency Streaks (`REQ-SPT-007.2`)*: `SportingJourneyCalculator.calculateConsistencyStreaks()` SHALL deterministically compute Longest Active ISO Week Streak, Longest Daily Streak, and current streak status across month, leap-year, and year boundaries.
  3. *Gear Companion & Commute Impact (`REQ-SPT-007.3`)*: `SportingJourneyInsightsSections` SHALL surface #1 equipment (including retired gear) stats plus `COMMUTE = 1` trip count, user-unit distance, and estimated avoided $\text{CO}_2$ (`160 g/km`).
  4. *Categorized Climbs & Outdoor Temperature Extremes (`REQ-SPT-007.4`)*: `SportingJourneyInsightsSections` SHALL aggregate categorized climbs (`HC`, `Cat 1–4`, excluding uncategorized) with hardest climb drill-down and `-30..55 °C` outdoor `MIN`/`MAX` temperature extremes formatted in `°C`/`°F`.
  5. *Home-Turf Polar Radar, Lieblingsstrecken Grouping & Explorer vs. Ritual Bar (`REQ-SPT-007.5`, `ATT-10473`, `ATT-10558`, `ATT-10634`)*: `SportingJourneySpatialQueries`, `SportingJourneyPolarRadarCanvas`, and `SportingJourneyPolarRadarControls` SHALL group valid non-Null-Island GPS workouts primarily by linked *Lieblingsstrecken* (`RouteClusters`, authoritative cluster name, solid radar bubbles, `Route` readout indicator, never merged with other routes or unlinked workouts) while clustering unlinked/orphaned workouts separately by distance-adaptive radii (hollow ring bubbles, `Unlinked` readout indicator, zero outlier drops), plotted on a 1:1 logarithmic Polar Compass relative to Home/median center (`N/E/S/W`, `HOME_TURF`..`WORLDWIDE` zones, interactive `Favorite Routes` / `Unlinked` source filter chips composing with *Heimrevier-Spektrum* zone chips, `◀`/`▶` stepper dispatching `1×` bubbles to workout details and `> 1×` bubbles to a `workoutIds`-filtered Workouts list with dismissible chip), alongside *Lieblingsorte*, *Lieblingsstrecke* (`NavRoutes.locations(clusterId)`), and Explorer vs. Ritual bar.
  6. *Photo Memories Strip & Strict Conditional Omission (`REQ-SPT-007.6`)*: `SportingJourneyPhotoStrip` SHALL render downsampled off-thread workout thumbnails (`workout_photos`) tapping through to Workout Details while omitting every absent insight section completely with zero placeholder cards.
- **Invariants**: `REQ-PRO-050.1` DB isolation in allowlisted `SportingJourneyRepository.kt`; zero SQLite migrations; 9-locale parity.

---

### REQ-SPT-008: Custom Canvas Data Visualizations for My Sporting Journey (Circadian Clock Dial, Rhythm Chart & Alpine Elevation Silhouette) [Verified]
- **Tests**: `TST-SPT-010`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Target**: `SportingJourneyChartModels.kt`, `SportingJourneyModels.kt`, `SportingJourneyCalculator.kt`, `SportingJourneyChartQueries.kt`, `SportingJourneyRepository.kt`, `SportingJourneyCircadianChart.kt`, `SportingJourneyRhythmChart.kt`, `SportingJourneyElevationChart.kt`, `SportingJourneyScreen.kt`, `strings_sporting_journey.xml`
- **Implementation**: `SportingJourneyChartModels.kt`, `SportingJourneyModels.kt`, `SportingJourneyCalculator.kt`, `SportingJourneyChartQueries.kt`, `SportingJourneyRepository.kt`, `SportingJourneyCircadianChart.kt`, `SportingJourneyRhythmChart.kt`, `SportingJourneyElevationChart.kt`, `SportingJourneyScreen.kt`, `strings_sporting_journey.xml`
- **Rationale**: Adds three bespoke offline Jetpack Compose `Canvas` visualizations powered by existing SQLite tables (`ATT-9839`).
- **Description**:
  1. *24-Hour Circadian Clock Dial (`REQ-SPT-008.1`)*: `SportingJourneyChartQueries.queryCircadianDistribution()` and `SportingJourneyCircadianChart` SHALL render a proportional 24-hour polar start-hour clock dial (`00`/`06`/`12`/`18`, peak window highlight, tap inspection) with Dawn/Day/Dusk/Night split bar, omitting cleanly on 0 workouts.
  2. *Context-Aware Training Rhythm Bar Chart (`REQ-SPT-008.2`)*: `SportingJourneyRhythmChart` SHALL render 12 monthly (`Year`) or chronological yearly (`AllTime`) `Rule 69` bars with `SingleChoiceSegmentedButtonRow` (`Distance`/`Hours`/`Workouts`), Unit/Locale formatting, and scroll-safe `ChartGestureDisambiguator` tap/scrub inspection.
  3. *Alpine Elevation Silhouette & Highest Summit Badge (`REQ-SPT-008.3`)*: `SportingJourneyElevationChart` SHALL scale cumulative elevation gain across world landmarks (`Mont Blanc` to `N× Everest`) with guaranteed vertical separation and clickable `MAX(ALTITUDE)` badge while omitting completely whenever cumulative ascent `<= 0`.
  4. *Theme, Localization & DB-Isolation Parity (`REQ-SPT-008.4`)*: All three Canvas charts SHALL render with Light/Dark/AMOLED `TTColor` tokens, 100% 9-locale parity (`360.dp @ 1.3x` safe), and repository-isolated SQLite queries (`REQ-PRO-050.1`).

---

### REQ-SPT-009: Non-Gamified Technical Sensor Telemetry & Longitudinal Physiology Evolution Insights [Verified]
- **Tests**: `TST-SPT-013`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Target**: `SportingJourneyTelemetryModels.kt`, `SportingJourneyTelemetryQueries.kt`, `SportingJourneyTelemetrySection.kt`, `SportingJourneyPhysiologySection.kt`, `SportingJourneyModels.kt`, `SportingJourneyRepository.kt`, `SportingJourneyScreen.kt`, `strings_sporting_journey.xml`
- **Implementation**: `SportingJourneyTelemetryModels.kt`, `SportingJourneyTelemetryQueries.kt`, `SportingJourneyTelemetrySection.kt`, `SportingJourneyPhysiologySection.kt`, `SportingJourneyModels.kt`, `SportingJourneyRepository.kt`, `SportingJourneyScreen.kt`, `strings_sporting_journey.xml`
- **Rationale**: Surfaces authentic offline sensor hardware mixes, per-channel recording fidelity, radar safety telemetry, and longitudinal HRV/Aerobic Efficiency trends without gamification (`ATT-10077`).
- **Description**:
  1. *Technical Sensor Telemetry Card (`REQ-SPT-009.1`)*: `SportingJourneyTelemetryQueries` and `SportingJourneyTelemetrySection` SHALL aggregate active `ANT+`/`BLE`/`ATT-Fused` sensor hardware mixes, average channels per session, multi-sensor fidelity, per-channel coverage (`HR`, `Power`, `Cadence`, `Barometer`, `Radar`), and conditional Radar traffic speed/count metrics strictly off the Main Thread for active horizon and sport filters.
  2. *Longitudinal Physiology Evolution Card (`REQ-SPT-009.2`)*: `SportingJourneyPhysiologySection` SHALL render artifact-filtered (`<= 5%`) Morning HRV `rMSSD`/RHR baselines and deltas, Aerobic Efficiency (`EF`, decoupling %), Cardio/Output tiles (Metric/Imperial + `Locale.getDefault()`), and a scroll-safe `Canvas` trend chart with outlier-resilient Y-bounds when `>= 2` chronological buckets exist.
  3. *Conditional Omission, Brand Identity & 9-Locale Parity (`REQ-SPT-009.3`)*: Both cards SHALL render in aTrainingTracker Blue `TTColor` tokens with zero emojis or competitor jargon, omit completely when backing records are absent, maintain 9-locale parity at `360.dp @ 1.3x`, and keep DB access confined to allowlisted `SportingJourneyRepository` (`REQ-PRO-050.1`).
- **Invariants**: `Dispatchers.IO` off-main-thread SQLite queries; `.use {}` cursor closure; zero schema migrations; `ChartGestureDisambiguator` scroll safety.

---

### REQ-SPT-010: Sporting Journey Bitmap Lifecycle, Atomic PNG Export, Localized Share Text & Cancellable SQLite Loading [Verified]
- **Tests**: `TST-SPT-014`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Target**: `SportingJourneyShareSheet.kt`, `SportingJourneyCardRenderer.kt`, `SportingJourneyPhotoStrip.kt`, `SportingJourneyScreen.kt`, `SportingJourneyShareHelper.kt`, `SportingJourneyModels.kt`, `SportingJourneyHeroSection.kt`, `DistanceFormatter.kt`, `AltitudeFormatter.kt`, `SportingJourneyViewModel.kt`, `SportingJourneyRepository.kt`, `SportingJourneyBadgeQueries.kt`, `SportingJourneyChartQueries.kt`, `SportingJourneyInsightQueries.kt`, `SportingJourneySpatialQueries.kt`, `SportingJourneyTelemetryQueries.kt`, `SportingJourneyBadgeCatalog.kt`, `strings_sporting_journey.xml`
- **Implementation**: `SportingJourneyShareSheet.kt`, `SportingJourneyCardRenderer.kt`, `SportingJourneyPhotoStrip.kt`, `SportingJourneyScreen.kt`, `SportingJourneyShareHelper.kt`, `SportingJourneyModels.kt`, `SportingJourneyHeroSection.kt`, `DistanceFormatter.kt`, `AltitudeFormatter.kt`, `SportingJourneyViewModel.kt`, `SportingJourneyRepository.kt`, `SportingJourneyBadgeQueries.kt`, `SportingJourneyChartQueries.kt`, `SportingJourneyInsightQueries.kt`, `SportingJourneySpatialQueries.kt`, `SportingJourneyTelemetryQueries.kt`, `SportingJourneyBadgeCatalog.kt`, `strings_sporting_journey.xml`
- **Rationale**: Eliminates native `Bitmap` leaks, infinite render spinners, non-atomic PNG overwrite corruption, hardcoded English share text, ViewModel loading-state traps, and uncancellable redundant SQLite scans across *My Sporting Journey* (`ATT-10176` `G-03`..`G-05`, `ATT-10269`).
- **Description**:
  1. *Safe Bitmap Lifecycle, Bounded Photo Thumbnail Cache & Render Error Recovery (`REQ-SPT-010.1`)*: `SportingJourneyShareSheet`, `SportingJourneyCardRenderer`, and `SportingJourneyPhotoStrip` SHALL recycle superseded, cancelled, and disposed preview bitmaps without drawing or compressing recycled bitmaps, render a localized preview-error state with retry while keeping text sharing enabled when card rendering fails, call `.mutate()` before modifying emblem drawable bounds, and cache decoded photo thumbnails in a bounded reference-counted `LruCache` cleared on screen exit while propagating `CancellationException`.
  2. *Atomic PNG Cache Export, Unit/Locale Forwarding & 9-Locale Share Text (`REQ-SPT-010.2`)*: `SportingJourneyShareHelper`, `SportingJourneyShareSheet`, and `SportingJourneyModels` SHALL write `athlete_passport.png` via a same-directory temporary file and atomic replacement (cleaning temporary files on failure without corrupting any existing PNG), forward active `isImperial` and Compose `locale` into image and text share dispatch, and format `buildShareText()` using 9-locale tier/horizon string resources (`R.string.sporting_journey_tier_*`, `R.string.sporting_journey_horizon_all_time`) and canonical `DistanceFormatter`/`AltitudeFormatter` helpers with zero hardcoded English tier or horizon literals.
  3. *Loading-Trap Immunity, Snapshotted Filters, Cancellable SQLite Queries & Narrow Error Handling (`REQ-SPT-010.3`)*: `SportingJourneyViewModel`, `SportingJourneyRepository`, and the `SportingJourney*` query helpers SHALL snapshot target horizon/sport filters prior to launching and always clear `isLoading` for the active load generation on completion or failure, enforce `ensureActive()` cancellation checkpoints across `loadJourneyData()`, replace all `catch (_: Throwable)` blocks with narrow recoverable exception handling that rethrows `CancellationException` and `Error`, filter `ActiveDevices` via chunked parameterized SQL `WHERE workoutID IN (...)` queries, and consolidate duplicate `ExtremumValues` and `DISTINCT date(...)` scans.
- **Invariants**: Preserves all `REQ-SPT-001`..`009` metrics, `1080 × 1350` card visuals, `FileProvider` `shared_journey/athlete_passport.png` URI contract, `@JvmOverloads` `AndroidViewModel` constructor, `REQ-PRO-050.1` DB isolation, 9-locale parity, and zero SQLite schema migrations.

---

### REQ-SPT-011: Sporting Journey Standalone RaceResults Badge Parity, Canvas coerceIn & Finite Math Safety, EF Cohort Visibility, Reactive Unit State & Stable Pointer Gestures [Verified]
- **Tests**: `TST-SPT-015`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Target**: `SportingJourneyBadgeQueries.kt`, `SportingJourneyInsightQueries.kt`, `SportingJourneyInsightModels.kt`, `SportingJourneyCalculator.kt`, `SportingJourneyRepository.kt`, `SportingJourneyTelemetryModels.kt`, `SportingJourneyTelemetryQueries.kt`, `SportingJourneyPhysiologySection.kt`, `SportingJourneyRhythmChart.kt`, `SportingJourneyElevationChart.kt`, `SportingJourneyScreen.kt`, `SportingJourneyViewModel.kt`, `SportingJourneyHeroSection.kt`, `SportingJourneyComponents.kt`, `SportingJourneyTelemetrySection.kt`, `SportingJourneyShareSheet.kt`, `SportingJourneyWorldBadgeBuilder.kt`, `SpeedFormatter.kt`, `PaceFormatter.kt`, `DistanceFormatter.kt`, `strings_sporting_journey.xml`
- **Implementation**: `SportingJourneyBadgeQueries.kt`, `SportingJourneyInsightQueries.kt`, `SportingJourneyInsightModels.kt`, `SportingJourneyCalculator.kt`, `SportingJourneyRepository.kt`, `SportingJourneyTelemetryModels.kt`, `SportingJourneyTelemetryQueries.kt`, `SportingJourneyPhysiologySection.kt`, `SportingJourneyRhythmChart.kt`, `SportingJourneyElevationChart.kt`, `SportingJourneyScreen.kt`, `SportingJourneyViewModel.kt`, `SportingJourneyHeroSection.kt`, `SportingJourneyComponents.kt`, `SportingJourneyTelemetrySection.kt`, `SportingJourneyShareSheet.kt`, `SportingJourneyWorldBadgeBuilder.kt`, `SpeedFormatter.kt`, `PaceFormatter.kt`, `DistanceFormatter.kt`, `strings_sporting_journey.xml`
- **Rationale**: Eliminates Trophy Gallery vs. Spotlight standalone race discrepancies, fatal Canvas `coerceIn` empty-range crashes, `NaN`/`Infinity` `.roundToInt()`/`.roundToLong()` math crashes, silent Power-vs-Speed EF cohort omission under `ALL`, stale Metric/Imperial rendering, manual speed/pace/axis formatting drift, `pointerInput` gesture churn, and unclamped ritual percentages (`ATT-10176` `G-06`..`G-08`, `ATT-10270`).
- **Description**:
  1. *Standalone `RaceResults` Badge Parity & Deduplicated Placement Ranking (`REQ-SPT-011.1`)*: `SportingJourneyBadgeQueries.queryRaceBadgeStats` SHALL include both workout-linked/tagged races (`w.finished = 1 AND (w.race = 1 OR r._id IS NOT NULL)`) and standalone `RaceResults` entries (`r.workout_id IS NULL`) filtered identically by active `horizon` and `sportFilter`, deduplicating linked workouts separately from standalone `RaceResults` IDs without collapsing `NULL` `workout_id` rows, ordering chronologically via `COALESCE(NULLIF(TRIM(r.race_date), ''), w.timeStart) DESC`, preserving nullable `workoutId` on standalone winners, and sharing a single canonical `evaluateRacePlacement`/`isBetterRacePlacement` helper with `SportingJourneyInsightQueries` (`coding_standards.md` §1.1).
  2. *Canvas `coerceIn` Empty-Range Safety, Finite Math Guards & Dual EF Cohort Visibility (`REQ-SPT-011.2`)*: The SportingJourney analytics and visualization components (`SportingJourneyPhysiologySection`, `SportingJourneyRhythmChart`, `SportingJourneyElevationChart`, `SportingJourneyCalculator`, `SportingJourneyTelemetryQueries`, `SportingJourneyTelemetrySection`, `SportingJourneyHeroSection`, `SportingJourneyWorldBadgeBuilder`) SHALL guard every dynamic Canvas `coerceIn(min, max)` upper bound with `.coerceAtLeast(min)` for compact-height and `130%` font-scale safety, validate `.isFinite()` before arithmetic, clamping, and integer/long rounding, preserve both Power and Speed Aerobic Efficiency cohorts via `AerobicEfficiencyEvolution.secondaryCohort`, and expose a localized binary `SingleChoiceSegmentedButtonRow` (`EF · Power` / `EF · Speed`, `icon = {}`) whenever both cohorts exist under `SportingSportFilter.ALL` (with explicit cohort labeling under `ALL`).
  3. *Reactive Metric/Imperial Unit Observation, Canonical Formatters, Stable `pointerInput(Unit)` & Ritual Clamping (`REQ-SPT-011.3`)*: `SportingJourneyViewModel`, `SportingJourneyScreen`, and standalone SportingJourney composables SHALL reactively observe live Metric/Imperial unit preference changes (`TrainingApplication.SP_UNITS`, refreshing formatted milestones/badges and propagating active `isImperial` to `SportingJourneyScreenContent`, `SportingJourneyShareSheet`, and `rememberIsImperial()` consumers per `coding_standards.md` §1.5), delegate speed, pace, and rhythm-axis distance formatting to canonical `SpeedFormatter`, `PaceFormatter`, and `DistanceFormatter` helpers (`coding_standards.md` §1.1), key `PhysiologyTrendCanvas` `pointerInput(Unit)` with `rememberUpdatedState` and per-gesture plot width reads (`design_guidelines.md` §2.2), and clamp `ritualPercentage` to `0..100` in `ExplorerRitualGemCard`.
- **Invariants**: Preserves `REQ-SPT-001`..`010`, existing unit suffixes (`km/h`, `mph`, `/km`, `/mi`, `km`, `mi`, `m`, `ft`), primary EF cohort selection order, `@JvmOverloads` `AndroidViewModel` constructor, plain-JVM test safety (`§5.5`), `REQ-PRO-050.1` DB isolation, 9-locale parity, and zero SQLite schema migrations.

---

## 8. Retired & Superseded Requirements (Traceability Archive)
*Terminal archive preserving 100% `@Req`, `TST-*`, and `SYSREQ-*` traceability for capabilities retired or consolidated into owning specifications (`docs/coding_standards.md` §5.14 / `REQ-PRO-161`).*

### REQ-PER-020: Self-Contained Period Persistence, Zero-N+1 Startup Loading & Bidirectional Sync Healing [Superseded]
- **Superseded By**: `REQ-PER-056` (`ATT-8131` stateless reactive in-memory period projection decommissioning `PeriodSummaries.db` and `PeriodSummariesDatabaseManager`)
- **Tests**: `TST-PER-026`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PeriodsRepository.kt`, `MigrationEngine.kt`, `DatabaseSchemaRegistry.kt`
- **Rationale**: Eliminated N+1 startup queries (`getPeriodsByType()`), persisted `LongestWorkout` in SQLite v27, and healed out-of-band deletions under the historical `PeriodSummaries.db` architecture (`ATT-4476`) prior to its decommissioning by `ATT-8131`.
- **Description**:
  - **REQ-PER-020.1** (*Superseded SQLite Cache Archive*): `PeriodSummaries.db` batch loading, SQLite v27 persistence, and `PeriodSummaries*` cache sync healing SHALL remain superseded by `REQ-PER-056` (`PeriodsRepository.groupedPeriods` stateless in-memory projection) while preserving legacy `.attbackup` `PeriodSummaries.db` restore cleanup and historical `@Req`/`TST-PER-026` traceability.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-REQ-PERIODS` work-product control header and Change History. |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8710`) | `ATT-8710` | Added `REQ-HRV-044` [Planned] for DFA alpha 1 3-zone graph coloring, 52.dp margin coordination, dash filtering, and scatter threshold parity. |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8710`) | `ATT-8710` | Integrated `REQ-HRV-044` [Verified] post-`ATT-8206` (`v1.0.1`) shard reconciliation. |
| `1.0.3` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Linked refined `REQ-*` entries in-place to net-new `SYSREQ-TRK-007..013` and `SYSREQ-DEX-007..008`. |
| `1.0.4` | 2026-11-18 | AI Agent (`ATT-8080`) | `ATT-8080` | Added and verified (`[Verified]`) `REQ-PER-044` for `ATT_FUSED` track layers, multi-source `ALTITUDE`/`SPEED`/`SLOPE` overlays, and persisted per-chart visibility toggles. |
| `1.0.5` | 2026-11-18 | AI Agent (`ATT-8916`, `--as agent1`) | `ATT-8916` | Added `REQ-PER-045` (`[Planned]`, `.1`–`.5`) for segmented activity & phone carriage mode timeline bar and expandable phase breakdown in Workout Details. |
| `1.0.6` | 2026-11-18 | AI Agent (`ATT-8916`, `--as agent1`) | `ATT-8916` | Promoted `REQ-PER-045` to `[Implemented]` following Stage 4 construction, `Rule 8.5` PNG inspection, and green contract/UI verification (`102/102` tests). |
| `1.0.7` | 2026-11-18 | AI Agent (`ATT-8916`, `--as agent1`) | `ATT-8916` | Promoted `REQ-PER-045` to `[Verified]` after Stage 5 targeted unit/contract/UI regression, `emulator-5554` smoke verification, `Rule 8.5` PNG audit, and living-doc governance sync. |
| `1.0.8` | 2026-11-19 | Lane A Flash (`ATT-8324`, `--as agent1`) | `ATT-8324` | Promoted `REQ-PER-003`, `REQ-PER-004`, `REQ-PER-005`, `REQ-PER-006`, `REQ-PER-007`, and `REQ-PER-009` to `[Verified]` in Stage 5 (`REQ-PER-001` retained `[Implemented]` pending `TST-BUG-002`) reusing Gate 4 `93/93 PASS` evidence (`Rule 7.5`). |
| `1.0.9` | 2026-11-19 | Lane B Author (`ATT-8846`, `--as agent1`) | `ATT-8846` | Added `REQ-HRV-045` (`[Planned]`, `.1`–`.4`) for parameterized `forceFullHrv` route override preserving full HRV measurement UI when launched from `AthleteProfileScreen` HRV tab. |
| `1.0.10` | 2026-11-19 | Lane B Author (`ATT-8846`, `--as agent1`) | `ATT-8846` | Promoted `REQ-HRV-045` to `[Implemented]` following Stage 4 construction (`NavRoutes.kt`, `ATrainingTrackerApp.kt`, `MorningHrvCheckScreen.kt`), Rule 8.5 Light/Dark PNG verification, and green targeted/contract test suites. |
| `1.0.11` | 2026-11-19 | Lane B Author (`ATT-8846`, `--as agent1`) | `ATT-8846` | Promoted `REQ-HRV-045` to `[Verified]` in Stage 5 reusing Gate 4 verified `43/43 PASS` evidence (`Rule 7.5`, `0` `app/` code drift since `c7c6cc76`), Rule 8.5 PNG inspection, and living-doc governance sync atop `6927b2f8`. |
| `1.0.12` | 2026-11-19 | Lane B Author (`ATT-8953`, `--as agent1`) | `ATT-8953` | Added `REQ-HRV-046` (`[Planned]`, `.1`–`.4`) for inverted DFA alpha 1 Y-axis (`0.20` Anaerob top -> `1.40` Aerob bottom) and reconciled `REQ-HRV-044.1` top/bottom band ordering. |
| `1.0.13` | 2026-11-19 | Lane B Author (`ATT-8953`, `--as agent1`) | `ATT-8953` | Promoted `REQ-HRV-046` to `[Implemented]` following Stage 4 construction (`TelemetryZoneMath.kt`, `TelemetryMetricGraph.kt`), Rule 8.5 Light/Dark PNG verification, and 100% pass across all 8 test/contract suites. |
| `1.0.14` | 2026-11-19 | Lane B Author (`ATT-8953`, `--as agent1`) | `ATT-8953` | Promoted `REQ-HRV-046` to `[Verified]` in Stage 5 reusing Gate 4 verified `56/56 PASS` evidence across all 8 suites (`Rule 7.5`, `0` `app/` code drift since `c152801d`), Rule 8.5 PNG certification, and governance sync atop `2d7f1489`. |
| `1.0.15` | 2026-11-19 | Lane B Author (`ATT-9171`, `--as agent1`) | `ATT-9171` | Added `REQ-HRV-047` (`[Planned]`, `.1`–`.4`) for dynamic, outlier-resilient `HRV_RMSSD` Y-axis scaling, artifact exclusion, reactive `remember` keys, and clean axis label formatting. |
| `1.0.16` | 2026-11-19 | Lane B Author (`ATT-9171`, `--as agent1`) | `ATT-9171` | Promoted `REQ-HRV-047` to `[Implemented]` following Stage 4 construction (`TelemetryZoneMath.kt`, `TelemetryMetricGraph.kt`), Rule 8.5 Light/Dark PNG verification (`ATT-9171_rmssd_dynamic_yaxis.png`), and 100% pass across all 7 unit/UI/contract test suites (`59/59`). |
| `1.0.17` | 2026-11-19 | Lane B Author (`ATT-9171`, `--as agent1`) | `ATT-9171` | Promoted `REQ-HRV-047` to `[Verified]` in Stage 5 reusing Gate 4 verified `59/59 PASS` evidence across all 7 suites (`Rule 7.5`, `0` `app/` code drift since `c2979843`), Rule 8.5 PNG certification, and governance sync. |
| `1.0.18` | 2026-11-20 | Lane B Author (`ATT-9160`, `--as agent1`) | `ATT-9160` | Added `REQ-HRV-048` (`[Planned]`, `.1`–`.4`) for beat-level artifact/gap flag persistence in `WorkoutRr.db`, 180s causal filter context in `HRVMetricsDevice`, and unified artifact gate threshold plumbing in `HrvPostWorkoutRecomputer`. |
| `1.0.19` | 2026-11-20 | Lane B Author (`ATT-9160`, `--as agent1`) | `ATT-9160` | Promoted `REQ-HRV-048` to `[Implemented]` following Stage 4 construction (`RrArtifactFilter.kt`, `WorkoutRrDatabaseManager.kt`, `WorkoutRrRepository.kt`, `HrvPostWorkoutRecomputer.kt`, `HRVMetricsDevice.kt`) and 100% pass across all 10 unit/DB/golden/contract test suites. |
| `1.0.20` | 2026-11-20 | Lane B Author (`ATT-9160`, `--as agent1`) | `ATT-9160` | Promoted `REQ-HRV-048` to `[Verified]` in Stage 5 reusing Gate 4 verified `76/76 PASS` evidence across all 10 suites (`Rule 7.5`, `0` `app/` code drift since `f6f7bb41`), clean-checkout `TST-HRV-048` traceability parity, and governance sync. |
| `1.0.21` | 2026-11-20 | Lane B Author (`ATT-9177`, `--as agent1`) | `ATT-9177` | Added `REQ-HRV-049` (`[Planned]`, `.1`–`.4`) for Polar Verity Sense optical PPI support in Morning HRV Check, SQLite v2->v3 provenance persistence, `.attbackup` parity, ECG-vs-optical SWC baseline isolation, `SingleChoiceSegmentedButtonRow` trend selector, and 9-locale localization. |
| `1.0.22` | 2026-11-20 | Lane B Author (`ATT-9177`, `--as agent1`) | `ATT-9177` | Promoted `REQ-HRV-049` to `[Implemented]` following Stage 4 construction (`RrBeatEvent.kt`, `HrvSignalQualityAnalyzer.kt`, `HrvSensorModality.kt`, `HrvReadiness*.kt`, `MorningHrv*.kt`, `HrvReadinessTrend*.kt`, 9-locale `strings_hrv.xml`), Rule 8.5 Light/Dark PNG verification (`ATT-9177_morning_hrv_optical_ppi.png`), and 100% pass across all 16 targeted/contract/localization/UI suites (`133/133`). |
| `1.0.23` | 2026-11-20 | Lane B Author (`ATT-9177`, `--as agent1`) | `ATT-9177` | Promoted `REQ-HRV-049` to `[Verified]` in Stage 5 reusing Gate 4 verified `133/133 PASS` evidence across all 16 suites (`Rule 7.5`, `0` `app/` code drift since `88c46b60`), Rule 8.5 PNG certification, clean-checkout `TST-HRV-049` traceability parity, and governance sync. |
| `1.0.24` | 2026-11-20 | Lane B Author (`ATT-8990`, `--as agent1`) | `ATT-8990` | Added `REQ-HRV-050` (`[Planned]`, `.1`–`.4`) for per-device HRV source selection (`DeviceType.HRM`), `MySensorManager` `HRV_PRIORITY`, shared `HrvRollingEngine` + live rolling `HRV_SDNN`, lazy `PerDeviceHrvController` with disconnect stale-value guard, and isolated cockpit/ramp-test HRV lookup. |
| `1.0.25` | 2026-11-20 | Lane B Author (`ATT-8990`, `--as agent1`) | `ATT-8990` | Promoted `REQ-HRV-050` to `[Implemented]` following Stage 4 construction (`DeviceType.java`, `MySensorManager.java`, `HrvRollingEngine.kt`, `HrvTelemetryProvider.kt`, `PerDeviceHrvController.kt`, `HRVMetricsDevice.kt`, `BTLEHeartRateDevice.java`, `ANTHeartRateDevice.java`, `PolarOnlineStreamingBridge.kt`, `SensorFieldState.kt`, `TrackingViewModel.kt`, `SensorFieldView.kt`, `EditSensorFieldDialog.kt`, `HrvRampTestViewModel.kt`), `:app:assembleDebug`, and `137/137 PASS` across all 17 targeted/contract suites with `0` edits to `DeviceManager.java`, `TrackerService.java`, and `DevicesDatabaseManager.java`. |
| `1.0.26` | 2026-11-20 | Lane B Author (`ATT-8990`, `--as agent1`) | `ATT-8990` | Promoted `REQ-HRV-050` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9247`) verified `137/137 PASS` evidence across all 17 suites + `:app:assembleDebug` (`Rule 7.5`, `0` `app/` code drift since `7a7b387a`), `4/4` Python safety linters PASS, clean-checkout `TST-HRV-050` traceability parity, and governance sync. |
| `1.0.27` | 2026-11-20 | Lane A Flash (`ATT-8330`, `--as agent1`) | `ATT-8330` | Promoted `REQ-PER-008` to `[Verified]` (`TST-PER-009` + `TST-UNT-012`, `TST-UNT-013`, Gate 4 `3e20473b`, `Rule 7.5`). |
| `1.0.28` | 2026-11-20 | Lane B Author (`ATT-9176`, `--as agent1`) | `ATT-9176` | Added and promoted `REQ-HRV-051` (`[Verified]`, `.1`–`.4`, `SYSREQ-TRK-012`) for Polar Verity Sense optical PPI streaming and workout DFA alpha-1 isolation (`121/121 PASS` on `13416d59`). |
| `1.0.29` | 2026-11-20 | AI Agent (`ATT-8664`, `--as agent1`) | `ATT-8664` | Added `REQ-PER-046` `[Planned]` (`REQ-PER-046.1`–`.4`) for authoritative full-period primary region selection (`PeriodRegionPreview`), sport-aware preview track curation (`<= 8` from winning region, indoor isolation, `workoutIdToAllPolylinesMap == emptyMap()`), primary-region-keyed LRU/`produceState` caching & center geocoding parity, and strict `REQ-PER-039` memory bounds (`Localization Parity: N/A - no UI strings`). |
| `1.0.30` | 2026-11-20 | AI Agent (`ATT-8664`, `--as agent1`) | `ATT-8664` | Promoted `REQ-PER-046` to `[Implemented]` following Stage 4 construction (`PeriodData.kt` `288/300`, `PeriodsRepository.kt` `1,211/1,500`, `PeriodsViewModel.kt` `430/1,500`, `PeriodMapUtils.kt` `474/1,500`, `PeriodSummaryCard.kt` `792/1,500`), `:app:assembleDebug`, `0` new Kotlin compiler warnings, and `99/99 PASS` across all 13 targeted/contract suites with `0` edits to `SpatialRegionEngine.kt`, `PeriodsScreen.kt`, and protected monoliths. |
| `1.0.31` | 2026-11-20 | AI Agent (`ATT-8664`, `--as agent1`) | `ATT-8664` | Promoted `REQ-PER-046` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9311`) verified `99/99 PASS` evidence across all 13 suites + `:app:assembleDebug` + `0` new warnings (`Rule 7.5`, `0` `app/` code drift since `a68fb43a`), `4/4` Python safety linters PASS, clean-checkout `TST-PER-054` traceability parity, and governance sync. |
| `1.0.32` | 2026-11-21 | Single-Lane Author (`ATT-9360`, `--as agent1`) | `ATT-9360` | Refined `REQ-WKO-039` (`[Planned]`, `.1`–`.3`, with 4-field Chesterton's Fence Audit) to gate PMC ACWR on `MIN_CTL_FOR_ACWR = 15.0` and normalize Tier-4 RPE fallback onto the TSS scale via `calculateRpeTss()` (`RPE 1..10 -> 20..140` TSS/h, 1h @ RPE 8 = `100.0` TSS) while keeping `REQ-WKO-038` `calculateSessionRpe()` untouched. |
| `1.0.33` | 2026-11-21 | Single-Lane Author (`ATT-9360`, `--as agent1`) | `ATT-9360` | Promoted `REQ-WKO-039` to `[Implemented]` (`PowerPhysiologyCalculator.kt`: `MIN_CTL_FOR_ACWR = 15.0`, `calculateRpeTss()`, Tier-4 delegation, `calculateSessionRpe()` untouched). |
| `1.0.34` | 2026-11-21 | Single-Lane Author (`ATT-9360`, `--as agent1`) | `ATT-9360` | Promoted `REQ-WKO-039` to `[Verified]` in Stage 5 (`Rule 7.5` Doc-Only Fast Path reusing Gate 4 `ATT-9534` @ `51ce6830`: `67/67 PASS` across 7 Tier-1 suites, `0` `app/` drift, `0` new warnings, `3/3` safety linters PASS, `--check-verified-evidence` `exit 0`). |
| `1.0.35` | 2026-11-22 | Lane 2 Author (`ATT-9355`, `--as agent1`) | `ATT-9355` | Refined `REQ-PER-044.4` (`[Verified]`) to swap `CADENCE` and `HEART_RATE` in `TelemetryChartStack.kt` & `MapModels.kt` (`SPEED_PACE -> SLOPE -> CADENCE -> POWER -> HEART_RATE -> W_PRIME_BAL -> HRV_DFA_A1 -> HRV_RMSSD`) while preserving DataStore enum-name persistence and `WorkoutSummary.kt` invariants. |
| `1.0.36` | 2026-11-22 | Lane 2 Author (`ATT-9069`, `--as agent1`) | `ATT-9069` | Added and verified (`[Verified]`) `REQ-PER-047` (`.1`–`.3`) for live-updating active workout card via O(1) `LiveWorkoutCardStateStore` `StateFlow<LiveWorkoutCardSnapshot?>`, strictly card-scoped `collectAsStateWithLifecycle` in `WorkoutSummary`/`WorkoutSummaryCompact`, and zero `_allWorkouts` / downstream OOM churn (`43/43` PASS across 8 suites, `0` `TrackerService.java` edits, Light/Dark AMOLED `Rule 8.5` PNG verified). |
| `1.0.37` | 2026-11-22 | Lane 2 Author (`ATT-9069`, `--as agent1`) | `ATT-9069` | Stage 6 Bounce 1 heal: tightened `extractSensorSample` to exact canonical/quoted-device/4-location-provider allowlist (preventing sibling derived columns like `POWER_PEAK_5S`/`POWER_TO_WEIGHT` during dropouts), keyed `LiveExtremaLabels` on `TrainingApplication.getUnit()`, and synced sprint branch (`44/44` PASS across 8 suites). |
| `1.0.38` | 2026-11-23 | Lane 1 Author (`ATT-8131`, `--as agent1`) | `ATT-8131` | Added `REQ-PER-056` (`[Planned]`, `.1`–`.4`) for decommissioning `PeriodSummaries.db` / `PeriodSummariesDatabaseManager`, stateless reactive in-memory `PeriodsRepository` projection on `Dispatchers.Default`, instant crop/edit consistency, one-time background `PeriodSummaries*` disk cleanup, and legacy `.attbackup` restore compatibility. |
| `1.0.39` | 2026-11-23 | Lane 1 Author (`ATT-8131`, `--as agent1`) | `ATT-8131` | Promoted `REQ-PER-056` to `[Verified]` following Stage 4 implementation (`-1,030` net prod LoC), `611/611` PASS across 123 unit/contract suites (`0` new warnings), live `emulator-5554` verification (`0` crashes, `0` `PeriodSummaries*` files on disk, `Rule 8.5` PNGs inspected), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-8131/`). |
| `1.0.40` | 2026-11-23 | Lane 1 Author (`ATT-8131`, `--as agent1`) | `ATT-8131` | Stage 6 Bounce 1/5 heal: grounded `REQ-PER-056.4` to authentic `MigrationEngine.performFullRestore` and clarified that `period_summaries_db_decommissioned_cleaned` is persisted strictly when all obsolete deletions succeed without error. |
| `1.0.41` | 2026-11-23 | Lane 2 Author (`ATT-9580`, `--as agent1`) | `ATT-9580` | Added `REQ-PER-057` (`[Planned]`, `.1`–`.4`) decoupling cold cluster preview enrichment progress from `_allClusters.value.isEmpty()`, adding version-guarded non-clobbering lightweight load publication, guaranteed `finally` progress cleanup, and injectable `ioDispatcher` (`TST-PERF-010` race fix). |
| `1.0.42` | 2026-11-24 | Lane 2 Author (`ATT-9580`, `--as agent1`) | `ATT-9671` | Gate 3 (`ATT-9671`) revision: refined `REQ-PER-057.1`–`.3` to mandate cooperative `yield()` after each progress write, fast-path return before `try/finally` `_migrationStatus` writes, field declarations above `init {}`, stale SQLite writeback guards + 1-attempt empty-cache retry in `loadAllClustersLightweight()`, and `statePublishLock` parity in `refreshClusterStats()`. |
| `1.0.43` | 2026-11-24 | Lane 2 Author (`ATT-9580`, `--as agent1`) | `ATT-9580` | Promoted `REQ-PER-057` to `[Verified]` following Stage 4/5 implementation (`WorkoutClusterRepository.kt` `1,014 / 1,500` LoC), `62/62` PASS across 8 targeted & contract suites (`0` fail, `0` skip, `0` new warnings), `3/3` static linters PASS, live `emulator-5554` smoke (`0` crashes, `Rule 8.5` PNG inspected), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9580/`). |
| `1.0.44` | 2026-11-24 | Lane 1 Author (`ATT-9323`, `--as agent1`) | `ATT-9323` | Added `REQ-HRV-052` (`[Planned]`, `.1`–`.4`) for Morning HRV Check HR/HRV sensor availability gating, defense-in-depth ViewModel start guard, disconnected status guidance, standalone wellness preservation, and 9-locale localization parity. |
| `1.0.45` | 2026-11-24 | Lane 1 Author (`ATT-9323`, `--as agent1`) | `ATT-9323` | Promoted `REQ-HRV-052` to `[Verified]` following Stage 4/5 implementation (`MorningHrvCheckScreen.kt` `1,460/1,500` LoC, `MorningHrvCheckViewModel.kt` `655/1,500` LoC, 9/9 `strings_hrv.xml`), `58/58` PASS across 5 targeted/localization/contract suites (`0` new warnings), live `emulator-5554` Light/Dark PNG verification (`Rule 8.5`, `0` crashes/ANRs), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9323/`). |
| `1.0.46` | 2026-11-25 | Lane 3 Author (`ATT-9026`, `--as agent1`) | `ATT-9026` | Added and verified (`[Verified]`) `REQ-WKO-040` (`.1`–`.4`) for expandable Official Race Result form in `EditWorkoutScreen`, non-destructive `Race` untoggle & atomic `WorkoutRepository.saveWorkoutWithRaceResult`, Workout Detail `OfficialRaceResultSummaryCard`, and 9-locale `strings_race_results.xml` (`74/74` PASS across 11 suites, `0` new warnings, Light/Dark `emulator-5554` screenshots inspected via `read_file`). |
| `1.0.47` | 2026-11-26 | Lane 3 Author (`ATT-9714`, `--as agent1`) | `ATT-9714` | Refined `REQ-PER-044.3` (`[Verified]`) to align `ElevationProfile` (`Höhenprofil` + `Layers` + `(i)`) and `TelemetryMetricGraph` (`Heading` + `Layers`) header actions inline on one shared `ChartHeaderRow` (`20.dp` icons, `36.dp` targets, consistent tint & right-edge alignment) with tightened vertical gap above graphs while preserving climb-badge clearance and `Rule 64` plot bounds. |
| `1.0.48` | 2026-11-26 | Lane 3 Author (`ATT-9739`, `--as agent1`) | `ATT-9739` | Added `REQ-HRV-053` (`[Planned]`, `.1`–`.3`, linked to `SYSREQ-TRK-002`/`SYSREQ-TRK-012`) for delayed, cancellable resting Verity Sense optical PPI restart after `recoverHrStream()` while preserving `REQ-SET-126.1` workout isolation, offline GATT yield deferral, and `PolarOnlineStreamingBridge.kt <= 1,495/1,500` LoC (`N/A - 0 string changes`). |
| `1.0.49` | 2026-11-26 | Lane 3 Author (`ATT-9739`, `--as agent1`) | `ATT-9739` | Promoted `REQ-HRV-053` to `[Verified]` following Stage 4/5 implementation (`PolarPmdStreamCoordinator.kt` `718/1,500` LoC with `YieldAwareDelayedRestart` & `shouldContinue`, `PolarOnlineStreamingBridge.kt` `1,483/1,500` LoC, `my_btle_device.md` `v1.0.17`), `102/102` PASS across 6 Tier-1/contract suites (`0` new warnings), clean `emulator-5554` smoke (`CRASH_LOG_LEN=0`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9739/`). |
| `1.0.50` | 2026-11-26 | Lane 3 Author (`ATT-9738`, `--as agent1`) | `ATT-9738` | Refined `REQ-HRV-052` (`[Verified]`, `.1`–`.5`, 4-field Chesterton's Fence Audit) to distinguish 3 live readiness states (`NO_HR_SENSOR`, `HR_CONNECTED_NO_RR`, `RR_READY`) with `5s` non-gap RR/PPI freshness watchdog, semantic amber `MeasurementPacingCard` guidance + start gating when HR has no RR/PPI beats, live mid-measurement RR dropout banner during `STABILIZING`/`MEASURING`, 9/9 localization parity, and `MorningHrvCheckPreviews.kt` extraction (`MorningHrvCheckScreen.kt` `1,461/1,500` LoC). |
| `1.0.51` | 2026-11-27 | Lane 3 Author (`ATT-9797`, `--as agent1`) | `ATT-9797` | Refined `REQ-PER-032.4` (`[Verified]`) to add minimum live causal warmup gate (`LIVE_ARTIFACT_WARNING_MIN_BEATS = 20` evaluated input beats and `LIVE_ARTIFACT_WARNING_MIN_COUNT = 2` flagged input artifacts) before raising live `highArtifactWarning` during `MEASURING`, while preserving unconditional post-hoc `completeMeasurement()` (`filterBidirectionalBeats`) and `HrvSignalQualityAnalyzer` verdicts. |
| `1.0.52` | 2026-11-27 | Lane 3 Author (`ATT-9797`, `--as agent1`) | `ATT-9797` | Stage 6 Bounce 1/5 heal: grounded `REQ-PER-032.4` to `causalResult.inputArtifactFlags` (`totalCount`/`artifactCount` fallback), mandated `cancelMeasurement()`/`resetMeasurement()` cleanup (`highArtifactWarning`, `artifactRatePct`, `computedEntry`, `readinessResult`, `isSaved`), and gated `ArtifactWarningCard` in `MorningHrvCheckScreen.kt` strictly to `MEASURING`/`COMPLETED`. |
| `1.0.53` | 2026-11-27 | Lane 3 Author (`ATT-9796`, `--as agent1`) | `ATT-9796` | Added and verified (`[Verified]`) `REQ-HRV-054` (`.1`–`.4`) for progressive inline alcohol portion tracking (`1 / 2 / 3 / 4+`) alongside the `Alcohol` context tag in `MorningHrvCheckScreen`, backward-compatible `HrvContextTagCodec` (`Alcohol:2`, `Alcohol:4+` + legacy plain `Alcohol`), `MorningHrvContextComponents.kt` extraction (`MorningHrvCheckScreen.kt` `1,291/1,500` LoC), HRV history & trend tooltip display, and `9/9` locale parity (`128/128` PASS across 12 suites, live `emulator-5554` EN Light & DE Dark PNGs verified). |
| `1.0.54` | 2026-11-28 | Lane 2 Author (`ATT-9808`, `--as agent1`) | `ATT-9808` | Stage 6 Bounce 1/5 heal (`Rule 8.7` code-grounding): aligned `REQ-SPT-001` with `REQ-SET-086.7` (`ATT-9808`), removing `SupporterScreen.kt` from `Implementation`, `Rationale`, `Description`, and `Acceptance Criteria` while preserving primary `TrackingTabsScreen.kt` Trophy Vault entry. |
| `1.0.55` | 2026-11-28 | Lane 1 Author (`ATT-9833`, `--as agent1`) | `ATT-9833` | Refined `REQ-PER-032.5` and promoted `REQ-HRV-041` (`[Verified]`, `SYSREQ-TRK-012` SW-only refinement) for automatic clean morning HRV persistence with `null` wellness defaults, discard row deletion, decoupled in-place wellness merge via `updateEntry`, and `9/9` locale parity (`115/115` PASS across 9 suites, `MorningHrvCheckScreen.kt` `1,318/1,500` LoC, live `emulator-5554` EN Light & DE Dark verified). |
| `1.0.56` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Added `[Planned]` `REQ-WKO-041` (`.1`–`.5`, linked to `SYSREQ-TRK-006`, `SYSREQ-DEX-001`) for one-tap `"Stop & Trim"` car-driving tail truncation using `preDriveExitAnchor`, pre-export `WorkoutPostProcessingCoordinator` sequencing, complete retained-sample extrema/PR recomputation (`WorkoutCropExtremaRecomputer`), `CropStorageException` rollback safety, 3-action `360dp` stress-locale banner/notification UX, and 9-locale `strings_cockpit.xml` parity. |
| `1.0.57` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Gate 3 (`ATT-9923`) Rev 2 hardening on `[Planned]` `REQ-WKO-041` (`.1`–`.5`): session-generation-bound pending anchor with unconditional start/early-stop/`finally`/`close()` clears, `if (triggerExport)` gating on `invalidateWorkoutExport`, `lapOffset = (startSample.lapNr - 1L).coerceAtLeast(0L).toInt()`, aligned `timeActiveS` fallback across `VehicleDrivingTrimMath` & `WorkoutRepository`, pre-commit recompute + `CALORIES`/`ExtremaUpdateRecord.count` + `WorkoutRr.db` tail pruning + Polar H10 `endTimeMs` clamp + idempotent cluster refresh, and concise `360dp` `de`/`fr`/`pt`/`pl` labels & delegated 3rd notification action. |
| `1.0.58` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Promoted `REQ-WKO-041` (`.1`–`.5`) to `[Verified]` following Stage 4/5 implementation (`VehicleDrivingTrimMath.kt`, `WorkoutCropExtremaRecomputer.kt` in `repositories/`, `VehicleDrivingStopTrimCoordinator.kt`, `WorkoutRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRrDatabaseManager.kt`, `WorkoutRrRepository.kt`, `WorkoutPostProcessingCoordinator.kt`, `TrackerService.java`, `VehicleDrivingAlertManager.kt`, `VehicleDrivingAlertStateRepository.kt`, `VehicleDrivingAlertBanner.kt`, `TrackingTabsScreen.kt`, `TrackingTabsViewModel.kt`, `ControlTrackingViewModel.kt`, `MainActivityWithNavigation.kt`, 9× `strings_cockpit.xml`, SWE.2/SWE.3 docs), `121/121` PASS across 15 Tier-1/contract suites, `Rule 8.5` 360dp EN/DE/PL & Light/Dark/AMOLED PNG audit, and live `emulator-5554` smoke (`CRASH_LOG_LEN=0`). |
| `1.0.59` | 2026-11-29 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Stage 6 Bounce 1/5 heal: replaced blanket `DELETE FROM ExtremumValues` in `updateCroppedWorkoutSummary()` with non-destructive selective clear (`STALE_DERIVED_POWER_SENSORS` + `EF`/`Decoupling`) & upsert, extended `WorkoutCropExtremaRecomputer` to dynamically recompute all numeric `SensorType` columns (incl. `RADAR_*`, `W_PRIME_BAL` `MIN`/`END`, `PEDAL_*`, `TORQUE*`, `GROUND_CONTACT_TIME`), removed duplicate-`ACTION_STOP` anchor clear in `TrackerService`, passed captured `stoppingGeneration` into `endWorkout` with `FallbackUnmodified` feedback on mismatch, and explicitly documented global `Climbs.db` catalog & Aftermath cluster re-assignment scope. |
| `1.0.60` | 2026-11-30 | Lane 1 Author (`ATT-9837`, `--as agent1`) | `ATT-9837` | Stage 6 Bounce 2/5 heal: replaced single `AtomicReference` with generation-keyed `ConcurrentHashMap` in `VehicleDrivingStopTrimCoordinator` so `onSessionStarted(N+1)` preserves queued session `N` trim while isolating `N+1` and never wiping newer anchors (`FallbackUnmodified` emitted on unconsumed/stale drops), and added `emptyColumnSensors` cleanup in `WorkoutCropExtremaRecomputer`/`WorkoutRepository` to delete tail-only sensor extrema with `0` retained samples while preserving non-sample-column extrema. |
| `1.0.61` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Added `[Planned]` `REQ-WKO-042` (`.1`–`.5`, `SYSREQ-TRK-001`, `SYSREQ-TRK-006`) for `WorkoutSummaries.db` v35 `workout_pauses` schema, `WorkoutPauseRecorder` live persistence & crash recovery, shared hybrid `WorkoutPauseRepository` + `SampleGapPauseDetector` (reusing `ErtsPostWorkoutRecomputer`), inline/fullscreen Workout Detail map duration pills, tap callout card, persisted layer toggle, and 9-locale `strings_workout_details.xml` parity. |
| `1.0.62` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Gate 3 (`ATT-9945`) Rev 2 hardening on `[Planned]` `REQ-WKO-042` (`.1`–`.4`): added `ImportEngine.copyWorkoutPauses` incremental `.attbackup` merge parity, `mDbExecutor` self-dispatch + pre-return paused-tick capture + `workoutId`-guarded stop reset in `WorkoutPauseRecorder`, `cropWorkout` `-startSample.distanceTotalM` shift & `< 1 s` stub drop, strict `showTechnicalTracks` gating inside `TrackLayersMenuButton`, fullscreen `effectiveMapBottomPadding + 12.dp` callout clearance + `onMapClick`/`BackHandler` dismissal + `initialAutoShareSnapshot` suppression, and `MapMemoryTrimHelper` pill-cache eviction. |
| `1.0.63` | 2026-11-30 | Lane 1 Author (`ATT-9895`, `--as agent1`) | `ATT-9895` | Promoted `REQ-WKO-042` (`.1`–`.5`) to `[Verified]` following 100% PASS across targeted unit, migration, Compose UI, localization, and architecture contract suites (`0` Detekt issues on ATT-9895 code), live `emulator-5554` verification (`0` crashes, 8 PNGs audited via `read_file`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9895/`). |
| `1.0.64` | 2026-11-30 | Lane 2 Author (`ATT-9904`, `--as agent1`) | `ATT-9904` | Added and verified (`[Verified]`) `REQ-WKO-043` (`.1`–`.5`, `SYSREQ-TRK-006`) for Workout Details Pauses tab, pure-JVM pause statistics & 7-bucket quasi-logarithmic duration distribution (`<15s`..`>15m`), `v5| -> v6|` tab config migration, auto-hide when 0 pauses, chronological pause list, 9-locale `strings_workout_details.xml` parity, `105/105` targeted/contract PASS, and live `emulator-5554` EN/DE Light/Dark verification (`0` crashes, 5 live + 2 `360dp` PNGs audited via `read_file`). |
| `1.0.65` | 2026-11-30 | Lane 2 Author (`ATT-9943`, `--as agent1`) | `ATT-9943` | Added `[Planned]` `REQ-WKO-044` (`.1`–`.5`, `SYSREQ-TRK-001`, `SYSREQ-TRK-005`) for `TrackerService` Main-Thread SQLite offload & bounded `LIMIT 300` altitude scan, durable `PostProcessingPendingStore` (`SharedPreferences`, zero SQLite schema bump) + `isDraining` & armed-stage `false` surfacing, independent Stage 6 finalizer isolation & shared physiology helper preserving HR peak coordinates, `MultisportLapCoordinator` pre-guard & §2.5 encapsulation, and `VehicleDrivingAlertManager` / `VehicleDrivingStopTrimCoordinator` hardening. |
| `1.0.66` | 2026-11-30 | Lane 2 Author (`ATT-9943`, `--as agent1`) | `ATT-9943` | Gate 3 (`ATT-9962`) Rev 2 hardening on `[Planned]` `REQ-WKO-044` (`.1`–`.5`): dual-path `applyResumedState` offload, `mIsResumingState` 1-Hz seeding gate, `SampleClockSynchronizer.enqueueAfterInit` FIFO routing, immutable `resolvedStartUtc`, one-shot recovery + `markedInProcess` + corrupt/orphan/poison-pill (`MAX_RECOVERY_ATTEMPTS = 3`) eviction + `CancellationException` retention + orphaned-FGS cleanup, nullable `stopTrackingDispatcher`, monotonic `ttsGeneration`, lock-free `configureTts`/`speak`, and zero `WorkoutSamplesDatabaseManager` imports. |
| `1.0.67` | 2026-11-30 | Lane 2 Author (`ATT-9943`, `--as agent1`) | `ATT-9943` | Promoted `REQ-WKO-044` (`.1`–`.5`) to `[Verified]` following Stage 4/5 implementation (`TrackerService.java` `3,183/3,220`, `WorkoutRepository.kt` `5,090/5,117`, `MultisportLapCoordinator.kt` `760/800`, `WorkoutPostProcessingCoordinator.kt` `794/800`, `VehicleDrivingAlertManager.kt` `780/800`, `PostProcessingPendingStore.kt`, `MultisportLapSamplesRepositoryHelper.kt`, `VehicleDrivingAlertPlatformHelper.kt`, SWE.3 docs), `177/177` PASS across 18 targeted/contract suites (`0` Detekt issues, `0` new PMD issues), live `emulator-5554` smoke (`CRASH_LOG_LEN=0`, `ATT-9943_emulator_smoke.png` audited via `read_file`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-9943/`). |
| `1.0.68` | 2026-12-01 | Lane 3 Author (`ATT-9971`, `--as agent1`) | `ATT-9971` | Added `[Planned]` `REQ-HRV-055` (`.1`–`.5`, Derived SW-only extending `SYSREQ-TRK-012`) for Morning Check Bedtime & Wake-up sleep duration input (`-5m`/`[ HH:MM ]`/`+5m` steppers, M3 `TimePicker`, midnight wrap-around, smart morning defaults with cutoff/`>14h` fallback, Health Connect prefill with manual-edit guard, `MorningCheckSection` `TuningSegmentedButtonRow` mode toggle, `HrvReadiness.db` v3->v4 migration & symmetric cursor mapping, result/history range display, and 9-locale `strings_hrv.xml` parity). |
| `1.0.69` | 2026-12-01 | Lane 3 Author (`ATT-9971`, `--as agent1`) | `ATT-9971` | Gate 3 (`ATT-9975`) Rev 2 hardening on `[Planned]` `REQ-HRV-055` (`.2`–`.5`): hosted M3 `TimePicker` in `AppModalBottomSheet` (`design_guidelines.md §5.3/§5.8`), specified `Manual Edit > Hydrated Entry > HC Prefill > Smart Default` precedence, independent `tuningConfigFlow` + one-shot `lastSleepTimesFlow` + injectable `ioDispatcher`, non-binding hydration on HRV-bearing rows (`rmssdMs != null`), `DURATION_SLIDER` nulling + `coerceIn(180f, 720f)` + `setSleepDurationMinutes` legacy parity, `Math.floorMod` & `bed==wake -> 0` / `23:58 -> 00:00` edge rules, and multi-surface `Rule 8.5` visual inspection scope. |
| `1.0.70` | 2026-12-01 | Lane 3 Author (`ATT-9971`, `--as agent1`) | `ATT-9971` | Promoted `REQ-HRV-055` (`.1`–`.5`) to `[Verified]` following Stages 4–5 implementation (`MorningHrvSleepCoordinator.kt` extracted for Detekt hygiene), 158/158 passing Tier 1 unit/migration/UI/l10n/contract tests across 16 suites, 0 Detekt issues, `Rule 8.5` PNG audits (Light/Dark + `360dp` `de`/`pl` @ `1.3x`), and live `emulator-5554` verification (`CRASH_LOG_LEN=0`). |
| `1.0.71` | 2026-12-01 | Lane 2 Author (`ATT-9971`, `--as agent1`) | `ATT-9971` | Stage 6 Bounce 1/5 heal: gated `MorningHrvSleepCoordinator` smart defaults strictly on `SleepInputMode.BEDTIME_AND_WAKE` (preserving/restoring `SleepScheduleMath.DEFAULT_SLEEP_DURATION_MIN = 450` in `DURATION_SLIDER` mode across both flow emission orders), unified clamped slider header/thumb display + `Locale.getDefault()` fallback in `MorningHrvContextComponents.kt`, and replaced fire-and-forget `saveLastSleepTimes` launch in `MorningHrvCheckViewModel.saveStandaloneWellness()` with structured `withContext(ioDispatcher)`. |
| `1.0.72` | 2026-12-01 | Lane 3 Author (`ATT-9952`, `--as agent1`) | `ATT-9952` | Added and verified (`[Verified]`) `REQ-HRV-056` (`.1`–`.5`, Derived SW-only extending `SYSREQ-TRK-012`) for Fitness & Physiology Wellness tab, isolated `wellnessUiState`, `SingleChoiceSegmentedButtonRow` `7d/14d/28d` selector, settings-filtered pure-wellness 3-lane Canvas chart (Sleep Duration + 7.5h target, Subjective Ratings 1–5, responsive Quantified Alcohol `1..4+` & Context Tags strip) with `ChartGestureDisambiguator` tap/scrub readout, centralized `TTColor` tokens, 9-locale `strings_hrv.xml` parity, `60/60` targeted/contract PASS, `:app:detekt` `0` issues, `Rule 8.5` 360dp EN/DE/PL Light/Dark/AMOLED PNG audit, and live `emulator-5554` verification (`CRASH_COUNT=0`). |
| `1.0.73` | 2026-12-02 | Lane 1 Author (`ATT-9842`, `--as agent1`) | `ATT-9842` | Added and verified (`[Verified]`) `REQ-SPT-006` (`.1`–`.3`) and promoted `REQ-SPT-004` to `[Verified]` for deterministic `1080 × 1350` off-screen Canvas Athlete Passport PNG rendering (Dark Obsidian & Clean Light, centralized `TTColor` tokens, 12-month rhythm & circadian fallback, Metric/Imperial + `Locale.getDefault()`), `SportingJourneyShareSheet` (`AppModalBottomSheet`, `SingleChoiceSegmentedButtonRow`, Rule 73 stacked CTAs), `FileProvider` `shared_journey/` `image/png` + `ClipData` + `FLAG_GRANT_READ_URI_PERMISSION` dispatch with stale cache cleanup and `text/plain` fallback, 9-locale `strings_sporting_journey.xml` parity, `68/68` PASS, `:app:detekt` `0` issues, and live `emulator-5554` verification (`CRASH_LOG=<CLEAN>`). |
| `1.0.75` | 2026-12-02 | Lane 1 Author (`ATT-9841`, `--as agent1`) | `ATT-9841` | Promoted `REQ-SPT-003` to `[Verified]` and refined `REQ-SPT-005` (`.2`, `.4`, `.5`) for spacious 2-column Trophy Gallery (`SportingJourneyTrophyGallery.kt`), Canvas circular progress rings with Metric/Imperial remaining-delta captions, sport-adaptive + Race/Podium/Epic trophy evaluation (`SportingJourneyBadgeCatalog.kt`, `SportingJourneyBadgeQueries.kt`), exhaustive typed `SportingBadgeType` icon mapping fixing `human_power_plant`/`half_way_world`, 9-locale `strings_sporting_journey.xml` parity, `80/80` targeted/contract PASS, `:app:detekt` `0` issues, `Rule 8.5` `de`/`pl` `130%` `360.dp` PNG audits, and live `emulator-5554` verification (`CRASH_LOG=<CLEAN>`). |
| `1.0.76` | 2026-12-02 | Lane 1 Author (`ATT-9840`, `--as agent1`) | `ATT-9840` | Added and verified (`[Verified]`) `REQ-SPT-007` (`.1`–`.6`) for cross-database personal insights in My Sporting Journey (Official Race PRs/podiums & Epic spotlight + `RacesAndEpicsScreen` navigation, deterministic ISO week & daily consistency streaks, faithful gear companion & commute CO₂ impact at `160 g/km`, categorized climbs & `-30..55 °C` outdoor weather extremes in `°C`/`°F`, Canvas geographic footprint / Home Turf *Lieblingsorte* & *Lieblingsstrecke* + visual Explorer vs. Ritual bar, OOM-safe `LazyRow` photo memories strip, strict conditional omission, `REQ-PRO-050.1` allowlist preservation, 9-locale `strings_sporting_journey.xml` parity, `107/107` PASS, `:app:detekt` `0` issues, `13` PNGs inspected via `read_file`, and live `emulator-5554` verification `CRASH_LOG=<CLEAN>`). |
| `1.0.77` | 2026-12-02 | Lane 1 Author (`ATT-9839`, `--as agent1`) | `ATT-9839` | Added and verified (`[Verified]`) `REQ-SPT-008` (`.1`–`.4`) for three bespoke offline Jetpack Compose `Canvas` visualizations in My Sporting Journey (24-Hour Circadian Clock Dial with peak highlight & Dawn/Day/Dusk/Night split, context-aware 12-Month / Year-over-Year Rhythm bar chart with `SingleChoiceSegmentedButtonRow` toggle, Rule 69 bars & `ChartGestureDisambiguator` tap/scrub tooltip, and layered Alpine Elevation Silhouette with 5-tier auto-scaled landmarks, `MAX(ALTITUDE)` summit badge & `0 m` omission; `123/123` PASS across 18 suites, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files, `15` PNGs audited via `read_file`, and live `emulator-5554` verification `CRASH_LOG=<CLEAN>`). |
| `1.0.78` | 2026-12-03 | Lane 2 Author (`ATT-10003`, `--as agent1`) | `ATT-10003` | Refined `REQ-PER-032` (`.1`, `.2`, `.6`), `REQ-HRV-040`, `REQ-HRV-041`, and `REQ-HRV-055` (`[Implemented]`) for compact 1-line collapsible/dismissible protocol hint, collapsible 1-line posture/duration summary bringing Sleep & Wellness above the fold in `READY`, expanded 9-locale `(i)` `HrvInfoBottomSheet`, pinned live HRV bar during `STABILIZING`/`MEASURING` (wellness enabled) vs. preserved `MeasurementPacingCard` (HRV-only), explicit `hasUserEditedWellness` tracking, clean HRV+wellness single-row auto-merge, and resilient standalone wellness auto-save on cancel/failure/high-artifact/discard. |
| `1.0.79` | 2026-12-03 | Lane 2 Author (`ATT-10003`, `--as agent1`) | `ATT-10003` | Promoted `REQ-PER-032`, `REQ-HRV-040`, `REQ-HRV-041`, and `REQ-HRV-055` to `[Verified]` following `132/132` PASS across 11 targeted/UI/parity/contract suites, `:app:detekt` `0` issues, `MorningHrvCheckScreen.kt` `1,432/1,500` LoC & `TrainingApplication.java` `2,005/2,050` LoC, live `emulator-5554` DE Light & Dark verification (`CRASH_LOG_LEN=0`), and Rule 8.5 `read_file` visual audit of all 6 PNGs (compact above-the-fold `READY`, expanded posture/duration, scrolled below-the-fold, expanded `(i)` info sheet, Dark `READY`, and active `MEASURING` pinned live bar + confirmation banner). |
| `1.0.80` | 2026-12-03 | Lane 2 Author (`ATT-10012`, `--as agent1`) | `ATT-10012` | Aligned `REQ-HRV-056.1` (`[Verified]`): documented that *Wellness* remains immediately after *HRV & Readiness* while conditional *Power Curve (MMP)* sits at index `1` directly after *Body & Thresholds* (`resolveFitnessHubTabs`). |
| `1.0.81` | 2026-12-03 | Lane 3 Author (`ATT-10005`, `--as agent1`) | `ATT-10005` | Refined and verified (`[Verified]`) `REQ-HRV-040` and `REQ-HRV-041`: sorted Morning HRV History newest-first (`dateIso` desc, `timestampMs` desc) while preserving ascending oldest-to-newest `hrvTrendSeries`/`wellnessTrendSeries` charts; made `HrvHistoryEntryRow` clickable (Delete icon independent) with compact `HrvHistoryRatingsSummaryRow`; added `MorningHrvHistoryEditDialog.kt` (`AppModalBottomSheet`) reusing DRY `MorningWellnessInputFields` respecting Expert Settings toggles & `SleepInputMode`, HRV-only backfill defaults, read-only HRV preservation, in-place `updateEntry`, and reactive HRV/Wellness refresh (`81/81` targeted/UI/parity/contract PASS, `:app:detekt` `0` issues, `AthleteProfileScreen.kt` `1,813/1,975` LoC, live `emulator-5554` DE Light & Dark `CRASH_LOG_LEN=0`, 4 Rule 8.5 audited PNGs). |
| `1.0.82` | 2026-12-03 | Lane 3 Author (`ATT-10009`, `--as agent1`) | `ATT-10009` | Refined and verified (`[Verified]`) `REQ-HRV-040`, `REQ-HRV-041`, and `REQ-HRV-056.4`: unified all three `1..5` Morning Wellness scales to higher-is-better with Muscle Feel (`1 = Very sore .. 5 = Fresh`, default `5`), added zero-migration `HrvReadinessEntry` conversion helpers (`muscleFeel1To5`, `sorenessToMuscleFeel`, `muscleFeelToSoreness`, keeping `muscle_soreness_1_5` & DB v4 untouched), extended `MorningRatingSegmentedRow` with compact `labelSmall` left/right anchor captions across both Morning Check and Edit Dialog, projected `muscleFeel1To5` upward-is-better on Wellness Trend Graph & `HrvHistoryRatingsSummaryRow`, and updated Muscle Feel wording + 6 anchor strings across all 9 `values*/strings_hrv.xml` locales (`420/420` targeted/UI/parity/contract PASS, `:app:detekt` `0` issues, `0` new Kotlin warnings, live `emulator-5554` DE Light & Dark `CRASH_LOG_LEN=0`, 6 Rule 8.5 audited PNGs). |
| `1.0.83` | 2026-12-03 | Lane 3 Author (`ATT-9908`, `--as agent1`) | `ATT-9908` | Refined and verified (`[Verified]`) `REQ-PER-033.1`: promoted `HrvReadinessRepository.readinessMutationEvents` to a process-wide companion `MutableSharedFlow<Unit>` across all repository instances, serialized local SQLite reloads in `AthleteProfileViewModel` without blocking behind Health Connect IPC on mutations, excluded standalone wellness-only rows from `HrvReadinessTrendMath.resolveAvailablePostures()`, keyed `HrvReadinessTrendCard` `activeModality` on `series.sensorModality`, and auto-focused newly saved waking morning HRV readings (`posture != OVERNIGHT_WEARABLE`) so auto-saved morning HRV values immediately render on `HrvReadinessTrendCard` (`403/403` targeted/UI/contract PASS across 51 suites, `0` new Kotlin warnings, live `emulator-5554` Light & Dark `CRASH_LOG_LEN=0`). |
| `1.0.84` | 2026-12-03 | Lane 3 Author (`ATT-9909`, `--as agent1`) | `ATT-9909` | Refined and verified (`[Verified]`) `REQ-PER-033.3`, `REQ-PER-033.4`, and `REQ-PER-033.6`: extracted pure-Kotlin `HrvTrendXAxisGeometry` (`HrvReadinessTrendMath.computeXAxisGeometry`) positioning Day `D` training-load bars at half-day calendar offset `D + 0.5` between Day `D` and Day `D + 1` morning HRV points with trailing domain/pixel clearance on `D_last + 0.5`, single-day/multi-day-gap integrity, feature-aware scrub hit-testing (`findNearestPoint` + `scrubCursorX`), active load-bar highlighting, localized Day `D` training-load tooltip readout, measured non-overlapping X-axis date ticks, and responsive `FlowRow` controls/legend pills (`38/38` targeted/UI PASS, `0` Kotlin warnings on touched files, live `emulator-5554` EN/DE Light/Dark + active scrub `CRASH_LOG_LEN=0`, 4 Rule 8.5 audited PNGs). |
| `1.0.85` | 2026-12-03 | Lane 3 Author (`ATT-9910`, `--as agent1`) | `ATT-9910` | Refined and verified (`[Verified]`) `REQ-PER-033.6`: placed `Trainingsbelastung` on its own dedicated compact scaled-switch (`0.8f`) row below a full-width `ln(rMSSD) | rMSSD (ms)` segmented selector, added pure-Kotlin nice-step Y-axis tick generator `HrvReadinessTrendMath.computeYAxisSpec` guaranteeing strictly unique locale-formatted labels (2 decimals on narrow `ln(rMSSD)` spans `< 0.4`, clean nice steps across `ln(rMSSD)` & `rMSSD`), combined posture & provenance badges (`Sitzend` + `Optisches PPI`) into a single compact cohort `FlowRow`, replaced button-like legend pills with an understated passive inline `FlowRow` swatch+caption legend, and added subtle horizontal plot padding (`12.dp` base, `8%` sparse 2–3 day inset) preserving `ATT-9909` `D + 0.5` bar geometry (`42/42` targeted/UI PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files, live `emulator-5554` EN/DE Light/Dark + sparse 2-point narrow-span `CRASH_LOG_LEN=0`, 4 Rule 8.5 audited PNGs). |
| `1.0.86` | 2026-12-03 | Lane 3 Author (`ATT-9978`, `--as agent1`) | `ATT-9978` | Refined and verified (`[Verified]`) `REQ-HRV-054` (`.5`–`.8`): added `TAG_INJURED` and structured `Injured`/`Sick` metadata (`severity 1..3`, 10 body regions / 7 symptoms incl. `other`, RFC 3986 UTF-8 percent-escaped single-line note) inside existing `context_tags TEXT` (`DB_VERSION = 4`, zero migration, 100% legacy compatibility, zero HRV score formula impact), progressive-disclosure `StructuredContextTagDetailPanel` (`AnimatedVisibility`, `SingleChoiceSegmentedButtonRow` with `icon = {}`, `FlowRow` chips, shared with `MorningHrvHistoryEditDialog`), compact `HrvContextTagFormatter` readouts (`Injured (Moderate)` / `Sick (Mild)`), multi-day carry-over via `MorningHrvContextTagCoordinator`, and 9-locale `values*/strings_hrv.xml` parity (`125/125` targeted/UI/parity/contract PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files, live `emulator-5554` EN/DE Light/Dark `CRASH_LOG_LEN=0`, 6 Rule 8.5 audited PNGs). |
| `1.0.87` | 2026-12-04 | Lane 2 Author (`ATT-10042`, `--as agent1`) | `ATT-10042` | Added and verified (`[Verified]`) `REQ-HRV-057` (`.1`–`.4`, extending `REQ-PER-033`): propagated posture/modality-isolated `restingHrBpm` into `HrvTrendPoint`, added pure-Kotlin IQR-clamped integer nice-step secondary RHR Y-axis (`HrvReadinessTrendMath.computeRhrYAxisSpec`), extracted modular `HrvReadinessTrendCanvas.kt` with Day `D` dashed hollow-ring RHR overlay & right-hand `bpm` Y-axis synchronized with `pointerInput` hit-testing, wired persisted `KEY_HRV_TREND_SHOW_RESTING_HR` toggle (`SettingsDataStore` -> `AthleteProfileViewModel` -> `AthleteProfileScreen`), added localized scrub tooltip readout, passive inline legend swatch, dynamic 9-locale title (`hrv_readiness_trend_title_with_rhr`), and AMOLED preview (`58/58` targeted/UI/parity PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files, live `emulator-5554` toggle + cold-restart persistence `CRASH_LOG_LEN=0`, 9 Rule 8.5 audited PNGs). |
| `1.0.88` | 2026-12-04 | Lane 1 Author (`ATT-10017`, `--as agent1`) | `ATT-10017` | Refined and verified (`[Verified]`) `REQ-SPT-003`, `REQ-SPT-005` (`.4`, `.6`), and `REQ-SPT-006` (`.1`): added progressive multi-tier trophy levels across all 11 cumulative categories without card sprawl (`HALF_WAY_WORLD` `0.5× -> 1× "Around the World" -> 2× -> 3× -> 5× -> To the Moon 384,400 km`, `EVEREST_CLUB` `1×..100×`, `MILLION_CRANKS` `1M..50M`, `HUMAN_POWER_PLANT` `60..1,000 kWh`, `PIONEER_ATHLETE` `1..15 yr`, `DAWN_PATROL` `1..500`, `CONSISTENCY_STREAK` `12..104 wk`, `LOCAL_LEGEND` `10..250`, `RACE_COMPETITOR`/`PODIUM_TOP_TEN`/`EPIC_ADVENTURER` `1..50`), unlocked emblem next-tier progress rings + `Tier k/N` & `Max N/N` pills + detail card next-tier/maxed-out sections, multi-lap Equator progress bar parity across `SportingJourneyHeroSection.kt` and `SportingJourneyCardRenderer.kt`, and 9-locale `values*/strings_sporting_journey.xml` parity (`121/121` targeted/UI/parity/theme PASS, `:app:detekt` `0` issues, `12` Rule 8.5 audited PNGs incl. veteran Share PNGs & live `emulator-5554` `CRASH_LOG=<CLEAN>`). |
| `1.0.89` | 2026-12-05 | Lane 1 Author (`ATT-10096`, `--as agent1`) | `ATT-10096` | Refined and verified (`[Verified]`) `REQ-PER-032` (`.1`, `.2`, `.4`, `.6`) and `REQ-HRV-052` (`.1`, `.2`): added DataStore-hydration-guarded one-shot auto-start into `STABILIZING` on `RR_READY` in full HRV mode (strictly blocked in Pure Wellness Mode and never re-firing after Cancel/Discard/Completed/dropout), kept Posture & Duration editable during `STABILIZING` (dynamic countdown/segment update without reset, locking in `MEASURING`, `heightIn(min = 36.dp)` + `4.dp` padding fixing `pl` `360.dp @ 1.3x` overflow), extracted `MorningHrvUiState.kt` & `MorningHrvProgressBar.kt` (`UnifiedHrvProgressBar` Canvas multi-segment bar with centralized `TTColor.HrvStabilization*`/`HrvProgressTrack*`, zero M3 stop-dots, unified `75s`/`135s -> 0s` countdown across `PinnedLiveHrvBar` & `MeasurementPacingCard`), and added live 1-Hz `EXTENDING` ETA (`~Xs` via `N_target = 25 * A + 1`) with proportional amber third segment (`200/200` targeted/UI/parity/architecture PASS, `0` production Kotlin warnings, 9/9 locale parity, `Rule 8.5` PNG & live `emulator-5554` verification). |
| `1.0.90` | 2026-12-05 | Lane 2 Author (`ATT-10031`, `--as agent1`) | `ATT-10031` | Refined and verified (`[Verified]`) `REQ-WKO-040.2`: made `RaceDistancePreset` and `OfficialRaceResultFormCard` sport-specific (`Run`: `5K`/`10K`/`Half Marathon`/`Marathon`/`Custom`; `Bike`: `40 km TT`/`100 km`/`150 km`/`200 km`/`Custom`; `Other`: `5K`/`10K`/`Custom`), wired incompatible-preset reconciliation in `EditWorkoutViewModel.updateSportName` & legacy Bike row hydration preserving persisted distance text, added 9-locale cycling strings (`strings_race_results.xml`), verified `60/60` targeted unit/Compose UI/parity tests PASS (`0` warnings in touched files) and 10 live `emulator-5554` `de`/`en` PNGs (`CRASH_LOG=<EMPTY>`). |
| `1.0.91` | 2026-12-06 | Lane 3 Author (`ATT-10072`, `--as agent1`) | `ATT-10072` | Refined and verified (`[Verified]`) `REQ-HRV-057.3`: reclaimed wasted left/right horizontal whitespace on `HrvReadinessTrendCard` & `HrvReadinessTrendCanvas` (removed duplicate outer `16.dp` card margin, adopted compact `12.dp` inner content / `4.dp` canvas inset, tightened fontScale-aware `resolveHrvCanvasLeftPadDp`/`resolveHrvCanvasRightPadDp` shared between drawing and `pointerInput` hit-testing), and added subtle theme-aware Saturday–Sunday (`[Sat, Mon)`) weekend background shading (`computeHrvWeekendBands` + `TTColor.resolveChartWeekendBandColor` across Light/Dark/AMOLED) strictly behind gridlines, SWC corridor, load bars, and curves (`39/39` targeted unit/Compose UI PASS, `0` warnings on touched files, 8 `Rule 8.5` audited PNGs). |
| `1.0.92` | 2026-12-06 | Lane 1 Author (`ATT-10073`, `--as agent1`) | `ATT-10073` | Refined and verified (`[Verified]`) `REQ-WKO-041` (appended `REQ-WKO-041.6` with Chesterton's Fence audit preserving `REQ-WKO-041.1`–`.5` & manual Aftermath crop invariants) to defer live Stages 4–6 when `trimAnchor != null`, carry untainted Tier-1/Tier-2 `BANALServiceComm.getAuthoritativeBSportType()`, recompute post-trim auto-naming, route cluster matching (zero `hitCount` double-increment, skipping `applyInferredIdentity` when user already assigned a cluster), identity arbitration, commute/trainer classification, and milestone naming strictly on trimmed geometry (with unmodified fallback on trim failure), and live-refresh untouched fields, equipment dropdown sync, and geometry-triggered cluster suggestions in `EditWorkoutViewModel` without clobbering manual user edits (`127/127` PASS across 8 core suites, `0` warnings on touched files). |
| `1.0.93` | 2026-12-06 | Lane 3 Author (`ATT-10076`, `--as agent1`) | `ATT-10076` | Refined and verified (`[Verified]`) `REQ-SPT-005` (`.1`, `.6`) and `REQ-SPT-006` (`.1`): replaced Strava-like orange/amber editorial accents across `Color.kt` (`SportingJourneyPalette`, `JourneyPassport*`, removing dead orange `Vault*` tokens) and `AthletePassportShareCard` with aTrainingTracker's WCAG-calibrated Material 3 Blue identity (`LightPrimary #1464F4` Light, luminous Cobalt-Sky `#60A5FA` Dark/AMOLED, crisp blue containers, distinct non-orange Electric Violet `powerAccent`, muted baseline rhythm bars for peak-bar contrast), replaced `"%1$d Year in Sport"` / localized `"Sportjahr"` equivalents and renamed `sporting_journey_subtitle_wrapped` -> `sporting_journey_subtitle_year` across all 9 `values*/strings_sporting_journey.xml` locales + `SportingJourneyCardRenderer.kt` fallback with authentic `"Training Review"` phrasing, and aligned EN `"Dark"` / `"Light"` theme toggle labels (`131/131` PASS across 19 suites incl. `ThemeColorCentralizationAuditTest` & `TranslationParityTest`, `:app:detekt` `0` issues, `11` Rule 8.5 audited PNGs). |
| `1.0.94` | 2026-12-06 | Lane 3 Author (`ATT-10077`, `--as agent1`) | `ATT-10077` | Added and verified (`[Verified]`) `REQ-SPT-009` (`.1`–`.3`) for non-gamified Technical Sensor Telemetry (`SportingJourneyTelemetrySection.kt`: `ANT+`/`BLE`/`ATT-Fused` protocol mix, average sensors/session, multi-sensor fidelity, per-channel `HR`/`Power`/`Cadence`/`Barometer`/`Radar` coverage bars, Radar approaching vehicle count & max approach speed) and Longitudinal Physiology Evolution (`SportingJourneyPhysiologySection.kt`: Morning HRV RMSSD & Resting HR baselines/deltas filtering `> 5%` artifact rows, Aerobic Efficiency `EF` Power/Speed reusing `PowerPhysiologyCalculator`, Cardio/Output baselines in Metric/Imperial, and interactive Compose `Canvas` trend chart with IQR outlier-resilient Y-axis bounds, `SingleChoiceSegmentedButtonRow(icon = {})`, and `ChartGestureDisambiguator` vertical-scroll safety), strictly on `Dispatchers.IO` with zero schema migrations, `REQ-PRO-050.1` DB isolation in `SportingJourneyRepository.kt`, aTrainingTracker Blue identity, `9/9` locale parity (`strings_sporting_journey.xml`), `153/153` PASS across 22 suites, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files, and `10/10` Rule 8.5 audited PNGs (Light, Dark, AMOLED Imperial, `de`/`pl` `130%` `360.dp`). |
| `1.0.95` | 2026-12-06 | Lane 1 Author (`ATT-10074`, `--as agent1`) | `ATT-10074` | Refined and verified (`[Verified]`) `REQ-WKO-041` (appended `REQ-WKO-041.7`) to immediately re-fit `PathPreviewMap` (Google Maps Lite Mode `syncPreviewCameraPosition` / dimension-explicit clamped `applyPreviewBoundsToMap` without the stale `zoom == 0f` lock, and Offline OSM `OfflineOsmPathMapContent` / `OfflineOsmPreviewCanvas`) in-place when async post-trim updates shrink `resolvedBounds`, and recompute `START`, `END`, `LINE_DISTANCE_m` `MAX`/`END` (`apex`), and `BOUND_*` strictly from valid non-Null-Island retained coordinates in `WorkoutCropExtremaRecomputer.computeRetainedGeoExtrema()` / `WorkoutRepository.cropWorkout()` even when sample `0` and/or `endIndex` have `latLng == null` (`53/53` PASS across 7 core suites, `:app:detekt` `0` issues, `Rule 8.5` Before/After PNG audited). |
| `1.0.96` | 2026-12-07 | Lane 3 Author (`ATT-10123`, `--as agent1`) | `ATT-10123` | Corrective Change History entry & version bump for `ATT-10004` (`3ab77399`), which refined `[Verified]` `REQ-PER-032` (adaptive morning HRV auto-extension) at `1.0.80` without an immediate header bump (`REQ-PRO-120.2`, KW49 audit `C49-02`). |
| `1.0.97` | 2026-12-07 | Lane 3 Author (`ATT-10165`, `--as agent1`) | `ATT-10165` | Refined and verified (`[Verified]`) `REQ-PER-032` (`.1`, `.2`, `.6`): fixed-height 2-row + progress bar `PinnedLiveHrvBar` with inline `Cancel`/`Finish now` and in-place amber/error warning/dropout overrides, persistent locked 1-line `CollapsiblePostureDurationCard` across `MEASURING`/`EXTENDING` (auto-collapsing from `STABILIZING`), below-wellness placement of active multi-line warnings and `WellnessAutoSavedBanner`, and 9-locale parity at `360.dp @ 1.0x/1.3x` (`193/193` targeted HRV + `TranslationParityTest` PASS, `0` production Kotlin warnings, 3 `Rule 8.5` audited PNGs). |
| `1.0.98` | 2026-12-08 | Lane 3 Author (`ATT-10325`, `--as agent1`) | `ATT-10325` | Refined and verified (`[Verified]`) `REQ-PER-032` (`.1`, `.6`): moved active Morning HRV info/warning block into a dedicated font-scale-aware constant-height `ActiveMeasurementInfoSlot` (`92.dp @ 1.0x`, `133.8.dp @ 1.3x`, `includeFontPadding = false`) directly above `MorningWellnessSection` (removing duplicated below-the-fold active warning banners) with `0 dp` (`<= 2.dp`) vertical shift across all 8 active states and 9-locale parity (`193/193` targeted HRV + `TranslationParityTest` PASS, `0` Kotlin warnings in `ui/hrv/`, live `emulator-5554` `CRASH_LOG_LEN=0`, 4 `Rule 8.5` audited PNGs). |
| `1.0.99` | 2026-12-08 | Lane 3 Author (`ATT-10311`, `--as agent1`) | `ATT-10311` | Refined and verified (`[Verified]`) `REQ-PER-035` (`.4`), `REQ-PER-036` (`.3`, `.5`), and `REQ-PER-037` (`.2`, `.4`): slow-to-fast `speedMps` Pace X-axis auto-scaling & running floor (`±0.25 m/s`, min span `0.8 m/s`, Metric/Imperial `PaceFormatter`), HR/Power domain padding (`±5/15 bpm`, `±10/25 W`), hoisted synchronized `selectedMode`/`onSelectMode` in `WorkoutDetailTabbedContent.kt` with unified default across `HrvAlpha1ScatterCard` & `HrvThresholdSummaryCard`, aligned physiological slope/`R² >= 0.10`/$\alpha_1$-span/extrapolation gating, dynamic modality-aware scatter & Zone Comparison subtitles/visibility/labels, `ATT-9625`-aligned HR zone tooltip, 9-locale string hygiene (`>5%`, `de` `"Frischefenster"`, `pl` `"świeże okno 10–60 min"`, `de` non-splitting `"DFA-α1-Schwellenwerte"`), unbroken `(α1 = 0.75)`/`(α1 = 0.50)` tiles, and `FlowRow` confidence & zone-delta rows (`70/70` targeted/UI/parity/contract PASS, `:app:detekt` `0` issues, 5 `Rule 8.5` audited Light/Dark/AMOLED `en`/`de`/`pl` PNGs). |
| `1.0.100` | 2026-12-09 | Lane 2 Author (`ATT-10309`, `--as agent1`) | `ATT-10309` | Refined and verified (`[Verified]`) `REQ-PER-038` (`.1`–`.6`) with two-tier duration regimes (`>= 70 min` `15–45m` vs. `>60m` `>= 10 min` matched unchanged; `40–70 min` `10–25m` vs. non-overlapping final `15m` `>= 5 min` matched; `< 40 min` suppressed), structured regime/window metadata, decoupling classification badge (`Stable < 10%`, `Moderate Drift 10–20%`, `High Drift > 20%` using WCAG amber/error tokens), dynamic localized headers & descriptions, unit-aware `PaceFormatter` running reference intensity (`min/km` Metric, `min/mile` Imperial; `W` cycling), and 9-locale `strings_hrv.xml` parity (`34/34` targeted/UI/parity PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on modified files, 5 `Rule 8.5` audited Light/Dark/AMOLED `en`/`de`/`pl` PNGs). |
| `1.0.102` | 2026-12-10 | Lane 3 Author (`ATT-10349`, `--as agent1`) | `ATT-10349` | Refined and verified (`[Verified]`) `REQ-PER-032` (`.1`, `.2`, `.6`): unified `!isPureWellnessMode && enableMorningSleepAndWellness` onto one persistent `UnifiedPinnedMorningHrvScaffoldBody` with constant-height 5-phase `PinnedLiveHrvBar` (`READY`..`COMPLETED`, `0 dp` height variance), `READY` sensor states in fixed-height `ActiveMeasurementInfoSlot`, continuous `CompactWakingProtocolHint` + `CollapsiblePostureDurationCard` (locked in `MEASURING`/`EXTENDING`/`COMPLETED`), synchronous viewport-anchored `Δheight` scroll compensation (`onGloballyPositioned` + pre-clamp `lastStableScrollPx`, `<= 2.dp` wellness stability & text-field focus retention across `READY -> STABILIZING -> MEASURING -> EXTENDING -> COMPLETED -> READY`, natural top `ReadinessResultCard` when unscrolled), Pure Wellness & HRV-only modes unchanged, and 9-locale parity (`200/200` targeted HRV + `TranslationParityTest` PASS, `0` Kotlin warnings in `ui/hrv/`, live `emulator-5554` `CRASH_LOG_LEN=0`, 5 `Rule 8.5` audited PNGs). |
| `1.0.103` | 2026-12-10 | Lane 3 Author (`ATT-10351`, `--as agent1`) | `ATT-10351` | Refined and verified (`[Verified]`) `REQ-PER-038` (`.1`, `.2`, `.3`, `.4`, `.6`): single-pass pre-simplification HRV telemetry extraction (`WorkoutRepository.loadWorkoutDetailTelemetry` -> `TrackOnMapAftermathViewModel` -> all 5 `TrackOnMapScreen` hosts -> `WorkoutDetailTabbedContent` -> `HrvAlpha1ScatterCard`, `HrvThresholdSummaryCard`, `HrvDurabilityCard`), precomputed full-resolution `HrvDurabilityResult` (covering non-GPS rows and persisted-summary `referenceIntensity`/`slices`), uniformly time-sampled `hrvTelemetryPath <= 800`, and per-sample `dt` integration with `MAX_SAMPLE_DT_SEC = 30 s` pause-gap capping + `dt`-weighted median/means (`116/116` PASS across 12 targeted/UI/contract suites, `:app:detekt` `0` issues, `Rule 8.5` PNG audited via `read_file`). |
| `1.0.104` | 2026-12-11 | Lane 3 Author (`ATT-10431`, `--as agent1`) | `ATT-10431` | Aligned `REQ-HRV-056.1` (`[Verified]`): documented Wellness placement immediately after *HRV & Readiness* within the new daily-workflow tab sequence `[PMC (if enabled), HRV & Readiness, Wellness, Body & Thresholds, MMP (if benchmarks), Cardio-Power (if enabled)]` and aligned `REQ-HRV-056` with `REQ-PRO-161` Q1–Q5 single-`SHALL` atomicity. |
| `1.0.105` | 2026-12-11 | Lane 2 Author (`ATT-10430`, `--as agent1`) | `ATT-10430` | Added and verified (`[Verified]`) `REQ-HRV-058` (`.1`–`.4`, `SYSREQ-TRK-012`) for semantic Athlete Profile `"hrv"` tab routing and direct post-flush navigation to **HRV & Readiness** when tapping **Done** on Morning HRV Check (popping Morning HRV off backstack, surviving `ATT-10431` `hasLoadedTuningConfig` PMC-prepend hydration without snapping back to `PMC`, and preserving Back/Discard/Pure Wellness flows). |
| `1.0.106` | 2026-12-11 | Lane 1 Author (`ATT-10448`, `--as agent1`) | `ATT-10448` | Added and verified (`[Verified]`) `REQ-HRV-059` (`.1`–`.3`, SWE-derived) for prominent full-width M3 **Done** (`Fertig`) CTAs directly below `ReadinessResultCard` (**Messergebnis**) and at the bottom of **Morning Sleep & Wellness** in unified Morning HRV Check while preserving `PinnedLiveHrvBar`, scroll stability, post-flush `onDoneClicked` dispatch, and unsaved warning emphasis (`104/104` targeted/UI/contract PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on touched production files, live `emulator-5554` `CRASHES=NONE`, 4 `Rule 8.5` audited PNGs). |
| `1.0.107` | 2026-12-11 | Lane 3 Author (`ATT-10190`, `--as agent1`) | `ATT-10190` | Refined `REQ-SPT-005.4` (`[Verified]`): omitted the `/Y` maximum tier denominator in Trophy Gallery tier pills (`Tier k` / `Stufe k` and `Max · Tier k` / `Max · Stufe k`) and `Highest tier mastered` across all 9 locales (`strings_sporting_journey.xml`), and aligned `REQ-SPT-005` with `REQ-PRO-161` Q1–Q5 atomicity. |
| `1.0.108` | 2026-12-13 | Lane 3 Author (`ATT-10472`, `--as agent1`) | `ATT-10472` | Refined and verified (`[Verified]`) `REQ-HRV-049.2`: conditioned Morning HRV optical guidance copy in `OpticalPpiGuidanceCard` and `ActiveMeasurementInfoSlot` on `MorningHrvUiState.hasEcgBaselineHistory` (backed by O(1) `HrvReadinessDatabaseManager.hasEcgMorningHrvHistory()` / `HrvReadinessRepository.hasEcgMorningHrvHistory()` excluding wellness-only `rmssd_ms IS NULL/<= 0` and `OVERNIGHT_WEARABLE` rows, reactive via `readinessMutationEvents`), added `Modifier.fillMaxWidth()` to `ActiveMeasurementInfoSlotContent` text nodes, omitted separate-optical-baseline/ECG-trend wording for optical-only users across all 9 locales (`strings_hrv.xml`), verified `110/110` targeted unit/Compose UI/localization tests PASS (`0` Kotlin warnings on touched files), and audited `en` Light/Dark + `de` `360.dp` Rule 8.5 PNGs via `read_file`. |
| `1.0.109` | 2026-12-14 | Lane 1 Author (`ATT-10473`, `--as agent1`) | `ATT-10473` | Refined and verified (`[Verified]`) `REQ-SPT-007.5`: replaced 120-point linear scatter footprint with all-workout distance-adaptive clustering (`SportingJourneySpatialQueries`, zero dropped outliers across `2,500+` local + `9,420 km` trip), Home/median-centroid anchor, true max-radius header pill, square 1:1 logarithmic Polar Compass Canvas (`SportingJourneyPolarRadarCanvas`, `SportingJourneyPolarRadarMath`), `◀`/`▶` stepper readout (`OpenInNew` workout drill-down), *Heimrevier-Spektrum* bar + interactive 2×2 zone chips (hiding empty outer zones, zero wrapping at `360.dp @ 130%`), *Lieblingsstrecke* `NavRoutes.locations(clusterId)` cluster navigation (`SportingJourneyScreen`, `ATrainingTrackerApp`), and 9-locale parity (`65/65` targeted/UI/parity/theme/architecture PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files, 5 `Rule 8.5` PNGs audited via `read_file`). |
| `1.0.110` | 2026-12-14 | Lane 3 Author (`ATT-10484`, `--as agent1`) | `ATT-10484` | Refined and verified (`[Verified]`) `REQ-PER-044` (added `REQ-PER-044.6` and aligned `.1`–`.5` with `REQ-PRO-161` Q1–Q5 atomicity) to display a compact non-interactive single-source sensor attribution pill (`SingleSourceAttributionPill` + `LocalSingleSourceNames` in `TelemetryOverlayComponents.kt`, `FlowRow` in `ChartHeaderRow`, read by `TelemetryMetricGraph.kt`/`ElevationProfile.kt`, provided by all 5 Aftermath detail hosts) when exactly 1 named source exists (`WorkoutMultiSourceSampleDiscovery.resolveSingleSourceName`/`discoverSingleSourceNames`/`resolveSingleSourceNames`) while preserving `0`-source omission and `>= 2`-source interactive overlays (`94/94` PASS across 10 targeted suites, 9/9 locales, all 4 LoC ceilings intact, live `emulator-5554` `APP_PID=6426` `CRASH_LOG_LEN=0`, 3 `Rule 8.5` PNGs audited via `read_file`). |
| `1.0.111` | 2026-12-15 | Lane 2 Author (`ATT-10581`, `--as agent1`) | `ATT-10581` | Extended and verified (`[Verified]`) `REQ-PER-044` (`.2`, `.3`, `.6`) for `HRV_DFA_A1` and `HRV_RMSSD` single-source attribution (`[● Polar H10]`) and multi-source overlay discovery (`OVERLAY_SENSOR_MAPPINGS` + `TelemetryChartStack` `overlaySeries`/`unit` forwarding; `38/38` PASS across `WorkoutMultiSourceSampleDiscoveryTest` `5/5`, `WorkoutRepositoryTelemetryTest` `23/23`, `SingleSourceAttributionUiTest` `10/10`; `Rule 8.5` PNG audited via `read_file`). |
| `1.0.112` | 2026-12-16 | Lane 3 Author (`ATT-10559`, `--as agent1`) | `ATT-10559` | Added `[Planned]` `REQ-WKO-045` (`.1`–`.3`, `REQ-PRO-161` `Q1`–`Q5` compliant, refining `REQ-WKO-042.3` with Chesterton's Fence preserving `ErtsPostWorkoutRecomputer` / `REQ-FIL-045.1`) for cadence- and movement-aware retroactive pause filtering on sparse/smart-recorded GPX/FIT/TCX sample streams (`N/A - 0 string changes`). |
| `1.0.113` | 2026-12-16 | Lane 3 Author (`ATT-10559`, `--as agent1`) | `ATT-10559` | Promoted `REQ-WKO-045` (`.1`–`.3`) to `[Verified]` following implementation in `SampleGapPauseDetector.kt`, `24/24` targeted unit tests PASS (`WorkoutPauseModelsAndDetectorTest` `12/12`, `WorkoutPauseStatisticsTest` `6/6`, `WorkoutPauseRepositoryTest` `6/6`, `0` compiler warnings on modified files), and `N/A - 0 string changes`. |
| `1.0.114` | 2026-12-16 | Lane 1 Author (`ATT-10558`, `--as agent1`) | `ATT-10558` | Refined and verified (`[Verified]`) `REQ-SPT-007.5`: captured exact reverse-chronological per-cluster `workoutIds` (`SportingJourneyInsightModels`, `SportingJourneySpatialQueries`), added `workoutIds`/`workoutIdsLabel` filter dimension with JSON round-trip & single-line dismissible M3 chip (`WorkoutFilterCriteria`, `ActiveFilterChipsRow`, `RemovableFilterChip`), branched Polar Radar readout drill-down (`1×` single workout detail via `OpenInNew` vs `> 1×` filtered Workouts list via `FormatListBulleted` & `NavRoutes.workouts(pushed = true)` in `SportingJourneyPolarRadarCanvas`, `SportingJourneyHomeTurfSection`, `SportingJourneyScreen`, `ATrainingTrackerApp`), and 9-locale parity (`70/70` targeted/UI/ViewModel/parity/theme/contract PASS, `:app:detekt` `0` issues, `0` Kotlin warnings on touched files, 6 `Rule 8.5` PNGs audited via `read_file`). |
| `1.0.115` | 2026-12-16 | Lane 1 Author (`ATT-10551`, `--as agent1`) | `ATT-10551` | Refined `REQ-RAD-005` (`.1`, `.2.1`–`.2.3`, `.3`, `[Planned]`, `REQ-PRO-161` `Q1`–`Q5` compliant, with Chesterton's Fence audit) for event-based `highThreatPassCount` (`radarApproachSpeedMps >= 15.0 m/s` per overtake increment), `0.0..4.0 m` plausible passing clearance filtering, and spike-resistant peak speed aggregation (`N/A - 0 string changes`). |
| `1.0.116` | 2026-12-16 | Lane 1 Author (`ATT-10551`, `--as agent1`) | `ATT-10551` | Promoted `REQ-RAD-005` (`.1`, `.2.1`–`.2.3`, `.3`) to `[Verified]` (`RadarTrafficSummaryCalculatorTest 3/3`, `RadarTrafficSummaryTest 6/6`, `WorkoutRepositoryTelemetryTest 24/24` within `153/153` Tier-1 PASS; `:app:detekt` `0` issues; `workout_repository.md` SWE.3 synced; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10551/`; `N/A - 0 string changes`). |
| `1.0.117` | 2026-12-16 | Lane 3 Author (`ATT-10445`, `--as agent1`) | `ATT-10445` | Restructured shard to Wave 2 feature-structured Q1–Q5 specification (`REQ-PRO-161`, `docs/coding_standards.md` §5.14): organized all `92` requirements into `7` functional capability sections + Section `8` Traceability Archive (`REQ-PER-020` marked `[Superseded]` by `REQ-PER-056` / `ATT-8131` following `PeriodSummaries.db` decommissioning); backfilled all `30` missing `- **Description**:` blocks (`REQ-PER-007..036`) grounded in `app/src/main/`; decomposed multi-`SHALL` blocks into atomic single-`SHALL` sub-requirements with zero `MUST`/implementation/process/unverifiable leakage inside normative descriptions; preserved `100%` of `REQ-*` IDs, `Tests`, and `System Requirement(s)` links within `< 4,000` lines. |
| `1.0.118` | 2026-12-16 | Lane 2 Author (`ATT-10229`, `--as agent1`) | `ATT-10229` | Refined `REQ-PER-037` (`[Planned]`, `.1`/`.3`/`.7`): enforced `[50, 600]` W FTP range in `comparePowerZones()`, added `currentWorkoutId` + timestamp-fallback deduplication in `evaluateConsensusGate()` and `evaluateHrConsensusGate()`, and wired authentic historical workout IDs and timestamps from `WorkoutDetailTabbedContent`, `HrvThresholdSummaryCard`, and `TrackOnMapAftermathViewModel` (`N/A - 0 string changes`). |
| `1.0.119` | 2026-12-16 | Lane 2 Author (`ATT-10229`, `--as agent1`) | `ATT-10229` | Promoted `REQ-PER-037` to `[Verified]` following Tier-1 verification (`200/200 PASS` across `26` targeted suites incl. `HrvZoneComparisonMathTest` `22/22`, `HrvThresholdSummaryCardTest` `12/12`, `HrvThresholdSummaryCardNonFiniteUiTest` `1/1`, `TrackOnMapAftermathViewModelTest` `16/16`, `0` new production warnings), live `emulator-5554` verification (`APP_PID=12473`, `CRASH_LOG_LINES=0`), and SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10229/`. |
| `1.0.120` | 2026-12-20 | Lane 3 Author (`ATT-10634`, `--as agent1`) | `ATT-10634` | Refined `REQ-SPT-007.5` (`[Planned]`, `REQ-PRO-161` Q1–Q5 compliant): group Polar Radar footprint bubbles primarily by linked *Lieblingsstrecken* (`RouteClusters`, authoritative name, solid bubbles, `Route` readout metadata) while clustering unlinked/orphaned workouts separately by distance-adaptive radii (hollow ring bubbles, `Unlinked` readout metadata) with interactive 2-column `Favorite Routes` / `Unlinked` source filter chips composing with *Heimrevier-Spektrum* zone chips (`SportingJourneyPolarRadarControls.kt`, 9-locale parity). |
| `1.0.121` | 2026-12-20 | Lane 3 Author (`ATT-10634`, `--as agent1`) | `ATT-10634` | Promoted `REQ-SPT-007` (`REQ-SPT-007.5`) to `[Verified]` following RouteCluster-first grouping & separate unlinked clustering (`SportingJourneyInsightModels.kt`, `SportingJourneySpatialQueries.kt`, `SportingJourneyRepository.kt` batch `loadClusterMetaMap`), solid-vs-hollow Polar Radar rendering & `TextAutoSize`-hardened 2-column Source Legend/Filter row (`SportingJourneyPolarRadarCanvas.kt`, `SportingJourneyPolarRadarControls.kt`), 9-locale `strings_sporting_journey.xml` parity, `52/52` Tier-1 targeted tests PASS across 7 suites (`0` warnings), 5 `Rule 8.5` Light/Dark/AMOLED/`de`/`pl` `130%` `360.dp` PNGs audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10634/`). |
| `1.0.122` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Refined `REQ-RAD-005` (`.1`, `.2.1`, `.3`, `[Planned]`, `REQ-PRO-161` `Q1`–`Q5` compliant) to distinguish radar-present `0`-overtake rides from non-radar workouts across `WorkoutRepository.hasRadarData`, `WorkoutDataMapper.resolveRadarTrafficSummary`, `RadarTrafficSummaryCalculator`, and `RadarTrafficSummaryCard` (`N/A - 0 string changes`). |
| `1.0.123` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Promoted `REQ-RAD-005` (`.1`, `.2.1`–`.2.3`, `.3`) to `[Verified]` (`78/78` Tier-1 targeted tests PASS across 9 suites incl. `RadarTrafficSummaryCalculatorTest 6/6`, `RadarTrafficSummaryTest 8/8`, `RadarTrafficSummaryCardTest 13/13`, `RadarTrafficSummaryFormatterTest 7/7`, `WorkoutRepositoryTelemetryTest 26/26`, `StravaUploaderRadarSummaryTest 7/7`; DE `360.dp` `100%`/`130%` Light/Dark `Rule 8.5` PNG audited via `read_file`; `workout_repository.md` SWE.3 synced; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10732/`; `N/A - 0 string changes`). |
| `1.0.124` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Stage 6 Bounce 1/5 heal on `REQ-RAD-005.1`: tightened `WorkoutRepository.hasRadarData()` to require at least one non-`NULL` finite value across all 6 `RADAR_PRESENCE_COLUMNS` (rejecting empty tables and pre-created all-`NULL` radar columns on non-radar workouts) and removed redundant `cursor != null` check. |
| `1.0.125` | 2026-12-22 | Lane 2 Author (`ATT-10834`, `--as agent1`) | `ATT-10834` | Refined `REQ-PER-034.3` and `REQ-PER-044.2`/`.6` (`[Planned]`, `REQ-PRO-161` Q1–Q5 compliant) to recompute existing virtual `HRV_* (HRV metrics)` composite columns alongside primary `HRV_*` / H10 columns without fabricating absent columns or overwriting non-H10 physical sensors, and to suppress the redundant virtual `HRV metrics` series in `WorkoutMultiSourceSampleDiscovery` when primary `HRV_*` or a real physical HRV source exists (`N/A - 0 string changes`). |
| `1.0.126` | 2026-12-22 | Lane 2 Author (`ATT-10834`, `--as agent1`) | `ATT-10834` | Promoted `REQ-PER-034` (`REQ-PER-034.3`) and `REQ-PER-044` (`REQ-PER-044.2`/`.6`) to `[Verified]` (`79/79` targeted unit/UI/contract PASS across 6 suites, `:app:detekt` `0` issues, `0` production compiler warnings, `Rule 8.5` PNG audited via `read_file`). |
| `1.0.127` | 2026-12-23 | Lane 2 Author (`ATT-10733`, `--as agent1`) | `ATT-10733` | Refined `REQ-WKO-040.2` (`[Planned]`, with Chesterton's Fence audit): adopt shared numeric segmented `HH:MM:SS` `DurationInput` in `OfficialRaceResultFormCard` with auto-advance, backspace segment navigation, blank `< 1h` hours, smart paste, `MM/SS < 60` & non-zero validation, untouched sub-second preservation, tracked/clear hydration sync, and `360dp @ 1.3x` responsive layout (`N/A - 0 string changes`). |
| `1.0.128` | 2026-12-23 | Lane 2 Author (`ATT-10733`, `--as agent1`) | `ATT-10733` | Promoted `REQ-WKO-040` (`REQ-WKO-040.2`) to `[Verified]` following `53/53` targeted tests PASS across 7 suites (`DurationInputTest` `6/6`, `OfficialRaceResultUiTest` `7/7`, `RaceResultFormStateTest` `9/9`, `EditWorkoutRaceResultViewModelTest` `7/7`, `ManualRaceEntryTest` `8/8`, `ManualRaceEntryUiTest` `9/9`, `TriathlonRaceUiTest` `7/7`), `:app:detekt` `0` issues, `0` touched warnings, `Rule 8.5` `read_file` visual verification, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10733/`). |
| `1.0.129` | 2026-12-23 | Lane 1 Author (`ATT-10871`, `--as agent1`) | `ATT-10871` | Added `[Planned]` `REQ-WKO-046` (`.1`–`.3`, Derived SW-only refining `REQ-UI-159` under `SYSREQ-TRK-006`) for Workout List top-anchored `DATE` prepend retention (`WorkoutTabsScreen.kt`), post-tracking `EditWorkoutScreen` close scroll-to-top (`WorkoutSummariesTabbedScreen.kt`), and manual mid-list edit scroll preservation (`N/A - 0 string changes`). |
| `1.0.130` | 2026-12-23 | Lane 1 Author (`ATT-10871`, `--as agent1`) | `ATT-10871` | Promoted `REQ-WKO-046` (`.1`–`.3`) to `[Verified]` following implementation in `WorkoutTabsScreen.kt` (`405` LoC) & `WorkoutSummariesTabbedScreen.kt` (`540` LoC), `19/19` targeted Robolectric Compose UI tests PASS across 4 suites (`0` warnings on touched files), `Rule 8.5` PNG & live `emulator-5554` (`PID=16995`, `CRASH_LOG=0`) verification, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10871/`). |
| `1.0.131` | 2026-12-23 | Lane 1 Author (`ATT-10870`, `--as agent1`) | `ATT-10870` | Refined `REQ-WKO-039` (`REQ-WKO-039.1`, `[Planned]`, with 4-field Chesterton's Fence Audit): switched ACWR to standard `7d/28d` EWMA (`CHRONIC_ACWR_TAU_DAYS = 28.0`), raised chronic gate to `MIN_CHRONIC_LOAD_FOR_ACWR = 20.0`, and exposed `chronicLoad28d`, `rawAcwr` (`C28 > 0.5`), and `currentChronicLoad28d` while keeping Banister `CTL(42d)`/`ATL(7d)`/`TSB`, Gabbett zone cutoffs, and Tier-4 RPE-to-TSS untouched. |
| `1.0.132` | 2026-12-23 | Lane 1 Author (`ATT-10870`, `--as agent1`) | `ATT-10870` | Promoted `REQ-WKO-039` (`REQ-WKO-039.1`, symmetric with `TST-WKO-039` `v1.0.144`) to `[Verified]` following `PowerPhysiologyCalculatorTest` (`22/22` PASS within `78/78` targeted Tier-1 PASS across 6 suites), `:app:detekt` `0` issues, `0` touched compiler warnings, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10870/`). |
| `1.0.133` | 2026-12-23 | Lane 3 Author (`ATT-10896`, `--as agent1`) | `ATT-10896` | Added `[Planned]` `REQ-WKO-047` (`.1`–`.4`, Derived SW-only refining `REQ-UI-401`/`REQ-UI-402`/`REQ-UI-424` under `SYSREQ-TRK-006`) for structured 4-tier multi-sport Training Load + secondary HR resolution, sport/date-specific threshold hydration in `BatchMetadataLoader`/`WorkoutDataMapper`, unified `WorkoutDetails` + `WorkoutSummaryCompact` display, and 9-locale parity. |
| `1.0.134` | 2026-12-24 | Lane 3 Author (`ATT-10896`, `--as agent1`) | `ATT-10896` | Promoted `REQ-WKO-047` (`.1`–`.4`, symmetric with `TST-WKO-047` `v1.0.146`) to `[Verified]` following `88/88` targeted unit, Compose UI & `TranslationParityTest` PASS across 10 suites, `Rule 8.5` PNG audit (`en`/`de`/`pl`, Light/Dark, `360.dp @ 130%`), and live `emulator-5554` verification (`APP_PID=3863`, `CRASH_LINES=0`). |
| `1.0.135` | 2026-12-24 | Lane 3 Author (`ATT-10906`, `--as agent1`) | `ATT-10906` | Refined `REQ-WKO-047` (`.1`–`.5`, `[Planned]`, Q1–Q5 atomic `SHALL` without implementation leakage): replaced duplicate heart icon with distinct outlined flame icon in `TrainingLoadRow` & `WorkoutSummaryCompact`, added balanced right-hand `Load / h` (`Belastung / h`) hourly rate column (`activeTimeSec >= 60 s` guard), and expanded 9-locale parity (`training_load_per_hour_label`, `training_load_per_hour_format`). |
| `1.0.136` | 2026-12-24 | Lane 3 Author (`ATT-10906`, `--as agent1`) | `ATT-10906` | Promoted `REQ-WKO-047` (`.1`–`.5`, symmetric with `TST-WKO-047` `v1.0.148`) to `[Verified]` following `37/37` targeted unit, Compose UI & `TranslationParityTest` PASS across 5 suites (incl. all 9 locales at `360.dp @ 130%`), `Rule 8.5` PNG audit (`en`/`de`/`pl`, Light/Dark), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10906/`). |
| `1.0.137` | 2026-12-24 | Lane 1 Author (`ATT-10903`, `--as agent1`) | `ATT-10903` | Refined `REQ-HRV-051` (`REQ-HRV-051.2`, `[Planned]`, linked `TST-SET-155`): gated Verity Sense optical PPI launch explicitly on `polarPpiEnabled == true` independently of `polarLiveImuEnabled` (`REQ-SET-155`). |
| `1.0.138` | 2026-12-24 | Lane 1 Author (`ATT-10903`, `--as agent1`) | `ATT-10903` | Promoted `REQ-HRV-051` (`REQ-HRV-051.2`, symmetric with `TST-SET-155` `v1.0.160`) to `[Verified]` following `230/230` targeted unit, migration, Compose UI, 9-locale, and architectural contract tests PASS (`docs/engineering/test_evidence/tickets/ATT-10903/`). |
| `1.0.139` | 2026-12-24 | Lane 1 Author (`ATT-10902`, `--as agent1`) | `ATT-10902` | Refined `REQ-HRV-041` (added `REQ-HRV-041.6`) and `REQ-HRV-055` (`REQ-HRV-055.2`) (`[Planned]`, with 4-field Chesterton's Fence Audit in `docs/engineering/tickets/ATT-10902.md`) for complete same-day Morning Wellness hydration across ratings, `DURATION_SLIDER` sleep duration, and structured/alcohol context tags while preserving `hasUserEditedWellness == false`, HRV-row unbinding, manual-edit precedence, and duplicate-free standalone re-entry (`N/A - 0 string changes`). |
| `1.0.140` | 2026-12-24 | Lane 1 Author (`ATT-10902`, `--as agent1`) | `ATT-10902` | Promoted `REQ-HRV-041` (`REQ-HRV-041.6`) and `REQ-HRV-055` (`REQ-HRV-055.2`, symmetric with `TST-HRV-041`/`TST-HRV-055` `v1.0.150`) to `[Verified]` following `91/91` targeted unit tests PASS across 6 MorningHrv ViewModel suites (`0` compiler warnings on modified files, `0` DB schema changes, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10902/`). |
| `1.0.141` | 2026-12-26 | Lane 1 Author (`ATT-10269`, `--as agent1`) | `ATT-10269` | Added `[Planned]` `REQ-SPT-010` (`.1`–`.3`, `ATT-10176` `G-03`..`G-05`) for safe SportingJourney preview/photo native `Bitmap` lifecycle & bounded ref-counted `LruCache`, preview error recovery, `.mutate()` emblem bounds, atomic temp+rename PNG export, `isImperial`/`locale` forwarding, 9-locale share text via canonical `DistanceFormatter`/`AltitudeFormatter`, ViewModel `isLoading` `try/finally` + snapshotted filters, `ensureActive()` checkpoints, narrow exception handling replacing all `75` `catch (_: Throwable)` blocks, chunked SQL `WHERE` in `loadActiveDeviceLinks()`, and consolidated `ExtremumValues`/`DISTINCT date(...)` scans. |
| `1.0.142` | 2026-12-26 | Lane 1 Author (`ATT-10269`, `--as agent1`) | `ATT-10269` | Promoted `REQ-SPT-010` (`.1`–`.3`, symmetric with `TST-SPT-014` `v1.0.152`) to `[Verified]` following `190/190` targeted unit, Robolectric Canvas/SQLite, Compose UI, `TranslationParityTest`, and `ArchitectureConformanceContractTest` PASS across `25` suites (`:app:detekt` `0` issues, `0` Kotlin warnings on modified files, `0` `catch (_: Throwable)` in `ui/sportingjourney/`, all 26 LoC budgets PASS), `5` `Rule 8.5` Share Sheet PNGs (Light/Dark/AMOLED Error + `de`/`pl` `130%` `360.dp`) + `2` live `emulator-5554` PNGs (`3,106` workouts, filter toggles, Share Sheet Dark/Light switches, `CRASH_LOG=0`) inspected via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10269/`). |
| `1.0.143` | 2026-12-26 | Lane 1 Author (`ATT-10270`, `--as agent1`) | `ATT-10270` | Added `[Planned]` `REQ-SPT-011` (`.1`–`.3`, `ATT-10176` `G-06`..`G-08`) for standalone `RaceResults` badge parity & shared `evaluateRacePlacement`, Canvas `coerceIn` empty-range safety, `.isFinite()` math/NaN guards, Power-vs-Speed EF cohort preservation/switcher under `ALL`, reactive `SP_UNITS` observation, canonical `SpeedFormatter`/`PaceFormatter`/`DistanceFormatter` routing, `PhysiologyTrendCanvas` `pointerInput(Unit)` + `rememberUpdatedState`, and `ExplorerRitualGemCard` `0..100` clamping. |
| `1.0.144` | 2026-12-26 | Lane 1 Author (`ATT-10270`, `--as agent1`) | `ATT-10270` | Promoted `REQ-SPT-011` (`.1`–`.3`, symmetric with `TST-SPT-015` `v1.0.154`) to `[Verified]` following `211/211` targeted unit, Robolectric SQLite/Canvas, Compose UI, formatter, `TranslationParityTest`, and `ArchitectureConformanceContractTest` PASS across `28` suites (`:app:detekt` `0` issues, `check_static_analysis_baselines.py` PASS, `0` new Kotlin warnings, 9/9 locales, all 19 LoC budgets PASS), `5` `Rule 8.5` Compose PNGs (Light/Dark/AMOLED + `de`/`pl` `360.dp @ 130%` + compact-height charts) + `2` live `emulator-5554` PNGs (`3,107` workouts, `APP_PID=31495`, `CRASH_LINES=0`) audited via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10270/`). |
| `1.0.145` | 2026-12-27 | Lane 2 Author (`ATT-10264`, `--as agent1`) | `ATT-10264` | Added `[Planned]` `REQ-HRV-060` (`.1`–`.4`, Derived SW-only refining `SYSREQ-TRK-012`, `REQ-HRV-040.4`, `REQ-HRV-041.5`, `REQ-HRV-056.4`, `REQ-PER-032.4`; IEC 62304 Class B per `DOC-PRO-MEDTECH`) for Morning HRV coroutine cancellation & retryable carry-over hygiene, lossless disabled-column merge, physiological RR-to-BPM/SDNN bounds, pure-JVM O(1) incremental live causal filtering, resource-only errors, non-fabricating history edit & verbatim unknown tags, and first-class Wellness chart `Injured` tag/legend parity. |
| `1.0.146` | 2026-12-27 | Lane 1 Author (`ATT-10264`, `--as agent1`) | `ATT-10264` | Promoted `REQ-HRV-060` (`.1`–`.4`, symmetric with `TST-HRV-060` `v1.0.156`) to `[Verified]` following `164/164` targeted unit, Robolectric Compose UI, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest` PASS across `12` suites (`0` fail, `0` skip, `:app:detekt` `0` issues, `0` Kotlin warnings on modified files, all 11 LoC budgets PASS), `4` `Rule 8.5` PNGs (`en`/`de`/`pl`, Light/AMOLED, `<= 720px` & `<= 250 KB`) audited via `read_file`, live `emulator-5554` verification (`APP_PID=18473`, `CRASH_COUNT=0`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10264/`). |
| `1.0.147` | 2026-12-31 | Lane 3 Author (`ATT-11027`, `--as agent1`) | `ATT-11027` | Refined `REQ-PER-031` (`REQ-PER-031.1`, `[Planned]`) to align opt-in gating with unified `RECOVERY_READ_PERMISSIONS` (`HRV`, `Resting HR`, `Sleep`) partial-grant resilience while keeping `HealthConnectHrvImporter` safely gated on `hasHrvReadPermissions()` so Sleep/RHR-only grants complete cleanly without crashes. |
| `1.0.148` | 2026-12-31 | Lane 3 Author (`ATT-11027`, `--as agent1`) | `ATT-11027` | Promoted `REQ-PER-031` (`REQ-PER-031.1`, symmetric with `TST-PER-039` `v1.0.158`) to `[Verified]` following `HealthConnectHrvImporterTest` (`11/11 PASS` incl. `testPartialRecoveryGrantWithoutHrv_sleepAndRhrOnly_importerReturnsZeroWithoutCrashAndSleepPrefillWorks_tstPer039_1`) within `83/83` targeted PASS across `11` suites (`:app:detekt` `0` issues, live `emulator-5554` EN+DE `CRASH_COUNT=0`, SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-11027/`). |
| `1.0.149` | 2027-01-01 | Lane 3 Author (`ATT-11026`, `--as agent1`) | `ATT-11026` | Refined `REQ-PER-031` (`.1`–`.4`) and `REQ-HRV-041` (`.6`) to `[Planned]` (with 4-field Chesterton's Fence Audit in `ATT-11026_analysis.md` & `ATT-11026_test_spec.md`) for per-permission multi-signal Health Connect recovery ingestion (standalone Resting HR & overnight Sleep into `OVERNIGHT_WEARABLE` without requiring HRV), non-destructive incremental enrichment, waking-only Morning Check hydration/carry-over/completion isolation, and null-HRV/zero-RHR UI & trend safety (`N/A - 0 UI string changes`). |
| `1.0.150` | 2027-01-01 | Lane 3 Author (`ATT-11026`, `--as agent1`) | `ATT-11026` | Promoted `REQ-PER-031` (`.1`–`.4`) and `REQ-HRV-041` (`.6`, symmetric with `TST-PER-039`/`TST-HRV-041` `v1.0.160`) to `[Verified]` following `218/218` targeted unit/Robolectric/Compose PASS across `20` suites (`0` fail, `0` skip, `0` Kotlin warnings on modified files, all Stage 3 LoC budgets PASS incl. `HealthConnectHrvImporter.kt` `517 <= 520`), `3` `Rule 8.5` PNGs (Compose null-HRV history + live `emulator-5554` HRV History & Wellness tabs, `CRASH_OUTPUT=[]`) inspected via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-11026/`). |
| `1.0.151` | 2027-01-01 | Lane 1 Author (`ATT-11132`, `--as agent1`) | `ATT-11132` | Refined `REQ-HRV-040` (`REQ-HRV-040.4`) and `REQ-HRV-041` (`REQ-HRV-041.5`) (`[Implemented]`, with 4-field Chesterton's Fence Audit in `docs/engineering/tickets/ATT-11132.md`) for day-grouped Morning HRV History (`HrvHistoryDayCard` single date heading per day, waking-before-wearable sub-entry order, Health Connect provenance, populated-only biometrics omitting `--` placeholders, per-sub-entry edit/delete isolation, and 9-locale `hrv_history_metric_hr_fmt`). |
| `1.0.152` | 2027-01-01 | Lane 1 Author (`ATT-11132`, `--as agent1`) | `ATT-11132` | Promoted `REQ-HRV-040` (`REQ-HRV-040.4`) and `REQ-HRV-041` (`REQ-HRV-041.5`, symmetric with `TST-HRV-040`/`TST-HRV-041` `v1.0.162`) to `[Verified]` following `85/85` targeted unit/Compose/parity tests PASS across `6` suites (`MorningHrvHistoryModelTest` `4/4`, `MorningHrvHistoryEditDialogTest` `16/16`, `AthleteProfileViewModelHrvTest` `20/20`, `AthleteProfileDesignGuidelineComplianceUiTest` `7/7`, `HrvReadinessTrendMathTest` `26/26`, `TranslationParityTest` `12/12`), `:app:detekt` `0` issues, `0` Kotlin warnings on touched files, live `emulator-5554` DE & EN screenshots (`CRASH_OUTPUT=[]`) inspected via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-11132/`). |
