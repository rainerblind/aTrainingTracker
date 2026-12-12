# Living Test Specification: Jubilee Milestones & App Reviews

**Document ID**: `DOC-TST-REVIEWS`  
**Version**: 1.0.38  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Reviewed (delta since 01b17236)  

**Domain**: `aftermath_reviews`  
**Prefixes**: `REV`  
**Scope**: Milestone workout auto-naming, jubilee achievements, Google Play in-app reviews, athlete feedback, and supporter tier promotions.  
**Total Tests**: 29

---

### TST-REV-001: **Sport-Specific Milestone Workout Counter Unit Test** [Verified]
- **Requirement(s)**: `REQ-REV-001`
- **Component**: `WorkoutSummariesDatabaseManager.java`, `MilestoneAutoNamingManager.kt`
- **Jira**: `ATT-2308`
- **Test Description**: 1. Insert 99 finished Bike workouts and 99 finished Run workouts. 2. Verify `getFinishedWorkoutCountForSport` returns 99 for each sport. 3. Insert 1 finished Bike workout (hitting 100). 4. Verify Bike counter reaches 100 while Run remains 99. 5. Verify milestone threshold evaluator returns true for 100, 250, 500, 1000, 1500 and false for non-milestone counts.

### TST-REV-002: **Dynamic Milestone Auto-Naming Title Formatting & Export Propagation Contract Test** [Verified]
- **Requirement(s)**: `REQ-REV-002`
- **Component**: `MilestoneAutoNamingManager.kt`, `WorkoutAutoNamingHelper.kt`
- **Jira**: `ATT-2308`
- **Test Description**: 1. Format title for 100th Bike workout with base cluster name "Hausrunde". 2. Verify formatted title matches localized string pattern "[Count]. [SportName]: [ClusterName]" (e.g. "100. Radfahrt: Hausrunde"). 3. Verify title is persisted in `WorkoutSummaries.WORKOUT_NAME` prior to export.

### TST-REV-003: **First-Jubilee Celebration Dialog Tier Gating, Reordering & Intent Dispatch Contract Test** [Verified]
- **Requirement(s)**: `REQ-REV-003`
- **Component**: `FirstJubileeCelebrationDialog.kt`
- **Jira**: `ATT-2308`, `ATT-5401`, `ATT-5399`, `ATT-5467`, `ATT-5659`, `ATT-5658`
- **Test Description**: 1. Launch dialog in Free and Pioneer tier modes. 2. Verify top-to-bottom ordering: milestone message, email feedback prompt and button, Play Store review prompt and button, and financial development support card at the bottom. 3. Launch dialog with active paid Pro tier (Bronze, Silver, Gold, Diamond). 4. Verify financial support card is cleanly hidden, while email and Play Store sections remain visible. 5. Trigger review action and verify visible outcome: verify `Context.findActivity()` resolution, and ensure that in debug mode, or if `launchReviewFlow` terminates immediately (< 300ms) or without Activity, `openPlayStorePage(context)` fallback is immediately launched.

### TST-REV-004: **Single-Prompt Invariant & Zero-Spam Re-prompt Suppression Test** [Verified]
- **Requirement(s)**: `REQ-REV-004`
- **Component**: `SettingsDataStore.kt`, `MilestoneAutoNamingManager.kt`
- **Jira**: `ATT-2308`
- **Test Description**: 1. Verify initial `has_shown_first_jubilee_prompt` is false. 2. Trigger first jubilee celebration dialog and verify flag is persisted as true. 3. Trigger subsequent milestone (e.g. 250th Bike or 100th Run). 4. Verify title is formatted with milestone prefix but celebration dialog is never triggered again.

### TST-REV-005: **9-Locale Localization Parity & String Resource Verification** [Verified]
- **Requirement(s)**: `REQ-REV-002`, `REQ-REV-003`
- **Component**: `res/values/strings.xml`, `TranslationParityTest.kt`
- **Jira**: `ATT-2308`, `ATT-5467`, `ATT-5659`, `ATT-5658`
- **Test Description**: Run `TranslationParityTest` (`TST-LOC-001`) asserting that all milestone title templates, dialog headers, review button labels, email body strings, transitional feedback prompts (`jubilee_email_feedback_prompt`, `jubilee_review_prompt`), and supporter appeal texts exist with 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, and PT with valid literal linebreaks, matching format specifiers, and zero decorative inline Unicode emojis.

### TST-REV-006: **SupporterDebugSection Jubilee Preview Trigger Contract Test** [Verified]
- **Requirement(s)**: `REQ-REV-005`
- **Component**: `SupporterDebugSection.kt`
- **Jira**: `ATT-2308`
- **Test Description**: 1. Verify preview button is present when `BuildConfig.DEBUG == true`. 2. Tap preview button and verify mock celebration dialog opens. 3. Confirm `has_shown_first_jubilee_prompt` remains unmutated in DataStore.

### TST-REV-007: **Map Snapshot Share Pager Stability, Header Deduplication & Navigation Restoration Contract Test** [Verified]
- **Requirement(s)**: `REQ-REV-006`
- **Component**: `WorkoutDetailTabbedContent.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutShareBottomSheetContractTest.kt`, `MapDetailLayoutSnapshotContractTest.kt`
- **Jira**: `ATT-6322`, `ATT-6685`, `ATT-7316`
- **Test Description**: 1. Verify `WorkoutDetailTabbedContent.kt` does not pass `pagerState.currentPage` to `LaunchedEffect(pendingAutoShare, mapTabIndex)` and invokes `scrollToPage(mapTabIndex)`. 2. Verify `WorkoutDetailTabbedContent` captures `originPageIndex` and restores it on snapshot completion. 3. Verify `TrackOnMapScreen` propagates `onSnapshotComplete` and list containers (`WorkoutSummariesTabbedScreen`, `WorkoutSummariesListFragment`, `WorkoutClustersScreen`) wire it to dismiss the detail screen when `initialAutoShareSnapshot == true`. 4. Verify `MapDetailLayout` supports `showHeader: Boolean = true`, records `headerLayer` offscreen when `showHeader == false`, and `WorkoutDetailTabbedContent` passes `showHeader = false`. 5. *UI-Thread GraphicsLayer Rasterization & Try-Finally Cleanup Contract Test (TST-REV-007.5 / ATT-6685)*: Verify in `MapDetailLayout.kt` that `headerLayer.toImageBitmap()`, `elevationLayer.toImageBitmap()`, and `analyticsLayer.toImageBitmap()` are executed directly on the UI dispatcher without `withContext(Dispatchers.Default)`, that downstream `combineWorkoutAndShare` executes safely, and that `onSnapshotReady` encapsulates execution in a `try-catch-finally` block ensuring `isSharing` is reset to `false` and `onSnapshotComplete?.invoke()` is called under all execution paths. 6. *ForgottenCoroutineScopeException & NonCancellable Share Safety Contract Test (TST-REV-007.6 / ATT-7316)*: Verify in `MapDetailLayout.kt` that `executeSnapshotCaptureAndShare` executes `shareAction` within `NonCancellable`, safely catches and ignores `CancellationException` and `ForgottenCoroutineScopeException` without routing to `onError` (preventing false `R.string.error_sharing_failed` toasts), and ensures `onFinally` is executed under all cancellation scenarios.

### TST-REV-008: **Workout Cluster Reassignment Centroid Integrity & Sport Frequency Verification Suite** [Verified]
- **Requirement(s)**: `REQ-REV-007`
- **Component**: `WorkoutClusterEngine.kt`, `EditWorkoutClusterTest.kt`
- **Jira**: `ATT-6159`
- **Test Description**:
  1. *Centroid and Sport Preservation Unit Test*: Verify `moveWorkoutToCluster` calculates and persists updated centroids without overwriting them with stale pre-update copies.
  2. *Reassignment Order Verification*: Verify `assignClusterToWorkout` executes before `getMostFrequentSportIdForCluster`, and the updated sport ID and sport type are persisted to freshly loaded cluster instances.
  3. *Tier 1 Targeted Regression Suite*: Execute targeted unit tests verifying 100% pass rate across cluster database classes and project build contract tests.

### TST-REV-009: **Generic ZoneDistributionCard Architecture, Wrapper Delegation & Display Mode Contract Test** [Verified]
- **Requirement(s)**: `REQ-REV-008`
- **Component**: `ZoneDistributionCard.kt`, `PowerZoneDistributionCard.kt`, `HeartRateZoneDistributionCard.kt`, `GradeZoneDistributionCard.kt`, `ZoneDistributionCardTest.kt`, `WorkoutSummaryClickContractTest.kt`
- **Jira**: `ATT-6044`
- **Test Description**:
  1. *Unit & Contract Architecture Test*: Verify `ZoneDistributionCard` handles null/present histogram data, correct button counts (2 vs 3), and proper chart dispatch across `STACKED_BAR`, `COLUMNS`, and `HISTOGRAM`.
  2. *Wrapper Delegation & State Isolation Test*: Verify `PowerZoneDistributionCard`, `HeartRateZoneDistributionCard`, and `GradeZoneDistributionCard` delegate to `ZoneDistributionCard` with their respective icons, localized titles, and units (`"W"`, `"bpm"`, `"%"`), maintaining independent display mode state and honoring `showModeSelector`.
  3. *Call Site & Click Contract Preservation*: Verify `WorkoutSummaryClickContractTest` continues to pass, ensuring `.then(mapClickModifier)` chains correctly onto wrapper composable invocations in `WorkoutSummary.kt`.
  4. *Tier 1 Targeted Verification*: Execute targeted unit tests verifying 100% pass rate across zone distribution tests (`ZoneDistributionCardTest`, `GradeZoneDistributionCardTest`, `ZoneDistributionStackedBarTest`) and project contract tests.


