# Living Requirements: Jubilee Milestones & App Reviews

**Document ID**: `DOC-REQ-REVIEWS`  
**Version**: 1.0.46  
**Status**: Reviewed  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Reviewed (delta since d05af810)  

**Domain**: `aftermath_reviews`  
**Prefixes**: `REV`  
**Scope**: Milestone workout auto-naming, jubilee achievements, Google Play in-app reviews, workout classification/editing, Races & Epics showcase, race history trends, clustering integrity, post-workout telemetry charts, and cardio-power physiological dynamics (Feature-Structured Q1–Q5 Spec — `ATT-10444`).  
**Total Requirements**: 29

---

## 1. Milestone Auto-Naming & First-Jubilee Engagement
*Per-sport finished workout milestone detection, dynamic workout title prefixing, one-time celebration dialog, and debug preview.*

### REQ-REV-001: Sport-Specific Finished Workout Milestone Counting & In-Memory Detection [Verified]
- **Tests**: `TST-REV-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `MilestoneAutoNamingManager.kt` (`Dispatchers.IO`)
- **Rationale**: Reaching round training milestones (100, 250, 500, 1000, 1500, 2000...) represents a major personal athletic achievement. The system maintains independent, accurate session counters segregated per primary sport type in SQLite rather than conflating all activities into an aggregate sum.
- **Description**:
  - **REQ-REV-001.1** (*Per-Sport Finished Workout Query*): `WorkoutSummariesDatabaseManager` SHALL provide `getFinishedWorkoutCountForSport(long sportId): int` counting persisted workouts with `finished = 1` and matching `sportId`.
  - **REQ-REV-001.2** (*Milestone Progression Rule*): The system SHALL classify a finished workout count as a milestone when `count == 100 || count == 250 || (count >= 500 && count % 500 == 0)`.
  - **REQ-REV-001.3** (*Background Post-Finalization Evaluation*): Milestone evaluation SHALL execute on a background I/O worker immediately following session finalization without blocking the UI thread.

### REQ-REV-002: Dynamic Milestone Workout Auto-Naming & Export Title Propagation [Verified]
- **Tests**: `TST-REV-002`, `TST-REV-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MilestoneAutoNamingManager.kt`, `WorkoutAutoNamingHelper.kt`, `TrackerService.java`
- **Rationale**: Milestone sessions should be visibly celebrated across the athlete's entire ecosystem (session history, cloud sync, Strava, and TCX/FIT exports).
- **Description**:
  - **REQ-REV-002.1** (*Localized Milestone Title Format*): When a finished workout matches a milestone count for its sport type, the system SHALL format the workout title using the localized pattern `[Count]. [SportName]: [GeneratedName]` (e.g., `100. Radfahrt: Hausrunde` / `100th Ride: Home Loop`).
  - **REQ-REV-002.2** (*Pre-Export Persistence*): The milestone-augmented title SHALL be persisted into `WorkoutSummaries.WORKOUT_NAME` prior to external cloud sync or TCX/FIT export so downstream exporters propagate it without codec changes.
  - **REQ-REV-002.3** (*Non-Milestone Isolation*): Non-milestone sessions SHALL retain standard naming behavior without counter prefixing.

### REQ-REV-003: First-Jubilee Celebration Dialog & Multi-Channel Engagement [Verified]
- **Tests**: `TST-REV-003`, `TST-REV-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `FirstJubileeCelebrationDialog.kt`, `MainActivityWithNavigation.kt`, `BuildConfig.DEBUG`
- **Rationale**: Reaching the very first milestone across any sport is an athlete's peak emotional moment. Presenting a celebratory Material 3 dialog offers frictionless personal email feedback, Google Play review, and an authentic supporter appeal.
- **Description**:
  - **REQ-REV-003.1** (*First-Ever Jubilee Trigger*): Upon saving the session that achieves the athlete's first milestone ever across any sport while `hasShownFirstJubileePrompt` is false, the app SHALL display `FirstJubileeCelebrationDialog`.
  - **REQ-REV-003.2** (*Grounded Celebratory Message*): The dialog SHALL display `jubilee_dialog_message` celebrating the first milestone with grounded copy (*"ein schöner Meilenstein! Da kommen sicherlich noch ein paar dazu"* / *"a great milestone! There will surely be more to come"*).
  - **REQ-REV-003.3** (*Email Feedback Action Placement*): At the top of the engagement stack, preceded by `jubilee_email_feedback_prompt`, the dialog SHALL render `jubilee_action_email_feedback` launching an email draft to `rainer.blind@gmail.com` with pre-filled subject and diagnostic app version info.
  - **REQ-REV-003.4** (*Google Play Review Action*): In the middle engagement slot, preceded by `jubilee_review_prompt`, the dialog SHALL render `jubilee_action_review` requesting an in-app rating via Google Play's `ReviewManager`.
  - **REQ-REV-003.5** (*Visible Store Fallback*): When triggered in debug builds, when the review flow completes in `< 300ms` without displaying UI, or when the context cannot unwrap to an activity, clicking the Play review action SHALL immediately open `market://details?id=com.atrainingtracker` with an HTTPS web fallback.
  - **REQ-REV-003.6** (*Free & Pioneer Supporter Card Visibility*): At the bottom of the engagement stack, for both `SupporterTier.FREE` and `SupporterTier.PIONEER` athletes without an active paid recurring subscription, the dialog SHALL display `jubilee_supporter_appeal_message` and `jubilee_action_upgrade_pro` routing to `NavRoutes.SUPPORTER`.
  - **REQ-REV-003.7** (*Paid Supporter Card Omission*): For athletes with active paid subscriptions (`BRONZE`, `SILVER`, `GOLD`, `DIAMOND`), the financial support card SHALL be omitted.
  - **REQ-REV-003.8** (*Dismiss Action*): The dialog SHALL provide a dismiss action (`jubilee_action_dismiss`) in the sheet's `actions` slot marking the milestone as acknowledged.
  - **REQ-REV-003.9** (*9-Language Parity*): All user-facing jubilee strings SHALL maintain 100% localization parity across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) with zero decorative inline Unicode emojis (`ATT-5400`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-REV-003`, targeting `FirstJubileeCelebrationDialog.kt` and `strings.xml`.
2. *Historical Origin & Commit Trace*: `ATT-2308` (initial jubilee celebration dialog), refined in `ATT-5467`, `ATT-5659`, and `ATT-5658` (grounded wording, top-to-bottom reordering: Email -> Play Store -> Financial Support, and financial support visibility for Pioneers).
3. *Root Reason for Existing Formulation*: Historical copy positioned the financial supporter card at the top and tied its visibility to `!isProActive`. Because `SupporterTier.PIONEER.isPro == true`, Pioneers were excluded from seeing the voluntary development support option.
4. *Preservation of Core Invariants*: Single-prompt invariant (`REQ-REV-004`), `ReviewManager` flow and fallback, zero decorative emojis, and `Rule 73` stacked button layout remain preserved.

### REQ-REV-004: Single-Prompt Invariant Persistence & Subsequent Jubilee Non-Intrusiveness [Verified]
- **Tests**: `TST-REV-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SettingsDataStore.kt` (`KEY_HAS_SHOWN_FIRST_JUBILEE_PROMPT = booleanPreferencesKey("has_shown_first_jubilee_prompt")`), `MilestoneAutoNamingManager.kt`
- **Rationale**: To eliminate review spam and maintain a focused user experience, celebration and review prompting must occur strictly once in the app lifetime.
- **Description**:
  - **REQ-REV-004.1** (*Persistent Prompt Flag Default*): `SettingsDataStore` SHALL maintain the persisted boolean preference `has_shown_first_jubilee_prompt`, defaulting to `false`.
  - **REQ-REV-004.2** (*Flag Latch on First Display*): When the first celebration dialog is displayed, the system SHALL persist `has_shown_first_jubilee_prompt = true`.
  - **REQ-REV-004.3** (*Milestone Naming Continuity*): For all subsequent milestone events (e.g., 250, 500, or when a second sport hits 100), the system SHALL apply milestone auto-naming (`REQ-REV-002`).
  - **REQ-REV-004.4** (*Subsequent Dialog Suppression*): For all subsequent milestone events after the first prompt is shown, the system SHALL NOT display the celebration or review dialog again.

### REQ-REV-005: Diagnostic Jubilee Dialog Debug Preview Trigger [Verified]
- **Tests**: `TST-REV-006`
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `SupporterDebugSection.kt`, `BuildConfig.DEBUG`
- **Rationale**: On-device verification and sprint review testing of the celebration dialog must be accessible without manually completing 100 workouts.
- **Description**:
  - **REQ-REV-005.1** (*Debug Preview Control*): In `SupporterDebugSection.kt`, strictly gated to debug builds, the UI SHALL provide a `"Preview First-Jubilee Dialog"` button.
  - **REQ-REV-005.2** (*Non-Mutating Preview Display*): Tapping the preview button SHALL display `FirstJubileeCelebrationDialog` with mock milestone data without mutating `SettingsDataStore.has_shown_first_jubilee_prompt`.

---

## 2. Workout Detail Map Snapshot Sharing & Gesture Isolation
*Stable horizontal pager snapshot capture, offscreen header recording without hit-test/TalkBack overlap, and isolated floating map controls.*

### REQ-REV-006: Map Snapshot Share Pager Stability, Duplicate Header Elimination & Caller State Restoration [Verified]
- **Tests**: `TST-REV-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutDetailTabbedContent.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `WorkoutSummariesTabbedScreen.kt` (`LaunchedEffect`, `GraphicsLayer`, `Dispatchers.Main.immediate`, `Dispatchers.Default`, `Dispatchers.IO`, `NonCancellable`, `rememberCoroutineScope`)
- **Rationale**: Triggering 'Karten- & Analyse-Snapshot' in `WorkoutShareBottomSheet` must execute without freezing the `HorizontalPager` at 50%, rendering duplicate visible headers under the tab row, stranding the athlete on the wrong tab or screen after sharing, crashing the UI thread during offscreen bitmap rasterization, or emitting false failure toasts when `ChooserActivity` opens.
- **Description**:
  - **REQ-REV-006.1** (*Pager Scroll Key Stability*): `WorkoutDetailTabbedContent` SHALL NOT re-key the programmatic snapshot tab-switch effect on `pagerState.currentPage` (`Rule 80`).
  - **REQ-REV-006.2** (*Instant Snapshot Tab Jump*): Programmatic navigation for `pendingAutoShare` SHALL use `pagerState.scrollToPage(mapTabIndex)` without intermediate animation frames so the pager coroutine is never cancelled mid-animation.
  - **REQ-REV-006.3.1** (*Origin Tab Restoration*): In `WorkoutDetailTabbedContent`, initiating an automated snapshot share SHALL capture `originPageIndex = pagerState.currentPage` and scroll back to `originPageIndex` upon `onSnapshotComplete`.
  - **REQ-REV-006.3.2** (*Caller List Dismissal*): When opened with `initialAutoShareSnapshot = true` from workout list containers (`WorkoutSummariesTabbedScreen`, `WorkoutSummariesListFragment`, `WorkoutClustersScreen`), `onSnapshotComplete` SHALL propagate via `TrackOnMapScreen` to dismiss the detail screen back to the origin list view.
  - **REQ-REV-006.4.1** (*Offscreen Header Suppression*): When `MapDetailLayout` is invoked with `showHeader == false`, it SHALL record `header()` offscreen without rendering a second visible `WorkoutHeader` below the tab row (`WorkoutDetailTabbedContent` passing `showHeader = false`).
  - **REQ-REV-006.4.2** (*Standalone & Composite Bitmap Fidelity*): When `showHeader == false`, the recorded offscreen header layer SHALL still produce a full-fidelity software bitmap for `combineWorkoutAndShare`, while standalone invocations with `showHeader == true` retain 100% visual layout parity.
  - **REQ-REV-006.5.1** (*UI-Thread Layer Rasterization*): In `MapDetailLayout`, converting `headerLayer`, `elevationLayer`, and `analyticsLayer` to Android bitmaps inside `onSnapshotReady` SHALL execute on the main UI thread to prevent multithreaded snapshot-state violations.
  - **REQ-REV-006.5.2** (*Background Bitmap Stitching*): Downstream multi-bitmap composition, canvas assembly, and file persistence (`combineWorkoutAndShare`) SHALL execute off the main UI thread on background workers.
  - **REQ-REV-006.5.3** (*Guaranteed Sharing State Cleanup*): `onSnapshotReady` SHALL guarantee that `isSharing = false` and `onSnapshotComplete?.invoke()` execute in all completion and failure paths so sharing state never sticks permanently.
  - **REQ-REV-006.5.4** (*Non-Cancellable Share Sheet Dispatch*): In `MapDetailLayout`, `executeSnapshotCaptureAndShare` SHALL execute `shareAction` in a non-cancellable completion scope during system share sheet (`ChooserActivity`) presentation.
  - **REQ-REV-006.5.5** (*Scope Unmount Cancellation Isolation*): Coroutine cancellation exceptions (including scope disposal when the composable leaves composition) SHALL be ignored without showing a failure toast (`R.string.error_sharing_failed`), while still running final cleanup (`isSharing = false` and `onSnapshotComplete?.invoke()`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-REV-006` (`ATT-6322`), targeting `MapDetailLayout.kt`.
2. *Historical Origin & Commit Trace*: Commit `5248ddab8` (`ATT-1890`) introduced `withContext(Dispatchers.Default)` around `toImageBitmap()`; `4fb53a57` (`ATT-6322`) introduced offscreen header measurement; `1047d39e` (`ATT-6685`) added `try-catch-finally`; `ATT-7316` fixed `ForgottenCoroutineScopeException` handling.
3. *Root Reason for Existing Formulation*: Compose layer tree reads require execution on the main Compose owner's UI thread while heavy bitmap stitching belongs in background threads.
4. *Preservation of Core Invariants*: Background `combineWorkoutAndShare`, visual snapshot fidelity, offscreen header recording, genuine error toast reporting, and sharing sheet triggers remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `WorkoutDetailTabbedContent` active with `showHeader = false` or bottom sheet snapshot share active, *When* the user triggers *Karten- & Analyse-Snapshot* and the system share sheet causes the composable scope to leave composition, *Then* `headerLayer`, `elevationLayer`, and `analyticsLayer` rasterization executes on the UI thread, `shareAction` completes cleanly, cancellation is ignored without an error toast, and `isSharing` resets to `false`.

### REQ-REV-015: On-Demand Non-Interactive Offscreen Snapshot Header & Frame-Synchronized Layer Capture in `MapDetailLayout` [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-016`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayout.kt` (`GraphicsLayer`, `.clearAndSetSemantics {}`, `PointerEventPass.Initial`, `withFrameNanos`)
- **Rationale**: Composing `header()` inside the `.zIndex(1f)` upper `Column` at `(0, 0)` when `showHeader == false` left invisible clickable nodes and TalkBack semantics overlapping `Sichtbare Diagramme` and the `Tempo` multi-source layers icon in tabbed `Übersicht` (`ATT-9168`, Parent Epic `ATT-68`, refining `REQ-REV-006.3`–`.4` and `REQ-PER-029`).
- **Description**:
  - **REQ-REV-015.1.1** (*Idle Offscreen Header Omission*): When `showHeader == false` and `!isSharing && !externalSnapshotTrigger`, `MapDetailLayout` SHALL NOT compose or place `header()` (`snapshotHeader`), preventing invisible pointer interception or duplicate `WorkoutHeader` accessibility nodes over top-viewport controls.
  - **REQ-REV-015.1.2** (*Non-Interactive Off-Viewport Capture Container*): When `showHeader == false` and `(isSharing || externalSnapshotTrigger)` is `true`, `MapDetailLayout` SHALL compose `header()` outside the foreground upper column inside an off-viewport behind-foreground container (`placeable.place(0, -placeable.height - 10_000)`) stripped of accessibility semantics and consuming initial pointer events so it stays non-interactive and invisible to accessibility while recording `headerLayer`.
  - **REQ-REV-015.2.1** (*Draw-Pass Synchronized Header Recording*): When sharing is triggered with `showHeader == false`, `MapDetailLayout` SHALL synchronize snapshot capture with the Compose draw pass (`isHeaderLayerRecorded` / `withFrameNanos`) before capturing `ATrainingTrackerMap` and `headerLayer` so `headerLayer` has positive dimensions and renders the full `WorkoutHeader`.
  - **REQ-REV-015.2.2** (*Standalone Layout & Share Dispatch Preservation*): Standalone `MapDetailLayout(showHeader = true)` visual layout and `REQ-REV-006.5` UI-thread rasterization with non-cancellable share dispatching SHALL remain preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-REV-015`, refining `REQ-REV-006` (`REQ-REV-006.3`–`.4`) and `REQ-PER-029`; targets `MapDetailLayout.kt`.
2. *Historical Origin & Commit Trace*: `4fb53a57` (`ATT-6322`), `d4e6cd52` (`ATT-6685`), `3652c31c` (`ATT-8080`).
3. *Root Reason for Existing Formulation*: Offscreen `headerLayer` recording placed invisible `header()` bounds at `(0, 0)` over top-viewport controls.
4. *Preservation of Core Invariants*: Full `WorkoutHeader` snapshot bitmap, standalone `showHeader = true` parity, and `MapDetailLayout.kt <= 1,500` LoC (`1,062` baseline) remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MapDetailLayout(showHeader = false)` idle with `Sichtbare Diagramme` and `Tempo` layers controls at the top of the viewport, *When* rendered and tapped, *Then* `snapshotHeader` is not composed, zero duplicate `WorkoutHeader` semantics nodes exist, and both controls respond reliably.
• *Given* Share Snapshot triggered with `showHeader = false`, *When* `headerLayer` records and `executeSnapshotCaptureAndShare()` captures bitmaps, *Then* `snapshotHeader` renders off-viewport without blocking foreground touches or polluting TalkBack and produces a non-null `header` bitmap.

**Invariants**: `MapDetailLayout.kt <= 1,500` LoC; `0` `src/main` reads in tests; `Localization Parity: N/A - no new or modified UI strings`.

### REQ-REV-016: Isolated Floating Map Controls Gesture Handling & Hoisted `TrackLayersMenuButton` in `MapDetailLayout` / `TrackOnMapScreen` [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-017`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/ui/map/MapDetailLayout.kt`, `app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/TrackOnMapScreen.kt` (`AndroidView`, `PointerEventPass.Initial`, `.zIndex(1f)`)
- **Rationale**: Wrapping both `ATrainingTrackerMap` and `FLOATING CONTROLS` inside `onInteractiveCanvasTouch(true)` coupled taps on the round map **Layers** button to mid-gesture `HorizontalPager(userScrollEnabled)` flips, while `TrackOnMapScreen.kt` duplicated the inline `showTrackMenu` / `DropdownMenu` block without `testTag`s (`ATT-9067`, Parent Epic `ATT-68`).
- **Description**:
  - **REQ-REV-016.1.1** (*Map Canvas Touch Detector Scoping*): In `MapDetailLayout.kt` (`mapBox`), the `onInteractiveCanvasTouch(true)` pointer detector SHALL wrap strictly `ATrainingTrackerMap`, excluding the sibling `FLOATING CONTROLS` container (`overlay()` and `topEndActions`).
  - **REQ-REV-016.1.2** (*Floating Controls Z-Order & Touch Isolation*): The `FLOATING CONTROLS` container SHALL sit above the embedded native map view in Z-order and emit `onInteractiveCanvasTouch(false)` on initial pointer arrival (when `onInteractiveCanvasTouch != null`) so tapping the Layers or Share button never toggles `isTouchingInteractiveCanvas` mid-gesture.
  - **REQ-REV-016.2** (*Hoisted `TrackLayersMenuButton` & Testability*): `TrackOnMapScreen.kt` SHALL consolidate the duplicated `mapTopEndActions` / `topEndActions` Layers `Surface` + `DropdownMenu` block into a single reusable `TrackLayersMenuButton` composable with `testTag`s (`track_layers_button`, `track_layers_menu`, `track_layers_item_<TrackType.name>`), hoisted `showTrackMenu`, preserved `controlsTopOffsetDp` (`REQ-UI-491`), `44.dp` `CircleShape` overlay styling (`REQ-UI-500.5`), `TrackType.entries` (`BEST`, `GPS`, `FUSED`, `ATT_FUSED`), and `enabledTrackTypes` persistence (`REQ-MAP-013`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new `REQ-REV-016`, complementing `REQ-UI-491`, `REQ-UI-500.5`, `REQ-MAP-013`, and `REQ-REV-015`; targets `MapDetailLayout.kt` and `TrackOnMapScreen.kt`.
2. *Historical Origin & Commit Trace*: `b185d9b1` (`ATT-6214`), `3652c31c` (`ATT-8080`), `ba5e86e4` (`ATT-9168`).
3. *Root Reason for Existing Formulation*: Outer container touch detection covered `FLOATING CONTROLS`, and `TrackOnMapScreen` duplicated inline `showTrackMenu` lambdas without `testTag`s.
4. *Preservation of Core Invariants*: Map-canvas panning outside the `32.dp` edge gutter, `controlsTopOffsetDp`, `44.dp` `CircleShape`, `REQ-MAP-013`, and `REQ-REV-015` remain intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `WorkoutDetailTabbedContent` hosting `MapDetailLayout(showMap = true)` with `onInteractiveCanvasTouch` wired and `TrackLayersMenuButton` in `topEndActions`, *When* tapping `track_layers_button` at `Alignment.TopEnd`, *Then* `onInteractiveCanvasTouch(true)` is not emitted and `FLOATING CONTROLS` receives the click above the map view.
• *Given* `TrackOnMapScreen` with `showTechnicalTracks = true`, *When* `track_layers_button` is tapped, *Then* `track_layers_menu` opens displaying `TrackType.entries` and tapping `track_layers_item_<TYPE>` invokes `onToggleTrackType(type)`.

**Invariants**: `MapDetailLayout.kt <= 1,500` LoC; `TrackOnMapScreen.kt <= 1,500` LoC; `0` `src/main` reads in tests; `Localization Parity: N/A - no new or modified UI strings`.

---

## 3. Workout Classification, Edit Screen & Cloud Sync Controls
*Equal-width routine vs. special distinction classification tiles, prominent Epic header badges, list filtering, and single-trigger Health Connect opt-out honoring.*

### REQ-REV-013: EditWorkout Equal-Width Workout Classification Tiles, Grouped Cloud Sync Card & Concise Indoor Localization [Verified]
- **Tests**: `TST-REV-014`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Implementation**: `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`, `res/values*/strings.xml` (`Modifier.weight`, `Modifier.toggleable`, `Row(Modifier.fillMaxWidth())`)
- **Rationale**: Replacing loose tag checkboxes with equal-width icon-assisted toggle tiles (`Commute`, `Indoor`, `Race`), grouping cloud sync toggles (`Strava`, `Health Connect`) into a distinct card with official brand assets, and standardizing concise `"Indoor"` localization establishes ergonomic, brand-consistent workout editing.
- **Description**:
  - **REQ-REV-013.1.1** (*Single-Row Classification Tiles Layout*): `EditWorkoutScreen.kt` SHALL render `Commute`, `Indoor`, and `Race` tags in a single equal-width spaced row beneath the Sport and Equipment selectors with `RoundedCornerShape(8.dp)` and minimum `42.dp` touch height.
  - **REQ-REV-013.1.2** (*Accessible Full-Surface Tag Toggling*): Each classification tile SHALL provide full-surface toggle interaction with checkbox accessibility semantics.
  - **REQ-REV-013.1.3** (*Commute Tile Icon & Label*): The `Commute` tile SHALL display `R.string.commute` with a leading bike/commute icon (`Icons.Default.Commute` or `DirectionsBike`).
  - **REQ-REV-013.1.4** (*Indoor Tile Icon & Concise Label*): The `Indoor` tile SHALL display concise `R.string.indoor_short` with a leading home/gym icon (`Icons.Default.Home` or `FitnessCenter`).
  - **REQ-REV-013.1.5** (*Race Tile Styling*): The `Race` tile SHALL display `R.string.race` with `Icons.Filled.EmojiEvents` and render with `tertiaryContainer` / `tertiary` active accent matching `WorkoutHeader.kt`.
  - **REQ-REV-013.1.6** (*Commute & Indoor Mutual Exclusion*): `EditWorkoutViewModel` SHALL enforce mutual exclusivity between `Commute` and `Indoor` while allowing `Race` to combine freely with either.
  - **REQ-REV-013.2.1** (*Grouped Cloud Sync Card*): When Strava upload (`TrainingApplication.uploadToCommunity(FileFormat.STRAVA)`) and/or Health Connect sync (`isHealthConnectAvailable`) is enabled, `EditWorkoutScreen.kt` SHALL group them inside a dedicated outlined card (`RoundedCornerShape(10.dp)`) with full-row toggleable surfaces and compact trailing indicators (`Checkbox` or `Switch`).
  - **REQ-REV-013.2.2** (*Strava Brand Icon & Disabled State*): The Strava sync row SHALL render `R.drawable.logo_square_strava` with `Color.Unspecified` tint and appear disabled at `0.38f` alpha when `stravaMappingAvailable == false`.
  - **REQ-REV-013.2.3** (*Health Connect Brand Icon*): The Health Connect sync row SHALL render `R.drawable.ic_health_connect` with `Color.Unspecified` tint rather than a generic heart icon.
  - **REQ-REV-013.3** (*9-Language `indoor_short` Parity*): The string token `indoor_short` SHALL be defined across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) with zero inline emojis.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-239` and supersedes `REQ-UI-497.3`, targeting `EditWorkoutScreen.kt` and `EditWorkoutViewModel.kt`.
2. *Historical Origin & Commit Trace*: `REQ-UI-239` in `ATT-2029`; `REQ-UI-497.3` in `5d17fba6` (`ATT-5838`); refactored in `ATT-7517`.
3. *Root Reason for Existing Formulation*: Loose checkboxes lacked clear visual separation between workout classification and third-party cloud sync toggles.
4. *Preservation of Core Invariants*: `WorkoutData` integrity, `Commute`/`Trainer`/`Race` persistence, Strava disabled state, and Health Connect manual sync dispatch remain preserved.

**Acceptance Criteria**:
• *Given* `EditWorkoutScreen` opened for any workout, *When* inspecting classification controls below Equipment, *Then* `Commute`, `Indoor`, and `Race` render on one row as 3 equal-width tiles with min height `42.dp`, mutual exclusion between `Commute` and `Indoor`, and free `Race` combination.
• *Given* Strava or Health Connect is available, *When* inspecting cloud sync controls, *Then* they render inside an outlined card with official brand drawables and full-row toggle targets.
• *Given* `TranslationParityTest`, *When* evaluating `indoor_short`, *Then* all 9 locales resolve cleanly.

### REQ-REV-014: EditWorkout Per-Workout Health Connect Sync Honor & Deduplication [Verified]
- **Tests**: `TST-REV-015`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutData.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`, `WorkoutRepository.kt`, `ExportManager.java`
- **Rationale**: Evaluating only global `TrainingApplication.syncToHealthConnect()` inside `ExportManager.exportWorkout()` while `EditWorkoutScreen` also triggered `HealthConnectManager.syncWorkoutAsync()` caused duplicate syncs and ignored per-workout opt-out.
- **Description**:
  - **REQ-REV-014.1.1** (*Per-Workout Health Connect Flag*): `WorkoutData` SHALL include a nullable `syncToHealthConnect: Boolean? = null` property.
  - **REQ-REV-014.1.2** (*ViewModel Initialization & Mutation*): `EditWorkoutViewModel` SHALL initialize `syncToHealthConnect` on `WorkoutData` from `TrainingApplication.syncToHealthConnect()` and expose `updateSyncToHealthConnect(isChecked: Boolean)`.
  - **REQ-REV-014.2.1** (*Edit Screen Checkbox Binding*): `EditWorkoutScreen.kt` SHALL bind the Health Connect sync checkbox to `workoutData?.syncToHealthConnect ?: TrainingApplication.syncToHealthConnect()` and invoke `viewModel.updateSyncToHealthConnect(it)` on toggle.
  - **REQ-REV-014.2.2** (*Single-Path Save Delegation*): `EditWorkoutDialog.onSave` SHALL NOT invoke `HealthConnectManager.syncWorkoutAsync()` directly, delegating all export and sync execution exclusively to `viewModel.saveChanges()`.
  - **REQ-REV-014.3.1** (*Per-Workout Opt-Out Honor*): When `workoutData.getSyncToHealthConnect()` is `false`, `ExportManager.exportWorkout(WorkoutData)` SHALL NOT trigger Health Connect synchronization regardless of global `TrainingApplication.syncToHealthConnect()`.
  - **REQ-REV-014.3.2** (*Single Explicit Sync Trigger*): When `workoutData.getSyncToHealthConnect()` is `true`, `ExportManager.exportWorkout(WorkoutData)` SHALL trigger Health Connect synchronization exactly once via `HealthConnectManager.syncWorkoutAsync(mContext, workoutData, true)`.
  - **REQ-REV-014.3.3** (*Null Fallback Parity*): When `workoutData.getSyncToHealthConnect()` is `null`, `ExportManager.exportWorkout(WorkoutData)` SHALL fall back to evaluating `TrainingApplication.syncToHealthConnect()`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-REV-013.2` and `REQ-SET-103`, targeting `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`, `WorkoutRepository.kt`, and `ExportManager.java`.
2. *Historical Origin & Commit Trace*: `REQ-REV-013` in `ATT-7517`; `REQ-SET-103` in `ATT-3052`.
3. *Root Reason for Existing Formulation*: Duplicate manual sync dispatch in `EditWorkoutScreen.onSave` ran concurrently with `ExportManager.exportWorkout()`.
4. *Preservation of Core Invariants*: Automated tracking export, crop export, lap editing, Strava exclusion, and global preference defaults remain preserved.

**Acceptance Criteria**:
• *Given* global Health Connect sync enabled, *When* unchecking `Zu Health Connect synchronisieren` and tapping Save, *Then* `ExportManager.exportWorkout` does not trigger Health Connect sync; when checked, `HealthConnectManager.syncWorkoutAsync` runs once.
• *Given* background export with `workoutData.syncToHealthConnect == null`, *When* `ExportManager.exportWorkout` runs, *Then* it follows global `TrainingApplication.syncToHealthConnect()`.

### REQ-REV-018: Two-Tier Workout Classification UI (Routine vs Special), Prominent Epic Header Badge & Epic Workout Filter (`ATT-9022`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-019`
- **System Requirement(s)**: Derived (SW-only) — Post-workout classification UI, header visibility, and list filtering.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `Color.kt`, `EditWorkoutScreen.kt`, `WorkoutHeaderData.kt`, `WorkoutData.kt`, `WorkoutHeader.kt`, `WorkoutFilterCriteria.kt`, `WorkoutFilterBottomSheet.kt`, `ActiveFilterChipsRow.kt`, `strings_workout_details.xml`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Grouping routine tags (`Commute`, `Indoor`) identically with memorable efforts (`Race`, `Epic`) obscured workout hierarchy and left the persisted `epic` flag (`REQ-DAT-050` / `ATT-9021`) inaccessible in Edit Workout, Workout Headers, and Workout List filtering (`ATT-9022`).
- **Description**:
  - **REQ-REV-018.1** (*Two-Tier Classification UI in `EditWorkoutScreen`*): `EditWorkoutScreen` SHALL organize classification tags into a calm **Routine Context** tier (`Commute` and `Indoor`, preserving mutual exclusion via `updateIsCommute` / `updateIsTrainer`) and an elevated **Special Distinction** tier (`Race` with `tertiaryContainer`/`tertiary` accent and `Epic` with `Icons.Filled.AutoAwesome` + `TTColor.resolveEpicBadgeColors`, independently toggleable via `updateIsRace` / `updateIsEpic`).
  - **REQ-REV-018.2.1** (*`WorkoutHeaderData` Epic Mapping*): `WorkoutHeaderData` SHALL map `epic: Boolean = false` from `WorkoutData.epic`.
  - **REQ-REV-018.2.2** (*Prominent `Epic` Badge in `WorkoutHeader`*): When `data.epic == true`, `WorkoutHeader` SHALL render a prominent `Epic` badge (`Icons.Filled.AutoAwesome` + `R.string.epic_badge` + `TTColor.resolveEpicBadgeColors`) alongside any `Race` badge in both list summaries and detail headers while keeping `Commute` and `Indoor` subtle muted secondary text.
  - **REQ-REV-018.3.1** (*`Epic` Filter Criteria & JSON Round-Trip*): `WorkoutFilterCriteria` SHALL include `val isEpic: Boolean? = null` participating in `activeFilterCount`, `matches(workout)`, `toJson()`, and `fromJson()` with backward-compatible omission when `null`.
  - **REQ-REV-018.3.2** (*`Epic` Filter Sheet Chip*): `WorkoutFilterBottomSheet` SHALL expose an `Epic` `FilterChip` (`R.string.filter_epic_only`).
  - **REQ-REV-018.3.3** (*Active Removable `Epic` Filter Chip*): `ActiveFilterChipsRow` SHALL render a removable active `Epic` chip clearing `isEpic = null` on tap.
  - **REQ-REV-018.4** (*Centralized Theme Tokens & 9-Language Parity*): All `Epic` Light/Dark/AMOLED colors SHALL reside in `Color.kt` (`TTColor`), keeping all 5 new strings (`epic`, `epic_badge`, `filter_epic_only`, `workout_classification_routine_header`, `workout_classification_special_header`) at 100% 9-locale parity in `values*/strings_workout_details.xml`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `EditWorkoutScreen`, *When* viewing and toggling classification tags, *Then* `Commute`/`Indoor` appear as calm mutually-exclusive routine tags while `Race`/`Epic` appear as elevated independent special tags.
• *Given* a workout with `epic = true`, *When* rendered in `WorkoutHeader`, *Then* a prominent `Epic` badge renders alongside any `Race` badge while `Commute`/`Indoor` stay subtle secondary text.
• *Given* the `Epic` filter chip applied, *When* viewing the workouts list and round-tripping filter criteria JSON, *Then* only `epic == true` workouts match, an active removable `Epic` chip renders, and JSON preserves `isEpic`.

**Invariants**: Preserves `EditWorkoutClassificationLayoutContractTest`, `Commute`/`Indoor` mutual exclusion, `WorkoutHeaderRaceBadgeVisualContractTest`, `WorkoutFilterCriteriaRaceTest`, `ThemeColorCentralizationAuditTest`, and `TranslationParityTest`.

---

## 4. Races & Epics Showcase, Manual Race Entry, Triathlon Splits & History Trends
*Dedicated Races & Epics destination, official result & photo strips, manual standalone/linked race CRUD, Triathlon distance/split support, and multi-season performance/placement charts.*

### REQ-REV-019: Dedicated Showcase Views for Race and Epic Workouts (`ATT-9023`, refined `ATT-9843`, `ATT-10736`, `ATT-10737`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-020`
- **System Requirement(s)**: Derived (SW-only) — Dedicated post-workout showcase views and milestone navigation.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `ids.xml`, `ic_races_epics.xml`, `NavRoutes.kt`, `AppNavigationDrawer.kt`, `ATrainingTrackerApp.kt`, `Color.kt`, `WorkoutPhotoManager.kt`, `WorkoutRepository.kt`, `MilestoneModels.kt`, `RacesAndEpicsViewModel.kt`, `MilestoneShowcaseComponents.kt`, `MilestoneTrophyComponents.kt`, `RacesAndEpicsScreen.kt`, `strings_workout_details.xml`, `strings_race_history.xml`, `docs/architecture.md` (`Dispatchers.IO`, `HorizontalPager`)
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`, `values*/strings_race_history.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Separating `Race` and `Epic` milestones from daily chronological workout logs celebrates official race results, podium finishes, and workout photos on trophy-grade showcase cards with a cohesive color palette, consistent 2×2 metric ordering, smart Hall-of-Fame metrics, and story-forward Epic framing while providing an extensible **Races** tab hook for Race History Evaluation (`ATT-9027`, `ATT-10737`).
- **Description**:
  - **REQ-REV-019.1.1** (*Navigation Drawer Entry*): `AppNavigationDrawer` SHALL expose `R.id.drawer_races_epics` (*Races & Epics*) under `drawer__training` (monochrome `ic_races_epics`, `tintIcon = true`, 5th item directly below `drawer_athlete_profile`) mapped bidirectionally to `NavRoutes.RACES_EPICS` in `ATrainingTrackerApp`.
  - **REQ-REV-019.1.2** (*Dual-Tab Race & Epic Filtering*): `RacesAndEpicsScreen` SHALL present **Races** (`race == true`) and **Epic Workouts** (`epic == true`) tabs ordered newest-first, showing dual-tagged workouts in both tabs while excluding routine commutes and indoor-only workouts.
  - **REQ-REV-019.2.1** (*Extensible `Races` Tab Slot*): `RacesAndEpicsViewModel` (backed strictly by `WorkoutRepository` with zero direct SQLite calls) SHALL expose `selectedTab`, `racesSubView`, `selectedListSport`, and reactive `uiState`, while `RacesTabContent` exposes `racesHeaderExtensionSlot` and `racesSubViewContent` for plugging in Race History Evaluation (`ATT-9027`).
  - **REQ-REV-019.2.2** (*Back Navigation Tab Retention*): Pressing Back from Workout Details opened from `RacesAndEpicsScreen` SHALL restore the previously active tab.
  - **REQ-REV-019.3.1** (*Smart Hall-of-Fame Summary & Trophy Cards*): Each tab SHALL render a harmonized `MilestoneHallOfFameCard` (omitting misleading `Ascent` on **Races** whenever ascent is zero or more than half of active races lack elevation in favor of compact discipline breakdown chips scoped to the active sport filter) followed by trophy-grade `MilestoneWorkoutCard`s with unified 2×2 metric ordering (`Distance | Active Time`, `Pace/Speed | Ascent/NP`), zero redundant tab-duplicate badges (`Race` omitted on **Races**, `Epic` omitted on **Epics**), lightweight muted integrated notes without a nested box (`2`-line excerpt on Epics, `3`-line on Races), and resolved linked `RaceResult` sport icon/label and non-blank `eventName` title.
  - **REQ-REV-019.3.2** (*Workout Detail Drill-Down*): Tapping any showcase card or route preview SHALL open the full `TrackOnMapScreen` Workout Detail view.
  - **REQ-REV-019.4** (*Empty States, Theme Parity & 9-Locale Strings*): When zero Races or zero Epic workouts exist, each tab SHALL render a localized `MilestoneEmptyState` (`EmptyStatePlaceholder`), harmonize AppBar, segmented control, filter chips, Hall-of-Fame card, and card accents using centralized Material 3 / `TTColor` tokens (`0` inline hex colors) with bottom navigation-bar insets (`Rule 41`), and maintain 100% 9-locale parity with zero inline emojis (`ATT-5400`).
  - **REQ-REV-019.5.1** (*Trophy Hero Official Result Block*): When a Race workout links to a `RaceResult` with displayable attributes, `MilestoneWorkoutCard` SHALL render a clean integrated Official Result block promoting Official Finish Time to a bold tabular-numeral (`tnum`) `titleLarge` hero alongside official distance, structured compact Triathlon splits, overall rank/top percentile, `#1–#3` podium-accented age-group pill (`TTColor.podiumBadgeColors`), localized gender placement pill (German `"M/W"`), and optional bib badge, omitting the block cleanly when absent.
  - **REQ-REV-019.5.2** (*Hall-of-Fame Podium & Top-10% Summary*): `MilestoneHallOfFameCard` on the **Races** tab SHALL display official Podiums and Top-10% summary indicators whenever qualifying official placements exist within the active sport scope, omitting them cleanly otherwise.
  - **REQ-REV-019.6.1** (*Off-Main-Thread Batched Photo Loading*): `RacesAndEpicsViewModel` SHALL load attached workout photos for displayed Race/Epic workouts off the main UI thread via a single batched query (`WorkoutRepository.getWorkoutPhotosForWorkouts` -> `WorkoutPhotoManager.getPhotosForWorkouts`) with zero N+1 queries.
  - **REQ-REV-019.6.2** (*Story-Forward Hero Framing & Showcase Photo Strip*): Whenever `>= 1` photos exist for a Race or Epic workout, `MilestoneWorkoutCard` SHALL render an edge-rounded horizontal thumbnail strip (elevated landscape story framing on **Epics** alongside prominent hero map framing, tapping opens Workout Detail), omitting the strip completely when `0` photos exist.

**Acceptance Criteria (Given-When-Then)**:
• *Given* workouts tagged `Race`, `Epic`, both, and routine `Commute`/`Indoor`, *When* selecting **Races & Epics**, *Then* **Races** shows `race == true` without redundant `Race` badges, **Epic Workouts** shows `epic == true` without redundant `Epic` badges, and routine workouts are excluded.
• *Given* a Race workout linked to a `RaceResult` and/or attached photos, *When* viewing its showcase card, *Then* the tabular-numeral `titleLarge` Official Finish Time hero, structured splits, integrated muted notes (no nested box), and thumbnail strip render cleanly while absent results/photos leave zero empty placeholders.
• *Given* Light, Dark, and AMOLED themes and `de` `360dp @ 1.3x` stress locale, *When* browsing cards and drilling down to `TrackOnMapScreen` and back, *Then* harmonized colors, aligned 2×2 metrics, smart Hall-of-Fame summary, and active tab restoration work cleanly.

**Invariants**: Preserves `AthleteProfileContractAndLocalizationTest`, `AppNavigationDrawerTest`, `NavigationDrawerAndDialogContractTest`, `AndroidViewModelReflectionContractTest`, `ThemeColorCentralizationAuditTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest` (zero UI DB callers, all files `<= 1,500` LoC), and `HorizontalPager` `beyondViewportPageCount = 0`.

### REQ-REV-020: Race History Evaluation View with Official Time, Pace, and Placement Trends (`ATT-9027`, refined `ATT-10736`, `ATT-10737`, `ATT-10738`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-021`
- **System Requirement(s)**: Derived (SW-only) — Post-workout race history evaluation view and multi-season trend visualization.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MilestoneModels.kt`, `RacesAndEpicsViewModel.kt`, `RacesAndEpicsScreen.kt`, `RaceHistoryChartMath.kt`, `RaceHistoryEvaluator.kt`, `RaceHistoryChartComponents.kt`, `RaceHistoryCharts.kt`, `RaceHistoryEvaluationView.kt`, `values*/strings_race_history.xml`, `docs/architecture.md` (`Dispatchers.IO`, `HorizontalPager`)
- **Localization Parity**: All 9 locales (`values*/strings_race_history.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Mounting a **History & Trends** view directly inside the **Races** tab lets athletes track official finish time PRs, pace/speed progression across custom distances, multi-year timeline milestones, and overall/age-group competitiveness trends over years with active-sport-aligned totals and zero dead `0`-podium columns (`ATT-9027`, `ATT-10737`, `ATT-10738`).
- **Description**:
  - **REQ-REV-020.1.1** (*Races Tab Sub-View Switcher & Async Data Load*): `RacesAndEpicsScreen` (`RacesTabContent`) SHALL mount a harmonized Material 3 `SingleChoiceSegmentedButtonRow` (`List` | `History & Trends`) inside `racesHeaderExtensionSlot` backed by `RacesAndEpicsViewModel` loading `WorkoutRepository.getAllRaceResults()` off the main UI thread (excluding unflagged linked workouts while supporting standalone `workoutId == null` historical records).
  - **REQ-REV-020.1.2** (*Pure-JVM Grouping & Sport-Scoped Career Race Summary*): `RaceHistoryEvaluator` SHALL group active races by Sport Type (`Run`, `Bike`, `Triathlon`, `Other` far-right) and Official Distance Category (`5K`, `10K`, `Half Marathon`, `Marathon`, `40K_TT`/`100K`/`150K`/`200K`, Triathlon presets, `Custom`), compute unit-aware pace/speed, PR flags, best overall/age-group placements, distinct seasons, and podium counts scoped to the selected sport, and render `RaceCareerSummaryCard` omitting `Overall Podiums` / `Age-Group Podiums` columns whenever their count is `0` in favor of best finish / season highlights.
  - **REQ-REV-020.2.1** (*Standard vs. Custom Distance Progression Plotting*): `RacePerformanceTrendChartCard` SHALL plot chronological official finish time with Gold PR callout highlight (`TTColor.Gold`) for standard presets and chronological official pace/speed (never raw total finish time) for `Custom` distances alongside an optional custom-distance filter row when `>= 2` custom lengths exist.
  - **REQ-REV-020.2.2** (*Chart Orientation, Adaptive Multi-Year X-Axis Ticks & Outlier Scaling*): The performance progression chart SHALL enforce faster-is-higher Y orientation, IQR outlier-resilient Y-axis clamping (`N >= 4`), explicit Y-axis labels, adaptive non-overlapping `3–5` X-axis year/date ticks (`YYYY` for multi-year spans, `MMM yy` or short day-month for single-season spans) with subtle vertical gridlines guaranteed free of overlap at `360.dp @ 1.3x` (`Design Guidelines §2.6`), and empty/single-race states.
  - **REQ-REV-020.3.1** (*Placement & Percentile Trend Chart*): `RacePlacementTrendChartCard` SHALL plot both Overall and Age-Group placement progression with a segmented toggle between **Top %** (gracefully omitting missing denominators with an omitted-count note) and **Rank #**, automatically defaulting to **Rank #** whenever **Top %** has `< 2` plottable races and **Rank #** has `>= 2` plottable races (while permitting manual override to **Top %** and re-evaluating the smart default on sport/distance/custom-distance filter changes), enforcing better-is-higher Y orientation, per-series outlier-resilient bounds, and the same adaptive non-overlapping `3–5` X-axis year/date ticks with subtle vertical gridlines at `360.dp @ 1.3x`.
  - **REQ-REV-020.3.2** (*Race Entry Workout Drill-Down & Legible Row Layout*): Tapping a race entry or selected chart detail card with a linked `workoutId` SHALL open `TrackOnMapScreen` Workout Detail and restore the active `History & Trends` sub-view on Back, while `EvaluatedRaceEntryCard` displays event titles (up to 2 lines) and full official pace/speed strings without ellipsis truncation on `360.dp @ 1.3x` viewports.
  - **REQ-REV-020.4** (*Theme Parity & 9-Language Localization*): All visuals SHALL use centralized Material 3 / `TTColor` / `TelemetryGraphColor` tokens (`0` inline hex colors outside `Color.kt`) and maintain 100% 9-locale parity across `values*/strings_race_history.xml` with zero inline Unicode emojis (`ATT-5400`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* multiple `10K` or Half Marathon races spanning multiple years (e.g., `2004–2013`), *When* opening **Races & Epics -> Races -> History & Trends** at `360.dp @ 1.3x`, *Then* Official Time Progression and Placement Progression render `3–5` evenly spaced non-overlapping year ticks with subtle vertical gridlines and highlight the fastest entry as `PR`.
• *Given* multi-sport races where `podiumCount == 0`, *When* viewing Career Summary and switching sports, *Then* displayed race totals match the active sport and `0` Podium columns are omitted in favor of best finish / season highlights.
• *Given* races with placements and missing denominators, *When* toggling **Top %** vs. **Rank #** and tapping a linked entry, *Then* trends plot cleanly and tapping opens Workout Detail.

**Invariants**: Preserves `RacesAndEpicsModelsTest`, `RacesAndEpicsUiTest`, `AndroidViewModelReflectionContractTest`, `ThemeColorCentralizationAuditTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest` (zero direct UI SQLite access, files `<= 1,500` LoC, `0` new warnings), and `beyondViewportPageCount = 0`.

### REQ-REV-026: Manual Historical Race Entry, Standalone Race CRUD, Same-Day Workout Overlap Linking & Backup Parity (`ATT-9866`, `ATT-10733`, refined `ATT-10736`, `ATT-10737`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-026`
- **System Requirement(s)**: Derived (SW-only) — Manual historical race entry, standalone race CRUD, list filtering/grouping, and same-day workout overlay.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `RaceResultsSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `RaceResult.kt`, `RaceResultsStore.kt`, `WorkoutRepository.kt`, `StandaloneRaceImportHelper.kt`, `ImportEngine.kt`, `RaceResultFormState.kt`, `DurationInput.kt`, `MilestoneModels.kt`, `MilestoneShowcaseComponents.kt`, `MilestoneTrophyComponents.kt`, `ManualRaceEntryModels.kt`, `ManualRaceEntrySheet.kt`, `SameDayWorkoutOverlapSheet.kt`, `StandaloneRaceCard.kt`, `RacesAndEpicsViewModel.kt`, `RacesAndEpicsScreen.kt`, `RaceHistoryEvaluationView.kt`, `CollapsingTabHeaderScaffold.kt`, `WorkoutTabsScreen.kt`, `values*/strings_race_history.xml` (`Dispatchers.IO`)
- **Localization Parity**: All 9 locales (`values*/strings_race_history.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Athletes often have historical races completed before adopting *aTrainingTracker* or unflagged workouts recorded on the same day. Providing manual standalone/linked race CRUD, numeric segmented `HH:MM:SS` duration entry (`ATT-10733`), clean trophy-grade standalone cards without repetitive `Historical entry` pills, populated sport filters & chronological year dividers in **Races -> List**, subtle scrolled status-bar legibility scrim (`ATT-10737`), and `.attbackup` round-tripping completes the race ledger.
- **Description**:
  - **REQ-REV-026.1.1** (*Races List Add FAB & Clearance*): `RacesAndEpicsScreen` SHALL expose a bottom-right Material 3 `FloatingActionButton` (`Icons.Default.Add`, `primaryContainer`/`onPrimaryContainer`) strictly when **Races -> List** (`MilestoneTab.RACES` & `RacesSubView.LIST`) is active (hidden on **Races -> History & Trends**, hidden on **Epics**, and absent from the collapsing header title row) with `88.dp` bottom list clearance so the final card is never occluded.
  - **REQ-REV-026.1.2** (*Manual Historical Race Entry Bottom Sheet*): Tapping the `+` FAB SHALL open `ManualRaceEntrySheet` capturing required Event Name, Event Date (`DatePickerDialog`), Sport Type (`Run`, `Bike`, `Triathlon`, `Other` far right), sport-specific Official Distance Preset (reconciling incompatible presets to `Custom` on sport switch and preserving legacy Bike edit distances), Official Finish Time via a shared numeric segmented `HH:MM:SS` duration input (supporting 2-digit auto-advance, empty-segment backspace focus return, optional blank hours for `< 1h` durations, smart paste normalization, range `MM`/`SS < 60` and non-zero validation, untouched legacy sub-second preservation, and responsive `360dp @ 1.3x` layout), optional placements/total finishers, Age-Group Category, Bib Number, Results URL, and Notes (`RaceResults.notes` in `WorkoutSummaries.db` v36).
  - **REQ-REV-026.2.1** (*Same-Day Workout Overlap Query*): When saving a newly added manual race for an Event Date, `RacesAndEpicsViewModel` SHALL query `WorkoutRepository` off the main UI thread for workouts on that local calendar day without a conflicting `RaceResult` (prioritizing matching `BSportType`, then unflagged non-race workouts, then chronological order).
  - **REQ-REV-026.2.2** (*Same-Day Overlap Resolution Sheet*): Whenever `>= 1` same-day candidates exist, the UI SHALL present `SameDayWorkoutOverlapSheet` (`Rule 73` full-width stacked actions) allowing either linking the race to a selected workout (`workoutId`, `race = true`, populating blank/default name and blank description without duplicating standalone rows) or saving as a standalone race (`workoutId = null`).
  - **REQ-REV-026.3.1** (*Standalone Chronological Interleaving, Sport Filters & Year Dividers*): Standalone `RaceResult` rows (`workoutId == null`) SHALL appear chronologically interleaved with linked race workouts in **Races -> List** grouped under chronological year dividers (`2014`, `2013`, …) with compact populated sport filter chips (`All` + populated sports in canonical order) that filter cards and update Hall-of-Fame summary context instantaneously, as well as in **Races -> History & Trends**.
  - **REQ-REV-026.3.2** (*Trophy-Grade Standalone Card Edit & Destructive Delete*): `StandaloneRaceCard` SHALL render without a bulky `Historical entry` pill (relying on absence of map and direct Edit/Delete icon actions), expose direct Edit (`ManualRaceEntrySheet`) and Delete (`DeleteConfirmationDialog` per `REQ-UI-2807` backed by `WorkoutRepository.deleteRaceResultById`) actions, and present integrated muted notes without a nested box, while standalone `EvaluatedRaceEntryCard` rows in **History & Trends** consolidate Edit and Delete behind a single compact trailing `⋮` overflow `DropdownMenu`.
  - **REQ-REV-026.3.3** (*`.attbackup` Standalone Round-Trip & Deduplication*): Full `.attbackup` restore and incremental `ImportEngine` merge SHALL round-trip standalone `workout_id IS NULL` rows (including `notes`) with deterministic deduplication and zero duplicate inserts on re-import.
  - **REQ-REV-026.4.1** (*Shared Collapsing Header, Status-Bar Parity & Collapsed Fade Scrim*): `RacesAndEpicsScreen` and `WorkoutTabsScreen` SHALL share `CollapsingTabHeaderScaffold` so the entire `primaryContainer` header including the status-bar area scrolls away on upward drag, returns in 1:1 vertical lockstep on Quick Return, re-expands on tab/sub-view switches, and overlays a subtle translucent `surface`-to-transparent top gradient fade strictly over `WindowInsets.statusBars` height when `appBarOffsetPx < 0` so scrolled card text never clashes illegibly with system status-bar icons across Light, Dark, and AMOLED themes.
  - **REQ-REV-026.4.2** (*Theme Tokens & 9-Locale Race History Parity*): All UI SHALL use Material 3 / `TTColor` tokens (`0` inline hex colors) and maintain 100% 9-locale parity across `values*/strings_race_history.xml` with zero inline Unicode emojis and zero mid-word wrapping (`Rule 8.5`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* **Races & Epics -> Races**, *When* tapping the bottom-right `+` FAB and saving on a date with no same-day workouts, *Then* a standalone `RaceResult` persists, interleaves under its chronological year divider in `List` (without a bulky `Historical entry` pill) and in `History & Trends`, and supports edit/delete; switching to **Epics** hides the FAB.
• *Given* races across multiple sports and years (`2004–2014`), *When* selecting a populated sport chip in **Races -> List**, *Then* year sections and Hall-of-Fame totals filter instantaneously to that sport.
• *Given* upward scrolling on **Races** or **Epics**, *When* `appBarOffsetPx < 0`, *Then* a subtle translucent `surface` top gradient fade protects status-bar legibility without pinning an opaque `primaryContainer` bar and preserves Quick Return.

**Invariants**: Preserves `REQ-DAT-051`, `REQ-WKO-040`, `REQ-REV-019`, `REQ-REV-020`, `REQ-UI-250`, `REQ-UI-2807`, `WorkoutSummariesDatabaseManager.java <= 3,148` LoC, `WorkoutRepository.kt <= 5,117` LoC, milestone/core files `<= 1,500` LoC, `RacesAndEpicsViewModel(Application)` reflection compatibility, `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `AndroidViewModelReflectionContractTest`, and `ArchitectureConformanceContractTest`.

### REQ-REV-027: Triathlon Race Sport Type, Standard Distances & Swim/T1/Bike/T2/Run Split Persistence & UI (`ATT-10032`, `ATT-10733`, refined `ATT-10736`, `ATT-10737`, `ATT-10738`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-027`
- **System Requirement(s)**: Derived (SW-only) — Triathlon race sport category, standard distances, and split presentation.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `RaceResultsSchema.kt`, `WorkoutSummariesDatabaseManager.java`, `RaceResultsStore.kt`, `ImportEngine.kt`, `FitRaceResultCodec.kt`, `RaceResult.kt`, `RaceResultFormState.kt`, `DurationInput.kt`, `TriathlonSplitsComponents.kt`, `TriathlonSplitsDisplayComponents.kt`, `OfficialRaceResultFormCard.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutScreen.kt`, `OfficialRaceResultSummaryCard.kt`, `ManualRaceEntryModels.kt`, `ManualRaceEntrySheet.kt`, `StandaloneRaceCard.kt`, `MilestoneModels.kt`, `MilestoneShowcaseComponents.kt`, `MilestoneTrophyComponents.kt`, `RaceHistoryChartMath.kt`, `RaceHistoryEvaluator.kt`, `RaceHistoryEvaluationView.kt`, `RaceHistoryChartComponents.kt`, `RaceHistoryCharts.kt`, `RacesAndEpicsViewModel.kt`, `bsport_triathlon.xml`, `values*/strings_race_results.xml`, `values*/strings_race_history.xml`
- **Localization Parity**: All 9 locales (`values*/strings_race_results.xml` & `values*/strings_race_history.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Multi-discipline Triathlon competitors need to log Sprint, Olympic, Middle (70.3), Full/Long, and Custom triathlons alongside individual Swim, T1, Bike, T2, and Run splits rendered in a structured compact tabular strip and analyzed via per-discipline trend charts and selected-race callout breakdowns without mutating the bitmask-encoded `BSportType` tracking enum (`ATT-10032`, `ATT-10733`, `ATT-10737`, `ATT-10738`, refining `REQ-DAT-051`, `REQ-WKO-040`, `REQ-REV-020`, `REQ-REV-026`).
- **Description**:
  - **REQ-REV-027.1.1** (*`RaceSportType` & `TriathlonSplits` Domain Model*): `RaceResult.kt` SHALL define `RaceSportType` (`RUN`, `BIKE`, `TRIATHLON`, `OTHER` mapped to `"RUN"`, `"BIKE"`, `"TRIATHLON"`, `"UNKNOWN"` without altering `BSportType`) and immutable `TriathlonSplits` (`swimTimeMs`, `swimDistanceM`, `t1TimeMs`, `bikeTimeMs`, `bikeDistanceM`, `t2TimeMs`, `runTimeMs`, `runDistanceM` — all nullable).
  - **REQ-REV-027.1.2** (*`WorkoutSummaries.db` v37 Split Schema & Migration*): `WorkoutSummariesDbHelper.DB_VERSION` SHALL increment `36 -> 37` adding 8 nullable `RaceResults` split columns (`27` columns total) with 100% `onCreate`/`onUpgrade` parity via idempotent `RaceResultsSchema.migrateToV37(db)`.
  - **REQ-REV-027.1.3** (*Store, `.attbackup` & FIT Split Round-Trip*): `RaceResultsStore`, `ImportEngine` + `StandaloneRaceImportHelper` (linked + standalone restore/merge + v33–v36 hydration), and `FitRaceResultCodec` optional fields `20..28` (keeping non-race/non-triathlon FIT exports byte-identical) SHALL round-trip all 8 split fields and `bSport = "TRIATHLON"`.
  - **REQ-REV-027.2.1** (*Standard Triathlon Distance Presets*): `RaceDistanceCategory` & `RaceDistancePreset` SHALL define `TRI_SPRINT` (`25,750 m`), `TRI_OLYMPIC` (`51,500 m`), `TRI_MIDDLE_70_3` (`113,000 m`), `TRI_FULL` (`226,000 m`), and `CUSTOM`, auto-filling total and leg distances in Metric (`m`/`km`) or Imperial (`yd`/`mi`) while storing exact SI meters.
  - **REQ-REV-027.2.2** (*Triathlon Sport Selector & Collapsible Split Editor*): Both `ManualRaceEntrySheet` and `OfficialRaceResultFormCard` SHALL expose a wrapping 4-chip `RaceSportType` selector (`[Run, Bike, Triathlon, Other]` with `Other` far right per `Design Guidelines §1.2`) and reveal a collapsible `TriathlonSplitsEditorSection` strictly for `TRIATHLON`, capturing optional Swim/T1/Bike/T2/Run split times via the shared numeric segmented `HH:MM:SS` duration input alongside optional leg distances, inline validation, a 1-tap *"Sum splits $\to$ Official Time"* helper updating Official Time (non-blocking on variance), responsive `360dp @ 1.3x` layout, and `"TRIATHLON"` preservation when linking same-day workouts.
  - **REQ-REV-027.3.1** (*Structured Compact Triathlon Split Strip & Linked Triathlon Header*): `TriathlonSplitsDisplayStrip` SHALL render populated Swim, Bike, and Run legs in an aligned structured equal-column tabular-numeral (`tnum`) strip with an optional compact T1/T2 transition sub-row (replacing wrapping individual rounded pills while preserving `TriathlonSplitsTestTags.DISPLAY_STRIP` & `displayPill(legKey)`) across `OfficialRaceResultSummaryCard`, `MilestoneOfficialResultStrip`, `EvaluatedRaceEntryCard`, and Triathlon chart callout banners (highlighting the active trend leg when specified), using `bsport_triathlon.xml` and the localized `"Triathlon"` label on both `StandaloneRaceCard` and linked Triathlon `MilestoneWorkoutCard` headers.
  - **REQ-REV-027.3.2** (*Triathlon Race History Evaluation & Discipline Split Trend Mode*): `RaceHistoryEvaluator`, `RaceHistoryChartMath`, and `RaceHistoryEvaluationView` SHALL group races by `RaceSportType` (`[RUN, BIKE, TRIATHLON, OTHER]`), add `CAT_TRI_SPRINT`, `CAT_TRI_OLYMPIC`, `CAT_TRI_MIDDLE_70_3`, and `CAT_TRI_FULL` to `STANDARD_BUCKETS` (with `TRIATHLON -> CAT_TRI_OLYMPIC` fallback, Career Race Summary & `SportingJourneyInsightQueries` PRs, and combined-pace omission in `Total` mode), expose a compact non-truncating discipline selector (`Total | Swim | Bike | Run`) whenever `>= 2` races in the active Triathlon distance bucket contain main-leg split times, plot the chosen leg's split time progression (`swimTimeMs`, `bikeTimeMs`, `runTimeMs`, faster-is-higher, skipping entries without that leg split cleanly), highlight the discipline PB with the Gold `PB` marker, and format unit-aware leg pace/speed (`min/100m` or `min/100yd` for Swim, `km/h` or `mile/h` for Bike, `min/km` or `min/mile` for Run when explicit or standard-preset leg distance is present).
  - **REQ-REV-027.3.3** (*Selected-Race Callout Triathlon Split Breakdown*): When a Triathlon race data point is selected on `RacePerformanceTrendChartCard`, `SelectedRacePointBanner` SHALL display the event name, date, highlighted total or active leg split time, relevant unit-aware leg pace/speed (when leg distance exists), and a compact full-width Swim/Bike/Run split breakdown (highlighting the active leg) without clipping across Light, Dark, and AMOLED themes.
  - **REQ-REV-027.4.1** (*9-Locale & Multi-Theme Visual Ergonomics*): All new Triathlon UI strings SHALL maintain 100% 9-locale parity in `values*/strings_race_results.xml` and `values*/strings_race_history.xml` with zero inline Unicode emojis (`ATT-5400`) and zero mid-word wrapping or clipping at `360.dp @ 1.3x` in `en`, `de`, and `pl` (`Rule 8.5`).
  - **REQ-REV-027.4.2** (*Centralized Theme Tokens & Detailed Design Sync*): All Triathlon visuals SHALL use centralized Material 3 / `TTColor` tokens (`0` inline hex colors) staying aligned with `docs/architecture.md` and `docs/architecture/detailed_design/persistence_managers.md` (`Rule 8.8`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a legacy v33–v36 `WorkoutSummaries.db`, *When* upgraded twice to v37 and compared to fresh `onCreate()`, *Then* `RaceResults` has `27` identical columns, legacy rows hydrate with `null` splits, and `.attbackup` round-trips linked & standalone Triathlon rows with `0` duplicates.
• *Given* `ManualRaceEntrySheet` or `EditWorkoutScreen`, *When* selecting `Triathlon` and `Olympic`, *Then* presets, leg distances, collapsible split inputs, and optional `"Sum splits"` populate and persist `bSport = "TRIATHLON"` cleanly.
• *Given* a Triathlon distance bucket with `>= 2` races having Swim/Bike/Run splits, *When* switching between `Total`, `Swim`, `Bike`, and `Run` and inspecting the selected-race callout card at `360.dp @ 1.3x` across Light, Dark, and AMOLED themes, *Then* the progression chart plots that leg's split times (`Higher = faster`), highlights the leg PB in Gold, skips entries missing that split cleanly, and displays event name, date, highlighted total/leg time, unit-aware leg pace/speed, and compact Swim/Bike/Run breakdown without clipping or mid-word wrapping.

**Invariants**: Preserves `BSportType` enum & `or()` bitmask unchanged; preserves `REQ-DAT-051`, `REQ-WKO-040`, `REQ-REV-020`, `REQ-REV-026`, `REQ-UI-2807`; non-race & non-triathlon FIT exports remain byte-identical (`fields 0..19`); `WorkoutSummariesDatabaseManager.java <= 3,148` LoC and `WorkoutRepository.kt <= 5,117` LoC; passes `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest`.

---

## 5. Workout Clustering Engine & Extrema Integrity
*Thread-safe cluster reassignment centroid ordering, altitude extrema encapsulation, and hit-count reconciliation.*

### REQ-REV-007: Workout Cluster Reassignment Centroid Integrity & Sport Frequency Synchronization [Verified]
- **Tests**: `TST-REV-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterEngine.kt`
- **Rationale**: Moving a workout between route clusters must not overwrite calculated cluster centroids with stale snapshots, and sport frequency updates must evaluate after SQLite database reassignments.
- **Description**:
  - **REQ-REV-007.1** (*Centroid Computation Without Stale Overwrite*): In `WorkoutClusterEngine.moveWorkoutToCluster`, updated centroid coordinates (`startLat`, `startLng`, `endLat`, `endLng`, `maxDispLat`, `maxDispLng`, `refDistance`) SHALL be calculated using pre-move hit counts and persisted to `dbManager` without subsequent mutations overwriting them with stale pre-calculation snapshots.
  - **REQ-REV-007.2** (*Database Reassignment Ordering*): `assignClusterToWorkout(context, workoutId, newClusterId)` SHALL execute before evaluating cluster sport frequency so `WorkoutSummaries.CLUSTER_ID` and hit counts are reconciled in SQLite.
  - **REQ-REV-007.3** (*Post-Move Sport Frequency Refresh*): `summariesManager.getMostFrequentSportIdForCluster` SHALL be evaluated after `assignClusterToWorkout` for both source and target clusters and applied to freshly queried cluster records from `dbManager.getClusterById`.
  - **REQ-REV-007.4** (*Cluster Locking & Formula Invariants*): Centroid formulas, `WorkoutSummaries.CLUSTER_ID` authority, and cluster locking SHALL remain preserved.

**Acceptance Criteria**:
• *Given* a workout moved from `currentClusterId` to `newClusterId`, *When* `moveWorkoutToCluster` completes, *Then* both clusters retain recomputed weighted centroids and `probableSportId` reflects the post-reassignment workout distribution.

### REQ-REV-017: `WorkoutCluster` Centroid/Altitude/Bounds Encapsulation & Move/Delete Extrema Completeness (`ATT-6047`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-018`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutClusterDatabaseManager.kt` (`WorkoutCluster`), `WorkoutClusterEngine.kt` (`clusterLock`)
- **Rationale**: Duplicating running-mean centroid and altitude-extrema arithmetic across `WorkoutClusterEngine.kt` caused `moveWorkoutToCluster` to omit altitude extrema and spatial bounds and `onWorkoutDeleted` to omit altitude extrema reversal (`ATT-6047`, building on `REQ-REV-007` and `REQ-SET-065`).
- **Description**:
  - **REQ-REV-017.1.1** (*`WorkoutCluster` Added/Removed Arithmetic*): `WorkoutCluster` SHALL expose `withAddedWorkout(...)` (updating running-mean `start`, `end`, `maxDisp`, `refDistance`, nullable `minAlt`/`maxAlt` LatLngs, and `minOf`/`maxOf` bounds while preserving `hitCount`) and `withRemovedWorkout(...)` (reversing centroids, `refDistance`, and nullable `minAlt`/`maxAlt` LatLngs with `hitCount <= 1` guard and optional `decrementHitCount: Boolean = false`).
  - **REQ-REV-017.1.2** (*Unified Engine Delegation*): `learnFromWorkout`, `onWorkoutFinished`, `migrateHistory`, `moveWorkoutToCluster`, and `onWorkoutDeleted` SHALL delegate centroid and altitude arithmetic to `WorkoutCluster.withAddedWorkout` and `withRemovedWorkout`.
  - **REQ-REV-017.2.1** (*Move Altitude & Bounds Reconciliation*): `moveWorkoutToCluster` SHALL fetch `ALTITUDE` `MIN`/`MAX` extrema and workout bounds, apply `withRemovedWorkout` (source) and `withAddedWorkout` (target) before `assignClusterToWorkout`, run `recalculateClusterAnchors(context, refreshedOld)` on the source cluster to shrink bounds and refresh sport distribution, and update `refreshedNew` sport frequency.
  - **REQ-REV-017.2.2** (*Delete Altitude Extrema Reversal*): `onWorkoutDeleted` SHALL pass nullable in-memory `w.minAltitudeLatLng` / `w.maxAltitudeLatLng` to `withRemovedWorkout(..., decrementHitCount = true)` before `recalculateClusterAnchors` when `isAnchor` (preserving `hitCount <= 1 -> hitCount = 0`).
  - **REQ-REV-017.3** (*Cluster Creation & Hit-Count Helper Deduplication*): Both `createNewClusterFromWorkout` overloads and the `assignClusterToWorkout`/`unassignClusterFromWorkout` hit-count decrement blocks SHALL delegate to shared private helpers.

**Acceptance Criteria (Given-When-Then)**:
• *Given* source and target `WorkoutCluster`s with altitude extrema and bounds, *When* `moveWorkoutToCluster` runs, *Then* target altitude extrema/bounds expand via `withAddedWorkout`, source extrema update via `withRemovedWorkout`, and `recalculateClusterAnchors` recomputes source bounds after `assignClusterToWorkout`.
• *Given* a deleted workout whose DB rows are already removed, *When* `onWorkoutDeleted` runs with in-memory `minAltitudeLatLng`/`maxAltitudeLatLng`, *Then* altitude extrema reverse cleanly and `recalculateClusterAnchors` executes if `isAnchor`.

**Invariants**: `clusterLock` synchronization; `ATT-6159` post-move `assignClusterToWorkout` ordering; `WorkoutClusterEngine.kt <= 1,635` LoC (`0` `.ui.*` imports per `REQ-PRO-130.2`); `ArchitectureConformanceContractTest` LoC ratchet parity; `Localization Parity: N/A - no new or modified UI strings`.

---

## 6. Post-Workout Telemetry Charts, Zone Cards, MMP & Running Dynamics
*Reusable zone distribution cards, customizable drag-and-drop chart ordering, per-workout MMP curve & density heatmap, extended Running Dynamics / Temperature charts, multi-sensor overlays, full-screen scrubber, and summary card.*

### REQ-REV-008: Generic Zone Distribution Card Architecture & Composable Wrapper Deduplication [Verified]
- **Tests**: `TST-REV-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ZoneDistributionCard.kt`, `PowerZoneDistributionCard.kt`, `HeartRateZoneDistributionCard.kt`, `GradeZoneDistributionCard.kt` (`Modifier.fillMaxWidth()`)
- **Rationale**: Unifying `PowerZoneDistributionCard`, `HeartRateZoneDistributionCard`, and `GradeZoneDistributionCard` into a single parameterized `ZoneDistributionCard` eliminates duplicate Compose code while preserving public composable APIs and per-card state isolation.
- **Description**:
  - **REQ-REV-008.1** (*Generic `ZoneDistributionCard` Signature*): The system SHALL provide a reusable `@Composable fun ZoneDistributionCard(...)` accepting `distribution: ZoneDistributionData`, `@DrawableRes iconRes: Int`, `title: String`, `unit: String`, `modifier: Modifier = Modifier`, `displayMode: ZoneCardDisplayMode? = null`, `onDisplayModeChange: ((ZoneCardDisplayMode) -> Unit)? = null`, `showModeSelector: Boolean = true`, and `defaultDisplayMode: ZoneCardDisplayMode = ZoneCardDisplayMode.COLUMNS`.
  - **REQ-REV-008.2.1** (*Card Container & Header Row*): `ZoneDistributionCard` SHALL render an `ElevatedCard` (`RoundedCornerShape(12.dp)`, `12.dp` padding) with a header row containing `iconRes` (`18.dp`, `MaterialTheme.colorScheme.primary`), `title` (`titleSmall`, bold), flexible spacer, and duration formatted via `ZoneDistributionChartMath.formatZoneDuration(distribution.totalDurationSec)`.
  - **REQ-REV-008.2.2** (*Mode-Routed Chart Body*): The chart body SHALL switch on `effectiveDisplayMode`: `STACKED_BAR` (`ZoneDistributionStackedBar` with `showLegend = false`), `COLUMNS` / `FIVE_ZONES` (`ZoneDistributionColumnChart`), and `HISTOGRAM` (`TelemetryHistogramChart` with `unit = unit`).
  - **REQ-REV-008.2.3** (*Segmented Mode Switcher*): Below the chart, gated strictly on `showModeSelector && distribution.entries.isNotEmpty()`, the card SHALL render a full-width `28.dp`-high `SingleChoiceSegmentedButtonRow` with `2` or `3` (`hasHistogram`) icon-free single-line `labelSmall` buttons with ellipsis overflow.
  - **REQ-REV-008.3.1** (*Public Wrapper Delegation*): `PowerZoneDistributionCard`, `HeartRateZoneDistributionCard`, and `GradeZoneDistributionCard` SHALL remain public composable entry points delegating to `ZoneDistributionCard`.
  - **REQ-REV-008.3.2** (*Independent Per-Card Mode State*): Each wrapper composable SHALL encapsulate independent `displayMode` state (`defaultDisplayMode = ZoneCardDisplayMode.COLUMNS`) so cards on the same screen do not cross-contaminate modes.
  - **REQ-REV-008.3.3** (*Caller API Backward Compatibility*): Wrapper names and parameter contracts SHALL remain 100% backward-compatible with callers across `TrackOnMapScreen`, `WorkoutDetailTabbedContent`, and `WorkoutSummary`.

**Acceptance Criteria**:
• *Given* workout heart rate, power, or slope grade distribution data, *When* rendered in `TrackOnMapScreen`, `WorkoutDetailTabbedContent`, or `WorkoutSummary`, *Then* all 3 wrapper cards render identically via `ZoneDistributionCard` with independent 2-way/3-way toggles and `showModeSelector` gating.

### REQ-REV-021: User-Customizable Drag-and-Drop Ordering of Telemetry Charts with Persistence (`ATT-9715`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-022`
- **System Requirement(s)**: Derived (SW-only) — User-customizable drag-and-drop ordering of post-workout telemetry charts.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `TelemetryChartOrder.kt`, `TelemetryChartsConfigSheet.kt`, `MyPreferenceManager.kt`, `TelemetryChartStack.kt`, `MapDetailLayout.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Upgrading `"Visible Charts"` / `"Sichtbare Diagramme"` to a Material 3 drag-and-drop configuration bottom sheet lets athletes toggle chart visibility and reorder telemetry charts persistently without cluttering Settings.
- **Description**:
  - **REQ-REV-021.1.1** (*Drag-and-Drop Chart Config Bottom Sheet*): Tapping `"Visible Charts"` (`testTag = "charts_visibility_button"`) in `TelemetryChartStack` SHALL open a fully expanded `AppModalBottomSheet` (`TelemetryChartsConfigSheet`) listing available `TelemetryChartKind` entries in custom order, each with an isolated `44.dp` drag handle (`testTag = "charts_order_drag_handle_${kind.name}"`), visibility `Checkbox`, and localized chart label (`testTag = "charts_visibility_menu_item_${kind.name}"`).
  - **REQ-REV-021.1.2** (*Active Customization Header Tint*): The `"Visible Charts"` header button SHALL tint in `MaterialTheme.colorScheme.primary` whenever any chart is hidden or a non-default chart order is active.
  - **REQ-REV-021.2.1** (*Real-Time Reorder & Persistence*): Dragging any row via its drag handle SHALL reorder the chart stack immediately and persist the normalized `TelemetryChartKind` permutation to `MyPreferenceManager` DataStore (`TELEMETRY_CHARTS_ORDER`), automatically covered by `.attbackup` backup/restore.
  - **REQ-REV-021.2.2** (*Subset-Safe Permutation & Upgrade Safety*): Reordering within a workout exposing a subset of charts (`moveTelemetryChartInOrder`) SHALL preserve the relative order of absent metrics while deserialization (`decodeTelemetryChartOrder` / `normalizeTelemetryChartOrder`) ignores unknown/duplicate tokens and appends new `TelemetryChartKind` values in canonical default order.
  - **REQ-REV-021.3.1** (*Reset to Default Chart Order*): `TelemetryChartsConfigSheet` SHALL provide a full-width **Reset to Default** button (`testTag = "charts_order_reset_button"`) that immediately restores canonical default order (`SPEED_PACE -> SLOPE -> CADENCE -> POWER -> HEART_RATE -> W_PRIME_BAL -> HRV_DFA_A1 -> HRV_RMSSD`) and clears `TELEMETRY_CHARTS_ORDER`.
  - **REQ-REV-021.3.2** (*Consistent Order Application Across Detail Views*): `TrackOnMapScreen` SHALL collect `MyPreferenceManager.telemetryChartOrderFlow` and thread `chartOrder`, `onChartOrderChange`, and `onResetChartOrder` through `WorkoutDetailTabbedContent` and `MapDetailLayout` across *Map & Graphs*, customized *Overview* tabs embedding `CHARTS`, and standalone `TrackOnMapScreen`.
  - **REQ-REV-021.4** (*Theme Parity & 9-Locale Localization*): All colors SHALL use `MaterialTheme.colorScheme` tokens (`0` hardcoded colors) while all new strings (`charts_order_config_subtitle`, `charts_order_reset_defaults`) maintain 100% 9-locale parity in `values*/strings_workout_details.xml` with zero inline emojis (`ATT-5400`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with multiple telemetry metrics, *When* opening `TelemetryChartsConfigSheet`, dragging `Heart Rate` to the top, and cold-restarting, *Then* `Heart Rate` renders first across all Workout Detail chart surfaces and the header button tints `primary`.
• *Given* a custom chart order active, *When* tapping **Reset to Default Order**, *Then* charts revert immediately to canonical order and persist across restart.

**Invariants**: Preserves `availableTelemetryChartKinds` (`ATT-9355`), `MapDetailLayout.kt < 1,500` LoC, `TelemetryChartStackVisibilityTest`, `WorkoutDetailSectionOrderUiTest`, `MapDetailLayoutOffscreenHeaderUiTest`, `TranslationParityTest`, and `ArchitectureConformanceContractTest`.

### REQ-REV-023: Workout Details Per-Workout Mean-Maximal Power (MMP) Curve Card (`ATT-9722`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-023`
- **System Requirement(s)**: Derived (SW-only) — Post-workout Mean-Maximal Power (MMP) curve card and PR benchmark comparison.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutMmpBenchmarkQueries.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`, `WorkoutDetailTabConfig.kt`, `WorkoutDetailTabsConfigSheet.kt`, `WorkoutRepository.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummariesTabbedScreen.kt`, `PeriodMapScreen.kt`, `RacesAndEpicsScreen.kt`, `WorkoutClustersScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Surfacing a per-workout *Mean-Maximal Power (MMP)* curve card in its own dedicated, configurable Workout Details tab (`ATT-9765` follow-up to `ATT-9722`) keeps Overview uncluttered while giving cyclists post-ride PR feedback against All-Time and 42-Day benchmarks.
- **Description**:
  - **REQ-REV-023.1.1** (*Session Power Peak Loading & Fallback*): `WorkoutMmpBenchmarkQueries` (invoked via `WorkoutRepository.getWorkoutMmpSnapshot(workoutId)`) SHALL load persisted `POWER_PEAK_5S / 1M / 5M / 20M` (`MAX`, `0 < value <= 2500 W`) rows, falling back read-only to `PowerPhysiologyCalculator.computeMmpPeakPowers(...)` over `WorkoutSamples.db` if not yet persisted.
  - **REQ-REV-023.1.2** (*Self-Excluding All-Time & 42-Day PR Queries*): Historical All-Time PR and 42-Day PR (`[workoutStart - 42d, workoutStart]`, or `now - 42d` if start timestamp is absent) queries SHALL exclude `currentWorkoutId` (`workoutId != ?`) and filter `extremumType = 'MAX' AND value > 0 AND value <= 2500`.
  - **REQ-REV-023.2.1** (*Dedicated `POWER_CURVE` Tab & `v5|` Migration*): `WorkoutMmpCurveCard` SHALL mount under `WorkoutDetailSectionType.POWER_CURVE` (`toWorkoutSectionTypeOrNull() == null`, leaving `WorkoutSectionType` at 14 entries) in default tab `tab_power_curve` (`v5|` wire schema), migrating legacy `v1|`..`v4|` configs without dropping user tabs while persisting deliberate `v5|` removals/relocations.
  - **REQ-REV-023.2.2** (*Log-Scale MMP Chart, Reference Toggle, PR Badges & Table*): `WorkoutMmpCurveCard` SHALL plot `5s / 1m / 5m / 20m` peaks against the dashed reference curve on a `5s..20m` logarithmic X-axis with explicit X/Y ticks (`Design Guidelines §2.6`), a `SingleChoiceSegmentedButtonRow` toggling **All-Time PR** vs. **42-Day PR**, WCAG-high-contrast Gold PR badges (`+delta` for `NEW_PR`, label-only for `TIED_PR`, none for `FIRST_BASELINE`/`BELOW_PR`), and a 4-column summary table (`W`, optional `W/kg`, `% of PR`).
  - **REQ-REV-023.3** (*Non-Power Workout Auto-Hiding*): `TrackOnMapScreen` SHALL wire `hasPowerCurve = workoutMmpSnapshot?.hasSessionPeaks == true` into `WorkoutDetailSectionAvailability.fromWorkoutState(...)` so non-power, `< 5s`, or spike-only workouts hide both `tab_power_curve` and `WorkoutMmpCurveCard` completely.
  - **REQ-REV-023.4** (*Theme Tokens & 9-Locale MMP Parity*): All colors SHALL use centralized `MaterialTheme.colorScheme` / `TTColor` / `LightWarning*` / `DarkWarning*` tokens (`0` inline hex colors) across Light, Dark, and AMOLED themes, keeping all 14 MMP/Power-Curve strings (including `workout_detail_tab_power_curve`) at 100% 9-locale parity in `values*/strings_workout_details.xml` with zero inline Unicode emojis (`ATT-5400`) and zero mid-word tab wrapping (`Rule 8.5`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a cycling workout with `>= 5 s` valid power, *When* opening Workout Details, *Then* `Overview` omits `WorkoutMmpCurveCard` and dedicated **Power Curve** (`tab_power_curve`) renders `5s / 1m / 5m / 20m` peaks, All-Time/42-Day toggle, accurate PR badges, and 4-column table.
• *Given* a running or HR-only workout, *When* opening Workout Details, *Then* **Power Curve** tab and card are completely hidden.
• *Given* a legacy `v4|` tab config, *When* deserializing under `v5|`, *Then* `tab_power_curve` migrates cleanly without dropping custom tabs and `POWER_CURVE` moves/deletes persist.

**Invariants**: `LiveMmpCurveChart.kt` and `TrackingViewModel.kt` untouched; `WorkoutRepository.kt <= 5,117` LoC; `WorkoutSummariesDatabaseManager.java <= 3,148` LoC (`3,142` baseline); `WorkoutSectionType` at 14 entries; `HorizontalPager` gesture isolation; preserves `ATT-9715` chart order, `WorkoutDetailTabsTest`, `WorkoutDetailSectionOrderUiTest`, `TrackOnMapAftermathViewModelTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, and `TryWithResourcesCursorAuditTest`.

### REQ-REV-024: Single-Workout MMP Power-Duration Density Heatmap & Shared Density Renderer (`ATT-9819`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-024`
- **System Requirement(s)**: Derived (SW-only) — Post-workout MMP power-duration density heatmap and shared density renderer.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MmpDensityCalculator.kt`, `MmpDensityHeatmapRenderer.kt`, `Color.kt`, `SettingsDataStore.kt`, `WorkoutMmpBenchmarkQueries.kt`, `WorkoutMmpCurveModels.kt`, `WorkoutMmpCurveCard.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `values*/strings_workout_details.xml` (`Dispatchers.IO`)
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Overlaying a fast prefix-sum 2D power-duration density heatmap and P50 median curve beneath the MMP max curve reveals interval clusters vs. steady pacing with zero SQLite schema changes while establishing a shared renderer reused by longitudinal Fitness & Physiology peak density (`ATT-9821`).
- **Description**:
  - **REQ-REV-024.1** (*Pure-Kotlin Density Engine & `0 W` Coasting Exclusion*): `MmpDensityCalculator` (pure Kotlin in `physiology/`, zero Android/UI dependencies) SHALL compute $O(N)$ prefix-sum rolling averages across ~20–24 log-spaced durations (`5s..min(rideDurationSec, 3600s)`, anchoring `5s`, `1m`, `5m`, `20m`), strictly exclude `0 W` coasting windows from column normalization so descents never dim pedaling clusters, compute exact Max and P50 median via linear-time Quickselect in `< 50 ms` for a 10,800-sample ride, and expose reusable KDE column helpers for `ATT-9821`.
  - **REQ-REV-024.2** (*Reusable 2D Density Heatmap Renderer & Tokens*): `MmpDensityHeatmapRenderer` SHALL render a cached, high-filtered `ImageBitmap` 2D density heatmap clipped beneath the solid MMP max curve, a dashed **P50 median** curve, and a vertical scrub overlay using centralized Light/Dark/AMOLED tokens in `Color.kt` (`TTColor.MmpDensity*`, `TTColor.MmpMedianStroke*`, `0` inline hex colors outside `Color.kt`).
  - **REQ-REV-024.3.1** (*Single-Pass Off-Main-Thread Density Grid Hydration*): `WorkoutMmpBenchmarkQueries.loadWorkoutMmpSnapshot(...)` SHALL populate `Snapshot.densityGrid` in a single sample-table pass off the main UI thread, gracefully returning `null` if the table is absent or has `< 5` valid samples.
  - **REQ-REV-024.3.2** (*Persisted Density Toggle & Gesture-Safe Scrub Readout*): `WorkoutMmpCurveCard` SHALL provide a **"Density"** toggle pill defaulting **ON** (`KEY_MMP_DENSITY_HEATMAP_ENABLED`, persisted across sessions), a responsive `FlowRow` legend, and a gesture-safe (`ChartGestureDisambiguator`) tap/scrub readout above the Canvas displaying **Duration**, **Max (MMP)**, and **Median (P50)**.
  - **REQ-REV-024.4** (*Regression Preservation & 9-Locale Density Parity*): Existing `5s / 1m / 5m / 20m` PR reference curves, Gold PR badges, 4-column summary table, and non-power workout auto-hiding (`REQ-REV-023.3`) SHALL remain intact while all 5 new density strings maintain 100% 9-locale parity in `values*/strings_workout_details.xml` with zero inline emojis and zero mid-word wrapping.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a bimodal 4×5m interval power series (150 W vs. 320 W) and a 35% `0 W` coasting series, *When* `MmpDensityCalculator` runs, *Then* two high-density clusters emerge beneath the max envelope, 220 W pedaling normalizes to `1.0f` peak brightness, and 10,800 samples compute in `< 50 ms`.
• *Given* a power workout in *Power Curve* tab, *When* rendered and scrubbed, *Then* the 2D heatmap and P50 curve display by default (`Density = ON`), scrubbing shows Duration/Max/P50, and toggling `Density` OFF persists across reopen.

**Invariants**: Zero SQLite schema changes; `LiveMmpCurveChart.kt`, `TrackingViewModel.kt`, `WorkoutRepository.kt` (`5,115/5,117` LoC), and `WorkoutSummariesDatabaseManager.java` (`3,142/3,148` LoC) untouched; preserves `REQ-REV-023`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, and `TryWithResourcesCursorAuditTest`.

### REQ-REV-025: Aftermath Running Dynamics Telemetry Charts (Vertical Oscillation & Ground Contact Time) (`ATT-9969`, refined by `ATT-10013`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-025`
- **System Requirement(s)**: Derived (SW-only) — Post-workout Running Dynamics time-series visualization charts.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `Color.kt`, `MapModels.kt`, `WorkoutPathCursorExtractor.kt`, `WorkoutRepository.kt`, `TelemetryMetricUtils.kt`, `RunningDynamicsChartMath.kt`, `TelemetryZoneMath.kt`, `TelemetryChartCacheHelpers.kt`, `TelemetryMetricGraph.kt`, `TelemetryOverlayComponents.kt`, `TelemetryGraphColorPreferences.kt`, `TelemetryChartStack.kt`, `TelemetryChartsConfigSheet.kt`, `TelemetryChartOrder.kt`
- **Localization Parity**: Reuses existing 9-locale `vertical_oscillation`, `ground_contact_time`, `units_cm`, `units_inch`, and `units_time_ms` resources (`ATT-8191`, `values*/strings_devices.xml` & `values/strings.xml`)
- **Rationale**: Persisted 1-Hz `VERTICAL_OSCILLATION` (`cm`) and `GROUND_CONTACT_TIME` (`ms`) streams lacked synchronized time-series graphs in `TelemetryChartStack` with 5-tier physiological form coloring and custom color overrides.
- **Description**:
  - **REQ-REV-025.1** (*Symmetric PathPoint Loading & Zero-Clutter Gating*): `PathPoint` (`MapModels.kt`) SHALL carry optional `verticalOscillationCm` and `groundContactTimeMs` loaded symmetrically across all 3 `WorkoutRepository` `PathPoint` loaders (`WorkoutPathCursorExtractor`, `Rule 20`) and recognized in `hasScalarSensor`, producing zero empty charts and zero SQLite schema changes when absent.
  - **REQ-REV-025.2** (*`TelemetryChartKind` Registration & Reorder Persistence*): `TelemetryChartKind` SHALL append `VERTICAL_OSCILLATION` and `GROUND_CONTACT_TIME` after `HRV_RMSSD` (preserving `REQ-REV-021` canonical prefix order and upgrade-safe persistence), wiring both into `availableTelemetryChartKinds`, `TelemetryChartStack`, and `TelemetryChartsConfigSheet`.
  - **REQ-REV-025.3** (*Unit-Aware Time-Aligned Rendering & 5-Tier Form Curves*): `TelemetryMetricGraph`, `TelemetryZoneMath`, `TelemetryChartCacheHelpers`, `TelemetryMetricUtils`, `RunningDynamicsChartMath`, and `TelemetryOverlayComponents` SHALL render time-aligned `VERTICAL_OSCILLATION` (`cm`/`in`) and `GROUND_CONTACT_TIME` (`ms`) charts with localized headers, P2/P98 IQR Y-axis clamping, subtle 5-tier form reference bands, dynamic 5-tier zone-colored curve strokes/gradient fills/dots/scrub markers (falling back to monochrome when `hasCustomColorOverride` is `true`), form-band marginal histograms, `Ø` line (`REQ-UI-2797`), distance/time toggle, zoom/pan, and map-crosshair scrubbing.
  - **REQ-REV-025.4.1** (*Centralized Multi-Theme Running Form Palette*): All Running Dynamics 5-tier form tokens (`TTColor.RunningForm*` with warm golden amber-orange Band 4 `#D97706` / `#F59E0B` at WCAG 2.1 AA `>= 3.0:1` contrast) and monochrome defaults (`CYAN` for VO, `CORAL` for GCT) SHALL be centralized in `Color.kt` across Light, Dark, and AMOLED themes (`0` inline hex colors outside `Color.kt`).
  - **REQ-REV-025.4.2** (*Visual Ergonomics & Stress-Locale Verification*): Running Dynamics charts SHALL render without mid-word wrapping or overlap in `de`/`pl` `360.dp @ 1.3x` and on `emulator-5554` (`Rule 8.5`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a run containing `VERTICAL_OSCILLATION` and/or `GROUND_CONTACT_TIME` samples, *When* opening Workout Details -> Charts across Light, Dark, or AMOLED, *Then* synchronized `cm`/`in` and `ms` charts render 5-tier form-colored curves, fills, scrub markers, warm amber-orange Band 4 (*Fair*), `Ø` line, and band-colored histograms.
• *Given* an explicit custom color override, *When* viewing or scrubbing, *Then* curve stroke, fill, and scrub marker switch to monochrome and restore 5-tier coloring upon reset.
• *Given* a workout without Running Dynamics samples, *When* opening Charts, *Then* neither chart appears.

**Invariants**: Preserves `REQ-REV-021` prefix order (`SPEED_PACE..HRV_RMSSD`), `Rule 64` `startPadding = 50.dp`, `REQ-UI-2797` `Ø` collision priority, `REQ-UI-2803` `drawWithCache` scrubbing, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest` (`WorkoutRepository.kt <= 5,117` LoC, `TelemetryMetricGraph.kt <= 1,965` LoC, `0` new compiler warnings).

### REQ-REV-028: Aftermath Extended Telemetry Charts (Step Length, Vertical Ratio, GCT Balance, Temperature), Multi-Sensor Overlays & Full-Screen Scrubber Parity (`ATT-10308`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-028`
- **System Requirement(s)**: Derived (SW-only) — Post-workout Running Dynamics & ambient temperature time-series visualization, multi-source comparison overlays, and full-screen map scrubber readouts.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MapModels.kt`, `WorkoutPathCursorExtractor.kt`, `WorkoutRepository.kt`, `WorkoutMultiSourceSampleDiscovery.kt`, `RunningDynamicsChartMath.kt`, `TelemetryZoneMath.kt`, `TelemetryMetricUtils.kt`, `TelemetryOverlayComponents.kt`, `TelemetryMetricGraph.kt`, `TelemetryChartOrder.kt`, `TelemetryChartStack.kt`, `TelemetryChartsConfigSheet.kt`, `TelemetryGraphColorPreferences.kt`, `FullScreenWorkoutScrubberModels.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: Reuses existing 9-locale `step_length`, `vertical_ratio`, `ground_contact_balance`, `gct_balance_left_short`, `gct_balance_right_short`, `units_altitude_short_metric`, `units_altitude_short_imperial`, `units_percent`, `units_temperature`, and adds 9-locale `graph_heading_temperature` + non-translatable `units_temperature_fahrenheit` in `values*/strings_workout_details.xml`
- **Rationale**: Delivering time-series charts for `STEP_LENGTH`, `VERTICAL_RATIO`, `GROUND_CONTACT_BALANCE`, and `TEMPERATURE` plus toggleable multi-sensor comparison overlays across all Running Dynamics (incl. VO/GCT) and Temperature achieves 1:1 Extrema-to-Chart and full-screen scrubber parity.
- **Description**:
  - **REQ-REV-028.1.1** (*Extended Symmetric PathPoint Loading*): `PathPoint` and `WorkoutPathTelemetryRow` SHALL carry optional `stepLengthM`, `verticalRatioPct`, `groundContactBalancePct`, and `temperatureC`, loaded symmetrically across all 3 `WorkoutRepository` `PathPoint` loaders (`WorkoutPathCursorExtractor`) and recognized in `hasScalarSensor` with zero SQLite schema changes.
  - **REQ-REV-028.1.2** (*Multi-Source Overlay Discovery*): `WorkoutMultiSourceSampleDiscovery.OVERLAY_SENSOR_MAPPINGS` SHALL register `VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `STEP_LENGTH`, `VERTICAL_RATIO`, `GROUND_CONTACT_BALANCE`, and `TEMPERATURE` (`isValidOverlaySample` allowing finite negative/zero `TEMPERATURE`, `(0, 100]` `GROUND_CONTACT_BALANCE`, and `> 0` for remaining Running Dynamics).
  - **REQ-REV-028.1.3** (*Unit-Converted Multi-Source Overlay Wiring*): `TelemetryChartStack` and `TelemetryMetricGraph` SHALL wire `overlaySeries`, `enabledOverlayIds`, `onToggleOverlay`, and `formatTelemetryHeaderWithOverlays` for all 6 metrics—converting overlay units (`cm -> in`, `m -> ft`, `°C -> °F`), expanding Y-axis bounds for active overlays, and rendering `Layers` controls / `Ø` legends / per-source scrub readouts strictly when `>= 2` sources exist.
  - **REQ-REV-028.2** (*`TelemetryChartKind` Upgrade-Safe Registration & Color Keys*): `TelemetryChartKind` SHALL append `STEP_LENGTH`, `VERTICAL_RATIO`, `GROUND_CONTACT_BALANCE`, and `TEMPERATURE` after `GROUND_CONTACT_TIME`, expose them in `availableTelemetryChartKinds` only when valid recorded samples exist, support visibility/reorder/reset in `TelemetryChartsConfigSheet`, and register symmetric `TelemetryMetricType`/`SensorType` color defaults in `TelemetryGraphColorPreferences`.
  - **REQ-REV-028.3** (*Form Bands, 50% GCT Symmetry & Unit-Aware Scaling*): `RunningDynamicsChartMath`, `TelemetryZoneMath`, `TelemetryMetricUtils`, and `TelemetryMetricGraph` SHALL render `VERTICAL_RATIO` (`%`) with 5-tier Garmin form bands (respecting monochrome overrides consistently across `VO`, `GCT`, and `VR` histograms), `GROUND_CONTACT_BALANCE` (`%` Left) with a `50.0%` center line and symmetric deviation bands (`±0.5%` / `±1.5%`), and `STEP_LENGTH` (`m`/`ft`) and `TEMPERATURE` (`°C`/`°F`, supporting negative values and optional `0 °C`/`32 °F` line) with `Ø` line, marginal histogram, and P2/P98 IQR Y bounds.
  - **REQ-REV-028.4.1** (*Full-Screen Map Scrubber Parity*): `FullScreenScrubberMetric`, `FullScreenWorkoutScrubberModels`, and `FullScreenWorkoutMapScrubberPanel` SHALL expose `VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `STEP_LENGTH`, `VERTICAL_RATIO`, `GROUND_CONTACT_BALANCE`, and `TEMPERATURE` whenever recorded in `path`, with localized chips and unit-aware live scrub readouts.
  - **REQ-REV-028.4.2** (*9-Locale Parity & Multi-Theme Visual Integrity*): All new strings (`graph_heading_temperature`, `units_temperature_fahrenheit`) SHALL maintain 100% 9-locale parity in `values*/strings_workout_details.xml`, with Light/Dark/AMOLED & `de`/`pl`/`en` renderings (including live `emulator-5554`) showing zero mid-word wrapping or clipping (`Rule 8.5`).

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout recording `>= 2` sources for any Running Dynamics or Temperature metric, *When* opening Charts, *Then* multi-source toggle controls appear and overlay unit-converted curves, `Ø` legends, and per-source scrub readouts while single-source workouts hide source controls.
• *Given* recorded `STEP_LENGTH`, `VERTICAL_RATIO`, `GROUND_CONTACT_BALANCE`, and/or `TEMPERATURE`, *When* opening Charts in Metric and Imperial, *Then* each renders synchronized charts with proper form/symmetry/freezing references and IQR bounds while unrecorded metrics stay hidden.
• *Given* `FullScreenWorkoutMapOverlay` and `TelemetryChartsConfigSheet`, *When* scrubbing or toggling/reordering charts, *Then* all charts stay aligned (`startPadding = 50.dp`), persist settings, and appear in the full-screen scrubber.

**Invariants**: Preserves `REQ-REV-021` & `REQ-REV-025` prefix order (`SPEED_PACE..GROUND_CONTACT_TIME`), `Rule 64` plot alignment, `REQ-UI-2797` `Ø` collision priority, `Rule 69/70` histogram clamping, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, and `ArchitectureConformanceContractTest` (`WorkoutRepository.kt <= 5,117` LoC, `TelemetryMetricGraph.kt <= 1,965` LoC).

### REQ-REV-029: Aftermath Collapsible & Reorderable Running Dynamics Summary Card with L/R GCT Balance Symmetry Bar & Strict Data-Gated Visibility (`ATT-8194`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-029`
- **System Requirement(s)**: Derived (SW-only) — Post-workout Running Dynamics summary card coordinating with `ATT-10308`'s synchronized time-series charts without SQLite schema changes or hardware changes.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `RunningDynamicsSummary.kt`, `RunningDynamicsSummaryCard.kt`, `WorkoutData.kt`, `WorkoutDataMapper.kt`, `WorkoutDetailTabConfig.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: Reuses 9-locale Running Dynamics metric names & unit resources; adds 9-locale `workout_detail_section_running_dynamics`, `running_dynamics_summary_range_format`, `running_dynamics_expand_cd`, and `running_dynamics_collapse_cd` across `values*/strings_workout_details.xml`.
- **Rationale**: Runners need an immediate post-workout summary card displaying workout averages, min/max ranges, 5-tier form badges, and a visual L/R GCT Balance symmetry bar in Workout Details while keeping cycling workouts and non-RD runs 100% clutter-free.
- **Description**:
  - **REQ-REV-029.1** (*Symmetric Summary Resolution & Zero-Clutter Gating*): `WorkoutDataMapper.fromSnapshot()` (with `RunningDynamicsSummary.fromPathPoints` fallback) SHALL resolve validated workout `avg`/`min`/`max` for `STEP_LENGTH`, `VERTICAL_OSCILLATION`, `VERTICAL_RATIO`, `GROUND_CONTACT_TIME`, and `GROUND_CONTACT_BALANCE` from `batch.extrema` using `RunningDynamicsMath` plausibility bounds, returning `null` whenever `bSportType == BSportType.BIKE` or zero valid Running Dynamics metrics exist.
  - **REQ-REV-029.2** (*Reorderable `RUNNING_DYNAMICS` Section & `v7|` Tab Migration*): `WorkoutDetailTabConfig` SHALL expose detail-only `WorkoutDetailSectionType.RUNNING_DYNAMICS` (`toWorkoutSectionTypeOrNull() == null`, placed in `DEFAULT_TABS` `tab_overview` directly after `DETAILS`, migrating legacy pre-`v7|` configs into `tab_overview` while preserving user moves/removals under `v7|`, and hiding both card and custom RD-only tabs whenever `hasRunningDynamics == false`).
  - **REQ-REV-029.3** (*Collapsible Summary Card, Symmetry Bar & 9-Locale Parity*): `RunningDynamicsSummaryCard` SHALL render a collapsible `ElevatedCard` (`RoundedCornerShape(12.dp)`, `16.dp` padding, `>= 48.dp` toggle target) displaying workout average, `Min–Max` range, and Garmin 5-tier physiological form badge pills (`TTColor.RunningForm*`) for Step Length, Vertical Oscillation, Vertical Ratio, and Ground Contact Time, together with `GroundContactBalanceBar` and 9-locale parity with zero mid-word wrapping across `en`/`de`/`pl` at `130%` font scale in Light, Dark, and AMOLED themes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a running workout with recorded Running Dynamics telemetry, *When* opening Aftermath Workout Details, *Then* `RunningDynamicsSummaryCard` renders in Overview with avg, min/max, 5-tier form badges, visual L/R GCT Balance symmetry bar, and collapse/expand toggle.
• *Given* a cycling workout or a running workout with zero Running Dynamics data, *When* opening Workout Details, *Then* `RunningDynamicsSummaryCard` and RD charts stay completely hidden.
• *Given* a legacy `v6|` tab configuration, *When* deserializing under `v7|`, *Then* `RUNNING_DYNAMICS` migrates into `tab_overview` after `DETAILS`, and `v7|` moves/removals persist.

**Invariants**: Preserves `ATT-10308` `TelemetryChartStack` & `FullScreenWorkoutMapScrubberPanel`, `WorkoutSectionType` (14 list-card sections), `WorkoutDataMapper` symmetry (`Rule 20`), `WorkoutDetailTabbedContent.kt <= 1,500` LoC, `TranslationParityTest`, and `ThemeColorCentralizationAuditTest`.

### REQ-REV-030: Aftermath L/R Pedal Power Balance in Extrema Table, Workout Summary/Details, Telemetry Charts & Map Scrubber (`ATT-10993`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-REV-030`
- **System Requirement(s)**: Derived (SW-only) — Post-workout extrema aggregation, summary/details gauge, telemetry time-series chart, and full-screen map scrubber presentation for already-recorded `SensorType.PEDAL_POWER_BALANCE` cycling telemetry without SQLite schema changes or hardware changes.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `PedalPowerBalanceMath.kt`, `PedalPowerBalanceSummary.kt`, `WorkoutDetailsPedalBalanceSection.kt`, `WorkoutDetailsData.kt`, `WorkoutDetails.kt`, `WorkoutData.kt`, `WorkoutDataMapper.kt`, `LiveWorkoutCardOverlay.kt`, `WorkoutDetailTabbedContent.kt`, `TrackerService.java`, `NonCausalAutoPauseController.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutRepository.kt`, `WorkoutCropExtremaRecomputer.kt`, `WorkoutSensorMergeRepository.kt`, `geo/PathPoint.kt`, `WorkoutPathCursorExtractor.kt`, `WorkoutMultiSourceSampleDiscovery.kt`, `MapModels.kt`, `TelemetryMetricGraph.kt`, `MetricChartSpec.kt`, `TelemetryMetricUtils.kt`, `TelemetryChartOrder.kt`, `TelemetryChartStack.kt`, `TelemetryChartsConfigSheet.kt`, `TelemetryOverlayComponents.kt`, `TelemetryGraphColorPreferences.kt`, `FullScreenWorkoutScrubberModels.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `values*/strings_workout_details.xml`
- **Localization Parity**: Reuses 9-locale `pedal_balance_left_marker` / `pedal_balance_right_marker` and `running_dynamics_summary_range_format`; adds 9-locale `graph_heading_pedal_power_balance`, `pedal_power_balance_extrema_label`, and `pedal_power_balance_summary_title` across `values*/strings_workout_details.xml` (zero emojis).
- **Rationale**: Cyclists recording dual-sided power meters need post-workout L/R Pedal Power Balance visibility across the Extrema table, Workout Summary & Details, Telemetry Charts, and Full-Screen Map Scrubber, protected from coasting (`POWER == 0`) 50/50 bias while keeping non-balance workouts clutter-free.
- **Description**:
  - **REQ-REV-030.1** (*Coasting-Guarded `PEDAL_POWER_BALANCE` Extrema Persistence & Table Row*): The system SHALL compute and persist `AVG`, `MIN`, and `MAX` extrema for `SensorType.PEDAL_POWER_BALANCE` across live recording, workout finish/recompute, crop, and sensor merge while excluding coasting samples with `POWER <= 0` or `POWER IS NULL` whenever a power channel is present, and render a compact single-line L/R balance row in the Extrema table when present.
  - **REQ-REV-030.2** (*Workout Summary & Details L/R Balance Gauge with Auto-Hide*): Workout Summary and Workout Details SHALL display the visual L/R Pedal Power Balance bar together with the average L/R readout (`e.g. 48% L / 52% R`) and min–max range whenever balance data exists (including `PathPoint` fallback for pre-backfill workouts), and hide the section completely when balance data is absent.
  - **REQ-REV-030.3** (*Aftermath Telemetry Chart with 50/50 Reference Line & Full-Screen Map Scrubber*): Aftermath Telemetry Charts and Full-Screen Workout Map Scrubber SHALL expose `PEDAL_POWER_BALANCE` whenever valid non-coasting balance samples exist, plotting a time-series curve centered symmetrically around a `50/50` reference line with L/R formatted scrub readouts and omitting the chart/chip when absent.
  - **REQ-REV-030.4** (*9-Locale Parity & Single-Line Ergonomics*): All new user-visible L/R Pedal Power Balance headings and labels SHALL be localized across all 9 supported locales without decorative emojis and render without mid-word wrapping or column clipping across Light, Dark, and AMOLED themes at `360.dp @ 1.3x`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a cycling workout with `PEDAL_POWER_BALANCE` samples during pedaling (`POWER > 0`, e.g. `52% R` -> `48% L / 52% R`) and coasting (`POWER == 0`, balance `50%`), *When* extrema are persisted on finish, recompute, crop, or merge, *Then* coasting samples are excluded from `AVG`/`MIN`/`MAX` and the Extrema table renders compact L/R split values with `[% L/R]` unit.
• *Given* a cycling workout with L/R Pedal Power Balance data, *When* viewing Workout Summary or Workout Details, *Then* `PedalPowerBalanceBar` renders with average (`48% L / 52% R`) and min–max range; *When* viewing a workout without balance data, *Then* the section, chart, and scrubber chip are completely hidden.
• *Given* a workout with `PEDAL_POWER_BALANCE` samples, *When* opening Telemetry Charts or Full-Screen Workout Map Scrubber, *Then* the `PEDAL_POWER_BALANCE` chart renders with a `50/50` reference line and `PedalPowerBalanceMath` L/R readouts, and the chart can be toggled/reordered in `TelemetryChartsConfigSheet`.

**Invariants**: Preserves Right-pedal percentage $P_R \in [0, 100]\%$ storage (`REQ-CON-022`), `PedalPowerBalanceMath` / `PedalPowerBalanceBar` live cockpit behavior (`REQ-UI-377`), `WorkoutDataMapper` single/batch symmetry (`Rule 20`), `WorkoutDetailTabbedContent.kt <= 1,500` LoC (`REQ-PRO-129.2`), canonical `Z1..Z6` physiological zone palette (`Rule 8.5`), and zero SQLite schema migrations. Keeps `ATT-6080` 360° Power Phase, PCO, TE/PS, and Seated/Standing visuals out of scope.

---

## 7. Cardio-Power Physiological Dynamics & Live HR Drift
*1st-order Output-Error Power-HR system identification, workout details/graph overlays, Athlete Profile longitudinal fitness trends, and real-time lag-compensated live HR drift.*

### REQ-REV-009: 1st-Order Dynamical Power-HR System Identification Engine, 5th Physiological School & In-App Explanation Sheet [Verified]
- **Tests**: `TST-REV-010`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PowerHrDynamicsCalculator.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `LegacyImportEngine.kt`, `TrackerService.java`, `TuningPreferencesDataStore.kt`, `PhysiologyModelsSection.kt`, `PowerHrDynamicsInfoDialog.kt`, `AdvancedTuningAccordion.kt`, `TrackOnMapAftermathViewModel.kt`, `WorkoutSummariesViewModel.kt` (`@JvmOverloads`)
- **Rationale**: Static ratios ($\text{EF}$ and $\text{Pw:Hr}$) fail on variable terrain by ignoring cardiorespiratory response latency ($\tau \approx 25\text{--}45\text{ s}$) and 4th-power NP inflation. A 1st-order Output-Error dynamical model extracts terrain-independent steady-state reference $\text{HR@200W}$, response lag $\tau$, aerobic gain $K$, and cardiac drift $\Delta\text{HR@200W}$.
- **Description**:
  - **REQ-REV-009.1.1** (*Fresh Calibration Window Identification*): For workouts with $\ge 20\text{ min}$ paired Power and HR streams, `PowerHrDynamicsCalculator` SHALL identify 1st-order Output-Error parameters ($\tau_{\text{start}}$, $\text{HR0}_{\text{start}}$, $K_{\text{start}}$, $\text{HR@200W}_{\text{start}}$, $R^2_{\text{start}}$, $\text{RMSE}_{\text{start}}$) over the fresh calibration window (active min 8–55).
  - **REQ-REV-009.1.2** (*End-of-Workout Window Identification*): `PowerHrDynamicsCalculator` SHALL identify end-of-workout parameters ($\tau_{\text{end}}$, $\text{HR0}_{\text{end}}$, $K_{\text{end}}$, $\text{HR@200W}_{\text{end}}$, $R^2_{\text{end}}$, $\text{RMSE}_{\text{end}}$) over the final 45 active minutes.
  - **REQ-REV-009.1.3** (*Drift Deltas & Fresh HR Trajectory*): `PowerHrDynamicsCalculator` SHALL compute drift deltas ($\Delta\text{HR@200W}$, $\Delta\tau$, $\Delta\text{HR}_0$) and the predicted fresh HR trajectory $\text{HR}_{\text{fresh}}(t)$.
  - **REQ-REV-009.1.4** (*Physiological Plausibility & Coupling Gates*): `PowerHrDynamicsCalculator` SHALL enforce active pedaling duration $\ge 15\text{ min}$ ($900\text{ s}$ with $P > 0$), $K \in [0.01, 0.45]\,\text{bpm/W}$, $\text{HR}_0 \in [30, 125]\,\text{bpm}$, and $R^2_{\text{start}} \ge 0.25$ before returning a valid record.
  - **REQ-REV-009.1.5** (*Filter State Warm-Up Propagation*): `PowerHrDynamicsCalculator.fitWindow` SHALL pre-warm filter state $x_k(\tau)$ by propagating from $t = 0$ to $\text{startIndex} - 1$ rather than seeding at `startIndex`.
  - **REQ-REV-009.1.6** (*Timestamp-Aware Interval Support*): Window boundaries and ODE simulation SHALL evaluate true clamped timestamp intervals $\Delta t_i \in [1\text{s}, 60\text{s}]$ derived from `TIME_ACTIVE` / `TIME_TOTAL`.
  - **REQ-REV-009.2.1** (*Live Recording Finalization Parity*): `TrackerService` SHALL finalize and persist cardio-power dynamics on workout completion.
  - **REQ-REV-009.2.2** (*File Import Computation Parity*): `LegacyImportEngine` SHALL compute and persist cardio-power dynamics for TCX, GPX, and FIT files with paired Power and HR.
  - **REQ-REV-009.2.3** (*Lazy Backfill & Bounded Background Migration*): `WorkoutRepository.getOrComputeCardioPowerDynamics` SHALL execute an indexed projected query ordered by `_id ASC`, track ineligible workout IDs in memory to skip redundant scans, update `WorkoutData` reactively, and provide bounded background backfill (`limit = 20`) invoked in `WorkoutSummariesViewModel` when `enableCardioPowerDynamics == true`.
  - **REQ-REV-009.3.1** (*`cardio_power_dynamics` Schema Table*): `WorkoutSummariesDatabaseManager.java` (DB v29) SHALL maintain table `cardio_power_dynamics` keyed on `workout_id INTEGER PRIMARY KEY REFERENCES WorkoutSummaries(_id) ON DELETE CASCADE`.
  - **REQ-REV-009.3.2** (*Repository CRUD Operations*): `WorkoutRepository.kt` SHALL expose `saveCardioPowerDynamics` and `getCardioPowerDynamics`.
  - **REQ-REV-009.4.1** (*5th Training School Preference Flag*): `TuningPreferencesDataStore.kt` SHALL expose `enableCardioPowerDynamics: Flow<Boolean>` (`enable_cardio_power_dynamics`, default `false` opt-in).
  - **REQ-REV-009.4.2** (*Physiology Models Accordion Toggle*): `PhysiologyModelsSection.kt` SHALL render the 5th accordion switch with localized title, subtitle, and Info button opening `PowerHrDynamicsInfoDialog`.
  - **REQ-REV-009.4.3** (*Collapsed Accordion Summary Parity*): `TuningSubtitleFormatter.formatPhysiologyModelsSubtitle` SHALL append localized `R.string.cardio_power_domain_label` when `enableCardioPowerDynamics` is active.
  - **REQ-REV-009.5** (*Explanation Sheet & 9-Locale Parity*): `PowerHrDynamicsInfoDialog.kt` (`AppModalBottomSheet`) SHALL explain $\tau$, $\text{HR@200W}$, $\Delta\text{HR@200W}$, $1/K$, and Fresh vs. Actual HR interpretation with 100% 9-locale string parity in `res/values*/strings_cardio_power.xml`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-REV-009`, targeting `WorkoutRepository.kt`, `PowerHrDynamicsCalculator.kt`, `AdvancedTuningAccordion.kt`, `TrackOnMapAftermathViewModel.kt`, and `WorkoutSummariesViewModel.kt`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-3904` (`1f70fb15`).
3. *Root Reason for Existing Formulation*: Added aftermath lazy backfill hooks, pre-warm propagation from $t=0$, and true $\Delta t$ integration.
4. *Preservation of Core Invariants*: Non-blocking execution, ODE stability ($\Delta t \in [1\text{s}, 60\text{s}]$), Java caller compatibility (`@JvmOverloads`), and 9-locale parity remain preserved.

**Acceptance Criteria**:
• *Given* a workout with $\ge 20\text{ min}$ paired Power+HR, *When* recorded, imported, or lazily backfilled, *Then* 1st-order OE parameters persist in `cardio_power_dynamics`.
• *Given* Advanced Settings -> *Physiology & Training Models*, *When* viewed, *Then* the 5th school toggle and Info sheet render cleanly and `TranslationParityTest` passes across 9 locales.

### REQ-REV-010: Cardio-Power Dynamics Details Row & Fresh Model HR Graph Overlay [Verified]
- **Tests**: `TST-REV-011`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutDataMapper.kt`, `WorkoutDetailsData.kt`, `WorkoutDetails.kt`, `CardioPowerDynamicsCard.kt`, `TelemetryMetricGraph.kt`, `WorkoutSummary.kt`, `WorkoutDetailTabbedContent.kt`, `PowerHrDynamicsCalculator.kt`, `TrackOnMapScreen.kt`
- **Rationale**: After identifying 1st-order dynamical Power-HR parameters (`ATT-3904`), athletes require visual presentation in workout details and interactive telemetry charts to evaluate submaximal aerobic economy, lag response, and cardiac drift.
- **Description**:
  - **REQ-REV-010.1** (*Domain Hydration*): `WorkoutDataMapper.kt` SHALL hydrate `CardioPowerDynamicsRecord?` into `WorkoutData` and `WorkoutDetailsData` from database persistence.
  - **REQ-REV-010.2.1** (*Single-Line Grouped Details Row*): In `WorkoutDetails.kt`, `CardioPowerDynamicsRow` SHALL follow `Design Guidelines §5.10` (`AltitudeRow` pattern) with left domain header column and single horizontal row of 3 `MetricItem`s (zero multi-row stacking or `FlowRow` pill clouds) separated by `HorizontalDivider(thickness = 0.5.dp)` and `padding(vertical = 4.dp)`.
  - **REQ-REV-010.2.2** (*Full Workout Details Card*): In `WorkoutDetailTabbedContent.kt`, `CardioPowerDynamicsCard` SHALL render under `WorkoutDetailSectionType.DETAILS` whenever `enableCardioPowerDynamics == true` and `workoutData.cardioPowerDynamics != null`, independent of `showCardioPowerInWorkoutSummary`.
  - **REQ-REV-010.3.1** (*Fresh HR Model Graph Overlay*): `TelemetryMetricGraph.kt` SHALL expose a `"Fresh HR Model"` toggle chip that draws predicted $\text{HR}_{\text{fresh}}(t)$ as a dashed cyan curve (`TTColor.Zone2`), shades cardiac drift ($\text{HR}_{\text{actual}} > \text{HR}_{\text{fresh}}$), and tints the calibration window (min 8–55).
  - **REQ-REV-010.3.2** (*Decimated Step Trajectory & Y-Axis Bounds*): `PowerHrDynamicsCalculator.kt` and `TelemetryMetricGraph.kt` SHALL simulate $\text{HR}_{\text{fresh}}(t)$ using clamped step timestamp deltas $\Delta t_i \in [1\text{s}, 60\text{s}]$ across decimated track points and include non-null `freshHrTrajectory` values in the `HEART_RATE` Y-axis bounds when active.
  - **REQ-REV-010.4.1** (*Progressive Disclosure Gating*): Cardio-power visual elements SHALL render strictly when `enableCardioPowerDynamics` is enabled and `cardioPowerDynamics != null`, omitting `< 20\text{ min}` or uncalibrated workouts with zero visual artifact.
  - **REQ-REV-010.4.2** (*Summary Card Preference Isolation*): `showCardioPowerInWorkoutSummary` SHALL gate compact workout list cards (`WorkoutSummary.kt`) only, without suppressing display in full Workout Details.
  - **REQ-REV-010.5** (*9-Locale Parity*): All cardio-power UI strings SHALL maintain 100% 9-locale parity in `res/values*/strings_cardio_power.xml`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-REV-010`, targeting `WorkoutDetailTabbedContent.kt`, `PowerHrDynamicsCalculator.kt`, and `TelemetryMetricGraph.kt`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-3905` (`1b33fcba`).
3. *Root Reason for Existing Formulation*: Connected `CardioPowerDynamicsCard` in full details, decoupled summary-only gating, and accounted for decimated $\Delta t$ and overlay Y-bounds.
4. *Preservation of Core Invariants*: §5.10 row compliance, ODE stability, and 9-locale parity remain preserved.

**Acceptance Criteria**:
• *Given* a workout with `cardioPowerDynamics` and `enableCardioPowerDynamics == true`, *When* viewing `WorkoutDetails`, `WorkoutDetailTabbedContent`, and `TelemetryMetricGraph` (*Fresh HR Model* toggled), *Then* the 3-metric row, details card, and dashed cyan $\text{HR}_{\text{fresh}}(t)$ overlay render cleanly without Y-axis clipping.
• *Given* `enableCardioPowerDynamics == false` or `< 20 min`, *When* rendered, *Then* all cardio-power visuals are omitted cleanly and `TranslationParityTest` passes.

### REQ-REV-011: Cardio-Power Longitudinal Fitness Trends in Athlete Profile [Verified]
- **Tests**: `TST-REV-012`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `CardioPowerTrendsCard.kt` (`SimpleDateFormat("yyyy-MM-dd HH:mm:ss")`, `PeriodsScreen.kt` untouched)
- **Rationale**: Monitoring aerobic fitness adaptations across weeks and months requires longitudinal trend plotting of fresh model parameters ($\text{HR@200W}$, $\tau$, $1/K$) for qualified workouts without requiring maximal exhaustion tests.
- **Description**:
  - **REQ-REV-011.1** (*Database Trend Query & Local Timezone Parsing*): `WorkoutSummariesDatabaseManager.java` SHALL provide a time-series query joining `cardio_power_dynamics` and `WorkoutSummaries` filtered by $R^2 \ge 0.50$, sorted ascending by workout start timestamp parsed in the device local timezone matching `WorkoutDataMapper`.
  - **REQ-REV-011.2.1** (*Cardio-Power Trends Card Visibility*): `AthleteProfileScreen.kt` (and dedicated Cardio-Power hub tab per `ATT-6720`) SHALL render `CardioPowerTrendsCard` when `enableCardioPowerDynamics == true`.
  - **REQ-REV-011.2.2** (*Metric, Range & Info Controls*): `CardioPowerTrendsCard` SHALL provide single-line non-wrapping metric pills ($\text{HR@200W}$, $\tau$, $1/K$), time range pills (`1M`, `3M`, `6M`, `1Y`, `All` with `athlete_profile_range_1m`), and a header `(i)` button opening `PowerHrDynamicsInfoDialog`.
  - **REQ-REV-011.3.1** (*Pre-Slice 30-Day Rolling Trend & Scatter Plot*): The canvas SHALL plot individual workout points and a 30-day moving average computed over the full chronological series prior to time-range slicing to eliminate left-edge truncation bias.
  - **REQ-REV-011.3.2** (*Explicit Axes & IQR Domain Clamping*): The canvas SHALL render explicit X-axis date ticks (`"dd.MM."` / `"MMM yy"`), Y-axis unit scale markers (`"bpm"`, `"s"`, `"W/bpm"`), and Tukey IQR domain clamping for $N \ge 4$.
  - **REQ-REV-011.3.3** (*Touch Scrubbing & Direction Subtitles*): The card SHALL support horizontal touch scrubbing via `ChartGestureDisambiguator` (rendering vertical cursor and value/date tooltip without stealing vertical scroll) and display semantic direction subtitles ($\text{HR@200W}$ lower=better, $\tau$ lower=faster, $1/K$ higher=more watts/bpm).
  - **REQ-REV-011.4.1** (*Reactive Workout Stream Refresh*): `AthleteProfileViewModel.kt` SHALL reactively collect `workoutRepository.allWorkouts` to refresh `cardioTrendSamples` and `workoutLoadSamples` when workouts finish, import, backfill, or delete.
  - **REQ-REV-011.4.2** (*9-Locale Cardio-Power Parity*): All newly introduced UI strings SHALL reside in `res/values*/strings_cardio_power.xml` with 100% 9-locale parity and zero inline emojis.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-REV-011`, targeting `WorkoutSummariesDatabaseManager.java`, `AthleteProfileViewModel.kt`, and `CardioPowerTrendsCard.kt`.
2. *Historical Origin & Commit Trace*: Added in `ATT-3906` (`178589a7`).
3. *Root Reason for Existing Formulation*: Computed rolling trend prior to range slicing and fixed local-timezone timestamp parsing.
4. *Preservation of Core Invariants*: $R^2 \ge 0.50$, Tukey IQR clamping, 30-day moving window, `PeriodsScreen.kt` isolation, and 9-locale parity remain preserved.

**Acceptance Criteria**:
• *Given* workouts with $R^2 \ge 0.50$ and `enableCardioPowerDynamics == true`, *When* opening Athlete Profile and switching metrics/ranges or dragging horizontally, *Then* scatter points, pre-sliced 30-day trend curve, explicit axes, and scrub tooltip render smoothly; zero qualifying rides show a clean empty state.

**Invariants**: `PeriodsScreen.kt` unmodified; `TranslationParityTest` passes across 9 locales.

### REQ-REV-012: Real-Time Live HR Drift Metric & Tracking Cockpit Integration [Verified]
- **Tests**: `TST-REV-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SensorType.java`, `CyclingPowerMetricsDevice.java`, `ActivityType.java`, `SignedIntegerFormatter.java`, `TrackingViewModel.kt`, `SensorFieldState.kt`, `EditSensorFieldViewModel.kt`, `res/values*/strings_cardio_power.xml`
- **Rationale**: Real-time lag-compensated cardiac drift ($\text{HR}_{\text{actual}}(t) - \text{HR}_{\text{fresh\_model}}(t)$) at 1 Hz in `CyclingPowerMetricsDevice.java` gives cyclists immediate power-normalized feedback on autonomic decoupling and thermal stress.
- **Description**:
  - **REQ-REV-012.1.1** (*`LIVE_HR_DRIFT` Sensor Definition*): `SensorType.LIVE_HR_DRIFT` SHALL be defined under `SensorCategory.HEART_RATE_AND_ENERGY` with `live_hr_drift` / `live_hr_drift_short`, `units_heart_rate`, `SensorValueType.INTEGER`, `filteringPossible = true`, `SignedIntegerFormatter`, and `R.drawable.ic_heart_rate`.
  - **REQ-REV-012.1.2** (*Cycling Power Activity Scoping*): `LIVE_HR_DRIFT` SHALL be scoped strictly to `BIKE_POWER` in `ActivityType.getSensorTypeArray()`.
  - **REQ-REV-012.2.1** (*Feature & Dual-Sensor Gating*): `LIVE_HR_DRIFT` computation SHALL require `enableCardioPowerDynamics == true` and simultaneous active `POWER` and `HR` streams, publishing `null` whenever either is absent (`Rule 52`).
  - **REQ-REV-012.2.2** (*Session Baseline Caching*): In `resetSession()`, baseline parameters $(\tau, \text{HR}_0, K)$ (30-day rolling average of $R^2 \ge 0.50$ rides, fallback $40.0\text{ s}, 90.0\text{ bpm}, 0.20\text{ bpm/W}$) and `enableCardioPowerDynamics` SHALL be cached with zero SQLite or DataStore reads on the 1-Hz loop.
  - **REQ-REV-012.2.3** (*1-Hz Discrete State Propagation*): At 1 Hz during active tracking ($P \ge 0\text{ W}$, $\text{HR} > 0$), `CyclingPowerMetricsDevice` SHALL propagate $x_k = \alpha x_{k-1} + (1 - \alpha) P_k$ ($\alpha = e^{-1/\tau}$), compute $\widehat{\text{HR}}_k = \text{HR}_0 + K x_k$, and compute residual $\text{drift}_k = \text{HR}_k - \widehat{\text{HR}}_k$.
  - **REQ-REV-012.2.4** (*In-Ride Fresh Model Calibration*): Between active minutes 8 and 25, when $\ge 600\text{ s}$ of paired $(P_k, \text{HR}_k)$ samples are buffered, `PowerHrDynamicsCalculator.fitWindow()` SHALL update the session baseline whenever $R^2 \ge 0.50$.
  - **REQ-REV-012.2.5** (*Growing Warm-Up Smoothing Window*): The published drift value SHALL average available residual samples over a 30-sample rolling FIFO window (`Rule 40`) during warm-up to avoid initial `"--"` delays.
  - **REQ-REV-012.2.6** (*Reset & Long-Pause Hygiene*): Constructor and `resetSession()` SHALL clear state accumulators (`Rule 51`), flushing the residual smoothing window on pauses $> 30\text{ s}$.
  - **REQ-REV-012.3.1** (*Tracking Cockpit Grid Selection*): `SensorType.LIVE_HR_DRIFT` SHALL be selectable in any tracking cockpit grid cell (`SensorFieldState.kt`, `EditSensorFieldViewModel.kt`).
  - **REQ-REV-012.3.2** (*Semantic Drift Color-Coding*): In `TrackingViewModel.kt`, drift values SHALL color-code $\le +5.0\text{ bpm}$ (`TTColor.Zone2`), $+5.0 < \text{drift} \le +10.0\text{ bpm}$ (`TTColor.Zone3`), and $> +10.0\text{ bpm}$ (`TTColor.Zone4`), with negative drift rendered cleanly.
  - **REQ-REV-012.4** (*9-Locale Parity*): `live_hr_drift` and `live_hr_drift_short` SHALL maintain 100% 9-locale parity in `res/values*/strings_cardio_power.xml` with zero inline emojis.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-REV-012`, targeting `CyclingPowerMetricsDevice.java`, `ActivityType.java`, and `TrackingViewModel.kt`.
2. *Historical Origin & Commit Trace*: Added in `ATT-3907` (`11197f2b`).
3. *Root Reason for Existing Formulation*: Cached baselines in `resetSession()`, restricted to `BIKE_POWER`, and standardized $+5/+10\text{ bpm}$ zone cutoffs.
4. *Preservation of Core Invariants*: Discrete lag compensation, 30s rolling smoothing, and null safety on absent sensors remain preserved without 1-Hz I/O blocking.

**Acceptance Criteria**:
• *Given* active `BIKE_POWER` Power+HR streams with `enableCardioPowerDynamics == true`, *When* tracking progresses past minute 25 and drift crosses $+5/+10\text{ bpm}$, *Then* `LIVE_HR_DRIFT` publishes at 1 Hz with zero 1-Hz SQLite queries, adapts baseline when $R^2 \ge 0.50$, updates semantic colors, and emits `null` when sensors drop or in non-power sports.

---

## 8. Retired & Superseded Requirements (Traceability Archive)
*Terminal archive preserving 100% `@Req`, `TST-*`, and `SYSREQ-*` traceability for excised capabilities (`[Retired]`) and consolidated bug-fix delta requirements (`[Superseded]`) per `docs/coding_standards.md` §5.14 (`REQ-PRO-161`). Currently no `REV` requirements are retired or superseded.*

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
| `1.0.32` | 2026-12-09 | Lane 2 Author (`ATT-10308`, `--as agent1`) | `ATT-10308` | Added `[Planned]` `REQ-REV-028` (`REQ-REV-028.1`..`REQ-REV-028.4`) for Aftermath `STEP_LENGTH`, `VERTICAL_RATIO`, `GROUND_CONTACT_BALANCE`, and `TEMPERATURE` charts, multi-sensor source overlays across all Running Dynamics (incl. `VO`/`GCT`) and `TEMPERATURE`, full-screen map scrubber parity, and 9-locale parity. |
| `1.0.33` | 2026-12-09 | Lane 2 Author (`ATT-10308`, `--as agent1`) | `ATT-10308` | Promoted `REQ-REV-028` (`REQ-REV-028.1`..`REQ-REV-028.4`) to `[Verified]` after `119/119` targeted unit, Robolectric Compose UI, localization parity, theme centralization, and architecture contract tests PASS across 12 suites (`0` compiler warnings in touched files; `WorkoutRepository.kt` `5,051 <= 5,117` LoC; `TelemetryMetricGraph.kt` `1,862 <= 1,965` LoC), 4 Light/Dark/AMOLED `en`/`de`/`pl` `360.dp @ 1.3x` Robolectric screenshots + 4 live `emulator-5554` Light/Dark/Full-Screen Scrubber screenshots (`LOGCAT_CRASH_LEN=0`) inspected via `read_file` (`Rule 8.5`), and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10308/`. |
| `1.0.34` | 2026-12-12 | Lane 2 Author (`ATT-8194`, `--as agent1`) | `ATT-8194` | Added `[Planned]` `REQ-REV-029` (`.1`–`.3`, linked to `TST-REV-029`) for Aftermath collapsible/reorderable `RunningDynamicsSummaryCard` (`WorkoutDetailSectionType.RUNNING_DYNAMICS`, `v6| -> v7|` tab migration), workout avg & min/max + 5-tier form badges + visual L/R GCT Balance symmetry bar, strict cycling/zero-data visibility gating, and 9-locale parity. |
| `1.0.35` | 2026-12-12 | Lane 2 Author (`ATT-8194`, `--as agent1`) | `ATT-8194` | Promoted `REQ-REV-029` (`.1`–`.3`, symmetric with `TST-REV-029` `v1.0.38`) to `[Verified]` after `128/128 PASS` across 11 targeted suites (`RunningDynamicsSummaryCardUiTest` `4/4`, `WorkoutDetailTabsTest` `25/25`, `WorkoutDataMappingSymmetryTest` `12/12`, `WorkoutDetailPowerCurveTabUiTest` `4/4`, `ActivityCarriageSyncBarUiTest` `8/8`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`, `ArchitectureConformanceContractTest` `15/15`), `Rule 8.5` visual audits, and live `emulator-5554` Light/Dark verification (`LOGCAT_CRASH_LEN=0`). |
| `1.0.36` | 2026-12-16 | Lane 3 Author (`ATT-10444`, `--as agent1`) | `ATT-10444` | Wave 1 feature-structured `Q1`–`Q5` restructuring (`REQ-PRO-161` / `ATT-9522`): organized all `28` REQs into `7` functional capability sections + `1` archive section, decomposed all `54` bundled multi-`SHALL`/`MUST` clauses into atomic single-`SHALL` numbered sub-requirements, relocated all `34` implementation/process-constraint leakages out of normative `- **Description**:` clauses into `- **Implementation**:`/`- **Invariants**:` (`0` violations), and preserved 100% of `REQ-REV-*`, `TST-REV-*`, and `SYSREQ-*` traceability links. |
| `1.0.37` | 2026-12-23 | Lane 2 Author (`ATT-10733`, `--as agent1`) | `ATT-10733` | Refined `REQ-REV-026.1.2` and `REQ-REV-027.2.2` (`[Planned]`, with Chesterton's Fence audit): adopt shared numeric segmented `HH:MM:SS` `DurationInput` across `ManualRaceEntrySheet` Official Time and all 5 `TriathlonSplitsEditorSection` split time fields with auto-advance, empty-segment backspace return, blank `< 1h` hours, smart paste normalization, `MM/SS < 60` & non-zero validation, untouched sub-second preservation, and `360dp @ 1.3x` responsive layout (`N/A - 0 string changes`). |
| `1.0.38` | 2026-12-23 | Lane 2 Author (`ATT-10733`, `--as agent1`) | `ATT-10733` | Promoted `REQ-REV-026` (`REQ-REV-026.1.2`) and `REQ-REV-027` (`REQ-REV-027.2.2`) to `[Verified]` following `53/53` targeted unit & Robolectric Compose UI tests PASS across 7 suites (`DurationInputTest` `6/6`, `ManualRaceEntryUiTest` `9/9`, `TriathlonRaceUiTest` `7/7`, `OfficialRaceResultUiTest` `7/7`, `RaceResultFormStateTest` `9/9`, `EditWorkoutRaceResultViewModelTest` `7/7`, `ManualRaceEntryTest` `8/8`), `:app:detekt` `0` issues, `0` touched compiler warnings, `Rule 8.5` `read_file` visual verification (`de` `360dp @ 1.3x` Light + `en` Dark/AMOLED), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10733/`). |
| `1.0.39` | 2026-12-23 | Lane 2 Author (`ATT-10736`, `--as agent1`) | `ATT-10736` | Refined `REQ-REV-019` (`.3.1`, `.5.1`), `REQ-REV-020` (`.3.1`, `.3.2`), `REQ-REV-026` (`.1.1`, `.3.2`), and `REQ-REV-027` (`.3.1`) (`[Planned]`, with Chesterton's Fence audit): prefer linked `RaceResult` sport icon/label (`TRIATHLON`) & non-blank `eventName` on `MilestoneWorkoutCard`; replace dual inline `48.dp` Edit/Delete buttons on standalone `EvaluatedRaceEntryCard` rows with a compact `⋮` overflow `DropdownMenu` + `FlowRow` non-truncating pace & 2-line titles (`360.dp @ 1.3x`); smart-default `Platzierungsverlauf` to `Rank #` when `Top %` `< 2` & `Rank #` `>= 2`; update German `race_result_gender_category` to `"M/W"`; scope `+` FAB strictly to **Races -> List** (hidden on **History & Trends** and **Epics**). |
| `1.0.40` | 2026-12-23 | Lane 2 Author (`ATT-10736`, `--as agent1`) | `ATT-10736` | Promoted `REQ-REV-019`, `REQ-REV-020`, `REQ-REV-026`, and `REQ-REV-027` to `[Verified]` following `93/93` targeted unit, Robolectric Compose UI, and 9-locale `TranslationParityTest` PASS across 11 suites (`0` touched compiler warnings), `Rule 8.5` `read_file` visual verification (`de` `360.dp @ 1.3x` Light + `en` Light/Dark), live `emulator-5554` verification (FAB visible on List, hidden on History & Trends, `0` crashes), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10736/`). |
| `1.0.41` | 2026-12-23 | Lane 2 Author (`ATT-10737`, `--as agent1`) | `ATT-10737` | Refined `REQ-REV-019`, `REQ-REV-020`, `REQ-REV-026`, and `REQ-REV-027` (`[Planned]`, with Chesterton's Fence audit): trophy-grade Race cards (`titleLarge` `tnum` Official Finish Time hero, structured compact Triathlon split strip, zero redundant `Wettkampf`/`Episch`/`Historischer Eintrag` pills, lightweight muted integrated notes without nested box), harmonized aTrainingTracker Blue M3/`TTColor` palette & aligned 2×2 metric order across Races & Epics, smart Hall-of-Fame (omitting misleading `Hoch` in favor of sport-scoped discipline breakdown chips; omitting `0` Podium columns in Trends with sport-scoped totals), populated sport filters & chronological year dividers in **Races -> List**, story-forward Epics framing & 2-line excerpt, and scrolled translucent status-bar fade scrim in `CollapsingTabHeaderScaffold`. |
| `1.0.42` | 2026-12-23 | Lane 2 Author (`ATT-10737`, `--as agent1`) | `ATT-10737` | Promoted `REQ-REV-019`, `REQ-REV-020`, `REQ-REV-026`, and `REQ-REV-027` to `[Verified]` following `103/103` targeted unit, Robolectric Compose UI, 9-locale `TranslationParityTest`, and `ThemeColorCentralizationAuditTest` PASS across 12 suites, `:app:detekt` `0` findings, `0` modified-file compiler warnings, `Rule 8.5` `read_file` visual verification (`Light/Dark/AMOLED`, `de` `360dp @ 1.3x` stress, live `emulator-5554` scrolled scrim & filter flows with `0` crashes/ANRs), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10737/`). |
| `1.0.43` | 2026-12-23 | Lane 2 Author (`ATT-10738`, `--as agent1`) | `ATT-10738` | Refined `REQ-REV-020` (`.2.2`, `.3.1`) and `REQ-REV-027` (`.3.1`, `.3.2`, added atomic `.3.3`) (`[Planned]`, with Chesterton's Fence audit): adaptive non-overlapping `3–5` intermediate X-axis year/date ticks + subtle vertical gridlines on both `Offizielle Zeitentwicklung` and `Platzierungsverlauf` (`360.dp @ 1.3x`), compact Triathlon discipline selector (`Total | Swim | Bike | Run`) gated on `>= 2` split-bearing races with leg split progression (`Höher = schneller`), Gold leg PB, unit-aware leg pace/speed (`min/100m`/`min/100yd`, `km/h`/`mile/h`, `min/km`/`min/mile`), missing-split skipping, compact Swim/Bike/Run split breakdown inside `SelectedRacePointBanner`, and 9-locale parity (`3` keys). |
| `1.0.44` | 2026-12-23 | Lane 2 Author (`ATT-10738`, `--as agent1`) | `ATT-10738` | Promoted `REQ-REV-020` and `REQ-REV-027` to `[Verified]` following `79/79` targeted unit, Robolectric Compose UI, 9-locale `TranslationParityTest`, and `ThemeColorCentralizationAuditTest` PASS across 7 suites (`RaceHistoryEvaluatorTest` `13/13`, `RaceHistoryEvaluationUiTest` `15/15`, `RacesAndEpicsUiTest` `18/18`, `TriathlonRaceUiTest` `7/7`, `OfficialRaceResultUiTest` `7/7`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `7/7`), `:app:detekt` `0` findings, `0` touched compiler warnings, `6` `Rule 8.5` PNGs (`de` `360.dp @ 1.3x`, Light/Dark/AMOLED, and live `emulator-5554` multi-year HM + Full Triathlon Bike/Swim with `0` crashes/ANRs) inspected via `read_file`, and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10738/`). |
| `1.0.45` | 2026-12-28 | Lane 2 Author (`ATT-10993`, `--as agent1`) | `ATT-10993` | Added `[Planned]` `REQ-REV-030` (`.1`–`.4`, linked to `TST-REV-030`) for Aftermath L/R Pedal Power Balance across coasting-guarded extrema persistence & Extrema table, shared Workout Summary/Details `PedalPowerBalanceBar` with auto-hide, Aftermath Telemetry Chart with `50/50` reference line, Full-Screen Map Scrubber, and 9-locale localization parity. |
| `1.0.46` | 2026-12-28 | Lane 3 Author (`ATT-10993`, `--as agent1`) | `ATT-10993` | Promoted `REQ-REV-030` (`.1`–`.4`, symmetric with `TST-REV-030` `v1.0.49`) to `[Verified]` following `57/57` targeted unit, Robolectric Compose UI, and 9-locale `TranslationParityTest` PASS across 9 suites (`PedalPowerBalanceExtremaAndSummaryTest` `4/4`, `PedalPowerBalanceUiTest` `3/3`, `WorkoutDataMapperExtremaTest` `4/4`, `PedalPowerBalanceChartAndScrubberTest` `2/2`, `TelemetryChartStackVisibilityTest` `9/9`, `MetricChartSpecRegistryTest` `6/6`, `WorkoutCropExtremaRecomputerTest` `11/11`, `PedalPowerBalanceMathTest` `6/6`, `TranslationParityTest` `12/12`), `6` `Rule 8.5` PNGs (`4` live `emulator-5554` EN + DE stress locale covering Details/Extrema, `50/50` Telemetry Chart with coasting gap & Map Scrubber readout + `2` Robolectric `en`/`de` `360.dp @ 1.3x` Light/Dark, `LOGCAT_CRASH_COUNT=0`) inspected via `read_file`, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10993/`. |
