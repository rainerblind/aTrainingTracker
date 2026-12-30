# Living Requirements: Settings, Profiles & Localization (Part 1 of 2)

**Document ID**: `DOC-REQ-SET-P1`  
**Version**: 1.0.0  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  

**Domain**: `settings_profiles_part1`  
**Prefixes**: `LOC`, `MON`, `PRI`, `SET`  
**Scope**: Athlete settings, bike/sensor profiles, privacy zones, data stores, monetization, and 9-locale parity.  
**Total Requirements**: 113

---

## 1. Settings Navigation, Preferences & DataStore Architecture

---

### REQ-SET-005: Global Unit Support (Metric/Imperial) [Implemented]
- **Tests**: `TST-NAV-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MyUnits.java`, `MyHelper.java`
- **Rationale**: The system SHALL support both Metric and Imperial unit systems globally across all modules (Tracking, Aftermath, Periods, WorkoutClusters, and Settings). All user-facing values, entry fields, and visualizations SHALL adapt dynamically to the user's unit preference.
- **Description**:
  1. *Global Metric & Imperial Unit Support (`REQ-SET-005.1`)*: The system SHALL support both Metric and Imperial unit systems globally across all modules (Tracking, Aftermath, Periods, WorkoutClusters, and Settings).
  2. *Dynamic Unit-Aware Display & Input Adaptation (`REQ-SET-005.2`)*: All user-facing values, entry fields, and visualizations SHALL adapt dynamically to the user's unit preference.

### REQ-SET-050: Navigation Drawer Structure [Implemented]
- **Tests**: `TST-NAV-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `main_navigation_drawer.xml`, `MainActivityWithNavigation.kt`, `ui/settings/`
- **Rationale**: The navigation drawer SHALL be organized into logical hubs: Training, Spatial, Equipment, Ecosystem, and System. Key management features (Sport Types, Training Zones, Strava, Dropbox, Export) SHALL be individual first-class items in the drawer.
- **Description**:
  1. *Logical Navigation Drawer Hub Grouping (`REQ-SET-050.1`)*: The navigation drawer SHALL be organized into logical hubs: Training, Spatial, Equipment, Ecosystem, and System.
  2. *First-Class Management Drawer Entries (`REQ-SET-050.2`)*: Key management features (Sport Types, Training Zones, Strava, Dropbox, Export) SHALL be individual first-class items in the drawer.
  3. *Individual Technical Settings Drawer Access (`REQ-SET-050.3`)*: Technical application settings (Units, Search, Display, Tracking Tabs) SHALL also be accessible as individual drawer items.

### REQ-SET-051: Direct Tracking Tab Selection [Implemented]
- **Tests**: `TST-NAV-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MainActivityWithNavigation.kt`, `ActivityTypeSelectionDialog.kt`
- **Rationale**: The system SHALL provide a modal interface for Activity Type selection accessible directly from the navigation drawer. Upon selection, the system SHALL launch the dedicated configuration cockpit for the chosen Activity Type.
- **Description**:
  1. *Navigation-Drawer Activity Type Selection Modal (`REQ-SET-051.1`)*: The system SHALL provide a modal interface for Activity Type selection accessible directly from the navigation drawer.
  2. *Dedicated Activity Cockpit Launch (`REQ-SET-051.2`)*: Upon selection, the system SHALL launch the dedicated configuration cockpit for the chosen Activity Type.

### REQ-SET-052: Modal Display Settings & Synchronized Preference State [Verified]
- **Tests**: `TST-NAV-004`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `DisplaySettingsDialog.kt`, `DisplaySettingsDialog.kt`, `MainActivityWithNavigation.kt`, `TrainingApplication.java`
- **Rationale**: The system SHALL provide direct access to display-related preferences (`forcePortrait`, `keepScreenOn`, `noUnlocking`) via a modal dialog (`DisplaySettingsDialog`) triggered from the navigation drawer (`DisplaySettingsDialogFragment`).
- **Description**:
  1. *Default State Synchronization (`REQ-SET-052.1`)*: The display settings dialog SHALL initialize switch states using `TrainingApplication.DEFAULT_DISPLAY_OPTIONS` (with `forcePortrait`, `keepScreenOn`, and `noUnlocking` all enabled) whenever the preference key `pref_display_options` is not explicitly persisted in `SharedPreferences`.
  2. *Default State Synchronization (`REQ-SET-052.2`)*: The visual switch state in the dialog SHALL match the runtime evaluation of `TrainingApplication.forcePortrait()`, `TrainingApplication.keepScreenOn()`, and `TrainingApplication.NoUnlocking()`.
  3. *Atomic State Hoisting (`REQ-SET-052.3`)*: The dialog state SHALL be hoisted at the dialog root to ensure toggling any display switch atomically updates the option set and persists it to `SharedPreferences` without dropping or reverting toggles made to sibling switches.
  4. *Bidirectional Dynamic Window & Orientation Application (`REQ-SET-052.4`)*: When display options are modified or the dialog is dismissed, the host activity (`MainActivityWithNavigation`) SHALL immediately and dynamically apply the settings: `keepScreenOn`: Sets `window.decorView.keepScreenOn` to the matching boolean value; `noUnlocking`: When enabled, adds `WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED`; when disabled, explicitly clears `FLAG_SHOW_WHEN_LOCKED`; `forcePortrait`: When enabled, sets `requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT`; when disabled, explicitly resets `requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED`.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh install or an environment where `pref_display_options` has not been modified,
• *When* the user opens the Display Settings dialog from the navigation drawer,
• *Then* all three switches ("force portrait", "keep screen on", "keep screen unlocked") SHALL be displayed in the ON (checked) state.
• *Given* the Display Settings dialog,
• *When* the user toggles "keep screen on" to OFF and then toggles "keep screen unlocked" to OFF,
• *Then* both settings SHALL remain OFF, and SharedPreferences SHALL contain only `["forcePortrait"]`.
• *When* the user disables "force portrait",
• *Then* the activity orientation lock SHALL be released (`SCREEN_ORIENTATION_UNSPECIFIED`) dynamically without requiring an activity restart.
**Invariants**: The SharedPreferences key `pref_display_options`, option string literals (`forcePortrait`, `keepScreenOn`, `noUnlocking`), and backward-compatible reading of existing user preferences MUST NOT change.

### REQ-SET-053: Modal Units Selection [Implemented]
- **Tests**: `TST-NAV-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MainActivityWithNavigation.kt`, `UnitsSettingsDialog.kt`
- **Rationale**: The system SHALL provide direct access to global unit system settings (Metric/Imperial) via a modal dialog triggered from the navigation drawer.
- **Description**: The system SHALL provide direct access to global unit system settings (Metric/Imperial) via a modal dialog triggered from the navigation drawer.

### REQ-SET-054: Modal Export Configuration [Implemented]
- **Tests**: `TST-NAV-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MainActivityWithNavigation.kt`, `StravaSettingsDialog.kt`, `DropboxSettingsDialog.kt`, `GoogleDriveSettingsDialog.kt`
- **Rationale**: The system SHALL provide direct access to file export preferences (TCX, GPX, and cloud export formats) via a modal dialog triggered from the navigation drawer.
- **Description**: The system SHALL provide direct access to file export preferences (TCX, GPX, and cloud export formats) via a modal dialog triggered from the navigation drawer.

### REQ-SET-055: Modular Settings Architecture [Implemented]
- **Tests**: `TST-INT-008`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `ui/settings/`, `MainActivityWithNavigation.kt`
- **Rationale**: The system's settings configuration SHALL follow a modular architectural pattern. All settings-related UI components SHALL reside within dedicated functional sub-packages under `ui.settings` (e.g., `display`, `units`, `export`).
- **Description**:
  1. *Modular Settings Architecture (`REQ-SET-055.1`)*: The system's settings configuration SHALL follow a modular architectural pattern.
  2. *Dedicated Settings Sub-Package Organization (`REQ-SET-055.2`)*: All settings-related UI components SHALL reside within dedicated functional sub-packages under `ui.settings` (e.g., `display`, `units`, `export`).
  3. *Decommissioning of Legacy Preference XML (`REQ-SET-055.3`)*: The system SHALL NOT contain redundant preference fragments or legacy XML configurations that are no longer active in the primary navigation flow.

### REQ-SET-073: Dedicated Advanced Tuning Preferences Screen with Parameter Clamping and Reset-to-Defaults [Verified]
- **Tests**: `TST-SET-062`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TuningPreferencesDataStore.kt`, `AdvancedTuningScreen.kt`, `BatterySaverController.kt`, `BatterySaverStateMachine.kt`, `SpeedAndLocationDevice.java`, `VerticalSpeedAndSlopeDevice.java`
- **Rationale**: The system SHALL provide an isolated, expert-level configuration screen for sensor filtering heuristics and AMOLED battery saver parameters, featuring strict value clamping and factory reset capabilities.
- **Description**:
  1. *Dedicated Navigation & Modal Integration (`REQ-SET-073.1`)*: The system SHALL provide a dedicated navigation drawer item `R.id.drawer_advanced_tuning` under `drawer__settings`, mapping to `SettingsBottomSheetType.ADVANCED_TUNING` in `NavRoutes.kt`.
  2. *Dedicated Navigation & Modal Integration (`REQ-SET-073.2`)*: The Display Settings dialog (`DisplaySettingsDialog.kt`) SHALL also provide an explicit navigation link to launch the Advanced Tuning screen.
  3. *Dedicated Navigation & Modal Integration (`REQ-SET-073.3`)*: The screen SHALL render a prominent advisory warning notice card informing users that parameters alter core tracking heuristics and battery performance.
  4. *Configurable Parameter Scope & Clamping Invariants (`REQ-SET-073.4`)*: Tuning preferences SHALL enforce bounded configuration and clamping rules across: *Full Dimming Brightness*: Configurable between 5% and 50% (`0.05f .. 0.50f`), default 25% (`0.25f`). Clamped above the 5% safety floor; *Medium Dimming Brightness*: Configurable between 20% and 90% (`0.20f .. 0.90f`), default 50% (`0.50f`). Clamped $\ge$ full dimming brightness; *Flat Slope Cutoff*: Configurable between 0.0% and 5.0% (`0.0f .. 5.0f`), default 2.0%; *Steep Slope Cutoff*: Configurable between 2.0% and 15.0% (`2.0f .. 15.0f`), default 5.0%. Clamped $\ge$ flat slope cutoff; *Wake-up Duration*: Configurable between 5s and 60s (`5 .. 60`), default 15s; *Downward Damping Delay*: Configurable between 1s and 15s (`1 .. 15`), default 3s; *GPS Accuracy Threshold*: Configurable between 10m and 500m (`10.0f .. 500.0f`), default 200m; *Altitude Smoothing Window*: Configurable between 5s and 60s (`5 .. 60`), default 21s; *Slope Minimum Speed*: Configurable between 0.2 m/s and 2.0 m/s (`0.2f .. 2.0f`), default 0.5 m/s.
  5. *Contextual Documentation & Factory Reset (`REQ-SET-073.5`)*: Each tuning item SHALL display an explanatory helper text detailing its algorithmic effect and default value tag (`Standard: X`).
  6. *Contextual Documentation & Factory Reset (`REQ-SET-073.6`)*: The bottom action row SHALL include a prominent single-tap action to restore all parameters atomically to factory defaults.
  7. *Reactive Architecture & Synchronous Java Bridge (`REQ-SET-073.7`)*: Tuning values SHALL persist via the unified `user_settings` DataStore (`TuningPreferencesDataStore.kt`) emitting typed Kotlin `Flow`s.
  8. *Reactive Architecture & Synchronous Java Bridge (`REQ-SET-073.8`)*: Active tracking controllers (`BatterySaverController.kt`, `BatterySaverStateMachine.kt`) and sensor drivers (`SpeedAndLocationDevice.java`, `VerticalSpeedAndSlopeDevice.java`) SHALL adopt parameter changes immediately without app restart.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-SET-052` (Display settings modal), `ATT-1268` (AMOLED Battery Saver), and `SpeedAndLocationDevice.java` / `VerticalSpeedAndSlopeDevice.java` constant literals.
2. *Historical Origin & Commit Trace*: `ATT-1268` (`dimmingLevel` hardcoding), `VerticalSpeedAndSlopeDevice` (`cAltitudeFilter = 21`, `MIN_SPEED = 0.5`), and `SpeedAndLocationDevice` (`ACCURACY_THRESHOLD = 200`).
3. *Root Reason for Existing Formulation*: Constants were embedded directly in device drivers and controllers during initial prototyping without a unified preferences schema or UI.
4. *Preservation of Core Invariants*: Minimum brightness safety floors (5%), division-by-zero guards on minimum speed ($\ge 0.2\text{ m/s}$), and atomic factory reset safeguards prevent corrupted state or unreadable displays.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the navigation drawer or Display Settings dialog,
• *When* the athlete selects "Advanced Tuning",
• *Then* `AdvancedTuningDialog` SHALL open displaying the advisory warning card and all tuning sliders with default values indicated.
• *When* the athlete adjusts any slider (e.g. GPS Accuracy to 50m) and saves,
• *Then* `TuningPreferencesDataStore` SHALL persist the clamped value, and active tracking components SHALL immediately apply the updated parameter.
• *When* the athlete taps "Reset to Defaults",
• *Then* all tuning parameters SHALL atomically revert to factory defaults and the UI controls SHALL update immediately.

**Invariants**: Safety floor 5% brightness, positive non-zero speeds ($\ge 0.2\text{ m/s}$), non-inverted slope/brightness thresholds, and 9-language localization parity MUST be preserved.

### REQ-SET-074: Expert Settings Drawer Positioning, Localization & 50m Default GPS Tolerance [Verified]
- **Tests**: `TST-SET-063`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `AppNavigationDrawer.kt`, `TuningPreferencesDataStore.kt`, `strings.xml`
- **Rationale**: The system SHALL sequester expert-level tuning preferences into a dedicated section at the bottom of the navigation drawer, align terminology to "Expert Settings" across 9 languages, and tighten default GPS accuracy tolerance to 50 meters (ATT-1646).
- **Description**:
  1. *Dedicated Bottom Drawer Section (`REQ-SET-074.1`)*: In `createDrawerGroups`, the navigation item `R.id.drawer_advanced_tuning` SHALL be removed from `drawer__settings` and placed into a dedicated, final `DrawerGroup` situated at the bottom of the drawer.
  2. *Dedicated Bottom Drawer Section (`REQ-SET-074.2`)*: The dedicated section SHALL use header string resource `R.string.drawer__expert_settings`.
  3. *Dedicated Bottom Drawer Section (`REQ-SET-074.3`)*: The automatic horizontal divider preceding the final group SHALL visually separate expert settings from standard user preferences.
  4. *Naming & 100% 9-Language Localization Parity (`REQ-SET-074.4`)*: Terminology across all dialogs and drawer items SHALL use "Expert Settings" (*Experten-Einstellungen*) consistently across all 9 supported locales.
  5. *Naming & 100% 9-Language Localization Parity (`REQ-SET-074.5`)*: String resources `drawer__expert_settings`, `advanced_tuning_title`, and `advanced_tuning_open` SHALL be updated across all 9 supported locales (DE, EN, ES, FR, IT, JA, NL, PL, PT).
  6. *Default GPS Accuracy Tolerance (`REQ-SET-074.6`)*: `TuningPreferencesDefaults.GPS_ACCURACY_THRESHOLD_M` SHALL be standardized to `50.0f` (reduced from `200.0f`).
  7. *Default GPS Accuracy Tolerance (`REQ-SET-074.7`)*: Fresh application installations and factory resets via `resetToDefaults()` SHALL initialize `gpsAccuracyThresholdMeters` to `50.0f`.
  8. *Preservation of Core Invariants (`REQ-SET-074.8`)*: The system SHALL preserve existing invariants: navigation item ID `R.id.drawer_advanced_tuning` and bottom sheet route mapping `SettingsBottomSheetType.ADVANCED_TUNING` remain identical; DataStore preference keys (`tuning_gps_accuracy_threshold`) and slider clamping bounds ($10.0\text{m} .. 500.0\text{m}$) remain 100% intact; Saved custom athlete preferences are strictly preserved across upgrades.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-SET-073` (*Dedicated Advanced Tuning Preferences Screen with Parameter Clamping and Reset-to-Defaults*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1304` (Sprint `2026-40.4`).
3. *Root Reason for Existing Formulation*: In `ATT-1304`, the tuning item was grouped inside general settings for speed of implementation, and the GPS default was inherited from legacy constants (`SpeedAndLocationDevice.ACCURACY_THRESHOLD = 200`).
4. *Refinement Reason*: Post-sprint user review determined that German "Erweiterte Abstimmung" was unnatural, mixing expert controls with standard settings created user confusion, and 50m provides significantly cleaner GPS tracks out-of-the-box.
5. *Preservation of Core Invariants*: Safety clamping, factory reset mechanics, non-blocking DataStore persistence, and 9-language translation parity are fully maintained.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete opening the navigation drawer,
• *When* inspecting the categories,
• *Then* "Experten-Einstellungen" (or "Expert Settings") SHALL appear as a dedicated category at the very bottom of the drawer, separated by a horizontal divider below general settings, containing the `drawer_advanced_tuning` item.
• *Given* the application running in any of the 9 supported locales,
• *When* viewing the drawer section title, dialog header, or trigger button,
• *Then* the label SHALL display the localized "Expert Settings" string without missing translations.
• *Given* a new installation or an athlete tapping "Standard wiederherstellen",
• *When* inspecting `gpsAccuracyThresholdMeters`,
• *Then* the threshold SHALL evaluate to `50.0m` (`50.0f`).

**Invariants**: Navigation route mapping, DataStore keys, slider clamping, and factory reset behavior MUST be preserved.

### REQ-SET-075: Dedicated Workout Route Clustering & Locations Section in Advanced Settings, Configurable Score & Favorite-Locations Thresholds, Single Source of Truth, and Modularity Preservation [Verified]
- **Tests**: `TST-SET-077`, `TST-UI-318`, `TST-UI-321`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ClusterTuningSection.kt`, `WorkoutClustersTabsScreen.kt`, `WorkoutClustersScreen.kt`, `ClusterTuningContent.kt`, `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `TuningPreferencesDataStore.kt`, `TuningPreferencesDefaults.kt`
- **Rationale**: The system SHALL consolidate the canonical configuration of workout route clustering algorithmic parameters into Advanced Settings (`AdvancedTuningScreen.kt` / `AdvancedTuningScreen.kt`) as a dedicated modular accordion section, adhering to the Single Source of Truth and DRY principles (Rule 36), and SHALL provide a user-configurable cluster assignment score threshold (default 1.2f, range 0.5f..2.5f, step 0.1f) in `ClusterTuningContent.kt` and `PreImportTuningBottomSheet` (ATT-3355, amended by ATT-3452 and ATT-5559, amending `REQ-SET-010` and `REQ-SET-065`, superseding `REQ-SET-014`, referencing `REQ-UI-357`).
- **Description**:
  1. *Modular Accordion Section Architecture (`REQ-SET-075.1`)*: The system SHALL add `ROUTE_CLUSTERING` to `TuningSection` enum in `AdvancedTuningAccordion.kt`, positioned in Phase C (History, Routes & Post-Workout) between `WORKOUT_MASKS_CARDS` and `AFTERMATH_ANALYSIS`.
  2. *Modular Accordion Section Architecture (`REQ-SET-075.2`)*: The system SHALL create `ClusterTuningSection.kt` under `ui.settings.tuning.categories`, hosting the clustering parameters UI.
  3. *Modular Accordion Section Architecture (`REQ-SET-075.3`)*: The accordion card SHALL render `Icons.Default.Hub`, localized title `R.string.tuning_cat_route_clustering` (EN: "Route & Workout Clustering", DE: "Routen- & Workout-Clustering"), animated chevron rotation, and initially collapsed state (`emptySet()`).
  4. *Modular Accordion Section Architecture (`REQ-SET-075.4`)*: `TuningSubtitleFormatter` SHALL provide `formatClusterTuningSubtitle(...)`, generating a live formatted summary string of active tolerances and toggles (e.g. `End: 200m · Apex: 400m · Dist: 20% · Alt: 400m` in metric mode, or imperial equivalent with mi/ft).
  5. *Single Source of Truth, DRY Refactoring & Header Tuning Elimination (`REQ-SET-075.5`)*: The shared UI controls and validation logic SHALL be encapsulated in `ClusterTuningContent.kt` (< 250 lines), shared identically with zero code or layout duplication.
  6. *Single Source of Truth, DRY Refactoring & Header Tuning Elimination (`REQ-SET-075.6`)*: The cluster tuning settings icon button (`onTuneClick`) SHALL be completely removed from `WorkoutClustersTabsScreen.kt`, and `ClusterTuningContent.kt`, `ClusterTuningSection.kt`.
  7. *Single Source of Truth, DRY Refactoring & Header Tuning Elimination (`REQ-SET-075.7`)*: `isTuning` state handling SHALL be excised from `WorkoutClustersScreen.kt` in favor of centralized Advanced Settings.
  8. *Single Source of Truth, DRY Refactoring & Header Tuning Elimination (`REQ-SET-075.8`)*: `ImportBackupTabsScreen.kt` SHALL consume `ClusterTuningContent` for pre-import sensitivity adjustments.
  9. *DataStore, Defaults & Atomic Factory Reset Integration (`REQ-SET-075.9`)*: `TuningPreferencesDefaults` SHALL define defaults: `CLUSTER_TOL_ENDPOINTS = 200f`, `CLUSTER_TOL_APEX = 400f`, `CLUSTER_TOL_DISTANCE = 0.20f`, `CLUSTER_TOL_ALTITUDE_POS = 400f`, `CLUSTER_USE_SPORT_TYPE = true`, `CLUSTER_USE_ALTITUDE_POS = true`, and `CLUSTER_SCORE_THRESHOLD = 1.2f` (range `0.5f..2.5f`, step `0.1f`, ATT-5559).
  10. *DataStore, Defaults & Atomic Factory Reset Integration (`REQ-SET-075.10`)*: `TuningConfig` SHALL incorporate these 7 clustering parameters.
  11. *DataStore, Defaults & Atomic Factory Reset Integration (`REQ-SET-075.11`)*: `TuningPreferencesDataStore` SHALL manage persistence, updating both DataStore and `TrainingApplication.cSharedPreferences` (`SP_CLUSTER_SCORE_THRESHOLD = "cluster_score_threshold"`, with `getClusterScoreThreshold()` and `setClusterScoreThreshold(float)`) synchronously on save to ensure background services (`WorkoutClusterEngine`, `LegacyImportEngine`, `TrackerService`) read updated values immediately.
  12. *DataStore, Defaults & Atomic Factory Reset Integration (`REQ-SET-075.12`)*: Invoking "Auf Standardwerte zurücksetzen" (Reset to Defaults) in Advanced Settings SHALL atomically reset clustering tolerances and the score threshold to their canonical factory defaults.
  13. *Dedicated Recalculate Action, Material 3 Confirmation Guard & Concurrency Isolation (`REQ-SET-075.13`)*: `ClusterTuningSection.kt` SHALL host a dedicated "Recalculate All Clusters" button (`R.string.cluster_tuning_recalculate_button`); Tapping the button opens a modal Material 3 confirmation `AlertDialog` (`containerColor = MaterialTheme.colorScheme.surface`, `tonalElevation = 0.dp`) displaying `R.string.cluster_tuning_warning` with high-contrast error confirmation action and cancel dismissal; Recalculation executes asynchronously via singleton `WorkoutClusterRepository.getInstance(context).recalculateClustersWithProgress()`, decoupled from UI Composable lifecycles; While active (`migrationStatus != null`), the recalculate button is disabled and displays `CircularProgressIndicator` alongside `R.string.cluster_tuning_recalculating`, and all tolerance sliders are disabled (`enabled = false`) to prevent concurrent modification; Process-death recovery is guaranteed by the self-healing bootstrapper in `WorkoutClusterRepository.refreshClusters()`.
  14. *Cluster Assignment Score Threshold & Master Sensitivity Coupling (`REQ-SET-075.14`)*: `WorkoutClusterEngine.suggestCluster` SHALL evaluate candidate clusters against `scoreThreshold` (`it.second < scoreThreshold`), resolving the threshold dynamically via `runCatching { TrainingApplication.getClusterScoreThreshold().toDouble() }.getOrDefault(1.2)` to ensure static mock resilience in testing.
  15. *Cluster Assignment Score Threshold & Master Sensitivity Coupling (`REQ-SET-075.15`)*: `ClusterTuningContent.kt` SHALL incorporate `clusterScoreThreshold` into the derived master sensitivity slider calculation, mapping the threshold across its `0.5f..2.5f` range to normalize sensitivity.
  16. *Cluster Assignment Score Threshold & Master Sensitivity Coupling (`REQ-SET-075.16`)*: `ClusterTuningContent.kt` SHALL render a dedicated `TuningSliderItem` for `clusterScoreThreshold` with localized title `R.string.cluster_tuning_score_threshold_label`, step `0.1f`, formatted value `String.format(locale, "%.1f", scoreThreshold)`, and helper text `R.string.cluster_tuning_score_threshold_helper` ("Lower = stricter matching · Higher = more tolerant").
  17. *Cluster Assignment Score Threshold & Master Sensitivity Coupling (`REQ-SET-075.17`)*: `WorkoutClusterRepository.recalculateClustersAsync` SHALL accept and persist `scoreThreshold: Float? = null` alongside spatial tolerances prior to recalculation.
  18. *Shared Favorite-Locations Minimum-Starts Threshold (`REQ-SET-075.18`)*: `TuningPreferencesDefaults` SHALL define `DEFAULT_KNOWN_LOCATIONS_MIN_STARTS = 5`, `MIN_KNOWN_LOCATIONS_MIN_STARTS = 1`, `MAX_KNOWN_LOCATIONS_MIN_STARTS = 20`, and `STEP_KNOWN_LOCATIONS_MIN_STARTS = 1`.
  19. *Shared Favorite-Locations Minimum-Starts Threshold (`REQ-SET-075.19`)*: `TuningConfig` and `TuningPreferencesDataStore` SHALL persist `knownLocationsMinStarts` (`KEY_KNOWN_LOCATIONS_MIN_STARTS = intPreferencesKey("tuning_known_locations_min_starts")`, clamped to `1..20`, registered in `ALL_KEYS` so *Reset to Defaults* atomically restores `5`, and exposed via reactive `knownLocationsMinStartsFlow` and `updateKnownLocationsMinStarts(Int)`).
  20. *Shared Favorite-Locations Minimum-Starts Threshold (`REQ-SET-075.20`)*: `ClusterTuningSection.kt` SHALL host a canonical integer `TuningSliderItem` (`1..20`, `steps = 18`, default `5`) separated from clustering controls by a `HorizontalDivider` and localized `R.string.known_locations_title` subheader, displaying the current integer threshold (`R.string.filter_min_starts_chip_format`), directional helper copy (`R.string.tuning_known_locations_min_starts_helper`), and default label (`R.string.tuning_default_format`), with 100% 9-locale parity and zero inline emojis.
  21. *Preservation of Invariants & Modularity (`REQ-SET-075.21`)*: All 7 parameters, SharedPreferences keys (`clusterTolEndpoints`, `clusterTolApex`, `clusterTolDistance`, `clusterTolAltitudePos`, `clusterUseSportType`, `clusterUseAltitudePos`, `cluster_score_threshold`), default values, and range validations SHALL NOT be altered.
  22. *Preservation of Invariants & Modularity (`REQ-SET-075.22`)*: Modularity invariant: Every source file in `ui.settings.tuning` SHALL remain modular size bounds (`AdvancedTuningModularityTest`); 100% 9-language translation parity maintained across EN, DE, ES, FR, IT, JA, NL, PL, PT.
- **Tickets**: `ATT-3355`, `ATT-3452`, `ATT-5559`, `ATT-10326`
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-010` (*Tuning Parameters UI*), `REQ-SET-065` (*Altitude Extrema-Aware 3D Route Clustering & Database Migration*), `REQ-SET-075` (*Dedicated Route Clustering Section in Advanced Settings*), and `REQ-MIG-012` (*Pre-Import Sensitivity Tuning*), supersedes `REQ-SET-014` (*Auto-Dismiss Tuning UI*), integrating with `REQ-UI-357` (*Dedicated Full-Screen Advanced Settings Screen Architecture*).
2. *Historical Origin & Commit Trace*: Sprint 2026-40.2 (`REQ-SET-010`, `REQ-SET-014`), Sprint 2026-40.5 (`ATT-502` / `ATT-503`, `REQ-SET-065`), Sprint 2026-40.8 (`REQ-UI-222`), Sprint 2026-42.1 (`ATT-3344`, `REQ-UI-357`; `ATT-3355`, `REQ-SET-075`), Sprint 2026-42.2 (`ATT-3452`), Sprint 2026-45.8 (`ATT-5559`).
3. *Root Reason for Existing Formulation*: Route clustering originally hardcoded an internal candidate similarity cutoff of `1.0` in `WorkoutClusterEngine.kt`, established during initial route clustering implementation when routes were assumed to be near-identical traces. In practice, slight GPS jitter, elevation variations, or differing recording devices on identical real-world courses regularly produce composite similarity scores between 1.01 and 1.20, causing false-negative cluster rejections and redundant manual naming dialogs. ATT-5559 introduces an overarching configurable score threshold (default 1.2f, range 0.5f..2.5f) to accommodate real-world GPS variance without altering individual component tolerance geometries.
4. *Preservation of Core Invariants*: Parameter keys, storage semantics in `TrainingApplication.java`, value ranges, spatial normalization bounds, sport type firewall (`REQ-SET-064`), 3D altitude extrema logic (`REQ-SET-065`), modularity < 400 lines, and 9-language translation parity remain 100% strictly intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the athlete browsing Advanced Settings ("Erweiterte Einstellungen") or Pre-Import Tuning,
• *When* viewing the route clustering parameters,
• *Then* a dedicated slider for "Cluster-Zuordnung Schwellenwert" (`cluster_tuning_score_threshold_label`) is rendered with range `0.5` to `2.5`, step `0.1`, default `1.2`, and directional helper text ("Lower = stricter matching · Higher = more tolerant").
• *Given* an athlete adjusting the cluster score threshold,
• *When* saving or completing pre-import tuning,
• *Then* `clusterScoreThreshold` is persisted to DataStore and SharedPreferences (`cluster_score_threshold`) and immediately utilized during workout clustering and import matching.
• *Given* an imported or completed workout with composite cluster similarity score of `1.15`,
• *When* evaluated by `WorkoutClusterEngine.suggestCluster` with default threshold `1.2`,
• *Then* the workout SHALL be matched to the existing cluster candidate instead of being rejected as unclustered.
• *Given* an active cluster recalculation in progress,
• *Then* recalculation runs in the repository coroutine scope decoupled from UI navigation, the recalculate button and all sliders (including score threshold) are disabled with progress feedback.
• *Given* an athlete invoking "Auf Standardwerte zurücksetzen" (Reset to Defaults),
• *Then* `clusterScoreThreshold` is reset to its canonical default of `1.2f`.

**Invariants**: Parameter ranges, DataStore keys, warning card, factory reset, zero tonal elevation, 400-line file limit, and 9-language localization parity MUST NOT be broken.

### REQ-SET-076: Red Cluster Recalculate Button and Direct Advanced Settings Deep-Link from Favorite Routes [Verified]
- **Tests**: `TST-SET-076`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ClusterTuningSection.kt`, `ClusterInfoDialog.kt`, `WorkoutClustersTabsScreen.kt`, `WorkoutClustersScreen.kt`, `ATrainingTrackerApp.kt`, `WorkoutClustersScreen.kt`
- **Rationale**: The system SHALL style the cluster recalculate action button in red to communicate its destructive nature with accessible progress contrast, and SHALL provide an educational description and direct navigation deep-link from the Favorite Routes info dialog to Advanced Settings (ATT-3492, amending `REQ-SET-075` and `REQ-UI-149`).
- **Description**:
  1. *Material 3 Error Styling & Accessibility for Recalculate Button (`REQ-SET-076.1`)*: The "Recalculate All Clusters" button (`R.string.cluster_tuning_recalculate_button`) in Advanced Settings Section 6 (`ROUTE_CLUSTERING`) SHALL use Material 3 error button colors (`colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError, disabledContainerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.6f), disabledContentColor = MaterialTheme.colorScheme.onError)`).
  2. *Material 3 Error Styling & Accessibility for Recalculate Button (`REQ-SET-076.2`)*: When recalculation is active (`isRecalculating == true`), the spinning `CircularProgressIndicator` SHALL be styled with `color = MaterialTheme.colorScheme.onError` to satisfy WCAG 2.1 contrast against the error container.
  3. *Educational Description & Direct Navigation Deep-Link (`REQ-SET-076.3`)*: Section 4 of `ClusterInfoDialog` ("Sensitivity & Parameter Tuning" / `cluster_info_tuning_title`) SHALL update its description (`cluster_info_tuning_desc`) to state that cluster matching tolerances and full cluster recalculation are configured in Advanced Settings (*Erweiterte Einstellungen*).
  4. *Educational Description & Direct Navigation Deep-Link (`REQ-SET-076.4`)*: Section 4 SHALL render a direct action button (`R.string.cluster_info_open_advanced_tuning`) with leading tune icon (`Icons.Default.Tune`).
  5. *Educational Description & Direct Navigation Deep-Link (`REQ-SET-076.5`)*: Clicking the button SHALL execute a strictly ordered state transition: invoke `onDismissRequest()` strictly before `onNavigateToAdvancedSettings()` to prevent UI backstack flicker or state race conditions.
  6. *Pure Navigation Delegation Architecture (`REQ-SET-076.6`)*: `ClusterInfoDialog` SHALL require `onNavigateToAdvancedSettings: () -> Unit` parameter, forbidding Activity casts inside UI composables.
  7. *Pure Navigation Delegation Architecture (`REQ-SET-076.7`)*: `WorkoutClustersTabsScreen.kt` and `WorkoutClustersScreen.kt` SHALL declare `onNavigateToAdvancedSettings: () -> Unit` and forward it cleanly to `ClusterInfoDialog`; Hosting containers resolve navigation to `NavRoutes.ADVANCED_SETTINGS`.
  8. *100% 9-Language Localization Parity (`REQ-SET-076.8`)*: `cluster_info_open_advanced_tuning` and updated `cluster_info_tuning_desc` SHALL maintain 100% translation parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-075` (*Dedicated Workout Route Clustering Section in Advanced Settings*) and `REQ-UI-149` (*Educational Cluster Information Dialog*).
2. *Historical Origin & Commit Trace*: Sprint 2026-40.5 (`ATT-501`, `REQ-UI-149`), Sprint 2026-42.1 (`ATT-3355`), Sprint 2026-42.2 (`ATT-3452`, `REQ-SET-075`).
3. *Root Reason for Existing Formulation*: Primary button styling in `ClusterTuningSection.kt` did not visually convey the destructive nature of wiping clusters prior to tapping. In `ClusterInfoDialog.kt`, Section 4 text referenced controls "below" because it was authored when sliders resided in the same screen.
4. *Preservation of Core Invariants*: Mandatory confirmation dialog, asynchronous execution in `WorkoutClusterRepository`, `migrationStatus` concurrency locking, drawer navigation mappings, and file modularity (< 400 lines) are strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete viewing `Advanced Settings` -> `Route & Workout Clustering`,
• *When* inspecting the "Recalculate All Clusters" button,
• *Then* the button container color SHALL be `MaterialTheme.colorScheme.error` and content color SHALL be `MaterialTheme.colorScheme.onError`.
• *Given* an active recalculation in progress,
• *Then* the button is disabled with `disabledContainerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.6f)` and progress indicator color is `onError`.
• *Given* an athlete opening the Favorite Routes info dialog (`ClusterInfoDialog`),
• *When* viewing Section 4,
• *Then* the text SHALL explain that cluster tolerances are tuned in Advanced Settings, and a button referencing `R.string.cluster_info_open_advanced_tuning` SHALL be displayed.
• *When* the athlete taps the deep-link button,
• *Then* `onDismissRequest()` SHALL execute before `onNavigateToAdvancedSettings()`, navigating cleanly to `NavRoutes.ADVANCED_SETTINGS`.

**Invariants**: Mandatory confirmation AlertDialog, repository async recalculation, migration status locking, and 9-language translation parity MUST NOT be broken.

### REQ-SET-077: Standardized Route Clustering Form Controls via TuningFormControls (Rule 36) [Verified]
- **Tests**: `TST-SET-077`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TuningFormControls.kt`, `ClusterTuningContent.kt`, `ClusterTuningContent.kt`, `ClusterTuningSection.kt`, `ClusterTuningSection.kt`
- **Rationale**: The system SHALL standardize all route clustering form controls across `ClusterTuningContent.kt`, `ClusterTuningContent.kt`, `ClusterTuningSection.kt`, and `ClusterTuningSection.kt` using canonical, accessible form controls from `TuningFormControls.kt` (`TuningSliderItem` and `TuningToggleItem`), enforcing Rule 36 (Single Source of Truth & DRY) and guaranteeing visual and behavioral consistency across all application settings screens (ATT-3365, complementing `REQ-SET-075` and `REQ-UI-262`).
- **Description**:
  1. *Defensive Parameterization of `TuningFormControls.kt` (`REQ-SET-077.1`)*: `TuningSliderItem` SHALL accept optional parameters `enabled: Boolean = true` and `onValueChangeFinished: (() -> Unit)? = null`, forwarding them to the internal Material 3 `Slider` component and applying standard disabled alpha (`TTAlpha.Disabled`) to header text and value labels when disabled.
  2. *Defensive Parameterization of `TuningFormControls.kt` (`REQ-SET-077.2`)*: When `enabled = false`, Material 3 `Slider` and `Switch` components SHALL natively enter their disabled visual and interaction state, strictly preventing user drag/tap interactions and ensuring neither `onValueChange` nor `onValueChangeFinished` callbacks are fired while disabled.
  3. *Defensive Parameterization of `TuningFormControls.kt` (`REQ-SET-077.3`)*: `TuningToggleItem` SHALL accept optional parameter `enabled: Boolean = true`, forwarding it to the internal `Switch` component and applying standard disabled alpha (`TTAlpha.Disabled`) to label text when disabled.
  4. *Defensive Parameterization of `TuningFormControls.kt` (`REQ-SET-077.4`)*: All existing 15+ call sites across `NavigationSection`, `SensorsGpsFilterSection`, `CockpitTypographySection`, `AmoledBatterySaverSection`, `SensorSearchTuningSection`, and `AftermathAnalysisSection` SHALL retain 100% backward and binary compatibility without signature regressions or source modifications.
  5. *Standardization of `ClusterTuningContent.kt` (`REQ-SET-077.5`)*: The system SHALL replace hand-crafted `Row` + `Switch` blocks for `showDetails`, `useSportTypeForClustering`, and `useAltitudePosForClustering` with canonical `TuningToggleItem` composables.
  6. *Standardization of `ClusterTuningContent.kt` (`REQ-SET-077.6`)*: The system SHALL replace bespoke tolerance slider blocks (`endpointTolerance`, `apexTolerance`, `distanceTolerance`, `altitudePositionTolerance`, and `clusterScoreThreshold`, ATT-5559) with direct invocations of `TuningSliderItem`.
  7. *Standardization of `ClusterTuningContent.kt` (`REQ-SET-077.7`)*: The legacy `TuningSlider` composable in `ClusterTuningContent.kt` SHALL be marked with `@Deprecated` containing a fully-qualified `ReplaceWith(expression = "TuningSliderItem(title = title, valueText = valueText, helperText = \"\", defaultText = \"\", value = value, onValueChange = onValueChange, valueRange = valueRange, steps = steps, enabled = enabled, onValueChangeFinished = onValueChangeFinished)", imports = ["com.atrainingtracker.trainingtracker.ui.settings.tuning.TuningSliderItem"])`.
  8. *Multi-Consumer & State Propagation Support (`REQ-SET-077.8`)*: All consumers of `ClusterTuningContent` (`ClusterTuningContent.kt`, `ClusterTuningSection.kt`, `ClusterTuningSection.kt`, and `ImportBackupTabsScreen.kt`) SHALL inherit unified visual rhythm, typography, and switch scaling (`scale(0.8f)`).
  9. *Multi-Consumer & State Propagation Support (`REQ-SET-077.9`)*: The `enabled` state (e.g. `!isRecalculating`) SHALL cleanly propagate down to all toggles and sliders.
  10. *Multi-Consumer & State Propagation Support (`REQ-SET-077.10`)*: The altitude position tolerance slider SHALL be gated to `enabled = enabled && useAltitudePosForClustering`.
  11. *Preservation of System Invariants (`REQ-SET-077.11`)*: Tolerance bounds (`10..500f`, `0.01..0.2f`), cluster score threshold bounds (`0.5f..2.5f`, ATT-5559), master sensitivity calculation, recalculation domain locking (`isRecalculatingLock`), persistence on drag completion (`onValueChangeFinished`), and 100% full-suite unit test pass rate SHALL be strictly preserved.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement (`REQ-SET-077`). Complements and standardizes implementation of `REQ-SET-075` (*Centralized Route Clustering Tuning Controls via ClusterTuningContent*) and `REQ-UI-262` (*Standardized Advanced Tuning Form Controls & Parameter Presentation*). Targets `TuningFormControls.kt`, `ClusterTuningContent.kt`, `ClusterTuningScreen.kt`, and `ClusterTuningSection.kt`.
2. *Historical Origin & Commit Trace*: `REQ-UI-262` was introduced in Sprint 2026-40.12 (`ATT-262`). `REQ-SET-075` was introduced in Sprint 2026-41.9 (`ATT-3452`).
3. *Root Reason for Existing Formulation*: When clustering parameters were centralized into `ClusterTuningContent.kt` in ATT-3452, the developer migrated the existing custom `Row`/`Switch` and custom `TuningSlider` verbatim to avoid modifying `TuningFormControls.kt`.
4. *Preservation of Core Invariants*: Tolerance ranges (`10..500f`, `0.01..0.2f`), master sensitivity calculation, recalculation domain locking (`isRecalculatingLock`), persistence on drag completion (`onValueChangeFinished`), and 100% test pass rate strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ClusterTuningContent` rendering clustering parameters,
• *When* displaying `showDetails`, `useSportTypeForClustering`, and `useAltitudePosForClustering`,
• *Then* they render using `TuningToggleItem` with `scale(0.8f)` and standard text hierarchy, applying `TTAlpha.Disabled` to labels and disabled palette to `Switch` when `enabled = false`.
• *Given* `ClusterTuningContent` rendering tolerance parameters,
• *When* adjusting endpoint, apex, distance, and altitude position tolerances,
• *Then* they render using `TuningSliderItem` with title, active formatted value, and slider bar, applying `TTAlpha.Disabled` to header text and inhibiting `onValueChange` and `onValueChangeFinished` when `enabled = false`.
• *Given* an active cluster recalculation in progress (`isRecalculating == true`),
• *When* viewing `ClusterTuningSection`,
• *Then* all toggles and sliders receive `enabled = false` and cannot be interacted with.
• *Given* `ClusterTuningContent` with `useAltitudePosForClustering == false`,
• *When* evaluating the altitude position tolerance slider,
• *Then* it receives `enabled = false` even if the parent container is enabled (`enabled = enabled && useAltitudePosForClustering`).
• *Given* `ClusterTuningContractTest` and `AdvancedTuningVisualContractTest`,
• *When* executed on pure JVM,
• *Then* 100% of tests pass, verifying architectural conformity, binary backward compatibility, and zero regressions on existing tuning sections.

**Invariants**: Tolerance ranges, master sensitivity calculation, recalculation domain locking, drag completion persistence, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-SET-079: Non-Blocking DataStore Architecture, Reactive In-Memory StateFlow Caching & Pure Parameter Passing for UI and Sensor Hot Paths [Verified]
- **Tests**: `TST-SET-079`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `SettingsDataStoreJavaHelper.kt`, `SettingsDataStore.kt`, `TuningPreferencesDataStore.kt`, `BatterySaverModel.kt`, `TrackingTabsScreen.kt`, `TrackingViewModel.kt`, `SpeedAndLocationDevice.java`, `VerticalSpeedAndSlopeDevice.java`, `TelemetryZoneMath.kt`, `LocationNameResolver.kt`
- **Rationale**: The system SHALL eliminate blocking `runBlocking` DataStore reads from all UI and sensor hot paths through reactive in-memory caching, singleton encapsulation, and pure parameter passing (ATT-3999, refining `REQ-SET-073` and `REQ-SET-074`).
- **Description**:
  1. *Reactive In-Memory State Caching in DataStore Repositories (`REQ-SET-079.1`)*: `TuningPreferencesDataStore` SHALL provide a singleton accessor `getInstance(context: Context)` backed by an application-scoped background coroutine scope (`appScope`) that survives screen lifecycle teardown.
  2. *Reactive In-Memory State Caching in DataStore Repositories (`REQ-SET-079.2`)*: `TuningPreferencesDataStore` SHALL expose an eagerly collected, in-memory cached reactive stream of `TuningConfig` derived from `tuningConfigFlow` with `TuningPreferencesDefaults.createDefaultTuningConfig()` as its initial value.
  3. *Reactive In-Memory State Caching in DataStore Repositories (`REQ-SET-079.3`)*: `TuningPreferencesDataStore` SHALL expose a non-blocking $O(1)$ synchronous getter `getTuningConfig(): TuningConfig` reading `tuningConfigStateFlow.value`.
  4. *Reactive In-Memory State Caching in DataStore Repositories (`REQ-SET-079.4`)*: `SettingsDataStore` SHALL expose an eagerly updated in-memory cached reactive stream for zone threshold cutoffs (HR and Power), FTP, athlete weight, Critical Power, and $W'$ sourced from `dataStore.data`.
  5. *Reactive In-Memory State Caching in DataStore Repositories (`REQ-SET-079.5`)*: `SettingsDataStore` SHALL expose non-blocking $O(1)$ synchronous getters `getZoneMaxSync(zoneType: ZoneType, zoneIndex: Int): Int`, `getFtpSync(): Int?`, `getAthleteWeightKgSync(): Float`, `getCpWattsSync(): Int?`, and `getWPrimeKjSync(): Float?`.
  6. *Reactive In-Memory State Caching in DataStore Repositories (`REQ-SET-079.6`)*: Unused dead code `SettingsDataStore.getSummary(zoneType)` calling `runBlocking` SHALL be completely removed.
  7. *Zero Thread Blocking in Java Bridge (`REQ-SET-079.7`)*: All synchronous bridge query functions in `SettingsDataStoreJavaHelper` (`getZoneMax`, `getZoneDisplayOptions`, `getTuningConfig`, `getGpsAccuracyThreshold`, `getAltitudeFilterWindow`, `getSlopeMinSpeed`, `getFtp`, `isAutoPauseEnabled`, `getAutoPauseSpeedThresholdKmh`, `getAutoPauseDebounceSec`, `getAutoPauseConfig`, `getAthleteWeightKg`, `getCpWatts`, `getEffectiveCpWatts`, `getWPrimeKj`, `getEffectiveWPrimeKj`) SHALL read directly from the singleton in-memory caches of `SettingsDataStore` and `TuningPreferencesDataStore` without blocking the caller thread via `runBlocking`.
  8. *Zero Thread Blocking in Java Bridge (`REQ-SET-079.8`)*: `SettingsDataStoreJavaHelper.setAthleteWeightKg(context, weightKg)` SHALL dispatch asynchronously onto `appScope.launch` instead of parking the caller thread via a blocking call.
  9. *Zero Thread Blocking in Java Bridge (`REQ-SET-079.9`)*: All public static method signatures in `SettingsDataStoreJavaHelper` SHALL remain 100% backward-compatible, ensuring that existing unit tests utilizing `mockkStatic(SettingsDataStoreJavaHelper::class)` (`TelemetryZoneMathTest`, `SpeedAndLocationDeviceDecayTest`, `TrackerServiceResilienceTest`, `TrackerServiceDeviceNameQuotingTest`) continue to pass without regression.
  10. *Zero Thread Blocking in Java Bridge (`REQ-SET-079.10`)*: KDoc comments on `SettingsDataStoreJavaHelper` that previously claimed blocking reads prevent UI thread stalls SHALL be corrected to document thread-safe, non-blocking in-memory semantics.
  11. *Pure Parameter Passing & Decoupled UI Hot Paths (`REQ-SET-079.11`)*: `BatterySaverModel.kt` SHALL expose a pure function `calculateZoneIndex(value: Double, cutoffs: List<Int>): Int` that computes the 1-based zone index without receiving `Context` or accessing `SettingsDataStoreJavaHelper`.
  12. *Pure Parameter Passing & Decoupled UI Hot Paths (`REQ-SET-079.12`)*: The legacy overload `calculateZoneIndex(context: Context, zoneType: SettingsDataStore.ZoneType, value: Double): Int` SHALL be retained as a backward-compatible wrapper delegating to the non-blocking helper.
  13. *Pure Parameter Passing & Decoupled UI Hot Paths (`REQ-SET-079.13`)*: `TrackingTabsScreen.kt`'s sensor-frame reaction path (`filteredSensorData`) SHALL pass pre-resolved or observed zone cutoffs into `calculateZoneIndex`, completely eliminating repetitive DataStore queries during live sensor frame delivery.
  14. *Pure Parameter Passing & Decoupled UI Hot Paths (`REQ-SET-079.14`)*: `TrackingViewModel.kt` SHALL observe zone threshold flows in `observeZoneDisplayOptions()`, maintaining in-memory cutoff lists per `ZoneType`.
  15. *Pure Parameter Passing & Decoupled UI Hot Paths (`REQ-SET-079.15`)*: `calculateZoneColor` and `calculateZoneGaugeState` SHALL evaluate these in-memory cutoff lists directly, executing zero `SettingsDataStoreJavaHelper` or `runBlocking` calls on the UI thread during sensor update processing.
  16. *Sensor Driver Non-Blocking Threshold Evaluation (`REQ-SET-079.16`)*: `SpeedAndLocationDevice.onNewLocation` SHALL read `gpsAccuracyThresholdMeters` via the non-blocking helper without thread parking or disk I/O on the location looper thread.
  17. *Sensor Driver Non-Blocking Threshold Evaluation (`REQ-SET-079.17`)*: `VerticalSpeedAndSlopeDevice.calculateMetrics` SHALL read `slopeMinSpeedMps` via the non-blocking helper without thread parking on the sensor handler thread.
  18. *UI Chart Rendering Non-Blocking Threshold Loading (`REQ-SET-079.18`)*: `loadHeartRateThresholds` and `loadPowerThresholds` in `TelemetryZoneMath.kt` SHALL execute non-blocking $O(1)$ memory reads via `SettingsDataStoreJavaHelper.getZoneMax`, ensuring that view layout and Compose drawing passes in `ElevationProfile.kt`, `MapDetailLayout.kt`, and `TelemetryMetricGraph.kt` never park the Main thread.
  19. *Worker Thread Contract Guarding (`REQ-SET-079.19`)*: `LocationNameResolver.resolveLocationNameBlocking` SHALL be explicitly annotated with `@WorkerThread`.
  20. *Worker Thread Contract Guarding (`REQ-SET-079.20`)*: Its KDoc SHALL document that it executes blocking network/disk geocoding and must only be invoked from background worker threads.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and supersedes the synchronous DataStore query and bridge specifications in `REQ-SET-073` (*Advanced Sensor & Service Tuning Preferences*) and `REQ-SET-074` (*AMOLED Battery Saver*), and interacts with `REQ-UI-399.1`, `REQ-TRK-019`, `REQ-MIG-039.2`, `REQ-TRK-018`, `REQ-UI-260`, `REQ-UI-370`. Targets `SettingsDataStoreJavaHelper.kt`, `SettingsDataStore.kt`, `TuningPreferencesDataStore.kt`, `BatterySaverModel.kt`, `TrackingTabsScreen.kt`, `TrackingViewModel.kt`, `SpeedAndLocationDevice.java`, `VerticalSpeedAndSlopeDevice.java`, `TelemetryZoneMath.kt`, and `LocationNameResolver.kt`.
2. *Historical Origin & Commit Trace*: Introduced in commit `72e33747` and expanded across `a48c8a38` (ATT-1265), `f2c2409f` (ATT-1304), `f37f3b94` (ATT-3184), `559376e2` / `1e76228d` (ATT-1289), `5bd9e171` (ATT-3677), `61ccb801` (ATT-3862), `e5d9225e` (ATT-3860), and `83d9b354` (ATT-1268). Discovered during whole-app code review of `feature/ATT-3921` (`0234bfc0`), filed under `ATT-3999`.
3. *Root Reason for Existing Formulation*: Synchronous bridges with `runBlocking` and `runBlocking(Dispatchers.IO)` were introduced as an expedient bridge for legacy Java classes (`BANALService`, `TrackerService`, sensor devices) to access asynchronous DataStore `Flow`s without rewriting Java drivers. Misleading KDoc comments claimed `runBlocking(Dispatchers.IO)` avoided UI blocking. High-frequency callers in Compose UI (`LaunchedEffect`, `TrackingViewModel`) and sensor drivers subsequently invoked these bridges on hot paths.
4. *Preservation of Core Invariants*: Sensor accuracy and filtering thresholds, slope and VAM algorithms, power metrics, auto-pause debounce, and AMOLED battery saver dimming logic remain 100% mathematically and functionally identical. The public static API and return types of `SettingsDataStoreJavaHelper` remain intact, preserving static mock compatibility (`mockkStatic(SettingsDataStoreJavaHelper::class)`) for all existing test suites. Instant reactivity (settings UI changes immediately update in-memory caches) and thread safety across Main/Sensor/Background threads are strictly guaranteed.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout with HR and power sensors transmitting live telemetry,
• *When* sensor values update at high frequency (1–10 Hz) in `TrackingTabsScreen` and `TrackingViewModel`,
• *Then* zero `runBlocking` or `runBlocking(Dispatchers.IO)` calls are executed on the Android Main (UI) thread.
• *Given* active GPS and barometer sensor sampling,
• *When* incoming location fixes arrive in `SpeedAndLocationDevice.onNewLocation` or metrics are evaluated in `VerticalSpeedAndSlopeDevice.calculateMetrics`,
• *Then* threshold lookups are resolved via $O(1)$ in-memory access with zero thread parking on the location looper or sensor handler thread.
• *Given* an athlete adjusting tuning preferences (e.g. GPS accuracy rejection threshold, auto-pause debounce, slope min speed) or training zone boundaries in Settings,
• *When* the change is persisted,
• *Then* the in-memory `StateFlow` cache updates immediately and the updated values are evaluated on the very next telemetry tick without requiring an application restart.
• *Given* `BatterySaverModel.calculateZoneIndex(value: Double, cutoffs: List<Int>)`,
• *When* evaluated across any numeric input and monotonic cutoff list,
• *Then* it returns the correct 1-based zone index purely in-memory without `Context` or DataStore dependencies.
• *Given* existing unit test suites utilizing `mockkStatic(SettingsDataStoreJavaHelper::class)` (including `TelemetryZoneMathTest`),
• *When* unit tests are executed,
• *Then* static method mock bindings continue to function seamlessly with zero test regressions.
• *Given* `SettingsDataStore.kt` and `LocationNameResolver.kt`,
• *When* inspected,
• *Then* `SettingsDataStore.getSummary(zoneType)` is removed, and `LocationNameResolver.resolveLocationNameBlocking` is annotated with `@WorkerThread`.

**Invariants**: Zero behavioral or sensor metric regression, 100% clean-room test suite pass rate, strict mockkStatic compatibility, thread safety, scope bounding (ATT-1250), and parent ticket human decision gate MUST NOT be broken.

### REQ-SET-080: Dedicated Auto-Pause Settings Cockpit & Navigation Drawer Entry [Verified]
- **Tests**: `TST-SET-080`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `AutoPauseTabsScreen.kt`, `AutoPauseViewModel.kt`, `AdvancedTuningAccordion.kt`
- **Rationale**: Providing a dedicated, first-class Auto-Pause configuration cockpit in the Navigation Drawer's Settings section with sport-specific tabs, directly rendered threshold sliders when enabled, and an aligned 3-sport tab row ensures high discoverability, zero unnecessary accordion taps, and clean horizontal alignment across all 9 locales (ATT-4836, ATT-4924, ATT-5820, ATT-10539).
- **Description**:
  1. *Navigation Drawer Entry & Route Resolution (`REQ-SET-080.1`)*: The system SHALL include an *Auto-Pause* item (`drawer_auto_pause`) in the Navigation Drawer Settings group directly below *Sport Types* (`AppNavigationDrawer.kt`, `ids.xml`) with bidirectional route mapping between `R.id.drawer_auto_pause` and `NavRoutes.AUTO_PAUSE`.
  2. *Full-Screen Tabbed Auto-Pause Settings Cockpit with Fixed Header & Aligned Sport Tab Row (`REQ-SET-080.2`)*: The system SHALL render a full-screen Material 3 settings screen with 3 sport tabs (*Cycling* `BSportType.BIKE`, *Running* `BSportType.RUN`, *Other Sports* `BSportType.UNKNOWN`), a fixed non-collapsing top header containing the navigation drawer button, a single global *Start in Auto-Paused* card (`TuningToggleItem`), a sport-scoped *Reset to Defaults* action (`R.string.reset_to_defaults`), and a `PrimaryScrollableTabRow(edgePadding = 0.dp)` with single-line tab labels (`maxLines = 1, softWrap = false`) eliminating Material 3's default `52.dp` start gap without mid-word wrapping or clipping at `360.dp` across all 9 locales (including DE *"Andere Sportarten"*, PL *"Jazda na rowerze"*, and JA *"その他のスポーツ"*).
  3. *Sport-Specific Controls & Immediate Persistence (`REQ-SET-080.3`)*: Each sport tab SHALL provide an *Enable Auto-Pause* `TuningToggleItem` (`tuning_auto_pause_enable_title`) and three sport-specific `TuningSliderItem` calibration controls (bidirectional Speed Threshold in `km/h` or `mph`, Pause Debounce Delay in seconds, Resume Debounce Delay in seconds) that persist immediately to `TuningPreferencesDataStore` and revert cleanly on sport-scoped *Reset to Defaults*.
  4. *Single Canonical Configuration Surface (`REQ-SET-080.4`)*: In accordance with Design Guidelines Section 3.2, Auto-Pause controls SHALL be excised from `SensorsGpsFilterSection.kt`, `AdvancedTuningScreen.kt`, and `AdvancedTuningScreen.kt` so that Auto-Pause maintains a single unambiguous configuration home.
  5. *9-Language Localization Parity (`REQ-SET-080.5`)*: All drawer and screen string resources SHALL maintain 100% parity across all 9 supported locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with superseded accordion resources (`tuning_auto_pause_custom_thresholds_title`, `tuning_auto_pause_subtitle_format`) and the redundant top-of-tab subtitle resource (`tuning_auto_pause_desc`) removed across all 9 locales and zero unused-resource lint warnings.
  6. *Direct Calibration Slider Rendering & Clean Tab Top Spacing (`REQ-SET-080.6`)*: Each sport tab SHALL start directly with its sport tab `Card` at `16.dp` top `contentPadding` below the sport tab row (omitting any top-of-tab `tuning_auto_pause_desc` subtitle), rendering a subtle `HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))` and all three calibration sliders directly inside the sport tab `Card` with `16.dp` spacing and bottom `WindowInsets.navigationBars` clearance when Auto-Pause is enabled (`enabled == true`, with zero nested `TuningAccordionSection` wrapper or collapsed state) while hiding the divider and all three sliders whenever `enabled == false`.
- **Localization Parity**: `Verified (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — values*/strings.xml, TranslationParityTest 12/12 PASS)`
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-SET-080` (`REQ-SET-080.2`, `REQ-SET-080.5`, `REQ-SET-080.6`), refining `REQ-UI-036` and `REQ-TRK-018`. Targets `AutoPauseTabsScreen.kt`, `AutoPauseViewModel.kt`, `AdvancedTuningAccordion.kt`, `strings.xml`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-4836` (`941137f5`), `ATT-4924` (`3b2ef89e`), `ATT-5820` (`5ad24a48`), `ATT-10539`, and `ATT-10632` (Sprint `2026-12-20_02_Spät`).
3. *Root Reason for Existing Formulation*: `ATT-5820` wrapped the 3 sliders in a default-collapsed `TuningAccordionSection` following generic Expert Settings progressive-disclosure guidance, and `PrimaryScrollableTabRow` inherited Material 3's default `52.dp` start edge padding. On a dedicated single-purpose sport tab containing only 1 toggle + 3 sliders, collapsing the sliders left ~60% of the viewport empty and added an unnecessary tap, while `52.dp` start padding shifted the 3-tab row awkwardly right.
4. *Preservation of Core Invariants*: Fixed header with global *Start in Auto-Paused* card (`REQ-SET-080.2`), single canonical configuration surface (`REQ-SET-080.4`), reactive DataStore persistence, slider value ranges/steps, hidden sliders when disabled, per-sport Reset-to-Defaults, `AutoPauseManager` state-machine logic, Drawer navigation, Light/Dark/AMOLED M3 tokens, and 9/9 localization parity are 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the athlete opens *Settings -> Auto-Pause* and views the screen header,
• *When* the screen renders,
• *Then* a fixed header containing the title row, the single global *Start in Auto-Paused* card, and the 3-sport tab row (`edgePadding = 0.dp`, zero `52.dp` left gap, zero mid-word wrapping/clipping across narrow `360.dp` stress locales) is visible and does not collapse on scroll.
• *Given* any sport tab (*Cycling*, *Running*, *Other Sports*) with Auto-Pause enabled (`enabled == true`),
• *When* the tab renders,
• *Then* the 3 calibration sliders (Speed Threshold, Pause Debounce Delay, Resume Debounce Delay) are immediately visible directly inside the sport tab card below the enable toggle and divider without needing to expand a nested accordion.
• *Given* any sport tab with Auto-Pause disabled (`enabled == false`),
• *When* the tab renders,
• *Then* the 3 calibration sliders are hidden and only the enable toggle is shown.
• *Given* the athlete triggers *Reset to Defaults*,
• *When* triggered on a sport tab,
• *Then* the active sport's auto-pause settings revert to default values and the directly rendered sliders update reactively.

**Invariants**: Backward compatibility of `TuningPreferencesDataStore` keys and default values, `TrackerService` / `AutoPauseManager` calculation integrity, zero nested accordion wrapper, and 100% 9-language translation parity with zero unused resources.

### REQ-SET-113: Expert Settings HRV Artifact Gate Relocation, Morning Checks Section & DFA α1 Info-Card Removal (`ATT-8117`, `ATT-8468`) [Verified]
- **Tests**: `TST-SET-115`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `AdvancedTuningScreen.kt`, `SensorsGpsFilterSection.kt`, `PhysiologyModelsSection.kt`, `MorningCheckSection.kt`, `res/values*/strings_hrv.xml`
- **Rationale**: `PhysiologyModelsSection.kt` mixes physiological training models, HRV RR-interval signal filtering (`hrvArtifactGateThresholdPercent`), and 7 morning wellness check settings. Relocating the HRV Artifact Gate slider to `SensorsGpsFilterSection` and extracting the 7 Morning Check controls into a dedicated `TuningSection.MORNING_CHECK` (`MorningCheckSection`) improves thematic cohesion across both `AdvancedTuningScreen` and `@Deprecated AdvancedTuningDialog` while preserving all persisted DataStore keys (`ATT-8117`, Epic `ATT-355`, refining `REQ-UI-403`, `REQ-UI-463.2`, `REQ-UI-525.1`).
- **Description**:
  1. *HRV Artifact Gate Relocation & DFA α1 Info-Card Removal (`REQ-SET-113.1`)*: `hrvArtifactGateThresholdPercent` (`tuning_hrv_artifact_gate_title` slider, range `3.0%..5.0%`, default `5.0%`) SHALL be moved from `PhysiologyModelsSection.kt` to `SensorsGpsFilterSection.kt` (`TuningSection.SENSORS_GPS`) and wired identically from both `AdvancedTuningScreen.kt` and `@Deprecated AdvancedTuningDialog.kt` without altering persisted `TuningPreferencesDataStore` keys, defaults, or clamping bounds.
  2. *HRV Artifact Gate Relocation & DFA α1 Info-Card Removal (`REQ-SET-113.2`)*: The static DFA α1 info-card (`R.string.tuning_physiology_hrv_zones_link`), redundant trailing `HorizontalDivider`, and unused `Card`/`CardDefaults` imports SHALL be removed from `PhysiologyModelsSection.kt` (ATT-8468), leaving a single `HorizontalDivider` separating Cardio-Power Dynamics and RPE & Feel.
  3. *HRV Artifact Gate Relocation & DFA α1 Info-Card Removal (`REQ-SET-113.3`)*: `showRpeAndFeel` SHALL remain in `PhysiologyModelsSection.kt`.
  4. *HRV Artifact Gate Relocation & DFA α1 Info-Card Removal (`REQ-SET-113.4`)*: The unreferenced string resource `tuning_physiology_hrv_zones_link` SHALL be symmetrically removed across all 9 `strings_hrv.xml` locale files (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`), preserving 100% 9-language translation parity.
  5. *Dedicated Morning Checks Section (`REQ-SET-113.5`)*: `TuningSection` in `AdvancedTuningAccordion.kt` SHALL add `TuningSection.MORNING_CHECK` (expanding the canonical lifecycle enum to 12 entries), paired with `TuningSubtitleFormatter.formatMorningCheckSubtitle(...)` and a dedicated `MorningCheckSection` composable under `ui/settings/tuning/categories/`.
  6. *Dedicated Morning Checks Section (`REQ-SET-113.6`)*: `MorningCheckSection` SHALL house all 7 Morning Check settings (`enableMorningSleepAndWellness`, `enableSleepDurationAndQuality`, `enableMorningEnergy`, `enableMuscleSoreness`, `enableContextTags`, `showMorningCheckOnStartScreen`, `morningCheckCutoffHour`).
  7. *Dedicated Morning Checks Section (`REQ-SET-113.7`)*: `MorningCheckSection` SHALL be mounted symmetrically in both `AdvancedTuningScreen.kt` and `@Deprecated AdvancedTuningDialog.kt`.
  8. *Design Guidelines Compliance, Contract Synchronization & 9-Language Parity (`REQ-SET-113.8`)*: `SensorsGpsFilterSection`, `PhysiologyModelsSection`, and `MorningCheckSection` SHALL comply strictly with `TuningDesignGuidelinesContractTest` (`TuningToggleItem`, `SubordinateTuningToggleItem`, `TuningSliderItem`, and `HorizontalDivider` only; zero `FilterChip`, raw `Switch(`, or nested `ElevatedCard(`).
  9. *Design Guidelines Compliance, Contract Synchronization & 9-Language Parity (`REQ-SET-113.9`)*: `PhysiologyModelsVisibilityContractTest`, `AdvancedTuningAccordionTest` (12-entry `TuningSection` enum & subtitle formatter), `AdvancedTuningModularityTest`, `AdvancedTuningScreenTest`, and `AdvancedTuningVisualContractTest` SHALL be updated consistently with the new section architecture.
  10. *Design Guidelines Compliance, Contract Synchronization & 9-Language Parity (`REQ-SET-113.10`)*: All user-facing strings SHALL maintain 100% 9-language localization parity across `values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, and `values-pt/` with zero emojis, verified by `TranslationParityTest`.
  11. *Visual Compose Screenshot Verification (`REQ-SET-113.11`)*: A Robolectric Compose screenshot test SHALL capture `docs/engineering/walkthroughs/img/ATT-8117_tuning_sections.png` verifying `SensorsGpsFilterSection` (with HRV Artifact Gate), `MorningCheckSection` (all 7 controls), and `PhysiologyModelsSection` (trimmed of Morning Check, HRV Artifact Gate, and DFA α1 info-card) against the 4-point visual checklist.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-UI-403` (*Physiology & Training Models*), `REQ-UI-463.2` (*Expert Settings Thematic Grouping*), and `REQ-UI-525.1` (*Morning HRV Check Cutoff & Start Screen Toggle*) in `docs/requirements/req_ui_design_system.md`. Targets `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `AdvancedTuningDialog.kt`, `SensorsGpsFilterSection.kt`, `PhysiologyModelsSection.kt`, and new `MorningCheckSection.kt`.
2. *Historical Origin & Commit Trace*: `ATT-7532` (`647ef674`) and `ATT-7740` (`6267d2c0`) appended Morning Check toggles/cutoff controls to `PhysiologyModelsSection.kt` alongside the HRV Artifact Gate slider (`ATT-6715`). `ATT-7317` (`fce6777b`) introduced `tuning_physiology_hrv_zones_link` as an interim breadcrumb when DFA α1 thresholds moved to Training Zones. `ATT-8117` (`f628f0a6`) extracted Morning Check and HRV Artifact Gate. `ATT-8468` removes the redundant DFA α1 info-card following PO review on Pixel 10.
3. *Root Reason for Existing Formulation*: Incremental HRV feature delivery reused `PhysiologyModelsSection` as an interim home; the DFA α1 card served as an informational notice while users transitioned to the Training Zones tab.
4. *Preservation of Core Invariants*: All `TuningPreferencesDataStore` keys, defaults (`08:00`, `6..23`, `3.0%..5.0%`), `ControlTrackingViewModel` start-screen gating, `TrackingViewModelHrvTest`, `showRpeAndFeel`, Training Zones threshold configuration (`REQ-TRK-061.4`), and `SecondaryTabbedHeadersContractTest` navigation chrome remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the user opens Expert Settings (`AdvancedTuningScreen` or `AdvancedTuningDialog`) and expands *Sensors, GPS & Filtering*, *When* inspecting its controls, *Then* the HRV Artifact Gate threshold slider (`tuning_hrv_artifact_gate_title`, `3.0%..5.0%`) is rendered there and persists to the unchanged DataStore key.
• *Given* the user expands the new *Morning Checks* (`TuningSection.MORNING_CHECK`) accordion section, *When* toggling wellness/start-screen options or adjusting cutoff hour, *Then* all 7 Morning Check settings are grouped there with a live subtitle summary while *Physiology & Training Models* retains training models and `showRpeAndFeel`.
• *Given* the *Physiology & Training Models* section in Expert Settings, *When* viewing the space between Cardio-Power Dynamics and RPE & Feel, *Then* the DFA α1 info-card is absent, dead `Card`/`CardDefaults` imports are removed, and exactly one `HorizontalDivider` separates the controls.
• *Given* all 9 `strings_hrv.xml` files, *When* running `TranslationParityTest`, *Then* `tuning_physiology_hrv_zones_link` is absent from all 9 files and translation parity is 100%.
• *Given* `PhysiologyModelsVisibilityContractTest`, *When* scanning `PhysiologyModelsSection.kt`, *Then* it asserts `assertFalse` that `tuning_physiology_hrv_zones_link` is present.
• *Given* all category composables under `ui/settings/tuning/categories/` and 9-locale `strings*.xml` files, *When* running contract and localization tests, *Then* `TuningDesignGuidelinesContractTest`, `PhysiologyModelsVisibilityContractTest`, `AdvancedTuningAccordionTest` (12 entries), `AdvancedTuningModularityTest`, `AdvancedTuningScreenTest`, `TranslationParityTest`, and Rule 8.5 Compose PNG inspection pass cleanly.

**Invariants**: Zero `TuningPreferencesDataStore` key/default/bound changes; zero `FilterChip`, raw `Switch(`, or nested `ElevatedCard(` in tuning categories; 100% 9-language parity with zero emojis; dual-host symmetry across `AdvancedTuningScreen` and `AdvancedTuningDialog`.

### REQ-SET-121: Full `saveTuningConfig` Auto-Pause Persistence, `BoundedPref` Descriptors & Centralized Zone Defaults (`ATT-6048`) [Verified]
- **Tests**: `TST-SET-123`
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TuningPreferencesDataStore.kt`, `SettingsDataStore.kt`
- **Rationale**: Duplicated `.coerceIn(...)` clamping and manual key read/write blocks across `TuningPreferencesDataStore.kt` caused `saveTuningConfig(config)` to omit 4 Auto-Pause keys (`KEY_START_IN_AUTO_PAUSE_ENABLED`, `KEY_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC`, `KEY_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC`, `KEY_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC`), while `SettingsDataStore.kt` duplicates default `HR_RUN`, `HR_BIKE`, and `PWR_BIKE` zone boundaries across 7 locations (`ATT-6048`, refining `REQ-SET-073`, `REQ-TRK-043`, `REQ-TRK-044`).
- **Description**:
  1. *Complete `saveTuningConfig` Auto-Pause Persistence (`REQ-SET-121.1`)*: `TuningPreferencesDataStore.saveTuningConfig(config: TuningConfig)` SHALL clamp and persist all 4 previously omitted Auto-Pause keys (`KEY_START_IN_AUTO_PAUSE_ENABLED`, `KEY_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC`, `KEY_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC`, `KEY_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC`), preserving full round-trip fidelity across all non-derived, non-hardcoded fields of `TuningConfig` (excluding the 7 `REQ-MAP-050` hardcoded `mapFollowMe*` fields, 2 derived legacy `autoPause*` fields, and `radarAutoLightControl`/`radarSmartLightAutomation` derived from `radarLightControlMode`).
  2. *Declarative `BoundedPref` Descriptors & Dependent Clamp Preservation (`REQ-SET-121.2`)*: Standard bounded numeric preferences across `mapPreferencesToConfig`, `mapAutoPausePreferences`, `saveTuningConfig`, and `update*`/`set*` setters in `TuningPreferencesDataStore.kt` SHALL delegate range clamping to declarative `BoundedPref` descriptors while preserving identical behavior for all dependent clamps (`mediumDimFactor >= clampedFullDim`, `slopeSteepThreshold >= clampedSlopeFlat`, `dfaA1ThresholdT1`/`T2` `MIN_DFA_A1_THRESHOLD_GAP`), `navigationCueDismissDurationSec == 0 -> DEFAULT`, legacy fallback/mirror writes (`KEY_PROFILE_X_AXIS_DOMAIN`, `KEY_AUTO_PAUSE_SPEED_THRESHOLD_KMH`, `KEY_AUTO_PAUSE_DEBOUNCE_SEC`, radar light modes), `TrainingApplication` cluster tolerance fallback/sync, and existing `TrackerService.invalidateAutoPauseCache()` call sites.
  3. *Centralized Default Zone Boundaries (`REQ-SET-121.3`)*: `SettingsDataStore.kt` SHALL define centralized default zone boundary constants for `HR_RUN` (`132, 145, 158, 171`), `HR_BIKE` (`127, 140, 153, 166`), and `PWR_BIKE` (`149, 203, 243, 284, 324, 405`) and reference them across `SettingsSnapshot.DEFAULT`, `getDefaultValue`, `calculateProportionalPowerDefaults`, `getZoneMaxFlow`, `mapSettingsSnapshot`, `checkAndMigratePowerZones`, and `resetToDefaults` without behavior change.
  4. *Architectural & Hot-Path Invariants (`REQ-SET-121.4`)*: `TuningPreferencesDataStore.kt` SHALL remain (`ArchitectureConformanceContractTest`) with a non-public constructor (`TuningPreferencesDataStoreLifecycleTest`).
  5. *Architectural & Hot-Path Invariants (`REQ-SET-121.5`)*: `SettingsDataStore.kt` SHALL introduce zero `runBlocking` calls (`DataStoreHotPathContractTest`), and zero `strings*.xml` edits are required.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a `TuningConfig` where all non-derived, non-hardcoded fields (including `startInAutoPauseEnabled` and `autoPause*ResumeDebounceSec`) differ from defaults (with derived legacy/radar fields consistent with their source fields), *When* `saveTuningConfig(config)` is executed, *Then* `tuningConfigFlow` emits an identical `TuningConfig` verified across all properties.
• *Given* out-of-range inputs and dependent parameters (`mediumDimFactor < fullDimFactor`, `slopeSteepThreshold < slopeFlatThreshold`, `dfaA1 T1/T2` gap violation, `navigationCueDismissDurationSec == 0`), *When* read or written via `TuningPreferencesDataStore`, *Then* `BoundedPref` and dependent clamp logic produce identical values, legacy mirrors, `TrainingApplication` syncs, and `invalidateAutoPauseCache()` calls as before refactoring.
• *Given* default `HR_RUN`, `HR_BIKE`, and `PWR_BIKE` zone reads, migrations, and resets in `SettingsDataStore`, *When* evaluated via `SettingsSnapshot.DEFAULT`, `getDefaultValue`, `mapSettingsSnapshot`, `checkAndMigratePowerZones`, and `resetToDefaults`, *Then* all boundaries match the centralized constants identically.

**Invariants**: `TuningPreferencesDataStore.kt <= 2,410` LoC; non-public `TuningPreferencesDataStore` constructor; zero new `runBlocking` in `SettingsDataStore.kt`; zero changes to `TuningConfig` public constructor signature or `invalidateAutoPauseCache()` call sites; 9-locale parity N/A (`0` UI strings).

### REQ-SET-128: Preference/DataStore Singleton Constructor Privatization, `applicationContext` Normalization & Leak Elimination (`ATT-8121`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-130`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `SettingsDataStore.kt`, `MyPreferenceManager.kt`, `ProFeatureManager.kt`, `ATrainingTrackerMap.kt`, `ZonesSettingsViewModel.kt`, `ZoneSettingsScreen.kt`, `TrackingViewModel.kt`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `SupporterDebugSection.kt`
- **Rationale**: Although `TuningPreferencesDataStore` was already privatized in `ATT-7874` (`REQ-TRK-079.1`), `SettingsDataStore`, `MyPreferenceManager`, and `ProFeatureManager` still expose public constructors that allocate uncancelled `SupervisorJob` coroutine scopes and/or retain raw `Activity` contexts across 24 production call sites, while `ATrainingTrackerMap.kt` retains an unused `tuningConfigFlow.collectAsState` collector (`ATT-8121`).
- **Description**:
  1. *Singleton Encapsulation & `applicationContext` Normalization (`REQ-SET-128.1`)*: `SettingsDataStore`, `MyPreferenceManager`, and `ProFeatureManager` SHALL enforce `private` primary constructors (preventing direct production instantiation at compile time), normalize retained contexts to `context.applicationContext ?: context`, and provide thread-safe `getInstance(context)` alongside `@VisibleForTesting internal fun createForTesting(...)` (with injectable test `CoroutineScope`/`DataStore`) and thread-safe `setInstanceForTesting(...)`.
  2. *Shared Scope Reuse & Production Caller Migration (`REQ-SET-128.2`)*: `MyPreferenceManager` SHALL reuse a single process-wide supervised background coroutine scope across calls (zero orphaned `SupervisorJob` allocations per invocation).
  3. *Shared Scope Reuse & Production Caller Migration (`REQ-SET-128.3`)*: All production callers of `SettingsDataStore(...)` (5 sites in 3 files), `MyPreferenceManager(...)` (17 sites in 13 files), and `ProFeatureManager(...)` (2 sites in 2 files) SHALL migrate to `getInstance(...)`.
  4. *Dead Map Collector Removal (`REQ-SET-128.4`)*: `ATrainingTrackerMap.kt` SHALL remove the unused `tuningDataStore`/`tuningConfig` (`tuningConfigFlow.collectAsState`) local declarations and their unused imports.
  5. *JVM/Robolectric Singleton Isolation & Hot-Path Invariants (`REQ-SET-128.5`)*: `SettingsDataStore.getInstance(context)` and `MyPreferenceManager.getInstance(context)` SHALL preserve `InMemoryPreferencesDataStore` fallback for unmocked JVM tests while upgrading an auto-created fallback (`!isTestOverride`) when a real `filesDir` context arrives, with zero added `runBlocking` in `SettingsDataStore.kt` (`REQ-SET-079`).
- **Localization Parity**: `N/A - 0 string changes`
**Acceptance Criteria (Given-When-Then)**:
• *Given* `SettingsDataStore`, `MyPreferenceManager`, and `ProFeatureManager`, *When* inspected reflectively and called via `getInstance(activity)` and `getInstance(application)`, *Then* zero non-synthetic public constructors exist, `getInstance` returns identical singleton instances, and retained contexts are `applicationContext` (never `Activity`).
• *Given* repeated calls to `MyPreferenceManager.getInstance` / `createForTesting`, *When* inspected, *Then* all instances share one process-wide `SupervisorJob` scope without allocating orphaned scopes.
• *Given* `ATrainingTrackerMap.kt`, *When* rendered or inspected, *Then* no unused `TuningPreferencesDataStore` collector exists.

**Invariants**: `TuningPreferencesDataStore.kt` untouched (`<= 2,410` LoC, `REQ-TRK-079.1`); zero `runBlocking` in `SettingsDataStore` reads (`REQ-SET-079`); `AndroidViewModel` `@JvmOverloads` reflective constructors preserved; `0` UI string changes.

### REQ-SET-131: Zero-`runBlocking`, Cold-Start-Safe Smartphone Raw Telemetry Opt-In Resolution (`ATT-9578`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-133`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `TuningPreferencesDataStore.kt`, `SettingsDataStoreJavaHelper.kt`, `SmartphoneRawTelemetryRecorder.kt`, `DataStoreHotPathContractTest.kt`
- **Rationale**: Eliminates main-thread `runBlocking` DataStore reads introduced for `recordSmartphoneRawTelemetryEnabled` (`b0bf0bc1` in `SettingsDataStoreJavaHelper.kt`, relocated to `SmartphoneRawTelemetryRecorder.isEnabled` in `7b225dee`) while preserving 100% cold-start opt-in accuracy (`TST-EXP-045.1`) across `TrackerService` start/resume hot paths without blocking the service main thread (`REQ-SET-079`).
- **Description**:
  1. *Cold-Start-Safe Eager Cache & Dual-Write Mirror (`REQ-SET-131.1`)*: `TuningPreferencesDataStore` SHALL replace the lazily initialized `recordSmartphoneRawTelemetryEnabled` flow with an eagerly initialized boolean state holder (`_recordSmartphoneRawTelemetryEnabled`) declared strictly before `init`.
  2. *Cold-Start-Safe Eager Cache & Dual-Write Mirror (`REQ-SET-131.2`)*: When `dataStoreOverride == null`, construction SHALL synchronously seed both `_tuningConfigStateFlow` (`TuningConfig.recordSmartphoneRawTelemetryEnabled`) and `_recordSmartphoneRawTelemetryEnabled` from default `SharedPreferences` (`KEY_RECORD_SMARTPHONE_RAW_TELEMETRY.name`, default `false`, exception-safe).
  3. *Cold-Start-Safe Eager Cache & Dual-Write Mirror (`REQ-SET-131.3`)*: All write paths (`saveTuningConfig`, `updateRecordSmartphoneRawTelemetryEnabled` via `editAndSync`, `resetToDefaults`) and the `init` DataStore collector SHALL synchronize both flows and update default `SharedPreferences` via `.apply()` strictly when `dataStoreOverride == null` and the mirrored value differs.
  4. *Cold-Start-Safe Eager Cache & Dual-Write Mirror (`REQ-SET-131.4`)*: When `dataStoreOverride != null`, `SharedPreferences` SHALL NOT be read or mutated.
  5. *Non-Blocking $O(1)$ Java Bridge (`REQ-SET-131.5`)*: `SettingsDataStoreJavaHelper.isRecordSmartphoneRawTelemetryEnabled(context: Context): Boolean` SHALL read `getTuningConfig(context).recordSmartphoneRawTelemetryEnabled` in $O(1)$ with zero `runBlocking`, preserving its public `@JvmStatic` signature and `mockkStatic(SettingsDataStoreJavaHelper::class)` compatibility (`REQ-SET-079.2`).
  6. *Zero-`runBlocking` Recorder Opt-In Delegation (`REQ-SET-131.6`)*: `SmartphoneRawTelemetryRecorder.isEnabled(context: Context?): Boolean` SHALL remove `runBlocking { ...recordSmartphoneRawTelemetryFlow.first() }` and delegate directly to `SettingsDataStoreJavaHelper.isRecordSmartphoneRawTelemetryEnabled(context)` inside its exception-safe guard so `TrackerService` start/resume hot paths never park the main thread while preserving `TST-EXP-045.1` cold-start accuracy.
  7. *Hot-Path Contract Regression Guard & Budgets (`REQ-SET-131.7`)*: `DataStoreHotPathContractTest` SHALL continue banning `runBlocking` in `SettingsDataStoreJavaHelper.kt`.
  8. *Hot-Path Contract Regression Guard & Budgets (`REQ-SET-131.8`)*: The system SHALL additionally assert that `SmartphoneRawTelemetryRecorder.kt` contains zero `runBlocking` calls outside timeout-bounded `stopBlocking()`.
  9. *Hot-Path Contract Regression Guard & Budgets (`REQ-SET-131.9`)*: `TuningPreferencesDataStore.kt` SHALL stay (`ArchitectureConformanceContractTest`), `TrackerService.java` and `TrainingApplication.java` untouched, and `0` string changes.
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-079` (`ATT-3999`) and `REQ-EXP-045.1` (`ATT-9348`) on `TuningPreferencesDataStore.kt`, `SettingsDataStoreJavaHelper.kt`, `SmartphoneRawTelemetryRecorder.kt`, and `DataStoreHotPathContractTest.kt`.
  2. *Historical Origin & Commit Trace*: `b0bf0bc1` (`ATT-9348`) added `runBlocking` in `SettingsDataStoreJavaHelper.kt`; `ATT-9569` flagged `DataStoreHotPathContractTest`; `7b225dee` (`ATT-8136`) relocated `runBlocking` into `SmartphoneRawTelemetryRecorder.isEnabled()`.
  3. *Root Reason for Existing Formulation*: Prevented stale cold-start `StateFlow` `initialValue = false` from silently dropping raw smartphone telemetry on fresh process launch or post-crash `TrackerService` restart.
  4. *Preservation of Core Invariants*: DataStore remains single authoritative source of truth (`ADR-005`), cold-start accuracy (`TST-EXP-045.1`) is 100% preserved, main-thread `runBlocking` DataStore reads are eliminated across both `SettingsDataStoreJavaHelper` and `SmartphoneRawTelemetryRecorder`, and `mockkStatic` / `InMemoryPreferencesDataStore` isolation remain intact.
**Acceptance Criteria (Given-When-Then)**:
• *Given* `recordSmartphoneRawTelemetryEnabled = true` was persisted via `saveTuningConfig` or `updateRecordSmartphoneRawTelemetryEnabled(true)`, *When* a cold start occurs (`TuningPreferencesDataStore.setInstanceForTesting(null)`) and `SmartphoneRawTelemetryRecorder.isEnabled(context)` or `SettingsDataStoreJavaHelper.isRecordSmartphoneRawTelemetryEnabled(context)` is invoked synchronously, *Then* both return `true` immediately in $O(1)$ without `runBlocking`.
• *Given* `resetToDefaults()` or `updateRecordSmartphoneRawTelemetryEnabled(false)` executes, *When* a cold start follows, *Then* both accessors return `false` immediately.
• *Given* `DataStoreHotPathContractTest` executes, *When* auditing `SettingsDataStoreJavaHelper.kt` and `SmartphoneRawTelemetryRecorder.kt`, *Then* zero `runBlocking` DataStore reads exist.

**Invariants**: Zero `runBlocking` DataStore reads; `TST-EXP-045.1` cold-start accuracy preserved; `dataStoreOverride != null` unit tests hermetically isolated from `SharedPreferences`; `mockkStatic(SettingsDataStoreJavaHelper::class)` preserved; `TuningPreferencesDataStore.kt <= 2,410` LoC; `0` edits to `TrackerService.java`, `TrainingApplication.java`, UI, or strings.

### REQ-SET-152: Expert Settings Running Dynamics Section — Per-Metric Display Toggles, Inline Summaries, Info Dialogs & Cross-Surface Reactive Display Gating (`ATT-10486`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-152`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `TuningPreferencesDefaults.kt`, `TuningPreferencesDataStore.kt`, `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `RunningDynamicsSection.kt`, `WorkoutDataMapper.kt`, `LiveWorkoutCardOverlay.kt`, `WorkoutSummary.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutDetailTabConfig.kt`, `RunningDynamicsSummary.kt`, `RunningDynamicsSummaryCard.kt`, `TelemetryChartStack.kt`, `TelemetryChartsConfigSheet.kt`, `FullScreenWorkoutScrubberModels.kt`, `FullScreenWorkoutMapOverlay.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `EditSensorFieldViewModel.kt`, `strings_running_dynamics.xml`
- **Rationale**: Novice and casual runners are overwhelmed when all 5 advanced Running Dynamics metrics appear unconditionally across the Aftermath Extrema table (doubling row height from 5 to 10 rows), Running Dynamics summary card, telemetry charts, and Cockpit sensor picker. Progressive disclosure via per-metric display toggles keeps `Step Length` and `Vertical Oscillation` visible by default while letting power users enable any or all metrics anytime without losing historical recorded data.
- **Description**:
  1. *DataStore Persistence, Novice-Friendly Defaults & Display-Only Invariant (`REQ-SET-152.1`)*: `TuningConfig` and `TuningPreferencesDataStore` SHALL persist 5 independent boolean display-visibility flags (`showStepLength` default `true`, `showVerticalOscillation` default `true`, `showGroundContactTime` default `false`, `showVerticalRatio` default `false`, `showGroundContactBalance` default `false`), register all 5 keys in `ALL_KEYS` so global "Reset to Defaults" restores factory defaults cleanly, and govern UI display & selection strictly without disabling underlying sensor acquisition, `WorkoutSamples.db` / `WorkoutSummaries.db` / `Laps.db` storage, `ErtsRunningDynamicsRecomputer`, or FIT export.
  2. *Expert Settings Accordion Section, Inline Summaries & Educational `(i)` Info Sheet (`REQ-SET-152.2`)*: `AdvancedTuningScreen` SHALL include a collapsible `Running Dynamics` (`TuningSection.RUNNING_DYNAMICS`) `TuningAccordionSection` with dynamic active-metrics subtitle (`TuningSubtitleFormatter.formatRunningDynamicsSubtitle`), listing all 5 metrics using standardized `TuningToggleItem` controls (zero raw `Switch(`, zero `FilterChip(`, zero nested `ElevatedCard(` per `docs/design_guidelines.md`), a 1-sentence novice-friendly inline summary under each toggle, and a `>= 48.dp` `(i)` info `IconButton` opening an `AppModalBottomSheet` (`RunningDynamicsMetricInfoSheet`) detailing measurement methods, typical physiological ranges, training/economy interpretation, and the display-only data-retention guarantee.
  3. *Consistent Reactive Display Gating Across All 4 UI Surfaces (`REQ-SET-152.3`)*: All 4 UI surfaces SHALL reactively observe `TuningConfig`: (a) Aftermath Extrema tables (`WorkoutSummary`, `WorkoutDetailTabbedContent`, `WorkoutDetailTabConfig`, `WorkoutDataMapper`, `LiveWorkoutCardOverlay`) omit rows for disabled Running Dynamics metrics while retaining full historical data in domain cache so toggling a metric ON immediately reveals historical rows; (b) `RunningDynamicsSummaryCard` and `WorkoutDetailSectionAvailability` show only enabled metrics with data and auto-hide the entire summary card/section when zero enabled Running Dynamics metrics have data; (c) `TelemetryChartStack`, `TelemetryChartsConfigSheet`, `MapDetailLayout`, `TrackOnMapScreen`, `FullScreenWorkoutMapOverlay`, and `FullScreenWorkoutMapScrubberPanel` exclude disabled Running Dynamics chart kinds and scrubber metrics; (d) `EditSensorFieldViewModel` (`shouldIncludeSensorType`) excludes disabled Running Dynamics `SensorType`s from the Cockpit sensor picker while preserving pre-existing saved tiles (`type == initialSensorType`) without crashing or corrupting Cockpit layouts.
  4. *9-Language Localization Parity & Visual Layout Resilience (`REQ-SET-152.4`)*: All section headers, subtitles, short inline summaries, and `(i)` info dialog content SHALL be naturally localized across all 9 locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) in `strings_running_dynamics.xml` with zero emojis, verified via `TranslationParityTest` and `Rule 8.5` visual inspection in `en` and stress locale `de` (`360.dp`, `1.3x` font scale).
- **Localization Parity**: `Verified (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — strings_running_dynamics.xml, TranslationParityTest 12/12 PASS)`
**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh install (default `TuningConfig`), *When* the user opens Expert Settings -> Running Dynamics, *Then* `Step Length` and `Vertical Oscillation` are toggled ON, while `Ground Contact Time`, `Vertical Ratio`, and `Ground Contact Balance` are toggled OFF, and tapping global "Reset to Defaults" restores this exact state.
• *Given* a recorded run containing all 5 Running Dynamics metrics and default Expert Settings, *When* the user opens the workout in Aftermath, *Then* only `Step Length` and `Vertical Oscillation` appear in the Extrema table, `RunningDynamicsSummaryCard`, Aftermath telemetry charts, "Visible Charts" config sheet, and full-screen map scrubber; `GCT`, `Vertical Ratio`, and `GCT Balance` are hidden.
• *Given* the same historical run, *When* the user turns ON `Ground Contact Time` and `Ground Contact Balance` in Expert Settings and returns to the workout, *Then* both metrics immediately appear with their recorded historical data intact.
• *Given* `Ground Contact Balance` and `Vertical Ratio` are toggled OFF, *When* the user opens the Cockpit sensor picker to add or change a sensor field, *Then* those disabled sensors are not listed; when editing a pre-existing saved tile configured with a disabled sensor, the dialog opens cleanly without crashing or corrupting the layout.
• *Given* the user taps the `(i)` info button next to any Running Dynamics toggle in Expert Settings, *When* the info sheet opens, *Then* localized biomechanical details, typical reference ranges, and the display-only recording notice are displayed cleanly across all 9 locales.
• *Given* all 5 Running Dynamics metrics are toggled OFF, *When* the user views a run workout in Aftermath, *Then* the Extrema table shows no Running Dynamics rows, `RunningDynamicsSummaryCard` is completely hidden, and no Running Dynamics charts or scrubber metrics appear.

**Invariants**: Zero sensor recording, SQLite storage, or FIT export suppression; `TuningDesignGuidelinesContractTest` (`0` raw `Switch(`, `FilterChip(`, nested `ElevatedCard(`) and `TranslationParityTest` (`9/9` locales) pass; `Rule 82` async hydration (`initial = null`) preserved in `AdvancedTuningScreen`.

## 2. Training Zones, Athlete Physiology & Performance Profiling

### REQ-SET-001: HR and Power training zones (5-zone model) [Implemented]
- **Tests**: `TST-SET-082`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ZoneSettingsScreen.kt`, `ZonesSettingsViewModel.kt`, `ZonePreviewComponents.kt`, `HrvDfaA1SettingsSection.kt`
- **Rationale**: Configurable 5-zone heart rate and cycling power thresholds enable athletes to pace workouts inside targeted intensity zones.
- **Description**: The training zone configuration screen (`ZoneSettingsScreen.kt`) SHALL allow athletes to inspect, adjust, and persist 5-zone thresholds for Heart Rate and Power per sport profile.

### REQ-SET-082: Timestamped Zone Boundary Snapshots per ZoneType & Historical Workout Zone Resolution [Verified]
- **Tests**: `TST-SET-082`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `AthleteMetricsDatabaseManager.kt`, `AthleteMetricsRepository.kt`, `SettingsDataStore.kt`, `WorkoutRepository.kt`, `TelemetryMetricGraph.kt`, `ZonesSettingsViewModel.kt`, `ZoneSettingsScreen.kt`, `PhysiologicalThresholdsCard.kt`, `ZoneHistoryDialog.kt`
- **Rationale**: Currently, training zone boundaries (`HR_RUN`, `HR_BIKE`, `PWR_BIKE`) are stored only as single un-timestamped preferences in `SettingsDataStore`. When an athlete updates zone boundaries, past workouts in Workout Summaries, Workout Details, and Telemetry Graphs retroactively re-evaluate against modern boundaries, distorting training history.
- **Description**:
  1. *Atomic Timestamped Zone Snapshot Persistence (`REQ-SET-082.1`)*: The system SHALL persist training zone boundary vectors as atomic snapshots in `AthleteMetrics.db` (`zone_history` table) with columns `_id` (INTEGER PRIMARY KEY AUTOINCREMENT), `timestamp_ms` (INTEGER NOT NULL), `zone_type` (TEXT NOT NULL), and `boundaries` (TEXT NOT NULL, holding comma-separated integer thresholds).
  2. *Atomic Timestamped Zone Snapshot Persistence (`REQ-SET-082.2`)*: The database schema SHALL define index `idx_zone_history_type_time` on `(zone_type, timestamp_ms DESC, _id DESC)`.
  3. *Atomic Timestamped Zone Snapshot Persistence (`REQ-SET-082.3`)*: `AthleteMetricsDbHelper.DB_VERSION` SHALL be incremented to `2`, referenced directly in `DatabaseSchemaRegistry.kt` pursuant to Rule 62, and verified with `onCreate`/`onUpgrade` schema parity pursuant to Rule 64.
  4. *Atomic Timestamped Zone Snapshot Persistence (`REQ-SET-082.4`)*: Boundary vectors SHALL strictly enforce ascending monotonicity ($Z_1 < Z_2 < \dots < Z_n$) where `HR_RUN` and `HR_BIKE` require exactly 4 cutoffs and `PWR_BIKE` requires exactly 6 cutoffs.
  5. *Atomic Timestamped Zone Snapshot Persistence (`REQ-SET-082.5`)*: Invalid or non-monotonic vectors SHALL be rejected.
  6. *Atomic Timestamped Zone Snapshot Persistence (`REQ-SET-082.6`)*: On database upgrade to `v2` or fresh install, initial baseline snapshots SHALL be seeded from existing `SettingsDataStore` values inside a single SQLite transaction so existing users experience zero data loss.
  7. *Unidirectional Projection to SettingsDataStore (`REQ-SET-082.7`)*: Whenever a zone snapshot is inserted, updated, or deleted, the system SHALL update `SettingsDataStore` with the chronologically latest snapshot (`max(timestamp_ms)`) for that `ZoneType`.
  8. *Unidirectional Projection to SettingsDataStore (`REQ-SET-082.8`)*: Background sensor loops, HUD tiles, and live-tracking cockpits SHALL continue reading `SettingsDataStore` for zero-latency, lock-free $O(1)$ in-memory telemetry evaluation.
  9. *Historical Workout Zone Resolution (`REQ-SET-082.9`)*: The system SHALL provide `getEffectiveZoneBoundaries(zoneType: ZoneType, workoutStartTimeMs: Long): List<Int>` querying `zone_history` for the latest snapshot satisfying `zone_type = ? AND timestamp_ms <= workoutStartTimeMs ORDER BY timestamp_ms DESC, _id DESC LIMIT 1`.
  10. *Historical Workout Zone Resolution (`REQ-SET-082.10`)*: If no snapshot exists with `timestamp_ms <= workoutStartTimeMs`, the query SHALL fall back to the earliest recorded snapshot for that `zoneType`, and if no snapshots exist in `zone_history`, to `SettingsDataStore` defaults.
  11. *Aftermath Analytics & Visualizations Integration (`REQ-SET-082.11`)*: In `WorkoutRepository.kt`, `getHeartRateZoneDistribution(workoutId, bSportType)` and `getPowerZoneDistribution(workoutId)` SHALL resolve the workout's start timestamp from `WorkoutSummaries` and compute zone distributions using `getEffectiveZoneBoundaries`.
  12. *Aftermath Analytics & Visualizations Integration (`REQ-SET-082.12`)*: In `WorkoutDetailTabbedContent.kt`, `MapDetailLayout.kt`, and `TelemetryMetricGraph.kt`, zone band coloring, horizontal dashed threshold lines, scrubbing badges, and marginal zone distribution bars SHALL evaluate against the effective zone thresholds valid at `workoutStartTimeMs`.
  13. *Profile & Zones Management UI & Backdating (`REQ-SET-082.13`)*: In `Profile & Zones` (`ZoneSettingsScreen.kt`, `PhysiologicalThresholdsCard.kt`, `ZonesSettingsViewModel.kt`), normal zone edits via sliders or the Zone Calculator SHALL save a new snapshot with `timestamp_ms = System.currentTimeMillis()`.
  14. *Profile & Zones Management UI & Backdating (`REQ-SET-082.14`)*: The UI SHALL provide a dedicated "History" action launching a historical snapshots dialog allowing athletes to view past snapshots, add a backdated snapshot for a previous date, or edit/delete past snapshots with date selection and monotonicity validation.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a zone snapshot $S_1$ recorded at $t_1 = \text{2025-01-01}$ with bike power threshold $Z_4 = 250\text{ W}$, a workout $W_1$ recorded at $t_2 = \text{2025-06-01}$, and a newer snapshot $S_2$ recorded at $t_3 = \text{2026-01-01}$ with $Z_4 = 284\text{ W}$,
• *When* the user views $W_1$ in Workout Summaries, Workout Details, or Telemetry Graphs,
• *Then* the Power Zone distribution, telemetry band colors, and scrubbing badges SHALL calculate against $S_1$ ($250\text{ W}$), whereas workouts recorded after $t_3$ calculate against $S_2$ ($284\text{ W}$).
• *Given* an athlete in `Profile & Zones` who enters new zone cutoffs for a past date,
• *When* the athlete saves the historical snapshot,
• *Then* the snapshot SHALL be persisted in `AthleteMetrics.db` with the selected past timestamp, and workouts recorded after that date SHALL dynamically resolve against it.
• *Given* an attempt to save non-monotonic cutoffs (e.g. $Z_2 \le Z_1$),
• *Then* persistence SHALL fail with an `IllegalArgumentException` and the UI SHALL surface a localized validation error.

**Invariants**: Monotonicity ($Z_1 < Z_2 < \dots < Z_n$) is strictly enforced; `SettingsDataStore` remains synchronized with the latest snapshot; live cockpit $O(1)$ latency is preserved; `AthleteMetrics.db` migration maintains `onCreate`/`onUpgrade` parity.

### REQ-SET-135: Unified Sport-Specific Physiological Thresholds Storage, History & hrTSS/HRV Sync (`ATT-9628`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-135`
- **System Requirement(s)**: `Derived (SW-only)` — internal physiological threshold storage, Banister `hrTSS`/PMC computation, and Aftermath HRV threshold sync extending `REQ-UI-391`, `REQ-UI-401`, `REQ-PER-037`, `REQ-SET-079`, and `REQ-SET-082` without external hardware, HAL, SQLite DDL, or cloud API changes.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ZoneCalculationMath.kt`, `AthleteMetricsDatabaseManager.kt`, `SettingsDataStore.kt`, `AthleteMetricsRepository.kt`, `PowerPhysiologyCalculator.kt`, `WorkoutSummariesDatabaseManager.java`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `TrackOnMapAftermathViewModel.kt`, `TrackOnMapScreen.kt`, `HrvThresholdSummaryCard.kt`, `WorkoutDetailTabbedContent.kt`, `ZoneSettingsScreen.kt`
- **Rationale**: Consolidating sport-specific `HRmax`, `LTHR` (`LT2`), and `LT1` (`AeT`) alongside existing `HRrest`, `FTP`, `CP`, and `W'` inside `AthleteMetrics.db` with atomic `SettingsDataStore` projection eliminates scattered threshold storage so historical `hrTSS`/PMC calculations, Aftermath HRV threshold acceptance, `.attbackup` archives, and downstream sync engines (`ATT-8026`, `ATT-9622`) share a single timestamped source of truth.
- **Description**:
  1. *Extended `AthleteMetricType` & Idempotent Legacy `KEY_HR_MAX` Seeding (`REQ-SET-135.1`)*: `AthleteMetricType` SHALL add 7 validated enum constants without incrementing `AthleteMetricsDbHelper.DB_VERSION` (`2`): `HR_MAX_RUN_BPM` (`80..240`), `HR_MAX_BIKE_BPM` (`80..240`), `LTHR_RUN_BPM` (`80..230`), `LTHR_BIKE_BPM` (`80..230`), `LT1_HR_RUN_BPM` (`60..220`), `LT1_HR_BIKE_BPM` (`60..220`), and `LT1_PWR_BIKE_WATTS` (`30..500`).
  2. *Extended `AthleteMetricType` & Idempotent Legacy `KEY_HR_MAX` Seeding (`REQ-SET-135.2`)*: `AthleteMetricType.fromNameOrNull()` SHALL use non-throwing `safeEnumValueOfOrNull` so `fromCursorBatch()` safely skips unknown future tokens.
  3. *Extended `AthleteMetricType` & Idempotent Legacy `KEY_HR_MAX` Seeding (`REQ-SET-135.3`)*: `AthleteMetricsRepository.ensureSeededLocked()` SHALL run an independent idempotent migration guarded by `KEY_SPORT_HR_MAX_SEEDED` (executing even when `KEY_ATHLETE_METRICS_SEEDED == true`) seeding missing `HR_MAX_RUN_BPM`/`HR_MAX_BIKE_BPM` entries from legacy `KEY_HR_MAX` in a single transaction without duplicating rows on subsequent launches or resurrecting user-deleted entries.
  4. *Sport-Specific `SettingsDataStore` Sync, Non-Blocking Snapshot & Historical Lookup (`REQ-SET-135.4`)*: `SettingsDataStore` SHALL add keys `hr_max_run`, `hr_max_bike`, `lthr_run`, `lthr_bike`, `lt1_hr_run`, `lt1_hr_bike`, `lt1_pwr_bike`, reactive `Flow<Int?>` accessors, bounds-clamped setters, and $O(1)$ non-blocking `SettingsSnapshot` fields/sync getters (zero `runBlocking`, `REQ-SET-079`).
  5. *Sport-Specific `SettingsDataStore` Sync, Non-Blocking Snapshot & Historical Lookup (`REQ-SET-135.5`)*: Legacy `hrMaxFlow` SHALL resolve `max(hr_max_run, hr_max_bike)` falling back to `KEY_HR_MAX`
  6. *Sport-Specific `SettingsDataStore` Sync, Non-Blocking Snapshot & Historical Lookup (`REQ-SET-135.6`)*: `setHrMaxRun`/`setHrMaxBike` and `saveCalculatedHeartRateZones` SHALL keep sport keys and `KEY_HR_MAX` atomically consistent.
  7. *Sport-Specific `SettingsDataStore` Sync, Non-Blocking Snapshot & Historical Lookup (`REQ-SET-135.7`)*: `AthleteMetricsRepository` SHALL project insert/update/delete across all 12 `AthleteMetricType` entries into `SettingsDataStore` and provide `getEffectiveThresholdsAt(sportType: BSportType, timestampMs: Long): EffectivePhysiologicalThresholds` backed by `AthleteMetricsDataSource.getEntryEffectiveAt()`.
  8. *Sport-Specific Historical `hrTSS` & PMC Integration (`REQ-SET-135.8`)*: `PowerPhysiologyCalculator.calculateHrTss()` and `resolveWorkoutTrainingLoad()` SHALL accept optional `lthrBpm: Double? = null`, normalizing 1-hour TRIMP against `thresholdHrr = (lthrBpm - safeHrRest) / (safeHrMax - safeHrRest)` when valid (`hrTSS = 100.0` at `LTHR` for 1 h) and preserving the existing `85% HRR` (`LTHR_HR_RESERVE_FRACTION`) result bit-for-bit when `lthrBpm` is unset or invalid.
  9. *Sport-Specific Historical `hrTSS` & PMC Integration (`REQ-SET-135.9`)*: `WorkoutTrainingLoadSample` SHALL carry `bSportType: BSportType = BSportType.UNKNOWN` populated from `WorkoutSummaries.B_SPORT` in `WorkoutSummariesDatabaseManager.getWorkoutTrainingLoadRecords()`.
  10. *Sport-Specific Historical `hrTSS` & PMC Integration (`REQ-SET-135.10`)*: `computePerformanceManagementChart()` SHALL accept an optional `thresholdResolver` wired from `AthleteProfileViewModel`'s in-memory `repository.entriesFlow` (recomputing PMC only on physiological threshold changes and preserving 0 recomputations on `WEIGHT_KG`/tab toggles).
  11. *Aftermath HRV Threshold Acceptance Persistence & Exhaustive Metric Handling (`REQ-SET-135.11`)*: `TrackOnMapAftermathViewModel.updateHrZones(newHrvt1, newHrvt2, recalculateZones = true)` and `TrackOnMapScreen` fallback SHALL persist accepted `HRVT1`/`HRVT2` into `LT1_HR_*`/`LTHR_*` by workout `BSportType` via `AthleteMetricsRepository` (syncing `SettingsDataStore`) alongside optional zone recalculation.
  12. *Aftermath HRV Threshold Acceptance Persistence & Exhaustive Metric Handling (`REQ-SET-135.12`)*: `updateFtp(newFtp, lt1PowerWatts = null, recalculateZones = true)` and `HrvThresholdSummaryCard` (`onUpdatePowerThresholds`) SHALL persist `FTP_WATTS` and optional valid `LT1_PWR_BIKE_WATTS`.
  13. *Aftermath HRV Threshold Acceptance Persistence & Exhaustive Metric Handling (`REQ-SET-135.13`)*: `ZoneSettingsScreen` HR calculator save SHALL persist `HR_MAX_*`.
  14. *Aftermath HRV Threshold Acceptance Persistence & Exhaustive Metric Handling (`REQ-SET-135.14`)*: `AthleteProfileScreen` SHALL handle all 12 `AthleteMetricType` entries cleanly via 9-locale `strings_athlete_thresholds.xml`.
  15. *`.attbackup` Round-Trip Parity, Forward-Compatibility & Governance Invariants (`REQ-SET-135.15`)*: `.attbackup` backup (`BackupManager`) and restore (`MigrationEngine`) SHALL preserve all 12 `AthleteMetricType` timestamped histories in `AthleteMetrics.db` (`DB_VERSION = 2`) and all sport-specific `SettingsDataStore` keys identically while safely ignoring unknown future `metric_type` tokens, preserving `DataStoreHotPathContractTest`, `TranslationParityTest` (9 locales), `DatabaseSchemaRegistry`, and `ArchitectureConformanceContractTest` ceilings.
- **Localization Parity**: `9/9` locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) in `strings_athlete_thresholds.xml` (`Rule 9.4`, 7 concise metric labels, 0 format specifiers, 0 `&#10;`).
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Extends `REQ-UI-391` (`AthleteMetrics.db` & unidirectional `SettingsDataStore` sync), `REQ-UI-401` (`hrTSS` & Banister PMC), `REQ-PER-037` (Aftermath HRV zone updates), `REQ-SET-079` (non-blocking `SettingsSnapshot`), and `REQ-SET-082` (`AthleteMetrics.db` v2).
  2. *Historical Origin & Commit Trace*: `ATT-3704`, `61ccb801` (`ATT-3862`), `e5d9225e` (`ATT-3860`), `ATT-3859`, `ecd33130` (`ATT-4844`), `01f03b20` (`ATT-8122`).
  3. *Root Reason for Existing Formulation*: Unidirectional SQLite->DataStore SSoT guaranteed $O(1)$ lock-free cockpit reads, while `85% HRR` was used before sport-specific `LTHR` persistence existed.
  4. *Preservation of Core Invariants*: Zero SQLite schema bump (`DB_VERSION = 2`), bit-for-bit `85% HRR` fallback when `LTHR` unset, zero `runBlocking` in hot paths, `hrMaxFlow` fallback intact, `WEIGHT_KG`/tab toggles trigger 0 PMC recomputations, and all monolith LoC ceilings preserved.
**Acceptance Criteria (Given-When-Then)**:
• *Given* an existing user has legacy `KEY_HR_MAX = 188` in `SettingsDataStore` (including with `KEY_ATHLETE_METRICS_SEEDED = true`), *When* `AthleteMetricsRepository` initializes, *Then* `HR_MAX_RUN_BPM = 188` and `HR_MAX_BIKE_BPM = 188` are idempotently seeded without duplicates on subsequent launches.
• *Given* `LTHR_RUN_BPM = 172` and `HR_MAX_RUN_BPM = 190` effective `2026-10-01`, *When* `PowerPhysiologyCalculator` computes `hrTSS` for a running workout on `2026-10-15`, *Then* it uses `LTHR = 172` and `HRmax = 190`; when `LTHR` is unset, it preserves the existing `85% HRR` result bit-for-bit.
• *Given* an athlete accepts Aftermath HRV thresholds (`HRVT1 = 142 bpm`, `HRVT2 = 168 bpm`) on a cycling workout, *When* the update completes, *Then* `LT1_HR_BIKE_BPM = 142` and `LTHR_BIKE_BPM = 168` are persisted in `AthleteMetrics.db` and reflected in `SettingsDataStore`.
• *Given* an `.attbackup` archive is created after recording all 7 new threshold types and restored, *When* restore finishes, *Then* all timestamped threshold histories and `SettingsDataStore` values match identically and unknown future enum tokens are ignored safely.

**Invariants**: `AthleteMetricsDbHelper.DB_VERSION = 2` unchanged; bit-for-bit `85% HRR` fallback; zero `runBlocking` in hot paths; `SettingsDataStore <= 1,500`, `AthleteProfileScreen <= 1,975`, `WorkoutSummariesDatabaseManager <= 3,148` LoC; `9/9` locale parity in `strings_athlete_thresholds.xml`.

### REQ-SET-136: Unified Expert-Gated Physiological Threshold Editor in Zones Tabs & Fitness Hub Separation (`ATT-9627`, refined `ATT-9767`, `ATT-9793`, `ATT-9807`, `ATT-10229`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-136`
- **System Requirement(s)**: `Derived (SW-only)` — Compose UI workflow and validation over existing `AthleteMetricsRepository` and `TuningPreferencesDataStore` (`REQ-SET-135`, `REQ-UI-373`, `REQ-UI-391`, `REQ-UI-399`, `REQ-UI-403`) without hardware, HAL, SQLite schema, or cloud API changes.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PhysiologicalThresholdsCard.kt`, `ZonesSettingsViewModel.kt`, `ZoneSettingsScreen.kt`, `ZoneCalculatorDialog.kt`, `ZoneCalculationMath.kt`, `ZoneValidator.kt`, `ZoneNumberParser.kt`, `LocaleNumberParser.kt`, `AthleteMetricsPlotMath.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `ATrainingTrackerApp.kt`
- **Rationale**: Making the **Zones** tabs the single authoritative Expert-gated editor for HR and Power physiological thresholds eliminates scattered editing dialogs, prevents accidental silent overwrites of custom `Z1..Zn` cutoffs, presents thresholds in ascending left-to-right order matching the Zone Bar, keeps `LT1` / `LT2` labeling coherent without unrelated toggle gating, and lets **Fitness & Physiology** focus cleanly on Body metrics and longitudinal trend inspection.
- **Description**:
  1. *Ascending HR Thresholds Card Layout (`REQ-SET-136.1`)*: `ZoneSettingsScreen.kt` (`HR Run`, `HR Bike`) SHALL render `PhysiologicalThresholdsCard` with strictly ascending left-to-right ordering (`[HR_REST_BPM | HR_MAX_*_BPM]`).
  2. *Collapsible Advanced Thresholds Control (`REQ-SET-136.2`)*: `AeT (LT1)` and `LTHR (LT2)` visibility inside `PhysiologicalThresholdsCard` SHALL use a decoupled collapsible **"Advanced Thresholds: AeT (LT1) & LTHR (LT2)"** control remaining collapsed by default unless an `AeT (LT1)` value is stored.
  3. *Coherent `LTHR` vs. `LTHR (LT2)` Labeling (`REQ-SET-136.3`)*: Whenever `LTHR` is shown without `AeT (LT1)` visible, `PhysiologicalThresholdsCard` SHALL label the field **"LTHR"** cleanly without displaying an orphaned `"LT2"` token.
  4. *Power (Bike) Thresholds Card Layout (`REQ-SET-136.4`)*: `Power (Bike)` SHALL expose `FTP`, optional `CP` + `W'` + estimator, and a decoupled collapsible **"Advanced Threshold: AeT (LT1)"** control placing `LT1_PWR_BIKE_WATTS` left of `FTP_WATTS` when expanded.
  5. *Inline Plain-Language Banner & Info Bottom Sheet (`REQ-SET-136.5`)*: Whenever `AeT (LT1)` is shown, `PhysiologicalThresholdsCard` SHALL display `thresholds_lt_info_banner`, while tapping `?` (`thresholds_info_button`) opens `ThresholdsInfoBottomSheet` explaining ascending threshold semantics cleanly without `"LT2"` text on Power Bike.
  6. *Decoupled Validated Threshold Persistence & Zone Boundary Consistency (`REQ-SET-136.6`, refined `ATT-10229`)*: Editing any threshold or zone cutoff SHALL parse grouped/decimal integer inputs cleanly (`"1,200"` -> `1200`, `"1.200"` -> `1200`, `"250,5"` -> `251`, `"1,234.5"` -> `1235`), enforce bounds and physiological order (`HRrest < LT1 < LTHR < HRmax`, `HRmax - HRrest >= 20 bpm`, `LT1_W < FTP`, and power stack `Z6 < 2500 W`), and persist thresholds without silently modifying custom `Z1..Zn` zone cutoffs.
  7. *Zone Recalculation Calculator Sheet (`REQ-SET-136.7`)*: `ZoneCalculatorDialog` SHALL pre-fill active tab thresholds, support Coggan 7-Zone Power plus 4 HR calculation models, confirm before overwriting custom zones, and snapshot `zone_history` on apply.
  8. *Fitness & Physiology Clean Hub Separation (`REQ-SET-136.8`)*: `AthleteProfileScreen` Tab 0 SHALL focus on Body Weight, grouped read-only threshold summaries, and Progression plots, replacing duplicate threshold creation editors with **"Edit in Zones"** deep navigation.
  9. *9-Language Localization Parity & Modularity (`REQ-SET-136.9`)*: All threshold labels, info text, and CTAs SHALL maintain 9/9 locale parity in `strings_athlete_thresholds.xml` with zero stress-locale wrapping defects while preserving UI modularity and contract tests.
- **Localization Parity**: `9/9` locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) in `strings_athlete_thresholds.xml` (`Rule 9.4`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* `enableCriticalPowerModel` is OFF in Expert Settings, *When* the user opens `Zones -> Power (Bike)`, *Then* `CP`, `W'`, and the 2-Point Estimator are hidden; toggling it ON displays them immediately.
• *Given* `enablePmcModel = true` (or `enablePmcModel = false` with only `LTHR` stored) and `enableAerobicEfficiencyModel = false` with no stored `LT1`, *When* opening `Zones -> Run HR` or `Zones -> Bike HR`, *Then* Row 1 shows `[HRrest (left) | HRmax (right)]`, Row 2 shows plain `"LTHR"` (never orphaned `"LT2"` and keeping `AeT (LT1)` collapsed by default), and expanding **"Advanced Thresholds: AeT (LT1) & LTHR (LT2)"** reveals `[AeT (LT1) (left) | LTHR (LT2) (right)]` together with the inline explanatory info banner; tapping `?` opens `ThresholdsInfoBottomSheet`.
• *Given* `Zones -> Bike Power` with `enableCogganPowerMetrics = true`, `enableCriticalPowerModel = true`, and `enableAerobicEfficiencyModel = false`, *When* `lt1PwrBike` is unset, *Then* `AeT (LT1)` is collapsed by default; when `lt1PwrBike` is set or the user expands **"Advanced Threshold: AeT (LT1)"**, Row 1 renders `[AeT (LT1) (left) | FTP (right)]`, Row 2 renders `[CP (left) | W' (right)]`, and the Power inline info banner explains `AeT (LT1) < FTP` and optional defaults.
• *Given* custom Power `Z1..Z6` cutoffs exist and the user edits `FTP` from `270 W` to `280 W` in `Zones -> Power (Bike)`, *When* the edit persists, *Then* `FTP_WATTS = 280` is saved to `AthleteMetrics.db` and `SettingsDataStore` while custom `Z1..Z6` cutoffs remain unchanged until explicit recalculation confirmation.
• *Given* `HRmax (Run) = 192` and `HRmax (Bike) = 184`, *When* switching between `HR (Run)` and `HR (Bike)`, *Then* each tab displays/persists its own sport-specific `HRmax` while `HRrest` stays synchronized globally.
• *Given* the user opens `Fitness & Physiology -> Body & Thresholds` with configured Weight, Resting HR, Max HR, LTHR, and Power thresholds, *When* inspecting summary cards and Progression chips, *Then* `HRmax (Run/Bike)` sits directly below `Resting HR` followed by `LTHR (Run/Bike)` before the Power block (`FTP | W/kg`, `CP | W'`), Progression filter chips follow `Weight | Resting HR | FTP | W/kg | CP | W'`, Body Weight remains directly editable, trends & history remain accessible, and tapping **"Edit in Zones"** opens the corresponding Zones tab directly.

**Invariants**: Zero SQLite schema changes (`DB_VERSION = 2`); zero silent `Z1..Zn` overwrite on threshold edit; `HRrest < LT1 < LTHR < HRmax` & `LT1_W < FTP`; ascending left-to-right field order; zero orphaned `"LT2"` label without `"LT1"` visible; `LT1`/`LT2` card visibility decoupled from `enableAerobicEfficiencyModel`; zero `FilterChip(` in `ZoneSettingsScreen.kt`; `9/9` locale parity.

### REQ-SET-137: Graphical Threshold Markers on Zone Bar & Configurable Display Option in Zones Settings (`ATT-9626`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-137`
- **System Requirement(s)**: `Derived (SW-only)` — Compose/Canvas visualization and DataStore preference option extending `REQ-UI-172`, `REQ-UI-376`, `REQ-UI-390`, `REQ-UI-2783`, `REQ-SET-135`, and `REQ-SET-136` without hardware, HAL, SQLite schema, or cloud API changes.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ZoneDisplayOptions.kt`, `SettingsDataStore.kt`, `ZoneDisplayOptionsControls.kt`, `ZoneGaugeState.kt`, `ZoneGaugeMath.kt`, `ZoneGaugeBar.kt`, `ZonePreviewComponents.kt`, `ZoneSettingsScreen.kt`, `TrackingViewModel.kt`
- **Rationale**: Athletes configuring physiological thresholds (`FTP`, `CP`, `LT1`, `LTHR`, `HRmax`) and riding/running with the Cockpit Zone Gauge benefit from seeing exact proportional threshold markers overlaid directly on the zone bar, controlled per profile and gated by Expert Settings physiology model toggles.
- **Description**:
  1. *Per-Profile `ZoneDisplayOptions.showThresholdMarkers` Persistence & Controls (`REQ-SET-137.1`)*: `ZoneDisplayOptions` SHALL expose `showThresholdMarkers: Boolean = false`, persisted per HR/Power profile (`HR_RUN`, `HR_BIKE`, `PWR_BIKE`) in `SettingsDataStore` (`user_settings.preferences_pb`, automatic `.attbackup` round-trip parity), propagated through `SettingsSnapshot`, `ZoneDisplayOptionsDraft`, and `ZoneDisplayOptionsToggleList` so **"Threshold markers on bar"** appears in both the Zones **Zone Visualization** card and Cockpit tile/tab configuration (`EditSensorFieldDialog`, `SensorGridScreen`) for HR/Power profiles (excluding `HRV_DFA_A1`, preserving `HRV_DFA_A1.showGauge`).
  2. *Pure-JVM Expert-Gated Marker Math & Collision-Free Label Layout (`REQ-SET-137.2`)*: `ZoneGaugeState` SHALL carry immutable `thresholdMarkers: List<ZoneThresholdMarker> = emptyList()`.
  3. *Pure-JVM Expert-Gated Marker Math & Collision-Free Label Layout (`REQ-SET-137.3`)*: `ZoneGaugeMath.calculateThresholdMarkers(...)` SHALL project configured (`> 0`) thresholds (`Power`: `FTP` <- `enableCogganPowerMetrics`, `CP` <- `enableCriticalPowerModel`, `LT1` <- `enableCogganPowerMetrics || enableCriticalPowerModel` [decoupled from `enableAerobicEfficiencyModel`]; `HR`: `LT1`, `LTHR`, and `HRmax` whenever configured `> 0`, decoupled from `enableAerobicEfficiencyModel`) onto `[0.0f, 1.0f]` using the exact `[X_min, X_max]` linear transform, clamping out-of-range markers cleanly without distorting segment weights.
  4. *Pure-JVM Expert-Gated Marker Math & Collision-Free Label Layout (`REQ-SET-137.4`)*: `ZoneGaugeMath.resolveMarkerLabelPlacements(...)` SHALL combine close markers (`<= 5%` bar width) and stagger medium-proximity labels across lanes to prevent overlapping text.
  5. *AMOLED-Safe `ZoneGaugeBar`, Zones Overview Bar & Live Cockpit Wiring (`REQ-SET-137.5`)*: `ZoneGaugeBar` SHALL render contrasting halo-outlined vertical threshold ticks inside its invariant track height when `state.thresholdMarkers` is non-empty (and zero ticks identically to baseline when empty).
  6. *AMOLED-Safe `ZoneGaugeBar`, Zones Overview Bar & Live Cockpit Wiring (`REQ-SET-137.6`)*: `ZoneSettingsScreen` SHALL render an always-visible labeled `ZoneThresholdOverviewBar` reflecting live zone & threshold edits in real time and wire the **Live Preview** `SensorFieldView` card to reflect `showThresholdMarkers` immediately.
  7. *AMOLED-Safe `ZoneGaugeBar`, Zones Overview Bar & Live Cockpit Wiring (`REQ-SET-137.7`)*: `TrackingViewModel` SHALL populate `ZoneGaugeState.thresholdMarkers` for the active sport when `displayOptions.showThresholdMarkers` is `true` and leave it empty when `false`.
  8. *9-Language Localization Parity & Visual/Contract Verification (`REQ-SET-137.8`)*: All new toggle, overview title, and accessibility strings SHALL achieve 9/9 locale parity in `strings_athlete_thresholds.xml` (`TranslationParityTest`), include Light & Dark/AMOLED `@Preview` composables, preserve zero `FilterChip(` in `ZoneSettingsScreen.kt`/`ZonePreviewComponents.kt`, and pass live `emulator-5554` visual inspection (`Rule 8.5`).
- **Localization Parity**: `9/9` locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) in `strings_athlete_thresholds.xml` (`Rule 9.4`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* `Zones -> Power (Bike)` with `FTP = 270 W` (`Coggan` ON) and `CP = 280 W` (`Critical Power` ON), *When* viewing the Zone & Threshold Overview Bar and toggling **"Threshold markers on bar"** ON, *Then* both `FTP` and `CP` markers render at their exact proportional positions across `Z1`–`Z7` in both the overview bar and the Live Preview `ZoneGaugeBar` without overlapping unreadably.
• *Given* `enableCriticalPowerModel` is OFF in Expert Settings even with stored `CP`, *When* viewing Power Zones or tracking with the Cockpit Zone Gauge, *Then* no `CP` marker is shown.
• *Given* `showThresholdMarkers` is OFF for `HR (Bike)`, *When* tracking a cycling workout with the HR Zone Gauge active, *Then* `ZoneGaugeBar` renders identically to baseline with zero threshold ticks.
• *Given* `FTP` equals `Z4` cutoff or sits within `5%` of `CP`, *When* `ZoneGaugeMath` calculates marker fractions and label placements, *Then* pure unit tests verify monotonic fraction placement, `[0, 1]` clamping, and collision-free label layout.

**Invariants**: Zero SQLite schema changes; `SettingsDataStore.kt <= 1,500` LoC; `ZoneGaugeBar` height invariance (`ATT-4928`); zero `FilterChip(` in `ZoneSettingsScreen.kt`/`ZonePreviewComponents.kt`; `HRV_DFA_A1.showGauge` preserved across `applyToAllFrom`; `9/9` locale parity.

### REQ-SET-138: Fitness & Physiology Interactive Mean-Maximal Power (MMP) Curve Tab (`ATT-9721`, refined `ATT-9792`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-138`
- **System Requirement(s)**: `Derived (SW-only)` — Longitudinal SQLite aggregation and Material 3 Compose Canvas visualization over persisted `POWER_PEAK_5S/1M/5M/20M` rows (`REQ-DAT-052`, `REQ-TRK-058.4`, `REQ-UI-391`, `REQ-UI-2803.3`) without hardware, HAL, SQLite schema, or cloud API changes.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `AthleteMmpBenchmarkQueries.kt`, `WorkoutRepository.kt`, `AthleteMmpCurveCard.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `WorkoutSummariesTabbedScreen.kt`
- **Rationale**: Athletes recording cycling power need a native, offline longitudinal MMP profiling card in *Fitness & Physiology* to compare recent form (`42d`, `YTD`, `12m`) against lifetime PRs, validate their Critical Power (`CP`/`W'`) hyperbola against actual peak efforts, and jump straight to record-setting workouts.
- **Description**:
  1. *Time-Windowed MMP SQLite Query & Deterministic Attribution (`REQ-SET-138.1`)*: `AthleteMmpBenchmarkQueries.queryBenchmarks(...)` (exposed via `WorkoutRepository.getAthleteMmpBenchmarks(...)` without exposing `*DatabaseManager` or adding `.ui.*` imports in `database/`) SHALL query `ExtremumValues` joined with `WorkoutSummaries` for `POWER_PEAK_5S`, `POWER_PEAK_1M`, `POWER_PEAK_5M`, and `POWER_PEAK_20M` (`extremumType = 'MAX' AND 0 < value <= 2500`), returning peak Watts, `workoutId`, workout name, and start timestamp across `LAST_42_DAYS` (`42d`), `YEAR_TO_DATE` (`YTD`), `LAST_12_MONTHS` (`12m`), and `ALL_TIME` (`All-Time`) with deterministic tie-breaking (highest Watts -> latest workout -> highest `workoutId`) and `.use {}` cursor closure.
  2. *Dedicated Conditional MMP Tab, Interactive Logarithmic Curve & Period vs. All-Time Comparison (`REQ-SET-138.2`)*: `AthleteMmpCurveCard` SHALL reuse `MmpCurveChartMath.kt` (zero duplicated log-axis math) and render inside its own dedicated conditional tab (`R.string.fitness_tab_mmp` — *Power Curve (MMP)* / *Leistungskurve (MMP)*) placed directly after *Body & Thresholds* within `AthleteProfileScreen`'s daily-workflow sequence (`[conditional PMC, HRV & Readiness, Wellness, Body & Thresholds, conditional MMP, conditional Cardio-Power]`, resolved via `resolveFitnessHubTabs(enablePmcModel, enableCardioPowerDynamics, hasMmpBenchmarks)` strictly when `hasMmpBenchmarks == true`, keeping *Body & Thresholds* uncluttered and preserving active tab identity / safe clamping across dynamic tab additions or removals), styled consistently with `PerformanceManagementChartCard` and `CardioPowerTrendsCard`, switching instantaneously between `42d`, `YTD`, `12m`, and `All-Time` via an isolated `AthleteProfileViewModel.mmpUiState` flow (triggering `0` PMC recomputations per `REQ-UI-2803.3`), plotting the selected period as a solid primary curve + gradient fill overlaid on the dashed *All-Time PR* curve (omitting the redundant dashed duplicate when `All-Time` is selected), and cleanly omitting the entire MMP tab when the athlete has zero power workouts with MMP benchmarks.
  3. *Optional Plot-Clipped CP / W' Theoretical Hyperbola Overlay (`REQ-SET-138.3`)*: When `enableCriticalPowerModel == true` and valid finite `CP > 0` (Watts) and `W' > 0` (kJ) are configured, `AthleteMmpMath.sampleCpHyperbolaCurve(...)` SHALL evaluate $P(t) = \text{CP} + (W'_{\text{kJ}} \times 1000) / t$ across the exact shared logarithmic X-axis and draw a smooth dashed overlay clipped cleanly inside plot bounds (`clipRect`) without distorting athlete Y-axis scaling, cleanly omitting the overlay and its legend item when CP/W' is disabled or unset.
  4. *4-Column Benchmark Strip, Tap-to-Workout Navigation & 9-Locale Parity (`REQ-SET-138.4`)*: `AthleteMmpCurveCard` SHALL display a 4-column benchmark attribution strip (`5s`, `1m`, `5m`, `20m`) with Watts, optional `W/kg` (when finite weight `> 0`), short date, `9/9` locale parity in `strings_athlete_thresholds.xml`, and direct tap-to-workout navigation (`NavRoutes.workouts(pushed = true, workoutId = id)` -> `WorkoutSummariesTabbedScreen(initialWorkoutId = id)` -> `TrackOnMapScreen`) returning cleanly to *Fitness & Physiology* on Back press.
- **Localization Parity**: `9/9` locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) in `strings_athlete_thresholds.xml` (`Rule 9.4`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete with historical power workouts spanning `42d`, `YTD`, `12m`, and `All-Time`, *When* opening *Fitness & Physiology*, selecting the dedicated *Power Curve (MMP)* tab, and switching between `42d`, `YTD`, `12m`, and `All-Time`, *Then* *Body & Thresholds* stays uncluttered, the MMP tab plots the selected period curve against the dashed All-Time PR curve (without duplicating dashed lines on `All-Time`) with exact Watts and `W/kg` values while rejecting `> 2500 W` spikes.
• *Given* `enableCriticalPowerModel == true` with valid `CP` and `W'` values, *When* the MMP card renders, *Then* the theoretical `P(t) = CP + (W'_kJ * 1000) / t` hyperbola renders cleanly clipped on the shared logarithmic axis (and is cleanly omitted when CP/W' is disabled or unset).
• *Given* a displayed PR benchmark with an associated `workoutId`, *When* tapping the benchmark entry, *Then* the app navigates directly to that workout's detail screen (`TrackOnMapScreen`) and System Back returns cleanly to *Fitness & Physiology*; for athletes with zero power workouts, the MMP tab is cleanly omitted.

**Invariants**: Zero SQLite schema changes (`DB_VERSION` unchanged); `WorkoutSummariesDatabaseManager.java` untouched (`<= 3,148` LoC); `WorkoutRepository.kt <= 5,117` LoC; zero `.ui.*` imports in `database/`; zero `*DatabaseManager` references in `ui/athleteprofile/`; `.use {}` cursor closure; zero hardcoded `Color(0x...)`; `9/9` locale parity.

### REQ-SET-140: Longitudinal MMP Peak-Density Heatmap & P50 Median Curve in Fitness & Physiology (`ATT-9821`) [Verified]
- **Tests**: `TST-SET-140`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `AthleteMmpBenchmarkQueries.kt`, `WorkoutRepository.kt`, `AthleteProfileViewModel.kt`, `AthleteProfileScreen.kt`, `AthleteMmpCurveCard.kt`, `MmpDensityCalculator.kt`, `MmpDensityHeatmapRenderer.kt`
- **Rationale**: The Fitness & Physiology MMP Curve (`REQ-SET-138`) plots single-ride best peaks (`5s`, `1m`, `5m`, `20m`), which makes a one-off race peak visually indistinguishable from repeatable everyday training power. Overlaying a longitudinal peak-density heatmap and P50 median curve computed across existing `ExtremumValues` rows in `WorkoutSummaries.db` lets athletes distinguish typical training output from peak outliers across `42d`, `YTD`, `12m`, and `All-Time` without DB schema changes or scanning `WorkoutSamples.db` (`ATT-9821`, refining `REQ-SET-138` and sharing `ATT-9819`/`REQ-REV-024` infrastructure).
- **Description**:
  1. *Single-Pass Longitudinal Peak-Distribution Query & Minimum-Workout Threshold (`REQ-SET-140.1`)*: `AthleteMmpBenchmarkQueries.queryPeakDistributions()` SHALL query `WorkoutSummaries.db` `ExtremumValues INNER JOIN WorkoutSummaries` in a single SQLite pass grouped strictly by `(workoutId, sensorType)` (`MAX(value)`, `extremumType = 'MAX'`, `0 < value <= 2500 W`, filtered by `MmpTimeWindow` `startEpochSec`) so duplicate rows in a single workout never inflate workout counts.
  2. *Single-Pass Longitudinal Peak-Distribution Query & Minimum-Workout Threshold (`REQ-SET-140.2`)*: `AthleteMmpBenchmarkQueries.queryDensityGrid()` SHALL delegate directly to shared `MmpDensityCalculator.computeGridFromDurationSamples(..., minSamplesPerColumn = 3)` (`MIN_WORKOUTS_FOR_DENSITY = 3`), returning `MmpDensityGrid.EMPTY` (`isAvailable = false`) whenever fewer than `3` valid distinct power workouts exist in the active window.
  3. *Single-Pass Longitudinal Peak-Distribution Query & Minimum-Workout Threshold (`REQ-SET-140.3`)*: `WorkoutRepository.getAthleteMmpDensityGrid()` SHALL expose the single-pass peak-distribution density query cleanly.
  4. *Single-Pass Longitudinal Peak-Distribution Query & Minimum-Workout Threshold (`REQ-SET-140.4`)*: `AthleteProfileViewModel` SHALL hydrate all 4 windows asynchronously on `ioDispatcher` inside isolated `mmpUiState` (zero PMC/HRV/Cardio recomputation) while syncing the shared `SettingsDataStore.mmpDensityHeatmapEnabledFlow` / `setMmpDensityHeatmapEnabled()` preference (default ON).
  5. *Longitudinal Heatmap Rendering, Toggle Pill & Non-Trapping Tap/Long-Press Scrub Readout (`REQ-SET-140.5`)*: `AthleteMmpCurveCard` SHALL reuse `MmpDensityHeatmapRenderer` (`rememberMmpDensityHeatmapBitmap`, `drawMmpDensityHeatmap`, `drawMmpMedianCurve`, `drawMmpScrubOverlay`) and centralized `TTColor.resolveMmpDensityRamp(isDarkSurface)` tokens (`0` inline hex colors) to render the horizontally interpolated 2D density cloud and dashed P50 median curve underneath the solid MMP max curve, CP/W' hyperbola, and All-Time PR dashed reference.
  6. *Longitudinal Heatmap Rendering, Toggle Pill & Non-Trapping Tap/Long-Press Scrub Readout (`REQ-SET-140.6`)*: A compact AMOLED-safe `"Density"` toggle pill SHALL appear strictly when `densityGrid.isAvailable == true` (hidden cleanly for `< 3` power workouts with classic curve fallback).
  7. *Longitudinal Heatmap Rendering, Toggle Pill & Non-Trapping Tap/Long-Press Scrub Readout (`REQ-SET-140.7`)*: Because `AthleteProfileScreen` hosts *Power Curve (MMP)* inside a swipeable `HorizontalPager`, `AthleteMmpCurveCanvas` SHALL NOT consume immediate horizontal drags before `viewConfiguration.longPressTimeoutMillis` (allowing normal horizontal swipes over the chart to slide `HorizontalPager` effortlessly to adjacent tabs and vertical drags to scroll `LazyColumn`).
  8. *Longitudinal Heatmap Rendering, Toggle Pill & Non-Trapping Tap/Long-Press Scrub Readout (`REQ-SET-140.8`)*: Instead, short taps SHALL select/toggle an inspected duration (`AthleteMmpMath.resolveNextTapDuration`).
  9. *Longitudinal Heatmap Rendering, Toggle Pill & Non-Trapping Tap/Long-Press Scrub Readout (`REQ-SET-140.9`)*: Holding stationary past `longPressTimeoutMillis` SHALL engage smooth continuous horizontal drag scrubbing (with `HapticFeedbackType.LongPress`) displaying the dismissible readout bar **above** the Canvas showing **Duration**, **Max (MMP)** (`W` + optional `W/kg`), **Median (P50)** (`W` + optional `W/kg` when density is active), and **workout sample count `n`** (`R.string.athlete_profile_mmp_scrub_samples`), while clearing automatically on time-window switch and preserving 1-tap record-workout navigation (`onBenchmarkClick`).
  10. *Localization, Theme Parity & Architecture Invariants (`REQ-SET-140.10`)*: All 9 `values*/strings_athlete_thresholds.xml` locales SHALL maintain 100% key parity (`athlete_profile_mmp_scrub_samples`), Light/Dark/AMOLED.
  11. *Localization, Theme Parity & Architecture Invariants (`REQ-SET-140.11`)*: `de` `360.dp` layouts SHALL render with zero clipped labels or overlapping curves (`Rule 8.5`), `WorkoutSummariesDatabaseManager.java`, `LiveMmpCurveChart.kt`.
  12. *Localization, Theme Parity & Architecture Invariants (`REQ-SET-140.12`)*: `TrackingViewModel.kt` SHALL remain untouched.
  13. *Localization, Theme Parity & Architecture Invariants (`REQ-SET-140.13`)*: Zero SQLite schema migrations SHALL be introduced.
- **Localization Parity**: `9/9 locales` (`athlete_profile_mmp_scrub_samples` in `values*/strings_athlete_thresholds.xml`; reuses `workout_mmp_density_toggle`, `workout_mmp_legend_median`, `workout_mmp_scrub_max`, `workout_mmp_scrub_median`, `workout_mmp_scrub_dismiss_cd`, `workout_mmp_w_per_kg_format`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Net-new `REQ-SET-140` extending `REQ-SET-138` (`AthleteMmpCurveCard`, `AthleteMmpBenchmarkQueries`, `AthleteProfileViewModel`, `AthleteProfileScreen`) and reusing `REQ-REV-024` (`ATT-9819`) shared calculator, renderer, theme tokens, and DataStore toggle.
  2. *Historical Origin & Commit Trace*: `ATT-9721` (`REQ-SET-138` MMP card), `ATT-9792` (dedicated `fitness_tab_mmp` tab), `ATT-9819` (`REQ-REV-024` `MmpDensityCalculator` + `MmpDensityHeatmapRenderer` + `TTColor.MmpDensity*` + `KEY_MMP_DENSITY_HEATMAP_ENABLED`).
  3. *Root Reason for Existing Formulation*: `WorkoutSummaries.db` already stores precomputed `POWER_PEAK_5S / 1M / 5M / 20M` `MAX` rows per workout, enabling instantaneous single-pass longitudinal distributions without touching 1-Hz `WorkoutSamples.db` or violating `WorkoutSummariesDatabaseManager.java` (`3,142/3,148` LoC) / `WorkoutRepository.kt` (`5,116/5,117` LoC) monolith ceilings.
  4. *Preservation of Core Invariants*: All 4 time windows (`42d`, `YTD`, `12m`, `All-Time`), CP/W' hyperbola, dashed All-Time PR overlay, clickable record-workout attribution tiles, dedicated `fitness_tab_mmp` tab, and `AthleteProfileViewModel` tab-flow isolation (`REQ-UI-2803.3`) remain 100% intact.
**Acceptance Criteria (Given-When-Then)**:
• *Given* 10 recent rides clustering around `240 W` at `5m` and 1 standout race peak at `340 W` in `42d`, *When* `AthleteMmpBenchmarkQueries.queryDensityGrid()` runs, *Then* `isAvailable == true`, `sampleCounts == 11`, exact P50 median is `240 W`, and peak KDE intensity concentrates around `240 W` far above the `340 W` outlier.
• *Given* fewer than `3` valid distinct power workouts in the selected window, *When* `AthleteMmpCurveCard` renders, *Then* `densityGrid.isAvailable == false`, the Density toggle pill is hidden, and the classic MMP curve renders without error.
• *Given* `>= 3` power workouts in the selected window, *When* the user toggles `"Density"` or taps/scrubs the Canvas, *Then* the preference persists via `SettingsDataStore`, the heatmap/median layers toggle cleanly, and the readout bar above the Canvas displays Duration, Max, Median, optional `W/kg`, and workout count `n`.

**Invariants**: `WorkoutRepository.kt <= 5,117` LoC; `WorkoutSummariesDatabaseManager.java` untouched; `0` DB schema migrations; `0` hardcoded hex colors outside `Color.kt`; `9/9` locale parity; `0` PMC recomputations on MMP window/density toggles.

## 3. Sport Types, Equipment Management & Auto-Naming

### REQ-SET-002: Equipment management (Bikes/Shoes) with odometer [Implemented]
- **Tests**: `TST-SET-098`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `EquipmentRepository.kt`, `EquipmentDbHelper.java`, `EquipmentTabsScreen.kt`
- **Rationale**: Tracking bikes and shoes alongside cumulative distance odometers helps athletes monitor component wear and maintenance intervals.
- **Description**: The equipment manager (`EquipmentRepository.kt`) SHALL persist athlete equipment items (bikes, shoes) with cumulative distance odometers and frame/component tracking.

### REQ-SET-003: Configurable speed thresholds for classification [Verified]
- **Tests**: `TST-UNT-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TrainingApplication.java`, `SportTypeDatabaseManager.java`, `EditSportTypeDialog.kt`
- **Rationale**: Configurable sport speed thresholds tailor automatic activity classification to each athlete's real-world pace profile.
- **Description**: The sport type configuration manager (`SportTypeDatabaseManager.java`) SHALL persist per-sport minimum and maximum average speed thresholds used to classify recorded workouts.

### REQ-SET-004: "Fancy Name" schemes using location and detours [Implemented]
- **Tests**: `TST-SET-053`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `WorkoutAutoNamingHelper.kt`, `KnownLocationsDatabaseManager.java`
- **Rationale**: Automatic location-and-detour naming assigns meaningful descriptive titles to recorded workouts without manual entry.
- **Description**: The workout auto-naming engine (`WorkoutAutoNamingHelper.kt`) SHALL generate descriptive workout titles combining known start/end locations and intermediate detour or apex places.

### REQ-SET-098: Equipment Lookup Normalization, Strava Import Integrity & Automatic Deduplication Reconciliation [Verified]
- **Tests**: `TST-SET-098`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `EquipmentDbHelper.java`, `StravaBulkExportImporter.kt`, `StravaEquipmentSynchronizeThread.java`, `WorkoutSummariesDatabaseManager.java`, `SportTypeEquipmentLinkManager.kt`
- **Rationale**: Discrepancies in casing, trailing whitespace, and Strava ZIP import gear name pollution cause duplicate equipment records in `Equipment.db` (e.g. `'Endurance'`, `'endurance '`, `'endurance'`), fracturing workout odometer tracking and corrupting gear linkages.
- **Description**:
  1. *Case-Insensitive & Whitespace-Trimmed Lookup (`REQ-SET-098.1`)*: `EquipmentDbHelper.getEquipmentId(db, equipmentName)` and `addOrUpdateStravaGear(...)` SHALL evaluate equipment matching using trimmed, case-insensitive comparison across both `Name` and `StravaName`: `TRIM(Name) = TRIM(?) COLLATE NOCASE OR TRIM(StravaName) = TRIM(?) COLLATE NOCASE`.
  2. *User-Customized Name Preservation (`REQ-SET-098.2`)*: When synchronizing gear from Strava API or updating existing equipment, the system SHALL preserve existing user-defined `NAME` casing and formatting, updating only `STRAVA_ID`, `STRAVA_NAME`, `FRAME_TYPE`, and `RETIRED`.
  3. *User-Customized Name Preservation (`REQ-SET-098.3`)*: `NAME` SHALL NOT be overwritten by remote casing or whitespace variants.
  4. *StravaId Pollution Prevention in Bulk Archive Ingestion (`REQ-SET-098.4`)*: `StravaBulkExportImporter` SHALL NOT persist plaintext gear names into `StravaId`.
  5. *StravaId Pollution Prevention in Bulk Archive Ingestion (`REQ-SET-098.5`)*: `StravaId` SHALL remain `null` (or empty) for items created from `bikes.csv`, `shoes.csv`, or activity gear names until populated by an authentic Strava API synchronization with a valid identifier (`b...` / `g...`).
  6. *Automatic Deduplication & Cascade Reconciliation Migration (`REQ-SET-098.6`)*: `EquipmentDbHelper` SHALL execute an idempotent deduplication migration across `DB_VERSION` upgrade 2 -> 3 grouping equipment rows sharing `SportType` and matching normalized names (`Name`, `StravaName`, or `StravaId`).
  7. *Automatic Deduplication & Cascade Reconciliation Migration (`REQ-SET-098.7`)*: The canonical record SHALL retain the user-preferred capitalized `Name`, authentic `StravaId` (e.g. `b...`/`g...`), non-retired status if any variant is active, and frame type.
  8. *Automatic Deduplication & Cascade Reconciliation Migration (`REQ-SET-098.8`)*: All hardware sensor pairings (`Links.EQUIPMENT_ID`) and sport type associations (`SportTypeEquipmentLink.equipment_id`) pointing to duplicate IDs SHALL be reassigned to the canonical ID, discarding duplicate link pairs.
  9. *Automatic Deduplication & Cascade Reconciliation Migration (`REQ-SET-098.9`)*: All historical workout records in `WorkoutSummaries.db` (`WorkoutSummaries.equipmentId`) referencing duplicate IDs SHALL be atomically reassigned to the canonical ID.
  10. *Automatic Deduplication & Cascade Reconciliation Migration (`REQ-SET-098.10`)*: Orphaned duplicate equipment rows SHALL be removed from `Equipment.db`.
**Acceptance Criteria (Given-When-Then)**:
• *Given* an existing local bike `'Endurance'` (`_id=13`) with no Strava ID,
• *When* Strava API synchronization processes a bike named `'endurance '` with Strava ID `'b16080279'`,
• *Then* `_id=13` is matched, `StravaId` is set to `'b16080279'`, `StravaName` is set to `'endurance '`, the local `Name` remains `'Endurance'`, and no duplicate row is created.
• *Given* a Strava ZIP export with `bikes.csv` or `shoes.csv`,
• *When* `StravaBulkExportImporter` ingests gear,
• *Then* `StravaId` remains `null`, `StravaName` is set to the trimmed gear name, and no plaintext names are written into `StravaId`.
• *Given* an existing database containing duplicate equipment records for `'Endurance'` (`_id=13`, `StravaId=null`), `'endurance '` (`_id=20`, `StravaId='b16080279'`), and `'endurance'` (`_id=22`, `StravaId='endurance'`), with workouts referencing all three IDs,
• *When* the deduplication migration executes,
• *Then* rows merge into `_id=13` with `Name='Endurance'` and `StravaId='b16080279'`, all `WorkoutSummaries.equipmentId` references to IDs 20 and 22 are updated to 13, and duplicate rows 20 and 22 are deleted.

**Invariants**: Zero historical workout data loss; total workout odometer and summary stats remain consistent; sensor links and sport type mappings preserved without orphans; all DB operations execute within atomic SQLite transactions.

### REQ-SET-107: Swimming SportType Template, Expert Activation, Pool Length & FIT Export [Verified]
- **Tests**: `TST-SET-109`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `SportTypeDatabaseManager.java`, `SportTypesRepository.kt`, `DatabaseSchemaRegistry.kt`, `TuningPreferencesDataStore.kt`, `SettingsDataStoreJavaHelper.kt`, `AdvancedTuningAccordion.kt`, `AdvancedTuningScreen.kt`, `SwimmingSection.kt`, `FitFileWriter.kt`, `res/values*/strings_swimming.xml`
- **Rationale**: Eagerly seeding Swimming into `SportType.db` clutters UI lists for pure cyclists/runners, while assigning non-zero speed thresholds collides with walking (~1.0–1.8 m/s). Additionally, Garmin TCX forces `tcxName = "Other"` for swimming, causing `FitFileWriter` (which only checked `tcxName`) to emit `Sport.GENERIC`.
- **Description**:
  1. *Prepared `TTSportType.SWIM` Template & Zero-Collision Bounds (`REQ-SET-107.1`)*: `SportTypeDatabaseManager` SHALL define `TTSportType.SWIM` (`BSportType.UNKNOWN`, `R.string.sport_type_swim`, `gcName = "swim"`, `stravaName = "Swim"`, `tcxName = "Other"`, `runkeeperName = "Swimming"`, `trainingPeaksName = "Swim"`), localized across all 9 UI languages (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) without emojis.
  2. *Prepared `TTSportType.SWIM` Template & Zero-Collision Bounds (`REQ-SET-107.2`)*: Fresh `onCreate()` SHALL continue seeding only the 5 default rows (`OTHER`, `RUN`, `BIKE`, `WALK`, `MTB`) at `DB_VERSION = 3` (referenced directly by `DatabaseSchemaRegistry`).
  3. *Prepared `TTSportType.SWIM` Template & Zero-Collision Bounds (`REQ-SET-107.3`)*: `SWIM` SHALL use `minSpeed = 0.0` and `maxSpeed = 0.0` so speed-range matching `minSpeed <= avgSpd AND maxSpeed > avgSpd` never matches `Swimming`.
  4. *Idempotent `ensureSwimSportTypeExists()` (`REQ-SET-107.4`)*: `SportTypeDatabaseManager` and `SportTypesRepository` SHALL expose `ensureSwimSportTypeExists(): Long` and `isSwimSportTypeActivated(): Boolean`.
  5. *Idempotent `ensureSwimSportTypeExists()` (`REQ-SET-107.5`)*: When `ensureSwimSportTypeExists()` runs, if an active (`is_placeholder = 0`) row with case-insensitive `stravaName = "Swim"` or `gcName = "swim"` already exists, it SHALL return that row's ID without inserting a duplicate.
  6. *Idempotent `ensureSwimSportTypeExists()` (`REQ-SET-107.6`)*: Otherwise, it SHALL insert/activate the localized `SWIM` row (`minSpeed = 0.0`, `maxSpeed = 0.0`) and return its ID.
  7. *Expert Settings Swimming Activation & Default Pool Length (`REQ-SET-107.7`)*: `TuningPreferencesDataStore` SHALL persist `defaultPoolLengthMeters` (Float, default `25.0f`, presets `25 m`, `50 m`, `25 yd` = `22.86f`, or custom `10f..100f` meters) and `defaultPoolLengthUnit` (`PoolLengthUnit.METERS` / `YARDS`), included in `ALL_KEYS` and `resetToDefaults()`.
  8. *Expert Settings Swimming Activation & Default Pool Length (`REQ-SET-107.8`)*: `AdvancedTuningScreen` (`TuningSection.SWIMMING`, `SwimmingSection.kt`) SHALL follow `docs/design_guidelines.md` (no `FilterChip`, raw `Switch`, or nested `ElevatedCard`), offering Swimming sport-type activation (`ensureSwimSportTypeExists()` on Save) and default pool length selection across all 9 languages.
  9. *FIT Export `Sport.SWIMMING` & Lap Swimming Metadata (`REQ-SET-107.9`)*: `FitFileWriter` SHALL resolve `Sport.SWIMMING` when `tcxName` contains `"swim"`, `stravaName` equals `"Swim"` (ignore case), or `gcName` equals `"swim"` (ignore case).
  10. *FIT Export `Sport.SWIMMING` & Lap Swimming Metadata (`REQ-SET-107.10`)*: For swimming sessions where pool length (`> 0f`) or indoor pool context applies, `FitFileWriter` SHALL encode `SubSport.LAP_SWIMMING` and populate `SessionMesg` `pool_length` (meters) and `pool_length_unit` (`DisplayMeasure.STATUTE` for `YARDS`, `DisplayMeasure.METRIC` for `METERS`).
- **Status**: Verified (ATT-7999)
**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh installation where Swimming has not been activated, *When* inspecting `SportType.db`, *Then* only the 5 defaults exist (`Swimming` absent).
• *Given* `ensureSwimSportTypeExists()` is invoked once (or on a DB already containing user `Swim`), *When* called again, *Then* exactly one active Swimming row exists and its ID is returned idempotently.
• *Given* `Swimming` exists with `minSpeed = 0.0, maxSpeed = 0.0`, *When* speed-based lookup runs for `1.4 m/s` (`BSportType.UNKNOWN` or `RUN`) or `0.0 m/s`, *Then* `WALK`/`OTHER` resolves and `Swimming` is never selected.
• *Given* a Swimming workout (`tcxName = "Other"`, `stravaName = "Swim"`) and default pool length `25 m` (`25 yd`), *When* exported via `FitFileWriter`, *Then* `SessionMesg` encodes `Sport.SWIMMING`, `SubSport.LAP_SWIMMING`, `pool_length = 25.0` (`22.86`), and `DisplayMeasure.METRIC` (`STATUTE`).

**Invariants**: `SportType.db` `DB_VERSION = 3` unchanged; fresh DB row count stays 5; zero walk-speed collision; zero emojis in strings; full `TuningDesignGuidelinesContractTest` compliance.

### REQ-SET-134: Reactive Sport-Type List & Picker Refresh on Swimming Activation and External Mutations (`ATT-8445`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-134`
- **System Requirement(s)**: `SYSREQ-TRK-011`, `SYSREQ-TRK-001`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `SportTypesRepository.kt`, `SportTypeDatabaseManager.java`, `SportTypeReconciliationHelper.kt`, `SportTypeViewModel.kt`, `SportTypesTabsScreen.kt`, `SportTypesComposeHelpers.kt`, `EditWorkoutViewModel.kt`, `EquipmentViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `ManualClusterScreen.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: Activating Swimming in Expert Settings (`ensureSwimSportTypeExists()`, `REQ-SET-107.2`) writes the `SWIM` row into `SportType.db`, but `SportTypeViewModel` (Activity-scoped via `viewModel(activity)` in `ATrainingTrackerApp.kt`) and downstream pickers (`EditWorkoutViewModel`, `EquipmentViewModel`, `EditWorkoutClusterIdentityDialog`, `ManualClusterScreen`, `ImportBackupTabsScreen`) cached sport types without a repository change signal or `ON_RESUME` reload, hiding Swimming until an app restart.
- **Description**:
  1. *Repository Mutation Change Signal (`REQ-SET-134.1`)*: `SportTypesRepository.Companion` SHALL expose a `sportTypesChanged` event signal and `notifySportTypesChanged()` trigger (reset cleanly in `resetForTesting()`).
  2. *Repository Mutation Change Signal (`REQ-SET-134.2`)*: `SportTypeDatabaseManager` (`ensureSwimSportTypeExists()` on insert, `updateSportType()`, `delete()`) and `SportTypeReconciliationHelper` (`reconcileOrphanSportTypes()` when `insertedCount > 0`, `claimPlaceholder()`, `pruneUnreferencedPlaceholders()` when `deletedCount > 0`) SHALL invoke `SportTypesRepository.notifySportTypesChanged()` strictly when `SportType.db` is mutated (zero spurious events on idempotent no-ops).
  3. *`SportTypeViewModel` & `SportTypesTabsScreen` Live Refresh (`REQ-SET-134.3`)*: `SportTypeViewModel` (default-parameter Kotlin overload preserving `(Application)` and `(Application, WorkoutRepository)` constructors) SHALL collect `sportTypesChangedFlow` to invoke `loadSportTypes()`.
  4. *`SportTypeViewModel` & `SportTypesTabsScreen` Live Refresh (`REQ-SET-134.4`)*: `SportTypesTabsScreen` SHALL attach a `Lifecycle.Event.ON_RESUME` observer calling `viewModel.loadSportTypes()` so newly activated Swimming (under `All` and `Other` tabs) and any external `SportType.db` mutations appear immediately without an app restart.
  5. *Downstream Sport-Type Picker Reactivity (`REQ-SET-134.5`)*: `EditWorkoutViewModel` SHALL query `sportTypesRepository.sportTypesList` dynamically and refresh `_sportTypeNames` on `sportTypesChanged`
  6. *Downstream Sport-Type Picker Reactivity (`REQ-SET-134.6`)*: `EquipmentViewModel` SHALL expose live `bikeSportTypes` / `runSportTypes` getters and reload equipment on `sportTypesChanged`
  7. *Downstream Sport-Type Picker Reactivity (`REQ-SET-134.7`)*: `EditWorkoutClusterIdentityDialog`, `ManualClusterScreen`, and `ImportBackupTabsScreen` SHALL reuse shared `rememberSportTypesList(...)` keyed on `sportTypesChanged` while preserving all `RepositoryUiCleanlinessContractTest` invariants.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-107` (`ATT-7999`) and `REQ-UI-257` (`EquipmentRepository.equipmentLinksChanged`) across `SportTypesRepository.kt`, `SportTypeDatabaseManager.java`, `SportTypeViewModel.kt`, `SportTypesTabsScreen.kt`, and downstream pickers.
  2. *Historical Origin & Commit Trace*: `ATT-7999` introduced `ensureSwimSportTypeExists()`; `ATT-8129` replaced legacy `SportTypeListFragment` with `SportTypesTabsScreen` + Activity-scoped `SportTypeViewModel`.
  3. *Root Reason for Existing Formulation*: Activity-scoping `SportTypeViewModel` avoided redundant tab reloads, while `ATT-7999` omitted a reactive repository change stream for `SportType.db`.
  4. *Preservation of Core Invariants*: Fresh `SportType.db` v3 seeds strictly 5 defaults; `ensureSwimSportTypeExists()` remains idempotent with `minSpeed = 0.0, maxSpeed = 0.0` (`REQ-SET-107.1`–`.2`); `@JvmOverloads` preserves `AndroidViewModelFactory` reflection (`Rule 3.5`); zero `*DatabaseManager.getInstance(` in `trainingtracker/ui/`.
**Acceptance Criteria (Given-When-Then)**:
• *Given* Swimming is inactive and `SportTypeViewModel` is already initialized, *When* Expert Settings invokes `ensureSwimSportTypeExists()`, *Then* `sportTypesChanged` emits once and `SportTypeViewModel.sportTypes` updates immediately with Swimming without an app restart (while a second idempotent `ensureSwimSportTypeExists()` call emits zero extra events).
• *Given* `SportTypesTabsScreen` resumes or navigates back from Expert Settings after Swimming activation, *When* `ON_RESUME` fires, *Then* `viewModel.loadSportTypes()` refreshes the displayed list so Swimming appears immediately.
• *Given* `EditWorkoutViewModel`, `EquipmentViewModel`, or `rememberSportTypesList` Compose pickers are active, *When* `SportType.db` is mutated and `sportTypesChanged` emits, *Then* all pickers reflect the updated sport-type list immediately without restart.

**Invariants**: `SportType.db` `DB_VERSION = 3` unchanged; fresh install seeds 5 defaults; `@JvmOverloads` preserved on `SportTypeViewModel`; zero `*DatabaseManager.getInstance(` in `trainingtracker/ui/`; `0` UI string edits (`N/A - 0 string changes`).

### REQ-SET-142: Built-in Gravel & Hike Default Sport Types with Non-Destructive SQLite Migration (`ATT-10052`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-142`
- **System Requirement(s)**: `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SportTypeDatabaseManager.java`, `res/values*/strings.xml`
- **Rationale**: Outdoor multi-sport athletes routinely distinguish `Gravel` (cycling) and `Hike` (trail/foot) as first-class activities, and upcoming sport-specific Offline OSM render themes rely on these built-in sport types being available out of the box. Seeding `Gravel` and `Hike` on fresh installs and via an atomic, non-destructive, duplicate-safe `SportType.db` v3 -> v4 upgrade provides realistic speed bands, Strava/GC/TCX/FIT export mappings, and 9-language localization without disturbing existing user sport IDs or customizations (`ATT-10052`).
- **Description**:
  1. *Built-in `GRAVEL` & `HIKE` Enum Templates, Null-Safe Strava Fallback & Fresh Install Seeding (`REQ-SET-142.1`)*: `SportTypeDatabaseManager` SHALL define `TTSportType.GRAVEL` (`BSportType.BIKE`, `R.string.sport_type_gravel`, `gcName = "gravel"`, `stravaName = "GravelRide"`, `tcxName = "Biking"`, `runkeeperName = "Cycling"`, `trainingPeaksName = "Bike"`) and `TTSportType.HIKE` (`BSportType.RUN`, `R.string.sport_type_hike`, `gcName = "hike"`, `stravaName = "Hike"`, `tcxName = "Walking"`, `runkeeperName = "Hiking"`, `trainingPeaksName = "Walk"`) placed *before* `OTHER` (`stravaName = null`).
  2. *Built-in `GRAVEL` & `HIKE` Enum Templates, Null-Safe Strava Fallback & Fresh Install Seeding (`REQ-SET-142.2`)*: The system SHALL guard `ttType.getStravaName() != null` in `getBSportTypeFromStravaName()` so unknown Strava names never NPE on `OTHER`.
  3. *Built-in `GRAVEL` & `HIKE` Enum Templates, Null-Safe Strava Fallback & Fresh Install Seeding (`REQ-SET-142.3`)*: `SportTypeDbHelper.DB_VERSION` SHALL increment from `3` to `4` (referenced directly by `DatabaseSchemaRegistry`).
  4. *Built-in `GRAVEL` & `HIKE` Enum Templates, Null-Safe Strava Fallback & Fresh Install Seeding (`REQ-SET-142.4`)*: `onCreate()` SHALL seed 7 built-in defaults (`OTHER=1`, `RUN=2`, `BIKE=3`, `WALK=4`, `MTB=5`, `GRAVEL=6`, `HIKE=7`; `is_placeholder = 0`), keeping `TTSportType.SWIM` unseeded on fresh installs (`REQ-SET-107.1`).
  5. *Built-in `GRAVEL` & `HIKE` Enum Templates, Null-Safe Strava Fallback & Fresh Install Seeding (`REQ-SET-142.5`)*: Speed bounds SHALL route through unified `resolveSpeedBand(min, max, fallbackMin, fallbackMax)`, falling back to `[4.75, 8.75] m/s` (Gravel, computed from `[(maxRun + maxMtb) / 2.0, (maxMtb + maxBike) / 2.0]`) or `[0.1, 2.0] m/s` (Hike, `[minWalk, maxWalk]`) whenever `!Double.isFinite(min) || !Double.isFinite(max) || min < 0.0 || min >= max`.
  6. *Atomic Non-Destructive `onUpgrade` v3 -> v4 & Unicode-Safe Deduplication (`REQ-SET-142.6`)*: Inside its single atomic transaction, `SportTypeDbHelper.onUpgrade(db, oldVersion, newVersion)` SHALL guard the v4 step on `oldVersion < 4 && newVersion >= 4` (running strictly after `oldVersion < 3` `is_placeholder` column addition and `oldVersion < 2` `WALK` update).
  7. *Atomic Non-Destructive `onUpgrade` v3 -> v4 & Unicode-Safe Deduplication (`REQ-SET-142.7`)*: For each of `GRAVEL` and `HIKE`, `hasActiveSportType(...)` SHALL query active rows via `COALESCE(is_placeholder, 0) = 0` (`try-with-resources`) and compare non-blank trimmed `UIName`/`stravaName` in Java (`equalsIgnoreCase`) against the current locale's localized name, English fallback (`"Gravel"`/`"Hike"`), and `stravaName` (`"GravelRide"`/`"Hike"`), ensuring full Unicode case folding (e.g., `"RANDONNÉE"` vs `"Randonnée"`, `"WĘDRÓWKA"` vs `"Wędrówka"`), NULL-placeholder inclusion, and zero empty-key false matches.
  8. *Atomic Non-Destructive `onUpgrade` v3 -> v4 & Unicode-Safe Deduplication (`REQ-SET-142.8`)*: Existing active sport-type matches discovered during v3 -> v4 upgrade SHALL be preserved untouched without creating duplicate rows.
  9. *Atomic Non-Destructive `onUpgrade` v3 -> v4 & Unicode-Safe Deduplication (`REQ-SET-142.9`)*: Placeholder rows (`is_placeholder = 1`) SHALL NOT suppress seeding.
  10. *Atomic Non-Destructive `onUpgrade` v3 -> v4 & Unicode-Safe Deduplication (`REQ-SET-142.10`)*: Absent defaults SHALL be inserted via SQLite `AUTOINCREMENT` (omitting `_id`) using the same field-builder helper as `onCreate()` (`Rule 64`) and null-safe `TrainingApplication` fallbacks (`Rule 75`), preserving all existing user IDs (including `_id = 6, 7`).
  11. *Threshold, Protection & Downstream Parity (`REQ-SET-142.11`)*: `SYSTEM_SPORT_ID_THRESHOLD` SHALL remain `5L` so `SportTypeReconciliationHelper.reconcileOrphanSportTypes()` continues reconciling orphaned legacy custom sports at `_id = 6, 7`
  12. *Threshold, Protection & Downstream Parity (`REQ-SET-142.12`)*: `canDelete(id)` SHALL remain `id < 0 || id > 3` so `GRAVEL` and `HIKE` are editable/deletable identically to `WALK` and `MTB`
  13. *Threshold, Protection & Downstream Parity (`REQ-SET-142.13`)*: `onDowngrade()` SHALL strictly throw `SQLiteException` (`REQ-MIG-044.5`).
  14. *Threshold, Protection & Downstream Parity (`REQ-SET-142.14`)*: `onCreate()` and upgraded `onUpgrade()` SHALL yield 100% identical table schemas (`SqliteSchemaParityContractTest`).
  15. *Threshold, Protection & Downstream Parity (`REQ-SET-142.15`)*: `SportSpeedPriors.fromBands()` defaults and `FitFileWriter` (`Sport.CYCLING` / `Sport.WALKING`) SHALL remain consistent.
  16. *9-Language Localization Parity & Hygiene (`REQ-SET-142.16`)*: `sport_type_gravel` and `sport_type_hike` SHALL be defined across all 9 locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with zero missing keys, zero emojis, and distinct names from `sport_type_walk`
  17. *9-Language Localization Parity & Hygiene (`REQ-SET-142.17`)*: `SportTypeDatabaseManager.java` SHALL remain with `try-with-resources` cursor closure.
- **Localization Parity**: `9/9 locales` (`sport_type_gravel`, `sport_type_hike` in `values*/strings.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Evolves `REQ-MIG-044.1` (`ATT-3993`), `REQ-SET-107.1` (`ATT-7999`), and `REQ-SET-134` (`ATT-8445`) across `SportTypeDatabaseManager.java` and `res/values*/strings.xml`.
  2. *Historical Origin & Commit Trace*: `0513b0aa` (`ATT-3993` non-destructive v3 `SportType.db` + `SYSTEM_SPORT_ID_THRESHOLD = 5L`), `1b0be3ee` (`ATT-7999` unseeded `SWIM` template), `88783988` (`ATT-8445` reactive `sportTypesChanged`), `4f9d06c4` (`ATT-9694` `SportSpeedPriors`).
  3. *Root Reason for Existing Formulation*: `ATT-3993` eliminated `DROP TABLE` and kept `SYSTEM_SPORT_ID_THRESHOLD = 5L` to protect custom IDs `>= 6`; `ATT-7999` kept Swimming unseeded (`0.0/0.0`) to avoid walk-speed collisions and UI clutter for non-swimmers.
  4. *Preservation of Core Invariants*: Non-destructive transactional `onUpgrade`, strict `onDowngrade` `SQLiteException`, `SYSTEM_SPORT_ID_THRESHOLD = 5L`, `canDelete(1..3) == false`, unseeded on-demand `SWIM` (`0.0/0.0`), `SportSpeedPriors` bounds, and `DatabaseSchemaRegistry` direct `DB_VERSION` parity remain 100% preserved.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh app installation with no existing `SportType.db`, *When* `SportTypeDatabaseManager` initializes, *Then* 7 built-in sport types exist (including `Gravel` under `BSportType.BIKE` and `Hike` under `BSportType.RUN` with valid speed bands and Strava/GC/TCX mappings), `Swimming` remains absent, and `DatabaseSchemaRegistry` reports max version `4`.
• *Given* an existing v1/v2/v3 database containing custom sports at `_id = 6` (e.g. `"gravel"` with `stravaName = "Ride"`, or `"Rollerblading"`) and `_id = 7` (`"Kayaking"`), *When* upgraded to v4, *Then* existing custom rows and IDs are preserved untouched, existing `"gravel"` (or localized/Strava match) is never duplicated, and absent `Gravel`/`Hike` rows are inserted via `AUTOINCREMENT` at `_id >= 8`.
• *Given* any of the 9 supported app locales, *When* viewing Sport Types or exporting via Strava/GC/TCX/FIT, *Then* `Gravel` and `Hike` display localized names with 100% `TranslationParityTest` pass and valid `Sport.CYCLING` / `Sport.WALKING` mappings.

**Invariants**: Zero `DROP TABLE` or mutation/re-keying of existing rows; `SYSTEM_SPORT_ID_THRESHOLD = 5L` and `canDelete(1..3) == false` preserved; `SWIM` stays unseeded on fresh install; `onCreate`/`onUpgrade` 11-column schema parity; `DatabaseSchemaRegistry` tracks `DB_VERSION = 4`; 9/9 locale parity with zero emojis; `SportTypeDatabaseManager.java <= 1,150` LoC.

### REQ-SET-143: Configurable Golden Cheetah SubSport Tags Across All Relevant Sport Types (`ATT-10080`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-144`
- **System Requirement(s)**: `SYSREQ-DEX-001`, `SYSREQ-DEX-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SportTypeDatabaseManager.java`, `SportTypeReconciliationHelper.kt`, `SportTypesRepository.kt`, `ExportSportMapper.kt`, `GCFileWriter.java`, `SportTypeViewModel.kt`, `EditSportTypeDialog.kt`, `SportTypesTabsScreen.kt`, `res/values*/strings_export.xml`
- **Rationale**: `ATT-10079` established canonical Golden Cheetah `(Sport, SubSport)` export in `ExportSportMapper` without database persistence or UI controls. Athletes require per-sport configurable `gcSubSport` overrides across built-in and custom sport types (including `Bike`, `MTB`, `Gravel`, `Run`, `Walk`, `Hike`, `Swim`, custom sports, and `Other`) with non-destructive `SportType.db` migration, repository encapsulation, 9-language Compose configuration UI, and deterministic export precedence (`ATT-10080`).
- **Description**:
  1. *`SportType.db` v5 -> v6 `gcSubSport` Persistence, Default Seeding & Repository API (`REQ-SET-143.1`)*: `SportTypeDbHelper.DB_VERSION` SHALL increment `5 -> 6` (tracked directly by `DatabaseSchemaRegistry`, `Rule 62`), symmetrically adding `SportType.GOLDEN_CHEETAH_SUB_SPORT` (`"gcSubSport" text DEFAULT ''`, 13 columns total) in `onCreate()` and atomic idempotent `onUpgrade(oldVersion < 6 && newVersion >= 6)` (`SqliteSchemaUtils.addColumnIfNotExists`, `Rule 64`).
  2. *`SportType.db` v5 -> v6 `gcSubSport` Persistence, Default Seeding & Repository API (`REQ-SET-143.2`)*: `buildDefaultSportContentValues()` SHALL remain v4-safe (never writing `gcSubSport` before `v6` `ALTER TABLE` executes).
  3. *`SportType.db` v5 -> v6 `gcSubSport` Persistence, Default Seeding & Repository API (`REQ-SET-143.3`)*: Fresh `onCreate()` (`insertSeedRow()`) SHALL seed built-in defaults (`MTB -> "Mountain"`, `GRAVEL -> "Gravel Cycling"`, `HIKE -> "Hiking"`, others `""`, keeping `SWIM` unseeded on fresh install).
  4. *`SportType.db` v5 -> v6 `gcSubSport` Persistence, Default Seeding & Repository API (`REQ-SET-143.4`)*: `ensureSwimSportTypeExists()` SHALL write `""`.
  5. *`SportType.db` v5 -> v6 `gcSubSport` Persistence, Default Seeding & Repository API (`REQ-SET-143.5`)*: `onUpgrade(oldVersion < 6 && newVersion >= 6)` SHALL query all active blank rows across all `BSportType`s (`COALESCE(is_placeholder, 0) = 0 AND (gcSubSport IS NULL OR TRIM(gcSubSport) = '')`, no `BIKE`-only filter) and idempotently backfill `MTB -> "Mountain"` (guarded on `BASE_SPORT_TYPE == BIKE`, incl. `_id == 5L`), `GRAVEL -> "Gravel Cycling"` (`BIKE`), and `HIKE -> "Hiking"` (`RUN`) with `UPDATE ... WHERE _id=? AND (gcSubSport IS NULL OR TRIM(gcSubSport) = '')`, never overwriting non-blank user values or touching placeholder/custom rows, while `onDowngrade` strictly throws `SQLiteException`.
  6. *`SportType.db` v5 -> v6 `gcSubSport` Persistence, Default Seeding & Repository API (`REQ-SET-143.6`)*: `getGcSubSport(id)` SHALL return a trimmed `@NonNull String` (`""` for missing, null, or blank values — never falling back to row `1` `OTHER`).
  7. *`SportType.db` v5 -> v6 `gcSubSport` Persistence, Default Seeding & Repository API (`REQ-SET-143.7`)*: `updateGcSubSport(id, gcSubSport)` and `updateSportTypeWithGcSubSport(...)` SHALL persist trimmed `gcSubSport` (null/blank -> `""`), preserve existing `osmRenderTheme` untouched (`REQ-MAP-082.1`), and emit `SportTypesRepository.notifySportTypesChanged()` on real mutation, while legacy 8-arg and 9-arg `osmRenderTheme` `updateSportType` overloads preserve existing `gcSubSport` (`Rule 20`).
  8. *`SportType.db` v5 -> v6 `gcSubSport` Persistence, Default Seeding & Repository API (`REQ-SET-143.8`)*: `SportTypesRepository` SHALL expose `getGcSubSport(sportId)` (null-safe `?: ""`) and `updateGcSubSport(sportId, gcSubSport)`.
  9. *`ExportSportMapper` & `GCFileWriter` Override Precedence & Backward Compatibility (`REQ-SET-143.9`)*: Extending `REQ-DAT-027` without breaking FIT (`FitFileWriter` / `resolveFitSport`) or the existing 7-arg `@JvmStatic` `resolveGoldenCheetahTags` overload, `ExportSportMapper.resolveGoldenCheetahTags(...)` SHALL read `gcSubSport` via `SportTypesRepository` and resolve Golden Cheetah `"SubSport"` with deterministic 3-tier precedence: (1) workout-level `indoorTrainerSession == true` wins on indoor-capable disciplines (`BIKE* -> "Indoor Cycling"`, `RUN -> "Treadmill"`, `WALK -> "Indoor Walking"`, `SWIM -> "Lap Swimming"`), while `HIKE` and `OTHER` honor non-blank `configuredGcSubSport`; (2) when `indoorTrainerSession == false`, explicit non-blank trimmed `configuredGcSubSport` overrides static discipline, pool-length, and sport-name indoor inference across all sport types (including custom and `OTHER`); (3) when `configuredGcSubSport` is null/blank, fallback produces identical `ATT-10079` canonical `SubSport` inference (or omits `"SubSport"` when `null`).
  10. *`ExportSportMapper` & `GCFileWriter` Override Precedence & Backward Compatibility (`REQ-SET-143.10`)*: `GCFileWriter` SHALL emit `"SubSport"` in `RIDE.TAGS` iff non-empty.
  11. *Sport Type Configuration UI (`EditSportTypeDialog`, `SportTypeViewModel`, `SportTypesTabsScreen`) (`REQ-SET-143.11`)*: `SportTypeItem` SHALL add `val gcSubSport: String = ""` loaded symmetrically in `SportTypeViewModel.loadSportTypes()` and persisted via `updateSportTypeWithGcSubSport(...)` in `saveSportType()`.
  12. *Sport Type Configuration UI (`EditSportTypeDialog`, `SportTypeViewModel`, `SportTypesTabsScreen`) (`REQ-SET-143.12`)*: Inside `EditSportTypeDialog`'s `TuningAccordionSection` (*Advanced Options*, below `"GoldenCheetah Name"`), an editable Material 3 `ExposedDropdownMenuBox` (`ExposedDropdownMenuAnchorType.PrimaryEditable`, zero `FilterChip`, `docs/design_guidelines.md` §1.3) SHALL be shown for all sport types (including locked base sports `1..3` and custom/`OTHER`), offering *"Automatic (Default)"* (clearing to `""`), sport-relevant canonical presets from `ExportSportMapper.recommendedGcSubSportsFor(...)`, free-text custom entry (trimmed on save), always-visible dropdown chevron alongside a compact conditional clear action sized safely for the `~240.dp` inner accordion width at `360.dp`/`1.3x`, live automatic-fallback `supportingText` passing `isIndoorSportType` (`SportTypesRepository.isIndoorName(...)`), and reset to `""` on `onBaseTypeChanged(...)`.
  13. *Sport Type Configuration UI (`EditSportTypeDialog`, `SportTypeViewModel`, `SportTypesTabsScreen`) (`REQ-SET-143.13`)*: `SportTypesTabsScreen` (`SportTypeCard`) SHALL display configured `gcSubSport` in the File Formats row (`GC: <gcName> / <gcSubSport>` or `GC: <gcSubSport>` when `gcName` is blank) while preserving `REQ-UI-475.1` empty-GC suppression when both are blank.
  14. *9-Language Localization Parity, Stress-Locale Ergonomics & Architecture Contracts (`REQ-SET-143.14`)*: All 5 translatable strings SHALL be localized across 9/9 `values*/strings_export.xml` files with zero emojis and indexed positional specifiers (`%1$s`, `%2$s`).
  15. *9-Language Localization Parity, Stress-Locale Ergonomics & Architecture Contracts (`REQ-SET-143.15`)*: `EditSportTypeDialog` and `SportTypesTabsScreen` SHALL render cleanly with zero mid-word wrapping or clipping in `en`, `de`, `pl` at `360.dp`/`1.3x` (`Rule 8.5`) and Light/Dark/AMOLED themes.
  16. *9-Language Localization Parity, Stress-Locale Ergonomics & Architecture Contracts (`REQ-SET-143.16`)*: `SportTypeDatabaseManager.java` SHALL remain (target) with `try-with-resources` cursor safety and zero new UI-to-DB layering violations.
- **Localization Parity**: `9/9 locales` (`gc_subsport_label`, `gc_subsport_auto_default`, `gc_subsport_auto_hint_format`, `gc_subsport_optional_hint`, `gc_subsport_clear` in `values*/strings_export.xml`, plus `translatable="false"` `mapping_format_gc_with_subsport` in `values/strings_export.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Complements `REQ-DAT-027` (`ATT-2169`, `ATT-10079`), `REQ-SET-142` (`ATT-10052`), `REQ-MAP-082.1` (`ATT-10053`), `REQ-UI-365.4` (`ATT-5821`), and `REQ-UI-475.1` (`ATT-5872`).
  2. *Historical Origin & Commit Trace*: `ATT-10079` deferred per-sport `gcSubSport` DB/UI configurability to `ATT-10080`; `ATT-10053` bumped `SportType.db` to v5 (`osmRenderTheme`); `ATT-5821` placed export mappings inside *Advanced Options*; `ATT-5872` hid blank GC labels on `OTHER`.
  3. *Root Reason for Existing Formulation*: `ATT-10079` kept zero DB/UI changes for rapid canonical export delivery; `ATT-10053` guarded `osmRenderTheme` against legacy 8-arg `updateSportType` overwrites.
  4. *Preservation of Core Invariants*: All `ATT-10079` blank-fallback GC tags, `indoorTrainerSession` precedence, FIT export mappings, `osmRenderTheme` preservation, `SYSTEM_SPORT_ID_THRESHOLD = 5L`, `canDelete(1..3) == false`, `onDowngrade` `SQLiteException`, and empty-GC suppression when both `gcName` and `gcSubSport` are blank remain 100% preserved.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh `SportType.db` v6 install or an upgraded `v1..v5 -> v6` database containing custom sports and `osmRenderTheme` overrides, *When* `SportTypeDbHelper` initializes or upgrades, *Then* `PRAGMA table_info(SportTypes)` matches identically (`13` columns incl. `gcSubSport text DEFAULT ''`), `MTB`/`Gravel`/`Hike` have seeded defaults (`"Mountain"`/`"Gravel Cycling"`/`"Hiking"`), existing non-blank `gcSubSport`/`osmRenderTheme`/custom/placeholder rows remain untouched, and `DatabaseSchemaRegistry` tracks version `6`.
• *Given* a sport type with configured non-blank `gcSubSport` (e.g., `Bike` -> `"Road"`, `Swim` -> `"Open Water"`, `OTHER` -> `"Indoor Rowing"`, or `"Zwift"` -> `"Virtual Activity"`), *When* exported via `GCFileWriter`, *Then* `RIDE.TAGS."SubSport"` emits the configured value for outdoor sessions, while `indoorTrainerSession == true` takes precedence on indoor-capable disciplines (`"Indoor Cycling"`, `"Treadmill"`, `"Indoor Walking"`, `"Lap Swimming"`), and blank `gcSubSport` falls back to `ATT-10079` canonical defaults.
• *Given* a user editing any sport type (built-in or custom) in `EditSportTypeDialog` across `en`/`de`/`pl` at `360.dp`/`1.3x`, *When* selecting a preset, typing a custom SubSport, or selecting *"Automatic (Default)"* and saving, *Then* the value persists to `SportType.db`, preserves `osmRenderTheme`, updates `SportTypeCard` immediately, and renders without mid-word wrapping or clipping.

**Invariants**: Zero `DROP TABLE` or user-data clobbering; `onCreate` == `onUpgrade` 13-column schema parity; `osmRenderTheme` preserved across `EditSportTypeDialog` saves; `indoorTrainerSession` precedence preserved; FIT export unchanged; `SportTypeDatabaseManager.java <= 1,500` LoC; 9/9 locale parity with zero emojis; zero `FilterChip` for exclusive choices.

## 4. Workout Clusters, Route Matching & Spatial Fingerprints

### REQ-SET-006: Agnostic Workout Clustering [Verified]
- **Tests**: `TST-SET-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`
- **Rationale**: The system SHALL automatically group similar tracks into "Workout Clusters" based on spatial fingerprints (Start, End, Apex, Distance) regardless of the initial sport type.
- **Description**: The system SHALL automatically group similar tracks into "Workout Clusters" based on spatial fingerprints (Start, End, Apex, Distance) regardless of the initial sport type.

### REQ-SET-007: Majority-Based Sport Inference [Verified]
- **Tests**: `TST-SET-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`, `WorkoutSummariesDatabaseManager.java`
- **Rationale**: The system SHALL determine the most likely Name and Sport for a Workout Cluster based on the majority of associated workouts. Manual confirms/overrides SHALL take precedence in the learning knowledge base.
- **Description**:
  1. *Majority-Based Cluster Name & Sport Inference (`REQ-SET-007.1`)*: The system SHALL determine the most likely Name and Sport for a Workout Cluster based on the majority of associated workouts.
  2. *Manual Override Precedence in Cluster Knowledge Base (`REQ-SET-007.2`)*: Manual confirms/overrides SHALL take precedence in the learning knowledge base.

### REQ-SET-008: Learning Feedback Loop [Verified]
- **Tests**: `TST-SET-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutRepository.kt`
- **Rationale**: The system SHALL refine the cluster centroids and update probable sport associations whenever a user overrides or confirms a suggestion. The cluster's name SHALL ONLY be updated if it currently has a generic/default name (e.g., 'Cluster at...').
- **Description**:
  1. *Centroid & Probable Sport Refinement on Confirmation (`REQ-SET-008.1`)*: The system SHALL refine the cluster centroids and update probable sport associations whenever a user overrides or confirms a suggestion.
  2. *Default-Only Cluster Auto-Renaming Guard (`REQ-SET-008.2`)*: The cluster's name SHALL ONLY be updated if it currently has a generic/default name (e.g., 'Cluster at...').

### REQ-SET-009: Favorite Tracks Heatmap [Verified]
- **Tests**: `TST-SET-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `MapContentScope.kt`
- **Rationale**: The system SHALL provide a visualization for Workout Clusters that overlays all associated workout tracks as a heatmap, along with the spatial fingerprint markers.
- **Description**: The system SHALL provide a visualization for Workout Clusters that overlays all associated workout tracks as a heatmap, along with the spatial fingerprint markers.

### REQ-SET-010: Tuning Parameters UI [Verified]
- **Tests**: `TST-SET-003`, `TST-SET-034`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ClusterTuningContent.kt`, `ClusterTuningSection.kt`, `WorkoutClustersViewModel.kt`
- **Rationale**: The system SHALL provide a UI to edit the tuning parameters for the Workout Cluster Engine, featuring a primary "Strict-to-Relaxed" master slider, optional detailed controls for individual tolerances (Endpoint, Apex, Distance), and a toggle to optionally include Sport Type in similarity calculations.
- **Description**: The system SHALL provide a UI to edit the tuning parameters for the Workout Cluster Engine, featuring a primary "Strict-to-Relaxed" master slider, optional detailed controls for individual tolerances (Endpoint, Apex, Distance), and a toggle to optionally include Sport Type in similarity calculations.

### REQ-SET-011: Clustering Recalculation [Verified]
- **Tests**: `TST-SET-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`
- **Rationale**: Upon modification of tuning parameters, the system SHALL allow the user to trigger a full recalculation of Workout Clusters across the entire workout history.
- **Description**: Upon modification of tuning parameters, the system SHALL allow the user to trigger a full recalculation of Workout Clusters across the entire workout history.

### REQ-SET-012: Workout Cluster List Visualization [Verified]
- **Tests**: `TST-SET-004`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClustersTabsScreen.kt`, `WorkoutClusterHeatmapScreen.kt`
- **Rationale**: The system SHALL display a Workout Cluster list using a layout harmonized with the Workout and Route lists. Each item SHALL feature a full-width header (BSportType icon and Name) positioned at the top.
- **Description**:
  1. *Harmonized Cluster List Layout (`REQ-SET-012.1`)*: The system SHALL display a Workout Cluster list using a layout harmonized with the Workout and Route lists.
  2. *Full-Width Cluster Card Header (`REQ-SET-012.2`)*: Each item SHALL feature a full-width header (BSportType icon and Name) positioned at the top.
  3. *Secondary Metrics & Spatial Map Preview Alignment (`REQ-SET-012.3`)*: Secondary metadata and metrics SHALL be displayed below the header, alongside a right-aligned map preview of the spatial signature.
  4. *Consistent Heatmap Header Layout (`REQ-SET-012.4`)*: The Cluster Detail Heatmap SHALL also utilize a similar header layout to maximize visual consistency across the analytical suite.

### REQ-SET-013: Name-Aware Clustering [Verified]
- **Tests**: `TST-SET-005`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`
- **Rationale**: The system SHALL prioritize existing identical workout names when matching routes to clusters to improve grouping accuracy for user-named paths.
- **Description**: The system SHALL prioritize existing identical workout names when matching routes to clusters to improve grouping accuracy for user-named paths.

### REQ-SET-015: Unique Cluster Naming [Verified]
- **Tests**: `TST-SET-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`, `WorkoutClusterDatabaseManager.kt`
- **Rationale**: The system SHALL ensure that every workout cluster has a unique name by appending a variant counter (e.g., var 2) if a name collision occurs for spatially distinct routes.
- **Description**: The system SHALL ensure that every workout cluster has a unique name by appending a variant counter (e.g., var 2) if a name collision occurs for spatially distinct routes.

### REQ-SET-016: Edit Cluster Identity [Verified]
- **Tests**: `TST-SET-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterRepository.kt`
- **Rationale**: The system SHALL allow the user to manually rename a workout cluster and change its primary sport type via a dedicated edit dialog in the cluster's detail view.
- **Description**: The system SHALL allow the user to manually rename a workout cluster and change its primary sport type via a dedicated edit dialog in the cluster's detail view.

### REQ-SET-017: Manual Workout Cluster Reassignment [Verified]
- **Tests**: `TST-SET-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterEngine.kt`
- **Rationale**: The system SHALL allow the user to manually reassign a workout to a different workout cluster via the heatmap view. Tapping a workout track SHALL show a list of candidate clusters sorted by similarity score.
- **Description**:
  1. *Manual Workout Cluster Reassignment via Heatmap (`REQ-SET-017.1`)*: The system SHALL allow the user to manually reassign a workout to a different workout cluster via the heatmap view.
  2. *Similarity-Sorted Reassignment Candidate List (`REQ-SET-017.2`)*: Tapping a workout track SHALL show a list of candidate clusters sorted by similarity score.

### REQ-SET-018: Cluster Suggestions in Edit Workout [Verified]
- **Tests**: `TST-SET-010`, `TST-SET-046`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`
- **Rationale**: The system SHALL provide a list of spatially similar cluster candidates when editing a workout's name. Selecting a candidate SHALL automatically update the workout's Name, Sport, and Cluster association.
- **Description**:
  1. *Spatially Similar Cluster Suggestions in Name Editor (`REQ-SET-018.1`)*: The system SHALL provide a list of spatially similar cluster candidates when editing a workout's name.
  2. *Atomic Name, Sport & Cluster Update on Selection (`REQ-SET-018.2`)*: Selecting a candidate SHALL automatically update the workout's Name, Sport, and Cluster association.

### REQ-SET-019: Manual Cluster Creation [Implemented]
- **Tests**: `TST-SET-011`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ManualClusterScreen.kt`, `WorkoutClusterEngine.kt`
- **Rationale**: The system SHALL allow the user to manually create a new workout cluster by specifying its spatial fingerprint (Start, End, Apex) and distance metrics via a dedicated UI.
- **Description**: The system SHALL allow the user to manually create a new workout cluster by specifying its spatial fingerprint (Start, End, Apex) and distance metrics via a dedicated UI.

### REQ-SET-020: Workout Peek in Heatmap [Verified]
- **Tests**: `TST-SET-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`
- **Rationale**: The system SHALL display a detailed peek (Bottom Sheet) when a workout track is tapped in the cluster heatmap, similar to the Periods view. This peek SHALL include an option to reassign the workout to a different cluster.
- **Description**:
  1. *Interactive Track Peek Bottom Sheet (`REQ-SET-020.1`)*: The system SHALL display a detailed peek (Bottom Sheet) when a workout track is tapped in the cluster heatmap, similar to the Periods view.
  2. *Direct Reassignment Option in Peek Sheet (`REQ-SET-020.2`)*: This peek SHALL include an option to reassign the workout to a different cluster.

### REQ-SET-021: Manual Fingerprint Editing [Implemented]
- **Tests**: `TST-SET-013`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterRepository.kt`
- **Rationale**: The system SHALL allow the user to manually adjust the signature points (Start, End, Apex) of an existing workout cluster via the heatmap detail view.
- **Description**: The system SHALL allow the user to manually adjust the signature points (Start, End, Apex) of an existing workout cluster via the heatmap detail view.

### REQ-SET-022: Workout Markers in Cluster Detail [Verified]
- **Tests**: `TST-SET-014`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `WorkoutRepository.kt`
- **Rationale**: When viewing a workout cluster heatmap, the system SHALL display the spatial signature markers (Start, Stop, Apex) for EVERY member workout of the cluster to visualize spatial distribution. Additionally, it SHALL display all individual markers (Start, Stop, Extrema) for a specific workout when peeked.
- **Description**:
  1. *Cluster-Wide Spatial Distribution Markers (`REQ-SET-022.1`)*: When viewing a workout cluster heatmap, the system SHALL display the spatial signature markers (Start, Stop, Apex) for EVERY member workout of the cluster to visualize spatial distribution.
  2. *Individual Peeked Workout Extrema Markers (`REQ-SET-022.2`)*: Additionally, it SHALL display all individual markers (Start, Stop, Extrema) for a specific workout when peeked.
  3. *Interactive Marker Peek Dispatch (`REQ-SET-022.3`)*: Clicking on any marker SHALL trigger the workout peek functionality.

### REQ-SET-023: Global Workout Unit Support [Verified]
- **Tests**: `TST-SET-015`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ManualClusterScreen.kt`, `ClusterTuningContent.kt`, `ClusterTuningSection.kt`
- **Rationale**: The system SHALL support both Metric and Imperial units in the WorkoutCluster management UI. Distance entry and tuning visualization SHALL use high-level units (km/mile) with appropriate precision to ensure professional-grade spatial definition.
- **Description**:
  1. *Metric & Imperial Workout Cluster UI Support (`REQ-SET-023.1`)*: The system SHALL support both Metric and Imperial units in the WorkoutCluster management UI.
  2. *High-Level Spatial Distance Entry Precision (`REQ-SET-023.2`)*: Distance entry and tuning visualization SHALL use high-level units (km/mile) with appropriate precision to ensure professional-grade spatial definition.

### REQ-SET-024: Cluster Equipment Determination [Verified]
- **Tests**: `TST-SET-016`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClustersTabsScreen.kt`, `WorkoutClusterComponents.kt`, `WorkoutClusterHeatmapScreen.kt`
- **Rationale**: The system SHALL dynamically determine and display the equipment associated with a Workout Cluster's majority sport. This SHALL use the technical mapping notation (→) consistent with the sensor management UI.
- **Description**:
  1. *Sport-Driven Cluster Equipment Resolution (`REQ-SET-024.1`)*: The system SHALL dynamically determine and display the equipment associated with a Workout Cluster's majority sport.
  2. *Consistent Equipment Mapping Arrow Notation (`REQ-SET-024.2`)*: This SHALL use the technical mapping notation (→) consistent with the sensor management UI.

### REQ-SET-031: Route-to-Cluster Synchronization [Verified]
- **Tests**: `TST-SET-022`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`, `RoutesRepository.kt`
- **Rationale**: Every explicit Route in the system (imported or created) SHALL have a corresponding Workout Cluster. Renaming a route SHALL automatically update the corresponding Workout Cluster name to ensure naming consistency across the spatial knowledge base.
- **Description**:
  1. *Mandatory Route-to-Cluster Correspondence (`REQ-SET-031.1`)*: Every explicit Route in the system (imported or created) SHALL have a corresponding Workout Cluster.
  2. *Synchronized Route & Cluster Renaming (`REQ-SET-031.2`)*: Renaming a route SHALL automatically update the corresponding Workout Cluster name to ensure naming consistency across the spatial knowledge base.

### REQ-SET-033: Workout Cluster Deletion [Verified]
- **Tests**: `TST-SET-024`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterRepository.kt`
- **Rationale**: The system SHALL allow the user to delete a Workout Cluster via a long-click context menu on its detail header. Deleting a cluster SHALL nullify all associations with workouts and routes to maintain data integrity, while preserving the actual workout recordings.
- **Description**:
  1. *Detail-Header Context-Menu Cluster Deletion (`REQ-SET-033.1`)*: The system SHALL allow the user to delete a Workout Cluster via a long-click context menu on its detail header.
  2. *Non-Destructive Workout & Route Unlinking on Deletion (`REQ-SET-033.2`)*: Deleting a cluster SHALL nullify all associations with workouts and routes to maintain data integrity, while preserving the actual workout recordings.

### REQ-SET-032: Reference Route Visualization [Verified]
- **Tests**: `TST-SET-023`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `WorkoutClustersViewModel.kt`
- **Rationale**: When a Workout Cluster is linked to an explicit Route, the system SHALL display that route's path as a prominent reference layer on the detailed heatmap view to provide an authoritative spatial baseline.
- **Description**: When a Workout Cluster is linked to an explicit Route, the system SHALL display that route's path as a prominent reference layer on the detailed heatmap view to provide an authoritative spatial baseline.

### REQ-SET-061: Idempotent Route Cluster Creation [Verified]
- **Tests**: `TST-SET-047`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`, `WorkoutClusterDatabaseManager.kt`
- **Rationale**: When learning a cluster from a workout with a specified route name, the system SHALL first search for an existing cluster with the exact normalized name before creating a new cluster. If a cluster with the same name exists, the system SHALL refine the existing cluster rather than creating a duplicate cluster appended with "var 2". **Invariants**: Spatial anchors (start/end/apex/bounds) SHALL be updated when matching by name.
- **Description**:
  1. *Exact Normalized Name Cluster Lookup (`REQ-SET-061.1`)*: When learning a cluster from a workout with a specified route name, the system SHALL first search for an existing cluster with the exact normalized name before creating a new cluster.
  2. *Existing Cluster Refinement Without Variant Duplication (`REQ-SET-061.2`)*: If a cluster with the same name exists, the system SHALL refine the existing cluster rather than creating a duplicate cluster appended with "var 2".
  3. *Spatial Anchor Updates on Name Match (`REQ-SET-061.3`)*: Spatial anchors (start/end/apex/bounds) SHALL be updated when matching by name.

### REQ-SET-062: Automatic Zero-Workout Cluster Purging [Verified]
- **Tests**: `TST-SET-048`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterRepository.kt`, `WorkoutClusterDatabaseManager.kt`
- **Rationale**: The system SHALL automatically delete orphan route clusters that have zero actual workouts assigned in the database during repository refresh and post-import self-healing. **Invariants**: Clusters linked to an explicit Route (imported or created) SHALL NOT be deleted even when they contain zero workouts. Clusters with 1 or more assigned workouts SHALL NOT be deleted.
- **Description**:
  1. *Orphan Route-Cluster Automatic Cleanup (`REQ-SET-062.1`)*: The system SHALL automatically delete orphan route clusters that have zero actual workouts assigned in the database during repository refresh and post-import self-healing.
  2. *Explicit Route Cluster Preservation (`REQ-SET-062.2`)*: Clusters linked to an explicit Route (imported or created) SHALL NOT be deleted even when they contain zero workouts.
  3. *Populated Cluster Retention Invariant (`REQ-SET-062.3`)*: Clusters with 1 or more assigned workouts SHALL NOT be deleted.

### REQ-SET-025: Workout Cluster Collapsing Header [Verified]
- **Tests**: `TST-SET-017`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClustersTabsScreen.kt`
- **Rationale**: The Workout Cluster list SHALL feature a collapsing top app bar that integrates with the list's scroll behavior, providing a modern and consistent navigation experience similar to the Workouts and Routes screens.
- **Description**: The Workout Cluster list SHALL feature a collapsing top app bar that integrates with the list's scroll behavior, providing a modern and consistent navigation experience similar to the Workouts and Routes screens.

### REQ-SET-027: Persistent Scroll State [Verified]
- **Tests**: `TST-SET-019`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `WorkoutClustersScreen.kt`, `WorkoutClustersTabsScreen.kt`
- **Rationale**: The system SHALL preserve the scroll position and active tab of the Workout Cluster list when navigating back from a detail heatmap view.
- **Description**: The system SHALL preserve the scroll position and active tab of the Workout Cluster list when navigating back from a detail heatmap view.

### REQ-SET-026: Workout Cluster Tabbed Layout [Verified]
- **Tests**: `TST-SET-018`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClustersTabsScreen.kt`, `WorkoutClustersScreen.kt`
- **Rationale**: The Workout Cluster list SHALL feature a tabbed layout based on `BSportType` (All, Bike, Run, Other), matching the design pattern of Workouts, Segments, and Routes.
- **Description**: The Workout Cluster list SHALL feature a tabbed layout based on `BSportType` (All, Bike, Run, Other), matching the design pattern of Workouts, Segments, and Routes.

### REQ-SET-028: Unified Action Button Layout [Verified]
- **Tests**: `TST-SET-020`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClustersTabsScreen.kt`
- **Rationale**: The "Add Cluster" Floating Action Button SHALL use a standardized layout (manual Box alignment and navigationBarsPadding) consistent with the Sport Type and Equipment management screens.
- **Description**: The "Add Cluster" Floating Action Button SHALL use a standardized layout (manual Box alignment and navigationBarsPadding) consistent with the Sport Type and Equipment management screens.

### REQ-SET-029: Storage-Layer Identity Determination [Verified]
- **Tests**: `TST-SET-021`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TrackerService.java`, `WorkoutClusterEngine.kt`
- **Rationale**: To ensure data consistency and prevent UI race conditions, the system SHALL determine a workout's Workout Cluster association and Auto-Name at the storage layer (immediately after tracking ends) rather than during UI mapping.
- **Description**: To ensure data consistency and prevent UI race conditions, the system SHALL determine a workout's Workout Cluster association and Auto-Name at the storage layer (immediately after tracking ends) rather than during UI mapping.

### REQ-SET-030: Sensor-First Identity Arbitration [Verified]
- **Tests**: `TST-SET-021`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `EquipmentAndSportTypeDiscoveryManager.kt`, `PostWorkoutFinalizer.kt`, `PostTrimMetadataRecomputer.kt`, `WorkoutClusterEngine.kt`
- **Rationale**: The system SHALL implement a confidence-based arbitration model to resolve conflicts between active hardware and route history. High-confidence single-sport or disjoint sensor signals SHALL veto route-based sport/gear overrides, multi-sport hardware SHALL intersect with matching cluster sport preferences while preserving hardware equipment sovereignty, and low-confidence sessions (GPS-only) SHALL be corrected by the Workout Cluster majority.
- **Description**:
  1. *Confidence-Based Sport & Gear Arbitration (`REQ-SET-030.1`)*: The system SHALL implement a confidence-based arbitration model to resolve conflicts between active hardware and route history.
  2. *High-Confidence Hardware Veto Over Route Overrides (`REQ-SET-030.2`)*: High-confidence sensor signals linked to at most one sport (`linkedSportIds.size <= 1`) or disjoint from `cluster.probableSportId` SHALL veto route-based sport/gear overrides while preserving explicit detailed user pre-selection precedence (`explicitUserSportId > 0L`, `REQ-TRK-104.3`).
  3. *Low-Confidence GPS Session Correction (`REQ-SET-030.3`)*: Low-confidence sessions (GPS-only) SHALL be corrected by the Workout Cluster majority.
  4. *Multi-Sport Equipment & Cluster Sport Intersection (`REQ-SET-030.4`)*: When uniquely detected non-retired equipment links to `>= 2` sport types (`linkedSportIds.size >= 2`), no explicit detailed user sport is pre-selected (`explicitUserSportId <= 0L`), and the matched cluster's `probableSportId` is contained in `linkedSportIds`, `EquipmentAndSportTypeDiscoveryManager.refineIdentityWithCluster()`, `PostWorkoutFinalizer`, `PostTrimMetadataRecomputer`, and `WorkoutClusterEngine` SHALL select `cluster.probableSportId` (updating `bSportType`, `stravaSportName`, and `uploadToStrava`) while preserving the sensor-detected `equipmentId` and `isHighConfidence = true`.

### REQ-SET-034: Stable Cluster Naming [Verified]
- **Tests**: `TST-SET-025`, `TST-SET-042`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`
- **Rationale**: The system SHALL maintain the base name of a Workout Cluster when assigning it to a workout. The auto-generated workout name (including a hit counter) SHALL NOT be propagated back to the cluster's permanent name.
- **Description**:
  1. *Cluster Base Name Stability (`REQ-SET-034.1`)*: The system SHALL maintain the base name of a Workout Cluster when assigning it to a workout.
  2. *Hit-Counter Workout Name Propagation Guard (`REQ-SET-034.2`)*: The auto-generated workout name (including a hit counter) SHALL NOT be propagated back to the cluster's permanent name.
  3. *Manual Session Rename Cluster Isolation (`REQ-SET-034.3`)*: Manual session renames in the Edit Workout screen SHALL NOT rename the linked cluster.

### REQ-SET-037: Atomic Cluster Linking [Verified]
- **Tests**: `TST-SET-028`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`, `WorkoutRepository.kt`
- **Rationale**: When a workout is assigned to a Workout Cluster, the system SHALL atomically update the workout's cluster association and increment the cluster's hit count. If reassigned from another cluster, the source cluster's count SHALL be decremented but the cluster SHALL NOT be deleted automatically.
- **Description**:
  1. *Target Cluster Assignment & Hit Count Increment (`REQ-SET-037.1`)*: When a workout is assigned to a Workout Cluster, `WorkoutClusterEngine.kt` and `WorkoutRepository.kt` SHALL atomically persist the workout's cluster association and increment the target cluster's hit count.
  2. *Source Cluster Count Decrement on Reassignment (`REQ-SET-037.2`)*: When a workout is reassigned from an existing cluster, the system SHALL decrement the previous source cluster's hit count atomically.
  3. *Source Cluster Retention on Zero Count (`REQ-SET-037.3`)*: Reassigning a workout away from a source cluster SHALL NOT automatically delete that source cluster.

### REQ-SET-038: Self-Healing Hit Counts [Verified]
- **Tests**: `TST-SET-044`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterRepository.kt`, `WorkoutClusterSelectionDialog`
- **Rationale**: The system SHALL ensure that Workout Cluster hit counts are always accurate by either calculating them on-the-fly from the workout summary database or by performing a periodic integrity check that synchronizes the redundant `hit_count` column with the actual number of associated sessions. The UI selection dialog SHALL display these accurate counts.
- **Description**:
  1. *Authoritative Cluster Hit-Count Synchronization (`REQ-SET-038.1`)*: The system SHALL ensure that Workout Cluster hit counts are always accurate by either calculating them on-the-fly from the workout summary database or by performing a periodic integrity check that synchronizes the redundant `hit_count` column with the actual number of associated sessions.
  2. *Accurate Hit-Count Display in Selection Dialog (`REQ-SET-038.2`)*: The UI selection dialog SHALL display these accurate counts.

### REQ-SET-035: Preview Heatmap [Verified]
- **Tests**: `TST-SET-026`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterComponents.kt`, `WorkoutClusterRepository.kt`
- **Rationale**: The Workout Cluster list item SHALL display a representative spatial preview on its mini-map, consisting of the linked Route path (if available) or the 5 most recent workout tracks rendered as a low-opacity heatmap.
- **Description**: The Workout Cluster list item SHALL display a representative spatial preview on its mini-map, consisting of the linked Route path (if available) or the 5 most recent workout tracks rendered as a low-opacity heatmap.

### REQ-SET-036: Persistent DB Connection [Verified]
- **Tests**: `TST-SET-027`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `WorkoutClusterDatabaseManager.kt`
- **Rationale**: The Workout Cluster database SHALL remain open during the application lifecycle to facilitate real-time debugging and inspection via external tools.
- **Description**: The Workout Cluster database SHALL remain open during the application lifecycle to facilitate real-time debugging and inspection via external tools.

### REQ-SET-039: Locale-Aware Distance Input [Verified]
- **Tests**: `TST-SET-030`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ManualClusterScreen.kt`
- **Rationale**: The manual cluster creation interface SHALL support locale-specific decimal separators (e.g., comma in DE, dot in EN) when entering workout distances.
- **Description**: The manual cluster creation interface SHALL support locale-specific decimal separators (e.g., comma in DE, dot in EN) when entering workout distances.

### REQ-SET-040: Unclustered Workout Access [Verified]
- **Tests**: `TST-SET-029`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClustersTabsScreen.kt`, `WorkoutClusterRepository.kt`
- **Rationale**: The system SHALL provide a dedicated view for workouts that are not associated with any Workout Cluster to facilitate manual organization and re-clustering.
- **Description**: The system SHALL provide a dedicated view for workouts that are not associated with any Workout Cluster to facilitate manual organization and re-clustering.

### REQ-SET-056: Unclustered Workout Visualization [Verified]
- **Tests**: `TST-SET-040`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterComponents.kt`, `WorkoutClustersScreen.kt`, `TrackOnMapScreen.kt`
- **Rationale**: Unclustered workouts SHALL be displayed in the cluster management UI using a layout harmonized with `ClusterItem`, including a spatial mini-map preview. Clicking an unclustered workout SHALL navigate the user to a detailed map view of that workout, featuring a direct option to manually assign it to a cluster.
- **Description**:
  1. *Harmonized Unclustered Workout List Presentation (`REQ-SET-056.1`)*: Unclustered workouts SHALL be displayed in the cluster management UI using a layout harmonized with `ClusterItem`, including a spatial mini-map preview.
  2. *Unclustered Workout Map Inspection & Assignment Navigation (`REQ-SET-056.2`)*: Clicking an unclustered workout SHALL navigate the user to a detailed map view of that workout, featuring a direct option to manually assign it to a cluster.

### REQ-SET-057: Cluster Member Listing [Verified]
- **Tests**: `TST-SET-041`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterComponents.kt`, `WorkoutClustersScreen.kt`, `WorkoutSummariesViewModel.kt`
- **Rationale**: The system SHALL allow the user to view all workouts associated with a specific Workout Cluster. Clicking the hit count (number of recordings) in the cluster list or details SHALL navigate the user to a filtered workout list containing only the members of that cluster.
- **Description**:
  1. *Cluster Member Workout Discovery (`REQ-SET-057.1`)*: The system SHALL allow the user to view all workouts associated with a specific Workout Cluster.
  2. *Hit-Count Filtered Workout List Navigation (`REQ-SET-057.2`)*: Clicking the hit count (number of recordings) in the cluster list or details SHALL navigate the user to a filtered workout list containing only the members of that cluster.

### REQ-SET-058: Cluster Visibility & Direct Cluster Navigation in Workout Summary [Verified]
- **Tests**: `TST-SET-043`, `TST-SET-057`, `TST-SET-064`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutHeader.kt`, `WorkoutHeaderData.kt`, `WorkoutData.kt`, `WorkoutSummary.kt`, `WorkoutList.kt`, `TrackOnMapScreen.kt`, `WorkoutNavigationEvents.kt`, `MainActivityWithNavigation.kt`, `WorkoutClustersScreen.kt`, `WorkoutClustersViewModel.kt`
- **Rationale**: The system SHALL display the associated Workout Cluster in the workout summary header (`WorkoutHeader.kt`) directly below the workout name.
- **Description**:
  1. *Interactive Navigation Button for Clustered Workouts (`REQ-SET-058.1`)*: When a workout has an associated Workout Cluster, the system SHALL display an interactive Material 3 Button mirroring the design and ergonomics of the cluster detail view's recordings button (`WorkoutClusterHeatmapScreen.kt`) with: Container Color: `MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Subtle)` (light, subtle blue tint); Content Color: `MaterialTheme.colorScheme.primary`; Shape: Rounded pill shape (compact height 28–32 dp); Content: Leading Route Cluster icon (`ic_favorite_route`) followed by the Cluster Name.
  2. *Interactive Navigation Button for Clustered Workouts (`REQ-SET-058.2`)*: Interaction: Tapping the button SHALL directly navigate the user to the cluster detail view (`WorkoutClusterHeatmapScreen`) for that specific cluster.
  3. *Interactive Navigation Button for Clustered Workouts (`REQ-SET-058.3`)*: Event Isolation: Clicks on the cluster button SHALL be consumed.
  4. *Interactive Navigation Button for Clustered Workouts (`REQ-SET-058.4`)*: The system SHALL NOT trigger the general workout edit action (`onClicked`).
  5. *Unclustered Workouts (`REQ-SET-058.5`)*: When a workout is not associated with any cluster, the system SHALL display the Route Cluster icon (`ic_favorite_route`) and the localized label `unclustered` as a neutral, non-interactive text row using secondary/onSurfaceVariant styling.
  6. *Back Navigation Ergonomics (`REQ-SET-058.6`)*: When the user navigates to a cluster detail view via this workout button, pressing the top app bar back arrow or system Back button SHALL pop the backstack and return the user directly to the originating workout view.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-SET-058` (*Cluster Visibility & Direct Cluster Navigation in Workout Summary*) and `REQ-SET-059` (*Explicit Workout Cluster Management & Assignment in Editor*).
2. *Historical Origin & Commit Trace*: Sprint 2026-40.x (ATT-388, ATT-503, ATT-1398, ATT-3277).
3. *Root Reason for Existing Formulation*: `my_locations` was historically used as a general location icon across the app. Subsequently, `R.drawable.ic_favorite_route` was introduced specifically for route polylines in the drawer (`AppNavigationDrawer.kt:170`), while `R.drawable.my_locations` became the dedicated icon for point locations (`Lieblingsorte` / start and destination locations). Retaining `my_locations` on the cluster button caused two identical icons to appear side-by-side with conflicting meanings.
4. *Preservation of Core Invariants*: Sizing (14.dp in `WorkoutHeader`, default leading icon size in `EditWorkoutScreen`), touch targets, interactive cluster navigation (`onClusterClick`), and editor popup dialogs remain 100% unaltered.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout associated with cluster `"Morning Run"` (`clusterId = 42`),
• *When* viewed in `WorkoutSummary` or `TrackOnMapScreen`,
• *Then* the header SHALL render an interactive subtle primary tinted button with the `ic_favorite_route` icon and `"Morning Run"`.
• *When* the cluster button is tapped,
• *Then* the system SHALL navigate to `WorkoutClustersFragment` displaying `WorkoutClusterHeatmapScreen` for cluster 42.
• *When* the back button is tapped in that heatmap view,
• *Then* the system SHALL return to the workout view.
• *Given* an unclustered workout (`clusterId = -1L`),
• *When* viewed in `WorkoutSummary` or `TrackOnMapScreen`,
• *Then* the header SHALL render the neutral, non-clickable "Unclustered" text.
**Invariants**: Workout editing via clicking the rest of `WorkoutHeader` MUST NOT be compromised; existing database schemas, clustering calculations, and cluster-to-recordings navigation (`REQ-SET-057`) MUST remain unaltered.

### REQ-SET-059: Explicit Workout Cluster Management & Assignment in Editor [Verified]
- **Tests**: `TST-SET-043`, `TST-SET-050`, `TST-SET-064`, `TST-SET-104`, `TST-SET-105`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutClusterNamingHelper.kt`, `WorkoutClusterComponents.kt`, `WorkoutClusterEngine.kt`, `WorkoutRepository.kt`, `WorkoutClustersScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClustersViewModel.kt`
- **Rationale**: The system SHALL provide an explicit, dedicated cluster management selector within `EditWorkoutScreen` positioned immediately below the workout name input field while respecting manual workout name sovereignty across top-to-bottom edits and smart *Lieblingsorte* fallback on unassignment.
- **Description**:
  1. *Harmonized Selector UI (`REQ-SET-059.1`)*: The editor SHALL display an explicit cluster selector field displaying the route cluster icon (`ic_favorite_route`), label (`cluster_naming__selected_route_label`), and current cluster name (or `cluster_naming__leave_unclustered` / `unclustered` if unassigned), matching the look and feel of the TCX import naming dialog.
  2. *Unified Assignment Dialog (`REQ-SET-059.2`)*: Tapping the cluster selector SHALL present an assignment dialog providing: **Leave Unclustered ("Kein Cluster")**: An explicit action to unassign the workout (`clusterId = -1L`), atomically decrementing the previous cluster's hit count; **Create New ("Neuer Cluster...")**: An explicit action to create a brand new Workout Cluster from the workout session's spatial fingerprint (Start, End, Apex, Distance) and assign it to the workout; **Candidate Clusters**: Spatially similar cluster candidates sorted by similarity score, displaying hit counts and sport types.
  3. *Atomic Hit Count & Identity Maintenance (`REQ-SET-059.3`)*: Reassigning or clearing a cluster SHALL atomically synchronize `WorkoutSummaries.CLUSTER_ID` and update cluster hit counts in `WorkoutClusterDatabaseManager`.
  4. *Move Workout Dialog Unassignment & Reactive State Synchronization (`REQ-SET-059.4`)*: Tapping the "Einheit verschieben" button (`R.string.cluster_move_workout_title`) across `WorkoutClustersScreen` and `WorkoutClusterHeatmapScreen` SHALL present the cluster selection sheet (`WorkoutClusterSelectionDialog`) offering: **Leave Unclustered ("Keiner Route zuordnen")**: Rendered when the workout is currently assigned to a cluster (`clusterId > 0`), which unassigns the session (`clusterId = -1L`), atomically decrements the previous cluster's hit count, and triggers reactive refresh of `WorkoutClusterRepository`; **Create New ("Neue Lieblingsstrecke erstellen")**: Creates a new cluster from the workout's spatial fingerprint.
  5. *Move Workout Dialog Unassignment & Reactive State Synchronization (`REQ-SET-059.5`)*: **Reactive Inspection State Sync**: When returning from `EditWorkoutScreen` or modifying cluster assignments in `WorkoutClustersScreen`, `inspectedWorkout` SHALL immediately update its state to reflect the latest workout summary.
  6. *Non-Customized Workout Name Adoption on Cluster Assignment (`REQ-SET-059.6`)*: When `userManuallyChangedWorkoutName == false`, selecting or creating a route cluster in `EditWorkoutScreen` SHALL immediately update the workout name input field to the cluster-formatted name and keep `userManuallyChangedWorkoutName = false` so subsequent background repository flow emissions adopt the newly assigned cluster identity.
  7. *Manual Name Sovereignty Across All Cluster Actions (`REQ-SET-059.7`)*: When `userManuallyChangedWorkoutName == true` (the athlete manually edited the Workout Name field), selecting an existing cluster (`applyClusterIdentity`), creating a new cluster (`createNewCluster`), or selecting *"Offen"* (`unassignCluster`) SHALL preserve `workoutName` and `userManuallyChangedWorkoutName = true` in UI state and persisted SQLite/reload flows.
  8. *Off-Main-Thread Lieblingsorte Fallback on Unassign (`REQ-SET-059.8`)*: When `userManuallyChangedWorkoutName == false` and the athlete unassigns a cluster (`unassignCluster`) whose prior `workoutName` was blank, equaled `fileBaseName`, or matched `clusterName` via `WorkoutClusterEngine.stripHitCount`, `EditWorkoutViewModel` SHALL clear cluster fields (`clusterId = -1L`, `clusterName = null`) and resolve the localized *Lieblingsorte* auto-name off the Main thread via `KnownLocationsRepository` and `WorkoutAutoNamingHelper.generateWorkoutName` (falling back to `fileBaseName` or `sportName` only when unrecognized) while cancelling or ignoring stale lookups if the athlete edits `workoutName` or picks a cluster concurrently.
  9. *Preservation of Distinct Persisted Custom Name on Unassign (`REQ-SET-059.9`)*: When `userManuallyChangedWorkoutName == false` and the athlete unassigns a cluster (`unassignCluster`) whose previously saved `workoutName` is distinct from `clusterName` (via `stripHitCount`) and `fileBaseName`, the system SHALL preserve that existing `workoutName` and protect it against stale background repository reload emissions.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-SET-059.6`–`.9` (*Immediate Workout Name Update on Cluster Assignment & Reassignment*).
2. *Historical Origin & Commit Trace*: `ATT-7667` (and wave restructure `654efabd` under `ATT-10446`).
3. *Root Reason for Existing Formulation*: `ATT-7667` reset `userManuallyChangedWorkoutName = false` on `applyClusterIdentity`, `createNewCluster`, and `unassignCluster` so selecting a different cluster would not leave an outdated *auto-generated* title behind. However, `EditWorkoutScreen` places Workout Name (#1) above *Lieblingsstrecke* (#2); resetting the flag unconditionally destroyed custom titles typed top-to-bottom and persisted custom names on *"Offen"*, while unassigning bypassed *Lieblingsorte* auto-naming.
4. *Preservation of Core Invariants*: When `userManuallyChangedWorkoutName == false`, selecting or creating a cluster still updates `workoutName` to the new cluster identity; atomic hit count recomputation, `clusterId = -1L` persistence, and off-Main-thread IO dispatch (`REQ-STB-038.1`) remain preserved.
**Acceptance Criteria**:
• *Given* `EditWorkoutScreen` for any workout,
• *When* viewed,
• *Then* the cluster selector SHALL be prominently visible below the workout name displaying the current assignment with leading icon `ic_favorite_route`.
• *Given* `EditWorkoutScreen` where the athlete manually types `"Einkaufstour Heiligabend"` (`userManuallyChangedWorkoutName == true`),
• *When* the athlete selects *"Offen"* (`unassignCluster`), creates a new *Lieblingsstrecke*, or selects an existing *Lieblingsstrecke*,
• *Then* the cluster assignment updates cleanly while `workoutName` remains `"Einkaufstour Heiligabend"` in UI state and persisted SQLite/reload flows.
• *Given* `EditWorkoutScreen` with a workout assigned to `"Hausrunde"` and auto-assigned name `"Hausrunde #12"` (`userManuallyChangedWorkoutName == false`),
• *When* the athlete chooses *"Offen"* (`unassignCluster`),
• *Then* `clusterId` becomes `-1L` and `workoutName` updates to the localized *Lieblingsorte* auto-name (or `fileBaseName` when no *Lieblingsort* matches).
• *Given* `EditWorkoutScreen` opened on a workout assigned to `"Hausrunde"` with previously saved distinct custom name `"Weihnachtseinkauf"`,
• *When* the athlete chooses *"Offen"* (`unassignCluster`) without editing the Workout Name field,
• *Then* `workoutName` remains `"Weihnachtseinkauf"`.
**Invariants**: Existing sport type and equipment selections MUST NOT be mutated without user confirmation; non-target workout metrics MUST be preserved; existing hit count recalculation logic MUST NOT be corrupted.

### REQ-SET-060: Selectable Cluster Markers [Verified]
- **Tests**: `TST-SET-045`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `WorkoutClustersViewModel.kt`, `MyPreferenceManager.kt`
- **Rationale**: The system SHALL allow the user to toggle the visibility of individual marker types (Start, End, Max Distance) within the Workout Cluster heatmap. These markers SHALL be independently selectable for both the cluster signature and the session distribution distribution.
- **Description**:
  1. *Cluster Heatmap Marker Visibility Toggles (`REQ-SET-060.1`)*: The system SHALL allow the user to toggle the visibility of individual marker types (Start, End, Max Distance) within the Workout Cluster heatmap.
  2. *Independent Cluster vs. Member Marker Selection (`REQ-SET-060.2`)*: These markers SHALL be independently selectable for both the cluster signature and the session distribution distribution.
  3. *Independent Marker Selection Persistence (`REQ-SET-060.3`)*: The selection state SHALL be persisted independently from the Periods module preferences.

### REQ-SET-042: Markers in Previews [Verified]
- **Tests**: `TST-SET-032`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PathPreviewMap.kt`, `WorkoutSummary.kt`, `RouteItem.kt`, `WorkoutClusterComponents.kt`, `PeriodSummaryCard.kt`, `WorkoutClusterEngine.kt`
- **Rationale**: The system SHALL display Start, End, and Apex markers in the mini-map previews for Workouts. For Routes, ONLY Start and End markers SHALL be displayed.
- **Description**:
  1. *Workout Mini-Map Signature Markers (`REQ-SET-042.1`)*: The system SHALL display Start, End, and Apex markers in the mini-map previews for Workouts.
  2. *Route Mini-Map Start & End Markers (`REQ-SET-042.2`)*: For Routes, ONLY Start and End markers SHALL be displayed.
  3. *Persisted Spatial Bounds Framing Across Previews (`REQ-SET-042.3`)*: ALL map previews (Clusters, Workouts, Periods) SHALL correctly frame the entire route(s) based on persisted spatial bounds.

### REQ-SET-043: Fingerprint Parity [Verified]
- **Tests**: `TST-SET-033`, `TST-SET-034`, `TST-SET-035`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`
- **Rationale**: To ensure 100% matching accuracy, the system SHALL calculate Route spatial fingerprints using 'Max Displacement from Start', matching the live tracking engine's logic. The similarity calculation SHALL strictly include a significant penalty (+2.0) if the workout's `BSportType` is NOT IDENTICAL to the cluster's `BSportType` (when enabled), preventing cross-activity cluster contamination even between known sports and 'UNKNOWN' placeholders.
- **Description**:
  1. *Max-Displacement Route Fingerprint Parity (`REQ-SET-043.1`)*: To ensure 100% matching accuracy, the system SHALL calculate Route spatial fingerprints using 'Max Displacement from Start', matching the live tracking engine's logic.
  2. *Cross-Sport Similarity Penalty Enforcement (`REQ-SET-043.2`)*: The similarity calculation SHALL strictly include a significant penalty (+2.0) if the workout's `BSportType` is NOT IDENTICAL to the cluster's `BSportType` (when enabled), preventing cross-activity cluster contamination even between known sports and 'UNKNOWN' placeholders.

### REQ-SET-044: Manual Name Isolation [Verified]
- **Tests**: `TST-SET-042`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutRepository.kt`, `WorkoutClusterEngine.kt`
- **Rationale**: Renaming a workout session in the Edit Workout screen SHALL NOT trigger a rename of the associated Workout Cluster, preserving the route's permanent identity.
- **Description**: Renaming a workout session in the Edit Workout screen SHALL NOT trigger a rename of the associated Workout Cluster, preserving the route's permanent identity.

### REQ-SET-063: Workout Cluster Apex Arithmetic Mean & Live-Session Tracking Synchronization [Verified]
- **Tests**: `TST-SET-049`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`, `WorkoutClustersViewModel.kt`, `SpeedAndLocationDevice.java`
- **Rationale**: The system SHALL ensure that a Workout Cluster's Max Line Distance (Apex) signature marker (`maxDispLat, maxDispLng`) strictly represents the running arithmetic mean of the maximum displacement points (`maxDisplacementLatLng`) across all member workouts in the cluster, preserving the centroid across member additions, deletions, and reassignments. The cluster's apex SHALL NOT be snapped or overwritten to arbitrary individual track coordinates during UI inspection or linked route resolution.
- **Description**:
  1. *Running Arithmetic Mean Apex Centroid (`REQ-SET-063.1`)*: The system SHALL ensure that a Workout Cluster's Max Line Distance (Apex) signature marker (`maxDispLat, maxDispLng`) strictly represents the running arithmetic mean of the maximum displacement points (`maxDisplacementLatLng`) across all member workouts in the cluster, preserving the centroid across member additions, deletions, and reassignments.
  2. *Apex Marker Coordinate Preservation (`REQ-SET-063.2`)*: The cluster's apex SHALL NOT be snapped or overwritten to arbitrary individual track coordinates during UI inspection or linked route resolution.
  3. *Live Workout Finish Apex Propagation (`REQ-SET-063.3`)*: Furthermore, when a live workout finishes, `WorkoutClusterEngine.onWorkoutFinished()` SHALL pass the workout's actual `maxDisplacementLatLng` (with fallback to `endLatLng`) as the apex rather than `startLatLng`.
  4. *Accumulator Reset Start-Location Anchoring (`REQ-SET-063.4`)*: Additionally, `SpeedAndLocationDevice` SHALL reset `mStartLocation` upon accumulator reset so that live displacement tracking is anchored to the workout's actual start location.

### REQ-SET-064: Speed-Based Multi-Sport Route Clustering & Ambiguity Disambiguation in Tracker and Workout Editor [Verified]
- **Tests**: `TST-SET-051`, `TST-SET-056`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TrackerService.java`, `EquipmentAndSportTypeDiscoveryManager.kt`, `WorkoutClusterEngine.kt`, `EditWorkoutViewModel.kt`, `SportTypeDatabaseManager.java`
- **Rationale**: The system SHALL evaluate cluster similarity against all candidate sport types supported by a workout session's speed profile both during live tracking completion (`TrackerService`) AND in the workout editor (`EditWorkoutViewModel.kt` / `EditWorkoutScreen.kt`), ensuring cost minimization without artificial mismatch penalties.
- **Description**:
  1. *Pre-Selection & Hardware Sovereignty (`REQ-SET-064.1`)*: If the user explicitly pre-selected a sport type prior to tracking and it is not `BSportType.UNKNOWN`, candidate sports SHALL be restricted strictly to `{userSelectedSport}`.
  2. *Pre-Selection & Hardware Sovereignty (`REQ-SET-064.2`)*: If high-confidence hardware sensors (e.g., bike cadence, power meter, smart trainer) are active (`identity.isHighConfidence`), candidate sports SHALL be restricted strictly to `{hardwareSport}` (`REQ-SET-030`).
  3. *Speed-Based Multi-Sport Candidate Set & Overlapping Sport Types (`REQ-SET-064.3`)*: In the absence of high-confidence hardware and explicit user pre-selection, the system SHALL query `EquipmentAndSportTypeDiscoveryManager` to retrieve all candidate `BSportType`s matching the session's average speed.
  4. *Speed-Based Multi-Sport Candidate Set & Overlapping Sport Types (`REQ-SET-064.4`)*: When custom sport types have overlapping speed ranges with built-in sports (e.g., custom sport `Einkaufen` configured at 7–15 km/h with base sport `BIKE` overlapping `Running` at 7.2–14.4 km/h with base sport `RUN`), ALL matching base sports SHALL be included in the candidate sports set (`{RUN, BIKE}`).
  5. *Speed-Based Multi-Sport Candidate Set & Overlapping Sport Types (`REQ-SET-064.5`)*: In `SportTypeDatabaseManager`, queries with `BSportType.UNKNOWN` SHALL retrieve all speed-matching sports regardless of `BASE_SPORT_TYPE`, ensuring that walking speeds or low-speed commute stops do not block candidate retrieval.
  6. *Candidate-Aware Similarity Evaluation & Cost Minimization (`REQ-SET-064.6`)*: `WorkoutClusterEngine.suggestCluster()` and `calculateSimilarity()` SHALL accept the candidate sport set.
  7. *Candidate-Aware Similarity Evaluation & Cost Minimization (`REQ-SET-064.7`)*: If an existing cluster's `bSportType` matches ANY sport in the candidate set, the sport similarity penalty SHALL be 0.0, allowing geometrically matching clusters to pass the similarity threshold (< 1.0).
  8. *Candidate-Aware Similarity Evaluation & Cost Minimization (`REQ-SET-064.8`)*: In `EditWorkoutViewModel.fetchClusterSuggestions()`, the system SHALL derive candidate sports from `workout.avgSpeedMps` and invoke `getClusterScores(..., candidateSportTypes = candidateSports)`.
  9. *Candidate-Aware Similarity Evaluation & Cost Minimization (`REQ-SET-064.9`)*: Both matching sport clusters SHALL receive 0.0 sport penalty.
  10. *Candidate-Aware Similarity Evaluation & Cost Minimization (`REQ-SET-064.10`)*: The cluster with the lower geometric similarity score (cost) SHALL be ranked first.
  11. *Multi-Sport Equipment Dropdown Proposals (`REQ-SET-064.11`)*: In `EditWorkoutViewModel.updateSuggestedSportTypeNames(data)`, when sensor-detected equipment links to `>= 2` sports, the suggested sports dropdown SHALL propose exclusively those linked sports (ensuring `data.sportName` is present) followed by `+ Alle Sportarten +`.
  12. *Candidate-Aware Similarity Evaluation & Cost Minimization (`REQ-SET-064.12`)*: If a cluster's `bSportType` is outside the candidate set, standard sport penalties (+2.0 for UNKNOWN, +5.0 for mismatched sport) SHALL be applied.
  13. *Disambiguation & Identity Adoption (`REQ-SET-064.13`)*: When an ambiguous workout matches an existing cluster, the workout SHALL adopt the cluster's `bSportType`, route name, and associated equipment.
  14. *Disambiguation & Identity Adoption (`REQ-SET-064.14`)*: If multiple existing clusters across different candidate sports match geometrically, the candidate cluster with the lowest overall similarity score (minimal cost) SHALL win tie-breaking.
  15. *Single-Sport Equipment & Cluster Dropdown Proposals (`REQ-SET-064.15`)*: When sensor-detected equipment links to `1` sport, `EditWorkoutViewModel.updateSuggestedSportTypeNames(data)` SHALL propose the union of that linked sport, any assigned cluster's `probableSportId`, speed-based suggestions for `targetSport`, `data.sportName`, and `+ Alle Sportarten +`.
  16. *Sensorless & Cluster-Aware Dropdown Proposals (`REQ-SET-064.16`)*: When `0` sports are linked to sensor-detected equipment, `EditWorkoutViewModel.updateSuggestedSportTypeNames(data)` SHALL propose speed-based suggestions (across candidate base sports when `UNKNOWN`/unconstrained) unioned with any assigned cluster's `probableSportId`, `data.sportName`, and `+ Alle Sportarten +`.
  17. *Editor Proposal Refresh on Post-Processing & Cluster Change (`REQ-SET-064.17`)*: `EditWorkoutViewModel` SHALL refresh `_sportTypeNames` in `applyAsyncPostProcessingRefresh()` whenever `sportName`, `bSportType`, `equipmentName`, `clusterId`, or `avgSpeedMps` changes (when `!showingAllSportTypes`) and in `applyClusterIdentity()`.
**Acceptance Criteria**:
• *Given* an existing Cycling cluster on a route and a newly recorded workout with average speed ~10 km/h without sensors or pre-selection where both `Running` and custom sport `Einkaufen` match the speed,
• *When* tracking ends or when viewing `EditWorkoutScreen`,
• *Then* `WorkoutClusterEngine` SHALL evaluate both Running and Cycling as candidate sports, apply 0.0 sport penalty for both clusters, and select/rank the cluster with the lowest geometric similarity cost.
• *Given* an explicit user pre-selection of Running on the same route,
• *When* evaluated,
• *Then* the Cycling cluster SHALL receive a +5.0 penalty and SHALL NOT be matched.
• *Given* an active cycling cadence sensor,
• *When* evaluated,
• *Then* candidate sports SHALL be strictly `{BIKE}`.
**Invariants**: Dedicated hardware sensor sovereignty (`REQ-SET-030`) MUST be preserved; existing clusters with single-sport matching MUST NOT be degraded; manual cluster reassignment workflows MUST remain unchanged.

### REQ-SET-065: Altitude Extrema-Aware 3D Route Clustering & Database Migration [Verified]
- **Tests**: `TST-SET-052`, `TST-UNT-015`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterDatabaseManager.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterSimilarityMath.kt`, `TrainingApplication.java`, `ClusterTuningContent.kt`, `ClusterTuningSection.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `LegacyImportEngine.kt`, `ImportEngine.kt`, `PostWorkoutFinalizer.kt`, `WorkoutSensorMergeEngine.kt`, `EditWorkoutViewModel.kt`, `WorkoutClusterRepository.kt`
- **Rationale**: The system SHALL take the geographic coordinates of the minimum altitude point (`minAltitudePos`) and maximum altitude point (`maxAltitudePos`) into account when evaluating route cluster similarity and managing cluster fingerprints.
- **Description**:
  1. *Default State & Preference Toggle (`REQ-SET-065.1`)*: The system SHALL provide a user preference `use_altitude_pos_for_clustering` (`TrainingApplication.useAltitudePosForClustering()`) enabled by default (`true`).
  2. *Dedicated Tolerance Control (`REQ-SET-065.2`)*: The system SHALL provide a dedicated `altitudePositionTolerance` slider in `ClusterTuningContent.kt`, `ClusterTuningSection.kt` under Detailed Controls (range: 10m–500m, default: 400m).
  3. *Balanced 6-Term Similarity Formulation (`REQ-SET-065.3`)*: When enabled and altitude coordinates are present on both the workout and the cluster candidate, `WorkoutClusterEngine.calculateSimilarity()` SHALL calculate similarity using a balanced 6-term formula: Start Point: weight 0.20; End Point: weight 0.20; Apex (Max Line Distance): weight 0.20; Total Distance: weight 0.20; Min Altitude Position: weight 0.10; Max Altitude Position: weight 0.10 (Sum of weights = 1.0).
  4. *Graceful Fallback & Invariants (`REQ-SET-065.4`)*: If altitude position coordinates are absent on either the workout or the cluster candidate (e.g., flat routes, indoor sessions, or sensorless recordings), or if the preference is disabled, the system SHALL gracefully fall back to the standard 4-term spatial scoring (Start, End, Apex, Distance with weight 0.25 each) with zero penalty.
  5. *TCX Import Synchronization (`REQ-SET-065.5`)*: During TCX import (`LegacyImportEngine.kt` and `ImportEngine.kt`), the parser SHALL track the trackpoint coordinates of lowest and highest elevation, persist them to `TABLE_EXTREMA_VALUES` under `SensorType.ALTITUDE` for `MIN` and `MAX`, and pass them to `suggestCluster()`.
  6. *Database Schema & Historical Backfill Migration (`REQ-SET-065.6`)*: The `RouteClusters.db` schema SHALL be upgraded from Version 9 to 10 by adding nullable columns: `min_alt_lat REAL`, `min_alt_lng REAL`, `max_alt_lat REAL`, `max_alt_lng REAL`.
  7. *Database Schema & Historical Backfill Migration (`REQ-SET-065.7`)*: During migration, the system SHALL backfill existing clusters by computing the mean minimum and maximum altitude coordinates across their associated member workouts from `WorkoutSummaries` and `TABLE_EXTREMA_VALUES`.
  8. *Detail Map Visualization & Interactive Fingerprint Relocation (`REQ-SET-065.8`)*: `WorkoutClusterHeatmapScreen.kt` SHALL display Min Altitude and Max Altitude markers on the map, with independent visibility toggles in the marker options dropdown.
  9. *Detail Map Visualization & Interactive Fingerprint Relocation (`REQ-SET-065.9`)*: In fingerprint editing mode (`isEditingFingerprint = true`), both Min Altitude and Max Altitude markers SHALL be draggable, allowing the user to manually reposition the altitude extrema anchors and persist the changes (`REQ-SET-021`).
  10. *Vertical Relief Gate (`REQ-SET-065.10`)*: When scalar altitude bounds (`minAltValue`, `maxAltValue`) are supplied, `WorkoutClusterEngine.calculateSimilarityInternal()` / `WorkoutClusterSimilarityMath.hasSufficientVerticalRelief()` SHALL compute `relief = maxAltValue - minAltValue` (guarding partial nulls, `NaN`/`Infinity`, inverted `max < min`, and implausible negative values `< -500 m`).
  11. *Vertical Relief Gate (`REQ-SET-065.11`)*: Whenever `relief < 25.0 m` (flat routes such as ~10 m loops) or elevation bounds are invalid, the 3D `minAlt`/`maxAlt` terms SHALL be skipped and weights redistributed to the 4 core geometric terms (`0.25` each), while routes with `relief >= 25.0 m` (or unspecified legacy `null/null` callers) retain full 6-term `REQ-SET-065` discrimination.
  12. *Bounded Log-Scaled Hit-Count Tie-Breaker & Distance Drift Robustness (`REQ-SET-065.12`)*: `WorkoutClusterSimilarityMath.computeHitCountTieBreakerBonus()` SHALL apply a strictly bounded (`<= 0.06`) log-scaled preference bonus exclusively for established clusters (`hitCount > 5`) and spatially close matches (`baseScore < 0.85`, linearly tapered across `0.50..0.85` to `0.0`), preventing 1-hit detours from beating recurring clusters on marginal noise while never forcing spatially unrelated clusters to match.
  13. *Bounded Log-Scaled Hit-Count Tie-Breaker & Distance Drift Robustness (`REQ-SET-065.13`)*: `WorkoutCluster.withAddedWorkout()` SHALL update `refDistance` via `WorkoutClusterSimilarityMath.computeUpdatedRefDistance()` using exact arithmetic mean for `hitCount < 10`, an EWMA floor `alpha = max(1 / (hitCount + 1), 0.10)`, and `±35%` outlier step clamping for `hitCount >= 2` (with zero SQLite schema changes).
**Acceptance Criteria**:
• *Given* two routes sharing identical Start, End, Apex, and Distance, but having distinct Min/Max altitude locations (> 400m apart) and vertical relief $\ge 25.0\text{ m}$,
• *When* cluster similarity is evaluated with altitude position clustering enabled,
• *Then* the altitude displacement terms SHALL push the similarity score $\ge 1.0$, preventing false cluster merging.
• *Given* a flat workout with vertical relief $< 25.0\text{ m}$ (e.g., ~10 m) or `NaN`/invalid altitude bounds,
• *When* evaluated,
• *Then* the system SHALL skip altitude-extrema penalties and fall back to 4-term scoring (`0.25` weights) without penalty.
• *Given* an established recurring cluster (`hitCount > 5`) and a spatially close 1-hit detour (`baseScore < 0.85`),
• *When* scored against a matching flat route,
• *Then* the bounded tie-breaker (`<= 0.06`) SHALL favor the established cluster while never matching an unrelated cluster (`baseScore >= 0.85`).
• *Given* a workout or cluster lacking altitude data,
• *When* evaluated,
• *Then* the system SHALL fall back to 4-term scoring without penalty.
• *Given* an existing database at version 9,
• *When* the app upgrades to version 10,
• *Then* existing clusters SHALL be backfilled with member workout altitude centroids.
**Invariants**: Existing 2D cluster geometries, hilly 3D discrimination ($\ge 25.0\text{ m}$), small-`N` (`hitCount <= 5`) exact score/centroid invariants, `RouteClusters.db` v11 schema, and user-selected sport/equipment rules MUST remain untouched.

### REQ-SET-066: Workout Cluster Sequential Auto-Naming Counter Ergonomics [Verified]
- **Tests**: `TST-SET-053`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`, `TrackerService.java`, `EditWorkoutViewModel.kt`
- **Rationale**: The system SHALL format automated workout names derived from Workout Clusters (`WorkoutCluster`) such that the initial workout session of a cluster receives only the cluster's base name without any sequential number suffix, while subsequent sessions receive an incrementing numerical suffix (`#<count>`).
- **Description**:
  1. *First Workout Session Naming (`REQ-SET-066.1`)*: When a workout is assigned to a cluster where the resulting hit count is 1 (the initial session in that cluster), the system SHALL set the workout's name to the exact cluster name (`cluster.name`) without appending `"#1"`.
  2. *Subsequent Workout Sessions Naming (`REQ-SET-066.2`)*: When a subsequent workout matches or is assigned to a cluster resulting in a hit count of 2 or greater, the system SHALL format the workout name using `@string/cluster_autoname_format` (`"%1$s #%2$d"`), appending `"#<count>"` (e.g., `"Morning Run #2"`, `"Morning Run #3"`).
  3. *Unified Call Sites (`REQ-SET-066.3`)*: This ergonomic naming policy SHALL apply uniformly across all workout naming avenues: Live tracking completion with cluster suggestion (`TrackerService`); Historical and TCX workout import assignment (`WorkoutClusterEngine.assignClusterToWorkout`); Manual cluster assignment in workout editor (`EditWorkoutViewModel`); Cluster creation from existing workout (`WorkoutClusterEngine.createNewClusterFromWorkout`).
  4. *Matching & Deduplication Invariants (`REQ-SET-066.4`)*: Normalization (`WorkoutClusterEngine.normalizeName`) and hit count stripping (`WorkoutClusterEngine.stripHitCount`) SHALL continue to cleanly strip both numbered suffixes (`#\d+`) and base cluster names without numerical suffixes, ensuring cluster clustering, suggestion scoring, and deduplication remain consistent.
**Acceptance Criteria (Given-When-Then)**:
1. *Given* a cluster named `"Morning Run"` with no prior workouts (`hitCount = 0`),
2. *When* a workout is assigned to this cluster,
3. *Then* the workout name SHALL be formatted as `"Morning Run"`.
4. *Given* a cluster named `"Morning Run"` with 1 existing workout (`hitCount = 1`),
5. *When* a second workout is assigned to this cluster,
6. *Then* the workout name SHALL be formatted as `"Morning Run #2"`.
7. *Given* a cluster with 5 existing workouts (`hitCount = 5`),
8. *When* a sixth workout is assigned to this cluster,
9. *Then* the workout name SHALL be formatted as `"Morning Run #6"`.

**Invariants**: The underlying mathematical clustering engine, 3D topological similarity scoring, and spatial tolerances MUST remain unaltered. Numbering for workouts with count $\ge 2$ MUST strictly preserve the `"%1$s #%2$d"` pattern. Room database entities and schemas MUST NOT change.

### REQ-SET-067: Optional Route Cluster Activity Counter / Auto-Numbering [Verified]
- **Tests**: `TST-SET-054`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterDatabaseManager.kt`, `WorkoutClusterEngine.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterComponents.kt`, `TrackerService.java`, `EditWorkoutViewModel.kt`
- **Rationale**: The system SHALL provide a per-cluster configuration option (`hasCounter: Boolean`) determining whether workouts belonging to a Workout Cluster receive sequential numbered suffixes (`#<count>`).
- **Description**:
  1. *Database Schema & Persistence (`REQ-SET-067.1`)*: The `RouteClusters.db` SQLite schema SHALL be upgraded from Version 10 to Version 11 by adding column `has_counter INTEGER DEFAULT 1`.
  2. *Database Schema & Persistence (`REQ-SET-067.2`)*: `WorkoutCluster` SHALL include `hasCounter: Boolean = true` (default `true` for 100% backward compatibility with all existing clusters).
  3. *Formatting Rule Execution (`REQ-SET-067.3`)*: When `hasCounter == false`, `WorkoutClusterEngine.formatClusterWorkoutName(...)` SHALL always return the clean base cluster name (`clusterName`) without any numerical suffix (`#<count>`), regardless of hit count.
  4. *Formatting Rule Execution (`REQ-SET-067.4`)*: When `hasCounter == true`, `formatClusterWorkoutName(...)` SHALL follow `REQ-SET-066` (no suffix for, appending `"#<count>"` for `hitCount >= 2`).
  5. *Interactive UI Configuration (`REQ-SET-067.5`)*: `EditWorkoutClusterIdentityDialog` SHALL provide an interactive Switch/Toggle allowing users to enable or disable the activity counter for the cluster.
  6. *Interactive UI Configuration (`REQ-SET-067.6`)*: `EditWorkoutClusterDialog` ("Create New Route...") SHALL provide a toggle for the counter on newly created routes (default: enabled).
  7. *Unified Call Sites & Invariants (`REQ-SET-067.7`)*: All workout naming avenues (`assignClusterToWorkout`, `TrackerService.java`, `EditWorkoutViewModel.kt`) SHALL respect `cluster.hasCounter`.
  8. *Unified Call Sites & Invariants (`REQ-SET-067.8`)*: `cluster.hitCount` tracking in the database, 3D similarity calculations, and cluster deduplication SHALL remain unaltered.

### REQ-SET-068: Comprehensive Workout Cluster Performance & Volume Statistics [Verified]
- **Tests**: `TST-SET-055`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `WorkoutClusterRepository.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterComponents.kt`, `strings.xml`
- **Rationale**: The system SHALL calculate and display comprehensive historical performance, cumulative volume, and activity recency statistics for each Workout Cluster (`WorkoutCluster`).
- **Description**:
  1. *Database Aggregation & Model (`REQ-SET-068.1`)*: The system SHALL execute a single-pass aggregate query in `WorkoutSummariesDatabaseManager` against `WorkoutSummaries.TABLE` grouped by `clusterId`: `COUNT(*)` as total workouts, `MAX(timeStart)` as latest workout date, `AVG(speedAverage_mps)` as average speed, `AVG(timeActive_s)` as average active duration, `MIN(CASE WHEN finished = 1 AND timeActive_s > 0 THEN timeActive_s ELSE NULL END)` as personal record (Best Time), `SUM(distanceTotal_m)` as total cumulative distance, `SUM(ascending)` as total cumulative elevation gain, `SUM(timeActive_s)` as total cumulative active moving time.
  2. *Database Aggregation & Model (`REQ-SET-068.2`)*: The system SHALL encapsulate these values in `data class WorkoutClusterStats` and expose them via `WorkoutClusterRepository.clusterStats` (a reactive map keyed by cluster ID to `WorkoutClusterStats`) refreshed atomically alongside clusters.
  3. *Semantic Information Architecture & Layout (`REQ-SET-068.3`)*: `MapDetailLayout` SHALL present a compact 2-line identity header and split-pane analytics dashboard comprising *Compact 2-Line Identity Header (`MapDetailLayout.header`)*: Row 1: `WorkoutClusterIdentityRow` (Sport icon + Cluster name) + Top-End Action buttons (Edit Fingerprint `Icons.Default.EditLocationAlt`, Rename `Icons.Default.Edit`, Long-press Delete context menu); Row 2 (viewing): Compact base metadata row (`RefDistance • SportName • LinkedEquipment`); Row 2 (editing): Fingerprint marker-type `FilterChip` row (`Start`, `End`, `Apex`, `MinAlt`, `MaxAlt`); *Split-Pane Detail Analytics Dashboard (`MapDetailLayout.analyticsContent`)*: The three-tier dashboard is hosted in the scrollable lower pane beneath `MapDetailLayout`'s draggable `SplitPaneDivider`, enabling the divider and allocating the central viewport (~60–70% height) to the cluster map; Detail Content Tabs: A compact tab switcher allows athletes to toggle between: a) *Tab 1 (Statistik / Details)*: *Performance Benchmarks*: Best Time (highlighted with trophy accent), Average Time, and Sport-Adaptive Velocity (Pace for running/walking, Speed for cycling/other); *Cumulative Totals*: Total Distance, Total Climbing, and Total Moving Time; *Activity & Recency*: Interactive Recordings Count button (tapping navigates to filtered workout list) and Last Activity date with relative recency (e.g., `"06.09.2026 (3 days ago)"`). b) *Tab 2 (Leistungsverlauf / Effort Progression)*: Hosts `WorkoutClusterTrendChartCard` when valid trend workouts count $N \ge 2$. (When $N < 2$, Tab 1 is displayed directly without redundant tab bar).
  4. *Semantic Information Architecture & Layout (`REQ-SET-068.4`)*: *List Card View (`ClusterItem` / `WorkoutClusterMetadataBlock`)*: The card SHALL display a compact metadata block featuring Best Time (🏆), Total Distance, and Last Hit date alongside the square map preview without visual crowding.
  5. *Edge Cases & Invariants (`REQ-SET-068.5`)*: Clusters with 0 recorded workouts SHALL gracefully display default empty states without NaN, null, or division-by-zero crashes.
  6. *Edge Cases & Invariants (`REQ-SET-068.6`)*: Unfinished workouts (`finished = 0`) or 0-duration records SHALL NOT be selected as Best Time.
  7. *Edge Cases & Invariants (`REQ-SET-068.7`)*: Spatial clustering calculations, fingerprint anchors, database schema structure, and filter/sort pipelines SHALL remain unaffected.
**Acceptance Criteria (Given-When-Then)**:
1. *Given* a Workout Cluster with 3 completed workouts (times: 40m, 35m, 45m; distances: 10km, 10km, 10km; ascents: 100m, 120m, 110m),
2. *When* statistics are calculated and displayed,
3. *Then* the system SHALL report Best Time = 35m, Average Time = 40m, Total Distance = 30km, and Total Climbing = 330m.
4. *Given* a Running cluster,
5. *When* velocity is displayed,
6. *Then* the system SHALL format the metric as average pace (e.g. `4:30 /km`).
7. *Given* a newly created cluster with no sessions,
8. *When* viewed in list or detail view,
9. *Then* the system SHALL display empty/placeholder stats safely without errors.
10. *Given* `WorkoutClusterHeatmapScreen`,
11. *When* rendered in standard viewing mode,
12. *Then* `MapDetailLayout.header` renders only the compact 2-line identity and metadata row, while the 3-tier performance & volume dashboard is hosted in `MapDetailLayout.analyticsContent` below a draggable `SplitPaneDivider`.

**Invariants**: Cluster fingerprinting, apex anchoring, database schema, and existing cluster filtering/sorting MUST NOT be modified.

### REQ-SET-069: Workout, Route & Segment Detail Bottom Sheet Scaffold Status Bar Boundary Constraint [Implemented]
- **Tests**: `TST-SET-058`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodMapScreen.kt`, `MapScreenWithTrack.kt`, `WorkoutClusterHeatmapScreen.kt`
- **Rationale**: The system SHALL constrain the maximum upward expansion of bottom sheet scaffolds hosting Workout, Route, and Segment details to the bottom edge of the Android system status bar (`WindowInsets.statusBars`).
- **Description**:
  1. *Scaffold Top Boundary Alignment (`REQ-SET-069.1`)*: In `PeriodMapScreen`, `MapFragmentWithTrack`, and `WorkoutClusterHeatmapScreen`, the `BottomSheetScaffold` composable SHALL apply status-bar top inset padding so the top edge of the scaffold container aligns with the bottom boundary of the system status bar (`Y = statusBarHeight`).
  2. *Status Bar Overlap Prevention (`REQ-SET-069.2`)*: When the bottom sheet is dragged or animated to its fully expanded state (`SheetValue.Expanded`), the top of the sheet SHALL stop at `0f` relative to the scaffold (matching the status bar bottom edge), preventing the sheet title, drag handle, or workout metadata from colliding with or drawing behind system status bar icons (clock, battery, notifications).
  3. *Peek Height & Drag Handle Integrity (`REQ-SET-069.3`)*: The bottom sheet's peek height (`sheetPeekHeight`) SHALL continue to be measured from the bottom edge of the screen / navigation bars without offset distortion.
  4. *Peek Height & Drag Handle Integrity (`REQ-SET-069.4`)*: The drag handle (`MinimumDragHandle`) SHALL retain its standard compact dimensions (~24 dp) and minimal padding, ensuring all peeked content remains fully visible in the initial popup without excessive whitespace or truncation.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout detail peek in `PeriodMapScreen`, `WorkoutClusterHeatmapScreen`, or a segment/route detail peek in `MapFragmentWithTrack`,
• *When* the bottom sheet is in its initial peeked state,
• *Then* the sheet SHALL render with compact drag handle dimensions and the initial header content SHALL be fully visible without truncation.
• *When* the user drags or expands the bottom sheet to its maximum height (`SheetValue.Expanded`),
• *Then* the top edge of the sheet SHALL stop cleanly at the bottom boundary of the system status bar, and zero header content or drag handle graphics SHALL draw underneath the status bar icons.

**Invariants**: `sheetPeekHeight` calculations, `MinimumDragHandle` layout dimensions, and underlying map rendering logic MUST NOT be broken.

### REQ-SET-070: Direct Navigation to Workout Editor from Workout Detail Popup & Unified Action Button Layout [Verified]
- **Tests**: `TST-SET-059`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TrackOnMapScreen.kt`, `WorkoutHeader.kt`, `PeriodMapScreen.kt`, `PeriodsScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClustersScreen.kt`
- **Rationale**: The system SHALL allow users to directly open the Workout Editor (`EditWorkoutScreen`) from the Workout Detail Popup (`TrackOnMapScreen` / `WorkoutHeader`) in analytical map views (Period Map and Favorite Tracks / Cluster Heatmap), and SHALL enforce a unified action button layout where the edit action is positioned on the very right.
- **Description**:
  1. *Workout Popup Edit Trigger (`REQ-SET-070.1`)*: `TrackOnMapScreen` and `WorkoutHeader` SHALL accept an optional callback `onEditWorkout: ((Long) -> Unit)? = null`.
  2. *Workout Popup Edit Trigger (`REQ-SET-070.2`)*: When `onEditWorkout != null`, `WorkoutHeader`'s top-end action row SHALL render a compact `32.dp` `IconButton` with `Icons.Default.Edit`, tinted with `MaterialTheme.colorScheme.primary` and localized content description `@string/edit_workout`.
  3. *Workout Popup Edit Trigger (`REQ-SET-070.3`)*: Tapping this button SHALL invoke `onEditWorkout(workoutData.id)`.
  4. *Workout Popup Edit Trigger (`REQ-SET-070.4`)*: Tapping the workout header surface itself (`onClicked`) SHALL also invoke `onEditWorkout(workoutData.id)`.
  5. *Unified Action Button Ordering (`REQ-SET-070.5`)*: *Workout Popup (`WorkoutHeader`)*: The Edit Workout button SHALL be positioned on the **very right** of the action row.
  6. *Unified Action Button Ordering (`REQ-SET-070.6`)*: Contextual actions (e.g., `SwapHoriz` for cluster transfer in the cluster heatmap) SHALL be positioned to the left of the edit button.
  7. *Unified Action Button Ordering (`REQ-SET-070.7`)*: *Favorite Tracks Header (`ClusterSummaryHeader`)*: The action buttons in the top-end row of the Lieblingsstrecken header SHALL be positioned such that Edit Locations (`EditLocationAlt`) is on the left and Edit Name/Identity (`Icons.Default.Edit`) is on the **very right**.
  8. *Host Navigation & State Integration (`REQ-SET-070.8`)*: `WorkoutClustersFragment` and `WorkoutClusterHeatmapScreen`: Passing `onEditWorkout = { workoutId -> editedWorkoutId = workoutId }` SHALL display `EditWorkoutScreen`, returning cleanly to the cluster view upon dismissal via system back or top back arrow.
  9. *Host Navigation & State Integration (`REQ-SET-070.9`)*: `PeriodsFragment` and `PeriodMapScreen`: `PeriodsFragment` SHALL maintain state `editedWorkoutId: Long?` and conditionally display `EditWorkoutScreen`, returning cleanly to `PeriodMapScreen` upon dismissal and refreshing period summaries via `loadPeriods()`.
**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete viewing a workout popup in `PeriodMapScreen` or `WorkoutClusterHeatmapScreen`,
• *When* the popup is displayed,
• *Then* an edit icon button (`Icons.Default.Edit`) SHALL be visible on the very right of the workout header action row.
• *When* the athlete taps either the edit icon button or the workout header surface,
• *Then* `EditWorkoutScreen` SHALL be displayed for that workout.
• *When* the athlete saves or navigates back from `EditWorkoutScreen`,
• *Then* the screen SHALL return to the map view with the popup intact and updated workout data reflected.
• *Given* the Favorite Tracks detail screen (`WorkoutClusterHeatmapScreen`),
• *Then* `ClusterSummaryHeader` SHALL display `EditLocationAlt` on the left and `Icons.Default.Edit` on the very right.

**Invariants**: Existing export menus, deletion context menus, cluster transfer dialogs, and map drawing logic MUST NOT be altered or regressed.

### REQ-SET-071: Consistent Workout Click-to-Map Navigation & Dedicated Header Edit Action [Verified]
- **Tests**: `TST-SET-060`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSummary.kt`, `WorkoutHeader.kt`, `WorkoutSummaryCompact.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutList.kt`
- **Rationale**: The system SHALL navigate to the workout on map screen (`TrackOnMapScreen`) whenever an athlete clicks any primary content section of a workout summary card (`WorkoutSummary.kt`), while reserving the workout editor (`EditWorkoutScreen`) strictly for the dedicated edit action button.
- **Description**:
  1. *Click-to-Map Navigation for Workout Summary Body (`REQ-SET-071.1`)*: In `WorkoutSummary.kt`, tapping any of the following body areas SHALL navigate to `TrackOnMapScreen` via `onMapClick(workoutData)`: The workout header (`WorkoutHeader` surface via `onClicked = { onMapClick(workoutData) }`); The workout description (`WorkoutDescription`); The workout details/metrics section (`WorkoutDetails`); The workout extrema section (`WorkoutExtrema`); The map preview / elevation section (`WorkoutMediaSection`).
  2. *Dedicated Header Edit Button & Action Ordering (`REQ-SET-071.2`)*: `WorkoutHeader` SHALL render a dedicated edit icon button (`Icons.Default.Edit`, `32.dp`, primary tint) with localized content description `@string/edit_workout` when `onEditWorkout` is provided.
  3. *Dedicated Header Edit Button & Action Ordering (`REQ-SET-071.3`)*: In `WorkoutHeader`, the edit button SHALL be positioned to the left of the trailing 3-dots export dropdown button (`more_vert`) (after `actions()` and before `more_vert`).
  4. *Dedicated Header Edit Button & Action Ordering (`REQ-SET-071.4`)*: Tapping this dedicated edit button SHALL invoke `onEditWorkout()` to launch `EditWorkoutScreen`.
  5. *Preserved Exceptions (`REQ-SET-071.5`)*: *Cluster Button*: When a workout is associated with a cluster (`clusterId > 0`), tapping the cluster pill button in `WorkoutHeader` SHALL navigate directly to the linked cluster heatmap screen via `onClusterClick(clusterId)` without triggering map navigation or edit mode.
  6. *Preserved Exceptions (`REQ-SET-071.6`)*: *Export Status*: Tapping the `ExportStatus` component SHALL open its internal `ExportDetailsDialog` without triggering map navigation or edit mode.
  7. *Preserved Exceptions (`REQ-SET-071.7`)*: *Export Menu (3-dots)*: Tapping the 3-dots icon button SHALL open the export options dropdown menu without triggering map navigation or edit mode.
  8. *Compact Workout Summary Alignment (`REQ-SET-071.8`)*: In `WorkoutSummaryCompact.kt`, tapping the compact card continues to navigate to `TrackOnMapScreen` via `onMapClick(workoutData)`. An edit option SHALL be accessible via the long-press context menu or explicit action.
  9. *Map View Edit Trigger Navigation Precedence (`REQ-SET-071.9`)*: When viewing a workout on map in `TrackOnMapScreen` within `WorkoutSummariesTabbedFragment` or `WorkoutSummariesListFragment`, tapping the edit action button SHALL immediately launch `EditWorkoutScreen` without requiring back navigation.
  10. *Map View Edit Trigger Navigation Precedence (`REQ-SET-071.10`)*: Dismissing `EditWorkoutScreen` SHALL return directly to `TrackOnMapScreen`.
  11. *Map View Edit Trigger Navigation Precedence (`REQ-SET-071.11`)*: Subsequent back navigation from `TrackOnMapScreen` SHALL return cleanly to the workout list.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout displayed in `WorkoutSummariesTabbedFragment` or `WorkoutSummariesListFragment`,
• *When* the athlete taps the workout header title/surface, description, metrics details, extrema, or map preview,
• *Then* the system SHALL navigate directly to the detailed map screen (`TrackOnMapScreen`) for that workout.
• *When* the athlete taps the edit icon button (`Icons.Default.Edit`) situated before the 3-dots menu in the workout header,
• *Then* the system SHALL open `EditWorkoutScreen` for that workout.
• *Given* an athlete viewing `TrackOnMapScreen` in `WorkoutSummariesTabbedFragment` or `WorkoutSummariesListFragment`,
• *When* the athlete taps the edit icon button,
• *Then* the system SHALL immediately display `EditWorkoutScreen`, and dismissing the editor SHALL return directly to `TrackOnMapScreen`.
• *Given* a clustered workout,
• *When* the athlete taps the cluster button in the header,
• *Then* the system SHALL navigate directly to the cluster heatmap screen (`WorkoutClustersFragment`) for that cluster.
• *When* the athlete taps the export status badge,
• *Then* the system SHALL display `ExportDetailsDialog`.

**Invariants**: Backstack navigation returning from `TrackOnMapScreen` or `EditWorkoutScreen` MUST preserve list scroll position; cluster calculation and export processing MUST NOT be modified.

### REQ-SET-072: Edit Workout New Cluster Creation & Name Synchronization [Verified]
- **Tests**: `TST-SET-061`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`, `EditWorkoutClusterNamingHelper.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterComponents.kt`, `WorkoutRepository.kt`
- **Rationale**: The system SHALL ensure that creating a new cluster from within the Edit Workout dialog cleanly updates both the cluster assignment and the workout name in accordance with user intent.
- **Description**:
  1. *Dialog Pre-fill Ergonomics (`REQ-SET-072.1`)*: When opening the "Create New Route" section in `EditWorkoutClusterDialog`, the new route name field SHALL pre-fill with the base name stripped of any numerical counter suffix (`WorkoutClusterEngine.stripHitCount(initialWorkoutName)`).
  2. *Deterministic Database Synchronization (`REQ-SET-072.2`)*: `WorkoutClusterEngine.createNewClusterFromWorkout` SHALL invoke `assignClusterToWorkout` with `forceIdentity = true`, ensuring `WorkoutSummaries.WORKOUT_NAME` and `CLUSTER_ID` are updated in SQLite to the newly created cluster's identity unless `customWorkoutName` is supplied.
  3. *Manual Workout Name Sovereignty on New Cluster (`REQ-SET-072.3`)*: If the athlete has manually typed a custom workout name on `EditWorkoutScreen` (`userManuallyChangedWorkoutName == true`), `EditWorkoutViewModel.createNewCluster` SHALL preserve `workoutName` and keep `userManuallyChangedWorkoutName = true` while passing `customWorkoutName = workoutName` to `WorkoutRepository.createNewClusterFromWorkout`.
  4. *Database Reload Protection for Manual Names (`REQ-SET-072.4`)*: Passing `customWorkoutName` to `WorkoutRepository.createNewClusterFromWorkout` SHALL persist the athlete's custom `WORKOUT_NAME` in SQLite so background database reloads never overwrite it with the new cluster's name.
  5. *Automatic Cluster Name Adoption When Unmodified (`REQ-SET-072.5`)*: If `userManuallyChangedWorkoutName == false`, `EditWorkoutViewModel.createNewCluster` SHALL automatically update `workoutName` to the new cluster's formatted name (e.g. `"Neue Hausrunde"` without `#1` suffix per `REQ-SET-066`) and pass `customWorkoutName = null`.
  6. *Reactive UI State Consistency (`REQ-SET-072.6`)*: `EditWorkoutViewModel.createNewCluster` SHALL update `_workoutData` in memory synchronously so that `clusterName` (and `workoutName` when `userManuallyChangedWorkoutName == false`) immediately reflect the new route upon dialog dismissal.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-SET-072.3`–`.6` (*Edit Workout New Cluster Creation & Name Synchronization*).
2. *Historical Origin & Commit Trace*: `ATT-956` / `ATT-8328` (later overwritten by `ATT-7667` resetting `userManuallyChangedWorkoutName = false` and passing `customWorkoutName = null` in `EditWorkoutViewModel.createNewCluster`).
3. *Root Reason for Existing Formulation*: `REQ-SET-072.3`–`.4` originally specified preserving `userManuallyChangedWorkoutName == true` on `createNewCluster`, while `REQ-SET-072.2` documented `forceIdentity = true` in `WorkoutClusterEngine`.
4. *Preservation of Core Invariants*: Non-customized workouts still adopt the newly created cluster name in UI state and SQLite (`forceIdentity = true` with `customWorkoutName = null`), while `WorkoutClusterEngine.createNewClusterFromWorkout` honors non-null `customWorkoutName` in SQLite.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout matched to cluster `"Hausrunde #3"` where the user did not edit the workout name field,
• *When* the user creates a new cluster named `"Neue Runde"` from `EditWorkoutClusterDialog`,
• *Then* the workout name SHALL become `"Neue Runde"` and the Selected Route field SHALL display `"Neue Runde"` immediately on `EditWorkoutScreen` and in SQLite.
• *Given* a workout where the user manually typed `"My Special Ride"` on `EditWorkoutScreen`,
• *When* the user creates a new cluster named `"Sunday Loop"`,
• *Then* the workout name SHALL remain `"My Special Ride"` in UI state and SQLite/reload while the Selected Route field updates to `"Sunday Loop"`.

**Invariants**: Previous cluster hit count decrement and atomic new cluster creation MUST be preserved; existing non-customized cluster selection flows MUST NOT be altered.

### REQ-SET-041: Unified Spatial Markers [Verified]
- **Tests**: `TST-SET-031`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `InteractivePeriodMap.kt`, `TrackOnMapScreen.kt`, `RouteItem.kt`
- **Rationale**: All geographical views (Workout Clusters, Periods, Workout Details, and Routes) SHALL use standardized technical markers: Green start icons, Red stop icons, and Blue apex/distance icons. Icons SHALL use the unified `createSensorMarker` visual style.
- **Description**:
  1. *Standardized Geo-Marker Role & Color Mapping (`REQ-SET-041.1`)*: All geographical views (Workout Clusters, Periods, Workout Details, and Routes) SHALL use standardized technical markers: Green start icons, Red stop icons, and Blue apex/distance icons.
  2. *Unified Sensor Marker Visual Style (`REQ-SET-041.2`)*: Icons SHALL use the unified `createSensorMarker` visual style.

### REQ-SET-078: Historical Duration and Speed/Pace Trend Chart for Workout Clusters (Lieblingsstrecken) [Verified]
- **Tests**: `TST-SET-078`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterTrendChartCard.kt`, `WorkoutClusterTrendMath.kt`, `WorkoutClusterHeatmapScreen.kt`, `values*/strings.xml`
- **Rationale**: The system SHALL render a historical effort trend chart for Workout Clusters in `WorkoutClusterDetailDashboard` (`WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterTrendChartCard.kt`, `WorkoutClusterTrendMath.kt`), ordering member workouts chronologically, supporting dual metric modes (Duration vs Speed/Pace) with faster-is-higher vertical axis scaling, displaying cluster average reference line and PR highlight, providing interactive point touch selection with workout peek sheet launch, rendering explicit X/Y axis scale markers, clamping isolated outliers with Tukey fencing, and guaranteeing 9-language localization parity (ATT-4067, refined by ATT-4287).
- **Description**:
  1. *Chronological Effort Progression & Data Cleansing (`REQ-SET-078.1`)*: The system SHALL sort member workouts in ascending chronological order based on `startTimeS`.
  2. *Chronological Effort Progression & Data Cleansing (`REQ-SET-078.2`)*: Workouts with non-positive duration (`activeTimeSec <= 0`) or velocity (`avgSpeedMps <= 0.0`) SHALL be excluded from the trend plot.
  3. *Chronological Effort Progression & Data Cleansing (`REQ-SET-078.3`)*: When the count of valid member workouts is strictly less than 2 ($N < 2$), the progression chart card SHALL be hidden completely.
  4. *Chronological Effort Progression & Data Cleansing (`REQ-SET-078.4`)*: The analytics pane SHALL display Tab 1 directly without a trend tab option.
  5. *Chronological Effort Progression & Data Cleansing (`REQ-SET-078.5`)*: When $N \ge 2$, the progression chart card SHALL be displayed within Tab 2 (*Leistungsverlauf*) of `MapDetailLayout.analyticsContent`.
  6. *Sport-Aware Dual Metric Modes & Inverted Scaling (`REQ-SET-078.6`)*: The chart SHALL support toggling between Duration and Speed/Pace modes.
  7. *Sport-Aware Dual Metric Modes & Inverted Scaling (`REQ-SET-078.7`)*: In Duration mode, `activeTimeSec` SHALL be plotted with inverted vertical scaling such that faster (lower) durations are rendered higher on the canvas, preserving the "higher is better" invariant.
  8. *Sport-Aware Dual Metric Modes & Inverted Scaling (`REQ-SET-078.8`)*: In Speed/Pace mode, if the cluster sport is Running (`BSportType.RUN`), pace SHALL be plotted with inverted vertical scaling (faster/lower pace higher).
  9. *Sport-Aware Dual Metric Modes & Standard Speed Scaling (`REQ-SET-078.9`)*: For Cycling (`BSportType.BIKE`) and non-Running sport modes, workout cluster trend charts SHALL plot speed with standard ascending vertical scaling.
  10. *Sport-Aware Dual Metric Modes & Inverted Scaling (`REQ-SET-078.10`)*: Unit conversions and formatting SHALL delegate strictly to `TimeFormatter`, `SpeedFormatter`, and `PaceFormatter`.
  11. *Cluster Average Reference Line & Personal Best Highlight (`REQ-SET-078.11`)*: The chart SHALL draw a horizontal dashed reference line across the plot representing the cluster average value (duration, speed, or pace).
  12. *Cluster Average Reference Line & Personal Best Highlight (`REQ-SET-078.12`)*: The effort with the fastest time (minimum `activeTimeSec`) SHALL be decorated with a distinctive gold marker and PR badge.
  13. *Direct Touch Selection & Peek Launch (`REQ-SET-078.13`)*: Tapping a data point within 24dp hit radius SHALL select that effort, drawing an active indicator ring and directly dispatching `onSelectWorkout(hit.workoutId)` to launch the workout peek sheet.
  14. *Direct Touch Selection & Peek Launch (`REQ-SET-078.14`)*: The redundant selected-workout callout banner (`Surface` with date, duration, speed/pace, and arrow icon at the bottom of `WorkoutClusterTrendChartCard`) SHALL be removed, freeing ~50 dp of vertical space.
  15. *9-Language Localization Parity (`REQ-SET-078.15`)*: All new UI strings (`cluster_trend_title`, `cluster_trend_duration`, `cluster_trend_speed`, `cluster_trend_pace`, `cluster_trend_pr`, `cluster_trend_avg`, `cluster_trend_outlier`) SHALL exist across all 9 application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  16. *Outlier-Resilient Y-Axis Scaling & Tukey Fencing (`REQ-SET-078.16`)*: When valid workouts count $N \ge 4$, the vertical scale domain SHALL be calculated using statistical outlier fencing based on the Interquartile Range ($\text{IQR} = Q_3 - Q_1$).
  17. *Outlier-Resilient Y-Axis Scaling & Tukey Fencing (`REQ-SET-078.17`)*: The effective scale domain $[\text{scaleMin}, \text{scaleMax}]$ SHALL clamp against $[Q_1 - 1.5 \times \text{IQR}, Q_3 + 1.5 \times \text{IQR}]$ when $\text{IQR} > 0$.
  18. *Outlier-Resilient Y-Axis Scaling & Tukey Fencing (`REQ-SET-078.18`)*: Any effort falling outside $[\text{scaleMin}, \text{scaleMax}]$ SHALL be clamped to the canvas bounds ($\text{normY} = 0f$ or $1f$) and marked as an outlier (`isClampedOutlier = true`).
  19. *Outlier-Resilient Y-Axis Scaling & Tukey Fencing (`REQ-SET-078.19`)*: When $N < 4$ or $\text{IQR} == 0$, the chart SHALL fall back safely to raw $\min..\max$ scaling.
  20. *Explicit Y-Axis & X-Axis Scale Labels (`REQ-SET-078.20`)*: The progression chart SHALL render explicit scale markers: (a) Y-Axis Top Label displaying formatted value at $\text{normY} = 1.0f$ (fastest duration / fastest pace / highest speed); (b) Y-Axis Bottom Label displaying formatted value at $\text{normY} = 0.0f$ (slowest duration / slowest pace / lowest speed); (c) Y-Axis Average Label displaying formatted average with `Ø` / `cluster_trend_avg`; (d) X-Axis Chronological Boundary Labels displaying formatted short dates of earliest and latest workouts along the bottom axis baseline.
  21. *Density-Adaptive Point Sizing & Outlier Representation (`REQ-SET-078.21`)*: When $N > 20$, standard non-PR point radius SHALL dynamically reduce to compact size ($2\text{ dp}$ outer / $1\text{ dp}$ inner) to prevent visual collision.
  22. *Density-Adaptive Point Sizing & Outlier Representation (`REQ-SET-078.22`)*: PR efforts SHALL retain prominent gold highlighting ($6\text{ dp}$).
  23. *Density-Adaptive Point Sizing & Outlier Representation (`REQ-SET-078.23`)*: Selected effort SHALL retain prominent highlight ring ($5\text{ dp}$ inner / $9\text{ dp}$ halo).
  24. *Density-Adaptive Point Sizing & Outlier Representation (`REQ-SET-078.24`)*: Clamped outlier efforts SHALL be visually differentiated at the canvas boundary with an outlier glyph / ring styling.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-SET-078` (*Historical Duration and Speed/Pace Trend Chart for Workout Clusters*). Targets `WorkoutClusterTrendChartCard.kt`, `WorkoutClusterTrendMath.kt`, `WorkoutClusterHeatmapScreen.kt`, and `values*/strings.xml`.
2. *Historical Origin & Commit Trace*: Sprint `2026-42.10` under ticket `ATT-4067` (commit `feat(ATT-4067): Render historical duration and speed/pace trend chart for Workout Clusters (Lieblingsstrecken)`). Codified in `docs/design_guidelines.md` Section 2.6 (Rule 48).
3. *Root Reason for Existing Formulation*: `REQ-SET-078` established the basic progression trend card with dual metric modes and "faster-is-higher" coordinate inversion using naive linear scaling across raw min..max extrema without text scale markers. When an anomalous workout occurs (e.g. 115 min vs 35 min normal), naive linear min..max scaling compresses 90%+ of sessions into an unreadable 10% band at the top of the canvas, while the lack of scale labels prevents athletes from reading absolute performance levels or chronological timeline span.
4. *Preservation of Core Invariants*: The athletic "faster-is-higher" coordinate orientation (higher placement = superior athletic performance) remains strictly preserved. The minimum workout threshold ($N \ge 2$) for displaying the card remains strictly preserved. The Personal Best gold badge, dashed average line, and interactive tap-to-peek launch remain 100% preserved. Division-by-zero resilience is preserved. All changes comply with `docs/design_guidelines.md` Section 2.6 (Rule 48) and maintain 100% clean-room test pass rate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a Workout Cluster with $N \le 1$ matched workouts,
• *When* opening `WorkoutClusterHeatmapScreen.kt`,
• *Then* the trend chart card is hidden completely.
• *Given* a Workout Cluster with $N \ge 2$ matched workouts,
• *When* opening `WorkoutClusterHeatmapScreen.kt`,
• *Then* the progression chart is rendered with points sorted chronologically.
• *Given* Duration mode or Running Pace mode,
• *When* inspecting the chart canvas,
• *Then* faster efforts are rendered vertically higher than slower efforts.
• *Given* the chart canvas,
• *When* rendered,
• *Then* a horizontal dashed average line is displayed, explicit Y-axis top, bottom, and average labels are rendered, and X-axis start and end date labels are rendered along the baseline.
• *Given* a cluster with an extreme outlier workout ($N \ge 4$),
• *When* the chart is rendered,
• *Then* the Y-axis scale is clamped using Tukey's IQR fences, normal workouts span the vertical canvas height, and the outlier is pinned to the boundary with an outlier indicator.
• *Given* a cluster with $> 20$ workouts,
• *When* inspecting data points,
• *Then* point radii adaptively scale down to 2dp to eliminate crowding.
• *Given* a rendered chart on `WorkoutClusterHeatmapScreen`,
• *When* the user taps an effort point on the canvas within the hit radius,
• *Then* `selectWorkoutForPeek(hit.workoutId)` is dispatched immediately to open the workout peek sheet, and zero redundant callout banner is rendered below the chart.

**Invariants**: Cluster centroid arithmetic mean, route matching, athletic "faster-is-higher" orientation, 9-language localization parity, and 100% clean-room test pass rate.

### REQ-SET-081: Strict Preservation of Unclustered Status on Workout Edits & Explicit Cluster Management Gating [Verified]
- **Tests**: `TST-SET-081`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutRepository.kt`, `EditWorkoutViewModel.kt`, `WorkoutClusterEngine.kt`, `EditWorkoutClusteringTest.kt`
- **Rationale**: The system SHALL ensure that unclustered workouts ('Offen') strictly remain unclustered when saving metadata edits, and that cluster creation or assignment occurs exclusively through explicit user actions.
- **Description**:
  1. *Strict Preservation of Unclustered Status (`REQ-SET-081.1`)*: When saving workout metadata via `WorkoutRepository.saveWorkout(userEditedWorkout)`, if(or `clusterId == -1L`), the system SHALL bypass the route clustering learning loop entirely.
  2. *Strict Preservation of Unclustered Status (`REQ-SET-081.2`)*: The system SHALL NOT create a new `WorkoutCluster` or assign any cluster to an unclustered workout when the user edits workout properties (such as workout name, sport, equipment, notes, or flags).
  3. *Gating of Automatic Cluster Assignment (`REQ-SET-081.3`)*: `WorkoutRepository.saveWorkout()` SHALL NOT execute `engine.assignClusterToWorkout(...)` or override the user's cluster selection under any circumstances.
  4. *Gating of Automatic Cluster Assignment (`REQ-SET-081.4`)*: Creating a new cluster or associating a workout with an existing cluster SHALL occur exclusively through explicit user choices in `EditWorkoutClusterDialog` (`createNewCluster` or `applyClusterIdentity`).
  5. *Centroid and Sport Learning for Clustered Workouts (`REQ-SET-081.5`)*: If `userEditedWorkout.clusterId > 0` and the workout has valid spatial coordinates (`startLatLng`, `endLatLng`, `maxDisplacementLatLng`), `saveWorkout()` SHALL invoke `engine.learnFromWorkout(..., clusterIdOverride = userEditedWorkout.clusterId)` to update the existing cluster's running centroids, distance, and probable sport without mutating cluster assignment.
**Acceptance Criteria (Given-When-Then)**:
• *Given* an unclustered workout (`clusterId == -1L`, "Offen"),
• *When* the athlete edits the workout name to a custom title and saves the workout via `EditWorkoutScreen`,
• *Then* `WorkoutRepository.saveWorkout()` SHALL persist the name change without creating a new `WorkoutCluster` in SQLite and the workout SHALL remain unclustered (`clusterId == -1L`).
• *Given* a workout assigned to cluster A (`clusterId > 0`),
• *When* the athlete opens `EditWorkoutScreen`, selects "Offen" (`unassignCluster`), and saves the workout with a custom name,
• *Then* the workout SHALL strictly remain unclustered (`clusterId == -1L`) and no new cluster SHALL be created.
• *Given* a workout assigned to cluster A (`clusterId == 10L`),
• *When* the athlete edits the workout name or sport and saves without changing the cluster,
• *Then* `learnFromWorkout` SHALL update cluster 10's running centroids and sport, preserving `clusterId == 10L`.

**Invariants**: Explicit cluster creation and selection in `EditWorkoutClusterDialog` (`createNewCluster`, `applyClusterIdentity`, `unassignCluster`) remain fully functional; SQLite database schemas remain unchanged.

### REQ-SET-089: Workout Cluster Merge via Similarity-Ranked Target Selection & Confirmation [Verified]
- **Tests**: `TST-SET-089`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterComponents.kt`, `WorkoutClustersScreen.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterEngine.kt`, `WorkoutSummariesDatabaseManager.java`, `RoutesDatabaseManager.kt`
- **Rationale**: When duplicate Workout Clusters (*Lieblingsstrecken*) exist for the same route, deleting one cluster drops historical cluster association (`clusterId = -1L`). The system SHALL provide a long-press context menu action to merge source cluster `A` into target cluster `B`, ranking candidate clusters by spatial similarity score and requiring explicit confirmation before atomically reassigning all workouts and routes, updating `B`'s weighted centroid, and deleting `A` (ATT-5666, ATT-5824).
- **Description**:
  1. *Context Menu Action (`REQ-SET-089.1`)*: `ClusterItem` context menu SHALL include an action item *"Mit anderer Lieblingsstrecke zusammenführen…"* (`R.string.cluster_menu_merge`, icon `Icons.Default.CallMerge`) triggering `onMerge(cluster)`.
  2. *Similarity-Ranked Candidate Selection (`REQ-SET-089.2`)*: Target selection SHALL present candidates via `WorkoutClusterSelectionDialog` where candidates (`id != A.id`) are scored against cluster `A`'s spatial fingerprint via `WorkoutClusterEngine.scoreClusters(...)` and sorted ascending by score (lowest score = highest similarity at index 0).
  3. *Explicit Merge Confirmation Dialog & Two-Step Transition Independence (`REQ-SET-089.3`)*: Selecting a candidate cluster in `WorkoutClusterSelectionDialog` SHALL immediately trigger the confirmation `AlertDialog` (`cluster_merge_dialog_title`, `cluster_merge_dialog_message`) on the first selection attempt without requiring a second context menu invocation.
  4. *Explicit Merge Confirmation Dialog & Two-Step Transition Independence (`REQ-SET-089.4`)*: The confirmation dialog payload (`pendingMergePair`) SHALL remain decoupled from the selection bottom sheet dismissal lifecycle (Rule 77 / Design Guidelines §5.19), displaying source name `%1$s`, recording count `%2$d`, target name `%3$s`, confirmation action `cluster_merge_action`, and dismiss action `cancel`.
  5. *Transactional Database Reassignment & Centroid Synthesis (`REQ-SET-089.5`)*: Within an atomic database transaction, cluster consolidation SHALL reassign all workouts with `CLUSTER_ID = A.id` to `B.id` in `WorkoutSummaries.TABLE`; Reassign all routes with `COLUMN_CLUSTER_ID = A.id` to `B.id` in `RoutesDatabaseManager`; Recompute `B`'s weighted centroid: $$\text{coord}_{\text{new}} = \frac{\text{coord}_B \cdot N_B + \text{coord}_A \cdot N_A}{N_B + N_A}$$ with new hit count $N_B + N_A$, update spatial bounding box, merge polyline preview paths, and update probable sport type; Delete source cluster `A` from `WorkoutClusterDatabaseManager` and refresh `WorkoutClusterRepository` state flows.
  6. *9-Language Parity & Zero Emojis (`REQ-SET-089.6`)*: All new user-facing strings SHALL maintain 100% parity across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) with zero decorative inline emojis (`ATT-5400`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* two similar Workout Clusters `A` and `B` in the clusters list,
• *When* the athlete long-presses cluster `A` and selects *"Mit anderer Lieblingsstrecke zusammenführen…"*,
• *Then* `WorkoutClusterSelectionDialog` opens displaying candidate clusters with `B` ranked at the top.
• *Given* the athlete selects candidate cluster `B` in `WorkoutClusterSelectionDialog`,
• *When* the candidate row is tapped on the first attempt,
• *Then* `WorkoutClusterSelectionDialog` dismisses and the merge confirmation dialog appears immediately with source `A` and target `B` without requiring a second context menu interaction.
• *Given* the merge confirmation dialog with candidate `B`,
• *When* the athlete taps *"Zusammenführen"*,
• *Then* all workouts and routes of `A` are reassigned to `B`, `B`'s hit count and centroid reflect the combined data, cluster `A` is removed from the database and UI, `WorkoutClusterRepository` emits the updated state, and `pendingMergePair` is cleared.
• *Given* all 9 locale resource files,
• *When* `TranslationParityTest` executes,
• *Then* all merge string keys exist, match format specifiers (`%1$s`, `%2$d`, `%3$s`), and contain zero inline emojis.

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: Amends `REQ-SET-089` (`REQ-SET-089.3`), targeting `WorkoutClustersScreen.kt` and `WorkoutClusterComponents.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-45.10 (`ATT-5666`, commit `76a403d3`).
3. *Root Reason for Existing Formulation*: ATT-5666 modeled the transition using two separate mutable state variables (`clusterToMerge` and `mergeTargetCluster`), incorrectly assuming `onSelect` would transition states while `onDismiss` would execute only on explicit sheet dismissal. Because `WorkoutClusterSelectionDialog` calls `onSelect(cluster)` followed immediately by `onDismiss()`, `clusterToMerge` was cleared upon selection, suppressing the confirmation dialog until a second context menu tap restored `clusterToMerge`.
4. *Preservation of Core Invariants*: Decoupling selection sheet dismissal from confirmation dialog state via `pendingMergePair` ensures the confirmation dialog appears reliably on the first attempt; sheet dismissal without selection (`onDismiss` without `onSelect`) cleanly closes without triggering confirmation; backend transactional merge, centroid calculations, and 9-language localization remain 100% intact.

**Invariants**: Workouts not belonging to `A` or `B` MUST NOT be altered; SQLite transactional integrity; no duplicate routes; zero hardcoded strings.

### REQ-SET-095: Known Locations Merge with Hybrid Geofence Geometry & Cross-Database Reconciliation [Verified]
- **Tests**: `TST-SET-095`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `KnownLocationsScreen.kt`, `KnownLocationsViewModel.kt`, `KnownLocationsRepository.kt`, `KnownLocationsDatabaseManager.java`, `KnownLocationsGeometryMath.kt`
- **Rationale**: When GPS fix acquisition varies across workout sessions, multiple duplicate `KnownLocation` (*Lieblingsorte*) entries are created for semantically the same physical location. Simply deleting a duplicate location drops its geofence coverage, causing workouts and route clusters started there to lose their location association.
- **Description**:
  1. *Context Menu Action (`REQ-SET-095.1`)*: Each `KnownLocationCard` context menu SHALL include an action item *"Mit anderem Ort zusammenführen…"* (`R.string.known_locations_menu_merge`, icon `Icons.Default.CallMerge`) triggering candidate target selection for source location $S$.
  2. *Proximity Candidate Selection Dialog (`REQ-SET-095.2`)*: Target selection dialog SHALL present candidates ($T \ne S$) filtered strictly by geodetic center distance $d = \text{distanceBetween}(C_S, C_T) \le 2\,000\text{ m}$, sorted ascending by raw numeric distance primitive (`ATT-3324`), displaying the formatted distance label (`R.string.known_locations_merge_distance_away`).
  3. *Proximity Candidate Selection Dialog (`REQ-SET-095.3`)*: If no candidate locations exist within $2\,000\text{ m}$, a descriptive empty notice (`R.string.known_locations_merge_no_candidates`) SHALL be displayed.
  4. *Explicit Merge Confirmation Dialog & Radius Preview (`REQ-SET-095.4`)*: Selecting target $T$ SHALL display an explicit confirmation dialog (`ATT-3355`, `R.string.known_locations_merge_dialog_title`, `R.string.known_locations_merge_dialog_message`) displaying $S.\text{name}$, $T.\text{name}$, previewing the calculated hybrid geofence radius $r_{\text{new}}$, and displaying a pinned-target notice (`R.string.known_locations_merge_pinned_notice`) whenever $T$ has `isHome == true` or `isLocked == true`.
  5. *Hybrid Geofence Geometry Calculation (`REQ-SET-095.5`)*: Geofence merging SHALL compute consolidated bounds via *Pinned-Target Mode (when $T.\text{isHome} == \text{true}$ or $T.\text{isLocked} == \text{true}$)*: The target coordinate remains fixed ($C_{\text{new}} = C_T$) and the radius expands to fully enclose the source geofence: $$r_{\text{new}} = \max\left(r_T,\; \lceil d + r_S \rceil\right)$$; *Minimum Bounding Circle Mode (default when $T$ is neither home nor locked)*: If one circle already encloses the other ($d + r_S \le r_T$ or $d + r_T \le r_S$), the enclosing circle is adopted; otherwise, the center shifts along the geodesic from $C_T$ toward $C_S$ by $\frac{d + r_S - r_T}{2}$ and the radius is computed as: $$r_{\text{new}} = \left\lceil \frac{d + r_T + r_S}{2} \right\rceil$$.
  6. *Transactional Database Reassignment & State Reconciliation (`REQ-SET-095.6`)*: Inside an atomic SQLite transaction in `StartLocation2Altitude.db`, the repository SHALL update $T$ with new center $C_{\text{new}}$, radius $r_{\text{new}}$, consolidated `isHome = T.isHome || S.isHome`, and altitude: if $T.\text{isLocked}$, retain $T$'s altitude; else if $S.\text{isLocked}$, adopt $S$'s altitude and lock status; otherwise retain $T$'s altitude; Delete source location $S$ (`deleteId(S.id)`); Authoritatively recompute $T.\text{hitCount}$ via `reconcileHitCountsWithWorkoutSummaries` against all workout start locations falling within $(C_{\text{new}}, r_{\text{new}})$ without double-counting; Refresh `KnownLocationsRepository.loadLocations()` so active StateFlows, workout headers, and route clusters immediately reflect target $T$.
  7. *9-Language Parity & Zero Emojis (`REQ-SET-095.7`)*: All new user-facing strings SHALL maintain 100% parity across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) with zero decorative inline emojis (`ATT-5400`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* two unlocked, non-home locations $S$ and $T$ with $r_S = 200\text{ m}$, $r_T = 200\text{ m}$ at distance $d = 200\text{ m}$,
• *When* the user merges $S$ into $T$,
• *Then* $T$'s center shifts to the midpoint between $S$ and $T$, $T$'s radius becomes $300\text{ m}$, and $S$ is deleted.
• *Given* target location $T$ has `isHome = true` (or `isLocked = true`) with $r_T = 200\text{ m}$ and source $S$ ($r_S = 200\text{ m}$) is at distance $d = 150\text{ m}$,
• *When* $S$ is merged into $T$,
• *Then* $T$'s coordinate remains unchanged, $T$'s radius expands to $350\text{ m}$, and `isHome = true` is preserved.
• *Given* workouts and route clusters started within $S$ and $T$,
• *When* $S$ is merged into $T$,
• *Then* `target.hitCount` is authoritatively reconciled against `WorkoutSummaries`, and all affected workouts and `Lieblingsstrecken` immediately resolve to $T$.
• *Given* the user initiates a merge for location $S$,
• *When* candidate selection and confirmation dialogs are presented,
• *Then* only candidates within $2\,000\text{ m}$ are displayed (sorted ascending by raw distance) and the confirmation dialog previews the resulting radius $r_{\text{new}}$ before committing.

**Invariants**: Single-home exclusivity (`isHome`); user-locked altitude immutability; authoritative hit counts derived from actual workouts; strict raw numeric sorting (`ATT-3324`); explicit user confirmation (`ATT-3355`); thread confinement to `KnownLocationsDB-Thread`.

### REQ-SET-096: Workout Cluster Split via Polyline Sub-Corridor Detection & Interactive Map Preview [Verified]
- **Tests**: `TST-SET-096`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterHeatmapScreen.kt`, `WorkoutClusterSplitSheet.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterCorridorDetector.kt`, `WorkoutSummariesDatabaseManager.java`, `WorkoutClusterDatabaseManager.kt`
- **Rationale**: Large historical route clusters aggregate multiple distinct route variants sharing endpoints and total distance. Blending these variants distorts performance metrics (`Bestzeit`, `Ø Zeit`, `Ø Geschwindigkeit`) and trend analysis.
- **Description**:
  1. *Split Action Entry Point (`REQ-SET-096.1`)*: When viewing a cluster in `WorkoutClusterHeatmapScreen` with `hitCount >= 2`, the top header action row SHALL provide a `Split Cluster` button (`R.string.cluster_split_action`, `Icons.Default.CallSplit`, `contentDescription = R.string.cluster_split_action`).
  2. *Polyline Sub-Corridor Detection Algorithm (`REQ-SET-096.2`)*: For all member workouts having a valid `mapPolyline`, polyline sub-corridor detection SHALL decode track coordinates and sample each polyline at fractional distance stations $s \in \{0.15, 0.30, 0.50, 0.70, 0.85\}$ of total distance; For any pair of polylines $P_i, P_j$, compute corridor deviation as the maximum geodesic station distance: $$D(P_i, P_j) = \max_{k=1..5} \text{distanceBetween}(P_i(s_k), P_j(s_k))$$; Partition workouts into sub-corridor clusters using greedy medoid clustering against a corridor width threshold $W \in [250\text{ m}, 1500\text{ m}]$ (default $W = 500\text{ m}$).
  3. *Polyline Sub-Corridor Detection Algorithm (`REQ-SET-096.3`)*: The largest partition SHALL be designated Group 1 (Primary Cluster), and all other partitions sorted descending by member count as candidate split variants (Groups $2..N$).
  4. *Interactive Preview Sheet (`REQ-SET-096.4`)*: Tapping `Split Cluster` SHALL open `WorkoutClusterSplitSheet` (`AppModalBottomSheet`).
  5. *Interactive Preview Sheet (`REQ-SET-096.5`)*: The map behind the sheet SHALL render each detected corridor's member polylines in distinct palette colors (`TTColor.VariantPalette` / high-contrast distinct hues) matching the badge colors in the variant list.
  6. *Interactive Preview Sheet (`REQ-SET-096.6`)*: A Material 3 `Slider` SHALL allow live adjustment of corridor width threshold $W$ from $250\text{ m}$ to $1500\text{ m}$ in $50\text{ m}$ steps, dynamically recalculating the detected variant groups and updating map colors without blocking the UI thread.
  7. *Interactive Preview Sheet (`REQ-SET-096.7`)*: If only 1 group is detected at the current threshold, an informative notice (`R.string.cluster_split_no_variants`) SHALL be displayed and the split confirmation button disabled.
  8. *Variant List & Customization (`REQ-SET-096.8`)*: Group 1 SHALL be displayed as an unmodifiable primary row indicating it remains under the existing cluster name.
  9. *Variant List & Customization (`REQ-SET-096.9`)*: Each secondary variant (Groups $2..N$) SHALL display a checkbox (checked by default), a color indicator pill matching its map polyline color, workout count, average distance, and an editable `OutlinedTextField` for cluster name pre-filled with `findUniqueClusterName(baseName)`.
  10. *Variant List & Customization (`REQ-SET-096.10`)*: A checkbox option *"Workouts passend zur neuen Lieblingsstrecke umbenennen"* (`R.string.cluster_split_rename_workouts`, default `true`) SHALL allow athletes to automatically rename member workouts to match the new cluster name upon split.
  11. *Atomic Database Split & Reconciliation (`REQ-SET-096.11`)*: Upon confirming the split (`R.string.cluster_split_action_confirm`), `WorkoutClusterEngine.splitCluster(...)` SHALL execute inside an atomic SQLite transaction: for each selected variant group: insert a new `WorkoutCluster` with the customized name, probable sport ID, and weighted centroid (start, end, apex, distance, altitude extrema, bounds) calculated from its member workouts; Reassign corresponding workout rows in `WorkoutSummaries` to the new cluster ID (and update workout names if renaming is checked); Recalculate remaining weighted centroid, bounds, hit count, and preview paths for the primary cluster; Recalculate `WorkoutClusterStats` for all affected clusters; Refresh `WorkoutClusterRepository` state flows and UI map state, selecting the primary cluster without leaving broken or phantom tracks.
  12. *9-Language Parity & Zero Emojis (`REQ-SET-096.12`)*: All new user-facing strings SHALL maintain 100% parity across all 9 supported locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`) with zero decorative inline emojis (`ATT-5400`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout cluster with `hitCount >= 2` containing distinct route variants,
• *When* the user taps `Split Cluster` in `WorkoutClusterHeatmapScreen`,
• *Then* `WorkoutClusterSplitSheet` opens, displays a sensitivity slider defaulting to $500\text{ m}$, and colors variant polylines on the map according to their detected group.
• *Given* detected variants in `WorkoutClusterSplitSheet`,
• *When* the user drags the corridor slider from $500\text{ m}$ to $300\text{ m}$,
• *Then* sub-corridors are recalculated dynamically, splitting or merging variant groups and updating map colors immediately without blocking the UI.
• *Given* secondary variant groups in the split sheet,
• *When* the user edits a variant cluster name and leaves *"Workouts passend zur neuen Lieblingsstrecke umbenennen"* checked,
• *Then* the edited name is validated as non-blank and unique, and member workouts will be renamed upon split.
• *Given* the user confirms the split by tapping *"Aufteilen"*,
• *When* the atomic transaction completes,
• *Then* new `WorkoutCluster` records are inserted, member workouts in `WorkoutSummaries` are reassigned to their respective new clusters, original and new cluster centroids and `WorkoutClusterStats` are recalculated, and the map refreshes without phantom tracks.
• *Given* all 9 locale resource files,
• *When* `TranslationParityTest` executes,
• *Then* all split string keys exist, match format specifiers (`%1$s`, `%1$d`, `%2$s`, `%3$s`), and contain zero inline emojis.

**Invariants**: Workouts not belonging to the cluster MUST NOT be affected; primary cluster retains unselected variants; SQLite transactional atomicity; single-source-of-truth hit count reconciliation; 9-language localization parity.

### REQ-SET-097: Point-to-Point (A->B) Route Corridor Discrimination & Bipolar Product Apex [Verified]
- **Tests**: `TST-SET-097`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterEngine.kt`, `PostWorkoutFinalizer.kt`, `EditWorkoutViewModel.kt`, `WorkoutClusterRepository.kt`, `StreamSummaryCalculator.kt`, `TrackerService.java`, `WorkoutClusterCorridorDetector.kt`, `WorkoutRepository.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, `MapScreenWithTrack.kt`
- **Rationale**: On point-to-point (A -> B) routes (e.g. Sindelfingen -> Schönaich commutes), evaluating the spatial apex solely as the point of maximum distance from `start` causes the apex to collapse onto `end` ($apex \approx end$).
- **Description**:
  1. *Non-Degenerate Bipolar Product Apex Calculation (`REQ-SET-097.1`)*: For all point-to-point routes where $d(\text{start}, \text{end}) \ge 150\text{ m}$, `WorkoutClusterEngine.findApexFromPoints(start, points, end)` SHALL evaluate and maximize the bipolar distance product $P(p) = d(\text{start}, p) \times d(p, \text{end})$ across all track coordinates $p$; Because $P(p) = 0$ at both endpoints ($p = \text{start}$ and $p = \text{end}$), endpoint longitudinal overshoots are mathematically prevented from selection; On straight collinear routes, the bipolar product naturally peaks at the track midpoint ($D/2$), and on curved detours it peaks at the apex of greatest lateral deviation, anchoring `maxDispLat` and `maxDispLng` along the mid-corridor without secondary distance thresholds or collinear fallback passes.
  2. *Live Tracking Session Synchronization (`REQ-SET-097.2`)*: Upon live session completion, `TrackerService.java` SHALL pass `endPos` into `findApexFromPoints(startPos, points, endPos)` so that newly recorded point-to-point workouts persist the non-degenerate mid-corridor apex in `WorkoutSummaries.MAX_LINE_DISTANCE_LAT` and `LNG`.
  3. *Corridor-Aware Candidate Scoring & Disambiguation (`REQ-SET-097.3`)*: When candidate clusters share matching start and end locations ($s_1 \le 0.5$ and $s_2 \le 0.5$), and member preview polylines are available, `WorkoutClusterEngine.scoreClusters()` SHALL evaluate sampled corridor deviation against candidate cluster `previewPaths` using `WorkoutClusterCorridorDetector.samplePolylineStations()` ($s \in \{0.15, 0.30, 0.50, 0.70, 0.85\}$).
  4. *Corridor-Aware Candidate Scoring & Disambiguation (`REQ-SET-097.4`)*: Candidate clusters following the matching route corridor SHALL receive minimal corridor deviation penalty, reliably discriminating parallel or detour variants (including ~185 m mid-route detours with identical start/end/apex) between the same origin and destination.
  5. *Corridor-Aware Candidate Scoring & Disambiguation (`REQ-SET-097.5`)*: All scoring and learning callers (`PostWorkoutFinalizer`, `EditWorkoutViewModel.fetchClusterSuggestions()`, `WorkoutClusterRepository.getCandidateClustersForWorkout()`, `WorkoutClusterEngine.learnFromWorkout()`, and `WorkoutClusterEngine.migrateHistory()`) SHALL forward available `workoutPolyline` coordinates (`liveSession.sampledLatLngs` or safely decoded `mapPolyline` via `StreamSummaryCalculator.decodePolylineOrNull()`).
  6. *Corridor-Aware Candidate Scoring & Disambiguation (`REQ-SET-097.6`)*: `PostWorkoutFinalizer` SHALL pass `TrainingApplication.getClusterScoreThreshold().toDouble()` as `scoreThreshold` rather than a hardcoded `1.2` constant.
  7. *Loop-Route Backward Compatibility (`REQ-SET-097.7`)*: For all closed-loop courses where $d(\text{start}, \text{end}) < 150\text{ m}$, the system SHALL evaluate displacement from `start` alone, preserving legacy apex coordinates, similarity calculations, and cluster matching behavior 1:1.
  8. *Differentiated Map Marker Labeling for Point-to-Point Routes (`REQ-SET-097.8`)*: For all point-to-point routes where $d(\text{start}, \text{end}) \ge 150\text{ m}$ (or `isPointToPoint == true`), the map marker title for the apex coordinate (`ClusterMarkerType.DISTANCE` / `ic_distance`) SHALL be labeled `R.string.route_apex` ("Scheitelpunkt" in German, "Apex" across all 9 localized languages).
  9. *Differentiated Map Marker Labeling for Point-to-Point Routes (`REQ-SET-097.9`)*: For closed-loop routes where $d(\text{start}, \text{end}) < 150\text{ m}$, the marker title SHALL retain `R.string.max_line_distance` ("weiteste Entfernung" in German, "furthest away" in English) representing the physical turnaround point furthest from the origin.
  10. *Differentiated Map Marker Labeling for Point-to-Point Routes (`REQ-SET-097.10`)*: This dynamic differentiation SHALL apply across `WorkoutRepository.getMapMarkerList`, `WorkoutClustersViewModel`, `WorkoutClusterHeatmapScreen`, and `MapScreenWithTrack`.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-SET-097` targeting `WorkoutClusterEngine.kt`, `WorkoutRepository.kt`, `WorkoutClustersViewModel.kt`, `WorkoutClusterHeatmapScreen.kt`, and `MapScreenWithTrack.kt`.
2. *Historical Origin & Commit Trace*: Commit `23f048e4` (ATT-6686: Use bipolar product in `findApexFromPoints`) and ATT-5899.
3. *Root Reason for Existing Formulation*: The apex marker title was historically hardcoded to `R.string.max_line_distance` ("weiteste Entfernung" / "furthest away") assuming loop routes. In ATT-6686, the bipolar product optimization shifted the apex coordinate on point-to-point routes to the midpoint / detour peak, making "weiteste Entfernung" factually incorrect since destination is furthest away.
4. *Preservation of Core Invariants*: Closed loops ($d(\text{start}, \text{end}) < 150\text{ m}$) remain labeled "weiteste Entfernung" / "furthest away" 100% preserving historical behavior. Underlying telemetry database tables and sensor types are strictly unchanged.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an A -> B point-to-point route with $d(\text{start}, \text{end}) \ge 150\text{ m}$ and a lateral corridor deflection,
• *When* `findApexFromPoints(start, points, end)` is invoked,
• *Then* the selected apex coordinate maximizes $d(\text{start}, P) \times d(P, \text{end})$ along the mid-corridor and does NOT collapse onto `end` or start/end overshoots.
• *Given* a substantially straight A -> B route,
• *When* `findApexFromPoints(start, points, end)` is invoked,
• *Then* the selected apex coordinate peaks at the midpoint of the track ($D/2$).
• *Given* two parallel candidate clusters between Sindelfingen and Schönaich separated laterally by > 500 m,
• *When* a new workout along the eastern forest corridor is scored,
• *Then* `WorkoutClusterEngine.scoreClusters()` evaluates polyline corridor deviation and ranks the eastern corridor cluster first.
• *Given* a closed-loop workout where $d(\text{start}, \text{end}) < 150\text{ m}$,
• *When* `findApexFromPoints(start, points, end)` is invoked,
• *Then* the apex coordinate is identical to legacy $\max d(\text{start}, P)$ calculation.
• *Given* an A -> B point-to-point route with $d(\text{start}, \text{end}) \ge 150\text{ m}$,
• *When* the map markers are generated or rendered on the map,
• *Then* the apex marker title SHALL be `route_apex` ("Scheitelpunkt" in German, "Apex" across all 9 localized languages).
• *Given* a closed-loop route with $d(\text{start}, \text{end}) < 150\text{ m}$,
• *When* the map markers are generated or rendered on the map,
• *Then* the apex marker title SHALL be `max_line_distance` ("weiteste Entfernung" / "furthest away").

**Invariants**: Closed-loop apex and similarity calculations MUST remain identical; thread safety under `clusterLock`; zero regressions on existing cluster test suites.

### REQ-SET-139: Authoritative Workout Cluster Centroid & `preview_paths` Reconciliation on Reassignment, Deletion & Self-Healing (`ATT-9789`) [Verified]
- **Tests**: `TST-SET-139`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClusterReconciler.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `WorkoutRepository.kt`, `MainActivityWithNavigation.kt`
- **Rationale**: Manual cluster reassignment via Edit Workout (`assignClusterToWorkout`), cross-cluster moves onclusters (`moveWorkoutToCluster`), unassignment (`unassignClusterFromWorkout`), and workout deletion (`onWorkoutDeleted`) previously skipped or used non-invertible incremental subtraction (`withRemovedWorkout`), leaving former cluster centroids and `preview_paths` permanently poisoned by misclassified workouts and creating a self-reinforcing misclassification loop (`ATT-9789`, refining `REQ-SET-037`, `REQ-SET-059`, `REQ-SET-062`, `REQ-SET-063`, `REQ-SET-065`).
- **Description**:
  1. *Authoritative Source & Target Reconciliation on Reassignment (`REQ-SET-139.1`)*: When `WorkoutClusterEngine.assignClusterToWorkout()` or `moveWorkoutToCluster()` reassigns a workout from `previousClusterId > 0L` to `newClusterId != previousClusterId` (including `hitCount == 1`, `createNewClusterFromWorkout()` move-outs, and indoor/non-GPS workouts), the engine SHALL update `WorkoutSummaries.clusterId` first and then via `WorkoutClusterReconciler` authoritatively recompute the source cluster's `startLat/Lng`, `endLat/Lng`, `maxDispLat/Lng` (by `spatialCount`), `refDistance` (chronological replay of `WorkoutClusterSimilarityMath.computeUpdatedRefDistance`, preserving `cluster.refDistance` when `distancesDesc` is empty), `minAltLat/Lng` (independent `minAltCount`, `null` if `0`), `maxAltLat/Lng` (independent `maxAltCount`, `null` if `0`), spatial bounds (`minLat..maxLng`), majority `probableSportId`/`bSportType` (filtering `sportId > 0L`), `previewPaths` (up to 5 most recent distinct non-empty surviving polylines), and `hitCount = if (M == 0) 0 else maxOf(M, H - removedCount)` (preserving `ATT-296` retention-pruned lifetime hit counts).
  2. *Authoritative Source & Target Reconciliation on Reassignment (`REQ-SET-139.2`)*: For target cluster (`newHitCount = maxOf(M, H + 1)`), when `M > H` it SHALL recompute authoritatively from surviving members.
  3. *Authoritative Source & Target Reconciliation on Reassignment (`REQ-SET-139.3`)*: When `M <= H` (`ATT-296`/`TST-SET-026`) it SHALL apply `withAddedWorkout` and prepend distinct polyline capped at 5, invalidating `previewStationCache` for both clusters.
  4. *Authoritative Source & Target Reconciliation on Reassignment (`REQ-SET-139.4`)*: `WorkoutRepository.assignClusterToWorkout()` and `createNewClusterFromWorkout()` overloads SHALL refresh `WorkoutClusterRepository` post-commit.
  5. *Authoritative Reconciliation on Unassignment, Deletion, Sport Change, Split & Idempotent Live Finish (`REQ-SET-139.5`)*: `unassignClusterFromWorkout()`, `onWorkoutDeleted()`, `onWorkoutSportChanged()` (with `preserveLifetimeHitCount = true, removedCount = 0` so sport edits update `probableSportId`/`bSportType` without inflating `hitCount` or drifting centroids), and `splitCluster()` primary-cluster reconciliation SHALL delegate to `WorkoutClusterReconciler.recomputeClusterFromMembers()`, stripping phantom `previewPaths` and setting `hitCount = 0` + `previewPaths = emptyList()` without auto-deleting the cluster row when `M == 0 && realCount == 0` (`REQ-SET-037`/`REQ-SET-062`; preserving existing state when `M == 0 && realCount > 0`).
  6. *Authoritative Reconciliation on Unassignment, Deletion, Sport Change, Split & Idempotent Live Finish (`REQ-SET-139.6`)*: `WorkoutClusterEngine` SHALL track recent `(workoutId -> clusterId)` target updates (entries under `clusterLock`) so `onWorkoutFinished()` is a strict no-op after low-confidence `assignClusterToWorkout()`, while on high-confidence `PostWorkoutFinalizer` (`updateWorkoutClusterId`) it authoritatively recomputes normal clusters (`M > H`) AND updates `withAddedWorkout` + `hitCount = H + 1` + prepended polyline on `ATT-296` retention-pruned clusters (`M in 1..H`, e.g., `63 -> 64`).
  7. *One-Time Mutex-Serialized Self-Healing Migration on Startup & Refresh (`REQ-SET-139.7`)*: `WorkoutClusterRepository` SHALL expose `triggerDriftedClusterHealIfPending(): Job` (on `repositoryScope` + `ioDispatcher`, surviving Activity destruction) and `suspend fun healDriftedClustersIfPending(): Int` serialized by `centroidRepairMutex = Mutex()` and guarded by `SP_KEY_LAST_CENTROID_PREVIEW_REPAIR = "last_cluster_centroid_preview_repair_v1"` (`v1`), invoked on app startup (`MainActivityWithNavigation`) and as Step `0.15` in `refreshClusters()` (awaiting in-flight startup heal before publishing).
  8. *One-Time Mutex-Serialized Self-Healing Migration on Startup & Refresh (`REQ-SET-139.8`)*: `healAllClusterCentroidsAndPreviews()` SHALL read/compute from `WorkoutSummaries.db` under `clusterLock` first and then open `clusterRepo.runInTransaction` strictly for writing modified `RouteClusters.db` rows (preserving `ATT-296` `hitCount = maxOf(H, M)` when `M > 0`, `0` + `emptyList()` when `M == 0`), persist `v1` strictly on clean completion, and publish healed `_allClusters` + increment `clusterStateVersion` under `statePublishLock`.
  9. *Architecture, Module Boundaries & ABI Integrity (`REQ-SET-139.9`)*: `WorkoutClusterReconciler.kt` SHALL reside in `database/` with zero `.ui.*` imports, preserve `WorkoutCluster.withRemovedWorkout()` ABI, leave `RouteClusters.db` (`v11`) and `WorkoutSummaries.db` (`v33`) schemas unchanged, and introduce `0` new Detekt findings.
- **Localization Parity**: `N/A - 0 string changes`
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Net-new `REQ-SET-139` refining `REQ-SET-037`, `REQ-SET-059`, `REQ-SET-062`, `REQ-SET-063`, and `REQ-SET-065` across `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, and `WorkoutRepository.kt`.
  2. *Historical Origin & Commit Trace*: `ATT-318` (`REQ-SET-037`/`REQ-SET-059`), `ATT-296`/`ATT-392` (`REQ-SET-062`), `ATT-528` (`REQ-SET-063`), `ATT-9791` (`REQ-SET-065` EWMA `refDistance`), `ATT-9607` (`REQ-DAT-049.3`).
  3. *Root Reason for Existing Formulation*: Early cluster edits used O(1) incremental arithmetic (`withAddedWorkout`/`withRemovedWorkout`) to avoid DB scans and preserved `hitCount` on `ATT-296` retention pruning; however, `assignClusterToWorkout` never reversed centroids or stripped `previewPaths`, `moveWorkoutToCluster` skipped `hitCount <= 1`, and EWMA `refDistance` is non-invertible.
  4. *Preservation of Core Invariants*: Zero-member clusters are NOT auto-deleted on reassignment/deletion (`REQ-SET-037`/`REQ-SET-062`), `ATT-296` lifetime `hitCount` is preserved during migration, `ATT-9791` chronological EWMA `refDistance` and `TST-SET-026` 5-preview cap are preserved, and `WorkoutCluster.withRemovedWorkout()` ABI stays intact.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a 1-hit or multi-hit cluster poisoned by a misclassified workout, *When* the workout is reassigned to another cluster via Edit Workout (`assignClusterToWorkout`), `moveWorkoutToCluster`, or `createNewClusterFromWorkout`, *Then* the source cluster restores exact centroid, altitude extrema, bounds, sport, and surviving `previewPaths` (zero phantom polylines) and the target cluster incorporates the workout.
• *Given* a workout unassigned via `unassignClusterFromWorkout` or deleted via `onWorkoutDeleted`, *When* reconciliation finishes, *Then* the former cluster reflects strictly surviving members (or `hitCount = 0`, `previewPaths = emptyList()`, row preserved when empty).
• *Given* an existing DB with drifted cluster centroids and stale `previewPaths`, *When* app startup or `refreshClusters()` executes `healDriftedClustersIfPending()`, *Then* drifted rows are repaired once inside a transaction and `SP_KEY_LAST_CENTROID_PREVIEW_REPAIR = 1` prevents redundant re-runs.

**Invariants**: `WorkoutClusterEngine.kt <= 1,635` LoC (`0` `.ui.*` imports); `WorkoutRepository.kt <= 5,117` LoC; `RouteClusters.db` v11 & `WorkoutSummaries.db` v33 unchanged; `0` `strings*.xml` edits; `0` Main-thread SQLite I/O.

## 5. Polar Sensors, BLE Hardware Integration & Running Dynamics

### REQ-SET-099: Paired BLE Peripheral Scan-Assisted Connection & Public/Random MAC Address Classification [Verified]
- **Tests**: `TST-SET-099`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MyBTLEDevice.java`, `MyBTLEDeviceAddressAndSearchTest.kt`
- **Rationale**: Per Bluetooth Core Specification Vol 6 Part B §1.3 & §2.3, BLE address type (`Public` vs `Random`) is transmitted out-of-band in the 1-bit `TxAdd` link layer header flag rather than encoded in the MAC address string. The bitwise check `(firstOctet & 0xC0) == 0xC0` misclassifies 25% of IEEE Public MAC-48 addresses (OUI `0xC0..0xFC`, e.g.
- **Description**:
  1. *Authoritative Scan-Resolved GATT Connection (`REQ-SET-099.1`)*: When `MyBTLEDevice.startSearching()` initiates search, if `startScanAssistance(btAdapter)` successfully starts scanning (`mIsScanning == true`), the system SHALL defer direct `connectGatt` and allow `onScanResult()` to establish connection via `result.getDevice().connectGatt(mContext, false, mGattCallback, BluetoothDevice.TRANSPORT_LE)` using the hardware-verified `BluetoothDevice` handle.
  2. *Authoritative Scan-Resolved GATT Connection (`REQ-SET-099.2`)*: If scan assistance cannot be started (e.g. missing `BLUETOOTH_SCAN` permission), the system SHALL fall back to direct `connectGatt(...)`.
  3. *Scan Discovery GATT Handoff & Stale Guard (`REQ-SET-099.3`)*: When `mScanCallback.onScanResult()` discovers a `ScanResult` matching `mAddress` while `mState == State.SEARCHING`, the system SHALL connect using `result.getDevice().connectGatt(...)`.
  4. *Scan Discovery GATT Handoff & Stale Guard (`REQ-SET-099.4`)*: If a speculative or fallback `mBluetoothGatt` handle already exists, it SHALL be cleanly closed prior to connecting the new handle.
  5. *Scan Discovery GATT Handoff & Stale Guard (`REQ-SET-099.5`)*: `mGattCallback.onConnectionStateChange()` SHALL verify instance identity (`if (gatt != mBluetoothGatt) return;`) to ensure closing a superseded speculative GATT instance cannot clobber the active connection or trigger premature disconnection teardown.
  6. *Public and Random Address Connection Interoperability (`REQ-SET-099.6`)*: The connection pipeline SHALL establish reliable GATT connection for both Public IEEE MAC addresses with OUI in `0xC0..0xFC` (e.g. `D0:C6:37:33:67:AA`) and Random Static MAC addresses (e.g. `C6:CC:E3:F5:F0:37`, `E8:4D:74:07:F4:DD`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* an unbonded paired BLE peripheral advertising with a Public IEEE MAC address whose first octet is in `0xC0..0xFC` (e.g. `D0:C6:37:33:67:AA`),
• *When* `startSearching()` is invoked with granted scan permissions,
• *Then* scan assistance discovers the advertisement and connects using `result.getDevice().connectGatt(...)` without timing out on a misclassified `[random]` filter.
• *Given* an unbonded paired BLE peripheral with a Random Static MAC address (e.g. `C6:CC:E3:F5:F0:37`),
• *When* `startSearching()` is invoked with granted scan permissions,
• *Then* scan assistance discovers the advertisement and establishes connection via `result.getDevice().connectGatt(...)`.
• *Given* an active search where a speculative `mBluetoothGatt` is open when `onScanResult()` matches `mAddress`,
• *When* `onScanResult()` executes,
• *Then* the speculative GATT instance is cleanly closed and replaced by `result.getDevice().connectGatt(...)`, and disconnection callbacks from the superseded instance are ignored.

**Invariants**: Sensor data streaming, configurable search timeout, and scan lifecycle teardown (disconnect, search timeout, and shutdown) remain strictly preserved; zero regression in BLE reconnection backoff.

### REQ-SET-104: Polar H10 Internal RR Recording & GATT Arbitration [Verified]
- **Tests**: `TST-SET-106`, `TST-CON-049`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `app/build.gradle`, `AndroidManifest.xml`, `DevicesDatabaseManager.java`, `DeviceData.kt`, `DeviceUiUpdatePayload.kt`, `EditDeviceDialog.kt`, `EditDeviceViewModel.kt`, `PolarH10OfflineController.kt`, `TrackerService.java`
- **Rationale**: Athletes using Polar H10 chest straps lose heart rate and beat-to-beat RR interval telemetry during activities like swimming or when separated from their smartphone. While the Polar H10 features internal flash memory capable of recording an entire session via Polar PFTP GATT protocol, starting and managing internal recording requires proper clock synchronization, clearing existing exercises, and careful GATT arbitration with standard 0x180D BLE streaming without breaking backwards compatibility on Android 8–12 (`minSdkVersion 26`).
- **Description**:
  1. *Polar BLE SDK Integration & Manifest Override (`REQ-SET-104.1`)*: The project SHALL integrate `com.github.polarofficial:polar-ble-sdk:8.6.0` using `<uses-sdk tools:overrideLibrary="com.polar.sdk, com.polar.androidcommunications"/>` in `app/src/main/AndroidManifest.xml` to reconcile the SDK's higher `minSdkVersion` requirement with the app's global `minSdkVersion 26` baseline.
  2. *Polar BLE SDK Integration & Manifest Override (`REQ-SET-104.2`)*: All runtime invocations of Polar BLE SDK APIs SHALL be guarded behind `@RequiresApi(Build.VERSION_CODES.TIRAMISU)` / `Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU` (API 33) runtime checks, falling back safely on earlier Android releases.
  3. *Database Persistence & Migration Parity (`REQ-SET-104.3`)*: `DevicesDatabaseManager` SQLite database schema SHALL be upgraded from `DB_VERSION = 12` to `DB_VERSION = 13` by adding column `polarH10OfflineRecording int DEFAULT 1` to table `devices`.
  4. *Database Persistence & Migration Parity (`REQ-SET-104.4`)*: Both `onCreate()` and `onUpgrade()` migration paths SHALL maintain identical column definitions and default constraints.
  5. *Device Configuration UI & 9-Locale Parity (`REQ-SET-104.5`)*: In `EditDeviceDialog.kt` and `EditDeviceViewModel.kt`, the system SHALL display a dedicated "Polar H10 Backup Recording" switch item strictly when the inspected device is a Polar H10 heart rate strap (`deviceType == DeviceType.HRM` and name starts with `"Polar H10"` or manufacturer is Polar).
  6. *Device Configuration UI & 9-Locale Parity (`REQ-SET-104.6`)*: Toggling the switch SHALL immediately persist the setting in `DevicesDatabaseManager`.
  7. *Device Configuration UI & 9-Locale Parity (`REQ-SET-104.7`)*: All UI labels and descriptions SHALL be fully localized across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  8. *GATT Arbitration & Arming Lifecycle (`REQ-SET-104.8`)*: When a workout begins (`TrackerService.onStartCommand`), if a paired Polar H10 device has backup recording enabled, `PolarH10OfflineController` SHALL asynchronously connect via Polar BLE SDK, synchronize device time (`setLocalTime`), query/remove any stale existing exercise session, and start internal recording of `SampleType.RR`.
  9. *GATT Arbitration & Arming Lifecycle (`REQ-SET-104.9`)*: The controller SHALL arbitrate GATT access with `MyBTLEDevice`/`BTLEHeartRateDevice` to prevent concurrent GATT connection collisions on the same peripheral MAC address.
  10. *GATT Arbitration & Arming Lifecycle (`REQ-SET-104.10`)*: *Fringe-Flap Invariant*: The internal recording session SHALL be armed strictly once at workout start.
  11. *GATT Arbitration & Arming Lifecycle (`REQ-SET-104.11`)*: The system SHALL NOT re-arm, restart, or truncate ongoing recording if BLE connection is dropped and re-established mid-workout.
  12. *Polar SDK Attribution & License Notice (`REQ-SET-104.12`)*: In compliance with Polar BLE SDK License and GPLv3 Section 7, the application SHALL document the Polar BLE SDK third-party license notice and linking attribution in project legal/license documentation (`LICENSE`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* an Android 8.0–12L device (`SDK_INT < 33`),
• *When* the app launches and connects to a Polar H10 sensor,
• *Then* the app functions normally without `ClassNotFoundException` or `NoClassDefFoundError`, streaming live HR/RR data via standard 0x180D BLE GATT.
• *Given* an Android 13+ device (`SDK_INT >= 33`) with a paired Polar H10 where backup recording is enabled,
• *When* tracking starts in `TrackerService`,
• *Then* `PolarH10OfflineController` synchronizes device time, clears stale exercises, and starts internal RR recording asynchronously without blocking foreground service startup.
• *Given* an active workout with internal recording armed,
• *When* the user swims away from phone causing BLE disconnection and later reconnects,
• *Then* standard 0x180D streaming resumes and the active internal recording session continues undisturbed without re-arming.
• *Given* a fresh install or an upgrade from DB version 12,
• *Then* `DevicesDatabaseManager` initializes or upgrades cleanly to version 13 with `polar_h10_offline_recording` defaulting to 0 (`false`).

**Invariants**: Standard 0x180D GATT heart rate and RR streaming in `BTLEHeartRateDevice` is never regressed; workout start is non-blocking even if the sensor is unreachable; full database migration parity between `onCreate` and `onUpgrade`.

### REQ-SET-105: Polar H10 Offline HR/RR Workout Stop Backfill & Export Gating [Verified]
- **Tests**: `TST-SET-107`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarH10OfflineController.kt`, `TrackerService.java`, `WorkoutSamplesDatabaseManager.java`, `WorkoutRrDatabaseManager.kt`, `HrvPostWorkoutRecomputer.kt`, `ExportManager.java`
- **Rationale**: When endurance athletes record swimming sessions or experience mid-workout radio dropouts with an armed Polar H10, `TrackerService.endWorkout()` must retrieve the internal flash session via Polar PFTP protocol before triggering automated file serialization or cloud synchronization. Without gating, `ExportManager` publishes incomplete telemetry files lacking heart rate and HRV metrics.
- **Description**:
  1. *Zero-Gap Fast Path Evaluation (`REQ-SET-105.1`)*: Upon `TrackerService.endWorkout()`, if Polar H10 internal recording was armed (`isRecordingArmed == true`), the system SHALL first evaluate live telemetry continuity in `WorkoutSamples.db` and `WorkoutRr.db`.
  2. *Zero-Gap Fast Path Evaluation (`REQ-SET-105.2`)*: If live BLE 0x180D reception was 100% continuous (`count(HR) == totalActiveSeconds` and zero `ARTIFACT_GAP`), the system SHALL bypass the slow multi-second PFTP transfer, immediately issue `stopRecording()` and `removeExercise()`, and release downstream exports without delay.
  3. *Asynchronous Fetch, GATT Handoff & Foreground Progress Notification (`REQ-SET-105.3`)*: When gaps exist, `PolarH10OfflineController.stopAndBackfillWorkout()` SHALL pause `MyBTLEDevice` GATT operations, establish PFTP connection to the strap, and retrieve recorded RR intervals via `fetchExercise()`.
  4. *Asynchronous Fetch, GATT Handoff & Foreground Progress Notification (`REQ-SET-105.4`)*: A foreground notification ("Syncing HR/HRV from Polar H10..." / "Synchronisiere HF/HRV von Polar H10...") SHALL be displayed during download with 100% 9-language localization parity across all supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
  5. *Asynchronous Fetch, GATT Handoff & Foreground Progress Notification (`REQ-SET-105.5`)*: The fetch pipeline SHALL be bounded by a 30-second timeout (`withTimeoutOrNull(30_000L)`).
  6. *Asynchronous Fetch, GATT Handoff & Foreground Progress Notification (`REQ-SET-105.6`)*: If the strap is out of range, dead, or times out, the system SHALL log a warning, resume GATT, and proceed gracefully with existing live data without service crash.
  7. *Timestamp Alignment & Idempotent Gap-Only SQLite Backfill (`REQ-SET-105.7`)*: Retrieved RR intervals SHALL be anchored to the exercise start timestamp established at workout start (`setLocalTime`).
  8. *Timestamp Alignment & Idempotent Gap-Only SQLite Backfill (`REQ-SET-105.8`)*: Missing 1-Hz HR samples (`round(60000.0 / rrMs)`) SHALL be inserted strictly into empty seconds in `WorkoutSamples.db` without overwriting or duplicating existing live samples.
  9. *Timestamp Alignment & Idempotent Gap-Only SQLite Backfill (`REQ-SET-105.9`)*: Beat-to-beat RR intervals SHALL be inserted into `WorkoutRr.db`, closing matching `ARTIFACT_GAP` intervals.
  10. *Post-Backfill Recomputation & Transactional Slot Cleanup (`REQ-SET-105.10`)*: Upon successful SQLite backfill commit, the system SHALL invoke `HrvPostWorkoutRecomputer.recomputeWorkoutBlocking(workoutId)` to recalculate centered rMSSD, SDNN, DFA a1, and Autonomic Durability, and update `WorkoutSummaries.db` HR/HRV averages, maxima, and HR zone distributions.
  11. *Post-Backfill Recomputation & Transactional Slot Cleanup (`REQ-SET-105.11`)*: The stored exercise on the Polar H10 strap SHALL be deleted via `removeExercise()` strictly after SQLite backfill and recomputation commit successfully.
  12. *Export Pipeline Gating (`REQ-SET-105.12`)*: Downstream export triggers (`ExportManager.workoutFinished()`, FIT/TCX/GPX/CSV file generation, and Strava / Health Connect / Dropbox sync) SHALL be held in `TrackerService.endWorkout()` until backfill and summary recomputation finish (or until timeout fallback expires), ensuring all exported files and cloud syncs contain complete HR and HRV metrics.
- **Status**: Verified (ATT-7918)
**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete finishes a 30-minute pool swim with phone left in the locker and strap within BLE range upon return,
• *When* the athlete taps Stop in `TrackerService`,
• *Then* the stored RR exercise is fetched from the H10, missing 1-Hz HR rows in `WorkoutSamples.db` and beat rows in `WorkoutRr.db` are inserted, `HrvPostWorkoutRecomputer` updates `WorkoutSummaries.db` extrema, and `removeExercise()` cleans up the strap.
• *Given* automated exports (FIT, TCX, Strava, Health Connect) are enabled on a workout with Polar H10 gaps,
• *When* the workout ends,
• *Then* `ExportManager.workoutFinished()` is gated until backfill commits, and all exported files contain continuous HR curves and complete HRV metrics.
• *Given* an outdoor ride with a Polar H10 where 0x180D BLE streaming had zero dropouts,
• *When* the workout ends,
• *Then* the zero-gap fast path immediately stops and deletes the H10 exercise without executing a multi-second PFTP download.
• *Given* a Polar H10 that was turned off or walked away before tapping Stop,
• *When* the 30-second backfill timeout expires,
• *Then* `TrackerService` finalizes the workout using available live data without hanging or crashing.

**Invariants**: Zero data loss or corruption of existing live GPS, power, cadence, or HR telemetry; zero export of premature/partial files prior to backfill completion when strap is available; bounded 30-second timeout guarantees foreground service termination even if strap is lost; full 9-language localization parity for any user-facing notifications.

### REQ-SET-106: Polar H10 Aftermath Retry Sync Banner for Asleep Strap [Verified]
- **Tests**: `TST-SET-108`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `PolarH10OfflineController.kt`, `WorkoutData.kt`, `WorkoutDataMapper.kt`, `TrackOnMapScreen.kt`, `PolarH10RetrySyncBanner.kt`, `WorkoutRepository.kt`, `ExportManager.java`
- **Rationale**: A Polar H10 powers down BLE 45s after losing skin contact (e.g. swimmer unclipping in shower before reaching locker). When stop-time backfill fails or times out, the workout must finalize without blocking, while preserving persistent metadata of the unretrieved session in `WorkoutSummaries.db`.
- **Description**:
  1. *Pending-Sync Metadata Persistence (`REQ-SET-106.1`)*: When `PolarH10OfflineController.stopAndBackfillWorkout()` fails or times out due to an unreachable/asleep strap, `TrackerService.endWorkout()` SHALL persist `polarDeviceId`, `polarExerciseId`, `polarExpectedStartMs`, `polarExpectedEndMs`, and `polarSyncPending = 1` into `WorkoutSummaries.db` (v31 schema) before completing workout finalization.
  2. *Material 3 Aftermath Retry Sync Banner (`REQ-SET-106.2`)*: When viewing a workout summary where `polarSyncPending == 1` in `TrackOnMapScreen`, an M3 Card banner SHALL be rendered at the top of the summary content.
  3. *Material 3 Aftermath Retry Sync Banner (`REQ-SET-106.3`)*: The banner SHALL display sensor wake instructions ("Wet electrodes and snap strap on, or place thumbs on sensors to wake"), a primary "Sync Now" button, and a "Dismiss" action.
  4. *Material 3 Aftermath Retry Sync Banner (`REQ-SET-106.4`)*: All banner strings SHALL maintain 100% 9-language localization parity across EN, DE, ES, FR, IT, JA, NL, PL, PT with zero decorative inline emojis.
  5. *Deferred Wake & Backfill Execution (`REQ-SET-106.5`)*: Tapping "Sync Now" SHALL trigger `PolarH10OfflineController.syncPendingWorkout()`, connecting to the awake strap via PFTP, validating the matching exercise ID or overlapping start time window, and fetching recorded RR data bounded by a 30-second timeout.
  6. *Deferred Wake & Backfill Execution (`REQ-SET-106.6`)*: Missing 1-Hz HR samples SHALL be patched into `WorkoutSamples.db`.
  7. *Deferred Wake & Backfill Execution (`REQ-SET-106.7`)*: RR beats SHALL be inserted into `WorkoutRr.db` closing `ARTIFACT_GAP` ranges.
  8. *Deferred Wake & Backfill Execution (`REQ-SET-106.8`)*: Upon successful SQLite commit, `HrvPostWorkoutRecomputer` SHALL recompute summary metrics.
  9. *Deferred Wake & Backfill Execution (`REQ-SET-106.9`)*: `removeExercise()` on the strap SHALL be invoked.
  10. *Deferred Wake & Backfill Execution (`REQ-SET-106.10`)*: `polarSyncPending` SHALL be set to 0 in `WorkoutSummaries.db`.
  11. *Deferred Wake & Backfill Execution (`REQ-SET-106.11`)*: `ExportManager.exportWorkout()` SHALL be triggered to regenerate updated export files.
  12. *Dismiss Banner Action (`REQ-SET-106.12`)*: Tapping "Dismiss" SHALL update `WorkoutSummaries.db` setting `polarSyncPending = 0`, permanently dismissing the banner for this workout without clearing or deleting the unretrieved exercise on the strap.
  13. *Database Migration Parity (`REQ-SET-106.13`)*: `WorkoutSummariesDatabaseManager` upgrade from version 30 to 31 SHALL add columns `polarDeviceId` (TEXT), `polarExerciseId` (TEXT), `polarExpectedStartMs` (INTEGER), `polarExpectedEndMs` (INTEGER), and `polarSyncPending` (INTEGER DEFAULT 0), maintaining exact schema parity between `onCreate()` and `onUpgrade()`.
- **Status**: Verified (ATT-7919)
**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete unclips a Polar H10 in the shower and stops tracking 2 minutes later at the locker,
• *When* stop-time backfill times out after 30s,
• *Then* `TrackerService` finalizes the workout without hanging, saving `polarSyncPending = 1` in `WorkoutSummaries.db`.
• *Given* a workout with `polarSyncPending == 1` opened in Aftermath (`TrackOnMapScreen`),
• *When* the user views the screen,
• *Then* the M3 retry sync banner is displayed with wake guidance, "Sync Now", and "Dismiss".
• *Given* the athlete wets the electrodes, snaps the strap on, and taps "Sync Now",
• *When* `syncPendingWorkout()` runs,
• *Then* stored RR data is retrieved, missing 1-Hz HR and RR intervals are populated in SQLite, HRV metrics are recalculated, the exercise is deleted from the strap, the banner disappears, and exports are regenerated.
• *Given* an athlete taps "Dismiss" on the retry banner,
• *When* dismissal completes,
• *Then* `polarSyncPending` is cleared to 0 in SQLite, the banner is hidden, and no strap exercises are deleted.

**Invariants**: Workout finalization is never blocked by an asleep strap; existing live telemetry in `WorkoutSamples.db` is never overwritten; `removeExercise()` is executed strictly after SQLite commit; full 9-language localization parity without emojis.

### REQ-SET-108: Polar Verity Sense Offline HR Recording Controller & EditDeviceDialog Support (`ATT-7923`) [Verified]
- **Tests**: `TST-SET-110`, `TST-CON-049`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `PolarOfflineGattCoordinator.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `TrackerService.java`, `EditDeviceDialog.kt`, `BTSearchForNewDevicesEngine.java`, `res/values*/strings_devices.xml`
- **Rationale**: Optical Polar sensors such as Polar Verity Sense use `PolarOfflineRecordingApi` (`PolarDeviceDataType.HR`) rather than H10's `PolarExerciseApi` to maintain internal backup HR recording during pool swims or BLE dropouts without adding a duplicate SQLite migration or interrupting `0x180D` live streaming.
- **Description**:
  1. *Optical Offline-Capable Device Detection & Settings Reuse (`REQ-SET-108.1`)*: The system SHALL recognize Polar Verity Sense / compatible `FEATURE_POLAR_OFFLINE_RECORDING` optical HR devices via device name/manufacturer matching (`"Polar Sense"`, `"Verity Sense"`, `"Polar Verity"`, `"Polar OH1"`) and persisted PFTP/offline capability cache (`PolarOfflineCapabilityStore`), reusing `Devices.db` v13 `polarH10OfflineRecording` (`DEFAULT 1`) without bumping `DB_VERSION`.
  2. *Optical Offline-Capable Device Detection & Settings Reuse (`REQ-SET-108.2`)*: `EditDeviceDialog` SHALL display the `@RequiresApi(33)` backup recording toggle for detected Polar Verity Sense / compatible optical Polar HRM devices (default ON on Android 13+, disabled with Android 13 hint below API 33), using accurate HR-only copy (`device_polar_verity_backup_recording_title` / `device_polar_verity_backup_recording_desc`) vs. H10 HR + HRV copy across all 9 locales (`values*/strings_devices.xml`) without emojis.
  3. *Shared GATT Arbitration & `PolarVeritySenseOfflineController` (`REQ-SET-108.3`)*: Shared GATT yield (`pauseGattOperations()` / `resumeGattOperations()`), Polar 8-hex ID extraction, DB device resolution, and SDK feature-readiness awaiting SHALL be factored into `PolarOfflineGattCoordinator` reused by `PolarH10OfflineController` and `PolarVeritySenseOfflineController`.
  4. *Shared GATT Arbitration & `PolarVeritySenseOfflineController` (`REQ-SET-108.4`)*: On Android 13+ when backup recording is enabled, `PolarVeritySenseOfflineController.onWorkoutStarted(context)` SHALL coordinate GATT yield, await `FEATURE_POLAR_OFFLINE_RECORDING` and `FEATURE_POLAR_DEVICE_TIME_SETUP`, call `setLocalTime()`, inspect `getOfflineRecordingStatus()` (stopping pre-existing `PolarDeviceDataType.HR` if active), start `PolarDeviceDataType.HR` via `PolarOfflineRecordingApi.startOfflineRecording(..., settings = null, secret = null)`, and release GATT back to `BTLEHeartRateDevice` in a `finally` block.
  5. *Shared GATT Arbitration & `PolarVeritySenseOfflineController` (`REQ-SET-108.5`)*: `TrackerService` SHALL invoke `PolarVeritySenseOfflineController.setSessionStartTimeMs(...)`, `onWorkoutStarted(this)`, and `onWorkoutStopped(this)` alongside `PolarH10OfflineController`.
  6. *Mid-Workout Fringe-Flap Invariant, `SYSTEM_BUSY` Resilience & Fetch/Cleanup API (`REQ-SET-108.6`)*: `PolarVeritySenseOfflineController` SHALL arm once per workout (`isArmed` atomic transition).
  7. *Mid-Workout Fringe-Flap Invariant, `SYSTEM_BUSY` Resilience & Fetch/Cleanup API (`REQ-SET-108.7`)*: Mid-workout `0x180D` BLE disconnects or reconnects SHALL NOT stop, restart, or re-query PFTP offline recording.
  8. *Mid-Workout Fringe-Flap Invariant, `SYSTEM_BUSY` Resilience & Fetch/Cleanup API (`REQ-SET-108.8`)*: `BlePsFtpUtils.PftpResponseError` (`PbPFtpError.SYSTEM_BUSY`) or SDK failures during arming SHALL NOT crash or block workout start.
  9. *Mid-Workout Fringe-Flap Invariant, `SYSTEM_BUSY` Resilience & Fetch/Cleanup API (`REQ-SET-108.9`)*: The controller SHALL clear `isArmed`, restore standard GATT operations, and record a diagnosable last error state.
  10. *Mid-Workout Fringe-Flap Invariant, `SYSTEM_BUSY` Resilience & Fetch/Cleanup API (`REQ-SET-108.10`)*: `PolarVeritySenseOfflineController` SHALL expose `suspend fun stopAndFetchOfflineHr(...)` (stopping active HR recording, querying `listOfflineRecordings`, fetching `PolarOfflineRecordingData.HrOfflineRecording`) and `suspend fun removeOfflineRecord(...)` for downstream post-workout backfill (`ATT-7924`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* an Android 13+ device with a Polar Verity Sense paired, *When* opening `EditDeviceDialog`, *Then* the backup toggle defaults ON with HR-only Verity Sense copy in all 9 locales (and shows disabled Android 13 hint below API 33).
• *Given* workout start on Android 13+ with Verity Sense backup enabled, *When* `PolarVeritySenseOfflineController.onWorkoutStarted()` runs, *Then* standard GATT pauses, `setLocalTime()` and `getOfflineRecordingStatus()` execute (stopping active `HR` if present), `startOfflineRecording(..., HR, null, null)` succeeds, and `resumeGattOperations()` always executes.
• *Given* an already-armed workout experiencing a mid-workout `0x180D` BLE flap, *When* `onWorkoutStarted()` / `onDeviceDisconnected()` occurs, *Then* PFTP offline recording is NOT stopped, restarted, or re-queried.
• *Given* the Verity Sense returns `SYSTEM_BUSY` during arming, *When* `onWorkoutStarted()` executes, *Then* workout start completes non-blockingly, `isArmed` resets cleanly, and `resumeGattOperations()` restores live `0x180D` streaming.

**Invariants**: `Devices.db` stays `DB_VERSION = 13`; zero workout-start crashes or hangs on `SYSTEM_BUSY`; zero mid-workout PFTP interruptions; zero emojis in strings; full API < 33 isolation.

### REQ-SET-109: Polar Verity Sense Stop-Time HR Backfill & Aftermath Retry Sync (`ATT-7924`) [Verified]
- **Tests**: `TST-SET-111`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `TrackerService.java`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `PolarH10RetrySyncBanner.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `res/values*/strings_devices.xml`
- **Rationale**: Swimmers leaving phones in lockers rely on Polar Verity Sense internal 1-Hz optical HR memory (`ATT-7923`) to recover missed BLE heart rate samples on workout stop (or later in Aftermath when powered back on in Blue Sensor Mode) before automatic exports execute, while strictly protecting `WorkoutRr.db` HRV integrity against optical 1-Hz PPG pollution.
- **Description**:
  1. *Stop-Time Backfill, Export Gate & Zero-Gap Fast Path (`REQ-SET-109.1`)*: On Android 13+ during `TrackerService.endWorkout()`, if `PolarVeritySenseOfflineController.isRecordingArmed()` is true, `TrackerService` SHALL invoke `PolarVeritySenseOfflineController.stopAndBackfillWorkoutBlocking(...)` BEFORE `ExportManager.workoutFinished()` executes, holding all automatic downstream exports (Strava, Health Connect, Dropbox, `.fit`, `.tcx`, `.gpx`, `.csv`) until backfill or pending-sync fallback completes.
  2. *Stop-Time Backfill, Export Gate & Zero-Gap Fast Path (`REQ-SET-109.2`)*: `PolarVeritySenseOfflineController.onWorkoutStopped(context)` SHALL preserve armed session metadata when armed so `endWorkout()` can execute backfill (resetting `isArmed` in `stopAndBackfillWorkout()`'s `finally` block).
  3. *Stop-Time Backfill, Export Gate & Zero-Gap Fast Path (`REQ-SET-109.3`)*: `PolarVeritySenseOfflineController.shouldBackfill(context, baseFileName)` SHALL inspect ONLY `WorkoutSamplesDatabaseManager.hasMissingHeartRateSamples(baseFileName)` (ignoring `WorkoutRr.db`).
  4. *Stop-Time Backfill, Export Gate & Zero-Gap Fast Path (`REQ-SET-109.4`)*: On zero missing HR seconds (`shouldBackfill == false`), the fast path SHALL stop active `HR` recording and call `removeOfflineRecord()` for ONLY the workout's matched `PolarOfflineRecordingEntry` without downloading `HrOfflineRecording`.
  5. *Stop-Time Backfill, Export Gate & Zero-Gap Fast Path (`REQ-SET-109.5`)*: When missing HR seconds exist, the controller SHALL pause standard GATT via `PolarOfflineGattCoordinator`, stop/list/fetch `HrOfflineRecording`, align `HrOfflineRecording.startTime` + 1-Hz `samples` (`sample.hr` / `correctedHr`) to workout timestamps, and call `WorkoutSamplesDatabaseManager.patchMissingHeartRateSamples()` to populate ONLY missing (`NULL` or) `SensorType.HR` rows while preserving all existing valid HR, GPS, speed, cadence, and power samples.
  6. *Strict HRV Integrity & Summary Recomputation (`REQ-SET-109.6`)*: `PolarVeritySenseOfflineController` SHALL NEVER write synthetic RR intervals or optical PPI rows into `WorkoutRr.db`.
  7. *Strict HRV Integrity & Summary Recomputation (`REQ-SET-109.7`)*: The system SHALL NEVER invoke `HrvPostWorkoutRecomputer`.
  8. *Strict HRV Integrity & Summary Recomputation (`REQ-SET-109.8`)*: After patching `WorkoutSamples.db`, the controller SHALL recompute `SensorType.HR` summary extrema (`MIN`, `MAX`, `AVG` with count) and optional EF/decoupling into `WorkoutSummaries.db` (`TABLE_EXTREMA_VALUES`) and call `WorkoutRepository.refreshWorkout(workoutId)` so Aftermath summaries and HR zone durations (`ZoneDistributionCalculator`) update cleanly.
  9. *Multi-Session Flash Safety & Aftermath Deferred Retry (`REQ-SET-109.9`)*: `removeOfflineRecord()` SHALL execute strictly AFTER SQLite commits succeed and delete ONLY the `PolarOfflineRecordingEntry` matching the workout's expected time window (or persisted `polarExerciseId` path), preserving unrelated recordings on the 16 MB flash.
  10. *Multi-Session Flash Safety & Aftermath Deferred Retry (`REQ-SET-109.10`)*: When Verity Sense is unreachable/powered off or no data is retrieved when backfill is needed, the controller SHALL persist `WorkoutSummariesDatabaseManager.setPolarSyncPending(...)` tagging `polarExerciseId` with `"verity:"` prefix + matched path (zero DB schema bump).
  11. *Multi-Session Flash Safety & Aftermath Deferred Retry (`REQ-SET-109.11`)*: `PolarH10RetrySyncBanner` (in `TrackOnMapScreen.kt` and `WorkoutDetailTabbedContent.kt`) SHALL detect `"verity:"` pending state, render localized optical Blue Sensor Mode copy across all 9 locales without emojis (*"Turn on your Polar Verity Sense in Blue Sensor Mode and tap Sync Now."*), dispatch *Sync Now* to `PolarVeritySenseOfflineController.syncPendingWorkout()`, clear pending state and remove only the matched flash entry after SQLite commit, refresh `WorkoutRepository`, and trigger `ExportManager.invalidateWorkoutExport()` + `exportWorkout()`.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with Verity Sense backup armed and missing `HR` seconds, *When* `TrackerService.endWorkout()` executes with sensor in range, *Then* missing 1-Hz `HR` samples and `HR` extrema/zones update before `ExportManager.workoutFinished()`, `WorkoutRr.db` has zero insertions, and only the matched flash entry is removed post-commit.
• *Given* zero missing `HR` seconds in `WorkoutSamples.db`, *When* stop-time backfill executes, *Then* `getOfflineRecord` is skipped and only the matched entry is stopped and removed.
• *Given* multiple recordings on Verity Sense 16 MB flash, *When* cleanup runs, *Then* unrelated recordings remain untouched.
• *Given* Verity Sense was powered off at stop (`polarSyncPending=1`, `verity:` tag), *When* reopened in Blue Sensor Mode and user taps *Sync Now* in Aftermath, *Then* Verity copy renders in 9 locales, `syncPendingWorkout()` backfills HR, refreshes summaries, deletes only matched entry, and clears the banner.

**Invariants**: Zero `WorkoutRr.db` / `HrvPostWorkoutRecomputer` writes; zero `WorkoutSummaries.db` schema bump; gap-only `HR` patching; post-commit single-entry deletion; zero emojis in strings.

### REQ-SET-110: Polar Verity Sense Swim Mode Session Reader, Turn Extraction & SYSTEM_BUSY Guidance (`ATT-8000`) [Verified]
- **Tests**: `TST-SET-112`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `PolarH10RetrySyncBanner.kt`, `res/values*/strings_devices.xml`
- **Rationale**: When Polar Verity Sense is operated in White Swimming Mode, it records optical 1-Hz HR and gyroscope wall turns as structured Polar Training Sessions (`PolarTrainingSessionApi`) rather than raw offline recording streams, while returning `SYSTEM_BUSY` until the swimmer exits Swim Mode back to Blue Sensor Mode.
- **Description**:
  1. *PolarTrainingSessionApi Session Fetch & FTU Lifecycle (`REQ-SET-110.1`)*: `PolarOfflineGattCoordinator` SHALL include `FEATURE_POLAR_TRAINING_DATA` alongside `FEATURE_POLAR_OFFLINE_RECORDING` and `FEATURE_POLAR_DEVICE_TIME_SETUP` in the offline session feature set.
  2. *PolarTrainingSessionApi Session Fetch & FTU Lifecycle (`REQ-SET-110.2`)*: `PolarVeritySenseOfflineController` SHALL support factory-fresh devices by verifying `isFtuDone()` and calling `doFirstTimeUse()` if unprovisioned so standalone modes operate without requiring a Polar account.
  3. *PolarTrainingSessionApi Session Fetch & FTU Lifecycle (`REQ-SET-110.3`)*: During `stopAndBackfillWorkout` and `syncPendingWorkout`, the controller SHALL query `PolarTrainingSessionApi.getTrainingSessionReferences()` to discover completed sessions on internal flash.
  4. *Deterministic Swim Session Parsing & Turn Extraction (`REQ-SET-110.4`)*: The controller SHALL inspect session metadata (`PbExerciseBase.sport.value == 103` / Pool Swimming) to deterministically identify White Swimming Mode sessions.
  5. *Deterministic Swim Session Parsing & Turn Extraction (`REQ-SET-110.5`)*: For identified swim sessions, the controller SHALL extract the 1-Hz HR series from `PbExerciseSamples.heartRateSamples` and raw wall turn/length transition timestamps from `distanceSamples` (or length event samples), decoupling turn extraction from the sensor's internal pool-length setting.
  6. *Deterministic Swim Session Parsing & Turn Extraction (`REQ-SET-110.6`)*: The controller SHALL patch missing `SensorType.HR` samples into `WorkoutSamples.db` and recompute HR extrema/zones in `WorkoutSummaries.db`.
  7. *SYSTEM_BUSY Guidance, Tagged Pending State & Flash Cleanup (`REQ-SET-110.7`)*: When workout stop or Aftermath *Sync Now* encounters `SYSTEM_BUSY` (swimmer still in White Swimming Mode), the controller SHALL persist pending sync state with tag `verity:swim_busy:<targetId>`.
  8. *SYSTEM_BUSY Guidance, Tagged Pending State & Flash Cleanup (`REQ-SET-110.8`)*: `PolarH10RetrySyncBanner` SHALL detect `verity:swim_busy` state and render localized instructions across all 9 UI locales without emojis: *"Please press the button on your Polar Verity Sense to exit Swim Mode (return to blue LED) and tap Sync Now."*.
  9. *SYSTEM_BUSY Guidance, Tagged Pending State & Flash Cleanup (`REQ-SET-110.9`)*: Strictly post-commit upon successful database persistence, the controller SHALL call `PolarTrainingSessionApi.deleteTrainingSession()` for ONLY the matched training session reference, ensuring the 16 MB flash memory does not fill up.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a completed White Swimming Mode session on a Polar Verity Sense switched back to Blue Sensor Mode, *When* `stopAndBackfillWorkout` or `syncPendingWorkout` executes, *Then* the session is deterministically recognized (`PbSportIdentifier == 103`), 1-Hz HR and turn timestamps are extracted, missing HR samples are patched into `WorkoutSamples.db`, and `deleteTrainingSession` removes only the matched session post-commit.
• *Given* Verity Sense is stopped while still in White Swimming Mode (`SYSTEM_BUSY`), *When* `stopAndBackfillWorkout` executes, *Then* pending sync is saved with `verity:swim_busy:`, and Aftermath renders localized guidance to exit Swim Mode and tap *Sync Now* across all 9 locales without emojis.

**Invariants**: Zero `WorkoutRr.db` writes; zero `WorkoutSummaries.db` schema bumps; gap-only `HR` patching; post-commit single-session deletion; zero emojis in strings.

### REQ-SET-111: Polar Verity Sense Swim Mode Pool-Length Distance/Laps Backfill, Auto SportType & Aftermath Adjustment (`ATT-8001`) [Verified]
- **Tests**: `TST-SET-113`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `PolarVeritySenseOfflineController.kt`, `SportTypesRepository.kt`, `LapsDatabaseManager.java`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `SwimWorkoutAdjustCard.kt`, `WorkoutDetailTabbedContent.kt`, `res/values*/strings_swimming.xml`
- **Rationale**: While ATT-8000 extracts 1-Hz HR and gyroscope wall turns, full swim integration requires automatically creating/assigning the Swimming sport type, backfilling pool-length distance, speed, and lap number into SQLite databases, holding automatic exports until commit, and allowing post-workout pool length and turn adjustments in Aftermath.
- **Description**:
  1. *Automatic Swim SportType Provisioning & Assignment (`REQ-SET-111.1`)*: When a White Swimming Mode session is backfilled (at workout stop or via Aftermath retry sync), the controller SHALL call `SportTypesRepository.getInstance(context).ensureSwimSportTypeExists()` to idempotently create the Swimming sport type if not already active.
  2. *Automatic Swim SportType Provisioning & Assignment (`REQ-SET-111.2`)*: The controller SHALL assign the Swimming sport ID and `BSportType.SWIMMING` to the workout via `WorkoutSummariesDatabaseManager` and `WorkoutRepository.updateWorkoutSport()`, overriding speed-based heuristic fallbacks (`WALK`/`OTHER`).
  3. *Pool-Length Distance, Speed & Lap Backfill (`REQ-SET-111.3`)*: The controller SHALL read the configured default pool length via `SettingsDataStoreJavaHelper.getDefaultPoolLengthMeters(context)`.
  4. *Pool-Length Distance, Speed & Lap Backfill (`REQ-SET-111.4`)*: For each detected length interval (defined by consecutive `turnTimestampsMs`), the controller SHALL compute cumulative `SensorType.DISTANCE_m`, segment `SensorType.SPEED_mps`, and `SensorType.LAP_NR`, backfilling them into `WorkoutSamples.db` alongside 1-Hz `SensorType.HR`.
  5. *Pool-Length Distance, Speed & Lap Backfill (`REQ-SET-111.5`)*: The controller SHALL persist discrete lap entries into `Laps.db` via `LapsDatabaseManager.saveLap()`, enforcing the `ATT-896` non-zero lap duration/distance guard (`lapDistance > 0 && lapTime > 0`).
  6. *Pool-Length Distance, Speed & Lap Backfill (`REQ-SET-111.6`)*: The controller SHALL recompute workout total distance, average/max speed, and HR zones in `WorkoutSummaries.db` before releasing held automatic exports (`ExportManager`).
  7. *Pool-Length Distance, Speed & Lap Backfill (`REQ-SET-111.7`)*: `WorkoutRr.db` SHALL NOT receive any optical PPG rows (strict HRV integrity).
  8. *Aftermath Pool-Length & Length-Count Adjustment (`REQ-SET-111.8`)*: For Verity Sense swim workouts, Workout Details (Aftermath) SHALL render a `SwimWorkoutAdjustCard` in `WorkoutDetailTabbedContent.kt`.
  9. *Aftermath Pool-Length & Length-Count Adjustment (`REQ-SET-111.9`)*: Swimmers SHALL be able to select standard pool lengths (`25 m`, `50 m`, `25 yd`, custom) or adjust total length count (`+1` / `-1` for missed/phantom gyroscope turns).
  10. *Aftermath Pool-Length & Length-Count Adjustment (`REQ-SET-111.10`)*: Upon adjustment, the system SHALL recalculate workout total distance, average pace, lap splits, and sample streams in SQLite, refresh `WorkoutRepository`, and invalidate/trigger re-export via `ExportManager`.
  11. *9-Locale Localization Parity & Invariants (`REQ-SET-111.11`)*: All user-facing strings for `SwimWorkoutAdjustCard` SHALL be localized across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with zero inline emojis.
**Acceptance Criteria (Given-When-Then)**:
• *Given* Swimming has not yet been activated in `SportType.db`, *When* a Verity Sense White Swimming Mode session is backfilled, *Then* `ensureSwimSportTypeExists()` creates the Swimming sport type and assigns it to the workout, preventing Walking misclassification.
• *Given* configured pool length is 50 m and the sensor recorded 20 turn intervals, *When* stop backfill completes, *Then* `WorkoutSamples.db`, `Laps.db`, and `WorkoutSummaries.db` record 1000 m total distance, 20 distinct laps, and 1-Hz HR before automatic exports run, with zero writes to `WorkoutRr.db`.
• *Given* a synced swim workout in Workout Details (Aftermath), *When* the user switches pool length from 25 m to 50 m or taps `+1` length, *Then* total distance, pace, and laps recalculate immediately in SQLite and refresh in the UI across all 9 locales.

**Invariants**: Zero `WorkoutRr.db` / `HrvPostWorkoutRecomputer` writes; zero `WorkoutSummaries.db` schema bumps; automatic exports held until backfill commits; idempotent `ensureSwimSportTypeExists()`; zero emojis in strings.

### REQ-SET-112: Polar Live IMU Streaming Bridge, Session Arbitration & Cadence Priority (`ATT-8016`, refined `ATT-10903`) [Verified]
- **Tests**: `TST-SET-114`, `TST-CON-049`, `TST-CON-050`, `TST-SET-155`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration / On-Device Manual
- **Implementation**: `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinator.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `DeviceManager.java`, `MySensorManager.java`, `DevicesDatabaseManager.java`, `DatabaseSchemaRegistry.kt`, `RawDeviceDataProvider.kt`, `DeviceData.kt`, `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, `EditDeviceDialog.kt`, `res/values*/strings_devices.xml`
- **Rationale**: Running cadence and biomechanics from Polar H10 (`ACC`) and Verity Sense (`ACC` + `GYRO`) require a single persistent `PolarBleApi` session on Android 13+ delivering live `HR`/`RR` and inertial frames simultaneously without dual-GATT contention, offline PFTP conflicts, or overwriting dedicated footpod/cycling cadence sensors.
- **Description**:
  1. *Devices.db v14 Opt-In & `@RequiresApi(33)` UI Toggle (`REQ-SET-112.1`)*: `DevicesDatabaseManager.DevicesDbHelper` SHALL increment `DB_VERSION` to `14`, adding an opt-in live IMU column (`DEFAULT 0`) across both `onCreate` and `onUpgrade` (`13 -> 14`), tracked automatically by `DatabaseSchemaRegistry`.
  2. *Devices.db v14 Opt-In & `@RequiresApi(33)` UI Toggle (`REQ-SET-112.2`)*: `RawDeviceDataProvider`, `DeviceRawData`, `DeviceUiData`, `DeviceDataRepository`, `EditDeviceViewModel`, and `EditDeviceDialog` SHALL expose the `@RequiresApi(33)` live IMU streaming toggle exclusively for Polar H10 and Verity Sense BLE HRM devices (disabled with Android 13+ hint below API 33) with 9-locale parity in `strings_devices.xml` (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) and zero emojis.
  3. *Persistent Single-GATT Session & Live HR/RR + ACC/GYRO Streaming (`REQ-SET-112.3`)*: On Android 13 and newer, `DeviceManager.createNewBluetoothLEDevice()` SHALL instantiate `PolarOnlineStreamingBridge` instead of `BTLEHeartRateDevice` (`0x180D`) on the same MAC address whenever `polarLiveImuEnabled` is `true` (Polar H10 or Verity Sense) or `polarPpiEnabled` is `true` (Verity Sense), maintaining one persistent `PolarBleApi` session with `setAutomaticReconnection(true)`.
  4. *Disabled & Legacy-API BTLE Fallback (`REQ-SET-112.4`)*: When both `polarLiveImuEnabled` and `polarPpiEnabled` are `false` (or the device runs `< API 33`), standard `BTLEHeartRateDevice` behavior SHALL remain unchanged.
  5. *Persistent Single-GATT Session & Live HR/RR + ACC/GYRO Streaming (`REQ-SET-112.5`)*: `PolarOnlineStreamingBridge` SHALL stream `PolarOnlineStreamingApi.startHrStreaming()` (`hr`, `rrsMs`, `rrAvailable`) into `SensorType.HR`, `SensorType.RR_INTERVAL`, and `RrBeatSource` -> `HRVMetricsDevice` with cumulative beat timestamping parity to `BTLEHeartRateDevice`.
  6. *Persistent Single-GATT Session & Live HR/RR + ACC/GYRO Streaming (`REQ-SET-112.6`)*: Strictly when `polarLiveImuEnabled` is `true`, `PolarOnlineStreamingBridge` SHALL acquire `startAccStreaming()` (H10: 50/100/200 Hz; Verity Sense: 52 Hz) and `startGyroStreaming()` (Verity Sense Blue Sensor Mode: 52 Hz) without dual-GATT disconnects.
  7. *Offline Session Coexistence & Per-Channel `ACC` Mutual Exclusion (`REQ-SET-112.7`)*: `PolarOfflineGattCoordinator` SHALL support active `PolarBleApi` session reuse/handoff so `PolarH10OfflineController` and `PolarVeritySenseOfflineController` share the persistent `PolarBleApi` connection for PFTP start/stop/backfill without opening a competing GATT client.
  8. *Offline Session Coexistence & Per-Channel `ACC` Mutual Exclusion (`REQ-SET-112.8`)*: `PolarOnlineStreamingBridge` and `PolarVeritySenseOfflineController` SHALL enforce per-channel `ACC` mutual exclusion on Verity Sense, never starting `PolarOfflineRecordingApi` and `PolarOnlineStreamingApi` concurrently on `ACC`.
  9. *`BSportType.RUN` Gating & Dedicated Cadence Priority Arbitration (`REQ-SET-112.9`)*: `PolarOnlineStreamingBridge` SHALL register/publish IMU-derived `SensorType.CADENCE` / `SensorType.STRIDES` ONLY when the active sport maps to `BSportType.RUN` (including `TTSportType.WALK`).
  10. *`BSportType.RUN` Gating & Dedicated Cadence Priority Arbitration (`REQ-SET-112.10`)*: The system SHALL NOT emit cadence during `BSportType.BIKE` or other non-running sports.
  11. *`BSportType.RUN` Gating & Dedicated Cadence Priority Arbitration (`REQ-SET-112.11`)*: `MySensorManager.CADENCE_PRIORITY` SHALL rank dedicated `RUN_SPEED`, `BIKE_CADENCE`, `BIKE_SPEED_AND_CADENCE`, and `BIKE_POWER` sensors strictly above Polar IMU cadence so dedicated ANT+/BLE footpods (`ANTRunSpeedDevice`, `BTLERunSpeedDevice`) and cycling crank sensors always retain exclusive `SensorType.CADENCE` ownership.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a paired Polar H10 or Verity Sense on Android 13+ with live IMU enabled (`DEFAULT 0` opt-in), *When* a Running or Walking (`BSportType.RUN`) workout runs, *Then* `PolarOnlineStreamingBridge` maintains a single persistent `PolarBleApi` session delivering 1-Hz HR (+ RR beats on H10) and `ACC` (+ `GYRO` on Verity Sense) without dual-GATT disconnects or `ACC` PFTP conflicts.
• *Given* an active dedicated ANT+/BLE footpod (`RUN_SPEED`) or a `BSportType.BIKE` workout with/without a crank cadence sensor, *When* Polar live IMU is streaming, *Then* dedicated footpod/bike sensors retain exclusive `SensorType.CADENCE` ownership and `BSportType.BIKE` receives zero Polar IMU cadence.

**Invariants**: Standard `BTLEHeartRateDevice` unchanged when opt-in is `0` or API < 33; `Devices.db` v14 `DEFAULT 0` preserves existing user configs; Verity Sense `ACC` single-owner lock; `WorkoutRr.db` never receives optical Verity PPG rows; `HIGH-RISK` Stage 4 (`subagent_pro` Doing / `subagent_flash` Gate 4 per `Rule 7.1`); Stage 4 UI screenshot verified (`Rule 8.5`).

### REQ-SET-114: Polar Live Running Cadence & Stride Estimation from H10 (`ACC`) and Verity Sense (`ACC`/`GYRO`) (`ATT-8017`) [Verified]
- **Tests**: `TST-SET-116`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `PolarLiveRunningCadenceEstimator.kt`, `PolarOnlineStreamingBridge.kt`, `docs/architecture.md`
- **Rationale**: Runners wearing a Polar H10 chest strap or Polar Verity Sense armband without a separate footpod (including treadmill running with a stationary smartphone) require accurate 1-Hz running cadence and cumulative stride estimation derived from live PMD `ACC`/`GYRO` frames in canonical FIT/ANT+/BLE strides/min units.
- **Description**:
  1. *Canonical Strides/Min & Stride-Cycle Unit Parity (`REQ-SET-114.1`)*: `PolarLiveRunningCadenceEstimator` and `PolarOnlineStreamingBridge` SHALL publish `SensorType.CADENCE` strictly in **strides/min** (full 2-step cycles/min, e.g., `60–100` strides/min corresponding to `120–200` steps/min), matching `ANTRunSpeedDevice`, `BTLERunSpeedDevice` (`0x2A53`), and `FitFileWriter` (`RecordMesg.cadence` / `SessionMesg.avgCadence` `UINT8` scaling where `85–90` strides/min displays as `170–180` spm on Strava).
  2. *Canonical Strides/Min & Stride-Cycle Unit Parity (`REQ-SET-114.2`)*: `PolarOnlineStreamingBridge.syncCadenceSensorRegistration()` SHALL seed `mStridesSensor.accumulate(0)` upon `BSportType.RUN` sensor registration (`MyAccumulatorSensor` baseline parity) so the very first 2-step stride cycle increments `SensorType.STRIDES` to `1` without being swallowed as the baseline.
  3. *Polar H10 Sternum `ACC` Cadence Estimator (`REQ-SET-114.3`)*: For Polar H10 `ACC` streams (50–100/200 Hz), `PolarLiveRunningCadenceEstimator` SHALL apply a `1.2–4.0 Hz` band-pass filter (`72–240` steps/min) on acceleration magnitude combined with adaptive foot-strike peak detection and a sliding `5s` autocorrelation estimator to track fundamental stride frequency without harmonic doubling/halving.
  4. *Polar Verity Sense Armband `GYRO+ACC` Fusion Estimator (`REQ-SET-114.4`)*: For Polar Verity Sense `ACC` + `GYRO` streams (52 Hz), `PolarLiveRunningCadenceEstimator` SHALL fuse orientation-invariant angular-rate (`GYRO` deg/s) and `ACC` arm-swing envelope signals across a `0.6–2.0 Hz` band-pass (`36–120` strides/min = `72–240` steps/min), remaining immune to armband rotation around the bicep/forearm.
  5. *1-Hz Cadence Emission, `>= 3s` Standstill Zeroing & Arbitration (`REQ-SET-114.5`)*: `PolarLiveRunningCadenceEstimator` and `PolarOnlineStreamingBridge` SHALL emit steady `1 Hz` `SensorType.CADENCE` updates within `±2` strides/min across `60–100` strides/min steady running/walking (`BSportType.RUN`, including `TTSportType.WALK`).
  6. *1-Hz Cadence Emission, `>= 3s` Standstill Zeroing & Arbitration (`REQ-SET-114.6`)*: The system SHALL drop `SensorType.CADENCE` cleanly to `0.0` via motion-energy gating within `>= 3s` of standstill.
**Acceptance Criteria (Given-When-Then)**:
• *Given* steady running or walking between `60–100` strides/min (`120–200` steps/min) on Polar H10 (`ACC`) or Polar Verity Sense (`ACC+GYRO`, any armband orientation), *When* processed by `PolarLiveRunningCadenceEstimator` and `PolarOnlineStreamingBridge`, *Then* `SensorType.CADENCE` updates at `1 Hz` within `±2` strides/min, `SensorType.STRIDES` increments from stride `1` (`accumulate(0)` seeded), and `FitFileWriter` exports matching strides/min (`~85–90`).
• *Given* the runner stops moving during an active run, *When* standstill persists for `>= 3s`, *Then* motion-energy gating drops `SensorType.CADENCE` cleanly to `0.0`.

**Invariants**: Canonical strides/min (`CADENCE` `36–120` active or `0.0` standstill); `BSportType.RUN`-only gating & `MySensorManager.CADENCE_PRIORITY` (`RUN_SPEED`/`BIKE_*` > `HRM`) preserved; zero UI/DB/exporter/`ANT-Android-SDKs` edits; `HIGH-RISK` Stage 4 (`subagent_pro` Doing / `subagent_flash` Gate 4 per `Rule 7.1`, non-UI DSP engine).

### REQ-SET-116: Polar H10 200 Hz Live Running Dynamics (Vertical Oscillation & Ground Contact Time) & FIT Export (`ATT-8018`, `ATT-10386`) [Verified]
- **Tests**: `TST-SET-118`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `PolarH10RunningDynamicsEstimator.kt`, `PolarOnlineStreamingBridge.kt`, `SensorType.java`, `ActivityType.java`, `TrackerService.java`, `WorkoutRepository.kt`, `FitFileWriter.kt`, `docs/architecture.md`
- **Rationale**: Wearing a Polar H10 chest strap at 200 Hz (5 ms resolution) near the runner's center of mass provides sternum vertical acceleration transients capable of computing live Vertical Oscillation (`cm`) and Ground Contact Time (`ms`) for Cockpit telemetry, 1-Hz `WorkoutSamples.db`/`WorkoutSummaries.db` persistence, and native Garmin FIT Running Dynamics export without proprietary hardware.
- **Description**:
  1. *H10-Only 200 Hz `BSportType.RUN` Activation & Safe Shutdown (`REQ-SET-116.1`)*: `PolarOnlineStreamingBridge` SHALL activate `highRateRunningDynamicsActive = true` and negotiate `H10_HIGH_RATE_ACC_HZ` (`200 Hz`, graceful fallback to `100/50 Hz`) exclusively for Polar H10 (`!isVeritySense`) during `BSportType.RUN`.
  2. *H10-Only 200 Hz `BSportType.RUN` Activation & Safe Shutdown (`REQ-SET-116.2`)*: The system SHALL keep Verity Sense (`52 Hz`) and non-running sports unchanged.
  3. *H10-Only 200 Hz `BSportType.RUN` Activation & Safe Shutdown (`REQ-SET-116.3`)*: The system SHALL reset estimator state cleanly on disconnect, sport switch, or `shutDown()`.
  4. *200 Hz Sternum Biomechanics DSP, Physiological Bounds & Walking Guard (`REQ-SET-116.4`)*: `PolarH10RunningDynamicsEstimator` SHALL continuously align the trunk vertical axis using a `~0.25 Hz` low-pass gravity estimator and project `200 Hz` `ACC` onto that vertical axis.
  5. *200 Hz Sternum Biomechanics DSP, Physiological Bounds & Walking Guard (`REQ-SET-116.5`)*: Over each completed running step interval `T_step` (`240..900 ms`, guarded against ring-buffer wrap), it SHALL compute `effectiveCadenceSpm` via a shared helper (`0.5 * (externalCadenceStepsPerMin + stepCadenceSpm)` when `externalCadenceStepsPerMin > 0.0`, else `stepCadenceSpm`).
  6. *200 Hz Sternum Biomechanics DSP, Physiological Bounds & Walking Guard (`REQ-SET-116.6`)*: For `effectiveCadenceSpm >= 130.0 steps/min`, the DSP processor SHALL apply zero-mean detrended double-integration to compute peak-to-trough **Vertical Oscillation** (`cm`, bounded within physiological `5.0..13.0 cm` plausibility and smoothed across a `6`-step rolling window without cumulative integration drift).
  7. *200 Hz Sternum Biomechanics DSP, Physiological Bounds & Walking Guard (`REQ-SET-116.7`)*: For `effectiveCadenceSpm >= 130.0 steps/min`, the DSP processor SHALL detect foot-strike impact peak/jerk onset to toe-off upward-acceleration inflection at `5 ms` resolution for **Ground Contact Time** (`ms`, bounded within `140..400 ms`).
  8. *200 Hz Sternum Biomechanics DSP, Physiological Bounds & Walking Guard (`REQ-SET-116.8`)*: Whenever `effectiveCadenceSpm < 130.0 steps/min` (`WALKING_CADENCE_CUTOFF_SPM`; `< 65 strides/min`), the DSP processor SHALL suppress **both** Vertical Oscillation (`suppressVo()`) and Ground Contact Time (`suppressGct()`) by immediately clearing each 6-step rolling window and emitting `null` once if a value was previously active (no redundant `null` spam across consecutive walking steps), resuming cleanly without stale walking samples once running returns to `>= 130.0 steps/min`.
  9. *200 Hz Sternum Biomechanics DSP, Physiological Bounds & Walking Guard (`REQ-SET-116.9`)*: The system SHALL clear both channels cleanly on standstill (`>= 2.5 s`) or lower sample rates.
  10. *Sensor Channels, Persistence, Aftermath Extrema & 9-Language Parity (`REQ-SET-116.10`)*: The system SHALL register `SensorType.VERTICAL_OSCILLATION` (`cm`, `units_cm`, `DOUBLE`) and `SensorType.GROUND_CONTACT_TIME` (`ms`, `units_time_ms`, `DOUBLE`) under `SensorCategory.SPEED_PACE_AND_DISTANCE`, wire them into `ActivityType.RUN_SPEED_AND_CADENCE`, `DeviceType.HRM`, `TrackerService`, `WorkoutDataMapper`, and `WorkoutRepository` (`streamSamples()`/`calculateAndSaveExtrema()`) with zero SQLite schema bumps, pass `SensorCategoryAndSelectorContractTest`, and provide full 9-language localization parity (`EN, DE, ES, FR, IT, JA, NL, PL, PT`) for display names and `cm`/`ms` units.
  11. *Native Garmin FIT SDK Unit Scaling (`REQ-SET-116.11`)*: `FitFileWriter.kt` SHALL convert Vertical Oscillation from `cm` to FIT SDK **millimeters (`mm`)** (`cm * 10f`) on `RecordMesg.setVerticalOscillation`, `LapMesg.setAvgVerticalOscillation`, and `SessionMesg.setAvgVerticalOscillation`, and write Ground Contact Time in **milliseconds (`ms`)** via `RecordMesg.setStanceTime`, `LapMesg.setAvgStanceTime`, and `SessionMesg.setAvgStanceTime`.
**Acceptance Criteria (Given-When-Then)**:
• *Given* `200 Hz` Polar H10 `ACC` streams across tilted chest orientations (`150–195 spm`) and walking (`< 130.0 spm`), *When* processed by `PolarH10RunningDynamicsEstimator`, *Then* running (`>= 130.0 spm`) yields drift-free rolling Vertical Oscillation (`5.0..13.0 cm`) and GCT (`140..400 ms`), walking (`< 130.0 spm`, with or without `externalCadenceStepsPerMin`) immediately clears both 6-step rolling windows and emits `null` once without redundant spam, and resumed running (`>= 130.0 spm`) recovers cleanly without stale walking samples.
• *Given* a recorded run with Polar H10 Running Dynamics, *When* persisted to `WorkoutSamples.db`/`WorkoutSummaries.db` and exported via `FitFileWriter`, *Then* Cockpit/Aftermath reflect `cm` and `ms` metrics, all 9 `values*/strings*.xml` files pass `TranslationParityTest`, and `FitFileWriter` encodes `mm` (`cm * 10f`) and `ms` on `RecordMesg`, `LapMesg`, and `SessionMesg`.

**Invariants**: Cross-lane ID collision guard skips `REQ-SET-115` (`ATT-8108`) -> uses `REQ-SET-116` (`TST-SET-118`); zero DB schema bumps; `FitFileWriter` strictly scales `cm * 10f -> mm`; walking (`< 130.0 spm`) suppresses both VO and GCT (`ATT-10386`, matching ATT Fused `REQ-FIL-067`); `ATT-8017` cadence (`strides/min`) & `CADENCE_PRIORITY` preserved; `>= 2.5 s` standstill clearing and `200 Hz` sample-rate guards preserved.

### REQ-SET-117: Polar Raw Telemetry GZIP Sidecar Persistence & Storage Retention (`ATT-8019`) [Verified]
- **Tests**: `TST-SET-119`, `TST-SET-143`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit / Integration
- **Implementation**: `PolarRawTelemetryRecorder.kt`, `PolarRawTelemetryReader.kt`, `PolarRawTelemetryPruner.kt`, `RawSensorRetentionPolicy.kt`, `PolarOnlineStreamingBridge.kt`, `PolarH10OfflineController.kt`, `TrackerService.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutRepository.kt`, `TuningPreferencesDataStore.kt`, `SensorsGpsFilterSection.kt`, `docs/architecture.md`
- **Rationale**: High-frequency Polar PMD streaming (50–200 Hz ACC / 26–52 Hz GYRO + HR/RR) and offline exercise sync generate ~720k frames/hour, which would bloat the 1-Hz WorkoutSamples.db by tens of MBs; persisting compressed streaming GZIP CSV sidecars outside SQLite with rolling retention preserves database performance while capturing lossless telemetry for diagnostics and R&D.
- **Description**:
  1. *Buffered Streaming GZIP Sidecar Writer (`REQ-SET-117.1`)*: `PolarRawTelemetryRecorder` SHALL persist raw live PMD (`ATT-8016`) and offline sync (`ATT-7918`) sensor frames directly into a compressed file `files/raw_sensor/<fileBaseName>.polar_raw.csv.gz` external to `WorkoutSamples.db`.
  2. *Buffered Streaming GZIP Sidecar Writer (`REQ-SET-117.2`)*: Recording SHALL stream through a non-blocking bounded coroutine buffer `Channel<RawTelemetryFrame>(capacity = 8192)` running on background IO dispatcher, ensuring BLE GATT and PMD listener callbacks never stall or drop frames due to disk I/O latency.
  3. *Buffered Streaming GZIP Sidecar Writer (`REQ-SET-117.3`)*: If a workout session ends with zero frames recorded or is discarded, `PolarRawTelemetryRecorder` SHALL delete the empty sidecar file and leave zero orphan files on disk.
  4. *Self-Describing Header & Monotonic Multi-Channel Schema (`REQ-SET-117.4`)*: Each GZIP telemetry sidecar SHALL begin with a `# metadata:` JSON header followed by the fixed multi-channel CSV header (`sensorTimestampNs,elapsedMs,channel,ax_mg,ay_mg,az_mg,gx_mdps,gy_mdps,gz_mdps,hr_bpm,rr_ms`).
  5. *Self-Describing Header & Monotonic Multi-Channel Schema (`REQ-SET-117.5`)*: Monotonic hardware `sensorTimestampNs` and session-relative `elapsedMs` SHALL be preserved alongside discrete telemetry channels (`ACC`, `GYRO`, `HR`, `RR`).
  6. *Self-Describing Header & Monotonic Multi-Channel Schema (`REQ-SET-117.6`)*: A deterministic parser `PolarRawTelemetryReader` SHALL validate metadata integrity, parse frame channels, and handle corrupt or truncated GZIP archives gracefully.
  7. *Workout Cascade Deletion & Off-Thread Rolling Retention (`REQ-SET-117.7`)*: Workout deletion in `WorkoutSummariesDatabaseManager.deleteWorkout` and `WorkoutRepository.deleteWorkoutCascade` SHALL hook into sidecar storage and delete the corresponding `<fileBaseName>.polar_raw.csv.gz` file alongside database rows, preserving `REQ-DAT-042`.
  8. *Workout Cascade Deletion & Off-Thread Rolling Retention (`REQ-SET-117.8`)*: `PolarRawTelemetryPruner` SHALL enforce a user-configurable rolling retention policy (`RawSensorRetentionPolicy`: `DAYS_30` [default], `KEEP_ALL`, `DAYS_7`, `OFF`) off the main thread, pruning unpinned expired sidecar files without deleting associated workout database records.
  9. *M3 Settings Selector & 9-Language Localization Parity (`REQ-SET-117.9`)*: `SensorsGpsFilterSection` in Compose Settings SHALL provide a Material 3 segmented button row or selector for `RawSensorRetentionPolicy` (`30 days` [default], `Keep all`, `7 days`, `Off`).
  10. *M3 Settings Selector & 9-Language Localization Parity (`REQ-SET-117.10`)*: All string resources across all 9 supported locales (`EN`, `DE`, `ES`, `FR`, `IT`, `JA`, `NL`, `PL`, `PT`) SHALL be defined in `strings_devices.xml` with zero missing entries, matching format specifiers, and zero emojis (`Rule 38`, `ATT-5400`).
  11. *M3 Settings Selector & 9-Language Localization Parity (`REQ-SET-117.11`)*: Stage 4 SHALL generate and inspect the verification screenshot `docs/engineering/walkthroughs/img/ATT-8019_raw_telemetry_settings.png` (`Rule 8.5`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* an active Polar PMD streaming or offline sync session during a tracked workout, *When* `PolarRawTelemetryRecorder` receives high-frequency ACC/GYRO/HR/RR frames, *Then* frames are buffered via `Channel(capacity = 8192)` and written to `files/raw_sensor/<fileBaseName>.polar_raw.csv.gz` without blocking GATT callbacks, while `WorkoutSamples.db` remains strictly at 1-Hz sampling.
• *Given* an existing `.polar_raw.csv.gz` sidecar file, *When* read via `PolarRawTelemetryReader`, *Then* metadata JSON header and all frame channels parse deterministically with exact timestamp fidelity.
• *Given* an athlete deletes a workout from History or repository, *When* `WorkoutSummariesDatabaseManager.deleteWorkout` executes, *Then* the sidecar `.polar_raw.csv.gz` file is deleted concurrently.
• *Given* sidecars exceeding the retention threshold (`30 days`, `7 days`, or `Off`), *When* `PolarRawTelemetryPruner` executes, *Then* unpinned expired sidecars are deleted off the main thread while workout database summaries are preserved.
• *Given* the athlete opens Sensors & GPS Settings across any of the 9 locales, *When* `SensorsGpsFilterSection` renders, *Then* the retention selector displays localized labels (`30 days`, `Keep all`, `7 days`, `Off`) without UI clipping (`ATT-8019_raw_telemetry_settings.png`).

**Invariants**: `WorkoutSamples.db` strictly retains 1-Hz sampling with zero schema modifications; BLE GATT loops never block on file I/O; empty sessions leave zero orphan files; `ANT-Android-SDKs` submodule remains untouched at `160000 commit 0e8cea714a231fb9565170d4ed01eafa868f9798`; Role Rotation (`agent2` Pro: S2, S4, Gate 5).

### REQ-SET-118: Process-Wide Ref-Counted `PolarBleApi` Singleton, Multiplexed Callbacks & Unworn-Sensor Gating (`ATT-8690`) [Verified]
- **Tests**: `TST-SET-120`, `TST-CON-049`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`
- **Rationale**: `polar-ble-sdk` enforces a strict exact-feature-set process-wide singleton in `BDBleApiImpl$Companion.getInstance()` (`PolarBleSdkInstanceException` on mismatched subsets) and clears all active sessions inside `api.cleanup()`. Centralizing a single 8-feature superset `PolarBleApi` with ref-counted lifecycle, normalized MAC/8-hex callback multiplexing, and active-HRM unworn-sensor gating prevents singleton collisions, callback clobbering, and sibling teardown (`ATT-8690`, refining `REQ-SET-104.4`, `REQ-SET-108.2`, `REQ-SET-109.1`, `REQ-SET-110.1`, `REQ-SET-112.2`/`.3`, `REQ-CON-045.2`/`.4`).
- **Description**:
  1. *Process-Wide 8-Feature Superset Singleton (`REQ-SET-118.1`)*: `PolarOfflineGattCoordinator` SHALL manage one process-wide `PolarBleApi` singleton initialized once with the 8-feature superset (`FEATURE_HR`, `FEATURE_POLAR_ONLINE_STREAMING`, `FEATURE_BATTERY_INFO`, `FEATURE_DEVICE_INFO`, `FEATURE_POLAR_DEVICE_TIME_SETUP`, `FEATURE_POLAR_H10_EXERCISE_RECORDING`, `FEATURE_POLAR_OFFLINE_RECORDING`, `FEATURE_POLAR_TRAINING_DATA`).
  2. *Process-Wide 8-Feature Superset Singleton (`REQ-SET-118.2`)*: `PolarOnlineStreamingBridge`, `PolarH10OfflineController` (including `stopAndBackfillWorkout` and `syncPendingWorkout`), and `PolarVeritySenseOfflineController` SHALL acquire the shared `PolarBleApi` via `PolarOfflineGattCoordinator` with zero duplicate or subset `PolarBleApiDefaultImpl.defaultImplementation(...)` calls in production code, while preserving `apiOverride`/`apiFactory` test seams.
  3. *Multiplexed Callbacks & Bidirectional MAC/8-Hex ID Matching (`REQ-SET-118.3`)*: `PolarOfflineGattCoordinator` SHALL install a single multiplexed `PolarBleApiCallbackProvider` on the shared `PolarBleApi` and route events (`deviceConnected`, `deviceConnecting`, `deviceDisconnected`, `bleSdkFeatureReady`, `batteryLevelReceived`, `hrNotificationReceived`, `disInformationReceived`, `blePowerStateChanged`) to registered listeners matching either the normalized MAC address or normalized 8-hex Polar ID bidirectionally, eliminating `api.setApiCallback(...)` clobbering across bridges and concurrent `awaitFeaturesReady` callers.
  4. *Multiplexed Callbacks & Bidirectional MAC/8-Hex ID Matching (`REQ-SET-118.4`)*: `PolarOnlineStreamingBridge.sdkCallback` SHALL filter `deviceConnected` and `deviceDisconnected` callbacks by its target device (`MAC` / `8-hex Polar ID`) so sibling Polar device events do not mutate unrelated bridge state.
  5. *Ref-Counted Lifecycle & Non-Destructive Release (`REQ-SET-118.5`)*: `PolarOfflineGattCoordinator` SHALL reference-count active holders (live bridges and offline operations).
  6. *Ref-Counted Lifecycle & Non-Destructive Release (`REQ-SET-118.6`)*: The system SHALL NOT invoke `api.cleanup()` or `api.shutDown()` while sibling controllers or bridges hold active references (`refCount > 0`), preserving `getActiveSession(polarId)` non-null while connected and `null` post-`shutDown()`.
  7. *Active-Device / Unworn-Sensor Gating (`REQ-SET-118.7`)*: `findEnabledPolarDevice()` SHALL skip unworn/disconnected Polar offline arming when another Polar HRM is actively receiving data (`DeviceManager`), while preserving compatibility with unit tests using relaxed `DevicesDatabaseManager` / `DeviceManager` mocks (including `null` `DeviceManager`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* both a paired Polar H10 and Polar Verity Sense, *When* live streaming and offline arming/backfill/sync execute concurrently or sequentially across `PolarOnlineStreamingBridge`, `PolarH10OfflineController`, and `PolarVeritySenseOfflineController`, *Then* only one 8-feature superset `PolarBleApi` is created with zero `PolarBleSdkInstanceException` and zero subset `defaultImplementation` calls.
• *Given* two registered listeners (`MAC` vs `8-hex Polar ID`) or concurrent `awaitFeaturesReady` callers on the shared `PolarBleApi`, *When* SDK callbacks fire for one device, *Then* only matching listeners receive `deviceConnected`/`deviceDisconnected`/`bleSdkFeatureReady` without clobbering sibling callbacks.
• *Given* an active `PolarOnlineStreamingBridge` and an offline controller holding shared references, *When* one holder releases or completes an offline operation, *Then* `api.cleanup()`/`shutDown()` is NOT invoked while `refCount > 0`.
• *Given* an active receiving Polar HRM in `DeviceManager`, *When* `findEnabledPolarDevice()` evaluates an unworn secondary Polar sensor, *Then* offline arming skips the unworn sensor; *Given* `DeviceManager == null` or relaxed DB mocks in unit tests, *Then* `findEnabledPolarDevice()` preserves existing test resolution.

**Invariants**: `getActiveSession(polarId)` non-null while bridge connected and `null` post-`shutDown()`; `withGattYieldAndPolarApi` never tears down active bridge sessions; Verity Sense `ACC` mutual exclusion (`REQ-SET-112.3`) and `BTLEHeartRateDevice` `< API 33` fallback preserved; `apiOverride`/`apiFactory` seams preserved; zero UI strings or DB schema bumps.

### REQ-SET-119: Polar Aftermath Retry Sync Lifecycle Safety, Disconnected Stop-Time Fast-Fail & Typed Failure Feedback (`ATT-8969`, refined `ATT-10382`) [Verified]
- **Tests**: `TST-SET-121`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarSyncOutcome.kt`, `PolarRetrySyncCoordinator.kt`, `PolarH10RetrySyncBanner.kt`, `PolarVeritySenseOfflineController.kt`, `PolarH10OfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `TrackOnMapAftermathViewModel.kt`, `WorkoutSummariesTabbedScreen.kt`, `WorkoutList.kt`, `res/values*/strings_devices.xml`
- **Rationale**: Launching `syncPendingPolarWorkout()` inside a Compose composition-bound coroutine scope (`rememberCoroutineScope`) with local `remember` state throws `ForgottenCoroutineScopeException` and flickers the banner when it leaves composition during recomposition or navigation, while `catch (t: Throwable)` swallows `CancellationException` and `TrackOnMapAftermathViewModel` keeps stale HR telemetry after deferred sync. Furthermore, waiting `30–45 s` in `api.waitForConnection(...)` on a disconnected sensor blocks `TrackerService.endWorkout()` and delays the Edit Workout dialog (`ATT-8969`, refining `REQ-SET-109.1`/`.3`, `REQ-SET-106.2`/`.3`, `REQ-SET-105.2`).
- **Description**:
  1. *Non-Composition Retry Sync Scope & State Hoisting (`REQ-SET-119.1`)*: `PolarPendingRetrySyncSection` SHALL NOT execute `syncPendingPolarWorkout(...)` inside a composition-bound UI coroutine scope.
  2. *Non-Composition Retry Sync Scope Dispatch (`REQ-SET-119.2`)*: Tapping *Sync Now* SHALL dispatch onto a lifecycle-safe non-composition supervised background scope (`PolarRetrySyncCoordinator`) outside the composable tree, deduplicating concurrent sync requests per `workoutId`.
  3. *Hoisted Retry Sync Observable State (`REQ-SET-119.3`)*: Sync progress (`isSyncing`), failure copy (`errorMessage`), typed failure reason (`failureReason`), and completion events SHALL be observed from hoisted reactive state keyed by `workoutId` so banner disposal/re-entry never throws `ForgottenCoroutineScopeException` or flickers.
  4. *Cancellation Propagation & Foreign Timeout Classification (`REQ-SET-119.4`)*: `PolarVeritySenseOfflineController` and `PolarH10OfflineController` suspend stop/sync paths SHALL rethrow `CancellationException` while classifying foreign `TimeoutCancellationException` timeouts as `TRANSFER_TIMEOUT` or `SENSOR_UNREACHABLE` by connection phase.
  5. *Aftermath HR Telemetry Graph Refresh (`REQ-SET-119.5`)*: Upon deferred Polar backfill completion for the active workout, `WorkoutSummariesTabbedScreen` and `WorkoutList` (`TrackOnMapAftermathViewModel`) SHALL trigger a reload of detail telemetry (`telemetryPath`, `tracks`, `hrZoneDistribution`) so the Workout Details HR graph updates cleanly.
  6. *Disconnected Stop-Time Fast-Fail (`REQ-SET-119.6`)*: During `stopAndBackfillWorkout()`, when live connection checks confirm the target Polar sensor is disconnected, offline controllers SHALL fast-fail directly into `polarSyncPending`, clear armed state, and release `TrackerService.endWorkout()` promptly.
  7. *Bounded Stop-Time Connection Wait (`REQ-SET-119.7`)*: When a stop-time connection attempt executes, `api.connectToDevice(...)` + `api.waitForConnection(...)` SHALL be bounded by `STOP_CONNECTION_TIMEOUT_MS = 5_000L` independent of `BACKFILL_TIMEOUT_MS` (`45 s` / `30 s`), preserving full PFTP transfer time once connected.
  8. *Controller Helper Modularity (`REQ-SET-119.8`)*: Offline retry state machines and connection timeouts SHALL reside inside Kotlin controller helpers while preserving `TrackerService.java` modularity.
  9. *Typed Sync Failure Classification & Truthful Banner Copy (`REQ-SET-119.9`)*: `PolarSyncOutcome.kt` SHALL define `PolarSyncFailureReason` (`SENSOR_UNREACHABLE`, `TRANSFER_TIMEOUT`, `PROTOCOL_ERROR`, `NO_RECORDING_FOUND`, `UNKNOWN`) and `PolarSyncResult`, returned by `PolarH10OfflineController.stopAndBackfillWorkoutResult()`, `PolarH10OfflineController.syncPendingWorkoutResult()`, and `PolarVeritySenseOfflineController.syncPendingWorkoutResult()`, while preserving backwards-compatible `Boolean`-returning `@JvmStatic`/blocking and suspend wrappers.
  10. *Retry Sync State Failure Reason (`REQ-SET-119.10`)*: `PolarRetrySyncCoordinator.RetrySyncState` SHALL expose `failureReason: PolarSyncFailureReason?` and record non-`SENSOR_UNREACHABLE` stop-time transfer failures in memory (zero DB schema migration).
  11. *Reason-Specific Banner Guidance (`REQ-SET-119.11`)*: `PolarH10RetrySyncBanner` SHALL render reason-specific localized guidance across all 9 locales (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`, zero emojis): preserving wake-the-strap / Blue Sensor Mode copy (`polar_h10_retry_sync_failed` / `polar_verity_retry_sync_failed`) for `SENSOR_UNREACHABLE`, and rendering truthful transfer-timeout, transfer-interrupted, no-recording-found, or generic-sync-failed copy for `TRANSFER_TIMEOUT`, `PROTOCOL_ERROR`, `NO_RECORDING_FOUND`, and `UNKNOWN`.
  12. *Truthful Stop-Time Banner Copy (`REQ-SET-119.12`)*: Stop-time banner descriptions (`polar_h10_retry_sync_desc`, `polar_verity_retry_sync_desc`) SHALL truthfully state that offline heart rate data could not be synced when tracking stopped without falsely asserting that the sensor was asleep or unreachable, while retaining wake-the-strap / Blue Sensor Mode guidance.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with `polarSyncPending = true` in Aftermath, *When* the user taps *Sync Now* and `PolarPendingRetrySyncSection` leaves and re-enters composition mid-sync, *Then* `syncPendingPolarWorkout` completes without `ForgottenCoroutineScopeException`, the banner does not flicker, and `TrackOnMapAftermathViewModel` reloads telemetry so the HR graph updates.
• *Given* a suspend stop/sync call throwing `CancellationException`, *When* executed in `PolarVeritySenseOfflineController` or `PolarH10OfflineController`, *Then* `CancellationException` is rethrown rather than swallowed.
• *Given* an armed Polar Verity Sense or H10 confirmed disconnected in `DeviceManager` (`apiOverride == null`) at workout stop, *When* `stopAndBackfillWorkout()` executes, *Then* `api.waitForConnection()` is skipped, `setPolarSyncPending()` is recorded if `needsBackfill == true`, `isRecordingArmed()` becomes `false`, and `endWorkout()` finishes without a `30–45 s` stall.
• *Given* `api.waitForConnection()` hangs during stop-time backfill, *When* `STOP_CONNECTION_TIMEOUT_MS` (`5_000 ms`) expires, *Then* connection times out gracefully, `setPolarSyncPending()` is persisted if `needsBackfill == true`, and GATT resumes.
• *Given* a pending Polar H10 workout where the sensor connects during "Sync Now" but `fetchExercise()` times out (`TimeoutCancellationException` / `BACKFILL_TIMEOUT_MS`) or throws a PFTP error (`Error: 303`), *When* `PolarRetrySyncCoordinator.startSync()` finishes, *Then* `RetrySyncState.failureReason` is `TRANSFER_TIMEOUT` or `PROTOCOL_ERROR` and `PolarH10RetrySyncBanner` renders transfer-timeout / transfer-interrupted guidance (NOT `polar_h10_retry_sync_failed`).
• *Given* a genuinely sleeping/unreachable Polar H10 failing with `SENSOR_UNREACHABLE`, *When* "Sync Now" fails, *Then* the banner displays the wake-the-strap guidance (`polar_h10_retry_sync_failed`).
• *Given* stop-time backfill failed while connected rather than asleep, *When* the athlete views the Aftermath retry banner, *Then* the banner description does not falsely claim the sensor was asleep at workout stop, and all 9 locales pass `TranslationParityTest`.

**Invariants**: `TrackerService.java <= 3,556` LoC; `PolarVeritySenseOfflineController.kt <= 1,500` LoC; `WorkoutRepository.kt` untouched; zero SQLite DB schema bumps; Verity Sense never writes `WorkoutRr.db` or invokes `HrvPostWorkoutRecomputer`; post-commit single-entry flash cleanup preserved; `apiOverride` and legacy `Boolean` entry points preserved; 100% 9-locale parity with zero emojis.

### REQ-SET-120: Polar Online Bridge Offline-Sync Yield & Bounded `deviceConnecting` Handshake Grace (`ATT-9175`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-122`
- **System Requirement(s)**: `SYSREQ-DEX-007`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`
- **Rationale**: During Polar Verity Sense Aftermath retry sync on Pixel 10 (`ATT-9175`), `PolarOfflineGattCoordinator.withGattYieldAndPolarApi()` paused only `MyBTLEDevice`, leaving `PolarOnlineStreamingBridge`'s reconnect loop, `5 s` `onSearchTimeout()` (`disconnectFromDevice()`), and `12 s` `silentHrWatchdog` running against the shared `PolarBleApi` singleton and causing `45 s` backfill timeouts; additionally, ignoring `deviceConnecting()` aborted live `SESSION_OPENING` `discoverServices()` + 8-feature handshakes at `5 s`.
- **Description**:
  1. *Alias-Aware Ref-Counted Offline GATT Yield & Lock-Free Dispatch (`REQ-SET-120.1`)*: `PolarOfflineGattCoordinator` SHALL maintain per-device alias-aware (`MAC` <-> `8-hex Polar ID`) ref-counted offline GATT yield leases (`isOfflineGattYieldActive()`) and a bridge yield listener registry (`registerOfflineYieldListener` / `unregisterOfflineYieldListener`, cleared in `resetForTesting()`).
  2. *Alias-Aware Ref-Counted Offline GATT Yield & Lock-Free Dispatch (`REQ-SET-120.2`)*: `withGattYieldAndPolarApi()` SHALL acquire the lease on entry, resolve `DeviceManager` via `deviceManagerProvider`, release strictly in `finally` (including on timeout, exception, and `CancellationException`), and dispatch pause/resume callbacks strictly outside coordinator locks without affecting sibling paired Polar sensors (`REQ-SET-118.3`).
  3. *`PolarOnlineStreamingBridge` Pause/Resume & Watchdog Deferral (`REQ-SET-120.3`)*: `PolarOnlineStreamingBridge` SHALL register for offline yield events on lifecycle init and unregister in `shutDown()`.
  4. *`PolarOnlineStreamingBridge` Pause/Resume & Watchdog Deferral (`REQ-SET-120.4`)*: While yielded, it SHALL cancel active `reconnectJob`, `searchTimeoutJob` (under `searchTimeoutLock`), and `silentHrWatchdogJob` (under `silentHrWatchdogLock` without leaking timers or corrupting generation tokens per `REQ-CON-054`).
  5. *`PolarOnlineStreamingBridge` Pause/Resume & Watchdog Deferral (`REQ-SET-120.5`)*: The system SHALL NOT invoke `connectToDevice()`, `disconnectFromDevice()`, or `forceDisconnectDevice()` from `startSearching()`, `scheduleBackoffReconnect()`, `onSearchTimeout()`, `onSilentHrWatchdogTimeout()`, `deviceDisconnected()`, or `blePowerStateChanged(true)`.
  6. *`PolarOnlineStreamingBridge` Pause/Resume & Watchdog Deferral (`REQ-SET-120.6`)*: Upon final lease release (`count -> 0`, `!isShutDown`), it SHALL sync any already-open shared session via `syncAlreadyOpenSessionIfReady(api)` (or re-arm `silentHrWatchdog` if connected without HR packets) or cleanly resume searching/backoff reconnect if disconnected.
  7. *Single-Shot Bounded `deviceConnecting()` Handshake Grace (`REQ-SET-120.7`)*: `PolarOnlineStreamingBridge.sdkCallback` SHALL override `deviceConnecting(polarDeviceInfo)` filtered strictly by `matchesDeviceInfo` across target aliases.
  8. *Single-Shot Bounded `deviceConnecting()` Handshake Grace (`REQ-SET-120.8`)*: When `deviceConnecting` fires during an active search/reconnect attempt (`!isShutDown && !isConnectedFlag && !isOfflineGattYielded()`), it SHALL extend `searchTimeoutJob` (under `searchTimeoutLock` with job-identity cleanup) at most once per attempt to `maxOf(searchTimeoutMsProvider(), connectingHandshakeTimeoutMs)` (`15_000 ms` default, `@VisibleForTesting` injectable), preserving the `5_000 ms` timeout for absent sensors (`REQ-CON-045.1`) and bounded teardown if a live handshake stalls.
  9. *Public Signature & Boundary Stability (`REQ-SET-120.9`)*: `PolarOnlineStreamingBridge.kt` and `PolarOfflineGattCoordinator.kt` SHALL preserve existing constructor and public JVM signatures without SQLite schema bumps or unintended alterations to offline controllers, `DeviceManager.java`, or `TrackerService.java`.
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-118`, `REQ-SET-119`, `REQ-CON-045`, `REQ-CON-050`, `REQ-CON-054` across `PolarOfflineGattCoordinator.kt` and `PolarOnlineStreamingBridge.kt`.
  2. *Historical Origin & Commit Trace*: `ATT-8451` (`14070717`), `ATT-8690` (`34b78941`), `ATT-8714` (`1e7a2f0b`), `ATT-8969` (`8e44039d`), `ATT-9155` (`f7ed7d94`).
  3. *Root Reason for Existing Formulation*: `withGattYieldAndPolarApi()` targeted `MyBTLEDevice.pauseGattOperations()` before `PolarOnlineStreamingBridge` existed; `5 s` `searchTimeoutJob` prevented absent Polar sensors from stalling `DeviceManager`'s sequential queue.
  4. *Preservation of Core Invariants*: Preserves `5 s` absent-sensor timeout (`REQ-CON-045.1`), sibling Polar session isolation (`REQ-SET-118.3`), `PolarOnlineStreamingBridge` constructor/public JVM signatures, `ATT-9155` watchdog generation safety, and `0` edits to `PolarVeritySenseOfflineController.kt` (Lane A `ATT-9154`).

### REQ-SET-122: Dynamic Polar H10 `ACC` Rate Renegotiation (`100 <-> 200 Hz`), Lease-Safe Coordinator Restart & Gap Recovery (`ATT-9346`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-124`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarPmdStreamCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarH10RunningDynamicsEstimator.kt`
- **Rationale**: In live Pixel 10 runs (`ATT-9346`, `2026-11-20_173833`), Polar H10 connected during `BSportType.UNKNOWN` (both at cold launch and after mid-run crash recovery), negotiating `100 Hz` `ACC` (`dt = 10 ms`) once inside `startAccCollection()`. When `BSportType.RUN` activated later, `syncCadenceSensorRegistration()` registered `VERTICAL_OSCILLATION` and `GROUND_CONTACT_TIME` without restarting `StreamSlot.ACC` to `200 Hz`, leaving `CADENCE`/`STRIDES` working via `50 Hz` resampling while `PolarH10RunningDynamicsEstimator`'s `avgDtMs <= 7.5 ms` gate suppressed `100%` of VO/GCT (`0 / 2,742`).
- **Description**:
  1. *Dynamic H10 `ACC` Rate Renegotiation & Session Rate Tracking (`REQ-SET-122.1`)*: `PolarOnlineStreamingBridge` SHALL track per-connection `availableAccRates: Set<Int>` and `activeAccSampleRateHz: Int?` (cleared on disconnect/`shutDown()`), subscribe to `BANALService.MULTISPORT_TRANSITION_INTENT` alongside `BANALService.SPORT_TYPE_CHANGED_BY_USER_INTENT`, and compute `desiredAccRateHz` against `availableAccRates` (`200 Hz` for `!isVeritySense && runActive` when `200` is advertised, else `100`/`50 Hz`; `52 Hz` for Verity Sense).
  2. *Dynamic H10 `ACC` Rate Renegotiation & Session Rate Tracking (`REQ-SET-122.2`)*: When `StreamSlot.ACC` is active and `activeAccSampleRateHz != desiredAccRateHz` while connected and `!isOfflineGattYielded()`, `syncCadenceSensorRegistration()` SHALL request single-flight renegotiation to upgrade `100/50 -> 200 Hz` on `BSportType.RUN` entry (user tap, route select, Tier-3 inference, multisport, or crash-recovery reconnect) and downgrade `200 -> 100/50 Hz` on `RUN` exit.
  3. *Dynamic H10 `ACC` Rate Renegotiation & Session Rate Tracking (`REQ-SET-122.3`)*: If `200 Hz` is absent from `availableAccRates`, `desiredAccRateHz == activeAccSampleRateHz` SHALL be a no-op with zero restart loops.
  4. *Dynamic H10 `ACC` Rate Renegotiation & Session Rate Tracking (`REQ-SET-122.4`)*: Verity Sense SHALL stay at `52 Hz` without renegotiation or VO/GCT registration.
  5. *Dynamic H10 `ACC` Rate Renegotiation & Session Rate Tracking (`REQ-SET-122.5`)*: Mid-run `100/50 -> 200 Hz` upgrades (`runActive == true`) SHALL reset `runningDynamicsEstimator` only while keeping `cadenceEstimatorInstance` and cumulative `mStridesSensor` intact.
  6. *Self-Cancellation-Safe, `ACC_OWNER_ONLINE`-Safe & Teardown-Safe Renegotiation (`REQ-SET-122.6`)*: `PolarPmdStreamCoordinator` SHALL provide a single-flight, non-reentrant `renegotiateSlot(slot, onOldSlotCancelled, stopStreaming, relaunch)` helper executing on a sibling `scope` coroutine so invocations originating inside `processAccData()` (`StreamSlot.ACC` collector) cannot self-cancel renegotiation.
  7. *Self-Cancellation-Safe, `ACC_OWNER_ONLINE`-Safe & Teardown-Safe Renegotiation (`REQ-SET-122.7`)*: `renegotiateSlot()` SHALL cancel the old slot, explicitly execute `onOldSlotCancelled` to release `PolarOfflineGattCoordinator.ACC_OWNER_ONLINE` across aliases (since `cancelSlot()` clears `state.job` prior to cancellation and bypasses `launchStream`'s `onFinalCleanup`), invoke `stopStreaming`, and re-verify `!isShutDownProvider() && isConnectedProvider()` before calling `relaunch` (preserving `REQ-STB-023.3` `DROP_OLDEST` capacity `64` and `REQ-CON-053.2` `ERROR_ALREADY_IN_STATE` recovery).
  8. *Teardown & Yield-Safe Renegotiation Cancellation (`REQ-SET-122.8`)*: `PolarOnlineStreamingBridge` SHALL cancel any in-flight rate renegotiation job atomically on `cancelAllStreams()`, `deviceDisconnected()`, `pauseForOfflineSync()`, and `shutDown()` so delayed restarts never fire post-disconnect or during offline PFTP GATT yield.
  9. *Estimator Gap Reset Recovery (`REQ-SET-122.9`)*: `PolarH10RunningDynamicsEstimator.resetForGap()` SHALL reset `avgDtMs = DEFAULT_DT_MS` (`5.0 ms`) alongside filter state so prior low-rate bursts or `> 500 ms` BLE gaps never skew the `avgDtMs <= 7.5 ms` gate once `200 Hz` resumes.
  10. *End-to-End Running Dynamics Propagation (`REQ-SET-122.10`)*: Post-renegotiation `VERTICAL_OSCILLATION` (`cm`, `5.0..13.0`) and `GROUND_CONTACT_TIME` (`ms`, `140..400`) updates SHALL propagate through `MySensorManager`, `WorkoutSamples.db`, `CSVFileWriter`, and `FitFileWriter` (`mm`/`ms`).
  11. *Public Signature & Schema Stability (`REQ-SET-122.11`)*: `PolarOnlineStreamingBridge.kt` SHALL preserve existing public constructor and JVM method signatures with zero SQLite schema bumps.
- **Acceptance Criteria (Given-When-Then)**: • *Given* Polar H10 connects while `BSportType.UNKNOWN` or `BIKE` is active (`100 Hz` negotiated) and later `BSportType.RUN` becomes active via user intent, `MULTISPORT_TRANSITION_INTENT`, Tier-3 inference inside `processAccData()`, or post-crash reconnect, *When* `syncCadenceSensorRegistration(true)` runs, *Then* `PolarPmdStreamCoordinator.renegotiateSlot(ACC)` runs on a sibling coroutine without self-cancellation, releases and re-acquires `ACC_OWNER_ONLINE`, stops `100 Hz`, restarts `ACC` at `200 Hz` with `DROP_OLDEST` backpressure, preserves cumulative `STRIDES`, and emits valid `VERTICAL_OSCILLATION` (`5.0..13.0 cm`) and `GROUND_CONTACT_TIME` (`140..400 ms`) registered in `MySensorManager` and persisted/exported cleanly.
  • *Given* an active `200 Hz` H10 `RUN` stream switches to `BIKE`, *When* `syncCadenceSensorRegistration(false)` runs, *Then* VO/GCT/cadence sensors unregister and `StreamSlot.ACC` downgrades cleanly back to `100 Hz`.
  • *Given* a renegotiation is in flight when `deviceDisconnected()`, `pauseForOfflineSync()`, `cancelAllStreams()`, or `shutDown()` occurs, *When* the old stream cancels, *Then* the in-flight renegotiation coroutine is cancelled immediately and `startAccStreaming()` MUST NOT be invoked post-disconnect or while offline GATT yield is active.
  • *Given* a Polar device advertising only `50/100 Hz` (no `200 Hz`) or a Polar Verity Sense (`52 Hz`), *When* `BSportType.RUN` activates and `processAccData()` streams continuously, *Then* zero restart loops occur and Verity Sense remains pinned to `52 Hz` without registering VO/GCT.
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-116` (`REQ-SET-116.1`, `REQ-SET-116.2`) and `REQ-CON-053` (`REQ-CON-053.1`) across `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, and `PolarH10RunningDynamicsEstimator.kt`.
  2. *Historical Origin & Commit Trace*: `6be4eb31` (`ATT-8018`), `104a028f` (`ATT-9161`), `ed05d679` (`ATT-9175`), `f8c03d6f` (`ATT-9343`).
  3. *Root Reason for Existing Formulation*: `ATT-8016`/`ATT-8018` avoided `200 Hz` BLE bandwidth outside `RUN` assuming sport settled prior to connect; `ATT-9161` prevented duplicate `launchStream(ACC)` bursts without an explicit rate-renegotiation path.
  4. *Preservation of Core Invariants*: Preserves `ATT-8017` cadence (`strides/min`) & cumulative `STRIDES`, `ATT-9343` `DROP_OLDEST` (`capacity = 64`), `ATT-9161` single-flight `StreamSlot` & `ERROR_ALREADY_IN_STATE` recovery, `ATT-9175` offline GATT yield, Verity Sense `52 Hz` isolation, and `PolarOnlineStreamingBridge.kt <= 1,500` LoC.

### REQ-SET-123: Never-Connected BLE Device Passive Workout Convergence, Scan-Assist Gating & Queue Retry Deduplication (`ATT-9243`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-125`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MyBTLEDevice.java`, `DeviceSearchPeriodicRetryCoordinator.kt`
- **Rationale**: On Pixel 10 field rides (`ATT-9243`, `2026-11-20`), paired BLE sensors left at home (`mHasConnectedInSession == false`) entered the same aggressive `1s -> 2s -> 4s -> 8s -> 16s` `mReconnectRunnable` + `startScanAssistance()` loop as mid-workout disconnects because `MyBTLEDevice.isMidSessionOrWorkoutActive()` returned `true` during `TRACKING`/`PAUSED`, while `DeviceSearchPeriodicRetryCoordinator` re-enqueued keep-alive sensors for tries `2..N` before checking `shouldKeepAliveOnSearchTimeout()`—emitting 54 scan-quota throttle warnings (`>= 4` scans in `30 s`), draining battery, and starving genuine mid-workout disconnect recovery.
- **Description**:
  1. *Session-Connected vs. Never-Connected Search Timeout Convergence & `READY -> TRACKING` Edge (`REQ-SET-123.1`)*: `MyBTLEDevice.mSearchTimeoutRunnable` SHALL preserve `isMidSessionOrWorkoutActive()` (`DetailedDesignParityContractTest`) and distinguish previously session-connected devices (`mHasConnectedInSession == true`) from never-connected paired devices during active workouts (`!mHasConnectedInSession && isMidSessionOrWorkoutActive()`).
  2. *Session-Connected vs. Never-Connected Search Timeout Convergence & `READY -> TRACKING` Edge (`REQ-SET-123.2`)*: When `mHasConnectedInSession == true` and `!mIsShutDown && mState != State.CONNECTED_TO_GATT && mState != State.CONNECTED_WITH_SERVICE`, `mSearchTimeoutRunnable` SHALL retain fast exponential reconnect scheduling (`mReconnectRunnable` via `SensorReconnectBackoffPolicy`: `1s -> 2s -> 4s -> 8s -> 16s -> ... -> finalPeriodMs`), transition `mState = State.DISCONNECTED`, arm `mIsBackgroundReconnecting = true`, ensure passive `autoConnect = true` GATT if `mBluetoothGatt == null`, and release `DeviceManager` via `notifyStopSearching(false)` (`REQ-CON-036`, `REQ-CON-051`, `REQ-CON-052`).
  3. *Session-Connected vs. Never-Connected Search Timeout Convergence & `READY -> TRACKING` Edge (`REQ-SET-123.3`)*: When `!mHasConnectedInSession && isMidSessionOrWorkoutActive()` (`TRACKING` or `PAUSED`) and `!mIsShutDown && mState != State.CONNECTED_TO_GATT && mState != State.CONNECTED_WITH_SERVICE`, `mSearchTimeoutRunnable` SHALL stop active scan assistance, transition `mState = State.DISCONNECTED`, arm `mIsBackgroundReconnecting = true`, cancel any pending `mReconnectRunnable`.
  4. *Session-Connected vs. Never-Connected Search Timeout Convergence & `READY -> TRACKING` Edge (`REQ-SET-123.4`)*: The system SHALL NOT schedule `mReconnectRunnable`, converge to a single OS-managed passive `connectGatt(..., autoConnect = true, ..., TRANSPORT_LE)` handle (replacing any non-`autoConnect` `mBluetoothGatt` opened when Try 1 started in `TrackingMode.READY` before transitioning to `TRACKING`, while preserving an already-open `autoConnect = true` handle), and release `DeviceManager` via `notifyStopSearching(false)`.
  5. *Session-Connected vs. Never-Connected Search Timeout Convergence & `READY -> TRACKING` Edge (`REQ-SET-123.5`)*: When `!isMidSessionOrWorkoutActive()` (`TrackingMode.READY` with `!mHasConnectedInSession`), `mSearchTimeoutRunnable` SHALL preserve existing `disconnectFromGatt()` + `notifyStopSearching(false)` battery bounding (`REQ-CON-036.1`).
  6. *Session-Connected vs. Never-Connected Search Timeout Convergence & `READY -> TRACKING` Edge (`REQ-SET-123.6`)*: Upon subsequent passive `autoConnect = true` connection (`STATE_CONNECTED` with `GATT_SUCCESS`), `mHasConnectedInSession` SHALL transition to `true`.
  7. *Session-Connected vs. Never-Connected Search Timeout Convergence & `READY -> TRACKING` Edge (`REQ-SET-123.7`)*: `mCurrentReconnectDelayMs` SHALL reset to `INITIAL_RECONNECT_DELAY_MS` (`1,000 ms`) so any later mid-workout drop receives full fast exponential recovery and active scan assistance.
  8. *Scan-Assist Gating, `attemptBackgroundReconnect` Timeout Skipping & Never-Connected Disconnect Floor (`REQ-SET-123.8`)*: `MyBTLEDevice.initiateScanAndConnect(boolean allowScanAssist)` SHALL invoke `startScanAssistance(btAdapter)` strictly when `allowScanAssist == true`.
  9. *Scan-Assist Gating, `attemptBackgroundReconnect` Timeout Skipping & Never-Connected Disconnect Floor (`REQ-SET-123.9`)*: `startSearching()` SHALL pass `true` (bounded single initial discovery scan).
  10. *Scan-Assist Gating, `attemptBackgroundReconnect` Timeout Skipping & Never-Connected Disconnect Floor (`REQ-SET-123.10`)*: Whereas `attemptBackgroundReconnect()` SHALL pass `mHasConnectedInSession`, guaranteeing `0` `sScanTimestamps` quota consumption by never-connected background reconnects while preserving scan-assist quota for mid-workout drops (`mHasConnectedInSession == true`) and `BTLEHeartRateDevice` / `BleHrmSilentConnectionWatchdog` `triggerSilentConnectionReconnect()` (`REQ-CON-054`).
  11. *Scan-Assist Gating, `attemptBackgroundReconnect` Timeout Skipping & Never-Connected Disconnect Floor (`REQ-SET-123.11`)*: `MyBTLEDevice.attemptBackgroundReconnect()` SHALL skip scheduling `mSearchTimeoutRunnable` when `!mHasConnectedInSession && isMidSessionOrWorkoutActive()` (passive OS-managed convergence without `5 s` timeout churn, including after `resumeGattOperations()`), while retaining `mSearchTimeoutRunnable` scheduling whenever `mHasConnectedInSession || !isMidSessionOrWorkoutActive()` (session-connected drops and `TrackingMode.READY` retries).
  12. *Scan-Assist Gating, `attemptBackgroundReconnect` Timeout Skipping & Never-Connected Disconnect Floor (`REQ-SET-123.12`)*: In `mGattCallback.onConnectionStateChange()` on `STATE_DISCONNECTED` (or `STATE_CONNECTED && status != GATT_SUCCESS`) when `!mIsShutDown`, if `!mHasConnectedInSession && isMidSessionOrWorkoutActive()`, `MyBTLEDevice` SHALL floor the scheduled `mReconnectRunnable` delay at `>= 60_000 ms` so spurious GATT error `133`/`8` callbacks on absent paired devices during workouts cannot re-trigger aggressive `1s -> 2s -> 4s` retries, while preserving `1s -> 2s -> 4s -> ...` backoff for `mHasConnectedInSession == true` and `TrackingMode.READY` disconnects.
  13. *Keep-Alive Queue Retry Deduplication & `deviceTries` Cleanup (`REQ-SET-123.13`)*: In `DeviceSearchPeriodicRetryCoordinator.handleSearchStoppedForCurrentDevice()`, when `!success`, the coordinator SHALL evaluate `current.shouldKeepAliveOnSearchTimeout()` **before**.
  14. *Keep-Alive Queue Retry Deduplication & `deviceTries` Cleanup (`REQ-SET-123.14`)*: When `!success && current.shouldKeepAliveOnSearchTimeout()` is `true`, the coordinator SHALL call `deviceTries.remove(current)`.
  15. *Keep-Alive Queue Retry Deduplication & `deviceTries` Cleanup (`REQ-SET-123.15`)*: The system SHALL NOT re-enqueue `current` onto `searchQueue` for redundant tries `2..N`.
  16. *Keep-Alive Queue Retry Deduplication & `deviceTries` Cleanup (`REQ-SET-123.16`)*: The system SHALL NOT schedule periodic re-search.
  17. *Keep-Alive Queue Retry Deduplication & `deviceTries` Cleanup (`REQ-SET-123.17`)*: The system SHALL NOT invoke `detachAndGiveUpDevice` — releasing the sequential queue immediately (`3` absent paired BLE sensors perform `3` initial scans total instead of `9`, strictly `<= MAX_SCANS_IN_WINDOW = 4` with `0` quota throttles).
  18. *Keep-Alive Queue Retry Deduplication & `deviceTries` Cleanup (`REQ-SET-123.18`)*: When `current.shouldKeepAliveOnSearchTimeout()` is `false`, existing `tries > 1` decrement + re-enqueue (`searchQueue.addLast(current)`) and periodic re-search / `detachAndGiveUpDevice` invariants (`REQ-CON-036.1`, `REQ-CON-051.2`, `REQ-CON-052.2`) SHALL remain intact.
  19. *Architectural Parity, Contract Symbols & Localization (`REQ-SET-123.19`)*: `DeviceManager.java` and `PolarOnlineStreamingBridge.kt` SHALL remain unmodified while preserving `MyBTLEDevice.MAX_RECONNECT_DELAY_MS == 16000L`, `INITIAL_RECONNECT_DELAY_MS == 1000L`, `MAX_SCANS_IN_WINDOW == 4`, `SCAN_QUOTA_WINDOW_MS == 30000L`, and all `DetailedDesignParityContractTest` symbols.
  20. *Architectural Parity, Monolith Ceilings & Localization (`REQ-SET-123.20`)*: `MyBTLEDevice.MAX_RECONNECT_DELAY_MS == 16000L`, `INITIAL_RECONNECT_DELAY_MS == 1000L`, `MAX_SCANS_IN_WINDOW == 4`, `SCAN_QUOTA_WINDOW_MS == 30000L`, and all `DetailedDesignParityContractTest` symbols SHALL remain intact.
  21. *Architectural Parity, Monolith Ceilings & Localization (`REQ-SET-123.21`)*: `docs/architecture/detailed_design/my_btle_device.md`, `docs/system/sysreq_live_tracking.md`, and `docs/system/system_software_traceability.md` SHALL stay thread-safe `Localization Parity: N/A - no new or modified UI strings`.
- **Acceptance Criteria (Given-When-Then)**: • *Given* `3` absent never-connected paired BLE sensors (`!mHasConnectedInSession`) during `TrackingMode.TRACKING` or `PAUSED`, *When* initial searches time out across the queue, *Then* `DeviceSearchPeriodicRetryCoordinator` removes each sensor from `deviceTries` without re-enqueueing tries `2..3`, each sensor performs at most `1` initial scan (`3 <= 4` in `30 s`, `0` quota throttles), transitions to `State.DISCONNECTED` (`isSearching == false`, `mIsBackgroundReconnecting == true`), holds passive `connectGatt(..., autoConnect = true, ..., TRANSPORT_LE)`, and schedules `0` `mReconnectRunnable` retries.
  • *Given* a never-connected BLE sensor whose Try 1 started in `TrackingMode.READY` (opening `autoConnect = false` GATT) and timed out after transitioning to `TrackingMode.TRACKING`, *When* `mSearchTimeoutRunnable` runs, *Then* the non-`autoConnect` GATT handle is replaced cleanly by passive `connectGatt(..., autoConnect = true, ..., TRANSPORT_LE)` with `0` `mReconnectRunnable` scheduled.
  • *Given* a never-connected paired BLE sensor during `TrackingMode.TRACKING` receives a spurious `STATE_DISCONNECTED` (status `133`/`8`), *When* `onConnectionStateChange` and `attemptBackgroundReconnect()` run, *Then* reconnect delay is floored at `>= 60_000 ms`, `attemptBackgroundReconnect()` skips `mSearchTimeoutRunnable` and `startScanAssistance()` (`0` scans added to `sScanTimestamps`), and re-establishes passive `autoConnect = true`.
  • *Given* a previously connected BLE sensor (`mHasConnectedInSession == true`, including one initially awakened mid-ride via passive `autoConnect = true` or `BTLEHeartRateDevice` silent-HR watchdog), *When* it disconnects mid-workout or times out during reconnect, *Then* fast `1s -> 2s -> 4s -> 8s -> 16s -> ...` backoff, `mSearchTimeoutRunnable`, and active `startScanAssistance()` execute identically to `REQ-CON-036` / `REQ-CON-052` / `REQ-CON-054`.
  • *Given* `TrackingMode.READY` startup with `!mHasConnectedInSession`, *When* an offline sensor times out or disconnects, *Then* `DeviceSearchPeriodicRetryCoordinator` preserves tries `2..N` and periodic re-search / `shutDown()` bounds (`REQ-CON-036.1`, `REQ-CON-052.2`) and `attemptBackgroundReconnect()` retains `mSearchTimeoutRunnable`.
- **Invariants**: `DeviceManager.java <= 1,708` LoC untouched; `PolarOnlineStreamingBridge.kt <= 1,500` LoC untouched; `MyBTLEDevice.MAX_RECONNECT_DELAY_MS == 16000L`, `MAX_SCANS_IN_WINDOW == 4`, `isMidSessionOrWorkoutActive()` preserved; `mGattLock` thread safety preserved; `ATT-9155` `triggerSilentConnectionReconnect()` & `PolarOfflineGattCoordinator` pause/resume preserved; `0` SQLite schema or UI string changes.
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-CON-036` (`REQ-CON-036.1`–`.3`), `REQ-CON-051` (`REQ-CON-051.1`–`.2`), and `REQ-CON-052` (`REQ-CON-052.1`–`.2`) across `MyBTLEDevice.java`, `DeviceSearchPeriodicRetryCoordinator.kt`, and `docs/architecture/detailed_design/my_btle_device.md`.
  2. *Historical Origin & Commit Trace*: `3dc19303` (`ATT-7755`), `d2209175` (`ATT-8998`), `6bb37af4` (`ATT-8965`), `f7ed7d94` (`ATT-9155`).
  3. *Root Reason for Existing Formulation*: `ATT-7755` included `TRACKING`/`PAUSED` inside `isMidSessionOrWorkoutActive()` so sensors turned on mid-ride could auto-connect without manual re-search, and `ATT-8998` preserved that branch while unblocking `mSearchQueue`—inadvertently subjecting never-connected absent paired sensors to active `1s -> 2s -> 4s` scan-assist loops and redundant queue tries `2..N`.
  4. *Preservation of Core Invariants*: Session-connected mid-workout drops retain fast `1s -> 2s -> 4s -> 8s -> 16s -> ...` backoff + active scan-assist; never-connected active-workout sensors retain OS-managed passive `autoConnect = true` (zero active scans, zero queue deadlock, automatic upgrade to session-connected once woken mid-ride); `READY` offline startup battery bounding and `ATT-9155` silent-HR watchdog recovery remain 100% intact.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-12-29 | Lane 2 Author (`ATT-10256`, `--as agent1`) | `ATT-10256` | Split oversized `req_settings_profiles.md` (> 4,000 lines) into compliant `part1`/`part2` sub-shards (`REQ-PRO-093.3`, `REQ-PRO-127.3`). |