### TST-REV-010: **1st-Order Dynamical Power-HR Identification Engine, Persistence, Toggle & 9-Locale Localization Verification Suite** [Verified]
- **Requirement(s)**: `REQ-REV-009`
- **Component**: `PowerHrDynamicsCalculator.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `LegacyImportEngine.kt`, `PhysiologyModelsSection.kt`, `PowerHrDynamicsInfoDialog.kt`, `AdvancedTuningAccordion.kt`, `res/values*/strings_cardio_power.xml`
- **Jira**: `ATT-3904`, `ATT-6722`
- **Test Description**:
  1. *Engine Unit Tests (`PowerHrDynamicsCalculatorTest`)*: Verify OE parameter identification on synthetic step-response signals with known $(\tau, \text{HR}_0, K)$, verify window slicing (fresh min 8–55 vs end 45 min), verify rejection of insufficient data (< 20 min or missing stream), and verify drift deltas.
  2. *Database Migration & CRUD Contract Test (`WorkoutSummariesCardioPowerMigrationTest`)*: Verify schema migration from DB v28 to v29 creates table `cardio_power_dynamics`, test single and batch query symmetry, cascade deletion on workout removal, and null-safety.
  3. *Repository & Three-Way Parity Contract Test (`WorkoutRepositoryCardioPowerTest`)*: Verify lazy backfill computes and persists records on demand, verify `LegacyImportEngine` persists dynamics on file import, and verify `TrackerService` finalization parity.
  4. *UI & 5th School Toggle Contract Test (`PhysiologyModelsSectionTest`)*: Verify 5th school toggle binds to DataStore, verifies Info button opens `PowerHrDynamicsInfoDialog`, and verifies UI gating.
  5. *9-Locale Localization Parity Test (`TranslationParityTest`)*: Verify all strings in `strings_cardio_power.xml` across EN, DE, ES, FR, IT, JA, NL, PL, PT with valid linebreaks and matching format specifiers.
  6. *Filter Warm-Up Continuity Test (`PowerHrDynamicsCalculatorTest`)*: Verify pre-warming filter state $x_k(\tau)$ from $t = 0$ to $\text{startIndex} - 1$ eliminates transient step errors compared to un-warmed seeding with $P[\text{startIndex}]$, and converges to identical steady-state values under continuous constant power.
  7. *Physiological Plausibility & Gate Enforcement Test (`PowerHrDynamicsCalculatorTest`)*: Verify rejection (returning `null`) when $K < 0.01$ or $K > 0.45$, $\text{HR}_0 < 30$ or $\text{HR}_0 > 125$, $R^2_{\text{start}} < 0.25$, or active pedaling duration ($P > 0$) $< 15\text{ min}$ ($900\text{s}$), and verify acceptance when all physiological parameters lie within bounds.
  8. *Lazy Backfill Query & Ineligible Cache Test (`WorkoutRepositoryCardioPowerBackfillTest`)*: Verify that `getOrComputeCardioPowerDynamics` executes a projected query (`TIME_ACTIVE`, `TIME_TOTAL`, `TIME`, `POWER`, `HR`) ordered by `_id ASC`, records failed/non-qualifying rides in `ineligibleCardioPowerWorkoutIds` to bypass subsequent SQLite queries, updates in-memory `WorkoutData` on success, and `backfillHistoricalCardioPowerDynamics(limit = 20)` processes at most $N$ eligible historical rides.
  9. *Accordion Subtitle Formatting Test (`AdvancedTuningAccordionTest`)*: Verify `formatPhysiologyModelsSubtitle` appends localized `R.string.cardio_power_domain_label` when `enableCardioPowerDynamics == true`, preserves existing model labels, and maintains 100% 9-language translation parity.
  10. *Tier 1 Targeted Verification Suite*: `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.physiology.PowerHrDynamicsCalculatorTest" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepositoryCardioPowerBackfillTest" --tests "com.atrainingtracker.trainingtracker.ui.settings.tuning.AdvancedTuningAccordionTest" --tests "com.atrainingtracker.trainingtracker.translation.TranslationParityTest"`


### TST-REV-011: **Cardio-Power Visual Display & Overlay Verification Suite** [Verified]
- **Requirement(s)**: `REQ-REV-010`
- **Component**: `WorkoutDataMapper.kt`, `WorkoutDetailsData.kt`, `WorkoutDetails.kt`, `CardioPowerDynamicsCard.kt`, `TelemetryMetricGraph.kt`, `WorkoutSummary.kt`, `WorkoutDetailTabbedContent.kt`, `PowerHrDynamicsCalculator.kt`, `TrackOnMapScreen.kt`
- **Jira**: `ATT-3905`, `ATT-6723`
- **Test Description**:
  1. *Data Hydration Test (`WorkoutDataMapperTest`)*: Verify mapper hydrates `CardioPowerDynamicsRecord` into `WorkoutData` and `WorkoutDetailsData`.
  2. *Grouped Metric Row Layout & §5.10 Compliance Test (`WorkoutDetailsCardioPowerRowTest`)*: Verify `CardioPowerDynamicsRow` conforms strictly to §5.10 (single `Row`, 3 `MetricItem`s, zero multi-row wrapping, proper divider padding, clean null suppression).
  3. *Telemetry Graph Fresh Model Overlay Test (`TelemetryMetricGraphOverlayTest`)*: Verify toggle chip state management, trajectory simulation sampling, dashed curve drawing parameters, and drift shading bounds.
  4. *Settings Gating & Visibility Test (`WorkoutDetailsVisibilityTest`)*: Verify row visibility honors `enableCardioPowerDynamics`, `showCardioPowerInWorkoutSummary`, and data presence.
  5. *Decimated Step $\Delta t$ Trajectory Simulation Test (`PowerHrDynamicsCalculatorTest`)*: Verify simulation with non-uniform step timestamps ($dt \in [1, 60]\text{ s}$) maintains true exponential response kinetics without decimation-induced phase lag.
  6. *Y-Axis Bounds Fresh Model Inclusion Test (`TelemetryMetricGraphOverlayTest`)*: Verify that `(dataMin, dataMax)` for `HEART_RATE` dynamically includes `freshHrTrajectory` non-null values when overlay is active to prevent boundary clamping.
  7. *Workout Details CardioPowerDynamicsCard Presence & Decoupled Gating Test (`WorkoutDetailsCardioPowerRowTest`)*: Verify `CardioPowerDynamicsCard` renders in full Workout Details when `enableCardioPowerDynamics == true` even if `showCardioPowerInWorkoutSummary == false`.
  8. *9-Locale Localization Parity Test (`TranslationParityTest`)*: Verify all new cardio-power UI tokens in `strings_cardio_power.xml` across EN, DE, ES, FR, IT, JA, NL, PL, PT.

### TST-REV-012: **Cardio-Power Longitudinal Fitness Trends Verification Suite** [Verified]
- **Requirement(s)**: `REQ-REV-011`
- **Component**: `WorkoutSummariesDatabaseManager.java`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `CardioPowerTrendsCard.kt`
- **Jira**: `ATT-3906`, `ATT-6724`
- **Test Description**:
  1. *Database Trend Query & Timezone Test (`WorkoutSummariesCardioPowerTrendTest`)*: Verify `getCardioPowerDynamicsFitnessTrendSamples` parses timestamps using `SimpleDateFormat` in the local device timezone and returns samples with $R^2 \ge 0.50$ sorted ascending.
  2. *ViewModel Rolling Trend & Reactive Reload Test (`AthleteProfileViewModelCardioPowerTest`)*: Verify `AthleteProfileViewModel` computes the 30-day moving average on full history prior to range slicing (preserving boundary rolling values across 1M, 3M, 6M, 1Y, All), and triggers reactive reload when `workoutRepository.allWorkouts` emits updates.
  3. *Canvas Plot Math & Rule 48 Audit Test (`CardioPowerTrendsPlotMathTest`)*: Verify IQR domain clamping, date labeling, Y-axis scale value formatting, and rolling 30-day average calculations.
  4. *UI Component Contract & Touch Scrubbing Test (`CardioPowerTrendsCardTest`)*: Verify header info icon interaction, 5-pill range selector (`1M`, `3M`, `6M`, `1Y`, `All`), intermediate X-axis date tick rendering, and touch scrubbing (`ChartGestureDisambiguator`) with cursor and tooltip.
  5. *9-Locale Localization Parity Test (`TranslationParityTest`)*: Verify `athlete_profile_range_1m` and all cardio-power trend string tokens across EN, DE, ES, FR, IT, JA, NL, PL, PT.

### TST-REV-013: **Real-Time Live HR Drift & Cockpit Telemetry Verification Suite** [Verified]
- **Requirement(s)**: `REQ-REV-012`
- **Component**: `CyclingPowerMetricsDevice.java`, `SensorType.java`, `ActivityType.java`, `SignedIntegerFormatter.java`, `TrackingViewModel.kt`, `SensorFieldState.kt`, `res/values*/strings_cardio_power.xml`
- **Jira**: `ATT-3907`, `ATT-6725`
- **Test Description**:
  1. *Real-Time Filter & Propagation Unit Test (`CyclingPowerMetricsDeviceLiveHrDriftTest`)*: Verify 1st-order discrete-time state propagation ($x_k = \alpha x_{k-1} + (1-\alpha) P_k$), lag compensation on step workloads, 30s growing-window residual calculation, and signed integer emission.
  2. *Zero-Query Loop & 30-Day Seed Contract Test (`CyclingPowerMetricsDeviceLiveHrDriftTest`)*: Verify that `calculateMetrics()` performs zero SQLite queries and zero blocking DataStore reads; verify 30-day rolling baseline resolution and session caching in `resetSession()`.
  3. *In-Ride Minute 8–25 Calibration Test (`CyclingPowerMetricsDeviceLiveHrDriftTest`)*: Verify buffering of active 1-Hz `(Power, HR)` pairs during minutes 8–25 and dynamic baseline update via `PowerHrDynamicsCalculator.fitWindow()` when $R^2 \ge 0.50$.
  4. *Sensor-Presence Gating & Sport Scoping Test (`LiveHrDriftGatingTest`)*: Verify Rule 51 constructor parity and `resetSession()`, Rule 52 gating requiring both `POWER` and `HR` sensors, null suppression when unlinked or when `enableCardioPowerDynamics == false`, long pause flush (> 30s), and scoping to `ActivityType.BIKE_POWER` only.
  5. *Formatter & SensorType Registration Test (`SignedIntegerFormatterTest`)*: Verify `SignedIntegerFormatter` formats positive integers with `+` prefix (e.g. `+5`), zero as `0`, negative as `-3`, and handles nulls gracefully. Verify `SensorType.LIVE_HR_DRIFT` category, units, parcelable, and icon.
  6. *Cockpit Grid & Semantic Color State Test (`TrackingViewModelLiveDriftTest`)*: Verify `TrackingViewModel` maps drift ranges ($\le +5.0\text{ bpm}$ Zone 2, $+5.0 < \text{drift} \le +10.0\text{ bpm}$ Zone 3, $> +10.0\text{ bpm}$ Zone 4) to correct semantic zone colors, and verify cell formatting in `SensorFieldState`.
  7. *9-Locale Localization Parity Test (`TranslationParityTest`)*: Verify `live_hr_drift` and `live_hr_drift_short` in `strings_cardio_power.xml` across EN, DE, ES, FR, IT, JA, NL, PL, PT.

### TST-REV-014: **EditWorkout Tag Tiles, Grouped Cloud Sync Card & Localization Contract Test** [Verified]
- **Requirements Covered**: `REQ-REV-013`
- **Component Under Test**: `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`, `res/values*/strings.xml`
- **Test Type**: Unit, Robolectric / Compose Contract
- **Test Description**: Verifies that `EditWorkoutScreen` renders 3 equal-width toggle tiles (`weight(1f)`) with `Modifier.toggleable`, enforces Commute/Indoor mutual exclusivity in `EditWorkoutViewModel`, groups Strava and Health Connect inside a single outlined card with brand vector assets, and verifies 9-locale parity for `indoor_short`.
- **Preconditions**:
  1. Test environment with Robolectric / Compose testing context initialized.
  2. Sample `WorkoutData` instance.
- **Test Procedure**:
  1. *ViewModel Exclusivity Verification*: Invoke `updateIsCommute(true)`, assert `commute == true && trainer == false`. Invoke `updateIsTrainer(true)`, assert `trainer == true && commute == false`. Toggle `updateIsRace(true)`, assert race toggles independently.
  2. *Layout Contract Verification*: Verify `EditWorkoutScreen.kt` structure:
     - 3 equal-width tiles using `weight(1f)` in a single `Row(Arrangement.spacedBy(8.dp))`
     - `Modifier.toggleable` with `role = Role.Checkbox` applied to each tile
     - `Icons.Filled.EmojiEvents` used for race tile with `tertiaryContainer` styling
     - Outlined `Surface` / `Card` with `10.dp` shape for cloud sync grouping
     - `R.drawable.logo_square_strava` and `R.drawable.ic_health_connect` vector drawables used in sync rows
  3. *Localization Parity Verification*: Assert `R.string.indoor_short` exists across all 9 `values*/strings.xml` files.
- **Expected Results**:
  1. Commute and Indoor mutually exclude each other; Race is independent.
  2. Layout contract passes with 3 equal tiles and grouped sync card.
  3. `TranslationParityTest` passes across 9 locales.

### TST-REV-015: **EditWorkout Per-Workout Health Connect Sync & Export Deduplication Contract Test** [Verified]
- **Requirements Covered**: `REQ-REV-014`
- **Component Under Test**: `WorkoutData.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`, `WorkoutRepository.kt`, `ExportManager.java`
- **Test Type**: Unit, Robolectric / Component Test
- **Test Description**: Verifies that `EditWorkoutViewModel` initializes and updates `syncToHealthConnect`, `EditWorkoutScreen.kt` delegates save cleanly without calling `HealthConnectManager.syncWorkoutAsync` directly in `onSave`, and `ExportManager.exportWorkout` honors `syncToHealthConnect` (skips when false, forces when true, falls back to prefs when null).
- **Preconditions**:
  1. Test environment with Robolectric / MockK context initialized.
  2. Mocked `Context`, `ExportStatusDatabaseManager`, and `HealthConnectManager`.
- **Test Procedure**:
  1. *ViewModel State Verification*:
     - Load workout in `EditWorkoutViewModel`. Verify initial `syncToHealthConnect` reflects `TrainingApplication.syncToHealthConnect()`.
     - Call `viewModel.updateSyncToHealthConnect(false)`, verify `workoutData.value.syncToHealthConnect == false`.
     - Call `viewModel.updateSyncToHealthConnect(true)`, verify `workoutData.value.syncToHealthConnect == true`.
  2. *UI Layout Contract Verification*:
     - Verify `EditWorkoutScreen.kt` no longer contains direct invocation of `HealthConnectManager.syncWorkoutAsync` in `onSave` or anywhere in `EditWorkoutDialog`.
     - Verify Health Connect row binds to `viewModel.updateSyncToHealthConnect`.
  3. *ExportManager Pipeline Verification*:
     - With `TrainingApplication.syncToHealthConnect() == true`:
       - Call `exportManager.exportWorkout(workoutData.copy(syncToHealthConnect = false))`. Verify `HealthConnectManager.syncWorkoutAsync` is NOT called.
       - Call `exportManager.exportWorkout(workoutData.copy(syncToHealthConnect = true))`. Verify `HealthConnectManager.syncWorkoutAsync` is called exactly once with `force = true`.
       - Call `exportManager.exportWorkout(workoutData.copy(syncToHealthConnect = null))`. Verify `HealthConnectManager.syncWorkoutAsync` is called once with `force = false`.
     - With `TrainingApplication.syncToHealthConnect() == false`:
       - Call `exportManager.exportWorkout(workoutData.copy(syncToHealthConnect = true))`. Verify `HealthConnectManager.syncWorkoutAsync` is called with `force = true`.
       - Call `exportManager.exportWorkout(workoutData.copy(syncToHealthConnect = null))`. Verify `HealthConnectManager.syncWorkoutAsync` is NOT called.
- **Expected Results**:
  1. `syncToHealthConnect` state transitions correctly in `EditWorkoutViewModel`.
  2. `EditWorkoutScreen.kt` delegates save without redundant duplicate triggers.
  3. `ExportManager` honors per-workout sync selection and preserves fallback when null.

### TST-REV-016: **Offscreen Snapshot Header Click-Through, Semantics Isolation & Frame-Synchronized Capture Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Tickets**: `ATT-9168`
- **Requirement(s)**: `REQ-REV-015` (`REQ-REV-015.1`..`REQ-REV-015.2`)
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayoutOffscreenHeaderUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayoutSnapshotContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayoutElevationVisibilityUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayoutCollapsingHeaderContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayoutTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/WorkoutShareBottomSheetContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutDetailHeaderClickContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutDetailTabbedContentTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/DeadCodeEliminationContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/UiReflectionOnlyTestAuditContractTest.kt`
- **Test Type**: Unit
- **Verification Method**: Unit
- **Verification Result**: PASS (`77/77` PASS across 12 UI/contract suites on `408d9fb0`, `0` failures, `0` errors, `0` skipped, `0` compiler warnings on `MapDetailLayout.kt` & `MapDetailLayoutOffscreenHeaderUiTest.kt`, `4/4` Python safety linters PASS; verified at Gate 4 Bounce 1 `ATT-9314` with zero `app/` diff post-`408d9fb0` per `Rule 7.5`; `Localization Parity: N/A - no new or modified UI strings`)
- **Verification Evidence**:
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayoutOffscreenHeaderUiTest.kt`: `MapDetailLayoutOffscreenHeaderUiTest#idleShowHeaderFalse_allowsTempoLayersClickAndSuppressesDuplicateHeaderSemantics_tstRev016_1`, `MapDetailLayoutOffscreenHeaderUiTest#idleShowHeaderFalse_allowsSichtbareDiagrammeClick_tstRev016_1` (`TST-REV-016.1`); `MapDetailLayoutOffscreenHeaderUiTest#onDemandSnapshotTrigger_recordsFullWidthHeaderInsideClippedContainerWithoutSemanticsLeak_tstRev016_2`, `MapDetailLayoutOffscreenHeaderUiTest#activeSnapshotWithTransparentForeground_blocksPointerClicksOnOffscreenHeader_tstRev016_2` (`TST-REV-016.2`, `4/4` PASS on `408d9fb0`)
  - Regression & contracts: `MapDetailLayoutSnapshotContractTest` (`5/5`), `MapDetailLayoutElevationVisibilityUiTest` (`1/1`), `MapDetailLayoutCollapsingHeaderContractTest` (`8/8`), `MapDetailLayoutTest` (`12/12`), `WorkoutShareBottomSheetContractTest` (`12/12`), `WorkoutDetailHeaderClickContractTest` (`1/1`), `WorkoutDetailTabbedContentTest` (`7/7`), `ArchitectureConformanceContractTest` (`11/11`, `MapDetailLayout.kt = 1,096 / 1,500` LoC), `DeadCodeEliminationContractTest` (`6/6`), `SourceTextReadingAuditContractTest` (`6/6`, `0` `src/main` reads), `UiReflectionOnlyTestAuditContractTest` (`4/4`)
