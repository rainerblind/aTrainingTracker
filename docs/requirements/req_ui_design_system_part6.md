# Living Requirements: UI Components & Design System (Part 6 of 6)

**Document ID**: `DOC-REQ-UI-P6`  
**Version**: 1.0.97  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Reviewed (delta since d05af810)  

**Domain**: `ui_design_system_part6`  
**Prefixes**: `UI`, `UNT`  
**Scope**: Jetpack Compose design system, UI components, typography, dialogs, gestures, and layout contracts.  
**Total Requirements**: 71

---

## 1. Athlete Profile, PMC, Zones & Advanced Analytics UI
*AthleteProfileScreen, PMC range selectors, cardio/power charts, HRV, and workout analytics cards.*

### REQ-UI-495: AthleteProfileScreen Filter Pill Layout, Decimal Localization, PMC Card Heights & Time-Range Selector [Verified]
- **Tests**: `TST-UI-495`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AthleteProfileScreen.kt`, `AthleteMetricsPlotMath.kt`, `AthleteProfileViewModel.kt`
- **Rationale**: In `AthleteProfileScreen.kt`, live UI audits (`screen_02_profil_zonen.png`, `screen_08_profil_pmc.png`) identified 4 presentation, layout, and localization defects: (1) filter pills in Verlauf and Messwert-Historie use uniform `weight(1f)`, truncating longer labels `Gewicht` and `Ruhe-HF` to `Gewi...` and `Ruhe...`; (2) hardcoded `Locale.US` decimal formatting renders dots (e.g. `80.0 kg`, `3.44 W/kg`, `2.4`, `0.8`, `+1.5`, `0.34`) inconsistent with the German active locale and adjacent localized strings (`-0,4/Wo.`); (3) unequal card heights in the PMC stat badge row because TSB contains 3 text lines while CTL/ATL contain 2 lines; and (4) absence of a time-range selector on `PerformanceManagementChartCard`, plotting all 10 historical years and compressing recent training curves into an unreadable sliver.
- **Description**:
1. *Proportional Filter Pill Width Allocation & Non-Truncation (`REQ-UI-495.1`)*:
   • In `AthleteProfileScreen.kt`, `CompactSelectorPill` items in both the *Verlauf* metric row and the *Messwert-Historie* filter row SHALL allocate proportional horizontal width by label text length (`coerceIn(3, 9)`) with bounded `3.dp` horizontal padding so all 6 pills (`Gewicht`, `Ruhe-HF`, `FTP`, `CP`, `W'`, `W/kg`) fit on a single line at standard mobile screen widths ($\ge 360\,\text{dp}$) without ellipsis (`...`) truncation.
2. *Active Locale Decimal Formatting (`REQ-UI-495.2`)*:
   • `AthleteMetricsPlotMath` formatting functions (`formatWeightValue`, `formatWPrimeValue`, `formatPowerToWeightValue`) and `AthleteProfileScreen` decimal displays (chart Y-axis ticks, estimate dialogs, and PMC stat badges `CTL`, `ATL`, `TSB`, `ACWR`) SHALL format decimal numbers using `Locale.getDefault()` while `parseToCanonicalValue` preserves comma/dot-agnostic input parsing (`replace(',', '.')`).
3. *Uniform PMC Stat Badge Row Heights (`REQ-UI-495.3`)*:
   • Enclosing PMC stat badge rows (`CTL | ATL | TSB` in Row 1 and `ACWR | Ramp Rate` in Row 2) SHALL align every `PmcStatBadge` card to the tallest card height in its row (`IntrinsicSize.Min` with `fillMaxHeight()`) without vertical asymmetry.
4. *Dedicated PMC Chart Time-Range Selector (`REQ-UI-495.4`, refined `ATT-10431`)*:
   • `AthleteProfileViewModel`, `AthleteProfileUiState`, `AthletePmcTabUiState`, and `PerformanceManagementChartCard` SHALL provide independent session-scoped PMC time-range state (`selectedPmcTimeRange: MetricsTimeRange`) defaulting to `MetricsTimeRange.THREE_MONTHS` (90 days) with all 5 selectable range pills (`1M | 3M | 6M | 1Y | All`), slicing plotted points via `filterPmcPointsByTimeRange` strictly post-calculation so full-history EWMA CTL/ATL/TSB accuracy is preserved while leaving `Body & Thresholds` (`selectedTimeRange = MetricsTimeRange.ALL`) and `Cardio-Power` (`selectedCardioTimeRange = MetricsTimeRange.ALL`) defaults unchanged.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-391.5` (*Dedicated AthleteProfileScreen UI, Locale Date Formatting & 9-Language Parity*) and `REQ-UI-401.3` (*PMC UI & Charting*).
2. *Historical Origin & Commit Trace*: Introduced in `ATT-3704` (commit `b660ef43`), `ATT-3859` (commit `e5d9225e`), `ATT-5844` (initial `SIX_MONTHS` PMC default), and refined in `ATT-10431` (`THREE_MONTHS` default for crisp daily ATL/TSB readability at ~2× CTL's 42-day time constant).
3. *Root Reason for Existing Formulation*: Uniform equal-width pills truncated `Gewicht`/`Ruhe-HF`; `Locale.US` conflicted with German decimals; initial 6-month (`180d`) PMC default compressed daily ATL/TSB fluctuations on phone screens compared to 3 months (`90d`).
4. *Preservation of Core Invariants*: Metric input parsing preserves comma and dot tolerance (`replace(',', '.')`); EWMA continues calculating over full history prior to range windowing; all 5 range pills (`1M`, `3M`, `6M`, `1Y`, `ALL`) remain selectable; `Body & Thresholds` and `Cardio-Power` retain `ALL` defaults; `IntrinsicSize.Min` protects against `Constraints.Infinity` crash in scroll containers.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the *Verlauf* metric selector and *Messwert-Historie* filter rows on a $\ge 360\,\text{dp}$ screen,
• *When* rendered in German locale (`Gewicht`, `Ruhe-HF`),
• *Then* all 6 filter pills display complete text on a single line without ellipsis (`...`) truncation.
• *Given* an active German locale (`de_DE`),
• *When* weight, W/kg, W', Y-axis ticks, and PMC badges (CTL, ATL, TSB, ACWR) are formatted,
• *Then* numbers display comma decimal separators (e.g. `80,0 kg`, `3,44 W/kg`, `2,4`, `0,8`, `+1,5`, `0,34`).
• *Given* the PMC stat badges in `PerformanceManagementChartCard`,
• *When* rendered in `Row(Modifier.height(IntrinsicSize.Min))` with `PmcStatBadge(Modifier.fillMaxHeight())`,
• *Then* all badges within Row 1 (CTL, ATL, TSB) and Row 2 (ACWR, Ramp Rate) have matching heights.
• *Given* `PerformanceManagementChartCard` displayed on cold start with default `3M` (`MetricsTimeRange.THREE_MONTHS`, 90 days) time range,
• *When* the user taps `1M`, `6M`, `1J`, or `Alle`,
• *Then* the displayed PMC curve updates to the chosen date window while CTL, ATL, and TSB values retain full-history EWMA mathematical accuracy.

**Invariants**: `Constraints.Infinity` crash prevention per Design Guideline 5.14 via `IntrinsicSize.Min`; complete historical EWMA integrity for CTL/ATL/TSB (slicing post-EWMA); metric input parsing supports both `,` and `.`; 9-language localization parity preserved; 100% test pass rate.

### REQ-UI-505: WorkoutClusterSplitSheet Embedded Color-Coded Map Preview & List Context Menu Split Exclusion [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-505`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClusterSplitSheet.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/PathPreviewMap.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClustersViewModel.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClusterComponents.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClustersList.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClustersTabsScreen.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClustersScreen.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClusterHeatmapScreen.kt`
- **Rationale**: When opening `WorkoutClusterSplitSheet` (`AppModalBottomSheet`) from `WorkoutClusterHeatmapScreen`, the background heatmap is largely obscured by the modal sheet and darkened scrim; therefore `WorkoutClusterSplitSheet` SHALL embed an interactive, color-coded `PathPreviewMap` directly above the corridor sensitivity slider (`ATT-6318`). Furthermore (`ATT-8464`), exposing *"Split Favorite Route…"* (`R.string.cluster_split_action`) inside the `WorkoutClustersScreen` list-level long-click context menu alongside *"Merge"* and *"Delete"* is semantically mismatched; route splitting SHALL be scoped exclusively to the cluster detail/heatmap view (`WorkoutClusterHeatmapScreen.kt`, `REQ-SET-096.1`).
- **Description**:
  1. *Embedded Color-Coded Map Preview (`REQ-UI-505.1`)*: In `WorkoutClusterSplitSheet.kt`, directly above the corridor sensitivity slider (`cluster_split_corridor_threshold`), the sheet SHALL render an embedded map preview (`PathPreviewMap`) hosted within a rounded surface (`RoundedCornerShape(12.dp)` with height `200.dp`).
  2. *Embedded Color-Coded Map Preview (`REQ-UI-505.2`)*: The embedded map SHALL render all detected corridor variants (`splitVariantPaths`) in their corresponding group colors (`getVariantColor(index)`) matching the numbered variant badges (1, 2, 3...) in the sheet.
  3. *Embedded Color-Coded Map Preview (`REQ-UI-505.3`)*: The embedded map SHALL automatically fit camera bounds to the cluster's bounding box (`cluster.bounds`) or encompass all detected variant polylines with appropriate map padding (`20.dp`).
  4. *Live Sensitivity Modulation & Dynamic Map Synchronization (`REQ-UI-505.4`)*: Adjusting the corridor sensitivity slider SHALL dynamically recalculate variant groupings and update the embedded map preview in real time, visually reflecting the redistribution of member workout polylines across primary and secondary corridors.
  5. *Multi-Path Support in PathPreviewMap (`REQ-UI-505.5`)*: `PathPreviewMap.kt` SHALL support rendering multiple polyline paths via `paths: List<MappablePath> = emptyList()` alongside the existing single `path: MappablePath? = null` parameter, computing unified bounding box coordinates across all supplied paths while preserving `liteMode(true)` touch isolation and backward compatibility for all single-path callers.
  6. *List-Level Context Menu Split Exclusion (`REQ-UI-505.6`)*: In `WorkoutClusterComponents.kt` (`ClusterItem`), the long-click `DropdownMenu` SHALL NOT expose `R.string.cluster_split_action` or `Icons.Default.CallSplit`.
  7. *List-Level Context Menu Split Exclusion (`REQ-UI-505.7`)*: `ClusterItem` SHALL NOT declare `onSplitRequest`, retaining exclusively Merge (`onMergeRequest`, `R.string.cluster_menu_merge`) and Delete (`onDeleteRequest`, `R.string.delete`).
  8. *List-Level Context Menu Split Exclusion (`REQ-UI-505.8`)*: `WorkoutClustersList.kt`, `WorkoutClustersTabsScreen.kt`, and `WorkoutClustersScreen.kt` SHALL NOT forward `onSplitRequest`, maintain `clusterToSplit` state, or instantiate `WorkoutClusterSplitSheet`.
  9. *Preservation of Invariants & Scope Boundaries (`REQ-UI-505.9`)*: Invariants: `WorkoutClusterHeatmapScreen.kt` (`CallSplit` header button for `hitCount >= 2`, `REQ-SET-096.1`), `WorkoutClusterSplitSheet`, and `WorkoutClustersViewModel.openSplitPreview()` SHALL remain fully functional.
  10. *Preservation of Invariants & Scope Boundaries (`REQ-UI-505.10`)*: `R.string.cluster_split_action` SHALL remain present in all 9 locales.
  11. *Preservation of Invariants & Scope Boundaries (`REQ-UI-505.11`)*: `WorkoutClusterEngine.kt` clustering heuristics SHALL NOT be modified.
  12. *Preservation of Invariants & Scope Boundaries (`REQ-UI-505.12`)*: Single-path `PathPreviewMap` callers (`CreateLapOnMapSheet`, `MoveLapBoundaryOnMapSheet`, `CropWorkoutScreen`, `WorkoutSummary`) SHALL remain 100% backward-compatible.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-505` (`REQ-UI-505.4`, introduced in `ATT-6318`) targeting `WorkoutClusterComponents.kt`, `WorkoutClustersList.kt`, `WorkoutClustersTabsScreen.kt`, and `WorkoutClustersScreen.kt`.
2. *Historical Origin & Commit Trace*: Split action + `WorkoutClusterSplitSheet` were introduced in `ATT-5900` (`43a25302`, `REQ-SET-096.1`) in `WorkoutClusterHeatmapScreen`; `ATT-6318` (`ea954e51`) embedded `PathPreviewMap` in `WorkoutClusterSplitSheet` and added the list-level long-click entry (`REQ-UI-505.4`).
3. *Root Reason for Existing Formulation*: `ATT-6318` added list-level split access so users could split directly from the cluster list without opening the detail heatmap, and embedded `PathPreviewMap` because the list screen lacked a background map.
4. *Preservation of Core Invariants*: Removing list-level split entry (`REQ-UI-505.4`) restores clean list menu semantics (Merge & Delete only) while preserving 100% of `REQ-UI-505.1–505.3` (embedded map preview in `WorkoutClusterSplitSheet`), `REQ-SET-096.1–096.6` (detail `CallSplit` entry point in `WorkoutClusterHeatmapScreen`), `WorkoutClustersViewModel.openSplitPreview()`, and 9-language parity for `R.string.cluster_split_action`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `WorkoutClusterSplitSheet` open for a route cluster with detected sub-corridors,
• *When* the athlete views the top section of the bottom sheet,
• *Then* an embedded 200dp `PathPreviewMap` is rendered directly above the sensitivity slider, displaying all detected variant polylines color-coded to match the variant badges.
• *Given* the corridor sensitivity slider inside `WorkoutClusterSplitSheet`,
• *When* the athlete drags the slider between 250m and 1500m,
• *Then* `splitVariantPaths` are recalculated asynchronously and the embedded map polylines update their groupings and colors dynamically without UI stutter.
• *Given* any cluster card (including `hitCount >= 2`) in `WorkoutClustersScreen`,
• *When* the athlete long-presses the card to open the context menu,
• *Then* only *"Merge with other favorite route…"* (`cluster_menu_merge`) and *"Delete"* (`delete`) are displayed; *"Split Favorite Route…"* (`cluster_split_action`) is absent.
• *Given* a cluster with `hitCount >= 2` open in `WorkoutClusterHeatmapScreen`,
• *When* the athlete views the detail header and taps the `CallSplit` icon (`R.string.cluster_split_action`),
• *Then* `WorkoutClusterSplitSheet` opens via `viewModel.openSplitPreview()` with the embedded color-coded map preview intact.

**Invariants**: `WorkoutClusterHeatmapScreen` `CallSplit` (`REQ-SET-096.1`) and `WorkoutClusterSplitSheet` preserved; `R.string.cluster_split_action` preserved across all 9 locales; `WorkoutClusterEngine.kt` unmodified; `liteMode(true)` touch isolation preserved; single-path `PathPreviewMap` callers backward-compatible; 100% unit test pass rate.

### REQ-UI-508: Filter Chips & Sheets Imperial Unit Parity & Consistent Rounding [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-508`, `TST-UI-509`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/common/filters/FilterFormattingUtils.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/ActiveFilterChipsRow.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/ActiveClusterFilterChipsRow.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/routes/ActiveRouteFilterChipsRow.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/ClusterFilterBottomSheet.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/routes/RouteFilterBottomSheet.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutFilterBottomSheet.kt`
- **Rationale**: Filter chips across Workouts, Clusters, and Routes hardcode metric units (`km`, `m`) and unconditional division by `1000.0`, resulting in inaccurate labels (e.g., 10 mi displays as "16.09344 km") and floating-point precision artifacts when Imperial units (`TrainingApplication.getUnit() == MyUnits.IMPERIAL`) are configured. Furthermore, Cluster and Route filter bottom sheets hardcode metric presets and labels. The system SHALL introduce centralized filter unit formatting utilities (`FilterFormattingUtils.kt`), provide imperial unit conversion and consistent rounding (max 1 decimal for distance without trailing `.0`; integer for elevation) across all three active filter chip rows, and support imperial presets and text inputs in `ClusterFilterBottomSheet` and `RouteFilterBottomSheet` with 9-language localization parity in `strings_filters.xml` (ATT-6168, refining `REQ-UI-157`, `REQ-UI-187`, and `REQ-UI-425`).
- **Description**:
  1. *Centralized Filter Formatting Utilities (`REQ-UI-508.1`)*: `FilterFormattingUtils.kt` SHALL provide `formatFilterDistanceChip(...)` and `formatFilterElevationChip(...)` to format interval, min-only, and max-only filter chips using unit-aware string resources (`km`/`mi` and `m`/`ft`).
  2. *Centralized Filter Formatting Utilities (`REQ-UI-508.2`)*: Distance input strings SHALL be formatted to at most 1 decimal place, stripping redundant `.0` for integers (e.g. `10`, `12.5`).
  3. *Centralized Filter Formatting Utilities (`REQ-UI-508.3`)*: Elevation input strings SHALL be formatted as rounded integers.
  4. *Centralized Filter Formatting Utilities (`REQ-UI-508.4`)*: Reusable preset lists (`getDistancePresets(isImperial)` and `getElevationPresets(isImperial)`) SHALL provide standard athletic interval thresholds for both metric and imperial units.
  5. *Active Filter Chips Imperial Unit Parity (`REQ-UI-508.5`)*: In `ActiveFilterChipsRow.kt`, `ActiveClusterFilterChipsRow.kt`, and `ActiveRouteFilterChipsRow.kt`, distance and elevation filter chip labels SHALL evaluate `TrainingApplication.getUnit() == MyUnits.IMPERIAL`.
  6. *Active Filter Chips Imperial Unit Parity (`REQ-UI-508.6`)*: When imperial is active: distance meters SHALL be converted to miles (`meters / 1609.344`) and formatted with `"mi"`.
  7. *Active Filter Chips Imperial Unit Parity (`REQ-UI-508.7`)*: Elevation gain meters SHALL be converted to feet (`meters * 3.28084`) and formatted with `"ft"`.
  8. *Active Filter Chips Imperial Unit Parity (`REQ-UI-508.8`)*: When metric is active: distance meters SHALL be converted to kilometers (`meters / 1000.0`) and formatted with `"km"`.
  9. *Active Filter Chips Imperial Unit Parity (`REQ-UI-508.9`)*: Elevation gain meters SHALL be formatted with `"m"`.
  10. *Cluster & Route Bottom Sheet Imperial Presets and Inputs (`REQ-UI-508.10`)*: In `ClusterFilterBottomSheet.kt` and `RouteFilterBottomSheet.kt`, distance and elevation filter chip presets and text field labels SHALL dynamically reflect metric or imperial units based on `TrainingApplication.getUnit()`.
  11. *Cluster & Route Bottom Sheet Imperial Presets and Inputs (`REQ-UI-508.11`)*: User-entered imperial distance (`mi`) and elevation (`ft`) values SHALL be converted to raw meters when updating `ClusterFilterCriteria` and `RouteFilterCriteria` drafts (`meters = miles * 1609.344`, `meters = feet / 3.28084`), preserving raw SI meter storage in domain models.
  12. *Domain-Partitioned 9-Language Localization Parity (`REQ-UI-508.12`)*: Imperial filter format strings (intervals, min-only, max-only, and unit labels) SHALL be defined in `strings_filters.xml` across all 9 canonical locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) per Rule 9 (`REQ-PRO-041.3`).
  13. *Preservation of Domain Invariants (`REQ-UI-508.13`)*: `WorkoutFilterCriteria`, `ClusterFilterCriteria`, and `RouteFilterCriteria` data classes SHALL continue storing distance and elevation thresholds strictly in raw SI meters (`minDistanceMeters`, `maxDistanceMeters`, `minElevationGainMeters`, `maxElevationGainMeters`).
  14. *Preservation of Domain Invariants (`REQ-UI-508.14`)*: Database queries, repository filtering pipelines, and sorting algorithms SHALL remain 100% untouched.

**Requirement Archaeology & Chesterton's Fence Audit:**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-UI-508`, refining `REQ-UI-157` (*Workout Filter*), `REQ-UI-187` (*Cluster Filter*), and `REQ-UI-425` (*Elevation Gain Filter*). Targets `ActiveFilterChipsRow.kt`, `ActiveClusterFilterChipsRow.kt`, `ActiveRouteFilterChipsRow.kt`, `ClusterFilterBottomSheet.kt`, `RouteFilterBottomSheet.kt`, and `FilterFormattingUtils.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-40.4 (`ATT-1276`, commit `69e4f1a2`), where filter chips were initially introduced with metric-only strings.
3. *Root Reason for Existing Formulation*: Metric was the original baseline; imperial units were added incrementally to `WorkoutFilterBottomSheet` but chips and secondary filter sheets retained legacy hardcoded `/ 1000.0` metric formatting.
4. *Preservation of Core Invariants*: Raw SI meter storage in domain criteria models (`minDistanceMeters`, `maxDistanceMeters`, etc.), database query stability, and 100% backward compatibility for metric users are strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete with Imperial units selected (`MyUnits.IMPERIAL`),
• *When* an active distance filter of 16,093.44 meters (10 miles) is displayed on `ActiveFilterChipsRow`, `ActiveClusterFilterChipsRow`, or `ActiveRouteFilterChipsRow`,
• *Then* the chip label displays "10 mi" (or localized equivalent) without floating-point precision artifacts, instead of "16.09344 km".
• *Given* an athlete with Imperial units selected,
• *When* an active elevation filter of 304.8 meters (1,000 feet) is displayed,
• *Then* the chip label displays "1000 ft" (or localized equivalent) instead of "304 m".
• *Given* `ClusterFilterBottomSheet` or `RouteFilterBottomSheet` opened under Imperial units,
• *When* inspecting the distance and elevation filter sections,
• *Then* presets display athletic mile and feet thresholds and text fields display "(mi)" and "(ft)" labels.
• *Given* an athlete entering "5.5" miles in `ClusterFilterBottomSheet` or `RouteFilterBottomSheet`,
• *When* applying the filter,
• *Then* the criteria stores the converted meter equivalent (~8,851.39 m) in `minDistanceMeters`.

**Invariants**: Raw SI meter storage in filter criteria; 100% 9-language translation parity in `strings_filters.xml`; metric formatting parity preserved for metric users; 100% clean-room test pass rate.
### REQ-UI-509: Shared Filter UI Components, Draft State & Functional Chip Transformers [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-509`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Tickets**: `ATT-6043`, `ATT-10326`
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/common/filters/FilterSearchField.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/common/filters/NumericIntervalFilterSection.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/common/filters/StartLocationFilterSection.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutFilterBottomSheet.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/ClusterFilterBottomSheet.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/routes/RouteFilterBottomSheet.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/segments/segmentlist/SegmentFilterBottomSheet.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/knownlocations/KnownLocationsFilterBottomSheet.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/ActiveFilterChipsRow.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutTabsScreen.kt`
- **Rationale**: Across 5 filter bottom sheets and 5 active filter chip rows, search input (`OutlinedTextField`), distance/elevation numeric intervals (~75 lines each), and "Start at" favorite locations (~65 lines) are duplicated. Furthermore, `WorkoutFilterBottomSheet` maintains 27 loose `mutableStateOf` variables, and `ActiveFilterChipsRow` exposes 19 individual callbacks. The system SHALL extract reusable filter primitives (`FilterSearchField`, `NumericIntervalFilterSection`, `StartLocationFilterSection`), migrate sheets to an immutable `draft` state with intermediate text buffers, and migrate `ActiveFilterChipsRow` to functional criteria transformers (`onUpdateCriteria`) (ATT-10326).
- **Description**:
  1. *Reusable Filter Input Primitives (`REQ-UI-509.1`)*: `FilterSearchField.kt` in `ui/common/filters/` SHALL provide a standardized `OutlinedTextField` parameterized by `query`, `onQueryChange`, and `label`, with leading search icon and single-tap clear icon (`Icons.Default.Close`) when non-blank.
  2. *Reusable Filter Input Primitives (`REQ-UI-509.2`)*: `NumericIntervalFilterSection.kt` in `ui/common/filters/` SHALL provide a reusable numeric interval filtering component rendering section title, athletic preset chips (`FlowRow`), and min/max inputs with unit indicator, preserving raw metric thresholds and calling back with updated min/max bounds and text buffers.
  3. *Reusable Filter Input Primitives (`REQ-UI-509.3`)*: `StartLocationFilterSection.kt` in `ui/common/filters/` SHALL provide a reusable favorite location selector rendering `KnownLocationItem` chips, filtering infrequent locations against the shared `TuningPreferencesDataStore.knownLocationsMinStarts` threshold (`hitCount < N`, default `5`, overridable via optional `minStartsThreshold` parameter for deterministic testing) while always preserving any currently selected chip, and providing a toggle chip (`R.string.filter_locations_show_all` / formatted `R.string.filter_locations_show_frequent` with `%1$d`) to show all locations (`ATT-10326`).
  4. *Filter Bottom Sheet Immutable Draft State Architecture (`REQ-UI-509.4`)*: All 5 filter bottom sheets (`WorkoutFilterBottomSheet`, `ClusterFilterBottomSheet`, `RouteFilterBottomSheet`, `SegmentFilterBottomSheet`, `KnownLocationsFilterBottomSheet`) SHALL replace loose per-field `mutableStateOf` variables with an immutable `draft` criteria state (`var draft by remember(criteria) { mutableStateOf(criteria) }`).
  5. *Filter Bottom Sheet Immutable Draft State Architecture (`REQ-UI-509.5`)*: Decoupled text buffers (`minDistanceText`, `maxDistanceText`, and related items) SHALL be maintained alongside the `draft` state to preserve intermediate text typing (e.g. `"1."`, `""`) without premature numeric parsing collapse or re-key reset during recomposition.
  6. *Filter Bottom Sheet Immutable Draft State Architecture (`REQ-UI-509.6`)*: `onClearAll` SHALL reset `draft` to a fresh default instance and clear text buffers.
  7. *Filter Bottom Sheet Immutable Draft State Architecture (`REQ-UI-509.7`)*: `onApply` SHALL emit the finalized criteria.
  8. *Functional Transformer Architecture for Active Filter Chips (`REQ-UI-509.8`)*: `ActiveFilterChipsRow.kt` SHALL consume a functional transformer callback `onUpdateCriteria: ((WorkoutFilterCriteria) -> WorkoutFilterCriteria) -> Unit` instead of 19 individual removal lambdas, delegating chip removals directly to `WorkoutSummariesViewModel.updateFilterCriteria`.
  9. *Functional Transformer Architecture for Active Filter Chips (`REQ-UI-509.9`)*: Dead unused alias callbacks (`onRemoveMinDistance`, `onRemoveMinDuration`, `onRemoveMinElevation`) SHALL be eliminated across `ActiveFilterChipsRow`, `ActiveClusterFilterChipsRow`, and `ActiveRouteFilterChipsRow`.
  10. *Preservation of Filter Contracts & Interaction Invariants (`REQ-UI-509.10`)*: `ActiveFilterChipsRowClearAllContractTest.kt` invariants (`if (criteria.isEmpty) return`, `onClick = onClearAll`, and explicit layout padding on the clear chip) SHALL remain 100% intact and verified across all chip rows.
  11. *Preservation of Filter Contracts & Interaction Invariants (`REQ-UI-509.11`)*: Visual layout, padding, typography, animations, and Imperial unit parity (`REQ-UI-508`) across all 5 filter bottom sheets and chip rows SHALL remain visually indistinguishable.

**Requirement Archaeology & Chesterton's Fence Audit:**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-UI-509`, refining `REQ-UI-157` (*Workout Filter*), `REQ-UI-187` (*Cluster Filter*), `REQ-UI-425` (*Elevation Filter*), `REQ-UI-466` (*Known Locations Filter*), `REQ-UI-468` (*Clear All Contract*), and `REQ-UI-508` (*Imperial Unit Parity*). Targets `FilterSearchField.kt`, `NumericIntervalFilterSection.kt`, `StartLocationFilterSection.kt`, bottom sheets, and chip rows.
2. *Historical Origin & Commit Trace*: Sprints 2026-40.4 (`ATT-1276`), 2026-42.2 (`ATT-1593`), 2026-45.12 (`ATT-5888`), and 2026-46.1 (`ATT-6168`).
3. *Root Reason for Existing Formulation*: Sheets and chip rows were built iteratively per list screen prior to ViewModel transformer unification; state and callbacks grew organically without shared input primitives.
4. *Preservation of Core Invariants*: Zero UI layout or interaction regression, intermediate text buffer typing preserved, `ActiveFilterChipsRowClearAllContractTest` preserved, 100% unit test pass rate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `FilterSearchField` rendered with query `"tempo"`,
• *When* the clear icon is tapped,
• *Then* `query` becomes empty and the field displays hint text.
• *Given* an athlete typing `"1."` into a distance interval text field,
• *When* recomposition occurs,
• *Then* the field preserves `"1."` without collapsing to `1` or clearing.
• *Given* `StartLocationFilterSection` with infrequent locations (`hitCount < 5`),
• *When* the athlete toggles "Show all",
• *Then* the full location list is displayed.
• *Given* `ActiveFilterChipsRow` with an active query filter,
• *When* the query chip remove icon is clicked,
• *Then* `onUpdateCriteria` receives `{ it.copy(query = "") }`.

**Invariants**: Decoupled text buffers preserved for in-progress typing; `ActiveFilterChipsRowClearAllContractTest` 100% compliant; Imperial unit parity (`REQ-UI-508`) preserved; 100% clean-room test pass rate.
### REQ-UI-510: Package-Wide Presentation & UI Layer Repository Encapsulation (Phase A Hardening) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-510`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClustersViewModel.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/trackingtabs/TrackingTabsViewModel.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/athleteprofile/AthleteProfileViewModel.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/components/strava/StravaActivitySection.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/components/export/ExportStatusDataProvider.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutDataMapper.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/MapInitialLocationResolver.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/migration/ImportBackupTabsScreen.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/activities/MainActivityWithNavigation.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/editworkout/EditWorkoutViewModel.kt`
- **Rationale**: Phase A (`ATT-432`) eliminated direct database manager instantiations in four initial presentation entry points, but residual call sites remained across `ui/` and `activities/`. To enforce clean architecture (SWE.2) and prevent database coupling leaks in the presentation layer, all remaining UI and activity call sites SHALL interact exclusively with domain repositories, and `RepositoryUiCleanlinessContractTest` SHALL be expanded into a recursive package-wide architectural guard.
- **Description**:
  1. *Presentation Layer DatabaseManager Sweep (`REQ-UI-510.1`)*: `WorkoutClustersViewModel.kt`, `TrackingTabsViewModel.kt`, `AthleteProfileViewModel.kt`, `StravaActivitySection.kt`, `ExportStatusDataProvider.kt`, `WorkoutDataMapper.kt`, `MapInitialLocationResolver.kt`, `ImportBackupTabsScreen.kt`, `MainActivityWithNavigation.kt`, and `EditWorkoutViewModel.kt` SHALL route all database queries and mutations through domain repositories (`KnownLocationsRepository`, `WorkoutRepository`, `SegmentsRepository`, `ExportStatusRepository`, `EquipmentRepository`, `DeviceDataRepository`, `SportTypesRepository`), completely eliminating direct calls to `*DatabaseManager.getInstance(...)` and `*DbHelper.getInstance(...)`.
  2. *Domain Repository Presentation Delegation (`REQ-UI-510.2`)*: Domain repositories SHALL expose all necessary query and mutation delegates: `KnownLocationsRepository`: `upsertLocationByGeofence`, `updateLocation`, `getMyLocation`; `WorkoutRepository`: `getWorkoutTrainingLoadRecords`, `getCardioPowerDynamicsFitnessTrendSamples`; `SegmentsRepository`: `allSegmentSummaries`; `ExportStatusRepository`: `getExportRows`; `EquipmentRepository`: `equipmentItems`; `DeviceDataRepository`: `getActiveDeviceIdsForWorkout`; `SportTypesRepository`: default sports and sport resolution.
  3. *Package-Wide AST Presentation Cleanliness Contract (`REQ-UI-510.3`)*: `RepositoryUiCleanlinessContractTest` SHALL recursively inspect all source files under `app/src/main/java/com/atrainingtracker/trainingtracker/ui/` and `app/src/main/java/com/atrainingtracker/trainingtracker/activities/` (excluding `*Repository.kt` and `MapFragmentWithTrackViewModel.kt` reserved for `ATT-6692`).
  4. *Package-Wide AST Presentation Cleanliness Contract (`REQ-UI-510.4`)*: Zero direct `*DatabaseManager.getInstance(...)` or `*DbHelper.getInstance(...)` invocations SHALL exist across all scanned presentation classes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* presentation layer files across `ui/` and `activities/`,
• *When* audited by `RepositoryUiCleanlinessContractTest`,
• *Then* zero direct `*DatabaseManager.getInstance` or `*DbHelper.getInstance` invocations exist.
• *Given* athletes viewing workout clusters, athlete profiles, Strava sections, tracking tabs, or export statuses,
• *When* loading presentation data,
• *Then* all metrics, locations, and device records load with 100% data fidelity via repository delegates on `Dispatchers.IO`.

**Invariants**: Zero SQLite schema alterations; all repository I/O dispatched off main thread; 100% test pass rate across UI and ViewModel tests.

### REQ-UI-512: Mounting RadarSettingsSection as TuningAccordionSection in AdvancedTuningScreen and AdvancedTuningDialog [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-512`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `AdvancedTuningDialog.kt`, `RadarSettingsSection.kt`, `strings_radar.xml`
- **Rationale**: `RadarSettingsSection.kt` provides settings for cycling radar edge overlay, audio/haptic alerts, brake light, and Strava summary (`ATT-8672` retired the built-in traffic simulator). The system SHALL mount `RadarSettingsSection` as a collapsible `TuningAccordionSection` under Block 2 ("Sensoren & GPS") in `AdvancedTuningScreen.kt`, backed by a dynamic summary subtitle in `AdvancedTuningAccordion.kt` and 100% 9-language localization parity.
- **Description**:
  1. *TuningSection Enum Extension (`REQ-UI-512.1`)*: `TuningSection` in `AdvancedTuningAccordion.kt` SHALL include `CYCLING_RADAR`, positioned in athletic sequence within Block 2 ("Sensoren & GPS") following `SENSORS_GPS`.
  2. *Dynamic Subtitle Formatter (`REQ-UI-512.2`)*: `TuningSubtitleFormatter` SHALL provide `formatCyclingRadarSubtitle(...)` reflecting a concise summary of screen edge side, audio alert mode, and tail light default mode.
  3. *Accordion Mounting & Collapsed Default (`REQ-UI-512.3`)*: `AdvancedTuningScreen.kt` SHALL mount `RadarSettingsSection` wrapped in `TuningAccordionSection` using icon `Icons.Default.Sensors`, title `R.string.tuning_cat_cycling_radar`, and the dynamic subtitle, defaulting to initially collapsed (`expandedSections = emptySet()`) per Design Guidelines §3.
  4. *Visual Alignment & Padding Hygiene (`REQ-UI-512.4`)*: Inner containers in `RadarSettingsSection.kt` SHALL avoid nested `ElevatedCard`s inside `TuningAccordionSection` (`ATT-7536`).
  5. *Modularity Constraint (`REQ-UI-512.5`)*: Settings components in `com.atrainingtracker.trainingtracker.ui.settings.tuning.*` SHALL remain modularly decomposed into dedicated category and control composables without monolithic coupling.
  6. *9-Language Parity (`REQ-UI-512.6`)*: `tuning_cat_cycling_radar` SHALL be localized across all 9 supported locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* default advanced tuning configuration,
• *When* viewing Expert Settings,
• *Then* `CYCLING_RADAR` is listed under Block 2 in collapsed state displaying the summary subtitle (edge side, alert mode, light mode).
• *Given* an expanded `CYCLING_RADAR` section,
• *When* rendered,
• *Then* settings align flush with sibling accordion bodies without double horizontal inset.

**Invariants**: Zero schema migrations; settings persist immediately to `TuningPreferencesDataStore`; strict $< 400$ LOC limit across `ui/settings/tuning/`.

### REQ-UI-513: Unified Fitness & Physiology Analytical Hub, Training Drawer Streamlining, and Dedicated Settings Training Zones [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-513`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AppNavigationDrawer.kt`, `NavRoutes.kt`, `AthleteProfileScreen.kt`, `PeriodsTabsScreen.kt`, `PeriodsViewModel.kt`, `ZoneSettingsScreen.kt`, `strings.xml` (all 9 locales)
- **Rationale**: Fragmented athlete analytics across Periods, Morning HRV, and Athlete Profile degrade scannability and confuse static settings with time-series trends. The system SHALL streamline the *Training* drawer group (4 core destinations, extended with *Races & Epics* below *Fitness & Physiology* per `REQ-REV-019.1` / `ATT-9774`), remove `HrvReadinessTrendCard` from `PeriodsTabsScreen`, consolidate longitudinal fitness and recovery analytics into a 4-tab **Fitness & Physiology** hub with a shared `MetricsTimeRange` X-axis, and restore **Training Zones** as a dedicated top-level destination inside the *Settings* drawer group.
- **Description**:
  1. *Training Drawer Streamlining (`REQ-UI-513.1`, extended `REQ-REV-019.1` / `ATT-9774`)*:
     - The *Training* drawer group (`drawer__training`) in `AppNavigationDrawer.kt` SHALL contain 5 items in sequence (`Start Tracking`, `Workouts`, `Periods`, `Fitness & Physiology`, `Races & Epics`) with standalone `drawer_morning_hrv` retired from top-level drawer items.
  2. *Settings Drawer Items Ordering (`REQ-UI-513.2`, extended `REQ-MAP-072.4` / `ATT-9862`)*:
     - The *Settings* drawer group (`drawer__settings`) in `AppNavigationDrawer.kt` SHALL contain 8 release items in order (`Trainings Zonen`, `Sportarten`, `Tracking Tabs`, `Display`, `Offline-Karten`, `Auto-Pause`, `Maßeinheiten`, `Experten-Einstellungen`, plus debug-only `Developer Menu` in debug builds) with `isDrawerItemSelected` recognizing `R.id.drawer_training_zones` independently from `R.id.drawer_athlete_profile` and auto-expanding `Settings` when `R.id.drawer_offline_maps` is selected.
  3. *Clean Periods Screen Decoupling (`REQ-UI-513.3`)*:
     - `PeriodsTabsScreen.kt` and `PeriodsViewModel.kt` SHALL strictly display calendar volume aggregations, removing `HrvReadinessTrendCard` and unnecessary `HrvReadinessRepository` loading overhead.
  4. *Unified Fitness & Physiology Analytical Hub (`REQ-UI-513.4`, refined `ATT-9792`, `ATT-9952`, `ATT-10012`, `ATT-10431`)*:
     - `AthleteProfileScreen.kt` (Fitness & Physiology) SHALL resolve tabs via `resolveFitnessHubTabs(enablePmcModel: Boolean, enableCardioPowerDynamics: Boolean, hasMmpBenchmarks: Boolean = false): List<Int>` in daily-workflow priority order inside `PrimaryScrollableTabRow` + `HorizontalPager` with standard fixed header `LayoutConstants.HEADER_TITLE_ROW_HEIGHT`, shared `MetricsTimeRange` (`1M | 3M | 6M | 1Y | All`) X-axis, active-tab identity preservation, and safe clamping (`0..tabTitleResIds.lastIndex`) on dynamic tab shrinkage:
       - **Tab 1 (Conditional): Fitness & Fatigue / PMC (`R.string.fitness_tab_pmc`)**: Displayed first (default landing tab when `enablePmcModel == true`) with `CTL / ATL / TSB / ACWR` + Ramp Rate KPI summary tiles and `PerformanceManagementChartCard` defaulting to `MetricsTimeRange.THREE_MONTHS` (`90` days, `REQ-UI-495.4`); omitted entirely when `enablePmcModel == false` (no empty placeholder card).
       - **Tab 2: HRV & Readiness (`R.string.fitness_tab_hrv`)**: Always visible (default landing tab when `enablePmcModel == false`) with "Measure Morning HRV" CTA launching `MorningHrvCheckScreen`, empty-state onboarding card when 0 readings exist in `HrvReadiness.db`, `HrvReadinessTrendCard`, and chronological history log with edit/delete support.
       - **Tab 3: Wellness (`R.string.fitness_tab_wellness`)**: Always visible dedicated 3-lane morning wellness tab immediately after *HRV & Readiness* (`REQ-HRV-056.1`, `ATT-9952`).
       - **Tab 4: Body & Thresholds (`R.string.fitness_tab_body`)**: Always visible baseline physiological inputs and thresholds (Weight, Resting HR, FTP, CP, W', W/kg) with `+` Add Entry action visible in top header bar strictly when viewing `Body & Thresholds`, `AthleteMetricTimeSeriesChart`, and filterable History Log.
       - **Tab 5 (Conditional): Power Curve (MMP) (`R.string.fitness_tab_mmp`)**: Conditionally displayed directly after *Body & Thresholds* strictly when `hasMmpBenchmarks == true` (`REQ-SET-138.2`), and omitted entirely when `hasMmpBenchmarks == false`.
       - **Tab 6 (Conditional): Cardio-Power (`R.string.fitness_tab_cardio_power`)**: Longitudinal `CardioPowerTrendsCard` (`Fresh HR@200W`, Time Constant `τ`, Slope `1/K`), conditionally displayed when `enableCardioPowerDynamics == true`.
  5. *Dedicated Settings Training Zones Hub (`REQ-UI-513.5`)*:
     - `NavRoutes.TRAINING_ZONES` SHALL route directly to `ZoneSettingsScreen` in `ZonesSettingsActivity.kt` hosting the 3 zone configuration tabs (`HR Run`, `HR Bike`, `Power Bike`), Zone Calculator dialog, and Zone History dialog.
  6. *9-Language Localization Parity (`REQ-UI-513.6`)*:
     - All new and updated string resources (`drawer_fitness_physiology`, tab titles, empty states, button CTAs) SHALL be localized with 100% parity across `values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the navigation drawer,
• *When* expanded,
• *Then* the Training group contains 5 items in canonical order (`Start Tracking`, `Workouts`, `Periods`, `Fitness & Physiology`, `Races & Epics`) and Settings contains `Training Zones`.
• *Given* the Periods screen,
• *When* opened,
• *Then* it displays only calendar volume bars with zero HRV trend card overhead.
• *Given* the Fitness & Physiology hub,
• *When* opened with all models enabled (`enablePmcModel = true`, `hasMmpBenchmarks = true`, `enableCardioPowerDynamics = true`),
• *Then* tabs appear in daily-workflow order `[PMC, HRV & Readiness, Wellness, Body & Thresholds, Power Curve (MMP), Cardio-Power]`, landing directly on PMC with `3M` selected by default and showing `+` Add Entry only when viewing Body & Thresholds.
• *Given* `enablePmcModel = false` in Expert Settings,
• *When* opening Fitness & Physiology,
• *Then* the PMC tab is completely omitted from the tab row and the screen lands directly on `HRV & Readiness`, followed by `Wellness`, `Body & Thresholds`, optional `Power Curve (MMP)`, and optional `Cardio-Power`.
• *Given* selecting Training Zones from Settings,
• *When* opened,
• *Then* it loads `ZoneSettingsScreen` with the 3 zone tabs, calculator, and history dialogs.

**Archaeology (Chesterton's Fence)**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-397.1` & `REQ-UI-397.2` (*Consolidated Equipment & Profile/Zones Destinations*, Sprint 2026-42.7, ATT-3851), `REQ-UI-405.1` (*Training Drawer Order*, Sprint 2026-42.7, ATT-3928), and `REQ-PER-033.5` (*HRV Trend in Periods*, Sprint 2026-46.1, ATT-3557).
2. *Historical Origin & Commit Trace*: Commit `b660ef43` (ATT-3704), commit `8471b409` (ATT-3851), Sprint 2026-46.1 (ATT-3557), `ATT-7531` (Body-first ordering), `ATT-10012` (MMP after Body), and `ATT-10431` (daily-workflow ordering placing PMC, HRV, and Wellness ahead of slowly-changing Body, MMP, and Cardio-Power reference tabs).
3. *Root Reason for Existing Formulation*: `ATT-7531` placed Body & Thresholds first when PMC/HRV/Wellness were newer additions; once athletes began opening Fitness & Physiology daily for load/readiness/wellness checks, placing reference tabs ahead of daily tabs added unnecessary horizontal swiping on every visit.
4. *Preservation of Core Invariants*: All conditional visibility flags (`enablePmcModel`, `hasMmpBenchmarks`, `enableCardioPowerDynamics`), semantic tab identity preservation on dynamic list changes, `+` Body Weight action scoping to `bodyTabIndex`, zone calculation/editing capabilities, historical athlete metric entries, morning HRV records, and backward-compatible route mappings (`NavRoutes.ATHLETE_PROFILE`, `NavRoutes.TRAINING_ZONES`) remain 100% intact.

**Invariants**: DataStore zone persistence preserved; SQLite database tables (`HrvReadiness.db`, `AthleteMetricsDb`) unchanged; navigation deep-links backward-compatible; WCAG AA contrast maintained.

### REQ-UI-514: Dedicated ANT+ (bike_radar) and Bluetooth LE (bt_bike_radar) Vector Sensor Badges for DeviceType.BIKE_RADAR [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-514`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/res/drawable/bike_radar.xml`, `app/src/main/res/drawable/bt_bike_radar.xml`, `UIHelper.java`, `DeviceData.kt`, `VectorAssetResolutionContractTest.kt`
- **Rationale**: When `DeviceType.BIKE_RADAR` devices are discovered or paired over ANT+ or Bluetooth LE, they currently fall back to generic protocol icons (`ant_logo` or `logo_protocol_bluetooth`). The system SHALL provide dedicated, mathematically constructed vector drawables (`bike_radar.xml` and `bt_bike_radar.xml`) following the established design language of the sensor badge family (REQ-UI-375, REQ-UI-442), wire them into `UIHelper` and `DeviceData`, and enforce Rule 37 geometric constraints.
- **Description**:
  1. *ANT+ Radar Badge Geometry & Typography (`REQ-UI-514.1`)*: `app/src/main/res/drawable/bike_radar.xml` SHALL define a `48dp x 48dp` vector drawable with `96x96` viewport.
  2. *ANT+ Radar Badge Geometry & Typography (`REQ-UI-514.2`)*: Background badge SHALL be `#000000` rounded rectangle with corner radius $r=10.0$ (`M 10,0 L 86,0 A 10,10 0 0,1 96,10 ...`).
  3. *ANT+ Radar Badge Geometry & Typography (`REQ-UI-514.3`)*: Foreground SHALL render standard white silhouette cyclist matching `bike_pwr.xml`.
  4. *ANT+ Radar Badge Geometry & Typography (`REQ-UI-514.4`)*: Radar emission motif SHALL render concentric analytical arcs radiating backward behind the cyclist's saddle/seatpost with origin $(36.0, 26.0)$, radii $[8.0, 14.0, 20.0]$, spanning from $+50^\circ$ up (angle $230^\circ$) to $-25^\circ$ down (angle $155^\circ$), maintaining $\ge 3.0$ units visual separation from the rear wheel ($y_{\text{wheel}} \ge 39.0$), cyclist back/saddle, and card border, with all arc endpoints staying cleanly above the rear wheel ($y \le 35.0$).
  5. *ANT+ Radar Badge Geometry & Typography (`REQ-UI-514.5`)*: Bottom abbreviation label SHALL render bold uppercase `RDR` centered at $y \in [75.5, 90.5]$ with `android:fillType="evenOdd"` for punch-out transparency on glyph `D` and `R`.
  6. *Bluetooth LE Radar Badge Geometry & Typography (`REQ-UI-514.6`)*: `app/src/main/res/drawable/bt_bike_radar.xml` SHALL define a `48dp x 48dp` vector drawable with `144x144` viewport.
  7. *Bluetooth LE Radar Badge Geometry & Typography (`REQ-UI-514.7`)*: Background badge SHALL be full-bleed `#0A3D91` rounded rectangle ($r=22.0$) spanning `0..144` (`M 22,0 L 122,0 A 22,22 0 0,1 144,22 ...`).
  8. *Bluetooth LE Radar Badge Geometry & Typography (`REQ-UI-514.8`)*: Cyclist motif SHALL be horizontally centered using `<group android:translateX="18.18">` matching canonical `bt_bike_pwr.xml`, containing the unmodified clean cyclist silhouette (18 paths) with zero saddle emission overlays.
  9. *Bluetooth LE Radar Badge Geometry & Typography (`REQ-UI-514.9`)*: Top-left quadrant ($x \approx 12..44, y \approx 17..36$) SHALL embed canonical radar wave mini-icon group `mini_icon_radar` with zero geometric collisions against the cyclist silhouette or viewport boundaries.
  10. *Bluetooth LE Radar Badge Geometry & Typography (`REQ-UI-514.10`)*: The radar mini-icon SHALL comprise a single circular source dot (constructed with true diameter chord $\Delta x = 2r$ or equivalent single-center circle geometry, precluding double-circle / 'snowman' rendering) and concentric radar wave arcs radiating rearward (left-facing) toward oncoming traffic, maintaining uniform radial band thickness and zero pinched crescent artifacts.
  11. *Bluetooth LE Radar Badge Geometry & Typography (`REQ-UI-514.11`)*: Bottom abbreviation label SHALL render bold uppercase `RDR` centered at $y \in [113.25, 135.75]$ with `android:fillType="evenOdd"`.
  12. *Protocol Icon Resolution (`REQ-UI-514.12`)*: `UIHelper.getIconId(DeviceType.BIKE_RADAR, Protocol.ANT_PLUS)` and `DeviceData.getIconId(DeviceType.BIKE_RADAR, Protocol.ANT_PLUS)` SHALL return `R.drawable.bike_radar`.
  13. *Protocol Icon Resolution (`REQ-UI-514.13`)*: `UIHelper.getIconId(DeviceType.BIKE_RADAR, Protocol.BLUETOOTH_LE)` and `DeviceData.getIconId(DeviceType.BIKE_RADAR, Protocol.BLUETOOTH_LE)` SHALL return `R.drawable.bt_bike_radar`.
  14. *Rule 37 Vector Quality & Contract Test Coverage (`REQ-UI-514.14`)*: All `<path>` elements in both radar drawables MUST contain $\le 45$ `L` commands and use analytical curve commands (`A`, `C`, or `Q`).
  15. *Rule 37 Vector Quality & Contract Test Coverage (`REQ-UI-514.15`)*: `VectorAssetResolutionContractTest.kt` SHALL include `bike_radar` and `bt_bike_radar` in DOM validity, color token, Rule 37 complexity, geometric bounding-box non-overlap, and resolution tests.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-375` (*Mathematical VectorDrawable Migration*, `ATT-2859`) and `REQ-UI-442` (*Full-Bleed Badge Geometry & Uppercase Labels for Bluetooth LE Sensor Drawables*, `ATT-4956`, `ATT-5201`). Targets `app/src/main/res/drawable/bike_radar.xml`, `app/src/main/res/drawable/bt_bike_radar.xml`, `UIHelper.java`, `DeviceData.kt`, and `VectorAssetResolutionContractTest.kt`.
2. *Historical Origin & Commit Trace*: `ATT-2859` (`15c74685`, Sprint 2026-42.7) established 96x96 ANT+ sensor vector badges with black rounded rectangle and 3-letter uppercase labels. `ATT-4956` (`be03a5bc14`, Sprint 2026-45.1) and `ATT-5201` (`43de6fd0`, Sprint 2026-45.5) established 144x144 full-bleed BLE badges with official `#0A3D91` color, centered cyclist (`translateX=18.18`), and top-left mini-icons. `ATT-7518` (Sprint 2026-46.5) corrected `mini_icon_radar` geometry, eliminating the double-circle dot artifact and pinched crescents to render concentric rearward radar wave bands.
3. *Root Reason for Existing Formulation*: When `DeviceType.BIKE_RADAR` was introduced in `ATT-5083`, dedicated vector drawables were deferred, falling back to generic protocol logos. This creates visual inconsistency in sensor pairing and equipment screens where all other 7 sensor types have dedicated protocol badges.
4. *Preservation of Core Invariants*: Full-bleed badge geometry `0..144` ($r=22.0$), official `#0A3D91` Bluetooth badge token, `#000000` ANT+ badge token, bold uppercase typography with `evenOdd`, Rule 37 geometric constraints ($\le 45$ `L` commands, analytical curves), and 100% backward compatibility for all existing `DeviceType` icon mappings are strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `DeviceType.BIKE_RADAR` connected via `Protocol.ANT_PLUS`,
• *When* querying `UIHelper.getIconId` or `DeviceData.getIconId`,
• *Then* `R.drawable.bike_radar` is returned.
• *Given* `DeviceType.BIKE_RADAR` connected via `Protocol.BLUETOOTH_LE`,
• *When* querying `UIHelper.getIconId` or `DeviceData.getIconId`,
• *Then* `R.drawable.bt_bike_radar` is returned.
• *Given* `bike_radar.xml` and `bt_bike_radar.xml`,
• *When* evaluated by `VectorAssetResolutionContractTest`,
• *Then* both files parse as valid `<vector>` DOMs, satisfy Rule 37 ($\le 45$ `L` commands per path, analytical curves), conform to color tokens (`#000000` / `#0A3D91`), and render bold `RDR` labels with `evenOdd`.

**Invariants**: Pure UI asset and mapping addition; zero changes to sensor drivers, database schemas, or tracking engine; 100% test pass rate across vector contract tests.

### REQ-UI-517: Standardize Root-Drawer Hamburger Menu vs Pushed Back Arrow Contract and Training and Maps Screen Headers [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-517`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `MainActivityWithNavigation.kt`, `WorkoutTabsScreen.kt`, `PeriodsTabsScreen.kt`, `SegmentsTabsScreen.kt`, `RouteTabbedScreen.kt`, `WorkoutClustersTabsScreen.kt`, `KnownLocationsScreen.kt`
- **Rationale**: In `ATrainingTrackerApp.kt`, drawer swipe-to-open is intentionally restricted to a narrow 40 dp left-edge interceptor (`REQ-UI-161`). However, only 6 of 18 drawer destinations render a Hamburger Menu icon (`Icons.Default.Menu`), leaving primary top-level views (`Workouts`, `Periods`, `Segments`, `Routes`, `Lieblingsorte`) without any visible navigation button. Furthermore, opening filtered Workouts from `Periods` or `Equipment` calls `navigateToDrawerItem`, resetting the backstack to `START_TRACKING` and preventing system Back from returning to the caller. The system SHALL distinguish Drawer-root destinations from pushed contextual destinations and establish a consistent leading navigation contract across all Training and Maps views.
- **Description**:
  1. *Deterministic Route Contract (`REQ-UI-517.1`)*: `NavRoutes.WORKOUTS` and `NavRoutes.LOCATIONS` SHALL support an optional query parameter `pushed: Boolean = false` (`ARG_PUSHED = "pushed"`).
  2. *Deterministic Route Contract (`REQ-UI-517.2`)*: Helper builders `NavRoutes.workouts(pushed: Boolean = false)` and `NavRoutes.locations(clusterId: Long? = null, pushed: Boolean = false)` SHALL construct type-safe route strings.
  3. *Pushed Destination Backstack & Interceptor Contract (`REQ-UI-517.3`)*: When a destination is pushed (`isPushed == true`), the root 40 dp left-edge drawer interceptor in `ATrainingTrackerApp.kt` SHALL be deactivated.
  4. *Pushed Destination Backstack & Interceptor Contract (`REQ-UI-517.4`)*: Pushed screens SHALL display `Icons.AutoMirrored.Filled.ArrowBack` with `R.string.back` contentDescription.
  5. *Pushed Destination Backstack & Interceptor Contract (`REQ-UI-517.5`)*: Tapping the back button or pressing system Back SHALL pop back to the origin caller and clear contextual filter criteria (`WorkoutFilterCriteria`, `ClusterFilterCriteria`).
  6. *Pushed Destination Backstack & Interceptor Contract (`REQ-UI-517.6`)*: `MainActivityWithNavigation.startWorkoutSummaryListFromPeriod()` and `navigateToFilteredWorkouts()` SHALL push `NavRoutes.workouts(pushed = true)` onto `navController`.
  7. *Root Destination Drawer Contract (`REQ-UI-517.7`)*: When opened as a top-level drawer destination (`isPushed == false`), screens SHALL display `Icons.Default.Menu` with `R.string.navigation_drawer_open` contentDescription.
  8. *Root Destination Drawer Contract (`REQ-UI-517.8`)*: Tapping it SHALL open `AppNavigationDrawer` via `drawerController.openDrawer()`.
  9. *Root Destination Drawer Contract (`REQ-UI-517.9`)*: The 40 dp left-edge drawer interceptor SHALL remain active when `isPushed == false`.
  10. *Collapsible Header Leading-Icon Alignment (`REQ-UI-517.10`)*: Headers in `WorkoutTabsScreen`, `PeriodsTabsScreen`, `SegmentsTabsScreen`, `RouteTabbedScreen`, `WorkoutClustersTabsScreen`, and `KnownLocationsScreen` SHALL standardize leading `IconButton` placement (48 dp target, `start = 4.dp`), tint (`MaterialTheme.colorScheme.onPrimaryContainer`), and `titleLarge` text spacing, ensuring zero horizontal or vertical title jump when navigating between drawer destinations.
  11. *Sub-View Drill-Down Integrity (`REQ-UI-517.11`)*: In-screen detail views (`TrackOnMapScreen`, `EditWorkoutScreen`, `PeriodMapScreen`, `RouteOnMapScreen`, `WorkoutClusterHeatmapScreen`) SHALL retain `Icons.AutoMirrored.Filled.ArrowBack` and return to their parent list when tapped.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the athlete selects Workouts, Periods, Segments, Routes, or Lieblingsorte from `AppNavigationDrawer`,
• *When* the destination screen renders at its top level,
• *Then* the header SHALL display the Hamburger Menu button (`Icons.Default.Menu`) and tapping it SHALL open `AppNavigationDrawer`.
• *Given* the athlete opens Workouts from Periods, Start Locations, Equipment, or Sport Types (or opens Lieblingsorte from Start Locations),
• *When* the destination renders,
• *Then* the header SHALL display `Icons.AutoMirrored.Filled.ArrowBack` and tapping it or pressing system Back SHALL pop back to the caller screen and clear contextual filter criteria.
• *Given* the athlete switches between any of the top-level Training and Maps tabbed views,
• *When* observing the header title and leading icon,
• *Then* there SHALL be zero horizontal or vertical title shift.

**Invariants**: All 21 navigation drawer destinations in `NavRoutes` preserved; `REQ-UI-161` 40 dp threshold preserved for root screens; `REQ-UI-162` LIFO back handling hierarchy preserved.

### REQ-UI-518: Standardize Context-Aware Hamburger Menu vs Back Arrow Contract Across Secondary Drawer Groups (Sensors, Equipment, Backup, Sport Types, Zones, Settings, Support) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-518`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `DevicesTabbedScreen.kt`, `EquipmentTabsScreen.kt`, `ImportBackupTabsScreen.kt`, `SportTypesTabsScreen.kt`, `ZonesSettingsActivity.kt`, `AdvancedTuningScreen.kt`, `SupporterScreen.kt`, `TipsGuideScreen.kt`
- **Rationale**: Completing Part 1 (`ATT-7313`), this requirement standardizes the context-aware Hamburger Menu vs Back Arrow navigation contract across all remaining secondary drawer destinations (`My Stuff`, `Online Communities`, `Settings`, `Info & Support`). Previously, four tabbed screens lacked a leading navigation button entirely, three top-level screens unconditionally displayed Back Arrow even when opened from the drawer, and Training Zones unconditionally displayed Hamburger Menu even when pushed above My Sensors via onboarding pairing banners.
- **Description**:
  1. *Tabbed Secondary Headers Contract (`REQ-UI-518.1`)*: `DevicesTabbedScreen.kt`, `EquipmentTabsScreen.kt` (for `EQUIPMENT`, `BIKES`, and `SHOES`), `ImportBackupTabsScreen.kt`, and `SportTypesTabsScreen.kt` SHALL add a leading navigation `IconButton` to the `primaryContainer` header row.
  2. *Tabbed Secondary Headers Contract (`REQ-UI-518.2`)*: When opened as a root destination from `AppNavigationDrawer`, the button SHALL render `Icons.Default.Menu` with `R.string.navigation_drawer_open` accessibility description and open the drawer on click.
  3. *Tabbed Secondary Headers Contract (`REQ-UI-518.3`)*: When pushed above another destination, the button SHALL render `Icons.AutoMirrored.Filled.ArrowBack` with `R.string.back` accessibility description and navigate back on click.
  4. *Tabbed Secondary Headers Contract (`REQ-UI-518.4`)*: The header row SHALL maintain `padding(start = 4.dp, end = 16.dp)`, `IconButton` size 48 dp, tint `MaterialTheme.colorScheme.onPrimaryContainer`, and 4 dp start padding on the title text, enforcing a consistent 56 dp start offset without visual jumps across tab switches.
  5. *Training Zones Context-Aware Navigation (`REQ-UI-518.5`)*: In `ZonesSettingsActivity.kt` / `ATrainingTrackerApp.kt`, `ZoneSettingsScreen` SHALL display `Icons.Default.Menu` with localized `R.string.navigation_drawer_open` description when opened directly from `drawer_training_zones`.
  6. *Training Zones Context-Aware Navigation (`REQ-UI-518.6`)*: When pushed above `My Sensors` via pairing onboarding banners (`onNavigateToZones` with `promptReason != null` or `pushed == true`), `ZoneSettingsScreen` SHALL display `Icons.AutoMirrored.Filled.ArrowBack` with `R.string.back` description.
  7. *Training Zones Context-Aware Navigation (`REQ-UI-518.7`)*: Tapping it SHALL pop back to the origin caller.
  8. *Settings & Support TopAppBar Navigation Contract (`REQ-UI-518.8`)*: `AdvancedTuningScreen.kt`, `SupporterScreen.kt`, and `TipsGuideScreen.kt` SHALL accept an optional `onOpenDrawer: (() -> Unit)? = null` callback alongside `onNavigateBack`.
  9. *Settings & Support TopAppBar Navigation Contract (`REQ-UI-518.9`)*: When opened as root drawer destinations from `AppNavigationDrawer`, they SHALL render `Icons.Default.Menu` (`R.string.navigation_drawer_open`).
  10. *Settings & Support TopAppBar Navigation Contract (`REQ-UI-518.10`)*: When pushed above another view, they SHALL render `Icons.AutoMirrored.Filled.ArrowBack` (`R.string.back` / `R.string.cancel`).
  11. *Settings & Support TopAppBar Navigation Contract (`REQ-UI-518.11`)*: `AdvancedTuningScreen`'s bottom `Save / Cancel` bar SHALL remain fully functional in both drawer-root and pushed modes.
  12. *Pushed Destination Interceptor Suppression (`REQ-UI-518.12`)*: When any of the secondary screens are pushed (`isCurrentScreenPushed == true`), the root 40 dp left-edge drawer interceptor in `ATrainingTrackerApp.kt` SHALL be deactivated to prevent gesture conflicts with child views and system predictive back.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the athlete opens `My Sensors`, `Equipment`, `Import & Backup`, `Sport Types`, `Training Zones`, `Advanced Tuning`, `Supporter`, or `Tips & Guide` from `AppNavigationDrawer`,
• *When* the destination screen renders at its top level,
• *Then* the header SHALL display `Icons.Default.Menu` and tapping it SHALL open `AppNavigationDrawer`.
• *Given* the athlete navigates to `Training Zones` from `My Sensors` via a sensor pairing banner, or navigates to `Supporter` from `My Sensors` / `Equipment`, or navigates to `Advanced Tuning` from `Display Settings` / `WorkoutClustersScreen`,
• *When* the target screen renders above the origin caller,
• *Then* the header SHALL display `Icons.AutoMirrored.Filled.ArrowBack` and tapping it SHALL pop back to the origin caller.
• *Given* all newly added Hamburger and Back `IconButton` controls across `:app` and `:banalservice`,
• *When* inspected in any of the 9 supported locales,
• *Then* every button SHALL provide localized `contentDescription` (`navigation_drawer_open` or `back` / `cancel`) and align to the 56 dp title baseline.

**Invariants**: All 21 navigation drawer destinations in `NavRoutes` preserved; `REQ-UI-161` 40 dp threshold preserved for root screens; `REQ-UI-162` LIFO back handling hierarchy preserved; zero regressions on existing deep links.

### REQ-UI-525: Configurable Morning HRV Check Launch Button on Start Tracking Screen (ATT-9798) [Verified]
- **Target Release**: `V5.0.0`
- **Tickets**: `ATT-7532`, `ATT-7740`, `ATT-8469`, `ATT-9764`, `ATT-9798`
- **Tests**: `TST-UI-525`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TuningPreferencesDataStore.kt`, `DevicesDatabaseManager.java`, `DeviceDataRepository.kt`, `HrvReadinessDatabaseManager.kt`, `HrvReadinessRepository.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `ControlTrackingViewModel.kt`, `TrackingTabsScreen.kt`, `ControlTrackingScreen.kt`, `MorningCheckSection.kt`, `AdvancedTuningScreen.kt`
- **Rationale**: Following `REQ-UI-513`, athletes performing waking morning HRV check-ins require an immediate 1-tap shortcut on the Start screen (`ControlTrackingScreen`) without navigating nested menus. To prevent cockpit clutter during active tracking and avoid irrelevant prompts for athletes without heart rate sensors, after today's reading has been taken, or past morning hours, the launcher must be strictly conditional and user-configurable.
- **Description**:
  1. *Tuning Preferences Configuration (`REQ-UI-525.1`)*: `TuningPreferencesDataStore.kt` and `TuningConfig.kt` SHALL provide `showMorningCheckOnStartScreen: Boolean` (default `true`) and `morningCheckCutoffHour: Int` (`DEFAULT_MORNING_CHECK_CUTOFF_HOUR = 8` [08:00 AM], `MIN_MORNING_CHECK_CUTOFF_HOUR = 6`, `MAX_MORNING_CHECK_CUTOFF_HOUR = 11`, valid range `6..11`; persisted values `> 11` is required to safely clamp to `11` via `.coerceIn(6, 11)`) (`ATT-7740`).
  2. *Tuning Preferences Configuration (`REQ-UI-525.2`)*: These preferences SHALL be surfaced under the Morning Checks & Wellness accordion section (`MorningCheckSection.kt`, `TuningSection.MORNING_CHECK`) in `AdvancedTuningScreen.kt` and `AdvancedTuningDialog.kt` with slider range `6f..11f` (`steps = 4`), localized titles/summaries, 2-digit zero-padded hours (`%02d:00`), and Stage 4 Compose PNG screenshot verification (`Rule 8.5`).
  3. *Tuning Preferences Configuration (`REQ-UI-525.3`)*: The cutoff hour slider (`morningCheckCutoffHour`) SHALL be visible whenever `showMorningCheckOnStartScreen == true || enableMorningSleepAndWellness == true` (`ATT-8469`).
  4. *Paired Heart Rate Sensor Check (`REQ-UI-525.4`)*: `DevicesDatabaseManager.java` SHALL provide `hasPairedHeartRateDevices(): Boolean` which queries SQLite `DEVICES` table for `PAIRED > 0 AND DEVICE_TYPE = 'HRM'`.
  5. *Paired Heart Rate Sensor Check (`REQ-UI-525.5`)*: `DeviceDataRepository.kt` SHALL expose `hasPairedHeartRateDevices(): Boolean` forwarding this query.
  6. *Today's Morning Check & Tracked Workout Completion Check (`REQ-UI-525.6`)*: `HrvReadinessDatabaseManager.kt` SHALL provide `hasCompletedMorningCheck(dateIso: String): Boolean` which queries SQLite `hrv_readiness.db` for the existence of any entry matching `dateIso`.
  7. *Today's Morning Check & Tracked Workout Completion Check (`REQ-UI-525.7`)*: `HrvReadinessRepository.kt` SHALL expose `hasCompletedMorningCheck(dateIso: String): Boolean` and emit a bounded reactive signal observable event stream whenever an HRV or standalone wellness entry is inserted, updated, deleted, or re-pinned (`ATT-9798`).
  8. *Today's Morning Check & Tracked Workout Completion Check (`REQ-UI-525.8`)*: `WorkoutSummariesDatabaseManager.java` and `WorkoutRepository.kt` SHALL expose `hasWorkoutOnDate(localDate: LocalDate): Boolean` (plus `ZoneId`-parameterized DB overload) checking whether any finished workout (`FINISHED = 1`, UTC `TIME_START` mapped to local `[startOfDay, nextDay)` epoch seconds) exists in `WorkoutSummaries.db` for `localDate` (`ATT-9798`).
  9. *Reactive Visibility & Navigation Contract on Start Tracking Screen (`REQ-UI-525.9`)*: `ControlTrackingViewModel.kt` SHALL expose observable UI state (refreshed on `init`, `workoutRepository.workoutMutationEvents`, `TrackingMode` completion `TRACKING`/`PAUSED -> READY`/`IDLE`, and `refreshMorningCheckStatus()`) and observable UI state which evaluates to `true` iff ALL of the following conditions hold: 1. Tracking state is `TrackingMode.READY` (not `RECORDING`, `PAUSED`, or `STOPPED`). 2. Start-screen morning check is active: either `(showMorningCheckOnStartScreen == true && hasPairedHeartRateDevices == true)` OR pure morning sleep & wellness is enabled (`enableMorningSleepAndWellness == true`) (`ATT-8469`). 3. Local system time is before cutoff hour (`LocalTime.now().hour < morningCheckCutoffHour`). 4. No morning HRV check entry exists for today's local date (`!hasCompletedMorningCheck(LocalDate.now().toString())`). 5. No finished workout exists for today's local calendar day (`!hasTrackedWorkoutToday`) (`ATT-9798`).
  10. *Reactive Visibility & Navigation Contract on Start Tracking Screen (`REQ-UI-525.10`)*: `ControlTrackingViewModel.kt` SHALL collect `hrvReadinessRepository.readinessMutationEvents` and `workoutRepository.workoutMutationEvents` for immediate reactive hiding on HRV/wellness save or workout completion and immediate restoration if today's sole check or workout is deleted while still before cutoff (`ATT-9798`).
  11. *Reactive Visibility & Navigation Contract on Start Tracking Screen (`REQ-UI-525.11`)*: `ControlTrackingViewModel.kt` SHALL combine a monotonic evaluation token (`_morningCheckEvaluationToken`, incremented on every `refreshMorningCheckStatus()` call on `ON_RESUME` / Start-tab return so mutable observable state equality `false == false` never conflates away time re-evaluation) with a foreground-only hourly boundary ticker (`morningCheckBoundaryTicks()` using clamped next-hour delay `[1_000 ms, 3_600_000 ms]` and refreshing both `hasCompletedMorningCheck` and `hasWorkoutOnDate` on midnight rollover).
  12. *Reactive Visibility & Navigation Contract on Start Tracking Screen (`REQ-UI-525.12`)*: `TrackingTabsScreen.kt` SHALL collect `isMorningHrvCheckVisible` via `collectAsStateWithLifecycle()` and refresh on both `ON_RESUME` and returning to Start tab `page == 0` in `ScreenMode.TRACKING` (`ATT-9764`, `ATT-9798`).
  13. *Reactive Visibility & Navigation Contract on Start Tracking Screen (`REQ-UI-525.13`)*: In `ControlTrackingScreen.kt` / `TrackingTabsScreen.kt`, when `isMorningHrvCheckVisible == true`, `bottomContent` SHALL render a prominent "Morgendlicher Check" CTA button styled with `RoundedCornerShape(8.dp)`, `Icons.Default.Favorite` (or Heart icon), and localized text `R.string.hrv_morning_check_start_button`.
  14. *Reactive Visibility & Navigation Contract on Start Tracking Screen (`REQ-UI-525.14`)*: Clicking the CTA button SHALL trigger `onNavigateToMorningHrv` navigating to `NavRoutes.MORNING_HRV`.
  15. *Reactive Visibility & Navigation Contract on Start Tracking Screen (`REQ-UI-525.15`)*: Once a morning check entry (either chest-strap HRV reading or standalone sleep & wellness entry via `saveStandaloneWellness()`) is saved for today and the athlete navigates back to the Start screen, the button SHALL immediately auto-hide for the remainder of the calendar day.
  16. *9-Language Localization Parity (`REQ-UI-525.16`)*: All newly introduced string keys (`hrv_morning_check_start_button`, `pref_show_morning_check_title`, `pref_show_morning_check_summary`, `pref_morning_check_cutoff_title`, `pref_morning_check_cutoff_summary`) SHALL be localized across all 9 supported Android resource directories (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete with at least one paired HRM sensor opens `ControlTrackingScreen` in `TrackingMode.READY` before cutoff hour (default 08:00 AM) on a day with no morning check recorded,
• *When* the screen renders,
• *Then* the "Morgendlicher Check" CTA button is visible in `bottomContent` and tapping it navigates to `NavRoutes.MORNING_HRV`.
• *Given* an athlete with `enableMorningSleepAndWellness == true` and zero paired HRM sensors opens `ControlTrackingScreen` in `TrackingMode.READY` before cutoff hour on a day with no morning check recorded,
• *When* the screen renders,
• *Then* the "Morgendlicher Check" CTA button is visible in `bottomContent` and tapping it navigates to `NavRoutes.MORNING_HRV`.
• *Given* the athlete completes and saves today's morning check (HRV check or standalone wellness via `saveStandaloneWellness()`), or a finished workout exists/completes for today's local calendar day, or the local time passes cutoff hour, or both `showMorningCheckOnStartScreen` and `enableMorningSleepAndWellness` are disabled,
• *When* `ControlTrackingScreen` renders, resumes, or receives reactive `readinessMutationEvents` / `workoutMutationEvents`,
• *Then* the CTA button is hidden immediately without requiring an Activity restart; if today's sole check or workout is deleted while still before cutoff, the button reappears reactively (`ATT-9798`).
• *Given* workouts and morning checks exist only for prior local dates before cutoff hour in `TrackingMode.READY`,
• *When* `ControlTrackingScreen` renders,
• *Then* the CTA button remains visible (`ATT-9798`).
• *Given* the athlete opens `MorningCheckSection`,
• *When* `enableMorningSleepAndWellness == true` and `showMorningCheckOnStartScreen == false`,
• *Then* the cutoff hour slider (`morningCheckCutoffHour`) is visible and interactive.
• *Given* the athlete starts a workout (`TrackingMode.RECORDING`),
• *When* the cockpit renders,
• *Then* the CTA button is hidden.
• *Given* any of the 9 supported locales,
• *When* viewing the button or tuning settings,
• *Then* all titles and summaries are localized with 100% parity and no placeholder text.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-UI-525` (`REQ-UI-525.1`, `REQ-UI-525.4`), targeting `TuningPreferencesDataStore.kt`, `TuningConfig.kt`, `MorningCheckSection.kt`, `ControlTrackingViewModel.kt`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-7532` (commit `647ef674d06`), extended to `23:00` in `ATT-7740` (`6267d2c0`), relocated to `MorningCheckSection.kt` in `ATT-8117` (`f628f0a6`), amended in `ATT-7740` (Sprint `2026-47.1`), refined in `ATT-8469` (Sprint `2026-11-16_03_Nacht`), refined in `ATT-9764` (Sprint `2026-11-27_01_Früh`), and refined in `ATT-9798` (Sprint `2026-11-27_03_Nacht`).
3. *Root Reason for Existing Formulation*: Originally, morning check was exclusively linked to chest-strap HRV measurements, gating button visibility strictly on `showMorningCheckOnStartScreen && hasPairedHeartRateDevices`, and hiding the cutoff slider if `showMorningCheckOnStartScreen` was disabled.
4. *Preservation of Core Invariants*: Invariants `TrackingMode == READY`, cutoff hour ceiling `6..11` (default `8`), daily single-completion auto-hide, zero DB schema migration, and strict architectural layering (`RepositoryUiCleanlinessContractTest` zero `*DatabaseManager` in `ui/`) remain strictly preserved.

**Invariants**: Zero database migrations on `devices.db` or `hrv_readiness.db`; zero modifications to existing morning check scoring, baseline corridors, or workout tracking lifecycle; zero background alarms or wake locks.
### REQ-UI-526: Global Physiological Typography Standardization for DFA α1 and α1 [Verified]
- **Target Release**: `V5.0.0`
- **Tickets**: `ATT-7521`
- **Tests**: `TST-UI-526`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `strings_hrv.xml` (all 9 locales), `SensorType.java`, `ZonesSettingsActivity.kt`
- **Rationale**: Detrended Fluctuation Analysis alpha-1 nomenclature was historically inconsistent across the application due to early ASCII representations (`DFA a1` / `a1`) in `strings_hrv.xml`, subscript Greek notations (`α₁`) in `ZonesSettingsActivity.kt` range badges, and standard Greek notations (`DFA α1`, `Δα1`) in newer durability and ramp test components. Standardizing globally on the authentic Greek letter α (`DFA α1` and `α1`) ensures professional, consistent physiological typography across all user-facing screens and all 9 supported locales while strictly maintaining internal enum and preference key stability.
- **Description**:
  1. *9-Locale String Resource Typography Parity (`REQ-UI-526.1`)*: All user-facing string definitions in `app/src/main/res/values*/strings_hrv.xml` referencing Detrended Fluctuation Analysis alpha-1 SHALL use the authentic Greek letter α (`DFA α1` and `α1`) across all 9 supported locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  2. *9-Locale String Resource Typography Parity (`REQ-UI-526.2`)*: This SHALL include `hrv_dfa_a1` (`DFA α1`), `hrv_dfa_a1_short` (`α1`), `tab_hrv_dfa_a1` (`HRV (DFA α1)` / `VFC (DFA α1)`), `hrv_test_live_a1` (`Live α1: %1$.2f` / localized counterparts), and all related threshold, tuning, and guided test descriptions.
  3. *Zone Settings Dynamic Range Badge Alignment (`REQ-UI-526.3`)*: In `ZonesSettingsActivity.kt`, dynamic zone range badge strings SHALL use standard `α1` (`"α1 > %.2f"`, `"%.2f ≤ α1 ≤ %.2f"`, `"α1 < %.2f"`) instead of subscript `α₁`, aligning with app-wide typography.
  4. *Sensor Type Presentation Integrity (`REQ-UI-526.4`)*: `SensorType.HRV_DFA_A1` SHALL resolve its user-facing full label and short title from `R.string.hrv_dfa_a1` (`DFA α1`) and `R.string.hrv_dfa_a1_short` (`α1`).
  5. *Internal Symbol, Preference Key, and Test Tag Invariance (`REQ-UI-526.5`)*: Enum names (`SensorType.HRV_DFA_A1`), resource identifiers (`R.string.hrv_dfa_a1`, `R.string.hrv_dfa_a1_short`, `R.string.tab_hrv_dfa_a1`), DataStore preference keys (`tuning_dfa_a1_threshold_t1`, `tuning_dfa_a1_threshold_t2`, `hrv_dfa_a1_zone_*`), and UI test tags (`hrv_test_live_a1`, `hrv_alpha1_scatter_card`) SHALL remain strictly unchanged to preserve backward compatibility, schema stability, and test harness invariants.
  6. *Localization Parity & Specifier Safety (`REQ-UI-526.6`)*: 100% key and format specifier parity SHALL be preserved across all 9 localized resource files with zero missing keys and zero AAPT2 formatting errors.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the application running under any of the 9 supported locales,
• *When* the user views any screen referencing Detrended Fluctuation Analysis alpha-1 (sensor telemetry fields, Training Zones tab title, range badges, workout details cards/charts, guided ramp test, or advanced tuning),
• *Then* the metric is consistently displayed using Greek letter α (`DFA α1` or `α1`) with zero occurrences of ASCII `DFA a1` or subscript `α₁`.
• *Given* `SensorType.HRV_DFA_A1`,
• *When* querying `fullNameId` and `shortNameId`,
• *Then* they resolve to `R.string.hrv_dfa_a1` and `R.string.hrv_dfa_a1_short` which contain `DFA α1` and `α1` respectively.
• *Given* `ZonesSettingsActivity.kt` range badges,
• *When* rendered for Aerobic, Transition, and Anaerobic zones,
• *Then* badge strings display `"α1 > %.2f"`, `"%.2f ≤ α1 ≤ %.2f"`, and `"α1 < %.2f"`.
• *Given* DataStore keys and SQLite schema,
• *When* reading or writing preferences,
• *Then* all keys and database columns remain 100% invariant.

**Invariants**: Resource IDs, DataStore preference keys, enum constants, and SQLite tables remain unchanged; zero changes to mathematical DSP calculation or threshold invariant $T_1 \ge T_2 + 0.05f$.

### REQ-UI-527: Dedicated HRV Tab in Workout Details, Wire Migration & Telemetry-Gated Zone Comparison [Verified]
- **Target Release**: `V5.0.0`
- **Tickets**: `ATT-7756`
- **Tests**: `TST-UI-527`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutDetailTabConfig.kt`, `WorkoutSectionType.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `HrvThresholdSummaryCard.kt`, `strings.xml` (all 9 locales)
- **Rationale**: Post-workout HRV analytics (`HrvAlpha1ScatterCard`, `HrvThresholdSummaryCard`, `HrvDurabilityCard`) were previously colocated within the Training Zones section (`WorkoutDetailSectionType.ZONES`), cluttering the standard HR and Power distribution cards. Furthermore, `HrvThresholdSummaryCard` rendered Coggan Power headers, FTP comparison deltas, consensus status rows, and zone update buttons whenever `configuredFtp > 0` even when the workout contained no power telemetry. The system SHALL extract a dedicated `HRV` section (`WorkoutDetailSectionType.HRV`, `WorkoutSectionType.HRV`, and `WorkoutDetailTabPreset.HRV`), define a canonical 5-tab default layout, auto-migrate legacy persisted tab configurations, dynamically auto-hide the HRV tab when no HRV data exists, and gate Power and HR zone comparison blocks strictly on actual telemetry availability (ATT-7756, Parent Epic ATT-3539, status: Planned, refining `REQ-UI-408`, `REQ-PER-036.5`, and `REQ-PER-037.4`):
- **Description**:
  1. *Dedicated HRV Section & Canonical 5-Tab Default Layout (`REQ-UI-527.1`)*: `WorkoutDetailSectionType` and `WorkoutSectionType` SHALL define `HRV(R.string.settings_workout_card_hrv)`.
  2. *Dedicated HRV Section & Canonical 5-Tab Default Layout (`REQ-UI-527.2`)*: `WorkoutDetailTabPreset` SHALL define `HRV(R.string.workout_detail_tab_hrv)`.
  3. *Dedicated HRV Section & Canonical 5-Tab Default Layout (`REQ-UI-527.3`)*: `WorkoutDetailTabConfig.DEFAULT_TABS` SHALL define 5 default tabs in canonical order: 1. `tab_overview` (`OVERVIEW`: `[RPE_AND_FEEL, DETAILS, PHOTOS, DESCRIPTION, EXTREMA, EXPORT_STATUS]`) 2. `tab_map_graphs` (`MAP_AND_GRAPHS`: `[MAP, ELEVATION, CHARTS]`) 3. `tab_zones` (`ZONES`: `[ZONES, GRADE_DISTRIBUTION]`) 4. `tab_hrv` (`HRV`: `[HRV]`) 5. `tab_laps_segments` (`LAPS_AND_SEGMENTS`: `[LAPS, STRAVA]`).
  4. *Automatic Wire Migration & Backward Compatibility (`REQ-UI-527.4`)*: In `WorkoutDetailTabConfig.deserializeTabs`, if `WorkoutDetailSectionType.HRV` is not present in ANY tab of a valid non-empty tab list, the system SHALL automatically insert a new tab `tab_hrv` (`preset = WorkoutDetailTabPreset.HRV`, `sections = listOf(WorkoutDetailSectionType.HRV)`) directly after `tab_zones` (or before `tab_laps_segments`), guaranteeing existing user configurations seamlessly surface the new HRV tab without data loss.
  5. *Dynamic Availability & Empty Tab Auto-Hiding (`REQ-UI-527.5`)*: `WorkoutDetailSectionAvailability` SHALL expose `val hasHrv: Boolean = false`, mapped to `WorkoutDetailSectionType.HRV -> hasHrv` in `isSectionActive`.
  6. *Dynamic Availability & Empty Tab Auto-Hiding (`REQ-UI-527.6`)*: `TrackOnMapScreen.kt` SHALL compute `hasHrvData = TelemetryMetricUtils.hasHrvData(activeScrubPath)` and pass it into `WorkoutDetailSectionAvailability.fromWorkoutState`.
  7. *Dynamic Availability & Empty Tab Auto-Hiding (`REQ-UI-527.7`)*: For workouts lacking HRV telemetry (`hasHrvData == false`), `filterVisibleWorkoutDetailTabs` SHALL automatically hide `tab_hrv` with zero layout shifts.
  8. *HRV Card Migration from ZONES to HRV (`REQ-UI-527.8`)*: In `WorkoutDetailTabbedContent.kt`, `HrvAlpha1ScatterCard`, `HrvThresholdSummaryCard`, and `HrvDurabilityCard` SHALL be rendered under `WorkoutDetailSectionType.HRV` preserving their relative order (`1. HrvAlpha1ScatterCard` -> `2. HrvThresholdSummaryCard` -> `3. HrvDurabilityCard`).
  9. *HRV Card Migration from ZONES to HRV (`REQ-UI-527.9`)*: Those three HRV cards SHALL be completely removed from `WorkoutDetailSectionType.ZONES`.
  10. *Telemetry-Gated Power & HR Zone Comparison in HrvThresholdSummaryCard (`REQ-UI-527.10`)*: In `HrvThresholdSummaryCard.kt`, power comparison (`showPowerComparison = hasPower && configuredFtp != null && configuredFtp > 0`) SHALL gate the Coggan Power header, configured FTP text, power delta chips (`hrv_power_delta_t1`, `hrv_power_delta_t2`), power consensus badge (`hrv_consensus_badge`), and "Leistungszonen aktualisieren" button (`hrv_btn_update_power_zones`).
  11. *Telemetry-Gated Power & HR Zone Comparison in HrvThresholdSummaryCard (`REQ-UI-527.11`)*: Heart rate comparison (`showHrComparison = hasHr && configuredHrMax != null && configuredHrMax > 0`) SHALL gate the HR header, HR delta chips, HR consensus badge, and "HF-Zonen aktualisieren" button.
  12. *Telemetry-Gated Power & HR Zone Comparison in HrvThresholdSummaryCard (`REQ-UI-527.12`)*: The entire `hrv_zone_comparison_section` SHALL be rendered only when `showPowerComparison || showHrComparison`.
  13. *Telemetry-Gated Power & HR Zone Comparison in HrvThresholdSummaryCard (`REQ-UI-527.13`)*: If neither applies (e.g. workout has no power data and no HR max is configured), the comparison section and its divider SHALL be completely omitted.
  14. *9-Language Localization Parity (`REQ-UI-527.14`)*: String resources `workout_detail_tab_hrv` and `settings_workout_card_hrv` SHALL exist across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with valid HRV telemetry (`hasHrvData == true`) and default tab preferences,
• *When* the user views Workout Details,
• *Then* a dedicated HRV tab appears at tab index 3 (between Zones and Laps & Segments) containing `HrvAlpha1ScatterCard`, `HrvThresholdSummaryCard`, and `HrvDurabilityCard`, and the Zones tab contains only HR/Power/Grade distribution cards.
• *Given* a workout recorded without HRV telemetry (`hasHrvData == false`),
• *When* the user views Workout Details,
• *Then* `filterVisibleWorkoutDetailTabs` suppresses the HRV tab entirely.
• *Given* a legacy serialized tabs string omitting `HRV`,
• *When* `deserializeTabs` parses the payload,
• *Then* `tab_hrv` is automatically inserted directly following `tab_zones`.
• *Given* a workout with HRV and HR data but no power meter (`hasPower == false`),
• *When* viewing `HrvThresholdSummaryCard`,
• *Then* the Power zone comparison header, FTP label, power deltas, power consensus badge, and power zone update button are omitted while the HR zone comparison remains visible.
• *Given* a workout with HRV but neither power nor configured HR max,
• *When* viewing `HrvThresholdSummaryCard`,
• *Then* the entire `hrv_zone_comparison_section` is omitted.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-UI-408.1` (Default Tab Archetype), `REQ-PER-036.5` (Threshold Card Host), `REQ-PER-037.4` (Zone Comparison Section), amended by `ATT-7756`.
2. *Historical Origin & Commit Trace*: `ATT-3920` (Sprint 2026-44.1, 4-tab model), `ATT-3554` (Sprint 2026-46.4, HRV cards placed under `ZONES`), `ATT-3555` (Sprint 2026-46.5, zone comparison section).
3. *Root Reason for Existing Formulation*: When the multi-tab layout was created in `ATT-3920`, HRV analytics did not yet exist. In `ATT-3554`, the 3 HRV cards were temporarily colocated in `tab_zones` because an HRV tab did not exist. In `ATT-3555`, zone comparison assumed power was available if `configuredFtp > 0`.
4. *Preservation of Core Invariants*: Wire backward compatibility in `deserializeTabs` via auto-migration; map-at-index-0 invariant; empty tab auto-hiding; 100% 9-language localization parity.

**Invariants**: Map remains pinned at index 0 in any tab where present; zero layout shifts on non-HRV workouts; existing user tab configurations migrate without data loss; 100% 9-language localization parity.

### REQ-UI-529: Borg CR10 RPE 7-Zone Physiological Palette, Discrete Slider Stop-Dot Uniformity & Dedicated Non-Occluding Header [Verified]
- **Tests**: `TST-UI-529`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `Color.kt`, `WorkoutRpeFeelSection.kt`
- **Rationale**: In `WorkoutRpeFeelSection.kt`, the initial Borg CR10 slider prototype from ATT-7515 mapped RPE 1–10 to only 5 zones, leaving Zone 6 (#8B5A2B) and Zone 7 (#000000) unused and inverting Zone 1 and Zone 2. Furthermore, the redundant row of 10 number boxes beneath the slider wasted vertical space, the Compose Material 3 slider track stop indicator erroneously painted tick 10 in the active track color when dragging at lower values, and sharing a single row between section title, dynamic value, and Clear button caused line wrapping and finger occlusion during right-handed interaction. Mapping RPE 1–10 to all 7 physiological zones with OLED dark theme high-contrast protection, removing the redundant number boxes, ensuring uniform track stop-dot rendering, and elevating the dynamic RPE descriptor to a dedicated full-width line establishes ergonomic, accessible, and sports-scientifically accurate workout perception editing (ATT-7743, Parent Epic ATT-68, refining `REQ-WKO-037.1` and `REQ-WKO-038`).
- **Description**:
  1. *Borg CR10 7-Zone Physiological Color Mapping (`REQ-UI-529.1`)*: `TTColor.rpeColor(rpe: Int): Color` in `Color.kt` SHALL map all 10 Borg CR10 exertion scores strictly to `TTColor.Zone1..Zone7`: `1, 2` $\rightarrow$ `TTColor.Zone1` (Chartreuse `#7FFF00`, Active Recovery); `3, 4` $\rightarrow$ `TTColor.Zone2` (Green `#008000`, Endurance); `5, 6` $\rightarrow$ `TTColor.Zone3` (Orange `#FFA500`, Tempo / Sweet Spot); `7` $\rightarrow$ `TTColor.Zone4` (Red `#FF0000`, Threshold); `8` $\rightarrow$ `TTColor.Zone5` (Dark Violet `#9400D3`, VO2max); `9` $\rightarrow$ `TTColor.Zone6` (Warm Earthy Brown `#8B5A2B`, Anaerobic Capacity); `10` $\rightarrow$ `TTColor.Zone7` (Pure Black `#000000`, Neuromuscular / Max).
  2. *Borg CR10 7-Zone Physiological Color Mapping (`REQ-UI-529.2`)*: Values out of range ($< 1$) SHALL default to `TTColor.Zone1`.
  3. *Borg CR10 7-Zone Physiological Color Mapping (`REQ-UI-529.3`)*: Values $> 10$ SHALL default to `TTColor.Zone7`.
  4. *Dark Theme High-Contrast Accessibility for RPE 10 / Zone 7 (`REQ-UI-529.4`)*: When `rpe == 10` (or `TTColor.rpeColor(rpe) == TTColor.Zone7`), the dynamic RPE score and Borg descriptor text in `RpeFeelEditorControls` SHALL be rendered using `MaterialTheme.colorScheme.onSurface` (achieving $\ge 12:1$ contrast against dark surfaces and $\ge 14:1$ on light surfaces) rather than invisible pure black text.
  5. *Dark Theme High-Contrast Accessibility for RPE 10 / Zone 7 (`REQ-UI-529.5`)*: In `WorkoutRpeFeelSection` badge row, when `rpe == 10`, the badge surface border and inner indicator dot SHALL render an outline border (`0.5.dp` to `1.dp`, `MaterialTheme.colorScheme.outlineVariant`) guaranteeing visibility against OLED black backgrounds.
  6. *Dark Theme High-Contrast Accessibility for RPE 10 / Zone 7 (`REQ-UI-529.6`)*: In `RpeFeelEditorControls` slider, when `rpe == 10`, the slider thumb SHALL render a subtle border (`1.dp`, `MaterialTheme.colorScheme.outline`) ensuring distinct visual edge separation against dark backgrounds.
  7. *Removal of Redundant 1–10 Number Boxes (`REQ-UI-529.7`)*: `RpeFeelEditorControls` in `WorkoutRpeFeelSection.kt` SHALL omit the secondary 10-box button row beneath the slider, relying solely on the discrete Material 3 `Slider` (1f..10f, `steps = 8`) for RPE selection, thereby freeing substantial vertical screen space in `EditWorkoutScreen`.
  8. *Slider Track Stop-Dot Uniformity (`REQ-UI-529.8`)*: In `RpeFeelEditorControls`, the Material 3 `Slider` SHALL supply `track = { sliderState -> SliderDefaults.Track(sliderState = sliderState, colors = colors, drawStopIndicator = null) }` (or equivalent), preventing `SliderDefaults.Track` from hardcoding the active track color at the rightmost inactive stop tick (position 10) when the slider thumb is set to values $< 10$.
  9. *Dedicated Non-Wrapping, Non-Occluding Dynamic RPE Header (`REQ-UI-529.9`)*: `RpeFeelEditorControls` SHALL decouple the section title and dynamic RPE readout: *Title Row*: Standard full-width `Row` (`Arrangement.SpaceBetween`) containing `workout_rpe_title` ("Belastungsempfinden (RPE 1–10)") on the start and the Clear action (`Icons.Default.Clear`, `WorkoutRpeFeelTestTags.RPE_CLEAR`) on the end when `rpe != null`.
  10. *Dedicated Non-Wrapping, Non-Occluding Dynamic RPE Header (`REQ-UI-529.10`)*: *Dynamic Readout Line*: Dedicated full-width line positioned immediately above the `Slider`. When `rpe != null`, it SHALL display the full formatted anchor descriptor (`stringResource(getRpeAnchorStringRes(rpe))`) in bold typography, ensuring zero line-wrapping across all 9 localized string sets (including German "6 — Schwer bis sehr schwer") and zero occlusion by the athlete's dragging finger.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete selecting RPE ratings 1 through 10 in `EditWorkoutScreen`,
• *When* the rating is evaluated in `TTColor.rpeColor`,
• *Then* scores 1–2 map to Zone1, 3–4 to Zone2, 5–6 to Zone3, 7 to Zone4, 8 to Zone5, 9 to Zone6, and 10 to Zone7.
• *Given* the app running in Dark Theme with RPE set to 10 (`Maximal`),
• *When* viewing the editor readout or workout badge,
• *Then* the text is rendered with `onSurface` and the badge/thumb features an `outlineVariant` border with $\ge 3.0:1$ non-text contrast against the dark background.
• *Given* `EditWorkoutScreen` opened with the RPE editor active,
• *When* inspecting the component hierarchy,
• *Then* the slider provides discrete steps 1..10, the redundant 10-box button row is absent, and setting RPE to 7 renders inactive ticks 8, 9, and 10 in identical inactive tick color without a red stop dot.
• *Given* RPE set to 6 on a 360dp portrait device in German locale,
• *When* the dynamic readout renders,
• *Then* "6 — Schwer bis sehr schwer" renders on a single line without wrapping and remains visible above the slider during dragging.

**Invariants**: `rpe` (1..10) nullable database persistence (`DB_VERSION = 30`) preserved; Foster sRPE calculation preserved; Feel (1..5) M3 cards and sentiment icons preserved; 100% 9-language localization parity preserved.

### REQ-UI-530: Centralized Light/Dark Telemetry Color Palette, Metric Defaults & Global Graph Color Persistence [Verified]
- **Tests**: `TST-UI-530`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Implementation**: `Color.kt`, `TelemetryGraphColorPreferences.kt`, `TelemetryMetricGraph.kt`
- **Rationale**: Currently, `TelemetryMetricGraph.kt` hardcodes raw `TTColor.Zone1..5` and `TTColor.WPrimeBalGreen` tokens that lack Light/Dark/AMOLED adaptation (e.g., `Zone1` fails contrast on light surfaces, `Zone5` is dim on dark/AMOLED backgrounds, and `WPrimeBalGreen` has only 2.53:1 contrast on white). Furthermore, users have no global preference mechanism to configure metric graph colors consistently across Workout Detail and Cockpit sparklines. Establishing a centralized 8-color Light/Dark palette with WCAG 2.1 compliance ($\ge 3.0:1$), canonical metric defaults, a downgrade-safe SharedPreferences store, and reactive graph integration ensures accessibility, aesthetic uniformity, and user personalization (ATT-7759, Parent Epic ATT-5908, refining `REQ-UI-206`).
- **Description**:
  1. *Centralized Fixed Telemetry Graph Color Palette (`REQ-UI-530.1`)*: `ui/theme/Color.kt` SHALL define `TelemetryGraphColor` featuring 8 Light/Dark-aware color tokens (`CRIMSON`, `VIOLET`, `EMERALD`, `AMBER`, `TEAL`, `MAGENTA`, `CYAN`, `CORAL`) plus `THEME_DEFAULT` (`MaterialTheme.colorScheme.primary`).
  2. *Centralized Fixed Telemetry Graph Color Palette (`REQ-UI-530.2`)*: Every palette token SHALL satisfy WCAG 2.1 non-text contrast ($\ge 3.0:1$) against Light (`#FFFFFF`), Dark (`#16161A`), and AMOLED (`#000000`) surfaces.
  3. *Centralized Fixed Telemetry Graph Color Palette (`REQ-UI-530.3`)*: `TelemetryGraphColor.resolveColor(colorScheme: ColorScheme, isDarkTheme: Boolean): Color` SHALL resolve `colorScheme.primary` for `THEME_DEFAULT`, and the respective high-contrast light or dark hex variant for the 8 palette tokens.
  4. *Canonical Metric Default Color Assignments (`REQ-UI-530.4`)*: Default telemetry graph colors SHALL be assigned canonically: Heart Rate $\rightarrow$ `TelemetryGraphColor.CRIMSON`; Power $\rightarrow$ `TelemetryGraphColor.VIOLET`; W'bal $\rightarrow$ `TelemetryGraphColor.EMERALD` (Light `#059669`, Dark `#10B981`); HRV DFA $\alpha_1$ $\rightarrow$ `TelemetryGraphColor.AMBER`; HRV rMSSD $\rightarrow$ `TelemetryGraphColor.TEAL`; Speed, Pace, and cockpit-only sensor types (Cadence, Altitude, Grade, Temperature) $\rightarrow$ `TelemetryGraphColor.THEME_DEFAULT`.
  5. *Global Preference Store & Safe Deserialization (`REQ-UI-530.5`)*: A global preference store (`TelemetryGraphColorPreferences`) in `com.atrainingtracker.trainingtracker.settings` SHALL persist user-selected graph colors per metric family using `SharedPreferences`.
  6. *Global Preference Store & Safe Deserialization (`REQ-UI-530.6`)*: The preference store SHALL provide `getGraphColor(metricType: TelemetryMetricType): TelemetryGraphColor`, `setGraphColor(metricType: TelemetryMetricType, color: TelemetryGraphColor)`, `resetGraphColor(metricType: TelemetryMetricType)`, and `resetAllGraphColors()`.
  7. *Global Preference Store & Safe Deserialization (`REQ-UI-530.7`)*: Sensor-based overloads SHALL support mapping `SensorType` families to their corresponding preference keys.
  8. *Global Preference Store & Safe Deserialization (`REQ-UI-530.8`)*: Deserialization of persisted enum names SHALL use safe deserialization (`safeEnumValueOf` or safe lookup) falling back gracefully to canonical metric defaults upon invalid or unknown tokens (`REQ-ARC-001`).
  9. *TelemetryMetricGraph Integration & Reactive Theme Luminance Adaptation (`REQ-UI-530.9`)*: `TelemetryMetricGraph.kt` SHALL resolve `accentColor` via `TelemetryGraphColorPreferences` using the active surface luminance (`TTColor.relativeLuminance(colorScheme.surface) < 0.5f`) to ensure proper high-contrast rendering under `CockpitThemeMode.ALWAYS_DARK` and AMOLED surfaces.
  10. *TelemetryMetricGraph Integration & Reactive Theme Luminance Adaptation (`REQ-UI-530.10`)*: Graph geometry (paddings `50.dp`/`25.dp`/`24.dp`), zone background bands, scrubbing markers, and histogram calculations SHALL remain preserved and unregressed.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh installation with no custom graph color overrides,
• *When* the athlete views Workout Detail charts (`TelemetryMetricGraph`),
• *Then* Heart Rate, Power, W'bal, HRV DFA α1, and HRV rMSSD render in Crimson, Violet, Emerald, Amber, and Teal respectively, while Speed and Pace render in `MaterialTheme.colorScheme.primary`.
• *Given* any color in the fixed 8-color telemetry palette,
• *When* rendered in Light, Dark, or AMOLED mode,
• *Then* the resolved color achieves $\ge 3.0:1$ non-text contrast against the underlying surface and satisfies `ThemeColorCentralizationAuditTest`.
• *Given* the global graph color preference for Heart Rate is updated to Cyan,
• *When* the athlete opens a workout in Workout Detail,
• *Then* the Heart Rate `TelemetryMetricGraph` renders using the Cyan palette token.
• *Given* an invalid or corrupt color string persisted in SharedPreferences,
• *When* `TelemetryGraphColorPreferences` reads the preference,
• *Then* it safely recovers and returns the canonical metric default without crashing.

**Invariants**: `TTColor.Zone1..7` and `TTColor.WPrimeBalGreen` tokens unaltered; zero `Color(0x...)` outside `Color.kt`; graph layout dimensions (`50.dp`/`25.dp`/`24.dp`) preserved; 100% 9-language localization parity.

### REQ-UI-2783: ZoneDisplayOptions Relocation to Sensor Tile Long-Press, Tracking Tabs Config & W'bal Parity [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2783`, `TST-TRK-087`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ZoneDisplayOptionsControls.kt`, `SettingsDataStore.kt`, `EditSensorFieldDialog.kt`, `EditSensorFieldViewModel.kt`, `SensorGridScreen.kt`, `TrackingTabGridContent.kt`, `ZoneSettingsScreen.kt`, `ZonesSettingsViewModel.kt`, `TrackingViewModel.kt`, `TrackingSparklineResolver.kt`, `SensorFieldView.kt`, `AdvancedTuningScreen.kt`, `AdvancedTuningDialog.kt`, `CockpitTypographySection.kt`, `values*/strings_athlete_thresholds.xml`
- **Rationale**: Per Ceremony 2 PO Rejection (`2026-11-17T15:59`), configuring `ZoneDisplayOptions` (`showBackground`, `showLeftBar`, `showRightBar`, `showTextColor`, `showGauge`) inside Expert Settings (`AdvancedTuningScreen` / `AdvancedTuningDialog` / `CockpitTypographySection`) was rejected as the wrong UX surface (`ATT-8498`). Relocating these controls directly to (1) long-pressing a sensor tile (`EditSensorFieldDialog`) and (2) tracking tabs configuration (`ScreenMode.CONFIGURATION` in `TrackingTabsScreen` / `SensorGridScreen`) places zone visualization where athletes edit tiles and cockpit layouts, while preserving shared `ZoneDisplayOptionsControls` reuse with `ZonesSettingsActivity`. In `ATT-9727`, `SensorType.W_PRIME_BAL` is added as a first-class 5th `ZoneProfileTarget` backed by `SettingsDataStore.wPrimeDisplayOptions` (`w_prime_zone_show_*`), atomic 5-profile `saveAllZoneDisplayOptions`, and CP-gated controls in the `Power (Bike)` Zones Settings tab so W'bal achieves full visual parity with HR and Power tiles.
- **Description**:
  1. *Removal from Expert Settings (`REQ-UI-2783.1`)*: Removal from Expert Settings, Dual Placement in Sensor Tile Editor & Tracking Tabs Configuration, and W'bal Zone Display Options Parity (`ATT-9727`): `AdvancedTuningScreen.kt`, `AdvancedTuningDialog.kt`, and `CockpitTypographySection.kt` SHALL NOT contain `ZoneDisplayOptions` controls, `ZoneDisplayOptionsDraft` state/persistence/reset wiring, or zone-color/gauge overrides in `PreviewCockpitTile`.
  2. *Removal from Expert Settings (`REQ-UI-2783.2`)*: `CockpitZoneDisplaySubsection.kt` and `AdvancedTuningZoneDisplayTest.kt` SHALL be deleted (eliminating the `file.readLines()` `src/main` violation under `REQ-PRO-049.1`).
  3. *Removal from Expert Settings (`REQ-UI-2783.3`)*: `AdvancedTuningSectionsScreenshotTest.kt` SHALL remove `testCaptureCockpitZoneDisplayScreenshot_LightAndDark`.
  4. *Removal from Expert Settings (`REQ-UI-2783.4`)*: `CockpitTypographySection.kt` SHALL restore its pre-`81af2506` inline `ExposedDropdownMenuBox` selectors while remaining modular per `REQ-UI-277.3` and satisfy `CockpitPreviewTileContractTest`, `AdvancedTuningModularityTest`, and `TuningDesignGuidelinesContractTest`.
  5. *Sensor Tile Long-Press Placement (`REQ-UI-2783.5`)*: When editing or adding a sensor tile in `EditSensorFieldDialog` (opened on tile long-press in `TRACKING` or tap in `CONFIGURATION`), `(selectedSensorType, sportType)` SHALL map 1:1 with `TrackingViewModel.resolveDisplayOptions` (`(HR, RUN) -> HR_RUN`, `(HR, BIKE) -> HR_BIKE`, `(POWER, BIKE) -> PWR_BIKE`, `(HRV_DFA_A1, *) -> HRV_DFA_A1`, `(W_PRIME_BAL, *) -> W_PRIME_BAL`).
  6. *Sensor Tile Long-Press Placement (`REQ-UI-2783.6`)*: For those 5 zone-capable pairs, Group 3 of `EditSensorFieldDialog` SHALL render `ZoneDisplayOptionsToggleList` (`showGaugeToggle = target == HRV_DFA_A1`, `showThresholdMarkersToggle = target !in setOf(HRV_DFA_A1, W_PRIME_BAL)`) + `zone_display_apply_all` without nested `verticalScroll` (`AppModalBottomSheet` scroll safety), hydrating from `SettingsDataStore`, persisting ONLY on **Save** (`saveChanges()`), and discarding on **Cancel**.
  7. *Sensor Tile Long-Press Placement (`REQ-UI-2783.7`)*: Non-zone sensors (and `HR`/`POWER` in unmapped sports) MUST omit the Zone Display section.
  8. *Tracking Tabs Configuration, Power Bike Zones W'bal Section & Shared Invariants (`REQ-UI-2783.8`)*: Within `ScreenMode.CONFIGURATION` (`TrackingTabsScreen` / `SensorGridScreen`), athletes SHALL have access to profile-scoped `ZoneDisplayOptions` controls (`SingleChoiceSegmentedButtonRow` across `HR_RUN`, `HR_BIKE`, `PWR_BIKE`, `HRV_DFA_A1`, and `W_PRIME_BAL` when `enableCriticalPowerModel == true`, pre-selected from `ActivityType`, `ZoneDisplayOptionsToggleList`, and `zone_display_apply_all`), persisting immediately to `SettingsDataStore` (matching `SpatialCockpitToggleCard` semantics).
  9. *Tracking Tabs Configuration, Power Bike Zones W'bal Section & Shared Invariants (`REQ-UI-2783.9`)*: Inside `ZoneSettingsScreen` (`Power (Bike)` tab), when `tuningConfig.enableCriticalPowerModel == true`, `WPrimeZoneDisplaySection` SHALL expose the 4 visual cue toggles (*Background*, *Left Bar*, *Right Bar*, *Text Color*, omitting obsolete global gauge toggle and HR/Power threshold markers), *"Apply to all"* atomic 5-profile sync, and an interactive 5-zone W'bal live preview tile (`90/65/35/18/5%`), backed by `SettingsDataStore` keys `w_prime_zone_show_background` (`true`), `w_prime_zone_show_left_bar` (`true`), `w_prime_zone_show_right_bar` (`true`), `w_prime_zone_show_text_color` (`false`), and atomic 5-profile `saveAllZoneDisplayOptions(...)` (preserving `hrv.showGauge` and HR/Power `showThresholdMarkers`).
  10. *Tracking Tabs Configuration, Power Bike Zones W'bal Section & Shared Invariants (`REQ-UI-2783.10`)*: Shared `ZoneDisplayOptionsControls` in `ui/settings/` SHALL serve `ZoneSettingsScreen`, `EditSensorFieldDialog`, and `SensorGridScreen` cleanly while preserving 4-toggle parity (`REQ-TRK-046.4`, `REQ-TRK-087`), zone thresholds, and 100% 9-locale parity (`values`..`values-pt`) across `zone_display_*`, `w_prime_zone_display_title`, and profile labels (`tab_hr_run`, `tab_hr_bike`, `tab_pwr_bike`, `tab_hrv_dfa_a1`, `w_prime_bal_short`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-UI-2783` (originally `ATT-8498` Expert Settings integration, extended in `ATT-9727` for `W_PRIME_BAL`), refining `REQ-UI-172` (*Zone Display Options*), `REQ-UI-262.5`, `REQ-UI-277.3`, `REQ-UI-376`, `REQ-UI-416`, `REQ-TRK-061.4`, and `REQ-PRO-049.1`.
2. *Historical Origin & Commit Trace*: `ATT-1390` (`e3966ebf`) introduced `ZoneDisplayOptions` in `ZonesSettingsActivity.kt`; `ATT-8498` (`81af2506`) placed them in `CockpitTypographySection.kt`, which failed Ceremony 2 PO Review (`2026-11-17T15:59`); `ATT-9726` aligned W'bal onto the 5-zone `TTColor.Zone1..Zone5` scale; `ATT-9727` adds W'bal `ZoneDisplayOptions` parity.
3. *Root Reason for Existing Formulation*: Prior to `ATT-9726`, `W_PRIME_BAL` lacked a 5-zone color palette, so `ZoneDisplayOptions` only covered `HR_RUN`, `HR_BIKE`, `PWR_BIKE`, and `HRV_DFA_A1`.
4. *Preservation of Core Invariants*: `CockpitTypographySection.kt < 400` LOC (`REQ-UI-277.3`), `CockpitPreviewTileContractTest`, `AdvancedTuningModularityTest`, `TuningDesignGuidelinesContractTest`, `HrvDfaA1SettingsContractTest`, progressive disclosure (`enableCriticalPowerModel`), `hrv.showGauge` & HR/Power `showThresholdMarkers` preservation, zero `src/main` test reads (`REQ-PRO-049.1`), zone threshold integrity in `SettingsDataStore`, and 9-locale parity remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* Expert Settings (`AdvancedTuningScreen` / `AdvancedTuningDialog` -> **Cockpit & Kacheln**), *When* expanded, *Then* zero `ZoneDisplayOptions` controls or zone preview overrides appear and `CockpitTypographySection.kt < 400` LOC.
• *Given* a zone-capable sensor tile (`HR` in Run/Bike, `POWER` in Bike, `HRV_DFA_A1`, or `W_PRIME_BAL`) opened via long-press (`EditSensorFieldDialog`), *When* toggles or `zone_display_apply_all` are modified and **Cancel** is tapped, changes discard; *When* **Save** is tapped, changes persist in `SettingsDataStore` without altering thresholds; *Given* a non-zone tile (e.g. `SPEED`), the Zone Display section is hidden.
• *Given* `TrackingTabsScreen` in `ScreenMode.CONFIGURATION` or `ZoneSettingsScreen` (`Power (Bike)` tab with Critical Power enabled), *When* an athlete toggles `W_PRIME_BAL` display cues or taps `zone_display_apply_all`, *Then* `SettingsDataStore` atomically synchronizes all 5 profiles (preserving `HRV.showGauge` and HR/Power `showThresholdMarkers`) and `TrackingViewModel` reflects the update immediately.
• *Given* all 9 locale `strings*.xml` files and Light/Dark/AMOLED themes (`Rule 8.5`), *When* contract, localization, unit/UI, and screenshot tests execute, *Then* `TranslationParityTest`, `ZoneDisplayLocalizationTest`, `SourceTextReadingAuditContractTest`, and Light/Dark/AMOLED PNG verification pass with zero `src/main` reads.

**Invariants**: Zero `ZoneDisplayOptions` UI/state in `AdvancedTuning*`/`CockpitTypographySection`; `CockpitTypographySection < 400` LOC; `ZonesSettingsActivity` & `HrvDfaA1SettingsContractTest` preserved; zero `src/main` reads in new/modified tests (`REQ-PRO-049.1`); zone thresholds untouched; 9-locale parity maintained.

### REQ-UI-2784: RadarTrafficSummaryCard Canonical Speed Unit Formatting (`Rule 36`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2784`
- **System Requirement(s)**: `SYSREQ-TRK-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RadarTrafficSummaryCard.kt`, `MetricFormatterContext.kt`, `SpeedFormatter.kt`, `WorkoutDetailTabbedContent.kt`
- **Rationale**: `RadarTrafficSummaryCard.kt` (`L131`, `L138`) hardcoded `String.format(locale, "%.1f km/h", ... * 3.6)` for `summary.maxApproachSpeedMps` and `summary.maxVehicleSpeedMps`, showing `km/h` to Imperial (`MyUnits.IMPERIAL`) athletes in violation of `Rule 36` (Single Source of Truth). Delegating speed formatting to `LocalMetricFormatter.current.speed.format_with_units(...)` aligns `RadarTrafficSummaryCard` with sibling aftermath cards (`TrackOnMapScreen.kt`, `WorkoutSummaryCompact.kt`) (`ATT-8440`, refining `REQ-RAD-005`; reconciled in `ATT-10732` so `summary == null` remains the sole early-return guard while `totalVehicles == 0` renders full statistics):
- **Description**:
  1. *Canonical Speed Formatting (`REQ-UI-2784.1`)*:
     - `RadarTrafficSummaryCard.kt` SHALL format `summary.maxApproachSpeedMps` and `summary.maxVehicleSpeedMps` using `LocalMetricFormatter.current.speed.format_with_units(...)` (`SpeedFormatter.kt` via `MetricFormatterContext.kt`), emitting `km/h` (`* 3.6`) under `MyUnits.METRIC` and `mile/h` (`* 2.23693629` via `MyHelper.mps2userUnit`) under `MyUnits.IMPERIAL`.
  2. *Scope & Guard Preservation (`REQ-UI-2784.2`)*:
     - `RadarTrafficSummaryCard` SHALL omit rendering strictly when `summary == null` (while rendering finite `vehiclesPerKm`, `vehiclesPerHour`, `minPassingDistanceM` with `"–"` fallback when `null`, and canonical speed units whenever `summary != null`, including `totalVehicles == 0`), leaving `RadarTrafficSummaryFormatter.kt` (`REQ-RAD-007`) zero-vehicle Strava/share suppression intact.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-UI-2784` refining `REQ-RAD-005` (`ATT-5088`, `ATT-8440`, reconciled by `ATT-10732`); targets `RadarTrafficSummaryCard.kt`.
2. *Historical Origin & Commit Trace*: Commit `624bea5e` (`ATT-5088`) introduced `RadarTrafficSummaryCard.kt`; commit `6a694bb1` added `LocalConfiguration.current.locales[0]`; commit `e3c278bb` (`ATT-8440`) delegated speeds to `LocalMetricFormatter.current.speed`.
3. *Root Reason for Existing Formulation*: Initial implementation used `summary.totalVehicles <= 0` as a proxy for missing radar telemetry before `ATT-10732` separated `summary == null` (no radar) from `totalVehicles == 0` (radar recorded, 0 overtakes).
4. *Preservation of Core Invariants*: Preserves `summary == null` early return (zero layout shift on non-radar workouts), canonical `SpeedFormatter` units, `locale` formatting on densities and `minPassingDistanceM`, and `RadarTrafficSummaryFormatter.kt` (`REQ-RAD-007.2`) zero-vehicle omission.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `RadarTrafficSummary` with `totalVehicles >= 0`, `maxApproachSpeedMps = 10.0`, `maxVehicleSpeedMps = 20.0`,
  - *When* `TrainingApplication.getUnit()` is `MyUnits.METRIC`, *Then* `RadarTrafficSummaryCard` displays `36.0 km/h` (or `36,0 km/h`) and `72.0 km/h` (or `72,0 km/h`).
  - *When* `TrainingApplication.getUnit()` is `MyUnits.IMPERIAL`, *Then* `RadarTrafficSummaryCard` displays `22.4 mile/h` (or `22,4 mile/h`) and `44.7 mile/h` (or `44,7 mile/h`).
• *Given* `summary == null`, *When* `RadarTrafficSummaryCard` composes, *Then* nothing is rendered; *Given* `summary != null` with `totalVehicles == 0`, *Then* full statistics are rendered cleanly (`0`, `0.0`/`0,0`, canonical speeds, and `"–"` when `minPassingDistanceM == null`).

**Invariants**: Zero SQLite/DTO changes; `TrainingApplication.setUnitForTesting(null)` cleanup in tests; Light/Dark theme readability preserved; `ANT-Android-SDKs` untouched.

### REQ-UI-2786: Workout Detail Header Action Icon Uniformity, Global-vs-Unit Grouping & Universal Cluster Swap Visibility [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2786`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `WorkoutHeader.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `TrackOnMapAftermathViewModel.kt`, `WorkoutClusterRepository.kt`, `WorkoutClustersScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `values*/strings_workout_header.xml`
- **Rationale**: On-device Sprint Review of `ATT-7754` revealed three Workout Detail top-right header defects (`ATT-8097`, refining `REQ-UI-408.5`, `REQ-UI-447`, and `REQ-SET-059.4`): (1) `SwapHoriz` (`⇄`) in `WorkoutClustersScreen.kt:186-193` rendered black (`LocalContentColor.current`) at `48.dp` instead of `MaterialTheme.colorScheme.primary` at `32.dp`; (2) `[⇄][Tune][Edit][Share]` placed global tab-layout config (`Tune`) inside per-workout actions without visual or tooltip distinction; and (3) omitting `headerActions` in `WorkoutSummariesTabbedScreen`, `WorkoutSummariesListFragment`, and `PeriodMapScreen` hid `⇄` outside Lieblingsstrecken, while indoor/non-GPS workouts lacked a `startLatLng == null` fallback.
- **Description**:
  1. *Uniform Action Icon Tint & Sizing (`REQ-UI-2786.1`)*: All Workout Detail header action icons (`Tune`, `SwapHoriz`, `Edit`, `Share`) SHALL render with `tint = MaterialTheme.colorScheme.primary` and `Modifier.size(32.dp)` inside `WorkoutHeader.kt` (retaining `MaterialTheme.colorScheme.error` at `32.dp` for diagnostic `WarningAmber`).
  2. *Global-vs-Per-Workout Ordering, Visual Grouping, Tooltips & `actionSpacerWidth` (`REQ-UI-2786.2`)*: `WorkoutHeader` SHALL expose optional `onOpenTabsConfig: (() -> Unit)? = null` and `onChangeCluster: (() -> Unit)? = null` slots rendered left-to-right as `[Tune]` (Global/Persistent Display Configuration) before `[⇄] [Edit] [Share]` (Per-Workout Actions, with `WarningAmber` if present).
  3. *Global-vs-Per-Workout Ordering, Visual Grouping, Tooltips & `actionSpacerWidth` (`REQ-UI-2786.3`)*: `[Tune]` SHALL be visually distinguished from the per-workout action group via a subtle tonal pill container (`MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Faint)`, `RoundedCornerShape(8.dp)`) and a `16.dp` `VerticalDivider` (`outlineVariant`) before `[⇄] [Edit] [Share]`, keeping compact `360–411 dp` width without horizontal text labels.
  4. *Global-vs-Per-Workout Ordering, Visual Grouping, Tooltips & `actionSpacerWidth` (`REQ-UI-2786.4`)*: Each action button SHALL wrap `TooltipBox` + `PlainTooltip` with localized 9-language strings (`values*/strings_workout_header.xml`: `workout_header_tabs_config_tooltip`, `workout_header_change_cluster_tooltip`, `workout_header_edit_tooltip`, `workout_header_share_tooltip`) clarifying global display layout vs. single-workout scope, alongside descriptive TalkBack `contentDescription`s.
  5. *Global-vs-Per-Workout Ordering, Visual Grouping, Tooltips & `actionSpacerWidth` (`REQ-UI-2786.5`)*: `WorkoutHeader` `actionSpacerWidth` MUST sum every rendered header action (`onOpenTabsConfig` including pill/divider clearance, `onChangeCluster`, `WarningAmber`, `menuEnabled`, `onEditWorkout`, `onShareWorkout`) so long titles never collide with the action strip on `360–411 dp` screens.
  6. *Universal `⇄` Cluster-Change Visibility & Non-GPS Fallback (`REQ-UI-2786.6`)*: `TrackOnMapScreen.kt` SHALL centrally wire `onChangeCluster` into `WorkoutDetailTabbedContent` -> `WorkoutHeader` across all 5 callers (`WorkoutSummariesTabbedScreen`, `WorkoutSummariesListFragment`, `PeriodMapScreen`, `WorkoutClustersScreen`, `WorkoutClusterHeatmapScreen`), defaulting to a built-in `WorkoutClusterSelectionDialog` backed by `TrackOnMapAftermathViewModel` / `WorkoutClusterRepository` when no caller override is supplied (and migrating `WorkoutClustersScreen` & `WorkoutClusterHeatmapScreen` from ad-hoc `headerActions` to `onChangeCluster`).
  7. *Universal `⇄` Cluster-Change Visibility & Non-GPS Fallback (`REQ-UI-2786.7`)*: For non-GPS/indoor workouts (`startLatLng == null || endLatLng == null || maxDisplacementLatLng == null`), candidate scoring SHALL fall back to all clusters from `WorkoutClusterRepository`, routing cluster selection via `assignClusterToWorkout` (`forceIdentity = true`, avoiding `moveWorkoutToCluster`'s early return) with `onCreateNew` hidden (`null`).
  8. *Universal `⇄` Cluster-Change Visibility & Non-GPS Fallback (`REQ-UI-2786.8`)*: `onUnassign` SHALL remain available whenever `clusterId > 0`.
  9. *Architectural & Test Invariants (`REQ-UI-2786.9`)*: New cluster selection and assignment orchestration SHALL reside in `WorkoutClusterRepository.kt` / `TrackOnMapAftermathViewModel.kt`, keeping `ArchitectureConformanceContractTest` (`IF-SWE`) clean (zero `*DatabaseManager`/`*DbHelper` in UI). `WorkoutSummary` list cards (`menuEnabled = true`, `onOpenTabsConfig = null`, `onChangeCluster = null`), `snapshotHeader` (`MapDetailLayout`), `WorkoutDetailHeaderClickContractTest` (`onClicked = null`), `WorkoutHeaderLandscapeTest` (`REQ-UI-433.2`), and `WorkoutClusterSelectionDialog`'s public signature remain preserved.
  10. *Architectural & Test Invariants (`REQ-UI-2786.10`)*: New Robolectric `createComposeRule()` UI tests MUST read `0` `src/main` files (`REQ-PRO-049.1`).
  11. *Architectural & Test Invariants (`REQ-UI-2786.11`)*: Stage 5 SHALL capture and inspect Light/Dark `@Preview` PNG `docs/engineering/walkthroughs/img/ATT-8097_header_actions_preview.png` (`Rule 8.5`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-408.5` (`WorkoutDetailTabbedContent.kt`), `REQ-UI-447` (`WorkoutHeader.kt`), and `REQ-SET-059.4` (`WorkoutClustersScreen.kt` / `WorkoutClusterHeatmapScreen.kt`) via net-new `REQ-UI-2786`.
2. *Historical Origin & Commit Trace*: `ea5fa705` (`ATT-3920`, `Tune` in `WorkoutDetailTabbedContent`), `ab9bebee` (`ATT-5809`, `Share` & `actionSpacerWidth` in `WorkoutHeader`), and `949078cd` (`ATT-7754`, `onUnassign` & peek refresh).
3. *Root Reason for Existing Formulation*: `headerActions` was used as an ad-hoc slot for cluster screens while `WorkoutHeader` decoupled `Edit`/`Share`, unintentionally omitting `⇄` on `Trainingsliste` and `Perioden`, rendering `Tune` after `headerActions`, and leaving `WorkoutClustersScreen`'s icon untinted.
4. *Preservation of Core Invariants*: Preserves `WorkoutSummary` overflow menu, clean `snapshotHeader`, `WorkoutDetailHeaderClickContractTest`, `WorkoutHeaderLandscapeTest` (`REQ-UI-433.2`), `WorkoutClusterSelectionDialog` binary compatibility, and `WorkoutRepository.kt` untouched (`5,117` LoC).

**Acceptance Criteria (Given-When-Then)**:
• *Given* `TrackOnMapScreen` opened from any of the 5 entry points (`WorkoutSummariesTabbedScreen`, `WorkoutSummariesListFragment`, `PeriodMapScreen`, `WorkoutClustersScreen`, `WorkoutClusterHeatmapScreen`), *When* `WorkoutHeader` renders in Light or Dark theme, *Then* all action icons (`Tune`, `⇄`, `Edit`, `Share`) use `MaterialTheme.colorScheme.primary` at `32.dp`, ordered `[Tune]` (tonal pill + `VerticalDivider`) before `[⇄] [Edit] [Share]`, with `actionSpacerWidth` preventing title overlap at `360–411 dp`.
• *Given* an indoor/non-GPS workout (`startLatLng == null`), *When* the athlete taps `⇄`, *Then* `WorkoutClusterSelectionDialog` lists available clusters with `onCreateNew` hidden (`null`) and selecting a cluster invokes `assignClusterToWorkout` cleanly without early return.
• *Given* all 9 locale `strings_workout_header.xml` files, *When* `TranslationParityTest` and `SourceTextReadingAuditContractTest` run, *Then* 100% 9-locale parity and `0` new `src/main` test reads pass.

**Invariants**: `WorkoutRepository.kt` untouched (`<= 5,117` LoC); `IF-SWE` / `ArchitectureConformanceContractTest` clean; `WorkoutSummary` & `snapshotHeader` free of `Tune`/`⇄`; `WarningAmber` retains `error` tint; `REQ-UI-433.2` landscape single-row layout preserved; 9-locale parity; `0` new `src/main` test reads.

### REQ-UI-2788: Adequate Cockpit Sparkline Canvas Height, Compact X-Axis Leading & Flexible Value+Graph Layout (`ATT-8995`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2788`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SensorSparklineView.kt`, `SensorFieldView.kt`, `EditSensorFieldDialog.kt`
- **Localization Parity**: `N/A - no new or modified UI strings` (`0` edits to `res/values*/strings*.xml`)
- **Rationale**: After `ATT-6695` (`ef243477`) added the X-axis time label row (`-T`, `-T/2`, `Now`) below `Canvas(Modifier.weight(1f))`, `resolveSparklineHeight(..., isGraphOnly = false)` (`26/34/44/52.dp`) combined with inherited `16.sp` M3 `labelSmall` leading and `2 * 3.dp = 6.dp` Canvas vertical padding squeezed `NORMAL` Value+Graph curves into `~12.dp` net drawing height, while rigid `.height(...)` in `SensorFieldView.kt:505-507` wasted surplus tile height (`ATT-8995`).
- **Description**:
  1. *Sparkline Minimum Heights & Compact X-Axis Leading (`REQ-UI-2788.1`)*: `resolveSparklineHeight(viewSize, isGraphOnly)` in `SensorSparklineView.kt` SHALL return `46.dp` (`<= SMALL`), `52.dp` (`NORMAL`), `60.dp` (`LARGE`), and `68.dp` (`>= XLARGE`) when `isGraphOnly == false` (guaranteeing `>= 28.dp` net Canvas curve amplitude at `NORMAL` and `>= 34.dp` measured Canvas height), while keeping `isGraphOnly == true` strictly monotonically taller (`48.dp`, `56.dp`, `68.dp`, `84.dp`) so toggling off Value never shrinks the sparkline.
  2. *Sparkline Minimum Heights & Compact X-Axis Leading (`REQ-UI-2788.2`)*: The X-axis label `Text`s (`SensorSparklineView.kt:362-379`) SHALL apply `lineHeight = 12.sp` paired with `PlatformTextStyle(includeFontPadding = false)` to reclaim dead font leading without clipping `10.sp` labels.
  3. *Sparkline Minimum Heights & Compact X-Axis Leading (`REQ-UI-2788.3`)*: The sparkline `Canvas` SHALL expose a stable `testTag("sensor_sparkline_canvas")` for exact measured-height verification.
  4. *Flexible Value+Graph Vertical Expansion & Fixed-Card Safety (`REQ-UI-2788.4`)*: In `SensorFieldView.kt:504-508`, Value+Graph mode (`showValue == true && showGraph == true`) SHALL apply `Modifier.heightIn(min = resolveSparklineHeight(fieldState.viewSize, isGraphOnly = false)).weight(1f).padding(horizontal = 4.dp)` instead of rigid `.height(...)`, expanding cleanly in `IntrinsicSize.Min` rows (`SensorGridScreen.kt:749,1122`), claiming surplus vertical space alongside taller neighbors in multi-column rows, and shrinking gracefully inside externally height-constrained cards (`116.dp`/`132.dp`) without clipping primary Value text or X-axis labels.
  5. *WYSIWYG Preview Parity & Invariants (`REQ-UI-2788.5`)*: `EditSensorFieldDialog.kt:526` SHALL size its sparkline preview container to `52.dp` (matching `ViewSize.NORMAL` Value+Graph). `0` edits to `strings*.xml`, `docs/tests/tst_tracking_cockpit.md`, or protected monoliths; `0` Compose snapshot-state mutations (`Rule 66`).

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-TRK-059.5`, `REQ-TRK-059.9`, `REQ-TRK-059.10`, and `REQ-UI-438` via net-new `REQ-UI-2788`.
  2. *Historical Origin & Commit Trace*: `ATT-1294` created `SensorSparklineView`; `ATT-6695` (`ef243477`) added `-T / -T/2 / Now` X-axis labels; `ATT-6689` (`82e21ca5`) added `heightIn(min = ...).weight(1f)` for Graph-only `IntrinsicSize.Min` collapse immunity.
  3. *Root Reason for Existing Formulation*: `ATT-6695` underestimated inherited `16.sp` M3 `labelSmall` leading + `6.dp` Canvas padding and kept rigid `.height(...)` for Value+Graph.
  4. *Preservation of Core Invariants*: Preserves `0px` collapse immunity in `IntrinsicSize.Min` rows (`REQ-TRK-059.10`), X-axis `-T / -T/2 / Now` legibility & 9-locale parity, Dynamic Zone gradient & DFA alpha 1 inverted polarity (`REQ-TRK-082`, `ATT-8436`), placeholder mode (`REQ-TRK-059.11`), and `SensorGridScreen` 50% map-split scroll cap (`REQ-UI-358`).

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a `ViewSize.NORMAL` `SensorFieldView` tile with `showValue = true` and `showGraph = true` inside a `Row(Modifier.height(IntrinsicSize.Min))`, *When* composed and measured via `createComposeRule()`, *Then* the `sensor_sparkline_canvas` node measures `>= 34.dp` (`>= 28.dp` net curve amplitude after `6.dp` padding) and all `-T`, `-T/2`, and `Now` X-axis labels remain fully visible without clipping.
  • *Given* a multi-column `Row(Modifier.height(IntrinsicSize.Min))` containing a `NORMAL` Value+Graph tile beside a taller `XLARGE` neighbor, *When* composed, *Then* the Value+Graph sparkline expands vertically beyond its `52.dp` minimum to claim surplus tile height.
  • *Given* externally height-constrained `132.dp` (`NORMAL`) and `116.dp` (`SMALL`) tiles (Light & Dark/AMOLED), *When* composed, *Then* primary Value text and X-axis labels remain unclipped and readable (`Rule 8.5` PNG verified).

### REQ-UI-2791: PMC Chart Box-to-Curve Visual Mapping, Zero-Baseline CTL Area Fill, Rounded Y-Axis Ticks & Unclipped Readiness Badges (`ATT-9357`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2791`
- **System Requirement(s)**: Derived (SW-only — Compose UI presentation refinement of `REQ-UI-401.3` / `REQ-UI-495`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PerformanceManagementChartCard.kt`, `AthleteProfileScreen.kt`, `AthleteMetricsPlotMath.kt`
- **Localization Parity**: `N/A - 0 new strings (reuses existing ATT-5678 trademark-free 9-locale athlete_profile_pmc_* strings)`
- **Rationale**: Physical Pixel 10 inspection (`ATT-9357`, `pixel10_screen.png`) of **Fitness & Physiologie -> Fitness & Ermüdung** revealed that `Form (Balance)`'s border used `PmcOptimalBlue` instead of its amber curve color `PmcTsbAmber` while Row 2 non-plotted KPIs (`ACWR`, `7T-Steigerung`) collided with `PmcAtlMagenta`/`PmcCtlBlue`, `Optimaler Aufbau` clipped to `Optimaler Auf...`, the blue CTL area fill shaded negative territory down to `-26`, Y-axis ticks rendered raw `30 / 2 / -26` with an adjacent duplicate zero line, and `ACWR` used `Locale.getDefault()` instead of `currentLocale`. Additionally, `AthleteProfileScreen.kt` sat at its exact `1,975 / 1,975` LoC monolith ceiling (`ArchitectureConformanceContractTest.kt:125`).
- **Description**:
  1. *Unambiguous Box-to-Curve Mapping, Uniform Colored Borders & Legend (`REQ-UI-2791.1`)*: Row 1 plotted KPI cards in `PerformanceManagementChartCard` (`Fitness (42d)` -> `TTColor.PmcCtlBlue`, `Ermüdung (7d)` -> `TTColor.PmcAtlMagenta`, `Form (Balance)` -> `TTColor.PmcTsbAmber`) SHALL anchor their uniform all-around card borders (`1.5.dp` `BorderStroke` at `0.85f` alpha, without any thick top-only accent bar — `ATT-9558`) strictly to their exact chart curve colors.
  2. *Unambiguous Box-to-Curve Mapping, Uniform Colored Borders & Legend (`REQ-UI-2791.2`)*: Styling `Form (Balance)`'s semantic readiness zone text (`TsbReadinessZone`: `PmcFreshGreen`, `onSurfaceVariant`, `PmcOptimalBlue`, `error`) independently on its status line so readiness semantics MUST NEVER hijack the curve identity border.
  3. *Unambiguous Box-to-Curve Mapping, Uniform Colored Borders & Legend (`REQ-UI-2791.3`)*: Row 2 non-plotted derived KPIs (`ACWR`, `7T-Steigerung`) SHALL use thin neutral card borders (`1.dp`, `MaterialTheme.colorScheme.outlineVariant` at `0.55f` alpha) to preserve clear visual distinction and prevent color collision with `PmcCtlBlue` and `PmcAtlMagenta`, keeping semantic status coloring strictly on their status text/badge.
  4. *Unambiguous Box-to-Curve Mapping, Uniform Colored Borders & Legend (`REQ-UI-2791.4`)*: `PerformanceManagementChartCard` SHALL render a compact horizontal curve legend pairing each curve swatch (`PmcCtlBlue`, `PmcAtlMagenta`, `PmcTsbAmber`) with the existing `ATT-5678` trademark-free 9-locale labels (`athlete_profile_pmc_ctl_label`, `athlete_profile_pmc_atl_label`, `athlete_profile_pmc_tsb_label`).
  5. *Unclipped Multi-Line Readiness Badge & Uniform Row Heights (`REQ-UI-2791.5`)*: `PmcStatBadge` SHALL allow its readiness/status `badgeText` to wrap cleanly up to `2` lines (`maxLines = 2`, `softWrap = true`, `overflow = TextOverflow.Ellipsis`) so multi-word localized readiness labels (specifically DE `Optimaler Aufbau`, ES `Sobrecarga óptima`, FR `Surcharge optimale`, IT `Sovraccarico ottimale`) render without ellipsis clipping on 3-column mobile viewports (`360–412 dp`), while maintaining uniform aligned card heights via `Modifier.height(IntrinsicSize.Min)` and `Modifier.fillMaxHeight()` (`REQ-UI-495`).
  6. *CTL Area Fill Clamped to Zero Baseline `zeroY` (`REQ-UI-2791.6`)*: `PerformanceManagementChartCanvas` SHALL compute the clamped zero baseline `zeroY = (topPad + plotH * (1f - ((0.0 - yMin) / yRange).toFloat())).coerceIn(topPad, topPad + plotH)` (`topPad + plotH` only when `yMin >= 0`).
  7. *CTL Area Fill Clamped to Zero Baseline `zeroY` (`REQ-UI-2791.7`)*: `PerformanceManagementChartCanvas` SHALL anchor both the CTL `fillPath` closing edge and its vertical gradient `endY = zeroY`, producing zero pale-blue CTL shading below `0` whenever `CTL = 0` and `yMin < 0`.
  8. *Clean Rounded Y-Axis Bounds & Explicit `0` Tick (`REQ-UI-2791.8`)*: `AthleteMetricsPlotMath` SHALL provide a pure deterministic helper (`computePmcYAxisScale`) returning rounded Y-axis bounds and clean human-readable tick increments (`5, 10, 15, 20, 25, 50, ...` scaled by powers of 10) that explicitly include `0` whenever data spans or touches zero, rendering `0` once as an emphasized labeled gridline and eliminating arbitrary ticks (`30 / 2 / -26`) and adjacent duplicate zero lines.
  9. *`currentLocale` Decimal Formatting Parity for `ACWR` (`REQ-UI-2791.9`)*: `PerformanceManagementChartCard` SHALL format `pmcSummary.currentAcwr` using `currentLocale` (`LocalConfiguration.current.locales[0]`, `"%.2f"`) matching CTL/ATL/TSB formatting (`0` `Locale.US` or `Locale.getDefault()` drift in `PerformanceManagementChartCard`).
  10. *Modular Component Extraction & Behavioral Isolation (`REQ-UI-2791.10`)*: `PerformanceManagementChartCard`, `PmcStatBadge`, and `PerformanceManagementChartCanvas` SHALL be encapsulated in sibling `PerformanceManagementChartCard.kt`, preserving Banister/Coggan `TSB_t = CTL_{t-1} - ATL_{t-1}` calculation in `PowerPhysiologyCalculator.kt`, `ACWR` `CTL >= 15` / Tier-4 `sRPE` gating (`ATT-9360`), and reuse of existing `ATT-5678` 9-locale strings.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* **Fitness & Physiologie -> Fitness & Ermüdung** with populated PMC data (including `TsbReadinessZone.OPTIMAL_OVERLOAD`), *When* `PerformanceManagementChartCard` renders, *Then* Row 1 cards (`Fitness (42d)`, `Ermüdung (7d)`, `Form (Balance)`) display uniform colored all-around borders (`1.5.dp`, no top-only bar) matching `PmcCtlBlue`, `PmcAtlMagenta`, and `PmcTsbAmber` alongside a compact 3-curve legend, while `ACWR` and `7T-Steigerung` use thin neutral borders with semantic status text only.
  • *Given* a German (`de-DE`) mobile viewport (`360 dp`) with `Form (Balance)` in `OPTIMAL_OVERLOAD` (`Optimaler Aufbau`), *When* rendered, *Then* `Optimaler Aufbau` displays completely without ellipsis truncation (`hasVisualOverflow == false`), `ACWR` formats with a comma decimal separator via `currentLocale`, and all Row 1 cards maintain equal aligned heights.
  • *Given* a PMC series containing `CTL = 0` days alongside negative `TSB` values (e.g. `-21` to `+25`), *When* `PerformanceManagementChartCanvas` draws the chart, *Then* Y-axis ticks use clean rounded multiples explicitly including a single labeled `0` line (no duplicate zero line) and the CTL blue area fill closes at `zeroY` leaving negative territory unshaded.
  • *Given* Light and Dark/AMOLED rendered Compose screenshots (`Rule 8.5`), *When* inspected via `read_file`, *Then* all curves, swatches, legend, Y-axis ticks, and localized badges render cleanly with zero clipping, overlap, or theme contrast regressions.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-401` (`REQ-UI-401.3`/`.4`) and `REQ-UI-495` (`TST-UI-364`, `TST-UI-495`) targeting `AthleteProfileScreen.kt`, `PerformanceManagementChartCard.kt`, and `AthleteMetricsPlotMath.kt`.
  2. *Historical Origin & Commit Trace*: `ATT-3859` introduced PMC UI; `ATT-5678` replaced proprietary Peaksware trademarks across all 9 locales; `ATT-4927` (`REQ-UI-495`) added `IntrinsicSize.Min` uniform heights & dedicated `selectedPmcTimeRange`.
  3. *Root Reason for Existing Formulation*: Original `PmcStatBadge` shared one `accentColor` for both border and status text and anchored CTL fill to `topPad + plotH`, assuming positive series without sparse zero-CTL / negative-TSB onset periods.
  4. *Preservation of Core Invariants*: Preserves Banister/Coggan `TSB_t = CTL_{t-1} - ATL_{t-1}` (`PowerPhysiologyCalculator.kt` untouched), `ATT-9360` out-of-scope isolation, `ATT-5678` trademark-free 9-locale strings (`0` new keys), `IntrinsicSize.Min` + `fillMaxHeight()` uniform heights, `CompactSelectorPill` time-range selector, `AthleteProfileScreen.kt` within `(1500, 1975]` LoC, and `HrvRampTestScreenTest` `AthleteProfileScreenKt` symbol.

### REQ-UI-2792: PMC ACWR Low-CTL Building-Base Card Presentation & 9-Locale Trademark-Free Parity (`ATT-9360`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2792`
- **System Requirement(s)**: Derived (SW-only — Compose UI & 9-locale string refinement of `REQ-UI-401.1`/`.3`/`.4` & `REQ-UI-2791`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PerformanceManagementChartCard.kt`, `values*/strings.xml`
- **Localization Parity**: `9/9 locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) — athlete_profile_pmc_acwr_building_base`
- **Rationale**: When `PowerPhysiologyCalculator` gates `ACWR` below `MIN_CTL_FOR_ACWR = 15.0` (`REQ-WKO-039.1`), athletes with active workout history must see a calm, informative neutral hint (*Building base* / *Aufbauphase*) alongside `'—'` rather than a blank sub-label or false red *Risikobereich* alarm (`ATT-9360`).
- **Description**:
  1. *Neutral Building-Base ACWR Presentation (`REQ-UI-2792.1`)*: In `PerformanceManagementChartCard.kt`, when `pmcSummary.currentAcwr == null && (pmcSummary.dailyPoints.isNotEmpty() || pmcPlotPoints.isNotEmpty())`, the Row 2 ACWR `PmcStatBadge` SHALL remain visible, display `"—"` as `valueText`, display `stringResource(R.string.athlete_profile_pmc_acwr_building_base)` as `badgeText`, and style neutrally with `MaterialTheme.colorScheme.onSurfaceVariant` text and neutral `MaterialTheme.colorScheme.outlineVariant` border (is required to NEVER display red `error` or *Risikobereich* styling).
  2. *Neutral Building-Base ACWR Presentation (`REQ-UI-2792.2`)*: When both `pmcSummary.dailyPoints` and `pmcPlotPoints` are empty, `valueText` SHALL be `"—"`.
  3. *Neutral Building-Base ACWR Presentation (`REQ-UI-2792.3`)*: `badgeText` SHALL be `null`.
  4. *Neutral Building-Base ACWR Presentation (`REQ-UI-2792.4`)*: When `pmcSummary.currentAcwr != null` (`CTL >= 15.0`), `currentLocale` `"%.2f"` formatting and semantic `AcwrZone` text coloring (`REQ-UI-2791.1`/`.5`) SHALL remain intact.
  5. *9-Locale Trademark-Free String Parity (`REQ-UI-2792.5`)*: `athlete_profile_pmc_acwr_building_base` SHALL be defined and non-blank across all 9 supported locales in `app/src/main/res/values*/strings.xml` (`EN`: `Building base`, `DE`: `Aufbauphase`, `ES`: `Creando base`, `FR`: `Construction de base`, `IT`: `Costruzione base`, `JA`: `ベース構築中`, `NL`: `Basis opbouwen`, `PL`: `Budowanie bazy`, `PT`: `Construção de base`), with 100% parity verified by `TranslationParityTest` and `AthleteProfileContractAndLocalizationTest` (18 `athlete_profile_pmc_*` keys).

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `pmcSummary.currentAcwr == null` with populated workout history (`pmcSummary.dailyPoints.isNotEmpty() || pmcPlotPoints.isNotEmpty()`, `CTL < 15.0`), *When* `PerformanceManagementChartCard` renders, *Then* the ACWR card displays `"—"` and localized `athlete_profile_pmc_acwr_building_base` (DE: `Aufbauphase`, EN: `Building base`) in neutral styling without red warning text or truncation.
  • *Given* completely empty PMC history (`dailyPoints.isEmpty() && pmcPlotPoints.isEmpty()`), *When* `PerformanceManagementChartCard` renders, *Then* the ACWR card displays `"—"` with no building-base hint (`badgeText == null`).
  • *Given* all 9 supported locale `strings.xml` files, *When* `TranslationParityTest` and `AthleteProfileContractAndLocalizationTest` run, *Then* `athlete_profile_pmc_acwr_building_base` passes with 100% 9-locale parity (`EN, DE, ES, FR, IT, JA, NL, PL, PT`).

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-401` (`REQ-UI-401.1`/`.3`/`.4`) and `REQ-UI-2791` targeting `PerformanceManagementChartCard.kt` and `values*/strings.xml`.
  2. *Historical Origin & Commit Trace*: `ATT-3859` (`dc62bb3c`) introduced PMC ACWR card & 17 `athlete_profile_pmc_*` strings; `ATT-5678` made PMC labels trademark-free; `ATT-9357` extracted `PerformanceManagementChartCard.kt` with neutral Row 2 borders and `currentLocale` formatting.
  3. *Root Reason for Existing Formulation*: Previously `currentAcwrZone == null` unconditionally mapped to `acwrZoneText = null` because `acwr` was only `null` when `ctl <= 0.01` (empty history).
  4. *Preservation of Core Invariants*: Preserves `ATT-9357` Row 1 curve swatches/legend, Row 2 neutral `outlineVariant` borders, `IntrinsicSize.Min` uniform row heights, `currentLocale` formatting, `AthleteProfileScreen.kt` (`1,596/1,975` LoC untouched), and `ATT-5678` trademark-free 9-locale strings.

### REQ-UI-2793: ElevationProfile Canvas Hoisting, MapState Decoupling & Shared Base OkHttpClient (`ATT-6037`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2793`
- **System Requirement(s)**: Derived (SW-only — Compose draw-pass & recomposition performance refinement of `REQ-UI-326`, `REQ-MAP-051`, `REQ-MAP-052`, plus app-wide HTTP connection-pool sharing)
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ElevationProfile.kt`, `ElevationProfileDrawHelpers.kt`, `MapScreenWithTrack.kt`, `MapContentScope.kt`, `ATrainingTrackerMap.kt`, `TrackingViewModel.kt`, `SensorGridScreen.kt`, `TrackingElevationProfileSection.kt`, `TrackingTabGridContent.kt`, `AppHttpClient.kt`, `StravaHelper.kt`, `StravaAuthRepository.kt`, `StravaDataPurgeManager.kt`, `StravaUploader.kt`, `SegmentsRepository.kt`, `RoutesRepository.kt`, `ElevationService.kt`, `GoogleDriveClient.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Eliminates per-frame `Paint`/`Path`/`PathEffect` and $O(n)$ summit-scan allocations in `ElevationProfile`, stops `MapScreenWithTrack`, `ATrainingTrackerMap`/`MapContentScopeImpl`, and `SensorGridScreen` from recomposing on 1-Hz GPS updates via unremembered `MutableStateFlow` / composition-time `mutableStateListOf` mutation / `_uiState` copy-back, and shares OkHttp's `ConnectionPool` and `Dispatcher` app-wide without regressing service-specific timeouts or test injections (`ATT-6037`).
- **Description**:
  1. *ElevationProfile Canvas Allocation Hoisting & Coalesced Color Runs (`REQ-UI-2793.1`)*: `ElevationProfile.kt` and `ElevationProfileDrawHelpers.kt` SHALL precompute per-climb summit and span bounds via `remember(climbs)` (`precomputeClimbDrawData`), hoist a 6-category `ClimbCategory` `Paint` cache via `remember(density, colorScheme)` (`buildClimbBadgePaintCache`), hoist a single reusable `Path` (`remember { Path() }`) and `PathEffect`, and draw visible fill polygons coalesced per contiguous color run (`drawElevationSegmentsCoalesced`) followed by crisp top stroke segments.
  2. *ElevationProfile Canvas Allocation Hoisting & Coalesced Color Runs (`REQ-UI-2793.2`)*: `MapScreenWithTrack.kt` SHALL forward `viewModel.currentLocation` directly to `ATrainingTrackerMap` without collecting `currentLocation` at top level or instantiating a fresh mutable observable state per recomposition.
  3. *ElevationProfile Canvas Allocation Hoisting & Coalesced Color Runs (`REQ-UI-2793.3`)*: `MapContentScopeImpl` (`MapContentScope.kt`) SHALL back its synchronously collected DSL lists with plain `mutableListOf` (`Rule 66`), return a monotonic `contentRevision: Long` from `collect()` passed into `Render(currentZoom, contentRevision)` (preventing Compose Strong Skipping from freezing layer updates at constant zoom), and pass `scope.markers.toList()` to `MapBoundsController`.
  4. *True `mapState` Decoupling in `TrackingViewModel` & `SensorGridScreen` (`REQ-UI-2793.4`)*: `TrackingViewModel.observeMapState()` SHALL update strictly `_mapState.value` without copying 12 map fields back into `_uiState`.
  5. *True `mapState` Decoupling in `TrackingViewModel` & `SensorGridScreen` (`REQ-UI-2793.5`)*: `loadSensorFieldStates()` SHALL NOT pull volatile `_mapState.value` fields into `TrackingScreenState`.
  6. *True `mapState` Decoupling in `TrackingViewModel` & `SensorGridScreen` (`REQ-UI-2793.6`)*: `TrackingTabGridContent` SHALL pass `mapStateFlow = viewModel.mapState` to `SensorGridScreen` without collecting it at the parent scope.
  7. *True `mapState` Decoupling in `TrackingViewModel` & `SensorGridScreen` (`REQ-UI-2793.7`)*: `SensorGridScreen` SHALL collect `mapStateFlow` strictly inside `TrackingMapContainer` (`collectAsStateWithLifecycle`) and collect `currentLocationFlow` plus distinct `activeNavigatedRoute` strictly inside `TrackingElevationProfileSection` when `showElevationProfile == true`, preserving `TrackingScreenState` backward-compatible defaults (`REQ-UI-326`) and modular separation between `SensorGridScreen.kt` and its map/elevation child containers.
  8. *App-Wide Shared Base `OkHttpClient` (`REQ-UI-2793.8`)*: `AppHttpClient` (`com.atrainingtracker.trainingtracker.util`) SHALL provide a singleton `shared: OkHttpClient` and `newBuilder(): OkHttpClient.Builder`.
  9. *App-Wide Shared Base `OkHttpClient` (`REQ-UI-2793.9`)*: All 9 default production HTTP sites (`StravaAuthRepository`, `StravaDataPurgeManager`, `StravaUploader`, `SegmentsRepository` ×3, `RoutesRepository` ×3) SHALL use `AppHttpClient.shared`.
  10. *App-Wide Shared Base `OkHttpClient` (`REQ-UI-2793.10`)*: All 3 custom-timeout sites (`StravaHelper` 15/15/20 s, `ElevationService` 5/5/5 s, `GoogleDriveClient` 30/60/60 s) SHALL derive via `AppHttpClient.newBuilder()` sharing the base `ConnectionPool` and `Dispatcher` while preserving custom timeouts and test constructor/setter injections.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `ElevationProfile` with climbs and 600 segments across 3 contiguous slope-color bands, *When* redrawing during zoom/pan/scrubbing, *Then* `precomputeClimbDrawData` and `buildClimbBadgePaintCache` avoid per-frame scans/`Paint` allocations, `drawElevationSegmentsCoalesced` reuses one `Path` emitting 3 coalesced fills, and `MapScreenWithTrack` does not recompose on `currentLocation` emissions.
  • *Given* `TrackingViewModel` and `SensorGridScreen` with active `mapStateFlow` and `currentLocationFlow`, *When* 1-Hz GPS speed, bearing, track, or location ticks emit, *Then* `viewModel.mapState` updates immediately while `viewModel.uiState` remains referentially unchanged (`===`) and `SensorGridScreen` sensor tiles incur zero host recompositions.
  • *Given* all production default and custom-timeout HTTP clients, *When* instantiated with default parameters, *Then* all clients share `AppHttpClient.shared`'s `ConnectionPool` and `Dispatcher` while preserving custom timeouts (`StravaHelper`, `ElevationService`, `GoogleDriveClient`) and test injections (`StravaHelper.httpClient`, `ElevationService`, `GoogleDriveClient`, `StravaUploader`).

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-326` (*Tracking Map Recomposition Boundary Isolation*, `ATT-2944`), `REQ-MAP-051`, and `REQ-MAP-052` targeting `ElevationProfile.kt`, `MapScreenWithTrack.kt`, `TrackingViewModel.kt`, `SensorGridScreen.kt`, `TrackingTabGridContent.kt`, and all production `OkHttpClient` sites.
  2. *Historical Origin & Commit Trace*: `ATT-2944` introduced `_mapState` but retained `_uiState` copy-back for legacy readers; `ATT-3775` added speed/bearing assertions on `uiState`; `ATT-6033` Round 1–3 code reviews verified all 12 `OkHttpClient` sites and timeout/injection fences.
  3. *Root Reason for Existing Formulation*: Copy-back kept `SensorGridScreen` working prior to migrating it to `mapStateFlow`; individual repositories instantiated `OkHttpClient()` locally before a shared app-level base client existed.
  4. *Preservation of Core Invariants*: Preserves `TrackingScreenState` defaults (`TrackingMapIsolationContractTest`, `InterfaceSignatureDriftContractTest`), `SensorGridScreen.kt <= 1,953` LoC & `ElevationProfile.kt <= 1,500` LoC (`ArchitectureConformanceContractTest`), `Rule 66` `SegmentIndexHolder`, custom HTTP timeouts, test injections, and 0 string modifications.

### REQ-UI-2802: Legacy UI & Package Decommissioning Part 2 — Deprecated Screens, Modular Zone Settings, Dead Branches, OpenCSV & Frozen Pebble Subsystem [Verified]
- **Tests**: `TST-UI-2802`
- **Tickets**: `ATT-8130`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `ZoneSettingsScreen.kt`, `HrvDfaA1SettingsSection.kt`, `ZonePreviewComponents.kt`, `ZonesSettingsViewModel.kt`, `TrackOnMapScreen.kt`, `HrvRampTestScreen.kt`, `HrvRampTestViewModel.kt`, `HrvRampTestConfig.kt`, `TrainingApplication.java`, `MyHelper.java`, `BTLERadarDevice.java`, `CSVFileWriter.java`, `Rfc4180CsvWriter.kt`, `DatabaseSchemaRegistry.kt`, `AndroidManifest.xml`, `app/build.gradle`, `app/proguard-rules.pro`
- **Rationale**: Duplicate deprecated screens (`AdvancedTuningDialog` missing `SwimmingSection`), unregistered `ZonesSettingsActivity`, dead legacy branches (`TrackOnMapScreen` non-tab branch, `HrvRampTestScreen` `PreFlightSensorCard`), forwarding shims, synthetic non-protocol radar test decoders, vendored 2005 JDBC-tainted `opencsv`, and the discontinued Pebble smartwatch subsystem (`PebbleView.db`, `pebblekit:4.0.1`, `ConfigViews*`) created feature drift and continuous build/schema maintenance burden (~2,500+ LoC).
- **Description**:
  1. *Unified Tuning, Modular Zones & Dead UI Branch Removal (`REQ-UI-2802.1`)*: `SettingsBottomSheetType.ADVANCED_TUNING`, `AdvancedTuningDialog.kt`, and `ClusterTuningScreen.kt` SHALL be physically removed so all expert-settings entry points route strictly to `AdvancedTuningScreen` (including `SwimmingSection`).
  2. *Unified Tuning, Modular Zones & Dead UI Branch Removal (`REQ-UI-2802.2`)*: Unregistered `class ZonesSettingsActivity` SHALL be removed.
  3. *Unified Tuning, Modular Zones & Dead UI Branch Removal (`REQ-UI-2802.3`)*: Compose zone screens + `ZonesSettingsViewModel` SHALL reside modularly under `ui/settings/zones/` (`ZoneSettingsScreen.kt`, `HrvDfaA1SettingsSection.kt`, `ZonePreviewComponents.kt`, `ZonesSettingsViewModel.kt`) sharing a single deduplicated `ZoneLivePreviewTileCard`.
  4. *Unified Tuning, Modular Zones & Dead UI Branch Removal (`REQ-UI-2802.4`)*: The unreachable non-tab `else` branch in `TrackOnMapScreen.kt` and unreachable `PreFlightSensorCard` / `HrvTestPhase.PRE_FLIGHT` in `HrvRampTest*` SHALL be deleted while preserving inline `CONFIG`-phase `evaluatePreFlightQuality`.
  5. *Dead Helpers, Shims & Hardware-Authentic Radar Decoding (`REQ-UI-2802.5`)*: `TrackOnMapHelper.java` (+ `TrainingApplication.trackOnMapHelper`), `ui/util/Event.kt`, `DynamicalPowerHrEngine.kt` (updating `docs/architecture.md`), `MyHelper.formatRank()`, `ui/components/FastScrollbar.kt` (redirecting callers to `ui.components.core.FastScrollableBox`), and `ui/components/BottomSheetUtils.kt` SHALL be removed.
  6. *Dead Helpers, Shims & Hardware-Authentic Radar Decoding (`REQ-UI-2802.6`)*: Invented synthetic V1 (`0x00`) and V2 (`0x01`, `1 + 8*N`) test decoders SHALL be removed from `BTLERadarDevice.java` so production parsing exclusively accepts authentic Garmin Varia V1 (`(header & 0x0F) == 0x02`) and RearVue 820 V2 (`2-byte heartbeat`, `5/6-byte status`, `2 + 9*N`) frames.
  7. *OpenCSV Replacement & Frozen Pebble Subsystem Excision (`REQ-UI-2802.7`)*: Vendored `au/com/bytecode/opencsv/*` (+ `package.html`) SHALL be replaced in `CSVFileWriter.java` by minimal internal `Rfc4180CsvWriter.kt` preserving exact RFC-4180 comma/quote/newline/null parity and deleted.
  8. *OpenCSV Replacement & Frozen Pebble Subsystem Excision (`REQ-UI-2802.8`)*: Frozen `smartwatch/pebble/*`, `PebbleDatabaseManager` (`PebbleView.db` entry in `DatabaseSchemaRegistry`), `ConfigViewsActivityClassic`, `ConfigViewsFragment`, `ConfigViewFragment`, `com.getpebble:pebblekit:4.0.1`, `AndroidManifest.xml` Pebble activity/services, `proguard-rules.pro` PebbleKit rules, `TrainingApplication` Pebble hooks, 3 orphaned XML layouts (`pebble_config_list_5.xml`, `main_activity_without_navigation.xml`, `tabbed_config_views.xml`), and `icon_pebble.png` SHALL be physically removed, with PebbleKit moved to Domain 5 (`PERMANENTLY DECOMMISSIONED`) in `docs/system/system_context.md` and removed from active `SYS-EL-04`/`SYS-IF-04` in `docs/system/system_architecture.md`.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `app/src/main`, `AndroidManifest.xml`, `app/build.gradle`, and `app/proguard-rules.pro`, *When* compiling and running unit/contract tests, *Then* all 23 excised classes/packages, 3 orphaned XML layouts, `pebblekit:4.0.1`, and synthetic radar `0x00`/`0x01` decoders are absent while `AdvancedTuningScreen`, `ZoneSettingsScreen` (`ui/settings/zones/`), `TrackOnMapScreen`, `HrvRampTestScreen`, `Rfc4180CsvWriter`, and authentic Varia V1/V2 radar decoding compile and test green.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Consolidates `REQ-UI-262`, `REQ-UI-357`, `REQ-UI-384`, `REQ-UI-441`, `REQ-TRK-061.4`, `REQ-TRK-072`, `REQ-CON-028.4`, `REQ-BLD-001`, `REQ-BLD-003`, `REQ-MIG-057`, `REQ-PRO-053`, `REQ-ARC-003`.
  2. *Preservation of Core Invariants*: Preserves all 12 `AdvancedTuningScreen` sections incl. `SwimmingSection`, `ZoneSettingsScreen` 4-tab layout & `ZoneCalculatorDialog`, inline `CONFIG`-phase `evaluatePreFlightQuality`, `CSVFileWriter` RFC-4180 wire format & cancellation, authentic Garmin Varia V1/V2 BLE parsing, `DatabaseSchemaRegistry` 21-DB + `TrackingViews.db` parity, `res/layout/` 6 active XMLs, and 9-locale `strings*.xml` parity (`0` string changes).

### REQ-UI-2803: Unified Telemetry Chart Gesture/Cache Engine, MapDetailLayout Viewport Deduplication & Tab-Isolated AthleteProfileViewModel Flows (`ATT-8134`) [Verified]
- **Tests**: `TST-UI-2803`
- **Tickets**: `ATT-8134`
- **System Requirement(s)**: Derived (SW-only — post-workout telemetry chart gesture/cache consolidation, `MapDetailLayout` viewport deduplication, and `AthleteProfileViewModel` tab-flow isolation refining `REQ-UI-192`, `REQ-UI-206`, `REQ-UI-226`, `REQ-UI-232`, `REQ-UI-234`, `REQ-UI-260`, `REQ-UI-261`, `REQ-UI-513.4`, `REQ-UI-2789`, `REQ-UI-2793`, `REQ-UI-2795`, `REQ-REV-015`, `REQ-STB-020.4`)
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TelemetryChartGestures.kt`, `TelemetryChartCacheHelpers.kt`, `ElevationProfile.kt`, `TelemetryMetricGraph.kt`, `TelemetryMetricUtils.kt`, `TelemetryOverlayComponents.kt`, `TelemetryChartCanvasHelpers.kt`, `SpeedFormatter.kt`, `PaceFormatter.kt`, `MapDetailLayout.kt`, `TelemetryChartStack.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`
- **Rationale**: Eliminates gesture feature drift between `ElevationProfile` and `TelemetryMetricGraph`, removes 60-Hz per-frame curve `Path`/`Brush`/`PathEffect` allocations and speed/pace unit conversion round-trips, collapses duplicated `MapDetailLayout` viewports/`GlobalTelemetryZoomToolbar` calls while fixing `isTimeDomain` inconsistency, and isolates `AthleteProfileViewModel` tab flows so non-PMC chip clicks never recompute Banister PMC while `_hrMaxBpm` updates reactively (`ATT-8134`).
- **Description**:
  1. *Shared Chart Gesture Modifier, `drawWithCache` & Single-Pass Unit Formatting (`REQ-UI-2803.1`)*: `TelemetryChartGestures.kt` SHALL provide `Modifier.telemetryChartGestures` shared by `ElevationProfile` and `TelemetryMetricGraph` supporting 2-finger centroid-anchored pinch-zoom + pan, `ChartGestureDisambiguator` slope disambiguation, drag/tap scrub, double-tap zoom reset (`350 ms`), and O(log N) binary search preserving `FLOOR` (`ElevationProfile`) vs `NEAREST` + trackless (`TelemetryMetricGraph`) semantics.
  2. *Shared Chart Gesture Modifier, `drawWithCache` & Single-Pass Unit Formatting (`REQ-UI-2803.2`)*: `TelemetryMetricGraph` and `ElevationProfile` SHALL cache viewport-downsampled curve `Path`/`Brush`/`PathEffect` geometry via `Modifier.drawWithCache` keyed strictly on non-scrub inputs so 60-Hz `currentDistance` scrubbing performs zero curve path rebuilds while preserving HRV artifact gap breaks and zoom-edge anchors.
  3. *Shared Chart Gesture Modifier, `drawWithCache` & Single-Pass Unit Formatting (`REQ-UI-2803.3`)*: `SpeedFormatter.formatUserUnitWithUnits`, `PaceFormatter.formatPaceMinutesWithUnits`, `TelemetryMetricUtils.formatValue`, and `TelemetryOverlayComponents.formatPrimaryActiveValueText` SHALL format extracted display values directly without `m/s -> userUnit -> m/s -> userUnit` or `min/unit -> sec/m -> min/unit` round-trips.
  4. *`MapDetailLayout` & `TelemetryChartStack` Deduplication and Domain Consistency (`REQ-UI-2803.4`)*: `MapDetailLayout.kt` SHALL bundle layout/analytics/callback parameters into cohesive state/config models (preserving backward-compatible call sites), unify the 4 lower-viewport blocks and 8 `GlobalTelemetryZoomToolbar` calls through `MapDetailLowerViewport` and `MapDetailZoomToolbar`, and resolve `isTimeDomain` strictly via `ProfileDomainMath.isEffectiveTimeDomain` across `ElevationProfile`, `ActivityCarriageSyncBar`, `TelemetryChartStack`, and `ScrubbingTelemetryBadge` while preserving `ATT-9168` (`REQ-REV-015`) on-demand offscreen snapshot header isolation.
  5. *`MapDetailLayout` & `TelemetryChartStack` Deduplication and Domain Consistency (`REQ-UI-2803.5`)*: `TelemetryChartStack.kt` SHALL deduplicate repeated metric-chart invocations via a shared `TelemetryChartViewport` helper while preserving all 8 `TelemetryChartKind` sections, overlays, zone distributions, and `testTag`s.
  6. *Tab-Isolated `AthleteProfileViewModel` Flows, Reactive `_hrMaxBpm` & Deduplicated Time-Range Callback (`REQ-UI-2803.6`)*: `AthleteProfileViewModel.kt` SHALL split the 14-flow cross-tab `combine` into 4 independent tab-specific observable UI states (`bodyUiState`, `pmcUiState`, `hrvUiState`, `cardioUiState`) assembled without recomputation into `uiState`, keeping Banister PMC calculation (`PowerPhysiologyCalculator.computePerformanceManagementChart`) subscribed strictly to `_workoutLoadSamples`, distinct `(latestFtp, latestHrRest)`, and reactive `_hrMaxBpm` (`Rule 39`) so unrelated tab chip clicks never recompute PMC while `_hrMaxBpm` changes propagate reactively.
  7. *Tab-Isolated `AthleteProfileViewModel` Flows, Reactive `_hrMaxBpm` & Deduplicated Time-Range Callback (`REQ-UI-2803.7`)*: `AthleteProfileScreen.kt` SHALL invoke `onSelectTimeRange(range)` once per time-range selection without redundant double mutation alongside `onSelectPmcTimeRange`/`onSelectCardioTimeRange`, preserving `REQ-UI-513.4` coordinated time ranges and Java-compatible overloaded entry points reflection compatibility.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `ElevationProfile` and `TelemetryMetricGraph`, *When* the user pinch-zooms, double-taps, or scrubs at 60 Hz, *Then* both charts share `Modifier.telemetryChartGestures` with O(log N) search and `drawWithCache` cached curve paths, and `TelemetryMetricUtils` formats speed/pace in one conversion pass.
  • *Given* `MapDetailLayout` in portrait and landscape, *When* toggling distance/time domains or zooming, *Then* all charts receive consistent `ProfileDomainMath.isEffectiveTimeDomain`, zoom controls route through one shared `MapDetailZoomToolbar` helper, and `ATT-9168` snapshot behavior remains intact.
  • *Given* `AthleteProfileViewModel` with loaded workouts, *When* toggling a non-PMC filter chip or updating `_hrMaxBpm`, *Then* Banister PMC is not recomputed on unrelated chip clicks while `_hrMaxBpm` changes reactively update `pmcUiState`/`uiState`.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-192`, `REQ-UI-206`, `REQ-UI-226`, `REQ-UI-232`, `REQ-UI-234`, `REQ-UI-260`, `REQ-UI-261`, `REQ-UI-513.4`, `REQ-REV-015`, `REQ-STB-020.4`.
  2. *Preservation of Core Invariants*: Preserves `Rule 64` horizontal plot alignment (`50.dp` start / `72:28` landscape), `Rule 69/70` marginal histograms, `ATT-6037` climb badge Paint/Path hoisting, `ATT-9168` offscreen snapshot isolation, `REQ-UI-513.4` synchronized tab time ranges & tab ordering, `REQ-STB-020.4` unfinished-workout SQL deduplication, and `0` string resource changes.

### REQ-UI-2805: Summary-Section-to-Detail-Tab Dynamic Navigation Resilient to Tab Customization (`ATT-8721`) [Verified]
- **Tests**: `TST-UI-2805`
- **Tickets**: `ATT-8721`
- **System Requirement(s)**: Derived (SW UI navigation refining `REQ-UI-408` and `REQ-UI-499`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `WorkoutDetailTabConfig.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `MapDetailLayout.kt`, `TrackOnMapAftermathViewModel.kt`, `WorkoutLaps.kt`, `WorkoutSummary.kt`, `WorkoutList.kt`, `WorkoutTabsScreen.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutClustersScreen.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Tapping any summary section inside `WorkoutSummary` previously invoked parameterless `onMapClick()`, and `WorkoutDetailTabbedContent` unconditionally initialized `HorizontalPager` at tab index `0`. Because athletes can rename, reorder, and delete Workout Details tabs (`REQ-UI-408`), navigation must resolve the target tab dynamically by `WorkoutDetailSectionType` membership rather than hardcoded indices or titles.
- **Description**:
  1. *Section Identity Propagation (`REQ-UI-2805.1`)*: `WorkoutSummary`, `WorkoutList`, and `WorkoutTabsScreen` SHALL propagate tapped `WorkoutSectionType` via optional `onSectionClick: ((WorkoutSectionType) -> Unit)? = null` across summary sections (`RPE_AND_FEEL`, `DETAILS`, `DESCRIPTION`, `EXTREMA`, `LAPS`, `MAP`, `ELEVATION`, `CHARTS`, `ZONES`, `GRADE_DISTRIBUTION`), mapped via `WorkoutSectionType.toWorkoutDetailSectionType()` into `initialSection: WorkoutDetailSectionType? = null` on `TrackOnMapScreen` and `WorkoutDetailTabbedContent`.
  2. *Membership-Based Tab Resolution & Safe Fallbacks (`REQ-UI-2805.2`)*: `WorkoutDetailTabConfig.resolveTabIndexForSectionOrNull` and `resolveTabIndexForSection` SHALL locate the first active tab in `visibleTabs` whose `normalizedSections` contains `initialSection` (when `availability.isSectionActive(initialSection)` is `true`), ignoring tab titles, presets, and original default indices, and falling back safely to tab `0` if the section's tab was deleted or the section is unavailable for the workout.
  3. *Async Hydration & Intra-Tab / Single-Page Section Scrolling (`REQ-UI-2805.3`)*: `TrackOnMapScreen` and `WorkoutDetailTabbedContent` SHALL await persisted DataStore tab configuration (`workoutDetailTabsOrderFlow` collected with `initial = null`) and `TrackOnMapAftermathViewModel` loading (`AftermathMapUIState.isLoading`) before finalizing/discarding `initialSection`, jump to the resolved tab, and scroll to the target section inside multi-section tabs or single-page mode (`visibleTabs.size == 1`) across both pure `Column` and `MapDetailLayout` (`lowerScrollState`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a workout summary card and customized Workout Details tabs (renamed, reordered, or custom-grouped), *When* the athlete taps a summary section (e.g. `ZONES`, `EXTREMA`, `ELEVATION`, `CHARTS`, `LAPS`, `MAP`), *Then* Workout Details opens directly on the visible tab whose `normalizedSections` contains that `WorkoutDetailSectionType`.
  • *Given* a workout where the tab containing `initialSection` was deleted or the section is unavailable, *When* Workout Details opens, *Then* it falls back safely to tab `0` without crashing or out-of-bounds pager errors.
  • *Given* single-page mode (`visibleTabs.size == 1`) or a multi-section tab, *When* Workout Details opens for a tapped `initialSection`, *Then* the page scrolls smoothly to bring that section into view.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-408` (*Multi-Tab Workout Details*, `ATT-3920`) and `REQ-UI-499` (*Reorderable WorkoutSummary*, `ATT-6213`).
  2. *Preservation of Core Invariants*: `WorkoutHeader` click (`initialSection = null` -> tab `0`), `WorkoutSummaryCompact` click, `pendingAutoShare` snapshot capture, `WorkoutLaps` per-row/split/move actions, `StravaHelper.openActivity`, `ExportStatus` inline toggle, `WorkoutPhotoStrip` preview/add, `HorizontalPager` gesture isolation (`REQ-UI-408.4`), and pinned `InterfaceSignatureDriftContractTest` signatures remain 100% preserved.

### REQ-UI-2807: Unified Canonical Red Destructive Confirmation Buttons Across All Dialogs (`ATT-9799`, `ATT-9809`) [Verified]
- **Tests**: `TST-UI-2807`
- **Tickets**: `ATT-9799`, `ATT-9809`
- **System Requirement(s)**: Derived (SW UI design system refining `REQ-UI-150`, `REQ-UI-129`, and `REQ-UI-061`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `AppDialogActions.kt`, `DeleteConfirmationDialog.kt`, `DeleteOldWorkoutsDialog.kt`, `DevicesTabbedScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClustersScreen.kt`, `ZoneHistoryDialog.kt`, `OfflineMapsScreen.kt`, `WorkoutPhotoPreviewBottomSheet.kt`, `DeleteLapConfirmationDialog.kt`, `CropWorkoutScreen.kt`, `StravaSettingsDialog.kt`, `WorkoutDiagnosticBottomSheet.kt`, `ImportBackupTabsScreen.kt`, `ClusterTuningSection.kt`, `docs/design_guidelines.md`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Destructive confirmation dialogs across the application previously rendered inconsistently: `DeleteConfirmationDialog` (including *Delete old workouts* step 2 in `WorkoutTabsScreen.kt:192`), `DeleteOldWorkoutsDialog`, and `DevicesTabbedScreen` rendered primary-blue `TextButton`s, while other dialogs split between ad-hoc borderless red `TextButton`s and inline filled red `Button`s. Following Pixel 10 PO review (`ATT-9809`), `AppDialogActions.DestructiveConfirmButton` renders as a borderless red `TextButton` rather than a solid filled red pill so irreversible actions remain unmistakably marked in semantic error red without drawing excessive visual prominence (especially in Dark/AMOLED mode).
- **Description**:
  1. *Canonical Destructive Action Component (`REQ-UI-2807.1`)*: `AppDialogActions` SHALL expose `DestructiveConfirmButton(onClick, modifier, text, enabled, maxLines)` rendering a borderless Material 3 `TextButton` with `ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)` (transparent container, red `error` text, standard muted disabled content color when `enabled = false`) and overflow-safe `Text`.
  2. *Canonical Destructive Action Component (`REQ-UI-2807.2`)*: This standard SHALL be documented in `docs/design_guidelines.md` (§5.3, `v1.0.5`).
  3. *App-Wide Destructive Dialog Unification (`REQ-UI-2807.3`)*: `DeleteConfirmationDialog` (covering `WorkoutTabsScreen.kt:192` *Delete old workouts*, `WorkoutDeleteDialog`, `SportTypesTabsScreen`, `AthleteProfileScreen`, `EquipmentTabsScreen`, `KnownLocationsScreen`, `RouteItem`) and all 13 remaining direct destructive confirmation `AlertDialog`s (`DeleteOldWorkoutsDialog`, `DevicesTabbedScreen`, `WorkoutClusterHeatmapScreen`, `WorkoutClustersScreen`, `ZoneHistoryDialog`, `OfflineMapsScreen`, `WorkoutPhotoPreviewBottomSheet`, `DeleteLapConfirmationDialog`, `CropWorkoutScreen`, `StravaSettingsDialog`, `WorkoutDiagnosticBottomSheet`, `ImportBackupTabsScreen`, `ClusterTuningSection`) SHALL delegate their destructive confirm CTA to `AppDialogActions.DestructiveConfirmButton`, pair it with a neutral borderless `TextButton` cancel CTA, and declare `containerColor = MaterialTheme.colorScheme.surface` and `tonalElevation = 0.dp`.
  4. *Static Regression Guardrail (`REQ-UI-2807.4`)*: `GlobalDeleteContextMenuAuditTest` SHALL scan every `.kt` file under `app/src/main/java/` and verify that every destructive confirmation `AlertDialog` delegates its `confirmButton` to `AppDialogActions.DestructiveConfirmButton` and declares `containerColor = MaterialTheme.colorScheme.surface` and `tonalElevation = 0.dp`, with deterministic negative and positive self-tests.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* any destructive confirmation dialog in the app (including *Delete old workouts* step 1 & step 2 in `WorkoutTabsScreen.kt`), *When* opened in Light, Dark, or AMOLED theme (in `en` or `de`), *Then* the destructive confirmation button renders as a borderless red `TextButton` with `MaterialTheme.colorScheme.error` text, zero solid red container fill, muted disabled styling when `enabled = false`, and zero text clipping/wrapping regressions.
  • *Given* a synthetic `AlertDialog` using a primary-blue `TextButton` or ad-hoc red `TextButton` for deletion, *When* `GlobalDeleteContextMenuAuditTest` runs, *Then* the audit deterministically fails with the offending file and line number.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-150` (`ATT-1034`, `AppDialogActions`), `REQ-UI-129` (`ATT-704`, two-step bulk workout deletion), and `REQ-UI-061` (global delete standards).
  2. *Preservation of Core Invariants*: `AppDialogActions.SaveCancel`/`Confirm`/`CancelOnly` signatures, `DeleteConfirmationDialog` 4-arg compatibility, `BottomSheetVisualContractTest` `surface`/`0.dp` tokens, existing `testTag`s, two-step bulk delete input validation, and `SourceTextReadingAuditContractTest` guard ceiling (`<= 22`) remain 100% preserved.

### REQ-UI-2809: `ui/aftermath/` Design Guideline, 9-Language Localization, Canonical Unit Formatter, >=48dp Touch Target & Theme Centralization Remediation (`ATT-10156`) [Verified]
- **Tests**: `TST-UI-2809`
- **Tickets**: `ATT-10156`
- **System Requirement(s)**: Derived (SW UI design system, accessibility & localization compliance refining `REQ-UI-381`, `REQ-UI-2803`, `REQ-UI-2807`, `REQ-PER-018`, `REQ-PER-037`, `REQ-REV-020`, `REQ-SET-111`, `REQ-UI-368`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `DistanceFormatter.kt`, `AltitudeFormatter.kt`, `TimeFormatter.kt`, `Color.kt`, `HrvThresholdSummaryCard.kt`, `SwimWorkoutAdjustCard.kt`, `PeriodBarGraph.kt`, `RaceHistoryEvaluator.kt`, `CropWorkoutScreen.kt`, `WorkoutFilterBottomSheet.kt`, `WorkoutRpeFeelSection.kt`, `LapSplitVisualizer.kt`, `WorkoutMmpCurveCard.kt`, `CardioPowerDynamicsCard.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `WorkoutPhotoStrip.kt`, `RaceHistoryEvaluationView.kt`, `StandaloneRaceCard.kt`, `PeriodsTabsScreen.kt`, `WorkoutTimePhotoPickerSheet.kt`, `InteractivePeriodMap.kt`, `PeriodSummaryCard.kt`, `TelemetryHistogramChart.kt`, `PeriodList.kt`, `strings_hrv.xml` (9 locales), `strings_swimming.xml` (9 locales)
- **Localization Parity**: `Complete (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — hrv_zone_comparison_adjustment_ramp, hrv_zone_comparison_adjustment_step, hrv_zone_comparison_adjustment_free, swim_adjust_lengths_decrease_cd, swim_adjust_lengths_increase_cd)`
- **Rationale**: Code & Architecture Review `ATT-10090` (finding `G-08`) identified hardcoded English strings and raw `+/-` content descriptions, inline manual unit math/formatting in `PeriodBarGraph` and `RaceHistoryEvaluator`, 18 sub-`48.dp` `IconButton`/`FilledTonalIconButton` touch targets across 11 `ui/aftermath/` files, a solid red-filled Crop sheet CTA without single-line protection, HRV confirmation `AlertDialog`s missing canonical `containerColor`/`tonalElevation`, raw `Color.White`/`Color.Black` literals (including an invisible white highlight stroke on Light Mode histogram cards), and raw `MaterialTheme` wrappers in `@Preview` composables.
- **Description**:
  1. *9-Language Localization & Canonical Unit Formatting (`REQ-UI-2809.1`)*: `HrvThresholdSummaryCard` SHALL localize the ramp/step/free adjustment labels (`hrv_zone_comparison_adjustment_*`).
  2. *9-Language Localization & Canonical Unit Formatting (`REQ-UI-2809.2`)*: `SwimWorkoutAdjustCard` SHALL localize decrement/increment lap content descriptions (`swim_adjust_lengths_decrease_cd`, `swim_adjust_lengths_increase_cd`) across all 9 locales.
  3. *9-Language Localization & Canonical Unit Formatting (`REQ-UI-2809.3`)*: `PeriodBarGraph.formatMetricValue` and `RaceHistoryEvaluator.formatOfficialDistance` SHALL delegate all distance, ascent, and compact duration math/formatting to canonical `DistanceFormatter`, `AltitudeFormatter`, and `TimeFormatter` helpers strictly honoring `MyUnits.IMPERIAL`/`METRIC` and `Locale.getDefault()`.
  4. *Accessible `>= 48.dp` Touch Targets Across `ui/aftermath/` (`REQ-UI-2809.4`)*: All 18 cited `IconButton` / `FilledTonalIconButton` sites across `WorkoutFilterBottomSheet`, `WorkoutRpeFeelSection`, `LapSplitVisualizer`, `WorkoutMmpCurveCard`, `CardioPowerDynamicsCard`, `FullScreenWorkoutMapScrubberPanel`, `WorkoutPhotoStrip`, `SwimWorkoutAdjustCard`, `RaceHistoryEvaluationView`, `StandaloneRaceCard`, and `PeriodsTabsScreen` SHALL provide `>= 48.dp × 48.dp` interactive touch targets while preserving compact visual icon surfaces and zero clipping/wrapping at 130% 360dp.
  5. *M3 Dialogs, Crop CTA, Theme Token Centralization & Previews (`REQ-UI-2809.5`)*: `CropWorkoutScreen`'s sheet action bar destructive CTA SHALL replace solid red `Button(containerColor = error)` with M3 outlined destructive styling (`OutlinedButton` with `error` content/border) and `maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis`.
  6. *M3 Dialogs, Crop CTA, Theme Token Centralization & Previews (`REQ-UI-2809.6`)*: Both `HrvThresholdSummaryCard` confirmation `AlertDialog`s SHALL declare `containerColor = MaterialTheme.colorScheme.surface` and `tonalElevation = 0.dp`.
  7. *Theme Token Centralization (`REQ-UI-2809.7`)*: Raw `Color.White`/`Color.Black` in `WorkoutTimePhotoPickerSheet`, `InteractivePeriodMap`, `PeriodSummaryCard`, and `TelemetryHistogramChart` SHALL be replaced with centralized `TTColor` / `MaterialTheme.colorScheme` tokens.
  8. *Themed Compose Previews (`REQ-UI-2809.8`)*: `@Preview` composables in `SwimWorkoutAdjustCard`, `PeriodList`, and `PeriodSummaryCard` SHALL wrap their preview content in `ATrainingTrackerTheme`.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* any of the 9 supported locales and either `MyUnits.METRIC` or `MyUnits.IMPERIAL`, *When* formatting period bar metrics, race official distances, HRV confirmation dialogs, or Swim adjust controls, *Then* zero hardcoded English strings or inline unit conversions remain and `TranslationParityTest` passes 100%.
  • *Given* the 11 `ui/aftermath/` screens rendered at `360.dp` width (including `de`/`pl` at 130% font scale), *When* measuring interactive icon button bounds, *Then* all 18 cited controls measure `>= 48.dp` in both width and height with zero text clipping or mid-word wrapping.
  • *Given* Light, Dark, and AMOLED themes, *When* inspecting `CropWorkoutScreen`, `HrvThresholdSummaryCard` confirmation dialogs, `WorkoutTimePhotoPickerSheet`, `InteractivePeriodMap`, `PeriodSummaryCard`, `TelemetryHistogramChart`, and updated `@Preview`s, *Then* zero raw `Color.White`/`Color.Black` literals remain, `ThemeColorCentralizationAuditTest` passes, and visual contrast complies with `docs/design_guidelines.md §5.3–§5.4`.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-381`, `REQ-UI-2803`, `REQ-UI-2807`, `REQ-PER-018`, `REQ-PER-037`, `REQ-REV-020`, `REQ-SET-111.3`, and `REQ-UI-368`.
  2. *Preservation of Core Invariants*: Exact `PeriodBarGraph` compact label outputs (`TST-PER-029`, `TST-PER-036`), `RaceHistoryEvaluator` official distance outputs (`TST-REV-021`, `TST-REV-027.3`), `PeriodsTabsScreen` `start = 4.dp` header alignment (`REQ-UI-513`), `CropWorkoutScreen` non-nested scroll safety (`REQ-UI-368`), and `ThemeColorCentralizationAuditTest` zero-hex-outside-`Color.kt` invariants remain 100% preserved.

### REQ-UI-2810: `ui/tracking/` Destructive Tab-Delete Guard, 9-Language Localization, M3 Sheets/Insets, Theme Token Centralization & >=48dp Touch Target Remediation (`ATT-10151`) [Verified]
- **Tests**: `TST-UI-2810`
- **Tickets**: `ATT-10151`
- **System Requirement(s)**: Derived (SW cockpit UI design system, destructive action safety, localization & accessibility compliance refining `REQ-UI-381`, `REQ-UI-2807`, `REQ-UI-183`, `REQ-PRI-003`, `REQ-PRI-005`, `REQ-UI-411`, `REQ-TRK-062`, `REQ-TRK-064`, `REQ-TRK-098`, `REQ-UI-421`, `REQ-CON-043`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `TrackingTabConfigHeader.kt`, `TrackingTabsViewModel.kt`, `TrackingViewsDatabaseManager.java`, `TrackingTabsScreen.kt`, `SensorGridScreen.kt`, `ConfigureFilterDialog.kt`, `LocationCalibrationBadge.kt`, `AltitudeFormatter.kt`, `EditSensorFieldDialog.kt`, `RadarEdgeOverlay.kt`, `RadarTopDownVehicleMarker.kt`, `RadarStatusBadgePill.kt`, `SensorStatus.kt`, `PermissionRationaleSheet.kt`, `ControlTrackingButton.kt`, `ResearchButton.kt`, `SportTypeSelector.kt`, `SensorSourceDialog.kt`, `PedalPowerBalanceBar.kt`, `BikeBellButton.kt`, `LapButton.kt`, `RadarLightButton.kt`, `BatteryOptimizationWarningBanner.kt`, `SensorFieldView.kt`, `Color.kt`, `strings_cockpit.xml` (9 locales), `strings_filters.xml` (9 locales), `strings_radar.xml` (9 locales)
- **Localization Parity**: `Complete (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — cockpit_loading_tabs, delete_tab_dialog_title, delete_tab_dialog_message, cockpit_weight_unit_kg, cockpit_weight_unit_lbs, cockpit_ftp_baseline_format, filter_unit_sec, filter_unit_min, filter_unit_samples, radar_distance_meters_short)`
- **Rationale**: Code & Architecture Review `ATT-10091` (finding `G-08`) identified unconfirmed destructive tab deletion without a last-tab guard, hardcoded unlocalized strings/unit math/contentDescriptions across `ui/tracking/`, M3 component & bottom-sheet/inset/overflow violations (`ElevationProfileScope` binary `FilterChip`s, `EditSectionDividerDialog`, `PermissionRationaleSheet`, `SensorGridScreen` scroll insets, `NonRecordingStatusBanner`), raw `Color.White`/`Gray`/`LightGray`/`Black` and legacy `colorResource(R.color.lap_button_disabled_*)` literals, and sub-`48.dp` touch targets across 4 cockpit files.
- **Description**:
  1. *Destructive Tab-Delete Confirmation & Last-Tab Guard (`REQ-UI-2810.1`)*: `TrackingTabConfigHeader` SHALL disable the Delete Tab `IconButton` when `tabCount <= 1` and gate deletion behind a canonical `AlertDialog` (`containerColor = MaterialTheme.colorScheme.surface`, `tonalElevation = 0.dp`) with `AppDialogActions.DestructiveConfirmButton`.
  2. *Destructive Tab-Delete Confirmation & Last-Tab Guard (`REQ-UI-2810.2`)*: `TrackingTabsViewModel.onDeleteTab` and `TrackingViewsDatabaseManager.deleteTabView` SHALL refuse to delete the last remaining tab for an `ActivityType`.
  3. *Destructive Tab-Delete Confirmation & Last-Tab Guard (`REQ-UI-2810.3`)*: `deleteTabView` SHALL execute its lookup, last-tab count guard, cascading deletes, and `layoutNr` shift atomically inside a SQLite transaction (`beginTransaction()` / `setTransactionSuccessful()` / `endTransaction()`).
  4. *9-Language Localization, Canonical Formatters & Content Descriptions (`REQ-UI-2810.4`)*: All cited strings (`"Loading tabs..."`, `"Presets"`, filter units `"sec"`/`"min"`/`"samples"`, weight/FTP strings, radar `"${distanceMeters}m"`) SHALL be localized across all 9 locales with zero emojis.
  5. *9-Language Localization, Canonical Formatters & Content Descriptions (`REQ-UI-2810.5`)*: `SensorGridScreen` elevation lookahead chips (`500m..10km`) and `LocationCalibrationBadge` SHALL route through canonical `DistanceFormatter` / `AltitudeFormatter` (`LocalMetricFormatter`).
  6. *9-Language Localization, Canonical Formatters & Content Descriptions (`REQ-UI-2810.6`)*: `SensorStatus` SHALL use localized `navigation_drawer_open` and `type.fullNameId` contentDescriptions.
  7. *M3 Components, Bottom Sheets, Insets & `Rule 8.5` Overflow (`REQ-UI-2810.7`)*: `SensorGridScreen` SHALL replace binary `ElevationProfileScope` `FilterChip`s with `SingleChoiceSegmentedButtonRow(icon = {})`, migrate `EditSectionDividerDialog` to `AppModalBottomSheet` + `AppDialogActions.DestructiveConfirmButton`, add `navigationBarsPadding()` to scrollable sensor grids, and protect `NonRecordingStatusBanner` title/action overflow (`weight(1f, fill = false)` + `maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis`).
  8. *M3 Components, Bottom Sheets, Insets & `Rule 8.5` Overflow (`REQ-UI-2810.8`)*: `PermissionRationaleSheet` SHALL migrate to `AppModalBottomSheet` with `navigationBarsPadding()` and Rule 73 full-width stacked single-line action buttons.
  9. *Theme Color Centralization & `>= 48.dp` Touch Targets (`REQ-UI-2810.9`)*: Raw `Color.White`/`Gray`/`LightGray`/`Black` across the 7 cited files and legacy `colorResource(R.color.lap_button_disabled_*)` across `BikeBellButton`, `LapButton`, and `RadarLightButton` SHALL be replaced with centralized `TTColor` / `MaterialTheme.colorScheme` tokens.
  10. *Theme Color Centralization & `>= 48.dp` Touch Targets (`REQ-UI-2810.10`)*: Interactive touch targets in `BatteryOptimizationWarningBanner`, `SensorFieldView`, `RadarStatusBadgePill`, and `EditSensorFieldDialog` color swatches SHALL measure `>= 48.dp × 48.dp`.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a cockpit `ActivityType` with `tabCount == 1` vs `tabCount >= 2`, *When* tapping Delete Tab or invoking `deleteTabView`, *Then* deletion is disabled/blocked when `tabCount == 1`, and requires confirmation via `AppDialogActions.DestructiveConfirmButton` when `tabCount >= 2`.
  • *Given* any of the 9 supported locales and Metric/Imperial units, *When* rendering cited `ui/tracking/` composables, *Then* zero hardcoded English labels, inline `/ 0.3048` math, raw `SensorType.name`, or `null` drawer contentDescriptions remain and `TranslationParityTest` passes 100%.
  • *Given* Light, Dark, and AMOLED themes and `360.dp` `130%` German stress viewports, *When* rendering `EditSectionDividerDialog`, `PermissionRationaleSheet`, `NonRecordingStatusBanner`, `ElevationProfileScope` switcher, and the 4 remediated touch-target components, *Then* zero raw color literals or legacy disabled `colorResource` calls remain, zero overflow/wrapping occurs, and all cited touch targets measure `>= 48.dp × 48.dp`.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-381`, `REQ-UI-2807`, `REQ-UI-183`, `REQ-PRI-003`, `REQ-PRI-005`, `REQ-UI-411`, `REQ-TRK-062`, `REQ-TRK-064`, `REQ-TRK-098`, `REQ-UI-421`, and `REQ-CON-043`.
  2. *Preservation of Core Invariants*: `EditSensorFieldViewModel` canonical unit keys (`"sec"`, `"min"`, `"samples"`), `RadarTopDownVehicleMarker` compact distance labels, `GlobalDeleteContextMenuAuditTest` canonical destructive `AlertDialog` contract, `ThemeColorCentralizationAuditTest` 0-hex invariant, and file LoC ceilings remain strictly preserved.

---

## 2. Workouts, Equipment, Navigation Drawer & Settings Screens
*EditWorkoutScreen, workout lists/filters, equipment linking, drawer header compactness, and settings dialogs.*

### REQ-UI-496: Navigation Drawer Header Height Compactness & Vertical Clearance Guard [Verified]
- **Tests**: `TST-UI-496`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AppNavigationDrawer.kt` (`DrawerHeader`)
- **Rationale**: In `AppNavigationDrawer.kt`, visual audits (`audit_02_drawer.png`) revealed that the bottom-most navigation entry `Info & Unterstützung` (`drawer__info_support`) is vertically clipped on standard portrait mobile screens, forcing users to scroll the drawer to read the final support/privacy rows. Meanwhile, `DrawerHeader()` allocated an oversized `92.dp + statusBarHeight`, leaving a wide empty band of plain sky above the app branding. Reducing the net header height by 16dp (from `92.dp` to `76.dp`) trims the unneeded top sky while keeping the bottom landscape motif intact (ATT-5839). However, placing the branding row with `bottom = 6.dp` positioned the app icon and blue title directly on top of the dark forest treeline; elevating the branding row into the upper sky area (`bottom = 24.dp`) ensures optimal text contrast against the light sky while keeping the treeline and meadow clear below (ATT-6216).
- **Description**:
  1. *Compact Header Height Bounding (`REQ-UI-496.1`)*: In `AppNavigationDrawer.kt`, `DrawerHeader()` SHALL specify a total height of `76.dp + statusBarHeight` (reduced from `92.dp + statusBarHeight`).
  2. *Bottom Landscape Motif Preservation (`REQ-UI-496.2`)*: The background image `R.drawable.menu_header_background` SHALL remain anchored at `Alignment.BottomCenter` with `ContentScale.FillWidth`, preserving 100% of the meadow, trees, hills, and road landscape motif at the bottom edge while trimming only the empty blue sky at the top.
  3. *Branding Row Sky Placement & Rule 72 Icon Invariant (`REQ-UI-496.3`)*: The branding row containing the app launcher icon and title SHALL apply `padding(start = 16.dp, end = 16.dp, top = statusBarHeight, bottom = 24.dp)` with `verticalAlignment = Alignment.CenterVertically`, elevating the icon and title into the open sky area above the dark forest treeline.
  4. *Branding Row Sky Placement & Rule 72 Icon Invariant (`REQ-UI-496.4`)*: The Cervélo P3C launcher icon slot SHALL preserve its `46.dp` size and `1.81f` adaptive icon safe-zone scale factor per Rule 72 (`REQ-UI-445.4`), remaining single-line alongside the title without clipping.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-445.4` (*Navigation Drawer Header Recognition & 9-Locale Tier Naming*) and `REQ-UI-159` (*Navigation Drawer*).
2. *Historical Origin & Commit Trace*: Introduced in `ATT-1083` (legacy header), refined in `ATT-5371` / `ATT-5397` / `ATT-5496` (Cervélo P3C launcher branding), and adjusted in `ATT-5839` (commit `d22358e188150d59fccc929b78015a33d5a365de`) and `ATT-6216`.
3. *Root Reason for Existing Formulation*: `ATT-5839` specified `bottom = 6.dp` with naive vertical centering within the 76dp net height band, which unintentionally pushed the branding row down into the dark treeline at the bottom of the 4:3 background image.
4. *Preservation of Core Invariants*: `Alignment.BottomCenter` landscape anchoring, single-line branding layout, `46.dp` icon size, `1.81f` safe-zone scaling, `76.dp + statusBarHeight` overall height bounding (preserving *Info & Unterstützung* clearance), dynamic status bar handling, and 9-language localization parity MUST remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the Navigation Drawer on a standard portrait mobile screen,
• *When* the drawer is opened,
• *Then* `DrawerHeader` renders with net height `76.dp` below `statusBarHeight`, and all navigation groups down to and including `Info & Unterstützung` are fully visible without bottom vertical clipping.
• *Given* `DrawerHeader` with `R.drawable.menu_header_background`,
• *When* the header is drawn,
• *Then* `alignment = Alignment.BottomCenter` anchors the bottom landscape artwork (trees, hills, meadow) at the bottom edge, trimming only top sky.
• *Given* the Navigation Drawer opened in `AppNavigationDrawer`,
• *When* `DrawerHeader` renders the branding row,
• *Then* the launcher icon and title are positioned vertically in the open sky area above the dark forest treeline with `bottom = 24.dp` padding, providing clear text contrast against the light sky background.
• *Given* any supporter tier icon,
• *When* rendered in `DrawerHeader`,
• *Then* the launcher icon retains `46.dp` size and `1.81f` scaling without mid-row distortion.

**Invariants**: `Alignment.BottomCenter` preserved; `46.dp` / `1.81f` icon scaling preserved; edge-to-edge status bar padding preserved; *Info & Unterstützung* vertical clearance preserved; 100% test pass rate.

### REQ-UI-497: EditWorkoutScreen Hint Localization, Punctuation Normalization, Label Capitalization & Strava Row Layout Parity [Verified]
- **Tests**: `TST-UI-497`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EditWorkoutScreen.kt`, `strings.xml` (all 9 locales)
- **Rationale**: In `EditWorkoutScreen.kt`, visual audits (`audit_04_einheiten.png`) revealed untranslated lowercase placeholders (`description`, `goal`, `method` in `values-de`), a trailing colon on `R.string.Sport` clashing with borderless floating labels, uncapitalized `stravaUpload` ("hochladen zu Strava"), and a Strava row layout bug where the logo placed before the checkbox turns solid grey (`■`) when disabled due to `tint = Color.Gray` and shifts the checkbox out of vertical alignment with sibling options (`Commute`, `Race`).
- **Description**:
  1. *Workout Hint Localization & Capitalization (`REQ-UI-497.1`)*: In `res/values-de/strings.xml`, `hint_workout_description`, `hint_workout_goal`, and `hint_workout_method` SHALL be localized to `Beschreibung`, `Ziel`, and `Methode`.
  2. *Workout Hint Localization & Capitalization (`REQ-UI-497.2`)*: Across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT), initial letters of workout hint strings SHALL be capitalized to match Title/Sentence Case conventions.
  3. *Sport Punctuation Normalization & Strava Upload Label Capitalization (`REQ-UI-497.3`)*: `R.string.Sport` SHALL NOT contain trailing colons across any of the 9 locales (e.g. `Sport`, `Deporte`, `スポーツ`, `Desporto`), providing clean container labels in `EditWorkoutScreen`, `ManualClusterScreen`, and `WorkoutClusterHeatmapScreen`.
  4. *Sport Punctuation Normalization & Strava Upload Label Capitalization (`REQ-UI-497.4`)*: `R.string.stravaUpload` SHALL be capitalized across all 9 locales (e.g. German: `Zu Strava hochladen`, English: `Upload to Strava`).
  5. *Strava Row Layout Ordering & Disabled Alpha (`REQ-UI-497.5`)*: In `EditWorkoutScreen.kt`, the Strava row SHALL place `Checkbox` first (left-aligned with `commute` and `race`), followed by Strava logo `Icon` (`size = 18.dp`, `tint = Color.Unspecified`, `Modifier.alpha(if (stravaMappingAvailable) 1f else 0.38f)`), `Spacer(width = 8.dp)`, and label `Text`.
  6. *Strava Row Layout Ordering & Disabled Alpha (`REQ-UI-497.6`)*: When Strava mapping is unavailable (`!stravaMappingAvailable`), the logo SHALL be dimmed via alpha without masking raster pixels into a solid square (`■`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-LOC-001` (*9-Language Localization Parity*), `REQ-UI-122` (*Translation Coverage*), and `REQ-UI-239` (*Workout Metadata & Checkbox Presentation*).
2. *Historical Origin & Commit Trace*: Introduced in `ATT-2005` (workout metadata fields) and updated in `ATT-4801` (Strava upload integration).
3. *Root Reason for Existing Formulation*: Placeholder strings were left untranslated during rapid prototyping; trailing colon on `Sport:` was inherited from legacy pre-Compose layouts; `tint = Color.Gray` was applied generically without accounting for multi-color raster drawables.
4. *Preservation of Core Invariants*: Strava upload state binding (`uploadToStrava`), enablement guard (`stravaMappingAvailable`), and dropdown functionality across all screens consuming `R.string.Sport` MUST remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the Edit Workout screen in German locale (`de`),
• *When* the workout metadata fields render,
• *Then* hint labels display `Beschreibung`, `Ziel`, and `Methode` with proper capitalization.
• *Given* `R.string.Sport` and `R.string.stravaUpload` in any of the 9 locales,
• *When* rendered,
• *Then* `Sport` contains no trailing colon and `stravaUpload` begins with a capital letter.
• *Given* the Strava upload option in `EditWorkoutScreen`,
• *When* rendered,
• *Then* `Checkbox` is the first element in the row (aligned with `Commute` and `Race`), followed by the Strava icon.
• *Given* Strava mapping is unavailable (`!stravaMappingAvailable`),
• *When* the Strava row renders,
• *Then* the logo is dimmed via `0.38f` alpha with the white chevron visible, and zero solid grey squares (`■`) appear.

**Invariants**: Strava upload enablement strictly tied to `stravaMappingAvailable`; 9-language localization parity preserved; 100% test pass rate.

### REQ-UI-498: WorkoutDetailTabbedContent Header Click Decoupling & MapDetailLayout Sheet Chrome Suppression [Verified]
- **Tests**: `TST-UI-498`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutDetailTabbedContent.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`
- **Rationale**: In `WorkoutDetailTabbedContent.kt`, clicking anywhere on the header card surface inadvertently triggered the Edit Workout dialog (`Trainingseinheit überarbeiten`), creating accidental triggers when inspecting details or switching tabs. In addition, `MapDetailLayout` conflated `!useStatusBarsPadding` with bottom-sheet presentation, rendering an orphan bottom-sheet drag handle pill (`—`) and rounded top corners in full-screen tabbed layouts (`audit_05_under_edit.png`):
- **Description**:
  1. *WorkoutDetailTabbedContent Header Click Decoupling (`REQ-UI-498.1`)*: In `WorkoutDetailTabbedContent.kt`, `WorkoutHeader` SHALL receive `onClicked = null`, disabling whole-card click navigation and reserving edit actions strictly to the dedicated Edit pencil icon button (`onEditWorkout`).
  2. *MapDetailLayout Bottom-Sheet Chrome Decoupling (`REQ-UI-498.2`)*: `MapDetailLayout` SHALL accept `isBottomSheet: Boolean = !useStatusBarsPadding`.
  3. *MapDetailLayout Bottom-Sheet Chrome Decoupling (`REQ-UI-498.3`)*: The drag handle pill (`MinimumDragHandle()`) and rounded top sheet shape (`BottomSheetDesign.SheetShape`) SHALL be rendered strictly when `isBottomSheet == true`.
  4. *MapDetailLayout Bottom-Sheet Chrome Decoupling (`REQ-UI-498.4`)*: When `isBottomSheet == false`, the drag handle SHALL be suppressed.
  5. *MapDetailLayout Bottom-Sheet Chrome Decoupling (`REQ-UI-498.5`)*: The surface container SHALL use flat top corners (`RectangleShape`).
  6. *Full-Screen Tabbed Content Chrome Suppression (`REQ-UI-498.6`)*: In `WorkoutDetailTabbedContent.kt` (overview, map/charts, and full tabs) and `TrackOnMapScreen.kt`, `MapDetailLayout` invocations SHALL explicitly pass `isBottomSheet = false`, ensuring no drag handle pill or rounded sheet corners appear beneath tab bars.
  7. *Preservation of System Invariants (`REQ-UI-498.7`)*: Modal bottom-sheet callers (`MapScreenWithTrack.kt:763`, `LiveSegmentSheet.kt:49`) SHALL preserve visible drag handles and `BottomSheetDesign.SheetShape` per Rule 74 (`isBottomSheet = true`).
  8. *Preservation of System Invariants (`REQ-UI-498.8`)*: `ATT-5851` floating controls status bar offset (`floatingControlsTopOffsetPx`) calculation SHALL remain strictly tied to `useStatusBarsPadding` and unaffected by `isBottomSheet`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-408` (*Multi-Tab Workout Details*), `REQ-UI-148` & `Rule 74` (*Bottom Sheet Drag Handle Contract*), and `REQ-UI-491` (*MapDetailLayout Status Bar Inset Clearance*). Targets `WorkoutDetailTabbedContent.kt`, `MapDetailLayout.kt`, and `TrackOnMapScreen.kt`.
2. *Historical Origin & Commit Trace*: `WorkoutHeader` click binding inherited from `WorkoutSummariesWithMapCard` in `ATT-4081`; `MapDetailLayout` drag handle and sheet shape heuristic (`!useStatusBarsPadding`) introduced in `ATT-5485` and refined in `ATT-5851`.
3. *Root Reason for Existing Formulation*: `WorkoutHeader` originally supported whole-card click for list drill-down; `MapDetailLayout` assumed any layout not needing status bar padding was a modal/peek bottom sheet.
4. *Preservation of Core Invariants*: Dedicated edit pencil icon continues opening `EditWorkoutScreen`; modal bottom sheets in `MapScreenWithTrack` retain Rule 74 drag handles; `ATT-5851` floating controls clearance is 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete viewing Workout Details in `WorkoutDetailTabbedContent`,
• *When* tapping anywhere on the `WorkoutHeader` card surface,
• *Then* no Edit Workout dialog opens.
• *Given* an athlete viewing Workout Details,
• *When* tapping the dedicated Edit pencil icon button on `WorkoutHeader`,
• *Then* `EditWorkoutScreen` opens as expected.
• *Given* full-screen tabbed layouts in `WorkoutDetailTabbedContent` or `TrackOnMapScreen`,
• *When* rendered,
• *Then* no drag handle pill (`—`) appears below the tab bar, and the sheet surface uses flat top corners.
• *Given* modal bottom sheets in `MapScreenWithTrack`,
• *When* rendered,
• *Then* the Rule 74 drag handle pill is visible and top corners are rounded per `BottomSheetDesign.SheetShape`.

**Invariants**: Dedicated edit pencil button functional; Rule 74 bottom sheet drag handles preserved; ATT-5851 floating controls clearance intact; 100% test pass rate.

### REQ-UI-499: WorkoutSummary & WorkoutSectionType: Reorderable WorkoutDetails & Photos-First Card Ordering [Verified]
- **Tests**: `TST-UI-499`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSectionType.kt`, `WorkoutDetailTabConfig.kt`, `MyPreferenceManager.kt`, `WorkoutSummary.kt`, `WorkoutMasksAndCardsSection.kt`, `TrackOnMapScreen.kt`
- **Rationale**: In the Workout Summary list card (`WorkoutSummary.kt`), `WorkoutDetails` (*Zeit aktiv / Distanz / Höhenmeter*) was previously hardcoded above the dynamic section loop alongside `WorkoutHeader`. This prevented athletes from placing Photos (`PHOTOS`) or other sections directly below `WorkoutHeader` and above `WorkoutDetails`. The system SHALL unify `WorkoutSectionType` with `WorkoutDetailSectionType`, making `WorkoutDetails` an independent, reorderable section in `WorkoutSectionType` while keeping `WorkoutHeader` as the sole permanent top identity anchor (ATT-6213):
- **Description**:
  1. *Section Domain Model Unification (`REQ-UI-499.1`)*: `WorkoutSectionType` SHALL define enum constant `DETAILS(R.string.workout_detail_section_details)`.
  2. *Section Domain Model Unification (`REQ-UI-499.2`)*: In `WorkoutDetailTabConfig.kt`, `WorkoutDetailSectionType.toWorkoutSectionTypeOrNull()` SHALL map `WorkoutDetailSectionType.DETAILS` to `WorkoutSectionType.DETAILS`.
  3. *Section Domain Model Unification (`REQ-UI-499.3`)*: `WorkoutSectionType.toWorkoutDetailSectionType()` SHALL map `WorkoutSectionType.DETAILS` to `WorkoutDetailSectionType.DETAILS`.
  4. *Section Domain Model Unification (`REQ-UI-499.4`)*: `WorkoutSectionType.DEFAULT_ORDER` SHALL contain 12 elements with `DETAILS` at index 0: `[DETAILS, DESCRIPTION, EXTREMA, PHOTOS, MAP, ELEVATION, CHARTS, ZONES, GRADE_DISTRIBUTION, LAPS, EXPORT_STATUS, STRAVA]`. In `WorkoutSectionType.fromSerializedString(serialized: String?)`, if the deserialized list does not contain `DETAILS`, legacy preference migration inserts `DETAILS` deterministically.
  5. *Backwards-Compatible Preference Migration (`REQ-UI-499.5`)*: When the deserialized list omits `DETAILS`, if the first element is `PHOTOS` (`parsed.firstOrNull() == WorkoutSectionType.PHOTOS`), `DETAILS` SHALL be inserted at index 1 (preserving `PHOTOS` above `DETAILS`).
  6. *Backwards-Compatible Preference Migration (`REQ-UI-499.6`)*: Otherwise, `DETAILS` SHALL be inserted at index 0 (preserving the classic layout where details precede all secondary sections).
  7. *Visibility Preference Persistence (`REQ-UI-499.7`)*: `WorkoutCardSectionPreferences` SHALL include `val showDetails: Boolean = true`.
  8. *Visibility Preference Persistence (`REQ-UI-499.8`)*: `MyPreferenceManager` SHALL persist `WORKOUT_CARD_SHOW_DETAILS` to DataStore (defaulting to `true`).
  9. *Dynamic Section Loop & Divider Execution (`REQ-UI-499.9`)*: In `WorkoutSummary.kt`, `WorkoutHeader` SHALL remain permanently anchored at the top of the card.
  10. *Dynamic Section Loop & Divider Execution (`REQ-UI-499.10`)*: The hardcoded `WorkoutDetails(...)` invocation above `workoutSectionsOrder.forEach` SHALL be removed.
  11. *Dynamic Section Loop & Divider Execution (`REQ-UI-499.11`)*: `WorkoutDetails(...)` SHALL be rendered dynamically within `workoutSectionsOrder.forEach` under branch `WorkoutSectionType.DETAILS`, gated by `preferences.showDetails`.
  12. *Dynamic Section Loop & Divider Execution (`REQ-UI-499.12`)*: Exactly one `HorizontalDivider` SHALL separate `WorkoutHeader` from the first visible section.
  13. *Dynamic Section Loop & Divider Execution (`REQ-UI-499.13`)*: Sections rendering first SHALL NOT produce duplicate consecutive dividers.
  14. *Settings Matrix Feature Row & Modularity (`REQ-UI-499.14`)*: `WorkoutMasksAndCardsSection.kt` SHALL map `WorkoutSectionType.DETAILS` to `MatrixFeatureRow` with localized title `R.string.workout_detail_section_details` and checkbox bound to `showDetails`.
  15. *Settings Matrix Feature Row & Modularity (`REQ-UI-499.15`)*: `WorkoutMasksAndCardsSection.kt` SHALL keep its section matrix and details toggle decomposed into focused modular composables (`REQ-UI-262`).
  16. *Exhaustive Caller Handling (`REQ-UI-499.16`)*: In `TrackOnMapScreen.kt`, `WorkoutSectionType.DETAILS` SHALL be handled in `preMapSections` and `postMapSections` `when` blocks to ensure exhaustive enum coverage without runtime exception.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-UI-255` (*Customizable Section Reordering for Workout Summaries and Details*) and `REQ-UI-210` (*Workout Card Section Visibility Matrix*). Targets `WorkoutSectionType.kt`, `WorkoutDetailTabConfig.kt`, `MyPreferenceManager.kt`, `WorkoutSummary.kt`, `WorkoutMasksAndCardsSection.kt`, and `TrackOnMapScreen.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-40.11 (`ATT-1714`, commit `56375eeb7c13`) established `WorkoutHeader` and `WorkoutDetails` as mandatory non-configurable anchors; `ATT-2176` added dynamic reordering for secondary sections but kept `WorkoutDetails` pinned above the loop; `ATT-5474` added `PHOTOS` to `WorkoutSectionType`.
3. *Root Reason for Existing Formulation*: Core summary metrics (`WorkoutDetails`) were originally viewed as inseparable from workout identity and required to be immediately visible at the top of every card.
4. *Preservation of Core Invariants*: `WorkoutHeader` remains permanently and non-configurably anchored at the top of every summary card. `showDetails` defaults to `true` and `DETAILS` defaults to index 0, ensuring 100% visual layout preservation for existing installs while unlocking user reordering (e.g. photos above details).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with attached photos and `workoutSectionsOrder` where `PHOTOS` precedes `DETAILS`,
• *When* `WorkoutSummary` renders the workout card,
• *Then* `WorkoutHeader` appears at the top, followed immediately by `WorkoutPhotoStrip` (`PHOTOS`), and `WorkoutDetails` renders below the photos.
• *Given* the Workout Card configuration in `WorkoutMasksAndCardsSection`,
• *When* the user inspects the reorderable section list,
• *Then* `DETAILS` (`R.string.workout_detail_section_details`) appears with a visibility checkbox (`showDetails`) and drag handle, allowing drag-and-drop reordering.
• *Given* a legacy serialized order string without `DETAILS` where `PHOTOS` was placed at index 0,
• *When* `WorkoutSectionType.fromSerializedString` deserializes the string,
• *Then* `DETAILS` is inserted at index 1, preserving `PHOTOS` at index 0 above `DETAILS`.
• *Given* a legacy serialized order string without `DETAILS` where `DESCRIPTION` or other sections were at index 0,
• *When* `WorkoutSectionType.fromSerializedString` deserializes the string,
• *Then* `DETAILS` is inserted at index 0, maintaining the details-first layout.

**Invariants**: `WorkoutHeader` permanently anchored at top; backward-compatible preference migration; `WorkoutMasksAndCardsSection.kt` < 400 lines; 100% 9-language localization parity; 100% clean-room test suite pass rate.

### REQ-UI-500: MapDetailLayout Unified Top-End Floating Actions Stacking & Adaptive Layers Button Placement [Verified]
- **Tests**: `TST-UI-500`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapDetailLayout.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `RouteOnMapScreen.kt`
- **Rationale**: In `MapDetailLayout.kt`, the floating Share FAB was previously placed as an independent `Surface` at `Alignment.TopEnd` with `padding(16.dp)`, while callers with secondary actions (`TrackOnMapScreen.kt` and `RouteOnMapScreen.kt`) independently positioned their Layers buttons via hardcoded `padding(top = 76.dp, end = 16.dp)` inside `overlay`. When ATT-5809 suppressed the floating Share button for workouts (`showFloatingShareButton = workoutData == null`), a 60dp empty gap was left above the Layers button on `TrackOnMapScreen.kt`. The system SHALL unify top-end floating action stacking in `MapDetailLayout`, enabling the Layers button to adaptively dock at `top = 16.dp` when the Share button is absent, and naturally stack at `top = 76.dp` when the Share button is present, without hardcoded offsets in caller screens (ATT-6214):
- **Description**:
  1. *MapDetailLayout Unified Top-End Actions Slot (`REQ-UI-500.1`)*: `MapDetailLayout` SHALL accept a parameter `topEndActions: @Composable (ColumnScope.() -> Unit)? = null`.
  2. *MapDetailLayout Unified Top-End Actions Slot (`REQ-UI-500.2`)*: Inside the floating controls `Box(Modifier.fillMaxSize().padding(top = controlsTopOffsetDp))`, all top-end actions SHALL be rendered within a single `Column`: ```kotlin Column( modifier = Modifier .align(Alignment.TopEnd) .padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.End ) { if (showFloatingShareButton) { // Share button Surface (44.dp) } topEndActions?.invoke(this) } ```.
  3. *WorkoutDetailTabbedContent Top-End Actions Forwarding (`REQ-UI-500.3`)*: `WorkoutDetailTabbedContent` SHALL accept parameter `mapTopEndActions: @Composable (ColumnScope.() -> Unit)? = null` (defaulting to `null`) and forward it directly to `MapDetailLayout.topEndActions` across both single-pane and split-pane configurations.
  4. *TrackOnMapScreen Adaptive Layers Placement (`REQ-UI-500.4`)*: In `TrackOnMapScreen.kt` (single-pane and split-pane layouts), the technical tracks Layers button SHALL be migrated from `mapOverlay` to `mapTopEndActions` without caller-side `align(Alignment.TopEnd)` or hardcoded `padding(top = 76.dp, end = 16.dp)`.
  5. *TrackOnMapScreen Adaptive Layers Placement (`REQ-UI-500.5`)*: When viewing a workout map (`showFloatingShareButton == false`), the Layers button SHALL dock at `top = 16.dp` (plus `controlsTopOffsetDp` status bar inset).
  6. *RouteOnMapScreen Top-End Action Migration (`REQ-UI-500.6`)*: In `RouteOnMapScreen.kt`, the route overlay Layers button SHALL be passed via `topEndActions` to `MapDetailLayout` without hardcoded `padding(top = 76.dp, end = 16.dp)`.
  7. *RouteOnMapScreen Top-End Action Migration (`REQ-UI-500.7`)*: When the route Share button is visible (`showFloatingShareButton == true`), the Layers button SHALL automatically stack 16dp below the 44dp Share button, maintaining `top = 76.dp` layout parity with zero hardcoding.
  8. *Preservation of System Invariants (`REQ-UI-500.8`)*: REQ-UI-491 status bar inset clearance (`controlsTopOffsetDp`) SHALL govern the top offset of both the Share button and all `topEndActions`.
  9. *Preservation of System Invariants (`REQ-UI-500.9`)*: 44dp touch target sizing, `CircleShape`, 6dp shadow elevation, `TTAlpha.Overlay` surface styling, and dropdown menu functionality MUST remain strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-308` (Clause 2, *Route Map Layers Menu UI & Ergonomic Parity*) and complements `REQ-UI-491` (*Status Bar Clearance for Floating Map Controls*). Targets `MapDetailLayout.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, and `RouteOnMapScreen.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-2763` (`REQ-UI-308`, hardcoded `76.dp` in `RouteOnMapScreen`), `ATT-5809` (suppressed floating Share FAB for workouts), and `ATT-5851` (`REQ-UI-491`, `controlsTopOffsetDp`).
3. *Root Reason for Existing Formulation*: `top = 76.dp` was originally hardcoded in individual caller screens as a static offset (`16.dp top + 44.dp share + 16.dp space = 76.dp`) before `showFloatingShareButton` became dynamic in ATT-5809.
4. *Preservation of Core Invariants*: Status bar inset clearance (`controlsTopOffsetDp`), 44dp button sizes, layer dropdown toggle logic, permanent route polyline anchoring, and 100% test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `TrackOnMapScreen` displaying a workout track where `showFloatingShareButton == false`,
• *When* the map canvas is rendered,
• *Then* the technical tracks Layers button docks at `top = 16.dp` (plus `controlsTopOffsetDp`), leaving zero empty gap above it.
• *Given* `RouteOnMapScreen` displaying a route where `showFloatingShareButton == true`,
• *When* the map canvas is rendered,
• *Then* the Share button renders at `top = 16.dp` and the route Layers button stacks directly below it at `top = 76.dp` via `Arrangement.spacedBy(16.dp)`.
• *Given* `MapDetailLayout` with both Share button and `topEndActions`,
• *When* system status bars are present,
• *Then* both Share and `topEndActions` are padded by `controlsTopOffsetDp`, preserving REQ-UI-491 status bar clearance.

**Invariants**: `controlsTopOffsetDp` status bar clearance; 44dp button touch targets; `CircleShape` with `TTAlpha.Overlay`; dropdown menus interactive; 100% test pass rate.

### REQ-UI-501: SupporterScreen & SupporterComponents: Tier Hierarchy & Lower Tier De-Emphasis [Verified]
- **Tests**: `TST-UI-501`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/supporter/SupporterComponents.kt`, `SupporterScreen.kt`, `SupporterTier.kt`, `res/values*/strings_monetization.xml`, `SupporterPlanCardHierarchyTest.kt`
- **Rationale**: In `SupporterScreen.kt` and `SupporterComponents.kt` (`SupporterPlanCard`), lower tiers (Bronze) currently render a filled primary `Button` ("Fördern") when a higher tier (Silver/Gold/Diamond) is active, causing visual competition. Furthermore, the "Empfehlung" badge on Silver is rendered unconditionally, cluttering the view for existing Silver/Gold/Diamond athletes.
- **Description**:
  1. *Effective Tier Parameter & Visual Plan Hierarchy (`REQ-UI-501.1`)*: `SupporterPlanCard` in `SupporterComponents.kt` SHALL accept `effectiveTier: SupporterTier` (passed from `SupporterScreen.kt`).
  2. *Effective Tier Parameter & Visual Plan Hierarchy (`REQ-UI-501.2`)*: Based on `plan.tier.rank` vs `effectiveTier.rank`, cards SHALL render in one of three mutually exclusive visual states: a. *Lower Tier / Downgrade* (`effectiveTier.isPro && effectiveTier != SupporterTier.PIONEER && plan.tier.rank < effectiveTier.rank`): standard `surface` container, thin `0.5.dp` `outlineVariant` border, slightly muted typography, suppressed recommendation badge, and subtle `OutlinedButton` labeled "Wechseln" / "Switch" (`R.string.supporter_plan_button_switch`). b. *Current Active Tier* (`plan.tier == effectiveTier`): highlighted `1.5.dp` `primary` border, subtle container tint (`MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f)`), suppressed recommendation badge, and disabled `OutlinedButton` labeled "Aktiv" / "Active" (`R.string.supporter_plan_button_active`). c. *Higher Tier / Upgrade* (or `effectiveTier in (FREE, PIONEER)`): filled primary `Button` labeled "Fördern" / "Support" (`R.string.supporter_plan_button_support`).
  3. *Conditional Recommendation Badge Suppression (`REQ-UI-501.3`)*: The "Empfehlung" badge (`R.string.supporter_recommended_badge`) and recommendation container highlight on `silver-yearly` (`plan.isRecommended == true`) SHALL be rendered strictly when `effectiveTier.rank < SupporterTier.SILVER.rank` (Free, Pioneer, Bronze).
  4. *Conditional Recommendation Badge Suppression (`REQ-UI-501.4`)*: For athletes with `effectiveTier.rank >= SupporterTier.SILVER.rank` (Silver, Gold, Diamond), the badge and recommendation highlight SHALL be suppressed.
  5. *Domain-Partitioned 9-Language Localization Parity (`REQ-UI-501.5`)*: `supporter_plan_button_switch` SHALL be partitioned into domain resource `strings_monetization.xml` across all 9 supported locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with 100% translation parity.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-086` / `REQ-UI-445.4` (`SupporterPlanCard` presentation). Targets `SupporterComponents.kt`, `SupporterScreen.kt`, and `strings_monetization.xml`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-5371` (`REQ-SET-086.4`), `ATT-5496` (`REQ-UI-445.4`, 44dp tier emblems).
3. *Root Reason for Existing Formulation*: Recommendation highlights were created to guide prospective subscribers. Suppressing them once Silver is attained preserves conversion intent while eliminating noise. Downgrades remain possible via subtle "Wechseln" without competing with upgrades.
4. *Preservation of Core Invariants*: Full-color 44dp emblems remain visible on all cards; existing purchase action handlers and Google Play subscription linking remain unaffected; 100% test pass rate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active Silver supporter (`effectiveTier == SupporterTier.SILVER`),
• *When* opening `SupporterScreen`,
• *Then* Bronze cards render subtle `OutlinedButton` ("Wechseln") with surface container, Silver renders disabled `OutlinedButton` ("Aktiv") without "Empfehlung" badge, and Gold/Diamond render primary `Button` ("Fördern").
• *Given* an active Gold or Diamond supporter,
• *When* opening `SupporterScreen`,
• *Then* Silver renders subtle `OutlinedButton` ("Wechseln") without "Empfehlung" badge or primary highlight.
• *Given* a Free or Pioneer athlete,
• *When* opening `SupporterScreen`,
• *Then* Silver renders the "Empfehlung" badge and container highlight, and all non-current plans render primary `Button` ("Fördern").

**Invariants**: Full-color 44dp tier emblems (`REQ-UI-445.4`); single-line buttons without text wrapping (`Rule 38`); 9-locale translation parity; 100% test pass rate.

### REQ-UI-502: SupporterScreen: Neutral Pioneer Early Adopter Recognition Copy [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-502`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `res/values*/strings.xml`, `SupporterComponents.kt`, `SupporterCopyContractTest.kt`
- **Rationale**: In `SupporterComponents.kt` (`PioneerStatusBanner`), `R.string.pioneer_thank_you_body` specifically referenced "the early ANT+ days" across all 9 locales. Early adopters who used Bluetooth LE, GPS, or internal phone sensors before V5.0.0 were alienated by ANT+-specific phrasing. The copy SHALL express neutral, appreciative gratitude for tracking workouts with an earlier version of the app.
- **Description**:
  1. *Neutral Pioneer Gratitude Copy (`REQ-UI-502.1`)*: `pioneer_thank_you_body` SHALL express appreciation for recording workouts with an earlier version of `aTrainingTracker` and state that unlimited sensors and all future features are permanently unlocked for the athlete.
  2. *Neutral Pioneer Gratitude Copy (`REQ-UI-502.2`)*: The copy SHALL contain zero references to "ANT+" across all 9 supported locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  3. *Prohibition of Decorative Inline Emojis (`REQ-UI-502.3`)*: Pursuant to `ATT-5400`, `pioneer_thank_you_body` SHALL NOT contain decorative inline Unicode emojis.
  4. *9-Language Localization Parity (`REQ-UI-502.4`)*: The updated string SHALL maintain 100% localization parity across all 9 supported application locales without format specifiers (`%s`, `%d`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-085.3` / `REQ-UI-445.3` (`PioneerStatusBanner` copy). Targets `res/values*/strings.xml` and `SupporterComponents.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-5371` (commit `31da409a`), which extracted `pioneer_thank_you_body` and added dynamic since-year formatting.
3. *Root Reason for Existing Formulation*: Early copy colloquially assumed early adopters used ANT+ because of the app's historical origin. However, many athletes tracked with BLE/GPS in early versions.
4. *Preservation of Core Invariants*: Lifetime Pro privileges (`isProActive() == true`), unlimited sensor pairing, dynamic `pioneerSinceYear` badge, 36dp vector emblem, and 9-locale parity remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete with Pioneer status opening `SupporterScreen`,
• *When* `PioneerStatusBanner` is displayed,
• *Then* `pioneer_thank_you_body` expresses appreciation for recording workouts with an earlier version of `aTrainingTracker` and contains zero references to "ANT+" and zero decorative emojis across all 9 supported locales.
• *Given* the localization parity test suite (`TST-LOC-001` / `TST-UI-502.2`),
• *When* executed,
• *Then* all 9 locales pass with 100% translation parity and zero format specifier errors.

**Invariants**: Lifetime Pro privileges (`isProActive() == true`); dynamic since-year badge formatting; 36dp tier emblem; zero format specifier mismatches; 100% test pass rate.

### REQ-UI-503: DisplaySettingsDialog: Descriptive Subtitles and Capitalized Titles for Top Display Toggles [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-503`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DisplaySettingsDialog.kt`, `res/values*/strings.xml`, `DisplaySettingsTest.kt`
- **Rationale**: In `DisplaySettingsDialog.kt`, the top three display option toggles (`forcePortrait`, `keepScreenOn`, and `noUnlocking`) historically lacked explanatory subtitle descriptions, while legacy title strings started with lowercase letters in multiple locales. The system SHALL display clear, localized subtitle descriptions for all four top display toggles and ensure consistent title capitalization across all 9 supported locales.
- **Description**:
  1. *Descriptive Subtitle Wiring (`REQ-UI-503.1`)*: `DisplaySettingsDialog.kt` SHALL supply descriptive subtitles to the top three `DisplayOptionToggle` instances via `forcePortraitSummary`, `prefsKeepScreenOnSummary`, and `prefsNoUnlockingSummary`.
  2. *Descriptive Subtitle Wiring (`REQ-UI-503.2`)*: Subtitles SHALL explain vertical portrait orientation lock, active tracking wake-lock retention, and lock-screen overlay access.
  3. *Consistent Title Capitalization (`REQ-UI-503.3`)*: `prefsKeepScreenOnTitle` and `prefsNoUnlockingTitle` SHALL begin with a capital letter across all supported locales (e.g., EN: *"Keep screen on"*, *"Keep screen unlocked"*).
  4. *9-Language Localization Parity (`REQ-UI-503.4`)*: All 3 summary strings SHALL be defined across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with 100% parity, zero format specifiers, and zero decorative emojis (`ATT-5400`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-149.1` (`DisplaySettingsDialog` presentation). Targets `DisplaySettingsDialog.kt` and `res/values*/strings.xml`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-1016` (commit `3aa0845a`) and `ATT-3549` (commit `f9d7842e`).
3. *Root Reason for Existing Formulation*: Direct initial port of legacy XML preference entries where summaries were omitted and titles had lowercase casing in older Android versions.
4. *Preservation of Core Invariants*: Preference keys (`DEFAULT_DISPLAY_OPTIONS`), SharedPreferences storage, boolean getters in `TrainingApplication`, and Material 3 `DisplayOptionToggle` structure remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the athlete opens `DisplaySettingsDialog`,
• *When* inspecting the top four display option switches,
• *Then* all four toggles (`forcePortrait`, `keepScreenOn`, `noUnlocking`, `volumeKeysSwitchCockpitTabs`) render a capitalized title and a helpful, localized subtitle description.
• *Given* the localization parity test suite (`TST-LOC-001` / `TST-UI-503.2`),
• *When* executed,
• *Then* all 9 locales pass with 100% parity and zero format specifier errors.

**Invariants**: SharedPreferences key string set `DEFAULT_DISPLAY_OPTIONS`; `TrainingApplication` display getters; Material 3 typography and token hierarchy; zero format specifiers; 100% test pass rate.

### REQ-UI-504: SupporterPlanCard: Compact Action Button Content Padding & Title Row Overflow Protection [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-504`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/supporter/SupporterComponents.kt`, `SupporterPlanCardHierarchyTest.kt`
- **Rationale**: In `SupporterComponents.kt` (`SupporterPlanCard`), `OutlinedButton` and `Button` inherit default Material 3 horizontal padding (`24.dp`), causing `"Wechseln"` (~108dp) to consume excessive horizontal space. On compact viewports, the German compound title *"Bronze-Unterstützer"* wraps before its trailing letter (*"Bronze-Unterstütze"* / *"r"*), producing an awkward single-letter orphan line. The system SHALL apply compact horizontal button padding (`16.dp`) and enforce single-line title truncation with ellipsis.
- **Description**:
  1. *Compact Action Button Padding (`REQ-UI-504.1`)*:
     - In `SupporterComponents.kt` (`SupporterPlanCard`), all action button composables (`OutlinedButton` for `CURRENT_TIER` and `LOWER_TIER`, `Button` for `UPGRADE_TIER`) SHALL declare explicit `contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)` instead of inheriting default Material 3 padding (`24.dp`), reclaiming 16dp of horizontal width for the card title row.
  2. *Single-Line Title Row & Overflow Ellipsis Safeguard (`REQ-UI-504.2`)*:
     - In `SupporterComponents.kt` (`SupporterPlanCard`), the plan tier title `Text` composable SHALL enforce `maxLines = 1` and `overflow = TextOverflow.Ellipsis`, preventing awkward single-letter orphan line wrapping on compound tier names across compact viewports.
  3. *Preservation of Visual Hierarchy & Accessibility (`REQ-UI-504.3`)*:
     - Single-line button text without wrapping (`Rule 38`), 44dp tier emblems (`REQ-UI-445.4`), tier hierarchy state resolution (`REQ-UI-501`), click targets, and 9-language localization parity SHALL remain 100% preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-501.1` (`SupporterPlanCard` presentation). Targets `SupporterComponents.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-6286` (commit `7d72425c`), which introduced `PlanCardHierarchyState.LOWER_TIER` with `"Wechseln"` `OutlinedButton`.
3. *Root Reason for Existing Formulation*: Default M3 button padding was retained during initial hierarchy implementation without verifying compound German string width budgets.
4. *Preservation of Core Invariants*: Full-color 44dp emblems, hierarchy states, click handlers, and 100% unit test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `SupporterPlanCard` rendered in German for Bronze with an active Silver subscription,
• *When* inspecting the card title and `"Wechseln"` button,
• *Then* the button uses `16.dp` horizontal padding and the title *"Bronze-Unterstützer"* renders without single-letter line wrapping.
• *Given* `SupporterPlanCard` across all hierarchy states (`CURRENT_TIER`, `LOWER_TIER`, `UPGRADE_TIER`),
• *When* rendered on compact displays,
• *Then* all action buttons maintain `PaddingValues(horizontal = 16.dp, vertical = 8.dp)` and card titles truncate with `TextOverflow.Ellipsis` if horizontal space is exhausted.

**Invariants**: 44dp emblem size; single-line button text (`Rule 38`); visual hierarchy states (`REQ-UI-501`); 100% unit test pass rate.

### REQ-UI-506: Decoupled Compose UI State Models (WorkoutLaps, WorkoutSummaryCard, WorkoutExtrema) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-506`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/components/workoutlaps/WorkoutLaps.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/components/workoutlaps/LapRowUiState.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutSummaryCompact.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutCardUiState.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/components/workoutextrema/WorkoutExtrema.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/components/workoutextrema/ExtremaUiState.kt`
- **Rationale**: Several core Jetpack Compose composables (`WorkoutLaps.kt`, `WorkoutSummaryCompact.kt`, `WorkoutExtrema.kt`) directly invoke metric formatters and perform math/aggregations inside rendering loops during composition. To eliminate redundant formatting on recomposition, enable pure JVM unit testing without Robolectric harnesses, and simplify `@Preview` authoring, the system SHALL decouple these composables via dedicated, immutable UI state models and pure transformation functions.
- **Description**:
  1. *LapRowUiState & WorkoutLaps Decoupling (`REQ-UI-506.1`)*: The system SHALL introduce an immutable `LapRowUiState` data class encapsulating pre-formatted display strings (`displayName`, `description`, `timeFormatted`, `distanceFormatted`, `speedPaceFormatted`, `badgeEmoji`, `badgeDescription`) and an optional click callback.
  2. *LapRowUiState & WorkoutLaps Decoupling (`REQ-UI-506.2`)*: `WorkoutLapsHelper` SHALL expose a pure function `buildLapRowUiStates(...)` calculating fastest (`🐇`) and slowest (`🦔`) badges and formatting time, distance, and speed/pace strings outside composition.
  3. *LapRowUiState & WorkoutLaps Decoupling (`REQ-UI-506.3`)*: `WorkoutLaps.kt` SHALL render rows from `List<LapRowUiState>` without performing metric formatting or min/max calculations inside the composable row loop.
  4. *WorkoutCardUiState & WorkoutSummaryCompact Decoupling (`REQ-UI-506.4`)*: The system SHALL introduce an immutable `WorkoutCardUiState` data class encapsulating pre-formatted card metadata (`workoutName`, `sportIconResId`, `sportEquipmentText`, `formattedDateTime`, `activeTimeFormatted`, `distanceFormatted`, `speedPaceFormatted`, `ascentFormatted`, `isFinished`, `contentAlpha`).
  5. *WorkoutCardUiState & WorkoutSummaryCompact Decoupling (`REQ-UI-506.5`)*: A pure mapper function `WorkoutCardUiState.from(...)` SHALL transform `WorkoutData` and formatters into `WorkoutCardUiState`.
  6. *WorkoutCardUiState & WorkoutSummaryCompact Decoupling (`REQ-UI-506.6`)*: `WorkoutSummaryCompact.kt` SHALL support rendering directly from `WorkoutCardUiState`.
  7. *ExtremaUiState & WorkoutExtrema Decoupling (`REQ-UI-506.7`)*: The system SHALL introduce immutable `ExtremaRowUiState` and `ExtremaUiState` representing pre-computed extrema display strings (`label`, `min`, `avg`, `max`, `unit`, `iconResId`, bold flags), decoupling null-coalescing and fallback `"-"` logic from `WorkoutExtrema.kt`.
  8. *ExtremaUiState & WorkoutExtrema Decoupling (`REQ-UI-506.8`)*: A pure transformation function `ExtremaUiState.from(ExtremaData)` SHALL produce the decoupled state.
  9. *Composable Signature & Backward Compatibility (`REQ-UI-506.9`)*: `WorkoutLaps`, `WorkoutSummaryCompact`, and `WorkoutExtrema` SHALL maintain backward-compatible overloads accepting existing domain models so all existing screen callers compile and operate without disruption.
  10. *Tooling Previews & Pure JVM Testability (`REQ-UI-506.10`)*: Target composables SHALL provide Jetpack Compose `@Preview` definitions instantiated with static UI state objects without requiring mocked `LocalMetricFormatter` instances.
  11. *Tooling Previews & Pure JVM Testability (`REQ-UI-506.11`)*: Pure JVM unit tests SHALL assert 100% of the UI state mapping logic.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a list of `LapData` with distinct average speeds,
• *When* transformed via `WorkoutLapsHelper.buildLapRowUiStates(...)`,
• *Then* the fastest lap receives `"🐇"`, the slowest receives `"🦔"`, and all pace, speed, time, and distance strings match canonical formatter outputs.
• *Given* a `WorkoutData` instance,
• *When* transformed via `WorkoutCardUiState.from(...)`,
• *Then* active time, total distance, speed/pace, and elevation ascent are pre-formatted, and sport icon and equipment text are resolved without calling formatters inside `@Composable`.
• *Given* an `ExtremaData` instance containing null min or max values,
• *When* converted via `ExtremaUiState.from(...)`,
• *Then* missing values resolve to `"-"` in the state model rather than within the composable layout.

**Invariants**: 100% visual and functional parity; zero regression across all 9 supported languages; zero breaking changes to existing callers; all contract tests green.

### REQ-UI-507: Repository-Only UI Database Access Layer (Phase A: UI & ViewModel Cleanup) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-507`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/MainActivityWithNavigation.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/settings/importbackup/ImportBackupTabsScreen.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/equipment/EquipmentViewModel.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/tracking/controltracking/ControlTrackingViewModel.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/devices/DeviceDataRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/sporttypes/SportTypesRepository.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/trackingviews/TrackingViewsRepository.kt`
- **Rationale**: Direct instantiation of SQLite database manager singletons (`*DatabaseManager.getInstance()`) inside UI screens, Composables, and ViewModels violates Clean Architecture (SWE.2) and couples presentation layers to raw database operations. The system SHALL eliminate all direct database manager references from `MainActivityWithNavigation.kt`, `ImportBackupTabsScreen.kt`, `EquipmentViewModel.kt`, and `ControlTrackingViewModel.kt` by routing all database operations through domain repositories (`WorkoutRepository`, `DeviceDataRepository`, `SportTypesRepository`, `TrackingViewsRepository`).
- **Description**:
  1. *MainActivityWithNavigation Database Decoupling (`REQ-UI-507.1`)*: In `MainActivityWithNavigation.kt`, all direct references to `DevicesDatabaseManager`, `TrackingViewsDatabaseManager`, and `WorkoutSummariesDatabaseManager` SHALL be replaced with calls to `DeviceDataRepository`, `TrackingViewsRepository`, and `WorkoutRepository`.
  2. *MainActivityWithNavigation Database Decoupling (`REQ-UI-507.2`)*: Low-battery alerts, filter generation, and unfinished workout detection/recovery flows SHALL execute via repository delegates on background I/O execution.
  3. *ImportBackupTabsScreen Database Decoupling (`REQ-UI-507.3`)*: In `ImportBackupTabsScreen.kt`, all direct calls to `SportTypeDatabaseManager` for resolving sport names, UI names, and default sport types SHALL route through `SportTypesRepository` delegates.
  4. *EquipmentViewModel Repository Encapsulation (`REQ-UI-507.4`)*: `EquipmentViewModel.kt` SHALL consume `SportTypesRepository`, `DeviceDataRepository`, and `WorkoutRepository` directly.
  5. *EquipmentViewModel Repository Encapsulation (`REQ-UI-507.5`)*: Direct construction of `SportTypeDatabaseManager`, `DevicesDatabaseManager`, and `WorkoutSummariesDatabaseManager` SHALL be removed, while preserving secondary constructor overloads for backward compatibility with existing unit test harnesses.
  6. *ControlTrackingViewModel Database Decoupling (`REQ-UI-507.6`)*: In `ControlTrackingViewModel.kt`, cold-start sensor state seeding and unfinished workout verification SHALL route through `DeviceDataRepository` and `WorkoutRepository` instead of instantiating `DevicesDatabaseManager` and `WorkoutSummariesDatabaseManager`.
  7. *Domain Repository Query Delegates & Invariant Preservation (`REQ-UI-507.7`)*: `WorkoutRepository`, `DeviceDataRepository`, `SportTypesRepository`, and `TrackingViewsRepository` SHALL expose the necessary query and mutation delegates.
  8. *Domain Repository Query Delegates & Invariant Preservation (`REQ-UI-507.8`)*: SQLite schema stability, thread dispatching (background I/O execution), battery alert thresholds, and sensor tracking lifecycles SHALL remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MainActivityWithNavigation`, `ImportBackupTabsScreen`, `EquipmentViewModel`, and `ControlTrackingViewModel`,
• *When* auditing source code and AST references,
• *Then* zero occurrences of `*DatabaseManager.getInstance()` exist across all four target presentation files.
• *Given* an unfinished workout in the database,
• *When* `MainActivityWithNavigation` resumes or `ControlTrackingViewModel` initializes,
• *Then* unfinished workout status is detected via `WorkoutRepository` and the recovery prompt operates identically to the legacy flow.
• *Given* paired sensors with low battery,
• *When* `MainActivityWithNavigation` checks device states,
• *Then* battery warnings are evaluated via `DeviceDataRepository` and notifications trigger without regression.

**Invariants**: Phase A scope bounded strictly to UI & ViewModels; zero modifications to Phase B (`ATT-6426`) or Phase C (`ATT-6427`) components; 100% unit test pass rate.

### REQ-UI-511: EquipmentViewModel & Repositories Domain DTO Decoupling and Constructor Modernization [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-511`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EquipmentViewModel.kt`, `EquipmentRepository.kt`, `DeviceDataRepository.kt`, `SportTypesRepository.kt`, `WorkoutRepository.kt`
- **Rationale**: Repositories must not leak inner `*DatabaseManager` DTOs (`NameAndBatteryPercentage`, `SimpleSensorInfo`, `SimpleSportTypeInfo`, `Stats`) into the UI layer. `EquipmentViewModel` must not bypass domain repositories or retain deprecated constructor parameters and legacy delegation shims (`docs/coding_standards.md` §1.12, §2.5, §5.9).
- **Description**:
  1. *Domain DTO Return Types (`REQ-UI-511.1`)*: `DeviceDataRepository`, `SportTypesRepository`, and `WorkoutRepository` SHALL replace leaky `*DatabaseManager` inner DTOs with strongly typed domain models (`CriticalBatteryDevice`, `SimpleSensorInfo`, `SimpleSportTypeInfo`, `WorkoutStatsSummary`).
  2. *EquipmentRepository Encapsulation (`REQ-UI-511.2`)*: `EquipmentRepository` SHALL encapsulate equipment CRUD and sport-to-equipment associations, eliminating direct UI dependencies on `EquipmentDbHelper` and `SportTypeEquipmentLinkManager`.
  3. *EquipmentViewModel Constructor Modernization (`REQ-UI-511.3`)*: `EquipmentViewModel` SHALL accept domain repositories directly (`EquipmentRepository`, `SportTypesRepository`, `DeviceDataRepository`, `WorkoutRepository`).
  4. *EquipmentViewModel Constructor Modernization (`REQ-UI-511.4`)*: The 3 `@Deprecated` database manager parameters (`dbSportHelper`, `dbDevicesHelper`, `dbSummariesManager`) and all 7 `resolve*()` delegation fallbacks SHALL be retired.
  5. *Clean Architecture Contract (`REQ-UI-511.5`)*: `RepositoryUiCleanlinessContractTest` SHALL verify zero leaky DatabaseManager DTOs or manager imports in `EquipmentViewModel` and UI callers.

**Acceptance Criteria (Given-When-Then)**:
• *Given* domain repositories `DeviceDataRepository`, `SportTypesRepository`, and `WorkoutRepository`,
• *When* queried for battery levels, sensors, sport types, or equipment stats,
• *Then* they return pure domain models with zero leaky `*DatabaseManager` inner DTOs.
• *Given* `EquipmentViewModel`,
• *When* constructed and observed,
• *Then* it operates exclusively via domain repositories without deprecated database manager parameters or resolve shims.

**Invariants**: Zero functional or numerical regression across equipment screens; thread safety on `Dispatchers.IO` preserved; 100% test pass rate across equipment test harnesses.

### REQ-UI-515: Concise Display Settings Toggle Subtitles and Cockpit Theme Description [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-515`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DisplaySettingsDialog.kt`, `values*/strings.xml` (all 9 locales), `DisplaySettingsTest.kt`
- **Rationale**: In `ATT-6282`, descriptive subtitles were added to the display options toggles and cockpit theme in `DisplaySettingsDialog`. On standard mobile displays, multi-line wrapping (up to 3 lines per option) creates visual clutter, introduces orphaned words, and pushes lower controls off-screen. The system SHALL condense `forcePortraitSummary`, `prefsKeepScreenOnSummary`, `prefsNoUnlockingSummary`, and `cockpit_theme_description` across all 9 locales into crisp, single-line descriptions ($\le 55$ characters for toggles, $\le 75$ characters for cockpit theme).
- **Description**:
  1. *Concise Toggle Subtitle Length Bound (`REQ-UI-515.1`)*:
     - `forcePortraitSummary`, `prefsKeepScreenOnSummary`, and `prefsNoUnlockingSummary` SHALL NOT exceed 55 characters in any of the 9 supported locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`).
  2. *Cockpit Theme Description Length Bound (`REQ-UI-515.2`)*:
     - `cockpit_theme_description` SHALL NOT exceed 75 characters in any of the 9 supported locales, eliminating 3-line overflow and orphaned words.
  3. *9-Language Semantic Parity (`REQ-UI-515.3`)*:
     - All 9 localized variants SHALL preserve the functional meaning of each toggle without formatting specifiers (`%s`, `%d`), XML-escaped newline entities (`&#10;`), or decorative emojis (`ATT-5400`).
  4. *Contract Test Validation (`REQ-UI-515.4`)*:
     - `DisplaySettingsTest.kt` SHALL validate that toggle subtitles do not exceed 55 characters and cockpit theme description does not exceed 75 characters across all 9 locales, while matching the canonical German and English copy.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-503` (*Display Settings Toggle Subtitles & Capitalization Parity*, `ATT-6282`). Targets `app/src/main/res/values*/strings.xml`, `DisplaySettingsDialog.kt`, and `DisplaySettingsTest.kt`.
2. *Historical Origin & Commit Trace*: `ATT-6282` (`6753b825`, Sprint 2026-45.6) introduced explanatory subtitles to the display toggles.
3. *Root Reason for Existing Formulation*: Subtitles were drafted as full explanatory sentences to maximize clarity on fresh installations, but the resulting 2–3 line height caused excessive vertical elongation on standard mobile viewport widths ($\le 412\text{dp}$).
4. *Preservation of Core Invariants*: Full functional clarity is maintained; preference keys (`forcePortrait`, `keepScreenOn`, `noUnlocking`), zero format specifiers, zero emojis, and sentence capitalization invariants are strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `DisplaySettingsDialog` rendered on a standard phone viewport (1080px / 360-412dp),
• *When* inspecting the subtitles for `forcePortrait`, `keepScreenOn`, and `noUnlocking`,
• *Then* each subtitle renders on a single line without wrapping or orphaned words, and its length is $\le 55$ characters across all 9 locales.
• *Given* the `cockpit_theme_description` text,
• *When* rendered across all 9 locales,
• *Then* its length is $\le 75$ characters and fits within 2 compact lines without orphaned 3rd-line words.
• *Given* `DisplaySettingsTest.kt`,
• *When* executed,
• *Then* length bound assertions and exact copy matches for German and English pass with 100%.

**Invariants**: Zero changes to preference keys, DataStore persistence, or dialog state logic; 9-language localization parity with zero emojis or format arguments.

### REQ-UI-516: Pioneer Status Banner Voluntary Support Transition Copy Parity [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-516`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SupporterComponents.kt`, `values*/strings.xml` (all 9 locales), `SupporterCopyContractTest.kt`
- **Rationale**: In `ATT-6290` (`REQ-UI-505`), `pioneer_thank_you_body` on `PioneerStatusBanner` (`SupporterScreen.kt`) was updated to confirm permanent feature and sensor unlock for Pioneer athletes. However, displaying the Supporter subscription plan cards (`Bronze`, `Silver`, `Gold`) directly beneath this banner without explanation causes user confusion as to why plans are shown when their app is already unlocked. The system SHALL append a respectful transition sentence inviting voluntary financial support for ongoing development to `pioneer_thank_you_body` across all 9 supported locales.
- **Description**:
  1. *Voluntary Support Transition Sentence (`REQ-UI-516.1`)*: `pioneer_thank_you_body` SHALL append a polite, non-coercive transition sentence clarifying that voluntary financial contributions for ongoing development remain welcome despite all features being unlocked.
  2. *9-Language Localization Parity (`REQ-UI-516.2`)*: The updated copy SHALL be localized across all 9 supported language directories (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  3. *Hygiene & Quality Standards (`REQ-UI-516.3`)*: Pursuant to `ATT-5400`, `pioneer_thank_you_body` SHALL NOT contain decorative inline Unicode emojis.
  4. *Hygiene & Quality Standards (`REQ-UI-516.4`)*: The copy SHALL NOT contain formatting specifiers (`%s`, `%d`) or references to "ANT+".
  5. *Contract Test Validation (`REQ-UI-516.5`)*: `SupporterCopyContractTest.kt` SHALL validate that `pioneer_thank_you_body` exists in all 9 locales, contains zero emojis/specifiers/"ANT+", and matches the exact German and English canonical copy.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-505` (*Supporter Screen Pioneer Thank You Banner Copy Parity*, `ATT-6290`). Targets `app/src/main/res/values*/strings.xml` and `SupporterCopyContractTest.kt`.
2. *Historical Origin & Commit Trace*: `ATT-6290` (`69e96e70`, Sprint 2026-45.6) neutralized legacy "ANT+" references.
3. *Root Reason for Existing Formulation*: The prior update focused purely on removing protocol bias and thanking users, leaving the visual juxtaposition with paid supporter tiers below unexplained.
4. *Preservation of Core Invariants*: Unconditional Pioneer feature and sensor unlock is 100% preserved; support remains strictly voluntary; zero inline emojis (`ATT-5400`) and zero format specifiers.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete with Pioneer status viewing `SupporterScreen`,
• *When* `PioneerStatusBanner` is rendered above the Supporter plan cards,
• *Then* `pioneer_thank_you_body` includes the transition sentence inviting voluntary support, contains zero emojis, and has zero format specifiers across all 9 locales.
• *Given* `SupporterCopyContractTest.kt`,
• *When* executed,
• *Then* exact copy assertions for German and English pass with 100%.

**Invariants**: Zero changes to Pioneer entitlement detection or subscription billing logic; 9-language localization parity with zero emojis.

### REQ-UI-528: Multi-Dimensional Sensor List Sorting (Alphabetical, First Seen, Last Usage, Battery Level) [Verified]
- **Target Release**: `V5.0.0`
- **Tickets**: `ATT-7663`
- **Tests**: `TST-UI-528`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceSortOrder.kt`, `DeviceListViewModel.kt`, `DevicesTabbedViewModel.kt`, `DevicesTabbedScreen.kt`, `strings_devices.xml` (all 9 locales)
- **Rationale**: Athletes managing multiple wireless sensors (ANT+ and Bluetooth LE) need quick, intuitive ways to locate newly paired sensors, review recently active sensors, or check battery levels before workouts. Providing a top app bar Sort dropdown with checkmark indicators matching Routes and Known Locations patterns enhances navigation without disrupting existing scan discovery pinning or alphabetical stability (ATT-7663, Parent Epic ATT-5910, extending `REQ-UI-334`).
- **Description**:
  1. *DeviceSortOrder Domain Enumeration (`REQ-UI-528.1`)*: The system SHALL define `DeviceSortOrder` enum in `com.atrainingtracker.banalservice.ui.devices.devicelist` with values: `ALPHABETICAL` (Default), `FIRST_SEEN`, `LAST_USAGE`, and `BATTERY_LEVEL`, each mapped to a localized string resource ID (`labelResId`).
  2. *Multi-Tier Deterministic Sorting Pipeline (`REQ-UI-528.2`)*: `DeviceListViewModel.getFilteredDevices` SHALL accept a `sortOrder: DeviceSortOrder` parameter (defaulting to `DeviceSortOrder.ALPHABETICAL`).
  3. *Multi-Tier Deterministic Sorting Pipeline (`REQ-UI-528.3`)*: *Primary Scan Recency Tier*: All newly discovered sensors (`isNewlyDiscovered == true`) SHALL remain pinned at the very top of the list in reverse discovery order (`newlyFoundDevicesIds.indexOf(it.id)` descending), strictly preserving `REQ-UI-334`. *Secondary User-Selected Tier*:; `ALPHABETICAL`: Case-insensitive `deviceName` ascending (`A–Z`), tie-broken by `id` ascending.; `FIRST_SEEN`: Database row ID (`id`) descending (newest added/discovered first).; `LAST_USAGE`: Currently connected devices (`isConnected == true`) first, followed by disconnected devices ordered by parsed `lastSeen` timestamp descending (most recently active first, treating null or unparseable timestamps as 0L), tie-broken by `deviceName` (`A–Z`) and `id` ascending.; `BATTERY_LEVEL`: Known battery percentage (`batteryPercentage >= 0`) ascending (lowest battery first), followed by unknown battery (`batteryPercentage < 0`), tie-broken by `deviceName` (`A–Z`) and `id` ascending.
  4. *Top App Bar Sort Action Button & Dropdown Menu (`REQ-UI-528.4`)*: In `DevicesTabbedScreen.kt`, the top app bar SHALL display a Sort `IconButton` with `Icons.AutoMirrored.Filled.Sort` right next to `FilterActionButton` when the active tab is a sensor list tab (`pagerState.currentPage in 0..2`).
  5. *Top App Bar Sort Action Button & Dropdown Menu (`REQ-UI-528.5`)*: Tapping the button SHALL open a `DropdownMenu` listing all 4 sort options, displaying a `Check` leading icon next to the currently active sort order.
  6. *Top App Bar Sort Action Button & Dropdown Menu (`REQ-UI-528.6`)*: The Sort button SHALL be hidden on Equipment Matrix tabs (`pagerState.currentPage in 3..4`).
  7. *ViewModel State & Process Death Persistence (`REQ-UI-528.7`)*: `DevicesTabbedViewModel` SHALL expose observable UI state initialized from `SavedStateHandle[KEY_SORT_ORDER]`, surviving configuration changes and process restoration *(refined by `REQ-UI-2806` / `ATT-8101` for durable `SettingsDataStore` persistence across full app restarts)*.
  8. *100% 9-Language Localization Parity (`REQ-UI-528.8`)*: All 4 sort order labels (`devices_sort_alphabetical`, `devices_sort_first_seen`, `devices_sort_last_usage`, `devices_sort_battery_level`) and menu title/description SHALL be localized across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) with zero missing entries and zero empty strings.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the athlete opens "My Sensors" (`DevicesTabbedScreen`),
• *When* viewing any sensor tab (Available, Paired, All Known),
• *Then* a Sort icon button is displayed next to the Filter button, and clicking it opens a dropdown menu with a checkmark on the active sort order (defaulting to Alphabetical).
• *Given* an active sort order selected (e.g. `BATTERY_LEVEL`, `FIRST_SEEN`, `LAST_USAGE`),
• *When* the sensor list renders,
• *Then* sensors are sorted deterministically according to the selected criteria, while any newly discovered sensors (`isNewlyDiscovered == true`) remain pinned at index 0..N at the top.
• *Given* the athlete switches to Equipment tabs (Bikes or Shoes),
• *When* viewing tab 3 or 4,
• *Then* the Sort icon button is not displayed in the top bar.

**Invariants**: Zero changes to `devices.db` SQLite schema; `isNewlyDiscovered` top-of-list recency pinning (`REQ-UI-334`) preserved; stable alphabetical default with zero connection jumping preserved; 100% 9-language localization parity.

### REQ-UI-2781: Conditional Section Dividers in SensorSourceDialog [Verified]
- **Tests**: `TST-UI-2781`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorSourceDialog.kt`
- **Rationale**: In `SensorSourceDialog`, horizontal dividers (`HorizontalDivider`) separate distinct operational tiers (Altitude Calibration, Source Device, Active Backups, and Not Connected). Dividers SHALL only be rendered between two rendered content sections. When a section is not preceded by any rendered section (such as when `sourceDevice == null` and `activeBackups.isEmpty()`), no leading divider SHALL be rendered at the top of the dialog body. When a section has no subsequent section rendered, no trailing divider SHALL be emitted.
- **Description**:
  1. *Sequential Section Guarding (`REQ-UI-2781.1`)*: Conditional Section Dividers in `SensorSourceDialog`: In `SensorSourceDialog.kt`, section rendering SHALL maintain a sequential preceding-section guard (`hasPrecedingSection`).
  2. *Sequential Section Guarding (`REQ-UI-2781.2`)*: The Altitude Calibration section (`sensorType == SensorType.ALTITUDE && onCalibrateAltitude != null`) SHALL NOT emit a trailing `HorizontalDivider` unconditionally.
  3. *Sequential Section Guarding (`REQ-UI-2781.3`)*: The Source Device section (`sourceDevice != null`), Active Backups section (`activeBackups.isNotEmpty()`), and Not Connected section (`notConnected.isNotEmpty()`) SHALL emit a `HorizontalDivider` preceding their header if and only if a prior section has rendered content.
  4. *Sequential Section Guarding (`REQ-UI-2781.4`)*: If no preceding section was rendered (e.g. for disconnected sensors where `sourceDevice == null` and `activeBackups.isEmpty()`), the Not Connected section SHALL NOT render a leading `HorizontalDivider`.
  5. *Duplicate Divider Elimination (`REQ-UI-2781.5`)*: Under no permutation of sensor availability or calibration settings SHALL two `HorizontalDivider` elements be rendered adjacent to each other.
  6. *Duplicate Divider Elimination (`REQ-UI-2781.6`)*: If only the Altitude Calibration card is rendered without any subsequent device blocks, no trailing `HorizontalDivider` SHALL be displayed above the dialog confirmation actions.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-UI-2781`, extending `REQ-UI-049` (*Sensor Source Dialog*) and `REQ-UI-268` (*Canonical Priority Sorting in SensorSourceDialog*), targeting `SensorSourceDialog.kt`.
2. *Historical Origin & Commit Trace*: Introduced in Sprint `2026-40.1` (`aa0184f0`), augmented in `ATT-4845`/`ATT-5072` (altitude calibration) and `ATT-7544` (bike radar).
3. *Root Reason for Existing Formulation*: Dividers were added incrementally inside section blocks on the assumption that preceding sections were present. When a category had only disconnected devices, the divider became an orphaned top-level line.
4. *Preservation of Core Invariants*: Preserves all sensor category sections, semantic header colors (`REQ-UI-051`), canonical sorting order (`REQ-UI-268.5`), and device click navigation without regression.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete opening `SensorSourceDialog` for a sensor with only disconnected devices (`sourceDevice == null` and `activeBackups.isEmpty()`),
• *When* the dialog content renders,
• *Then* zero `HorizontalDivider` composables SHALL precede the "Nicht verbunden" (`R.string.source_not_connected`) section header.
• *Given* an athlete opening `SensorSourceDialog` for `SensorType.ALTITUDE` with calibration active and no connected source devices,
• *When* both the calibration card and disconnected devices render,
• *Then* exactly one `HorizontalDivider` SHALL separate the calibration card from the "Nicht verbunden" section, with zero stacked dividers.
• *Given* an athlete opening `SensorSourceDialog` with an active `sourceDevice` and active backups,
• *When* the dialog content renders,
• *Then* exactly one `HorizontalDivider` SHALL separate `sourceDevice` from `activeBackups`.

**Invariants**: Layout spacing, semantic color tokens (`TTColor.SensorSourceActive`, `TTColor.SensorBackupActive`), device click actions, and canonical priority sorting (`REQ-UI-268.5`) MUST NOT be altered.

### REQ-UI-2782: EditSensorFieldDialog Logical Section Ordering [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2782`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EditSensorFieldDialog.kt`
- **Rationale**: In `EditSensorFieldDialog.kt`, incremental feature additions interleaved data-source, tile-geometry, and visual-presentation controls so that enabling the live Sparkline graph pushed `Relative Breite` and `Filter / Glättung` below the fold, separating `Quelle` from `Filter / Glättung` and `Textgröße` from `Relative Breite` (`ATT-8462`). Regrouping the dialog body into three cohesive vertical tiers improves scannability and keeps high-frequency data and geometry controls above the visual graph editor.
- **Description**:
  1. *Group 1 — Messdaten (Data & Signal) (`REQ-UI-2782.1`)*: Logical 3-Group Vertical Ordering in `EditSensorFieldDialog`: `EditSensorFieldDialog.kt` SHALL render Group 1 in strict top-to-bottom order: `SensorTypeSelectorSection` -> `Spinner` (*Quelle*, omitted when `deviceList.size == 1 && deviceList[0].first == -1L`) -> `OutlinedButton` (*Filter / Glättung*, rendered strictly when `uiState.selectedSensorType?.filteringPossible == true`).
  2. *Group 2 — Kachel-Geometrie (Tile Geometry) (`REQ-UI-2782.2`)*: Immediately below Group 1, `EditSensorFieldDialog.kt` SHALL render Group 2 in strict top-to-bottom order: `Spinner` (*Textgröße*) -> *Relative Breite* (`1x`, `2x`, `3x` `FilterChip` row, rendered strictly when `uiState.isMultiFieldRow == true`).
  3. *Group 3 — Visuelle Darstellung & Metrik-Hinweise (`REQ-UI-2782.3`)*: Immediately below Group 2, `EditSensorFieldDialog.kt` SHALL render Group 3 in strict top-to-bottom order: *Anzeigeelemente* (`FilterChip`s *Wert* / *Balken* / *Graph*, gated by `uiState.isBarSupported || uiState.isGraphSupported`) -> expanded Graph options (`uiState.isGraphSupported && uiState.showGraph`: Sparkline Time Horizon `Slider`, Graph Color Editor chips/swatches/`SingleChoiceSegmentedButtonRow`, and Live `SensorSparklineView` preview) -> metric-specific guidance blocks (`POWER_TO_WEIGHT` weight button + `AthleteWeightDialog`, `INTENSITY_FACTOR`/`TSS` FTP `Surface`, and `isHrvMetric` info button + `HrvInfoBottomSheet`).
  4. *Group 3 — Visuelle Darstellung & Metrik-Hinweise (`REQ-UI-2782.4`)*: All existing `EditSensorFieldViewModel` callbacks, conditional visibility guards, `ConfigureFilterDialog` overlay wiring, `AppModalBottomSheet(scrollable = true)` scroll safety, and 9-locale string parity MUST remain preserved without adding new string keys or altering ViewModel/DB state.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-UI-2782`, complementing `REQ-UI-471.3` (*Field Configuration Dialog Polish*), `REQ-UI-437.3` (*Relative Width Cardinality Gating*), `REQ-UI-395` (*Categorized Sensor Picker*), `REQ-TRK-059.3/.11` (*Display Elements, Slider & Sparkline Preview*), and `REQ-TRK-081.3` (*Graph Color Editor*), targeting `EditSensorFieldDialog.kt`.
2. *Historical Origin & Commit Trace*: Built incrementally across `ATT-3852` (`SensorTypeSelectorSection`), `ATT-4861`/`ATT-5192` (`Relative Breite`), `ATT-1294`/`ATT-6690`/`ATT-7314` (Display Elements, Slider, Preview), and `ATT-7760` (`65d2c2d5`, Graph Color Editor).
3. *Root Reason for Existing Formulation*: Subsequent controls were appended sequentially to the bottom of the `Column` without regrouping earlier geometry and filter controls.
4. *Preservation of Core Invariants*: Preserves all conditional guards (`deviceList` single-best check, `filteringPossible`, `uiState.isMultiFieldRow`, `isBarSupported || isGraphSupported`, `isGraphSupported && showGraph`, metric-type checks), `REQ-TRK-081.3` color-editor placement below the time-horizon slider, `REQ-UI-471.3` title/icon/alignment polish, `AppModalBottomSheet` scroll safety, and 9-language localization parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `EditSensorFieldDialog` with all three groups active (`deviceList` size > 1, `filteringPossible = true`, `isMultiFieldRow = true`, `isGraphSupported = true`, `showGraph = true`, and metric guidance applicable),
• *When* the dialog body renders,
• *Then* vertical `boundsInRoot().top` positions strictly satisfy `Sensortyp < Quelle < Filter < Textgröße < Relative Breite < Anzeigeelemente < Zeitfenster < Graph-Farbe < Vorschau < Metrik-Hinweis`.
• *Given* a field where `filteringPossible == false` or `isMultiFieldRow == false` or `deviceList` contains only `-1L` or `showGraph == false`,
• *When* the dialog renders,
• *Then* each disabled section is omitted while all remaining active sections preserve the strict Group 1 -> Group 2 -> Group 3 vertical order.
• *Given* `EditSensorFieldDialog` rendered in Light or Dark mode,
• *When* any control in Group 1, Group 2, or Group 3 is interacted with,
• *Then* the corresponding `EditSensorFieldViewModel` callback fires and the sheet renders cleanly without clipping, overlapping, or nested scrolling.

**Invariants**: Zero `EditSensorFieldViewModel` / DB schema / repository signature changes; all conditional guards and callbacks preserved; `AppModalBottomSheet` scroll safety preserved; 9-locale parity unchanged.

### REQ-UI-2787: Persist Unchecked Workout Details Sections (v3 Schema), Decouple Summary Toggles, Reserve Custom Header Actions & Tab-Driven Settings [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2787`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutDetailTabConfig.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutHeader.kt`, `WorkoutMasksAndCardsSection.kt`, `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `AdvancedTuningDialog.kt`
- **Localization Parity**: `tuning_summary_matrix_tabs_format` across all 9 locales (`values*/strings_workout_details.xml`)
- **Rationale**: In `WorkoutDetailTabConfig.deserializeTabs` (`ATT-5654`, `ATT-7320`, `ATT-7756`), `GRADE_DISTRIBUTION`, `RPE_AND_FEEL`, and `HRV` auto-migrations run unconditionally even on `"v2|"` payloads, reverting user removals; `WorkoutDetailTabbedContent` forwards summary-card `show*InWorkoutSummary` flags into full Workout Details (`ATT-4369`); `WorkoutHeader.actionSpacerWidth` omits custom `actions()` width; and `AdvancedTuningAccordion` / `WorkoutMasksAndCardsSection` read ignored `WorkoutDetailPreferences` booleans instead of `detailTabs` (`ATT-4043`, `REQ-UI-414`).
- **Description**:
  1. *`v3|` Schema Persistence & Pre-`v3` Legacy Migration (`REQ-UI-2787.1`)*: `WorkoutDetailTabConfig` SHALL bump `SCHEMA_PREFIX` from `"v2|"` to `"v3|"` and gate legacy auto-migrations (`GRADE_DISTRIBUTION`, `RPE_AND_FEEL`, `HRV`) strictly on `!raw.startsWith("v3|")` (alongside `isV1` for `PHOTOS`) so unchecked sections (`RPE_AND_FEEL`, `GRADE_DISTRIBUTION`, `PHOTOS`) and deleted `tab_hrv` remain absent after `serializeTabs` $\rightarrow$ `deserializeTabs`, while all `"v1|"` and `"v2|"` upgrade migrations remain intact (`WorkoutDetailTabsTest`).
  2. *Workout Details Decoupling from Summary Card Toggles (`REQ-UI-2787.2`)*: `WorkoutDetailTabbedContent` (`RenderWorkoutDetailCardSections`) SHALL pass `true` for `showCogganPowerInWorkoutSummary`, `showAerobicEfficiencyInWorkoutSummary`, and `showCriticalPowerInWorkoutSummary` into `WorkoutDetails(...)` (matching `CardioPowerDynamicsCard` decoupling), keeping Coggan NP/IF/TSS, Aerobic Efficiency/Decoupling, and Critical Power/W'bal visible in Workout Details whenever their `enable*` toggles are active, while `WorkoutSummary.kt` retains `show*InWorkoutSummary` gating for compact list cards.
  3. *Dynamic `WorkoutHeader` Custom `actions()` Width Reservation (`REQ-UI-2787.3`)*: `WorkoutHeader` SHALL preserve Frame-0 `actionSpacerWidth` (`ATT-8097`) AND dynamically measure `actionButtonsContent()` width via `Modifier.onSizeChanged` (`maxOf` reservation) so custom `actions()` content and scaled icons never collide with 2-line portrait titles.
  4. *Tab-Driven Settings Zone Selector Gating & Modularity (`REQ-UI-2787.4`)*: `WorkoutMasksAndCardsSection` SHALL gate Details `ZoneDisplayModeSelector` on `detailTabs.any { tab -> tab.sections.any { it == WorkoutDetailSectionType.ZONES || it == WorkoutDetailSectionType.GRADE_DISTRIBUTION } }` rather than stale `workoutDetailPrefs.showZoneAnalysis`, keeping the composable modular per `REQ-UI-414.5`.
  5. *Tab-Driven Settings Subtitle Compatibility (`REQ-UI-2787.5`)*: `TuningSubtitleFormatter.formatWorkoutMatrixSubtitle` SHALL retain its 3-arg `(cardPrefs, detailPrefs, context)` signature for `AdvancedTuningAccordionTest` / `AdvancedTuningAftermathContractTest` compatibility and support `detailTabs` (`AdvancedTuningScreen`, `AdvancedTuningDialog`) using 9-locale `tuning_summary_matrix_tabs_format`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* default `v3` Workout Detail tabs, *When* the athlete unchecks `RPE_AND_FEEL` or `GRADE_DISTRIBUTION` or deletes `tab_hrv` in `WorkoutDetailTabsConfigSheet` and reopens Workout Details, *Then* the unchecked sections and deleted tab remain absent after `serializeTabs` $\rightarrow$ `deserializeTabs`, while `"v1|"` / `"v2|"` legacy migrations continue adding them once.
• *Given* `showCogganPowerInWorkoutSummary = false`, `showAerobicEfficiencyInWorkoutSummary = false`, and `showCriticalPowerInWorkoutSummary = false` with `enable* = true`, *When* viewing a workout with power/HR telemetry in Workout Details (`DETAILS`), *Then* Coggan, Aerobic Efficiency, and W'bal metrics remain visible in Workout Details while remaining hidden on compact `WorkoutSummary` list cards.
• *Given* a 2-line portrait title in `WorkoutHeader` with `onOpenTabsConfig` and/or custom `actions()` content, and modified `detailTabs` in Expert Settings, *When* `WorkoutHeader`, `WorkoutMasksAndCardsSection`, and `AdvancedTuningAccordion` render, *Then* the title never overlaps the action buttons, the accordion subtitle reflects active configured `detailTabs`, `ZoneDisplayModeSelector` tracks `ZONES`/`GRADE_DISTRIBUTION` tab presence, and `WorkoutMasksAndCardsSection.kt` stays `< 400` LoC.

**Invariants**: Legacy `"v1|"` / `"v2|"` migration tests pass; `WorkoutSummary` list card summary toggles remain functional; `WorkoutHeader` Frame-0 bounds (`ATT-8097`) preserved; `WorkoutMasksAndCardsSection.kt < 400` LoC; `formatWorkoutMatrixSubtitle` 3-arg contract preserved; `WorkoutRepository.kt` untouched; 9-locale parity; `0` new `src/main` reads in tests; Compose UI tests use `createComposeRule()`.

### REQ-UI-2790: Type-Safe Sealed UI State Models for `ImportBackupTabsScreen` & `MapScreenWithTrack` (`ATT-6040`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2790`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ImportBackupTabsScreen.kt`, `MapScreenWithTrack.kt`, `ArchitectureConformanceContractTest.kt`
- **Localization Parity**: `N/A - no new or modified UI strings` (`0` edits to `res/values*/strings*.xml`)
- **Rationale**: `ImportBackupTabsScreen.kt` (`1,513` LoC) manages mutually exclusive restore, cloud-info, and pre-import tuning popups via `18` scattered `remember` booleans/nullables (`4` identical restore `AlertDialog`s, `3` cloud info `AlertDialog`s, `5` active + `1` dead `pendingSingleLegacyUri` `PreImportTuningBottomSheet` blocks), while `MapScreenWithTrack.kt` (`865` LoC) clears `5` mutually exclusive `rememberSaveable` IDs manually across `8` sites with a latent priority mismatch between `sheetPeekHeight` and `sheetContent`.
- **Description**:
  1. *Sealed Dialog & Pre-Import States in `ImportBackupTabsScreen.kt` (`REQ-UI-2790.1`)*: `ImportBackupTabsScreen` SHALL model the `4` destructive full-restore confirmation `AlertDialog`s via a `sealed interface PendingRestoreSource` (`LocalFile(uri)`, `AutomaticLocalBackup`, `Dropbox`, `GoogleDrive`) rendered by one parameterized `AlertDialog`.
  2. *Sealed Dialog & Pre-Import States in `ImportBackupTabsScreen.kt` (`REQ-UI-2790.2`)*: `ImportBackupTabsScreen` SHALL model the `3` cloud informational `AlertDialog`s via a `sealed interface CloudInfoDialog` (`DropboxDisconnected`, `GoogleDriveDisconnected`, `NoCloudConnected`) rendered by one parameterized `AlertDialog`, updating `isDropboxConnected` and `isGoogleDriveConnected` `remember` keys to observe that state (`REQ-MIG-036.13`).
  3. *Sealed Dialog & Pre-Import States in `ImportBackupTabsScreen.kt` (`REQ-UI-2790.3`)*: `ImportBackupTabsScreen` SHALL model the `5` active `PreImportTuningBottomSheet` triggers via a `sealed interface PendingImportSource` (`DropboxBulk(format)`, `LegacyFiles(uris, format)`, `FitFiles(uris)`, `StravaArchive(uri)`, `Directory(uri, format)`), preserving `showStravaUploadOption = false` on `StravaArchive`, single-file `importLegacyFile` vs multi-file `importWorkoutFiles` dispatch on `LegacyFiles`, and pre-picker SAF launcher format holders (`pendingSingleLegacyFormat`, `pendingDirectoryFormat`) for async `rememberLauncherForActivityResult` callbacks (`REQ-UI-293`, `REQ-UI-362`).
  4. *Sealed Dialog & Pre-Import States in `ImportBackupTabsScreen.kt` (`REQ-UI-2790.4`)*: Dead `pendingSingleLegacyUri` state and its unreachable `PreImportTuningBottomSheet` branch SHALL be removed.
  5. *Sealed Dialog & Pre-Import States in `ImportBackupTabsScreen.kt` (`REQ-UI-2790.5`)*: Once `ImportBackupTabsScreen.kt` is decomposed into cohesive modular components, `ImportBackupTabsScreen.kt` SHALL be removed from the monolith exemption baseline (`REQ-PRO-129.2`).
  6. *Sealed `MapPeekSelection` with `Saver` & Unified Header Measurement in `MapScreenWithTrack.kt` (`REQ-UI-2790.6`)*: `MapScreenWithTrack` SHALL replace the `5` mutually exclusive configuration-change-preserving state selection IDs (`selectedSegmentId`, `selectedRouteId`, `selectedClusterId`, `selectedClimbId`, `selectedLocationId`) and `8` manual multi-null reset blocks with a single `sealed interface MapPeekSelection` (`Segment(id)`, `Route(id)`, `Cluster(id)`, `Location(id)`, `Climb(id)`) stored via configuration-change-preserving state.
  7. *Sealed `MapPeekSelection` with `Saver` & Unified Header Measurement in `MapScreenWithTrack.kt` (`REQ-UI-2790.7`)*: `MapPeekSelection.Saver` SHALL losslessly round-trip `null` and all `5` variants across configuration changes/process death while lifecycle-bound side effect continues selecting `MapPeekSelection.Location(targetLocationId)` when `targetLocationId != null && targetLocationId > 0`.
  8. *Sealed `MapPeekSelection` with `Saver` & Unified Header Measurement in `MapScreenWithTrack.kt` (`REQ-UI-2790.8`)*: `MapScreenWithTrack` SHALL distinguish sheet-backed selections (`Segment`, `Route`, `Cluster`, `Location`) from `Climb` so `Climb` keeps `BottomSheetScaffold` hidden (`0.dp` peek) and renders modal `ClimbDetailSheet` *(superseded for `Climb` by `REQ-UI-2794` / `ATT-9553`, which promotes `Climb` to `isSheetBacked = true` via `ClimbOnMapScreen`)*, while sheet-backed selections dispatch `sheetPeekHeight` and `sheetContent` from a single exhaustive `when (peekSelection)` without priority mismatch.
  9. *Sealed `MapPeekSelection` with `Saver` & Unified Header Measurement in `MapScreenWithTrack.kt` (`REQ-UI-2790.9`)*: `MapScreenWithTrack` SHALL replace `3` separate `measured*HeaderHeight` states with a single `measuredHeaderHeight` keyed via `remember(peekSelection)` (`REQ-UI-221`) while preserving `editingLocation`/`previewRadius` coexistence with `Location`, location-peek expansion lock (`confirmValueChange` rejecting `SheetValue.Expanded` & `sheetSwipeEnabled = false`, `REQ-UI-238`), and `BackHandler`.
  10. *Preserved Signatures & Invariants (`REQ-UI-2790.10`)*: Public signatures of `ImportBackupTabsScreen`, `PreImportTuningBottomSheet`, and `MapScreenWithTrack` MUST remain unchanged; `showMappingDialog` (`MappingRequired` flow) and `activeInteraction` (`ClusterNamingDialog`) remain intact; `0` `strings*.xml` edits and `0` visual/behavioral regressions.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ImportBackupTabsScreen`, *When* local/auto/Dropbox/GoogleDrive restore, disconnected/no-cloud notice, or FIT/TCX/GPX/folder/Dropbox/Strava pre-import tuning is triggered, *Then* exactly one `AlertDialog` or `PreImportTuningBottomSheet` renders from `PendingRestoreSource`/`CloudInfoDialog`/`PendingImportSource` with `showStravaUploadOption = false` for Strava, `pendingSingleLegacyUri` absent, `isDropboxConnected`/`isGoogleDriveConnected` keys refreshing, and `ImportBackupTabsScreen.kt <= 1,500` LoC.
• *Given* `MapScreenWithTrack` with `Segment`, `Route`, `Cluster`, `Location`, or `Climb` layers, *When* entities are tapped sequentially, `BackHandler`/`onMapClick` fires, or configuration changes occur, *Then* `MapPeekSelection.Saver` preserves the active variant, `sheetPeekHeight` and `sheetContent` always match, `Climb` shows modal `ClimbDetailSheet` without peek overlap, `Location` blocks `SheetValue.Expanded`, and `measuredHeaderHeight` resets cleanly per selection.
• *Given* behavioral Compose (`createComposeRule()`) and `MapPeekSelection.Saver` unit tests plus existing migration/map/build contract suites, *When* executed, *Then* 100% pass with `0` reflection-only UI stubs (`REQ-PRO-132`) and `0` `src/main` test reads (`REQ-PRO-049.1`).

**Invariants**: Public composable signatures preserved; `REQ-MIG-036.13`, `REQ-UI-221`, `REQ-UI-238`, `REQ-UI-293`, `REQ-UI-322`, `REQ-UI-362`, `REQ-MAP-059` contracts intact; `ImportBackupTabsScreen.kt` ratcheted out of `MAX_MONOLITH_FILE_LOC_BASELINE`; `0` `strings*.xml` edits; `0` Compose snapshot writes during composition (`Rule 66`).

### REQ-UI-2801: Legacy UI Decommissioning Part 1 — Removal of Unreferenced Fragments, SettingsDialogFragment Wrappers & Pure Compose Dialog Hosting (`ATT-8129`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2801`
- **System Requirement(s)**: Derived (SW-only — UI cleanup and pure Compose dialog migration refining `SYSREQ-TRK-013`, `REQ-UI-149`, `REQ-UI-329`, `REQ-STB-012`, `REQ-PER-008`, and `REQ-UI-2799`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `TrackingTabsScreen.kt`, `StartOrResumeDialog.kt`, `GPSDisabledAlertDialog.kt`, `LegacyUiDecommissioningComposeTest.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings` (reuses existing 9-locale keys `gps_disabled_on_device`, `gps_goto_settings`, `Cancel`, `unfinished_workout_title*`, `start_new_workout`, `resume_workout`).
- **Rationale**: Top-level and settings navigation in `ATrainingTrackerApp.kt` runs entirely on Jetpack Compose `NavHost` and native `ModalBottomSheet`, leaving 27 dead `*Fragment`/`*SettingsDialogFragment`/hybrid `DialogFragment` bridge files (`-2,431` LoC) and double-window `DialogFragment` wrappers around pure Compose dialogs (`EditDeviceFragmentFactory`, `StartOrResumeDialog`, `GPSDisabledDialog.java`).
- **Description**:
  1. *Excision of Unreferenced Screen Fragments, SettingsDialogFragments & Hybrid Bridges (`REQ-UI-2801.1`)*: Production sources under `app/src/main/java` SHALL physically remove all 13 unreferenced screen `*Fragment` classes (`PeriodsFragment`, `EquipmentFragment`, `RoutesFragment`, `WorkoutClustersFragment`, `TrackingTabsFragment`, `BackupRestoreFragment`, `StarredSegmentsFragment`, `DevicesTabbedContainerFragment`, `SportTypeListFragment`, `MapFragmentWithTrack`, `WorkoutSummariesTabbedFragment`, `ZoneSettingsFragment`, `WorkoutSummariesListFragment`), all 9 orphaned `*SettingsDialogFragment` subclasses (`Display`, `Dropbox`, `Export`, `GoogleDrive`, `Search`, `Strava`, `Units`, `ActivityTypeSelection`, `AdvancedTuning`), `AppBottomSheetDialogFragment`, `ActivityTypeSelectionHelper`, `EditDeviceFragmentFactory` / `ComposableEditDeviceDialogFragment`, `StartOrResumeInterface`, `GPSDisabledDialog.java`, and the `StartOrResumeDialog` `DialogFragment` class wrapper.
  2. *`MainActivityWithNavigation` Cleanup (`REQ-UI-2801.2`)*: `MainActivityWithNavigation.kt` SHALL remove all dead Fragment/`SettingsDialogFragment` imports, dead legacy fields (`mFragment`, `mDrawerLayout`, `mStartAndNotResume`, `mAlreadyTriedToRequestDropboxToken`), dead `onSaveInstanceState` `putFragment`, and the `StartOrResumeInterface` supertype while preserving `showStartOrResumeDialog()`, `chooseStart()`, `chooseResume()`, `SelectedFragment`, `@JvmField` extras, `hardwareKeyInterceptor`, and `OnPreferenceStartScreenCallback`.
  3. *Pure Compose State-Driven Dialog Hosting (`REQ-UI-2801.3`)*: `TrackingTabsScreen.kt` SHALL host `EditDeviceDialog` directly as a pure Compose sibling overlay driven by configuration-change-preserving state `editingDeviceId` (zero `DialogFragment` double window) for both `TabNavigationEvent.EditDevice` and `ControlNavigation.ToEditDevice`.
  4. *Pure Compose State-Driven Dialog Hosting (`REQ-UI-2801.4`)*: `MainActivityWithNavigation.kt` + `ATrainingTrackerApp.kt` (and `TrackingTabsScreen.kt` for `ControlNavigation.ShowRecoveryDialog`) SHALL host `StartOrResumeAlertDialog` and `GPSDisabledAlertDialog` directly as pure Compose dialogs driven by Compose state without `FragmentManager` or `DialogFragment`.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `app/src/main/java`, *When* building and running unit/contract tests, *Then* all 27 excised files and the `StartOrResumeDialog` `DialogFragment` wrapper are absent from disk and classpath and `MainActivityWithNavigation` declares zero `mFragment`/`mDrawerLayout` fields or `StartOrResumeInterface` supertype.
  • *Given* `TrackingTabsScreen` and `ATrainingTrackerApp`, *When* editing a device, recovering an unfinished workout, or warning about disabled GPS, *Then* `EditDeviceDialog`, `StartOrResumeAlertDialog`, and `GPSDisabledAlertDialog` render directly as pure Compose dialogs with full callback parity and zero `DialogFragment` bridge.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Consolidates `REQ-UI-149`, `REQ-UI-329`, `REQ-STB-012`, `REQ-PER-008`, `REQ-UI-2799` across `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `TrackingTabsScreen.kt`, `StartOrResumeDialog.kt`, and `GPSDisabledAlertDialog.kt`.
  2. *Preservation of Core Invariants*: Preserves `StartOrResumeDialogContent` forensic diagnosis UI & 9-locale parity, `GPSDisabledAlertDialog` `ACTION_LOCATION_SOURCE_SETTINGS` non-cancelable alert behavior, `EditDeviceDialog` rotation-safe draft staging (`ATT-8125`), `res/layout/` 9 active XMLs (`DeadCodeEliminationContractTest`), `ADR-001` `<= 120` `.java` bound, `SYSREQ-TRK-013` code grounding, and Pebble/classic fragments (`ATT-8130`).

### REQ-UI-2804: Health- and Modality-Aware HR Sensor Ordering in `SensorSourceDialog` (`ATT-9610`) [Verified]
- **Tests**: `TST-UI-2804`
- **Tickets**: `ATT-9610`
- **System Requirement(s)**: Derived (SW UI projection aligning `SensorSourceDialog` with `REQ-SET-126.3` / `SYSREQ-TRK-002`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `PrimaryHrSensorArbitrator.kt`, `DeviceData.kt`, `RawDeviceDataProvider.kt`, `BANALServiceRepository.kt`, `SensorSourceDialog.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: In `SensorSourceDialog.kt`, all Heart Rate monitors share `DeviceType.HRM`, so `MySensorManager.getPriorityRank(SensorType.HR, DeviceType.HRM)` returned the same rank (`0`) for every HRM and fell back to alphabetical `deviceName` ordering for **Active Backups** and **Not Connected** devices instead of matching the `PrimaryHrSensorArbitrator` priority hierarchy introduced in `ATT-9345` (`REQ-SET-126.3`).
- **Description**:
  1. *Shared `PrimaryHrSensorArbitrator` Modality & Health Resolution (`REQ-UI-2804.1`)*: `PrimaryHrSensorArbitrator` SHALL provide a shared persisted-metadata `resolveModality(protocol, deviceType, deviceName, manufacturer, macAddress, context)` overload reusing `PolarOfflineGattCoordinator.isPolarVeritySenseDevice` (for `Protocol.BLUETOOTH_LE`), `HrModality.ANT_PLUS` (for `Protocol.ANT_PLUS`), and `HrModality.OTHER` otherwise, and expose `resolveHealthTier(...)` for live `MySensor<*>` snapshot evaluation.
  2. *DTO Propagation Without Breaking Existing Callers (`REQ-UI-2804.2`)*: `RawDeviceDataProvider` / `DeviceRawData` SHALL carry `btAddress: String? = null` (safe when mock cursors omit `BT_ADDRESS`).
  3. *DTO Propagation Without Breaking Existing Callers (`REQ-UI-2804.3`)*: `DeviceUiData` (`raw2UiDeviceData`) SHALL carry defaulted `btAddress: String? = null` and `hrModality: HrModality? = null` resolved via `PrimaryHrSensorArbitrator`.
  4. *DTO Propagation Without Breaking Existing Callers (`REQ-UI-2804.4`)*: `BANALServiceRepository` SHALL populate defaulted `hrHealthTier: HrHealthTier? = null` and `hrModality: HrModality? = null` on `DeviceTelemetry` for active `SensorType.HR` devices while preserving all pinned `BANALServiceRepository` JVM signatures.
  5. *HR Active Backups & Not Connected Ordering (`REQ-UI-2804.5`)*: When `sensorType == SensorType.HR`, `SensorSourceDialog` SHALL order **Active Backups** by `(healthTier [HEALTHY < DEGRADED < STALE_OR_NULL], modalityTier [ECG < ANT+ < Optical PPG < Other], deviceName, deviceId)` and **Not Connected** by `(modalityTier [ECG < ANT+ < Optical PPG < Other], deviceName, deviceId)` using persisted protocol/capability metadata.
  6. *HR Active Backups & Not Connected Ordering (`REQ-UI-2804.6`)*: Non-HR sensor types SHALL continue ordering via `MySensorManager.getPriorityRank(sensorType, deviceType)` $\to$ `deviceName` $\to$ `deviceId`.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `SensorSourceDialog` opened for `SensorType.HR` with multiple active backup HR sensors (e.g., healthy ECG `"Polar H10"`, healthy ANT+, healthy Optical PPG `"Armband Optical"`, degraded ECG, and stale/null ECG), *When* **Active Backups** renders, *Then* `HEALTHY` sensors precede `DEGRADED`, which precede `STALE_OR_NULL`, and ties within a health tier order by `ECG < ANT+ < Optical PPG < Other`, then `deviceName`, then `deviceId`.
  • *Given* disconnected paired HR devices including a BLE Optical PPG sensor renamed `"Armband Optical"` (persisted via `PolarOfflineCapabilityStore`), an ANT+ HRM, and a BLE ECG `"Polar H10"`, *When* **Not Connected** renders for `SensorType.HR`, *Then* `"Polar H10"` (ECG) precedes ANT+, which precedes `"Armband Optical"` (Optical PPG), overriding alphabetical order.
  • *Given* any non-HR `SensorType` (`LATITUDE`, `SPEED_mps`, `ALTITUDE`, `POWER`, `RADAR_THREAT_COUNT`), *When* `SensorSourceDialog` renders, *Then* sorting uses `MySensorManager.getPriorityRank(sensorType, deviceType)` unchanged.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-268.5` (`ATT-4375`) and extends `REQ-SET-126.3` (`ATT-9345`) onto `SensorSourceDialog.kt`, `BANALServiceRepository.kt`, `DeviceData.kt`, `RawDeviceDataProvider.kt`, and `PrimaryHrSensorArbitrator.kt`.
  2. *Historical Origin & Commit Trace*: `REQ-UI-268.5` (`ATT-4375`, `MySensorManager.getPriorityRank` sorting in `SensorSourceDialog`), `REQ-SET-126.3` (`ATT-9345`, `PrimaryHrSensorArbitrator`).
  3. *Root Reason for Existing Formulation*: Prior to `ATT-9345`, all HRMs were treated with uniform rank `0` under `DeviceType.HRM`.
  4. *Preservation of Core Invariants*: Non-HR sensor sorting (`REQ-UI-268.5`), conditional dividers (`REQ-UI-2781`), truthful connection status (`REQ-UI-268`), `PolarOfflineCapabilityStore` rename-suppression / non-Polar GATT rules (`REQ-CON-049.4`), and pinned `BANALServiceRepository` JVM signatures remain 100% preserved.

### REQ-UI-2806: Durable Cross-Restart Persistence of Sensor List Sort Order (`DeviceSortOrder`) (`ATT-8101`) [Verified]
- **Tests**: `TST-UI-2806`
- **Tickets**: `ATT-8101`
- **System Requirement(s)**: Derived (SW UI preference persistence refining `REQ-UI-528.4`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `SettingsDataStore.kt`, `DevicesTabbedViewModel.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: In `DevicesTabbedViewModel.kt` (`ATT-7663`), `sortOrder` was stored solely in `SavedStateHandle[KEY_SORT_ORDER]`, so the athlete's chosen sensor sorting (`FIRST_SEEN`, `LAST_USAGE`, `BATTERY_LEVEL`) was lost upon normal app termination and cold restart, reverting to `ALPHABETICAL`. Persisting `DeviceSortOrder` in `SettingsDataStore` while preserving `SavedStateHandle` reactivity ensures the selected sort order survives full app restarts without `runBlocking` main-thread stalls or state flicker (`ATT-8101`, Parent Epic `ATT-5910`, refining `REQ-UI-528.4`).
- **Description**:
  1. *Durable `SettingsDataStore` Sort Order Key & Safe Fallback (`REQ-UI-2806.1`)*: `SettingsDataStore` SHALL define `KEY_DEVICE_SORT_ORDER = stringPreferencesKey("device_sort_order")`, expose non-blocking `deviceSortOrderFlow: Flow<DeviceSortOrder>` resolving persisted tokens via `safeEnumValueOfOrNull<DeviceSortOrder>` with safe fallback to `DeviceSortOrder.ALPHABETICAL` when unset or invalid (and `.catch { emit(emptyPreferences()) }`), and provide `suspend fun setDeviceSortOrder(order: DeviceSortOrder)` to persist updates atomically without `runBlocking`.
  2. *`DevicesTabbedViewModel` Restart Hydration & Flicker-Free Reactivity (`REQ-UI-2806.2`)*: `DevicesTabbedViewModel` SHALL synchronously honor any valid `SavedStateHandle[KEY_SORT_ORDER]` on initialization.
  3. *`DevicesTabbedViewModel` Restart Hydration & Flicker-Free Reactivity (`REQ-UI-2806.3`)*: When `SavedStateHandle` has no valid selection (cold app restart), `init` SHALL asynchronously hydrate `_sortOrder` and `savedStateHandle[KEY_SORT_ORDER]` from `settingsDataStore.deviceSortOrderFlow` on `viewModelScope` without overwriting an active `setSortOrder(...)` call or `SavedStateHandle` override.
  4. *`DevicesTabbedViewModel` Restart Hydration & Flicker-Free Reactivity (`REQ-UI-2806.4`)*: `setSortOrder(order)` SHALL update `_sortOrder` and `savedStateHandle` synchronously and persist to `SettingsDataStore` asynchronously via `viewModelScope.launch`.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the athlete selects a non-default sensor sort order (e.g., `BATTERY_LEVEL`, `LAST_USAGE`, or `FIRST_SEEN`) on `DevicesTabbedScreen`, *When* the app is terminated and cold-restarted (new `DevicesTabbedViewModel` with an empty `SavedStateHandle`), *Then* `DevicesTabbedViewModel.sortOrder` hydrates to the persisted `DeviceSortOrder` and does not revert to `ALPHABETICAL`.
  • *Given* a missing or corrupted/unknown `device_sort_order` string in `SettingsDataStore`, *When* `deviceSortOrderFlow` or `DevicesTabbedViewModel` initializes, *Then* `sortOrder` resolves safely to `DeviceSortOrder.ALPHABETICAL` without throwing exceptions.
  • *Given* an explicit valid `SavedStateHandle[KEY_SORT_ORDER]` or an immediate `setSortOrder(...)` call before async hydration finishes, *When* DataStore emits, *Then* the explicit selection is preserved without flickering back to `ALPHABETICAL`.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-528.4` (`ATT-7663`, *ViewModel State & Process Death Persistence*).
  2. *Historical Origin & Commit Trace*: Introduced in `ATT-7663` (`DevicesTabbedViewModel.kt` using `SavedStateHandle[KEY_SORT_ORDER]`).
  3. *Root Reason for Existing Formulation*: `SavedStateHandle` handled configuration changes and process-death restoration, omitting cross-restart disk persistence.
  4. *Preservation of Core Invariants*: `SavedStateHandle` config-change/process-death survival, `isNewlyDiscovered` recency pinning (`REQ-UI-334`), `DeviceSortOrder` comparator determinism (`REQ-UI-528.2`), `SettingsDataStore` non-blocking hot-path invariant (`REQ-SET-079`, zero `runBlocking`), and `DevicesTabbedViewModel` `@JvmOverloads` constructor compatibility (`Rule 3.5`) remain 100% preserved.

### REQ-UI-2808: Remove Equipment Linking from Built-In Smartphone Devices and Heart Rate Sensors (`ATT-10039`) [Verified]
- **Tests**: `TST-UI-2808`
- **Tickets**: `ATT-10039`
- **System Requirement(s)**: Derived (SW UI/repository policy refining `REQ-UI-256`, `REQ-UI-283`, `REQ-UI-284`, `REQ-SEN-031`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `DevicesDatabaseManager.java`, `DeviceDataRepository.kt`, `RawDeviceDataProvider.kt`, `EditDeviceDialog.kt`, `EditDeviceViewModel.kt`, `EquipmentSensorMatrixScreen.kt`, `EquipmentViewModel.kt`, `EditEquipmentDialog.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Built-in Smartphone sensors (`Protocol.SMARTPHONE`: `ATT Fused`, `Google Location (Fused)`, `Phone GPS (Satellite)`) travel with the athlete across all bikes, shoes, and sports, and Heart Rate monitors (`DeviceType.HRM`) are worn on the athlete's body rather than mounted to a specific bike or shoe. Exposing `Ausrüstung verknüpfen` (`EquipmentSection`) in `EditDeviceDialog` and listing `HRM` / Smartphone devices in `EquipmentSensorMatrixScreen` / `EquipmentSportSensorMatrix` / `EditEquipmentDialog` clutters the UI with invalid equipment assignments.
- **Description**:
  1. *Canonical Eligibility Predicate & UI Suppression (`REQ-UI-2808.1`)*: `DeviceDataRepository.supportsEquipmentLinking(protocol, deviceType)` SHALL return `false` for all `Protocol.SMARTPHONE` devices and `DeviceType.HRM` sensors, and `true` for bike-mounted (`BIKE_*`), run-mounted (`RUN_SPEED`, including footpod profiles of multi-profile straps), and universally mounted (`ENVIRONMENT`) sensors.
  2. *Canonical Eligibility Predicate & UI Suppression (`REQ-UI-2808.2`)*: `EditDeviceDialog` SHALL hide `EquipmentSection` (`EquipmentSectionContent`) whenever `supportsEquipmentLinking` returns `false`.
  3. *Stale-Link Suppression (`REQ-UI-2808.3`)*: `RawDeviceDataProvider` and `EquipmentViewModel.loadEquipment` SHALL ignore any stale legacy equipment links or predicted sport types for excluded devices without crashing.
  4. *Write Guards Against Excluded Device Linking (`REQ-UI-2808.4`)*: `EditDeviceViewModel` (`onEquipmentChanged`, `saveChanges`), `DeviceDataRepository.updateDevice`, and `EquipmentViewModel.setSensorLink` / `setWheelSensorLink` SHALL reject staging or persisting new equipment links for excluded devices while permitting `isLinked = false` stale unlinks.
  5. *Shared-Sensor Classification & Sport Filtering (`REQ-UI-2808.5`)*: `DevicesDatabaseManager.isSharedSensor` SHALL return `true` solely for `DeviceType.ENVIRONMENT` (`false` for `DeviceType.HRM`), with `DevicesDatabaseManager.getSensorsForSportType` excluding `Protocol.SMARTPHONE` and `DeviceType.HRM`.
  6. *Matrix & Equipment Dialog Exclusion (`REQ-UI-2808.6`)*: `EquipmentSensorMatrixScreen`, `EquipmentSportSensorMatrix`, `EquipmentViewModel`, and `EditEquipmentDialog` SHALL omit Smartphone and `HRM` sensors from bike and shoe linking views while preserving `getAllRemoteSensors()`.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `ATT Fused`, `Google Location (Fused)`, `Phone GPS (Satellite)` (`Protocol.SMARTPHONE`), or any `DeviceType.HRM` sensor, *When* opening `EditDeviceDialog`, viewing `DeviceItem`, inspecting `EquipmentSensorMatrixScreen` / `EquipmentSportSensorMatrix`, or opening `EditEquipmentDialog`, *Then* equipment linking is absent, stale DB links are ignored without crashing, and link writes are rejected.
  • *Given* `BIKE_SPEED`, `BIKE_POWER`, `RUN_SPEED` (including a multi-profile strap's footpod row), or `ENVIRONMENT`, *When* opening `EditDeviceDialog` or the Bikes/Shoes matrix tabs, *Then* equipment linking and `WheelPosition` selection remain available.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-256` (`ATT-2126`, `ATT-2382`), `REQ-UI-283` (`ATT-2464`), `REQ-UI-284` (`ATT-2465`), and `REQ-SEN-031` (`ATT-7751`).
  2. *Preservation of Core Invariants*: `BIKE_*` wheel-position tracking (`REQ-SEN-029`, `REQ-SEN-031`, `REQ-SEN-035`), `RUN_SPEED` shoe linking, `ENVIRONMENT` shared linking, `DevicesDatabaseManager.getAllRemoteSensors()`, `EquipmentSensorOrdering` comparator, and `EquipmentAndSportTypeDiscoveryManager.kt` remain intact.

### REQ-UI-2811: Open Source `S1` Smaragd Emblem, Adaptive Launcher Icon, Cross-Surface Recognition, Open Source `SupporterScreen` UX & Google Play Payments Policy Guardrail (`ATT-10384`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2811`
- **Tickets**: `ATT-10384`
- **System Requirement(s)**: Derived (SW UI branding, SupporterScreen UX, localization & Play Payments Policy compliance extending `REQ-UI-445` and `REQ-SET-086`)
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `ic_supporter_emblem_open_source.xml`, `ic_launcher_foreground_open_source.xml`, `ic_launcher_open_source.xml`, `ic_launcher_open_source_round.xml`, `LauncherIconVariant.kt`, `SensorStatus.kt`, `AppNavigationDrawer.kt`, `ShareUtils.kt`, `SportingJourneyScreen.kt`, `SportingJourneyCardRenderer.kt`, `SportingJourneyShareHelper.kt`, `FirstJubileeCelebrationDialog.kt`, `SupporterScreen.kt`, `SupporterComponents.kt`, `Color.kt`, `strings_monetization.xml`
- **Localization Parity**: `Verified (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — supporter_tier_open_source, launcher_icon_open_source, sporting_journey_tier_open_source, supporter_open_source_title, supporter_open_source_body, supporter_open_source_sponsors_body, supporter_open_source_sponsors_cta)`
- **Rationale**: Community and privacy-focused users installing the official GPLv3 GitHub Releases APK deserve a celebratory, unmistakable emerald (`S1` Smaragd) visual identity and a clean zero-billing Open Source `SupporterScreen` with voluntary GitHub Sponsors support, while Google Play builds MUST strictly obey Google Play's Payments Policy with zero mentions or links to external free APKs or external payment channels.
- **Description**:
  1. *PO-Approved `S1` Smaragd 24dp Emblem & Adaptive Launcher Icon (`REQ-UI-2811.1`)*: The system SHALL provide a 24dp centered octagonal emerald step-cut emblem (`#047857`, `#10B981`, `#34D399`, `#A7F3D0`, `#ECFDF5`, diagonal top-left sheen, zero `+` sparkle), a 108dp adaptive launcher icon combining authentic Cervélo P3C/stopwatch/runner artwork with an emerald `OPEN SOURCE` bottom capsule (`#047857` fill, `#6EE7B7` stroke, `#ECFDF5` text) flanked by matching Smaragd emblems within the `33.0..34.5dp` circular safe zone, and `LauncherIconVariant.OPEN_SOURCE` mapped strictly to `SupporterTier.OPEN_SOURCE` (locked for all `play` tiers).
  2. *Cross-Surface `OPEN_SOURCE` Tier Recognition (`REQ-UI-2811.2`)*: Across the Tracking Cockpit status bar, Navigation Drawer header, workout share watermark, Sporting Journey header, Athlete Passport card/share text (`"OPEN SOURCE"`), and First Jubilee Celebration dialog, the system SHALL render the `S1` Smaragd emblem/icon and localized `Open Source` label when `SupporterTier.OPEN_SOURCE` is active while suppressing the financial support appeal card and Google Play review prompt.
  3. *Open Source `SupporterScreen` UX, `TTColor` Centralization & Google Play Payments Policy Guardrail (`REQ-UI-2811.3`)*: In `opensource` builds (or debug `FORCE_OPEN_SOURCE` preview), `SupporterScreen` SHALL replace Google Play subscription cards with a `TTColor`/M3-styled Smaragd Open Source hero card (Light/Dark/AMOLED) and one optional single-line *"Support via GitHub Sponsors"* button (`https://github.com/sponsors/rainerblind`, safe fallback) localized across all 9 locales with zero emojis or buzzwords, whereas `play` builds retain all 5 Play Billing plans unchanged with `0` mentions or links to the free GitHub Open Source APK or GitHub Sponsors.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the `opensource` build (or `FORCE_OPEN_SOURCE` debug override in `playDebug`), *When* viewing the Launcher Icon, Cockpit status bar, Navigation Drawer, Sporting Journey, Athlete Passport PNG/text share, and `SupporterScreen` across Light, Dark, and AMOLED themes and stress locales (`de`/`pl` at `360.dp`, `130%` font scale), *Then* the clean centered `S1` Smaragd emblem (no `+` sparkle) and `OPEN SOURCE` capsule render crisply with zero clipping or mid-word wrapping, and `SupporterScreen` shows the Smaragd hero card + optional GitHub Sponsors button with zero Play subscription cards.
  • *Given* the `play` flavor (`BuildConfig.IS_OPEN_SOURCE_BUILD == false`, non-overridden), *When* navigating `SupporterScreen`, Settings, and About, *Then* all 5 Play Billing plans (`silver-yearly`..`bronze-monthly`) render unchanged with zero GitHub APK references or GitHub Sponsors buttons.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Extends `REQ-UI-445` (6 Variant C adaptive launcher icons & badges) and `REQ-SET-086` (`SupporterScreen` Play Billing cards).
  2. *Preservation of Core Invariants*: Authentic Cervélo P3C/stopwatch brand colors, `33.0..34.5dp` safe-zone bounds, `AppIconAdaptiveContractTest`, `SupporterBadgeContractTest`, `SupporterCopyContractTest`, `ThemeColorCentralizationAuditTest`, and Play Payments Policy isolation remain 100% preserved.

---

## 3. Tracking Cockpit, Maps, Routes & Interactive Overlays
*Live tracking layout, map/route/segment/climb views, and spatial overlays.*

### REQ-UI-2785: Enlarged Lieblingsorte Card Preview Map (175x120 dp), Zoom Calibration & 360dp Overflow Protection [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2785`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `KnownLocationsScreen.kt`, `KnownLocationZoomMath.kt`
- **Rationale**: In `KnownLocationsScreen.kt`, `KnownLocationThumbnailMap` rendered at `116.dp × 80.dp` (`L673`), leaving excess whitespace beside the metadata column while cramping the centered heart marker, geofence circle, and Google watermark. Enlarging the preview to `175.dp × 120.dp` and calibrating `KnownLocationZoomMath.calculateThumbnailZoom` to `120.0 dp` improves neighborhood & geofence legibility while protecting the `109.dp` metadata column on `360.dp` viewports (`ATT-8749`).
- **Description**:
  1. *Enlarged Preview Map & Spacer (`REQ-UI-2785.1`)*: `KnownLocationThumbnailMap` (`KnownLocationsScreen.kt`) SHALL render at `Modifier.size(width = 175.dp, height = 120.dp)` with KDoc updated accordingly.
  2. *Enlarged Preview Map & Spacer (`REQ-UI-2785.2`)*: The `Spacer` separating the left metadata `Column` from `KnownLocationThumbnailMap` SHALL be reduced from `16.dp` to `12.dp` (preserving `RoundedCornerShape(12.dp)`, `liteMode(true)`, `location_map_preview_${item.id}` testTag, `createCenteredHeartGlyphMarker`, `LocalInspectionMode` canvas `size.minDimension * 0.35f`, `IntrinsicSize.Min` bottom alignment, and click/long-press callbacks).
  3. *Calibrated Zoom Math (`REQ-UI-2785.3`)*: `KnownLocationZoomMath` SHALL define `const val DEFAULT_THUMBNAIL_HEIGHT_DP: Double = 120.0` and expose `thumbnailHeightDp: Double = DEFAULT_THUMBNAIL_HEIGHT_DP` on `calculateThumbnailZoom(radiusMeters, latitude, thumbnailHeightDp)` (`+log2(1.5) ≈ +0.585` zoom levels over `80.0 dp`, keeping `MIN_ZOOM = 9.7f` and `MAX_ZOOM = 11.7f` without introducing a Detekt `MagicNumber`).
  4. *Narrow `360.dp` Column Overflow Protection (`REQ-UI-2785.4`)*: Inside the `296.dp` card inner width on `360.dp` screens (`109.dp` left `weight(1f)` metadata `Column` beside `175.dp` map + `12.dp` `Spacer`), Altitude `Text` MUST set `maxLines = 1` and `overflow = TextOverflow.Ellipsis`.
  5. *Narrow `360.dp` Column Overflow Protection (`REQ-UI-2785.5`)*: The `SportStartsItem` row MUST guard against horizontal crowding/clipping (via wrapping `FlowRow` or compact spacing) even with 3 multi-digit sport counts at `130%` font scale.
  6. *Localization & Test Hygiene (`REQ-UI-2785.6`)*: `Localization Parity: N/A - no UI strings` (`values*/strings*.xml` untouched); new behavioral `createComposeRule()` UI tests MUST execute with `0` new `src/main` file reads (`REQ-PRO-049.1`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-217`, `REQ-UI-224`, `REQ-UI-244`, `REQ-UI-465.3`, `REQ-UI-469.4`, and `REQ-UI-470.1` on `KnownLocationsScreen.kt` and `KnownLocationZoomMath.kt`.
2. *Historical Origin & Commit Trace*: `b24a3c20` (`ATT-1813`, `80dp`), `d7b00bf8` (`ATT-1878`, `80.0`), `e29c614b` (`ATT-2051`, `100dp`), `4c095473` (`ATT-5825`, `116x80 dp`), and `ce73d561` (`ATT-5884`, `9.7f..11.7f`).
3. *Root Reason for Existing Formulation*: `116×80 dp` minimized card height when badges wrapped; `80.0` in `KnownLocationZoomMath` matched the `80 dp` map height prior to enlargement.
4. *Preservation of Core Invariants*: `RoundedCornerShape(12.dp)`, `liteMode(true)`, `createCenteredHeartGlyphMarker` (`anchor = Offset(0.5f, 0.5f)`), `LocalInspectionMode` canvas, `IntrinsicSize.Min` alignment, `MIN_ZOOM = 9.7f`/`MAX_ZOOM = 11.7f`, test tags, and 1-tap drill-down/edit/long-press callbacks remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `KnownLocationCard` rendered at `360.dp` viewport width with 3 multi-digit `SportStartsItem` counts and long altitude text at 130% font scale, *When* composed in Light/Dark theme, *Then* `location_map_preview_<id>` measures `175.dp × 120.dp` and left-column metadata renders without horizontal clipping or overlap.
• *Given* `KnownLocationZoomMath.calculateThumbnailZoom(radiusMeters, 48.137)`, *When* called with default `DEFAULT_THUMBNAIL_HEIGHT_DP = 120.0`, *Then* `500m` clamps to `11.7f`, `1000m` evaluates `~11.10f`, `1500m` evaluates `~10.51f`, and `2000m` evaluates `~10.10f` within `[9.7f, 11.7f]`.

**Invariants**: `WorkoutClusterComponents.kt` (`110×75 dp`), `EditKnownLocationDialog.kt`, `MIN_ZOOM`/`MAX_ZOOM`, and geofence marker geometry remain unchanged; zero `strings*.xml` edits; zero new `src/main` test reads (`REQ-PRO-049.1`).

### REQ-UI-2794: MapScreenWithTrack Compact Sheet-Backed Climb Peek Header (`ATT-9553`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2794`
- **System Requirement(s)**: Derived (SW-only — Compose bottom-sheet UX refinement of `REQ-UI-221`, `REQ-UI-333`, `REQ-MAP-064.4`, and `REQ-UI-2790.2`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapScreenWithTrack.kt`, `BottomSheetDesign.kt`, `MapPeekSelectionSaverAndUiComposeTest.kt`, `BottomSheetVisualContractTest.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Observed during PO acceptance review of `ATT-6040` on Pixel 10 (`sprint/2026-11-21_01_Früh`): tapping a Climb overlay on `MapScreenWithTrack` immediately opened `ClimbDetailSheet` as a fullscreen modal sheet (`EntityDetailSheetScaffold` with `skipPartiallyExpanded = true`) because `MapPeekSelection.Climb` overrode `isSheetBacked = false`, breaking visual and interaction parity with Routes (`RouteOnMapScreen`) and Segments (`SegmentOnMapScreen`).
- **Description**:
  1. *Sheet-Backed `MapPeekSelection.Climb` & Standardized Peek Token (`REQ-UI-2794.1`)*: `MapPeekSelection.Climb` in `MapScreenWithTrack.kt` SHALL inherit `isSheetBacked = true` identically to `Segment`, `Route`, `Cluster`, and `Location` (`MapPeekSelection.Saver` round-trip and `StateRestorationTester` survival preserved for all 5 variants).
  2. *Sheet-Backed `MapPeekSelection.Climb` & Standardized Peek Token (`REQ-UI-2794.2`)*: `BottomSheetDesign` (`BottomSheetDesign.kt`) SHALL declare `PeekHeightClimb: Dp = 192.dp` as the calibrated baseline framing `ClimbHeader` and the 3-row `ClimbDetails` until dynamic header measurement completes (`REQ-UI-221`).
  3. *Sheet-Backed `MapPeekSelection.Climb` & Standardized Peek Token (`REQ-UI-2794.3`)*: `MapScreenWithTrack` SHALL compute `sheetPeekHeight` for `MapPeekSelection.Climb` as `(measuredHeaderHeight ?: BottomSheetDesign.PeekHeightClimb) + navBarHeight` when the selected climb exists in `uiState.climbs` (falling back to `0.dp` if absent/layer-hidden).
  4. *Sheet-Backed `MapPeekSelection.Climb` & Standardized Peek Token (`REQ-UI-2794.4`)*: `MapScreenWithTrack` SHALL render `key(selection.id) { ClimbOnMapScreen(climb = selectedClimb, bSportType = uiState.bSportType, modifier = Modifier.fillMaxSize(), useStatusBarsPadding = false, onHeaderHeightMeasured = { measuredHeaderHeight = it }) }` inside `BottomSheetScaffold`'s `sheetContent` instead of launching the fullscreen modal `ClimbDetailSheet`.
  5. *On-Demand Expansion, Swipe-to-Hide & Back Dismissal (`REQ-UI-2794.5`)*: Tapping a Climb on `MapScreenWithTrack` SHALL open `BottomSheetScaffold` strictly to `SheetValue.PartiallyExpanded` showing only the compact peek header (`MinimumDragHandle`, `ClimbHeader`, `ClimbDetails`) while keeping the map canvas and top navigation/layer controls unobstructed.
  6. *On-Demand Expansion, Swipe-to-Hide & Back Dismissal (`REQ-UI-2794.6`)*: Swiping up SHALL expand the sheet to `SheetValue.Expanded`, revealing the full `ClimbOnMapScreen` (focused climb map with start/summit markers, floating Share button, zoom/scrub toolbar, and normalized `ElevationProfile`).
  7. *On-Demand Expansion, Swipe-to-Hide & Back Dismissal (`REQ-UI-2794.7`)*: Manually swiping/hiding the bottom sheet to `SheetValue.Hidden`, tapping the background map (`onMapClick`), or pressing the system Back button (`BackHandler`) SHALL clear `peekSelection = null` cleanly so `BackHandler` releases and the same Climb can be re-selected immediately.
  8. *Preserved Signatures & Modal `ClimbDetailSheet` Reuse (`REQ-UI-2794.8`)*: The public 5-parameter signature of `MapScreenWithTrack` SHALL remain unchanged (`InterfaceSignatureDriftContractTest`) while keeping `MapScreenWithTrack.kt` modular within `ArchitectureConformanceContractTest` boundaries.
  9. *Preserved Signatures & Modal `ClimbDetailSheet` Reuse (`REQ-UI-2794.9`)*: `ClimbDetailSheet` (`ClimbDetailSheet.kt`) SHALL remain intact for modal climb popups from `RouteOnMapScreen`.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `MapScreenWithTrack` with `GeneralMapLayer.CLIMBS` enabled and a Climb selected (`MapPeekSelection.Climb`), *When* the screen renders, *Then* `BottomSheetScaffold` rests at `SheetValue.PartiallyExpanded` (NOT fullscreen), `measuredHeaderHeight` reports the compact header height (`100..280 dp`), the Climb title/category/metrics render in the lower portion of the viewport, and zero modal `EntityDetailSheetScaffold` close button exists.
  • *Given* a peeked Climb on `MapScreenWithTrack`, *When* the user expands the sheet to `SheetValue.Expanded`, *Then* the header moves to the top of the viewport and full `ClimbOnMapScreen` details (focused climb map, Share action, and `ElevationProfile`) become visible.
  • *Given* a peeked or expanded Climb on `MapScreenWithTrack`, *When* the user hides/swipes the sheet to `SheetValue.Hidden`, taps the map, or presses Back, *Then* `MapPeekSelection.Climb` is cleared to `null` and the Climb header unmounts cleanly while remaining on `MapScreenWithTrack`.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-2790.2` (`ATT-6040`), `REQ-MAP-064.4`, `REQ-UI-221`, and `REQ-UI-333`, targeting `MapScreenWithTrack.kt` and `BottomSheetDesign.kt`.
  2. *Historical Origin & Commit Trace*: `REQ-MAP-064.4` wired `ClimbDetailSheet` directly on `MapScreenWithTrack`; `ATT-6040` (`REQ-UI-2790.2`) consolidated the 5 map selection IDs into `MapPeekSelection` while intentionally preserving the pre-existing `isSheetBacked = false` modal behavior for `Climb`.
  3. *Root Reason for Existing Formulation*: `ClimbDetailSheet` existed earlier for `RouteOnMapScreen` and was initially reused on `MapScreenWithTrack` before `ClimbOnMapScreen` already supported `onHeaderHeightMeasured` and `useStatusBarsPadding = false`.
  4. *Preservation of Core Invariants*: Preserves `ClimbDetailSheet` for `RouteOnMapScreen` (`ClimbDetailSheetContractTest`), `LiveClimbSheet` default `Expanded` cockpit presentation (`docs/design_guidelines.md §5.8`), `MapScreenWithTrack` public signature, `Location` expansion lock (`REQ-UI-238`), `MapScreenWithTrack.kt <= 1,500` LoC, `Rule 66` zero composition-time snapshot writes, and `0` string edits.

### REQ-UI-2812: Live Cockpit Standard Tab Swipe-Hint Banner Wrapping & 3-Column Sensor Tile Header Anti-Clipping (`ATT-10683`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2812`
- **System Requirement(s)**: Derived (SW-only — Compose cockpit legibility & localization refinement of `REQ-UI-367`, `REQ-UI-181`, and `REQ-UI-2810`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `StopTrackingCoachmarkBanner.kt`, `SensorFieldView.kt`, `values*/strings.xml` (all 9 locales)
- **Localization Parity**: `9-language parity (EN, DE, ES, FR, IT, JA, NL, PL, PT) for coachmark_stop_tracking_hint`
- **Rationale**: During live tracking on the `Standard` cockpit (`1080×2424`, `~360–411 dp`, German locale), the single-row `StopTrackingCoachmarkBanner` ellipsized its hint text mid-word (`"...auf den e..."`) next to `"Steuerung anzeigen"` and `×`, while `SensorFieldView` hard-clipped `"Steigung"` to `"Steigu"` next to `"5 s Ø"` inside the asymmetric `0.9f`-weight 3-column bottom row (`ATT-10683`).
- **Description**:
  1. *Non-Truncated Two-Row Swipe-Hint Coachmark Banner (`REQ-UI-2812.1`)*: `StopTrackingCoachmarkBanner` SHALL arrange the leading directional icon, wrapping hint text, and `>= 48.dp` dismiss button on the primary row while placing the `>= 48.dp` control-tab action button on a dedicated trailing action row so the full hint message renders without mid-word ellipsization on `360–411 dp` viewports across all 9 supported locales.
  2. *Concise 9-Locale Coachmark Copy (`REQ-UI-2812.2`)*: All 9 localized `coachmark_stop_tracking_hint` string resources (`EN, DE, ES, FR, IT, JA, NL, PL, PT`) SHALL convey the swipe-right / leftmost-tab pause-or-stop guidance concisely without decorative emojis so the banner remains compact and unclipped up to `130%` font scale.
  3. *Width-Adaptive Narrow-Tile Padding & Responsive Stacked Tile Header (`REQ-UI-2812.3`)*: `SensorFieldView` SHALL tighten horizontal content padding on narrow multi-column tiles (width `< 140.dp`, preserving standard `16.dp` horizontal padding on wider 1- and 2-column tiles) and lay out the sensor label and optional averaging/filter badge side-by-side (`SpaceBetween`) when both fit at full label width or stacked vertically when horizontal space is insufficient, avoiding hard mid-word clipping on 3-column tiles such as `Steigung` + `5 s Ø`.
  4. *Auto-Scaled Non-Clipping Sensor Label & Zero-Recomposition Preservation (`REQ-UI-2812.4`)*: `SensorFieldView` SHALL auto-scale oversized sensor labels cleanly within the single-pass layout phase (with `TextOverflow.Ellipsis` fallback instead of `TextOverflow.Clip`) without introducing `BoxWithConstraints` subcomposition or breaking `REQ-UI-2800.11`–`.14` 1-Hz recomposition skipping invariants.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the live `Standard` cockpit on a `360–411 dp` phone width in German (and all 9 locales), *When* `StopTrackingCoachmarkBanner` is displayed, *Then* its hint text wraps cleanly with zero visual overflow or mid-word ellipsis and both `"Steuerung anzeigen"` and the dismiss `×` button remain unclipped with `>= 48.dp` touch targets.
  • *Given* a 3-column row in `SensorGridScreen` containing `SLOPE` (`Steigung`, `colWeight = 0.9f`, `ViewSize.NORMAL`) with the `5 s Ø` averaging-window badge on `360–411 dp` phone widths, *When* rendered, *Then* `"Steigung"` and `"5 s Ø"` both render completely without hard mid-word clipping (`"Steigu"`), while 1-Hz clock/sensor ticks preserve `0` extra sibling-tile recompositions.

- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-367` (`ATT-3387`/`ATT-4456`), `REQ-UI-181`, and `REQ-UI-2810.10` targeting `StopTrackingCoachmarkBanner.kt`, `SensorFieldView.kt`, and 9-locale `strings.xml`.
  2. *Historical Origin & Commit Trace*: `141c1241` (`ATT-3387`) constrained `StopTrackingCoachmarkBanner` to a single row with `maxLines = 2, TextOverflow.Ellipsis` and `heightIn(max = 120.dp)`; `1bf4e7ce` (`ATT-10151`) enforced `>= 48.dp` touch targets; `826f5d80` (`ATT-10681`) removed `BoxWithConstraints` subcomposition and enforced `0` sibling recompositions per 1-Hz tick.
  3. *Root Reason for Existing Formulation*: Single-row coachmark layout assumed short English labels, and `SensorFieldView`'s fixed `16.dp` padding + single-line un-ellipsized header `Row` predated `V5.0` asymmetric 3-column `0.9f` `SLOPE` tiles with `5 s Ø` filter badges.
  4. *Preservation of Core Invariants*: Preserves zero-jump `Alignment.TopCenter` overlay placement, `>= 48.dp` touch targets, `tonalElevation = 0.dp` AMOLED contrast, DataStore/settled auto-acknowledgement (`REQ-UI-367.1`–`.8`), standard `16.dp` padding & side-by-side headers on 1-/2-column tiles, `Row(IntrinsicSize.Min)` height accuracy, and `ATT-10681` 1-Hz zero-recomposition guarantees.

---

### REQ-UI-2813: Power Meter Zero-Offset Calibration & Conditional Crank-Length UI (`EditDeviceDialog` & Cockpit `SensorSourceDialog`) (`ATT-6077`, `ATT-10992`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2813`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `PowerMeterCalibrationSection.kt`, `PowerMeterQuickCalibrationCard.kt`, `EditDeviceDialog.kt`, `EditDeviceViewModel.kt`, `SensorSourceDialog.kt`, `TrackingSensorStatusBar.kt`, `TrackingTabsScreen.kt`, `TrackingTabsViewModel.kt`, `values*/strings_devices.xml`
- **Localization Parity**: `9-language parity (EN, DE, ES, FR, IT, JA, NL, PL, PT) in values*/strings_devices.xml`
- **Rationale**: Cyclists need an accessible pre-ride 1-tap zero-offset calibration control in both the Bike Power sensor dialog and the Cockpit sensor status bar, plus crank-length configuration strictly when supported by the connected sensor so spider-based power meters (such as Team Zwatt Zpider) never expose non-functional crank-length controls and BLE power meters without `0x2A65` zero-offset support (such as `ZW73-59847` / `Sensitivus`) never expose non-functional calibration buttons (`ATT-6077`, `ATT-10992`, Epic `ATT-6075` / `ATT-5910`).
- **Description**:
  1. *Bike Power Sensor Dialog Calibration & Conditional Crank Length (`REQ-UI-2813.1`)*: `EditDeviceDialog` for `DeviceType.BIKE_POWER` SHALL gate `PowerMeterCalibrationSection` zero-offset controls (header, pre-ride instructions, and 1-tap button) on confirmed `snapshot.offsetCompensationSupported` and crank-length controls (`165.0..177.5 mm` presets plus `0.5 mm` validated custom input in `110.0..237.5 mm`, seeded from live hardware with DB fallback and persisted strictly on hardware `SUCCESS` without Save clobbering per `REQ-UI-2799.2`) on `CrankLengthSupport.SUPPORTED` — omitting the entire card shell when neither capability is supported (and omitting the leading divider when only crank length is supported), resolving disconnected/null snapshots from persisted `data.powerFeatures` (Bit 9 / Bit 19) or ANT+ protocol rather than hardcoding `offsetCompensationSupported = isConnected`, displaying a disabled button and connect hint only for supported disconnected power meters, and rendering live progress, signed offset confirmation (plus ANT+ Auto-Zero status), or a semantic error banner when connected.
  2. *Cockpit Sensor Bar Quick-Access Calibration Card (`REQ-UI-2813.2`)*: `SensorSourceDialog` opened for `SensorType.POWER` from the Cockpit sensor bar with an active connected `DeviceType.BIKE_POWER` source confirming zero-offset calibration support SHALL render an inline quick-access zero-offset calibration card with instructions, 1-tap calibration trigger, progress indicator, and offset/error feedback (and omit the card when zero-offset calibration is unsupported) while deferring calibration state collection inside the open dialog host so the always-visible `TrackingSensorStatusBar` maintains `0` recompositions per 1-Hz tick (`REQ-UI-2800.12`).
  3. *Material 3 Design-Guideline & 9-Language Localization Parity (`REQ-UI-2813.3`)*: All power-meter calibration and crank-length strings SHALL be localized across all 9 supported locales (`EN, DE, ES, FR, IT, JA, NL, PL, PT`) in `values*/strings_devices.xml` with indexed positional specifiers (`%1$d`, `%1$s`), zero decorative Unicode emojis, single-line non-wrapping action buttons on `360 dp` viewports up to `130%` font scale, and Light/Dark/AMOLED color-token parity.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `EditDeviceDialog` opened for a connected pedal power meter supporting zero-offset calibration and crank length, *When* the user calibrates or applies `172.5 mm`, *Then* calibration progress resolves to the reported signed offset (or semantic error banner) and crank length updates and persists cleanly; *When* opened for a spider power meter without crank-length support, *Then* the crank-length control is hidden while zero-offset calibration remains actionable; *When* opened for a BLE power meter without `offsetCompensationSupported`/`enhancedOffsetCompensationSupported` (connected or disconnected, e.g. `ZW73-59847`), *Then* the zero-offset calibration section/button is completely hidden with zero empty card shell.
  - *Given* the Cockpit top sensor bar with an active connected power meter, *When* the user taps the Power icon, *Then* `SensorSourceDialog` displays the inline quick-access zero-offset calibration card strictly when zero-offset calibration is supported and omits it otherwise, without triggering extra `TrackingSensorStatusBar` header recompositions during steady-state tracking.

---

### REQ-UI-2814: Dedicated ACWR Trend Chart, Optional 28d Chronic Overlay Toggle & On-Demand PMC/ACWR Info Dialog (`ATT-10870`, `ATT-10905`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2814`
- **System Requirement(s)**: Derived (SW-only — Compose UI & 9-locale string refinement of `REQ-UI-401.3`, `REQ-UI-2791`, and `REQ-UI-2792`)
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `PerformanceManagementChartCard.kt`, `AcwrTrendChartSection.kt`, `PmcAcwrInfoDialog.kt`, `AthleteMetricsPlotMath.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `SettingsDataStore.kt`, `SettingsSnapshot.kt`, `Color.kt`, `values*/strings_pmc.xml`
- **Localization Parity**: `9-language parity (EN, DE, ES, FR, IT, JA, NL, PL, PT) — trademark-free per REQ-UI-459`
- **Rationale**: A single point-in-time ACWR number hides trajectory across workload zones, while a persisted `28d` overlay toggle and hidden-by-default `(i)` explanation dialog help athletes understand Fitness (`42d`), Fatigue (`7d`), Form, ACWR (`7d/28d`), and *Building base* without cluttering the PMC header or crowding the 3-item PMC legend (`ATT-10870`, `ATT-10905`).
- **Description**:
  1. *Zone-Banded ACWR Trend Chart Synced to PMC Time Range (`REQ-UI-2814.1`)*: `PerformanceManagementChartCard` SHALL render a compact ACWR trend chart directly beneath `PerformanceManagementChartCanvas` whenever PMC plot points are non-empty, horizontally aligned to identical left/right plot bounds (`Rule 64`) and synced to `selectedPmcTimeRange` (`1M / 3M / 6M / 1J / Alle`), drawing 4 subtle horizontal semantic zone bands (`< 0.80` Tapering, `0.80–1.30` Sweet Spot green, `1.30–1.50` High Load orange, `> 1.50` Danger Zone red), locale-formatted Y-axis ticks (`0.8`, `1.3`, `1.5`, `2.0`), solid zone-colored line segments for active days (`chronicLoad28d >= 20.0`), and muted dashed line segments (`rawAcwr`) for *Building base* days (`chronicLoad28d < 20.0`).
  2. *Right-Aligned `28d` Chronic Overlay Toggle Placement & Persistence (`REQ-UI-2814.2`)*: The ACWR trend chart title row SHALL place a compact right-aligned `28d` toggle chip (defaulting to OFF on fresh installs and persisting the user's ON/OFF choice across app restarts) while keeping the PMC legend at 3 single-row items (`Fitness (42d)`, `Fatigue (7d)`, `Form (Balance)`).
  3. *Dashed `28d` Chronic Curve Overlay (`REQ-UI-2814.3`)*: Toggling the `28d` chip ON SHALL overlay the dashed `chronicLoad28d` curve in a centralized `TTColor` teal token on `PerformanceManagementChartCanvas` and include `chronicLoad28d` in PMC Y-axis bounds.
  4. *On-Demand `(i)` Explanation Sheet (`REQ-UI-2814.4`)*: `PerformanceManagementChartCard` SHALL place an `Icons.Default.Info` `IconButton` in its card header (modeled on `CardioPowerTrendsCard` -> `PowerHrDynamicsInfoDialog`) that opens a dismissible `AppModalBottomSheet` explaining Fitness (`42d`), Fatigue (`7d`), Form (`Balance`), Workload Ratio (`ACWR = 7d / 28d`) with its 4 semantic zones, *Building base* (`28d < 20`), and 7d Ramp Rate (`> +8.0/wk`).
  5. *9-Language Trademark-Free Localization & Color-Token Hygiene (`REQ-UI-2814.5`)*: All new UI strings SHALL be localized across all 9 supported locales (`EN, DE, ES, FR, IT, JA, NL, PL, PT`) without Peaksware trademarks (`REQ-UI-459`) or decorative emojis (`ATT-5400`), using centralized `TTColor` / `MaterialTheme.colorScheme` tokens (`ThemeColorCentralizationAuditTest`) with zero mid-word wrapping or clipping on `360 dp` `de` viewports.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* populated PMC history on the Fitness & Fatigue tab, *When* rendered or switched across `1M / 3M / 6M / 1J / Alle`, *Then* the ACWR trend chart appears below the PMC chart with 4 semantic zone bands, Y-axis ticks `0.8 / 1.3 / 1.5 / 2.0`, muted dashed curve during `chronicLoad28d < 20.0`, and solid zone-colored curve during `chronicLoad28d >= 20.0`.
  - *Given* a fresh install with no saved preference, *When* the PMC card opens on a `360 dp` phone viewport in German (`de`), *Then* the PMC legend stays 3 items and the `28d` chip in the ACWR title row defaults OFF.
  - *Given* the user toggles the `28d` chip ON (or OFF) and restarts the app, *When* *Fitness & Physiology -> Fitness & Ermüdung* is reopened, *Then* the `28d` chip restores the persisted ON (or OFF) state and immediately renders (or hides) the dashed teal `chronicLoad28d` curve on the PMC chart.
  - *Given* the PMC card header, *When* the user taps `(i)`, *Then* the localized explanation sheet opens and dismisses cleanly.

---

## 4. Legacy UI Decommissioning, Modular Architecture & System Hygiene
*Legacy Fragment/Activity/Dialog decommissioning, modular UI refactoring, and design-system architecture contracts.*

### REQ-UI-524: Official Google Drive and Health Connect Brand Vector Fidelity [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-524`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/res/drawable/ic_google_drive.xml`, `app/src/main/res/drawable/ic_health_connect.xml`
- **Rationale**: Defective third-party brand icons in the navigation drawer and backup/health settings undermine visual professionalism. Replacing `ic_google_drive.xml` with the official 2020+ 6-segment vector and `ic_health_connect.xml` with the official interlocking dual-loop vector restores authentic brand visual fidelity while ensuring high-contrast rendering across Light and Dark themes.
- **Description**:
  1. *Official Google Drive Brand Vector (`REQ-UI-524.1`)*: `app/src/main/res/drawable/ic_google_drive.xml` SHALL render the official 2020+ Google Drive triangle vector consisting of 6 distinct color paths (`#0066DA`, `#00AC47`, `#EA4335`, `#00832D`, `#2684FC`, `#FFBA00`), centered in a square 87.3x87.3 viewport (`translateY="4.65"`), eliminating broken polygonal gaps and unaligned segments.
  2. *Official Android Health Connect Brand Vector (`REQ-UI-524.2`)*: `app/src/main/res/drawable/ic_health_connect.xml` SHALL render the official Google Health Connect dual interlocking loop brand geometry: left loop in Dark Teal (`#003144`), right loop in Google Blue (`#4285F4`), and upper-right circular node in Google Blue (`#4285F4`).
  3. *Official Android Health Connect Brand Vector (`REQ-UI-524.3`)*: In both Light and Dark themes, the icon SHALL maintain clear contrast and legibility without disappearing on dark backgrounds.
  4. *Un-tinted Brand Icon Integration (`REQ-UI-524.4`)*: Both icons SHALL retain `tintIcon = false` in `AppNavigationDrawer.kt` and `Color.Unspecified` in Compose screens, displaying authentic multi-color brand palettes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `res/drawable/ic_google_drive.xml` rendered in the Navigation Drawer and Import/Backup screens,
• *When* displayed,
• *Then* it renders the official 6-segment Google Drive vector with a horizontal blue base and continuous segment boundaries.
• *Given* `res/drawable/ic_health_connect.xml` rendered in the Navigation Drawer and Health Connect dialog,
• *When* displayed in either Light or Dark mode,
• *Then* it renders the official interlocking dual-loop heart with upper-right blue dot with high contrast.

**Invariants**: Resource IDs `R.drawable.ic_google_drive` and `R.drawable.ic_health_connect` remain stable; zero changes to OAuth or Health Connect API logic.

---

### REQ-UI-2815: Modular Architecture, Compose/Canvas Perf Hygiene, Dead Island Excision & Behavioral UI Test Parity in `ui/{routes,clusters,segments,knownlocations,climbs}` (`ATT-10277`) [Verified]
- **Tests**: `TST-UI-2815`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `KnownLocationsScreen.kt`, `KnownLocationCard.kt`, `KnownLocationMergeDialogs.kt`, `EditKnownLocationDialog.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterHeatmapHeaderAndDashboard.kt`, `WorkoutClusterComponents.kt`, `WorkoutClusterMapThumbnail.kt`, `WorkoutClusterDialogs.kt`, `WorkoutClustersList.kt`, `WorkoutClusterTrendChartCard.kt`, `WorkoutClustersTabsScreen.kt`, `SegmentsTabsScreen.kt`, `RouteSelectorSheet.kt`, `RouteDetailSheet.kt`, `RouteOnMapScreen.kt`, `RouteTabbedScreen.kt`, `RoutesScreen.kt`, `RoutesViewModel.kt`, `RouteProximityRanker.kt`, `RouteSelectorViewModel.kt`, `WorkoutClustersViewModel.kt`, `SegmentDetailSheet.kt`, `ClimbDetailSheet.kt`, `LiveClimbSheet.kt`
- **Rationale**: Eliminates monolith complexity (`> 1,000` LoC), verbatim form duplication (`§1.1`), Compose/Canvas per-frame allocation and lifecycle collection traps (`§2.2`), zero-caller dead production islands (`§1.12`), silent empty-lambda switch hazards (`§1.2`), non-behavioral source-reading/reflection tests (`§5.4` / `REQ-PRO-132`), `@Tst` annotation gaps (`REQ-PRO-175.3`), and Detekt baseline debt (`ATT-10175` findings `G-10`..`G-13`).
- **Description**:
  1. *Monolith Decomposition & Form Deduplication (`REQ-UI-2815.1`)*: `KnownLocationsScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, and `WorkoutClusterComponents.kt` SHALL be decomposed into cohesive package-local sub-files each strictly below `1,000` LoC while preserving 100% existing user-visible behavior and public package APIs, with `EditKnownLocationDialog` hosting `EditKnownLocationSheetContent` directly to eliminate verbatim form duplication (`§1.1`).
  2. *Compose & Canvas Performance Hygiene (`REQ-UI-2815.2`)*: The target Compose screens SHALL eliminate hot-path allocation and collection traps (`§2.2`) by supplying stable `key = { it.id }` lambdas to `LazyColumn` `items(...)` in `WorkoutClustersList` and `UnclusteredWorkoutsList`, keying tap gestures via `pointerInput(Unit)` + `rememberUpdatedState` and hoisting reusable `Path`/`PathEffect`/`Stroke`/`Brush` allocations via `drawWithCache` in `WorkoutClusterTrendChartCard`, collecting all state flows via `collectAsStateWithLifecycle()` with hoisted filtering/sorting outside `HorizontalPager` in `WorkoutClustersTabsScreen`, and omitting composition-body `Log.i` in `SegmentsTabsScreen`.
  3. *Dead Island Excision & Non-No-Op Callback Integrity (`REQ-UI-2815.3`)*: The target 5 UI packages SHALL remove verified zero-caller production composables (`ActiveRouteBanner`, `WorkoutClusterDetails`, `ClimbDetailElevationProfile`, `ClimbHudMetric`) and zero-caller ViewModel/helper APIs (`RoutesViewModel.editingRoute/startEditing/stopEditing`, `RouteProximityRanker.rankRoutes`, `RouteSelectorViewModel.activateCandidate`, `WorkoutClustersViewModel.getStatsForCluster/getLinkedEquipmentSetCached/getStartLocationName`, `calculateRouteBounds`, `calculateSegmentBounds`) (`§1.12`), hide the `RouteDetailSheet`/`RouteOnMapScreen` selection switch whenever `onToggleSelection == null` (`§1.2`), and remove ignored unused parameters (`SegmentDetailSheet`, `RouteTabbedScreen.tuningConfig`, `EditKnownLocationDialog.onFetchDem`, `WorkoutClusterSummaryHeader.onHitCountClick`, `RouteOnMapScreen.isHighlighted`).
  4. *Behavioral Compose UI Test Modernization, `@Tst` Adoption & Detekt Burn-Down (`REQ-UI-2815.4`)*: The target 5 UI packages (`ui/{climbs,clusters,knownlocations,routes,segments}`) SHALL replace all `23` source-reading (`app/source-reading-baseline.txt`) and `24` reflection-only (`app/ui-reflection-baseline.txt`) test files with behavioral Robolectric `createComposeRule()` / JVM tests (including behavioral Compose UI tests in `ui/segments/` and `ui/climbs/`), annotate all `77` previously untagged test files with `@Tst(...)` (`app/tst-annotation-baseline.txt`), and burn down Detekt baseline debt with `0` new Detekt violations.

---

### REQ-UI-2816: Workout Laps, Stats & Shared UI Component Calculation, State-Safety & Gesture Hardening (`ATT-10260`) [Verified]
- **Tests**: `TST-UI-2816`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `DeleteLapConfirmationDialog.kt`, `StatsData.kt`, `StatsPeriodHelper.kt`, `LapEditBottomSheet.kt`, `MoveLapBoundaryOnMapSheet.kt`, `CreateLapOnMapSheet.kt`, `NumericIntervalFilterSection.kt`, `CardioPowerDynamicsRow.kt`, `FilterFormattingUtils.kt`, `WPrimeBatteryGaugeBar.kt`, `FastScrollbar.kt`, `SplitPaneDivider.kt`, `CollapsingAppBarNestedScrollConnection.kt`, `StravaActivitySection.kt`, `BackgroundReliabilityPromptCard.kt`
- **Rationale**: Remediates KW50 `ATT-10178` findings `G-07`, `G-08`, and `G-09` across shared UI components: ~10x wrong running lap pace previews, ascent formatted as distance, locale-dependent/unbounded stats period loops, lap sheet theme/window clobbering and silent save-on-cancel, stuck loading/submit locks and unscrollable clipping on map lap sheets, broken comma-decimal filter inputs in 7/9 locales, unchecked `NaN`/`Infinity` `.roundToInt()` crashes, negative Canvas `Size`, permanently hidden `FastScrollbar`, stale gesture closures, div-by-zero split math, unclamped collapsing header shrink, and wrapped `Context` activity unwrapping (`0` new strings).
- **Description**:
  1. *Lap Pace Preview, Stats Ascent Formatting & Bounded ISO Period Ranges (`REQ-UI-2816.1`)*: `DeleteLapConfirmationDialog`, `StatsData.fromDatabase`, and `StatsPeriodHelper.getDetailedStats` SHALL convert running lap preview speeds (`> 0.001 m/s`) via reciprocal `1.0 / speedAverageMps` before `PaceFormatter` (emitting `"--"` when `<= 0.001`), format `totalAscentM` with `AltitudeFormatter`, compute locale-independent ISO Monday-to-Sunday week ranges, and clamp `startYear` to `[2000, currentYear]`.
  2. *Lap Edit Sheet Theme/Cancel Safety & Map Lap Sheet Resilience (`REQ-UI-2816.2`)*: `LapEditBottomSheet`, `MoveLapBoundaryOnMapSheet`, and `CreateLapOnMapSheet` SHALL inherit the enclosing `MaterialTheme` without mutating host window bar colors, dispatch backdrop dismiss via `rememberUpdatedState`, retain unsaved multi-lap edits in memory without calling `onSaveLap` until explicit Save, rethrow `CancellationException` in map camera effects, guard `getCropSamplePoints` with `try/catch/finally` and `repository == null` handling, reset `isMoving`/`isSplitting` on failure, enable vertical scrolling in `MoveLapBoundaryOnMapSheet`, and return non-inverted `minIndex <= maxIndex` bounds on degenerate 1-sample adjacent laps.
  3. *Localized Filter Decimals, Finite Metric Guards, Reactive Units & Non-Negative Gauge Geometry (`REQ-UI-2816.3`)*: `NumericIntervalFilterSection`, `FilterFormattingUtils`, `CardioPowerDynamicsRow`, `WPrimeBatteryGaugeBar`, and `StravaActivitySection` SHALL parse comma and dot non-negative finite decimals while rejecting negative or non-finite input, guard `.roundToInt()` and formatting against `NaN`/`Infinity`/`multiplier <= 0.0`, read `TrainingApplication.getUnit()` reactively without unkeyed `remember {}`, clamp `WPrimeBatteryGaugeBar` capsule `Size` dimensions to `>= 0f` (skipping draw when `<= 0f`), and propagate `CancellationException` in `StravaActivitySection`.
  4. *FastScrollbar Resize/Drag/Range, SplitPane Math/Reset, CollapsingAppBar Re-Clamp & Activity Unwrapping (`REQ-UI-2816.4`)*: `FastScrollbar`, `SplitPaneDivider`/`SplitPaneMath`, `CollapsingAppBarNestedScrollConnection`, and `BackgroundReliabilityPromptCard` SHALL keep the `FastScrollbar` measurement box mounted across transient height shrinks while deriving visibility via `derivedStateOf`, coalescing drag scroll jobs, and reaching `1.0f` at list bottom (preserving the 4-arg `calculateScrollProgress` API), guard `SplitPaneMath` against `availableHeightPx <= 0f` or non-finite inputs while updating `onReset` via `rememberUpdatedState`, re-clamp `rawOffset`/`appBarOffset` when `appBarMaxHeight` shrinks, and unwrap `Context` via `context.findActivity()` in `shouldShowPermissionRationaleSafe` and `openAppPermissionSettings`.

---

### REQ-UI-2817: Equipment Off-Main-Thread Queries, Coroutine Concurrency Safety, Baseline Reset Confirmation, Name Validation & Matrix Conflict Hints (`ATT-10268`) [Verified]
- **Tests**: `TST-UI-2817`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `EquipmentViewModel.kt` (`StateFlow` hydration & leaf locks), `EquipmentTabsScreen.kt`, `WheelCircumferenceHistoryChart.kt`, `EditEquipmentDialog.kt`, `EquipmentSensorMatrixScreen.kt`, `strings_equipment.xml` (9 locales)
- **Localization Parity**: `Complete (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — equipment_tpms_reset_baseline_confirm_title, equipment_tpms_reset_baseline_confirm_message, equipment_name_required; reuses reset_defaults_dialog_confirm & Cancel)`
- **Rationale**: Remediates KW50 `ATT-10176` critical findings `G-01` and `G-02` across `ui/equipment/`: synchronous Main-Thread SQLite period stats and sport-type queries during taps/recomposition (`REQ-NFR-018`), unsynchronized multi-thread history load job cancellation/assignment races, hardcoded `Dispatchers.IO` and swallowed `CancellationException`/`Error` in `EquipmentViewModel`, unconfirmed destructive iTPMS baseline resets and dead chart rendering on unsaved new bikes, blank equipment name persistence, and missing Front/Rear wheel conflict hints in `EquipmentSensorMatrixScreen` / `EquipmentSportSensorMatrix`.
- **Description**:
  1. *Off-Main-Thread Detailed Stats & Cached Sport-Type Hydration (`REQ-UI-2817.1`)*: `EquipmentViewModel` and `EquipmentTabsScreen` SHALL offload equipment detailed period stats loading (`loadDetailedStats` / `dismissDetailedStats` backing `detailedStatsSheet`, cancelling on disposal) and bike/run sport-type list hydration (`bikeSportTypes` / `runSportTypes`, removing synchronous SQLite fallbacks in `bikeSensorsList` / `runSensorsList`) onto `ioDispatcher` via cached reactive observable state so zero SQLite queries execute on the Main Thread during taps or UI recomposition.
  2. *Synchronized History Job Ownership, Injected Dispatcher & Cancellation Propagation (`REQ-UI-2817.2`)*: `EquipmentViewModel` SHALL synchronize `observedHistoryEquipmentId`/`historyLoadJob` and `observedFootPodEquipmentId`/`footPodHistoryLoadJob` cancellation, generation tracking, and publication (including post-reset refresh) under dedicated leaf-only locks with SQLite reads off-lock, while dispatching `deleteEquipment()` onto injected `ioDispatcher` and catching `Exception` (never `Throwable`) with `CancellationException` rethrow in `checkGarageNudge()`.
  3. *Canonical Baseline Reset Confirmation & Unsaved-Bike Chart Guard (`REQ-UI-2817.3`)*: `WheelCircumferenceHistoryChart` and `EditEquipmentDialog` SHALL gate `WheelChartResetBaselineButton` behind a canonical Material 3 confirmation `AlertDialog` (`containerColor = MaterialTheme.colorScheme.surface`, `tonalElevation = 0.dp`, `AppDialogActions.DestructiveConfirmButton` with `reset_defaults_dialog_confirm`, neutral `Cancel`, localized 9-language title and message) while hiding the wheel circumference history/reset section whenever `item.id <= 0L` or `onResetBaseline == null`.
  4. *Non-Blank Trimmed Equipment Names & Matrix Wheel Conflict Hints (`REQ-UI-2817.4`)*: `EditEquipmentDialog`, `EquipmentViewModel`, `EquipmentSensorMatrixScreen`, and `EquipmentSportSensorMatrix` SHALL disable Save and display localized validation feedback (`equipment_name_required`) for blank/whitespace equipment names while trimming names on Save (with defensive ViewModel trim/non-blank guards) and computing/passing `conflictHints` via `computeWheelPositionConflictHints` when opening `WheelPositionSelectionDialog`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `EquipmentTabsScreen` with bikes/shoes and an open `EditEquipmentDialog` or stats tap, *When* recomposing or tapping a card's stats section, *Then* zero synchronous SQLite queries run on the Main Thread, `RichStatsSheet` opens asynchronously via `detailedStatsSheet`, and `dismissDetailedStats()` cancels in-flight loads cleanly.
  • *Given* concurrent Main-Thread `observeCircumferenceHistory`/`observeFootPodCalibrationHistory` switches and `ioDispatcher` refresh events, *When* a prior load finishes late, *Then* stale records never overwrite the active bike/shoe or cleared state; `deleteEquipment` runs on injected `ioDispatcher`, and `CancellationException` propagates out of `checkGarageNudge`.
  • *Given* a persisted bike vs. a brand-new unsaved bike (`id <= 0`), *When* opening `EditEquipmentDialog` or tapping `WheelChartResetBaselineButton` in `EditEquipmentDialog`/`EditDeviceDialog`, *Then* unsaved bikes hide the chart/reset section, while persisted bikes/sensors require confirming the canonical M3 `AlertDialog` before `onResetBaseline` runs (0 calls on Cancel).
  • *Given* blank/whitespace equipment names in `EditEquipmentDialog` or a bike with an occupied Front/Rear wheel sensor in `EquipmentSportSensorMatrix`/`EquipmentSensorMatrixScreen`, *When* editing or tapping another wheel sensor, *Then* Save stays disabled until non-blank text is entered (and trims whitespace on confirm), and `WheelPositionSelectionDialog` displays the localized swap conflict hint for the occupied slot.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-160` (`EquipmentViewModel` reactive loading), `REQ-SET-134` (`SportTypesRepository` refresh), `REQ-SEN-030.4`/`REQ-SEN-035`/`REQ-SEN-038.3` (wheel chart & conflict hints), `REQ-UI-2807` (canonical destructive dialogs), and `REQ-NFR-018` (off-main-thread I/O).
  2. *Historical Origin & Commit Trace*: `ATT-1309` (`REQ-UI-160`), `ATT-8445` (`REQ-SET-134`), `ATT-9320` (`REQ-SEN-035`), `ATT-9951` (`REQ-SEN-038.3`), `ATT-9799`/`ATT-9809` (`REQ-UI-2807`).
  3. *Root Reason for Existing Formulation*: Early synchronous ViewModel getters and single-tap reset predated Compose recomposition profiling and `§1.4` destructive confirmation standards; `computeWheelPositionConflictHints` was wired in `EditEquipmentDialog` (`ATT-9320`) without updating `EquipmentSensorMatrixScreen.kt`.
  4. *Preservation of Core Invariants*: Preserves `@JvmOverloads` `Application` reflection constructor, `REQ-SET-134` sport-type reactivity, `REQ-SEN-036.4`/`038.3` silent `-1.0` baseline reset without synthetic `2105 mm` rows, `REQ-SEN-040.5` `item.isBike` guard for `frameType == 0` bikes, `REQ-UI-2808` smartphone/HRM exclusion, and `0` DB schema migrations.

---

### REQ-UI-2818: `ui/athleteprofile` & `ui/hrv` Design Guideline Alignment: Dark/AMOLED Warning Cards, Single-Inset Scaffolds, Isolated Active-BPM Pulse, `AppModalBottomSheet` Metric Editor, `>= 48dp` Touch Targets, `safePainterResource` & 9-Locale/Locale-Guard Parity (`ATT-10266`) [Verified]
- **Tests**: `TST-UI-2818`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `ComposeLocaleUtils.kt`, `DateTimeUtils.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvHeaderComponents.kt`, `MorningHrvActionComponents.kt`, `MorningHrvSleepComponents.kt`, `MorningHrvContextComponents.kt`, `AthleteMetricEntrySheet.kt`, `AthleteProfileScreen.kt`, `AthleteMmpCurveCard.kt`, `CardioPowerTrendsCard.kt`, `MorningHrvHistoryEditDialog.kt`, `MorningWellnessTrendCard.kt`, `MorningWellnessTrendChart.kt`, `PerformanceManagementChartCard.kt`, `AcwrTrendChartSection.kt`, `strings_hrv.xml` (9 locales), `strings_athlete_thresholds.xml` (9 locales)
- **Localization Parity**: `Complete (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — hrv_history_metrics_summary_fmt, hrv_value_ms_fmt, hrv_value_bpm_fmt, hrv_value_placeholder_bpm, wellness_axis_hours_int_fmt, wellness_axis_hours_decimal_fmt, athlete_profile_unit_kj, athlete_profile_w_per_kg_value_fmt, athlete_profile_mmp_watts_compact_fmt, athlete_profile_value_with_unit_fmt, athlete_profile_date_button_fmt; reuses hrv_readiness_rhr_axis_unit, unit_watt, workout_mmp_watts_format, morning_hrv_posture_overnight_wearable)`
- **Rationale**: Remediates KW50 `ATT-10177` major UI/UX, accessibility, performance, and localization findings `G-09` through `G-12` across `ui/athleteprofile` and `ui/hrv` to enforce `design_guidelines.md` (`§1.4`, `§2.8`, `§4`, `§5.3`, `§5.4`, `§5.6`, `§5.8`) and `REQ-UI-312` across Light, Dark, and AMOLED themes and all 9 locales.
- **Description**:
  1. *Theme-Adaptive Warning Cards, Single Inset Application, Isolated Active-BPM Pulse & Extending Warning (`REQ-UI-2818.1`)*: `MorningHrvCheckScreen` and `MorningHrvHeaderComponents` SHALL render `ArtifactWarningCard` and `SmoothedSignalWarningCard` via `rememberPacingWarningPalette()` (Dark/AMOLED safe without altering `Color.kt`), omit duplicate `.navigationBarsPadding()` on top of `Scaffold` `innerPadding` in `ScrollableMorningHrvScaffoldBody` and `UnifiedPinnedMorningHrvScaffoldBody`, isolate heartbeat pulse `rememberInfiniteTransition()` strictly inside `PulsingHeartIcon` (`graphicsLayer`) during active measurement phases (`STABILIZING`/`MEASURING`/`EXTENDING`) with live HR (zero animation when idle/completed/no-sensor and zero parent-scope recomposition churn), and display `ArtifactWarningCard` during `MorningHrvPhase.EXTENDING` in `CompletedWarningsAndResult`.
  2. *`AppModalBottomSheet` Metric Editor, Safe Draft Key, Timezone-Safe UTC Date Conversion & System 12h/24h Clock (`REQ-UI-2818.2`)*: `AthleteMetricEntryDialog` and `SleepTimePickerBottomSheet` SHALL present the metric editor inside a scrollable `AppModalBottomSheet` (`§5.3`/`§5.8`) keying `textValue` and `selectedTimestampMs` on `(selectedMetric, initialCanonicalValue, initialTimestampMs, isImperial)`, converting local timestamps to/from Material 3 `DatePicker` UTC midnight millis via `DateTimeUtils` without `+/-1` day timezone shift, and honoring `DateFormat.is24HourFormat(LocalContext.current)` in `SleepTimePickerBottomSheet`.
  3. *`>= 48.dp` Accessible Touch Targets, `MorningRatingSegmentedRow` Ergonomics & `safePainterResource` (`REQ-UI-2818.3`)*: `AthleteMmpCurveCard`, `AthleteProfileScreen`, `CardioPowerTrendsCard`, `MorningHrvHistoryEditDialog`, `MorningHrvHeaderComponents`, `MorningHrvContextComponents`, and `PerformanceManagementChartCard` SHALL enforce `>= 48.dp` minimum hit targets on all remediated interactive buttons/pills (keeping `PinnedLiveHrvBar` height constant across all 5 phases), configure `MorningRatingSegmentedRow` with `icon = {}`, compact `contentPadding` (`§1.4`), and `>= 48.dp` height, and load `R.drawable.ic_cardio_load` via `safePainterResource` (`REQ-UI-312`).
  4. *Safe `locales` Guard, 9-Language Label/Unit Localization & `§2.8` Single-Line Button Text (`REQ-UI-2818.4`)*: All `ui/athleteprofile` and `ui/hrv` components SHALL resolve primary locale safely via `Configuration.safePrimaryLocale()` across all `9` `locales[0]` sites with `Locale.getDefault()` fallback, resolve all hardcoded English labels/units (`W`, `W/kg`, `kJ`, `bpm`, `ms`, `h`, `HR:`, `HrvPosture.OVERNIGHT_WEARABLE`) from 9-locale string resources (`values{,-de,-es,-fr,-it,-ja,-nl,-pl,-pt}`), and enforce `maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis` (`§2.8`) on all remediated action buttons.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `MorningHrvCheckContent` in Dark/AMOLED mode across `READY`, `MEASURING`, `EXTENDING`, and `COMPLETED` phases, *When* `highArtifactWarning` or `SMOOTHED_STREAM` is active, *Then* warning cards render Dark/AMOLED palette surfaces (never `#FFF3E0`), `EXTENDING` displays `ArtifactWarningCard`, scaffold bodies omit duplicate `.navigationBarsPadding()`, and heartbeat pulse animation runs strictly inside the active-BPM heart icon with zero parent recomposition churn when idle/completed/no-sensor.
  • *Given* `AthleteMetricEntryDialog` opened consecutively for two entries of the same metric or with CP/W' estimator enabled in positive/negative UTC offsets (`UTC-8`, `UTC+9`), *When* editing values or picking a calendar date in `DatePickerDialog`, *Then* the editor renders inside a scrollable `AppModalBottomSheet`, resets drafts cleanly per `(metric, value, timestamp)`, preserves the exact selected calendar day without `+/-1` day shift, and `SleepTimePickerBottomSheet` reflects `DateFormat.is24HourFormat(context)`.
  • *Given* the 6 target UI files (`AthleteMmpCurveCard`, `AthleteProfileScreen`, `CardioPowerTrendsCard`, `MorningHrvHistoryEditDialog`, `MorningHrvHeaderComponents`, `MorningHrvContextComponents`), *When* rendered at `360.dp` and `130%` font scale in `de`/`pl`, *Then* every remediated interactive button/pill exposes `>= 48.dp` hit target height/width, `MorningRatingSegmentedRow` displays clean unclipped `1..5` labels without checkmark icon compression, and `CardioPowerTrendsCard` uses `safePainterResource`.
  • *Given* an empty `LocaleList` configuration and all 9 locales (`values{,-de,-es,-fr,-it,-ja,-nl,-pl,-pt}`), *When* rendering HRV, Wellness, MMP, PMC, ACWR, and Athlete Profile components, *Then* zero `IndexOutOfBoundsException` crashes occur, `TranslationParityTest` passes `9/9` locales, `HrvPosture.OVERNIGHT_WEARABLE` resolves to its localized label, and all remediated buttons render single-line ellipsized text.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PER-032` / `REQ-HRV-040` / `REQ-HRV-055` (`MorningHrvCheckScreen` & sleep/wellness controls), `REQ-UI-312` (`safePainterResource`), `REQ-UI-391` / `REQ-UI-399` / `REQ-UI-495` (`AthleteProfileScreen` & metric entry), and `REQ-SET-138` / `REQ-SET-140` (`AthleteMmpCurveCard`).
  2. *Historical Origin & Commit Trace*: `ATT-10177` KW50 Dual-Vendor Code & Architecture Review (`ef2518b6`); post-audit layout-stability evolution in `ATT-10165`, `ATT-10325`, `ATT-10349`, `ATT-10448`.
  3. *Root Reason for Existing Formulation*: Early HRV/AthleteProfile components adopted static warning colors, centered `AlertDialog`, compact `24.dp`/`36.dp` icon buttons, and unguarded `locales[0]` reads prior to `ATT-10156`/`ATT-10151` Design Guideline alignment sweeps.
  4. *Preservation of Core Invariants*: Preserves `MorningHrvLayoutStabilityUiTest` (`0 dp` vertical shift across phases, constant pinned-bar height across all 5 phases, `resultBounds.top < 360.dp`, `wellnessBounds.top < 460.dp`), `AthleteProfileContractAndLocalizationTest` (`CompactSelectorPill` `3.dp` horizontal padding, `Locale.getDefault()` formatting, `IntrinsicSize.Min`, `WindowInsets.navigationBars`), and untouched `Color.kt` (`0` DB/schema changes).

### REQ-UI-2819: `ui/sportingjourney` & `ui/equipment` Design Guideline Alignment: `WheelPositionSelectionDialog` `AppModalBottomSheet`, `>= 48dp` Touch Targets, `safePainterResource`, `safePrimaryLocale`, `@Preview` Coverage & 9-Locale Units (`ATT-10271`) [Verified]
- **Tests**: `TST-UI-2819`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `WheelPositionSelectionDialog.kt`, `EquipmentTabsScreen.kt`, `EditEquipmentDialog.kt`, `EquipmentSensorMatrixScreen.kt`, `BikeTypeSelector.kt`, `WheelSensorGuidanceDialog.kt`, `WheelCircumferenceHistoryChart.kt`, `ComposeLocaleUtils.kt`, `SportingJourneyComponents.kt`, `SportingJourneyScreen.kt`, `SportingJourneyHeroSection.kt`, `SportingJourneyHomeTurfSection.kt`, `SportingJourneyInsightsSections.kt`, `SportingJourneyPhotoStrip.kt`, `SportingJourneyRacesAndEpicsSection.kt`, `SportingJourneyPhysiologySection.kt`, `SportingJourneyCardRenderer.kt`, `SportingJourneyShareSheet.kt`, `SportingJourneyTelemetrySection.kt`, `SportingJourneyElevationChart.kt`, `SportingJourneyCircadianChart.kt`, `SportingJourneyRhythmChart.kt`, `strings_equipment.xml` (9 locales), `strings_sporting_journey.xml` (9 locales)
- **Localization Parity**: `Complete (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — equipment_unit_mm, sporting_journey_unit_hours_fmt, sporting_journey_unit_ms_fmt, sporting_journey_unit_bpm_fmt, sporting_journey_unit_bpm_pair_fmt, sporting_journey_unit_watts_fmt, sporting_journey_unit_watts_pair_fmt, sporting_journey_unit_ef_power, sporting_journey_unit_ef_speed_metric, sporting_journey_unit_ef_speed_imperial)`
- **Rationale**: Remediates KW50 `ATT-10176` major Design Guideline, accessibility, crash-safety, preview, and localization findings `G-09` through `G-11` across `ui/equipment` and `ui/sportingjourney` to enforce `design_guidelines.md` (`§4`, `§5.3`, `§5.8`), `REQ-UI-312`, and `REQ-UI-2807` across Light, Dark, and AMOLED themes and all 9 locales.
- **Description**:
  1. *`AppModalBottomSheet` Wheel Position Selector & Single Dismiss (`REQ-UI-2819.1`)*: `WheelPositionSelectionDialog` SHALL render inside `AppModalBottomSheet` (`§5.3`/`§5.8`) with `AppDialogActions.DestructiveConfirmButton` (`REQ-UI-2807`) for Unlink, non-duplicate radio row interaction, and `onDismiss()` invoked strictly on cancel/dismiss rather than redundantly after `onSelectPosition()` or `onUnlink()`.
  2. *`EquipmentTabsScreen` Long-Name Ellipsis, Explicit Empty Icon & Shadowing Removal (`REQ-UI-2819.2`)*: `EquipmentTabsScreen` SHALL ellipsize long equipment names on a single line so `StravaOriginalLogo`, the `Retired` badge, and frame type remain visible, accept an explicit `@DrawableRes emptyIconRes` for empty states instead of localized string comparison, and name the card composable `EquipmentItemCard` to eliminate `EquipmentItem` data-class shadowing.
  3. *`EditEquipmentDialog` Sensor Linkability Delegation (`REQ-UI-2819.3`)*: `EditEquipmentDialog` SHALL delegate sensor linkability filtering to `DeviceDataRepository.supportsEquipmentLinking(null, deviceType)` while rejecting sensors with `deviceType == null`.
  4. *Accessible `>= 48.dp` Touch Targets (`REQ-UI-2819.4`)*: `matrix_guidance_button` in `EquipmentSensorMatrixScreen` (without overlapping the localized `Equipment` header) and `YearPill` in `SportingJourneyComponents` SHALL expose `>= 48.dp` accessible touch target bounds.
  5. *`safePainterResource` Drawable Safety (`REQ-UI-2819.5`)*: All `6` cited drawable loads across `ui/equipment` and `ui/sportingjourney` SHALL use `safePainterResource(...)` (`REQ-UI-312`).
  6. *`ConfigurationCompat` Empty-LocaleList Guard (`REQ-UI-2819.6`)*: All `16` primary-locale lookups across `11` `ui/sportingjourney` files SHALL resolve the active locale via `Configuration.safePrimaryLocale()` backed by `ConfigurationCompat.getLocales(this)[0] ?: Locale.getDefault()`.
  7. *Private `@Preview` Coverage (`REQ-UI-2819.7`)*: All `9` cited UI files lacking previews (`SportingJourneyComponents`, `SportingJourneyHeroSection`, `SportingJourneyHomeTurfSection`, `SportingJourneyInsightsSections`, `SportingJourneyPhotoStrip`, `SportingJourneyRacesAndEpicsSection`, `BikeTypeSelector`, `EquipmentSensorMatrixScreen`, `WheelSensorGuidanceDialog`) plus AMOLED/empty states on `WheelPositionSelectionDialog` and `EditEquipmentDialog` SHALL provide `private` `ATrainingTrackerTheme`-wrapped `@Preview` composables.
  8. *9-Language Localized Unit Strings (`REQ-UI-2819.8`)*: Hardcoded unit labels (`mm`, `ms`, `bpm`, `W`, `h`, `W/bpm`, `m/min/bpm`, `yd/min/bpm`) in `WheelCircumferenceHistoryChart`, `SportingJourneyPhysiologySection`, `SportingJourneyHeroSection`, and `SportingJourneyCardRenderer` SHALL resolve from 9-locale string resources (`values{,-de,-es,-fr,-it,-ja,-nl,-pl,-pt}`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `WheelPositionSelectionDialog` opened with `isLinked = true` and a Rear conflict hint, *When* the athlete taps Front/Rear, Unlink, or Cancel, *Then* it renders inside `AppModalBottomSheet` using `AppDialogActions.DestructiveConfirmButton` for Unlink, invokes `onDismiss` `0` times on Front/Rear/Unlink and `1` time on Cancel, and preserves all conflict hints and test tags.
  • *Given* an `EquipmentItemCard` with a long equipment name (`> 45` chars), `isStravaIdentical = true`, `isRetired = true`, and `frameType = 3`, *When* rendered at `360.dp`, *Then* `item.name` ellipsizes cleanly on 1 line while `StravaOriginalLogo`, `Retired`, and `Road` remain fully visible, `EquipmentList` displays the explicit `@DrawableRes` icon when empty, and `filterCompatibleSensors` excludes `deviceType == null` and `DeviceType.HRM`.
  • *Given* `EquipmentSportSensorMatrix` and `SportingJourneyFilters`, *When* rendered and measured via `createComposeRule()`, *Then* `matrix_guidance_button` and `YearPill` measure `>= 48.dp` touch target bounds, all `6` drawable loads use `safePainterResource`, and `Configuration.safePrimaryLocale()` falls back cleanly to `Locale.getDefault()` on empty `LocaleList` across all `16` `ui/sportingjourney` sites.
  • *Given* all `9` newly previewed UI files and all `9` supported locales (`values{,-de,-es,-fr,-it,-ja,-nl,-pl,-pt}`), *When* `DeadCodeEliminationContractTest`, `TranslationParityTest`, `SportingJourneyLocalizationContractTest`, and unit/Compose tests run, *Then* every `@Preview` is `private`, `TranslationParityTest` passes `9/9` locales, and localized unit labels (`mm`, `ms`, `bpm`, `W`, `h`, `W/bpm`, `m/min/bpm`, `yd/min/bpm`) render accurately across Metric/Imperial and locales.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-SEN-032` / `REQ-UI-2807` (`WheelPositionSelectionDialog`), `REQ-UI-492` / `REQ-UI-523` (`EquipmentTabsScreen`), `REQ-UI-256` / `REQ-UI-2808` (`EditEquipmentDialog` / `EquipmentSensorMatrixScreen`), `REQ-UI-312` (`safePainterResource`), and `REQ-SPT-005` / `REQ-SPT-009` (`SportingJourney*`).
  2. *Historical Origin & Commit Trace*: `ATT-10176` KW50 Dual-Vendor Code & Architecture Review (`92efb1c7`), incorporating `ATT-10268`, `ATT-10269`, `ATT-10270`, and `ATT-10266`'s shared `ComposeLocaleUtils.kt`.
  3. *Root Reason for Existing Formulation*: Early equipment/sportingjourney composables predated `ATT-5399` (`AppModalBottomSheet`), `ATT-9799`/`ATT-9809` (`DestructiveConfirmButton`), `ATT-10039` (`supportsEquipmentLinking`), and `ATT-10266` (`safePrimaryLocale()`).
  4. *Preservation of Core Invariants*: Preserves all `WheelPositionSelectionDialog` test tags and 4 production callers, `EquipmentSensorMatrixScreenTest` dimension constants (`STICKY_COLUMN_WIDTH = 184.dp`, `HEADER_ROW_HEIGHT = 60.dp`), `EditEquipmentDialogContractTest`, `EquipmentSensorsUiPolishContractTest`, `EquipmentCardSpacingContractTest`, pure-JVM formatter defaults (`"mm"`, `"W/bpm"`, `"m/min/bpm"`, `"yd/min/bpm"`), and single-row `YearPillStrip` ergonomics.

### REQ-UI-2821: TelemetryMetricGraph Polymorphic MetricChartSpec Registry, Monolith Decomposition, Chart Detekt Burn-Down & Behavioral Test Coverage (`ATT-10238`) [Verified]
- **Tests**: `TST-UI-2821`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `TelemetryMetricGraph.kt`, `MetricChartSpec.kt`, `TelemetryMetricGraphState.kt`, `TelemetryMetricGraphRenderer.kt`, `TelemetryMarginalZoneRenderer.kt`, `TelemetryZoneMath.kt`, `TelemetryChartCacheHelpers.kt`, `TelemetryMetricUtils.kt`, `TelemetryOverlayComponents.kt`, `app/detekt-baseline.xml`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Remediates KW50 `ATT-10183` Part A (`ATT-10238`, Epic `ATT-6033`): `TelemetryMetricGraph.kt` grew to 1,882 LoC with a 43-key `remember(...)`, 7 separate `when (metricType)` switches, duplicated portrait/landscape marginal zone bar loops, 146 Detekt baseline entries across the 5 telemetry chart files, and missing direct unit/Compose tests for `TelemetryChartCacheHelpers.kt` and `TelemetryOverlayComponents.kt`.
- **Description**:
  1. *Polymorphic `MetricChartSpec` Registry & Monolith Decomposition (`REQ-UI-2821.1`)*: `TelemetryMetricGraph.kt` SHALL dispatch all metric-specific Y-axis bounds, zone/form bands, threshold dashes, non-zoned histogram recoloring, fallback reference guidelines, intermediate axis-label eligibility, and fill baseline calculations through an exhaustive polymorphic `MetricChartSpec` registry covering all 16 `TelemetryMetricType` entries, decompose the 43-key `remember(...)` into cohesive immutable state holders (keeping `currentDistance` scrub state outside cache keys per `REQ-UI-2803.2`), unify portrait and landscape marginal zone bar rendering into a shared helper, and reduce `TelemetryMetricGraph.kt` cleanly below `1,000` LoC while preserving `TelemetryMetricGraph`, `AlignedMarginalZoneDistribution`, and `AlignedMarginalLinearDistribution` public entry points and the Canonical Physiological Zone Palette Invariant (`TTColor.Zone1..Zone6` verbatim across Light/Dark/AMOLED; `Zone7` Dark fallback only; `ATT-10831`).
  2. *Chart Detekt Debt Burn-Down (`REQ-UI-2821.2`)*: `TelemetryMetricGraph.kt`, `TelemetryZoneMath.kt`, `TelemetryChartCacheHelpers.kt`, `TelemetryMetricUtils.kt`, and `TelemetryOverlayComponents.kt` (plus any newly extracted chart files) SHALL pass `:app:detekt` with `0` weighted issues while burning down all `146` existing baseline entries across those 5 files in `app/detekt-baseline.xml` cleanly with zero new baseline entries.
  3. *Behavioral JVM/Compose Tests & `@Tst` Traceability (`REQ-UI-2821.3`)*: Direct behavioral JVM and Robolectric Compose UI test suites (`§5.4`, `REQ-PRO-132`, zero `Class.forName` reflection stubs or `File.readText()` source greps) annotated with `@Tst` SHALL verify the polymorphic `MetricChartSpec` registry across all 16 metrics, `TelemetryChartCacheHelpers` geometry/downsampling/overlay caching, and `TelemetryOverlayComponents` formatting/header/interactive dropdown behavior alongside all existing `ui/map/` tests.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `TelemetryMetricGraph.kt` after refactoring, *When* inspected and executed across all 16 `TelemetryMetricType` variants in Portrait and Landscape modes, *Then* all metric-specific branching dispatches through `MetricChartSpec`, portrait and landscape marginal zone bar rendering shares one unified helper, the 43-key `remember(...)` is decomposed into immutable state holders with zero scrub-triggered cache rebuilds, `TelemetryMetricGraph.kt` is `< 1,000` LoC, and `Z1..Z6` canonical zone colors match verbatim across Light, Dark, and AMOLED.
  • *Given* `app/detekt-baseline.xml` and the 5 target chart files, *When* `./gradlew :app:detekt` and `check_static_analysis_baselines.py --require-pmd` run, *Then* `:app:detekt` passes with `0` issues and all `146` baseline entries for those 5 files are burned down to `0` (strictly non-increasing baseline).
  • *Given* the new `MetricChartSpec`, `TelemetryChartCacheHelpers`, and `TelemetryOverlayComponents` test suites, *When* running `:app:testDebugUnitTest`, *Then* 100% of behavioral JVM/Compose tests and existing `ui/map/` tests pass alongside `SourceTextReadingAuditContractTest`, `UiReflectionOnlyTestAuditContractTest`, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest`.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-206`, `REQ-UI-251`, `REQ-UI-431`, `REQ-UI-2789`, `REQ-UI-2797`, `REQ-UI-2798`, and `REQ-UI-2803` without changing user-visible chart behavior.
  2. *Historical Origin & Commit Trace*: Incremental feature additions across `ATT-1740`, `ATT-2145`, `ATT-2147`, `ATT-8134`, `ATT-9164`, `ATT-9170`, `ATT-9969`, `ATT-10308`, `ATT-10831`.
  3. *Root Reason for Existing Formulation*: Rapid evolution from 3 metrics (`HR`/`Speed`/`Power`) to 16 metrics accumulated parallel `when (metricType)` switches and loose `remember(...)` keys inside a single composable.
  4. *Preservation of Core Invariants*: Preserves `ATT-10831` canonical `Z1..Z6` zone colors, `REQ-UI-2803.2` zero-allocation 60-Hz scrubbing cache, `Rule 64` 50dp/72-28 alignment, `Rule 69`/`70` histogram clamping, and `TelemetryMetricGraphKt` public composable signatures (`TelemetryMetricGraph`, `AlignedMarginalZoneDistribution`, `AlignedMarginalLinearDistribution`).

### REQ-UI-2822: Modular `ui/map/` Monolith Decomposition, Pure-Compose Snapshot Header Sharing, Dead Draw-Helper Excision & Non-Offline Detekt Burn-Down (`ATT-10950`) [Verified]
- **Tests**: `TST-UI-2822`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `MapDetailLayout.kt`, `MapDetailLayoutComponents.kt`, `MapDetailLowerContent.kt`, `ElevationProfile.kt`, `ElevationProfileMath.kt`, `ElevationProfileCanvasRenderer.kt`, `ElevationProfileComponents.kt`, `ElevationProfileDrawHelpers.kt`, `PathPreviewMap.kt`, `PathPreviewLiveLayers.kt`, `PathPreviewInspectionCanvas.kt`, `MapScreenWithTrack.kt`, `MapScreenOverlaysAndSheets.kt`, `ActivityCarriageSyncBar.kt`, `ActivityCarriageBarMath.kt`, `app/detekt-baseline.xml`, `tools/check_static_analysis_baselines.py`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Remediates KW50 `ATT-10183` Part B (`ATT-10950`, Epic `ATT-6033`): `MapDetailLayout.kt` (1,447 LoC), `ElevationProfile.kt` (1,393 LoC), `PathPreviewMap.kt` (1,230 LoC), and `MapScreenWithTrack.kt` (1,099 LoC) exceed 1,000 LoC; `MapDetailLayout` retains a 51-parameter legacy overload, a 36-field unpack bounce, 4 duplicated `pointerInput` resetters, and a `-10_000 px`/`zIndex(-1f)`/`AtomicBoolean`/`Channel.CONFLATED` offscreen header-capture hack; `ElevationProfileDrawHelpers.drawElevationSegmentsCoalesced` is dead in production; and non-offline `ui/map/` holds 566 Detekt baseline entries outside `TelemetryMetricGraph*`.
- **Description**:
  1. *`ui/map/` Monolith Decomposition (`REQ-UI-2822.1`)*: `MapDetailLayout.kt`, `ElevationProfile.kt`, `PathPreviewMap.kt`, and `MapScreenWithTrack.kt` SHALL each be decomposed cleanly below `1,000` LoC into cohesive `ui/map/` sibling modules while preserving public entry-point signatures, runtime behavior, and `*Kt` classpath classes (`MapDetailLayoutKt`, `ElevationProfileKt`, `PathPreviewMapKt`, `MapScreenWithTrackKt`).
  2. *Canonical Grouped `MapDetailLayout` & Shared Touch Reset (`REQ-UI-2822.2`)*: `MapDetailLayout.kt` SHALL expose the canonical grouped-model signature (`MapDetailDisplayOptions`, `MapDetailAnalyticsOptions`, `MapDetailInteractionCallbacks`) without the 51-parameter legacy overload or 36-field local unpack bounce, migrate all callers preserving exact flag defaults, and consolidate the 4 duplicated `pointerInput` touch-resetters into one shared modifier helper.
  3. *Pure-Compose Snapshot Header Capture (`REQ-UI-2822.3`)*: When `showHeader == false` and snapshot sharing is active, `MapDetailLayout` SHALL record `header()` via a dedicated pure-Compose behind-foreground snapshot slot occupying zero visible layout space, suppressing duplicate accessibility semantics and pointer events, recording purely without visible layer rendering, and synchronizing capture via bounded frame waits without offscreen pixel displacement or lock-free channel hacks.
  4. *Dead Elevation Draw-Helper Excision (`REQ-UI-2822.4`)*: `ElevationProfileDrawHelpers.kt` SHALL remove the unused `drawElevationSegmentsCoalesced` function superseded by `buildCachedElevationCurveGeometry` (`REQ-UI-2803.2`) while retaining live `ElevationSegment`, `CachedClimbDrawData`, `CachedClimbBadgePaints`, `precomputeClimbDrawData`, and `buildClimbBadgePaintCache`.
  5. *Non-Offline `ui/map/` Detekt Burn-Down & Ratchet (`REQ-UI-2822.5`)*: Refactored non-offline `ui/map/` monoliths and hotspot files (outside `TelemetryMetricGraph*`/`TelemetryZoneMath`/`TelemetryChartCacheHelpers` and `ui/map/offline/`) SHALL pass `:app:detekt` with `0` weighted issues while burning down their entries in `app/detekt-baseline.xml` with zero new entries and ratcheting `DEFAULT_DETEKT_CEILING` in `tools/check_static_analysis_baselines.py`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `MapDetailLayout.kt`, `ElevationProfile.kt`, `PathPreviewMap.kt`, and `MapScreenWithTrack.kt` after refactoring, *When* line counts and source structure are checked, *Then* each file is `< 1,000` LoC, `MapDetailLayout` has zero `-10_000 px`/`AtomicBoolean`/`Channel.CONFLATED` header-capture hack, zero 51-parameter legacy overload, zero copy-pasted `pointerInput` resetters, and `drawElevationSegmentsCoalesced` is removed.
  • *Given* `app/detekt-baseline.xml` and `tools/check_static_analysis_baselines.py`, *When* `./gradlew :app:detekt` and `check_static_analysis_baselines.py --require-pmd` execute, *Then* `:app:detekt` passes with `0` weighted issues, non-offline `ui/map/` Detekt entries are substantially burned down (0 residual entries in all 4 refactored monoliths and `ElevationProfileDrawHelpers.kt`) with zero new entries, and `DEFAULT_DETEKT_CEILING` is ratcheted downward.
  • *Given* `ui/map/` JVM/Compose test suites and live Map Detail + Elevation Profile rendering, *When* executed after refactoring, *Then* 100% of targeted tests pass and live visual inspection confirms zero rendering or interaction regressions.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-REV-015` (pure-Compose snapshot header isolation), `REQ-UI-2793` (`ElevationProfile` draw helpers), `REQ-UI-2803` (grouped `MapDetailLayout` & cached curve geometry), and `REQ-PRO-123` (Detekt baseline ratchet).
  2. *Historical Origin & Commit Trace*: `ba5e86e4` (`ATT-9168`), `16fa2114` (`ATT-10235`), `ATT-6037`, `ATT-8134`.
  3. *Root Reason for Existing Formulation*: `ATT-9168` and `ATT-10235` kept snapshot header recording invisible, non-interactive, and pure during `drawWithContent`; `ATT-8134` migrated `ElevationProfile` rendering to `drawWithCache` (`buildCachedElevationCurveGeometry`) leaving `drawElevationSegmentsCoalesced` uncalled in production.
  4. *Preservation of Core Invariants*: Preserves all 5 `MapDetailLayoutOffscreenHeaderUiTest` invariants (idle omission, semantics suppression, clipped-container positive capture, transparent-foreground click isolation, consecutive snapshot purity), `Rule 64` 50dp/72-28 alignment, `Design Guidelines §2.3` adaptive height, `MapDetailLayout` default flag parity across all 7 production callers, and `MapPeekSelection.Saver` serialization.

---

### REQ-UI-2820: `ui/components`, `common` & `shell` Design Guideline Alignment: Theme Centralization, Single Insets, `AppModalBottomSheet`/`ExposedDropdownMenuBox`, 9-Locale i18n, Emoji Removal, `safePainterResource` (15 Files), Single-Line Guards & 48dp Touch Targets (`ATT-10261`) [Verified]
- **Tests**: `TST-UI-2820`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `AppNavigationDrawer.kt`, `ATrainingTrackerApp.kt`, `Color.kt`, `SafePainterResource.kt`, `Theme.kt`, `LapEditBottomSheet.kt`, `TipsGuideScreen.kt`, `PermissionOnboardingSheet.kt`, `EntityDetailSheetScaffold.kt`, `RichStatsSheet.kt`, `AppModalBottomSheet.kt`, `DropdownSelector.kt`, `WorkoutDiagnosticBottomSheet.kt`, `StravaActivitySection.kt`, `PoweredByStrava.kt`, `FilterFormattingUtils.kt`, `ExportStatusGroupData.kt`, `ExportStatusGroup.kt`, `AppDialogActions.kt`, `FilterBottomSheetScaffold.kt`, `AntAlertDialogs.kt`, `DeleteLapConfirmationDialog.kt`, `AppTableHeader.kt`, `WorkoutExtrema.kt`, `GlobalTelemetryZoomToolbar.kt`, `WorkoutLaps.kt`, `SplitPaneDivider.kt`, `BackgroundReliabilityPromptCard.kt`, `WorkoutHeader.kt`, `RouteSelectionButton.kt`, `RemovableFilterChip.kt`, `FilterSearchField.kt`, `MetricItem.kt`, `EmptyStatePlaceholder.kt`, `ConnectWithStravaButton.kt`, `WorkoutDescription.kt`, `WorkoutDetails.kt`, `MoveLapBoundaryOnMapSheet.kt`, `CreateLapOnMapSheet.kt`, `WorkoutFilterBottomSheet.kt`, `RouteFilterBottomSheet.kt`, `ClusterFilterBottomSheet.kt`, `strings.xml` (9 locales), `strings_filters.xml` (9 locales), `strings_export.xml` (9 locales)
- **Localization Parity**: `Verified (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — TranslationParityTest 12/12 PASS; added workout_diagnostic_no_email_app, accessibility_state_expanded, accessibility_state_collapsed, filter_remove_chip_desc, filter_unit_km, filter_unit_mi, filter_unit_m, filter_unit_ft, strava_kom_short, strava_rank_format, strava_pr_rank_format, strava_powered_by; reuses close, clear)`
- **Rationale**: Remediates KW50 `ATT-10178` major Design Guideline, theme centralization, edge-to-edge inset, 9-locale localization, emoji removal (`ATT-5400`), `safePainterResource` (`REQ-UI-312`), single-line button overflow (`§1.4`/`§2.8`), and `>= 48.dp` accessibility findings `G-10` through `G-13` across `ui/components`, `ui/common`, `ui/theme`, `ui/navigation`, `ui/onboarding`, `ui/help`, `ui/dialogs`, and `ui/ant`.
- **Description**:
  1. *Theme Centralization, Single Drawer Status-Bar Inset, Config-Keyed `safePainterResource` & Nested-Theme Window Restoration (`REQ-UI-2820.1`, G-10)*: The core shell and theme layer SHALL centralize colors onto Compose theme tokens (`AppNavigationDrawer.kt` using `LightPrimary` and `MaterialTheme.colorScheme.primary`/`onSurface` with zero XML `colorResource(...)` calls; `LapEditBottomSheet.kt` using `MaterialTheme.colorScheme.scrim` and `TTColor.LightMapCanvas`; `getBatterySnackbarColors` in `Color.kt` and `PoweredByStrava.kt` deriving dark-surface mode from `MaterialTheme.colorScheme.surface.luminance() < 0.5f` so Dark/AMOLED surfaces use white `"POWERED BY STRAVA"` branding while preserving canonical `TTColor.Zone1..Zone6` verbatim per `Rule 8.5`), apply `statusBarHeight` once on `DrawerHeader` by zeroing `ModalDrawerSheet` window insets in `ATrainingTrackerApp.kt`, key `SafePainterResource.kt` and `DrawerItemView` drawable caches on `LocalConfiguration.current`, and snapshot/restore Activity window bar colors and light-bar flags on `ATrainingTrackerTheme` disposal in `Theme.kt`.
  2. *Edge-to-Edge Inset Hygiene, Sheet Standardization & M3 `ExposedDropdownMenuBox` (`REQ-UI-2820.2`, G-11)*: Shared screens, sheets, and selectors SHALL enforce single non-clipping edge-to-edge insets (`TipsGuideScreen.kt` applying top/horizontal `Scaffold` padding before scrolling and bottom inset clearance inside the scrollable column; `PermissionOnboardingSheet.kt` standardizing its modal sheet with `BottomSheetDesign` and `MinimumDragHandle` and applying navigation-bar and IME inset clearance after scrolling inside `PermissionOnboardingContent` while staying `< 400` lines and preserving `ATT-10682` deduplicated copy; `EntityDetailSheetScaffold.kt` applying navigation-bar inset clearance), migrate `RichStatsSheet.kt` onto `AppModalBottomSheet(scrollable = false)`, constrain non-scrollable `AppModalBottomSheet.kt` content height whenever `actions != null` so bottom actions stay visible, and migrate `DropdownSelector.kt` to Material 3 `ExposedDropdownMenuBox` (`§1.3`/`§5.19`).
  3. *9-Locale Localization, Emoji Removal (`ATT-5400`), `safePainterResource` Across All 15 Files (`REQ-UI-312`) & Single-Line Overflow Guards (`REQ-UI-2820.3`, G-12)*: Remediated UI components SHALL resolve all remaining user-visible strings from 9-locale resources (`WorkoutDiagnosticBottomSheet`, `StravaActivitySection`, `PoweredByStrava`, and `FilterFormattingUtils` localized unit/preset/locale-formatted helpers wired into all 4 filter sheets while keeping pure-JVM helpers intact), replace decorative inline emojis (`"✅"`, `"🥇"`, `"🥈"`, `"🥉"`) in `ExportStatusGroupData`/`ExportStatusGroup` and `StravaActivitySection` with Material vector icons (`CheckCircle`, tinted `WorkspacePremium`), migrate all `15` cited production files (`30` call sites) from raw `painterResource(...)` to `safePainterResource(...)`, and enforce single-line ellipsizing (`maxLines = 1`, `softWrap = false`, `TextOverflow.Ellipsis`, plus `icon = {}` on `DeleteLapConfirmationDialog` `SegmentedButton`s) across `AppDialogActions`, `FilterBottomSheetScaffold`, `LapEditBottomSheet`, `AntAlertDialogs`, `DeleteLapConfirmationDialog`, `AppTableHeader`, and `WorkoutExtrema`.
  4. *`>= 48.dp` Accessible Touch Targets, Semantic `contentDescription`s & Drawer Accordion State Semantics (`REQ-UI-2820.4`, G-13)*: Interactive shared controls SHALL expose `>= 48.dp` minimum touch targets across all `7` remediated components (`GlobalTelemetryZoomToolbar`, `WorkoutLaps`, `SplitPaneDivider`, `BackgroundReliabilityPromptCard`, `WorkoutDiagnosticBottomSheet`, `WorkoutHeader`, `RouteSelectionButton`), replace misused `R.string.Cancel` `contentDescription`s on Close/Clear/Remove icons with semantic 9-locale descriptions (`R.string.close`, `R.string.clear`, `R.string.filter_remove_chip_desc`) across all `5` components (`AppModalBottomSheet`, `EntityDetailSheetScaffold`, `FilterBottomSheetScaffold`, `FilterSearchField`, `RemovableFilterChip`), and expose localized `stateDescription` (`Expanded`/`Collapsed`) plus `Role.Button` accessibility semantics on collapsible `DrawerGroupView` headers in `AppNavigationDrawer.kt`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* Light, Dark, and AMOLED themes, *When* rendering `AppNavigationDrawer`, `getBatterySnackbarColors`, `safePainterResource`, `LapEditBottomSheet`, and nested `ATrainingTrackerTheme`, *Then* zero XML `colorResource` or raw `Color.Black`/`Color.White` tokens are used, `ModalDrawerSheet` does not double-apply status-bar insets, `getBatterySnackbarColors` follows `surface.luminance() < 0.5f` on forced-dark AMOLED, `safePainterResource` reloads on `LocalConfiguration` change, and nested `ATrainingTrackerTheme` restores host window bar colors on disposal.
  • *Given* `TipsGuideScreen`, `PermissionOnboardingSheet`, `EntityDetailSheetScaffold`, `RichStatsSheet`, `AppModalBottomSheet(scrollable = false, actions != null)`, and `DropdownSelector`, *When* rendered with system navigation bar insets and interactive actions, *Then* insets are applied once without clipping, `RichStatsSheet` renders in `AppModalBottomSheet`, `AppModalBottomSheet` keeps `actions` visible below bounded non-scrollable content, and `DropdownSelector` opens via M3 `ExposedDropdownMenuBox`.
  • *Given* all 9 supported locales (`values{,-de,-es,-fr,-it,-ja,-nl,-pl,-pt}`) and `360.dp`/`130%` DE/PL stress viewports, *When* running `TranslationParityTest` and rendering remediated dialogs/sheets/sections, *Then* zero hardcoded English UI strings or inline Unicode emojis remain, all 15 files load drawables via `safePainterResource`, and all remediated buttons/segmented buttons/table headers enforce single-line ellipsizing without mid-word wrapping.
  • *Given* the 7 touch-target components, 5 close/clear/remove icons, and collapsible `DrawerGroupView`, *When* measured via `createComposeRule()`, *Then* every remediated control measures `>= 48.dp` touch target bounds, every Close/Clear/Remove icon exposes its semantic localized `contentDescription` (never `R.string.Cancel`), and `DrawerGroupView` toggles its localized `stateDescription` between Expanded and Collapsed.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-123`/`REQ-UI-397`/`REQ-UI-496` (`AppNavigationDrawer`), `REQ-UI-356` (`getBatterySnackbarColors`), `REQ-UI-312` (`safePainterResource`), `REQ-UI-432` (`TipsGuideScreen`), `REQ-PRI-007` (`PermissionOnboardingSheet`), `REQ-UI-333` (`EntityDetailSheetScaffold`), `REQ-UI-149`/`REQ-UI-150` (`AppModalBottomSheet`/`AppDialogActions`), `REQ-UI-407` (`ExportStatusGroupData`), `REQ-UI-508` (`FilterFormattingUtils`), `REQ-UI-223` (`SplitPaneDivider`), `REQ-UI-225` (`GlobalTelemetryZoomToolbar`), `REQ-UI-2786`/`REQ-UI-433.2` (`WorkoutHeader`), and `REQ-UI-279` (`RouteSelectionButton`).
  2. *Historical Origin & Commit Trace*: `ATT-10178` KW50 Dual-Vendor Code & Architecture Review (`d202c297`), accounting for post-audit merges `ATT-10258`, `ATT-10259`, `ATT-10260`, `ATT-10636`, `ATT-10682`, `ATT-10266`, and `ATT-10271`.
  3. *Root Reason for Existing Formulation*: Shared core components evolved across multiple legacy XML-to-Compose migrations before `ATT-5399` (`AppModalBottomSheet`), `ATT-5400` (emoji ban), `ATT-9743` (`Rule 8.5` stress-locale audit), and WCAG 48dp touch-target standardization (`ATT-10151`/`ATT-10156`/`ATT-10266`/`ATT-10271`).
  4. *Preservation of Core Invariants*: Preserves `DrawerHeader` height/padding & Rule 72 `46.dp`/`1.81f` icon invariants (`AppNavigationDrawerContractTest`), `DrawerItemView` `ColorFilter.tint` & exception guards (`AppNavigationDrawerTest`), `PermissionOnboardingSheet` `< 400` lines (`PermissionOnboardingSheetContractTest`), canonical `TTColor.Zone1..Zone6` (`Rule 8.5`), `FilterFormattingUtils` pure-JVM helpers (`FilterFormattingUtilsTest`), and all public composable signatures/test tags (`0` DB/schema changes).

---

### REQ-UI-2823: Behavioral Compose & JVM Test Modernization for 20 `ui/map/` ElevationProfile & TelemetryMetricGraph Suites + Draw/Overlay Helper Tests (`ATT-10948`) [Verified]
- **Tests**: `TST-UI-2823`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `app/ui-reflection-baseline.txt`, `ElevationProfileClearanceContractTest.kt`, `ElevationProfileClimbBadgeClippingTest.kt`, `ElevationProfileClimbSpanContractTest.kt`, `ElevationProfileContractTest.kt`, `ElevationProfileEmptyStateContractTest.kt`, `ElevationProfileGestureContractTest.kt`, `ElevationProfileGestureTest.kt`, `ElevationProfileHistogramAlignmentContractTest.kt`, `ElevationProfileLayoutTest.kt`, `ElevationProfileSmoothingContractTest.kt`, `ScrubbingBadgeZoneColorContractTest.kt`, `TelemetryMetricGraphGestureTest.kt`, `TelemetryMetricGraphGesturesContractTest.kt`, `TelemetryMetricGraphLandscapeAlignmentTest.kt`, `TelemetryMetricGraphLandscapeContractTest.kt`, `TelemetryMetricGraphMarginalBarsContractTest.kt`, `TelemetryMetricGraphTest.kt`, `TelemetryMetricGraphTracklessScrubbingTest.kt`, `TelemetryMetricGraphZoneTest.kt`, `TracklessAftermathVisualContractTest.kt`, `ElevationProfileDrawHelpersTest.kt`, `ElevationProfileOverlayComponentsTest.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Split Part D1 of `ATT-10238` (`ATT-10183` G-26, Epic `ATT-6033`): `app/ui-reflection-baseline.txt` grandfathers `41` pure-reflection (`Class.forName("...Kt")` without `createComposeRule()`) test files under `ui/map/` violating `docs/coding_standards.md §5.4` & `REQ-PRO-132`. Modernizing the `20` chart & elevation-profile test files plus adding direct unit/Compose coverage for `ElevationProfileDrawHelpers.kt` and `ElevationProfileOverlayComponents.kt` replaces existence stubs with genuine behavioral assertions and `@Tst` traceability.
- **Description**:
  1. *Behavioral `ElevationProfile` Test Remediation (`REQ-UI-2823.1`)*: The `10` reflection-only `ElevationProfile*` test files (`ElevationProfileClearanceContractTest`, `ElevationProfileClimbBadgeClippingTest`, `ElevationProfileClimbSpanContractTest`, `ElevationProfileContractTest`, `ElevationProfileEmptyStateContractTest`, `ElevationProfileGestureContractTest`, `ElevationProfileGestureTest`, `ElevationProfileHistogramAlignmentContractTest`, `ElevationProfileLayoutTest`, `ElevationProfileSmoothingContractTest`) SHALL execute genuine Robolectric `createComposeRule()` & behavioral JVM assertions covering layout bounds, climb span/badge clearance, empty state rendering, directional gestures, smoothing, and histogram gating with zero `Class.forName("...Kt")` stubs, zero `File.readText()` source greps, and zero tautological assertions.
  2. *Behavioral `TelemetryMetricGraph`, `ScrubbingTelemetryBadge` & Trackless Aftermath Remediation (`REQ-UI-2823.2`)*: The `10` reflection-only `TelemetryMetricGraph*` / `ScrubbingBadge*` / `TracklessAftermath*` test files (`ScrubbingBadgeZoneColorContractTest`, `TelemetryMetricGraphGestureTest`, `TelemetryMetricGraphGesturesContractTest`, `TelemetryMetricGraphLandscapeAlignmentTest`, `TelemetryMetricGraphLandscapeContractTest`, `TelemetryMetricGraphMarginalBarsContractTest`, `TelemetryMetricGraphTest`, `TelemetryMetricGraphTracklessScrubbingTest`, `TelemetryMetricGraphZoneTest`, `TracklessAftermathVisualContractTest`) SHALL execute genuine Robolectric `createComposeRule()` & behavioral JVM assertions covering annotated zone badge colors, portrait/landscape 72%/28% alignment, marginal bars, gesture gating, trackless time-domain scrubbing, and `MapDetailLayout` trackless aftermath rendering with zero `Class.forName("...Kt")` stubs, zero `File.readText()` source greps, and zero tautological assertions.
  3. *Baseline Ratchet & `@Tst` Traceability (`REQ-UI-2823.3`)*: All `20` remediated test file entries SHALL be removed from `app/ui-reflection-baseline.txt` and `app/tst-annotation-baseline.txt` with `@Tst(...)` annotations across all `22` suites, passing `UiReflectionOnlyTestAuditContractTest`, `SourceTextReadingAuditContractTest`, `StaticTestHygieneContractTest`, and `:app:detekt`.
  4. *Dedicated Untested Production Helper Coverage (`REQ-UI-2823.4`)*: Dedicated behavioral unit and Compose test suites SHALL verify `ElevationProfileDrawHelpers.kt` (`ElevationProfileDrawHelpersTest.kt`) and `ElevationProfileOverlayComponents.kt` (`ElevationProfileOverlayComponentsTest.kt`) with `@Tst(...)` traceability annotations.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the `20` remediated `ui/map/` test files and `app/ui-reflection-baseline.txt`, *When* `UiReflectionOnlyTestAuditContractTest` and `SourceTextReadingAuditContractTest` run, *Then* all `20` entries are removed from `app/ui-reflection-baseline.txt` and both audit contracts pass with zero new violations.
  • *Given* `ElevationProfileDrawHelpersTest.kt`, `ElevationProfileOverlayComponentsTest.kt`, and all `20` modernized test suites, *When* executed under `:app:testPlayDebugUnitTest --rerun`, *Then* every test asserts genuine behavioral outputs, carries `@Tst(...)` annotations, and passes 100% with `:app:detekt` reporting zero issues.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-132` (`ATT-8198`, `ATT-9179`, `ATT-10515`) and `REQ-TST-002` (`ATT-4028`) across `app/ui-reflection-baseline.txt` (`ui/map/` batch 1 of 2).
  2. *Historical Origin & Commit Trace*: `REQ-PRO-049` (`ATT-6564`–`ATT-6569`) introduced `Class.forName("...Kt")` replacements for source-grep tests; `ATT-8198` established `app/ui-reflection-baseline.txt` to ratify monotonic burn-down toward `createComposeRule()`.
  3. *Root Reason for Existing Formulation*: Preserved legacy file existence checks while awaiting behavioral Compose UI migration; `ElevationProfileGradeColorTest` (`ATT-9179`) demonstrated the target pattern.
  4. *Preservation of Core Invariants*: All existing pure math/domain/localization assertions (`ElevationProfileZoomMath`, `TelemetryMetricUtils`, `TelemetryZoneMath`, `LocalizationTestCache`, `linearBins` domain clamping) remain intact alongside real `createComposeRule()` UI assertions; remaining `21` `MapDetailLayout`/map-layer baseline entries stay untouched for Split Part D2.

---

### REQ-UI-2824: Behavioral Compose & JVM Test Modernization for Remaining 21 `ui/map/` MapDetailLayout & Map-Layer Suites, Untested Layer Coverage & Kover Critical Subsystem Gating (`ATT-10947`) [Verified]
- **Tests**: `TST-UI-2824`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `app/ui-reflection-baseline.txt`, `app/tst-annotation-baseline.txt`, `tools/generate_test_evidence.py`, `tools/test_generate_test_evidence.py`, `MapDetailLayoutCollapsingHeaderContractTest.kt`, `MapDetailLayoutDynamicViewportContractTest.kt`, `MapDetailLayoutMetadataSlotContractTest.kt`, `MapDetailLayoutNavigationBarsPaddingTest.kt`, `MapDetailLayoutScrubSynchronizationTest.kt`, `MapDetailLayoutScrubbingBadgeContractTest.kt`, `MapDetailLayoutSheetChromeContractTest.kt`, `MapDetailLayoutTest.kt`, `MapDetailLayoutZoomContractTest.kt`, `DarkMapAntiFlashOverlayTest.kt`, `FavoriteLocationSheetContractTest.kt`, `FollowMePaddingContractTest.kt`, `FollowMeUnifiedAnchorContractTest.kt`, `GeneralMapLayersContractTest.kt`, `MapBehaviorsTest.kt`, `MapPolylineMemoryStabilityTest.kt`, `MapPreviewLiteModeTest.kt`, `MapScreenWithTrackTest.kt`, `SplitPaneDividerVisualContractTest.kt`, `TrackOnMapScreenMetadataRoutingContractTest.kt`, `WaypointBadgeMarkerTest.kt`, `WorkoutPauseMapLayerTest.kt`, `WorkoutMapLayerModelsTest.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Split Part D2 of `ATT-10238` (`ATT-10183` G-26, Epic `ATT-6033`): after `ATT-10948` remediated `20` chart suites, `app/ui-reflection-baseline.txt` still grandfathers `21` pure-reflection (`Class.forName("...Kt")` without `createComposeRule()`) test files under `ui/map/` violating `docs/coding_standards.md §5.4` & `REQ-PRO-132`. Replacing these `21` stubs, covering the final `2` untested `ui/map/` production files (`WorkoutPauseMapLayer.kt`, `WorkoutMapLayerModels.kt`), and registering `com.atrainingtracker.trainingtracker.ui.map` in Kover `CRITICAL_SUBSYSTEMS` closes the `ui/map/` reflection backlog (`0` `ui/map/` baseline entries) and enforces ongoing coverage governance.
- **Description**:
  1. *Behavioral `MapDetailLayout*` Remediation (`REQ-UI-2824.1`)*: The `9` reflection-only `MapDetailLayout*` test files (`MapDetailLayoutCollapsingHeaderContractTest`, `MapDetailLayoutDynamicViewportContractTest`, `MapDetailLayoutMetadataSlotContractTest`, `MapDetailLayoutNavigationBarsPaddingTest`, `MapDetailLayoutScrubSynchronizationTest`, `MapDetailLayoutScrubbingBadgeContractTest`, `MapDetailLayoutSheetChromeContractTest`, `MapDetailLayoutTest`, `MapDetailLayoutZoomContractTest`) SHALL execute genuine Robolectric `v2.createComposeRule()` & behavioral JVM assertions covering collapsing header clearance, scrollable vs. intrinsic lower viewports, metadata slotting, navigation-bar padding, scrub synchronization, floating scrubbing badge pinning, `isBottomSheet` chrome gating, zoom toolbar gating, and split-pane layout with zero `Class.forName("...Kt")` stubs, zero `File.readText()` source greps, and zero tautological assertions.
  2. *Behavioral Map-Layer, Behavior & Screen Remediation (`REQ-UI-2824.2`)*: The `12` reflection-only map-layer, behavior, and screen test files (`DarkMapAntiFlashOverlayTest`, `FavoriteLocationSheetContractTest`, `FollowMePaddingContractTest`, `FollowMeUnifiedAnchorContractTest`, `GeneralMapLayersContractTest`, `MapBehaviorsTest`, `MapPolylineMemoryStabilityTest`, `MapPreviewLiteModeTest`, `MapScreenWithTrackTest`, `SplitPaneDividerVisualContractTest`, `TrackOnMapScreenMetadataRoutingContractTest`, `WaypointBadgeMarkerTest`) SHALL execute genuine Robolectric `v2.createComposeRule()` & behavioral JVM assertions covering dark-map anti-flash rendering, locked Lieblingsort bottom-sheet drag/swipe disabling, Follow-Me lookahead padding & camera target math, general map layer gating & cluster sheet rendering, map bounds proximity/centering, polyline singleton stability, Lite-Mode camera/bounds & preview rendering, map navigation chrome & centered heart markers, draggable `SplitPaneDivider` gestures, `WorkoutDetailTabbedContent` Strava metadata routing, and waypoint badge bitmap rendering.
  3. *Baseline Ratchets, `@Tst` Traceability & Kover `CRITICAL_SUBSYSTEMS` Gate (`REQ-UI-2824.3`)*: The verification suite SHALL ratchet `app/ui-reflection-baseline.txt` (`127 -> 106`; `0` `ui/map/` entries) and `app/tst-annotation-baseline.txt` (`993 -> 972`), annotate all `23` suites with `@Tst(...)` passing `UiReflectionOnlyTestAuditContractTest`, `SourceTextReadingAuditContractTest`, `StaticTestHygieneContractTest`, and `:app:detekt`, and register `com.atrainingtracker.trainingtracker.ui.map` (`ui_map`) in `CRITICAL_SUBSYSTEMS` inside `tools/generate_test_evidence.py` verified by `tools/test_generate_test_evidence.py`.
  4. *Dedicated Untested Map-Layer Production Coverage (`REQ-UI-2824.4`)*: Dedicated behavioral unit and Compose test suites SHALL verify `WorkoutPauseMapLayer.kt` (`WorkoutPauseMapLayerTest.kt`) and `WorkoutMapLayerModels.kt` (`WorkoutMapLayerModelsTest.kt`) with `@Tst(...)` traceability annotations.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the `21` remediated `ui/map/` test files and `app/ui-reflection-baseline.txt`, *When* `UiReflectionOnlyTestAuditContractTest`, `SourceTextReadingAuditContractTest`, and `StaticTestHygieneContractTest` run, *Then* `0` `ui/map/` entries remain in `app/ui-reflection-baseline.txt`, all `21` entries are removed from `app/tst-annotation-baseline.txt`, and all audit contracts pass.
  • *Given* `WorkoutPauseMapLayerTest.kt`, `WorkoutMapLayerModelsTest.kt`, and all `21` modernized test suites, *When* executed under `:app:testPlayDebugUnitTest --rerun`, *Then* every test asserts genuine behavioral outputs, carries `@Tst(...)` annotations, and passes 100% with `:app:detekt` reporting zero issues.
  • *Given* `tools/generate_test_evidence.py` and a Kover XML report containing `com/atrainingtracker/trainingtracker/ui/map`, *When* `parse_kover_xml_report` and `tools/test_generate_test_evidence.py` run, *Then* `ui_map` appears in `critical_packages` with passing line and branch floors.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-132` (`ATT-8198`, `ATT-9179`, `ATT-10515`, `ATT-10948`), `REQ-PRO-175`, and `REQ-PRO-100` (`CRITICAL_SUBSYSTEMS`) across `app/ui-reflection-baseline.txt` (`ui/map/` batch 2 of 2).
  2. *Historical Origin & Commit Trace*: `REQ-PRO-049` introduced `Class.forName("...Kt")` replacements for source-grep checks; `ATT-8198` introduced `app/ui-reflection-baseline.txt` (`189` entries) and `ATT-10948` burned down the `20` chart suites (`147 -> 127`).
  3. *Root Reason for Existing Formulation*: Preserved legacy file/method existence checks for `MapDetailLayout*` and map-layer contracts until behavioral `createComposeRule()` and Robolectric bitmap/VM tests replaced them.
  4. *Preservation of Core Invariants*: Existing pure-math, ViewModel-flow, and referential-identity assertions in `GeneralMapLayersContractTest`, `MapPolylineMemoryStabilityTest`, `MapDetailLayoutScrubSynchronizationTest`, `MapBehaviorsTest`, `FollowMeUnifiedAnchorContractTest`, and `WaypointBadgeMarkerTest` remain intact alongside real `v2.createComposeRule()` UI and bitmap checks.

### REQ-UI-2825: AthleteProfile Off-Main Analytics, Tab-Isolated State Collection, Reactive Unit Flow, CardioPowerTrendsCard Narrow-Width/Math Hardening & Zone-Delete/Lookup Parity (`ATT-10265`) [Verified]
- **Tests**: `TST-UI-2825`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `AthleteProfileViewModel.kt`, `AthleteProfileViewModelHelpers.kt`, `AthleteProfileScreen.kt`, `AthleteProfileTabCollectors.kt`, `CardioPowerTrendsCard.kt`, `CardioPowerTrendsCanvasRenderer.kt`, `CardioPowerTrendsPlotMath.kt`, `AthleteMetricsPlotMath.kt`, `AthleteMmpCurveCard.kt`, `AthleteMetricsRepository.kt`, `SettingsDataStore.kt`, `SettingsDataStoreJavaHelper.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Remediates KW50 `ATT-10177` critical concurrency, crash, performance, and data-correctness findings `G-07` and `G-08` across `ui/athleteprofile/` and `settings/` so Fitness & Physiology never blocks the Main thread, isolates per-tab state/range mutations, reacts live to Metric/Imperial unit changes, eliminates narrow-width `coerceIn` and `NaN`/`Infinity` `.roundToInt()` crashes, and prevents deleted zone snapshots from resurrecting.
- **Description**:
  1. *Off-Main Analytics, Tab-Isolated Collection, Reactive Units & Coroutine/Query Hygiene (`REQ-UI-2825.1`)*: `AthleteProfileViewModel.kt` and `AthleteProfileScreen.kt` SHALL execute heavy profile analytics pipelines (`pmcSummaryFlow`, `cardioUiState`, `hrvUiState`, `wellnessUiState`, `bodyUiState`, and `dailyTrainingLoadsFlow`) off the UI main thread on a background computation pool while preserving backward-compatible constructor overloads, isolate per-tab observable UI state collection and time-range selection (`selectBodyTimeRange`, `selectPmcTimeRange`, `selectCardioTimeRange`) without collecting monolithic root state, observe `TrainingApplication.SP_UNITS` reactively in `bodyUiState`, propagate `CancellationException` in `reloadLocalHrvEntries`/`syncHealthConnectHrvInBackground`/`updateHrvEntryWellness` without wiping loaded `_hrvReadinessEntries` on transient errors, omit redundant post-mutation `loadHrvData()` calls in `deleteHrvReading`/`updateHrvEntryWellness` (relying on `readinessMutationEvents`), and skip disabled or empty Cardio-Power, training-load, and MMP/density queries in `reloadWorkoutAnalytics()`.
  2. *`CardioPowerTrendsCard` Narrow-Width/Gesture Hardening, O(N) Rolling Trend & Finite Math Guards (`REQ-UI-2825.2`)*: `CardioPowerTrendsCard.kt`, `CardioPowerTrendsPlotMath.kt`, `AthleteMetricsPlotMath.kt`, `AthleteProfileScreen.kt`, `AthleteMmpCurveCard.kt`, and `AthleteMetricsRepository.kt` SHALL clamp narrow-viewport tick and tooltip upper bounds to at least `leftPad`, preserve active touch-scrubbing gestures across data updates while clearing `scrubbedPoint` on metric or time-range switches and removing unread `scrubX`, compute `computeRollingTrend` in $O(N)$ sliding-window time with duplicate-timestamp parity, and reject or safely format non-finite (`NaN`/`Infinity`) inputs across all rounding, domain, and chart rendering paths.
  3. *`AthleteMetricsRepository` Zone-Delete Reset Parity & Thread-Safe Off-Main Zone Lookups (`REQ-UI-2825.3`)*: `AthleteMetricsRepository.kt`, `SettingsDataStore.kt`, and `SettingsDataStoreJavaHelper.kt` SHALL enforce one-time zone-history seeding (`KEY_ZONE_HISTORY_SEEDED`) and reset persisted zone boundaries to canonical defaults via `resetToDefaults(zoneType)` whenever `deleteZoneSnapshot` removes the final snapshot for a `ZoneType` so deleted snapshots are never re-seeded, while serving thread-safe cached effective zone lookups (plus an asynchronous lookup entry point) without blocking the UI main thread on database I/O.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `AthleteProfileViewModel` with active flows, *When* analytics compute or `SP_UNITS` switches Metric/Imperial or an HRV reload throws a non-cancellation error or cancels, *Then* analytics execute on `defaultDispatcher` (never Main), `bodyUiState.isImperial` updates immediately, `CancellationException` propagates, previously loaded `_hrvReadinessEntries` remain intact on transient error, `deleteHrvReading`/`updateHrvEntryWellness` trigger a single reload via `readinessMutationEvents`, and disabled models execute `0` unneeded SQLite queries.
  • *Given* `CardioPowerTrendsCard` at narrow viewport width (`<= 240.dp` / `360.dp` at `130%` font scale in `de`/`pl`) and `CardioPowerTrendsPlotMath`/`AthleteMetricsPlotMath`/`AthleteProfileScreen`/`AthleteMmpCurveCard` receiving `NaN`/`Infinity` inputs, *When* rendered, scrubbed, or formatted, *Then* zero `IllegalArgumentException` crashes occur, `scrubbedPoint` clears on metric/range switch, `computeRollingTrend` runs in $O(N)$ matching reference output, and non-finite formatters return safe fallbacks.
  • *Given* `AthleteMetricsRepository` after deleting the last zone snapshot for `HR_RUN`, *When* `SettingsDataStore` is inspected and a new snapshot is saved or `ensureZoneHistorySeeded` runs, *Then* DataStore reflects canonical defaults (not deleted boundaries), the deleted snapshot is NOT re-seeded, and concurrent `getEffectiveZoneBoundaries` lookups remain synchronized without Main-thread SQLite blocking.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-UI-2803.6`/`.7` (`AthleteProfileViewModel`/`AthleteProfileScreen`), `REQ-REV-011` (`CardioPowerTrendsCard`/`CardioPowerTrendsPlotMath`), `REQ-SET-082.6`/`.7`/`.9` (`AthleteMetricsRepository`/`SettingsDataStore`), and `REQ-HRV-040.4`.
  2. *Historical Origin & Commit Trace*: `ATT-8134` (`REQ-UI-2803`), `ATT-3906` (`REQ-REV-011`), `ATT-3999` (`REQ-SET-082`), `ATT-10005` (`REQ-HRV-040.4`), `ATT-10177` (KW50 audit `ef2518b6`), `ATT-10266` (`9d307cd5`).
  3. *Root Reason for Existing Formulation*: `REQ-UI-2803` split ViewModel flows while leaving `AthleteProfileScreen` bound to legacy `selectTimeRange`/monolithic `uiState`, and `REQ-SET-082` re-seeded whenever `getLatestZoneSnapshot == null` assuming zone history was never emptied.
  4. *Preservation of Core Invariants*: Preserves `selectTimeRange` multi-range API, `AthleteProfileContent(uiState, ...)` signature, `REQ-UI-513.4` tab order & default `3M` PMC range, `REQ-STB-020.4` unfinished-workout isolation, `REQ-SET-082.9`/`.10` historical timestamp resolution, `ChartGestureDisambiguator`, `@JvmOverloads` ABI, and monolith non-growth (`AthleteProfileScreen.kt <= 1,735` LoC, `AthleteMmpCurveCard.kt <= 1,500` LoC).

### REQ-UI-2826: `ui/athleteprofile` & `ui/hrv` Monolith Decomposition, Per-Frame Canvas Hoisting, Chart Scrubbing/Ticks, `AthleteMetricsRepository` Relocation, Dead-API Cleanup, Detekt Burn-Down & Test Modernization (`ATT-10267`) [Verified]
- **Tests**: `TST-UI-2826`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `AthleteProfileScreen.kt`, `AthleteProfileBodyTab.kt`, `AthleteMetricTimeSeriesChart.kt`, `AthleteProfileTabCollectors.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileViewModelHelpers.kt`, `AthleteMmpCurveCard.kt`, `AthleteMmpCurveCanvas.kt`, `PerformanceManagementChartCard.kt`, `CardioPowerTrendsCard.kt`, `CardioPowerTrendsCanvasRenderer.kt`, `CardioPowerTrendsPlotMath.kt`, `AcwrTrendChartSection.kt`, `MorningWellnessTrendChart.kt`, `MorningWellnessTrendCard.kt`, `MorningHrvCheckScreen.kt`, `MorningHrvMeasurementAndResultCards.kt`, `MorningHrvHeaderComponents.kt`, `MorningHrvCheckViewModel.kt`, `MorningHrvSleepCoordinator.kt`, `MorningHrvContextTagCoordinator.kt`, `HrvRampTestScreen.kt`, `HrvRampTestViewModel.kt`, `AthleteMetricsRepository.kt`
- **Localization Parity**: `N/A - 0 new or modified UI strings`
- **Rationale**: Remediates KW50 Dual-Vendor Code & Architecture Review `ATT-10177` findings `G-13`, `G-14`, `G-15` and the 2026-12-17 "Balkönchen" audit across `ui/athleteprofile/` and `ui/hrv/`, bringing every file below the `1,500` LoC monolith cap (`REQ-PRO-129.2`), eliminating per-frame `Canvas` CPU/object allocation churn, enforcing `§2.5` repository layering and `§1.12` dead-API hygiene, burning down all `306` slice Detekt baseline entries, and modernizing remaining `§5.4`/`REQ-PRO-132` source-grep/reflection UI tests and `@Tst` annotations.
- **Description**:
  1. *Monolith Decomposition, Callback Holder & Typed Extrema Lookup (`REQ-UI-2826.1`)*: `ui/athleteprofile/` and `ui/hrv/` production modules SHALL stay strictly below `1,500` LoC per file (`REQ-PRO-129.2`) by decomposing `AthleteProfileScreen.kt`, `AthleteMmpCurveCard.kt`, and `MorningHrvCheckScreen.kt`, bundling internal Morning HRV callbacks into `MorningHrvActions`, unifying `ArtifactWarningCard`/`SmoothedSignalWarningCard` into `MorningHrvWarningBannerCard` while preserving `compensateScrollForSlotResize`, preferring typed `ExtremaDataRow.sensorType` in `AthleteProfileViewModelHelpers.kt`, and avoiding redundant per-composition HRV history re-sorting in `AthleteProfileTabCollectors.kt`.
  2. *Per-Frame `Canvas` Allocation Hoisting & `§2.6` Chart Scrubbing/Ticks (`REQ-UI-2826.2`)*: `PerformanceManagementChartCard.kt`, `AthleteMetricTimeSeriesChart.kt`, `AthleteMmpCurveCanvas.kt`, `CardioPowerTrendsCard.kt`, `CardioPowerTrendsCanvasRenderer.kt`, `CardioPowerTrendsPlotMath.kt`, `AcwrTrendChartSection.kt`, `MorningWellnessTrendChart.kt`, and `MorningWellnessTrendCard.kt` SHALL hoist `Paint`, `Path`, `PathEffect`, date formatters, and expensive series/scale computations (`computePmcYAxisScale`, `sampleCpHyperbolaCurve`, `mapSeriesToNormalizedPoints`) out of `Canvas { ... }` draw passes into `remember(...)` or thread-local caches while adding intermediate X-axis date ticks (`§2.6`) and interactive horizontal touch scrubbing with callout readouts to `PerformanceManagementChartCard` and `AthleteMetricTimeSeriesChart`.
  3. *Repository Relocation (`§2.5`) & Dead Public API Hygiene (`§1.12`) (`REQ-UI-2826.3`)*: `AthleteMetricsRepository.kt` SHALL reside in `com.atrainingtracker.trainingtracker.repositories` with all callers and `docs/architecture.md` updated (`BASELINE_ALLOWED_UI_DB_CALLERS` `-1`), dead `MorningHrvSleepCoordinator.loadExistingEntrySleepTimes` and duplicate `MorningHrvCheckViewModel.resetMeasurement` removed, test-only setters in `HrvRampTestViewModel` and `loadExistingEntryContextTags` scoped `@VisibleForTesting internal`, and `getEffectiveThresholdsAt` retained per `REQ-SET-135.7`.
  4. *`§5.4`/`REQ-PRO-132` Test Modernization, Empty-State `@Preview`s, `@Tst` Coverage & Detekt Burn-Down (`REQ-UI-2826.4`)*: `HrvRampTestScreenTest.kt` and `AthleteProfileContractAndLocalizationTest.kt` SHALL replace all `.kt` source-grep and `Class.forName("...Kt")` UI reflection checks with Robolectric `v2.createComposeRule()` behavioral tests (`ui-reflection-baseline.txt` `-1`, `source-reading-baseline.txt` `-2`), annotating all `22` remaining slice `*Test.kt` files with `@Tst(...)` (`tst-annotation-baseline.txt` `-22`), adding missing Light/Dark AMOLED empty-state `@Preview`s (`§4`), and burning down all `306` slice entries in `app/detekt-baseline.xml` to `0` weighted `:app:detekt` issues.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* all production `.kt` files in `ui/athleteprofile/`, `ui/hrv/`, and relocated `repositories/AthleteMetricsRepository.kt`, *When* line counts and `ArchitectureConformanceContractTest` run, *Then* every slice file is `< 1,500` LoC, `AthleteMetricsRepository` resides in `repositories/`, `BASELINE_ALLOWED_UI_DB_CALLERS` decreases by `1`, and `ExtremaDataRow.sensorType` is matched ahead of icon/label strings.
  • *Given* `PerformanceManagementChartCard` and `AthleteMetricTimeSeriesChart` rendered with multi-day time-series data, *When* composed and scrubbed horizontally, *Then* `Paint`/`Path`/`DateTimeFormatter`/series scales are hoisted in `remember(...)` outside `Canvas`, intermediate X-axis date ticks render (`§2.6`), and horizontal touch scrubbing displays accurate point values without crashing on narrow viewports.
  • *Given* `HrvRampTestScreenTest.kt`, `AthleteProfileContractAndLocalizationTest.kt`, and all `22` previously unannotated slice `*Test.kt` files, *When* `UiReflectionOnlyTestAuditContractTest`, `SourceTextReadingAuditContractTest`, `StaticTestHygieneContractTest`, `:app:detekt`, and `check_static_analysis_baselines.py --require-pmd` execute, *Then* `0` slice files remain in `ui-reflection-baseline.txt`, `source-reading-baseline.txt`, `tst-annotation-baseline.txt`, or `app/detekt-baseline.xml` (`-306` pure deletions) and all tests pass 100%.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-129.2`, `REQ-PRO-132`, `REQ-SET-135.7`, `REQ-UI-401.3`, `REQ-UI-495`, `REQ-UI-513.4`, `REQ-UI-2791`, `REQ-UI-2825`, and `REQ-PER-032.1`.
  2. *Historical Origin & Commit Trace*: `ATT-10177` (KW50 Dual-Vendor Code & Architecture Review `ef2518b6`), 2026-12-17 "Balkönchen" audit, `ATT-10264` (`ecb6c6ba`), `ATT-10265` (`594dc412`), `ATT-10266` (`9d307cd5`).
  3. *Root Reason for Existing Formulation*: Organic growth across `AthleteProfileScreen`, `AthleteMmpCurveCard`, and `MorningHrvCheckScreen` accumulated >1,400–1,670 LoC monoliths, inline draw allocations, `ui/athleteprofile/` repository placement, and legacy source-grep/reflection tests prior to `REQ-PRO-132` and `REQ-PRO-129.2`.
  4. *Preservation of Core Invariants*: Preserves `AthleteProfileScreen`/`AthleteProfileContent` public signatures, `SyncAthleteProfilePagerTabs` semantic navigation & dynamic tab clamping, `MorningHrvCheckScreen` `compensateScrollForSlotResize` pinned-bar scroll stability, `REQ-SET-135.7` `getEffectiveThresholdsAt` historical lookup, and zero `strings*.xml` edits.

### REQ-UI-2827: `ui/sportingjourney` & `ui/equipment` Repository Relocation (`§2.5`), Monolith Decomposition, Canvas Allocation Hoisting, Dead-API Removal (`§1.12`), `§5.4`/`REQ-PRO-132` Test Modernization & Detekt Burn-Down (`ATT-10272`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2827`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration, Inspection
- **Implementation**: `SportingJourneyRepository.kt` (`repositories/`), `SportingJourneyDataPorts.kt`, `SportingJourneySummaryQueries.kt`, `SportingJourneyViewModel.kt`, `SportingJourneyPhysiologySection.kt`, `SportingJourneyPhysiologyTrendChart.kt`, `SportingJourneyCardRenderer.kt`, `SportingJourneyCardCanvasSections.kt`, `SportingJourneyRhythmChart.kt`, `SportingJourneyRhythmChartCanvas.kt`, `SportingJourneyElevationChart.kt`, `SportingJourneyCircadianChart.kt`, `SportingJourneyPolarRadarCanvas.kt`, `SportingJourneyComponents.kt`, `SportingJourneyShareHelper.kt`, `SportingJourneyCalculator.kt`, `WheelCircumferenceHistoryChart.kt`, `WheelCircumferenceChartMath.kt`, `FootPodCalibrationHistoryChart.kt`, `EquipmentSensorMatrixScreen.kt`, `EquipmentTabsScreen.kt`, `EquipmentItemCard.kt`, `EditEquipmentDialog.kt`, `EquipmentViewModel.kt`, `BikeTypeSelector.kt`, `EquipmentSensorOrdering.kt`, `WheelPositionSelectionDialog.kt`, `ArchitectureConformanceContractTest.kt`, `app/detekt-baseline.xml`, `app/source-reading-baseline.txt`, `app/ui-reflection-baseline.txt`, `app/tst-annotation-baseline.txt`
- **Rationale**: Dual-vendor code & architecture review `ATT-10176` (`G-12`..`G-14`) flagged `SportingJourneyRepository` living inside `ui/sportingjourney/` with direct reach-ins to 8 SQLite managers (`§2.5`), `>= 930 LoC` monoliths (`SportingJourneyRepository`, `SportingJourneyPhysiologySection`, `SportingJourneyCardRenderer`, `SportingJourneyRhythmChart`, `WheelCircumferenceHistoryChart`), per-frame Compose `Canvas` allocations, dead `EquipmentSensorMatrixScreen` & 6 unused public `EquipmentViewModel` APIs plus unused `allSensors` subscription (`§1.12`), 9 `§5.4`/`REQ-PRO-132` source-reading/reflection UI tests alongside 14 unannotated test files, and `154` Detekt baseline entries across 12 slice files.
- **Description**:
  1. *`SportingJourneyRepository` Relocation (`§2.5`) & Domain Repository Ports (`REQ-UI-2827.1`)*: `SportingJourneyRepository` SHALL reside in `com.atrainingtracker.trainingtracker.repositories` behind `SportingJourneyDataPorts` (`DefaultSportingJourneyDataPorts`) and `SportingJourneySummaryQueries`, decoupling secondary SQLite managers from `ui/sportingjourney/` and ratcheting `ArchitectureConformanceContractTest.BASELINE_ALLOWED_UI_DB_CALLERS` down by `1` (`16 -> 15`) with `docs/architecture.md` updated.
  2. *Monolith Decomposition & Per-Frame `Canvas` Allocation Hoisting (`REQ-UI-2827.2`)*: `SportingJourneyRepository` (`522` LoC), `SportingJourneyPhysiologySection` (`773` LoC) + `SportingJourneyPhysiologyTrendChart` (`507` LoC), `SportingJourneyCardRenderer` (`491` LoC) + `SportingJourneyCardCanvasSections` (`585` LoC), `SportingJourneyRhythmChart` (`454` LoC) + `SportingJourneyRhythmChartCanvas` (`564` LoC), and `WheelCircumferenceHistoryChart` (`715` LoC) + `WheelCircumferenceChartMath` (`264` LoC) SHALL decompose oversized monoliths cleanly while hoisting per-frame `Path`, `PathEffect`, `Brush`, `Stroke`, and point-mapping allocations out of `Canvas { ... }` into `remember(...)` across all 7 chart/radar canvases without altering visual output or canonical `TTColor.Zone1..Zone6` tokens.
  3. *Dead Island & Unused Public API Removal (`§1.12`) (`REQ-UI-2827.3`)*: `ui/equipment/` SHALL excise dead `EquipmentSensorMatrixScreen` and `MatrixSectionHeader` (`0` callers in `app/src/main/`, keeping live `EquipmentSportSensorMatrix` intact for `DevicesTabbedScreen`), the unused `allSensors` `collectAsState()` subscription in `EquipmentTabsScreen`, and the 6 unused public `EquipmentViewModel` APIs (`bikeSensorsList`, `runSensorsList`, 4-arg `setSensorLink`, `updateDeviceLinkWheelPosition`, `getCircumferenceHistory`, `toggleRetired`) while preserving live `EquipmentRepository` methods.
  4. *`§5.4`/`REQ-PRO-132` Behavioral UI Test Modernization, `@Tst` Coverage & `154`-Entry Detekt Burn-Down (`REQ-UI-2827.4`)*: The slice test and static-analysis suite SHALL replace all 6 `.kt` source-reading tests (`EditEquipmentDialogContractTest`, `EquipmentCardSpacingContractTest`, `EquipmentSensorMatrixContractTest`, `EquipmentSensorMatrixScreenTest`, `EquipmentSensorsUiPolishContractTest`, `EquipmentTabsScreenContractTest`) and 3 reflection-only UI test files (`EquipmentSensorMatrixWheelPositionTest`, `WheelPositionDialogsTest`, reflection stubs in `WheelCircumferenceHistoryChartTest`) with authentic Robolectric `v2.createComposeRule()` behavioral UI tests + pure unit tests (including `WheelSensorGuidanceDialog` and `BikeTypeSelector`), annotate all `14` remaining unannotated slice `*Test.kt` files with `@Tst(...)` (`source-reading-baseline` `68 -> 62`, `ui-reflection-baseline` `108 -> 105`, `tst-annotation-baseline` `951 -> 937`), and burn down all `154` Detekt baseline entries across the 12 slice files (`app/detekt-baseline.xml` `6,285 -> 6,131`) to `0` weighted `:app:detekt` issues.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `SportingJourneyRepository` relocated into `repositories/` behind `SportingJourneyDataPorts`, *When* `ArchitectureConformanceContractTest` and `ui.sportingjourney.*` / `repositories.*` test suites run, *Then* `BASELINE_ALLOWED_UI_DB_CALLERS` decreases (`16 -> 15`), zero `*DatabaseManager` references remain in `ui/sportingjourney/`, and all repository/ViewModel/UI tests pass 100%.
  • *Given* decomposed `ui/sportingjourney/` and `ui/equipment/` chart/card composables with `remember(...)`-hoisted `Path`/`PathEffect`/`Brush`/`Stroke`/point-mapping allocations, *When* composed in unit tests and live `emulator-5554` (`en` and `de`), *Then* visuals render cleanly with zero crashes/ANRs, canonical `TTColor.Zone1..Zone6` preserved, and `0` Kotlin compiler warnings on modified production files.
  • *Given* dead `EquipmentSensorMatrixScreen`, unused `allSensors`, and 6 unused `EquipmentViewModel` APIs removed, *When* the modernized behavioral `ui/equipment/` suites, audit contract tests, `:app:detekt`, and `check_static_analysis_baselines.py --require-pmd` run, *Then* `0` target entries remain in `app/source-reading-baseline.txt` (`-6`), `app/ui-reflection-baseline.txt` (`-3`), `app/tst-annotation-baseline.txt` (`-14`), or `app/detekt-baseline.xml` (`-154`, `6,285 -> 6,131`) and all tests pass 100%.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-PRO-050.3`, `REQ-PRO-047`, `REQ-PRO-049.3`, `REQ-PRO-132.1`, `REQ-SPT-002`, `REQ-UI-256`, `REQ-UI-263`, `REQ-UI-288`, `REQ-UI-422`, `REQ-UI-492`, `REQ-UI-523`, `REQ-SEN-029`, and `REQ-SEN-030`.
  2. *Historical Origin & Commit Trace*: `ATT-10176` (KW50 Dual-Vendor Code & Architecture Review `92efb1c7`), preceded by `ATT-10268`..`ATT-10271`.
  3. *Root Reason for Existing Formulation*: `SportingJourneyRepository` was co-located in `ui/sportingjourney/` during initial feature prototyping; `EquipmentSensorMatrixScreen` was superseded by per-sport `EquipmentSportSensorMatrix` tabs inside `DevicesTabbedScreen`; legacy source-grep and reflection tests predated `REQ-PRO-132`.
  4. *Preservation of Core Invariants*: Preserves live `EquipmentSportSensorMatrix` order-preserving filtering & wheel conflict hints (`DevicesTabbedScreen`), live `EquipmentRepository` APIs, all Sporting Journey aggregates/charts/share behavior, `TTColor.Zone1..Zone6` tokens, zero SQLite migrations, and zero `strings*.xml` edits.

---

## 5. Retired & Superseded Requirements (Traceability Archive)
*No retired or superseded requirements currently archived in this shard; future retired/superseded IDs SHALL be archived here per `REQ-PRO-161.3`.*

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-18 | AI Agent (`ATT-8206`) | `ATT-8206` | Split oversized shard into compliant sub-shard (<= 4,000 lines, `REQ-PRO-093.4`, `REQ-PRO-127.3`). |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8712`) | `ATT-8712` | Aligned `REQ-UI-2783.3` with `REQ-TRK-046.4` and `REQ-TRK-087` cleanly post-split (`ATT-8206`). |
| `1.0.3` | 2026-11-18 | AI Agent (`ATT-8749`) | `ATT-8749` | Added `REQ-UI-2785` (`[Planned]`) for enlarged `175x120 dp` Lieblingsorte preview map, `120.0 dp` zoom calibration, and `360dp` overflow protection. |
| `1.0.4` | 2026-11-18 | AI Agent (`ATT-8749`) | `ATT-8749` | Promoted `REQ-UI-2785` to `[Verified]` after Stage 4/5 verification (`89/89` tests, `Rule 8.5` PNG audit). |
| `1.0.6` | 2026-11-18 | AI Agent (`ATT-8748`) | `ATT-8748` | Refined `REQ-UI-493` to `[Verified]` (`175.dp x 120.dp` thumbnail, `12.dp` spacing, `resolveClusterThumbnailWidthDp`, `THUMBNAIL_BOUNDS_PADDING_PX = 18`, `151/151` PASS, `Rule 8.5` PNG). |
| `1.0.7` | 2026-11-18 | AI Agent (`ATT-8097`) | `ATT-8097` | Added `REQ-UI-2786` (`[Planned]`) unifying Workout Detail header action icons, global-vs-unit grouping, tooltips, universal `⇄` visibility, and non-GPS fallback. |
| `1.0.8` | 2026-11-18 | AI Agent (`ATT-8097`) | `ATT-8097` | Promoted `REQ-UI-2786` to `[Implemented]` after Stage 4 implementation (`90/90` targeted tests PASS, `Rule 8.5` PNG inspected). |
| `1.0.9` | 2026-11-18 | AI Agent (`ATT-8097`) | `ATT-8097` | Promoted `REQ-UI-2786` to `[Verified]` after Stage 5 verification (`90/90` XML tests PASS, governance `exit 0`, `Rule 8.5` PNG). |
| `1.0.10` | 2026-11-18 | AI Agent (`ATT-8079`) | `ATT-8079` | Added `REQ-UI-2787` (`[Planned]`) for `v3|` tab persistence, Workout Details summary-toggle decoupling, dynamic header action reservation, and tab-driven settings/subtitle. |
| `1.0.11` | 2026-11-18 | AI Agent (`ATT-8079`) | `ATT-8079` | Promoted `REQ-UI-2787` to `[Implemented]` in Stage 4 (`WorkoutDetailTabConfig`, `WorkoutDetailTabbedContent`, `WorkoutHeader`, `WorkoutMasksAndCardsSection`, `AdvancedTuning*`, 9-locale `strings_workout_details.xml`). |
| `1.0.12` | 2026-11-18 | AI Agent (`ATT-8079`) | `ATT-8079` | Promoted `REQ-UI-2787` to `[Verified]` in Stage 5 (`94/94` Tier 1 JUnit XMLs PASS, `Rule 8.5` PNG inspected). |
| `1.0.13` | 2026-11-20 | Lane A Author (`ATT-8995`, `--as agent1`) | `ATT-8995` | Added `REQ-UI-2788` (`[Planned]`, `.1`–`.3`) for adequate Value+Graph sparkline Canvas height (`46/52/60/68.dp`), monotonic Graph-only heights (`48/56/68/84.dp`), compact `12.sp` X-axis leading (`includeFontPadding = false`), flexible `heightIn(min).weight(1f)` in `SensorFieldView`, and `52.dp` preview parity (`N/A - no new or modified UI strings`). |
| `1.0.14` | 2026-11-20 | Lane A Author (`ATT-8995`, `--as agent1`) | `ATT-8995` | Promoted `REQ-UI-2788` to `[Implemented]` (`SensorSparklineView.kt`, `SensorFieldView.kt`, `EditSensorFieldDialog.kt`, `SensorFieldViewSparklineLayoutComposeTest.kt`, Light/Dark `Rule 8.5` PNG `ATT-8995_sparkline_value_graph_layout.png`; `0` `strings*.xml` or monolith edits). |
| `1.0.15` | 2026-11-20 | Lane A Author (`ATT-8995`, `--as agent1`) | `ATT-8995` | Promoted `REQ-UI-2788` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9382` @ `a5cbbd1b`) `57/57 PASS` across 11 suites + `:app:assembleDebug` + `0` new Kotlin/deprecation warnings (`Rule 7.5`, `0` `app/` diff since `a5cbbd1b`), `Rule 8.5` Light/Dark PNG certified, `4/4` safety linters PASS, `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-8995_walkthrough.md`. |
| `1.0.16` | 2026-11-21 | Lane 2 Author (`ATT-6040`, `--as agent1`) | `ATT-6040` | Added `REQ-UI-2790` `[Planned]` for type-safe sealed UI state models (`PendingRestoreSource`, `CloudInfoDialog`, `PendingImportSource`, `MapPeekSelection` + `Saver`, dead `pendingSingleLegacyUri` removal, `<= 1,500` LoC ratchet). |
| `1.0.17` | 2026-11-21 | Lane 2 Author (`ATT-6040`, `--as agent1`) | `ATT-6040` | Promoted `REQ-UI-2790` to `[Implemented]` (`ImportBackupTabsScreen.kt` `1,400` LoC, `MapScreenWithTrack.kt` `886` LoC, `ArchitectureConformanceContractTest.kt` baseline ratcheted to 15, `ImportBackupTabsSealedStateComposeTest.kt`, `MapPeekSelectionSaverAndUiComposeTest.kt`). |
| `1.0.18` | 2026-11-21 | Lane 2 Author (`ATT-6040`, `--as agent1`) | `ATT-6040` | Promoted `REQ-UI-2790` to `[Verified]` in Stage 5 (`Rule 7.5` Doc-Only Fast Path reusing Gate 4 `ATT-9485` @ `cd809943`: `886/886 PASS` across 172 suites, `0` new warnings, `--check-verified-evidence` `exit 0`). |
| `1.0.19` | 2026-11-21 | Single-Lane Author (`ATT-9357`, `--as agent1`) | `ATT-9357` | Added `REQ-UI-2791` (`[Planned]`, `.1`–`.6`, refining `REQ-UI-401.3`/`REQ-UI-495`) for PMC box-to-curve swatches/legend & neutral Row 2 borders, 2-line unclipped readiness badges, `zeroY`-clamped CTL area fill, pure rounded Y-axis ticks with explicit `0`, `currentLocale` `ACWR` formatting, and modular `PerformanceManagementChartCard.kt` extraction (`0` new strings). |
| `1.0.20` | 2026-11-21 | Single-Lane Author (`ATT-9357`, `--as agent1`) | `ATT-9357` | Promoted `REQ-UI-2791` to `[Implemented]` (`PerformanceManagementChartCard.kt` `613` LoC, `AthleteProfileScreen.kt` `1,596/1,975` LoC, `AthleteMetricsPlotMath.kt` `365` LoC; `55/55 PASS` across 7 Tier-1 suites + `3/3` Python safety linters, `0` new warnings, `Rule 8.5` Light/Dark PNG inspected). |
| `1.0.21` | 2026-11-21 | Single-Lane Author (`ATT-9357`, `--as agent1`) | `ATT-9357` | Promoted `REQ-UI-2791` to `[Verified]` in Stage 5 (`Rule 7.5` Doc-Only Fast Path reusing Gate 4 `ATT-9506` @ `04271fff`: `55/55` Stage 4 + `35/35` Gate 4 PASS, `0` `app/` drift, `0` new warnings, `3/3` safety linters PASS, `Rule 8.5` Light/Dark PNG certified, `--check-verified-evidence` `exit 0`). |
| `1.0.22` | 2026-11-21 | Single-Lane Author (`ATT-9357`, `--as agent1`) | `ATT-9357` | Re-promoted `REQ-UI-2791` to `[Verified]` in Stage 5 Bounce 1 (`Rule 7.5` Doc-Only Fast Path reusing Gate 4 Bounce 1 `ATT-9512` @ `4fe0f4af`: narrow-range `yMin == ticks.first()` / `yMax == ticks.last()` sync, `currentLocale` X-axis `formatShortDate`, TalkBack decorative swatch cleanup, `36/36 PASS`, `0` `app/` drift, `Rule 8.5` PNG re-certified, `--check-verified-evidence` `exit 0`). |
| `1.0.23` | 2026-11-21 | Single-Lane Author (`ATT-9360`, `--as agent1`) | `ATT-9360` | Added `REQ-UI-2792` (`[Planned]`, `.1`–`.2`, refining `REQ-UI-401.1`/`.3`/`.4` & `REQ-UI-2791`) for neutral ACWR building-base hint (`—` + `athlete_profile_pmc_acwr_building_base` when `currentAcwr == null` with non-empty `dailyPoints`/`pmcPlotPoints`, `badgeText = null` when both empty) and 9-locale trademark-free parity (`EN, DE, ES, FR, IT, JA, NL, PL, PT`). |
| `1.0.24` | 2026-11-21 | Single-Lane Author (`ATT-9360`, `--as agent1`) | `ATT-9360` | Promoted `REQ-UI-2792` to `[Implemented]` (`PerformanceManagementChartCard.kt` neutral building-base badge + 9-locale `values*/strings.xml` parity). |
| `1.0.25` | 2026-11-21 | Single-Lane Author (`ATT-9360`, `--as agent1`) | `ATT-9360` | Promoted `REQ-UI-2792` to `[Verified]` in Stage 5 (`Rule 7.5` Doc-Only Fast Path reusing Gate 4 `ATT-9534` @ `51ce6830`: `67/67 PASS` incl. `TranslationParityTest` `11/11`, `0` `app/` drift, `Rule 8.5` Light/Dark PNG certified, `--check-verified-evidence` `exit 0`). |
| `1.0.26` | 2026-11-21 | Lane 3 Author (`ATT-9558`, `--as agent1`) | `ATT-9558` | Refined `REQ-UI-2791.1`: replaced thick top-only `3.dp` bar on Row 1 `PmcStatBadge` cards with clean uniform `1.5.dp` all-around colored borders matching curve colors while preserving Row 2 neutral `1.dp` `outlineVariant` borders and 3-curve `FlowRow` legend. |
| `1.0.27` | 2026-11-21 | Lane 1 Author (`ATT-6037`, `--as agent1`) | `ATT-6037` | Added and verified `REQ-UI-2793` (`[Verified]`, `.1`–`.3`) for `ElevationProfile` Canvas Paint/Path/climb-summit hoisting & coalesced color runs, `MapScreenWithTrack` direct `StateFlow` forwarding + `MapContentScopeImpl` `Rule 66` plain `mutableListOf` + `contentRevision` fix, `TrackingViewModel`/`SensorGridScreen` true `mapState` decoupling, and shared base `AppHttpClient` (emulator + Light/Dark PNGs visually verified via `read_file`, automated gate & evidence bundle in `docs/engineering/test_evidence/tickets/ATT-6037/`). |
| `1.0.28` | 2026-11-22 | Lane 2 Author (`ATT-9553`, `--as agent1`) | `ATT-9553` | Added and verified `REQ-UI-2794` (`[Verified]`, `.1`–`.3`) promoting `MapPeekSelection.Climb` to `isSheetBacked = true` in `MapScreenWithTrack` via `BottomSheetScaffold` + `BottomSheetDesign.PeekHeightClimb` (`192.dp`) + `ClimbOnMapScreen` dynamic `measuredHeaderHeight` + `SheetValue.Hidden` selection cleanup, superseding `REQ-UI-2790.2` modal Climb carve-out while preserving `ClimbDetailSheet` for `RouteOnMapScreen`. |
| `1.0.29` | 2026-11-22 | Lane 1 Author (`ATT-8129`, `--as agent1`) | `ATT-8129` | Added and verified `REQ-UI-2801` (`[Verified]`, `.1`–`.3`) for physical excision of 27 dead Fragment/SettingsDialogFragment/hybrid-bridge files + `StartOrResumeDialog` `DialogFragment` wrapper, `MainActivityWithNavigation` cleanup, and pure Compose `EditDeviceDialog`, `StartOrResumeAlertDialog`, and `GPSDisabledAlertDialog` (`131/131` PASS across 22 suites, `0` new compiler warnings, Light/Dark Compose + live `emulator-5554` PNGs visually verified via `read_file`, SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-8129/`). |
| `1.0.30` | 2026-11-22 | Lane 1 Author (`ATT-8130`, `--as agent1`) | `ATT-8130` | Added and verified `REQ-UI-2802` (`[Verified]`, `.1`–`.3`) for Legacy UI & Package Decommissioning Part 2 (`521/521` targeted unit/Compose/contract tests PASS, `:app:assembleDebug` + `:app:compileDebugAndroidTestKotlin` PASS, `0` new compiler warnings, 4 live `emulator-5554` PNGs visually verified via `read_file`, `0` crashes in `logcat -b crash -d`, SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-8130/`). |
| `1.0.31` | 2026-11-23 | Lane 1 Author (`ATT-8134`, `--as agent1`) | `ATT-8134` | Added and verified `REQ-UI-2803` (`[Verified]`, `.1`–`.3`) for unified `Modifier.telemetryChartGestures` + O(log N) search + `Modifier.drawWithCache` viewport-downsampled curves + single-pass speed/pace formatting, `MapDetailLayout`/`TelemetryChartStack` viewport & toolbar deduplication with consistent `ProfileDomainMath.isEffectiveTimeDomain`, and 4-tab isolated `AthleteProfileViewModel` flows with reactive `_hrMaxBpm` and single-write `onSelectTimeRange` (`332/332` targeted tests PASS + `auto_gate.py` dependent suite PASS, `0` new compiler warnings, 4 PNGs visually verified via `read_file`, live `emulator-5554` `0` crashes, SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-8134/`). |
| `1.0.32` | 2026-11-23 | Lane 2 Author (`ATT-9610`, `--as agent1`) | `ATT-9610` | Added `REQ-UI-2804` (`[Planned]`, `.1`–`.3`) for health- and modality-aware HR ordering in `SensorSourceDialog` (`Active Backups`: `(healthTier, modalityTier, deviceName, deviceId)`; `Not Connected`: `(modalityTier, deviceName, deviceId)` via shared `PrimaryHrSensorArbitrator`, keeping non-HR sorting unchanged). |
| `1.0.33` | 2026-11-23 | Lane 2 Author (`ATT-9610`, `--as agent1`) | `ATT-9610` | Promoted `REQ-UI-2804` to `[Verified]` (`214/214` targeted/dependent tests PASS across `34` suites incl. `PrimaryHrSensorArbitratorTest` `9/9`, `SensorSourceDialogPriorityTest` `6/6`, `SensorSourceDialogContractTest` `12/12`, `ControlTracking*` `48/48`, `DeviceDataRepository*` `17/17`, `DeviceListViewModel*` `24/24`, `EditDevice*` `46/46`, `BANALServiceRepository*` `13/13`, `MySensorManagerPriorityTest` `8/8`, `ArchitectureConformanceContractTest` `11/11`, `InterfaceSignatureDriftContractTest` `3/3`; live `emulator-5554` PNG `ATT-9610_sensor_source_dialog.png` visually inspected via `read_file` with `0` crashes in `logcat -b crash -d`; pre-existing `ATT-9639` `MeasuredNfrBenchmarkTest#testNfr014` isolated per Rule 1.3). |
| `1.0.34` | 2026-11-23 | Lane 1 Author (`ATT-8721`, `--as agent1`) | `ATT-8721` | Added `REQ-UI-2805` (`[Planned]`, `.1`–`.3`) for resilient summary-section-to-detail-tab navigation (`WorkoutSummary` -> `TrackOnMapScreen` -> `WorkoutDetailTabbedContent` + `MapDetailLayout` intra-tab/single-page scrolling). |
| `1.0.35` | 2026-11-23 | Lane 1 Author (`ATT-8721`, `--as agent1`) | `ATT-8721` | Promoted `REQ-UI-2805` to `[Verified]` (`79/79` targeted tests PASS across `13` suites incl. `WorkoutDetailTabsTest` `21/21`, `WorkoutDetailSectionNavigationUiTest` `5/5`, `WorkoutDetailTabbedContentTest` `7/7`, `WorkoutDetailSectionOrderUiTest` `5/5`, `WorkoutDetailSummaryDecouplingTest` `2/2`, `WorkoutSummary*` `9/9`, `TrackOnMap*` `12/12`, `MapDetailLayoutViewportConsolidationUiTest` `4/4`, `InterfaceSignatureDriftContractTest` `3/3`, `ArchitectureConformanceContractTest` `11/11`; live `emulator-5554` PNGs `ATT-8721_emulator_smoke.png` & `ATT-8721_emulator_map_tab.png` inspected via `read_file` with `0` crashes in `logcat -b crash -d`). |
| `1.0.36` | 2026-11-25 | Lane 1 Author (`ATT-8101`, `--as agent1`) | `ATT-8101` | Added and verified `REQ-UI-2806` (`[Verified]`, `.1`–`.2`, refining `REQ-UI-528.4`) for durable `SettingsDataStore` persistence of `DeviceSortOrder` (`KEY_DEVICE_SORT_ORDER`) with safe `ALPHABETICAL` fallback and flicker-free `DevicesTabbedViewModel` restart hydration (`60/60` PASS across `7` suites; live `emulator-5554` cold-restart verification with `0` crashes in `logcat -b crash -d`). |
| `1.0.39` | 2026-11-26 | Lane 3 Author (`ATT-9727`, `--as agent1`) | `ATT-9727` | Amended `REQ-UI-2783` (`REQ-UI-2783.2/.3`, `[Verified]`): added `ZoneProfileTarget.W_PRIME_BAL`, `SettingsDataStore.wPrimeDisplayOptions` (`w_prime_zone_show_*`), atomic 5-profile `saveAllZoneDisplayOptions`, CP-gated `WPrimeZoneDisplaySection` + 5-zone live preview in `Power (Bike)` Zones Settings, CP-gated `TrackingTabZoneDisplaySection` extraction (`SensorGridScreen.kt` `1,897` LoC), 9-locale `w_prime_zone_display_title`, and live cockpit wiring (`96/96 PASS` across 17 suites + `Rule 8.5` Light/Dark/AMOLED & live `emulator-5554` screenshots). |
| `1.0.40` | 2026-11-27 | Lane 2 Author (`ATT-9774`, `--as agent1`) | `ATT-9774` | Aligned `REQ-UI-513.1` (`[Verified]`): updated `drawer__training` sequence to reflect `R.id.drawer_athlete_profile` as item 4 and `R.id.drawer_races_epics` (*Races & Epics*, `REQ-REV-019.1`) below it as item 5. |
| `1.0.42` | 2026-11-27 | Lane 1 Author (`ATT-9799`, `--as agent1`) | `ATT-9799` | Added and verified `REQ-UI-2807` (`[Verified]`, `.1`–`.3`) unifying all destructive confirmation dialog buttons app-wide onto canonical filled red `AppDialogActions.DestructiveConfirmButton` (`error`/`onError`) across Light, Dark, and AMOLED themes (`76/76` targeted unit/UI/contract tests PASS across 14 suites, 8 Light/Dark/AMOLED & live `emulator-5554` PNGs visually verified via `read_file`, `0` crashes in `logcat -b crash -d`). |
| `1.0.44` | 2026-11-28 | Lane 2 Author (`ATT-9809`, `--as agent1`) | `ATT-9809` | Refined `REQ-UI-2807` (`[Verified]`, `.1`–`.3`, `docs/design_guidelines.md` §5.3 `v1.0.5`): switched `AppDialogActions.DestructiveConfirmButton` from a filled red `Button` pill to a borderless red `TextButton` (`ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)`) with muted disabled state across Light, Dark, and AMOLED themes (`23/23` targeted unit/UI/audit tests PASS, 5 Robolectric Light/Dark/AMOLED `en`/`de` + 4 live `emulator-5554` Light/Dark PNGs visually verified via `read_file`, `0` crashes). |
| `1.0.45` | 2026-12-02 | Lane 1 Author (`ATT-9862`, `--as agent1`) | `ATT-9862` | Aligned `REQ-UI-513.2` (`[Verified]`): inserted `R.id.drawer_offline_maps` (`R.drawable.ic_map`, `R.string.offline_maps_title`) directly below `R.id.drawer_display_settings` in `drawer__settings` (8 release items, 9 debug items; `defaultVisibleCount = 10` unchanged; `165/165 PASS` + 5 live `emulator-5554` Light/Dark `de` screenshots inspected via `read_file`). |
| `1.0.46` | 2026-12-03 | Lane 3 Author (`ATT-10012`, `--as agent1`) | `ATT-10012` | Aligned `REQ-UI-513.4` (`[Verified]`): updated `resolveFitnessHubTabs(enablePmcModel, enableCardioPowerDynamics, hasMmpBenchmarks)` canonical tab order so conditional *Power Curve (MMP)* (`R.string.fitness_tab_mmp`, when `hasMmpBenchmarks == true`) sits at index `1` directly after *Body & Thresholds*, followed by *PMC*, *HRV & Readiness*, *Wellness*, and *Cardio-Power*. |
| `1.0.47` | 2026-12-05 | Lane 3 Author (`ATT-10039`, `--as agent1`) | `ATT-10039` | Added `REQ-UI-2808` (`[Implemented]`, `.1`–`.3`, refining `REQ-UI-256`/`283`/`284`/`REQ-SEN-031`): removed equipment linking from built-in Smartphone devices (`Protocol.SMARTPHONE`: `ATT Fused`, `Google Location (Fused)`, `Phone GPS (Satellite)`) and body-worn HR straps (`DeviceType.HRM`) across `EditDeviceDialog`, `EquipmentSensorMatrixScreen`/`EquipmentSportSensorMatrix`, `EditEquipmentDialog`, `RawDeviceDataProvider`, `DeviceDataRepository`, `EditDeviceViewModel`, `EquipmentViewModel`, and `DevicesDatabaseManager` (`0` new strings). |
| `1.0.48` | 2026-12-05 | Lane 3 Author (`ATT-10039`, `--as agent1`) | `ATT-10039` | Promoted `REQ-UI-2808` to `[Verified]` (`249/249` targeted tests PASS across `46` suites, `:app:detekt` `0` issues, `:app:assembleDebug` PASS, `0` new compiler warnings, 6 live `emulator-5554` PNGs inspected via `read_file` with `CRASH_BUFFER_LEN=0 FATAL_HITS=0`, `docs/engineering/tickets/ATT-10039.md`). |
| `1.0.49` | 2026-12-06 | Lane 3 Author (`ATT-10156`, `--as agent1`) | `ATT-10156` | Added and verified `REQ-UI-2809` (`[Verified]`, `.1`–`.3`) for `ui/aftermath/` `ATT-10090` `G-08` remediation: 9-language HRV/Swim localization (`TranslationParityTest` `12/12`), canonical `DistanceFormatter`/`AltitudeFormatter`/`TimeFormatter` routing, 18 `>= 48.dp` touch targets across 11 files, M3 `CropWorkoutScreen` outlined destructive CTA & `HrvThresholdSummaryCard` `surface`/`0.dp` dialogs, `TTColor`/`colorScheme` centralization (`ThemeColorCentralizationAuditTest` `6/6`), `ATrainingTrackerTheme` previews (`121/121` targeted tests PASS across `19` suites, `:app:detekt` `0` issues, `0` warnings on modified production files, 4 `Rule 8.5` PNGs inspected via `read_file`, `docs/engineering/tickets/ATT-10156.md`). |
| `1.0.50` | 2026-12-06 | Lane 2 Author (`ATT-10151`, `--as agent1`) | `ATT-10151` | Added and verified `REQ-UI-2810` (`[Verified]`, `.1`–`.4`) for `ui/tracking/` `ATT-10091` `G-08` remediation: destructive tab-delete confirmation (`AppDialogActions.DestructiveConfirmButton`) + last-tab guard in UI/ViewModel/`TrackingViewsDatabaseManager.deleteTabView`, 9-language localization (`TranslationParityTest` `12/12`) & canonical `AltitudeFormatter`/`DistanceFormatter` + localized `SensorStatus` contentDescriptions, M3 `SingleChoiceSegmentedButtonRow` + `AppModalBottomSheet` (`EditSectionDividerDialog`, `PermissionRationaleSheet`) + `navigationBarsPadding()` + `FlowRow` overflow safety (`NonRecordingStatusBanner`, 3-column `SensorFieldView`) + `Hyphens.Auto`/`LineBreak.Heading` (`BatteryOptimizationWarningBanner`), centralized `TTColor`/`colorScheme` tokens (`ThemeColorCentralizationAuditTest` `6/6`), and `>= 48.dp` touch targets (`125/125` targeted tests PASS across 8 suites, `docs/engineering/tickets/ATT-10151.md`). |
| `1.0.51` | 2026-12-06 | Lane 2 Author (`ATT-10151`, `--as agent1`) | `ATT-10151` | Stage 6 Bounce 1/5 heal on `REQ-UI-2810`: wrapped `TrackingViewsDatabaseManager.deleteTabView` lookup, last-tab guard, cascading deletes, and `layoutNr` shift inside an atomic SQLite transaction (`beginTransaction`/`setTransactionSuccessful`/`endTransaction`), extracted `ElevationProfileScopeConfigControls`, added authentic behavioral Compose UI tests for `ElevationProfileScope` (`de` `130%` `360dp`), `EditSensorFieldDialog` `>= 48.dp` swatches + `kg`/`lbs`/`FTP`, and `PermissionRationaleSheet` (`AppModalBottomSheet`), and refreshed `Rule 8.5` evidence bundle to 11 screenshots (`5` Robolectric + `6` live `emulator-5554` `en`/`de`, `0` crashes in `logcat -b crash`). |
| `1.0.52` | 2026-12-08 | Lane 1 Author (`ATT-10326`, `--as agent1`) | `ATT-10326` | Refined and verified `REQ-UI-509` (`REQ-UI-509.1`, `[Verified]`): replaced hardcoded `5` in `StartLocationFilterSection.kt` with reactive `TuningPreferencesDataStore.knownLocationsMinStartsFlow` (with optional `minStartsThreshold` override) and parameterized `R.string.filter_locations_show_frequent` with `%1$d` across all 9 locales (`StartLocationFilterSectionTest` `4/4` `createComposeRule()`, `TranslationParityTest` `12/12`). |
| `1.0.53` | 2026-12-11 | Lane 3 Author (`ATT-10431`, `--as agent1`) | `ATT-10431` | Refined `REQ-UI-495.4` and `REQ-UI-513.4` (`[Verified]`): reordered Fitness & Physiology tabs (`resolveFitnessHubTabs`) to daily-workflow priority `[PMC (if enabled), HRV & Readiness, Wellness, Body & Thresholds, Power Curve (MMP, if benchmarks), Cardio-Power (if enabled)]`, changed default `selectedPmcTimeRange` from `SIX_MONTHS` to `THREE_MONTHS` (90 days) while preserving all 5 range pills and `ALL` defaults for Body & Cardio-Power, and aligned touched clauses with `REQ-PRO-161` Q1–Q5 rules. |
| `1.0.54` | 2026-12-13 | Lane 1 Author (`ATT-10384`, `--as agent1`) | `ATT-10384` | Added `REQ-UI-2811` (`[Planned]`, `.1`–`.3`) for PO-approved `S1` Smaragd 24dp emblem & adaptive launcher icon, cross-surface `OPEN_SOURCE` recognition (`SensorStatus`, `AppNavigationDrawer`, `ShareUtils`, `SportingJourney*`, `FirstJubileeCelebrationDialog`), Open Source `SupporterScreen` hero card + GitHub Sponsors CTA, strict Google Play Payments Policy guardrail, and 9-locale parity (`Rule 8.7`: new drawable/mipmap filenames deferred until Stage 4). |
| `1.0.55` | 2026-12-13 | Lane 1 Author (`ATT-10384`, `--as agent1`) | `ATT-10384` | Promoted `REQ-UI-2811` (`.1`–`.3`) to `[Verified]` and grounded `ic_supporter_emblem_open_source.xml`, `ic_launcher_foreground_open_source.xml`, and `ic_launcher_open_source{,_round}.xml` (`343/343 PASS` on `:app:testDebugUnitTest`, `TranslationParityTest` 9/9 locales PASS, `ThemeColorCentralizationAuditTest` PASS, 9 Robolectric + live `emulator-5554` PNGs inspected via `read_file` with `CRASH_LOGCAT_COUNT=0`). |
| `1.0.56` | 2026-12-16 | Lane 3 Author (`ATT-10447`, `--as agent1`) | `ATT-10447` | Wave 4 (`ATT-10447`): Restructured all 55 requirements into 4 feature capability sections + Traceability Archive, backfilled missing `- **Description**:` fields, decomposed multi-`SHALL` clauses (`Q2`), and removed `Q3`/`Q4` leakage. |
| `1.0.57` | 2026-12-18 | Lane 2 Author (`ATT-10683`, `--as agent1`) | `ATT-10683` | Added `REQ-UI-2812` (`[Planned]`, `.1`–`.4`, refining `REQ-UI-367`, `REQ-UI-181`, and `REQ-UI-2810`) for two-row non-truncated `StopTrackingCoachmarkBanner` with concise 9-locale copy and width-adaptive, responsive-stacking, auto-scaled `SensorFieldView` 3-column tile header preserving `ATT-10681` 1-Hz zero-recomposition invariants. |
| `1.0.58` | 2026-12-18 | Lane 2 Author (`ATT-10683`, `--as agent1`) | `ATT-10683` | Promoted `REQ-UI-2812` (`.1`–`.4`) to `[Verified]` (`65/65` PASS across 9 targeted Compose/layout/recomposition/parity suites incl. `CockpitTextClippingComposeTest` `5/5`, `SensorGridRecompositionComposeTest` `6/6`, `CockpitRecompositionBoundsComposeTest` `2/2`, `StopTrackingCoachmarkTest` `9/9`, `TranslationParityTest` `12/12`; 5 compressed `Rule 8.5` PNGs visually verified via `read_file`; live `emulator-5554` `:app:installPlayDebug` verified with `CRASH_LINES=0`; SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-10683/`). |
| `1.0.59` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Reconciled `REQ-UI-2784.2` (`[Planned]`, with `REQ-RAD-005.3`) so `RadarTrafficSummaryCard` guards strictly on `summary == null` and renders full statistics with `"–"` clearance fallback when `totalVehicles == 0` (`N/A - 0 string changes`). |
| `1.0.60` | 2026-12-21 | Lane 1 Author (`ATT-10732`, `--as agent1`) | `ATT-10732` | Promoted `REQ-UI-2784` (`.1`, `.2`) to `[Verified]` (`RadarTrafficSummaryCardTest 13/13`, `RadarTrafficSummaryTest 8/8`, `RadarTrafficSummaryFormatterTest 7/7`, `SpeedFormatterTest 3/3` within `78/78` Tier-1 PASS; DE `360.dp` `100%`/`130%` Light/Dark `Rule 8.5` PNG audited via `read_file`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10732/`). |
| `1.0.61` | 2026-12-21 | Lane 3 Author (`ATT-6077`, `--as agent1`) | `ATT-6077` | Added `[Planned]` `REQ-UI-2813` (`.1`–`.3`, linked to `TST-UI-2813` `v1.0.83`) for `EditDeviceDialog` Bike Power zero-offset calibration & gracefully hidden unsupported crank-length control, Cockpit `SensorSourceDialog` inline quick-calibration card preserving `REQ-UI-2800.12` zero header recomposition, and 9-locale `strings_devices.xml` parity (`Rule 8.7`: net-new UI component filenames deferred until Stage 4). |
| `1.0.62` | 2026-12-21 | Lane 3 Author (`ATT-6077`, `--as agent1`) | `ATT-6077` | Gate 3 (`ATT-10825`) Rev 1 alignment on `[Planned]` `REQ-UI-2813.1` (symmetric with `TST-UI-2813` `v1.0.84`): codified live-hardware-then-DB crank-length seeding and hardware-`SUCCESS`-only persistence protected against `EditDeviceDialog` **Save** clobbering (`REQ-UI-2799.2`). |
| `1.0.63` | 2026-12-21 | Lane 3 Author (`ATT-6077`, `--as agent1`) | `ATT-6077` | Promoted `REQ-UI-2813` (`.1`–`.3`, symmetric with `TST-UI-2813` `v1.0.85`) to `[Verified]` with grounded `PowerMeterCalibrationSection.kt` & `PowerMeterQuickCalibrationCard.kt` after `68/68` Android Tier-1 PASS (`EditDevicePowerMeterCalibrationUiTest 5/5`, `SensorSourceDialogPowerCalibrationUiTest 4/4`, `TranslationParityTest 12/12`), 3 Compose + 1 live `emulator-5554` `Rule 8.5` PNGs visually verified via `read_file` (`0` crashes), and `docs/engineering/walkthroughs/ATT-6077_walkthrough.md`. |
| `1.0.64` | 2026-12-23 | Lane 1 Author (`ATT-10870`, `--as agent1`) | `ATT-10870` | Added `[Planned]` `REQ-UI-2814` (`.1`–`.4`, linked to `TST-UI-2814` `v1.0.87`) for dedicated zone-banded ACWR trend chart, right-aligned `28d` overlay toggle chip, on-demand `(i)` PMC/ACWR explanation sheet, and 9-locale trademark-free parity (`Rule 8.7`: net-new UI `.kt` / `strings_pmc.xml` filenames deferred until Stage 4). |
| `1.0.65` | 2026-12-23 | Lane 1 Author (`ATT-10870`, `--as agent1`) | `ATT-10870` | Promoted `REQ-UI-2814` (`.1`–`.4`, symmetric with `TST-UI-2814` `v1.0.88`) to `[Verified]` and grounded `AcwrTrendChartSection.kt`, `PmcAcwrInfoDialog.kt`, and 9-locale `values*/strings_pmc.xml` (`78/78` targeted tests PASS across 6 suites incl. `PerformanceManagementChartCardTest 17/17`, `AthleteMetricsDtoAndMathTest 12/12`, `TranslationParityTest 12/12`, `ThemeColorCentralizationAuditTest 7/7`; `:app:detekt` `0` issues; 6 compressed `Rule 8.5` PNGs incl. live `emulator-5554` Light/Dark `de` `28d` OFF/ON + `(i)` sheet audited via `read_file`, `0` crashes; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10870/`). |
| `1.0.66` | 2026-12-24 | Lane 1 Author (`ATT-10905`, `--as agent1`) | `ATT-10905` | Amended `REQ-UI-2814.2` (`[Planned]`, linked to `TST-UI-2814` `v1.0.89`) to require persistent ON/OFF storage of the `28d` chronic-load overlay toggle across app restarts while defaulting to OFF on fresh installs (`0` new strings). |
| `1.0.67` | 2026-12-24 | Lane 1 Author (`ATT-10905`, `--as agent1`) | `ATT-10905` | Promoted `REQ-UI-2814` (`.1`–`.5`, symmetric with `TST-UI-2814` `v1.0.90`) to `[Verified]` (`72/72` targeted tests PASS across `8` suites incl. `SettingsDataStorePmcOverlayTest`, `AthleteProfileViewModelPmcOverlayTest`, `PerformanceManagementChartCardTest 20/20`, `AthleteProfileTabFlowIsolationTest 4/4`, `ArchitectureConformanceContractTest 16/16`; `:app:detekt` `0` issues; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10905/`). |
| `1.0.68` | 2026-12-25 | Lane 3 Author (`ATT-10277`, `--as agent1`) | `ATT-10277` | Added `[Planned]` `REQ-UI-2815` (`.1`–`.4`, linked to `TST-UI-2815` `v1.0.91`) for monolith decomposition, Compose/Canvas perf hygiene, dead island/unused API excision, `RouteDetailSheet` non-no-op switch guard, `§5.4`/`REQ-PRO-132`/`@Tst` test modernization, and Detekt burn-down across `ui/{routes,clusters,segments,knownlocations,climbs}` (`0` `strings*.xml` edits). |
| `1.0.69` | 2026-12-25 | Lane 3 Author (`ATT-10277`, `--as agent1`) | `ATT-10277` | Promoted `REQ-UI-2815` (`.1`–`.4`, symmetric with `TST-UI-2815` `v1.0.92`) to `[Verified]` and grounded extracted sub-files `KnownLocationCard.kt`, `KnownLocationMergeDialogs.kt`, `WorkoutClusterHeatmapHeaderAndDashboard.kt`, `WorkoutClusterMapThumbnail.kt`, and `WorkoutClusterDialogs.kt` (`404/404` unit/Compose/contract/regression tests PASS across `87` suites; `:app:detekt` `0` weighted issues with `-378` pure deletions `8,168 -> 7,790`; `source-reading-baseline` `99 -> 76` `-23`; `ui-reflection-baseline` `171 -> 147` `-24`; `tst-annotation-baseline` `1,139 -> 1,062` `-77`; max file `< 880` LoC; `Rule 8.5` Light/Dark `de`/`en` + live `emulator-5554` PNGs inspected via `read_file`; live `emulator-5554` smoke across Routes/Segments/Favorite Tracks/Favorite Locations `0` crashes). |
| `1.0.70` | 2026-12-25 | Lane 1 Author (`ATT-10260`, `--as agent1`) | `ATT-10260` | Added `[Planned]` `REQ-UI-2816` (`.1`–`.4`, linked to `TST-UI-2816` `v1.0.94`) for `ATT-10178` `G-07`/`G-08`/`G-09` workout laps, stats, filter, gauge, scrollbar, split-pane, collapsing-appbar, Strava, and reliability prompt calculation, state-safety & gesture hardening (`0` `strings*.xml` edits). |
| `1.0.71` | 2026-12-25 | Lane 1 Author (`ATT-10260`, `--as agent1`) | `ATT-10260` | Promoted `REQ-UI-2816` (`.1`–`.4`, symmetric with `TST-UI-2816` `v1.0.95`) to `[Verified]` across all 15 production files (`259/259` PASS across `45` Tier-1 suites incl. `23/23` dedicated `@Tst` tests across `DeleteLapConfirmationDialogBehaviorTest`, `StatsDataAndPeriodHelperTest`, `LapSheetsResilienceUiTest`, `FilterAndMetricGuardsUiTest`, `CoreUiPrimitivesResilienceTest`; `0` new compiler warnings; 3 Robolectric Light/AMOLED + 1 live `emulator-5554` PNG visually verified via `read_file`, `CRASH_BUFFER_LEN=0`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10260/`). |
| `1.0.72` | 2026-12-26 | Lane 1 Author (`ATT-10268`, `--as agent1`) | `ATT-10268` | Added `[Planned]` `REQ-UI-2817` (`.1`–`.4`, linked to `TST-UI-2817` `v1.0.96`) for `ATT-10176` `G-01`/`G-02` `ui/equipment/` off-main-thread stats & sport-type `StateFlow`s, synchronized history job concurrency & `ioDispatcher`/`CancellationException` safety, canonical M3 baseline-reset confirmation & unsaved-bike chart hiding, non-blank trimmed equipment names, matrix wheel `conflictHints`, and 9-locale `strings_equipment.xml` parity. |
| `1.0.73` | 2026-12-26 | Lane 1 Author (`ATT-10268`, `--as agent1`) | `ATT-10268` | Promoted `REQ-UI-2817` (`.1`–`.4`, symmetric with `TST-UI-2817` `v1.0.97`) to `[Verified]` (`137/137` targeted Tier-1 PASS across `27` suites incl. `EquipmentViewModelResilienceTest 4/4`, `EquipmentUiHardeningComposeTest 8/8`, `TranslationParityTest 12/12`, `GlobalDeleteContextMenuAuditTest` destructive dialog checks `3/3`, `AndroidViewModelReflectionContractTest 2/2`; 4 Robolectric Light/Dark/AMOLED `de`/`pl` `360 dp` `130%` + 3 live `emulator-5554` PNGs audited via `read_file` with `CRASH_BUFFER_LEN=0`; SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-10268/`). |
| `1.0.74` | 2026-12-26 | Lane 3 Author (`ATT-10266`, `--as agent1`) | `ATT-10266` | Added `[Planned]` `REQ-UI-2818` (`.1`–`.4`, linked to `TST-UI-2818` `v1.0.98`) for `ATT-10177` `G-09`..`G-12` `ui/athleteprofile` & `ui/hrv` Design Guideline alignment (Dark/AMOLED warning cards, single-inset scaffolds, isolated active-BPM pulse, `EXTENDING` artifact warning, `AppModalBottomSheet` metric editor with draft key & UTC local-date conversion, system 12h/24h sleep time picker, `>= 48.dp` targets, `MorningRatingSegmentedRow` `icon = {}`, `safePainterResource`, safe `locales` guard, 9-locale parity, and `§2.8` single-line buttons; `Rule 8.7`: net-new helper filenames deferred until Stage 4). |
| `1.0.75` | 2026-12-26 | Lane 3 Author (`ATT-10266`, `--as agent1`) | `ATT-10266` | Promoted `REQ-UI-2818` (`.1`–`.4`, symmetric with `TST-UI-2818` `v1.0.99`) to `[Verified]` and grounded `ComposeLocaleUtils.kt` & `AthleteMetricEntrySheet.kt` (`417/417` Tier-1 unit/Compose/contract tests PASS across `43` suites incl. `MorningHrvDesignGuidelineComplianceUiTest 6/6`, `AthleteProfileDesignGuidelineComplianceUiTest 6/6`, `MorningHrvLayoutStabilityUiTest 15/15`, `TranslationParityTest 12/12`, `ArchitectureConformanceContractTest 17/17`; `0` new compiler warnings; 7 compressed `Rule 8.5` PNGs incl. Dark/AMOLED, `de`/`pl` `360.dp` `130%`, and live `emulator-5554` audited via `read_file` with `CRASH_BUFFER_LEN=0`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10266/`). |
| `1.0.76` | 2026-12-26 | Lane 3 Author (`ATT-10266`, `--as agent1`) | `ATT-10266` | Stage 6 Bounce 1/5 heal on `REQ-UI-2818`: anchored Add-Entry `initialTimestampMs` via `remember(initialMetric)` to prevent parent-recomposition draft wipe, added `.heightIn(min = 48.dp)` to `MetricSummaryCard` header `Row` for symmetric paired `FTP | W/kg` heights, raised `AlcoholPortionSelector` to `>= 48.dp` + `TextOverflow.Ellipsis` and aligned `PinnedLiveHrvBar` KDoc (`48.dp`), wrapped `CpEstimatorApplyButton` cleanly on 2 centered lines for full W/kJ legibility at `360.dp`/`130%`, and refreshed full unclipped `360.dp`/`130%` DE/PL & live `emulator-5554` PNGs (`CRASH_BUFFER_LEN=0`). |
| `1.0.77` | 2026-12-26 | Lane 3 Author (`ATT-10271`, `--as agent1`) | `ATT-10271` | Added `[Planned]` `REQ-UI-2819` (`.1`–`.3`, linked to `TST-UI-2819` `v1.0.101`) for `ATT-10176` `G-09`..`G-11` `ui/sportingjourney` & `ui/equipment` Design Guideline alignment (`WheelPositionSelectionDialog` `AppModalBottomSheet` + `DestructiveConfirmButton` + single `onDismiss`, `EquipmentTabsScreen` ellipsis/explicit icon/no shadowing, `EditEquipmentDialog` `supportsEquipmentLinking`, `>= 48.dp` touch targets on `matrix_guidance_button` & `YearPill`, `6` `safePainterResource` sites, `16` `safePrimaryLocale()` sites, `9` missing `@Preview` files, and 9-locale unit localization). |
| `1.0.78` | 2026-12-26 | Lane 3 Author (`ATT-10271`, `--as agent1`) | `ATT-10271` | Promoted `REQ-UI-2819` (`.1`–`.3`, symmetric with `TST-UI-2819` `v1.0.102`) to `[Verified]` (`338/338` Tier-1 targeted unit/Compose/contract tests PASS across `53` suites incl. `EquipmentAndSportingJourneyDesignGuidelineUiTest 6/6`, `WheelPositionSelectionDialogUiTest 4/4`, `TranslationParityTest 12/12`, `DeadCodeEliminationContractTest 6/6`, `GlobalDeleteContextMenuAuditTest 6/6`; `:app:detekt` `0` issues; `0` compiler warnings on modified production files; `9` compressed `Rule 8.5` PNGs incl. Light/Dark/AMOLED, DE/PL `360.dp` `130%`, and live `emulator-5554` audited via `read_file` with `0` crashes in `logcat -b crash`; SHA-256 bundle `docs/engineering/test_evidence/tickets/ATT-10271/`). |
| `1.0.79` | 2026-12-26 | Lane 1 Author (`ATT-10238`, `--as agent1`) | `ATT-10238` | Added `[Planned]` `REQ-UI-2821` (`.1`–`.3`, linked to `TST-UI-2821` `v1.0.103`) for `TelemetryMetricGraph` polymorphic `MetricChartSpec` registry, monolith decomposition (`< 1,000` LoC), unified portrait/landscape marginal zone bars, 146-entry chart Detekt burn-down, and behavioral tests (`0` `strings*.xml` edits; `Rule 8.7`: net-new extracted `.kt` filenames grounded in Stage 4/5). |
| `1.0.80` | 2026-12-26 | Lane 1 Author (`ATT-10238`, `--as agent1`) | `ATT-10238` | Promoted `REQ-UI-2821` (`.1`–`.3`, symmetric with `TST-UI-2821` `v1.0.104`) to `[Verified]` and grounded `MetricChartSpec.kt` (`695` LoC), `TelemetryMetricGraphState.kt` (`529` LoC), `TelemetryMetricGraphRenderer.kt` (`845` LoC), and `TelemetryMarginalZoneRenderer.kt` (`175` LoC) alongside `TelemetryMetricGraph.kt` (`1,882 -> 725` LoC, monolith baseline `12 -> 11`): `232/232` PASS across `34` suites, `:app:detekt` `0` weighted issues with `146 -> 0` chart baseline burn-down (`7,387 -> 7,241`), `Rule 8.5` Light/Dark/AMOLED `Z1+Z2` + marginal histogram PNG & live `emulator-5554` smoke (`CRASH_BUFFER_LEN=0`, `FATAL_HITS=0`) visually audited via `read_file`, SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-10238/`. |
| `1.0.81` | 2026-12-26 | Lane 3 Author (`ATT-10261`, `--as agent1`) | `ATT-10261` | Added and verified `REQ-UI-2820` (`.1`–`.4`, symmetric with `TST-UI-2820` `v1.0.105`) covering `ATT-10178` `G-10`..`G-13` remediation across `ui/components`, `common` & `shell` (theme centralization, single insets, `AppModalBottomSheet`/`ExposedDropdownMenuBox`, 9-locale i18n, emoji removal, 15 `safePainterResource` files, single-line guards, `>= 48.dp` touch targets, semantic `contentDescription`s & `DrawerGroupView` state semantics; `auto_gate.py` `377/377` PASS across `80` suites, `:app:detekt` `0` issues, `6` `Rule 8.5` PNGs incl. live `emulator-5554` audited via `read_file`, `0` crashes). |
| `1.0.82` | 2026-12-26 | Lane 3 Author (`ATT-10261`, `--as agent1`) | `ATT-10261` | Stage 6 Bounce 1/5 heal on `REQ-UI-2820` (symmetric with `TST-UI-2820` `v1.0.106`): defaulted `PoweredByStrava` `useWhite = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD` for crisp Dark/AMOLED legibility, moved `PermissionOnboardingContent` `navigationBarsPadding().imePadding()` after `verticalScroll(...)` (`383` lines `< 400`), removed `updateGolden = true` from `UiComponentsDesignGuidelineComplianceUiTest` (`ATT-9847`), refreshed `02_strava_export_zoom_dark_de.png`, and added live scrolled-to-bottom `07_emulator_tips_guide_bottom.png` (`7` PNGs audited via `read_file`, `CRASH_LEN=0`). |
| `1.0.83` | 2026-12-27 | Lane 2 Author (`ATT-10950`, `--as agent1`) | `ATT-10950` | Added and verified `REQ-UI-2822` (`.1`–`.5`, symmetric with `TST-UI-2822` `v1.0.107`) grounding extracted modules `MapDetailLayoutComponents.kt` (`706` LoC), `MapDetailLowerContent.kt` (`553` LoC), `ElevationProfileMath.kt` (`312` LoC), `ElevationProfileCanvasRenderer.kt` (`486` LoC), `ElevationProfileComponents.kt` (`556` LoC), `PathPreviewLiveLayers.kt` (`502` LoC), `PathPreviewInspectionCanvas.kt` (`344` LoC), `MapScreenOverlaysAndSheets.kt` (`641` LoC), and `ActivityCarriageBarMath.kt` (`187` LoC) alongside `MapDetailLayout.kt` (`1,447 -> 811` LoC), `ElevationProfile.kt` (`1,393 -> 724` LoC), `PathPreviewMap.kt` (`1,230 -> 565` LoC), `MapScreenWithTrack.kt` (`1,099 -> 551` LoC), and `ElevationProfileDrawHelpers.kt` (`166 -> 107` LoC): `-536` Detekt baseline burn-down (`7,241 -> 6,705`, `DEFAULT_DETEKT_CEILING = 6705`), `:app:detekt` `0` issues, `1,188/1,188` targeted tests PASS, and 3 live `emulator-5554` PNGs audited via `read_file` (`CRASH_COUNT=0`). |
| `1.0.84` | 2026-12-27 | Lane 2 Author (`ATT-10950`, `--as agent1`) | `ATT-10950` | Stage 6 Bounce 1/5 heal on `REQ-UI-2822` (symmetric with `TST-UI-2822` `v1.0.108`): fixed stale `peekSelection`/`onClearSelection`/`onThemeReSync` closure capture in `SyncMapPeekBottomSheetEffects` via `rememberUpdatedState` with behavioral Compose UI regression test (`initialPeekSelection = null -> select -> Hidden -> cleared`), restored broad recoverable exception handling in `WorkoutShareBottomSheet.launchComposePhotoJob` (re-throwing `CancellationException`), removed unused `workoutData` param & synthetic `workoutData.id >= 0L` guard from `WorkoutSharePreviewContent`, rebased cleanly onto `sprint/2026-12-27_01_Früh` (`6074b2c6`), and regenerated SHA-256 evidence bundle bound to final code SHA. |
| `1.0.85` | 2026-12-27 | Lane 3 Author (`ATT-10948`, `--as agent1`) | `ATT-10948` | Added `[Planned]` `REQ-UI-2823` (`.1`–`.4`, linked to `TST-UI-2823` `v1.0.109`) for behavioral `v2.createComposeRule()` / JVM modernization of `20` reflection-only `ui/map/` `ElevationProfile*` & `TelemetryMetricGraph*` test files (`app/ui-reflection-baseline.txt` `-20`) plus direct behavioral tests for `ElevationProfileDrawHelpers.kt` and `ElevationProfileOverlayComponents.kt` (`0` `strings*.xml` edits). |
| `1.0.86` | 2026-12-27 | Lane 3 Author (`ATT-10948`, `--as agent1`) | `ATT-10948` | Promoted `REQ-UI-2823` (`.1`–`.4`, symmetric with `TST-UI-2823` `v1.0.110`) to `[Verified]` after `:app:detekt` (`0` weighted issues, `detekt-baseline` `6591/6591`), `91/91` PASS across `25` suites (`20` modernized `ui/map/` suites + `ElevationProfileDrawHelpersTest` `3/3` + `ElevationProfileOverlayComponentsTest` `3/3` + `UiReflectionOnlyTestAuditContractTest` `5/5` + `SourceTextReadingAuditContractTest` `7/7` + `StaticTestHygieneContractTest` `5/5`), `-20` `app/ui-reflection-baseline.txt` (`147 -> 127`), and `-20` `app/tst-annotation-baseline.txt`. |
| `1.0.87` | 2026-12-27 | Lane 3 Author (`ATT-10948`, `--as agent1`) | `ATT-10948` | Stage 6 Bounce 1/5 heal on `REQ-UI-2823` (`.1`–`.4`, symmetric with `TST-UI-2823` `v1.0.111`): replaced local-copy assertions with production calls (`ElevationProfileZoomMath.distanceToCanvasX`/`canvasXToDistance`, `TelemetryChartSearch.resolveScrubSelection`, `TelemetryZoneMath.mapTelemetryValueToY`, `computeMarginalBarVerticalBounds`), restored `ATT-5311` out-of-domain filtering & empty-bin coverage, verified real rendered landscape/portrait pixel boundaries (`0` green histogram pixels when gated OFF vs `> 200` when ON, 72% plot-end parity, `50dp` start-padding alignment, Light+Dark `GradeLegend`/`drawElevationOverlayScrubDots` pixels, `scrollState.value > 0`) with zero production edits, eliminated all `23` compiler warnings (`!!` + `v2.createComposeRule`), and aligned `.1`–`.4` traceability. |
| `1.0.88` | 2026-12-27 | Lane 2 Author (`ATT-10947`, `--as agent1`) | `ATT-10947` | Added `[Planned]` `REQ-UI-2824` (`.1`–`.4`, linked to `TST-UI-2824` `v1.0.112`) for behavioral `v2.createComposeRule()` & JVM modernization of the remaining `21` reflection-only `ui/map/` `MapDetailLayout*` (`9`) and map-layer/behavior/screen (`12`) test files (`app/ui-reflection-baseline.txt` `-21` to `0` `ui/map/` entries), dedicated suites for `WorkoutPauseMapLayer.kt` and `WorkoutMapLayerModels.kt`, and Kover `CRITICAL_SUBSYSTEMS` (`ui_map`) gating (`0` production edits, `0` `strings*.xml` edits). |
| `1.0.89` | 2026-12-27 | Lane 2 Author (`ATT-10947`, `--as agent1`) | `ATT-10947` | Promoted `REQ-UI-2824` (`.1`–`.4`, symmetric with `TST-UI-2824` `v1.0.113`) to `[Verified]`: `91/91` PASS (`0` fail/skip) across all `26` targeted PlayDebug unit/Compose/audit suites (`21` modernized `ui/map/` + `WorkoutPauseMapLayerTest` + `WorkoutMapLayerModelsTest` + `UiReflectionOnlyTestAuditContractTest` + `SourceTextReadingAuditContractTest` + `StaticTestHygieneContractTest`), `30/30` Python `tools/test_generate_test_evidence.py` PASS (`ui_map` Kover floor `60.0%` line / `45.0%` branch vs measured `ui/map` `84.21%` line / `59.22%` branch), `:app:detekt` `0` issues, `check_static_analysis_baselines.py --require-pmd` PASS, `app/ui-reflection-baseline.txt` `127 -> 106` (`0` `ui/map/` entries), `app/tst-annotation-baseline.txt` `993 -> 972`, `0` production edits. |
| `1.0.90` | 2026-12-27 | Lane 1 Author (`ATT-10265`, `--as agent1`) | `ATT-10265` | Added `[Planned]` `REQ-UI-2825` (`.1`–`.3`, linked to `TST-UI-2825` `v1.0.112`) for `ATT-10177` `G-07`/`G-08` remediation: off-Main `AthleteProfileViewModel` analytics, tab-isolated range/state wiring, reactive `SP_UNITS` flow, `CancellationException`/HRV/query hygiene, `CardioPowerTrendsCard` narrow-width `coerceIn`/gesture fixes, $O(N)$ rolling trend & finite `.roundToInt()` guards, and `AthleteMetricsRepository` zone-delete reset & synchronized/off-Main lookup parity (`0` `strings*.xml` edits; `Rule 8.7`: net-new extracted helper filenames deferred until Stage 4). |
| `1.0.91` | 2026-12-27 | Lane 1 Author (`ATT-10265`, `--as agent1`) | `ATT-10265` | Promoted `REQ-UI-2825` (`.1`–`.3`, symmetric with `TST-UI-2825` `v1.0.113`) to `[Verified]` and grounded `AthleteProfileTabCollectors.kt` (`543` LoC), `AthleteProfileViewModelHelpers.kt` (`132` LoC), and `CardioPowerTrendsCanvasRenderer.kt` (`264` LoC; `AthleteProfileScreen.kt` `1,672 <= 1,735`, `AthleteMmpCurveCard.kt` `1,494 <= 1,500`, `AthleteProfileViewModel.kt` `1,368 <= 1,420`, `CardioPowerTrendsCard.kt` `341 <= 515`, `AthleteMetricsRepository.kt` `584 <= 590`, `SettingsDataStore.kt` `1,468 <= 1,475`): `208/208` Tier-1 targeted + `941/941` `auto_gate.py` dependent tests PASS across `80` suites, `:app:detekt` `0` weighted issues, `0` new compiler warnings, `-1` ratchet on `source-reading-baseline.txt` & `tst-annotation-baseline.txt`, 3 Robolectric `Rule 8.5` (`220.dp`/`360.dp` `130%` `en`/`de`/`pl`, Light + AMOLED) + 1 live `emulator-5554` PNG inspected via `read_file` (`0` crashes in `logcat -b crash`), SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-10265/`. |
| `1.0.92` | 2026-12-27 | Lane 1 Author (`ATT-10992`, `--as agent1`) | `ATT-10992` | Refined `[Planned]` `REQ-UI-2813` (`.1`–`.2`, linked to `TST-UI-2813` `v1.0.117`): strictly gate `PowerMeterCalibrationSection` zero-offset UI (hiding the entire card with zero empty shell when neither zero-offset nor crank-length is supported), resolve disconnected/null snapshots in `EditDeviceDialog` from persisted `data.powerFeatures` (instead of `offsetCompensationSupported = isConnected`), and gate `SensorSourceDialog` quick-calibration card on confirmed zero-offset support (`0` `strings*.xml` edits). |
| `1.0.93` | 2026-12-27 | Lane 1 Author (`ATT-10992`, `--as agent1`) | `ATT-10992` | Promoted `REQ-UI-2813` (`.1`–`.3`, symmetric with `TST-UI-2813` `v1.0.118`) to `[Verified]`: `28/28` Tier-1 targeted tests PASS across `5` suites (`EditDevicePowerMeterCalibrationUiTest 11/11`, `SensorSourceDialogPowerCalibrationUiTest 8/8`, `BTLEBikePowerControlPointTest 4/4`, `ANTBikePowerCalibrationTest 3/3`, `PowerMeterControlBridgeTest 2/2`), `4` compressed `Rule 8.5` PNGs (`de` `360dp` `130%` light, `de` dark disconnected, `en` light, live `emulator-5554` smoke `0` crashes) visually verified via `read_file`, SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-10992/` (`0` `strings*.xml` edits). |
| `1.0.94` | 2026-12-27 | Lane 2 Author (`ATT-10267`, `--as agent1`) | `ATT-10267` | Added `[Planned]` `REQ-UI-2826` (`.1`–`.4`, linked to `TST-UI-2826` `v1.0.119`) for `ATT-10177` `G-13`/`G-14`/`G-15` + 2026-12-17 Balkönchen remediation: `< 1,500` LoC monolith decomposition, `MorningHrvActions` & warning banner unification, `ExtremaDataRow.sensorType` lookup, per-frame Canvas hoisting + PMC/Body chart scrubbing & intermediate X-axis ticks (`§2.6`), `AthleteMetricsRepository` relocation to `repositories/` (`§2.5`), dead public API cleanup (`§1.12`), `306`-entry Detekt burn-down, `§5.4`/`REQ-PRO-132` test modernization, empty-state `@Preview`s (`§4`), and `@Tst` coverage expansion (`0` `strings*.xml` edits; `Rule 8.7`: net-new extracted `.kt` filenames deferred until Stage 4/5). |
| `1.0.95` | 2026-12-27 | Lane 2 Author (`ATT-10267`, `--as agent1`) | `ATT-10267` | Promoted `REQ-UI-2826` (`.1`–`.4`, symmetric with `TST-UI-2826` `v1.0.120`) to `[Verified]` with grounded extracted modules (`AthleteProfileBodyTab.kt` `767` LoC, `AthleteMetricTimeSeriesChart.kt` `582` LoC, `AthleteMmpCurveCanvas.kt` `631` LoC, `MorningHrvMeasurementAndResultCards.kt` `639` LoC; `AthleteProfileScreen.kt` `761` LoC, `AthleteMmpCurveCard.kt` `1,077` LoC, `MorningHrvCheckScreen.kt` `643` LoC, max slice file `MorningHrvHeaderComponents.kt` `1,427 < 1,500` LoC; relocated `repositories/AthleteMetricsRepository.kt` `618` LoC): `493/493` Tier-1 targeted PlayDebug unit/Compose/contract tests PASS (`0` fail/err/skip), `:app:detekt` `0` weighted issues (`app/detekt-baseline.xml` `6,591 -> 6,285`, `-306` pure deletions), `ui-reflection-baseline.txt` `-1`, `source-reading-baseline.txt` `-2`, `tst-annotation-baseline.txt` `-22`, `check_static_analysis_baselines.py --require-pmd` PASS, `9` `Rule 8.5` Light/Dark/AMOLED PNGs (2 scrubbed Robolectric + 7 live `emulator-5554` PNGs, `CRASH_BUFFER_LEN=0`, `FATAL_HITS=0`) visually verified via `read_file`, SHA-256 evidence bundle in `docs/engineering/test_evidence/tickets/ATT-10267/`. |
| `1.0.96` | 2026-12-28 | Lane 2 Author (`ATT-10267`, `--as agent1`) | `ATT-10267` | Stage 6 Bounce 1/5 heal on `REQ-UI-2826` (symmetric with `TST-UI-2826` `v1.0.121`): eliminated all `7` unnecessary `!!` compiler warnings in `AthleteMetricsPlotMath.kt` and `AthleteMmpCurveCard.kt` (`0` Kotlin warnings across all modified production files), cached `DateFormat` in `AthleteMetricsPlotMath.kt` and added `TimeZone.getDefault().id` to cache keys in `AthleteMetricsPlotMath.kt` & `CardioPowerTrendsPlotMath.kt` (`REQ-STB-021.4`) with locale+timezone unit tests, corrected `REQ-SET-135.2` -> `REQ-SET-135.7` cross-references (`Rule 8.7`), rebased cleanly onto `sprint/2026-12-27_03_Nacht` (`a5a0fe14`), and refreshed `docs/engineering/test_evidence/tickets/ATT-10267/`. |
| `1.0.97` | 2026-12-28 | Lane 3 Author (`ATT-10272`, `--as agent1`) | `ATT-10272` | Added and verified `REQ-UI-2827` (`.1`–`.4`, symmetric with `TST-UI-2827` `v1.0.122`) for `ATT-10176` `G-12`..`G-14`: relocated `SportingJourneyRepository` (`522` LoC) to `repositories/` behind `SportingJourneyDataPorts` (`273` LoC) & `SportingJourneySummaryQueries` (`684` LoC; `BASELINE_ALLOWED_UI_DB_CALLERS` `16 -> 15`), decomposed `>= 930 LoC` monoliths (`SportingJourneyPhysiologySection`/`TrendChart`, `SportingJourneyCardRenderer`/`CanvasSections`, `SportingJourneyRhythmChart`/`Canvas`, `WheelCircumferenceHistoryChart`/`ChartMath`), hoisted per-frame Compose `Canvas` allocations across 7 chart/radar files, removed dead `EquipmentSensorMatrixScreen`/`MatrixSectionHeader`, unused `allSensors` subscription, and 6 unused `EquipmentViewModel` APIs (`§1.12`), modernized all 9 `§5.4`/`REQ-PRO-132` UI tests + added `WheelSensorGuidanceDialog`/`BikeTypeSelector` behavioral tests & `@Tst` coverage (`source-reading` `68 -> 62`, `ui-reflection` `108 -> 105`, `tst-annotation` `951 -> 937`), burned down all `154` slice Detekt baseline entries (`6,285 -> 6,131`, `:app:detekt` `0` weighted issues, `0` Kotlin compiler warnings on modified production files), and verified `6` live `emulator-5554` `en`/`de` PNGs via `read_file` (`CRASH_COUNT=0`). |
