# Living Requirements: Jubilee Milestones & App Reviews

**Document ID**: `DOC-REQ-REVIEWS`  
**Version**: 1.0.31  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Clean  

**Domain**: `aftermath_reviews`  
**Prefixes**: `REV`  
**Scope**: Milestone workout auto-naming, jubilee achievements, Google Play in-app reviews, athlete feedback, and supporter tier promotions.  
**Total Requirements**: 26

---

### REQ-REV-001: Sport-Specific Finished Workout Milestone Counting & In-Memory Detection [Verified]
- **Tests**: `TST-REV-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `MilestoneAutoNamingManager.kt`
- **Rationale**: Reaching round training milestones (100, 250, 500, 1000, 1500, 2000...) represents a major personal athletic achievement. The system SHALL maintain independent, accurate session counters segregated per primary sport type in SQLite rather than conflating all activities into an aggregate sum.
- **Description**:
  1. `WorkoutSummariesDatabaseManager` SHALL provide `getFinishedWorkoutCountForSport(long sportId): int` querying `SELECT COUNT(*) FROM WorkoutSummaries WHERE finished = 1 AND sportId = ?`.
  2. The system SHALL evaluate milestone workout counts according to the exact progression rule: `count == 100 || count == 250 || (count >= 500 && count % 500 == 0)`.
  3. Milestone evaluation SHALL execute on a background IO dispatcher (`Dispatchers.IO`) immediately following session finalization.

### REQ-REV-002: Dynamic Milestone Workout Auto-Naming & Export Title Propagation [Verified]
- **Tests**: `TST-REV-002`, `TST-REV-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MilestoneAutoNamingManager.kt`, `WorkoutAutoNamingHelper.kt`, `TrackerService.java`
- **Rationale**: Milestone sessions should be visibly celebrated across the athlete's entire ecosystem (session history, cloud sync, Strava, and TCX/FIT exports).
- **Description**:
  1. When a finished workout matches a milestone count for its sport type, the system SHALL format the workout title using the localized pattern: `[Count]. [SportName]: [GeneratedName]` (e.g. `100. Radfahrt: Hausrunde` / `100th Ride: Home Loop`).
  2. The milestone-augmented title SHALL be persisted into `WorkoutSummaries.WORKOUT_NAME` prior to external cloud sync or TCX/FIT export, ensuring zero-touch propagation without modifying export codecs.
  3. Non-milestone sessions SHALL retain standard naming behavior without counter prefixing.

### REQ-REV-003: First-Jubilee Celebration Dialog & Multi-Channel Engagement [Verified]
- **Tests**: `TST-REV-003`, `TST-REV-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `FirstJubileeCelebrationDialog.kt`, `MainActivityWithNavigation.kt`
- **Rationale**: Reaching the very first milestone across any sport is an athlete's peak emotional moment. The app SHALL present a celebratory Material 3 dialog offering frictionless personal email feedback, Google Play review, and an authentic supporter appeal.
- **Description**:
  1. Upon saving the session that achieves the athlete's first milestone ever across any sport, if `!settingsDataStore.hasShownFirstJubileePrompt`, the app SHALL display `FirstJubileeCelebrationDialog`.
  2. The dialog SHALL display a grounded, motivating milestone achievement message (`jubilee_dialog_message`) celebrating the first milestone with down-to-earth copy (*"ein schöner Meilenstein! Da kommen sicherlich noch ein paar dazu"* / *"a great milestone! There will surely be more to come"*).
  3. The dialog layout SHALL arrange engagement options in strict top-to-bottom order:
     a. **Personal Email Feedback Action (Top)**: Preceded by transitional prompt `jubilee_email_feedback_prompt`, providing button `jubilee_action_email_feedback` launching an email draft to `rainer.blind@gmail.com` with pre-filled subject and diagnostic app version info.
     b. **Google Play Store Review Action (Middle)**: Preceded by transitional prompt `jubilee_review_prompt`, providing button `jubilee_action_review` requesting rating via Google Play's `ReviewManager`. To prevent silent no-ops, clicking 'Bei Google Play bewerten' SHALL guarantee a visible outcome: in `BuildConfig.DEBUG` or when `launchReviewFlow` completes in `< 300ms` without displaying UI (or if `Context` cannot be unwrapped to an `Activity`), the system SHALL immediately fallback to opening the Play Store listing via `market://details?id=com.atrainingtracker` (with HTTPS web fallback).
     c. **Financial Support Card (Bottom)**: Displayed conditionally at the very bottom of the content column for both `SupporterTier.FREE` and `SupporterTier.PIONEER` tiers (whenever the athlete has no active paid recurring subscription). The card SHALL display `jubilee_supporter_appeal_message` and navigation button `jubilee_action_upgrade_pro` routing to `NavRoutes.SUPPORTER`. For athletes with active paid subscriptions (`BRONZE`, `SILVER`, `GOLD`, `DIAMOND`), the card SHALL be cleanly omitted.
  4. The dialog SHALL provide a dismiss action (`jubilee_action_dismiss`) in the sheet's `actions` slot marking the milestone as acknowledged.
  5. All user-facing strings SHALL maintain 100% localization parity across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) with zero decorative inline Unicode emojis (`ATT-5400`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-REV-003` (Clauses 2, 3, 4, 5), targeting `FirstJubileeCelebrationDialog.kt` and `strings.xml`.
2. *Historical Origin & Commit Trace*: `ATT-2308` (initial jubilee celebration dialog), refined in `ATT-5467`, `ATT-5659`, and `ATT-5658` (grounded wording, top-to-bottom reordering: Email -> Play Store -> Financial Support, and financial support visibility for Pioneers).
3. *Root Reason for Existing Formulation*: Historical copy positioned the financial supporter card at the top and tied its visibility to `!isProActive`. Because `SupporterTier.PIONEER.isPro == true`, Pioneers were treated as paid subscribers and excluded from seeing the voluntary development support option. Furthermore, the celebratory text was previously overly grandiose (*"Das ist ein beeindruckender Meilenstein"*).
4. *Preservation of Core Invariants*: Single-prompt invariant (`REQ-REV-004`) preserved; ReviewManager flow and fallback preserved; zero decorative emojis preserved; Rule 73 stacked button layout preserved.

### REQ-REV-004: Single-Prompt Invariant Persistence & Subsequent Jubilee Non-Intrusiveness [Verified]
- **Tests**: `TST-REV-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SettingsDataStore.kt`, `MilestoneAutoNamingManager.kt`
- **Rationale**: To eliminate review spam and maintain professional user experience, celebration and review prompting MUST occur strictly once in the app lifetime.
- **Description**:
  1. `SettingsDataStore` SHALL maintain `KEY_HAS_SHOWN_FIRST_JUBILEE_PROMPT = booleanPreferencesKey("has_shown_first_jubilee_prompt")`, defaulting to `false`.
  2. When the first celebration dialog is displayed, the system SHALL persist `has_shown_first_jubilee_prompt = true`.
  3. For all subsequent milestone events (e.g., 250, 500, or when a second sport hits 100), the system SHALL apply milestone auto-naming (`REQ-REV-002`), but SHALL NEVER display the celebration or review dialog again.

### REQ-REV-005: Diagnostic Jubilee Dialog Debug Preview Trigger [Verified]
- **Tests**: `TST-REV-006`
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `SupporterDebugSection.kt`
- **Rationale**: On-device verification and sprint review testing of the celebration dialog must be accessible without manually completing 100 workouts.
- **Description**:
  1. In `SupporterDebugSection.kt`, gated strictly under `BuildConfig.DEBUG`, the UI SHALL provide a "Preview First-Jubilee Dialog" button.
  2. Tapping this button SHALL trigger display of `FirstJubileeCelebrationDialog` with mock milestone data without mutating `SettingsDataStore.has_shown_first_jubilee_prompt`.

### REQ-REV-006: Map Snapshot Share Pager Stability, Duplicate Header Elimination & Caller State Restoration [Verified]
- **Tests**: `TST-REV-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutDetailTabbedContent.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `WorkoutSummariesTabbedScreen.kt`
- **Rationale**: Triggering 'Karten- & Analyse-Snapshot' in `WorkoutShareBottomSheet` must execute seamlessly without freezing the HorizontalPager at 50%, rendering duplicate visible headers under the tab row, stranding the athlete on the wrong tab or screen after sharing, crashing the UI thread with multithreaded access violations during GraphicsLayer rasterization, or emitting false failure toasts due to ForgottenCoroutineScopeException when ChooserActivity opens.
- **Description**:
  1. *Pager Scroll Key Invariant & Programmatic Navigation*: `WorkoutDetailTabbedContent` SHALL NOT include `pagerState.currentPage` in the `LaunchedEffect` key list for programmatic snapshot tab switching (`pendingAutoShare`). The system SHALL use `pagerState.scrollToPage(mapTabIndex)` (instant transition without intermediate animation frames) so the pager coroutine is never cancelled mid-animation or frozen at the 50% midpoint (`Rule 80` / `docs/coding_standards.md` §1.11).
  2. *Origin Tab & Caller Screen Restoration*:
     a. In `WorkoutDetailTabbedContent`, initiating an automated snapshot share SHALL capture `originPageIndex = pagerState.currentPage`. Upon `onSnapshotComplete`, the pager SHALL automatically scroll back to `originPageIndex`.
     b. When opened with `initialAutoShareSnapshot = true` from workout list containers (`WorkoutSummariesTabbedScreen`, `WorkoutSummariesListFragment`, `WorkoutClustersScreen`), `onSnapshotComplete` SHALL be propagated via `TrackOnMapScreen` to automatically dismiss/pop the detail screen, returning the athlete to the origin list view.
  3. *MapDetailLayout Header Slot Offscreen Recording & Duplicate Prevention*: `MapDetailLayout` SHALL accept `showHeader: Boolean = true`. When `showHeader == false`, `MapDetailLayout` SHALL measure and record `header()` into `headerLayer` offscreen without rendering a second visible `WorkoutHeader` in the tab's upper layout column. `WorkoutDetailTabbedContent` SHALL pass `showHeader = false` to prevent duplicate visible header rendering below the tab row.
  4. *Preservation of Bitmap Output & Standalone Layout Invariants*: `headerLayer` in `MapDetailLayout` MUST continue producing a full-fidelity software bitmap for `combineWorkoutAndShare`. All standalone invocations of `MapDetailLayout` with `showHeader = true` MUST retain 100% visual layout parity.
  5. *UI-Thread GraphicsLayer Rasterization & Safe Share Dispatching Contract (REQ-REV-006.5 / ATT-6685, ATT-7316)*:
     a. In `MapDetailLayout`, invoking `headerLayer.toImageBitmap().asAndroidBitmap()`, `elevationLayer.toImageBitmap().asAndroidBitmap()`, and `analyticsLayer.toImageBitmap().asAndroidBitmap()` inside `onSnapshotReady` MUST execute directly on the Main UI thread (`Dispatchers.Main.immediate` / `Dispatchers.Main`) to prevent multithreaded access violations on Compose's `SnapshotStateObserver`.
     b. Downstream multi-bitmap composition, canvas assembly, and file persistence (`combineWorkoutAndShare`) SHALL remain offloaded to `Dispatchers.Default` / `Dispatchers.IO`.
     c. The `onSnapshotReady` coroutine block SHALL encapsulate layer rasterization and share dispatching inside a `try-catch-finally` block ensuring that `isSharing = false` and `onSnapshotComplete?.invoke()` are guaranteed to execute even if an unexpected exception occurs during capture or sharing, preventing permanently stuck sharing states.
     d. In `MapDetailLayout`, `executeSnapshotCaptureAndShare` SHALL wrap `shareAction` in `withContext(NonCancellable)` to prevent premature cancellation during system share sheet (`ChooserActivity`) presentation. Coroutine cancellation exceptions (`CancellationException`, including `ForgottenCoroutineScopeException` thrown when `rememberCoroutineScope` leaves composition) SHALL be caught and ignored, preventing erroneous display of failure toasts (`R.string.error_sharing_failed`) when sharing succeeds, while still executing `onFinally` to guarantee `isSharing = false` and `onSnapshotComplete?.invoke()` is invoked.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-REV-006` (*Map Snapshot Share Pager Stability, Duplicate Header Elimination & Caller State Restoration*, `ATT-6322`). Targets `MapDetailLayout.kt`.
2. *Historical Origin & Commit Trace*: Commit `5248ddab8` (`ATT-1890`) introduced `withContext(Dispatchers.Default)` around `toImageBitmap()`; commit `4fb53a57` (`ATT-6322`) introduced offscreen header measurement and recording when `showHeader = false`; commit `1047d39e` (`ATT-6685`) encapsulated execution in `try-catch-finally`.
3. *Root Reason for Existing Formulation*: Background dispatching was originally intended to prevent main-thread stutter during bitmap handling, but Compose's `GraphicsLayer` tree reads require state observation on the main Compose Owner's UI thread; worker thread execution pollutes `SnapshotStateObserver.previousThreadId` and triggers fatal crashes on the next VSync frame. Subsequently, raw `Throwable` catch in `ATT-6685` caught `ForgottenCoroutineScopeException` as an error instead of recognizing coroutine unmount cancellation.
4. *Preservation of Core Invariants*: Heavy bitmap stitching, scaling, and disk I/O in `combineWorkoutAndShare` remain 100% isolated on `Dispatchers.Default`; visual snapshot fidelity, offscreen header recording, genuine error toast reporting, and sharing sheet triggers remain completely preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `WorkoutDetailTabbedContent` active with `showHeader = false` or bottom sheet snapshot share active,
• *When* the user triggers *Karten- & Analyse-Snapshot* and the system share sheet (`ChooserActivity`) causes the composable or scope to leave composition,
• *Then* `headerLayer`, `elevationLayer`, and `analyticsLayer` rasterization executes on `Dispatchers.Main`, `shareAction` executes under `NonCancellable`, `CancellationException` / `ForgottenCoroutineScopeException` is ignored without showing an error toast, and `isSharing` is reset to false.

### REQ-REV-007: Workout Cluster Reassignment Centroid Integrity & Sport Frequency Synchronization [Verified]
- **Tests**: `TST-REV-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterEngine.kt`
- **Rationale**: When an athlete moves a workout between route clusters in `moveWorkoutToCluster`, sequential updates must not overwrite calculated cluster centroids with stale snapshots, and sport frequency updates must be calculated after SQLite database reassignments.
- **Description**:
  1. *Centroid Preservation*: In `WorkoutClusterEngine.moveWorkoutToCluster`, updated centroid coordinates (`startLat`, `startLng`, `endLat`, `endLng`, `maxDispLat`, `maxDispLng`, `refDistance`) SHALL be calculated using pre-move hit counts and persisted to `dbManager`. Subsequent mutations SHALL NEVER overwrite updated centroids with a stale pre-calculation snapshot.
  2. *Database Reassignment Sequence*: `assignClusterToWorkout(context, workoutId, newClusterId)` SHALL be invoked before evaluating cluster sport frequency, ensuring `WorkoutSummaries.CLUSTER_ID` is updated in SQLite and cluster hit counts are reconciled.
  3. *Post-Move Sport Frequency Recalculation*: `summariesManager.getMostFrequentSportIdForCluster` SHALL be evaluated after `assignClusterToWorkout` for both source and target clusters. Updated sport properties (`probableSportId`, `bSportType`) SHALL be applied to freshly queried cluster records from `dbManager.getClusterById`.
  4. *Preservation of Core Invariants*: Centroid formulas, `WorkoutSummaries.CLUSTER_ID` authority, and cluster locking remain intact.
- **Acceptance Criteria**:
  • *Given* a workout moved from `currentClusterId` to `newClusterId`,
  • *When* `moveWorkoutToCluster` completes,
  • *Then* both source and target clusters retain their recomputed weighted centroids without being overwritten, and `probableSportId` reflects the post-reassignment workout distribution.

### REQ-REV-008: Generic Zone Distribution Card Architecture & Composable Wrapper Deduplication [Verified]
- **Tests**: `TST-REV-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ZoneDistributionCard.kt`, `PowerZoneDistributionCard.kt`, `HeartRateZoneDistributionCard.kt`, `GradeZoneDistributionCard.kt`
- **Rationale**: The post-workout telemetry analysis screens feature three separate card components (`PowerZoneDistributionCard`, `HeartRateZoneDistributionCard`, `GradeZoneDistributionCard`) that share ~97% identical Compose layout, header styling, chart mode routing (`STACKED_BAR`, `COLUMNS`, `HISTOGRAM`), and segmented button controls (~600 lines total). Unifying these into a single parameterized `ZoneDistributionCard` eliminates ~440 lines of duplicate code while preserving public composable APIs, contract compatibility, and per-card state isolation.
- **Description**:
  1. *Generic Composable Architecture*: The system SHALL provide a unified, reusable `@Composable fun ZoneDistributionCard(...)` in `com.atrainingtracker.trainingtracker.ui.aftermath.zones` accepting:
     a. `distribution: ZoneDistributionData`
     b. `@DrawableRes iconRes: Int`
     c. `title: String`
     d. `unit: String`
     e. `modifier: Modifier = Modifier`
     f. `displayMode: ZoneCardDisplayMode? = null`
     g. `onDisplayModeChange: ((ZoneCardDisplayMode) -> Unit)? = null`
     h. `showModeSelector: Boolean = true`
     i. `defaultDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.COLUMNS`
  2. *Layout & Styling Invariants*:
     a. Card container SHALL maintain `ElevatedCard` with `RoundedCornerShape(12.dp)` and internal padding `12.dp`.
     b. Header Row SHALL display `iconRes` (size `18.dp`, tint `MaterialTheme.colorScheme.primary`), `title` (`titleSmall`, bold), flexible spacer, and formatted duration via `ZoneDistributionChartMath.formatZoneDuration(distribution.totalDurationSec)`.
     c. Chart Body SHALL switch on `effectiveDisplayMode`: `ZoneCardDisplayMode.STACKED_BAR` (`ZoneDistributionStackedBar` with `showLegend = false`), `ZoneCardDisplayMode.COLUMNS` / `ZoneCardDisplayMode.FIVE_ZONES` (`ZoneDistributionColumnChart`), and `ZoneCardDisplayMode.HISTOGRAM` (`TelemetryHistogramChart` with `unit = unit`).
     d. Mode Switcher SHALL render below the chart using `SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(28.dp))` with `buttonCount = if (hasHistogram) 3 else 2`, gated strictly on `showModeSelector && distribution.entries.isNotEmpty()`. Each `SegmentedButton` SHALL use `icon = {}`, `contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)`, and single-line `labelSmall` text with `TextOverflow.Ellipsis`.
  3. *Wrapper Deduplication & Public API Backward Compatibility*:
     a. `PowerZoneDistributionCard.kt`, `HeartRateZoneDistributionCard.kt`, and `GradeZoneDistributionCard.kt` SHALL remain public composable entry points delegating to `ZoneDistributionCard`.
     b. Each wrapper composable SHALL encapsulate its own independent state (delegating `displayMode` and `defaultDisplayMode = ZoneCardDisplayMode.COLUMNS` to `ZoneDistributionCard`) ensuring display modes are not cross-contaminated across multiple cards on the same screen.
     c. Wrapper names and parameter contracts MUST remain 100% backward-compatible with existing callers across `TrackOnMapScreen`, `WorkoutDetailTabbedContent`, and `WorkoutSummary`.
- **Acceptance Criteria**:
  • *Given* workout telemetry with heart rate, cycling power, or slope grade distribution data,
  • *When* rendered in `TrackOnMapScreen`, `WorkoutDetailTabbedContent`, or `WorkoutSummary`,
  • *Then* `HeartRateZoneDistributionCard`, `PowerZoneDistributionCard`, and `GradeZoneDistributionCard` render identical visual layouts delegating to `ZoneDistributionCard`, supporting independent 2-way/3-way display mode toggles and preserving `showModeSelector` gating.


### REQ-REV-009: 1st-Order Dynamical Power-HR System Identification Engine, 5th Physiological School & In-App Explanation Sheet [Verified]
- **Tests**: `TST-REV-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PowerHrDynamicsCalculator.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `LegacyImportEngine.kt`, `TrackerService.java`, `TuningPreferencesDataStore.kt`, `PhysiologyModelsSection.kt`, `PowerHrDynamicsInfoDialog.kt`, `AdvancedTuningAccordion.kt`, `TrackOnMapAftermathViewModel.kt`, `WorkoutSummariesViewModel.kt`
- **Rationale**: Static ratios ($\text{EF} = \text{NP}/\text{Avg HR}$ and $\text{Pw:Hr}$) fail on variable or hilly terrain by ignoring physiological cardiorespiratory response latency ($\tau \approx 25\text{--}45\text{ s}$) and 4th-power NP inflation. A 1st-order Output-Error (OE) dynamical model ($x_k(\tau) = e^{-\Delta t/\tau} x_{k-1}(\tau) + (1 - e^{-\Delta t/\tau}) P_k, \widehat{\text{HR}}_k = \text{HR}_0 + K x_k(\tau)$) extracts terrain-independent physiological parameters: steady-state reference $\text{HR@200W} = \text{HR}_0 + 200 \cdot K$, response lag $\tau$, aerobic gain $K$ (slope $1/K$), and cardiac drift $\Delta\text{HR@200W} = \text{HR@200W}_{\text{end}} - \text{HR@200W}_{\text{start}}$.
- **Description**:
  1. *Dynamical System Identification Engine*: `PowerHrDynamicsCalculator` SHALL identify 1st-order OE parameters for workouts with $\ge 20\text{ min}$ paired Power and HR streams:
     a. Fresh Calibration Window (active min 8–55 after warm-up): $\tau_{\text{start}}$, $\text{HR0}_{\text{start}}$, $K_{\text{start}}$, $\text{HR@200W}_{\text{start}}$, $R^2_{\text{start}}$, $\text{RMSE}_{\text{start}}$.
     b. End-of-Workout Window (final 45 min active): $\tau_{\text{end}}$, $\text{HR0}_{\text{end}}$, $K_{\text{end}}$, $\text{HR@200W}_{\text{end}}$, $R^2_{\text{end}}$, $\text{RMSE}_{\text{end}}$.
     c. Drift Deltas: $\Delta\text{HR@200W} = \text{HR@200W}_{\text{end}} - \text{HR@200W}_{\text{start}}$, $\Delta\tau = \tau_{\text{end}} - \tau_{\text{start}}$, $\Delta\text{HR}_0 = \text{HR0}_{\text{end}} - \text{HR0}_{\text{start}}$, and predicted fresh HR trajectory $\text{HR}_{\text{fresh}}(t)$.
     d. Physiological Plausibility & Coupling Gates: `PowerHrDynamicsCalculator` SHALL enforce active pedaling duration $\ge 15\text{ min}$ ($900\text{s}$ with $P > 0$), physiological parameter limits $K \in [0.01, 0.45]\,\text{bpm/W}$, $\text{HR}_0 \in [30, 125]\,\text{bpm}$, and minimum coupling $R^2_{\text{start}} \ge 0.25$ before returning a valid record.
     e. Filter State Warm-Up: `PowerHrDynamicsCalculator.fitWindow` SHALL pre-warm filter state $x_k(\tau)$ by propagating from $t = 0$ to $\text{startIndex} - 1$ instead of seeding $xBuffer[0] = P[\text{startIndex}]$, eliminating transient distortion from warm-up boundaries.
     f. Timestamp-Aware $\Delta t$ Support: Window boundaries and ODE simulation SHALL evaluate true timestamp intervals $\Delta t_i = (t_i - t_{i-1}).\text{coerceIn}(1\text{L}, 60\text{L})\text{.toDouble}()$ derived from `TIME_ACTIVE` / `TIME_TOTAL`.
  2. *Three-Way Parity (Live Recording, File Import, Lazy Backfill)*:
     a. Live Recording: `TrackerService` SHALL finalize and persist cardio-power dynamics on workout completion.
     b. File Import: `LegacyImportEngine` SHALL compute and persist cardio-power dynamics for TCX, GPX, and FIT files with paired Power and HR.
     c. Lazy Backfill & Bounded Background Migration: `WorkoutRepository.getOrComputeCardioPowerDynamics` SHALL execute an indexed projected query (`TIME_ACTIVE_s`, `TIME_TOTAL_s`, `TIME_s`, `POWER`, `HR`) ordered by `_id ASC`, maintain an in-memory `ineligibleCardioPowerWorkoutIds` set to prevent redundant scans of non-qualifying rides, update `WorkoutData` in memory reactively, and provide bounded background backfill (`backfillHistoricalCardioPowerDynamics(limit = 20)`) invoked in `WorkoutSummariesViewModel` when `enableCardioPowerDynamics == true`.
  3. *Database Persistence & Schema Evolution*:
     a. `WorkoutSummariesDatabaseManager.java` (DB v29) SHALL introduce table `cardio_power_dynamics` keyed on `workout_id INTEGER PRIMARY KEY REFERENCES WorkoutSummaries(_id) ON DELETE CASCADE`.
     b. `WorkoutRepository.kt` SHALL expose CRUD operations (`saveCardioPowerDynamics`, `getCardioPowerDynamics`).
  4. *5th Training School Toggle & Accordion Summary*:
     a. `TuningPreferencesDataStore.kt` SHALL expose `enableCardioPowerDynamics: Flow<Boolean>` (key `enable_cardio_power_dynamics`, default: `false` opt-in).
     b. `PhysiologyModelsSection.kt` SHALL render the 5th accordion switch with localized title, subtitle, and an Info button opening the explanation sheet.
     c. Collapsed Accordion Subtitle: `TuningSubtitleFormatter.formatPhysiologyModelsSubtitle` SHALL include `enableCardioPowerDynamics` and append localized `R.string.cardio_power_domain_label` when active.
  5. *In-App Explanation Dialog & 9-Locale Parity*:
     a. `PowerHrDynamicsInfoDialog.kt` (`AppModalBottomSheet`) SHALL explain the cardiorespiratory time lag $\tau$, $\text{HR@200W}$, cardiac drift $\Delta\text{HR@200W}$, aerobic slope $1/K$, and Fresh Model vs. Actual HR curve interpretation.
     b. All strings SHALL be partitioned into `res/values*/strings_cardio_power.xml` with 100% parity across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-REV-009` (`REQ-REV-009.1`, `REQ-REV-009.2`, `REQ-REV-009.4`), targeting `WorkoutRepository.kt`, `PowerHrDynamicsCalculator.kt`, `AdvancedTuningAccordion.kt`, `TrackOnMapAftermathViewModel.kt`, and `WorkoutSummariesViewModel.kt`.
  2. *Historical Origin & Commit Trace*: Introduced in `ATT-3904` (commit `1f70fb15`).
  3. *Root Reason for Existing Formulation*: `getOrComputeCardioPowerDynamics` lacked caller hooks in aftermath viewmodels, leaving pre-existing rides unbackfilled. The solver originally assumed 1-Hz uniform telemetry and seeded at `startIndex` without warm-up propagation.
  4. *Preservation of Core Invariants*: Bounded execution without UI thread blocking, mathematical ODE stability via $\Delta t \in [1\text{s}, 60\text{s}]$, Java caller compatibility via `@JvmOverloads`, and 100% 9-language translation parity are strictly preserved.
- **Acceptance Criteria**:
  • *Given* a workout with $\ge 20\text{ min}$ paired Power and HR telemetry,
  • *When* processed via live recording, TCX/GPX/FIT import, or repository lazy backfill,
  • *Then* the 1st-order OE dynamical parameters are identified and persisted in `cardio_power_dynamics`.
  • *Given* pre-existing historical rides with paired Power and HR,
  • *When* viewing workout details or when `enableCardioPowerDynamics` is enabled,
  • *Then* missing dynamics are lazily computed and persisted via projected query, populating summaries and trends without re-import.
  • *Given* Advanced Settings -> *Physiology & Training Models*,
  • *When* viewed,
  • *Then* the 5th Training School toggle `enableCardioPowerDynamics` is rendered with descriptive summary and Info button triggering `PowerHrDynamicsInfoDialog`, and collapsed summary subtitle includes localized Cardio-Power when enabled.
  • *Given* the 9 supported locales,
  • *When* running `TranslationParityTest`,
  • *Then* all cardio-power string tokens in `strings_cardio_power.xml` exist with 100% parity and valid formatting.

### REQ-REV-010: Cardio-Power Dynamics Details Row & Fresh Model HR Graph Overlay [Verified]
- **Tests**: `TST-REV-011`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutDataMapper.kt`, `WorkoutDetailsData.kt`, `WorkoutDetails.kt`, `CardioPowerDynamicsCard.kt`, `TelemetryMetricGraph.kt`, `WorkoutSummary.kt`, `WorkoutDetailTabbedContent.kt`, `PowerHrDynamicsCalculator.kt`, `TrackOnMapScreen.kt`
- **Rationale**: Having identified 1st-order dynamical Power-HR parameters in `ATT-3904`, athletes require visual presentation in workout details and interactive telemetry charts to evaluate submaximal aerobic economy, lag response, and cardiac drift fatigue.
- **Description**:
  1. *Hydration & Domain Mapping*: `WorkoutDataMapper.kt` SHALL hydrate `CardioPowerDynamicsRecord?` into `WorkoutData` and `WorkoutDetailsData` from database persistence.
  2. *Canonical Single-Line Grouped Row & Full Details Card*:
     a. In `WorkoutDetails.kt`, `CardioPowerDynamicsRow` SHALL adhere strictly to design guidelines §5.10 (`AltitudeRow` pattern) with left domain header column and single horizontal row of 3 `MetricItem`s.
     b. Multi-row stacking and `FlowRow` pill clouds are strictly prohibited.
     c. Rows SHALL be separated with `HorizontalDivider(thickness = 0.5.dp)` and `padding(vertical = 4.dp)`.
     d. In `WorkoutDetailTabbedContent.kt`, `CardioPowerDynamicsCard` SHALL render under `WorkoutDetailSectionType.DETAILS` whenever `enableCardioPowerDynamics == true` and `workoutData.cardioPowerDynamics != null`, independent of `showCardioPowerInWorkoutSummary`.
  3. *Fresh Model vs. Actual HR Graph Overlay*:
     a. `TelemetryMetricGraph.kt` SHALL expose a "Fresh HR Model" toggle chip.
     b. When enabled, Canvas overlay SHALL draw predicted fresh HR trajectory $\text{HR}_{\text{fresh}}(t)$ as a dashed cyan curve (`TTColor.Zone2`), shade the cardiac drift gap where $\text{HR}_{\text{actual}} > \text{HR}_{\text{fresh}}$, and tint the calibration window (min 8–55).
     c. `PowerHrDynamicsCalculator.kt` and `TelemetryMetricGraph.kt` SHALL simulate trajectory using step-wise timestamp deltas $\Delta t_i = (timeSec_i - timeSec_{i-1}).\text{coerceIn}(1\text{L}, 60\text{L})\text{.toDouble}()$ across decimated track points.
     d. When the overlay is active, the Y-axis `(dataMin, dataMax)` for `HEART_RATE` SHALL include non-null values of `freshHrTrajectory` to prevent canvas boundary clipping.
  4. *Progressive Disclosure Gating & Setting Isolation*:
     a. Visual elements SHALL render only when `enableCardioPowerDynamics` is enabled and `cardioPowerDynamics != null`. Workouts $< 20\text{ min}$ or lacking dynamics SHALL cleanly omit the row with zero visual artifact.
     b. The subordinate `showCardioPowerInWorkoutSummary` preference SHALL gate compact workout list cards (`WorkoutSummary.kt`) only, without suppressing display in full Workout Details (`WorkoutDetailTabbedContent.kt`).
  5. *Localization Parity*: All newly introduced UI strings SHALL reside in `res/values*/strings_cardio_power.xml` with 100% parity across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-REV-010` (`REQ-REV-010.2`, `REQ-REV-010.3`, `REQ-REV-010.4`), targeting `WorkoutDetailTabbedContent.kt`, `PowerHrDynamicsCalculator.kt`, and `TelemetryMetricGraph.kt`.
  2. *Historical Origin & Commit Trace*: Introduced in `ATT-3905` (commit `1b33fcba`).
  3. *Root Reason for Existing Formulation*: `CardioPowerDynamicsCard` was created but inadvertently uncalled in `WorkoutDetailTabbedContent.kt`, and `showCardioPowerInWorkoutSummary` was improperly passed into full details. Trajectory simulation used scalar `dt = 1.0` without considering decimation, and Y-axis limits evaluated measured HR only.
  4. *Preservation of Core Invariants*: §5.10 compact row compliance in `WorkoutDetails.kt`, summary gating on `WorkoutSummary.kt`, mathematical ODE stability via $\Delta t \in [1\text{s}, 60\text{s}]$ coercion, and 100% 9-language translation parity are strictly preserved.
- **Acceptance Criteria**:
  • *Given* a workout with valid `cardioPowerDynamics` and `enableCardioPowerDynamics == true`,
  • *When* viewing `WorkoutDetails`,
  • *Then* `CardioPowerDynamicsRow` renders a single horizontal row of 3 `MetricItem`s with domain icon conforming to §5.10.
  • *Given* `enableCardioPowerDynamics == true` and `workoutData.cardioPowerDynamics != null`,
  • *When* viewing full Workout Details (`WorkoutDetailTabbedContent.kt`),
  • *Then* `CardioPowerDynamicsCard` renders with `PowerHrDynamicsInfoDialog` info action, regardless of `showCardioPowerInWorkoutSummary`.
  • *Given* `TelemetryMetricGraph` with paired Power+HR telemetry and decimated track points ($\Delta t > 1\text{s}$),
  • *When* "Fresh HR Model" chip is toggled on,
  • *Then* $\text{HR}_{\text{fresh}}(t)$ renders as a dashed cyan overlay with true step time response and fits cleanly within Y-axis bounds without clipping.
  • *Given* `enableCardioPowerDynamics == false` or workout $< 20\text{ min}$,
  • *When* rendered,
  • *Then* the row and overlay are omitted with zero visual artifact, and `TranslationParityTest` passes across all 9 locales.

### REQ-REV-011: Cardio-Power Longitudinal Fitness Trends in Athlete Profile [Verified]
- **Tests**: `TST-REV-012`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `CardioPowerTrendsCard.kt`
- **Rationale**: While single-workout details display acute parameters, monitoring aerobic fitness adaptations across weeks and months requires longitudinal trend plotting of fresh model parameters ($\text{HR@200W}$, $\tau$, $1/K$) for qualified workouts without requiring maximal exhaustion tests.
- **Description**:
  1. *Database Trend Ingestion & Local Timezone Parsing*: `WorkoutSummariesDatabaseManager.java` SHALL provide a time-series query joining `cardio_power_dynamics` and `WorkoutSummaries` filtered by model quality $R^2 \ge 0.50$ and sorted ascending by workout start timestamp. Querying `w.timeStart` SHALL be parsed in Java via `SimpleDateFormat("yyyy-MM-dd HH:mm:ss")` in the device local timezone (`TimeZone.getDefault()`) to match `WorkoutDataMapper`.
  2. *Cardio-Power Trends Card in Athlete Profile & Hub Parity*:
     a. `AthleteProfileScreen.kt` SHALL render a dedicated `CardioPowerTrendsCard` in the Athlete Profile view (or dedicated Cardio-Power hub tab per ATT-6720) when `enableCardioPowerDynamics == true`.
     b. The card SHALL provide single-line non-wrapping metric selector pills for $\text{HR@200W}$, Time Constant $\tau$, and Slope $1/K$.
     c. The card SHALL provide time range selector pills (1M, 3M, 6M, 1Y, All) with localized label `athlete_profile_range_1m`.
     d. The card header SHALL provide an `(i)` info action opening `PowerHrDynamicsInfoDialog`.
  3. *Canvas Trend Rendering, Touch Scrubbing & Rule 48 Compliance*:
     a. Canvas SHALL plot individual workout scatter points and a 30-day moving average rolling trend curve. The 30-day rolling trend SHALL be computed over the entire chronological series prior to time-range filtering, preserving rolling average continuity at window boundaries without left-edge truncation bias.
     b. Canvas SHALL render explicit X-axis date labels (`"dd.MM."` / `"MMM yy"`) including intermediate date ticks across multi-month spans, and Y-axis scale markers (`"bpm"`, `"s"`, `"W/bpm"`).
     c. Y-axis scaling SHALL apply interquartile range (IQR) domain clamping for $N \ge 4$ to resist noisy outlier compression.
     d. The card SHALL support horizontal touch scrubbing using `ChartGestureDisambiguator` (discriminating horizontal scrubbing from vertical scrolling), rendering a vertical dashed cursor and interactive value/date tooltip.
     e. The card SHALL display semantic direction subtitles ($\text{HR@200W}$: *"Lower = Better Aerobic Economy"*; $\tau$: *"Lower = Faster HR Kinetics"*; $1/K$: *"Higher = More Watts per bpm"*).
  4. *Reactive Ingestion & Parallel Sprint Isolation*:
     a. `AthleteProfileViewModel.kt` SHALL reactively collect `workoutRepository.allWorkouts` to refresh `cardioTrendSamples` and `workoutLoadSamples` dynamically when workouts finish, import, backfill, or delete.
     b. UI changes SHALL be restricted strictly to `CardioPowerTrendsCard.kt` / `AthleteProfileViewModel.kt` with zero modification to `PeriodsScreen.kt`.
     c. All newly introduced UI strings SHALL reside in `res/values*/strings_cardio_power.xml` with 100% parity across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) with zero inline emojis.

### Requirement Archaeology & Chesterton's Fence Audit
* `Original Requirement ID & Target`: `REQ-REV-011` (*Cardio-Power Longitudinal Fitness Trends in Athlete Profile*), targeting `WorkoutSummariesDatabaseManager.java`, `AthleteProfileViewModel.kt`, and `CardioPowerTrendsCard.kt`.
* `Historical Origin & Commit Trace`: Added in `ATT-3906` (commit `178589a7`, Sprint 2026-46.1).
* `Root Reason for Existing Formulation`: Preliminary implementation in ATT-3906 prioritized core 1st-order visualization with 3M/6M/1Y/All ranges and static initial loading. Slicing before rolling average was an implementation oversight, and `strftime('%s')` was adopted as a quick epoch conversion without accounting for local timezone offsets.
* `Preservation of Core Invariants`: Model fit threshold ($R^2 \ge 0.50$), Tukey IQR domain clamping, 30-day moving window width, metric selector behavior, and 9-locale translation parity are fully preserved while eliminating boundary truncation and UTC drift.

- **Acceptance Criteria**:
  • *Given* workouts with valid cardio-power dynamics ($R^2 \ge 0.50$) and `enableCardioPowerDynamics == true`,
  • *When* navigating to Athlete Profile,
  • *Then* `CardioPowerTrendsCard` renders scatter points, 30-day trend curve, Rule 48 explicit axis markers, and metric direction subtitle.
  • *Given* `CardioPowerTrendsCard`,
  • *When* selecting metric pills ($\text{HR@200W}$, $\tau$, $1/K$) or time range pills (1M, 3M, 6M, 1Y, All),
  • *Then* the chart updates scale, points, and direction notes reactively without crashing or recomposition leaks.
  • *Given* switching between 1M, 3M, 6M, 1Y, and All time ranges,
  • *When* inspecting points at window boundaries,
  • *Then* 30-day rolling average values remain identical because rolling trends are computed prior to range slicing.
  • *Given* newly recorded, imported, or deleted workouts,
  • *When* `workoutRepository.allWorkouts` emits updates,
  • *Then* `CardioPowerTrendsCard` refreshes trend points and rolling curves reactively without requiring app restart.
  • *Given* `CardioPowerTrendsCard`,
  • *When* performing horizontal drag gestures,
  • *Then* `ChartGestureDisambiguator` tracks horizontal touch scrubbing, showing a vertical cursor line and date/value tooltip while allowing parent vertical scrolling.
  • *Given* zero qualifying rides or `enableCardioPowerDynamics == false`,
  • *When* viewing Athlete Profile,
  • *Then* an empty state message or clean card omission is rendered without UI distortion, and `TranslationParityTest` passes across 9 locales.

### REQ-REV-012: Real-Time Live HR Drift Metric & Tracking Cockpit Integration [Verified]
- **Tests**: `TST-REV-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SensorType.java`, `CyclingPowerMetricsDevice.java`, `ActivityType.java`, `SignedIntegerFormatter.java`, `TrackingViewModel.kt`, `SensorFieldState.kt`, `EditSensorFieldViewModel.kt`, `res/values*/strings_cardio_power.xml`
- **Rationale**: During live endurance cycling, cardiac drift ($\text{HR}_{\text{actual}}(t) - \text{HR}_{\text{fresh\_model}}(t)$) provides immediate, power-normalized feedback on autonomic decoupling, thermal stress, and dehydration. Static ratios fail on variable terrain due to cardiorespiratory response latency ($\tau \approx 25\text{--}45\text{ s}$). The system SHALL compute real-time lag-compensated cardiac drift at 1 Hz in `CyclingPowerMetricsDevice.java`, publish `SensorType.LIVE_HR_DRIFT`, and integrate it into the customizable tracking cockpit with semantic color-coding.
- **Description**:
  1. *Sensor Definition & Sport Scoping (`SensorType.java`, `ActivityType.java`)*:
     a. `LIVE_HR_DRIFT` SHALL be defined under `SensorCategory.HEART_RATE_AND_ENERGY` with `fullNameId = R.string.live_hr_drift`, `shortNameId = R.string.live_hr_drift_short`, `unitId = R.string.units_heart_rate`, `SensorValueType.INTEGER`, `filteringPossible = true`, and formatted via `SignedIntegerFormatter`.
     b. `getIconResId()` SHALL return `R.drawable.ic_heart_rate`.
     c. `LIVE_HR_DRIFT` SHALL be scoped strictly to power-capable `ActivityType`s (`BIKE_POWER`) in `ActivityType.getSensorTypeArray()`, preventing clutter in non-power running, walking, or generic sports.
  2. *Real-Time Lag-Compensated Computation & Session Caching (`CyclingPowerMetricsDevice.java`)*:
     a. `LIVE_HR_DRIFT` computation SHALL be gated by `enableCardioPowerDynamics == true` and simultaneous active presence of both `SensorType.POWER` and `SensorType.HR`. If power or heart rate is absent or unlinked, `mLiveHrDriftSensor` SHALL publish `null` (Rule 52).
     b. Baseline Model Seeding & Session Caching: In `resetSession()`, initial baseline parameters $(\tau, \text{HR}_0, K)$ SHALL be resolved from the athlete's 30-day rolling average of qualified rides ($R^2 \ge 0.50$, fallback default: $\tau = 40.0\text{ s}$, $\text{HR}_0 = 90.0\text{ bpm}$, $K = 0.20\text{ bpm/W}$) and cached together with `enableCardioPowerDynamics`. Zero SQLite queries or blocking DataStore reads SHALL execute on the 1-Hz `calculateMetrics()` loop.
     c. Discrete State Propagation & Residual: At 1 Hz during active tracking ($P(t) \ge 0\text{ W}$, $\text{HR}(t) > 0$), propagate discrete state $x_k = \alpha x_{k-1} + (1-\alpha) P_k$ where $\alpha = \exp(-1.0/\tau)$, calculate model prediction $\widehat{\text{HR}}_k = \text{HR}_0 + K x_k$, and compute instantaneous residual $\text{drift}_k = \text{HR}_k - \widehat{\text{HR}}_k$.
     d. In-Ride Fresh Model Calibration: During active tracking between minutes 8 and 25 (post warm-up), buffer active 1-Hz paired $(P_k, \text{HR}_k)$ readings. When $\ge 600\text{ s}$ of qualifying active samples are accumulated, fit the in-ride Output-Error model via `PowerHrDynamicsCalculator.fitWindow()`. If the fit achieves $R^2 \ge 0.50$, update the live session baseline $(\tau, \text{HR}_0, K)$ to today's fresh physiology.
     e. Growing Warm-Up Window (Rule 40): The published drift value SHALL be smoothed over a 30-sample rolling FIFO window, computing the average over available samples ($1 \le k < 30$) during warm-up to prevent initial blank `"--"` delays.
     f. Pause Handling & Lifecycle Parity (Rule 51): Session reset (`resetSession()`) and constructor SHALL reset state accumulators. Long pauses (> 30s) flush the residual smoothing window.
  3. *Tracking Cockpit Grid Integration*:
     a. `SensorType.LIVE_HR_DRIFT` SHALL be selectable in any grid cell across tracking cockpit views (`SensorFieldState.kt`, `EditSensorFieldViewModel.kt`).
     b. In `TrackingViewModel.kt`, drift values SHALL be color-coded for intuitive feedback: $\le +5.0\text{ bpm}$ (neutral/green `TTColor.Zone2`), $+5.0 < \text{drift} \le +10.0\text{ bpm}$ (moderate decoupling `TTColor.Zone3`), $> +10.0\text{ bpm}$ (elevated fatigue `TTColor.Zone4`), with negative drift indicated gracefully.
  4. *Localization Parity*:
     a. String tokens `live_hr_drift` and `live_hr_drift_short` SHALL be maintained in `res/values*/strings_cardio_power.xml` with 100% parity across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) with zero inline emojis.

### Requirement Archaeology & Chesterton's Fence Audit
* `Original Requirement ID & Target`: `REQ-REV-012` (*Real-Time Live HR Drift Metric & Tracking Cockpit Integration*), targeting `CyclingPowerMetricsDevice.java`, `ActivityType.java`, and `TrackingViewModel.kt`.
* `Historical Origin & Commit Trace`: Added in `ATT-3907` (commit `11197f2b`, Sprint 2026-46.1).
* `Root Reason for Existing Formulation`: Initial prototype queried providers synchronously on every tick for quick verification, appended the sensor to all activity types, and used preliminary $+3/+8\text{ bpm}$ zone cutoffs before field validation.
* `Preservation of Core Invariants`: 1st-order discrete lag compensation ($x_k = \alpha x_{k-1} + (1-\alpha)P_k$, $\widehat{\text{HR}}_k = \text{HR}_0 + K x_k$), 30s rolling smoothing, and null safety on absent sensors are fully preserved while eliminating 1-Hz thread I/O blocking.

- **Acceptance Criteria**:
  • *Given* active Power and HR sensor streams and `enableCardioPowerDynamics == true`,
  • *When* cycling power fluctuates during tracking,
  • *Then* `CyclingPowerMetricsDevice` propagates 1st-order state $x_k$ and publishes `LIVE_HR_DRIFT` at 1 Hz with zero SQLite queries on the 1-Hz loop.
  • *Given* a workout reaching minute 25 with sufficient dynamic power coupling,
  • *When* `PowerHrDynamicsCalculator.fitWindow()` returns $R^2 \ge 0.50$,
  • *Then* the live session baseline adapts to today's fresh parameters.
  • *Given* non-power workouts or disconnected HR straps,
  • *When* tracking is active,
  • *Then* `LIVE_HR_DRIFT` emits `null` (`"--"`) with zero phantom database records or crashes.
  • *Given* a custom tracking grid cell configured with `LIVE_HR_DRIFT`,
  • *When* live drift crosses $+5\text{ bpm}$ and $+10\text{ bpm}$ thresholds,
  • *Then* the cockpit cell renders appropriate semantic accent colors reactively.
  • *Given* `ActivityType.getSensorTypeArray()`,
  • *When* inspected for `RUN_SPEED_AND_CADENCE` or `GENERIC_HR`,
  • *Then* `LIVE_HR_DRIFT` is absent, appearing only for `BIKE_POWER`.

### REQ-REV-013: EditWorkout Equal-Width Workout Classification Tiles, Grouped Cloud Sync Card & Concise Indoor Localization [Verified]
- **Tests**: `TST-REV-014`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Implementation**: `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`, `res/values*/strings.xml`
- **Rationale**: The previous `2 + 1` bare checkbox row layout in `EditWorkoutScreen.kt` wasted vertical space, lacked full-tile touch surfaces, lacked semantic separation between workout classification metadata and third-party cloud sync toggles, and rendered a generic favorite heart icon for Health Connect instead of official brand assets. Replacing the tag checkboxes with a single row of 3 equal-width icon-assisted toggle tiles (`Commute`, `Indoor`, `Race`), grouping cloud sync toggles (`Strava`, `Health Connect`) into a distinct container card with full-row clickable surfaces, and standardizing concise `"Indoor"` localization across all 9 locales establishes ergonomic, thumb-friendly, and brand-consistent workout editing.
- **Description**:
  1. *Equal-Width Classification Toggle Tiles (`Variant B`)*:
     a. `EditWorkoutScreen.kt` SHALL render `Commute`, `Indoor`, and `Race` tags within a single `Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp))` positioned beneath the Sport and Equipment selectors.
     b. Each tag SHALL be styled as an equal-width tile (`Modifier.weight(1f)`), with `RoundedCornerShape(8.dp)` and minimum touch height of `42.dp`.
     c. Each tile SHALL provide full-surface touch toggling with `Modifier.toggleable(value = isChecked, role = Role.Checkbox, onValueChange = ...)` for accessibility and testability.
     d. Commute tile SHALL display `R.string.commute` with a leading bike/commute icon (`Icons.Default.Commute` or `DirectionsBike`).
     e. Indoor tile SHALL display concise `R.string.indoor_short` with a leading home/gym icon (`Icons.Default.Home` or `FitnessCenter`).
     f. Race tile SHALL display `R.string.race` with a leading trophy icon (`Icons.Filled.EmojiEvents`). When active, it SHALL render with `tertiaryContainer` background / `tertiary` border accent matching the trophy badge styling in `WorkoutHeader.kt`.
     g. `EditWorkoutViewModel` SHALL enforce mutual exclusivity between `Commute` and `Indoor` (selecting `Commute` unselects `Indoor`, and selecting `Indoor` unselects `Commute`), while allowing `Race` to combine freely with either.
  2. *Grouped Cloud Sync Card*:
     a. When Strava upload (`TrainingApplication.uploadToCommunity(FileFormat.STRAVA)`) and/or Health Connect sync (`isHealthConnectAvailable`) is enabled, `EditWorkoutScreen.kt` SHALL render these controls grouped inside a dedicated outlined `Surface` / `Card` with `RoundedCornerShape(10.dp)`.
     b. Each sync row inside the card SHALL provide full-row clickable tap targets using `Modifier.toggleable(...)`.
     c. The Strava sync row SHALL render the official brand icon `R.drawable.logo_square_strava` with `Color.Unspecified` tint. If `stravaMappingAvailable == false`, the row SHALL be disabled with `0.38f` alpha.
     d. The Health Connect sync row SHALL render the official brand icon `R.drawable.ic_health_connect` with `Color.Unspecified` tint (never generic `Icons.Default.Favorite`).
     e. Each sync row SHALL display a compact trailing selection indicator (`Checkbox` or `Switch`).
  3. *9-Language Localization Parity*:
     a. The concise string token `indoor_short` SHALL be defined across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) with zero inline emojis.
  4. *Chesterton's Fence Archaeology*:
     - `Original Requirement ID & Target`: Refines `REQ-UI-239` (*Unconditional Edit Workout Form Presentation*) and supersedes `REQ-UI-497.3` (*Strava Checkbox Row Alignment*), targeting `EditWorkoutScreen.kt` and `EditWorkoutViewModel.kt`.
     - `Historical Origin & Commit Trace`: `REQ-UI-239` in `ATT-2029` (Sprint 2026-40.12); `REQ-UI-497.3` in commit `5d17fba6` (`ATT-5838`, Sprint 2026-44.1).
     - `Root Reason for Existing Formulation`: Loose checkboxes were used as minimal prototypes for initial metadata fields; `REQ-UI-497.3` aligned Strava with these tag checkboxes before cloud sync was encapsulated in a dedicated card.
     - `Preservation of Core Invariants`: WorkoutData data integrity, Commute/Trainer/Race persistence, Strava disabled state when mapping is absent, and Health Connect manual sync dispatch are 100% preserved.

- **Acceptance Criteria**:
  • *Given* `EditWorkoutScreen` is opened for any workout session,
  • *When* inspecting the classification controls below Equipment,
  • *Then* `Commute`, `Indoor`, and `Race` render on a single row as 3 equal-width tiles with leading icons and min height 42 dp.
  • *Given* the Commute tile is checked,
  • *When* the user taps the Indoor tile,
  • *Then* Indoor becomes selected, Commute is automatically deselected, and Race selection is unaffected.
  • *Given* `EditWorkoutScreen` with Strava or Health Connect available,
  • *When* inspecting the cloud sync controls,
  • *Then* they render inside an outlined card with `logo_square_strava` and `ic_health_connect` drawables and full-row toggle targets.
  • *Given* `TranslationParityTest` executed against all 9 locales,
  • *When* evaluating string key `indoor_short`,
  • *Then* it resolves in all 9 language directories without missing keys or unescaped characters.

### REQ-REV-014: EditWorkout Per-Workout Health Connect Sync Honor & Deduplication [Verified]
- **Tests**: `TST-REV-015`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutData.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`, `WorkoutRepository.kt`, `ExportManager.java`
- **Rationale**: In `EditWorkoutScreen.kt`, the user can toggle the "Zu Health Connect synchronisieren" checkbox. However, `ExportManager.exportWorkout()` historically evaluated only the global setting `TrainingApplication.syncToHealthConnect()` while `EditWorkoutScreen` simultaneously triggered an independent `HealthConnectManager.syncWorkoutAsync()` call on save. This caused duplicate concurrent sync requests on save and prevented users from opting out of Health Connect sync for individual workouts. Propagating the per-workout choice into `WorkoutData`, binding it in `EditWorkoutViewModel`, delegating single-trigger execution exclusively to `ExportManager`, and honoring user opt-out establishes a single source of truth and prevents race conditions.
- **Description**:
  1. *Per-Workout State in WorkoutData & ViewModel*:
     a. `WorkoutData` SHALL include a property `val syncToHealthConnect: Boolean? = null`.
     b. `EditWorkoutViewModel` SHALL expose `updateSyncToHealthConnect(isChecked: Boolean)` to update `workoutData.value.syncToHealthConnect`.
     c. Upon initial load, `EditWorkoutViewModel` SHALL initialize `syncToHealthConnect` on `WorkoutData` with the user's global preference `TrainingApplication.syncToHealthConnect()`.
  2. *EditWorkoutScreen UI & onSave Handler*:
     a. `EditWorkoutScreen.kt` SHALL bind the Health Connect sync checkbox to `workoutData?.syncToHealthConnect ?: TrainingApplication.syncToHealthConnect()`.
     b. Toggling the Health Connect row SHALL invoke `viewModel.updateSyncToHealthConnect(it)`.
     c. `EditWorkoutDialog.onSave` SHALL NOT invoke `HealthConnectManager.syncWorkoutAsync()` directly, delegating all export and sync execution exclusively to `viewModel.saveChanges()`.
  3. *ExportManager Pipeline Single Trigger & Opt-Out Honor*:
     a. When `ExportManager.exportWorkout(WorkoutData workoutData)` executes, it SHALL evaluate `workoutData.getSyncToHealthConnect()`.
     b. If `workoutData.getSyncToHealthConnect()` is `false`, Health Connect synchronization SHALL NOT be triggered, regardless of global `TrainingApplication.syncToHealthConnect()`.
     c. If `workoutData.getSyncToHealthConnect()` is `true`, Health Connect synchronization SHALL be triggered exactly once via `HealthConnectManager.syncWorkoutAsync(mContext, workoutData, true)`.
     d. If `workoutData.getSyncToHealthConnect()` is `null`, `ExportManager` SHALL preserve default legacy behavior by evaluating `TrainingApplication.syncToHealthConnect()`.
  4. *Chesterton's Fence Archaeology*:
     - `Original Requirement ID & Target`: Refines `REQ-REV-013.2` (*Grouped Cloud Sync Card in EditWorkoutScreen*) and `REQ-SET-103` (*Health Connect Settings UI, Manual Re-Sync & Write Idempotency*), targeting `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`, `WorkoutRepository.kt`, and `ExportManager.java`.
     - `Historical Origin & Commit Trace`: `REQ-REV-013` in `ATT-7517` (commit `6989ff14`); `REQ-SET-103` in `ATT-3052` (Sprint 2026-44.5).
     - `Root Reason for Existing Formulation`: In `ATT-7517`, the UI checkbox was moved into the unified card container, but the underlying manual sync dispatch in `EditWorkoutScreen.onSave` was left intact alongside `ExportManager.exportWorkout()`, leading to duplicate concurrent triggers and ignored per-workout opt-outs.
     - `Preservation of Core Invariants`: Background export for automated tracking, crop export, lap editing, Strava upload exclusion, and global preference defaults are 100% preserved.