- **Procedure**:
  1. *Idle Click-Through & Zero Duplicate Accessibility Semantics (`TST-REV-016.1`, `MapDetailLayoutOffscreenHeaderUiTest.kt`, `androidx.compose.ui.test.junit4.v2.createComposeRule`)*:
     • Render `MapDetailLayout(showHeader = false, showMap = false, showTelemetryCharts = true, ...)` with a clickable `snapshotHeader` (simulating `WorkoutHeader`'s clickable route-cluster chip) and top-viewport `Sichtbare Diagramme` + `Tempo` multi-source layers controls.
     • Assert the `snapshotHeader` node does NOT exist in composition/semantics (`assertDoesNotExist()`) while idle, and tapping both `Sichtbare Diagramme` and `Tempo` layers controls opens their menus reliably (`0` deprecation warnings, `0` `src/main` file reads).
  2. *On-Demand Non-Interactive Capture & Frame-Synchronized `headerLayer` Recording (`TST-REV-016.2`, `MapDetailLayoutOffscreenHeaderUiTest.kt`, `MapDetailLayoutSnapshotContractTest.kt`, Contracts)*:
     • Trigger `externalSnapshotTrigger = true` (or `isSharing = true`) on `MapDetailLayout(showHeader = false, ...)` inside both a `.clipToBounds()` container and a transparent-foreground root (`showMap = false, showElevationProfile = false, showTelemetryCharts = false`), invoke `onRoot().captureToImage()` to execute the native Compose/Robolectric draw pass (`headerDrawCount > 0`), and assert `measuredHeaderSize > 0` even at off-viewport placement `placeable.place(0, -placeable.height - 10_000)` while tapping top-viewport coordinates over transparent foreground leaves `headerClicks == 0` and zero duplicate `WorkoutHeader` accessibility semantics leak (`.clearAndSetSemantics {}`).
     • Execute `MapDetailLayoutSnapshotContractTest`, `ArchitectureConformanceContractTest` (`MapDetailLayout.kt <= 1,500` LoC), and `SourceTextReadingAuditContractTest` (`0` new `src/main` reads; `Localization Parity: N/A - no new or modified UI strings`).

### TST-REV-017: **Workout Details Map Floating Layers Gesture Isolation & Track Selection Behavioral Suite** [Verified]
- **Target Release**: `V5.0.0`
- **Tickets**: `ATT-9067`
- **Requirement(s)**: `REQ-REV-016` (`REQ-REV-016.1`..`REQ-REV-016.2`)
- **Component**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/TrackOnMapLayersUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayoutTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayoutOffscreenHeaderUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutDetailTabbedContentTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/DeadCodeEliminationContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/SourceTextReadingAuditContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/UiReflectionOnlyTestAuditContractTest.kt`
- **Test Type**: Unit
- **Verification Method**: Unit
- **Verification Result**: PASS (`103/103` PASS across 25 UI/contract/ViewModel suites on `1c1df08e`, `0` failures, `0` errors, `0` skipped, `0` compiler warnings on `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, & `TrackOnMapLayersUiTest.kt`, `4/4` Python safety linters PASS; verified at Gate 4 `ATT-9334` with zero `app/` diff post-`1c1df08e` per `Rule 7.5`; `Localization Parity: N/A - no new or modified UI strings`)
- **Verification Evidence**:
  - `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/TrackOnMapLayersUiTest.kt`: `TrackOnMapLayersUiTest#tabbedMap_trackLayersButtonTapOpensMenuAndTogglesTrackWithoutLockingPager_tstRev017_1`, `TrackOnMapLayersUiTest#mapDetailLayout_isolatesFloatingControlsFromCanvasTouchCallback_tstRev017_1` (`TST-REV-017.1`); `TrackOnMapLayersUiTest#nonTabbedFallback_trackLayersButtonOpensMenuAndTogglesTrack_tstRev017_2` (`TST-REV-017.2`, `3/3` PASS on `1c1df08e`)
  - Regression & contracts: `MapDetailLayoutOffscreenHeaderUiTest` (`4/4`), `MapDetailLayoutTest` (`12/12`), `MapDetailLayoutCollapsingHeaderContractTest` (`8/8`), `MapDetailLayoutSnapshotContractTest` (`5/5`), `MapDetailLayoutElevationVisibilityUiTest` (`1/1`), `WorkoutDetailTabbedContentTest` (`7/7`), `WorkoutDetailTabsTest` (`1/1`), `WorkoutSectionReorderContractTest` (`1/1`), `WorkoutShareBottomSheetContractTest` (`1/1`), `TracklessAftermathVisualContractTest` (`1/1`), `TelemetryMetricGraphMarginalBarsContractTest` (`1/1`), `TrackOnMap*` (`31/31` across 9 suites), `ArchitectureConformanceContractTest` (`11/11`, `MapDetailLayout.kt = 1,113/1,500`, `TrackOnMapScreen.kt = 1,013/1,500`), `DeadCodeEliminationContractTest` (`6/6`), `SourceTextReadingAuditContractTest` (`6/6`, `0` `src/main` reads), `UiReflectionOnlyTestAuditContractTest` (`4/4`)
- **Procedure**:
  1. *Tabbed Map Layers Click, Gesture Isolation & Menu Selection (`TST-REV-017.1`, `TrackOnMapLayersUiTest.kt`, `@GraphicsMode(GraphicsMode.Mode.NATIVE)` `androidx.compose.ui.test.junit4.v2.createComposeRule`)*:
     • Render `WorkoutDetailTabbedContent` hosting `MapDetailLayout(showMap = true)` with `TrackLayersMenuButton` in `mapTopEndActions` (`showTechnicalTracks = true`, `availableTrackTypes = setOf(TrackType.BEST, TrackType.GPS, TrackType.ATT_FUSED)`).
     • Tap `track_layers_button` (including inner `< width - 32.dp` coordinates), assert `onInteractiveCanvasTouch(true)` is NOT emitted and `HorizontalPager(userScrollEnabled)` remains stable (while canvas touch outside `FLOATING CONTROLS` emits `onInteractiveCanvasTouch(true)`), assert `track_layers_menu` (`DropdownMenu`) opens displaying all `TrackType.entries` (`BEST`, `GPS`, `FUSED`, `ATT_FUSED`), and click `track_layers_item_GPS` / `track_layers_item_ATT_FUSED` asserting `onToggleTrackType` updates the selected track sources (`0` deprecation warnings, `0` `src/main` reads).
  2. *Non-Tabbed Fallback & Architecture/Governance Contracts (`TST-REV-017.2`, `TrackOnMapLayersUiTest.kt`, Contracts)*:
     • Render standalone `TrackLayersMenuButton` inside `MapDetailLayout(showMap = true, showHeader = true)` (`useStatusBarsPadding = true`); verify `track_layers_button` click opens `track_layers_menu` and toggles `TrackType`.
     • Execute `MapDetailLayoutTest`, `MapDetailLayoutOffscreenHeaderUiTest`, `WorkoutDetailTabbedContentTest`, `ArchitectureConformanceContractTest` (`MapDetailLayout.kt <= 1,500`, `TrackOnMapScreen.kt <= 1,500`), `SourceTextReadingAuditContractTest` (`0` `src/main` reads), and `UiReflectionOnlyTestAuditContractTest` (`Localization Parity: N/A - no new or modified UI strings`).

