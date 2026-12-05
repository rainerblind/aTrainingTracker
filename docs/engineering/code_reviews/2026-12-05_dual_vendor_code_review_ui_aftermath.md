# Dual-Vendor Code & Architecture Review — `ui/aftermath/` (`2026-KW49`)

- **Jira Ticket**: `ATT-10090` (*Dual-Vendor Gemini and Claude Code Review - ui/aftermath/ (2026-KW49)*, Epic `ATT-232`, `tier-b`, 2 SP)
- **Date**: `2026-12-05`
- **Target Package**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/` (**116 production Kotlin files, 52,912 LoC**) + `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/` (**178 unit/UI test files, 46,322 LoC**)
- **Audited Commit SHA**: `66c9b556` (`sprint/2026-12-05_02_Spät`, post-`d28cb1a2` `ATT-10029` & `d1525000` KW49 remediation)
- **Governance Standard**: **ASPICE 4.0 SUP.1** (Quality Assurance — Independent Verification & Joint Code Review), `.agents/rules/aspice_governance.md` (`v1.0.34`), `docs/coding_standards.md` (`v1.0.3`), `docs/design_guidelines.md` (`v1.0.5`)
- **Review Status**: **`AUDITED_GEMINI_ONLY`** (`Rule 3.5` / `ATT-10095` / `ATT-8426`)

---

## 1. Dual-Vendor Provenance & Quota Transparency (`Rule 3.5` / `ATT-10095`)

| Pass | Vendor | Model | Status | Verifiable Provenance |
| :--- | :--- | :--- | :--- | :--- |
| **Pass A (Blind Audit)** | Google | **Gemini 4 Neon High** | `COMPLETED` | Lane 3 Author (`--as agent1`), conversation `dbed2d92-6f0c-42d3-a803-cfd8e40e9374`. Full 100% file-by-file audit across all **116/116** production files (`52,912 LoC`, 10 subpackages) and automated + targeted inspection of all **178/178** test files (`46,322 LoC`, 11 subpackages). Findings (`G-01`..`G-10`) frozen prior to Pass B probe inspection and Jira deduplication. |
| **Pass B (Independent Audit)** | Anthropic | **SKIPPED (`claude_quota_exhausted`)** | `SKIPPED (claude_quota_exhausted)` | Live read-only probe spawned at `2026-12-05T20:26:10Z` via `agentapi new-conversation --model=claude-opus-5-5-high` (`conv_id = eb4992fc-fd28-4b69-bfd7-209f74c49b0e`, `planModel = MODEL_PLACEHOLDER_M402`): `/tmp/att10090_claude_probe.txt` not created after `>7 min`, confirming active Anthropic third-party quota exhaustion. Corroborated by verified `HTTP 429 RESOURCE_EXHAUSTED` (`"Third-party quota reached... Resets in 4h16m50s"`, reset `~23:34Z`) captured at `19:17:14Z` in `34a7208d-8b05-453f-9ade-4ad47eaa112c/.system_generated/tasks/task-17.log` and prior probes `9569db15` (`ATT-10092`) & `001618df` (`ATT-10091`). Per `ATT-8426`, zero Claude findings were simulated or fabricated. |

> **Governance Follow-Up**: Because Anthropic Claude quota was exhausted (`~23:34Z` reset), `coverage_matrix.md` marks `ui/aftermath/` as `AUDITED_GEMINI_ONLY` so a future cycle with active Anthropic quota can backfill Pass B without hiding single-vendor provenance.

---

## 2. Scope, Quantitative Baseline & Static Analysis Evidence (`2026-KW49`)

### 2.1 Audited File Inventory (`116` Production Files, `52,912 LoC`)
- **Root `ui/aftermath/`** (**37 files, 17,276 LoC**): `WorkoutRepository.kt` (5,114), `TrackOnMapScreen.kt` (1,431), `WorkoutDetailTabbedContent.kt` (1,350), `WorkoutDataMapper.kt` (1,094), `FullScreenWorkoutMapOverlay.kt` (1,034), `WorkoutDetailTabConfig.kt` (857), `WorkoutDetailTabsConfigSheet.kt` (833), `FullScreenWorkoutMapScrubberPanel.kt` (624), `ActivityCarriageTimelineCard.kt` (579), `PolarH10RetrySyncBanner.kt` (474), `WorkoutRpeFeelSection.kt` (410), `StravaActivityData.kt` (402), `WorkoutMultiSourceSampleDiscovery.kt` (270), `WorkoutData.kt` (263), `LiveWorkoutCardOverlay.kt` (263), `ActivityCarriageTimelineCalculator.kt` (227), `CardioPowerDynamicsCard.kt` (223), `WorkoutDetailTabsConfigComponents.kt` (201), `RadarPassMarkerExtractor.kt` (193), `RadarTrafficSummaryCard.kt` (190), `WorkoutPathCursorExtractor.kt` (178), plus 16 model/provider/helper files.
- **`crop/`** (**3 files, 649 LoC**): `CropWorkoutScreen.kt` (418), `CropWorkoutViewModel.kt` (165), `CropWorkoutModels.kt` (66).
- **`editworkout/`** (**4 files, 2,949 LoC**): `EditWorkoutScreen.kt` (906), `EditWorkoutViewModel.kt` (830), `OfficialRaceResultFormCard.kt` (620), `RaceResultFormState.kt` (593).
- **`milestones/`** (**11 files, 8,060 LoC**): `MilestoneShowcaseComponents.kt` (1,319), `RaceHistoryEvaluator.kt` (1,066), `RaceHistoryCharts.kt` (1,051), `RaceHistoryEvaluationView.kt` (973), `RacesAndEpicsScreen.kt` (921), `ManualRaceEntrySheet.kt` (802), `ManualRaceEntryModels.kt` (449), `SameDayWorkoutOverlapSheet.kt` (432), `RacesAndEpicsViewModel.kt` (390), `StandaloneRaceCard.kt` (335), `MilestoneModels.kt` (322).
- **`periodlist/`** (**18 files, 9,089 LoC**): `PeriodSummaryCard.kt` (953), `HrvReadinessTrendMath.kt` (937), `HrvReadinessTrendCanvas.kt` (834), `HrvReadinessTrendCard.kt` (819), `PeriodsRepository.kt` (632), `PeriodMapScreen.kt` (599), `SpatialRegionEngine.kt` (594), `PeriodBarGraph.kt` (581), `YearlyContributionGrid.kt` (579), `DailyActivityStrip.kt` (488), `PeriodMapUtils.kt` (474), `PeriodsViewModel.kt` (428), `PeriodsTabsScreen.kt` (299), `PeriodData.kt` (289), `PeriodsScreen.kt` (200), `InteractivePeriodMap.kt` (187), `PeriodList.kt` (155), `HrvReadinessTrendChart.kt` (41).
- **`photos/`** (**4 files, 1,131 LoC**): `WorkoutPhotoStrip.kt` (411), `WorkoutPhotoPreviewBottomSheet.kt` (361), `WorkoutTimePhotoPickerSheet.kt` (317), `PhotoThumbnailSize.kt` (42).
- **`splits/`** (**3 files, 525 LoC**): `LapSplitVisualizer.kt` (320), `LapSplitCalculator.kt` (152), `LapSplitModels.kt` (53).
- **`workoutdetail/`** (**11 files, 6,142 LoC**): `WorkoutMmpCurveCard.kt` (1,406), `WorkoutPausesSection.kt` (1,108), `HrvThresholdSummaryCard.kt` (922), `HrvAlpha1ScatterChart.kt` (410), `WorkoutMmpCurveModels.kt` (401), `OfficialRaceResultSummaryCard.kt` (384), `HrvThresholdEstimator.kt` (375), `HrvAlpha1ScatterCard.kt` (340), `SwimWorkoutAdjustCard.kt` (286), `HrvDurabilityCard.kt` (270), `HrvDurabilityCalculator.kt` (240).
- **`workoutlist/`** (**15 files, 4,671 LoC**): `WorkoutSummary.kt` (879), `WorkoutFilterBottomSheet.kt` (679), `WorkoutSummariesTabbedScreen.kt` (507), `ActiveFilterChipsRow.kt` (394), `WorkoutSummariesViewModel.kt` (338), `WorkoutSummaryCompact.kt` (332), `WorkoutTabsScreen.kt` (332), `WorkoutFilterCriteria.kt` (318), `WorkoutDeletionProgressDialog.kt` (251), `WorkoutList.kt` (147), `WorkoutListActions.kt` (137), `DeleteOldWorkoutsDialog.kt` (123), `WorkoutDeletionNotificationManager.kt` (114), `WorkoutCardUiState.kt` (75), `WorkoutDeleteDialog.kt` (45).
- **`zones/`** (**10 files, 2,420 LoC**): `TelemetryHistogramCalculator.kt` (468), `TelemetryHistogramChart.kt` (468), `ZoneDistributionCalculator.kt` (437), `ZoneDistributionStackedBar.kt` (293), `ZoneDistributionColumnChart.kt` (215), `ZoneDistributionCard.kt` (212), `ZoneDistributionModels.kt` (159), plus 3 sport-zone card wrappers (`GradeZoneDistributionCard`, `HeartRateZoneDistributionCard`, `PowerZoneDistributionCard`, 56 LoC each).

### 2.2 KW49 Unit Tests, Kover Coverage & Static Analysis Baselines
- **KW49 Unit Test Evidence (`docs/engineering/test_evidence/weekly_2026_KW49.json`)**:
  - Global suite: **9,762 / 9,762 PASS** (`0` failures, `0` errors, `0` skipped).
  - `com.atrainingtracker.trainingtracker.ui.aftermath.*` slice: **178 test classes, 932 / 932 passed test methods** (`0` failures, `0` errors, `0` skipped).
- **KW49 Global Kover Coverage**: **`89.34%` Line / `69.67%` Branch**.
  - **Governance Blindspot (`G-09`)**: `com.atrainingtracker.trainingtracker.ui.aftermath` (52.9k LoC — largest UI subsystem in the app) is **excluded** from `critical_packages` in `weekly_2026_KW49.json` (only `tracker`, `filters`, `devices`/`sensor` are enforced).
- **Automated Safety Linters (`tools/lint_*.py`)**:
  - `lint_cursor_safety.py`: **PASS**
  - `lint_lifecycle_safety.py`: **PASS**
  - `lint_safe_enum.py`: **PASS**
- **Static Analysis Baselines (`ui/aftermath/` slice)**:
  - `app/detekt-baseline.xml`: **1,339 baselined entries** across the 116 production files (`MagicNumber`: 462, `MaxLineLength`: 421, `LongMethod`: 119, `CyclomaticComplexMethod`: 95, `ReturnCount`: 67, `WildcardImport`: 58, `ComplexCondition`: 21, `NestedBlockDepth`: 17, `TooGenericExceptionCaught`: 16, `MatchingDeclarationName`: 11, `NewLineAtEndOfFile`: 11, `LongParameterList`: 10, `SwallowedException`: 8, `UnusedParameter`: 8, `LoopWithTooManyJumpStatements`: 6, `TooManyFunctions`: 2, `ForbiddenComment`: 1, `LargeClass`: 1, plus 2 single-count rules). Top offenders: `WorkoutRepository.kt` (234), `WorkoutDataMapper.kt` (66), `workoutdetail/WorkoutMmpCurveCard.kt` (53), `milestones/RaceHistoryEvaluator.kt` (46), `periodlist/DailyActivityStrip.kt` (44), `periodlist/HrvReadinessTrendCard.kt` (43), `periodlist/PeriodMapUtils.kt` (35), `periodlist/PeriodBarGraph.kt` (32), `workoutdetail/HrvThresholdSummaryCard.kt` (31), `periodlist/PeriodSummaryCard.kt` (30).
  - `app/lint-baseline.xml`: **0** entries for `ui/aftermath/`.
  - `app/pmd-baseline.xml`: **0** entries for `ui/aftermath/`.

---

## 3. Reconciled Findings (`G-01` – `G-10`)

### `G-01` [Critical] — Stale Activity-Scoped `CropWorkoutViewModel` (Re-Crop Data-Corruption Risk), Null-Island `(0.0, 0.0)` & `§2.4` Apex Divergence in `cropWorkout`
- **Files**: `crop/CropWorkoutScreen.kt:74-80, :198`, `crop/CropWorkoutViewModel.kt:47-55`, `editworkout/EditWorkoutScreen.kt:569`, `WorkoutRepository.kt:3422-3424, :3521, :3584-3591, :3621-3636`
- **Details**:
  1. `CropWorkoutScreen.kt:74-80` creates `CropWorkoutViewModel` via `viewModel(key = "crop_$workoutId")` in the hosting Activity's `ViewModelStore` and never clears it on dismiss. Reopening Crop on the same workout after a crop or cancel skips `init { loadData() }` and displays **stale pre-crop `points`, `startIndex`, and `endIndex`** — submitting a second crop against already-pruned rows risks corrupting or mis-trimming the workout.
  2. `WorkoutRepository.kt:3422-3424` (`getCropSamplePoints`) admits `(0.0, 0.0)` Null-Island coordinates (`§5.9`), poisoning crop map preview bounds (`:3587`), start/end extrema (`:3610-3618`), and apex calculation (`:3621-3636`).
  3. `WorkoutRepository.kt:3621-3636` computes post-crop apex via naive farthest-from-start (`Location.distanceBetween` allocating `FloatArray(1)` per sample) instead of `WorkoutClusterEngine.findApexFromPoints(...)`, violating `§2.4` 3-way spatial fingerprint parity for point-to-point $A \to B$ workouts; `:3521` also writes crash-recovery JSON via unescaped string interpolation (`"fileBaseName":"$baseFileName"`).
  4. `CropWorkoutScreen.kt:198` hardcodes `bSportType = BSportType.BIKE` in the preview `MapTrack` for all sports.
- **Remediation**: `ATT-10153` (`Bug`, `tier-a`, 3 SP, Epic `ATT-235`; cross-ref `ATT-10144`).

### `G-02` [Critical] — Numerical Crash & OOM Hazards (`NaN` / `Infinity` / Unbounded Array Allocation) in Histograms, HRV Thresholds & Summary Cards
- **Files**: `zones/TelemetryHistogramCalculator.kt:194-212, :428-448`, `workoutdetail/HrvThresholdEstimator.kt:177-194`, `workoutdetail/HrvThresholdSummaryCard.kt:628, :652, :759-760, :810`, `CardioPowerDynamicsCard.kt:144, :152, :187, :193, :199, :205`, `periodlist/PeriodBarGraph.kt:271, :277, :286, :291, :293, :300, :302`
- **Details**:
  1. `TelemetryHistogramCalculator.kt:194-212` (`calculateGradeHistogram`): computes `numBins = ((dataMax - dataMin) / effectiveBinWidth).coerceAtLeast(1)` and allocates `LongArray(numBins)` with zero `.isFinite()` guard and zero upper bin-count ceiling; an extreme altitude/grade glitch or `Infinity`/`NaN` triggers an unbounded allocation (`OutOfMemoryError`) or `NegativeArraySizeException`.
  2. `TelemetryHistogramCalculator.kt:428-448` (`calculateLinearHistogram`): guards via `if (v < dataMin || v > dataMax) continue` — because IEEE-754 `NaN < x` and `NaN > x` are both **`false`**, `Double.NaN` bypasses the check, coerces `rawIdx` to `0`, and silently corrupts bin 0 with phantom duration.
  3. `HrvThresholdEstimator.kt:177-194` lacks `.isFinite()` checks on `intensity`/`alpha1`; `NaN` causes `ssXx < 1e-6` to evaluate `false` and emits `NaN` thresholds that crash `HrvThresholdSummaryCard.kt:628, :652, :759-760, :810` via `.roundToInt()` (`IllegalArgumentException`).
  4. `CardioPowerDynamicsCard.kt` (6 sites) and `PeriodBarGraph.kt` (7 sites) invoke `.roundToInt()` without `.isFinite()` guards on persisted/computed `Double` values.
- **Remediation**: `ATT-10153` (`Bug`, `tier-a`, 3 SP, Epic `ATT-235`).

### `G-03` [Critical] — Main-Thread Synchronous SQLite & Heavy Spatial Scoring (`EditWorkoutViewModel`), Main-Thread List Filtering/Sorting (`WorkoutSummariesViewModel`) & Unchecked Async Failure (`SwimWorkoutAdjustCard`)
- **Files**: `editworkout/EditWorkoutViewModel.kt:85, :327, :359, :409-413, :435, :720-754`, `workoutlist/WorkoutSummariesViewModel.kt:91-95, :142-156, :163-188, :328`, `workoutdetail/SwimWorkoutAdjustCard.kt:89-101`
- **Details**:
  1. `EditWorkoutViewModel.kt:85` runs synchronous SQLite `equipmentRepository.equipmentList` on the Main thread inside the ViewModel constructor AND caches a stale snapshot forever (unlike `sportTypesList` getter `:83-84`).
  2. `EditWorkoutViewModel.kt:720-754` (`fetchClusterSuggestions`) launches on **`Dispatchers.Main`** on every 500 ms debounce tick, running synchronous DB queries (`discoveryManager.getLinkedSportTypeIds`), polyline decoding (`decodePolylineOrNull`), and full spatial `WorkoutClusterEngine.getClusterScores(...)` across all clusters on the UI thread; `:327, :359, :409-413, :435` also perform synchronous DB lookups on Main.
  3. `WorkoutSummariesViewModel.kt:163-188` filters and sorts the entire workout history inside `combine(...)` on `Dispatchers.Main` (missing `.flowOn(Dispatchers.Default)`), `:328` swallows `CancellationException` in `saveAsRoute()`, and `:91-95` vs `:142-156` races DataStore filter restoration against user filter edits.
  4. `SwimWorkoutAdjustCard.kt:90-100` updates `selectedPoolLength`/`selectedLengths` optimistically and ignores the `Boolean` return value of `onAdjust(...)`, leaving UI displaying unsaved values if persistence fails.
- **Remediation**: `ATT-10154` (`Bug`, `tier-a`, 5 SP, Epic `ATT-235`).

### `G-04` [Major] — Coroutine Cancellation Swallowing (`19` Suspend Sites), Unregistered Singleton `BroadcastReceiver`s & Unbounded Eager `CoroutineScope`s
- **Files**: `WorkoutRepository.kt:172, :221-226, :288-289, :3016, :3122-3125, :3207-3387, :3884-3935, :4205-4362, :5105`, `periodlist/PeriodsRepository.kt:69-86, :421-600`, `TrackOnMapScreen.kt:394`
- **Details**:
  1. `WorkoutRepository.kt` swallows `CancellationException` across **19 `suspend` function sites** (`getOrComputeCardioPowerDynamics`, `backfillHistoricalClimbs`, `cleanupCorruptedWorkoutClimbs`, `deduplicateHistoricalClimbs`, `loadAllWorkouts`, `splitLapAtSample`, `deleteLap`, `isWorkoutHrvSmoothed`), plus `TrackOnMapScreen.kt:394` (`runCatching` inside `withContext(Dispatchers.IO)`).
  2. `WorkoutRepository.kt:3122-3125` registers `workoutUpdateReceiver` (`LocalBroadcastManager`) and `exportStatusUpdateReceiver` (`ContextCompat.registerReceiver`), but `resetForTesting()` (`:221-226`) never unregisters either receiver; `WorkoutRepository` implements `CoroutineScope` directly (`:172, :289`) with 51 hardcoded `Dispatchers.*` references.
  3. `PeriodsRepository.kt:69-86` maintains an unmanaged `CoroutineScope(defaultDispatcher + SupervisorJob())` with `SharingStarted.Eagerly`, recomputing all 4 period granularities (`DAY`/`WEEK`/`MONTH`/`YEAR`) across full workout history on every `allWorkouts` update even when Periods is unopened; 7 `catch (e: Exception)` blocks (`:421-600`) lack structured cancellation handling.
- **Remediation**: `ATT-10154` (`Bug`, `tier-a`, 5 SP, Epic `ATT-235`).

### `G-05` [Major] — Conditional `?.collectAsState()` Invocations, Per-Item `WorkoutSummary` DataStore/IO Fan-Out, Non-Lifecycle Collectors & Canvas Draw-Frame Allocations
- **Files**: `PolarH10RetrySyncBanner.kt:114, :161`, `periodlist/PeriodMapScreen.kt:122-123, :130-132`, `workoutlist/WorkoutSummary.kt:162-242`, `workoutlist/WorkoutList.kt:80`, `TrackOnMapScreen.kt:284-296, :331, :381`, `editworkout/EditWorkoutScreen.kt:128-131, :241`, `crop/CropWorkoutScreen.kt:82`, `workoutdetail/WorkoutMmpCurveCard.kt:867, :923, :1150, :1163, :1200, :1209, :1217`, `periodlist/HrvReadinessTrendCard.kt:536`
- **Details**:
  1. `PolarH10RetrySyncBanner.kt:161` and `PeriodMapScreen.kt:122-123` call `.collectAsState()` conditionally behind nullable safe-call chains (`?.`), risking Compose slot-table instability if nullable inputs change; `PeriodMapScreen.kt:130-132` allocates 3 un-remembered formatter instances on every recomposition.
  2. `WorkoutSummary.kt:162-164` unconditionally subscribes to `TuningPreferencesDataStore.tuningConfigFlow.collectAsState(initial = TuningConfig())` inside every visible `LazyColumn` card even when `WorkoutList.kt:140` already passes `tuningConfig`; `:168-242` launches up to 5 separate `produceState` IO queries per visible card on scroll, and `workoutPhotos` (`:172`) re-queries SQLite whenever `exportStatuses` changes.
  3. 25 non-lifecycle `.collectAsState()` calls across 9 files continue active flow collection while backgrounded instead of `collectAsStateWithLifecycle()`.
  4. `WorkoutMmpCurveCard.kt` allocates 3 `Path()`, 3 `PathEffect.dashPathEffect(...)`, and `Brush.verticalGradient(...)` on every draw frame during interactive scrubbing; `HrvReadinessTrendCard.kt:536` allocates `PathEffect.dashPathEffect(...)` per frame.
- **Remediation**: `ATT-10155` (`Verbesserung`, `tier-b`, 3 SP, Epic `ATT-235`).

### `G-06` [Major] — Uncached Native `Bitmap` Decoding Churn & Unsafe Force Unwraps (`!!`) in Photo, Milestone & Period Components
- **Files**: `photos/WorkoutPhotoStrip.kt:341-369`, `photos/WorkoutPhotoPreviewBottomSheet.kt:194-216`, `photos/WorkoutTimePhotoPickerSheet.kt:245-246`, `milestones/MilestoneShowcaseComponents.kt:840-875`, `milestones/RaceHistoryEvaluator.kt:788-790`, `periodlist/DailyActivityStrip.kt:248`, `periodlist/YearlyContributionGrid.kt:448`
- **Details**:
  1. `WorkoutPhotoStrip`, `WorkoutPhotoPreviewBottomSheet`, `WorkoutTimePhotoPickerSheet`, and `MilestoneShowcaseComponents` decode native `Bitmap`s (up to `1200x1200` / ~5.8 MB per thumbnail) in per-item `LaunchedEffect`s with zero shared `LruCache`, causing repeated disk decode churn and native heap spikes on scroll.
  2. Five production `!!` force unwraps (`WorkoutPhotoStrip.kt:365`, `WorkoutTimePhotoPickerSheet.kt:246`, `RaceHistoryEvaluator.kt:788-790`, `DailyActivityStrip.kt:248`, `YearlyContributionGrid.kt:448`) instead of safe local `val` capture / `mapNotNull`.
- **Remediation**: `ATT-10155` (`Verbesserung`, `tier-b`, 3 SP, Epic `ATT-235`).

### `G-07` [Major] — `WorkoutRepository.kt` (5,114 LoC) & `PeriodsRepository.kt` Misplaced in `ui/aftermath/`, `§2.5` Direct SQLite/Cursor Coupling (`251` Sites) & Unscoped `PreferenceManager`
- **Files**: `WorkoutRepository.kt` (5,114 LoC), `WorkoutDataMapper.kt` (1,094 LoC), `WorkoutPathCursorExtractor.kt`, `WorkoutMultiSourceSampleDiscovery.kt`, `EquipmentDataProvider.kt`, `SportDataProvider.kt`, `WorkoutMmpRepositoryHelper.kt`, `periodlist/PeriodsRepository.kt:545, :598`
- **Details**:
  1. `WorkoutRepository.kt` (**5,114 LoC**, 234 Detekt baseline entries) and `PeriodsRepository.kt` (632 LoC) reside inside `ui/aftermath/` instead of `repositories/`, acting as a massive God class owning list state, crop transactions, lap mutations, MMP benchmarks, HRV thresholds, cardio-power backfill, climb backfill/dedup, photo queries, race results, and export broadcasts.
  2. Raw `SQLiteDatabase`/`Cursor` and `*DatabaseManager` internals appear across 7 `ui/aftermath/` files (`251` total pattern hits; `WorkoutRepository.kt` 132, `WorkoutDataMapper.kt` 33, `WorkoutPathCursorExtractor.kt` 12, `EquipmentDataProvider.kt` 7, `SportDataProvider.kt` 4, `WorkoutMmpRepositoryHelper.kt` 4, `WorkoutMultiSourceSampleDiscovery.kt` 3), violating `§2.5` encapsulation (cross-ref `ATT-10139`, `ATT-10145`).
  3. `WorkoutRepository.kt:3175, :3206, :3287, :3370` and `PeriodsRepository.kt:545, :598` read raw `androidx.preference.PreferenceManager.getDefaultSharedPreferences(...)` instead of `SettingsDataStore`/`MyPreferenceManager`.
- **Remediation**: `ATT-10157` (`Verbesserung`, `tier-b`, 5 SP, Epic `ATT-6033`; cross-ref `ATT-10139`, `ATT-10145`).

### `G-08` [Major] — `docs/design_guidelines.md` & `§1.1`/`§4`/`§5.3`/`§5.4` Violations: Hardcoded Strings & Units, Sub-`48.dp` Touch Targets, Raw `Color.White`/`Black`, Red Solid Crop CTA & Dialog Styling
- **Files**: `workoutdetail/HrvThresholdSummaryCard.kt:785-789, :791, :847`, `periodlist/PeriodBarGraph.kt:269-304`, `milestones/RaceHistoryEvaluator.kt:513-530`, `crop/CropWorkoutScreen.kt:109-123`, `workoutdetail/SwimWorkoutAdjustCard.kt:217, :222, :245, :250, :263, :277`, `CardioPowerDynamicsCard.kt:113`, `FullScreenWorkoutMapScrubberPanel.kt:268, :424`, `WorkoutRpeFeelSection.kt:266, :355`, `milestones/RaceHistoryEvaluationView.kt:820, :835`, `milestones/StandaloneRaceCard.kt:193, :206`, `periodlist/PeriodsTabsScreen.kt:267`, `photos/WorkoutPhotoStrip.kt:235`, `splits/LapSplitVisualizer.kt:263, :277`, `workoutdetail/WorkoutMmpCurveCard.kt:796`, `workoutlist/WorkoutFilterBottomSheet.kt:340, :369`, `photos/WorkoutTimePhotoPickerSheet.kt:284, :286, :304, :311`, `periodlist/InteractivePeriodMap.kt:148, :173`, `periodlist/PeriodSummaryCard.kt:368, :808`, `zones/TelemetryHistogramChart.kt:408`, `periodlist/PeriodList.kt:144`
- **Details**:
  1. **Hardcoded Unlocalized Strings & Manual Unit Math (`§1.1` / `§4`)**: `HrvThresholdSummaryCard.kt:785-789` injects English literals (`"MRT (-45 s)"`, `"Step Steady-State"`, `"Consensus Median"`) into the Power Zone confirmation dialog; `PeriodBarGraph.kt:269-304` and `RaceHistoryEvaluator.kt:513-530` perform inline `"ft"`/`"m"`/`"mi"`/`"km"`/`"h"` formatting and unit division; `SwimWorkoutAdjustCard.kt:222, :250` hardcodes `contentDescription = "-"`/`"+"`.
  2. **Sub-`48.dp` Touch Targets (`17` sites across `12` files)**: `IconButton`/`FilledTonalIconButton` explicitly constrained to `18.dp` (`WorkoutFilterBottomSheet`), `24.dp` (`WorkoutRpeFeelSection`, `LapSplitVisualizer`, `WorkoutMmpCurveCard`), `32.dp` (`CardioPowerDynamicsCard`, `FullScreenWorkoutMapScrubberPanel`, `WorkoutPhotoStrip`), `36.dp` (`SwimWorkoutAdjustCard`, `RaceHistoryEvaluationView`, `StandaloneRaceCard`, `PeriodsTabsScreen`), and `44.dp` (`FullScreenWorkoutMapScrubberPanel`).
  3. **M3 Dialog/CTA & Theme Parity (`§5.3` / `§5.4`)**: `CropWorkoutScreen.kt:109-123` uses a solid red-filled `Button(containerColor = error)` in the sheet action bar without `maxLines = 1, softWrap = false`; `HrvThresholdSummaryCard.kt:791, :847` omits `containerColor = surface, tonalElevation = 0.dp`; raw `Color.White`/`Color.Black` in 4 files; `@Preview`s in `SwimWorkoutAdjustCard` and `PeriodList` wrap in raw `MaterialTheme` instead of `ATrainingTrackerTheme`.
- **Remediation**: `ATT-10156` (`Verbesserung`, `tier-b`, 3 SP, Epic `ATT-6033`).

### `G-09` [Major] — Test Suite Validity (`§5.4` / `REQ-PRO-132`), Flaky `Thread.sleep`, `17` Untested Large Modules & Kover `critical_packages` Blindspot
- **Files**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/**` (`178` test files, `46,322 LoC`), `editworkout/EditWorkoutClassificationLayoutContractTest.kt:37`, `WorkoutRepositoryDeferredExportTest.kt:215, :236, :308`
- **Details**:
  1. **`§5.4` Source-Text UI Grep Violation**: `EditWorkoutClassificationLayoutContractTest.kt:37` reads `EditWorkoutScreen.kt` via `file.readText()` to assert Compose tokens (`RoundedCornerShape(10.dp)`, `.weight(1f)`, `0.38f`, `onCheckedChange = null`).
  2. **`REQ-PRO-132` Reflection-Only UI Stubs**: **35 / 178** test files rely solely on `Class.forName("...Kt")` method-signature reflection without `createComposeRule()` (only **27 / 178** exercise Compose UI rendering).
  3. **Flaky Wall-Clock Sleep**: `WorkoutRepositoryDeferredExportTest.kt:215, :236, :308` uses **3 `Thread.sleep(...)`** calls.
  4. **Traceability & Scenario-Gap Blindspots**: Only **4 / 178** test files carry `@Tst(...)` annotations; **17** production files (`>= 100 LoC`, up to `1,319 LoC`, including `MilestoneShowcaseComponents.kt`, `RaceHistoryCharts.kt`, `FullScreenWorkoutMapOverlay.kt`, `RaceHistoryEvaluationView.kt`, `HrvReadinessTrendCanvas.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `ManualRaceEntryModels.kt`, `SameDayWorkoutOverlapSheet.kt`, `HrvAlpha1ScatterCard.kt`, `SwimWorkoutAdjustCard.kt`, `CardioPowerDynamicsCard.kt`, `RadarPassMarkerExtractor.kt`, `WorkoutPathCursorExtractor.kt`) have zero direct unit/UI test references across `app/src/test/`; and `com.atrainingtracker.trainingtracker.ui.aftermath` is omitted from Kover `critical_packages`.
- **Remediation**: `ATT-10158` (`Verbesserung`, `tier-b`, 3 SP, Epic `ATT-6033`).

### `G-10` [Minor] — Monolithic File Proliferation (`10` Files `> 1,000 LoC`) & Heavy Detekt Baseline Debt (`1,339` Suppressed Entries)
- **Files**: `WorkoutRepository.kt` (5,114 LoC), `TrackOnMapScreen.kt` (1,431), `workoutdetail/WorkoutMmpCurveCard.kt` (1,406), `WorkoutDetailTabbedContent.kt` (1,350), `milestones/MilestoneShowcaseComponents.kt` (1,319), `workoutdetail/WorkoutPausesSection.kt` (1,108), `WorkoutDataMapper.kt` (1,094), `milestones/RaceHistoryEvaluator.kt` (1,066), `milestones/RaceHistoryCharts.kt` (1,051), `FullScreenWorkoutMapOverlay.kt` (1,034), `app/detekt-baseline.xml` (1,339 `ui/aftermath/` entries)
- **Details**:
  - Ten production files in `ui/aftermath/` exceed 1,000 LoC (topped by 5,114-LoC `WorkoutRepository.kt`), and `app/detekt-baseline.xml` suppresses **1,339** entries in `ui/aftermath/`, including 119 `LongMethod`, 95 `CyclomaticComplexMethod`, 16 `TooGenericExceptionCaught`, 8 `SwallowedException`, and 1 `LargeClass`.
- **Remediation**: `ATT-10157` (`Verbesserung`, `tier-b`, 5 SP, Epic `ATT-6033`).

---

## 4. 100% Finding-to-Ticket Traceability Matrix (Zero Unmapped Findings)

All **10 / 10** findings (`3 Critical`, `6 Major`, `1 Minor`) are deduplicated against open Sprint/Backlog tickets (`ATT-10111`..`ATT-10116`, `ATT-10134`..`ATT-10152`) and mapped **100%** to **6** Product Backlog tickets (`Rule 5.1`, Follow-up linked to `ATT-10090`, canonical Fibonacci SP, explicit `customfield_10206` risk tiers):

| Finding ID | Severity | Vendor | Remediation Ticket | Type | Tier | SP | Epic | Cross-Refs |
| :--- | :--- | :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| **`G-01`** | Critical | Gemini | **`ATT-10153`** | Bug | `tier-a` | 3 | `ATT-235` | `ATT-10144` |
| **`G-02`** | Critical | Gemini | **`ATT-10153`** | Bug | `tier-a` | 3 | `ATT-235` | — |
| **`G-03`** | Critical | Gemini | **`ATT-10154`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-04`** | Major | Gemini | **`ATT-10154`** | Bug | `tier-a` | 5 | `ATT-235` | — |
| **`G-05`** | Major | Gemini | **`ATT-10155`** | Verbesserung | `tier-b` | 3 | `ATT-235` | — |
| **`G-06`** | Major | Gemini | **`ATT-10155`** | Verbesserung | `tier-b` | 3 | `ATT-235` | — |
| **`G-07`** | Major | Gemini | **`ATT-10157`** | Verbesserung | `tier-b` | 5 | `ATT-6033` | `ATT-10139`, `ATT-10145` |
| **`G-08`** | Major | Gemini | **`ATT-10156`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |
| **`G-09`** | Major | Gemini | **`ATT-10158`** | Verbesserung | `tier-b` | 3 | `ATT-6033` | — |
| **`G-10`** | Minor | Gemini | **`ATT-10157`** | Verbesserung | `tier-b` | 5 | `ATT-6033` | — |

**Unmapped Findings**: **0 / 10 (`100%` mapped)**.