- **Acceptance Criteria**:
  • *Given* global Health Connect sync is enabled (`TrainingApplication.syncToHealthConnect() == true`),
  • *When* the user unchecks `Zu Health Connect synchronisieren` in `EditWorkoutDialog` and taps Save,
  • *Then* `ExportManager.exportWorkout` does NOT trigger Health Connect synchronization.
  • *Given* `Zu Health Connect synchronisieren` is checked in `EditWorkoutDialog`,
  • *When* the user edits workout metadata and taps Save,
  • *Then* `HealthConnectManager.syncWorkoutAsync` is invoked exactly once with the updated `WorkoutData`.
  • *Given* a workout export triggered from background crop or lap editing where `workoutData.syncToHealthConnect` is `null`,
  • *When* `ExportManager.exportWorkout` executes,
  • *Then* it synchronizes to Health Connect if and only if `TrainingApplication.syncToHealthConnect()` is true.

### REQ-REV-015: On-Demand Non-Interactive Offscreen Snapshot Header & Frame-Synchronized `GraphicsLayer` Capture in `MapDetailLayout` [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-016`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayout.kt` (`<= 1,500` LoC)
- **Rationale**: In `MapDetailLayout`, the `showHeader == false` branch currently always composes `header()` (`snapshotHeader` `WorkoutHeader`) inside the `.zIndex(1f)` upper `Column` using `layout(0, 0) { placeable.place(0, 0) }` and `drawWithContent { headerLayer.record { ... } }` without `drawContent()`, leaving invisible clickable nodes and TalkBack semantics overlapping `Sichtbare Diagramme` and the `Tempo` multi-source layers icon in tabbed `Übersicht` (`ATT-9168`, Parent Epic `ATT-68`, refining `REQ-REV-006.3`–`.4` and `REQ-PER-029`).
- **Description**:
  1. *On-Demand Composition & Hit-Test / Semantics Isolation (`REQ-REV-015.1`)*:
     - When `showHeader == false` and `!isSharing && !externalSnapshotTrigger`, `MapDetailLayout` **SHALL NOT** compose or place `header()` (`snapshotHeader`), guaranteeing zero invisible pointer-event interception on `Sichtbare Diagramme`, `Tempo` multi-source layers icon, or any top-viewport control, and zero duplicate `WorkoutHeader` accessibility/TalkBack nodes during normal browsing.
     - When `showHeader == false` and `(isSharing || externalSnapshotTrigger)` is `true`, `MapDetailLayout` **SHALL** compose `header()` strictly outside the `.zIndex(1f)` upper `Column` inside a `.zIndex(-1f)` off-viewport container (`layout(0, 0) { placeable.place(0, -placeable.height - 10_000) }`) wrapped with `.clearAndSetSemantics {}` and an inner full-width wrapper after `.layout(...)` carrying `.pointerInput(Unit)` (`PointerEventPass.Initial` consume loop) so it remains non-interactive (even over transparent foreground regions) and invisible to accessibility while still recording `headerLayer`.
  2. *Frame-Synchronized `GraphicsLayer` Recording (`REQ-REV-015.2`)*:
     - When sharing is triggered (`isSharing` or `externalSnapshotTrigger`) with `showHeader == false`, `MapDetailLayout` **SHALL** synchronize snapshot capture with the Compose draw pass (`isHeaderLayerRecorded` / `withFrameNanos {}` before setting `shouldTakeSnapshot = true` on `ATrainingTrackerMap` and/or before `headerLayer.toImageBitmap()`) so `headerLayer.size.width > 0 && headerLayer.size.height > 0` and the exported Share Snapshot bitmap always renders the full `WorkoutHeader`.
     - Standalone `MapDetailLayout(showHeader = true)` layout, `REQ-REV-006.5` UI-thread rasterization + `NonCancellable` share dispatching, and `MapDetailLayout.kt <= 1,500` LoC (`1,062` baseline) **MUST** remain preserved (`Localization Parity: N/A - no new or modified UI strings`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-REV-015`, refining `REQ-REV-006` (`REQ-REV-006.3`–`.4`, `docs/requirements/req_aftermath_reviews.md:85-115`) and `REQ-PER-029` (`docs/requirements/req_aftermath_periods.md:867-896`); targets `MapDetailLayout.kt`.
2. *Historical Origin & Commit Trace*: `4fb53a57` (`ATT-6322`: introduced `showHeader = false` offscreen `headerLayer` recording), `d4e6cd52` (`ATT-6685`: UI-thread `GraphicsLayer` rasterization), `3652c31c` (`ATT-8080`: `Sichtbare Diagramme` & multi-source chart overlays).
3. *Root Reason for Existing Formulation*: `ATT-6322` eliminated duplicate visible headers below the tab bar while keeping `headerLayer` permanently recorded for Share Snapshot, inadvertently placing invisible `header()` bounds at `(0, 0)` inside `.zIndex(1f)` over top-viewport controls.
4. *Preservation of Core Invariants*: `showHeader = false` still suppresses duplicate visible headers; Share Snapshot (`headerLayer.toImageBitmap().asAndroidBitmap()` on UI thread + `combineWorkoutAndShare`) still produces the full `WorkoutHeader` bitmap; standalone `showHeader = true` visual parity and `MapDetailLayout.kt <= 1,500` LoC remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MapDetailLayout(showHeader = false)` idle (`!isSharing && !externalSnapshotTrigger`) with `Sichtbare Diagramme` and `Tempo` layers controls at the top of the viewport,
• *When* rendered and tapped,
• *Then* `snapshotHeader` is NOT composed, zero duplicate `WorkoutHeader` semantics nodes exist, and both `Sichtbare Diagramme` and `Tempo` layers clicks trigger reliably.
• *Given* Share Snapshot triggered (`isSharing` or `externalSnapshotTrigger`) with `showHeader = false`,
• *When* `headerLayer` records and `executeSnapshotCaptureAndShare()` captures bitmaps,
• *Then* `snapshotHeader` renders inside a `.zIndex(-1f)` / off-viewport `.clearAndSetSemantics {}` wrapper after Compose draws (`headerLayer.size > 0`), producing a non-null `header` bitmap without blocking foreground touches or polluting TalkBack.

**Invariants**: Zero duplicate visible headers when `showHeader = false`; non-null full-fidelity `headerLayer` bitmap on Share Snapshot; `showHeader = true` standalone parity; `MapDetailLayout.kt <= 1,500` LoC; `0` `src/main` reads in tests; `Localization Parity: N/A - no new or modified UI strings`.

### REQ-REV-016: Isolated Floating Map Controls Gesture Handling & Hoisted `TrackLayersMenuButton` in `MapDetailLayout` / `TrackOnMapScreen` [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-017`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayout.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/TrackOnMapScreen.kt`
- **Rationale**: In `MapDetailLayout.kt` (`mapBox`), `onInteractiveCanvasTouch(true)` currently wraps the outer `Box` enclosing both `ATrainingTrackerMap` and `FLOATING CONTROLS` (`overlay()` + `topEndActions`), coupling taps on the round map **Layers** button inside `WorkoutDetailTabbedContent` to mid-gesture `HorizontalPager(userScrollEnabled)` flips, while `TrackOnMapScreen.kt` duplicates the inline `showTrackMenu` / `DropdownMenu` block without `testTag`s (`ATT-9067`, Parent Epic `ATT-68`).
- **Description**:
  1. *Floating Map Controls Gesture & Z-Order Isolation (`REQ-REV-016.1`)*:
     - In `MapDetailLayout.kt` (`mapBox`), the `onInteractiveCanvasTouch(true)` `pointerInput(Unit)` detector **SHALL** wrap **strictly** `ATrainingTrackerMap` and **SHALL NOT** enclose the sibling `FLOATING CONTROLS` `Box` (`overlay()` and `topEndActions`).
     - The `FLOATING CONTROLS` `Box` **SHALL** apply `.zIndex(1f)` above `GoogleMap` `AndroidView` and emit `onInteractiveCanvasTouch(false)` on `PointerEventPass.Initial` (when `onInteractiveCanvasTouch != null`) so tapping the round Layers button or floating Share button never toggles `isTouchingInteractiveCanvas` / `HorizontalPager(userScrollEnabled)` mid-gesture.
  2. *Hoisted `TrackLayersMenuButton` & Testability (`REQ-REV-016.2`)*:
     - `TrackOnMapScreen.kt` **SHALL** extract and deduplicate the duplicated `mapTopEndActions` / `topEndActions` Layers `Surface` + `DropdownMenu` block into a single reusable `TrackLayersMenuButton` composable with explicit `testTag`s (`track_layers_button`, `track_layers_menu`, `track_layers_item_<TrackType.name>`), hoisting `showTrackMenu` cleanly and preserving `controlsTopOffsetDp` (`REQ-UI-491`), `44.dp` `CircleShape` overlay styling (`REQ-UI-500.5`), `TrackType.entries` (`BEST`, `GPS`, `FUSED`, `ATT_FUSED`), and `enabledTrackTypes` persistence (`REQ-MAP-013`).
     - `MapDetailLayout.kt <= 1,500` LoC and `TrackOnMapScreen.kt <= 1,500` LoC **MUST** remain preserved (`Localization Parity: N/A - no new or modified UI strings`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-REV-016`, complementing `REQ-UI-491`, `REQ-UI-500.5`, `REQ-MAP-013`, and `REQ-REV-015`; targets `MapDetailLayout.kt` and `TrackOnMapScreen.kt`.
2. *Historical Origin & Commit Trace*: `b185d9b1` (`ATT-6214` / `REQ-UI-500`), `3652c31c` (`ATT-8080`), `ba5e86e4` (`ATT-9168` / `REQ-REV-015`).
3. *Root Reason for Existing Formulation*: `mapBox` attached `onInteractiveCanvasTouch(true)` to the outer container to lock `HorizontalPager` swipes during map panning (`REQ-UI-408.4`), inadvertently covering `FLOATING CONTROLS` (`topEndActions`), while `TrackOnMapScreen.kt` duplicated inline `showTrackMenu` lambdas without `testTag`s.
4. *Preservation of Core Invariants*: Map-canvas panning on `ATrainingTrackerMap` still triggers `onInteractiveCanvasTouch(true)` outside the `32.dp` edge gutter; `controlsTopOffsetDp` (`REQ-UI-491`), `showFloatingShareButton = workoutData == null` & `44.dp` `CircleShape` (`REQ-UI-500.5`), `REQ-MAP-013` persistence, and `REQ-REV-015` offscreen `snapshotHeader` isolation remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `WorkoutDetailTabbedContent` hosting `MapDetailLayout(showMap = true)` with `onInteractiveCanvasTouch` wired and `TrackLayersMenuButton` in `topEndActions`,
• *When* the user taps `track_layers_button` at `Alignment.TopEnd` (including inner coordinates `< width - 32.dp`),
• *Then* `onInteractiveCanvasTouch(true)` is NOT emitted, `HorizontalPager(userScrollEnabled)` remains stable, and `FLOATING CONTROLS` (`.zIndex(1f)`) receives the click above `ATrainingTrackerMap` / `GoogleMap`.
• *Given* `TrackOnMapScreen` (tabbed and non-tabbed fallback) with `showTechnicalTracks = true`,
• *When* `track_layers_button` is tapped,
• *Then* `track_layers_menu` opens displaying `TrackType.entries` (`BEST`, `GPS`, `FUSED`, `ATT_FUSED`) and tapping an available `track_layers_item_<TYPE>` invokes `onToggleTrackType(type)`.

**Invariants**: Map-pan gesture isolation on `ATrainingTrackerMap` (`REQ-UI-408.4`); `REQ-UI-491` `controlsTopOffsetDp`; `REQ-UI-500.5` `44.dp` `CircleShape` & `showFloatingShareButton = workoutData == null`; `REQ-MAP-013` persistence; `REQ-REV-015` offscreen `snapshotHeader` isolation; `MapDetailLayout.kt <= 1,500` LoC; `TrackOnMapScreen.kt <= 1,500` LoC; `0` `src/main` reads in tests; `Localization Parity: N/A - no new or modified UI strings`.

### REQ-REV-017: `WorkoutCluster` Centroid/Altitude/Bounds Encapsulation & Move/Delete Extrema Completeness (`ATT-6047`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-018`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterDatabaseManager.kt` (`WorkoutCluster`), `WorkoutClusterEngine.kt`
- **Rationale**: `WorkoutClusterEngine.kt` duplicates running-mean centroid and altitude-extrema arithmetic across 5 callers plus two ~65-line `createNewClusterFromWorkout` overloads and duplicated hit-count decrement blocks. Consequently, `moveWorkoutToCluster` omits altitude extrema and spatial bounds, and `onWorkoutDeleted` omits altitude extrema reversal (`ATT-6047`, building on `ATT-6159` / `REQ-REV-007` and `REQ-SET-065`).
- **Description**:
  1. *Domain Encapsulation on `WorkoutCluster` (`REQ-REV-017.1`)*:
     - `WorkoutCluster` (`WorkoutClusterDatabaseManager.kt`) SHALL expose `withAddedWorkout(...)` (updating running-mean `start`, `end`, `maxDisp`, `refDistance`, nullable `minAlt`/`maxAlt` LatLngs, and `minOf`/`maxOf` bounds) and `withRemovedWorkout(...)` (reversing centroids, `refDistance`, and nullable `minAlt`/`maxAlt` LatLngs with `hitCount <= 1` guard), preserving caller `hitCount` semantics (`withAddedWorkout` preserves `hitCount`; `withRemovedWorkout` supports `decrementHitCount: Boolean = false`).
     - `learnFromWorkout`, `onWorkoutFinished`, `migrateHistory`, `moveWorkoutToCluster`, and `onWorkoutDeleted` SHALL delegate centroid/altitude arithmetic to these methods.
  2. *Move & Delete Completeness (`REQ-REV-017.2`)*:
     - `moveWorkoutToCluster` SHALL fetch `ALTITUDE` `MIN`/`MAX` extrema and workout bounds, apply `withRemovedWorkout` (source) and `withAddedWorkout` (target) before `assignClusterToWorkout`, then run `recalculateClusterAnchors(context, refreshedOld)` on the source cluster to shrink bounds and refresh sport distribution, and update `refreshedNew` sport frequency.
     - `onWorkoutDeleted` SHALL pass nullable in-memory `w.minAltitudeLatLng` / `w.maxAltitudeLatLng` to `withRemovedWorkout(..., decrementHitCount = true)` before `recalculateClusterAnchors` when `isAnchor` (preserving `hitCount <= 1 -> hitCount = 0`).
  3. *Deduplication & Architectural Invariants (`REQ-REV-017.3`)*:
     - Both `createNewClusterFromWorkout` overloads and the `assignClusterToWorkout`/`unassignClusterFromWorkout` hit-count decrement blocks SHALL delegate to shared private helpers.
     - `WorkoutClusterEngine.kt` MUST stay `<= 1,635` LoC (updating `ArchitectureConformanceContractTest` baseline if `<= 1,500` LoC), retain `0` `.ui.*` imports (`REQ-PRO-130.2`), and add `0` UI strings.

**Acceptance Criteria (Given-When-Then)**:
• *Given* source and target `WorkoutCluster`s with valid `minAltLat/Lng`, `maxAltLat/Lng`, and bounds, *When* `moveWorkoutToCluster` moves a workout, *Then* target altitude extrema & bounds expand via `withAddedWorkout`, source altitude extrema update via `withRemovedWorkout`, and `recalculateClusterAnchors` recomputes source bounds after `assignClusterToWorkout`.
• *Given* a deleted workout whose DB rows are already removed (`WorkoutRepository.kt:4689->4698`), *When* `onWorkoutDeleted` executes with in-memory `w.minAltitudeLatLng`/`w.maxAltitudeLatLng` (or `null`), *Then* `minAltLat/Lng` & `maxAltLat/Lng` reverse cleanly and `recalculateClusterAnchors` runs if `isAnchor` (`hitCount <= 1 -> 0`).
• *Given* `learnFromWorkout`, `onWorkoutFinished`, `migrateHistory`, and both `createNewClusterFromWorkout` overloads, *When* executed, *Then* all delegate to `WorkoutCluster.withAddedWorkout`/`withRemovedWorkout` or the shared creation/reconciliation helper with `0` `.ui.*` imports and conforming monolith LoC baseline.

**Invariants**: `clusterLock` synchronization; `ATT-6159` post-move `assignClusterToWorkout` ordering; `0` `.ui.*` imports in `WorkoutClusterEngine.kt`; `ArchitectureConformanceContractTest` LoC ratchet parity; `Localization Parity: N/A - no new or modified UI strings`.

### REQ-REV-018: Two-Tier Workout Classification UI (Routine vs Special), Prominent Epic Header Badge & Epic Workout Filter (`ATT-9022`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-019`
- **System Requirement(s)**: Derived (SW-only) — Post-workout classification UI, header visibility, and list filtering.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `Color.kt`, `EditWorkoutScreen.kt`, `WorkoutHeaderData.kt`, `WorkoutData.kt`, `WorkoutHeader.kt`, `WorkoutFilterCriteria.kt`, `WorkoutFilterBottomSheet.kt`, `ActiveFilterChipsRow.kt`, `strings_workout_details.xml`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Grouping everyday routine tags (`Commute`, `Indoor`) identically with memorable efforts (`Race`, `Epic`) obscured workout hierarchy and left the persisted `epic` flag (`REQ-DAT-050` / `ATT-9021`) inaccessible in Edit Workout, Workout Headers, and Workout List filtering (`ATT-9022`).
- **Description**:
  1. *Two-Tier Classification UI in `EditWorkoutScreen` (`REQ-REV-018.1`)*: `EditWorkoutScreen` SHALL organize workout classification tags into two distinct visual tiers: (a) **Routine Context** (`Commute` with `Icons.Default.Commute` and `Indoor` with `Icons.Default.Home` / `R.string.indoor_short`) styled in calm low-emphasis tones while preserving mutual exclusion (`updateIsCommute` / `updateIsTrainer`), and (b) **Special Distinction** (`Race` with `Icons.Filled.EmojiEvents` in `tertiaryContainer`/`tertiary` and `Epic` with `Icons.Filled.AutoAwesome` in centralized warm gold/amber `TTColor.resolveEpicBadgeColors`) styled with elevated accent emphasis and independently toggleable (including simultaneously via `updateIsRace` / `updateIsEpic`).
  2. *Prominent `Epic` Badge in `WorkoutHeader` (`REQ-REV-018.2`)*: `WorkoutHeaderData` SHALL carry `var epic: Boolean = false` mapped from `WorkoutData.epic`. When `data.epic == true`, `WorkoutHeader` SHALL render a prominent high-visibility `Epic` badge (`Icons.Filled.AutoAwesome` + `R.string.epic_badge` + `TTColor.resolveEpicBadgeColors`) alongside any `Race` badge in both workout list summaries and workout detail headers (Portrait `FlowRow` & Landscape), while `Commute` and `Indoor` remain subtle muted secondary text.
  3. *`Epic` Workout List Filtering & Persistence (`REQ-REV-018.3`)*: `WorkoutFilterCriteria` SHALL include `val isEpic: Boolean? = null` participating in `activeFilterCount`, `matches(workout)`, `toJson()`, and `fromJson()` with backward-compatible omission when `null`. `WorkoutFilterBottomSheet` SHALL expose an `Epic` `FilterChip` under Workout Attributes (`R.string.filter_epic_only`), and `ActiveFilterChipsRow` SHALL render a removable active `Epic` chip clearing `isEpic = null` on tap.
  4. *Centralized Theme Tokens & 9-Language Localization Parity (`REQ-REV-018.4`)*: All `Epic` Light/Dark/AMOLED colors SHALL reside in `Color.kt` (`TTColor`), and all 5 new strings (`epic`, `epic_badge`, `filter_epic_only`, `workout_classification_routine_header`, `workout_classification_special_header`) SHALL maintain 100% parity across all 9 locales in `values*/strings_workout_details.xml`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the user opens `EditWorkoutScreen` for any workout, *When* viewing and toggling classification tags, *Then* `Commute` and `Indoor` appear grouped as calm routine tags (mutually exclusive) while `Race` and `Epic` appear elevated as special distinction tags toggleable independently (including both active).
  • *Given* a workout has `epic = true` (alone or alongside `race = true`), *When* rendered in `WorkoutHeader` (list or detail), *Then* a distinct prominent `Epic` badge appears alongside any `Race` badge while `Commute`/`Indoor` stay subtle secondary text.
  • *Given* the user selects the `Epic` filter chip in `WorkoutFilterBottomSheet` and applies it, *When* viewing the workouts list and persisting/restoring filter criteria JSON, *Then* only `epic == true` workouts match, an active removable `Epic` chip appears in `ActiveFilterChipsRow`, and JSON round-trip preserves `isEpic`.
- **Invariants**: Preserves `EditWorkoutClassificationLayoutContractTest` (`weight(1f)`, `defaultMinSize(minHeight = 42.dp)`, `Role.Checkbox`, `Commute`/`Home`/`EmojiEvents`, `indoor_short`, `tertiaryContainer`/`tertiary`), `Commute`/`Indoor` mutual exclusion, `WorkoutHeaderRaceBadgeVisualContractTest`, `WorkoutFilterCriteriaRaceTest`, `ThemeColorCentralizationAuditTest`, and `TranslationParityTest`.

### REQ-REV-019: Dedicated Showcase Views for Race and Epic Workouts (`ATT-9023`, refined `ATT-9843`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-020`
- **System Requirement(s)**: Derived (SW-only) — Dedicated post-workout showcase views and milestone navigation.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `ids.xml`, `ic_races_epics.xml`, `NavRoutes.kt`, `AppNavigationDrawer.kt`, `ATrainingTrackerApp.kt`, `Color.kt`, `WorkoutPhotoManager.kt`, `WorkoutRepository.kt`, `MilestoneModels.kt`, `RacesAndEpicsViewModel.kt`, `MilestoneShowcaseComponents.kt`, `RacesAndEpicsScreen.kt`, `strings_workout_details.xml`, `docs/architecture.md`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Daily chronological workout logs mix routine commutes and indoor trainer sessions with standout achievements. Athletes need a dedicated celebratory **Races & Epics** destination in `AppNavigationDrawer` separating `Race` and `Epic` milestones from everyday training clutter, directly celebrating official race results, podium finishes, and attached workout photos on showcase cards while providing an extensible **Races** tab hook for Race History Evaluation (`ATT-9027`).
- **Description**:
  1. *Navigation Drawer Destination & Dual-Tab Filtering (`REQ-REV-019.1`, refined `ATT-9774`)*: `AppNavigationDrawer` SHALL expose a `R.id.drawer_races_epics` (*Races & Epics*) entry under `drawer__training` (monochrome `ic_races_epics`, `tintIcon = true`, placed directly below `drawer_athlete_profile` as the 5th item after `Start`, `Workouts`, `Periods`, and `Fitness & Physiology`) mapped bidirectionally to `NavRoutes.RACES_EPICS` in `ATrainingTrackerApp`. `RacesAndEpicsScreen` SHALL present two tabs — **Races** (`race == true`) and **Epic Workouts** (`epic == true`) — ordered newest-first, showing dual-tagged workouts in both tabs while strictly excluding routine commutes and indoor-only workouts.
  2. *Extensible `Races` Tab & Tab-State Preservation (`REQ-REV-019.2`)*: `RacesAndEpicsViewModel` (public 1-arg `(Application)` constructor, strictly backed by `WorkoutRepository` with zero direct SQLite calls) SHALL expose `selectedTab`, `racesSubView` (`RacesSubView`), and reactive `uiState`. `RacesTabContent` SHALL expose `racesHeaderExtensionSlot` and `racesSubViewContent` so `ATT-9027` (*Race History Evaluation*) plugs into the **Races** tab cleanly without refactoring navigation, and pressing Back from Workout Details SHALL restore the previously active tab.
  3. *Hall-of-Fame Summary, Differentiated Showcase Cards & Drill-Down (`REQ-REV-019.3`)*: Each tab SHALL render a `MilestoneHallOfFameCard` summarizing total count, cumulative distance, cumulative ascent, and cumulative active time, followed by celebratory `MilestoneWorkoutCard`s with `WorkoutPathPreviewMap` route previews, headline stats differentiated for **Races** (competition Royal Blue `tertiaryContainer`/`tertiary` accent + time/distance/pace-or-speed/NP) vs. **Epic Workouts** (adventure Gold/Amber `TTColor.epicBadgeColors()` accent + distance/ascent/time), and prominent workout notes/story callouts. Tapping any card or map preview SHALL open the full `TrackOnMapScreen` Workout Detail view.
  4. *Graceful Empty States, Theme Parity & 9-Language Localization (`REQ-REV-019.4`, extended `ATT-9843`)*: When zero Races or zero Epic workouts exist, each tab SHALL display a localized `MilestoneEmptyState` (`EmptyStatePlaceholder`) explaining how to tag workouts in Edit Workout. All colors SHALL use Material 3 / `TTColor` tokens (`0` inline `Color(0x...)`), `HorizontalPager` SHALL retain `beyondViewportPageCount = 0`, scrollable lists SHALL apply bottom `navigationBars` insets (`Rule 41`), and all milestone strings SHALL maintain 100% 9-locale parity with zero inline emojis (`ATT-5400`).
  5. *Official Race Result Strip, Podium Badges & Hall-of-Fame Highlights (`REQ-REV-019.5`, `ATT-9843`)*: `RacesTabContent` SHALL map `raceResults` by `workoutId` and pass `raceResult: RaceResult?` into `MilestoneWorkoutCard`. Whenever a Race workout links to a `RaceResult` with displayable attributes, `MilestoneWorkoutCard` SHALL render a compact **Official Result Strip** displaying official distance category (or formatted official distance via `LocalMetricFormatter`), official chip time (`RaceResultFormatting.formatOfficialTime`), overall placement & top percentile pill (e.g., `#14 / 1,240 · Top 1.1%`), age-group placement pill (e.g., `#2 M40`) with celebratory `#1–#3` podium accent styling (`TTColor.podiumBadgeColors` across Light, Dark, and AMOLED themes), and optional bib badge; when absent, the strip SHALL be omitted cleanly with zero empty placeholders. `MilestoneHallOfFameCard` on the **Races** tab SHALL display official Podiums and Top-10% summary indicators whenever qualifying official placements exist, omitting them cleanly otherwise.
  6. *Off-Main-Thread Batched Workout Photo Strip on Showcase Cards (`REQ-REV-019.6`, `ATT-9843`)*: `RacesAndEpicsViewModel` SHALL load attached workout photos (`Map<Long, List<WorkoutPhotoEntry>>`) for displayed Race/Epic workouts strictly on `Dispatchers.IO` via a single batched, bounded query (`WorkoutRepository.getWorkoutPhotosForWorkouts` -> `WorkoutPhotoManager.getPhotosForWorkouts`; zero Main-thread I/O and zero N+1 queries). `MilestoneWorkoutCard` SHALL render a compact edge-rounded `LazyRow` thumbnail strip (`80.dp` thumbnails decoded asynchronously via `PhotoTrackOverlayComposer.decodeSampledBitmap`) between headline metrics and the story callout whenever `>= 1` photos exist (tapping opens Workout Detail), omitting the strip completely when `0` photos exist.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* workouts tagged as `Race`, `Epic`, both (`Race + Epic`), and routine `Commute`/`Indoor`, *When* selecting **Races & Epics** under Training in `AppNavigationDrawer`, *Then* the **Races** tab shows strictly `race == true` workouts, the **Epic Workouts** tab shows strictly `epic == true` workouts (dual-tagged workouts appear in both), and routine workouts are excluded.
  • *Given* a Race workout linked to a `RaceResult` (e.g. `HALF_MARATHON`, `5_112_000 ms`, `#14 / 1,240`, AG `#2 M40`, bib `#1482`), *When* viewing the **Races** List tab, *Then* `MilestoneWorkoutCard` renders the Official Result Strip with official distance, chip time, overall rank/percentile, highlighted podium badge, and bib badge, while a Race workout without a `RaceResult` omits the strip cleanly and Races `MilestoneHallOfFameCard` surfaces official Podiums / Top-10% highlights when present.
  • *Given* an Epic or Race workout with attached photos in `WorkoutPhotoManager`, *When* viewing its showcase card, *Then* a compact edge-rounded `LazyRow` thumbnail strip renders between metrics and notes (tapping opens Workout Detail), while workouts with `0` photos omit the strip completely.
  • *Given* either tab has workouts, *When* browsing cards and tapping a card, *Then* Hall-of-Fame aggregate totals, route preview map, differentiated headline telemetry, and prominent notes render cleanly in Light, Dark, and AMOLED themes (and `de` stress locale with zero mid-word wrapping), tapping opens `TrackOnMapScreen`, and pressing Back restores the active tab.
  • *Given* zero workouts are flagged as `Race` (or `Epic`), *When* opening that tab, *Then* a clear localized empty state explains how to tag workouts in Edit Workout.
- **Invariants**: Preserves `AthleteProfileContractAndLocalizationTest`, `AppNavigationDrawerTest`, `NavigationDrawerAndDialogContractTest`, `AndroidViewModelReflectionContractTest`, `ThemeColorCentralizationAuditTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest` (zero UI DB callers, all files `< 1,500` LoC), and `beyondViewportPageCount = 0`.

### REQ-REV-020: Race History Evaluation View with Official Time, Pace, and Placement Trends (`ATT-9027`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-021`
- **System Requirement(s)**: Derived (SW-only) — Post-workout race history evaluation view and multi-season trend visualization.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MilestoneModels.kt`, `RacesAndEpicsViewModel.kt`, `RacesAndEpicsScreen.kt`, `RaceHistoryEvaluator.kt`, `RaceHistoryCharts.kt`, `RaceHistoryEvaluationView.kt`, `values*/strings_race_history.xml`, `docs/architecture.md`
- **Localization Parity**: All 9 locales (`values*/strings_race_history.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Storing individual official race results (`ATT-9025`, `REQ-DAT-051`) only unlocks half their value without multi-season analytics. Mounting a **History & Trends** view directly inside the **Races** tab of **Races & Epics** (`ATT-9023`) lets athletes track official finish time PRs, pace/speed progression across custom distances, and overall/age-group competitiveness trends over years while keeping the Navigation Drawer clean.
- **Description**:
  1. *Races Tab Sub-View Switcher, Career Summary & Grouping (`REQ-REV-020.1`, refined by `ATT-10031`)*: `RacesAndEpicsScreen` (`RacesTabContent`) SHALL mount a Material 3 `SingleChoiceSegmentedButtonRow` (`RacesSubViewSwitcher`: **List** | **History & Trends**) inside `racesHeaderExtensionSlot` (preserving custom slot overrides for tests) backed by `RacesAndEpicsViewModel` loading `WorkoutRepository.getAllRaceResults()` on `Dispatchers.IO` (filtering out linked workouts whose `race` flag is `false` while supporting standalone `workoutId == null` historical records). Pure-JVM `RaceHistoryEvaluator` SHALL group active races by Sport Type (canonical `Run`, `Bike`, `Other` far-right ordering) and Official Distance Category (`5K`, `10K`, `Half Marathon`, `Marathon`, cycling `40K_TT`/`100K`/`150K`/`200K`, `Custom` — with sport-aware distance inference, sport-aware empty fallback `BIKE -> CAT_100K` / `RUN -> CAT_10K` / `OTHER -> CAT_CUSTOM`, and full backward compatibility for legacy stored category tokens), compute unit-aware official pace/speed (`MyUnits.METRIC` / `MyUnits.IMPERIAL`), PR flags, overall/age-group podium counts, and populate a **Career Race Summary** card (total races, overall & age-group podiums, and PRs per standard running & cycling distance, mirrored in `SportingJourneyInsightQueries`).
  2. *Official Time vs. Custom Pace/Speed Progression Chart (`REQ-REV-020.2`, refined by `ATT-10031`)*: `RacePerformanceTrendChartCard` SHALL plot chronological official finish time with Gold PR callout highlight (`TTColor.Gold`) for standard distance presets (`5K`, `10K`, `Half Marathon`, `Marathon`, `40 km TT`, `100 km`, `150 km`, `200 km`), and SHALL plot chronological **official pace/speed** (never raw total finish time) for `Custom` distances alongside an optional custom-distance filter row (`All` + distinct custom lengths) whenever `>= 2` custom lengths exist. The chart SHALL enforce athletic faster-is-higher Y orientation, IQR outlier-resilient Y-axis clamping (`N >= 4`), explicit X/Y axis labels (`Design Guidelines §2.6`), and clear empty/single-race states.
  3. *Overall & Age-Group Placement / Percentile Progression & Drill-Down (`REQ-REV-020.3`)*: `RacePlacementTrendChartCard` SHALL plot both **Overall** and **Age Group** placement progression over time with a `SingleChoiceSegmentedButtonRow` toggle between **Top %** (`place / totalFinishers * 100`, gracefully omitting races missing valid denominators and displaying an omitted-count note) and **Rank #**, enforcing better-is-higher Y orientation and per-series outlier-resilient bounds. Tapping a race entry or selected chart detail card with a linked `workoutId` SHALL open `TrackOnMapScreen` Workout Detail and restore the active `History & Trends` sub-view on Back.
  4. *AMOLED Theme Parity, Architecture Hygiene & 9-Language Localization (`REQ-REV-020.4`)*: All visuals SHALL use centralized Material 3 / `TTColor` / `TelemetryGraphColor` tokens (`0` inline `Color(0x...)` outside `Color.kt`), maintain zero new compiler warnings, keep every file `< 1,500` LoC with zero direct UI SQLite access, preserve `RacesAndEpicsViewModel(Application)` reflection compatibility, and maintain 100% 9-locale parity across `values*/strings_race_history.xml` with zero inline Unicode emojis (`ATT-5400`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* an athlete has logged multiple `10K` races with official times across multiple seasons, *When* opening **Races & Epics -> Races -> History & Trends** and selecting `Run` and `10K`, *Then* the Official Time Progression chart plots official finish times chronologically and highlights the fastest entry as Personal Best (`PR`).
  • *Given* an athlete has logged `Custom` distance races of varying lengths (e.g., `15 km` and `30 km`), *When* selecting `Custom`, *Then* the progression chart plots **official pace/speed** (not raw total time) and renders an optional distance filter narrowing the view to a specific custom distance.
  • *Given* races include overall and/or age-group placements (with some missing finisher denominators), *When* toggling **Top %** vs. **Rank #** and tapping a linked race entry, *Then* both raw rank and Top-% trends plot cleanly (gracefully omitting missing denominators in Top-% mode), and tapping opens full Workout Detail.
- **Invariants**: Preserves `RacesAndEpicsModelsTest`, `RacesAndEpicsUiTest` (including custom `racesHeaderExtensionSlot` override), `AndroidViewModelReflectionContractTest`, `ThemeColorCentralizationAuditTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, and `beyondViewportPageCount = 0`.

### REQ-REV-021: User-Customizable Drag-and-Drop Ordering of Telemetry Charts with Persistence (`ATT-9715`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-022`
- **System Requirement(s)**: Derived (SW-only) — User-customizable drag-and-drop ordering of post-workout telemetry charts.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `TelemetryChartOrder.kt`, `TelemetryChartsConfigSheet.kt`, `MyPreferenceManager.kt`, `TelemetryChartStack.kt`, `MapDetailLayout.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: While `ATT-9355` establishes an intuitive canonical default chart order (`SPEED_PACE -> SLOPE -> CADENCE -> POWER -> HEART_RATE -> W_PRIME_BAL -> HRV_DFA_A1 -> HRV_RMSSD`), different athletes prioritize different physiological metrics during post-workout analysis. Upgrading the `"Visible Charts"` / `"Sichtbare Diagramme"` control to a Material 3 drag-and-drop configuration bottom sheet lets athletes both toggle chart visibility and reorder charts persistently without cluttering Settings.
- **Description**:
  1. *Drag-and-Drop Configuration Bottom Sheet (`REQ-REV-021.1`)*: Tapping `"Visible Charts"` / `"Sichtbare Diagramme"` (`testTag = "charts_visibility_button"`) in `TelemetryChartStack` SHALL open an `AppModalBottomSheet` (`TelemetryChartsConfigSheet`, fully expanded by default) listing each `TelemetryChartKind` available for the current workout in its active custom order. Each row SHALL display an isolated `44.dp` drag handle (`ReorderDragHandle` reusing `WorkoutDetailTabsConfigComponents.kt`, `testTag = "charts_order_drag_handle_${kind.name}"`), a visibility `Checkbox`, and the localized chart label (preserving `testTag = "charts_visibility_menu_item_${kind.name}"` on the clickable checkbox+label sub-row). The header button SHALL tint in `MaterialTheme.colorScheme.primary` whenever any chart is hidden OR a non-default chart order is active.
  2. *Immediate Reordering, Subset-Safe Permutation & DataStore Persistence (`REQ-REV-021.2`)*: Dragging any row vertically via its drag handle SHALL reorder the chart stack immediately in real time and persist the full normalized `TelemetryChartKind` permutation to `MyPreferenceManager` DataStore (`TELEMETRY_CHARTS_ORDER` as comma-separated `TelemetryChartKind.name` tokens). Reordering within a workout that only exposes a subset of charts (`moveTelemetryChartInOrder`) SHALL preserve the relative order of absent metrics. Deserialization (`decodeTelemetryChartOrder` / `normalizeTelemetryChartOrder`) SHALL remain upgrade/downgrade safe by ignoring unknown/duplicate tokens and automatically appending any newly introduced `TelemetryChartKind` values in canonical default order. Because `BackupManager` and `MigrationEngine` archive and restore `filesDir/datastore/`, custom chart order is automatically included in `.attbackup` backups.
  3. *Reset to Default & Consistent Application Across Workout Detail Surfaces (`REQ-REV-021.3`)*: `TelemetryChartsConfigSheet` SHALL provide a full-width **Reset to Default** (`OutlinedButton` with `Icons.Default.RestartAlt`, `testTag = "charts_order_reset_button"`) that immediately restores the canonical default order (`SPEED_PACE -> SLOPE -> CADENCE -> POWER -> HEART_RATE -> W_PRIME_BAL -> HRV_DFA_A1 -> HRV_RMSSD`) and clears `TELEMETRY_CHARTS_ORDER`. `TrackOnMapScreen` SHALL collect `MyPreferenceManager.telemetryChartOrderFlow` and thread `chartOrder`, `onChartOrderChange`, and `onResetChartOrder` through `WorkoutDetailTabbedContent` and `MapDetailLayout` so custom order applies consistently across *Karte & Diagramme* (`MODE_B_SPLIT_MAP`), customized *Übersicht* tabs embedding `CHARTS` (`MODE_A_CARD_SCROLL`), and standalone `TrackOnMapScreen`.
  4. *Theme Parity, Modular Architecture & 9-Language Localization (`REQ-REV-021.4`)*: All colors SHALL use `MaterialTheme.colorScheme` tokens (`0` hardcoded colors), `availableTelemetryChartKinds` canonical ordering (`ATT-9355`) SHALL remain unchanged, `MapDetailLayout.kt` SHALL remain below `1,500` LoC, and all new strings (`charts_order_config_subtitle`, `charts_order_reset_defaults`) SHALL maintain 100% 9-locale parity in `values*/strings_workout_details.xml` with zero inline Unicode emojis (`ATT-5400`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a workout with multiple telemetry metrics (e.g., Pace, Slope, Cadence, Power, Heart Rate), *When* tapping `"Visible Charts"` in Workout Details, *Then* `TelemetryChartsConfigSheet` opens showing each available chart with a drag handle, visibility checkbox, and **Reset to Default Order** button.
  • *Given* `TelemetryChartsConfigSheet` is open, *When* dragging `Heart Rate` to the top, dismissing the sheet, and cold-restarting the app, *Then* `Heart Rate` renders first in `TelemetryChartStack` across *Map & Graphs*, customized *Overview* tabs with `CHARTS`, and `TrackOnMapScreen`, and the `"Visible Charts"` button tints in `primary`.
  • *Given* a custom chart order is active, *When* tapping **Reset to Default Order**, *Then* charts immediately revert to the canonical default order (`SPEED_PACE -> SLOPE -> CADENCE -> POWER -> HEART_RATE -> W_PRIME_BAL -> HRV_DFA_A1 -> HRV_RMSSD`) and persist across restart.
- **Invariants**: Preserves `availableTelemetryChartKinds` (`ATT-9355`), `TelemetryChartStackVisibilityTest`, `WorkoutDetailSectionOrderUiTest`, `MapDetailLayoutOffscreenHeaderUiTest`, `TranslationParityTest`, and `ArchitectureConformanceContractTest` (`MapDetailLayout.kt < 1,500` LoC).

### REQ-REV-023: Workout Details Per-Workout Mean-Maximal Power (MMP) Curve Card (`ATT-9722`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-023`
- **System Requirement(s)**: Derived (SW-only) — Post-workout Mean-Maximal Power (MMP) curve card and PR benchmark comparison.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutMmpBenchmarkQueries.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`, `WorkoutDetailTabConfig.kt`, `WorkoutDetailTabsConfigSheet.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummariesTabbedScreen.kt`, `PeriodMapScreen.kt`, `RacesAndEpicsScreen.kt`, `WorkoutClustersScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: With `ATT-9720` persisting and backfilling `POWER_PEAK_5S / 1M / 5M / 20M` extrema, surfacing a per-workout *Mean-Maximal Power (MMP)* curve card in its own dedicated, configurable Workout Details tab (`ATT-9765` PO follow-up to `ATT-9722`) keeps the Overview tab uncluttered while giving cyclists immediate post-ride PR feedback against both their All-Time and 42-Day form benchmarks.
- **Description**:
  1. *Session Peaks, On-the-Fly Fallback & Self-Excluding Benchmark Queries (`REQ-REV-023.1`)*: `WorkoutMmpBenchmarkQueries` (invoked via `WorkoutRepository.getWorkoutMmpSnapshot(workoutId)` with zero upward `.ui.*` imports and zero edits to `WorkoutSummariesDatabaseManager.java`) SHALL load the current workout's persisted `POWER_PEAK_5S / 1M / 5M / 20M` (`MAX`, `0 < value <= 2500 W`) rows, falling back read-only to `PowerPhysiologyCalculator.computeMmpPeakPowers(...)` over `WorkoutSamples.db` if not yet persisted. Historical **All-Time PR** and **42-Day PR** (`[workoutStart - 42d, workoutStart]`, falling back to `now - 42d` if start timestamp is absent) queries SHALL strictly exclude `currentWorkoutId` (`workoutId != ?`) and enforce `extremumType = 'MAX' AND value > 0 AND value <= 2500` so authentic breakthroughs are computed without self-comparison.
  2. *Dedicated Configurable Power Curve Tab, Log-Scale Curve, Gold PR Badges, 4-Column Table & Segmented Toggle (`REQ-REV-023.2`, refined `ATT-9765`)*: `WorkoutMmpCurveCard` SHALL be mounted under its own dedicated `WorkoutDetailSectionType.POWER_CURVE` (`toWorkoutSectionTypeOrNull() == null`, leaving `WorkoutSectionType` at 14 entries and Workout Summary list cards unaffected) — NOT embedded inline inside `WorkoutDetailSectionType.DETAILS` — and placed in its own dedicated default tab `tab_power_curve` (`WorkoutDetailTabPreset.POWER_CURVE`, `R.string.workout_detail_tab_power_curve`) directly after `tab_zones` in `WorkoutDetailTabConfig.DEFAULT_TABS` (6 canonical default tabs, `v5|` wire schema). `WorkoutDetailTabConfig.deserializeTabs` SHALL cleanly migrate legacy `v1|`..`v4|` payloads lacking `POWER_CURVE` by inserting `tab_power_curve` (after `tab_zones`, or before `tab_laps_segments`, or appended at the end for custom layouts without either preset) without dropping existing user tabs or re-injecting previously removed sections, while `v5|` persists deliberate user removal/relocation in *Configure Detail Tabs* (`WorkoutDetailTabsConfigSheet`). Within `WorkoutMmpCurveCard`, the chart SHALL plot `5s / 1m / 5m / 20m` peaks (solid `primary` stroke + vertical gradient fill) against the dashed reference curve on a `5s..20m` logarithmic X-axis (`0.0..1.0`) with explicit X/Y axis ticks (`Design Guidelines §2.6`), a Material 3 `SingleChoiceSegmentedButtonRow` (`icon = {}`) switching between **All-Time PR** and **42-Day PR**, WCAG-high-contrast Gold PR badges (`5m PR +12 W` for `NEW_PR`, `20m PR` without `+0 W` for `TIED_PR`, none for `FIRST_BASELINE` or `BELOW_PR`), and a compact 4-column table (`5s`, `1m`, `5m`, `20m` Watts, optional `W/kg`, `% of active reference PR`).
  3. *Non-Power Workout Auto-Hiding (`REQ-REV-023.3`, refined `ATT-9765`)*: `TrackOnMapScreen` SHALL wire `hasPowerCurve = workoutMmpSnapshot?.hasSessionPeaks == true` into `WorkoutDetailSectionAvailability.fromWorkoutState(...)` so that whenever a workout has no valid positive power peaks (e.g., running, HR-only, `< 5s`, or spike-only data), both the dedicated `tab_power_curve` tab and `WorkoutMmpCurveCard` are completely hidden with zero empty-state chrome.
  4. *Theme Parity, Modular Architecture & 9-Language Localization (`REQ-REV-023.4`, refined `ATT-9765`)*: All colors SHALL use centralized `MaterialTheme.colorScheme` / `TTColor` / `LightWarning*` / `DarkWarning*` tokens (`0` inline hex colors) harmonious in Light, Dark, and AMOLED Dark themes, `LiveMmpCurveChart.kt` and `TrackingViewModel.kt` SHALL remain untouched, `WorkoutRepository.kt` (`<= 5,117` LoC) and `WorkoutSummariesDatabaseManager.java` (`<= 3,148` LoC) SHALL remain under their ratcheted ceilings, and all 14 MMP/Power-Curve string resources (including `workout_detail_tab_power_curve`) SHALL maintain 100% 9-locale parity in `values*/strings_workout_details.xml` with zero inline Unicode emojis (`ATT-5400`) and zero mid-word tab label wrapping (`Rule 8.5`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a cycling workout with `>= 5` seconds of valid power telemetry, *When* opening Workout Details (Aftermath), *Then* `Overview` (`DETAILS`) does not embed `WorkoutMmpCurveCard`, and a dedicated **Power Curve** (`tab_power_curve`) tab renders `WorkoutMmpCurveCard` with `5s / 1m / 5m / 20m` peaks against the dashed All-Time PR curve, exact Watts, optional `W/kg`, `% of PR`, and a `SingleChoiceSegmentedButtonRow` toggle to 42-Day PR.
  • *Given* a workout that surpassed the prior All-Time `5m` PR by `+12 W` and tied the prior `20m` PR, *When* viewing the **Power Curve** tab, *Then* Gold PR badges display `5m PR +12 W` and `20m PR` (without `+0 W`), while a first-ever power workout shows no false breakthrough badges.
  • *Given* a running or HR-only workout without valid cycling power telemetry, *When* opening Workout Details, *Then* the dedicated **Power Curve** tab and `WorkoutMmpCurveCard` are completely hidden.
  • *Given* a user with a saved custom `v4|` Workout Detail tab configuration, *When* upgrading and opening Workout Details or *Configure Detail Tabs*, *Then* `tab_power_curve` is migrated cleanly without dropping custom tabs, and `POWER_CURVE` can be moved, reordered, or deleted with persistence under `v5|`.
- **Invariants**: Preserves `LiveMmpCurveChart.kt`, `TrackingViewModel.kt`, `WorkoutSummariesDatabaseManager.java` (`3,142/3,148` LoC), `WorkoutSectionType` (`14` list-card entries), `HorizontalPager` gesture isolation (no false lock on `POWER_CURVE`), `ATT-9715` telemetry chart ordering, `WorkoutDetailTabsTest`, `WorkoutDetailSectionOrderUiTest`, `TrackOnMapAftermathViewModelTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, and `TryWithResourcesCursorAuditTest`.

### REQ-REV-024: Single-Workout MMP Power-Duration Density Heatmap & Shared Density Renderer (`ATT-9819`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-024`
- **System Requirement(s)**: Derived (SW-only) — Post-workout MMP power-duration density heatmap and shared density renderer.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MmpDensityCalculator.kt`, `MmpDensityHeatmapRenderer.kt`, `Color.kt`, `SettingsDataStore.kt`, `WorkoutMmpBenchmarkQueries.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Displaying only the upper MMP peak envelope (`REQ-REV-023`) hides whether an effort was an isolated sprint spike, steady endurance pacing, or bimodal interval clusters. Overlaying a fast prefix-sum 2D power-duration density heatmap and P50 median curve directly beneath the MMP max curve provides immediate distribution insight with zero SQLite schema changes while establishing a shared calculation and rendering foundation reused by longitudinal Fitness & Physiology peak density (`ATT-9821`).
- **Description**:
  1. *Shared Pure-Kotlin Density Engine & 0 W Coasting Exclusion (`REQ-REV-024.1`)*: `MmpDensityCalculator` (pure Kotlin in `physiology/`, zero Android/UI dependencies) SHALL compute $O(N)$ prefix-sum rolling-window averages across ~20–24 log-spaced durations spanning `5s..min(rideDurationSec, 3600s)` (always anchoring `5s`, `1m`, `5m`, `20m` when covered), bin positive rolling averages into uniform vertical power bins with light Gaussian smoothing, **strictly exclude `0 W` coasting windows** from column brightness normalization (`density[d][bin] / maxNonZeroBinCount[d]`) so descents never dim active pedaling clusters, compute exact per-duration **Max** and **P50 (median)** via linear-time Quickselect in `< 50 ms` for a 3-hour (`10,800`-sample) ride, and expose reusable `computeColumnDensityFromSamples` & `computeGridFromDurationSamples` KDE helpers for `ATT-9821`.
  2. *Reusable Compose Canvas 2D Density Heatmap Renderer & Centralized Theme Tokens (`REQ-REV-024.2`)*: `MmpDensityHeatmapRenderer` (`ui/components/MmpDensityHeatmapRenderer.kt`) SHALL render a cached, hardware-filtered (`FilterQuality.High`) 2D density heatmap `ImageBitmap` clipped beneath the solid MMP max curve, a subtle dashed **P50 median** curve, and a vertical scrub overlay using centralized Light/Dark/AMOLED tokens in `Color.kt` (`TTColor.MmpDensity*`, `TTColor.MmpMedianStroke*`, `TTColor.resolveMmpDensityRamp`, `TTColor.sampleMmpDensityColor`; `0` inline hex colors outside `Color.kt`).
  3. *Workout Details Integration, Persisted Density Toggle & Gesture-Safe Scrub Readout (`REQ-REV-024.3`)*: `WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(...)` SHALL populate `Snapshot.densityGrid` in a single sample-table pass on `Dispatchers.IO` (gracefully returning `null` if the sample table is absent or has `< 5` valid samples, adding `0` LoC to `WorkoutRepository.kt`). `WorkoutMmpCurveCard` SHALL provide a compact **"Density"** toggle pill defaulting **ON** (`SettingsDataStore.KEY_MMP_DENSITY_HEATMAP_ENABLED`, default `true`) persisted across sessions, a responsive `FlowRow` legend, and a gesture-safe (`ChartGestureDisambiguator`) tap/scrub readout positioned **above** the Canvas displaying **Duration**, **Max (MMP)**, and **Median (P50)** (in `W` and optional `W/kg`).
  4. *Theme Parity, Zero Regressions & 9-Language Localization (`REQ-REV-024.4`)*: Existing `5s / 1m / 5m / 20m` All-Time / 42-Day PR dashed reference curve, Gold PR breakthrough badges, 4-column benchmark summary table, and non-power workout auto-hiding (`REQ-REV-023.3`) SHALL remain intact; `LiveMmpCurveChart.kt`, `TrackingViewModel.kt`, `WorkoutRepository.kt`, and SQLite schemas SHALL remain untouched; and all 5 new string resources SHALL maintain 100% 9-locale parity in `values*/strings_workout_details.xml` with zero inline Unicode emojis and zero mid-word wrapping.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a 1-Hz power series representing bimodal 4×5m intervals (150 W recovery vs. 320 W intervals), *When* `MmpDensityCalculator` computes the density grid across `5s..min(ride, 60m)`, *Then* the `5m` column exhibits two distinct high-density clusters near 150 W and 320 W beneath the 320 W max envelope, `P50` accurately reflects the median, and a 10,800-sample ride computes in `< 50 ms`.
  • *Given* an outdoor ride with 35% `0 W` coasting windows at `5s` and pedaling clustered around 220 W, *When* column normalization runs, *Then* the 220 W cluster normalizes to `1.0f` peak brightness without being dimmed by coasting.
  • *Given* a power-instrumented workout in Workout Details (*Power Curve* tab), *When* the card loads, *Then* the 2D density heatmap and P50 median curve render beneath the solid MMP max curve by default (`Density = ON`), tapping/scrubbing displays Duration, Max (MMP), and Median (P50), and toggling `Density` OFF hides the heatmap/P50 cleanly and persists across reopen.
  • *Given* Light, Dark, and AMOLED Dark themes and all 9 locales, *When* `WorkoutMmpCurveCard` renders with Density enabled, *Then* all colors use centralized `TTColor` / `MaterialTheme.colorScheme` tokens, existing PR badges/reference toggle/4-column table remain intact, and non-power workouts remain auto-hidden.
- **Invariants**: Zero SQLite schema changes; `LiveMmpCurveChart.kt`, `TrackingViewModel.kt`, `WorkoutRepository.kt` (`5,115/5,117` LoC), and `WorkoutSummariesDatabaseManager.java` (`3,142/3,148` LoC) remain untouched; preserves `REQ-REV-023`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, and `TryWithResourcesCursorAuditTest`.

### REQ-REV-025: Aftermath Running Dynamics Telemetry Charts (Vertical Oscillation & Ground Contact Time) (`ATT-9969`, refined by `ATT-10013`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-025`
- **System Requirement(s)**: Derived (SW-only) — Post-workout Running Dynamics time-series visualization charts.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `Color.kt`, `MapModels.kt`, `WorkoutPathCursorExtractor.kt`, `WorkoutRepository.kt`, `TelemetryMetricUtils.kt`, `RunningDynamicsChartMath.kt`, `TelemetryZoneMath.kt`, `TelemetryChartCacheHelpers.kt`, `TelemetryMetricGraph.kt`, `TelemetryOverlayComponents.kt`, `TelemetryGraphColorPreferences.kt`, `TelemetryChartStack.kt`, `TelemetryChartsConfigSheet.kt`, `TelemetryChartOrder.kt`
- **Localization Parity**: Reuses existing 9-locale `vertical_oscillation`, `ground_contact_time`, `units_cm`, `units_inch`, and `units_time_ms` resources (`ATT-8191`, `values*/strings_devices.xml` & `values/strings.xml`)
- **Rationale**: Polar H10 live chest-ACC Running Dynamics (`ATT-8018`, `ATT-9346`) and Garmin Running Dynamics (`ATT-8191`) already persist 1-Hz `VERTICAL_OSCILLATION` (`cm`) and `GROUND_CONTACT_TIME` (`ms`) streams in `WorkoutSamples.db` and display numeric summary rows, yet `TelemetryChartStack` lacked graphical time-series charts for these channels. Exposing synchronized Running Dynamics charts with 5-tier physiological form-colored curves, warm golden amber-orange Band 4 (*Fair*) contrast, subtle background reference bands, and optional explicit custom color overrides unlocks immediate post-run biomechanics inspection while leaving non-Running-Dynamics workouts unaffected.
- **Description**:
  1. *Symmetric PathPoint Telemetry Loading & Zero-Impact Gating (`REQ-REV-025.1`)*: `PathPoint` (`MapModels.kt`) SHALL carry optional `verticalOscillationCm: Double? = null` and `groundContactTimeMs: Double? = null`. `WorkoutPathCursorExtractor` SHALL unify all 3 `WorkoutRepository` `PathPoint` cursor loaders (`getWorkoutTrackPoints`, `readTracklessTelemetryRows`, `loadWorkoutDetailTelemetry`) symmetrically (`Rule 20`), loading `VERTICAL_OSCILLATION` and `GROUND_CONTACT_TIME` whenever columns exist (and recognizing them in `hasScalarSensor`), while workouts without Running Dynamics columns/samples produce zero empty charts and require zero SQLite schema changes.
  2. *TelemetryChartKind Registration, Visibility Toggle & Drag-Reorder Persistence (`REQ-REV-025.2`)*: `TelemetryChartKind` SHALL append `VERTICAL_OSCILLATION` and `GROUND_CONTACT_TIME` after `HRV_RMSSD` (preserving `ATT-9355` / `REQ-REV-021` canonical prefix order and upgrade-safe `hidden_telemetry_charts` / `telemetry_charts_order` persistence), wire both into `availableTelemetryChartKinds`, `TelemetryChartStack`, and `TelemetryChartsConfigSheet` with full visibility toggle, drag-reorder persistence, and Reset-to-Default support.
  3. *Synchronized Unit-Aware Rendering, Outlier-Resilient Scaling & 5-Tier Zone-Colored Form Curves (`REQ-REV-025.3`, refined by `ATT-10013`)*: `TelemetryMetricGraph`, `TelemetryZoneMath`, `TelemetryChartCacheHelpers`, `TelemetryMetricUtils`, `RunningDynamicsChartMath`, and `TelemetryOverlayComponents` SHALL render synchronized `VERTICAL_OSCILLATION` (`cm` Metric / `in` Imperial via `VerticalOscillationFormatter` and `RunningDynamicsMath.CM_PER_INCH`) and `GROUND_CONTACT_TIME` (`ms`) charts with localized headers (`vertical_oscillation` / `ground_contact_time`), P2/P98 IQR outlier-resilient Y-axis clamping, subtle 5-tier physiological form reference bands (VO `< 6.5 / 6.5–8.0 / 8.0–9.5 / 9.5–11.0 / > 11.0 cm`; GCT `< 210 / 210–240 / 240–270 / 270–300 / > 300 ms`), dynamic 5-tier zone-colored curve strokes, subtle under-curve vertical gradient fills, single-point dots, and synchronized scrub markers matching `TTColor.RunningForm*` (while falling back cleanly to the explicit monochrome override whenever `TelemetryGraphColorPreferences.hasCustomColorOverride(...)` is `true`), form-band-colored marginal histograms, `Ø` average reference line (`REQ-UI-2797`), distance/time X-axis toggling, zoom/pan, and map-crosshair scrubbing.
  4. *Centralized Multi-Theme Palette, Warm Amber-Orange Band 4 Contrast, Architectural Ceilings & Visual Parity (`REQ-REV-025.4`, refined by `ATT-10013`)*: All Running Dynamics 5-tier form tokens (`TTColor.RunningForm*`, `runningFormBandColor`, `runningFormBandFillColor` with warm golden amber-orange Band 4 `RunningFormFairLight = #D97706` / `RunningFormFairBandTintLight = Zone3` / `RunningFormFairDark = #F59E0B` clearly distinct from Band 3 Green and Band 5 Red at WCAG 2.1 AA non-text contrast `>= 3.0:1`) and monochrome override defaults (`TelemetryGraphColor.CYAN` for VO, `TelemetryGraphColor.CORAL` for GCT, unified across `TelemetryMetricType` and `SensorType` in `TelemetryGraphColorPreferences`) SHALL be centralized in `Color.kt` (`0` inline hex colors outside `Color.kt`) across Light, Dark, and AMOLED themes, keeping `WorkoutRepository.kt <= 5,117` LoC and `TelemetryMetricGraph.kt <= 1,965` LoC with `0` new compiler warnings and verified stress-locale (`de`/`pl` `360.dp` `1.3x`) & live `emulator-5554` rendering (`Rule 8.5`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a finished run containing `VERTICAL_OSCILLATION` and/or `GROUND_CONTACT_TIME` samples in `WorkoutSamples.db` with default graph colors, *When* opening Workout Details -> Charts across Light, Dark, or AMOLED themes, *Then* synchronized *Vertical Oscillation* (`cm`/`in`) and *Ground Contact Time* (`ms`) charts render 5-tier form-colored curve strokes, subtle under-curve gradient fills, band-colored scrub markers, warm golden amber-orange Band 4 (*Fair*) clearly distinct from Band 3 Green and Band 5 Red, outlier-resilient Y-axis bounds, `Ø` average line, and band-colored marginal histograms.
  • *Given* a user configures an explicit custom color override for `VERTICAL_OSCILLATION` or `GROUND_CONTACT_TIME` in `TelemetryGraphColorPreferences`, *When* viewing or scrubbing the chart, *Then* the curve stroke, under-curve fill, and scrub marker switch reactively to the chosen monochrome override and restore 5-tier zone coloring upon reset.
  • *Given* a workout without Running Dynamics columns or positive samples, *When* opening Workout Details -> Charts, *Then* neither Running Dynamics chart appears and existing charts remain completely unaffected.
  • *Given* a Running Dynamics workout in Workout Details -> Charts, *When* toggling Distance/Time X-axis, scrubbing the crosshair, zooming/panning, or toggling visibility/reordering in `TelemetryChartsConfigSheet`, *Then* both charts stay 1:1 synchronized and persist visibility and order cleanly.
- **Invariants**: Preserves `REQ-REV-021` canonical prefix order (`SPEED_PACE`..`HRV_RMSSD`), `Rule 64` horizontal plot alignment (`startPadding = 50.dp`), `REQ-UI-2797` `Ø` average label collision priority, `REQ-UI-2803` `drawWithCache` scrubbing, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest` (`WorkoutRepository.kt` at `4,967/5,117` LoC, `TelemetryMetricGraph.kt` at `1,798/1,965` LoC).

### REQ-REV-026: Manual Historical Race Entry, Standalone Race CRUD, Same-Day Workout Overlap Linking & Backup Parity (`ATT-9866`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-026`
- **System Requirement(s)**: Derived (SW-only) — Manual historical race entry, standalone race CRUD, and same-day workout overlay.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `RaceResultsSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `RaceResult.kt`, `RaceResultsStore.kt`, `WorkoutRepository.kt`, `StandaloneRaceImportHelper.kt`, `ImportEngine.kt`, `RaceResultFormState.kt`, `MilestoneModels.kt`, `MilestoneShowcaseComponents.kt`, `ManualRaceEntryModels.kt`, `ManualRaceEntrySheet.kt`, `SameDayWorkoutOverlapSheet.kt`, `StandaloneRaceCard.kt`, `RacesAndEpicsViewModel.kt`, `RacesAndEpicsScreen.kt`, `RaceHistoryEvaluationView.kt`, `CollapsingTabHeaderScaffold.kt`, `WorkoutTabsScreen.kt`, `values*/strings_race_history.xml`
- **Localization Parity**: All 9 locales (`values*/strings_race_history.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Athletes often have historical races completed before adopting aTrainingTracker (or unflagged workouts recorded on the same day). `RaceResults` (`REQ-DAT-051`) already supports nullable `workout_id` and `RaceHistoryEvaluator` (`REQ-REV-020`) already evaluates standalone rows, yet users lacked UI to manually add/edit/delete standalone races, reconcile same-day workouts, view standalone entries in `Races -> List`, or merge standalone rows cleanly via `.attbackup`.
- **Description**:
  1. *Bottom-Right `+` FAB Entry Point & Manual Historical Race Entry Sheet (`REQ-REV-026.1`, refined by `ATT-10031`)*: `RacesAndEpicsScreen` SHALL expose a standard bottom-right Material 3 `FloatingActionButton` (`Icons.Default.Add`, `containerColor = primaryContainer`, `contentColor = onPrimaryContainer`, `16.dp` margin + `navigationBarsPadding()`, localized `contentDescription`, matching `DevicesTabbedScreen` / `EquipmentTabsScreen`) strictly when the **Races** tab is active (across both **List** and **History & Trends** views, including empty states; absent from the collapsing header title row and hidden on the **Epics** tab), with `88.dp` bottom list clearance (`navBarBottom + 88.dp`) on `Races -> List` and `Races -> History & Trends` so the FAB never occludes the final race card or its action buttons. Tapping the `+` FAB SHALL open an `AppModalBottomSheet` (`ManualRaceEntrySheet`, `Design Guidelines §5.3 / §5.8`, reusing `RaceResultFormState` validation) capturing required **Event Name**, **Event Date** (Material 3 `DatePickerDialog`), **Sport Type** (`Run`, `Bike`, `Other` on far right via `SingleChoiceSegmentedButtonRow` with `icon = {}` per `§1.2`), **Sport-Specific Official Distance Preset** (`Run`: `5K`/`10K`/`Half Marathon`/`Marathon`/`Custom`; `Bike`: `40 km TT`/`100 km`/`150 km`/`200 km`/`Custom`; `Other`: `5K`/`10K`/`Custom` — automatically reconciling incompatible selected presets to `Custom` on sport switch in `ManualRaceFormState.selectSport` and preserving persisted distance text on legacy Bike edit hydration in `ManualRaceFormState.fromRaceResult`), **Official Finish Time** (`MM:SS` / `HH:MM:SS`), optional Overall/Age-Group/Gender placements & total finishers, Age-Group Category, Bib Number, Results URL, and **Notes** (`RaceResults.notes` nullable `TEXT` column added symmetrically in `WorkoutSummaries.db` v36).
  2. *Same-Day Existing Workout Overlap Detection & Linking Prompt (`REQ-REV-026.2`)*: When saving a newly added manual race for a chosen **Event Date**, `RacesAndEpicsViewModel` SHALL query `WorkoutRepository` on `Dispatchers.IO` for workouts on that local calendar day without a conflicting linked `RaceResult` (prioritizing matching `BSportType` first, then unflagged non-race workouts, then chronological order). When `>= 1` candidates exist, the UI SHALL open `SameDayWorkoutOverlapSheet` (`AppModalBottomSheet` with `Rule 73` full-width stacked actions) listing each candidate's time of day, sport icon, title/location, distance, and duration and asking *"Was one of these workouts on `<Date>` the race?"* / *"War eines dieser Workouts vom `<Datum>` der Wettkampf?"*. Choosing **Link as Race** SHALL save the `RaceResult` with `workoutId = selectedWorkout.id`, mark that workout `race = true` (updating workout name if blank/default and populating blank `description` with notes when entered) without creating a duplicate standalone row; choosing **"No, save as standalone race"** / **"Nein, separat ohne Workout speichern"** SHALL persist `workoutId = null`.
  3. *Standalone Interleaving, Direct Edit/Delete & `.attbackup` Round-Trip (`REQ-REV-026.3`)*: Standalone `RaceResult` rows (`workoutId == null`) SHALL appear chronologically interleaved with linked race workouts in **Races -> List** (updating Hall-of-Fame totals and official podium/Top-10% highlights) AND in **Races -> History & Trends**. Both `StandaloneRaceCard` (`Races -> List`) and standalone `EvaluatedRaceEntryCard` (`Races -> History & Trends`) SHALL expose direct Edit (`ManualRaceEntrySheet`) and Delete (`DeleteConfirmationDialog` with `AppDialogActions.DestructiveConfirmButton` per `REQ-UI-2807`, backed by `WorkoutRepository.deleteRaceResultById`) actions. Full `.attbackup` restore and incremental `ImportEngine` merge SHALL round-trip standalone `workout_id IS NULL` rows (including `notes`) cleanly with deterministic deduplication (0 duplicate inserts on re-import).
  4. *Theme Parity, Collapsing Header Status-Bar Parity, Modular Architecture & 9-Language Localization (`REQ-REV-026.4`, aligned by `ATT-10029`)*: `RacesAndEpicsScreen` and `WorkoutTabsScreen` SHALL share `CollapsingTabHeaderScaffold`, including `WindowInsets.statusBars` top height in `appBarMaxHeightPx` with **no** pinned opaque `primaryContainer` status-bar scrim so the entire header (including the status-bar area) scrolls away transparently on upward drag and returns in 1:1 vertical lockstep on downward Quick Return across Light, Dark, and AMOLED themes, while automatically re-expanding collapsed headers on tab/sub-view switches. All UI SHALL use Material 3 / `TTColor` tokens (`0` inline hex colors), keep `WorkoutSummariesDatabaseManager.java <= 3,148` LoC, `WorkoutRepository.kt <= 5,117` LoC, and all milestone/core files `< 1,500` LoC, preserve `RacesAndEpicsViewModel(Application)` reflection compatibility, and maintain 100% 9-locale parity across `values*/strings_race_history.xml` with zero inline Unicode emojis and zero mid-word wrapping (`Rule 8.5`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the athlete opens **Races & Epics -> Races** (`List` or `History & Trends`), *When* tapping the bottom-right `+` FAB, entering an Event Name, Event Date, Sport Type, Distance Preset/Custom, Official Time, Placements, URL, and Notes, and saving on a date with no same-day workouts, *Then* a standalone `RaceResult` (`workoutId = null`) persists immediately, appears chronologically interleaved in `Races -> List`, updates Hall-of-Fame + `History & Trends` Career Summary/PRs/charts, and can be edited or deleted (with red destructive confirmation) from either view; switching to **Epics** hides the FAB and the screen header never displays a `+` button.
  • *Given* an unlinked workout already exists on the chosen Event Date, *When* saving a new manual race, *Then* `SameDayWorkoutOverlapSheet` lists the day's workouts (matching sport prioritized) and lets the athlete either link the race to a chosen workout (`workoutId`, `race = true`, replacing blank/default name) OR save separately as a standalone race (`workoutId = null`).
  • *Given* standalone historical `RaceResult` rows exist, *When* creating an `.attbackup` archive and running full restore or repeated incremental `ImportEngine` merge, *Then* all standalone rows (including `notes`) round-trip accurately with zero duplicates.
- **Invariants**: Preserves `REQ-DAT-051`, `REQ-WKO-040`, `REQ-REV-019`, `REQ-REV-020`, `REQ-UI-2807`, `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `AndroidViewModelReflectionContractTest`, and `ArchitectureConformanceContractTest`.

### REQ-REV-027: Triathlon Race Sport Type, Standard Distances & Swim/T1/Bike/T2/Run Split Persistence & UI (`ATT-10032`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-027`
- **System Requirement(s)**: Derived (SW-only) — Triathlon race sport category, standard distances, and split presentation.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `RaceResultsSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `RaceResultsStore.kt`, `ImportEngine.kt`, `FitRaceResultCodec.kt`, `RaceResult.kt`, `RaceResultFormState.kt`, `TriathlonSplitsComponents.kt`, `OfficialRaceResultFormCard.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`, `OfficialRaceResultSummaryCard.kt`, `ManualRaceEntryModels.kt`, `ManualRaceEntrySheet.kt`, `StandaloneRaceCard.kt`, `MilestoneModels.kt`, `MilestoneShowcaseComponents.kt`, `RaceHistoryEvaluator.kt`, `RaceHistoryEvaluationView.kt`, `RaceHistoryCharts.kt`, `RacesAndEpicsViewModel.kt`, `bsport_triathlon.xml`, `values*/strings_race_results.xml`, `values*/strings_race_history.xml`
- **Localization Parity**: All 9 locales (`values*/strings_race_results.xml` & `values*/strings_race_history.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Athletes competing in multi-discipline Triathlons need to log official Sprint, Olympic, Middle (70.3), Full/Long, and Custom triathlons alongside individual Swim, T1, Bike, T2, and Run splits without mutating the bitmask-encoded `BSportType` tracking enum (`ATT-10032`, PO review follow-up of `ATT-9866`, refining `REQ-DAT-051`, `REQ-WKO-040`, `REQ-REV-020`, `REQ-REV-026`).
- **Description**:
  1. *`RaceSportType` Isolation, `WorkoutSummaries.db` v37 Migration & Backup/FIT Parity (`REQ-REV-027.1`)*: `RaceResult.kt` SHALL define race-domain `RaceSportType` (`RUN`, `BIKE`, `TRIATHLON`, `OTHER` $\to$ storage keys `"RUN"`, `"BIKE"`, `"TRIATHLON"`, `"UNKNOWN"`, preserving `BSportType` unmodified) and immutable `TriathlonSplits` (`swimTimeMs`, `swimDistanceM`, `t1TimeMs`, `bikeTimeMs`, `bikeDistanceM`, `t2TimeMs`, `runTimeMs`, `runDistanceM` — all nullable). `WorkoutSummariesDbHelper.DB_VERSION` SHALL increment `36 -> 37` (auto-synced in `DatabaseSchemaRegistry`) adding 8 nullable `RaceResults` columns (`swim_time_ms`, `swim_distance_m`, `t1_time_ms`, `bike_time_ms`, `bike_distance_m`, `t2_time_ms`, `run_time_ms`, `run_distance_m`, `27` columns total) with 100% `onCreate`/`onUpgrade` parity via idempotent `RaceResultsSchema.migrateToV37(db)` (keeping `WorkoutSummariesDatabaseManager.java <= 3,148` LoC and `WorkoutRepository.kt <= 5,117` LoC). `RaceResultsStore`, `ImportEngine.ALLOWED_RACE_RESULTS_COLUMNS` + `StandaloneRaceImportHelper` (linked + standalone `.attbackup` merge/restore + v33–v36 legacy hydration), and `FitRaceResultCodec` optional fields `20..28` (non-race & non-triathlon FIT exports strictly byte-identical) SHALL round-trip all 8 split fields and `bSport = "TRIATHLON"`.
  2. *Standard Triathlon Distance Presets & Collapsible Swim/T1/Bike/T2/Run Editor (`REQ-REV-027.2`)*: `RaceDistanceCategory` & `RaceDistancePreset` SHALL define `TRI_SPRINT` (`25,750 m`: `750 m` / `20 km` / `5 km`), `TRI_OLYMPIC` (`51,500 m`: `1,500 m` / `40 km` / `10 km`), `TRI_MIDDLE_70_3` (`113,000 m`: `1,900 m` / `90 km` / `21.1 km`), `TRI_FULL` (`226,000 m`: `3,800 m` / `180 km` / `42.2 km`), plus `CUSTOM`, auto-filling total and leg distances in Metric (`m` swim, `km` bike/run) or Imperial (`yd` swim, `mi` bike/run) while storing exact SI meters. Both `ManualRaceEntrySheet` and `OfficialRaceResultFormCard` (`EditWorkoutScreen`) SHALL expose a wrapping `FlowRow` 4-chip `RaceSportType` selector (`[Run, Bike, Triathlon, Other]` with `Other` far right per `Design Guidelines §1.2`) and reveal a shared collapsible M3 `TriathlonSplitsEditorSection` strictly when `TRIATHLON` is selected, supporting optional Swim/T1/Bike/T2/Run times (`MM:SS`/`HH:MM:SS(.ss)`), optional Swim/Bike/Run distances, inline format validation, a 1-tap *"Sum splits $\to$ Official Time"* helper (never blocking save on chip-time vs. split-sum variance), and preserving `"TRIATHLON"` when linking a manual Triathlon entry to a same-day workout (`ManualRaceFormState.toLinkedRaceResult`).
  3. *Triathlon Split Display & Race History Evaluation (`REQ-REV-027.3`)*: A shared `TriathlonSplitsDisplayStrip` SHALL render populated Swim/T1/Bike/T2/Run split pills cleanly across `OfficialRaceResultSummaryCard` (Workout Detail), `MilestoneOfficialResultStrip` (both `StandaloneRaceCard` and linked Race showcase cards), and `EvaluatedRaceEntryCard` (`Races -> History & Trends`), using a dedicated `<vector>` icon `bsport_triathlon.xml` on `StandaloneRaceCard`. `RaceHistoryEvaluator` and `RaceHistoryEvaluationView` SHALL group races by `RaceSportType` (`[RUN, BIKE, TRIATHLON, OTHER]`), add `CAT_TRI_SPRINT`, `CAT_TRI_OLYMPIC`, `CAT_TRI_MIDDLE_70_3`, and `CAT_TRI_FULL` to `RaceDistanceBucket.STANDARD_BUCKETS` (with sport-aware distance inference, `TRIATHLON -> CAT_TRI_OLYMPIC` fallback, Career Race Summary & `SportingJourneyInsightQueries` PR support, and Official Time Progression plotting), and omit misleading combined multi-discipline pace/speed strings for Triathlon entries.
  4. *9-Locale Parity, Multi-Theme / Stress-Locale Ergonomics & Architecture Hygiene (`REQ-REV-027.4`)*: All new UI strings SHALL reside in `values*/strings_race_results.xml` and `values*/strings_race_history.xml` across all 9 locales with zero inline Unicode emojis (`ATT-5400`) and zero mid-word wrapping or truncation on `360.dp @ 1.3x` in `en`, `de`, and `pl` (`Rule 8.5`). All visuals SHALL use centralized Material 3 / `TTColor` tokens (`0` inline hex colors), keep every touched/new file within LoC budgets, update `docs/architecture.md` & `docs/architecture/detailed_design/persistence_managers.md` (`Rule 8.8`), and pass `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a legacy v36 (or v33) `WorkoutSummaries.db`, *When* upgraded to v37 (twice for idempotency) and compared to fresh `onCreate()`, *Then* `RaceResults` has `27` identical columns (8 nullable split columns), `DatabaseSchemaRegistry` matches `37`, legacy rows hydrate with `null` splits, and `.attbackup` full restore + repeated incremental merge round-trip linked & standalone Triathlon rows with `0` duplicates.
  • *Given* `ManualRaceEntrySheet` or `EditWorkoutScreen` (`Race` enabled), *When* selecting `Triathlon` and tapping `Olympic`, *Then* distance presets show `Sprint`/`Olympic`/`Middle (70.3)`/`Full`/`Custom`, total (`51.5 km`) and leg (`1500 m`/`40 km`/`10 km`) distances populate accurately, the collapsible Swim/T1/Bike/T2/Run section validates split formats, optional `"Sum splits"` fills Official Time, and saving persists all splits (preserving `bSport = "TRIATHLON"` even on same-day workout link).
  • *Given* persisted Triathlon `RaceResult` entries with splits, *When* opening Workout Detail, `Races -> List` (`StandaloneRaceCard` / linked card), and `Races -> History & Trends`, *Then* Swim/T1/Bike/T2/Run splits render cleanly, Triathlon appears in the Sport filter (`[Run, Bike, Triathlon, Other]`), standard Triathlon PRs appear in Career Summary, and Official Time Progression plots accurately without misleading combined pace/speed.
  • *Given* `en`, `de`, and `pl` locales at `360.dp @ 1.3x` font scale across Light/Dark/AMOLED, *When* rendering the sport selector, Triathlon presets, split inputs, and split display cards, *Then* zero labels clip or mid-word wrap (`Rule 8.5`).
- **Invariants**: Preserves `BSportType` enum & `or()` bitmask unchanged; preserves `REQ-DAT-051`, `REQ-WKO-040`, `REQ-REV-020`, `REQ-REV-026`, `REQ-UI-2807`; non-race & non-triathlon FIT exports remain byte-identical (`fields 0..19` untouched); `WorkoutSummariesDatabaseManager.java <= 3,148` LoC and `WorkoutRepository.kt <= 5,117` LoC.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-REQ-REVIEWS` work-product control header and Change History. |
| `1.0.1` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Added `REQ-REV-015` `[Planned]` for on-demand non-interactive `.zIndex(-1f)` / `.clearAndSetSemantics {}` offscreen `snapshotHeader` composition and frame-synchronized `headerLayer` recording in `MapDetailLayout.kt` (`N/A - no new or modified UI strings`). |
| `1.0.2` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Promoted `REQ-REV-015` to `[Implemented]` following Stage 4 implementation in `MapDetailLayout.kt` and `MapDetailLayoutOffscreenHeaderUiTest.kt`. |
| `1.0.3` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Promoted `REQ-REV-015` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9302`) `76/76 PASS` across 12 suites on `2251a7de` (`Rule 7.5`, zero `app/` diff post-`2251a7de`, `0` compiler warnings, `4/4` linters PASS), clean-checkout `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9168_walkthrough.md`. |
| `1.0.4` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Stage 6 Bounce 1 (`Implemented`): moved `.pointerInput(Unit)` (`PointerEventPass.Initial` consume loop) after `.layout(0, 0)` onto the inner full-width `Box` and shifted off-viewport placement to `placeable.place(0, -placeable.height - 10_000)` (`MapDetailLayout.kt` `1,096 / 1,500` LoC; added `activeSnapshotWithTransparentForeground_blocksPointerClicksOnOffscreenHeader_tstRev016_2` and draw-pass assertions). |
| `1.0.5` | 2026-11-20 | AI Agent (`ATT-9168`, `--as agent1`) | `ATT-9168` | Promoted `REQ-REV-015` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9314`) `77/77 PASS` across 12 suites on `408d9fb0` (`Rule 7.5`, zero `app/` diff post-`408d9fb0`, `0` compiler warnings, `4/4` linters PASS), clean-checkout `--check-verified-evidence` `exit 0`, and updated `docs/engineering/walkthroughs/ATT-9168_walkthrough.md`. |
| `1.0.6` | 2026-11-20 | AI Agent (`ATT-9067`, `--as agent1`) | `ATT-9067` | Added `REQ-REV-016` `[Planned]` for isolating `MapDetailLayout.kt` `FLOATING CONTROLS` (`.zIndex(1f)` + `onInteractiveCanvasTouch(false)`) from `ATrainingTrackerMap` canvas touch detection and hoisting/deduplicating `TrackLayersMenuButton` with `testTag`s in `TrackOnMapScreen.kt` (`N/A - no new or modified UI strings`). |
| `1.0.7` | 2026-11-20 | AI Agent (`ATT-9067`, `--as agent1`) | `ATT-9067` | Promoted `REQ-REV-016` to `[Implemented]` following Stage 4 implementation in `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, and `TrackOnMapLayersUiTest.kt`. |
| `1.0.8` | 2026-11-20 | AI Agent (`ATT-9067`, `--as agent1`) | `ATT-9067` | Promoted `REQ-REV-016` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9334`) `103/103 PASS` across 25 suites on `1c1df08e` (`0` `app/` diff post-`1c1df08e`, `0` compiler warnings, `4/4` linters PASS), `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-9067_walkthrough.md`. |
| `1.0.9` | 2026-11-21 | Lane B Flash (`ATT-6047`, `--as agent1`) | `ATT-6047` | Added `[Planned]` `REQ-REV-017` (`WorkoutCluster` centroid/altitude/bounds encapsulation, move/delete extrema & bounds fixes, and `createNewClusterFromWorkout`/hit-count deduplication). |
| `1.0.10` | 2026-11-21 | Lane B Flash (`ATT-6047`, `--as agent1`) | `ATT-6047` | Promoted `REQ-REV-017` to `[Implemented]` following Stage 4 implementation in `WorkoutClusterDatabaseManager.kt` (`withAddedWorkout`, `withRemovedWorkout`) and `WorkoutClusterEngine.kt` (`1,634 -> 1,562` LoC). |
| `1.0.11` | 2026-11-21 | Lane B Flash (`ATT-6047`, `--as agent1`) | `ATT-6047` | Promoted `REQ-REV-017` to `[Verified]` in Rule 7.5 doc-only Stage 5 reusing Gate 4 (`ATT-9407`) `106/106` & Stage 4 `131/131` PASS (`+1/1` isolated `WorkoutClusterPreviewPersistenceTest`) + `4/4` linters PASS @ `e9af7578`, `--check-verified-evidence` `exit 0`, and `docs/engineering/walkthroughs/ATT-6047_walkthrough.md`. |
| `1.0.12` | 2026-11-24 | Lane 2 Author (`ATT-9022`, `--as agent1`) | `ATT-9022` | Added and verified `REQ-REV-018` (`REQ-REV-018.1`..`REQ-REV-018.4`): two-tier Routine vs Special classification UI in `EditWorkoutScreen.kt`, prominent `Epic` badge in `WorkoutHeader.kt`, `isEpic` filter in `WorkoutFilterCriteria.kt`/`WorkoutFilterBottomSheet.kt`/`ActiveFilterChipsRow.kt`, centralized `TTColor` Epic tokens, 9-language localization parity, `72/72` targeted unit/Compose UI tests PASS (`0` new warnings), and live `emulator-5554` Light & Dark visual verification (`Rule 8.5`). |
| `1.0.13` | 2026-11-25 | Lane 1 Author (`ATT-9023`, `--as agent1`) | `ATT-9023` | Added and verified `REQ-REV-019` (`REQ-REV-019.1`..`REQ-REV-019.4`): dedicated *Races & Epics* showcase destination (`drawer_races_epics` -> `NavRoutes.RACES_EPICS`, `RacesAndEpicsViewModel`, `RacesAndEpicsScreen`, `MilestoneShowcaseComponents`), Hall-of-Fame aggregates, differentiated Race vs Epic showcase cards with `WorkoutPathPreviewMap` & notes, `ATT-9027` Races extension slot, Back tab retention, 9-language localization parity, `96/96` targeted unit/Compose/contract tests PASS (`0` new warnings), and 6 Light/Dark `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`). |
| `1.0.14` | 2026-11-25 | Lane 1 Author (`ATT-9027`, `--as agent1`) | `ATT-9027` | Added and verified `REQ-REV-020` (`REQ-REV-020.1`..`REQ-REV-020.4`): Race History Evaluation view integrated into **Races & Epics -> Races** (`List` / `History & Trends` switcher, `RaceHistoryEvaluator`, `RaceHistoryCharts`, `RaceHistoryEvaluationView`), Career Race Summary, unit-aware official time/pace/speed & Overall/Age-Group placement/Top-% Canvas trend charts, optional custom-distance filter, workout drill-down, 9-locale `strings_race_history.xml` parity, `49/49` targeted unit/Compose/contract tests PASS (`0` new warnings), and 5 Light/Dark `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`). |
| `1.0.15` | 2026-11-26 | Lane 3 Author (`ATT-9715`, `--as agent1`) | `ATT-9715` | Added and verified `REQ-REV-021` (`REQ-REV-021.1`..`REQ-REV-021.4`): drag-and-drop telemetry chart ordering in Workout Details (`TelemetryChartOrder.kt`, `TelemetryChartsConfigSheet.kt` reusing `WorkoutDetailTabsConfigComponents` with `pendingOrder` anti-snap-back, `MyPreferenceManager.TELEMETRY_CHARTS_ORDER` DataStore persistence + automatic `.attbackup` coverage, Reset to Default, `key(kind)` chart state preservation in `TelemetryChartStack`, threaded through `TrackOnMapScreen`/`WorkoutDetailTabbedContent`/`MapDetailLayout`, 9-locale `strings_workout_details.xml` parity), `47/47` targeted unit/Compose/contract tests PASS (`0` new warnings), and 3 clean Light/Dark live `emulator-5554` screenshots (zero status-bar overlap, `0` crashes/ANRs) inspected via `read_file` (`Rule 8.5`). |
| `1.0.16` | 2026-11-26 | Lane 1 Author (`ATT-9722`, `--as agent1`) | `ATT-9722` | Added and verified `REQ-REV-023` (`REQ-REV-023.1`..`REQ-REV-023.4`): per-workout MMP Curve Card in Workout Details (`WorkoutMmpBenchmarkQueries.kt` with on-the-fly `WorkoutSamples.db` fallback & self-excluding All-Time/42-Day SQL, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt` with `5s..20m` log-scale Canvas, Gold PR breakthrough badges, 4-column summary table, `SingleChoiceSegmentedButtonRow` toggle, strict non-power hiding, 9-locale `strings_workout_details.xml` parity), `63/63` targeted tests PASS (`0` new warnings), and Light/Dark preview + live `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`). |
| `1.0.17` | 2026-11-27 | Lane 2 Author (`ATT-9765`, `--as agent1`) | `ATT-9765` | Refined and verified `REQ-REV-023` (`REQ-REV-023.2`..`REQ-REV-023.4`): promoted `WorkoutMmpCurveCard` out of `DETAILS` into dedicated `WorkoutDetailSectionType.POWER_CURVE` (`toWorkoutSectionTypeOrNull() == null`) and default tab `tab_power_curve` (`WorkoutDetailTabPreset.POWER_CURVE`, `v5|` wire schema with backward-compatible `v1|`..`v4|` migration), wired `hasPowerCurve` availability auto-hiding in `TrackOnMapScreen.kt`, added 9-locale `workout_detail_tab_power_curve` in `values*/strings_workout_details.xml`, verified `116/116` targeted tests across 13 suites (`0` new warnings) plus `en`/`de` stress-locale & live `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`). |
| `1.0.18` | 2026-11-27 | Lane 2 Author (`ATT-9774`, `--as agent1`) | `ATT-9774` | Aligned `REQ-REV-019.1` (`[Verified]`): moved `R.id.drawer_races_epics` (*Races & Epics*) in `AppNavigationDrawer.kt` below `R.id.drawer_athlete_profile` (*Fitness & Physiology*) as the 5th item in `drawer__training`. |
| `1.0.19` | 2026-11-28 | Lane 2 Author (`ATT-9819`, `--as agent1`) | `ATT-9819` | Added and verified `REQ-REV-024` (`REQ-REV-024.1`..`REQ-REV-024.4`): pure-Kotlin `MmpDensityCalculator` (prefix-sum rolling density, `0 W` coasting exclusion, O(N) Quickselect P50 median, `< 50 ms` 10,800-sample benchmark, reusable KDE column helper for `ATT-9821`), centralized `TTColor` density ramp tokens, reusable `MmpDensityHeatmapRenderer`, persisted `SettingsDataStore` Density toggle, interactive gesture-safe Max/P50 scrub readout in `WorkoutMmpCurveCard` with 9-locale `strings_workout_details.xml` parity, `61/61` targeted tests PASS (`0` new warnings), and Light/Dark/AMOLED/`de` + live `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`). |
| `1.0.20` | 2026-11-29 | Lane 2 Author (`ATT-9843`, `--as agent1`) | `ATT-9843` | Refined and verified `REQ-REV-019` (`REQ-REV-019.5`..`REQ-REV-019.6`): wired `RaceResult` Official Result Strip (distance category/distance, chip time, overall rank & Top-% pill, `#1–#3` semantic `TTColor.podiumBadgeColors` podium pills, optional bib; graceful omission when absent) & Races Hall-of-Fame Podiums/Top-10% highlights, plus batched bounded off-main-thread workout photo lookup (`WorkoutPhotoManager.getPhotosForWorkouts` -> `WorkoutRepository` -> `RacesAndEpicsViewModel`) and `80.dp` `LazyRow` thumbnail strip on Race & Epic showcase cards, 9-locale `strings_workout_details.xml` parity, `79/79` targeted tests PASS (`0` new warnings, `0` added-line Detekt findings), and 6 Light/Dark/AMOLED/`de` + live `emulator-5554` screenshots inspected via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.21` | 2026-12-01 | Lane 2 Author (`ATT-9969`, `--as agent1`) | `ATT-9969` | Added and verified `REQ-REV-025` (`REQ-REV-025.1`..`REQ-REV-025.4`): unified `WorkoutPathCursorExtractor.kt` across all 3 `WorkoutRepository` `PathPoint` loaders (`4,967/5,117` LoC), added `VERTICAL_OSCILLATION` & `GROUND_CONTACT_TIME` to `PathPoint`, `TelemetryChartKind`, `TelemetryChartStack`, `TelemetryChartsConfigSheet`, `TelemetryMetricGraph`, `RunningDynamicsChartMath.kt`, `TelemetryOverlayComponents`, `TelemetryGraphColorPreferences` (`CYAN`/`CORAL`), and centralized `TTColor.RunningForm*` Light/Dark/AMOLED tokens; `84/84` targeted tests PASS (`0` new warnings), 6 Light/Dark/AMOLED/`de`/`pl` Robolectric PNGs + live `emulator-5554` screenshot verified via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.22` | 2026-12-02 | Lane 1 Author (`ATT-9866`, `--as agent1`) | `ATT-9866` | Added and verified `REQ-REV-026` (`REQ-REV-026.1`..`REQ-REV-026.4`): compact `+` header action in `RacesAndEpicsScreen` (**Races** tab across `List` & `History & Trends`), `ManualRaceEntrySheet` (`AppModalBottomSheet` with `DatePickerDialog`, canonical `[Run, Bike, Other]` segmented row, reused `RaceResultFormState` presets/validation, optional placements/AG/bib/URL/Notes), `SameDayWorkoutOverlapSheet` (`Rule 73` stacked actions to Link-as-Race or Save Standalone), `StandaloneRaceCard` chronological interleaving + Hall-of-Fame inclusion, direct Edit & destructive Delete (`REQ-UI-2807`) from both `List` & `Evaluated Races`, additive `RaceResults.notes` (`WorkoutSummaries.db` v36), `StandaloneRaceImportHelper` `.attbackup` merge round-trip with deduplication, 9-locale `strings_race_history.xml` parity (`0` unused keys, `0` inline emojis), `103/103` targeted tests PASS across 16 suites, `:app:detekt` `0` issues, `0` touched compiler warnings, and 7 Light/Dark/`de`/`pl` `1.3x` + live `emulator-5554` screenshots verified via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.24` | 2026-12-05 | Lane 3 Author (`ATT-10013`, `--as agent1`) | `ATT-10013` | Refined and verified `REQ-REV-025` (`REQ-REV-025.3`, `REQ-REV-025.4`): shifted Band 4 (*Fair*) in `Color.kt` to warm golden amber-orange (`RunningFormFairLight = #D97706`, `RunningFormFairBandTintLight = Zone3`, `RunningFormFairDark = #F59E0B`, WCAG 2.1 AA `>= 3.0:1` across Light/Dark/AMOLED), extended `TelemetryZoneMath`, `TelemetryChartCacheHelpers`, `TelemetryMetricGraph`, and `TelemetryGraphColorPreferences.hasCustomColorOverride` so `VERTICAL_OSCILLATION` & `GROUND_CONTACT_TIME` render 5-tier zone-colored curve strokes, subtle under-curve gradient fills, single-point dots, and scrub markers while respecting explicit custom color overrides; `49/49` targeted tests PASS (`0` new warnings) + Light/Dark/AMOLED/`de` Robolectric & live `emulator-5554` Light/Dark screenshots verified via `read_file` (`Rule 8.5`, `LOGCAT_CRASHES: NONE`). |
| `1.0.25` | 2026-12-05 | Lane 1 Author (`ATT-10028`, `--as agent1`) | `ATT-10028` | Refined `REQ-REV-026.1` (`[Implemented] (Reverted: ATT-10029)` preserved while separate upward-scroll bug `ATT-10029` remains open): removed the `+` `IconButton` from `RacesAndEpicsCollapsingHeader` and replaced it with a standard bottom-right `FloatingActionButton` (`primaryContainer`/`onPrimaryContainer`, `16.dp` + `navigationBarsPadding()`, `88.dp` bottom list clearance on `Races -> List` & `History & Trends`) strictly on the **Races** tab and hidden on **Epics**. |
| `1.0.26` | 2026-12-05 | Lane 2 Author (`ATT-10029`, `--as agent1`) | `ATT-10029` | Restored `REQ-REV-026` to `[Verified]` after fixing upward/downward header-list scroll coordination in `RacesAndEpicsScreen.kt` (dynamic `visibleHeaderHeightDp = (connection.appBarMaxHeight + connection.appBarOffset).coerceAtLeast(0).toDp()` matching `WorkoutTabsScreen`/`WorkoutList`, `onSizeChanged` header measurement, and tab/sub-view header re-expansion), verified via `52/52` milestones tests + `:app:detekt` `0` findings + 5 live `emulator-5554` `de`/`en` before/after scroll PNGs (`LOGCAT_CRASHES: NONE`). |
| `1.0.27` | 2026-12-05 | Lane 2 Author (`ATT-10031`, `--as agent1`) | `ATT-10031` | Refined and verified (`[Verified]`) `REQ-REV-020` (`.1`, `.2`) and `REQ-REV-026.1`: made distance category preset chips sport-specific in `ManualRaceEntrySheet` (`Run`/`Bike`/`Other`), added sport-switch preset reconciliation & legacy Bike hydration preservation in `ManualRaceFormState`, extended `RaceDistanceBucket`/`RaceHistoryEvaluator`/`RaceHistoryEvaluationView`/`SportingJourneyInsightQueries` with cycling standard buckets (`40K_TT`, `100K`, `150K`, `200K`) and sport-aware inference/fallbacks, added 9-locale `strings_race_history.xml` cycling labels, and verified `60/60` targeted unit/Compose UI/parity tests PASS (`0` warnings in touched files) + 10 live `emulator-5554` `de`/`en` PNGs (`CRASH_LOG=<EMPTY>`). |
| `1.0.28` | 2026-12-05 | Lane 2 Author (`ATT-10029`, `--as agent1`) | `ATT-10029` | PO-review revision (`pixel10_att10029_statusbar.png`): extracted shared `CollapsingTabHeaderScaffold` (`ui/components/core/CollapsingTabHeaderScaffold.kt`) adopted by both `RacesAndEpicsScreen.kt` and `WorkoutTabsScreen.kt`, removed the pinned opaque `primaryContainer` status-bar scrim from `RacesAndEpicsScreen`, and included `statusBarHeight` in `appBarMaxHeightPx` so the entire header + status-bar strip scrolls away transparently matching `WorkoutTabsScreen` pixel-for-pixel across Light, Dark, and AMOLED (`221/221` targeted tests PASS, `:app:detekt` `0` findings, 8 side-by-side live `emulator-5554` Light/`de` & Dark/`en` PNGs verified via `read_file`, `LOGCAT_CRASHES: NONE`). |
| `1.0.29` | 2026-12-05 | Lane 2 Author (`ATT-10032`, `--as agent1`) | `ATT-10032` | Added `[Planned]` `REQ-REV-027` (`REQ-REV-027.1`..`REQ-REV-027.4`) for Triathlon race sport type (`RaceSportType` isolated from `BSportType`), standard Triathlon distance presets (`Sprint`, `Olympic`, `Middle / 70.3`, `Full`, `Custom`), `WorkoutSummaries.db` `v36 -> v37` 8 nullable Swim/T1/Bike/T2/Run split columns with `.attbackup` & FIT 2.0 parity, shared split editor & display components, `RaceHistoryEvaluator` integration, and 9-locale localization parity. |
| `1.0.30` | 2026-12-05 | Lane 2 Author (`ATT-10032`, `--as agent1`) | `ATT-10032` | Promoted `REQ-REV-027` (`REQ-REV-027.1`..`REQ-REV-027.4`) to `[Verified]` following `135/135` targeted unit, Compose UI & contract tests PASS across 19 suites (`0` touched compiler warnings, `WorkoutSummariesDatabaseManager.java` `3,147 <= 3,148` LoC, `WorkoutRepository.kt` `+0` LoC), 4 `en`/`de`/`pl` `360.dp @ 1.3x` Light/Dark/AMOLED Robolectric PNGs + 7 live `emulator-5554` Light/Dark `en`/`de` PNGs inspected via `read_file` (`Rule 8.5`, `WorkoutSummaries.db` `user_version=37`, `27` cols, `ZERO_CRASHES_VERIFIED`), and evidence bundle `docs/engineering/test_evidence/tickets/ATT-10032/`. |
| `1.0.31` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Pruned over-broad `SYSREQ-TRK-004` / dual-derived links to authentic `SYSREQ-*` parents or explicit `Derived (SW-only)` rationales for exact bidirectional `SYS <-> SWE` traceability (Finding `C-07`). |