### TST-REV-018: **`WorkoutCluster` Encapsulation, Move/Delete Altitude Extrema & Bounds Verification Suite (`ATT-6047`)** [Verified]
- **Target Release**: `V5.0.0`
- **Tickets**: `ATT-6047`
- **Requirement(s)**: `REQ-REV-017` (`REQ-REV-017.1`..`REQ-REV-017.3`)
- **Component**: `WorkoutClusterDatabaseManager.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterApexTest.kt`, `EditWorkoutClusterTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Test Type**: Unit
- **Verification Method**: Unit
- **Implemented Unit Tests**:
  - `app/src/test/java/com/atrainingtracker/trainingtracker/database/WorkoutClusterApexTest.kt`: `testWithAddedWorkout_encapsulatesCentroidsBoundsAndAltitudeExtrema`, `testWithRemovedWorkout_reversesCentroidsAndAltitudeExtremaWithHitCountGuard` (`TST-REV-018.1`); `testOnWorkoutDeleted_reversesAltitudeExtremaFromInMemorySnapshot` (`TST-REV-018.2`)
  - `app/src/test/java/com/atrainingtracker/trainingtracker/database/EditWorkoutClusterTest.kt`: `testMoveWorkoutToCluster_updatesAltitudeExtremaAndRecalculatesBounds` (`TST-REV-018.2`)
- **Test Description**:
  1. *`WorkoutCluster.withAddedWorkout` & `withRemovedWorkout` Contract (`TST-REV-018.1`)*:
  • Verify `withAddedWorkout` updates running-mean `start`/`end`/`maxDisp`/`refDistance`, nullable `minAlt`/`maxAlt` LatLngs, and `minOf`/`maxOf` bounds while preserving `hitCount`.
  • Verify `withRemovedWorkout` reverses centroids and nullable `minAlt`/`maxAlt` LatLngs, respects `decrementHitCount`, and guards `hitCount <= 1`.
  2. *`moveWorkoutToCluster` & `onWorkoutDeleted` Extrema/Bounds Completeness (`TST-REV-018.2`)*:
  • Verify `moveWorkoutToCluster` updates source (`withRemovedWorkout`) & target (`withAddedWorkout` + expanded bounds + altitude extrema) before `assignClusterToWorkout`, then calls `recalculateClusterAnchors` on the source cluster to shrink bounds cleanly.
  • Verify `onWorkoutDeleted` reverses `minAltLat/Lng` & `maxAltLat/Lng` from nullable in-memory `w.minAltitudeLatLng`/`w.maxAltitudeLatLng` before `recalculateClusterAnchors` when `isAnchor` (and resets `hitCount = 0` when `hitCount <= 1`).
  3. *Targeted Cluster & Contract Regression (`TST-REV-018.3`)*:
  • Execute `./gradlew :app:testDebugUnitTest --rerun --tests "com.atrainingtracker.trainingtracker.database.WorkoutCluster*" --tests "com.atrainingtracker.trainingtracker.database.EditWorkoutClusterTest" --tests "com.atrainingtracker.trainingtracker.build.ArchitectureConformanceContractTest"`, confirming `WorkoutClusterEngine.kt` LoC ratchet compliance and `0` `.ui.*` imports.

### TST-REV-019: **Two-Tier Workout Classification UI, Epic Header Badge & Epic Filter Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-018` (`REQ-REV-018.1`..`REQ-REV-018.4`)
- **Component**: `Color.kt`, `EditWorkoutScreen.kt`, `WorkoutHeaderData.kt`, `WorkoutData.kt`, `WorkoutHeader.kt`, `WorkoutFilterCriteria.kt`, `WorkoutFilterBottomSheet.kt`, `ActiveFilterChipsRow.kt`, `WorkoutFilterCriteriaEpicTest.kt`, `WorkoutClassificationAndEpicUiTest.kt`
- **Jira**: `ATT-9022` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *`WorkoutFilterCriteria` Epic Matching, Active Count & JSON Round-Trip (`TST-REV-019.1`, `WorkoutFilterCriteriaEpicTest.kt`)*:
  • Verify `isEpic = true`, `isEpic = false`, `isEpic = null`, combined `isRace = true && isEpic = true`, `activeFilterCount`, `toJson()`/`fromJson()` round-trip, and legacy JSON backward compatibility without `"isEpic"`.
  • Verify `WorkoutData.headerData` propagates `epic = true/false` to `WorkoutHeaderData.epic`, and `TTColor.resolveEpicBadgeColors(isDark)` returns distinct WCAG-compliant Light vs Dark palettes.
  2. *Behavioral Compose UI Two-Tier Classification, Epic Header Badge & Filter Sheet/Chips (`TST-REV-019.2`, `WorkoutClassificationAndEpicUiTest.kt`)*:
  • Render `WorkoutClassificationSection` via Robolectric `createComposeRule()` verifying Routine Context (`Commute`, `Indoor`) mutual exclusion vs Special Distinction (`Race`, `Epic`) independent & simultaneous toggling (`Race + Epic`).
  • Render `WorkoutHeader` verifying prominent `Epic` badge alongside `Race` badge while `Commute`/`Indoor` stay secondary text, and omitting `Epic` badge when `epic = false`.
  • Render `WorkoutFilterBottomSheet` and `ActiveFilterChipsRow` verifying `Epic` chip selection, apply callback (`isEpic = true`), active chip display, and single-tap removal (`isEpic = null`).
  3. *Localization, Theme, Contract & Live Emulator Visual Inspection (`TST-REV-019.3`)*:
  • Run `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `EditWorkoutClassificationLayoutContractTest`, `WorkoutHeaderRaceBadgeVisualContractTest`, `WorkoutFilterCriteriaRaceTest`, and `ArchitectureConformanceContractTest`, plus live `emulator-5554` Light & Dark screenshots inspected via `read_file` (`Rule 8.5`).

### TST-REV-020: **Dedicated Races & Epics Showcase Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-019` (`REQ-REV-019.1`..`REQ-REV-019.6`)
- **Component**: `NavRoutes.kt`, `AppNavigationDrawer.kt`, `ATrainingTrackerApp.kt`, `Color.kt`, `WorkoutPhotoManager.kt`, `WorkoutRepository.kt`, `MilestoneModels.kt`, `RacesAndEpicsViewModel.kt`, `MilestoneShowcaseComponents.kt`, `RacesAndEpicsScreen.kt`, `WorkoutPhotoManagerTest.kt`, `RacesAndEpicsModelsTest.kt`, `RacesAndEpicsViewModelTest.kt`, `RacesAndEpicsUiTest.kt`
- **Jira**: `ATT-9023`, `ATT-9774`, `ATT-9843` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Filtering, Hall-of-Fame Aggregation, Story Resolution & Drawer Route Contracts (`TST-REV-020.1`, `RacesAndEpicsModelsTest.kt`)*:
  • Verify `filterRaceWorkouts` and `filterEpicWorkouts` return strictly matching workouts sorted newest-first, include dual-tagged (`race && epic`) workouts in both lists, and exclude routine `commute`/`trainer` sessions.
  • Verify `calculateMilestoneAggregateStats` sums distance, ascent, and active time while sanitizing `NaN`/negative telemetry, `resolveMilestoneStoryText` prefers description then goal then `null`, `NavRoutes` maps `drawer_races_epics` <-> `NavRoutes.RACES_EPICS` (`toBottomSheetType == null`), and `createDrawerGroups` places `drawer_races_epics` directly below `drawer_athlete_profile` in `drawer__training` with `tintIcon = true` (`ATT-9774`).
  2. *Behavioral Robolectric Compose UI Showcase, Empty States, Extension Slot & Tab Retention (`TST-REV-020.2`, `RacesAndEpicsUiTest.kt`)*:
  • Render `AppNavigationDrawer` verifying `drawer_races_epics` displays and dispatches `R.id.drawer_races_epics` on tap.
  • Render `RacesAndEpicsContent` verifying Races tab filtering, Hall-of-Fame card, workout notes, card tap drill-down callback, tab switching to Epic Workouts, empty states on both tabs, `ATT-9027` `racesHeaderExtensionSlot` hook rendering, and `initialTab = MilestoneTab.EPICS` restoration after detail drill-down.
  3. *Navigation, Reflection, Localization, Theme, Architecture & Live Emulator Visual Inspection (`TST-REV-020.3`)*:
  • Execute `NavigationDrawerStateTest`, `NavigationDrawerAndDialogContractTest`, `AppNavigationDrawerTest`, `AppNavigationDrawerContractTest`, `SingleActivityNavigationTest`, `AthleteProfileContractAndLocalizationTest`, `AndroidViewModelReflectionContractTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest` (`96/96 PASS`), plus live `emulator-5554` verification capturing Light/Dark/Drill-Down screenshots inspected via `read_file` (`Rule 8.5`).
  4. *Official Race Result Strip, Podium Badges & Hall-of-Fame Placement Highlights (`TST-REV-020.4`, `RacesAndEpicsModelsTest.kt`, `RacesAndEpicsUiTest.kt`)*:
  • Verify `calculateRaceHallOfFameOfficialStats` accurately counts unique podium races (`#1–#3` overall or age-group without double-counting dual overall+AG podiums on the same race) and `Top <= 10%` finishes while ignoring invalid/non-race/unlinked rows, and verify `hasShowcaseDisplayableResult` rejects empty/URL-only `RaceResult` records.
  • Render `RacesAndEpicsContent` verifying a Race card with `HALF_MARATHON` + `5_112_000 ms` + `#14 / 1,240` + AG `#2 M40` + bib `#1482` displays the Official Result Strip, distance badge, formatted chip time, overall rank/percentile, highlighted podium badge, and bib badge, while a Race card without a `RaceResult` omits the Official Result Strip cleanly, and `MilestoneHallOfFameCard` renders Podiums & Top-10% pills when present and omits them when absent.
  5. *Batched Workout Photo Loading, Thumbnail Strip & Multi-Theme / Stress-Locale Visual Verification (`TST-REV-020.5`, `WorkoutPhotoManagerTest.kt`, `RacesAndEpicsUiTest.kt`)*:
  • Verify `WorkoutPhotoManager.getPhotosForWorkouts` batch-loads photos for multiple workout IDs in a single chunked SQLite query, enforces `maxPerWorkout` bounding, preserves per-workout insertion order, and returns an empty map for empty/non-matching ID sets.
  • Render `RacesAndEpicsContent` verifying Epic and Race cards with attached photos display the compact `LazyRow` photo strip (`photoStrip(id)`, tapping a thumbnail invokes `onWorkoutClick`), while workouts with `0` photos omit the photo strip completely.
  • Capture and inspect Light, Dark, AMOLED, and German (`de`) stress-locale PNG screenshots plus live `emulator-5554` Races & Epics screenshots via `read_file` (`Rule 8.5`).

### TST-REV-021: **Race History Evaluation & Trends Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-020` (`REQ-REV-020.1`..`REQ-REV-020.4`)
- **Component**: `MilestoneModels.kt`, `RacesAndEpicsViewModel.kt`, `RacesAndEpicsScreen.kt`, `RaceHistoryEvaluator.kt`, `RaceHistoryCharts.kt`, `RaceHistoryEvaluationView.kt`, `RaceHistoryEvaluatorTest.kt`, `RaceHistoryEvaluationUiTest.kt`
- **Jira**: `ATT-9027`, `ATT-10031` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Pure-JVM Evaluation, Sport-Specific Cycling Buckets, Unit Conversion, Custom Distance & Placement Math (`TST-REV-021.1`, `RaceHistoryEvaluatorTest.kt`)*:
  • Verify standard `10K` multi-season chronological sorting, cycling standard distance buckets (`40K_TT`, `100K`, `150K`, `200K`) with sport-aware distance inference (`BSportType.BIKE` vs `RUN` vs `UNKNOWN`), sport-aware empty fallback, `OFFICIAL_TIME` plot mode, athletic faster-is-higher Y-inversion (`PR` at `1.0f`), Career Race Summary totals/podiums/PRs (running & cycling), legacy persisted category token compatibility, and `MyUnits.METRIC` vs `MyUnits.IMPERIAL` conversion for Run pace (`min/km` / `min/mile`) and Bike speed (`km/h` / `mile/h`).
  • Verify `Custom` distance switches to `OFFICIAL_PACE`/`OFFICIAL_SPEED`, populates distinct custom-distance filter options (`15 km`, `30 km`), and narrows entries when filtered.
  • Verify Overall & Age-Group percentile calculation, graceful omission of missing/invalid denominators in `PERCENTILE` mode with accurate `omittedMissingDenominatorCount`, full rank plotting in `RANK` mode with per-series IQR bounds, empty/single/outlier/inactive-workout edge cases, canonical `Run`/`Bike`/`Other` sport ordering, and touch hit-testing.
  2. *Behavioral Robolectric Compose UI Sub-View Switching, Cycling Distance Chips, Charts & Drill-Down (`TST-REV-021.2`, `RaceHistoryEvaluationUiTest.kt`)*:
  • Render `RacesAndEpicsContent` verifying interactive `List` <-> `History & Trends` switching, Career Race Summary, Official Time Progression chart, cycling distance chips (`40 km TT`, `100 km`, `150 km`, `200 km`) & Bike Career PRs (`ATT-10031`), and tapping a linked race entry invokes Workout Detail drill-down.
  • Render `RaceHistoryEvaluationContent` verifying `Custom` pace progression + optional distance filter narrowing, `Top %` <-> `Rank #` placement mode toggle & omitted-denominators note, and empty & single-race guidance states.
  3. *Regression, Localization, Theme, Reflection, Architecture & Live Emulator Visual Inspection (`TST-REV-021.3`)*:
  • Execute `RaceHistoryEvaluatorTest` (`8/8`, including cycling standard buckets & sport-aware inference), `RaceHistoryEvaluationUiTest` (`5/5`), `TranslationParityTest` (`12/12`, 9-locale cycling strings in `strings_race_history.xml`), plus live `emulator-5554` verification inspecting PNG screenshots via `read_file` (`Rule 8.5`, `CRASH_LOG=<EMPTY>`).

### TST-REV-022: **Workout Details Telemetry Chart Ordering, Drag-and-Drop Sheet & Persistence Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-021` (`REQ-REV-021.1`..`REQ-REV-021.4`)
- **Component**: `TelemetryChartOrder.kt`, `TelemetryChartsConfigSheet.kt`, `MyPreferenceManager.kt`, `TelemetryChartStack.kt`, `MapDetailLayout.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `TelemetryChartOrderAndSheetTest.kt`
- **Jira**: `ATT-9715` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Pure-JVM Ordering Math, Upgrade/Downgrade Resilience & Subset Preservation (`TST-REV-022.1`, `TelemetryChartOrderAndSheetTest.kt`)*:
  • Verify `DEFAULT_TELEMETRY_CHART_ORDER` matches canonical `ATT-9355` order (`SPEED_PACE -> SLOPE -> CADENCE -> POWER -> HEART_RATE -> W_PRIME_BAL -> HRV_DFA_A1 -> HRV_RMSSD`).
  • Verify `decodeTelemetryChartOrder` / `normalizeTelemetryChartOrder` ignores blank/unknown/duplicate tokens and auto-appends missing or future `TelemetryChartKind` entries in canonical default order.
  • Verify `moveTelemetryChartInOrder` moves visible charts cleanly within a workout subset (e.g., `SPEED_PACE` + `HEART_RATE` only) while preserving the relative positions of absent metrics.
  2. *DataStore Persistence & Reset Round-Trip (`TST-REV-022.2`, `TelemetryChartOrderAndSheetTest.kt`)*:
  • Verify `MyPreferenceManager.telemetryChartOrderFlow` defaults to `DEFAULT_TELEMETRY_CHART_ORDER`, persists custom permutations via `setTelemetryChartOrder(...)`, and restores canonical defaults via `resetTelemetryChartOrder()`.
  3. *Behavioral Robolectric Compose UI Drag-and-Drop, Visibility Toggle, State Retention & Async Anti-Snap-Back (`TST-REV-022.3`, `TelemetryChartOrderAndSheetTest.kt`)*:
  • Render `TelemetryChartStack` verifying tapping `"charts_visibility_button"` opens `TelemetryChartsConfigSheet` with drag handles (`charts_order_drag_handle_*`), visibility rows (`charts_visibility_menu_item_*`), and Reset button (`charts_order_reset_button`).
  • Perform a real vertical drag gesture on `charts_order_drag_handle_HEART_RATE`, verifying immediate live reordering of `TelemetryChartStack`, visibility toggle compatibility, and immediate restoration of canonical order upon tapping Reset.
  • Verify `key(kind)` preserves per-chart `rememberSaveable` multi-sensor overlay selections (`enabledOverlayIds`) across reordering, and verify `pendingOrder` prevents drag-release snap-back while async DataStore emissions are in flight.
  4. *Regression, Localization, Architecture & Live Emulator Visual Inspection (`TST-REV-022.4`)*:
  • Execute `TelemetryChartOrderAndSheetTest` (`7/7`), `TelemetryChartStackVisibilityTest` (`9/9`), `WorkoutDetailSectionOrderUiTest` (`5/5`), `MapDetailLayoutOffscreenHeaderUiTest` (`4/4`), `TranslationParityTest` (`11/11`), and `ArchitectureConformanceContractTest` (`11/11`) (`47/47 PASS`, `0` new compiler warnings), plus live `emulator-5554` verification (touchscreen drag + cold restart persistence + Light/Dark screenshots inspected via `read_file`, `Rule 8.5`, zero status-bar overlap, `0` crashes/ANRs).

### TST-REV-023: **Workout Details Per-Workout MMP Curve Benchmarks, Domain Math & Compose UI Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-023` (`REQ-REV-023.1`..`REQ-REV-023.4`)
- **Component**: `WorkoutMmpBenchmarkQueries.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`, `WorkoutDetailTabConfig.kt`, `WorkoutDetailTabsConfigSheet.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutMmpBenchmarkQueriesTest.kt`, `WorkoutMmpCurveModelsTest.kt`, `WorkoutMmpCurveCardUiTest.kt`, `WorkoutDetailPowerCurveTabUiTest.kt`, `WorkoutDetailTabsTest.kt`
- **Jira**: `ATT-9722`, `ATT-9765` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *SQLite Benchmark Queries, Self-Exclusion, Spike Guard & On-the-Fly Fallback (`TST-REV-023.1`, `WorkoutMmpBenchmarkQueriesTest.kt`)*:
  • Verify `loadWorkoutMmpSnapshot` returns session peaks while All-Time and 42-Day PR queries strictly exclude `currentWorkoutId` (`workoutId != ?`) and honor the `[workoutStart - 42d, workoutStart]` window.
  • Verify spike guard rejects `> 2500 W`, non-positive (`<= 0`), and non-`MAX` rows.
  • Verify on-the-fly fallback computes `5s` & `1m` peaks from `WorkoutSamples.db` via `PowerPhysiologyCalculator.computeMmpPeakPowers` when `ExtremumValues` lacks `POWER_PEAK_*` rows, and verify non-power workouts return an empty snapshot while first-ever power workouts yield empty historical references.
  2. *Pure-JVM PR Classification, Log-Scale Domain & Weight Handling (`TST-REV-023.2`, `WorkoutMmpCurveModelsTest.kt`)*:
  • Verify `buildUiModel` accurately classifies `NEW_PR` (`+delta W`), `TIED_PR` (`0` delta without `+0 W`), `BELOW_PR`, and `FIRST_BASELINE` (zero false breakthroughs), toggles active reference & `% of PR` between `ALL_TIME` and `ROLLING_42_DAYS`, handles optional `W/kg`, returns `null` for non-power/spike-only snapshots, maps `5s..20m` across `[0.0, 1.0]` without a `20m..2h` dead zone, and computes clean 3-step Y-axis ceilings.
  3. *Behavioral Robolectric Compose UI, Dedicated Power Curve Tab, Non-Power Auto-Hiding, Configurability & Stress-Locale Visual Capture (`TST-REV-023.3`, `WorkoutMmpCurveCardUiTest.kt`, `WorkoutDetailPowerCurveTabUiTest.kt`)*:
  • Verify `WorkoutMmpCurveCard` renders Gold PR badges (`5s PR +32 W`, `5m PR +12 W`, `20m PR` without `+0 W`), 4-column summary table (`W`, `W/kg`, `% of PR`), interactive `SingleChoiceSegmentedButtonRow` switching to `42-Day PR`, first-baseline state without false PR badges or `W/kg`, and complete hiding on non-power snapshots.
  • Verify `WorkoutDetailTabbedContent` omits `WorkoutMmpCurveCard` from `Overview` (`DETAILS`), exposes the dedicated `Power Curve` tab for power workouts, hides the tab completely for non-power workouts, allows focusing/moving `POWER_CURVE` inside `WorkoutDetailTabsConfigSheet` (*Configure Detail Tabs*) with `v5|` persistence, and renders single-line non-wrapping tab labels in both `en` (Light) and `de` (Dark stress locale) (`Rule 8.5`).
  4. *Dedicated Tab Config, `v4|` -> `v5|` Custom Layout Migration, Availability Filtering, Localization & Live Emulator Verification (`TST-REV-023.4`..`TST-REV-023.7`, `WorkoutDetailTabsTest.kt`)*:
  • Verify 6-tab `DEFAULT_TABS` (`tab_power_curve` directly after `tab_zones`), `POWER_CURVE.toWorkoutSectionTypeOrNull() == null`, backward-compatible `v4|` -> `v5|` migration across standard & pure-custom layouts (preserving custom titles and prior removals), `v5|` deliberate removal/move persistence, `hasPowerCurve` availability filtering, 9-locale parity for `workout_detail_tab_power_curve`, `116/116` targeted tests across 13 suites (`0` new compiler warnings), and live `emulator-5554` verification (`Overview` clean, dedicated `Power Curve` tab tap, live `42-Day PR` toggle, `0` crashes/ANRs, `read_file` screenshot inspection per `Rule 8.5`).

