# Living Test Specification: Maps, Polylines & Navigation

**Document ID**: `DOC-TST-MAPS`  
**Version**: 1.0.86  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

**Domain**: `maps_navigation`  
**Prefixes**: `GEO`, `MAP`, `NAV`, `ROU`  
**Scope**: Map rendering, polylines, navigation overlays, GPX track follow-me, and routing.  
**Total Tests**: 93

---

### TST-NAV-001: **Navigation Drawer Structure & Group Routing Verification** [Verified]
- **Requirement(s)**: `REQ-SET-050`
- **Component**: `AppNavigationDrawer.kt`, `NavRoutes.kt`, `NavigationDrawerAndDialogContractTest.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/navigation/NavigationDrawerAndDialogContractTest.kt` (`testDrawerStructureAndGroupPlacement`, `testDrawerExpansionAndSelectionDispatch`)
- **Jira**: ``ATT-239` / `ATT-8326``
- **Test Description**:
  1. *Drawer Structure & Group Placement (`TST-NAV-001.1`, `NavigationDrawerAndDialogContractTest.kt`)*: Verify `createDrawerGroups()` defines the 6 canonical sections (`drawer__training` "Training", `drawer__maps` "Maps", `drawer__my_stuff` "Equipment", `prefsOnlineCommunities` "Synchronization", `drawer__settings` "Settings", `drawer__info_support` "Info & Support"), placing `drawer_sport_types` ("Sport Types"), `drawer_training_zones` ("Training Zones"), and `drawer_offline_maps` ("Offline Maps", directly below `drawer_display_settings` per `ATT-9862`) in `Settings`, and `drawer_strava`, `drawer_dropbox`, `drawer_export` in `Synchronization` (`REQ-UI-397`, `REQ-UI-422`, `REQ-UI-463`, `REQ-MAP-072.4`).
  2. *Behavioral Compose UI Expansion & Item Dispatch (`TST-NAV-001.2`, `NavigationDrawerAndDialogContractTest.kt`)*: Render `AppNavigationDrawer` via `createComposeRule()` (Robolectric), expand collapsible sections, tap items (`drawer_sport_types`, `drawer_offline_maps`, `drawer_strava`, `drawer_backup_restore`), and assert `onItemSelected` emits matching item IDs (no `Class.forName("...Kt")` or `src/main` reads).

### TST-NAV-002: **Navigation Drawer Localization Terminology Verification** [Verified]
- **Requirement(s)**: `REQ-UI-112`
- **Component**: `AppNavigationDrawer.kt`, `values/strings.xml`, `values-de/strings.xml`, `NavigationDrawerAndDialogContractTest.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/navigation/NavigationDrawerAndDialogContractTest.kt` (`testDrawerTerminologyLocalization_en`, `testDrawerTerminologyLocalization_de`)
- **Jira**: ``ATT-249` / `ATT-8326``
- **Test Description**:
  1. *EN/DE Drawer Terminology Rendering (`TST-NAV-002.1`, `NavigationDrawerAndDialogContractTest.kt`)*: Render `AppNavigationDrawer` via `createComposeRule()` under `en` and `de` Robolectric qualifiers; assert section headers `"Equipment"` (EN) / `"Ausrüstung"` (DE) (`drawer__my_stuff`), `"Synchronization"` (EN) / `"Synchronisation"` (DE) (`prefsOnlineCommunities`), and expanded item `"Export"` in both EN and DE (`prefsExportTitle`, `values-de/strings.xml:308`, matching `REQ-UI-112`).

### TST-NAV-003: **Direct Config Navigation & Activity Type Selection Sheet Verification** [Verified]
- **Requirement(s)**: `REQ-SET-051`
- **Component**: `AppNavigationDrawer.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `ActivityTypeSelectionDialog.kt`, `MainActivityWithNavigation.kt`, `NavigationDrawerAndDialogContractTest.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/navigation/NavigationDrawerAndDialogContractTest.kt` (`testTrackingTabsRouteAndActivityTypeSelectionDialog`)
- **Jira**: ``ATT-258` / `ATT-8326``
- **Test Description**:
  1. *Drawer-to-ActivityType Sheet Dispatch (`TST-NAV-003.1`, `NavigationDrawerAndDialogContractTest.kt`)*: Assert `NavRoutes.toBottomSheetType(R.id.drawer_tracking_layouts) == SettingsBottomSheetType.ACTIVITY_TYPE` and `NavRoutes.fromDrawerItemId(R.id.drawer_tracking_layouts) == null`. Render `ActivityTypeSelectionDialog` via `createComposeRule()`, verify `ActivityType.values()` rows render, tap a sport row, and assert `onTypeSelected(type)` and `onDismiss()` fire.

### TST-NAV-004: **Direct Display Settings Dialog & State Parity Verification** [Verified]
2. Multiple switches can be toggled without state overwrites.
3. Host activity dynamically reflects flag and orientation changes upon dismissal.
4. Automated unit tests pass with zero regressions.]
- **Requirement(s)**: `REQ-SET-052`
- **Component**: **Direct Display Settings Dialog & State Parity Verification**
- **Jira**: ``ATT-261` / `ATT-1016``
- **Test Description**:
  1. Ensure `pref_display_options` is unset in SharedPreferences (default state).
  2. Open Navigation Drawer -> Settings -> Display.
  3. Verify all three switches ("force portrait", "keep screen on", "keep screen unlocked") appear in the ON (checked) state, matching `TrainingApplication` defaults.
  4. Toggle "keep screen on" to OFF, then toggle "keep screen unlocked" to OFF. Verify both switches remain OFF and SharedPreferences is updated with `["forcePortrait"]`.
  5. Toggle "force portrait" to OFF and dismiss dialog. Verify `MainActivityWithNavigation` dynamically clears orientation lock (`SCREEN_ORIENTATION_UNSPECIFIED`) and clears `FLAG_SHOW_WHEN_LOCKED`.
  6. Run automated regression suite `./gradlew testDebugUnitTest` including `DisplaySettingsTest`.

### TST-NAV-005: **Direct Units Settings Dialog Verification** [Verified]
- **Requirement(s)**: `REQ-SET-053`, `REQ-SET-005`
- **Component**: `AppNavigationDrawer.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `UnitsSettingsDialog.kt`, `UnitsSettingsDialogTest.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/settings/units/UnitsSettingsDialogTest.kt` (`testUnitsDialog_savePersistsSelection`, `testUnitsDialog_cancelDiscardsChanges`)
- **Jira**: ``ATT-262` / `ATT-8326``
- **Test Description**:
  1. *Modal Units Selection & Persistence (`TST-NAV-005.1`, `UnitsSettingsDialogTest.kt`)*: Assert `NavRoutes.toBottomSheetType(R.id.drawer_units) == SettingsBottomSheetType.UNITS`. Render `UnitsSettingsDialog` via `createComposeRule()` (Robolectric), select `MyUnits.IMPERIAL`, tap Save, and assert `PreferenceManager.getDefaultSharedPreferences(context).getString(TrainingApplication.SP_UNITS, null) == MyUnits.IMPERIAL.name` and `onDismiss()` fires; verify Cancel discards unsaved changes.

### TST-NAV-006: **Direct Export Settings Dialog Verification** [Verified]
- **Requirement(s)**: `REQ-SET-054`
- **Component**: `AppNavigationDrawer.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `ExportSettingsDialog.kt`, `ExportSettingsDialogTest.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/settings/export/ExportSettingsDialogTest.kt` (`testExportDialog_savePersistsToggles`, `testExportDialog_cancelDiscardsChanges`)
- **Jira**: ``ATT-264` / `ATT-8326``
- **Test Description**:
  1. *Modal Export Configuration & Persistence (`TST-NAV-006.1`, `ExportSettingsDialogTest.kt`)*: Assert `NavRoutes.toBottomSheetType(R.id.drawer_export) == SettingsBottomSheetType.EXPORT`. Render `ExportSettingsDialog` via `createComposeRule()` (Robolectric), verify TCX/GPX/Golden Cheetah JSON/CSV/FIT/Raw Sensor controls render, toggle formats, tap Save, and assert `TrainingApplication.exportTo*()` values persist and `onDismiss()` fires; verify Cancel discards changes.

### TST-NAV-007: **Declarative Navigation Drawer & Item Density Verification** [Verified]
- **Requirement(s)**: `REQ-UI-123`
- **Component**: **Declarative Navigation Drawer & Item Density Verification**
- **Jira**: ``ATT-526` / `ATT-243``
- **Test Description**:
  1. Open Navigation Drawer and verify that `AppNavigationDrawer` renders smoothly without `InflateException` or crashes.
  2. Verify that drawer item vertical spacing is compact (~40-42dp height) and fits all hubs cleanly without excessive scrolling.
  3. Verify all 5 categories (Training, Spatial, Equipment, Synchronization, System) and their navigation items route correctly to corresponding screens or dialogs.
  4. Start tracking, pause tracking, and stop tracking, verifying that the top tracking drawer item label reactively updates between "Start Tracking", "Tracking", and "Pause".
  5. Execute unit tests and run regression suite `./gradlew testDebugUnitTest`.

### TST-NAV-008: **MainActivityWithNavigation Kotlin Migration & Lifecycle Verification** [Verified]
- **Requirement(s)**: `REQ-UI-124`
- **Component**: **MainActivityWithNavigation Kotlin Migration & Lifecycle Verification**
- **Jira**: ``ATT-658``
- **Test Description**:
  1. Build debug APK (`./gradlew assembleDebug`) and verify clean compilation of `MainActivityWithNavigation.kt` with zero warnings or errors.
  2. Execute full regression unit test suite (`./gradlew testDebugUnitTest`).
  3. Verify Java-to-Kotlin interop for companion object constants (`MainActivityWithNavigation.EXTRA_RESUME_INTERRUPTED_WORKOUT`, `SELECTED_FRAGMENT_ID`, `SELECTED_FRAGMENT`).
  4. Launch `MainActivityWithNavigation` on test device:
  • Verify initial fragment loading (`TrackingTabsFragment`).
  • Open drawer and navigate between hubs/fragments (Workouts, Periods, Map, Segments, Routes, Locations, Sensors, Bikes, Shoes, Sport Types, Training Zones, Strava, Dropbox, Export).
  • Trigger modal dialogs from drawer (Units, Display Settings, Tracking Layouts / Sport Selection, Export, Search Settings).
  • Test interrupted workout resumption intent handling.
  • Test back gesture closing navigation drawer without exiting the app.

### TST-NAV-009: **Single-Activity Compose Navigation & Architectural Interop Verification** [Verified]
- **Requirement(s)**: `REQ-UI-159`
- **Component**: **Single-Activity Compose Navigation & Architectural Interop Verification**
- **Jira**: ``ATT-1083``
- **Test Description**:
  1. Verify build classpath alignment with `./gradlew :app:dependencies` asserting `androidx.core:1.15.0` strict pinning under `REQ-STB-007`.
  2. Execute automated unit test suite `MainActivityWithNavigationInteropTest.kt` verifying `@JvmField` constants, `SelectedFragment` enum, class hierarchy, and public method signatures (`navigateToDrawerItem`, `startPairing`).
  3. Verify automated unit tests asserting Compose navigation destination routing, drawer state transitions, and backstack restoration across simulated process death.
  4. Run full repository clean-room regression suite `./gradlew testDebugUnitTest`.
  5. Live physical verification on hardware device (`66020DLCR002FL`):
  • Verify application cold start directly into `NavRoutes.START_TRACKING`.
  • Open navigation drawer and navigate to each of the 21 destinations.
  • Open each settings bottom sheet (Strava, Dropbox, Export, Units, Display, Search) and verify zero status/navigation bar flicker.
  • Open soft keyboard on input sheets and verify IME insets padding (`adjustResize`).
  • Rotate device during active sensor telemetry and verify zero disconnect/rebind storms.
  • Test interrupted workout recovery notification intent launch.

### TST-MAP-010: **Zoom-Adaptive Heatmap Styling** [Verified]
- **Requirement(s)**: `REQ-MAP-016`
- **Component**: `MapContentScope.kt`, `PolylineHeatmapTileProvider.kt`, `ThermalColorLut.kt`, `PolylineHeatmapTileProviderTest.kt`, `MapHeatmapZoomAndDetailTest.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapHeatmapZoomAndDetailTest.kt` (`testMapContentScopeHeatmapDslAndZoomAdaptiveStyling`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/PolylineHeatmapTileProviderTest.kt` (`testThermalColorLutProgression_TST_MAP_058_3`, `testDynamicZoomStrokeScaling_TST_MAP_059_1`)
- **Jira**: ``ATT-437` / `ATT-8326``
- **Test Description**:
  1. *Heatmap DSL & Zoom-Adaptive Layer Styling (`TST-MAP-010.1`, `MapHeatmapZoomAndDetailTest.kt`)*: Verify `MapContentScopeImpl.collect { heatmap(...); tracks(...); markers(...) }` records heatmap, track, and marker layers, and `resolveZoomAdaptiveStyling(zoom)` transitions `trackAlpha` (`0.4f` at `<10`, `0.6f` at `<13`, `0.8f` at `<=15`, `1.0f` at `>15`) and `markerAlphaMult` (`0.0f` culled at city-scale `<13`, `0.2f` at `<=15`, `1.0f` at `>15`).
  2. *Gradient & Stroke Width Scaling (`TST-MAP-010.2`, `PolylineHeatmapTileProviderTest.kt`)*: Verify `ThermalColorLut.BLUE_STOPS` Cyan->Blue->Indigo progression and `calculateEffectiveStrokeWidth(zoom)` scaling between zoom `11/12` and `17+`.

### TST-MAP-020: **Detailed Map View Heatmap Visibility** [Verified]
- **Requirement(s)**: `REQ-MAP-018`
- **Component**: `WorkoutClusterHeatmapScreen.kt`, `MapScreenWithTrack.kt`, `InteractivePeriodMap.kt`, `PeriodMapUtils.kt`, `PolylineHeatmapTileProvider.kt`, `MapHeatmapZoomAndDetailTest.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapHeatmapZoomAndDetailTest.kt` (`testDetailedZoom13To18_clusterAndPeriodHeatmapTilesVisibleAndAlphaBounded`)
- **Jira**: ``ATT-538` / `ATT-8326``
- **Test Description**:
  1. *Detailed Zoom (13..18) Tile Rasterization & Alpha Bounds (`TST-MAP-020.1`, `MapHeatmapZoomAndDetailTest.kt`)*: Execute `PolylineHeatmapTileProvider.getTile(x, y, zoom)` across zooms `13..18` for both Workout Cluster config (`ThermalColorLut.CLASSIC_BLUE`, `useClassicStepIntensity = true`, max base alpha `<= 180/255`) and Period Detail config (`ThermalColorLut.HOT`, `PeriodMapUtils.getPeriodMapVisuals(..., isInteractive = true, zoom = 16f)`), asserting non-empty decodable 256×256 PNG tiles with non-transparent pixels within terrain-preserving alpha bounds.
  2. *Emulator GL TileOverlay Check (`TST-MAP-020.2`)*: Native Google Maps GL `TileOverlay` compositing is scoped out of JVM and verified live on `emulator-5554` (`WorkoutClusterHeatmapScreen` for `sample_workout`, `docs/engineering/walkthroughs/img/ATT-8326_cluster_heatmap.png`, zero crashes in `logcat`).

### TST-MAP-021: **Minimum Altitude Marker Spatial Positioning Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-019`
- **Component**: **Minimum Altitude Marker Spatial Positioning Verification**
- **Jira**: ``ATT-594``
- **Test Description**: 1. Execute `LiveWorkoutSessionTest` to verify that starting without GPS fix anchors `minPos` to the first valid GPS fix at baseline altitude. 2. Simulate multi-sensor live tracking with barometric and GPS altitude; verify that non-best GPS altitude dips do not contaminate `min` or `minPos`. 3. Open a workout map view and verify that `ic_altitude_min` is positioned at the lowest geographic elevation point (e.g. trailhead), matching the minimum point on the elevation chart.

### TST-MAP-022: **Authoritative Max Line Distance & Apex Coordinate Integrity** [Verified]
- **Requirement(s)**: `REQ-MAP-020`
- **Component**: **Authoritative Max Line Distance & Apex Coordinate Integrity**
- **Jira**: ``ATT-611``
- **Test Description**: 1. Verify `SpeedAndLocationDevice` instantiates `mLineDistanceSensor` as `MySensor<Double>` and does not alter initial value upon `RESET_ACCUMULATORS_INTENT`. 2. Simulate live workout tracking with branching trajectory (short spur vs long return); verify `LiveWorkoutSession` anchors line distance directly to `startLatLng`. 3. Simulate `finalizeLiveSession()` and verify apex coordinate and max line distance are derived deterministically from the recorded polyline geometry. 4. Verify existing workouts with corrupted or missing apex coordinates self-heal to the true maximum displacement point on the track.

### TST-MAP-023: **Dark Mode Map Styling, Vector Tile Configuration & Anti-Flash Surface Mask Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-021`
- **Component**: **Dark Mode Map Styling, Vector Tile Configuration & Anti-Flash Surface Mask Verification**
- **Jira**: ``ATT-1266`, `ATT-1479`, `ATT-1536`, `ATT-1537`, `ATT-1538`, `ATT-1539`, `ATT-1553`, `ATT-1555``
- **Test Description**: 1. Unit Test Map Style JSON Validation: Verify `map_style_dark.json` is valid JSON, background `#121212`, water `#0A1118`, POI labels hidden, road styling defined, text labels `#9E9E9E`, singleton caching returns identical instance, and corrupt JSON safely falls back to unstyled `MapType.NORMAL`.\<br\>2. Unit Test Dynamic Map Properties Resolution (`DarkMapStyleResolutionTest.kt`): Verify `resolveMapProperties(isDark, context)` returns `MapType.NORMAL` with dark styling when `isDark=true`, and `MapType.TERRAIN` with null styling when `isDark=false`.\<br\>3. Anti-Flash Surface Mask Verification (`DarkMapAntiFlashOverlayTest.kt`): Verify `DarkMapAntiFlashOverlay` renders an opaque `#121212` Box when `isDark=true` and `isMapLoaded=false`, and renders nothing when `isMapLoaded=true` or `isDark=false`.\<br\>4. Secondary Map Composables & Anti-Flash Audit: Verify `PathPreviewMap`, `EditKnownLocationDialog`, `WorkoutClusterComponents`, `ManualClusterScreen`, `PeriodSummaryCard`, `LapEditBottomSheet`, `ImportBackupTabsScreen`, and `ATrainingTrackerMap` adopt dynamic properties and anti-flash surface mask protection in dark mode.\<br\>5. UI & Clean-Room Regression: Verify dark mode rendering across all map components without white loading flashes and execute `./gradlew testDebugUnitTest`.

### TST-MAP-024: **Google Maps CameraUpdateFactory Initialization Resilience and Lifecycle Guarding Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-022`
- **Component**: **Google Maps CameraUpdateFactory Initialization Resilience and Lifecycle Guarding Verification**
- **Jira**: ``ATT-1579`, `ATT-2022``
- **Test Description**:
  1. *Map Readiness & Sequential Queue Recomposition Tests (`ImportBackupMapResilienceTest.kt`)*:
  • Verify that when `isMapLoaded == false`, camera animation/movement is deferred even if `bounds != null`.
  • Verify that when `isMapLoaded == true` and `bounds != null`, camera framing execution occurs.
  • Verify that `isMapLoaded` state does NOT reset to `false` when switching items in the recovery queue once loaded (`remember`).
  • Verify that camera bounds update triggers for sequential cluster candidates in the queue (`LaunchedEffect(state, bounds, isMapLoaded)`).
  2. *Defensive Exception Handling & Fallback Framing Tests (`ImportBackupMapResilienceTest.kt`)*:
  • Verify that if `CameraUpdateFactory.newLatLngBounds` throws `NullPointerException` (uninitialized Maps renderer) or `IllegalStateException` (zero-sized layout view), the exception is caught without crashing the application.
  • Verify that upon catching an exception, the fallback camera position centers on `CameraPosition.fromLatLngZoom(bounds.center, 12f)`.
  3. *Comprehensive Bounds Envelope Calculation (Track + Markers) Tests*:
  • Verify that empty or degenerate polylines yield null bounds without throwing exceptions.
  • Verify that valid multi-point decoded polylines build non-null bounds with accurate center coordinates and include `state.start`, `state.end`, and `state.apex`.
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` across all modules to verify 100% test pass rate with 0 regressions.

### TST-MAP-025: **Prominent High-Contrast Rendering for Actively Navigated Routes & Multi-Layer X-Ray Segment Synergy Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-023`
- **Component**: **Prominent High-Contrast Rendering for Actively Navigated Routes & Multi-Layer X-Ray Segment Synergy Verification**
- **Jira**: ``ATT-1841``
- **Test Description**:
  1. *Visual Hierarchy & Active Navigation Prominence Unit Tests (`MapRouteActiveNavigationTest.kt`)*:
  • When `isActiveNavigation == true`: verify `color == TTColor.RouteActiveNavigation` (`#00E676`), `width == 16f`, `zIndex == 25f`, `overlayZIndex == 45f`.
  • When `isSelected == true && !isActiveNavigation`: verify `color == TTColor.RouteSelected` (`#228B22`), `width == 10f`, `zIndex == 20f`, `overlayZIndex == 40f`.
  • When unselected: verify `color == TTColor.RouteUnselected`, `width == 6f`, `zIndex == 5f`.
  2. *Multi-Layer X-Ray Synergy Invariant Assertion (`MapRouteActiveNavigationTest.kt`)*:
  • Verify mathematically: $Z_{\text{base,passive}} (20\text{f}) < Z_{\text{base,active}} (25\text{f}) < Z_{\text{segment}} (30\text{f}) < Z_{\text{overlay,passive}} (40\text{f}) < Z_{\text{overlay,active}} (45\text{f})$.
  • Verify active overlay pattern contains alternating `Dash` and `Gap` items.
  3. *RoutesRepository Active Navigation State Tests (`RoutesRepositoryActiveNavigationTest.kt`)*:
  • Verify `activeNavigatedRouteId` defaults to `null`.
  • Verify `setActiveNavigatedRoute(42L)` emits `42L` and `setActiveNavigatedRoute(null)` emits `null`.
  4. *Directional Chevrons Geometry Tests (`MapRouteChevronsTest.kt`)*:
  • Verify `calculateBearing` computes accurate forward heading across cardinal directions.
  • Verify chevron windowing samples polyline segments without index exceptions.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-MAP-026: **Quick Route Selector from Cockpit with GPS Proximity Sorting and Automated Route Detection Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-024`
- **Component**: **Quick Route Selector from Cockpit with GPS Proximity Sorting and Automated Route Detection Verification**
- **Jira**: ``ATT-1835``
- **Test Description**:
  1. *Multi-Stage Proximity Sorting & Tie-Breaking Unit Tests (`RouteProximityRankerTest.kt`)*:
  • Tier 1: Routes starting within 250m form immediate top group.
  • Tier 2: Routes matching active sport profile take precedence over non-matching sports.
  • Tier 3: Moving athlete heading alignment ($\Delta \text{bearing} \le 45^\circ$) prioritizes eastbound routes when riding east.
  • Tier 4: Most recently ridden routes (*"Zuletzt gefahren"*) and frequently used home routes rank higher than rarely used tracks.
  • Tier 5: Fallback sorting by ascending distance and alphabetical name.
  • Null/degenerate location handling: routes ranked by recency/name when GPS is unavailable.
  2. *Adaptive Filter Chips Threshold & Clean State Tests (`RouteSelectorSheetTest.kt`)*:
  • When total route count $< 5$: Filter chips (distance, sort) are hidden.
  • When total route count $\ge 5$: Filter chips are visible and interactive.
  • Empty route collection renders empty state without crashing.
  3. *1-Tap Activation & Deselection Unit Tests (`RouteSelectorSheetTest.kt`)*:
  • Tapping a route invokes `RoutesRepository.toggleRouteSelection` / `setActiveNavigatedRoute`.
  • Tapping "Route beenden / abwählen" clears active navigation.
  4. *Automated Route Detection Engine (`RouteAutoDetector`)*:
  • Distance $\le 30\text{ m}$ for $\ge 200\text{ m}$ with heading alignment ($\Delta \theta \le 35^\circ$) triggers candidate detection.
  • Off-route or divergent heading ($\Delta \theta > 35^\circ$) does not trigger detection.
  • Prompt mode vs. seamless auto-join modes verified.
  5. *Tuning Preferences Persistence Tests (`RouteAutoDetectPreferencesTest.kt`)*:
  • `routeAutoDetectEnabled` (default: `true`), join mode (`PROMPT` vs `AUTO`), and threshold (default: `200m`) persist in `TuningPreferencesDataStore`.
  6. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify 100% parity across all 9 locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) for route selector tokens.
  7. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-MAP-027: **Automatic DEM Elevation Enrichment for Imported GPX Routes Lacking Altitude Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-025`
- **Component**: **Automatic DEM Elevation Enrichment for Imported GPX Routes Lacking Altitude Verification**
- **Jira**: ``ATT-1502``
- **Test Description**:
  1. *Deficiency Detection & Elevation Preservation Unit Tests (`GpxRouteImporterElevationTest.kt`)*:
  • Verify that a GPX file with existing non-null, non-zero elevations (`<ele>`) preserves original altitude without invoking `ElevationService`.
  • Verify that a GPX file lacking `<ele>` tags or with flat 0.0m altitude triggers `ElevationService` batch enrichment.
  2. *Batching & Query Length Protection Tests (`GpxRouteImporterElevationTest.kt`)*:
  • Verify that coordinates exceeding 100 points ($N = 250$) are chunked into 3 sequential requests of size 100, 100, and 50, preventing HTTP 414 URI Too Long errors.
  • Verify that retrieved elevations are accurately mapped to the corresponding `PathPoint.altitude` values in correct sequence.
  3. *Metrics Recalculation Tests (`GpxRouteImporterElevationTest.kt`)*:
  • Verify that `RouteSummary.elevationGain` is updated to the sum of positive elevation deltas (> 0m) after enrichment.
  4. *Resilient Offline Fallback & Circuit Breaker Tests (`GpxRouteImporterElevationTest.kt`)*:
  • Verify that network timeout, HTTP 429 rate limit, or server error (500) during enrichment does NOT throw an exception or abort the import.
  • Verify that on failure, the route imports successfully with default 0.0m altitudes and 0.0m elevation gain.
  5. *UI State & ViewModel Integration Tests (`GpxImportViewModelTest.kt`)*:
  • Verify that `GpxImportViewModel` notifies progress or loading state during enrichment and transitions to `Editing` with enriched summary and points.
  6. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify that any new user-facing enrichment strings exist across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  7. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-MAP-028: **Support Waypoints, POIs (Benches, Water, Summits) and TCX Course Points Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-026` (`REQ-MAP-026.1`..`REQ-MAP-026.3`)
- **Component**: `GpxRouteImporter.kt`, `TcxCourseParser.kt`, `WaypointDistanceCalculator.kt`, `RoutesDatabaseManager.kt`, `RouteWaypoint.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/routes/WaypointDistanceCalculatorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/GpxRouteImporterWaypointTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/TcxCourseParserTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/database/RoutesDatabaseManagerWaypointTest.kt`
- **Jira**: `ATT-58`, `ATT-10223`
- **Test Description**:
  1. *GPX Waypoint Extraction & Classification Unit Tests (`GpxRouteImporterWaypointTest.kt`)*:
  • Verify that `<wpt>` elements in GPX are extracted with latitude, longitude, elevation, name, and description.
  • Verify keyword classification into `POI_WATER`, `POI_BENCH`, `POI_SUMMIT`, `POI_FOOD`, `POI_DANGER`, `POI_VIEWPOINT`, and `GENERIC`.
  2. *TCX Course & Course Point Extraction Unit Tests (`TcxCourseParserTest.kt`)*:
  • Verify TCX XML parsing of `<Course>`, `<Trackpoint>`, and `<CoursePoint>`.
  • Verify mapping of TCX `PointType` (`Left`, `Right`, `Straight`, `Water`, `Food`, `Summit`, `Danger`) to `WaypointType`.
  3. *Distance Along Route Projection & Finite/Non-Negative Clamping Unit Tests (`TST-MAP-028.3`, `WaypointDistanceCalculatorTest.kt`)*:
  • Verify perpendicular projection of waypoints onto polyline segments and monotonic sorting within `[0, totalDistance]`.
  • Verify negative `totalDist` (`-5.0`), `NaN` `totalDist`/`originDist`, and `Infinity` bounds do not throw `IllegalArgumentException` and yield finite non-negative `distanceFromStart` values (`REQ-MAP-026.3`).
  4. *Database Schema v10 & Cascade Deletion Tests (`RoutesDatabaseManagerWaypointTest.kt`)*:
  • Verify `RoutesDbHelper` upgrades from v9 to v10 creating `route_waypoints` table.
  • Verify inserting and querying waypoints by route ID.
  • Verify deleting a route cascades and purges associated rows from `route_waypoints`.
  5. *Map Layer Marker Integration Tests (`RouteWaypointLayerTest.kt`)*:
  • Verify waypoint marker generation with appropriate `WaypointType` icons and zIndex $\ge 50\text{f}$.
  • Verify marker click dispatches detail callback.
  6. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify all new waypoint strings exist across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  7. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-MAP-029: **Persistent Climbs Database & Live ClimbPro Cockpit Sheet Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-027`
- **Component**: **Persistent Climbs Database & Live ClimbPro Cockpit Sheet Verification**
- **Jira**: ``ATT-1281``
- **Test Description**:
  1. *Climb Detection & Category Unit Tests (`ClimbDetectorTest.kt`)*:
  • Verify detection of ascents matching length $\ge 500\text{m}$, average grade $\ge 3.0\%$, and vertical gain $\ge 20\text{m}$.
  • Verify micro-dip tolerance preserving single continuous climb.
  • Verify climb category scoring (Cat 4, Cat 3, Cat 2, Cat 1, HC).
  2. *Persistent Climbs Database & Deduplication Tests (`ClimbsDatabaseManagerTest.kt`)*:
  • Verify SQLite schema creation, insertion, queries, and deletion in `Climbs.db`.
  • Verify spatial deduplication skipping or merging ascents within 50m of start and end.
  3. *Live Climb Tracking State Machine Tests (`LiveClimbsRepositoryTest.kt`)*:
  • Verify transitions: `FAR_FAR_AWAY`, `APPROACHING` ($\le 250\text{m}$), `ON_CLIMB`, and `FINISHED`.
  • Verify route navigation climb sequencing vs free riding detection.
  4. *Cockpit Sheet UI Contract & Priority Tests*:
  • Verify `LiveClimbSheet` displays real-time remaining distance, remaining elevation gain, and slope colors (`TTColor.Zone1` to `Zone5`).
  • Verify Strava Live Segment visual priority during active overlap.
  5. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify all new climb strings exist across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  6. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-MAP-030: **Visual & Auditory Turn-by-Turn Navigation Prompts, Battery Saver Wake-Up & Off-Route Alerts Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-028` (`REQ-MAP-028.1`..`REQ-MAP-028.7`)
- **Component**: `TurnByTurnNavigationEngine.kt`, `PolylineProgressTracker.kt`, `TurnByTurnNavigationRepository.kt`, `NavigationAudioAlertManager.kt`, `TurnCueDetector.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/routes/TurnByTurnNavigationEngineTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/TurnAlertTriggersTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/NavigationAudioAlertManagerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/TurnCueDetectorTest.kt`
- **Jira**: `ATT-1450`, `ATT-10223`
- **Test Description**:
  1. *Geometric Turn Detection, Neutral/Non-Finite Classification & Antimeridian Wrapping (`TST-MAP-030.1`, `TurnCueDetectorTest.kt`)*:
  • Verify turn detection for sharp, regular, and slight turns across polyline segments, noise suppression, and monotonic `distanceFromStart`.
  • Verify `classifyTurn(0f)`, `classifyTurn(-0f)`, `classifyTurn(Float.NaN)`, `classifyTurn(Float.POSITIVE_INFINITY)`, `classifyTurn(Float.NEGATIVE_INFINITY)`, sub-threshold deltas (`±10f`), and `0f` with `thresholdSlightDeg = 0f` all return `TurnDirection.STRAIGHT` (`REQ-MAP-028.7`).
  • Verify `interpolateLongitude` and `detectGeometricCues` across `±180°` antimeridian segments wrap continuously in `[-180, 180]` without Prime-Meridian distortion (`REQ-MAP-028.7`).
  2. *Windowed Out-and-Back Projection, Rejoin Reset, Safe Clamping & Scaled Hysteresis (`TST-MAP-030.2`, `TurnByTurnNavigationEngineTest.kt`)*:
  • Verify `APPROACHING`, `TURN_NOW` (`<= 25 m`), cue passing (`> 20 m`), 3-fix off-route debounce, and default `50 m -> 30 m` recovery.
  • Verify stateful `lastSegmentIndex` windowing prevents outbound-to-return jumps on overlapping out-and-back/loop routes (even across isolated 1–2 fix GPS glitches), resets on `setActiveRoute()` and off-route rejoin, and handles negative/`NaN` `totalDist` and non-finite coordinates without throwing (`REQ-MAP-028.4`).
  • Verify scaled recovery hysteresis (`0.6 × offRouteCorridorThresholdMeters`) at `20 m` (`12 m` recovery), `50 m` (`30 m`), and `100 m` (`60 m`), plus `consecutiveOffRouteFixes` reset on any in-corridor fix `(0.6T, T]` preventing isolated glitches from triggering false off-route alarms (`REQ-MAP-028.4`).
  3. *Repository Concurrency, Fault Containment & Consecutive Cue-ID Transition Alerts (`TST-MAP-030.3`, `TurnAlertTriggersTest.kt`)*:
  • Verify distinct approach, turn-now, off-route, back-on-route chimes, mute flag, and auto-selected vs manual route off-route behavior.
  • Verify passing Cue 1 directly into Cue 2 already within countdown (`<= 100 m`) or execution (`<= 25 m`) range fires `playApproachAlert()` and `playTurnNowAlert()` on cue-ID transitions without duplicating on steady same-cue ticks (`REQ-MAP-028.5`).
  • Verify multi-threaded concurrent config/route/location emissions remain race-free and uncaught collector exceptions are contained by `CoroutineExceptionHandler` without crashing sibling collectors (`REQ-MAP-028.5`).
  4. *Outdoor-Audible Audio Stream (`§3.4`) & Thread-Safe `ToneGenerator` Lifecycle (`TST-MAP-030.4`, `NavigationAudioAlertManagerTest.kt`)*:
  • Verify default `NavigationAudioAlertManager` routes `ToneGenerator` through `AudioManager.STREAM_MUSIC` (never `STREAM_NOTIFICATION`), handles null/failing `ToneGenerator` safely on JVM (`§5.1`), suppresses post-release playback, and withstands concurrent `play*()` + `release()` stress without exceptions (`REQ-MAP-028.6`).
  5. *Cockpit HUD Banner, Battery Saver Wake-Up & Regression Suites*:
  • Verify `GeoMathTest`, `ArchitectureConformanceContractTest`, and `SystemArchitectureDesignContractTest` remain 100% green with zero regressions.

### TST-MAP-031: **"Take Me Home" Return Navigation, Remaining Distance & Elevation-Aware ETA HUD Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-029`
- **Component**: **"Take Me Home" Return Navigation, Remaining Distance & Elevation-Aware ETA HUD Verification**
- **Jira**: ``ATT-1953``
- **Test Description**:
  1. *Home Base Resolution Unit Tests (`HomeLocationResolverTest.kt`)*:
  • Verify resolving location explicitly named "Zu Hause", "Home", or "Zuhause".
  • Verify resolving location with highest hitCount for `ExtremaType.START` when name is generic.
  • Verify graceful null/empty handling when no known locations exist.
  2. *Elevation-Aware Dynamic ETA Unit Tests (`ElevationAwareEtaCalculatorTest.kt`)*:
  • Verify flat terrain ($H_{\text{climb}} = 0$) where $T = D / V$.
  • Verify climbing terrain ($H_{\text{climb}} = 300\text{m}$, $D = 5000\text{m}$) adds climbing ascent penalty ($300\text{m} / \text{VAM}$).
  • Verify downhill descent does not reduce flat travel time below zero.
  • Verify formatted clock time and duration strings.
  3. *Return Corridor Snapper Unit Tests (`ReturnCorridorSnapperTest.kt`)*:
  • Verify active route forward remaining path calculation.
  • Verify active route reverse return path calculation back to start.
  • Verify candidate route selection from `allRoutes` terminating near home.
  4. *Cockpit HUD Banner UI Contract & Priority Tests*:
  • Verify `ReturnNavigationHud` displays destination, remaining distance, remaining elevation gain, and dynamic ETA.
  • Verify 1-tap entry points in `RouteActionChipRow` and `RouteSelectorSheet`.
  5. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify all new return navigation and HUD strings exist across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  6. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-MAP-032: **[SUPERSEDED / REMOVED by ATT-2463 / TST-MAP-037] Corridor-Based Route Grouping & Differentiating Thumbnail Zoom Verification** [Implemented]
- **Requirement(s)**: `REQ-MAP-030`
- **Component**: **[SUPERSEDED / REMOVED by ATT-2463 / TST-MAP-037] Corridor-Based Route Grouping & Differentiating Thumbnail Zoom Verification**
- **Jira**: ``ATT-1954``
- **Test Description**: **SUPERSEDED & REMOVED**: Corridor-based route grouping and differentiating thumbnail zoom capabilities were removed in ATT-2463. Tests `RouteCorridorClassifierTest.kt`, `RouteBoundingBoxCalculatorTest.kt`, and `RouteCorridorUiIntegrationTest.kt` were deleted. Core geodesic calculations were migrated to `GeoUtilsTest.kt` under `TST-MAP-037`.

### TST-MAP-033: **In-Ride Fork-in-the-Road Route Selection & Decision Alerts Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-031`
- **Component**: **In-Ride Fork-in-the-Road Route Selection & Decision Alerts Verification**
- **Jira**: ``ATT-1955`, `ATT-3320`, `ATT-3326``
- **Test Description**:
  1. *Outbound Corridor Matching Unit Tests (`ForkRouteMatcherTest.kt`)*:
  • Verify tracking candidate routes within $\le 50\text{ m}$ outbound buffer for $\ge 300\text{ m}$.
  • Verify filtering out routes that diverge prior to current position or follow reverse orientation.
  2. *Divergence Vertex Detection Unit Tests (`RouteDivergenceDetectorTest.kt`)*:
  • Verify detection of divergence coordinate where candidate paths split $> 40\text{ m}$.
  • Verify remaining distance calculation $D_{\text{fork}}$ to the fork.
  • Verify relative bearing computation mapping branch vectors to Left, Straight, or Right.
  • Verify alert trigger when $0 < D_{\\text{fork}} \le 300\text{ m}$.
  3. *Autonomous Route Binding Unit Tests (`ForkNavigationRepositoryTest.kt`)*:
  • When `autoFollowUniqueRouteEnabled == true` (default): Verify auto-binding when athlete travels $\ge 50\text{ m}$ along candidate branch with cross-track error $< 25\text{ m}$ and alternative $> 50\text{ m}$, verifying immediate activation of turn-by-turn prompts (`REQ-MAP-028`) and climb guidance (`REQ-MAP-027`).
  • When `autoFollowUniqueRouteEnabled == false`: Verify auto-binding is suppressed (zero calls to `setActiveNavigatedRoute`), and the fork decision alert is dismissed cleanly (`state == null`).
  • Verify prompt dismissal when athlete deviates $> 50\text{ m}$ from all candidate routes.
  • Verify manual branch selection on `ForkDecisionCard` binds route immediately regardless of the toggle setting.
  4. *Cockpit Decision HUD Card UI Contract Tests (`ForkDecisionCardTest.kt`)*:
  • Verify card displays directional arrows, route names, distances, and elevation gains.
  • Verify 1-tap branch selection triggers route binding.
  • Verify dismiss button cleans prompt state.
  5. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify all decision card labels, direction hints, dismiss strings, and Advanced Navigation tuning strings (`tuning_auto_follow_unique_route_title`, `tuning_auto_follow_unique_route_desc`) across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  6. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.
  7. *Route Selection Provenance & Departure Auto-Unselection (`TurnAlertTriggersTest.kt`, `ForkNavigationRepositoryTest.kt`, `RoutesRepositoryActiveNavigationTest.kt`)*:
  • Verify that when active route was bound automatically (`isRouteAutoSelected == true`), triggering `isOffRoute` clears active route (`setActiveNavigatedRoute(null)`) and dismisses off-route alerts.
  • Verify that when active route was selected manually (`isRouteAutoSelected == false`), triggering `isOffRoute` retains active route selection.
  • Verify that clearing an auto-selected route upon leaving corridor re-enables candidate fork monitoring.

### TST-MAP-034: **Domain-Agnostic Scrubber Marker Synchronization & Telemetry Graph Auto-Centering Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-032`
- **Component**: **Domain-Agnostic Scrubber Marker Synchronization & Telemetry Graph Auto-Centering Verification**
- **Jira**: ``ATT-2340``
- **Test Description**:
  1. *ScrubMarkerLayer Unit & Contract Tests (`ScrubMarkerLayerTest.kt`)*:
  • Verify that when `activeScrubPoint` is provided with valid GPS coordinates, the marker is placed at `activeScrubPoint.latLng`.
  • Verify that when `activeScrubPoint` is null and `selectedDistance` is provided, the marker resolves via fallback.
  • Verify that when `point.latLng` is `(0.0, 0.0)`, no marker is rendered.
  • Verify that `isWestbound` orientation correctly reflects travel direction along the route.
  2. *ScrubberController Unit Tests (`ScrubberControllerTest.kt`)*:
  • Verify that `ScrubberController` animates camera to `point.latLng` when `activeScrubPoint` is provided.
  • Verify that coordinates at `(0.0, 0.0)` do not trigger camera animations.
  3. *MapDetailLayout Scrub Synchronization Contract Tests*:
  • Verify that `MapDetailLayout` propagates `activeScrubPoint` into `ATrainingTrackerMap`.
  • Verify that `TelemetryMetricGraph` fires `onPointSelected` with the resolved `PathPoint`.
  4. *Clean-Room Full Suite Regression*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-MAP-035: **High-Contrast Maki POI Waypoint Badges, Shelter Classification & Substring Disambiguation Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-033`
- **Component**: **High-Contrast Maki POI Waypoint Badges, Shelter Classification & Substring Disambiguation Verification**
- **Jira**: ``ATT-2461``
- **Test Description**:
  1. *GPX & TCX Heuristic Disambiguation Tests (`WaypointTypeClassificationTest.kt`)*:
  • Verify "Kreuzung Waldweg" maps to `GENERIC` (not `POI_SUMMIT`).
  • Verify "Gipfelkreuz auf dem Jusi" maps to `POI_SUMMIT`.
  • Verify "Unterstand", "Schutzhütte", "Refuge" map to `POI_SHELTER` (not `POI_BENCH` or `POI_FOOD`).
  • Verify TCX point type `"shelter"` maps to `POI_SHELTER`.
  2. *Real-World GPX Integration Test (`SchwaebischeAlbWaypointIntegrationTest.kt`)*:
  • Verify Nebelhöhle waypoint with description "Unterstand" is asserted as `WaypointType.POI_SHELTER`.
  3. *High-Contrast Badge Marker Rendering Tests (`WaypointBadgeMarkerTest.kt`)*:
  • Verify `createWaypointBadgeMarker` returns non-null `BitmapDescriptor` with category disc, white halo, and outer dark stroke for all `WaypointType`s.
  4. *Route Card Thumbnail Map Integration Tests (`RouteItemWaypointContractTest.kt`)*:
  • Verify `PathPreviewMap.kt` invokes `RouteWaypointsLayer` when `path is MapRoute && path.waypoints.isNotEmpty()`.
  5. *9-Language Localization Parity Audit (`TranslationParityTest.kt`)*:
  • Verify `waypoint_type_shelter` exists across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  6. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% pass rate.

### TST-MAP-036: **Designated Home-Base Selection, Database Migration & Substring Disambiguation Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-034`, `REQ-MAP-036`
- **Component**: **Designated Home-Base Selection, Database Migration & Substring Disambiguation Verification**
- **Jira**: ``ATT-2472, ATT-6209``
- **Test Description**:
  1. *Database Migration & Transactional Exclusivity (`KnownLocationsDatabaseManagerHomeTest.kt`)*:
  • Verify DB upgrade from v5 to v6 creates column `is_home`.
  • Verify `setHomeLocation(id)` sets `is_home = 1` for target id and clears all other rows atomically.
  • Verify `clearHomeLocation()` clears all `is_home` rows.
  • Verify `getHomeLocation()` returns designated `MyLocation` with `isHome == true`.
  2. *Home Location Resolution & False Positive Prevention (`HomeLocationResolverTest.kt`)*:
  • Verify `resolveHomeLocation` returns designated `isHome` location even if another location has higher hitCount or contains "Gasthaus".
  • Verify locations named "Rathaus" or "Gasthaus" without `isHome` designation do NOT match as home.
  • Verify fallback to highest `hitCount` (> 0) when no location has `isHome`.
  • Verify fallback to first location when all hitCounts are 0.
  3. *Repository Reactive StateFlow Tests (`KnownLocationsRepositoryTest.kt`)*:
  • Verify `setHomeLocation(id)` and `clearHomeLocation()` update reactive `locationsFlow`.
  4. *UI & Dialog Contract Tests (`KnownLocationHomeContractTest.kt`, `KnownLocationsScreenTest.kt`)*:
  • Verify `KnownLocationsScreen.kt` renders Home icon next to title and NO redundant badge when `item.isHome == true`.
  • Verify `KnownLocationCard` context menu does NOT contain set/clear home actions (`known_locations_set_home` and `known_locations_remove_home` cleanly excised per ATT-6209).
  • Verify `EditKnownLocationDialog.kt` contains Home Base toggle switch.
  5. *9-Language Localization Parity Audit (`TranslationParityTest.kt`)*:
  • Verify `known_locations_home_base`, `known_locations_home_badge`, `known_locations_set_home`, `known_locations_remove_home` across all 9 locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  6. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% pass rate.

### TST-MAP-037: **Standalone Geodesic Calculation Utilities & Flat Route List Presentation Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-035`
- **Component**: **Standalone Geodesic Calculation Utilities & Flat Route List Presentation Verification**
- **Jira**: ``ATT-2463``
- **Test Description**:
  1. *Standalone Geodesic Utilities (`GeoUtilsTest.kt`)*:
  • Verify `GeoUtils.haversineDistanceMeters` against known geographic coordinates (e.g. 0,0 to 0,1; Paris to London; antipodal/identical points).
  • Verify `GeoUtils.calculateInitialBearing` across cardinal and intercardinal bearings ($0^\circ \text{ North}, 90^\circ \text{ East}, 180^\circ \text{ South}, 270^\circ \text{ West}$) and normalized to $[0.0, 360.0)$.
  • Verify mathematical parity with callers `ForkRouteMatcher.kt` and `RouteDivergenceDetector.kt`.
  2. *Clean Flat Route List Presentation Contract (`RouteTabbedCleanLayoutTest.kt`)*:
  • Verify `RouteTabbedScreen.kt` does NOT reference `GatewayFilterChipsRow` or gateway directions.
  • Verify `RouteList.kt` does NOT accept or forward `focusedThumbnailZoomEnabled`.
  • Verify `RouteItem.kt` does NOT invoke `RouteBoundingBoxCalculator` and passes `targetBounds = null` to `PathPreviewMap`.
  3. *Excision & DataStore Tolerant Fallback (`TuningPreferencesDataStoreTest.kt`)*:
  • Verify absence of active `corridorGroupingEnabled` and `focusedThumbnailZoomEnabled` properties.
  • Verify legacy DataStore entries do not crash or throw exceptions.
  4. *9-Language Localization Parity Audit (`TranslationParityTest.kt`)*:
  • Verify obsolete gateway direction strings (`gateway_all`, `gateway_north`, etc.) and corridor preferences are completely removed across all 9 locales without dangling keys.
  5. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with 0 regressions.

### TST-MAP-038: **Known Locations: Heim-Basis Redundant Badge Excision & Start-Count Home Resolution Alignment Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-036`
- **Component**: **Known Locations: Heim-Basis Redundant Badge Excision & Start-Count Home Resolution Alignment Verification**
- **Jira**: `ATT-2629`
- **Test Description**:
  1. *Unified Home Location Candidate Resolution Hierarchy Test (`HomeLocationResolverTest.kt`, `TST-MAP-038.1`)*:
  • Verify `resolveHomeLocationId` returns designated `isHome == true` location regardless of start counts.
  • Verify fallback to highest `hitCount > 0` when no explicit home designation exists.
  • Verify fallback to first location when all hitCounts are 0.
  • Verify empty location list returns `null` safely.
  2. *Repository Effective Home Resolution & Reactive State Test (`KnownLocationsRepositoryTest.kt`, `TST-MAP-038.2`)*:
  • Verify `loadLocations()` queries database and evaluates `effectiveHomeId` via `HomeLocationResolver`.
  • Verify `KnownLocationItem.isHome` matches `loc.id == effectiveHomeId`.
  3. *UI Title Icon Retention & Badge Excision Contract Test (`KnownLocationHomeContractTest.kt`, `KnownLocationsScreenTest.kt`, `TST-MAP-038.3`)*:
  • Verify title Home icon is rendered for the resolved home location.
  • Verify "Heim-Basis" badge chip is completely excised from card layout.
  4. *9-Language Localization Parity Audit (`TranslationParityTest.kt`, `TST-MAP-038.4`)*:
  • Verify localized strings across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  5. *Clean-Room Full Suite Regression Execution (`TST-MAP-038.5`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate with zero regressions.

### TST-MAP-039: **Route Waypoint Marker Badge Diameter Optimization & Glanceability Proportional Scaling Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-037`
- **Component**: **Route Waypoint Marker Badge Diameter Optimization & Glanceability Proportional Scaling Verification**
- **Jira**: ``ATT-2628``
- **Test Description**:
  1. *Default Marker Diameter Constant & Scaling Verification (`WaypointBadgeMarkerTest.kt`)*:
  • Verify `DEFAULT_WAYPOINT_MARKER_SIZE_DP == 22`.
  • Verify `createWaypointBadgeMarker` adopts `DEFAULT_WAYPOINT_MARKER_SIZE_DP` as its default argument.
  • Verify `createWaypointBadgeMarker` calculates proportional stroke scaling with minimal crisp hairline clamping across sizes (20 dp, 22 dp, 24 dp, 32 dp).
  • Verify non-empty, valid BitmapDescriptor generation across all 10 `WaypointType`s at 22 dp.
  2. *Composable Map Layer Integration Contract Test (`RouteItemWaypointContractTest.kt`)*:
  • Verify `RouteWaypointsLayer` exposes parameter `markerSizeDp: Int = DEFAULT_WAYPOINT_MARKER_SIZE_DP`.
  • Verify `RouteWaypointsLayer` invokes `createWaypointBadgeMarker(ctx, waypoint.type, markerSizeDp)` and includes `markerSizeDp` in its remember cache key.
  3. *9-Language Localization Parity Audit (`TranslationParityTest.kt`)*:
  • Verify string resources for all waypoint types across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).
  4. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with 0 regressions.

### TST-MAP-040: **In-Ride Fork Route Detection Performance Optimization Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-038`
- **Component**: **In-Ride Fork Route Detection Performance Optimization Verification**
- **Jira**: ``ATT-2873``
- **Test Description**:
  1. *Spatial Bounding-Box Rejection Unit Tests (`ForkRouteMatcherTest.kt`)*:
  • Verify that distant routes (e.g. routes starting 500m or 10km away whose bounding box does not enclose `currentPos`) are rejected in $O(1)$ without polyline projections.
  • Verify that nearby routes whose bounding box encloses `currentPos` within the 100m margin proceed to corridor matching.
  2. *Sport-Type Filtering Unit Tests (`ForkRouteMatcherTest.kt`)*:
  • Verify that when `activeSportType = BSportType.BIKE`, running routes (`BSportType.RUN`) are filtered out.
  • Verify that generic/untagged routes (`BSportType.UNKNOWN`) and matching sport routes are retained.
  3. *Quiescent Evaluation Throttling Unit Tests (`ForkNavigationRepositoryTest.kt`)*:
  • Verify that successive location updates within $< 3000\text{ms}$ and $< 20\text{m}$ skip candidate search when no alert is active.
  • Verify that location updates $\ge 3000\text{ms}$ or displacement $\ge 20\text{m}$ trigger candidate search.
  • Verify that when an alert is active, location updates trigger evaluation on every call (1 Hz) without throttling.
  4. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate with 0 regressions.

### TST-MAP-041: **Strict "Take Me Home" Activation Decoupling, Tab Hints Gating, and Non-Displacing Overlay Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-039`
- **Component**: **Strict "Take Me Home" Activation Decoupling, Tab Hints Gating, and Non-Displacing Overlay Verification**
- **Jira**: ``ATT-2938``
- **Test Description**:
  1. *ReturnNavigationRepository Activation Mode Decoupling Unit Tests (`ReturnNavigationRepositoryTest.kt`)*:
  • Verify selecting a route terminating near home when `isTakeMeHomeMode == false` results in `isActive == false` and `hasRemainingMetrics == false`.
  • Verify calling `startTakeMeHome()` activates return metrics and resolves destination name to home with dynamic ETA.
  • Verify calling `stopTakeMeHome()` resets `isActive == false` and `hasRemainingMetrics == false`.
  2. *Lifecycle State Reset Contract Unit Tests (`ReturnNavigationRepositoryTest.kt`)*:
  • Verify when in `isTakeMeHomeMode == true`, clearing the route or stopping return navigation resets `isTakeMeHomeMode = false`, `isReverseReturn = false`, and emits `ReturnNavigationState(isActive = false)`.
  3. *SensorGridScreen Non-Displacing Overlay & Tab Gating Contract Tests (`SensorGridScreenRouteIntegrationTest.kt`)*:
  • Verify `ReturnNavigationHud` is NOT rendered inside the scrollable in-flow sensor grid `Column`.
  • Verify `ReturnNavigationHud` is hosted in top-level overlay at `Alignment.TopCenter`.
  • Verify `ReturnNavigationHud` is conditionally gated by `state.showNavigationHints`.
  4. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with 0 regressions.

### TST-MAP-042: **High-Glanceability Route Polyline Scaling and Solid Line Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-040`
- **Component**: **High-Glanceability Route Polyline Scaling and Solid Line Verification**
- **Jira**: ``ATT-2940``
- **Test Description**:
  1. *Visual Hierarchy & Polyline Dimension Unit Tests (`MapRouteActiveNavigationTest.kt`)*:
  • When `isActiveNavigation == true`: verify `width == 26f` (`MapVisualization.ROUTE_ACTIVE_NAVIGATION_WIDTH`) and `color == TTColor.RouteActiveNavigation`.
  • When `isSelected == true && !isActiveNavigation`: verify `width == 10f` (`MapVisualization.ROUTE_WIDTH`) and `color == TTColor.RouteSelected`.
  • When unselected: verify `width == 6f` (`MapVisualization.ROUTE_UNSELECTED_WIDTH`) and `color == TTColor.RouteUnselected`.
  2. *Clean Solid Polyline Pattern Nullification & Dash Overlay Preservation Tests (`MapRouteActiveNavigationTest.kt`)*:
  • When `isActiveNavigation == true`: verify `pattern == null`, eliminating dashed overlay clutter and ensuring clean solid polyline rendering.
  • When `isActiveNavigation == false`: verify `pattern != null` and contains `Dash(15f)` and `Gap(15f)`, preserving standard active route styling.
  3. *Z-Index Stacking Hierarchy Invariant Assertion (`MapRouteActiveNavigationTest.kt`)*:
  • Verify mathematically: $ROUTE\_BASE\_Z\_INDEX (20f) < ROUTE\_ACTIVE\_BASE\_Z\_INDEX (24f) < CLIMB\_Z\_INDEX (28f) < SEGMENT\_Z\_INDEX (30f) < USER\_LOCATION\_Z\_INDEX (100f)$.
  4. *MapFragmentWithTrackViewModel Active Route Propagation Tests (`MapFragmentWithTrackViewModelTest.kt`)*:
  • Verify `routesRepository.activeNavigatedRouteId` is combined into `uiState.routes`, mapping matching route with `isActiveNavigation = true` and non-matching routes with `isActiveNavigation = false`.
  5. *Route Detail & Inspection Screen Prominence Contract Tests (`RouteDetailSheetTest.kt`)*:
  • Verify `RouteDetailSheet` and `RoutesScreen` pass `selectedRoute.toMapRoute(isActiveNavigation = true)` to `RouteOnMapScreen`.
  6. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate with 0 regressions.

### TST-MAP-043: **Active Selected Route Fork Candidate Filtering & Quiescent Short-Circuit Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-041`
- **Component**: **Active Selected Route Fork Candidate Filtering & Quiescent Short-Circuit Verification**
- **Jira**: ``ATT-2942``
- **Test Description**:
  1. *ForkNavigationRepository Selected Route Candidate Filtering & Quiescent Short-Circuit Unit Tests (`ForkNavigationRepositoryTest.kt`)*:
  • Verify that when `selectedRoutes.size < 2` (0 or 1 route selected), `onLocationChanged()` immediately short-circuits and does not trigger a fork decision state even when approaching a fork.
  • Verify that when an active fork alert is present and selected routes drop below 2, `forkDecisionState` is immediately reset to `null`.
  • Verify that when 2 routes are selected and an unselected 3rd route shares the corridor, only the selected routes are evaluated and included in `forkDecisionState.branches`.
  2. *ForkRouteMatcher Selection Parameter Unit Tests (`ForkRouteMatcherTest.kt`)*:
  • Verify `ForkRouteMatcher.findCandidateRoutes(requireSelected = true)` filters out routes where `isSelected == false`.
  • Verify `ForkRouteMatcher.findCandidateRoutes(requireSelected = false)` evaluates routes regardless of `isSelected` flag, preserving backward compatibility.
  3. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with 0 regressions.

### TST-MAP-044: **Speed-Dependent Map Zoom Calibration, Lookahead Padding & Tuning Preferences Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-042`, `REQ-MAP-004`
- **Component**: **Speed-Dependent Map Zoom Calibration, Lookahead Padding & Tuning Preferences Verification**
- **Jira**: ``ATT-2946``
- **Test Description**:
  1. *Follow-Me Speed Zoom Scaling Unit Tests (`FollowMeCameraZoomTest.kt`)*:
  • Verify stationary speed ($0\text{ m/s}$ / $0\text{ km/h}$) yields base zoom ($20.0\text{f}$).
  • Verify cruising speed ($5.556\text{ m/s}$ / $20\text{ km/h}$) yields cruising zoom ($18.0\text{f}$).
  • Verify high speed ($11.111\text{ m/s}$ / $40\text{ km/h}$) yields linear scaled zoom ($16.0\text{f}$).
  • Verify `speedZoomEnabled == false` locks zoom to base zoom across all speeds.
  • Verify zoom is clamped within $[12.0\text{f}, 21.0\text{f}]$.
  • Verify tilt angle is clamped within $[0.0\text{f}, 70.0\text{f}]$.
  2. *Forward Lookahead Bottom Padding Contract Tests (`FollowMePaddingContractTest.kt`)*:
  • Verify `ATrainingTrackerMap` applies bottom content padding derived from viewport height and `mapFollowMeLookaheadPaddingPercent` during `FOLLOW_ME` mode.
  • Verify `ATrainingTrackerMap` applies `0.dp` bottom content padding in non-Follow-Me modes (`FIT_ALL`, `EXPLICIT_BOUNDS`).
  3. *DataStore & Advanced Tuning Preferences Unit Tests (`MapCameraTuningPreferencesTest.kt`)*:
  • Verify default values on `TuningConfig` for all 5 camera parameters.
  • Verify DataStore read/write persistence, flow emissions, and value range coercion.
  • Verify `resetToDefaults()` atomically restores all 5 parameters.
  4. *9-Language Localization Audit (`MapCameraLocalizationTest.kt`)*:
  • Verify all new camera string tokens exist across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions.

### TST-NAV-045: **In-Ride Fork Decision Direction Diversity & Alert Suppression Verification** [Verified]
- **Requirement(s)**: `REQ-NAV-043`
- **Component**: **In-Ride Fork Decision Direction Diversity & Alert Suppression Verification**
- **Jira**: ``ATT-2964``
- **Test Description**:
  1. *Single-Direction Divergence Suppression Tests (`RouteDivergenceDetectorTest.kt`)*:
  • Verify that when two candidate routes separate by > 40m but both classify as `ForkDirection.STRAIGHT`, `detectDivergence()` returns `null`..
  2. *Multi-Direction Divergence Activation Tests (`RouteDivergenceDetectorTest.kt`)*:
  • Verify that when candidate routes branch into at least two distinct directions (`STRAIGHT` and `RIGHT`, or `LEFT` and `RIGHT`), `detectDivergence()` returns a non-null `ForkDecisionState`..
  3. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate with zero regressions.

### TST-MAP-045: **Multi-Scale Turn Cue Detection, Spatial Heading Smoothing & Curvature Classification Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-028`
- **Component**: **Multi-Scale Turn Cue Detection, Spatial Heading Smoothing & Curvature Classification Verification**
- **Jira**: ``ATT-3494``
- **Test Description**:
  1. *Multi-Scale Sliding Window & Curvature Detection Unit Tests (`TurnCueDetectorTest.kt`)*:
  • Verify sharp 90-degree intersection turn detected via short window ($W_{\text{short}} = 12\text{--}15\text{m}$) with `TurnDirection.RIGHT` / `LEFT` and anchored within 5m of apex.
  • Verify sweeping 90-degree curve over 45m (point-to-point chords $< 20^\circ$) detected via long window ($W_{\text{long}} = 35\text{--}50\text{m}$) with single cue at apex.
  • Verify continuous gentle bends ($< 25^\circ$) emit zero false turn cues.
  • Verify circular arc with constant curvature anchors cue at median midpoint vertex.
  • Verify 180-degree mountain hairpin / switchback emits single `TurnDirection.U_TURN` cue without duplicate cues.
  • Verify short routes ($< 20\text{m}$ or $< 3$ points) return empty list safely without boundary or index exceptions.
  • Verify boundary clamps suppress cues within initial and terminal 10m.
  2. *Spatial Heading-Domain Smoothing Unit Tests (`TurnCueDetectorTest.kt`)*:
  • Verify 5-meter spatial moving average filter suppresses $\pm 3\text{m}$ high-frequency GPS zig-zag noise along straight tracks.
  • Verify sparse polyline fallback ($K < 2$ points in 5m window) safely uses raw chord bearing without division-by-zero.
  • Verify non-destructive smoothing maintains polyline coordinate precision without vertex decimation.
  3. *Performance & Zero Heap Allocation Benchmark Unit Tests (`TurnCueDetectorTest.kt`)*:
  • Verify single-pass $O(N)$ execution on 5,000-point route completes in $< 100\text{ms}$ with zero heap allocation churn.
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate with zero regressions.

### TST-MAP-046: **Forward Lookahead Camera Top Padding Inversion & Zoom Level Directional Guidance Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-044`
- **Component**: **Forward Lookahead Camera Top Padding Inversion & Zoom Level Directional Guidance Verification**
- **Jira**: ``ATT-3054``
- **Test Description**:
  1. *Follow-Me Top Padding Structural Contract Tests (`FollowMePaddingContractTest.kt`)*:
  • Verify `ATrainingTrackerMap.kt` calculates `val topPadding = if (zoomFocus == MapZoomFocus.FOLLOW_ME) maxHeight * (tuningConfig.mapFollowMeLookaheadPaddingPercent / 100f) else 0.dp`.
  • Verify `GoogleMap` receives `contentPadding = PaddingValues(top = topPadding)`.
  • Verify `bottomPadding` is removed or replaced by `topPadding`.
  2. *Padding Percentage Mathematical Tests (`FollowMePaddingContractTest.kt`)*:
  • Given a $400\text{dp}$ viewport and default $30\%$ lookahead padding, assert calculated top padding is exactly $120\text{dp}$.
  • Given non-follow-me modes (`FIT_ALL`, `EXPLICIT_BOUNDS`), assert calculated top padding is $0\text{dp}$.
  3. *9-Language Localization Audit (`MapCameraLocalizationTest.kt`)*:
  • Verify that all 11 map camera tuning string tokens exist and are non-empty across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  • Verify that `tuning_map_base_zoom_desc` and `tuning_map_cruising_zoom_desc` contain direction guidance substrings.
  • Verify that `tuning_map_lookahead_padding_title` is updated cleanly without "bottom" references.
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate with zero regressions.

### TST-MAP-047: **Automatic Active Workout Sport Type Synchronization on Route Selection (Bike / Run) Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-045`
- **Component**: **Automatic Active Workout Sport Type Synchronization on Route Selection (Bike / Run) Verification**
- **Jira**: ``ATT-3092``
- **Test Description**:
  1. *Route Selection Sport Type Auto-Synchronization Unit Tests (`RouteSelectorViewModelTest.kt`)*:
  • Verify selecting a route with `summary.bSportType == BSportType.BIKE` invokes `banalServiceRepository.setUserSelectedSportType(BSportType.BIKE)` and activates the route.
  • Verify selecting a route with `summary.bSportType == BSportType.RUN` invokes `banalServiceRepository.setUserSelectedSportType(BSportType.RUN)` and activates the route.
  • Verify selecting a route with `summary.bSportType == BSportType.UNKNOWN` does NOT invoke `banalServiceRepository.setUserSelectedSportType(...)`.
  • Verify selecting a route with `summary.bSportType == BSportType.CONFLICT` does NOT invoke `banalServiceRepository.setUserSelectedSportType(...)`.
  2. *Auto-Detected Candidate Route Sport Synchronization Unit Tests (`RouteSelectorViewModelTest.kt`)*:
  • Verify invoking `activateCandidate(routeId)` with a `BIKE` or `RUN` route sets active route and invokes `banalServiceRepository.setUserSelectedSportType(...)`.
  3. *Decoupled Route Clearing / Stop Preservation Unit Tests (`RouteSelectorViewModelTest.kt`)*:
  • Verify invoking `stopRoute()` or `clearRoute()` clears the active navigated route (`setActiveNavigatedRoute(null)`) but does NOT alter or reset the active workout sport type.
  4. *Immediate State Flow Emission Unit Tests (`BANALServiceRepositoryTest.kt`)*:
  • Verify `banalServiceRepository.setUserSelectedSportType(bSportType)` immediately sets `_bSportType.value = bSportType` synchronously in addition to invoking the service binder.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% test pass rate with zero regressions.

### TST-MAP-048: **Unified Viewport Anchor Authority & Lookahead Camera Targeting Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-046`
- **Component**: **Unified Viewport Anchor Authority & Lookahead Camera Targeting Verification**
- **Jira**: ``ATT-3102``
- **Test Description**:
  1. *Follow-Me Camera Target Mathematical Unit Tests (`FollowMeCameraTargetTest.kt`)*:
  • Verify `calculateFollowMeCameraTarget` projects target coordinate ahead of athlete along `bearing`.
  • Verify `lookaheadPaddingPercent == 0f` returns `currentLocation` unchanged.
  • Verify `viewportHeightDp <= 0f` returns `currentLocation` unchanged.
  • Verify ground offset scales inversely with zoom level ($2^Z$) and cosine of latitude.
  • Verify bearing rotation (0°, 90°, 180°, 270°) shifts target in correct cardinal direction.
  2. *Follow-Me Unified Anchor Authority Structural Contract Tests (`FollowMeUnifiedAnchorContractTest.kt`)*:
  • Verify `ATrainingTrackerMap.kt` passes `PaddingValues(0.dp)` as `contentPadding` to `GoogleMap` in `FOLLOW_ME` mode (eliminating competing padding).
  • Verify `ATrainingTrackerMap.kt` passes `lookaheadPaddingPercent` and `viewportHeightDp` to `followMeController`.
  • Verify `followMeController` in `MapBehaviors.kt` invokes `calculateFollowMeCameraTarget` to calculate camera position target.
  3. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-MAP-049: **Live Climb Continuous Linear Projection, Telemetry Metric Interpolation & Cross-Track Off-Route Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-047`
- **Component**: **Live Climb Continuous Linear Projection, Telemetry Metric Interpolation & Cross-Track Off-Route Verification**
- **Jira**: ``ATT-3174``
- **Test Description**:
  1. *Continuous Linear Projection & Metric Interpolation Unit Tests (`LiveClimbsRepositoryTest.kt`)*:
  • Verify progress calculation on sparse path points (e.g. vertices at 0m and 500m):
  - At 25% distance (125m along segment), assert `completedDist` $\approx 125.0\text{m}$, `progressFraction` $\approx 0.25\text{f}$, and altitude $\approx \text{alt}_0 + 0.25 \times (\text{alt}_1 - \text{alt}_0)$.
  - At 50% distance (250m along segment), assert `completedDist` $\approx 250.0\text{m}$, `progressFraction` $\approx 0.50\text{f}$, and altitude $\approx \text{alt}_0 + 0.50 \times (\text{alt}_1 - \text{alt}_0)$.
  - At 75% distance (375m along segment), assert `completedDist` $\approx 375.0\text{m}$, `progressFraction` $\approx 0.75\text{f}$, and altitude $\approx \text{alt}_0 + 0.75 \times (\text{alt}_1 - \text{alt}_0)$.
  • Verify instantaneous grade percentage reflects the slope of the containing segment ($\frac{\Delta \text{alt}}{\Delta \text{dist}} \times 100$).
  2. *Cross-Track Off-Route Threshold & Segment Tolerance Unit Tests (`LiveClimbsRepositoryTest.kt`)*:
  • Verify that an athlete located at the midpoint of a 180m segment with cross-track offset of 10m (distance to nearest vertex $\approx 90.5\text{m}$) remains ON-ROUTE (`state != null`).
  • Verify that an athlete with cross-track distance $> 100.0\text{m}$ (e.g. 105m perpendicular offset) triggers off-route cancellation (`state == null`).
  3. *Single-Point Geometry Fallback Unit Tests (`LiveClimbsRepositoryTest.kt`)*:
  • Verify that a climb with a single path point executes without `IndexOutOfBoundsException` and resolves metrics against $P_0$.
  4. *Full Clean-Room Regression Suite*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-MAP-050: **Follow-Me Camera Target Forward Lookahead Projection Scaling, Tilt Foreshortening Compensation & Scale Direction Transparency Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-048`
- **Component**: **Follow-Me Camera Target Forward Lookahead Projection Scaling, Tilt Foreshortening Compensation & Scale Direction Transparency Verification**
- **Jira**: ``ATT-3171``
- **Test Description**:
  1. *Mathematical Scaling Unit Tests (`FollowMeCameraTargetTest.kt`)*:
  • Verify ground offset distance scales strictly monotonically across slider range (5x from 10% to 50%, 3x from 10% to 30%).
  2. *Tilt Foreshortening Compensation Unit Tests (`FollowMeCameraTargetTest.kt`)*:
  • Verify that at `tiltAngle = 70f`, the calculated ground offset is scaled up by $\approx 2.92\times$ relative to `tiltAngle = 0f`.
  • Verify that extreme tilt angles (e.g. 90f, -10f) clamp safely to $[0^\circ, 70^\circ]$ without division by zero.
  3. *FollowMeController Contract Verification (`FollowMeUnifiedAnchorContractTest.kt`)*:
  • Verify `followMeController` passes `tiltAngle = effectiveTilt` to `calculateFollowMeCameraTarget`.
  • Verify `calculateFollowMeCameraTarget` signature includes default `tiltAngle: Float = 0f`.
  4. *Localization Parity Audit (`TranslationParityTest.kt`)*:
  • Verify 100% parity across all 9 supported locales for `tuning_map_lookahead_padding_desc` including explanatory scale direction.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-GEO-001: **Unified Polyline Progress Tracking Engine with Directional Virtual Gates and Orthogonal Segment Projection Verification** [Verified]
- **Requirement(s)**: `REQ-GEO-001`
- **Component**: **Unified Polyline Progress Tracking Engine with Directional Virtual Gates and Orthogonal Segment Projection Verification**
- **Jira**: ``ATT-3266``
- **Test Description**:
  1. *Virtual Gate Construction & Directional Crossing Unit Tests (`PolylineProgressTrackerTest.kt`)*:
  • Verify perpendicular gate calculation from start/end track vectors.
  • Verify forward gate crossing detection via 2D vector cross-product sign flip.
  • Verify rejection of reverse crossings and parallel switchback passes without cross-product sign change.
  2. *Continuous Orthogonal Segment Projection Unit Tests (`PolylineProgressTrackerTest.kt`)*:
  • Verify orthogonal projection parameter $t \in [0, 1]$ and along-track completed distance.
  • Verify geodesic cross-track error calculation and resilience to lateral GPS weaving.
  • Verify 3D linear altitude and instantaneous grade percentage interpolation.
  3. *Smooth Finish Convergence & Approach Proximity Unit Tests (`PolylineProgressTrackerTest.kt`)*:
  • Verify smooth $\lambda$-blended remaining distance convergence to exactly $0.0\text{m}$ at finish line.
  • Verify approach filtering ($D \le 250\text{m},

### TST-MAP-051: **Follow-Me Speed Zoom Smoothing, Zoom Hysteresis Deadband, and Configurable Filter Calibration Verification** [Verified]
- **Requirement(s)**: `REQ-MAP-049`
- **Component**: **Follow-Me Speed Zoom Smoothing, Zoom Hysteresis Deadband, and Configurable Filter Calibration Verification**
- **Jira**: ``ATT-3227``
- **Test Description**:
  1. *Mathematical Low-Pass Smoothing & Hysteresis Unit Tests (`FollowMeSmoothingTest.kt`)*:
  • Verify speed low-pass exponential smoothing ($\alpha = 0.10f$) smooths rapid speed spikes.
  • Verify bearing low-pass exponential smoothing with configurable alpha.
  • Verify zoom hysteresis deadband ($\Delta \text{zoom} < 0.10f$) suppresses minor zoom micro-animations.
  • Verify large speed transitions ($> 0.10f$ zoom delta) update `activeZoom` correctly.
  2. *DataStore Preference Serialization & Default Reset Unit Tests (`TuningConfigTest.kt`)*:
  • Verify `TuningConfig` initializes with `mapFollowMeSpeedSmoothingAlpha = 0.10f` and `mapFollowMeBearingSmoothingAlpha = 0.15f`.
  • Verify persistence and range clamping ($[0.02f, 0.50f]$ for speed, $[0.05f, 0.50f]$ for bearing).
  • Verify `resetToDefaults()` restores default alphas.
  3. *Advanced Settings UI Integration Contract Tests (`NavigationSectionTest.kt`)*:
  • Verify Speed Smoothing slider visibility is gated on `mapFollowMeSpeedZoomEnabled`.
  • Verify Bearing Smoothing slider renders with 9 steps ($0.05f$ to $0.50f$).
  • Verify callbacks fire on value change.
  4. *9-Language Localization Audit (`TranslationParityTest.kt`)*:
  • Verify all 4 new string tokens exist across EN, DE, ES, FR, IT, JA, NL, PL, PT.
  5. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-MAP-052: **Follow-Me Piecewise Logarithmic Zoom Calibration & UI Simplification Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-050`
- **Component**: **Follow-Me Piecewise Logarithmic Zoom Calibration & UI Simplification Verification Suite**
- **Jira**: ``ATT-3581``
- **Test Description**:
  1. *Piecewise Logarithmic Speed Zoom Unit Tests (`FollowMeCameraZoomTest.kt`)*:
  • Verify low-speed linear interpolation ($0 \le \text{speed} \le 20\text{ km/h}$): $0\text{ km/h} \to 20.0f$, $10\text{ km/h} \to 19.0f$, $20\text{ km/h} \to 18.0f$.
  • Verify high-speed logarithmic scaling ($> 20\text{ km/h}$): $30\text{ km/h} \to 17.42f$, $40\text{ km/h} \to 17.00f$, $50\text{ km/h} \to 16.68f$, $60\text{ km/h} \to 16.42f$, $80\text{ km/h} \to 16.00f$, $90\text{ km/h} \to 16.00f$ (clamped).
  • Verify `speedZoomEnabled == false` locks to `baseZoom` ($20.0f$).
  • Verify `minZoom` defaults to `16.0f` (`DEFAULT_MAP_FOLLOW_ME_MIN_ZOOM`).
  2. *Navigation Tuning UI Contract Tests (`AdvancedTuningVisualContractTest.kt`)*:
  • Verify `NavigationSection.kt` omits `tuning_map_camera_section_title` and all 7 Follow-Me camera slider items.
  • Verify remaining Navigation settings (Route Selection Radius, Cue Auto-Dismiss Duration, Turn Cue Countdown Distance, Auto-Follow Unique Route) are active.
  3. *Autonomous Camera Controller Contract Tests (`FollowMePaddingContractTest.kt`)*:
  • Verify `ATrainingTrackerMap.kt` invokes `followMeController(...)` using canonical defaults from `TuningPreferencesDefaults`.
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate across all 2,964+ unit tests.

### TST-MAP-053: **Map Polyline Memory Stability, Referential Identity & Preview Downsampling Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-051`
- **Component**: **Map Polyline Memory Stability, Referential Identity & Preview Downsampling Verification Suite**
- **Jira**: ``ATT-3690``
- **Test Description**:
  1. *Referential Identity & Constant Pattern Tests (`MapPolylineMemoryStabilityTest.kt`)*:
  • Verify that `MapTrack(type = TrackType.BEST).pattern`, `MapSegment(isDashed = true).pattern`, and `MapRoute(isActiveNavigation = false).pattern` return referentially identical (`===`) singleton `List<PatternItem>` instances across repeated property reads.
  • Verify that `RouteWithPath.toMapRoute(false).latLngs === RouteWithPath.toMapRoute(true).latLngs` and `SegmentWithPath.latLngs` share the exact same `List<LatLng>` reference (`===`).
  2. *CropWorkoutScreen Preview Downsampling Math Tests (`MapPolylineMemoryStabilityTest.kt`)*:
  • Verify that `CropWorkoutPreviewMath.downsamplePathPoints(points, maxPoints = 500)` downsamples a 10,000-point path to at most 500 points while preserving the exact first and last `PathPoint` instances.
  • Verify that paths with `<= 500` points are returned without loss.
  3. *Architectural Contract Audit (`MapPolylineMemoryStabilityTest.kt`)*:
  • Verify that `MapContentScope.kt` wraps `MappablePathLayer` loop invocations in `key(data.path.id)`.
  • Verify that `ATrainingTrackerMap.kt` does not include `content` in `remember(...)` keys of `MapContentScopeImpl`.
  • Verify that `TrackingViewModel.kt` decouples `staticMapSegmentsFlow` and `mapRoutesFlow` from 1-Hz `currentTrack` emissions.
  4. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions across all unit tests.

### TST-MAP-054: **Reactive Speed/Bearing Flow Subscription in TrackingViewModel & Continuous Follow-Me Smoothing Convergence Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-052`
- **Component**: **Reactive Speed/Bearing Flow Subscription in TrackingViewModel & Continuous Follow-Me Smoothing Convergence Verification Suite**
- **Jira**: ``ATT-3775``
- **Test Description**:
  1. *Reactive `currentSpeed` and `currentBearing` Subscription Unit Tests (`TrackingViewModelMapStateTest.kt`)*:
  • Verify that emitting a new speed on `banalServiceRepository.currentSpeed` immediately updates `viewModel.mapState.value.userSpeed` and `viewModel.uiState.value.userSpeed` when `currentTrack` is empty (`READY` mode) and when `currentTrack` is non-empty (`TRACKING` mode) without any `currentTrack` emission.
  • Verify that emitting a new bearing on `banalServiceRepository.currentBearing` immediately updates `viewModel.mapState.value.userBearing` and `viewModel.uiState.value.userBearing` without any `currentTrack` emission.
  • Verify that `null` emissions on `currentSpeed` and `currentBearing` safely reset `userSpeed` and `userBearing` to `0.0f`.
  • Verify that `staticLayers` (`mapSegments`, `mapRoutes`) preserve referential identity (`===`) across `currentSpeed` and `currentBearing` emissions (`REQ-MAP-051`).
  2. *Follow-Me EMA Convergence & Source Contract Tests (`TrackingViewModelMapStateTest.kt`)*:
  • Verify `stepFollowMeSmoothing` converges `filteredSpeed`, `filteredBearing` (including $350^\circ \to 10^\circ$ wrap-around), and `effectiveZoom` to `calculateFollowMeTargetZoom(targetSpeed)` across steady-state iterations, including low-speed (`2.5 m/s` = `9 km/h`) and high-speed (`11.11 m/s` = `40 km/h`) targets.
  • Verify `TrackingViewModel.kt` combines `banalServiceRepository.currentSpeed` and `banalServiceRepository.currentBearing` in `liveTelemetryFlow` and never reads `currentSpeed.value` or `currentBearing.value` inside `observeMapState()`.
  3. *Clean-Room Full Suite Regression Execution*:
  • Execute `./gradlew testDebugUnitTest` asserting 100% test pass rate with zero regressions.

### TST-MAP-055: **Multi-File Route Selection, Batch Import & External Multi-Share Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-053`
- **Component**: **Multi-File Route Selection, Batch Import & External Multi-Share Verification Suite**
- **Jira**: ``ATT-4049``
- **Test Description**:
  1. *All Valid Files Batch Import Test (`TST-MAP-055.1`, `RoutesViewModelTest.kt`)*:
  • Provide 3 valid route URIs.
  • Call `viewModel.importRoutesBatch(uris)`.
  • Verify progress emissions, repository insert calls (3), null progress upon completion, and `BatchImportResult(3, 0, 3)`.
  2. *Partial Failure Batch Import Test (`TST-MAP-055.2`, `RoutesViewModelTest.kt`)*:
  • Provide 2 valid URIs and 1 corrupted URI.
  • Call `viewModel.importRoutesBatch(uris)`.
  • Verify valid routes are inserted (2), corrupt file is caught, and `BatchImportResult(2, 1, 3)` is emitted.
  3. *All Files Failed Test (`TST-MAP-055.3`, `RoutesViewModelTest.kt`)*:
  • Provide 3 failing URIs.
  • Call `viewModel.importRoutesBatch(uris)`.
  • Verify zero repository inserts and `BatchImportResult(0, 3, 3)`.
  4. *Empty List Guard Test (`TST-MAP-055.4`, `RoutesViewModelTest.kt`)*:
  • Call `viewModel.importRoutesBatch(emptyList())`.
  • Verify no-op and zero state changes.
  5. *Result Reset Test (`TST-MAP-055.5`, `RoutesViewModelTest.kt`)*:
  • Call `viewModel.clearBatchImportResult()`.
  • Verify `batchImportResult` resets to null.
  6. *GpxImportViewModel Batch Handling Test (`TST-MAP-055.6`, `GpxImportViewModelTest.kt`)*:
  • Provide multi-URI list to `viewModel.handleBatchUris(uris)`.
  • Verify batch progress and success states.
  7. *9-Language Localization Audit (`TST-MAP-055.7`, `TranslationParityTest.kt`)*:
  • Verify `routes_import_progress`, `routes_import_success`, `routes_import_partial`, and `routes_import_all_failed` across all 9 locales.
  8. *Clean-Room Regression Suite Execution (`TST-MAP-055.8`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate.

### TST-MAP-056: **Batch GPX Route Import Sport Type Selection, Responsive Bottom Sheet Layout & Sequential Review Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-053`
- **Component**: **Batch GPX Route Import Sport Type Selection, Responsive Bottom Sheet Layout & Sequential Review Verification Suite**
- **Jira**: ``ATT-4372 / ATT-4430``
- **Test Description**:
  1. *RoutesViewModel Batch Import with Sport Type Override Test (`TST-MAP-056.1`, `RoutesViewModelTest.kt`)*:
  • *Given* 3 valid route URIs,
  • *When* calling `viewModel.importRoutesBatch(uris, sportType = BSportType.BIKE)`,
  • *Then* each route is inserted into `routesRepository` with `summary.bSportType == BSportType.BIKE`.
  • *When* calling `viewModel.importRoutesBatch(uris, sportType = BSportType.RUN)`,
  • *Then* `summary.bSportType == BSportType.RUN`.
  • *When* calling `viewModel.importRoutesBatch(uris, sportType = BSportType.UNKNOWN)` (and default argument),
  • *Then* `summary.bSportType == BSportType.UNKNOWN`.
  2. *GpxImportViewModel Batch Handling with Sport Type Override Test (`TST-MAP-056.2`, `GpxImportViewModelTest.kt`)*:
  • *Given* a batch of route URIs,
  • *When* calling `viewModel.handleBatchUris(uris, sportType = BSportType.BIKE)`,
  • *Then* routes are inserted into `routesRepository` with `bSportType == BSportType.BIKE`.
  • *When* calling `viewModel.handleBatchUris(uris, sportType = BSportType.UNKNOWN)`,
  • *Then* routes are inserted with `bSportType == BSportType.UNKNOWN`.
  3. *GpxImportViewModel Sequential Individual Import Flow Test (`TST-MAP-056.3`, `GpxImportViewModelTest.kt`)*:
  • *Given* 3 route URIs,
  • *When* invoking `viewModel.startIndividualImport(uris)`,
  • *Then* initial state is `ImportState.EditingIndividual(..., current = 1, total = 3)`.
  • *When* saving route 1, route 1 is inserted and state advances to `current = 2, total = 3`.
  • *When* skipping route 2, route 2 is not inserted and state advances to `current = 3, total = 3`.
  • *When* saving route 3, route 3 is inserted and state transitions to `ImportState.BatchSuccess(importedCount = 2, failedCount = 1)`.
  4. *BatchImportSportTypeDialog Component Layout, AppModalBottomSheet, FlowRow, Neutral Preselection & Canonical Order Contract Test (`TST-MAP-056.4`, `BatchImportSportTypeDialogTest.kt`)*:
  • *Given* `BatchImportSportTypeDialog.kt` source and runtime composable,
  • *When* inspected,
  • *Then* verify container uses `AppModalBottomSheet` (eliminating `AlertDialog` width constriction).
  • Verify title uses `batch_import_dialog_title_format` with formatted route count `%1$d`.
  • Verify `SingleChoiceSegmentedButtonRow` displays "Apply to all" and "Configure individually" options.
  • Verify segmented buttons use multi-line centered wrapping (`maxLines = 2`, `textAlign = TextAlign.Center`, `overflow = TextOverflow.Ellipsis`) and do NOT enforce rigid `maxLines = 1` or `softWrap = false`.
  • Verify sport selection chips in "Apply to all" mode reside in `FlowRow` with 8dp horizontal and vertical spacing (Rule 54) rather than a rigid `Row`.
  • Verify initial `selectedSport` state defaults to `BSportType.UNKNOWN` ("Other" / "Andere").
  • Verify chips are ordered as Bike, Run, Other: `listOf(BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN)` matching `EditRouteScreen.kt` and Rule 57.
  • Verify selecting "Configure individually" displays explanatory hint text (`batch_import_individual_hint`) and "Continue" button.
  • Verify clicking Cancel or close button dispatches `onDismiss`.
  • Verify clicking Confirm passes selected mode and sport type to `onConfirm`.
  5. *RoutesScreen Multi-File Flow Discrimination Contract Test (`TST-MAP-056.5`, `RoutesScreenContractTest.kt`)*:
  • *Given* file picker selection in `RoutesScreen`,
  • *When* `uris.size == 1`, verify `GpxImportActivity` launches directly without bottom sheet.
  • *When* `uris.size > 1`, verify `pendingBatchUris` is set and `BatchImportSportTypeDialog` is displayed.
  • *When* confirming "Apply to all", verify invocation of `viewModel.importRoutesBatch(uris, sportType)`.
  • *When* confirming "Configure individually", verify launch of `GpxImportActivity` with `EXTRA_INDIVIDUAL_MODE = true`.
  • *When* dismissing sheet, verify `pendingBatchUris` is cleared without importing.
  6. *9-Language Localization & Format Specifier Parity Test (`TST-MAP-056.6`, `TranslationParityTest.kt`)*:
  • *Given* all 9 canonical locales (`values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt`),
  • *When* auditing string resources,
  • *Then* verify string tokens `batch_import_dialog_title_format`, `batch_import_mode_all`, `batch_import_mode_individual`, `batch_import_individual_hint`, `batch_import_action_import`, `batch_import_action_continue`, `batch_import_individual_progress_format`, and `batch_import_skip_route` exist across all 9 locales with matching indexed positional format specifiers (`%1$d`, `%2$d`) and zero missing keys.
  7. *Clean-Room Regression Suite Execution (`TST-MAP-056.7`)*:
  • *When* executing `./gradlew testDebugUnitTest`,
  • *Then* assert 100% pass rate with zero regressions across the complete unit test suite.

### TST-MAP-057: **TurnCueDetector Dead Code Cleanup, Exact Distance Window Boundary Interpolation & Sparse-Vertex Route Geometry Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-054`, `REQ-MAP-028`
- **Component**: **TurnCueDetector Dead Code Cleanup, Exact Distance Window Boundary Interpolation & Sparse-Vertex Route Geometry Verification Suite**
- **Jira**: ``ATT-4460``
- **Test Description**:
  1. *Sparse-Vertex 90-Degree Corner Detection Unit Test (`TST-MAP-057.1`, `TurnCueDetectorTest.kt`)*:
  • Provide polyline with a 5m corner segment immediately followed by a 100m straight segment.
  • Call `TurnCueDetector.detectGeometricCues(path, config)`.
  • Verify detected turn cue at the corner apex with `TurnDirection.RIGHT` / `LEFT` and deflection angle $\approx 90^\circ$, verifying that continuous boundary interpolation at $d_{\text{cur}} + 10\text{ m}$ prevents chord dilution.
  2. *Sparse Inbound Segment Boundary Interpolation Unit Test (`TST-MAP-057.2`, `TurnCueDetectorTest.kt`)*:
  • Provide polyline with an 80m approach segment followed by a 5m corner segment and 50m exit.
  • Call `TurnCueDetector.detectGeometricCues(path, config)`.
  • Verify inbound chord is interpolated at $d_{\text{cur}} - 10\text{ m}$ along the approach segment, cleanly detecting the turn without under- or over-windowing.
  3. *Dead Code Elimination & Buffer Retirement Contract Test (`TST-MAP-057.3`, `TurnCueDetectorTest.kt`)*:
  • Verify `TurnCueDetector.kt` contains zero references to `smoothedBearings`, `calcWindowBearing`, or `inBearings`.
  • Verify `TurnCueDetectorConfig.smoothingRadiusMeters` remains defined with default value `2.5` to maintain binary and source compatibility.
  4. *Zero-Allocation Primitive Coordinate Bearing Overload Unit Test (`TST-MAP-057.4`, `RouteAutoDetectorTest.kt`)*:
  • Verify `RouteAutoDetector.computeBearing(lat1, lon1, lat2, lon2)` produces results identical to `computeBearing(LatLng(lat1, lon1), LatLng(lat2, lon2))` within $0.001^\circ$ precision across all cardinal and diagonal directions.
  5. *5,000-Point Performance & Zero Heap Allocation Benchmark Test (`TST-MAP-057.5`, `TurnCueDetectorTest.kt`)*:
  • Verify `detectGeometricCues` on a 5,000-point route completes in $< 100\text{ ms}$ with zero internal loop allocation churn.
  6. *Full Existing Test Suite Regression Execution (`TST-MAP-057.6`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate with zero regressions across all 18 existing test cases in `TurnCueDetectorTest` (`TST-MAP-045.1` - `TST-MAP-045.18`) and the entire project test suite.

### TST-GEO-002: **Equirectangular Scaled Polyline Projection, Orthogonal Virtual Gates & Windowed Out-and-Back Route Progress Tracking Verification Suite** [Verified]
- **Requirement(s)**: `REQ-GEO-002`
- **Component**: **Equirectangular Scaled Polyline Projection, Orthogonal Virtual Gates & Windowed Out-and-Back Route Progress Tracking Verification Suite**
- **Jira**: ``ATT-4015``
- **Test Description**:
  1. *Equirectangular Projection & Orthogonality Unit Tests (`TST-GEO-002.1`, `PolylineProgressTrackerTest.kt`)*:
  • Verify diagonal segment projection at $50^\circ\text{ N}$ yields correct parameter $t \approx 0.50$ under $50\text{m}$ lateral offset, eliminating unscaled degree distortion.
  • Verify perpendicular virtual gate endpoints in `createGate` form exact $90.0^\circ$ physical angle with track heading at non-equatorial latitudes.
  2. *Virtual Gate Crossing & Cross-Product Parity Unit Tests (`TST-GEO-002.2`, `PolylineProgressTrackerTest.kt`)*:
  • Verify forward gate crossing detection triggers on perpendicular crossing with $\cos(\text{lat})$ scaled cross-products.
  • Verify reverse crossings and parallel passes do not trigger false gate crossings.
  3. *Windowed Forward Segment Continuity Unit Tests (`TST-GEO-002.3`, `PolylineProgressTrackerTest.kt`)*:
  • On an out-and-back course with overlapping outbound (km 1) and return (km 19) legs, verify `projectLocation` with `lastSegmentIndex` on outbound leg maintains outbound segment under lateral jitter toward return leg.
  • Verify forward progress advances smoothly without jumping backward or skipping forward beyond the lookahead window.
  4. *Corridor Exceedance & Off-Route Fallback Unit Tests (`TST-GEO-002.4`, `PolylineProgressTrackerTest.kt`)*:
  • Verify that when lateral distance exceeds `maxCorridorMeters` ($50\text{m}$), `projectLocation` falls back to global search.
  • Verify route rejoin after off-route excursion locks onto correct segment.
  5. *Stateless Caller Backward Compatibility Contract Tests (`TST-GEO-002.5`, `PolylineProgressTrackerTest.kt`)*:
  • Verify calling `projectLocation(path, location)` with default `lastSegmentIndex = null` executes global search identically to legacy behavior.
  • Verify `TrackingElevationProfileResolver`, `LiveSegmentsRepository`, and `LiveClimbsRepository` continue functioning without regressions.
  6. *Localization Parity Audit (`TST-GEO-002.6`, `TranslationParityTest.kt`)*:
  • Verify 100% translation parity across all 9 supported locales (0 new UI strings introduced).
  7. *Clean-Room Regression Suite Execution (`TST-GEO-002.7`)*:
  • Run targeted unit tests and full clean-room suite verifying 100% test pass rate.

### TST-NAV-056: **Stateful Polyline Progress Tracking Continuity & Production Caller Propagation Verification Suite** [Verified]
- **Requirement(s)**: `REQ-NAV-056`, `REQ-GEO-002`
- **Component**: **Stateful Polyline Progress Tracking Continuity & Production Caller Propagation Verification Suite**
- **Jira**: ``ATT-4015``
- **Test Description**:
  1. *TrackingElevationProfileResolver Stateful Continuity Unit Tests (`TST-NAV-056.1`, `TrackingElevationProfileResolverTest.kt`)*:
  • Verify that passing `lastSegmentIndex` to `resolve()` propagates to `PolylineProgressTracker.projectLocation` and returns updated `segmentIndex`.
  • On an out-and-back route, verify continuous calls with GPS fixes on the outbound leg maintain outbound progress without snapping to the return leg.
  • Verify route change or off-corridor deviation resets `lastSegmentIndex` to `null`.
  2. *LiveSegmentsRepository Stateful Continuity Unit Tests (`TST-NAV-056.2`, `LiveSegmentsRepositoryTest.kt`)*:
  • Verify that `LiveSegmentMath.lastSegmentIndex` is initialized on segment start, passed to `projectLocation` during `ON_SEGMENT`, and updated on each fix.
  • Verify that transitioning to `FAR_FAR_AWAY`, `reconcileSegments`, or completion resets `lastSegmentIndex` to `null`.
  • Verify out-and-back segment tracking does not jump to the return leg under lateral GPS jitter.
  3. *LiveClimbsRepository Stateful Continuity Unit Tests (`TST-NAV-056.3`, `LiveClimbsRepositoryTest.kt`)*:
  • Verify `LiveClimbData.lastSegmentIndex` is persisted and passed to `projectLocation` in `updateClimbLiveProgress`.
  • Verify climb finish, off-climb deviation (>50m), or route change resets `lastSegmentIndex` to `null`.
  • Verify out-and-back climb progress advances smoothly.
  4. *Stateless Caller Backward Compatibility Tests (`TST-NAV-056.4`, `PolylineProgressTrackerTest.kt`)*:
  • Verify callers passing default `lastSegmentIndex = null` execute global search without regression.
  5. *9-Language Localization Audit (`TST-NAV-056.5`, `TranslationParityTest.kt`)*:
  • Verify 100% translation parity across all 9 locales (0 new UI strings introduced).
  6. *Clean-Room Full Suite Regression Execution (`TST-NAV-056.6`)*:
  • Run targeted caller unit tests and `./gradlew testDebugUnitTest` verifying 100% pass rate.

### TST-MAP-070: **Climb Detection Performance, Route/TCX Import Fidelity & Power Calibration Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-055`, `REQ-MAP-027`, `REQ-MAP-025`
- **Component**: **Climb Detection Performance, Route/TCX Import Fidelity & Power Calibration Verification Suite**
- **Jira**: ``ATT-4033``
- **Test Description**:
  1. *Climb Detector O(N) Advancement & Steep Embedded Climb Unit Test (`TST-MAP-070.1`, `ClimbDetectorTest.kt`)*:
  • Verify candidate search advances scanning index past non-viable bumps via `maxOf(i + 1, peakIdx)` in $O(N)$ time on a 10,000-point route in $\le 100\text{ ms}$.
  • Verify detection of steep climb sections embedded in long gentle ascents before summit dilution.
  • Verify climb scoring ($\text{Score} = \text{length} \times \text{gradient}$) and category thresholds (`HC`, `CAT_1`..`CAT_4`) match `REQ-MAP-027` exactly.
  2. *GPX Elevation Gain Hysteresis & Resilient DEM Batch Enrichment Unit Test (`TST-MAP-070.2`, `GpxRouteImporterTest.kt`)*:
  • Verify `calculateElevationGain` filters sub-2.0m elevation noise fluctuations and only accumulates deltas $\ge 2.0\text{ m}$.
  • Verify DEM batch enrichment logs warning and continues subsequent batches on transient batch failure rather than breaking the loop.
  3. *TCX Decimal Numeric Rounding & Position-less Trackpoint Parsing Unit Test (`TST-MAP-070.3`, `TcxCourseParserTest.kt`, `TcxWorkoutParserTest.kt`)*:
  • Verify `<Watts>` and `<Cadence>` with decimal strings round to nearest integer via `toDoubleOrNull()?.roundToInt()`.
  • Verify `TcxWorkoutParser` retains indoor trackpoints lacking `<Position>` (nullable `lat`/`lng`), preserving heart rate, power, and cadence.
  • Verify `TcxCourseParser` filters out position-less trackpoints for route polyline projection.
  4. *Interval-Aware Normalized Power & Work-kJ Cleanup Unit Test (`TST-MAP-070.4`, `PowerPhysiologyCalculatorTest.kt`)*:
  • Verify `calculateNormalizedPower` scales rolling window dynamically: `maxOf(1, (30.0 / sampleIntervalSec).roundToInt())`.
  • Verify default `sampleIntervalSec = 1.0` preserves exact bit-parity with existing NP/TSS test suites.
  • Verify redundant work-kJ dead code branch is cleanly excised.
  5. *Power Zone 1 Coasting Inclusion & Zero-Power Null Guard Unit Test (`TST-MAP-070.5`, `PowerZoneDistributionCalculatorTest.kt`, `WorkoutRepositoryTest.kt`)*:
  • Verify 0 W coasting samples are categorized into Power Zone 1 (Active Recovery) when `samples.any { it.value > 0 }`.
  • Verify `null` is returned when all power samples are 0 W or absent, preserving parity with `PowerZoneDistributionCalculatorTest`.
  6. *Clean-Room Full Suite Regression Execution (`TST-MAP-070.6`)*:
  • Execute `./gradlew testDebugUnitTest` verifying 100% pass rate across the full project test suite.

### TST-MAP-058: **Line-Density PolylineHeatmapTileProvider, Web Mercator Projection & Sequential Blue Color LUT Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-056`
- **Component**: **Map Tile Heatmap**
- **Jira**: `ATT-4480`, `ATT-4769`, `ATT-4932`, `ATT-4929`
- **Test Description**:
  1. Verify in `PolylineHeatmapTileProviderTest` that requesting a tile disjoint from all input polylines returns `TileProvider.NO_TILE` immediately without allocating bitmaps.
  2. Verify that intersecting polylines produce a valid 256x256 PNG tile byte array.
  3. Verify in `PolylineHeatmapTileProviderTest` that `ThermalColorLut` maps index 0 to `0` (transparent), and interpolates through Light Cyan (`#00E5FF`) -> Pure Blue (`#0000FF`) -> Deep Indigo (`#311B92`) with decreasing green and dominating blue/indigo components across low, mid, and high intensities.
  4. Verify thread safety under concurrent `getTile(x, y, zoom)` invocations across multiple worker threads.
  5. Run targeted unit test suite `com.atrainingtracker.trainingtracker.ui.map.*` verifying 100% pass rate.
  6. *Multi-Vertex Collinear Path Uniformity Test (`TST-MAP-058.6`)*: Verify a single straight collinear path with 10 vertices yields uniform intensity along the line without vertex beads.
  7. *Standstill Jitter Single-Count Masking Test (`TST-MAP-058.7`)*: Verify 20 clustered GPS jitter points within a small radius yield an accumulated count of at most 1 for that workout.
  8. *Identical Path Multi-Workout Accumulation Test (`TST-MAP-058.8`)*: Verify two identical coincident paths accumulate to count = 2 everywhere along the line without intermediate clamping.
  9. *Bounded Scratch Buffer & Dirty-Rect Clearing Test (`TST-MAP-058.9`)*: Verify scratch buffer is allocated at most once per tile call and cleared via dirty-rect boundaries without full-array zeroing overhead.
  10. *Per-Period Maximum Corridor Frequency Normalization & Non-Linear Logarithmic Curve (`TST-MAP-058.10`)*: Verify synthetic periods with 1x, 13x, and 150x overlap corridors yield distinct, strictly monotonic intensities ($I(1) = 85 < I(13) < I(150) = 255$) with saturation only at the maximum corridor.
  11. *Coarse Spatial Grid Estimator Verification (`TST-MAP-058.11`)*: Verify `estimateMaxCorridorPassCount` accurately detects maximum overlap across synthetic crossing and parallel corridors in $< 10\text{ ms}$ on `Dispatchers.Default` without main-thread blocking.
  12. *Unified Card Mini-Map & Detailed Map Heatmap Normalization (`TST-MAP-058.12`)*: Verify `PeriodMapVisuals` propagates identical `maxCorridorPassCount` to both `PeriodSummaryCard` and `InteractivePeriodMap` / `PeriodMapScreen` for a given period.



### TST-MAP-059: **Zoom-Adaptive Heatmap Stroke, Warm Contrasting Palette & Muted Base Map Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-057` (`REQ-MAP-057.1`..`REQ-MAP-057.5`)
- **Component**: `PolylineHeatmapTileProviderTest.kt`, `ThermalColorLutTest.kt`, `PeriodMapVisualsTest.kt`, `PeriodSummaryCardTest.kt`, `PeriodMapScreenTest.kt`
- **Jira**: `ATT-4933`
- **Test Description**:
  1. *Dynamic Zoom & Container Stroke Scaling Test (`TST-MAP-059.1`, `PolylineHeatmapTileProviderTest.kt`)*:
  • Verify that stroke width increases monotonically with zoom: $\text{width}(10) < \text{width}(13) < \text{width}(16)$.
  • Verify that mini-map mode dampens stroke width at all zoom levels ($\text{width}_{\text{mini}}(z) < \text{width}_{\text{detail}}(z)$).
  2. *Warm Sequential "Hot" Color Palette LUT Verification (`TST-MAP-059.2`, `ThermalColorLutTest.kt` / `PolylineHeatmapTileProviderTest.kt`)*:
  • Verify `ThermalColorLut.HOT` maps index 0 to fully transparent (`0x00000000`).
  • Verify indices interpolate through Light Yellow (`#FFF176`) -> Orange (`#FF9800`) -> Red (`#E53935`) -> Dark Red (`#880E4F`) with red dominant across medium-to-high saturation.
  3. *Muted Base Map JSON Styling Verification (`TST-MAP-059.3`, `PeriodMapScreenTest.kt` / `PeriodSummaryCardTest.kt`)*:
  • Verify that Periods heatmap views load and apply the muted map style configuration.
  4. *Workout Clusters Decoupling & Parameterized Backward Compatibility (`TST-MAP-059.4`, `PolylineHeatmapTileProviderTest.kt`)*:
  • Verify that supplying default or blue palette retains previous rasterization behavior, decoupling Workout Clusters (`ATT-4931`).
  5. *Targeted Regression Verification (`TST-MAP-059.5`)*:
  • Execute `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.ui.map.*" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.*"` to verify 100% clean-room test pass rate.



### TST-MAP-060: **Workout Clusters Heatmap Decoupling & Pre-ATT-4833 Visual Restoration Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-058` (`REQ-MAP-058.1`..`REQ-MAP-058.5`)
- **Component**: `ThermalColorLutTest.kt`, `PolylineHeatmapTileProviderTest.kt`, `MapContentScopeTest.kt`, `WorkoutClusterHeatmapTest.kt`
- **Jira**: `ATT-4931`
- **Test Description**:
  1. *Classic Blue Color Palette Preset & Alpha Stops Verification (`TST-MAP-060.1`, `ThermalColorLutTest.kt`)*:
  • Verify `ThermalColorLut.CLASSIC_BLUE` maps index 0 to transparent (`0x00000000`).
  • Verify base alphas (51, 77, 180) scaled by opacity 0.8 yield effective alphas ~41, ~62, and ~144 across low, mid, and high intensities, restoring pre-ATT-4833 look.
  2. *Classic Pass-Intensity Strategy Verification (`TST-MAP-060.2`, `PolylineHeatmapTileProviderTest.kt`)*:
  • Verify `calculateClassicStepIntensity` returns exact step intensity factors (0.25f, 0.15f, 0.08f, 0.05f, 0.035f) across dataset size partitions (<=5, <=20, <=60, <=150, >150).
  3. *Corridor Normalization Opt-In Gating Verification (`TST-MAP-060.3`, `MapContentScopeTest.kt`)*:
  • Verify `MapContentScope.heatmap` with `normalizeCorridors = false` does not calculate corridor maximums and retains uncompressed step accumulation.
  4. *Workout Clusters Decoupling Call Site Verification (`TST-MAP-060.4`)*:
  • Verify `WorkoutClusterHeatmapScreen.kt` configures `CLASSIC_BLUE` and `normalizeCorridors = false`, ensuring Periods changes do not impact Workout Clusters.
  5. *Targeted Regression Verification Suite (`TST-MAP-060.5`)*:
  • Execute targeted tests across `ui.map.*`, `ui.clusters.*`, and `ui.aftermath.periodlist.*` verifying 100% clean-room test pass rate.

### TST-MAP-061: **Initial Map Camera Centering, Fallback Cascade & Navigation Bar Insets Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-059` (`REQ-MAP-059.1`..`REQ-MAP-059.4`)
- **Component**: `MapInitialLocationResolverTest.kt`, `ATrainingTrackerMapTest.kt`, `MapScreenWithTrackTest.kt`, `MapBehaviorsTest.kt`
- **Jira**: `ATT-5880`
- **Test Description**:
  1. *Defensive Fallback Cascade Unit Tests (`TST-MAP-061.1`, `MapInitialLocationResolverTest.kt`)*:
  • Verify cascade priority: Live GPS fix -> Home Base -> Most Visited Location -> Recent Workout Start -> Default coordinates.
  • Verify security exceptions and null returns from `LocationManager` are caught defensively without crashing.
  2. *Initial Camera Position & Zoom Verification (`TST-MAP-061.2`, `ATrainingTrackerMapTest.kt`)*:
  • Verify `CameraPositionState` initializes to resolved coordinates with zoom 14.0f when initialBounds is null.
  • Verify absence of `(0.0, 0.0)` Null Island default when fallback locations exist.
  3. *Deferred Live Fix Camera Update (`TST-MAP-061.3`, `MapBehaviorsTest.kt`)*:
  • Verify `MapBoundsController` triggers camera update when `currentLocation` transitions from null to non-null with empty track bounds.
  4. *Window Insets & Logo Visibility Contract (`TST-MAP-061.4`, `MapScreenWithTrackTest.kt`)*:
  • Verify `ATrainingTrackerMap` accepts and applies `contentPadding` with bottom navigation bar padding.
  • Verify top-start navigation surface button exists with status bar padding and test tag `map_navigation_button`.
  5. *Rule 33 & TrackingMap Isolation Contract Tests (`TST-MAP-061.5`)*:
  • Run `TrackingMapIsolationContractTest` to ensure zero reflection violations and strict `@Immutable` isolation.
  6. *Targeted Regression Verification Suite (`TST-MAP-061.6`)*:
  • Execute targeted tests across `ui.map.*` and `ui.tracking.*` asserting 100% pass rate.


### TST-MAP-062: **Local Bounds Proximity & User Position Fallback Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-060` (`REQ-MAP-060.1`..`REQ-MAP-060.3`)
- **Component**: `MapBehaviorsTest.kt`, `ATrainingTrackerMapTest.kt`, `MapScreenWithTrackTest.kt`
- **Jira**: `ATT-6212`
- **Test Description**:
  1. *Null User Position Proximity Guard (`TST-MAP-062.1`, `MapBehaviorsTest.kt`)*:
  • Verify that when `userPos == null`, `isLocal(target)` returns `false`, preventing unanchored segment inclusion.
  2. *Initial Location Fallback & 1000m Proximity Filtering (`TST-MAP-062.2`, `MapBehaviorsTest.kt`)*:
  • Verify that `userPos` resolves to `currentLocation ?: initialLocation`.
  • Verify that points within 1000m are included while distant/intercontinental points (> 1000m) are excluded.
  3. *Deferred Fix Preservation Guard (`TST-MAP-062.3`, `MapBehaviorsTest.kt`)*:
  • Verify that when `currentLocation == null` and no points match, `hasFittedInitialBounds` is not set to true, preserving deferred fix camera centering.
  4. *ATrainingTrackerMap Wiring Contract (`TST-MAP-062.4`, `ATrainingTrackerMapTest.kt` / `MapScreenWithTrackTest.kt`)*:
  • Verify `ATrainingTrackerMap` accepts and forwards `initialLocation` to `MapBoundsController`.
  5. *Targeted Regression Verification Suite (`TST-MAP-062.5`)*:
  • Execute targeted tests across `ui.map.*` and `build.*` asserting 100% pass rate.

### TST-MAP-063: **Strava Segment Synchronization Exception Containment & Coroutine Safety Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-061` (`REQ-MAP-061.1`..`REQ-MAP-061.3`)
- **Component**: `SegmentsRepositorySyncTest.kt`, `SegmentListViewModelTest.kt`, `StravaSegmentsSyncWorkerTest.kt`
- **Jira**: `ATT-6165`
- **Test Description**:
  1. *SegmentsRepository syncSegmentsAsync Exception Containment Test (`TST-MAP-063.1`, `SegmentsRepositorySyncTest.kt`)*:
  • Mock failure during sync; invoke `repository.syncSegmentsAsync(BSportType.UNKNOWN)`.
  • Verify coroutine completes without uncaught exception crash on `repositoryScope`.
  • Verify `isSyncing` resets to `false`.
  2. *SegmentsRepository syncStarredSegments Exception Rethrow & Finally Reset Test (`TST-MAP-063.2`, `SegmentsRepositorySyncTest.kt`)*:
  • Mock `pruneExpiredSegments` to throw `IOException`.
  • Invoke `repository.syncStarredSegments(BSportType.UNKNOWN)` inside `runBlocking`.
  • Assert `IOException` is thrown to caller (preserving Worker retry contract).
  • Assert `isSyncing.value == false` via `finally` execution.
  3. *SegmentListViewModel onRefresh Exception Containment Test (`TST-MAP-063.3`, `SegmentListViewModelTest.kt`)*:
  • Mock `segmentsRepository.syncStarredSegments(any())` to throw `IOException("Network timeout")`.
  • Invoke `viewModel.onRefresh(BSportType.BIKE)`.
  • Assert no uncaught exception is thrown to caller or `viewModelScope`.
  4. *CancellationException Propagation Invariant Test (`TST-MAP-063.4`, `SegmentsRepositorySyncTest.kt` / `SegmentListViewModelTest.kt`)*:
  • Assert that when a `CancellationException` is thrown during sync, it is rethrown and not swallowed by catch-all blocks.
  5. *StravaSegmentsSyncWorker Retry Preservation Test (`TST-MAP-063.5`, `StravaSegmentsSyncWorkerTest.kt`)*:
  • Run `StravaSegmentsSyncWorkerTest` asserting that worker returns `Result.retry()` on segment sync failure.
  6. *Targeted Tier 1 Unit Test Suite (`TST-MAP-063.6`)*:
  • Run `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.segments.*" --tests "com.atrainingtracker.trainingtracker.ui.segments.segmentlist.*" --tests "com.atrainingtracker.trainingtracker.build.*"` asserting 100% pass rate.

### TST-MAP-064: **KnownLocationCard Sport Starts Breakdown Drill-Down Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-062` (`REQ-MAP-062.1`..`REQ-MAP-062.4`)
- **Component**: `KnownLocationsScreenDrillDownTest.kt`, `WorkoutFilterCriteriaTest.kt`, `KnownLocationsScreen.kt`
- **Jira**: `ATT-6321` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *SportStartsItem Click & Test Tag Verification (`TST-MAP-064.1`, `KnownLocationsScreenDrillDownTest.kt`)*:
  • Verify each `SportStartsItem` (Bike, Run, Other) renders with dedicated test tag `location_starts_badge_${item.id}_${sport}` and invokes `onShowWorkoutsForSport` with matching `BSportType`.
  2. *Fallback 0-Starts Badge Click Verification (`TST-MAP-064.2`, `KnownLocationsScreenDrillDownTest.kt`)*:
  • Verify tapping 0-starts badge invokes `onShowWorkouts` with location item.
  3. *WorkoutFilterCriteria bSportType Model & Predicate Verification (`TST-MAP-064.3`, `WorkoutFilterCriteriaTest.kt`)*:
  • Verify `bSportType` field correctly filters `WorkoutData` in `matches()`, increments `activeFilterCount`, and serializes/deserializes cleanly via JSON.
  4. *Navigation & Pager Synchronization Wiring Contract (`TST-MAP-064.4`, `KnownLocationsScreenDrillDownTest.kt`)*:
  • Verify `ATrainingTrackerApp` wiring sets `WorkoutFilterCriteria` with both location and `bSportType` and switches to target sport tab.
  5. *Targeted Regression Verification Suite (`TST-MAP-064.5`)*:
  • Execute targeted tests across `ui.knownlocations.*`, `ui.aftermath.workoutlist.*`, and `ui.theme.*` asserting 100% pass rate.

### TST-MAP-065: **Cross-Surface Centered Material Heart Marker Parity Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-063` (`REQ-MAP-063.1`..`REQ-MAP-063.3`)
- **Component**: `EditKnownLocationDialogTest.kt`, `MapScreenWithTrackTest.kt`, `MapUtils.kt`
- **Jira**: `ATT-6320` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *EditKnownLocationDialog Concentric Marker & Anchor Verification (`TST-MAP-065.1`, `EditKnownLocationDialogTest.kt`)*:
  • Verify `LocationMiniMap` creates centered heart glyph marker and sets `anchor = Offset(0.5f, 0.5f)`.
  2. *MapContentScope Known Locations Concentric Marker & Anchor Verification (`TST-MAP-065.2`, `MapScreenWithTrackTest.kt`)*:
  • Verify `MapContentScope` uses `createCenteredHeartGlyphMarker` with `anchor = Offset(0.5f, 0.5f)`.
  3. *Cross-Surface Marker Parity Audit (`TST-MAP-065.3`, `KnownLocationsScreenTest.kt`)*:
  • Verify thumbnail map, edit dialog map, and global map all share identical centered heart marker geometry.
  4. *Legacy Marker Deprecation Contract (`TST-MAP-065.4`, `MapUtilsTest.kt`)*:
  • Verify `createHeartPinMarker` is annotated with `@Deprecated`.
  5. *Targeted Regression Verification Suite (`TST-MAP-065.5`)*:
  • Execute targeted tests across `ui.knownlocations.*`, `ui.map.*`, and `ui.theme.*` asserting 100% pass rate.

### TST-MAP-066: **Workout Climb Ingestion, Climbs Database Deduplication & Map Climbs Layer Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-064` (`REQ-MAP-064.1`..`REQ-MAP-064.4`)
- **Component**: `WorkoutClimbIngestionTest.kt`, `GeneralMapLayersContractTest.kt`, `MapFragmentWithTrackViewModelTest.kt`, `MapScreenWithTrackTest.kt`, `GeneralMapLayersLocalizationTest.kt`
- **Jira**: `ATT-2766` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Post-Workout Climb Ingestion & Deduplication Test (`TST-MAP-066.1`, `WorkoutClimbIngestionTest.kt`)*:
  • Verify that when `reloadWorkoutData` processes a finished workout, qualifying track points yield detected climbs inserted into `ClimbsDatabaseManager` with `routeId = null`.
  • Verify that identical or near-identical ascents within 50m are deduplicated via `insertClimbsWithDeduplicationBatch`.
  • Verify `LiveClimbsRepository.refreshClimbs()` is invoked following climb persistence.
  2. *GeneralMapLayer Enum & Default Enabled Contract (`TST-MAP-066.2`, `GeneralMapLayersContractTest.kt`)*:
  • Verify `GeneralMapLayer` enum contains exactly 6 entries including `CLIMBS`.
  • Verify `GeneralMapLayer.DEFAULT_ENABLED` contains exactly 4 entries and strictly excludes `CLIMBS` and `CLUSTERS`.
  3. *MapFragmentWithTrackViewModel Climbs Flow & Layer Toggling (`TST-MAP-066.3`, `MapFragmentWithTrackViewModelTest.kt` / `GeneralMapLayersContractTest.kt`)*:
  • Verify `MapFragmentWithTrackViewModel` exposes `uiState.climbs`.
  • Verify that when `GeneralMapLayer.CLIMBS` is toggled off, `uiState.climbs` emits `emptyList()`.
  • Verify that when `GeneralMapLayer.CLIMBS` is enabled, `uiState.climbs` emits stored climbs from `ClimbsDatabaseManager`.
  4. *MapScreenWithTrack Climbs Layer & ClimbDetailSheet Integration (`TST-MAP-066.4`, `MapScreenWithTrackTest.kt`)*:
  • Verify layer menu renders the Climbs toggle item with `R.string.map_layer_climbs`.
  • Verify tapping a climb polyline selects the climb and displays `ClimbDetailSheet`.
  5. *9-Language Localization Parity Audit (`TST-MAP-066.5`, `GeneralMapLayersLocalizationTest.kt`)*:
  • Verify `map_layer_climbs` exists and is non-empty across all 9 supported locales.
  6. *Targeted Regression Verification Suite (`TST-MAP-066.6`)*:
  • Run targeted tests: `--tests "com.atrainingtracker.trainingtracker.ui.map.*" --tests "com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManagerTest" --tests "com.atrainingtracker.trainingtracker.climbs.*"` asserting 100% pass rate.

### TST-MAP-067: **LiveSegmentsRepository Concurrency Safety & Immutability Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-065` (`REQ-MAP-065.1`..`REQ-MAP-065.4`)
- **Component**: `LiveSegmentsRepository.kt`, `LiveSegmentsRepositoryConcurrencyTest.kt`, `LiveSegmentsRepositoryImmutabilityTest.kt`, `LiveSegmentsRepositoryTest.kt`
- **Jira**: `ATT-6172` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Concurrent State Update & Lost Update Prevention (`TST-MAP-067.1`, `LiveSegmentsRepositoryConcurrencyTest.kt`)*:
  • Verify that concurrent calls to `updateLiveSegments` and `reconcileSegments` on `Dispatchers.Default` under multi-threaded stress never drop active segment transitions or newly synchronized segments.
  2. *LiveSegmentMath Immutability & CAS Retry Idempotency (`TST-MAP-067.2`, `LiveSegmentsRepositoryImmutabilityTest.kt`)*:
  • Verify via reflection and compile-time contract that all properties in `LiveSegmentMath` are declared as `val`.
  • Verify that location updates never mutate existing instances in-place, emitting new immutable copies.
  3. *Dead Coroutine Collector Elimination Contract (`TST-MAP-067.3`, `LiveSegmentsRepositoryContractTest.kt`)*:
  • Verify that the trailing dead `.collect()` call at line 126 is eliminated from the location flow listener.
  4. *Targeted Regression Verification Suite (`TST-MAP-067.4`)*:
  • Run targeted tests: `--tests "com.atrainingtracker.trainingtracker.segments.*"` asserting 100% pass rate.

### TST-MAP-068: **Historical Workout Climb Backfill & Backup Self-Healing Parity Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-066` (`REQ-MAP-066.1`..`REQ-MAP-066.3`)
- **Component**: `WorkoutHistoricalClimbBackfillTest.kt`, `ClimbsDatabaseRegistryTest.kt`, `MigrationEngineClimbsRestoreTest.kt`
- **Jira**: `ATT-6691` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Historical Workout Climb Backfill & Deduplication Test (`TST-MAP-068.1`, `WorkoutHistoricalClimbBackfillTest.kt`)*:
  • Verify `WorkoutRepository.backfillHistoricalClimbs()` queries finished outdoor GPS workouts, invokes `ClimbDetector.detectClimbs`, and persists qualifying climbs via `ClimbsDatabaseManager.insertClimbsWithDeduplicationBatch` with 50m spatial threshold.
  • Verify that upon completion, `climbs_workout_backfill_v1` is marked true in `SharedPreferences` and `LiveClimbsRepository.refreshClimbs()` is invoked.
  • Verify that when `climbs_workout_backfill_v1` is true, backfill returns 0 immediately as an idempotent no-op.
  2. *Database Registry & Active Connections Verification (`TST-MAP-068.2`, `ClimbsDatabaseRegistryTest.kt`)*:
  • Verify `DatabaseSchemaRegistry.getSupportedDatabases()` contains `Climbs.db` mapped to version 1.
  • Verify `DatabaseConnectionManager.getActiveDatabases(context)` includes `Climbs.db` and PRAGMA wal_checkpoint succeeds via `checkpointWithRetry`.
  3. *Backup Restore Self-Healing Test (`TST-MAP-068.3`, `MigrationEngineClimbsRestoreTest.kt`)*:
  • Verify `MigrationEngine.performFullRestore()` detects missing `Climbs.db` in staged databases and clears/resets `climbs_workout_backfill_v1` in restored preferences to re-trigger backfill on next launch.
  4. *Targeted Regression Verification Suite (`TST-MAP-068.4`)*:
  • Run targeted tests: `--tests "com.atrainingtracker.trainingtracker.database.Climbs*" --tests "com.atrainingtracker.trainingtracker.migration.Database*" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutHistoricalClimbBackfillTest"` asserting 100% pass rate.

### TST-MAP-069: **Reactive Stored Climbs Flow & ViewModel Repository Decoupling Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-067` (`REQ-MAP-067.1`..`REQ-MAP-067.3`)
- **Component**: `LiveClimbsRepository.kt`, `MapFragmentWithTrackViewModel.kt`, `LiveClimbsRepositoryTest.kt`, `MapFragmentWithTrackViewModelTest.kt`, `RepositoryUiCleanlinessContractTest.kt`
- **Jira**: `ATT-6692` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *LiveClimbsRepository Reactive Stored Climbs Flow Test (`TST-MAP-069.1`, `LiveClimbsRepositoryTest.kt`)*:
  • Verify `LiveClimbsRepository.allStoredClimbs` initializes by querying `ClimbsDatabaseManager.getAllClimbs()` and emits new climbs reactively whenever `refreshClimbs()` is called.
  2. *MapFragmentWithTrackViewModel Climbs Decoupling & Reactive Update Test (`TST-MAP-069.2`, `MapFragmentWithTrackViewModelTest.kt`)*:
  • Verify `MapFragmentWithTrackViewModel` combines `enabledLayers` with `LiveClimbsRepository.allStoredClimbs` and updates `uiState.climbs` immediately when new climbs are emitted into `allStoredClimbs` while `GeneralMapLayer.CLIMBS` is enabled.
  • Verify that when `GeneralMapLayer.CLIMBS` is disabled, `uiState.climbs` emits `emptyList()` even if `allStoredClimbs` updates.
  3. *Repository UI Cleanliness Contract Test (`TST-MAP-069.3`, `RepositoryUiCleanlinessContractTest.kt`)*:
  • Verify `MapFragmentWithTrackViewModel` is removed from grandfathered database manager exclusions and satisfies zero direct database manager imports.
  4. *Targeted Regression Verification Suite (`TST-MAP-069.4`)*:
  • Run targeted tests: `--tests "com.atrainingtracker.trainingtracker.climbs.*" --tests "com.atrainingtracker.trainingtracker.ui.map.MapFragmentWithTrackViewModel*" --tests "com.atrainingtracker.trainingtracker.ui.RepositoryUiCleanlinessContractTest"` asserting 100% pass rate.

### TST-RAD-006: **Aftermath Map Zoom-Scaled Road-Rotated Top-Down Radar Car/Truck Markers, Color Priority, 1,000+ Culling & Bounded Cache Test** [Verified]
- **Requirement(s)**: `REQ-RAD-006` (`REQ-RAD-006.1`..`REQ-RAD-006.5`), `REQ-TRK-073.5`
- **Component**: `RadarPassMarkerMath.kt`, `RadarPassMarkerExtractor.kt`, `MapLayers.kt`, `MapContentScope.kt`, `ATrainingTrackerMap.kt`, `WorkoutRepository.kt`, `RadarPassMarkerMathTest.kt`, `WorkoutRepositoryMarkerTest.kt`
- **Jira**: `ATT-5088`, `ATT-8735`, `ATT-9812` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Pass Event, Delta Large-Vehicle & Road-Heading Extraction Test (`TST-RAD-006.1`, `WorkoutRepositoryMarkerTest.kt`)*: Verify `WorkoutRepository.getWorkoutMarkers()` (via `RadarPassMarkerExtractor`) emits flat centered (`flat = true`, `Offset(0.5f, 0.5f)`) `ic_radar_map_car` / `ic_radar_map_truck` markers (zero legacy `bike_radar` pins) with monotonic `passIndex`, accurate color categories, per-pass delta `radarLargeVehicleCount` tracking, and road-aligned `bearingDeg` across NE/East/South/West turns plus deterministic `0f` fallback on single-point workouts.
  2. *Closing-Speed & Close-Pass Color Priority Test (`TST-RAD-006.2`, `RadarPassMarkerMathTest.kt`)*: Verify Brown (`Close Pass < threshold`) overrides all speed tiers, Red covers `>= 15.0 m/s`, Amber covers `[7.0, 15.0) m/s`, Green covers `< 7.0 m/s`, centralized `TTColor` tokens match, and `zIndex` layers severe hazards above benign passes.
  3. *Zoom Cutoff, ~2× Scaling, Bearing Tangent Math & 1,500-Pass Viewport Culling Test (`TST-RAD-006.3`, `RadarPassMarkerMathTest.kt`)*: Verify `currentZoom < 14.5f` yields `0` markers, buckets `0..4` scale monotonically (`16, 20, 24, 30, 36 dp` cars; proportionally longer/wider trucks), `computeRadarPassBearingDeg()` & `RadarPassBearingStreamTracker` resolve N/E/S/W/curve/U-turn/jitter/fallback headings in FIFO order, 1,500 synthetic passes cull cleanly to visible bounds + margin (including antimeridian & hysteresis stability), and duplicate-title `MarkerLayer` keys never collide.
  4. *Bounded `O(1)` `RadarPassMarkerIconCache` & Top-Down Dual-Contrast Rendering Test (`TST-RAD-006.4`, `RadarPassMarkerMathTest.kt`)*: Verify 1,500+ lookups across all colors, vehicle shapes, zoom buckets, and headings allocate at most `20` car bitmaps (`<= 40` total car+truck) with instance reuse, render crisp top-down cars & articulated trucks with headlights in top half (front = North `0°`), taillights in bottom half (rear = South), dark windshields, colored bodies, and opaque white + dark scrim halos, and export gitignored `app/build/outputs/test-screenshots/ATT-9812_radar_map_icons_preview.png` for `Rule 8.5` inspection.
  5. *Non-Radar Isolation, Trim-Memory & Architecture Conformance Test (`TST-RAD-006.5`, `WorkoutRepositoryMarkerTest.kt`, `MapMemoryTrimHelperTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`)*: Verify non-radar workouts emit `0` radar markers, `RadarPassMarkerIconCache.clear()` evicts cleanly under memory pressure, `Color.kt` centralization passes with 0 inline hex literals, and monolith LoC ceilings remain intact.

### TST-CLM-008: **Live Climb Detection Movement-Bearing Gating & Cache Reconciliation Verification Suite** [Verified]
- **Requirement(s)**: `REQ-CLM-008` (`REQ-CLM-008.1`..`REQ-CLM-008.3`)
- **Component**: `LiveClimbsRepository.kt`, `LiveClimbsRepositoryTest.kt`
- **Jira**: `ATT-7160` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Stationary Null-Bearing Candidate Rejection Test (`TST-CLM-008.1`, `LiveClimbsRepositoryTest.kt`)*:
  • Verify that when `updateTracking` is invoked with `bearing = null`, a candidate climb within 250m whose initial segment points North (0°) is NOT activated as `APPROACHING` and `_activeLiveClimb.value` remains `null`.
  2. *Mid-Climb Pause Progress Preservation Test (`TST-CLM-008.2`, `LiveClimbsRepositoryTest.kt`)*:
  • Verify that when `updateTracking` is invoked with `bearing = null` while `_activeLiveClimb` is `ON_CLIMB`, the climb status remains `ON_CLIMB` and orthogonal polyline projection progress is accurately updated.
  3. *Stale Active Climb Cleared on Refresh Test (`TST-CLM-008.3`, `LiveClimbsRepositoryTest.kt`)*:
  • Verify that when `refreshClimbs()` reloads climbs and the currently active climb ID is no longer present in `_allClimbs`, `_activeLiveClimb.value` is reset to `null`.
  4. *Targeted Regression Verification Suite (`TST-CLM-008.4`)*:
  • Run targeted tests: `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.climbs.*"` asserting 100% pass rate.

### TST-CLM-009: **Climb Detection Spike Guards, DEM Ground-Truth Cross-Validation & Corrupted Climbs Self-Healing Verification Suite** [Verified]
- **Requirement(s)**: `REQ-CLM-009` (`REQ-CLM-009.1`..`REQ-CLM-009.3`)
- **Component**: `ClimbDetector.kt`, `WorkoutRepository.kt`, `ClimbDetectorTest.kt`, `WorkoutClimbIngestionTest.kt`, `WorkoutHistoricalClimbBackfillTest.kt`
- **Jira**: `ATT-7159` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Altitude Step Discontinuity & Extreme Gradient Rejection Test (`TST-CLM-009.1`, `ClimbDetectorTest.kt`)*:
  • Verify that tracks containing single-step vertical jumps ($|\Delta\text{alt}| > 25\text{ m}$), average grade $> 25\%$, or post-peak calibration snaps ($> 35\text{ m}$ drop in $< 50\text{ m}$) yield zero detected climbs.
  2. *Barometer Thermal Drift DEM Ground-Truth Cross-Validation Test (`TST-CLM-009.2`, `WorkoutClimbIngestionTest.kt`)*:
  • Verify that candidate workout climbs where barometric ascent exceeds DEM ground-truth gain by $> \max(\text{demGain} \times 1.6 + 18.0, \text{demGain} + 35.0)$ or where DEM grade $< 2.2\%$ are rejected from `Climbs.db`.
  3. *Climbs.db v2 Cleanup Migration Test (`TST-CLM-009.3`, `WorkoutHistoricalClimbBackfillTest.kt`)*:
  • Verify that `cleanupCorruptedWorkoutClimbs()` purges corrupted `route_id IS NULL` climbs (`avgGrade > 25%`), sets `climbs_workout_cleanup_v2` to true, and refreshes `LiveClimbsRepository`.
  4. *Targeted Regression Verification Suite (`TST-CLM-009.4`)*:
  • Run targeted tests: `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.climbs.*" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.*"` asserting 100% pass rate.

### TST-CLM-010: **Configurable Climb Categorization: FIETS Index & Strava/Garmin Formula Verification Suite** [Verified]
- **Requirement(s)**: `REQ-CLM-010` (`REQ-CLM-010.1`..`REQ-CLM-010.3`)
- **Component**: `Climb.kt`, `ClimbDetector.kt`, `TuningPreferencesDataStore.kt`, `NavigationSection.kt`, `ClimbCategorizationFormulaTest.kt`
- **Jira**: `ATT-7162`, `ATT-7539` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *FIETS Index Mathematical Accuracy & Altitude Bonus Test (`TST-CLM-010.1`, `ClimbCategorizationFormulaTest.kt`)*:
  • Verify FIETS base calculation $(H^2)/(10 \times D)$, high-altitude bonus above 1000m, and category classification across HC, Cat 1, Cat 2, Cat 3, Cat 4, Uncategorized.
  2. *Strava/Garmin Formula Backward Compatibility Test (`TST-CLM-010.2`, `ClimbCategorizationFormulaTest.kt`)*:
  • Verify Strava/Garmin score evaluation and classification matching existing thresholds.
  3. *Dynamic Re-Categorization Without DB Migration Test (`TST-CLM-010.3`, `ClimbCategorizationFormulaTest.kt`)*:
  • Verify `Climb.resolveCategory()` evaluates both formulas correctly on existing `Climb` instances with and without pathPoints summit altitude.
  4. *Preferences Persistence & Reset Test (`TST-CLM-010.4`, `TuningPreferencesDataStoreTest.kt`)*:
  • Verify `climbScoringFormula` defaults to `FIETS`, persists `STRAVA_GARMIN`, and resets to `FIETS` on `resetToDefaults()`.
  5. *9-Language Localization Parity Audit (`TST-CLM-010.5`)*:
  • Verify string resources exist in `values`, `values-de`, `values-es`, `values-fr`, `values-it`, `values-ja`, `values-nl`, `values-pl`, `values-pt` without missing keys or unescaped XML formatting errors.
  6. *Standardized Segmented Button Form Control Test (`TST-CLM-010.6`, `AdvancedTuningVisualContractTest.kt` / `TuningDesignGuidelinesContractTest.kt`)*:
  • Verify `NavigationSection.kt` renders `TuningSegmentedButtonRow` for `FIETS` vs. `STRAVA_GARMIN` selection with `SingleChoiceSegmentedButtonRow`, zero checkmark insertion (`icon = {}`), `bodyMedium` `SemiBold` title, and `onSurfaceVariant` helper text.

### TST-CLM-011: **Deduplicate Overlapping Climbs in Climbs.db & Map Layer Verification Suite** [Verified]
- **Requirement(s)**: `REQ-CLM-011` (`REQ-CLM-011.1`..`REQ-CLM-011.3`)
- **Component**: `ClimbsDatabaseManager.kt`, `WorkoutRepository.kt`, `LiveClimbsRepository.kt`, `MapFragmentWithTrackViewModel.kt`, `ClimbDeduplicator.kt`, `ClimbsDatabaseManagerTest.kt`, `WorkoutHistoricalClimbBackfillTest.kt`, `MapFragmentWithTrackViewModelTest.kt`, `ClimbDeduplicatorTest.kt`
- **Jira**: `ATT-7311`, `ATT-7523` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Spatial Endpoint & Corridor Overlap Deduplication Test (`TST-CLM-011.1`, `ClimbsDatabaseManagerTest.kt`)*:
  • Verify that candidate climbs whose start and summit coordinates are within 100m are deduplicated via `insertClimbsWithDeduplicationBatch`.
  • Verify that candidate climbs with start/end offset by > 50m but sharing $\ge 70\%$ corridor overlap in the same heading are deduplicated.
  • Verify that reverse-heading climbs (heading difference > 45°) or perpendicular roads are NOT deduplicated.
  • Verify that when a candidate climb possesses a `routeId` and matches an existing climb with `routeId == null`, the existing climb is updated with the `routeId`.
  2. *Idempotent Historical Database Consolidation Migration Test (`TST-CLM-011.2`, `WorkoutHistoricalClimbBackfillTest.kt` / `ClimbsDatabaseManagerTest.kt`)*:
  • Verify that `deduplicateExistingClimbs()` detects duplicate/overlapping climb records in SQLite, purges redundant rows, preserves route associations, and returns the count of purged duplicates.
  • Verify that `WorkoutRepository` executes `deduplicateExistingClimbs()` when `climbs_workout_deduplication_v3` is false, marks the preference flag true, and refreshes `LiveClimbsRepository`.
  • Verify that subsequent invocations are O(1) no-ops when the flag is true.
  3. *Map ViewModel Display Deduplication Test (`TST-CLM-011.3`, `MapFragmentWithTrackViewModelTest.kt`)*:
  • Verify that `MapFragmentWithTrackViewModel.uiState.climbs` emits `liveClimbsRepository.allStoredClimbs` directly when `GeneralMapLayer.CLIMBS` is enabled without duplicate execution of `ClimbDeduplicator.deduplicateForDisplay`.
  4. *Targeted Regression Verification Suite (`TST-CLM-011.4`)*:
  • Run targeted tests: `./gradlew testDebugUnitTest --tests "com.atrainingtracker.trainingtracker.database.Climbs*" --tests "com.atrainingtracker.trainingtracker.climbs.*" --tests "com.atrainingtracker.trainingtracker.ui.map.MapFragmentWithTrackViewModel*" --tests "com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutHistoricalClimbBackfillTest"` asserting 100% pass rate.
  5. *Performance Benchmark & Spatial Bounding Test (`TST-CLM-011.5`, `ClimbDeduplicatorTest.kt`)*:
  • Verify that geographic bounding box pre-filtering discards non-overlapping climb pairs in $O(1)$ without evaluating heading or segment cross-track distance.
  • Verify that deduplicating a dense synthetic list of 300 climbs completes in $\le 100\text{ ms}$ on JVM without blocking or thread starvation.

### TST-MAP-071: **PathPreviewMap Immediate Bounds Camera Seeding, Layout Retry & WorkoutSummary Memoization Verification Suite** [Verified]
- **Requirement(s)**: `REQ-MAP-068` (`REQ-MAP-068.1`..`REQ-MAP-068.4`)
- **Component**: `PathPreviewMap.kt`, `WorkoutSummary.kt`, `PathPreviewMapBoundsTest.kt`, `WorkoutSummaryMapMemoizationTest.kt`, `MapPreviewLiteModeTest.kt`
- **Jira**: `ATT-8736` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Synchronous Bounds Resolution & Edge-Case Validation Test (`TST-MAP-071.1`, `PathPreviewMapBoundsTest.kt`)*:
  • Verify priority order (`targetBounds` -> valid `MappablePath` bounds -> composite `allPaths`/`start`/`end`/`apex`) and strict rejection of `null`, `NaN`/`Infinity`, out-of-range lat/lng (`[-90, 90]` / `[-180, 180]`), and `minLat > maxLat` bounds.
  • Verify antimeridian wrap (`sw.longitude > ne.longitude`) center/span calculation and single-point zero-span (`ln(0)` guarded) safe default zoom (`15f`).
  2. *Web Mercator Camera Seeding & Lite Mode Options Parity Test (`TST-MAP-071.2`, `PathPreviewMapBoundsTest.kt`)*:
  • Verify aspect-aware Web Mercator zoom clamps to `[1f, 17f]`, avoids `(0.0, 0.0), zoom = 0f`, and preserves `GoogleMapOptions().liteMode(true)` alongside `.camera(...)`.
  3. *Immediate `MapEffect` Framing, `onSizeChanged` & Retry Test (`TST-MAP-071.3`, `PathPreviewMapBoundsTest.kt`)*:
  • Verify `Modifier.onSizeChanged` tracks non-zero container dimensions (no `BoxWithConstraints`/`SubcomposeLayout`), triggers `newLatLngBounds(bounds, 20)` via `MapEffect`, retries boundedly after transient zero-size `IllegalStateException`, and re-frames on dynamic `bounds` updates.
  4. *`WorkoutSummary` 9-Key `toMapTrack()` Memoization & `targetBounds` Wiring Test (`TST-MAP-071.4`, `WorkoutSummaryMapMemoizationTest.kt`)*:
  • Verify `WorkoutSectionType.MAP` and `WorkoutMediaSection` memoize `toMapTrack()` across unrelated recompositions, invalidate when any of the 9 keys (`id`, `bSportType`, `mapPolyline`, `encodedAltitudes`, `encodedDistances`, `minLat`, `minLng`, `maxLat`, `maxLng`) change, and pass validated `targetBounds` (`0` new `src/main` reads; `Localization Parity: N/A - no UI strings`).
  5. *Contract, Static Audit & `Rule 8.5` Visual Verification (`TST-MAP-071.5`)*:
  • Run `WorkoutClusterSplitMapPreviewTest`, `WorkoutLapsIconContractTest`, `DarkMapAntiFlashOverlayTest`, `DarkMapStyleResolutionTest`, `MapPreviewLiteModeTest`, `RouteItemWaypointContractTest`, `ThemeColorCentralizationAuditTest`, `DeadCodeEliminationContractTest`, `SourceTextReadingAuditContractTest`, and `ArchitectureConformanceContractTest` asserting 100% pass, plus Stage 5 `Rule 8.5` Light/Dark `@Preview` PNG check.

### TST-GEO-003: **Consolidated GeoMath Polyline Projection, Elevation-Gain Hysteresis, Read-Only Cluster Scoring & Lightweight Rename Sync Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Requirement(s)**: `REQ-GEO-003` (`REQ-GEO-003.1`..`REQ-GEO-003.3`)
- **Component**: `GeoMath.kt`, `PolylineProgressTracker.kt`, `ForkRouteMatcher.kt`, `RouteSegmentMatcher.kt`, `ReturnCorridorSnapper.kt`, `TurnByTurnNavigationEngine.kt`, `RouteAutoDetector.kt`, `WaypointDistanceCalculator.kt`, `ClimbDeduplicator.kt`, `GpxRouteImporter.kt`, `TcxCourseParser.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `RoutesDatabaseManager.kt`, `RoutesRepository.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/geo/GeoMathTest.kt::GeoMathTest::testCosLatIsotropyAt50North_eastWestNorthSouthAndDiagonalWithin0_5Percent_TST_GEO_003`, `app/src/test/java/com/atrainingtracker/trainingtracker/geo/GeoMathTest.kt::GeoMathTest::testSingleCanonicalPolylineProjectionExists_TST_GEO_003`, `app/src/test/java/com/atrainingtracker/trainingtracker/geo/GeoMathTest.kt::GeoMathTest::testUnifiedElevationGainHysteresis_andTcxGpxParity_TST_GEO_003`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/RouteAutoDetectorTest.kt::RouteAutoDetectorTest::testDistanceToSegmentMeters_cosLatSymmetryAt50North_TST_GEO_003`, `app/src/test/java/com/atrainingtracker/trainingtracker/database/EditWorkoutClusterTest.kt::EditWorkoutClusterTest::testGetClusterScores_reconcilesStaleHitCountAgainstWorkoutSummaries`, `app/src/test/java/com/atrainingtracker/trainingtracker/repositories/RoutesRepositorySyncTest.kt::RoutesRepositorySyncTest::testSyncClusterNameChange_updatesRouteWithoutCallingClusterEngine_TST_PER_048_2` (`ATT-8133`)
- **Jira**: `ATT-8133` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Canonical `PolylineProjection` & $\cos(\phi)$ Isotropy Across All Projectors (`TST-GEO-003.1`, `GeoMathTest.kt`, `RouteAutoDetectorTest.kt`)*:
  • Assert `com.atrainingtracker.trainingtracker.routes.PolylineProjection` no longer exists and `ForkRouteMatcher.projectOntoPolyline()` returns `geo.PolylineProjection`.
  • Verify East-West, North-South, and 45° diagonal lateral offsets at 50° N (and 65° N) match true offset within `< 0.5 %` across `GeoMath`, `RouteAutoDetector`, `ClimbDeduplicator`, `PolylineProgressTracker`, `ForkRouteMatcher`, `ReturnCorridorSnapper`, `TurnByTurnNavigationEngine`, `WaypointDistanceCalculator`, and `RouteSegmentMatcher`.
  2. *Unified Elevation-Gain Hysteresis Parity (`TST-GEO-003.2`, `GeoMathTest.kt`, `GpxRouteImporterElevationTest.kt`, `TcxCourseParserTest.kt`)*:
  • Verify `GeoMath.calculateElevationGain()` suppresses `< 2.0 m` noise, handles null/NaN/Infinity safely, and matches `TcxCourseParser` & `GpxRouteImporter` outputs identically.
  3. *Read-Only `getClusterScores()` & Zero-Geometry-Reload Rename Sync (`TST-GEO-003.3`, `EditWorkoutClusterTest.kt`, `RoutesRepositorySyncTest.kt`, `WorkoutClusterRepositoryTest.kt`)*:
  • Verify `WorkoutClusterEngine.getClusterScores()` projects authoritative counts in-memory with `0` SQLite writes (`updateCluster`/`insertCluster`/`deleteCluster` never called).
  • Verify `RoutesRepository.syncClusterNameChange()` and `updateRouteSummary()` update metadata in-place with `0` calls to `getAllRoutes()`, `getRouteByClusterId()`, or `getRoutePath()`, and `WorkoutClusterRepository.onRouteSyncedClusterRename()` patches `_allClusters` in-place without calling `getAllClusters()`.

### TST-GEO-004: **Route Matching Optimization & Correctness, Layer Decoupling, Physiology Monolith/Detekt Ratchet & Test/Kover Governance Verification Suite** [Verified]
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-GEO-004` (`REQ-GEO-004.1`..`REQ-GEO-004.4`)
- **Component**: `RouteDivergenceDetector.kt`, `RouteAutoDetector.kt`, `RouteSegmentMatcher.kt`, `RouteWaypoint.kt`, `PathPoint.kt`, `CropSamplePoint.kt`, `LapData.kt`, `ZoneThresholdModels.kt`, `HrvThresholdModels.kt`, `RouteSportMatcher.kt`, `RegionNameResolver.kt`, `PowerPhysiologyCalculator.kt`, `CropCoordinator.kt`, `tools/generate_test_evidence.py`, `tools/check_static_analysis_baselines.py`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/routes/RouteDivergenceDetectorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/RouteAutoDetectorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/RouteSegmentMatcherTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/WaypointTypeClassificationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/domain/crop/CropCoordinatorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/physiology/PowerPhysiologyCalculatorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `tools/test_check_static_analysis_baselines.py`, `tools/test_generate_test_evidence.py`
- **Verification Evidence**: `748/748` Android targeted unit/Robolectric Compose/contract tests PASS across `80` suites (`routes.*`, `geo.*`, `domain.*`, `zones.*`, `location.*`, `physiology.*`, `elevation.*`, `ArchitectureConformanceContractTest`, `StaticTestHygieneContractTest`, `DeadCodeEliminationContractTest`), `:app:detekt` `0` issues with `-263` baseline burn-down (`7,790 -> 7,527`), `:app:compileOpensourceDebugKotlin` PASS, `34/34` ticket Python unit tests PASS (`test_check_static_analysis_baselines.py`, `test_generate_test_evidence.py`; `676/676` across `10` suites in `auto_gate.py`), live `emulator-5554` smoke launch `0` crashes, evidence bundle `docs/engineering/test_evidence/tickets/ATT-10231/` (`ATT-10231`)
- **Jira**: `ATT-10231` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Route Matching Optimization, Concurrency, Bearing & Locale Safety (`TST-GEO-004.1`, `RouteDivergenceDetectorTest`, `RouteAutoDetectorTest`, `RouteSegmentMatcherTest`, `WaypointTypeClassificationTest`)*:
  • Verify `RouteDivergenceDetector.pointAtDistance()` returns `null` (never Null-Island `(0.0, 0.0)`) on empty path, binary search matches exact linear interpolation across dense polylines, and windowed lookahead preserves exact fork detection accuracy.
  • Verify `RouteAutoDetector` ranks routes by true minimum segment distance (not first segment `<= 50 m`), prunes expired dismissals using injectable monotonic clock, remains thread-safe under concurrent `dismissRoute`/`evaluateMatchingRoutes`, and matches `GeoUtils` bearing/angle results.
  • Verify `RouteSegmentMatcher` skips distant segments via BBox pre-filter, resolves genuine bearing past duplicate start/end vertices without defaulting to `0°` North, and normalizes arbitrary bearings (`> 360°`, `< -360°`) via `% 360.0`.
  • Verify `RouteWaypoint.fromGpx`/`fromTcx` under `Locale.forLanguageTag("tr-TR")` accurately classifies `"FIRST AID"`, `"VIEW"`, `"PICNIC"`, classifies compound `*hütte` names (`"Berghütte"`, `"Almhütte"`, etc.) as `POI_FOOD` while preserving `"Schutzhütte"`, `"Wetterschutzhütte"`, `"Bergschutzhütte"`, `"Notschutzhütte"`, and `"Notunterstand"` -> `POI_SHELTER` (plus German outdoor compounds across all categories), and rejects word-boundary collisions (`"Bypass"`, `"Passau"`, `"Sparkasse"`, `"Volksbank"`, `"Essen"`, `"Hessen"`, `"Overpass"`, `"Underpass"`, `"Autobahnkreuz"` -> `GENERIC`).
  2. *Pure Layer Decoupling & Cross-Flavor Compilation (`TST-GEO-004.2`, `ArchitectureConformanceContractTest`, `:app:compileOpensourceDebugKotlin`)*:
  • Verify `0` upward `com.atrainingtracker.trainingtracker.ui.*` imports across `geo/`, `domain/`, `zones/`, `location/`, and `routes/`, `ArchitectureConformanceContractTest` passes (`0` Compose imports in `domain/`/`physiology/`), and both Play & OpenSource flavors compile cleanly with Java callers (`LapsDatabaseManager`, `SegmentsDatabaseManager`, `GCFileWriter`).
  3. *Physiology Monolith Decomposition & Detekt Ratchet (`TST-GEO-004.3`, `PowerPhysiologyCalculatorTest`, `:app:detekt`, `test_check_static_analysis_baselines.py`)*:
  • Verify all decomposed `PowerPhysiologyCalculator` files are `<= 600 LoC`, golden-value unit tests pass with `0` regressions, `:app:detekt` reports `0` new violations, and `check_static_analysis_baselines.py --base-ref sprint/2026-12-25_02_Spät` passes at the new lower `DEFAULT_DETEKT_CEILING`.
  4. *`CropCoordinator` Concurrency, `§5.4` Source-Grep Cleanup, `@Tst` Adoption & Kover Critical Packages (`TST-GEO-004.4`, `CropCoordinatorTest`, `StaticTestHygieneContractTest`, `test_generate_test_evidence.py`)*:
  • Verify `CropCoordinator.mutex` serializes concurrent crop/export critical sections cleanly.
  • Verify all 8 target-package entries removed from `app/source-reading-baseline.txt`, all 39 target-package entries removed from `app/tst-annotation-baseline.txt`, and `CRITICAL_SUBSYSTEMS` in `tools/generate_test_evidence.py` includes `physiology`, `geo`, and `elevation` with passing Python unit tests.

### TST-GEO-005: **Climb Math Hardening, GeoMath Consolidation, Segment Encapsulation & Test/Baseline Governance Verification Suite** [Verified]
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Requirement(s)**: `REQ-GEO-005` (`REQ-GEO-005.1`..`REQ-GEO-005.4`)
- **Component**: `Climb.kt`, `ClimbDetector.kt`, `ClimbDeduplicator.kt`, `GeoMath.kt`, `MapUtils.kt`, `GradeFormatter.kt`, `MetricFormatterContext.kt`, `LiveClimbSheet.kt`, `ClimbOnMapScreen.kt`, `RouteOnMapScreen.kt`, `SportingJourneyInsightsSections.kt`, `SegmentsDatabaseManager.java`, `SegmentsRepository.kt`, `LiveSegmentsRepository.kt`, `StravaSegmentsSyncWorker.kt`, `LiveClimbsRepository.kt`, `WorkoutClimbIngestionCoordinator.kt`, `StravaDataPurgeManager.kt`, `ElevationCacheDatabaseManager.kt`, `AttFusedDemResolver.kt`, `tools/generate_test_evidence.py`, `tools/check_static_analysis_baselines.py`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/ClimbDetectorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/ClimbDeduplicatorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/ClimbCategorizationFormulaTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/ClimbNormalizationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/WorkoutClimbIngestionCoordinatorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/LiveClimbsRepositoryTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/LiveClimbsBoundedOverviewTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/geo/GeoMathTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/segments/LiveSegmentsRepositoryContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/segments/SegmentsDatabaseManagerPrTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/onlinecommunities/strava/StravaDataPurgeManagerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/database/ElevationCacheDatabaseManagerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/climbs/ClimbTitleLocalizationScreenshotTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/sportingjourney/SportingJourneyInsightsUiTest.kt`, `tools/test_check_static_analysis_baselines.py`, `tools/test_generate_test_evidence.py`
- **Verification Evidence**: Post-Bounce-1/5 targeted Gradle `:app:testDebugUnitTest --rerun` (`479/479 PASS` across `80` suites covering `climbs.*`, `segments.*`, `geo.*`, `ui.climbs.*`, `ui.routes.*`, `ui.sportingjourney.*`, `GradeFormatterTest`, `ElevationCacheDatabaseManagerTest`, `StravaDataPurgeManagerTest`; `0` new compiler warnings on modified files), Python `tools/test_generate_test_evidence.py` + `tools/test_check_static_analysis_baselines.py` + `tools/test_verify_requirement_governance.py` (`229/229 PASS`), `check_static_analysis_baselines.py --require-pmd --base-ref sprint/2026-12-26_01_Früh` PASS (`Detekt 7527->7387`, `PMD 60->58`), refreshed Light/Dark German screenshot `ATT-10251_climb_titles_light_dark.png` inspected via `read_file`, and machine-generated bundle `docs/engineering/test_evidence/tickets/ATT-10251/` (`ATT-10251`).
- **Jira**: `ATT-10251` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Climb Math & Edge-Case Hardening (`TST-GEO-005.1`, `ClimbDetectorTest`, `ClimbDeduplicatorTest`, `ClimbCategorizationFormulaTest`, `ClimbNormalizationTest`)*:
  • Verify `ClimbDetector.detectClimbs()` skips `NaN`/`Infinity` altitude/distance/coordinate points, breaks safely on negative `deltaDist`, trims trailing steep summit spikes to preserve valid prior sub-climbs while still rejecting uniform-ramp post-summit calibration snaps, and guards `calculateFietsIndex()` / `fromScore()` / `fromFormula()` against negative gain and non-finite inputs.
  • Verify `ClimbDeduplicator.computeDistanceMeters()` clamps `a.coerceIn(0.0, 1.0)` on antipodal coordinates, `GeoBoundingBox` + `ClimbDeduplicator` handle `±180°` antimeridian wraparound accurately, and `Climb.normalizedPathPoints` lazily caches the mapped instance across repeated accesses while returning the identical `pathPoints` reference when already zero-based.
  2. *`GeoMath` Migration, `GradeFormatter` & Dynamic Climb Titles (`TST-GEO-005.2`, `GeoMathTest`, `MapStabilityAndGeometryResilienceTest`, `ClimbDetailLocalizationTest`, `LiveClimbSheetLayoutTest`)*:
  • Verify `GeoMath.latitudeDegreeInMeters` and `GeoMath.longitudeDegreeInMeters` match WGS-84 ellipsoid formula values across equatorial, mid-latitude, and polar edge cases (plus non-finite guards), `MapUtils.calculateOrthogonalLine` delegates cleanly, and `SegmentHelper.java` is removed.
  • Verify `GradeFormatter` formats percentage, average (`Ø`), and max grades locale-aware (`en` dot vs `de` comma) and `LiveClimbSheet`/`ClimbOnMapScreen`/`RouteOnMapScreen` dynamically adapt auto-generated `" @ "` climb titles to active locale/units.
  3. *`§2.5` Encapsulation & Detekt/PMD Ratchet (`TST-GEO-005.3`, `StravaDataPurgeManagerTest`, `ElevationCacheDatabaseManagerTest`, `check_static_analysis_baselines.py`, `:app:detekt`)*:
  • Verify `StravaDataPurgeManager.executeLocalDataPurge()` delegates segment wipe to `SegmentsRepository.purgeAllSegmentsData()`, `ElevationCacheDatabaseManager.seedFromSegments(SegmentsRepository)` seeds stream elevations without importing `SegmentsDatabaseManager`, `app/pmd-baseline.xml` drops from `60 -> 58`, `app/detekt-baseline.xml` drops monotonically with `0` `:app:detekt` issues, and `test_check_static_analysis_baselines.py` passes at the new lower ceilings.
  4. *Test Hygiene, `@Tst` Adoption & Kover `critical_packages` (`TST-GEO-005.4`, `LiveSegmentsRepositoryContractTest`, `SegmentsDatabaseManagerPrTest`, `WorkoutClimbIngestionCoordinatorTest`, `StaticTestHygieneContractTest`, `SourceTextReadingAuditContractTest`, `test_generate_test_evidence.py`)*:
  • Verify `LiveSegmentsRepositoryContractTest` runs behavioral flow/immutability assertions with zero `File.readText()`, `SegmentsDatabaseManagerPrTest`/`LiveClimbsRepositoryTest`/`LiveClimbsBoundedOverviewTest` instantiate without constructor reflection, all `10` unannotated `segments/`/`climbs/` test files adopt `@Tst`, `app/source-reading-baseline.txt` (`-1`) and `app/tst-annotation-baseline.txt` (`-10`) ratchet down, `WorkoutClimbIngestionCoordinatorTest` covers empty/exception fallback paths, and `CRITICAL_SUBSYSTEMS` tracks `segments` & `climbs`.

### TST-MAP-072: **Full-Screen Workout Map Mode, Workout Details Parity & Optional Technical Track Sheet Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-069` (`REQ-MAP-069.1`..`REQ-MAP-069.4`)
- **Component**: `WorkoutMapLayerModels.kt`, `FullScreenWorkoutMapOverlay.kt`, `ATrainingTrackerMap.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutMapLayerPreferencesTest.kt`, `FullScreenWorkoutMapUiTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/WorkoutMapLayerPreferencesTest.kt` (`9/9 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/FullScreenWorkoutMapUiTest.kt` (`6/6 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/FullScreenWorkoutMapScrubberUiTest.kt` (`4/4 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/TrackOnMapLayersUiTest.kt` (`3/3 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapLayerSwitcherUiTest.kt` (`4/4 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPreferencesAndStorageTest.kt` (`5/5 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapThemeManagerTest.kt` (`4/4 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt` (`11/11 PASS`), live `emulator-5554` Light & Dark screenshots `docs/engineering/walkthroughs/img/ATT-9716_*.png` (`ATT-9029`, `ATT-9716`)
- **Jira**: `ATT-9029`, `ATT-9716` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Optional Track Resolution, Workout Details Spatial Parity & Downgrade-Safe Persistence (`TST-MAP-072.1`, `WorkoutMapLayerPreferencesTest.kt`)*:
  • Verify `resolveOptionalTechnicalTrackTypes(...)` returns strictly available optional technical track sources (`GPS`, `FUSED`, `ATT_FUSED`) excluding `TrackType.BEST` (or the sole primary fallback track when `BEST` is absent) and returns empty when `showTechnicalTracks == false`.
  • Verify `resolveFullscreenWorkoutMapContent(...)` always includes the recorded primary track (even if `enabledTrackTypes` is empty), adds enabled optional technical tracks without duplication, and automatically includes Workout Details spatial overlays (`segments`, `routes`, `markers` + lap start/end markers, `lapHighlight`) while leaving `knownLocations` and `climbs` empty.
  • Verify downgrade-safe `MyPreferenceManager.workoutMapLayerConfigFlow` compatibility and `DarkMapStyle.resolveExplicitMapProperties(...)`.
  2. *Behavioral Compose UI Full-Screen Entry, Exit, Conditional Layers Button & Track-Only Sheet (`TST-MAP-072.2`, `FullScreenWorkoutMapUiTest.kt`)*:
  • Render via Robolectric `createComposeRule()` asserting Expand button opens full-screen without header/tab chrome, Close (`X`) and system Back close sheet then full-screen cleanly, Light mode renders `TERRAIN` and Dark mode renders dark-styled `NORMAL` (matching Workout Details), floating Layers button is hidden when zero optional technical tracks exist or `showTechnicalTracks == false`, and `WorkoutMapLayersSheet` renders strictly available optional technical tracks (`GPS`, `Google Fused`, `ATT Fused`) with zero base-map or spatial-overlay toggles and primary track always shown.
  3. *Localization & Live Emulator Visual Inspection (`TST-MAP-072.3`)*:
  • Run `TranslationParityTest` across all 9 locales and live `emulator-5554` verification capturing Light & Dark PNG screenshots of the streamlined `Track Layers` sheet (`GPS`, `Google Fused`, `ATT Fused`) and single-track full-screen view with hidden Layers button (`Rule 8.5`).

### TST-MAP-073: **Full-Screen Workout Map Collapsible Metric Scrubber & Bidirectional Position Sync Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-070` (`REQ-MAP-070.1`..`REQ-MAP-070.4`)
- **Component**: `FullScreenWorkoutScrubberModels.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `FullScreenWorkoutMapOverlay.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `MapDetailLayout.kt`, `TelemetryChartGestures.kt`, `FullScreenWorkoutScrubberModelsTest.kt`, `FullScreenWorkoutMapScrubberUiTest.kt`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/FullScreenWorkoutScrubberModelsTest.kt` (`8/8 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/FullScreenWorkoutMapScrubberUiTest.kt` (`4/4 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/FullScreenWorkoutMapUiTest.kt` (`6/6 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/TelemetryChartGesturesAndCacheTest.kt` (`12/12 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/segments/LiveSegmentSheetContractTest.kt` (`7/7 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt` (`11/11 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt` (`11/11 PASS`), live `emulator-5554` Light & Dark screenshots `docs/engineering/walkthroughs/img/ATT-9030_*.png` (`ATT-9030`)
- **Jira**: `ATT-9030` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Dynamic Metric Availability, Default Resolution & Live Readout Formatting (`TST-MAP-073.1`, `FullScreenWorkoutScrubberModelsTest.kt`)*:
  • Verify `resolveAvailableScrubberMetrics(...)` includes strictly streams with recorded valid data in `activeScrubPath`, gates `W_PRIME_BAL` on `enableCriticalPowerModel && hasPowerData`, and returns empty list for `< 2` points or bare lat/lng tracks.
  • Verify `resolveDefaultScrubberMetric(...)` selects `ELEVATION` when present and falls back to the first available stream otherwise.
  • Verify `formatFullScreenScrubReadout(...)` produces `Distance · Time · Selected Metric` (including zone tags where thresholds exist and sport-adapted Speed vs Pace) plus non-duplicating secondary context (`Elevation/Grade`, `HR`, `Power`, `Speed/Pace`, `Cadence`) and linear altitude interpolation.
  2. *Behavioral Compose UI Scrubber Switching, Collapse/Expand, Persistent Drag-End & Bidirectional Sync (`TST-MAP-073.2`, `FullScreenWorkoutMapScrubberUiTest.kt`)*:
  • Verify switching between available metrics (`Elevation` $\rightarrow$ `Power` / `Heart Rate`) renders the selected metric graph and updates the live floating readout pill while keeping `selectedDistance` synced to `mapSlot`.
  • Verify dragging along the scrubber graph retains the final scrubbed distance on finger lift (`clearSelectionOnDragEnd = false`) and clear (`×`) dismisses the selection cleanly.
  • Verify tapping Collapse hides the graph into the minimal expand pill and tapping Expand restores the graph and active readout pill.
  • Verify bidirectional scrub sync across `WorkoutDetailTabbedContent` / `MapDetailLayout` $\leftrightarrow$ `FullScreenWorkoutMapContent`: opening full-screen at `14.2 km` highlights `14.2 km` immediately; scrubbing to `21.5 km` in full-screen and closing updates Workout Details to `21.5 km`.
  3. *Localization, Contract & Live Emulator Visual Inspection (`TST-MAP-073.3`)*:
  • Run `TranslationParityTest` across all 9 locales, `LiveSegmentSheetContractTest`, `ArchitectureConformanceContractTest` (`MapDetailLayout.kt <= 1,500` LoC), `FullScreenWorkoutMapUiTest`, and live `emulator-5554` verification capturing expanded/collapsed/metric-switched/readout PNG screenshots in Light & Dark modes inspected via `read_file` (`Rule 8.5`).

### TST-MAP-074: **Mapsforge Offline Vector `TileProvider`, Orthogonal Base-Map Mode & `ATrainingTrackerMap` Verification Suite** [Verified]
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-071` (`REQ-MAP-071.1`..`REQ-MAP-071.6`)
- **Component**: `OfflineMapGraphicInitializer.kt`, `MapBaseSource.kt`, `OfflineMapPreferences.kt`, `OfflineMapStorage.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineOsmAttributionBadge.kt`, `ATrainingTrackerMap.kt`, `MapContentScope.kt`, `EditKnownLocationDialog.kt`, `ManualClusterScreen.kt`, `LapEditBottomSheet.kt`, `TrainingApplication.java`, `app/proguard-rules.pro`
- **Verification Evidence**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/SecondaryInteractiveMapsOfflineOsmTest.kt` (`7/7 PASS`, `ATT-9853`/`ATT-11066`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/MapsforgeOfflineTileProviderTest.kt` (`19/19 PASS` incl. `ATT-9822` HiDPI `512x512` capability gating & dynamic LRU tests), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPreferencesAndStorageTest.kt` (`8/8 PASS` incl. `OfflineMapTileProviderManager` HiDPI vs constrained Robolectric config tests), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapMemoryTrimHelperTest.kt` (`3/3 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/ATrainingTrackerMapOfflineModeTest.kt` (`7/7 PASS`, `ATT-11066`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapMemoryChurnAndZoomIsolationTest.kt` (`4/4 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/PathPreviewMapOfflineInvariantTest.kt` (`1/1 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapPolylineMemoryStabilityTest.kt` (`4/4 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/DarkMapStyleResolutionTest.kt` (`8/8 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/PathPreviewMapBoundsTest.kt` (`8/8 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/WorkoutMapLayerPreferencesTest.kt` (`8/8 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/proguard/ProGuardRulesContractTest.kt` (`3/3 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt` (`11/11 PASS`), `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt` (`14/14 PASS`), live `emulator-5554` Light & Dark screenshots `docs/engineering/walkthroughs/img/ATT-8175_offline_map_light.png` & `ATT-8175_offline_map_dark.png` (`ATT-8175`), `ATT-9822` `emulator-5554` smoke evidence (`docs/engineering/test_evidence/tickets/ATT-9822/`), `ATT-9853` `emulator-5554` Light/Dark/fallback screenshots (`docs/engineering/test_evidence/tickets/ATT-9853/screenshots/`), and `ATT-11066` live `emulator-5554` Monaco in-coverage Offline OSM & Alpe d'Huez out-of-coverage Google Maps fallback screenshots (`docs/engineering/walkthroughs/img/ATT-11066_in_coverage_osm.png`, `docs/engineering/walkthroughs/img/ATT-11066_out_of_coverage_google_fallback.png`, `docs/engineering/test_evidence/tickets/ATT-11066/`)
- **Jira**: `ATT-8175`, `ATT-9822`, `ATT-9853`, `ATT-11066` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Thread-Safe `MapsforgeOfflineTileProvider`, Multi-Region Stitching, Capability-Gated `512x512` HiDPI Tiles, Dynamic Bounded LRU & Hot-Swap (`TST-MAP-074.1`, `MapsforgeOfflineTileProviderTest.kt`, `OfflineMapPreferencesAndStorageTest.kt`)*:
  • Verify `MultiMapDataStore(DataPolicy.RETURN_ALL)` configuration across multiple `.map` files, skipping empty/corrupt/partial files individually.
  • Verify capability-gated `selectTileSize(...)` and `OfflineMapTileProviderManager` resolution: selects `512x512 px` ONLY when `density >= 2.0f && !isLowRamDevice && memoryClass >= 256 && totalMem >= 4 GiB`, falling back cleanly to `256x256 px` when any single gate fails or on `context == null` / `sdkInt == 0`.
  • Verify `computeNormalizedUserScaleFactor(512, deviceScaleFactor)` yields `effectiveScaleFactor == 2.0f` across `2.0f`/`2.625f`/`3.0f` densities (no double-scaling), `computePngBufferBytes(512) == 64 KiB` vs `16 KiB`, `getTile(...)` emits `Tile(512, 512, ...)` vs `Tile(256, 256, ...)`, and `computeDynamicCacheBytes(...)` caps `<= 16 MiB` (`<= 8 MiB` on `isLowRamDevice`) in `256` mode (or if `memoryClass < 256`) while scaling to `24–32 MiB` ONLY in `512` mode with `!isLowRamDevice && memoryClass >= 256`.
  • Verify bounded PNG `ByteBoundedTileLruCache` hits skip re-rasterization, `trimMemory()` and `reload()`/`close()` evict deterministically without blocking or clearing live `RenderThemeFuture` resources, and out-of-bounds/closed/empty calls return `TileProvider.NO_TILE`.
  • Stress-test concurrent `getTile(x, y, zoom)` worker threads against simultaneous `reload()` and `close()` calls asserting `0` exceptions, generation-fenced cache integrity, and monotonic `revisionFlow` increments.
  2. *Orthogonal `MapBaseSource` Persistence, Storage Discovery, `SDK_INT == 0` Bootstrap & ProGuard Contracts (`TST-MAP-074.2`, `OfflineMapPreferencesAndStorageTest.kt`, `ProGuardRulesContractTest.kt`)*:
  • Verify `OfflineMapPreferences` persists `GOOGLE`/`OFFLINE_OSM` in isolated `"offline_map_prefs"` with reactive `StateFlow` updates and defensive unknown-token fallback without altering `WorkoutBaseMapType`.
  • Verify `OfflineMapStorage.listInstalledMapFiles(...)` discovers valid `*.map` files sorted deterministically while filtering `.tmp`/`.part`/empty files.
  • Verify `OfflineMapGraphicInitializer` safely no-ops at `SDK_INT == 0` and stays idempotent on Android/Robolectric; verify `ProGuardRulesContractTest` covers `org.mapsforge.**`, `com.caverock.androidsvg.**`, and `MapBaseSource` reflection safety.
  3. *`ATrainingTrackerMap` Offline Mode, Dynamic Coverage Fallback, Z-Order, Attribution Badge, Zero-Recomposition Pan Isolation & `PathPreviewMap` Invariance (`TST-MAP-074.3`, `ATrainingTrackerMapOfflineModeTest.kt`, `PathPreviewMapOfflineInvariantTest.kt`, `MapPolylineMemoryStabilityTest.kt`, `ATT-11066`)*:
  • Verify `resolveOfflineAwareMapProperties` resolves `MapType.NONE` with null custom style iff `OFFLINE_OSM && installedMapCount > 0 && isTargetCovered` and falls back to Google (`mapTypeOverride`/`useMutedStyle`/`DarkMapStyle`) when `GOOGLE`, `0` maps installed, or uncovered.
  • Verify `resolveMapCoverageTarget` isolates `EXPLICIT_BOUNDS` (`initialBounds` only), entity-focused modes (`FIT_PRIMARY`/`TRACK_AND_MARKERS` via bounded `MapContentScopeImpl.extractCoverageTargetPoints()` + un-fitted seed guard), and camera-driven modes (`FOLLOW_ME`/`LOCAL_SEGMENTS`/`LOCAL_ROUTES`/`NONE`).
  • Verify `rememberOfflineBaseMapState` falls back to Google Maps for out-of-coverage segments/tracks (Alpe d'Huez vs Germany/Austria `.map`), renders Offline OSM when covered or partially overlapping, updates dynamically when panning across borders, fails safe on empty/Null-Island geometry, and triggers `0` recompositions across `100` pan frames within constant coverage.
  • Verify `OFFLINE_BASE_TILE_Z_INDEX == -100f`, process-shared `MapsforgeOfflineTileProvider` referential stability (`===`) across 1-Hz updates (`REQ-MAP-051`), behavioral Compose UI rendering of `OfflineOsmAttributionBadge` (`© OpenStreetMap contributors`, `createComposeRule()`), and `PathPreviewMap` Lite-Mode invariance.
  4. *9-Language Localization, Architecture Conformance & Live Emulator Verification (`TST-MAP-074.4`)*:
  • Run `TranslationParityTest` across all 9 locales (`values*/strings_offline_maps.xml`), `ArchitectureConformanceContractTest` (`TrainingApplication.java <= 2,050` LoC, `docs/architecture.md` updated), and live `emulator-5554` verification capturing Light & Dark PNG screenshots inspected via `read_file` (`Rule 8.5`).
  5. *Secondary Interactive Maps Offline OSM Parity & Dynamic Coverage Policy (`TST-MAP-074.5`, `SecondaryInteractiveMapsOfflineOsmTest.kt`, `ATT-9853`, `ATT-11066`)*:
  • Verify `isOfflineBaseTargetCovered`, `resolveDynamicOfflineCoverage` (legacy OR mode & `preferCameraWhenPannedAway` policy), and `resolveOfflineBaseMapProperties` activate `MapType.NONE` (preserving `isMyLocationEnabled`) when `OFFLINE_OSM` is selected and installed `.map` bounds cover target points/bounds, and fall back to Google Maps (`DarkMapStyle`) when `GOOGLE`, `0` maps installed, or target geometry is uncovered.
  • Verify `OfflineMapTileProviderManager` `installedBoundsFlow`, Light/Dark theme hot-swap, and Compose UI rendering across `EditKnownLocationDialog` (`LocationMiniMap`), `ManualClusterScreen`, and `LapEditBottomSheet` (`OfflineOsmAttributionBadge` visibility, zero regressions on radius slider/markers/polylines, and `GoogleMapsAvailabilityGuard` placeholder parity).

### TST-MAP-075: **Offline Maps Manager Catalog, Scoped Storage, Download Worker & Compose UI Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-072` (`REQ-MAP-072.1`..`REQ-MAP-072.5`)
- **Component**: `OfflineMapStorage.kt`, `OfflineMapPreferences.kt`, `OfflineMapTileProviderManager.kt`, `OfflineMapHeaderParser.kt`, `OfflineMapCatalog.kt`, `OfflineMapDirectoryBrowser.kt`, `OfflineMapRepository.kt`, `OfflineMapPartialDownloadStore.kt`, `OfflineMapZipExtractor.kt`, `OfflineMapDownloadQueue.kt`, `OfflineMapDownloadWorker.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `OfflineMapsCatalogComponents.kt`, `MapInitialLocationResolver.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `NavigationSection.kt`, `MapScreenWithTrack.kt`, `AndroidManifest.xml`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapZipExtractorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapHeaderParserAndCatalogTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapDirectoryBrowserTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPartialDownloadStoreTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapRepositoryAndWorkerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapsScreenUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/tracker/MergedManifestFgsAuditTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/navigation/NavigationDrawerAndDialogContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/navigation/NavigationDrawerStateTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/navigation/AppNavigationDrawerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/navigation/SingleActivityNavigationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/theme/ThemeColorCentralizationAuditTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`
- **Jira**: `ATT-8174` / `ATT-9773` / `ATT-9771` / `ATT-9770` / `ATT-9806` / `ATT-9862` / `ATT-10048` / `ATT-10045` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Binary Header Parser, Dynamic/Cached Worldwide Catalog, Country Grouping, Alphabetical Sort & GPS -> Locale Fallback (`TST-MAP-075.1`, `OfflineMapHeaderParserAndCatalogTest.kt`, `OfflineMapDirectoryBrowserTest.kt`)*:
  • Verify `OfflineMapHeaderParser` parses valid synthetic Mapsforge v5 headers (`magic`, `version`, `creationDateMs`, WGS84 `OfflineMapBounds`) and rejects non-map/truncated/corrupt byte streams safely; verify `OfflineMapBounds.UNKNOWN.isValid() == false`.
  • Verify every entry in `OfflineMapCatalog.ALL_REGIONS` enforces strict HTTPS `https://download.mapsforge.org/maps/v5/...` URLs, unique IDs, valid bounding boxes, and accurate GPS recommendations (Munich -> Bayern, Stuttgart -> Baden-Württemberg, Beijing -> China Beijing, Monaco -> Monaco), while unavailable/Null-Island/out-of-box GPS falls back cleanly to device `Locale` (`fr_FR` -> France, `ja_JP` -> Japan, `zh_CN` -> China, language-only `pl` -> Poland).
  • Verify `OfflineMapDirectoryBrowser` parses Apache `mod_autoindex` HTML (`europe/`, `asia/`, `asia/china/`, `north-america/`, `russia/`), ignores `.map.old`/queries/traversal/external URLs, enforces `.followSslRedirects(false)` and `isTrustedMapsforgeDirectoryUrl`, persists/reloads JSON disk cache honoring 24 h TTL with offline static fallback, collapses multi-region countries under localized alphabetical `OfflineMapCountryGroup` headers, and pins the user's prioritized country first.
  2. *Scoped Storage, Handle-Safe Deletion, Hardened `.map.zip` Extraction & Serialized FIFO Download Queue (`TST-MAP-075.2`, refined in `ATT-10048`, `ATT-10045`, `OfflineMapZipExtractorTest.kt`, `OfflineMapRepositoryAndWorkerTest.kt`)*:
  • Verify `OfflineMapRepository.deleteInstalledMap` closes open `MultiMapDataStore` handles before deleting the file on disk and triggers provider reload; verify path-traversal inputs are rejected.
  • Verify `OfflineMapZipExtractor` and `OfflineMapDownloadWorker.executeDownloadCoreWithRange` enforce trusted HTTPS mirror URLs (`download.freizeitkarte-osm.de/android/latest/*.map.zip` and `download.mapsforge.org/maps/v5/*.map`), extract single `.map` entries cleanly with zero `.part`/`.part.meta`/`.extract.tmp` leftovers, reject Zip-Slip traversal entries (`../`, `/etc/passwd`, `C:\`), enforce zip-bomb size/entry-count ceilings without draining `closeEntry()`, reject corrupt archives/headers and insufficient disk space (accounting for zip + `1.5×` extracted + `50 MiB`), resume interrupted `.map.zip` archives via HTTP `206 Range`, support in-place atomic upgrade of legacy v5 `.map` files to contour-enabled v4 `.map` files, and persist Wi-Fi-only preference in `OfflineMapPreferences`.
  • Verify `OfflineMapDownloadQueue` and `OfflineMapDownloadWorker` serialize multi-region enqueues (`de_bayern`, `de_baden_wuerttemberg`, `eu_monaco`) strictly 1-at-a-time in FIFO order (`maxConcurrentStreams == 1`), isolate cancelling a queued region without disturbing the active download, promote the next queued region on active cancel or active failure, and self-heal via `reconcileQueueWithWorkInfos`.
  3. *Behavioral Compose UI, Settings Drawer Reachability, Manual Import Removal & Contract Guards (`TST-MAP-075.3`, refined in `ATT-9806`, `ATT-9862`, `ATT-10048`, `OfflineMapsScreenUiTest.kt`, `OfflineMapDirectoryBrowserTest.kt`, `NavigationDrawerAndDialogContractTest.kt`, `NavigationDrawerStateTest.kt`, `AppNavigationDrawerTest.kt`, `SingleActivityNavigationTest.kt`, `AndroidViewModelReflectionContractTest.kt`)*:
  • Render `OfflineMapsScreen` via `createComposeRule()` asserting installed map display, delete confirmation dialog & callback, recommended & catalog sections, search filter, Wi-Fi-only toggle, binary `Google Maps` vs `Offline OSM` segmented button, absence of manual `.map` / `.zip` / `.xml` import buttons (`offline_maps_import_button`, `offline_maps_import_theme_button`, `offline_maps_import_theme_hint`, `offline_maps_clear_theme_button`) and overflow menu (`ATT-10048`), distinct `Downloading…` vs `Queued…` (`In Warteschlange…` in `de` `360dp` stress locale) status rendering, and independent Cancel action; verify `OfflineMapsScreenContent` renders `offline_maps_menu_button` (`onOpenDrawer`) in top-level drawer mode vs. `offline_maps_back_button` (`onNavigateBack`) in pushed contextual mode, verify `R.id.drawer_offline_maps` sits directly below `R.id.drawer_display_settings` in `Settings` with bidirectional `NavRoutes` mapping (`offline_maps?pushed={pushed}`), and assert the buried `navigation_section_offline_maps_entry` row is retired from `NavigationSection`.
  • Verify prioritized user region (`Deutschland`) and any country group with active downloads, installed/recommended entries, or active search hits collapses reliably on the first header tap (`collapsedCountryKeys` / `isCountryGroupExpanded`) and re-expands cleanly on the second tap, toggling distinct expanded vs. collapsed chevron tags (`catalog_country_chevron_expanded_*` vs. `catalog_country_chevron_collapsed_*`) and keeping offline-empty `Retry` CTA clickable inside `ExpandedCountryChildRowContainer`.
  • Verify unloaded multi-region country subfolders (`Niederlande` with 1 bundled full-country pack and `isSubfolderLoaded = false`) render localized tap-to-load prompt (`"Sub-regions · Tap to load"` / `"Regionen · Tippen zum Laden"`, never `"1 region"` or `"1+ regions"`), show inline loading footer while fetching, and transition to exact loaded count (`"13 regions"`) once fetched.
  4. *9-Language Localization, Color Centralization & Live Emulator Visual Inspection (`TST-MAP-075.4`, refined in `ATT-9806`, `ATT-9862`, `ATT-10048`)*:
  • Run `TranslationParityTest` across all 9 locales (`values*/strings_offline_maps.xml`, confirming clean removal of unused `offline_maps_settings_*` and manual `.map` / theme import strings across all 9 locales), `:app:detekt` (`0` findings), and live `emulator-5554` verification capturing Light/Dark `de` & `en` screenshots of the decluttered `OfflineMapsScreen` archived in `docs/engineering/test_evidence/tickets/ATT-10048/` (and `ATT-9862/`) and visually inspected via `read_file` (`Rule 8.5`, `CRASH_COUNT=0`).
  5. *HTTP Range (`206`/`200`/`416`) Partial-Download Resume, Transient Retry Preservation & Non-FGS `WorkManager` Progress Notifications (`TST-MAP-075.5`, verified in `ATT-9770`, updated in `ATT-10168`, `OfflineMapPartialDownloadStoreTest.kt`, `OfflineMapRepositoryAndWorkerTest.kt`, `MergedManifestFgsAuditTest.kt`)*:
  • Verify `OfflineMapPartialDownloadStore` `.part.meta` JSON roundtrip, RFC 9110 `Content-Range` & `416` `*/total` parser, weak `W/`/`w/` ETag rejection & `If-Range` validator selection, and `deletePartialArtifacts`.
  • Verify split `isExplicitlyCancelled` vs transient `isStopped` (pre-start & mid-stream) and transient `IOException` preserve `.part` + `.part.meta`, keep the active `OfflineMapDownloadQueue` slot intact, return `Result.Retry`, and resume seamlessly via `Range: bytes=<offset>-` + `If-Range` (`206` append verifying `Content-Range`, matching validator, delta `bytesReadThisAttempt == contentLength` AND cumulative `bytesDownloaded == totalBytes`, delta storage check, binary header validation, atomic `.map` install).
  • Verify `206` `Content-Range`/validator mismatch restarts cleanly once from byte 0, `200 OK` upstream change truncates cleanly from byte 0, `416` activates only matching-size header-valid `.part` vs restarts cleanly once on size mismatch, weak/missing validator & orphaned `.part` restart cleanly, explicit `cancelDownload` (active, `ENQUEUED`, & dynamic `ATT-9771` `NotInQueue`) deletes `.part` + `.part.meta` and promotes next FIFO item, and retry exhaustion (`runAttemptCount >= 5`), terminal HTTP `404`, and `reconcileQueueWithWorkInfos` dead-active healing delete `.part` + `.part.meta`.
  • Verify `OfflineMapDownloadWorker` persists dynamic `ATT-9771` `displayName`, executes without `FOREGROUND_SERVICE_DATA_SYNC` / `setForeground()` / `createForegroundInfo()` (zero `ForegroundServiceStartNotAllowedException` or `SecurityException`), builds and emits progress notifications via `NotificationManagerCompat.notify` (API 33+ `POST_NOTIFICATIONS` + `sdkInt != 0` guards) and unconditionally cancels `NOTIFICATION_ID_OFFLINE_MAP_DOWNLOAD` in `finally`, `AndroidManifest.xml` omits `FOREGROUND_SERVICE_DATA_SYNC` and `SystemForegroundService` `dataSync` merge, and all 9 locales retain notification strings (`TranslationParityTest`).

### TST-MAP-076: **Built-In Sport & Mapsforge Offline Map Style Presets & 2-Tap Base Layer Switcher Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-073` (`REQ-MAP-073.1`..`REQ-MAP-073.6`)
- **Component**: `outdoor_cycling_topo.xml`, `amoled_outdoor_dark.xml`, `outdoor_hiking_trail.xml`, `amoled_hiking_trail_dark.xml`, `minimal_course_light.xml`, `minimal_course_amoled.xml`, `period_muted_light.xml`, `period_muted_dark.xml`, `OfflineMapRenderTheme.kt`, `OfflineMapThemeManager.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineMapStorage.kt`, `OfflineMapPreferences.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineOsmPreviewTileCache.kt`, `PeriodSummaryCard.kt`, `ATrainingTrackerMap.kt`, `MapScreenWithTrack.kt`, `FullScreenWorkoutMapOverlay.kt`, `TrackOnMapScreen.kt`, `RouteOnMapScreen.kt`, `SensorGridScreen.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `ATrainingTrackerApp.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPeriodMutedThemeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapThemeManagerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapLayerSwitcherUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPreferencesAndStorageTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/MapsforgeOfflineTileProviderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapsScreenUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/ATrainingTrackerMapOfflineModeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapScreenWithTrackTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/FullScreenWorkoutMapUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/TrackOnMapLayersUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/theme/ThemeColorCentralizationAuditTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/androidTest/java/com/atrainingtracker/trainingtracker/security/XmlParserLibcoreCompatAndroidTest.kt`
- **Jira**: `ATT-8173`, `ATT-9772`, `ATT-9865`, `ATT-10033`, `ATT-10048`, `ATT-10043`, `ATT-10121`, `ATT-10122`, `ATT-10170`, `ATT-10990` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Real Mapsforge `RenderThemeHandler` Parsing, Subdued Cubic Single-Draw Contours & Dual OSM/Freizeitkarte Non-Bloating Trail Verification Across All 6 Built-In Presets (Light & AMOLED Dark) (`TST-MAP-076.1`, refined in `ATT-10121`, `ATT-10122`, `ATT-10170`, `OfflineMapThemeManagerTest.kt`)*:
  • Load all 6 bundled XML assets (`outdoor_cycling_topo.xml`, `amoled_outdoor_dark.xml`, `outdoor_hiking_trail.xml`, `amoled_hiking_trail_dark.xml`, `minimal_course_light.xml`, `minimal_course_amoled.xml`) plus upstream `MapsforgeThemes.DEFAULT`, `BIKER`, and `MOTORIDER`; parse all 12 `(preset, isDark)` combinations through real Mapsforge 0.25.0 `RenderThemeHandler.getRenderTheme(...)` with zero exceptions, confirm `#121212` AMOLED background alignment for all 6 presets in Dark mode (`REQ-MAP-021`), verify cartographic coverage (`cycleway`/`tracktype`, `sac_scale` `T1`–`T6`/`mtb:scale`/`alpine_hut`, zero building clutter in `minimal_course_*`), verify subdued single-draw cubic contour styling across all contour-bearing themes (translucent `#AARRGGBB` strokes with `scale="none"`, `curve="cubic"`, `stroke-linejoin="round"`, nested `k="contour_ext" v="~"` guard on `contour=elevation`, restrained widths, higher `zoom-min` for minor/medium contours, zoom-rule-gated non-bold dual `ele`/`name` `<pathText>` labels with `repeat-gap >= 240`, `repeat-start >= 55`, and negative `priority`), verify via real Mapsforge `RenderTheme.matchLinearWay(...)` that dual-tagged Freizeitkarte/OAM contour ways (`contour=elevation` + `contour_ext=elevation_major|medium|minor`), OAM `contour_ext`-only ways, and generic OSM `contour=elevation`-only ways each emit strictly 1 `Curve.CUBIC` stroke with zero double-draw or minor/cycling-medium label leakage, verify DOM and real Mapsforge `RenderTheme.matchLinearWay(...)` at `zoom = 16` across all 6 bundled themes for Freizeitkarte (`feldweg1`, `feldweg023`, `feldweg45`, `fussweg`, `reitweg`, `bergweg1..6`, `via_ferrata`, `radweg`, `radfussweg`, `mtbs_0..6`, `routehiking`/`routebicycle`/`routemtb`, `*_bridge`/`*_tunnel`) and OSM untyped/non-standard `tracktype`/`sac_scale`/`bicycle` tags (`v="-|..."` fallbacks) with `scale="none"` bounded core stroke widths (`<= 1.25`, `dash >= 1.5x width`), and assert 12 unique deterministic `themeKey`s across all 6 `OfflineMapRenderTheme.entries`.
  2. *Legacy Preference Migration (`CUSTOM` -> `CYCLING_GRAVEL`) & Cache-Evicting Hot-Swap (`TST-MAP-076.2`, refined in `ATT-10048`, `OfflineMapThemeManagerTest.kt`, `OfflineMapPreferencesAndStorageTest.kt`)*:
  • Verify legacy persisted tokens (`AUTO`, retired `CUSTOM`, `OUTDOOR_CYCLING_TOPO`, `AMOLED_OUTDOOR_DARK`, `CYCLING_TOPO`, `AMOLED_DARK`, unknown) migrate safely to `CYCLING_GRAVEL` both via `safeValueOf` and on cold `OfflineMapPreferences` hydration while all 6 presets persist orthogonally to `WorkoutBaseMapType` and follow tracking-tab `CockpitThemeMode.ALWAYS_DARK` overrides.
  • Verify `OfflineMapTileProviderManager.syncRenderTheme` evicts stale PNG LRU tiles and bumps `revisionFlow` on preset and Light $\leftrightarrow$ Dark hot-swaps while no-oping at 1 Hz when unchanged.
  3. *Streamlined 2-Tap Base-Layer Switcher & M3 Preset Dropdown UI (`TST-MAP-076.3`, refined in `ATT-10048`, `ATT-10043`, `OfflineMapLayerSwitcherUiTest.kt`, `OfflineMapsScreenUiTest.kt`)*:
  • Render `OfflineMapBaseSourceSection`, `CockpitMapLayersButton`, `OfflineMapThemeSettingsSection`, and `OfflineMapsScreenContent` via `createComposeRule()`: verify 2-tap `Google Maps` $\leftrightarrow$ `Offline OSM` preserves `WorkoutBaseMapType.HYBRID` without cluttering in-map menus; verify `OfflineMapsScreen` exposes strictly the 6 built-in presets in `ExposedDropdownMenuBox` (zero `CUSTOM` dropdown item, zero manual import or clear-theme buttons) separated by 5 hairline `HorizontalDivider`s with `selected` semantics on the active preset and honest non-contour-claiming `HIKING_TRAIL` subtitles across `en` and `de`, dispatches preset selection cleanly, and maintains zero mid-word wrapping across `en`/`de`/`pl` at `360.dp @ 1.3x` (`TST-LOC-004.2`).
  4. *9-Language Parity, Color Centralization, Architecture & Live Emulator Visual Inspection (`TST-MAP-076.4`, refined in `ATT-10048`)*:
  • Execute `TranslationParityTest`, `DeadCodeEliminationContractTest`, and all `ui.map.offline.*` suites plus live `emulator-5554` verification capturing `de` and `en` `OfflineMapsScreen` screenshots (closed card + open 6-preset style dropdown, confirming absence of manual import buttons, overflow menu, and `CUSTOM` item, zero mid-word wrapping) archived in `docs/engineering/test_evidence/tickets/ATT-10048/screenshots/` and visually inspected via `read_file` (`Rule 8.5`, `CRASH_COUNT=0`).
  5. *Dedicated Muted Period/Heatmap XML Themes & Dual-Slot Cache Isolation (`TST-MAP-076.5`, `OfflineMapPeriodMutedThemeTest.kt`, `ATT-10033`)*:
  • Validate `period_muted_light.xml` (`#F5F5F5`) and `period_muted_dark.xml` (`#121212`) via `OfflineMapThemeManager.validateThemeXml` and real Mapsforge `RenderThemeHandler.getRenderTheme` (both `AssetsRenderTheme` and `StreamRenderTheme`), verifying zero misplaced `zoom-min`/`zoom-max` on `<caption>`/`<pathText>`, zero waterbody/POI/building/contour clutter, low-saturation muted hex palettes, and disjoint `period_muted:LIGHT|DARK` theme keys leaving regular outdoor presets untouched.
  • Verify `MapsforgeOfflineTileProvider.packTileKey` bit-56 isolation, `computeMutedCacheBytes` `[4 MiB, 8 MiB]` caps, `OfflineMapTileProviderManager` dual-slot isolation (`getOrCreateProvider(useMutedTheme = true/false)`, independent `syncRenderTheme`, coordinated `reload`/`runWithClosedHandles`/`trimMemory`), and `DecodedPreviewTileKey.isMuted` isolation in `OfflineOsmPreviewTileCache`.
  6. *Android `libcore` `setXIncludeAware` `UnsupportedOperationException` Resilience & Real-ART Theme XML Validation (`TST-MAP-076.6`, `ATT-10990`, `OfflineMapThemeManagerTest.kt`, `XmlParserLibcoreCompatAndroidTest.kt`)*:
  • Inject a delegating `DocumentBuilderFactory` whose `setXIncludeAware(false)` throws `UnsupportedOperationException` and verify `OfflineMapThemeManager.validateThemeXml()` returns `true` for valid `<rendertheme>` XML while still applying all 4 XXE `setFeature(...)` flags, rejecting `<!DOCTYPE`/`<!ENTITY` payloads as `false`, and still invoking `setXIncludeAware(false)` when supported; run instrumented `XmlParserLibcoreCompatAndroidTest` on `emulator-5554` verifying all bundled Mapsforge XML assets validate `true` and XXE payloads validate `false` under real Android `libcore`.

### TST-MAP-077: **Pre-Ride Route Offline Map Coverage Evaluator, Greedy Missing-Region Matcher & Non-Blocking Download UI Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-074` (`REQ-MAP-074.1`..`REQ-MAP-074.4`)
- **Component**: `OfflineMapTileIndexReader.kt`, `OfflineMapCatalogPolygons.kt`, `OfflineMapCatalog.kt`, `OfflineMapDownloadWorker.kt`, `OfflineMapsViewModel.kt`, `OfflineRouteCoverageChecker.kt`, `OfflineRouteCoverageBanner.kt`, `OfflineMapTileProviderManager.kt`, `RouteOnMapScreen.kt`, `RouteSelectorSheet.kt`, `RouteList.kt`, `RouteItem.kt`, `TrackingTabsScreen.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapTileIndexReaderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineRouteCoverageCheckerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineRouteCoverageUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapHeaderParserAndCatalogTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapLayerSwitcherUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPreferencesAndStorageTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/routes/RouteSelectorSheetTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/routes/RouteItemClickStandardizationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/theme/ThemeColorCentralizationAuditTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-8172`, `ATT-9863`, `ATT-9864`, `ATT-10040`, `ATT-10120`, `ATT-10169` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Pure-JVM Multi-Map `z16` `wayTileBitmask` Coverage, Bleed-Over Rejection, Interior Clearing Tolerance & Zero Polygon Veto (`TST-MAP-077.1`, `OfflineMapTileIndexReaderTest.kt`, `OfflineRouteCoverageCheckerTest.kt`)*:
  • Verify exact 16-bit Mapsforge v3–v5 `wayTileBitmask` decoding across all 16 `(subX, subY)` `z16` (`baseZoom + 2`) sub-tile cells (`0x8000` top-left `(0,0)` through `0x0001` bottom-right `(3,3)` matching `QueryCalculations`): clipped corner tile `0x8000` covers `(0,0)` and rejects `(3,3)` of the same `z14` block; navigable tags (`highway=*`, `railway=*`, `route=*`, `aerialway=*`, `ferry=*`) populate `navigableMask`; cross-border `landuse=forest` + `power=minor_line` bleed-over tiles (`navigableMask == 0x0000`, even adjacent to populated road blocks) are rejected (`false`), while interior off-road forest clearings (`realFeatureMask != 0` with `navigableMask = 0xffdf` or edge-of-block clearing with `>= 2` navigable `3×3` `z16` neighbors) are accepted (`true`), and POI-only (`pois > 0 && ways == 0`) or dense truncated (`> 65_536` bytes) blocks return `0xFFFF`.
  • Verify `OfflineRouteCoverageChecker.evaluateCoverage()` removes hand-drawn border polygon vetoes so installed `.map` files with full `z16` road masks return `FULLY_COVERED` (`100%`, zero missing regions) for `Erz_48_Bad Elster`, `Erz_22_Zum_Hirtstein`, `Erz_33_Auf_den_Fichtelberg`, `Erz_50_Kapellenberg`, and multi-map unions (BW + Alsace; Bayern + Sachsen; Sachsen + Czechia), while routes crossing into blank `z16` road cells or forest bleed-over (`Erz_44_Aschberg - Kraslice`, `Rheinfelden CH`, Black Forest -> Alsace, Bavaria -> Tyrol, Selb -> Bad Brambach) return `PARTIALLY_COVERED` (`1..99%`) recommending the exact neighbor pack (`eu_czech_republic`, `eu_switzerland`, `eu_france_alsace`, `eu_austria`, `de_sachsen`). Also verify empty/sea-only blocks (`bayern.map` NE corner, `baden-wuerttemberg.map` western corner), debug-flag v3/v5, v4 contour+road blocks, real `monaco.map`, malformed varint/wayDataSize/Long overflow guards, header-only/missing-file bbox fallback, 5,000-point extrema preservation, 3×3 bounds fallback, Null-Island `UNKNOWN`, and `runWithClosedHandles` / route memoization cache invalidation.
  2. *Polygon-Aware Greedy Set-Cover Catalog Matching, Zero-Overlap Border Polygons & Zero-Nagging Gate (`TST-MAP-077.2`, `OfflineRouteCoverageCheckerTest.kt`, `OfflineMapHeaderParserAndCatalogTest.kt`)*:
  • Verify two-pass polygon-first greedy set-cover (using `OfflineMapCatalogPolygons` exclusively for uncovered points) matches `de_sachsen` + `eu_czech_republic` for Vogtland/Erzgebirge (`Erz_50`, never mis-recommending `de_thueringen`), `eu_czech_republic` for `Erz_44_Aschberg - Kraslice` (Bublava, Tři skalky, Kraslice, Hranice, Boží Dar, Šluknov), `eu_france_alsace` for Strasbourg/Colmar, `eu_switzerland` for Basel/Rheinfelden CH (never `eu_france_alsace`), `eu_austria` for Bregenz/Braunau/Schärding (never `eu_switzerland`/`de_bayern`), `eu_monaco`, `de_bayern`, and multi-country Alpine gaps (`eu_switzerland` + `eu_italy_nord_est`) without ever re-recommending already-installed regions, prove exact zero edge crossings, zero collinear partial overlaps, and zero vertex/midpoint/fine-grid interior overlaps across all 8 Central European `coveragePolygon`s (`catalog_borderPolygonsHaveZeroInteriorOverlapAcrossCentralEurope`, `catalog_centralEuropeanBorderTownsClassifyOnCorrectSideOfBorders`), set `hasUnmatchedGap = true` for uncatalogued regions (Antarctica), and verify `shouldEvaluateCoverage` returns `false` strictly when `GOOGLE && isNetworkAvailable` and `true` otherwise.
  3. *Behavioral Compose UI, Live `WorkManager` Progress, Navigation Persistence, 1-Tap Download, Retry & Non-Blocking Contracts (`TST-MAP-077.3`, `OfflineRouteCoverageUiTest.kt`, `RouteSelectorSheetTest.kt`, `RouteItemClickStandardizationTest.kt`)*:
  • Render `OfflineRouteCoverageBanner`, `OfflineRouteCoverageChip`, `RouteCard`, and `ActiveRouteOfflineCoveragePrompt` via `createComposeRule()`: verify 1-tap download passes exact missing `OfflineMapRegion`(s), live `ENQUEUED` $\rightarrow$ `RUNNING (2% -> 45%)` progress bar + localized percentage, full navigation round-trip (disposing & recomposing banner while `WorkManager` remains `RUNNING` at `45%` without reverting to `"Download Sachsen"`), `CANCELLED` CTA reset, `FAILED` error hint (`Download failed` / `Not enough free storage`) + Retry callback, stale `SUCCEEDED` non-blocking behavior, end-to-end `RUNNING` $\rightarrow$ `SUCCEEDED` auto-refresh via `OfflineMapTileProviderManager.reload` hiding the banner and displaying `Offline ready`, Robolectric uninitialized-`WorkManager` safe fallback, `RouteCard` live chip states & non-blocking selection, dismiss button, and zero-nagging online Google / active-tracking gating.
  4. *9-Language Parity, `de`/`pl` `360.dp @ 1.3x` Stress-Locale Overflow, Color Centralization, Architecture & Live Emulator Visual Inspection (`TST-MAP-077.4`)*:
  • Execute `TranslationParityTest` (`12/12`), `ThemeColorCentralizationAuditTest` (`6/6`), `StressLocaleComposeTestHelper` (`de`/`pl` `360.dp @ 1.3x` zero-mid-word-wrap across `RUNNING`/`QUEUED`/`FAILED`), and live `emulator-5554` verification on `RouteOnMapScreen` (`Erz_50_Zum_Kapellenberg` in `de-DE`, `OFFLINE_OSM` mode): tapping `Sachsen laden` $\rightarrow$ live `Sachsen wird geladen (2 %)…` $\rightarrow$ `Verwalten` $\rightarrow$ Back showing `Sachsen wird geladen (13 %)…` $\rightarrow$ Dark Mode `Sachsen wird geladen (20 %)…` $\rightarrow$ `Abbrechen` cleanly restoring `Sachsen laden`, capturing 3 Light/Dark `de` screenshots inspected via `read_file` (`Rule 8.5`, `CRASH_COUNT=0`).

### TST-MAP-078: **Zero-OpenGL Offline OSM Tile-Stitched Preview Engine, Bounded Bitmap LRU & `PathPreviewMap` / `PeriodSummaryCard` / `KnownLocationsScreen` Verification Suite** [Verified]
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-078` (`REQ-MAP-078.1`..`REQ-MAP-078.7`)
- **Component**: `OfflineOsmPreviewProjection.kt`, `OfflineOsmPreviewTileCache.kt`, `OfflineOsmPreviewCanvas.kt`, `OfflineOsmAttributionBadge.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `PathPreviewMap.kt`, `PeriodSummaryCard.kt`, `KnownLocationsScreen.kt`, `MapUtils.kt`, `MapMemoryTrimHelper.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPeriodMutedThemeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineOsmPreviewProjectionAndCacheTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineOsmPreviewCanvasComposeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/PeriodAndKnownLocationOfflineOsmPreviewTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/PathPreviewMapOfflineInvariantTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapMemoryTrimHelperTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/MapsforgeOfflineTileProviderTest.kt`
- **Jira**: `ATT-9851`, `ATT-9852`, `ATT-10033` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Pure-JVM Web Mercator Projection, Bounds Fit, Tile Grid Cap & `ATT-9852` Radius Helper (`TST-MAP-078.1`, `OfflineOsmPreviewProjectionAndCacheTest.kt`)*:
  • Verify `latLngToWorldPixel` and `computeViewportForBounds` accurately frame regional tracks with padding inside `(widthPx, heightPx)`, clamp latitudes beyond `±85.05112878°` with zero `NaN`/`Infinity`, resolve single-point/zero-span bounds to `zoom = 15f`, wrap antimeridian bounds (`swLng > neLng`) cleanly, return `null` on zero/negative canvas dimensions, snap adjacent tile rects seamlessly without 1px gaps, cap tile count `<= 16` via zoom step-down, and verify `computeViewportForCenterZoom` + `metersToCanvasRadiusPx(latDeg, radiusMeters)` at equator vs mid/high latitudes for `ATT-9852`.
  2. *`MapsforgeOfflineTileProvider.supportsTile` & Generation-Fenced Bounded `RGB_565` Bitmap LRU (`TST-MAP-078.2`, `OfflineOsmPreviewProjectionAndCacheTest.kt`, `MapsforgeOfflineTileProviderTest.kt`, `MapMemoryTrimHelperTest.kt`)*:
  • Verify `MapsforgeOfflineTileProvider.supportsTile(x, y, zoom)` returns `true`/`false` under `stateLock.read` without invoking `renderTilePng`, rejects out-of-bounds/closed/empty engines, and stays thread-safe under concurrent `reload()`.
  • Verify `OfflineOsmPreviewTileCache` enforces byte budgets (`4 MiB` low-RAM / `8 MiB` standard-HiDPI), evicts LRU entries cleanly without calling `bitmap.recycle()`, isolates/invalidates stale revisions on `OfflineMapTileProviderManager.reload()`, and evicts to `0` bytes on `MapMemoryTrimHelper.trimMemory(TRIM_MEMORY_RUNNING_LOW)` and `onLowMemory()` while ignoring `TRIM_MEMORY_RUNNING_MODERATE`.
  3. *Behavioral Compose UI: Tile Stitching, Coverage Fallback, Border-Miss Guard, Light/Dark Hot-Swap & Click/Long-Click (`TST-MAP-078.3`, `OfflineOsmPreviewCanvasComposeTest.kt`, `PathPreviewMapOfflineInvariantTest.kt`)*:
  • Render `PathPreviewMap` via Robolectric `createComposeRule()` asserting: `OFFLINE_OSM` + covered `monaco.map` renders `OfflineOsmPreviewCanvas` (`offline_osm_preview_canvas` tag) + `OfflineOsmAttributionBadge` (`© OpenStreetMap contributors`) even when Play Services is `UNAVAILABLE`, draws stitched PNG tiles + polylines + start/end/apex markers + `overlayContent` slot, and dispatches `onMapClick` and `onMapLongClick`.
  • Verify uncovered track (Munich with only `monaco.map`), rectangular header overhang where all viewport tiles return `supportsTile == false`, `MapBaseSource.GOOGLE`, `0` installed maps, and `LocalInspectionMode` fall back cleanly to Google Maps Lite Mode (`createLiteModeMapOptions().liteMode == true`) / `PathPreviewInspectionCanvas` with zero OSM attribution badge and zero blank/gray cards.
  • Verify toggling Light <-> Dark updates background (`TTColor.DarkMapCanvas`), evicts prior-revision decoded bitmaps, and triggers re-fetch on `providerRevision` increment.
  4. *Scroll Cancellation & Zero-Leak Stress (`TST-MAP-078.4`, `OfflineOsmPreviewCanvasComposeTest.kt`)*:
  • Mount `OfflineOsmPreviewCanvas` backed by a slow fake tile provider (`CountDownLatch`/delay), unmount mid-fetch simulating fast `LazyColumn` fling, and assert the in-flight tile coroutine cancels cleanly with zero leaked jobs and zero post-disposal crashes.
  5. *Regression, Contract Guards & Live Emulator Visual Inspection (`TST-MAP-078.5`)*:
  • Verify existing `PathPreviewMapBoundsTest`, `GoogleMapsAvailabilityGuardComposeTest`, `WorkoutLapsIconContractTest`, `MapPreviewLiteModeTest`, `DarkMapAntiFlashOverlayTest`, `DarkMapStyleResolutionTest`, `SecondaryInteractiveMapsOfflineOsmTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `:app:detekt`, and live `emulator-5554` Light & Dark screenshots of Workout List / Routes with `monaco.map` installed vs uncovered fallback inspected via `read_file` (`Rule 8.5`).
  6. *`PeriodSummaryCard` Offline OSM Multi-Polyline, Heatmap & Muted Theme Preview Verification (`TST-MAP-078.6`, `OfflineMapPeriodMutedThemeTest.kt`, `PeriodAndKnownLocationOfflineOsmPreviewTest.kt`, `PeriodSummaryCardUiTest.kt`, `PeriodsRepositoryMemoryTest.kt`, refined in `ATT-10033`)*:
  • Render `PeriodSummaryCard` in both `PeriodType.DAY` (vector polylines) and `PeriodType.WEEK` (thermal `PolylineHeatmapTileProvider` overlay) under `MapBaseSource.OFFLINE_OSM` + covered `monaco.map`, asserting `OfflineOsmPreviewCanvas` (`offline_osm_preview_canvas`) + `OfflineOsmAttributionBadge` route strictly to the isolated muted Period provider (`useMutedStyle = true`, `period_muted_light.xml` / `period_muted_dark.xml`, `DecodedPreviewTileKey.isMuted = true`), render stitched muted base tiles underneath polylines/heatmap tiles without bleeding standard outdoor tiles even when mounted concurrently with `KnownLocationsListContent`, dispatch `onMapClick`, and sync Light/Dark themes (`period_muted:LIGHT` $\leftrightarrow$ `period_muted:DARK`).
  • Verify uncovered periods (Munich with only `monaco.map`), border-miss (`supportsTile == false`), `MapBaseSource.GOOGLE`, and `0` installed maps fall back seamlessly to Google Maps without OSM attribution or crashes while preserving `createPeriodMapOptions` (`liteMode(true)` for vector polylines).
  7. *`KnownLocationsScreen` Offline OSM Geofence Circle & Heart Marker Preview Verification (`TST-MAP-078.7`, `PeriodAndKnownLocationOfflineOsmPreviewTest.kt`, `KnownLocationCardComposeUiTest.kt`, `KnownLocationCardLayoutTest.kt`, `KnownLocationsScreenTest.kt`, `KnownLocationZoomMathTest.kt`)*:
  • Verify latitude- and zoom-dependent geofence radius pixel projection (`metersToCanvasRadiusPx` across equator, mid-latitude, and high-latitude with `KnownLocationZoomMath.calculateThumbnailZoom`), and render `KnownLocationsListContent` via Robolectric `createComposeRule()` under `MapBaseSource.OFFLINE_OSM` + covered `monaco.map` asserting `175.dp × 120.dp` `OfflineOsmPreviewCanvas` renders stitched tiles, geofence circle pixels underneath concentric `CenteredHeart` marker pixels, compact `OfflineOsmAttributionBadge`, Light/Dark theme sync, `onShowOnMap` click dispatch, and seamless Google Maps Lite Mode fallback for uncovered/Google/border-miss cards + live `emulator-5554` Light & Dark screenshots inspected via `read_file` (`Rule 8.5`).

### TST-MAP-079: **Full-Screen Workout Map Photo Thumbnail Markers, Timestamp Interpolation, Grouping, Bounded LRU Cache & Preview Stepping Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-079` (`REQ-MAP-079.1`..`REQ-MAP-079.5`)
- **Component**: `WorkoutMapLayerModels.kt`, `WorkoutPhotoMapLayer.kt`, `MapContentScope.kt`, `MapMemoryTrimHelper.kt`, `FullScreenWorkoutMapOverlay.kt`, `TrackOnMapScreen.kt`, `WorkoutPhotoPreviewBottomSheet.kt`, `Color.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/WorkoutPhotoMapLayerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutPhotoMapUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/WorkoutMapLayerPreferencesTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/FullScreenWorkoutMapUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapMemoryTrimHelperTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`
- **Jira**: `ATT-9905` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Photo Coordinate Resolution & Timestamp Interpolation (`TST-MAP-079.1`, `WorkoutPhotoMapLayerTest.kt`)*: Verify explicit valid EXIF coordinates take precedence, Null-Island `(0.0, 0.0)` / missing coordinates fall back to linear interpolation along timestamped `PathPoint`s and polyline-only tracks within `[workoutStartMs, workoutEndMs]`, and photos outside the workout window, lacking timestamps, or on trackless workouts are skipped gracefully.
  2. *Co-Located Photo Grouping & Count Badge (`TST-MAP-079.2`, `WorkoutPhotoMapLayerTest.kt`)*: Verify shots within `35 m` cluster chronologically into one `WorkoutPhotoMarkerGroup` with centroid position and compact badge text (`"2"`, `"3"`, `"99+"`), while distant shots (`> 35 m`) remain separate single-photo markers (`badgeText == null`).
  3. *Framed Thumbnail Bitmap Rendering, Bounded LRU Eviction & Missing-File Fallback (`TST-MAP-079.3`, `WorkoutPhotoMapLayerTest.kt`, `MapMemoryTrimHelperTest.kt`)*: Verify framed rounded thumbnail bitmap rendering with real JPEG & count badge, graceful placeholder rendering for deleted/missing files, bounded LRU eviction respecting both `MAX_ENTRIES` (`64`) and `MAX_CACHE_BYTES` (`4 MiB`), and `MapMemoryTrimHelper.trimMemory(TRIM_MEMORY_RUNNING_LOW)` / `onLowMemory()` eviction.
  4. *Full-Screen `PHOTOS` Layer Toggle, Inline Exclusion & `WorkoutPhotoPreviewBottomSheet` Stepping (`TST-MAP-079.4`, `WorkoutPhotoMapUiTest.kt`, `WorkoutMapLayerPreferencesTest.kt`, `FullScreenWorkoutMapUiTest.kt`)*: Verify `WorkoutMapSpatialLayer.PHOTOS` is in `DEFAULT_ENABLED` and persists cleanly; verify `FullScreenWorkoutMapContent` displays photo markers when enabled, hides them immediately when toggled off in `WorkoutMapLayersSheet`, filters legacy `isPhotoPin` markers, opens `WorkoutPhotoPreviewBottomSheet` on marker tap with Prev/Next stepping & `1 / N` counter for grouped photos, and leaves the inline Workout Detail map free of photo markers.
  5. *Localization Parity, Theme Audit & Live Emulator Verification (`TST-MAP-079.5`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`)*: Verify 9/9 localization parity across `values*/strings_workout_details.xml`, zero inline hex colors, `:app:detekt` clean, and live `emulator-5554` verification in `en` and stress locale `de` (inline map clean, fullscreen photo thumbnail + grouped badge markers, Layers sheet `PHOTOS` toggle off/on, and `WorkoutPhotoPreviewBottomSheet` stepping) with all screenshots inspected via `read_file` (`Rule 8.5`).

### TST-MAP-080: **Offline `.hgt` DEM Reader, Scoped Storage & GC, `ATT Fused` & GPX/TCX Enrichment and Streamlined Offline Maps Storage/Attribution UI Verification Suite** [Verified]
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-080` (`REQ-MAP-080.1`..`REQ-MAP-080.5`)
- **Component**: `HgtDemReader.kt`, `OfflineDemStorage.kt`, `OfflineDemImporter.kt`, `OfflineDemTilePlanner.kt`, `OfflineMapRepository.kt`, `AttFusedDemResolver.kt`, `GpxRouteImporter.kt`, `OfflineDemSection.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `strings_offline_maps.xml`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/elevation/HgtDemReaderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/elevation/OfflineDemStorageTest.kt`, `app/src/test/java/com/atrainingtracker/banalservice/devices/AttFusedDemResolverTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/GpxRouteImporterElevationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapsScreenUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapRepositoryAndWorkerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`
- **Jira**: `ATT-10046`, `ATT-10166` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *SRTM3 / SRTM1 Binary Format, Floor Semantics, Void Handling & Batch Lookup (`TST-MAP-080.1`, `HgtDemReaderTest.kt`)*: Verify `tileNameFor(lat, lon)` across all 4 quadrants (including `-0.5° -> S01/W001`, `0.0° -> N00/E000`, `±90°/±180°` boundary clamps), exact analytical bilinear interpolation on synthetic SRTM3 (`2,884,802` B) and SRTM1 (`25,934,402` B) big-endian signed `Int16` files, negative sea-level elevations (`-430 m`, `-1 m`), 1–3 corner `-32768` void weight renormalization, all-void/corrupt-size/non-finite/out-of-range `null` returns, and single-open tile-grouped `readElevationsBatch`.
  2. *Scoped `dem/` Storage, `@Volatile` Index Cache, Hardened Streaming Importer & Shared-Border-Safe GC (`TST-MAP-080.2`, refined in `ATT-10166`, `OfflineDemStorageTest.kt`, `OfflineMapRepositoryAndWorkerTest.kt`)*: Verify canonical filename regex & range validation (`S00`/`N90`/`W000`/`E180` rejected), flat `dem/` directory layout (`DemFolderFS`-ready), atomic `.hgt` and multi-tile `.zip` streaming validation ignoring metadata entries, Zip-Slip path traversal rejection, zip-bomb streaming abort (`> 25,934,402` B/entry and `> 256` entries), free-space guard, zero `.tmp` leftovers, `@Volatile` directory index miss avoidance & `revisionFlow` bump, containment-checked deletion, and `OfflineDemStorage.pruneUnneededTilesFromDirectory` / `OfflineMapRepository.deleteInstalledMap` shared-border-safe `.hgt` garbage collection.
  3. *`AttFusedDemResolver` First-Priority Offline `.hgt` Integration (`TST-MAP-080.3`, `AttFusedDemResolverTest.kt`)*: Verify local `.hgt` hit emits immediately via `emitIfActive()` with `0` `ElevationCache.db` or `ElevationService` calls, while miss/void/exception falls back cleanly to `ElevationCache.db` -> Open-Meteo, preserving `@Volatile isShutDown`, Null-Island/corrupt-zero guards, E5 dedup, and `SDK_INT == 0` plain-JVM isolation.
  4. *2D GPX & TCX Route Offline `.hgt` Batch Enrichment (`TST-MAP-080.4`, `GpxRouteImporterElevationTest.kt`)*: Verify 100% `.hgt`-covered 2D GPX and 2D TCX routes compute accurate `elevationGain` with `0` HTTP calls, partially covered routes query Open-Meteo strictly for missing point indices, embedded altitudes remain untouched (`REQ-MAP-025`), and uncovered offline fallback stays resilient.
  5. *Streamlined `OfflineMapsScreen` Storage Accounting, Absent Manual DEM Plumbing, Attribution & 9-Locale Parity (`TST-MAP-080.5`, refined in `ATT-10166`, `OfflineMapsScreenUiTest.kt`, `TranslationParityTest.kt`, Governance Contracts)*: Render `OfflineMapsScreenContent` with 0, 1, and multiple installed maps/DEM tiles via `createComposeRule()`, asserting standalone DEM card, `.hgt/.zip` import CTA, tile list, and `Delete all` DEM controls do NOT exist alongside `ATT-10048` absent `.map`/theme import buttons, combined storage summary + `Maps · Elevation` breakdown accounts for `totalDemBytes`, 1-line SRTM1 attribution appears alongside catalog attribution, `en`/`de`/`pl` `360.dp @ 1.3x` renders with zero mid-word overflow, 9/9 `TranslationParityTest` passes, `:app:detekt` reports `0` findings, and live `emulator-5554` `en` + `de` scrolled screenshots pass `read_file` inspection (`Rule 8.5`).

### TST-MAP-081: **Offline OSM 3D Hillshading (`HillsRenderConfig`, `.map`-Coupled Skadi SRTM1 Auto-Download & GC, Cache Invalidation, XML Calibration & Relocated Controls) Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-081` (`REQ-MAP-081.1`..`REQ-MAP-081.6`)
- **Component**: `OfflineHillshadingConfigFactory.kt`, `OfflineDemTilePlanner.kt`, `OfflineDemDownloadWorker.kt`, `OfflineDemImporter.kt`, `OfflineDemStorage.kt`, `OfflineMapRepository.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineMapPreferences.kt`, `OfflineMapDownloadWorker.kt`, `OfflineBaseMapHelper.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineDemSection.kt`, `OfflineMapsScreen.kt`, `OfflineMapsViewModel.kt`, `assets/mapsforge_themes/*.xml`, `strings_offline_maps.xml`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineDemDownloaderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineHillshadingTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapThemeManagerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapsScreenUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapLayerSwitcherUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPreferencesAndStorageTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapRepositoryAndWorkerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`
- **Jira**: `ATT-10047`, `ATT-10166` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Persisted Orthogonal Hillshading Preference (`TST-MAP-081.1`, `OfflineHillshadingTest.kt`, `OfflineMapPreferencesAndStorageTest.kt`)*: Verify `OfflineMapPreferences.KEY_HILLSHADING_ENABLED` defaults to `true`, persists across simulated cold restart, emits via `observeHillshadingEnabled`, and never mutates `WorkoutBaseMapType`.
  2. *`OfflineHillshadingConfigFactory` RAM Gating & `HillsRenderConfig` Lifecycle (`TST-MAP-081.2`, `OfflineHillshadingTest.kt`)*: Verify `resolveConfig()` gates `isHighQuality` & `qualityScale` by low-RAM / `memoryClass`, returns `null` when disabled, missing directory, or zero `.hgt` tiles, and constructs + cleanly destroys real Mapsforge `HillsRenderConfig` (`DemFolderFS` + `AdaptiveClasyHillShading` + `MemoryCachingHgtReaderTileSource`) when valid `.hgt` tiles exist.
  3. *Multi-Layer Cache Invalidation & 1-Hz No-Op Stability (`TST-MAP-081.3`, `OfflineHillshadingTest.kt`, `OfflineDemDownloaderTest.kt`)*: Verify `OfflineMapTileProviderManager.syncRenderTheme` evicts `MapsforgeOfflineTileProvider` LRU, fences `OfflineOsmPreviewTileCache`, and bumps `provider.revisionFlow` when hillshading is toggled with `.hgt` tiles present OR when `.hgt` tiles are added/removed/downloaded/GC'd (`OfflineDemStorage.revisionFlow` / `OfflineDemDownloadWorker.doWork`), stays `O(1)` no-op when unchanged or when toggling with zero `.hgt` tiles, preserves `getActiveThemeKey()` format, and keeps Period muted slot hillshading-free.
  4. *Bundled Light/AMOLED Dark `<hillshading>` XML Calibration, Relocated `StorageAndControlsCard` Toggle & Compact Inline Active/Retry UI (`TST-MAP-081.4`, refined in `ATT-10166`, `OfflineMapThemeManagerTest.kt`, `OfflineMapsScreenUiTest.kt`, `OfflineMapLayerSwitcherUiTest.kt`)*: Verify all 6 bundled Light/AMOLED Dark XML themes parse cleanly via Mapsforge `0.25.0` `RenderThemeHandler` with calibrated `<hillshading>` tags positioned before contours/roads (and Period muted themes omit `<hillshading>`), and render + exercise `offline_dem_hillshading_switch` inside `offline_maps_storage_card` beneath Render Theme, compact inline active progress/cancel and failed retry rows (hidden when idle/complete), absence of standalone DEM card/import/tile-list/Delete All, and `offline_switcher_hillshading_switch` via `createComposeRule()`.
  5. *9-Locale Parity, Stress-Locale Layout, Detekt & Live Emulator Verification (`TST-MAP-081.5`, refined in `ATT-10166`, `TranslationParityTest.kt`, `OfflineMapLayerSwitcherUiTest.kt`, `OfflineMapsScreenUiTest.kt`)*: Verify 9/9 `TranslationParityTest`, `en`/`de`/`pl` `360.dp @ 1.3x` zero-overflow layout across `StorageAndControlsCard` (storage breakdown, hillshading toggle, inline progress/retry), `:app:detekt` `0` findings, and live `emulator-5554` verification in `en` and `de` (including scrolled views) with all screenshots inspected via `read_file` (`Rule 8.5`).
  6. *Automatic `.map`-Coupled Skadi SRTM1 Download, Shared-Border-Safe `.hgt` GC & Non-FGS Progress Notification (`TST-MAP-081.6`, updated in `ATT-10168`, refined in `ATT-10166`, `OfflineDemDownloaderTest.kt`, `OfflineMapRepositoryAndWorkerTest.kt`, `OfflineMapsScreenUiTest.kt`)*: Verify `OfflineDemTilePlanner` 1°×1° bounding-box derivation across hemispheres & exact integer boundaries, unbounded `isTileCoveredByAnyBounds` coverage check (not truncated by `MAX_TILES_PER_BATCH`), `64`-tile download batch cap, strict HTTPS Skadi URL validation, already-installed skip, graceful HTTP `404` ocean-tile tolerance & persistence, GZIP decompression & corrupt/oversized/low-space rejection, mid-batch cancellation preserving already-downloaded tiles with zero `.tmp` residue, `WorkInfo` progress mapping, unconditional DEM enqueue on `OfflineMapDownloadWorker` completion & `OfflineMapsViewModel.refresh()` even when `hillshadingEnabled == false` (without re-enqueue loops after failure/cancel), shared-border-safe `.hgt` GC on `OfflineMapRepository.deleteInstalledMap` (retaining `T_shared` + `T_B` when deleting `A`, deleting all `.hgt` files + clearing unavailable tiles when deleting last map `B`), and non-FGS `OfflineDemDownloadWorker.doWork()` cancelling `NOTIFICATION_ID_OFFLINE_DEM_DOWNLOAD` in `finally`.

### TST-MAP-082: **Sport-Specific Offline OSM Render Theme Hierarchy, `SportType.db` v5 Migration, Live Auto-Detection, Cache Isolation & Session Switcher Verification Suite** [Verified]
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-082` (`REQ-MAP-082.1`..`REQ-MAP-082.6`)
- **Component**: `SportTypeDatabaseManager.java`, `EquipmentAndSportTypeDiscoveryManager.kt`, `SportTypesRepository.kt`, `LiveSportTypeDetector.kt`, `BANALServiceRepository.kt`, `OfflineMapRenderTheme.kt`, `OfflineMapPreferences.kt`, `OfflineMapThemeResolver.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineMapLayerSwitcher.kt`, `ATrainingTrackerMap.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `FullScreenWorkoutMapOverlay.kt`, `RouteOnMapScreen.kt`, `SegmentOnMapScreen.kt`, `ClimbOnMapScreen.kt`, `MapScreenWithTrack.kt`, `MapFragmentWithTrackViewModel.kt`, `TrackingMapState.kt`, `TrackingMapStateFlowBuilder.kt`, `SensorGridScreen.kt`, `strings_offline_maps.xml`
- **Code**: `app/src/test/java/com/atrainingtracker/banalservice/database/SportTypeRealSqliteMigrationTest.kt`, `app/src/test/java/com/atrainingtracker/banalservice/database/SportTypeDatabaseUpgradeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapSportThemeResolutionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/repositories/LiveSportTypeDetectorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/MapsforgeOfflineTileProviderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPeriodMutedThemeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapSessionStyleSwitcherUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapLayerSwitcherUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`
- **Jira**: `ATT-10053` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *`SportType.db` v5 Migration, Smart Defaults & Backup Parity (`TST-MAP-082.1`, `SportTypeRealSqliteMigrationTest.kt`, `SportTypeDatabaseUpgradeTest.kt`, `SqliteSchemaParityContractTest.kt`, `DatabaseSchemaRegistryParityContractTest.kt`, `BackupMigrationCycleTest.kt`)*: Verify `DB_VERSION == 5`, fresh v5 seeding (`Bike=MAPSFORGE_BIKER`, `MTB=HIKING_TRAIL`, `Gravel=CYCLING_GRAVEL`, `Run/Walk/Hike/Other=NULL`), non-destructive v1/v3/v4 -> v5 upgrade preserving custom sports & existing overrides (incl. minimal v1 fixtures lacking `stravaName`/`gcName` and localized non-English `de`/`ja` v4 -> v5 contexts), `onUpgrade(1, 4)`/`(1, 5)` schema-ordering safety, idempotency, `onDowngrade` `SQLiteException`, 12-column `onCreate`/`onUpgrade` `PRAGMA table_info` parity (`Rule 64`), `getOsmRenderTheme(missingId) == null`, legacy 8-arg `updateSportType` preservation, `DatabaseSchemaRegistry` max version `5`, and `.attbackup` round-trip.
  2. *Tier 2 `BSportType` Persistence & 3-Tier `OfflineMapThemeResolver` (`TST-MAP-082.2`, `OfflineMapSportThemeResolutionTest.kt`, `OfflineMapPreferencesAndStorageTest.kt`)*: Verify `safeValueOfOrNull`, Tier 2 `BSportType` smart defaults (`BIKE=CYCLING_GRAVEL`, `RUN=HIKING_TRAIL`, `UNKNOWN=null`), `"INHERIT"` sentinel cold-restart persistence, `CONFLICT` -> Global fallback, all 7 default sports resolution (`AC 1`), Tier 1 -> Tier 2 -> Tier 3 overrides, and DB `BSportType` lookup when `bSportType` is omitted.
  3. *Live Tracking Sensor/Equipment & Movement-Pattern Auto-Detection (`TST-MAP-082.3`, `LiveSportTypeDetectorTest.kt`, `TrackingMapStateFlowBuilderTest.kt`)*: Verify user lock -> exact `sportTypeId`, unique equipment-linked sensor -> `MTB` (`5L`) -> `HIKING_TRAIL`, ambiguous sensors & pure kinematic `BSportType.RUN`/`BIKE` inference -> `sportTypeId = null` (Tier 2 fallback without false `Bike` override), and reactive `TrackingMapStateFlowBuilder` `(sportTypeId, bSportType)` emission.
  4. *Tile Provider Cache Key Isolation & Map Surface Resolution (`TST-MAP-082.4`, `MapsforgeOfflineTileProviderTest.kt`, `OfflineMapSportThemeResolutionTest.kt`, `OfflineMapPeriodMutedThemeTest.kt`)*: Verify `packTileKey` bit shifts (`56`, `57..60`, `61`, `62`) collision freedom across `(theme, isDark, hillshading, isMuted)` & atomic `stateLock.read` key resolution, `OfflineMapTileProviderManager.syncRenderTheme(..., renderTheme)` eviction + `revisionFlow` bump + `O(1)` 1-Hz no-op, `Rule 82` cold-IO unresolved `isThemePending` Frame-0 gate, Aftermath (inline + `FullScreenWorkoutMapDialog`)/Route/Segment/Climb/General surface resolution, and Period muted slot isolation.
  5. *Session-Only `OfflineMapLayerSwitcher` Override UI (`TST-MAP-082.5`, `OfflineMapSessionStyleSwitcherUiTest.kt`, `OfflineMapLayerSwitcherUiTest.kt`)*: Render `OfflineMapBaseSourceSection` / `OfflineMapDropdownSourceBlock` / `CockpitMapLayersButton` via `createComposeRule()`, verify collapsible 6-preset list + *"This session only"* hint, switching to `MINIMAL_COURSE` dispatches session callback with zero mutations to `SportType.db`, Tier 2 `BSportType`, or Tier 3 Global prefs, and `onSelectRenderTheme == null` keeps existing contract.
  6. *9-Locale Parity, Architecture Contracts, Detekt & Live Emulator Verification (`TST-MAP-082.6`, `TranslationParityTest.kt`, `ThemeColorCentralizationAuditTest.kt`, `ArchitectureConformanceContractTest.kt`, `TryWithResourcesCursorAuditTest.kt`)*: Verify 9/9 `TranslationParityTest`, `de`/`pl` `360.dp @ 1.3x` zero-overflow layout, `0` database `.ui.*` imports, `0` unallowlisted UI DB callers, LoC ceilings, `:app:detekt` `0` findings, and live `emulator-5554` verification (`en`/`de`, Light/Dark) with `read_file` screenshot critique.

### TST-MAP-083: **High-Contrast `PathPreviewMap` & `KnownLocationsScreen` Muted OSM Tiles, Cased Polylines, Compact Start/End Dots & Compact Attribution Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-083` (`REQ-MAP-083.1`..`REQ-MAP-083.5`)
- **Component**: `OfflineOsmPreviewCanvas.kt`, `OfflineOsmAttributionBadge.kt`, `PathPreviewMap.kt`, `KnownLocationsScreen.kt`, `WorkoutClusterComponents.kt`, `MapUtils.kt`, `Color.kt`, `ImportBackupTabsScreen.kt`, `values/strings_offline_maps.xml`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/PathPreviewRouteVisibilityTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineOsmPreviewCanvasComposeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/PeriodAndKnownLocationOfflineOsmPreviewTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPeriodMutedThemeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/clusters/ClusterThumbnailPathPreviewDelegationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/components/workoutlaps/WorkoutLapsIconContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/theme/ThemeColorCentralizationAuditTest.kt`
- **Jira**: `ATT-10429`, `ATT-10457` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Theme-Aware Offline OSM Tile Muting & Default Preservation (`TST-MAP-083.1`, `PathPreviewRouteVisibilityTest.kt`, `PeriodAndKnownLocationOfflineOsmPreviewTest.kt`, `OfflineOsmPreviewCanvasComposeTest.kt`, `OfflineMapPeriodMutedThemeTest.kt`)*: Verify Light mode (`saturation = 0.30f`, light scrim `0.28f`) vs. Dark/AMOLED mode (`saturation = 0.45f`, dark dim `0.18f`) tile-muting parameters and rendered pixel muting (desaturated vivid orange tile lines muted in Light vs. crisp dark dim in Dark/AMOLED without gray washout) across both `PathPreviewMap` and `KnownLocationsScreen` (`Lieblingsorte`, keeping crisp geofence circle, centered heart pin, and standard-vs-muted provider isolation), and verify `OfflineOsmPreviewCanvas` defaults to `muteBaseTiles = false` so `PeriodSummaryCard` remains unaffected.
  2. *DP-Scaled Cased Polylines & Cluster Heatmap Legibility (`TST-MAP-083.2`, `PathPreviewRouteVisibilityTest.kt`, `ClusterThumbnailPathPreviewDelegationTest.kt`)*: Verify density-scaled core (`3.75 dp`) and contrasting casing (`+2.75 dp`, white in Light, deep dark in Dark/AMOLED) width and color resolution across `OfflineOsmPreviewCanvas`, `PathPreviewLiveMap`, `PathPreviewInspectionCanvas`, and `buildClusterThumbnailPolylines` (`0.38f` heatmap alpha at `2.5 dp` beneath cased `3.75 dp` authoritative route at `zIndex = 10f`).
  3. *Compact Start/End Dots, Default Apex Pin Omission & Interactive Lap Handle Retention (`TST-MAP-083.3`, `PathPreviewRouteVisibilityTest.kt`, `WorkoutLapsIconContractTest.kt`)*: Verify `CompactDot` (`7.5 dp` fill + `1.75 dp` contrasting ring) rendering on `OfflineOsmPreviewCanvas` and `createCompactDotMarkerBitmap` on `PathPreviewLiveMap`, verify default `apexIconRes == R.drawable.ic_distance` suppresses mid-route apex pin rendering while keeping bounds framing intact, and verify custom `ic_lap_split_scissors`/`ic_lap_move_boundary` handles remain rendered.
  4. *Compact vs. Full ODbL Attribution & Localization Parity (`TST-MAP-083.4`, `PathPreviewRouteVisibilityTest.kt`, `OfflineOsmPreviewCanvasComposeTest.kt`, `PeriodAndKnownLocationOfflineOsmPreviewTest.kt`, `TranslationParityTest.kt`)*: Verify `OfflineOsmAttributionBadge(compact = true)` renders untruncated `© OpenStreetMap` at `8.5 sp` in `PathPreviewMap` and `KnownLocationsScreen`, `OfflineOsmAttributionBadge(compact = false)` renders full localized `offline_map_osm_attribution` on full-screen `ATrainingTrackerMap` and `PeriodSummaryCard`, and `TranslationParityTest` passes 100% with `translatable="false"`.
  5. *`Rule 8.5` Light / Dark / AMOLED Visual Gallery & Live `emulator-5554` Verification (`TST-MAP-083.5`, `PathPreviewRouteVisibilityTest.kt`, `PeriodAndKnownLocationOfflineOsmPreviewTest.kt`)*: Capture Light, Dark, and AMOLED Robolectric screenshots of `Lieblingsstrecken` + `PathPreviewMap` and `Lieblingsorte` (`KnownLocationsScreen` in stress locale `de`, BEFORE vs AFTER) over vivid synthetic OSM tiles AND live `emulator-5554` screenshots, inspecting every PNG via `read_file` against the 4-point Visual Self-Inspection Checklist (`0` Detekt violations, `0` compiler warnings, `0` crashes).

### TST-MAP-084: **Sport-Specific Offline OSM Map Style Configuration UI (`EditSportTypeDialog` & `OfflineMapsScreen`) Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-084` (`REQ-MAP-084.1`..`REQ-MAP-084.5`)
- **Component**: `SportTypeRow.kt`, `SportTypeDatabaseManager.java`, `SportTypesRepository.kt`, `SportTypeViewModel.kt`, `EditSportTypeDialog.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineMapSportStylesSection.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `values*/strings_offline_maps.xml`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapSportStylesConfigUiTest.kt`, `app/src/test/java/com/atrainingtracker/banalservice/ui/sporttype/EditSportTypeDialogComposeTest.kt`, `app/src/test/java/com/atrainingtracker/banalservice/ui/sporttype/EditSportTypeDialogContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapsScreenUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapLayerSwitcherUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/theme/ThemeColorCentralizationAuditTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-10054` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *`EditSportTypeDialog` OSM Map Style Selector & Persistence (`TST-MAP-084.1`, `OfflineMapSportStylesConfigUiTest.kt`, `EditSportTypeDialogComposeTest.kt`)*: Verify `EditSportTypeDialog` renders the **Offline Map Style** `ExposedDropdownMenuBox` for both editable (`MTB`) and locked (`Bike`) sports with *"Inherit from `<BSportType>` (`<Effective Theme>`)"* + all 6 `BUILT_IN_PRESETS`, dynamically updates the inherited preview label when switching `BSportType` (`Bike -> Run -> Other`), and persists both explicit preset selection and clear-to-`NULL` inheritance into `SportType.db` while preserving `gcSubSport`.
  2. *`OfflineMapsScreen` Sport Map Styles Hierarchical Table (`TST-MAP-084.2`, `OfflineMapSportStylesConfigUiTest.kt`, `OfflineMapsScreenUiTest.kt`, `OfflineMapLayerSwitcherUiTest.kt`)*: Verify `OfflineMapsScreen` renders Global Fallback at top plus canonical `[BIKE, RUN, OTHER]` group headers with nested active `SportType` rows, visually distinguishes *Inherited* vs. *Override* badges/styles, and supports inline editing of Global, `BSportType` (*"Inherit Global (`<Global>`)"* or preset), and `SportType` (*"Inherit from `<BSportType>` (`<Theme>`)"* or preset) styles while preserving `THEME_DROPDOWN*`, `THEME_AUTO_SUMMARY`, and hillshading contracts.
  3. *Reactive Bidirectional Sync & Inheritance Cascade (`TST-MAP-084.3`, `OfflineMapSportStylesConfigUiTest.kt`)*: Verify changing `BSportType.RUN` from `HIKING_TRAIL` to `MINIMAL_COURSE` in `OfflineMapsViewModel`/`OfflineMapsScreen` immediately cascades to inheriting `Run` rows without manual refresh; verify changing Global cascades through `BSportType.UNKNOWN` (`Inherit Global`) to `Other`; verify saving an override from `EditSportTypeDialog` (`SportTypeViewModel`) immediately updates `OfflineMapsViewModel.uiState` via `SportTypesRepository.sportTypesChanged` and vice versa.
  4. *9-Locale Parity & Stress-Locale Layout Verification (`TST-MAP-084.4`, `OfflineMapSportStylesConfigUiTest.kt`, `TranslationParityTest.kt`)*: Verify 9/9 `TranslationParityTest` parity in `values*/strings_offline_maps.xml` (indexed positional placeholders, zero emojis) and render both `EditSportTypeDialog` OSM selector and `OfflineMapSportStylesSection` across `en`/`de`/`pl` at `360.dp @ 1.3x` font scale via `StressLocaleComposeTestHelper` asserting zero overflow and zero mid-word wrapping.
  5. *Architecture Contracts & Live `emulator-5554` Visual Inspection (`TST-MAP-084.5`, `ArchitectureConformanceContractTest.kt`, `ThemeColorCentralizationAuditTest.kt`)*: Verify `0` Detekt violations, `0` unallowlisted UI DB callers, `0` upward database `.ui.*` imports, `<= 1,500` LoC per file, `@JvmOverloads` reflection constructors, and capture/inspect live `emulator-5554` screenshots (`en` & `de`, scrolled `OfflineMapsScreen` Sport Map Styles + `EditSportTypeDialog`) via `read_file` against the 4-point `Rule 8.5` checklist (`CRASH_COUNT=0`).

### TST-MAP-085: **Sport-Specific Offline OSM Preview Card Rendering, Cache Key Isolation & Bounded Multi-Theme LRU Verification Suite** [Verified]
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-085` (`REQ-MAP-085.1`..`REQ-MAP-085.4`)
- **Component**: `BoundedRenderThemePool.kt`, `PathPreviewMap.kt`, `OfflineOsmPreviewCanvas.kt`, `OfflineOsmPreviewTileCache.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `MapMemoryTrimHelper.kt`, `WorkoutSummary.kt`, `RouteItem.kt`, `WorkoutClusterComponents.kt`, `WorkoutClusterSplitSheet.kt`, `CropWorkoutScreen.kt`, `CreateLapOnMapSheet.kt`, `MoveLapBoundaryOnMapSheet.kt`, `ImportBackupTabsScreen.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineOsmPreviewSportThemeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineOsmPreviewProjectionAndCacheTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineOsmPreviewCanvasComposeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/MapMemoryTrimHelperTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/PeriodAndKnownLocationOfflineOsmPreviewTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapSportThemeResolutionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/MapsforgeOfflineTileProviderTest.kt`
- **Jira**: `ATT-10055` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Mixed-Sport Preview Rendering & Zero Tile Bleed-Through (`TST-MAP-085.1`, `OfflineOsmPreviewSportThemeTest.kt`)*: Render a mixed-sport Robolectric Compose list containing overlapping `Bike` (`sportId = 3L`, `MAPSFORGE_BIKER`) and `Run` (`sportId = 2L`, `HIKING_TRAIL`) `WorkoutPathPreviewMap` / `PathPreviewMap` cards (plus `RouteItem` with `BSportType.BIKE` vs `BSportType.RUN`) over identical tile coordinates, asserting each card resolves its own `OfflineMapRenderTheme`, invokes theme-tagged tile rendering with distinct pixel signatures, produces zero tile bleed-through across cards, and preserves `Rule 82` cold-IO deferral and `PeriodSummaryCard` muted isolation.
  2. *`(renderTheme, isDark, x, y, zoom)` Decoded Tile Cache Isolation (`TST-MAP-085.2`, `OfflineOsmPreviewProjectionAndCacheTest.kt`, `OfflineOsmPreviewSportThemeTest.kt`)*: Verify `ByteBoundedDecodedTileLru` / `OfflineOsmPreviewTileCache` isolates identical `(providerId, revision, isDark, x, y, zoom)` entries across all 6 `OfflineMapRenderTheme` presets and Light/Dark modes while enforcing byte-budget LRU eviction and revision fencing.
  3. *Bounded Multi-Theme `RenderThemeFuture` LRU Cap Across 4+ Themes (`TST-MAP-085.3`, `OfflineOsmPreviewSportThemeTest.kt`, `MapsforgeOfflineTileProviderTest.kt`)*: Verify `BoundedRenderThemePool` and `MapsforgeOfflineTileProvider` cap concurrently retained secondary render themes at `<= 3` (standard) and `<= 2` (low-RAM) across 5+ distinct themes during simulated rapid mixed-sport scrolling, release evicted handles via `decrementRefCount()` without freeing an actively borrowed in-flight render, reuse the primary theme without consuming a secondary slot, and trigger zero `provider.reload()` ping-pong.
  4. *`MapMemoryTrimHelper` Eviction & Live `emulator-5554` Visual Verification (`TST-MAP-085.4`, `MapMemoryTrimHelperTest.kt`, `OfflineOsmPreviewSportThemeTest.kt`)*: Verify `MapMemoryTrimHelper.trimMemory(TRIM_MEMORY_RUNNING_LOW / UI_HIDDEN)` and `onLowMemory()` evict `OfflineOsmPreviewTileCache`, `MapsforgeOfflineTileProvider` PNG LRU, and all secondary retained preview render themes cleanly (while ignoring `TRIM_MEMORY_RUNNING_MODERATE` and keeping live `.map` handles intact), and inspect Robolectric mixed-sport comparison PNG + live `emulator-5554` workout/route preview screenshots via `read_file` (`Rule 8.5`, `CRASH_COUNT=0`).

### TST-MAP-086: **Return & Fork Navigation Concurrency Safety, Live-Altitude Geodesic ETA, Per-Fork Dismissal Reset & Localized Bounds-Safe ETA Formatting Verification Suite** [Verified]
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-MAP-086` (`REQ-MAP-086.1`..`REQ-MAP-086.4`)
- **Component**: `ReturnNavigationRepository.kt`, `ReturnCorridorSnapper.kt`, `ReturnNavigationState.kt`, `ForkNavigationRepository.kt`, `ElevationAwareEtaCalculator.kt`, `values*/strings_return_nav.xml`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/routes/ReturnNavigationRepositoryTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/ReturnCorridorSnapperTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/ForkNavigationRepositoryTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/routes/ElevationAwareEtaCalculatorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/routes/ReturnNavigationHudContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/util/MetricFormatterContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ExceptionHandlingHygieneTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`
- **Jira**: `ATT-10225` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Off-Main-Thread `ReturnNavigationRepository`, Live Altitude & Concurrency Safety (`TST-MAP-086.1`, `ReturnNavigationRepositoryTest.kt`)*: Verify `startTakeMeHome()` and `setReverseReturn()` dispatch SQLite home lookup onto the injected I/O dispatcher and snapping off Main; verify downhill geodesic fallback (`currentAltitude = 800 m`, `home = 300 m`) yields `0.0 m` climb, unavailable/`null` live altitude yields `0.0 m` climb, uphill (`250 m -> 350 m`) yields `+100 m` climb; verify `stopTakeMeHome()` generation fencing prevents stale in-flight DB results from re-activating HUD; verify `CoroutineExceptionHandler` contains unexpected collector exceptions and concurrent state mutations remain consistent.
  2. *`ReturnCorridorSnapper` `AndroidGeoDistance`, Bounds Guards, Localized Reverse Label & `ReturnNavigationState` Formatter Reuse (`TST-MAP-086.2`, `ReturnCorridorSnapperTest.kt`, `ReturnNavigationHudContractTest.kt`, `MetricFormatterContractTest.kt`, `TranslationParityTest.kt`)*: Verify plain-JVM `snapToCorridor` / `snapActiveRoute` execute via `AndroidGeoDistance` without mocking `android.location.Location`; verify negative and `NaN` `totalDist` never throw `IllegalArgumentException`; verify reverse start destination resolves `nav_route_start_destination` via Context with graceful fallback on null/blank mock; verify `ReturnNavigationState` reuses shared stateless `DistanceFormatter`/`AltitudeFormatter` instances while preserving Metric/Imperial parity and 9-locale `TranslationParityTest`.
  3. *`ForkNavigationRepository` Per-Fork/Per-Session Dismissal Reset, Live Filter Wiring, Singleton Guard & Monotonic Clock (`TST-MAP-086.3`, `ForkNavigationRepositoryTest.kt`, `ExceptionHandlingHygieneTest.kt`)*: Verify `dismissPrompt()` suppresses re-emission only for the dismissed fork and clears automatically upon leaving the fork, approaching a distinct second fork, `currentTrack` session reset, or explicit `resetSession()`; verify live `currentLocation` collector passes trailing `~350 m` `recentHistory` and `bSportType` (filtering wrong-sport routes while allowing mid-ride route joins); verify `getInstance(routesRepository)` does not poison `getInstance(context)` with a null `banalRepository`; verify monotonic throttling survives backward clock jumps and concurrent updates/exceptions remain safe.
  4. *`ElevationAwareEtaCalculator` Bounds/Finite Safety, `GeoMath` Hysteresis & Localized 12h/24h Formatting (`TST-MAP-086.4`, `ElevationAwareEtaCalculatorTest.kt`, `TranslationParityTest.kt`)*: Verify `calculateClimbAlongPath(path, -1)` and `calculateReverseClimbAlongPath(path, path.size)` return `0.0` without OOB crash; verify `NaN`/`±Infinity` inputs in `calculateEta` and `formatDuration` never throw or overflow epoch `Long`; verify `GeoMath.calculateElevationGain` `2.0 m` hysteresis suppresses `±1.0 m` GPS altitude jitter in forward and reverse climb; verify 12h vs 24h clock formatting via reusable `DateTimeFormatter` and 9-locale duration strings (`nav_eta_*`).

### TST-MAP-087: **Offline Map Preferences Hydration, Chunked HTTP-200 Download, Non-Destructive File/ZIP/Queue Safety, Redirect Host Allowlisting, Cancellation Propagation & Mapsforge FD/Muted/Polar/Theme-Cache Resilience Verification Suite** [Verified]
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-MAP-087` (`REQ-MAP-087.1`..`REQ-MAP-087.6`)
- **Component**: `OfflineMapPreferences.kt`, `OfflineMapDownloadWorker.kt`, `OfflineMapRepository.kt`, `OfflineMapPartialDownloadStore.kt`, `OfflineMapZipExtractor.kt`, `OfflineMapDownloadQueue.kt`, `OfflineMapCatalog.kt`, `OfflineDemDownloadWorker.kt`, `OfflineDemTilePlanner.kt`, `OfflineMapDirectoryBrowser.kt`, `OfflineMapsViewModel.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineMapTileIndexReader.kt`, `OfflineMapThemeResolver.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPreferencesAndStorageTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapRepositoryAndWorkerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPartialDownloadStoreTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapZipExtractorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineDemDownloaderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapDirectoryBrowserTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapsScreenUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/MapsforgeOfflineTileProviderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPeriodMutedThemeTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapTileIndexReaderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapSportThemeResolutionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-10232` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Cold-Start Pre-Write Hydration (`TST-MAP-087.1`, `OfflineMapPreferencesAndStorageTest.kt`)*: Persist non-default `renderTheme`, `bSportRenderThemes`, `unavailableDemTiles`, `baseSource`, `wifiOnlyDownloads`, and `hillshadingEnabled` in `offline_map_prefs`, reset in-memory state (`resetForTesting`), call each of `setBaseSource`, `setWifiOnlyDownloads`, and `setHillshadingEnabled` prior to any read, and assert all unrelated persisted preferences remain hydrated with zero data wipe.
  2. *Chunked HTTP-200 Size Validation (`TST-MAP-087.2`, `OfflineMapRepositoryAndWorkerTest.kt`)*: Verify HTTP `200` with `contentLengthBytes = -1L` and `totalLengthBytes = -1L` succeeds when valid `.map` byte count differs from `expectedBytes` (and writes `totalBytes = -1L` in `.part.meta`), while empty `0`-byte chunked responses and positive `Content-Length` mismatches still fail with `ERR_TRUNCATED_DOWNLOAD`.
  3. *Non-Destructive Replacement, Retriable Install, Bounded ZIP Extraction & Non-Dropping Lock-Free Queue Promotion (`TST-MAP-087.3`, `OfflineMapRepositoryAndWorkerTest.kt`, `OfflineMapPartialDownloadStoreTest.kt`, `OfflineMapZipExtractorTest.kt`)*: Verify `atomicReplaceFile` and `writeMeta` preserve existing valid target bytes when fallback rename/copy fails; verify `finalizeDownloadedPart` preserves `.part`/`.part.meta` and returns retriable `Interrupted` when `onAtomicInstall` returns `false`; verify `extractSingleMapToTemp` stops immediately after extracting `.map` without draining trailing zip-bomb entries and rejects oversized pre-`.map` junk entries; verify `OfflineMapDownloadQueue` retains pending regions when `onStartNext` returns `null`, recovers on `reconcileWithWorkInfos`, and does not hold `synchronized(this)` during `onStartNow`/`onStartNext`/`onCancelActive`/`onHealedActive`.
  4. *Per-Hop Redirect Host Allowlisting (`TST-MAP-087.4`, `OfflineMapRepositoryAndWorkerTest.kt`, `OfflineDemDownloaderTest.kt`, `OfflineMapDirectoryBrowserTest.kt`)*: Verify redirect chain validators accept allowlisted HTTPS hosts (`download.mapsforge.org`, `download.freizeitkarte-osm.de`; Skadi `elevation-tiles-prod.s3*.amazonaws.com`), reject unlisted HTTPS redirect hosts (`https://evil.example/...`) and cross-mirror redirects, reject untrusted `404` Skadi redirects before caching ocean IDs, and preserve `followRedirects = true` / `followSslRedirects = false`.
  5. *`CancellationException` & `Error` Propagation (`TST-MAP-087.5`, `OfflineMapRepositoryAndWorkerTest.kt`, `OfflineDemDownloaderTest.kt`, `OfflineMapsScreenUiTest.kt`)*: Verify `OfflineMapDownloadWorker.executeDownloadCoreWithRange`, `OfflineDemDownloadWorker.executeBatchCore`, and `OfflineMapsViewModel` (`syncRemoteCatalogInBackground`, `loadCountrySubfolder`, `prefetchSubfoldersForSearch`, `refresh`, `loadSportStyleEntries`) rethrow `CancellationException` (after local cleanup/loading-flag reset) and propagate `Error` without swallowing.
  6. *Mapsforge FD Cleanup, Muted Dark-Mode Reload, Polar Mercator Clamp & Transient Theme Cache Recovery (`TST-MAP-087.6`, `MapsforgeOfflineTileProviderTest.kt`, `OfflineMapPeriodMutedThemeTest.kt`, `OfflineMapTileIndexReaderTest.kt`, `OfflineMapSportThemeResolutionTest.kt`)*: Verify `MapsforgeVectorTileEngine.open` closes `MultiMapDataStore` and partial resources when theme/graphic/hillshading init throws before `DatabaseRenderer`; verify `OfflineMapTileProviderManager` passes `lastObservedMutedDarkMode` on both initial muted load and `reload()`/`runWithClosedHandles()`; verify `OfflineMapTileIndexReader` clamps polar latitudes (`±89.5°`, `±90.0°`) and rejects `NaN` across `blockNumberFor`, `evaluatePointsCovered`, and `buildValidatedSubFile` without throwing `IllegalArgumentException`; verify `OfflineMapThemeResolver.loadAndCacheSportEntry` does not cache fallback `(null, UNKNOWN)` after a transient `SportTypesRepository` exception and resolves correctly once recovered.

### TST-CLM-012: **Climb Ingestion DEM FIETS Calibration, Memory-Bounded Cleanup & Live Climb State-Machine/Concurrency Hardening Verification Suite** [Verified]
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-CLM-012` (`REQ-CLM-012.1`..`REQ-CLM-012.6`)
- **Component**: `WorkoutClimbIngestionCoordinator.kt`, `ClimbsDatabaseManager.kt`, `ClimbDetector.kt`, `LiveClimbsRepository.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/WorkoutClimbIngestionCoordinatorTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/LiveClimbsRepositoryTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/climbs/LiveClimbsBoundedOverviewTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/database/ClimbsDatabaseManagerTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutClimbIngestionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/aftermath/WorkoutHistoricalClimbBackfillTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/util/CoroutineSafetyAndCancellationTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`
- **Jira**: `ATT-10250` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *DEM-Calibrated FIETS Categorization & Title Regeneration (`TST-CLM-012.1`, `WorkoutClimbIngestionCoordinatorTest.kt`, `WorkoutClimbIngestionTest.kt`)*: Verify DEM-calibrated workout climbs assign `ClimbCategory.fromFietsIndex(distanceMeters, demGain, endDem)` (including high-altitude `> 1000 m` bonus divergence from legacy `fromScore`) and regenerate `Climb.name` matching `ClimbDetector.formatClimbName` with calibrated `demAvgGrade` instead of stale barometric grade, while rejecting DEM drift (`demGain < 15 m`, `demAvgGrade < 2.2%`, or barometric over-report) and retaining climbs on DEM cache miss.
  2. *Memory-Bounded Corrupted-Climb Cleanup, Single-Transaction Batch Deletion & Error Isolation (`TST-CLM-012.2`, `WorkoutClimbIngestionCoordinatorTest.kt`, `ClimbsDatabaseManagerTest.kt`, `WorkoutHistoricalClimbBackfillTest.kt`, `CoroutineSafetyAndCancellationTest.kt`)*: Verify `cleanupCorruptedWorkoutClimbs()` queries `getWorkoutClimbsMetadata()` (never `getAllClimbs()`), lazily fetches single-row `getClimbPathPoints(id)` strictly for metadata-plausible workout climbs, deletes all corrupted IDs via one atomic `deleteClimbsByIds()` transaction (including `> 500` ID chunking), preserves route climbs (`routeId != null`), leaves `prefKey` unset on transient DB `Exception`, and rethrows `CancellationException` and `Error` across both `cleanupCorruptedWorkoutClimbs` and `deduplicateHistoricalClimbs`.
  3. *Zero-Distance `NaN` Guard & Null-Island / Non-Finite Coordinate Rejection (`TST-CLM-012.3`, `LiveClimbsRepositoryTest.kt`)*: Verify `evaluateClimbProgress()` with `distanceMeters <= 0.0` or `NaN` (on both empty-path and polyline-projected climbs) produces finite `currentProgressFraction` in `[0.0f, 1.0f]` and finite non-negative `distanceToSummit`/`remainingElevationGain`, and verify `updateTracking()` ignores `(0.0, 0.0)` Null-Island, `(1e-6, -1e-6)`, `NaN`, and out-of-range coordinates without altering `_activeLiveClimb`.
  4. *Strict `APPROACHING` Before `FINISHED` State Machine (`TST-CLM-012.4`, `LiveClimbsRepositoryTest.kt`)*: Verify an athlete in `APPROACHING` status passing within `<= 35 m` of the summit (loop or short climb) NEVER transitions directly to `FINISHED`, transitions cleanly to `ON_CLIMB` upon crossing the `<= 30 m` start gate, abandons (`null`) past `250 m`, and reaches `FINISHED` strictly from `ON_CLIMB`.
  5. *Atomic `(routeId, climbs)` Snapshot, Serialized `applyFormula`/`refreshClimbs` & Hydration Category Preservation (`TST-CLM-012.5`, `LiveClimbsRepositoryTest.kt`, `LiveClimbsBoundedOverviewTest.kt`)*: Verify switching `activeNavigatedRouteId` before `refreshClimbs(newRouteId)` completes never stamps mismatched `routeIndex`/`totalRouteClimbs` from stale candidates; verify concurrent `applyFormula()` and `refreshClimbs()` serialize via `refreshMutex` preserving free-ride `allClimbs === allStoredClimbs` reference sharing; verify concurrent `applyFormula()` during `updateTracking()` or in-flight 1-Hz hydration never reverts the active climb's updated category or spuriously clears `lastSegmentIndex`.
  6. *Monotonic 5-Second `FINISHED` Hold & `Exception`-Only Catch Hygiene (`TST-CLM-012.6`, `LiveClimbsRepositoryTest.kt`, `LiveClimbsBoundedOverviewTest.kt`, `ArchitectureConformanceContractTest.kt`)*: Verify injectable monotonic clock keeps `FINISHED` active at `+4,999 ms` and clears at `>= +5,000 ms` independently of climb-start time and wall-clock jumps, plain-JVM `SDK_INT == 0` default clock operates without mocking `SystemClock`, and `LiveClimbsRepository` propagates `CancellationException` and JVM `Error` rather than swallowing `Throwable`.

### TST-MAP-088: **Off-Main Route/Segment Matching & Sorting, Reactive Routes & Strava State, TurnPromptBanner Re-Arming, BackHandler Trap Elimination & GPX/Sync Coroutine Hardening Verification Suite** [Verified]
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Requirement(s)**: `REQ-MAP-088` (`REQ-MAP-088.1`..`REQ-MAP-088.4`)
- **Component**: `RouteOnMapScreen.kt`, `SegmentOnMapScreen.kt`, `StarredSegmentsScreen.kt`, `RoutesViewModel.kt`, `RouteSelectorViewModel.kt`, `SegmentListViewModel.kt`, `TurnPromptBanner.kt`, `RoutesScreen.kt`, `GpxImportViewModel.kt`, `GpxImportActivity.kt`, `RouteTabbedScreen.kt`, `EditRouteScreen.kt`, `RoutesRepository.kt`, `RoutesDatabaseManager.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/routes/RouteAndSegmentHardeningUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/database/RoutesDatabaseManagerBatchSelectionTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/routes/GpxImportViewModelTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/routes/RoutesViewModelTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/routes/RoutesViewModelFilterTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/routes/RouteSelectorViewModelTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/segments/segmentlist/SegmentListViewModelTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/localization/TranslationParityTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ArchitectureConformanceContractTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/build/ExceptionHandlingHygieneTest.kt`
- **Jira**: `ATT-10273` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Off-Main Matching, Reactive Background Routes & Background ViewModel Sorting/Auto-Detection (`TST-MAP-088.1`)*: Verify `RouteOnMapScreen` and `SegmentOnMapScreen` forward `dispatcher = matcherDispatcher` directly to `RouteSegmentMatcher` (executing strictly on the injected background dispatcher without double-dispatch, never Main), `StarredSegmentsScreen` collects `viewModel.routes` via `collectAsStateWithLifecycle()` supplying non-empty background routes to `SegmentOnMapScreen`, and `RoutesViewModel.routes`, `SegmentListViewModel.segmentsWithPath`, and `RouteSelectorViewModel.uiState`/`onLocationChanged` execute sorting, filtering, and `RouteAutoDetector` evaluation on the injected background dispatcher.
  2. *`TurnPromptBanner` Duplicate-Cue Re-Arming & Blank-Screen `BackHandler` Recovery (`TST-MAP-088.2`)*: Verify `TurnPromptBanner` re-arms (`isDismissed = false`) when a second same-direction unnamed turn cue (`wayName = ""`) follows an auto-dismissed first cue, starts the timer on `isApproaching = false -> true`, does not reset the timer on 1-Hz countdown ticks, and verify `RoutesScreen` and `StarredSegmentsScreen` auto-clear stale selection IDs (including `inspectedRouteId`) and handle Back cleanly when the viewed item is deleted or filtered out.
  3. *`GpxImportViewModel` Save Error Recovery, Cancellation, Double-Submit, Skip Separation & 9-Locale Parity (`TST-MAP-088.3`)*: Verify `saveRoute` DB exceptions and `-1L` insert returns emit localized `ImportState.Error(R.string.route_saved_failed)` (never stuck in `Saving`), `handleBatchUris` and `saveCurrentIndividualRoute` count `-1L` insert returns as `failedCount`, thrown and `Result.failure`-wrapped `CancellationException` propagate across batch/individual/save flows without advancing `individualCurrentIndex` in `finally`, duplicate Save/Skip/batch calls are ignored while in-flight, `skipCurrentIndividualRoute` increments `skippedCount` with `failedCount == 0`, and all 6 net-new GPX import keys pass `TranslationParityTest` across 9/9 locales.
  4. *`RoutesViewModel` Sync/Batch Guards, Single-Transaction Select-All, Keyed `EditRouteScreen` & Reactive Strava State (`TST-MAP-088.4`)*: Verify `syncStravaRoutes` guards concurrent re-entry via CAS, propagates `CancellationException`, and reports `Boolean` sync results accurately; `importRoutesBatch` rethrows thrown and `Result.failure`-wrapped cancellation, counts `-1L` insert returns as failed, and resets `_batchImportProgress` in `finally` before emitting `_batchImportResult`; Select-All executes one transactional `RoutesDatabaseManager.setRoutesSelected` / `RoutesRepository.setRoutesSelected` write and one refresh; `EditRouteScreen` resets fields when `(id, externalId, title)` changes (including sequential `id == 0L` imports); and `SegmentListViewModel.isStravaConnected` reacts live to `AuthCredentialsStore` token updates including `key == null` (`clearAllCredentials`).

### TST-MAP-089: **Single Repository-Level Offline Download Reload Observer, Offline Monolith Decomposition, Offline Detekt Burn-Down & Direct Offline UI Components Verification Suite** [Verified]
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Requirement(s)**: `REQ-MAP-089` (`REQ-MAP-089.1`..`REQ-MAP-089.4`)
- **Component**: `OfflineMapRepository.kt`, `OfflineMapDownloadReloadObserver.kt`, `OfflineRouteCoverageBanner.kt`, `OfflineRouteCoverageComponents.kt`, `MapsforgeOfflineTileProvider.kt`, `MapsforgeVectorTileEngine.kt`, `OfflineMapsScreen.kt`, `OfflineMapsScreenComponents.kt`, `OfflineMapTileIndexReader.kt`, `MapsforgeTileIndexHeaderDecoder.kt`, `OfflineDemSection.kt`, `OfflineMapsCatalogComponents.kt`
- **Code**: `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineRouteCoverageUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineDemSectionUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapsCatalogComponentsUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/MapsforgeOfflineTileProviderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapTileIndexReaderTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapsScreenUiTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapDirectoryBrowserTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineMapPartialDownloadStoreTest.kt`, `app/src/test/java/com/atrainingtracker/trainingtracker/ui/map/offline/OfflineRouteCoverageCheckerTest.kt`
- **Jira**: `ATT-10949` | **Target Release**: `V5.0.0`
- **Test Description**:
  1. *Single Repository-Level Download-Completion Reload Observer (`TST-MAP-089.1`, `OfflineRouteCoverageUiTest.kt`)*: Mount multiple (`>= 3`) concurrent route coverage banners/environments observing the same download stream, transition a missing region from `RUNNING` to `SUCCEEDED`, and verify `OfflineMapTileProviderManager.reload(context)` is invoked strictly **once** at the repository layer while all mounted surfaces transition from missing banner to `Offline ready` chip (plus stale `SUCCEEDED` and `CANCELLED` transitions never trigger spurious reloads).
  2. *Offline Monolith Decomposition, `z16` / Mapsforge Invariants & Detekt Burn-Down (`TST-MAP-089.2`, `MapsforgeOfflineTileProviderTest.kt`, `OfflineMapTileIndexReaderTest.kt`, `OfflineMapsScreenUiTest.kt`, `OfflineMapDirectoryBrowserTest.kt`, `OfflineMapPartialDownloadStoreTest.kt`, `OfflineRouteCoverageCheckerTest.kt`)*: Verify all four refactored monoliths are `< 1,000` LoC, all existing `ui/map/offline/*` unit/Compose suites pass 100% (preserving `z16` `wayTileBitmask`, `3x3` clearing, and Mapsforge engine/cache/theme-pool invariants), `:app:detekt` reports `0` issues with strictly reduced `app/detekt-baseline.xml` and ratcheted `DEFAULT_DETEKT_CEILING`, and `emulator-5554` visual audit (`Rule 8.5`) passes with `0` crashes.
  3. *Direct Behavioral Coverage for `OfflineDemSection` & `OfflineMapsCatalogComponents` (`TST-MAP-089.3`, `OfflineDemSectionUiTest.kt`, `OfflineMapsCatalogComponentsUiTest.kt`)*: Render `OfflineDemHillshadingControls` across idle (no DEM, active, disabled), active queued/running progress + cancel callback, and failed/insufficient-space/cancelled retry callback states; render `CountryGroupHeaderCard` (collapsed, expanded, loading, prioritized user badge, installed count, toggle callback), `ExpandedCountryChildRowContainer` (first/middle/last), `CatalogSectionHeader` (refresh & refreshing state), `CatalogRegionCard` & `CatalogSubRegionRow` (idle download, active queued/running cancel, failed/insufficient-space retry, installed badge, contours subtitle), `DownloadProgressRow` (queued, waiting behind active, determinate %, indeterminate, cancel callback), `SectionHeader`, and `continentLabel` across all continents.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-TST-MAPS` work-product control header and Change History. |
| `1.0.1` | 2026-11-18 | AI Agent (`ATT-8736`) | `ATT-8736` | Added `TST-MAP-071` (`[Planned]`) verifying `REQ-MAP-068` immediate bounds camera seeding, layout retry, and `WorkoutSummary` memoization. |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8736`) | `ATT-8736` | Promoted `TST-MAP-071` to `[Implemented]` in Stage 4 (`PathPreviewMapBoundsTest.kt`, `WorkoutSummaryMapMemoizationTest.kt`). |
| `1.0.3` | 2026-11-18 | AI Agent (`ATT-8736`) | `ATT-8736` | Promoted `TST-MAP-071` to `[Verified]` in Stage 5 (`PathPreviewMapBoundsTest`, `WorkoutSummaryMapMemoizationTest`, emulator UI check). |
| `1.0.4` | 2026-11-18 | AI Agent (`ATT-8326`) | `ATT-8326` | Code-grounded `TST-NAV-001/002/003/005/006` and `TST-MAP-010/020` (`[Implemented]`) with deterministic `createComposeRule()` / Robolectric / JVM test specs and GL boundary. |
| `1.0.5` | 2026-11-18 | AI Agent (`ATT-8326`) | `ATT-8326` | Promoted `TST-NAV-001/002/003/005/006` and `TST-MAP-010/020` to `[Verified]` with `- **Code**:` pointers and Stage 5 `emulator-5554` verification. |
| `1.0.7` | 2026-11-23 | Lane 1 Author (`ATT-8133`, `--as agent1`) | `ATT-8133` | Added & verified `TST-GEO-003` verifying `REQ-GEO-003` (`GeoMathTest`, `RouteAutoDetectorTest`, `EditWorkoutClusterTest`, `RoutesRepositorySyncTest`, `WorkoutClusterRepositoryTest`). |
| `1.0.8` | 2026-11-24 | Lane 1 Author (`ATT-9029`, `--as agent1`) | `ATT-9029` | Added & verified (`[Verified]`) `TST-MAP-072` verifying `REQ-MAP-069` (`WorkoutMapLayerPreferencesTest`, `FullScreenWorkoutMapUiTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, and live `emulator-5554` verification). |
| `1.0.9` | 2026-11-24 | Lane 1 Author (`ATT-9029`, `--as agent1`) | `ATT-9029` | Updated `TST-MAP-072` verification evidence after Stage 6 BOUNCE 1/5 (`62/62 PASS` across 9 suites including reactive cold-start hydration, dark-mode unset base-map default, non-`BEST` technical track fallback, and live Dark Mode `emulator-5554` screenshots). |
| `1.0.10` | 2026-11-24 | Lane 2 Author (`ATT-9030`, `--as agent1`) | `ATT-9030` | Added & verified (`[Verified]`) `TST-MAP-073` verifying `REQ-MAP-070` (`59/59 PASS` across 7 unit/Compose/contract/localization suites incl. Stage 6 BOUNCE 1/5 `SLOPE` + zone-threshold fallback parity + 6 live Light/Dark `emulator-5554` screenshots). |
| `1.0.12` | 2026-11-25 | Lane 3 Author (`ATT-8175`, `--as agent1`) | `ATT-8175` | Added `TST-MAP-074` (`[Planned]`) specifying verification suite for `REQ-MAP-071` (`MapsforgeOfflineTileProviderTest`, `OfflineMapPreferencesAndStorageTest`, `ATrainingTrackerMapOfflineModeTest`, `PathPreviewMapOfflineInvariantTest`, `ProGuardRulesContractTest`, 9-locale parity, and live `emulator-5554` check). |
| `1.0.13` | 2026-11-25 | Lane 3 Author (`ATT-8175`, `--as agent1`) | `ATT-8175` | Promoted `TST-MAP-074` to `[Verified]` (`71/71 PASS` across 11 targeted unit/Robolectric/Compose/ProGuard/localization/architecture suites + live `emulator-5554` Light & Dark `monaco.map` visual verification). |
| `1.0.14` | 2026-11-25 | Lane 3 Author (`ATT-8174`, `--as agent1`) | `ATT-8174` | Added `TST-MAP-075` (`[Planned]`) specifying verification suite for `REQ-MAP-072` (`OfflineMapHeaderParserAndCatalogTest`, `OfflineMapRepositoryAndWorkerTest`, `OfflineMapsScreenUiTest`, `NavigationDrawerAndDialogContractTest`, `TranslationParityTest`, and live `emulator-5554` verification). |
| `1.0.15` | 2026-11-25 | Lane 3 Author (`ATT-8174`, `--as agent1`) | `ATT-8174` | Promoted `TST-MAP-075` to `[Verified]` (`70/70 PASS` across `OfflineMapHeaderParserAndCatalogTest`, `OfflineMapRepositoryAndWorkerTest`, `OfflineMapsScreenUiTest`, `OfflineMapPreferencesAndStorageTest`, `MapsforgeOfflineTileProviderTest`, `MapScreenWithTrackTest`, `NavigationDrawerAndDialogContractTest`, `AndroidViewModelReflectionContractTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest` + live `emulator-5554` Light/Dark screenshots). |
| `1.0.16` | 2026-11-25 | Lane 2 Author (`ATT-8173`, `--as agent1`) | `ATT-8173` | Added & verified (`[Verified]`) `TST-MAP-076` verifying `REQ-MAP-073` (`75/75 PASS` across 12 targeted/Compose/localization/theme-color/architecture suites including real Mapsforge `RenderThemeHandler` parsing + 4 live `emulator-5554` screenshots inspected via `read_file`). |
| `1.0.17` | 2026-11-25 | Lane 2 Author (`ATT-8172`, `--as agent1`) | `ATT-8172` | Added & verified (`[Verified]`) `TST-MAP-077` verifying `REQ-MAP-074` (`78/78 PASS` across 10 targeted/Compose/localization/theme-color/architecture suites + 3 live `emulator-5554` Light/Dark screenshots inspected via `read_file`). |
| `1.0.18` | 2026-11-25 | Lane 3 Author (`ATT-9716`, `--as agent1`) | `ATT-9716` | Updated & verified (`[Verified]`) `TST-MAP-072` (and aligned `TST-MAP-076.3`) for `ATT-9716` streamlined track-sources-only `WorkoutMapLayersSheet`, conditional Layers button hiding, and Workout Details base-map/spatial parity (`46/46 PASS` across 8 targeted/Compose/offline/localization suites + 3 live `emulator-5554` Light/Dark screenshots inspected via `read_file`). |
| `1.0.19` | 2026-11-26 | Lane 3 Author (`ATT-9773`, `--as agent1`) | `ATT-9773` | Updated & verified (`[Verified]`) `TST-MAP-075` (`TST-MAP-075.2`..`TST-MAP-075.4`) for 1-at-a-time FIFO regional download serialization, isolated active/queued cancellation, failure promotion, `Queued…`/`In Warteschlange…` UI state, and 9-locale parity (`98/98 PASS` across 11 suites + 2 live `emulator-5554` Light `en` & Dark `de` screenshots inspected via `read_file`). |
| `1.0.20` | 2026-11-27 | Lane 3 Author (`ATT-9773`, `--as agent1`) | `ATT-9773` | Healed Stage 6 Bounce 1/5 in `TST-MAP-075.2` (`OfflineMapRepositoryAndWorkerTest` [18], `101/101 PASS` across 11 suites): added regression tests for active-cancel `Cancelled` classification & `FAILED`/`ERR_CANCELLED` mapping, `isStopped` constraint-loss queue-slot preservation, and `reconcileWithWorkInfos` missing-`workId` grace-window healing, plus refreshed clean active-cancel logcat & `emulator-5554` Light `en` & Dark `de` screenshots. |
| `1.0.21` | 2026-11-27 | Lane 3 Author (`ATT-9772`, `--as agent1`) | `ATT-9772` | Updated & verified (`[Verified]`) `TST-MAP-076` (`TST-MAP-076.2`..`TST-MAP-076.4`) for `ATT-9772` automatic Light/Dark & tracking-tab `CockpitThemeMode.ALWAYS_DARK` resolution, legacy enum preference upgrade migration, removal of manual `Auto`/`Cycling`/`AMOLED` picker, binary `Automatic`/`Custom XML` toggle in `OfflineMapsScreen`, and 9-locale parity (`115/115 PASS` across 13 suites + 5 live `emulator-5554` Light `en` & Dark `de` screenshots inspected via `read_file`). |
| `1.0.22` | 2026-11-27 | Lane 2 Author (`ATT-9771`, `--as agent1`) | `ATT-9771` | Updated & verified (`[Verified]`) `TST-MAP-075` (`TST-MAP-075.1`, `TST-MAP-075.3`, `TST-MAP-075.4`) for `ATT-9771` dynamic cached worldwide Mapsforge v5 directory browsing (`OfflineMapDirectoryBrowserTest`), collapsible localized alphabetical country grouping, GPS-first -> device `Locale` fallback, Compose expand/collapse + German stress-locale UI tests, and 9-locale parity (`108/108 PASS` across 12 suites + live `emulator-5554` `en` Light & `de` Dark screenshots inspected via `read_file`). |
| `1.0.23` | 2026-11-27 | Lane 2 Author (`ATT-9770`, `--as agent1`) | `ATT-9770` | Added `[Planned]` verification sub-suite `TST-MAP-075.5` covering `REQ-MAP-072.5` (`.part.meta` + `Content-Range` parser, `206` append resume, `200`/`416` recovery, transient retry preservation, explicit cancel cleanup, `FOREGROUND_SERVICE_TYPE_DATA_SYNC` manifest & worker contracts, and 9-locale notification strings). |
| `1.0.24` | 2026-11-28 | Lane 1 Author (`ATT-9822`, `--as agent1`) | `ATT-9822` | Updated & verified (`[Verified]`) `TST-MAP-074.1` for `ATT-9822` (`MapsforgeOfflineTileProviderTest` `15/15`, `OfflineMapPreferencesAndStorageTest` `7/7`, `MapMemoryTrimHelperTest` `3/3`, `ArchitectureConformanceContractTest` `13/13`, `107/107 PASS` across 12 suites + live `emulator-5554` smoke). |
| `1.0.24` | 2026-11-27 | Lane 2 Author (`ATT-9770`, `--as agent1`) | `ATT-9770` | Promoted `TST-MAP-075.5` to `[Verified]` following 10 targeted unit/Robolectric/manifest/localization/contract suites PASS (`OfflineMapPartialDownloadStoreTest`, `OfflineMapRepositoryAndWorkerTest`, `OfflineMapDirectoryBrowserTest`, `OfflineMapsScreenUiTest`, `MergedManifestFgsAuditTest`, `ManifestAndBuildConfigContractTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `SystemContextContractTest`, `SystemArchitectureDesignContractTest`) + live Android 15 `emulator-5554` `dataSync` FGS download verification. |
| `1.0.26` | 2026-11-28 | Lane 1 Author (`ATT-9806`, `--as agent1`) | `ATT-9806` | Updated & verified (`[Verified]`) `TST-MAP-075` (`TST-MAP-075.3`, `TST-MAP-075.4`) for `ATT-9806` (`OfflineMapsScreenUiTest` `12/12`, `OfflineMapDirectoryBrowserTest` `7/7`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `5/5`, `AndroidViewModelReflectionContractTest` `2/2`, `133/133 PASS` across 14 targeted suites + 6 live `emulator-5554` `de` Light & `en` Dark screenshots inspected via `read_file`, evidence bundle `docs/engineering/test_evidence/tickets/ATT-9806/`). |
| `1.0.28` | 2026-12-02 | Lane 2 Author (`ATT-9853`, `--as agent1`) | `ATT-9853` | Added and verified (`[Verified]`) `TST-MAP-074.5` covering `REQ-MAP-071.6` (`SecondaryInteractiveMapsOfflineOsmTest` `6/6 PASS`, `959/959` across `180` suites PASS, `:app:detekt` PASS, and 4 live `emulator-5554` screenshots inspected via `read_file`). |
| `1.0.29` | 2026-12-02 | Lane 2 Author (`ATT-9851`, `--as agent1`) | `ATT-9851` | Added `TST-MAP-078` (`[Planned]`) specifying verification suite (`TST-MAP-078.1`..`TST-MAP-078.5`) for `REQ-MAP-078` zero-OpenGL Offline OSM tile-stitched previews, bounded `RGB_565` bitmap LRU, `supportsTile`, scroll cancellation, and `PathPreviewMap` coverage fallback. |
| `1.0.30` | 2026-12-02 | Lane 2 Author (`ATT-9851`, `--as agent1`) | `ATT-9851` | Promoted `TST-MAP-078` to `[Verified]` (`109/109 PASS` across 20 targeted unit/Robolectric Compose/contract suites incl. `OfflineOsmPreviewProjectionAndCacheTest` `6/6`, `OfflineOsmPreviewCanvasComposeTest` `6/6`, `MapsforgeOfflineTileProviderTest` `16/16`, `PathPreviewMapBoundsTest` `8/8`, `PathPreviewMapOfflineInvariantTest` `1/1`, `MapMemoryTrimHelperTest` `3/3`, `ThemeColorCentralizationAuditTest` `6/6`, `ArchitectureConformanceContractTest` `14/14` + `:app:detekt` `0` findings + 4 visual screenshots inspected via `read_file`). |
| `1.0.31` | 2026-12-02 | Lane 1 Author (`ATT-9862`, `--as agent1`) | `ATT-9862` | Updated & verified (`[Verified]`) `TST-NAV-001` (`TST-NAV-001.1`, `TST-NAV-001.2`) and `TST-MAP-075` (`TST-MAP-075.3`, `TST-MAP-075.4`) for `ATT-9862`: `165/165 PASS` across 25 targeted suites (`OfflineMapsScreenUiTest` `14/14`, `AppNavigationDrawerTest` `17/17`, `NavigationDrawerStateTest` `5/5`, `NavigationDrawerAndDialogContractTest` `5/5`, `SingleActivityNavigationTest` `16/16`, `AutoPauseNavigationTest` `2/2`, `TranslationParityTest` `12/12`, `:app:detekt` `0` findings) + 5 live `emulator-5554` Light/Dark `de` screenshots inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.32` | 2026-12-03 | Lane 1 Author (`ATT-9852`, `--as agent1`) | `ATT-9852` | Extended & verified (`[Verified]`) `TST-MAP-078` (`TST-MAP-078.6`, `TST-MAP-078.7`) for `ATT-9852`: `80/80 PASS` across 12 targeted unit/Robolectric Compose/contract suites (`PeriodAndKnownLocationOfflineOsmPreviewTest` `6/6`, `OfflineOsmPreviewCanvasComposeTest` `9/9`, `OfflineOsmPreviewProjectionAndCacheTest` `6/6`, `PeriodSummaryCardUiTest` `1/1`, `PeriodsRepositoryMemoryTest` `5/5`, `KnownLocationCardComposeUiTest` `4/4`, `KnownLocationCardLayoutTest` `8/8`, `KnownLocationsScreenTest` `13/13`, `KnownLocationZoomMathTest` `5/5`, `MapMemoryTrimHelperTest` `3/3`, `ThemeColorCentralizationAuditTest` `6/6`, `ArchitectureConformanceContractTest` `14/14`) + `:app:detekt` `0` findings + 5 live `emulator-5554` Light/Dark `de` screenshots inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.33` | 2026-12-03 | Lane 2 Author (`ATT-9863`, `--as agent1`) | `ATT-9863` | Extended & verified (`[Verified]`) `TST-MAP-077` (`TST-MAP-077.1`, `TST-MAP-077.2`, `TST-MAP-077.3`) for `ATT-9863`: `60/60 PASS` across 6 targeted suites (`OfflineMapTileIndexReaderTest` `7/7`, `OfflineRouteCoverageCheckerTest` `17/17`, `OfflineMapHeaderParserAndCatalogTest` `14/14`, `OfflineRouteCoverageUiTest` `9/9`, `RouteSelectorSheetTest` `8/8`, `RouteItemClickStandardizationTest` `5/5`) + `:app:detekt` `0` findings + real `monaco.map` live `emulator-5554` Light/Dark screenshots inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.34` | 2026-12-03 | Lane 2 Author (`ATT-9863`, `--as agent1`) | `ATT-9863` | Healed Stage 6 Bounce 1/5 on `TST-MAP-077`: added malformed binary overflow & pre-provider `runWithClosedHandles` cache invalidation tests (`OfflineMapTileIndexReaderTest` `10/10`) and deterministic Compose stale-coverage transition test (`OfflineRouteCoverageUiTest` `10/10`); verified `175/175 PASS` across all `ui.map.offline.*` + route suites with `0` Kotlin warnings and `:app:detekt` `0` findings. |
| `1.0.35` | 2026-12-03 | Lane 2 Author (`ATT-9864`, `--as agent1`) | `ATT-9864` | Extended & verified (`[Verified]`) `TST-MAP-077` (`TST-MAP-077.3`, `TST-MAP-077.4`) for `ATT-9864`: `198/198 PASS` across 20 targeted suites (`OfflineRouteCoverageUiTest` `15/15` covering `ENQUEUED` -> `RUNNING 2% -> 45%` -> navigation round-trip -> `CANCELLED` -> `FAILED` retry -> `SUCCEEDED` auto-refresh, `RouteCard` chip states, `de`/`pl` `360.dp @ 1.3x` zero-mid-word-wrap, uninitialized `WorkManager` fallback; `TranslationParityTest` `12/12`; `ThemeColorCentralizationAuditTest` `6/6`; `RouteSelectorSheetTest` `8/8`; `RouteItemClickStandardizationTest` `5/5`; all `ui.map.offline.*` suites `152/152`) + 3 live `emulator-5554` `de` Light/Dark screenshots inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.36` | 2026-12-03 | Lane 2 Author (`ATT-9865`, `--as agent1`) | `ATT-9865` | Updated & verified (`[Verified]`) `TST-MAP-076` (`TST-MAP-076.1`..`TST-MAP-076.4`) for `ATT-9865` (incl. Stage 6 Bounce 1/5 healing): method-level `@Tst("TST-MAP-076.1..4")` annotations (`verify_requirement_governance.py` exit `0`), `OfflineMapThemeManagerTest` `9/9` (all 6 built-in presets Light & Dark via real `RenderThemeHandler`, `.zip` relative SVG extraction & `ExternalRenderTheme` parsing, Zip-Slip, streaming aggregate ratio-bomb guard below `maxZipExtractedBytes`, UTF-16LE/BE BOM & BOM-less XXE + `doc.doctype == null` guard, case-insensitive `.XML`/`.ZIP` suffix stripping, legacy pref migration, cache-evicting hot-swap), `OfflineMapPreferencesAndStorageTest` `7/7`, `OfflineMapLayerSwitcherUiTest` `6/6`, `OfflineMapsScreenUiTest` `15/15`, `TranslationParityTest` `12/12`, `0` Kotlin warnings, `0` Detekt findings, + 5 live `emulator-5554` Light/Dark/`de` screenshots inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.37` | 2026-12-03 | Lane 1 Author (`ATT-9905`, `--as agent1`) | `ATT-9905` | Added & verified (`[Verified]`) `TST-MAP-079` (`TST-MAP-079.1`..`TST-MAP-079.5`) for `ATT-9905`: method-level `@Tst("TST-MAP-079.1..5")` annotations, `WorkoutPhotoMapLayerTest` (`7/7`), `WorkoutPhotoMapUiTest` (`4/4` incl. inline exclusion & German stress locale), `WorkoutMapLayerPreferencesTest` (`9/9`), `FullScreenWorkoutMapUiTest` (`6/6`), `MapMemoryTrimHelperTest` (`3/3`), `WorkoutPhotoUiContractTest` (`8/8`), `TranslationParityTest` (`12/12`), `ThemeColorCentralizationAuditTest` (`6/6`) — `55/55 PASS`, `0` Kotlin warnings on modified files, `:app:detekt` `0` findings, + 8 live `emulator-5554` screenshots (`en` + `de`) inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.38` | 2026-12-03 | Lane 1 Author (`ATT-9905`, `--as agent1`) | `ATT-9905` | Healed Stage 6 Bounce 1/5 on `TST-MAP-079`: removed stale `if (value == null)` short-circuit on `isDark`/density `cacheKey` change and recycled intermediate marker bitmaps via `resolveOrRenderPhotoMarkerDescriptor`, offloaded `deleteWorkoutPhoto` to `Dispatchers.IO` in `TrackOnMapScreen` & `WorkoutDetailTabbedContent`, added theme/density re-render & bitmap recycle test (`WorkoutPhotoMapLayerTest` `8/8`, `WorkoutPhotoMapUiTest` `4/4`, `56/56 PASS` across 8 targeted suites matching JUnit XML 1:1, `:app:detekt` `0` findings). |
| `1.0.39` | 2026-12-04 | Lane 1 Author (`ATT-10033`, `--as agent1`) | `ATT-10033` | Extended & verified (`[Verified]`) `TST-MAP-076` (`TST-MAP-076.5`) and `TST-MAP-078` (`TST-MAP-078.6`) for `ATT-10033`: added `OfflineMapPeriodMutedThemeTest` (`5/5` covering real `RenderThemeHandler` `AssetsRenderTheme` & `StreamRenderTheme` parsing of `period_muted_light.xml` / `period_muted_dark.xml`, cartographic muting & zero waterbody/POI/building/contour clutter, disjoint theme keys, bit-56 `packTileKey` & `DecodedPreviewTileKey.isMuted` isolation, dual-slot `OfflineMapTileProviderManager` hot-swap/close/trim coordination, and concurrent `PeriodSummaryCard` vs `KnownLocationsListContent` Compose rendering), updated `PeriodAndKnownLocationOfflineOsmPreviewTest` (`6/6`), `142/142 PASS` across 17 targeted suites, `:app:detekt` `0` findings, `0` Kotlin warnings on touched files, + 4 live `emulator-5554` Light/Dark Period & Outdoor Workout comparison screenshots inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.40` | 2026-12-04 | Lane 1 Author (`ATT-10033`, `--as agent1`) | `ATT-10033` | Healed Stage 6 Bounce 1/5 on `TST-MAP-076.5`: aligned `@Tst("TST-MAP-076.5")` annotations in `OfflineMapPeriodMutedThemeTest`, wired `computeMutedCacheBytes` directly into production `MapsforgeOfflineTileProvider.resolveTileConfig(..., isMutedTheme)` with `ShadowActivityManager` low-RAM (`4 MiB`) vs standard (`8 MiB`) tests, fixed `runWithClosedHandles` unconditional muted-slot reload with non-null `renderTheme` and slot-safe `isDark: Boolean? = null` defaults (`OfflineMapTileProviderManager`), and re-verified `142/142 PASS` across 17 suites + `:app:detekt` `0` findings. |
| `1.0.41` | 2026-12-04 | Lane 2 Author (`ATT-10040`, `--as agent1`) | `ATT-10040` | Extended & verified (`[Verified]`) `TST-MAP-077` (`TST-MAP-077.1`, `TST-MAP-077.2`, incl. Stage 6 Bounce 1/5 healing): added deterministic `Erz_44_Aschberg - Kraslice` shared z14 border-tile tests (`PARTIALLY_COVERED` recommending `eu_czech_republic`), both-installed (`FULLY_COVERED`), custom SAF `.map` preservation (`FULLY_COVERED`), strictly directional `isParentCountryPackOf` (`eu_germany` vs sub-regions), headerless corrupt map `validMaps` exclusion, `map.fileName` memo-key invalidation, domestic vs foreign Central European border-town coverage tests (Seiffen, Oybin, Jonsdorf, Reitzenhain, Berchtesgaden, Bayerisch Eisenstein, Neu-Ulm, Bad Säckingen, Rheinfelden DE/CH, Hranice CZ, Braunau AT, Schärding AT), and exact pairwise segment-segment + vertex/midpoint zero-overlap polygon contract (`51/51 PASS` across 3 targeted suites: `OfflineRouteCoverageCheckerTest` `25/25`, `OfflineMapHeaderParserAndCatalogTest` `16/16`, `OfflineMapTileIndexReaderTest` `10/10`; `detekt_diff` `0` findings; `verify_requirement_governance.py` exit `0`). |
| `1.0.42` | 2026-12-04 | Lane 2 Author (`ATT-10048`, `--as agent1`) | `ATT-10048` | Updated & verified (`[Verified]`) `TST-MAP-075` and `TST-MAP-076` for `ATT-10048`: aligned `OfflineMapsScreenUiTest`, `OfflineMapLayerSwitcherUiTest`, `OfflineMapThemeManagerTest`, `OfflineMapPreferencesAndStorageTest`, `OfflineMapRepositoryAndWorkerTest`, and `OfflineMapPeriodMutedThemeTest` with the PO Decision removing manual `.map` and `.zip`/`.xml` theme import controls & `OfflineMapRenderTheme.CUSTOM`, asserting safe legacy `"CUSTOM" -> CYCLING_GRAVEL` migration, absence of import buttons/overflow menu/`CUSTOM` dropdown option, 9-locale `TranslationParityTest`, `DeadCodeEliminationContractTest`, and live `emulator-5554` `de`/`en` screenshot inspection via `read_file`. |
| `1.0.43` | 2026-12-04 | Lane 2 Author (`ATT-10046`, `--as agent1`) | `ATT-10046` | Added `[Planned]` `TST-MAP-080` (`TST-MAP-080.1`..`TST-MAP-080.5`) specifying verification suite for `REQ-MAP-080` (`HgtDemReaderTest`, `OfflineDemStorageTest`, `AttFusedDemResolverTest`, `GpxRouteImporterElevationTest`, `OfflineMapsScreenUiTest`, `OfflineMapRepositoryAndWorkerTest`, `TranslationParityTest`, governance contracts, and live `emulator-5554` visual verification). |
| `1.0.44` | 2026-12-04 | Lane 2 Author (`ATT-10046`, `--as agent1`) | `ATT-10046` | Promoted `TST-MAP-080` (`TST-MAP-080.1`..`TST-MAP-080.5`) to `[Verified]` with method-level `@Tst` coverage: `HgtDemReaderTest` (`5/5`), `OfflineDemStorageTest` (`5/5`, incl. SRTM3 -> SRTM1 atomic overwrite), `AttFusedDemResolverTest` (`11/11`), `GpxRouteImporterElevationTest` (`10/10`, 2D GPX + 2D TCX + hybrid fallback), `OfflineMapsScreenUiTest` (`18/18` via `createComposeRule()`, incl. `> 5` tile collapse/expand & `de` stress locale), `TranslationParityTest` (`12/12`), `ArchitectureConformanceContractTest` (`14/14`), `DetailedDesignParityContractTest` (`3/3`), `AndroidViewModelReflectionContractTest` (`2/2`) — `454/454 PASS` across 53 targeted suites, `:app:detekt` `0` findings, `0` Kotlin warnings on touched files, + live `emulator-5554` `en` Light & `de` Dark screenshots inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.45` | 2026-12-04 | Lane 2 Author (`ATT-10046`, `--as agent1`) | `ATT-10046` | Healed Stage 6 Bounce 1/5 on `TST-MAP-080.2`/`TST-MAP-080.5`: added `importZipStream_abortsZipBombWithoutDrainingAndEnforcesScannedEntryCap` & `deleteTileAndDeleteAll_clearsLowercaseAndCaseVariantDuplicatesOnCaseSensitiveStorage` (`OfflineDemStorageTest` `7/7`), added `availableStorageBytes` refresh & `try/finally` import spinner guard (`OfflineMapsViewModel`), rebased onto `sprint/2026-12-04_02_Spät` (`docs/architecture.md` `v1.0.88`), and re-verified targeted unit/Compose/contract suites + `:app:detekt` (`0` findings) + `auto_gate.py` (`PASS`). |
| `1.0.46` | 2026-12-05 | Lane 1 Author (`ATT-10045`, `--as agent1`) | `ATT-10045` | Extended & verified (`[Verified]`) `TST-MAP-075`, `TST-MAP-076`, and `TST-MAP-077` for `ATT-10045`: added `OfflineMapZipExtractorTest` (`6/6` covering Freizeitkarte `.map.zip` extraction, HTTP `206` ZIP resume, Zip-Slip/zip-bomb/corrupt-archive/low-space guards, stop-vs-cancel, and in-place legacy v5 -> v4 upgrade), extended `OfflineMapHeaderParserAndCatalogTest` (`17/17`), `OfflineMapDirectoryBrowserTest` (`8/8`), `OfflineMapThemeManagerTest` (`4/4` dual `k="ele"`/`k="name"` contour labels + `RenderThemeHandler`), `OfflineMapsScreenUiTest` (`19/19` CC-BY-3.0 attribution + `Höhenlinien` indicator), `OfflineMapTileIndexReaderTest` (`11/11` v4 contour tile coverage), `OfflineMapRepositoryAndWorkerTest` (`23/23`), `OfflineMapPartialDownloadStoreTest` (`4/4`), `OfflineRouteCoverageCheckerTest` (`25/25`), `TranslationParityTest` (`12/12`), and `ArchitectureConformanceContractTest` (`14/14`) — `143/143 PASS`, `0` Kotlin warnings on modified files, + 4 live `emulator-5554` screenshots (`de` Light + `en` Dark + live `Andorra` `5,178,454`-byte Freizeitkarte `.map.zip` download & extraction) inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.47` | 2026-12-05 | Lane 1 Author (`ATT-10047`, `--as agent1`) | `ATT-10047` | Added `[Planned]` `TST-MAP-081` (`TST-MAP-081.1`..`TST-MAP-081.5`) specifying verification suite for `REQ-MAP-081` (`OfflineHillshadingTest`, `OfflineMapThemeManagerTest`, `OfflineMapsScreenUiTest`, `OfflineMapLayerSwitcherUiTest`, `OfflineMapPreferencesAndStorageTest`, `TranslationParityTest`, and live `emulator-5554` visual verification). |
| `1.0.48` | 2026-12-05 | Lane 1 Author (`ATT-10047`, `--as agent1`) | `ATT-10047` | Promoted `TST-MAP-081` (`TST-MAP-081.1`..`TST-MAP-081.5`) to `[Verified]` with method-level `@Tst` coverage: `OfflineHillshadingTest` (`3/3`), `MapsforgeOfflineTileProviderTest` (`16/16`), `OfflineMapThemeManagerTest` (`5/5`), `OfflineMapLayerSwitcherUiTest` (`7/7`), `OfflineMapsScreenUiTest` (`20/20`), `OfflineMapPreferencesAndStorageTest` (`7/7`), `OfflineMapPeriodMutedThemeTest` (`5/5`), `TranslationParityTest` (`12/12`), `ArchitectureConformanceContractTest` (`14/14`) — `89/89 PASS`, `:app:detekt` `0` findings, `0` Kotlin warnings on touched files, + 3 live `emulator-5554` screenshots (`de` Light DEM, `en` Dark DEM with `N48E009.hgt`, `en` Dark Map Layers) inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.49` | 2026-12-05 | Lane 2 Author (`ATT-10043`, `--as agent1`) | `ATT-10043` | Updated & verified (`[Verified]`) `TST-MAP-076` (`TST-MAP-076.3`) for `ATT-10043`: verified 5 hairline `HorizontalDivider`s, `selected` semantics + subtle tonal row highlight on active style option, and honest `HIKING_TRAIL` subtitle across all 9 locales (`OfflineMapLayerSwitcherUiTest` `7/7`, `OfflineMapsScreenUiTest` `21/21`, `TranslationParityTest` `12/12` — `40/40 PASS`, `0` new Kotlin warnings) + 3 live `emulator-5554` screenshots (`de` Light, `de` Dark, `en` Light) archived in `docs/engineering/test_evidence/tickets/ATT-10043/screenshots/` and inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.50` | 2026-12-05 | Lane 2 Author (`ATT-10053`, `--as agent1`) | `ATT-10053` | Added `[Planned]` `TST-MAP-082` (`TST-MAP-082.1`..`TST-MAP-082.6`) specifying verification suite for `REQ-MAP-082` (`SportTypeRealSqliteMigrationTest`, `SportTypeDatabaseUpgradeTest`, `SqliteSchemaParityContractTest`, `DatabaseSchemaRegistryParityContractTest`, `BackupMigrationCycleTest`, `OfflineMapSportThemeResolutionTest`, `OfflineMapPreferencesAndStorageTest`, `LiveSportTypeDetectorTest`, `TrackingMapStateFlowBuilderTest`, `MapsforgeOfflineTileProviderTest`, `OfflineMapPeriodMutedThemeTest`, `OfflineMapSessionStyleSwitcherUiTest`, `OfflineMapLayerSwitcherUiTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, `TryWithResourcesCursorAuditTest`, and live `emulator-5554` verification). |
| `1.0.51` | 2026-12-05 | Lane 2 Author (`ATT-10053`, `--as agent1`) | `ATT-10053` | Promoted `TST-MAP-082` (`TST-MAP-082.1`..`TST-MAP-082.6`) to `[Verified]` with method-level `@Tst("TST-MAP-082.1..6")` coverage: `SportTypeRealSqliteMigrationTest` (`10/10`, incl. localized `de`/`ja` v4->v5 & minimal v1 fixture), `SportTypeDatabaseUpgradeTest` (`11/11`), `OfflineMapSportThemeResolutionTest` (`5/5`, incl. Frame-0 `Rule 82` `isThemeReady` guard), `LiveSportTypeDetectorTest` (`5/5`), `MapsforgeOfflineTileProviderTest` (`18/18`, incl. `packTileKey` bit isolation & `stateLock.read` atomicity), `OfflineMapSessionStyleSwitcherUiTest` (`3/3`, incl. `de`/`pl` `360.dp @ 1.3x`), `OfflineMapLayerSwitcherUiTest` (`7/7`), `OfflineMapPeriodMutedThemeTest` (`5/5`), `OfflineHillshadingTest` (`3/3`), `TranslationParityTest` (`12/12`), `SqliteSchemaParityContractTest` (`6/6`), `DatabaseSchemaRegistryParityContractTest` (`2/2`), `TryWithResourcesCursorAuditTest` (`5/5`), `ArchitectureConformanceContractTest` (`14/14`) — `106/106 PASS`, `:app:detekt` `0` findings, `0` new Kotlin/Java compiler warnings, and 3 live `emulator-5554` screenshots (`en` Light collapsed/expanded + `de` Dark AMOLED) + real German `SportType.db` v4->v5 upgrade verified (`CRASH_COUNT=0`). |
| `1.0.53` | 2026-12-05 | Lane 1 Author (`ATT-10047`, `--as agent1`) | `ATT-10047` | Addressed PO Rejection (2026-12-05) and promoted `TST-MAP-081` (`TST-MAP-081.1`..`TST-MAP-081.6`) to `[Verified]` with method-level `@Tst` coverage: `OfflineDemDownloaderTest` (`6/6`), `OfflineHillshadingTest` (`3/3`), `OfflineMapsScreenUiTest` (`23/23`, incl. 1-tap download CTA/progress/cancel/error/complete states & `de`/`pl`/`en` `360.dp @ 1.3x`), `OfflineMapLayerSwitcherUiTest` (`7/7`), `OfflineMapPreferencesAndStorageTest` (`7/7`), `OfflineMapRepositoryAndWorkerTest` (`23/23`), `OfflineDemStorageTest` (`7/7`), `HgtDemReaderTest` (`5/5`), `TranslationParityTest` (`12/12`), `ArchitectureConformanceContractTest` (`14/14`) — `107/107 PASS`, `:app:detekt` `0` findings, `0` Kotlin warnings on touched files, + 3 live `emulator-5554` screenshots (`de` Light 1-tap CTA, `en` Dark 1-tap CTA, `en` Dark active download + Snackbar + cancel) inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.54` | 2026-12-05 | Lane 1 Author (`ATT-10120`, `--as agent1`) | `ATT-10120` | Extended & verified (`[Verified]`) `TST-MAP-077` (`TST-MAP-077.1`, `TST-MAP-077.2`) for `ATT-10120`: added `att10120_erz50BadBrambachKapellenbergLoopWithSachsenOnly_returnsFullyCovered` and `att10120_southernVogtlandCzechBorderLandmarks_stillVetoedOnSharedTiles` in `OfflineRouteCoverageCheckerTest` (`27/27 PASS`), plus 16 additional DE-CZ southern Vogtland / Deutschneudorf / Seifhennersdorf / Czech border-landmark assertions in `OfflineMapHeaderParserAndCatalogTest` (`17/17 PASS`, zero polygon overlap proof intact) — `223/223 PASS` across all `ui.map.offline.*` suites, `0` compiler warnings in touched files, + live `emulator-5554` smoke verification (`CRASH_LOG_LEN=0`). |
| `1.0.55` | 2026-12-05 | Lane 3 Author (`ATT-10121`, `--as agent1`) | `ATT-10121` | Extended & verified (`[Verified]`) `TST-MAP-076` (`TST-MAP-076.1`) for `ATT-10121`: added DOM-based `contourBearingThemes_toneDownContourStrokesAndGateSparseElevationLabels` in `OfflineMapThemeManagerTest` (`6/6 PASS`) alongside `OfflineMapPeriodMutedThemeTest` (`5/5 PASS`), verifying translucent `#AARRGGBB` `scale="none"` contour strokes, restrained widths, higher `zoom-min` tiers, and zoom-rule-gated non-bold dual `ele`/`name` `<pathText>` labels (`repeat-gap >= 240/280`, `repeat-start >= 55/65`, `priority < 0`) across all 4 bundled themes + 4 production-scale 512px `Freizeitkarte_AND.map` BEFORE vs AFTER comparison PNGs archived in `docs/engineering/test_evidence/tickets/ATT-10121/screenshots/` and inspected via `read_file`. |
| `1.0.56` | 2026-12-06 | Lane 3 Author (`ATT-10122`, `--as agent1`) | `ATT-10122` | Extended & verified (`[Verified]`) `TST-MAP-076` (`TST-MAP-076.1`) for `ATT-10122`: added `trailAndTrackThemes_coverFreizeitkarteAndOsmTagsWithCrispNonBloatingDashes` (XML DOM audit) and `mapsforgeRenderTheme_matchesFreizeitkarteAndOsmTrailsWithBoundedStrokeWidthAtHighZoom` (real Mapsforge `0.25.0` `RenderTheme.matchLinearWay(...)` at `zoom = 16`) in `OfflineMapThemeManagerTest` (`8/8 PASS`) alongside `OfflineMapPeriodMutedThemeTest` (`5/5 PASS`, `13/13` total) + 4 real Android Skia 512px `Freizeitkarte_AND.map` z15/z16 BEFORE vs AFTER comparison PNGs archived in `docs/engineering/test_evidence/tickets/ATT-10122/screenshots/` and visually verified via `read_file`. |
| `1.0.57` | 2026-12-06 | Lane 1 Author (`ATT-10168`, `--as agent1`) | `ATT-10168` | Updated `TST-MAP-075.5` and `TST-MAP-081.6` (`[Planned]`) for non-FGS `WorkManager` download verification (omitting `FOREGROUND_SERVICE_DATA_SYNC`/`setForeground()` while verifying direct `NotificationManagerCompat` progress updates & guaranteed `finally` cancellation). |
| `1.0.58` | 2026-12-07 | Lane 2 Author (`ATT-10169`, `--as agent1`) | `ATT-10169` | Updated & verified (`[Verified]`) `TST-MAP-077` (`TST-MAP-077.1`, `TST-MAP-077.2`) for Mapsforge 16-bit `z16` `wayTileBitmask` 4×4 sub-tile coverage, forest/powerline bleed-over rejection vs. `0xffdf` interior clearing tolerance, and removal of hand-drawn border polygon vetoes in `OfflineRouteCoverageChecker` (`233/233` `ui.map.offline.*` tests PASS + live `emulator-5554` verification). |
| `1.0.59` | 2026-12-07 | Lane 2 Author (`ATT-10166`, `--as agent1`) | `ATT-10166` | Refined & verified (`[Verified]`) `TST-MAP-080` (`TST-MAP-080.2`, `TST-MAP-080.5`) and `TST-MAP-081` (`TST-MAP-081.4`..`TST-MAP-081.6`): verified unconditional `.map`-coupled DEM auto-download (`OfflineDemDownloaderTest` `12/12`), shared-border-safe `.hgt` GC (`OfflineMapRepositoryAndWorkerTest` `24/24`, `OfflineDemStorageTest` `8/8`), relocated **3D Hillshading** toggle + compact inline active/retry UI + storage breakdown + SRTM1 attribution + absent manual DEM plumbing (`OfflineMapsScreenUiTest` `21/21`), and 9-locale parity (`TranslationParityTest` `12/12`) — `266/266 PASS` across 26 suites, `:app:detekt` `0` findings, + 4 live `emulator-5554` `en`/`de` scrolled screenshots inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.60` | 2026-12-08 | Lane 2 Author (`ATT-10170`, `--as agent1`) | `ATT-10170` | Extended & verified (`[Verified]`) `TST-MAP-076` (`TST-MAP-076.1`) for `ATT-10170`: extended DOM audit `contourBearingThemes_toneDownContourStrokesAndGateSparseElevationLabels` (`curve="cubic"`, `stroke-linejoin="round"`, nested `k="contour_ext" v="~"` guard on `contour=elevation`, plus `minimal_course_*` major contour cubic/round check) and added `mapsforgeRenderTheme_rendersContoursOnceWithCubicCurveAndNoDoubleDraw` verifying real Mapsforge `0.25.0` `RenderTheme.matchLinearWay(...)` single-stroke `Curve.CUBIC` & single-label behavior across Freizeitkarte/OAM/generic contour ways in `OfflineMapThemeManagerTest` (`9/9 PASS`; `238/238 PASS` across all 22 `ui.map.offline.*` suites) + native Skia Mapsforge BEFORE/AFTER comparison PNGs (`att10170_staircase_500m_before_after.png`, `att10170_freizeitkarte_hillside_light_before_after.png`, `att10170_freizeitkarte_hillside_dark_before_after.png`) and live `emulator-5554` verification inspected via `read_file`. |
| `1.0.61` | 2026-12-11 | Lane 3 Author (`ATT-10429`, `--as agent1`) | `ATT-10429` | Added `[Planned]` `TST-MAP-083` (`TST-MAP-083.1`..`TST-MAP-083.5`) specifying verification suite for `REQ-MAP-083` (`PathPreviewRouteVisibilityTest`, `OfflineOsmPreviewCanvasComposeTest`, `PeriodAndKnownLocationOfflineOsmPreviewTest`, `ClusterThumbnailPathPreviewDelegationTest`, `WorkoutLapsIconContractTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, Light/Dark/AMOLED Robolectric + live `emulator-5554` screenshots). |
| `1.0.62` | 2026-12-11 | Lane 3 Author (`ATT-10429`, `--as agent1`) | `ATT-10429` | Promoted `TST-MAP-083` (`TST-MAP-083.1`..`TST-MAP-083.5`) to `[Verified]` with method-level `@Tst` coverage (`92/92 PASS` across 15 targeted unit/Robolectric Compose/localization/theme suites incl. `PathPreviewRouteVisibilityTest` `6/6`, `OfflineOsmPreviewCanvasComposeTest` `10/10`, `PeriodAndKnownLocationOfflineOsmPreviewTest` `6/6`, `ClusterThumbnailPathPreviewDelegationTest` `4/4`, `WorkoutLapsIconContractTest` `5/5`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`; `:app:detekt` `0` findings; Robolectric Light/Dark/AMOLED gallery + 3 live `emulator-5554` real `monaco.map` screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.63` | 2026-12-12 | Lane 3 Author (`ATT-10054`, `--as agent1`) | `ATT-10054` | Added `[Planned]` `TST-MAP-084` (`TST-MAP-084.1`..`TST-MAP-084.5`) specifying verification suite for `REQ-MAP-084` (`OfflineMapSportStylesConfigUiTest`, `EditSportTypeDialogComposeTest`, `EditSportTypeDialogContractTest`, `OfflineMapsScreenUiTest`, `OfflineMapLayerSwitcherUiTest`, `TranslationParityTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`, and live `emulator-5554` `en`/`de` visual verification). |
| `1.0.64` | 2026-12-12 | Lane 3 Author (`ATT-10054`, `--as agent1`) | `ATT-10054` | Promoted `TST-MAP-084` (`TST-MAP-084.1`..`TST-MAP-084.5`) to `[Verified]` with method-level `@Tst` coverage (`127/127 PASS` across 15 suites: `OfflineMapSportStylesConfigUiTest` `4/4`, `OfflineMapsScreenUiTest` `21/21`, `OfflineMapLayerSwitcherUiTest` `7/7`, `OfflineMapSportThemeResolutionTest` `5/5`, `OfflineMapRepositoryAndWorkerTest` `24/24`, `OfflineMapDirectoryBrowserTest` `8/8`, `EditSportTypeDialogComposeTest` `4/4`, `EditSportTypeDialogContractTest` `1/1`, `SportTypeViewModelEncapsulationTest` `2/2`, `SportTypeViewModelRefreshTest` `2/2`, `SportTypeViewModelRetiredTest` `3/3`, `SportTypeRealSqliteMigrationTest` `13/13`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`, `ArchitectureConformanceContractTest` `15/15`; live `emulator-5554` `en` Light & `de` Dark screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.65` | 2026-12-12 | Lane 3 Author (`ATT-10055`, `--as agent1`) | `ATT-10055` | Added `[Planned]` `TST-MAP-085` (`TST-MAP-085.1`..`TST-MAP-085.4`) specifying verification suite for `REQ-MAP-085` (`OfflineOsmPreviewSportThemeTest`, `OfflineOsmPreviewProjectionAndCacheTest`, `OfflineOsmPreviewCanvasComposeTest`, `MapMemoryTrimHelperTest`, `PeriodAndKnownLocationOfflineOsmPreviewTest`, `OfflineMapSportThemeResolutionTest`, `MapsforgeOfflineTileProviderTest`, and live `emulator-5554` preview verification). |
| `1.0.66` | 2026-12-12 | Lane 3 Author (`ATT-10055`, `--as agent1`) | `ATT-10055` | Promoted `TST-MAP-085` (`TST-MAP-085.1`..`TST-MAP-085.4`) to `[Verified]` with method-level `@Tst` coverage (`66/66 PASS` across 10 suites: `OfflineOsmPreviewSportThemeTest` `4/4`, `OfflineOsmPreviewProjectionAndCacheTest` `7/7`, `OfflineOsmPreviewCanvasComposeTest` `10/10`, `MapsforgeOfflineTileProviderTest` `18/18`, `OfflineMapSportThemeResolutionTest` `5/5`, `PeriodAndKnownLocationOfflineOsmPreviewTest` `6/6`, `MapMemoryTrimHelperTest` `3/3`, `PathPreviewMapOfflineInvariantTest` `1/1`, `PathPreviewMapBoundsTest` `10/10`, `WorkoutSummaryMapMemoizationTest` `2/2`; 3 live `emulator-5554` real `monaco.map` mixed-sport Light & Dark screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.67` | 2026-12-12 | Lane 3 Author (`ATT-10457`, `--as agent1`) | `ATT-10457` | Extended & verified (`[Verified]`) `TST-MAP-083` (`TST-MAP-083.1`, `TST-MAP-083.5`) for `ATT-10457`: added `knownLocationsScreen_offlineOsmThumbnail_appliesMutedTilesAcrossLightDarkAndAmoled` (`@Tst("TST-MAP-083.1", "TST-MAP-083.5", "TST-MAP-078.7")`) in `PeriodAndKnownLocationOfflineOsmPreviewTest` (`7/7 PASS`) and updated muted standard-provider assertion in `OfflineMapPeriodMutedThemeTest` (`5/5 PASS`) — `56/56 PASS` across 7 targeted suites (`PathPreviewRouteVisibilityTest` `6/6`, `OfflineOsmPreviewCanvasComposeTest` `10/10`, `KnownLocationCardComposeUiTest` `4/4`, `KnownLocationCardLayoutTest` `10/10`, `KnownLocationsScreenTest` `14/14`) + `de` Light/Dark/AMOLED BEFORE vs AFTER visual gallery inspected via `read_file` (`Rule 8.5`). |
| `1.0.68` | 2026-12-16 | Lane 1 Author (`ATT-10223`, `--as agent1`) | `ATT-10223` | Updated `TST-MAP-030` (`TST-MAP-030.1`..`TST-MAP-030.4`, `[Planned]`) and `TST-MAP-028` (`TST-MAP-028.3`, `[Planned]`) with `- **Code**:` pointers and deterministic unit test specifications covering windowed projection, scaled `0.6 × threshold` hysteresis, safe distance clamping, multi-collector concurrency & `CoroutineExceptionHandler`, cue-ID transition alerts, `AudioManager.STREAM_MUSIC` + thread-safe `ToneGenerator` lifecycle, and `TurnCueDetector` `0f`/`NaN` + antimeridian wrapping. |
| `1.0.69` | 2026-12-16 | Lane 1 Author (`ATT-10223`, `--as agent1`) | `ATT-10223` | Promoted `TST-MAP-030` (`TST-MAP-030.1`..`TST-MAP-030.4`) and `TST-MAP-028` (`TST-MAP-028.3`) to `[Verified]` with method-level `@Tst` coverage across `TurnByTurnNavigationEngineTest`, `TurnAlertTriggersTest`, `NavigationAudioAlertManagerTest`, `TurnCueDetectorTest`, and `WaypointDistanceCalculatorTest`, backed by `docs/engineering/test_evidence/tickets/ATT-10223/` (`auto_gate.py --tier tier-a` PASS). |
| `1.0.70` | 2026-12-16 | Lane 2 Author (`ATT-10225`, `--as agent1`) | `ATT-10225` | Added `[Planned]` `TST-MAP-086` (`TST-MAP-086.1`–`TST-MAP-086.4`) verifying `REQ-MAP-086` across `ReturnNavigationRepositoryTest`, `ReturnCorridorSnapperTest`, `ForkNavigationRepositoryTest`, `ElevationAwareEtaCalculatorTest`, `ReturnNavigationHudContractTest`, `MetricFormatterContractTest`, `ExceptionHandlingHygieneTest`, and `TranslationParityTest`. |
| `1.0.71` | 2026-12-16 | Lane 2 Author (`ATT-10225`, `--as agent1`) | `ATT-10225` | Promoted `TST-MAP-086` (`TST-MAP-086.1`–`TST-MAP-086.4`) to `[Verified]` with method-level `@Tst` coverage (`86/86 PASS` across 9 targeted unit/contract/localization suites). |
| `1.0.72` | 2026-12-16 | Lane 3 Author (`ATT-10232`, `--as agent1`) | `ATT-10232` | Added `[Planned]` `TST-MAP-087` (`TST-MAP-087.1`–`TST-MAP-087.6`) verifying `REQ-MAP-087` across all 6 KW50 `ui/map/offline/` defect clusters (`G-01`–`G-06`) and `ArchitectureConformanceContractTest`. |
| `1.0.73` | 2026-12-16 | Lane 3 Author (`ATT-10232`, `--as agent1`) | `ATT-10232` | Promoted `TST-MAP-087` (`TST-MAP-087.1`–`TST-MAP-087.6`) to `[Verified]` with method-level `@Tst` coverage (`160/160 PASS` across 12 targeted unit/contract suites). |
| `1.0.74` | 2026-12-16 | Lane 3 Author (`ATT-10250`, `--as agent1`) | `ATT-10250` | Added `[Planned]` `TST-CLM-012` (`TST-CLM-012.1`–`TST-CLM-012.6`) verifying `REQ-CLM-012` across `WorkoutClimbIngestionCoordinatorTest`, `LiveClimbsRepositoryTest`, `LiveClimbsBoundedOverviewTest`, `ClimbsDatabaseManagerTest`, `WorkoutClimbIngestionTest`, `WorkoutHistoricalClimbBackfillTest`, `CoroutineSafetyAndCancellationTest`, and `ArchitectureConformanceContractTest`. |
| `1.0.75` | 2026-12-16 | Lane 3 Author (`ATT-10250`, `--as agent1`) | `ATT-10250` | Promoted `TST-CLM-012` (`TST-CLM-012.1`–`TST-CLM-012.6`) to `[Verified]` with method-level `@Tst` coverage (`90/90 PASS` across 9 targeted unit/contract suites). |
| `1.0.76` | 2026-12-25 | Lane 3 Author (`ATT-10231`, `--as agent1`) | `ATT-10231` | Added `[Planned]` `TST-GEO-004` (`TST-GEO-004.1`–`TST-GEO-004.4`) verifying KW50 Finding `G-10` route matching optimization/correctness, layer decoupling, `PowerPhysiologyCalculator` monolith/Detekt ratchet, `CropCoordinator` tests, `§5.4`/`@Tst` hygiene, and Kover `critical_packages`. |
| `1.0.77` | 2026-12-25 | Lane 2 Escalation Author (`ATT-10231`, `--as agent1`) | `ATT-10231` | Promoted `TST-GEO-004` (`TST-GEO-004.1`–`TST-GEO-004.4`) to `[Verified]` with method-level `@Tst` coverage (`748/748` Android PASS across `80` suites, `:app:detekt` `0` issues with `-263` baseline burn-down `7,790 -> 7,527`, `:app:compileOpensourceDebugKotlin` PASS, `34/34` ticket Python tests / `676/676` across `10` suites in `auto_gate.py` PASS, and live `emulator-5554` smoke PASS). |
| `1.0.78` | 2026-12-25 | Lane 2 Author (`ATT-10251`, `--as agent1`) | `ATT-10251` | Added `[Planned]` `TST-GEO-005` (`TST-GEO-005.1`–`TST-GEO-005.4`) specifying verification for KW50 Findings `G-13`..`G-16` (`ATT-10184`): climb math hardening, `GeoMath` degree-to-meter migration, `GradeFormatter`, `§2.5` encapsulation, Detekt/PMD ratchets, `@Tst`/`§5.4`/reflection cleanup, and Kover `critical_packages`. |
| `1.0.79` | 2026-12-25 | Lane 2 Author (`ATT-10251`, `--as agent1`) | `ATT-10251` | Promoted `TST-GEO-005` (`TST-GEO-005.1`–`TST-GEO-005.4`) to `[Verified]` with method-level `@Tst` coverage (`251/251 PASS` across `35` targeted Android unit/UI/contract suites, `35/35 PASS` Python tests, `check_static_analysis_baselines.py --require-pmd` PASS, and Light/Dark DE climb title screenshot `ATT-10251_climb_titles_light_dark.png`). |
| `1.0.80` | 2026-12-26 | Lane 2 Author (`ATT-10273`, `--as agent1`) | `ATT-10273` | Added `[Planned]` `TST-MAP-088` (`TST-MAP-088.1`–`TST-MAP-088.4`) specifying verification suite for `REQ-MAP-088` (`ATT-10175` Findings `G-01`–`G-02`): off-Main matching/sorting/auto-detection, reactive `StarredSegmentsScreen` routes flow, `TurnPromptBanner` cue re-arming, blank-screen-free hoisted `BackHandler`s, `GpxImportViewModel`/`RoutesViewModel` coroutine/error/batch-select-all hardening, keyed `EditRouteScreen`, reactive Strava connection state, and 9-locale parity. |
| `1.0.81` | 2026-12-26 | Lane 2 Author (`ATT-10273`, `--as agent1`) | `ATT-10273` | Promoted `TST-MAP-088` (`TST-MAP-088.1`–`TST-MAP-088.4`) to `[Verified]` with method-level `@Tst` coverage (`248/248 PASS` across `48` targeted suites: `RouteAndSegmentHardeningUiTest`, `RoutesDatabaseManagerBatchSelectionTest`, `GpxImportViewModelTest`, `RoutesViewModelTest`, `RoutesViewModelFilterTest`, `RouteSelectorViewModelTest`, `SegmentListViewModelTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, `ExceptionHandlingHygieneTest`) and live `emulator-5554` verification (`ATT-10273_routes_list.png`, `ATT-10273_starred_segments.png`, `CRASH_LOG_LINES=0`). |
| `1.0.82` | 2026-12-27 | Lane 3 Author (`ATT-10949`, `--as agent1`) | `ATT-10949` | Added `[Planned]` `TST-MAP-089` (`TST-MAP-089.1`–`TST-MAP-089.3`) specifying verification suite for `REQ-MAP-089` (`ATT-10949`): single repository-level reload observer across multiple mounted banners, `< 1,000` LoC monolith decomposition & offline Detekt burn-down, and direct behavioral Compose tests for `OfflineDemSection` and `OfflineMapsCatalogComponents`. |
| `1.0.83` | 2026-12-27 | Lane 3 Author (`ATT-10949`, `--as agent1`) | `ATT-10949` | Promoted `TST-MAP-089` (`TST-MAP-089.1`–`TST-MAP-089.3`) to `[Verified]` with method-level `@Tst` coverage (`OfflineRouteCoverageUiTest`, `OfflineDemSectionUiTest`, `OfflineMapsCatalogComponentsUiTest`, plus all existing `ui.map.offline.*` suites and `ArchitectureConformanceContractTest`; `:app:detekt` `0` issues at `6,591` ceiling; `test_check_static_analysis_baselines.py` `9/9 PASS`; live `emulator-5554` visual audit `CRASH_COUNT=0`). |
| `1.0.84` | 2026-12-28 | Lane 1 Author (`ATT-10990`, `--as agent1`) | `ATT-10990` | Amended `TST-MAP-076` (`[Planned]`, added `TST-MAP-076.6`) specifying unit simulation of Android `libcore` `setXIncludeAware` `UnsupportedOperationException` plus real-ART `XmlParserLibcoreCompatAndroidTest` verification on `emulator-5554`. |
| `1.0.85` | 2026-12-28 | Lane 1 Author (`ATT-10990`, `--as agent1`) | `ATT-10990` | Promoted `TST-MAP-076` (`TST-MAP-076.6`) to `[Verified]` with method-level `@Tst("TST-MAP-076.6")` coverage (`OfflineMapThemeManagerTest.validateThemeXml_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection` + real-ART `XmlParserLibcoreCompatAndroidTest.offlineMapThemeManager_validatesBundledThemesOnRealAndroidLibcore` on `emulator-5554`, `32/32` JVM + `2/2` ART PASS, `0` crash logcat, bundle `docs/engineering/test_evidence/tickets/ATT-10990/`). |
| `1.0.86` | 2026-12-31 | Lane 3 Author (`ATT-11066`, `--as agent1`) | `ATT-11066` | Extended & verified (`[Verified]`) `TST-MAP-074` (`TST-MAP-074.3`, `TST-MAP-074.5`) for `ATT-11066`: `ATrainingTrackerMapOfflineModeTest` (`7/7 PASS` incl. `resolveMapCoverageTarget`, Alpe d'Huez out-of-coverage fallback vs covered Offline OSM, dynamic border pan, and `0` recompositions across `100` pan frames), `SecondaryInteractiveMapsOfflineOsmTest` (`7/7 PASS` incl. `resolveDynamicOfflineCoverage`), `MapMemoryChurnAndZoomIsolationTest` (`4/4`), `StaticTestHygieneContractTest` (`7/7`), and all `26` `ui.map.offline.*` suites (`301/301 PASS` across `30` suites), `:app:detekt` (`0` findings), and live `emulator-5554` Monaco in-coverage Offline OSM (`ATT-11066_in_coverage_osm.png`) vs Alpe d'Huez out-of-coverage Google Maps fallback (`ATT-11066_out_of_coverage_google_fallback.png`) screenshots inspected via `read_file` (`0` app crashes). |
