# Living Requirements: UI Components & Design System (Part 3 of 5)

**Document ID**: `DOC-REQ-UI-P3`  
**Version**: 1.0.8  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW50 @ 8589c9ef  
**Working-Tip-State**: Reviewed (delta since 8589c9ef)  

**Domain**: `ui_design_system_part3`  
**Prefixes**: `UI`, `UNT`  
**Scope**: Jetpack Compose design system, UI components, typography, dialogs, gestures, and layout contracts.  
**Total Requirements**: 75

---

## 1. Tracking Cockpit, Live Segments, Live Climbs & In-Ride Overlays
*Cockpit grids, LiveSegmentSheet, LiveClimbSheet, fork/turn prompts, and in-ride navigation overlays.*

### REQ-UI-282: Mid-Ride Route Selector Return Navigation Entry Point & App-Consistent Take Me Home UI Styling [Verified]
- **Tests**: `TST-UI-242`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Rationale**: The system SHALL conditionally present a dedicated "Take Me Home" (Heimweg) entry card in the Route Selector bottom sheet when opened during an active tracking session (mid-ride), harmonize all return navigation UI components with Rule 23 design tokens, eliminate raw emojis, and enforce 100% 9-language localization parity (ATT-2462).
- **Description**:
  1. *Mid-Ride Heimweg Entry Point in Route Selector (`RouteSelectorSheet.kt`) (`REQ-UI-282.1`)*: `RouteSelectorModalBottomSheet` and `RouteSelectorContent` SHALL support conditional rendering of a dedicated "Take Me Home" entry card when opened mid-ride via parameter `isMidRide: Boolean = false` and callback `onTakeMeHome: (() -> Unit)? = null`.
  2. *Mid-Ride Heimweg Entry Point in Route Selector (`RouteSelectorSheet.kt`) (`REQ-UI-282.2`)*: When `isMidRide == true` and `onTakeMeHome != null`, `RouteSelectorContent` SHALL render `MidRideHeimwegCard` above the candidate route list.
  3. *Mid-Ride Heimweg Entry Point in Route Selector (`RouteSelectorSheet.kt`) (`REQ-UI-282.3`)*: `MidRideHeimwegCard` SHALL follow Rule 23 design tokens: `RoundedCornerShape(12.dp)`, subtle green border accent `BorderStroke(1.dp, TTColor.RouteSelected.copy(alpha = 0.35f))`, container background `MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)`, branded 36.dp icon box with 8.dp radius housing `Icons.Default.Home` tinted `TTColor.RouteSelected`, title `@string/nav_take_me_home`, and subtitle `@string/nav_home_destination_desc`.
  4. *Mid-Ride Heimweg Entry Point in Route Selector (`RouteSelectorSheet.kt`) (`REQ-UI-282.4`)*: Tapping the card SHALL invoke `onTakeMeHome()` and dismiss the sheet.
  5. *Mid-Ride Heimweg Entry Point in Route Selector (`RouteSelectorSheet.kt`) (`REQ-UI-282.5`)*: When `isMidRide == false`, `MidRideHeimwegCard` SHALL NOT be rendered, preserving the clean pre-ride route list contract (`REQ-UI-280`).
  6. *Harmonized ReturnNavigationHud (`ReturnNavigationHud.kt`) (`REQ-UI-282.6`)*: Raw emoji `🏠` SHALL be completely excised from the title text and anywhere in `ReturnNavigationHud.kt`.
  7. *Harmonized ReturnNavigationHud (`ReturnNavigationHud.kt`) (`REQ-UI-282.7`)*: Container shape SHALL be `RoundedCornerShape(12.dp)` with `BorderStroke(1.dp, TTColor.RouteSelected.copy(alpha = 0.35f))`.
  8. *Harmonized ReturnNavigationHud (`ReturnNavigationHud.kt`) (`REQ-UI-282.8`)*: Background SHALL use `MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)` with full dynamic Light, Dark, and AMOLED theme compliance.
  9. *Harmonized ReturnNavigationHud (`ReturnNavigationHud.kt`) (`REQ-UI-282.9`)*: Destination icon SHALL use `Icons.Default.Home` (tinted `TTColor.RouteSelected` or `MaterialTheme.colorScheme.primary`) when `isHomeDestination == true`.
  10. *Harmonized ReturnNavigationHud (`ReturnNavigationHud.kt`) (`REQ-UI-282.10`)*: Typography SHALL use standard `MaterialTheme.typography.titleSmall` and `bodyMedium` with `FontWeight.SemiBold`.
  11. *Harmonized ReturnNavigationHud (`ReturnNavigationHud.kt`) (`REQ-UI-282.11`)*: Dismiss button SHALL use `Icons.Default.Close` with localized description `@string/nav_stop_return`.
  12. *Cockpit Integration Site (`TrackingTabsScreen.kt`) (`REQ-UI-282.12`)*: `TrackingTabsScreen.kt` SHALL evaluate mid-ride tracking state: `isMidRide = trackingMode == TrackingMode.TRACKING`.
  13. *Cockpit Integration Site (`TrackingTabsScreen.kt`) (`REQ-UI-282.13`)*: `TrackingTabsScreen.kt` SHALL supply `isMidRide = isMidRide` and `onTakeMeHome = { returnNavRepo.startTakeMeHome(); showRouteSelectorSheet = false }` to `RouteSelectorModalBottomSheet`.
  14. *100% 9-Language Localization Parity (`REQ-UI-282.14`)*: All strings (`nav_take_me_home`, `nav_home_destination_desc`, `nav_stop_return`) SHALL be defined across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Amends `REQ-MAP-029` Clause 5 (*"Take Me Home" Entry Points & Visual HUD Presentation*) and interfaces with `REQ-UI-280` (*Streamlined Route Selector*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1953`, Sprint `2026-40.16` (commit `0994f794`), and Ticket `ATT-2459`, Sprint `2026-41.1` (commit `cf4aafd8`).
3. *Root Reason for Existing Formulation*: ATT-1953 originally placed the Heimweg card unconditionally in the route selector. ATT-2459 removed it because it was confusing at workout start. The user decision in ATT-2462 refines this: Heimweg belongs in the Route Selector only mid-ride, where athletes naturally look for a way back.
4. *Preservation of Core Invariants*: Unconfigured workout start retains the clean proximity list without Heimweg card; active route banners, candidate auto-detection, and cancellation remain completely untouched; 100% full-suite test pass rate is strictly maintained.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete on `ControlTrackingScreen` before starting a workout (`TrackingMode.IDLE` or `READY`),
• *When* opening the Route Selector sheet,
• *Then* `MidRideHeimwegCard` SHALL NOT be visible.
• *Given* an athlete during an active or paused tracking session (`TrackingMode.TRACKING` or `PAUSED`),
• *When* opening the Route Selector sheet,
• *Then* `MidRideHeimwegCard` SHALL be displayed above the route list with a 12.dp shape, green border accent, and Home icon.
• *When* the athlete taps `MidRideHeimwegCard`,
• *Then* `onTakeMeHome` SHALL be invoked, starting return navigation, and the sheet SHALL dismiss.
• *Given* `ReturnNavigationHud`,
• *When* rendering return navigation metrics,
• *Then* no emoji `🏠` SHALL appear in the title, and the card SHALL render with a 12.dp rounded corner shape and subtle green border stroke.
• *Given* all 9 supported locales,
• *When* translation parity test runs,
• *Then* zero missing entries and zero format specifier mismatches SHALL occur.

**Invariants**: Clean pre-ride list contract of ATT-2459, active route banners, auto-detection, and 100% test pass rate MUST NOT be broken.

### REQ-UI-287: Navigation Cue Auto-Dismiss Duration, Countdown Distance & Expert Settings Configuration (Solid Opaque Overlays) [Verified]
- **Tests**: `TST-UI-247`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TuningPreferencesDataStore.kt`, `NavigationSection.kt`, `AdvancedTuningDialog.kt`, `AdvancedTuningAccordion.kt`, `TurnPromptBanner.kt`, `SensorGridScreen.kt`, `ForkDecisionCard.kt`, `ReturnNavigationHud.kt`
- **Rationale**: The system SHALL render all in-ride navigation cue banners, return navigation HUDs, and fork decision cards with permanently solid (100% opaque) container surfaces, remove the navigation cue transparency slider from Advanced Settings, and maintain configurable auto-dismiss duration and turn cue countdown distance in Expert Settings (ATT-2632, ATT-3321, ATT-3322, ATT-3325, ATT-3450, amending `REQ-UI-287`, `REQ-UI-321`, `REQ-UI-324`, and `docs/design_guidelines.md` § 1.4 & § 5.7).
- **Description**:
  1. *Preference DataStore Persistence (`TuningPreferencesDataStore.kt`) (`REQ-UI-287.1`)*: The system SHALL deprecate `KEY_NAVIGATION_CUE_TRANSPARENCY` and ensure `TuningConfig.navigationCueTransparency` defaults to `1.0f` (100% solid opacity).
  2. *Preference DataStore Persistence (`TuningPreferencesDataStore.kt`) (`REQ-UI-287.2`)*: The system SHALL define `KEY_NAVIGATION_CUE_DISMISS_DURATION_SEC` (Int) with default `4` seconds, supporting all integer values from `1s` to `10s` with 1s steps (ATT-3450).
  3. *Preference DataStore Persistence (`TuningPreferencesDataStore.kt`) (`REQ-UI-287.3`)*: Legacy user profiles with `0` stored SHALL automatically fall back to `DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC` (`4` seconds).
  4. *Preference DataStore Persistence (`TuningPreferencesDataStore.kt`) (`REQ-UI-287.4`)*: Out-of-bounds values SHALL be clamped to `[1, 10]`.
  5. *Preference DataStore Persistence (`TuningPreferencesDataStore.kt`) (`REQ-UI-287.5`)*: The system SHALL define `KEY_TURN_CUE_COUNTDOWN_DISTANCE` (Float) with default `100.0f` (100 m), clamped to `[30.0f, 300.0f]`, with dedicated mutator `updateTurnCueCountdownDistanceMeters(distanceMeters: Float)`.
  6. *Preference DataStore Persistence (`TuningPreferencesDataStore.kt`) (`REQ-UI-287.6`)*: `TuningConfig` SHALL expose `navigationCueDismissDurationSec: Int`, `turnCueCountdownDistanceMeters: Float`, and deprecated `navigationCueTransparency: Float = 1.0f`.
  7. *Preference DataStore Persistence (`TuningPreferencesDataStore.kt`) (`REQ-UI-287.7`)*: Atomic factory reset (`resetToDefaults()`) SHALL restore default values `4`s, `100.0f`m, and `1.0f` opacity.
  8. *Expert Settings UI (`NavigationSection.kt`, `AdvancedTuningDialog.kt`) (`REQ-UI-287.8`)*: The obsolete "Navigation Cue Transparency" (*Transparenz der Navigationshinweise*) slider SHALL be completely removed from `NavigationSection.kt` and `AdvancedTuningDialog.kt`.
  9. *Expert Settings UI (`NavigationSection.kt`, `AdvancedTuningDialog.kt`) (`REQ-UI-287.9`)*: `NavigationSection.kt` SHALL expose a `TuningSliderItem` for "Navigation Cue Dismiss Duration" (*Anzeigedauer der Navigationshinweise*) spanning `1s` to `10s` with 1s steps (default 4s), formatted uniformly as `"${sec}s"`, with NO `FilterChip` items rendered, eliminating multi-line wrapping per `docs/design_guidelines.md` § 1.4 (ATT-3450).
  10. *Expert Settings UI (`NavigationSection.kt`, `AdvancedTuningDialog.kt`) (`REQ-UI-287.10`)*: `NavigationSection.kt` SHALL expose a `TuningSliderItem` for "Navigation Cue Distance" (*Distanz für Abbiegehinweise*) spanning `30 m` to `300 m` with 26 steps (10 m increments, default 100 m, snapping to the nearest 10 m).
  11. *Expert Settings UI (`NavigationSection.kt`, `AdvancedTuningDialog.kt`) (`REQ-UI-287.11`)*: `TuningSubtitleFormatter.formatNavigationSubtitle()` SHALL format an informative live summary subtitle incorporating dismiss duration and route proximity radius without a transparency percentage token (e.g. `"4s, 1.0 km"` or `"10s, 1.0 km"`).
  12. *Runtime HUD Application (`REQ-UI-287.12`)*: `TurnPromptBanner.kt` container surfaces SHALL render 100% solid (opaque `surfaceContainer` when approaching, `primaryContainer` when `isTurnNow`, and `errorContainer` when off-route), accompanied by a subtle Royal Blue border accent (`BorderStroke(1.dp, TTColor.RouteActiveNavigation.copy(alpha = 0.5f))`) per `docs/design_guidelines.md` Section 5.4 & 5.7.
  13. *Runtime HUD Application (`REQ-UI-287.13`)*: When approaching a cue or transitioning to `isTurnNow`, the banner SHALL initiate an auto-dismiss countdown timer and smoothly animate out when `dismissDurationSec` ($1 \dots 10\text{ s}$) elapses, guaranteeing turn banners never permanently occlude the cockpit and map viewport (ATT-3325, ATT-3450).
  14. *Runtime HUD Application (`REQ-UI-287.14`)*: Changing the upcoming cue or transitioning between `APPROACHING` and `TURN_NOW` SHALL reset the auto-dismiss timer and restore banner visibility. In `TurnByTurnNavigationEngine.kt`, `countdownThreshold` evaluates dynamically to `tuningConfig.turnCueCountdownDistanceMeters.toDouble()`, triggering `isApproaching = true` when distance to upcoming cue $\le \text{countdownThreshold}$.
  15. *Visual Consistency & Extended Overlays (`REQ-UI-287.15`)*: `ForkDecisionCard.kt` and `ReturnNavigationHud.kt` SHALL render with solid 100% opaque Material 3 container surfaces to guarantee crisp legibility under all outdoor ambient lighting conditions without background map bleed-through.
  16. *Obsolete String Excision (`REQ-UI-287.16`)*: Obsolete transparency and persistent notification strings SHALL be excised across all resource files.
  17. *100% 9-Language Localization Parity (`REQ-UI-287.17`)*: All active preference titles, descriptions, and duration labels SHALL be localized across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-UI-287` (*Navigation Cue Overlay Transparency, Dismiss Duration & Expert Settings Configuration*), amending Clauses 1, 2, 3, 4, and `REQ-UI-321` Clause 3, `REQ-UI-324` Clause 3.
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-41.2 (`ATT-2632`, commit `8e6bcfc5`), and integrated into top-level spatial overlays in Sprint 2026-41.3 (`ATT-2874`, commit `00687108` / `REQ-UI-321`; `ATT-2938`, commit `479c3d9a` / `REQ-MAP-039`; `ATT-2941`, commit `68b48574` / `REQ-UI-324`). Amended in Sprint 2026-42.1 (`ATT-3321`, `ATT-3322`, `ATT-3325`) and Sprint 2026-42.2 (`ATT-3450`).
3. *Root Reason for Existing Formulation*: In ATT-2632, semi-transparency and indefinite persistent banners were introduced. In ATT-3325, persistent banners were replaced with 10s using FilterChips. In ATT-3450, FilterChips were replaced with TuningSliderItem spanning 1s to 10s to eliminate multi-line wrapping and conform to `docs/design_guidelines.md` § 1.4.
4. *Preservation of Core Invariants*: Default 4s dismiss duration, legacy profile auto-fallback to 4s, 100% solid overlays, turn countdown distance tuning (`[30m .. 300m]`, default 100m), non-displacing top-level spatial overlay architecture, strict `state.showNavigationHints` per-tab gating, audio cues, and 100% full-suite unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active route navigation session on `SensorGridScreen`,
• *When* `TurnPromptBanner`, `ReturnNavigationHud`, or `ForkDecisionCard` appears,
• *Then* the card container renders 100% opaque, with zero map polyline or underlying text bleeding through the card background.
• *Given* an athlete navigating to `NavigationSection` in Expert Settings,
• *When* inspecting the settings list,
• *Then* the transparency slider is absent, and the dismiss duration control is a `TuningSliderItem` spanning 1s to 10s with 1s steps (default 4s), with zero `FilterChip` items rendered.
• *Given* dragging the slider to any integer between 1s and 10s (e.g. `7s`),
• *Then* `7` SHALL be persisted to DataStore, the subtitle SHALL read `"7s, 1.0 km"`, and banners SHALL display for 7 seconds.
• *Given* a legacy installation with `0` stored in DataStore,
• *When* DataStore initializes,
• *Then* `navigationCueDismissDurationSec` SHALL evaluate to `4` (default).
• *Given* adjusting cue distance slider to 200 m,
• *Then* the display label SHALL read `200 m` and `200.0f` SHALL be persisted to DataStore, causing turn prompts to trigger at 200 m.
• *Given* an active navigation session with `dismissDurationSec = 4`,
• *When* approaching a turn cue,
• *Then* `TurnPromptBanner` SHALL appear and auto-dismiss after 4 seconds, reappearing upon `isTurnNow`.

**Invariants**: Turn cue detection math, offline operation, DataStore single-source-of-truth, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-UI-290: Sensor Pairing Device Type Selection: Omission of 'Alle' Action and Targeted Hardware Profile Discovery [Verified]
- **Tests**: `TST-UI-250`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceTypeSelectionDialog.kt`, `DevicesTabbedScreen.kt`, `ControlTrackingScreen.kt`
- **Rationale**: The system SHALL omit the "Alle" ("All") button from the device type selection bottom sheet (`DeviceTypeSelectionDialog`) during sensor pairing flows, enforcing targeted wireless discovery for specific hardware sensor profiles (ATT-2625).
- **Description**:
  1. *Exclusion of 'Alle' Button from Pairing Flows (`DeviceTypeSelectionDialog.kt`) (`REQ-UI-290.1`)*: `DeviceTypeSelectionDialog` SHALL expose parameter `showAllOption: Boolean = false`.
  2. *Exclusion of 'Alle' Button from Pairing Flows (`DeviceTypeSelectionDialog.kt`) (`REQ-UI-290.2`)*: When `showAllOption == false` (the default for pairing flows), `AppModalBottomSheet`'s `actions` slot SHALL be `null`, omitting the bottom action bar and divider completely.
  3. *Exclusion of 'Alle' Button from Pairing Flows (`DeviceTypeSelectionDialog.kt`) (`REQ-UI-290.3`)*: When `showAllOption == false`, `DeviceType.ALL` SHALL NOT be presented to the user.
  4. *Presentation of Specific Hardware Profiles (`REQ-UI-290.4`)*: The dialog SHALL exclusively present the supported physical hardware device profiles for the selected protocol (`DeviceType.getRemoteDeviceTypes(protocol)`), such as Heart Rate, Power Meter, Speed/Cadence, and related items.
  5. *Presentation of Specific Hardware Profiles (`REQ-UI-290.5`)*: Each item SHALL display its official icon (`getIconId(type, protocol)`) and localized display name (`UIHelper.getNameId(type)`).
  6. *Unbroken Pairing Initiation & Interaction (`REQ-UI-290.6`)*: Tapping a specific device type item SHALL invoke `onSelected(type)` with the concrete `DeviceType`.
  7. *Unbroken Pairing Initiation & Interaction (`REQ-UI-290.7`)*: Tapping outside, swiping down, or tapping the top-right close icon SHALL invoke `onDismiss()`.
  8. *Integration Sites (`REQ-UI-290.8`)*: In `DevicesTabbedScreen.kt` (Sensors view pairing FAB flow), `DeviceTypeSelectionDialog` SHALL invoke without `showAllOption` (defaulting to `false`).
  9. *Integration Sites (`REQ-UI-290.9`)*: In `ControlTrackingScreen.kt` (Control screen pairing button flow), `DeviceTypeSelectionDialog` SHALL invoke without `showAllOption` (defaulting to `false`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-042` (*Sensor Selection Flow and Navigation Overlay*) and `REQ-UI-278` (*Sensors Screen Pairing FAB & Protocol Selection*).
2. *Historical Origin & Commit Trace*: Commit `d4b2e864b7` (SCRUM-37) placed "Alle" as an unfiltered view reset button when entering the sensors list. Commit `43b35eb6` (ATT-2189) reused the dialog for pairing.
3. *Root Reason for Existing Formulation*: The dialog previously retained the legacy filter action bar. In a pairing initiation flow, "Alle" is semantically invalid because discovery scans must target a specific hardware profile.
4. *Preservation of Core Invariants*: Profile discovery, icon rendering, close dismiss, and full unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete invoking sensor pairing from the '+' FAB in Sensors view or from ControlTrackingScreen,
• *When* selecting ANT+ or Bluetooth LE protocol,
• *Then* `DeviceTypeSelectionDialog` SHALL open displaying strictly specific sensor hardware types (`DeviceType.getRemoteDeviceTypes(protocol)`).
• *Then* no "Alle" button and no bottom action bar SHALL be rendered in the sheet.
• *When* tapping a specific device profile (e.g. Heart Rate),
• *Then* `onSelected(DeviceType.HEART_RATE)` SHALL be dispatched and discovery scan initiated for that profile.

**Invariants**: Supported device profiles, dialog dismissal, protocol routing, and 100% full-suite unit test pass rate MUST NOT be broken.

### REQ-UI-295: Unified Scrollable Container Architecture, Full-Width Spatial Toggles Layout, and Viewport Slotting for Tracking Tab Configuration Mode (`ScreenMode.CONFIGURATION`) [Verified]
- **Tests**: `TST-UI-255`, `TST-UI-384`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `TrackingTabsScreen.kt`
- **Rationale**: The system SHALL isolate and configure `ScreenMode.CONFIGURATION` in `SensorGridScreen.kt` using a single unified vertically scrollable container that seamlessly slots all spatial configuration controls without viewport clipping, text truncation, or live tracking overlay collision (ATT-2620, ATT-2744).
- **Description**:
  1. *Unified Scrollable Configuration Container (`REQ-UI-295.1`)*: In `ScreenMode.CONFIGURATION`, the entire configuration body SHALL be enclosed in a single `Column` with `Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()`.
  2. *Unified Scrollable Configuration Container (`REQ-UI-295.2`)*: The sensor grid `Column` in `CONFIGURATION` mode SHALL NOT apply an inner nested `verticalScroll`, allowing all sensor field tiles, `RowAdder` buttons, and `ColAdder` buttons to layout naturally within the parent scrollable container.
  3. *Full-Width Spatial Toggle Architecture & Text Truncation Elimination (`REQ-UI-295.3`)*: The Turn-by-Turn Navigation Hints toggle card (`showNavigationHints`) SHALL render at the top of the scrollable container spanning full width with `16.dp` horizontal and `4.dp` vertical padding.
  4. *Full-Width Spatial Toggle Architecture & Text Truncation Elimination (`REQ-UI-295.4`)*: The 5 spatial toggles below the sensor grid (Map `showMap`, Elevation Profile `showElevationProfile`, Live Segments `showLiveSegments`, Live Climbs `showLiveClimbs`, and Lap Button `showLapButton`) SHALL render as a single vertical sequence of full-width `SpatialCockpitToggleCard`s enclosed in a `Column` spanning full width with `16.dp` horizontal and `4.dp` vertical padding and `verticalArrangement = Arrangement.spacedBy(6.dp)`.
  5. *Full-Width Spatial Toggle Architecture & Text Truncation Elimination (`REQ-UI-295.5`)*: Side-by-side 2-column `Row` constructs for spatial toggles SHALL be completely eliminated, providing ~320 dp of usable horizontal text clearance and ensuring that all titles and status badge pills ("Aktiv" / "Ausgeblendet") display completely without ellipsis truncation across all 9 supported application locales.
  6. *Full-Width Spatial Toggle Architecture & Text Truncation Elimination (`REQ-UI-295.6`)*: The arbitrary nested grey dock card (`Surface` with tonal elevation 2 dp enclosing Live Segments, Live Climbs, and Lap Button) SHALL be eliminated, harmonizing all spatial feature toggles into a unified visual style.
  7. *Exclusion of Live Map and Telemetry Overlays in Configuration Mode (`REQ-UI-295.7`)*: Interactive `ATrainingTrackerMap` and `ElevationProfile` SHALL ONLY render when `screenMode != ScreenMode.CONFIGURATION`.
  8. *Exclusion of Live Map and Telemetry Overlays in Configuration Mode (`REQ-UI-295.8`)*: In `ScreenMode.CONFIGURATION`, embedded Map and Elevation Profile SHALL be represented exclusively by their respective `SpatialCockpitToggleCard`s.
  9. *Bottom Sheet Scaffold and Floating Lap Button Isolation (`REQ-UI-295.9`)*: In `ScreenMode.CONFIGURATION`, `BottomSheetScaffold` SHALL set `sheetPeekHeight = 0.dp`, `sheetSwipeEnabled = false`, and render empty `sheetContent`, preventing `LiveClimbSheet` or `LiveSegmentSheet` from occluding the configuration canvas.
  10. *Bottom Sheet Scaffold and Floating Lap Button Isolation (`REQ-UI-295.10`)*: In `TrackingTabsScreen.kt`, the floating `LapButton` (`+ Runde`) at `Alignment.BottomCenter` SHALL be suppressed whenever `screenMode == ScreenMode.CONFIGURATION` (`shouldShowLapButton = currentViewInfo?.showLapButton == true && screenMode != ScreenMode.CONFIGURATION`), preventing it from floating over and occluding lower configuration toggles.
  11. *Preserved Invariants (`REQ-UI-295.11`)*: `ScreenMode.TRACKING` and `ScreenMode.PREVIEW` layouts SHALL remain 100% preserved with an unscrollable outer column, independently scrollable sensor grid, and flexibly expanded vertical map viewport.
  12. *Preserved Invariants (`REQ-UI-295.12`)*: Runtime gating (`state.showMap`, `state.showElevationProfile`, and related items) and SQLite tab configuration persistence MUST remain 100% operational.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-295` (*Unified Scrollable Container Architecture and Viewport Insets Slotting for Tracking Tab Configuration Mode (`ScreenMode.CONFIGURATION`)*) and `REQ-UI-275` Clause 5 (*Spatial WYSIWYG Cockpit Editor*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.1 commit `1607a7ec` (`ATT-2360`) and Sprint 2026-41.3 commit `e5033b5c` (`ATT-2620`).
3. *Root Reason for Existing Formulation*: Live Segments, Live Climbs, and Lap Button were conceptualized as bottom-dock items, prompting the author to group them into an elevated grey `Surface` container and pair toggles into 2-column rows to save vertical space. However, on portrait smartphone viewports (e.g. Pixel 10), 2-column rows restrict title clearance to ~39 dp against an 85 dp status pill, causing severe ellipsis truncation ("K...", "H...", "Live Se...", "Live-An..."), while the grey container created arbitrary visual hierarchy, and the floating `LapButton` was not suppressed in edit mode.
4. *Preservation of Core Invariants*: Unified scrollable container (`verticalScroll(rememberScrollState()).navigationBarsPadding()`), live map/elevation exclusion in config mode, runtime toggle gating, and 100% full-suite test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete in `ScreenMode.CONFIGURATION`,
• *When* inspecting the spatial toggle cards below the sensor grid,
• *Then* Map, Elevation Profile, Live Segments, Live Climbs, and Lap Button SHALL render as full-width cards in a single column without 2-column side-by-side rows and without an arbitrary nested grey dock card.
• *Given* an athlete viewing tracking tab configuration on a portrait mobile screen across any of the 9 supported languages,
• *When* the toggle cards render,
• *Then* the full labels ("Karte", "Höhenprofil", "Live-Segmente", "Live-Anstiege", "Runden-Knopf", etc.) SHALL be fully readable without ellipsis truncation.
• *Given* an athlete in `ScreenMode.CONFIGURATION` on a tab with the lap button enabled,
• *When* scrolling through configuration controls,
• *Then* the floating `LapButton` (`+ Runde`) SHALL NOT be displayed.
• *Given* an athlete in `ScreenMode.TRACKING`,
• *When* tracking is active,
• *Then* the floating `LapButton` SHALL display at `Alignment.BottomCenter` whenever enabled for that tab.

**Invariants**: TRACKING and PREVIEW mode stability, SQLite persistence, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-301: Control Tracking Screen Sensor Header Layout Isolation & Collision Elimination [Verified]
- **Tests**: `TST-UI-261`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: **ControlTrackingScreen.kt**, `RemoteDevices.kt`
- **Rationale**: The system SHALL eliminate visual and hit-target collisions between the research button (`ResearchButton`), search status feedback (`SearchArea`), and paired remote device tiles (`RemoteDevices`) in `ControlTrackingScreen.kt` by restructuring the header hierarchy into decoupled, non-overlapping spatial containers (ATT-2479).
- **Description**:
  1. *Search Status Isolation (`SearchArea.kt`) (`REQ-UI-301.1`)*: `SearchArea` SHALL occupy a dedicated full-width vertical slot positioned above all sensor controls, ensuring the search spinner and progress text ("Suche nach...") never intersect or overlap action buttons.
  2. *Side-by-Side Action & Sensor Container (`REQ-UI-301.2`)*: `ResearchButton` and `RemoteDevices` SHALL be arranged in a horizontal `Row` layout rather than an overlapping `Box` container.
  3. *Side-by-Side Action & Sensor Container (`REQ-UI-301.3`)*: When `showResearchButton == true`: `ResearchButton` SHALL occupy a dedicated leading slot in the row with a right padding margin of 4 dp.
  4. *Side-by-Side Action & Sensor Container (`REQ-UI-301.4`)*: `RemoteDevices` SHALL occupy the remaining horizontal space across the row.
  5. *Side-by-Side Action & Sensor Container (`REQ-UI-301.5`)*: When `devices.isEmpty()`: if `showResearchButton == true`, `ResearchButton` SHALL be centered horizontally (`Arrangement.Center`).
  6. *Side-by-Side Action & Sensor Container (`REQ-UI-301.6`)*: If `showResearchButton == false`, the container SHALL collapse cleanly.
  7. *Multi-Device Flow & Touch Target Preservation (`RemoteDevices.kt`) (`REQ-UI-301.7`)*: `RemoteDevices` SHALL accept an optional `modifier: Modifier = Modifier` forwarded to its top-level column.
  8. *Multi-Device Flow & Touch Target Preservation (`RemoteDevices.kt`) (`REQ-UI-301.8`)*: When multiple sensors (e.g. 5–6 sensors) are connected, `LazyRow` inside `RemoteDevices` SHALL scroll smoothly within its assigned space without clipping outer screen margins or drawing beneath `ResearchButton`.
  9. *Multi-Device Flow & Touch Target Preservation (`RemoteDevices.kt`) (`REQ-UI-301.9`)*: `LazyRow` items SHALL maintain consistent spacing (`Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)`) and touch targets.
  10. *Preservation of System Invariants (`REQ-UI-301.10`)*: Conditional visibility of `ResearchButton` based on `hasPairedRemoteDevices` (`REQ-UI-259`) MUST remain strictly intact.
  11. *Preservation of System Invariants (`REQ-UI-301.11`)*: `ResearchButton` disabled state during active search (`searchingFor != null`) MUST be preserved.
  12. *Preservation of System Invariants (`REQ-UI-301.12`)*: Precise location gating (`REQ-PRI-004`), permission rationale sheets (`REQ-PRI-003`), start/pause/stop button centering, and route selection bottom slot (`REQ-UI-278`, `REQ-UI-279`) MUST NOT be altered. Zero regression across the entire clean-room test suite (`./gradlew testDebugUnitTest`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-259` (*Conditional Research Button Visibility Based on Real Paired Remote Devices*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2057` placed `ResearchButton` in an overlapping `Box` with `Alignment.TopStart` to anchor `RemoteDevices` to the center without layout shift when the button was hidden.
3. *Root Reason for Existing Formulation*: Overlapping `Box` assumed device count would remain small (1–2 sensors). When 5–6 sensors are present, the wide `RemoteDevices` row spans the screen width, positioning its first tile directly under `TopStart`.
4. *Preservation of Core Invariants*: Conditional visibility based on `hasPairedRemoteDevices`, search idle interaction, and start button layout geometry remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* 5 or more active/connected sensors displayed in `RemoteDevices` and `showResearchButton == true`,
• *When* viewing `ControlTrackingScreen`,
• *Then* `ResearchButton` ("Suchen") and `RemoteDevices` SHALL NOT overlap at any point, and the leftmost sensor tile SHALL be completely visible and clickable.
• *Given* an active search in progress (`searchingFor != null`),
• *When* `SearchArea` renders the progress spinner and status text,
• *Then* `SearchArea` SHALL render entirely above `ResearchButton` and `RemoteDevices` without vertical overlap.
• *Given* zero connected sensors (`devices.isEmpty()`) and `showResearchButton == true`,
• *When* viewing `ControlTrackingScreen`,
• *Then* `ResearchButton` SHALL be centered horizontally.

**Invariants**: Conditional visibility of ResearchButton, location gating, Start button centering, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-304: Control Tracking Screen Remote Device Tile Bounded Width and Multiline Name Wrapping [Verified]
- **Tests**: `TST-UI-264`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RemoteDevices.kt`
- **Rationale**: The system SHALL bound the maximum horizontal width of remote device tiles in `RemoteDevices.kt` and enable multi-line text wrapping for sensor names in `ControlTrackingScreen.kt`, eliminating excessive whitespace voids and preventing adjacent sensor tiles from being unnecessarily pushed off-screen (ATT-2772).
- **Description**:
  1. *Tile Width Bounding (`RemoteDeviceItem`) (`REQ-UI-304.1`)*: `RemoteDeviceItem` root `Column` SHALL declare a bounded maximum width of $72\text{ dp}$ (`Modifier.widthIn(max = 72.dp)`).
  2. *Tile Width Bounding (`RemoteDeviceItem`) (`REQ-UI-304.2`)*: The $72\text{ dp}$ constraint SHALL apply consistently across all device types and screen configurations, preserving the $8\text{ dp}$ design grid alignment and $48\text{ dp}$ icon centering.
  3. *Sensor Name Multiline Wrapping & Truncation (`REQ-UI-304.3`)*: The `Text` component rendering `device.name` in `RemoteDeviceItem` SHALL set `maxLines = 2`, enabling sensor names to wrap cleanly onto a second line.
  4. *Sensor Name Multiline Wrapping & Truncation (`REQ-UI-304.4`)*: The `Text` component SHALL set `overflow = TextOverflow.Ellipsis`, ensuring names exceeding 2 lines are cleanly truncated without expanding tile height or overflowing boundaries.
  5. *Sensor Name Multiline Wrapping & Truncation (`REQ-UI-304.5`)*: The `Text` component SHALL set `textAlign = TextAlign.Center`, ensuring single-line and double-line sensor labels remain symmetrically centered beneath the $48\text{ dp}$ device icon.
  6. *Preservation of System Invariants (`REQ-UI-304.6`)*: Spacing between adjacent tiles SHALL remain `Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)`.
  7. *Preservation of System Invariants (`REQ-UI-304.7`)*: Content padding of `LazyRow` (`PaddingValues(horizontal = 8.dp, vertical = 4.dp)`) and outer screen margin clearance SHALL remain intact.
  8. *Preservation of System Invariants (`REQ-UI-304.8`)*: `ResearchButton` and `SearchArea` layout isolation (`REQ-UI-301`) SHALL remain intact.
  9. *Preservation of System Invariants (`REQ-UI-304.9`)*: Device click handling (`onClick = { onDeviceClick(device) }`) and stable item keying (`key = { it.id }`) SHALL remain intact. Zero regressions across clean-room test suite (`./gradlew testDebugUnitTest`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement refining `REQ-UI-301` (*Control Tracking Screen Sensor Header Layout Isolation & Collision Elimination*, clause 3).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2772`, sprint `2026-41.4`, target release `V4.9.39`, Epic `ATT-355` (*Good and consistent UI*).
3. *Root Reason for Existing Formulation*: In `ATT-2479`, header collision between `ResearchButton` and `RemoteDevices` was resolved, but `RemoteDeviceItem` inherited unconstrained single-line text layout from legacy code, causing long sensor names to stretch tiles to 150–240 dp with massive whitespace gaps.
4. *Preservation of Core Invariants*: LazyRow modifier forwarding, 8.dp item spacing, click listeners, and 100% unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* one or more connected sensors displayed in `RemoteDevices` with long broadcast names (e.g. "Wahoo TICKR X 12345678"),
• *When* observing the rendered tiles in `ControlTrackingScreen`,
• *Then* the sensor name SHALL wrap onto up to 2 lines within a maximum tile width of 72 dp, and names exceeding 2 lines SHALL truncate with ellipsis (`...`).
• *Given* sensors with short names (e.g. "HRM", "Speed"),
• *When* observing the rendered tiles,
• *Then* the names SHALL remain symmetrically centered under the 48 dp icon without layout distortion.
• *Given* multiple adjacent sensor tiles in `RemoteDevices`,
• *When* measuring visual layout,
• *Then* the tiles SHALL maintain uniform 8 dp spacing without excessive whitespace voids.

**Invariants**: Bounded tile width, centered alignment, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-310: Sport-Discipline Filtering in Quick Route Selector and Route List Sport Iconography [Verified]
- **Tests**: `TST-UI-270`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteProximityRanker.kt`, `RouteSelectorViewModel.kt`, `RouteSelectorSheet.kt`, `TrackingTabsScreen.kt`, `SensorGridScreen.kt`
- **Rationale**: The system SHALL filter candidate routes in the quick route selector according to the active workout sport discipline and render visual sport icons for all routes in the selection sheet (ATT-2668).
- **Description**:
  1. *Sport Discipline Filtering Invariants (`RouteProximityRanker.kt`, `RouteSelectorViewModel.kt`) (`REQ-UI-310.1`)*: When the active sport is `BSportType.BIKE`: candidate routes within the proximity radius SHALL include only routes where `bSportType == BSportType.BIKE` or `bSportType == BSportType.UNKNOWN`.
  2. *Sport Discipline Filtering Invariants (`RouteProximityRanker.kt`, `RouteSelectorViewModel.kt`) (`REQ-UI-310.2`)*: Routes with `bSportType == BSportType.RUN` SHALL be excluded.
  3. *Sport Discipline Filtering Invariants (`RouteProximityRanker.kt`, `RouteSelectorViewModel.kt`) (`REQ-UI-310.3`)*: When the active sport is `BSportType.RUN`: candidate routes within the proximity radius SHALL include only routes where `bSportType == BSportType.RUN` or `bSportType == BSportType.UNKNOWN`.
  4. *Sport Discipline Filtering Invariants (`RouteProximityRanker.kt`, `RouteSelectorViewModel.kt`) (`REQ-UI-310.4`)*: Routes with `bSportType == BSportType.BIKE` SHALL be excluded.
  5. *Sport Discipline Filtering Invariants (`RouteProximityRanker.kt`, `RouteSelectorViewModel.kt`) (`REQ-UI-310.5`)*: When the active sport is `BSportType.UNKNOWN` (or `BSportType.CONFLICT` or `null`): all candidate routes within the proximity radius SHALL be included.
  6. *Sport Discipline Filtering Invariants (`RouteProximityRanker.kt`, `RouteSelectorViewModel.kt`) (`REQ-UI-310.6`)*: Untagged routes (`bSportType == BSportType.UNKNOWN`) SHALL always remain accessible across all active sport disciplines.
  7. *ViewModel & Context Observation (`RouteSelectorViewModel.kt`) (`REQ-UI-310.7`)*: `RouteSelectorViewModel` SHALL maintain an active sport state flow (mutable observable state) initialized to `BSportType.UNKNOWN`.
  8. *ViewModel & Context Observation (`RouteSelectorViewModel.kt`) (`REQ-UI-310.8`)*: `RouteSelectorViewModel` SHALL expose `fun setActiveSport(sport: BSportType)` to update the active discipline dynamically.
  9. *ViewModel & Context Observation (`RouteSelectorViewModel.kt`) (`REQ-UI-310.9`)*: Route candidate evaluation SHALL combine `_activeSportType` into the route context flow, applying discipline filtering to both pre-tracking proximity ranking (`filterAndRankRoutes`) and in-ride auto-detection candidate matching (`evaluateMatchingRoutes`).
  10. *Tracking Integration Sites (`TrackingTabsScreen.kt`, `SensorGridScreen.kt`) (`REQ-UI-310.10`)*: `TrackingTabsScreen.kt` SHALL observe `controlViewModel.bSportType` and forward updates to `routeSelectorViewModel.setActiveSport(bSportType)`.
  11. *Tracking Integration Sites (`TrackingTabsScreen.kt`, `SensorGridScreen.kt`) (`REQ-UI-310.11`)*: `SensorGridScreen.kt` SHALL observe `state.bSportType` and forward updates to `actualRouteSelectorViewModel.setActiveSport(state.bSportType)`.
  12. *Route List Sport Iconography (`RouteSelectorSheet.kt`) (`REQ-UI-310.12`)*: In `RouteCard`, a vector icon displaying the route's `bSportType.iconResId` (`R.drawable.bsport_bike`, `R.drawable.bsport_run`, or `R.drawable.bsport_other`) SHALL be rendered immediately preceding the route name.
  13. *Route List Sport Iconography (`RouteSelectorSheet.kt`) (`REQ-UI-310.13`)*: The icon SHALL be sized at `24.dp` and tinted with `MaterialTheme.colorScheme.onSurfaceVariant` (or `MaterialTheme.colorScheme.primary` when `isActive == true`).
  14. *Route List Sport Iconography (`RouteSelectorSheet.kt`) (`REQ-UI-310.14`)*: The icon SHALL declare a localized content description referencing `route.summary.bSportType.stringResId`. Database schemas for `Routes.db` and existing tables are immutable. Backwards compatibility: `filterAndRankRoutes` default parameter `activeSport = null` maintains existing callers. Full unit test regression pass rate: 100%.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-281` Clause 3 (*Strict Proximity Filtering Criteria*) and `REQ-MAP-024` Clause 3 (*Adaptive Route Selector Sheet UI*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1835` (Sprint 2026-40.14) introduced initial multi-stage tie-breaking where sport match was Tier 2 preference. Ticket `ATT-2460` (Sprint 2026-41.1) introduced strict proximity radius filtering (`filterAndRankRoutes`).
3. *Root Reason for Existing Formulation*: ATT-1835 treated the route selector as a global route browser where out-of-discipline routes could still be selected. However, user testing revealed that mixing sports in the quick selector creates cognitive clutter. Athletes selecting "Bike" expect bike routes; athletes selecting "Run" expect run routes. Untagged routes (`UNKNOWN`) must still remain visible as fallback.
4. *Preservation of Core Invariants*: When `activeSport` is `UNKNOWN` or null, all routes within the radius remain visible (full backwards compatibility). Routes tagged `UNKNOWN` remain accessible under any active sport. Deterministic sorting by recency (`syncedAt` descending) and tie-breaking by distance to start point ascending is 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* candidate routes comprising bike routes, running routes, and untagged routes within proximity, and active sport is `BSportType.BIKE`,
• *When* `RouteSelectorViewModel` computes `uiState.routes`,
• *Then* all bike routes and untagged routes appear in the list, and all running routes are omitted.
• *Given* candidate routes comprising bike routes, running routes, and untagged routes within proximity, and active sport is `BSportType.RUN`,
• *When* `RouteSelectorViewModel` computes `uiState.routes`,
• *Then* all running routes and untagged routes appear in the list, and all bike routes are omitted.
• *Given* candidate routes comprising bike routes, running routes, and untagged routes within proximity, and active sport is `BSportType.UNKNOWN`,
• *When* `RouteSelectorViewModel` computes `uiState.routes`,
• *Then* all routes within proximity are returned regardless of sport discipline.
• *Given* a route item rendered in `RouteSelectorSheet.kt`,
• *When* `RouteCard` is composed,
• *Then* an `Icon` component rendering `route.summary.bSportType.iconResId` is positioned before the route title.

**Invariants**: Route database schema, GPS recording integrity, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-UI-311: Removal of In-Ride Auto-Detected Route Banner from Cockpit Sensor Grid & Obsolete Resource Cleanup [Verified]
- **Tests**: `TST-UI-271`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `RouteSelectorSheet.kt`, `strings.xml` (all 9 locales)
- **Rationale**: The system SHALL eliminate the intrusive in-ride auto-detected route banner from the tracking sensor grid in `SensorGridScreen.kt`, excise the obsolete `AutoDetectedRouteBanner` composable from `RouteSelectorSheet.kt`, and clean up all obsolete localization resources (ATT-2771).
- **Description**:
  1. *Cockpit Sensor Grid Decoupling (`SensorGridScreen.kt`) (`REQ-UI-311.1`)*: The system SHALL remove `AutoDetectedRouteBanner` conditional rendering from `SensorGridScreen.kt`.
  2. *Cockpit Sensor Grid Decoupling (`SensorGridScreen.kt`) (`REQ-UI-311.2`)*: In active tracking (`ScreenMode.TRACKING`), sensor tiles SHALL render directly below the top layout bounds without an intervening route detection banner or layout shifts.
  3. *Cockpit Sensor Grid Decoupling (`SensorGridScreen.kt`) (`REQ-UI-311.3`)*: The unused import `com.atrainingtracker.trainingtracker.ui.routes.AutoDetectedRouteBanner` and unused internal references to `actualRouteSelectorViewModel` and `routeSelectorUiState` in `SensorGridScreen.kt` SHALL be removed.
  4. *Component Simplification (`RouteSelectorSheet.kt`) (`REQ-UI-311.4`)*: The system SHALL excise the obsolete `AutoDetectedRouteBanner` composable declaration from `RouteSelectorSheet.kt`.
  5. *Component Simplification (`RouteSelectorSheet.kt`) (`REQ-UI-311.5`)*: In-ride recognized routes SHALL continue to directly populate the candidate list in `RouteSelectorSheet` via `RouteSelectorViewModel` and `RouteAutoDetector` (as established in `REQ-UI-289`).
  6. *Obsolete Localization Resource Cleanup (`strings.xml` across all 9 locales) (`REQ-UI-311.6`)*: The system SHALL remove the four obsolete string resources (`route_auto_detect_title`, `route_auto_detect_prompt`, `route_auto_detect_activate`, `route_auto_detect_dismiss`) across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  7. *Architectural & Contract Test Realignment (`REQ-UI-311.7`)*: Architectural contract tests `SensorGridScreenRouteIntegrationTest.kt`, `ControlTrackingRouteSelectionContractTest.kt`, and `RouteSelectorSheetTest.kt` SHALL be updated to assert the absence of `AutoDetectedRouteBanner` from `SensorGridScreen.kt` and `RouteSelectorSheet.kt`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-279` Clause 1 (*Removal from Cockpit Sensor Grid Tabs*) and `REQ-MAP-024` Clause 3 (*Adaptive Route Selector Sheet UI*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1835` (Sprint 2026-40.14) and Ticket `ATT-2458` (commit `69dfa539`, Sprint 2026-41.1).
3. *Root Reason for Existing Formulation*: ATT-2458 removed `RouteActionChipRow` from `SensorGridScreen.kt` but preserved `AutoDetectedRouteBanner` as an interim measure because `RouteSelectorSheet` only supported start-proximity ranking at the time. Athletes needed some way to be alerted to in-ride route matches. However, the unsolicited banner abruptly pushes down real-time metrics (heart rate, power, cadence, speed) and clutters the tracking cockpit.
4. *Preservation of Core Invariants*: ATT-2627 (`REQ-UI-289`) subsequently upgraded `RouteSelectorViewModel` to dynamically recognize in-ride route corridors and surface them in the route list when `isTrackingActive == true`. Removing `AutoDetectedRouteBanner` from the cockpit sensor grid prevents telemetry occlusion without sacrificing the athlete's ability to activate detected routes via `RouteSelectionButton`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking session (`ScreenMode.TRACKING`),
• *When* the athlete rides or runs along a known route corridor,
• *Then* no auto-detection banner or prompt is displayed above the sensor grid in `SensorGridScreen`,
• *And* the top telemetry tiles remain unobstructed at the top of the cockpit.
• *Given* an athlete riding along a known route corridor,
• *When* tapping `RouteSelectionButton` on `ControlTrackingScreen` to open `RouteSelectorSheet`,
• *Then* the recognized route corridor appears directly in the candidate list as established in `REQ-UI-289`.
• *Given* the codebase after implementation,
• *When* compiling `RouteSelectorSheet.kt` and `SensorGridScreen.kt`,
• *Then* zero references to `AutoDetectedRouteBanner` exist, and string resources `route_auto_detect_*` are cleanly removed from all 9 locale directories.

**Invariants**: Top sensor tiles remain fixed without layout shifts; `RouteAutoDetector` continues to evaluate route corridors for the route sheet; `ForkNavigationDecisionCard` remains fully operational; zero regressions across full test suite.

### REQ-UI-313: Control Tracking Screen Symmetrical Balanced Sensor Header Centering and Touch-Safe Accessibility Isolation [Verified]
- **Tests**: `TST-UI-273`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ControlTrackingScreen.kt`
- **Rationale**: The system SHALL guarantee true horizontal screen centering for connected sensor device tiles (`RemoteDevices`) in `ControlTrackingScreen.kt` when the re-search action button (`ResearchButton`) is visible, eliminating rightward layout drift for single and dual sensor configurations, preserving zero visual collision for multi-device setups, and enforcing strict accessibility semantics hygiene (ATT-2791, refining `REQ-UI-301`).
- **Description**:
  1. *Symmetrical Balancing Container Architecture (`ControlTrackingScreen.kt`) (`REQ-UI-313.1`)*: When `devices.isNotEmpty()` and `showResearchButton == true`: the sensor header `Row` SHALL be composed of three horizontal components: a leading active `ResearchButton(isEnabled = searchingFor == null, onClick = onSearch)`, a center horizontally weighted `RemoteDevices` container, and a trailing symmetrical balancing placeholder anchor matching the layout footprint of `ResearchButton`.
  2. *Symmetrical Balancing Container Architecture (`ControlTrackingScreen.kt`) (`REQ-UI-313.2`)*: When `devices.isNotEmpty()` and `showResearchButton == false`: `RemoteDevices` SHALL span the full horizontal width without trailing balancing anchors.
  3. *Symmetrical Balancing Container Architecture (`ControlTrackingScreen.kt`) (`REQ-UI-313.3`)*: When `devices.isEmpty()` and `showResearchButton == true`: `ResearchButton` SHALL remain centered horizontally (`Arrangement.Center`).
  4. *Touch-Safe Accessibility & Semantics Hygiene (`REQ-UI-313.4`)*: The trailing balancing anchor SHALL be wrapped in a container that strictly clears accessibility semantics (hidden from TalkBack and accessibility services) and applies `Modifier.alpha(0f)`.
  5. *Touch-Safe Accessibility & Semantics Hygiene (`REQ-UI-313.5`)*: The trailing placeholder SHALL NOT declare interactive click handlers or focusable properties (`onClick = {}`, `isEnabled = false`), guaranteeing that screen readers (TalkBack) and directional hardware navigation completely ignore the placeholder and never introduce phantom touch traps.
  6. *Multi-Locale Footprint Equivalence (`REQ-UI-313.6`)*: The trailing placeholder SHALL host an inactive `ResearchButton` instance to guarantee sub-pixel layout width equivalence with the leading button across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) and all user display/font scale configurations without hardcoded pixel guesswork.
  7. *Multi-Device Non-Collision & Bounded Scrolling Invariant (`REQ-UI-313.7`)*: For 1 or 2 sensors, the sensor cluster SHALL be centered mathematically along the true horizontal screen axis.
  8. *Multi-Device Non-Collision & Bounded Scrolling Invariant (`REQ-UI-313.8`)*: For 3+ sensors, `RemoteDevices`'s inner `LazyRow` SHALL scroll smoothly within its remaining horizontal bounds without clipping outer screen margins or drawing beneath `ResearchButton`.
  9. *Preservation of System Invariants (`REQ-UI-313.9`)*: `SearchArea` placement above the sensor controls (`REQ-UI-301` Clause 1) MUST remain intact.
  10. *Preservation of System Invariants (`REQ-UI-313.10`)*: Bounded 72 dp sensor tile width and 2-line name wrapping (`REQ-UI-304`) MUST remain intact. Zero regressions across clean-room test suite (`./gradlew testDebugUnitTest`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-301` Clause 2 (*Side-by-Side Action & Sensor Container*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2791`, Sprint `2026-41.5`, Epic `ATT-355` (*Good and consistent UI*). Resolves rightward visual drift introduced in `ATT-2479`.
3. *Root Reason for Existing Formulation*: `ATT-2479` resolved overlapping collisions by giving `RemoteDevices` `weight(1f)` next to a leading `ResearchButton`, but created asymmetric remaining-width centering. Adding a matching trailing anchor with cleared semantics restores screen-centered symmetry for 1–2 sensors while preserving non-overlapping isolation for 5+ sensors.
4. *Preservation of Core Invariants*: Full TalkBack accessibility hygiene, zero visual collisions, search area hierarchy, and 100% test pass rate strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete with a single connected sensor and `showResearchButton == true`,
• *When* observing `ControlTrackingScreen`,
• *Then* the sensor tile is centered along the true horizontal midpoint of the device screen.
• *Given* `ControlTrackingScreen` rendered with a trailing balancing anchor,
• *When* TalkBack accessibility traversal inspects the sensor header,
• *Then* the trailing anchor is completely excluded from the accessibility tree via `clearAndSetSemantics`.
• *Given* an athlete with 6 connected sensors and `showResearchButton == true`,
• *When* scrolling `RemoteDevices` inside `ControlTrackingScreen`,
• *Then* sensor tiles scroll smoothly within `weight(1f)` without overlapping the leading `ResearchButton`.

**Invariants**: Search area placement, 72 dp tile width, and 100% test pass rate MUST NOT be broken.

### REQ-UI-319: Multi-Tier Map Polyline Layering: Two-Layer X-Ray Climb and Segment Sandwich Synergy [Verified]
- **Tests**: `TST-UI-279`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapModels.kt`, `MapContentScope.kt`, `MapLayers.kt`, `ATrainingTrackerMap.kt`, `RouteOnMapScreen.kt`, `MapScreenWithTrack.kt`, `ClimbOnMapScreen.kt`, `TrackOnMapAftermathViewModel.kt`, `MapFragmentWithTrackViewModel.kt`, `TrackingMapStateFlowBuilder.kt`, `SegmentOnMapScreen.kt`
- **Rationale**: The system SHALL establish an unambiguous multi-tier polyline layering hierarchy across all interactive map surfaces (in both Google Maps and Offline OpenStreetMap / Mapsforge modes), rendering both **Climbs** and **Strava Segments** as **two-layer X-Ray z-index sandwiches** so that stretches overlapping any displayed Planned Route, Tracked Workout, Live Track, Cluster, or Lap Highlight appear **dashed pixel-for-pixel** (never overriding the underlying path) while non-overlapping stretches on bare map terrain appear **100% solid** with zero geometry-matching overhead and zero semi-transparent alpha double-darkening (`ATT-2864`, amended by `ATT-10019` and `ATT-10078`).
- **Description**:
  1. *Two-Layer X-Ray Climb Sandwich & Anti-Double-Darkening Alpha Compositing (`REQ-UI-319.1`)*: Offline OpenStreetMap Base Tiles: `OFFLINE_BASE_TILE_Z_INDEX = -100.0f` (strictly below heatmaps `0.0f` and all polylines). Segment Base Layer: `MapVisualization.SEGMENT_BASE_Z_INDEX = 4.0f` (`MapStyle.segmentBaseZIndex = 4f`), positioned strictly above Offline OSM tiles (`-100.0f`), Heatmaps (`0.0f`), and Known Location geofence circles (`0.0f`), and strictly below `CLIMB_BASE_Z_INDEX` (`4.5f`) and all routes/tracks/clusters. Climb Base Layer: `MapVisualization.CLIMB_BASE_Z_INDEX = 4.5f` (`MapStyle.climbBaseZIndex = 4.5f`), positioned strictly above `SEGMENT_BASE_Z_INDEX` (`4.0f`, so climbs remain visible in segment gaps on bare maps) and strictly below Unselected Routes (`5.0f`), Live Tracks (`10.0f`), Workout Tracks (`12.0f–15.0f`), Clusters (`12.0f`), Selected Routes (`20.0f–22.0f`), Active Navigation Routes (`24.0f–26.0f`), and Lap Highlights (`25.0f`). Selected Route Base Line: `zIndex = MapVisualization.ROUTE_BASE_Z_INDEX = 20.0f` (or `24.0f` for active navigation), rendered as a solid royal blue ribbon (`TTColor.RouteSelected`, width = 10f). Selected Route Patterned Overlay: `overlayZIndex = MapVisualization.ROUTE_OVERLAY_Z_INDEX = 22.0f` (or `26.0f` for active navigation), rendered strictly below the climb overlay tier ($22.0\text{f} < 26.0\text{f} < 28.0\text{f}$). Climb Dashed Overlay Layer: `overlayZIndex = MapVisualization.CLIMB_Z_INDEX = 28.0f` (`MapStyle.climbZIndex = 28f`), rendered with `width = 10f`, `jointType = JointType.ROUND`, in its UCI category color (`getClimbCategoryColors`), positioned strictly above all routes, tracks, clusters, and lap highlights, and strictly below `SEGMENT_Z_INDEX` (`30.0f`). Segment Dashed Overlay Layer: `overlayZIndex = MapVisualization.SEGMENT_Z_INDEX = 30.0f` (`MapStyle.segmentZIndex = 30f`), rendered strictly above all routes, tracks, clusters, lap highlights, and climbs: `MapVisualization` SHALL declare `CLIMB_BASE_Z_INDEX = 4.5f`, `CLIMB_Z_INDEX = 28.0f`, `CLIMB_WIDTH = 10f`, `CLIMB_DASH_LENGTH = 20f`, `CLIMB_GAP_LENGTH = 20f`, referentially stable singleton `CLIMB_DASH_PATTERN = listOf(Dash(20f), Gap(20f))` (period `40f`, coprime-ratio with `SEGMENT_DASH_PATTERN` period `35f` so triple Route+Climb+Segment overlaps keep all three layers simultaneously visible), and complementary singleton `CLIMB_INVERSE_DASH_PATTERN = listOf(Gap(20f), Dash(20f))` (mirrored in `MapStyle`).
  2. *Two-Layer X-Ray Climb Sandwich & Anti-Double-Darkening Alpha Compositing (`REQ-UI-319.2`)*: `MapContentScopeImpl.ClimbHighlightData` SHALL default `baseZIndex = CLIMB_BASE_Z_INDEX` (`4.5f`), `zIndex = CLIMB_Z_INDEX` (`28.0f`), `width = CLIMB_WIDTH` (`10f`), and `isDashed = true`, rendering via `XRayPolyline` (`JointType.ROUND`, `clickable` propagated to both base and overlay).
  3. *Two-Layer X-Ray Climb Sandwich & Anti-Double-Darkening Alpha Compositing (`REQ-UI-319.3`)*: `resolveClimbHighlightStrokeStyle(isDashed, alpha)` in `MapLayers.kt` SHALL resolve: – For opaque X-Ray climbs (`isDashed == true && alpha >= 1.0f`): `basePattern = null` (solid base at `4.5f`) and `overlayPattern = CLIMB_DASH_PATTERN` (`[Dash(20f), Gap(20f)]` at `28.0f`), guaranteeing zero anti-aliasing seams on bare stretches while exposing underlying routes/tracks in every `20f` gap. – For semi-transparent X-Ray climbs (`isDashed == true && alpha < 1.0f`): `basePattern = CLIMB_INVERSE_DASH_PATTERN` (`[Gap(20f), Dash(20f)]` at `4.5f`) and `overlayPattern = CLIMB_DASH_PATTERN` (`[Dash(20f), Gap(20f)]` at `28.0f`), guaranteeing disjoint XOR pixel coverage at exact uniform opacity `alpha` with zero double-darkening. – For explicit solid-only climbs (`isDashed == false`): single solid polyline at `zIndex = 28.0f` (`basePattern = null`, `overlayPattern = null`).
  4. *Two-Layer X-Ray Segment Sandwich & Anti-Double-Darkening Alpha Compositing (`REQ-UI-319.4`)*: `MapVisualization` SHALL declare `SEGMENT_BASE_Z_INDEX = 4.0f`, `SEGMENT_Z_INDEX = 30.0f`, `SEGMENT_DASH_LENGTH = 20f`, `SEGMENT_GAP_LENGTH = 15f`, referentially stable singleton `SEGMENT_DASH_PATTERN = listOf(Dash(20f), Gap(15f))`, and complementary singleton `SEGMENT_INVERSE_DASH_PATTERN = listOf(Gap(20f), Dash(15f))`.
  5. *Two-Layer X-Ray Segment Sandwich & Anti-Double-Darkening Alpha Compositing (`REQ-UI-319.5`)*: `MapSegment` SHALL default `isDashed: Boolean = true`.
  6. *Two-Layer X-Ray Segment Sandwich & Anti-Double-Darkening Alpha Compositing (`REQ-UI-319.6`)*: When `isDashed == true`, `zIndex` SHALL evaluate to `SEGMENT_BASE_Z_INDEX` (`4.0f`), `overlayZIndex` to `SEGMENT_Z_INDEX` (`30.0f`), and `pattern` to `SEGMENT_DASH_PATTERN`.
  7. *Two-Layer X-Ray Segment Sandwich & Anti-Double-Darkening Alpha Compositing (`REQ-UI-319.7`)*: When `isDashed == false`, `pattern` SHALL evaluate to `null`, `zIndex` to `SEGMENT_Z_INDEX` (`30.0f`), and `overlayZIndex` to `null`.
  8. *Two-Layer X-Ray Segment Sandwich & Anti-Double-Darkening Alpha Compositing (`REQ-UI-319.8`)*: `resolveMappablePathStrokeStyle(path, alpha)` in `MapLayers.kt` SHALL resolve: – For opaque X-Ray segments (`path is MapSegment && path.isDashed && alpha >= 1.0f`): `basePattern = null` (solid base at `4.0f`) and `overlayPattern = SEGMENT_DASH_PATTERN` (dashed overlay at `30.0f`), guaranteeing zero anti-aliasing seams on bare stretches. – For semi-transparent contextual X-Ray segments (`path is MapSegment && path.isDashed && alpha < 1.0f`, e.g., `0.5f` / `0.2f`): `basePattern = SEGMENT_INVERSE_DASH_PATTERN` (`[Gap(20f), Dash(15f)]` at `4.0f`) and `overlayPattern = SEGMENT_DASH_PATTERN` (`[Dash(20f), Gap(15f)]` at `30.0f`), guaranteeing disjoint dash intervals so every bare pixel paints once at exact opacity `alpha` with zero double-darkening zebra artifacts.
  9. *Two-Layer X-Ray Segment Sandwich & Anti-Double-Darkening Alpha Compositing (`REQ-UI-319.9`)*: `XRayPolyline` SHALL propagate `clickable` to both the base polyline and foreground overlay polyline so tapping a climb or segment over a route or track still resolves clicks at `28.0f` / `30.0f`.
  10. *Universal Zero-Overhead Surface Parity (`REQ-UI-319.10`)*: All interactive map surfaces SHALL render both climbs (`MapContentScope.climbs`) and `MapSegment`s using their unified two-layer X-Ray sandwiches without boolean geometry overlap matching, guaranteeing identical pixel-exact partial-overlap behavior across Google Maps and Offline OpenStreetMap renderers with zero per-frame 1-Hz CPU overhead. Selected route line (`TTColor.RouteSelected`) remains permanently anchored at the base (`REQ-UI-308.1`). Start (`control_start`) and End (`control_stop`) navigation markers remain visible at all times (`REQ-UI-308.3`).
  11. *Preservation of System Invariants (`REQ-UI-319.11`)*: UCI climb category colors, Strava Orange, singleton `PatternItem` referential identity (`REQ-MAP-051`), and 100% test pass rate MUST NOT be broken.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-319` (*Multi-Tier Map Polyline Layering: Solid Climb Overlay and Two-Layer X-Ray Segment Sandwich Synergy*).
2. *Historical Origin & Commit Trace*: Originally authored in `ATT-2864` (Sprint `2026-41.5` -> `2026-41.6`, `V4.9.40`, Epic `ATT-66`); amended in `ATT-10019` (`e73d5cdc`, 2026-12-04, `V5.0.0`) with the two-layer X-Ray z-index sandwich for Strava segments; extended to Climbs in `ATT-10078` (Sprint `2026-12-07_02_Spät`, `V5.0.0`, Epic `ATT-66`).
3. *Root Reason for Existing Formulation*: `ATT-2864` rendered climbs as a single solid `28.0f` polyline before the two-layer X-Ray sandwich pattern existed, and `ATT-10019` scoped the X-Ray sandwich exclusively to Strava segments, leaving climbs as single-layer opaque lines that erased underlying routes and tracks on `RouteOnMapScreen` and `MapScreenWithTrack`.
4. *Preservation of Core Invariants*: Splitting Climbs into a `4.5f` base layer (strictly above Offline OSM `-100f`, heatmaps `0f`, and `SEGMENT_BASE_Z_INDEX` `4.0f`, and strictly below all routes `>= 5f`, tracks `>= 10f`, clusters `12f`, and lap highlights `25f`) plus a `28.0f` dashed overlay (`[Dash(20f), Gap(20f)]`, period `40f`) with complementary inverse-dash base (`[Gap(20f), Dash(20f)]`) for `alpha < 1.0f` preserves solid bare-map climbs, dashed segments over climbs, triple-overlap visibility, and zero alpha double-darkening at zero CPU overhead.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete viewing any map surface rendering climbs (`MapScreenWithTrack`, `RouteOnMapScreen`, or `ClimbOnMapScreen`) in Google Maps or Offline OpenStreetMap mode,
• *When* a Climb runs over bare map terrain (no underlying route, track, cluster, or lap highlight),
• *Then* the `4.5f` base layer and `28.0f` dashed overlay SHALL combine seamlessly into a continuous **100% solid** UCI-colored polyline with zero anti-aliasing seams.
• *Given* a Climb partially or fully overlapping a displayed Route (`>= 5f`), Live/Workout Track (`>= 10f`), Cluster (`12f`), or Lap Highlight (`25f`),
• *When* the map renders,
• *Then* the overlapping stretch SHALL render **dashed** (`overlayZIndex = 28.0f`, `[Dash(20f), Gap(20f)]`) so the underlying route or track remains clearly visible in every `20f` gap while any non-overlapping bare stretch of the **same climb** remains **100% solid**.
• *Given* a semi-transparent Climb (`alpha < 1.0f`) rendered over bare map terrain,
• *When* `resolveClimbHighlightStrokeStyle` resolves its stroke style,
• *Then* it SHALL pair `basePattern = [Gap(20f), Dash(20f)]` (`4.5f`) with `overlayPattern = [Dash(20f), Gap(20f)]` (`28.0f`) so every bare pixel composites at exact uniform opacity `alpha` with zero double-darkening.
• *Given* a Climb, Planned Route (`20f`), and Strava Segment (`4.0f` / `30.0f`, `[Dash(20f), Gap(15f)]`) overlapping on the same road,
• *When* the map renders,
• *Then* `SEGMENT_BASE_Z_INDEX (4.0f) < CLIMB_BASE_Z_INDEX (4.5f) < ROUTE_BASE_Z_INDEX (20.0f) < CLIMB_Z_INDEX (28.0f) < SEGMENT_Z_INDEX (30.0f)` and coprime-ratio periods (`40f` vs `35f`) SHALL keep Segment, Climb, and Route simultaneously distinguishable (and on bare map without a Route, Segment renders dashed revealing solid Climb in every `15f` gap).
• *Given* an athlete viewing any map surface rendering Strava segments (`RouteOnMapScreen`, `TrackOnMapScreen`, `FullScreenWorkoutMapOverlay`, `MapScreenWithTrack`, `SensorGridScreen`, or `SegmentOnMapScreen`),
• *When* a Strava segment partially overlaps a Route, Track, Cluster, or Climb or renders semi-transparently (`alpha < 1.0f`) on bare map,
• *Then* all `ATT-10019` two-layer X-Ray segment sandwich and anti-double-darkening contracts SHALL remain 100% intact.

**Invariants**: Route line anchor, start/end markers, climb colors, `JointType.ROUND`, singleton `PatternItem` identity, Offline OSM `-100f` base ordering, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-321: Top-Level Spatial Overlay & Tab Navigation Hints Gating for In-Ride Fork Route Decision Prompts [Verified]
- **Tests**: `TST-UI-281`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`
- **Rationale**: The system SHALL eliminate cockpit telemetry tile displacement during in-ride fork route alerts and enforce per-tab navigation hints configuration in `SensorGridScreen.kt` by floating `ForkDecisionCard` as a top-level spatial overlay and gating it strictly behind `state.showNavigationHints` (ATT-2874, amending `REQ-MAP-031`).
- **Description**:
  1. *Top-Level Spatial Box Layering (`SensorGridScreen.kt`) (`REQ-UI-321.1`)*: In tracking and preview modes, `SensorGridScreen` SHALL compose the stationary main screen content (sensor grid, map, elevation profile, and banners) inside a base layout container.
  2. *Top-Level Spatial Box Layering (`SensorGridScreen.kt`) (`REQ-UI-321.2`)*: `ForkDecisionCard` SHALL be rendered within a top-level non-displacing overlay anchored at `Alignment.TopCenter`.
  3. *Top-Level Spatial Box Layering (`SensorGridScreen.kt`) (`REQ-UI-321.3`)*: The presence, appearance, animation expansion, or height changes of `ForkDecisionCard` SHALL NOT alter or displace the layout coordinates, vertical position, or scroll offset of the underlying sensor grid tiles.
  4. *Strict Per-Tab Navigation Gating (`REQ-UI-321.4`)*: `ForkDecisionCard` SHALL be conditionally gated strictly behind `state.showNavigationHints`.
  5. *Strict Per-Tab Navigation Gating (`REQ-UI-321.5`)*: When `state.showNavigationHints == false` on the active tracking tab, `ForkDecisionCard` SHALL be completely excluded from the Compose composition tree, ensuring 0% touch interception and complete suppression of fork decision alerts on navigation-free tabs.
  6. *Glanceable Semi-Transparency & Touch Event Pass-Through (`REQ-UI-321.6`)*: `ForkDecisionCard` SHALL continue to apply `tuningConfig.navigationCueTransparency` per Design Guidelines Section 5.7.
  7. *Glanceable Semi-Transparency & Touch Event Pass-Through (`REQ-UI-321.7`)*: When collapsed or dismissed (`decisionState == null`), the overlay wrapper SHALL NOT intercept touch events or obstruct user interactions with underlying sensor tiles.
  8. *Preservation of System Invariants (`REQ-UI-321.8`)*: Manual route selection via `forkNavRepo.selectRouteManually(routeId)` and prompt dismissal via `forkNavRepo.dismissPrompt()` MUST function identically.
  9. *Preservation of System Invariants (`REQ-UI-321.9`)*: Autonomous route snapping ($D_{\text{past}} \ge 50\text{m}$) and 100% test pass rate across the full test suite MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-MAP-031` (*In-Ride Fork-in-the-Road Route Selection & Decision Alerts*, Clause 3).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1955` (Sprint 2026-40.16).
3. *Root Reason for Existing Formulation*: In ATT-1955, `ForkDecisionCard` was added as an in-flow sequential composable within `Column`, which caused vertical layout displacement whenever triggered. Additionally, tab-level `showNavigationHints` gating was omitted.
4. *Preservation of Core Invariants*: Bounding-box pre-filtering (ATT-2873), candidate route matching, and all autonomous fork binding logic remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking tab with `showNavigationHints = false`,
• *When* approaching a fork in the road ($D_{\text{fork}} \le 300\text{m}$),
• *Then* `ForkDecisionCard` SHALL NOT be displayed or composed on that tab.
• *Given* an active workout tracking tab with `showNavigationHints = true`,
• *When* approaching a fork in the road ($D_{\text{fork}} \le 300\text{m}$),
• *Then* `ForkDecisionCard` SHALL float at `Alignment.TopCenter` on top of the screen content as an overlay,
• *And* the underlying sensor tiles SHALL remain 100% stationary without any layout shift.
• *Given* tracking without an active fork prompt (`decisionState == null`),
• *When* tapping or scrolling over the upper screen area,
• *Then* touch events SHALL pass through directly to underlying sensor tiles.

**Invariants**: Telemetry stationarity, semi-transparency, touch pass-through, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-324: Turn-by-Turn Navigation Prompts Top-Level Spatial Overlay Integration & Design Guideline Harmonization [Verified]
- **Tests**: `TST-UI-284`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `TurnPromptBanner.kt`
- **Rationale**: The system SHALL eliminate cockpit telemetry tile displacement during turn-by-turn navigation guidance, gate navigation prompts strictly behind the tab-level navigation hints setting, and harmonize the visual design of `TurnPromptBanner` with Design Guidelines §§ 5.2, 5.3, 5.4, and 5.7 (ATT-2941, amending `REQ-MAP-028` and `REQ-UI-287`).
- **Description**:
  1. *Top-Level Spatial Overlay Architecture (`SensorGridScreen.kt`) (`REQ-UI-324.1`)*: `TurnPromptBanner` SHALL be removed from the in-flow base cockpit `Column` in `SensorGridScreen.kt`.
  2. *Top-Level Spatial Overlay Architecture (`SensorGridScreen.kt`) (`REQ-UI-324.2`)*: `TurnPromptBanner` SHALL be hosted within the top-level spatial overlay `Column` anchored at `Alignment.TopCenter`, stacked directly above `ReturnNavigationHud` and `ForkDecisionCard`.
  3. *Top-Level Spatial Overlay Architecture (`SensorGridScreen.kt`) (`REQ-UI-324.3`)*: The presence, appearance, vertical expansion, or dismissal of `TurnPromptBanner` SHALL NOT alter the vertical position, layout coordinates, or scroll offset of the underlying sensor grid tiles or live map.
  4. *Strict Per-Tab Navigation Gating (`REQ-UI-324.4`)*: `TurnPromptBanner` SHALL be conditionally gated strictly behind `state.showNavigationHints`.
  5. *Strict Per-Tab Navigation Gating (`REQ-UI-324.5`)*: When `state.showNavigationHints == false` on the active tracking tab, `TurnPromptBanner` SHALL be completely excluded from the Compose composition tree, ensuring 0% touch interception and complete suppression of turn prompts.
  6. *Harmonized Card Visuals & Material 3 Styling (`TurnPromptBanner.kt`) (`REQ-UI-324.6`)*: *Card Shape*: `TurnCueCard` and `OffRouteCard` SHALL adopt `RoundedCornerShape(16.dp)`, harmonizing with `ForkDecisionCard` and Section 5.3.
  7. *Harmonized Card Visuals & Material 3 Styling (`TurnPromptBanner.kt`) (`REQ-UI-324.7`)*: *Container Color & Transparency*: Approaching turn cue SHALL resolve to `MaterialTheme.colorScheme.surfaceContainer.copy(alpha = overlayAlpha)`.
  8. *Harmonized Card Visuals & Material 3 Styling (`TurnPromptBanner.kt`) (`REQ-UI-324.8`)*: Immediate maneuver (`isTurnNow`) SHALL resolve to `MaterialTheme.colorScheme.primaryContainer.copy(alpha = overlayAlpha)`.
  9. *Harmonized Card Visuals & Material 3 Styling (`TurnPromptBanner.kt`) (`REQ-UI-324.9`)*: Off-route warning SHALL resolve to `MaterialTheme.colorScheme.errorContainer.copy(alpha = overlayAlpha)`.
  10. *Harmonized Card Visuals & Material 3 Styling (`TurnPromptBanner.kt`) (`REQ-UI-324.10`)*: *Border Accent*: Turn cue SHALL apply `BorderStroke(1.dp, TTColor.RouteActiveNavigation.copy(alpha = 0.5f))` enforcing the Royal Blue navigation domain accent (§ 5.4 / § 5.7).
  11. *Harmonized Card Visuals & Material 3 Styling (`TurnPromptBanner.kt`) (`REQ-UI-324.11`)*: Off-route warning SHALL apply `BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))`.
  12. *Harmonized Card Visuals & Material 3 Styling (`TurnPromptBanner.kt`) (`REQ-UI-324.12`)*: *Spacing Scale*: Outer padding SHALL be `padding(horizontal = 16.dp, vertical = 6.dp)`.
  13. *Harmonized Card Visuals & Material 3 Styling (`TurnPromptBanner.kt`) (`REQ-UI-324.13`)*: Inner padding SHALL be `padding(horizontal = 16.dp, vertical = 12.dp)` conforming strictly to Section 5.2.
  14. *Preservation of System Invariants (`REQ-UI-324.14`)*: Turn maneuver countdown distances, directional iconography, street name labels, and auto-dismiss timing (`tuningConfig.navigationCueDismissDurationSec`) MUST remain 100% operational.
  15. *Preservation of System Invariants (`REQ-UI-324.15`)*: AMOLED battery saver wake-up, auditory chime dispatch, and 100% clean-room test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-028` (*Visual & Auditory Turn-by-Turn Navigation Prompts*, Clause 4, ATT-1450) and `REQ-UI-287` (*Cockpit Turn Prompt Banner*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1450` (Sprint 2026-40.16) and Ticket `ATT-2632`. Introduced before the top-level spatial overlay architecture was standardized in `ATT-2874` (`REQ-UI-321`) and `ATT-2938` (`REQ-MAP-039`).
3. *Root Reason for Existing Formulation*: Originally placed sequentially in the main Column as an MVP to ensure visibility above the sensor grid. Field desk testing revealed that unexpected layout displacement disrupts visual tracking of core metrics in motion.
4. *Preservation of Core Invariants*: Geodesic distance tracking, battery saver wake-up, chime triggers, and full-suite test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking session on `SensorGridScreen`,
• *When* a turn cue or off-route alert appears,
• *Then* `TurnPromptBanner` floats at `Alignment.TopCenter` within the top-level spatial overlay stack,
• *And* underlying sensor tiles remain 100% stationary without layout shifts.
• *Given* an active tracking tab with `showNavigationHints = false`,
• *When* navigating an active route,
• *Then* `TurnPromptBanner` is completely excluded from the Compose composition tree.
• *Given* `TurnPromptBanner` composed on screen,
• *When* inspecting card styling,
• *Then* shape is `RoundedCornerShape(16.dp)`, border is `TTColor.RouteActiveNavigation.copy(alpha = 0.5f)`, container uses `surfaceContainer` / `primaryContainer`, and inner padding is `16.dp` horizontal and `12.dp` vertical.

**Invariants**: Turn detection, battery saver wake-up, audio alerts, and 100% test pass rate MUST NOT be broken.

### REQ-UI-325: Removal of Duplicate Upper Active Route Banner and Direct RouteCard Cancellation Integration [Verified]
- **Tests**: `TST-UI-285`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteSelectorSheet.kt`
- **Rationale**: The system SHALL eliminate duplicate active route representation in `RouteSelectorSheet.kt` by removing the pinned upper `ActiveRouteBanner` from `RouteSelectorContent` and integrating direct 1-tap route cancellation onto the active `RouteCard` in the scrollable route list (ATT-2943, amending `REQ-UI-280`).
- **Description**:
  1. *Elimination of Upper Active Route Banner (`RouteSelectorSheet.kt`) (`REQ-UI-325.1`)*: `RouteSelectorContent` SHALL NOT compose `ActiveRouteBanner` or render an upper active route card beneath the sheet header.
  2. *Elimination of Upper Active Route Banner (`RouteSelectorSheet.kt`) (`REQ-UI-325.2`)*: The active route SHALL appear exclusively within the scrollable `LazyColumn` route list rendered by `RouteCard`.
  3. *Direct 1-Tap Active Route Cancellation on `RouteCard` (`REQ-UI-325.3`)*: `RouteCard` SHALL accept parameter `onClearRoute: (() -> Unit)? = null`.
  4. *Direct 1-Tap Active Route Cancellation on `RouteCard` (`REQ-UI-325.4`)*: When `isActive == true`, `RouteCard` SHALL render an `IconButton` with `Icons.Default.Close` (`contentDescription = stringResource(id = R.string.route_action_clear)`), allowing the athlete to stop/clear active navigation with 1 tap directly from the route item.
  5. *Direct 1-Tap Active Route Cancellation on `RouteCard` (`REQ-UI-325.5`)*: Clicking on an inactive `RouteCard` SHALL select that route (`viewModel.selectRoute(route.summary.id)`) and trigger `onRouteSelected`.
  6. *Preservation of System Invariants (`REQ-UI-325.6`)*: `ActiveRouteBanner` composable definition SHALL remain present in `RouteSelectorSheet.kt` for API/test contract backward compatibility.
  7. *Preservation of System Invariants (`REQ-UI-325.7`)*: Active route visual distinction via `secondaryContainer` card background and `"ACTIVE"` badge chip MUST remain strictly intact.
  8. *Preservation of System Invariants (`REQ-UI-325.8`)*: Mid-Ride Heimweg card (`MidRideHeimwegCard`), authentic sport icon colors (`Color.Unspecified`), empty state handling, and 100% test pass rate MUST be preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-280` (*Streamlined Route Selector: Removal of Sort Tabs and Pinned Heimweg Card in Favor of Proximity-Recency Ranking*, Clause 3, ATT-2459).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2459` (Sprint 2026-41.1) and Ticket `ATT-1835` (Sprint 2026-40.14).
3. *Root Reason for Existing Formulation*: `ActiveRouteBanner` was originally placed at the top because `RouteCard` lacked a stop/cancellation button. However, once `RouteCard` was enhanced with the `"ACTIVE"` badge chip, rendering both the banner and the card caused duplicate visual clutter and occupied unnecessary screen height.
4. *Preservation of Core Invariants*: 1-tap route cancellation, active badge prominence, candidate route switching, and 100% full-suite unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active navigated route set in the route repository,
• *When* the athlete opens `RouteSelectorModalBottomSheet`,
• *Then* `RouteSelectorContent` SHALL NOT render the upper `ActiveRouteBanner`,
• *And* the active route SHALL appear exactly once inside the scrollable route list.
• *Given* the active route rendered as `RouteCard` in the route list,
• *When* inspecting the card,
• *Then* it displays the `"ACTIVE"` badge chip and a close/clear action button (`Icons.Default.Close`),
• *And* tapping the close button immediately stops active navigation.
• *Given* an inactive route card in the list,
• *When* the athlete taps the card,
• *Then* that route is selected and the bottom sheet dismisses.

**Invariants**: 1-tap route cancellation, active badge styling, authentic sport icon colors, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-326: Tracking Map Recomposition Boundary Isolation and Telemetry Decoupling [Verified]
- **Tests**: `TST-UI-286`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `TrackingViewModel.kt`
- **Rationale**: The system SHALL isolate the live Google Map composable in `SensorGridScreen.kt` from high-frequency sensor telemetry recomposition churn by establishing an `@Immutable` sub-state model, extracting a dedicated `TrackingMapContainer` recomposition barrier with memoized layer DSL content, and decoupling map data computation from volatile sensor telemetry in `TrackingViewModel.kt` (ATT-2944, complementing `REQ-UI-275` and `REQ-UI-295`).
- **Description**:
  1. *Sub-State Model Isolation (`TrackingMapState`) (`REQ-UI-326.1`)*: The system SHALL define `@Immutable data class TrackingMapState` in `com.atrainingtracker.trainingtracker.ui.tracking.tracking` encapsulating all map-specific rendering parameters: `showMap: Boolean = false`, `zoomFocus: MapZoomFocus = MapZoomFocus.TRACK_AND_MARKERS`, `userBearing: Float = 0f`, `userSpeed: Float = 0f`, `bSportType: BSportType = BSportType.UNKNOWN`, `currentTrack: List<LatLng> = emptyList()`, `mapTracks: List<MapTrack> = emptyList()`, `mapSegments: List<MapSegment> = emptyList()`, `activeLiveSegmentIds: Set<Long> = emptySet()`, `mapRoutes: List<MapRoute> = emptyList()`, `mapMarkers: List<LocationMarker> = emptyList()`.
  2. *Sub-State Model Isolation (`TrackingMapState`) (`REQ-UI-326.2`)*: `TrackingScreenState` SHALL incorporate `val mapState: TrackingMapState = TrackingMapState()` and expose backward-compatible accessors for existing map properties.
  3. *Dedicated Recomposition Barrier (`TrackingMapContainer`) (`REQ-UI-326.3`)*: The system SHALL implement observable UI state in `SensorGridScreen.kt`.
  4. *Dedicated Recomposition Barrier (`TrackingMapContainer`) (`REQ-UI-326.4`)*: Inside `TrackingMapContainer`, the `MapContentScope.() -> Unit` lambda passed to `ATrainingTrackerMap` SHALL be memoized via `remember(mapState.mapTracks, mapState.mapSegments, mapState.activeLiveSegmentIds, mapState.mapRoutes, mapState.mapMarkers, mapState.currentTrack)`.
  5. *Dedicated Recomposition Barrier (`TrackingMapContainer`) (`REQ-UI-326.5`)*: `SensorGridScreen.kt` SHALL compose `TrackingMapContainer` in place of direct `ATrainingTrackerMap` composition.
  6. *Dedicated Recomposition Barrier (`TrackingMapContainer`) (`REQ-UI-326.6`)*: When `SensorGridScreen` recomposes solely due to high-frequency sensor telemetry changes (`state.fields`), the Compose compiler SHALL skip `TrackingMapContainer`, eliminating all map DSL re-allocations and bounds calculations.
  7. *ViewModel State Decoupling (`TrackingViewModel.kt`) (`REQ-UI-326.7`)*: `TrackingViewModel` SHALL decouple map state generation from `allFilteredSensorData`.
  8. *ViewModel State Decoupling (`TrackingViewModel.kt`) (`REQ-UI-326.8`)*: Emitting new telemetry values (Heart Rate, Cycling Power, Cadence, Speed, 1 Hz timer tick) SHALL preserve the existing `TrackingMapState` instance without re-mapping routes or recreating map layer lists.
  9. *Preservation of System Invariants (`REQ-UI-326.9`)*: User location arrow streaming via `currentLocationFlow` and recorded live track updates via `currentTrack` MUST remain responsive.
  10. *Preservation of System Invariants (`REQ-UI-326.10`)*: Dynamic map visibility (`showMap`), flexible vertical expansion in tracking/preview mode, and configuration mode toggle cards (`REQ-UI-295`) MUST remain strictly preserved. 100% full-suite unit test pass rate across all tracking and map test suites.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-326`), complementing `REQ-UI-275` (*Unified WYSIWYG Tracking Tab Configuration*, ATT-2360) and `REQ-UI-295` (*Unified Scrollable Container Architecture*, ATT-2620).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2360` (commit `ec2b94b9`) and `ATT-2620` (commit `e5033b5c`).
3. *Root Reason for Existing Formulation*: `ATrainingTrackerMap` was embedded directly in `SensorGridScreen` with an un-remembered trailing lambda during initial cockpit development, causing continuous recomposition churn and DSL re-allocations on every 1 Hz sensor telemetry tick.
4. *Preservation of Core Invariants*: Full backward compatibility of `TrackingScreenState`, live track recording, user location tracking, and 100% test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* active workout tracking on `SensorGridScreen`,
• *When* sensor telemetry updates (e.g. Heart Rate changes, 1 Hz duration timer tick),
• *Then* `SensorGridScreen` recomposes to update sensor metric tiles,
• *And* `TrackingMapContainer` is skipped by the Compose runtime,
• *And* zero layer lambda allocations or bounds recalculations occur.
• *Given* active workout tracking on `SensorGridScreen`,
• *When* an active route is selected/deselected, a map layer is toggled, or a new track point is recorded,
• *Then* `TrackingMapState` updates,
• *And* `TrackingMapContainer` recomposes smoothly with the updated map content.
• *Given* active workout tracking with follow-me mode enabled,
• *When* GPS location fixes arrive on `currentLocationFlow`,
• *Then* the user location arrow and follow-me camera smoothly follow the athlete without stutter or frame drops.

**Invariants**: Dynamic map visibility, user location arrow streaming, recorded track updates, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-327: Tracking Tab Live Climb and Segment Cockpit BottomSheet Active-Tab Gating & State Synchronization [Verified]
- **Tests**: `TST-UI-287`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Rationale**: The system SHALL strictly suppress the live climb and segment bottom sheet (`BottomSheetScaffold`) on any tracking tab where Live Climbs or Live Segments are disabled or when the tab is not the currently active page in `HorizontalPager`, eliminating bottom sheet peek artifacts, cold-start flashes, and cross-tab state bleeding (ATT-2945, amending `REQ-UI-275` and `REQ-UI-295`).
- **Description**:
  1. *Active Tab Parameterization & Pre-composition Isolation (`REQ-UI-327.1`)*: `TrackingTabsScreen.kt` SHALL determine active tab status for each page in `HorizontalPager`: `isTabActive = (pagerState.currentPage == targetPage)` (where `targetPage = index + 1` in `TRACKING` mode, accounting for the Control Tab on page 0).
  2. *Active Tab Parameterization & Pre-composition Isolation (`REQ-UI-327.2`)*: `TrackingTabGridContent` and `SensorGridScreen` SHALL accept parameter `isTabActive: Boolean = true` (defaulting to `true` for standalone testing and preview).
  3. *Active Tab Parameterization & Pre-composition Isolation (`REQ-UI-327.3`)*: In `SensorGridScreen.kt`, bottom sheet activation SHALL be gated strictly behind: `shouldShowBottomSheet` requiring `isTabActive` alongside active live segments or live climbs.
  4. *Deterministic Sheet State Lifecycle & Hidden State Synchronization (`REQ-UI-327.4`)*: `scaffoldState` in `SensorGridScreen.kt` SHALL initialize `bottomSheetState` with: `initialValue = if (shouldShowBottomSheet) SheetValue.PartiallyExpanded else SheetValue.Hidden` and `skipHiddenState = false`.
  5. *Deterministic Sheet State Lifecycle & Hidden State Synchronization (`REQ-UI-327.5`)*: `SensorGridScreen.kt` SHALL execute a lifecycle-bound side effect that: (a) when `!shouldShowBottomSheet`: if `scaffoldState.bottomSheetState.currentValue != SheetValue.Hidden`, calls `scaffoldState.bottomSheetState.hide()`; (b) when `shouldShowBottomSheet`: if `scaffoldState.bottomSheetState.currentValue == SheetValue.Hidden`, calls `scaffoldState.bottomSheetState.partialExpand()`.
  6. *Complete Surface & Peek Artifact Suppression (`REQ-UI-327.6`)*: When `!shouldShowBottomSheet`: `sheetPeekHeight = 0.dp`, `sheetSwipeEnabled = false`, `sheetShadowElevation = 0.dp`, `sheetTonalElevation = 0.dp`, `sheetContainerColor = Color.Transparent`, and `sheetContent` SHALL NOT render any placeholder `Box` (render an empty composable block). When `shouldShowBottomSheet`: `sheetPeekHeight = BottomSheetDesign.PeekHeightLiveSegment + navBarHeight`, `sheetSwipeEnabled = true`, `sheetShadowElevation = BottomSheetDesign.SheetShadowElevation`, `sheetTonalElevation = BottomSheetDesign.SheetTonalElevation`, `sheetContainerColor = MaterialTheme.colorScheme.surface`.
  7. *State Hygiene & Backward-Compatible Defaults (`TrackingViewModel.kt`) (`REQ-UI-327.7`)*: `TrackingScreenState.showLiveClimbs` SHALL retain its default value of `true` (`val showLiveClimbs: Boolean = true`) for complete backward compatibility with `REQ-UI-275`, while active climb sheet display is strictly gated by `isTabActive && shouldShowBottomSheet` runtime evaluation. Full ClimbPro cockpit functionality (`LiveClimbSheet`) on tabs where `showLiveClimbs == true` during active climbs (`APPROACHING` / `ON_CLIMB`). Strava Live Segments (`LiveSegmentSheet`) priority and rendering. Dynamic expand/collapse drag gestures and swipe interactions on active tabs. Full compliance with `TrackingTabWysiwygContractTest.kt` (`REQ-UI-275` / `REQ-UI-295`). 100% full clean-room unit test pass rate across all 2,253+ tests.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-275` (*Unified WYSIWYG Tracking Tab Configuration with Spatial Overlays and Per-Tab Popup Toggles*, Clause 6b, ATT-2360) and `REQ-UI-295` (*Unified Scrollable Container Architecture*, Clause 4, ATT-2620).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1281` (Sprint 2026-40.14), Ticket `ATT-2360` (Sprint 2026-41.1), Ticket `ATT-2620` (Sprint 2026-41.3).
3. *Root Reason for Existing Formulation*: `skipHiddenState = false` was declared, but no code ever drove `bottomSheetState.hide()`, and `initialValue` was hardcoded to `PartiallyExpanded`. In M3 Compose, setting `sheetPeekHeight = 0.dp` without hiding leaves the elevated surface and shadow at the bottom edge, creating a visible peek line, while pre-composition in HorizontalPager bled sheet state across tabs.
4. *Preservation of Core Invariants*: ClimbPro display on enabled tabs, Live Segments priority, swipe gestures, and 100% full-suite test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking session with an active climb,
• *When* viewing a tracking tab where `showLiveClimbs == false`,
• *Then* `scaffoldState.bottomSheetState` is in `SheetValue.Hidden`, `sheetPeekHeight` is `0.dp`, `sheetShadowElevation` is `0.dp` with `Color.Transparent` container, and no climb bottom sheet, surface, or peek banner is visible.
• *Given* an active workout tracking session with an active climb,
• *When* swiping between tabs with Live Climbs enabled and disabled,
• *Then* the climb sheet smoothly hides on disabled tabs and restores on enabled tabs without horizontal drag contention or state bleeding.
• *Given* cold start initialization of a tab with `showLiveClimbs == false`,
• *When* the screen initializes,
• *Then* `isTabActive && shouldShowBottomSheet` strictly gates the bottom sheet, preventing any transient active climb sheet flashes prior to database view info loading.

**Invariants**: ClimbPro cockpit on enabled tabs, Live Segments priority, dynamic drag gestures, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-328: Live Climb Cockpit Sheet Visual Design Alignment with Live Segment System [Verified]
- **Tests**: `TST-UI-288`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LiveClimbSheet.kt`
- **Rationale**: The system SHALL refactor `LiveClimbSheet.kt` to harmonize layout hierarchy, spacing, and typography with the Strava Live Segment popup (`SegmentHeader.kt` / `SegmentLiveDetails.kt`) (ATT-2947, amending `REQ-MAP-027` and harmonizing with `REQ-UI-196`) (ATT-2945).
- **Description**: The system SHALL refactor `LiveClimbSheet.kt` to harmonize layout hierarchy, spacing, and typography with the Strava Live Segment popup (`SegmentHeader.kt` / `SegmentLiveDetails.kt`) (ATT-2947, amending `REQ-MAP-027` and harmonizing with `REQ-UI-196`): Top Header Row (`LiveClimbSheet.kt`): Dedicated 32dp terrain/climb icon (`Icons.Default.Terrain`, tint = `MaterialTheme.colorScheme.primary`); Top Header Row (`LiveClimbSheet.kt`): High-prominence climb title rendered in `MaterialTheme.typography.titleLarge`, `FontWeight.Bold`, single-line with `TextOverflow.Ellipsis`, occupying the remaining horizontal width; Top Header Row (`LiveClimbSheet.kt`): Right-aligned `ClimbCategoryChip` badge in the top row; Subtitle Status & Route Counter Row (`LiveClimbSheet.kt`): Left: Live climb status label/badge (`ClimbStatusBadge`), displaying approaching distance (when `APPROACHING`), "On Climb" (when `ON_CLIMB`), or "Summit" (when `FINISHED`); Subtitle Status & Route Counter Row (`LiveClimbSheet.kt`): Right: Route climb counter (e.g. "Climb 2 of 5") or total ascent gain formatted in `MaterialTheme.typography.labelLarge`, `FontWeight.Bold`, `color = MaterialTheme.colorScheme.primary`; Standardized Section Divider: `HorizontalDivider` with 0.5dp thickness, `MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)`, and `16.dp` horizontal padding; Live Telemetry HUD Progression: Left column: Remaining distance to summit in `MaterialTheme.typography.titleLarge` bold and remaining elevation gain in `MaterialTheme.typography.bodyLarge` bold (`color = MaterialTheme.colorScheme.onSurfaceVariant`); Live Telemetry HUD Progression: Right column (end-aligned): Current instantaneous gradient percentage in `MaterialTheme.typography.headlineMedium` bold monospace font (`color = MaterialTheme.colorScheme.primary`), labeled with "Grade" in `MaterialTheme.typography.labelSmall`; Elevation Profile Presentation: Seamlessly integrated `ClimbProfileCanvas` (height: 64dp) displaying dynamic grade color bands and real-time rider position marker; 9-Language Localization Parity: String resources for all labels, counters, and status badges maintained across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT); Preservation of System Invariants: Exact mathematical calculation of distance to summit, remaining elevation gain, and instantaneous gradient; Preservation of System Invariants: Dynamic elevation profile canvas geometry, gradient color mapping, and rider pin interpolation; Preservation of System Invariants: BottomSheetScaffold suppression on disabled/inactive tabs (`REQ-UI-327` / `ATT-2945`); Preservation of System Invariants: 100% full clean-room unit test pass rate across the full test suite.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-027` (*ClimbPro Real-Time Live Climb Cockpit Sheet with Dynamically Colored Gradient Profile & Elevation Pacing*, ATT-1281).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-40.14 (`ATT-1281`).
3. *Root Reason for Existing Formulation*: The initial implementation focused on profile canvas math and gradient interpolation. The header and HUD metrics were created ad-hoc with inverted chip placement and small typography, divergent from the `SegmentHeader` design standard.
4. *Preservation of Core Invariants*: `ClimbProfileCanvas` math, rider pin animation, `ClimbCategoryChip` color coding, tab gating (`ATT-2945`), and full test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active live climb rendered in `LiveClimbSheet`,
• *When* inspecting the top header row,
• *Then* it displays a 32dp climb icon on the left, climb name in `titleLarge` bold with ellipsis, and `ClimbCategoryChip` right-aligned.
• *Given* an active climb on a route with 5 climbs,
• *When* approaching climb 2 in 250m,
• *Then* the subtitle row displays `ClimbStatusBadge` with "Approaching (250 m)" on the left, and route counter "Climb 2 of 5" on the right in `labelLarge` bold primary color.
• *Given* `LiveClimbSheet` during active climbing (`ON_CLIMB`),
• *When* inspecting telemetry metrics,
• *Then* a 0.5dp divider separates header from telemetry, remaining distance is `titleLarge` bold, remaining elevation is `bodyLarge` bold, and current gradient is `headlineMedium` bold monospace font.
• *Given* `LiveClimbSheet` rendered in the cockpit,
• *When* inspecting the elevation profile,
• *Then* `ClimbProfileCanvas` renders smoothly with gradient color bands and the rider pin indicator.

**Invariants**: Exact distance/elevation math, profile canvas gradient color mapping, rider pin interpolation, and 100% test pass rate MUST NOT be broken.

### REQ-UI-329: Material 3 Jetpack Compose Workout Recovery Dialog Architecture & Contextual Kill Diagnosis Presentation [Verified]
- **Tests**: `TST-UI-289`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StartOrResumeDialog.kt`
- **Rationale**: The system SHALL modernize `StartOrResumeDialog.kt` from a legacy Android View dialog to a Material 3 Jetpack Compose dialog architecture, featuring contextual kill reason iconography, structured message containerization, clear action button hierarchy, and full theme integration (ATT-2948, amending `REQ-STB-012` and harmonizing with `REQ-STB-003` and Epic `ATT-355`).
- **Description**:
  1. *Compose Dialog Migration & DialogFragment Contract (`REQ-UI-329.1`)*: `StartOrResumeDialog` SHALL continue to inherit `DialogFragment` (`androidx.fragment.app.DialogFragment`), strictly preserving `StartOrResumeDialog.TAG`, `attachInterface(Context)`, and `StartOrResumeInterface` callbacks (`chooseStart()`, `chooseResume()`).
  2. *Compose Dialog Migration & DialogFragment Contract (`REQ-UI-329.2`)*: In `onCreateView` (or `onCreateDialog`), the dialog view hierarchy SHALL be hosted inside `ComposeView` with `ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed`, wrapped in `ATrainingTrackerTheme`.
  3. *Compose Dialog Migration & DialogFragment Contract (`REQ-UI-329.3`)*: The underlying dialog window SHALL configure a transparent background (`dialog?.window?.setBackgroundDrawableResource(android.R.color.transparent)`), delegating modal surface geometry, rounded corners (`RoundedCornerShape(28.dp)`), container coloring (`MaterialTheme.colorScheme.surfaceContainerHigh`), and tonal elevation (`6.dp`) to Material 3 `Surface`.
  4. *Contextual Semantic Iconography & Header Hierarchy (`REQ-UI-329.4`)*: The dialog header SHALL display a dedicated 36dp semantic icon and bold title (`MaterialTheme.typography.titleLarge`, `FontWeight.Bold`, centered alignment) dynamically mapped to `KillDiagnosis.reason`: `KillReason.BATTERY_KILL`: `Icons.Default.BatteryAlert` with semantic warning/error accent, displaying `R.string.unfinished_workout_title_battery`. `KillReason.LOW_MEMORY`: `Icons.Default.Memory` with primary accent, displaying `R.string.unfinished_workout_title_memory`. `KillReason.PERMISSION_REVOKED`: `Icons.Default.Security` with semantic error accent, displaying `R.string.unfinished_workout_title_permission`. `KillReason.GENERIC_UNFINISHED`: `Icons.Default.DirectionsRun` with primary accent, displaying `R.string.unfinished_workout_title`.
  5. *Structured Message Container & Typographic Separation (`REQ-UI-329.5`)*: When `diagnosis.reason != KillReason.GENERIC_UNFINISHED`, the forensic explanation (including progressive escalation stages 1, 2, 3, and Strava activity note) SHALL be formatted inside a subtle tinted callout container (`MaterialTheme.colorScheme.surfaceContainer` with `RoundedCornerShape(12.dp)` and `padding(12.dp)`).
  6. *Structured Message Container & Typographic Separation (`REQ-UI-329.6`)*: The user decision prompt (`R.string.start_or_resume_dialog_message`) SHALL be rendered distinctly in `MaterialTheme.typography.bodyMedium` (`color = MaterialTheme.colorScheme.onSurfaceVariant`) below the diagnostic callout container.
  7. *Action Button Hierarchy (`REQ-UI-329.7`)*: Primary action: "Fortsetzen" (`R.string.resume_workout`) SHALL be rendered as a filled `Button`, invoking `startOrResumeInterface?.chooseResume()` and dismissing the dialog upon tap.
  8. *Action Button Hierarchy (`REQ-UI-329.8`)*: Secondary action: "Neues Training" (`R.string.start_new_workout`) SHALL be rendered as an `OutlinedButton`, invoking `startOrResumeInterface?.chooseStart()` and dismissing the dialog upon tap.
  9. *Action Button Hierarchy (`REQ-UI-329.9`)*: Contextual action: When `diagnosis.shouldShowBatteryButton == true`, the dialog SHALL render a full-width `FilledTonalButton` or `OutlinedButton` labeled "Akku-Optimierung deaktivieren" (`R.string.action_disable_battery_optimization`), invoking `ProcessExitReasonHelper.openBatteryOptimizationSettings(context)` and dismissing the dialog upon tap.
  10. *9-Language Localization Parity (`REQ-UI-329.10`)*: All string resources utilized in `StartOrResumeDialog` SHALL be maintained with 100% translation parity across all 9 application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  11. *Preservation of System Invariants (`REQ-UI-329.11`)*: `StartOrResumeInterface` contracts and `StartOrResumeDialogContractTest.kt` inheritance assertions MUST NOT be broken.
  12. *Preservation of System Invariants (`REQ-UI-329.12`)*: Direct system intent for battery optimization (`ProcessExitReasonHelper.openBatteryOptimizationSettings`) MUST remain fully functional. 100% clean-room test pass rate across all unit tests.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-STB-012` (*Forensic Process Kill Diagnosis, Dynamic Rationale Titles, Empathetic Escalation & Direct Battery Exemption Guidance*, ATT-2079).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-40.16 (`ATT-2079`, commit `95e0c511`).
3. *Root Reason for Existing Formulation*: The initial implementation focused on integrating Android 11+ `ApplicationExitInfo` and `PowerManager` logic. The UI was wrapped inside `AlertDialog.Builder` as a quick expedient to ensure feature delivery without refactoring to Compose during that sprint.
4. *Preservation of Core Invariants*: Resumption contracts (`chooseStart()`, `chooseResume()`), direct battery optimization settings intent, idempotent escalation counting, and 100% 9-language localization parity remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an interrupted workout detected with kill reason `BATTERY_KILL`,
• *When* `StartOrResumeDialog` renders,
• *Then* the dialog displays `Icons.Default.BatteryAlert` and title "Workout Interrupted: Battery Optimization" in `titleLarge` bold font.
• *Given* an interrupted workout detected with kill reason `LOW_MEMORY`,
• *When* `StartOrResumeDialog` renders,
• *Then* the dialog displays `Icons.Default.Memory` and title "Workout Interrupted: Low Memory".
• *Given* an interrupted workout detected with kill reason `PERMISSION_REVOKED`,
• *When* `StartOrResumeDialog` renders,
• *Then* the dialog displays `Icons.Default.Security` and title "Workout Interrupted: Permission Revoked".
• *Given* an interrupted workout with `GENERIC_UNFINISHED`,
• *When* `StartOrResumeDialog` renders,
• *Then* the dialog displays `Icons.Default.DirectionsRun` and title "Workout Interrupted".
• *Given* an interrupted workout with diagnostic details,
• *When* rendered,
• *Then* the explanation is enclosed within a tinted callout container, and the resume prompt is rendered separately below.
• *Given* action buttons rendered,
• *When* inspecting hierarchy,
• *Then* "Resume prev." is a filled `Button` and "Start new" is an `OutlinedButton`, with "Disable Battery Optimization" visible when `shouldShowBatteryButton == true`.

**Invariants**: Resumption contracts, battery settings intent, DialogFragment inheritance, and 100% test pass rate MUST NOT be broken.

### REQ-UI-330: In-Ride Fork Decision Card Directional Grouping, Clean Surface Styling & Glanceability Optimization [Verified]
- **Tests**: `TST-UI-290`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ForkDecisionCard.kt`
- **Rationale**: The system SHALL modernize `ForkDecisionCard.kt` to optimize glanceability on bike mounts through directional route grouping, crisp white surface styling, and elimination of redundant selection hints (ATT-2962, amending `REQ-MAP-031`).
- **Description**:
  1. *Clean Surface & Border Styling (`REQ-UI-330.1`)*: The outer container card SHALL use `MaterialTheme.colorScheme.surface` with `overlayAlpha` (crisp white in light theme) instead of `surfaceVariant`.
  2. *Clean Surface & Border Styling (`REQ-UI-330.2`)*: The outer card SHALL apply a subtle border: `BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))`.
  3. *Clean Surface & Border Styling (`REQ-UI-330.3`)*: Inner direction group cards SHALL use `MaterialTheme.colorScheme.surface` or `surfaceContainerLow` with `BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))` and `RoundedCornerShape(12.dp)`.
  4. *Directional Route Grouping (`REQ-UI-330.4`)*: The card SHALL group `decisionState.branches` by `ForkDirection` (`branches.groupBy { it.direction }`).. For each direction group: Render a single direction indicator column on the left containing the direction arrow icon and localized heading label (`R.string.fork_direction_*`) in `labelSmall` bold primary color; render a vertical divider separating the direction column from the routes column; in the right-hand column, stack all candidate routes matching that direction, with a 0.5dp `HorizontalDivider` between multiple routes under the same heading.
  5. *Redundant Hint Text Removal (`REQ-UI-330.5`)*: The selection hint text (`R.string.fork_select_hint` / "Tippen zum Auswählen" / "Tap to select") SHALL be completely removed from candidate route rows, dedicating the entire row width to the route title (`maxLines = 1`, `TextOverflow.Ellipsis`) and distance/elevation metrics.
  6. *Interaction & Callback Preservation (`REQ-UI-330.6`)*: Each route row item SHALL remain interactive, invoking `onRouteSelected(branch.routeId)` upon user click.
  7. *Interaction & Callback Preservation (`REQ-UI-330.7`)*: The dismissal close button SHALL invoke `onDismiss()`.. Ensure all utilized string resources exist across EN, DE, ES, FR, IT, JA, NL, PL, PT.. Provide `@Preview` composables for light and dark themes; maintain 100% full clean-room unit test pass rate.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-031` (*In-Ride Fork Route Decision Card HUD Layout & Selection Interactions*, Sprint 2026-41.2, ATT-2481).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-41.2 (`ATT-2481`).
3. *Root Reason for Existing Formulation*: The original design was a flat list where every route candidate was displayed in a separate card repeating the direction icon and adding a verbose tap hint.
4. *Preservation of Core Invariants*: `ForkDecisionState` consumption, `onRouteSelected` callback, `onDismiss` callback, animated entrance/exit, and countdown distance header formatting remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active fork decision card rendered in the Cockpit HUD,
• *When* inspecting candidate route rows,
• *Then* the "Tippen zum Auswählen" / "Tap to select" hint text is NOT displayed, allowing maximum width for route names and metrics.
• *Given* candidate routes diverging at an approaching fork (e.g. 2 routes straight ahead and 1 route turning right),
• *When* the fork decision card renders,
• *Then* the routes are grouped under their respective directions (one unified group for "Gerade aus" containing both straight routes, and a distinct group for "Rechts" containing the right-turning route).
• *Given* the fork decision card rendered on screen,
• *When* inspecting the visual theme,
• *Then* the card container and inner groups render with `MaterialTheme.colorScheme.surface` and subtle light borders (`outlineVariant`), with no grey container styling.

**Invariants**: Selection and dismiss callbacks, countdown distance header formatting, and 100% test pass rate MUST NOT be broken.

### REQ-UI-331: Live Segment Elevation Profile Dynamic Position Marker & Scrub Distance Synchronization [Verified]
- **Tests**: `TST-UI-291`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LIveSegmentSheet.kt`, `MapDetailLayout.kt`
- **Rationale**: The system SHALL propagate the athlete's real-time distance along an active segment to the elevation profile chart within `LiveSegmentSheet.kt` and synchronize scrub distance clearance in `MapDetailLayout.kt` (ATT-2967).
- **Description**:
  1. *Scrub Distance Evaluation (`LIveSegmentSheet.kt`) (`REQ-UI-331.1`)*: `LiveSegmentSheet` SHALL evaluate `val externalScrubDistance: Double?` based on `liveSegment.liveData.segmentStatus`: `LiveSegmentStatus.ON_SEGMENT` or `LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH`: evaluates to `liveSegment.liveData.distanceOnSegment_raw`.. `LiveSegmentStatus.FINISHED`: evaluates to `liveSegment.staticData.summary.distance.toDouble().coerceAtLeast(liveSegment.liveData.distanceOnSegment_raw)`.. `LiveSegmentStatus.APPROACHING` or `LiveSegmentStatus.FAR_FAR_AWAY`: evaluates to `null`.
  2. *Scrub Distance Evaluation (`LIveSegmentSheet.kt`) (`REQ-UI-331.2`)*: `LiveSegmentSheet` SHALL supply `externalScrubDistance = externalScrubDistance` to `MapDetailLayout`.
  3. *Scrub Distance Synchronization & Clearance (`MapDetailLayout.kt`) (`REQ-UI-331.3`)*: `MapDetailLayout` SHALL execute lifecycle-bound side effect without null gating, ensuring that transitioning to `null` (e.g. returning to approaching status or sheet reset) immediately clears any active scrubber marker from the elevation profile canvas.
  4. *Dynamic Elevation Position Marker Rendering (`REQ-UI-331.4`)*: When `selectedDistance` is non-null, the elevation profile chart components (`ElevationProfileChart.kt` / `ElevationView.kt`) SHALL render the location pin / scrubber dot at the indicated metric distance along the segment profile curve.
  5. *Preservation of System Invariants (`REQ-UI-331.5`)*: Clamped wrap-content height without viewport expansion (`REQ-UI-270`, `TST-UI-229`), suppressed map and zoom controls (`REQ-UI-197`), unified surface background (`REQ-UI-196`), and 100% full-suite unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-331`), enhancing `LiveSegmentSheet.kt` (`REQ-UI-196` / `REQ-UI-270`) and leveraging `MapDetailLayout` scrub distance synchronization (`REQ-UI-302`).
2. *Historical Origin & Commit Trace*: Sprint 2026-40.15 (`ATT-1644` / `ATT-1735`) and Sprint 2026-40.16 (`ATT-2231` / `ATT-2583`).
3. *Root Reason for Existing Formulation*: `LiveSegmentSheet` was built prior to the introduction of `externalScrubDistance` on `MapDetailLayout`, so `externalScrubDistance` was omitted and defaulted to `null`, preventing the elevation profile from showing athlete position.
4. *Preservation of Core Invariants*: Header structure, 0.5dp divider, metric details, clamped bottom sheet height, and full-suite test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking a live segment in status `ON_SEGMENT` with 152m completed,
• *When* viewing `LiveSegmentSheet`,
• *Then* `externalScrubDistance` is passed as 152.0m, and the elevation profile renders a location marker pin at the 152m point on the profile curve.
• *Given* an approaching live segment in status `APPROACHING`,
• *When* viewing `LiveSegmentSheet`,
• *Then* `externalScrubDistance` is `null`, and no location marker is rendered on the elevation profile ahead.
• *Given* a completed live segment in status `FINISHED`,
• *When* viewing `LiveSegmentSheet`,
• *Then* `externalScrubDistance` snaps to the end of the segment profile.

**Invariants**: Clamped sheet height, surface colors, suppressed zoom controls, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-335: Dynamic Map-Aware Navigation Hints Overlay Anchoring over Embedded Map View [Verified]
- **Tests**: `TST-UI-295`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `SensorGridScreenRouteIntegrationTest.kt`
- **Rationale**: The system SHALL dynamically anchor the active navigation hints overlay (`TurnPromptBanner`, `ReturnNavigationHud`, `ForkDecisionCard`) based on the presence of an embedded map view within the active tracking tab (ATT-3100, amending `REQ-UI-324` and `REQ-MAP-031`).
- **Description**:
  1. *Map-Present Navigation Overlay Anchoring (`SensorGridScreen.kt`) (`REQ-UI-335.1`)*: In `SensorGridScreen.kt`, when `state.mapState.showMap == true`, the navigation hints overlay SHALL be anchored inside the map container Box at `Alignment.TopCenter`, situated directly below the in-flow scrollable sensor grid.
  2. *Map-Present Navigation Overlay Anchoring (`SensorGridScreen.kt`) (`REQ-UI-335.2`)*: The topmost sensor fields SHALL remain 100% unobstructed and visible during all navigation prompt presentations.
  3. *Map-Absent Navigation Overlay Anchoring (`SensorGridScreen.kt`) (`REQ-UI-335.3`)*: When `state.mapState.showMap == false` (e.g. pure sensor grid tabs), the navigation hints overlay SHALL remain anchored at `Alignment.TopCenter` of the root tracking layout `Box`, floating over the top of the tab.
  4. *Unified Navigation Hints Overlay Architecture (`REQ-UI-335.4`)*: The system SHALL encapsulate `TurnPromptBanner`, `ReturnNavigationHud`, and `ForkDecisionCard` inside a reusable composable `NavigationHintsOverlay`.
  5. *Unified Navigation Hints Overlay Architecture (`REQ-UI-335.5`)*: The placement between map-container overlay and root-container overlay SHALL be strictly mutually exclusive to prevent duplicated rendering.
  6. *Zero-Telemetry-Displacement Invariant (`REQ-UI-335.6`)*: Navigation cue appearance, distance countdowns, and dismissals SHALL float over the host container as non-displacing overlays without altering sensor field dimensions, scroll state, or map canvas boundaries.
  7. *Preservation of System Invariants (`REQ-UI-335.7`)*: Isolated recomposition barrier (`@Immutable TrackingMapState`), cue transparency tokens (`tuningConfig.navigationCueTransparency`), dismiss durations, and 100% clean-room unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-324` (*Align turn-by-turn navigation hints UI with updated design guidelines and floating top-center overlay*, Sprint 2026-41.6, ATT-2941) and `REQ-MAP-031` (*TurnPromptBanner Turn-by-Turn Navigation Prompts & Direction HUD*, ATT-2874).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-41.6 (`ATT-2941`, commit `68b48574`).
3. *Root Reason for Existing Formulation*: ATT-2941 moved navigation cues to a top-level Box overlay to prevent in-flow layout displacement of sensor tiles. However, unconditionally anchoring at the top of the entire screen caused cues to cover the top row of sensor fields on tabs that contain an embedded map view.
4. *Preservation of Core Invariants*: Floating non-displacing overlay behavior, transparency tuning, dismiss timers, and full-suite test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active tracking tab with `showMap == true` and sensor fields above the map,
• *When* a turn prompt, return navigation HUD, or fork decision is active,
• *Then* the navigation overlay renders anchored directly at the top of the map container below the sensor fields,
• *And* all sensor grid tiles remain completely visible.
• *Given* an active tracking tab with `showMap == false`,
• *When* navigation hints are displayed,
• *Then* the overlay renders at the top of the screen (`Alignment.TopCenter` of the root Box).
• *Given* any tracking tab,
• *When* navigation prompts appear or dismiss,
• *Then* neither the sensor grid nor the map view experience layout displacement or resizing.

**Invariants**: Zero telemetry displacement, map recomposition barrier, and 100% test pass rate MUST NOT be broken.

### REQ-UI-336: Cockpit Sensor Field In-Ride Direct Editing via Long-Press Gesture [Verified]
- **Tests**: `TST-UI-296`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `SensorFieldView.kt`
- **Rationale**: The system SHALL trigger the sensor field configuration dialog (`EditSensorFieldDialog`) when an athlete performs a long-click gesture on any sensor field tile during active workout tracking (`ScreenMode.TRACKING`) (ATT-3101).
- **Description**:
  1. *Tracking Mode Long-Click Delegation (`SensorGridScreen.kt`) (`REQ-UI-336.1`)*: In `SensorGridScreen.kt`, the sensor field rendering loop for tracking and preview modes SHALL wire `onEdit` to `gridActions.onEditField(fieldState)`.
  2. *Tracking Mode Long-Click Delegation (`SensorGridScreen.kt`) (`REQ-UI-336.2`)*: In `SensorFieldView.kt`, performing a long-press gesture (`onLongClick`) when `screenMode == ScreenMode.TRACKING` SHALL trigger `onEdit()`, thereby invoking `gridActions.onEditField(fieldState)` and opening `EditSensorFieldDialog` for the targeted sensor field without interrupting workout tracking.
  3. *Single-Tap Safety Invariant (Zero Accidental Triggers) (`REQ-UI-336.3`)*: In `ScreenMode.TRACKING`, single-tap (`onClick`) SHALL remain an intentional no-op to strictly prevent accidental HUD dialog interruptions during vigorous activities (cycling, running).
  4. *Tile Reordering & Deletion Gating Invariant (`REQ-UI-336.4`)*: Drag-and-drop / Pick-and-Place reordering (`onStartMove = {}`) and tile deletion (`onDelete = {}`) SHALL remain strictly disabled in `ScreenMode.TRACKING` and `ScreenMode.PREVIEW`.
  5. *Configuration Mode Intactness (`REQ-UI-336.5`)*: In `ScreenMode.CONFIGURATION`, single-tap SHALL continue to trigger `onEdit()` (opening the configuration dialog).
  6. *Configuration Mode Intactness (`REQ-UI-336.6`)*: Long-press SHALL continue to trigger `onStartMove()` (initiating Pick-and-Place tile reordering per `REQ-UI-200`).
  7. *Preservation of System Invariants (`REQ-UI-336.7`)*: Zero telemetry displacement, isolated map recomposition barrier, and 100% clean-room unit test pass rate MUST be strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the athlete is on the active tracking screen (`ScreenMode.TRACKING`),
• *When* the athlete performs a long click on any sensor field tile,
• *Then* the sensor field configuration dialog is displayed, allowing selection of sensor type, font/view size, and filtering.
• *Given* the configuration dialog opened via long click in tracking mode,
• *When* the user changes a parameter (e.g. changes sensor type or view size) and confirms,
• *Then* the sensor field updates immediately in the live HUD and changes are saved.
• *Given* the live tracking screen,
• *When* the user single-taps a sensor field,
• *Then* no edit dialog is opened (single-tap remains dedicated to no-op behavior, avoiding accidental triggers).
• *Given* the tracking screen in `ScreenMode.CONFIGURATION`,
• *When* clicking or long-clicking sensor fields,
• *Then* single-tap opens edit dialog and long-click initiates field drag/move as originally designed.

**Invariants**: Zero accidental trigger invariant, zero telemetry displacement, and 100% test pass rate MUST NOT be broken.

### REQ-UI-337: Elimination of Lingering Grey Container Surfaces, Zero Tonal Elevation and Transparent Surface Harmonization on In-Ride Fork Decision Card [Verified]
- **Tests**: `TST-UI-297`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ForkDecisionCard.kt`, `ForkDecisionCardTest.kt`
- **Rationale**: The system SHALL eliminate lingering grey container surfaces, enforce strict zero tonal elevation across all container surfaces, and harmonize opacity and surface coloring in the in-ride fork decision HUD card (`ForkDecisionCard.kt`) (ATT-3104, amending `REQ-UI-330` and complementing `REQ-MAP-031`).
- **Description**:
  1. *Strict Zero Tonal Elevation Across All Containers (`ForkDecisionCard.kt`) (`REQ-UI-337.1`)*: The outer container SHALL NOT apply tonal elevation (`tonalElevation = 0.dp`), completely eliminating implicit Material 3 elevation tinting (`surfaceColorAtElevation`) that degrades pure white (`#FFFFFF`) in light mode and deep pitch black (`#000000`) in AMOLED mode.
  2. *Strict Zero Tonal Elevation Across All Containers (`ForkDecisionCard.kt`) (`REQ-UI-337.2`)*: The outer container SHALL be implemented via `Surface` with `shadowElevation = 6.dp` and explicit `tonalElevation = 0.dp`, cleanly decoupling shadow depth from surface elevation tinting.
  3. *Strict Zero Tonal Elevation Across All Containers (`ForkDecisionCard.kt`) (`REQ-UI-337.3`)*: The nested directional group container (`ForkDirectionGroup`) SHALL strictly enforce `tonalElevation = 0.dp`, eliminating the previously hardcoded `1.dp` elevation overlay tint.
  4. *Transparent & Harmonized Surface Coloring (`ForkDecisionCard.kt`) (`REQ-UI-337.4`)*: The nested directional group container (`ForkDirectionGroup`) SHALL match the outer card surface and transparency via `color = MaterialTheme.colorScheme.surface.copy(alpha = overlayAlpha)`, eliminating opaque rectangular patch artifacts inside translucent card margins.
  5. *Transparent & Harmonized Surface Coloring (`ForkDecisionCard.kt`) (`REQ-UI-337.5`)*: In Light Mode, the card container, nested direction groups, and route rows SHALL render on clean pure white surfaces (`LightSurface = #FFFFFF`).
  6. *Transparent & Harmonized Surface Coloring (`ForkDecisionCard.kt`) (`REQ-UI-337.6`)*: In Dark Mode, all containers and rows SHALL render on deep dark surfaces (`DarkSurface = #16161A`).
  7. *Transparent & Harmonized Surface Coloring (`ForkDecisionCard.kt`) (`REQ-UI-337.7`)*: In AMOLED Mode, all containers and rows SHALL render on deep pitch black surfaces (`AmoledSurface = #000000`).
  8. *Transparent & Harmonized Surface Coloring (`ForkDecisionCard.kt`) (`REQ-UI-337.8`)*: All nested rows (`ForkRouteRow`), direction columns, and route columns SHALL remain free of `surfaceVariant` or conflicting background fills.
  9. *Preservation of Structural Elements & Visual Dividers (`REQ-UI-337.9`)*: Subtle vertical and horizontal dividers separating directions and candidate routes SHALL use `MaterialTheme.colorScheme.outlineVariant` with subdued alpha (`0.4f` - `0.5f`), preserving crisp visual separation without adding grey container backgrounds.
  10. *Preservation of Structural Elements & Visual Dividers (`REQ-UI-337.10`)*: Outer container border (`BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f))`) and inner group border (`BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))`) SHALL be preserved.
  11. *Preservation of System Invariants (`REQ-UI-337.11`)*: Directional grouping (`decisionState.branches.groupBy { it.direction }`), route selection callback (`onRouteSelected`), dismiss callback (`onDismiss`), countdown distance, and 100% 9-language localization parity MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-330` (*In-Ride Fork Route Decision Card HUD Layout & Selection Interactions*, Sprint 2026-41.6, ATT-2962) and complements `REQ-MAP-031` (*TurnPromptBanner Turn-by-Turn Navigation Prompts & Direction HUD*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.6 (`ATT-2962`, commit `0f24b2c0`).
3. *Root Reason for Existing Formulation*: During ATT-2962 construction, `tonalElevation = 1.dp` was assigned to `ForkDirectionGroup`, and `CardDefaults.cardElevation(defaultElevation = 6.dp)` was retained on the outer card. In Compose Material 3, tonal elevation adds an elevation color tint (`surfaceTint`) overlay on top of the surface, creating visible grey/tinted container rectangles in both light mode and dark/AMOLED modes.
4. *Preservation of Core Invariants*: Directional grouping, route selection, and HUD glanceability are preserved while visual contrast and sunlight legibility are restored.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete navigating with candidate routes approaching a fork in Light Mode,
• *When* `ForkDecisionCard` is displayed,
• *Then* the outer container and nested direction groups render on pure white surfaces without grey elevation tinting.
• *Given* an athlete riding at night with Dark or AMOLED theme active,
• *When* `ForkDecisionCard` is displayed,
• *Then* all nested rows, direction groups, and container backgrounds render in pure black (`#000000`) without grey washed-out elevation overlays.
• *Given* an active `overlayAlpha` setting (e.g. 0.85f),
• *When* `ForkDecisionCard` renders over the map or telemetry grid,
• *Then* the inner direction groups and the outer card container share the identical alpha opacity, avoiding opaque patches.

**Invariants**: Zero tonal elevation tint invariant, zero surfaceVariant invariant, zero displacement invariant, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-339: Dynamic Cockpit Weight Allocation & Flexible Vertical Expansion for Elevation Profile when Map is Disabled [Verified]
- **Tests**: `TST-UI-299`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `ElevationProfile.kt`
- **Rationale**: The system SHALL dynamically allocate vertical layout weight and support flexible vertical canvas expansion for the elevation profile on the live tracking screen (`SensorGridScreen.kt`) when the embedded map is disabled (`showMap == false` and `showElevationProfile == true`) (ATT-3107, complementing `REQ-UI-197`, `REQ-UI-225`, and `REQ-UI-326`) (ATT-3100).
- **Description**:
  1. *Flexible Sensor Grid Weight Constraint (`SensorGridScreen.kt`) (`REQ-UI-339.1`)*: The scrollable sensor grid `Column` SHALL use non-filling flexible vertical height weighting (`fill = false`) so sparse sensor grids wrap naturally without vertical stretching.
  2. *Flexible Sensor Grid Weight Constraint (`SensorGridScreen.kt`) (`REQ-UI-339.2`)*: When sensor tiles consume minimal vertical space (1–2 rows), the column SHALL wrap its content height naturally without forced stretching.
  3. *Flexible Sensor Grid Weight Constraint (`SensorGridScreen.kt`) (`REQ-UI-339.3`)*: When sensor tiles consume extensive vertical space (4–6 rows), the column SHALL be constrained to available proportional height and scroll smoothly without crowding out bottom cockpit views.
  4. *Dynamic Elevation Profile Weight Allocation (`SensorGridScreen.kt`) (`REQ-UI-339.4`)*: When `showMap == false` and `showElevationProfile == true` with `state.pathPoints.size >= 2`, the elevation profile wrapping `Surface` SHALL receive flexible vertical height expansion, expanding to utilize the generous vertical space vacated by the map.
  5. *Dynamic Elevation Profile Weight Allocation (`SensorGridScreen.kt`) (`REQ-UI-339.5`)*: When `showMap == true`, the elevation profile SHALL remain unweighted with its standard top padding, allowing the map to retain primary flexible weight (`weight(1f)`).
  6. *Dynamic Elevation Profile Weight Allocation (`SensorGridScreen.kt`) (`REQ-UI-339.6`)*: When `state.pathPoints.size < 2`, the elevation profile SHALL NOT be rendered, preventing empty stretched canvas artifacts.
  7. *Decoupled Canvas Height Expansion (`ElevationProfile.kt`) (`REQ-UI-339.7`)*: `ElevationProfile` SHALL accept an explicit parameter `fillParentHeight: Boolean = false`.
  8. *Decoupled Canvas Height Expansion (`ElevationProfile.kt`) (`REQ-UI-339.8`)*: When `fillParentHeight == false` (default across all list previews, summaries, and map sheets), the canvas SHALL maintain its fixed `totalCanvasHeight` (`height(totalCanvasHeight)`).
  9. *Decoupled Canvas Height Expansion (`ElevationProfile.kt`) (`REQ-UI-339.9`)*: When `fillParentHeight == true`, the canvas SHALL declare `defaultMinSize(minHeight = totalCanvasHeight).fillMaxHeight()`, dynamically expanding to fill the full available height of the weighted container ($\ge 120\text{dp}$).
  10. *Preservation of System Invariants (`REQ-UI-339.10`)*: Ambient `NavigationHintsOverlay` positioning at `Alignment.TopCenter` when `showMap == false` (REQ-UI-335 / ATT-3100), map recomposition barrier isolation (REQ-UI-326), and 100% test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Complements `REQ-UI-197` (*Non-Overlapping Elevation Profile Vertical Layout*), `REQ-UI-225` (*Decoupled Telemetry Badge & Canvas Layout*), and `REQ-UI-326` (*TrackingMapContainer Recomposition Barrier*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.6 (`ATT-2944`). `TrackingMapContainer` was isolated with `weight(1f)`, but when `showMap == false`, no weight was assigned to `ElevationProfile`, causing the unconstrained sensor grid to push it into a 15–20dp clipped slit.
3. *Root Reason for Existing Formulation*: Historical tracking layout assumed the map was always visible when tracking. When map toggling was added, the elevation profile was not given flexible weight.
4. *Preservation of Core Invariants*: Sensor grid scrollability, unconstrained list preview height, and map + elevation profile coexistence are fully preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete tracking a workout with elevation profile enabled and map disabled,
• *When* `SensorGridScreen` is displayed in `ScreenMode.TRACKING`,
• *Then* the elevation profile expands to fill the remaining screen height ($\ge 120\text{dp}$) without vertical clipping.
• *Given* an athlete with 6 rows of sensor fields with map disabled and elevation profile enabled,
• *When* the screen renders,
• *Then* the sensor grid is vertically scrollable and does not squeeze the elevation profile off the screen.
• *Given* both map and elevation profile enabled,
• *When* the screen renders,
• *Then* the map takes the primary weighted space and the elevation profile renders below it at its standard adaptive height.

**Invariants**: Minimum vertical height $\ge 120\text{dp}$ invariant, list preview height preservation invariant, sensor grid scrollability invariant, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-340: LiveSegmentSheet Type-Safe Numeric Metric Evaluation on Segment Finish [Verified]
- **Tests**: `TST-UI-300`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LIveSegmentSheet.kt`
- **Rationale**: The system SHALL evaluate the live segment completion scrub distance using the canonical unformatted numeric meter metric (`summary.distance_raw`) instead of parsing the localized formatted string representation (`summary.distance`), preventing fatal `NumberFormatException` upon segment finish in `LiveSegmentSheet.kt` (ATT-3108, superseding the evaluation formula in `REQ-UI-331`).
- **Description**:
  1. *Type-Safe Scrub Distance Evaluation on Finish (`LIveSegmentSheet.kt`) (`REQ-UI-340.1`)*: When `liveSegment.liveData.segmentStatus` is `LiveSegmentStatus.FINISHED`, `LiveSegmentSheet` SHALL evaluate `externalScrubDistance` as `liveSegment.staticData.summary.distance_raw.coerceAtLeast(liveSegment.liveData.distanceOnSegment_raw)` without performing any string-to-numeric parsing (`toDouble()`).
  2. *Type-Safe Scrub Distance Evaluation on Finish (`LIveSegmentSheet.kt`) (`REQ-UI-340.2`)*: When `liveSegment.liveData.segmentStatus` is `LiveSegmentStatus.ON_SEGMENT` or `LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH`, it SHALL evaluate to `liveSegment.liveData.distanceOnSegment_raw`.
  3. *Type-Safe Scrub Distance Evaluation on Finish (`LIveSegmentSheet.kt`) (`REQ-UI-340.3`)*: When `liveSegment.liveData.segmentStatus` is `LiveSegmentStatus.APPROACHING` or `LiveSegmentStatus.FAR_FAR_AWAY`, it SHALL evaluate to `null`.
  4. *Contract & Layout Integrity (`REQ-UI-340.4`)*: Contract tests SHALL enforce `distance_raw` evaluation on `LiveSegmentStatus.FINISHED`.
  5. *Contract & Layout Integrity (`REQ-UI-340.5`)*: Unit tests SHALL verify that when `SegmentSummary` has formatted distance strings (such as `"766 m"` or `"1.2 km"`), transitioning to `FINISHED` completes cleanly without throwing `NumberFormatException` and correctly resolves `externalScrubDistance` to `distance_raw`.
  6. *Preservation of System Invariants (`REQ-UI-340.6`)*: Bottom sheet wrap-content height (`REQ-UI-270`), suppressed map and zoom controls (`REQ-UI-197`), unified surface background (`REQ-UI-196`), elevation scrubber pin alignment (`REQ-UI-331`), and 100% full-suite unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends and supersedes the completion evaluation formula of `REQ-UI-331` (*Live Segment Elevation Profile Dynamic Position Marker & Scrub Distance Synchronization*, Sprint 2026-40.16, ATT-2967).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-40.16 (`ATT-2967`, commit `54fb2b23`).
3. *Root Reason for Existing Formulation*: In ATT-2967, `externalScrubDistance` was mapped to `summary.distance.toDouble()` under the mistaken assumption that `summary.distance` was numeric. In reality, `summary.distance` is the localized, formatted string representation (e.g. `"766 m"` or `"1.2 km"`), while `summary.distance_raw` is the canonical unformatted numeric meter `Double`. Calling `toDouble()` caused an immediate fatal `NumberFormatException` upon segment finish.
4. *Preservation of Core Invariants*: Elevation profile position pinning at the finish line, wrap-content sheet layout, and 100% test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active live segment in `LiveSegmentSheet` with formatted `distance = "766 m"` and `distance_raw = 766.0`,
• *When* the segment status transitions to `LiveSegmentStatus.FINISHED`,
• *Then* `LiveSegmentSheet` calculates `externalScrubDistance` as `766.0` using `distance_raw` without throwing `NumberFormatException`.
• *Given* a finished live segment,
• *When* the elevation profile renders in `LiveSegmentSheet`,
• *Then* the elevation profile marker pin rests at the segment finish distance.

**Invariants**: Type safety, zero string-to-number parsing on formatted UI strings, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-341: Live Climb Cockpit Sheet Interactive Visual Design Optimization, Compose Previews & Ground Line Presentation [Verified]
- **Tests**: `TST-UI-301`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LiveClimbSheet.kt`
- **Rationale**: The system SHALL refine the visual styling, graphical elevation profile baseline grounding, and developer tooling for the live climb cockpit bottom sheet (`LiveClimbSheet.kt`) (ATT-3103, complementing `REQ-MAP-027` and `REQ-UI-300`).
- **Description**:
  1. *Multi-State Jetpack Compose `@Preview` Tooling (`LiveClimbSheet.kt`) (`REQ-UI-341.1`)*: `LiveClimbSheet.kt` SHALL expose parameter-driven, theme-wrapped `@Preview` composables enabling instant visual inspection across all primary live climb states: `LiveClimbSheet_OnClimb_Preview`: Renders an active climb with non-zero progress fraction, remaining distance/elevation, instantaneous grade, and real-time rider position marker in Light Mode.. `LiveClimbSheet_OnClimb_Dark_Preview`: Renders the active climb in Dark AMOLED Mode (`uiMode = Configuration.UI_MODE_NIGHT_YES`).. `LiveClimbSheet_Approaching_Preview`: Renders the approaching climb status badge with distance-to-start countdown.. `LiveClimbSheet_Finished_Preview`: Renders the summit reached status with 0m remaining.
  2. *Elevation Profile Graphical Refinements (`ClimbProfileCanvas`) (`REQ-UI-341.2`)*: `ClimbProfileCanvas` SHALL draw a subtle horizontal ground line along `y = height - bottomPadding` using `MaterialTheme.colorScheme.outlineVariant` with `0.4f` alpha, anchoring the gradient polygon.
  3. *Elevation Profile Graphical Refinements (`ClimbProfileCanvas`) (`REQ-UI-341.3`)*: The profile canvas SHALL maintain a vertical height of `68.dp`, optimizing slope grade visual resolution while preserving compact bottom sheet height.
  4. *Preservation of System Invariants (`REQ-UI-341.4`)*: All existing structural tokens (32dp Terrain icon, titleLarge bold climb name, labelLarge route counter, headlineMedium monospace grade, bodyLarge remaining elevation, unified surface background) and 100% 9-language localization parity MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Complements `REQ-MAP-027` (*Live ClimbPro Cockpit Bottom Sheet & Elevation Profile*) and `REQ-UI-300` (*Climb Detail Sheet Visual Contract*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.7 (`ATT-2947`). During the Sprint 2026-41.7 Joint Review, the human user requested an interactive visual design optimization session for the Live Climb cockpit sheet to fine-tune spacing, typography balance, and graphical presentation interactively.
3. *Root Reason for Existing Formulation*: `LiveClimbSheet.kt` was constructed without `@Preview` composables and without a visual baseline anchor line on the canvas.
4. *Preservation of Core Invariants*: Compact sheet height, surface color tokens, 32dp terrain icon, monospace grade text, and full-suite test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `LiveClimbSheet.kt` inspected in Android Studio / IDE Compose preview,
• *When* viewing available previews,
• *Then* `@Preview` composables are available for Light Mode On-Climb, Dark AMOLED On-Climb, Approaching, and Finished states.
• *Given* `ClimbProfileCanvas` rendering a live climb,
• *When* the profile curve is drawn,
• *Then* a subtle outlineVariant baseline ground line anchors the bottom of the profile curve at `height - bottomPadding`.
• *Given* the active tracking screen,
• *When* `LiveClimbSheet` is displayed,
• *Then* all structural typography tokens and localization strings are 100% preserved.

**Invariants**: Visual hierarchy, compact bottom sheet height, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-343: Live Segment and Climb Cockpit BottomSheet Default Fully Expanded Presentation [Verified]
- **Tests**: `TST-UI-303`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `SensorGridScreenClimbSuppressionTest.kt`
- **Rationale**: The system SHALL default the live climb and segment bottom sheet (`BottomSheetScaffold`) in `SensorGridScreen.kt` to the fully expanded state (`SheetValue.Expanded`) when becoming active, providing immediate visibility of the elevation profile graph, instantaneous gradient profile, and live pacing telemetry HUD without requiring manual touch interaction or swipe gestures while riding or running (ATT-3176, ATT-3319, amending `REQ-UI-327` and aligning with Design Guidelines §5.8).
- **Description**:
  1. *Initial Sheet Value Evaluation (`SensorGridScreen.kt`) (`REQ-UI-343.1`)*: `initialSheetValue` SHALL evaluate to: `if (shouldShowBottomSheet) SheetValue.Expanded else SheetValue.Hidden`.
  2. *Entity-Aware Reactive Transition to Expanded State (`SensorGridScreen.kt`) (`REQ-UI-343.2`)*: The system SHALL compute a composite active entity key (`activeEntityKey`) derived from the active segment (`stravaId`) or active climb (`id`, `routeIndex`, `name`).
  3. *Entity-Aware Reactive Transition to Expanded State (`SensorGridScreen.kt`) (`REQ-UI-343.3`)*: When `shouldShowBottomSheet` is `true`, the lifecycle-bound side effect block SHALL unconditionally call `scaffoldState.bottomSheetState.expand()`, smoothly animating the sheet to the fully expanded state upon entering tracking mode or whenever a new segment or climb becomes active, regardless of whether the sheet was previously in `SheetValue.Hidden` or `SheetValue.PartiallyExpanded`.
  4. *Entity-Aware Reactive Transition to Expanded State (`SensorGridScreen.kt`) (`REQ-UI-343.4`)*: When `!shouldShowBottomSheet`, the sheet SHALL call `scaffoldState.bottomSheetState.hide()`.
  5. *Preserved Manual Swipe & Collapse Ergonomics (`REQ-UI-343.5`)*: The sheet SHALL maintain `sheetSwipeEnabled = true` when `shouldShowBottomSheet == true`, preserving the athlete's ability to manually swipe the sheet down to peek height (`SheetValue.PartiallyExpanded`) or dismiss it to inspect underlying sensor tiles.
  6. *Preserved Manual Swipe & Collapse Ergonomics (`REQ-UI-343.6`)*: Manual swipe-down SHALL remain stable during an ongoing segment or climb because `activeEntityKey` is constant during the active lifecycle of the entity.
  7. *Preservation of System Invariants (`REQ-UI-343.7`)*: Active-tab gating (`isTabActive`), hidden state handling (`SheetValue.Hidden`), zero peek height and transparent container when hidden, and 100% full-suite unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-327` (*Tracking Tab Live Climb and Segment Cockpit BottomSheet Active-Tab Gating & State Synchronization*, Sprint 2026-41.7, ATT-2945).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2945` (Sprint 2026-41.7). In ATT-2945, `SheetValue.PartiallyExpanded` was selected conservatively to avoid covering sensor tiles during initial implementation.
3. *Root Reason for Existing Formulation*: Historical conservatism in ATT-2945 required manual swiping up. Field experience demonstrated that taking hands off handlebars to swipe open a climb or segment sheet while riding is inconvenient and hazardous.
4. *Preservation of Core Invariants*: Tab isolation, suppression on disabled tabs, and swipe-down flexibility remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking session on a tab with live segments or live climbs enabled,
• *When* the athlete enters or approaches an active live segment or route climb (`shouldShowBottomSheet` becomes `true`),
• *Then* `scaffoldState.bottomSheetState` animates to `SheetValue.Expanded`, immediately displaying the full elevation profile canvas and HUD metrics.
• *Given* the sheet in `SheetValue.Expanded`,
• *When* the athlete swipes down on the sheet drag handle,
• *Then* the sheet collapses to peek height (`SheetValue.PartiallyExpanded`), uncovering the sensor tiles.
• *Given* an active workout session with no segment or climb active (`shouldShowBottomSheet == false`),
• *Then* `scaffoldState.bottomSheetState` remains in `SheetValue.Hidden` with `0.dp` peek height.

**Invariants**: Active-tab gating, hidden state suppression, swipe ergonomics, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-344: Default Tracking Views Feature Configuration Matrix on Initial Install [Verified]
- **Tests**: `TST-UI-304`, `TST-UI-384`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingViewsDatabaseManager.java`
- **Rationale**: The system SHALL configure purposeful default feature toggles for the tracking tabs generated per `ActivityType` upon clean application installation or initial database creation (`TrackingViewsDbHelper.onCreate()`), preventing unsolicited visual clutter while exposing V5.0 Live Climbs on Map and Live MMP on `BIKE_POWER` `Power+` (ATT-3177, amended by ATT-9717, aligned with `REQ-UI-409` and Design Guidelines §5.9).
- **Description**: `SHOW_NAVIGATION_HINTS = 1`, `SHOW_LIVE_SEGMENTS = 1`, `SHOW_LIVE_CLIMBS = 1`, `SHOW_MAP = 0`, `SHOW_ELEVATION_PROFILE = 0`, `SHOW_LAP_BUTTON = 0`, `SHOW_MMP_CURVE = 0` (`SHOW_BIKE_BELL = 1`, `SHOW_RADAR_LIGHT = 1` for cycling). `Power`: `SHOW_NAVIGATION_HINTS = 1`, `SHOW_BIKE_BELL = 1`, `SHOW_RADAR_LIGHT = 1`, `SHOW_MMP_CURVE = 0`, all other overlays `0`. `Power+`: `SHOW_MMP_CURVE = 1`, `SHOW_NAVIGATION_HINTS = 1`, `SHOW_BIKE_BELL = 1`, `SHOW_RADAR_LIGHT = 1`, all other overlays `0`. `SHOW_NAVIGATION_HINTS = 1`, `SHOW_MAP = 1`, `SHOW_ELEVATION_PROFILE = 1`, `SHOW_LIVE_CLIMBS = 1`, `SHOW_LIVE_SEGMENTS = 0`, `SHOW_LAP_BUTTON = 0`, `SHOW_MMP_CURVE = 0`. `SHOW_LAP_BUTTON = 1`, `SHOW_NAVIGATION_HINTS = 0`, `SHOW_LIVE_SEGMENTS = 0`, `SHOW_LIVE_CLIMBS = 0`, `SHOW_MAP = 0`, `SHOW_ELEVATION_PROFILE = 0`, `SHOW_MMP_CURVE = 0`: `TrackingViewsDbHelper.addDefaultTab(...)` SHALL accept explicit booleans for `showLiveClimbs`, `showNavigationHints`, `showBikeBell`, `showRadarLight`, and `showMmpCurve`, preserving backward-compatible overloads. User customization sovereignty via `ConfigTrackingTabsActivity` remains 100% intact; `DB_VERSION = 22` unchanged; zero mutation of existing custom views on `onUpgrade()`; sensor filter defaults (`REQ-UI-198`) and view size seeding (`REQ-UI-253`) remain strictly intact.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-344` (`ATT-3177`, amended by `ATT-9717`) targeting `TrackingViewsDatabaseManager.java`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-3177` (sprint `2026-41.9`) introduced the initial toggle matrix; `ATT-3921`/`ATT-9717` extended `BIKE_POWER` to 5 tabs and enabled `SHOW_LIVE_CLIMBS = 1` on the compact 2-row Map tab.
3. *Root Reason for Existing Formulation*: Originally `SHOW_LIVE_CLIMBS` was off on Map when the 3-row header squeezed the canvas; V5.0 shrinks the Map header to 2 compact rows so Live Climbs surfaces naturally during route climbs.
4. *Preservation of Core Invariants*: Linking `SHOW_ELEVATION_PROFILE` to `showMap ? 1 : 0` (`REQ-UI-009`), sensor filter presets (`REQ-UI-198`), view size seeding (`REQ-UI-253`), non-destructive upgrades, and user customization sovereignty remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh app installation or clean database creation (`onCreate`),
• *When* default tracking views are generated for all 4 `ActivityType` profiles,
• *Then* Standard (`layoutNr = 1`) enables `SHOW_NAVIGATION_HINTS`, `SHOW_LIVE_SEGMENTS`, `SHOW_LIVE_CLIMBS`; Map enables `SHOW_MAP`, `SHOW_ELEVATION_PROFILE`, `SHOW_LIVE_CLIMBS`, `SHOW_NAVIGATION_HINTS` (with `SHOW_LIVE_SEGMENTS = 0`, `SHOW_LAP_BUTTON = 0`); Laps enables `SHOW_LAP_BUTTON` only (plus cycling bell/radar); and `BIKE_POWER` additionally seeds `Power` (`layoutNr = 2`) and `Power+` (`layoutNr = 3`, `SHOW_MMP_CURVE = 1`).

**Invariants**: Custom layout editing, existing user databases, `DB_VERSION = 22`, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-345: Workout Recovery Dialog Layout Visibility, Start Interception Guard & Sticky Tracking State Synchronization [Verified]
- **Tests**: `TST-UI-305`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StartOrResumeDialog.kt`, `ControlTrackingViewModel.kt`, `TrackingTabsScreen.kt`, `WorkoutSummariesDatabaseManager.java`, `TrackerService.java`, `TrainingApplication.java`, `BANALServiceRepository.kt`
- **Rationale**: The system SHALL guarantee full layout visibility of `StartOrResumeDialog` by configuring explicit window bounds, guard `onStartTracking()` in `ControlTrackingViewModel` to intercept unfinalized workouts before starting a new session, ensure robust SQLite matching and updates for `finished IS NULL` and `finished = 0` in `WorkoutSummariesDatabaseManager`, and synchronize tracking state on sticky service resurrection (ATT-3165, amending `REQ-UI-329`, `REQ-STB-003`, and `REQ-STB-012`).
- **Description**:
  1. *Dialog Window Bounds & Visibility (`StartOrResumeDialog.kt`) (`REQ-UI-345.1`)*: `StartOrResumeDialog` SHALL override `onStart()` to explicitly configure its window layout dimensions: `dialog?.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)`. This guarantees that Compose content expands across full dialog width without collapsing or measuring as zero width.
  2. *Start Tracking Interception & Unfinished Session Guard (`REQ-UI-345.2`)*: `ControlNavigation` SHALL declare `data object ShowRecoveryDialog : ControlNavigation()`.
  3. *Start Tracking Interception & Unfinished Session Guard (`REQ-UI-345.3`)*: When `onStartTracking()` is invoked: If `WorkoutSummariesDatabaseManager.hasUnfinishedWorkout() == true` AND `TrainingApplication.isTracking() == false`, the ViewModel SHALL NOT dispatch `REQUEST_START_TRACKING`.
  4. *Start Tracking Interception & Unfinished Session Guard (`REQ-UI-345.4`)*: The ViewModel SHALL emit `ControlNavigation.ShowRecoveryDialog`.
  5. *Start Tracking Interception & Unfinished Session Guard (`REQ-UI-345.5`)*: Otherwise, it SHALL dispatch `REQUEST_START_TRACKING` via broadcast as normal.
  6. *Start Tracking Interception & Unfinished Session Guard (`REQ-UI-345.6`)*: When `TrackingTabsScreen` observes `ControlNavigation.ShowRecoveryDialog`, it SHALL invoke `(activity as? StartOrResumeInterface)?.showStartOrResumeDialog()` or instantiate `StartOrResumeDialog().show(...)` if not already visible.
  7. *Database Query & Finalization Predicate Robustness (`REQ-UI-345.7`)*: In `WorkoutSummariesDatabaseManager.hasUnfinishedWorkout()`, the SQLite query SHALL filter rows matching `(finished IS NULL OR finished = 0)` and return `true` if any unfinalized workout exists.
  8. *Database Query & Finalization Predicate Robustness (`REQ-UI-345.8`)*: In `WorkoutSummariesDatabaseManager.discardOrFinishUnfinishedWorkout()`, the update SHALL match rows with `(finished IS NULL OR finished = 0)`.
  9. *Database Query & Finalization Predicate Robustness (`REQ-UI-345.9`)*: In `TrackerService.createNewWorkout()`, database column value mappings SHALL explicitly insert `values.put(WorkoutSummaries.FINISHED, 0)`.
  10. *Sticky Service Tracking State UI Synchronization (`REQ-UI-345.10`)*: In `TrainingApplication.setTracking()`, the method SHALL invoke `notifyTrackingStateChanged()`, dispatching the `TRACKING_STATE_CHANGED` broadcast intent and updating notification summary.
  11. *Sticky Service Tracking State UI Synchronization (`REQ-UI-345.11`)*: In `BANALServiceRepository.init`, `_trackingMode` LiveData SHALL be initialized with `TrainingApplication.getTrackingMode()` rather than hardcoded `TrackingMode.READY`.
  12. *Sticky Service Tracking State UI Synchronization (`REQ-UI-345.12`)*: When `TrackerService` resumes via `RESUME_SERVICE_RECREATION`, `ControlTrackingScreen` SHALL display the active tracking controls (e.g. Pause button).
  13. *Sticky Service Tracking State UI Synchronization (`REQ-UI-345.13`)*: `StartOrResumeDialog` SHALL NOT be shown.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-329` (*Material 3 Jetpack Compose Workout Recovery Dialog Architecture*), `REQ-STB-003` (*Interrupted Workout Resumption & Unfinished Workout Recovery*), and `REQ-STB-012` (*Forensic Process Kill Diagnosis*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.9 (`ATT-3165`). Follows migration in `ATT-2948` (commit `fe4e24f1`), where `ComposeView` was hosted in floating `DialogFragment` without explicit window layout dimensions in `onStart()`, resulting in invisible dialog bounds on certain devices.
3. *Root Reason for Existing Formulation*: Historical `StartOrResumeDialog` relied on Android `AlertDialog.Builder`. Compose migration converted it to `DialogFragment` with `ComposeView`, omitting window parameters. In addition, `ControlTrackingViewModel` was previously decoupled from SQLite checks and unconditionally started new sessions, masking unfinalized workouts.
4. *Preservation of Core Invariants*: `StartOrResumeInterface` callbacks (`chooseStart()`, `chooseResume()`), clean-stop finalization (`FINISHED = 1`), battery optimization settings shortcuts, and full clean-room unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `StartOrResumeDialog` attached,
• *When* `onStart()` executes,
• *Then* window layout parameters are set to `MATCH_PARENT` width and `WRAP_CONTENT` height.
• *Given* an unfinalized workout exists and the app is not tracking,
• *When* the athlete taps Start Tracking in `ControlTrackingScreen`,
• *Then* tracking start is intercepted and `ShowRecoveryDialog` is emitted.
• *Given* an unfinalized workout with `finished IS NULL` or `finished = 0`,
• *When* `hasUnfinishedWorkout()` or `discardOrFinishUnfinishedWorkout()` executes,
• *Then* the record is matched and updated.
• *Given* `TrackerService` resumes via `RESUME_SERVICE_RECREATION`,
• *When* the UI displays Control Tracking,
• *Then* `trackingMode` evaluates to `TrackingMode.TRACKING`, showing the Pause button without displaying the recovery dialog.

**Invariants**: Dialog callbacks, clean finalization, battery intent shortcuts, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-346: Canonical Adaptive Height & Weight Decoupling for Sole Elevation Profile on Tracking Screen [Verified]
- **Tests**: `TST-UI-306`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`
- **Rationale**: The system SHALL render the elevation profile on tracking screens (`SensorGridScreen.kt`) at its canonical adaptive height ($70\text{dp} \dots 200\text{dp}$) determined by `calculateElevationProfileHeight(range)` regardless of whether the embedded map is enabled or disabled, eliminating vertically stretched or oversized profile rendering when the map is hidden (ATT-3173, amending `REQ-UI-339` and aligning with Design Guidelines §2.3).
- **Description**:
  1. *Elevation Profile Surface Constraints (`SensorGridScreen.kt`) (`REQ-UI-346.1`)*: The wrapping `Surface` for `ElevationProfile` SHALL NOT apply flexible vertical height weighting.
  2. *Elevation Profile Surface Constraints (`SensorGridScreen.kt`) (`REQ-UI-346.2`)*: The wrapping `Surface` SHALL span full width with `8.dp` top spacing and zero vertical weight or forced parent height filling.
  3. *Canonical Elevation Profile Invocation (`SensorGridScreen.kt`) (`REQ-UI-346.3`)*: `ElevationProfile` SHALL be invoked with `pathPoints`, `currentDistance`, spanning full horizontal width, leaving `fillParentHeight` to its default value (`false`). This guarantees that `totalCanvasHeight` evaluates to `cachedData.adaptiveHeight` ($70\text{dp} \dots 200\text{dp}$) computed via `calculateElevationProfileHeight(range)`.
  4. *Sensor Grid Flexible Weight & Containment (`REQ-UI-346.4`)*: The scrollable sensor grid `Column` SHALL retain non-filling flexible vertical height weighting (`fill = false`). When few sensor fields exist (1–2 rows), the sensor grid wraps its content naturally without stretching. When many sensor fields exist (4–6 rows), the sensor grid scrolls smoothly within the remaining space above the elevation profile and never pushes the elevation profile off-screen. When `showMap == true`, the map retains primary flexible space (`weight(1f)`), with `ElevationProfile` rendering below it. When `state.pathPoints.size < 2`, the elevation profile remains suppressed.
  5. *Preservation of System Invariants (`REQ-UI-346.5`)*: Ambient `NavigationHintsOverlay` positioning, map recomposition barrier isolation, and 100% full-suite unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-339` (*Dynamic Cockpit Weight Allocation & Flexible Vertical Expansion for Elevation Profile when Map is Disabled*, Sprint 2026-41.8, ATT-3107).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.8 (`ATT-3107`, commit `8d6ef4e1`).
3. *Root Reason for Existing Formulation*: In `ATT-3107`, `weight(1f)` and `fillParentHeight = true` were applied to prevent the elevation profile from being compressed by unconstrained sensor tiles. However, this over-corrected and forced the profile to consume half the screen on modern high-resolution displays.
4. *Preservation of Core Invariants*: Sensor grid scrollability via `weight(1f, fill = false)`, canonical adaptive height via `calculateElevationProfileHeight(range)`, and 100% clean-room test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking tab with `showElevationProfile = true` and `showMap = false`,
• *When* `SensorGridScreen` renders in `ScreenMode.TRACKING`,
• *Then* `ElevationProfile` renders at its canonical adaptive height ($70\text{dp} \dots 200\text{dp}$) and does NOT stretch to 50%+ of screen height.
• *Given* 1–2 sensor rows with map disabled and elevation profile enabled,
• *When* the screen renders,
• *Then* sensor tiles wrap content height naturally without forced spacing, and the elevation profile is anchored neatly below.
• *Given* 6 sensor rows with map disabled and elevation profile enabled,
• *When* the screen renders,
• *Then* the sensor grid is vertically scrollable within the remaining space and does not crowd out the elevation profile.
• *Given* both map and elevation profile enabled,
• *When* the screen renders,
• *Then* the map retains `weight(1f)` and the elevation profile renders below it at its standard adaptive height.

**Invariants**: Sensor grid scrollability, canonical adaptive height, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-348: Restoration of Unified Top-of-Tab Navigation Hints Overlay Anchoring Across Tracking Tabs [Verified]
- **Tests**: `TST-UI-308`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `SensorGridScreenRouteIntegrationTest.kt`
- **Rationale**: The system SHALL restore unified top-of-tab anchoring for active navigation prompt overlays (`TurnPromptBanner`, `ReturnNavigationHud`, `ForkDecisionCard`) across all tracking tabs, superseding and reverting the map-relative placement of `REQ-UI-335` (ATT-3170, amending `REQ-UI-324` and `REQ-MAP-031`).
- **Description**:
  1. *Unified Root Overlay Anchoring (`SensorGridScreen.kt`) (`REQ-UI-348.1`)*: In `SensorGridScreen.kt`, the navigation hints overlay SHALL be anchored at `Alignment.TopCenter` within the root tracking `Box` container, floating over the top of the tab content.
  2. *Unified Root Overlay Anchoring (`SensorGridScreen.kt`) (`REQ-UI-348.2`)*: The positioning SHALL be invariant to the presence or absence of the embedded map view (`state.mapState.showMap`).
  3. *Decoupling from Map Container (`REQ-UI-348.3`)*: The system SHALL remove the duplicated `NavigationHintsOverlay` call inside the `TrackingMapContainer` `Box`.
  4. *Decoupling from Map Container (`REQ-UI-348.4`)*: The map container SHALL NOT host or anchor navigation hint overlays.
  5. *Unified Navigation Hints Overlay Architecture (`REQ-UI-348.5`)*: The encapsulation of `TurnPromptBanner`, `ReturnNavigationHud`, and `ForkDecisionCard` inside `NavigationHintsOverlay` SHALL be strictly preserved.
  6. *Unified Navigation Hints Overlay Architecture (`REQ-UI-348.6`)*: Navigation cues SHALL render only when `state.showNavigationHints == true`.
  7. *Zero-Telemetry-Displacement Invariant (`REQ-UI-348.7`)*: Navigation cues SHALL float as non-displacing ambient overlays without shifting or resizing in-flow sensor grid tiles, elevation profile surfaces, or map canvases.
  8. *Preservation of System Invariants (`REQ-UI-348.8`)*: Isolated recomposition barrier (`@Immutable TrackingMapState`), cue transparency tokens (`tuningConfig.navigationCueTransparency`), dismiss durations, and 100% clean-room test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Reverts and supersedes `REQ-UI-335` (*Dynamic Map-Aware Navigation Hints Overlay Anchoring over Embedded Map View*, Sprint 2026-41.8, ATT-3100) and restores the top-of-tab overlay model established in `REQ-UI-324` (*Align turn-by-turn navigation hints UI with updated design guidelines and floating top-center overlay*, Sprint 2026-41.6, ATT-2941) and `REQ-MAP-031` (*TurnPromptBanner Turn-by-Turn Navigation Prompts & Direction HUD*, ATT-2874).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-41.8 (`ATT-3100`, commit `6fa2b961`).
3. *Root Reason for Existing Formulation*: ATT-3100 moved navigation cues to anchor inside the map container below the sensor grid to prevent obscuring the topmost sensor tiles.
4. *Reason for Invalidation / Revision*: On-device field evaluation during the Sprint 2026-41.8 Joint Review demonstrated that having turn prompts split the middle of the screen above the map canvas compromised at-a-glance readability, caused cognitive inconsistency between tracking tabs, and obstructed the upcoming route on the map. The athlete explicitly mandated restoring top-of-tab anchoring.
5. *Preservation of Core Invariants*: Floating non-displacing overlay behavior, transparency tuning, dismiss timers, and full-suite test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active tracking tab with `showMap == true` and `showNavigationHints == true`,
• *When* a navigation cue (turn prompt, return HUD, or fork decision) is active,
• *Then* the navigation overlay renders anchored at `Alignment.TopCenter` of the root tracking container,
• *And* the map container does NOT host a nested navigation overlay.
• *Given* an active tracking tab with `showMap == false` and `showNavigationHints == true`,
• *When* navigation hints are displayed,
• *Then* the overlay renders at `Alignment.TopCenter` of the root tracking container.
• *Given* any tracking tab,
• *When* navigation prompts appear or dismiss,
• *Then* neither the sensor grid nor the map view experience layout displacement or resizing.

**Invariants**: Zero telemetry displacement, map recomposition barrier, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-349: Active Sensor Deletion Disconnection Lifecycle and Defensive Telemetry Boundary Filtering Architecture [Verified]
- **Tests**: `TST-UI-309`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DeviceDataRepository.kt`, `ControlTrackingViewModel.kt`, `EditDeviceDialog.kt`, `DeviceManager.java`
- **Rationale**: The system SHALL eliminate orphaned ghost sensor tiles and non-responsive screen-dimmed dialog states when deleting active or paired sensors (ATT-3169, refining `REQ-UI-278`, `REQ-UI-301`, and ASPICE Governance Rule 35).
- **Description**:
  1. *Service Disconnection Lifecycle on Device Deletion (`DeviceDataRepository.kt`) (`REQ-UI-349.1`)*: Upon invocation of `deleteDevice(deviceId)`, `DeviceDataRepository` SHALL dispatch `sendPairingChangedBroadcast(deviceId, paired = false)` prior to or in conjunction with database deletion.
  2. *Service Disconnection Lifecycle on Device Deletion (`DeviceDataRepository.kt`) (`REQ-UI-349.2`)*: `BANALService` / `DeviceManager.java` receiving `PAIRING_CHANGED` with `paired = false` SHALL invoke `removeAndStopRemoteDevice(deviceId)`, shutting down hardware and GATT connections (`myRemoteDevice.shutDown()`) and removing the device ID from internal active device sets (`mMyRemoteDevices`, `mSearchQueue`).
  3. *Defensive Telemetry Boundary Filtering (`ControlTrackingViewModel.kt`) (`REQ-UI-349.3`)*: In `ControlTrackingViewModel`, the `remoteDevices` state flow combining `banalServiceRepository.activeRemoteDevicesIds` with `allDevicesFromDb` SHALL apply defensive filtering (`mapNotNull`).
  4. *Defensive Telemetry Boundary Filtering (`ControlTrackingViewModel.kt`) (`REQ-UI-349.4`)*: Any device ID present in `activeRemoteDevicesIds` that cannot be resolved in `allDevicesFromDb` SHALL be dropped immediately without generating fallback or dummy entities.
  5. *Defensive Telemetry Boundary Filtering (`ControlTrackingViewModel.kt`) (`REQ-UI-349.5`)*: The system SHALL NEVER emit `RemoteDeviceUIData` with `DeviceType.DUMMY` or placeholder label `"New Sensor"` into `remoteDevices`.
  6. *Defensive Dialog Auto-Dismiss (`EditDeviceDialog.kt`) (`REQ-UI-349.6`)*: In `EditDeviceDialog.kt`, if `viewModel.deviceSnapshot` is `null` (device missing from SQLite or unresolvable), the dialog SHALL immediately invoke `onDismiss()`.
  7. *Defensive Dialog Auto-Dismiss (`EditDeviceDialog.kt`) (`REQ-UI-349.7`)*: The system SHALL NEVER leave an attached `DialogFragment` with `FLAG_DIM_BEHIND` active without renderable content.
  8. *Null-Safe Teardown in Device Manager (`DeviceManager.java`) (`REQ-UI-349.8`)*: `DeviceManager.removeAndStopRemoteDevice(long deviceId)` SHALL defensively verify `myRemoteDevice != null` before executing `shutDown()`, preventing null pointer exceptions if the device was previously removed.
  9. *Preservation of System Invariants (`REQ-UI-349.9`)*: Sensor header layout isolation and symmetrical centering (`REQ-UI-301`, `REQ-UI-313`) MUST remain intact.
  10. *Preservation of System Invariants (`REQ-UI-349.10`)*: Telemetry streaming for active, valid sensors MUST remain unaffected. Zero regressions across clean-room test suite (`./gradlew testDebugUnitTest`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Refines `REQ-UI-278` (*Pairing Triggers Relocation to Sensor Management*), `REQ-UI-301` (*Sensor Header Layout Isolation*), and ASPICE Governance Rule 35.
2. *Historical Origin & Commit Trace*: Sprint `2026-41.9`, Ticket `ATT-3169`, Epic `ATT-355` (*Good and consistent UI*). Resolves ghost "New Sensor" tile and blank modal trap.
3. *Root Reason for Existing Formulation*: Commit `c69b24c5` originally used "New Sensor" fallback for un-paired hardware scanning. When reused for active telemetry (`activeRemoteDevicesIds`), deleting a sensor from SQLite caused active remote IDs to resolve to the dummy fallback, launching a blank edit dialog that dimmed the screen.
4. *Preservation of Core Invariants*: Legitimate sensor pairing, telemetry updates, edit dialogs for valid devices, and 100% test pass rate strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active sensor connected and transmitting telemetry displayed in `ControlTrackingScreen`,
• *When* the athlete deletes the sensor from the device management list (*"Meine Sensoren"*),
• *Then* `BANALService` SHALL immediately disconnect and shut down the sensor, and the sensor tile SHALL cleanly disappear from `ControlTrackingScreen` without lingering as a ghost tile.
• *Given* an active remote device ID emitted by `BANALService` that does not exist in SQLite,
• *When* `ControlTrackingViewModel` computes `remoteDevices`,
• *Then* the orphaned ID SHALL be silently dropped via `mapNotNull`, and zero `"New Sensor"` or `DeviceType.DUMMY` tiles SHALL be emitted.
• *Given* an attempt to launch `EditDeviceDialog` with a non-existent device ID,
• *When* the dialog attaches,
• *Then* `EditDeviceDialog` SHALL automatically dismiss without darkening or trapping the screen.

**Invariants**: Normal sensor telemetry, valid edit dialogs, sensor header centering, and 100% test pass rate MUST NOT be broken.

### REQ-UI-352: LiveClimbSheet Design System Harmonization, Shared ElevationProfile Integration, Adaptive Height Scaling & Degenerate Geometry Safeguards [Verified]
- **Tests**: `TST-UI-312`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LiveClimbSheet.kt`, `ElevationProfile.kt`, `MetricBadge.kt`, `ClimbColorUtils.kt`
- **Rationale**: The system SHALL harmonize `LiveClimbSheet.kt` with the canonical design system, reuse `ElevationProfile.kt` for gradient-shaded climb profiles with adaptive height scaling based on climb elevation gain, and enforce defensive boundary safeguards against degenerate geometries (ATT-3264, ATT-3316, amending `REQ-UI-328` and `REQ-UI-341`, and complementing `REQ-UI-015`).
- **Description**:
  1. *Shared ElevationProfile Integration & Bespoke Canvas Elimination (`REQ-UI-352.1`)*: In `ElevationProfile.kt`, the system SHALL add support for optional slope gradient color shading via `climbGradientShading: Boolean = false` and `segmentColorProvider: ((Double) -> Color)? = null`.
  2. *Shared ElevationProfile Integration & Bespoke Canvas Elimination (`REQ-UI-352.2`)*: In `ElevationProfile.kt`, the system SHALL maintain optional parameter `fixedHeight: Dp? = null`. When provided, `fixedHeight` overrides `totalCanvasHeight` to enforce a compact profile height. When `null`, `totalCanvasHeight` evaluates to `cachedData.adaptiveHeight` ($70\text{dp} \dots 200\text{dp}$) via canonical `calculateElevationProfileHeight(range)`.
  3. *Shared ElevationProfile Integration & Bespoke Canvas Elimination (`REQ-UI-352.3`)*: The system SHALL extract `getClimbGradeColor(gradePercent: Double): Color` as a shared public top-level function in `com.atrainingtracker.trainingtracker.ui.climbs`, mapping standard grade bands: $<3\%$ Green, $3-6\%$ Light Green, $6-9\%$ Amber, $9-12\%$ Orange, $12-20\%$ Red, $>20\%$ Dark.
  4. *Shared ElevationProfile Integration & Bespoke Canvas Elimination (`REQ-UI-352.4`)*: In `LiveClimbSheet.kt`, bespoke `ClimbProfileCanvas` SHALL be completely excised and replaced with a full-width shared `ElevationProfile` composable, allowing profile height to scale adaptively from $70\text{dp}$ to $200\text{dp}$ based on climb elevation gain via `calculateElevationProfileHeight(range)` without hardcoded fixed height constraints (ATT-3316, Rule 36).
  5. *Badge & Chip Design System Harmonization (`MetricBadge.kt`) (`REQ-UI-352.5`)*: In `MetricBadge.kt`, `MetricBadge` SHALL accept optional parameter `shape: Shape = RoundedCornerShape(4.dp)`, preserving 100% backward compatibility.
  6. *Badge & Chip Design System Harmonization (`MetricBadge.kt`) (`REQ-UI-352.6`)*: In `LiveClimbSheet.kt`, `ClimbCategoryChip` and `ClimbStatusBadge` SHALL delegate directly to `MetricBadge` with custom corner shapes ($6\text{dp}$ and $12\text{dp}$).
  7. *Header & Telemetry HUD Layout Symmetry (`REQ-UI-352.7`)*: The header row, subtitle row, 0.5dp divider, and 2-column telemetry HUD in `LiveClimbSheet.kt` SHALL maintain strict layout symmetry and typography tokens matching `SegmentHeader.kt` and `SegmentLiveDetails.kt`.
  8. *Defensive Degenerate Geometry & Numerical Overflow Safeguards (`REQ-UI-352.8`)*: In `ElevationProfile.kt`, if `pathPoints.size < 2`, the composable SHALL safely return without rendering and without throwing exceptions.
  9. *Defensive Degenerate Geometry & Numerical Overflow Safeguards (`REQ-UI-352.9`)*: In `ElevationProfile.kt` and `calculateElevationBounds`, vertical range calculation SHALL enforce `val range = (max - min).coerceAtLeast(1.0)` to eliminate division-by-zero or `NaN` coordinate projections on flat climbs or zero altitude delta.
  10. *Defensive Degenerate Geometry & Numerical Overflow Safeguards (`REQ-UI-352.10`)*: In `ElevationProfile.kt`, horizontal distance span SHALL enforce `val totalDist = (pathPoints.last().distance - pathPoints.first().distance).coerceAtLeast(1.0)` to prevent division-by-zero in X coordinate scaling.
  11. *Preservation of System Invariants & Localization (`REQ-UI-352.11`)*: Instantaneous grade, remaining distance, remaining elevation gain, and rider marker tracking logic MUST NOT be altered.
  12. *Preservation of System Invariants & Localization (`REQ-UI-352.12`)*: 100% 9-language localization parity (EN, DE, ES, FR, IT, JA, NL, PL, PT) MUST be strictly preserved. Zero regression across existing callers of `ElevationProfile.kt`, `SegmentHeader.kt`, `SegmentLiveDetails.kt`, or `MetricBadge.kt`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-328` (*Live Climb Cockpit Sheet Visual Design Alignment with Live Segment System*, ATT-2947) and `REQ-UI-341` (*Live Climb Cockpit Sheet Interactive Visual Design Optimization, Compose Previews & Ground Line Presentation*, ATT-3103), targeting `LiveClimbSheet.kt`, `ElevationProfile.kt`, and `MetricBadge.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-40.14 (`ATT-1281`) introduced `ClimbProfileCanvas`. Sprint 2026-41.7 (`ATT-2947`, commit `ea5dfc85`) aligned typography with `SegmentHeader`. Sprint 2026-41.8 (`ATT-3103`, commit `479c3b80`) added Compose previews and ground line. Sprint 2026-41.10 (`ATT-3264`, commit `04ad935c`) refactored to reuse `ElevationProfile` with `fixedHeight = 68.dp`. Sprint 2026-42.1 (`ATT-3316`) removes hardcoded fixed height to scale adaptively ($70\text{dp} \dots 200\text{dp}$) based on climb elevation gain per Rule 36.
3. *Root Reason for Existing Formulation*: `ClimbProfileCanvas` originally hardcoded 68dp for compact sheet display. However, constraining all climbs to 68 dp squashes gradient and altitude perception on tall climbs (500–1200 m gain), making them look identical to minor 20 m rollers. The athlete mandated adaptive height scaling based on climb elevation gain.
4. *Preservation of Core Invariants*: Live tracking calculations, rider marker positioning, ground line baseline, multi-state Compose `@Preview` tooling, canonical adaptive height ($70\text{dp} \dots 200\text{dp}$), and 100% test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active live climb displayed in `LiveClimbSheet`,
• *When* the climb profile renders,
• *Then* `ElevationProfile` is invoked with `climbGradientShading = true` and no fixed height override, rendering the elevation polygon with grade-banded colors and a rider position marker at `currentDistance` with canvas height scaling adaptively from $70\text{dp}$ to $200\text{dp}$ based on climb elevation gain.
• *Given* `ClimbCategoryChip` and `ClimbStatusBadge` in `LiveClimbSheet`,
• *When* rendered in the sheet header,
• *Then* both components delegate directly to `MetricBadge` with custom corner shapes ($6\text{dp}$ and $12\text{dp}$) rather than raw `Surface` duplicates.
• *Given* an empty `pathPoints` list, single-point climb, or flat climb (`altSpan == 0.0`),
• *When* `ElevationProfile` or `LiveClimbSheet` is composed,
• *Then* no exception is thrown, altitude range is coerced to $\ge 1.0$, and the UI handles the degenerate state gracefully without division-by-zero or `NaN`.
• *Given* the automated test suite,
• *When* `LiveClimbSheetLayoutTest`, `LiveClimbAdaptiveHeightTest`, and full clean-room unit regression tests execute,
• *Then* 100% of tests pass with zero regressions across `ElevationProfile` callers.

**Invariants**: Telemetry calculations, rider marker positioning, multi-state Compose `@Preview` tooling, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-355: Active Route Full Elevation Profile with Map-Matched Position Marker, Categorized Climbs & Per-Tab Rolling Window Scoping During Tracking [Verified]
- **Tests**: `TST-UI-315`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SensorGridScreen.kt`, `TrackingViewModel.kt`, `TrackingElevationProfileResolver.kt`, `ElevationProfile.kt`
- **Rationale**: The system SHALL dynamically switch the live tracking elevation profile data source to the active navigated route when a route is actively followed, displaying route elevation, categorized climbs, and a map-matched position progress marker, and SHALL support individual per-tab visible window scoping and rolling lookahead configuration (ATT-3199, ATT-3317, extending `REQ-UI-346` and aligning with Design Guidelines §2.3) (ATT-9816).
- **Description**:
  1. *Contextual Elevation Profile Switching (`SensorGridScreen.kt`) (`REQ-UI-355.1`)*: The system SHALL identify whether an active navigated route exists: `val activeRoute = state.mapRoutes.firstOrNull { it.isActiveNavigation }`.
  2. *Contextual Elevation Profile Switching (`SensorGridScreen.kt`) (`REQ-UI-355.2`)*: The system SHALL evaluate whether the active route contains valid elevation data: `val hasRouteElevation = activeRoute != null && activeRoute.path.size >= 2 && activeRoute.path.any { it.altitude != 0.0 }`.
  3. *Contextual Elevation Profile Switching (`SensorGridScreen.kt`) (`REQ-UI-355.3`)*: When `hasRouteElevation == true`: (a) Profile path points SHALL be resolved via `TrackingElevationProfileResolver`.
  4. *Contextual Elevation Profile Switching (`SensorGridScreen.kt`) (`REQ-UI-355.4`)*: (b) Profile climbs SHALL be resolved via `TrackingElevationProfileResolver`.
  5. *Contextual Elevation Profile Switching (`SensorGridScreen.kt`) (`REQ-UI-355.5`)*: When `hasRouteElevation == false`: (a) Profile path points SHALL fall back to monotonically sanitized `state.pathPoints` via `ElevationProfilePathSanitizer.sanitizeMonotonicPathPoints` (`ATT-9816`, guaranteeing strictly one clean elevation curve & single fill across pause/resume, restart, or mixed distance sources).
  6. *Contextual Elevation Profile Switching (`SensorGridScreen.kt`) (`REQ-UI-355.6`)*: (b) Profile climbs SHALL fall back to `emptyList()`.
  7. *Contextual Elevation Profile Switching (`SensorGridScreen.kt`) (`REQ-UI-355.7`)*: When portrait floating action buttons (`RadarLightButton`, `BikeBellButton`, or `LapButton`, `72.dp` height + `8.dp` bottom margin) are visible in tracking/preview mode, `SensorGridScreen` SHALL reserve `FLOATING_ACTION_BUTTON_BOTTOM_CLEARANCE = 88.dp` below `TrackingElevationProfileSection` so X-axis tick labels never clip behind floating buttons (`ATT-9816`).
  8. *Contextual Elevation Profile Switching (`SensorGridScreen.kt`) (`REQ-UI-355.8`)*: The elevation profile SHALL be rendered if and only if `state.showElevationProfile && profilePoints.size >= 2`.
  9. *Map-Matched Progress Marker Projection (`SensorGridScreen.kt`) (`REQ-UI-355.9`)*: When following an active route with elevation data (`hasRouteElevation == true`): (a) The system SHALL collect the athlete's current location from observable UI state.
  10. *Map-Matched Progress Marker Projection (`SensorGridScreen.kt`) (`REQ-UI-355.10`)*: (b) When `currentLocation != null`, the marker distance SHALL be computed via orthogonal segment projection: $d = \text{PolylineProgressTracker.projectLocation}(\text{activeRoute.path}, \text{currentLocation})\text{.alongTrackDistance}$.
  11. *Map-Matched Progress Marker Projection (`SensorGridScreen.kt`) (`REQ-UI-355.11`)*: (c) When `currentLocation == null`, the marker distance SHALL default to $0.0\text{m}$.
  12. *Map-Matched Progress Marker Projection (`SensorGridScreen.kt`) (`REQ-UI-355.12`)*: When tracking without an active route (`hasRouteElevation == false`), the marker distance SHALL default to `state.pathPoints.lastOrNull()?.distance`.
  13. *Categorized Route Climbs Overlay (`REQ-UI-355.13`)*: The system SHALL pass `climbs = profileClimbs` to `ElevationProfile`, rendering detected climbs along the baseline with their standardized category colors (CAT 4, CAT 3, CAT 2, CAT 1, HC) per `REQ-UI-299` and `REQ-UI-307`.
  14. *Preservation of System Invariants (`REQ-UI-355.14`)*: Canonical adaptive height ($70\text{dp} \dots 200\text{dp}$) from `calculateElevationProfileHeight(range)` and non-weighted wrapping `Surface` per `REQ-UI-346` MUST remain strictly preserved.
  15. *Preservation of System Invariants (`REQ-UI-355.15`)*: Sensor grid flexible vertical scrolling (`fill = false` vertical weighting) MUST remain strictly preserved.
  16. *Preservation of System Invariants (`REQ-UI-355.16`)*: Free workout tracking without an active route MUST function identically to prior implementation. Zoom controls remain suppressed during live tracking (`showZoomControls = false`). 100% clean-room test pass rate across all test tasks.
  17. *Per-Tab Elevation Profile Scope & Rolling Lookahead Window (`ATT-3317`) (`REQ-UI-355.17`)*: The system SHALL support individual per-tab configuration of elevation profile scope: `FULL_ROUTE` (0, default macro view) vs `ROLLING_WINDOW` (1, focused micro view).
  18. *Per-Tab Elevation Profile Scope & Rolling Lookahead Window (`ATT-3317`) (`REQ-UI-355.18`)*: When `ROLLING_WINDOW` is active, the visible window SHALL be computed from the configured lookahead distance $D_{\text{forward}} \in \{500\text{m}, 1000\text{m}, 2000\text{m}, 5000\text{m}, 10000\text{m}\}$ (default 2,000 m).
  19. *Per-Tab Elevation Profile Scope & Rolling Lookahead Window (`ATT-3317`) (`REQ-UI-355.19`)*: The athlete position marker SHALL be centered at 15% from the left edge of the visible window ($D_{\text{behind}} = \frac{3}{17} D_{\text{forward}}$), with window start and end clamped within $[0.0, D_{\text{route}}]$.
  20. *Per-Tab Elevation Profile Scope & Rolling Lookahead Window (`ATT-3317`) (`REQ-UI-355.20`)*: Path points within $[W_{\text{start}}, W_{\text{end}}]$ SHALL be dynamically sliced and interpolated at window boundaries.
  21. *Per-Tab Elevation Profile Scope & Rolling Lookahead Window (`ATT-3317`) (`REQ-UI-355.21`)*: Categorized climbs intersecting the window SHALL be retained with their relative coordinates.
  22. *Per-Tab Elevation Profile Scope & Rolling Lookahead Window (`ATT-3317`) (`REQ-UI-355.22`)*: Settings SHALL persist per tab in `VIEWS_TABLE` (DB version 13).
  23. *Per-Tab Elevation Profile Scope & Rolling Lookahead Window (`ATT-3317`) (`REQ-UI-355.23`)*: In `ScreenMode.CONFIGURATION`, when `showElevationProfile == true`, the UI SHALL provide a scope selector (Full Route / Rolling Window) and lookahead distance chips (500m, 1km, 2km, 5km, 10km).
  24. *Per-Tab Elevation Profile Scope & Rolling Lookahead Window (`ATT-3317`) (`REQ-UI-355.24`)*: Localization parity SHALL be maintained across all 9 supported languages (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends and extends `REQ-UI-355` (*Active Route Full Elevation Profile with Map-Matched Position Marker and Categorized Climbs During Tracking*, `ATT-3199`), targeting `TrackingElevationProfileResolver.kt`, `SensorGridScreen.kt`, `ElevationProfile.kt`, `TrackingViewsDatabaseManager.java`, `TrackingViewsRepository.kt`, `TrackingViewModel.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-41.10 (`ATT-3199`, commit `e0197e08`).
3. *Root Reason for Existing Formulation*: `ATT-3199` provided full route elevation profile rendering to give athletes forward visibility instead of only showing historical recorded points. However, on long courses (50–150 km), rendering the entire route uniformly squashes micro-terrain and immediate hill gradients. The athlete requested per-tab configurable scoping to view the full route on one tab (e.g. Map) and a detailed rolling lookahead window on another tab (e.g. Cockpit).
4. *Preservation of Core Invariants*: Full Route behavior remains completely intact and default; free tracking fallback remains intact; categorized climb overlays and map-matched orthogonal position projection remain intact; non-weighted wrapping `Surface` and adaptive height calculations remain intact; 100% clean-room test pass rate strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking tab with `showElevationProfile = true` and no active route,
• *When* viewing the tracking screen with recorded track points,
• *Then* the elevation profile displays the recorded workout track so far with the marker at the leading right edge.
• *Given* an active workout tracking tab with `showElevationProfile = true` and an active navigated route with elevation data in `FULL_ROUTE` scope mode,
• *When* viewing the tracking screen,
• *Then* the elevation profile displays the complete route from 0 km to finish.
• *Given* an active route being navigated with elevation data in `FULL_ROUTE` mode,
• *When* the athlete progresses along the course,
• *Then* the position marker advances smoothly from left to right at the athlete's map-matched route distance.
• *Given* an active route being navigated with a tracking tab configured with scope = `ROLLING_WINDOW` and lookahead = 2,000m,
• *When* the athlete is at route kilometer 10.0,
• *Then* the elevation profile renders a sliced path covering from approximately km 9.647 to km 12.0, with the athlete marker positioned at 15% from the left edge.
• *Given* an athlete tracking within the first 100m of a navigated route in `ROLLING_WINDOW` mode,
• *When* viewing the elevation profile,
• *Then* the window start is clamped to 0.0m and the athlete marker advances smoothly towards 15%.
• *Given* an athlete approaching within lookahead distance of the route finish line in `ROLLING_WINDOW` mode,
• *When* viewing the elevation profile,
• *Then* the window end is clamped to the route finish distance and the athlete marker advances smoothly across the finish line.
• *Given* an active navigated route containing categorized climbs,
• *When* viewing the route elevation profile during tracking,
• *Then* the climbs are highlighted with their respective category colors (CAT 4/3/2/1/HC) along the baseline.
• *Given* an active route without elevation data (all altitudes are 0.0 or path has fewer than 2 points),
• *When* viewing the tracking screen,
• *Then* the app gracefully falls back to displaying the recorded workout's elevation profile without crashing or flatlining.

**Invariants**: Canonical adaptive height, non-weighted wrapping Surface, Full Route default, and 100% clean-room test pass rate MUST NOT be broken.

---

## 2. Interactive Maps, Route/Climb Detail Sheets & Spatial Layering
*MapDetailLayout sheets, climb/segment/route map overlays, polyline layering, and elevation profiles.*

### REQ-UI-285: Harmonized 9-Section Architecture and Default Visibility Matrix for Workout Summaries and Details [Verified]
- **Tests**: `TST-UI-245`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSectionType.kt`, `MyPreferenceManager.kt`, `WorkoutMasksAndCardsSection.kt`, `WorkoutSummary.kt`, `TrackOnMapScreen.kt`
- **Rationale**: The system SHALL integrate `EXPORT_STATUS` into `WorkoutSectionType`, define an ergonomically optimized default sequence (`DEFAULT_ORDER`), and unify clean-installation default visibility matrices across workout list cards and detail views (ATT-2384).
- **Description**:
  1. *9-Section Domain Model & DEFAULT_ORDER (`WorkoutSectionType.kt`) (`REQ-UI-285.1`)*: `WorkoutSectionType` SHALL define enum constant `EXPORT_STATUS(R.string.export_status)`.
  2. *9-Section Domain Model & DEFAULT_ORDER (`WorkoutSectionType.kt`) (`REQ-UI-285.2`)*: `WorkoutSectionType.DEFAULT_ORDER` SHALL be defined in exact sequence: `[DESCRIPTION, EXTREMA, MAP, ELEVATION, CHARTS, ZONES, LAPS, EXPORT_STATUS, STRAVA]` (9 sections).
  3. *9-Section Domain Model & DEFAULT_ORDER (`WorkoutSectionType.kt`) (`REQ-UI-285.3`)*: `fromSerializedString(serialized: String?)` SHALL parse all 9 section types and automatically append any missing enum values to guarantee self-healing backwards compatibility for existing installations.
  4. *Harmonized Default Visibility Matrix (`MyPreferenceManager.kt`) (`REQ-UI-285.4`)*: `WorkoutCardSectionPreferences` (Journal List Cards) defaults SHALL be: `showDescription = true`, `showExtrema = true`, `showMapPreview = true`, `showElevationProfile = false`, `showTelemetryCharts = false`, `showZoneAnalysis = true`, `showLaps = false`, `showExportStatus = true`, `showStrava = true`, `lapDisplayMode = LapDisplayMode.VISUALIZER_ONLY`.
  5. *Harmonized Default Visibility Matrix (`MyPreferenceManager.kt`) (`REQ-UI-285.5`)*: `WorkoutDetailPreferences` (Workout Details Screen) defaults SHALL be `true` across all 9 sections (`showDescription`, `showExtrema`, `showMap`, `showElevationProfile`, `showTelemetryCharts`, `showZoneAnalysis`, `showLaps`, `showExportStatus`, `showStrava`).
  6. *Harmonized Default Visibility Matrix (`MyPreferenceManager.kt`) (`REQ-UI-285.6`)*: `dataStore` keys `WORKOUT_CARD_SHOW_EXPORT_STATUS` and `WORKOUT_DETAIL_SHOW_EXPORT_STATUS` SHALL be persisted and default to `true`.
  7. *Settings Matrix Feature Row (`WorkoutMasksAndCardsSection.kt`) (`REQ-UI-285.7`)*: `WorkoutMasksAndCardsSection.kt` SHALL render a `MatrixFeatureRow` for `WorkoutSectionType.EXPORT_STATUS` with 48dp touch targets, localized title `R.string.export_status`, alternating row background, and independent List/Detail checkbox toggles.
  8. *Modular Section Execution in Presentation Layer (`REQ-UI-285.8`)*: In `WorkoutSummary.kt`, `ExportStatus` SHALL be executed within `workoutSectionsOrder.forEach` when `type == WorkoutSectionType.EXPORT_STATUS && preferences.showExportStatus`.
  9. *Modular Section Execution in Presentation Layer (`REQ-UI-285.9`)*: The fixed hardcoded call to `ExportStatus(...)` after the loop SHALL be removed.
  10. *Modular Section Execution in Presentation Layer (`REQ-UI-285.10`)*: In `TrackOnMapScreen.kt`, `ExportStatus` SHALL be rendered when `type == WorkoutSectionType.EXPORT_STATUS && activeDetailPrefs.showExportStatus` in post-map analytics content before `STRAVA`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Refines and amends `REQ-UI-255` (*Customizable Workout Journal Card & Detail View Section Visibility and Reordering*).
2. *Historical Origin & Commit Trace*: Sprint 2026-40.13 (`ATT-2176`), refined in `ATT-2383` (Sprint 2026-41.1).
3. *Root Reason for Existing Formulation*: `REQ-UI-255` introduced the initial 8-section reordering engine. Export status was previously treated as an auxiliary footer outside the reorderable list, and card defaults enabled laps while disabling zones.
4. *Preservation of Core Invariants*: 0 dp empty state handling for notes/description and inactive export statuses, self-healing deserialization, reorder controls in tuning dialog, and 100% full-suite test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a clean installation or call to `WorkoutSectionType.DEFAULT_ORDER`,
• *When* inspecting the sequence,
• *Then* it SHALL contain exactly 9 sections in order: `DESCRIPTION`, `EXTREMA`, `MAP`, `ELEVATION`, `CHARTS`, `ZONES`, `LAPS`, `EXPORT_STATUS`, `STRAVA`.
• *Given* a legacy serialized string without `EXPORT_STATUS`,
• *When* parsed via `WorkoutSectionType.fromSerializedString`,
• *Then* `EXPORT_STATUS` and all missing sections SHALL be appended at the end without errors.
• *Given* initial `WorkoutCardSectionPreferences`,
• *When* checking default values,
• *Then* `showElevationProfile`, `showTelemetryCharts`, and `showLaps` SHALL be `false`, while `showDescription`, `showExtrema`, `showMapPreview`, `showZoneAnalysis`, `showExportStatus`, and `showStrava` SHALL be `true`.
• *Given* initial `WorkoutDetailPreferences`,
• *When* checking default values,
• *Then* all 9 section toggles SHALL be `true`.
• *Given* a custom order where `EXPORT_STATUS` is moved before `MAP`,
• *When* rendering `WorkoutSummary`,
• *Then* `ExportStatus` SHALL render before the map preview, and NOT as a fixed footer.
• *Given* `TrackOnMapScreen`,
• *When* `activeDetailPrefs.showExportStatus` is `true`,
• *Then* `ExportStatus` SHALL render dynamically in `analyticsContent` according to `sectionsOrder`.
• *Given* `WorkoutMasksAndCardsSection`,
• *When* rendered,
• *Then* 9 feature rows SHALL appear with functioning List and Detail checkbox toggles and reorder buttons.

**Invariants**: Self-healing deserialization, drag/reorder controls in tuning dialog, 0dp empty state handling, and 100% test pass rate MUST NOT be broken.

### REQ-UI-289: Context-Aware Route Selection: Start Proximity & In-Ride Corridor Auto-Detection [Verified]
- **Tests**: `TST-UI-249`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Review
- **Implementation**: `RouteSelectorViewModel.kt`, `RouteAutoDetector.kt`, `RouteSelectorSheet.kt`
- **Rationale**: The system SHALL dynamically switch candidate route evaluation logic in `RouteSelectorViewModel` based on tracking state: when `isTrackingActive == false`, candidate routes SHALL be ranked by start point proximity (`RouteProximityRanker`); when `isTrackingActive == true`, candidates SHALL be evaluated by in-ride path corridor matching (`RouteAutoDetector.evaluateMatchingRoutes`), displaying context-aware empty state subtitles in `RouteSelectionButton` and mounting `MidRideHeimwegCard` in `RouteSelectorSheet`.
- **Description**:
  1. *Context-Aware Route Selection: Start Proximity & In-Ride Corridor Auto-Detection (`REQ-UI-289.1`)*: The system SHALL dynamically switch candidate route evaluation logic in `RouteSelectorViewModel` based on tracking state.
  2. *Context-Aware Route Selection: Start Proximity & In-Ride Corridor Auto-Detection (`REQ-UI-289.2`)*: When `isTrackingActive == false`, candidate routes SHALL be ranked by start point proximity (`RouteProximityRanker`).
  3. *Context-Aware Route Selection: Start Proximity & In-Ride Corridor Auto-Detection (`REQ-UI-289.3`)*: When `isTrackingActive == true`, candidates SHALL be evaluated by in-ride path corridor matching (`RouteAutoDetector.evaluateMatchingRoutes`), displaying context-aware empty state subtitles in `RouteSelectionButton` and mounting `MidRideHeimwegCard` in `RouteSelectorSheet`.

### REQ-UI-296: Modernized Contextual ANT+ System Service Guidance & Cold-Start Dialog Elimination [Verified]
- **Tests**: `TST-UI-256`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MainActivityWithNavigation.kt`, `DevicesTabbedScreen.kt`, `PairingProtocolBottomSheet.kt`, `AntServicesStatusSheet.kt`, `strings.xml`
- **Rationale**: The system SHALL eliminate automatic ANT+ service checks and dialog popups on application cold start, moving all ANT+ hardware readiness guidance and service installation triggers into contextual Material 3 Compose cards and bottom sheets (`AntServicesStatusSheet.kt`, `AntServicesStatusCard.kt`) (ATT-2513).
- **Description**:
  1. *Elimination of Startup Check (`MainActivityWithNavigation.kt`) (`REQ-UI-296.1`)*: `MainActivityWithNavigation.onCreate()` SHALL NOT invoke `checkANTInstallation()` or present any installation dialogs on app startup.
  2. *Elimination of Startup Check (`MainActivityWithNavigation.kt`) (`REQ-UI-296.2`)*: The app SHALL launch directly into the athlete's primary workflow (GPS tracking, route selection, Bluetooth LE sensors) without modal interruption.
  3. *Contextual Guidance in Sensor Management (`DevicesTabbedScreen.kt`) (`REQ-UI-296.3`)*: When the athlete views the ANT+ sensors tab (`protocol == Protocol.ANT_PLUS`), the screen SHALL check ANT+ service readiness via `BANALService.areAllANTServicesInstalled(context)`.
  4. *Contextual Guidance in Sensor Management (`DevicesTabbedScreen.kt`) (`REQ-UI-296.4`)*: If one or more services are missing, the screen SHALL render an inline non-blocking `AntServicesStatusCard` explaining the hardware requirement (external USB-OTG adapter + ANT+ USB stick) and offering a one-tap trigger to open the detailed diagnostic sheet.
  5. *Contextual Guidance in Sensor Management (`DevicesTabbedScreen.kt`) (`REQ-UI-296.5`)*: Tapping the "ANT+ Installation prüfen" item in the top overflow menu SHALL open `AntServicesStatusSheet`.
  6. *Contextual Pairing Integration (`PairingProtocolBottomSheet.kt`) (`REQ-UI-296.6`)*: When an athlete taps the ANT+ protocol option in `PairingProtocolBottomSheet`, if `!BANALService.areAllANTServicesInstalled(context)`, the system SHALL present `AntServicesStatusSheet` to clarify hardware and driver dependencies before initiating scanning.
  7. *Modernized Service Status & Google Play Installation Flow (`AntServicesStatusSheet.kt`) (`REQ-UI-296.7`)*: `AntServicesStatusSheet` SHALL be built as a Material 3 `AppModalBottomSheet` displaying: a. Clear educational guidance noting that modern smartphones require an external USB-OTG adapter and ANT+ USB stick for ANT+ communication. b. Service readiness list showing real-time installation status: ANT+ Plugins Service (`com.dsi.ant.plugins.antplus`), ANT Radio Service (`com.dsi.ant.service.socket`), and ANT USB Service (`com.dsi.ant.usbservice`, conditionally visible if `BANALService.hasUsbHostFeature(context)`). c. Individual action buttons per missing service that launch Google Play Store (`market://details?id=...` with fallback to `https://play.google.com/store/apps/details?id=...`). d. Reassuring note explaining that standard Bluetooth LE sensors require zero additional hardware or services. e. Dismiss / Done button.
  8. *100% 9-Language Localization Parity (`REQ-UI-296.8`)*: All newly introduced strings (`ant_status_sheet_title`, `ant_status_card_desc`, `ant_status_usb_dongle_note`, `ant_status_ble_alternative_note`, `ant_service_installed`, `ant_service_not_installed`, `ant_service_install_button`) SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  9. *Preserved Invariants (`REQ-UI-296.9`)*: Existing ANT+ dongle pairing and data decoding in `BANALService` MUST remain 100% operational.
  10. *Preserved Invariants (`REQ-UI-296.10`)*: Google Play store intent launches MUST strictly require direct athlete interaction.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Replaces legacy `InstallANTShitDialog.java` (commit `05.01.17`) and refines `REQ-UI-278` (*Pairing Triggers Relocation*).
2. *Historical Origin & Commit Trace*: Sprint 2017 legacy code authored for phones with built-in ANT+ chips.
3. *Root Reason for Existing Formulation*: Onboarding in 2017 expected built-in ANT+ radios. On modern phones without ANT+ radios, popping up driver install prompts on first app launch confuses athletes who just want GPS or BLE.
4. *Preservation of Core Invariants*: Full ANT+ sensor communication via USB dongles, diagnostic checks, and Google Play installation flows remain 100% intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete installing the app cleanly on a device without ANT+ services,
• *When* the app launches for the first time,
• *Then* `MainActivityWithNavigation` SHALL NOT show any ANT+ dialog or modal prompt.
• *Given* an athlete navigating to Sensors > ANT+ tab on a device without ANT+ services,
• *When* the tab renders,
• *Then* `AntServicesStatusCard` SHALL be visible, explaining the USB-OTG requirement.
• *Given* an athlete tapping "ANT+ Installation prüfen" or tapping the action on `AntServicesStatusCard`,
• *When* tapped,
• *Then* `AntServicesStatusSheet` SHALL open, displaying individual service status and installation buttons.
• *Given* an athlete in `PairingProtocolBottomSheet` tapping ANT+ when services are missing,
• *When* tapped,
• *Then* `AntServicesStatusSheet` SHALL open, preventing silent scan failure.
• *Given* all 9 supported application locales,
• *When* running translation parity tests,
• *Then* all new ANT status strings SHALL exist and be non-empty across all 9 `strings.xml` files.

**Invariants**: BANALService ANT+ pipelines, Google Play policy compliance, zero startup popups, and 100% test pass rate MUST NOT be broken.

### REQ-UI-297: Distance-Weighted Elevation Profile Gaussian Smoothing & Continuous Slope Grade Evaluation [Verified]
- **Tests**: `TST-UI-257`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ElevationSmoothingMath.kt`, `ElevationProfile.kt`, `TuningPreferencesDataStore.kt`, `AftermathAnalysisSection.kt`
- **Rationale**: The system SHALL smooth elevation profile coordinate streams and evaluate terrain slope gradient using a physically-grounded, distance-weighted Gaussian kernel filter with exact boundary renormalization, eliminating discrete sensor quantization staircase artifacts (ATT-2512, ATT-2746).
- **Description**:
  1. *Distance-Weighted Gaussian Kernel Engine (`ElevationSmoothingMath.kt`) (`REQ-UI-297.1`)*: The system SHALL encapsulate elevation profile smoothing in a dedicated pure mathematical engine `ElevationSmoothingMath`.
  2. *Distance-Weighted Gaussian Kernel Engine (`ElevationSmoothingMath.kt`) (`REQ-UI-297.2`)*: For each point $i$ with monotonic cumulative distance $d_i$ and raw altitude $a_i$, neighboring points $j$ within a spatial cutoff radius $3\sigma = 63.0\text{ m}$ ($\sigma = 21.0\text{ m}$ default) SHALL be weighted by spatial distance: $w_{ij} = \exp\left(-\frac{(d_j - d_i)^2}{2\sigma^2}\right)$.
  3. *Distance-Weighted Gaussian Kernel Engine (`ElevationSmoothingMath.kt`) (`REQ-UI-297.3`)*: Parameter `cutoff` in `smoothAltitudes` SHALL default dynamically to `3.0 * sigma`.
  4. *Distance-Weighted Gaussian Kernel Engine (`ElevationSmoothingMath.kt`) (`REQ-UI-297.4`)*: The smoothed altitude $\hat{a}_i$ SHALL be strictly normalized by the sum of actual neighboring weights: $\hat{a}_i = \frac{\sum_{j} w_{ij} a_j}{\sum_{j} w_{ij}}$.
  5. *Distance-Weighted Gaussian Kernel Engine (`ElevationSmoothingMath.kt`) (`REQ-UI-297.5`)*: Boundary conditions at track start ($d \approx 0$) and track end ($d \approx D_{total}$) SHALL apply dynamic renormalization over the truncated spatial window without zero-padding or artificial boundary sagging/peaking.
  6. *Linear-Time Bounded Complexity ($O(N)$) (`REQ-UI-297.6`)*: Smoothing over monotonically ordered distance points SHALL utilize a sliding two-pointer window maintaining $[d_i - 3\sigma, d_i + 3\sigma]$, achieving strictly linear $O(N)$ computational complexity and sub-2ms latency on dense tracks ($N > 10,000$).
  7. *Linear-Time Bounded Complexity ($O(N)$) (`REQ-UI-297.7`)*: Array operations SHALL execute via primitive `DoubleArray` with zero object allocations in the inner convolution loop.
  8. *Continuous Slope Grade Evaluation (`ElevationProfile.kt`) (`REQ-UI-297.8`)*: Local terrain gradient between adjacent points SHALL evaluate from smoothed altitudes: $\text{grade}_i = \frac{\hat{a}_{i+1} - \hat{a}_i}{d_{i+1} - d_i} \times 100$.
  9. *Continuous Slope Grade Evaluation (`ElevationProfile.kt`) (`REQ-UI-297.9`)*: Continuous grade evaluation SHALL eliminate alternating 0% flat plateaus and 15%+ artificial step jumps on quantized sensor streams (e.g. 0.2m–0.4m steps), rendering natural, smooth grade zone coloration (`Zone1`..`Zone5`).
  10. *Configurable Spatial Bandwidth in Tuning Preferences (`REQ-UI-297.10`)*: The system SHALL declare `elevationSmoothingSigmaMeters` in `TuningPreferencesDataStore` with default `21.0f` and safety bounds $[10.0\text{f}, 50.0\text{f}]$.
  11. *Configurable Spatial Bandwidth in Tuning Preferences (`REQ-UI-297.11`)*: `AftermathAnalysisSection` inside `AdvancedTuningDialog` SHALL render an adjustable slider (`TuningSliderItem`) allowing the athlete to customize $\sigma$ between 10m and 50m in 1m step increments.
  12. *Configurable Spatial Bandwidth in Tuning Preferences (`REQ-UI-297.12`)*: Tapping "Reset to Factory Defaults" SHALL restore `elevationSmoothingSigmaMeters` to `21.0f`.
  13. *Configurable Spatial Bandwidth in Tuning Preferences (`REQ-UI-297.13`)*: All new string resources (`tuning_elevation_smoothing_sigma_title`, `tuning_elevation_smoothing_sigma_desc`) SHALL maintain 100% parity across all 9 supported locales.
  14. *Dynamic Profile Reactivity (`ElevationProfile.kt`) (`REQ-UI-297.14`)*: `ElevationProfile` SHALL accept an optional parameter `smoothingSigma: Double? = null`. When null, it reactively observes `tuningConfig.elevationSmoothingSigmaMeters.toDouble()` and dynamically re-evaluates smoothed profile geometry whenever the preference changes.
  15. *Preservation of Invariants (`REQ-UI-297.15`)*: True topographic summits, passes, and valleys SHALL be preserved without over-smoothing.
  16. *Preservation of Invariants (`REQ-UI-297.16`)*: Workout summary ascent/descent calculations, database persistence (`Segments.db`, `WorkoutSummaries.db`), Strava sync, and telemetry graphs MUST NOT be modified.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-297` (*Distance-Weighted Elevation Profile Gaussian Smoothing & Continuous Slope Grade Evaluation*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2512`, commit `7630148d`, sprint `2026-41.3`, refined in `ATT-2746`, sprint `2026-41.4`, Epic `ATT-2582` (*[Epic] Segments: Live Tracking, Exploration & Route Integration*).
3. *Root Reason for Existing Formulation*: Commit `7630148d` established $\sigma = 35.0\,\text{m}$ ($3\sigma = 105.0\,\text{m}$) to eliminate 0.2m–0.4m sensor quantization plateaus and derivative zebra artifacts. While mathematically robust, $\sigma = 35.0\,\text{m}$ acts slightly too aggressively on punchy climbs and short terrain features, damping authentic terrain inflections.
4. *Preservation of Core Invariants*: Reducing default bandwidth to $\sigma = 21.0\,\text{m}$ ($3\sigma = 63.0\,\text{m}$) continues to span multiple GPS/barometer points (1 Hz, 2–8 m spacing on climbs), reliably preventing quantization staircasing while sharpening short-pitch gradient response. Exposing $\sigma$ as an adjustable parameter (10.0m–50.0m) empowers the athlete to tune the filter to their terrain preference. System invariants, zero-allocation inner loops, and continuous grade evaluation are 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an elevation stream with discrete vertical quantization (0.2m–0.4m steps),
• *When* `ElevationProfile` renders with default settings ($\sigma = 21.0\,\text{m}$),
• *Then* the elevation curve SHALL be smooth and continuous, sharpening short-pitch gradient response compared to $\sigma = 35.0\,\text{m}$ without staircasing.
• *Given* the athlete in `AdvancedTuningDialog` under Aftermath & Analysis,
• *When* adjusting the elevation smoothing slider,
• *Then* `elevationSmoothingSigmaMeters` SHALL update in preferences within $[10.0\text{m}, 50.0\text{m}]$, and `ElevationProfile` SHALL dynamically re-render using the updated $\sigma$.
• *Given* points at track boundaries ($d=0$ and $d=D_{total}$),
• *When* smoothing is applied,
• *Then* boundary altitudes SHALL renormalize cleanly without sagging or peaking.
• *Given* all 9 supported application locales,
• *When* running localization parity tests,
• *Then* all new tuning string resources SHALL exist and be non-empty.

**Invariants**: SQLite schemas, raw stream data, total ascent metrics, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-2789: Cards & Graphs UI Deduplication — Parameterized Marginal Histograms, X-Axis Ticks & PathPreviewMap Cluster Thumbnails [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-UI-2789`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TelemetryChartCanvasHelpers.kt`, `ElevationProfile.kt`, `TelemetryMetricGraph.kt`, `PathPreviewMap.kt`, `WorkoutClusterComponents.kt`
- **Rationale**: Consolidates 5 duplicated marginal histogram loops, 4 duplicated time/distance X-axis tick loops, and ~190 LoC of duplicated Lite-Mode `GoogleMap` boilerplate in `WorkoutClusterComponents.kt` into parameterized shared helpers without visual or behavioral regressions (`ATT-6041`, refining `REQ-UI-220`, `REQ-UI-251`, `REQ-UI-431`, `REQ-UI-443`, `REQ-UI-446`, `REQ-UI-493.3`, `REQ-UI-505.3`, `REQ-MAP-068`).
- **Description**:
  1. *Parameterized Marginal Histogram Helper (`REQ-UI-2789.1`)*: `TelemetryChartCanvasHelpers.kt` SHALL unify all 5 marginal histogram loops (`ElevationProfile.kt`, `TelemetryMetricGraph.kt`) across `LinearHistogramBin`/`TelemetryHistogramBin`, enforcing `Rule 70` domain filtering/clamping (`rectHeight <= 0f -> continue` before any optional `minBarHeightPx`), `Rule 69` unconditional `alpha = 0.15f` background tracks, `durationSec > 0L && barWidthPx > 0f` foreground gating, and parameterized `cornerRadiusPx`, `foregroundAlpha`, and `onBinDrawn`.
  2. *Parameterized X-Axis Tick Helper (`REQ-UI-2789.2`)*: `TelemetryChartCanvasHelpers.kt` SHALL unify all 4 time/distance X-axis tick loops via `(step, formatLabel, shouldRenderLabel, onTickInBounds, onLabelRendered)`, preserving `ElevationProfile`'s bottom-tick-on-label-render (`24.dp` spacing, locale formatter) and `TelemetryMetricGraph`'s full-height vertical gridlines (`12.dp` spacing, `formatMilestoneLabel`).
  3. *`PathPreviewMap` Extension & Cluster Thumbnail Delegation (`REQ-UI-2789.3`)*: `PathPreviewMap.kt` SHALL add styled `additionalPaths` (`alpha = 0.2f` heatmap, `4f`/`6f` width, `RoundCap`/`JointType.ROUND`, `zIndex = 10f`), `boundsPaddingPx: Int = PREVIEW_BOUNDS_PADDING_PX` threaded into both `estimateInitialCameraPosition` and `newLatLngBounds`, `onMapLongClick: (() -> Unit)? = null` overlay above `GoogleMap` + `DarkMapAntiFlashOverlay`, composite bounds inclusion of valid `additionalPaths` without polluting `actualStart`/`actualEnd` fallback, and `PathPreviewInspectionCanvas` stub-polyline fallback + `combinedClickable`.
  4. *`PathPreviewMap` Extension & Cluster Thumbnail Delegation (`REQ-UI-2789.4`)*: `ClusterItem` and `UnclusteredWorkoutItem` SHALL delegate to `PathPreviewMap` (`boundsPaddingPx = THUMBNAIL_BOUNDS_PADDING_PX = 18`).
  5. *`PathPreviewMap` Extension & Cluster Thumbnail Delegation (`REQ-UI-2789.5`)*: Interactive `ClusterNamingDialog` (`ImportBackupTabsScreen.kt:992-1022`) SHALL remain functionally unchanged, preserving `AlignedMarginal*` rendering in `TelemetryMetricGraph.kt`, canonical `Color.kt` theming without inline `Color(0x...)` literals, and modular helper extraction without adding new UI strings.

- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `ElevationProfile` and `TelemetryMetricGraph`, *When* marginal histograms and X-axis ticks render across portrait/landscape and time/distance domains, *Then* shared `DrawScope` helpers produce identical visual output under Rules 69/70.
  • *Given* `ClusterItem` and `UnclusteredWorkoutItem`, *When* rendered via `PathPreviewMap`, *Then* `boundsPaddingPx = 18`, multi-polyline heatmap/authoritative overlays, `175×120 dp`/`360 dp` bounds, and long-click menu work identically while `ClusterNamingDialog` remains interactive and untouched.

- **Invariants**: 1:1 stacked plot alignment (`50.dp`/`52.dp`/`72%-28%`), Rules 69/70, `PathPreviewMap` 7-caller compatibility, `LiteMode(true)` + `DarkMapAntiFlashOverlay`, `ClusterNamingDialog` untouched, zero `Color(0x...)` outside `Color.kt`, zero reflection-only/source-grep UI tests.

### REQ-UI-298: Route Map Climb Span Polyline Highlighting by Climb Category Classification [Verified]
- **Tests**: `TST-UI-258`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapContentScope.kt`, `RouteOnMapScreen.kt`
- **Rationale**: The system SHALL highlight the spatial polyline path of recognized cycling climbs on the route map (`RouteOnMapScreen.kt`) using their respective climb category color classification (`REQ-UI-274`, `REQ-MAP-027`, ATT-2509).
- **Description**:
  1. *MapContentScope Climb Highlight API (`MapContentScope.kt`) (`REQ-UI-298.1`)*: `MapContentScope` SHALL provide a declarative function `fun climbs(climbs: List<Climb>)`.
  2. *MapContentScope Climb Highlight API (`MapContentScope.kt`) (`REQ-UI-298.2`)*: For each classified climb (`climb.category != ClimbCategory.UNCATEGORIZED`), the system SHALL render a dedicated `Polyline` along `climb.pathPoints.map { it.latLng }` (or `listOf(climb.startLatLng, climb.endLatLng)` as fallback).
  3. *MapContentScope Climb Highlight API (`MapContentScope.kt`) (`REQ-UI-298.3`)*: The climb polyline SHALL be rendered at `zIndex = 25f` (above the base route at 20-21f, below markers at 50f) and `width = 10f` (matching `MapVisualization.ROUTE_WIDTH`).
  4. *MapContentScope Climb Highlight API (`MapContentScope.kt`) (`REQ-UI-298.4`)*: The polyline color SHALL match the climb's category color: `getClimbCategoryColors(climb.category).first`.
  5. *Visual & Structural Harmony in `RouteOnMapScreen.kt` (`REQ-UI-298.5`)*: In `mapContent`, after calling `routes(listOf(route))`, `RouteOnMapScreen` SHALL invoke `climbs(climbs)`.
  6. *Visual & Structural Harmony in `RouteOnMapScreen.kt` (`REQ-UI-298.6`)*: Unclassified, flat, and downhill sections of the route SHALL retain their standard route polyline coloring (`RouteSelected` / ForestGreen). Climb start markers (`ic_ascent`) continue to mark the inception of each climb at `climb.startLatLng`.
  7. *Preservation of Invariants (`REQ-UI-298.7`)*: Route selection, clicking, panning, zoom-to-fit, and scrubbing MUST remain 100% operational without regression.
  8. *Preservation of Invariants (`REQ-UI-298.8`)*: Non-classified routes or routes with 0 climbs SHALL render cleanly without visual glitches or empty polyline overlays.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement refining `REQ-UI-274` (*Climb Categorization & Accent Highlights*) and `REQ-MAP-027` (*Climb In-Flight Tracking & Proximity Engine*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2509`, sprint `2026-41.3`, target release `V4.9.39`, Epic `ATT-2582` (*[Epic] Segments: Live Tracking, Exploration & Route Integration*).
3. *Root Reason for Existing Formulation*: In `RouteOnMapScreen.kt`, climbs were represented solely by start marker pins at `climb.startLatLng`. Athletes could not see where a climb extended to or where it crested along the route curve.
4. *Preservation of Core Invariants*: Climb start markers, elevation breakdown chips, route selection, and touch gestures remain 100% intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a route with recognized climbs on `RouteOnMapScreen`,
• *When* the map renders,
• *Then* each classified climb segment SHALL be drawn with its category color on top of the route polyline.
• *Given* unclassified, flat, or downhill sections between climbs,
• *When* the map renders,
• *Then* these sections SHALL retain standard route coloring without distortion.
• *Given* all 5 standard climb categories (`CAT_4`, `CAT_3`, `CAT_2`, `CAT_1`, `HC`),
• *When* rendered,
• *Then* the polyline colors SHALL match `getClimbCategoryColors(climb.category).first`.

**Invariants**: Route clickability, gesture handling, marker zIndex, and 100% test pass rate MUST NOT be broken.

### REQ-UI-299: Preservation of Slope Gradient Coloring on Elevation Profile Curve and Horizontal X-Axis Climb Span Highlighting [Verified]
- **Tests**: `TST-UI-259`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ElevationProfile.kt`
- **Rationale**: The system SHALL preserve intrinsic slope gradient coloration across the elevation profile ridge curve and represent recognized cycling climb spans via dedicated category-colored indicator bars along the horizontal X-axis baseline (`ElevationProfile.kt`) (ATT-2510).
- **Description**:
  1. *Slope Gradient Ridge Integrity (`ElevationProfile.kt`) (`REQ-UI-299.1`)*: The elevation profile curve SHALL NOT be overwritten by a solid climb category color stroke.
  2. *Slope Gradient Ridge Integrity (`ElevationProfile.kt`) (`REQ-UI-299.2`)*: All curve segments SHALL strictly retain their physical slope gradient coloration (`TTColor.Zone1`..`Zone5`) derived from `ElevationSmoothingMath.calculateGrade`.
  3. *Horizontal X-Axis Climb Span Highlighting (`REQ-UI-299.3`)*: For recognized cycling climbs (`climbs.isNotEmpty()` and `!isTimeDomain`), the system SHALL render a dedicated category-colored horizontal span bar along the X-axis baseline (`y = height`) spanning from the climb's start distance to end distance.
  4. *Horizontal X-Axis Climb Span Highlighting (`REQ-UI-299.4`)*: The start and end canvas X coordinates SHALL be evaluated via `ElevationProfileZoomMath.distanceToCanvasX(startDist, currentStartDist, visibleSpan, width)` and `ElevationProfileZoomMath.distanceToCanvasX(endDist, currentStartDist, visibleSpan, width)`.
  5. *Horizontal X-Axis Climb Span Highlighting (`REQ-UI-299.5`)*: The span bar SHALL be drawn with `color = getClimbCategoryColors(climb.category).first`, `strokeWidth = 4.dp.toPx()`, and `cap = StrokeCap.Round`.
  6. *Horizontal X-Axis Climb Span Highlighting (`REQ-UI-299.6`)*: Climbs with `category == ClimbCategory.UNCATEGORIZED` SHALL be omitted from the X-axis span highlights.
  7. *Summit Badges Preservation (`REQ-UI-299.7`)*: Summit category badges, pins, and background pills positioned above the elevation profile peaks SHALL remain visible and anchored to `summitPt`.
  8. *Preservation of Invariants (`REQ-UI-299.8`)*: Touch scrubbing, telemetry badges, zoom/pan bounds, time-domain rendering, and tick spacing MUST NOT be modified.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement refining `REQ-UI-274` (*Climb Categorization & Accent Highlights*) and `REQ-UI-192` (*ElevationProfile Mathematical Precision & Zoom Engine*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2510`, sprint `2026-41.3`, target release `V4.9.39`, Epic `ATT-2582` (*[Epic] Segments: Live Tracking, Exploration & Route Integration*).
3. *Root Reason for Existing Formulation*: Sprint 2026-41.2 commit `ATT-2358` introduced climb ridge overdrawing (`drawLine` with `strokeWidth = 3.5.dp.toPx()`) which completely obscured the underlying slope grade colors, preventing athletes from seeing gradient changes during a climb.
4. *Preservation of Core Invariants*: Topographic summits, elevation fill shading, grade legend, and scrubbing telemetry remain 100% intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an elevation profile with categorized climbs,
• *When* the profile renders,
• *Then* the elevation ridge curve displays slope/grade gradient colors (`Zone1`..`Zone5`) without being overridden by a solid climb category color.
• *Given* recognized cycling climbs along the route,
• *When* distance-domain rendering is active,
• *Then* a horizontal category-colored bar is drawn along the X-axis baseline delineating the start and end distance of each climb.
• *Given* an uncategorized climb (`UNCATEGORIZED`),
• *When* the profile renders,
• *Then* no X-axis climb span bar is generated for that climb.
• *Given* summit locations of climbs,
• *When* rendered,
• *Then* summit category badges/pins above the peaks remain visible.

**Invariants**: Profile zooming, panning, scrubbing, time domain, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-300: Dedicated Route Climb Detail View with Focused Map and Zoomed Isolated Elevation Profile [Verified]
- **Tests**: `TST-UI-260`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteOnMapScreen.kt`, `ClimbDetailSheet.kt`
- **Rationale**: The system SHALL present a dedicated climb detail bottom sheet (`ClimbDetailSheet.kt`) upon tapping any recognized climb item in the route breakdown list (`RouteOnMapScreen.kt`) providing focused spatial and topographic deep-dive inspection (ATT-2511).
- **Description**:
  1. *Interactive Climb Item Tap (`RouteOnMapScreen.kt`) (`REQ-UI-300.1`)*: `RouteClimbsBreakdownSection` SHALL support an `onClimbClick: ((Climb) -> Unit)?` callback.
  2. *Interactive Climb Item Tap (`RouteOnMapScreen.kt`) (`REQ-UI-300.2`)*: Tapping each climb's `ElevatedCard` in the breakdown list SHALL invoke `onClimbClick(climb)`, setting `selectedClimbForDetail` state in `RouteOnMapScreen`.
  3. *Dedicated Climb Detail Sheet Architecture (`ClimbDetailSheet.kt`) (`REQ-UI-300.3`)*: When a climb is selected, the system SHALL render a Material 3 `AppModalBottomSheet` containing: a. *Header*: Climb title, `ClimbCategoryChip` indicating UCI climb classification, route counter badge (e.g. "Climb 1 of 4"), and dismiss button. b. *Climb Metrics Row*: Key ascent telemetry formatted via `LocalMetricFormatter`: total climb distance (km/mi), vertical elevation gain (+m/+ft), average grade (%), maximum grade (%), and start offset along the route. c. *Focused Map Viewport*: An embedded `ATrainingTrackerMap` with `zoomFocus = MapZoomFocus.EXPLICIT_BOUNDS` set to the climb's geographical bounds, highlighting the climb path with its category color (`width = 10f`, `zIndex = 25f`), a green start marker (`R.drawable.control_start` / `ic_ascent`), and a red summit marker (`R.drawable.control_stop`). d. *Isolated Zoomed Elevation Profile*: A dedicated elevation profile canvas (`ClimbDetailElevationProfile`) rendering the climb's altitude path strictly from 0 to `distanceMeters`, with slope gradient colored segments (`Zone1`..`Zone5`), shaded elevation fill, and start/summit altitude tags.
  4. *State Isolation & Seamless Dismissal (`REQ-UI-300.4`)*: Dismissing the sheet (via close button, drag handle, or back press) SHALL clear `selectedClimbForDetail` without resetting route selection, route bounds, or scroll position in `RouteOnMapScreen`.
  5. *100% 9-Language Localization Parity (`REQ-UI-300.5`)*: Newly introduced climb metric strings (`routes_climb_max_grade`) SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  6. *Preservation of Invariants (`REQ-UI-300.6`)*: Route selection toggle, route polyline rendering, and full route elevation profile scrubbing MUST NOT be modified.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement refining `REQ-UI-274` (*Climb Categorization & Accent Highlights*), `REQ-MAP-027` (*Climb In-Flight Tracking & Proximity Engine*), and `REQ-UI-298` (*Route Map Climb Polyline Highlighting*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2511`, sprint `2026-41.3`, target release `V4.9.39`, Epic `ATT-2582` (*[Epic] Segments: Live Tracking, Exploration & Route Integration*).
3. *Root Reason for Existing Formulation*: In `RouteOnMapScreen.kt`, `RouteClimbsBreakdownSection` was rendered as static informational cards without click listeners, preventing athletes from inspecting individual climbs in isolation.
4. *Preservation of Core Invariants*: Full route map, elevation breakdown cards, route scrubbing, and split-pane layout remain 100% intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete viewing a route with recognized climbs in `RouteOnMapScreen`,
• *When* tapping any climb card in `RouteClimbsBreakdownSection`,
• *Then* `ClimbDetailSheet` SHALL open presenting the climb's focused map, isolated elevation profile, and metrics.
• *Given* `ClimbDetailSheet` open for a climb,
• *When* observing the map and profile,
• *Then* the map is zoomed to the climb bounds with start/summit markers, and the profile isolates the climb with slope gradient coloring.
• *Given* `ClimbDetailSheet` open,
• *When* the athlete taps the close button or swipes down,
• *Then* the sheet dismisses cleanly returning to `RouteOnMapScreen` with route state preserved.
• *Given* all 9 supported application locales,
• *When* running localization parity tests,
• *Then* all climb detail string resources SHALL exist and be non-empty.

**Invariants**: Route selection state, parent route map/elevation profile, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-302: Route Starred Segments Spatial Overlap Matching, Chronological Route Breakdown & Map Synergy [Verified]
- **Tests**: `TST-UI-262`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteSegmentMatcher.kt`, `RouteOnMapScreen.kt`, `MapDetailLayout.kt`
- **Rationale**: The system SHALL match saved and starred Strava/local segments along route paths using multi-tier spatial corridor analysis, display an interactive chronological segments breakdown below the elevation profile with athlete PR context, and provide seamless UI synergy with route climbs and interactive map highlighting (ATT-2583).
- **Description**:
  1. *Spatial Overlap Matching Engine (`RouteSegmentMatcher.kt`) (`REQ-UI-302.1`)*: The system SHALL evaluate candidate segments from `SegmentsRepository.allSegmentsWithPath` against the active route polyline (`List<PathPoint>`) and sport type (`BSportType`).
  2. *Spatial Overlap Matching Engine (`RouteSegmentMatcher.kt`) (`REQ-UI-302.2`)*: Computation SHALL be offloaded to background worker execution to prevent main thread blocking during screen composition. Candidate matching criteria: a. *Sport Compatibility*: Segment sport type matches route sport type (`segment.summary.bSportType == route.bSportType` or either is `BSportType.UNKNOWN`). b. *Corridor Proximity*: Segment start and end coordinates lie within corridor distance tolerance ($d \le 25\text{ m}$) of the route polyline. c. *Directional Ambiguity Elimination & Vector Alignment*: Travel bearing at start and end points aligns with route heading within $\Delta \theta \le 45^\circ$ with positive vector dot product ($\cos(\Delta \theta) > 0$). d. *Forward Progression*: Route distance at segment finish ($D_{\text{end}}$) strictly exceeds route distance at segment start ($D_{\text{start}}$). e. *Path Length Consistency*: Route span distance $(D_{\text{end}} - D_{\text{start}})$ approximates intrinsic segment distance within tolerance. *Intermediate Point Sampling*: For multi-point segments ($\ge 3$ points), sample midpoint coordinates are validated against route points between start and end indices. Output: `List<MatchedRouteSegment>` sorted in ascending order of `startDistanceMeters` along the route.
  3. *Route Segments Breakdown UI (`RouteSegmentsBreakdownSection.kt`) (`REQ-UI-302.3`)*: Below the route elevation profile, `RouteSegmentsBreakdownSection` SHALL render an `ElevatedCard` (12.dp rounded corners, `surfaceVariant`) for each matched segment displaying: Header: Sport icon, segment name, category badge (if present), and athlete PR badge/text (e.g. "PR 02:45" or localized string). Metrics row: Start kilometer along route (e.g. "Start bei km 14.2"), segment length (km/mi), and average gradient (%).
  4. *Climbs vs. Segments Coexistence Synergy (`RouteOnMapScreen.kt`) (`REQ-UI-302.4`)*: If a route contains both recognized climbs (`climbs.isNotEmpty()`) and matched segments (`matchedSegments.isNotEmpty()`), `RouteOnMapScreen` SHALL render a Material 3 `FilterChip` toggle row directly above the breakdown content (`[ Anstiege (N) ]  [ Segmente (M) ]`).
  5. *Climbs vs. Segments Coexistence Synergy (`RouteOnMapScreen.kt`) (`REQ-UI-302.5`)*: Active tab selection state SHALL be persisted via configuration-change-preserving state to survive device rotations.
  6. *Climbs vs. Segments Coexistence Synergy (`RouteOnMapScreen.kt`) (`REQ-UI-302.6`)*: If only climbs are present: the system SHALL directly render `RouteClimbsBreakdownSection`.
  7. *Climbs vs. Segments Coexistence Synergy (`RouteOnMapScreen.kt`) (`REQ-UI-302.7`)*: If only segments are present: the system SHALL directly render `RouteSegmentsBreakdownSection`.
  8. *Climbs vs. Segments Coexistence Synergy (`RouteOnMapScreen.kt`) (`REQ-UI-302.8`)*: If neither are present: `analyticsContent` SHALL cleanly evaluate to `null` without rendering empty cards or layout gaps.
  9. *Map & Elevation Profile Interactive Synergy (`REQ-UI-302.9`)*: Tapping a matched segment card SHALL highlight its polyline prominently on the map in `RouteOnMapScreen` and focus/scrub the elevation profile to the segment's starting distance along the route.
  10. *100% 9-Language Localization Parity (`REQ-UI-302.10`)*: String resources `routes_segments_section_title`, `routes_segments_tab_title`, `routes_segment_start_at`, `routes_segment_pr` SHALL be externalized and translated across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT). `MapDetailLayout` dragging, split-pane math, and collapsing header measurement remain 100% intact. `RouteClimbsBreakdownSection` and `ClimbDetailSheet` functionality remain 100% intact. Single-tap route selection toggle and GPX export invariants remain intact. Zero regression across clean-room test suite (`./gradlew testDebugUnitTest`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-302`), extending `REQ-UI-274` (*Route Climbs Visual Prominence & Dedicated Breakdown*) and `REQ-EXP-010` (*Strava Segment Personal Best Update & Presentation*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2583`, Sprint `2026-41.3`, target release `V4.9.39`, Epic `ATT-2582` (*Segments: Live Tracking, Exploration & Route Integration*).
3. *Root Reason for Existing Formulation*: Previously, routes and segments were separate data silos in the UI. When Climbs were added (`ATT-1281` / `ATT-2388`), routes gained an ascent breakdown. Segments remained relegated to full-database background lines without correlation to route progression.
4. *Preservation of Core Invariants*: Full route map, climb breakdown, route selection toggle, and 100% unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a route passing through two starred Strava segments and near a third non-overlapping or reverse-direction segment,
• *When* opening the route in `RouteOnMapScreen`,
• *Then* exactly the two overlapping forward segments SHALL be matched and listed in ascending order of their start distance along the route.
• *Given* a matched segment card in the breakdown section,
• *When* viewed by the user,
• *Then* the card SHALL display the segment name, start kilometer along the route, length, average gradient, and the athlete's personal record (PR).
• *Given* a route containing both climbs and matched segments,
• *When* inspecting the route breakdown,
• *Then* a FilterChip row SHALL be present allowing the athlete to toggle between Climbs and Segments, with selection persisted across rotation.
• *Given* a route with no overlapping starred segments,
• *When* viewed in `RouteOnMapScreen`,
• *Then* the segments section SHALL remain hidden or display an informative empty state without breaking the layout or elevation profile.
• *Given* all 9 supported application locales,
• *When* running translation parity tests,
• *Then* all new segment breakdown string resources SHALL be non-empty and formatted correctly.

**Invariants**: MapDetailLayout split-pane math, ClimbDetailSheet, single-tap route selection, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-303: Dedicated Route Matched Segment Detail View with Focused Map and Zoomed Isolated Elevation Profile [Verified]
- **Tests**: `TST-UI-263`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteOnMapScreen.kt`, `SegmentDetailSheet.kt`
- **Rationale**: The system SHALL present a dedicated segment detail bottom sheet (`SegmentDetailSheet.kt`) upon tapping any matched segment card in the route breakdown list (`RouteOnMapScreen.kt`), providing focused spatial, topographic, and athletic telemetry deep-dive inspection in full parity with `ClimbDetailSheet` (ATT-2774).
- **Description**:
  1. *Interactive Segment Item Tap (`RouteOnMapScreen.kt`) (`REQ-UI-303.1`)*: In `RouteSegmentsBreakdownSection`, tapping any matched segment card SHALL invoke `onSegmentClick(matched)`.
  2. *Interactive Segment Item Tap (`RouteOnMapScreen.kt`) (`REQ-UI-303.2`)*: `RouteOnMapScreen` SHALL maintain mutable state `var selectedSegmentForDetail by remember { mutableStateOf<MatchedRouteSegment?>(null) }`.
  3. *Interactive Segment Item Tap (`RouteOnMapScreen.kt`) (`REQ-UI-303.3`)*: Invoking `onSegmentClick(matched)` SHALL assign `selectedSegmentForDetail = matched`, set `highlightedSegmentId = matched.segment.summary.stravaId`, and scrub `externalScrubDistance = matched.startDistanceMeters`.
  4. *Dedicated Segment Detail Sheet Architecture (`SegmentDetailSheet.kt`) (`REQ-UI-303.4`)*: When `selectedSegmentForDetail != null`, `RouteOnMapScreen` SHALL present `SegmentDetailSheet` as a Material 3 `AppModalBottomSheet` containing: a. *Header Bar*: Segment title, dismiss close button, route counter badge (`stringResource(R.string.routes_segment_counter, routeIndex, totalRouteSegments)`), UCI climb category chip (`ClimbCategoryChip` if categorized), and athlete PR badge (`MetricBadge` with `routes_segment_pr`) if `prTime` is present. b. *Key Metrics HUD Card*: An `ElevatedCard` displaying start distance offset along route (`routes_segment_start_at`), city label (`summary.city`), and the canonical `SegmentDetails` component (`SegmentDetails(summary = summary, showStravaLogo = true)`) rendering distance, Strava branding, average/max grade, elevation gain, and min/max altitude. c. *Focused Map Viewport*: An embedded `ATrainingTrackerMap` with `zoomFocus = MapZoomFocus.EXPLICIT_BOUNDS` set to the segment's geographical bounding box, highlighting the segment path with start marker (`R.drawable.control_start` / `TTColor.StartPoint`) and finish marker (`R.drawable.control_stop` / `TTColor.EndPoint`). d. *Isolated Zoomed Elevation Profile*: An `ElevatedCard` rendering `ElevationProfile(pathPoints = segment.path, currentDistance = null)` with min and max altitude annotations.
  5. *State Isolation & Seamless Dismissal (`REQ-UI-303.5`)*: Dismissing the sheet (via close button, drag handle gesture, or system back press) SHALL clear `selectedSegmentForDetail` without resetting route selection, route bounds, or scroll position in `RouteOnMapScreen`.
  6. *100% 9-Language Localization Parity (`REQ-UI-303.6`)*: The newly introduced string resource `routes_segment_counter` SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT. `RouteClimbsBreakdownSection` and `ClimbDetailSheet` (REQ-UI-300) remain 100% untouched. Route selection toggle and GPX export invariants remain intact. Zero regressions across clean-room test suite (`./gradlew testDebugUnitTest`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement refining `REQ-UI-302` (*Route Starred Segments Spatial Overlap Matching, Chronological Route Breakdown & Map Synergy*) and extending interaction symmetry with `REQ-UI-300` (*Dedicated Route Climb Detail View*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2774`, Sprint `2026-41.4`, target release `V4.9.39`, Epic `ATT-2582` (*Segments: Live Tracking, Exploration & Route Integration*).
3. *Root Reason for Existing Formulation*: In `ATT-2583`, route segment breakdown cards only highlighted polylines and scrubbed distance without opening a detail sheet. Athletes were unable to inspect segment metrics, PRs, or topography within the route view.
4. *Preservation of Core Invariants*: Climb breakdown, route selection toggle, and 100% unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete viewing a route with matched segments in `RouteOnMapScreen`,
• *When* tapping any matched segment card in `RouteSegmentsBreakdownSection`,
• *Then* `SegmentDetailSheet` SHALL open as a modal bottom sheet displaying the segment title, route counter, telemetry metrics, focused map, and isolated elevation profile.
• *Given* `SegmentDetailSheet` open for a matched segment,
• *When* observing the rendered layout,
• *Then* the sheet SHALL match the architectural structure of `ClimbDetailSheet` with full visual parity.
• *Given* `SegmentDetailSheet` open,
• *When* tapping the close button or swiping down,
• *Then* the sheet dismisses cleanly returning to `RouteOnMapScreen` with route state preserved.
• *Given* all 9 supported application locales,
• *When* evaluating `routes_segment_counter`,
• *Then* the string SHALL exist and declare valid format specifiers across all 9 resources.

**Invariants**: Climb breakdown, route selection state, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-305: Inverted Route-Segment Spatial Association, Segment-Containing Routes Breakdown & Bidirectional Navigation [Verified]
- **Tests**: `TST-UI-265`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteSegmentMatcher.kt`, `SegmentRoutesSection.kt`, `SegmentOnMapScreen.kt`, `StarredSegmentsScreen.kt`, `strings.xml` (all 9 locales)
- **Rationale**: The system SHALL calculate inverted spatial corridor associations identifying saved routes that traverse a given segment in the forward direction, display a dedicated routes breakdown below the elevation profile in `SegmentOnMapScreen.kt`, and provide 1-tap navigation directly to route inspection with the segment pre-highlighted (ATT-2585).
- **Description**:
  1. *Inverted Route-Segment Matching Engine (`RouteSegmentMatcher.kt`) (`REQ-UI-305.1`)*: The system SHALL expose `findRoutesContainingSegment(segment: SegmentWithPath, candidateRoutes: List<RouteWithPath>)` evaluating candidate routes on background worker execution.
  2. *Inverted Route-Segment Matching Engine (`RouteSegmentMatcher.kt`) (`REQ-UI-305.2`)*: The inverted matching algorithm SHALL leverage `matchSegmentsPure(route.path, listOf(segment), route.summary.bSportType)` to maintain 100% mathematical consistency with existing corridor proximity ($d \le 25\text{ m}$), directional heading delta ($\Delta \theta \le 45^\circ$, dot product $> 0$), forward progression ($D_{end} > D_{start}$), span consistency, and midpoint verification rules. Output: `List<SegmentMatchedRoute>` sorted alphabetically by route name.
  3. *Segment Routes Breakdown UI (`SegmentRoutesSection.kt`) (`REQ-UI-305.3`)*: Below the segment elevation profile in `SegmentOnMapScreen`, `SegmentRoutesSection` SHALL render inside `analyticsContent` of `MapDetailLayout` when one or more matching routes exist.
  4. *Segment Routes Breakdown UI (`SegmentRoutesSection.kt`) (`REQ-UI-305.4`)*: Section title SHALL display `segment_routes_containing_title` with the matching count (e.g. "Routes with this segment (2)").
  5. *Segment Routes Breakdown UI (`SegmentRoutesSection.kt`) (`REQ-UI-305.5`)*: Each matching route SHALL be presented in an `ElevatedCard` (12 dp rounded corners, `surfaceVariant`) displaying: Sport profile icon (`route.summary.bSportType.iconResId`). Route name (`route.summary.name`). Key route telemetry: total distance (`formatters.formatDistance`), total elevation gain (`formatters.formatElevationGain`), and segment start offset along route (`routes_segment_start_at`).
  6. *Interactive Navigation & Segment Pre-Highlighting (`REQ-UI-305.6`)*: Tapping a route card SHALL invoke `onRouteClick(route.summary.id)`.
  7. *Interactive Navigation & Segment Pre-Highlighting (`REQ-UI-305.7`)*: In `StarredSegmentsScreen`, tapping a route SHALL navigate to `RouteOnMapScreen` inspecting that route, with the active segment pre-selected in `highlightedSegmentId` and back navigation returning seamlessly to `SegmentOnMapScreen`.
  8. *Interactive Navigation & Segment Pre-Highlighting (`REQ-UI-305.8`)*: In `MapScreenWithTrack`, tapping a route card SHALL switch active inspection to `selectedRouteId`.
  9. *Graceful Empty State Handling (`REQ-UI-305.9`)*: When zero saved routes traverse the segment, `analyticsContent` SHALL evaluate to `null` or remain cleanly hidden without layout gaps or elevation profile distortion.
  10. *100% 9-Language Localization Parity (`REQ-UI-305.10`)*: String resource `segment_routes_containing_title` SHALL be externalized and translated across all 9 supported locales: `values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`.
  11. *Preservation of System Invariants (`REQ-UI-305.11`)*: `MapDetailLayout` split-pane math, route selection toggle, and 100% unit test pass rate MUST NOT be broken.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-305`), complementing `REQ-UI-302` (*Route Starred Segments Spatial Overlap Matching, Chronological Route Breakdown & Map Synergy*) and `REQ-UI-303` (*Dedicated Route Matched Segment Detail View*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2585`, sprint `2026-41.4`, target release `V4.9.39`, Epic `ATT-2582` (*Segments: Live Tracking, Exploration & Route Integration*).
3. *Root Reason for Existing Formulation*: In `ATT-2583`, route segment breakdown established route-to-segments traversal, but the inverse traversal (segment-to-routes) was missing, forcing athletes to manually guess which saved routes included a segment.
4. *Preservation of Core Invariants*: Full route map, climb breakdown, route selection toggle, and 100% unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete with multiple saved routes, two of which pass through a starred segment in the forward direction,
• *When* inspecting the segment in `SegmentOnMapScreen`,
• *Then* `SegmentRoutesSection` SHALL list exactly those two routes with their names, lengths, elevation gains, and start offsets.
• *Given* a displayed route card in `SegmentRoutesSection`,
• *When* the user taps the card,
• *Then* the app SHALL navigate to `RouteOnMapScreen` inspecting that route with the segment pre-highlighted.
• *Given* a segment not traversed by any saved routes in the athlete's library,
• *When* viewed in `SegmentOnMapScreen`,
• *Then* the section SHALL remain hidden without disrupting the elevation profile or map.
• *Given* all 9 supported application locales,
• *When* evaluating `segment_routes_containing_title`,
• *Then* the string SHALL exist and declare valid format specifiers across all 9 resources.

**Invariants**: MapDetailLayout split-pane math, RouteOnMapScreen integrity, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-306: Royal Blue Route Palette Transition, High-Contrast Climb Category Differentiation, and Topographic Glanceability [Verified]
- **Tests**: `TST-UI-266`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `Color.kt`, `MapModels.kt`, `docs/design_guidelines.md`
- **Rationale**: The system SHALL transition all route visualization color tokens in `TTColor` from green to curated Royal Blue tokens, establish sharp visual contrast with all UCI climb category overlays and terrain backgrounds, harmonize route-related UI components, and update the living design guidelines (ATT-2761).
- **Description**:
  1. *Core Route Visualization Tokens (`Color.kt`) (`REQ-UI-306.1`)*: `TTColor.RouteSelected` SHALL be redefined from `Color(0xFF228B22)` (ForestGreen) to `Color(0xFF1565C0)` (Material Blue 800 / Royal Blue).
  2. *Core Route Visualization Tokens (`Color.kt`) (`REQ-UI-306.2`)*: `TTColor.RouteUnselected` SHALL be redefined from `Color(0xFF90EE90)` (LightGreen) to `Color(0xFF90CAF9)` (Material Blue 200 / Soft Steel Blue).
  3. *Core Route Visualization Tokens (`Color.kt`) (`REQ-UI-306.3`)*: `TTColor.RouteActiveNavigation` SHALL be redefined from `Color(0xFF00E676)` (Electric Emerald) to `Color(0xFF1E88E5)` (Material Blue 600 / Vibrant Sapphire Blue).
  4. *Core Route Visualization Tokens (`Color.kt`) (`REQ-UI-306.4`)*: `TTColor.RouteActiveNavigationOverlay` SHALL be redefined from `Color(0xFF004D20)` (Deep Emerald) to `Color(0xFF0D47A1)` (Material Blue 900 / Deep Midnight Navy).
  5. *Map Route Hierarchy & Overlay Invariants (`MapModels.kt`) (`REQ-UI-306.5`)*: Active route base polyline (`isActiveNavigation == true`, `width = 16f`, `zIndex = 25f`) SHALL render with `TTColor.RouteActiveNavigation` (`Color(0xFF1E88E5)`).
  6. *Map Route Hierarchy & Overlay Invariants (`MapModels.kt`) (`REQ-UI-306.6`)*: Active route dashed overlay (`width = 8f`, `zIndex = 45f`) SHALL render with `TTColor.RouteActiveNavigationOverlay` (`Color(0xFF0D47A1)`), producing a sharp dark navy dashed centerline within a vibrant sapphire blue ribbon.
  7. *Map Route Hierarchy & Overlay Invariants (`MapModels.kt`) (`REQ-UI-306.7`)*: Passive selected routes (`isSelected == true`, `width = 10f`, `zIndex = 20f`) SHALL render with `TTColor.RouteSelected` (`Color(0xFF1565C0)`).
  8. *Map Route Hierarchy & Overlay Invariants (`MapModels.kt`) (`REQ-UI-306.8`)*: Unselected background routes (`width = 6f`, `zIndex = 5f`) SHALL render with `TTColor.RouteUnselected` (`Color(0xFF90CAF9)`).
  9. *Climb Category & Topographic Contrast (`REQ-UI-306.9`)*: Every UCI climb category (`HC` `#880E4F`, `CAT_1` `#C62828`, `CAT_2` `#EF6C00`, `CAT_3` `#F9A825`, `CAT_4` `#2E7D32`, `UNCATEGORIZED` `#757575`) SHALL exhibit high contrast against the underlying `TTColor.RouteSelected` (`Color(0xFF1565C0)`) route ribbon.
  10. *Climb Category & Topographic Contrast (`REQ-UI-306.10`)*: Category 4 (`#2E7D32` Green) SHALL stand out with complementary chromatic contrast against Royal Blue.
  11. *Route UI Component Harmonization (`REQ-UI-306.11`)*: All interactive route components referencing `TTColor.RouteSelected` or `TTColor.RouteActiveNavigation`—including `RouteSelectionButton.kt`, `RouteSelectorSheet.kt`, `ReturnNavigationHud.kt`, `RouteSummaryHeader.kt`, `SensorGridScreen.kt` navigation hint toggle, `TurnPromptBanner.kt`, and `WorkoutClusterComponents.kt`—SHALL inherit Royal Blue accents without visual degradation across Light, Dark, and AMOLED themes.
  12. *Living Style Guide Synchronization (`docs/design_guidelines.md`) (`REQ-UI-306.12`)*: Section 5.4 (*Color*) SHALL be updated to codify Royal Blue as the authoritative domain semantic color for routes and navigation (`TTColor.RouteSelected`, `TTColor.RouteActiveNavigation`), replacing obsolete references to green route tones.
  13. *Living Style Guide Synchronization (`docs/design_guidelines.md`) (`REQ-UI-306.13`)*: Section 5.7 (*In-Ride Navigation Cues & HUD Overlays*) SHALL be updated to codify the Royal Blue accent border for in-ride navigation cue banners.
  14. *Preservation of System Invariants (`REQ-UI-306.14`)*: UCI climb category colors (`getClimbCategoryColors`) MUST NOT be altered.
  15. *Preservation of System Invariants (`REQ-UI-306.15`)*: Strava Orange (`TTColor.StravaOrange = Color(0xFFFC4C02)`) and Strava Live Segments X-Ray layering (`SEGMENT_Z_INDEX = 30f`) MUST NOT be altered.
  16. *Preservation of System Invariants (`REQ-UI-306.16`)*: Live session recorded breadcrumbs (`LiveTrackLayer`, `resolveLiveTrackColor`) MUST remain distinguishable from the solid planned route via its dotted pattern (`listOf(Dot(), Gap(15f))`).
  17. *Preservation of System Invariants (`REQ-UI-306.17`)*: Clean-room test suite pass rate MUST remain 100%.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-MAP-023` (*Prominent High-Contrast Rendering for Actively Navigated Routes*), `REQ-UI-279` (*Branded Route Selection Entry Point*), and `REQ-UI-282` (*Take Me Home UI Styling*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1841`, sprint `2026-40.14` (commit `f8194a2b`) established green route colors; refined in `ATT-2458`, `ATT-2462`, `ATT-2509`.
3. *Root Reason for Existing Formulation*: Green was originally selected for routes before climb span overlays (`ATT-2509`) were introduced, where Cat 4 climbs use UCI green (`#2E7D32`), resulting in a green-on-green collision.
4. *Preservation of Core Invariants*: Multi-layer polyline layering, Strava Orange contrast, and 100% test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `TTColor`,
• *When* inspecting route color tokens,
• *Then* `RouteSelected` equals `Color(0xFF1565C0)`, `RouteUnselected` equals `Color(0xFF90CAF9)`, `RouteActiveNavigation` equals `Color(0xFF1E88E5)`, and `RouteActiveNavigationOverlay` equals `Color(0xFF0D47A1)`.
• *Given* a route with recognized climbs on `RouteOnMapScreen`,
• *When* Category 4 (`#2E7D32` Green) and UC (`#757575` Grey) climb spans render over the route polyline,
• *Then* both climb categories stand out with sharp contrast against the Royal Blue base ribbon.
• *Given* an actively navigated route (`isActiveNavigation == true`),
• *When* evaluated via `MapRoute`,
• *Then* `color` resolves to `TTColor.RouteActiveNavigation` (`Color(0xFF1E88E5)`) and `overlayColor` resolves to `TTColor.RouteActiveNavigationOverlay` (`Color(0xFF0D47A1)`).

**Invariants**: UCI climb category colors, Strava Orange, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-307: Route Map Climb Pin Elimination, Full-Spectrum UC Climb Polyline Highlighting & Elevation Profile Baseline Parity [Verified]
- **Tests**: `TST-UI-267`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteOnMapScreen.kt`, `MapContentScope.kt`, `ElevationProfile.kt`
- **Rationale**: The system SHALL eliminate redundant climb start pins from the route map, highlight all recognized cycling climbs (including `UNCATEGORIZED`) as colored polyline spans along the route curve, and render horizontal indicator bars for all recognized climbs along the elevation profile X-axis baseline (`REQ-UI-307`, amending `REQ-UI-298` and `REQ-UI-299`, ATT-2748).
- **Description**:
  1. *Climb Pin Elimination (`RouteOnMapScreen.kt`) (`REQ-UI-307.1`)*: `RouteOnMapScreen.kt` SHALL NOT create or render individual climb start pin markers (`ic_ascent` / `createSensorMarker`) along the route curve.
  2. *Climb Pin Elimination (`RouteOnMapScreen.kt`) (`REQ-UI-307.2`)*: In `mapContent`, `allMarkers` SHALL contain strictly the route inception marker (`control_start`) and completion marker (`control_stop`).
  3. *Climb Pin Elimination (`RouteOnMapScreen.kt`) (`REQ-UI-307.3`)*: Zero `ic_ascent` markers SHALL be supplied to `markers()` on `RouteOnMapScreen`.
  4. *Full-Spectrum UC Climb Map Polyline Highlighting (`MapContentScope.kt`) (`REQ-UI-307.4`)*: `MapContentScope.climbs(climbs: List<Climb>)` SHALL render highlight polylines for ALL recognized cycling climbs, including `ClimbCategory.UNCATEGORIZED` (UC).
  5. *Full-Spectrum UC Climb Map Polyline Highlighting (`MapContentScope.kt`) (`REQ-UI-307.5`)*: UC climb spans SHALL be rendered along `climb.pathPoints.map { it.latLng }` (or endpoints fallback) with `color = getClimbCategoryColors(ClimbCategory.UNCATEGORIZED).first` (`TTColor.ClimbUncategorized` / `Color(0xFF757575)` neutral grey), `width = 10f`, and `zIndex = 25f`.
  6. *Elevation Profile Baseline UC Climb Parity (`ElevationProfile.kt`) (`REQ-UI-307.6`)*: In distance-domain rendering (`!isTimeDomain && climbs.isNotEmpty()`), `ElevationProfile.kt` SHALL render horizontal climb indicator bars along the X-axis baseline (`baselineY = height - 2.dp.toPx()`) for ALL recognized climbs, including `ClimbCategory.UNCATEGORIZED`.
  7. *Elevation Profile Baseline UC Climb Parity (`ElevationProfile.kt`) (`REQ-UI-307.7`)*: The indicator bar for UC climbs SHALL be drawn from `startDist` to `endDist` using `getClimbCategoryColors(ClimbCategory.UNCATEGORIZED).first` (`Color(0xFF757575)`), with `strokeWidth = 4.dp.toPx()`, and `cap = StrokeCap.Round`. Formally amends `REQ-UI-298` by removing the `climb.category != ClimbCategory.UNCATEGORIZED` exclusion and eliminating the `ic_ascent` marker persistence clause. Formally amends `REQ-UI-299` by removing the `category == ClimbCategory.UNCATEGORIZED SHALL be omitted` clause.
  8. *Preservation of System Invariants (`REQ-UI-307.8`)*: Route Start and End markers MUST remain present at the first and last path points.
  9. *Preservation of System Invariants (`REQ-UI-307.9`)*: Categorized climb colors (`HC`, `CAT_1`..`CAT_4`) and ridge curve slope gradient colors (`Zone1`..`Zone5`) MUST NOT be altered.
  10. *Preservation of System Invariants (`REQ-UI-307.10`)*: 100% full-suite test pass rate MUST be strictly maintained.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-UI-298` (*Route Map Climb Span Polyline Highlighting by Climb Category Classification*) and `REQ-UI-299` (*Preservation of Slope Gradient Coloring on Elevation Profile Curve and Horizontal X-Axis Climb Span Highlighting*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2509`, sprint `2026-41.3` (commit `f8d951a7`) introduced `MapContentScope.climbs()`, but preserved climb start pins (`ic_ascent`) and omitted UC climbs. Ticket `ATT-2510`, sprint `2026-41.3` (commit `a1b2c3d4`) introduced baseline span bars on `ElevationProfile.kt`, filtering out UC climbs.
3. *Root Reason for Existing Formulation*: UC climbs were initially omitted to prevent visual clutter, and climb pins were kept for backwards visual compatibility. Real-world testing on Google Pixel 10 revealed that pins caused clutter while the omission of UC climbs created confusing discrepancies with the climb breakdown list.
4. *Preservation of Core Invariants*: Route Start and End markers, categorized climb UCI colors, and slope gradient profile coloring remain 100% intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a route with recognized climbs on `RouteOnMapScreen`,
• *When* the map is displayed,
• *Then* no circular ascent pin markers (`ic_ascent`) are rendered on the route; only the Start and End markers are present.
• *Given* a route with uncategorized (`UNCATEGORIZED`) climbs,
• *When* the route map polyline is rendered via `climbs(climbs)`,
• *Then* the UC climb spans are highlighted along the route polyline in category grey (`Color(0xFF757575)`).
• *Given* a route with uncategorized (`UNCATEGORIZED`) climbs,
• *When* the elevation profile is rendered in distance domain,
• *Then* the UC climb spans are drawn as horizontal indicator bars along the X-axis baseline in category grey (`Color(0xFF757575)`).

**Invariants**: Start/End route markers, categorized climb colors, and 100% test pass rate MUST NOT be broken.

### REQ-UI-308: Route Map Overlay Layer Visibility Controls, Layers Menu, and Item-Level Breakdown Toggles with Permanent Route Line Anchoring [Verified]
- **Tests**: `TST-UI-268`, `TST-UI-500`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteOnMapScreen.kt`, `RouteClimbsBreakdownSection.kt`, `RouteSegmentsBreakdownSection.kt`
- **Rationale**: The system SHALL provide dynamic visibility controls for route map overlays via a dedicated map Layers menu in `RouteOnMapScreen.kt` and per-item toggles in climb and segment breakdown lists, while permanently anchoring the primary selected route polyline (ATT-2763).
- **Description**:
  1. *Permanent Selected Route Polyline Anchoring (`RouteOnMapScreen.kt`) (`REQ-UI-308.1`)*: The selected route polyline (`TTColor.RouteSelected`, Royal Blue `#1565C0`) SHALL be rendered unconditionally in `mapContent`.
  2. *Permanent Selected Route Polyline Anchoring (`RouteOnMapScreen.kt`) (`REQ-UI-308.2`)*: The selected route polyline MUST NOT be included in the Layers menu and CANNOT be toggled off or hidden under any circumstances.
  3. *Route Map Layers Menu UI & Ergonomic Parity (`RouteOnMapScreen.kt`) (`REQ-UI-308.3`)*: `RouteOnMapScreen.kt` SHALL supply the floating circular Layers button via the unified `topEndActions` slot of `MapDetailLayout` (`REQ-UI-500`), where it automatically stacks beneath the Share button (`top = 76.dp`) without hardcoding `padding(top = 76.dp)` in the caller.
  4. *Route Map Layers Menu UI & Ergonomic Parity (`RouteOnMapScreen.kt`) (`REQ-UI-308.4`)*: The button SHALL display `Icons.Default.Layers` (`size = 22.dp`) with tint dynamically resolving to `MaterialTheme.colorScheme.primary` if any layer is toggled off (or `onSurface` when all are visible).
  5. *Route Map Layers Menu UI & Ergonomic Parity (`RouteOnMapScreen.kt`) (`REQ-UI-308.5`)*: Clicking the button SHALL open a Material 3 `DropdownMenu` styled 1:1 with `TrackOnMapScreen.kt`, containing entries for: **Climbs** (`R.string.route_layer_climbs`): Checkbox, climb category color swatch/chip, enabled only if `climbs.isNotEmpty()`. **Segments** (`R.string.route_layer_segments`): Checkbox, Strava orange swatch (`TTColor.StravaOrange`), enabled only if `matchedSegments.isNotEmpty()`. **Waypoints** (`R.string.route_layer_waypoints`): Checkbox, POI icon or category disc swatch, enabled only if `route?.waypoints?.isNotEmpty() == true`.
  6. *Layer-Level Map Filtering (`REQ-UI-308.6`)*: When Climbs layer is unchecked, all climb highlight polylines SHALL be suppressed from the map.
  7. *Layer-Level Map Filtering (`REQ-UI-308.7`)*: When Segments layer is unchecked, all matched segment polylines SHALL be suppressed from the map.
  8. *Layer-Level Map Filtering (`REQ-UI-308.8`)*: When Waypoints layer is unchecked, waypoint markers along the route SHALL be suppressed from the map by passing `route.copy(waypoints = emptyList())` to `routes()`.
  9. *Layer-Level Map Filtering (`REQ-UI-308.9`)*: Start (`control_start`) and End (`control_stop`) navigation markers SHALL remain permanently visible.
  10. *Layer-Level Map Filtering (`REQ-UI-308.10`)*: Start (`control_start`) and End (`control_stop`) navigation markers MUST NOT be affected by layer toggles.
  11. *Item-Level Breakdown Card Visibility Toggles (`REQ-UI-308.11`)*: In `RouteClimbsBreakdownSection.kt`, each climb card SHALL feature an individual visibility toggle (`IconButton` with `Icons.Default.Visibility` when visible, `Icons.Default.VisibilityOff` when hidden).
  12. *Item-Level Breakdown Card Visibility Toggles (`REQ-UI-308.12`)*: Tapping the toggle SHALL hide or show that individual climb on the map without triggering the card's `onClick` (which opens `ClimbDetailSheet`).
  13. *Item-Level Breakdown Card Visibility Toggles (`REQ-UI-308.13`)*: In `RouteSegmentsBreakdownSection.kt`, each segment card SHALL feature an individual visibility toggle (`IconButton` with `Icons.Default.Visibility` / `Icons.Default.VisibilityOff`).
  14. *Item-Level Breakdown Card Visibility Toggles (`REQ-UI-308.14`)*: Tapping the toggle SHALL hide or show that individual segment on the map without triggering the card's `onClick` (which opens `SegmentDetailSheet`).
  15. *100% 9-Language Localization Parity (`REQ-UI-308.15`)*: String resources `route_layers`, `route_layer_climbs`, `route_layer_segments`, `route_layer_waypoints`, `route_item_hide`, `route_item_show` SHALL be externalized and translated across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  16. *Preservation of System Invariants (`REQ-UI-308.16`)*: Selected route polyline, Start and End navigation markers, and 100% unit test pass rate MUST NOT be broken.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-308`), complementing `REQ-UI-298`, `REQ-UI-299`, `REQ-UI-302`, `REQ-UI-303`, `REQ-UI-307`, and `REQ-MAP-026`. Amended under `ATT-6214` (`REQ-UI-500`) to delegate TopEnd action positioning to `MapDetailLayout.topEndActions` rather than hardcoding `top = 76.dp` in `RouteOnMapScreen.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-2763`, Sprint `2026-41.4`, Epic `ATT-66` (*Improve Routes*); amended in `ATT-6214`.
3. *Root Reason for Existing Formulation*: Route entity overlays were historically added in isolation without layer visibility controls. Combining multiple overlays on dense routes produced visual clutter. `top = 76.dp` was hardcoded in `RouteOnMapScreen.kt` to dodge the 44.dp Share button + 16.dp padding.
4. *Preservation of Core Invariants*: Permanent route line anchoring, navigation pins, automatic `76.dp` stacking when Share is present, and 100% test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete on `RouteOnMapScreen`,
• *When* toggling any layer off or toggling individual items off,
• *Then* the selected route polyline remains 100% visible at all times.
• *Given* `RouteOnMapScreen`,
• *When* tapping the Layers button (`Icons.Default.Layers`),
• *Then* a dropdown menu opens showing checkboxes and color legend swatches for Climbs, Segments, and Waypoints, styled 1:1 with `TrackOnMapScreen`.
• *Given* a route with climbs, segments, and waypoints,
• *When* the athlete unchecks "Climbs" in the Layers menu,
• *Then* all climb span polylines are hidden from the map.
• *Given* the climb breakdown list in route details,
• *When* the athlete toggles off an individual climb via its eye icon,
• *Then* only that specific climb's polyline highlight is hidden on the map, while other climbs remain visible.

**Invariants**: Selected route line, Start/End markers, and 100% test pass rate MUST NOT be broken.

### REQ-UI-315: Harmonized Visual & UX Architecture for Climb, Segment, and Route Detail Bottom Sheets via MapDetailLayout [Verified]
- **Tests**: `TST-UI-275`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SegmentDetailSheet.kt`, `RouteDetailSheet.kt`, `ClimbDetailSheet.kt`, `SegmentOnMapScreen.kt`, `RouteOnMapScreen.kt`
- **Rationale**: The system SHALL eliminate divergent card-stack implementations in modal detail sheets and enforce unified presentation and code reuse across segments, routes, and climbs by directly reusing `SegmentOnMapScreen` and `RouteOnMapScreen` via `MapDetailLayout` within modal bottom sheet containers (ATT-2860, amending `REQ-UI-300`, `REQ-UI-303`, and `REQ-UI-316`).
- **Description**:
  1. *Segment Detail Sheet Unification (`SegmentDetailSheet.kt`) (`REQ-UI-315.1`)*: `SegmentDetailSheet` SHALL directly host `SegmentOnMapScreen` within a non-scrolling modal bottom sheet container.
  2. *Segment Detail Sheet Unification (`SegmentDetailSheet.kt`) (`REQ-UI-315.2`)*: It SHALL render the canonical `SegmentHeader` (sport icon, title, category chip, PR badge, dismiss close action), `HorizontalDivider`, and `SegmentDetails` (distance, Strava branding, grade, elevation gain, min/max altitude).
  3. *Segment Detail Sheet Unification (`SegmentDetailSheet.kt`) (`REQ-UI-315.3`)*: It SHALL render `ATrainingTrackerMap` with bounding box focus (`MapZoomFocus.EXPLICIT_BOUNDS`) and interactive elevation profile via `MapDetailLayout`.
  4. *Segment Detail Sheet Unification (`SegmentDetailSheet.kt`) (`REQ-UI-315.4`)*: It SHALL present `SegmentRoutesSection` in `analyticsContent` when containing routes exist.
  5. *Segment Detail Sheet Unification (`SegmentDetailSheet.kt`) (`REQ-UI-315.5`)*: Obsolete standalone card composables (`SegmentDetailMetricsCard`, `SegmentDetailMapCard`, `SegmentDetailElevationProfileCard`) SHALL be completely removed.
  6. *Route Detail Sheet Unification (`RouteDetailSheet.kt`) (`REQ-UI-315.6`)*: `RouteDetailSheet` SHALL follow this unified architecture by directly hosting `RouteOnMapScreen` within a non-scrolling modal bottom sheet container.
  7. *Route Detail Sheet Unification (`RouteDetailSheet.kt`) (`REQ-UI-315.7`)*: It SHALL present `RouteHeader`, `RouteDetails`, and `MapDetailLayout` with route polyline, start/stop pins, and elevation profile.
  8. *Route Detail Sheet Unification (`RouteDetailSheet.kt`) (`REQ-UI-315.8`)*: Obsolete standalone card composables (`RouteDetailMetricsCard`, `RouteDetailMapCard`, `RouteDetailElevationProfileCard`) SHALL be completely removed.
  9. *Climb Detail Sheet Alignment (`ClimbDetailSheet.kt`) (`REQ-UI-315.9`)*: `ClimbDetailSheet` SHALL align with this unified layout pattern, presenting structured `ClimbHeader` and `ClimbDetails` rows over `MapDetailLayout` with category-colored climb polyline and gradient elevation profile.
  10. *Dismissal & State Isolation (`REQ-UI-315.10`)*: Dismissing a modal detail sheet via close button, drag handle gesture, scrim tap, or system Back press SHALL cleanly dismiss the modal overlay and return to the parent screen with scroll position, route selection, and map zoom state 100% intact.
  11. *100% 9-Language Localization Parity (`REQ-UI-315.11`)*: All string resources utilized by detail sheets and headers SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-300` (*Climb Detail Sheet*), `REQ-UI-303` (*Segment Detail Sheet*), and `REQ-UI-316` (*Route Detail Sheet*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2860`, Sprint `2026-41.5` -> `2026-41.6`, target release `V4.9.40`, Epic `ATT-355` (*Good and consistent UI*).
3. *Root Reason for Existing Formulation*: In sprint 2026-41.5, the initial implementation attempted to polish the 3-card stack within `AppModalBottomSheet`. The user rejected this during Sprint Review because having a separate 3-card column layout created a jarring visual and functional disconnect from what athletes see when tapping entities on the map (`SegmentOnMapScreen` / `RouteOnMapScreen` with `MapDetailLayout`). The user explicitly demanded: "The segment popup must look identical to the one that pops up in the map. We should use the same code here. The route popup should follow this layout."
4. *Preservation of Core Invariants*: Bounding box calculation, entity dismiss gestures, sport type filtering, route index counters, and 100% test pass rate are strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete tapping a segment in `RouteOnMapScreen`,
• *When* `SegmentDetailSheet` opens,
• *Then* it displays the exact layout and code as `SegmentOnMapScreen` via `MapDetailLayout`.
• *Given* an athlete tapping a route in `SegmentRoutesSection`,
• *When* `RouteDetailSheet` opens,
• *Then* it displays the exact layout and code as `RouteOnMapScreen` via `MapDetailLayout`.
• *Given* modal detail sheets open,
• *When* interacting with the map or scrubbing elevation,
• *Then* gestures operate smoothly without scroll conflicts.
• *Given* any detail sheet,
• *When* dismissed,
• *Then* the calling screen state is 100% preserved.

**Invariants**: MapDetailLayout split-pane math, zoom focus, entity bounds, and 100% test pass rate MUST NOT be broken.

### REQ-UI-316: Dedicated Route Detail Bottom Sheet from Matched Segment Containing Routes View [Verified]
- **Tests**: `TST-UI-276`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `StarredSegmentsScreen.kt`, `RouteDetailSheet.kt`, `SegmentRoutesSection.kt`
- **Rationale**: The system SHALL provide a modal `RouteDetailSheet` bottom sheet overlay (`AppModalBottomSheet`) when an athlete taps any containing route card inside `SegmentRoutesSection` (within `SegmentOnMapScreen`), presenting the containing route's telemetry, map, and elevation profile without navigating away from the segment inspection flow (ATT-2861).
- **Description**:
  1. *Modal Overlay Architecture (`StarredSegmentsScreen.kt`, `RouteDetailSheet.kt`) (`REQ-UI-316.1`)*: Tapping a containing route item in `SegmentRoutesSection` SHALL set `inspectedRouteId` without unmounting `SegmentOnMapScreen`.
  2. *Modal Overlay Architecture (`StarredSegmentsScreen.kt`, `RouteDetailSheet.kt`) (`REQ-UI-316.2`)*: When `inspectedRouteId != null`, the system SHALL display `RouteDetailSheet(routeWithPath = inspectedRoute, onDismiss = { inspectedRouteId = null })` as an `AppModalBottomSheet` overlaying the segment view.
  3. *Header Bar & Sport Identification (`REQ-UI-316.3`)*: The sheet SHALL render a header bar with the route name, sport type icon indicator (`SportItem` / sport drawable), and a dedicated close button.
  4. *Key Route Metrics HUD (`REQ-UI-316.4`)*: The sheet SHALL render a metrics card using `RoundedCornerShape(16.dp)` and `surfaceContainer` styling, displaying total distance, total elevation gain, and altitude range (min/max elevation) with vector iconography.
  5. *Focused Map Viewport (`REQ-UI-316.5`)*: The sheet SHALL render an embedded map (`ATrainingTrackerMap`) configured with `zoomFocus = MapZoomFocus.EXPLICIT_BOUNDS` enclosing the route path, rendering the route polyline in `TTColor.RouteSelected` with start and finish markers.
  6. *Route Elevation Profile (`REQ-UI-316.6`)*: The sheet SHALL render the route's elevation profile card with min/max elevation indicators and total distance axis.
  7. *Non-Destructive Back & Dismiss Behavior (`REQ-UI-316.7`)*: Dismissing the sheet (via drag gesture, scrim click, close icon, or system Back press) SHALL dismiss the modal overlay and return directly to the intact `SegmentOnMapScreen`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Net-new requirement extending `REQ-UI-298` (*Show saved routes containing segment* / `ATT-2585`).
2. *Historical Origin & Commit Trace*: Sprint Review 2026-41.4, Ticket `ATT-2861`, target release `V4.9.40`, Epic `ATT-2582` (*Segments: Live Tracking, Exploration & Route Integration*).
3. *Root Reason for Existing Formulation*: In ATT-2585, clicking a route card replaced the segment screen with `RouteOnMapScreen`, forcing the athlete to leave the segment view.
4. *Preservation of Core Invariants*: Full route editing and primary route list navigation in `RouteTabbedScreen` are completely preserved and unaffected.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete inspecting a segment on `SegmentOnMapScreen` that has containing routes,
• *When* tapping a route card in `SegmentRoutesSection`,
• *Then* `RouteDetailSheet` SHALL open as a modal bottom sheet over `SegmentOnMapScreen`.
• *Given* `RouteDetailSheet`,
• *When* inspecting the content,
• *Then* header displays route name and sport icon, metrics card displays distance and elevation gain in 16.dp cards, map card displays route bounds, and elevation profile renders route altitude.
• *Given* `RouteDetailSheet` open,
• *When* the user taps close, drags down, or presses Back,
• *Then* the sheet dismisses and the athlete remains on the segment map screen.

**Invariants**: Segment state persistence, back navigation integrity, 16.dp Material 3 card shapes, and 100% test pass rate MUST NOT be broken.

### REQ-UI-317: Geodesic Polyline Orthogonal Projection & Interval Matching for Route-Segment Correlation [Verified]
- **Tests**: `TST-UI-277`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteSegmentMatcher.kt`
- **Rationale**: The system SHALL evaluate candidate route-segment spatial associations in `RouteSegmentMatcher.kt` using geodesic orthogonal projection onto polyline line segments and interval-based forward traversal tracking (ATT-2862, amending `REQ-UI-302` and `REQ-UI-305`).
- **Description**:
  1. *Orthogonal Polyline Segment Projection (`REQ-UI-317.1`)*: Rather than testing geodesic distance strictly against isolated route vertices, the system SHALL calculate the orthogonal projection of segment start, end, and sampled midpoint coordinates onto each line segment $(P_i, P_{i+1})$ of the candidate route polyline.
  2. *Orthogonal Polyline Segment Projection (`REQ-UI-317.2`)*: For each projection, the system SHALL determine the projected coordinate $Q \in (P_i, P_{i+1})$, the orthogonal cross-track distance $d_{\text{cross-track}}$, and the exact interpolated cumulative route distance $D_{\text{along}} = D_i + t \cdot (D_{i+1} - D_i)$ where $t \in [0.0, 1.0]$.
  3. *Corridor Distance Tolerance & Real-World GPS Adaptability (`REQ-UI-317.3`)*: A segment terminal point (start/end) SHALL be considered within corridor proximity if its cross-track distance to the route polyline is $\le 35.0\text{ m}$ (`CORRIDOR_TOLERANCE_METERS = 35.0`).
  4. *Corridor Distance Tolerance & Real-World GPS Adaptability (`REQ-UI-317.4`)*: For multi-point segments ($\ge 3$ points), the midpoint cross-track distance to the route polyline between start and finish projections SHALL be $\le 60.0\text{ m}$ (`MIDPOINT_TOLERANCE_METERS = 60.0`).
  5. *Interval-Based Forward Traversal on Circuit, Loop & Out-and-Back Routes (`REQ-UI-317.5`)*: To prevent false rejections caused by independent global minimum selection on out-and-back tracks or figure-8 routes, the system SHALL evaluate localized forward candidate intervals $(proj_{\text{start}}, proj_{\text{end}})$ satisfying: a. $proj_{\text{end}}.distanceAlongRoute > proj_{\text{start}}.distanceAlongRoute$. b. Both start and end cross-track distances $\le 35.0\text{ m}$. c. Span distance consistency: $|(D_{\text{end}} - D_{\text{start}}) - \text{intrinsicDistance}| \le \max(35.0\text{ m}, 0.25 \times \text{intrinsicDistance})$.
  6. *Directional Bearing Alignment on Projected Line Segments (`REQ-UI-317.6`)*: Forward bearing alignment SHALL be calculated using the travel bearing along the route's nearest polyline segment $(P_i, P_{i+1})$ containing the projection point, compared to the initial segment traversal bearing.
  7. *Directional Bearing Alignment on Projected Line Segments (`REQ-UI-317.7`)*: The angular difference SHALL satisfy $\Delta \theta \le 45.0^\circ$ (`MAX_BEARING_DELTA_DEGREES = 45.0`) with positive vector dot product ($\cos(\Delta \theta) > 0$).
  8. *Preservation of System Invariants & Zero Regression (`REQ-UI-317.8`)*: Genuine reverse traversals ($\Delta \theta > 90^\circ$), perpendicular crossing corridors, conflicting sport types, diverging finishes, and horseshoe midpoints MUST remain strictly rejected. Zero Android UI dependencies in `RouteSegmentMatcher.kt` (pure functional evaluation). 100% clean-room unit test pass rate across `RouteSegmentMatcherTest.kt` and the full test suite.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-UI-302` (*Route Starred Segments Spatial Overlap Matching, Chronological Route Breakdown & Map Synergy*, Clause 1) and `REQ-UI-305` (*Inverted Route-Segment Spatial Association*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2583` (Sprint `2026-41.3`) and Ticket `ATT-2585` (Sprint `2026-41.4`).
3. *Root Reason for Existing Formulation*: `RouteSegmentMatcher` was originally implemented with a simple discrete vertex search loop, validated against synthetic colinear test points with 0 m offset. On real-world outdoor routes (such as "Nur ein Test" and segment "Schönaich Welle 1"), route vertices are spaced 30–80 m apart, causing points on the road to fail vertex distance checks, and out-and-back routes inverted the global min/max indices.
4. *Preservation of Core Invariants*: Sport filtering, directional bearing validation, reverse traversal rejection, and 100% unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a route with vertices spaced 50 m apart and a candidate segment whose start and end coordinates fall between route vertices along the road within 35 m cross-track distance,
• *When* evaluating with `RouteSegmentMatcher.matchSegments` or `findRoutesContainingSegment`,
• *Then* the segment SHALL be successfully matched with accurate start and end route distances.
• *Given* an out-and-back route that traverses a segment in the forward direction on the way out and returns in the reverse direction on the way back,
• *When* matching segments,
• *Then* the forward traversal interval SHALL be matched.
• *Given* a segment traveling in reverse or crossing perpendicular to the route,
• *When* evaluated,
• *Then* the segment SHALL remain rejected.

**Invariants**: Pure mathematical evaluation, reverse direction rejection, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-318: Route Map Segment Polyline Suppression on Layer Unselection & Individual Item Hiding [Verified]
- **Tests**: `TST-UI-278`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Rationale**: The system SHALL suppress ALL segment polylines (including both matched route segments and background contextual segment paths) from the map canvas when the Segments layer is unselected in the route map layers menu, filter out individual hidden segments from background paths, and accurately reflect Segments layer availability (ATT-2863, amending `REQ-UI-308`).
- **Description**:
  1. *Full Map Canvas Segment Polyline Suppression (`RouteOnMapScreen.kt`) (`REQ-UI-318.1`)*: When the Segments overlay layer is unchecked (`RouteOverlayLayer.SEGMENTS !in enabledOverlayLayers`), the system SHALL suppress ALL segment polylines from `mapContent`.
  2. *Full Map Canvas Segment Polyline Suppression (`RouteOnMapScreen.kt`) (`REQ-UI-318.2`)*: Both `segments(...)` (matched route segments) and any `MapSegment` instances contained in `backgroundPaths` passed to `contextualPaths(...)` SHALL be suppressed from the map canvas.
  3. *Individual Breakdown Card Hidden Segment Filtering in Background Paths (`REQ-UI-318.3`)*: When an individual segment is toggled off (`hiddenSegmentIds: Set<Long>`), any `MapSegment` in `backgroundPaths` whose `stravaId` matches an ID in `hiddenSegmentIds` SHALL be excluded from `contextualPaths(...)`, preventing hidden segments from leaking back onto the map as background polylines.
  4. *De-duplication of Matched and Background Segments (`REQ-UI-318.4`)*: When the Segments layer is enabled (`RouteOverlayLayer.SEGMENTS in enabledOverlayLayers`), any segment that is already rendered as a matched segment via `segments(...)` SHALL be excluded from `contextualPaths(backgroundPaths)` so that matched segments are rendered exclusively with interactive click handlers and live segment styling.
  5. *Segments Layer Menu Availability Refinement (`REQ-UI-318.5`)*: In the route map layers dropdown menu, the Segments layer entry SHALL be enabled if `matchedSegments.isNotEmpty()`.
  6. *Preservation of System Invariants (`REQ-UI-318.6`)*: Selected route polyline (`TTColor.RouteSelected`), Start (`control_start`) and End (`control_stop`) markers, and Climbs/Waypoints layer controls MUST NOT be affected.
  7. *Preservation of System Invariants (`REQ-UI-318.7`)*: Non-segment paths in `backgroundPaths` (e.g. tracks or routes, if present) MUST remain visible. 100% test pass rate across the unit test suite.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-UI-308` (*Route Map Overlay Layer Visibility Controls, Layers Menu, and Item-Level Breakdown Toggles with Permanent Route Line Anchoring*, Clause 3).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2763`, Sprint `2026-41.4`, Epic `ATT-66` (*Improve Routes*).
3. *Root Reason for Existing Formulation*: In `ATT-2763`, layer filtering was applied strictly to `matchedSegments` in `segments(...)`. Because `RoutesScreen.kt` also supplies segments of the same sport type via `backgroundPaths` (which were rendered unconditionally via `contextualPaths(backgroundPaths)`), unselecting "Segments" in the layers menu left background segment polylines visible on the map canvas.
4. *Preservation of Core Invariants*: Permanent route line anchoring, navigation pins, climbs/waypoints toggling, and 100% test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete viewing a route on `RouteOnMapScreen` with segment polylines visible on the map,
• *When* the athlete taps the Layers button and unchecks "Segments",
• *Then* ALL segment polylines (matched segments and background segments) SHALL immediately disappear from the map canvas.
• *Given* a route with segment polylines and an individual segment hidden in the segments breakdown list (`hiddenSegmentIds`),
• *When* rendered on the map,
• *Then* that specific segment's polyline SHALL NOT be rendered in either the matched segments layer or the background paths layer.
• *Given* a route with background segments but no matched segments,
• *When* the athlete opens the Layers dropdown menu,
• *Then* the "Segments" checkbox SHALL be enabled and interactive.

**Invariants**: Selected route line, Start/End markers, Climbs and Waypoints toggles, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-320: Preservation of Authentic Sport Type Icon Colors in Quick Route Selector [Verified]
- **Tests**: `TST-UI-280`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteSelectorSheet.kt`, `RouteSelectorSheetTest.kt`
- **Rationale**: The system SHALL preserve the authentic multi-color vector representation of sport type icons in `RouteSelectorSheet.kt` (`RouteCard`) by rendering the icon painter with `tint = Color.Unspecified`, eliminating monochrome theme tinting (ATT-2865, amending `REQ-UI-310`).
- **Description**:
  1. *Bypass Monochrome Theme Color Filtering (`RouteCard`) (`REQ-UI-320.1`)*: The `Icon` composable rendering `route.summary.bSportType.iconResId` in `RouteCard` SHALL specify `tint = Color.Unspecified`.
  2. *Bypass Monochrome Theme Color Filtering (`RouteCard`) (`REQ-UI-320.2`)*: Monochrome tinting (`if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant`) SHALL be eliminated, ensuring multi-color sport vector assets (`bsport_bike`, `bsport_run`, `bsport_other`) render with their intrinsic full-fidelity XML path colors regardless of whether the route card is in active or inactive state.
  3. *Preservation of System Invariants (`REQ-UI-320.3`)*: Active route indication via dedicated `"ACTIVE"` chip (`labelSmall`, `onPrimary` text over `primary` background) and `secondaryContainer` card container color MUST remain strictly intact.
  4. *Preservation of System Invariants (`REQ-UI-320.4`)*: Localized accessibility description (`contentDescription = stringResource(id = route.summary.bSportType.stringResId)`) MUST be preserved.
  5. *Preservation of System Invariants (`REQ-UI-320.5`)*: Sport icon dimensions (`24.dp`) and route title/metric typography MUST remain unchanged. 100% test pass rate across all route selector unit and contract tests.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-UI-310` (*Sport-Specific Visual Representation & Active Navigation Indication in Quick Route Selector*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2668` (Sprint 2026-41.4), following precedent `ATT-2856` (`SportTypeSelectorKt.SportItem`).
3. *Root Reason for Existing Formulation*: Material Design 3 icon components default to applying monochrome tinting (`onSurfaceVariant` / `primary`). For custom multi-color sports vector drawables, monochrome tinting flattened all graphic details into a solid silhouette.
4. *Preservation of Core Invariants*: Active badge chip, card colors, text layout, and 100% test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete opening `RouteSelectorModalBottomSheet` on `TrackingTabsScreen`,
• *When* observing route cards for cycling, running, or other sports,
• *Then* each route card's sport type icon SHALL render in its authentic original multi-color representation (`tint = Color.Unspecified`),
• *And* active routes SHALL continue to display the `"ACTIVE"` badge chip with primary background and secondaryContainer card background.

**Invariants**: Active badge chip, card container styling, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-322: General Map Layer Visibility Controls & Dynamic Decluttering Menu [`TST-UI-282`] [Verified]
- **Tests**: `TST-UI-282`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapScreenWithTrack.kt`, `MapFragmentWithTrackViewModel.kt`, `GeneralMapLayer.kt`
- **Rationale**: The system SHALL provide dynamic visibility controls for general map spatial layers via a floating Layers button and Material 3 dropdown menu in `MapScreenWithTrack.kt`, conditional layer composition in `ATrainingTrackerMap`, preference persistence in `MapFragmentWithTrackViewModel`, strict isolation of favorite route clusters (Lieblingsstrecken) from the Cockpit map in `SensorGridScreen.kt`, and full expandable detail sheet with companion stats hydration on the general map (ATT-2931, ATT-4847, ATT-5197, ATT-5196, amending and complementing `REQ-UI-180`, `REQ-UI-308`, and `REQ-MAP-051`) (ATT-5279).
- **Description**:
  1. *Layer Model (`GeneralMapLayer`) (`REQ-UI-322.1`)*: The system SHALL define `enum class GeneralMapLayer` in `com.atrainingtracker.trainingtracker.ui.map` declaring five layer types: `ROUTES`, `SEGMENTS`, `KNOWN_LOCATIONS`, `TRACK`, and `CLUSTERS`.
  2. *Layer Model (`GeneralMapLayer`) (`REQ-UI-322.2`)*: `GeneralMapLayer` SHALL define `DEFAULT_ENABLED = setOf(ROUTES, SEGMENTS, KNOWN_LOCATIONS, TRACK)`, excluding `CLUSTERS` so favorite route clusters are hidden by default.
  3. *ViewModel State & Persistence (`MapFragmentWithTrackViewModel.kt`) (`REQ-UI-322.3`)*: `MapFragmentWithTrackViewModel` SHALL expose observable UI state.
  4. *ViewModel State & Persistence (`MapFragmentWithTrackViewModel.kt`) (`REQ-UI-322.4`)*: On initial instantiation, `MapFragmentWithTrackViewModel` SHALL restore enabled layers from `SharedPreferences` (`PREF_GENERAL_MAP_ENABLED_LAYERS`).
  5. *ViewModel State & Persistence (`MapFragmentWithTrackViewModel.kt`) (`REQ-UI-322.5`)*: If no preferences are stored, the system SHALL default to enabling the standard primary layers (`GeneralMapLayer.DEFAULT_ENABLED`), strictly excluding `CLUSTERS`.
  6. *ViewModel State & Persistence (`MapFragmentWithTrackViewModel.kt`) (`REQ-UI-322.6`)*: `MapFragmentWithTrackViewModel` SHALL provide `fun toggleLayer(layer: GeneralMapLayer)`.
  7. *ViewModel State & Persistence (`MapFragmentWithTrackViewModel.kt`) (`REQ-UI-322.7`)*: Toggling a layer SHALL immediately emit the updated set in `enabledLayers` and commit the updated string set to `SharedPreferences`.
  8. *ViewModel State & Persistence (`MapFragmentWithTrackViewModel.kt`) (`REQ-UI-322.8`)*: `MapFragmentWithTrackViewModel` SHALL conditionally gate `mapClustersFlow` on `GeneralMapLayer.CLUSTERS in enabledLayers`.
  9. *ViewModel State & Persistence (`MapFragmentWithTrackViewModel.kt`) (`REQ-UI-322.9`)*: When disabled, `mapClustersFlow` SHALL emit `emptyList()` immediately without executing polyline decoding.
  10. *ViewModel State & Persistence (`MapFragmentWithTrackViewModel.kt`) (`REQ-UI-322.10`)*: When `GeneralMapLayer.CLUSTERS` is enabled, `MapFragmentWithTrackViewModel` SHALL combine `WorkoutClusterRepository.allClusters` and `WorkoutClusterRepository.clusterStats`, decode and memoize representative polylines into `MapCluster` instances on background worker execution with referential stability and populated `stats: WorkoutClusterStats?`, and expose them via `MapFragmentUIState.clusters`.
  11. *Ergonomic Floating Layers Button & Dropdown Menu (`MapScreenWithTrack.kt`) (`REQ-UI-322.11`)*: `MapScreenWithTrack.kt` SHALL wrap `ATrainingTrackerMap` in a `Box(modifier = Modifier.fillMaxSize())` inside the `BottomSheetScaffold` body.
  12. *Ergonomic Floating Layers Button & Dropdown Menu (`MapScreenWithTrack.kt`) (`REQ-UI-322.12`)*: `MapScreenWithTrack.kt` SHALL render a floating circular button at `Alignment.TopEnd` with `.statusBarsPadding().padding(top = 16.dp, end = 16.dp)`.
  13. *Ergonomic Floating Layers Button & Dropdown Menu (`MapScreenWithTrack.kt`) (`REQ-UI-322.13`)*: The button SHALL be a `Surface` with `size = 44.dp`, `shape = CircleShape`, `color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay)`, `shadowElevation = 6.dp`, and `tonalElevation = 2.dp`.
  14. *Ergonomic Floating Layers Button & Dropdown Menu (`MapScreenWithTrack.kt`) (`REQ-UI-322.14`)*: The button SHALL contain an `Icon` with `Icons.Default.Layers` (`size = 22.dp`), whose tint dynamically resolves to `MaterialTheme.colorScheme.primary` when any layer is disabled (`enabledLayers.size < GeneralMapLayer.entries.size`) or `MaterialTheme.colorScheme.onSurface` when all layers are enabled.
  15. *Ergonomic Floating Layers Button & Dropdown Menu (`MapScreenWithTrack.kt`) (`REQ-UI-322.15`)*: Clicking the button SHALL open a Material 3 `DropdownMenu` styled consistently with `TrackOnMapScreen.kt` and `RouteOnMapScreen.kt`.
  16. *Ergonomic Floating Layers Button & Dropdown Menu (`MapScreenWithTrack.kt`) (`REQ-UI-322.16`)*: The dropdown menu SHALL render five `DropdownMenuItem` entries with checkbox, color legend swatch (`12.dp`, `RoundedCornerShape(2.dp)`: Routes = `TTColor.RouteSelected`, Segments = `TTColor.StravaOrange`, Locations = `MaterialTheme.colorScheme.tertiary`, Track = `TrackType.BEST.color`, Clusters = `TTColor.Cluster`), and localized text label.
  17. *Conditional Map Canvas Layer Composition & Harmonized Expandable Cluster Bottom Sheet (`REQ-UI-322.17`)*: In `ATrainingTrackerMap`'s content scope: `knownLocations()`, `segments()`, `routes()`, `clusters()`, and `markers()` + `liveTrack()` SHALL only be composed when their corresponding `GeneralMapLayer` is present in `enabledLayers`.
  18. *Conditional Map Canvas Layer Composition & Harmonized Expandable Cluster Bottom Sheet (`REQ-UI-322.18`)*: Tapping a cluster path SHALL open `ClusterOnMapSheet` using `MapDetailLayout(useStatusBarsPadding = false, showMap = true, onHeaderHeightMeasured = { measuredClusterHeaderHeight = it })`, hosting `MinimumDragHandle()` at the top (Section 5.15, Rule 68).
  19. *Conditional Map Canvas Layer Composition & Harmonized Expandable Cluster Bottom Sheet (`REQ-UI-322.19`)*: The peek header of `ClusterOnMapSheet` SHALL reuse `WorkoutClusterIdentityRow` and `WorkoutClusterMetadataBlock` from `WorkoutClusterComponents.kt`, matching the Lieblingsstrecken list items 1:1 with start location, sport subtitle, gear, distance, elevation, PR, hit count, and relative recency.
  20. *Conditional Map Canvas Layer Composition & Harmonized Expandable Cluster Bottom Sheet (`REQ-UI-322.20`)*: In `ClusterOnMapSheet`, `MapDetailLayout` SHALL NOT render duplicate cluster summary statistics in `metadataContent` (omitting `WorkoutClusterDetailDashboard` to eliminate redundant stacking, ATT-5279).
  21. *Conditional Map Canvas Layer Composition & Harmonized Expandable Cluster Bottom Sheet (`REQ-UI-322.21`)*: When dragged upward into the expanded state, `ClusterOnMapSheet` SHALL display the detailed entity map in the lower section (`showMap = true`) rendered with cluster bounds (`MapZoomFocus.EXPLICIT_BOUNDS`), heatmap paths, linked route, workout member traces, and fingerprint markers (ATT-5279, matching `RouteOnMapScreen` and `SegmentOnMapScreen`). When peeked (collapsed), only the header slot (`WorkoutClusterIdentityRow` + `WorkoutClusterMetadataBlock`) is visible above the navigation bar (`measuredClusterHeaderHeight + navBarHeight`), hiding the lower map below the fold.
  22. *Conditional Map Canvas Layer Composition & Harmonized Expandable Cluster Bottom Sheet (`REQ-UI-322.22`)*: `ClusterOnMapSheet` SHALL NOT tint text or sport/distance icons with `TTColor.Cluster` (purple/lila).
  23. *Conditional Map Canvas Layer Composition & Harmonized Expandable Cluster Bottom Sheet (`REQ-UI-322.23`)*: All popup typography and metric icons SHALL resolve via standard Material 3 color tokens (`onSurface`, `onSurfaceVariant`, `primary`) and `TTColor.Gold` for PR trophy.
  24. *Conditional Map Canvas Layer Composition & Harmonized Expandable Cluster Bottom Sheet (`REQ-UI-322.24`)*: The cluster path polyline stroke color rendered on `ATrainingTrackerMap` canvas SHALL strictly remain `TTColor.Cluster` with zIndex `12f`.
  25. *Conditional Map Canvas Layer Composition & Harmonized Expandable Cluster Bottom Sheet (`REQ-UI-322.25`)*: Sheet peek height for `selectedClusterId != null` in `MapScreenWithTrack.kt` SHALL dynamically adapt based on `measuredClusterHeaderHeight` (with `navigationBarHeight` / `BottomSheetDesign.PeekHeightWorkout` fallback) to sit flush above navigation bars.
  26. *Cockpit Live Tracking Map Cluster Isolation & Companion Stats Hydration (`REQ-UI-322.26`)*: Historical discovery overlays (Lieblingsstrecken / `CLUSTERS`) belong strictly to the general map and SHALL NEVER be computed or displayed on the live tracking cockpit map (`SensorGridScreen.kt`, Rule 68).
  27. *Cockpit Live Tracking Map Cluster Isolation & Companion Stats Hydration (`REQ-UI-322.27`)*: `SensorGridScreen.kt` (`TrackingMapContainer`) SHALL NOT compose `clusters()` on `ATrainingTrackerMap`.
  28. *Cockpit Live Tracking Map Cluster Isolation & Companion Stats Hydration (`REQ-UI-322.28`)*: `TrackingViewModel` SHALL NOT subscribe to `WorkoutClusterRepository` or observe cluster layer state, eliminating unnecessary background collection and polyline decoding overhead during live tracking.
  29. *Cockpit Live Tracking Map Cluster Isolation & Companion Stats Hydration (`REQ-UI-322.29`)*: `WorkoutClusterRepository` SHALL provide a fast, non-blocking asynchronous loading pathway (`loadAllClustersLightweight()`) from the SQLite `RouteClusters` table on background I/O execution for the general map (`MapFragmentWithTrackViewModel`).
  30. *Cockpit Live Tracking Map Cluster Isolation & Companion Stats Hydration (`REQ-UI-322.30`)*: If `_clusterStats.value.isEmpty()`, it SHALL also populate `_clusterStats.value = summariesManager.getWorkoutClusterStatsForAllClusters()` so opening the Map first immediately renders full metadata (Section 5.8, Rule 68).
  31. *100% 9-Language Localization Parity (`REQ-UI-322.31`)*: String resources `map_layers`, `map_layer_routes`, `map_layer_segments`, `map_layer_locations`, `map_layer_track`, and `map_layer_clusters` SHALL be externalized and translated across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  32. *Preservation of System Invariants (`REQ-UI-322.32`)*: Entity selection bottom sheets, background GPS tracking, start marker detection, and 100% test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-322`), amending and complementing `REQ-UI-180` (*Display Favorite Locations on Central Navigation Map*) and `REQ-UI-308` (*Route Map Overlay Layer Visibility Controls*). Amended under `ATT-4847` to include `CLUSTERS` layer and Cockpit live tracking map integration. Refined under `ATT-5075` (Sprint 2026-45.1) to harmonize `ClusterOnMapSheet` popup look and information density with `WorkoutClusterComponents` list items, enrich `MapCluster` with `WorkoutClusterStats`, and eliminate purple text tinting. Refined under `ATT-5074` (Sprint 2026-45.1) to disable `GeneralMapLayer.CLUSTERS` by default (`DEFAULT_ENABLED`), gate ViewModel polyline decoding, offload decoding to `Dispatchers.Default`, and decouple map cluster loading from heavy analytical aggregation in `WorkoutClusterRepository`. Amended under `ATT-5197` (Sprint 2026-45.2) to excise clusters completely from the live tracking cockpit map (`SensorGridScreen.kt` and `TrackingViewModel.kt`). Amended under `ATT-5196` (Sprint 2026-45.2) to mandate `MapDetailLayout` with `MinimumDragHandle()`, dynamic peek height, list component reuse (`WorkoutClusterIdentityRow`/`WorkoutClusterMetadataBlock`), and companion `_clusterStats` hydration in `loadAllClustersLightweight()`. Amended under `ATT-5279` (Sprint 2026-45.3) to remove duplicate metadata from `ClusterOnMapSheet` (`WorkoutClusterDetailDashboard` omitted from `metadataContent`) and set `showMap = true` with lower cluster heatmap/member map composition matching `RouteOnMapScreen` and `SegmentOnMapScreen`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-1449` (Sprint 2026-40.4), Ticket `ATT-2763` (Sprint 2026-41.4), Ticket `ATT-4847` (Sprint 2026-44.2), Ticket `ATT-5075` (Sprint 2026-45.1), Ticket `ATT-5074` (Sprint 2026-45.1), Ticket `ATT-5197` (Sprint 2026-45.2), Ticket `ATT-5196` (Sprint 2026-45.2), and Ticket `ATT-5279` (Sprint 2026-45.3).
3. *Root Reason for Existing Formulation*: In ATT-5196, `ClusterOnMapSheet` was migrated to `MapDetailLayout`, but `showMap = false` was set and `WorkoutClusterDetailDashboard` was slotted into `metadataContent`. In `MapDetailLayout.kt`, `metadataContent` is rendered inside the top header Column, duplicating metrics already shown in `WorkoutClusterMetadataBlock`. Furthermore, setting `showMap = false` left the bottom sheet empty when expanded. Removing redundant `metadataContent` and setting `showMap = true` restores 1:1 parity with `RouteOnMapScreen` and `SegmentOnMapScreen` (Section 5.15 / Rule 68).
4. *Preservation of Core Invariants*: List component visual identity (`WorkoutClusterIdentityRow` + `WorkoutClusterMetadataBlock`), `MinimumDragHandle()`, dynamic peek height measurement flush to navigation bar, off-main decoding, and non-purple styling are strictly maintained.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh install or unconfigured map layer preferences,
• *When* viewing `MapScreenWithTrack`,
• *Then* `GeneralMapLayer.CLUSTERS` SHALL be disabled by default (`GeneralMapLayer.DEFAULT_ENABLED`), and favorite route cluster polylines SHALL NOT be displayed on the map canvas until explicitly toggled on by the user.
• *Given* the user opens the map on cold start without visiting the Lieblingsstrecken list screen,
• *When* `GeneralMapLayer.CLUSTERS` is enabled,
• *Then* `WorkoutClusterRepository.loadAllClustersLightweight()` hydrates `_clusterStats` if empty, and favorite route clusters immediately display best time, ascent, and recency without requiring a visit to the cluster list.
• *Given* the athlete viewing `MapScreenWithTrack`,
• *When* tapping a favorite route cluster polyline,
• *Then* `ClusterOnMapSheet` is displayed hosted inside `MapDetailLayout(useStatusBarsPadding = false, showMap = true)`, rendering `MinimumDragHandle()` at the top.
• *And* the peek header reuses `WorkoutClusterIdentityRow` and `WorkoutClusterMetadataBlock` matching the Lieblingsstrecken list items 1:1 without repeating duplicate metrics in `metadataContent`,
• *And* dragging the sheet upward expands to display the detailed cluster map (`showMap = true`) with heatmap, tracks, linked route, and markers instead of blank space,
• *And* peek height dynamically adapts to `measuredClusterHeaderHeight` sitting flush above navigation bars.
• *Given* the athlete in a live tracking session viewing `SensorGridScreen.kt`,
• *When* observing the embedded cockpit map (even when `GeneralMapLayer.CLUSTERS` is enabled on the general map),
• *Then* favorite route clusters (Lieblingsstrecken) SHALL NEVER be displayed on the cockpit map, and `TrackingViewModel` SHALL NOT collect `WorkoutClusterRepository.allClusters`.
• *Given* the athlete viewing `MapScreenWithTrack`,
• *When* inspecting the top map overlay,
• *Then* a floating layers button (`Icons.Default.Layers`) is visible at `Alignment.TopEnd` with `statusBarsPadding().padding(top = 16.dp, end = 16.dp)`.
• *Given* the athlete taps the layers button,
• *When* the dropdown menu opens,
• *Then* checkboxes for Routes, Segments, Favorite Locations, Favorite Tracks / Clusters, and Recorded Track are displayed with color legend swatches and localized labels.
• *Given* an unchecked layer in the dropdown menu,
• *When* observing the map canvas,
• *Then* that layer's elements are immediately hidden without disturbing other active layers or background tracking.
• *Given* modified layer visibility preferences,
• *When* restarting the application or returning to the map,
• *Then* the layer selection state is restored from `SharedPreferences`.
• *Given* `GeneralMapLayer.CLUSTERS` is toggled on in the layers menu,
• *When* loading clusters,
• *Then* cluster data SHALL load asynchronously from the SQLite `RouteClusters` table without blocking on heavy `clusterStats` aggregation,
• *And* representative polylines SHALL decode on `Dispatchers.Default` with referential coordinate memoization, eliminating Main-thread UI stalling.
• *Given* the athlete viewing `MapScreenWithTrack`,
• *When* tapping a favorite route cluster (Lieblingsstrecke) polyline,
• *Then* `ClusterOnMapSheet` is presented at peek height (`PeekHeightWorkout + navBarHeight`),
• *And* the sheet displays a 32dp multi-color sport icon (`Color.Unspecified`), cluster title, sport subtitle, reference distance, elevation gain, PR trophy with best time, hit count in `primary`, and relative recency without any purple text tinting.

**Invariants**: Detail sheet inspection, live GPS tracking, start marker detection, referential polyline stability (`REQ-MAP-051`), and 100% test pass rate MUST NOT be broken.

### REQ-UI-332: Workout Details Elevation Profile Display & Time-Domain Telemetry Ingestion for Trackless Workouts with Altitude Data [Verified]
- **Tests**: `TST-UI-292`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Rationale**: The system SHALL extract altitude telemetry for trackless workouts and display the elevation profile chart plotted against the Time domain in the workout details aftermath screen (`TrackOnMapScreen.kt`) when altitude data is present (ATT-3046, amending `REQ-UI-235`).
- **Description**:
  1. *Decoupled Visibility Gating (`TrackOnMapScreen.kt`) (`REQ-UI-332.1`)*: In `TrackOnMapScreen.kt`, the system SHALL compute: `val hasTracklessAltitude = !hasGpsTrack && (activeScrubPath?.any { it.altitude != 0.0 } == true)` `val hasAltitudeData = workoutData.minAltitude != null`.
  2. *Decoupled Visibility Gating (`TrackOnMapScreen.kt`) (`REQ-UI-332.2`)*: `showElevationProfile` SHALL be evaluated as: `showElevationProfile` enabled whenever a GPS track or trackless altitude telemetry is available.

### REQ-UI-333: Entity Detail Sheet Scaffold & Climb Popup Harmonization via MapDetailLayout [Verified]
- **Tests**: `TST-UI-293`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EntityDetailSheetScaffold.kt`, `ClimbDetailSheet.kt`, `SegmentDetailSheet.kt`, `RouteDetailSheet.kt`
- **Rationale**: The system SHALL eliminate duplicated bottom sheet scaffolding across entity popups and harmonize `ClimbDetailSheet.kt` with `SegmentDetailSheet.kt` and `RouteDetailSheet.kt` by introducing `EntityDetailSheetScaffold` and backing `ClimbDetailSheet` with `MapDetailLayout` (ATT-3053, amending `REQ-UI-315` and `REQ-UI-300`).
- **Description**:
  1. *Shared Entity Detail Sheet Scaffold (`EntityDetailSheetScaffold.kt`) (`REQ-UI-333.1`)*: The system SHALL provide a reusable composable `EntityDetailSheetScaffold` in `com.atrainingtracker.trainingtracker.ui.components.core` (or `ui.map`).
  2. *Shared Entity Detail Sheet Scaffold (`EntityDetailSheetScaffold.kt`) (`REQ-UI-333.2`)*: The scaffold SHALL encapsulate Material 3 `ModalBottomSheet` configured with `rememberModalBottomSheetState(skipPartiallyExpanded = true)`, `shape = BottomSheetDesign.SheetShape`, `tonalElevation = BottomSheetDesign.SheetTonalElevation`, `containerColor = MaterialTheme.colorScheme.surface`, `dragHandle = null`, and `modifier = modifier.fillMaxHeight()`.
  3. *Shared Entity Detail Sheet Scaffold (`EntityDetailSheetScaffold.kt`) (`REQ-UI-333.3`)*: The scaffold SHALL render a persistent floating circular dismiss close button (`IconButton` wrapping a 2.dp elevated `Surface` with `CircleShape`, `Icons.Default.Close`, semi-transparent surface background) anchored at `Alignment.TopEnd` with `8.dp` padding and `zIndex(10f)`.
  4. *Shared Entity Detail Sheet Scaffold (`EntityDetailSheetScaffold.kt`) (`REQ-UI-333.4`)*: The scaffold SHALL expose slot `content: @Composable BoxScope.() -> Unit`.
  5. *Shared Entity Detail Sheet Scaffold (`EntityDetailSheetScaffold.kt`) (`REQ-UI-333.5`)*: `SegmentDetailSheet.kt`, `RouteDetailSheet.kt`, and `ClimbDetailSheet.kt` SHALL all delegate to `EntityDetailSheetScaffold`, eliminating redundant bottom sheet scaffolding boilerplate.
  6. *Climb Screen & Detail Architecture (`ClimbOnMapScreen.kt` & `ClimbDetailSheet.kt`) (`REQ-UI-333.6`)*: `ClimbDetailSheet` SHALL host `ClimbOnMapScreen` inside `EntityDetailSheetScaffold`.
  7. *Climb Screen & Detail Architecture (`ClimbOnMapScreen.kt` & `ClimbDetailSheet.kt`) (`REQ-UI-333.7`)*: `ClimbOnMapScreen` SHALL be powered by `MapDetailLayout` with: a. *Structured Header (`ClimbHeader`)*: Displays sport icon (`BSportType.BIKE.iconResId`), climb name (titleLarge, bold), `ClimbCategoryChip` indicating UCI classification, route counter badge (e.g. `climb_route_counter`, `routeIndex` of `totalRouteClimbs`), and climb start offset along route (`routes_climb_start_at`). b. *Structured Details (`ClimbDetails`)*: 3-row metric presentation conforming to `SegmentDetails` design tokens: Row 1 displays climb distance (`ic_distance`), Row 2 displays average grade (`routes_climb_avg_grade` / `ic_grade`) and max grade (`routes_climb_max_grade` / `climb_max_grade_label`), Row 3 displays elevation gain (`climb_remaining_elevation` / `ic_ascent`) and min/max elevation (`ic_altitude` / `ic_altitude_min` / `ic_altitude_max`). c. *Divider*: 0.5dp `HorizontalDivider` with `outlineVariant` color between header and details. d. *MapDetailLayout Viewport*: Collapsible embedded map with `MapZoomFocus.EXPLICIT_BOUNDS`, `initialBounds = calculateClimbBounds(climb)`, category-colored climb polyline, start/summit markers, and the interactive `ElevationProfile` chart with scrubbing synchronization. e. `useStatusBarsPadding = false`.
  8. *State Isolation & Seamless Dismissal (`REQ-UI-333.8`)*: Dismissing the climb sheet via top-right close button, downward drag gesture, scrim tap, or system back press SHALL dismiss the sheet and return to `RouteOnMapScreen` without clearing route selection, route bounds, or scroll position.
  9. *Preservation of System Invariants (`REQ-UI-333.9`)*: `calculateClimbBounds` bounding box logic with single-point fallback, category chip rendering, 9-language localization parity, and 100% full clean-room unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-315` (*Harmonized Visual & UX Architecture for Climb, Segment, and Route Detail Bottom Sheets via MapDetailLayout*, Sprint 2026-41.6, ATT-2860) and `REQ-UI-300` (*Dedicated Route Climb Detail View with Focused Map and Zoomed Isolated Elevation Profile*, Sprint 2026-41.3, ATT-2511).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-41.3 (`ATT-2511`) and refined in Sprint 2026-41.6 (`ATT-2860`).
3. *Root Reason for Existing Formulation*: In ATT-2860, `SegmentDetailSheet` and `RouteDetailSheet` were unified via `MapDetailLayout`, but `ClimbDetailSheet` was left with the obsolete 3-card stack and duplicated scaffolding. The user explicitly requested: "The popup for the climbs must be (alomst) similr to the popup of the segments. From my point of view, the climb popup should share some of the code form the segment (and route) popup. I.e., I think there should be a common base class...".
4. *Preservation of Core Invariants*: Bounding box calculations, UCI category chips, dismiss behavior, and 100% test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete tapping a recognized climb in `RouteOnMapScreen`,
• *When* `ClimbDetailSheet` opens,
• *Then* it is presented using `EntityDetailSheetScaffold` and `MapDetailLayout`, displaying harmonized `ClimbHeader`, `ClimbDetails`, interactive map, and scrubbable elevation profile.
• *Given* `SegmentDetailSheet`, `RouteDetailSheet`, and `ClimbDetailSheet`,
• *When* inspecting their source code and structure,
• *Then* all three leverage the common `EntityDetailSheetScaffold`.
• *Given* an athlete scrubbing the elevation profile of `ClimbDetailSheet`,
• *When* moving the scrubber,
• *Then* the elevation profile updates smoothly and synchronizes with the map marker.
• *Given* any entity detail sheet (Climb, Segment, Route),
• *When* tapping the top-right close button,
• *Then* the sheet dismisses cleanly and restores parent screen state.

**Invariants**: Bounding box calculations, UCI category colors, dismiss behavior, and 100% unit test pass rate MUST NOT be broken.

### REQ-UI-338: Climb Detail Elevation Profile Normalization to Local Climb Distance Domain [Verified]
- **Tests**: `TST-UI-298`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `Climb.kt`, `ClimbOnMapScreen.kt`, `ClimbDetailSheet.kt`
- **Rationale**: The system SHALL normalize the climb path distance coordinate domain to start at 0.0 meters when displaying an individual climb elevation profile and scrubber in `ClimbOnMapScreen` and `ClimbDetailSheet` (ATT-3105, complementing `REQ-UI-300`, `REQ-UI-315`, and `REQ-UI-333`).
- **Description**:
  1. *Path Normalization Domain (`Climb.kt`) (`REQ-UI-338.1`)*: The system SHALL provide a normalized climb path representation (`Climb.normalizedPathPoints`) wherein all `PathPoint` instances are offset by the climb's initial distance (`pathPoints.first().distance`), such that the first point has `distance = 0.0` and the final point has `distance = climb.distanceMeters` (or `last().distance - first().distance`).
  2. *Path Normalization Domain (`Climb.kt`) (`REQ-UI-338.2`)*: Latitude, longitude, altitude, and any associated telemetry or speed values SHALL remain strictly unmodified.
  3. *Path Normalization Domain (`Climb.kt`) (`REQ-UI-338.3`)*: If `pathPoints` is empty or already starts at `0.0`, the system SHALL return the points safely without mutation.
  4. *Full-Width Elevation Profile Rendering (`ClimbOnMapScreen.kt`) (`REQ-UI-338.4`)*: `ClimbOnMapScreen` SHALL supply `climb.normalizedPathPoints` as the `activeScrubPath` to `MapDetailLayout`.
  5. *Full-Width Elevation Profile Rendering (`ClimbOnMapScreen.kt`) (`REQ-UI-338.5`)*: The embedded `ElevationProfile` chart X-axis SHALL span exactly from base ($0.0\text{ m}$) to summit ($d_{\text{summit}}$), utilizing 100% of the horizontal chart width.
  6. *Full-Width Elevation Profile Rendering (`ClimbOnMapScreen.kt`) (`REQ-UI-338.6`)*: The profile SHALL NOT be compressed into a sliver at the far right edge of the chart when the climb originated from a later section of a parent route.
  7. *Interactive Scrubbing & Map Pin Synchronization (`REQ-UI-338.7`)*: When scrubbing the normalized elevation profile, `selectedDistance` ($0.0 \le s \le d_{\text{summit}}$) SHALL resolve to the corresponding geographical `PathPoint` via `TelemetryMetricUtils.findNearestPoint`.
  8. *Interactive Scrubbing & Map Pin Synchronization (`REQ-UI-338.8`)*: The active scrubbing pin on the map view SHALL accurately indicate the athlete's scrubbed location along the physical climb polyline.
  9. *Preservation of Global Route Context in Header (`REQ-UI-338.9`)*: `ClimbHeader` SHALL continue to display the global route offset (e.g. "Start at 27.4 km") via `climb.pathPoints.firstOrNull()?.distance`, preserving the parent route orientation.
  10. *Preservation of Global Route Context in Header (`REQ-UI-338.10`)*: Global route profiles rendered in `RouteOnMapScreen` SHALL remain unaffected.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Complements `REQ-UI-300` (*Climb Detail Sheet Visual Contract*), `REQ-UI-315` (*Harmonized Route & Climb Detail HUD*), and `REQ-UI-333` (*EntityDetailSheetScaffold Architecture*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.6 (`ATT-3053`). In ATT-3053, `ClimbOnMapScreen` and `ClimbDetailSheet` migrated to `MapDetailLayout` to harmonize with `SegmentOnMapScreen`. However, unlike segments (which are standalone tracks starting at 0m), climbs detected from routes carry route cumulative distances (e.g. 27.38 km to 28.10 km). `MapDetailLayout` assumes `activeScrubPath` starts at 0, resulting in the elevation profile being squished into the final 3% of the chart width.
3. *Root Reason for Existing Formulation*: Historical standalone canvas (`ClimbDetailElevationProfile`) explicitly normalized distances via `(p.distance - startDist) / totalDist`. This normalization was omitted during the `MapDetailLayout` transition.
4. *Preservation of Core Invariants*: Header route offset indicator, map polyline bounds, and live tracking calculations in `LiveClimbsRepository` are preserved without regressions.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete inspecting a 722 m climb located at km 27.38 of a 28.10 km route,
• *When* `ClimbDetailSheet` or `ClimbOnMapScreen` is displayed,
• *Then* the elevation profile chart spans from 0 m to 722 m across 100% of the chart width.
• *Given* an athlete scrubbing their finger across the climb elevation profile,
• *When* the scrub distance changes from 0 to 722 m,
• *Then* the scrub marker on the map smoothly follows the climb polyline from start to summit.
• *Given* a climb with non-zero start distance on a route,
• *When* `ClimbHeader` renders,
• *Then* the "Start at 27.4 km" badge remains visible and accurate.

**Invariants**: Zero coordinate distortion invariant, full chart width coverage invariant, header route offset invariant, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-347: Canonical Route Preview Polyline Styling & Selection State Decoupling for RoutesScreen and RouteDetailSheet [Verified]
- **Tests**: `TST-UI-307`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RoutesScreen.kt`, `RouteDetailSheet.kt`, `RoutesViewModel.kt`
- **Rationale**: The system SHALL decouple route map preview rendering in `RoutesScreen.kt` and `RouteDetailSheet.kt` from unconditional active navigation styling, rendering route polylines according to their actual selection status (`RouteSummary.isSelected`) and active navigation state (`activeNavigatedRouteId`), ensuring that toggling route selection provides immediate dynamic visual feedback on the map preview (ATT-3172, amending `REQ-MAP-040` clause 5).
- **Description**:
  1. *RoutesViewModel Active Route Exposure (`RoutesViewModel.kt`) (`REQ-UI-347.1`)*: `RoutesViewModel` SHALL expose observable UI state.
  2. *Dynamic Route State Propagation (`RoutesScreen.kt`) (`REQ-UI-347.2`)*: `RoutesScreen` SHALL observe `viewModel.activeNavigatedRouteId`.
  3. *Dynamic Route State Propagation (`RoutesScreen.kt`) (`REQ-UI-347.3`)*: In the route preview branch, `selectedRoute.toMapRoute()` SHALL receive `isActiveNavigation = (selectedRoute.summary.id == activeNavigatedRouteId)`. When not actively navigated, `selectedRoute.toMapRoute()` reflects `selectedRoute.summary.isSelected`. When `onToggleSelection` is invoked, `viewModel.toggleRouteSelection(selectedRoute.summary.id, isSelected)` mutates SQLite state, causing `selectedRoute.summary.isSelected` to update and dynamically re-render the polyline.
  4. *Decoupled Route Inspection in RouteDetailSheet (`RouteDetailSheet.kt`) (`REQ-UI-347.4`)*: `RouteDetailSheet` SHALL accept optional `isActiveNavigation: Boolean = false` and `onToggleSelection: ((Boolean) -> Unit)? = null` parameters (defaulting to `false` and no-op).
  5. *Decoupled Route Inspection in RouteDetailSheet (`RouteDetailSheet.kt`) (`REQ-UI-347.5`)*: `RouteOnMapScreen` SHALL be invoked with `routeWithPath.toMapRoute(isActiveNavigation = isActiveNavigation)`, eliminating hardcoded `isActiveNavigation = true` and accurately reflecting `routeWithPath.summary.isSelected`. When `isActiveNavigation == true`: Color = `TTColor.RouteActiveNavigation` (0xFF1E88E5), Width = 26f, Pattern = `null` (solid ribbon). When `isActiveNavigation == false && isSelected == true`: Color = `TTColor.RouteSelected` (0xFF1565C0), Width = 10f, Pattern = `Dash(15f)`, `Gap(15f)`. When `isActiveNavigation == false && isSelected == false`: Color = `TTColor.RouteUnselected` (0xFF90CAF9), Width = 6f, Pattern = `Dash(15f)`, `Gap(15f)`. Active turn-by-turn workout navigation styling (`REQ-MAP-040`) remains fully intact. Stacking z-index order (`ROUTE_BASE_Z_INDEX < ROUTE_ACTIVE_BASE_Z_INDEX < CLIMB_Z_INDEX < SEGMENT_Z_INDEX < USER_LOCATION_Z_INDEX`) remains preserved.
  6. *Preservation of System Invariants (`REQ-UI-347.6`)*: Clean-room unit test suite pass rate MUST remain 100%.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-040` (*High-Glanceability Route Polyline Scaling and Solid Line Rendering for Actively Navigated Route*, ATT-2940), specifically clause 5.
2. *Historical Origin & Commit Trace*: Sprint 2026-41.6 (`ATT-2940`, commit `a1dc652e`).
3. *Root Reason for Existing Formulation*: In ATT-2940, the developer intended to highlight the inspected route on `RoutesScreen` and `RouteDetailSheet` so it would stand out. However, hardcoding `isActiveNavigation = true` conflated passive inspection with active workout navigation, permanently rendering 26f solid blue and masking `summary.isSelected` changes.
4. *Preservation of Core Invariants*: Active turn-by-turn navigation styling during workouts, 3-tier polyline resolution, z-index layering, and 100% clean-room test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `RoutesScreen` previewing a route with `isSelected = false` and not actively navigating,
• *When* `RouteOnMapScreen` renders,
• *Then* the polyline color is `TTColor.RouteUnselected`, width is `6f`, and pattern is dashed.
• *Given* `RoutesScreen` previewing a route,
• *When* the athlete toggles the switch in `RouteSummaryHeader` from off to on,
• *Then* the polyline dynamically updates to `TTColor.RouteSelected`, width `10f`, and pattern dashed.
• *Given* an active workout with a route actively navigated (`activeNavigatedRouteId == route.id`),
• *When* inspected in `RoutesScreen`,
• *Then* the polyline renders with `TTColor.RouteActiveNavigation`, width `26f`, and solid pattern (`pattern == null`).
• *Given* `RouteDetailSheet` invoked on a passive route,
• *When* composed,
• *Then* `routeWithPath.toMapRoute(isActiveNavigation = false)` renders according to `routeWithPath.summary.isSelected`.

**Invariants**: 3-tier styling, active workout navigation rendering, z-index hierarchy, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-350: Edge-to-Edge System Navigation Bar Inset Padding for Post-Workout Alert Snackbars and Action Controls [Verified]
- **Tests**: `TST-UI-310`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutSummariesTabbedScreen.kt`, `WorkoutSummariesListFragment.kt`, `RoutesScreen.kt`
- **Rationale**: The system SHALL guarantee that in-app snackbars and interactive action buttons displayed on aftermath and management screens render cleanly above the Android system navigation bar / gesture navigation handle without visual occlusion or tap interference (ATT-3167, refining `REQ-CON-007` and ASPICE Governance Rule 35).
- **Description**:
  1. *Navigation Bar Inset Padding on SnackbarHost (`REQ-UI-350.1`)*: In `WorkoutSummariesTabbedScreen.kt`, the `SnackbarHost` composable SHALL configure `modifier = Modifier.navigationBarsPadding()`.
  2. *Navigation Bar Inset Padding on SnackbarHost (`REQ-UI-350.2`)*: In `WorkoutSummariesListFragment.kt` and `RoutesScreen.kt`, the `SnackbarHost` composables SHALL also configure `modifier = Modifier.navigationBarsPadding()`.
  3. *Unobstructed Action Target (`REQ-UI-350.3`)*: The snackbar container and its action button (`[Zu Sensoren]` / `[View Sensors]`) SHALL be positioned fully above the OS navigation inset boundary across all display configurations (gesture navigation bar, 3-button navigation bar, landscape/portrait rotations).
  4. *Preservation of Edge-to-Edge Drawing (`REQ-UI-350.4`)*: The root `Scaffold` SHALL retain `contentWindowInsets = WindowInsets(0.dp)` to prevent unwanted double-padding or layout disruption of inner map views and list containers.
  5. *Preservation of System Invariants (`REQ-UI-350.5`)*: Dual-channel post-workout low battery alerting (`REQ-CON-007`), critical battery threshold ($\\le 20\\%$), action click navigation (`drawer_my_sensors`), and 100% test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Refines `REQ-CON-007` (*Modernized Post-Workout Low Sensor Battery Alerting (In-App Snackbar & System Notification)*, Sprint 2026-40.16, ATT-2192).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.9, Ticket ATT-3167, Epic ATT-355 (*Good and consistent UI*).
3. *Root Reason for Existing Formulation*: When converting the post-workout modal dialog to a Material 3 snackbar in ATT-2192, `contentWindowInsets = WindowInsets(0.dp)` was set on the `Scaffold` to keep the workout summary map and tab headers edge-to-edge. However, `SnackbarHost` was left unpadded, causing the snackbar to render flush against the bottom edge beneath the OS navigation bar.
4. *Preservation of Core Invariants*: Dual-channel alerts (system notification + in-app snackbar), sticky alert consumption via `WorkoutNavigationEvents`, navigation to sensor management, and 100% test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout that completed with a sensor battery $\\le 20\\%$,
• *When* `WorkoutSummariesTabbedScreen` is displayed on a device with gesture navigation or 3-button navigation,
• *Then* the low battery snackbar floats completely above the navigation bar / gesture handle with zero visual occlusion.
• *Given* the low battery snackbar displayed on `WorkoutSummariesTabbedScreen`,
• *When* the user taps `[Zu Sensoren]`,
• *Then* the action button responds cleanly and navigates to "Meine Sensoren" without intercept or interference from OS gesture navigation.
• *Given* `WorkoutSummariesTabbedScreen` composed on a device,
• *When* inspecting the `SnackbarHost` hierarchy,
• *Then* `Modifier.navigationBarsPadding()` is applied to the host.

**Invariants**: Edge-to-edge map canvas, low battery threshold ($\\le 20\\%$), non-blocking navigation, and 100% clean-room test pass rate MUST NOT be broken.

---

## 3. Sensors, Devices, ANT+/BLE Dialogs & Settings Flows
*Sensor discovery, filtering, disconnection lifecycle, ANT+ dialogs, and settings relocation.*

### REQ-UI-283: Equipment Sensor Matrix and Configuration Dialog: Sport-Specific Sensor Precedence Ordering [Verified]
- **Tests**: `TST-UI-243`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EquipmentSensorOrdering.kt`, `EquipmentSensorMatrixScreen.kt`, `EditEquipmentDialog.kt`, `EquipmentViewModel.kt`, `DevicesDatabaseManager.java`
- **Rationale**: The system SHALL order sensor columns in the Equipment Sensor Matrix (`EquipmentSensorMatrixScreen.kt`) and sensor selection items in the Equipment Configuration Dialog (`EditEquipmentDialog.kt`) by sport-specific telemetry domain priority first, followed by shared/generic sensors, with standardized case-insensitive alphabetical tie-breaking (ATT-2464).
- **Description**:
  1. *Centralized Comparator Utility (`EquipmentSensorOrdering`) (`REQ-UI-283.1`)*: Primary tier (Cycling-specific sensors): `BIKE_POWER` (Priority 10), `BIKE_SPEED_AND_CADENCE` (Priority 20), `BIKE_SPEED` (Priority 30), `BIKE_CADENCE` (Priority 40), other bike sensors (Priority 50). Secondary tier (Shared / Generic sensors): `HRM` (Priority 100), `ENVIRONMENT` (Priority 110), other shared sensors (Priority 120). Tertiary tier (Unknown / other sensors): Priority 200. Tie-breaking: Case-insensitive alphabetical by `name` (`String.CASE_INSENSITIVE_ORDER`), then by sensor `id` ascending. Primary tier (Running-specific sensors): `RUN_SPEED` (Footpod / Run speed & distance, Priority 10), other run sensors (Priority 20). Secondary tier (Shared / Generic sensors): `HRM` (Priority 100), `ENVIRONMENT` (Priority 110), other shared sensors (Priority 120). Tertiary tier (Unknown / other sensors): Priority 200. Tie-breaking: Case-insensitive alphabetical by `name` (`String.CASE_INSENSITIVE_ORDER`), then by sensor `id` ascending: The system SHALL centralize sensor comparator logic in `EquipmentSensorOrdering` ensuring identical ordering across ViewModel, database queries, and UI components.
  2. *Centralized Comparator Utility (`EquipmentSensorOrdering`) (`REQ-UI-283.2`)*: The comparator SHALL safely handle `null` sensor references or sensors with `deviceType == null` by placing them in the lowest priority tier (Rank 200).
  3. *Database Query Integration (`DevicesDatabaseManager.java`) (`REQ-UI-283.3`)*: `DevicesDatabaseManager.getSensorsForSportType(BSportType sportType)` SHALL return sensor lists deterministically sorted using `EquipmentSensorOrdering` for the requested sport.
  4. *ViewModel Reactive State (`EquipmentViewModel.kt`) (`REQ-UI-283.4`)*: `EquipmentViewModel._bikeSensors` and `bikeSensorsList` SHALL emit bike sensors sorted by `EquipmentSensorOrdering` for `BSportType.BIKE`.
  5. *ViewModel Reactive State (`EquipmentViewModel.kt`) (`REQ-UI-283.5`)*: `EquipmentViewModel._shoeSensors` and `runSensorsList` SHALL emit shoe sensors sorted by `EquipmentSensorOrdering` for `BSportType.RUN`.
  6. *UI Presentation Consistency (`EquipmentSensorMatrixScreen.kt` & `EditEquipmentDialog.kt`) (`REQ-UI-283.6`)*: `EquipmentSensorMatrixScreen.kt` Table 1 (Bikes) and Table 2 (Shoes) column headers SHALL be displayed in prioritized order.
  7. *UI Presentation Consistency (`EquipmentSensorMatrixScreen.kt` & `EditEquipmentDialog.kt`) (`REQ-UI-283.7`)*: The fallback path using raw `sensors` SHALL also apply `EquipmentSensorOrdering`.
  8. *UI Presentation Consistency (`EquipmentSensorMatrixScreen.kt` & `EditEquipmentDialog.kt`) (`REQ-UI-283.8`)*: In `EditEquipmentDialog.kt`, `compatibleSensors` displayed in `MultiSelectSensorSpinner` SHALL be sorted using `EquipmentSensorOrdering` based on whether the equipment is a bike (`item.frameType > 0`) or shoe.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Refines and amends `REQ-UI-256` (*Equipment Management: Fleet-Wide Equipment-to-Sensor Mapping Matrix with Checkboxes for Bikes and Shoes*).
2. *Historical Origin & Commit Trace*: Tickets `ATT-2126` and `ATT-2382` (Sprint `2026-40.16`).
3. *Root Reason for Existing Formulation*: ATT-2382 partitioned the matrix into separate tables and filtered sensors by sport compatibility, but retained SQLite's default `NAME COLLATE NOCASE ASC` order without sport telemetry domain priority.
4. *Preservation of Core Invariants*: 1-tap checkbox persistence, bidirectional synchronization (`REQ-UI-257`), independent horizontal scroll states for Bikes and Shoes tables, and 100% clean-room test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* paired sensors including "Garmin HRM-Dual" (HRM), "Stages Power" (BIKE_POWER), "Wahoo SPEED" (BIKE_SPEED), and "Garmin Tempe" (ENVIRONMENT),
• *When* viewing the Bikes table in `EquipmentSensorMatrixScreen`,
• *Then* columns SHALL be ordered: "Stages Power", "Wahoo SPEED", "Garmin HRM-Dual", "Garmin Tempe".
• *Given* paired sensors including "Garmin HRM-Dual" (HRM), "Stryd Footpod" (RUN_SPEED), and "Garmin Tempe" (ENVIRONMENT),
• *When* viewing the Shoes table in `EquipmentSensorMatrixScreen`,
• *Then* columns SHALL be ordered: "Stryd Footpod", "Garmin HRM-Dual", "Garmin Tempe".
• *Given* multiple bike power meters (e.g. "Stages L", "4iiii Precision"),
• *When* ordering bike sensors,
• *Then* power meters SHALL appear before speed/cadence/shared sensors, sorted alphabetically: "4iiii Precision" before "Stages L".
• *Given* opening `EditEquipmentDialog` for a bike or shoe,
• *When* expanding the sensor selection spinner,
• *Then* available sensors SHALL appear in the same prioritized order.

**Invariants**: 1-tap checkbox persistence, bidirectional synchronization (`REQ-UI-257`), independent horizontal scroll states, and 100% test pass rate MUST NOT be broken.

### REQ-UI-284: Sensors View Sport-Specific Equipment Matrix Tabs, Visual Link Indicators & Equipment Tabs Consolidation [Verified]
- **Tests**: `TST-UI-244`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DevicesTabbedScreen.kt`, `EquipmentTabsScreen.kt`, `EquipmentSensorMatrixScreen.kt`, `strings_devices.xml` (all 9 locales)
- **Rationale**: The system SHALL relocate equipment-to-sensor mapping matrices into the Sensors view (`DevicesTabbedScreen.kt`) as two dedicated tabs at the very right, host isolated sport-specific matrix tables for Bikes and Shoes, display visual link indicators on matrix tabs, support horizontal scrolling without tab label clipping, streamline `EquipmentTabsScreen.kt` to two tabs, and enforce 100% 9-language localization parity (ATT-2465, ATT-3314).
- **Description**:
  1. *Sensors View 5-Tab Architecture (`DevicesTabbedScreen.kt`) (`REQ-UI-284.1`)*: `DevicesTabbedScreen.kt` SHALL provide a 5-tab structure: Tab 0 Available (`@string/devices_tab_available`), Tab 1 Paired (`@string/devices_tab_paired`), Tab 2 All Known (`@string/devices_tab_known`), Tab 3 Bikes Matrix (`@string/devices_tab_bikes`, "Räder" / "Bikes"), and Tab 4 Shoes Matrix (`@string/devices_tab_shoes`, "Schuhe" / "Shoes").
  2. *Sensors View 5-Tab Architecture (`DevicesTabbedScreen.kt`) (`REQ-UI-284.2`)*: Tab 3 (Bikes Matrix) and Tab 4 (Shoes Matrix) SHALL incorporate a visual link/chain symbol (`Icons.Default.Link`) as a leading icon next to the localized title text inside the `Tab` composable's `text` slot (composed via horizontal `Row` containing a 16.dp `Icons.Default.Link`, 6.dp `Spacer`, and `Text(title)`), visually indicating that these tabs configure sensor-to-equipment assignment matrices rather than static inventory lists, while preserving standard 48.dp tab row height and alignment across all screen densities (`LocalContentColor.current` reactive tinting) (ATT-3314).
  3. *Sensors View 5-Tab Architecture (`DevicesTabbedScreen.kt`) (`REQ-UI-284.3`)*: The tab row SHALL use `PrimaryScrollableTabRow`, ensuring smooth horizontal scrollability without label clipping, truncation, or awkward line wrapping across screen sizes and locales.
  4. *Sensors View 5-Tab Architecture (`DevicesTabbedScreen.kt`) (`REQ-UI-284.4`)*: `DevicesTabbedScreen` SHALL accept or resolve `EquipmentViewModel: EquipmentViewModel = viewModel()`, observing reactive state flows `bikes`, `shoes`, `bikeSensors`, and `shoeSensors`.
  5. *Sport-Specific Equipment-Sensor Matrix Tabs (`REQ-UI-284.5`)*: Tab 3 (Bikes) SHALL display strictly the Bikes Equipment-to-Sensor Matrix table: sticky left column (`STICKY_COLUMN_WIDTH = 184.dp`) rendering bike icon, name, and retirement status; horizontally scrollable columns rendering bike-compatible and shared sensors (`BSportType.BIKE`) ordered by domain precedence (`REQ-UI-283`); independent horizontal scroll state (`bikesHorizontalScrollState`); 1-tap Material 3 Checkbox persistence via `EquipmentViewModel.setSensorLink`; redundant in-tab section header is omitted.
  6. *Sport-Specific Equipment-Sensor Matrix Tabs (`REQ-UI-284.6`)*: Tab 4 (Shoes) SHALL display strictly the Shoes Equipment-to-Sensor Matrix table: sticky left column (`STICKY_COLUMN_WIDTH = 184.dp`) rendering shoe icon, name, and retirement status; horizontally scrollable columns rendering run-compatible and shared sensors (`BSportType.RUN`) ordered by domain precedence (`REQ-UI-283`); independent horizontal scroll state (`shoesHorizontalScrollState`); 1-tap Material 3 Checkbox persistence via `EquipmentViewModel.setSensorLink`; redundant in-tab section header is omitted.
  7. *Sport-Specific Equipment-Sensor Matrix Tabs (`REQ-UI-284.7`)*: Both matrix tabs SHALL participate in the collapsing top app bar nested scroll connection (`connection`).
  8. *Equipment View Streamlining (`EquipmentTabsScreen.kt`) (`REQ-UI-284.8`)*: `EquipmentTabsScreen.kt` SHALL revert to a clean 2-tab structure: Tab 0 Bikes (`@string/equipment_type_bike`) and Tab 1 Shoes (`@string/equipment_type_shoe`).
  9. *Equipment View Streamlining (`EquipmentTabsScreen.kt`) (`REQ-UI-284.9`)*: The redundant 3rd tab ("Sensor-Matrix") SHALL be removed.
  10. *Equipment View Streamlining (`EquipmentTabsScreen.kt`) (`REQ-UI-284.10`)*: The floating action button (FAB) for adding new equipment SHALL be rendered for both tabs without conditional suppression.
  11. *100% 9-Language Localization Parity (`REQ-UI-284.11`)*: String resources `devices_tab_bikes` and `devices_tab_shoes` SHALL be defined across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Refines and amends `REQ-UI-256` (*Equipment Management: Fleet-Wide Equipment-to-Sensor Mapping Matrix with Checkboxes for Bikes and Shoes*).
2. *Historical Origin & Commit Trace*: Tickets `ATT-2126` (commit `fc10ad81`), `ATT-2382` (Sprint `2026-40.16`), `ATT-2465` (Sprint `2026-41.2`), and `ATT-3314` (Sprint `2026-42.1`).
3. *Root Reason for Existing Formulation*: ATT-2465 moved the matrix into `DevicesTabbedScreen` as tabs 3 and 4 with text-only titles. Sprint 2026-41.10 user feedback (ATT-3166) identified that text-only labels "Räder" and "Schuhe" cause cognitive ambiguity with equipment inventory tabs; adding `Icons.Default.Link` clarifies their assignment matrix role.
4. *Preservation of Core Invariants*: 1-tap checkbox persistence, bidirectional synchronization (`REQ-UI-257`), sticky columns (`REQ-UI-263`), sport-specific sensor precedence (`REQ-UI-283`), uniform 48.dp tab height, independent horizontal scroll states, and 100% clean-room test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete opening the Sensors view (`DevicesTabbedScreen`),
• *When* inspecting the tab bar,
• *Then* 5 tabs SHALL be displayed in order: "Verbunden", "Gekoppelt", "Bekannt", "Räder", "Schuhe", with Tab 3 ("Räder") and Tab 4 ("Schuhe") displaying leading `Icons.Default.Link` icons.
• *Given* the athlete navigates to Tab 3 ("Räder") in `DevicesTabbedScreen`,
• *When* the tab content renders,
• *Then* strictly the Bikes matrix table SHALL be displayed with sticky bike name column and horizontally scrollable bike/shared sensors.
• *Given* the athlete navigates to Tab 4 ("Schuhe") in `DevicesTabbedScreen`,
• *When* the tab content renders,
• *Then* strictly the Shoes matrix table SHALL be displayed with sticky shoe name column and horizontally scrollable run/shared sensors.
• *Given* the athlete scrolls sensor columns horizontally in Tab 3 ("Räder"),
• *When* switching to Tab 4 ("Schuhe"),
• *Then* the horizontal scroll state of the Shoes table SHALL remain completely independent.
• *Given* an unlinked checkbox in either matrix tab,
• *When* tapped,
• *Then* the checkbox immediately toggles to checked, updating SQLite table `LINKS`, and reactively synchronizing with `EditEquipmentDialog`.
• *Given* the athlete opens the Equipment view (`EquipmentTabsScreen`),
• *When* inspecting the screen,
• *Then* only 2 tabs SHALL be present ("Räder" and "Schuhe"), and the FAB for adding equipment SHALL be active on both tabs.
• *Given* all 5 tabs in `DevicesTabbedScreen`,
• *When* measuring layout metrics,
• *Then* all tabs SHALL maintain uniform 48.dp height and aligned text baselines.
• *Given* all 9 supported locales,
• *When* running `TranslationParityTest`,
• *Then* zero missing entries and zero format specifier mismatches SHALL occur.

**Invariants**: 1-tap checkbox persistence, bidirectional synchronization, independent horizontal scroll states, 48.dp tab row ergonomics, and 100% test pass rate MUST NOT be broken.

### REQ-UI-286: ResearchButton Jetpack Compose Vector Resilience & Universal Resource Fallback [Verified]
- **Tests**: `TST-UI-246`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ResearchButton.kt`, `res/drawable/research_icon.xml`, `strings.xml`
- **Rationale**: The system SHALL guarantee runtime immunity against `Resources$NotFoundException` when rendering `ResearchButton` and ensure universal fallback resolution for research icon assets across all device configurations and screen densities (ATT-2619).
- **Description**:
  1. *Jetpack Compose Vector Modernization (`ResearchButton.kt`) (`REQ-UI-286.1`)*: `ResearchButton.kt` SHALL render its icon using `Icons.Default.Refresh` (`ImageVector`) directly within Compose code, eliminating runtime Android resource lookups via `Resources.getValue()` / `painterResource()` and preventing `Resources$NotFoundException` crashes on non-standard device densities or split-APK configurations.
  2. *Jetpack Compose Vector Modernization (`ResearchButton.kt`) (`REQ-UI-286.2`)*: `Icon` SHALL supply `contentDescription = stringResource(id = R.string.research)` to provide accessible screen reader labels.
  3. *State & Visual Parity (`REQ-UI-286.3`)*: `ResearchButton` SHALL preserve 48dp dimension (`Modifier.size(48.dp)`).
  4. *State & Visual Parity (`REQ-UI-286.4`)*: The icon tint SHALL evaluate to `MaterialTheme.colorScheme.primary` when `isEnabled == true`, and `Color.Gray.copy(alpha = 0.4f)` when `isEnabled == false`.
  5. *State & Visual Parity (`REQ-UI-286.5`)*: Click interactions SHALL remain bound to `Modifier.clickable(enabled = isEnabled, onClick = onClick)`.
  6. *State & Visual Parity (`REQ-UI-286.6`)*: Text label SHALL display `stringResource(id = R.string.research)` with `MaterialTheme.typography.labelMedium`.
  7. *Universal Resource Fallback (`res/drawable/research_icon.xml`) (`REQ-UI-286.7`)*: The system SHALL provide a vector drawable `app/src/main/res/drawable/research_icon.xml` in the root `drawable/` directory. This ensures that non-Compose Android system callers (e.g. `TrainingApplication.java` notification action builders referencing `R.drawable.research_icon`) resolve the drawable safely without throwing `Resources$NotFoundException` across all device form factors and screen densities.
  8. *9-Language Localization Parity (`REQ-UI-286.8`)*: String resource `research` SHALL be verified with 100% parity across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-286`), targeting `ResearchButton.kt` and `res/drawable/research_icon.xml`.
2. *Historical Origin & Commit Trace*: Hotfix release `V4.9.38.3` addressing production crash `ATT-2619` (`Issue 355c60b8489f67ef630dc85e12708945`).
3. *Root Reason for Existing Formulation*: `ResearchButton.kt` previously loaded `R.drawable.research_icon` through `painterResource()`. Because `research_icon.png` was only present in density-specific folders without a default `res/drawable/` fallback, runtime resolution threw `Resources$NotFoundException` on certain device density configurations.
4. *Preservation of Core Invariants*: 48dp sizing, primary/disabled tinting, click handling, and 9-language translation parity are 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete on the tracking control screen (`ControlTrackingScreen`),
• *When* `ResearchButton` composable is composed under any display density or split APK configuration,
• *Then* `ResearchButton` SHALL render `Icons.Default.Refresh` without throwing `Resources$NotFoundException`.
• *Given* `ResearchButton` with `isEnabled == true`,
• *When* rendered,
• *Then* the icon tint SHALL evaluate to `MaterialTheme.colorScheme.primary` and the button SHALL respond to tap gestures.
• *Given* `ResearchButton` with `isEnabled == false`,
• *When* rendered,
• *Then* the icon tint SHALL evaluate to `Color.Gray.copy(alpha = 0.4f)` and tap gestures SHALL be disabled.
• *Given* any Android caller resolving `R.drawable.research_icon` via `context.getDrawable(R.drawable.research_icon)`,
• *Then* the resource SHALL resolve to a non-null Drawable without throwing `Resources$NotFoundException`.

**Invariants**: Tracking control layout, sensor pairing triggers, and 9-language localization parity MUST NOT be broken.

### REQ-UI-288: Equipment Sensor Matrix Bike and Shoe Icon Tint Unification [Verified]
- **Tests**: `TST-UI-248`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EquipmentSensorMatrixScreen.kt`
- **Rationale**: The system SHALL unify active equipment icon tinting across all equipment categories in the equipment sensor matrix to MaterialTheme.colorScheme.primary while preserving MaterialTheme.colorScheme.outline for retired equipment (ATT-2630).
- **Description**:
  1. *Icon Tint Unification (`EquipmentSensorMatrixScreen.kt`) (`REQ-UI-288.1`)*: In `MatrixEquipmentRow`, the leading icon tint SHALL evaluate to `MaterialTheme.colorScheme.outline` when `item.isRetired == true`.
  2. *Icon Tint Unification (`EquipmentSensorMatrixScreen.kt`) (`REQ-UI-288.2`)*: When `item.isRetired == false`, the leading icon tint SHALL evaluate to `MaterialTheme.colorScheme.primary` for both bikes (`isBike == true`) and shoes (`isBike == false`).
  3. *Icon Tint Unification (`EquipmentSensorMatrixScreen.kt`) (`REQ-UI-288.3`)*: `MaterialTheme.colorScheme.secondary` SHALL NOT be used for active equipment icon tinting in `MatrixEquipmentRow`.
  4. *Asset & Header Parity (`REQ-UI-288.4`)*: The vector assets `ic_equipment_bike` and `ic_equipment_shoe` SHALL continue to distinguish bike and shoe categories.
  5. *Asset & Header Parity (`REQ-UI-288.5`)*: `MatrixSectionHeader` SHALL preserve `MaterialTheme.colorScheme.primary` tinting for both bike and shoe headers.
  6. *Material 3 Theme Consistency (`REQ-UI-288.6`)*: Icon sizing (`22.dp`), row height (`56.dp`), sticky column width (`184.dp`), and subtle divider colors SHALL remain strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Refines Clause 4 of `REQ-UI-263` (*Equipment Sensor Matrix Table Layout, Column Continuity, and Information Density Optimization*) and integrates with `REQ-UI-284` (*Sensors View Sport-Specific Equipment Matrix Tabs & Equipment Tabs Consolidation*), targeting `EquipmentSensorMatrixScreen.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-2630`, Sprint `2026-41.2`, target release `V4.9.39`, Epic `ATT-355` (*[Epic] Good and consistent UI*).
3. *Root Reason for Existing Formulation*: When the matrix was originally a single combined table in `ATT-2126`, `secondary` was applied to shoes to visually contrast against bikes. In isolated tabs (`REQ-UI-284`) and adjacent to `MatrixSectionHeader` (which uses `primary` for both), this resulted in jarring, inconsistent tinting.
4. *Preservation of Core Invariants*: Vector drawables remain distinct (`ic_equipment_bike` for bikes, `ic_equipment_shoe` for shoes), retired items preserve `outline` tinting, 1-tap checkbox persistence and bidirectional synchronization (`REQ-UI-257`) remain 100% intact, and 100% full-suite test pass rate MUST NOT be broken.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active (non-retired) bike item rendered in `MatrixEquipmentRow`,
• *When* the row composable resolves its icon tint,
• *Then* the tint SHALL evaluate to `MaterialTheme.colorScheme.primary`.
• *Given* an active (non-retired) shoe item rendered in `MatrixEquipmentRow`,
• *When* the row composable resolves its icon tint,
• *Then* the tint SHALL evaluate to `MaterialTheme.colorScheme.primary` (matching active bikes).
• *Given* a retired equipment item (either bike or shoe, `item.isRetired == true`),
• *When* the row composable resolves its icon tint,
• *Then* the tint SHALL evaluate to `MaterialTheme.colorScheme.outline`.
• *Given* the athlete switching between Tab 3 ("Räder") and Tab 4 ("Schuhe") in `DevicesTabbedScreen`,
• *When* observing the section header and equipment rows,
• *Then* both views SHALL present uniform `primary` chromatic accenting for active items.

**Invariants**: Vector drawables, retired outline styling, 1-tap checkbox persistence (`REQ-UI-257`), and 100% full-suite test pass rate MUST NOT be broken.

### REQ-UI-291: Sensors View Device Inventory Preservation During Active Pairing Scanning [Verified]
- **Tests**: `TST-UI-251`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DevicesTabbedScreen.kt`, `DevicesTabbedViewModel.kt`, `DeviceListScreen.kt`
- **Rationale**: The system SHALL preserve the complete multi-sensor inventory across all Sensors screen tabs ("Verbunden", "Gekoppelt", "Bekannt", "Fahrräder", "Schuhe") during sensor pairing discovery, decouple the hardware wireless discovery target from the UI tab filter specifications, and communicate the active scanning target in the Available tab header (ATT-2626).
- **Description**:
  1. *Unrestrictive Tab Filter Specifications (`REQ-UI-291.1`)*: During active sensor pairing discovery, the Sensors screen tabs (`DeviceFilterSpec`s for `CONNECTED`, `PAIRED`, `ALL_KNOWN`) SHALL retain `deviceType = DeviceType.ALL` and `protocol = Protocol.ALL`, ensuring all existing, connected, paired, and known sensors across all device types and protocols remain visible.
  2. *Unrestrictive Tab Filter Specifications (`REQ-UI-291.2`)*: Initiating a pairing scan SHALL NOT mutate `UiState.DisplayingTabs` to a restrictive `deviceType`.
  3. *Unrestrictive Tab Filter Specifications (`REQ-UI-291.3`)*: The screen header title SHALL remain "Sensoren" (`R.string.devices_all_sensors`), preserving unified screen context.
  4. *Decoupled Hardware Pairing Scan Dispatch (`DevicesTabbedViewModel.kt`) (`REQ-UI-291.4`)*: `DevicesTabbedViewModel` SHALL provide a decoupled pairing scan initiation method `startPairingScan(protocol: Protocol, deviceType: DeviceType)`.
  5. *Decoupled Hardware Pairing Scan Dispatch (`DevicesTabbedViewModel.kt`) (`REQ-UI-291.5`)*: When a pairing scan is initiated, `DevicesTabbedViewModel` SHALL dispatch targeted background wireless discovery via `banalServiceRepository.startSearchingForNewDevices(protocol, deviceType)`.
  6. *Decoupled Hardware Pairing Scan Dispatch (`DevicesTabbedViewModel.kt`) (`REQ-UI-291.6`)*: `DevicesTabbedViewModel` SHALL maintain and expose the active scanning target (observable UI state and observable UI state).
  7. *Decoupled Hardware Pairing Scan Dispatch (`DevicesTabbedViewModel.kt`) (`REQ-UI-291.7`)*: When scanning is stopped (`stopSearching()`), the active scanning target SHALL reset to `null`.
  8. *Context-Aware Searching Header Presentation (`DeviceListScreen.kt`) (`REQ-UI-291.8`)*: In the "Verbunden" (Available) tab, when `isSearchingForNewDevices == true`, `SearchingHeader` SHALL display the targeted protocol name and device type name currently being scanned for (`devices_searchingForDevice`, e.g. "Suche nach Bluetooth LE Herzfrequenz Sensoren" / "Searching for Bluetooth LE Heart Rate devices").
  9. *Context-Aware Searching Header Presentation (`DeviceListScreen.kt`) (`REQ-UI-291.9`)*: If no specific pairing target is active (e.g. general search), it SHALL fall back gracefully to the tab filter spec names.
  10. *Context-Aware Searching Header Presentation (`DeviceListScreen.kt`) (`REQ-UI-291.10`)*: The device list under `SearchingHeader` SHALL render all discovered and available devices without restrictive type filtering. Zero new string resources required (reuses existing 100% localized `devices_searchingForDevice` format string across all 9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT).
  11. *Preserved Invariants & Localization (`REQ-UI-291.11`)*: SavedStateHandle crash resilience (`REQ-STB-011`) and process death recovery MUST remain fully preserved.
  12. *Preserved Invariants & Localization (`REQ-UI-291.12`)*: Low-level GATT/ANT+ device discovery (`NEW_DEVICE_FOUND_INTENT`) ingestion into `DeviceDataRepository` MUST remain unbroken.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-STB-011` (*Dynamic Pairing Filter Configuration in DevicesTabbedViewModel*) and `REQ-UI-278` (*Pairing Triggers Relocation to Sensor Management*).
2. *Historical Origin & Commit Trace*: Commit `d4b2e864b7` (SCRUM-37) coupled UI tab filtering with scanner starting. Commit `761d72c1` (ATT-2189) reused `updateFilters` during pairing FAB initiation.
3. *Root Reason for Existing Formulation*: `updateFilters` was designed when device tabs were opened for a single dedicated device type. In the unified Sensors screen, however, an athlete expects to see their entire sensor inventory without having existing sensors hidden during pairing.
4. *Preservation of Core Invariants*: Profile-targeted scanning (`startSearchingForNewDevices(protocol, deviceType)`), device discovery broadcast processing, and full clean-room unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete in "Meine Sensoren" (`DevicesTabbedScreen`) with paired sensors (e.g. ANT+ HRM, BLE Power Meter),
• *When* tapping '+' FAB and selecting Bluetooth LE and Heart Rate,
• *Then* `banalServiceRepository.startSearchingForNewDevices` SHALL be invoked for `(Protocol.BLUETOOTH_LE, DeviceType.HEARTRATE)`.
• *Then* the tabs ("Verbunden", "Gekoppelt", "Bekannt") SHALL continue to display all device types (`DeviceType.ALL`) and all protocols (`Protocol.ALL`).
• *Then* the existing ANT+ HRM and BLE Power Meter SHALL remain visible in the "Gekoppelt" and "Bekannt" tabs.
• *Given* an active pairing scan for Bluetooth LE Heart Rate,
• *When* viewing the "Verbunden" (Available) tab,
• *Then* `SearchingHeader` SHALL display "Searching for Bluetooth LE Heart Rate devices" / "Suche nach Bluetooth LE Herzfrequenz Sensoren".
• *Then* newly discovered devices SHALL appear in the list under the header.
• *Given* active sensor discovery,
• *When* the screen is disposed or search stopped,
• *Then* `stopSearching()` SHALL reset `scanningProtocol` and `scanningDeviceType` to null and stop background scanning.

**Invariants**: Targeted background scanning, device discovery broadcast processing, and 100% full-suite unit test pass rate MUST NOT be broken.

### REQ-UI-292: Sensor Field Style Dynamic Grid Spacing Resolution [Implemented]
- **Tests**: `TST-UI-252`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Target**: `SensorFieldStyle.kt`
- **Implementation**: `SensorFieldStyle.kt`
- **Rationale**: Resolves dynamic inter-tile grid spacing based on corner radius, border thickness, and baseline to prevent card collisions (ATT-2624).
- **Description**: In `SensorFieldStyle.kt`, `resolveTileGridSpacing()` SHALL compute dynamic inter-tile grid spacing: guaranteeing `0.dp` for `CLASSIC_SEAMLESS` baseline (0 radius, <= 1.0.dp border), and proportionally expanding whitespace when borders are thick or corners are rounded to eliminate tile collisions.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the `CLASSIC_SEAMLESS` preset with 0 radius and <= 1.0.dp border,
  • *When* `resolveTileGridSpacing()` is evaluated,
  • *Then* it returns `0.dp` spacing.
  • *Given* rounded corners or thick borders,
  • *When* `resolveTileGridSpacing()` is evaluated,
  • *Then* whitespace is proportionally expanded to eliminate visual clipping.

### REQ-UI-294: Workout File Picker MIME Filtering, Selectability, and Defensive Format-Extension Validation (FIT, TCX, GPX) [Verified]
- **Tests**: `TST-UI-254`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `strings.xml` (all 9 locales)
- **Rationale**: The system SHALL configure Storage Access Framework (SAF) document picker MIME arrays to guarantee file selectability and enforce defensive extension validation on selected files in `ImportBackupTabsScreen.kt` (ATT-2622, ATT-2740).
- **Description**:
  1. *Guaranteed Selectability MIME Arrays (`ImportBackupTabsScreen.kt`) (`REQ-UI-294.1`)*: `FIT_MIME_TYPES` SHALL contain `arrayOf("application/vnd.ant.fit", "application/fit", "application/octet-stream")`.
  2. *Guaranteed Selectability MIME Arrays (`ImportBackupTabsScreen.kt`) (`REQ-UI-294.2`)*: `TCX_MIME_TYPES` SHALL contain `arrayOf("application/vnd.garmin.tcx+xml", "application/xml", "text/xml", "application/octet-stream")`.
  3. *Guaranteed Selectability MIME Arrays (`ImportBackupTabsScreen.kt`) (`REQ-UI-294.3`)*: `GPX_MIME_TYPES` SHALL contain `arrayOf("application/gpx+xml", "application/xml", "text/xml", "application/octet-stream")`.
  4. *Defensive Extension & Format Validation (`REQ-UI-294.4`)*: Upon URI selection, the application SHALL inspect the file's display name (`OpenableColumns.DISPLAY_NAME`) via `ImportFileValidator.resolveDisplayName`.
  5. *Defensive Extension & Format Validation (`REQ-UI-294.5`)*: If the display name contains an explicit file extension, it SHALL match the requested format (case-insensitive: `.fit` for FIT, `.tcx` for TCX, `.gpx` for GPX).
  6. *Defensive Extension & Format Validation (`REQ-UI-294.6`)*: If the selected file's extension conflicts with the requested format (e.g. user selects a `.pdf` or `.png`), the file SHALL be rejected before stream ingestion, displaying a clear localized error status (`invalid_workout_file_format`).
  7. *Defensive Extension & Format Validation (`REQ-UI-294.7`)*: If the display name does not specify an extension (e.g. content provider opaque ID), the file SHALL proceed to content/header validation in `LegacyImportEngine` without premature rejection.
  8. *100% 9-Language Localization Parity (`REQ-UI-294.8`)*: String resource `invalid_workout_file_format` ("Ungültiges Dateiformat. Bitte wählen Sie eine %1$s-Datei aus." / "Invalid file format. Please select a %1$s file.") SHALL maintain 100% parity across all 9 application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT). Multi-document selection for FIT (`OpenMultipleDocuments`) and single-document selection for TCX/GPX (`OpenDocument`) remain preserved. Full restore archive picker (`.attbackup`) and incremental DB import pickers remain untouched.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines Clause 1 of `REQ-UI-294` (*Workout File Picker MIME Filtering and Defensive Format-Extension Validation (FIT, TCX, GPX)*), targeting `FIT_MIME_TYPES`, `TCX_MIME_TYPES`, and `GPX_MIME_TYPES`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-2622`, Sprint `2026-41.3`, commit `c75b8e97`.
3. *Root Reason for Existing Formulation*: In ATT-2622, `application/octet-stream` was included as a fallback because Android lacks native MIME mappings for `.fit` and `.tcx`. Removing it in ATT-2740 caused total breakage on physical devices where workout files were disabled. Product Management Option A explicitly retains `application/octet-stream` to ensure files are clickable.
4. *Preservation of Core Invariants*: Defensive post-selection file extension validation via `ImportFileValidator` (Clause 2), localized error toast `invalid_workout_file_format` across all 9 locales (Clause 3), multi-document selection for FIT, single-document selection for TCX/GPX, and full regression test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then) - Option A**:
• *Given* an athlete tapping "Lokale Datei wählen" on the FIT, TCX, or GPX card,
• *When* the system document picker opens and a valid workout file is chosen,
• *Then* the file is selectable, clickable, and the import workflow is launched.
• *Given* an athlete selecting an incompatible file (e.g. .pdf, .jpg, or wrong format),
• *When* the selection callback returns,
• *Then* the file SHALL be rejected by `ImportFileValidator` and a localized warning toast displayed.
• *Given* all 9 application locales,
• *When* running translation parity tests,
• *Then* `invalid_workout_file_format` SHALL exist and contain `%1$s` in all 9 `strings.xml` files.

**Invariants**: File parsing engines, duplicate detection, multi-document selection for FIT, and backward compatibility MUST NOT be broken.

### REQ-UI-309: Official Untinted ANT+ Logo Rendering and Bluetooth LE Advisory Note Elimination in ANT+ System Services Sheet [Verified]
- **Tests**: `TST-UI-269`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AntServicesStatusSheet.kt`, `strings.xml`
- **Rationale**: The system SHALL display the official ANT+ branding untinted and eliminate extraneous Bluetooth LE advice in the modernized ANT+ status sheet (`AntServicesStatusSheet.kt`) (ATT-2749).
- **Description**:
  1. *Untinted Official ANT+ Logo Rendering (`AntServicesStatusSheet.kt`) (`REQ-UI-309.1`)*: `AntServicesStatusSheet.kt` SHALL supply `iconTint = Color.Unspecified` to `AppModalBottomSheet`.
  2. *Untinted Official ANT+ Logo Rendering (`AntServicesStatusSheet.kt`) (`REQ-UI-309.2`)*: The official ANT+ raster asset `R.drawable.ant_logo` SHALL render in its original black-and-white colors without monochrome color filter tinting (preventing solid blue square distortion).
  3. *Elimination of Bluetooth LE Advisory Card (`REQ-UI-309.3`)*: `AntServicesStatusSheet.kt` SHALL remove the Bluetooth LE alternative `Card` container and its references to `R.drawable.logo_protocol_bluetooth` and `R.string.ant_status_ble_alternative_note`.
  4. *Elimination of Bluetooth LE Advisory Card (`REQ-UI-309.4`)*: The diagnostic sheet SHALL present solely the hardware prerequisite note, the service status list with install triggers, and the OK dismiss button.
  5. *String Resource Hygiene & Parity (`REQ-UI-309.5`)*: The obsolete string resource `ant_status_ble_alternative_note` SHALL be eliminated across all 9 localized `strings.xml` resource files (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  6. *Preservation of System Invariants (`REQ-UI-309.6`)*: `BANALService` live package detection, USB host checks, and Google Play install intent launches MUST remain 100% operational.
  7. *Preservation of System Invariants (`REQ-UI-309.7`)*: Clean-room unit test suite (`./gradlew testDebugUnitTest`) pass rate MUST remain 100%.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-309`), complementing and refining `REQ-UI-296` (*Modernized Contextual ANT+ System Service Guidance & Cold-Start Dialog Elimination*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2749`, Sprint `2026-41.4`, Epic `ATT-355` (*Good and consistent UI*). Modernized baseline introduced in ATT-2513 (commit `b1736fc4b5ffa35e84ed820b404b6b1eac5cf83e`).
3. *Root Reason for Existing Formulation*: In ATT-2513, `AppModalBottomSheet` was used with default `iconTint = primary`, inadvertently tinting `ant_logo.png` into a solid blue square. Additionally, a BLE fallback hint was added under the assumption that athletes might be unaware that BLE doesn't need drivers. On-device review revealed this hint to be distracting in an ANT+ diagnostic flow.
4. *Preservation of Core Invariants*: All ANT+ service detection, driver install triggers, and zero cold-start popups remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete opening `AntServicesStatusSheet`,
• *When* the title row of the bottom sheet is rendered,
• *Then* the official ANT+ logo (`R.drawable.ant_logo`) is clearly displayed in black and white without solid blue monochrome tinting.
• *Given* an athlete viewing `AntServicesStatusSheet`,
• *When* inspecting the sheet contents,
• *Then* no Bluetooth LE recommendation or advisory card is present.
• *Given* all 9 supported application locales,
• *When* executing translation parity tests,
• *Then* `ant_status_ble_alternative_note` is removed cleanly across all 9 `strings.xml` files with zero missing keys or broken specifiers among active keys.

**Invariants**: ANT+ service detection, Google Play install intents, and 100% test pass rate MUST NOT be broken.

### REQ-UI-312: Universal Root Fallback Drawables and Guarded Compose Asset Resolution Architecture [Verified]
- **Tests**: `TST-UI-272`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/res/drawable/`, `SafePainterResource.kt`, `SportTypeSelector.kt`, `RemoteDevices.kt`, `AppNavigationDrawer.kt`
- **Rationale**: The system SHALL eliminate fatal `Resources$NotFoundException` crashes on density-split APKs and custom DPI configurations by ensuring all bitmap/raster assets have universal fallback counterparts in `app/src/main/res/drawable/` and enforcing guarded Compose asset resolution (ATT-2858, ATT-2856, ATT-3164).
- **Description**:
  1. *Universal Root Fallback Provision (`REQ-UI-312.1`)*: Every bitmap and raster asset residing in any density-specific directory (`drawable-*`) SHALL have an identical counterpart in the root `app/src/main/res/drawable/` directory.
  2. *Universal Root Fallback Provision (`REQ-UI-312.2`)*: Sourcing baseline assets from `drawable-xhdpi` or `drawable-nodpi`, all 50 identified density-only drawables (`bsport_run.png`, `bsport_run_gray.png`, `bsport_bike.png`, `bsport_bike_gray.png`, `bsport_other.png`, `bsport_other_gray.png`, `bike_cad.png`, `bike_spd.png`, `bike_pwr.png`, `bike_speed_and_cadence.png`, `hr.png`, `temp.png`, `run_spd.png`, `bt_*.png`, `ant_logo.png`, `logo_protocol_bluetooth.png`, `connect_with_*.png`, `connected_with_*.png`, `stat_sys_battery_*.png`, `export_*.png`, and related items) SHALL be populated in root `res/drawable/`.
  3. *Defensive Compose Asset Resolution Helper (`SafePainterResource.kt`) (`REQ-UI-312.3`)*: The system SHALL provide a defensive utility `safePainterResource(id: Int, fallback: ImageVector? = null): Painter` in `com.atrainingtracker.trainingtracker.ui.theme`.
  4. *Defensive Compose Asset Resolution Helper (`SafePainterResource.kt`) (`REQ-UI-312.4`)*: The helper SHALL load the requested drawable using `ContextCompat.getDrawable(context, id)` inside a `try / catch (Resources.NotFoundException)` block.
  5. *Defensive Compose Asset Resolution Helper (`SafePainterResource.kt`) (`REQ-UI-312.5`)*: If drawable loading fails or throws `Resources.NotFoundException`, the helper SHALL fall back to rendering the supplied `ImageVector` fallback (or an empty transparent painter) without crashing the UI thread.
  6. *High-Risk Call Site Hardening (`REQ-UI-312.6`)*: Dynamic and density-sensitive Compose call sites (`SportTypeSelector.kt`, `RemoteDevices.kt`, `AntServicesStatusCard.kt`, `AntServicesStatusSheet.kt`, `AppNavigationDrawer.kt`) SHALL utilize defensive loading, guaranteeing that missing assets fall back gracefully instead of crashing the UI thread (ATT-3164).
  7. *Automated Density Fallback CI Guard (`REQ-UI-312.7`)*: The test suite SHALL include an automated audit test `DrawableDensityFallbackAuditTest` asserting that 100% of drawables in all `drawable-*` density directories have matching counterparts in root `res/drawable/`.
  8. *Resolution Precedence Invariant (`REQ-UI-312.8`)*: Android's standard resource qualifier mechanism SHALL continue to prioritize density-specific assets on devices with matching screen densities.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-312`), amended for `AppNavigationDrawer` in `ATT-3164`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-2858`, Sprint `2026-41.5`, Epic `ATT-235` (*No crashs*). Directly resolves field crash `ATT-2856` and drawer crash `ATT-3164` (Firebase Crashlytics Issue `def5d78453112a2d2c7612693089b726`).
3. *Root Reason for Existing Formulation*: Historical drawables were placed exclusively in density-specific folders without baseline root fallbacks, assuming full APK monolithic delivery. Modern density-split APKs delivered by Google Play cause `Resources$NotFoundException` when the device's density bucket is absent.
4. *Preservation of Core Invariants*: Full asset resolution precedence on high-DPI screens, zero UI distortion, and 100% test suite pass rate strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the Android project resource directories,
• *When* scanning all density-specific folders (`drawable-mdpi`, `-hdpi`, `-xhdpi`, `-xxhdpi`, `-xxxhdpi`, `-nodpi`),
• *Then* every raster and bitmap file found in those folders SHALL have an exact counterpart in `app/src/main/res/drawable/`.
• *Given* an invalid or missing drawable resource ID passed to `safePainterResource`,
• *When* evaluated in Compose,
• *Then* the fallback vector SHALL be returned without throwing `Resources$NotFoundException`.
• *Given* `SportTypeSelector` or `AppNavigationDrawer` rendered on any density or split APK configuration,
• *When* composed,
• *Then* icons render cleanly without crashing.

**Invariants**: Density-specific asset resolution precedence, zero UI thread crashes, and 100% test pass rate MUST NOT be broken.

### REQ-UI-314: Sensor Search Settings Relocation to Advanced Tuning Accordion & Navigation Drawer Decluttering [Verified]
- **Tests**: `TST-UI-274`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AppNavigationDrawer.kt`, `AdvancedTuningDialog.kt`, `AdvancedTuningAccordion.kt`, `SensorSearchTuningSection.kt`, `NavigationDrawerStateTest.kt`
- **Rationale**: The system SHALL eliminate the sensor search entry (`drawer_search_settings`) from the primary navigation drawer, relocate sensor search discovery retry parameters, automatic triggers, and filtering behaviors into `AdvancedTuningDialog` as a dedicated collapsible accordion section (`TuningSection.SENSOR_SEARCH`), and preserve transactional preference persistence (ATT-2780, amending `REQ-UI-154`).
- **Description**:
  1. *Primary Navigation Drawer Decluttering (`AppNavigationDrawer.kt`) (`REQ-UI-314.1`)*: The system SHALL remove `DrawerItemConfig(R.id.drawer_search_settings, ...)` from `createDrawerGroups()` in `AppNavigationDrawer.kt`.
  2. *Primary Navigation Drawer Decluttering (`AppNavigationDrawer.kt`) (`REQ-UI-314.2`)*: The Settings group (`R.string.drawer__settings`) SHALL contain strictly 5 items: Units, Display, Tracking Layouts, Backup & Restore, and Privacy Policy.
  3. *Primary Navigation Drawer Decluttering (`AppNavigationDrawer.kt`) (`REQ-UI-314.3`)*: Total navigation drawer destinations across all 5 hubs SHALL be strictly 21.
  4. *Dedicated Advanced Tuning Accordion Section (`SensorSearchTuningSection.kt`) (`REQ-UI-314.4`)*: `TuningSection` enum SHALL declare `SENSOR_SEARCH`.
  5. *Dedicated Advanced Tuning Accordion Section (`SensorSearchTuningSection.kt`) (`REQ-UI-314.5`)*: `AdvancedTuningDialog.kt` SHALL embed a dedicated collapsible accordion section (`TuningAccordionSection`) using title `R.string.tuning_cat_sensor_search` ("Sensorsuche & Verhalten" / "Sensor Search & Triggers"), icon `Icons.Default.Sensors`, and live summary subtitle formatted by `TuningSubtitleFormatter.formatSensorSearchSubtitle(...)`.
  6. *Dedicated Advanced Tuning Accordion Section (`SensorSearchTuningSection.kt`) (`REQ-UI-314.6`)*: The section SHALL default to collapsed state on initial dialog composition (`expandedSections` initialized with `emptySet()`). *Retry Limit Slider*: Slider from 1 to 5 (steps = 3, default: 3) bound to `TrainingApplication.SP_NUMBER_OF_SEARCH_TRIES_INT` with dynamic value badge. *Automated Triggers*: 4 switches bound to `startSearchWhenAppStarts` (default: true), `startSearchWhenResumeFromPaused` (default: true), `startSearchWhenUserChangesSport` (default: true), and `startSearchWhenTrackingStarts` (default: false). *Search Behaviors*: 2 switches bound to `searchOnlyForSportSpecificDevices` (default: true) and `changeSportWhenDeviceGetsLost` (default: true).
  7. *Transactional Staging & Defaults Reset (`REQ-UI-314.7`)*: Adjusting sliders and switches inside `SensorSearchTuningSection` SHALL stage modifications in memory without mutating `SharedPreferences` immediately.
  8. *Transactional Staging & Defaults Reset (`REQ-UI-314.8`)*: Tapping "Speichern" (`AppDialogActions.SaveCancel`) SHALL commit all 7 preferences atomically to `SharedPreferences`.
  9. *Transactional Staging & Defaults Reset (`REQ-UI-314.9`)*: Tapping "Abbrechen" or dismissing the dialog SHALL discard uncommitted modifications.
  10. *Transactional Staging & Defaults Reset (`REQ-UI-314.10`)*: Tapping "Auf Standardwerte zurücksetzen" SHALL reset staged sensor search parameters to default values.
  11. *Preservation of Invariants & Backward Compatibility (`REQ-UI-314.11`)*: All 7 `SharedPreferences` keys and default values MUST remain identical.
  12. *Preservation of Invariants & Backward Compatibility (`REQ-UI-314.12`)*: `SearchSettingsDialogKt` and `SearchSettingsDialogFragment` reflection contracts (`ModalBottomSheetDialogsIntegrityTest`) MUST remain intact.
  13. *Preservation of Invariants & Backward Compatibility (`REQ-UI-314.13`)*: The sensor search tuning section SHALL remain modularly separated under `ui.settings.tuning` while preserving 100% 9-language localization parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-UI-154` (*Search Settings Modal Bottom Sheet & Navigation Integration*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1044`, commit `4f38808d` (2026-09-15), modernized sensor search into a modal bottom sheet and linked it to drawer item `R.id.drawer_search_settings`.
3. *Root Reason for Existing Formulation*: When legacy `SearchSettingsFragment` was modernized, drawer entry was kept so users wouldn't lose access. However, everyday users confused "Suche" with global route/workout search, while technical parameters belong in expert settings.
4. *Preservation of Core Invariants*: All 7 `SharedPreferences` keys, default values, scanning algorithms in `DeviceManager`, and standalone dialog reflection contracts are strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the navigation drawer opened by an athlete,
• *When* inspecting the Settings group,
• *Then* `Search_Settings` / `drawer_search_settings` SHALL NOT be present in the drawer.
• *Given* an athlete opening Advanced Tuning (`drawer_advanced_tuning`),
• *When* inspecting the accordion sections,
• *Then* `Sensorsuche & Verhalten` (`TuningSection.SENSOR_SEARCH`) SHALL be present with active status subtitle.
• *Given* the athlete expanding `Sensorsuche & Verhalten`,
• *When* adjusting the search tries slider and trigger switches,
• *Then* tapping "Abbrechen" discards changes, while tapping "Speichern" commits them to `SharedPreferences`.
• *Given* automated test suites,
• *When* executing `NavigationDrawerStateTest` and `AdvancedTuningModularityTest`,
• *Then* both test suites SHALL pass with 100% success.

**Invariants**: 7 SharedPreferences keys, default values, SearchSettingsDialog reflection contract, 400-line modularity threshold, and 100% test pass rate MUST NOT be broken.

### REQ-UI-323: Material 3 Compose Migration for ANT Missing Adapter and Missing Dependency Alerts with Direct ANT+ Status Sheet Integration [Verified]
- **Tests**: `TST-UI-283`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: AntAlertDialogs.kt, MainActivityWithNavigation.kt, ATrainingTrackerApp.kt
- **Rationale**: The system SHALL modernize legacy ANT missing adapter and missing dependency alert dialogs into Material 3 Jetpack Compose components in `AntAlertDialogs.kt`, eliminate raw Android View `android.app.AlertDialog.Builder` popups in `MainActivityWithNavigation.kt`, provide direct actionable shortcuts to `AntServicesStatusSheet.kt`, correct the German localization typographical error in `values-de/strings.xml`, and enforce 100% translation parity across all 9 supported application locales (ATT-2939, amending `REQ-UI-296` and complementing `REQ-UI-309`).
- **Description**:
  1. *Explicit Dialog State Model (`AntDialogState.kt`) (`REQ-UI-323.1`)*: The system SHALL declare a sealed hierarchy `AntDialogState` in `com.atrainingtracker.trainingtracker.ui.ant` with `MissingAdapter` and `MissingDependency(dependencyName, packageName)`.
  2. *Material 3 Compose Alert Dialogs (`AntAlertDialogs.kt`) (`REQ-UI-323.2`)*: `AntMissingAdapterDialog` SHALL compose an `androidx.compose.material3.AlertDialog` with untinted ANT+ logo (`safePainterResource(id = R.drawable.ant_logo)`), title, body text, primary action button `ant_dialog_view_status` ("View ANT+ Status"), and dismiss button `ant_dialog_dismiss` ("Got it").
  3. *Material 3 Compose Alert Dialogs (`AntAlertDialogs.kt`) (`REQ-UI-323.3`)*: `AntMissingDependencyDialog` SHALL compose an `androidx.compose.material3.AlertDialog` with untinted ANT+ logo, title, dependency body text, action button `go_to_store`, and dismiss button `cancel`.
  4. *Actionable Shortcut & Sheet Integration (`REQ-UI-323.4`)*: Tapping "View ANT+ Status" on `AntMissingAdapterDialog` SHALL dismiss the dialog and immediately present `AntServicesStatusSheet`, guiding the athlete on USB-OTG adapter and ANT+ USB stick hardware requirements.
  5. *Actionable Shortcut & Sheet Integration (`REQ-UI-323.5`)*: Tapping "Go to Store" on `AntMissingDependencyDialog` SHALL launch the Google Play Store with `market://details?id=<package>`.
  6. *Elimination of Raw Platform Dialogs (`REQ-UI-323.6`)*: `MainActivityWithNavigation.kt` SHALL NOT instantiate `AlertDialog.Builder` or raw `android.app.AlertDialog` for `com.atrainingtracker.ADAPTER_NOT_DETECTED` or `com.atrainingtracker.ANT_DEPENDENCY_MISSING` broadcast receivers.
  7. *Non-Repetitive Alert Presentation (`REQ-UI-323.7`)*: In `MainActivityWithNavigation.kt`, incoming failure broadcasts when an alert dialog or `AntServicesStatusSheet` is already visible SHALL NOT duplicate or stack alerts.
  8. *German Typographical Error Correction & 9-Language Parity (`REQ-UI-323.8`)*: In `values-de/strings.xml:953`, "intalliert" SHALL be replaced with "installiert".
  9. *German Typographical Error Correction & 9-Language Parity (`REQ-UI-323.9`)*: String resources `ant_dialog_view_status` and `ant_dialog_dismiss` SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  10. *Preservation of System Invariants (`REQ-UI-323.10`)*: `BANALService` and `MyANTDevice` sensor discovery and pairing, cold-start suppression (`REQ-UI-296`), and 100% test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-296` (*Modernized Contextual ANT+ System Service Guidance & Cold-Start Dialog Elimination*, ATT-2513) Clause 1 & 4, and complements `REQ-UI-309` (*Official Untinted ANT+ Logo Rendering and Bluetooth LE Advisory Note Elimination in ANT+ System Services Sheet*, ATT-2749).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2513` (Sprint 2026-41.3) and Ticket `ATT-2749` (Sprint 2026-41.4). Legacy code in `MainActivityWithNavigation.kt` authored in 2017 (`05.01.17`).
3. *Root Reason for Existing Formulation*: In ATT-2513, cold-start checking was eliminated and `AntServicesStatusSheet` was introduced for sensor tabs. However, the runtime broadcast receivers in `MainActivityWithNavigation.kt` for dynamic scan failure events (`ADAPTER_NOT_DETECTED` and `ANT_DEPENDENCY_MISSING`) were overlooked and retained legacy `android.app.AlertDialog.Builder` popups with raw view styles and dead-end "OK" buttons.
4. *Preservation of Core Invariants*: Hardware detection in `MyANTDevice.java`, Google Play store launches for missing packages, single-instance dialog presentation per scan/session, and 100% test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a smartphone lacking built-in ANT+ hardware,
• *When* the sensor stack emits `ADAPTER_NOT_DETECTED`,
• *Then* `MainActivityWithNavigation` presents `AntMissingAdapterDialog` composed in Material 3 with official untinted ANT+ logo, title, and explanatory text,
• *And* no legacy `android.app.AlertDialog` instance is created.
• *Given* the `AntMissingAdapterDialog`,
• *When* the athlete taps the primary action button ("View ANT+ Status" / "ANT+ Status anzeigen"),
• *Then* the dialog is dismissed and `AntServicesStatusSheet` is immediately displayed on screen.
• *Given* a missing ANT+ system dependency,
• *When* the sensor stack emits `ANT_DEPENDENCY_MISSING`,
• *Then* `AntMissingDependencyDialog` is displayed with dependency name, Google Play action button, and cancel button.
• *Given* `values-de/strings.xml`,
• *When* inspecting string resource `ant_missing_adapter_message`,
• *Then* the word "installiert" is spelled correctly, with zero occurrences of "intalliert".
• *Given* all 9 supported application locales,
• *When* running translation parity tests,
• *Then* `ant_dialog_view_status` and `ant_dialog_dismiss` exist, are non-empty, and resolve with zero errors.

**Invariants**: Sensor discovery and pairing pipelines, Google Play store intent launches, single-instance alert guard, and 100% test pass rate MUST NOT be broken.

### REQ-UI-334: Newly Discovered Sensor Prioritization, Visual Highlight Badge & Discovery Feedback Notification [Verified]
- **Tests**: `TST-UI-294`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DevicesTabbedScreen.kt`, `DeviceListScreen.kt`, `DevicesTabbedViewModel.kt`, `DeviceListViewModel.kt`, `DeviceItem.kt`
- **Rationale**: The system SHALL prioritize newly discovered wireless sensors at the very top of the scan list during active pairing discovery, distinguish the card with a prominent "NEW" badge chip and primary highlight border, and provide immediate sensory feedback via in-app snackbar notification, haptic vibration, and auto-scroll to the top item (ATT-3099, amending `REQ-UI-291` and complementing `REQ-UI-140`) (ATT-5660).
- **Description**:
  1. *Newly Discovered Sensor Domain Model & Pipeline Flagging (`REQ-UI-334.1`)*: The system SHALL extend `DeviceUiData` in `DeviceData.kt` with property `val isNewlyDiscovered: Boolean = false`.
  2. *Newly Discovered Sensor Domain Model & Pipeline Flagging (`REQ-UI-334.2`)*: In `GetMergedDevicesUseCase.kt`, when mapping devices from `allDevices` and `newlyFoundDevicesIds`: `val isNewlyDiscovered = foundIds.contains(knownDevice.id)`. `DeviceUiData` instances mapped for newly discovered sensors during the active scanning session SHALL have `isNewlyDiscovered = true`.
  3. *Top-Of-List Scan Priority Sorting & Stable List Ordering (`DeviceListViewModel.kt`) (`REQ-UI-334.3`)*: In `DeviceListViewModel.getFilteredDevices(spec: DeviceFilterSpec)`, the device list SHALL be ordered using deterministic multi-tier prioritization: a. Primary tier: Newly discovered devices (`isNewlyDiscovered == true`) sorted at the top of the list (index 0).
  4. *Top-Of-List Scan Priority Sorting & Stable List Ordering (`DeviceListViewModel.kt`) (`REQ-UI-334.4`)*: Multiple newly discovered devices SHALL be sorted in recency order (most recently discovered first, e.g. reverse index in `foundIds`). b.
  5. *Top-Of-List Scan Priority Sorting & Stable List Ordering (`DeviceListViewModel.kt`) (`REQ-UI-334.5`)*: Baseline tier: Remaining known / idle / paired devices SHALL be sorted stably and deterministically by device name (case-insensitive alphabetical order) with device ID as tie-breaker.
  6. *Top-Of-List Scan Priority Sorting & Stable List Ordering (`DeviceListViewModel.kt`) (`REQ-UI-334.6`)*: The system SHALL NOT sort non-new devices by `isConnected`, guaranteeing that cards remain strictly stable and do not jump when pairing or connection states change (ATT-5660).
  7. *Visual Highlighting & "NEW" Badge Chip (`DeviceItem.kt`) (`REQ-UI-334.7`)*: When `device.isNewlyDiscovered == true`, `DeviceItem` SHALL display: a. A prominent "NEW" badge chip (`devices_newly_discovered_badge`) next to the device name/LED indicator. b. An active highlight border around the card: `BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))`.
  8. *Immediate Sensor Discovery Feedback & Auto-Scroll (`REQ-UI-334.8`)*: `DevicesTabbedViewModel` SHALL observe device discovery (via `BANALService.NEW_DEVICE_FOUND_INTENT` or `newlyFoundDevicesIds` state flow transitions).
  9. *Immediate Sensor Discovery Feedback & Auto-Scroll (`REQ-UI-334.9`)*: Upon detecting a newly discovered sensor, `DevicesTabbedViewModel` SHALL emit a single-shot event observable event stream containing the localized name of the discovered device.
  10. *Immediate Sensor Discovery Feedback & Auto-Scroll (`REQ-UI-334.10`)*: In `DevicesTabbedScreen.kt` (and/or `DeviceListScreen.kt`), observing `newDeviceDiscoveredEvent` SHALL: a. Display an in-app Material 3 `Snackbar` via `SnackbarHostState`: localized `devices_new_sensor_discovered` ("Neuer Sensor gefunden: %1$s" / "New sensor discovered: %1$s"). b. Perform haptic vibration feedback via `LocalHapticFeedback.current.performHapticFeedback(HapticFeedbackType.LongPress)`. c. Smoothly auto-scroll the `LazyListState` to index 0 (`scrollState.animateScrollToItem(0)`) so the newly prioritized device is brought immediately into view.
  11. *100% 9-Language Localization Parity (`REQ-UI-334.11`)*: String resources `devices_newly_discovered_badge` ("NEU" / "NEW") and `devices_new_sensor_discovered` ("Neuer Sensor gefunden: %1$s" / "New sensor discovered: %1$s") SHALL be defined across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) with zero missing entries, matching format specifiers (`%1$s`), and literal `\n` linebreaks. Zero disruption to pairing toggles (`onPairToggle`), device configuration dialogs (`EditDeviceDialog`), protocol/type filtering, or background BLE/ANT+ GATT connection and telemetry streaming. 100% full clean-room unit test pass rate across all unit tests.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-291` (*Sensors View Device Inventory Preservation During Active Pairing Scanning*, ATT-2626) and complements `REQ-UI-140` (*Unified Sensors Tabbed Management*); refined by `REQ-UI-334.2` (ATT-5660).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2626` (commit `ec62b083`) established tab filter preservation; `ATT-3099` (commit `7df8d5b0`, Sprint `2026-41.8`) introduced newly discovered sensor prioritization and `isConnected` secondary sorting; refined in `ATT-5660` (Sprint `2026-45.9`) to remove `isConnected` sorting.
3. *Root Reason for Existing Formulation*: Originally, sorting connected sensors ahead was assumed to provide better visibility. However, toggling pairing on internal smartphone sensors (GPS, Barometer, Google Fused) immediately mutates `isConnected`, causing cards to jump across the screen right beneath the user's touch. Dedicated filtering in `DeviceFilterType.CONNECTED` already handles connected-only views.
4. *Preservation of Core Invariants*: Top-of-list `isNewlyDiscovered` prioritization preserved; `CONNECTED` tab filtering preserved; stable alphabetical sorting guarantees zero jumping.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete in `DevicesTabbedScreen` actively searching for sensors with an existing list of 10 known devices,
• *When* a new BLE or ANT+ sensor is discovered by `BANALService`,
• *Then* `isNewlyDiscovered` evaluates to `true` for that sensor in `DeviceUiData`,
• *And* `DeviceListViewModel` sorts the new sensor at index 0 (top of the list),
• *And* `DeviceItem` renders the card with a "NEW" badge chip and primary highlight border,
• *And* a non-blocking Snackbar displays "New sensor discovered: [Device Name]" (or localized equivalent),
• *And* haptic feedback is triggered,
• *And* the list smoothly scrolls to index 0.
• *Given* an athlete stopping search or navigating away,
• *When* viewing the "Bekannt" or "Gekoppelt" tabs,
• *Then* known and paired devices retain their normal display and ordering once scanning stops.
• *Given* an athlete in the "Bekannt" or "Gekoppelt" tab,
• *When* toggling pairing on any device,
• *Then* the device card remains at its exact position in the list without jumping due to connection state changes (ATT-5660).
• *Given* all 9 supported application locales,
• *When* evaluating string resources `devices_newly_discovered_badge` and `devices_new_sensor_discovered`,
• *Then* all 9 locales contain valid non-empty entries with matching format specifiers.

**Invariants**: Background GATT/ANT+ device discovery, pairing toggle states, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-351: Multi-Dimensional Sensor Filtering by Protocol, Category, and Battery Level with Deep-Link Navigation [Verified]
- **Tests**: `TST-UI-311`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DevicesTabbedScreen.kt`, `DeviceListScreen.kt`, `DeviceListViewModel.kt`, `DevicesTabbedViewModel.kt`, `MainActivityWithNavigation.kt`, `SensorBatteryNotificationManager.kt`
- **Rationale**: The system SHALL provide multi-dimensional filtering across Sensors & Devices views (`DevicesTabbedScreen` / `DeviceListScreen`) by communication protocol, device category, and battery health, and SHALL guarantee reliable deep-link routing from low battery notifications directly into a pre-filtered critical battery list (ATT-3166, refining `REQ-CON-007` and ASPICE Governance Rule 35).
- **Description**:
  1. *Filter Criteria Domain Model (`DeviceFilterCriteria`) (`REQ-UI-351.1`)*: The system SHALL maintain an immutable domain model `DeviceFilterCriteria` supporting `protocol: Protocol?`, `deviceTypes: Set<DeviceType>`, and `batteryFilter: BatteryFilter` (`ALL`, `CRITICAL_ONLY` [$\le 20\%$], `NORMAL` [$> 20\%$]).
  2. *Filter Criteria Domain Model (`DeviceFilterCriteria`) (`REQ-UI-351.2`)*: The model SHALL expose `activeFilterCount: Int`, `isEmpty: Boolean`, `isNotEmpty: Boolean`, and `matches(device: DeviceUiData): Boolean`.
  3. *Filter Criteria Domain Model (`DeviceFilterCriteria`) (`REQ-UI-351.3`)*: For `CRITICAL_ONLY`, `matches` SHALL return true if and only if `device.batteryPercentage in 0..20`.
  4. *Filter Criteria Domain Model (`DeviceFilterCriteria`) (`REQ-UI-351.4`)*: Devices with unknown battery ($-1$) SHALL NOT match.
  5. *Filter Criteria Domain Model (`DeviceFilterCriteria`) (`REQ-UI-351.5`)*: For `NORMAL`, `matches` SHALL return true if and only if `device.batteryPercentage > 20`. Built on `FilterBottomSheetScaffold` (`com.atrainingtracker.trainingtracker.ui.common.filters`). Section 1 (Protocol): FilterChips for Alle, ANT+, Bluetooth LE. Section 2 (Sensor Category): FilterChips for remote sensor device types (HRM, Bike Power, Bike Speed, Bike Cadence, Speed & Cadence, Run Speed, Environment). Section 3 (Battery Level): FilterChips for Alle, Kritisch ($\le 20\%$), Normal ($> 20\%$). Standard action bar with "Filter zurücksetzen" and "Anwenden".
  6. *Top Bar Filter Action & Active Filter Chips Strip (`REQ-UI-351.6`)*: In `DevicesTabbedScreen`, the top header row SHALL render `FilterActionButton` with active filter count badge.
  7. *Top Bar Filter Action & Active Filter Chips Strip (`REQ-UI-351.7`)*: Below the tab row, `ActiveDeviceFilterChipsRow` SHALL render `RemovableFilterChip` for each active filter criterion (protocol, each category, battery level) and a "Clear all" button when $> 1$ criteria are active.
  8. *Reactive ViewModel Integration (`REQ-UI-351.8`)*: `DevicesTabbedViewModel` SHALL expose observable UI state, `updateFilterCriteria(criteria)`, and `clearFilterCriteria()`.
  9. *Reactive ViewModel Integration (`REQ-UI-351.9`)*: `DeviceListViewModel.getFilteredDevices(spec, criteria)` SHALL filter `mergedDevices` reactively across all tabs.
  10. *Notification Deep-Link & Cold-Start Race Resolution (`REQ-UI-351.10`)*: `SensorBatteryNotificationManager` SHALL pass `EXTRA_FILTER_CRITICAL_BATTERY = true` in the notification `PendingIntent`.
  11. *Notification Deep-Link & Cold-Start Race Resolution (`REQ-UI-351.11`)*: `MainActivityWithNavigation` SHALL queue pending navigation if `navController == null`, and dispatch navigation to `R.id.drawer_my_sensors` upon `onNavControllerReady`.
  12. *Notification Deep-Link & Cold-Start Race Resolution (`REQ-UI-351.12`)*: When launched with `EXTRA_FILTER_CRITICAL_BATTERY`, `MainActivityWithNavigation` SHALL pre-apply `BatteryFilter.CRITICAL_ONLY` on `DevicesTabbedViewModel`.
  13. *9-Language Localization Parity (`REQ-UI-351.13`)*: All new filter strings SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Net-new requirement refining `REQ-CON-007` (*Modernized Post-Workout Low Sensor Battery Alerting*, Sprint 2026-40.16, ATT-2192).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.9, Ticket ATT-3166, Epic ATT-754 (*Filtering*).
3. *Root Reason for Existing Formulation*: Previously, sensors views displayed an unfilterable list, and notification taps navigated to the main activity without opening sensors or filtering out normal-battery devices.
4. *Preservation of Core Invariants*: Wireless scanning, sensor pairing, telemetry streaming, equipment matrix tabs, and 100% clean-room test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete on `DevicesTabbedScreen`,
• *When* tapping the filter action icon in the top app bar,
• *Then* `DeviceFilterBottomSheet` opens with protocol, category, and battery sections.
• *Given* active filters applied (e.g. ANT+, HRM, $\le 20\%$),
• *When* viewing the sensors list across tabs,
• *Then* only matching devices are displayed, and corresponding removable chips appear below the tabs.
• *Given* a low battery notification posted in the Android notification shade,
• *When* tapped (on cold launch or background),
• *Then* the app navigates directly to Sensors and pre-applies the $\le 20\%$ battery filter with the active filter chip visible.

**Invariants**: Normal pairing flow, BLE/ANT+ communication, equipment matrix tabs, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-353: Persistent Missing ANT+ Adapter Dialog Suppression and Advanced Settings Warning Reset [Verified]
- **Tests**: `TST-UI-313`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TuningPreferencesDataStore.kt`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `SensorSearchTuningSection.kt`, `SensorsGpsFilterSection.kt`, `AdvancedTuningScreen.kt`
- **Rationale**: The system SHALL persistently suppress the missing ANT+ adapter dialog upon user dismissal and provide an Advanced Tuning toggle in the Sensor Search & Behavior section to inspect and re-enable warnings (ATT-3220, ATT-3454, ATT-9065, amending `REQ-UI-323` and complementing `REQ-SET-073`).
- **Description**:
  1. *Persistent Suppression Preference (`TuningPreferencesDataStore.kt`) (`REQ-UI-353.1`)*: In `TuningPreferencesDataStore.kt`, the system SHALL define preference key boolean preference key.
  2. *Persistent Suppression Preference (`TuningPreferencesDataStore.kt`) (`REQ-UI-353.2`)*: On clean installation, the preference SHALL default to `false` (`TuningPreferencesDefaults.SUPPRESS_ANT_MISSING_ADAPTER_DIALOG = false`).
  3. *Persistent Suppression Preference (`TuningPreferencesDataStore.kt`) (`REQ-UI-353.3`)*: `TuningConfig` SHALL declare `val suppressAntMissingAdapterDialog: Boolean = TuningPreferencesDefaults.SUPPRESS_ANT_MISSING_ADAPTER_DIALOG` and helper property `val showAntMissingAdapterWarnings: Boolean get() = !suppressAntMissingAdapterDialog`.
  4. *Persistent Suppression Preference (`TuningPreferencesDataStore.kt`) (`REQ-UI-353.4`)*: `TuningPreferencesDataStore` SHALL expose `val suppressAntMissingAdapterDialogFlow: Flow<Boolean>` and mutator `suspend fun setSuppressAntMissingAdapterDialog(suppress: Boolean)`.
  5. *Persistent Suppression Preference (`TuningPreferencesDataStore.kt`) (`REQ-UI-353.5`)*: Invoking `resetToDefaults()` in `TuningPreferencesDataStore` SHALL restore `suppressAntMissingAdapterDialog = false`.
  6. *Broadcast Reception Guard & Cold-Start Hydration Gate (`MainActivityWithNavigation.kt`) (`REQ-UI-353.6`)*: In `MainActivityWithNavigation.kt`, the activity SHALL observe `suppressAntMissingAdapterDialogFlow` from `TuningPreferencesDataStore` via `applyAntMissingAdapterSuppressionState(suppressed)`.
  7. *Broadcast Reception Guard & Cold-Start Hydration Gate (`MainActivityWithNavigation.kt`) (`REQ-UI-353.7`)*: Cold-start `com.atrainingtracker.ADAPTER_NOT_DETECTED` broadcasts arriving prior to initial `suppressAntMissingAdapterDialogFlow` emission (`!isAntMissingAdapterSuppressionLoaded`) SHALL be deferred (`hasPendingAntAdapterMissingBroadcast = true`) rather than opening the dialog prematurely: if DataStore hydrates `true`, the deferred broadcast is discarded; if DataStore hydrates `false`, `showANTAdapterMissingDialog()` presents `AntMissingAdapterDialog`. When `mAntAdapterMissingReceiver` receives `com.atrainingtracker.ADAPTER_NOT_DETECTED` after hydration, display gating applies.
  8. *Broadcast Reception Guard & Cold-Start Hydration Gate (`MainActivityWithNavigation.kt`) (`REQ-UI-353.8`)*: Upon receiving `com.atrainingtracker.ADAPTER_NOT_DETECTED` after hydration, if `isAntMissingAdapterDialogSuppressed == true`, the broadcast SHALL be discarded immediately without mutating `antDialogState`.
  9. *Broadcast Reception Guard & Cold-Start Hydration Gate (`MainActivityWithNavigation.kt`) (`REQ-UI-353.9`)*: If `isAntMissingAdapterDialogSuppressed == false`, the activity SHALL evaluate `showANTAdapterMissingDialog()` and display `AntMissingAdapterDialog` if not already visible.
  10. *Durable Dismissal Persistence & Synchronous Race Guard (`REQ-UI-353.10`)*: When the athlete taps "Verstanden" (`onDismiss`) on `AntMissingAdapterDialog`, the app SHALL synchronously invoke `activity.onAntMissingAdapterDialogDismissed()` (setting `isAntMissingAdapterDialogSuppressed = true`, closing `antDialogState = null`, and shielding against stale in-flight `false` DataStore emissions) and launch `tuningDataStore.setSuppressAntMissingAdapterDialog(true)` inside non-cancellable cleanup execution on a parent-scoped `CoroutineScope` (`ATrainingTrackerApp` outer `scope`, never an inner branch-local scope cancelled when `MissingAdapter` leaves composition).
  11. *Durable Dismissal Persistence & Synchronous Race Guard (`REQ-UI-353.11`)*: Tapping the primary action button "ANT+ Status anzeigen" (`onViewStatus`) SHALL dismiss the dialog and display `AntServicesStatusSheet` (`showAntStatusSheet = true`, `antDialogState = null`) without mutating the suppression preference.
  12. *Advanced Settings Re-Enablement Toggle (`REQ-UI-353.12`)*: In `SensorSearchTuningSection.kt` (under "Suchverhalten" / Search behavior), the system SHALL render a `TuningToggleItem` (ATT-3454): Title: `tuning_show_ant_missing_adapter_warnings_title` ("Show missing ANT+ adapter warnings" / "Warnung bei fehlendem ANT+ Adapter") Summary: `tuning_show_ant_missing_adapter_warnings_desc` ("Show alert dialog when an ANT+ sensor is searched but no adapter is detected" / "Hinweisdialog anzeigen, wenn nach ANT+ Sensoren gesucht wird, aber kein Adapter erkannt wurde") Checked state: `showAntMissingAdapterWarnings` (`!suppressAntMissingAdapterDialog`).
  13. *Advanced Settings Re-Enablement Toggle (`REQ-UI-353.13`)*: Toggling off SHALL set `suppressAntMissingAdapterDialog = true`.
  14. *Advanced Settings Re-Enablement Toggle (`REQ-UI-353.14`)*: Toggling on SHALL set `suppressAntMissingAdapterDialog = false`.
  15. *Advanced Settings Re-Enablement Toggle (`REQ-UI-353.15`)*: In `SensorsGpsFilterSection.kt`, the warning toggle SHALL NOT be rendered, keeping the section exclusively dedicated to numerical telemetry filtering (GPS accuracy, altitude window, slope speed) (ATT-3454).
  16. *Advanced Settings Re-Enablement Toggle (`REQ-UI-353.16`)*: `AdvancedTuningDialog.kt` and `AdvancedTuningScreen.kt` SHALL integrate this preference into `SensorSearchTuningSection` and synchronize with DataStore persistence flows.
  17. *9-Language Localization Parity (`REQ-UI-353.17`)*: Title and summary strings SHALL be defined across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) with zero missing entries and matching typography.
  18. *Preservation of System Invariants (`REQ-UI-353.18`)*: First-time alert presentation on clean install MUST be preserved.
  19. *Preservation of System Invariants (`REQ-UI-353.19`)*: `AntMissingDependencyDialog` (`com.atrainingtracker.ANT_DEPENDENCY_MISSING`) MUST NOT be suppressed by this preference. 100% full clean-room unit test pass rate across all suites.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-UI-323` (*Material 3 Compose Migration for ANT Missing Adapter and Missing Dependency Alerts with Direct ANT+ Status Sheet Integration*, Sprint 2026-41.6, ATT-2939) and complements `REQ-SET-073` (*DataStore Expert Tuning Repository*). Relocated under ATT-3454 (*Move missing ANT+ adapter warning toggle to sensor search and behavior tuning section*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.6 (`ATT-2939`, commit `05cb0ba4`), Sprint 2026-41.10 (`ATT-3220`, commit `e7b966fa`), Sprint 2026-42.2 (`ATT-3454`).
3. *Root Reason for Existing Formulation*: In ATT-3220, `SensorsGpsFilterSection` was chosen because it was the only section titled "Sensors". However, this conflated numerical telemetry filtering (GPS, barometric altitude, slope speed) with peripheral discovery alert behavior. The missing ANT+ adapter warning is triggered specifically during sensor search rounds (`startSearch()`), so it belongs in "Sensorsuche & Verhalten" (`SensorSearchTuningSection.kt`).
4. *Preservation of Core Invariants*: Single-instance presentation, direct status sheet shortcut, Play Store dependency resolution, DataStore suppression persistence, clean-room test pass rate, and file modularity (< 400 lines) remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a device without ANT+ hardware on clean installation (`suppressAntMissingAdapterDialog = false`),
• *When* `com.atrainingtracker.ADAPTER_NOT_DETECTED` is emitted,
• *Then* `AntMissingAdapterDialog` is presented,
• *When* the athlete taps "Verstanden",
• *Then* the dialog is dismissed and `suppressAntMissingAdapterDialog = true` is saved to DataStore.
• *Given* `suppressAntMissingAdapterDialog = true`,
• *When* subsequent `com.atrainingtracker.ADAPTER_NOT_DETECTED` broadcasts are received,
• *Then* `MainActivityWithNavigation` discards the broadcast and `antDialogState` remains `null`.
• *Given* `suppressAntMissingAdapterDialog = true`,
• *When* the athlete navigates to Advanced Settings -> Sensorsuche & Verhalten,
• *Then* the "Show missing ANT+ adapter warnings" toggle is displayed in the OFF position,
• *When* the athlete toggles it to ON and saves,
• *Then* `suppressAntMissingAdapterDialog = false` is saved and future broadcasts will trigger the dialog.
• *Given* the athlete navigates to Advanced Settings -> Sensoren, GPS & Filter,
• *When* inspecting the category items,
• *Then* the "Show missing ANT+ adapter warnings" toggle is absent, containing exclusively GPS accuracy, altitude filter window, and slope minimum speed controls.
• *Given* `suppressAntMissingAdapterDialog = true`,
• *When* the athlete taps "Auf Werkseinstellungen zurücksetzen",
• *Then* `suppressAntMissingAdapterDialog` reverts to `false`.

**Invariants**: Initial alert presentation, status sheet shortcut, Play Store dependency resolution, modular file size < 400 lines, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-UI-354: Whole Integer Formatting for Cycling Power and Mathematical Rounding for Integer Telemetry Metrics (`POWER`, `CADENCE`, `HR`, `SLOPE`) [Verified]
- **Tests**: `TST-UI-314`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `IntegerFormatter.java`, `CadenceFormatter.java`, `SensorType.java`
- **Rationale**: The system SHALL format cycling power as a whole rounded integer without decimal places and enforce mathematical half-up rounding across all integer-based telemetry metrics (ATT-3229, refining `REQ-UI-167` and complementing `REQ-UI-015`).
- **Description**:
  1. *Mathematical Rounding in IntegerFormatter (`IntegerFormatter.java`) (`REQ-UI-354.1`)*: `IntegerFormatter.java` SHALL format incoming `Number` instances via mathematical half-up rounding: `Long.toString(Math.round(value.doubleValue()))`.
  2. *Mathematical Rounding in IntegerFormatter (`IntegerFormatter.java`) (`REQ-UI-354.2`)*: When `value == null`, or `Double.isNaN(value.doubleValue())`, or `Double.isInfinite(value.doubleValue())`, `IntegerFormatter` SHALL return `--`.
  3. *Mathematical Rounding in IntegerFormatter (`IntegerFormatter.java`) (`REQ-UI-354.3`)*: Downward truncation via `value.intValue()` SHALL be completely excised.
  4. *Cadence Formatter Consolidation (`CadenceFormatter.java`) (`REQ-UI-354.4`)*: `CadenceFormatter.java` SHALL delegate directly to `IntegerFormatter` or reuse its rounding logic, ensuring consistent rounding across all cadence views.
  5. *SensorType Formatter Configuration (`SensorType.java`) (`REQ-UI-354.5`)*: In `SensorType.java`, `SensorType.POWER` SHALL be configured with `new IntegerFormatter()`, replacing `DefaultNumberFormatter()`.
  6. *SensorType Formatter Configuration (`SensorType.java`) (`REQ-UI-354.6`)*: Filtered and instantaneous power values formatted via `SensorType.POWER.getMyFormatter()` SHALL format as whole integers without decimal fractions (e.g., `250` instead of `250.4`).
  7. *SensorType Formatter Configuration (`SensorType.java`) (`REQ-UI-354.7`)*: In `SensorType.java`, `SensorType.CADENCE` SHALL be configured with `new IntegerFormatter()`. Raw sensor readings and filtered calculations in memory and SQLite storage (`WorkoutSamples.db`) retain full double-precision floating point fidelity; formatting is strictly presentation-tier. Non-integer metrics (`SPEED_mps`, `ALTITUDE`, `DISTANCE_m`, `PACE_spm`) remain unaffected. 100% clean-room test pass rate across all suites.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Refines `REQ-UI-167` (*Intuitive Smoothing Presets, Simplified Filter Configuration & Smart Athletic Defaults*, Sprint 2026-40.4, ATT-1276) and complements `REQ-UI-015` (*Unified Metric Component System*).
2. *Historical Origin & Commit Trace*: Baseline ANT+ codebase (`commit 5df80cf4`). When smoothing filters were introduced in `ATT-1276` and `ATT-1624`, power output became a floating-point `Double`. Because `SensorType.POWER` was left on `DefaultNumberFormatter`, it exposed the decimal fraction.
3. *Root Reason for Existing Formulation*: Initially, raw sensors provided discrete integer readings directly from ANT+ packets, where truncation via `intValue()` was innocuous. With floating-point filter calculations, truncation causes systematic downward rounding error (e.g., `89.9` -> `89`), and power displayed decimal fractions (`250.4`).
4. *Preservation of Core Invariants*: Full double precision retained in database, `null` and invalid values display `--`, non-integer metrics unaffected, and 100% clean-room test pass rate strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking session or TCX replay with a cycling power meter,
• *When* viewing a cockpit tile configured with filtered power (e.g. 3-second moving average, 5-second smoothing, or average power),
• *Then* the displayed value is a rounded whole integer without decimal places (e.g., `250` instead of `250.4`).
• *Given* filtered cadence telemetry of 89.8 rpm,
• *When* displayed in a cadence tile or formatted via `SensorType.CADENCE.getMyFormatter()`,
• *Then* the value rounds to `90` rpm instead of truncating to `89` rpm.
• *Given* filtered heart rate telemetry of 154.6 bpm,
• *When* displayed in an HR tile or formatted via `SensorType.HR.getMyFormatter()`,
• *Then* the value rounds to `155` bpm instead of truncating to `154` bpm.
• *Given* no sensor connected (`null` value) or invalid calculation (`NaN` / `Infinite`),
• *When* formatted by `IntegerFormatter` or `CadenceFormatter`,
• *Then* the formatter returns `--`.

**Invariants**: Full double precision retained in SQLite storage, null fallback `--`, non-integer formatters unchanged, and 100% test pass rate MUST NOT be broken.

---

## 4. Design System Surfaces, Drawables, Accessibility & Input Resilience
*Surface contrast, root fallback drawables, touch accessibility, stylus resilience, and numeric formatting.*

### REQ-UI-293: Format-Specific Import Tab Architecture with Uniform Multi-Document Source Triad (FIT, TCX, GPX) [Verified]
- **Tests**: `TST-UI-253`, `TST-UI-458`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `strings.xml` (all 9 locales)
- **Rationale**: The system SHALL structure the Import tab in `ImportBackupTabsScreen.kt` into three dedicated, format-specific cards (FIT, TCX, GPX) providing complete source parity via a uniform action triad with multi-document selection (ATT-2623, ATT-3315).
- **Description**:
  1. *Format-Based Card Partitioning (`ImportBackupTabsScreen.kt`) (`REQ-UI-293.1`)*: `ImportTabContent` SHALL render three distinct, cohesive cards for the supported file formats: FIT Card: Garmin, Wahoo, Hammerhead, and smartwatch binary activity files (`.fit`). TCX Card: Training Center XML activity files (`.tcx`). GPX Card: GPS Exchange Format tracks and activities (`.gpx`).
  2. *Format-Based Card Partitioning (`ImportBackupTabsScreen.kt`) (`REQ-UI-293.2`)*: The legacy generic "Workout Import" / "Legacy Recovery" card grouping TCX and GPX together SHALL be eliminated.
  3. *Uniform Multi-Document Action Triad per Format (`REQ-UI-293.3`)*: Each of the three format cards SHALL provide an identical, intuitive action triad composed of three `OutlinedButton` options: Button 1 (Local File Picker): For FIT, TCX, and GPX: launches multi-document picker (`ActivityResultContracts.OpenMultipleDocuments()`), supporting single or batch file ingestion (`.fit`, `.tcx`, `.gpx`) from local storage or cloud storage providers mounted in Android Storage Access Framework (SAF), including Google Drive. Button 2 (Dropbox Scan): Displays clear format context (e.g. `import_fit_dropbox_button`, `import_tcx_dropbox_button`, `import_gpx_dropbox_button`). When Dropbox is connected (`isDropboxConnected == true`), opens pre-import cluster tuning sheet (`PreImportTuningBottomSheet`), confirming which dispatches `viewModel.bulkRecoverLegacyData(context, format)` with format `"fit"`, `"tcx"`, or `"gpx"`. When Dropbox is disconnected (`isDropboxConnected == false`), renders in deactivated styling, and clicking presents the Dropbox connection prompt dialog (`showDropboxDisconnectedDialog`). Button 3 (Google Drive Scan): Displays clear format context (e.g. `import_fit_gdrive_button`, `import_tcx_gdrive_button`, `import_gpx_gdrive_button`). When Google Drive is connected (`isGoogleDriveConnected == true`), opens pre-import cluster tuning sheet (`PreImportTuningBottomSheet`), confirming which dispatches `viewModel.bulkRecoverGoogleDriveData(context, format)` with format `"fit"`, `"tcx"`, or `"gpx"`. When Google Drive is disconnected (`isGoogleDriveConnected == false`), renders in deactivated styling, and clicking presents the Google Drive connection prompt dialog (`showGoogleDriveDisconnectedDialog`).
  4. *Unified Batch Local Execution (`BackupRestoreViewModel.kt`) (`REQ-UI-293.4`)*: `BackupRestoreViewModel` SHALL provide `importWorkoutFiles(context, uris, format)` to ingest batches of selected URIs with progress feedback, duplicate skipping, error reporting, and post-import cluster reconciliation.
  5. *Unified Batch Local Execution (`BackupRestoreViewModel.kt`) (`REQ-UI-293.5`)*: Selecting local files SHALL present `PreImportTuningBottomSheet` before dispatching batch import.
  6. *100% 9-Language Localization Parity (`REQ-UI-293.6`)*: All new format headers, descriptions, button labels, and diagnostic messages SHALL maintain 100% parity across all 9 application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT). Pre-import cluster parameter tuning sheet (`REQ-MIG-012`, `REQ-UI-150`) remains mandatory before scanning or local batch importing commences. Interactive post-import workout navigation (`REQ-MIG-032`) via `StateOverlaySection` remains unchanged. Unlinked cloud dialog alerts (`REQ-MIG-023`, `REQ-MIG-034`) remain strictly enforced.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-UI-293`) in Sprint 2026-41.1 (`ATT-2623`), amended in Sprint 2026-42.1 (`ATT-3315`). Extends `REQ-MIG-011`, `REQ-DAT-019`, `REQ-MIG-034`, and `REQ-MIG-035`.
2. *Historical Origin & Commit Trace*: Sprint 2026-41.1 (`ATT-2623`, commit `d5a9d217`), amended under `ATT-3315` in Sprint `2026-42.1`.
3. *Root Reason for Existing Formulation*: Evolutionary accretion: TCX and GPX were historically restricted to single-file `OpenDocument()` picker, preventing users from batch-importing externally copied archives via Android SAF.
4. *Preservation of Core Invariants*: Cloud authentication guards, cluster tuning sheet presentation, post-import navigation, and database deduplication remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete navigating to the Import tab,
• *When* the screen renders,
• *Then* `ImportTabContent` SHALL display three format cards: FIT, TCX, and GPX.
• *Given* any format card (FIT, TCX, GPX),
• *When* tapping the local file button,
• *Then* `OpenMultipleDocuments()` is launched, allowing selection of multiple files from local storage or cloud document providers (such as Google Drive).
• *Given* multiple files selected for import,
• *When* confirming cluster parameters in `PreImportTuningBottomSheet`,
• *Then* `viewModel.importWorkoutFiles(context, uris, format)` executes batch import with progress reporting and post-import reconciliation.
• *Given* an athlete tapping "Google Drive scannen (TCX)",
• *When* confirming cluster parameters in `PreImportTuningBottomSheet`,
• *Then* `viewModel.bulkRecoverGoogleDriveData(context, "tcx")` SHALL be dispatched.

**Invariants**: Pre-import cluster parameter tuning, cloud authentication checks, interactive post-import navigation, and multi-document picking MUST NOT be altered or regressed.

### REQ-UI-342: Jetpack Compose Text Input Stylus Handwriting NoClassDefFoundError Runtime Interception & Resilience [Verified]
- **Tests**: `TST-UI-302`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ComposeHandwritingResilience.kt`, `TrainingApplication.java`, `app/build.gradle`
- **Rationale**: The system SHALL intercept and gracefully neutralize the Android platform class linkage failure (`NoClassDefFoundError` on `android.view.inputmethod.SelectGesture`) during Jetpack Compose text input focus on fragmented Android 14+ OEM platforms (ATT-3163, Epic ATT-235).
- **Description**:
  1. *Dynamic Runtime Interception (`ComposeHandwritingResilience.kt`) (`REQ-UI-342.1`)*: At application startup (`TrainingApplication.onCreate()`), the system SHALL invoke `ComposeHandwritingResilience.install()`.
  2. *Dynamic Runtime Interception (`ComposeHandwritingResilience.kt`) (`REQ-UI-342.2`)*: On devices reporting `Build.VERSION.SDK_INT >= 34`, `ComposeHandwritingResilience` SHALL verify availability of `android.view.inputmethod.SelectGesture` via `Class.forName()`.
  3. *Dynamic Runtime Interception (`ComposeHandwritingResilience.kt`) (`REQ-UI-342.3`)*: If `SelectGesture` cannot be resolved (or throws `ClassNotFoundException` / `NoClassDefFoundError`), `ComposeHandwritingResilience` SHALL update `StylusHandwriting_androidKt.isStylusHandwritingSupported` to `false` using memory reflection/Unsafe.
  4. *Dynamic Runtime Interception (`ComposeHandwritingResilience.kt`) (`REQ-UI-342.4`)*: When `isStylusHandwritingSupported` is false, Compose text input initialization (`EditorInfo_androidKt.update`) SHALL evaluate `shouldEnableStylusHandwriting` as `false`, safely skipping `EditorInfoApi34.setHandwritingGestures` and eliminating runtime linkage crashes.
  5. *Architectural & Package Boundary Invariants (`REQ-UI-342.5`)*: The application SHALL NOT inject or shadow stub classes inside the reserved platform `android.*` namespace, preserving Android runtime integrity and classloader isolation.
  6. *Architectural & Package Boundary Invariants (`REQ-UI-342.6`)*: Text input, keyboard input methods (IME), selection, cut/copy/paste, and auto-correct across all Compose text fields in the application SHALL continue to function with zero latency or regression.
  7. *Compose Bill of Materials (BOM) Alignment (`REQ-UI-342.7`)*: The system SHALL align `androidx.compose:compose-bom` to `2026.09.00` in `app/build.gradle` and remove hardcoded version pins on Compose foundation and UI artifacts.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: New requirement addressing production crash ATT-3163.
2. *Historical Origin & Commit Trace*: Sprint 2026-41.9 (`ATT-3163`). Introduced with Jetpack Compose Foundation 1.7+ upgrade when Google added Android 14 stylus handwriting gestures via `EditorInfoApi34.setHandwritingGestures` without defensive try/catch blocks around class resolution.
3. *Root Reason for Existing Formulation*: Google assumed all Android 14+ devices provide `android.view.inputmethod.SelectGesture`. Fragmentation breaks this on certain OEM builds.
4. *Preservation of Core Invariants*: IME keyboard entry, standard text manipulation, zero namespace hijacking, and 100% test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an Android 14+ device where `android.view.inputmethod.SelectGesture` is missing from the platform framework,
• *When* `TrainingApplication.onCreate()` initializes and any non-password text field in Compose receives user focus,
• *Then* `EditorInfoApi34.setHandwritingGestures` is safely bypassed, no `NoClassDefFoundError` is thrown, and the keyboard/IME input connection is successfully established.
• *Given* an Android 14+ device with full native stylus handwriting support,
• *When* `ComposeHandwritingResilience.install()` runs,
• *Then* `SelectGesture` is resolved without error and stylus handwriting gestures remain enabled.
• *Given* `ComposeHandwritingResilienceTest.kt`,
• *When* running unit tests,
• *Then* safe probe execution, fallback handling, and idempotent state mutation are validated with 100% pass rate.

**Invariants**: No platform namespace hijacking, caller stability for all text fields, and 100% clean-room test pass rate MUST NOT be broken.

---

## 5. Retired & Superseded Requirements (Traceability Archive)
*No retired or superseded requirements currently archived in this shard; future retired/superseded IDs SHALL be archived here per `REQ-PRO-161.3`.*

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-18 | AI Agent (`ATT-8206`) | `ATT-8206` | Split oversized shard into compliant sub-shard (<= 4,000 lines, `REQ-PRO-093.4`, `REQ-PRO-127.3`). |
| `1.0.2` | 2026-11-23 | AI Agent 1 (`ATT-9065`) | `ATT-9065` | Refined `REQ-UI-353` for durable outer-scope DataStore suppression, synchronous dismissal guard, and cold-start hydration gate; promoted to `[Verified]`. |
| `1.0.3` | 2026-11-26 | Lane 2 Author (`ATT-9717`, `--as agent1`) | `ATT-9717` | Amended `REQ-UI-344` (`[Verified]`): updated fresh-install default tab toggle matrix (`SHOW_LIVE_CLIMBS = 1` on compact 2-row `Map`, `SHOW_MMP_CURVE = 1` on `BIKE_POWER` `Power+`, `DB_VERSION = 22` non-destructive upgrade preservation), verified by `102/102 PASS` targeted suites + live `emulator-5554` verification (`docs/engineering/tickets/ATT-9717.md`). |
| `1.0.4` | 2026-11-28 | Lane 3 Author (`ATT-9816`, `--as agent1`) | `ATT-9816` | Reinforced `REQ-UI-355` (`[Verified]`): sanitized recorded live `pathPoints` via `ElevationProfilePathSanitizer.sanitizeMonotonicPathPoints` in `TrackingElevationProfileResolver` & `ElevationProfile` and increased `SensorGridScreen` portrait floating-button clearance to `FLOATING_ACTION_BUTTON_BOTTOM_CLEARANCE = 88.dp`, verified by `59/59` targeted unit/Compose tests + Light/Dark `411.dp` & live `emulator-5554` screenshots (`docs/engineering/test_evidence/tickets/ATT-9816/`). |
| `1.0.5` | 2026-12-03 | Lane 1 Author (`ATT-10019`, `--as agent1`) | `ATT-10019` | Amended `REQ-UI-319` (`[Verified]`): unified overlap-aware Strava segment dashing (`isDashed = true`, `hasSolidBase = false` strictly when overlapping a displayed Planned Route, Climb, Tracked Workout, or Live Track; solid everywhere else) via `SegmentOverlapMatcher.kt` across `RouteOnMapScreen`, `TrackOnMapAftermathViewModel`, `MapFragmentWithTrackViewModel`, `TrackingMapStateFlowBuilder`, `SegmentOnMapScreen`, and `MapLayers.kt`, verified by `41/41 PASS` targeted unit tests + `:app:detekt` `0` issues + live `emulator-5554` Monaco Offline OSM Light/Dark screenshots (`docs/engineering/test_evidence/tickets/ATT-10019/`). |
| `1.0.6` | 2026-12-04 | Lane 2 Author (`ATT-10019`, `--as agent1`) | `ATT-10019` | Reworked `REQ-UI-319` (`[Verified]`) per PO Review (2026-12-03): reverted whole-segment boolean `SegmentOverlapMatcher.kt` (`d1b3c8fd`) and restored the zero-overhead two-layer X-Ray z-index sandwich (`SEGMENT_BASE_Z_INDEX = 4.0f` strictly above Offline OSM `-100f`/heatmaps `0f` and below all routes `>= 5f`, tracks `>= 10f`, clusters `12f`, and climbs `28f`; `SEGMENT_Z_INDEX = 30.0f` dashed `[Dash(20f), Gap(15f)]`) with complementary inverse-dash base (`SEGMENT_INVERSE_DASH_PATTERN = [Gap(20f), Dash(15f)]`) for semi-transparent `alpha < 1.0f` segments eliminating alpha double-darkening; verified by `56/56 PASS` targeted unit/contract tests + `:app:detekt` `0` issues + 2x-inspected live `emulator-5554` Monaco Offline OSM Light/Dark partial-overlap & contextual screenshots (`docs/engineering/test_evidence/tickets/ATT-10019/`). |
| `1.0.7` | 2026-12-07 | Lane 3 Author (`ATT-10078`, `--as agent1`) | `ATT-10078` | Amended `REQ-UI-319` (`[Verified]`): extended the two-layer X-Ray z-index sandwich to Climbs (`CLIMB_BASE_Z_INDEX = 4.5f` strictly above `SEGMENT_BASE_Z_INDEX = 4.0f` and below all routes `>= 5f`/tracks `>= 10f`/clusters `12f`; `CLIMB_Z_INDEX = 28.0f` dashed `[Dash(20f), Gap(20f)]` with complementary inverse-dash `[Gap(20f), Dash(20f)]` anti-double-darkening for `alpha < 1.0f`) so climbs remain solid on bare maps while exposing underlying routes/tracks on overlapping stretches; verified by `52/52 PASS` across 9 targeted suites + `:app:detekt` `0` issues + live `emulator-5554` Light & Dark screenshots inspected via `read_file` (`docs/engineering/test_evidence/tickets/ATT-10078/`). |
| `1.0.8` | 2026-12-16 | Lane 3 Author (`ATT-10447`, `--as agent1`) | `ATT-10447` | Wave 4 (`ATT-10447`): Restructured all 75 requirements into 4 feature capability sections + Traceability Archive, backfilled missing `- **Description**:` fields, decomposed multi-`SHALL` clauses (`Q2`), and removed `Q3`/`Q4` leakage. |