### TST-REV-024: **Single-Workout MMP Density Heatmap Engine, Shared Renderer, Persistence & Interactive Scrub Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-024` (`REQ-REV-024.1`..`REQ-REV-024.4`)
- **Component**: `MmpDensityCalculator.kt`, `MmpDensityHeatmapRenderer.kt`, `Color.kt`, `SettingsDataStore.kt`, `WorkoutMmpBenchmarkQueries.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `MmpDensityCalculatorTest.kt`, `WorkoutMmpBenchmarkQueriesTest.kt`, `WorkoutMmpCurveModelsTest.kt`, `WorkoutMmpCurveCardUiTest.kt`
- **Jira**: `ATT-9819` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Pure-JVM Rolling-Window Prefix-Sum Math, Bimodal Intervals, 0 W Coasting Exclusion, Longitudinal KDE Helper & Performance (`TST-REV-024.1`, `MmpDensityCalculatorTest.kt`)*:
  • Verify prefix-sum rolling Max and linear-time Quickselect P50 median match naive brute-force computation across `5s`, `1m`, `5m`.
  • Verify steady ride tight single peak (`1.0f`), bimodal 4×5m interval double-peak clusters (150 W & 320 W with dimmer valley beneath 320 W max envelope), and `0 W` coasting exclusion keeping 220 W pedaling cluster at `1.0f` peak brightness despite 35% coasting.
  • Verify edge cases (empty, `< 5s`, all-zero, all-null, `> 2500 W` spikes, `> 15s` pause gap splitting), shared longitudinal KDE helper (`computeGridFromDurationSamples` with `< 3` gate & outlier resilience for `ATT-9821`), and `< 50 ms` execution for a 3-hour `10,800`-sample ride.
  2. *SQLite Single-Pass Density Hydration & Domain Model Scrub Lookup (`TST-REV-024.2`, `WorkoutMmpBenchmarkQueriesTest.kt`, `WorkoutMmpCurveModelsTest.kt`)*:
  • Verify `WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot` populates `densityGrid` in a single sample scan and degrades gracefully to `densityGrid == null` when the sample table is absent.
  • Verify `WorkoutMmpCurveMath.buildUiModel` extends log-X bounds cleanly to `5s..min(ride, 3600s)` when `densityGrid` spans `> 20m` and `resolveScrubReadout` interpolates Duration, Max, Median (gated by `includeMedian`), and optional `W/kg`.
  3. *Behavioral Robolectric Compose UI Toggle, DataStore Persistence, Interactive Scrub Readout & Multi-Theme / Stress-Locale Visual Capture (`TST-REV-024.3`, `WorkoutMmpCurveCardUiTest.kt`)*:
  • Verify Density toggle pill defaults ON (`SettingsDataStore.mmpDensityHeatmapEnabledFlow` default `true`, round-trip `true -> false -> true`), tapping Canvas displays `SCRUB_READOUT` with Duration + Max + Median + W/kg, toggling Density OFF hides Median/Density legends and Median readout cleanly, and dismiss clears selection.
  • Capture and visually inspect Light, AMOLED Dark, and German (`de`) Dark scrub previews plus live `emulator-5554` Light/Dark/`de` screenshots via `read_file` (`Rule 8.5`).
  4. *Regression, Localization, Theme Centralization & Architecture Contracts (`TST-REV-024.4`)*:
  • Verify `TranslationParityTest`, `ThemeColorCentralizationAuditTest` (`0` inline hex colors outside `Color.kt`), `ArchitectureConformanceContractTest` (`WorkoutRepository.kt` untouched at `5,115/5,117` LoC), and `TryWithResourcesCursorAuditTest`.

### TST-REV-025: **Aftermath Running Dynamics Telemetry Charts (Vertical Oscillation & Ground Contact Time) Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-025` (`REQ-REV-025.1`..`REQ-REV-025.4`)
- **Component**: `WorkoutPathCursorExtractor.kt`, `WorkoutRepository.kt`, `MapModels.kt`, `RunningDynamicsChartMath.kt`, `TelemetryZoneMath.kt`, `TelemetryChartCacheHelpers.kt`, `TelemetryMetricUtils.kt`, `TelemetryMetricGraph.kt`, `TelemetryOverlayComponents.kt`, `TelemetryGraphColorPreferences.kt`, `TelemetryChartStack.kt`, `TelemetryChartsConfigSheet.kt`, `TelemetryChartOrder.kt`, `Color.kt`, `RunningDynamicsTelemetryChartsTest.kt`, `TelemetryGraphColorPreferencesTest.kt`, `TelemetryZoneMathTest.kt`, `TelemetryChartOrderAndSheetTest.kt`, `TelemetryChartStackVisibilityTest.kt`
- **Jira**: `ATT-9969`, `ATT-10013` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Symmetric SQLite PathPoint Loading & Legacy Zero-Impact Gating (`TST-REV-025.1`, `RunningDynamicsTelemetryChartsTest.kt`)*:
  • Seed SQLite `WorkoutSamples.db` workouts with and without `VERTICAL_OSCILLATION` / `GROUND_CONTACT_TIME` columns and verify identical `PathPoint` hydration across `getWorkoutTrackPoints`, `getWorkoutTelemetryPoints`, and `loadWorkoutDetailTelemetry`.
  • Verify workouts lacking Running Dynamics columns/samples return `null` VO/GCT fields and are excluded from `availableTelemetryChartKinds`.
  2. *Config Sheet Visibility, Drag-Reorder Persistence & Chart Synchronization (`TST-REV-025.2`, `RunningDynamicsTelemetryChartsTest.kt`, `TelemetryChartOrderAndSheetTest.kt`, `TelemetryChartStackVisibilityTest.kt`)*:
  • Verify 10-chart canonical `TelemetryChartKind` ordering, `TelemetryChartStack` rendering in Distance and Time domains, crosshair scrub header readouts, `TelemetryChartsConfigSheet` visibility toggle, drag-handle reordering, and German `360.dp` `1.3x` stress-locale sheet layout.
  3. *Unit-Aware Scaling, Formatting, Outlier-Resilient Bounds & 5-Tier Zone-Colored Form Curves (`TST-REV-025.3`, `RunningDynamicsTelemetryChartsTest.kt`, `TelemetryMetricUtilsTest.kt`, `TelemetryZoneMathTest.kt`)*:
  • Verify Metric (`cm`) vs Imperial (`in`, `/ 2.54`) extraction, axis/value/overlay formatting, P2/P98 IQR clamping of isolated jump (`24 cm`) and walking (`590 ms`) spikes, 5-tier form band boundaries/colors across Light, Dark, and AMOLED themes (including warm golden amber-orange Band 4 `RunningFormFairLight = #D97706` / `RunningFormFairBandTintLight = Zone3` / `RunningFormFairDark = #F59E0B` at WCAG 2.1 AA `>= 3.0:1`), monotonic 5-tier `buildMetricZoneGradientStops` & `resolveMetricZoneStrokeColor` resolution for Metric/Imperial VO & GCT, pixel-level rendering of all 5 form bands on curve strokes/scrub markers, reactive custom color override switching/reset, and threshold dashes.
  4. *Graph Color Preferences, Theme Centralization, Architecture Contracts & Visual/Emulator Verification (`TST-REV-025.4`, `RunningDynamicsTelemetryChartsTest.kt`, `TelemetryGraphColorPreferencesTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `TelemetryGraphColorContrastTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
  • Verify `TelemetryGraphColorPreferences` shared `TelemetryMetricType`/`SensorType` keys, `CYAN`/`CORAL` defaults, and `hasCustomColorOverride` tracking (explicit override, reset, corrupt tokens), `ThemeColorCentralizationAuditTest` (`0` inline hex colors outside `Color.kt`), `ArchitectureConformanceContractTest` (`WorkoutRepository.kt <= 5,117` LoC), `Rule 8.5` Light/Dark/AMOLED/`de`/`pl` `read_file` visual inspection, and live `emulator-5554` Light & Dark verification (`0` crashes/ANRs).

### TST-REV-026: **Manual Historical Race Entry, Standalone CRUD, Same-Day Overlap Linking & Backup Parity Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-026` (`REQ-REV-026.1`..`REQ-REV-026.4`)
- **Component**: `ManualRaceEntryModels.kt`, `ManualRaceEntrySheet.kt`, `SameDayWorkoutOverlapSheet.kt`, `StandaloneRaceCard.kt`, `RacesAndEpicsViewModel.kt`, `RacesAndEpicsScreen.kt`, `RaceHistoryEvaluationView.kt`, `CollapsingTabHeaderScaffold.kt`, `WorkoutTabsScreen.kt`, `MilestoneModels.kt`, `MilestoneShowcaseComponents.kt`, `RaceResultsSchema.kt`, `RaceResultsStore.kt`, `WorkoutRepository.kt`, `StandaloneRaceImportHelper.kt`, `ImportEngine.kt`, `ManualRaceEntryTest.kt`, `ManualRaceEntryUiTest.kt`, `CollapsingTabHeaderScaffoldTest.kt`, `BackupMigrationCycleTest.kt`, `WorkoutSummariesRaceResultsMigrationTest.kt`, `SqliteSchemaParityContractTest.kt`
- **Jira**: `ATT-9866`, `ATT-10028`, `ATT-10029`, `ATT-10031` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Pure-JVM Form Validation, Sport-Specific Preset Reconciliation, Same-Day Overlap Matching, Chronological Interleaving & Default-Name Replacement (`TST-REV-026.1`, `ManualRaceEntryTest.kt`)*:
  • Verify `ManualRaceFormState` validation (required Event Name, reused `RaceResultFormState` distance/time/placement/URL rules, sport-switch incompatible-preset reconciliation in `selectSport`, legacy standalone Bike `fromRaceResult` hydration preserving distance as `PRESET_CUSTOM`, Metric & Imperial round-trip, Notes preservation) and `RaceResult` construction.
  • Verify `findSameDayOverlapCandidates` matches local calendar day, excludes workouts already linked to a `RaceResult`, prioritizes matching `BSportType` then unflagged workouts, and sorts chronologically.
  • Verify `shouldReplaceWorkoutNameWithRaceEvent` replaces blank/fileBaseName/sport-default names while preserving custom athlete-edited names, and `interleaveRaceListItems` chronologically interleaves standalone and linked races.
  2. *ViewModel Standalone CRUD, Overlap Linking vs. Standalone Persistence & DB Migration Parity (`TST-REV-026.2`, `ManualRaceEntryTest.kt`, `RacesAndEpicsViewModelTest.kt`, `WorkoutSummariesRaceResultsMigrationTest.kt`, `SqliteSchemaParityContractTest.kt`)*:
  • Verify `RacesAndEpicsViewModel` save without overlap inserts standalone row, save with same-day overlap exposes candidates and supports both Link-as-Race (`workoutId`, `race = true`, name update) and Save-Standalone (`workoutId = null`), plus edit and delete-by-id refresh.
  • Verify `WorkoutSummaries.db` v35 -> v36 `RaceResults.notes` migration `onCreate`/`onUpgrade` parity and `DatabaseSchemaRegistry` sync.
  3. *`.attbackup` Standalone Round-Trip & Incremental Merge Deduplication (`TST-REV-026.3`, `BackupMigrationCycleTest.kt`)*:
  • Verify full `.attbackup` restore and repeated incremental `ImportEngine.performIncrementalImport` preserve standalone `workout_id IS NULL` rows (including `notes`) with `0` duplicate inserts on repeat merge.
  4. *Behavioral Robolectric Compose UI, Collapsing Header Status-Bar Parity, 9-Locale Parity, Multi-Theme / Stress-Locale & Live Emulator Visual Inspection (`TST-REV-026.4`, `ManualRaceEntryUiTest.kt`, `RacesAndEpicsUiTest.kt`, `CollapsingTabHeaderScaffoldTest.kt`, `RaceHistoryEvaluationUiTest.kt`, `TranslationParityTest.kt`)*:
  • Verify header title row has no `+` button, bottom-right `+` `FloatingActionButton` visibility, bottom-right placement, and Add Race sheet trigger across `Races` (`List`, `History & Trends`, and empty state; hidden on `Epics`), 1:1 upward/downward collapsing-header and list scroll coordination across `Races -> List` (populated & short), `Races -> History & Trends`, `Epics`, tab-switch header re-expansion, `statusBarHeight` inclusion in `appBarMaxHeightPx`, pixel-verified absence of any pinned opaque `primaryContainer` status-bar scrim after upward scroll across Light/Dark/AMOLED themes, and direct `RacesAndEpicsContent` <-> `WorkoutTabsScreen` parity (`ATT-10029`), `ManualRaceEntrySheet` (`Run`/`Bike`/`Other` far right, `DatePickerDialog`, validation, save), `SameDayWorkoutOverlapSheet` (`Rule 73` stacked actions), interleaved `StandaloneRaceCard` + `EvaluatedRaceEntryCard` Edit & Delete (`AppDialogActions.DestructiveConfirmButton`), 9-locale parity, Light/Dark/`de`/`pl` `1.3x` stress screenshots, and live `emulator-5554` side-by-side verification (`0` crashes, `read_file` inspected per `Rule 8.5`).

### TST-REV-027: **Triathlon Race Sport Type, Standard Distances, DB v37 Migration & Split UI Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-027` (`REQ-REV-027.1`..`REQ-REV-027.4`)
- **Component**: `RaceResultsSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `RaceResultsStore.kt`, `ImportEngine.kt`, `FitRaceResultCodec.kt`, `RaceResult.kt`, `RaceResultFormState.kt`, `TriathlonSplitsComponents.kt`, `OfficialRaceResultFormCard.kt`, `EditWorkoutViewModel.kt`, `OfficialRaceResultSummaryCard.kt`, `ManualRaceEntryModels.kt`, `ManualRaceEntrySheet.kt`, `StandaloneRaceCard.kt`, `MilestoneShowcaseComponents.kt`, `RaceHistoryEvaluator.kt`, `RaceHistoryEvaluationView.kt`, `WorkoutSummariesRaceResultsMigrationTest.kt`, `SqliteSchemaParityContractTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `BackupMigrationCycleTest.kt`, `FitLosslessRoundTripTest.kt`, `RaceResultFormStateTest.kt`, `ManualRaceEntryTest.kt`, `ManualRaceEntryUiTest.kt`, `OfficialRaceResultUiTest.kt`, `RaceHistoryEvaluatorTest.kt`, `RaceHistoryEvaluationUiTest.kt`
- **Jira**: `ATT-10032` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *SQLite v36 -> v37 Migration Parity, Legacy Hydration, `.attbackup` & FIT 2.0 Round-Trip (`TST-REV-027.1`, `WorkoutSummariesRaceResultsMigrationTest.kt`, `SqliteSchemaParityContractTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `BackupMigrationCycleTest.kt`, `FitLosslessRoundTripTest.kt`)*:
  • Verify `WorkoutSummaries.db` `DB_VERSION == 37` synced in `DatabaseSchemaRegistry`, idempotent `v36 -> v37` and `v32 -> v37` `onUpgrade()` produce `27` columns 100% identical to fresh `onCreate()`, legacy pre-v37 rows hydrate with `null` splits, full & partial Triathlon splits round-trip via `WorkoutRepository` (`upsertRaceResult` / `getRaceResultForWorkout` / `getAllRaceResults`), full `.attbackup` restore & repeated incremental `ImportEngine` merge round-trip linked & standalone Triathlon rows with `0` duplicates, and `FitRaceResultCodec` round-trips fields `20..28` while keeping non-race & non-triathlon FIT files byte-identical.
  2. *Triathlon Presets, Split Parsing/Validation, Sum-Splits Helper & Same-Day Linking (`TST-REV-027.2`, `RaceResultFormStateTest.kt`, `EditWorkoutRaceResultViewModelTest.kt`, `ManualRaceEntryTest.kt`)*:
  • Verify `RaceSportType` storage mapping (`"RUN"`, `"BIKE"`, `"TRIATHLON"`, `"UNKNOWN"`), Triathlon presets (`TRI_SPRINT`, `TRI_OLYMPIC`, `TRI_MIDDLE_70_3`, `TRI_FULL`, `CUSTOM`) auto-filling Metric (`m`/`km`) & Imperial (`yd`/`mi`) distances while persisting exact SI meters, optional Swim/T1/Bike/T2/Run split parsing/validation (malformed times/distances rejected, partial splits allowed, chip-time vs split-sum variance allowed), 1-tap sum-splits helper, sport-switch preset reconciliation & non-triathlon split omission, and `ManualRaceFormState.toLinkedRaceResult` preserving `"TRIATHLON"`.
  3. *Triathlon Race History Evaluation, Career PRs & Split Display Rendering (`TST-REV-027.3`, `RaceHistoryEvaluatorTest.kt`, `RaceHistoryEvaluationUiTest.kt`, `OfficialRaceResultUiTest.kt`, `ManualRaceEntryUiTest.kt`)*:
  • Verify `RaceHistoryEvaluator` groups `RaceSportType.TRIATHLON` in canonical `[RUN, BIKE, TRIATHLON, OTHER]` order, infers & groups `CAT_TRI_SPRINT`/`CAT_TRI_OLYMPIC`/`CAT_TRI_MIDDLE_70_3`/`CAT_TRI_FULL`/`CAT_CUSTOM`, computes standard Triathlon PRs in Career Summary, plots Official Time Progression, omits misleading combined pace/speed, and renders `TriathlonSplitsDisplayStrip` cleanly in `OfficialRaceResultSummaryCard`, `StandaloneRaceCard`/`MilestoneOfficialResultStrip`, and `EvaluatedRaceEntryCard`.
  4. *9-Locale Parity, `de`/`pl`/`en` `360.dp @ 1.3x` Stress UI, Contracts & Live Emulator Verification (`TST-REV-027.4`, `ManualRaceEntryUiTest.kt`, `OfficialRaceResultUiTest.kt`, `RaceHistoryEvaluationUiTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
  • Verify 100% 9-locale parity across `values*/strings_race_results.xml` and `values*/strings_race_history.xml` (`0` unused keys, `0` inline emojis), `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest` (`WorkoutSummariesDatabaseManager.java <= 3,148`, `WorkoutRepository.kt <= 5,117`), `de`/`pl`/`en` `360.dp @ 1.3x` Light/Dark/AMOLED Robolectric screenshots (`0` mid-word wrap / clipping), and live `emulator-5554` verification (`0` crashes, `read_file` inspected per `Rule 8.5`).

### TST-REV-028: **Aftermath Extended Telemetry Charts, Multi-Sensor Running Dynamics Overlays & Full-Screen Map Scrubber Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-028` (`REQ-REV-028.1`..`REQ-REV-028.4`)
- **Component**: `MapModels.kt`, `WorkoutPathCursorExtractor.kt`, `WorkoutRepository.kt`, `WorkoutMultiSourceSampleDiscovery.kt`, `RunningDynamicsChartMath.kt`, `TelemetryZoneMath.kt`, `TelemetryMetricUtils.kt`, `TelemetryOverlayComponents.kt`, `TelemetryMetricGraph.kt`, `TelemetryChartOrder.kt`, `TelemetryChartStack.kt`, `TelemetryChartsConfigSheet.kt`, `TelemetryGraphColorPreferences.kt`, `FullScreenWorkoutScrubberModels.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `AftermathExtendedTelemetryChartsTest.kt`, `RunningDynamicsTelemetryChartsTest.kt`, `TelemetryChartOrderAndSheetTest.kt`, `TelemetryChartStackVisibilityTest.kt`, `FullScreenWorkoutScrubberModelsTest.kt`, `FullScreenWorkoutMapScrubberUiTest.kt`, `TelemetryGraphColorPreferencesTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-10308` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Symmetric SQLite PathPoint Loading & Multi-Sensor Overlay Discovery / Toggle UI (`TST-REV-028.1`, `AftermathExtendedTelemetryChartsTest.kt`)*:
  • Verify `WorkoutRepository` (`getWorkoutTrackPoints`, `getWorkoutTelemetryPoints`, `loadWorkoutDetailTelemetry`) loads `stepLengthM`, `verticalRatioPct`, `groundContactBalancePct`, and `temperatureC` (including negative `°C`) symmetrically, recognizes them in `hasScalarSensor`, and keeps legacy workouts unaffected.
  • Verify `WorkoutMultiSourceSampleDiscovery` discovers `>= 2` sources for `VO`, `GCT`, `STEP_LENGTH`, `VERTICAL_RATIO`, `GROUND_CONTACT_BALANCE`, and `TEMPERATURE` (accepting negative/zero temperatures), hides controls on single-source workouts, and `TelemetryChartStack` toggles individual source overlays with unit-converted Metric/Imperial `Ø` mean legends and per-source scrub header readouts.
  2. *`TelemetryChartKind` Ordering, Zero-Clutter Gating, Config Sheet & Custom Color Preferences (`TST-REV-028.2`, `AftermathExtendedTelemetryChartsTest.kt`, `TelemetryChartOrderAndSheetTest.kt`, `TelemetryChartStackVisibilityTest.kt`, `TelemetryGraphColorPreferencesTest.kt`)*:
  • Verify 14-kind canonical order (`SPEED_PACE..GROUND_CONTACT_TIME -> STEP_LENGTH -> VERTICAL_RATIO -> GROUND_CONTACT_BALANCE -> TEMPERATURE`), upgrade-safe decoding of legacy persisted orders, strict data gating in `availableTelemetryChartKinds`, `TelemetryChartsConfigSheet` visibility/drag-reorder/reset, and `TelemetryGraphColorPreferences` symmetric keys/defaults/override/reset.
  3. *Vertical Ratio 5-Tier Form Bands, GCT Balance 50% Symmetry Bands, Step Length & Negative Temperature Scaling (`TST-REV-028.3`, `AftermathExtendedTelemetryChartsTest.kt`, `TelemetryZoneMathTest.kt`, `TelemetryMetricUtilsTest.kt`)*:
  • Verify Garmin 5-tier `VERTICAL_RATIO` thresholds (`< 6.1 / 6.1–7.4 / 7.5–8.6 / 8.7–10.1 / > 10.1%`), 5-tier gradient/scrub/histogram colors and monochrome override fallback; `GROUND_CONTACT_BALANCE` `50.0%` center dashed line, symmetric deviation bands, P2/P98 IQR bounds, and `% L / % R` formatting; `STEP_LENGTH` (`m`/`ft`, exact sub-1.0 span `mapTelemetryValueToY` vertical scaling); and `TEMPERATURE` (`°C`/`°F`, negative temperatures `-10..0 °C` & freezing reference line).
  4. *Full-Screen Map Scrubber Parity, 9-Locale Parity, LoC Contracts & Rule 8.5 Visual Inspection (`TST-REV-028.4`, `FullScreenWorkoutScrubberModelsTest.kt`, `FullScreenWorkoutMapScrubberUiTest.kt`, `AftermathExtendedTelemetryChartsTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
  • Verify `FullScreenScrubberMetric` discovery, `toTelemetryMetricType`, chip labels, and live scrub readouts for all 6 metrics; verify `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest` (`WorkoutRepository <= 5,117`, `TelemetryMetricGraph <= 1,965`), Light/Dark/AMOLED & `de`/`pl`/`en` `360.dp @ 1.3x` Robolectric PNGs, and live `emulator-5554` screenshots audited via `read_file` (`Rule 8.5`, `0` crashes).

### TST-REV-029: **Aftermath Running Dynamics Summary Card, Strict Data-Gated Visibility & `v7|` Tab Migration Verification Suite (`ATT-8194`)** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-REV-029` (`REQ-REV-029.1`..`REQ-REV-029.3`)
- **Component**: `RunningDynamicsSummary.kt`, `RunningDynamicsSummaryCard.kt`, `WorkoutData.kt`, `WorkoutDataMapper.kt`, `WorkoutDetailTabConfig.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `RunningDynamicsSummaryCardUiTest.kt`, `WorkoutDetailTabsTest.kt`, `WorkoutDataMappingSymmetryTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-8194` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Summary Extraction, Plausibility Bounds & Cycling/Empty Gating (`TST-REV-029.1`, `RunningDynamicsSummaryCardUiTest.kt`, `WorkoutDataMappingSymmetryTest.kt`)*:
     • Verify `WorkoutDataMapper.resolveRunningDynamicsSummary` & `RunningDynamicsSummary.fromPathPoints` populate avg/min/max for all 5 RD channels on running workouts, reject out-of-range/NaN values, return `null` on `BSportType.BIKE` (even if extrema rows exist) and on running workouts with zero RD data, and preserve single-row vs batch mapping symmetry.
  2. *`WorkoutDetailSectionType.RUNNING_DYNAMICS` & `v6| -> v7|` Tab Migration (`TST-REV-029.2`, `WorkoutDetailTabsTest.kt`, `RunningDynamicsSummaryCardUiTest.kt`)*:
     • Verify `DEFAULT_TABS` includes `RUNNING_DYNAMICS` in `tab_overview` after `DETAILS`, `toWorkoutSectionTypeOrNull() == null`, legacy `v6|` payloads auto-migrate `RUNNING_DYNAMICS` into `tab_overview`, user move/removal persists under `v7|`, and `filterVisibleWorkoutDetailTabs` hides custom RD-only tabs when `hasRunningDynamics == false`.
  3. *Collapsible Summary Card Rendering, Stress Locales & Live Emulator Verification (`TST-REV-029.3`, `RunningDynamicsSummaryCardUiTest.kt`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`)*:
     • Render `RunningDynamicsSummaryCard` and `WorkoutDetailTabbedContent` via Robolectric `createComposeRule()` verifying avg + min/max for Step Length (`m`/`ft`), VO (`cm`/`in`), VR (`%`), GCT (`ms`), visual `GroundContactBalanceBar`, collapse/expand toggle, zero rendering on cycling/non-RD workouts, `en`/`de`/`pl` `360.dp @ 1.3x` Light/Dark/AMOLED PNGs, and live `emulator-5554` scrolled below-the-fold screenshots audited via `read_file` (`Rule 8.5`).

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-TST-REVIEWS` work-product control header and Change History. |
| `1.0.1` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Added `TST-REV-016` `[Planned]` (`TST-REV-016.1`–`.2`, strictly symmetric `REQ-REV-015`) using `v2.createComposeRule` for idle click-through, zero duplicate semantics, on-demand frame-synced `headerLayer` capture, and contract hygiene (`N/A - no new or modified UI strings`). |
| `1.0.2` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Promoted `TST-REV-016` to `[Implemented]` following Stage 4 test construction (`MapDetailLayoutOffscreenHeaderUiTest.kt`) and incremental Gradle verification. |
| `1.0.3` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Promoted `TST-REV-016` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9302`) `76/76 PASS` across 12 suites on `2251a7de` (`Rule 7.5`, zero `app/` diff post-`2251a7de`, `0` compiler warnings, `4/4` linters PASS), clean-checkout `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9168_walkthrough.md`. |
| `1.0.4` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Stage 6 Bounce 1 (`Implemented`): added `activeSnapshotWithTransparentForeground_blocksPointerClicksOnOffscreenHeader_tstRev016_2` and `onRoot().captureToImage()` draw-pass verification (`headerDrawCount > 0`), re-verified `77/77 PASS` across 12 suites (`0` compiler warnings, `4/4` linters PASS). |
| `1.0.5` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Promoted `TST-REV-016` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9314`) `77/77 PASS` across 12 suites on `408d9fb0` (`Rule 7.5`, zero `app/` diff post-`408d9fb0`, `0` compiler warnings, `4/4` linters PASS), clean-checkout `--check-verified-evidence` `exit 0`, and updated `docs/engineering/walkthroughs/ATT-9168_walkthrough.md`. |
| `1.0.6` | 2026-11-20 | AI Agent (`ATT-9067`, `--as agent1`) | `ATT-9067` | Added `TST-REV-017` `[Planned]` (`TST-REV-017.1`–`.2`, strictly symmetric `REQ-REV-016`) using `@GraphicsMode(NATIVE)` `v2.createComposeRule` for tabbed & fallback `TrackLayersMenuButton` click-through, `FLOATING CONTROLS` `.zIndex(1f)` & `onInteractiveCanvasTouch(false)` gesture isolation, `DropdownMenu` track selection, and contract hygiene (`N/A - no new or modified UI strings`). |
| `1.0.7` | 2026-11-20 | AI Agent (`ATT-9067`, `--as agent1`) | `ATT-9067` | Promoted `TST-REV-017` to `[Implemented]` following Stage 4 construction of `TrackOnMapLayersUiTest.kt`. |
| `1.0.8` | 2026-11-20 | AI Agent (`ATT-9067`, `--as agent1`) | `ATT-9067` | Promoted `TST-REV-017` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9334`) `103/103 PASS` across 25 suites on `1c1df08e` (`0` `app/` diff post-`1c1df08e`, `0` compiler warnings, `4/4` linters PASS), `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9067_walkthrough.md`. |
| `1.0.9` | 2026-11-21 | Lane B Flash (`ATT-6047`, `--as agent1`) | `ATT-6047` | Added `[Planned]` `TST-REV-018` verification suite for `REQ-REV-017` (`WorkoutCluster` encapsulation, move/delete altitude extrema & bounds, and contract checks). |
| `1.0.10` | 2026-11-21 | Lane B Flash (`ATT-6047`, `--as agent1`) | `ATT-6047` | Promoted `TST-REV-018` to `[Implemented]` following Stage 4 unit test additions in `WorkoutClusterApexTest.kt` and `EditWorkoutClusterTest.kt`. |
| `1.0.11` | 2026-11-21 | Lane B Flash (`ATT-6047`, `--as agent1`) | `ATT-6047` | Promoted `TST-REV-018` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9407`) `106/106` & Stage 4 `131/131` PASS (`+1/1` isolated `WorkoutClusterPreviewPersistenceTest`) + `4/4` linters PASS @ `e9af7578`, `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-6047_walkthrough.md`. |
| `1.0.12` | 2026-11-24 | Lane 2 Author (`ATT-9022`, `--as agent1`) | `ATT-9022` | Added and verified `TST-REV-019` (`TST-REV-019.1`..`TST-REV-019.3`): `WorkoutFilterCriteriaEpicTest` (`8/8`), `WorkoutClassificationAndEpicUiTest` (`4/4` Robolectric Compose), plus `WorkoutFilterCriteriaRaceTest`, `ActiveFilterChipsRowTest`, `EditWorkoutClassificationLayoutContractTest`, `EditWorkoutViewModelTest`, `WorkoutHeaderRaceBadgeVisualContractTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest` (`72/72 PASS`, `0` new warnings), plus 6 Light/Dark `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`). |
| `1.0.13` | 2026-11-25 | Lane 1 Author (`ATT-9023`, `--as agent1`) | `ATT-9023` | Added and verified `TST-REV-020` (`TST-REV-020.1`..`TST-REV-020.3`): `RacesAndEpicsModelsTest` (`6/6`), `RacesAndEpicsUiTest` (`5/5` Robolectric Compose `v2.createComposeRule`), plus `NavigationDrawerStateTest`, `NavigationDrawerAndDialogContractTest`, `AppNavigationDrawerTest`, `AppNavigationDrawerContractTest`, `SingleActivityNavigationTest`, `AthleteProfileContractAndLocalizationTest`, `AndroidViewModelReflectionContractTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest` (`96/96 PASS`, `0` new warnings), plus 6 Light/Dark/Drill-Down `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`). |
| `1.0.14` | 2026-11-25 | Lane 1 Author (`ATT-9027`, `--as agent1`) | `ATT-9027` | Added and verified `TST-REV-021` (`TST-REV-021.1`..`TST-REV-021.3`): `RaceHistoryEvaluatorTest` (`5/5` pure-JVM), `RaceHistoryEvaluationUiTest` (`4/4` Robolectric Compose `v2.createComposeRule`), plus `RacesAndEpicsModelsTest` (`6/6`), `RacesAndEpicsUiTest` (`5/5`), `TranslationParityTest` (`11/11`), `ThemeColorCentralizationAuditTest` (`5/5`), `AndroidViewModelReflectionContractTest` (`2/2`), and `ArchitectureConformanceContractTest` (`11/11`) (`49/49 PASS`, `0` new compiler warnings), plus 5 Light/Dark `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`, `CRASH_COUNT=0`). |
| `1.0.15` | 2026-11-25 | Lane 1 Author (`ATT-9027`, `--as agent1`) | `ATT-9027` | Stage 6 Bounce 1/5 heal: added 2 pure-JVM regression tests in `RaceHistoryEvaluatorTest` (`7/7`; `51/51 PASS` across 8 suites, `0` new warnings) covering `< 1 km` custom distances (`200 m`/`400 m`), unified PR tie-breaking, flat-domain `yMid` alignment & single-race distinct Overall+AG Y-axis bounds, plus recaptured & verified 5 Light/Dark `emulator-5554` screenshots (opaque status-bar scrim, 2-line `M40-44` banner, genuine Dark 10K Time & Placement charts). |
| `1.0.16` | 2026-11-26 | Lane 3 Author (`ATT-9715`, `--as agent1`) | `ATT-9715` | Added and verified `TST-REV-022` (`TST-REV-022.1`..`TST-REV-022.4`): `TelemetryChartOrderAndSheetTest` (`7/7` pure-JVM + DataStore + Robolectric Compose drag/reset/`key(kind)` overlay preservation/async anti-snap-back), plus `TelemetryChartStackVisibilityTest` (`9/9`), `WorkoutDetailSectionOrderUiTest` (`5/5`), `MapDetailLayoutOffscreenHeaderUiTest` (`4/4`), `TranslationParityTest` (`11/11`), and `ArchitectureConformanceContractTest` (`11/11`) (`47/47 PASS`, `0` new warnings), plus 3 clean Light/Dark live `emulator-5554` screenshots (including live drag + cold-restart persistence, zero status-bar overlap, `0` crashes/ANRs) inspected via `read_file` (`Rule 8.5`). |
| `1.0.17` | 2026-11-26 | Lane 1 Author (`ATT-9722`, `--as agent1`) | `ATT-9722` | Added and verified `TST-REV-023` (`TST-REV-023.1`..`TST-REV-023.4`): `WorkoutMmpBenchmarkQueriesTest` (`4/4`), `WorkoutMmpCurveModelsTest` (`5/5`), `WorkoutMmpCurveCardUiTest` (`4/4`), `TrackOnMapAftermathViewModelTest` (`13/13`), `WorkoutDetailSectionOrderUiTest` (`5/5`), `TranslationParityTest` (`11/11`), `ThemeColorCentralizationAuditTest` (`5/5`), `ArchitectureConformanceContractTest` (`11/11`), and `TryWithResourcesCursorAuditTest` (`5/5`) (`63/63 PASS`, `0` new warnings), plus Light/Dark preview & live `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`). |
| `1.0.18` | 2026-11-27 | Lane 2 Author (`ATT-9765`, `--as agent1`) | `ATT-9765` | Expanded and verified `TST-REV-023` (`TST-REV-023.3`..`TST-REV-023.7`): added `WorkoutDetailPowerCurveTabUiTest` (`4/4`) & `WorkoutDetailTabsTest` (`24/24`, covering `v4|`->`v5|` custom migration, `hasPowerCurve` filtering, 9-locale parity), updated dependent tab suites (`WorkoutMmpCurveCardUiTest` `4/4`, `WorkoutMmpCurveModelsTest` `5/5`, `HrvThresholdSummaryCardTest` `11/11`, `WorkoutDetailTabsConfigFocusUiTest` `3/3`, `WorkoutDetailSectionOrderUiTest` `5/5`, `WorkoutDetailSectionNavigationUiTest` `5/5`, `WorkoutDetailTabbedContentTest` `7/7`, `ActivityCarriageSyncBarUiTest` `8/8`, `AdvancedTuningAccordionTest` `17/17`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `11/11`; `116/116 PASS`, `0` new warnings), plus `en` Light, `de` Dark stress-locale & live `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`, `0` crashes/ANRs). |
| `1.0.19` | 2026-11-27 | Lane 2 Author (`ATT-9774`, `--as agent1`) | `ATT-9774` | Updated `TST-REV-020.1` (`[Verified]`): added `drawer_races_epics` below `drawer_athlete_profile` placement verification in `RacesAndEpicsModelsTest` & `NavigationDrawerStateTest`. |
| `1.0.20` | 2026-11-28 | Lane 2 Author (`ATT-9819`, `--as agent1`) | `ATT-9819` | Added and verified `TST-REV-024` (`TST-REV-024.1`..`TST-REV-024.4`): `MmpDensityCalculatorTest` (`8/8`), `WorkoutMmpBenchmarkQueriesTest` (`5/5`), `WorkoutMmpCurveModelsTest` (`6/6`), `WorkoutMmpCurveCardUiTest` (`8/8`), `WorkoutDetailPowerCurveTabUiTest` (`4/4`), `TranslationParityTest` (`12/12`), `ThemeColorCentralizationAuditTest` (`5/5`), and `ArchitectureConformanceContractTest` (`13/13`) (`61/61 PASS`, `0` new compiler warnings), plus Light/AMOLED/`de` Dark previews and 4 live `emulator-5554` Light/Dark/Scrub/Toggle screenshots inspected via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.21` | 2026-11-29 | Lane 2 Author (`ATT-9843`, `--as agent1`) | `ATT-9843` | Expanded and verified `TST-REV-020` (`TST-REV-020.4`..`TST-REV-020.5`): `RacesAndEpicsModelsTest` (`9/9`), `RacesAndEpicsUiTest` (`10/10`), `WorkoutPhotoManagerTest` (`12/12`), `RaceHistoryEvaluatorTest` (`7/7`), `RaceHistoryEvaluationUiTest` (`4/4`), `TranslationParityTest` (`12/12`), `ThemeColorCentralizationAuditTest` (`5/5`), `ArchitectureConformanceContractTest` (`13/13`), `AndroidViewModelReflectionContractTest` (`2/2`), and `TryWithResourcesCursorAuditTest` (`5/5`) (`79/79 PASS`, `0` new compiler warnings, `0` added-line Detekt findings), plus 6 Light/Dark/AMOLED/`de` & live `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.22` | 2026-11-29 | Lane 2 Author (`ATT-9843`, `--as agent1`) | `ATT-9843` | Stage 6 Bounce 1/5 heal: added `RacesAndEpicsViewModelTest` (`2/2 PASS`, verifying forced photo reload on re-entry with unchanged `milestoneIds` and transient IO failure cache preservation), eliminated both Kotlin compiler warnings (`WorkoutPhotoManager.kt` & `MilestoneShowcaseComponents.kt`), re-verified `81/81` targeted tests PASS (`0` compiler warnings on touched lines, `0` added-line Detekt findings). |
| `1.0.23` | 2026-12-01 | Lane 2 Author (`ATT-9969`, `--as agent1`) | `ATT-9969` | Added and verified `TST-REV-025` (`TST-REV-025.1`..`TST-REV-025.4`): `RunningDynamicsTelemetryChartsTest` (`6/6`, method-level `@Tst`), `TelemetryChartOrderAndSheetTest` (`7/7`), `TelemetryChartStackVisibilityTest` (`9/9`), `TelemetryMetricUtilsTest` (`14/14`), `TelemetryZoneMathTest` (`22/22`), `TelemetryGraphColorPreferencesTest` (`7/7`), `ThemeColorCentralizationAuditTest` (`5/5`), and `ArchitectureConformanceContractTest` (`14/14`) (`84/84 PASS`, `0` new compiler warnings), plus 6 Light/Dark/AMOLED/`de`/`pl` Robolectric PNGs and live `emulator-5554` screenshot verified via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.24` | 2026-12-02 | Lane 2 Author (`ATT-9969`, `--as agent1`) | `ATT-9969` | Stage 6 Bounce 1/5 heal: enforced `MIN_VO_SPAN_IN = 1.0` + IEEE-754 span guard in `RunningDynamicsChartMath.kt`, added `@Tst("TST-REV-025.3")` Imperial VO `>= 1.0 in` + `mapTelemetryValueToY` top-alignment regression test (`RunningDynamicsTelemetryChartsTest` `7/7`), and routed screenshot writes via `GoldenScreenshotOutput.saveBitmapPng` (`0` dirty tracked PNGs). |
| `1.0.25` | 2026-12-02 | Lane 1 Author (`ATT-9866`, `--as agent1`) | `ATT-9866` | Added and verified `TST-REV-026` (`TST-REV-026.1`..`TST-REV-026.4`): `ManualRaceEntryTest` (`5/5`), `ManualRaceEntryUiTest` (`7/7` Robolectric Compose), `BackupMigrationCycleTest` (`6/6`), `WorkoutSummariesRaceResultsMigrationTest` (`5/5`), `WorkoutSummariesPauseMigrationTest` (`6/6`), `SqliteSchemaParityContractTest` (`6/6`), `DatabaseSchemaRegistryParityContractTest` (`2/2`), `RaceResultFormStateTest` (`6/6`), `RaceHistoryEvaluatorTest` (`7/7`), `RaceHistoryEvaluationUiTest` (`4/4`), `RacesAndEpicsModelsTest` (`9/9`), `RacesAndEpicsUiTest` (`10/10`), `RacesAndEpicsViewModelTest` (`2/2`), `TranslationParityTest` (`12/12`), `AndroidViewModelReflectionContractTest` (`2/2`), and `ArchitectureConformanceContractTest` (`14/14`) (`103/103 PASS`, `:app:detekt` `0` issues, `0` touched compiler warnings), plus 3 Light/Dark/`de`/`pl` `1.3x` Robolectric PNGs and 4 live `emulator-5554` PNGs verified via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.27` | 2026-12-05 | Lane 3 Author (`ATT-10013`, `--as agent1`) | `ATT-10013` | Expanded and verified `TST-REV-025` (`TST-REV-025.3`, `TST-REV-025.4`): `RunningDynamicsTelemetryChartsTest` (`9/9`, adding WCAG `>= 3.0:1` 5-tier contrast + warm amber-orange Band 4 + zone gradient/scrub color + rendered 5-band Light/AMOLED bitmap + custom `MAGENTA` override/reset verification), `TelemetryGraphColorPreferencesTest` (`8/8`, adding `hasCustomColorOverride` test), `TelemetryZoneMathTest` (`22/22`), `ThemeColorCentralizationAuditTest` (`6/6`), and `TelemetryGraphColorContrastTest` (`4/4`) (`49/49 PASS`, `0` new compiler warnings), plus Light/AMOLED Robolectric gallery & live `emulator-5554` Light/Dark screenshots verified via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.28` | 2026-12-05 | Lane 1 Author (`ATT-10028`, `--as agent1`) | `ATT-10028` | Updated `TST-REV-026.4` (`[Implemented] (Reverted: ATT-10029)` preserved while `ATT-10029` remains open) and `ManualRaceEntryUiTest`: verified header title row has no `+` button, bottom-right `FloatingActionButton` renders in bottom-right quadrant across `Races -> List`, `Races -> History & Trends`, and empty state and opens `ManualRaceEntrySheet`, and is hidden on `Epics`. |
| `1.0.29` | 2026-12-05 | Lane 2 Author (`ATT-10029`, `--as agent1`) | `ATT-10029` | Restored `TST-REV-026` to `[Verified]` and expanded `TST-REV-026.4` with 3 touch-drag Compose UI scroll coordination tests in `RacesAndEpicsUiTest` (`13/13`; `52/52` milestones suite PASS, `:app:detekt` `0` unbaselined findings, `0` new compiler warnings) plus 5 live `emulator-5554` `de`/`en` before/after upward-scroll & downward-return PNGs verified via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.30` | 2026-12-05 | Lane 2 Author (`ATT-10031`, `--as agent1`) | `ATT-10031` | Expanded and verified (`[Verified]`) `TST-REV-021` (`.1`–`.3`) and `TST-REV-026` (`.1`, `.4`) for sport-specific distance presets (`Run`/`Bike`/`Other`), sport-switch preset reconciliation, legacy Bike hydration, and cycling standard buckets (`40K_TT`/`100K`/`150K`/`200K`): `ManualRaceEntryTest` (`7/7`), `ManualRaceEntryUiTest` (`9/9`), `RaceHistoryEvaluatorTest` (`8/8`), `RaceHistoryEvaluationUiTest` (`5/5`), `RaceResultFormStateTest` (`8/8`), `EditWorkoutRaceResultViewModelTest` (`6/6`), `OfficialRaceResultUiTest` (`5/5`), and `TranslationParityTest` (`12/12`) (`60/60` PASS, `0` warnings in touched files), plus 10 live `emulator-5554` `de`/`en` PNGs verified via `read_file` (`Rule 8.5`, `CRASH_LOG=<EMPTY>`, bundle `docs/engineering/test_evidence/tickets/ATT-10031/`). |
| `1.0.31` | 2026-12-05 | Lane 2 Author (`ATT-10029`, `--as agent1`) | `ATT-10029` | PO-review revision (`pixel10_att10029_statusbar.png`): added `CollapsingTabHeaderScaffoldTest` (`2/2`, Light/Dark/AMOLED pixel-verified transparent status-bar scroll-away + direct `WorkoutTabsScreen` <-> `RacesAndEpicsContent` parity with `48.dp` status-bar insets) and expanded `RacesAndEpicsUiTest` (`14/14`, adding status-bar inset scroll-away pixel test); verified `221/221` targeted tests PASS across `CollapsingTabHeaderScaffoldTest`, `ui.aftermath.milestones.*`, and `ui.aftermath.workoutlist.*` (`:app:detekt` `0` findings, `0` compiler warnings in touched files) plus 8 side-by-side live `emulator-5554` Light/`de` & Dark/`en` PNGs verified via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.32` | 2026-12-05 | Lane 2 Author (`ATT-10032`, `--as agent1`) | `ATT-10032` | Added `[Planned]` `TST-REV-027` (`TST-REV-027.1`..`TST-REV-027.4`) covering `WorkoutSummaries.db` `v36 -> v37` migration & Rule 64 parity, legacy DB hydration, `.attbackup` & FIT 2.0 round-trip, Triathlon presets & Swim/T1/Bike/T2/Run split validation, `RaceHistoryEvaluator` grouping/PRs, 9-locale parity, and `de`/`pl`/`en` `360.dp @ 1.3x` UI + live emulator verification. |
| `1.0.33` | 2026-12-05 | Lane 2 Author (`ATT-10032`, `--as agent1`) | `ATT-10032` | Promoted `TST-REV-027` (`TST-REV-027.1`..`TST-REV-027.4`) to `[Verified]` after verifying `135/135` PASS across 19 targeted & contract suites (`WorkoutSummariesRaceResultsMigrationTest` `6/6`, `SqliteSchemaParityContractTest` `6/6`, `DatabaseSchemaRegistryParityContractTest` `2/2`, `BackupMigrationCycleTest` `7/7`, `FitLosslessRoundTripTest` `10/10`, `RaceResultFormStateTest` `9/9`, `EditWorkoutRaceResultViewModelTest` `7/7`, `ManualRaceEntryTest` `8/8`, `ManualRaceEntrySameDayQueryTest` `3/3`, `ManualRaceEntryUiTest` `9/9`, `OfficialRaceResultUiTest` `7/7`, `RaceHistoryEvaluatorTest` `9/9`, `RaceHistoryEvaluationUiTest` `5/5`, `TriathlonRaceUiTest` `7/7`, `SportingJourneyInsightsRepositoryTest` `5/5`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`, `ArchitectureConformanceContractTest` `14/14`, `DetailedDesignParityContractTest` `3/3`), `0` touched compiler warnings, 11 `read_file`-inspected screenshots (`4` `en`/`de`/`pl` `360.dp @ 1.3x` Light/Dark/AMOLED + `7` live `emulator-5554` Light/Dark `en`/`de`, `ZERO_CRASHES_VERIFIED`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10032/`. |
| `1.0.34` | 2026-12-09 | Lane 2 Author (`ATT-10308`, `--as agent1`) | `ATT-10308` | Added `[Planned]` `TST-REV-028` (`TST-REV-028.1`..`TST-REV-028.4`) covering `PathPoint` loader symmetry, multi-sensor source overlays across VO/GCT and all 4 new charts, Garmin 5-tier Vertical Ratio bands, 50% GCT Balance symmetry bands, Step Length & negative Temperature scaling, Full-Screen Map Scrubber parity, 9-locale parity, and `Rule 8.5` Light/Dark/AMOLED/`de`/`pl` + live `emulator-5554` verification. |
| `1.0.35` | 2026-12-09 | Lane 2 Author (`ATT-10308`, `--as agent1`) | `ATT-10308` | Promoted `TST-REV-028` (`TST-REV-028.1`..`TST-REV-028.4`) to `[Verified]` following `119/119` PASS across 12 targeted & contract suites (`AftermathExtendedTelemetryChartsTest` `5/5`, `RunningDynamicsTelemetryChartsTest` `9/9`, `TelemetryChartOrderAndSheetTest` `7/7`, `TelemetryChartStackVisibilityTest` `9/9`, `FullScreenWorkoutScrubberModelsTest` `9/9`, `FullScreenWorkoutMapScrubberUiTest` `4/4`, `TelemetryGraphColorPreferencesTest` `8/8`, `TelemetryMetricUtilsTest` `14/14`, `TelemetryZoneMathTest` `22/22`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `14/14`, `ThemeColorCentralizationAuditTest` `6/6`), `0` touched compiler warnings, 8 `read_file`-inspected screenshots (`4` `en`/`de`/`pl` `360.dp @ 1.3x` Light/Dark/AMOLED Robolectric + `4` live `emulator-5554` Light/Dark/Full-Screen Scrubber, `LOGCAT_CRASH_LEN=0`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10308/`. |
| `1.0.36` | 2026-12-09 | Lane 2 Author (`ATT-10308`, `--as agent1`) | `ATT-10308` | Stage 6 Bounce 1/5 heal: threaded localized `gct_balance_left_short`/`gct_balance_right_short` (`L/P`, `G/D`, etc.) through `formatMeanForMetric`, `formatOverlayScalarWithUnit`, `formatTelemetryHeaderWithOverlays`, `FullScreenWorkoutMapScrubberPanel` -> `formatFullScreenScrubReadout`, and `TelemetryMetricUtils.formatValue` (with `"L"`/`"R"` defaults), added `localizedGctBalanceLabels_threadThroughOverlayScrubberAndMetricUtilsFormatters` in `AftermathExtendedTelemetryChartsTest` (`6/6`; `120/120` targeted PASS), and fixed Section 5.3 captions in `ATT-10308.md`. |
| `1.0.37` | 2026-12-12 | Lane 2 Author (`ATT-8194`, `--as agent1`) | `ATT-8194` | Added `[Planned]` `TST-REV-029` (`.1`–`.3`, symmetric with `REQ-REV-029` `v1.0.34`) covering Aftermath `RunningDynamicsSummary` resolution & strict cycling/zero-data gating, `WorkoutDetailSectionType.RUNNING_DYNAMICS` `v6| -> v7|` tab migration, collapsible card rendering with avg/min-max & shared `GroundContactBalanceBar`, 9-locale `de`/`pl`/`en` stress layouts, and live `emulator-5554` verification. |
| `1.0.38` | 2026-12-12 | Lane 2 Author (`ATT-8194`, `--as agent1`) | `ATT-8194` | Promoted `TST-REV-029` (`.1`–`.3`, symmetric with `REQ-REV-029` `v1.0.35`) to `[Verified]` following `128/128 PASS` across 11 targeted suites, `Rule 8.5` `read_file` visual verification across Light/Dark/AMOLED & `en`/`de`/`pl` `360.dp @ 1.3x` + live `emulator-5554` scrolled below-the-fold & `Map & Graphs` coordination PNGs (`LOGCAT_CRASH_LEN=0`), and `auto_gate` evidence bundle generation (`docs/engineering/test_evidence/tickets/ATT-8194/`). |
