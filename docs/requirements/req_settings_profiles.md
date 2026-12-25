# Living Requirements: Settings, Profiles & Localization

**Document ID**: `DOC-REQ-SET`  
**Version**: 1.0.161  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW51 @ d05af810  
**Working-Tip-State**: Reviewed (delta since d05af810)  

**Domain**: `settings_profiles`  
**Prefixes**: `LOC`, `MON`, `PRI`, `SET`  
**Scope**: Athlete settings, bike/sensor profiles, privacy zones, data stores, monetization, and 9-locale parity.  
**Total Requirements**: 155

---

## 1. Settings Navigation, Preferences & DataStore Architecture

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

### REQ-SET-124: Shared `CscRevolutionTracker` Extraction & Unsigned `UINT16` Event-Time Rollover Preservation (`ATT-6042`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-126`
- **System Requirement(s)**: `SYSREQ-TRK-002`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `CscRevolutionTracker.kt`, `BTLEBikeDevice.java`, `BTLEBikePowerDevice.java`
- **Rationale**: `BTLEBikeDevice.java` and `BTLEBikePowerDevice.java` duplicated `9` wheel/crank state fields, `MAX_IDENTICAL = 4`, `unregisterSensors()` resets (`REQ-CON-024`, `ATT-6162`), and overlapping delta math differing only in wheel time resolution (`1024 Hz` vs `2048 Hz`), null-sensor guards, and `notifyWheelRevolutions`. Furthermore, guarding with `eventTime > mLastEventTime` drops one valid sample on every `UINT16` timer rollover (`32 s` CPS / `64 s` CSC) as identical time.
- **Description**:
  1. *Pure-JVM `CscRevolutionTracker` & Parameterization (`REQ-SET-124.1`)*: `CscRevolutionTracker(wheelTimeResolution: Int, crankTimeResolution: Int = 1024, maxIdenticalTicks: Int = 4)` (pure JVM under `banalservice/devices/bluetooth_le/`, `0` `android.*` dependencies) SHALL encapsulate wheel/crank baseline state (`last*Valid`, `initWheelRevs`, `last*Revs`, `last*EventTime`, `identical*Time`) and `reset()`.
  2. *Pure-JVM `CscRevolutionTracker` & Parameterization (`REQ-SET-124.2`)*: `BTLEBikeDevice` SHALL instantiate with `wheelTimeResolution = 1024` (`0x2A5B` CSC).
  3. *Pure-JVM `CscRevolutionTracker` & Parameterization (`REQ-SET-124.3`)*: `BTLEBikePowerDevice` SHALL instantiate `CscRevolutionTracker` with `wheelTimeResolution = 2048` (`0x2A63` CPS), while both `BTLEBikeDevice` and `BTLEBikePowerDevice` use `crankTimeResolution = 1024` and `maxIdenticalTicks = 4`.
  4. *Modular `UINT16` Event-Time Rollover & Counter Wrap Handling (`REQ-SET-124.4`)*: Both wheel and crank processing SHALL compute `timeDiff = (eventTime - lastEventTime) & 0xFFFFL` so `UINT16` timer rollovers (e.g., `65000 -> 500`, `timeDiff = 1036`) evaluate normally without dropping the wrap sample, while `timeDiff == 0L` increments `identical*Time` and triggers identical-time coasting (`0.0` speed / `null` pace, or `0.0` cadence) once `identical*Time >= maxIdenticalTicks` (`4`).
  5. *Modular `UINT16` Event-Time Rollover & Counter Wrap Handling (`REQ-SET-124.5`)*: Wheel evaluations SHALL compute `UINT32` modular deltas (`& 0xFFFFFFFFL`) for `revDiff` and cumulative distance, omit `mPaceSensor` update when `revDiff == 0L` (preventing `Infinity`), and preserve `REQ-CON-024` crank `UINT16` masking (`& 0xFFFFL`), floating-point cadence `(60.0 * revDiff * crankTimeResolution) / timeDiff`, and `0.0..250.0` rpm plausibility gate.
  6. *Modular `UINT16` Event-Time Rollover & Counter Wrap Handling (`REQ-SET-124.6`)*: Baseline `last*Revs`, `last*EventTime`, and `last*Valid = true` SHALL update unconditionally on every processed packet.
  7. *Driver Delegation, Null-Sensor Guards & Disconnect Reset (`REQ-SET-124.7`)*: `BTLEBikeDevice` and `BTLEBikePowerDevice` SHALL delegate wheel/crank packets to `CscRevolutionTracker` and override `unregisterSensors()` to call `super.unregisterSensors()` and `tracker.reset()`.
  8. *Driver Delegation, Null-Sensor Guards & Disconnect Reset (`REQ-SET-124.8`)*: `BTLEBikeDevice` SHALL preserve null-sensor guards (`mSpeedSensor != null`, `mCadenceSensor != null` for `BTLEBikeSpeedDevice` / `BTLEBikeCadenceDevice`) and `mMySensorManager.notifyWheelRevolutions(revDiff, cumulativeWheelRevs, System.currentTimeMillis())` on `timeDiff > 0` wheel updates (`BTLEBikePowerDevice` retains `mIs*Supported` gates and omits `notifyWheelRevolutions`).
  9. *Preserved Guarantees & Localization (`REQ-SET-124.9`)*: Bike speed and cadence processing SHALL preserve all `REQ-CON-024` (`ATT-6162`), `REQ-CON-002`, and `REQ-CON-014` guarantees alongside existing protected sensor fields and signatures (`Localization Parity: N/A`).
- **Localization Parity**: `N/A - no new or modified UI strings` (`0` edits to `res/values*/strings*.xml`)
**Acceptance Criteria (Given-When-Then)**:
• *Given* `CscRevolutionTracker` (or `BTLEBikeDevice` / `BTLEBikePowerDevice`) with `lastEventTime = 65000`, *When* a measurement arrives with rolled-over `eventTime = 500`, *Then* `timeDiff = 1036` is computed positively and the speed/distance or cadence sample is emitted normally without being discarded as identical time.
• *Given* `BTLEBikeDevice` (`1024 Hz`) and `BTLEBikePowerDevice` (`2048 Hz`), *When* wheel/crank packets (including `UINT16` crank wrap `65535 -> 1`, `> 250 rpm` spike, `MAX_IDENTICAL = 4` identical timestamps, single-sensor `SpeedDevice`/`CadenceDevice` null-sensor subsets) or `unregisterSensors()` occur, *Then* both delegate cleanly to `CscRevolutionTracker` with exact `ATT-6162` & `TST-CON-005` parity.

**Invariants**: `wheelTimeResolution` (`1024` vs `2048`); `crankTimeResolution = 1024`; `MAX_IDENTICAL = 4`; `0.0..250.0` rpm gate; `revDiff != 0` pace guard; unconditional baseline update; `notifyWheelRevolutions` on `BTLEBikeDevice` only; null-sensor guards intact; `0` `strings*.xml` edits.

### REQ-SET-125: Workout Details Polar Retry Sync Unpaired Sensor Detection, Action Guard & Localized Hint (`ATT-9509`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-127`
- **System Requirement(s)**: `SYSREQ-DEX-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `DeviceDataRepository.kt`, `PolarH10RetrySyncBanner.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `strings_devices.xml`
- **Rationale**: During PO testing of `ATT-9175` (Pixel 10, `2026-11-21`), unpairing a Polar Verity Sense or H10 before/during post-workout sync left *"Jetzt synchronisieren"* enabled on the Aftermath retry banner; tapping it triggered a futile BLE sync and failed with a generic error instead of explaining that the target sensor is currently unpaired (refining `REQ-SET-106.2`, `REQ-SET-109.3`, `REQ-SET-119.1`).
- **Description**:
  1. *Encapsulated Live Paired-State Query (`REQ-SET-125.1`)*: `DeviceDataRepository` SHALL expose `isPolarRetrySensorPaired(polarDeviceId: String?, isVeritySense: Boolean): Boolean` performing a live query against its private `devicesDatabaseManager` that explicitly verifies `isPaired(dev.id)` (`PAIRED > 0`, never trusting unfiltered cache rows with `PAIRED = 0`) across `DeviceType.HRM` + `Protocol.BLUETOOTH_LE` sensors.
  2. *Encapsulated Live Paired-State Query (`REQ-SET-125.2`)*: When `polarDeviceId` is non-blank, matching SHALL evaluate MAC address, `PolarOfflineCapabilityStore.getPolarDeviceId(context, mac)`, `PolarOfflineGattCoordinator.extractPolarId(...)`, and device name so an unpaired Verity Sense is never masked by a paired H10 (and vice versa).
  3. *Encapsulated Live Paired-State Query (`REQ-SET-125.3`)*: Strictly when `polarDeviceId.isNullOrBlank()`, family fallback SHALL evaluate `isPolarVeritySenseDevice` / `isPolarH10Device` passing `manufacturer` alongside `name` and `macAddress`.
  4. *Encapsulated Live Paired-State Query (`REQ-SET-125.4`)*: `DeviceDataRepository` SHALL NOT expose `*DatabaseManager` or `Cursor` getters (`Rule 8.7`).
  5. *Encapsulated Live Paired-State Query (`REQ-SET-125.5`)*: `DevicesDatabaseManager.java` & `WorkoutRepository.kt` SHALL remain untouched.
  6. *Aftermath `polarDeviceId` Forwarding & Reactive Re-Evaluation (`REQ-SET-125.6`)*: Both `TrackOnMapScreen.kt` and `WorkoutDetailTabbedContent.kt` SHALL forward `workoutData.polarDeviceId` to `PolarPendingRetrySyncSection`.
  7. *Aftermath `polarDeviceId` Forwarding & Reactive Re-Evaluation (`REQ-SET-125.7`)*: `PolarPendingRetrySyncSection` SHALL observe `DeviceDataRepository.allDevices` AND `Lifecycle.Event.ON_RESUME` ticks with `initialValue = null` (preventing Frame-0 false-unpaired flicker before async I/O completes per `docs/coding_standards.md` §5.10).
  8. *Aftermath `polarDeviceId` Forwarding & Reactive Re-Evaluation (`REQ-SET-125.8`)*: The system SHALL NOT unmount `WorkoutDetailTabbedContent` (§5.9).
  9. *Unpaired Banner Guard, Semantic Hint & Re-Pair Recovery (`REQ-SET-125.9`)*: While `isSensorPaired == false`, `PolarH10RetrySyncBanner` SHALL disable *"Jetzt synchronisieren"* (`enabled = !isSyncing && isSensorPaired`), keep *"Ignorieren"* (`Dismiss`) enabled (`enabled = !isSyncing`), and render a clear localized unpaired hint (semantic warning/error styling with a Material vector icon, zero inline Unicode emojis per `docs/design_guidelines.md` §5.4 & `ATT-5400`) taking precedence over any stale generic `errorMessage`.
  10. *Unpaired Banner Guard, Semantic Hint & Re-Pair Recovery (`REQ-SET-125.10`)*: Once the target sensor is re-paired (detected via `allDevices` or `ON_RESUME`), the unpaired hint SHALL clear.
  11. *Unpaired Banner Guard, Semantic Hint & Re-Pair Recovery (`REQ-SET-125.11`)*: *"Jetzt synchronisieren"* SHALL re-enable automatically.
  12. *9-Locale Localization Parity & Monolith Ceilings (`REQ-SET-125.12`)*: `polar_h10_retry_sync_unpaired_hint` and `polar_verity_retry_sync_unpaired_hint` SHALL be localized across all 9 `app/src/main/res/values*/strings_devices.xml` locales (`EN, DE, ES, FR, IT, JA, NL, PL, PT`) with zero inline emojis and verified by `TranslationParityTest`.
  13. *9-Locale Localization Parity & Monolith Ceilings (`REQ-SET-125.13`)*: All modified files SHALL stay strictly within `ArchitectureConformanceContractTest` monolith caps with zero direct `DevicesDatabaseManager` imports under `ui/aftermath/`.
- **Localization Parity**: 9/9 locales (`EN, DE, ES, FR, IT, JA, NL, PL, PT`) via `app/src/main/res/values*/strings_devices.xml` (`polar_h10_retry_sync_unpaired_hint`, `polar_verity_retry_sync_unpaired_hint`)
**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with `polarSyncPending == true` whose target Polar Verity Sense or H10 is unpaired (`PAIRED = 0`) or deleted in `DevicesDatabaseManager` (even if a sibling Polar model remains paired), *When* the athlete opens Workout Details, *Then* *"Jetzt synchronisieren"* is disabled, *"Ignorieren"* remains enabled, and the model-specific localized unpaired hint is displayed (taking precedence over any stale generic error).
• *Given* the same Workout Details banner showing the unpaired hint, *When* the athlete pairs the target Polar sensor again and returns (`allDevices` update or `ON_RESUME`), *Then* the unpaired hint disappears, *"Jetzt synchronisieren"* re-enables, and tapping it launches `PolarRetrySyncCoordinator.startSync(...)` normally.
• *Given* a workout opening before the initial async pairing query completes (`initialValue = null`), *When* Frame 0 renders, *Then* no false unpaired hint or disabled-button flicker occurs.

**Invariants**: `PolarRetrySyncCoordinator` non-composition scope (`REQ-SET-119.1`) intact; sibling Polar isolation (`REQ-SET-118.3`) preserved; `Dismiss` enabled whenever `!isSyncing` (`REQ-SET-106.4`); `DevicesDatabaseManager.java` (`1,669/1,671`) and `WorkoutRepository.kt` (`4,986/5,117`) untouched; `0` direct DB calls in `ui/aftermath/`; `0` DB schema bumps; `9/9` locale parity (`TranslationParityTest`).

### REQ-SET-126: Polar Verity Sense Workout PPI Gating, Stale/Flatline HR & RR Clearing & Health-Aware Primary HR Arbitration (`ATT-9345`, refined `ATT-10903`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-128`, `TST-SET-155`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-012`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarHrStreamHealthMonitor.kt`, `PrimaryHrSensorArbitrator.kt`, `HrSensorHealthProvider.kt`, `PolarOnlineStreamingBridge.kt`, `PolarPmdStreamCoordinator.kt`, `MySensorManager.java`, `BTLEHeartRateDevice.java`, `my_btle_device.md`
- **Rationale**: On Pixel 10 (`ATT-9345`, run `_id = 2422`, Polar H10 + Polar Verity Sense both with `polarLiveImuEnabled = 1`), unconditional Verity Sense `startPpiStreaming()` during active running caused Verity Sense optical HR to freeze identically at `79 bpm` (`2,738/2,742 s`) and `RR_INTERVAL` to latch at `659 ms` (`919 s`, `100%` HRV artifact rate), while `MySensorManager`'s first-connected-wins `peekFirst()` bound canonical `SensorType.HR` to frozen Verity Sense over healthy Polar H10 (`95–159 bpm`, avg `146.5 bpm`), corrupting workout HR summaries, zones, and `EFFICIENCY_FACTOR`.
- **Description**:
  1. *Verity Sense Workout PPI Gating & Explicit Firmware Stop (`REQ-SET-126.1`)*: `PolarOnlineStreamingBridge` SHALL gate Polar Verity Sense `startPpiStreaming()` strictly to `polarPpiEnabled == true` and non-workout resting modes (`mode != TrackingMode.TRACKING && mode != TrackingMode.PAUSED`), preserving resting `READY` / `MorningHrvCheck` optical PPI streaming (`REQ-HRV-051`) while preventing optical PPG pipeline contention during active workouts (`TRACKING`/`PAUSED`).
  2. *Verity Sense Workout PPI Gating & Explicit Firmware Stop (`REQ-SET-126.2`)*: Upon receiving `TrainingApplication.TRACKING_STATE_CHANGED` entering `TRACKING` or `PAUSED`, the bridge SHALL cancel `StreamSlot.PPI` and explicitly invoke `api.stopStreaming(sessionId, PmdMeasurementType.PPI)` without interrupting `HR`, `ACC`, or `GYRO` streams; upon returning to `READY` (while connected and not yielded), Verity Sense MAY cleanly resume resting PPI streaming.
  3. *Stale/Flatline HR & RR Clearing & Recovery (`REQ-SET-126.3`)*: Pure-JVM `PolarHrStreamHealthMonitor` (integrated into `PolarOnlineStreamingBridge` and `BTLEHeartRateDevice`) SHALL ensure `silentHrWatchdog` is NEVER disarmed by `sample.hr <= 0` or lost contact (`contactStatusSupported && !contactStatus`).
  4. *Stale/Flatline HR & RR Clearing & Recovery (`REQ-SET-126.4`)*: On `hr <= 0` or lost contact persistence (`>= 10 s`) or HR packet silence (`>= 15 s`), the sensor SHALL clear `mHeartRateSensor.newValue(null)` and `mRrIntervalSensor?.newValue(null)` (preventing infinite last-value latching of `79 bpm` / `659 ms`).
  5. *Stale/Flatline HR & RR Clearing & Recovery (`REQ-SET-126.5`)*: On sustained `ARTIFACT_GAP`-only PPI/RR bursts (`>= 10 s` without an `ARTIFACT_NORMAL` beat), `mRrIntervalSensor?.newValue(null)` SHALL clear.
  6. *Stale/Flatline HR & RR Clearing & Recovery (`REQ-SET-126.6`)*: On sustained constant-value HR flatline (`>= 60 s` identical `hr > 0` without ±1 bpm variation) or rolling `>= 95%` optical HRV artifact saturation, the monitor SHALL flag the HRM stream as degraded, trigger cooldown-bounded recovery (explicitly stopping Verity `PPI` if active and re-subscribing `StreamSlot.HR` without disturbing `ACC`/`GYRO`), and notify `MySensorManager.reevaluatePrimaryHrSensor()`.
  7. *Health- & Modality-Aware Primary `HR` Arbitration (`REQ-SET-126.7`)*: Pure-JVM `PrimaryHrSensorArbitrator` + lock-free `HrSensorHealthProvider` integrated into `MySensorManager` (`SensorType.HR`) SHALL order registered `SensorType.HR` candidates deterministically by `(healthTier [HEALTHY (0) < DEGRADED (1) < STALE_OR_NULL (2)], modalityTier [ECG (0) < ANT+ (1) < Optical PPG (2) < Other (3)], registrationOrder)`.
  8. *Health- & Modality-Aware Primary `HR` Arbitration (`REQ-SET-126.8`)*: Any `HEALTHY` HRM SHALL take precedence over any `DEGRADED` (flatlined / `>= 95%` optical artifact / never-emitted) or `STALE_OR_NULL` HRM regardless of registration order or modality.
  9. *Health- & Modality-Aware Primary `HR` Arbitration (`REQ-SET-126.9`)*: Among `HEALTHY` candidates, ECG chest straps (Polar H10) SHALL strictly beat optical PPG armbands (Polar Verity Sense).
  10. *Health- & Modality-Aware Primary `HR` Arbitration (`REQ-SET-126.10`)*: When ALL registered HR sensors are `STALE_OR_NULL`, `PrimaryHrSensorArbitrator` SHALL still return the highest-modality sensor (preventing spurious `ProxySensor` unbinding / `mSensorsSensor` drops while stale sensors emit `null`).
  11. *Lock-Free Health Reads Inside Sensor Manager (`REQ-SET-126.11`)*: `HrSensorHealthProvider` reads executed inside `MySensorManager` monitor locks SHALL remain strictly lock-free (`@Volatile`/atomic) to prevent lock-order inversions.
  12. *Out-of-Lock Primary HR Re-Arbitration (`REQ-SET-126.12`)*: `ProxySensor.setSourceSensor(...)` SHALL be invoked strictly outside `MySensorManager` monitor locks (`REQ-SEN-021.3`), re-arbitrating immediately on registration, health degradation, or recovery.
  13. *Public Signature & Detailed Design Parity (`REQ-SET-126.13`)*: `PolarOnlineStreamingBridge.kt` SHALL preserve public constructor and JVM signatures alongside updated detailed design documentation in `docs/architecture/detailed_design/my_btle_device.md` without modifying sibling persistence/tracking services.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-HRV-051` (`ATT-9176`), `REQ-CON-054` (`ATT-9155`), `REQ-SET-122` (`ATT-9346`), `REQ-TRK-085` (`ATT-8706`), and `REQ-SEN-021.3` across `PolarOnlineStreamingBridge.kt`, `MySensorManager.java`, and `BTLEHeartRateDevice.java`.
  2. *Historical Origin & Commit Trace*: `ATT-9176` (`32ca4857`), `ATT-9177` (`b899a864`), `ATT-9155` (`f7ed7d94`), `ATT-9346` (`939725f4`), `ATT-8706` (`7dcca5e7`).
  3. *Root Reason for Existing Formulation*: `ATT-9176` enabled Verity Sense `startPpiStreaming` across all readiness hooks for resting Morning HRV checks without gating against `TrackingMode.TRACKING`/`PAUSED`, and `MySensorManager` historically assumed a single `DeviceType.HRM` per session.
  4. *Preservation of Core Invariants*: Preserves resting `READY`/`IDLE` Verity Sense PPI streaming for Morning HRV (`REQ-HRV-051`, `ATT-9177`), H10 `100 <-> 200 Hz` `ACC` renegotiation (`REQ-SET-122`), `PolarOnlineStreamingBridge` constructor/public JVM signatures, `REQ-SEN-021.3` lock-free `ProxySensor` dispatch, `ATT-9155` initial silent-HR watchdog generation guards, and `0` edits to `DeviceManager.java`/`TrackerService.java`.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a Polar Verity Sense connected with `polarLiveImuEnabled = true` in `TrackingMode.READY`, *When* `FEATURE_POLAR_ONLINE_STREAMING` is ready, *Then* `startPpiStreaming` runs for resting HRV (`REQ-HRV-051`), and *When* `TrackingMode` transitions to `TRACKING` or `PAUSED` via `TRACKING_STATE_CHANGED`, *Then* `StreamSlot.PPI` cancels and `api.stopStreaming(sessionId, PmdMeasurementType.PPI)` executes while `HR`, `ACC`, and `GYRO` continue uninterrupted.
• *Given* an active HRM emitting `sample.hr <= 0` / lost contact, going silent (`> 15 s`), latching a constant HR (`>= 60 s`), or emitting only `ARTIFACT_GAP` PPI beats (`>= 10 s`), *When* evaluated by `PolarHrStreamHealthMonitor`, *Then* `silentHrWatchdog` is not disarmed on `hr <= 0`, stale HR/RR clear to `null` instead of latching `79 bpm`/`659 ms`, flatlined/saturated streams mark degraded + trigger bounded recovery, and `MySensorManager.reevaluatePrimaryHrSensor()` runs.
• *Given* Polar Verity Sense (optical PPG) registered BEFORE Polar H10 (ECG), *When* both are healthy, *Then* canonical `SensorType.HR` binds to Polar H10; *When* Polar H10 goes stale/disconnects while Verity Sense is healthy, *Then* canonical `HR` fails over to Verity Sense; *When* Verity Sense freezes at `79 bpm` or saturates at `>= 95%` artifact rate while H10 is healthy, *Then* canonical `HR` selects Polar H10; *When* all HRMs are stale, *Then* `ProxySensor` remains bound to highest-modality HRM emitting `null`.

**Invariants**: Resting `READY` Verity PPI preserved (`REQ-HRV-051`); H10 `200 Hz` `ACC` renegotiation preserved (`REQ-SET-122`); `PolarOnlineStreamingBridge.kt <= 1,500` LoC with unchanged public JVM signatures; lock-free `HrSensorHealthProvider` + outside-lock `ProxySensor.setSourceSensor` (`REQ-SEN-021.3`); `0` edits to `DeviceManager.java`, `TrackerService.java`, `DevicesDatabaseManager.java`, `PolarVeritySenseOfflineController.kt`; `0` UI string changes.

### REQ-SET-127: `EditWorkoutScreen` Immediate Polar Pending Retry Sync Banner, Dismiss Persistence & Post-Sync Refresh (`ATT-9174`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-129`
- **System Requirement(s)**: `SYSREQ-DEX-007`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `EditWorkoutScreen.kt`, `EditWorkoutViewModel.kt`, `PolarH10RetrySyncBanner.kt`
- **Rationale**: After stopping a workout while Polar Verity Sense or Polar H10 is disconnected, stop-time fast-fail (`ATT-8969`) opens `EditWorkoutScreen` directly. Mounting `PolarPendingRetrySyncSection` directly at the top of `EditWorkoutDialog` lets the athlete reconnect and tap **"Sync Now"** (or **"Dismiss"**) immediately without closing Edit Workout and navigating to Workout Details first (refining `REQ-SET-106.2`, `REQ-SET-109.3`, `REQ-SET-119.1`, `REQ-SET-125`).
- **Description**:
  1. *Immediate Banner Mounting & Flush Geometry (`REQ-SET-127.1`)*: `EditWorkoutDialog` (`EditWorkoutScreen.kt`) SHALL mount `PolarPendingRetrySyncSection` directly at the top of its content column (below any Diagnostic Warning Card and above the Workout Name field) whenever `workoutData?.polarSyncPending == true`, forwarding `workoutId`, `polarExerciseId`, `polarDeviceId`, `outerPadding = PaddingValues(0.dp)` (aligning flush with the bottom-sheet form controls while preserving the default `16.dp`/`8.dp` outer padding for `TrackOnMapScreen` and `WorkoutDetailTabbedContent`), and assigning the semantic test tag `EditWorkoutTestTags.POLAR_RETRY_SYNC_BANNER`.
  2. *Immediate Banner Mounting & Flush Geometry (`REQ-SET-127.2`)*: When `polarSyncPending == false`, the banner SHALL NOT render.
  3. *Immediate Banner Mounting & Flush Geometry (`REQ-SET-127.3`)*: Unpaired-sensor detection, disabled **"Sync Now"**, localized unpaired hint, and reactive re-pair recovery (`REQ-SET-125`) SHALL work identically inside `EditWorkoutScreen`.
  4. *Lifecycle-Safe Sync & Race-Free Dismiss (`REQ-SET-127.4`)*: Tapping *Sync Now* SHALL dispatch through the non-composition `PolarRetrySyncCoordinator.startSync(...)` coordinator (`REQ-SET-119.1`).
  5. *Lifecycle-Safe Sync & Race-Free Dismiss (`REQ-SET-127.5`)*: Tapping **"Dismiss"** SHALL clear coordinator state and invoke `EditWorkoutViewModel.dismissPolarSyncPending()`, which immediately clears `polarSyncPending = false` in editor state, guards against stale `repository.allWorkouts` emissions (`userDismissedPolarSyncPending`), and persists `POLAR_SYNC_PENDING = 0` via `WorkoutRepository.dismissPolarSyncPending(workoutId)`.
  6. *Post-Sync Summary Refresh & User-Edit / Export Preservation (`REQ-SET-127.6`)*: `EditWorkoutViewModel` SHALL observe `PolarRetrySyncCoordinator.completedWorkoutEvents` and call `repository.refreshWorkout(workoutId)` when `completedWorkoutId == workoutId`.
  7. *Post-Sync Summary Refresh & User-Edit / Export Preservation (`REQ-SET-127.7`)*: Reactive telemetry refresh (`mergeTelemetryPreservingUserEdits`) SHALL update workout summary stats and hide the banner (`polarSyncPending = false`) upon completion while strictly preserving all 19 user-editable metadata fields and preserving existing `WorkoutPostProcessingCoordinator` / controller export gating and re-export behavior.
- **Localization Parity**: `N/A - 0 string changes` (reuses existing 9/9 localized Polar retry sync & unpaired hint strings in `strings_devices.xml`)
**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with `polarSyncPending == true` (initially or set reactively after stop-time fast-fail), *When* `EditWorkoutScreen` is open, *Then* `PolarPendingRetrySyncSection` renders at the top of the sheet with model-specific H10/Verity/unpaired copy; *When* `polarSyncPending == false`, *Then* the banner is hidden.
• *Given* the banner is visible with a paired sensor, *When* the user taps **"Sync Now"** and sync completes, *Then* `PolarRetrySyncCoordinator` runs independently of composition, `EditWorkoutViewModel` refreshes workout telemetry via `repository.refreshWorkout(workoutId)`, the banner hides, and unsaved editor fields remain intact.
• *Given* the banner is visible, *When* the user taps **"Dismiss"**, *Then* the banner hides immediately, `repository.dismissPolarSyncPending(workoutId)` persists `polarSyncPending = 0`, and stale `allWorkouts` snapshots do not resurrect the banner.

**Invariants**: `PolarRetrySyncCoordinator` non-composition scope intact (`REQ-SET-119.1`); `ATT-9509` unpaired hint & reactivity intact (`REQ-SET-125`); `REQ-TRK-091.2` 19-field user-edit preservation intact; `TrackOnMapScreen`/`WorkoutDetailTabbedContent` default outer padding unchanged; `0` monolith files touched; `0` string edits.

### REQ-SET-129: Polar Retry Sync Linearizable Bridge Yield Quiescence, Mid-Wait Disconnect Recovery & Mid-Discovery Feature Readiness (`ATT-9612`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-131`
- **System Requirement(s)**: `SYSREQ-DEX-007`, `SYSREQ-TRK-002`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarOnlineStreamingBridge.kt`, `PolarOfflineGattCoordinator.kt`, `PolarH10OfflineController.kt`, `PolarVeritySenseOfflineController.kt`, `my_btle_device.md`
- **Rationale**: On Pixel 10 (`ATT-9612`, Workout `2431`, Polar Verity Sense `24825632`), tapping Aftermath *Sync Now* raced with an in-flight `PolarOnlineStreamingBridge` reconnect (`10:57:06.331` `extending handshake timeout to 15000ms`), resulting in a mid-sync `BluetoothGatt.disconnect()/refresh()/close()` teardown (`10:57:36.337`) followed by a `45,000 ms` hang in single-shot `connectWithinTimeout()` (`10:58:06.672`, reconnecting `31 ms` later on yield release) and an Attempt 2 failure during `10–15 s` 8-feature GATT discovery (`10:58:11`).
- **Description**:
  1. *Linearizable `PolarOnlineStreamingBridge` Yield Quiescence (`REQ-SET-129.1`)*: `PolarOnlineStreamingBridge` SHALL serialize its GATT-mutating lifecycle actions (`onSearchTimeout()` `disconnectFromDevice()`, `connectPersistentSession()` `connectToDevice()`, and `onSilentHrWatchdogTimeout()` `DISCONNECT_AND_RECONNECT` `forceDisconnectDevice()`) under `gattActionLock`, re-checking `!isShutDown.get() && !isOfflineGattYielded()` before touching `polarApi`.
  2. *Linearizable `PolarOnlineStreamingBridge` Yield Quiescence (`REQ-SET-129.2`)*: `pauseForOfflineSync()` SHALL cancel `reconnectJob`, `searchTimeoutJob`, `silentHrWatchdog`, `hrStalenessTimer`, and `streamCoordinator` renegotiations and acquire `gattActionLock` as a quiescence barrier before returning to `withGattYieldAndPolarApi()` so zero late bridge teardowns or competing connects fire during active offline sync.
  3. *Disconnect-Recovering & In-Flight-Reusing `connectWithinTimeout()` (`REQ-SET-129.3`)*: `PolarOfflineGattCoordinator.multiplexerCallback` SHALL track alias-aware `connectingDeviceIds` (`isDeviceConnecting()`, cleared on `deviceConnected`, `deviceDisconnected`, `blePowerStateChanged(false)`, `forceDisconnectDevice`, and `resetForTesting()`).
  4. *Disconnect-Recovering & In-Flight-Reusing `connectWithinTimeout()` (`REQ-SET-129.4`)*: On managed APIs (`isManagedApi(api)`), `connectWithinTimeout(api, polarId, timeoutMs)` SHALL return `true` immediately when `isDeviceConnected(polarId)`, register a `finally`-cleaned transient multiplexer listener for `deviceConnected`/`deviceDisconnected`, await an already in-flight handshake without duplicate `connectToDevice()` when `isDeviceConnecting(polarId)` on initial entry, and immediately cancel any wedged `waitForConnection()`, wait `connectRetryBackoffMs` (`250 ms` default, `@VisibleForTesting`), and re-issue `api.connectToDevice(polarId)` within the remaining `timeoutMs` budget whenever `deviceDisconnected` or a transient non-cancellation disconnect error occurs mid-wait while strictly rethrowing `CancellationException`.
  5. *Disconnect-Recovering & In-Flight-Reusing `connectWithinTimeout()` (`REQ-SET-129.5`)*: Unmanaged `apiOverride` mocks SHALL preserve legacy single-shot behavior.
  6. *Alias-Aware `20 s` `awaitFeaturesReady()` & H10/Verity Sibling Parity (`REQ-SET-129.6`)*: `PolarOfflineGattCoordinator.FEATURE_READY_TIMEOUT_MS` SHALL be `20_000L` ms.
  7. *Alias-Aware `20 s` `awaitFeaturesReady()` & H10/Verity Sibling Parity (`REQ-SET-129.7`)*: `awaitFeaturesReady()` SHALL check `api.isFeatureReady(alias, feature)` across all registered MAC/8-hex aliases (`collectAliasClosure(polarId)`).
  8. *Alias-Aware `20 s` `awaitFeaturesReady()` & H10/Verity Sibling Parity (`REQ-SET-129.8`)*: Both `PolarH10OfflineController` (`syncPendingWorkout`, `stopAndBackfillWorkout`, `executeArming`) and `PolarVeritySenseOfflineController` (`connectAndMatchSession`, `performArmingSequence`, `stopAndFetchOfflineHr`, `removeOfflineRecord`) SHALL connect through `connectWithinTimeout()`.
  9. *Alias-Aware `20 s` `awaitFeaturesReady()` & H10/Verity Sibling Parity (`REQ-SET-129.9`)*: `PolarH10OfflineController` SHALL await required offline features via `awaitFeaturesReady()` on managed APIs (`isManagedApi(api)`), preserving unmanaged `apiOverride` mocks.
  10. *Public Signature, Timeout & Detailed Design Parity (`REQ-SET-129.10`)*: `PolarOfflineGattCoordinator.kt` and `PolarOnlineStreamingBridge.kt` SHALL preserve public constructor and JVM signatures, existing backfill and connection timeout constants (`BACKFILL_TIMEOUT_MS`, `STOP_CONNECTION_TIMEOUT_MS`), and living detailed design parity in `docs/architecture/detailed_design/my_btle_device.md`.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-120` (`ATT-9175`), `REQ-SET-119` (`ATT-8969`), `REQ-SET-118` (`ATT-8690`), `REQ-CON-050`, `REQ-CON-054` across `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarVeritySenseOfflineController.kt`, `PolarH10OfflineController.kt`.
  2. *Historical Origin & Commit Trace*: `ATT-8690` (`34b78941`), `ATT-8969` (`8e44039d`), `ATT-9155` (`f7ed7d94`), `ATT-9175` (`ed05d679`).
  3. *Root Reason for Existing Formulation*: `ATT-9175` cancelled timers without a quiescence barrier; `ATT-8969` assumed a single `connectToDevice()` call would remain uncontested until `waitForConnection()` returned; `10 s` `FEATURE_READY_TIMEOUT_MS` predated 8-feature GATT discovery durations.
  4. *Preservation of Core Invariants*: Preserves `5 s` absent-sensor timeout (`REQ-CON-045.1`), `5 s` stop-time connection cap (`REQ-SET-119.3`), `30 s`/`45 s` backfill timeouts (`SYSREQ-DEX-007`), sibling Polar isolation (`REQ-SET-118.3`), `CancellationException` rethrow (`REQ-SET-119.2`), unmanaged `apiOverride` mocks, and pinned JVM signatures (`InterfaceSignatureDriftContractTest`).
**Acceptance Criteria (Given-When-Then)**:
• *Given* an in-flight `PolarOnlineStreamingBridge` search timeout, reconnect wake-up, or silent-HR disconnect racing with `withGattYieldAndPolarApi()`, *When* `pauseForOfflineSync()` completes, *Then* zero bridge `disconnectFromDevice()` / `connectToDevice()` / `forceDisconnectDevice()` calls execute while the offline yield lease is held.
• *Given* a managed `PolarBleApi` whose stale pre-yield handshake fires `deviceDisconnected` mid-`connectWithinTimeout()` while `waitForConnection()` stays blocked, *When* `deviceDisconnected` arrives, *Then* `connectWithinTimeout()` cancels the wedged wait, re-invokes `api.connectToDevice(polarId)` after `connectRetryBackoffMs`, and connects on Attempt 1 instead of stalling until `45 s`.
• *Given* a Polar Verity Sense or Polar H10 already connected or mid-discovery (`isDeviceConnected` / `isDeviceConnecting`, `bleSdkFeatureReady` arriving between `10 s` and `20 s` or keyed by alias), *When* `syncPendingWorkout()` runs, *Then* `connectWithinTimeout()` avoids conflicting duplicate `connectToDevice()` calls and `awaitFeaturesReady()` completes backfill on Attempt 1.

**Invariants**: `H10 BACKFILL_TIMEOUT_MS = 30_000L`, `Verity BACKFILL_TIMEOUT_MS = 45_000L`, `STOP_CONNECTION_TIMEOUT_MS = 5_000L`; `5 s` absent-sensor timeout (`REQ-CON-045.1`); sibling isolation (`REQ-SET-118.3`); `CancellationException` propagation (`REQ-SET-119.2`); unmanaged `apiOverride` compatibility; all 4 Polar files `<= 1,500` LoC with unchanged public JVM signatures; `0` UI/string/DB edits.

### REQ-SET-130: Polar Offline HR UTC Timestamp Alignment, Bounded Gap Matching & Commit-Gated Flash Cleanup (`ATT-9611`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-132`
- **System Requirement(s)**: `SYSREQ-DEX-007`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarOfflineHrTimestampAligner.kt`, `PolarVeritySenseOfflineController.kt`, `PolarH10OfflineController.kt`, `WorkoutSamplesDatabaseManager.java`
- **Rationale**: On Pixel 10 (`ATT-9611`, Workout `2430`, `Europe/Berlin` `CET = UTC+1`, Polar Verity Sense `24825632`), `PolarVeritySenseOfflineController.resolveRecordingAnchorMs()` converted Polar BLE SDK `8.6.0` `HrOfflineRecording.startTime` (parsed as UTC by `OfflineRecordingData.parseStartTime`) using `ZoneId.systemDefault()`, shifting the entire offline HR series `-3,600 s` earlier than UTC `WorkoutSamples.time`. Because `WorkoutSamplesDatabaseManager.patchMissingHeartRateSamples()` had zero maximum timestamp tolerance and `applyBackfillAndCommit()` ignored `patchedCount`, all 73 missing HR rows were flat-line clamped to the single final sample (`106 bpm`) and the genuine flash recording was deleted with zero `Log.i` diagnostics.
- **Description**:
  1. *Pure-JVM UTC Anchor Alignment & Timezone-Safe Entry Selection (`REQ-SET-130.1`)*: `PolarOfflineHrTimestampAligner` (pure-JVM, zero `android.*` imports) SHALL convert `HrOfflineRecording.startTime` strictly via `ZoneOffset.UTC` (falling back to `fallbackAnchorMs` ONLY when `startTime` is null, `< 2020`, or yields `<= 0L`), align valid 1-Hz HR samples (`25..250 bpm`, `hr > 0 ? hr : correctedHr`) to `anchorMs + index * 1_000L`, honor `Types.PbLocalDateTime.timeZoneOffset` strictly when `hasTimeZoneOffset()` is true AND `timeZoneOffset in -1080..1080` (guarding against `DateTimeException` on malformed protobuf bytes, else `fallbackZone`), and match `PolarOfflineRecordingEntry` entries within `[windowStartMs - toleranceMs, effectiveEndMs + toleranceMs]` evaluating all valid local offsets (`zoneId.rules.getValidOffsets(entry.date)`, handling DST fall-back 2-offset overlap hours) first and falling back to UTC path matching ONLY when zero local matches exist in a non-UTC timezone.
  2. *Bounded Nearest-Sample Matching (`REQ-SET-130.2`)*: `WorkoutSamplesDatabaseManager.patchMissingHeartRateSamples()` SHALL enforce `MAX_HR_MATCH_TOLERANCE_MS = 5_000L` (`<= 5 s`) when selecting the nearer of `hrMap.floorEntry(tsMs)` and `hrMap.ceilingEntry(tsMs)` for every missing `SensorType.HR` row, skipping any row whose nearest offline HR sample exceeds `5_000 ms` (never flat-line clamping out-of-window rows) while preserving existing live HR/GPS/speed/cadence/power values, the `totalRows == 0` empty-table insert path, and its exact public JVM signature.
  3. *Commit-Gated Flash Cleanup, Complete-HR Pending Fast Path & Structured Diagnostics (`REQ-SET-130.3`)*: `PolarVeritySenseOfflineController.executePendingSyncSession()` SHALL provide a symmetric zero-gap fast path when `session.offlineEntry != null && !baseFileName.isNullOrEmpty() && !shouldBackfill(appContext, baseFileName)` (preserving full `session.swimSession` backfill): skip PFTP HR download, log `Log.i` (`alreadyCompleteHr=true`), clear `polarSyncPending`, remove the matched flash entry, refresh the workout, and return `true`.
  4. *Commit-Gated Flash Cleanup Capture (`REQ-SET-130.4`)*: In `applyBackfillAndCommit()`, the controller SHALL capture `patchedCount` from `PolarOfflineGattCoordinator.patchMissingHeartRateAndRecordSensorType()` before deciding whether flash records may be cleared.
  5. *Zero-Patch Flash Preservation Guard (`REQ-SET-130.5`)*: Whenever `baseFileName.isNullOrEmpty()`, `hrPairs.isEmpty()`, or `(patchedCount <= 0 && hasMissingHeartRateSamples(baseFileName))`, `applyBackfillAndCommit()` SHALL skip `recomputeHrSummaryMetrics()`, retain `polarSyncPending`, log a `Log.w` warning, and return `false` so neither stop-backfill nor pending retry invokes `api.removeOfflineRecord()`.
  6. *Already-Complete HR Livelock Prevention (`REQ-SET-130.6`)*: Conversely, when `patchedCount == 0 && !hasMissingHeartRateSamples(baseFileName)` with non-empty `baseFileName` and `hrPairs`, `applyBackfillAndCommit()` SHALL log `Log.i`, clear pending status if requested, refresh the workout, and return `true`.
  7. *Structured Backfill Audit Diagnostics (`REQ-SET-130.7`)*: Both `PolarVeritySenseOfflineController` and `PolarH10OfflineController` SHALL emit structured `Log.i` diagnostics (`Log.w` on zero-patch rejection) recording `workoutId`, `entry.path`, anchor/start time, sample count, `hrRange`, `patchedCount`, and `flashRemoved`.
  8. *Signature & Domain Exclusion Stability (`REQ-SET-130.8`)*: `PolarVeritySenseOfflineController.kt`, `PolarH10OfflineController.kt`, and `WorkoutSamplesDatabaseManager.java` SHALL preserve public JVM signatures, Verity Sense `WorkoutRr.db`/`HrvPostWorkoutRecomputer` exclusion (`REQ-SET-109.2`), H10 RR-only backfill, and zero DB schema bumps.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-109` (`ATT-7924`), `REQ-SET-105` (`ATT-7918`), `REQ-TRK-084.4`, `REQ-TRK-093` (`ATT-8124`) across `PolarVeritySenseOfflineController.kt`, `PolarH10OfflineController.kt`, and `WorkoutSamplesDatabaseManager.java`.
  2. *Historical Origin & Commit Trace*: `ATT-7918` (`patchMissingHeartRateSamples()`), `ATT-7924` (`resolveRecordingAnchorMs()` / `applyBackfillAndCommit()`), `ATT-8124` (H10 UTC epoch anchor).
  3. *Root Reason for Existing Formulation*: `ATT-7924` assumed local wall-clock semantics for Polar SDK `LocalDateTime`; `ATT-7918` used unbounded nearest-neighbor `floor`/`ceiling` to absorb ~1 s clock jitter.
  4. *Preservation of Core Invariants*: Preserves gap-only canonical `HR` patching, live HR/GPS/power preservation, `totalRows == 0` swim insert path, Verity Sense HRV isolation (`REQ-SET-109.2`), H10 RR-only backfill parity, pinned JVM signatures, and `< 1,500` LoC monolith budgets.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a device in `Europe/Berlin` (`CET +1` / `CEST +2`) or `America/New_York` (`EST -5`) with UTC `WorkoutSamples.time` (`09:43:06Z..09:45:29Z`) and Polar SDK `HrOfflineRecording.startTime = 2026-11-22T09:43:08`, *When* `PolarOfflineHrTimestampAligner` resolves the anchor and aligns samples, *Then* `anchorMs` equals exact `2026-11-22T09:43:08Z` with zero timezone shift and dynamic 1-Hz HR samples align second-for-second.
• *Given* an offline HR series shifted by `1 h` or an unrecorded gap `> 5_000 ms` from the nearest offline sample, *When* `WorkoutSamplesDatabaseManager.patchMissingHeartRateSamples()` executes, *Then* out-of-window rows remain unpatched (`0` flat-line clamped rows) while rows within `<= 5_000 ms` receive authentic nearest HR values.
• *Given* `patchMissingHeartRateSamples()` returns `0` while `hasMissingHeartRateSamples(baseFileName)` is still `true`, *When* `stopAndBackfillWorkout()` or `syncPendingWorkout()` executes, *Then* `applyBackfillAndCommit()` returns `false`, `api.removeOfflineRecord()` and `clearPolarSyncPending()` are NOT invoked, and `Log.w` records the rejection; conversely, when `hasMissingHeartRateSamples(baseFileName)` is `false` (already complete HR), `executePendingSyncSession()` fast-paths cleanup and `applyBackfillAndCommit()` returns `true` cleanly without livelock.

**Invariants**: Canonical `HR` gap-only patching; live HR/GPS/Power preserved; `totalRows == 0` empty-table insert preserved; zero `WorkoutRr.db` writes on Verity Sense; H10 RR-only backfill preserved; `removeOfflineRecord()` gated on `patchedCount > 0 || !hasMissingHeartRateSamples` (with non-empty `baseFileName`); DST fall-back & `-1080..1080` offset guards; all touched files `<= 1,500` LoC; pinned JVM signatures unchanged; `0` UI/string/DB-schema edits.

### REQ-SET-141: Polar H10 Offline Backfill Multi-Column RR_INTERVAL & Per-Device HR/RR/HRV Population (`ATT-10007`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-141`
- **System Requirement(s)**: `SYSREQ-DEX-007`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutSamplesHrRrBackfillHelper.kt`, `WorkoutSamplesDatabaseManager.java`, `PolarH10OfflineController.kt`, `HrvPostWorkoutRecomputer.kt`
- **Rationale**: In dual-HRM workouts (e.g., Polar H10 + Polar Verity Sense, field run `2026-12-02_190618`), a secondary HRM keeps main `HR` populated across Polar H10 BLE dropouts, causing `WorkoutSamplesDatabaseManager.patchMissingHeartRateSamples()` to patch `0` rows while leaving `RR_INTERVAL`, `"HR (<H10>)"`, `"RR_INTERVAL (<H10>)"`, and `"HRV_* (<H10>)"` `NULL` in `WorkoutSamples.db` and `CSV` exports despite `100%` of H10 RR beats having been fetched into `WorkoutRr.db` (`ATT-10007`, refining `REQ-SET-105.3` & `REQ-SET-105.4`).
- **Description**:
  1. *Multi-Column Gap-Only SQLite Backfill, Exact Cell Counting & Safe Quoting (`REQ-SET-141.1`)*: `WorkoutSamplesHrRrBackfillHelper` (delegated from `WorkoutSamplesDatabaseManager`) SHALL inspect `PRAGMA table_info` via `SqliteSchemaUtils.getTableColumnNames()`, ensure main `HR` (`int`) and (strictly when valid `rrMs > 0` samples are supplied; omitting RR columns when `!hasRrData`) main `RR_INTERVAL` (`int`) exist, and target existing per-device `"HR (<H10 deviceName>)"` and `"RR_INTERVAL (<H10 deviceName>)"` columns by exact `deviceName` first — evaluating unique `isPolarH10Name` fallback over distinct device names (`Set<String>`) strictly ONLY when exact `deviceName` matched zero columns in `PRAGMA table_info` (never fabricating absent per-device columns) — using SQL-standard double-quote escaping (`"` -> `""`, matching `TrackerService.quoteSqlColumnIdentifier`).
  2. *Multi-Column Gap-Only SQLite Backfill, Exact Cell Counting & Safe Quoting (`REQ-SET-141.2`)*: Within one explicit SQLite transaction (`<= 5_000 ms` bounded `TreeMap` nearest-beat matching per `REQ-SET-130.2`), it SHALL project per-target-column missingness flags (`CASE WHEN <col> IS NULL OR <col> <= 0 THEN 1 ELSE 0 END`) in the candidate `SELECT` to skip no-op rows and compute exact `patchedRowCount`, `hrCellsPatched`, and `rrCellsPatched` (including on `totalRows == 0` empty-table inserts), populate strictly `NULL` or non-positive (`<= 0`) cells via `CASE WHEN <col> IS NULL OR <col> <= 0 THEN COALESCE(?, <col>) ELSE <col> END` (binding `NULL` when a sample lacks a valid positive value so `0` never overwrites `NULL`), NEVER overwrite non-null positive live main `HR` (e.g., Verity Sense) or non-target sensor columns, and remain 100% idempotent on repeated invocations (`0` rows modified on re-sync).
  3. *Stop-Time & Deferred Aftermath Parity, Zero-Gap-Safe Tail Detection & `AccumulatedSensors` (`REQ-SET-141.3`)*: Both `PolarH10OfflineController.stopAndBackfillWorkout()` (using `targetDevice.name`) and `PolarH10OfflineController.syncPendingWorkout()` (resolving `deviceName` from `DevicesDatabaseManager` for `targetId`) SHALL preserve `buildAnchoredSamples()` signature, invoke the multi-column backfill path, record `SensorType.HR` iff `hrCellsPatched > 0` and `SensorType.RR_INTERVAL` iff `rrCellsPatched > 0` into `AccumulatedSensors` (`REQ-TRK-084.4`), and delete the strap exercise strictly after SQLite commit.
  4. *Stop-Time & Deferred Aftermath Parity, Zero-Gap-Safe Tail Detection & `AccumulatedSensors` (`REQ-SET-141.4`)*: `PolarH10OfflineController.shouldBackfill(context, baseFileName, workoutId, deviceName = null)` (default-parameter Kotlin overload, preserving 3-arg ABI and wired with `targetDevice.name` in `stopAndBackfillWorkout()`) SHALL invoke `hasMissingPerDeviceOrRrSamples()` inspecting strictly existing `RR_INTERVAL` and matching H10 per-device `HR`/`RR_INTERVAL` columns in `PRAGMA table_info` and returning `false` when none exist (preserving Zero-Gap Fast Path while catching dual-HRM tail dropouts).
  5. *Composite & Per-Device H10 `HRV_*` Post-Backfill Recomputation (`REQ-SET-141.5`)*: Preserving existing 2/3-argument `recomputeWorkout()` signatures, `HrvPostWorkoutRecomputer` SHALL recompute composite `HRV_DFA_A1`, `HRV_RMSSD`, `HRV_ARTIFACT_RATE`, and centered 120s unbiased `HRV_SDNN` alongside existing disambiguated Polar H10 per-device `HRV_*` columns atomically before export runs without fabricating absent columns.
  6. *Persistence ABI & Schema Stability (`REQ-SET-141.6`)*: `WorkoutSamplesDatabaseManager.java` SHALL preserve the `patchMissingHeartRateSamples()` ABI for `PolarVeritySenseOfflineController` with zero SQLite schema migrations or UI string modifications.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-105.3` & `REQ-SET-105.4` (`ATT-7918`), preserving `REQ-SET-130.2` (`ATT-9611`), `REQ-PER-034.3`, `REQ-HRV-050.2`/`.3`, `REQ-TRK-029.1`, `REQ-TRK-084.4`.
  2. *Historical Origin & Commit Trace*: `60ec5c3b` (`ATT-7918` H10 stop backfill) and `b17c6563` (`ATT-9611` 5s bounded matching).
  3. *Root Reason for Existing Formulation*: `ATT-7918` predated per-device `HRV_*` columns (`ATT-8990`) and dual-HRM setups, assuming main `HR` alone captured gaps; `ATT-9611` introduced `MAX_HR_MATCH_TOLERANCE_MS = 5_000L` against timezone-shifted flat-line clamping.
  4. *Preservation of Core Invariants*: Preserves `MAX_HR_MATCH_TOLERANCE_MS = 5_000L`, non-null live `HR` protection, empty-table swim insert, `PolarVeritySenseOfflineController` ABI, commit-before-`removeExercise()`, conditional `AccumulatedSensors`, and `HrvPostWorkoutRecomputer` 2/3-arg signature.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a dual-HRM workout (Polar H10 + Verity Sense) with a `500 s` H10 BLE dropout where Verity Sense keeps main `HR` non-null, *When* H10 offline backfill commits, *Then* main `HR` retains its live Verity Sense values while `NULL` cells in main `RR_INTERVAL`, `"HR (<H10>)"`, and `"RR_INTERVAL (<H10>)"` are populated from anchored offline beats within `<= 5_000 ms`, and re-running backfill modifies `0` rows.
• *Given* a single-H10 workout with mid-workout BLE dropouts where main `HR` and `RR_INTERVAL` are `NULL`, *When* stop-time or deferred `syncPendingWorkout()` backfill runs, *Then* main `HR`, main `RR_INTERVAL`, and any existing per-device H10 HR/RR columns (including apostrophe/quote device names) are populated idempotently in empty rows only, and `AccumulatedSensors` includes both `HR` and `RR_INTERVAL`.
• *Given* H10 offline RR backfill populates missing beats in `WorkoutRr.db` and `WorkoutSamples.db`, *When* `HrvPostWorkoutRecomputer.recomputeWorkout()` executes before `ExportManager` / `CSVFileWriter`, *Then* both composite `HRV_*` (incl. `HRV_SDNN`) and existing `"HRV_* (<H10>)"` columns contain continuous recomputed HRV values across the dropout window in `WorkoutSamples.db` and `CSV` export, without overwriting any non-H10 HRM's per-device `HRV_*` columns.

**Invariants**: Non-null live `HR`/other-sensor cells never overwritten; `MAX_HR_MATCH_TOLERANCE_MS = 5_000L` enforced; SQL identifier double-quote escaping enforced; 100% re-sync idempotency; `removeExercise()` strictly post-commit; all files `<= 1,500` LoC; `0` DB schema bumps; `0` `strings*.xml` edits.

### REQ-SET-144: Polar GATT & ACC Concurrency Hardening — Alias-Aware ACC Mutex, Atomic Alias/Lease Lifecycle, Multiplexer Isolation, Dynamic Sensor Lock & Paired-Only Offline Target (`ATT-10113`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-145`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarOfflineGattCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `my_btle_device.md`
- **Rationale**: Dual-Vendor Code Review (`ATT-10088`, `2026-12-05`) identified three Major concurrency/correctness defects: unsynchronized dynamic sensor registration/teardown and RR state mutations in `PolarOnlineStreamingBridge` (`G-02`), alias-unaware ACC mutual exclusion / torn concurrent alias merges / unguarded multiplexer listener fan-out / `acquirePolarApi` & `releasePolarApi` lock races in `PolarOfflineGattCoordinator` (`G-03`/`CON-07`), and missing `db.isPaired(deviceId)` filtering in `findEnabledPolarDevice()` (`G-17`, refining `REQ-SET-112.3`, `REQ-SET-118.2`/`.3`/`.4`, `REQ-SET-129.1`).
- **Description**:
  1. *Serialized Dynamic Sensor & RR State Lifecycle in `PolarOnlineStreamingBridge` (`REQ-SET-144.1`)*: `PolarOnlineStreamingBridge` SHALL unify dynamic sensor registration/unregistration and RR reconstruction state (`mRrIntervalSensor`, `mCadenceSensor`, `mStridesSensor`, `mVerticalOscillationSensor`, `mGroundContactTimeSensor` — all `@Volatile` for lock-free estimator reads — plus `stridesSensorRegistered`, `@Volatile sensorsDetached`, `lastBeatTimestampMs`, `lastNormalRrMs`, and `packetCounter`) under a single `sensorStateLock` monitor (replacing `stridesSensorLock`).
  2. *Serialized Dynamic Sensor & RR State Lifecycle in `PolarOnlineStreamingBridge` (`REQ-SET-144.2`)*: `unregisterSensors()` SHALL atomically set `sensorsDetached = true`, deactivate/unregister/null all dynamic sensors, and reset `lastBeatTimestampMs`/`lastNormalRrMs`/`packetCounter` under `sensorStateLock` (while preserving `mStridesSensor` across intra-workout reconnects unless `clearStridesInstance || isShutDown`, per `REQ-FIL-038`), and ONLY AFTER releasing `sensorStateLock` invoke `perDeviceHrvController.onDisconnect()`, `cadenceEstimatorLock` reset, `ppiStreamProcessor.reset()`, and `super.unregisterSensors()`.
  3. *Serialized Dynamic Sensor & RR State Lifecycle in `PolarOnlineStreamingBridge` (`REQ-SET-144.3`)*: `registerSensors()` SHALL clear `sensorsDetached = false` under `sensorStateLock` strictly when `!isShutDown.get()` and invoke `super.registerSensors()` strictly outside `sensorStateLock`.
  4. *Serialized Dynamic Sensor & RR State Lifecycle in `PolarOnlineStreamingBridge` (`REQ-SET-144.4`)*: `dispatchRrSamples()`, `processPpiData()` (both at entry and inside `sensorStateLock`), `dispatchRrBeat()` (pre-check plus post-`onRrBeat` Dekker re-check calling `perDeviceHrvController.onDisconnect()` if detached), and `syncCadenceSensorRegistration()` (evaluating `isVeritySense` strictly outside `sensorStateLock`) SHALL gate on `!isShutDown.get() && !sensorsDetached` so zero dynamic or 4-sensor `HRV_*` ghosts leak into `MySensorManager`.
  5. *Serialized Dynamic Sensor & RR State Lifecycle in `PolarOnlineStreamingBridge` (`REQ-SET-144.5`)*: The system SHALL NOT invoke `notifySensorsChanged()` or external `RrBeatListener`/`ImuFrameListener` callbacks while holding `sensorStateLock`.
  6. *Serialized Dynamic Sensor & RR State Lifecycle in `PolarOnlineStreamingBridge` (`REQ-SET-144.6`)*: The system SHALL preserve direct unit-test invocation parity prior to disconnect (`sensorsDetached` initially `false`).
  7. *Alias-Aware `ACC` Mutex, Atomic Alias Merging & Multiplexer Fault Isolation (`REQ-SET-144.7`)*: In `PolarOfflineGattCoordinator`, `registerDeviceAliases()`, `matchesDeviceIdentifier()`, `collectAliasClosure()`, and `resetForTesting()` SHALL synchronize all reads/writes of `deviceAliases` under a strictly leaf-only `aliasLock` (replacing per-key mutable sets with atomically swapped immutable equivalence-class sets so concurrent `(A, B)` + `(B, C)` merges always produce symmetric transitive closure `{A, B, C}`).
  8. *Alias-Aware `ACC` Mutex, Atomic Alias Merging & Multiplexer Fault Isolation (`REQ-SET-144.8`)*: `tryAcquireAccChannel()`, `releaseAccChannel()`, `getAccChannelOwner()`, `forceDisconnectDevice()`, and `resetForTesting()` SHALL synchronize `activeAccOwners` under `accLock` (`accLock -> aliasLock`), evaluating ownership and release across the full `collectAliasClosure(polarId)` (`MAC <-> 8-hex Polar ID`, including late-registered aliases) and returning `false`/`null` for blank identifiers (`REQ-SET-112.3`).
  9. *Alias-Aware `ACC` Mutex, Atomic Alias Merging & Multiplexer Fault Isolation (`REQ-SET-144.9`)*: Every callback method on `multiplexerCallback` SHALL isolate each listener invocation in `try/catch` (catching `Exception` with `Log.w`, never swallowing fatal JVM `Error`s) so one throwing listener never starves sibling Polar sensors, `connectWithinTimeout()`, or `awaitFeaturesReady()`.
  10. *Atomic `acquirePolarApi` Callback Wiring (`REQ-SET-144.10`)*: `PolarOfflineGattCoordinator.acquirePolarApi()` SHALL execute `bleLoggerDisabler` and `created.setApiCallback(multiplexerCallback)` under `apiLock` strictly before publishing `sharedApi = created` and `activeLeaseCount = 1`, catching non-fatal `Exception`s while rethrowing fatal `Error`s.
  11. *Atomic `releasePolarApi` State Reset (`REQ-SET-144.11`)*: `releasePolarApi()` SHALL clear `connectedDeviceIds`, `connectingDeviceIds`, and `batteryCache` under `apiLock` atomically with `sharedApi = null` when `activeLeaseCount` reaches `0`, while invoking `apiToShutdown.shutDown()` outside `apiLock`.
  12. *Paired-Only `buildTargetIfEnabled()` Gate (`REQ-SET-144.12`)*: `PolarOfflineGattCoordinator.buildTargetIfEnabled()` SHALL strictly verify `db.isPaired(deviceId)` before resolving offline-recording targets while preserving `DeviceManager == null` test fallback (`REQ-SET-118.4`).
  13. *Acyclic Polar Lock Partial Order (`REQ-SET-144.13`)*: All Polar coordination locks SHALL obey the strict 5-level acyclic acquisition hierarchy (`gattActionLock -> apiLock -> subsystem locks -> yield/scan/device locks -> alias/sensor manager locks`).
  14. *Detailed Design Parity (`REQ-SET-144.14`)*: `PolarOfflineGattCoordinator.kt` and `PolarOnlineStreamingBridge.kt` SHALL maintain living SWE.3 lock and lease parity in `docs/architecture/detailed_design/my_btle_device.md`.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-112.3` (`req_settings_profiles.md:2635`), `REQ-SET-118.2`/`.3`/`.4` (`:2836-2842`), and `REQ-SET-129.1` (`:3135`).
  2. *Historical Origin & Commit Trace*: `f4bef44c` (`ATT-8016`), `34b78941` (`ATT-8690`), `ATT-9612`, `ATT-10006`.
  3. *Root Reason for Existing Formulation*: `ATT-8016` keyed `activeAccOwners` by raw ID before alias closures existed; `ATT-8690` moved `setApiCallback` outside `apiLock` defensively and omitted `db.isPaired()`; `ATT-10006` scoped `stridesSensorLock` only to `mStridesSensor`.
  4. *Preservation of Core Invariants*: Preserves 8-feature `ALL_POLAR_FEATURES` singleton, zero `api.cleanup()`, `apiOverride`/`apiFactory` seams, pre-activated `mStridesSensor` delta preservation across intra-workout reconnects (`REQ-FIL-038`), `gattActionLock` yield quiescence (`REQ-SET-129.1`), `DeviceManager == null` fallback, and zero DB/UI/string changes.
**Acceptance Criteria (Given-When-Then)**:
• *Given* `PolarOfflineGattCoordinator` with registered `MAC <-> 8-hex` aliases (before or after initial acquire), *When* `ACC_OWNER_ONLINE` acquires ACC via MAC and `ACC_OWNER_OFFLINE` attempts acquisition via 8-hex ID (or vice versa), *Then* the second acquire returns `false`, `getAccChannelOwner` reports `ACC_OWNER_ONLINE` for both aliases, and `releaseAccChannel` with either alias frees both.
• *Given* concurrent `registerDeviceAliases(A, B)` / `registerDeviceAliases(B, C)` threads and a throwing callback listener registered ahead of a sibling sensor or `connectWithinTimeout`, *When* merges and multiplexer callbacks fire, *Then* all three aliases resolve symmetrically (`matchesDeviceIdentifier(A, C) == true`) and sibling/transient listeners still receive every event.
• *Given* concurrent `acquirePolarApi` / `releasePolarApi` calls, *When* a second caller acquires during creation or re-acquires right as a prior lease drops `1 -> 0`, *Then* `setApiCallback(multiplexerCallback)` completes before `sharedApi` is visible and the newly acquired session's `connectedDeviceIds`/`connectingDeviceIds`/`batteryCache` are never wiped.
• *Given* an unpaired Polar H10/Verity Sense row (`isPaired == false`, `isPolarH10OfflineRecordingEnabled == true`) alongside a paired sensor in `Devices.db`, *When* `findEnabledPolarDevice()` runs, *Then* the unpaired row is strictly excluded.
• *Given* concurrent `processHrData`/`processPpiData`/`processAccData`/`syncCadenceSensorRegistration` racing `deviceDisconnected()`/`unregisterSensors()`/`shutDown()` on `PolarOnlineStreamingBridge`, *When* teardown completes, *Then* `0` ghost dynamic sensors (`CADENCE`, `STRIDES`, `VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `RR_INTERVAL`) remain in `MySensorManager` and RR reconstruction counters reset cleanly.

**Invariants**: 8-feature `ALL_POLAR_FEATURES` singleton; zero `api.cleanup()`; `apiOverride`/`apiFactory` seams preserved; pre-activated `mStridesSensor` preserved across intra-workout reconnects (`REQ-FIL-038`); `gattActionLock` yield quiescence intact (`REQ-SET-129.1`); `PolarOfflineGattCoordinator.kt <= 1,500` LoC; `PolarOnlineStreamingBridge.kt <= 1,500` LoC; zero DB/UI/string edits.

### REQ-SET-145: Polar Verity Sense Stationary Arm-Motion Spike Suppression, Multi-Cycle Periodicity Gate & Bounded Hold (`ATT-10295`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-146`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarLiveRunningCadenceEstimator.kt`, `docs/architecture.md`
- **Rationale**: Real-world forest run `2026-12-07_173436` (`INW4J` Verity Sense `24825632` + Polar H10 `250FA637`) demonstrated that stationary phone-handling arm gestures during a map-check stop (`t = 2212..2262 s`) triggered `91.2–101.3 strides/min` cadence spikes and `11` phantom strides in `PolarLiveRunningCadenceEstimator` (`Mode.VERITY_SENSE_ARM`), leaking `CADENCE MAX = 101.3` vs true running max `85.3 strides/min` into `WorkoutSamples.db` and `ExtremumValues`. Sensor-local DSP periodicity gating eliminates these spikes without coupling Polar cadence to GPS speed or phone carriage (preserving `REQ-SET-114` treadmill running with a stationary smartphone).
- **Description**:
  1. *GYRO-Absent-Only `H10` Fallback, Stream-Fresh `isGyroActive`, `useAccSteps` Gate & Active `ACC` Energy Gate (`REQ-SET-145.1`)*: `PolarLiveRunningCadenceEstimator` SHALL define `isGyroStreamPresent(evalTsMs)` (`latestGyroGridMs > 0L && (evalTsMs - latestGyroGridMs) <= VERITY_STREAM_LEAD_GRACE_MS`) and `isGyroAbsentForFallback(evalTsMs)` (`if (latestGyroGridMs == 0L) firstSampleTsMs > 0L && (evalTsMs - firstSampleTsMs) >= VERITY_STREAM_LEAD_GRACE_MS else (evalTsMs - latestGyroGridMs) > VERITY_STREAM_LEAD_GRACE_MS`).
  2. *GYRO-Absent-Only `H10` Fallback, Stream-Fresh `isGyroActive`, `useAccSteps` Gate & Active `ACC` Energy Gate (`REQ-SET-145.2`)*: `computeCurrentCadenceStridesPerMin(evalTsMs)` SHALL restrict the `Mode.VERITY_SENSE_ARM` fallback to `estimateH10CadenceFromAcf()` strictly to `isGyroAbsentForFallback(evalTsMs)`.
  3. *GYRO-Absent-Only `H10` Fallback, Stream-Fresh `isGyroActive`, `useAccSteps` Gate & Active `ACC` Energy Gate (`REQ-SET-145.3`)*: The system SHALL NOT fall back to `1.2–4.0 Hz` scalar `ACC` while `52 Hz` `GYRO` is actively streaming.
  4. *GYRO-Absent-Only `H10` Fallback, Stream-Fresh `isGyroActive`, `useAccSteps` Gate & Active `ACC` Energy Gate (`REQ-SET-145.4`)*: `estimateH10CadenceFromAcf()` SHALL require active recent scalar acceleration energy (`h10Ring.recentRms(MOTION_RMS_WINDOW) >= H10_MOTION_RMS_MG`) before running normalized autocorrelation so low-amplitude ringing noise (`< 30 mG`) never locks.
  5. *GYRO-Absent-Only `H10` Fallback, Stream-Fresh `isGyroActive`, `useAccSteps` Gate & Active `ACC` Energy Gate (`REQ-SET-145.5`)*: `estimateVerityCadenceFromAcf(evalTsMs)` SHALL pass `evalTsMs` to `isGyroActive(evalTsMs)` (requiring `isGyroStreamPresent(evalTsMs)` alongside recent RMS) so a mid-run `GYRO` dropout (`> 1.5 s`) ignores stale `gyroVecRing` and falls back to live `ACC` (`accVecRing` or `estimateH10CadenceFromAcf`).
  6. *GYRO-Absent-Only `H10` Fallback, Stream-Fresh `isGyroActive`, `useAccSteps` Gate & Active `ACC` Energy Gate (`REQ-SET-145.6`)*: In `processUniformAccTick()`, `useAccSteps` SHALL be gated strictly on `mode == Mode.H10_CHEST || isGyroAbsentForFallback(tMs)` (never `!isGyroActive()`) so stationary ACC taps under active quiet `GYRO` cannot bypass `pendingVerityStrides`.
  7. *Multi-Cycle Second-Harmonic Periodicity Gate & Cold-Start Confirmation (`REQ-SET-145.7`)*: `PolarLiveRunningCadenceEstimator.estimateVerityCadenceFromAcf(evalTsMs)` SHALL validate second-cycle autocorrelation `R(2T)` around `lag2 = (lagSamples * 2.0).roundToInt()` (requiring `lag2 + VERITY_MIN_SECOND_CYCLE_OVERLAP <= available` with `VERITY_MIN_SECOND_CYCLE_OVERLAP = 20` and `max_{d in -2..2} corr(lag2 + d) >= VERITY_MIN_SECOND_CYCLE_CORRELATION = 0.25`) so transient 1-cycle pocket reaches, arm tilts, and taps are rejected.
  8. *Multi-Cycle Second-Harmonic Periodicity Gate & Cold-Start Confirmation (`REQ-SET-145.8`)*: When unlocking from `smoothedCadenceSpm <= 0.0` in `Mode.VERITY_SENSE_ARM`, `PolarLiveRunningCadenceEstimator` SHALL require `2` consecutive 1-Hz ACF windows agreeing within `VERITY_CONFIRM_TOLERANCE_SPM = 8.0 strides/min` (`pendingVerityCadenceSpm`) before publishing non-zero cadence (zero added latency once locked; `Mode.H10_CHEST` retains immediate lock).
  9. *Bounded Hold on Consecutive ACF Misses, Standstill Step Reset & Unconfirmed Verity Stride Gating (`REQ-SET-145.9`)*: `PolarLiveRunningCadenceEstimator` SHALL track `consecutiveAcfMisses` across both `H10_CHEST` and `VERITY_SENSE_ARM`, bridging brief stride hiccups / watch glances for at most `MAX_ACF_HOLD_MISSES = 2` consecutive 1-Hz ticks and deterministically dropping `smoothedCadenceSpm` to `0.0` (clearing `currentAcfIntervalMs` and `pendingVerityCadenceSpm`) on the 3rd consecutive non-periodic tick (`<= 3 s`), eliminating infinite hold latching during stationary fidgeting.
  10. *Bounded Hold on Consecutive ACF Misses, Standstill Step Reset & Unconfirmed Verity Stride Gating (`REQ-SET-145.10`)*: `triggerStandstillZero()` SHALL additionally reset `h10StepCount = 0`, `h10LastPeakTsMs = 0L`, `armLastPeakTsMs = 0L`, `consecutiveAcfMisses = 0`, `pendingVerityCadenceSpm = null`, and `pendingVerityStrides = 0`.
  11. *Bounded Hold on Consecutive ACF Misses, Standstill Step Reset & Unconfirmed Verity Stride Gating (`REQ-SET-145.11`)*: In `Mode.VERITY_SENSE_ARM`, arm-swing stride peaks detected while `smoothedCadenceSpm <= 0.0` SHALL be buffered in `pendingVerityStrides` (capped at `MAX_PENDING_VERITY_STRIDES = 6`), flushed monotonically `+1` per `onStride` callback upon cadence confirmation, and discarded on standstill zeroing, `consecutiveAcfMisses > MAX_ACF_HOLD_MISSES`, or `reset()` so stationary arm gestures emit `0` phantom strides while preserving startup stride accounting.
  12. *Real-Run Replay Accuracy, Treadmill Invariance & Architecture Contracts (`REQ-SET-145.12`)*: Replaying archived `2026-12-07_173436.polar_raw.csv.gz` (`INW4J` `24825632` vs Polar H10 `250FA637`) through `PolarLiveRunningCadenceEstimator(Mode.VERITY_SENSE_ARM)` SHALL emit `0.0` across `t = 2214..2260 s` (`0` spikes `> 90 strides/min`), cap session max cadence at `<= 88.0 strides/min`, and maintain active-running agreement against Polar H10 at `MAE <= 0.50 strides/min` across `n > 3,400 s` without regressing synthetic slow walk (`50`), slow jog (`65–75`), normal run (`80–90`), fast sprint (`95–105`), `ACC`-only fallback, mid-run `GYRO` dropout fallback, or treadmill running with a stationary smartphone (`SPEED_mps == 0.0`, `PhoneCarriageMode.STATIONARY`).
  13. *Real-Run Replay Accuracy, Treadmill Invariance & Architecture Contracts (`REQ-SET-145.13`)*: `PolarLiveRunningCadenceEstimator.kt` SHALL preserve `0` public ABI drift, `0` edits to `PolarOnlineStreamingBridge.kt` and `ImuCadenceDsp.kt`, and `0` new compiler or Detekt warnings.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-114` (`.3`, `.4`) in `docs/requirements/req_settings_profiles.md:2737–2760`.
  2. *Historical Origin & Commit Trace*: `438233eb` (`ATT-8017`, initial H10 + Verity Sense live running cadence estimator).
  3. *Root Reason for Existing Formulation*: `ATT-8017` validated synthetic steady running (`60–100 spm`), pure-stillness `>= 3 s` drop, and `ACC`-only fallback when `GYRO` is absent, without modeling real-world stationary phone-handling gestures during mid-run stops.
  4. *Preservation of Core Invariants*: Preserves canonical `strides/min` (`36–120` active / `0.0` standstill), treadmill running with stationary phone (`SPEED == 0.0`), `BSportType.RUN`-only gating & `CADENCE_PRIORITY`, `ACC`-only Verity fallback when `GYRO` is absent, `<= 3 s` standstill zeroing, `1 Hz` updates, and monotonic `+1` stride increments.
**Acceptance Criteria (Given-When-Then)**:
• *Given* archived `2026-12-07_173436.polar_raw.csv.gz` (`INW4J` `24825632` + Polar H10 `250FA637`), *When* replayed through `PolarLiveRunningCadenceEstimator(Mode.VERITY_SENSE_ARM)` and `Mode.H10_CHEST`, *Then* Verity Sense emits `0.0` across `t = 2214..2260 s` (`0` spikes `> 90 strides/min`, `0` phantom stop strides), session max cadence is `<= 88.0 strides/min`, and active-running agreement vs H10 preserves `MAE <= 0.50 strides/min` across `n > 3,400 s`.
• *Given* a stationary runner wearing Polar Verity Sense performing transient arm gestures (`1.0–2.5` cycles at `60 spm` [`1.0–2.5 s`] or `1.0–3.0` cycles at `96 spm` [`0.62–1.88 s`] across `40–120 deg/s`), stationary ACC taps (`>= 100 mG`) under active quiet `GYRO`, or continuous non-periodic fidgeting after stopping a run, *When* processed by `PolarLiveRunningCadenceEstimator(Mode.VERITY_SENSE_ARM)`, *Then* stationary gestures & taps emit `0.0` cadence and `0` phantom strides, post-run fidgeting drops to `0.0` after `<= 3` consecutive ACF misses, brief `<= 1.4 s` mid-run watch glances bridge cleanly without dropping to `0.0`, and a mid-run `GYRO` dropout (`> 1.5 s`) falls back cleanly to live `ACC` without freezing stale gyro cadence.
• *Given* steady running/walking across `50`, `65`, `70`, `90`, `105 strides/min` (including low-amplitude jogging, rotated 3D armband orientation, `ACC`-only GYRO-absent fallback, and treadmill operation with zero external speed/phone input), *When* processed by `PolarLiveRunningCadenceEstimator`, *Then* cadence converges within `±1.5 strides/min` (`10 s` at `90 spm` emits `12..16` monotonic `+1` strides) and all existing `TST-SET-116` assertions pass.

**Invariants**: Pure-JVM sensor-local DSP (`0` GPS/phone-carriage dependency -> treadmill-safe); canonical `strides/min` (`36–120` active / `0.0` standstill); `ACC`-only & mid-run `GYRO`-dropout Verity fallback; `<= 3 s` standstill zeroing; monotonic `+1` `onStride` callbacks; `PolarLiveRunningCadenceEstimator.kt <= 575 / 1,500` LoC; `PolarOnlineStreamingBridge.kt` & `ImuCadenceDsp.kt` untouched; `0` DB/UI/string edits.

### REQ-SET-147: banalservice/ Threading, SQLite Hygiene & §2.5 Repository Encapsulation Hardening (`ATT-10115`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-147`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `BANALService.java`, `DeviceManager.java`, `CyclingPowerMetricsDevice.java`, `DeviceDataRepository.kt`, `RawDeviceDataProvider.kt`, `SportTypeViewModel.kt`, `SportTypesTabsScreen.kt`, `EditSportTypeDialog.kt`, `SportTypesRepository.kt`, `AttFusedDeviceHardwareHelper.kt`, `SmartBrakeLightDetector.kt`, `SpeedAndLocationDevice.java`, `SmartphoneRawTelemetryRecorder.kt`, `PolarRawTelemetryRecorder.kt`, `DevicesDatabaseManager.java`, `SportTypeDatabaseManager.java`, `PolarOfflineGattCoordinator.kt`, `EquipmentSensorOrdering.kt`
- **Rationale**: Weekly Dual-Vendor Code Review (`ATT-10088`, `2026-12-05`) identified five reconciled Major/Minor defect groups across `banalservice/`: synchronous Main-Thread SQLite & lost `StateFlow` updates (`CON-01`/`G-04`/`G-11`), ~50 Hz IMU `SensorEventListener`s running on the Main Looper (`CON-02`), `runBlocking` drain under locks + non-atomic delete-before-rename + swallowed `CancellationException` in raw telemetry recorders (`CON-09`/`G-10`), `Cursor` leaks + `DevicesDbHelper.onUpgrade()` `v3 -> v18` fallthrough crash + `SportType` placeholder/null leaks (`G-07`/`RES-02`/`G-18`/`G-13`), and §2.5 encapsulation backdoors + N+1 query storms + `banalservice/` -> `ui/` layer inversions (`ARC-01`/`G-12`).
- **Description**:
  1. *Off-Main-Thread SQLite, Cleanup & Atomic State Updates (`REQ-SET-147.1`)*: `BANALService.onCreate()`, `BANALServiceComm.setUserSelectedSportTypeId()` (with monotonic generation + `!mIsDestroyed` guard against out-of-order sport selections), `DeviceManager` constructor (`ensureSmartphoneDeviceExists`, location checks, initial `startSearchForPairedDevices`), `startSearchForPairedDevices()` (`createPairedRemoteDevices`, `isPolarLiveImuBridgeEligible`), `checkOrInitializeLocationDevices()`, `mPairingChangedReceiver`/`mPolarLiveImuChangedReceiver`, `onLiveImuTeardownComplete()`, and `requeueStrandedNewlyFoundDevices()` SHALL offload synchronous SQLite queries onto a dedicated single-thread background DB executor (dispatching Looper-bound location/device instantiation back to Main Looper guarded by `!mIsShutDown`, shutting down cleanly in `onDestroy()`/`shutDown()`).
  2. *Off-Main-Thread SQLite, Cleanup & Atomic State Updates (`REQ-SET-147.2`)*: `SportTypesRepository.isIndoorSportType(sportId)` SHALL resolve `UI_NAME`, `TCX_NAME`, and `STRAVA_NAME` in a single query.
  3. *Off-Main-Thread Baseline Hydration Guard (`REQ-SET-147.3`)*: `CyclingPowerMetricsDevice` SHALL seed fallback `mCurrentBaseline` synchronously, increment monotonic `mBaselineGeneration` across session lifecycle transitions, and hydrate historical `CardioPowerDynamics` baselines asynchronously off the main thread, committing updates under instance monitor locking only when `!mIsShutDown && !mInRideCalibrated && generation == mBaselineGeneration.get()`.
  4. *Off-Main-Thread SQLite, Cleanup & Atomic State Updates (`REQ-SET-147.4`)*: `DeviceDataRepository.deleteDevice(deviceId)` SHALL run all SQLite work on `ioDispatcher`, deleting associated `EquipmentDbHelper` links (followed by `EquipmentRepository.notifyEquipmentLinksChanged(null)`) and `bikePowerSensorFlagsTable` rows alongside the `Devices4` row.
  5. *Off-Main-Thread SQLite, Cleanup & Atomic State Updates (`REQ-SET-147.5`)*: `deviceBatteryUpdates` and `refreshDeviceFromDb` SHALL mutate `_allDevices` atomically via `_allDevices.update { ... }`.
  6. *Off-Main-Thread SQLite, Cleanup & Atomic State Updates (`REQ-SET-147.6`)*: `SportTypeViewModel.availableEquipment()` and `getDetailedStats()` SHALL execute strictly off-Main (`suspend` + `withContext(ioDispatcher)`).
  7. *Off-Main-Thread SQLite, Cleanup & Atomic State Updates (`REQ-SET-147.7`)*: `deleteSportType(id)` SHALL gate on `canDelete(id)` BEFORE deleting sport type or equipment links.
  8. *Dedicated `HandlerThread` for ~50 Hz IMU `SensorEventListener`s (`REQ-SET-147.8`)*: `AttFusedDeviceHardwareHelper` (`AttFusedHardwareBinder`, `registerImuSensors`, `registerPressureSensor` — retaining default `handler: Handler? = null` for legacy callers), `SmartBrakeLightDetector.startListening()`, and `SpeedAndLocationDevice.registerAccelerometer()` SHALL register hardware `SensorEventListener`s via the 4-argument `SensorManager.registerListener(listener, sensor, delay, handler)` backed by a dedicated background `HandlerThread` (`Process.THREAD_PRIORITY_BACKGROUND`, graceful fallback only when `HandlerThread`/Looper is unavailable in plain JVM mocks).
  9. *Dedicated `HandlerThread` for ~50 Hz IMU `SensorEventListener`s (`REQ-SET-147.9`)*: `SmartBrakeLightDetector.startListening()` SHALL NOT start a `HandlerThread` when both `linAcc` and `gravity` sensors are `null`.
  10. *Dedicated `HandlerThread` for ~50 Hz IMU `SensorEventListener`s (`REQ-SET-147.10`)*: The system SHALL roll back registered sensors and call `quitSafely()` on partial registration failure.
  11. *Dedicated `HandlerThread` for ~50 Hz IMU `SensorEventListener`s (`REQ-SET-147.11`)*: The system SHALL NEVER call `join()` while holding `detectorLock`.
  12. *Dedicated `HandlerThread` for ~50 Hz IMU `SensorEventListener`s (`REQ-SET-147.12`)*: All three unregistration paths SHALL unregister sensor listeners BEFORE calling `quitSafely()`.
  13. *Lock-Free Raw Telemetry Stop Drain & Same-File Barrier (`REQ-SET-147.13`)*: `SmartphoneRawTelemetryRecorder` and `PolarRawTelemetryRecorder` SHALL detach active recorder state under short monitor locks, track `fileBaseName` in `drainingByFileBaseName`, and execute channel drains (`writeJob?.join()`) strictly outside `sessionLock` and instance monitor locks.
  14. *Lock-Free Raw Telemetry Stop Drain, Same-File Barrier, Atomic Finalization & `CancellationException` Preservation (`REQ-SET-147.14`)*: Starting/resuming a session for the **same `fileBaseName`** SHALL await the prior same-file drain strictly outside the lock (re-checking against superseding sessions on lock re-entry) while cross-file starts remain non-blocking.
  15. *Lock-Free Raw Telemetry Stop Drain, Same-File Barrier, Atomic Finalization & `CancellationException` Preservation (`REQ-SET-147.15`)*: `PolarRawTelemetryRecorder.shouldPreserveExistingLiveSidecar()` SHALL treat any in-flight draining `fileBaseName` as active so `recordOfflineExercise()` never overwrites a draining live sidecar (`ATT-10008`/`REQ-SET-117.1`).
  16. *Lock-Free Raw Telemetry Stop Drain, Same-File Barrier, Atomic Finalization & `CancellationException` Preservation (`REQ-SET-147.16`)*: `SmartphoneRawTelemetryRecorder.drainLoop()` SHALL rethrow `CancellationException` while executing `finally` stream cleanup.
  17. *Lock-Free Raw Telemetry Stop Drain, Same-File Barrier, Atomic Finalization & `CancellationException` Preservation (`REQ-SET-147.17`)*: Both recorders' `.tmp` -> target finalization SHALL replace target atomically without deleting an existing `targetFile` before replacement succeeds.
  18. *`Cursor` Leak Prevention, `DevicesDbHelper` `v3 -> v18` Upgrade Parity & SportType Placeholder/Null Guards (`REQ-SET-147.18`)*: `DevicesDatabaseManager.getAllDevicesForCache()` and `isPaired(long)` SHALL wrap `Cursor`s in `try-with-resources` with explicit `cursor != null` guards.
  19. *`DevicesDbHelper` `v3 -> v18` Upgrade Parity (`REQ-SET-147.19`)*: `DevicesDbHelper.onUpgrade()` for `oldVersion <= 3` SHALL create the v18 schema via `onCreate(db)`, migrate `DEVICES_V3` rows (skipping null `deviceType`, sanitizing NUL bytes via `BleDisStringSanitizer.sanitizeExistingDevicesTable(db)`), drop `DEVICES_V3`, and `return` immediately without falling through to `<= 4..18`, achieving 100% `onCreate`/`onUpgrade` schema parity (`Rule 64`) with zero `SQLiteException` and zero duplicate location rows.
  20. *SportType Placeholder Filtering (`REQ-SET-147.20`)*: `SportTypeDatabaseManager.getSportTypes(BSportType)` SHALL filter `COALESCE(is_placeholder, 0) = 0`.
  21. *`TTSportType` Null App-Context Fallback (`REQ-SET-147.21`)*: `TTSportType.toString()` SHALL guard `TrainingApplication.getAppContext() != null` (falling back to `name()`).
  22. *§2.5 Repository Encapsulation, Batch N+1 Elimination & `banalservice/` -> `ui/` Decoupling (`REQ-SET-147.22`)*: `SportTypeViewModel` and `EditSportTypeDialog` SHALL delegate all sport-type CRUD, `canDelete`, equipment options, and link updates through `SportTypesRepository`/`EquipmentRepository` with zero direct `*DatabaseManager`/`*DbHelper`/SQLite database/`Cursor` references.
  23. *§2.5 Repository Encapsulation, Batch N+1 Elimination & `banalservice/` -> `ui/` Decoupling (`REQ-SET-147.23`)*: `EquipmentSensorOrdering.kt` SHALL remove `getLegacyComparator`, ratcheting `ArchitectureConformanceContractTest.BASELINE_ALLOWED_UI_DB_CALLERS` from `20 -> 17`.
  24. *§2.5 Repository Encapsulation, Batch N+1 Elimination & `banalservice/` -> `ui/` Decoupling (`REQ-SET-147.24`)*: `DeviceDataRepository` SHALL eliminate raw `devicesDatabaseManager.database.update(...)` / `.query(...)` calls in favor of domain methods on `DevicesDatabaseManager`.
  25. *§2.5 Repository Encapsulation, Batch N+1 Elimination & `banalservice/` -> `ui/` Decoupling (`REQ-SET-147.25`)*: `RawDeviceDataProvider` SHALL support batch pre-loaded snapshots (`O(1)` queries per table across `loadAllDevices()`).
  26. *§2.5 Repository Encapsulation, Batch N+1 Elimination & `banalservice/` -> `ui/` Decoupling (`REQ-SET-147.26`)*: `DevicesDatabaseManager` (`SensorOrdering` in `banalservice/devices/`), `PolarOfflineGattCoordinator` (`PolarBackfillPersistencePort` wired in `TrainingApplication` via `WorkoutPolarBackfillAdapter`), and `DeviceManager` (`DeviceRegistryGateway` + `DevicesDbRegistryAdapter` + `PairedRemoteDeviceRecord`, keeping both `DeviceManager` and `BANALService` at `0` `ui.*` imports) SHALL eliminate all upward imports/calls into `ui.*` packages.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
**Acceptance Criteria (Given-When-Then)**:
• *Given* `BANALService.onCreate()`, `BANALServiceComm.setUserSelectedSportTypeId()`, `DeviceManager` init/receivers, `CyclingPowerMetricsDevice` init, `DeviceDataRepository.deleteDevice()`, and `SportTypeViewModel` (`availableEquipment`/`getDetailedStats`/`deleteSportType`), *When* invoked from the Main Thread, *Then* zero synchronous SQLite queries execute on the Main Thread, `deleteDevice()` cleans up `EquipmentDbHelper` links + `bikePowerSensorFlagsTable`, `_allDevices` updates atomically without lost updates, `SportTypesRepository.isIndoorSportType()` issues `1` query, and `deleteSportType(systemId)` preserves equipment links when `canDelete(id) == false`.
• *Given* `AttFusedHardwareBinder`, `SmartBrakeLightDetector`, and `SpeedAndLocationDevice`, *When* IMU sensors are registered and unregistered (or partial registration fails), *Then* `registerListener(..., handler)` receives a non-Main `HandlerThread` `Handler`, listeners unregister before `quitSafely()`, and zero threads leak.
• *Given* active `SmartphoneRawTelemetryRecorder` / `PolarRawTelemetryRecorder` sessions with a slow drain coroutine, *When* `stopActiveSession()` / `startActiveSession()` runs or cancellation/rename-failure occurs, *Then* `runBlocking` runs outside locks, `CancellationException` is never swallowed, and a failed replacement preserves any existing `targetFile`.
• *Given* a real SQLite v3 `Devices.db` (`DEVICES_V3` with ANT+ rows incl. unknown deviceType byte) upgraded to v18, *When* `onUpgrade(db, 3, 18)` executes, *Then* zero `SQLiteException` occurs, valid v3 rows migrate without duplicate smartphone location rows, `DEVICES_V3` is dropped, and tables/columns match fresh `onCreate(db)` 100%; `getAllDevicesForCache()`/`isPaired()` close cursors on exception; `getSportTypes()` excludes `IS_PLACEHOLDER = 1`; `TTSportType.toString()` returns non-null when app context is null.
• *Given* `loadAllDevices()` with `N >= 10` devices, *When* `RawDeviceDataProvider` hydrates via batch snapshot, *Then* query count stays `O(1)` per table; `SportTypeViewModel` & `EditSportTypeDialog` contain zero DB/Cursor refs; `DeviceDataRepository` has zero `.database.update`/`.query`; `DevicesDatabaseManager`, `PolarOfflineGattCoordinator`, and `DeviceManager` have zero `ui.*` imports/references.

**Invariants**: `SportTypeViewModel` preserves `@JvmOverloads` `Application`-only public constructor (`§3.5`); `SmartBrakeLightDetector` keeps `RadarLightController.triggerBrakeLight` outside `detectorLock` (`REQ-CON-056.4`); `AttFusedDeviceHardwareHelper` keeps partial-registration rollback (`ATT-10131`); `DevicesDbHelper.DB_VERSION` remains `18`; `EquipmentSensorOrdering` sort order & `EquipmentSensorMatrixContractTest` unchanged; monolith LoC budgets strictly respected (`DeviceManager <= 1,708`, `DevicesDatabaseManager <= 1,671`, all others `<= 1,500`); `0` `strings.xml` edits.

### REQ-SET-148: Polar H10 Offline RR Backfill PMD Quiescence, Decoupled Long-Workout Fetch Budget & Bounded PFTP Error 303 Recovery (`ATT-10383`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-148`
- **System Requirement(s)**: `SYSREQ-DEX-007`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarPmdStreamCoordinator.kt`, `PolarOnlineStreamingBridge.kt`, `PolarH10OfflineController.kt`, `PolarSyncOutcome.kt`, `my_btle_device.md`
- **Rationale**: On a 60-minute Pixel 10 run (`ATT-10383`, Workout `#8473`, Polar H10 `250FA637` FW `5.0.0`), all 5 post-workout and Aftermath PFTP backfill attempts failed with `TimeoutCancellationException: Timed out waiting for 30000 ms` wrapped by `BDBleApiImpl.handleError()` and looped on `BlePsFtpUtils$PftpResponseError: Air packet lost! Error: 303` because `PolarOnlineStreamingBridge.pauseForOfflineSync()` left 200 Hz PMD `ACC` streaming active on the H10 during PFTP, `PolarH10OfflineController` wrapped the entire BLE + SQLite + HRV recompute + export workflow in a monolithic 30 s timeout, and throttled idle BLE intervals (`interval=384, latency=1`, 480–960 ms) + desynced PFTP RFC76 pipes had no bounded disconnect-reconnect recovery (refining `REQ-SET-105.2`/`.4`, `REQ-SET-106.3`, `REQ-SET-120.2`, `REQ-SET-129.4`, and `SYSREQ-DEX-007`).
- **Description**:
  1. *PMD Quiescence During Offline GATT Yield & Demand-Gated Resume (`REQ-SET-148.1`)*: When `PolarOfflineGattCoordinator.withGattYieldAndPolarApi()` acquires an offline yield lease, `PolarOnlineStreamingBridge.pauseForOfflineSync()` SHALL atomically cancel active live PMD collector jobs and renegotiations (`StreamSlot.ACC`, and on Verity Sense `StreamSlot.GYRO`/`StreamSlot.PPI`) via `PolarPmdStreamCoordinator`, distinguish `activeSlotsStopped` from cancelled renegotiations (unioned additively into `deferredForYieldSlots`), release `ACC_OWNER_ONLINE` under `slotLock (L3) -> accLock (L4) -> aliasLock (L5)`, and invoke `api.stopStreaming(sessionId, ...)` strictly outside all locks and strictly for `activeSlotsStopped` (preventing duplicate `stopStreaming()` deadlocks mid-renegotiation) before PFTP runs without disturbing live 1 Hz `HR` (`0x2A37`) or sibling Polar sensors (`REQ-SET-118.3`).
  2. *PMD Quiescence During Offline GATT Yield & Demand-Gated Resume (`REQ-SET-148.2`)*: While `isOfflineGattYielded() == true`, `launchYieldAwarePmdStream()` SHALL defer new PMD launches and atomically record any in-flight PMD slot that aborts/exits mid-yield in `deferredForYieldSlots` under `slotLock` (closing the `acquireOfflineGattYieldLease` -> `pauseForOfflineSync` lost-resume race).
  3. *PMD Quiescence During Offline GATT Yield & Demand-Gated Resume (`REQ-SET-148.3`)*: `startPpiCollection()` SHALL gate workout-mode `forceStopFirmwarePpi` on `!isOfflineGattYielded()`.
  4. *PMD Quiescence During Offline GATT Yield & Demand-Gated Resume (`REQ-SET-148.4`)*: `collectPmdWithAlreadyInStateRecovery(shouldContinue = { !isOfflineGattYielded() })` SHALL exit without emitting false `PolarPmdStreamWarning` alerts.
  5. *PMD Quiescence During Offline GATT Yield & Demand-Gated Resume (`REQ-SET-148.5`)*: Upon final lease release (`resumeAfterOfflineSync()`), paused PMD slots SHALL resume automatically if connected and `isStreamingDemanded() == true`, remain deferred if connected with `isStreamingDemanded() == false` (resuming on rising demand directly in `onLiveConsumerDemandChanged(true)` and prior to `isBridgeInactiveForLifecycle()` in `onTrackingModeChangedForLifecycle()`), with `onAccRenegotiationAborted()` migrated to `deferredForYieldSlots` + demand gating and clearing on disconnect/`shutDown()`.
  6. *Decoupled Long-Workout PFTP Fetch Budget & Post-Yield Processing (`REQ-SET-148.6`)*: `PolarH10OfflineController` SHALL decouple timeout budgets into bounded BLE connect (`STOP_CONNECTION_TIMEOUT_MS = 5_000L` stop-time / `PENDING_CONNECTION_TIMEOUT_MS = 30_000L` pending), bounded feature readiness (`FEATURE_READY_TIMEOUT_MS = 20_000L`), and a dedicated PFTP `fetchExercise()` download timeout (`FETCH_EXERCISE_TIMEOUT_MS >= 120_000L` ms, honoring lowered `@VisibleForTesting backfillTimeoutMs` overrides).
  7. *Decoupled Long-Workout PFTP Fetch Budget & Post-Yield Processing (`REQ-SET-148.7`)*: Post-fetch SQLite patching (`WorkoutSamples.db`, `WorkoutRr.db`, `AccumulatedSensors`, sidecar), `PostWorkoutPhysiologyRecomputer`, `HrvPostWorkoutRecomputer`, `WorkoutRepository.refreshWorkout()`, and `ExportManager` SHALL execute strictly outside the BLE/PFTP timeout wrapper and after releasing the offline GATT yield lease.
  8. *Bounded PFTP `Error: 303` / Stalled-Link Recovery & Transactional Flash Cleanup (`REQ-SET-148.8`)*: `PolarSyncFailureClassifier.isRecoverablePftpSequenceError()` SHALL detect `BlePsFtpUtils.PftpResponseError` (`error == 303` / `"Air packet lost"`) across cause chains.
  9. *Bounded PFTP `Error: 303` / Stalled-Link Recovery & Transactional Flash Cleanup (`REQ-SET-148.9`)*: On recoverable PFTP `Error: 303` during `requestRecordingStatus()`, `listExercises()`, or `fetchExercise()` — or on stalled `fetchExercise()` timeout in `syncPendingWorkoutResult()` — `PolarH10OfflineController` SHALL perform at most `MAX_PFTP_RECOVERY_ATTEMPTS = 1` bounded clean disconnect-reconnect cycle (`forceDisconnectDevice(..., clearRegistrations = false)` on managed APIs / `disconnectFromDevice` on unmanaged mocks -> settle delay -> `connectWithinTimeout` -> `awaitFeaturesReady`) without prematurely calling `removeExercise()`.
  10. *Bounded PFTP `Error: 303` / Stalled-Link Recovery & Transactional Flash Cleanup (`REQ-SET-148.10`)*: `api.removeExercise()` SHALL execute strictly after atomic SQLite commit (and `clearPolarSyncPending` in deferred sync, including the empty-`hrSamples` path across Phases `2 -> 3a -> 3b`) via a bounded post-commit cleanup lease (`PFTP_CLEANUP_TIMEOUT_MS >= 25_000L`, default `30_000L`, capped by lowered `backfillTimeoutMs`, applying `pmdStopSettleDelayMs` when an active bridge session was yielded) reusing an already-connected managed session without re-awaiting `bleSdkFeatureReady` when `isDeviceConnected(targetId)` stays `true`.
  11. *Wrapped `TimeoutCancellationException`, Armed-Token Safety, Zero-Gap Fast Path & Architecture Ceilings (`REQ-SET-148.11`)*: When `BDBleApiImpl` wraps `TimeoutCancellationException` in plain `java.lang.Exception`, `PolarH10OfflineController` SHALL check `currentCoroutineContext().ensureActive()` (rethrowing genuine parent cancellation), classify the failure as `PolarSyncFailureReason.TRANSFER_TIMEOUT`, persist `polarSyncPending = 1` + stop-time failure telemetry, leave flash intact, clear armed state strictly via `clearArmedStateIfTokenMatches(expectedArmedToken)`, and preserve the zero-gap fast path (`needsBackfill == false`) unchanged.
  12. *Wrapped `TimeoutCancellationException`, Armed-Token Safety, Zero-Gap Fast Path & Architecture Ceilings (`REQ-SET-148.12`)*: Modified files SHALL stay within (; `PolarVeritySenseOfflineController.kt` & `PolarOfflineGattCoordinator.kt` untouched), preserve pinned JVM signatures and the 5-level acyclic lock DAG (`REQ-SET-144.4`), and synchronize `my_btle_device.md` & `SYSREQ-DEX-007` docs.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Refines `REQ-SET-105.2`/`.4` (`:2389-2399`), `REQ-SET-106.3` (`:2434-2437`), `REQ-SET-120.2` (`:2902`), `REQ-SET-129.4` (`:3146`), and `SYSREQ-DEX-007` (`docs/system/sysreq_data_exchange.md:138`).
  2. *Historical Origin & Commit Trace*: `60ec5c3b` (`ATT-7918`), `d035214c` (`ATT-7919`), `ed05d679` (`ATT-9175`), `3c36ab24` (`ATT-9612`), `04fdd827` (`ATT-10382`).
  3. *Root Reason for Existing Formulation*: `ATT-7918` set 30 s for short swims prior to 200 Hz live PMD ACC (`ATT-8016`/`ATT-9346`) to keep stop-time bounded on unreachable straps; `ATT-9175` paused bridge timers/reconnects without pausing active PMD streams.
  4. *Preservation of Core Invariants*: Preserves disconnected stop-time fast-fail (`REQ-SET-119.3`), `5 s` `STOP_CONNECTION_TIMEOUT_MS`, zero-gap fast path (`needsBackfill == false`), SQLite-before-`removeExercise` transactional safety, sibling Polar isolation (`REQ-SET-118.3`), 5-level acyclic lock DAG (`REQ-SET-144.4`), typed `PolarSyncResult` (`REQ-SET-119.4`), pinned JVM signatures, and zero DB/UI/string changes.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a Polar H10 streaming 200 Hz `ACC` (or Verity Sense `ACC`/`GYRO`/`PPI`), *When* `withGattYieldAndPolarApi()` acquires an offline yield lease, *Then* `pauseForOfflineSync()` cancels PMD collectors, releases `ACC_OWNER_ONLINE`, and calls `api.stopStreaming()` before PFTP runs without false `PolarPmdStreamWarning` alerts, and `resumeAfterOfflineSync()` restores streams when connected + demanded (or upon rising demand).
• *Given* a 60+ min Polar H10 offline RR recording, *When* `stopAndBackfillWorkout()` or `syncPendingWorkout()` fetches it, *Then* `fetchExercise()` uses a dedicated `>= 120_000L` ms timeout, and SQLite patching, HRV/physiology recomputation, and export execute strictly outside the BLE timeout wrapper after releasing the offline GATT yield lease.
• *Given* `PftpResponseError` (`Error: 303`) or a stalled `syncPendingWorkout()` transfer, *When* recovery runs, *Then* at most `1` bounded disconnect-reconnect cycle resets PFTP without premature `removeExercise()`, and `removeExercise()` runs strictly after SQLite commit and `clearPolarSyncPending`.
• *Given* `BDBleApiImpl`-wrapped `TimeoutCancellationException`, *When* `fetchExercise()` times out, *Then* the controller classifies `TRANSFER_TIMEOUT`, preserves armed token for subsequent workouts, persists `polarSyncPending = 1`, leaves flash intact, and preserves the zero-gap fast path.

**Invariants**: Disconnected stop-time fast-fail & `5 s` `STOP_CONNECTION_TIMEOUT_MS` (`REQ-SET-119.3`); zero-gap fast path; SQLite-before-`removeExercise`; sibling isolation (`REQ-SET-118.3`); 5-level acyclic lock DAG (`REQ-SET-144.4`); `PolarOnlineStreamingBridge.kt <= 1,490`, `PolarVeritySenseOfflineController.kt` & `PolarOfflineGattCoordinator.kt` untouched; pinned JVM signatures; `0` DB/UI/string edits.

### REQ-SET-149: Polar H10 200 Hz 3D Sternum Live `GROUND_CONTACT_BALANCE` (% L / % R) Derivation & Capability Gating (`ATT-10359`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-149`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarH10GroundContactBalanceTracker.kt`, `PolarH10RunningDynamicsEstimator.kt`, `PolarOnlineStreamingBridge.kt`, `HrmSensorCapabilityHelper.kt`, `DeviceType.java`, `docs/architecture.md`, `my_btle_device.md`
- **Rationale**: `aTrainingTracker` already supports `SensorType.GROUND_CONTACT_BALANCE` (`%` Left share in `[0.0, 100.0]`), 1-Hz/lap persistence, FIT export/import, and Aftermath charts (`ATT-10308`), but `PolarH10RunningDynamicsEstimator` (`REQ-SET-116`) only projects 200 Hz sternum acceleration onto 1D vertical gravity. Extending the 200 Hz sternum estimator with SO(3)-invariant 3D Horizontal (Sagittal braking-to-propulsion + Mediolateral `e_Up x e_Fwd`) Left/Right step parity tracking over sub-sample `IC`/`TO` stance boundaries (`ATT-10361`) unlocks live and post-workout Ground Contact Balance for Polar H10 runners across upright, tilted, and inverted strap orientations without additional hardware (cross-lane ID collision guard skips `REQ-SET-148` for sibling `ATT-10361`).
- **Description**:
  1. *SO(3)-Invariant 3D Axis Decomposition & Sub-Sample `IC`/`TO` GCT Parity (`REQ-SET-149.1`)*: `PolarH10RunningDynamicsEstimator` SHALL store 3D dynamic sternum acceleration `(dx, dy, dz)` in pre-allocated `DoubleArray(HISTORY_CAPACITY)` ring buffers (O(1) memory, zero per-sample heap allocations) alongside vertical `historyDynMps2`.
  2. *SO(3)-Invariant 3D Axis Decomposition & Sub-Sample `IC`/`TO` GCT Parity (`REQ-SET-149.2`)*: The system SHALL consume the sub-sample linearly interpolated `IC`/`TO` stance duration (`STANCE_BOUNDARY_FRACTION = 0.168`, preserving sibling `ATT-10361`) and `(icIdx, peakIdx, toIdx)` indices per completed running step.
  3. *SO(3)-Invariant 3D Axis Decomposition & Sub-Sample `IC`/`TO` GCT Parity (`REQ-SET-149.3`)*: In the horizontal plane orthogonal to `0.25 Hz` low-pass `e_Up = g / |g|`, the balance tracker SHALL pair-average consecutive stance braking-to-propulsion vectors (`bp = post_mean - pre_mean`, cancelling alternating lateral terms in 2 steps) into an EMA `e_Fwd` re-orthogonalized against `e_Up`, and derive anatomical Left as **`e_Left = e_Up x e_Fwd`** (100% invariant to strap tilt, twist, or `180°` upside-down mounting).
  4. *SO(3)-Invariant 3D Axis Decomposition & Sub-Sample `IC`/`TO` GCT Parity (`REQ-SET-149.4`)*: Using the mediolateral stance dipole `ml_k = pre_ml - 0.5 * post_ml` (`ml_k < 0 -> Left`, `ml_k > 0 -> Right`), consecutive alternating L/R stride pairs SHALL accumulate into rolling `8`-stride-pair primitive `DoubleArray(8)` Left/Right GCT windows (growing warm-up `3..8` stride pairs), emitting `GCT_L / (GCT_L + GCT_R) * 100` rounded to `0.1%` and clamped to physiological `[35.0, 65.0]%` (strictly inside `(0.0, 100.0]`).
  5. *Orientation/SNR Hysteresis, Walking `< 130 spm` & Standstill/Gap Suppression (`REQ-SET-149.5`)*: Balance publication SHALL be gated on locked sagittal orientation (`fwdSteps >= 3`, `|fwd| >= 0.35 m/s²`), mediolateral dipole amplitude (`mlAbsEma >= 0.35 m/s²`, hysteresis drop `< 0.25 m/s²`), and step-to-step alternation consistency (`altConsistencyEma >= 0.70`, hysteresis drop `< 0.55`), cleanly suppressing `GROUND_CONTACT_BALANCE` to `null` (while keeping `VO` and `GCT` active) on 1D vertical-only waveforms, low lateral SNR, or ambiguous strap orientation.
  6. *Orientation/SNR Hysteresis, Walking `< 130 spm` & Standstill/Gap Suppression (`REQ-SET-149.6`)*: Walking (`effectiveCadenceSpm < 130.0 spm`), standstill (`>= 2.5 s`), sample gaps (`> 500 ms`), low sample rates (`avgDtMs > 7.5 ms`), and `reset()` SHALL clear balance windows and emit `onGroundContactBalance(null)` at most once per active-to-suppressed transition (zero redundant `null` spam) without contaminating post-walk recovery.
  7. *Dynamic `PolarOnlineStreamingBridge` Registration & Teardown Hygiene (`REQ-SET-149.7`)*: `PolarOnlineStreamingBridge` SHALL register `MySensor<Double>(this, SensorType.GROUND_CONTACT_BALANCE)` exclusively for Polar H10 (`!isVeritySense`) during `BSportType.RUN` under `sensorStateLock` (`REQ-SET-144.1`), wire `runningDynamicsEstimator`'s optional `onGroundContactBalance` callback to `mGroundContactBalanceSensor?.newValue(balancePct)`, and deactivate/unregister/null `mGroundContactBalanceSensor` cleanly on sport switch away from `BSportType.RUN`, `unregisterSensors()`, and `shutDown()` (never registering it on Verity Sense, non-running sports, or `BTLEHeartRateDevice`), while keeping.
  8. *H10-Only Capability & `DeviceType` Gating (`REQ-SET-149.8`)*: `HrmSensorCapabilityHelper.requiresPolarLiveImu(SensorType.GROUND_CONTACT_BALANCE)` SHALL return `true`.
  9. *H10-Only Capability & `DeviceType` Gating (`REQ-SET-149.9`)*: `HrmSensorCapabilityHelper.isSensorSupported(...)` SHALL restrict `GROUND_CONTACT_BALANCE` exclusively to BLE Polar H10 with `polarLiveImuEnabled == true` on Android 13+ (`sdkInt == 0 || sdkInt >= TIRAMISU`, matching `VERTICAL_OSCILLATION`/`GROUND_CONTACT_TIME` and excluding Verity Sense, ANT+, non-Polar/H9, and non-opted-in HRMs).
  10. *H10-Only Capability & `DeviceType` Gating (`REQ-SET-149.10`)*: `DeviceType.getDeviceTypeList(SensorType.GROUND_CONTACT_BALANCE)` SHALL include `DeviceType.HRM` so `SensorSourceDialog` and `DevicesDatabaseManager.getDeviceIdAndNameLists()` surface eligible Polar H10 straps while `STEP_LENGTH`/`VERTICAL_RATIO` remain excluded from `DeviceType.HRM`.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
**Acceptance Criteria (Given-When-Then)**:
• *Given* `200 Hz` 3D Polar H10 synthetic waveforms (`50/50`, `52/48`, `48/52`, `35°+25°` tilted, `180°` upside-down), *When* processed by `PolarH10RunningDynamicsEstimator`, *Then* `latestGroundContactBalancePct` converges within `±0.5%` of ground truth with `<= 0.1%` tilt/inversion delta, whereas 1D vertical / low lateral SNR (`< 0.25 m/s²`), `< 130.0 spm` walk, and `>= 2.5 s` standstill suppress balance cleanly to `null` (single-null non-spam) while keeping VO/GCT intact on active running.
• *Given* archived `2026-12-07_173436.polar_raw.csv.gz` (`deviceId = 250FA637`, 61-min forest run, `738,180` ACC samples), *When* replayed end-to-end, *Then* active running emits stable balance (`mean` in `48.0..52.0% L`, `stdev <= 2.0%`), `0` balance emissions occur during the `2218..2260 s` stop, and `180°` upside-down replay matches upright mean within `<= 0.05%`.
• *Given* `PolarOnlineStreamingBridge`, `HrmSensorCapabilityHelper`, `DeviceType`, and `SensorSourceDialog`, *When* evaluating `GROUND_CONTACT_BALANCE`, *Then* only opted-in Android 13+ BLE Polar H10 registers/appears for `BSportType.RUN` (cleanly unregistered on sport switch/disconnect/shutdown), Verity Sense/ANT+/non-opted-in HRMs are excluded, and `PolarOnlineStreamingBridge.kt <= 1,496 / 1,500` LoC.

**Chesterton's Fence (`REQ-PRO-022`)**:
1. *Original Requirement ID & Target*: Refines `REQ-SET-116` (`req_settings_profiles.md:2762`), `REQ-CON-057`/`REQ-CON-064` (`req_tracking_cockpit_part3.md:1606,1965`), and `REQ-EXP-054.1` (`RunningDynamicsFormattersAndMathTest.kt:88`).
2. *Historical Origin & Commit Trace*: `6be4eb31` (`ATT-8018`), `530b576f` (`ATT-10386`), `aed8c02d` (`ATT-8991`), `bdc89438` (`ATT-8446`), `085a2752`/`4fa294bf` (`ATT-8191`/`ATT-10011`).
3. *Root Reason for Existing Formulation*: `ATT-8018` only projected 1D vertical gravity (VO + GCT), so `ATT-8191`/`ATT-8991` intentionally omitted `DeviceType.HRM` from `GROUND_CONTACT_BALANCE` to avoid advertising an unimplemented sensor channel.
4. *Preservation of Core Invariants*: Existing VO/GCT formulas, `ATT-10361` sub-sample `IC`/`TO` interpolation (`0.168`), `< 130 spm` walk & `>= 2.5 s` standstill suppression, Verity Sense/ANT+/non-opted-in exclusion, `STEP_LENGTH`/`VERTICAL_RATIO` HRM exclusion, `BTLEHeartRateDevice.java`, SQLite schemas, FIT codecs, and 9-locale strings remain 100% preserved.

### REQ-SET-154: Polar Verity Sense Fresh-Connection Offline Feature Readiness, Dynamic Swim PFTP Fallback & Initial BLE HR Startup Grace (`ATT-10858`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-154`
- **System Requirement(s)**: `SYSREQ-DEX-007`, `SYSREQ-TRK-002`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolarVeritySenseOfflineController.kt`, `PolarOfflineGattCoordinator.kt`, `WorkoutSamplesDatabaseManager.java`, `WorkoutSamplesHrRrBackfillHelper.kt`
- **Localization Parity**: `N/A - 0 string changes`
- **Rationale**: On physical Polar Verity Sense hardware (`polar-ble-sdk-8.6.0`), `assets/polar_device_capabilities.json` inherits `activityDataSupported: false` for `"sense"` and `"oh1"`, so `bleSdkFeatureReady(..., FEATURE_POLAR_TRAINING_DATA)` is never emitted. Awaiting `FEATURE_POLAR_TRAINING_DATA` on fresh BLE connections caused deterministic `20 s` `TRANSFER_TIMEOUT` failures, while zero-grace `hasMissingHeartRateSamples()` triggered unnecessary stop-time backfill on normal `1–5 s` initial BLE HR warm-up null rows.
- **Description**:
  1. *Verity Sense / OH1 Offline Feature Readiness (`REQ-SET-154.1`)*: On fresh BLE connections across stop-time cleanup, `stopAndFetchOfflineHr`, `removeOfflineRecord`, and Aftermath retry sync, `PolarVeritySenseOfflineController` SHALL await exclusively `FEATURE_POLAR_OFFLINE_RECORDING` via `PolarOfflineGattCoordinator.awaitFeaturesReady()` so readiness completes as soon as PMD and PFTP report ready without waiting for the unreachable `bleSdkFeatureReady(FEATURE_POLAR_TRAINING_DATA)` callback while preserving `FEATURE_POLAR_TRAINING_DATA` in `PolarOfflineGattCoordinator.ALL_POLAR_FEATURES`.
  2. *Dynamic Pool-Swim PFTP Fallback Readiness (`REQ-SET-154.2`)*: When raw offline HR listing yields no matching entry, `PolarVeritySenseOfflineController` SHALL dynamically verify alias-aware PFTP training-session readiness (`FEATURE_POLAR_FILE_TRANSFER` or `FEATURE_POLAR_TRAINING_DATA` via `PolarOfflineGattCoordinator.isAnyFeatureReadyAcrossAliases()`) before invoking `getTrainingSessionReferences()`, `getTrainingSession()`, and `deleteTrainingSession()` so White Swimming Mode lap, distance, and HR import continues without blocking on unsupported callbacks.
  3. *Callback-Driven Synchronous Readiness Re-Check (`REQ-SET-154.3`)*: Whenever any `bleSdkFeatureReady` callback matching the target Polar device or its registered aliases arrives during `PolarOfflineGattCoordinator.awaitFeaturesReady()`, the coordinator SHALL re-evaluate `isFeatureReadyAcrossAliases()` for all remaining unready required features across both managed (`isManagedApi`) and unmanaged (`apiOverride`) sessions so synchronous SDK feature readiness immediately satisfies pending waits.
  4. *Initial BLE Startup Grace in Missing-HR Detection (`REQ-SET-154.4`)*: `WorkoutSamplesDatabaseManager.hasMissingHeartRateSamples()` (delegated to `WorkoutSamplesHrRrBackfillHelper`) SHALL return `false` when at least one positive `SensorType.HR` sample exists, zero missing (`NULL` or `<= 0`) `SensorType.HR` rows occur after the first positive HR row, and leading missing startup rows stay within `<= 5` rows and `<= 5` seconds elapsed (`MAX_INITIAL_HR_STARTUP_GRACE_SECONDS = 5L`), while returning `true` for missing/empty tables, zero positive HR rows, any mid-workout or trailing HR dropout, or any leading startup gap exceeding `5` rows or `5` seconds.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `[Verified]` `REQ-SET-109` (Verity stop-time HR backfill & zero-gap fast path), `REQ-SET-110` (Verity swim session reader), and `REQ-SET-129` (alias-aware `20 s` `awaitFeaturesReady()`).
  2. *Historical Origin & Commit Trace*: `5795a8d2` (`ATT-7924`), `8f4df4f8` (`ATT-8000`), `34b78941` (`ATT-8690`), `b17c6563` (`ATT-9611`), `ATT-9612`.
  3. *Root Reason for Existing Formulation*: `ATT-8000` added `FEATURE_POLAR_TRAINING_DATA` to `REQUIRED_OFFLINE_FEATURES` assuming Verity Sense emitted its readiness callback like Polar watches, and `ATT-7918`/`ATT-7924` checked strict `validHrCount < totalCount` before physical traces revealed `1–5 s` initial BLE HR warm-up null rows.
  4. *Preservation of Core Invariants*: Preserves `FEATURE_POLAR_TRAINING_DATA` in `ALL_POLAR_FEATURES` (`REQ-SET-110.1`), pool-swim session import (`REQ-SET-110`/`REQ-SET-111`), single-DB `shouldBackfill()` contract (`REQ-SET-109.3`), zero `WorkoutRr.db` writes by Verity, `MAX_HR_MATCH_TOLERANCE_MS = 5_000L` (`REQ-SET-130.2`), 1-arg `hasMissingHeartRateSamples(String)` signature, and zero UI/string/DB schema changes.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a Polar Verity Sense on a fresh BLE connection with no open `PolarOnlineStreamingBridge` PFTP session where `bleSdkFeatureReady` emits only `FEATURE_POLAR_OFFLINE_RECORDING` (never `FEATURE_POLAR_TRAINING_DATA`), *When* stop-time cleanup, `stopAndFetchOfflineHr`, `removeOfflineRecord`, or Aftermath `syncPendingWorkoutResult()` executes, *Then* feature readiness succeeds without `TRANSFER_TIMEOUT` and completes download/cleanup cleanly.
  • *Given* a workout with continuous live `SensorType.HR` after `1–5` leading warm-up null rows (`<= 5 s` elapsed, `0` mid-workout or trailing gaps), *When* `hasMissingHeartRateSamples()` / `shouldBackfill()` runs at workout stop or retry, *Then* it returns `false` so zero-gap cleanup runs without unnecessary PFTP download or stranded retry banners, whereas `0` valid HR rows, `>= 6` leading rows, `> 5 s` leading span, or any single missing HR row after the first valid HR returns `true`.
  • *Given* a White Swimming Mode pool-swim workout on Verity Sense where raw offline HR listing has no match and synchronous `isFeatureReady` reports `FEATURE_POLAR_FILE_TRANSFER` or `FEATURE_POLAR_TRAINING_DATA` ready after `FEATURE_POLAR_OFFLINE_RECORDING`, *When* stop-time or Aftermath sync runs, *Then* `getTrainingSessionReferences()` / `getTrainingSession()` / `deleteTrainingSession()` import swim HR, laps, and distance without blocking on `bleSdkFeatureReady(FEATURE_POLAR_TRAINING_DATA)`.
- **Invariants**: `PolarOfflineGattCoordinator.ALL_POLAR_FEATURES` keeps `FEATURE_POLAR_TRAINING_DATA`; `WorkoutRr.db` stays untouched by Verity Sense; post-commit-only flash deletion; `PolarOnlineStreamingBridge.kt` & `PolarH10OfflineController.kt` untouched; exact 1-arg `hasMissingHeartRateSamples(String)` JVM signature preserved; `0` UI/string/DB schema changes.

### REQ-SET-155: Independent Polar Verity Sense Optical PPI Toggle, Bridge Selection & Consolidated Notice (`ATT-10903`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-155`
- **System Requirement(s)**: `SYSREQ-TRK-002`, `SYSREQ-TRK-012`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `DevicesDatabaseManager.java`, `DevicesDatabaseMigrationV21Helper.kt`, `DatabaseSchemaRegistry.kt`, `DeviceRegistryGateway.kt`, `DevicesDbRegistryAdapter.kt`, `DeviceData.kt`, `RawDeviceDataProvider.kt`, `DeviceDataRepository.kt`, `BANALService.java`, `DeviceManager.java`, `PolarOnlineStreamingBridge.kt`, `PolarBridgeStreamPolicy.kt`, `EditDeviceViewModel.kt`, `EditDeviceDialog.kt`, `EditDevicePolarSection.kt`, `res/values*/strings_devices.xml`
- **Localization Parity**: `9/9` locales (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) in `strings_devices.xml`
- **Rationale**: Decouples Polar Verity Sense resting optical PPI streaming (needed for Morning HRV Check) from Live IMU (`ACC`/`GYRO`) opt-in by persisting an independent `polarPpiEnabled` flag (defaulting `true` for Verity Sense on Android 13+) and presenting the optical PPI switch above the Live IMU switch with one consolidated notice (`ATT-10903`).
- **Description**:
  1. *`Devices.db` v20 -> v21 Persistence & Backup Parity (`REQ-SET-155.1`)*: `DevicesDatabaseManager` SHALL upgrade `Devices.db` from version `20` to `21` by adding `polarPpiEnabled` (`int DEFAULT 0`) symmetrically across fresh creation and upgrade, backfilling `1` once for existing Bluetooth LE Polar Verity Sense rows and defaulting new Verity Sense inserts to `1` while keeping Polar H10 and all other devices at `0` with `DatabaseSchemaRegistry` parity.
  2. *Android 13+ Polar Bridge Selection Matrix (`REQ-SET-155.2`)*: On Android 13 (`API 33`) and newer, `DeviceManager` SHALL instantiate `PolarOnlineStreamingBridge` for an eligible Polar HRM when `polarLiveImuEnabled` is `true` or when the sensor is a Verity Sense with `polarPpiEnabled` set to `true`, falling back to `BTLEHeartRateDevice` when both flags are `false` or on `< API 33`.
  3. *Independent Optical PPI vs. Live IMU Stream Gating (`REQ-SET-155.3`)*: `PolarOnlineStreamingBridge` SHALL gate `ACC`/`GYRO` streams and IMU-derived cadence, stride, and running-dynamics sensor registration strictly on `polarLiveImuEnabled == true` while gating optical `PPI` streaming strictly on `isVeritySense == true`, `polarPpiEnabled == true`, and non-workout resting modes (`REQ-SET-126.1`), never probing `PPI` on Polar H10.
  4. *Atomic Broadcast & Ordered Live Toggle Reconfiguration (`REQ-SET-155.4`)*: On saving a change to `polarPpiEnabled` or `polarLiveImuEnabled` for a paired Bluetooth LE Polar HRM, `DeviceDataRepository` and `DeviceManager` SHALL dispatch a single change broadcast and execute ordered teardown and recreation whenever the active handler class or `(polarLiveImuEnabled, polarPpiEnabled)` stream configuration diverges from persisted state without leaking sensors.
  5. *Verity-Only Optical PPI Card Placement & Single Notice (`REQ-SET-155.5`)*: In `EditDeviceDialog`, Polar Verity Sense BLE devices SHALL render the optical PPI switch card above `PolarLiveImuCard` behind the Android 13+ gate with a single consolidated notice instead of duplicate notices across both cards, while keeping the optical PPI toggle hidden for Polar H10 and non-BLE devices.
  6. *9-Locale Localization & Architectural Parity (`REQ-SET-155.6`)*: All new optical PPI and shared notice string resources SHALL maintain 100% key and zero-emoji parity across all 9 locales in `values*/strings_devices.xml` while preserving monolith LoC ceilings, public JVM signatures, and SWE.3 detailed-design parity.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: Refines `REQ-HRV-051.2`, `REQ-SET-112.3`/`.4`/`.6`, `REQ-SET-126.1`, and `REQ-CON-050.1.1`/`.1.2` across `DevicesDatabaseManager.java`, `DeviceManager.java`, `PolarOnlineStreamingBridge.kt`, `DeviceDataRepository.kt`, `EditDeviceViewModel.kt`, and `EditDeviceDialog.kt`.
  2. *Historical Origin & Commit Trace*: `f4bef44c` (`ATT-8016`), `1e7a2f0b` (`ATT-8714`), `32ca4857` (`ATT-9176`), `b899a864` (`ATT-9177`), `36e2f833` (`ATT-9345`).
  3. *Root Reason for Existing Formulation*: `ATT-8016` introduced `PolarOnlineStreamingBridge` exclusively behind `polarLiveImuEnabled` (`DEFAULT 0`); `ATT-9176` later added Verity optical PPI onto that bridge without an independent opt-in, and `ATT-9345` gated PPI to resting modes to stop workout HR freezing.
  4. *Preservation of Core Invariants*: Preserves Polar H10 `0x180D` RR & unchanged H10 UI, Android 13+ gate, resting-only Verity PPI gating (`REQ-SET-126.1`), workout `DFA alpha-1` & `WorkoutRr.db` optical exclusion (`REQ-HRV-051.3`/`.4`), `HrmSensorCapabilityHelper` IMU-only gating, offline PFTP yield & `ACC` mutex (`REQ-SET-112.7`/`.8`), and the 5-level acyclic lock DAG (`REQ-SET-144`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a Verity Sense on Android 13+ with default `(polarPpiEnabled = true, polarLiveImuEnabled = false)`, *When* connected in `READY`/Morning HRV mode, *Then* `PolarOnlineStreamingBridge` starts optical `PPI` without `ACC`/`GYRO` or IMU cadence sensors, and stops `PPI` in `TRACKING`/`PAUSED` while `HR` continues.
  • *Given* a Verity Sense with `(false, true)` vs. `(false, false)` vs. API `< 33`, *When* connected, *Then* `(false, true)` runs `ACC`/`GYRO` without `PPI`, while `(false, false)` and API `< 33` use `BTLEHeartRateDevice`.
  • *Given* a Verity Sense vs. Polar H10 opened in `EditDeviceDialog`, *When* viewed, *Then* Verity Sense renders the optical PPI toggle above `PolarLiveImuCard` with one consolidated notice (disabled on API `< 33`), while H10 hides the optical PPI toggle.
  • *Given* an active Verity Sense on Android 13+ toggling `polarPpiEnabled` (or both flags) and saving, *When* broadcast arrives, *Then* `DeviceManager` tears down and recreates the handler to match the new `(polarLiveImuEnabled, polarPpiEnabled)` state without sensor leaks.
- **Invariants**: `Devices.db` v20->v21 `onCreate == onUpgrade` & idempotent user-opt-out preservation; H10 never probes/starts `PPI`; `HrmSensorCapabilityHelper` remains strictly IMU-gated; net-new helpers grounded (`DevicesDatabaseMigrationV21Helper.kt`, `PolarBridgeStreamPolicy.kt`, `EditDevicePolarSection.kt`).

## 6. Privacy, Permissions, Health Connect & Localization

### REQ-PRI-001: Permission Transparency [Implemented]
- **Tests**: `TST-PRI-002`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `MainActivityWithNavigation.kt`
- **Rationale**: The system SHALL provide transparent information about location and background permissions to comply with Android standards and build user trust.
- **Description**: The system SHALL provide transparent information about location and background permissions to comply with Android standards and build user trust.

### REQ-PRI-002: Accessible Privacy Policy [Implemented]
- **Tests**: `TST-MAN-001`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Review
- **Implementation**: `privacy.md`
- **Rationale**: The system SHALL provide an accessible Privacy Policy linked to the source to inform users about data handling practices.
- **Description**: The system SHALL provide an accessible Privacy Policy linked to the source to inform users about data handling practices.

### REQ-PRI-003: Contextual Just-in-Time Permission Flow, Zero-Friction Cold Start, Background Location Escalation, Battery Optimization Exemption & Graceful Settings Return Handling [Verified]
- **Tests**: `TST-PRI-002`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MainActivityWithNavigation.kt`, `ControlTrackingScreen.kt`, `ControlTrackingButton.kt`, `ControlTrackingViewModel.kt`, `PermissionRationaleSheet.kt`, `strings_permissions.xml` (all 9 locales)
- **Rationale**: The system SHALL NOT present modal permission dialogs or battery optimization popups during cold start; it SHALL evaluate permissions contextually when the athlete expresses tracking intent (tapping Start or searching sensors), display educational Material 3 rationale sheets highlighting athletic benefits, enforce the Android 11+ two-step background location cascade ('Allow all the time' / 'Immer zulassen'), handle battery optimization exemption ('Unrestricted' / 'Nicht eingeschränkt') with fail-safe OEM fallback, and handle denied permissions or returns from settings gracefully with an amber warning badge on the Start button and actionable feedback without infinite loops (`ATT-2075`, refined by `ATT-10636`).
- **Description**:
  1. *Cold-Start Modal Permission Suppression (`REQ-PRI-003.1`)*: The system SHALL NOT present modal permission dialogs or battery optimization popups during cold start.
  2. *Contextual Permission & Exemption Flow (`REQ-PRI-003.2`)*: The application SHALL evaluate permissions contextually when the athlete initiates tracking or sensor discovery, display educational Material 3 rationale sheets, enforce the Android 11+ background location and battery exemption cascades, and show an actionable warning badge on denied permissions without infinite loops (`ATT-2075`).
  3. *Non-Duplicated Rationale Copy (`REQ-PRI-003.3`, `ATT-10636`)*: `PermissionRationaleSheet.kt` SHALL render distinct non-duplicated subtitle and value-card descriptions for `BACKGROUND_LOCATION` and `BATTERY_OPTIMIZATION`.
  4. *Guided Permanently-Denied App-Info Instructions (`REQ-PRI-003.4`, `ATT-10636`)*: Whenever `isPermanentlyDenied == true` for `FOREGROUND` or `BACKGROUND_LOCATION`, `PermissionRationaleSheet.kt` SHALL display explicit localized step-by-step App-Info path instructions alongside the explicit *"Open Settings"* CTA.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-PRI-003` (`PermissionRationaleSheet.kt`) while preserving `REQ-PRI-003.1` and `REQ-PRI-003.2`.
2. *Historical Origin & Commit Trace*: `ATT-2075` introduced `PermissionRationaleSheet.kt`; `ATT-10151` migrated it into `AppModalBottomSheet` with stacked full-width CTAs; `ATT-10636` fixes duplicated body strings on `BACKGROUND_LOCATION`/`BATTERY_OPTIMIZATION` and adds explicit localized App-Info path instructions on permanent denial.
3. *Root Reason for Existing Formulation*: `BACKGROUND_LOCATION` and `BATTERY_OPTIMIZATION` originally reused the single legacy string resource in both the sheet subtitle and value-card description, and `isPermanentlyDenied` was only handled for `FOREGROUND`.
4. *Preservation of Core Invariants*: Zero cold-start popups (`REQ-PRI-003.1`), `RationaleType` 5-value enum, `R.string.permission_rationale_open_settings` CTA button compliance at `360dp` in German (`ATT-10151`), and existing `ControlTrackingScreen` caller behavior remain strictly preserved.

### REQ-PRI-004: Mandatory Precise Location Gating and Dynamic Sensor Device Instantiation on Permission Escalation [Verified]
- **Tests**: `TST-PRI-003`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ControlTrackingScreen.kt`, `PermissionRationaleSheet.kt`, `DeviceManager.java`, `BANALService.java`, `MainActivityWithNavigation.kt`, `res/values*/strings.xml`
- **Rationale**: Ensures workout distance, speed, and routes strictly require Precise Location (`ACCESS_FINE_LOCATION`) and dynamically instantiate location sensor devices as soon as permission is escalated without requiring an app restart (`ATT-2357`).
- **Description**:
  1. *Mandatory Precise Location Gating (`REQ-PRI-004.1`)*: `ControlTrackingScreen.kt` (`checkHasLocation`) SHALL return `true` if and only if `ACCESS_FINE_LOCATION` is granted, showing the warning badge and rationale prompt whenever only `ACCESS_COARSE_LOCATION` is granted.
  2. *Precise Location Rationale Messaging (`REQ-PRI-004.2`)*: `PermissionRationaleSheet.kt` SHALL display an explicit explanation (`permission_rationale_precise_location_explanation`) clarifying why Approximate Location cannot record speed, distance, elevation, or routes.
  3. *Dynamic GPS Location Device Instantiation (`REQ-PRI-004.3`)*: `DeviceManager.checkOrInitializeLocationDevices()` SHALL lazily instantiate `SpeedAndLocationDevice_GPS` when paired, `ACCESS_FINE_LOCATION` is granted, and GPS hardware is available, without duplicating existing active devices.
  4. *Dynamic Fused Location Device Instantiation (`REQ-PRI-004.4`)*: `DeviceManager.checkOrInitializeLocationDevices()` SHALL lazily instantiate `SpeedAndLocationDevice_GoogleFused` when paired, `ACCESS_FINE_LOCATION` is granted, and Play Services are available, without duplicating existing active devices.
  5. *Service Permission Re-Evaluation Delegation (`REQ-PRI-004.5`)*: `BANALService.checkOrInitializeLocationDevices()` SHALL delegate cleanly to `DeviceManager` when initialized.
  6. *UI & Activity Lifecycle Re-Evaluation (`REQ-PRI-004.6`)*: `ControlTrackingScreen.kt` (`permissionLauncher`) and `MainActivityWithNavigation.kt` (`onResume`, `onRequestPermissionsResult`) SHALL invoke `checkOrInitializeLocationDevices()` immediately upon `ACCESS_FINE_LOCATION` grant.
  7. *9-Language Localization Parity (`REQ-PRI-004.7`)*: All introduced or modified precise-location strings SHALL maintain 100% parity across all 9 supported locales.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-PRI-003` (*Contextual Just-in-Time Permission Flow*) across `ControlTrackingScreen.kt`, `PermissionRationaleSheet.kt`, `DeviceManager.java`, `BANALService.java`, and `MainActivityWithNavigation.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-2357` after Android 12+ athletes downgraded location permission to Approximate and `BANALService` failed to instantiate location sensors post-escalation without process restart.
3. *Root Reason for Existing Formulation*: Initial location permission check tolerated coarse location and instantiated location devices solely once at `BANALService.onCreate()`.
4. *Preservation of Core Invariants*: JIT permission sheet flow, battery optimization exemption handling, background location cascade, and 100% test pass rate remain strictly preserved.
**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete on Android 12+ granting only "Approximate Location" (`ACCESS_COARSE_LOCATION`),
• *When* viewing `ControlTrackingScreen`,
• *Then* the Start button displays the amber permission warning badge and tapping Start opens the Precise Location rationale sheet.
• *Given* an athlete escalating to "Precise Location" in settings or prompt,
• *When* `onResume()` or `permissionLauncher` runs `checkOrInitializeLocationDevices()`,
• *Then* `hasLocationPermission` evaluates to `true` and `SpeedAndLocationDevice_GPS` is instantiated immediately without app restart.
**Invariants**: JIT permission sheet flow, battery optimization exemption handling, background location cascade, and 100% test pass rate MUST NOT be broken.

### REQ-PRI-005: Proactive Background Energy & Battery Optimization Exemption Governance and Cascaded Rationale Decoupling [Verified]
- **Tests**: `TST-PRI-004`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ControlTrackingScreen.kt`, `ControlTrackingButton.kt`, `PermissionRationaleSheet.kt`, `res/values*/strings.xml`
- **Rationale**: Surfaces OS background battery-restriction risk proactively via a non-blocking banner and decouples battery exemption prompts from background-location denials while adhering strictly to Google Play settings-launch policies (`ATT-2621`).
- **Description**:
  1. *Reactive Exemption Lifecycle State (`REQ-PRI-005.1`)*: `ControlTrackingScreen.kt` SHALL maintain a reactive exemption state reflecting `PowerManager.isIgnoringBatteryOptimizations(context.packageName)` and re-evaluate it on `Lifecycle.Event.ON_RESUME`.
  2. *Proactive Non-Blocking Warning Banner (`REQ-PRI-005.2`)*: When battery optimization is active (`isIgnoringBatteryOptimizations == false`), `ControlTrackingScreen.kt` SHALL render a dismissible `BatteryOptimizationWarningBanner` with localized copy and direct action button.
  3. *Unified Start Button Warning Badge (`REQ-PRI-005.3`)*: `ControlTrackingButton.kt` SHALL display its permission warning badge whenever either Precise Location (`ACCESS_FINE_LOCATION`) or battery optimization exemption is missing (`!hasLocationPermission || !isIgnoringBatteryOptimizations`).
  4. *Decoupled Cascaded Rationale Flow (`REQ-PRI-005.4`)*: Dismissing background location rationale during tracking start SHALL still evaluate missing battery optimization exemption and present `RationaleStep.BATTERY_OPTIMIZATION` when applicable without causing infinite rationale loops.
  5. *Explicit User-Interaction Play Policy Guard (`REQ-PRI-005.5`)*: `launchBatteryOptimizationIntent` SHALL trigger solely upon explicit user button taps and NEVER automatically from `ON_RESUME` or app launch.
  6. *9-Language Localization Parity (`REQ-PRI-005.6`)*: All battery-optimization banner string resources SHALL maintain 100% parity across all 9 supported locales.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-PRI-003` and `REQ-PRI-004`, addressing Pixel 10 human observation (`ATT-2621`).
2. *Historical Origin & Commit Trace*: Follow-up to `ATT-2075` (`b28b74a2`) where background-location denial shadowed battery-optimization checks during tracking start.
3. *Root Reason for Existing Formulation*: Chaining battery optimization exclusively behind background-location grant hid revoked battery exemptions from idle athletes.
4. *Preservation of Core Invariants*: Zero cold-start modal popups, 3-tier fallback intent cascading, precise location gating (`REQ-PRI-004`), and loop prevention remain preserved.
**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete on `ControlTrackingScreen` with battery optimization restricted,
• *When* the screen renders or resumes,
• *Then* `BatteryOptimizationWarningBanner` and the Start button warning badge are visible.
• *Given* an athlete granting battery optimization exemption in Android settings and returning to the app,
• *When* `ON_RESUME` runs,
• *Then* `BatteryOptimizationWarningBanner` and the Start warning badge clear automatically.
**Invariants**: Google Play policy compliance, zero startup popups, infinite loop prevention, and 100% test pass rate MUST NOT be broken.

### REQ-PRI-006: Decoupled Multi-Permission Cascade, Contextual Bluetooth & Notification Gating, Sensor Discovery Permission Handling, and Legacy Code Retirement [Verified]
- **Tests**: `TST-PRI-005`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ControlTrackingScreen.kt`, `ControlTrackingButton.kt`, `DevicesTabbedScreen.kt`, `MainActivityWithNavigation.kt`, `BTSearchForNewDevicesEngine.java`, `strings.xml` (all 9 locales)
- **Rationale**: The system SHALL decouple runtime permission evaluation so that fine location (`ACCESS_FINE_LOCATION`), notification (`POST_NOTIFICATIONS` on API 33+), and Bluetooth connect (`BLUETOOTH_CONNECT` on API 31+) are checked independently via dedicated predicates (`checkHasLocation()`, `checkHasNotification()`, `checkHasBluetoothConnect()`), rather than gating the entire rationale flow strictly on `!checkHasLocation()`, SHALL contextually prompt for missing notification or Bluetooth permissions when location is already granted, SHALL gate sensor search and scanning on Bluetooth permissions just-in-time, SHALL retire dead legacy permission methods from `MainActivityWithNavigation.kt`, and SHALL maintain 100% 9-language localization parity (ATT-3998, refined by ATT-4449, refining `REQ-PRI-003`).
- **Description**:
  1. *Decoupled Permission Check Predicates (`REQ-PRI-006.1`)*: `ControlTrackingScreen.kt` SHALL define granular, decoupled permission check lambdas: `checkHasLocation`, `checkHasNotification` (API 33+), `checkHasBluetoothConnect` (API 31+), and `checkHasBluetoothScan` (API 31+).
  2. *Decoupled Permission Check Predicates (`REQ-PRI-006.2`)*: Missing notifications or Bluetooth permissions SHALL NOT be shadowed or bypassed by location permission being already granted.
  3. *Decoupled Multi-Step Cascade for Workout Start (`REQ-PRI-006.3`)*: When the athlete taps Start (`handleStartClick`), the permission coordinator SHALL evaluate location, notification, and battery steps independently without letting optional permissions block workout launch.
  4. *Decoupled Multi-Step Cascade for Workout Start (`REQ-PRI-006.4`)*: If `!checkHasLocation()`: the system SHALL present `RationaleStep.FOREGROUND` (requesting Location, Notifications on API 33+, and Bluetooth on API 31+).
  5. *Decoupled Multi-Step Cascade for Workout Start (`REQ-PRI-006.5`)*: If `checkHasLocation()` is `true`, the system SHALL evaluate `proceedAfterPermissions()` through the remaining sequential rationale checks.
  6. *Decoupled Multi-Step Cascade for Workout Start (`REQ-PRI-006.6`)*: If `!checkHasNotification()` (Android 13+) and notification permission has not yet been requested or dismissed in the current session, the system SHALL present `RationaleStep.NOTIFICATION` (or request `POST_NOTIFICATIONS`).
  7. *Decoupled Multi-Step Cascade for Workout Start (`REQ-PRI-006.7`)*: If paired Bluetooth sensors are registered (`hasPairedBluetoothSensors == true`) and `!checkHasBluetoothConnect()` (Android 12+), the system SHALL present `RationaleStep.BLUETOOTH` (or request `BLUETOOTH_CONNECT`).
  8. *Decoupled Multi-Step Cascade for Workout Start (`REQ-PRI-006.8`)*: If the athlete declines or dismisses notification or Bluetooth prompts ("Not Now"), the system SHALL gracefully advance to the next step without blocking workout tracking.
  9. *Decoupled Multi-Step Cascade for Workout Start (`REQ-PRI-006.9`)*: If `!checkHasBackgroundLocation()` (Android 11+), the system SHALL present `RationaleStep.BACKGROUND_LOCATION`.
  10. *Decoupled Multi-Step Cascade for Workout Start (`REQ-PRI-006.10`)*: If `!checkIsIgnoringBatteryOptimizations()`, the system SHALL present `RationaleStep.BATTERY_OPTIMIZATION`.
  11. *Decoupled Multi-Step Cascade for Workout Start (`REQ-PRI-006.11`)*: When all required/un-dismissed steps are satisfied, the system SHALL execute `onStart()`.
  12. *Just-in-Time Bluetooth Permissions for Sensor Discovery (`REQ-PRI-006.12`)*: In `ControlTrackingScreen.kt` (`ResearchButton` / `onSearch`), when tapped, the system SHALL check whether required Bluetooth permissions are granted (`BLUETOOTH_SCAN` and `BLUETOOTH_CONNECT` on API 31+, or `ACCESS_FINE_LOCATION` and `BLUETOOTH_ADMIN` on API < 31).
  13. *Just-in-Time Bluetooth Permissions for Sensor Discovery (`REQ-PRI-006.13`)*: If those Bluetooth permissions are missing when sensor search is tapped, `ControlTrackingScreen.kt` SHALL launch the permission request launcher rather than dispatching search blindly.
  14. *Just-in-Time Bluetooth Permissions for Sensor Discovery (`REQ-PRI-006.14`)*: In `DevicesTabbedScreen.kt`: before initiating BLE scanning or pairing scans for `Protocol.BLUETOOTH_LE`, the system SHALL verify Bluetooth scan permission.
  15. *Just-in-Time Bluetooth Permissions for Sensor Discovery (`REQ-PRI-006.15`)*: When Bluetooth scan permissions are missing, sensor discovery SHALL request permission contextually and display `bluetooth_permission_scan_required` with action `grant_permission` on denial rather than running a silent empty scan.
  16. *Just-in-Time Bluetooth Permissions for Sensor Discovery (`REQ-PRI-006.16`)*: In `DevicesTabbedScreen.kt`: screen lifecycle teardown cleanup (`tabViewModel.stopSearching()`, `showProtocolSheet = false`, `selectedPairingProtocol = null`) SHALL be isolated into `DisposableEffect(Unit)`.
  17. *Just-in-Time Bluetooth Permissions for Sensor Discovery (`REQ-PRI-006.17`)*: Reactive search activation upon `hasBluetoothScanPermission` grant SHALL be isolated from screen teardown cleanup, guaranteeing that granting Bluetooth scan permission during BLE pairing never triggers disposal cleanup and preserves `selectedPairingProtocol` so `DeviceTypeSelectionDialog` opens seamlessly (ATT-4449).
  18. *Start Button Warning Badge Synchronization (`REQ-PRI-006.18`)*: The warning indicator on `ControlTrackingButton` SHALL evaluate to `true` whenever: Precise Location is missing (`!hasLocationPermission`), OR battery optimization exemption is missing (`!isIgnoringBatteryOptimizations`), OR paired Bluetooth sensors exist but Bluetooth connect permission is missing (`hasPairedBluetoothSensors && !hasBluetoothPermission`).
  19. *Legacy Permission Dead Code Retirement (`REQ-PRI-006.19`)*: Obsolete methods `getPermissions()`, `getPermissions(popup: Boolean)`, `onRequestPermissionsResult`, and `showBackgroundLocationDialog()` in `MainActivityWithNavigation.kt` SHALL be completely removed.
  20. *Legacy Permission Dead Code Retirement (`REQ-PRI-006.20`)*: `MainActivityStartupPermissionContractTest.kt` SHALL retire the reflection assertion while preserving cold-start freedom and location safety.
  21. *Full 9-Language Localization Parity (`REQ-PRI-006.21`)*: All new string resources (`bluetooth_permission_scan_required`, `grant_permission`, `permission_rationale_notification_subtitle`, `permission_rationale_bluetooth_subtitle`) SHALL be localized with 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and supersedes `REQ-PRI-003` (*Contextual Just-in-Time Permission Flow, Zero-Friction Cold Start, Background Location Escalation, Battery Optimization Exemption & Graceful Settings Return Handling*) and test specification `TST-PRI-002`. Targets `ControlTrackingScreen.kt`, `ControlTrackingButton.kt`, `DevicesTabbedScreen.kt`, `MainActivityWithNavigation.kt`, and `BTSearchForNewDevicesEngine.java`.
2. *Historical Origin & Commit Trace*: Sprint 2026-40.16 under `ATT-2075` (commits `009c8f49`, `4a12158e`, `6b53f065`) replaced eager startup dialogs with contextual just-in-time sheets; refined in Sprint 2026-41.2 under `ATT-2621` (`REQ-PRI-005`); discovered during whole-app architectural code review of `feature/ATT-3921` (`0234bfc0`), filed under `ATT-3998`; refined in Sprint 2026-43.4 under `ATT-4449`.
3. *Root Reason for Existing Formulation*: Zero-friction cold start grouped all permissions into `RationaleStep.FOREGROUND` and gated it exclusively on `!checkHasLocation()`, assuming fresh installs would always lack location. This caused upgraded users with location already granted to never be prompted for `POST_NOTIFICATIONS` (Android 13+) or `BLUETOOTH_CONNECT` (Android 12+), while sensor discovery lacked Compose permission integration and `MainActivityWithNavigation` kept dead legacy methods. In ATT-3998, `tabViewModel.startSearching()` was placed inside `DisposableEffect(hasBluetoothScanPermission)`, which inadvertently disposed and wiped `selectedPairingProtocol = null` when permission changed from false to true during pairing.
4. *Preservation of Core Invariants*: Zero cold-start popups (`REQ-PRI-003`), strict fine location requirement (`REQ-PRI-004`), Android 11+ two-step background location cascade, fail-safe OEM battery optimization handling (`REQ-PRI-005`), Android 8–11 BLE compatibility (`REQ-CON-021`, ATT-3997), sensor search resource cleanup on screen exit, and 100% full test suite pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete on Android 13+ with location already granted but notifications missing,
• *When* tapping Start on `ControlTrackingScreen`,
• *Then* `checkHasNotification() == false` is detected and notification rationale/prompt is presented.
• *Given* an athlete on Android 12+ with location granted and paired BLE sensors but Bluetooth missing,
• *When* tapping Start,
• *Then* `checkHasBluetoothConnect() == false` is detected and Bluetooth rationale/prompt is presented.
• *Given* an athlete dismissing notification or Bluetooth rationale with "Not Now",
• *When* dismissed,
• *Then* the cascade proceeds to background location / battery optimization / tracking start without blocking.
• *Given* an athlete lacking fine location,
• *When* tapping Start,
• *Then* `RationaleStep.FOREGROUND` is presented with the full onboarding permission bundle.
• *Given* `ControlTrackingScreen` with `ResearchButton` on Android 12+ lacking `BLUETOOTH_SCAN`,
• *When* tapping "Suchen",
• *Then* Bluetooth permission launcher is triggered and search broadcast is withheld until granted.
• *Given* `DevicesTabbedScreen` opened on Android 12+ lacking `BLUETOOTH_SCAN`,
• *When* displaying tabs or initiating BLE pairing scan,
• *Then* permission is requested and, if denied, `bluetooth_permission_scan_required` is displayed with `grant_permission` action.
• *Given* `MainActivityWithNavigation`,
• *When* inspected,
• *Then* `getPermissions(popup: Boolean)` and `showBackgroundLocationDialog()` do not exist, and `MainActivityStartupPermissionContractTest` passes cleanly.
• *Given* `DevicesTabbedScreen` open on Android 12+ lacking `BLUETOOTH_SCAN` when selecting Bluetooth via the `+` FAB,
• *When* the athlete grants `BLUETOOTH_SCAN` in the system permission dialog,
• *Then* `hasBluetoothScanPermission` becomes `true`, `selectedPairingProtocol` remains `Protocol.BLUETOOTH_LE`, `DisposableEffect(Unit)` does NOT dispose, and `DeviceTypeSelectionDialog` renders immediately.

**Invariants**: Zero cold-start popups (`REQ-PRI-003`), strict fine location gating (`REQ-PRI-004`), 2-step background location cascade, fail-safe battery intent handling (`REQ-PRI-005`), Android 8–11 BLE compatibility (`REQ-CON-021`), and 100% clean-room test pass rate MUST NOT be broken.

### REQ-PRI-007: Zero-Friction First Launch, Minimal Just-In-Time Start Cascade, Settings On-Demand Permission Wizard, and Post-Workout Deferred Reliability Prompt [Verified]
- **Tests**: `TST-PRI-006`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ATrainingTrackerApp.kt`, `PermissionOnboardingSheet.kt`, `PermissionOnboardingHelpers.kt`, `BackgroundReliabilityPromptCard.kt`, `DeviceLocalPermissionPrefs.kt`, `ControlTrackingScreen.kt`, `ControlTrackingViewModel.kt`, `PermissionRationaleSheet.kt`, `TrackingTabsScreen.kt`, `WorkoutSummariesTabbedScreen.kt`, `AdvancedTuningScreen.kt`, `TuningPreferencesDataStore.kt`, `WorkoutRepository.kt`, `DeviceDataRepository.kt`, `strings.xml`, `strings_permissions.xml` (all 9 locales)
- **Rationale**: The system SHALL provide a zero-popup cold start on clean installs so new athletes can explore the app immediately without an upfront blocking permission wizard, SHALL keep `PermissionOnboardingSheet` reachable on demand in Settings, SHALL streamline tapping *Start* on Workout #1 to request strictly what is needed right now (zero Bluetooth dialog when no BLE sensors are paired and zero Background Location / Battery Optimization System Settings detours blocking Workout #1), SHALL preserve contextual BLE Just-In-Time gating in `DevicesTabbedScreen.kt`, SHALL surface a single non-blocking dismissible screen-off reliability prompt once `finishedWorkoutCount >= 1` when Background Location or Battery Optimization exemption is still missing (walking the athlete step-by-step through in-app per-permission rationale sheets and native OS dialogs rather than blindly jumping to App-Info), and SHALL maintain 100% 9-language localization parity (`ATT-4455`, amended by `ATT-9638`, `ATT-10682`, and `ATT-10636`, refining `REQ-PRI-003`, `REQ-PRI-005`, and `REQ-PRI-006`).
- **Description**:
  1. *Zero-Popup Cold Start & Settings On-Demand Mounting (`REQ-PRI-007.1`)*: `ATrainingTrackerApp.kt` SHALL NOT automatically mount `PermissionOnboardingSheet` on cold launch even when `hasCompletedPermissionOnboardingFlow == false` and runtime permissions are ungranted.
  2. *Zero-Popup Cold Start & Settings On-Demand Mounting (`REQ-PRI-007.2`)*: `AdvancedTuningScreen.kt` SHALL expose a *Permissions & Background Reliability* action card (`settings_permissions_reliability_card`) showing live readiness status via `checkAreAllPermissionsGranted(context)` and `checkHasBackgroundLocationPermission(context)` and mounting `PermissionOnboardingSheet` on demand (zero dead Composable islands per `Rule 81`), alongside `BatteryOptimizationWarningBanner` when battery exemption is missing.
  3. *Zero-Popup Cold Start & Settings On-Demand Mounting (`REQ-PRI-007.3`)*: `PermissionOnboardingSheet.kt` SHALL remain a modular Material 3 `ModalBottomSheet` strictly `< 400` lines preserving all 4 `OnboardingStep` entries (`LOCATION`, `BLUETOOTH`, `NOTIFICATION`, `BATTERY_OPTIMIZATION`) and total abortability (`permission_onboarding_skip_setup`, `permission_onboarding_skip_step`).
  4. *Minimal Just-In-Time Start Cascade (`REQ-PRI-007.4`)*: `resolveNextStartPermissionStep(...)` SHALL evaluate strictly the foreground prerequisites needed to begin recording right now: (a) Precise Location (`RationaleStep.FOREGROUND`, `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`) ONLY when an active smartphone GPS/Fused sensor is paired (`hasActiveLocationSensor == true` via `ControlTrackingViewModel.hasPairedLocationSensors` / `DeviceDataRepository.hasPairedLocationDevices()`) and fine location is missing (`REQ-PRI-004`); (b) Notifications (`RationaleStep.NOTIFICATION`, `POST_NOTIFICATIONS` on Android 13+) requested cleanly when missing and not dismissed (declining is non-blocking); and (c) Bluetooth (`RationaleStep.BLUETOOTH`, `BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN` on Android 12+) ONLY when paired BLE remote sensors exist (`hasPairedBluetoothSensors == true`) and permission is missing (declining is non-blocking, so a clean install with default smartphone GPS + Barometer triggers ZERO Bluetooth dialog on cold start or Start #1).
  5. *Minimal Just-In-Time Start Cascade (`REQ-PRI-007.5`)*: Background Location (`ACCESS_BACKGROUND_LOCATION`) and Battery Optimization (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) SHALL NOT block tapping *Start* or force an Android System Settings detour before Workout #1 begins.
  6. *Minimal Just-In-Time Start Cascade (`REQ-PRI-007.6`)*: `PermissionRationaleSheet.kt` (`RationaleType.FOREGROUND`) SHALL show the Location value card and omit the Bluetooth value card when `showBluetoothRationaleCard == false`.
  7. *Contextual BLE JIT Preservation (`REQ-PRI-007.7`)*: `DevicesTabbedScreen.kt` SHALL keep its contextual Bluetooth Just-In-Time permission request (`checkHasBluetoothScan`, `bluetoothScanLauncher`, `bluetooth_permission_scan_required` banner) and decoupled pairing teardown intact (`REQ-PRI-006.3`).
  8. *Post-Workout Deferred Screen-Off Reliability Prompt & Persistent Dismissal (`REQ-PRI-007.8`)*: `TuningPreferencesDataStore` SHALL retain `KEY_HAS_COMPLETED_PERMISSION_ONBOARDING` (`DEFAULT_HAS_COMPLETED_PERMISSION_ONBOARDING = false`) and define `KEY_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT` (`tuning_has_dismissed_background_reliability_prompt`, `DEFAULT_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT = false`, registered in `ALL_KEYS`) with `hasDismissedBackgroundReliabilityPromptFlow: Flow<Boolean>` and `suspend fun setHasDismissedBackgroundReliabilityPrompt(dismissed: Boolean)`.
  9. *Post-Workout Deferred Screen-Off Reliability Prompt & Persistent Dismissal (`REQ-PRI-007.9`)*: `WorkoutRepository` SHALL expose encapsulated `getFinishedWorkoutCount(): Int` (never exposing `*DatabaseManager` to UI/ViewModels).
  10. *Post-Workout Deferred Screen-Off Reliability Prompt & Persistent Dismissal (`REQ-PRI-007.10`)*: `shouldShowPostWorkoutReliabilityPrompt(...)` SHALL return `true` strictly when: `finishedWorkoutCount >= 1`, `hasDismissedPrompt == false` (collected with `initial = null` per `Rule 82` to eliminate Frame-0 flash), no Jubilee / Sensor Quota / Garage upgrade modal is active (`!isJubileeModalActive && !isQuotaModalActive && !isGarageNudgeActive`), AND `(!hasBackgroundLocation || !isIgnoringBatteryOptimizations)`.
  11. *Post-Workout Deferred Screen-Off Reliability Prompt & Persistent Dismissal (`REQ-PRI-007.11`)*: When eligible, `PostWorkoutReliabilityBannerHost` SHALL render a single calm, non-blocking, dismissible Material 3 `BackgroundReliabilityPromptCard` on Start (`ControlTrackingScreen.kt`) and Aftermath (`WorkoutSummariesTabbedScreen.kt`) inviting the athlete to enable Background Location or Battery Optimization exemption via direct user-initiated system intents (`REQ-PRI-005`), persisting dismissal to `TuningPreferencesDataStore` so it never nags repeatedly.
  12. *100% 9-Language Localization Parity (`REQ-PRI-007.12`)*: All 15 onboarding string keys (`permission_onboarding_*`) plus all 9 new reliability & settings string keys (`settings_permissions_reliability_title`, `settings_permissions_reliability_subtitle_ok`, `settings_permissions_reliability_subtitle_action`, `background_reliability_prompt_title`, `background_reliability_prompt_desc_both`, `background_reliability_prompt_desc_bg_location`, `background_reliability_prompt_desc_battery`, `background_reliability_prompt_action`, `background_reliability_prompt_dismiss_desc`) SHALL exist across all 9 canonical locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with zero inline Unicode emojis (`ATT-5400`) and zero literal `"+ "` prefixes (`Rule 49`).
  13. *Guided Step-by-Step Reliability Rationale Resolution (`REQ-PRI-007.13`, `ATT-10636`)*: When tapping *"Aktivieren"* on `BackgroundReliabilityPromptCard`, `PostWorkoutReliabilityBannerHost` SHALL resolve the next missing permission via `resolveNextReliabilityStep(...)` (`FOREGROUND_LOCATION` -> `BACKGROUND_LOCATION` [API 29+] -> `BATTERY_OPTIMIZATION` [API 23+] -> `NONE`) and present an in-app `PermissionRationaleSheet` explaining that permission before invoking any OS permission dialog — NEVER jumping directly to `ACTION_APPLICATION_DETAILS_SETTINGS`.
  14. *Automatic Background Location Rationale Progression (`REQ-PRI-007.14`, `ATT-10636`)*: Upon Foreground Location grant in `PostWorkoutReliabilityBannerHost` on API 29+, the flow SHALL automatically present the `BACKGROUND_LOCATION` rationale dialog instructing *"Allow all the time"* / *"Immer zulassen"* before invoking `RequestPermission(ACCESS_BACKGROUND_LOCATION)`.
  15. *Automatic Battery Optimization Rationale Progression (`REQ-PRI-007.15`, `ATT-10636`)*: Upon Background Location grant or dismissal (`"Not Now"`) when battery exemption is missing on API 23+, `PostWorkoutReliabilityBannerHost` SHALL automatically present the `BATTERY_OPTIMIZATION` rationale dialog before invoking `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
  16. *Guided Last-Resort Permanently-Denied App-Info Fallback (`REQ-PRI-007.16`, `ATT-10636`)*: When Foreground or Background Location is genuinely permanently denied on the current install (tracked in Auto-Backup-excluded `DeviceLocalPermissionPrefs`), `PostWorkoutReliabilityBannerHost` and `PermissionOnboardingSheet` SHALL stay in-app displaying explicit localized step-by-step App-Info instructions and an explicit *"Open Settings"* CTA instead of silently launching `ACTION_APPLICATION_DETAILS_SETTINGS`.
  17. *Settings `PermissionOnboardingSheet` Deduplication (`REQ-PRI-007.17`, `ATT-10682`, `ATT-10636`)*: `PermissionOnboardingSheet` SHALL render each step's description paragraph exactly once across all 9 locales.
  18. *Settings `PermissionOnboardingSheet` Background Location Guidance (`REQ-PRI-007.18`, `ATT-10636`)*: `PermissionOnboardingSheet` SHALL display explicit *"Allow all the time"* / *"Immer zulassen"* guidance on `OnboardingStep.LOCATION` before requesting `ACCESS_BACKGROUND_LOCATION`.
  19. *9-Language Localization Parity for Reliability Rationale & Settings Instructions (`REQ-PRI-007.19`, `ATT-10636`)*: All new reliability rationale and App-Info instruction string resources SHALL maintain 100% translation parity across all 9 canonical locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) with zero inline emojis (`ATT-5400`).
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-PRI-007` (*Zero-Friction First Launch, Minimal Just-In-Time Start Cascade, Settings On-Demand Permission Wizard, and Post-Workout Deferred Reliability Prompt*) and refines `REQ-PRI-003`, `REQ-PRI-005`, and `REQ-PRI-006`. Targets `ATrainingTrackerApp.kt`, `PermissionOnboardingSheet.kt`, `BackgroundReliabilityPromptCard.kt`, `DeviceLocalPermissionPrefs.kt`, `ControlTrackingScreen.kt`, `ControlTrackingViewModel.kt`, `PermissionRationaleSheet.kt`, `TrackingTabsScreen.kt`, `WorkoutSummariesTabbedScreen.kt`, `AdvancedTuningScreen.kt`, `TuningPreferencesDataStore.kt`, `WorkoutRepository.kt`, and `DeviceDataRepository.kt`.
2. *Historical Origin & Commit Trace*: `ATT-2075` (Sprint 2026-40.16) retired eager cold-start dialogs in favor of pure JIT; `ATT-2621` (`REQ-PRI-005`) added proactive battery optimization warnings; `ATT-3998`/`ATT-4449` (`REQ-PRI-006`) decoupled Location, Notification, and Bluetooth checks; `ATT-4455`/`ATT-9638` (`REQ-PRI-007`) introduced `PermissionOnboardingSheet` and `BackgroundReliabilityPromptCard`; `ATT-10682` deduplicated `PermissionOnboardingSheet` body copy; `ATT-10635` (`REQ-STB-055`) excluded `DeviceLocalPermissionPrefs` from Auto Backup and guarded `LauncherIconManager`; `ATT-10636` replaces direct/silent OS and App-Info jumps with a guided per-permission rationale dialog flow.
3. *Root Reason for Existing Formulation*: `ATT-9638` and `ATT-10635` wired `PostWorkoutReliabilityBannerHost` to invoke OS permission launchers or `openAppPermissionSettings` directly on tap/denial without per-permission rationale explanations, *"Allow all the time"* guidance, or Battery Optimization step progression, leaving reinstalled beta athletes lost on Android's generic App-Info screen.
4. *Preservation of Core Invariants*: Zero cold-start popups (`REQ-PRI-003`); strict fine location enforcement & dynamic `checkOrInitializeLocationDevices()` (`REQ-PRI-004`); Google Play user-initiated 3-tier fail-safe `launchBatteryOptimizationIntent` (`REQ-PRI-005`); contextual BLE JIT scanning/pairing in `DevicesTabbedScreen.kt` (`REQ-PRI-006.3`); Auto-Backup exclusion of `DeviceLocalPermissionPrefs` & `LauncherIconManager.notifyExternalNavigationLaunched()` (`REQ-STB-055`); `PermissionOnboardingSheet.kt` `< 400` lines and 4 `OnboardingStep` entries with live Settings caller (`Rule 81`); `TuningSection` (12 entries) and `AppNavigationDrawer` item structure preserved; 9-locale translation parity.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a clean install with zero granted runtime permissions,
• *When* the athlete launches the app,
• *Then* the main app UI renders immediately with zero permission dialogs, bottom sheets, or Day-0 battery warning banners blocking exploration.
• *Given* a clean install with default paired sensors (Smartphone GPS + Barometer, zero BLE sensors),
• *When* the athlete taps *Start* for the first time,
• *Then* only Location (and Notification on Android 13+, non-blocking if declined) is requested; neither Bluetooth nor Background Location / Battery Optimization System Settings interrupts starting Workout #1.
• *Given* Bluetooth permission has not yet been granted on Android 12+,
• *When* the athlete opens BLE sensor scanning in `DevicesTabbedScreen`,
• *Then* the contextual Bluetooth rationale and permission request are triggered cleanly right at scan time.
• *Given* an athlete has completed their first workout (`finishedWorkoutCount >= 1`) and still lacks Background Location or Battery Optimization exemption,
• *When* returning to the Aftermath or Start screen with no Jubilee, Sensor Quota, or Garage modal active,
• *Then* a single non-blocking, dismissible `BackgroundReliabilityPromptCard` offers to enable background reliability, and dismissing it persists `KEY_HAS_DISMISSED_BACKGROUND_RELIABILITY_PROMPT = true` to prevent repeat nagging.
• *Given* an athlete opens *Advanced Settings* (`AdvancedTuningScreen`),
• *When* tapping the *Permissions & Background Reliability* card,
• *Then* `PermissionOnboardingSheet` opens on demand to review and configure all 4 permission steps.
• *Given* all 24 onboarding and background reliability string keys,
• *When* verified by `PermissionOnboardingLocalizationTest` and `TranslationParityTest`,
• *Then* all 9 locales pass with 100% translation parity and matching format specifiers.
• *Given* a restored/reinstalled app (`finishedWorkoutCount >= 1`, `!hasFineLocation`, `!hasBgLocation`, `!isBatteryExempt`),
• *When* tapping *"Aktivieren"* on `BackgroundReliabilityPromptCard`,
• *Then* the app opens the in-app Foreground Location `PermissionRationaleSheet` (never App-Info), launches native runtime location permission on Continue, advances to Background Location rationale (*"Allow all the time"* / *"Immer zulassen"*) after Fine grant, advances to Battery Optimization rationale after Background Location grant or skip, and on genuine permanent denial shows localized step-by-step App-Info instructions with an explicit *"Open Settings"* CTA.

**Invariants**: Zero cold-start popups (`REQ-PRI-003`), strict fine location gating (`REQ-PRI-004`), fail-safe user-initiated battery intent handling (`REQ-PRI-005`), contextual BLE JIT (`REQ-PRI-006.3`), zero dead Composable islands (`Rule 81`), `PermissionOnboardingSheet.kt` `< 400` lines, 9-locale parity, and 100% unit/UI test pass rate.

### REQ-PRI-008: V5.0.0 Privacy Policy Disclosures & 9-Locale Master URL Unification [Verified]
- **Tests**: `TST-PRI-007`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Review
- **Implementation**: `privacy.md`, `res/values*/strings.xml`
- **Rationale**: Google Play Console requires complete, truthful Health Apps, User Data retention/deletion, and Data Safety disclosures on the public Privacy Policy URL linked from the app across all supported locales (`ATT-10167`, `ATT-10813`, `ATT-10860`).
- **Description**:
  1. *V5.0.0 Privacy Policy Completeness (`REQ-PRI-008.1`)*: `privacy.md` SHALL disclose all 15 declared Android Health Connect permissions (`12 WRITE_*`: `WRITE_EXERCISE`, `WRITE_EXERCISE_ROUTE`, `WRITE_HEART_RATE`, `WRITE_POWER`, `WRITE_SPEED`, `WRITE_DISTANCE`, `WRITE_ELEVATION_GAINED`, `WRITE_TOTAL_CALORIES_BURNED`, `WRITE_STEPS`, `WRITE_HEART_RATE_VARIABILITY`, `WRITE_RESTING_HEART_RATE`, `WRITE_SLEEP`; `3 READ_*`: `READ_HEART_RATE_VARIABILITY`, `READ_RESTING_HEART_RATE`, `READ_SLEEP`) with explicit write (optional workout/route and Morning Check export) vs. read (optional local-only recovery/readiness import) purpose mapping and local-only storage guarantees.
  2. *V5.0.0 Privacy Policy Completeness (`REQ-PRI-008.2`)*: `privacy.md` SHALL include Google's mandatory affirmative Limited Use statement verbatim: *"The use of information received from Health Connect will adhere to the Health Connect Permissions policy, including the Limited Use requirements."*.
  3. *V5.0.0 Privacy Policy Completeness (`REQ-PRI-008.3`)*: `privacy.md` SHALL reflect optional Google Play Billing Supporter tiers/subscriptions (replacing sole *"at no cost"* wording) and accurately disclose all code-grounded V5.0.0 integrations: Strava, Dropbox, Google Drive (`https://www.googleapis.com/auth/drive.file`), Google Play Services (Maps/Location/Auth/In-App Review), standalone Firebase Crashlytics (explicitly zero `firebase-analytics`, Advertising ID `AD_ID`, or AdServices tracking), Open-Meteo & AWS Terrain Tiles (`skadi`) DEM elevation requests, Mapsforge/Freizeitkarte offline vector map downloads, and local zero-permission System Photo Picker workout photos.
  4. *9-Locale `url_privacy` Master Unification (`REQ-PRI-008.4`)*: `url_privacy` across default `values/strings.xml` and all 8 translated `values-{de,es,fr,it,ja,nl,pl,pt}/strings.xml` files SHALL resolve identically to `https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md` with zero residual `blob/develop/privacy.md` references.
  5. *Data Retention & Deletion Process Disclosure (`REQ-PRI-008.5`, `ATT-10813`)*: `privacy.md` SHALL include an explicit **Data Retention and Deletion** section explaining local-first retention and user-controlled deletion (in-app deletion, Android Clear storage, uninstall, exported files), Health Connect permission revocation/record deletion, third-party integration disconnection/deletion (Strava, Dropbox, Google Drive), automatic retention & non-attributability of anonymized standalone Firebase Crashlytics logs (explicitly stating no manual user-specific deletion process applies), Google Play Billing record management, and **How to Submit a Data Deletion Request** via `rainer.blind@gmail.com` (with explicit confirmation that no developer-operated user accounts or workout servers exist, and a 30-day processing SLA for correspondence/assistance requests).
**Acceptance Criteria (Given-When-Then)**:
• *Given* `privacy.md` in the repository root,
• *When* audited against `AndroidManifest.xml`, `app/build.gradle`, and Google Play Health Connect & User Data policy requirements,
• *Then* all 15 Health Connect permissions, the verbatim Limited Use statement, Google Play Billing Supporter tiers, all optional V5.0.0 cloud/map/elevation/photo/crash integrations, and the Data Retention & Deletion / Data Deletion Request process are truthfully disclosed.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-PRI-008.1` targeting `privacy.md` (`ATT-10860`).
2. *Historical Origin & Commit Trace*: Introduced in `ATT-10167` (`7611fc60`), extended in `ATT-10813` (`privacy.md` retention/deletion).
3. *Root Reason for Existing Formulation*: Previously declared 12 Health Connect permissions (`9 WRITE_*` + `3 READ_*`) because Morning Check HRV, resting HR, and sleep were read-only.
4. *Preservation of Core Invariants*: Verbatim Limited Use statement, 9-locale `url_privacy` master URL, Play Billing/service disclosures, and Data Retention & Deletion sections remain 100% intact.
• *Given* all 9 `values*/strings.xml` files,
• *When* validated by XML DOM unit tests,
• *Then* all 9 locales define `url_privacy` as `https://github.com/rainerblind/aTrainingTracker/blob/master/privacy.md` with zero `blob/develop/privacy.md` references.

**Invariants**: Every disclosure in `privacy.md` MUST remain 100% code-grounded against `app/src/main/` and `app/build.gradle`; zero behavioral/marketing analytics or AdServices tracking claims may contradict the merged manifest.

### REQ-LOC-001: Global Translation Parity, Resource Hierarchy Alignment, and Formatter Safety [Verified]
- **Tests**: `TST-STR-018`, `TST-STR-019`, `TST-UI-385`, `TST-UI-394`, `TST-UI-395`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `values*/strings.xml`, `values*/strings_devices.xml`, `values*/strings_filters.xml`, `values*/arrays.xml`
- **Rationale**: The system SHALL enforce 100% translation coverage, consistent resource file distribution, array length equality, and strict format specifier parity across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
- **Description**:
  1. *Format Specifier Parity & Safety (`REQ-LOC-001.1`)*: All localized format strings SHALL strictly conform to `REQ-UI-122` positional placeholder syntax (`%1$s`).
  2. *Format Specifier Parity & Safety (`REQ-LOC-001.2`)*: Translated format strings SHALL contain the identical count, types, and indices of format specifiers as the default English resources, preventing parameter drops or `UnknownFormatConversionException` crashes.
  3. *Resource Hierarchy Alignment (`REQ-LOC-001.3`)*: Misplaced string resources SHALL be normalized across locales.
  4. *Resource Hierarchy Alignment (`REQ-LOC-001.4`)*: `filter_max` SHALL reside exclusively in `strings_filters.xml` across all 9 locales.
  5. *Resource Hierarchy Alignment (`REQ-LOC-001.5`)*: `devices_sensors_title` SHALL reside in `strings_devices.xml` across all locales.
  6. *String-Array Parity & Non-Translatable Safety (`REQ-LOC-001.6`)*: All localized string arrays SHALL maintain exact item count parity with default `values/arrays.xml`.
  7. *String-Array Parity & Non-Translatable Safety (`REQ-LOC-001.7`)*: Technical value arrays (such as `backup_interval_values`) SHALL be declared with `translatable="false"`.
  8. *String-Array Parity & Non-Translatable Safety (`REQ-LOC-001.8`)*: Obsolete malformed tags SHALL be removed.
**Acceptance Criteria**:
• *Given* any supported locale,
• *When* the user interacts with routes, clusters, export notifications, filters, or sensors,
• *Then* all strings SHALL format safely without runtime crashes or missing parameters.
• *Given* automated translation parity tests,
• *When* executed,
• *Then* 100% of translatable string keys, format specifiers, and array lengths SHALL pass verification.
**Invariants**: No string keys or existing translations SHALL be lost; Android resource resolution fallbacks MUST remain intact.

### REQ-LOC-002: Locale Hygiene, Translation Completeness, and ExtraTranslation De-duplication [Verified]
- **Tests**: `TST-STR-019`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `res/values-*/strings.xml`, `res/values-{de,pl}/arrays.xml`, `TranslationParityTest.kt`
- **Rationale**: The system SHALL eliminate raw untranslated English strings across all non-default locales, purge redundant declarations of non-translatable keys from all 8 locale `strings.xml` variants to eliminate Android `ExtraTranslation` lint warnings while preserving default resource fallbacks, purge redundant string arrays referencing `@string` tokens from locale `arrays.xml` files, and enforce these hygiene standards via automated unit test guards in `TranslationParityTest.kt` (ATT-4029, Parent Epic ATT-355, status: Verified, extending `REQ-LOC-001`).
- **Description**:
  1. *Translation Completeness (`REQ-LOC-002.1`)*: English string literals remaining in non-English locales SHALL be translated into their respective native languages: `values-de/strings.xml` (`pebble_build_in`, `tss`, `pedal_power_balance`), `values-nl/strings.xml` (`zone_2_label`, `zone_3_label`, `zone_5_label`), `values-pl/strings.xml` (`exporting_to_file*` 4 keys), and `values-{es,fr,it,ja,nl,pl,pt}/strings.xml` (`backup_restore`).
  2. *ExtraTranslation De-duplication (`REQ-LOC-002.2`)*: The 7 keys marked `translatable="false"` in default `values/strings.xml` (`ant_service_network_key`, `ant_service_samico_key`, `ant_service_user_key`, `intensity_factor_short`, `normalized_power_short`, `tss_short`, `work_kj_short`) SHALL be removed from all 8 localized `values-*/strings.xml` files, allowing Android runtime resource fallback to provide canonical values without triggering `ExtraTranslation` lint warnings.
  3. *Redundant String-Array Excision (`REQ-LOC-002.3`)*: Verbatim duplicate `string-array` elements in `values-de/arrays.xml` (8 arrays) and `values-pl/arrays.xml` (5 arrays) that merely reference `@string/...` identifiers SHALL be removed, relying on base `values/arrays.xml` for structural array resolution and localized string replacement.
  4. *Automated Governance Guard (`REQ-LOC-002.4`)*: `TranslationParityTest.kt` SHALL include an automated test (`testNoExtraTranslationsInLocales`) asserting that no string key marked `translatable="false"` in base `values/strings.xml` is redeclared in any localized `values-<locale>/strings.xml` file.
  5. *Preservation of System Invariants (`REQ-LOC-002.5`)*: The system SHALL maintain 100% translation parity across all 9 locales under `TranslationParityTest`, preserve fallback resolution for non-translatable strings, and avoid regressions in UI text rendering or unit tests.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-LOC-002` under Epic `ATT-355` (*Good and consistent UI*), extending `REQ-LOC-001` (*Global Translation Parity*). Targets `res/values-*/strings.xml`, `res/values-{de,pl}/arrays.xml`, and `TranslationParityTest.kt`.
2. *Historical Origin & Commit Trace*: Whole-app code review (`feature/ATT-3921` @ `0234bfc0`, Oct 2026). `ant_service_*` keys originated from commit `5a8d102e` ANT+ radio refactor; arrays were duplicated during legacy Eclipse-to-Gradle migration.
3. *Root Reason for Existing Formulation*: Keys and arrays were duplicated across locale folders to silence missing-resource build warnings before automated parity gating (`TranslationParityTest`) was introduced.
4. *Preservation of Core Invariants*: Android resource fallback ensures 100% availability of non-translatable strings at runtime. Zero translatable keys are removed. 100% translation parity is preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete using German, Dutch, Polish, Spanish, French, Italian, Japanese, or Portuguese locale,
• *When* viewing pebble watchapp settings, zone labels, export notifications, or backup & restore headers,
• *Then* all strings appear in the selected native language without untranslated English text.
• *Given* all 8 localized `values-*/strings.xml` files,
• *When* inspected for `translatable="false"` keys defined in base `values/strings.xml`,
• *Then* zero redundant copies are declared, eliminating `ExtraTranslation` lint warnings.
• *Given* `values-de/arrays.xml` and `values-pl/arrays.xml`,
• *When* inspected,
• *Then* redundant string-arrays referencing `@string/...` are excised, resolving cleanly from base.
• *Given* `TranslationParityTest`,
• *When* `testNoExtraTranslationsInLocales` and string parity tests execute,
• *Then* all tests pass with 100% success.

**Invariants**: 100% translation parity, Android resource fallback integrity, 100% clean-room test pass rate.

### REQ-LOC-003: Android 13+ Per-App Language Configuration (`android:localeConfig`) & Settings Entry (`ATT-9737`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-LOC-003`
- **System Requirement(s)**: `Derived (SW-only)` — Android manifest per-app language metadata and Settings UI entry extending `REQ-LOC-001` and `REQ-LOC-002` without hardware, HAL, SQLite schema, or cloud API changes.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `app/src/main/res/xml/locales_config.xml`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/values*/strings.xml`, `AppLanguageSettingsHelper.kt`, `AdvancedTuningScreen.kt`
- **Rationale**: Supporting Android 13+ (API 33+) per-app language selection allows athletes to run `aTrainingTracker` in any of its 9 supported languages independently of the device system language, without pulling unintended transitive library locales via AGP auto-generation.
- **Description**:
  1. *Explicit 9-Locale Configuration & Manifest Registration (`REQ-LOC-003.1`)*: `app/src/main/res/xml/locales_config.xml` SHALL declare strictly the 9 supported locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) inside `<locale-config xmlns:android="http://schemas.android.com/apk/res/android">`.
  2. *Explicit 9-Locale Configuration & Manifest Registration (`REQ-LOC-003.2`)*: `app/src/main/AndroidManifest.xml` SHALL declare `android:localeConfig="@xml/locales_config"` on `<application>` without enabling AGP `generateLocaleConfig = true` (preserving safe no-op behavior on API `< 33` and `ManifestAndBuildConfigContractTest`).
  3. *API 33+ Gated In-App "App Language" Settings Card (`REQ-LOC-003.3`)*: `AdvancedTuningScreen.kt` SHALL render a `"settings_app_language_card"` row matching `settings_permissions_reliability_card` (`docs/design_guidelines.md`) strictly when `isAppLanguageSettingsSupported(sdkInt)` (`sdkInt >= Build.VERSION_CODES.TIRAMISU`), launching `Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))` guarded against `ActivityNotFoundException` / `SecurityException` with a localized fallback `Toast` (`settings_app_language_unavailable`), with 9/9 `strings.xml` parity and clean German/Polish layout.
  4. *Automated Parity & Notification/Tab Hygiene Audit (`REQ-LOC-003.4`)*: `TranslationParityTest.kt` SHALL enforce 100% set equality between `res/xml/locales_config.xml`, `res/values*` locale directories (`en` + 8 `values-*`), and `AndroidManifest.xml`'s `android:localeConfig="@xml/locales_config"`, alongside behavioral Compose/Intent tests (`AppLanguageSettingsContractTest.kt`) and `TrackingTabLocaleSwitchRobolectricTest` (noting `TrainingTracker` notification title is `translatable="false"` and `TrainingApplication.notifyTrackingStateChanged()` already refreshes summary/actions via `getString()`).
- **Localization Parity**: `9/9` locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) in `strings.xml`
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Extends `REQ-LOC-001` (`ATT-4026`), `REQ-LOC-002` (`ATT-4029`), and `REQ-TRK-097` (`TrackingTabLocaleSwitchRobolectricTest`) across `locales_config.xml`, `AndroidManifest.xml`, `values*/strings.xml`, `AppLanguageSettingsHelper.kt`, `AdvancedTuningScreen.kt`, and `TranslationParityTest.kt`.
  2. *Historical Origin & Commit Trace*: `REQ-LOC-001`/`REQ-LOC-002` established 9-locale parity; `ATT-8145` (`REQ-TRK-097`) added dynamic tracking tab re-localization.
  3. *Root Reason for Existing Formulation*: Prior to API 33 `android:localeConfig`, the app followed only the system locale and exposed no per-app language selector.
  4. *Preservation of Core Invariants*: Zero third-party library locales leaked into Android App Languages picker; safe no-op on API 26–32; `ManifestAndBuildConfigContractTest`, `TrackingTabLocaleSwitchRobolectricTest`, and 9/9 `strings.xml` parity preserved.
**Acceptance Criteria (Given-When-Then)**:
• *Given* an Android 13+ (API 33+) device with `aTrainingTracker` installed, *When* inspecting Android's *App Languages* settings or tapping *"App Language"* in `AdvancedTuningScreen`, *Then* `Settings.ACTION_APP_LOCALE_SETTINGS` opens showing strictly the 9 supported locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`), and switching to German updates UI strings cleanly with zero crashes.
• *Given* an API `< 33` runtime (`sdkInt < 33`) or a device lacking `ACTION_APP_LOCALE_SETTINGS`, *When* rendering `AdvancedTuningScreen` or invoking `launchAppLanguageSettings()`, *Then* the card is hidden for `< 33` and missing-activity targets show a localized `Toast` without crashing.
• *Given* `TranslationParityTest` and `ManifestAndBuildConfigContractTest`, *When* executed, *Then* `locales_config.xml`, `AndroidManifest.xml`, and `res/values*` locale directories satisfy 100% parity.

**Invariants**: Strictly 9 locales in `res/xml/locales_config.xml`; AGP `generateLocaleConfig` disabled; safe API `< 33` & `ActivityNotFoundException` handling; 9/9 `strings.xml` parity.

### REQ-LOC-004: Static Chip-Row Wrapping Audit & Multi-Locale Compact-Width Overflow Guard (`ATT-9742`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-LOC-004`
- **System Requirement(s)**: `Derived (SW-only)` — static Compose layout contract guard, UI wrapping hygiene, and Robolectric multi-locale overflow verification extending `REQ-LOC-001`, `REQ-LOC-002`, and `REQ-PRO-049.2` without hardware, HAL, SQLite schema, or cloud API changes.
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit, Inspection
- **Implementation**: `docs/design_guidelines.md`, `EditRouteScreen.kt`, `SportingJourneyComponents.kt`, `EditSensorFieldDialog.kt`, `SensorGridScreen.kt`, `WorkoutClusterTrendChartCard.kt`, `ChipRowWrappingAuditContractTest.kt`, `SourceTextReadingAuditContractTest.kt`, `StressLocaleComposeTestHelper.kt`
- **Rationale**: XML translation parity tests (`REQ-LOC-001`, `REQ-LOC-002`) do not detect non-wrapping `Row` containers or mid-word chip/button/tab wrapping (e.g., German `"Ruheta / g"` in `ATT-9741`) at compact phone widths (`360.dp`) and `1.3x` font scaling.
- **Description**:
  1. *Design Guideline & Static Chip-Row Wrapping Audit (`REQ-LOC-004.1`)*: `docs/design_guidelines.md` (`v1.0.3`, §5.13) SHALL mandate `FlowRow` (or horizontally scrollable `LazyRow` / horizontally scrollable `Row`) with `maxLines = 1, softWrap = false` for multi-chip groups (`FilterChip`/`AssistChip`/`InputChip`).
  2. *Design Guideline & Static Chip-Row Wrapping Audit (`REQ-LOC-004.2`)*: All `app/src/main/` Compose screens (`EditRouteScreen.kt`, `SportingJourneyComponents.kt`, `EditSensorFieldDialog.kt`, `SensorGridScreen.kt`, `WorkoutClusterTrendChartCard.kt`) SHALL comply (`MorningHrvCheckScreen.kt` untouched), enforced by `ChipRowWrappingAuditContractTest` (registered in `SourceTextReadingAuditContractTest.LEGITIMATE_GOVERNANCE_GUARDS`) with deterministic negative self-tests.
  3. *Reusable Robolectric Multi-Locale & Font-Scale Overflow Helper (`REQ-LOC-004.3`)*: `StressLocaleComposeTestHelper.runAcrossStressLocales` SHALL render Compose UIs at `360.dp` width and `fontScale = 1.3f` across `de`, `pl`, `es`, and `fr`, asserting single-line zero-overflow rendering (`GetTextLayoutResult` `lineCount == 1`, zero `didOverflowWidth`/`didOverflowHeight`, zero `isLineEllipsized`, full visible characters, and container bounds containment) on chips, segmented buttons, and tabs, verified across `StressLocaleComposeTestHelperTest` (including a negative fixed-`Row` 4-chip test), `OfflineMapLayerSwitcherUiTest`, `TrackingTabLocaleSwitchRobolectricTest`, and `MorningHrvCheckScreenTest`.
- **Localization Parity**: `N/A - 0 string changes` (verifies rendering across `de`, `pl`, `es`, `fr` without modifying `values*/strings*.xml`)
- **Requirement Archaeology & Chesterton's Fence Audit**: 1. *Original Requirement ID & Target*: Net-new `REQ-LOC-004` extending `REQ-LOC-001`, `REQ-LOC-002`, and `REQ-PRO-049.2`.
  2. *Historical Origin & Commit Trace*: `ATT-4372` (`Design Guidelines §5.13`), `ATT-9741` (`MorningHrvCheckScreen` `FlowRow` fix), and `ATT-6731` (`SourceTextReadingAuditContractTest`).
  3. *Root Reason for Existing Formulation*: Existing localization tests validated XML keys/specifiers only, missing layout-level overflow under verbose locales (`de`, `pl`, `es`, `fr`).
  4. *Preservation of Core Invariants*: `SourceTextReadingAuditContractTest` `<= 22` guard ceiling preserved; `MorningHrvCheckScreen.kt` untouched; `0` `strings*.xml` edits.
**Acceptance Criteria (Given-When-Then)**:
• *Given* `app/src/main/` Compose sources or a synthetic fixed `Row` containing 4 localized `FilterChip`s, *When* `ChipRowWrappingAuditContractTest` runs, *Then* production sources report 0 violations and the synthetic fixed `Row` fails deterministically.
• *Given* a fixed `Row` containing 4 localized `FilterChip`s (`Krank`, `Alkohol`, `Reise`, `Ruhetag`) vs. compliant `FlowRow`/segmented/tab components, *When* `StressLocaleComposeTestHelper.runAcrossStressLocales` executes at `360.dp` and `fontScale = 1.3f` (`de`, `pl`, `es`, `fr`), *Then* the fixed `Row` fails deterministically while `OfflineMapLayerSwitcherUiTest`, `TrackingTabLocaleSwitchRobolectricTest`, and `MorningHrvCheckScreenTest` pass with zero overflow.

**Invariants**: `SourceTextReadingAuditContractTest` `<= 22` ceiling; `MorningHrvCheckScreen.kt` untouched; `0` `strings*.xml` edits; zero test regressions.

### REQ-SET-100: Android Health Connect Client Integration, SDK Status, Permissions & Rationale Sheet [Verified]
- **Tests**: `TST-SET-100`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `HealthConnectManager.kt`, `HealthConnectSettingsDialog.kt`, `HealthConnectRationaleSheet.kt`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `AndroidManifest.xml`, `app/build.gradle`, `res/values*/strings_health_connect.xml`
- **Rationale**: To enable interoperability with external health platforms following Google Fit deprecation and satisfy Android Health Connect / Google Play health-app compliance, the system SHALL integrate Android Health Connect (`androidx.health.connect:connect-client:1.1.0`) as a first-class health data provider with transparent in-app rationale handling (`ATT-3052`, `ATT-6711`, `ATT-10167`, `ATT-10324`, `ATT-10860`).
- **Description**:
  1. *SDK Status Lifecycle (`REQ-SET-100.1`)*: The system SHALL query `HealthConnectClient.getSdkStatus(context)` before initiating any Health Connect operations.
  2. *SDK Status Lifecycle (`REQ-SET-100.2`)*: If `SDK_AVAILABLE`, Health Connect functionality SHALL be fully active.
  3. *SDK Status Lifecycle (`REQ-SET-100.3`)*: If `SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED`, the system SHALL prompt the user to update the Health Connect provider via Play Store intent.
  4. *SDK Status Lifecycle (`REQ-SET-100.4`)*: If `SDK_UNAVAILABLE`, Health Connect UI options SHALL indicate unavailability cleanly without crashes.
  5. *Runtime Health Permissions, Non-Overlapping Manifest Aliases & In-App Rationale Sheet (`REQ-SET-100.5`)*: The system SHALL declare all 15 Health Connect permissions in `AndroidManifest.xml` (`12 WRITE_*`: `WRITE_EXERCISE`, `WRITE_EXERCISE_ROUTE`, `WRITE_HEART_RATE`, `WRITE_POWER`, `WRITE_SPEED`, `WRITE_DISTANCE`, `WRITE_ELEVATION_GAINED`, `WRITE_TOTAL_CALORIES_BURNED`, `WRITE_STEPS`, `WRITE_HEART_RATE_VARIABILITY`, `WRITE_RESTING_HEART_RATE`, `WRITE_SLEEP`; `3 READ_*`: `READ_HEART_RATE_VARIABILITY`, `READ_RESTING_HEART_RATE`, `READ_SLEEP`) matching `HealthConnectManager.REQUIRED_PERMISSIONS`, `MORNING_CHECK_WRITE_PERMISSIONS`, `HRV_READ_PERMISSIONS`, and `SLEEP_READ_PERMISSIONS`.
  6. *Runtime Health Permissions, Non-Overlapping Manifest Aliases & In-App Rationale Sheet (`REQ-SET-100.6`)*: The system SHALL retain clean non-overlapping `<activity-alias>` entries targeting `MainActivityWithNavigation`: `.trainingtracker.HealthConnectRationaleActivity` strictly for `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` (Android 13 and lower, without `START_VIEW_PERMISSION_USAGE`) and `ViewPermissionUsageActivity` strictly for `android.intent.action.VIEW_PERMISSION_USAGE` with category `android.intent.category.HEALTH_PERMISSIONS` protected by `android.permission.START_VIEW_PERMISSION_USAGE` (Android 14+).
  7. *Runtime Health Permissions, Non-Overlapping Manifest Aliases & In-App Rationale Sheet (`REQ-SET-100.7`)*: `MainActivityWithNavigation` SHALL handle both `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` and `android.intent.action.VIEW_PERMISSION_USAGE` (strictly requiring category `android.intent.category.HEALTH_PERMISSIONS`) on cold launch (`onCreate` when `savedInstanceState == null`) and warm `singleTask` launch (`onNewIntent`), preserve sheet visibility across configuration changes (`savedInstanceState`), and consume the handled rationale action so dismissal never re-triggers it.
  8. *Runtime Health Permissions, Non-Overlapping Manifest Aliases & In-App Rationale Sheet (`REQ-SET-100.8`)*: `ATrainingTrackerApp` SHALL mount `HealthConnectRationaleSheet` as a non-unmounting Material 3 `AppModalBottomSheet` overlay (`navigationBarsPadding()`, `Rule 47` retention, `Rule 73` stacked full-width `Open Privacy Policy` primary CTA + full-width `Close` dismiss button, 9-language localization in `values*/strings_health_connect.xml`, `0` inline emojis) summarizing Health Connect write/read purposes, confirming local-first privacy & Limited Use compliance, and safely launching `url_privacy` (`ACTION_VIEW` guarded by `runCatching`).
  9. *Runtime Health Permissions, Non-Overlapping Manifest Aliases & In-App Rationale Sheet (`REQ-SET-100.9`)*: `HealthConnectSettingsDialog` SHALL expose a direct in-app Material 3 full-width `OutlinedButton` trigger (`Icons.Default.Shield`, `health_connect_privacy_info_cta` localized across all 9 locales with `0` inline emojis, `>= 48.dp` height, single-line non-wrapping at `360.dp` / `1.3x` font scale, visible in both Health Connect available and unavailable states) wired via required `onShowRationale: () -> Unit` in `ATrainingTrackerApp` (`activity.showHealthConnectRationaleSheet = true`) so athletes can open `HealthConnectRationaleSheet` directly from `Navigation Drawer -> Synchronisation -> Health Connect` without unmounting the host screen or discarding unsaved toggle state, returning cleanly to `HealthConnectSettingsDialog` upon dismissing `HealthConnectRationaleSheet` (`ATT-10324`).
  10. *Runtime Health Permissions, Non-Overlapping Manifest Aliases & In-App Rationale Sheet (`REQ-SET-100.10`)*: The system SHALL check and request required permissions using `PermissionController.createRequestPermissionResultContract()` before performing workout sync or HRV/sleep import operations.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-100` (`REQ-SET-100.5`), targeting `AndroidManifest.xml`, `HealthConnectManager.kt`, `HealthConnectSettingsDialog.kt`, and `values*/strings_health_connect.xml` (`ATT-10860`).
2. *Historical Origin & Commit Trace*: Introduced in `ATT-3052` (`8a09a58f`), hardened in `ATT-6711` (`8abca7ef`), refined for Play Health Connect compliance in `ATT-10167` (`7611fc60`), extended with an in-app settings trigger in `ATT-10324`, extended with Morning Check write permissions in `ATT-10860`.
3. *Root Reason for Existing Formulation*: `ATT-10167` locked the manifest contract at 12 permissions (`9 WRITE_*` + `3 READ_*`) so Play Health Connect declarations stayed 1:1 with declared capabilities before Morning Check export existed.
4. *Preservation of Core Invariants*: All 9 workout write permissions, 3 recovery read permissions, 8 `<activity-alias>` manifest count, cold/warm OS rationale intent handling, `savedInstanceState` restoration, `Rule 47` host retention, and zero-popup cold start (`REQ-PRI-007`) remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an Android device with Health Connect installed and supported,
• *When* the user accesses Health Connect settings,
• *Then* `getSdkStatus()` returns `SDK_AVAILABLE` and permission requests are presented via standard Health Connect contracts.
• *Given* the user opens `Navigation Drawer -> Synchronisation -> Health Connect` (`HealthConnectSettingsDialog`),
• *When* the user taps the Privacy & Data Usage `OutlinedButton` trigger (in `en`, `de`, `pl`, or any of the 9 supported locales at `360.dp`),
• *Then* `HealthConnectRationaleSheet` opens immediately displaying localized read/write rationale, Limited Use compliance, and `Open Privacy Policy` CTA with zero mid-word wrapping or clipping, and dismissing it returns cleanly to `HealthConnectSettingsDialog` without unmounting the underlying host screen.
• *Given* Android Health Connect launches `HealthConnectRationaleActivity` (`androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE`) or `ViewPermissionUsageActivity` (`android.intent.action.VIEW_PERMISSION_USAGE` with category `android.intent.category.HEALTH_PERMISSIONS`),
• *When* `MainActivityWithNavigation` receives the intent via `onCreate` or `onNewIntent`,
• *Then* `HealthConnectRationaleSheet` immediately opens in the active locale explaining write/read purposes and Limited Use compliance, safely launches `url_privacy` on CTA tap, dismisses cleanly without replay, and survives configuration rotation.
• *Given* a device without Health Connect support,
• *When* Health Connect features are accessed,
• *Then* the system reports unavailability without throwing unhandled exceptions while still allowing the user to view `HealthConnectRationaleSheet`.

**Invariants**: Core tracking loop and local SQLite persistence MUST operate independently of Health Connect availability or permission status. Undeclared permissions must never be requested at runtime. Normal app launches (`ACTION_MAIN`) MUST NEVER trigger `HealthConnectRationaleSheet`.

### REQ-SET-101: Exercise Session & Telemetry Series Record Mapping [Verified]
- **Tests**: `TST-SET-101`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `HealthConnectRecordMapper.kt`, `HealthConnectManager.kt`, `WorkoutSamplesRepository.kt`, `WorkoutData.kt`
- **Rationale**: Completed workout metadata and sensor time-series data must map to standardized Health Connect data models.
- **Description**:
  1. *Session Metadata Mapping (`REQ-SET-101.1`)*: `BSportType` SHALL map to Health Connect exercise types: `BIKE` -> `EXERCISE_TYPE_BIKING`, `RUN` -> `EXERCISE_TYPE_RUNNING`, trainer/indoor rides -> `EXERCISE_TYPE_BIKING_STATIONARY`, treadmill runs -> `EXERCISE_TYPE_RUNNING_TREADMILL`, and other sports -> `EXERCISE_TYPE_OTHER_WORKOUT`.
  2. *Session Metadata Mapping (`REQ-SET-101.2`)*: Start time, end time, duration, and title SHALL populate `ExerciseSessionRecord.Builder`.
  3. *Session Metadata Mapping (`REQ-SET-101.3`)*: The session `endTime` SHALL satisfy `maxRouteTime < endTime`
  4. *Session Endpoint Clamping (`REQ-SET-101.4`)*: When GPS route points reach or exceed `startTime + durationSec`, `endTime` SHALL extend to at least `maxRouteTime.plusSeconds(1)` (`ATT-7668`).
  5. *Telemetry Time-Series Conversion & Route Permission Gating (`REQ-SET-101.5`)*: The Health Connect mapper SHALL extract per-second samples via `WorkoutSamplesRepository` (`ATT-6426`) and convert them into corresponding Health Connect series records.
  6. *Telemetry Time-Series Conversion & Route Permission Gating (`REQ-SET-101.6`)*: GPS coordinates with timestamps and altitude -> `ExerciseRoute` (strictly gated on `"android.permission.health.WRITE_EXERCISE_ROUTE" in granted`; if omitted or denied, `exerciseRoute` SHALL be null).
  7. *Telemetry Time-Series Conversion & Route Permission Gating (`REQ-SET-101.7`)*: Duplicate route points sharing the same timestamp SHALL be deduplicated.
  8. *Telemetry Time-Series Conversion & Route Permission Gating (`REQ-SET-101.8`)*: Route locations SHALL be strictly monotonically ordered (`sortedRoute[i].time < sortedRoute[i+1].time`, `ATT-7668`); Heart rate samples (bpm) -> `HeartRateRecord`; Power samples (Watts) -> `PowerRecord`; Speed samples (m/s) -> `SpeedRecord`; Distance and elevation gained -> `DistanceRecord` and `ElevationGainedRecord`; Cadence samples (rpm / spm) -> `CyclingPedalingCadenceRecord` (for cycling) or `StepsCadenceRecord` (for running); Total calories -> `TotalCaloriesBurnedRecord` derived directly from `WorkoutData.calories` (originating from `WorkoutSummaries.CALORIES`), eliminating UI formatted-string parsing (`Coding Standards §1.3`).
  9. *Binder IPC Series Chunking (`REQ-SET-101.9`)*: Series records (`HeartRateRecord`, `SpeedRecord`, `PowerRecord`, `DistanceRecord`, `ElevationGainedRecord`, `CyclingPedalingCadenceRecord`, `StepsCadenceRecord`) SHALL be chunked into series records containing $\le 2,000$ samples per record/chunk to prevent Binder IPC `TransactionTooLargeException` on multi-hour recordings.
- **Status**: Verified
**Acceptance Criteria (Given-When-Then)**:
• *Given* a completed outdoor bike workout with GPS, HR, and cadence,
• *When* Health Connect synchronization executes,
• *Then* an `ExerciseSessionRecord` (type `EXERCISE_TYPE_BIKING`) with associated `ExerciseRoute`, `HeartRateRecord`, and `CyclingPedalingCadenceRecord` series is written to Health Connect.
• *Given* GPS samples containing duplicate whole-second timestamps,
• *When* `ExerciseRoute` is constructed,
• *Then* points are deduplicated and strictly monotonically ordered without throwing `IllegalArgumentException`.
• *Given* a workout where GPS route samples coincide with or exceed `startTime + durationSec`,
• *When* `ExerciseSessionRecord` is constructed,
• *Then* `endTime` is extended so that `maxRouteTime.isBefore(endTime)` holds without `IllegalArgumentException`.
• *Given* an outdoor workout where `WRITE_EXERCISE_ROUTE` is denied,
• *When* Health Connect synchronization executes,
• *Then* the session is written with `exerciseRoute = null` without throwing `SecurityException`.
• *Given* a multi-hour workout with >2,000 continuous samples,
• *When* records are mapped and written to Health Connect,
• *Then* series records are partitioned into chunks of $\le 2,000$ samples without Binder transaction overflow.

**Invariants**: All series record timestamps must strictly fall within the exercise session's `[startTime, endTime]` interval. Calorie extraction MUST be numerical from database models, never scraped from UI presentation strings. ExerciseRoute timestamps MUST be strictly ascending with zero duplicates. Session endTime MUST be strictly after the latest route point.

### REQ-SET-102: Trackless Indoor Workout Health Connect Export Parity [Verified]
- **Tests**: `TST-SET-102`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `HealthConnectRecordMapper.kt`, `HealthConnectManager.kt`
- **Rationale**: Indoor workouts (smart trainer sessions, indoor runs, gym workouts) record physiological sensor streams without GPS tracks. The sync pipeline SHALL export trackless workouts without route dependency.
- **Description**:
  1. *Optional Route Decoupling (`REQ-SET-102.1`)*: When workout track data contains no GPS coordinates (`lat`/`lon` null or empty), `ExerciseSessionRecord` SHALL be constructed with `exerciseRoute = null`.
  2. *Series Record Persistence Parity (`REQ-SET-102.2`)*: All available sensor series (`HeartRateRecord`, `PowerRecord`, `SpeedRecord`, `TotalCaloriesBurnedRecord`) SHALL be persisted normally regardless of route presence.
- **Status**: Verified
**Acceptance Criteria (Given-When-Then)**:
• *Given* an indoor workout with power and HR data but no GPS track,
• *When* syncing to Health Connect,
• *Then* the exercise session and all non-spatial series records are successfully inserted without `IllegalArgumentException` or missing-route errors.

**Invariants**: Zero coordinate fabrication or null pointer exceptions for indoor trackless sessions.

### REQ-SET-103: Health Connect Settings UI, Manual Re-Sync & Write Idempotency [Verified]
- **Tests**: `TST-SET-103`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `HealthConnectSettingsDialog.kt`, `AppNavigationDrawer.kt`, `NavRoutes.kt`, `WorkoutHeader.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummary.kt`, `EditWorkoutScreen.kt`, `HealthConnectManager.kt`, `PeriodsViewModel.kt`, `MorningHrvCheckViewModel.kt`
- **Rationale**: Athletes require clear, intuitive settings controls and deterministic synchronization guarantees.
- **Description**:
  1. *Cloud Integrations Settings Toggle & Navigation Drawer Entry (`REQ-SET-103.1`)*: The navigation drawer SHALL include `drawer_health_connect` (with dedicated vector icon and Last Sync timestamp per `Design Guidelines §3.4`) under `prefsOnlineCommunities`, mapping via `NavRoutes.toBottomSheetType()` to `SettingsBottomSheetType.HEALTH_CONNECT`.
  2. *Cloud Integrations Settings Toggle & Navigation Drawer Entry (`REQ-SET-103.2`)*: The system SHALL provide a "Sync with Health Connect" preference toggle in `HealthConnectSettingsDialog`, prompting for write permissions when enabled.
  3. *Cloud Integrations Settings Toggle & Navigation Drawer Entry (`REQ-SET-103.3`)*: The system SHALL provide an "Import Resting HRV from Health Connect" preference toggle in `HealthConnectSettingsDialog`, wired to `isHealthConnectHrvImportEnabled()` and prompting for `HRV_READ_PERMISSIONS` when enabled, triggering an initial 60-day backfill on enable and 14-day refreshes on `PeriodsViewModel` / `MorningHrvCheckViewModel` load.
  4. *Automatic & Manual Synchronization Lifecycle (`REQ-SET-103.4`)*: Completed workouts SHALL automatically synchronize in the background upon workout finalization when enabled.
  5. *Automatic & Manual Synchronization Lifecycle (`REQ-SET-103.5`)*: A manual "Sync to Health Connect" action SHALL be wired in `WorkoutHeader` and invoked from `WorkoutDetailTabbedContent` and `WorkoutSummary` with `force = true`, executing even if global auto-sync is disabled.
  6. *Automatic & Manual Synchronization Lifecycle (`REQ-SET-103.6`)*: `EditWorkoutScreen` SHALL display the manual sync checkbox without triggering immediate sync on toggle.
  7. *Automatic & Manual Synchronization Lifecycle (`REQ-SET-103.7`)*: Sync SHALL execute asynchronously with `force = true` strictly upon clicking Save when checked.
  8. *Idempotent Record Keying (`REQ-SET-103.8`)*: Records written to Health Connect SHALL define `Metadata(clientRecordId = "workout_${fileBaseName}")` (and corresponding deterministic IDs for series records/chunks) to ensure repeated syncs update existing records rather than producing duplicates.
- **Status**: Verified
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-100`, `REQ-SET-101`, and `REQ-SET-103` (`REQ-SET-103.1`, `103.2`), targeting `AndroidManifest.xml`, `HealthConnectManager.kt`, `HealthConnectRecordMapper.kt`, `ids.xml`, `AppNavigationDrawer.kt`, `NavRoutes.kt`, `WorkoutHeader.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutSummary.kt`, and `EditWorkoutScreen.kt`.
2. *Historical Origin & Commit Trace*: Introduced in `ATT-3052` (commit `3ef15b88`), amended in Sprint `2026-46.2` (`ATT-6712`, `ATT-6711`).
3. *Root Reason for Existing Formulation*: Originally scoped to workout write export only; `ATT-3052` omitted drawer navigation wiring, elevation and cadence permissions in manifest, Android 14+ aliases, route permission check, series sample chunking, and typed calorie retrieval due to missing `WorkoutData.calories`.
4. *Preservation of Core Invariants*: Local workout tracking, SQLite persistence, deterministic clientRecordId keying, and existing cloud export pipelines remain 100% untouched.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete accessing the Navigation Drawer,
• *When* tapping "Health Connect",
• *Then* `HealthConnectSettingsDialog` opens with current sync status and Last Sync timestamp.
• *Given* a workout already synchronized to Health Connect,
• *When* the user triggers a manual re-sync,
• *Then* existing records in Health Connect are updated in-place via identical `clientRecordId` without session duplication even if global auto-sync is disabled.
• *Given* an athlete in `EditWorkoutScreen`,
• *When* toggling "Sync to Health Connect",
• *Then* no network sync is fired immediately; sync executes strictly upon Save.
• *Given* an athlete in `HealthConnectSettingsDialog`,
• *When* toggling "Import Resting HRV from Health Connect",
• *Then* `HRV_READ_PERMISSIONS` authorization is requested and an initial 60-day backfill is triggered upon confirmation.

**Invariants**: Re-sync operations must never produce duplicate entries or orphan telemetry series in Health Connect. Zero unprompted background sync operations when disabled.

### REQ-SET-153: Opt-In Morning Check Export (HRV, Resting HR & Sleep) to Android Health Connect [Verified]
- **Tests**: `TST-SET-153`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `HealthConnectManager.kt`, `HealthConnectMorningCheckMapper.kt`, `HealthConnectMorningCheckExporter.kt`, `HealthConnectHrvImporter.kt`, `HrvReadinessRepository.kt`, `MorningHrvSleepCoordinator.kt`, `MorningHrvUiState.kt`, `MorningHrvWellnessPersistenceHelper.kt`, `HealthConnectSettingsDialog.kt`, `AndroidManifest.xml`, `privacy.md`, `res/values*/strings_health_connect.xml`
- **Rationale**: Athletes who record daily Morning Check RMSSD HRV, resting heart rate, and sleep measurements in aTrainingTracker need an opt-in, reusable, echo-loop-safe export path to publish these values to Android Health Connect for interoperability with other on-device health applications (`ATT-10860`, designed for reuse by `ATT-9616`).
- **Description**:
  1. *Opt-In Settings Toggle & Runtime Write Permissions (`REQ-SET-153.1`)*: The system SHALL provide a default-OFF opt-in Morning Check export toggle in Health Connect settings (localized across all 9 supported locales with zero decorative emojis), request Android Health Connect write permissions for `HeartRateVariabilityRmssdRecord`, `RestingHeartRateRecord`, and `SleepSessionRecord` when enabled, keep the toggle enabled whenever at least one of those three write permissions is granted (reverting to OFF if all three are denied), and emit zero Morning Check Health Connect writes while the toggle is OFF.
  2. *HRV & Resting Heart Rate Record Mapping (`REQ-SET-153.2`)*: When a local Morning Check entry contains a finite RMSSD value within Health Connect's `1.0..200.0 ms` valid range or a resting heart rate within `1..300 bpm`, the system SHALL map each valid value to a `HeartRateVariabilityRmssdRecord` or `RestingHeartRateRecord` at the entry's recording instant with its timezone offset while omitting null, non-finite, or out-of-range measurements without throwing exceptions.
  3. *Sleep Session Record Mapping (`REQ-SET-153.3`)*: When a local Morning Check entry contains sleep data, the system SHALL map a `SleepSessionRecord` satisfying `startTime < endTime` using exact overnight bedtime and wake-up instants in the entry's timezone (rolling bedtime to the previous calendar day whenever bedtime exceeds wake time) when both clock times are present, or deriving `startTime = endTime - sleepDurationMin` anchored at the entry's recording instant when only a positive duration is present, carrying optional non-blank user notes.
  4. *Asynchronous Non-Blocking Publish & Partial-Permission Resilience (`REQ-SET-153.4`)*: Whenever a Morning Check entry is inserted or updated while export is enabled, the system SHALL publish strictly the record types whose write permissions are currently granted asynchronously off the main thread so local persistence always succeeds immediately and unavailable providers, partial/denied permissions, or SDK errors never block saves or crash the application.
  5. *Deterministic Idempotent Upserts on Edit (`REQ-SET-153.5`)*: Every Morning Check record published to Health Connect SHALL assign a deterministic per-entry and per-record-type `clientRecordId` with a strictly monotonically increasing `clientRecordVersion` so editing a previously published Morning Check entry updates its Health Connect record(s) in place without creating duplicates.
  6. *Bidirectional Echo-Loop Prevention (`REQ-SET-153.6`)*: The system SHALL skip Health Connect export for entries originating from Health Connect (`HrvPosture.OVERNIGHT_WEARABLE` or Health Connect provenance notes), skip `SleepSessionRecord` export when a Morning Check persists an unedited sleep session prefilled from an external Health Connect app (while still exporting locally measured HRV and resting heart rate), and exclude records whose `dataOrigin` matches this application's package during Health Connect HRV and resting heart rate imports.
- **Localization Parity**: `9/9 locales` (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/` in `strings_health_connect.xml`, `0` decorative emojis)

**Acceptance Criteria (Given-When-Then)**:
• *Given* Health Connect is available on the device, *When* the user enables the Morning Check export toggle in Health Connect settings, *Then* runtime write permissions for HRV, Resting Heart Rate, and Sleep are requested; when the toggle is OFF, zero Morning Check records are written to Health Connect.
• *Given* export is ON and all three write permissions are granted, *When* the user saves a Morning Check entry containing RMSSD HRV (`1.0..200.0 ms`), Resting HR (`1..300 bpm`), and Sleep (bedtime+wake or duration-only), *Then* corresponding `HeartRateVariabilityRmssdRecord`, `RestingHeartRateRecord`, and `SleepSessionRecord` records are written with exact timestamps and timezone offsets.
• *Given* a Morning Check entry was already published, *When* the user edits and saves that entry, *Then* Health Connect receives the same deterministic `clientRecordId` per record type with a strictly greater `clientRecordVersion`, updating in place without duplicates.
• *Given* both HRV import and Morning Check export are enabled, *When* `HealthConnectHrvImporter` imports records from Health Connect or `MorningHrvSleepCoordinator` prefills unedited external Health Connect sleep, *Then* no Health Connect record is echoed back to Health Connect and own-package exports are ignored on import.
• *Given* only HRV and Resting HR write permissions are granted (Sleep denied) or Health Connect is unavailable, *When* a Morning Check entry is saved, *Then* local SQLite persistence succeeds immediately, only permitted record types are written, and denied/unavailable paths complete without crashing.

**Invariants**: Local `HrvReadiness.db` persistence (`DB_VERSION = 4`) and UI save responsiveness operate independently of Health Connect; disabled toggle triggers zero Health Connect IPC calls; no bulk historical backfill of pre-existing entries is triggered automatically.

### REQ-SET-156: Cloud Backup Isolation & Destructive Disconnect Safety, Health Connect Transactional Save/Backfill & Typed IPC Resilience, and Off-Main-Thread Cloud/Strava Settings Lifecycle (`ATT-10252`) [Verified]
- **Tests**: `TST-SET-156`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `BackupWorker.kt`, `CloudDisconnectConfirmationDialog.kt`, `CloudProviderSettingsContent.kt`, `DropboxSettingsDialog.kt`, `GoogleDriveSettingsDialog.kt`, `GoogleDriveAuthManager.kt`, `HealthConnectSettingsDialog.kt`, `HealthConnectHrvImporter.kt`, `HealthConnectManager.kt`, `StravaSettingsDialog.kt`, `ExportManager.java`, `res/values*/strings.xml`
- **Rationale**: Eliminates verified critical defects `G-01..G-03` from `ATT-10182`: cross-provider `"automated_backups"` clobber between Dropbox and Google Drive, unconfirmed destructive cloud disconnects and stuck loading states, Health Connect Save/Cancel violation and dialog-scoped HRV backfill cancellation, permissionless Health Connect flag persistence, uncaught IPC exceptions, Main-thread SQLite recovery I/O, `CancellationException` swallowing, composition-time Strava repository instantiation, Activity context passing to background threads, and disconnected Strava worker scheduling (`ATT-10252`).
- **Description**:
  1. *Derived `BackupWorker` Active State & Sibling-Safe Cloud Backup Persistence (`REQ-SET-156.1`)*: `BackupWorker` SHALL derive automated backup activity from `prefs.getBoolean("automated_backups", true) || hasActiveCloudBackup()` (where `hasActiveCloudBackup()` checks `(uploadToDropbox && uploadBackupToDropbox && readDropboxCredential != null) || (uploadToGoogleDrive && uploadBackupToGoogleDrive)`), while neither `DropboxSettingsDialog` nor `GoogleDriveSettingsDialog` overwrites `"automated_backups"` to `false` when saving a provider toggle (enabling `uploadBackup` ensures `"automated_backups" = true` and reschedules `BackupWorker`).
  2. *Canonical Red Destructive Cloud Disconnect Dialogs, Worker Reschedule & `try/finally` Loading Hygiene (`REQ-SET-156.2`)*: Both `DropboxSettingsDialog` and `GoogleDriveSettingsDialog` SHALL gate credential revocation behind a confirmation `AlertDialog` conforming to `REQ-UI-2807` (`AppDialogActions.DestructiveConfirmButton`, neutral `TextButton` Cancel, `containerColor = MaterialTheme.colorScheme.surface`, `tonalElevation = 0.dp`), executing disconnect inside a `try/finally` block that unconditionally resets `isLoading = false` (without swallowing `CancellationException`) and invoking `BackupWorker.schedule(context.applicationContext)` upon disconnect completion.
  3. *Health Connect Transactional Save/Cancel, Permission-Gated Persistence, Non-UI 60-Day HRV Backfill & Typed IPC Handling (`REQ-SET-156.3`)*: `HealthConnectSettingsDialog` SHALL stage workout sync, HRV import, and Morning Check export toggles strictly in dialog state until Save (emitting zero preference writes or HRV imports on toggle, permission callback, or Cancel), gating persisted flags on Save against granted permissions (`hasPermissions`, `hasHrvPermissions`, and `hasAnyMorningCheckPermissions`) with a Frame-0 initial-load guard, launching 60-day `HealthConnectHrvImporter` backfill strictly on Save via a non-UI application-lifetime background scope surviving dialog dismissal, and guarding Health Connect IPC permission queries with typed exception handling (`SecurityException`, `RemoteException`, `IllegalStateException`) while rethrowing `CancellationException` across `HealthConnectSettingsDialog`, `HealthConnectManager`, and `HealthConnectHrvImporter`.
  4. *Off-Main-Thread Google Drive Recovery, Async Strava Repository Hydration, Application-Context Thread Safety & Connected-Only Worker Scheduling (`REQ-SET-156.4`)*: `GoogleDriveSettingsDialog` and `StravaSettingsDialog` SHALL execute `ExportManager.recoverStuckGoogleDriveExports` and `SegmentsRepository`/`RoutesRepository` hydration strictly off the main UI thread (using an application-lifetime background scope on Google Drive Save without catching `Throwable` or swallowing `CancellationException`), passing `context.applicationContext` to `StravaEquipmentSynchronizeThread`, and invoking `Strava{Segments,Routes,Equipment}SyncWorker.schedule` on Save strictly when `isConnected` is `true`.
  5. *9-Locale Cloud Disconnect Localization Parity (`REQ-SET-156.5`)*: All new Dropbox and Google Drive disconnect confirmation dialog strings (`dropbox_disconnect_dialog_title`, `dropbox_disconnect_dialog_message`, `google_drive_disconnect_dialog_title`, `google_drive_disconnect_dialog_message`, `cloud_disconnect_dialog_confirm`) SHALL achieve 100% key parity with zero decorative emojis across all 9 supported locales in `values*/strings.xml`.
- **Localization Parity**: `9/9 locales` (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/` in `strings.xml`, `5` new keys, `0` decorative emojis)

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-MIG-036` (`BackupWorker.kt`), `REQ-UI-152` & `REQ-UI-430` (`DropboxSettingsDialog.kt`, `GoogleDriveSettingsDialog.kt`), `REQ-UI-2807` (destructive dialogs), and `REQ-SET-103` (`HealthConnectSettingsDialog.kt`).
2. *Historical Origin & Commit Trace*: `dfdc602c` (`ATT-4665`), `07ac3cd6` (`ATT-4666`), `9a59e825` (`ATT-4922`), `8abca7ef` (`ATT-6711`), `a15b528a` (`ATT-9799`), `f7ec321f` (`ATT-10198`), `0da7afd9` (`ATT-10860`), `0dd7f0e1` (`ATT-10247`).
3. *Root Reason for Existing Formulation*: `"automated_backups"` predated multi-provider Google Drive backup support; Health Connect HRV backfill launched on `rememberCoroutineScope()` for immediate feedback; Google Drive stuck-export recovery was wired directly inside UI click/result callbacks during `ATT-4922`.
4. *Preservation of Core Invariants*: Preserves local-only automated backups when `automated_backups = true` and no cloud is connected (`REQ-MIG-036`), `ExistingPeriodicWorkPolicy.UPDATE`, Wi-Fi/unmetered backup constraints, `ATT-10860` partial Morning Check permission grant (`REQ-SET-153.1`), `ATT-10324` rationale sheet navigation (`REQ-SET-100.9`), `ATT-10819` `opensource` flavor no-op, and `REQ-UI-2807` static audit compliance.

**Acceptance Criteria (Given-When-Then)**:
• *Given* both Dropbox and Google Drive automated backups are enabled, *When* the athlete disables Dropbox backup and taps Save, *Then* `"automated_backups"` is not clobbered to `false`, `BackupWorker` remains active for Google Drive, and tapping Disconnect on either Dropbox or Google Drive opens a canonical red `REQ-UI-2807` confirmation dialog before revoking credentials, resetting `isLoading` in `finally`, and calling `BackupWorker.schedule`.
• *Given* Health Connect is available, *When* the athlete toggles HRV import ON and taps Cancel, *Then* `isHealthConnectHrvImportEnabled()` remains unchanged and zero HRV imports run; *When* HRV permissions are granted and the athlete taps Save, *Then* `isHealthConnectHrvImportEnabled()` persists `true` and the 60-day HRV backfill runs on an application-lifetime background scope unaffected by `onDismiss()`, while permissionless toggles never persist `true` and IPC exceptions fail closed without crashing.
• *Given* Google Drive or Strava settings are opened, *When* Google Drive signs in or saves, *Then* `ExportManager.recoverStuckGoogleDriveExports` executes strictly off the main UI thread without swallowing `CancellationException`; *When* Strava settings composes, triggers manual sync, or saves while disconnected, *Then* repository hydration runs off the main UI thread, `StravaEquipmentSynchronizeThread` receives `context.applicationContext`, and Strava periodic workers are scheduled strictly when `isConnected` is `true`.

## 7. Monetization, Supporter Tiers & Open-Source Entitlements

### REQ-SET-083: External-Only Free Core Sensor Quota (All Smartphone Sensors + 1 External BLE/ANT+ Sensor) (REQ-MON-001) [Verified]
- **Tests**: `TST-SET-083`, `TST-LOC-001`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SensorQuotaReconciliationManager.kt`, `DevicesDatabaseManager.java`, `DeviceListViewModel.kt`, `ProFeatureManager.kt`
- **Rationale**: Establish a fair, transparent monetization model that keeps all built-in smartphone sensors (`GPS`, `Google Fused`, `ATT_FUSED`, `Barometer` / `ALTITUDE_FROM_PRESSURE`, `ALTITUDE_FROM_POSITION`, and virtual sensors) permanently free while allowing 1 paired external BLE/ANT+ sensor in Free Core and unlimited external sensors for Supporters (`ATT-9931`).
- **Description**:
  1. *External-Only 1-Device Free Limit (`REQ-SET-083.1`)*: In the Free tier (`!isProActive()`), athletes SHALL have unlimited pairing access to all internal smartphone sensors (`Protocol.SMARTPHONE`).
  2. *External-Only 1-Device Free Limit (`REQ-SET-083.2`)*: Free-tier athletes SHALL be permitted to pair at most `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1` external hardware sensor (`Protocol.BLUETOOTH_LE` or `Protocol.ANT_PLUS`), classified via `SensorQuotaReconciliationManager.isExternalProtocol(protocol)` / `isExternalDevice(device)`.
  3. *External-Only 1-Device Free Limit (`REQ-SET-083.3`)*: A combo external hardware sensor stored as a single row in `Devices.db` (e.g., `BIKE_SPEED_AND_CADENCE`, `BIKE_POWER`, Polar live-IMU `HRM`) SHALL count as `1` external sensor.
  4. *Fresh Installation Pairing Baseline (`REQ-SET-083.4`)*: Fresh database initialization (`DevicesDbHelper.addLocationDevicesToDb`, `REQ-TRK-024`) SHALL pair only internal `Protocol.SMARTPHONE` sensors (`SPEED_AND_LOCATION_GOOGLE_FUSED` or `SPEED_AND_LOCATION_GPS` fallback + `ALTITUDE_FROM_PRESSURE` when hardware present), leaving `0` paired external sensors so the 1/1 Free external sensor slot is immediately available.
  5. *Unrestricted Core Functionality (`REQ-SET-083.5`)*: Workout recording, all internal smartphone sensors, sensor telemetry display, elevation profiles, interactive maps, and file export (GPX, TCX, FIT) SHALL remain 100% free and unmonetized.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-083` (`REQ-SET-083.1`, `REQ-SET-083.2`) targeting `SensorQuotaReconciliationManager.kt`, `DevicesDatabaseManager.java`, `ProFeatureManager.kt`, and `DeviceListViewModel.kt`.
2. *Historical Origin & Commit Trace*: `ATT-51` (initial uniform 2-device Free cap across all protocols), refined by `REQ-TRK-024` (Play Services Google Fused fresh-install default).
3. *Root Reason for Existing Formulation*: Counting all rows with `PAIRED > 0` uniformly avoided protocol branching, but penalized built-in phone sensors (`GPS`, `ATT_FUSED`, `Barometer`) when pairing a single HRM while allowing indoor cyclists to unpair GPS and pair 2 external sensors for free.
4. *Preservation of Core Invariants*: Core tracking, maps, telemetry, and GPX/TCX/FIT exports remain 100% free (`REQ-SET-083.3`); fresh-install smartphone defaults (`REQ-TRK-024`) and database schema version remain untouched; Pro/Supporter/Pioneer tiers keep unlimited external sensor pairing.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a Free-tier athlete with GPS, Google Fused, ATT-Fused, and Barometer paired,
• *When* they toggle internal smartphone sensors or pair their 1st external BLE/ANT+ sensor (including combo `BIKE_SPEED_AND_CADENCE`),
• *Then* pairing succeeds immediately without triggering `SwapOrUpgradeDialog` and all internal sensors remain paired.
• *Given* a Free-tier athlete with 1 external BLE/ANT+ sensor already paired (even with 0 internal sensors paired indoors),
• *When* they attempt to pair a 2nd external BLE/ANT+ sensor,
• *Then* pairing SHALL be intercepted and `SwapOrUpgradeDialog` SHALL be triggered.

**Invariants**: Core tracking, internal smartphone sensors, telemetry processing, local file exports, and database pairing persistence across app updates MUST NOT be compromised.

### REQ-SET-084: One-Tap External Sensor Swap-or-Upgrade Dialog & Downgrade Reconciliation (REQ-MON-002) [Verified]
- **Tests**: `TST-SET-084`, `TST-LOC-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SensorQuotaReconciliationManager.kt`, `DeviceListViewModel.kt`, `ControlTrackingViewModel.kt`, `DeviceManager.java`, `ATrainingTrackerApp.kt`, `MainActivityWithNavigation.kt`, `SwapOrUpgradeDialog.kt`, `KeepExternalSensorBottomSheet.kt`, `DeviceDataRepository.kt`
- **Rationale**: Ensure base-version (*Basisversion*) athletes can pair all internal smartphone sensors plus 1 external BLE/ANT+ sensor without friction, swap their active external sensor with 1 tap when adding a 2nd external sensor, or support ongoing development (*Entwicklung unterstützen*) for unlimited external sensors (`ATT-9931`, refining `ATT-5661`). Athletes returning from Supporter to the base version with $> 1$ paired external sensors are guided through a non-destructive reconciliation flow to keep 1 external sensor while keeping all internal smartphone sensors untouched.
- **Description**:
  1. *External-Only Quota Interception (`REQ-SET-084.1`)*: When a Free tier athlete (`!isProActive()`) attempts to pair an external sensor (`Protocol.BLUETOOTH_LE` or `Protocol.ANT_PLUS`) while `pairedExternalDevices.size >= MAX_FREE_EXTERNAL_PAIRED_DEVICES` (`1`), `DeviceListViewModel` SHALL intercept the action and display `SwapOrUpgradeDialog` listing ONLY paired external sensors without changing database pairing state.
  2. *External-Only Quota Interception (`REQ-SET-084.2`)*: Toggling internal `Protocol.SMARTPHONE` sensors SHALL NEVER be intercepted.
  3. *External-Only Unpair Recommendation (`REQ-SET-084.3`)*: `determineRecommendedUnpairDeviceId` SHALL filter strictly to external devices (`isExternalDevice`) and recommend unpairing the least-active external sensor (disconnected first, oldest parsed `lastSeen` timestamp `TST-DAT-044.3` second, original list order third).
  4. *External-Only Unpair Recommendation (`REQ-SET-084.4`)*: Internal smartphone sensors SHALL NEVER be listed or recommended for unpairing; legacy GPS/Google Fused/Barometer unpair heuristics are retired.
  5. *Atomic Swap Execution (`REQ-SET-084.5`)*: Tapping "Swap & Pair" SHALL unpair the selected external device and pair the new external candidate device in `DeviceDataRepository`, maintaining paired external devices $\le 1$ while leaving all internal smartphone sensors untouched.
  6. *Direct Upgrade Path & Development Support CTA (`REQ-SET-084.6`)*: Both sheets SHALL offer a prominent "Support Development" action (*"Entwicklung unterstützen"*, `@string/swap_dialog_action_unlock` / `@string/keep_two_sensors_action_unlock`) navigating directly to `SupporterScreen` to unlock unlimited external sensors (`ATT-5661`), preserving the eligibility-gated 30-day free trial hint (`REQ-SET-115.5`, `ATT-9637`).
  7. *Subscription Downgrade External-Sensor Reconciliation & Global Triggers (`REQ-SET-084.7`)*: When an athlete is on Free tier (`!isProActive()`) with `pairedExternalDevices.size > MAX_FREE_EXTERNAL_PAIRED_DEVICES` (`> 1`) while not actively recording (`!isTracking()`), `SensorQuotaReconciliationManager` SHALL present `KeepExternalSensorBottomSheet` (`AppModalBottomSheet`) globally in `ATrainingTrackerApp`.
  8. *Subscription Downgrade External-Sensor Reconciliation & Global Triggers (`REQ-SET-084.8`)*: If(regardless of internal smartphone sensor count) or `isTracking() == true`, reconciliation SHALL NOT trigger.
  9. *Subscription Downgrade External-Sensor Reconciliation & Global Triggers (`REQ-SET-084.9`)*: Reconciliation SHALL be triggered automatically on app start/resume (`MainActivityWithNavigation.onResume`), tracking cockpit entry (`TrackingTabsScreen`), reactive transition to Free tier (`!isProActive()`), and prior to sensor search or workout start in `ControlTrackingViewModel`, while preempting `GarageUpgradeNudgeDialog` (`REQ-SET-115.2`).
  10. *Subscription Downgrade External-Sensor Reconciliation & Global Triggers (`REQ-SET-084.10`)*: `KeepExternalSensorBottomSheet` SHALL list ONLY paired external BLE/ANT+ devices with single-select `RadioButton` rows, preselecting `1` default via `determineDefaultKeepDeviceIds` (connected external first, latest parsed `lastSeen` timestamp second, list order third).
  11. *Subscription Downgrade External-Sensor Reconciliation & Global Triggers (`REQ-SET-084.11`)*: Confirming selection (clamped toID) or dismissing the sheet (applying the 1 default keep ID to prevent quota bypass) SHALL invoke `DeviceDataRepository.reconcilePairedDevices(keepIds)`.
  12. *Subscription Downgrade External-Sensor Reconciliation & Global Triggers (`REQ-SET-084.12`)*: Which SHALL set `PAIRED = 0` ONLY on unselected external devices (`isExternalDevice(device) && device.id !in keepIds`).
  13. *Subscription Downgrade External-Sensor Reconciliation & Global Triggers (`REQ-SET-084.13`)*: Internal smartphone sensors SHALL remain paired.
  14. *Subscription Downgrade External-Sensor Reconciliation & Global Triggers (`REQ-SET-084.14`)*: Unselected external sensors SHALL retain all names, calibration factors, wheel circumferences, and equipment links.
  15. *Multi-Sensor External Swap Hardening (`REQ-SET-084.15`)*: On Free tier when `getPairedExternalDevices().size > 1`, `executeSwapAndPair(unpairDeviceId, candidateDeviceId)` SHALL call `DeviceDataRepository.reconcilePairedDevices(setOf(unpairDeviceId, candidateDeviceId))` **strictly before** `swapPairedDevice(unpairDeviceId, candidateDeviceId)` so excess remote devices are dropped prior to pairing the candidate (preventing `DeviceManager` remote-clamping races), guaranteeing paired external count is strictly $\le 1$ while preserving all paired internal smartphone sensors.
  16. *BANALService Free Quota Hardware Connection Clamping & Discovery Auto-Pairing Gate (`REQ-SET-084.16`)*: On Free tier (`isFreeTierQuotaRestricted()`), `DeviceManager.createPairedRemoteDevices(Protocol)`, `startSearchForPairedDevices()`, and the remote-device branch of `pairingChanged(deviceId, true)` SHALL clamp created/queued/connected remote BLE/ANT+ devices to `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`.
  17. *BANALService Free Quota Hardware Connection Clamping & Discovery Auto-Pairing Gate (`REQ-SET-084.17`)*: Internal smartphone devices (`GPS`, `Google Fused`, `ATT_FUSED`, `Barometer`, `GPS Altitude`) SHALL NEVER be clamped.
  18. *BANALService Free Quota Hardware Connection Clamping & Discovery Auto-Pairing Gate (`REQ-SET-084.18`)*: In `DeviceManager` ANT+ and BLE discovery callbacks (`onNewDeviceFound`), discovery auto-pairing SHALL evaluate `shouldAutoPair = !isFreeTierQuotaRestricted() || !mDeviceDataRepository.hasPairedRemoteDevices()`, inserting with `paired = shouldAutoPair` and invoking `pairingChanged(deviceId, true)` strictly when `isNew && shouldAutoPair && !isWorkoutActive` (preserving `REQ-SEN-020` first-sensor & Pro auto-pairing while preventing Free-tier 2nd-sensor quota bypass).
  19. *Rule 73 Stacked Action Button Ergonomics & Appreciative 9-Locale Copy (`REQ-SET-084.19`)*: Both `SwapOrUpgradeDialog.kt` and `KeepExternalSensorBottomSheet.kt` SHALL follow the Rule 73 stacked full-width CTA layout (`Button` + `FilledTonalButton`, full-width container layout, `8.dp` spacing inside content column; single full-width dismiss `TextButton` in `SwapOrUpgradeDialog` `actions`) to eliminate horizontal button crowding and mid-word wrapping across `de`/`pl` and all 9 locales (`Rule 8.5`).
  20. *Rule 73 Stacked Action Button Ergonomics & Appreciative 9-Locale Copy (`REQ-SET-084.20`)*: All 10 quota strings (`swap_dialog_*`, `keep_two_sensors_*`) across all 9 locales (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`) SHALL use appreciative base-version wording (*"In der Basisversion"* / *"In the base version"*), clearly state all smartphone sensors remain free/active plus `1` external sensor (BLE/ANT+) (`1/1`) and unlimited external sensors for Supporters (aligned with `ATT-9858` & `ATT-9881`), preserve `%1$s` and `%1$d/%2$d` positional placeholders, and contain zero decorative emojis (`ATT-5400`).
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-084` (`REQ-SET-084.1`–`.8`) targeting `SensorQuotaReconciliationManager.kt`, `DeviceListViewModel.kt`, `DeviceDataRepository.kt`, `DeviceManager.java`, `SwapOrUpgradeDialog.kt`, `KeepExternalSensorBottomSheet.kt`, `ATrainingTrackerApp.kt`, `MainActivityWithNavigation.kt`, and `res/values*/strings.xml`.
2. *Historical Origin & Commit Trace*: `ATT-51` (initial swap dialog), `ATT-5398`/`ATT-5399` (`KeepTwoSensorsBottomSheet`/`AppModalBottomSheet`), `ATT-5469` (`29251f2d`, global reconciliation & `DeviceManager` clamping), `ATT-5470` (Rule 73 stacked buttons), `ATT-5490` (`3db0fc22`, Google Fused/active remote defaults), `ATT-5661` (`96ce8bf2`, appreciative copy), `ATT-5657` (`9efb01ae`, sole-location unpair protection), `ATT-9637` (`8438cfc1`, 30-day trial hint).
3. *Root Reason for Existing Formulation*: Under the legacy 2-total-sensor cap, complex internal-sensor protection heuristics (unpair Barometer first, never recommend Google Fused or sole GPS) and 2-slot Checkbox reconciliation were necessary because smartphone sensors consumed the same 2 slots as external BLE/ANT+ hardware.
4. *Preservation of Core Invariants*: Non-destructive unpairing (preserving names, calibration, equipment), active-tracking suppression (`!isTracking()`), global triggers, `FirstJubileeCelebrationDialog`/garage-nudge preemption (`REQ-SET-115.2`), 30-day trial hint (`REQ-SET-115.5`), Rule 73 stacked buttons (now extended to `KeepExternalSensorBottomSheet`), appreciative tone (`ATT-5661`), zero emojis (`ATT-5400`), and `TST-DAT-044.3` UTC timestamp ranking remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a Free-tier athlete with GPS, ATT-Fused, and Barometer paired, *When* pairing their 1st external BLE/ANT+ sensor, *Then* pairing succeeds immediately without `SwapOrUpgradeDialog` and all internal sensors remain paired.
• *Given* a Free-tier athlete with 1 external BLE/ANT+ sensor paired (with `0` or multiple internal sensors), *When* attempting to pair a 2nd external BLE/ANT+ sensor, *Then* `SwapOrUpgradeDialog` lists ONLY paired external sensors, recommends the least-active external sensor, and 1-tap swap leaves `<= 1` external sensor paired while keeping internal sensors untouched.
• *Given* downgrade to Free tier with `N > 1` paired external sensors and `M` internal sensors outside active tracking, *When* reconciliation runs, *Then* `KeepExternalSensorBottomSheet` shows ONLY the `N` external sensors with `1` preselected (`RadioButton` + Rule 73 stacked CTAs); confirming or dismissing unpairs unselected external sensors non-destructively and leaves all `M` internal sensors paired. When `N <= 1` or `isTracking() == true`, no sheet is shown.
• *Given* a Free-tier DB with `> 1` paired remote devices, *When* `DeviceManager` creates/searches/pairs remote devices, *Then* at most `1` remote BLE/ANT+ device is created/queued/connected while internal smartphone devices remain unclamped.
• *Given* all 9 supported locales, *When* `TranslationParityTest`, `SwapOrUpgradeDialogContractTest`, and `QuotaDialogsUiTest` run, *Then* all quota strings consistently state 1 external sensor (`1/1`) with zero emojis and zero clipped/wrapped buttons across `en`, `de`, and `pl`.

**Invariants**: No unexpected unpairing without user confirmation; 1-tap swap must execute atomically; unselected sensors MUST NOT be deleted and their calibration/equipment configuration MUST be preserved; quota reconciliation MUST NOT disrupt active tracking.

### REQ-SET-085: Lifetime Pioneer Early Adopter Recognition via Historical Cutoff (REQ-MON-003) [Verified]
- **Tests**: `TST-SET-085`, `TST-LOC-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `WorkoutSummariesDatabaseManager.java`, `SettingsDataStore.kt`, `ProFeatureManager.kt`, `WorkoutRepository.kt`, `SupporterScreen.kt`, `SupporterComponents.kt`, `ATrainingTrackerApp.kt`, `DevicesTabbedScreen.kt`, `AppNavigationDrawer.kt`
- **Rationale**: Honor existing loyal athletes who tracked workouts prior to V5.0.0 by granting them permanent, lifetime Pro privileges without payment, and grant temporary pre-cutoff Pioneer mode prior to `2027-01-31 23:59:59 UTC` without persisting permanent status until at least one pre-cutoff workout is recorded (`ATT-10826`).
- **Description**:
  1. *Cutoff Timestamp Evaluation (`REQ-SET-085.1`)*: The system SHALL retain `PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59"` (UTC / SQLite standard datetime; PO Decision 2026-12-04 on `ATT-6291`).
  2. *Cutoff Timestamp Evaluation (`REQ-SET-085.2`)*: `WorkoutSummariesDatabaseManager.hasWorkoutBefore(cutoffTimestamp)` SHALL query `WorkoutSummaries` for `COUNT(*) > 0` with `TRIM(TIME_START) != '' AND TIME_START <= PIONEER_CUTOFF_TIMESTAMP` so null, blank, or whitespace timestamps never falsely grant Pioneer status.
  3. *Permanent Lifetime Flag Persistence (`REQ-SET-085.3`)*: `SettingsDataStore` SHALL persist `isPioneerEarlyAdopter = true` strictly when at least one historical workout exists on or before `PIONEER_CUTOFF_TIMESTAMP` (`hasPioneerEarlyAdopterWorkout() == true`), withholding permanent persistence on pre-cutoff 0-workout launches and keeping the flag permanent and irrevocable once persisted.
  4. *Dynamic Pioneer Year & Badge (`REQ-SET-085.4`)*: Pioneer athletes (permanent or pre-cutoff temporary) SHALL have `isProActive == true` with unlimited device pairing, a Pioneer banner/badge in navigation drawer and settings, suppressed 30-day free-trial promo badges, and voluntary access to Supporter tiers (`BRONZE..DIAMOND > PIONEER > FREE`).
  5. *Dynamic Pioneer Year & Badge (`REQ-SET-085.5`)*: The system SHALL dynamically query the athlete's earliest workout year via `WorkoutSummariesDatabaseManager.getEarliestWorkoutYear()` (`SELECT MIN(timeStart) FROM WorkoutSummaries WHERE TRIM(timeStart) != ''`) so blank rows never poison `MIN(timeStart)` when valid historical workouts exist.
  6. *Dynamic Pioneer Year & Badge (`REQ-SET-085.6`)*: When an earliest workout year is found and Pioneer is workout-backed, `SettingsDataStore` SHALL cache `pioneerSinceYear`.
  7. *Dynamic Pioneer Year & Badge (`REQ-SET-085.7`)*: The system SHALL display `"Pioneer (Seit %1$d)"` / `"Pioneer (Since %1$d)"` on `SupporterScreen` (`PioneerStatusBanner`, omitting the legacy literal `"★ "` prefix next to `ic_supporter_emblem_pioneer` per `Rule 49` / `ATT-9858`), while `AppNavigationDrawer` (`DrawerHeader`) preserves the original clean header layout and displays the Pioneer / Supporter app icon in the original full `46.dp` visual size (`scale = 1.81f`).
  8. *Dynamic Pioneer Year & Badge (`REQ-SET-085.8`)*: When no historical workout year exists (`pioneerSinceYear == null`, including 0-workout pre-cutoff Pioneer), the badge SHALL cleanly fall back to plain `"Pioneer"` without fabricating a year.
  9. *Temporary Pre-Cutoff Window & Cold-Start Invariance (`REQ-SET-085.9`, `ATT-10826`)*: While current UTC time `<= 2027-01-31 23:59:59 UTC` (`isBeforePioneerCutoff()` via injectable `nowMillisProvider`), `ProFeatureManager` SHALL evaluate `isPioneerActive == true` and `effectiveTier >= SupporterTier.PIONEER` (including cold-start `effectiveTier` / `isProActive` initializers so `FREE` never flashes) even with `0` workouts, while debug-build `SupporterTierOverride.FORCE_FREE` continues to override both `effectiveTier` (`FREE`) and `isPioneerActive` (`false`), and users with `0` pre-cutoff workouts transition to `FREE` once `now > 2027-01-31 23:59:59 UTC`.
  10. *Immediate Post-Workout Persistence (`REQ-SET-085.10`, `ATT-10826`)*: `WorkoutRepository` (`insertWorkoutSummary`, `insertImportedWorkout`, `markWorkoutFinishedBlocking`) SHALL trigger `ProFeatureManager.notifyWorkoutPersisted()` so permanent `isPioneerEarlyAdopter = true` and `pioneerSinceYear` persist immediately upon the first pre-cutoff workout.
  11. *Unified UI Consumer Alignment (`REQ-SET-085.11`, `ATT-10826`)*: `SupporterScreen`, `ATrainingTrackerApp`, and `DevicesTabbedScreen` SHALL consume `ProFeatureManager.isPioneerActive` / `hydratedEffectiveTier` rather than reading `settingsDataStore.isPioneerEarlyAdopter` directly.
  12. *Permanent vs. Temporary Pre-Cutoff Pioneer State (`REQ-SET-085.12`, `ATT-10841`)*: `ProFeatureManager` SHALL distinguish permanent workout-backed Pioneer eligibility from temporary 0-workout pre-cutoff Pioneer access while preserving Frame-0 anti-flash hydration safety and the debug `FORCE_FREE` override.
  13. *Tailored 0-Workout Pre-Cutoff Pioneer Banner Copy (`REQ-SET-085.13`, `ATT-10841`)*: `PioneerStatusBanner` SHALL display dedicated 9-locale body copy (`pioneer_pre_cutoff_body`) explaining current Pioneer access and prompting the athlete to track at least 1 workout before `2027-01-31` to keep Pioneer status permanently when temporary 0-workout pre-cutoff Pioneer is active, while preserving `pioneer_thank_you_body` unchanged once permanent.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-085.3`/`.4`/`.6`/`.8` (`ATT-10826`) and adds `REQ-SET-085.12`–`.13` (`ATT-10841`) targeting `ProFeatureManager.kt`, `WorkoutRepository.kt`, `SupporterScreen.kt`, `SupporterComponents.kt`, `ATrainingTrackerApp.kt`, `DevicesTabbedScreen.kt`, and `res/values*/strings.xml`.
2. *Historical Origin & Commit Trace*: `ATT-51` (initial Pioneer cutoff `2026-11-30 23:59:59`), `1b2ee321` (PO extension to `2027-01-31 23:59:59`), `ATT-9858` (star prefix removal), `ATT-6291` (SQLite blank guard), `ATT-10826` (pre-cutoff 0-workout Pioneer grant).
3. *Root Reason for Existing Formulation*: `PioneerStatusBanner` unconditionally showed `pioneer_thank_you_body` (thanking users for past workouts and claiming permanent unlock), which was misleading for 0-workout pre-cutoff installs whose Pioneer status is still temporary until 1 workout is recorded.
4. *Preservation of Core Invariants*: Exact cutoff `2027-01-31 23:59:59`, irrevocable workout-backed Pioneer persistence, unchanged `pioneer_thank_you_body` for permanent Pioneers, `BRONZE..DIAMOND > PIONEER > FREE` precedence, `OPEN_SOURCE` flavor behavior, `FORCE_FREE` debug override, and `getEarliestWorkoutYear()` remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a fresh release install (`0` workouts) and current UTC time `<= 2027-01-31 23:59:59 UTC`,
• *When* the app launches and the user opens `SupporterScreen` or pairs external sensors,
• *Then* `effectiveTier` is `SupporterTier.PIONEER` without flashing `FREE`, `isPioneerActive` is `true`, `hydratedIsPermanentPioneer` resolves to `false` without flashing `pioneer_thank_you_body`, `PioneerStatusBanner` shows plain `"Pioneer"` with `pioneer_pre_cutoff_body` (track >= 1 workout before `2027-01-31`), unlimited sensors can be paired, no `"30 Tage kostenlos"` trial badges appear, and `settingsDataStore.isPioneerEarlyAdopter` remains `false`.
• *Given* that same install after recording or finishing 1 workout before `2027-01-31 23:59:59 UTC`,
• *When* Pioneer eligibility is evaluated,
• *Then* `settingsDataStore.isPioneerEarlyAdopter` is permanently persisted as `true` and `pioneerSinceYear` reflects the workout year.
• *Given* a release install with `0` workouts (never persisted `isPioneerEarlyAdopter`) and current UTC time `> 2027-01-31 23:59:59 UTC`,
• *When* Pro status is evaluated with no active Play subscription,
• *Then* `effectiveTier` is `SupporterTier.FREE`, `isPioneerActive` is `false`, and Free Core external-sensor limits (`MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`) apply.
• *Given* a debug build with `SupporterTierOverride.FORCE_FREE` before `2027-01-31 23:59:59 UTC`,
• *When* `effectiveTier` and `isPioneerActive` are evaluated,
• *Then* `FORCE_FREE` overrides pre-cutoff Pioneer mode to `SupporterTier.FREE` and `isPioneerActive == false`.

**Invariants**: Pioneer status cannot be revoked by app updates or database re-indexes; existing workouts remain unmodified.

### REQ-SET-086: Five-Tier Google Play Supporter Subscriptions (REQ-MON-004) [Verified]
- **Tests**: `TST-SET-086`, `TST-LOC-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SupporterScreen.kt`, `SupporterComponents.kt`, `SupporterTier.kt`, `SupporterOfferSelector.kt`, `SupporterPurchaseProcessor.kt`, `SupporterBillingClient.kt`, `ProFeatureManager.kt`, `MainActivityWithNavigation.kt`, `AppNavigationDrawer.kt`, `docs/store_presence/*.md`, `docs/guide/en/09-export-cloud-sync.md`, `docs/guide/de/09-export-cloud-sync.md`
- **Rationale**: Offer transparent, flexible "Pay what you want" subscription tiers capped at max 100 € / year, anchored on the recommended Silver standard (`25 € / year`) with a transparent 30-day free trial on eligible yearly plans, complete Google Play Billing `9.1.0` purchase verification, and strictly factual current-version Free Core disclosures without promising future permanence (`ATT-9637`, `ATT-6291`, `ATT-10564`).
- **Description**:
  1. *Subscription Product, 5 Base Plans & Silver-First Fair Anchoring (`REQ-SET-086.1`)*: The system SHALL integrate Google Play Billing (`com.android.billingclient:billing-ktx:9.1.0`) with active Play Console subscription product ID **`att_suppoerter_sub`** (`ATT-5374`, `ATT-6291`) across 5 unchanged base plans presented on `SupporterScreen` in exact Silver-first order (`ATT-9637`: `1. silver-yearly` `25 € / year` Recommended — Pro Supporter, `2. gold-yearly` `50 € / year` — Pro+ Supporter, `3. diamond-yearly` `100 € / year` — Diamond Sponsor, `4. bronze-yearly` `10 € / year` — Bronze Supporter, `5. bronze-monthly` `2 € / month` — Bronze Supporter).
  2. *Retirement of Hardware Voting (`REQ-SET-086.2`)*: `SupporterScreen` SHALL NOT display hardware device voting options or make device acquisition promises, focusing communication strictly on independent open-source sustainability.
  3. *Navigation & Drawer Presence (`REQ-SET-086.3`)*: The Navigation Drawer SHALL display the active Supporter/Pioneer tier badge in `DrawerHeader` and provide a dedicated "Supporter / Pro" navigation destination.
  4. *Unified Option A Card Layout, Mutually Exclusive Primary Recommendation Highlight & Button Wrap Prevention (`REQ-SET-086.4`)*: `SupporterPlanCard` (`SupporterComponents.kt`, `16.dp` internal padding) SHALL render a top header `Row` placing the tier emblem (`30.dp`) inline with the bold plan title (`maxLines = 2`, `weight(1f)`), a full-width `FlowRow` below the header for optional single-line badges (`"Empfehlung"` / `"Recommended"`, `"Passend zu deinem Fuhrpark"` / `"Matches your garage"`, `"30 days free"` / `"30 Tage kostenlos"`), a 2-column bottom `Row` pairing `[Price / Trial Renewal + Persona Subtitle (weight(1f))]` with a single-line non-wrapping action button (`maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis`, high-contrast Light/Dark/AMOLED `CURRENT_TIER` legibility), and mutually exclusive primary recommendation highlighting (promoting the Fuhrpark-matched card when `qualifiedLeague == GOLD && effectiveTier.rank < GOLD` or `DIAMOND && effectiveTier.rank < DIAMOND` while suppressing Silver's default highlight, and preserving Silver's default highlight otherwise for Free/Pioneer/Bronze athletes with `GarageLeagueDetector.queryGarageStats()` unchanged).
  5. *Appreciative Wording, Factual Free Core Sensor Scope & 9-Locale Parity (`REQ-SET-086.5`)*: `supporter_screen_subtitle`, `supporter_active_tier_thank_you`, `supporter_core_invariant_title`, and `supporter_core_invariant_body` SHALL express honest appreciation without developer jargon (*"Invariant"*), decorative emojis (`ATT-5400`), or marketing buzzwords (*"15+ Jahre"*, *"Indie"*, *"unabhängiges Fitnesstracking"*, `ATT-5659`), while `supporter_core_invariant_body` across all 9 locales (`values*/strings.xml`), all 9 Play Store listings (`docs/store_presence/*.md`), and the online User Guide (`docs/guide/{en,de}/09-export-cloud-sync.md`) describe the current version factually (*"are 100% free and ad-free"* / *"sind 100% kostenlos und werbefrei"*)—covering workout recording, maps, **all smartphone sensors (GPS, ATT-Fused, barometer)**, **1 external sensor (BLE/ANT+)**, and offline GPX/TCX/FIT export with zero permanent promises (`forever` / `dauerhaft` / locale equivalents)—and state that Supporter unlocks unlimited external sensors and funds ongoing development (leaving `pioneer_thank_you_body` and `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1` unchanged).
  6. *30-Day Free Trial Offer Selection, Base-Plan Fallback & Ineligibility Suppression (`REQ-SET-086.6`)*: `SupporterOfferSelector.selectPreferredOffer(...)` and `SupporterBillingClient` SHALL query `ProductDetails.subscriptionOfferDetails` for `att_suppoerter_sub` and prefer the trial `offerToken` (tie-breaking on `offerId == "free-trial-30d"`) strictly when `!effectiveTier.isPro && !isPioneer` (with fail-closed Frame-0 `isPioneerState ?: true`) AND `plan.isYearly` AND an offer's first `PricingPhase` has `priceAmountMicros == 0L`, `billingPeriod in {"P30D", "P1M"}`, and `billingCycleCount == 1` followed by a paid recurring renewal phase, while rejecting multi-cycle free offers (`billingCycleCount > 1`), paid intro discounts, and all-zero offers, and suppressing all free-trial badges/copy (`hasEligibleFreeTrial = false`, preferring `offerId == null` base plan) whenever the athlete is Pro, Pioneer (or unhydrated `null`), selects `bronze-monthly`, or receives no eligible trial offer.
  7. *Focused Vertical Hierarchy & Removal of Duplicate Trophy Vault Card (`REQ-SET-086.7`)*: `SupporterScreen` SHALL omit any Trophy Vault / Sporting Journey banner card (`SupporterSportingJourneyCard`, keeping Trophy Vault reachable exclusively from `TrackingTabsScreen.kt`) and render `SupporterCorePromiseCard` (`RoundedCornerShape(12.dp)`, `16.dp` padding) directly above the *"Pay what you want"* heading and 5 `SupporterPlanCard`s.
  8. *Unified Inline Top-Header Icon Layout on Status Banners & Redundant Star Removal (`REQ-SET-086.8`)*: `PioneerStatusBanner` and `ActiveTierBanner` (`SupporterComponents.kt`, `16.dp` padding) SHALL use the unified Option A inline top-header `[28.dp Emblem + Bold Title]` `Row` with full-width thank-you body copy underneath matching `SupporterCorePromiseCard` and all 5 `SupporterPlanCard`s, while `pioneer_badge_label` and `pioneer_badge_label_with_year` omit the redundant literal `"★ "` prefix across all 9 `values*/strings.xml` locales.
  9. *Live Purchase Verification, 3-Day Acknowledgment, Non-Prorated Same-Subscription Switching, Cold-Start Cache & Startup Restoration (`REQ-SET-086.9`)*: `SupporterBillingClient` and `SupporterPurchaseProcessor` SHALL grant Pro entitlement and schedule once-per-token `acknowledgePurchase` (`inFlightAckTokens` + `acknowledgedTokens`) strictly for `Purchase.PurchaseState.PURCHASED` records matching `att_suppoerter_sub` with non-blank `purchaseToken` and `!isSuspended` (never unlocking or acknowledging `PENDING`/`isSuspended`), tagging `setObfuscatedProfileId("plan:<basePlanId>")` and persisting `{purchaseToken, basePlanId, tier, hadPlayPurchase, obfuscatedAccountId}` in private `"supporter_billing_cache"` for deterministic cold-start/migration resolution, handling all launch outcomes in-app (attaching `SubscriptionUpdateParams` + `SubscriptionProductReplacementParams` with `ReplacementMode.WITHOUT_PRORATION` — never `WITH_TIME_PRORATION` — when switching active `basePlanId` within `att_suppoerter_sub`, clearing `pendingLaunchedBasePlanId` on cancel/error/consumption, never falling back to browser URLs), draining single-flight `refreshPurchases()` silently on `MainActivityWithNavigation.onResume()` and `SupporterScreen` without clearing cached entitlements on offline/transient billing errors, mapping sibling Bronze plans via `activeBasePlanId`, and surfacing 9-locale `SnackbarHost` billing feedback (`strings_monetization.xml`).
  10. *Paired Non-PII Per-Install Obfuscated Account & Profile Identifiers (`REQ-SET-086.10`)*: Whenever Google Play Billing checkout attaches an `obfuscatedProfileId` (`"plan:<basePlanId>"`), the billing adapter SHALL also attach a non-blank, non-PII, per-installation persisted `obfuscatedAccountId` (random UUID v4, at most `64` characters, generated once and persisted off the main thread in private billing storage, distinct from any static cross-user constant) while continuing to decode `purchase.accountIdentifiers?.obfuscatedProfileId` independently of `obfuscatedAccountId` so reinstall or app-data-clear restorations still resolve the exact paid `SupporterTier` and `basePlanId`.
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-086.9` (`TST-SET-086.11`, `TST-BLD-004.3`) for `ATT-10823` (building on `ATT-5659`, `ATT-9637`, `ATT-9808`, `ATT-9858`, `ATT-6291`, `ATT-10018`, `ATT-10564`, `ATT-10684`). Targets `SupporterPurchaseProcessor.kt`, `SupporterBillingClient.kt`, `SupporterPurchaseProcessorTest.kt`, and `SupporterBillingClientTest.kt`.
2. *Historical Origin & Commit Trace*: `ATT-51` (initial supporter model), `a8055680` (`ATT-5659`), `8438cfc1` (`ATT-9637`), `f69af8ed` (`ATT-9808`), `2e1c755a` (`ATT-9858`), `e7604e49` (`ATT-6291` live Play Billing & `"plan:<basePlanId>"` `obfuscatedProfileId`), `4ea59f0b` (`ATT-10212`), `699c4c2e` (`ATT-10384`), `ATT-10564`, `b10dcb1b` (`ATT-10684` paired `obfuscatedAccountId`), and Beta Systemtest `ATT-10057` (`code=5` `DEVELOPER_ERROR` on `WITH_TIME_PRORATION`).
3. *Root Reason for Existing Formulation*: `ATT-6291` specified `WITH_TIME_PRORATION` assuming cross-subscription proration, whereas all 5 Supporter base plans live inside the single subscription product `att_suppoerter_sub` where Google Play Billing rejects `WITH_TIME_PRORATION` with `DEVELOPER_ERROR` (`code=5`) and permits `WITHOUT_PRORATION` (`3`) or `CHARGE_FULL_PRICE`.
4. *Preservation of Core Invariants*: `"plan:<basePlanId>"` prefix (`PROFILE_ID_PREFIX = "plan:"`), paired non-PII per-install `obfuscatedAccountId`, all 5 base plan IDs/prices under `att_suppoerter_sub`, Silver-first order (`REQ-SET-086.1`), 30-day free trial gating (`REQ-SET-086.6`), Trophy Vault omission (`REQ-SET-086.7`), Option A inline card geometry (`REQ-SET-086.8`), Fuhrpark exclusivity (`REQ-SET-086.4`), factual Free Core copy (`REQ-SET-086.5`), 3-day acknowledgment dedup, same-plan guard, offline cached-tier protection, lazy `SettingsDataStore`, and `isOpenSourceBuild` no-op (`REQ-SET-151.4`) remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete navigating to `SupporterScreen`, reading the Google Play Store listing (`docs/store_presence/*.md`), or reading Chapter 9 of the User Guide (`docs/guide/{en,de}/09-export-cloud-sync.md`),
• *When* inspecting the Free Core description across all 9 locales,
• *Then* `supporter_core_invariant_body`, Play Store Free Core bullets, and User Guide §9.1 state factually in the present tense (*"are 100% free and ad-free"* / *"sind 100% kostenlos und werbefrei"*) that core workout recording, maps, all smartphone sensors (`GPS`, `ATT-Fused`, barometer), `1` external sensor (`BLE/ANT+`), and offline GPX/TCX/FIT export are 100% free and ad-free with zero permanent promises (`forever`, `dauerhaft`, `pour toujours`, `siempre`, `per sempre`, `na zawsze`, `para sempre`, `voor altijd`, `今後もずっと`), while Supporter unlocks unlimited external sensors and funds ongoing development and `pioneer_thank_you_body` remains untouched.
• *Given* an athlete navigating to `SupporterScreen` in Light, Dark, or AMOLED mode across any of the 9 locales (including `de-rDE-w360dp` and `pl` at `130%` font scale),
• *When* the screen renders,
• *Then* `PioneerStatusBanner` (omitting literal `"★ "`), `ActiveTierBanner`, `SupporterCorePromiseCard` (strictly above *"Pay what you want"*), and all 5 Silver-first `SupporterPlanCard`s SHALL share the unified Option A inline top-header `[Icon + Title]` left spine with full-width content/2-column price+CTA rows underneath, zero mid-word wrapping, zero Trophy Vault card, and single-line action buttons.
• *Given* a Free, Pioneer, or Bronze athlete on `SupporterScreen` whose garage qualifies for `GarageLeague.GOLD` or `GarageLeague.DIAMOND` (or a Silver/Gold athlete qualifying for a higher league),
• *When* the 5 plan cards render,
• *Then* strictly the single Fuhrpark-matched plan card renders with the full primary recommendation highlight (`1.5.dp primary` border, `primaryContainer @ 0.4f` tint, primary *Matches your garage* / *Passend zu deinem Fuhrpark* badge) and Silver's default `Recommended` / `Empfehlung` badge and highlight are suppressed; when `qualifiedLeague == NONE` (or user is already at/above the matched league), Silver retains its default primary `Recommended` highlight for Free/Pioneer/Bronze users.
• *Given* a Free non-Pioneer user and Play Billing `subscriptionOfferDetails` for `att_suppoerter_sub` exposing a 0-price `P30D`/`P1M` trial phase on yearly plans,
• *When* viewing `SupporterScreen` and tapping a yearly plan CTA,
• *Then* eligible yearly cards show the 30-day free trial badge and post-trial annual renewal price across all 9 locales and launch `BillingClient.launchBillingFlow` with the trial `offerToken`, a persisted non-PII per-install `obfuscatedAccountId` (`<= 64` chars), and `obfuscatedProfileId = "plan:<basePlanId>"`; for Pro, Pioneer, monthly, or ineligible/no-offer states, zero trial UI is shown.
• *Given* a completed sandbox purchase is restored after `pm clear` or reinstall on a fresh install with a newly generated `obfuscatedAccountId`,
• *When* `SupporterPurchaseProcessor` reads `purchase.accountIdentifiers?.obfuscatedProfileId`,
• *Then* the exact paid `SupporterTier` (`SILVER`, `GOLD`, `DIAMOND`, `BRONZE`) and `basePlanId` unlock automatically regardless of `obfuscatedAccountId`.
• *Given* Play Billing delivers an unacknowledged `PURCHASED` record for `att_suppoerter_sub` (new purchase, same-subscription `WITHOUT_PRORATION` upgrade/downgrade via `SubscriptionUpdateParams` + `SubscriptionProductReplacementParams`, or startup `refreshPurchases()` restoration),
• *When* `SupporterBillingClient` processes the purchase,
• *Then* `acknowledgePurchase` is called once, `SettingsDataStore.supporterTier` persists the resolved `SupporterTier`, and `SupporterScreen` shows localized activation feedback; `PENDING`/`isSuspended` purchases never unlock Pro or acknowledge, and offline/`BILLING_UNAVAILABLE` errors preserve cached entitlements.

**Invariants**: All 5 base plan SKUs/prices preserved under `att_suppoerter_sub`; `obfuscatedProfileId` (`"plan:<basePlanId>"`) is never passed without a paired non-PII per-install `obfuscatedAccountId` (`<= 64` chars, persisted across calls, non-static across installs); reinstall restore decodes `obfuscatedProfileId` independently of `obfuscatedAccountId`; fail-closed trial suppression; offline entitlement safety (never clear cached tier on Play error); `PENDING`/`isSuspended` never unlock Pro; zero `Activity` leak; action buttons never wrap text across multiple lines.

### REQ-SET-087: Debug Supporter Tier Override & Pro Feature Manager Architecture (REQ-MON-005) [Verified]
- **Tests**: `TST-SET-087`, `TST-LOC-001`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit / Review
- **Implementation**: `ProFeatureManager.kt`, `DeveloperMenuScreen.kt`, `AppNavigationDrawer.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `AdvancedTuningScreen.kt`, `SettingsDataStore.kt`
- **Rationale**: Provide deterministic local and UI testing capabilities without requiring live Play Billing credentials, while maintaining strict release-build security invariants.
- **Description**:
  1. *Unified ProFeatureManager (`REQ-SET-087.1`)*: `ProFeatureManager` SHALL compute effective Pro status via priority order: Debug Tier Override (debug builds only) > Lifetime Pioneer Status > Active Google Play Subscription.
  2. *Unified ProFeatureManager (`REQ-SET-087.2`)*: `isProActive()` SHALL return `true` if any tier $\ge$ `BRONZE` or `isPioneerEarlyAdopter == true`.
  3. *Debug Developer Menu & Supporter Tier Override (`REQ-SET-087.3`)*: The system SHALL provide a dedicated `DeveloperMenuScreen` accessible via `R.id.drawer_developer_menu` inside the *Settings* drawer group (`R.string.drawer__settings`) directly below Expert Settings (`R.id.drawer_advanced_tuning`), strictly displayed and accessible in debug builds only.
  4. *Debug Developer Menu & Supporter Tier Override (`REQ-SET-087.4`)*: `DeveloperMenuScreen` SHALL host the Supporter Tier Override selector (`[NONE, PIONEER, BRONZE, SILVER, GOLD, DIAMOND]`), Jubilee Celebration dialog preview, and N+1 Garage upgrade previews / flag reset.
  5. *Debug Developer Menu & Supporter Tier Override (`REQ-SET-087.5`)*: `AdvancedTuningScreen` SHALL NOT display developer or supporter tier overrides.
  6. *Debug Developer Menu & Supporter Tier Override (`REQ-SET-087.6`)*: In release builds, the Developer Menu drawer entry, screen route, and override mechanisms SHALL be completely omitted or inert, preventing unauthorized tier escalation.
**Acceptance Criteria (Given-When-Then)**:
• *Given* a debug build of the app,
• *When* the user opens the Navigation Drawer and expands *Settings*,
• *Then* `Developer Menu` is displayed directly below `Expert Settings`, and selecting it opens `DeveloperMenuScreen` containing the Supporter Tier Override, Jubilee Celebration preview, and Garage Detector previews.
• *Given* a release build,
• *When* inspected,
• *Then* the Developer Menu drawer entry and debug overrides are completely absent.

**Invariants**: Release builds must never permit arbitrary tier override; ProFeatureManager resolution must be thread-safe.

### REQ-SET-088: Supporter N+1 Garage Detector & Upgrade Prompts (REQ-MON-006) [Verified]
- **Tests**: `TST-SET-088`, `TST-LOC-001`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `GarageLeagueDetector.kt`, `GarageUpgradeNudgeDialog.kt`, `GarageLeagueDetector.kt`, `GarageUpgradeNudgeDialog.kt`, `TrainingApplication.java`, `StravaHelper.kt`, `StravaEquipmentSynchronizeThread.java`, `StravaDataPurgeManager.kt`, `EquipmentViewModel.kt`, `DeviceListViewModel.kt`, `SettingsDataStore.kt`, `SupporterDebugSection.kt`
- **Rationale**: Athlete equipment expansion reflects escalating engagement. When an athlete adds bikes, shoes, or pairs additional sensors reaching enthusiast ("Gold") or world-class ("Diamond") scale, the system detects their qualified garage league and presents a humorous, non-blocking "N+1 Cyclist Garage" dialog inviting an upgrade to Gold Pro-Supporter (50 € / year) or Diamond Sponsor (100 € / year) with the matching plan pre-selected, while preventing repeated prompt spam and honoring tier monotonicity.
- **Description**:
  1. *Garage League Qualification Thresholds (`REQ-SET-088.1`)*: The system SHALL classify athlete equipment and sensors into two garage leagues: **Diamond League**: $\ge 4$ bikes OR $\ge 8$ remote sensors (paired or registered in `Devices.db`) OR $\ge 2$ power meters (`DeviceType.BIKE_POWER`) OR (Gold hardware qualification + active Strava Pro subscription: `summit == true || premium == true`); **Gold League**: $\ge 3$ bikes OR $\ge 4$ running shoes OR $\ge 5$ remote sensors OR $\ge 1$ power meter (`DeviceType.BIKE_POWER`) OR active Strava Pro subscription (`summit == true || premium == true`).
  2. *Garage League Qualification Thresholds (`REQ-SET-088.2`)*: Diamond League evaluation SHALL strictly take precedence over Gold League evaluation.
  3. *Garage League Qualification Thresholds (`REQ-SET-088.3`)*: Strava subscriber status SHALL be ingested via `StravaHelper.storeJSONData` and `StravaEquipmentSynchronizeThread.fillDbFromJsonObject` (`summit || premium`), persisted in SharedPreferences via `TrainingApplication.setStravaSubscriber` (with `cSharedPreferences != null` guards per Rule 75), and unconditionally cleared on disconnect/purge via `TrainingApplication.deleteStravaToken` and `StravaDataPurgeManager.executeLocalDataPurge`.
  4. *Tier Monotonicity Gating (`REQ-SET-088.4`)*: `GarageLeagueDetector` SHALL compare the qualified garage league against the athlete's current effective `SupporterTier` and only prompt upward tiers.
  5. *Tier Monotonicity Gating (`REQ-SET-088.5`)*: Diamond League prompt SHALL only trigger if effective tier is `< SupporterTier.DIAMOND`.
  6. *Tier Monotonicity Gating (`REQ-SET-088.6`)*: Gold League prompt SHALL only trigger if effective tier is `< SupporterTier.GOLD`.
  7. *Tier Monotonicity Gating (`REQ-SET-088.7`)*: If the current effective tier is already $\ge$ the qualified league tier, no upgrade prompt SHALL be triggered.
  8. *Event-Driven Post-Save Evaluation (`REQ-SET-088.8`)*: The evaluation SHALL execute asynchronously in the background immediately following: saving a newly added bike or running shoe in equipment management (`EquipmentViewModel.saveEquipment()`); Pairing an additional sensor or completing device swap-and-pair (`DeviceListViewModel.onPairedChanged()` / `executeSwapAndPair()`).
  9. *Event-Driven Post-Save Evaluation (`REQ-SET-088.9`)*: Evaluation and dialog triggering SHALL NOT block SQLite persistence, UI responsiveness, or sensor connection lifecycles.
  10. *Non-Spam Persistence (`REQ-SET-088.10`)*: `SettingsDataStore` SHALL persist boolean flags `hasShownGoldGarageNudge` and `hasShownDiamondGarageNudge`.
  11. *Non-Spam Persistence (`REQ-SET-088.11`)*: The upgrade prompt for each league SHALL be displayed at most once across the lifetime of the application.
  12. *Non-Spam Persistence (`REQ-SET-088.12`)*: Showing or dismissing the dialog SHALL set the respective league flag to `true`.
  13. *Humorous N+1 Dialog & Pre-Selected Navigation (`REQ-SET-088.13`)*: When qualified, `GarageDetectorDialog` SHALL render a Material 3 dialog presenting dynamic gear counts (bikes, shoes, sensors, power meters) and good-humored cyclist/runner copy without decorative inline Unicode emojis (relying on the dialog's vector header icon).
  14. *Humorous N+1 Dialog & Pre-Selected Navigation (`REQ-SET-088.14`)*: When qualified as an active Strava subscriber (`isStravaSubscriber == true`), `GarageUpgradeNudgeDialog` SHALL present tailored dialog copy referencing their Strava Pro status (`garage_detector_dialog_message_gold_strava`, `garage_detector_dialog_message_diamond_strava`) across all 9 languages without inline Unicode emojis and strictly preserving 5 positional specifiers (`%1$d`..`%5$s`).
  15. *Humorous N+1 Dialog & Pre-Selected Navigation (`REQ-SET-088.15`)*: The dialog SHALL offer a 1-tap upgrade action navigating to `SupporterScreen` (`NavRoutes.SUPPORTER`) with the recommended plan pre-selected (`gold-yearly` for Gold League, `diamond-yearly` for Diamond League), and a secondary "Später / Weiter zum Training" dismiss action.
  16. *Diagnostic Debug Preview Triggers (`REQ-SET-088.16`)*: `SupporterDebugSection` SHALL expose 1-tap test preview buttons for Gold and Diamond N+1 garage dialogs, and a reset button clearing both nudge flags in DataStore, strictly gated to debug builds.
  17. *Rule 73 Stacked Action Button Ergonomics (`REQ-SET-088.17`)*: In `GarageUpgradeNudgeDialog.kt`, action controls SHALL follow the Rule 73 stacked button layout for `AppModalBottomSheet`.
  18. *Rule 73 Stacked Action Button Ergonomics (`REQ-SET-088.18`)*: The primary upgrade CTA (*'Upgrade auf Gold Pro / Diamond Sponsor'*) SHALL be rendered as a full-width primary button at the bottom of the sheet content column, leaving only a single full-width dismiss action (*'Später / Weiter zum Training'*) in `actions`, eliminating horizontal button crowding and broken 2–3 line word wrapping across all 9 locales (Rule 73, ATT-5468).
**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete on Free or Silver tier with 2 bikes,
• *When* a 3rd bike is added and saved in Equipment Management,
• *Then* `hasShownGoldGarageNudge` is false, Gold League is detected, and `GarageDetectorDialog` is triggered with the Gold Pro-Supporter upgrade path.
• *Given* an athlete on Gold tier with 3 bikes and 7 sensors,
• *When* an 8th sensor is paired,
• *Then* Diamond League is detected, and `GarageDetectorDialog` is triggered with the Diamond Sponsor upgrade path pre-selected.
• *Given* an athlete on Free or Silver tier with 0 bikes and 0 sensors connected to Strava with an active subscription (`summit == true || premium == true`),
• *When* garage league evaluation runs,
• *Then* Gold League is detected and `GarageUpgradeNudgeDialog` displays `garage_detector_dialog_message_gold_strava`.
• *Given* an athlete with Gold hardware (e.g. 3 bikes) and an active Strava Pro subscription,
• *When* garage league evaluation runs,
• *Then* Diamond League is detected and `GarageUpgradeNudgeDialog` displays `garage_detector_dialog_message_diamond_strava`.
• *Given* an athlete who has already dismissed the Gold League dialog (`hasShownGoldGarageNudge == true`),
• *When* an additional bike is added,
• *Then* the Gold upgrade dialog is NOT re-triggered.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-088` (`REQ-SET-088.1`, `REQ-SET-088.5`), targeting `TrainingApplication.java`, `StravaHelper.kt`, `StravaEquipmentSynchronizeThread.java`, `StravaDataPurgeManager.kt`, `GarageLeagueDetector.kt`, `GarageUpgradeNudgeDialog.kt`, and `strings.xml` across all 9 locales.
2. *Historical Origin & Commit Trace*: Sprint 2026-45.1 (`ATT-5299`, initial detector), Sprint 2026-45.3 (`ATT-5400`, zero-emoji copy), Sprint 2026-45.6 (`ATT-5468`, Rule 73 stacked buttons), Sprint 2026-45.9 (`ATT-5570`).
3. *Root Reason for Existing Formulation*: In ATT-5299, qualification relied solely on local hardware counts because Strava account subscription telemetry had not yet been ingested into application preferences.
4. *Preservation of Core Invariants*: Rule 75 SharedPreferences null-safety (`cSharedPreferences != null`); complete data purge hygiene (`executeLocalDataPurge` resets subscriber state); tier monotonicity (`< SupporterTier.DIAMOND`, `< SupporterTier.GOLD`); once-in-a-lifetime non-spam persistence (`hasShownGoldGarageNudge`, `hasShownDiamondGarageNudge`); Rule 73 stacked action buttons; zero-emoji localization parity across all 9 languages.

**Invariants**: Equipment and sensor persistence complete before dialog triggering; each league level nudges at most once; tier monotonicity is strictly preserved; release builds compile out debug preview controls.

### REQ-SET-115: Supporter Tier Self-Selection Anchoring, 30-Day Free Trial UI, Garage-Match Badge & Post-Onboarding Engagement-Gated Garage Nudges (`ATT-8108`, `ATT-9637`) [Verified]
- **Tests**: `TST-SET-117`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `GarageLeagueDetector.kt`, `SettingsDataStore.kt`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `DevicesTabbedScreen.kt`, `SwapOrUpgradeDialog.kt`, `KeepExternalSensorBottomSheet.kt`, `SupporterTier.kt`, `SupporterOfferSelector.kt`, `SupporterBillingClient.kt`, `SupporterScreen.kt`, `SupporterComponents.kt`, `SupporterDebugSection.kt`, `res/values*/strings_monetization.xml`
- **Rationale**: Premature Day-0 N+1 garage nudges burn permanent single-shot suppression flags before the athlete completes a workout, while unframed lowest-first Supporter cards and immediate Day-1 paywalls anchor athletes on `10 €` Bronze and depress multi-sensor trial conversion (`ATT-8108`, `ATT-9637`, Epic `ATT-355`, amending `REQ-SET-088.3`, `REQ-SET-088.4` and extending `REQ-SET-086`, `REQ-UI-501`).
- **Description**:
  1. *Warm-Engagement Workout Gate & Bounded Seasonal Cooldown (`REQ-SET-115.1`)*: `GarageNudgeEvaluator.shouldTriggerNudge(...)` and `GarageLeagueDetector.evaluateNudge()` SHALL require `finishedWorkoutCount >= MIN_FINISHED_WORKOUTS_FOR_NUDGE` (`8` finished workouts via `WorkoutSummariesDatabaseManager.getFinishedWorkoutCount()`) before triggering any Gold or Diamond `GarageUpgradeNudgeDialog`.
  2. *Warm-Engagement Workout Gate & Bounded Seasonal Cooldown (`REQ-SET-115.2`)*: Pairing sensors (`DeviceListViewModel`) or adding equipment (`EquipmentViewModel`) with `< 8` finished workouts SHALL NOT consume nudge quota or mutate cooldown persistence.
  3. *Warm-Engagement Workout Gate & Bounded Seasonal Cooldown (`REQ-SET-115.3`)*: Permanent single-shot boolean suppression (`hasShownGoldGarageNudge`, `hasShownDiamondGarageNudge`) SHALL be replaced with bounded seasonal cooldown state in `SettingsDataStore` (`lastGoldNudgeTimestampMs`, `goldNudgeCount`, `lastGoldNudgeWorkoutCount`, plus analogous Diamond keys; `MAX_NUDGES_PER_LEAGUE = 3`, allowing 1 initial nudge + up to 2 follow-up reminders).
  4. *Warm-Engagement Workout Gate & Bounded Seasonal Cooldown (`REQ-SET-115.4`)*: Follow-up reminders for an un-upgraded league SHALL trigger only when **both** `(nowMs - lastNudgeTimestampMs) >= 180 days` **and** `(finishedWorkoutCount - lastNudgeWorkoutCount) >= 25` additional finished workouts have elapsed.
  5. *Warm-Engagement Workout Gate & Bounded Seasonal Cooldown (`REQ-SET-115.5`)*: Legacy users with `hasShownGoldGarageNudge == true` or `hasShownDiamondGarageNudge == true` and zero new count keys SHALL migrate safely with `nudgeCount >= 1` and cooldown anchored so no immediate re-nudge fires before `180 days` AND `25` additional workouts.
  6. *Warm-Engagement Workout Gate & Bounded Seasonal Cooldown (`REQ-SET-115.6`)*: `SensorQuotaReconciliationManager` (`MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`) free-tier external-sensor quota enforcement and swap/downgrade dialogs SHALL remain untouched and truthful regardless of finished workout count.
  7. *Warm-Engagement Workout Gate & Bounded Seasonal Cooldown (`REQ-SET-115.7`)*: The `SupporterDebugSection` reset action (`SettingsDataStore.resetGarageNudgeFlags()`, available in debug builds only) SHALL clear both legacy flags and all new cooldown timestamps, nudge counts, and workout-count baselines.
  8. *Post-Workout Nudge Evaluation & Jubilee Priority Arbitration (`REQ-SET-115.8`)*: Upon `TrackerService.TRACKING_FINISHED_INTENT` completion in `MainActivityWithNavigation.mTrackingStoppedReceiver` / `ATrainingTrackerApp`, the system SHALL asynchronously evaluate `GarageLeagueDetector.evaluateNudge()` so Day-0-paired athletes are nudged cleanly upon crossing `finishedWorkoutCount >= 8`.
  9. *Post-Workout Nudge Evaluation & Jubilee Priority Arbitration (`REQ-SET-115.9`)*: Post-workout garage nudge presentation SHALL strictly yield to and remain suppressed whenever `FirstJubileeCelebrationDialog` (`firstJubileeCelebrationState != null`, `REQ-REV-003`) or `SensorQuotaReconciliationManager` (`keepExternalSensorEvent != null`, `REQ-SET-084.5`) is scheduled or active in that session.
  10. *Silver-First Supporter Tier Self-Selection Subtitles, Garage-Match Badge & Detekt Modularity (`REQ-SET-115.10`)*: `SupporterPlanCard` (`SupporterComponents.kt`, `SupporterScreen.kt`) SHALL present the 5 unchanged `SupporterBasePlan.PLANS` in Silver-first order (`silver-yearly`, `gold-yearly`, `diamond-yearly`, `bronze-yearly`, `bronze-monthly`, `ATT-9637`) and display a concise 1–2 line localized fairness/persona subtitle for each plan (`silver-yearly` retaining `isRecommended = true` Empfehlung/Recommended anchor above title when `effectiveTier.rank < SILVER.rank`) without modifying Google Play SKUs or prices (`REQ-SET-086.1`).
  11. *Silver-First Supporter Tier Self-Selection Subtitles, Garage-Match Badge & Detekt Modularity (`REQ-SET-115.11`)*: When `GarageNudgeEvaluator.evaluateLeague()` qualifies `GOLD` or `DIAMOND` above the athlete's `effectiveTier`, `SupporterScreen` SHALL highlight the matching `gold-yearly` or `diamond-yearly` card with a subtle `"Matches your garage"` / `"Passend zu deinem Fuhrpark"` badge (`supporter_garage_match_badge`).
  12. *Silver-First Supporter Tier Self-Selection Subtitles, Garage-Match Badge & Detekt Modularity (`REQ-SET-115.12`)*: `SupporterPlanCard` SHALL extract cohesive helper subcomposables to resolve the `Detekt` `LongMethod` suppression (`app/detekt-baseline.xml`) while strictly enforcing `Rule 38` (`maxLines = 1, softWrap = false` on plan action buttons) and `Rule 73` (stacked full-width buttons in `GarageUpgradeNudgeDialog` and `SwapOrUpgradeDialog`).
  13. *9-Locale Localization Parity, Zero-Emoji Hygiene & Rule 8.5 Visual Compose Verification (`REQ-SET-115.13`)*: All 5 persona subtitle strings, `supporter_garage_match_badge`, and the 3 free-trial strings (`supporter_free_trial_badge`, `supporter_trial_renewal_subtitle`, `supporter_trial_dialog_hint`, `ATT-9637`) SHALL be partitioned into `res/values*/strings_monetization.xml` across all 9 locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with zero decorative inline Unicode emojis (`ATT-5400`), zero defensive buzzwords (`ATT-5659`), and matching positional format specifiers (`%1$s`).
  14. *9-Locale Localization Parity, Zero-Emoji Hygiene & Rule 8.5 Visual Compose Verification (`REQ-SET-115.14`)*: Stage 4 SHALL render Robolectric Compose PNG screenshots (`en` + `de` at `360.dp`, Light & Dark) of `SupporterPlanCard` states (Silver-first order, eligible 30-day free trial badge & renewal subtitle, suppressed ineligible/Pro state, persona subtitles, Gold/Diamond Garage-Match badge) and verify them via `read_file` against the 4-point visual checklist (`Rule 8.5`).
  15. *Transparent 30-Day Free Trial Card Presentation & Sensor-Quota Dialog Hints (`REQ-SET-115.15`)*: When `SupporterOfferSelector` resolves `hasEligibleFreeTrial == true` on a yearly plan for a Free non-Pioneer user (fail-closed `isPioneerState ?: true` per `Rule 82`), `SupporterPlanCard` SHALL display `supporter_free_trial_badge` inside a `FlowRow` header badge group above the title and display `supporter_trial_renewal_subtitle` (`softWrap = true`, no `maxLines = 1` truncation) formatted with the unified `displayPrice = resolvedOffer?.formattedRenewalPrice ?: plan.priceFormatted` (identical price authority used for non-trial price display) before the persona subtitle.
  16. *Transparent 30-Day Free Trial Card Presentation & Sensor-Quota Dialog Hints (`REQ-SET-115.16`)*: `SwapOrUpgradeDialog` (wired in `DevicesTabbedScreen` to invoke `refreshOffers()` whenever `swapDialogEvent` becomes non-null) and `KeepExternalSensorBottomSheet` (wired in `ATrainingTrackerApp` to invoke `refreshOffers()` whenever `keepExternalSensorEvent` becomes non-null) SHALL display a subtle `supporter_trial_dialog_hint` surface strictly when `SupporterOfferSelector.hasAnyEligibleYearlyTrial(...) == true`, preserving all existing button labels and dialog copy (`SwapOrUpgradeDialogContractTest`).
**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-SET-088` (`REQ-SET-088.3`, `REQ-SET-088.4`) and extends `REQ-SET-086` (`REQ-SET-086.1/.4/.6`) and `REQ-SET-115` (`REQ-SET-115.3/.4`, adds `.5`). Targets `SupporterTier.kt`, `SupporterOfferSelector.kt`, `SupporterBillingClient.kt`, `SupporterScreen.kt`, `SupporterComponents.kt`, `SwapOrUpgradeDialog.kt`, `KeepTwoSensorsBottomSheet.kt`, `DevicesTabbedScreen.kt`, `ATrainingTrackerApp.kt`, and `res/values*/strings_monetization.xml`.
2. *Historical Origin & Commit Trace*: `de0e1d55` (`ATT-51`), `3b4e0a20` (`ATT-5299`), `30ab5df4` (`ATT-5468`), `be746cdd` (`ATT-5570`), `7d72425c` (`ATT-6286`), `ce23a85e` (`ATT-8108`).
3. *Root Reason for Existing Formulation*: `ATT-8108` introduced persona subtitles and garage-match badges on top of the legacy Bronze-first `PLANS` list prior to Google Play free-trial offer integration.
4. *Preservation of Core Invariants*: All 5 `SupporterBasePlan.PLANS` SKUs/prices (`REQ-SET-086.1`), `evaluateLeague()` thresholds & Strava Pro boost (`REQ-SET-088.1`), tier monotonicity (`REQ-SET-088.2`), `SensorQuotaReconciliationManager` (`REQ-SET-084.5`), `SwapOrUpgradeDialogContractTest` strings, `Rule 38` single-line buttons, `Rule 73` stacked dialog buttons, `ATT-5400` zero emojis, `ATT-5659` plain appreciative wording, and `REQ-REV-003` Jubilee precedence remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a new athlete on `FREE` or `BRONZE` with `< 8` finished workouts, *When* they pair a power meter or add 3 bikes, *Then* `GarageUpgradeNudgeDialog` is NOT triggered and no nudge quota or cooldown state is consumed.
• *Given* a `BRONZE` athlete with a Gold-qualified garage reaching `>= 8` finished workouts on a session without `FirstJubileeCelebrationDialog` or quota reconciliation, *When* the workout finishes, *Then* `GarageUpgradeNudgeDialog` is presented; if dismissed, it stays silent until `>= 180 days` AND `>= 25` additional finished workouts have elapsed (up to `MAX_NUDGES_PER_LEAGUE = 3`).
• *Given* a Free non-Pioneer athlete eligible for a Play Billing 30-day free trial opening `SupporterScreen` or `SwapOrUpgradeDialog`, *When* all 5 `SupporterPlanCard` items render in Silver-first order across any of the 9 locales, *Then* eligible yearly cards show the localized zero-emoji free-trial badge + post-trial annual renewal subtitle + persona subtitle without button wrapping (`Rule 38`), `SwapOrUpgradeDialog` displays the trial hint, and ineligible/Pro/Pioneer/monthly views suppress all trial messaging.

**Invariants**: 5 Play base plan IDs and prices untouched; Silver-first card ordering enforced; fail-closed trial suppression when ineligible; `SensorQuotaReconciliationManager` quota truthful; `Rule 38` & `Rule 73` enforced; zero emojis across 9 locales (`ATT-5400`); `FirstJubileeCelebrationDialog` never collides with garage nudge; `SupporterPlanCard` Detekt `LongMethod` eliminated.

### REQ-SET-150: Hydration-Gated Sensor Quota Reconciliation, Off-Main Monetization I/O, Cancellation Hygiene & Pending Billing Plan Preservation (`ATT-10212`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-150`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `SensorQuotaReconciliationManager.kt`, `ProFeatureManager.kt`, `GarageLeagueDetector.kt`, `SupporterBillingClient.kt`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `TrackingTabsScreen.kt`, `DeviceListViewModel.kt`
- **Rationale**: KW50 Code Review (`ATT-10179`, Finding `G-01` [Critical]) uncovered four monetization reliability defects: (1) cold-start quota checks firing against unhydrated `ProFeatureManager.isProActive = false` and forcibly unpairing paying Pro/Pioneer sensors on sheet dismissal; (2) `SensorQuotaReconciliationManager` launching reconciliation on `Dispatchers.Main` without `Dispatchers.IO`/error guards and unsafely casting `context as Application`; (3) `ProFeatureManager` executing Pioneer SQLite checks on `Dispatchers.Default` with swallowed `CancellationException`, and `GarageLeagueDetector` catching `Throwable`, reading unhydrated `effectiveTier.value`, and querying SQLite in `markNudgeShown()` on caller threads; (4) `SupporterBillingClient` lacking a `CoroutineExceptionHandler`, swallowing `CancellationException` via `runCatching`, and prematurely clearing `pendingLaunchedBasePlanId` on `PENDING` (causing `SupporterTier.BRONZE` fallback on untagged settlement). Direct `*DatabaseManager` usage in `ProFeatureManager` / `GarageLeagueDetector` is cross-referenced to `ATT-10139`.
- **Description**:
  1. *Hydration-Gated Cold-Start Quota Reconciliation (`REQ-SET-150.1`)*: The system SHALL gate all cold-start and resume external-sensor downgrade reconciliation checks (`SensorQuotaReconciliationManager`, `MainActivityWithNavigation`, `ATrainingTrackerApp`, `TrackingTabsScreen`, `DeviceListViewModel`) behind completed entitlement hydration (`ProFeatureManager` persisted preference loading and non-cancelled Pioneer eligibility verification on a background I/O thread), returning `false` without prompting while unhydrated and clearing any pending downgrade prompt whenever Pro or Pioneer status is active.
  2. *Off-Main Reconciliation Execution, Safe Context & Pro-Safe Confirmation/Dismissal Serialization (`REQ-SET-150.2`)*: `SensorQuotaReconciliationManager` SHALL resolve its repository via safe `Context` normalization without unsafe `Application` casts, serialize concurrent check, confirm, and dismiss operations strictly off the Main thread with a structured exception handler and cancellation-safe cleanup clearing the dialog event, and verify non-Pro hydrated status before unpairing sensors upon either confirmation or dismissal.
  3. *`ProFeatureManager` & `GarageLeagueDetector` Off-Main SQLite, Cancellation & Hydration Hygiene (`REQ-SET-150.3`)*: `ProFeatureManager` and `GarageLeagueDetector` SHALL execute all Pioneer eligibility and workout-count SQLite queries strictly on a background I/O thread, propagate coroutine cancellation and JVM `Error`s without swallowing them, and evaluate garage upgrade eligibility against hydrated effective supporter tier rather than unhydrated default values (direct `*DatabaseManager` extraction remains cross-referenced to `ATT-10139`).
  4. *`SupporterBillingClient` Coroutine Exception Safety, Cancellation Hygiene & `PENDING` Plan Retention (`REQ-SET-150.4`)*: `SupporterBillingClient` SHALL guard its background coroutine scope with an exception handler, propagate coroutine cancellation across persisted tier and cache helpers, and preserve the launched base plan identifier across `PENDING` purchase states until terminal settlement (`PURCHASED`, authoritative empty query, user cancellation, already-owned, or launch error) so untagged settlements resolve their launched tier instead of falling back to `SupporterTier.BRONZE`.
- **Localization Parity**: `N/A - 0 string changes` (`0` edits to `res/values*/strings*.xml`)
**Acceptance Criteria (Given-When-Then)**:
• *Given* a paying Pro or first-boot V5.0.0 Pioneer athlete with `> 1` paired external BLE/ANT+ sensors on cold start before `SettingsDataStore` and Pioneer eligibility hydrate, *When* `MainActivityWithNavigation.onResume()`, `ATrainingTrackerApp`, `TrackingTabsScreen`, `DeviceListViewModel`, or `ControlTrackingViewModel` triggers reconciliation, *Then* `0` SQLite queries run on the Main thread, `keepExternalSensorDialogEvent` stays `null`, and `0` sensors are unpaired.
• *Given* a confirmed Free-tier athlete (`isHydrated == true`, `isProActive == false`) with `> 1` paired external sensors outside active tracking, *When* reconciliation confirms or dismisses, *Then* `KeepExternalSensorBottomSheet` triggers cleanly, `reconcilePairedDevices(...)` runs on `ioDispatcher` with cancellation-safe error handling, any non-Application `Context` constructs cleanly without `ClassCastException`, and dismissing while Pro is active performs `0` unpairing.
• *Given* `ProFeatureManager.checkAndPersistPioneerEligibility()` and `GarageLeagueDetector.evaluateQualifiedLeague()`/`evaluateNudge()`/`markNudgeShown()`, *When* executed or cancelled, *Then* all SQLite work runs on `ioDispatcher`, `CancellationException` and `Error` propagate (never swallowed), and `evaluateNudge()` uses hydrated `effectiveTier` so Gold/Diamond athletes never get false cold-start nudges.
• *Given* a user launching `"gold-yearly"` or `"diamond-yearly"` whose purchase first enters `PENDING` and later settles to `PURCHASED` with `obfuscatedProfileId == null`, *When* `SupporterBillingClient` processes both updates, *Then* `pendingLaunchedBasePlanId` survives `PENDING` and resolves `SupporterTier.GOLD`/`DIAMOND` (not `BRONZE`); subsequent authoritative empty/cancel clears `pendingLaunchedBasePlanId`; `CoroutineExceptionHandler` catches unexpected errors; and `CancellationException` propagates out of `readPersistedTierSafely`/`writePersistedTierSafely`.

**Invariants**: `REQ-SET-083` (`MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`, internal smartphone sensors permanently free); `REQ-SET-084.5` (non-destructive unpairing, `!isTracking()` suppression, `ControlTrackingViewModel` sync boolean gate once hydrated); `REQ-SET-085` (Pioneer cutoff `2027-01-31 23:59:59`); `REQ-SET-086.9` (`SupporterBillingOfferProvider`/`SupporterBillingCache` APIs, single-flight ack deduplication, empty user-initiated pending clear); `DeviceManager.java` binary compatibility with `ProFeatureManager.isProActive`; all modified files `<= 1,500` LoC; `0` DB schema/UI/string changes.

### REQ-SET-151: Open Source Gradle Product Flavor, Side-by-Side Manifest Co-Installation, `SupporterTier.OPEN_SOURCE` Entitlement & Play Billing No-Op (`ATT-10384`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-SET-151`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `app/build.gradle`, `AndroidManifest.xml`, `app/src/opensource/AndroidManifest.xml`, `SupporterTier.kt`, `ProFeatureManager.kt`, `SupporterPurchaseProcessor.kt`, `SupporterBillingClient.kt`, `SupporterOfferSelector.kt`, `GarageLeagueDetector.kt`, `strings_monetization.xml`
- **Rationale**: Publishing an official GPLv3 Open Source APK on GitHub Releases requires a distinct `applicationId` (preventing Google Play auto-update overwrites while allowing side-by-side co-installation), automatic Pro entitlement unlock without Google Play Billing connections on de-Googled devices, and zero breakage of existing `play` default build/test/gate/CI pipelines prior to `ATT-10385`.
- **Description**:
  1. *Gradle `distribution` Product Flavors & Legacy Task/Path Compatibility (`REQ-SET-151.1`)*: The Android build configuration SHALL define a `distribution` flavor dimension with `play` as the default flavor (`com.atrainingtracker`, open-source build flag `false`) and `opensource` (`com.atrainingtracker.opensource`, open-source build flag `true`, retaining GPS/Drive/Health Connect dependencies), disabling Google Services and Crashlytics tasks for `opensource` variants (zero Crashlytics telemetry and no `google-services.json` failure) while preserving backwards-compatible debug/release unit-test (`--rerun`/`--tests`), compile, lint, Kover, install, duplicate-class, replay, and APK/AAB/mapping output paths for existing tooling and CI.
  2. *Side-by-Side Manifest Authorities & Default Flavor Alias (`REQ-SET-151.2`)*: The application manifest configuration SHALL keep all content-provider authorities (`${applicationId}.fileprovider`, `${applicationId}.androidx-startup`) and OAuth redirect schemes (`strava.${applicationId}`) scoped to `${applicationId}` so `play` and `opensource` APKs install side-by-side with zero `INSTALL_FAILED_CONFLICTING_PROVIDER` errors, declaring `MainActivityOpenSource` disabled by default in the main manifest and enabled by default (disabling `MainActivityStandard` and setting the Smaragd adaptive icon) in the `opensource` flavor manifest overlay.
  3. *`SupporterTier.OPEN_SOURCE` Entitlement Resolution & Nudge Suppression (`REQ-SET-151.3`)*: The entitlement subsystem SHALL define `SupporterTier.OPEN_SOURCE` (`rank = 6`, `isPro == true`) and debug override `SupporterTierOverride.FORCE_OPEN_SOURCE`, resolving deterministically to `OPEN_SOURCE` (unlocking unlimited external sensor pairing and suppressing garage upgrade nudges) whenever built in the `opensource` flavor without an active debug override, while rejecting persisted `OPEN_SOURCE` state back to `FREE` on non-open-source builds.
  4. *Play Billing Clean No-Op & Trial Suppression (`REQ-SET-151.4`)*: In `opensource` builds, the supporter billing and offer-selection subsystem SHALL operate as a strict no-op attempting `0` Google Play Billing connections, emitting `0` billing error events, and suppressing all free-trial offers for `SupporterTier.OPEN_SOURCE`.
- **Localization Parity**: `Verified (9/9 locales: EN, DE, ES, FR, IT, JA, NL, PL, PT — supporter_tier_open_source, supporter_open_source_title, supporter_open_source_body, supporter_open_source_sponsors_body, supporter_open_source_sponsors_cta)`
**Acceptance Criteria (Given-When-Then)**:
• *Given* both `playDebug` (`com.atrainingtracker.debug`) and `opensourceDebug` (`com.atrainingtracker.opensource.debug`) APKs, *When* installed simultaneously on the same Android emulator/device, *Then* both install cleanly side-by-side with zero `INSTALL_FAILED_CONFLICTING_PROVIDER` errors, and legacy `:app:testDebugUnitTest --rerun --tests ...`, `:app:compileDebugUnitTestKotlin`, `:app:lintDebug`, and `:app:assembleDebug` continue passing.
• *Given* an `opensource` build (`isOpenSourceBuild == true`) with no active debug override, *When* `ProFeatureManager`, `SupporterBillingClient`, `SupporterOfferSelector`, and `GarageLeagueDetector` execute, *Then* `effectiveTier == SupporterTier.OPEN_SOURCE` (`isPro == true`), unlimited external sensor pairing is allowed, `0` Play Billing connections are attempted, `0` trial offers resolve, and `0` garage nudges trigger.
• *Given* a `play` build (`isOpenSourceBuild == false`), *When* `ProFeatureManager` resolves entitlement (even if `OPEN_SOURCE` were persisted in preferences), *Then* `OPEN_SOURCE` is rejected unless `isDebug && override == FORCE_OPEN_SOURCE`, and all Play Billing flows remain unchanged.

**Invariants**: `play` remains the default Gradle flavor (`isDefault = true`); `REQ-SET-083`, `REQ-SET-085`, `REQ-SET-086`, `REQ-SET-150`, `ManifestAndBuildConfigContractTest`, and `ReleaseCiAndLintConfigContractTest` remain 100% preserved; zero edits to `tools/` or `.github/workflows/` in `ATT-10384`.

## 8. Retired & Superseded Requirements (Traceability Archive)

### REQ-SET-014: Auto-Dismiss Tuning UI [Superseded]
- **Superseded By**: REQ-SET-075 (ATT-3452 consolidated cluster tuning into Expert/Advanced Settings)
- **Tests**: `TST-SET-006`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Rationale**: Standalone inline cluster-tuning auto-dismiss workflow was superseded when cluster tuning was consolidated into Advanced Settings (`REQ-SET-075`).
- **Description**: Legacy requirement (superseded by `REQ-SET-075` in `ATT-3452`): route clustering UI was expected to return automatically to the cluster list once recalculation completed.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-REQ-SET` work-product control header and Change History. |
| `1.0.1` | 2026-11-17 | AI Agent (`ATT-8690`) | `ATT-8690` | Added `REQ-SET-118` (process-wide ref-counted `PolarBleApi` singleton, multiplexed callbacks, MAC/8-hex matching, unworn-sensor gating). |
| `1.0.2` | 2026-11-17 | AI Agent (`ATT-8690`) | `ATT-8690` | Promoted `REQ-SET-118` to `[Implemented]` following Stage 4 construction. |
| `1.0.3` | 2026-11-17 | AI Agent (`ATT-8690`) | `ATT-8690` | Promoted `REQ-SET-118` to `[Verified]` following Stage 5 unit verification. |
| `1.0.5` | 2026-11-18 | AI Agent (`ATT-8714`) | `ATT-8714` | Added symmetric `TST-CON-050` link on `REQ-SET-112` (`REQ-PRO-127` parity). |
| `1.0.6` | 2026-11-19 | AI Agent (`ATT-8969`) | `ATT-8969` | Added `REQ-SET-119` (lifecycle-safe Aftermath retry scope, HR graph refresh, and disconnected stop-time fast-fail / bounded connection wait). |
| `1.0.7` | 2026-11-19 | AI Agent (`ATT-8969`) | `ATT-8969` | Promoted `REQ-SET-119` to `[Implemented]` following Stage 4 construction (`PolarRetrySyncCoordinator`, fast-fail, 5s connection bound). |
| `1.0.8` | 2026-11-19 | AI Agent (`ATT-8969`) | `ATT-8969` | Promoted `REQ-SET-119` to `[Verified]` following Stage 5 verification (`155/155` unit/Compose/contract tests). |
| `1.0.9` | 2026-11-20 | AI Agent (`ATT-8328`) | `ATT-8328` | Promoted 39 unblocked `REQ-SET-*` requirements to `[Verified]` following Gate 4 (`2a149eca`, `119/119` PASS); retained `REQ-SET-014`, `019`, `021`, `069` at `[Implemented]`. |
| `1.0.10` | 2026-11-20 | Lane A Flash (`ATT-8330`, `--as agent1`) | `ATT-8330` | Promoted `REQ-SET-003` (`TST-UNT-003`) to `[Verified]` following Gate 4 verification (`3e20473b`, `Rule 7.5`). |
| `1.0.11` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Added `REQ-SET-120` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-DEX-007`/`SYSREQ-TRK-002`) for alias-aware ref-counted offline GATT yield pause/resume on `PolarOnlineStreamingBridge` and single-shot bounded `deviceConnecting` handshake grace (`N/A - no UI strings`). |
| `1.0.12` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Promoted `REQ-SET-120` to `[Implemented]` following Stage 4 construction (`PolarOfflineGattCoordinator.kt` `1,285/1,500`, `PolarOnlineStreamingBridge.kt` `1,466/1,500`, `my_btle_device.md` `v1.0.7`, `0` edits to `PolarVeritySenseOfflineController.kt`/`DeviceManager.java`). |
| `1.0.13` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Promoted `REQ-SET-120` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9378` @ `cbe8ef29`) `161/161 PASS` across 15 suites + `:app:assembleDebug` + `0` new production Kotlin warnings (`Rule 7.5`, `0` `app/` drift since `cbe8ef29`), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9175_walkthrough.md`. |
| `1.0.14` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Stage 6 Bounce 1/3 heal: removed sticky `isPausedForOfflineSync` so `PolarOfflineGattCoordinator` is single atomic source of truth, guarded `pauseForOfflineSync()` against stale calls, armed `silentHrWatchdog` on resume after mid-yield `deviceConnected`, kept yielded bridge alive via `shouldKeepAliveOnSearchTimeout()` in `WAITING_FOR_START`, tracked `pausedOfflineYieldListeners` set for alias-expansion transitions, logged exact `timeoutMs`, and set `[Implemented]` pending Gate 4 / Stage 5 re-verification. |
| `1.0.15` | 2026-11-20 | Lane B Author (`ATT-9175`, `--as agent1`) | `ATT-9175` | Promoted `REQ-SET-120` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9384` @ `d2c4953f`) `164/164 PASS` across 15 suites + `:app:assembleDebug` + `0` new production Kotlin warnings (`Rule 7.5`, `0` `app/` drift since `d2c4953f`), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9175_walkthrough.md`. |
| `1.0.16` | 2026-11-21 | Lane B Flash (`ATT-6048`, `--as agent1`) | `ATT-6048` | Added and verified `REQ-SET-121` (`saveTuningConfig` 4 missing Auto-Pause keys, `BoundedPref` descriptors, and centralized `SettingsDataStore` zone defaults; Stage 4 verified `167/167` PASS @ `2038d89b`). |
| `1.0.17` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Added `REQ-SET-122` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-TRK-002`/`SYSREQ-TRK-003`) for dynamic Polar H10 `100 <-> 200 Hz` `ACC` rate renegotiation, sibling-coroutine/`ACC_OWNER_ONLINE`-safe/teardown-safe `PolarPmdStreamCoordinator.renegotiateSlot()`, and `PolarH10RunningDynamicsEstimator.resetForGap()` `avgDtMs` recovery (`N/A - no UI strings`). |
| `1.0.18` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `REQ-SET-122` to `[Implemented]` following Stage 4 construction (`PolarPmdStreamCoordinator.kt` `463` LoC, `PolarOnlineStreamingBridge.kt` `1,492/1,500` LoC, `PolarH10RunningDynamicsEstimator.kt` `546` LoC; `89/89 PASS` across 8 suites + `3/3` Python safety linters). |
| `1.0.19` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `REQ-SET-122` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9448` @ `1f92ed6c`, `Rule 7.5`, `0` `app/` drift) `89/89 PASS` across 8 suites (`6/6` verbatim `TST-SET-124` methods), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9346_walkthrough.md`. |
| `1.0.20` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Stage 6 Bounce 1/3 heal: added `onAborted` callback & atomic `slotLock` relaunch handoff in `PolarPmdStreamCoordinator.renegotiateSlot()`, `cancelAllRenegotiations()` returning cancelled slot set, `resumeAccAfterOfflineSync` post-yield `ACC` recovery & `preAcquire` yield/connect guard in `PolarOnlineStreamingBridge` (`1,493/1,500` LoC), `+2` regression tests (`91/91 PASS`), and set `[Implemented]` pending Gate 4 / Stage 5 Bounce 1 re-verification. |
| `1.0.21` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `REQ-SET-122` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9453` @ `522726b7`, `Rule 7.5`, `0` `app/` drift) `91/91 PASS` across 8 suites (`8/8` verbatim `TST-SET-124` methods), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9346_walkthrough.md`. |
| `1.0.22` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Stage 6 Bounce 2/3 heal: added Dekker store-then-load `resumeAccAfterOfflineSync` handoff in `tryAcquireOnlineAccChannel()` (preserving one-shot `FEATURE_POLAR_ONLINE_STREAMING` during offline GATT yield) and `onAccRenegotiationAborted()` (closing yield-release-before-`finally` micro-race), moved pure `buildSettingWithRate()` to `PolarPmdStreamCoordinator` (`PolarOnlineStreamingBridge.kt` `1,492/1,500` LoC), added regression test (`92/92 PASS`), and set `[Implemented]` pending Gate 4 / Stage 5 Bounce 2 re-verification. |
| `1.0.23` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `REQ-SET-122` to `[Verified]` in Stage 5 Bounce 2 reusing Gate 4 Bounce 2 (`ATT-9459` @ `8d7a449f`, `Rule 7.5`, `0` `app/` drift) `92/92 PASS` across 8 suites (`9/9` verbatim `TST-SET-124` methods), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9346_walkthrough.md`. |
| `1.0.24` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Stage 6 Bounce 3/3 final heal: eliminated speculative `state.active = true` before `preAcquire()` in `PolarPmdStreamCoordinator.launchStream()` (`497` LoC) for 100% linearizable Dekker handoff, guarded `onAccRenegotiationAborted()` with `!streamCoordinator.isRenegotiating(ACC)` in `PolarOnlineStreamingBridge` (`1,492/1,500` LoC), added 2 regression tests (`94/94 PASS`), and set `[Implemented]` pending Gate 4 / Stage 5 Bounce 3 re-verification. |
| `1.0.25` | 2026-11-21 | Lane A Author (`ATT-9346`, `--as agent1`) | `ATT-9346` | Promoted `REQ-SET-122` to `[Verified]` in Stage 5 Bounce 3 reusing Gate 4 Bounce 3 (`ATT-9462` @ `939725f4`, `Rule 7.5`, `0` `app/` drift) `94/94 PASS` across 8 suites (`11/11` verbatim `TST-SET-124` methods), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9346_walkthrough.md`. |
| `1.0.26` | 2026-11-21 | Single-Lane Author (`ATT-9243`, `--as agent1`) | `ATT-9243` | Added `REQ-SET-123` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-TRK-002`) for never-connected paired BLE passive workout convergence (`READY -> TRACKING` edge), scan-assist gating & `attemptBackgroundReconnect` timeout skipping, `>= 60 s` disconnect floor, and `DeviceSearchPeriodicRetryCoordinator` keep-alive `deviceTries` cleanup (`N/A - no UI strings`). |
| `1.0.27` | 2026-11-21 | Single-Lane Author (`ATT-9243`, `--as agent1`) | `ATT-9243` | Promoted `REQ-SET-123` to `[Implemented]` following Stage 4 construction (`MyBTLEDevice.java` `1,424` LoC, `DeviceSearchPeriodicRetryCoordinator.kt` `236` LoC, `my_btle_device.md` `v1.0.8`, `DeviceManager.java` & `PolarOnlineStreamingBridge.kt` untouched; `88/88 PASS` across 9 Tier-1 suites + `3/3` Python safety linters, `0` new production warnings). |
| `1.0.28` | 2026-11-21 | Single-Lane Author (`ATT-9243`, `--as agent1`) | `ATT-9243` | Promoted `REQ-SET-123` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9483` @ `85386e63`, `Rule 7.5`, `0` `app/` drift) `88/88 PASS` across 9 Tier-1 suites (`8/8` verbatim `TST-SET-125` methods verified, `0` new production warnings), `3/3` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9243_walkthrough.md`. |
| `1.0.29` | 2026-11-21 | Lane 2 Author (`ATT-6042`, `--as agent1`) | `ATT-6042` | Added `REQ-SET-124` `[Planned]` (`SYSREQ-TRK-002`) for shared pure-JVM `CscRevolutionTracker` extraction and modular `UINT16` event-time rollover preservation across `BTLEBikeDevice` (`1024 Hz`) and `BTLEBikePowerDevice` (`2048 Hz`). |
| `1.0.30` | 2026-11-21 | Lane 2 Author (`ATT-6042`, `--as agent1`) | `ATT-6042` | Promoted `REQ-SET-124` to `[Implemented]` following Stage 4 construction (`CscRevolutionTracker.kt` `209` LoC, `BTLEBikeDevice.java` `258` LoC, `BTLEBikePowerDevice.java` `425` LoC; zero `android.*` dependencies in tracker, zero string edits). |
| `1.0.31` | 2026-11-21 | Lane 2 Author (`ATT-6042`, `--as agent1`) | `ATT-6042` | Promoted `REQ-SET-124` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9493` @ `a49ad12d`, `Rule 7.5`, `0` `app/` drift): Stage 4 `55/55 PASS` across 6 suites + Gate 4 independent `35/35 PASS` (`0` new warnings), safety & baseline checks PASS, and `docs/engineering/walkthroughs/ATT-6042_walkthrough.md`. |
| `1.0.32` | 2026-11-21 | Lane 1 Author (`ATT-9509`, `--as agent1`) | `ATT-9509` | Added `REQ-SET-125` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-DEX-007`) for Workout Details Polar retry sync unpaired sensor detection (`DeviceDataRepository.isPolarRetrySensorPaired`), disabled sync button + localized hint across 9 locales, `allDevices`/`ON_RESUME` reactivity (`initialValue = null`), and sibling isolation. |
| `1.0.33` | 2026-11-21 | Lane 1 Author (`ATT-9509`, `--as agent1`) | `ATT-9509` | Promoted `REQ-SET-125` to `[Implemented]` following Stage 4 construction (`DeviceDataRepository.kt` `834/1,500`, `PolarH10RetrySyncBanner.kt` `470/1,500`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, 9/9 `strings_devices.xml`; `45/45 PASS` across 6 suites + `Rule 8.5` Light/Dark PNG verified). |
| `1.0.34` | 2026-11-21 | Lane 1 Author (`ATT-9509`, `--as agent1`) | `ATT-9509` | Promoted `REQ-SET-125` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9562` @ `a336463f`, `Rule 7.5`, `0` `app/` drift): `45/45 PASS` across 6 Tier-1 suites (`0` new warnings), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, `Rule 8.5` Light/Dark PNG certified, and `docs/engineering/walkthroughs/ATT-9509_walkthrough.md`. |
| `1.0.35` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Added `REQ-SET-126` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-TRK-002`/`SYSREQ-TRK-012`) for Verity Sense workout PPI gating & explicit firmware `stopStreaming(PPI)`, stale/flatline HR & RR clearing + recovery (`PolarHrStreamHealthMonitor`), health- & modality-aware primary `HR` arbitration (`PrimaryHrSensorArbitrator` + lock-free `HrSensorHealthProvider`), and monolith/detailed-design compliance (`N/A - 0 string changes`). |
| `1.0.36` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Promoted `REQ-SET-126` to `[Implemented]` following Stage 4 construction (`PolarHrStreamHealthMonitor.kt` `346`, `HrSensorHealthProvider.kt` `72`, `PrimaryHrSensorArbitrator.kt` `144`, `PolarOnlineStreamingBridge.kt` `1,475/1,500`, `PolarPmdStreamCoordinator.kt` `590/1,500`, `MySensorManager.java` `733/1,500`, `BTLEHeartRateDevice.java` `591/1,500`, `my_btle_device.md` `v1.0.9`; `123/123 PASS` across 11 Tier-1 suites; aligned resting mode prose to `READY`/`IDLE`). |
| `1.0.37` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Promoted `REQ-SET-126` to `[Verified]` in Stage 5 reusing Gate 4 (`ATT-9573` @ `36870006`, `Rule 7.5`, `0` `app/` drift): `123/123 PASS` across 11 Tier-1 suites (`0` new production warnings), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and `docs/engineering/walkthroughs/ATT-9345_walkthrough.md`. |
| `1.0.38` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Stage 6 Bounce 1/3 heal: gated `BTLEHeartRateDevice` `0x10` RR parsing on `decision.getAcceptForSensor()`, hardened `PolarOnlineStreamingBridge` (`1,485/1,500` LoC) Verity PPI TOCTOU (`preAcquire` + post-suspend recheck + `processPpiData` workout guard + `forceStopFirmwarePpi` on workout connect & `recoverHrStream`), added active-owner guard to `PolarPmdStreamCoordinator.OneShotTimer` (`599/1,500`), added drift-free `PolarHrStreamHealthMonitor.nextCheckDelayMs()` (`389` LoC) + `resumeAfterOfflineSync`/`evaluateHrStaleness` timer re-arming + `resetRrAndOpticalArtifactState` tier re-sync (`+7` tests, `130/130 PASS`), and set `[Implemented]` pending Gate 4 / Stage 5 Bounce 1 re-verification. |
| `1.0.39` | 2026-11-21 | Lane 1 Author (`ATT-9345`, `--as agent1`) | `ATT-9345` | Promoted `REQ-SET-126` to `[Verified]` in Stage 5 Bounce 1 reusing Gate 4 Bounce 1 (`ATT-9575` @ `1099f4a9`, `Rule 7.5`, `0` `app/` drift): `130/130 PASS` across 11 Tier-1 suites (`24/24` verbatim new methods verified, `0` new production warnings), `4/4` Python safety linters PASS, `--check-verified-evidence` EXIT `0`, and refreshed `docs/engineering/walkthroughs/ATT-9345_walkthrough.md`. |
| `1.0.40` | 2026-11-22 | Lane 3 Author (`ATT-9174`, `--as agent1`) | `ATT-9174` | Added and verified `REQ-SET-127` (`EditWorkoutScreen` immediate Polar pending retry sync banner, race-free dismiss persistence, post-sync refresh via `PolarRetrySyncCoordinator.completedWorkoutEvents`, `outerPadding` flush alignment; `65/65 PASS` across 10 Tier-1 suites + Light/Dark Compose PNG + live `emulator-5554` verification). |
| `1.0.41` | 2026-11-22 | Lane 3 Author (`ATT-8121`, `--as agent1`) | `ATT-8121` | Added `REQ-SET-128` (`[Planned]`, `.1`–`.4`) for privatizing `SettingsDataStore`, `MyPreferenceManager`, and `ProFeatureManager` constructors, normalizing `applicationContext`, reusing a shared `SupervisorJob` scope in `MyPreferenceManager`, migrating all 24 production callers to `getInstance`, removing the dead `tuningConfig` collector in `ATrainingTrackerMap.kt`, and preserving JVM/Robolectric `InMemoryPreferencesDataStore` singleton isolation (`N/A - 0 string changes`). |
| `1.0.42` | 2026-11-22 | Lane 3 Author (`ATT-8121`, `--as agent1`) | `ATT-8121` | Promoted `REQ-SET-128` to `[Verified]` following Stage 4/5 construction & verification (`231/231 PASS` across 34 targeted suites incl. `PreferenceSingletonsLifecycleTest` `7/7`, `ArchitectureConformanceContractTest` `11/11`, `0` new Kotlin warnings, live `emulator-5554` smoke install & `read_file` PNG verified, `CRASH_LOGCAT_CLEAN`). |
| `1.0.44` | 2026-11-23 | Lane 2 Author (`ATT-9612`, `--as agent1`) | `ATT-9612` | Added `REQ-SET-129` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-DEX-007`/`SYSREQ-TRK-002`) for linearizable `PolarOnlineStreamingBridge` yield quiescence (`gattActionLock`), disconnect-recovering & in-flight-reusing `connectWithinTimeout()`, alias-aware `20 s` `awaitFeaturesReady()`, and H10/Verity Sense sibling parity (`N/A - 0 string changes`). |
| `1.0.45` | 2026-11-23 | Lane 2 Author (`ATT-9612`, `--as agent1`) | `ATT-9612` | Promoted `REQ-SET-129` to `[Verified]` following Stage 4/5 construction & verification (`232/232 PASS` across 24 Polar/BLE/Contract suites, `0` production Kotlin warnings, all 4 Polar files `<= 1,500` LoC, `my_btle_device.md` `v1.0.12`, and `docs/engineering/walkthroughs/ATT-9612_walkthrough.md`). |
| `1.0.46` | 2026-11-23 | Lane 2 Author (`ATT-9611`, `--as agent1`) | `ATT-9611` | Added `REQ-SET-130` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-DEX-007`) for pure-JVM UTC `HrOfflineRecording.startTime` alignment (`PolarOfflineHrTimestampAligner`), `<= 5_000 ms` bounded matching in `WorkoutSamplesDatabaseManager.patchMissingHeartRateSamples()`, `patchedCount > 0` flash-deletion gate, and structured Verity Sense + H10 backfill diagnostics (`N/A - 0 string changes`). |
| `1.0.47` | 2026-11-23 | Lane 2 Author (`ATT-9611`, `--as agent1`) | `ATT-9611` | Gate 3 (`ATT-9661`) revision: added symmetric already-complete-HR fast path in `executePendingSyncSession()` + defense-in-depth `patchedCount == 0 && !hasMissingHeartRateSamples` livelock guard (`REQ-SET-130.3`), DST fall-back `getValidOffsets()` entry matching, and `-1080..1080` `PbLocalDateTime.timeZoneOffset` range guard (`REQ-SET-130.1`). |
| `1.0.48` | 2026-11-23 | Lane 2 Author (`ATT-9611`, `--as agent1`) | `ATT-9611` | Promoted `REQ-SET-130` to `[Verified]` following Stage 4/5 construction & verification (`250/250 PASS` across 24 Polar/`WorkoutSamples`/Contract suites, `0` production Kotlin/Java warnings, `PolarOfflineHrTimestampAligner.kt` `266` LoC, `PolarVeritySenseOfflineController.kt` `1,476/1,500`, `PolarH10OfflineController.kt` `936/1,500`, `WorkoutSamplesDatabaseManager.java` `1,478/1,500`, and `docs/engineering/walkthroughs/ATT-9611_walkthrough.md`). |
| `1.0.49` | 2026-11-24 | Lane 2 Author (`ATT-9578`, `--as agent1`) | `ATT-9578` | Added `REQ-SET-131` (`[Planned]`, `.1`–`.4`, refining `REQ-SET-079` & `REQ-EXP-045.1`) for zero-`runBlocking`, cold-start-safe smartphone raw telemetry opt-in resolution via eager `MutableStateFlow` + delta-only `SharedPreferences` cold-start mirror in `TuningPreferencesDataStore`, `O(1)` delegation from `SmartphoneRawTelemetryRecorder.isEnabled` through `SettingsDataStoreJavaHelper`, and `DataStoreHotPathContractTest` regression guard (`N/A - 0 string changes`). |
| `1.0.50` | 2026-11-24 | Lane 2 Author (`ATT-9578`, `--as agent1`) | `ATT-9578` | Promoted `REQ-SET-131` to `[Verified]` following Stage 4/5 construction & verification (`122/122 PASS` across 24 suites, `0` new production warnings, `TuningPreferencesDataStore.kt` `2,279/2,410`, `SettingsDataStoreJavaHelper.kt` `370`, `SmartphoneRawTelemetryRecorder.kt` `835`, live `emulator-5554` smoke `CRASH_LOGCAT_CLEAN`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9578/`). |
| `1.0.51` | 2026-11-25 | Lane 2 Author (`ATT-8445`, `--as agent1`) | `ATT-8445` | Added `REQ-SET-134` (`[Planned]`, `.1`–`.3`, refining `REQ-SET-107` & `REQ-UI-257`) for reactive `SportTypesRepository.sportTypesChanged` signaling, `SportTypeViewModel`/`SportTypesTabsScreen` live refresh on Swimming activation and `ON_RESUME`, and downstream picker reactivity (`N/A - 0 string changes`). |
| `1.0.52` | 2026-11-25 | Lane 2 Author (`ATT-8445`, `--as agent1`) | `ATT-8445` | Promoted `REQ-SET-134` to `[Verified]` following Stage 4/5 construction & verification (`68/68 PASS` across 12 targeted unit/Compose/contract suites, `0` new production/test compiler warnings, live `emulator-5554` Swimming activation & immediate Sport Types refresh `CRASH_COUNT=0`, `Rule 8.5` before/after PNGs verified). |
| `1.0.53` | 2026-11-25 | Lane 2 Author (`ATT-8445`, `--as agent1`) | `ATT-8445` | Stage 6 Bounce 1/5 heal: grounded `REQ-SET-134.1` against authentic `SportTypeReconciliationHelper.reconcileOrphanSportTypes()` (`insertedCount > 0`) and `claimPlaceholder()` (`Rule 8.7`) and wired `notifySportTypesChanged()` in `reconcileOrphanSportTypes()`. |
| `1.0.55` | 2026-11-25 | Lane 1 Author (`ATT-9628`, `--as agent1`) | `ATT-9628` | Added `REQ-SET-135` (`[Planned]`, `.1`–`.5`, `Derived (SW-only)`) for 7 sport-specific `AthleteMetricType` threshold entries, independent `KEY_SPORT_HR_MAX_SEEDED` legacy `KEY_HR_MAX` seeding, atomic `SettingsDataStore` + `SettingsSnapshot` sync & `getEffectiveThresholdsAt()`, sport-specific historical `hrTSS`/PMC integration with bit-for-bit 85% HRR fallback, Aftermath HRV threshold persistence, 9-locale `strings_athlete_thresholds.xml`, and `.attbackup` round-trip/forward-compatibility parity. |
| `1.0.56` | 2026-11-25 | Lane 1 Author (`ATT-9628`, `--as agent1`) | `ATT-9628` | Promoted `REQ-SET-135` to `[Verified]` following Stage 4/5 construction & verification (`149/149 PASS` across 20 targeted unit/Robolectric/contract suites, `0` new compiler warnings, `SettingsDataStore.kt` `1,386/1,500` LoC, `AthleteProfileScreen.kt` `1,626/1,975` LoC, `WorkoutSummariesDatabaseManager.java` `3,105/3,148` LoC, `AthleteMetrics.db` `DB_VERSION = 2` unchanged, 9/9 locale `TranslationParityTest` `11/11`, live `emulator-5554` Athlete Profile verification `CRASH_COUNT=0`, and `docs/engineering/walkthroughs/ATT-9628_walkthrough.md`). |
| `1.0.57` | 2026-11-25 | Lane 1 Author (`ATT-9627`, `--as agent1`) | `ATT-9627` | Added `REQ-SET-136` (`[Planned]`, `.1`–`.5`, `Derived (SW-only)`) for Unified Expert-Gated Physiological Threshold Editor in Zones Tabs (`PhysiologicalThresholdsCard`, decoupled persistence, 4-model HR + Coggan Power recalculation with `zone_history` snapshots, Option 1 Fitness & Physiology separation with direct **"Edit in Zones"** navigation, and 9-locale parity). |
| `1.0.58` | 2026-11-25 | Lane 1 Author (`ATT-9627`, `--as agent1`) | `ATT-9627` | Promoted `REQ-SET-136` to `[Verified]` following construction & verification (`101/101 PASS` across 14 targeted unit/Compose/contract/localization suites, `0` production warnings, `ZoneSettingsScreen.kt` `793`, `PhysiologicalThresholdsCard.kt` `609`, `AthleteProfileScreen.kt` `1,735/1,975`, `SettingsDataStore.kt` `1,386/1,500` LoC, live `emulator-5554` verification & `Rule 8.5` visual inspection PASS, `CRASH_COUNT=0`). |
| `1.0.59` | 2026-11-25 | Lane 1 Author (`ATT-9626`, `--as agent1`) | `ATT-9626` | Added and verified `REQ-SET-137` (`[Verified]`, `.1`–`.4`, `Derived (SW-only)`) for per-profile `ZoneDisplayOptions.showThresholdMarkers`, pure-JVM Expert-gated `ZoneGaugeMath` marker placement & collision-free layout, AMOLED-safe `ZoneGaugeBar` threshold ticks, always-visible `ZoneThresholdOverviewBar`, Live Preview & Cockpit `TrackingViewModel` wiring, and 9-locale parity (`100/100 PASS` across 16 targeted suites, `0` production warnings, `SettingsDataStore.kt` `1,400/1,500`, `TrackingViewModel.kt` `1,484/1,500`, live `emulator-5554` verification & `Rule 8.5` visual inspection PASS, `CRASH_COUNT=0`). |
| `1.0.61` | 2026-11-26 | Lane 2 Author (`ATT-9721`, `--as agent1`) | `ATT-9721` | Added and verified `REQ-SET-138` (`[Verified]`, `.1`–`.4`, `Derived (SW-only)`) for time-windowed MMP SQLite benchmark queries (`AthleteMmpBenchmarkQueries.kt` `202` LoC), 2-line `WorkoutRepository.kt` facade (`5,108/5,117` LoC, `WorkoutSummariesDatabaseManager.java` untouched at `3,142/3,148` LoC), Fitness & Physiology Interactive MMP Curve Card (`AthleteMmpCurveCard.kt` `832` LoC reusing `MmpCurveChartMath.kt`), plot-clipped CP/W' theoretical hyperbola overlay, 4-column benchmark strip with direct tap-to-workout detail navigation (`NavRoutes.workouts`), and 9-locale parity (`105/105 PASS` across 18 targeted suites, `0` new production warnings, live `emulator-5554` verification & `Rule 8.5` visual inspection PASS, `CRASH_LOG_LEN=0`). |
| `1.0.62` | 2026-11-26 | Lane 2 Author (`ATT-9737`, `--as agent1`) | `ATT-9737` | Added and verified `REQ-LOC-003` (`[Verified]`, `.1`–`.3`, `Derived (SW-only)`) for Android 13+ per-app `android:localeConfig` (`locales_config.xml`), API 33+ gated Settings entry (`AdvancedTuningScreen`), 9/9 `strings.xml` parity, and `TranslationParityTest` parity enforcement. |
| `1.0.63` | 2026-11-26 | Lane 2 Author (`ATT-9742`, `--as agent1`) | `ATT-9742` | Added and verified `REQ-LOC-004` (`[Verified]`, `.1`–`.2`, `Derived (SW-only)`) for `docs/design_guidelines.md` (`v1.0.3` §5.13 multi-chip `FlowRow` + `maxLines = 1, softWrap = false`), `ChipRowWrappingAuditContractTest` (registered in `SourceTextReadingAuditContractTest.LEGITIMATE_GOVERNANCE_GUARDS`, `22/22`), `Row` -> `FlowRow` fixes across 5 production Compose files (`EditRouteScreen.kt`, `SportingJourneyComponents.kt`, `EditSensorFieldDialog.kt`, `SensorGridScreen.kt`, `WorkoutClusterTrendChartCard.kt`), and `StressLocaleComposeTestHelper` (`360.dp`, `fontScale = 1.3f`, `de`/`pl`/`es`/`fr`, `62/62 PASS` across 11 targeted suites + live `emulator-5554` verification & `Rule 8.5` screenshot PASS). |
| `1.0.64` | 2026-11-27 | Lane 3 Author (`ATT-9767`, `--as agent1`) | `ATT-9767` | Refined and verified `REQ-SET-136` (`REQ-SET-136.1`, `REQ-SET-136.5`, `[Verified]`) for PO review follow-up on `PhysiologicalThresholdsCard.kt`: ascending left-to-right field order (`[HRrest \| HRmax]`, `[LT1 \| LTHR/LT2]`; Power `[LT1 \| FTP]`, `[CP \| W']`), `LT1`/`LT2` editor visibility decoupled from `enableAerobicEfficiencyModel` via collapsible Advanced Thresholds control, pure `resolveThresholdFieldLabelRes` preventing orphaned `"LT2"` labels (rendering plain `"LTHR"` when PMC-only without `LT1`), inline LT1/LT2 plain-language info banner + header `?` `ThresholdsInfoBottomSheet`, and 9/9 locale parity (`103/103 PASS` across 33 targeted suites including `PhysiologicalThresholdsCardTest` `9/9` & `TranslationParityTest` `12/12`, `0` production warnings, live `emulator-5554` EN Light & DE Dark verification `CRASH_LOG_LINES=0`, `8` screenshots visually verified via `read_file`). |
| `1.0.65` | 2026-11-27 | Lane 3 Author (`ATT-9767`, `--as agent1`) | `ATT-9767` | Stage 6 Bounce 1/5 heal: decoupled `ZoneGaugeMath.calculateThresholdMarkers` (`REQ-SET-137.2`) `LT1`/`LTHR` marker emission from `enableAerobicEfficiencyModel` (end-to-end parity with `PhysiologicalThresholdsCard` & `ZoneThresholdOverviewBar`), added dedicated 9-locale Power info sheet title `zone_thresholds_info_title_pwr` (`Thresholds (LT1 & FTP)` / `Schwellen (LT1 & FTP)`, zero `"LT2"` on Bike Power), verified `36/36 PASS` across `PhysiologicalThresholdsCardTest` (`9/9`), `ZoneGaugeMathTest` (`10/10`), `ZoneThresholdMarkersUiTest` (`5/5`), and `TranslationParityTest` (`12/12`), plus 4 additional live `emulator-5554` screenshots (`en_light_hr_populated_overview.png`, `en_light_pwr_populated_overview.png`, `en_light_pwr_info_sheet.png`, `de_dark_pwr_info_sheet.png`, `CRASH_LOG_LINES=0`, all 12 PNGs visually verified via `read_file`). |
| `1.0.66` | 2026-11-27 | Lane 1 Author (`ATT-9637`, `--as agent1`) | `ATT-9637` | Amended `REQ-SET-086` (`REQ-SET-086.1`, `.4`, `.6`) and `REQ-SET-115` (`REQ-SET-115.3`, `.4`, `.5`) to `[Planned]` for Silver-first `SupporterBasePlan.PLANS` card anchoring (`silver-yearly`, `gold-yearly`, `diamond-yearly`, `bronze-yearly`, `bronze-monthly`), Google Play Billing 30-day free-trial offer selection (`SupporterOfferSelector` + `SupporterBillingClient` with 0-price `P30D`/`P1M` phase detection and strict Pro/Pioneer/ineligible suppression), `FlowRow` card badge layout, transparent renewal subtitle & quota-sheet trial hints, and 9-locale `strings_monetization.xml` parity. |
| `1.0.67` | 2026-11-27 | Lane 1 Author (`ATT-9637`, `--as agent1`) | `ATT-9637` | Promoted `REQ-SET-086` and `REQ-SET-115` to `[Verified]` following PBL `9.1.0` integration (`SupporterOfferSelector`, `SupporterBillingClient`), Silver-first card anchoring, `Rule 82` fail-closed Frame-0 `isPioneer` gating, quota-sheet `refreshOffers()` + conditional hints, 9/9 `strings_monetization.xml` parity (`99/99 PASS` across 16 suites + `:app:checkDebugDuplicateClasses`, `0` new production warnings, `Rule 8.5` EN/DE `360.dp` & live `emulator-5554` verification). |
| `1.0.68` | 2026-11-27 | Lane 1 Author (`ATT-9791`, `--as agent1`) | `ATT-9791` | Refined and verified `REQ-SET-065` (`[Verified]`): gated 3D altitude-extrema scoring on vertical relief `>= 25.0 m` (`MIN_VERTICAL_RELIEF_M`, guarding flat/NaN/invalid spans via `WorkoutClusterSimilarityMath`), added bounded (`<= 0.06`, `hitCount > 5`, `baseScore < 0.85`) log-scaled hit-count tie-breaker and outlier-clamped (`±35%`) EWMA (`alpha >= 0.10`) `refDistance` robustness with zero SQLite schema changes (`356/356 PASS` across 62 suites incl. `WorkoutClusterEngineTest` `6/6`, `N/A - 0 string changes`). |
| `1.0.69` | 2026-11-27 | Lane 1 Author (`ATT-9791`, `--as agent1`) | `ATT-9791` | Stage 6 Bounce 2/5 heal: extracted `EXACT_NAME_MATCH_MULTIPLIER` in `WorkoutClusterSimilarityMath.kt`, added `@Suppress("UnusedPrivateMember")` on `WorkoutClusterEngine.normalizeName` (`1,635/1,635` LoC, 0 new Detekt findings), and aligned living docs parity (`WorkoutClusterEngineTest` `7/7` incl. `learnFromWorkout_withFlatReliefAndNoOverride_forwardsAltitudeBoundsToSuggestCluster_TST_SET_052`, `674/674 PASS` across `111` JUnit XML suites via `auto_gate.py`, `N/A - 0 string changes`). |
| `1.0.70` | 2026-11-27 | Lane 1 Author (`ATT-9790`, `--as agent1`) | `ATT-9790` | Refined and verified `REQ-SET-097` (`REQ-SET-097.3`, `[Verified]`): wired `workoutPolyline` (via `liveSession.sampledLatLngs` or `StreamSummaryCalculator.decodePolylineOrNull`) and `TrainingApplication.getClusterScoreThreshold().toDouble()` into `PostWorkoutFinalizer`, `EditWorkoutViewModel.fetchClusterSuggestions()`, `WorkoutClusterRepository.getCandidateClustersForWorkout()`, `WorkoutClusterEngine.learnFromWorkout()` / `migrateHistory()`, `LegacyImportEngine`, and `WorkoutSensorMergeEngine` (`630/630 PASS` across `98` JUnit XML suites via `auto_gate.py` + `185/185 PASS` across `19` targeted suites, `N/A - 0 string changes`). |
| `1.0.71` | 2026-11-27 | Lane 2 Author (`ATT-9793`, `--as agent1`) | `ATT-9793` | Refined and verified `REQ-SET-136.4` (`[Verified]`): reordered `AthleteProfileScreen` Tab 0 (*Body & Thresholds*) summary metric cards into cohesive physiological groups (`Row 1: Weight \| Resting HR`, conditional `Row 2: HRmax Run \| HRmax Bike`, conditional `Row 3: LTHR Run \| LTHR Bike`, `Row 4: FTP \| W/kg`, conditional `Row 5: CP \| W'`) and aligned Progression metric filter chips (`resolveVisiblePlotMetrics`: `Weight`, `Resting HR`, `FTP`, `W/kg`, conditional `CP`, `W'`), `102/102 PASS` across targeted suites + live `emulator-5554` DE Light & EN Dark `Rule 8.5` verification (`CRASH_LINES=0`, `N/A - 0 string changes`). |
| `1.0.72` | 2026-11-28 | Lane 2 Author (`ATT-9792`, `--as agent1`) | `ATT-9792` | Refined and verified `REQ-SET-138` (`REQ-SET-138.2`, `[Verified]`): moved `AthleteMmpCurveCard` out of Tab 0 (*Body & Thresholds*) into a dedicated conditional tab (`R.string.fitness_tab_mmp` — *Power Curve (MMP)* / *Leistungskurve (MMP)*, 9/9 `strings_athlete_thresholds.xml` parity) in `AthleteProfileScreen` (`1,844/1,975` LoC) via `resolveFitnessHubTabs(..., hasMmpBenchmarks)` with dynamic tab-identity preservation & safe clamping (`106/106 PASS` incl. `TranslationParityTest` `12/12` & `AthleteMmpCurveCardTest` `6/6`, live `emulator-5554` DE Light & EN Dark + 1-tap PR workout detail + System Back verified, `CRASH_LINES=0`). |
| `1.0.73` | 2026-11-27 | Lane 1 Author (`ATT-9789`, `--as agent1`) | `ATT-9789` | Added `REQ-SET-139` (`[Planned]`, `.1`–`.4`, refining `REQ-SET-037`, `REQ-SET-059`, `REQ-SET-062`, `REQ-SET-063`, `REQ-SET-065`) for authoritative `WorkoutClusterReconciler` centroid/`preview_paths` recomputation on reassignment, unassignment, deletion, split & live finish, plus one-time idempotent startup/refresh self-healing (`SP_KEY_LAST_CENTROID_PREVIEW_REPAIR`, `N/A - 0 string changes`). |
| `1.0.74` | 2026-11-27 | Lane 1 Author (`ATT-9789`, `--as agent1`) | `ATT-9789` | Gate 3 (`ATT-9826`) revision of `REQ-SET-139`: specified `ATT-296` retention-pruned `hitCount` preservation (`maxOf(M, H - removedCount)` / `maxOf(M, H + 1)`) + `recentTargetAssignments` idempotent high/low-confidence `onWorkoutFinished()`, `centroidRepairMutex` + `repositoryScope`-backed `triggerDriftedClusterHealIfPending()`, independent `minAltCount`/`maxAltCount` denominators, `sportId > 0L` filter, two-phase read-before-write transaction scope, and `createNewClusterFromWorkout` refresh parity. |
| `1.0.75` | 2026-11-28 | Lane 1 Author (`ATT-9789`, `--as agent1`) | `ATT-9789` | Promoted `REQ-SET-139` to `[Verified]` following Stage 4/5 construction & verification (`WorkoutClusterReconciler.kt` `248/250`, `WorkoutClusterEngine.kt` `1,588/1,635`, `WorkoutClusterRepository.kt` `1,104/1,120`, `WorkoutRepository.kt` `5,116/5,117`, `MainActivityWithNavigation.kt` `1,222/1,225`; `210/210 PASS` across 27 targeted suites, `0` new Detekt findings on diff, live `emulator-5554` smoke `CRASH_LOGCAT_CLEAN` & `Rule 8.5` PNG verified, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9789/`, `N/A - 0 string changes`). |
| `1.0.76` | 2026-11-28 | Lane 1 Author (`ATT-9789`, `--as agent1`) | `ATT-9789` | Stage 6 Bounce 1/5 heal: fixed `WorkoutClusterEngine.onWorkoutSportChanged()` (`1,596/1,635` LoC) to reconcile via `recomputeAndPersistCluster(preserveLifetimeHitCount = true, removedCount = 0)` under `clusterLock` instead of delegating to `onWorkoutFinished()` (eliminating `+1` `hitCount` inflation and centroid drift on sport edits), added Robolectric SQLite verification (`WorkoutClusterCentroidReconciliationTest` `6/6`; `212/212 PASS` across `28/28` targeted suites, `0` new Detekt findings). |
| `1.0.77` | 2026-11-28 | Lane 1 Author (`ATT-9807`, `--as agent1`) | `ATT-9807` | Refined and verified `REQ-SET-136` (`REQ-SET-136.1`, `REQ-SET-136.5`, `[Verified]`): replaced `LT1 / AeT` and `LTHR / LT2` with consistent parenthetical **`AeT (LT1)`** and **`LTHR (LT2)`** across field labels, collapsible toggle, inline info banner, and `?` `ThresholdsInfoBottomSheet` in all 9/9 locales (`values*/strings_athlete_thresholds.xml`), and enforced strict default-collapsed `AeT (LT1)` rule across `Run HR`, `Bike HR`, and `Bike Power` (auto-expanding only when `LT1` is set; rendering plain `LTHR` cleanly without expanding `AeT (LT1)` when only `LTHR` is set with `enablePmcModel = false`; `PhysiologicalThresholdsCardTest` `11/11`, `TranslationParityTest` `12/12`, live `emulator-5554` EN & DE `14` PNGs verified via `read_file`, `CRASH_LOG_LINES=0`). |
| `1.0.78` | 2026-11-28 | Lane 2 Author (`ATT-9808`, `--as agent1`) | `ATT-9808` | Refined `REQ-SET-086` (`REQ-SET-086.5`, added `REQ-SET-086.7`, `[Verified]`): removed duplicate Trophy Vault / Sporting Journey card from `SupporterScreen.kt` (preserving primary `TrackingTabsScreen` reachability, aligning `REQ-SPT-001`, and removing 2 Supporter-only keys from 9/9 `strings_sporting_journey.xml`), relocated *100% Free Core* card (`SupporterCorePromiseCard`) above *Pay what you want* and the 5 plan cards, and refined 9/9 locale `supporter_core_invariant_title`/`_body` copy in `values*/strings.xml` to clearly and motivatingly highlight direct ongoing development funding (`73/73 PASS` across 16 suites incl. `SupporterScreenLayoutUiTest` `2/2`, `SupporterCopyContractTest` `7/7`, `TranslationParityTest` `12/12`; 6 Robolectric & live `emulator-5554` DE Light + EN Dark PNGs visually verified via `read_file`, `CRASH_LOGCAT_CLEAN=0`). |
| `1.0.79` | 2026-11-28 | Lane 2 Author (`ATT-9821`, `--as agent1`) | `ATT-9821` | Added and verified `REQ-SET-140` (`[Verified]`, `.1`–`.3`, extending `REQ-SET-138` & reusing `ATT-9819`/`REQ-REV-024`) for single-pass SQLite longitudinal MMP peak distributions (`AthleteMmpBenchmarkQueries.queryPeakDistributions`/`queryDensityGrid`, `>= 3` distinct workouts gate), envelope-warped smooth diagonal sampling in `MmpDensityGrid.sampleIntensity`, 1-line `WorkoutRepository.getAthleteMmpDensityGrid` (`5,116/5,117` LoC), isolated async `AthleteProfileViewModel` density + shared `SettingsDataStore` toggle, `AthleteMmpCurveCard` 2D heatmap + dashed P50 median + gesture-safe above-Canvas scrub readout (`Duration`, `Max`, `Median`, `W/kg`, `n` rides), and 9/9 `strings_athlete_thresholds.xml` parity (`69/69 PASS` across 9 suites, `0` new Kotlin compiler warnings, 6 Robolectric & live `emulator-5554` Light/Dark/AMOLED/`de` PNGs visually verified via `read_file`, `LOGCAT_CRASHES: NONE`). |
| `1.0.80` | 2026-12-01 | Lane 1 Author (`ATT-9931`, `--as agent1`) | `ATT-9931` | Amended `REQ-SET-083` (`REQ-MON-001`) and `REQ-SET-084` (`REQ-MON-002`) to `[Planned]` for the external-only Free Core sensor quota (`MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`, all `Protocol.SMARTPHONE` sensors permanently free and excluded from quota/swap/reconciliation/clamping, single-select `RadioButton` + Rule 73 stacked CTAs in `KeepExternalSensorBottomSheet`, external-only `DeviceDataRepository.reconcilePairedDevices`, `DeviceManager` remote clamping to `1`, and 9-locale appreciative copy alignment with `ATT-9858`/`ATT-9881`). |
| `1.0.81` | 2026-12-01 | Lane 1 Author (`ATT-9931`, `--as agent1`) | `ATT-9931` | Gate 3 (`ATT-9988`) Rev 2 refinement of `REQ-SET-084.6` & `REQ-SET-084.7`: specified pre-swap reconciliation ordering (`reconcilePairedDevices(setOf(unpairDeviceId, candidateDeviceId))` before `swapPairedDevice`) to eliminate remote-clamping races, and gated `DeviceManager` discovery auto-pairing (`onNewDeviceFound`) via `hasPairedRemoteDevices()` on Free tier. |
| `1.0.82` | 2026-12-01 | Lane 1 Author (`ATT-9931`, `--as agent1`) | `ATT-9931` | Promoted `REQ-SET-083` (`REQ-MON-001`) and `REQ-SET-084` (`REQ-MON-002`) to `[Verified]` and synced `REQ-SET-115` citations (`KeepExternalSensorBottomSheet.kt` / `keepExternalSensorEvent`) after `118/118 PASS` across 21 Tier-1 unit/UI/contract suites, `Rule 8.5` EN/DE/PL `360.dp` Light/Dark sheet verification, live `emulator-5554` 3-internal-sensor pairing test (`CRASH_LOGCAT_CLEAN`), and evidence bundle `docs/engineering/test_evidence/tickets/ATT-9931/`. |
| `1.0.83` | 2026-12-02 | Lane 2 Author (`ATT-9858`, `--as agent1`) | `ATT-9858` | Refined and verified `REQ-SET-086` (`REQ-SET-086.4`, `REQ-SET-086.5`, added `REQ-SET-086.8`, `[Verified]`) and aligned `REQ-SET-085.3`: unified `PioneerStatusBanner`, `ActiveTierBanner`, `SupporterCorePromiseCard`, and all 5 `SupporterPlanCard`s on Option A inline top-header `[Icon + Title]` left spine (`16.dp` padding, `28.dp` banner / `30.dp` plan emblems, full-width `FlowRow` badges below plan title, 2-column price+subtitle & single-line CTA row, crisp Dark/AMOLED `Active` contrast), removed literal `"★ "` prefix from `pioneer_badge_label*` across 9/9 locales, and updated `supporter_core_invariant_body` across 9/9 locales to clarify all smartphone sensors (GPS, ATT-Fused, barometer) + 1 external BLE/ANT+ sensor free forever with unlimited external sensors unlocked by Supporter (`83/83 PASS` across 16 suites + `:app:detekt`, 5 Robolectric Light/Dark/AMOLED/`de-rDE-w360dp`/`pl 130%` + 4 live `emulator-5554` PNGs inspected via `read_file`, `CRASH_LOGCAT_COUNT=0`). |
| `1.0.84` | 2026-12-03 | Lane 3 Author (`ATT-10012`, `--as agent1`) | `ATT-10012` | Refined `REQ-SET-138.2` (`[Verified]`): placed conditional `R.string.fitness_tab_mmp` (*Power Curve (MMP)*) at index `1` (second tab, directly after *Body & Thresholds*) in `resolveFitnessHubTabs(...)`, preceding *PMC*, *HRV & Readiness*, *Wellness*, and *Cardio-Power*. |
| `1.0.85` | 2026-12-03 | Lane 3 Author (`ATT-10007`, `--as agent1`) | `ATT-10007` | Added `REQ-SET-141` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-DEX-007`, refining `REQ-SET-105.3`/`.4`) for multi-column gap-only Polar H10 offline backfill (`HR`, `RR_INTERVAL`, existing per-device `"HR (<H10>)"` / `"RR_INTERVAL (<H10>)"` with SQL identifier quoting & `<= 5_000 ms` matching), stop-time & deferred `syncPendingWorkout` parity + dual-HRM tail-dropout gap detection + `AccumulatedSensors` (`HR`, `RR_INTERVAL`), composite + per-device `"HRV_* (<H10>)"` recomputation before `ExportManager` / `CSVFileWriter`, and `WorkoutSamplesHrRrBackfillHelper` extraction (`N/A - 0 string changes`). |
| `1.0.86` | 2026-12-03 | Lane 3 Author (`ATT-10007`, `--as agent1`) | `ATT-10007` | Gate 3 (`ATT-10030`) Rev 1 refinement of `REQ-SET-141.1`–`.3`: added candidate-`SELECT` missingness-flag projection for exact no-op skipping & cell counting, `COALESCE(?, col)` non-zero guard & `!hasRrData` RR omission, distinct-`Set<String>` unique fallback guard, `@JvmOverloads` `shouldBackfill(..., deviceName)` + zero-gap `false`-on-absent guard, authoritative `Devices.db` non-H10 exclusion, `matchingH10DeviceNames.size == 1` multi-H10 disambiguation, and `SQLiteStatement.use` + `sessionSdnn` preservation. |
| `1.0.87` | 2026-12-03 | Lane 2 Author (`ATT-10007`, `--as agent1`) | `ATT-10007` | Promoted `REQ-SET-141` to `[Verified]` following Stage 4/5 construction & verification (`WorkoutSamplesHrRrBackfillHelper.kt` `335/350` LoC, `WorkoutSamplesDatabaseManager.java` `1,426/1,450` LoC, `PolarH10OfflineController.kt` `1,021/1,050` LoC, `HrvPostWorkoutRecomputer.kt` `610/620` LoC, `PolarOfflineGattCoordinator.kt` `1,497/1,497` untouched; `310/310 PASS` across 28 targeted Polar/Database/HRV/Contract suites, `0` new warnings, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10007/`). |
| `1.0.88` | 2026-12-04 | Lane 2 Author (`ATT-10052`, `--as agent1`) | `ATT-10052` | Added `REQ-SET-142` (`[Planned]`, `.1`–`.4`, `SYSREQ-DEX-005`) for built-in `Gravel` (`BSportType.BIKE`, `GravelRide`/`gravel`/`Biking`) and `Hike` (`BSportType.RUN`, `Hike`/`hike`/`Walking`) default sport types on fresh `SportType.db` v4 `onCreate()` (7 defaults, `SWIM` unseeded), atomic non-destructive `onUpgrade` (`oldVersion < 4 && newVersion >= 4`, AUTOINCREMENT preserving custom IDs `6..7`, case-insensitive localized/English/Strava deduplication), `SYSTEM_SPORT_ID_THRESHOLD = 5L` preservation, and 9/9 `values*/strings.xml` localization parity. |
| `1.0.89` | 2026-12-04 | Lane 2 Author (`ATT-10052`, `--as agent1`) | `ATT-10052` | Gate 3 (`ATT-10063`) Rev 1 refinement of `REQ-SET-142.1`–`.3`: placed `GRAVEL`/`HIKE` before `OTHER` with `ttType.getStravaName() != null` NPE guard in `getBSportTypeFromStravaName()`, replaced ASCII-only SQLite `LOWER()` with `COALESCE(is_placeholder, 0) = 0` + Java Unicode `equalsIgnoreCase` on non-blank trimmed strings (excluding `is_placeholder = 1`), unified `resolveSpeedBand()` inversion/non-finite fallback (`[4.75, 8.75]` / `[0.1, 2.0]`), and linked `SqliteSchemaParityContractTest`. |
| `1.0.90` | 2026-12-04 | Lane 2 Author (`ATT-10052`, `--as agent1`) | `ATT-10052` | Promoted `REQ-SET-142` to `[Verified]` following Stage 4/5 construction & verification (`SportTypeDatabaseManager.java` `1,118/1,150` LoC, `0` PMD violations, `:app:detekt` PASS, `88/88 PASS` across 16 targeted unit/migration/Compose/contract suites including `SqliteSchemaParityContractTest` `6/6`, `TranslationParityTest` `12/12`, `TryWithResourcesCursorAuditTest` `5/5`, `BackupMigrationCycleTest` `6/6`; live `emulator-5554` v3->v4 upgrade verified `user_version=4`, `CRASH_LOGCAT_CLEAN`, 3 PNGs inspected via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10052/`). |
| `1.0.91` | 2026-12-04 | Lane 3 Author (`ATT-6291`, `--as agent1`) | `ATT-6291` | Updated `REQ-SET-085` (retained `PIONEER_CUTOFF_TIMESTAMP = "2027-01-31 23:59:59"` per PO Decision 2026-12-04, added `TIME_START != ''` SQL guard) and `REQ-SET-086` (`REQ-SET-086.1`/`.6` active Play Console product ID `att_suppoerter_sub`, added `REQ-SET-086.9` for PBL `9.1.0` `PURCHASED && !isSuspended` verification, 3-day deduplicated `acknowledgePurchase`, `plan:<basePlanId>` `obfuscatedProfileId` tagging, `WITH_TIME_PRORATION` `SubscriptionUpdateParams`, `onResume` `refreshPurchases()` restoration with offline safety, and 9-locale `SnackbarHost` billing feedback; `[Planned]`). |
| `1.0.92` | 2026-12-04 | Lane 3 Author (`ATT-6291`, `--as agent1`) | `ATT-6291` | Gate 3 (`ATT-10067`) Rev 1 refinement of `REQ-SET-085.1`/`.3` & `REQ-SET-086.9`: added `"supporter_billing_cache"` cold-start cache + `lastKnownToken == null || matches` paid-tier preservation, in-app `ITEM_ALREADY_OWNED`/`USER_CANCELED`/error handling without browser fallback + `pendingLaunchedBasePlanId` cleanup + same-plan guard, silent `refreshPurchases()` vs `onPurchasesUpdated`/`PENDING->PURCHASED` events (`extraBufferCapacity=8, DROP_OLDEST`), dual `inFlightAckTokens`+`acknowledgedTokens`, Debug-safe empty-`OK` downgrade (`hadPlayPurchase`), single-flight dual refresh drain, Bronze sibling `"Switch"` with override mismatch guard, lazy `() -> SettingsDataStore`, and `TRIM(TIME_START) != ''` SQL parity on `getEarliestWorkoutYear()`. |
| `1.0.93` | 2026-12-04 | Lane 3 Author (`ATT-6291`, `--as agent1`) | `ATT-6291` | Promoted `REQ-SET-085` and `REQ-SET-086` to `[Verified]` following Stage 4/5 construction & verification (`SupporterTier.kt` `103/120`, `SupporterPurchaseProcessor.kt` `214/230`, `SupporterBillingClient.kt` `503/540`, `WorkoutSummariesDatabaseManager.java` `3,146/3,146` `0` LoC delta, `SettingsDataStore.kt` `1,495/1,495` untouched; `121/121 PASS` across 17 targeted monetization/database/Supporter/localization/architecture suites, `0` new compiler warnings, live `emulator-5554` EN & DE top/bottom PNGs visually verified via `read_file`, `CRASH_LOGCAT_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-6291/`). |
| `1.0.94` | 2026-12-04 | Lane 3 Author (`ATT-10008`, `--as agent1`) | `ATT-10008` | Linked regression test specification `TST-SET-143` (`[Planned]`) onto existing `[Verified]` `REQ-SET-117` (preserving `REQ-SET-105`, `REQ-SET-117`, and `REQ-EXP-053` unchanged for `Bug` `ATT-10008`: preserving non-empty live `.polar_raw.csv.gz` / salvageable `.tmp` sidecars during Polar H10 offline RR backfill). |
| `1.0.95` | 2026-12-05 | Lane 1 Author (`ATT-10018`, `--as agent1`) | `ATT-10018` | Refined and verified `REQ-SET-086.4` (`[Verified]`): promoted Fuhrpark-matched plan card (`GOLD`/`DIAMOND` when `effectiveTier.rank < matchedLeague`) on `SupporterScreen` (`SupporterScreen.kt`, `SupporterComponents.kt`) to the single full primary recommendation highlight (`1.5.dp primary` border, `primaryContainer @ 0.4f` tint, primary *Passend zu deinem Fuhrpark* / *Matches your garage* badge) while suppressing Silver's default *Empfehlung* / *Recommended* badge and primary highlight; preserved Silver's default highlight when `qualifiedLeague == NONE` or user already at/above matched league and kept `GarageLeagueDetector.queryGarageStats()` unchanged (`48/48 PASS` across 5 targeted suites, `0` new warnings, 3 Robolectric `de-rDE-w360dp` Light/Dark + 4 live `emulator-5554` DE Light & EN Dark top/bottom PNGs visually verified via `read_file`, `CRASH_LOGCAT_COUNT=0`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10018/`, `N/A - 0 string changes`). |
| `1.0.96` | 2026-12-05 | Lane 3 Author (`ATT-10037`, `--as agent1`) | `ATT-10037` | Refined and verified `REQ-SET-140.2` (`[Verified]`): replaced immediate horizontal-drag consumption (`ChartGestureDisambiguator`) on `AthleteMmpCurveCanvas` (`AthleteMmpCurveCard.kt`, `1,484/1,500` LoC) with non-trapping `detectMmpTapAndLongPressScrub` (`tap` select/toggle via `AthleteMmpMath.resolveNextTapDuration` + `longPressTimeoutMillis` continuous drag scrub with `HapticFeedbackType.LongPress`) so normal horizontal swipes over the MMP Canvas slide `AthleteProfileScreen`'s `HorizontalPager` effortlessly to adjacent tabs (`68/68 PASS` across 9 targeted suites, `:app:detekt` `0` findings, `0` new warnings, live `emulator-5554` `de` + `en` tap/toggle/swipe-left/swipe-right verified with `CRASH_COUNT=0` and 3 PNGs inspected via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10037/`, `N/A - 0 string changes`). |
| `1.0.97` | 2026-12-07 | Lane 1 Author (`ATT-10167`, `--as agent1`) | `ATT-10167` | Added `REQ-PRI-008` (`[Planned]`, `.1`–`.2`) for comprehensive V5.0.0 `privacy.md` disclosures (12 Health Connect permissions, verbatim Limited Use statement, Google Play Billing Supporter tiers, Strava/Dropbox/Google Drive `drive.file`/Open-Meteo/Skadi DEM/Mapsforge/Freizeitkarte/standalone Crashlytics/System Photo Picker) and 9-locale `url_privacy` `master` unification; refined `REQ-SET-100` (`REQ-SET-100.2`, `[Planned]`) for 12 manifest permissions, non-overlapping Health Connect `<activity-alias>` routing, cold/warm `MainActivityWithNavigation` intent handling, and 9-locale `HealthConnectRationaleSheet` (`AppModalBottomSheet`). |
| `1.0.98` | 2026-12-07 | Lane 1 Author (`ATT-10167`, `--as agent1`) | `ATT-10167` | Promoted `REQ-PRI-008` and `REQ-SET-100` (`REQ-SET-100.2`) to `[Verified]` following Stage 4/5 construction & verification (`privacy.md`, `AndroidManifest.xml`, `MainActivityWithNavigation.kt`, `ATrainingTrackerApp.kt`, `HealthConnectRationaleSheet.kt` `196/220` LoC, `values/strings.xml`, `9/9` `values*/strings_health_connect.xml`; `61/61 PASS` across 7 targeted suites incl. `PrivacyPolicyAndUrlContractTest` `3/3`, `HealthConnectAvailabilityTest` `4/4`, `MainActivityIntentLifecycleTest` `14/14`, `HealthConnectRationaleSheetTest` `4/4` `createComposeRule()`, `TranslationParityTest` `12/12`, `ArchitectureConformanceContractTest` `14/14`, `ManifestAndBuildConfigContractTest` `10/10`; live `emulator-5554` EN + DE verification with `CRASH_LOGCAT_COUNT=0` and 2 PNGs visually verified via `read_file`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10167/`). |
| `1.0.99` | 2026-12-08 | Lane 2 Author (`ATT-10324`, `--as agent1`) | `ATT-10324` | Refined `REQ-SET-100` (`REQ-SET-100.2`, `[Planned]`) to require a direct in-app full-width Material 3 `OutlinedButton` (`Icons.Default.Shield`, 9-locale `health_connect_privacy_info_cta`, `>= 48.dp` height, single-line non-wrapping at `360.dp`/`1.3x`) inside `HealthConnectSettingsDialog.kt` wired via required `onShowRationale: () -> Unit` in `ATrainingTrackerApp.kt` to open `HealthConnectRationaleSheet` without unmounting the host screen or discarding unsaved toggle state. |
| `1.0.100` | 2026-12-08 | Lane 2 Author (`ATT-10324`, `--as agent1`) | `ATT-10324` | Promoted `REQ-SET-100` (`REQ-SET-100.2`) to `[Verified]` following Stage 4/5 construction & verification (`HealthConnectSettingsDialog.kt` `460/480` LoC, `ATrainingTrackerApp.kt` `1,176/1,180` LoC, `9/9` `values*/strings_health_connect.xml`; `59/59 PASS` across 8 targeted suites incl. `HealthConnectSettingsDialogTest` `6/6` `createComposeRule()` across all 9 locales at `360.dp`/`1.3x`, `HealthConnectRationaleSheetTest` `4/4`, `HealthConnectAvailabilityTest` `4/4`, `TranslationParityTest` `12/12`, `:app:detekt` `0` unbaselined issues; live `emulator-5554` EN + DE drawer-to-rationale round-trip with `CRASH_LOGCAT_COUNT=0` and 4 PNGs visually verified via `read_file`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10324/`). |
| `1.0.101` | 2026-12-08 | Lane 1 Author (`ATT-10326`, `--as agent1`) | `ATT-10326` | Refined and verified `REQ-SET-075` (`[Verified]`): added shared configurable `knownLocationsMinStarts` (`DEFAULT_KNOWN_LOCATIONS_MIN_STARTS = 5`, clamped `1..20`, reset on *Reset to Defaults*) in `TuningPreferencesDefaults`/`TuningConfig`/`TuningPreferencesDataStore` and canonical integer `TuningSliderItem` inside `ClusterTuningSection` (`112/112` targeted tests PASS across 13 suites incl. `TuningPreferencesDataStoreClusterTest`, `ClusterTuningContractTest`, `ClusterTuningUiBehaviorTest`, `TranslationParityTest`; `:app:detekt` `0` issues; live `emulator-5554` DE & EN PNGs inspected via `read_file`, `CRASH_LOGCAT_COUNT=0`). |
| `1.0.102` | 2026-12-08 | Lane 2 Author (`ATT-10080`, `--as agent1`) | `ATT-10080` | Added `REQ-SET-143` (`[Planned]`, `.1`–`.4`, `SYSREQ-DEX-001`, `SYSREQ-DEX-005`) for configurable Golden Cheetah `SubSport` tags across all sport types (`SportType.db` `v5 -> v6` `gcSubSport text DEFAULT ''` with `MTB`/`Gravel`/`Hike` defaults, `osmRenderTheme`-preserving CRUD & `SportTypesRepository` API, 3-tier `ExportSportMapper`/`GCFileWriter` override & indoor precedence, editable `ExposedDropdownMenuBox` in `EditSportTypeDialog` + `SportTypeCard` display, and 9/9 `strings_export.xml` localization parity). |
| `1.0.103` | 2026-12-08 | Lane 2 Author (`ATT-10080`, `--as agent1`) | `ATT-10080` | Gate 3 (`ATT-10331`) Rev 1 refinement of `REQ-SET-143.1`/`.3`: kept `buildDefaultSportContentValues()` strictly v4-safe (`gcSubSport` populated in `insertSeedRow()` & `ensureSwimSportTypeExists()`), widened `backfillDefaultGcSubSports()` across all `BSportType`s with `BIKE`/`RUN` discipline guards & idempotent blank `UPDATE` clause, and specified chevron + compact clear action (`~240.dp` width budget) + `isIndoorSportType` live `supportingText` preview in `EditSportTypeDialog`. |
| `1.0.104` | 2026-12-08 | Lane 2 Author (`ATT-10080`, `--as agent1`) | `ATT-10080` | Promoted `REQ-SET-143` (`.1`–`.4`) to `[Verified]` following Stage 4/5 construction & verification (`SportTypeDatabaseManager.java` `v5 -> v6` `1,442/1,460` LoC, `SportTypeReconciliationHelper.kt` `423` LoC, `SportTypesRepository.kt` `263` LoC, `ExportSportMapper.kt` `837` LoC, `SportTypeViewModel.kt` `238` LoC, `EditSportTypeDialog.kt` `602` LoC, `SportTypesTabsScreen.kt` `692` LoC, `9/9` `values*/strings_export.xml`; `101/101 PASS` across 20 targeted unit/Compose/contract suites + `:app:detekt` `0` issues; live `emulator-5554` EN + DE verification with `CRASH_LOGCAT_COUNT=0` and 4 PNGs visually verified via `read_file`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10080/`). |
| `1.0.105` | 2026-12-09 | Lane 2 Author (`ATT-10113`, `--as agent1`) | `ATT-10113` | Added `REQ-SET-144` (`[Planned]`, `.1`–`.4`, refining `REQ-SET-112.3`, `REQ-SET-118.2`/`.3`/`.4`, `REQ-SET-129.1`) for `PolarOnlineStreamingBridge` unified `sensorStateLock` dynamic-sensor/RR synchronization (`G-02`), `PolarOfflineGattCoordinator` alias-aware ACC mutex + leaf `aliasLock` atomic merging + per-listener `multiplexerCallback` `try/catch` isolation (`G-03`), atomic `acquirePolarApi` callback installation & in-lock `releasePolarApi` state clearing (`CON-07`), and paired-only `findEnabledPolarDevice()` gate (`G-17`, `N/A - 0 string changes`). |
| `1.0.106` | 2026-12-09 | Lane 2 Author (`ATT-10113`, `--as agent1`) | `ATT-10113` | Gate 3 (`ATT-10337`) Rev 1 refinement of `REQ-SET-144.1`/`.3`/`.4`: marked `@Volatile sensorsDetached`, ordered `unregisterSensors()` to set `sensorsDetached = true` under `sensorStateLock` strictly BEFORE outside-lock `perDeviceHrvController.onDisconnect()`, gated `processPpiData()` & `dispatchRrBeat()` (with post-`onRrBeat` Dekker re-check) against 4-sensor `HRV_*` ghosts, kept `super.registerSensors()` & `isVeritySense` outside `sensorStateLock`, added `slotLock` & `PerDeviceHrvController.publishLock` at L3 / moved `accLock` to L4 in the 5-level DAG, and mandated fatal JVM `Error` rethrow in `acquirePolarApi()`. |
| `1.0.107` | 2026-12-09 | Lane 2 Author (`ATT-10113`, `--as agent1`) | `ATT-10113` | Promoted `REQ-SET-144` (`.1`–`.4`) to `[Verified]` following Stage 4/5 construction & verification (`PolarOfflineGattCoordinator.kt` `1,477/1,490` LoC, `PolarOnlineStreamingBridge.kt` `1,494/1,496` LoC, `my_btle_device.md` `v1.0.26`; `289/289 PASS` across 24 targeted Polar & Contract suites, `:app:detekt` `0` issues, `:app:assembleDebug` PASS, `0` compiler warnings on modified production files, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10113/`). |
| `1.0.108` | 2026-12-09 | Lane 2 Author (`ATT-10295`, `--as agent1`) | `ATT-10295` | Added `REQ-SET-145` (`[Planned]`, `.1`–`.4`, refining `REQ-SET-114.3`/`.4`) for Polar Verity Sense stationary arm-motion spike suppression via GYRO-absent-only `H10` fallback + `H10_MOTION_RMS_MG` energy gate, second-cycle `R(2T) >= 0.25` periodicity & 2-window cold-start confirmation, bounded `MAX_ACF_HOLD_MISSES = 2` hold, and pending Verity startup stride buffering (`N/A - 0 string changes`). |
| `1.0.109` | 2026-12-09 | Lane 2 Author (`ATT-10295`, `--as agent1`) | `ATT-10295` | Gate 3 (`ATT-10343`) Rev 1 refinement of `REQ-SET-145.1`/`.3`/AC-2: gated `useAccSteps` on `isGyroAbsentForFallback(tMs)` (eliminating stationary ACC tap stride leaks under active quiet GYRO), reset `h10StepCount`/`h10LastPeakTsMs`/`armLastPeakTsMs` in `triggerStandstillZero()`, wired `evalTsMs`-fresh `isGyroActive(evalTsMs)` for mid-run `GYRO`-dropout fallback, and aligned transient gesture rejection envelope to `1.0–2.5` cyc @ `60 spm` & `1.0–3.0` cyc @ `96 spm` (`40–120 deg/s`). |
| `1.0.110` | 2026-12-09 | Lane 2 Author (`ATT-10295`, `--as agent1`) | `ATT-10295` | Promoted `REQ-SET-145` (`.1`–`.4`) to `[Verified]` following Stage 4/5 construction & verification (`PolarLiveRunningCadenceEstimator.kt` `575/575` LoC, `PolarOnlineStreamingBridge.kt` & `ImuCadenceDsp.kt` untouched, `docs/architecture.md` `v1.0.99`; `111/111 PASS` across 6 targeted JVM/Contract suites incl. `PolarLiveRunningCadenceEstimatorTest` `9/9` with archived `2026-12-07_173436.polar_raw.csv.gz` full-session replay, `:app:detekt` `0` issues, `0` compiler warnings on modified files, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10295/`). |
| `1.0.111` | 2026-12-09 | Lane 3 Author (`ATT-10115`, `--as agent1`) | `ATT-10115` | Added `REQ-SET-147` (`[Planned]`, `.1`–`.5`, `ATT-10088`) for off-Main SQLite + atomic `_allDevices.update` + `deleteDevice`/`deleteSportType` cleanup (`CON-01`/`G-04`/`G-11`), dedicated `HandlerThread` IMU listeners (`CON-02`), lock-free raw telemetry stop + atomic rename + `CancellationException` rethrow (`CON-09`/`G-10`), `DevicesDatabaseManager` cursor safety + `v3 -> v18` upgrade parity + `SportType` placeholder/null guards (`G-07`/`RES-02`/`G-18`/`G-13`), and §2.5 encapsulation + N+1 batch hydration + `banalservice/` -> `ui/` decoupling (`ARC-01`/`G-12`). |
| `1.0.112` | 2026-12-09 | Lane 3 Author (`ATT-10115`, `--as agent1`) | `ATT-10115` | Gate 3 (`ATT-10347`) Rev 1 refinement of `REQ-SET-147.1`–`.5`: added remaining `DeviceManager` off-Main DB paths (`startSearchForPairedDevices`, `checkOrInitializeLocationDevices`, `onLiveImuTeardownComplete`, `requeueStrandedNewlyFoundDevices`) + `BANALService.setUserSelectedSportTypeId` generation/`!mIsDestroyed` guard + `CyclingPowerMetricsDevice` 4-point `mBaselineGeneration` guard; added `drainingByFileBaseName` same-file barrier & `shouldPreserveExistingLiveSidecar()` live-drain protection (`ATT-10008`); added `SmartBrakeLightDetector` null-sensor/non-joining lock guard, `AttFusedDeviceHardwareHelper` default `handler = null`, `COALESCE(is_placeholder, 0) = 0`, `notifyEquipmentLinksChanged(null)`, `DevicesDbRegistryAdapter`, `EquipmentSensorOrdering.getLegacyComparator` removal (`20 -> 17` ratchet). |
| `1.0.113` | 2026-12-09 | Lane 3 Author (`ATT-10115`, `--as agent1`) | `ATT-10115` | Promoted `REQ-SET-147` (`.1`–`.5`) to `[Verified]` following Stage 4 implementation and Stage 5 Tier 1 unit verification (`233/233` PASS across 30 targeted suites, `BASELINE_ALLOWED_UI_DB_CALLERS` ratcheted `20 -> 17`, all LoC caps met). |
| `1.0.114` | 2026-12-10 | Lane 2 Author (`ATT-10386`, `--as agent1`) | `ATT-10386` | Refined `REQ-SET-116` (`REQ-SET-116.2`, `[Implemented]`): extended `< 130.0 spm` walking suppression symmetrically to Polar H10 `VERTICAL_OSCILLATION` via shared `computeEffectiveCadenceSpm()` and `suppressVo()` (ring-buffer wrap guard, single `null` transition emission, clean 6-step post-walk recovery; `N/A - 0 string changes`). |
| `1.0.115` | 2026-12-10 | Lane 2 Author (`ATT-10386`, `--as agent1`) | `ATT-10386` | Promoted `REQ-SET-116` (`REQ-SET-116.2`) to `[Verified]` following Stage 4/5 construction & verification (`PolarH10RunningDynamicsEstimator.kt` `566/580` LoC, `docs/architecture.md` `v1.0.100`; `111/111 PASS` across 6 targeted Polar/Contract suites, `:app:detekt` `0` issues, `:app:assembleDebug` PASS, `0` new Kotlin warnings, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10386/`). |
| `1.0.116` | 2026-12-10 | Lane 3 Author (`ATT-10382`, `--as agent1`) | `ATT-10382` | Refined `REQ-SET-119` (`[Planned]`, added `REQ-SET-119.4`): introduced typed `PolarSyncFailureReason` (`SENSOR_UNREACHABLE`, `TRANSFER_TIMEOUT`, `PROTOCOL_ERROR`, `NO_RECORDING_FOUND`, `UNKNOWN`) and `PolarSyncResult` across H10/Verity controllers & `PolarRetrySyncCoordinator`, truthful stop-time banner copy (removing false "sensor was asleep" claim), and reason-specific 9-locale retry error guidance without DB schema migration. |
| `1.0.117` | 2026-12-10 | Lane 3 Author (`ATT-10382`, `--as agent1`) | `ATT-10382` | Promoted `REQ-SET-119` (`REQ-SET-119.4`) to `[Verified]` following Stage 4/5 construction & verification (`PolarSyncOutcome.kt` `148` LoC, `PolarH10OfflineController.kt` `1,132` LoC, `PolarVeritySenseOfflineController.kt` `1,484/1,500` LoC, `PolarRetrySyncCoordinator.kt` `218` LoC, `PolarH10RetrySyncBanner.kt` `542` LoC, `9/9` `values*/strings_devices.xml`; `119/119 PASS` across 7 targeted Polar/UI/Parity/Contract suites & `707/707 PASS` across 75 dependent suites, `0` Detekt diff issues, `0` new production Kotlin warnings, EN Light/Dark & DE `360.dp` Light/Dark PNGs visually verified via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10382/`). |
| `1.0.118` | 2026-12-10 | Lane 2 Author (`ATT-10359`, `--as agent1`) | `ATT-10359` | Added `REQ-SET-149` (`[Planned]`, `.1`–`.4`, skipping `148` as cross-lane collision guard for sibling `ATT-10361`) for 200 Hz Polar H10 3D sternum live `GROUND_CONTACT_BALANCE` (% L / % R) derivation, SO(3) `e_Up x e_Fwd` orientation-free parity tracking with SNR/alternation hysteresis and `< 130 spm`/standstill suppression, dynamic `PolarOnlineStreamingBridge` lifecycle (`<= 1,496 / 1,500` LoC), and H10-only `HrmSensorCapabilityHelper`/`DeviceType` gating (`Rule 8.7`: new helper filename deferred until Stage 4; `N/A - 0 string changes`). |
| `1.0.119` | 2026-12-10 | Lane 1 Author (`ATT-10359`, `--as agent1`) | `ATT-10359` | Promoted `REQ-SET-149` (`.1`–`.4`) to `[Verified]` and added `PolarH10GroundContactBalanceTracker.kt` (`226/230` LoC) to `- **Implementation**:` following rebase onto `sprint/2026-12-10_02_Spät` (`ATT-10361` sub-sample `IC`/`TO` preserved), `PolarH10RunningDynamicsEstimator.kt` (`636/650` LoC), `PolarOnlineStreamingBridge.kt` (`1,494/1,500` LoC), `HrmSensorCapabilityHelper.kt` (`125/130` LoC), `DeviceType.java` (`320/320` LoC), `139/139 PASS` across 10 targeted Tier-1 & governance contract suites (`0` new Kotlin warnings, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10359/`). |
| `1.0.120` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Added `REQ-SET-148` (`[Planned]`, `.1`–`.4`, `SYSREQ-DEX-007`/`SYSREQ-TRK-002`) for Polar offline GATT yield PMD (`ACC`/`GYRO`/`PPI`) quiescence + demand-gated resume, decoupled `>= 120 s` H10 `fetchExercise()` timeout with post-yield SQLite/HRV/export execution, bounded `Error: 303` / stalled-link disconnect-reconnect recovery with post-commit `removeExercise()`, and wrapped `TimeoutCancellationException` handling (`N/A - 0 string changes`). |
| `1.0.121` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Gate 3 (`ATT-10418`) Rev 2 refinement of `REQ-SET-148.1`/`.3`/`.4`: separated `activeSlotsStopped` vs cancelled renegotiations (preventing duplicate `stopStreaming()` deadlock), closed `acquireOfflineGattYieldLease` -> `pauseForOfflineSync` lost-resume race in `launchYieldAwarePmdStream`, placed rising-demand hooks ahead of `isBridgeInactiveForLifecycle()`, guarded `forceStopFirmwarePpi` on `!isOfflineGattYielded()`, migrated `onAccRenegotiationAborted()`, raised Phase 3a `PFTP_CLEANUP_TIMEOUT_MS >= 25_000L` (`30_000L`) with `pmdStopSettleDelayMs` & empty-`hrSamples` Phase `2 -> 3a -> 3b` flow, and tightened `PolarOnlineStreamingBridge.kt <= 1,490` LoC. |
| `1.0.122` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Promoted `REQ-SET-148` (`.1`–`.4`) to `[Verified]` following Stage 4/5 construction & verification (`PolarPmdStreamCoordinator.kt` `817/835` LoC, `PolarOnlineStreamingBridge.kt` `1,487/1,490` LoC, `PolarSyncOutcome.kt` `174/175` LoC, `PolarH10OfflineController.kt` `1,375/1,380` LoC, `my_btle_device.md` `v1.0.29`, `docs/system/*.md` synced; `700/700 PASS` across 77 `auto_gate.py` Android suites + `25/25` Python tests, `:app:detekt` `0` issues, `0` compiler warnings on modified production files, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10383/`). |
| `1.0.123` | 2026-12-10 | Lane 3 Author (`ATT-10383`, `--as agent1`) | `ATT-10383` | Stage 6 Bounce 1/5 heal & rebase onto `ATT-10359`: added `isOfflineYielded` yield-exit `stopStreaming()` in `PolarPmdStreamCoordinator.collectPmdWithAlreadyInStateRecovery()` (`829/835` LoC), added `currentCoroutineContext().ensureActive()` & parameterized `connectTimeoutMs` (`pendingConnectionTimeoutMs` for cold non-bridge Aftermath vs `stopConnectionTimeoutMs` for stop-time) in `PolarH10OfflineController.cleanupCommittedExercisesOnStrap()` (`1,377/1,380` LoC), and preserved `PolarOnlineStreamingBridge.kt` at `1,488/1,490` LoC. |
| `1.0.124` | 2026-12-11 | Lane 3 Author (`ATT-10431`, `--as agent1`) | `ATT-10431` | Aligned `REQ-SET-138.2` (`[Verified]`): documented conditional *Power Curve (MMP)* placement directly after *Body & Thresholds* within the daily-workflow sequence `[PMC (if enabled), HRV & Readiness, Wellness, Body & Thresholds, MMP (if benchmarks), Cardio-Power (if enabled)]` and aligned `REQ-SET-138` with `REQ-PRO-161` Q1–Q5 rules. |
| `1.0.125` | 2026-12-11 | Lane 3 Author (`ATT-10212`, `--as agent1`) | `ATT-10212` | Added `REQ-SET-150` (`[Planned]`, `.1`–`.4`, `ATT-10179` Finding `G-01`) for hydration-gated cold-start `SensorQuotaReconciliationManager` + `ProFeatureManager` (`hydratedEffectiveTier`, `isHydrated`, `awaitHydratedEffectiveTier`), off-Main `ioDispatcher` execution + safe `Context` + Pro-safe dismiss guard, `ProFeatureManager`/`GarageLeagueDetector` cancellation & hydration hygiene (cross-ref `ATT-10139`), and `SupporterBillingClient` `CoroutineExceptionHandler` + `runCatchingCancellable` + `PENDING` `pendingLaunchedBasePlanId` retention (`N/A - 0 string changes`). |
| `1.0.126` | 2026-12-11 | Lane 3 Author (`ATT-10212`, `--as agent1`) | `ATT-10212` | Gate 3 (`ATT-10456`) Rev 1 alignment of `REQ-SET-150.2`: explicitly specified concurrent check/confirm/dismiss serialization and symmetric non-Pro hydrated guard before unpairing on both confirmation and dismissal. |
| `1.0.127` | 2026-12-11 | Lane 2 Author (`ATT-10212`, `--as agent1`) | `ATT-10212` | Promoted `REQ-SET-150` (`.1`–`.4`) to `[Verified]` following Stage 4/5 construction & verification (`ProFeatureManager.kt` `218/255` LoC, `SensorQuotaReconciliationManager.kt` `295/300` LoC, `GarageLeagueDetector.kt` `312/315` LoC, `SupporterBillingClient.kt` `547/560` LoC, `MainActivityWithNavigation.kt` `1,334/1,340` LoC, `ATrainingTrackerApp.kt` `1,210/1,215` LoC, `TrackingTabsScreen.kt` `1,486/1,488` LoC, `DeviceListViewModel.kt` `288/292` LoC; `112/112 PASS` across 11 targeted JVM/Contract suites & `576/576 PASS` across 77 `auto_gate.py` dependent suites; `0` Detekt diff violations; live `emulator-5554` cold-start/resume/All Sensors verification with `0` crashes/StrictMode/exceptions and visually verified PNGs; `N/A - 0 string changes`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10212/`). |
| `1.0.128` | 2026-12-13 | Lane 1 Author (`ATT-10384`, `--as agent1`) | `ATT-10384` | Added `REQ-SET-151` (`[Planned]`, `.1`–`.4`) for Gradle `distribution` flavors (`play` default vs `opensource` `.opensource`), AGP 9 legacy task/path compatibility, `Opensource` GoogleServices/Crashlytics disable, side-by-side manifest authorities, `SupporterTier.OPEN_SOURCE` entitlement + `FORCE_OPEN_SOURCE` debug override, and `SupporterBillingClient` no-op (`Rule 8.7`: new flavor manifest filename deferred until Stage 4). |
| `1.0.129` | 2026-12-13 | Lane 1 Author (`ATT-10384`, `--as agent1`) | `ATT-10384` | Gate 3 (`ATT-10527`) Rev 2 alignment on `REQ-SET-151`: added `SupporterPurchaseProcessor.kt` (`isPaidPersisted` `OPEN_SOURCE` exclusion) to `- **Implementation**:`. |
| `1.0.130` | 2026-12-13 | Lane 1 Author (`ATT-10384`, `--as agent1`) | `ATT-10384` | Promoted `REQ-SET-151` (`.1`–`.4`) to `[Verified]` and grounded `app/src/opensource/AndroidManifest.xml` following Stage 4/5 verification (`343/343 PASS` on `:app:testDebugUnitTest`, `79/79 PASS` on `:app:testOpensourceDebugUnitTest`, side-by-side `com.atrainingtracker.debug` + `com.atrainingtracker.opensource.debug` live install on `emulator-5554` with `0` `INSTALL_FAILED_CONFLICTING_PROVIDER` & `CRASH_LOGCAT_COUNT=0`, 9/9 locales verified). |
| `1.0.131` | 2026-12-14 | Lane 1 Author (`ATT-10486`, `--as agent1`) | `ATT-10486` | Added `REQ-SET-152` (`[Planned]`, `.1`–`.4`) for Expert Settings Running Dynamics section (`Step Length` & `Vertical Oscillation` ON by default, 3 advanced metrics OFF), inline summaries, `(i)` educational bottom sheet, reactive 4-surface display-only gating, and 9-locale `strings_running_dynamics.xml` parity. |
| `1.0.132` | 2026-12-14 | Lane 1 Author (`ATT-10486`, `--as agent1`) | `ATT-10486` | Promoted `REQ-SET-152` (`.1`–`.4`) to `[Verified]` following Stage 4/5 construction, clean rebase onto `sprint/2026-12-14_02_Spät` (`8b2ff536`), `127/127 PASS` across 15 targeted unit/Compose/contract/localization suites (incl. `RunningDynamicsSettingsAndGatingTest` `8/8`, `TuningDesignGuidelinesContractTest` `5/5`, `TranslationParityTest` `12/12`), `Rule 8.5` EN/DE `360.dp`/`1.3x` Light/Dark + live `emulator-5554` verification (`CRASHES_COUNT=0`, `FATAL_COUNT=0`), and evidence bundle `docs/engineering/test_evidence/tickets/ATT-10486/`. |
| `1.0.133` | 2026-12-15 | Lane 3 Author (`ATT-10539`, `--as agent1`) | `ATT-10539` | Refined `REQ-SET-080` (`[Planned]`, `.2`/`.5`/`.6`): superseded `ATT-5820` collapsible accordion with direct 3-slider rendering below `HorizontalDivider` when `enabled == true` (hidden when `enabled == false`), aligned 3-sport tab row (`PrimaryScrollableTabRow(edgePadding = 0.dp)` + single-line labels), bottom navigation bar inset clearance, and 9-locale cleanup of `tuning_auto_pause_custom_thresholds_title` & `tuning_auto_pause_subtitle_format`. |
| `1.0.134` | 2026-12-16 | Lane 3 Author (`ATT-10539`, `--as agent1`) | `ATT-10539` | Promoted `REQ-SET-080` (`.2`/`.5`/`.6`) to `[Verified]` following clean rebase onto `sprint/2026-12-15_03_Nacht`, `49/49 PASS` across 7 targeted JVM/Compose/parity suites (`AutoPauseTabsScreenUiTest` `6/6`, `AutoPauseTabsScreenContractTest` `5/5`, `AutoPauseViewModelTest` `6/6`, `AutoPauseRetirementContractTest` `2/2`, `AutoPauseNavigationTest` `2/2`, `AdvancedTuningAccordionTest` `16/16`, `TranslationParityTest` `12/12`), `:app:assemblePlayDebug` PASS, 4 Robolectric (`de`/`en` Light/Dark/Enabled/Disabled) + 2 live `emulator-5554` PNGs (`<= 720px`, `<= 250 KB`) visually verified via `read_file` (`CRASHES_COUNT=0`), and evidence bundle `docs/engineering/test_evidence/tickets/ATT-10539/`. |
| `1.0.135` | 2026-12-16 | Lane 3 Author (`ATT-10564`, `--as agent1`) | `ATT-10564` | Refined and verified `REQ-SET-086` (`[Verified]`, `REQ-SET-086.5` and `REQ-PRO-161` Q1–Q5 atomicity alignment across `.1`–`.9`, `ATT-10246` PO Option 2): removed permanent free-tier promise (`forever` / `dauerhaft` / locale equivalents) from `supporter_core_invariant_body` (9 locales), `docs/store_presence/*.md` (9 locales), and `docs/guide/{en,de}/09-export-cloud-sync.md` while preserving `pioneer_thank_you_body` and `MAX_FREE_EXTERNAL_PAIRED_DEVICES = 1`; verified `50/50 PASS` (`SupporterCopyContractTest` `11/11`, `SupporterScreenLayoutUiTest` `17/17`, `PlayStoreListingContractTest` `10/10`, `TranslationParityTest` `12/12`), Robolectric PNGs visually inspected (`en` Dark, `de` Light, `pl` 130% Light), evidence bundle `docs/engineering/test_evidence/tickets/ATT-10564/`. |
| `1.0.136` | 2026-12-16 | Lane 3 Author (`ATT-10446`, `--as agent1`) | `ATT-10446` | Restructured Settings & Profiles into 7 feature-capability sections + Section 8 Traceability Archive (Q1-Q5 compliance): backfilled all 93 missing `- **Description**:` fields, decomposed bundled multi-`SHALL` descriptions into atomic single-`SHALL` sub-requirements, scrubbed Q3/Q4 violations and duplicate status badge on `REQ-SET-082`, archived `REQ-SET-014` (`[Superseded]` by `REQ-SET-075`), and reconciled Rule 8.7 symbols to authentic live Compose/Kotlin sources. |
| `1.0.137` | 2026-12-16 | Lane 2 Author (`ATT-10229`, `--as agent1`) | `ATT-10229` | Refined `REQ-SET-136` (`[Planned]`, `REQ-SET-136.6`): aligned `ZoneNumberParser` -> `LocaleNumberParser` DRY integer parsing, `Z6 < 2500 W` power zone boundary, and `MIN_KARVONEN_RESERVE = 20 bpm` HR threshold validation. |
| `1.0.138` | 2026-12-16 | Lane 2 Author (`ATT-10229`, `--as agent1`) | `ATT-10229` | Promoted `REQ-SET-136` to `[Verified]` (`ZoneNumberParserTest` `5/5`, `LocaleNumberParserTest` `3/3`, `ZoneValidatorTest` `15/15`, `HrvZoneComparisonMathTest` `22/22`, `177/177` Stage 6 warm-worktree PASS). |
| `1.0.139` | 2026-12-18 | Lane 2 Author (`ATT-10684`, `--as agent1`) | `ATT-10684` | Refined `REQ-SET-086` (`[Planned]`, updated `REQ-SET-086.9` cache metadata & added atomic `REQ-SET-086.10`, `REQ-PRO-161` Q1–Q5 compliant, with Chesterton's Fence audit): paired non-PII per-install persisted `obfuscatedAccountId` (UUID v4, `<= 64` chars, off-Main persistence) whenever `obfuscatedProfileId` (`"plan:<basePlanId>"`) is passed in `BillingFlowParams`, preserving reinstall/`pm clear` restore decoding (`N/A - 0 string changes`). |
| `1.0.140` | 2026-12-18 | Lane 2 Author (`ATT-10684`, `--as agent1`) | `ATT-10684` | Promoted `REQ-SET-086` (`REQ-SET-086.9`, `REQ-SET-086.10`) to `[Verified]` following Stage 4/5 construction & verification (`SupporterPurchaseProcessor.kt` `265/270` LoC, `SupporterBillingClient.kt` `614/620` LoC; `99/99 PASS` across 8 targeted monetization & architecture suites incl. `SupporterBillingClientTest` `20/20` & `SupporterPurchaseProcessorTest` `9/9`; `:app:detekt` `0` issues; `:app:assemblePlayDebug` PASS with `0` compiler warnings on modified files; live `emulator-5554` smoke verification confirming off-Main `obfuscated_account_id` UUID v4 persistence across cold restarts, clean `SupporterScreen` render, and `CRASH_LOGCAT_COUNT=0`; `N/A - 0 string changes`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10684/`). |
| `1.0.141` | 2026-12-20 | Lane 3 Author (`ATT-10778`, `--as agent1`) | `ATT-10778` | Refined `REQ-SET-030` (`[Planned]`, `.2`/`.4`) and `REQ-SET-064` (`[Planned]`, `.11`/`.15`–`.17`) with Chesterton's Fence audit: added multi-sport equipment (`linkedSportIds.size >= 2`) x cluster `probableSportId` intersection preserving `equipmentId` and explicit-user/single-sport/disjoint vetoes, plus 3-tier equipment/cluster-aware `EditWorkoutViewModel.updateSuggestedSportTypeNames()` proposals and refresh triggers (`N/A - 0 string changes`). |
| `1.0.142` | 2026-12-20 | Lane 3 Author (`ATT-10778`, `--as agent1`) | `ATT-10778` | Promoted `REQ-SET-030` (`.2`/`.4`) and `REQ-SET-064` (`.11`/`.15`–`.17`) to `[Verified]` following Stage 4/5 construction & verification (`EquipmentAndSportTypeDiscoveryManager.kt` `708/1500` LoC, `PostWorkoutFinalizer.kt` `829/1500` LoC, `PostTrimMetadataRecomputer.kt` `367/1500` LoC, `WorkoutClusterEngine.kt` `1614/1635` LoC, `EditWorkoutViewModel.kt` `1143/1500` LoC; `150/150 PASS` across 12 targeted Tier-1 suites via `--verify-warm`, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10778/`). |
| `1.0.143` | 2026-12-20 | Lane 3 Author (`ATT-10632`, `--as agent1`) | `ATT-10632` | Refined and kept `[Verified]` `REQ-SET-080` (`REQ-SET-080.5`/`.6`, `tier-c` `po-review-followup`): removed redundant top-of-tab description subtitle (`tuning_auto_pause_desc`) from `AutoPauseSportTabContent` in `AutoPauseTabsScreen.kt` (preserving clean `16.dp` M3 top `contentPadding` directly below the sport tab row) and removed unused `tuning_auto_pause_desc` across all 9 `values*/strings.xml` locales (`35/35 PASS` across 6 targeted JVM/Compose/parity suites incl. `AutoPauseTabsScreenUiTest` `7/7`, `AutoPauseTabsScreenContractTest` `6/6`, `TranslationParityTest` `12/12`; 4 Robolectric `de`/`en` Light/Dark PNGs visually verified via `read_file`). |
| `1.0.144` | 2026-12-21 | Interactive Fix (`ATT-10813`) | `ATT-10813` | Extended `REQ-PRI-008` (`REQ-PRI-008.5`, `[Verified]`) to remediate Google Play User Data policy rejection (*Data deletion process not specified*): added `## Data Retention and Deletion` and `### How to Submit a Data Deletion Request` to `privacy.md` (covering local deletion, Health Connect, Strava/Dropbox/Google Drive, anonymized Crashlytics retention/no-manual-deletion disclosure, Google Play Billing, and `rainer.blind@gmail.com` 30-day request instructions) and synced `privacy.md` to `master` (`PrivacyPolicyAndUrlContractTest` `4/4 PASS`). |
| `1.0.145` | 2026-12-21 | Lane 1 Author (`ATT-10826`, `--as agent1`) | `ATT-10826` | Refined and promoted `REQ-SET-085` (`[Verified]`, updated `.3`/`.4`/`.6`/`.8`, added `.9`–`.10`, with Chesterton's Fence audit): always grant temporary `PIONEER` (`isPioneerActive == true`, cold-start no-`FREE`-flash) while `now <= 2027-01-31 23:59:59 UTC` without persisting `isPioneerEarlyAdopter = true` until first pre-cutoff workout (`WorkoutRepository` -> `ProFeatureManager.notifyWorkoutPersisted`), preserve `BRONZE..DIAMOND > PIONEER > FREE` and debug `FORCE_FREE`, and align `SupporterScreen`, `ATrainingTrackerApp`, and `DevicesTabbedScreen` onto `ProFeatureManager.isPioneerActive` (`93/93 PASS` across 9 targeted unit/Compose/DB/contract suites; `N/A - 0 string changes`). |
| `1.0.146` | 2026-12-22 | Lane 2 Author (`ATT-10823`, `--as agent1`) | `ATT-10823` | Refined `REQ-SET-086` (`REQ-SET-086.9`, `[Planned]`, with Chesterton's Fence audit): switched same-subscription (`att_suppoerter_sub`) base-plan replacement mode from `WITH_TIME_PRORATION` (`1`) to `WITHOUT_PRORATION` (`3`) to fix Play Billing `code=5` `DEVELOPER_ERROR` on upgrades and downgrades/cadence switches (`N/A - 0 string changes`). |
| `1.0.147` | 2026-12-22 | Lane 2 Author (`ATT-10823`, `--as agent1`) | `ATT-10823` | Promoted `REQ-SET-086` (`REQ-SET-086.9`) to `[Verified]` following Stage 4/5 construction & verification (`SupporterPurchaseProcessor.kt` `271` LoC, `SupporterBillingClient.kt` `588` LoC, `docs/system/system_context.md` `v1.3.10`; `PlayDebug` `SupporterBillingClientTest` `21/21` + `SupporterPurchaseProcessorTest` `9/9` + `OpensourceDebug` `SupporterPurchaseProcessorTest` `9/9` + `OpensourceFlavorIsolationTest` `6/6`, `45/45` targeted PASS, `N/A - 0 string changes`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10823/`). |
| `1.0.148` | 2026-12-22 | Lane 2 Author (`ATT-10636`, `--as agent1`) | `ATT-10636` | Refined `REQ-PRI-003` (`[Planned]`, added `REQ-PRI-003.3`–`.4` with Chesterton's Fence) and `REQ-PRI-007` (`[Planned]`, added atomic `REQ-PRI-007.13`–`.19` with Chesterton's Fence): guided per-permission rationale dialog flow in `PostWorkoutReliabilityBannerHost` (`FOREGROUND_LOCATION -> BACKGROUND_LOCATION [API 29+] -> BATTERY_OPTIMIZATION [API 23+] -> NONE`), non-duplicated `PermissionRationaleSheet` copy with explicit localized App-Info path instructions on permanent denial, `PermissionOnboardingSheet` `"Allow all the time"` guidance & guided Settings fallback (`< 400` LoC preserved), and 9-locale localization parity. |
| `1.0.149` | 2026-12-22 | Lane 3 Author (`ATT-10636`, `--as agent1`) | `ATT-10636` | Promoted `REQ-PRI-003` (`REQ-PRI-003.3`–`.4`) and `REQ-PRI-007` (`REQ-PRI-007.13`–`.19`) to `[Verified]` and grounded `PermissionOnboardingHelpers.kt` (`314` LoC) + `strings_permissions.xml` (9/9 locales) following Stage 4/5 verification & Stage 6 Bounce 1/5 heal (`PermissionOnboardingSheet.kt` `374/400` LoC — clearing stale FG settings guide on `ON_RESUME` Fine grant + `DeviceLocalPermissionPrefs`/`shouldShowRationale` permanent-denial parity, `BackgroundReliabilityPromptCard.kt` `799/820` LoC, `PermissionRationaleSheet.kt` `496/520` LoC, `DeviceLocalPermissionPrefs.kt` `82/90` LoC; `80/80 PASS` across 8 targeted suites incl. `BackgroundReliabilityPromptTest` `20/20`, `OnboardingStepDedupTest` `10/10`, `TranslationParityTest` `12/12`, `TrackingDesignGuidelineComplianceUiTest` `11/11`; 4 `Rule 8.5` `de`/`en` Light/Dark PNGs `<= 720px` & `<= 250 KB` visually inspected via `read_file`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10636/`). |
| `1.0.150` | 2026-12-22 | Lane 1 Author (`ATT-10860`, `--as agent1`) | `ATT-10860` | Added `REQ-SET-153` (`[Planned]`, `.1`–`.6`, Q1–Q5 compliant) for opt-in Morning Check Health Connect export (HRV, Resting HR & Sleep), deterministic `clientRecordId` + monotonic `clientRecordVersion` upserts, partial-permission resilience, bidirectional echo-loop suppression, and 9-locale `strings_health_connect.xml` parity; amended `REQ-SET-100.5` and `REQ-PRI-008.1` (`[Planned]`, `12 -> 15` Health Connect permissions with Chesterton's Fence audit; net-new helper filenames deferred until Stage 5 per `Rule 8.7`). |
| `1.0.151` | 2026-12-22 | Lane 1 Author (`ATT-10860`, `--as agent1`) | `ATT-10860` | Promoted `REQ-SET-153` (`.1`–`.6`), `REQ-SET-100` (`.5`), and `REQ-PRI-008` (`.1`) to `[Verified]` and grounded `HealthConnectMorningCheckMapper.kt` (`289` LoC) & `HealthConnectMorningCheckExporter.kt` (`260` LoC) following Stage 4/5 construction & verification (`134/134 PASS` across 17 targeted JVM/Robolectric/Compose/contract/9-locale parity suites, `:app:detekt` `0` issues, `TrainingApplication.java` `+0` LoC, EN Dark + DE Light `Rule 8.5` PNGs visually verified via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10860/`). |
| `1.0.152` | 2026-12-22 | Lane 2 Author (`ATT-10858`, `--as agent1`) | `ATT-10858` | Added `REQ-SET-154` (`[Planned]`, `.1`–`.4`, linked to `SYSREQ-DEX-007` & `SYSREQ-TRK-002`, refining `REQ-SET-109`, `REQ-SET-110`, `REQ-SET-129`) for Verity Sense / OH1 `FEATURE_POLAR_OFFLINE_RECORDING`-only feature wait, dynamic PFTP pool-swim fallback readiness, callback-driven `isFeatureReadyAcrossAliases()` re-check in `PolarOfflineGattCoordinator`, and `<= 5 s` / `<= 5`-row leading-only BLE startup grace in `hasMissingHeartRateSamples()` (`N/A - 0 string changes`). |
| `1.0.153` | 2026-12-22 | Lane 2 Author (`ATT-10858`, `--as agent1`) | `ATT-10858` | Promoted `REQ-SET-154` (`.1`–`.4`) to `[Verified]` following Stage 4/5 construction & verification (`PolarVeritySenseOfflineController.kt` `1,494/1,500` LoC, `PolarOfflineGattCoordinator.kt` `1,480/1,485` LoC, `WorkoutSamplesDatabaseManager.java` `1,484/1,500` LoC, `WorkoutSamplesHrRrBackfillHelper.kt` `399/1,500` LoC; `134/134 PASS` across 8 targeted Polar/SQLite/contract suites + `:app:detekt` `0` issues; `N/A - 0 string changes`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10858/`). |
| `1.0.154` | 2026-12-24 | Lane 1 Author (`ATT-10841`, `--as agent1`) | `ATT-10841` | Refined `REQ-SET-085` (`[Planned]`, added `REQ-SET-085.12`, grounded `SupporterComponents.kt`, with Chesterton's Fence audit): expose `hydratedIsPermanentPioneer` / `isPermanentPioneer` (`resolveIsPermanentPioneer`) in `ProFeatureManager` with Frame-0 anti-flash safety & `FORCE_FREE` preservation, and display 9-locale `pioneer_pre_cutoff_body` (track >= 1 workout before `2027-01-31`) on 0-workout pre-cutoff `PioneerStatusBanner` while preserving `pioneer_thank_you_body` for permanent Pioneers. |
| `1.0.155` | 2026-12-24 | Lane 1 Author (`ATT-10841`, `--as agent1`) | `ATT-10841` | Promoted `REQ-SET-085` (`REQ-SET-085.12`–`.13`, Q1–Q5 atomic) to `[Verified]` following Stage 4/5 construction & verification (`ProFeatureManager.kt` `427/440` LoC, `SupporterScreen.kt` `348/360` LoC, `SupporterComponents.kt` `810/820` LoC, 9/9 `values*/strings.xml`; `72/72 PASS` across 5 targeted unit/Compose/contract/9-locale parity suites: `ProFeatureManagerTest` `19/19`, `SupporterScreenLayoutUiTest` `23/23`, `SupporterTrialUiTest` `6/6`, `SupporterCopyContractTest` `12/12`, `TranslationParityTest` `12/12`; 4 Robolectric `de`/`en` Light/Dark `360dp` + 1 live `emulator-5554` PNG visually inspected via `read_file` with `CRASH_LOGCAT_COUNT=0`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10841/`). |
| `1.0.156` | 2026-12-24 | Lane 1 Author (`ATT-10903`, `--as agent1`) | `ATT-10903` | Added `REQ-SET-155` (`[Planned]`, `.1`–`.6`, Q1–Q5 atomic `SHALL`, `SYSREQ-TRK-002`/`SYSREQ-TRK-012`) and refined `REQ-SET-112` (`.3`/`.4`/`.6`) and `REQ-SET-126` (`.1`) to `[Planned]` for independent Polar Verity Sense optical PPI opt-in (`Devices.db` v20->v21, Verity default `1`), Android 13+ bridge selection matrix, independent PPI vs. ACC/GYRO stream gating, live toggle teardown/recreate, Verity-only UI placement above Live IMU with one consolidated notice, and 9-locale `strings_devices.xml` parity (`Rule 8.7`: net-new Stage 4 helper filenames deferred). |
| `1.0.157` | 2026-12-24 | Lane 1 Author (`ATT-10903`, `--as agent1`) | `ATT-10903` | Promoted `REQ-SET-155` (`.1`–`.6`), `REQ-SET-112`, and `REQ-SET-126` to `[Verified]` (grounding `DevicesDatabaseMigrationV21Helper.kt`, `PolarBridgeStreamPolicy.kt`, `EditDevicePolarSection.kt` per `Rule 8.7`) following `230/230` targeted unit, migration, Compose UI, 9-locale parity, and architectural contract tests PASS across 16 suites, `Rule 8.5` PNG audit (`en` Light/Dark API 33+/`<13`/H10 & `de-rDE-w360dp @ 130%`), SWE.3 design sync (`banal_service.md` `v1.0.60`, `my_btle_device.md` `v1.0.63`, `persistence_managers.md` `v1.0.29`), and SHA-256 evidence bundle (`docs/engineering/test_evidence/tickets/ATT-10903/`). |
| `1.0.158` | 2026-12-25 | Lane 2 Author (`ATT-10915`, `--as agent1`) | `ATT-10915` | Refined `REQ-SET-059` (`.6`–`.9`) and `REQ-SET-072` (`.3`–`.6`) to `[Planned]` (with 4-field Chesterton's Fence audits and atomic single-`SHALL` Q1–Q5 compliance) for manual workout name sovereignty across *Lieblingsstrecke* actions (*Offen*, *Create New*, existing selection) and off-Main-thread *Lieblingsorte* fallback vs. distinct saved custom name preservation on *Offen* (`N/A - 0 string changes`). |
| `1.0.159` | 2026-12-25 | Lane 2 Author (`ATT-10915`, `--as agent1`) | `ATT-10915` | Promoted `REQ-SET-059` (`.6`–`.9`) and `REQ-SET-072` (`.3`–`.6`) to `[Verified]` (`EditWorkoutViewModel.kt` `1,103 / 1,500` LoC, `EditWorkoutClusterNamingHelper.kt` `112 / 1,500` LoC, `WorkoutRepository.kt` `5,112 / 5,117` LoC, SWE.3 `workout_repository.md` `v1.0.29`; `80/80 PASS` across 8 targeted unit, Robolectric SQLite/Compose, and contract suites; `:app:detekt` `0` new violations; `N/A - 0 string changes`). |
| `1.0.160` | 2026-12-25 | Lane 1 Author (`ATT-10252`, `--as agent1`) | `ATT-10252` | Added `REQ-SET-156` (`[Planned]`, `.1`–`.5`, `ATT-10182` `G-01..G-03`, with 4-field Chesterton's Fence audit): derived `BackupWorker` active state preventing cross-provider `"automated_backups"` clobber, canonical red `REQ-UI-2807` Dropbox/Google Drive disconnect confirmation dialogs + `BackupWorker.schedule` + `try/finally` `isLoading` hygiene, Health Connect transactional Save/Cancel + permission-gated persistence + non-UI 60-day HRV backfill scope + typed IPC handling, off-Main-thread Google Drive recovery & Strava repo hydration + `applicationContext` thread safety + connected-only Strava worker scheduling, and 9-locale disconnect string parity (`Rule 8.7`: net-new Stage 4 helper filenames deferred). |
| `1.0.161` | 2026-12-25 | Lane 1 Author (`ATT-10252`, `--as agent1`) | `ATT-10252` | Promoted `REQ-SET-156` (`.1`–`.5`) to `[Verified]` and grounded `CloudDisconnectConfirmationDialog.kt` (`118` LoC) & `CloudProviderSettingsContent.kt` per `Rule 8.7` following Stage 4/5 construction & verification (`BackupWorker.kt` `171`, `DropboxSettingsDialog.kt` `239`, `GoogleDriveSettingsDialog.kt` `267`, `play/.../GoogleDriveAuthManager.kt` `204`, `HealthConnectSettingsDialog.kt` `622`, `HealthConnectHrvImporter.kt` `333`, `HealthConnectManager.kt` `411`, `StravaSettingsDialog.kt` `530`, `ExportManager.java` `568`, `9/9` `values*/strings.xml`; `106/106` PlayDebug + `6/6` Opensource PASS; `4` `Rule 8.5` PNGs visually verified via `read_file`; live `emulator-5554` verification across all 4 settings dialogs with `CRASH_LOGCAT_COUNT=0 ANR_COUNT=0`; evidence bundle `docs/engineering/test_evidence/tickets/ATT-10252/`). |
