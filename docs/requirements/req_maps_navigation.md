# Living Requirements: Maps, Polylines & Navigation

**Document ID**: `DOC-REQ-MAPS`  
**Version**: 1.0.66  
**Status**: Reviewed  
**Approver**: Pending PO Sign-Off  
**Last-Approved-Baseline**: 2026-KW49 @ 01b17236  
**Working-Tip-State**: Reviewed (delta since 01b17236)  

**Domain**: `maps_navigation`  
**Prefixes**: `GEO`, `MAP`, `NAV`, `ROU`  
**Scope**: Map rendering, polylines, navigation overlays, GPX track follow-me, and routing.  
**Total Requirements**: 91

---

### REQ-MAP-001: Interactive workout tracks with "Roughness" [Implemented]
- **Tests**: `TST-REG-001`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: On-Device Manual
- **Implementation**: `ATrainingTrackerMap.kt`
- **Rationale**: Smooth map interaction for long activities.
- **Description**: Interactive workout tracks with "Roughness".

### REQ-MAP-002: Training heatmaps (Cyan -> Indigo gradient) [Implemented]
- **Tests**: `TST-MAN-001`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: On-Device Manual
- **Implementation**: `ATrainingTrackerMap.kt`
- **Rationale**: Visualize training density professionally.
- **Description**: Training heatmaps (Cyan -> Indigo gradient).

### REQ-MAP-003: Low-pass filtered map camera bearing [Implemented]
- **Tests**: `TST-REG-001`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ATrainingTrackerMap.kt`
- **Rationale**: Reduce rotation jitter from noisy GPS.
- **Description**: Low-pass filtered map camera bearing.

### REQ-MAP-004: Zoom depending on speed [Verified]
- **Tests**: `TST-MAP-044`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ATrainingTrackerMap.kt`
- **Rationale**: Wider context at speed, detail when slow.
- **Description**: Zoom depending on speed.

### REQ-MAP-005: Strava Segments and Routes as map overlays [Implemented]
- **Tests**: `TST-REG-002`
- **System Requirement(s)**: `SYSREQ-TRK-009`, `SYSREQ-DEX-003`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Review
- **Implementation**: `MapFragmentWithTrack.kt`
- **Rationale**: Integrate community data directly on map.
- **Description**: Strava Segments and Routes as map overlays.

### REQ-MAP-006: Declarative Map DSL with modular layers [Implemented]
- **Tests**: `TST-STR-005`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ATrainingTrackerMap.kt`, `MapLayers.kt`
- **Rationale**: Standardize map rendering and behavior across screens.
- **Description**: Declarative Map DSL with modular layers.

### REQ-MAP-007: Lazy coordinate projection for path rendering [Verified]
- **Tests**: `TST-UNT-010`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapModels.kt`
- **Rationale**: Optimize performance for long tracks and multiple layers.
- **Description**: Lazy coordinate projection for path rendering.

### REQ-MAP-008: Global Path Context [Implemented]
- **Tests**: `TST-REG-005`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Review
- **Implementation**: `MapDetailLayout.kt`, `*OnMapScreen.kt`
- **Rationale**: In any detail map view, show all loaded Segments and Routes in the background. Use tiered alpha levels: same sport type = muted (0.3), different sport type = highly muted (0.1).
- **Description**: Global Path Context.

### REQ-MAP-009: Reactive Map Layer Redraw [Implemented]
- **Tests**: `TST-UI-045`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Review
- **Implementation**: `ATrainingTrackerMap.kt`, `MapContentScope.kt`
- **Rationale**: The map SHALL immediately redraw and re-style polylines (Route, Segment, Track) when their underlying selection or visibility state changes in the UI.
- **Description**: Reactive Map Layer Redraw.

### REQ-MAP-010: Toggleable Grade Legend [Verified]
- **Tests**: `TST-UI-051`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Review
- **Implementation**: `ElevationProfile.kt`
- **Rationale**: The Elevation Profile SHALL provide a toggleable legend that explains the grade color mapping (e.g., < 2%, 2-5%, etc.) via a dedicated info icon.
- **Description**: Toggleable Grade Legend.

### REQ-MAP-055: Climb Detection Performance, Route/TCX Import Fidelity & Power Calibration [Verified]
- **Tests**: `TST-MAP-070`
- **System Requirement(s)**: `SYSREQ-TRK-008`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ClimbDetector.kt`, `GpxRouteImporter.kt`, `TcxTrackpointParser.kt`, `TrackpointModels.kt`, `PowerPhysiologyCalculator.kt`, `WorkoutRepository.kt`, `ZoneDistributionCalculator.kt`
- **Rationale**: The system SHALL optimize climb detection performance, apply GPX elevation gain hysteresis and batch resilience, support decimal tags and indoor trackpoints in TCX ingestion, provide interval-aware Normalized Power, and accurately record coasting in Power Zone 1 (ATT-4033, Parent Epic ATT-2565, Status: Verified, refining `REQ-MAP-027`, `REQ-MAP-025`, `REQ-EXP-001`, and `REQ-UI-370`):
1. *Climb Detection Performance & Steep Embedded Ascent Scanning (`ClimbDetector.kt`, `REQ-MAP-055.1`)*:
• In `ClimbDetector.detectClimbs`, candidate search SHALL advance the scanning index past non-viable bumps via `maxOf(i + 1, peakIdx)`, achieving near-linear $O(N)$ execution on large routes ($N \ge 10,000$ points) and eliminating $O(N^2)$ candidate rescanning loops.
• The detector SHALL evaluate local gradient thresholds along the ascent profile to detect and isolate steep climb sections embedded in long gentle ascents prior to distance summit dilution.
• Climb scoring ($\text{Score} = \text{length (m)} \times \text{gradient (\%)}$) and category thresholds (`HC`, `CAT_1`..`CAT_4`) defined in `REQ-MAP-027` SHALL remain strictly preserved.
2. *GPX Elevation Gain Hysteresis & DEM Batch Fault Resilience (`GpxRouteImporter.kt`, `REQ-MAP-055.2`)*:
• In `GpxRouteImporter.calculateElevationGain`, the system SHALL implement an elevation delta hysteresis threshold ($\ge 2.0\text{ m}$), accumulating vertical gain only after elevation changes exceed the hysteresis floor, preventing GPS/DEM high-frequency jitter from inflating total route ascent.
• In `GpxRouteImporter` DEM batch enrichment (`fetchElevationsForBatches`), when an individual batch query fails, times out, or encounters a non-fatal API error, the importer SHALL log a warning and continue processing subsequent batches rather than terminating the entire enrichment loop with `break`.
3. *TCX Decimal Numeric Rounding & Position-less Trackpoint Ingestion (`TcxTrackpointParser.kt`, `TrackpointModels.kt`, `REQ-MAP-055.3`)*:
• In `TcxTrackpointParser`, `<Watts>` and `<Cadence>` XML values SHALL be parsed using floating-point string conversion and rounded to nearest integer (`toDoubleOrNull()?.roundToInt()`), preventing `toIntOrNull()` from dropping decimal telemetry.
• `RawTrackpoint` SHALL declare nullable `lat` and `lng` properties (`Double? = null`). Trackpoints lacking `<Position>` tags SHALL be retained during workout TCX ingestion (`TcxWorkoutParser`), preserving heart rate, power, and cadence telemetry for indoor workouts, while `TcxCourseParser` SHALL filter out position-less points for route polyline projection.
4. *Interval-Aware Normalized Power Rolling Window & Dead Code Elimination (`PowerPhysiologyCalculator.kt`, `REQ-MAP-055.4`)*:
• In `PowerPhysiologyCalculator.calculateNormalizedPower`, the 30-second Coggan rolling window size SHALL be calculated dynamically based on the sampling interval: `maxOf(1, (30.0 / sampleIntervalSec).roundToInt())` with default `sampleIntervalSec = 1.0`, ensuring accurate 30-second rolling averages for non-1Hz power streams.
• In `PowerPhysiologyCalculator.calculateWorkKj`, the redundant `if (activeTimeSeconds > 0)` dead-code branch on lines 843–849 SHALL be cleanly excised.
5. *Power Zone 1 Coasting Inclusion & Non-Power Null Guard (`WorkoutRepository.kt`, `ZoneDistributionCalculator.kt`, `REQ-MAP-055.5`)*:
• In `WorkoutRepository.getPowerZoneDistribution` and `ZoneDistributionCalculator.calculateDistribution`, power samples with value `0 W` (coasting) SHALL be included in Power Zone 1 (Active Recovery) if and only if positive power samples exist (`samples.any { it.value > 0 }`).
• If all power samples are zero or power telemetry is absent/null, the distribution calculation SHALL return `null`, strictly preserving parity with `PowerZoneDistributionCalculatorTest` and preventing phantom Zone 1 cards on non-power workouts.
6. *Preservation of System Invariants (`REQ-MAP-055.6`)*:
• Zero alterations to database schemas (`Climbs.db`, `Routes.db`, `WorkoutSummaries.db`).
• Clean-room full test suite pass rate under `./gradlew testDebugUnitTest` SHALL remain 100%.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-MAP-055` under Parent Epic `ATT-2565` (*Climbs: Detection, Live ClimbPro & Elevation Pacing*), refining `REQ-MAP-027` (*ClimbPro Detection*), `REQ-MAP-025` (*DEM Elevation Enrichment*), `REQ-EXP-001` (*TCX Interoperability*), and `REQ-UI-370` (*Coggan Power Zones*). Targets `ClimbDetector.kt`, `GpxRouteImporter.kt`, `TcxTrackpointParser.kt`, `TrackpointModels.kt`, `PowerPhysiologyCalculator.kt`, `WorkoutRepository.kt`, and `ZoneDistributionCalculator.kt`.
2. *Historical Origin & Commit Trace*: Independent whole-app code review of `feature/ATT-3921` (`0234bfc0`, Oct 2026), tracked in `ATT-4033`. Traces to `ClimbDetector.kt` ($O(N^2)$ candidate re-scan introduced in `ATT-1281`, commit `19177a5b`), `GpxRouteImporter.kt` (raw delta sum and DEM batch break in `ATT-1502`, commit `3a65239e`), `TcxTrackpointParser.kt` (integer-only watts/cadence and non-null position guard in `ATT-58`, commit `2b5f7e41`), `PowerPhysiologyCalculator.kt` (hardcoded 30 samples window in `ATT-3184`, commit `25828a66`), and `ZoneDistributionCalculator.kt` (`pwr > 0` coasting drop in `ATT-3188`, commit `889fcebf`).
3. *Root Reason for Existing Formulation*: Candidate rejection in `ClimbDetector` advanced by single increments (`i++`) to avoid skipping overlapping peaks; GPX elevation gain summed raw deltas without anticipating GPS/DEM jitter; TCX parser assumed all trackpoints contain GPS positions and integer strings; Normalized Power assumed fixed 1 Hz (1s) sampling; Zone distribution filtered positive power (`pwr > 0`) to prevent non-power workouts from emitting empty Zone 1 cards without accounting for legitimate 0 W coasting during cycling.
4. *Preservation of Core Invariants*: Climb categorization scoring (`dist * avgGrade`) and HC..Cat 4 thresholds (`REQ-MAP-027`) remain strictly unchanged; route polyline projection in `TcxCourseParser` continues to require valid coordinates; zero-power sessions return `null` without phantom Zone 1 cards (`PowerZoneDistributionCalculatorTest` parity); default 1.0s sample interval retains exact bit-parity with existing NP/TSS suites; and 100% full clean-room unit test pass rate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a 10,000-point route or gentle ascent containing an embedded steep climb,
• *When* `detectClimbs` executes,
• *Then* peak index advances in $O(N)$ without $O(N^2)$ rescanning, and local steep sections are detected while preserving `REQ-MAP-027` scoring thresholds.
• *Given* noisy elevation trackpoints oscillating within $< 2.0\text{ m}$,
• *When* `calculateElevationGain` executes,
• *Then* elevation changes $< 2.0\text{ m}$ are filtered by hysteresis, and if a DEM batch fails, enrichment logs a warning and continues subsequent batches without aborting.
• *Given* TCX trackpoints with decimal `<Watts>250.6</Watts>` or missing `<Position>`,
• *When* parsed,
• *Then* watts and cadence are rounded to nearest integer via `toDoubleOrNull()?.roundToInt()`, and position-less trackpoints are preserved for indoor workouts while filtered for route polyline projection.
• *Given* a power stream sampled at interval $\Delta t \ne 1.0\text{ s}$,
• *When* `calculateNormalizedPower` executes,
• *Then* the rolling window evaluates $\max(1, \text{round}(30.0 / \Delta t))$ samples, and work-kJ dead code is removed.
• *Given* a workout with recorded positive power samples containing 0 W coasting,
• *When* `getPowerZoneDistribution` executes,
• *Then* 0 W samples are categorized into Power Zone 1 (Active Recovery); if all samples are zero or power data is absent, `null` is returned.

**Invariants**: Zero database schema changes, strict preservation of `REQ-MAP-027` climb scoring thresholds, coordinate validation in route importer, and 100% clean-room unit test suite pass rate.

### REQ-MAP-015: High-Fidelity Period Tracks [Implemented]
- **Tests**: `TST-UI-058`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Review
- **Implementation**: `PeriodsViewModel.kt`, `InteractivePeriodMap.kt`
- **Rationale**: The `PeriodMapScreen` SHALL display originally sampled (fine-granular) location tracks instead of thinned overviews to provide professional analytical depth.
- **Description**: High-Fidelity Period Tracks.

### REQ-MAP-017: Adaptive Heatmap Performance [Verified]
- **Tests**: `TST-PERF-001`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `MapUtils.kt`, `PeriodMapUtils.kt`
- **Rationale**: The system SHALL adapt heatmap point density based on the temporal scale (Period Type) to prevent memory exhaustion (OOM). Coarser resolutions (e.g., 50m+) SHALL be used for large periods (Month/Year) where sub-meter precision is not visible on a summary map.

### REQ-MAP-011: Multi-Track Selection (Workout Details) [Verified]
- **Tests**: `TST-UI-055`, `TST-PER-052`
- **System Requirement(s)**: Derived (SW-only) — Post-workout multi-track UI inspection and track comparison.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapModels.kt`, `WorkoutRepository.kt`, `TrackOnMapScreen.kt`, `PeriodMapScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClustersScreen.kt`
- **Rationale**: The Workout Details map SHALL support displaying multiple recorded location tracks (`GPS`, `Google Fused`, `ATT Fused`) alongside the primary `"Tracked"` (`BEST`) path to allow for technical sensor-fusion quality comparison (`ATT-8080`, retiring obsolete `Network` excised in `ATT-5492` / `REQ-SEN-027.2`). Single-workout detail bottom sheets (`PeriodMapScreen`, `WorkoutClusterHeatmapScreen`) SHALL also expose `showTechnicalTracks = true`, while multi-workout overview maps (Workout Summary list cards and Period/Cluster overview canvases) SHALL NOT display technical tracks to preserve visual simplicity.
- **Description**: `TrackType` (`MapModels.kt`) SHALL define `BEST`, `GPS`, `FUSED`, and `ATT_FUSED` (resolving `LATITUDE_att_fused` / `LONGITUDE_att_fused` and fallback `ATT` column names) and remove `TrackType.NETWORK`. `GPS` and `FUSED` SHALL resolve both legacy/qualified columns (`"LATITUDE (GPS)"`, `"LATITUDE (Google Fused)"`, `"LATITUDE_gps"`, `"LATITUDE_google_fused"`) and localized `DevicesDatabaseManager` names (e.g., `"LATITUDE (Phone GPS (Satellite))"` / `"LATITUDE (Smartphone GPS (Satellit))"` / `"LATITUDE (Google Location (Fused))"`).
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-MAP-011` (`Multi-Track Selection`), `REQ-SEN-027.2` (`ATT-5492`), targeting `MapModels.kt`, `WorkoutRepository.kt`, `TrackOnMapScreen.kt`, `PeriodMapScreen.kt`, and `WorkoutClusterHeatmapScreen.kt`.
  2. *Historical Origin & Commit Trace*: `REQ-MAP-011` predated `ATT-5492` (`DevicesDatabaseManager` v10 excision of `SPEED_AND_LOCATION_NETWORK`) and `ATT-7751` (`SpeedAndLocationDevice_ATTFused`).
  3. *Root Reason for Existing Formulation*: Early Android builds offered `GPS`, `FUSED`, and `NETWORK` providers before `NETWORK` was retired and `ATT_FUSED` was introduced, and bottom-sheet Workout Details omitted `showTechnicalTracks = true`.
  4. *Preservation of Core Invariants*: Primary `TrackType.BEST` remains default enabled; multi-workout summary/overview maps remain uncluttered; `safeEnumValueOfOrNull<TrackType>` ignores stale `"NETWORK"` entries in DataStore `enabled_track_types`.

### REQ-MAP-012: Track Selection Menu [Verified]
- **Tests**: `TST-UI-055`, `TST-PER-052`
- **System Requirement(s)**: Derived (SW-only) — Software map UI track selection menu presentation.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `TrackOnMapScreen.kt`, `MapModels.kt`, `res/values*/strings.xml`
- **Rationale**: The Workout Details map SHALL provide a floating `Layers` action button that opens a `DropdownMenu` to individually toggle the visibility of `Tracked` (`BEST`), `GPS`, `Google Fused`, and `ATT Fused` tracks (`ATT-8080`, retiring obsolete `Network` per `ATT-5492`). The selection menu SHALL include a color swatch and localized label (`9` locales) for each track provider, disabling unavailable providers.
- **Description**: `TrackOnMapScreen` SHALL render `TrackType.entries` (`BEST`, `GPS`, `FUSED`, `ATT_FUSED`) inside the `Icons.Default.Layers` menu across all single-workout detail hosts (`WorkoutSummariesListFragment`, `WorkoutSummariesTabbedScreen`, `WorkoutClustersScreen`, `PeriodMapScreen`, `WorkoutClusterHeatmapScreen`) using localized `track_type_att_fused` and removing `track_type_network` across all 9 locales.
- **Requirement Archaeology & Chesterton's Fence Audit**:
  1. *Original Requirement ID & Target*: `REQ-MAP-012` (`Track Selection Menu`), targeting `TrackOnMapScreen.kt` and `values*/strings.xml`.
  2. *Historical Origin & Commit Trace*: Paired with `REQ-MAP-011` and `ATT-5492` (`SPEED_AND_LOCATION_NETWORK` excision).
  3. *Root Reason for Existing Formulation*: Menu previously listed `Network` because `TrackType.NETWORK` existed prior to `ATT-5492`.
  4. *Preservation of Core Invariants*: Existing `Icons.Default.Layers` circular surface, checkbox + color swatch row layout, and `enabledTrackTypes` persistence (`REQ-MAP-013`) remain intact with 100% 9-locale parity (`ATT-5400`).

### REQ-MAP-013: Persistent Map Selection [Verified]
- **Tests**: `TST-UI-056`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackOnMapAftermathViewModel.kt`, `MyPreferenceManager.kt`
- **Rationale**: The Workout Details map SHALL persist the user's technical track visibility preferences across sessions to streamline repetitive data quality audits.
- **Description**: Persistent Map Selection.

### REQ-MAP-014: Period FAB Hierarchy [Implemented]
- **Tests**: `TST-UI-057`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Review
- **Implementation**: `PeriodMapScreen.kt`
- **Rationale**: The `PeriodMapScreen` SHALL position the Sharing FAB at the top of the overlay stack to prioritize community engagement features.
- **Description**: Period FAB Hierarchy.

### REQ-MAP-016: Heatmap DSL Support [Implemented]
- **Tests**: `TST-MAP-010`
- **System Requirement(s)**: Derived (SW-only) — Software map heatmap rendering DSL.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapContentScope.kt`, `MapUtils.kt`
- **Rationale**: The Map DSL SHALL support the declarative definition of Heatmap layers using standardized sequential gradients (Cyan -> Blue -> Indigo). The styling SHALL be zoom-adaptive. As the user zooms in, individual workout traces SHALL become fully opaque (Alpha 1.0) while the heatmap background weight recedes to a subtle density shadow. Member marker pins SHALL be culled at city-scale to prevent visual clutter and OOM crashes.

### REQ-MAP-018: Detailed Map View Heatmap Visibility [Implemented]
- **Tests**: `TST-MAP-020`
- **System Requirement(s)**: Derived (SW-only) — Software detailed map view heatmap layer visibility toggle.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Review
- **Implementation**: `MapContentScope.kt`, `MapUtils.kt`, `PeriodMapUtils.kt`, `WorkoutClusterHeatmapScreen.kt`
- **Rationale**: The system SHALL render density heatmaps across all map views (including detailed Workout Cluster maps and Period Detail maps) at all zoom levels (zoom 1 to 18). Heatmap point weighting and intensity scaling SHALL ensure point density remains clearly visible without vanishing at high zoom levels. **Invariants**: The heatmap overlay MUST NOT obscure map terrain or road labels and MUST NOT exceed the `maxPoints` memory budget.

### REQ-MAP-019: Authoritative Sensor Extrema Spatial Positioning [Verified]
- **Tests**: `TST-MAP-021`
- **System Requirement(s)**: Derived (SW-only) — Post-workout extrema spatial marker placement on detail map.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `LiveWorkoutSession.java`, `WorkoutSamplesDatabaseManager.java`
- **Rationale**: The system SHALL bind sensor extrema (including minimum altitude `ExtremaType.MIN`, maximum altitude `ExtremaType.MAX`, and maximum speed) strictly to authoritative sensor telemetry (`getBestSensorData`), preventing secondary or noisy fallback sensors from polluting session peak values and spatial coordinates. If tracking commences before spatial fix (`currentPos == null`), the system SHALL anchor initial extrema to the first acquired valid GPS coordinate when the initial reading matches the baseline. Furthermore, legacy database queries for extrema positions SHALL filter out records lacking valid coordinates (`LATITUDE IS NOT NULL AND LONGITUDE IS NOT NULL`).

### REQ-MAP-020: Authoritative Workout Max Line Distance (Apex) Calculation & Self-Anchored Displacement Integrity [Verified]
- **Tests**: `TST-MAP-022`
- **System Requirement(s)**: Derived (SW-only) — Software workout max-line-distance apex geometry for route clustering.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`, `LiveWorkoutSession.java`, `TrackerService.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutDataMapper.kt`
- **Rationale**: The system SHALL ensure that a recorded workout's Maximum Line Distance (Apex) value and coordinate (`maxDisplacementLatLng`) accurately and authoritatively reflect the geographical point along the workout's recorded track that has the maximum geodesic displacement from the workout's start point (`startLatLng`) (amended by `REQ-DAT-033` in ATT-4003: apex self-healing writes decoupled from batch cursor iterations). `SpeedAndLocationDevice` SHALL instantiate `mLineDistanceSensor` as an instantaneous scalar gauge `MySensor<Double>` rather than an accumulator (`MyDoubleAccumulatorSensor`), preventing accumulator reset operations from corrupting displacement with negative offsets. During live workout recording, `LiveWorkoutSession` / `TrackerService` SHALL anchor line distance calculations directly to the workout's authoritative start coordinate (`startLatLng`), computing displacement dynamically rather than relying on unanchored or pre-tracking hardware sensor state. Upon workout completion, `TrackerService.finalizeLiveSession()` SHALL deterministically compute the authoritative maximum line distance and apex coordinate by evaluating the geodesic displacement of all recorded track points relative to `startPos`, persisting the result in `WorkoutSummariesDatabaseManager`. The system SHALL provide self-healing recalculation for existing workouts with missing, zero, or geometrically invalid apex coordinates by deriving the apex from the stored `mapPolyline` and `startLatLng`. **Invariants**: Existing raw samples database schema and non-target sensor extrema (Altitude, Speed, HR, Power) MUST NOT be altered.

### REQ-MAP-021: Dark Mode Map Styling for Live Route Tracking, Navigation, Cockpit, and Secondary Map Views [Verified]
- **Tests**: `TST-MAP-023`
- **System Requirement(s)**: Derived (SW-only) — Dark mode visual styling theme for map views.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `DarkMapStyle.kt`, `ATrainingTrackerMap.kt`, `PathPreviewMap.kt`, `EditKnownLocationDialog.kt`, `WorkoutClusterComponents.kt`, `ManualClusterScreen.kt`, `PeriodSummaryCard.kt`, `LapEditBottomSheet.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: The system SHALL provide an AMOLED-optimized dark vector tile style for `ATrainingTrackerMap` and all secondary map views across the application (route previews, cluster heatmaps, lap editors, and dialog mini-maps), eliminating white tile loading flashes and glare in dark mode (ATT-1266, ATT-1479, ATT-1553):
1. *Universal Dynamic Map Style Resolution (`DarkMapStyle.kt`)*:
• `DarkMapStyle` SHALL expose `resolveMapProperties(isDark: Boolean, context: Context, isMyLocationEnabled: Boolean = false, lightMapType: MapType = MapType.TERRAIN): MapProperties`.
• When `isDark == true`, the factory SHALL return `MapProperties(mapType = MapType.NORMAL, mapStyleOptions = DarkMapStyle.getMapStyleOptions(context), isMyLocationEnabled = isMyLocationEnabled)`.
• When `isDark == false`, the factory SHALL return `MapProperties(mapType = lightMapType, mapStyleOptions = null, isMyLocationEnabled = isMyLocationEnabled)`.
• All secondary map composables (`PathPreviewMap.kt`, `EditKnownLocationDialog.kt`, `WorkoutClusterComponents.kt`, `ManualClusterScreen.kt`, `PeriodSummaryCard.kt`, `LapEditBottomSheet.kt`, `ImportBackupTabsScreen.kt`, `ATrainingTrackerMap.kt`) SHALL adopt this dynamic resolution.
2. *Double-Layer Anti-Flash Background & Surface Mask Protection*:
• All map containers and `GoogleMap` composables SHALL enforce `Modifier.background(if (isDark) Color(0xFF121212) else Color.White)` (or surface color token).
• All list preview map composables and preview containers (`PeriodSummaryCard.kt`, `PathPreviewMap.kt`, `WorkoutClusterComponents.kt`, `ManualClusterScreen.kt`, `LapEditBottomSheet.kt`, `EditKnownLocationDialog.kt`) SHALL render an active Anti-Flash Surface Mask (`DarkMapAntiFlashOverlay`) on top of the `GoogleMap` composable in dark mode that remains completely opaque until `onMapLoaded` fires, eliminating transient unstyled light tile flashes during view mounting and list scrolling (ATT-1553).
3. *AMOLED Dark Vector Tile Specification (`res/raw/map_style_dark.json`)*:
• The dark map styling SHALL define base geometry `#121212` or darker, water `#0A1118`, road hierarchy `#212121` to `#383838`, text labels `#9E9E9E`, and POI icons hidden.
4. *High-Contrast Live Track Polyline Adaptability*:
• In `MapLayers.kt`, `LiveTrackLayer` SHALL render the active session track in cyan (`#00E5FF`) in dark mode, and `Color.Blue` in light mode.
5. *Preserved System Invariants*:
• Standard light mode behavior (`MapType.TERRAIN`, null style options) SHALL strictly be preserved.
• Singleton caching in `DarkMapStyle` (<10 KB RAM, <3ms parse) and graceful fallback to unstyled `MapType.NORMAL` on parse errors SHALL be preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-MAP-021` targeting `ATrainingTrackerMap.kt`, `DarkMapStyle.kt`, `PeriodSummaryCard.kt`, `PathPreviewMap.kt`, `WorkoutClusterComponents.kt`.
2. *Historical Origin & Commit Trace*: Commit `5d8a0c23` (ATT-1266, 2026-09-12), commit `ceaf4070` (ATT-1479, 2026-09-28), and ATT-1553 (2026-09-28).
3. *Root Reason for Existing Formulation*: ATT-1479 introduced `DarkMapStyle.resolveMapProperties` and double-layer background protection behind the map. Physical testing on Google Pixel 10 revealed that native `MapView` surfaces render unstyled light base tiles in front of the Compose background before asynchronous style dispatch completes.
4. *Preservation of Core Invariants*: Refining `REQ-MAP-021` to mandate an active anti-flash surface mask placed on top of `GoogleMap` until `onMapLoaded` fires eliminates transient white flashes with mathematical certainty while preserving the light mode baseline (`MapType.TERRAIN`, null style options), singleton style caching (<10 KB RAM, <3ms parse), and custom route polyline colors.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the app running in Dark Mode (or AMOLED mode),
• *When* viewing route previews in `PathPreviewMap`, cluster cards in `WorkoutClusterComponents`, or dialog mini-maps in `EditKnownLocationDialog`,
• *Then* the map SHALL render with `MapType.NORMAL` and custom dark vector tile styling (`R.raw.map_style_dark`).
• *Given* the app running in Dark Mode,
• *When* any map composable mounts, loads tiles asynchronously, or pans into uncached boundaries,
• *Then* the underlying container background SHALL render `#121212` (zero white flashes).
• *Given* the app running in Dark Mode,
• *When* opening or scrolling list views containing maps (`PeriodSummaryCard`, `PathPreviewMap`, `WorkoutClusterComponents`),
• *Then* the map container SHALL display an opaque dark surface mask (`#121212`) covering the map until `onMapLoaded` fires, preventing any visible white frame or unstyled light tiles from appearing.
• *Given* the app running in Light Mode,
• *When* viewing any map composable,
• *Then* the map SHALL render with `MapType.TERRAIN` and null style options, preserving topographic shading.

**Invariants**: Light mode appearance, singleton caching in `DarkMapStyle`, custom route polyline colors, and 100% full-suite unit test pass rate MUST NOT be broken.

### REQ-MAP-022: Google Maps CameraUpdateFactory Initialization Resilience and Lifecycle Guarding in Import Route Preview [Verified]
- **Tests**: `TST-MAP-024`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`
- **Rationale**: The system SHALL guard all camera animation and update calls against premature execution before the Google Maps native renderer and layout view are fully initialized, while guaranteeing that the camera actively re-aligns, centers, and fits bounds for every sequential cluster candidate presented in the import naming queue (ATT-1579, ATT-2022):
1. *Map Lifecycle Synchronization (`ClusterNamingDialog` in `ImportBackupTabsScreen.kt`)*:
• In `ClusterNamingDialog`, the system SHALL track map readiness via `var isMapLoaded by remember { mutableStateOf(false) }`, strictly retaining readiness across sequential queue items once the map is loaded.
• The `GoogleMap` composable SHALL register `onMapLoaded = { isMapLoaded = true }`.
2. *Guarded Camera Update Execution & Sequential Queue Re-Framing*:
• The camera animation effect SHALL bind to explicit keys `LaunchedEffect(state, bounds, isMapLoaded)`.
• The system SHALL only invoke `cameraPositionState.animate(CameraUpdateFactory.newLatLngBounds(bounds, 50))` when `isMapLoaded == true && bounds != null`.
• The camera update execution SHALL be enclosed in a defensive `try-catch` block catching `Exception` (`NullPointerException`, `IllegalStateException`).
• *Explicit Fallback*: If `CameraUpdateFactory.newLatLngBounds` throws an exception, the system SHALL catch the exception without crashing and fall back to static camera centering: `cameraPositionState.position = CameraPosition.fromLatLngZoom(bounds.center, 12f)`.
3. *Comprehensive Envelope Calculation (Track & Markers)*:
• In `ClusterNamingDialog`, `bounds` calculation SHALL encompass all decoded polyline coordinates AND include `state.start`, `state.end`, and `state.apex` (when non-null), ensuring route marker icons are never clipped outside the visible viewport.
4. *Initial Baseline Framing*:
• `rememberCameraPositionState` SHALL initialize with `position = CameraPosition.fromLatLngZoom(bounds?.center ?: LatLng(0.0, 0.0), 12f)`, guaranteeing non-crashing baseline framing prior to map load.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-MAP-022` targeting `ImportBackupTabsScreen.kt`, fulfilling Epic `ATT-111` / `ATT-235` (Target Release: `V4.9.38`).
2. *Historical Origin & Commit Trace*: Commit `5c5d353dc808` (ATT-294), commit `e99cf4c34ebc` (ATT-304/305/306), and commit `2aab3ef6` (ATT-1579, Sprint 2026-40.4).
3. *Root Reason for Existing Formulation*: ATT-1579 introduced `isMapLoaded` to prevent cold start NPEs before `CameraUpdateFactory` initialized. However, `isMapLoaded` was erroneously keyed to `remember(state)`. In Jetpack Compose, progressing through queued clusters recomposes `ClusterNamingDialog` without unmounting the map view. Because the native `onMapLoaded` callback only fires once on initial layout, resetting `isMapLoaded` to `false` caused it to stay `false` permanently, preventing camera bounds re-alignment for subsequent clusters.
4. *Preservation of Core Invariants*: Retaining `isMapLoaded` across recompositions (`remember { mutableStateOf(false) }`), keying `LaunchedEffect(state, bounds, isMapLoaded)`, and including start/end/apex markers in the bounds envelope guarantees smooth camera re-framing for every queued item while strictly preserving the cold-start crash prevention from ATT-1579.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete navigating to the Import/Backup preview tab immediately upon cold start when `CameraUpdateFactory` is not yet initialized by Google Play Services,
• *When* `ClusterNamingDialog` is composed,
• *Then* the application SHALL NOT throw `NullPointerException`, and camera animation SHALL be deferred until `isMapLoaded` becomes `true`.
• *Given* an active `ClusterNamingDialog` where the map completes loading,
• *When* `isMapLoaded` transitions to `true` and `bounds` is non-null,
• *Then* the camera SHALL smoothly animate to frame the track bounds with 50dp padding.
• *Given* an import session with multiple cluster candidates in the queue ($N \ge 2$),
• *When* the athlete assigns or dismisses cluster 1 and the dialog advances to cluster 2,
• *Then* `isMapLoaded` SHALL remain `true`, and the camera SHALL immediately re-align, center, and animate to fit the new bounds of cluster 2 with 50dp padding.
• *Given* a cluster candidate with polyline track points, start pin, end pin, and apex pin,
• *When* `bounds` is calculated,
• *Then* the bounds envelope SHALL encompass all decoded polyline points as well as `state.start`, `state.end`, and `state.apex`.
• *Given* a transient timing anomaly where `CameraUpdateFactory.newLatLngBounds` throws an `IllegalStateException` or `NullPointerException`,
• *When* the exception is caught,
• *Then* the dialog SHALL NOT crash, and camera position SHALL fall back to `CameraPosition.fromLatLngZoom(bounds.center, 12f)`.

**Invariants**: Track polyline geometry, marker positioning, cluster scoring engine, queue sequencing, and cold-start crash prevention MUST NOT be broken.

### REQ-MAP-023: Prominent High-Contrast Rendering for Actively Navigated Routes Preserving Multi-Layer X-Ray Segment Synergy [Verified]
- **Tests**: `TST-MAP-025`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapModels.kt`, `MapLayers.kt`, `RoutesRepository.kt`, `Color.kt`
- **Rationale**: The system SHALL visually differentiate actively followed/navigated routes from passive background routes on the tracking and detail maps, rendering active routes with prominent thickness, vibrant high-contrast color, and directional chevrons while strictly preserving the multi-layer X-Ray polyline synergy with Strava Live Segments (ATT-1841):
1. *Active Navigation State in MapRoute & RoutesRepository*:
• `MapRoute` SHALL include property `isActiveNavigation: Boolean = false`.
• `RoutesRepository` SHALL expose `val activeNavigatedRouteId: StateFlow<Long?>` and provide `fun setActiveNavigatedRoute(routeId: Long?)`, establishing a reactive single source of truth for active route navigation.
2. *High-Contrast Visual Hierarchy & Prominence Tokens*:
• *Color*: When `isActiveNavigation == true`, `MapRoute.color` SHALL resolve to `TTColor.RouteActiveNavigation` (Electric Emerald `Color(0xFF00E676)`). When `isSelected == true && !isActiveNavigation`, `color` SHALL resolve to `TTColor.RouteSelected` (`Color(0xFF228B22)` ForestGreen). When unselected, it SHALL resolve to `TTColor.RouteUnselected`.
• *Width*: When `isActiveNavigation == true`, `MapRoute.width` SHALL resolve to `MapVisualization.ROUTE_ACTIVE_NAVIGATION_WIDTH` (16f). When `isSelected == true`, it SHALL resolve to `MapVisualization.ROUTE_WIDTH` (10f). When unselected, it SHALL resolve to `MapVisualization.ROUTE_UNSELECTED_WIDTH` (6f).
3. *Preservation of Multi-Layer X-Ray Polyline Synergy (`XRayPolyline`)*:
• The Z-index hierarchy SHALL strictly enforce:
- Active Route Solid Base: `MapVisualization.ROUTE_ACTIVE_BASE_Z_INDEX` (25.0f).
- Passive Route Solid Base: `MapVisualization.ROUTE_BASE_Z_INDEX` (20.0f).
- Strava Segments: `MapVisualization.SEGMENT_Z_INDEX` (30.0f).
- Passive Route Dashed Overlay: `MapVisualization.ROUTE_OVERLAY_Z_INDEX` (40.0f).
- Active Route Dashed Overlay: `MapVisualization.ROUTE_ACTIVE_OVERLAY_Z_INDEX` (45.0f).
• This invariant guarantees that Strava segments running along the active route render above the solid green base ($30\text{f} > 25\text{f}$) and remain visible through the dash gaps of the active overlay ($45\text{f}$ dashed), preventing polyline masking.
4. *Directional Chevrons (Forward Travel Arrows)*:
• In `MapLayers.kt`, when `path is MapRoute && path.isActiveNavigation && currentZoom > 13f`, the system SHALL render periodic forward-pointing directional chevrons along the polyline using cached `directionIcons`, rotating markers to match polyline segment bearing.
5. *Passive Route Subordination*:
• Passive routes marked visible on the map SHALL retain their 10f width and muted green styling, preventing visual clutter when displayed alongside the active route.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-MAP-023` targeting `MapModels.kt`, `MapLayers.kt`, `RoutesRepository.kt`, `Color.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-1841`, sprint `2026-40.14`, target release `V4.9.39`, Epic `ATT-66` (*[Epic] Improve Routes*).
3. *Root Reason for Existing Formulation*: Baseline route rendering used uniform 10f green lines with no distinction between passive visible routes and the active navigation path, causing low contrast under outdoor sunlight and directional confusion on overlapping loops.
4. *Preservation of Core Invariants*: Passive selected routes retain 10f width and ForestGreen styling; Strava Live Segments retain `SEGMENT_Z_INDEX = 30f` and orange color; the 3-tier X-Ray polyline sandwich (`baseZIndex < SEGMENT_Z_INDEX < overlayZIndex`) remains mathematically preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active route set in `RoutesRepository.setActiveNavigatedRoute(routeId)`,
• *When* rendered on the tracking map,
• *Then* the active route SHALL render with width 16f and vibrant Electric Emerald `#00E676` color.
• *Given* an active route overlapping with a Strava segment,
• *When* rendered on the map,
• *Then* the orange segment SHALL render between the solid active base ($Z=25\text{f}$) and dashed active overlay ($Z=45\text{f}$), fully visible through the overlay dash gaps.
• *Given* the map view zoomed to `zoom > 13f`,
• *When* viewing the active route,
• *Then* directional chevrons SHALL appear along the polyline indicating the route's travel direction.
• *Given* passive routes selected on the map alongside the active route,
• *When* rendered,
• *Then* passive routes SHALL render with width 10f and ForestGreen `#228B22`, establishing a clear visual hierarchy.

**Invariants**: Strava Live Segment detection and rendering (`SEGMENT_Z_INDEX = 30f`), existing route database schema, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-MAP-024: Quick Route Selector from Cockpit with GPS Proximity Sorting and Automated Route Detection [Verified]
- **Tests**: `TST-MAP-026`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteProximityRanker.kt`, `RouteAutoDetector.kt`, `RouteSelectorSheet.kt`, `SensorStatus.kt`, `SensorGridScreen.kt`, `TuningPreferencesDataStore.kt`, `AdvancedTuningDialog.kt`
- **Rationale**: The system SHALL provide a 1-tap Quick Route Selector accessible directly from the Cockpit, sort and rank candidate routes using multi-stage tie-breaking for shared start locations, and automatically detect matching saved routes during active recording (ATT-1835):
1. *Cockpit 1-Tap Entry Point*:
• The Cockpit top action bar (`SensorStatus.kt` / `SensorGridScreen.kt`) and Map overlay SHALL display a route action button.
• Inactive navigation: Displays route icon with label/affordance to select a route.
• Active navigation: Displays the active route name with checkmark and provides quick stop/clear.
• Tapping the button opens `RouteSelectorSheet`.
2. *Multi-Stage Route Ranking & Tie-Breaking Engine (`RouteProximityRanker`)*:
• *Tier 1 (Proximity Group)*: Routes whose start point is within $R \le 250\text{ m}$ of the athlete's current location form the top group.
• *Tier 2 (Sport Match)*: Within the proximity group, routes matching the active workout sport profile (`route.bSportType == activeSport`) take precedence.
• *Tier 3 (Movement Heading Alignment)*: When the athlete is moving or a valid heading is present, routes whose initial $500\text{ m}$ path departs in the direction of travel ($\Delta \text{bearing} \le 45^\circ$) rank highest.
• *Tier 4 (Recency & Frequency)*: More recently created/synced/used routes (`syncedAt`) take precedence.
• *Tier 5 (Fallback)*: Ascending route length or alphabetical sorting.
• *Out-of-Radius Routes*: Routes starting $> 250\text{ m}$ away are ranked by ascending geodesic distance to start point.
3. *Adaptive Route Selector Sheet UI (`RouteSelectorSheet.kt`)*:
• *Dynamic Filter Chips*: When total available routes $\ge 5$, the sheet SHALL display compact distance chips (`< 40 km`, `40–80 km`, `> 80 km`) and sorting chips (*Nähe*, *Zuletzt gefahren*, *Länge*). When $< 5$ routes exist, filter chips SHALL be hidden.
• *1-Tap Activation & Deselection*: Tapping a route immediately sets it as `activeNavigatedRouteId` via `RoutesRepository.setActiveNavigatedRoute`. When a route is currently active, a dedicated "Route beenden / abwählen" action at the top clears the active route.
4. *Automated Route Detection Engine (`RouteAutoDetector`)*:
• During active recording when `activeNavigatedRouteId == null` and `routeAutoDetectEnabled == true`, the system SHALL evaluate the recorded GPS trajectory against saved routes.
• If cross-track distance is $\le 30\text{ m}$ for a continuous trajectory $\ge \text{threshold}$ (default $200\text{ m}$) and heading aligns ($\Delta \theta \le 35^\circ$), the system SHALL trigger a route detection event.
• In *Prompt* mode (default), the Cockpit displays an actionable banner/dialog allowing the athlete to activate or dismiss the route. In *Seamless* mode, the route is auto-joined immediately.
5. *Navigation Tuning Configuration*:
• `TuningPreferencesDataStore` and `AdvancedTuningDialog` SHALL provide user controls for `routeAutoDetectEnabled` (boolean, default true), `routeAutoJoinMode` (`PROMPT` vs `SEAMLESS`), and `routeAutoDetectThresholdMeters` (integer, default 200m).
6. *Localization Parity*:
• All user-facing strings SHALL maintain 100% parity across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement only (`REQ-MAP-024`). No existing requirements modified.
2. *Historical Origin & Commit Trace*: Ticket `ATT-1835`, sprint `2026-40.14`, target release `V4.9.39`, Epic `ATT-66` (*[Epic] Improve Routes*).
3. *Root Reason for Existing Formulation*: Route selection was disconnected from the tracking Cockpit, requiring multi-step navigation through the drawer and routes list; multiple routes starting from home lacked directional tie-breaking; and in-ride route following lacked automated detection.
4. *Preservation of Core Invariants*: Existing `RoutesRepository` methods, map layers, tracking lifecycle, and 100% full-suite test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete at home with 8 routes starting within 250m and beginning to ride east,
• *When* opening the Route Selector from the Cockpit,
• *Then* routes departing eastward with matching sport profile and recent usage appear at the top.
• *Given* a user with fewer than 5 saved routes,
• *When* opening the Route Selector,
• *Then* filter chips are hidden; when $\ge 5$ routes exist, filter chips are displayed.
• *Given* an active workout recording without an active route,
• *When* the athlete follows a saved route for 200m ($\Delta \text{dist} \le 30\text{m}$, $\Delta \text{bearing} \le 35^\circ$),
• *Then* the Cockpit prompts the athlete with an auto-detect banner to activate the route.
• *Given* an active route in navigation,
• *When* the athlete taps "Route beenden" in the sheet,
• *Then* `activeNavigatedRouteId` is cleared and active highlighting is removed.

**Invariants**: Route database schema, GPS recording integrity, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-MAP-025: Automatic DEM Elevation Enrichment for Imported GPX Routes Lacking Altitude Data [Verified]
- **Tests**: `TST-MAP-027`, `TST-MAP-070`
- **System Requirement(s)**: `SYSREQ-DEX-008`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `GpxRouteImporter.kt`, `ElevationService.kt`, `GpxImportViewModel.kt`
- **Rationale**: The system SHALL detect imported GPX route files lacking altitude data and automatically enrich their track points with authoritative elevation from the Open-Meteo Digital Elevation Model (DEM) API while guaranteeing robust batching, offline fallback resilience, and preservation of embedded GPX altitude (ATT-1502):
1. *Deficiency Detection & Elevation Preservation*:
• During GPX route parsing in `GpxRouteImporter`, the system SHALL evaluate track and route points (`trackPoints`).
• If at least one point contains non-null, non-zero elevation (`trackPoints.any { it.elevation != null && it.elevation != 0.0 }`), the system SHALL retain the embedded elevations verbatim and MUST NOT execute outbound network enrichment queries.
• If all points lack elevation or have flat 0.0m altitude (`trackPoints.none { it.elevation != null && it.elevation != 0.0 }`), the system SHALL trigger automatic DEM enrichment.
2. *Batching & Query Length Protection*:
• The system SHALL batch coordinates into chunks of at most 100 points (`MAX_BATCH_SIZE = 100`), preventing HTTP 414 (URI Too Long) errors on long routes ($N > 100$).
• Elevation queries SHALL be dispatched sequentially or with bounded concurrency via `ElevationService.getBatchElevationsAsync(chunk)` on `Dispatchers.IO`.
3. *Metrics Recalculation & Integrity*:
• Upon successful enrichment, the system SHALL update each `PathPoint.altitude` with retrieved DEM elevations, retaining point sequence and coordinates.
• The system SHALL recalculate the route's total `elevationGain` from the enriched profile and persist the updated gain in `RouteSummary`.
4. *Resilient Offline Fallback & Circuit Breaker Respect*:
• If network connectivity is unavailable, requests time out, HTTP 429 rate limit is encountered, or the circuit breaker is open, the system SHALL catch the failure gracefully and retain the track with default 0.0m altitude.
• The route import process SHALL NOT fail or throw exceptions due to elevation lookup failures.
5. *UI State & Localization Parity*:
• The import workflow SHALL notify the user of progress during enrichment.
• All new user-facing status messages SHALL maintain 100% translation parity across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement only (`REQ-MAP-025`). No existing requirements modified.
2. *Historical Origin & Commit Trace*: Ticket `ATT-1502`, sprint `2026-40.14`, target release `V4.9.39`, Epic `ATT-66` (*[Epic] Improve Routes*).
3. *Root Reason for Existing Formulation*: GPX routes created by third-party planners often omit `<ele>` altitude tags, resulting in flat lines in `ElevationProfile`, zero elevation gain, and broken climb analytics.
4. *Preservation of Core Invariants*: GPX files with existing valid altitude tags remain untouched; Open-Meteo DEM rate limit backoff and circuit breaker in `ElevationService` are strictly respected; import never crashes or aborts on network error.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an imported GPX route containing valid non-zero `<ele>` elevation tags,
• *When* parsed by `GpxRouteImporter`,
• *Then* `ElevationService` SHALL NOT be called, and original elevations SHALL be preserved.
• *Given* an imported GPX route where all points have null or 0.0m elevation,
• *When* parsed with active network connection,
• *Then* coordinates SHALL be chunked into batches ($\le 100$) and enriched via `ElevationService`, updating `PathPoint.altitude` and recalculating `RouteSummary.elevationGain` > 0m.
• *Given* an altitude-deficient GPX route imported while offline or when the DEM API returns an error / 429 rate limit,
• *When* enrichment fails,
• *Then* `GpxRouteImporter` SHALL NOT throw an exception, and the route SHALL successfully import as a 2D track with 0.0m altitude.

**Invariants**: Existing route database schema, GPX trackpoint ordering, `ElevationService` rate limiting and circuit breaker, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-MAP-026: Support Waypoints, POIs (Benches, Water, Summits) and TCX Course Points [Verified]
- **Tests**: `TST-MAP-028`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `GpxRouteImporter.kt`, `TcxCourseParser.kt`, `RoutesDatabaseManager.kt`, `RouteWaypoint.kt`, `MapLayers.kt`, `ATrainingTrackerMap.kt`
- **Rationale**: The system SHALL support parsing, persisting, projecting, and visualizing waypoints and course points from imported GPX and TCX route files (ATT-58):
1. *GPX Waypoint Parsing (`GpxRouteImporter.kt`)*:
• During GPX parsing, the system SHALL extract `<wpt>` elements (`latitude`, `longitude`, `elevation`, `name`, `desc`, `sym`, `type`).
• The system SHALL classify GPX symbols and types into standard `WaypointType` enums: Benches (`POI_BENCH`), Water Sources (`POI_WATER`), Summits/Passes (`POI_SUMMIT`), Food/Cafes (`POI_FOOD`), Viewpoints (`POI_VIEWPOINT`), Hazards (`POI_DANGER`), First Aid (`POI_FIRST_AID`), and Generic landmarks (`GENERIC`).
2. *TCX Course & Course Point Parsing (`TcxCourseParser.kt`)*:
• The system SHALL parse TCX course files (`.tcx`) containing `<Courses><Course>`, extracting trackpoints and `<CoursePoint>` elements.
• The system SHALL map TCX `PointType` values (`Water`, `Food`, `Summit`, `Valley`, `Danger`, `First Aid`, `Left`, `Right`, `Straight`, `Generic`) to corresponding `WaypointType` enums.
3. *Distance Along Route Calculation (`WaypointDistanceCalculator.kt`)*:
• For each imported waypoint, the system SHALL calculate its orthogonal or nearest projection along the route's polyline segments and assign cumulative `distance_from_start` (in meters).
4. *Database Schema Extension & Cascade Deletion (`RoutesDatabaseManager.kt`)*:
• The system SHALL upgrade `RoutesDbHelper.DB_VERSION` from 9 to 10 by creating table `route_waypoints` (`id INTEGER PRIMARY KEY AUTOINCREMENT`, `route_id INTEGER NOT NULL`, `lat REAL NOT NULL`, `lng REAL NOT NULL`, `altitude REAL DEFAULT 0.0`, `name TEXT`, `description TEXT`, `type TEXT NOT NULL`, `distance_from_start REAL DEFAULT 0.0`, with foreign key `route_id REFERENCES routes(id) ON DELETE CASCADE`) and index `idx_route_waypoints_route_id`.
• Deleting a route SHALL automatically purge all associated waypoints via SQLite cascade deletion.
• `RouteWithPath` SHALL include property `val waypoints: List<RouteWaypoint> = emptyList()`, preserving full backwards compatibility.
5. *Map Visualization & Interactive POIs (`MapLayers.kt`, `ATrainingTrackerMap.kt`)*:
• The map SHALL render distinct vector marker icons for waypoints of the active or selected route above the route polyline ($Z \ge 50\text{f}$).
• Tapping a waypoint marker SHALL display an interactive info card showing name, waypoint category, altitude, and distance from start.
6. *9-Language Localization Parity*:
• All waypoint types, category labels, and cue sheet strings SHALL maintain 100% parity across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement only (`REQ-MAP-026`). No existing requirements modified.
2. *Historical Origin & Commit Trace*: Ticket `ATT-58`, sprint `2026-40.14`, target release `V4.9.39`, Epic `ATT-66` (*[Epic] Improve Routes*).
3. *Root Reason for Existing Formulation*: Routes imported from GPX and TCX discarded all `<wpt>` waypoints and course points, rendering routes as static lines without landmarks, water stops, or turn cues.
4. *Preservation of Core Invariants*: Backwards compatibility of `RoutesDatabaseManager` for existing routes without waypoints; SQLite foreign key cascade deletion; 100% full-suite unit test pass rate.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a GPX file containing trackpoints and `<wpt>` tags for a water fountain and a rest bench,
• *When* imported via `GpxRouteImporter`,
• *Then* `route_waypoints` in `Routes.db` SHALL store both waypoints classified as `POI_WATER` and `POI_BENCH` with accurate projected `distance_from_start`.
• *Given* a TCX course file containing `<CoursePoint>` elements for `Left` and `Summit`,
• *When* imported,
• *Then* the waypoints SHALL be persisted with types `TURN_LEFT` and `POI_SUMMIT`.
• *Given* an existing route with stored waypoints,
• *When* the route is deleted from `RoutesDatabaseManager`,
• *Then* all associated waypoints in `route_waypoints` SHALL be automatically removed by `ON DELETE CASCADE`.
• *Given* an active route rendered on the map,
• *When* viewing at navigational zoom,
• *Then* waypoint markers with distinct icons SHALL render along the route, and tapping a marker SHALL display its details.

**Invariants**: Route polyline coordinates, DEM elevation enrichment (`REQ-MAP-025`), SQLite cascade deletion, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-MAP-027: Persistent Climbs Database & Live ClimbPro Cockpit Sheet (Route & Free-Riding Support) [Verified]
- **Tests**: `TST-MAP-029`, `TST-MAP-070`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ClimbDetector.kt`, `ClimbsDatabaseManager.kt`, `LiveClimbsRepository.kt`, `LiveClimbSheet.kt`, `SensorGridScreen.kt`
- **Rationale**: The system SHALL detect, persist, track, and visualize climbs with dynamic grade profiles during route navigation and free riding (ATT-1281):
1. *Automated Climb Detection Engine (`ClimbDetector.kt`)*:
• The system SHALL analyze route trackpoints (`PathPoint`) with elevation profiles to detect ascents matching configurable thresholds: length $\ge 500\text{ m}$, average gradient $\ge 3.0\%$, and vertical gain $\ge 20\text{ m}$.
• The detector SHALL tolerate micro-dips within a climb ($\le 15\text{ m}$ descent or $\le 150\text{ m}$ flat) without splitting the ascent, provided net slope remains positive.
• Climbs SHALL be classified into standard categories based on $\text{Score} = \text{length (m)} \times \text{gradient (\%)}$: `HC` ($\ge 80,000$), `CAT_1` ($\ge 64,000$), `CAT_2` ($\ge 32,000$), `CAT_3` ($\ge 16,000$), `CAT_4` ($\ge 8,000$), or `UNCATEGORIZED`.
2. *Persistent Climbs Database & Spatial Deduplication (`ClimbsDatabaseManager.kt`)*:
• The system SHALL maintain an independent SQLite database `Climbs.db` with table `climbs` (`id INTEGER PRIMARY KEY AUTOINCREMENT`, `name TEXT NOT NULL`, `route_id INTEGER`, `start_lat REAL NOT NULL`, `start_lng REAL NOT NULL`, `end_lat REAL NOT NULL`, `end_lng REAL NOT NULL`, `distance_m REAL NOT NULL`, `elevation_gain_m REAL NOT NULL`, `avg_grade REAL NOT NULL`, `max_grade REAL NOT NULL`, `climb_category TEXT NOT NULL`, `path_polyline TEXT NOT NULL`) and spatial indexes.
• Spatial deduplication SHALL skip or update redundant entries when both start and summit lie within $50\text{ m}$ of an existing climb.
3. *Live Climb Tracking Engine (`LiveClimbsRepository.kt`)*:
• The system SHALL track live GPS coordinates and bearing, managing transitions: `FAR_FAR_AWAY`, `APPROACHING` ($\le 250\text{ m}$, bearing $\Delta \le 45^\circ$), `ON_CLIMB` (crossed start gate), and `FINISHED` (summit crossed).
• When navigating an active route, climbs along the route SHALL be sequenced with index and total count. When free riding, all nearby stored climbs SHALL be monitored.
4. *Live Climb Cockpit Sheet UI (`LiveClimbSheet.kt`, `SensorGridScreen.kt`)*:
• The Cockpit BottomSheet SHALL display the climb name, category badge, real-time color-coded slope profile (`TTColor.Zone1` to `Zone5`), rider position pin, distance to summit, remaining elevation gain, and current gradient.
• If a Strava Live Segment is active (`ON_SEGMENT`), it SHALL take visual precedence, reverting to the climb upon completion.
5. *Tuning & Localization Parity*:
• Configurable toggles `showLiveClimbs`, `climbMinLengthMeters`, `climbMinGradientPercent` in `TuningPreferencesDataStore`. All strings SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement only (`REQ-MAP-027`). No existing requirements modified.
2. *Historical Origin & Commit Trace*: Ticket `ATT-1281`, sprint `2026-40.14`, target release `V4.9.39`, Epic `ATT-66` (*[Epic] Improve Routes*).
3. *Root Reason for Existing Formulation*: Athletes tracking workouts lack automated climb awareness, summit countdowns, and real-time grade profiles during outdoor workouts.
4. *Preservation of Core Invariants*: Existing route database schema v10, Strava Live Segments priority, and 100% full-suite unit test pass rate MUST NOT be broken.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an imported route with a 1.2km hill ascending 84m (7% average grade),
• *When* parsed by `ClimbDetector`,
• *Then* exactly 1 climb SHALL be detected with category `CAT_4`, length ~1200m, and gain ~84m.
• *Given* two routes sharing the same climb within 50m of start and end coordinates,
• *When* saved to `ClimbsDatabaseManager`,
• *Then* the climb SHALL be deduplicated without creating duplicate rows.
• *Given* an athlete approaching a stored climb within 250m with aligned heading,
• *When* tracking in the Cockpit,
• *Then* `LiveClimbSheet` SHALL slide up displaying the color-coded profile, countdown distance, and remaining vertical gain.

**Invariants**: Strava Live Segment priority, single-threaded database access, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-MAP-028: Visual & Auditory Turn-by-Turn Navigation Prompts, Battery Saver Wake-Up & Off-Route Alerts [Verified]
- **Tests**: `TST-MAP-030`, `TST-MAP-045`, `TST-MAP-057`
- **System Requirement(s)**: `SYSREQ-TRK-009`, `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
2. *Real-Time Navigation Engine (`TurnByTurnNavigationEngine.kt`)*:
• When `RoutesRepository.activeNavigatedRouteId` is non-null, the engine SHALL project the athlete's current location onto the active route polyline, computing distance along the route ($D_{\text{current}}$) and cross-track orthogonal error ($D_{\text{cross}}$).
• The engine SHALL identify the next upcoming turn cue ahead ($D_{\text{cue}} > D_{\text{current}}$) and calculate remaining countdown distance $D_{\text{remain}} = D_{\text{cue}} - D_{\text{current}}$.
• State Lifecycle: `APPROACHING` when $D_{\text{remain}} \le \text{countdownThreshold}$ (default $150\text{ m}$); `TURN_NOW` when $D_{\text{remain}} \le 25\text{ m}$; `PASSED` when $D_{\text{current}} > D_{\text{cue}} + 20\text{ m}$, cleanly advancing to the next cue.
3. *Visual Cockpit HUD Banner (`TurnPromptBanner.kt`)*:
• Rendered as a prominent, glanceable overlay in `SensorGridScreen.kt` when a turn cue is approaching ($\le 150\text{ m}$) or when the athlete is off-route.
• Displays turn direction arrow icon, countdown distance in meters (e.g., "150 m", "50 m", or "JETZT" / "NOW" when $\le 25\text{ m}$), and way/street name if available.
• For off-route state, displays a high-visibility warning banner with "Off Route / Route verlassen" and distance back to the route corridor.
4. *Automated AMOLED Battery Saver Display Wake-Up*:
• Upon entering the `APPROACHING` threshold ($\le 150\text{m}$), the system SHALL invoke `BatterySaverController.onWakeupEvent()`, restoring 100% display brightness for the configured wake-up duration.
• Upon entering `OFF_ROUTE`, the system SHALL also invoke `BatterySaverController.onWakeupEvent()`.
5. *Auditory Chime Alerts (`NavigationAudioAlertManager.kt`)*:
• When audio cues are enabled, the system SHALL emit distinct audio chimes via Android `ToneGenerator` (`AudioManager.STREAM_NOTIFICATION` or `STREAM_MUSIC`): approach prompt double tone alert ($\le 150\text{ m}$), immediate turn ascending confirmation chime ($\le 25\text{ m}$), off-route descending warning chime, and rejoining route confirmation tone.
6. *Off-Route Corridor Monitoring & Recovery*:
• If cross-track distance $D_{\text{cross}} > \text{corridorThreshold}$ (default $50\text{ m}$) for $\ge 3$ consecutive GPS fixes, the system transitions to `OFF_ROUTE`.
• When returning to $D_{\text{cross}} \le 30\text{ m}$, the system transitions back to `ON_ROUTE`.
7. *Tuning Preferences & 100% 9-Language Localization Parity*:
• `TuningPreferencesDataStore` provides `turnPromptsEnabled: Boolean` (default true), `turnAudioAlertsEnabled: Boolean` (default true), `turnCueCountdownDistanceMeters: Int` (default 150), and `offRouteCorridorThresholdMeters: Int` (default 50).
• All user-facing strings SHALL maintain 100% parity across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-MAP-028` (Section 1: *Turn Cue Source & Geometric Synthesis*), targeting `TurnCueDetector.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-1450`, sprint `2026-40.14`, commit `54c5c2d3` (target release `V4.9.39`, Epic `ATT-66` / `ATT-2564`), amended in `ATT-3494` (sprint `2026-42.3`, target release `V4.9.40`).
3. *Root Reason for Existing Formulation*: Baseline single-chord 15-meter window was a minimal heuristic that missed sweeping curves (30–80m), emitted nuisance cues on winding roads, and anchored cues to early threshold vertices rather than the geometric apex.
4. *Preservation of Core Invariants*: Stored course points continue to take absolute precedence; `TurnCue` DTO schema and monotonic distance ordering are strictly preserved; downstream navigation lifecycle and caller distance timing thresholds (150m for `APPROACHING`, 25m for `TURN_NOW`) remain unchanged; offline sovereignty and 100% full-suite test pass rate maintained.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active route with a turn cue ahead,
• *When* the athlete enters the countdown threshold ($\le 150\text{m}$),
• *Then* `TurnPromptBanner` SHALL appear showing the turn arrow and countdown distance, an approach chime SHALL sound, and `BatterySaverController.onWakeupEvent()` SHALL be invoked.
• *Given* an approaching turn cue reaching $\le 25\text{m}$,
• *Then* the banner SHALL display "JETZT" / "NOW" and emit an immediate turn confirmation chime.
• *Given* an active navigation session where the athlete deviates $> 50\text{m}$ from the route for 3 fixes,
• *Then* the system SHALL transition to `OFF_ROUTE`, display the off-route warning banner, sound a warning chime, and wake the display.

**Invariants**: Offline calculation sovereignty, single-thread safety, and 100% full-suite test pass rate MUST NOT be broken.
- **Implementation**: \frac{d\theta}{ds}
- **Rationale**: The system SHALL provide visual countdown prompts, auditory alert chimes, automated AMOLED battery saver display wake-up, and off-route corridor deviation monitoring during active route navigation (ATT-1450, ATT-3494):
1. *Turn Cue Source & Geometric Synthesis (`TurnCueDetector.kt`)*:
• The system SHALL extract stored course points and waypoints with category `WaypointCategory.TURN_CUE` (`TURN_LEFT`, `TURN_RIGHT`, `TURN_STRAIGHT`) from `RoutesDatabaseManager.getWaypointsForRoute(routeId)` (`REQ-MAP-026`).
• For routes lacking embedded turn points, `TurnCueDetector` SHALL synthesize directional turn cues (`SLIGHT_LEFT`, `LEFT`, `SHARP_LEFT`, `SLIGHT_RIGHT`, `RIGHT`, `SHARP_RIGHT`, `U_TURN`) by pre-smoothing polyline bearings using a continuous distance-weighted spatial circular vector mean over a 5-meter envelope ($\pm 2.5\text{m}$ along cumulative distance) without coordinate decimation ($(\bar{x}, \bar{y}) = (\sum \Delta s_k \cos \theta_k, \sum \Delta s_k \sin \theta_k)$, falling back to chord bearing when total length $\le 10^{-4}\text{m}$), evaluating curvature across multi-scale forward sliding windows ($W_{\text{short}} = 12\text{--}15\text{m}$, $W_{\text{long}} = 35\text{--}50\text{m}$) in single-pass linear $O(N)$ execution with zero heap object allocation during internal processing (pre-allocated primitive arrays, index loops), anchoring cues at the true curvature apex $\max

### REQ-MAP-029: "Take Me Home" Return Navigation, Remaining Distance & Elevation-Aware ETA HUD [Verified]
- **Tests**: `TST-MAP-031`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `HomeLocationResolver.kt`, `ReturnCorridorSnapper.kt`, `ElevationAwareEtaCalculator.kt`, `ReturnNavigationHud.kt`, `SensorGridScreen.kt`, `RouteSelectorSheet.kt`
- **Rationale**: The system SHALL provide a one-tap "Take Me Home" return guidance mode, calculate remaining distance and elevation-aware ETA, and display the metrics in the Cockpit HUD (ATT-1953):
1. *Home Base Resolution (`HomeLocationResolver.kt`)*:
• The system SHALL resolve the athlete's primary Home destination by querying `KnownLocationsDatabaseManager`.
• Priority 1: Any location whose name contains `"haus"`, `"home"`, or `"zuhause"` (case-insensitive substring match).
• Priority 2: In the absence of an explicitly named location, the location with `ExtremaType.START` having the highest `hitCount` (most frequent departure/arrival location).
• If resolved, returns `HomeDestination(id, name, latLng, altitude)`.
2. *Return Corridor Snapping (`ReturnCorridorSnapper.kt`)*:
• *Active Route Mode*: When `RoutesRepository.activeNavigatedRouteId` is non-null:
- For outbound/forward travel, destination is the route's endpoint (or start if loop). Remaining path spans from current projection point to route end.
- When "Return Home along route" is active, guidance follows the route polyline in reverse from current location back to route start ($D_{\text{remaining}} = D_{\text{current}}$, and climb $H_{\text{climb}}$ computed by summing positive elevations in reverse).
• *Unrouted Saved Route Snapping*: When no route is actively navigated:
- The system SHALL evaluate saved routes in `RoutesRepository.allRoutes` to identify candidate routes that terminate near Home ($\le 500\,\text{m}$) and where the athlete is within corridor proximity ($\le 100\,\text{m}$).
• *Direct Geodesic Fallback*: If no matching route is available, the system projects a direct return vector to the Home destination.
3. *Elevation-Aware Dynamic ETA Engine (`ElevationAwareEtaCalculator.kt`)*:
• The system SHALL calculate remaining climb $H_{\text{climb}}$ by summing all positive vertical elevation gains along the remaining path segments: $H_{\text{climb}} = \sum_{k} \max(0.0, \text{altitude}_{k+1} - \text{altitude}_{k})$.
• The system SHALL calculate predicted travel duration $T_{\text{remaining}}$ using the athletic climbing model: $T_{\text{remaining}} = \frac{D_{\text{remaining}}}{V_{\text{flat}}} + \frac{H_{\text{climb}}}{\text{VAM}_{\text{climb}}}$.
• Where $V_{\text{flat}}$ is smoothed rolling speed when moving ($> 1.5\,\text{m/s}$), clamped to athletic limits; defaults to activity profile baseline ($20.0\,\text{km/h} \approx 5.56\,\text{m/s}$ for cycling; $10.0\,\text{km/h} \approx 2.78\,\text{m/s}$ for running; $5.0\,\text{km/h} \approx 1.39\,\text{m/s}$ for walking).
• Where $\text{VAM}_{\text{climb}}$ is effective vertical ascent rate (default $500\,\text{m/h} \approx 0.1389\,\text{m/s}$ for cycling; $400\,\text{m/h} \approx 0.1111\,\text{m/s}$ for running/walking).
• Clock ETA: $\text{ETA} = \text{System.currentTimeMillis()} + (T_{\text{remaining}} \times 1000)$.
• Formatting: Exposes formatted clock arrival time (e.g. `"18:42"`) and remaining duration (e.g. `"~34 min"`).
4. *Cockpit HUD Integration (`ReturnNavigationHud.kt` in `SensorGridScreen.kt`)*:
• In `SensorGridScreen.kt`, when Return Navigation is active or an active route has remaining progress, render a high-visibility HUD banner displaying: destination name & icon ("🏠 Zu Hause" or route name), remaining distance in kilometers (e.g. `"12.4 km"`), remaining vertical gain in meters (e.g. `"+180 m"`), and elevation-adjusted dynamic ETA (e.g. `"18:42 (~34 min)"`).
5. *1-Tap Entry Points*:
• In `RouteActionChipRow` (`SensorGridScreen.kt`), display remaining distance and ETA directly in the chip row when navigation is active.
• In `RouteSelectorSheet.kt`, provide a prominent "Take Me Home" ("Heimweg") card/button at the top to initiate return navigation immediately.
6. *100% 9-Language Localization Parity*:
• All user-facing strings SHALL maintain 100% parity across all 9 supported application locales (EN, DE, ES, FR, IT, JA, NL, PL, PT).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement only (`REQ-MAP-029`). No existing requirements modified.
2. *Historical Origin & Commit Trace*: Ticket `ATT-1953`, sprint `2026-40.16`, target release `V4.9.39`, Epic `ATT-66` (*[Epic] Improve Routes*).
3. *Root Reason for Existing Formulation*: Athletes tracking workouts lacked real-time visibility into remaining distance, remaining climb, and dynamic elevation-aware arrival times, leaving them vulnerable to pacing miscalculations and exhaustion in hilly terrain.
4. *Preservation of Core Invariants*: Existing route database schema v10, `RoutesRepository`, `TurnByTurnNavigationRepository`, `ClimbsDatabaseManager`, and 100% full-suite test pass rate MUST NOT be broken.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active tracking session with a loaded route or established home location,
• *When* the user activates "Take Me Home" or rides along the return corridor,
• *Then* `ReturnNavigationHud` SHALL display the destination name, remaining distance, remaining elevation gain, and predicted ETA.
• *Given* an active "Take Me Home" navigation session,
• *When* the remaining route segment contains significant uphill climbing ($H_{\text{climb}} > 0$),
• *Then* the predicted ETA SHALL explicitly incorporate the climbing ascent time penalty ($H_{\text{climb}} / \text{VAM}$) rather than naive flat-line speed division.
• *Given* an athlete navigating home,
• *When* snapping to the return route,
• *Then* guidance SHALL strictly follow the recorded route path or established return corridor rather than raw unverified motor routing.
• *Given* an athlete navigating an active out-and-back route,
• *When* initiating return home along the route,
• *Then* remaining distance and remaining elevation gain SHALL be calculated in reverse from current location back to route start.

**Invariants**: SQLite schemas for `Routes.db` and `StartLocation2Altitude.db` must not be altered, calculations must be 100% offline, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-MAP-030: [SUPERSEDED / REMOVED by ATT-2463 / REQ-MAP-035] Corridor-Based Route Grouping & Differentiating Thumbnail Zoom [Implemented]
- **Tests**: `TST-MAP-032`
- **System Requirement(s)**: Derived (SW-only) — Superseded corridor-based route grouping heuristic.
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Review
- **Implementation**: `GeoUtils.kt`, `RouteTabbedScreen.kt`, `RouteItem.kt`, `RouteList.kt`
- **Rationale**: **SUPERSEDED & REMOVED**: Corridor-based route grouping and differentiating thumbnail zoom capabilities were removed in ATT-2463 per human decision from the Sprint 2026-40.16 Joint Review. Route lists revert to standard flat list presentation, and route card thumbnails revert to standard full-extent route bounding box previews. Geodesic distance and initial bearing calculations required by Fork Navigation (`REQ-MAP-031`) were cleanly extracted into `GeoUtils.kt` (`REQ-MAP-035`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-MAP-030` (*Corridor-Based Route Grouping & Differentiating Thumbnail Zoom*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1954`, sprint `2026-40.16`, target release `V4.9.39`, Epic `ATT-66` (*[Epic] Improve Routes*).
3. *Root Reason for Existing Formulation*: Routes list displayed all routes in flat unorganized order, and full-extent thumbnails compressed unique middle loops into tiny indistinct squiggles.
4. *Preservation of Core Invariants*: Physical on-device review revealed that departure gateway chips added visual clutter and cropped middle-loop thumbnails lacked sufficient geographical orientation. Reverting to full-extent previews and a clean flat list restores optimal user scanning while preserving all surrounding route management and navigation invariants (`REQ-MAP-024`, `REQ-MAP-028`, `REQ-MAP-029`, `REQ-MAP-031`, `REQ-MAP-033`, `REQ-MAP-034`).

### REQ-MAP-035: Standalone Geodesic Calculation Utilities & Flat Route List Presentation [Verified]
- **Tests**: `TST-MAP-037`
- **System Requirement(s)**: Derived (SW-only) — Standalone geodesic utility extraction and flat route list UI presentation.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `GeoUtils.kt`, `RouteTabbedScreen.kt`, `RouteItem.kt`, `RouteList.kt`, `ForkRouteMatcher.kt`, `RouteDivergenceDetector.kt`
- **Rationale**: The system SHALL provide pure standalone geodesic calculation utilities (`GeoUtils.kt`) for great-circle distance and initial azimuth bearing, maintain clean flat route list presentation in `RouteTabbedScreen` without gateway direction chips, and render full-extent route bounding box thumbnails in `RouteItem` (ATT-2463):
1. *Standalone Geodesic Utilities (`GeoUtils.kt`)*:
• The system SHALL provide `GeoUtils.haversineDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double` calculating geodesic great-circle distance using Earth radius $R = 6371000\text{ m}$.
• The system SHALL provide `GeoUtils.calculateInitialBearing(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double` calculating forward azimuth bearing in degrees $[0.0, 360.0)$ clockwise from True North.
• `ForkRouteMatcher.kt` and `RouteDivergenceDetector.kt` SHALL consume `GeoUtils` with 100% mathematical equivalence.
2. *Flat Route List Presentation (`RouteTabbedScreen.kt`)*:
• `RouteTabbedScreen.kt` SHALL present routes in each sport tab as a clean flat list without departure gateway direction filter chips (`GatewayFilterChipsRow`).
3. *Full-Extent Route Thumbnails (`RouteItem.kt`)*:
• `RouteItem.kt` SHALL supply `targetBounds = null` to `PathPreviewMap`, guaranteeing map preview thumbnails render the global route bounding box encompassing the entire polyline.
4. *100% Clean Excision & Backward Compatibility*:
• Obsolete classes `RouteCorridorClassifier.kt`, `RouteBoundingBoxCalculator.kt`, and `GatewayFilterChipsRow.kt` SHALL be completely eliminated.
• Persisted DataStore settings from prior releases SHALL be ignored gracefully without deserialization or runtime errors.
• Obsolete gateway direction and corridor preference strings SHALL be removed across all 9 supported locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Supersedes and removes `REQ-MAP-030` (*Corridor-Based Route Grouping & Differentiating Thumbnail Zoom*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2463`, Sprint `2026-41.1`, following physical device findings on Pixel 10 in Sprint `2026-40.16` Joint Review.
3. *Root Reason for Existing Formulation*: ATT-1954 attempted to group routes by initial departure vector and crop common corridors in map thumbnails. The resulting UX was deemed cluttered and disorienting.
4. *Preservation of Core Invariants*: In-ride fork decision alerts (`REQ-MAP-031`), turn-by-turn guidance (`REQ-MAP-028`), return navigation (`REQ-MAP-029`), and 100% full-suite test pass rate MUST NOT be broken.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete viewing `RouteTabbedScreen`,
• *When* observing the route list,
• *Then* no compass gateway filter chips SHALL appear, and routes SHALL be displayed in a clean flat list.
• *Given* route cards in `RouteList`,
• *When* previewing route map thumbnails,
• *Then* each thumbnail SHALL render the full global route bounding box.
• *Given* `ForkRouteMatcher` and `RouteDivergenceDetector`,
• *When* evaluating fork points and approach bearings,
• *Then* `GeoUtils.haversineDistanceMeters` and `GeoUtils.calculateInitialBearing` SHALL produce deterministic, mathematically equivalent results.
• *Given* all 9 supported locales,
• *When* translation parity test runs,
• *Then* zero dangling gateway string resources SHALL exist.

**Invariants**: Pure geodesic mathematical functions with zero Android framework dependencies, offline local operation, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-MAP-031: In-Ride Fork-in-the-Road Route Selection & Decision Alerts [Verified]
- **Tests**: `TST-MAP-033`
- **System Requirement(s)**: `SYSREQ-TRK-009`, `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ForkRouteMatcher.kt`, `RouteDivergenceDetector.kt`, `ForkNavigationRepository.kt`, `TurnByTurnNavigationRepository.kt`, `RoutesRepository.kt`, `ForkDecisionCard.kt`, `SensorGridScreen.kt`, `TuningPreferencesDataStore.kt`
- **Rationale**: The system SHALL detect upcoming route divergence points along shared departure corridors during active tracking, present directional decision cards in the Cockpit HUD, provide 1-tap and autonomous route binding with configurable auto-follow, and automatically unselect an auto-bound route when the athlete departs from the route corridor (ATT-1955, ATT-3320, ATT-3326):
1. *Dynamic Outbound Corridor Matching (`ForkRouteMatcher.kt`)*:
• The system SHALL continuously evaluate the athlete's current workout trajectory against stored routes in `RoutesRepository.allRoutes` to track active candidates within spatial corridor tolerance ($\le 50\text{ m}$).
• Candidate routes must share the athlete's current outbound path for $\ge 300\text{ m}$.
2. *Divergence Vertex Detection & Alert Window (`RouteDivergenceDetector.kt`)*:
• The system SHALL analyze candidate polylines ahead to locate the upcoming divergence vertex where paths separate by $> 40\text{ m}$.
• The system SHALL calculate remaining distance along the corridor to the fork: $D_{\text{fork}}$.
• When $0 < D_{\text{fork}} \le 300\text{ m}$ and at least 2 distinct route branches diverge, the system SHALL activate the fork decision alert state.
3. *Cockpit Decision HUD Card (`ForkDecisionCard.kt` in `SensorGridScreen.kt`)*:
• When the fork decision alert is active and no single route is locked, the Cockpit SHALL render a prominent decision card presenting each branching choice.
• Each branch card SHALL display: relative directional arrow (Left, Straight, Right derived from branch bearing relative to corridor approach), route name, remaining/total distance, and remaining elevation gain.
• The athlete can manually tap any branch option to immediately bind that route to `RoutesRepository.activeNavigatedRouteId` and dismiss the prompt.
• The athlete can dismiss the card via a close/dismiss action.
4. *Autonomous Route Binding, Provenance & Auto-Unselection on Departure (`ForkNavigationRepository.kt`, `RoutesRepository.kt`, `TurnByTurnNavigationRepository.kt`)*:
• In `Advanced Settings -> Navigation`, the system SHALL provide a configurable toggle `autoFollowUniqueRouteEnabled` (`TuningPreferencesDefaults.DEFAULT_AUTO_FOLLOW_UNIQUE_ROUTE_ENABLED = true`, `TuningConfig`, `TuningPreferencesDataStore`) controlling fork autonomous route binding (ATT-3320).
• If the athlete proceeds past the divergence point and travels $\ge 50\text{ m}$ along one of the branches (cross-track error $< 25\text{ m}$ on chosen branch while cross-track error on alternative branches $> 50\text{ m}$):
- When `autoFollowUniqueRouteEnabled == true` (default): the system SHALL automatically bind the chosen route to `RoutesRepository.setActiveNavigatedRoute(chosenRoute.summary.id, isAutoSelected = true)`, dismiss the decision card, and initiate active turn prompts (`REQ-MAP-028`) and climb guidance (`REQ-MAP-027`).
- When `autoFollowUniqueRouteEnabled == false`: the system SHALL suppress autonomous route locking, dismiss the fork decision card, and preserve all currently selected candidate routes active on the map without binding `activeNavigatedRouteId`.
• `RoutesRepository` SHALL track route provenance via `setActiveNavigatedRoute(routeId: Long?, isAutoSelected: Boolean = false)` and expose `val isRouteAutoSelected: StateFlow<Boolean>`. Manual route selections (`selectRoute`, `selectRouteManually`) evaluate `isAutoSelected = false`, and clearing the route (`routeId == null`) resets `isRouteAutoSelected` to `false`.
• In `TurnByTurnNavigationRepository.kt`, when `newState.isOffRoute` triggers:
- If `routesRepository.isRouteAutoSelected.value == true`: the system SHALL automatically clear the active route (`routesRepository.setActiveNavigatedRoute(null)`), dismiss off-route banners, and re-enable candidate monitoring in `ForkNavigationRepository` among remaining selected routes.
- If `routesRepository.isRouteAutoSelected.value == false`: the system SHALL retain the active route, continuing standard off-route prompts and return guidance.
• If the athlete deviates $> 50\text{ m}$ from all candidate branches during a fork decision prompt, the fork decision card SHALL be dismissed without binding any route.
5. *100% 9-Language Localization Parity*:
• All decision card labels, directional cues, dismiss actions, and tuning preference strings SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new in `ATT-1955`; amended in `ATT-3320` (Clause 4, configurable auto-switch toggle in Advanced Navigation Settings); amended in `ATT-3326` (Clause 4, provenance tracking and auto-unselection of auto-bound routes upon leaving corridor).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1955`, sprint `2026-40.16` (commit `34c752d2` / `419e6ebe`); amended in Sprint `2026-42.1` (`ATT-3320`, `ATT-3326`).
3. *Root Reason for Existing Formulation*: When autonomous route binding was introduced in ATT-1955, routes were considered locked indefinitely once bound, treating auto-bound and manually selected routes identically. In field testing, an athlete who diverged onto a branch at a fork but subsequently took a detour was subjected to persistent "Off Route" audio alerts and red HUD cards for a route they never manually chose. Auto-unselecting auto-bound routes when departing from the corridor restores hands-free, clutter-free cockpit navigation.
4. *Preservation of Core Invariants*: Default enabled state (`true`) preserves hands-free auto-binding; manual selection on `ForkDecisionCard` and Route Sheet remains strictly preserved and immune to auto-unselection; pure geodesic math, offline operation, and 100% full-suite test pass rate MUST NOT be broken.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking along a corridor shared by 2 or more stored routes,
• *When* the athlete approaches within $300\text{ m}$ of the divergence point ($D_{\text{fork}} \le 300\text{ m}$),
• *Then* the Cockpit SHALL display an ambient decision card presenting each branch's relative direction, route name, total distance, and elevation gain.
• *Given* an active fork decision prompt displayed in the Cockpit and `autoFollowUniqueRouteEnabled == true`,
• *When* the rider turns onto one of the diverging branches and travels $\ge 50\text{ m}$ along it,
• *Then* the system SHALL automatically bind the chosen route via `routesRepository.setActiveNavigatedRoute(chosenRoute.summary.id, isAutoSelected = true)`, dismiss the decision card, and initiate active guidance.
• *Given* an active route bound automatically (`isRouteAutoSelected == true`),
• *When* the athlete leaves the route corridor and `isOffRoute` triggers,
• *Then* the system SHALL automatically unselect the route (`routesRepository.setActiveNavigatedRoute(null)`), dismiss off-route alerts, and re-enable candidate monitoring.
• *Given* an active route chosen manually by the athlete (`isRouteAutoSelected == false`),
• *When* the athlete deviates off route and `isOffRoute` triggers,
• *Then* the route SHALL remain active and off-route alerts SHALL continue.
• *Given* an active fork decision card in the Cockpit,
• *When* the athlete taps one of the branch options,
• *Then* the selected route SHALL immediately be bound as manual (`isAutoSelected = false`).
• *Given* an active fork prompt,
• *When* the athlete taps dismiss or deviates from all candidate branches ($> 50\text{ m}$ from all routes),
• *Then* the prompt SHALL be dismissed without binding a route.

**Invariants**: Pure geodesic calculations without android framework dependencies for unit testability, 100% offline local database operation, and 100% full-suite test pass rate MUST NOT be broken.

### REQ-MAP-032: Domain-Agnostic Scrubber Marker Synchronization & Telemetry Graph Auto-Centering [Verified]
- **Tests**: `TST-MAP-034`, `TST-UI-392`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map scrubber marker synchronization and telemetry graph auto-centering.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
4. *Detailed Layout Integration (`MapDetailLayout.kt`)*:
• `MapDetailLayout` SHALL pass its resolved `activeScrubPoint` directly to `ATrainingTrackerMap`.
• `TelemetryMetricGraph` SHALL support `onPointSelected: (PathPoint?) -> Unit = {}`, emitting the resolved nearest `PathPoint` during horizontal scrubbing and tap gestures.
• `MapDetailLayout` SHALL update `activeScrubPoint` reactively from both `ElevationProfile` and `TelemetryMetricGraph`.
5. *100% Backward Compatibility*:
• Callers providing only `selectedDistance: Double?` (such as RouteOnMapScreen or SegmentOnMapScreen) SHALL continue to function with zero behavioral degradation.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement only (`REQ-MAP-032`) extending `REQ-MAP-006` and `REQ-UI-206` under Epic `ATT-111` (*Aftermath: Compact Post-Workout Visual Analytics & Graphs*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2340`, sprint `2026-41.1`, target release `V4.9.39`.
3. *Root Reason for Existing Formulation*: `ScrubMarkerLayer` and `ScrubberController` historically performed distance-only threshold lookup (`it.distance >= targetDist`), which failed when scrubbing time-domain charts or unpopulated distance streams.
4. *Preservation of Core Invariants*: Existing distance-based callers and (0,0) trackless safety remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with GPS track and speed telemetry displayed in `MapDetailLayout`,
• *When* the athlete touches or scrubs across the Speed/Pace graph operating in the TIME domain,
• *Then* the directional scrubber marker appears on the map at the exact GPS coordinate corresponding to the scrubbed point.
• *Given* `ElevationProfile` operating in the DISTANCE domain,
• *When* the athlete touches or scrubs across the elevation curve,
• *Then* the map marker tracks along the route with identical precision and camera auto-centering.
• *Given* a trackless workout where coordinates are `(0.0, 0.0)`,
• *When* the athlete scrubs across HR or Power graphs,
• *Then* the system updates the telemetry badge without rendering spurious markers at `(0.0, 0.0)` in the ocean.
- **Rationale**: The system SHALL guarantee that touching or dragging across any workout chart (ElevationProfile or TelemetryMetricGraph for Speed, Pace, Heart Rate, Power) displays a synchronized directional scrubber marker at the exact GPS coordinate along the route and auto-centers the map view, irrespective of whether the chart operates in the TIME or DISTANCE domain (ATT-2340):
1. *Direct PathPoint Propagation (`ATrainingTrackerMap.kt`)*:
• `ATrainingTrackerMap` SHALL accept optional parameter `activeScrubPoint: PathPoint? = null`.
• When provided, `ATrainingTrackerMap` SHALL forward `activeScrubPoint` down to both `ScrubMarkerLayer` and `ScrubberController`.
• The legacy `selectedDistance: Double? = null` parameter SHALL be preserved with 100% backward compatibility.
2. *Robust Scrubber Marker Placement (`ScrubMarkerLayer.kt`)*:
• `ScrubMarkerLayer` SHALL accept optional parameter `activeScrubPoint: PathPoint? = null`.
• The target marker point SHALL resolve via: `val point = activeScrubPoint ?: selectedDistance?.let { targetDist -> TelemetryMetricUtils.findNearestPoint(activePath, targetDist, isTimeDomain = false) ?: activePath.find { it.distance >= targetDist } }`.
• Marker rendering SHALL be guarded: if `point == null` or `point.latLng` is `(0.0, 0.0)` (e.g. trackless workouts without GPS fixes), no marker SHALL be rendered on the map.
• The directional orientation (`isWestbound`) SHALL be evaluated using the resolved point's position within `activePath`.
3. *Domain-Aware Camera Centering (`ScrubberController.kt`)*:
• `ScrubberController` SHALL accept optional parameter `activeScrubPoint: PathPoint? = null`.
• When `point != null && (point.latLng.latitude != 0.0

### REQ-MAP-033: High-Contrast Maki POI Waypoint Badges, Shelter Classification & Substring Disambiguation [Verified]
- **Tests**: `TST-MAP-035`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
• Shelter keywords ("unterstand", "schutzhütte", "schutzhuette", "shelter", "refuge", "biwak", "bivouac") SHALL be classified as `POI_SHELTER`.
• In `fromTcx`, `"shelter"` SHALL map to `POI_SHELTER`.
3. *High-Contrast Circular Badge Marker Rendering (`MapUtils.kt`)*:
• The system SHALL provide `createWaypointBadgeMarker(context: Context, type: WaypointType, sizeDp: Int = 32): BitmapDescriptor?`.
• Geometry SHALL comprise: (a) Outer subtle dark contrast hairline / shadow ring (radius $R$, stroke 1 dp, `#33000000`); (b) Inner crisp white halo ring (radius $R - 0.5\text{ dp}$, stroke 2 dp, `#FFFFFFFF`); (c) Category-specific vibrant filled disc (radius $R - 2.5\text{ dp}$): Summit `#E65100`, Water `#0288D1`, Bench `#2E7D32`, Shelter `#00695C`, Food `#EF6C00`, Viewpoint `#6A1B9A`, Hazard `#D32F2F`, First Aid `#C62828`, Turn Cues `#1565C0`, Generic `#546E7A`; (d) Centered white vector glyph (~16–18 dp) drawn with `PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)`.
4. *Interactive Map Layer Integration (`MapLayers.kt`)*:
• `RouteWaypointsLayer` SHALL resolve icon descriptors via `createWaypointBadgeMarker(ctx, waypoint.type, 32)` above polylines ($Z \ge 50\text{f}$) and retain clickable InfoWindows displaying waypoint name, description, and altitude.
5. *Route Thumbnail & Preview Map Integration (`PathPreviewMap.kt`)*:
• In `PathPreviewMap.kt`, when `path is MapRoute && path.waypoints.isNotEmpty()`, the composable SHALL render `RouteWaypointsLayer(waypoints = path.waypoints, context = context)`.
6. *100% 9-Language Localization Parity*:
• String resource `waypoint_type_shelter` SHALL be defined across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Refines Clause 1 & Clause 5 of `REQ-MAP-026` (*Support Waypoints, POIs (Benches, Water, Summits) and TCX Course Points*).
2. *Historical Origin & Commit Trace*: Sprint `2026-40.14`, Ticket `ATT-58`, commit `7dfd4649`.
3. *Root Reason for Existing Formulation*: ATT-58 rendered bare vector drawables without background discs or contrast borders. Substring matching did not account for compound words such as "Kreuzung", and shelters lacked a dedicated category.
4. *Preservation of Core Invariants*: SQLite schema v10 cascade deletion, TCX course point handling, turn cues, and 100% full-suite test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a GPX waypoint with name "Kreuzung Waldweg",
• *When* evaluated by `WaypointType.fromGpx`,
• *Then* it SHALL NOT be classified as `POI_SUMMIT` and SHALL fall back to `GENERIC`.
• *Given* a GPX waypoint with name "Gipfelkreuz auf dem Jusi",
• *When* evaluated by `WaypointType.fromGpx`,
• *Then* it SHALL be classified as `POI_SUMMIT`.
• *Given* a GPX waypoint with name or description containing "Unterstand" or "Schutzhütte",
• *When* evaluated by `WaypointType.fromGpx`,
• *Then* it SHALL be classified as `POI_SHELTER`.
• *Given* a route with waypoints rendered in `PathPreviewMap`,
• *When* displayed in route cards or previews,
• *Then* waypoint badges SHALL render along the route polyline.
• *Given* `createWaypointBadgeMarker`,
• *When* generating badges across all `WaypointType`s,
• *Then* every marker SHALL render with outer dark stroke, white halo, category fill, and white centered icon.

**Invariants**: Database schema v10 in `Routes.db`, Google Maps Lite Mode in list items, and 100% test pass rate MUST NOT be broken.
- **Rationale**: The system SHALL provide high-contrast circular badge markers with category-specific vibrant tinting, crisp white halo rings, outer contrast borders, and centered Mapbox Maki glyphs across both interactive map views and route card thumbnails, introduce `WaypointType.POI_SHELTER`, disambiguate substring classification false positives, and ensure 100% 9-language localization parity (ATT-2461):
1. *`WaypointType.POI_SHELTER` & Maki Vector Asset (`RouteWaypoint.kt`, `ic_poi_shelter.xml`)*:
• `RouteWaypoint.kt` SHALL define `POI_SHELTER(WaypointCategory.LANDMARK, R.drawable.ic_poi_shelter, R.string.waypoint_type_shelter)`.
• The system SHALL provide `ic_poi_shelter.xml` as a clean Android Vector Drawable (24x24dp viewport, white fill) modeled after Mapbox Maki CC0 shelter icon.
• `TurnCue.fromWaypointType(type)` SHALL return `null` for `POI_SHELTER`.
• SQLite persistence in `RoutesDatabaseManager.kt` via `type.name` string serialization SHALL retain full forward and backward compatibility without database migration.
2. *GPX / TCX Heuristic Parsing & Disambiguation (`RouteWaypoint.kt`)*:
• Substring "Kreuzung" (trail intersection / junction) SHALL NOT be classified as mountain summit (`POI_SUMMIT`). Mountain summit cross detection SHALL require: `val hasKreuz = text.contains("gipfelkreuz")

### REQ-MAP-034: Designated Home-Base Selection for Return Navigation & Substring Disambiguation [Verified]
- **Tests**: `TST-MAP-036`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KnownLocationsDatabaseManager.java`, `KnownLocationsRepository.kt`, `KnownLocationsViewModel.kt`, `HomeLocationResolver.kt`, `KnownLocationsScreen.kt`, `EditKnownLocationDialog.kt`, `strings.xml` (all 9 locales)
- **Rationale**: The system SHALL provide explicit designation of a favorite location (Lieblingsort / Known Location) as the athlete's home-base for return navigation ("Take Me Home"), guarantee single-home transactional exclusivity in `StartLocation2Altitude.db`, eliminate naive substring matching false positives, display prominent visual indicators in the locations list, and maintain 100% 9-language localization parity (ATT-2472):
1. *Database Schema Upgrade v6 (`KnownLocationsDatabaseManager.java`, `KnownLocationsDbHelper`)*:
• `KnownLocationsDbHelper.DB_VERSION` SHALL be upgraded to `6`.
• Table `StartLocation2Altitude` SHALL include column `is_home integer default 0`.
• Migration for `oldVersion < 6` SHALL execute: `ALTER TABLE StartLocation2Altitude ADD COLUMN is_home integer default 0;`.
• `KnownLocationsDatabaseManager` SHALL provide `setHomeLocation(long id)` which atomically clears `is_home = 0` on all rows and sets `is_home = 1` for the specified `id` within an exclusive SQLite transaction block. If `id <= 0`, all locations are cleared.
• `KnownLocationsDatabaseManager` SHALL provide `clearHomeLocation()`.
• `KnownLocationsDatabaseManager` SHALL provide `getHomeLocation(): MyLocation?` querying `is_home = 1`.
• `MyLocation` and `cursorToMyLocation` SHALL parse and retain `isHome: Boolean`.
2. *Repository & Domain Integration (`KnownLocationsRepository.kt`, `KnownLocationItem`)*:
• `KnownLocationItem` SHALL expose `val isHome: Boolean = false`.
• `KnownLocationsRepository` SHALL provide `setHomeLocation(id: Long)` and `clearHomeLocation()`, dispatching to `KnownLocationsDB-Thread` and updating `locationsFlow`.
3. *ViewModel & Presentation Layer Integration (`KnownLocationsViewModel.kt`, `KnownLocationsScreen.kt`, `EditKnownLocationDialog.kt`)*:
• `KnownLocationsViewModel` SHALL expose `setHomeLocation(id: Long)` and `clearHomeLocation()`.
• In `KnownLocationCard`, when `item.isHome == true`, the UI SHALL render a Home icon (`Icons.Default.Home`) next to the title and a dedicated Home Base Badge (`known_locations_home_badge`) in the badges row.
• The long-press context menu of `KnownLocationCard` SHALL provide an item to set/clear home-base ("Als Heim-Basis festlegen" / "Heim-Basis aufheben").
• `EditKnownLocationDialog` SHALL provide a toggle switch to set/remove the location as Home Base.
4. *Home Location Resolution Engine (`HomeLocationResolver.kt`)*:
• `resolveHomeLocation(knownLocationsManager: KnownLocationsDatabaseManager): HomeDestination?` SHALL evaluate destinations in strict priority:
- Priority 1: The location with `isHome == true`.
- Priority 2 (Graceful fallback): The location with the highest `hitCount` (where `hitCount > 0`).
- Priority 3: The first available location if any exists.
- Substring keywords ("haus", "home", "zuhause") matching indiscriminately SHALL be eliminated, preventing "Rathaus" or "Gasthaus" false positives.
5. *100% 9-Language Localization Parity*:
• String resources `known_locations_home_base`, `known_locations_home_badge`, `known_locations_set_home`, `known_locations_remove_home` SHALL be defined across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Refines and amends Clause 1 of `REQ-MAP-029` (*"Take Me Home" Return Navigation, Remaining Distance & Elevation-Aware ETA HUD*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1953`, Sprint `2026-40.16`, commit `0994f794`.
3. *Root Reason for Existing Formulation*: In ATT-1953, the home resolver was created to support instant "Take Me Home" functionality without requiring a configuration UI upfront. Heuristic substring matching on "haus"/"home" was used as a rapid expedient.
4. *Preservation of Core Invariants*: Full backward compatibility for existing `StartLocation2Altitude.db` files via standard `onUpgrade` (v5 -> v6); graceful fallback to highest `hitCount`; return navigation HUD, reverse route travel, and 100% test pass rate remain completely intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* multiple saved locations in `KnownLocationsDatabaseManager`,
• *When* the user designates location A as Home Base,
• *Then* location A has `is_home = 1` and all other locations have `is_home = 0`.
• *Given* a designated home location A and a location B named "Rathausplatz" with higher hit count,
• *When* `HomeLocationResolver.resolveHomeLocation` is invoked,
• *Then* location A SHALL be returned as the home destination.
• *Given* no location has been explicitly designated as Home Base,
• *When* `HomeLocationResolver.resolveHomeLocation` is invoked,
• *Then* it SHALL return the location with the highest `hitCount` (where `hitCount > 0`), without matching "Rathaus" or "Gasthaus" erroneously.
• *Given* the Known Locations list,
• *When* displaying the designated home location,
• *Then* a Home icon beside the name and a dedicated Home Base Badge SHALL be visible.
• *Given* `EditKnownLocationDialog` for a location,
• *When* opened,
• *Then* a toggle switch to designate or remove Home Base status SHALL be present and functional.

**Invariants**: Single-home exclusivity, thread confinement on `KnownLocationsDB-Thread`, non-breaking database migration, and 100% test pass rate MUST NOT be broken.

### REQ-MAP-036: Known Locations: Heim-Basis Redundant Badge Excision & Start-Count Home Resolution Alignment [Verified]
- **Tests**: `TST-MAP-036`, `TST-MAP-038`
- **System Requirement(s)**: Derived (SW-only) — Known Locations UI badge cleanup and start-count home resolution.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `HomeLocationResolver.kt`, `KnownLocationsRepository.kt`, `KnownLocationsScreen.kt`
- **Rationale**: The system SHALL excise the redundant "Heim-Basis" badge chip from `KnownLocationCard.kt`, excise redundant home toggle actions from the card context menu, unify home location resolution across domain repositories and navigation engines, and automatically display the Home icon on the effective home-base when no explicit designation exists (ATT-2629, ATT-6209):
1. *Unified Home Location Resolution Engine (`HomeLocationResolver.kt`)*:
• `HomeLocationResolver` SHALL expose `fun resolveHomeLocationId(locations: List<MyLocation>): Long?`.
• It SHALL evaluate candidate locations according to a strict 3-tier priority hierarchy:
- Tier 1 (Explicit User Designation): If any location has `isHome == true`, return its `id`.
- Tier 2 (Workout Start Frequency Fallback): If no explicit designation exists, return the `id` of the location with the maximum `hitCount` among locations where `hitCount > 0`. If multiple locations share the identical maximum `hitCount > 0`, the first one encountered SHALL be returned.
- Tier 3 (First Location Fallback): If no location has `hitCount > 0`, return the `id` of the first location in the list.
- If the list is empty, return `null`.
• `HomeLocationResolver.resolveHomeLocation(knownLocationsManager: KnownLocationsDatabaseManager): HomeDestination?` SHALL delegate its candidate selection to `resolveHomeLocationId(rawLocations)`.
2. *Repository & Domain Model State Alignment (`KnownLocationsRepository.kt`, `KnownLocationItem`)*:
• In `KnownLocationsRepository.loadLocations()`, the system SHALL query `rawLocations = databaseManager.allLocations`.
• It SHALL evaluate `effectiveHomeId = HomeLocationResolver.resolveHomeLocationId(rawLocations)`.
• When mapping `rawLocations` to `KnownLocationItem`, `KnownLocationItem.isHome` SHALL evaluate to `(loc.id == effectiveHomeId)`.
• This ensures `locationsFlow` emits items where exactly one location has `isHome == true` whenever saved locations exist, perfectly matching the return navigation destination.
3. *Redundant Badge Excision in Presentation Layer (`KnownLocationsScreen.kt`)*:
• In `KnownLocationsScreen.kt` (`KnownLocationCard`), the redundant `Surface` badge chip displaying `R.string.known_locations_home_badge` with test tag `location_home_badge_${item.id}` inside the metadata `FlowRow` SHALL be completely excised.
• The primary title row Home icon (`Icons.Default.Home`) with test tag `location_home_icon_${item.id}`, tinted `MaterialTheme.colorScheme.primary`, and accessibility description `@string/known_locations_home_base` SHALL remain the single, elegant, and prominent indicator of home-base identity.
4. *Explicit User Designation & Transactional Exclusivity Preservation*:
• Setting a home location via `KnownLocationsViewModel.setHomeLocation(id)` or `EditKnownLocationDialog` SHALL atomically mark that location as `is_home = 1` in SQLite while clearing all other rows to `is_home = 0`.
• Clearing the home location via `clearHomeLocation()` SHALL reset all rows in SQLite to `is_home = 0`. Upon the subsequent repository refresh, the location with the highest start count (`hitCount > 0`, or first) SHALL automatically resume acting as the effective home-base, updating the UI reactively.
5. *100% 9-Language Localization & String Resource Integrity*:
• String resource `known_locations_home_base` SHALL be preserved for the Home icon's accessibility description across all 9 supported application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`).
• String resource `known_locations_home_badge` MAY be retained to prevent breaking legacy references or translations, but MUST NOT be rendered in `KnownLocationCard`.
6. *Card Context Menu Home-Base Action Excision (`REQ-MAP-036.6` / `ATT-6209`)*:
• In `KnownLocationsScreen.kt` (`KnownLocationCard`), the `DropdownMenuItem` entries for "Als Heim-Basis festlegen" (`known_locations_set_home`) and "Heim-Basis aufheben" (`known_locations_remove_home`) SHALL be excised from the card long-press context menu (`DropdownMenu`).
• Home-Base designation SHALL be configured exclusively via `EditKnownLocationDialog` (Heim-Basis switch with `known_locations_home_base_desc`).
• Contextual operations in `KnownLocationCard` context menu SHALL be restricted to "Zusammenführen..." (`REQ-SET-095`) and "Löschen" (`REQ-UI-061`).

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: Refines Clause 3 of `REQ-MAP-034` (*Designated Home-Base Selection for Return Navigation & Substring Disambiguation*) and `REQ-MAP-036` (*Known Locations: Heim-Basis Redundant Badge Excision*); refined by `ATT-6209` (`REQ-MAP-036.6`).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2472` (Sprint `2026-41.1`), `ATT-2629`, `ATT-5884` (`REQ-UI-470.5`), `ATT-6209`.
3. *Root Reason for Existing Formulation*: In ATT-2472, home actions were added directly to the card context menu before `EditKnownLocationDialog` was enhanced with a dedicated, informative toggle switch (`known_locations_home_base_desc`). Exposing home actions in both places created redundant, competing mutation surfaces violating Design Guidelines §3.2.
4. *Preservation of Core Invariants*: Single-home transactional exclusivity in SQLite (`StartLocation2Altitude.db`), Home icon indicator in card title (`Icons.Default.Home`), home configuration in `EditKnownLocationDialog`, merge action (`location_merge_action_`), and delete action (`location_delete_action_`) remain strictly intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a location item with `isHome == true`,
• *When* `KnownLocationCard` renders,
• *Then* the Home icon beside the title SHALL be displayed, and NO "Heim-Basis" badge chip SHALL be rendered in the metadata `FlowRow`.
• *Given* saved locations where Location A has `isHome = true` (hitCount = 2) and Location B has `isHome = false` (hitCount = 50),
• *When* `KnownLocationsRepository.loadLocations()` or `HomeLocationResolver.resolveHomeLocationId()` evaluates,
• *Then* Location A SHALL be resolved as the home location (`effectiveHomeId == Location A.id`).
• *Given* saved locations where all locations have `isHome = false`, Location A has `hitCount = 10`, and Location B has `hitCount = 25`,
• *When* `KnownLocationsRepository.loadLocations()` executes,
• *Then* Location B SHALL have `item.isHome == true` and Location A SHALL have `item.isHome == false`.
• *Given* saved locations where all locations have `isHome = false` and all `hitCount == 0`,
• *When* `KnownLocationsRepository.loadLocations()` executes,
• *Then* the first location in the list SHALL have `item.isHome == true`.
• *Given* an empty list of saved locations,
• *When* `HomeLocationResolver.resolveHomeLocationId(emptyList())` is called,
• *Then* it SHALL safely return `null` without throwing an exception.
• *Given* Location B resolved as default home due to highest start count,
• *When* the athlete explicitly designates Location A as home,
• *Then* Location A becomes `isHome == true`.
• *When* the athlete subsequently clears explicit home designation,
• *Then* Location B automatically resumes `isHome == true`.

**Invariants**: SQLite schema version 6 and column `is_home integer default 0` in `StartLocation2Altitude.db`, return navigation math, and 100% full-suite unit test pass rate MUST NOT be broken.

### REQ-MAP-037: Route Waypoint Marker Badge Diameter Optimization & Glanceability Proportional Scaling [Verified]
- **Tests**: `TST-MAP-039`
- **System Requirement(s)**: Derived (SW-only) — Route waypoint marker badge visual diameter styling.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapUtils.kt`, `MapLayers.kt`
- **Rationale**: The system SHALL optimize the default diameter of route waypoint badge markers from 32 dp to 22 dp, scale the inner Maki vector glyphs, crisp white halo rings, and outer dark contrast hairlines proportionally with minimum hairline clamping, and allow configurable marker size in `RouteWaypointsLayer`, eliminating polyline track occlusion and visual clutter across interactive map views and route card preview thumbnails (ATT-2628, refining `REQ-MAP-033`):
1. *Default Marker Diameter Constant & Configuration (`MapUtils.kt`, `REQ-MAP-037.1`)*:
• `MapUtils.kt` SHALL define `const val DEFAULT_WAYPOINT_MARKER_SIZE_DP = 22`.
• `createWaypointBadgeMarker(context: Context, type: WaypointType, sizeDp: Int = DEFAULT_WAYPOINT_MARKER_SIZE_DP): BitmapDescriptor?` SHALL adopt `DEFAULT_WAYPOINT_MARKER_SIZE_DP` as its default parameter value.
2. *Proportional Double-Ring Stroke & Central Glyph Geometry Scaling (`REQ-MAP-037.2`)*:
• The circular badge rendering pipeline SHALL scale stroke widths proportionally using scaling ratio `scale = sizeDp / 32f`.
• Outer dark contrast hairline / shadow stroke width SHALL evaluate to `(1f * density * scale).coerceAtLeast(0.75f * density)` with color `0x33000000`.
• Inner crisp white halo ring stroke width SHALL evaluate to `(2f * density * scale).coerceAtLeast(1.25f * density)` with color `Color.WHITE`.
• The category-filled disc SHALL occupy `fillRadius = haloRadius - (haloStrokeWidth / 2f)`.
• The centered white Maki glyph SHALL be rendered with `iconSizePx = (sizePx * 0.55f).toInt().coerceAtLeast(1)` and tinted white (`Color.WHITE`).
3. *Composable Map Layer Integration (`MapLayers.kt`, `REQ-MAP-037.3`)*:
• `RouteWaypointsLayer` SHALL accept parameter `markerSizeDp: Int = DEFAULT_WAYPOINT_MARKER_SIZE_DP`.
• It SHALL invoke `createWaypointBadgeMarker(ctx, waypoint.type, markerSizeDp)` and key cached bitmap descriptors by `remember(waypoint.type, context, markerSizeDp)`.
4. *Visual Balance in Route Previews & Interactive Maps (`PathPreviewMap.kt`, `RouteOverlayLayer`, `REQ-MAP-037.4`)*:
• Waypoint markers rendered across both full-screen map views and route card preview thumbnails SHALL inherit the compact 22 dp badge size, eliminating polyline track occlusion and visual clutter while preserving sharp Maki glyph legibility.
5. *Preservation of Category Color & Resource Invariants (`REQ-MAP-037.5`)*:
• All 10 distinct waypoint category colors (`#E65100`, `#0288D1`, `#2E7D32`, `#00695C`, `#EF6C00`, `#6A1B9A`, `#D32F2F`, `#C62828`, `#1565C0`, `#546E7A`), Mapbox Maki CC0 glyph linkage, and 9-language localization parity SHALL remain strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines Clause 3 & Clause 4 of `REQ-MAP-033` (*High-Contrast Maki POI Waypoint Badges, Shelter Classification & Substring Disambiguation*), targeting `MapUtils.kt` and `MapLayers.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-2461`, Sprint `2026-41.1`, commit `9b8fc6a9`.
3. *Root Reason for Existing Formulation*: In ATT-2461, circular badge markers were introduced to replace bare unbacked vector icons, which suffered from poor contrast against varied satellite/terrain maps. A 32 dp diameter was initially chosen as a conservative reference to ensure glyph legibility. However, physical on-device evaluation during the Sprint 2026-41.1 review revealed that 32 dp markers are excessively large, creating polyline track occlusion and visual clutter on high-density screens.
4. *Preservation of Core Invariants*: All 10 distinct waypoint category colors, white Maki vector glyphs centered at 55% of diameter, double-ring contrast geometry, InfoWindow tap interactions, route card thumbnail rendering, and 100% full-suite unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `createWaypointBadgeMarker` called without an explicit `sizeDp` argument,
• *When* the marker bitmap is generated,
• *Then* the bitmap dimensions SHALL match `22 dp * density` (`DEFAULT_WAYPOINT_MARKER_SIZE_DP == 22`).
• *Given* `RouteWaypointsLayer` rendering on a full-screen interactive map or inside `PathPreviewMap`,
• *When* composing waypoint markers,
• *Then* each marker disc SHALL be rendered at 22 dp diameter with sharp proportional halo rings and centered Maki glyphs without polyline track occlusion.

**Invariants**: Waypoint coordinates, category color mappings, and 100% full clean-room unit test suite pass rate MUST NOT be broken.

### REQ-MAP-038: In-Ride Fork Route Detection Performance Optimization: Spatial Bounding-Box Rejection, Sport-Type Pre-Filtering, and Location Evaluation Throttling [Verified]
- **Tests**: `TST-MAP-040`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `ForkRouteMatcher.kt`, `ForkNavigationRepository.kt`
- **Rationale**: The system SHALL optimize in-ride fork-in-the-road route detection performance in `ForkRouteMatcher.kt` and `ForkNavigationRepository.kt` by eliminating brute-force polyline projections for geographically distant routes, filtering by workout sport profile, and throttling location candidate evaluation during quiescent tracking (ATT-2873, amending `REQ-MAP-031`):
1. *Spatial Bounding-Box Pre-Filtering ($O(1)$ Spatial Rejection)*:
• In `ForkRouteMatcher.findCandidateRoutes()`, the engine SHALL evaluate an initial spatial bounding-box check before executing `projectOntoPolyline()`.
• `BOUNDING_BOX_CORRIDOR_MARGIN_METERS = 100.0`.
• The route's latitude/longitude bounding box SHALL be determined from `route.summary.minLat/maxLat/minLng/maxLng` (or computed from `route.path` if null).
• If `currentPos` lies outside `[minLat - deltaLat, maxLat + deltaLat]` or `[minLng - deltaLng, maxLng + deltaLng]`, the route SHALL be immediately discarded in $O(1)$, bypassing all polyline segment iterations and trigonometric calculations.
2. *Sport-Type Pre-Filtering*:
• `ForkRouteMatcher.findCandidateRoutes()` SHALL accept an optional `activeSportType: BSportType? = null` parameter.
• If `activeSportType` is specified, candidate routes SHALL be pre-filtered using `RouteProximityRanker.matchesSport(route.summary.bSportType, activeSportType)`. Incompatible sport routes (e.g. running routes during a cycling workout) SHALL be discarded before geometric projection.
3. *Location Evaluation Throttling during Quiescent Tracking*:
• In `ForkNavigationRepository`, when no fork decision alert is active (`_forkDecisionState.value == null`), candidate route searches SHALL be throttled:
- Minimum time interval: `QUIESCENT_THROTTLE_INTERVAL_MS = 3000L` (3 seconds).
- Minimum displacement threshold: `QUIESCENT_THROTTLE_DISTANCE_METERS = 20.0` (20 meters).
- If both elapsed time $< 3000\text{ms}$ and distance delta $< 20\text{m}$, candidate route search SHALL be skipped.
• *Active Alert Responsiveness Preservation*: When a fork decision alert is active (`_forkDecisionState.value != null`), candidate evaluation SHALL execute on every location update (1 Hz) to ensure real-time remaining distance countdown and immediate autonomous route binding.
4. *Preservation of System Invariants*:
• Divergence alert accuracy ($D_{\text{fork}} \le 300\text{ m}$), auto-binding distance ($\ge 50\text{ m}$ past fork), corridor tolerance ($50.0\text{ m}$), and 100% test pass rate across the full test suite MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines and amends `REQ-MAP-031` (*In-Ride Fork-in-the-Road Route Selection & Decision Alerts*, Clauses 1 & 4).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1955` (Sprint 2026-40.16).
3. *Root Reason for Existing Formulation*: Originally authored as an MVP focusing on core geometric calculations without spatial partitioning or rate limiting.
4. *Preservation of Core Invariants*: Bounding-box margin ($\ge 100\text{m}$) strictly envelopes the corridor tolerance ($50.0\text{m}$), mathematically guaranteeing zero false negatives. Auto-binding latency and 100% unit test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete tracking a workout at `currentPos`,
• *When* evaluating routes whose bounding box is $> 100\text{m}$ away,
• *Then* `ForkRouteMatcher.findCandidateRoutes()` SHALL reject those routes in $O(1)$ without computing segment projections.
• *Given* an active cycling workout (`activeSportType = BSportType.BIKE`),
• *When* candidate routes are evaluated,
• *Then* running routes (`BSportType.RUN`) SHALL be discarded immediately.
• *Given* tracking without an active fork prompt,
• *When* location updates arrive within $< 3000\text{ms}$ and $< 20\text{m}$ displacement,
• *Then* `ForkNavigationRepository` SHALL skip candidate route search.
• *Given* an active fork decision alert ($D_{\text{fork}} \le 300\text{m}$),
• *When* location updates arrive,
• *Then* `ForkNavigationRepository` SHALL evaluate on every fix (1 Hz) without throttling.

**Invariants**: Auto-binding latency, alert accuracy, corridor tolerance, and 100% unit test pass rate MUST NOT be broken.

### REQ-MAP-039: Strict "Take Me Home" Return Navigation Activation Decoupling, Tab Navigation Hints Gating, and Non-Displacing Cockpit Overlay Integration [Verified]
- **Tests**: `TST-MAP-041`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: ReturnNavigationRepository.kt, SensorGridScreen.kt
- **Rationale**: The system SHALL strictly decouple "Take Me Home" return navigation from ordinary route navigation in `ReturnNavigationRepository.kt`, conditionally gate `ReturnNavigationHud` behind `state.showNavigationHints` in `SensorGridScreen.kt`, host the HUD as a top-level non-displacing overlay anchored at `Alignment.TopCenter`, and enforce clean lifecycle state reset invariants (ATT-2938, amending `REQ-MAP-029` and `REQ-UI-282`):
1. *Strict "Take Me Home" Activation Mode (`ReturnNavigationRepository.kt`)*:
• `ReturnNavigationRepository.recalculateNavigationMetrics` SHALL evaluate `isActive = isTakeMeHomeMode`.
• Following or selecting a regular navigation route (`currentActiveRoute != null`) without explicitly activating "Take Me Home" SHALL NOT activate return navigation metrics (`isActive = false`, `hasRemainingMetrics = false`).
• When `isTakeMeHomeMode == false`, `recalculateNavigationMetrics` SHALL immediately emit `ReturnNavigationState(isActive = false)` and bypass corridor snapping.
2. *Non-Hijacking Destination Resolution (`ReturnCorridorSnapper.kt` / `ReturnNavigationRepository.kt`)*:
• `cachedHomeDestination` SHALL only be supplied to corridor snapping when `isTakeMeHomeMode == true`.
• When following a regular route without "Take Me Home", the route summary title SHALL NOT be overridden with the Home destination name ("Zu Hause").
3. *Lifecycle State Reset Invariants*:
• When return navigation is stopped (`stopTakeMeHome()`), when the active route is deselected/cleared (`activeNavigatedRouteId == null`), or when a workout session terminates, `isTakeMeHomeMode` and `isReverseReturn` SHALL reset to `false`, and `_navigationState` SHALL transition to `ReturnNavigationState(isActive = false)`.
4. *Per-Tab Navigation Hints Gating & Non-Displacing Top-Level Overlay (`SensorGridScreen.kt`)*:
• `ReturnNavigationHud` SHALL be moved out of the in-flow base cockpit `Column`.
• `ReturnNavigationHud` SHALL be hosted within a top-level non-displacing overlay anchored at `Alignment.TopCenter`, strictly gated by `if (state.showNavigationHints)`.
• On tracking tabs where `state.showNavigationHints == false`, `ReturnNavigationHud` SHALL be completely excluded from the Compose composition tree, ensuring 0% touch interception and complete suppression of return banners.
• The appearance, animation, or dismissal of `ReturnNavigationHud` SHALL NOT alter the vertical position or scroll coordinates of the underlying sensor grid tiles.
5. *Preservation of System Invariants*:
• Mid-ride "Take Me Home" entry in `RouteSelectorSheet.kt` (`REQ-UI-282`), reverse route return, elevation-aware dynamic ETA calculations, and 100% test pass rate across the full test suite MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-029` Clause 4 (*Cockpit HUD Integration*) and interfaces with `REQ-UI-282` Clause 2 (*Harmonized ReturnNavigationHud*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1953`, Sprint `2026-40.16` (commit `c8ac2c5e` / `0994f794`) and Ticket `ATT-2462`, Sprint `2026-41.1` (commit `6d0a5d24`).
3. *Root Reason for Existing Formulation*: In ATT-1953, Clause 4 originally stated: "when Return Navigation is active or an active route has remaining progress, render a high-visibility HUD banner". The intent was to show remaining distance/climb for any loaded route. However, because round-trip routes end near home, this caused `snapActiveRoute` to label the destination as "Zu Hause" and display the Home icon, misleading athletes into thinking "Take Me Home" was unexpectedly active. Furthermore, in-flow layout placement in `SensorGridScreen` pushed cockpit tiles down, creating unwanted visual displacement.
4. *Preservation of Core Invariants*: Explicit "Take Me Home" activation (`startTakeMeHome()`), reverse route return (`setReverseReturn()`), elevation-aware dynamic ETA calculations, and 100% test pass rate across the full test suite MUST be strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete navigating a regular route that terminates near home,
• *When* viewing the tracking screen without having activated "Take Me Home",
• *Then* `ReturnNavigationRepository.navigationState.value.isActive` SHALL be `false`,
• *And* `ReturnNavigationHud` SHALL NOT be displayed.
• *Given* an active workout tracking session with or without a route,
• *When* the athlete activates "Take Me Home" (`isTakeMeHomeMode = true`),
• *Then* `ReturnNavigationHud` SHALL display destination name, remaining distance, climb, and dynamic ETA.
• *Given* active "Take Me Home" navigation,
• *When* viewing a tracking tab with `showNavigationHints = false`,
• *Then* `ReturnNavigationHud` SHALL be completely excluded from the composition tree.
• *When* viewing a tracking tab with `showNavigationHints = true`,
• *Then* `ReturnNavigationHud` SHALL be visible.
• *Given* `SensorGridScreen`,
• *When* `ReturnNavigationHud` appears, expands, or dismisses,
• *Then* underlying sensor tiles SHALL remain 100% stationary without any layout shift.
• *Given* an active "Take Me Home" navigation session,
• *When* the athlete stops return navigation or deselects the active route,
• *Then* `isTakeMeHomeMode` SHALL reset to `false`,
• *And* `_navigationState` SHALL immediately transition to inactive default (`ReturnNavigationState(isActive = false)`).

**Invariants**: Explicit "Take Me Home" activation, reverse route return, elevation-aware ETA calculations, and 100% test pass rate MUST NOT be broken.

### REQ-MAP-040: High-Glanceability Route Polyline Scaling and Solid Line Rendering for Actively Navigated Route [Verified]
- **Tests**: `TST-MAP-042`
- **System Requirement(s)**: Derived (SW-only) — Software map polyline stroke scaling and solid-line visual styling.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapModels.kt`, `MapVisualization.kt`, `MapFragmentWithTrackViewModel.kt`, `RouteDetailSheet.kt`
- **Rationale**: The map visualization system SHALL render the actively navigated route (the single selected route followed by the athlete) with an increased polyline stroke width of `26f` and a clean, solid ribbon rendering (`pattern = null`), ensuring effortless glanceability under bright outdoor sunlight and at bicycle handlebar distance. Furthermore, all other active/background visible routes SHALL NOT be altered and SHALL retain their baseline width of `10f` and standard dashed pattern (`Dash(15f)`, `Gap(15f)`), while unselected routes maintain a width of `6f` (ATT-2940, amending `REQ-MAP-023` and `REQ-UI-306`):
1. *Actively Navigated Route Scaling (`MapModels.kt`)*:
• When `isActiveNavigation == true`, `MapVisualization.ROUTE_ACTIVE_NAVIGATION_WIDTH` and `MapStyle.routeActiveNavigationWidth` SHALL be `26f`.
• In `MapRoute`, `pattern` SHALL evaluate to `null` when `isActiveNavigation == true`, causing `XRayPolyline` in `MapLayers.kt` to omit secondary dashed overlay lines and render a clean, solid high-contrast ribbon.
2. *Active Non-Navigated Route Baseline Preservation (`MapModels.kt`)*:
• When `isActiveNavigation == false && isSelected == true`, `MapVisualization.ROUTE_WIDTH` and `MapStyle.routeWidth` SHALL remain `10f`.
• In `MapRoute`, `pattern` SHALL return `listOf(Dash(ROUTE_DASH_LENGTH), Gap(ROUTE_GAP_LENGTH))` when `isActiveNavigation == false`.
3. *Unselected Background Route Width Preservation*:
• When `isSelected == false && isActiveNavigation == false`, `MapVisualization.ROUTE_UNSELECTED_WIDTH` SHALL remain `6f`.
• `pattern` SHALL return `listOf(Dash(ROUTE_DASH_LENGTH), Gap(ROUTE_GAP_LENGTH))`.
4. *Directional Chevrons & Layering Invariants*:
• Forward travel chevrons (`ActiveRouteDecorations`) SHALL remain active on top of the solid polyline.
• Stacking order `ROUTE_BASE_Z_INDEX (20f) < ROUTE_ACTIVE_BASE_Z_INDEX (24f) < CLIMB_Z_INDEX (28f) < SEGMENT_Z_INDEX (30f) < USER_LOCATION_Z_INDEX (100f)` SHALL be strictly preserved.
5. *ViewModel Data Flow & Inspection Screen Propagation*:
• `MapFragmentWithTrackViewModel` SHALL observe `routesRepository.activeNavigatedRouteId` and pass `isActiveNavigation = (it.summary.id == activeNavigatedRouteId)` when mapping `allRoutes` into `uiState.routes`.
• `RouteDetailSheet` and `RoutesScreen` SHALL pass `route = selectedRoute.toMapRoute(isActiveNavigation = true)` to `RouteOnMapScreen` to ensure prominent inspection of the focused route.
6. *Preservation of System Invariants*:
• Clean-room unit test suite pass rate MUST remain 100%.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-023` (*Prominent High-Contrast Rendering for Actively Navigated Routes*, ATT-1841) and `REQ-UI-306` (*Royal Blue Route Palette Transition*, ATT-2761).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1841` (commit `f8194a2b`) established `isActiveNavigation`, `ROUTE_ACTIVE_NAVIGATION_WIDTH = 16f`, and the dual-layer dashed overlay. Ticket `ATT-2761` (commit `e4871ad2`) shifted colors to Royal Blue while preserving the 16f width and dashed pattern. Ticket `ATT-2940` in Sprint 2026-41.6 initially over-applied 18f and null pattern to all active routes, which was rejected in review.
3. *Root Reason for Existing Formulation*: The user specifically requested highlighting only the route the user wants to follow ("the selected one"), keeping active non-navigated routes untouched at their original 10f dashed baseline.
4. *Preservation of Core Invariants*: Z-index stacking order remains preserved, directional chevrons remain rendered along active routes, and Strava Live Segment orange dashed styling and Climb Category colors remain completely intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active route navigation session with `isActiveNavigation = true`,
• *When* the route polyline visual properties are queried from `MapRoute`,
• *Then* the polyline width SHALL be exactly `26f` (`MapVisualization.ROUTE_ACTIVE_NAVIGATION_WIDTH`),
• *And* the polyline pattern SHALL be `null` to eliminate dashed overlay clutter and render a clean, solid ribbon.
• *Given* a route selected on the map (`isSelected = true`, `isActiveNavigation = false`),
• *When* the route polyline visual properties are queried from `MapRoute`,
• *Then* the polyline width SHALL be exactly `10f` (`MapVisualization.ROUTE_WIDTH`),
• *And* the polyline pattern SHALL be non-null containing `Dash(15f)` and `Gap(15f)`.
• *Given* an unselected route (`isSelected = false`, `isActiveNavigation = false`),
• *When* the unselected route polyline visual properties are queried from `MapRoute`,
• *Then* the polyline width SHALL remain `6f` (`MapVisualization.ROUTE_UNSELECTED_WIDTH`),
• *And* the polyline pattern SHALL be non-null containing `Dash(15f)` and `Gap(15f)`.
• *Given* `MapFragmentWithTrackViewModel.uiState`,
• *When* an active navigated route ID is set in `routesRepository`,
• *Then* the matching route in `uiState.routes` SHALL have `isActiveNavigation == true`.
• *Given* `RouteDetailSheet` or `RoutesScreen`,
• *When* rendering `RouteOnMapScreen`,
• *Then* the route SHALL be composed with `isActiveNavigation == true`.

**Invariants**: Z-index stacking order, directional chevrons, and 100% test pass rate MUST NOT be broken.

### REQ-MAP-041: Restricting In-Ride Fork Route Candidate Matching to Active Selected Routes & Quiescent Short-Circuit [Verified]
- **Tests**: `TST-MAP-043`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ForkNavigationRepository.kt`, `ForkRouteMatcher.kt`
- **Rationale**: The system SHALL restrict in-ride fork-in-the-road route candidate matching in `ForkNavigationRepository.kt` and `ForkRouteMatcher.kt` to only evaluate routes that have been explicitly selected/activated by the athlete (`route.summary.isSelected == true`), and immediately short-circuit candidate matching in $O(1)$ when fewer than 2 active selected routes exist (ATT-2942, amending `REQ-MAP-031` and `REQ-MAP-038`):
1. *Active Selected Route Candidate Filtering (`ForkNavigationRepository.kt`)*:
• In `ForkNavigationRepository.onLocationChanged()`, candidate route matching SHALL only evaluate routes where `route.summary.isSelected == true`.
• Unselected routes in the local database (`route.summary.isSelected == false`) SHALL be completely ignored, preventing spurious fork decision alerts from unrelated historical routes sharing the departure corridor.
2. *O(1) Quiescent Short-Circuit for Insufficient Candidates*:
• If fewer than 2 active/selected routes exist in `routesRepository.allRoutes` (`selectedRoutes.size < 2`), `ForkNavigationRepository` SHALL immediately short-circuit in $O(1)$ without evaluating candidate search throttling, spatial bounding-box checks, or polyline projections.
• If a fork decision prompt is currently active (`_forkDecisionState.value != null`) when selected routes drop below 2 (e.g. route unselected mid-ride), the alert state SHALL immediately be cleared (`_forkDecisionState.value = null`).
3. *Parameterized Selection Enforcement in `ForkRouteMatcher.kt`*:
• `ForkRouteMatcher.findCandidateRoutes()` SHALL support parameter `requireSelected: Boolean = false`.
• When `requireSelected == true`, routes with `!route.summary.isSelected` SHALL be discarded in $O(1)$ before segment projections.
4. *Preservation of System Invariants*:
• Quiescent tracking throttling (`QUIESCENT_THROTTLE_INTERVAL_MS = 3000L`, `QUIESCENT_THROTTLE_DISTANCE_METERS = 20.0`), unthrottled 1 Hz active alert responsiveness (`REQ-MAP-038`), autonomous route snapping ($\\ge 50\\text{ m}$ past divergence), 1-tap manual route binding, and 100% test pass rate across the full test suite MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-031` (*In-Ride Fork-in-the-Road Route Selection & Decision Alerts*, Clauses 1 & 4) and `REQ-MAP-038` (*In-Ride Fork Route Detection Performance Optimization*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1955` (Sprint 2026-40.16) and Ticket `ATT-2873` (Sprint 2026-41.5).
3. *Root Reason for Existing Formulation*: In ATT-1955 and ATT-2873, `ForkNavigationRepository` scanned `allRoutes` under the assumption of small test libraries. In real-world usage, scanning hundreds of unselected routes triggered spurious fork alerts for old routes sharing initial road sections and consumed unnecessary CPU cycles.
4. *Preservation of Core Invariants*: Bounding-box pre-filtering, sport filtering, auto-binding, and 100% full-suite unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking session with 0 or 1 route selected in the route database,
• *When* the athlete travels along any road or trail,
• *Then* `ForkNavigationRepository` SHALL short-circuit candidate matching in $O(1)$ and emit zero fork alerts.
• *Given* an active workout tracking session where 2 routes (Route A and Route B) are selected, and an unselected Route C shares the departure corridor,
• *When* the athlete approaches the divergence point,
• *Then* `ForkNavigationRepository` and `ForkRouteMatcher` SHALL only evaluate Route A and Route B,
• *And* Route C SHALL NOT appear in the fork decision branches.
• *Given* an active fork decision prompt displayed in the Cockpit,
• *When* the active/selected routes drop below 2,
• *Then* the active fork alert state SHALL immediately be cleared and dismissed.

**Invariants**: Quiescent GPS throttling, autonomous snapping, 1-tap binding, and 100% unit test pass rate MUST NOT be broken.

### REQ-MAP-042: Calibratable Speed-Dependent Map Zoom Curve, Follow-Me Forward Lookahead Camera Padding & Pitch Tuning [Verified]
- **Tests**: `TST-MAP-044`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `ATrainingTrackerMap.kt`, `TuningPreferencesDataStore.kt`, `NavigationSection.kt`, `AdvancedTuningDialog.kt`
- **Rationale**: The system SHALL calibrate the speed-dependent map zoom curve in Follow-Me tracking navigation (`MapZoomFocus.FOLLOW_ME`), apply bottom camera content padding to anchor the rider in the lower third for forward road lookahead, and integrate user-configurable camera tuning parameters into `TuningConfig` and `AdvancedTuningDialog` (ATT-2946, amending `REQ-MAP-004`):
1. *Speed Unit Normalization & Linear Speed-Zoom Curve (`MapBehaviors.kt`)*:
• In `followMeController`, sensor telemetry speed supplied in $\text{m/s}$ SHALL be converted to $\text{km/h}$ via $\text{speedKmh} = \text{speedMps} \times 3.6\text{f}$.
• When `speedZoomEnabled` is true, the target camera zoom $Z_{\text{target}}$ SHALL scale linearly between base zoom $Z_{\text{base}}$ at $0\text{ km/h}$ and cruising zoom $Z_{\text{cruise}}$ at $20\text{ km/h}$: $\text{zoomSlope} = \frac{Z_{\text{base}} - Z_{\text{cruise}}}{20.0\text{f}}$, $Z_{\text{target}} = (Z_{\text{base}} - \text{zoomSlope} \times \text{speedKmh}).\text{coerceIn}(12.0\text{f}, 21.0\text{f})$.
• When `speedZoomEnabled` is false, $Z_{\text{target}} = Z_{\text{base}}.\text{coerceIn}(12.0\text{f}, 21.0\text{f})$, locking the camera firmly at the selected base zoom regardless of velocity.
2. *Forward Lookahead Bottom Content Padding (`ATrainingTrackerMap.kt`)*:
• In `ATrainingTrackerMap.kt`, the root map canvas SHALL be hosted inside `BoxWithConstraints`.
• When `zoomFocus == MapZoomFocus.FOLLOW_ME`, `GoogleMap` SHALL apply bottom content padding: $\text{paddingBottom} = \text{maxHeight} \times \frac{\text{mapFollowMeLookaheadPaddingPercent}}{100\text{f}}$, $\text{contentPadding} = \text{PaddingValues}(\text{bottom} = \text{paddingBottom})$, visually anchoring the rider in the lower third ($\approx 25\% - 35\%$ from bottom) and dedicating $\approx 65\% - 75\%$ of the viewport to the forward route corridor.
• When `zoomFocus != MapZoomFocus.FOLLOW_ME` (e.g. `EXPLICIT_BOUNDS`, `FIT_ALL`, `MANUAL`), bottom padding SHALL resolve to `0.dp` (`PaddingValues(0.dp)`).
3. *Calibratable 3D Camera Tilt Perspective*:
• `followMeController` SHALL apply `tilt(mapFollowMeTiltAngle.coerceIn(0f, 70f))` to the `CameraPosition.builder()`.
4. *DataStore & Advanced Tuning Integration (`TuningPreferencesDataStore.kt`, `TuningConfig.kt`)*:
• `TuningConfig` SHALL expose 5 new immutable properties: `mapFollowMeInitialZoom: Float = 20.0f` (range: $15.0\text{f} .. 21.0\text{f}$, step $0.5\text{f}$); `mapFollowMeSpeedZoomEnabled: Boolean = true`; `mapFollowMeCruisingZoom: Float = 18.0f` (range: $14.0\text{f} .. 19.5\text{f}$, step $0.5\text{f}$); `mapFollowMeTiltAngle: Float = 70.0f` (range: $0.0\text{f} .. 70.0\text{f}$, step $5.0\text{f}$); `mapFollowMeLookaheadPaddingPercent: Float = 30.0f` (range: $10.0\text{f} .. 50.0\text{f}$, step $5.0\text{f}$).
• All 5 preference keys registered in `ALL_KEYS` for atomic factory reset in `resetToDefaults()`.
5. *UI Settings Integration (`NavigationSection.kt`, `AdvancedTuningDialog.kt`)*:
• `NavigationSection.kt` SHALL render interactive controls for base zoom, speed-zoom toggle, cruising zoom, tilt angle, and forward lookahead padding.
• `TuningResetDefaultsButton` in `AdvancedTuningDialog.kt` resets all 5 parameters to factory defaults.
6. *9-Language Localization Parity*:
• String resources for all labels, descriptions, and value formatters defined across all 9 supported locales (EN, DE, ES, FR, IT, JA, NL, PL, PT) with zero missing entries.
7. *Preservation of System Invariants*:
• Low-pass filtered bearing stabilization (`REQ-MAP-003`), smooth camera animation via `cameraPositionState.animate(..., 400)`, manual user pan/zoom gestures and explicit route bounds framing (`REQ-MAP-022`), and 100% full clean-room unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-004` (*Zoom depending on speed: Wider context at speed, detail when slow*, ATT-437).
2. *Historical Origin & Commit Trace*: Initial follow-me camera prototype implementation in `followMeController`.
3. *Root Reason for Existing Formulation*: `followMeController` originally consumed `speed` directly in $\text{m/s}$, resulting in a negligible $0.56$ zoom level drop at $20\text{ km/h}$, with hardcoded $70^\circ$ tilt and centered rider anchor without lookahead padding.
4. *Preservation of Core Invariants*: Bearing smoothing, camera animation, manual zoom override, map snapshots, and Map DSL layer rendering remain 100% operational.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete riding with Follow-Me camera tracking active and default parameters ($Z_{\text{base}} = 20.0$, $Z_{\text{cruise}} = 18.0$ at $20\text{ km/h}$),
• *When* the athlete is stationary ($0\text{ km/h}$),
• *Then* the camera zoom is $20.0\text{f}$.
• *When* the athlete accelerates to $20\text{ km/h}$ ($5.56\text{ m/s}$),
• *Then* the camera zoom scales smoothly to $18.0\text{f}$.
• *Given* an athlete sets `mapFollowMeSpeedZoomEnabled = false` and `mapFollowMeInitialZoom = 19.0f`,
• *When* riding at varying speeds,
• *Then* the camera zoom remains locked at $19.0\text{f}$.
• *Given* `ATrainingTrackerMap` in `FOLLOW_ME` mode on a $400\text{dp}$ tall viewport with default $30\%$ padding,
• *Then* bottom content padding is $120\text{dp}$, anchoring the rider in the lower third.
• *Given* `ATrainingTrackerMap` in `FIT_ALL` or `EXPLICIT_BOUNDS` mode,
• *Then* bottom content padding is $0\text{dp}$.
• *Given* custom camera tuning in `AdvancedTuningDialog`,
• *When* tapping `TuningResetDefaultsButton`,
• *Then* all 5 camera parameters restore to defaults ($20.0\text{f}$, `true`, $18.0\text{f}$, $70.0\text{f}$, $30.0\text{f}$).

**Invariants**: Bearing smoothing, camera animation, manual zoom override, and 100% test pass rate MUST NOT be broken.

### REQ-NAV-043: In-Ride Fork Decision Alert Direction-Diversity Gating & False-Positive Suppression [Verified]
- **Tests**: `TST-NAV-045`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteDivergenceDetector.kt`
- **Rationale**: The system SHALL gate in-ride fork decision alerts behind relative direction diversity across candidate routes to eliminate false positives at junctions where all candidate routes follow the same relative directional heading (ATT-2964, amending `REQ-NAV-028`):
1. *Direction Diversity Gating (`RouteDivergenceDetector.kt`)*:
• In `RouteDivergenceDetector.detectDivergence()`, after calculating `branchOptions` and classifying each branch's relative `ForkDirection` (`LEFT`, `STRAIGHT`, `RIGHT`), the system SHALL compute the distinct directional set: `val distinctDirections = branchOptions.map { it.direction }.distinct()`..
• If `distinctDirections.size < 2`, `detectDivergence()` SHALL immediately return `null`, suppressing the in-ride fork alert..
2. *Decision Point Activation*:
• If `distinctDirections.size >= 2` (e.g. `STRAIGHT` and `RIGHT`, `LEFT` and `STRAIGHT`, or `LEFT` and `RIGHT`), `detectDivergence()` SHALL return the populated `ForkDecisionState` within the alert window (`ALERT_WINDOW_MIN_METERS < distanceToFork <= ALERT_WINDOW_MAX_METERS`)..
3. *Preservation of System Invariants*:
• Spatial separation thresholds (`DIVERGENCE_INITIATION_THRESHOLD_METERS = 15.0m`, `DIVERGENCE_SEPARATION_THRESHOLD_METERS = 40.0m`, `LOOKAHEAD_METERS = 600.0m`), angular relative classification ranges (`[-20, 20]` for `STRAIGHT`), active route candidate matching restriction (`REQ-MAP-041` / `ATT-2942`), and 100% clean-room test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-NAV-028` (*In-Ride Fork Route Candidate Matching and Divergence Detection*, Sprint 2026-41.2, ATT-2481).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-41.2 (`ATT-2481`).
3. *Root Reason for Existing Formulation*: The original detector relied solely on physical separation exceeding 40m without evaluating whether candidate routes actually branched in diverging directions.
4. *Preservation of Core Invariants*: Genuine multi-direction splits, spatial threshold checks, and corridor projection tolerances remain 100% functional.

**Acceptance Criteria (Given-When-Then)**:
• *Given* two or more candidate routes that physically diverge by > 40m ahead,
• *When* all candidate routes evaluate to the exact same `ForkDirection` (e.g. all `STRAIGHT`),
• *Then* `RouteDivergenceDetector.detectDivergence()` returns `null` and no fork decision prompt is shown.
• *Given* candidate routes that diverge ahead into at least two distinct `ForkDirection`s (e.g. one `STRAIGHT` and one `RIGHT`),
• *When* approaching within 300m of the divergence vertex,
• *Then* `RouteDivergenceDetector.detectDivergence()` returns a valid `ForkDecisionState` and the fork decision card is presented in the HUD.

**Invariants**: Lookahead distances, separation thresholds, angular direction classification math, and 100% test pass rate MUST NOT be broken.

### REQ-MAP-044: Forward Lookahead Camera Top Content Padding Inversion & Settings Zoom Directional Guidance [Verified]
- **Tests**: `TST-MAP-046`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ATrainingTrackerMap.kt`, `NavigationSection.kt`, `strings.xml`
- **Rationale**: The system SHALL correct the Google Maps camera content padding in `ATrainingTrackerMap.kt` to apply top content padding during follow-me navigation (`MapZoomFocus.FOLLOW_ME`), anchoring the athlete marker in the lower third of the display to maximize forward road visibility, and SHALL clarify the zoom level direction on camera sliders in Advanced Settings across all 9 supported application locales (ATT-3054, amending `REQ-MAP-042` and `REQ-MAP-004`):
1. *Forward Lookahead Top Content Padding (`ATrainingTrackerMap.kt`)*:
• In `ATrainingTrackerMap.kt`, the root map canvas SHALL be hosted inside `BoxWithConstraints`.
• When `zoomFocus == MapZoomFocus.FOLLOW_ME`, `GoogleMap` SHALL apply top content padding: $\text{topPadding} = \text{maxHeight} \times \frac{\text{tuningConfig.mapFollowMeLookaheadPaddingPercent}}{100\text{f}}$, $\text{contentPadding} = \text{PaddingValues}(\text{top} = \text{topPadding})$, visually shifting the camera focal point downwards into the lower third ($\approx 25\% - 35\%$ from bottom) and dedicating $\approx 65\% - 75\%$ of the viewport to the forward route corridor.
• When `zoomFocus != MapZoomFocus.FOLLOW_ME` (e.g. `EXPLICIT_BOUNDS`, `FIT_ALL`, `MANUAL`), top padding SHALL resolve to `0.dp` (`PaddingValues(0.dp)`).
• Bottom content padding SHALL be `0.dp` across all modes.
2. *Directional Clarity for Map Camera Zoom Settings (`NavigationSection.kt`, `strings.xml`)*:
• The helper text for Follow-Me Base Zoom (`tuning_map_base_zoom_desc`) and Cruising Speed Zoom (`tuning_map_cruising_zoom_desc`) SHALL explicitly clarify that a higher numerical value corresponds to a closer zoom level.
• The lookahead padding setting title (`tuning_map_lookahead_padding_title`) and helper text (`tuning_map_lookahead_padding_desc`) SHALL be updated to remove misleading "Bottom" references, standardizing on *Forward Lookahead Padding* across all 9 supported languages.
3. *9-Language Localization Parity*:
• All string tokens (`tuning_map_base_zoom_desc`, `tuning_map_cruising_zoom_desc`, `tuning_map_lookahead_padding_title`, `tuning_map_lookahead_padding_desc`) MUST exist and contain non-empty translations with 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.
4. *Preservation of System Invariants*:
• Linear speed-dependent zoom scaling (`REQ-MAP-042`), low-pass filtered bearing stabilization (`REQ-MAP-003`), 3D tilt pitch angle, DataStore persistence and atomic reset (`resetToDefaults()`), explicit route bounds framing (`REQ-MAP-022`), and 100% full clean-room unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-042` (*Calibratable Speed-Dependent Map Zoom Curve, Follow-Me Forward Lookahead Camera Padding & Pitch Tuning*, ATT-2946) and `REQ-MAP-004` (*Zoom depending on speed*, ATT-437).
2. *Historical Origin & Commit Trace*: Introduced in commit `d8177e06` (`ATT-2946`).
3. *Root Reason for Existing Formulation*: In ATT-2946, the author mistakenly applied `bottom = bottomPadding` under the assumption that bottom padding positions the rider at the bottom. In Google Maps camera geometry, bottom padding shifts the focal center upwards, pushing the rider to the top of the screen beneath telemetry HUD overlays.
4. *Preservation of Core Invariants*: Velocity-dependent zoom scaling, camera animation duration, bearing smoothing, manual zoom override, and full-suite test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ATrainingTrackerMap` in `FOLLOW_ME` mode on an $800\text{dp}$ tall viewport with default $30\%$ padding,
• *When* `contentPadding` is calculated,
• *Then* top padding is $240\text{dp}$ and bottom padding is $0\text{dp}$, anchoring the rider in the lower third.
• *Given* `ATrainingTrackerMap` in `FIT_ALL` or `EXPLICIT_BOUNDS` mode,
• *When* `contentPadding` is evaluated,
• *Then* top padding is $0\text{dp}$ and bottom padding is $0\text{dp}$.
• *Given* an athlete viewing Map Camera settings in `NavigationSection`,
• *When* inspecting the helper copy for Base Zoom and Cruising Zoom,
• *Then* the copy explicitly informs the athlete that higher numerical values mean closer zoom.
• *Given* the lookahead padding slider in `NavigationSection`,
• *When* displayed on screen,
• *Then* the title reads "Forward Lookahead Padding" without contradictory "Bottom" phrasing.
• *Given* the 9 supported application locales,
• *When* running localization and unit test suites,
• *Then* 100% of string keys exist and 100% of unit tests pass with zero regressions.

**Invariants**: Linear speed-dependent zoom scaling, bearing smoothing, tilt pitch, DataStore persistence, and 100% test pass rate MUST NOT be broken.

### REQ-MAP-045: Automatic Active Workout Sport Type Synchronization on Route Selection (Bike / Run) [Verified]
- **Tests**: `TST-MAP-047`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteSelectorViewModel.kt`, `TrackingTabsScreen.kt`, `BANALServiceRepository.kt`
- **Rationale**: The system SHALL automatically synchronize the active workout sport type in `BANALServiceRepository` and `BANALService` whenever an athlete selects a route tagged as Cycling / Bike or Running, eliminating manual sport switching friction when preparing or navigating workouts (ATT-3092, amending and complementing `REQ-UI-280` and `REQ-TRK-001`):
1. *Automatic Sport Synchronization on Route Selection (`RouteSelectorViewModel.kt`)*:
• In `RouteSelectorViewModel.selectRoute(routeId: Long)`, after invoking `routesRepository.setActiveNavigatedRoute(routeId)`, the system SHALL look up the selected route by `routeId` in `routesRepository.allRoutes.value`.
• If `route.summary.bSportType == BSportType.BIKE`, `RouteSelectorViewModel` SHALL invoke `banalServiceRepository?.setUserSelectedSportType(BSportType.BIKE)`.
• If `route.summary.bSportType == BSportType.RUN`, `RouteSelectorViewModel` SHALL invoke `banalServiceRepository?.setUserSelectedSportType(BSportType.RUN)`.
• If `route.summary.bSportType == BSportType.UNKNOWN` or `BSportType.CONFLICT`, `RouteSelectorViewModel` SHALL NOT modify the active workout sport type, strictly preserving the athlete's current sport selection.
2. *Auto-Detected Candidate Route Sport Synchronization*:
• In `RouteSelectorViewModel.activateCandidate(routeId: Long)`, candidate route activation SHALL delegate to `selectRoute(routeId)`, guaranteeing identical automatic sport type synchronization when accepting an auto-detected candidate route.
3. *Decoupled Route Clearing / Stop Preservation*:
• Invoking `stopRoute()` or `clearRoute()` in `RouteSelectorViewModel` SHALL clear the active navigated route (`setActiveNavigatedRoute(null)`) but SHALL NOT alter or reset the active workout sport type.
4. *Immediate State Flow Emission (`BANALServiceRepository.kt`)*:
• In `BANALServiceRepository.setUserSelectedSportType(bSportType: BSportType)`, the repository SHALL immediately assign `_bSportType.value = bSportType` in addition to invoking `_serviceBinder.value?.setUserSelectedSportType(bSportType)`, guaranteeing instantaneous reactive UI update without 1-second background sync lag.
5. *Tracking Screen Wiring (`TrackingTabsScreen.kt`)*:
• In `TrackingTabsScreen.kt`, the `RouteSelectorViewModel` factory SHALL provide `banalServiceRepository = controlViewModel.banalServiceRepository`.
6. *Preservation of System Invariants*:
• Dynamic sensor scanning on sport changes (`startSearchWhenUserChangesSport`), proximity route ranking, radius filtering, and 100% full clean-room unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends and complements `REQ-UI-280` (*Streamlined Route Selector: Removal of Sort Tabs and Pinned Heimweg Card in Favor of Proximity-Recency Ranking*, ATT-2459) and `REQ-TRK-001` / `REQ-UI-259` (*Sport Type Selection in Control Tracking*).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-41.1 (`ATT-2459`, commit `3168d18b`). Route selection originally decoupled navigation polyline binding from the workout sport state machine.
3. *Root Reason for Existing Formulation*: Originally, sport selection was manually controlled exclusively on the Control tracking tab. However, because routes contain definitive sport classification (`bSportType`), requiring manual sport switching after selecting a bike or run route created unnecessary friction and risk of wrong sport tracking.
4. *Preservation of Core Invariants*: Routes with `UNKNOWN` or `CONFLICT` sport types must never override active sport; clearing routes must never reset sport; full-suite test pass rate remains strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the athlete is on the tracking screen with sport set to `UNKNOWN` or `RUN`,
• *When* the athlete selects a route with `bSportType == BSportType.BIKE` from `RouteSelectorSheet` or auto-detection,
• *Then* `banalServiceRepository.bSportType` automatically transitions to `BSportType.BIKE`,
• *And* `BANALService.setUserSelectedSportType(BSportType.BIKE)` is called.
• *Given* the athlete on the tracking screen with sport set to `BIKE`,
• *When* the athlete selects a route with `bSportType == BSportType.RUN`,
• *Then* `banalServiceRepository.bSportType` automatically transitions to `BSportType.RUN`.
• *Given* an active workout tracking session with a selected sport,
• *When* the athlete selects a route with `bSportType == BSportType.UNKNOWN` or `CONFLICT`,
• *Then* the active workout sport type remains completely unchanged.
• *Given* an active navigated route,
• *When* the athlete stops or clears the route (`stopRoute()`),
• *Then* the active workout sport type remains completely unchanged.

**Invariants**: Dynamic sensor search, route ranking, candidate auto-detection, and 100% test pass rate MUST NOT be broken.

### REQ-MAP-046: Unified Viewport Anchor Authority for Follow-Me Map Tracking & Analytical Forward Lookahead Calculation [Verified]
- **Tests**: `TST-MAP-048`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `ATrainingTrackerMap.kt`
- **Rationale**: The system SHALL unify camera positioning, forward lookahead offset calculation, and viewport padding under a single spatial authority in `followMeController` (`MapBehaviors.kt`), eliminating competing Google Maps layout recentering loops and camera oscillation jitter during active workout tracking (ATT-3102, amending `REQ-MAP-044` and `REQ-MAP-042` under Rule 33):
1. *Unified Viewport Anchor Authority (`MapBehaviors.kt`)*:
• The map camera controller (`followMeController`) SHALL be the single spatial authority governing camera target, bearing smoothing, speed-dependent zoom, and 3D pitch tilt in `MapZoomFocus.FOLLOW_ME` mode.
• In `followMeController`, forward lookahead SHALL be computed analytically by projecting the camera focal target coordinate ahead of the athlete along `filteredBearing` based on `tuningConfig.mapFollowMeLookaheadPaddingPercent`, viewport height, and map zoom level.
• Target projection math: $\text{offsetFraction} = (\text{lookaheadPaddingPercent} / 100\text{f}) \times 0.5\text{f}$, $\text{metersPerDp} = (156543.03392 \times \cos(\text{latRad})) / 2^{\text{targetZoom}}$, $\text{offsetMeters} = \text{viewportHeightDp} \times \text{offsetFraction} \times \text{metersPerDp}$, $\mathbf{x}_{\text{target}} = \text{SphericalUtil.computeOffset}(\text{currentLocation}, \text{offsetMeters}, \text{filteredBearing})$.
2. *Decoupling of GoogleMap Content Padding (`ATrainingTrackerMap.kt`)*:
• In `ATrainingTrackerMap.kt`, during `MapZoomFocus.FOLLOW_ME` mode, `GoogleMap` SHALL receive `contentPadding = PaddingValues(0.dp)`, completely eliminating competing layout recentering loops between Google Maps native padding and `cameraPositionState.animate(...)`.
• `BoxWithConstraints` SHALL pass `maxHeight.value` as `viewportHeightDp` and `tuningConfig.mapFollowMeLookaheadPaddingPercent` as `lookaheadPaddingPercent` to `followMeController`.
3. *Smooth Camera Animation & Zero-Jitter Invariant*:
• When a new GPS coordinate arrives, `followMeController` SHALL animate the camera to `CameraPosition.builder().target(target).bearing(filteredBearing).zoom(targetZoom).tilt(effectiveTilt).build()`.
• The camera SHALL stably anchor the athlete marker at the lower third (~35% from bottom / ~65% from top) without oscillating or jumping to the physical screen center (50% Y).
4. *Preservation of Non-Follow-Me Modes & System Invariants*:
• In non-Follow-Me modes (`EXPLICIT_BOUNDS`, `TRACK_AND_MARKERS`, `LOCAL_SEGMENTS`, `FIT_PRIMARY`), `followMeController` SHALL remain inactive and `contentPadding` SHALL remain `0.dp`.
• Speed zoom calibration ($0\text{ km/h} \to 20.0$, $20\text{ km/h} \to 18.0$), bearing smoothing ($\alpha = 0.15$), pitch angle ($0^\circ - 70^\circ$), DataStore preference persistence, and 100% full clean-room unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-044` (*Forward Lookahead Camera Top Content Padding Inversion*, Sprint 2026-41.7, ATT-3054) and `REQ-MAP-042` (*Calibratable Speed-Dependent Map Zoom Curve, Follow-Me Forward Lookahead Camera Padding & Pitch Tuning*, Sprint 2026-41.6, ATT-2946).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-41.6 (`ATT-2946`, commit `d8177e06`) and modified in Sprint 2026-41.7 (`ATT-3054`, commit `8cdc39f0`).
3. *Root Reason for Existing Formulation*: ATT-3054 inverted bottom padding to top padding on `GoogleMap` to shift the camera center downward. However, `CameraPosition.builder().target(currentLocation)` in `followMeController` always centers the camera target at the unpadded physical screen center (50% Y), while Google Maps native padding shifts it downward (65% Y). This caused a continuous 1 Hz oscillation between center and lower third on every GPS update.
4. *Preservation of Core Invariants*: Stable rider positioning in lower third, speed-dependent zoom curve, tilt pitch, DataStore tuning preferences, and 100% test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking session in `FOLLOW_ME` mode,
• *When* GPS telemetry updates are received at 1 Hz,
• *Then* `followMeController` animates the camera target to $\mathbf{x}_{\text{target}}$ ahead of the athlete along `filteredBearing`,
• *And* the athlete marker remains stably positioned at the lower third without oscillating to the viewport center.
• *Given* `GoogleMap` in `FOLLOW_ME` mode in `ATrainingTrackerMap.kt`,
• *When* inspecting `contentPadding`,
• *Then* `contentPadding` evaluates to `PaddingValues(0.dp)`.
• *Given* `tuningConfig.mapFollowMeLookaheadPaddingPercent` configured in Settings,
• *When* the athlete adjusts the slider,
• *Then* `followMeController` dynamically scales the forward lookahead ground offset accordingly.
• *Given* non-Follow-Me modes (`EXPLICIT_BOUNDS`, `TRACK_AND_MARKERS`),
• *When* rendered,
• *Then* `contentPadding` remains `0.dp` and `MapBoundsController` governs camera framing.

**Invariants**: Single spatial authority (Rule 33), speed zoom curve, bearing smoothing, pitch angle, DataStore settings, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-MAP-047: Continuous Linear Polyline Projection & Progress Metric Interpolation for Live Climbs [Verified]
- **Tests**: `TST-MAP-049`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LiveClimbsRepository.kt`, `LiveClimbsRepositoryTest.kt`
- **Rationale**: The system SHALL project the athlete's real-time GPS position orthogonally onto polyline segments of the active climb path and continuously interpolate distance, altitude, progress fraction, and instantaneous gradient to prevent UI stutter and eliminate false off-route cancellations between sparse trackpoints (ATT-3174, amending `REQ-MAP-027` and aligning with Design Guidelines §2.4):
1. *Continuous Orthogonal Segment Projection (`LiveClimbsRepository.kt`)*:
• For each consecutive polyline segment $[P_i, P_{i+1}]$ in `path` ($i = 0 \dots \text{path.size} - 2$):
- Compute the segment vector $\vec{v} = (\Delta \text{lat}, \Delta \text{lng}) = (P_{i+1}.\text{lat} - P_i.\text{lat}, P_{i+1}.\text{lng} - P_i.\text{lng})$.
- Compute segment squared Euclidean length $L^2 = \Delta \text{lat}^2 + \Delta \text{lng}^2$.
- If $L^2 > 0.0$, compute the scalar projection parameter $t = \frac{(\text{location.lat} - P_i.\text{lat})\Delta \text{lat} + (\text{location.lng} - P_i.\text{lng})\Delta \text{lng}}{L^2}$ clamped to $[0.0, 1.0]$; otherwise $t = 0.0$.
- Derive projected coordinate $P_{\text{proj}} = (\text{projLat}, \text{projLng}) = (P_i.\text{lat} + t \times \Delta \text{lat}, P_i.\text{lng} + t \times \Delta \text{lng})$.
- Measure geodesic cross-track distance between athlete $(\text{location.lat}, \text{location.lng})$ and $P_{\text{proj}}$ using `Location.distanceBetween`.
- Identify the optimal segment index $i$ and scalar $t$ that minimize cross-track distance across all segments.
2. *Cross-Track Off-Route Protection*:
• The off-route check SHALL evaluate the minimum cross-track distance to the projected polyline point against `CLIMB_OFF_ROUTE_THRESHOLD_METERS` (100.0m).
• If $\min(\text{crossTrackDist}) > \text{CLIMB\_OFF\_ROUTE\_THRESHOLD\_METERS}$, `processLocation()` SHALL return `null` (off climb).
• When riding along a straight road with sparse vertices (e.g. 180m apart), an athlete traveling on-segment SHALL NOT be falsely marked off-route.
3. *Continuous Telemetry & Progress Interpolation*:
• Using the optimal segment $[P_i, P_{i+1}]$ and scalar $t$, the system SHALL compute:
- $\text{completedDist} = ((P_i.\text{distance} - \text{path.first().distance}) + t \times (P_{i+1}.\text{distance} - P_i.\text{distance})).\text{coerceAtLeast}(0.0)$
- $\text{remainingDist} = (\text{climb.distanceMeters} - \text{completedDist}).\text{coerceAtLeast}(0.0)$
- $\text{currentAlt} = P_i.\text{altitude} + t \times (P_{i+1}.\text{altitude} - P_i.\text{altitude})$
- $\text{remainingGain} = (\text{summitAlt} - \text{currentAlt}).\text{coerceAtLeast}(0.0)$
- $\text{progressFraction} = (\text{completedDist} / \text{climb.distanceMeters}).\text{coerceIn}(0.0, 1.0).\text{toFloat}()$
- $\text{currentGradePercent} = \text{if } (P_{i+1}.\text{distance} - P_i.\text{distance} > 0.0) \frac{P_{i+1}.\text{altitude} - P_i.\text{altitude}}{P_{i+1}.\text{distance} - P_i.\text{distance}} \times 100.0 \text{ else } \text{climb.avgGradePercent}$
4. *Single-Point Geometry Fallback*:
• If `path.size < 2`, the system SHALL fall back to discrete vertex evaluation at $P_0$, using geodesic distance to $P_0$ for off-route check, $P_0.\text{altitude}$, and $\text{completedDist} = 0.0$.
5. *Preservation of System Invariants*:
• Summit gate detection (`CLIMB_SUMMIT_GATE_THRESHOLD_METERS = 35.0m`), start gate detection (`CLIMB_START_GATE_THRESHOLD_METERS = 30.0m`), approach detection (`CLIMB_APPROACH_THRESHOLD_METERS = 250.0m`), approach bearing tolerance ($\le 60^\circ$), and 100% full clean-room unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-027` (*ClimbPro Real-Time Live Climb Cockpit Sheet with Dynamically Colored Gradient Profile & Elevation Pacing*, Sprint 2026-40.14, ATT-1281) and aligns with `docs/design_guidelines.md` §2.4.
2. *Historical Origin & Commit Trace*: Sprint 2026-40.14 (`ATT-1281`). The initial engine implementation adopted nearest-neighbor discrete vertex lookup for simplicity and minimum CPU overhead. Refined in Sprint 2026-41.7 (`ATT-2947`, `REQ-UI-328`) and Sprint 2026-41.8 (`ATT-3103`, `REQ-UI-341`), focusing on UI layout, typography, and `@Preview` tooling.
3. *Root Reason for Existing Formulation*: Nearest-neighbor discrete vertex snapping was implemented as a minimum viable progress tracking solution. Field testing on high-resolution displays (Google Pixel 10) demonstrated that on sparse tracks (50m–200m trackpoint spacing), telemetry metrics (remaining distance, elevation gain, current gradient) and the elevation profile rider indicator pin freeze and jump discontinuously, giving the impression of GPS lag or frozen UI. Furthermore, computing distance against discrete vertices rather than polyline segments left riders vulnerable to false 100m off-route cancellations between distant vertices.
4. *Preservation of Core Invariants*: Summit gate threshold (35m), start gate threshold (30m), approach bearing tolerance ($\le 60^\circ$), off-route threshold (100m cross-track), and full clean-room unit test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active live climb with sparse trackpoints 500m apart (vertex 0 at 0m, vertex 1 at 500m),
• *When* the athlete is located at the 250m midpoint (50% progress),
• *Then* `completedDist` evaluates to 250.0m (not 0.0m or 500.0m), `progressFraction` evaluates to 0.5f, and `currentAlt` is interpolated smoothly between base and summit.
• *Given* an athlete traveling along a road segment between two vertices spaced 180m apart,
• *When* the athlete is at the 90m midpoint 10m perpendicular to the segment (cross-track distance 10m, vertex distance 90.5m),
• *Then* `processLocation()` evaluates cross-track distance as 10m and retains the climb as active (does not trigger false off-route cancellation).
• *Given* an athlete who deviates > 100m perpendicular to all polyline segments of the climb,
• *When* `processLocation()` is called,
• *Then* `processLocation()` returns `null`, cleanly dismissing the off-route climb.
• *Given* a single-point climb path (`path.size == 1`),
• *When* `processLocation()` is evaluated,
• *Then* the engine falls back safely to $P_0$ without throwing an `IndexOutOfBoundsException`.

**Invariants**: Gate thresholds, approach bearing checks, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-MAP-048: Follow-Me Camera Target Forward Lookahead Projection Scaling, Tilt Foreshortening Compensation & Settings Scale Direction Transparency [Verified]
- **Tests**: `TST-MAP-050`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `strings.xml` (all 9 locales)
- **Rationale**: The system SHALL scale and project the forward lookahead camera target coordinate in `calculateFollowMeCameraTarget` (`MapBehaviors.kt`) such that adjusting the "Vorausschau-Kameraabstand" (*Forward Lookahead Padding*) slider produces a proportional, visually distinct shift of the athlete marker between screen center and lower viewport across all camera tilt angles, compensating for 3D perspective tilt foreshortening and providing explanatory scale direction in user settings (ATT-3171, amending `REQ-MAP-046` and aligning with Design Guidelines §3.1 & §6.1):
1. *Analytical Forward Lookahead Projection Calibration (`MapBehaviors.kt`)*:
• `calculateFollowMeCameraTarget` SHALL accept `tiltAngle: Float = 0f`.
• The offset fraction calculation SHALL scale as: $\text{offsetFraction} = (\text{lookaheadPaddingPercent} / 100\text{f}) \times 0.6\text{f}$, mapping slider values from $10\% \dots 50\%$ to $6\% \dots 30\%$ of viewport height (anchoring the marker from $56\%$ Y just below center to $80\%$ Y in the lower cockpit, with the $30\%$ default anchoring at $68\%$ Y in the canonical lower third).
2. *Perspective Tilt Foreshortening Compensation (`MapBehaviors.kt`)*:
• The ground offset projection SHALL compensate for 3D perspective pitch tilt foreshortening: $\text{tiltFactor} = \cos(\text{Math.toRadians(tiltAngle.toDouble().coerceIn(0.0, 70.0))).toFloat().coerceAtLeast(0.34f)}$, $\text{offsetMeters} = (\text{viewportHeightDp} \times \text{offsetFraction} \times \text{metersPerDp}) / \text{tiltFactor}$.
• At $\text{tiltAngle} = 70^\circ$, $\text{tiltFactor} \approx 0.342$, scaling ground offset by $\approx 2.92\times$ so that when Google Maps renders the 3D perspective camera, the on-screen displacement matches the intended fraction of viewport height.
3. *Follow-Me Controller Delegation (`MapBehaviors.kt`)*:
• `followMeController` SHALL pass `tiltAngle = effectiveTilt` into `calculateFollowMeCameraTarget`.
4. *Settings Scale Direction Transparency (Design Guidelines §3.1)*:
• In accordance with Design Guidelines §3.1, `tuning_map_lookahead_padding_desc` SHALL explicitly state physical scale direction across all 9 supported locales ("higher value = rider further down / more road ahead" / "höherer Wert = Fahrer weiter unten / mehr Vorausschau").
5. *Preservation of System Invariants*:
• Single spatial authority (Rule 33 / Design Guidelines §6.1) without competing Google Maps content padding MUST be strictly preserved.
• Bearing low-pass filter smoothing ($\alpha = 0.15$), speed-dependent zoom curve, DataStore preference schema and defaults ($30\%$), and 100% full clean-room unit test pass rate MUST be strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-046` (*Unified Viewport Anchor Authority for Follow-Me Map Tracking*, Sprint 2026-41.8, ATT-3102).
2. *Historical Origin & Commit Trace*: Introduced in Sprint 2026-41.8 (`ATT-3102`, commit `611d3781`).
3. *Root Reason for Existing Formulation*: In ATT-3102, forward lookahead was decoupled from Google Maps content padding to eliminate 1 Hz camera jitter. To approximate the old 15% midpoint shift, the developer used `* 0.5f`. However, `tiltAngle` was omitted from `calculateFollowMeCameraTarget`, and under default 70° tilt (`DEFAULT_MAP_FOLLOW_ME_TILT_ANGLE = 70.0f`), perspective foreshortening ($\cos(70^\circ) \approx 0.342$) squashed the displacement to ~6.8% of the screen across the entire 10%–50% slider range, making adjustments imperceptible.
4. *Preservation of Core Invariants*: Single spatial authority, smooth bearing filtering, speed-dependent zoom, and 100% clean-room test pass rate remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active workout tracking session in `FOLLOW_ME` mode with a 600dp viewport at zoom 18f,
• *When* `lookaheadPaddingPercent` is increased from 10% to 30% and to 50%,
• *Then* the calculated ground offset distance in meters SHALL scale strictly proportionally (5x from 10% to 50%, and 3x from 10% to 30%).
• *Given* a fixed `lookaheadPaddingPercent = 30f` and viewport height of 600dp,
• *When* `tiltAngle` is 70°,
• *Then* the calculated ground offset distance in meters SHALL be scaled up by approximately $2.92\times$ relative to `tiltAngle = 0°`, compensating for 3D perspective foreshortening.
• *Given* `calculateFollowMeCameraTarget` invoked with extreme tilt angles (e.g. 90° or negative angles),
• *When* evaluating the tilt compensation factor,
• *Then* `tiltAngle` SHALL be safely coerced to $[0^\circ, 70^\circ]$ and `tiltFactor` SHALL be clamped to $\ge 0.34\text{f}$.
• *Given* `followMeController` executing during workout tracking,
• *When* invoking `calculateFollowMeCameraTarget`,
• *Then* `followMeController` SHALL pass `tiltAngle = effectiveTilt`.
• *Given* all 9 supported application locales,
• *When* inspecting `tuning_map_lookahead_padding_desc`,
• *Then* each locale SHALL include the explicit scale direction indicator with zero missing entries.

**Invariants**: Single spatial authority, speed zoom curve, bearing smoothing, pitch angle, DataStore settings, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-GEO-001: Unified Polyline Progress Tracking Engine with Directional Virtual Gates and Orthogonal Segment Projection [Verified]
- **Tests**: `TST-GEO-001`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
• Off-track deviation SHALL trigger when minimum cross-track error $D_{\text{cross}} > D_{\text{offTrack}}$ (default $50\text{m}$ for segments, $100\text{m}$ for climbs), resetting state to `FAR_FAR_AWAY`.
6. *Repository Delegation & Migration*:
• `LiveSegmentsRepository.kt` SHALL delegate gate creation, gate crossing, and polyline projection to `PolylineProgressTracker`, replacing raw odometer subtraction ($D_{\text{current}} - D_{\text{start}}$) with orthogonal along-track distance.
• `LiveClimbsRepository.kt` SHALL delegate start/summit gate detection and orthogonal projection to `PolylineProgressTracker`, replacing radial circles with directional virtual gates.
7. *Preservation of Domain Models & Invariants*:
• Segment-specific telemetry (PR comparison, time delta, elapsed time) and Climb-specific telemetry (remaining ascent, climb category, route sequencing) MUST remain intact.
• Multi-track candidate concurrency in `LiveSegmentsRepository` and active route vs free-riding climb detection in `LiveClimbsRepository` MUST NOT be altered.
• 100% clean-room unit regression test suite pass rate.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-LIV-001` (*Detect segments using "Gates" and cross-products*), `REQ-LIV-002` (*Real-time progress on starred Strava segments*), `REQ-LIV-004` (*Filter segments by bearing alignment*), `REQ-MAP-027` (*ClimbPro Real-Time Live Climb Cockpit Sheet*), and `REQ-MAP-047` (*Continuous Linear Polyline Projection for Live Climbs*).
2. *Historical Origin & Commit Trace*: Sprint 2026-40.14 (`ATT-1281`), Sprint 2026-41.9 (`ATT-3174`), Sprint 2026-41.10 (`ATT-3266`).
3. *Root Reason for Existing Formulation*: Climbs and Segments were delivered under separate feature epics with divergent math (odometer subtraction vs orthogonal projection, radial circles vs virtual gates).
4. *Preservation of Core Invariants*: Starred segment PR pacing, ClimbPro elevation profile, rider marker progress fraction, and 100% clean-room test pass rate remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete approaching a virtual start or finish gate,
• *When* crossing the gate line in the correct track heading direction,
• *Then* `PolylineProgressTracker` detects the crossing via cross-product sign flip and transitions state cleanly.
• *Given* an athlete riding on a parallel switchback near the gate,
• *When* location updates are evaluated,
• *Then* the gate is NOT triggered unless the perpendicular line is physically crossed in the designated direction.
• *Given* an athlete traveling along a live segment or climb,
• *When* GPS fixes arrive,
• *Then* progress is projected orthogonally onto the polyline, providing accurate along-track distance and cross-track error independent of odometer drift.
• *Given* an athlete approaching the finish or summit gate within finish threshold,
• *When* remaining distance is computed,
• *Then* $\lambda$-blending produces a smooth, continuous decrease reaching exactly $0.0\text{m}$ at the finish line.
• *Given* an athlete on a segment or climb who turns away onto another road ($D_{\text{cross}} > D_{\text{offTrack}}$),
• *When* tracking updates,
• *Then* the tracker immediately disengages and reverts state to `FAR_FAR_AWAY`.
• *Given* the automated test suite,
• *When* `LiveClimbsRepositoryTest`, `LiveSegmentsRepositoryTest`, `PolylineProgressTrackerTest`, and full application regression tests execute,
• *Then* 100% of tests pass with 0 failures.

**Invariants**: Starred segment PR comparison, ClimbPro live profile, rider pin tracking, and 100% clean-room test pass rate MUST NOT be broken.
- **Implementation**: \Delta\theta
- **Rationale**: The system SHALL extract and maintain a unified, reusable `PolylineProgressTracker` engine in `com.atrainingtracker.trainingtracker.geo` and delegate polyline tracking from both `LiveSegmentsRepository` and `LiveClimbsRepository` (ATT-3266, amending `REQ-LIV-001`, `REQ-LIV-002`, `REQ-LIV-004`, `REQ-MAP-027`, and `REQ-MAP-047`):
1. *Unified PolylineProgressTracker Engine Architecture*:
• The system SHALL define `PolylineProgressTracker` in package `com.atrainingtracker.trainingtracker.geo` as a pure-Kotlin utility decoupled from Android framework dependencies and database persistence.
• Core domain models SHALL include: `PolylineGate` (directional perpendicular virtual gate with endpoints $A, B$, reference forward point $N$, reference cross-product, and configurable gate distance threshold); `PolylineProjection` (projected point, optimal segment index, segment parameter $t \in [0, 1]$, along-track completed distance, cross-track error in meters, progress fraction $\in [0f, 1f]$, interpolated altitude, and instantaneous grade percentage); `PolylineTrackingState` (`FAR_FAR_AWAY`, `APPROACHING`, `ON_TRACK`, `FINISHED`).
2. *Directional Virtual Gate Crossing via 2D Vector Cross-Products*:
• For any polyline entry or exit, `PolylineProgressTracker` SHALL construct virtual gates perpendicular to the track entry vector ($[P_0, P_{\text{sample}}]$) and exit vector ($[P_{\text{last}-\text{sample}}, P_{\text{last}}]$).
• Gate crossing SHALL be evaluated via 2D vector cross-product: $\text{cross}(A, B, C) = (B_{\text{lat}} - A_{\text{lat}})(C_{\text{lng}} - A_{\text{lng}}) - (B_{\text{lng}} - A_{\text{lng}})(C_{\text{lat}} - A_{\text{lat}})$.
• A gate crossing event SHALL trigger if and only if: (a) Current location is within gate distance threshold ($D \le D_{\text{gate}}$); (b) Cross-product sign has flipped relative to the previous fix: $\text{sign}(\text{currCross}) \ne \text{sign}(\text{prevCross})$; (c) Cross-product sign matches the forward trajectory reference: $\text{sign}(\text{currCross}) == \text{sign}(\text{refCross})$ (for start gate) or $\text{sign}(\text{currCross}) \ne \text{sign}(\text{refCross})$ (for finish gate).
• Radial entry without cross-product sign flip (e.g. parallel pass or hairpin approach) SHALL NOT trigger gate crossing.
3. *Continuous Orthogonal Segment Projection & 3D Telemetry*:
• For an athlete at coordinate $L$, the engine SHALL project $L$ orthogonally onto each consecutive polyline segment $[P_i, P_{i+1}]$ using scalar parameter: $u = \frac{(L_{\text{lat}} - P_{i.\text{lat}})\Delta\text{lat} + (L_{\text{lng}} - P_{i.\text{lng}})\Delta\text{lng}}{\Delta\text{lat}^2 + \Delta\text{lng}^2}, \quad t = \text{coerceIn}(u, 0.0, 1.0)$.
• The engine SHALL select the segment index $i$ and scalar $t$ that minimize geodesic cross-track distance $D_{\text{cross}}$.
• Along-track completed distance SHALL evaluate to: $D_{\text{completed}} = (P_i.\text{distance} - P_{\text{first}}.\text{distance}) + t \times (P_{i+1}.\text{distance} - P_i.\text{distance})$.
• Altitude and grade SHALL interpolate continuously along the optimal segment: $\text{alt} = P_i.\text{altitude} + t \times (P_{i+1}.\text{altitude} - P_i.\text{altitude}), \quad \text{grade} = \frac{\Delta\text{altitude}}{\Delta\text{distance}} \times 100\%$.
4. *Smooth Finish Remaining Distance Blending*:
• When within finish proximity threshold ($D_{\text{end}} \le D_{\text{finishThreshold}}$), the engine SHALL blend along-track remaining distance with direct geodesic line distance to the finish gate using linear $\lambda$-interpolation: $\lambda = \min\left(1.0, \frac{D_{\text{end}}}{D_{\text{finishThreshold}}}\right), \quad D_{\text{rem}} = (D_{\text{total}} - D_{\text{completed}}) \times \lambda + (1.0 - \lambda) \times D_{\text{end}}$.
• This guarantees remaining distance continuously and monotonically reaches exactly $0.0\text{m}$ at the finish line without discrete sampling jumps.
5. *Approach Filtering, Heading Alignment & Off-Track Detection*:
• Approaching state SHALL activate when athlete distance to start gate $D_{\text{start}} \le D_{\text{approach}}$ (default $250\text{m}$) AND bearing difference $

### REQ-MAP-049: Follow-Me Camera Speed Zoom Smoothing, Zoom Hysteresis Deadband, and Configurable Speed/Bearing Filter Calibration [Verified]
- **Tests**: `TST-MAP-051`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
• `activeZoom` SHALL be passed to `calculateFollowMeCameraTarget` and `CameraPosition.builder().zoom(activeZoom)`.
3. *Configurable Bearing Smoothing Alpha (`MapBehaviors.kt`)*:
• `followMeController` SHALL accept parameter `bearingSmoothingAlpha: Float = TuningPreferencesDefaults.DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA`.
• The bearing difference update SHALL use $\alpha_{\text{bearing}}$ clamped to $[0.05f, 0.50f]$, replacing hardcoded `0.15f`.
4. *Tuning Preferences Schema & Persistence (`TuningPreferencesDataStore.kt`)*:
• Define `KEY_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA = floatPreferencesKey("tuning_map_follow_me_speed_smoothing_alpha")` (default `0.10f`, range `0.02f`..`0.50f`).
• Define `KEY_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA = floatPreferencesKey("tuning_map_follow_me_bearing_smoothing_alpha")` (default `0.15f`, range `0.05f`..`0.50f`).
• Integrate into `TuningConfig`, `ALL_KEYS`, `tuningConfigFlow` with `.coerceIn()`, and `resetToDefaults()`.
5. *Advanced Settings UI Integration (`NavigationSection.kt` & `AdvancedTuningDialog.kt`)*:
• In `NavigationSection.kt`, render `TuningSliderItem` for Speed Smoothing (gated on `mapFollowMeSpeedZoomEnabled`, range `0.02f..0.50f`, 24 steps) and Bearing Smoothing (range `0.05f..0.50f`, 9 steps).
• Wire state and callbacks cleanly in `AdvancedTuningDialog.kt` and `ATrainingTrackerMap.kt`.
6. *9-Language Localization Parity*:
• String resources `tuning_map_speed_smoothing_title`, `tuning_map_speed_smoothing_desc`, `tuning_map_bearing_smoothing_title`, and `tuning_map_bearing_smoothing_desc` SHALL maintain 100% parity across EN, DE, ES, FR, IT, JA, NL, PL, PT.
7. *Preservation of System Invariants*:
• Forward lookahead projection and tilt compensation (`REQ-MAP-048`) and speed zoom curve calculation (`REQ-MAP-042`) MUST remain intact.
• 100% clean-room test pass rate across the full test suite.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Target & Historical Trace*: Amends `REQ-MAP-042` (*Speed-Dependent Map Zoom Calibration*, Sprint 2026-41.6, ATT-2946) and `REQ-MAP-048` (*Follow-Me Camera Target Forward Lookahead Projection Scaling*, Sprint 2026-41.9, ATT-3171). Commit `300470962` set hardcoded `alpha = 0.15f` for bearing.
2. *Root Reason for Existing Formulation*: Instantaneous speed was directly used without low-pass filtering, causing continuous visual camera zoom pumping. Hardcoding bearing alpha was done for convenience during Compose migration.
3. *Preservation of Core Invariants*: Default bearing alpha remains `0.15f`, default speed alpha is `0.10f`, forward lookahead padding and tilt angle logic are preserved, and 100% full-suite unit test pass rate remains intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* active workout tracking or TCX replay in `FOLLOW_ME` mode with speed zoom enabled,
• *When* speed fluctuates with small noise ($\Delta \text{speed} < 1.0\text{ km/h}$),
• *Then* `activeZoom` remains unchanged due to the $0.10f$ hysteresis deadband, preventing jittery micro-animations.
• *Given* an athlete accelerating steadily from $10\text{ km/h}$ to $35\text{ km/h}$,
• *When* location updates arrive,
• *Then* `filteredSpeed` tracks the acceleration smoothly according to `speedSmoothingAlpha` and camera zoom scales progressively without abrupt steps.
• *Given* the athlete opening Advanced Settings -> Navigation,
• *When* adjusting the Speed Smoothing or Bearing Smoothing sliders,
• *Then* the slider values update reactively and persist to `TuningPreferencesDataStore`.
• *Given* the athlete tapping "Auf Werkseinstellungen zurücksetzen",
• *When* preferences reset,
• *Then* `mapFollowMeSpeedSmoothingAlpha` reverts to `0.10f` and `mapFollowMeBearingSmoothingAlpha` reverts to `0.15f`.

**Invariants**: Forward lookahead projection, tilt compensation, speed curve formula, and 100% clean-room test pass rate MUST NOT be broken.
- **Implementation**: \text{targetZoom} - \text{activeZoom}
- **Rationale**: The system SHALL apply low-pass exponential smoothing to speed in Follow-Me tracking mode, enforce a zoom hysteresis deadband ($\Delta \text{zoom} \ge 0.10f$) to suppress micro-animations, and provide configurable filter sliders for speed and bearing smoothing in Advanced Settings (ATT-3227, amending `REQ-MAP-042` and `REQ-MAP-048`, and aligning with Design Guidelines §3.1 & §6.1):
1. *Low-Pass Exponential Speed Smoothing (`MapBehaviors.kt`)*:
• In `followMeController`, the system SHALL maintain smoothed speed state: `var filteredSpeed by remember { mutableFloatStateOf(speed) }`.
• When `zoomFocus == MapZoomFocus.FOLLOW_ME` initializes, `filteredSpeed` SHALL snap to incoming `speed`.
• On location updates, `filteredSpeed` SHALL update via: $\text{filteredSpeed} += \alpha_{\text{speed}} \times (\text{speed} - \text{filteredSpeed})$, clamping $\alpha_{\text{speed}}$ within $[0.02f, 0.50f]$.
• `calculateFollowMeTargetZoom` SHALL consume `filteredSpeed` instead of raw instantaneous speed.
2. *Zoom Hysteresis Deadband (`MapBehaviors.kt`)*:
• In `followMeController`, the system SHALL maintain `var activeZoom by remember { mutableFloatStateOf(baseZoom) }`.
• When `speedZoomEnabled == false`, `activeZoom` SHALL lock strictly to `baseZoom`.
• When `speedZoomEnabled == true`: if $

### REQ-MAP-050: Calibrated Piecewise Linear-to-Logarithmic Follow-Me High-Speed Zoom and Autonomous Camera Control [Verified]
- **Tests**: `TST-MAP-052`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `TuningPreferencesDataStore.kt`, `NavigationSection.kt`, `AdvancedTuningScreen.kt`, `AdvancedTuningDialog.kt`, `ATrainingTrackerMap.kt`
- **Rationale**: The system SHALL calibrate Follow-Me camera zoom using a piecewise linear-to-logarithmic curve, raise minimum zoom to street-level resolution, and streamline Advanced Settings by removing manual camera tuning controls (ATT-3581, amending `REQ-MAP-042` and `REQ-MAP-049`):
1. *Piecewise Linear-to-Logarithmic Zoom Curve (`calculateFollowMeTargetZoom` in `MapBehaviors.kt`)*:
• For speeds $0.0 \le \text{speedKmh} \le 20.0\text{ km/h}$, target zoom SHALL interpolate linearly between `baseZoom` ($20.0f$ at $0\text{ km/h}$) and `cruisingZoom` ($18.0f$ at $20\text{ km/h}$): $\text{targetZoom} = \text{baseZoom} - \frac{\text{baseZoom} - \text{cruisingZoom}}{20.0} \times \text{speedKmh}$.
• For speeds $\text{speedKmh} > 20.0\text{ km/h}$, target zoom SHALL scale logarithmically with $\log_2(\text{speedKmh} / 20.0)$: $\text{rawZoom} = \text{cruisingZoom} - \frac{\text{baseZoom} - \text{cruisingZoom}}{2.0} \times \frac{\ln(\text{speedKmh} / 20.0)}{\ln(2.0)}$, returning $\text{rawZoom.coerceIn(minZoom, maxZoom)}$.
• When `speedZoomEnabled == false`, the camera SHALL lock firmly to $\text{baseZoom.coerceIn(minZoom, maxZoom)}$.
• Default `minZoom` SHALL equal `16.0f` (`DEFAULT_MAP_FOLLOW_ME_MIN_ZOOM = 16.0f` in `TuningPreferencesDefaults`).
2. *Autonomous Camera Parameter Wiring (`ATrainingTrackerMap.kt`)*:
• `followMeController(...)` SHALL be invoked using canonical defaults from `TuningPreferencesDefaults` for all camera tuning parameters (`baseZoom = DEFAULT_MAP_FOLLOW_ME_INITIAL_ZOOM`, `speedZoomEnabled = DEFAULT_MAP_FOLLOW_ME_SPEED_ZOOM_ENABLED`, `cruisingZoom = DEFAULT_MAP_FOLLOW_ME_CRUISING_ZOOM`, `tiltAngle = DEFAULT_MAP_FOLLOW_ME_TILT_ANGLE`, `lookaheadPaddingPercent = DEFAULT_MAP_FOLLOW_ME_LOOKAHEAD_PADDING_PERCENT`, `speedSmoothingAlpha = DEFAULT_MAP_FOLLOW_ME_SPEED_SMOOTHING_ALPHA`, `bearingSmoothingAlpha = DEFAULT_MAP_FOLLOW_ME_BEARING_SMOOTHING_ALPHA`).
• Legacy persisted DataStore tweaks SHALL NOT override calibrated physical camera behavior.
3. *Streamlined Navigation Advanced Settings UI (`NavigationSection.kt`, `AdvancedTuningScreen.kt`, `AdvancedTuningDialog.kt`)*:
• In `NavigationSection.kt`, the Follow-Me map camera sub-section divider, header (`tuning_map_camera_section_title`), and the 7 camera tuning items (`Initial Zoom`, `Speed-Dependent Zoom Enabled`, `Cruising Speed Zoom`, `Tilt Angle`, `Lookahead Bottom Padding`, `Speed Smoothing`, `Bearing Smoothing`) SHALL be removed.
• Unused Follow-Me parameters in `AdvancedTuningScreen.kt` and `AdvancedTuningDialog.kt` SHALL be removed.
• Remaining Navigation items (`routeSelectionRadiusKm`, `navigationCueDismissDurationSec`, `turnCueCountdownDistanceMeters`, `autoFollowUniqueRouteEnabled`) SHALL remain fully active and configurable.
4. *Preservation of System Invariants*:
• Low-speed linear progression ($\le 20\text{ km/h}$), exponential speed/bearing smoothing, hysteresis deadband ($0.10f$), forward lookahead projection, and 100% full clean-room unit test suite pass rate MUST NOT be broken.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Amends `REQ-MAP-042` (*Speed-Dependent Map Zoom Calibration*, Sprint 2026-41.6, `ATT-2946`) and `REQ-MAP-049` (*Follow-Me Camera Speed Zoom Smoothing...*, Sprint 2026-42.0, `ATT-3227`). Formally tracked as `REQ-MAP-050`.
2. *Historical Origin & Commit Trace*: `REQ-MAP-042` introduced linear speed-dependent zoom and camera sliders in Sprint 2026-41.6 (commit `3c59a421`). `REQ-MAP-048` added forward lookahead projection in Sprint 2026-41.9 (commit `d97e201b`). `REQ-MAP-049` added exponential smoothing in Sprint 2026-42.0 (commit `c891ba32`).
3. *Root Reason for Existing Formulation*: Early Compose prototyping used linear interpolation and exposed developer sliders for quick experimentation. Because Google Maps ground resolution scales as $2^{-\text{zoom}}$, continuing linear slope above $20\text{ km/h}$ caused exponential viewport blowout.
4. *Preservation of Core Invariants*: Low-speed behavior ($0\text{–}20\text{ km/h}$) remains identical. Smoothing filters, hysteresis deadband, forward projection, and 100% full clean-room unit test pass rate are preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* speeds between $0\text{ km/h}$ and $20\text{ km/h}$,
• *When* `calculateFollowMeTargetZoom` is evaluated with default parameters,
• *Then* zoom interpolates linearly from $20.0f$ ($0\text{ km/h}$) to $19.0f$ ($10\text{ km/h}$) and $18.0f$ ($20\text{ km/h}$).
• *Given* descent speeds of $30\text{ km/h}$, $40\text{ km/h}$, $50\text{ km/h}$, $60\text{ km/h}$, and $90\text{ km/h}$,
• *When* `calculateFollowMeTargetZoom` is evaluated,
• *Then* it returns $17.42f \pm 0.01f$ at $30\text{ km/h}$, $17.00f \pm 0.01f$ at $40\text{ km/h}$, $16.68f \pm 0.01f$ at $50\text{ km/h}$, $16.42f \pm 0.01f$ at $60\text{ km/h}$, and clamps at $16.0f$ at $90\text{ km/h}$.
• *Given* `speedZoomEnabled == false`,
• *When* `calculateFollowMeTargetZoom` is evaluated at any speed,
• *Then* it returns `baseZoom` ($20.0f$).
• *Given* the athlete opening Advanced Settings -> Navigation,
• *When* rendered,
• *Then* the obsolete Follow-Me camera tuning sliders are omitted, while Route Selection Radius, Cue Dismiss Duration, Turn Cue Countdown Distance, and Auto-Follow Unique Route remain present.

**Invariants**: Pure UI presentation and zoom curve calibration; GPS position tracking and 100% clean-room test pass rate MUST NOT be broken.

### REQ-MAP-051: Referentially Stable Map Polyline Allocation, Static Layer Flow Decoupling, Keyed Layer Composition & Preview Downsampling [Verified]
- **Tests**: `TST-MAP-053`
- **System Requirement(s)**: Derived (SW-only) — Referentially stable Compose map polyline allocation optimization.
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingViewModel.kt`, `MapModels.kt`, `MapLayers.kt`, `MapContentScope.kt`, `ATrainingTrackerMap.kt`, `CropWorkoutScreen.kt`, `RoutesDatabaseManager.kt`, `SegmentsRepository.kt`
- **Rationale**: The system SHALL prevent `OutOfMemoryError` in Google Maps SDK polyline tessellation (`Polyline.setPoints` / `lib6.phoenix`) by decoupling static map layers from 1-Hz telemetry flows, memoizing `latLngs` and `PatternItem` lists with referential identity (`===`), stabilizing `MapContentScopeImpl` with keyed layer composition, and downsampling workout crop preview polylines (ATT-3690):
1. *Decoupled Static Map Layer Flows (`REQ-MAP-051.1`)*:
• The system SHALL decouple static segment and route polyline layer streams from 1-Hz live GPS track and live telemetry updates so that static route and segment map models are only recomputed when underlying static segment paths, stored routes, or active navigation targets change — never on 1-Hz live track, speed, or bearing emissions.
• Live athlete speed and bearing streams SHALL remain reactively subscribed in compliance with Rule 39.
2. *Referential Memoization of Coordinate Lists and Stroke Patterns (`REQ-MAP-051.2`)*:
• The system SHALL precompute and share immutable `List<LatLng>` coordinate lists across domain path entities and map presentation models so that coordinate list references remain referentially identical (`===`) across wrapper updates.
• The system SHALL reuse immutable singleton `List<PatternItem>` stroke pattern definitions for dashed and dotted polylines instead of allocating new pattern lists on each property access or recomposition.
3. *Stable Map Content Scope & Keyed Layer Rendering (`REQ-MAP-051.3`)*:
• The map container SHALL preserve its content orchestration scope across content lambda updates without discarding and recreating internal state containers on 1-Hz live track emissions.
• The map rendering loop SHALL key each rendered path layer by its stable path identifier (`id`) and avoid mutating state lists when path collections are unchanged.
4. *Bounded Preview Downsampling in Workout Cropping (`REQ-MAP-051.4`)*:
• The workout crop preview map SHALL pre-extract valid path coordinates once per loaded workout and downsample the active preview slice to at most 500 points (strictly preserving the exact start and end coordinates of the cropped range) before rendering.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-MAP-051`, complementing `REQ-UI-326` (*TrackingMapContainer Recomposition Barrier*, ATT-2944) and `REQ-MAP-046` (*Unified Viewport Anchor Authority*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.6 (`ATT-2944`) and Sprint 2026-42.5 (`ATT-3274`).
3. *Root Reason for Existing Formulation*: `MapRoute`, `MapSegment`, and `MapTrack` originally used `by lazy { path.map { it.latLng } }` assuming wrapper instances were long-lived, while `TrackingViewModel` reconstructed wrapper instances inside the 1-Hz `currentTrack` combine loop.
4. *Preservation of Core Invariants*: All polyline visual styling, dash patterns, live segment activation, and 100% clean-room test suite pass rate are strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a `RouteWithPath`, `SegmentWithPath`, `MapRoute`, `MapSegment`, or `MapTrack` instance,
• *When* `toMapRoute(...)` is invoked or `.pattern` is read multiple times,
• *Then* the returned `latLngs` and `pattern` references are referentially identical (`===`) with zero transient list allocations.
• *Given* `TrackingViewModel` observing 1-Hz `currentTrack` and `liveSegments` updates,
• *When* static segment paths and routes are unchanged,
• *Then* `mapState.mapRoutes` and `mapState.mapSegments` are not reallocated.
• *Given* a workout with 10,000 GPS points in the workout crop screen,
• *When* the preview path is evaluated for any slider range,
• *Then* the returned preview path contains at most 500 points and preserves exact first and last points.

**Invariants**: Zero visual change to map polylines; referential identity (`===`) of static `latLngs` and `pattern` lists; 100% clean-room test pass rate MUST NOT be broken.

### REQ-MAP-052: Reactive Speed/Bearing Flow Subscription in TrackingViewModel & Continuous Follow-Me Smoothing Convergence [Verified]
- **Tests**: `TST-MAP-054`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: diff
- **Rationale**: The system SHALL subscribe reactively to `banalServiceRepository.currentSpeed` and `banalServiceRepository.currentBearing` in `TrackingViewModel.observeMapState()` (`liveTelemetryFlow`, Rule 39) and SHALL continuously step Follow-Me camera smoothing (`stepFollowMeSmoothing` in `MapBehaviors.kt`) until `filteredSpeed`, `filteredBearing`, and `activeZoom` converge to their target values even when speed, bearing, or location remain steady across subsequent 1-Hz ticks (ATT-3775, amending `REQ-MAP-049` and `REQ-MAP-050`, and complementing `REQ-MAP-051`):
1. *Reactive Kinematics Subscription (`REQ-MAP-052.1` — Rule 39)*:
• `TrackingViewModel.observeMapState()` SHALL combine `banalServiceRepository.currentTrack`, `banalServiceRepository.bSportType`, `banalServiceRepository.currentSpeed`, and `banalServiceRepository.currentBearing` inside `liveTelemetryFlow` (`LiveTelemetryTuple`).
• Any emission on `currentSpeed` or `currentBearing` SHALL immediately emit a new `TrackingMapState` (`_mapState` and `_uiState`) in both `READY` (empty `currentTrack`) and `TRACKING` (non-empty `currentTrack`) modes without requiring a concurrent `currentTrack` emission, converting `null` speed/bearing safely to `0.0f`.
2. *Continuous Follow-Me EMA Convergence (`REQ-MAP-052.2`)*:
• `MapBehaviors.kt` SHALL define pure function `stepFollowMeSmoothing(currentFilteredSpeed: Float, currentFilteredBearing: Float, currentActiveZoom: Float, targetSpeed: Float, targetBearing: Float, baseZoom: Float, speedZoomEnabled: Boolean, cruisingZoom: Float, minZoom: Float, maxZoom: Float, speedSmoothingAlpha: Float, bearingSmoothingAlpha: Float): FollowMeSmoothingStep` returning `FollowMeSmoothingStep(filteredSpeed, filteredBearing, activeZoom, effectiveZoom, isConverged)`.
• `stepFollowMeSmoothing` SHALL compute shortest-arc angular interpolation for bearing (`[-180f, 180f]`, snapping to `targetBearing` when `

### REQ-MAP-053: Multi-File Route Selection, Batch Import, Sport Type Selection Prompt & External Multi-Share Processing [Verified]
- **Tests**: `TST-MAP-055`, `TST-MAP-056`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RoutesScreen.kt`, `RoutesViewModel.kt`, `GpxImportActivity.kt`, `GpxImportViewModel.kt`, `BatchImportSportTypeDialog.kt`, `AndroidManifest.xml`
- **Rationale**: `RoutesScreen.kt` (`app/src/main/java/com/atrainingtracker/trainingtracker/ui/routes/RoutesScreen.kt`), `RoutesViewModel.kt` (`app/src/main/java/com/atrainingtracker/trainingtracker/ui/routes/RoutesViewModel.kt`), `GpxImportActivity.kt` (`app/src/main/java/com/atrainingtracker/trainingtracker/activities/GpxImportActivity.kt`), `GpxImportViewModel.kt` (`app/src/main/java/com/atrainingtracker/trainingtracker/ui/routes/GpxImportViewModel.kt`), and `BatchImportSportTypeDialog.kt` (`app/src/main/java/com/atrainingtracker/trainingtracker/ui/routes/BatchImportSportTypeDialog.kt`) SHALL support multi-file document picking via `ActivityResultContracts.GetMultipleContents()`, prompt the athlete with `BatchImportSportTypeDialog` offering a choice between "Apply to all" (with sport type selection: `BIKE`, `RUN`, `UNKNOWN`) and "Configure individually" (sequential interactive editing via `EditRouteScreen`), preserve single-file interactive editing (`EditRouteScreen`) without intermediate prompts, execute fault-tolerant batch imports with non-dismissible modal progress dialog and localized summary notifications, AND SHALL support external multi-file share intents (`Intent.ACTION_SEND_MULTIPLE`) (ATT-4049, refined by ATT-4284, ATT-4372, and ATT-4430, complementing `REQ-MAP-025`, `REQ-MAP-026`, and `REQ-UI-159`):
1. *Multi-File Picker Contract (`REQ-MAP-053.1`)*:
• `RoutesScreen.kt` SHALL instantiate `rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents())` accepting `*/*`.
• When `uris.isEmpty()`, the system SHALL perform no operation.
2. *Single vs. Batch Route Import Flow Discrimination & Sport Type Prompt (`REQ-MAP-053.2`)*:
• Single File (`uris.size == 1`): The system SHALL launch `GpxImportActivity` passing `intent.data = uris.first()`, presenting `EditRouteScreen` directly to allow inspecting and editing route attributes before saving.
• Multiple Files (`uris.size > 1`): In `RoutesScreen.kt`, the system SHALL display `BatchImportSportTypeDialog` offering a choice between "Apply to all" (`BatchSportMode.ALL`) and "Configure individually" (`BatchSportMode.INDIVIDUAL`). If "Apply to all" is confirmed, the system SHALL execute `RoutesViewModel.importRoutesBatch(uris, sportType)`. If "Configure individually" is confirmed, the system SHALL launch `GpxImportActivity` with `ACTION_SEND_MULTIPLE`, passing `uris` and `EXTRA_INDIVIDUAL_MODE = true`.
3. *Batch Import Execution & Target Sport Type in `RoutesViewModel` (`REQ-MAP-053.3`)*:
• `RoutesViewModel` SHALL expose `batchImportProgress: StateFlow<BatchImportProgress?>` (`val current: Int, val total: Int`), `batchImportResult: StateFlow<BatchImportResult?>` (`val importedCount: Int, val failedCount: Int, val totalCount: Int`), and `fun clearBatchImportResult()`.
• `RoutesViewModel` SHALL expose `fun importRoutesBatch(uris: List<Uri>, sportType: BSportType = BSportType.UNKNOWN)` on `Dispatchers.IO`.
• For each URI $i \in [1, N]$, the engine SHALL emit `BatchImportProgress(current = i, total = N)`, parse via `gpxRouteImporter.importRouteFromGpx(uri)`, override `summary.bSportType = sportType` (when `sportType != BSportType.UNKNOWN`), insert valid routes via `routesRepository.insertRoute(summary, pathPoints, waypoints)` incrementing `importedCount`, and isolate failures incrementing `failedCount` without aborting remaining files.
• Upon completion, `_batchImportProgress.value` SHALL reset to `null` and `_batchImportResult.value` SHALL emit the final tally.
4. *Modal Progress Dialog & Summary Snackbar in `RoutesScreen` (`REQ-MAP-053.4`)*:
• When `batchImportProgress != null`, `RoutesScreen` SHALL render a non-dismissible modal `Dialog` with `CircularProgressIndicator` and localized progress string `R.string.routes_import_progress` ("%1$d of %2$d").
• When `batchImportResult != null`, `RoutesScreen` SHALL display a localized `Snackbar`: `R.string.routes_import_success` when `failedCount == 0`, `R.string.routes_import_partial` when `failedCount > 0 && importedCount > 0`, or `R.string.routes_import_all_failed` when `importedCount == 0`, and clear the result via `viewModel.clearBatchImportResult()`.
5. *External Multi-File Share & Sequential Review in `GpxImportActivity` (`REQ-MAP-053.5`)*:
• `AndroidManifest.xml` SHALL declare intent filters for `android.intent.action.SEND` and `android.intent.action.SEND_MULTIPLE`.
• `GpxImportActivity` and `GpxImportViewModel` SHALL extract all stream URIs: single URI branches to `EditRouteScreen`; multiple URIs without `EXTRA_INDIVIDUAL_MODE` SHALL prompt with `BatchImportSportTypeDialog`.
• When "Apply to all" is selected, `GpxImportViewModel.handleBatchUris(uris, sportType)` SHALL execute headless batch import applying `sportType`.
• When `EXTRA_INDIVIDUAL_MODE == true` or "Configure individually" is selected, `GpxImportViewModel.startIndividualImport(uris)` SHALL coordinate sequential interactive editing, loading each route into `ImportState.EditingIndividual(summary, points, waypoints, current = i + 1, total = N)`. Saving inserts the route into `routesRepository` and advances to route $i + 1$; skipping advances to route $i + 1$ without inserting; upon exhaustion, transitions to `ImportState.BatchSuccess(importedCount, failedCount)` and displays completion Toast.
6. *Batch Import Sport Type Dialog Component Architecture (`REQ-MAP-053.6`)*:
• `BatchImportSportTypeDialog` (`ui/routes/BatchImportSportTypeDialog.kt`) SHALL render an `AppModalBottomSheet` (from `ui/components/core/AppModalBottomSheet.kt`) displaying sheet title (`R.string.batch_import_dialog_title_format`, "%1$d Routes"), top drag handle, and close button, matching the route modal presentation standard.
• Mode selection SHALL use `SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth())` with two segments: "Apply to all" (`R.string.batch_import_mode_all`) and "Configure individually" (`R.string.batch_import_mode_individual`) per Design Guidelines Section 1.1.
• Segmented button labels SHALL support multi-line centered wrapping (`maxLines = 2`, `textAlign = TextAlign.Center`, `overflow = TextOverflow.Ellipsis`, `style = MaterialTheme.typography.labelMedium`) to prevent mid-word clipping across all locales.
• When "Apply to all" is selected: SHALL render `Text(stringResource(R.string.route_sport_type))` and a `FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth())` containing `FilterChip` items arranged in canonical horizontal order `listOf(BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN)` (Rule 57 / `EditRouteScreen.kt` parity: specific primary sports `Bike` and `Run` first, with catch-all `Other` on the far right) with corresponding icons and labels, ensuring pills wrap intact without single-character vertical text distortion (Rule 54).
• Initial preselected sport state SHALL default to `BSportType.UNKNOWN` ("Other") to ensure neutrality for mixed or unspecified outdoor activities, remaining preselected on the far right without displacing primary sports (Rule 57).
• When "Configure individually" is selected: SHALL render localized explanatory hint `R.string.batch_import_individual_hint`.
• Actions slot: Cancel (`R.string.cancel`) and Confirm (`R.string.batch_import_action_import` in "Apply to all" mode / `R.string.batch_import_action_continue` in "Configure individually" mode).
7. *9-Language Localization & Positional Specifier Parity (`REQ-MAP-053.7`)*:
• String tokens `batch_import_dialog_title_format`, `batch_import_mode_all`, `batch_import_mode_individual`, `batch_import_individual_hint`, `batch_import_action_import`, `batch_import_action_continue`, `batch_import_individual_progress_format`, and `batch_import_skip_route`, together with existing tokens `routes_import_progress`, `routes_import_success`, `routes_import_partial`, `routes_import_all_failed`, `route_sport_type`, `sport_type_bike`, `sport_type_run`, and `sport_type_other`, SHALL exist across all 9 application locales (`values/`, `values-de/`, `values-es/`, `values-fr/`, `values-it/`, `values-ja/`, `values-nl/`, `values-pl/`, `values-pt/`) with matching indexed positional format specifiers (`%1$d`, `%2$d`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-MAP-053` (*Multi-File Route Selection, Batch Import & External Multi-Share Processing*, specifically sub-clauses `REQ-MAP-053.2`, `REQ-MAP-053.3`, `REQ-MAP-053.5`, and `REQ-MAP-053.6`). Targets `RoutesScreen.kt`, `RoutesViewModel.kt`, `GpxImportActivity.kt`, `GpxImportViewModel.kt`, `BatchImportSportTypeDialog.kt`, `BatchImportSportTypeDialogTest.kt`, `docs/requirements.md`, and `docs/tests.md`.
2. *Historical Origin & Commit Trace*: Sprint `2026-42.10` under ticket `ATT-4049` (commit `8c418181`: headless batch import); refined in Sprint `2026-43.1` under ticket `ATT-4284` (commit `49133ab1`: introduced `BatchImportSportTypeDialog` as an `AlertDialog` defaulting to `BIKE`). During Sprint `2026-43.1` Joint Review (`ATT-4290`, commit `7fafb143`), live on-device testing revealed clipped segmented buttons and vertical 'Andere' chip crushing in German (`att_batch_import_dialog.png`), establishing Rule 54 (`docs/design_guidelines.md` Sec 5.13). Polished in Sprint `2026-43.2` under `ATT-4372`. Refined in Sprint `2026-43.3` under `ATT-4430` to enforce Rule 57 (ordering sport type chips with Other on the far right: `Bike, Run, Other`, matching `EditRouteScreen.kt`).
3. *Root Reason for Existing Formulation*: `ATT-4284` implemented `BatchImportSportTypeDialog` as an `AlertDialog` with a 2-segment button and 3 chips in a `Row` under the assumption that short English labels would fit horizontally. The author applied `maxLines = 1` citing Rule 38 without budgeting for verbose localized strings in narrow dialog containers. `BSportType.BIKE` was preselected assuming cycling was the primary use case, rather than preserving domain neutrality across mixed outdoor sports. In `ATT-4372`, when making `BSportType.UNKNOWN` the default preselection, the author placed it first in the chip list under the false assumption that default preselection must occupy the first visual slot, violating Rule 57 and creating visual inconsistency with `EditRouteScreen.kt`.
4. *Preservation of Core Invariants*: Call site API contracts in `RoutesScreen` and `GpxImportActivity` remain 100% identical; binary mode toggle (`BatchSportMode.ALL` vs `BatchSportMode.INDIVIDUAL`) remains preserved; all three sport types (`BIKE`, `RUN`, `UNKNOWN`) remain selectable with canonical icons and localized names; non-blocking asynchronous batch import on `Dispatchers.IO` is preserved; single-file preview preservation (`uris.size == 1` $\to$ `EditRouteScreen`) is preserved; 9-language translation parity and 100% clean-room test pass rate under `./gradlew testDebugUnitTest` are strictly maintained.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete selecting exactly 1 GPX file in `RoutesScreen`,
• *When* the picker returns,
• *Then* `GpxImportActivity` opens `EditRouteScreen` directly without displaying `BatchImportSportTypeDialog`.
• *Given* an athlete selecting multiple GPX files ($N > 1$) in `RoutesScreen`,
• *When* the picker returns,
• *Then* `BatchImportSportTypeDialog` is displayed in an `AppModalBottomSheet` showing "Import N Routes" with mode switcher defaulting to "Apply to all", sport chips ordered as Bike, Run, Other (`listOf(BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN)` with Other on the far right per Rule 57), and sport defaulting to `Other` (`BSportType.UNKNOWN`) preselected.
• *Given* `BatchImportSportTypeDialog` rendered on any supported device in any of the 9 canonical locales (including German, Spanish, French, and Polish),
• *When* displayed,
• *Then* segmented button labels display without mid-word truncation using multi-line centered wrapping, and sport type filter chips render as intact pills in a `FlowRow` with zero single-character vertical text stacking.
• *Given* `BatchImportSportTypeDialog` with "Apply to all" and `Other` (`BSportType.UNKNOWN`) selected,
• *When* the athlete taps "Import",
• *Then* `RoutesViewModel.importRoutesBatch(uris, sportType = BSportType.UNKNOWN)` executes, importing all routes with sport type `UNKNOWN`, showing modal progress and success Snackbar.
• *Given* `BatchImportSportTypeDialog`,
• *When* the athlete selects "Configure individually" and taps "Continue",
• *Then* `GpxImportActivity` launches with `EXTRA_INDIVIDUAL_MODE = true`, opening each route sequentially in `EditRouteScreen` with route index progress, allowing custom editing and saving/skipping per route.
• *Given* external apps sharing multiple GPX files via `ACTION_SEND_MULTIPLE`,
• *When* `GpxImportActivity` opens,
• *Then* `BatchImportSportTypeDialog` is displayed offering "Apply to all" or "Configure individually", executing the corresponding flow.

**Invariants**: Single-file preview preservation, non-blocking asynchronous I/O, fault tolerance across corrupt files, 9-language translation parity, and 100% clean-room test pass rate.

### REQ-MAP-054: TurnCueDetector Dead Code Cleanup, Unused Circular Smoothing Removal & Continuous Chord Window Boundary Interpolation Architecture [Verified]
- **Tests**: `TST-MAP-057`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TurnCueDetector.kt`, `RouteAutoDetector.kt`
- **Rationale**: The system SHALL excise unused bearing smoothing buffers, dead trigonometric circular vector mean calculations, nested functions, and unused incoming bearing array allocations from `TurnCueDetector` (`TurnCueDetector.kt`), and SHALL interpolate lookaround chord endpoints continuously at exact distance envelope boundaries ($d_{\text{cur}} \pm W$, where $W_{\text{short}} = 10.0\text{ m}$ and $W_{\text{long}} = 40.0\text{ m}$) on sparse and variable-pitch polylines to prevent discrete vertex overshoot and angle dilution, while maintaining $O(N)$ execution with zero heap object allocation via primitive coordinate bearing computation, preserving public detector APIs, and maintaining 100% test pass rate across all existing turn detection test cases (ATT-4460, refining `REQ-MAP-028`):
1. *Excise Unused Smoothing Buffers & Dead Code Allocations (`TurnCueDetector.kt`, `REQ-MAP-054.1`)*:
• The system SHALL remove `val smoothedBearings = FloatArray(m - 1)` (former line 180).
• The system SHALL remove Step 4 distance-weighted spatial circular vector mean loop (former lines 200–245).
• The system SHALL remove nested helper `fun calcWindowBearing(fromIdx: Int, toIdx: Int): Float` (former lines 248–264).
• The system SHALL remove `val inBearings = FloatArray(m)` and assignment `inBearings[i] = bInShort` (former lines 268, 299).
• `TurnCueDetectorConfig` SHALL retain `smoothingRadiusMeters: Double = 2.5` with its default value to preserve full binary and source compatibility for external configuration callers.
2. *Continuous Distance Chord Window Boundary Interpolation (`REQ-MAP-054.2`)*:
• For both short window ($W_{\text{short}} = 10.0\text{ m}$) and long window ($W_{\text{long}} = 40.0\text{ m}$), chord endpoints SHALL be interpolated at exact distance envelope boundaries along the polyline segments spanning the window boundaries:
- Inbound boundary target: $D_{\text{in}} = \max(0.0, d_{\text{cur}} - W)$ on segment $[prevIdx, prevIdx + 1]$. When $prevIdx + 1 < i$, start point coordinate $P(D_{\text{in}})$ is interpolated linearly along segment $[prevIdx, prevIdx + 1]$ at $t = (D_{\text{in}} - \text{distances}[prevIdx]) / (\text{distances}[prevIdx + 1] - \text{distances}[prevIdx])$, and chord bearing is evaluated from $P(D_{\text{in}})$ to vertex $i$. When $prevIdx + 1 == i$ or $d_{\text{cur}} - D_{\text{in}} \le 10^{-4}\text{ m}$, chord collapses to segment bearing `rawBearings[i - 1]`.
- Outbound boundary target: $D_{\text{out}} = \min(\text{totalDistance}, d_{\text{cur}} + W)$ on segment $[nextIdx - 1, nextIdx]$. When $nextIdx > i + 1$, end point coordinate $P(D_{\text{out}})$ is interpolated linearly along segment $[nextIdx - 1, nextIdx]$ at $t = (D_{\text{out}} - \text{distances}[nextIdx - 1]) / (\text{distances}[nextIdx] - \text{distances}[nextIdx - 1])$, and chord bearing is evaluated from vertex $i$ to $P(D_{\text{out}})$. When $nextIdx == i + 1$ or $D_{\text{out}} - d_{\text{cur}} \le 10^{-4}\text{ m}$, chord collapses to segment bearing `rawBearings[i]`.
3. *Zero Heap Object Allocation Invariant & Primitive Coordinate Bearing Overload (`RouteAutoDetector.kt`, `REQ-MAP-054.3`)*:
• The Step 5 chord calculation loop MUST NOT allocate heap objects (`LatLng`, arrays, or lambdas).
• `RouteAutoDetector` SHALL provide a primitive coordinate overload: `fun computeBearing(lat1Deg: Double, lon1Deg: Double, lat2Deg: Double, lon2Deg: Double): Float`, with `computeBearing(from: LatLng, to: LatLng)` delegating to it.
4. *Preservation of Public API Contracts & Downstream Invariants (`REQ-MAP-054.4`)*:
• Public API signatures of `TurnCueDetector.extractOrDetectCues`, `detectGeometricCues`, and `detectGeometricCuesFromLatLng` remain strictly unchanged.
• Downstream navigation engine (`TurnByTurnNavigationEngine.kt`), UI prompt banners (`TurnPromptBanner.kt`), audio alerts (`NavigationAudioAlertManager.kt`), and turn angle classification thresholds (`classifyTurn`) remain strictly unchanged.
• 100% clean-room test suite pass rate across all 18 existing test cases (`TST-MAP-045.1` - `TST-MAP-045.18`).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Refines `REQ-MAP-028` (Section 1: *Turn Cue Source & Geometric Synthesis*). Targets `TurnCueDetector.kt`, `RouteAutoDetector.kt`, and `TurnCueDetectorTest.kt`.
2. *Historical Origin & Commit Trace*: Ticket `ATT-1450` (Sprint `2026-40.14`, commit `54c5c2d3`: initial geometric detection), refined in `ATT-3494` (Sprint `2026-42.3`, commit `7aabbd0c`: multi-scale sliding windows, apex localization, and circular smoothing specification).
3. *Root Reason for Existing Formulation*: Circular vector mean smoothing was prototyped in `ATT-3494` to filter bearing jitter before calculating deflection, but multi-scale chords combined with perpendicular displacement jitter filtering provided superior apex localization and noise rejection. The smoothing code was left in place but disconnected. The discrete index loop advanced vertex pointers without continuous distance interpolation, causing massive chord window overshoot (up to 10x) on sparse polylines where a short corner segment is adjacent to long 80m–150m straightaways.
4. *Preservation of Core Invariants*: Public APIs unchanged; `TurnCueDetectorConfig.smoothingRadiusMeters` preserved for binary/source compatibility; pure, stateless, thread-safe, re-entrant execution preserved; zero heap allocation during geometric processing preserved; and 100% pass rate across all 18 existing unit tests in `TurnCueDetectorTest.kt`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a sparse polyline with a sharp 90-degree corner (e.g. 5m segment) followed by an 80m–150m straightaway,
• *When* `detectGeometricCues` is evaluated,
• *Then* the outbound chord is interpolated at exact boundary $d_{\text{cur}} + 10.0\text{ m}$ rather than jumping to the distant vertex, detecting the 90-degree turn accurately with `TurnDirection.RIGHT` / `LEFT`.
• *Given* a route processed by `TurnCueDetector`,
• *When* inspected,
• *Then* zero CPU cycles are spent computing unused circular vector mean smoothed bearings, and neither `smoothedBearings` nor `inBearings` arrays are allocated.
• *Given* a route with 5,000 points,
• *When* processed by `TurnCueDetector`,
• *Then* execution completes in $< 100\text{ ms}$ with zero heap allocation churn during internal window processing.
• *Given* all existing 18 test cases in `TurnCueDetectorTest.kt`,
• *When* executed,
• *Then* 100% pass without regression.

**Invariants**: Zero heap allocation during Step 5 loop, thread safety, pure stateless execution, public API backward compatibility, and 100% full-suite test pass rate.

### REQ-GEO-002: Equirectangular Scaled Polyline Projection, Orthogonal Virtual Gates & Windowed Out-and-Back Route Progress Tracking [Verified]
- **Tests**: `TST-GEO-002`, `TST-NAV-056`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolylineProgressTracker.kt`
- **Rationale**: The system SHALL implement local equirectangular $\cos(\text{lat})$ coordinate scaling and windowed forward segment continuity search in `PolylineProgressTracker` to eliminate latitude projection distortion and prevent segment jumping on out-and-back and lollipop routes (ATT-4015, Implemented in: ATT-4015, Status: Verified, amending `REQ-GEO-001`):
1. *Local Equirectangular Coordinate Scaling (`REQ-GEO-002.1`)*:
• For any polyline segment between $P_1$ and $P_2$, `PolylineProgressTracker` SHALL compute mean latitude $\phi = \frac{P_1.\text{lat} + P_2.\text{lat}}{2}$ and longitude scaling factor $\cos\phi = \cos(\text{toRadians}(\phi))$.
• Scaled segment delta vectors SHALL evaluate to: $dX = (P_2.\text{lng} - P_1.\text{lng}) \times \cos\phi, \quad dY = P_2.\text{lat} - P_1.\text{lat}$.
• For location $L$, projection scalar $u$ SHALL evaluate to: $u = \frac{(L.\text{lng} - P_1.\text{lng})\cos\phi \cdot dX + (L.\text{lat} - P_1.\text{lat}) \cdot dY}{dX^2 + dY^2}, \quad t = \text{coerceIn}(u, 0.0, 1.0)$.
• Gate endpoint vectors in `createGate` SHALL apply equirectangular scaling: $(\Delta\text{lat}_\perp, \Delta\text{lng}_\perp) = (dX, -dY / \cos\phi)$ scaled to gate length, guaranteeing true physical $90.0^\circ$ orthogonality at all latitudes.
• Virtual gate crossing cross-products SHALL scale longitude deltas by $\cos\phi$ before computing z-component sign flips.
2. *Windowed Forward Segment Search with Corridor Fallback (`REQ-GEO-002.2`)*:
• `PolylineProgressTracker.projectLocation` SHALL support optional parameters: `lastSegmentIndex: Int? = null`, `searchWindowBackward: Int = 2`, `searchWindowForward: Int = 10`, `maxCorridorMeters: Double = 50.0`.
• When `lastSegmentIndex != null`, the search SHALL evaluate candidate segments in $[(lastSegmentIndex - searchWindowBackward).\text{coerceAtLeast}(0), (lastSegmentIndex + searchWindowForward).\text{coerceAtMost}(N - 2)]$.
• If the minimum cross-track error within the window satisfies $D_{\text{cross}} \le maxCorridorMeters$, the windowed candidate SHALL be selected, preserving directional continuity and preventing jumping across opposing legs on out-and-back or lollipop courses.
• If $D_{\text{cross}} > maxCorridorMeters$ (genuine off-route deviation or route rejoin) or `lastSegmentIndex == null` (initial fix or stateless callers), the search SHALL fall back to global search across all segments $0 \dots N - 2$.
3. *Preservation of Core Invariants (`REQ-GEO-002.3`)*:
• Pure Kotlin JVM object without Android SDK or SQLite dependencies MUST be strictly preserved.
• 100% backward compatibility for existing callers passing `lastSegmentIndex = null` (`LiveSegmentsRepository`, `LiveClimbsRepository`, `TrackingElevationProfileResolver`) MUST be preserved.
• 3D altitude and grade interpolation, $\lambda$-blended finish convergence, and clean-room unit regression pass rate MUST remain strictly preserved.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-GEO-002` under Epic `ATT-2564` (*Navigation: Turn-by-Turn Guidance & Cockpit Prompts*), amending `REQ-GEO-001` (*Unified Polyline Progress Tracking Engine with Directional Virtual Gates and Orthogonal Segment Projection*). Targets `PolylineProgressTracker.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-41.10 (`ATT-3266`, commits `e9e43fba`, `d480540c`). Discovered during route progress tracking on out-and-back courses at mid-latitudes, tracked in `ATT-4015`.
3. *Root Reason for Existing Formulation*: `ATT-3266` unified divergent climb and segment tracking logic using Euclidean 2D vector math that implicitly assumed spherical isotropy ($1^\circ \text{lat} = 1^\circ \text{lng}$) and unwindowed linear search. At $50^\circ\text{ N}$, $1^\circ \text{lng}$ is ~36% shorter, skewing gates to $114.5^\circ$ and causing lateral GPS jitter to snap to opposing legs.
4. *Preservation of Core Invariants*: Directional gate crossing via sign flips, 3D altitude/grade interpolation, smooth finish $\lambda$-blending, and pure JVM decoupling remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete at latitude $50^\circ\text{ N}$ moving along a diagonal polyline segment with lateral offset,
• *When* `projectLocation` is invoked,
• *Then* projection parameter $t$ evaluates using $\cos(\text{lat})$ equirectangular scaling, eliminating lateral projection distortion.
• *Given* a virtual gate created for a diagonal track at $50^\circ\text{ N}$,
• *When* `createGate` generates endpoints,
• *Then* the gate line is physically perpendicular ($90.0^\circ \pm 0.5^\circ$) to the track direction.
• *Given* an athlete on the outbound leg of an out-and-back route with `lastSegmentIndex` tracking outbound progress,
• *When* GPS jitter places the location closer to the return leg within corridor tolerance ($D_{\text{cross}} \le 50\text{m}$),
• *Then* `projectLocation` maintains forward continuity within $[i-2, i+10]$ and does NOT jump to the return leg.
• *Given* an athlete who deviates off-route ($D_{\text{cross}} > 50\text{m}$) and rejoins at a different point,
• *When* `projectLocation` evaluates the fix,
• *Then* the tracker falls back to global search and locks onto the new segment cleanly.
• *Given* existing callers passing `lastSegmentIndex = null`,
• *When* invoking `projectLocation`,
• *Then* the engine performs global search preserving 100% backward compatibility.

**Invariants**: Pure Kotlin JVM execution, 3D altitude/grade interpolation, $\lambda$-finish blending, and 100% clean-room test pass rate MUST NOT be broken.

### REQ-NAV-056: Stateful Polyline Progress Tracking Continuity, lastSegmentIndex Propagation & Reset Lifecycle Invariants across Production Callers [Verified]
- **Tests**: `TST-NAV-056`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingElevationProfileResolver.kt`, `LiveSegmentsRepository.kt`, `LiveClimbsRepository.kt`
- **Rationale**: The system SHALL propagate stateful polyline progress segment indices (`lastSegmentIndex: Int?`) into `PolylineProgressTracker.projectLocation` across all production tracking callers (`TrackingElevationProfileResolver`, `LiveSegmentsRepository`, and `LiveClimbsRepository`) to activate windowed forward continuity search and eliminate progress jumping across opposing legs on out-and-back and lollipop routes, AND SHALL enforce deterministic reset rules across navigation, segment, and climb lifecycle boundaries (ATT-4015, Implemented in: ATT-4015, Status: Verified, complementing `REQ-GEO-002` and `REQ-GEO-001`):
1. *Tracking Cockpit Elevation Profile Resolver Stateful Propagation (`TrackingElevationProfileResolver.kt`, `REQ-NAV-056.1`)*:
• `TrackingElevationProfileResolver.resolve` SHALL accept an optional `lastSegmentIndex: Int? = null` parameter.
• When projecting `currentLocation` onto `activeNavigatedRoute.path`, `resolve` SHALL pass `lastSegmentIndex` to `PolylineProgressTracker.projectLocation(activeNavigatedRoute.path, loc, lastSegmentIndex = lastSegmentIndex)`.
• `ResolvedElevationProfileData` SHALL expose the projected segment index: `val segmentIndex: Int? = null`.
• The stateful caller (e.g. `SensorGridScreen` / `TrackingViewModel`) SHALL maintain `lastSegmentIndex` across consecutive location fixes while navigating the active route.
• Reset Rule: `lastSegmentIndex` SHALL reset to `null` whenever `activeNavigatedRoute` changes, navigation stops/clears, or athlete deviates off-corridor ($D_{\text{cross}} > 50\text{m}$).
2. *Strava Live Segments Stateful Propagation (`LiveSegmentsRepository.kt`, `LiveSegmentMath`, `REQ-NAV-056.2`)*:
• `LiveSegmentMath` SHALL maintain stateful `lastSegmentIndex: Int? = null`.
• During active segment tracking (`LiveSegmentStatus.ON_SEGMENT` and `LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH`), `LiveSegmentsRepository` SHALL pass `liveSegment.math.lastSegmentIndex` into `PolylineProgressTracker.projectLocation(liveSegment.staticData.path, currentLocation, lastSegmentIndex = liveSegment.math.lastSegmentIndex)`.
• Upon receiving a valid projection, `LiveSegmentsRepository` SHALL update `liveSegment.math.lastSegmentIndex = projection.segmentIndex`.
• In the terminal `LiveSegmentStatus.FINISHED` check, `projectLocation` SHALL likewise pass `liveSegment.math.lastSegmentIndex`.
• Reset Rule: `lastSegmentIndex` SHALL reset to `null` whenever a segment transitions to `FAR_FAR_AWAY`, when segments are reconciled (`reconcileSegments`), or upon segment finish/abandonment. It SHALL be initialized cleanly when transitioning from `APPROACHING` to `ON_SEGMENT`.
3. *Live Climbs Telemetry Stateful Propagation (`LiveClimbsRepository.kt`, `LiveClimbData`, `REQ-NAV-056.3`)*:
• `LiveClimbData` SHALL maintain `lastSegmentIndex: Int? = null`.
• In `LiveClimbsRepository.updateClimbLiveProgress`, the system SHALL pass `current.lastSegmentIndex` into `PolylineProgressTracker.projectLocation(path, location, lastSegmentIndex = current.lastSegmentIndex)`.
• The returned `LiveClimbData` copy SHALL persist the updated segment index: `current.copy(..., lastSegmentIndex = projection.segmentIndex)`.
• Reset Rule: `lastSegmentIndex` SHALL reset to `null` when a climb completes (summit reached), on off-climb clear ($D_{\text{cross}} > 50\text{m}$), on climb tracking timeout, or when `activeNavigatedRouteId` changes during `refreshClimbs`.
4. *Preservation of System Invariants (`REQ-NAV-056.4`)*:
• Backward compatibility: Unseeded callers passing `lastSegmentIndex = null` SHALL retain global unwindowed search.
• Pure JVM mathematical decoupling: Zero Android SDK or SQLite dependencies in `PolylineProgressTracker`.
• Thread safety: Mutable state in `LiveSegmentsRepository` and `LiveClimbsRepository` SHALL remain synchronized and safe under concurrent GPS updates.
• Clean-room full test suite pass rate under `./gradlew testDebugUnitTest` SHALL remain 100%.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new requirement `REQ-NAV-056` under Epic `ATT-2564` (*Navigation: Turn-by-Turn Guidance & Cockpit Prompts*), complementing `REQ-GEO-002` (*Equirectangular Scaled Polyline Projection, Orthogonal Virtual Gates & Windowed Out-and-Back Route Progress Tracking*) and `REQ-GEO-001`. Targets `TrackingElevationProfileResolver.kt`, `LiveSegmentsRepository.kt`, and `LiveClimbsRepository.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-41.10 (`ATT-3266`) and Sprint 2026-43.6 (`ATT-4015`, commit `0da4472d`). Discovered during Final Review of `ATT-4015` where engine supported `lastSegmentIndex` windowing but all 3 production callers passed default `null` unwindowed.
3. *Root Reason for Existing Formulation*: `ATT-3266` introduced unified polyline progress tracking, but left caller integrations stateless (`lastSegmentIndex = null`). Consequently, GPS jitter caused elevation markers, segment PR matching, and climb telemetry to jump across opposing legs on out-and-back courses.
4. *Preservation of Core Invariants*: Seamless fallback to global search when unseeded (`null`) or off-corridor ($>50\text{m}$), thread-safe caller state encapsulation, 3D altitude/grade interpolation, and pure JVM unit test decoupling remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an active navigated out-and-back route where outbound and return legs overlap within 50m,
• *When* `TrackingElevationProfileResolver.resolve` is called repeatedly with consecutive GPS fixes and propagating `lastSegmentIndex`,
• *Then* `alongTrackDist` and `segmentIndex` advance monotonically along the outbound leg without jumping to the return leg.
• *Given* an active navigated route being tracked with `lastSegmentIndex = 25`,
• *When* the user switches to a different active navigated route or clears navigation,
• *Then* `lastSegmentIndex` resets to `null`, preventing stale index contamination across different polylines.
• *Given* an athlete riding an out-and-back Strava Live Segment,
• *When* `LiveSegmentsRepository` processes location updates on the segment,
• *Then* `liveSegment.math.lastSegmentIndex` is propagated into `projectLocation` and updated sequentially, maintaining forward segment continuity.
• *Given* an active live segment tracking session that deviates $> 50\text{m}$ off-segment or finishes,
• *When* status transitions to `FAR_FAR_AWAY` or `FINISHED`,
• *Then* `liveSegment.math.lastSegmentIndex` is reset to `null`.
• *Given* a rider tackling a switchback/out-and-back Live Climb,
• *When* `LiveClimbsRepository.updateClimbLiveProgress` executes with previous `lastSegmentIndex`,
• *Then* `current.lastSegmentIndex` is passed to `projectLocation` and updated in `LiveClimbData`, preventing climb summit jumps.
• *Given* a completed or aborted climb,
• *When* climb tracking resets or route refreshes,
• *Then* `lastSegmentIndex` resets to `null`.

**Invariants**: Backward compatibility for stateless callers (`null`), pure Kotlin JVM decoupling, thread safety, 100% clean-room test pass rate.

### REQ-MAP-056: Line-Density Polyline Heatmap Tile Provider & 256-Entry Sequential Blue Color LUT [Verified]
- **Tests**: `TST-MAP-058`
- **System Requirement(s)**: Derived (SW-only) — Line-density polyline heatmap tile provider visualization.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolylineHeatmapTileProvider.kt`, `MapUtils.kt`, `MapContentScope.kt`, `PolylineHeatmapTileProviderTest.kt`
- **Rationale**: The system SHALL replace Gaussian point-cloud heatmap tile rendering with a true line-density tile provider (`PolylineHeatmapTileProvider`) and 3-stop sequential blue color LUT across all map views (ATT-4480, refined by ATT-4769, ATT-4932, and ATT-4929, Parent Epic ATT-4474, refining `REQ-MAP-002` and `REQ-MAP-016`):
1. *Web Mercator Line-Raster TileProvider (`PolylineHeatmapTileProvider.kt`, `REQ-MAP-056.1`)*:
• `PolylineHeatmapTileProvider` SHALL implement `com.google.android.gms.maps.model.TileProvider`.
• For each requested tile $(x, y, \text{zoom})$, candidate polylines SHALL be filtered in $O(1)$ time using bounding-box intersection against the tile's geographic coordinates $[lat_{\min}, lon_{\min}, lat_{\max}, lon_{\max}]$ with a stroke margin.
• If no paths intersect the tile bounding box, `getTile` SHALL return `TileProvider.NO_TILE` immediately without allocating bitmaps.
• Intersecting polylines SHALL be projected into Web Mercator tile pixel coordinates ($256 \times 256$) and rasterized using distance-to-segment line accumulation without vertex spacing or speed bias.
2. *256-Entry Sequential Blue Color Lookup Table & Translucent Alpha Scaling (`REQ-MAP-056.2`)*:
• Accumulated single-channel intensity values SHALL be mapped to 32-bit ARGB pixels using a precomputed 256-entry Color LUT interpolating the canonical 3-stop sequential blue palette from `MapUtils.kt` (`REQ-MAP-002` / `ATT-504`):
  - Low density (0.0): Light Cyan `#00E5FF` (`R=0, G=229, B=255`, base alpha ~20% / `51`)
  - Medium density (0.5): Pure Blue `#0000FF` (`R=0, G=0, B=255`, base alpha ~30% / `77`)
  - High density (1.0): Deep Indigo `#311B92` (`R=49, G=27, B=146`, base alpha ~70% / `180`)
• Index 0 SHALL remain fully transparent (`0x00000000`).
• Alpha values for indices 1..255 SHALL interpolate between base alphas and scale proportionally by `opacity`.
• The provider SHALL calibrate intensity scaling ($\Delta I$) based on dataset size and zoom level to ensure full dynamic range utilization across both small and large workout collections.
3. *Thread Safety & Memory Headroom (`REQ-MAP-056.3`)*:
• `getTile(x, y, zoom)` SHALL be completely thread-safe across concurrent tile fetch worker threads.
• The provider SHALL eliminate synthetic point interpolation (`densifyPath`) and `WeightedLatLng` allocations.
4. *Preservation of System Invariants (`REQ-MAP-056.4`)*:
• Zero alterations to database schemas or workout telemetry recording.
• Compatibility with standard Google Maps `TileOverlay` composable across Light, Dark, and AMOLED map themes.
• Clean-room full test suite pass rate under `./gradlew testDebugUnitTest` SHALL remain 100%.
5. *Per-Workout Coverage Mask & Unclamped Accumulation (`ATT-4932`, `REQ-MAP-056.5`)*:
• For each candidate path, the provider SHALL rasterize all path segments into a per-workout coverage mask utilizing `max` (not sum) blending across segment capsule footprints, bounding each workout's contribution to at most 1.0 (with anti-aliased edge falloff) per covered pixel.
• Per-workout coverage masks SHALL be accumulated into an integer count buffer without intermediate clamping (`minOf(255, ...)`), counting distinct workouts per pixel and eliminating vertex bead and standstill blob artifacts.
• To bound tile rendering performance, the per-workout mask SHALL be allocated as a single reusable per-tile scratch buffer, and only the dirty bounding rectangle $[minX, minY, maxX, maxY]$ SHALL be cleared between paths ($O(\text{dirty pixels})$).
• Accumulated counts SHALL be mapped through `ThermalColorLut` at tile completion.
6. *Per-Period Maximum Corridor Frequency Normalization & Logarithmic Transfer Curve (`ATT-4929`, `REQ-MAP-056.6`)*:
• The provider SHALL accept an optional `maxCorridorPassCount: Int? = null`.
• When `maxCorridorPassCount` ($M > 1$) is supplied, pixel intensity for accumulated workout count $c \in [1, M]$ SHALL follow a non-linear concave logarithmic transfer curve:
  $$I(c) = \text{round}\left(I_{\text{base}} + (255 - I_{\text{base}}) \cdot \frac{\ln(c)}{\ln(M)}\right)$$
  with base cyan intensity $I_{\text{base}} = 85$ for single passes ($c=1$), ensuring intermediate frequencies ($1 < c < M$) remain strictly distinguishable and full Deep Indigo saturation ($I=255$) occurs strictly at $c \ge M$.
• When $M \le 1$ or unprovided, single passes SHALL render at base cyan intensity ($I_{\text{base}} = 85$).
• Global maximum corridor overlap $M$ SHALL be estimated once per period/region off the main thread via `estimateMaxCorridorPassCount(allPaths: List<List<LatLng>>): Int` using a coarse spatial grid in $O(N)$ time on `Dispatchers.Default`, ensuring identical normalization across all tiles and zoom levels for both `PeriodSummaryCard` and `InteractivePeriodMap` / `PeriodMapScreen`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-MAP-056.2` (realigning with `REQ-MAP-002` *Training heatmaps (Cyan -> Indigo gradient)* and `REQ-MAP-016` *Heatmap DSL Support*) under Epic `ATT-4474`, targeting `ThermalColorLut.kt` and `PolylineHeatmapTileProvider.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-40.16 (ATT-500, ATT-504) and Sprint 2026-43.9 (commit `06990c88`, ATT-4594 / ATT-4480).
3. *Root Reason for Existing Formulation*: A 5-stop fiery thermal gradient (Electric Blue -> Magenta -> Fiery Orange -> Yellow -> White) was introduced in `ThermalColorLut.kt` during initial line-density rasterizer prototyping to maximize contrast. Sprint 2026-43.9 user feedback established that this fiery scheme visually clashes with underlying maps and brand styling.
4. *Preservation of Core Invariants*: Reverting color stops to Light Cyan -> Pure Blue -> Deep Indigo restores brand harmony and subtle route readability without altering the underlying line-density accumulation raster engine, O(1) tile lookup, thread safety, or database integrity.
5. *ATT-4932 Refinement (REQ-MAP-056.1 / REQ-MAP-056.5)*:
• Original Requirement ID & Target: `REQ-MAP-056.1` (*Web Mercator Line-Raster TileProvider*) and `REQ-PER-024.4` (*Corridor Frequency & Intensity Scaling*).
• Historical Origin & Commit Trace: Sprint 2026-44.0 (commit `548f3995`, `ATT-4480`) and Sprint 2026-44.1 (commit `2bea16b7`, `ATT-4833`).
• Root Reason for Existing Formulation: Per-segment additive accumulation directly into `intensityBuffer` was implemented as a fast prototype, but overlapping segment end-caps at vertices and standstill jitter clusters caused bead/blob artifacts and premature saturation.
• Preservation of Core Invariants: Web Mercator projection, $O(1)$ candidate culling, thread-safety, zero heap churn, and 100% clean-room test pass rate are strictly preserved.
6. *ATT-4929 Refinement (REQ-MAP-056.6 / REQ-PER-024.4)*:
• Original Requirement ID & Target: `REQ-PER-024.4` (*Corridor Frequency & Intensity Scaling*) and `REQ-MAP-056.2` (*256-Entry Sequential Blue Color Lookup Table*).
• Historical Origin & Commit Trace: Sprint 2026-44.0 (commit `548f3995`, `ATT-4480`) and Sprint 2026-44.1 (commit `2bea16b7`, `ATT-4833`).
• Root Reason for Existing Formulation: Static bracketed lookup on period workout count (`pathCount`) was adopted before per-pixel workout counting (`ATT-4932`) was established, causing premature saturation at 12 passes in large periods and failing to distinguish 13x vs. 150x corridors.
• Preservation of Core Invariants: Coarse grid computation off-thread preserves 60 fps main-thread performance; logarithmic transfer curve guarantees strict monotonicity and base cyan visibility ($I_{\text{base}} = 85$) for single passes.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `ThermalColorLut` with default opacity,
• *When* looking up color at index 0,
• *Then* ARGB value is `0` (fully transparent).
• *Given* `ThermalColorLut`,
• *When* looking up low (index 10), mid (index 128), and high (index 255) intensity values,
• *Then* green component decreases from low to high while blue and deep indigo dominate.
• *Given* a workout polyline traversed at varying speeds (fast descent vs. slow climb),
• *When* rendered by `PolylineHeatmapTileProvider`,
• *Then* the rendered intensity along the path SHALL remain uniform regardless of GPS point density or instantaneous speed.
• *Given* a single collinear polyline with $N \ge 5$ vertices,
• *When* rendered by `PolylineHeatmapTileProvider`,
• *Then* interior line pixels exhibit uniform intensity matching a 2-point segment with zero intensity peaks at vertices.
• *Given* a workout polyline with clustered standstill jitter points,
• *When* rendered into the tile buffer,
• *Then* the maximum accumulated count in the cluster region is exactly 1 (no blob oversaturation).
• *Given* two identical coincident workout paths,
• *When* rendered by `PolylineHeatmapTileProvider`,
• *Then* the accumulated count is exactly 2 everywhere along the path without clamping.
• *Given* synthetic period paths with known overlap corridors of 1x, 13x, and 150x passes and $M = 150$,
• *When* rendered by `PolylineHeatmapTileProvider`,
• *Then* pixel intensities are strictly monotonic ($I(1) = 85 < I(13) \approx 172 < I(150) = 255$) and only the 150x corridor reaches full saturation.
• *Given* a period with candidate paths across multiple tiles,
• *When* `estimateMaxCorridorPassCount` executes on `Dispatchers.Default`,
• *Then* maximum corridor overlap $M$ is estimated in $< 10\text{ ms}$ and applied uniformly across all tiles.
• *Given* `PeriodMapVisuals` for a period,
• *When* rendered in both `PeriodSummaryCard` and `InteractivePeriodMap`,
• *Then* both views share identical `maxCorridorPassCount` and render identical corridor intensities.
• *Given* a requested tile coordinate $(x, y, zoom)$ with no intersecting workout paths,
• *When* `getTile` executes,
• *Then* the provider SHALL return `TileProvider.NO_TILE` immediately without allocating bitmaps.
• *Given* overlapping paths traversed 1 time, 5 times, and 20+ times,
• *When* the heatmap tile is generated,
• *Then* the Color LUT SHALL map each traversal level to the 3-stop sequential blue gradient (#00E5FF -> #0000FF -> #311B92) with calibrated translucent alpha.

**Invariants**: Zero runtime allocations during lookup, thread-safe concurrent execution, zero SQLite alterations, zero main-thread jank, and 100% clean-room test pass rate.



### REQ-MAP-057: Zoom-Adaptive Line-Density Heatmap Stroke Scaling, Warm Sequential Palette & Muted Base Map Styling [Verified]
- **Tests**: `TST-MAP-059`
- **System Requirement(s)**: Derived (SW-only) — Zoom-adaptive heatmap stroke scaling and warm color palette styling.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolylineHeatmapTileProvider.kt`, `ThermalColorLut.kt`, `TTColor.kt`, `PeriodMapUtils.kt`, `PeriodSummaryCard.kt`, `InteractivePeriodMap.kt`, `PeriodMapScreen.kt`
- **Rationale**: The system SHALL provide dynamic zoom-adaptive and container-scaled stroke width evaluation, a warm contrasting sequential "hot" palette, and muted base map styling across Periods heatmap views, eliminating corridor merging in dense street networks and visual camouflage against terrain hydrology while keeping Workout Clusters decoupled (ATT-4933, Parent Epic ATT-4474, refining `REQ-MAP-056` and `REQ-PER-024`):
1. *Zoom- and Container-Adaptive Stroke Scaling (`REQ-MAP-057.1`)*:
• In `PolylineHeatmapTileProvider`, line rasterization stroke width SHALL scale dynamically based on tile zoom level ($z$):
  - At low zoom levels ($z \le 11$), stroke width SHALL scale down to $1.8\text{--}2.5\text{px}$ to prevent dense urban corridors from coalescing into solid unreadable blocks.
  - At intermediate zoom levels ($12 \le z \le 14$), stroke width SHALL interpolate smoothly ($2.5\text{--}4.0\text{px}$).
  - At high zoom levels ($z \ge 15$), stroke width SHALL expand to $4.5\text{--}6.0\text{px}$ to ensure high visibility of individual road corridors.
• In card mini-map previews (`PeriodSummaryCard`), the provider SHALL apply a mini-map dampening factor ($\approx 0.65\times$ or clamped to $\le 2.2\text{px}$) to preserve street grid legibility within compact card bounds.
2. *Warm Sequential "Hot" Color Palette (`ThermalColorLut.HOT`, `REQ-MAP-057.2`)*:
• The system SHALL introduce a 4-stop warm sequential "hot" color palette (`ThermalColorLut.HOT`) constructed via semantic `TTColor` design tokens:
  - Stop 0 (Low density / 0.0): Light Yellow (`#FFF176` / `HeatmapHotYellow`)
  - Stop 1 (Moderate density / ~0.35): Vibrant Orange (`#FF9800` / `HeatmapHotOrange`)
  - Stop 2 (High density / ~0.70): Warm Red (`#E53935` / `HeatmapHotRed`)
  - Stop 3 (Maximum saturation / 1.0): Deep Dark Red (`#880E4F` / `HeatmapHotDarkRed`)
• Index 0 SHALL remain fully transparent (`0x00000000`).
• All color constants SHALL be registered in `TTColor.kt` under light and dark theme semantics, verified by `ThemeColorCentralizationAuditTest`.
3. *Muted / Desaturated Base Map Style for Heatmap Views (`REQ-MAP-057.3`)*:
• Periods map views rendering heatmaps (`PeriodSummaryCard`, `InteractivePeriodMap`, and `PeriodMapScreen`) SHALL support a muted/desaturated base map style JSON that suppresses bright terrain green and water blue contrast, allowing the warm heatmap overlay to dominate visual hierarchy.
4. *Modular Decoupling & Parameterization (`REQ-MAP-057.4`)*:
• `PolylineHeatmapTileProvider` and `MapContentScope` SHALL accept configurable `colorLut` and stroke scaler parameters, preserving default configuration and backwards compatibility for Workout Clusters (`ATT-4931`).
5. *Preservation of System Invariants (`REQ-MAP-057.5`)*:
• Single-workout mask accumulation (`ATT-4932`) and logarithmic corridor normalization (`ATT-4929`) SHALL remain fully active with zero regressions.
• Tile generation SHALL remain strictly thread-safe on `Dispatchers.Default`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-MAP-056.1` / `REQ-MAP-056.2` (*Line-Density Polyline Heatmap Tile Provider & 256-Entry Sequential Blue Color LUT*) and `REQ-PER-024.4` (*Corridor Frequency & Intensity Scaling*).
2. *Historical Origin & Commit Trace*: Sprint 2026-40.16 (`ATT-504`), Sprint 2026-43.9 (commit `06990c88`, `ATT-4594` / `ATT-4480`), and Sprint Review 2026-44.1 of `ATT-4833`.
3. *Root Reason for Existing Formulation*: Initial prototype adopted a static 5px stroke width and hardcoded 3-stop blue gradient (Cyan `#00E5FF` -> Blue `#0000FF` -> Indigo `#311B92`) for proof-of-concept tile rasterization without considering zoom scale or base map water/stream color collision.
4. *Preservation of Core Invariants*: Zero main-thread tile rasterization (`Dispatchers.Default`), single-workout coverage mask accumulation (`ATT-4932`), logarithmic corridor normalization (`ATT-4929`), and decoupling/backward compatibility for Workout Clusters (`ATT-4931`) remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a high-workout period rendered in `PeriodSummaryCard` (mini-map) at zoom 11,
• *When* the tile is generated,
• *Then* stroke width is dampened to $\le 2.2\text{px}$, keeping urban street networks distinct without solid merging.
• *Given* a detailed period map in `PeriodMapScreen` zoomed into zoom 16,
• *When* the tile is generated,
• *Then* stroke width expands to $\ge 4.5\text{px}$ for glanceable corridor emphasis.
• *Given* accumulated corridor counts mapped through `ThermalColorLut.HOT`,
• *When* rendered on a muted base map,
• *Then* single-pass corridors appear in light yellow and high-frequency corridors progress to dark red, with zero camouflage against water bodies or terrain.
• *Given* Workout Clusters map rendering (`ATT-4931`),
• *When* no custom palette is configured,
• *Then* default palette/stroke parameters are preserved without visual regression.

**Invariants**: Zero database changes, thread safety on `Dispatchers.Default`, compliance with `TTColor` theme centralization, and 100% clean-room test pass rate.



### REQ-MAP-058: Decouple Workout Clusters Heatmap from Periods Styling & Restore Pre-ATT-4833 Visual Appearance [Verified]
- **Tests**: `TST-MAP-060`
- **System Requirement(s)**: Derived (SW-only) — Workout clusters heatmap visual styling decoupled from periods styling.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ThermalColorLut.kt`, `PolylineHeatmapTileProvider.kt`, `MapContentScope.kt`, `WorkoutClusterHeatmapScreen.kt`
- **Rationale**: The system SHALL decouple Workout Clusters heatmap styling from Periods shared components and restore the exact pre-ATT-4833 visual appearance (alpha stops 20% / 30% / 70%, opacity 0.8, classic linear step intensity) while keeping Periods heatmap configuration (ThermalColorLut.HOT, zoom-adaptive stroke scaling, and logarithmic corridor normalization) fully intact (ATT-4931, Parent Epic ATT-4474, refining REQ-MAP-056 and REQ-MAP-057):
1. *Classic Sequential Blue Color Palette Preset (`ThermalColorLut.CLASSIC_BLUE`, `REQ-MAP-058.1`)*:
• The system SHALL provide a dedicated `CLASSIC_BLUE` preset in `ThermalColorLut` with base alpha stops at 20% (51), 30% (77), and 70% (180), and global layer opacity 0.8:
  - Low density (0.0): Light Cyan `#00E5FF` (base alpha 51, effective ~41)
  - Medium density (0.5): Pure Blue `#0000FF` (base alpha 77, effective ~62)
  - High density (1.0): Deep Indigo `#311B92` (base alpha 180, effective ~144)
• Index 0 SHALL remain fully transparent (`0x00000000`).
2. *Classic Pass-Intensity Strategy (`REQ-MAP-058.2`)*:
• `PolylineHeatmapTileProvider` SHALL provide a classic step intensity calculation strategy (`calculateClassicStepIntensity`) saturating after 4..29 passes:
  - $\le 5$ workouts: $0.25f$ (saturates in 4 passes)
  - $\le 20$ workouts: $0.15f$ (saturates in 7 passes)
  - $\le 60$ workouts: $0.08f$ (saturates in 13 passes)
  - $\le 150$ workouts: $0.05f$ (saturates in 20 passes)
  - $> 150$ workouts: $0.035f$ (saturates in 29 passes)
3. *Opt-In Corridor Normalization (`MapContentScope.heatmap`, `REQ-MAP-058.3`)*:
• `MapContentScope.heatmap` SHALL accept `normalizeCorridors: Boolean = false`. When false, automatic `estimateMaxCorridorPassCount` estimation SHALL NOT be executed, preserving linear step accumulation for cluster maps.
4. *Explicit Workout Clusters Heatmap Configuration (`REQ-MAP-058.4`)*:
• `WorkoutClusterHeatmapScreen.kt` SHALL explicitly configure its heatmap with `colorLut = ThermalColorLut.CLASSIC_BLUE`, classic step intensity, and `normalizeCorridors = false`, preventing unintentional inheritance of Periods styling.
5. *Preservation of System Invariants (`REQ-MAP-058.5`)*:
• Periods heatmap styling (`ThermalColorLut.HOT`, dynamic stroke scaling, logarithmic corridor normalization) SHALL remain 100% preserved with zero regressions.
• All tile rendering SHALL remain off the UI thread on `Dispatchers.Default`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: `REQ-MAP-056.2` (*256-Entry Sequential Blue Color LUT*) and `REQ-MAP-057.4` (*Modular Decoupling & Parameterization*).
2. *Historical Origin & Commit Trace*: Sprint 2026-40.16 (`ATT-504`), Sprint 2026-43.9 (commit `06990c88`, `ATT-4594` / `ATT-4480`), and Sprint Review 2026-44.1 of `ATT-4833` and `ATT-4929`.
3. *Root Reason for Existing Formulation*: Shared components were mutated in-place during Periods improvements without providing decoupled presets, inadvertently altering the appearance of Workout Clusters.
4. *Preservation of Core Invariants*: Full backward compatibility for Workout Clusters is restored while preserving all Periods 2.0 heatmap capabilities.

**Acceptance Criteria (Given-When-Then)**:
• *Given* the Workout Clusters heatmap rendered in `WorkoutClusterHeatmapScreen`,
• *When* heatmap tiles are generated,
• *Then* `ThermalColorLut.CLASSIC_BLUE` with opacity 0.8 and classic step intensity is applied, restoring pre-ATT-4833 appearance.
• *Given* `MapContentScope.heatmap` with `normalizeCorridors = false`,
• *When* the heatmap tile provider is initialized,
• *Then* corridor overlap count is not logarithmically normalized.
• *Given* Periods heatmap screens (`PeriodSummaryCard`, `InteractivePeriodMap`, `PeriodMapScreen`),
• *When* tiles are generated,
• *Then* `ThermalColorLut.HOT` with zoom-adaptive stroke scaling and logarithmic corridor normalization continues to render without visual regression.

**Invariants**: Zero database changes, thread safety on `Dispatchers.Default`, compliance with theme tokens, and 100% clean-room test pass rate.

### REQ-MAP-059: Initial Map Camera Centering, Fallback Cascade & Navigation Bar Insets [Verified]
- **Tests**: `TST-MAP-061`
- **System Requirement(s)**: Derived (SW-only) — Initial map camera centering fallback and navigation bar inset layout.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapInitialLocationResolver.kt`, `ATrainingTrackerMap.kt`, `MapScreenWithTrack.kt`, `MapBehaviors.kt`, `TrackingMapContainer.kt`
- **Rationale**: To prevent disorientation caused by initial map cameras defaulting to world zoom or `(0.0, 0.0)` Null Island in the Gulf of Guinea, and to prevent Google attribution logo clipping behind the system navigation bar in edge-to-edge mode (Sprint 2026-45.12, ATT-5880, refining `REQ-MAP-006`, `REQ-MAP-046`, and `REQ-UI-326`):
1. *Defensive Fallback Cascade (`REQ-MAP-059.1`)*:
• The system SHALL provide `MapInitialLocationResolver` resolving initial coordinates through a prioritized defensive fallback cascade:
  1. Live GPS fix / current location (`BANALServiceRepository` or `LocationManager.getLastKnownLocation` with permission and nullability checks).
  2. Designated Home Base known location (`databaseManager.homeLocation`).
  3. Most visited known location ($\operatorname{argmax}(\text{hitCount})$).
  4. Most recent workout start location (`WorkoutSummariesDatabaseManager`).
  5. Default fallback location if no locations exist.
• All system location queries SHALL be enclosed in try-catch blocks to guarantee zero crashes on ungranted permissions or dead system services.
2. *Initial Camera Centering & Deferred Fix Alignment (`REQ-MAP-059.2`)*:
• `ATrainingTrackerMap` and `TrackingMapContainer` SHALL initialize `CameraPositionState` to the resolved initial location at zoom `14.0f` instead of `(0.0, 0.0)` at zoom 0.
• In `MapBoundsController` (`MapBehaviors.kt`), `currentLocation` SHALL be included in the `LaunchedEffect` keys so that when opening `Karten -> Karte` without an active track or route, arrival of the first live GPS fix automatically moves the camera to the athlete's current location.
3. *System Navigation Bar Inset Forwarding (`REQ-MAP-059.3`)*:
• `ATrainingTrackerMap` SHALL accept a configurable `contentPadding: PaddingValues = PaddingValues()` and pass it to `GoogleMap`, lifting the Google logo and map controls above the edge-to-edge system navigation bar.
• In `MapScreenWithTrack.kt`, `ATrainingTrackerMap` SHALL pass `WindowInsets.navigationBars.asPaddingValues()` (or equivalent bottom navigation padding).
• In Cockpit tracking, `contentPadding` SHALL respect fixed layout insets without dynamic lookahead padding oscillation loops (Rule 33).
4. *Top-Start Navigation Button on Global Map (`REQ-MAP-059.4`)*:
• In `MapScreenWithTrack.kt`, when displayed as the standalone `Karten -> Karte` screen, a top-start circular surface button (44dp × 44dp, `SurfaceContainerHigh`) SHALL be anchored at `Alignment.TopStart.padding(start = 16.dp, top = 16.dp).statusBarsPadding()`, providing a navigation entry point (`Menu` or `Back`) complementing the top-end layers FAB.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new refinement `REQ-MAP-059` refining `REQ-MAP-006` (*Global Map Screen*), `REQ-MAP-046` (*Map Bounds & Follow-Me Invariants*), and `REQ-UI-326` (*Edge-to-Edge System Bar Handling*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.6 (`ATT-3102`, commits `d7b00bf8`, `c6f65b71`): Rule 33 established single spatial authority in `followMeController`, zeroing dynamic content padding. Applying static window insets (`WindowInsets.navigationBars`) fully respects Rule 33.
3. *Root Reason for Existing Formulation*: `rememberCameraPositionState()` default was used without fallback coordinate resolution, resulting in Null Island when GPS fix was delayed; `ATrainingTrackerMap` hardcoded `0.dp` padding.
4. *Preservation of Core Invariants*: Rule 33 analytical lookahead preserved; `@Immutable TrackingMapState` contract tests (`TrackingMapIsolationContractTest`) preserved; zero regression to 1-Hz sensor performance.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `Karten -> Karte` or Cockpit map opened with no live GPS fix acquired yet,
• *When* the map camera initializes,
• *Then* the camera centers on the athlete's last known location (home base, most visited location, or recent workout start) at zoom 14.0f rather than `(0.0, 0.0)` at world zoom.
• *Given* `Karten -> Karte` opened with no track or route loaded,
• *When* the first live GPS fix is received,
• *Then* `MapBoundsController` animates/moves the camera to center on the new live location.
• *Given* `MapScreenWithTrack` in edge-to-edge display mode,
• *When* rendered on a device with a gesture or 3-button system navigation bar,
• *Then* the Google attribution logo is positioned above the navigation bar via bottom insets.
• *Given* `MapScreenWithTrack`,
• *When* rendered as `Karten -> Karte`,
• *Then* a 44dp circular Surface navigation button is anchored at the top-left with status bar padding.

**Invariants**: Rule 33 single spatial authority; `@Immutable TrackingMapState` isolation; zero reflection violations; zero database schema alterations.


### REQ-MAP-060: Local Bounds Proximity Guard & Initial Location Fallback [Verified]
- **Tests**: `TST-MAP-062`
- **System Requirement(s)**: Derived (SW-only) — Local viewport bounds proximity framing guard.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `ATrainingTrackerMap.kt`, `MapScreenWithTrack.kt`
- **Rationale**: To prevent multi-continent or hemisphere-wide bounding box fitting when opening the global map (`MapScreenWithTrack`) outside an active workout recording (`currentLocation == null`), avoiding disorientation caused by fitting segments worldwide (e.g. Europe and Cuba/Americas) (Sprint 2026-45.13, ATT-6212, refining `REQ-MAP-059` and `REQ-MAP-046`):
1. *Local Proximity Evaluation Guard (`REQ-MAP-060.1`)*:
• In `MapBoundsController` (`MapBehaviors.kt`), when evaluating whether a segment or route is local (`isLocal(target: LatLng)`) under `MapZoomFocus.LOCAL_SEGMENTS` or `MapZoomFocus.LOCAL_ROUTES`, the system SHALL evaluate proximity against `userPos = currentLocation ?: initialLocation`.
• If `userPos == null`, `isLocal(...)` SHALL return `false` (rather than `true`), preventing unanchored multi-continent or global bounds fitting across disparate geographic regions.
2. *Initial Location Forwarding & Fallback Anchoring (`REQ-MAP-060.2`)*:
• `MapBoundsController` SHALL accept an optional `initialLocation: LatLng? = null` parameter.
• `ATrainingTrackerMap` SHALL forward its resolved `initialLocation` (computed via `MapInitialLocationResolver.resolveInitialLocation`) to `MapBoundsController`, ensuring a stable geographic anchor exists prior to live GPS fix acquisition.
3. *Single-Shot Initial Bounds Fitting State Guard (`REQ-MAP-060.3`)*:
• In `MapBoundsController`, when `hasPoints` is false (no local segments or routes within the 1000m proximity threshold), the system SHALL only set `hasFittedInitialBounds = true` if `currentLocation != null`.
• If `currentLocation == null` (operating on `initialLocation` fallback), `hasFittedInitialBounds` SHALL remain false so that deferred live GPS fix arrival retains the ability to auto-align the camera once GPS fix is acquired (REQ-MAP-059.2).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new refinement `REQ-MAP-060` refining `REQ-MAP-059` (*Initial Map Camera Centering*) and `REQ-MAP-046` (*Map Bounds & Follow-Me Invariants*).
2. *Historical Origin & Commit Trace*: Sprint 2026-41.6 (`0101e12e` introduced `MapBoundsController` with `if (userPos == null) return true`) and Sprint 2026-45.12 (`8f8f959a`, `ATT-5880` resolved initial camera location but left `MapBoundsController` without `initialLocation` forwarding).
3. *Root Reason for Existing Formulation*: `isLocal` naively assumed showing all segments was preferable when user position was unknown; real-world multi-continent Strava segment datasets broke this assumption by creating transatlantic bounding boxes.
4. *Preservation of Core Invariants*: `MapInitialLocationResolver` cascade (`REQ-MAP-059.1`), deferred live GPS fix alignment (`REQ-MAP-059.2`), 1000m local threshold, and Rule 33 single spatial authority remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MapScreenWithTrack` opened without active tracking or live GPS fix (`currentLocation == null`) and segments existing across multiple continents (e.g. Europe and Cuba),
• *When* `MapBoundsController` processes `MapZoomFocus.LOCAL_SEGMENTS`,
• *Then* `isLocal` returns `false` for segments not within 1000m of `initialLocation` (or `false` if `userPos == null`), preventing `LatLngBounds.Builder` from constructing a hemisphere-wide bounding box.
• *Given* `MapBoundsController` with `currentLocation == null` and valid `initialLocation`,
• *When* segments exist within 1000m of `initialLocation`,
• *Then* only those local segments are fitted in `LatLngBounds`.
• *Given* `MapBoundsController` with `currentLocation == null` and no segments within 1000m of `initialLocation`,
• *When* `isMapLoaded == true`,
• *Then* camera remains anchored at `initialLocation` at zoom 14.0f and does not fit world bounds.

**Invariants**: Rule 33 single spatial authority; `MapInitialLocationResolver` priority cascade; zero reflection violations; zero database schema alterations.

### REQ-MAP-061: Strava Segment Synchronization Exception Containment & Coroutine Safety [Verified]
- **Tests**: `TST-MAP-063`
- **System Requirement(s)**: `SYSREQ-DEX-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SegmentsRepository.kt`, `SegmentListViewModel.kt`
- **Rationale**: The system SHALL catch and log unhandled exceptions during background and pull-to-refresh Strava segment synchronizations to prevent fatal application crashes during network dropouts, API timeouts, or malformed payload parsing, while strictly preserving coroutine cancellation semantics and guaranteeing background worker retry mechanisms (Sprint 2026-46.1, ATT-6165, refining `REQ-MAP-005` and `REQ-EXP-014`):
1. *Repository Async Synchronization Scope & Error Containment (`SegmentsRepository.kt`, `REQ-MAP-061.1`)*:
• In `SegmentsRepository.syncSegmentsAsync(bSportType)`, the system SHALL execute segment synchronization within the existing instance `repositoryScope` (`SupervisorJob() + Dispatchers.IO`) instead of creating an unmanaged, unhandled `CoroutineScope`.
• The synchronization invocation SHALL be enclosed in a `try ... catch (e: Exception)` block.
• If `e is CancellationException`, it SHALL be immediately rethrown to preserve structured coroutine cancellation.
• All other non-cancellation exceptions SHALL be caught and logged via `Log.e(TAG, ...)`, preventing uncaught coroutine exceptions from crashing the process.
2. *ViewModel Pull-to-Refresh Exception Containment (`SegmentListViewModel.kt`, `REQ-MAP-061.2`)*:
• In `SegmentListViewModel.onRefresh(sport)`, the call to `segmentsRepository.syncStarredSegments(sport)` within `viewModelScope.launch` SHALL be enclosed in a `try ... catch (e: Exception)` block.
• If `e is CancellationException`, it SHALL be immediately rethrown to ensure proper ViewModel lifecycle cancellation.
• All other non-cancellation exceptions SHALL be caught and logged, preventing pull-to-refresh gestures from crashing the app during offline or transient error states.
3. *Worker Retry & Invariant Preservation (`REQ-MAP-061.3`)*:
• `SegmentsRepository.syncStarredSegments(bSportType)` SHALL strictly retain its rethrow behavior (`throw e`) for non-cancellation exceptions to ensure calling WorkManager workers (such as `StravaSegmentsSyncWorker`) receive the failure and return `ListenableWorker.Result.retry()`.
• `SegmentsRepository.syncStarredSegments(bSportType)` SHALL guarantee that `_isSyncing.value = false` is executed in its `finally` block under both normal completion and exceptional termination.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new refinement `REQ-MAP-061` refining `REQ-MAP-005` (*Strava Segments and Routes as map overlays*) and `REQ-EXP-014` (*Reactive Strava Segment Synchronization Progress*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1078` introduced `syncSegmentsAsync` and `syncStarredSegments`. `SegmentListViewModel` added in Compose migration.
3. *Root Reason for Existing Formulation*: `syncStarredSegments` rethrows so `StravaSegmentsSyncWorker` can detect failures and trigger `Result.retry()`. `syncSegmentsAsync` was an asynchronous fire-and-forget helper where error handling was temporarily commented out during development.
4. *Preservation of Core Invariants*: Retaining `throw e` in `syncStarredSegments` preserves worker retry; preserving `CancellationException` maintains structured coroutine cancellation; `_isSyncing` always resets to `false` in `finally`.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `SegmentsRepository.syncSegmentsAsync` invoked while offline or when Strava API fails,
• *When* `syncStarredSegments` throws an `IOException` or `SerializationException`,
• *Then* the exception is caught, logged, and does not crash the application process, and `isSyncing` resets to `false`.
• *Given* an athlete triggering pull-to-refresh via `SegmentListViewModel.onRefresh` during a network failure,
• *When* `syncStarredSegments` throws an exception,
• *Then* the exception is caught and logged within `viewModelScope`, the app does not crash, and `isSyncing` resets to `false`.
• *Given* `StravaSegmentsSyncWorker` invoking `syncStarredSegments`,
• *When* a network or synchronization failure occurs,
• *Then* `syncStarredSegments` rethrows the exception, allowing `StravaSegmentsSyncWorker` to catch it and return `Result.retry()`.
• *Given* an active synchronization coroutine in `syncSegmentsAsync` or `onRefresh`,
• *When* the coroutine is cancelled,
• *Then* `CancellationException` is rethrown and not swallowed.

**Invariants**: Zero changes to SQLite database schemas; zero UI layout mutations; 100% full-suite unit test pass rate; structured coroutine cancellation strictly preserved.

### REQ-MAP-062: KnownLocationCard Sport Starts Breakdown Drill-Down Filter [Verified]
- **Tests**: `TST-MAP-064`
- **System Requirement(s)**: Derived (SW-only) — KnownLocationCard sport starts breakdown UI drill-down filter.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `KnownLocationsScreen.kt`, `WorkoutFilterCriteria.kt`, `ATrainingTrackerApp.kt`, `WorkoutSummariesTabbedScreen.kt`
- **Rationale**: In `KnownLocationCard`, tapping an individual sport badge (`SportStartsItem`: Bike, Run, Other) SHALL filter the workout list by the clicked `BSportType` rather than opening all workouts unfiltered (Sprint 2026-46.1, ATT-6321, refining `REQ-UI-470.6` and `REQ-UI-185`):
1. *Independent Sport Starts Touch Targets on KnownLocationCard (`KnownLocationsScreen.kt`, `REQ-MAP-062.1`)*:
• In `KnownLocationCard`, when `sportStarts.total > 0`, each rendered `SportStartsItem` (`Bike`, `Run`, `Other`) SHALL be an independent clickable element (`Modifier.clickable`) with dedicated test tag `location_starts_badge_${item.id}_${sportName.lowercase()}`.
• Tapping a specific sport badge SHALL invoke `onShowWorkoutsForSport(item, bSportType)` with the respective `BSportType` (`BSportType.BIKE`, `BSportType.RUN`, `BSportType.UNKNOWN`).
2. *Fallback Total Starts Touch Target (`KnownLocationsScreen.kt`, `REQ-MAP-062.2`)*:
• When `sportStarts.total == 0` (or when tapping the surrounding container without a sport badge hit), tapping the starts badge SHALL invoke `onShowWorkouts(item)` to display all workouts at that location unfiltered.
3. *Base Sport Type Filter Criteria Dimension (`WorkoutFilterCriteria.kt`, `REQ-MAP-062.3`)*:
• `WorkoutFilterCriteria` SHALL declare optional `bSportType: BSportType? = null`.
• `matches(workout)` SHALL evaluate `bSportType == null || workout.bSportType == bSportType`.
• `activeFilterCount` SHALL increment when `bSportType != null`.
• `bSportType` SHALL be serialized and deserialized in JSON (`toJson()` / `fromJson()`).
• `ActiveFilterChipsRow` SHALL render a removable filter chip when `bSportType != null` with 9-language localized label.
4. *Cross-Screen Navigation & Tab Synchronization (`ATrainingTrackerApp.kt`, `WorkoutSummariesTabbedScreen.kt`, `REQ-MAP-062.4`)*:
• In `ATrainingTrackerApp.kt`, `onShowWorkoutsForSport` SHALL configure `WorkoutFilterCriteria` with location bounds (`startLocationName`, `startLocationLat`, `startLocationLng`, `startLocationRadiusM`) and `bSportType`, set criteria in `WorkoutSummariesViewModel`, and navigate to `NavRoutes.WORKOUTS`.
• `WorkoutSummariesTabbedScreen` SHALL synchronize its active tab index to the specified sport tab (Index 1 for Bike, Index 2 for Run, Index 3 for Other).

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new refinement `REQ-MAP-062` refining `REQ-UI-470.6` (*Workout Starts Breakdown by Sport Type on KnownLocationCard*), `REQ-UI-185` (*Drill-Down Filter to View Workouts by Starting Location*), and `REQ-UI-469.2` (*Unboxed Starts Metric*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1643` (`REQ-UI-185`), `ATT-5887` (`REQ-UI-469.2`), `ATT-6210` (`71f11f9e8c`, `REQ-UI-470.6`).
3. *Root Reason for Existing Formulation*: Outer `Row` click was an interim implementation in ATT-6210 to retain the single-tap contract of `REQ-UI-185` before individual sport touch targets were separated.
4. *Preservation of Core Invariants*: Outer test tag `location_starts_badge_${item.id}`, unboxed typography, multi-color icons (`tint = Color.Unspecified`), 0-starts fallback, card edit/delete interactions, and 9-language translation parity are strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a `KnownLocationCard` with sport starts breakdown (`sportStarts.total > 0`),
• *When* the athlete taps the Bike badge (`location_starts_badge_${item.id}_bike`),
• *Then* `onShowWorkoutsForSport` is invoked with `BSportType.BIKE`, navigating to `NavRoutes.WORKOUTS` with `WorkoutFilterCriteria` configured for that location and `BSportType.BIKE`, and opening the Bike tab.
• *Given* a `KnownLocationCard` with sport starts breakdown,
• *When* the athlete taps the Run badge (`location_starts_badge_${item.id}_run`),
• *Then* `onShowWorkoutsForSport` is invoked with `BSportType.RUN`, opening the workout list filtered by location and `BSportType.RUN`.
• *Given* a `KnownLocationCard` with sport starts breakdown,
• *When* the athlete taps the Other badge (`location_starts_badge_${item.id}_other`),
• *Then* `onShowWorkoutsForSport` is invoked with `BSportType.UNKNOWN`, opening the workout list filtered by location and `BSportType.UNKNOWN`.
• *Given* a `KnownLocationCard` with `sportStarts.total == 0` ("0 Starts"),
• *When* the athlete taps the starts badge,
• *Then* `onShowWorkouts` is invoked without a sport filter, opening all workouts for that location.

**Invariants**: Zero changes to SQLite database schemas; zero disruption to existing location drill-down tests; backward-compatible JSON serialization in `WorkoutFilterCriteria`.

### REQ-MAP-063: Cross-Surface Centered Material Heart Marker Parity for Known Locations [Verified]
- **Tests**: `TST-MAP-065`
- **System Requirement(s)**: Derived (SW-only) — Cross-surface Material heart marker icon visual parity.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `EditKnownLocationDialog.kt`, `MapContentScope.kt`, `MapUtils.kt`
- **Rationale**: To achieve visual parity and concentric spatial alignment across all map surfaces displaying Lieblingsorte (Known Locations) per Rule 80 (`docs/coding_standards.md` §1.11), the detail/edit map view and the global map view SHALL render the centered Material heart glyph marker (`createCenteredHeartGlyphMarker`) with a centered anchor (`Offset(0.5f, 0.5f)`), replacing the legacy standing pin (`createHeartPinMarker`):
1. *Edit/Detail Dialog Map Marker Parity (`EditKnownLocationDialog.kt`, `REQ-MAP-063.1`)*:
• In `EditKnownLocationDialog.kt` (`LocationMiniMap`), the system SHALL instantiate `createCenteredHeartGlyphMarker` with `heartColor = TTColor.GeofencePin`, `outlineColor = Color.White`, and `alpha = 0.85f`.
• The `Marker` composable SHALL specify `anchor = Offset(0.5f, 0.5f)` to ensure the glyph sits concentrically in the geofence circle center.
• In `LocalInspectionMode.current == true` (Compose preview), it SHALL display `Icons.Default.Favorite` (centered in the geofence preview) instead of `R.drawable.my_locations`.
2. *Global Inspection Map Marker Parity (`MapContentScope.kt`, `REQ-MAP-063.2`)*:
• In `MapContentScope.kt` (`locationData.forEach`), the system SHALL render each known location using `createCenteredHeartGlyphMarker(context, primaryColor, Color.White, alpha = 0.85f)`.
• The `Marker` composable SHALL specify `anchor = Offset(0.5f, 0.5f)`, ensuring concentric alignment with the geofence circle.
3. *Legacy Pin Deprecation & Invariant Preservation (`MapUtils.kt`, `REQ-MAP-063.3`)*:
• `createHeartPinMarker` in `MapUtils.kt` SHALL be annotated with `@Deprecated` for backwards binary compatibility.
• All existing geofence circle colors (`TTColor.GeofenceFill`, `TTColor.GeofenceStroke`), click handlers, titles, and dark mode anti-flash overlays MUST remain intact.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new refinement `REQ-MAP-063` refining `REQ-UI-470.2` (*Canonical Material Heart Glyph Marker & Opaque Halo*) and `REQ-MAP-021` (*Map Styling*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-1816` (`44d51eac`), `ATT-5884` (`ce73d561`), `ATT-6211` (`9e49a75d`).
3. *Root Reason for Existing Formulation*: The standing pin with heart cutout was an interim marker design inherited from general POIs before `KnownLocationThumbnailMap` introduced the concentric Material heart glyph with opaque halo in ATT-6211.
4. *Preservation of Core Invariants*: Geofence radius scaling, circle strokes, dark mode contrast, click callbacks, marker titles, and touch targets remain 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `EditKnownLocationDialog` (`LocationMiniMap`) opened for an existing or new Lieblingsort,
• *When* the map is displayed,
• *Then* the marker is rendered as a centered Material heart glyph (`createCenteredHeartGlyphMarker`) with `anchor = Offset(0.5f, 0.5f)` sitting concentrically within the geofence circle.
• *Given* the global map screen (`MapScreenWithTrack`),
• *When* the "Lieblingsorte" layer is enabled,
• *Then* all known location markers render as centered Material heart glyphs with `anchor = Offset(0.5f, 0.5f)`.
• *Given* `EditKnownLocationDialog` rendered in Compose `@Preview` (`LocalInspectionMode`),
• *When* inspecting the preview,
• *Then* `Icons.Default.Favorite` is rendered at the center.

**Invariants**: Zero changes to SQLite database schemas; zero UI regression in existing map tests; binary compatibility preserved for `MapUtils.kt`.

### REQ-MAP-064: Workout Climb Ingestion, Spatial Deduplication & Toggleable Map Climbs Layer [Verified]
- **Tests**: `TST-MAP-066`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutRepository.kt`, `GeneralMapLayer.kt`, `MapFragmentWithTrackViewModel.kt`, `MapScreenWithTrack.kt`, `MapContentScope.kt`, `LiveClimbsRepository.kt`
- **Rationale**: Currently, `ClimbsDatabaseManager` (`Climbs.db`) is only populated when importing GPX routes in `RoutesRepository`. Athletes recording free workouts or importing historical workouts/backups have an empty `Climbs.db`, preventing Free-Riding Live ClimbPro (`LiveClimbsRepository`) from operating on conquered terrain. Furthermore, the general map screen (`MapScreenWithTrack`) lacks a toggleable layer to view stored climbs and inspect elevation profiles. The system SHALL extract qualifying climbs from recorded and imported workouts, persist them to `Climbs.db` with 50m spatial deduplication, expose a toggleable `CLIMBS` layer in `GeneralMapLayer`, render climb polylines/markers on `MapScreenWithTrack`, and open `ClimbDetailSheet` on climb tap (ATT-2766, refining `REQ-MAP-027`, `REQ-MAP-055`, and `REQ-UI-322`):
1. *Post-Workout & Import Climb Extraction (`WorkoutRepository.kt`, `REQ-MAP-064.1`)*:
• Upon workout completion or import (`isNewImportOrFinish` in `reloadWorkoutData`), the system SHALL retrieve the session's track points via `getWorkoutTrackPoints(workoutId, TrackType.BEST)` on `Dispatchers.IO`.
• If `points.size >= 2`, the system SHALL detect climbs via `ClimbDetector.detectClimbs(points, routeId = null)`.
• If qualifying climbs are detected, they SHALL be persisted to `Climbs.db` via `ClimbsDatabaseManager.insertClimbsWithDeduplicationBatch(detectedClimbs, thresholdMeters = 50.0f)`.
• Following successful insertion, `LiveClimbsRepository.refreshClimbs()` SHALL be invoked to ensure immediate free-riding live ClimbPro awareness.
2. *General Map Layer Model & Default Preferences (`GeneralMapLayer.kt`, `REQ-MAP-064.2`)*:
• `enum class GeneralMapLayer` SHALL declare entry `CLIMBS` alongside `ROUTES`, `SEGMENTS`, `KNOWN_LOCATIONS`, `TRACK`, and `CLUSTERS` (total 6 entries).
• `GeneralMapLayer.DEFAULT_ENABLED` SHALL remain `setOf(ROUTES, SEGMENTS, KNOWN_LOCATIONS, TRACK)`, strictly excluding `CLIMBS` (and `CLUSTERS`) to prevent initial visual clutter.
• String resource `map_layer_climbs` SHALL maintain 100% parity across all 9 supported locales (values, values-de, values-es, values-fr, values-it, values-ja, values-nl, values-pl, values-pt).
3. *ViewModel State & Dynamic Layer Gating (`MapFragmentWithTrackViewModel.kt`, `REQ-MAP-064.3`)*:
• `MapFragmentUIState` SHALL expose `val climbs: List<Climb> = emptyList()`.
• `MapFragmentWithTrackViewModel` SHALL observe `enabledLayers` and query `ClimbsDatabaseManager.getAllClimbs()` on `Dispatchers.IO` / `defaultDispatcher` when `GeneralMapLayer.CLIMBS in enabledLayers`. When disabled, `climbs` in `uiState` SHALL emit `emptyList()`.
4. *Map Screen Visual Styling & Tap-to-Inspect Interaction (`MapScreenWithTrack.kt`, `MapContentScope.kt`, `REQ-MAP-064.4`)*:
• `MapScreenWithTrack` layer menu SHALL render a toggle item for `GeneralMapLayer.CLIMBS` using `stringResource(R.string.map_layer_climbs)`.
• In `ATrainingTrackerMap`, climb polylines SHALL only be composed when `GeneralMapLayer.CLIMBS in enabledLayers`.
• Tapping a climb polyline or marker SHALL select the climb and open `ClimbDetailSheet(climb = selectedClimb, onDismiss = { selectedClimb = null })`.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new refinement `REQ-MAP-064` refining `REQ-MAP-027` (*ClimbPro Real-Time Live Climb Cockpit Sheet*), `REQ-MAP-055` (*Climb Engine Optimization*), and `REQ-UI-322` (*General Map Layers*).
2. *Historical Origin & Commit Trace*: Ticket `ATT-2565` (`c7438e78`, ClimbPro), `ATT-3053` (`cf4ba98b`, ClimbDetailSheet), `ATT-5074` (`3c261ef4`, GeneralMapLayer.CLUSTERS).
3. *Root Reason for Existing Formulation*: Climbs were originally populated exclusively from GPX route imports in `RoutesRepository`. Free-riding climb awareness was architected in `LiveClimbsRepository` but remained inactive for athletes not using GPX routes.
4. *Preservation of Core Invariants*: 50m spatial deduplication threshold is strictly preserved; route climb associations (`routeId`) remain intact; existing layer preferences format and non-cluttering defaults (`CLIMBS` excluded from `DEFAULT_ENABLED`) are preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete finishing or importing a workout containing qualifying ascents,
• *When* post-workout processing runs in `WorkoutRepository.reloadWorkoutData`,
• *Then* detected climbs are persisted to `Climbs.db` with 50m start/summit spatial deduplication (`routeId = null`), and `LiveClimbsRepository` refreshes its climb candidates.
• *Given* the general map screen (`MapScreenWithTrack`),
• *When* the user enables the `GeneralMapLayer.CLIMBS` layer,
• *Then* stored climbs from `Climbs.db` are rendered with category-specific colors and tapping any climb opens `ClimbDetailSheet`.
• *Given* a fresh install or unconfigured map layer preferences,
• *When* opening `MapScreenWithTrack`,
• *Then* `GeneralMapLayer.CLIMBS` is disabled by default, preventing initial visual map clutter.

**Invariants**: `Climbs.db` SQLite schema v1 integrity; zero modification to `PathPreviewMap.kt` or `ui/clusters/*` (Lane 3 isolation); 100% test pass rate across full test suite.

### REQ-MAP-065: LiveSegmentsRepository Concurrency Safety & Immutability [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-067`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `app/src/main/java/com/atrainingtracker/trainingtracker/segments/LiveSegmentsRepository.kt`
- **Rationale**: In `LiveSegmentsRepository.kt`, `_liveSegments` (`MutableStateFlow<List<LiveSegment>>`) is updated concurrently from `reconcileSegments` (database synchronization) and `updateLiveSegments` (GPS location listener) under `Dispatchers.Default`. Non-atomic read-modify-write operations (`_liveSegments.value = ...`) lead to lost updates, overwriting active segment status transitions or newly synced segments. Furthermore, `LiveSegmentMath` declares 6 mutable `var` properties, and in-place field mutations invalidate compare-and-set retry idempotency. In addition, line 126 contains a redundant dead `.collect()` call. The system SHALL modernize `LiveSegmentsRepository` with atomic `_liveSegments.update { ... }` operations, convert `LiveSegmentMath` to an immutable data structure (`val` only), utilize pure state copying, and eliminate dead collection code:
1. *Atomic StateFlow Update & Lost Update Elimination (`REQ-MAP-065.1`)*:
• In `LiveSegmentsRepository.kt`, all updates to `_liveSegments` across `reconcileSegments` and `updateLiveSegments` SHALL be executed atomically using `_liveSegments.update { ... }`.
• Direct non-atomic assignments (`_liveSegments.value = ...`) SHALL be strictly prohibited.
2. *LiveSegmentMath Immutability & Functional Transformation (`REQ-MAP-065.2`)*:
• `LiveSegmentMath` SHALL be strictly immutable with all properties declared as `val`.
• Tracking loops and gate calculations SHALL use pure state transformations returning new immutable `LiveSegmentMath` and `LiveSegment` copies without in-place mutation, guaranteeing idempotent CAS retries.
3. *Dead Coroutine Collector Elimination (`REQ-MAP-065.3`)*:
• The redundant trailing `.collect()` call at line 126 on `banalRepository.currentLocation.collect { ... }` SHALL be removed.
4. *Preservation of Live Segment Tracking Invariants (`REQ-MAP-065.4`)*:
• Gate crossing detection, bearing thresholds (45°), along-track distance calculation, PR delta computation, and public `liveSegments` StateFlow contracts SHALL remain 100% functionally identical.

**Requirement Archaeology & Chesterton's Fence Audit**:
1. *Original Requirement ID & Target*: Net-new refinement `REQ-MAP-065` refining `REQ-GEO-001` (*Polyline Engine & Live Segments*). Targets `LiveSegmentsRepository.kt`.
2. *Historical Origin & Commit Trace*: Sprint 2026-41 (`ATT-2582`), where Kotlin coroutines were initially integrated for segment tracking.
3. *Root Reason for Existing Formulation*: Early implementation assumed sequential single-threaded execution, overlooking multi-threaded races on `Dispatchers.Default`.
4. *Preservation of Core Invariants*: Gate crossing detection, bearing tolerance (45°), along-track progress computation, PR delta formatting, and existing UI StateFlow contracts are 100% preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* high-frequency GPS updates and asynchronous segment database reloads running concurrently across multiple threads on `Dispatchers.Default`,
• *When* updating `_liveSegments`,
• *Then* all segment state transitions (e.g. crossing start gate -> `ON_SEGMENT`) and newly synchronized segments are preserved without lost updates.
• *Given* an active live segment,
• *When* location updates process tracking math,
• *Then* existing `LiveSegmentMath` instances are never mutated in-place; a new immutable copy is emitted.
• *Given* repository initialization,
• *When* location flow collection is launched,
• *Then* it executes cleanly as a single terminal collector without trailing dead calls.
• *Given* existing segment tracking test cases,
• *When* tests run,
• *Then* 100% pass rate is maintained with zero behavioral regressions.

**Invariants**: Zero lost updates; pure immutable state transitions; 100% test pass rate across `LiveSegmentsRepositoryTest`.

### REQ-MAP-066: Historical Workout Climb Backfill & Backup Self-Healing Parity [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-068`
- **System Requirement(s)**: `SYSREQ-TRK-008`, `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `WorkoutRepository.kt`, `ClimbsDatabaseManager.kt`, `DatabaseSchemaRegistry.kt`, `DatabaseConnectionManager.kt`, `MigrationEngine.kt`
- **Rationale**: Prior to `V5.0.0`, `Climbs.db` did not exist; `ATT-2766` added climb ingestion exclusively for newly recorded or imported workouts. Pursuant to `Rule 80` (*Three-Way Parity: Live + Import + Historical Database Self-Healing*), legacy workouts present in `WorkoutSummaries.db` / `WorkoutSamples.db` and legacy `.attbackup` restores lacking `Climbs.db` leave athletes without climb coverage in `Climbs.db`. Furthermore, `Climbs.db` must participate in schema version tracking and database connection quiescence. The system SHALL execute an idempotent background backfill for historical workouts, register `Climbs.db` in `DatabaseSchemaRegistry` and `DatabaseConnectionManager`, and self-heal on restore of legacy backups:
1. *One-Time Historical Workout Backfill (`REQ-MAP-066.1`)*:
• `WorkoutRepository` SHALL inspect `SharedPreferences` for boolean flag `climbs_workout_backfill_v1`.
• When un-set or false, `WorkoutRepository` SHALL launch an asynchronous background task on `Dispatchers.IO` iterating finished outdoor GPS workouts (`Sport IN ('BIKE', 'RUN', 'UNKNOWN')`, non-trainer, non-empty `mapPolyline`, $\ge 2$ track points).
• The system SHALL extract qualifying climbs via `ClimbDetector.detectClimbs(points, routeId = null, context = application)` and insert them into `Climbs.db` via `ClimbsDatabaseManager.insertClimbsWithDeduplicationBatch(detected, thresholdMeters = 50.0f)`.
• Upon completion, `climbs_workout_backfill_v1` SHALL be set to `true` in `SharedPreferences`, and `LiveClimbsRepository.refreshClimbs()` SHALL be invoked. Subsequent calls SHALL be O(1) no-ops.
2. *Database Registry & Connection Quiescence Parity (`REQ-MAP-066.2`)*:
• `DatabaseSchemaRegistry` SHALL register `ClimbsDbHelper.DATABASE_NAME` (`Climbs.db`) mapped to version 1 (`ClimbsDbHelper.DATABASE_VERSION`).
• `DatabaseConnectionManager.getActiveDatabases(context)` SHALL include `ClimbsDatabaseManager.getInstance(context).database`, participating in WAL checkpointing (`checkpointWithRetry`), safe connection shutdown, and VACUUM snapshots.
• `ClimbsDatabaseManager` SHALL expose `val database: SQLiteDatabase get() = dbHelper.writableDatabase` and `fun getDatabase(): SQLiteDatabase`.
3. *Backup Restore Self-Healing (`REQ-MAP-066.3`)*:
• In `MigrationEngine.performFullRestore()`, when restoring an archive where `Climbs.db` was absent from the staged databases directory, the system SHALL clear/reset `climbs_workout_backfill_v1` in restored preferences to trigger automatic historical backfill on next launch.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete updating from a legacy version with historical outdoor workouts and unset `climbs_workout_backfill_v1`,
• *When* `WorkoutRepository` initializes,
• *Then* qualifying climbs are extracted into `Climbs.db` with 50m spatial deduplication, `climbs_workout_backfill_v1` is set to true, and `LiveClimbsRepository.refreshClimbs()` is called.
• *Given* `climbs_workout_backfill_v1` is true,
• *When* `WorkoutRepository` starts or backfill is triggered,
• *Then* zero database scanning occurs and the function returns 0 immediately.
• *Given* `DatabaseSchemaRegistry` and `DatabaseConnectionManager`,
• *When* queried,
• *Then* `Climbs.db` is present in `getSupportedDatabases()` (version 1) and its open SQLite connection is included in `getActiveDatabases(context)`.
• *Given* an `.attbackup` archive lacking `Climbs.db`,
• *When* `MigrationEngine.performFullRestore` executes,
• *Then* `climbs_workout_backfill_v1` is cleared/set to false in preferences so the backfill re-runs upon app restart.

**Invariants**: Zero modification to existing climb detection logic; strictly non-blocking IO startup execution; 50m deduplication threshold preserved; 100% test pass rate.

### REQ-MAP-067: Reactive Stored Climbs Flow & ViewModel Repository Decoupling [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-069`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LiveClimbsRepository.kt`, `MapFragmentWithTrackViewModel.kt`, `RepositoryUiCleanlinessContractTest.kt`
- **Rationale**: In `ATT-2766`, `MapFragmentWithTrackViewModel.kt` injected `ClimbsDatabaseManager` directly and implemented `mapClimbsFlow` by mapping exclusively over `enabledLayers`. This introduced two defects: (1) newly stored climbs (from GPX imports, workout finishes, or backfill) did not render on `MapScreenWithTrack` while `CLIMBS` was already toggled ON until manually toggled off and back on; (2) direct database access from a ViewModel violated clean architecture layering (`ATT-432`). The system SHALL expose reactive `allStoredClimbs` on `LiveClimbsRepository`, combine it with `enabledLayers` in `MapFragmentWithTrackViewModel`, and decouple `MapFragmentWithTrackViewModel` from `ClimbsDatabaseManager`:
1. *Reactive Stored Climbs StateFlow (`REQ-MAP-067.1`)*:
• `LiveClimbsRepository` SHALL expose `val allStoredClimbs: StateFlow<List<Climb>>`.
• Upon initialization and whenever `refreshClimbs()` is invoked, `LiveClimbsRepository` SHALL query all stored climbs from `ClimbsDatabaseManager.getAllClimbs()` on `Dispatchers.IO` and emit them to `_allStoredClimbs`.
2. *ViewModel Repository Decoupling & Reactive Layer Combination (`REQ-MAP-067.2`)*:
• `MapFragmentWithTrackViewModel` SHALL inject `LiveClimbsRepository` instead of `ClimbsDatabaseManager`.
• Direct references, imports, and calls to `ClimbsDatabaseManager` in `MapFragmentWithTrackViewModel` SHALL be removed.
• `mapClimbsFlow` SHALL combine `enabledLayers` and `liveClimbsRepository.allStoredClimbs`. When `GeneralMapLayer.CLIMBS in enabledLayers`, it SHALL emit the live stored climbs list; when disabled, it SHALL emit `emptyList()`.
3. *Architectural Cleanliness Enforcement (`REQ-MAP-067.3`)*:
• `RepositoryUiCleanlinessContractTest` SHALL remove `MapFragmentWithTrackViewModel` from the grandfathered database access exclusion list.
• All ViewModels in `ui/map/` MUST satisfy zero direct database manager imports.

**Acceptance Criteria (Given-When-Then)**:
• *Given* `MapScreenWithTrack` with `GeneralMapLayer.CLIMBS` enabled,
• *When* new climbs are inserted into `Climbs.db` and `refreshClimbs()` is invoked,
• *Then* `uiState.climbs` emits the updated climb list immediately without manual layer toggling.
• *Given* `MapFragmentWithTrackViewModel`,
• *When* inspected via compile-time reflection and `RepositoryUiCleanlinessContractTest`,
• *Then* zero references or imports of `ClimbsDatabaseManager` exist.
• *Given* `GeneralMapLayer.CLIMBS` is disabled,
• *When* `allStoredClimbs` updates,
• *Then* `uiState.climbs` continues to emit `emptyList()`, preventing unnecessary map recomposition.

**Invariants**: Route-filtered live tracking state in `LiveClimbsRepository.allClimbs` preserved; zero direct database manager imports in `ui/map/` ViewModels; 100% test pass rate.

### REQ-RAD-006: Aftermath Map Traffic Hotspot Markers [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-RAD-006`
- **System Requirement(s)**: Derived (SW-only) — Post-workout aftermath map traffic hotspot visualization
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `WorkoutRepository.kt`, `RadarPassMarkerExtractor.kt`, `MapModels.kt`, `RadarPassMarkerMath.kt`, `MapLayers.kt`, `MapContentScope.kt`, `ATrainingTrackerMap.kt`, `Color.kt`, `ic_radar_map_car.xml`, `ic_radar_map_truck.xml`
- **Rationale**: Athletes reviewing cycling workouts need visual spatial context on where overtaking vehicles passed and where high-speed or close-pass threats occurred along the route without giant teardrop pins obscuring the road or 1,000+ pass events causing map frame drops (`ATT-5088`, refined by `ATT-8735` and `ATT-9812`). The system SHALL detect vehicle passes from recorded radar telemetry and render ~2× legible, zoom-scaled, viewport-culled, road-rotated top-down cockpit car/truck icons centered on the track across all aftermath map views.
- **Description**:
  1. *Pass Event, Per-Pass Large-Vehicle Delta & Local Road-Heading Extraction (`REQ-RAD-006.1`)*: `WorkoutRepository.getWorkoutMarkers()` (delegating to `RadarPassMarkerExtractor.extract()`) SHALL identify sample intervals where $\Delta \text{RADAR\_VEHICLE\_COUNT} > 0$ with valid GPS coordinates, track per-pass `radarLargeVehicleCount` delta (`> prevLargeVehicles` rather than cumulative `> 0`) to distinguish heavy trucks/buses from cars accurately, compute local GPS track heading `bearingDeg` (`[0f, 360f)`, deterministic `0f` fallback when adjacent distinct GPS trackpoints are missing) in a single `O(1)` streaming pass via `RadarPassBearingStreamTracker` / `computeRadarPassBearingDeg()`, and emit flat centered (`flat = true`, `rotation = bearingDeg`, `anchor = Offset(0.5f, 0.5f)`) `LocationMarker` instances carrying `RadarPassMarkerData` (`passIndex`, `colorCategory`, `isLargeVehicle`, `approachSpeedMps`, `passingDistanceM`, `bearingDeg`).
  2. *Cockpit-Aligned Top-Down Car & Articulated Truck Icons with Dual-Contrast Rim (`REQ-RAD-006.2`)*: `renderRadarPassMarkerBitmap()` SHALL render top-down overhead car (sedan) and articulated truck (tractor cab + ribbed cargo trailer) bitmaps visually aligned with the live cockpit (`RadarTopDownVehicleMarker`), facing UP (`0°` North, headlights top / taillights bottom) with proportional car (`width ≈ 0.64×height`) and longer truck (`height ≈ 1.30×car`, `width ≈ 0.70×car`) dimensions, layered outer dark scrim (`TTColor.RadarFullScreenMarkerScrim`) + opaque white halo (`TTColor.RadarMapIconOutlineLight`) for crisp Light, Dark, and AMOLED map legibility, and updated top-down `ic_radar_map_car.xml` / `ic_radar_map_truck.xml` drawables.
  3. *Hazard & Closing-Speed Color Priority (`REQ-RAD-006.3`)*: `resolveRadarPassColorCategory()` and `resolveRadarPassColor()` SHALL encode marker color via centralized `Color.kt` tokens in strict priority order: (1) Brown (`TTColor.RadarClosePassBrown`) when `passingDistanceM != null && passingDistanceM < closePassThresholdM`; (2) Red (`TTColor.RadarThreatRed`) when relative closing speed `>= 15.0 m/s` (`54 km/h`); (3) Amber/Orange (`TTColor.RadarThreatAmber`) when `[7.0, 15.0) m/s`; (4) Green (`TTColor.RadarClearGreen`) when `< 7.0 m/s`. Higher-severity passes SHALL layer above lower-severity passes (`zIndex = 60f..63f`).
  4. *Zoom-Out Suppression, ~2× Zoom Scaling, GPU Road-Heading Rotation, Viewport Culling & Bounded `O(1)` Cache (`REQ-RAD-006.4`)*: `RadarPassMarkerLayer` SHALL hide all radar icons (`0` markers) when `currentZoom < 14.5f`, scale top-down car icon heights monotonically across 5 quantized zoom buckets (`16, 20, 24, 30, 36 dp`, ~2× larger than `ATT-8735` for real-map legibility and tapability; trucks proportionally `21..47 dp`), orient every marker along the road via GPU `Marker(flat = true, rotation = bearingDeg, anchor = Offset(0.5f, 0.5f))`, cull active markers to hysteresis-buffered visible viewport bounds (`MapViewportBounds`) for smooth 1,000+ pass performance, share `BitmapDescriptor`s strictly via bounded `O(1)` `RadarPassMarkerIconCache` (`<= 40` entries max across `4 colors x 2 vehicle shapes x 5 zoom buckets`; `<= 20` for V1 car-only rides; `0` extra bitmaps per rotation angle), and eliminate duplicate-title `MarkerLayer` `key(...)` collisions.
  5. *Non-Radar Invariant (`REQ-RAD-006.5`)*: Workouts recorded without radar telemetry SHALL emit `0` radar markers with zero viewport-bounds recomposition overhead and zero regressions to standard start/stop/extrema/draggable markers.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a completed workout containing recorded vehicle passes across low (`< 7 m/s`), moderate (`7–15 m/s`), high (`>= 15 m/s`), and V2 close-pass (`< closePassThresholdM`) speeds/distances along curved or cardinal roads,
• *When* the athlete views the track on `TrackOnMapScreen.kt` / `FullScreenWorkoutMapOverlay.kt`,
• *Then* zoomed-out overview levels (`< 14.5`) show `0` radar markers, zoomed-in street levels show ~2× (`16..36 dp` car / `21..47 dp` truck) top-down cockpit-aligned car/truck icons rotated flat along the road heading in Green/Amber/Red/Brown priority order with Light/Dark/AMOLED contrast, and subsequent cars after a truck pass are accurately marked as cars via per-pass delta tracking.
• *Given* a workout with 1,000+ recorded radar passes across arbitrary road headings,
• *When* panning and zooming across zoom buckets,
• *Then* active `Marker` composables are strictly culled to visible viewport bounds + margin and `RadarPassMarkerIconCache` stays bounded (`<= 40` entries total, zero extra bitmaps per angle).
• *Given* a workout recorded without radar data,
• *When* inspecting the aftermath map,
• *Then* zero traffic markers are generated and standard track markers render unaffected.

**Invariants**: Exact GPS trackpoint correlation; road-aligned GPU `flat = true` rotation with `0f` fallback; zero `ic_map_pin_base`/`bike_radar` pin regression; `O(1)` bounded bitmap cache (`<= 40`); zero extraneous markers or recomposition churn on non-radar sessions; Compose Strong Skipping preserved on `MapContentScopeImpl.Render`.

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: Refines `REQ-RAD-006` in `docs/requirements/req_maps_navigation.md` (and aligns `REQ-TRK-073.5` in `docs/requirements/req_tracking_cockpit_part2.md`).
2. *Historical Origin & Commit Trace*: Commit `624bea5e` (`ATT-5088`, initial aftermath map radar hotspot markers), commit `f2c2e15e` (`ATT-5096`, V2 close-pass hazard markers), and commit `bc8e91bf` (`ATT-8735`, zoom-scaled closing-speed car/truck icons & 1,000+ pass culling).
3. *Root Reason for Existing Formulation*: `ATT-8735` replaced legacy `36 dp` teardrops with compact `8..18 dp` front-facing silhouettes; live Pixel 10 PO review showed `8..18 dp` read too small on real maps and front-facing silhouettes felt out of perspective on a top-down map compared to `ATT-8959`'s overhead `RadarTopDownVehicleMarker` design (`ATT-9812`).
4. *Preservation of Core Invariants*: Preserves `< 14.5f` overview cutoff, 1,000+ pass hysteresis viewport culling, bounded `<= 40` `RadarPassMarkerIconCache` via GPU `flat = true` rotation, per-pass delta `radarLargeVehicleCount`, localized tooltip titles (`radar_marker_*_title`), non-radar workout isolation, draggable fingerprint marker stability, and cross-surface parity across all `ATrainingTrackerMap` aftermath screens.

### REQ-CLM-008: Live Climb Detection Movement-Bearing Gating & Cache Reconciliation [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CLM-008`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LiveClimbsRepository.kt`
- **Rationale**: When stationary or indoors (`Nicht gestartet` / `IDLE`), `banalRepository.currentBearing` is null. Previously, `LiveClimbsRepository` substituted `0.0°` (due North), causing stored climbs within 250m whose initial segment pointed North (315°..45°) to falsely trigger `LiveClimbStatus.APPROACHING` and display `LiveClimbSheet`. The system SHALL require a non-null movement bearing before matching approaching climbs, preserve active tracking during mid-climb pauses, and reconcile `_activeLiveClimb` on database refresh:
1. *Movement-Bearing Gating (`REQ-CLM-008.1`)*:
• `LiveClimbsRepository.updateTracking(location: LatLng, bearing: Double?)` SHALL accept a nullable movement bearing, eliminating synthetic `?: 0.0` North fallback.
• In candidate climb scanning (`LiveClimbStatus.APPROACHING`), when `currentLive == null` or finished, the system SHALL evaluate initial segment heading difference (`bearingDiff <= 45.0`) only when `bearing != null`.
• When `bearing == null`, candidate evaluation SHALL NOT match new climbs, and `_activeLiveClimb` SHALL remain null.
2. *Mid-Climb Pause Progress Retention (`REQ-CLM-008.2`)*:
• When an athlete is already in `LiveClimbStatus.ON_CLIMB` or actively `LiveClimbStatus.APPROACHING`, receiving `bearing == null` (such as a temporary stop on a steep ascent or pause at traffic light) SHALL NOT cancel or clear the active climb.
• Progress evaluation SHALL continue using orthogonal polyline projection via `PolylineProgressTracker.projectLocation` and distance-to-summit checks.
3. *Active Climb Cache Reconciliation on Database Refresh (`REQ-CLM-008.3`)*:
• In `LiveClimbsRepository.refreshClimbs(activeRouteId: Long?)`, after reloading `_allClimbs` (from route climbs or `ClimbsDatabaseManager.getAllClimbs()`), the system SHALL verify whether `_activeLiveClimb.value?.climb?.id` is still present in the updated `_allClimbs.value`.
• If the active climb ID is absent from `_allClimbs.value` (e.g. deleted or filtered out by a route change), `LiveClimbsRepository` SHALL immediately clear `_activeLiveClimb.value = null`.

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: Amends `REQ-MAP-027` (Section 3: Live Climb Tracking Engine) in `LiveClimbsRepository.kt`.
2. *Historical Origin & Commit Trace*: Commit `045e14d4` (`ATT-1281`, sprint `2026-40.14`).
3. *Root Reason for Existing Formulation*: Elvis fallback `?: 0.0` was introduced to satisfy non-null `Double` parameter in `updateTracking`, assuming GPS bearing would always accompany GPS fix.
4. *Preservation of Core Invariants*: Spatial thresholds (approach 250m, start gate 30m, summit gate 35m) and heading divergence limit (45°) remain strictly preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* an athlete is stationary (`banalRepository.currentBearing.value == null`) near a climb start (< 250m) heading North (18°),
• *When* `banalRepository.currentLocation` emits a GPS fix,
• *Then* `LiveClimbsRepository` does not substitute `0.0°` and `_activeLiveClimb.value` remains `null`.
• *Given* an athlete actively on a climb (`LiveClimbStatus.ON_CLIMB`) who pauses mid-ascent (`currentBearing == null`),
• *When* a stationary GPS fix arrives on the climb polyline,
• *Then* `ON_CLIMB` progress remains latched and is not cleared.
• *Given* `_activeLiveClimb` references a climb ID that was deleted or filtered out of `_allClimbs`,
• *When* `refreshClimbs()` runs,
• *Then* `_activeLiveClimb.value` is immediately reset to `null`.

**Invariants**: Zero false approaching triggers while stationary; zero drop of active climbs during mid-ascent pauses; 100% test pass rate across `LiveClimbsRepositoryTest`.

### REQ-CLM-009: Climb Detection Spike Guards, DEM Ground-Truth Cross-Validation & Corrupted Climbs Self-Healing [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CLM-009`
- **System Requirement(s)**: `SYSREQ-TRK-008`, `SYSREQ-DEX-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `ClimbDetector.kt`, `WorkoutRepository.kt`
- **Rationale**: `Climbs.db` contains corrupted climbs (e.g. `541m @ 104.6%`, `max_grade = 367.4%` on a flat residential street) and phantom climbs caused by cold-air barometer thermal drift on winter commutes (`+50m` drift vs `-9.6m` DEM). `ClimbDetector` lacks vertical jump and gradient ceiling checks, `WorkoutRepository` feeds raw `ALTITUDE` without DEM validation, and existing `Climbs.db` instances lack an automated cleanup pass. The system SHALL reject vertical step jumps and non-physical gradients in `ClimbDetector`, cross-validate workout climbs against DEM ground truth, and execute an idempotent cleanup migration:
1. *Vertical Discontinuity & Plausibility Spike Guards (`REQ-CLM-009.1`)*:
• `ClimbDetector.detectClimbs()` SHALL reject non-physical vertical altitude step jumps ($|\Delta\text{alt}| > 25.0\text{ m}$ or segment gradient $> 45.0\%$ over $d \ge 10\text{ m}$), splitting or terminating candidate segments.
• `ClimbDetector.detectClimbs()` SHALL reject candidate climbs whose average gradient exceeds $25.0\%$ over $d \ge 500\text{ m}$ (`avgGradePercent > 25.0`) or whose maximum instantaneous gradient exceeds $45.0\%$ (`maxGradePercent > 45.0`).
• `ClimbDetector.detectClimbs()` SHALL reject calibration snap phantom peaks where altitude drops catastrophically by $> 35\text{ m}$ within $< 50\text{ m}$ horizontal distance immediately following the summit (`peakIdx`).
2. *DEM Ground-Truth Cross-Validation for Workout Climbs (`REQ-CLM-009.2`)*:
• In `WorkoutRepository.extractAndPersistClimbsFromWorkout()` and historical backfill, candidate workout climbs (`routeId == null`) SHALL be cross-validated against digital elevation model (DEM) ground truth (`ElevationCacheDatabaseManager.getElevation()` at start, midpoint, and summit).
• The system SHALL reject any candidate workout climb where DEM ground-truth gain is $< 75\%$ of threshold gain ($\text{demGain} < \text{minGain} \times 0.75$) or where DEM average gradient is $< 2.2\%$.
• The system SHALL reject phantom climbs caused by cold-air barometer thermal drift where recorded barometric gain exceeds DEM ground-truth gain by $> \max(\text{demGain} \times 1.6 + 18.0, \text{demGain} + 35.0)$. When valid DEM elevations exist, `WorkoutRepository` SHALL calibrate climb gain and profile against DEM.
3. *Idempotent Corrupted Climbs Cleanup Migration (`REQ-CLM-009.3`)*:
• `WorkoutRepository` SHALL implement a one-time idempotent cleanup migration gated on `SharedPreferences` boolean flag `climbs_workout_cleanup_v2` (`PREF_CLIMBS_WORKOUT_CLEANUP_V2`).
• The migration SHALL query all `route_id IS NULL` rows in `Climbs.db` and delete any entry violating physical plausibility (`avgGradePercent > 25.0`, `maxGradePercent > 45.0`, or single-step $|\Delta\text{alt}| > 25.0\text{ m}`) or DEM validation.
• Upon completion, `climbs_workout_cleanup_v2` SHALL be marked `true`, and `LiveClimbsRepository.refreshClimbs()` SHALL be invoked to purge deleted climbs from memory.

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: Refines `REQ-MAP-064` (*Workout Climb Ingestion*) & `REQ-MAP-066` (*Historical Climb Backfill*), targeting `ClimbDetector.kt` and `WorkoutRepository.kt`.
2. *Historical Origin & Commit Trace*: Commit `c7438e78` (`ATT-2766`), `8d42cf31` (`ATT-6691`).
3. *Root Reason for Existing Formulation*: Early ingestion assumed continuous, drift-free barometer readings without GPS altitude cold-start jumps.
4. *Preservation of Core Invariants*: Scoring formula ($\text{Score} = \text{length} \times \text{gradient}$), category thresholds (`HC`..`CAT_4`), and 50m spatial deduplication remain preserved.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a track with an altitude jump from 602m to 1,168m over 541m (104.6% grade),
• *When* `ClimbDetector` runs,
• *Then* zero climbs are detected.
• *Given* a flat commute with +52m barometric drift and -6m DEM gain,
• *When* `extractAndPersistClimbsFromWorkout()` validates against DEM,
• *Then* the phantom climb is rejected.
• *Given* `Climbs.db` with corrupted `route_id IS NULL` climbs (`avgGrade > 25%`),
• *When* `v2` cleanup runs,
• *Then* invalid climbs are purged and `LiveClimbsRepository` refreshed.

**Invariants**: Zero false climb detections from GPS/barometer spikes; DEM ground-truth consistency; idempotent v2 cleanup migration; 100% test pass rate.

### REQ-CLM-010: Configurable FIETS Index & Strava/Garmin Climb Categorization [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CLM-010`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `Climb.kt`, `ClimbDetector.kt`, `TuningPreferencesDataStore.kt`, `NavigationSection.kt`
- **Rationale**: Strava/Garmin score ($\text{dist} \times \text{grade\%} = 100 \times H$) cancels distance entirely, ignoring gradient difficulty: a steep 1.3 km @ 9.6% wall scores the same as a gentle 3% false-flat. The FIETS Index ($H^2 / (10 \times D) + \max(0, (\text{summitAlt} - 1000)/1000)$) accurately weights elevation gain, gradient, and high-altitude difficulty. The system SHALL support FIETS as the default and Strava/Garmin as a selectable alternative in Advanced Tuning, dynamically updating displayed categories without database rebuild:
1. *FIETS & Strava/Garmin Formula Calculations (`REQ-CLM-010.1`)*:
• The system SHALL introduce `enum class ClimbScoringFormula { FIETS, STRAVA_GARMIN }` with default `FIETS`.
• `ClimbCategory.fromFietsIndex(distanceMeters, elevationGainMeters, summitAltitudeMeters)` SHALL compute base score as $(H^2)/(10 \times D)$ and altitude bonus as $\max(0, (\text{summitAlt} - 1000)/1000)$, applying open thresholds: `HC >= 6.5`, `CAT_1 >= 5.0`, `CAT_2 >= 3.5`, `CAT_3 >= 2.0`, `CAT_4 >= 0.5`, `UNCATEGORIZED < 0.5`.
• `ClimbCategory.fromScore(score)` SHALL retain Strava/Garmin thresholds (`HC >= 80000`, `CAT_1 >= 64000`, `CAT_2 >= 32000`, `CAT_3 >= 16000`, `CAT_4 >= 8000`).
2. *Dynamic Presentation Category Resolution (`REQ-CLM-010.2`)*:
• `Climb.resolveCategory(formula: ClimbScoringFormula)` SHALL dynamically evaluate category from distance, elevation gain, and summit altitude without modifying persisted schema or requiring DB rebuilds.
3. *Preferences & 9-Language Localization Parity (`REQ-CLM-010.3`)*:
• `TuningPreferencesDataStore` SHALL persist `climbScoringFormula` (default `FIETS`) with reactive `StateFlow` and reset support.
• `NavigationSection.kt` SHALL expose a standardized `TuningSegmentedButtonRow` (`SingleChoiceSegmentedButtonRow` with `icon = {}`, `bodyMedium` `SemiBold` title, and `bodySmall` `onSurfaceVariant` helper text) for selecting between `FIETS` and `STRAVA_GARMIN` with full 9-language localization parity (`values`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`).

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: Refines `REQ-MAP-027` (*Climb Detection*) & `REQ-UI-281` (*Navigation Tuning*). Targets `NavigationSection.kt`.
2. *Historical Origin & Commit Trace*: Commit `c7438e78` (`ATT-2565`), commit `3a5d840d` (`ATT-7162`), and commit `ATT-7539` (standardizing climb formula selector to `TuningSegmentedButtonRow`).
3. *Root Reason for Existing Formulation*: Strava/Garmin was originally adopted for 1:1 parity with Garmin Edge devices; the selector initially used `FilterChip` because `TuningSegmentedButtonRow` had not yet been created in `TuningFormControls.kt`.
4. *Preservation of Core Invariants*: Strava/Garmin formula is preserved as a user-selectable option; detection geometry, DataStore keys, and DB schema remain untouched.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a 1 km climb @ 15% (150m gain, summit 500m),
• *When* evaluated under FIETS,
• *Then* score is 2.25 and category is `CAT_3` (versus `CAT_4` under Strava).
• *Given* a 15 km pass with 1,000m gain (summit 2,200m),
• *When* evaluated under FIETS,
• *Then* score is $6.67 + 1.20 = 7.87$ (`HC`).
• *Given* existing climbs in `Climbs.db`,
• *When* `climbScoringFormula` is toggled in Settings,
• *Then* UI badges update immediately without DB re-ingestion.

**Invariants**: Default formula is `FIETS`; zero database schema migration; 100% localization parity across 9 languages.

### REQ-CLM-011: Deduplicate Overlapping Climbs in Climbs.db & Map Layer [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-CLM-011`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ClimbsDatabaseManager.kt`, `WorkoutRepository.kt`, `LiveClimbsRepository.kt`, `MapFragmentWithTrackViewModel.kt`, `ClimbDeduplicator.kt`
- **Rationale**: During Sprint 2026-46.3 Joint Review of ATT-6692, the Product Owner observed duplicate climbs on the map and in `Climbs.db` on device. Spatial deduplication in `ClimbsDatabaseManager.insertClimbsWithDeduplicationBatch` previously relied on an overly strict 50m tolerance between start and summit coordinates simultaneously (`startDist <= 50m && endDist <= 50m`). Repeated passes, historical backfills across identical road segments, or GPX route imports versus outdoor workout GPS tracks drift by more than 50m due to GPS jitter and barometric detection latency, failing to match existing climb records. Furthermore, the engine lacked corridor overlap deduplication for ascents along the same road segment, existing databases retained duplicate rows from prior backfills, and the map layer lacked display-level deduplication. Under ATT-7523, unindexed quadratic comparisons ($O(N^2)$) and redundant UI-layer deduplication caused multi-second UI freezes on device. The system SHALL evaluate expanded endpoint proximity and corridor overlap with fast $O(1)$ bounding-box pre-filtering, execute an idempotent historical database consolidation migration in `WorkoutRepository`, and enforce single-pass display deduplication in `LiveClimbsRepository` / `MapFragmentWithTrackViewModel`:
1. *Spatial Endpoint & Corridor Overlap Deduplication (`REQ-CLM-011.1`)*:
• In `ClimbsDatabaseManager.insertClimbWithDeduplication`, `insertClimbsWithDeduplicationBatch`, and `ClimbDeduplicator`:
  - Candidate climb pairs whose geographic bounding boxes (padded by at least $100\text{ m}$ / corridor tolerance) do not intersect SHALL be rejected immediately in $O(1)$ time without calculating trigonometric spherical distance or polyline corridor overlap.
  - When evaluating spatial corridor overlap, candidate climbs SHALL decimate or prune non-overlapping segments to prevent $O(N \cdot M)$ trigonometric calculations across long polyline tracks.
• In `ClimbsDatabaseManager.insertClimbWithDeduplication` and `insertClimbsWithDeduplicationBatch`, candidate climbs SHALL be evaluated against existing climbs using expanded endpoint tolerance ($\le 100\text{ m}$) AND corridor overlap analysis.
• Two climbs $A$ and $B$ SHALL be classified as duplicates / overlapping if:
  (a) Both start coordinates are within $\le 100\text{ m}$ AND both summit coordinates are within $\le 100\text{ m}$; OR
  (b) The start-to-summit heading difference is $\le 45^\circ$, and the spatial polyline overlap between the two climbs is $\ge 70\%$ of the shorter climb's length within a perpendicular cross-track corridor of $\le 40\text{ m}$.
• When a candidate climb matches an existing climb:
  - If the candidate climb has an associated `routeId != null` and the existing climb has `routeId == null`, the existing record SHALL be updated with the `routeId`.
  - If the candidate climb provides longer distance or higher elevation gain while maintaining physical plausibility, the existing record SHALL be updated with the superior climb geometry.
  - The existing climb ID SHALL be returned without inserting a redundant row.
2. *Idempotent Historical Database Consolidation Migration (`REQ-CLM-011.2`)*:
• `ClimbsDatabaseManager` SHALL provide `suspend fun deduplicateExistingClimbs(thresholdMeters: Float = 100.0f): Int`, scanning all stored climbs in `Climbs.db`, identifying duplicate/overlapping climb clusters, consolidating metadata/route IDs, deleting redundant rows, and returning the count of purged records.
• `WorkoutRepository` SHALL gate a one-time startup consolidation pass on boolean preference flag `climbs_workout_deduplication_v3` (`PREF_CLIMBS_WORKOUT_DEDUPLICATION_V3`). When false, it SHALL execute `climbsDb.deduplicateExistingClimbs()`, set `climbs_workout_deduplication_v3` to true, and invoke `LiveClimbsRepository.refreshClimbs()` if any duplicate climbs were purged. Subsequent calls SHALL be O(1) no-ops.
3. *Map Layer Display Deduplication Parity & Single-Pass Repository Caching (`REQ-CLM-011.3`)*:
• `LiveClimbsRepository` SHALL deduplicate climbs once during repository load/refresh and publish the deduplicated collection to `allStoredClimbs`.
• In `MapFragmentWithTrackViewModel.kt`, `mapClimbsFlow` SHALL directly emit `liveClimbsRepository.allStoredClimbs` without executing secondary redundant `deduplicateForDisplay` passes, guaranteeing zero UI frame drops and zero duplicate climb polylines on `MapScreenWithTrack`.

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: Refines `REQ-MAP-064.1` (*Post-Workout & Import Climb Extraction*) and `REQ-MAP-066.1` (*Historical Climb Backfill*), targeting `ClimbsDatabaseManager.kt`, `WorkoutRepository.kt`, `LiveClimbsRepository.kt`, `ClimbDeduplicator.kt`, and `MapFragmentWithTrackViewModel.kt`.
2. *Historical Origin & Commit Trace*: Commit `c7438e78` (`ATT-2766`), `8d42cf31` (`ATT-6691`), `045e14d4` (`ATT-1281`), `fbcfcdeb` (`ATT-7311`).
3. *Root Reason for Existing Formulation*: The 50m endpoint tolerance was established as an initial conservative estimate before observing multi-ride GPS drift and repeat-climb accumulation on actual hardware during Sprint 2026-46.3 Joint Review. ATT-7311 added corridor overlap checks, but the unindexed $O(N^2)$ algorithm caused multi-second UI stalls during Pixel 10 physical review.
4. *Preservation of Core Invariants*: 100m endpoint proximity, $45^\circ$ heading alignment, 50% elevation gain compatibility, and $\ge 70\%$ corridor overlap tolerances are strictly preserved; route climb associations (`routeId`) remain intact; underlying `Climbs.db` SQLite schema v1 remains unchanged; 100% test pass rate across existing climb suites.

**Acceptance Criteria (Given-When-Then)**:
• *Given* two GPS recordings of the same hill where start coordinates differ by 75m and summits differ by 65m,
• *When* `insertClimbsWithDeduplicationBatch` evaluates the candidate climb,
• *Then* the climb is matched as an existing ascent and zero duplicate rows are inserted into `Climbs.db`.
• *Given* an existing climb in `Climbs.db` and a candidate climb sharing $\ge 70\%$ corridor overlap in the same heading direction,
• *When* insertion is attempted,
• *Then* the candidate climb is deduplicated against the existing ascent.
• *Given* a device with existing duplicate climbs in `Climbs.db` from historical backfill,
• *When* `WorkoutRepository.triggerHistoricalClimbBackfillIfPending()` runs with unset `climbs_workout_deduplication_v3`,
• *Then* `deduplicateExistingClimbs()` purges the redundant entries, marks `climbs_workout_deduplication_v3 = true`, and refreshes `LiveClimbsRepository`.
• *Given* `MapScreenWithTrack` with `GeneralMapLayer.CLIMBS` enabled,
• *When* climbs are rendered on the map,
• *Then* only distinct, non-overlapping climb polylines are rendered.

**Invariants**: `Climbs.db` SQLite schema v1 integrity; zero modification to detection math or scoring formulas; route association (`routeId`) preserved; 100% test pass rate.

### REQ-MAP-068: PathPreviewMap Immediate Bounds Camera Seeding, Layout Retry & WorkoutSummary Track Memoization [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-071`
- **System Requirement(s)**: Derived (SW-only) — PathPreviewMap bounds camera seeding and layout retry UI rendering.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `PathPreviewMap.kt`, `WorkoutSummary.kt`
- **Localization Parity**: `N/A - no UI strings` (`values*/strings*.xml` untouched)
- **Rationale**: In `Einheiten` (`WorkoutSummary.kt`), `PathPreviewMap` currently initializes `rememberCameraPositionState()` at `(0.0, 0.0), zoom = 0f`, omits `.camera(...)` on `GoogleMapOptions().liteMode(true)`, gates `CameraUpdateFactory.newLatLngBounds(bounds, 20)` behind `isMapLoaded` in `LaunchedEffect`, silently swallows zero-size `IllegalStateException` without retry, and calls `workoutData.toMapTrack()` un-memoized in composition without passing persisted `targetBounds`.
- **Description**: The system SHALL seed `PathPreviewMap` synchronously with validated bounds and aspect-aware Web Mercator camera position, frame deterministically via `Modifier.onSizeChanged` and `MapEffect` with bounded retry, and memoize `WorkoutSummary` track decoding and bounds:
1. *Synchronous Bounds Resolution & Initial Camera Seeding (`REQ-MAP-068.1`)*:
• `PathPreviewMap` SHALL synchronously resolve `LatLngBounds` prior to `GoogleMap` instantiation in priority order: validated `targetBounds`, valid `MappablePath` bounds (`minLat`/`minLng`/`maxLat`/`maxLng`), or composite coordinates across `allPaths`, `start`, `end`, and `apex`.
• Bounds validation MUST reject `null`, non-finite (`!Double.isFinite`), out-of-range latitude (`!in -90.0..90.0`), out-of-range longitude (`!in -180.0..180.0`), and `minLat > maxLat`, and SHALL handle antimeridian longitude wrap (`sw.longitude > ne.longitude`).
• A pure aspect-aware Web Mercator estimator (`256 dp` world tile base) SHALL compute center and clamped zoom (`[1f, 17f]`, using safe default zoom `15f` for zero-span single-point bounds to avoid `ln(0)` / `-Infinity`) to seed BOTH `GoogleMapOptions().liteMode(true).camera(...)` and `rememberCameraPositionState`, preventing the `(0.0, 0.0), zoom = 0f` flash.
2. *Immediate `MapEffect` Framing & `onSizeChanged` Layout Retry (`REQ-MAP-068.2`)*:
• `PathPreviewMap` SHALL track non-zero container dimensions via `Modifier.onSizeChanged` (strictly avoiding `BoxWithConstraints` / `SubcomposeLayout` for `IntrinsicSize.Min` safety per `ATT-8748`).
• `PathPreviewMap` SHALL replace the `isMapLoaded`-gated `LaunchedEffect` with `MapEffect(bounds, containerSize, isMapLoaded, retryTrigger)` applying `CameraUpdateFactory.newLatLngBounds(bounds, 20)` immediately once `GoogleMap` and non-zero container size exist, re-framing when `bounds` updates dynamically, and performing a bounded retry on transient zero-size `IllegalStateException`.
3. *`WorkoutSummary` Key-Complete Memoization & Validated `targetBounds` (`REQ-MAP-068.3`)*:
• Both `WorkoutSectionType.MAP` and `WorkoutMediaSection` in `WorkoutSummary.kt` SHALL memoize `workoutData.toMapTrack()` via `remember(...)` keyed on all 9 fields read by `toMapTrack()` (`id`, `bSportType`, `mapPolyline`, `encodedAltitudes`, `encodedDistances`, `minLat`, `minLng`, `maxLat`, `maxLng`) and pass validated persisted `targetBounds` into `PathPreviewMap`.
4. *Preserved Contracts, Callers & Architectural Guardrails (`REQ-MAP-068.4`)*:
• Preserve `GoogleMapOptions().liteMode(true)` (`REQ-STB-010`, `REQ-PRO-130.1`, `MapPreviewLiteModeTest`), `DarkMapStyle.resolveMapProperties` & `DarkMapAntiFlashOverlay` (`DarkMapStyleResolutionTest`, `DarkMapAntiFlashOverlayTest`), `MapUiSettings` non-interactive flags, `20 px` `newLatLngBounds` padding, `RouteWaypointsLayer` (`RouteItemWaypointContractTest`), `RouteItem.kt` (`targetBounds = null`), `WorkoutClusterSplitMapPreviewTest` source tokens (`paths: List<MappablePath> = emptyList()`, `path: MappablePath? = null`, `allPaths`, `allPaths.forEach`, `boundsBuilder.include(it)`), and `WorkoutLapsIconContractTest` source tokens (`apexIconRes: Int = R.drawable.ic_distance`, `createSensorMarker(context, apexIconRes, apexColor)`).
• `WorkoutRepository.kt` (`<= 5,117` LoC ceiling) MUST remain untouched; maintain `0` inline `Color(0x...)` in composables (`ThemeColorCentralizationAuditTest`), `private` `@Preview`s only (`DeadCodeEliminationContractTest`), `0` new `src/main` reads in tests (`SourceTextReadingAuditContractTest`), and Stage 5 `Rule 8.5` Light/Dark `@Preview` PNG check.

### Requirement Archaeology & Chesterton's Fence Audit
1. *Original Requirement ID & Target*: Refines `REQ-STB-010.4` (`PathPreviewMap.kt`), `REQ-MAP-023` (`DarkMapAntiFlashOverlay`), `REQ-UI-505` (`PathPreviewMap` multi-path/bounds), `REQ-UI-210` (`WorkoutSummary.kt`), and `REQ-PRO-130.1` (`Lite Mode`).
2. *Historical Origin & Commit Trace*: `d81115f4` renamed `TrackOrSegmentOnMap` to `PathPreviewMap`; `8369dd5a` (`ATT-1246`/`ATT-1271`) added `liteMode(true)`; `ea954e51` (`ATT-6318`) added `paths`/`targetBounds`; `bcfed94d` (`ATT-5480`) added `apexIconRes`.
3. *Root Reason for Existing Formulation*: `LaunchedEffect(..., isMapLoaded)` + `try/catch` guarded against `newLatLngBounds` throwing `IllegalStateException` before `MapView` layout settled, while `liteMode(true)` prevented `GLSurfaceView` contention in `LazyColumn`. Neither seeded initial `CameraPosition` nor retried after zero-size layout.
4. *Preservation of Core Invariants*: All Lite Mode flags, dark-map styling/anti-flash overlay, `20 px` padding, `RouteItem.kt` `targetBounds = null`, `WorkoutClusterSplitMapPreviewTest`/`WorkoutLapsIconContractTest`/`RouteItemWaypointContractTest` contracts, and `WorkoutRepository.kt` LoC stay intact.

**Acceptance Criteria (Given-When-Then)**:
• *Given* a workout with valid `mapPolyline` and bounds (or single-point / antimeridian bounds),
• *When* `PathPreviewMap` composes before `onMapLoaded`,
• *Then* `GoogleMapOptions().liteMode(true).camera(...)` and `rememberCameraPositionState` are seeded to the computed center and clamped zoom `[1f, 17f]` (never `(0.0, 0.0), zoom = 0f`).
• *Given* `PathPreviewMap` receives a transient zero-size layout before settling to non-zero `onSizeChanged` dimensions,
• *When* `MapEffect` executes and retries,
• *Then* `newLatLngBounds(bounds, 20)` frames the track without leaving zoom stuck at `0`.
• *Given* `WorkoutSummary` / `WorkoutMediaSection` recomposes on unrelated state while the 9 `toMapTrack()` key fields are unchanged (and invalidates when any key field changes),
• *When* composition runs,
• *Then* `toMapTrack()` is memoized and validated `targetBounds` is passed to `PathPreviewMap`.

**Invariants**: `liteMode(true)` enforced; `DarkMapStyle` / `DarkMapAntiFlashOverlay` preserved; `RouteItem.kt` `targetBounds = null`; `WorkoutClusterSplitMapPreviewTest` & `WorkoutLapsIconContractTest` tokens intact; `WorkoutRepository.kt <= 5,117` LoC untouched; `0` inline `Color(0x...)`; `private` `@Preview`s only; `0` new `src/main` test reads; `N/A - no UI strings`.

### REQ-GEO-003: Consolidated GeoMath Polyline Projection, Elevation-Gain Hysteresis, Read-Only Cluster Scoring & Lightweight Rename Sync [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-GEO-003`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `GeoMath.kt`, `PolylineProgressTracker.kt`, `ForkRouteMatcher.kt`, `RouteDivergenceDetector.kt`, `ForkNavigationRepository.kt`, `RouteSegmentMatcher.kt`, `ReturnCorridorSnapper.kt`, `TurnByTurnNavigationEngine.kt`, `RouteAutoDetector.kt`, `WaypointDistanceCalculator.kt`, `GpxRouteImporter.kt`, `TcxCourseParser.kt`, `ClimbDeduplicator.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `RoutesDatabaseManager.kt`, `RoutesRepository.kt`
- **Rationale**: Seven separate segment/polyline projectors (including a duplicate `routes.PolylineProjection` and an unscaled raw-degree projection in `RouteAutoDetector` with ~33 % distortion at 50° N), divergent GPX vs. TCX elevation-gain formulas, hidden SQLite writes inside `WorkoutClusterEngine.getClusterScores()`, and full `route_points` reloads on cluster/route renames created geometric inaccuracy and unnecessary SQLite I/O (`ATT-8133`).
- **Description**:
  1. *Single Canonical `GeoMath` Projection & $\cos(\phi)$ Scaling (`REQ-GEO-003.1`)*: `com.atrainingtracker.trainingtracker.geo.GeoMath` SHALL provide pure-JVM equirectangular $\cos(\phi)$-scaled `projectPointOntoSegment()`, `distanceToSegmentMeters()`, and `projectOntoPolyline()` returning the single canonical `com.atrainingtracker.trainingtracker.geo.PolylineProjection` (removing the duplicate `routes.PolylineProjection`). `PolylineProgressTracker`, `ForkRouteMatcher`, `RouteSegmentMatcher`, `ReturnCorridorSnapper`, `TurnByTurnNavigationEngine`, `ClimbDeduplicator`, `RouteAutoDetector`, and `WaypointDistanceCalculator` SHALL delegate segment/polyline projection to `GeoMath` so East-West, North-South, and 45° diagonal lateral offsets at 50° N agree within `< 0.5 %`.
  2. *Unified Route Elevation-Gain Hysteresis (`REQ-GEO-003.2`)*: `GeoMath.calculateElevationGain()` / `calculatePathElevationGain()` SHALL apply canonical `2.0 m` dead-band hysteresis across both `GpxRouteImporter` and `TcxCourseParser` so identical GPX and TCX routes compute identical elevation gains.
  3. *Read-Only `getClusterScores()` & Zero-Geometry-Reload Rename Sync (`REQ-GEO-003.3`)*: `WorkoutClusterEngine.getClusterScores()` SHALL project authoritative workout counts strictly in-memory without performing SQLite write operations. Cluster and linked-route renames across `WorkoutClusterRepository`, `RoutesRepository`, and `RoutesDatabaseManager.updateRouteNameByClusterId()` SHALL update metadata and in-memory `StateFlow`s in-place without reloading `route_points` geometries or triggering recursive sync loops.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* East-West, North-South, and 45° diagonal route segments at 50° N with identical lateral offsets in meters,
  • *When* `RouteAutoDetector`, `ForkRouteMatcher`, `RouteSegmentMatcher`, `ReturnCorridorSnapper`, `TurnByTurnNavigationEngine`, `ClimbDeduplicator`, `PolylineProgressTracker`, and `WaypointDistanceCalculator` compute cross-track distance and progress,
  • *Then* all use `geo.GeoMath`, only `geo.PolylineProjection` exists, and E-W vs. N-S vs. diagonal distances agree within `< 0.5 %`.
  • *Given* existing clusters and linked routes,
  • *When* `WorkoutClusterEngine.getClusterScores()` is called or a cluster/linked route is renamed,
  • *Then* `getClusterScores()` executes `0` SQLite writes and renames propagate display names in-place without reloading `route_points`.
- **Invariants**: Preserves `REQ-GEO-001`/`REQ-GEO-002` windowed continuity & virtual gates, `REQ-PER-040`/`REQ-PER-041` non-recursive rename sync & whitespace self-healing, zero DB schema version changes, and `Localization Parity: N/A - no UI strings`.

### REQ-MAP-069: Full-Screen Workout Map Mode with Optional Technical Track Source Toggles [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-072`
- **System Requirement(s)**: Derived (SW-only) — Full-screen post-workout map inspection UI with track source toggles.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutMapLayerModels.kt`, `FullScreenWorkoutMapOverlay.kt`, `ATrainingTrackerMap.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `strings_workout_details.xml`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`, `values*/strings.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: The embedded Workout Details map (`TrackOnMapScreen` / `WorkoutDetailTabbedContent` / `MapDetailLayout`) is constrained by header and tab chrome. Athletes inspecting completed workouts need an uncluttered full-screen map mode (`ATT-9029`, refined in `ATT-9716`) that automatically mirrors Workout Details' terrain/dark-mode rendering and spatial overlays while exposing a streamlined sheet strictly for optional technical track sources (`GPS`, `Google Fused`, `ATT Fused`) when present.
- **Description**:
  1. *Tap-vs-Drag Entry & Explicit Expand Button (`REQ-MAP-069.1`)*: On the embedded Workout Details map (`TrackOnMapScreen` / `WorkoutDetailTabbedContent` / `MapDetailLayout`), tapping an empty map area (`onMapClick`, distinct from pan/drag gestures and marker clicks) OR tapping the floating circular Expand/Fullscreen action button SHALL open a full-screen workout map mode free of workout header and tab bar chrome while preserving underlying `WorkoutDetailTabbedContent` tab and scroll state (`Rule 47`).
  2. *Clean Exit & System Back (`REQ-MAP-069.2`)*: The full-screen workout map SHALL provide a floating top-start Close (`X`) button and system Back (`BackHandler` / `Dialog.onDismissRequest`) returning cleanly to the exact Workout Details tab.
  3. *Workout Details Parity & Optional Technical Track Sources Sheet (`REQ-MAP-069.3`)*: Full-screen workout map mode SHALL always render the map using Workout Details' base-map resolution (`TERRAIN` in Light mode, `NORMAL` + `DarkMapStyle` in Dark/AMOLED mode per `REQ-MAP-021`, and global `Offline OSM` when active per `REQ-MAP-071.4`) without a base-map type switcher, and SHALL automatically display the exact same spatial overlays as Workout Details (always-visible recorded/primary track `TrackType.BEST` or fallback first track, `segments`, `routes`, `markers` + lap start/end markers, `lapHighlight`; zero `climbs`/`knownLocations` toggles). When optional technical track sources (`GPS`, `Google Fused`, `ATT Fused`) exist beyond the recorded track and `showTechnicalTracks` is enabled, a floating top-end Layers button SHALL open an `AppModalBottomSheet` (`WorkoutMapLayersSheet`, inheriting host `MaterialTheme` tokens) toggling strictly those available optional technical track sources; when no optional technical track sources exist, the floating Layers button SHALL be hidden cleanly.
  4. *9-Language Localization Parity & `ATT-9030` Extensibility (`REQ-MAP-069.4`)*: All full-screen controls, track-source labels, and accessibility descriptions SHALL maintain 100% 9-language localization parity across `values*/strings.xml` and `values*/strings_workout_details.xml`. `FullScreenWorkoutMapContent` SHALL expose an optional `bottomOverlay` slot and scrub parameters for `ATT-9030`'s collapsible metric scrubber.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the athlete is viewing a GPS workout in Workout Details,
  • *When* the athlete taps an empty area of the embedded map OR taps the Expand/Fullscreen button,
  • *Then* full-screen workout map mode opens without workout header or tab bar chrome, rendering Workout Details' `TERRAIN`/dark-mode base map and exact Workout Details spatial overlays with the recorded primary track always visible.
  • *Given* full-screen workout map mode is open for a workout with optional technical track sources (`GPS`, `Google Fused`, `ATT Fused`),
  • *When* the athlete taps the floating Layers button and toggles an available technical track source,
  • *Then* `WorkoutMapLayersSheet` lists strictly the available optional technical track sources (zero base-map or spatial-overlay controls, primary track not toggleable off) and updates the map immediately.
  • *Given* full-screen workout map mode is open for a workout with no optional technical track sources beyond the recorded track,
  • *When* inspecting the top-end overlay controls,
  • *Then* the floating Layers button is cleanly hidden.
  • *Given* full-screen workout map mode is open,
  • *When* the athlete taps Close (`X`) or presses system Back,
  • *Then* the modal closes cleanly and returns to the preserved Workout Details tab.
- **Invariants**: Preserves `MapDetailLayout.kt` below `1,500` LoC (`0` LoC added), preserves `DarkMapStyle.resolveMapProperties` (`REQ-MAP-021`), preserves `TrackLayersMenuButton` (`REQ-REV-016.2`), retains downgrade-safe DataStore keys in `MyPreferenceManager`, and enforces `TranslationParityTest` 9-language parity.

### REQ-MAP-070: Collapsible Metric Scrubber Graph & Bidirectional Position Sync on Full-Screen Workout Map [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-073`
- **System Requirement(s)**: Derived (SW-only) — Collapsible metric scrubber graph on full-screen post-workout map UI.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `FullScreenWorkoutScrubberModels.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `FullScreenWorkoutMapOverlay.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `MapDetailLayout.kt`, `TelemetryChartGestures.kt`, `ElevationProfile.kt`, `TelemetryMetricGraph.kt`, `strings_workout_details.xml`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: A full-screen workout map alone shows geography without effort context along the route. Docking a single collapsible, metric-selectable scrubber graph with live telemetry readout and bidirectional Workout Details position sync enables rich positional effort analysis while still supporting an unobstructed full-screen map (`ATT-9030`).
- **Description**:
  1. *Collapsible Bottom Scrubber Panel & Adaptive Map Padding (`REQ-MAP-070.1`)*: `FullScreenWorkoutMapContent` SHALL dock a compact single-graph scrubber panel at the bottom when `activeScrubPath` contains at least one plottable telemetry stream (omitting the panel when no streams exist). The panel SHALL provide a Collapse / Expand toggle button; collapsing SHALL minimize the panel to a compact bottom pill maximizing the unobstructed map viewport, and tapping Expand SHALL restore the graph. `ATrainingTrackerMap` bottom `contentPadding` SHALL adapt to the panel height so bounds framing, Google attribution, and `ScrubberController` centering stay above the panel.
  2. *Dynamic Metric Selector (`REQ-MAP-070.2`)*: The scrubber header SHALL expose a compact single-line horizontal scrollable metric selector listing strictly metrics present in `activeScrubPath` (`Elevation`, `Heart Rate`, `Power`, `Speed`/`Pace` sport-adapted, `Cadence`, `Slope`, `W'bal` when Critical Power model is enabled, `HRV DFA a1`, `HRV rMSSD`), defaulting to `Elevation` when available or else the first available metric, and reusing `ElevationProfile` (preserving canonical adaptive height `calculateElevationProfileHeight(range)`) and `TelemetryMetricGraph` plotted against `ProfileXAxisDomain.DISTANCE`.
  3. *Live Floating Scrub Readout Pill & Persistent Drag-End Marker (`REQ-MAP-070.3`)*: Whenever a scrub position is active, a compact floating readout pill centered above the expanded scrubber SHALL display `Distance · Time · Selected Metric` (including zone tag where thresholds exist) plus concise available secondary context (`Elevation/Grade`, `HR`, `Power`, `Speed/Pace`, `Cadence` without duplicating the selected metric) and a clear (`×`) control, synchronized 1:1 with the map position marker (`ScrubMarkerLayer` / `ScrubberController`). Dragging along the full-screen scrubber SHALL retain the final scrubbed distance upon finger lift (`clearSelectionOnDragEnd = false`).
  4. *Bidirectional Scrub Position Sync & 9-Language Localization (`REQ-MAP-070.4`)*: Opening full-screen map mode from Workout Details (`TrackOnMapScreen` / `WorkoutDetailTabbedContent` / `MapDetailLayout`) SHALL initialize full-screen scrub distance from Workout Details' current selected distance (highlighting the scrub marker and readout immediately). Closing full-screen map mode (via Close `X` or system Back) SHALL synchronize the updated scrub distance back to Workout Details' embedded map and charts. All scrubber controls, labels, and tooltips SHALL maintain 100% 9-language localization parity in `values*/strings_workout_details.xml`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a workout with elevation, heart rate, and power streams is open in the full-screen map,
  • *When* the user switches the bottom graph from `Elevation` to `Power` and drags along the graph,
  • *Then* the bottom graph renders the Power stream, the floating readout pill updates live (`Distance · Time · Power` + secondary context), and the map position marker moves along the track in sync and remains pinned on finger lift.
  • *Given* the bottom scrubber graph is visible in the full-screen map,
  • *When* the user taps Collapse,
  • *Then* the graph collapses cleanly to a minimal pill maximizing the map viewport, and tapping Expand restores it.
  • *Given* the user scrubbed to `14.2 km` in Workout Details before opening full-screen, then scrubbed to `21.5 km` in full-screen,
  • *When* the user opens and later closes the full-screen map,
  • *Then* full-screen opens at `14.2 km` and Workout Details updates to `21.5 km` upon return.
- **Invariants**: Preserves `MapDetailLayout.kt` below `1,500` LoC, preserves `LiveSegmentSheetContractTest`'s `LaunchedEffect(externalScrubDistance)` block verbatim, preserves `ElevationProfile` adaptive height (`Design Guidelines §2.3`), preserves `TelemetryChartGestures` default `clearSelectionOnDragEnd = true` for embedded charts, and enforces `TranslationParityTest` 9-language parity.

### REQ-MAP-071: Mapsforge On-Device Vector `TileProvider` & Offline OSM Base-Map Mode in `ATrainingTrackerMap` & Secondary Interactive Maps [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-074`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `app/build.gradle`, `app/proguard-rules.pro`, `TrainingApplication.java`, `OfflineMapGraphicInitializer.kt`, `MapBaseSource.kt`, `OfflineMapPreferences.kt`, `OfflineMapStorage.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineOsmAttributionBadge.kt`, `ATrainingTrackerMap.kt`, `EditKnownLocationDialog.kt`, `ManualClusterScreen.kt`, `LapEditBottomSheet.kt`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Athletes riding in alpine/forest dead zones or using SIM-less handlebar devices need detailed OpenStreetMap trail/cycleway maps rendered 100% offline at zero cloud tile cost while preserving all existing `ATrainingTrackerMap` and `MapLayers` overlays, Follow-Me camera behaviors, and snapshot sharing (`ATT-8175`, Epic `ATT-8171`).
- **Description**:
  1. *Mapsforge `0.25.0` Dependencies, ProGuard Rules & Safe Graphics Bootstrap (`REQ-MAP-071.1`)*: `app/build.gradle` SHALL declare `org.mapsforge:{mapsforge-core,mapsforge-map,mapsforge-map-reader,mapsforge-map-android,mapsforge-themes}:0.25.0` (`LGPLv3`) and `com.caverock:androidsvg:1.4`, excluding `net.sf.kxml:kxml2` and `xmlpull:xmlpull` on `implementation` while retaining `testImplementation 'net.sf.kxml:kxml2:2.3.0'` to prevent R8 `XmlPullParser` conflicts. `app/proguard-rules.pro` SHALL retain `org.mapsforge.**` and `com.caverock.androidsvg.**`. `TrainingApplication.onCreate()` SHALL call `OfflineMapGraphicInitializer.initialize(this)`, guarding `Build.VERSION.SDK_INT > 0`, idempotency (`AtomicBoolean`), and `try/catch (Throwable)` around `AndroidGraphicFactory.createInstance(application)`.
  2. *Thread-Safe `MapsforgeOfflineTileProvider`, Multi-Region Stitching, Capability-Gated HiDPI (`512x512`), Bounded LRU & Hot-Swap Lifecycle (`REQ-MAP-071.2`, refined in `ATT-9822`)*: `MapsforgeOfflineTileProvider` (`ui/map/offline/`) SHALL implement `com.google.android.gms.maps.model.TileProvider` backed by `MultiMapDataStore(DataPolicy.RETURN_ALL)` across valid readable `*.map` files in `OfflineMapStorage.getMapsDirectory(context)` (skipping empty/corrupt/partial files individually), validate Web Mercator bounds (`zoom in 0..22`, `x, y in 0 until (1 shl zoom)`), select `512x512 px` HiDPI tiles (`HIDPI_TILE_SIZE`) via `selectTileSize(...)` / `resolveTileConfig(...)` **only** when all four capability gates hold (`density >= 2.0f`, `!activityManager.isLowRamDevice`, `activityManager.memoryClass >= 256`, and `ActivityManager.MemoryInfo.totalMem >= 4 GiB`) while falling back cleanly to `256x256 px` on constrained, low-RAM, or lower-density devices, emit matching `Tile(tileSize, tileSize, pngBytes)`, normalize `DisplayModel.userScaleFactor` via `computeNormalizedUserScaleFactor(tileSize, deviceScaleFactor)` (`effectiveScaleFactor = tileSize / 256f`, i.e. `2.0f` for `512 px` without double-scaling), tune initial PNG `ByteArrayOutputStream` buffer capacity via `computePngBufferBytes(tileSize)` (`64 KiB` for `512 px`, `16 KiB` `DEFAULT_PNG_BUFFER_BYTES` for `256 px`), use `DatabaseRenderer(renderLabels = true, cacheLabels = false)` with zero-memory `NoOpMapsforgeTileCache` + synchronously executed `RenderThemeFuture`, guard lifecycle via `ReentrantReadWriteLock`, serialize `DatabaseRenderer.executeJob(...)` under `renderLock` with `finally` bitmap ref-decrement, attach a pure-JVM generation-fenced byte-bounded PNG LRU (`ByteBoundedTileLruCache` sized dynamically via `computeDynamicCacheBytes(...)` as a safe bounded fraction of `activityManager.memoryClass`: `4–16 MiB`, capped `<= 8 MiB` on `isLowRamDevice`, in `256x256` mode; scaling to `24–32 MiB` only in `512x512` mode when `!isLowRamDevice && memoryClass >= 256`), return `TileProvider.NO_TILE` when closed/empty/unsupported, and expose thread-safe `reload(mapFiles, renderTheme)` and `close()` updating a reactive `revision: StateFlow<Long>` for `ATT-8174` and `ATT-8173`.
  3. *Orthogonal Binary Base-Map Source Persistence (`REQ-MAP-071.3`)*: `OfflineMapPreferences` (`ui/map/offline/`, isolated `"offline_map_prefs"`, zero changes to `SettingsDataStore.kt` or `MyPreferenceManager.kt`) SHALL persist binary `MapBaseSource { GOOGLE, OFFLINE_OSM }` (default `GOOGLE`) via a reactive `StateFlow<MapBaseSource>` orthogonal to `WorkoutBaseMapType` so switching between Google and Offline OSM preserves the user's Google base-map style.
  4. *`ATrainingTrackerMap` Integration, Z-Order, Attribution, Fallback & Snapshot Compatibility (`REQ-MAP-071.4`)*: When `baseSource == MapBaseSource.OFFLINE_OSM` and `installedMapCount > 0`, `ATrainingTrackerMap` SHALL configure `MapProperties(mapType = MapType.NONE, mapStyleOptions = null)`, mount the process-shared, referentially stable (`===` across 1-Hz tracking per `REQ-MAP-051`) `MapsforgeOfflineTileProvider` via `TileOverlay(zIndex = -100f)` strictly beneath all tracks, routes, segments, climbs, heatmaps, and markers (clearing Google Maps' overlay tile cache on `providerRevision > 0L` updates), display a compact `© OpenStreetMap contributors` attribution badge (`R.string.offline_map_osm_attribution`, `Alignment.BottomEnd` respecting `contentPadding` to clear the bottom-start Google watermark and bottom sheets), and remain compatible with `map.snapshot` (`WorkoutShareBottomSheet` / `MapDetailLayout`). When `baseSource == MapBaseSource.GOOGLE` or `installedMapCount == 0`, `ATrainingTrackerMap` SHALL fall back seamlessly to the existing Google `MapProperties` resolution.
  5. *`PathPreviewMap` Zero-OpenGL Lite-Mode Scope Boundary (`REQ-MAP-071.5`, refined by `REQ-MAP-078` in `ATT-9851`)*: `PathPreviewMap.kt` MUST NEVER mount a non-Lite OpenGL `GoogleMap` or Google `TileOverlay` inside scrolling lists (`REQ-STB-010`). When `MapBaseSource.GOOGLE` is active or local `.map` coverage is absent, `PathPreviewMap.kt` SHALL remain strictly on Google Maps Lite Mode (`GoogleMapOptions().liteMode(true)`) / inspection Canvas fallback; when `MapBaseSource.OFFLINE_OSM` is active with local `.map` coverage, it delegates strictly to zero-OpenGL `OfflineOsmPreviewCanvas` (`REQ-MAP-078`).
  6. *Shared `OfflineBaseMapHelper` & Secondary Interactive Map Parity (`REQ-MAP-071.6`, added in `ATT-9853`)*: `OfflineBaseMapHelper` (`ui/map/offline/`) SHALL encapsulate base-map source resolution, installed `.map` target coverage checking (`OfflineMapBounds` bounding-box containment/intersection with `supportsCoordinates` fallback), shared `OfflineMapTileProviderManager` retrieval with Light/Dark render-theme hot-swap, `TileOverlay(zIndex = -100f)`, and `OfflineOsmAttributionBadge`. All three secondary interactive (non-Lite) `GoogleMap` surfaces — `EditKnownLocationDialog.kt` (`LocationMiniMap`), `ManualClusterScreen.kt` (preserving `isMyLocationEnabled = currentLocation != null`), and `LapEditBottomSheet.kt` — SHALL use `OfflineBaseMapHelper`, activating `MapType.NONE` + Mapsforge `TileOverlay` beneath all markers, geofence circles, and polylines when `OFFLINE_OSM` is active and installed `.map` files cover the target location/bounds/track, and falling back cleanly to Google Maps (`DarkMapStyle`) when `GOOGLE`, `0` maps installed, or uncovered.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `>= 1` valid `.map` file in the offline maps directory and `MapBaseSource.OFFLINE_OSM`,
  • *When* opening Cockpit Map, Global Map, Workout Details, or Full-Screen Map offline,
  • *Then* `ATrainingTrackerMap` renders Mapsforge vector tiles at `zIndex = -100f` under `MapType.NONE` beneath all existing overlays with `© OpenStreetMap contributors` visible and `map.snapshot` working, and switching back to `GOOGLE` restores `WorkoutBaseMapType`.
  • *Given* two adjacent `.map` files loaded into `MultiMapDataStore(DataPolicy.RETURN_ALL)` (or zero `.map` files installed),
  • *When* requesting border tiles (or opening the map with zero `.map` files),
  • *Then* border tiles combine without seams, out-of-bounds tiles return `TileProvider.NO_TILE`, and zero files fall back cleanly to Google without crashes.
  • *Given* 1-Hz live tracking and concurrent `getTile()` threads during `reload()`/`close()`,
  • *When* location updates and file/theme hot-swaps occur,
  • *Then* `MapsforgeOfflineTileProvider` stays referentially stable (`===`), LRU hits avoid re-rasterization, and zero crashes or stale-generation cache pollution occur.
  • *Given* `MapBaseSource.OFFLINE_OSM` is active,
  • *When* viewing list/card previews rendered by `PathPreviewMap`,
  • *Then* `PathPreviewMap` stays on Lite Mode / offline Canvas fallback without mounting unsupported tile overlays.
- **Invariants**: Preserves default `MapBaseSource.GOOGLE` behavior, `WorkoutBaseMapType` orthogonality (`REQ-MAP-069.3`), `DarkMapStyle` (`REQ-MAP-021`), 1-Hz referential stability (`REQ-MAP-051`), `PathPreviewMap` Lite Mode (`REQ-MAP-068`), `TrainingApplication.java <= 2,050` LoC, `SDK_INT == 0` plain-JVM isolation, and 9-language localization parity (`REQ-LOC-001`).

### REQ-MAP-072: Offline Maps Manager for Regional Mapsforge `.map` Downloads & Scoped Storage Management [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-075`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `OfflineMapStorage.kt`, `OfflineMapPreferences.kt`, `OfflineMapTileProviderManager.kt`, `OfflineMapHeaderParser.kt`, `OfflineMapCatalog.kt`, `OfflineMapDirectoryBrowser.kt`, `OfflineMapRepository.kt`, `OfflineMapPartialDownloadStore.kt`, `OfflineMapZipExtractor.kt`, `OfflineMapDownloadQueue.kt`, `OfflineMapDownloadWorker.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `OfflineMapsCatalogComponents.kt`, `MapInitialLocationResolver.kt`, `AppNavigationDrawer.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `AdvancedTuningScreen.kt`, `NavigationSection.kt`, `MapScreenWithTrack.kt`, `AndroidManifest.xml`, `ids.xml`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Athletes equipping smartphones or SIM-less handlebar devices for offline rides need a turnkey, Play-Store-compliant manager to browse and download contour-line-enabled regional `.map` files (Freizeitkarte CC-BY-3.0 / Sonny across Germany & Europe, with worldwide Mapsforge v5 fallback) over Wi-Fi and delete or update installed maps safely without broad storage permissions or cluttered manual file import controls (`ATT-8174`, `ATT-9773`, `ATT-9771`, `ATT-9806`, `ATT-9862`, `ATT-10048`, `ATT-10045`, Epic `ATT-8171`).
- **Description**:
  1. *Scoped Storage, Binary Header Validation & Handle-Safe Deletion (`REQ-MAP-072.1`)*: `OfflineMapStorage` and `OfflineMapRepository` SHALL store and index `.map` files in app-specific external storage (`context.getExternalFilesDir("maps")`, falling back to `filesDir/maps`, preserving read compatibility with legacy `offline_maps/`) requiring zero runtime storage permissions. `OfflineMapHeaderParser` SHALL validate the 20-byte `mapsforge binary OSM` magic header and extract version, creation timestamp, and WGS84 bounding box (`OfflineMapBounds`). Before deleting or overwriting any `.map` file on disk, `OfflineMapRepository` SHALL safely close open `MultiMapDataStore` handles via `OfflineMapTileProviderManager` and reload active tiles cleanly afterward.
  2. *Contour-Enabled Freizeitkarte Europe/Germany + Worldwide Mapsforge v5 Catalog, Hardened `.zip` Extraction, Country Grouping, Alphabetical Sort, Location/Locale-First Prioritization & Serialized 1-at-a-Time FIFO `WorkManager` Download (`REQ-MAP-072.2`, refined in `ATT-9773`, `ATT-9771`, `ATT-10045`)*: `OfflineMapCatalog` and `OfflineMapDirectoryBrowser` SHALL provide contour-line-enabled HTTPS `.map.zip` archives from the developer-authorized **Freizeitkarte** repository (`https://download.freizeitkarte-osm.de/android/latest/`, `CC-BY-3.0`, Sonny/SRTM contour lines, `OfflineMapProvider.FREIZEITKARTE`, preserving stable `id`/`fileName`/`boundingBox`/`coveragePolygon` across all 16 German federal states, 16 European country packs, and Andorra, with live HTTPS index size updates) while seamlessly retaining `https://download.mapsforge.org/maps/v5/` (`OfflineMapProvider.MAPSFORGE`) for non-European worldwide regions (`Continent -> Country -> Sub-Region .map` files with 24 h JSON disk cache, `.followSslRedirects(false)`, and strict HTTPS mirror allowlist) and 100% backward compatibility with already-installed `.map` files. Multi-region countries SHALL group cleanly under collapsible localized Country sections (`OfflineMapCountryGroup`, single-pack countries staying 1-tap rows) with localized case-insensitive alphabetical sorting (`Collator`) for both countries and sub-regions. Recommendations and catalog ordering SHALL prioritize the user's detected region first using authentic GPS / Home / Known / Workout location (`MapInitialLocationResolver.resolveAuthenticLocationOrNull`, never hardcoded Munich fallback), falling back cleanly to device `Locale` (country -> language) when GPS is unavailable or outside static bounding boxes. `OfflineMapDownloadQueue`, `OfflineMapDownloadWorker`, and `OfflineMapZipExtractor` SHALL serialize regional downloads strictly 1-at-a-time in a persistent FIFO queue (at most one active `WorkManager` worker and one HTTPS stream), enforce HTTPS-only trusted mirror URLs (`download.freizeitkarte-osm.de/android/latest/*.map.zip` and `download.mapsforge.org/maps/v5/*.map`), path-safe filenames, available disk-space checks (including temporary zip + `1.5×` extracted headroom + `50 MiB` margin for `.zip` downloads), a Wi-Fi-only preference toggle (`OfflineMapPreferences`), progress reporting, immediate active HTTP `Call` abort on cancel, and atomic `.part` download -> security-hardened streaming `.zip` -> `.extract.tmp` extraction (rejecting Zip-Slip paths, `> 64` entries, compression-ratio/size zip bombs, and low free-space drops without draining `closeEntry()` on abort) -> `OfflineMapHeaderParser` validation -> atomic `.map` activation -> `OfflineMapTileProviderManager.reload()` with zero temp leftovers.
  3. *Retirement of Manual SAF Local `.map` Import (`REQ-MAP-072.3`, retired by PO Decision in `ATT-10048`)*: Per PO Decision (`ATT-10048`), manual local `.map` file import UI (`Import local .map file`), SAF `OpenDocument` launcher, `OfflineMapRepository.importLocalMapFile` / `importFromDocumentUri` code paths, and associated unused localization strings across all 9 locales are retired entirely from `OfflineMapsScreen` (no outlined button, no TopAppBar overflow menu) in favor of the built-in regional catalog (`REQ-MAP-072.2`).
  4. *Settings Drawer Reachability, Pushed Contextual Navigation, Material 3 UI, Attribution & 9-Language Parity (`REQ-MAP-072.4`, refined in `ATT-9771`, `ATT-9806`, `ATT-9862`, `ATT-10048`, `ATT-10045`)*: `OfflineMapsScreen` SHALL be reachable as a top-level entry (`R.id.drawer_offline_maps`, icon `R.drawable.ic_map`, title `R.string.offline_maps_title`) inside the collapsible `Settings` (`drawer__settings`) Navigation Drawer group directly below `Display` (`R.id.drawer_display_settings`), as well as contextually via `NavRoutes.offlineMaps(pushed = true)` from the Map `Layers` menu (`MapScreenWithTrack`, `LocalOpenOfflineMaps`) and pre-ride route coverage prompts (`REQ-MAP-074`). When opened from the Navigation Drawer (`pushed = false`), `OfflineMapsScreen` SHALL render the Hamburger Menu icon (`offline_maps_menu_button`, `onOpenDrawer`) and highlight `R.id.drawer_offline_maps` with `Settings` auto-expanded; when pushed contextually (`pushed = true`), it SHALL render the Back arrow (`offline_maps_back_button`, `onNavigateBack`). The redundant buried `Offline Maps` link inside `AdvancedTuningScreen` -> `NavigationSection` (`onNavigateToOfflineMaps`, `offline_maps_settings_title`, `offline_maps_settings_summary`) SHALL be retired cleanly per `design_guidelines.md` §3.2. The UI SHALL display a decluttered Storage & Base Map card (storage summary, binary `Google Maps` vs. `Offline OSM` selector, Wi-Fi-only toggle, and the 6 built-in style preset dropdown with zero manual `.map`/theme import buttons and zero TopAppBar overflow menu), installed maps (region name, date, MB size, confirmation-guarded delete, update), GPS/Locale-recommended regions, and browsable/searchable collapsible Country catalog groups with localized provider & contour attribution (`offline_maps_catalog_attribution`: `OpenStreetMap (ODbL) · Freizeitkarte (CC-BY-3.0) / Sonny`) beneath the catalog header and a compact single-line localized contour indicator (`offline_maps_contours_label`: `Contours` / `Höhenlinien`) on contour-enabled packs (user country pinned first with a localized `Your region` badge, lazy subfolder loading on expand, refresh icon, no nested cards, zero mid-word wrapping in `de`/`pl`). Tapping ANY expanded country header — including the prioritized user region (`Deutschland`) and groups with active/queued downloads, installed/recommended entries, or active search matches — SHALL collapse reliably on the first tap and re-expand cleanly on the next tap (`collapsedCountryKeys` overriding implicit auto-expansion via `isCountryGroupExpanded`). Collapsed vs. expanded country groups SHALL be unmistakably distinct in Light, Dark, and AMOLED themes (bordered neutral collapsed card with `ExpandMore` chevron vs. connected `secondaryContainer` top-rounded expanded header with circular `primary`/`onPrimary` `ExpandLess` badge attached at `0.dp` seam to `surfaceContainerLow` child rows with a `3.dp` leading `primary` accent rail curving into bottom-rounded corners and hairline internal `HorizontalDivider`s, zero nested cards). Known multi-region country subfolders not yet fetched (`!isSubfolderLoaded && remoteSubfolderPath != null`, e.g., `Niederlande`) SHALL NEVER display a misleading static fallback count (`"1+"` / `"1 region"`), displaying an unambiguous localized tap-to-load subtitle (`offline_maps_country_subregions_tap_to_load`) until loaded and exact counts (`offline_maps_country_single_region` / `offline_maps_country_regions_count`) once loaded, with zero inline emojis (`ATT-5400`) and 100% 9-language localization parity in `values*/strings_offline_maps.xml`.
  5. *Resumable HTTP Range (`206 Partial Content`) Persistence for Direct `.map` & `.map.zip` Archives & Non-FGS `WorkManager` Execution (`REQ-MAP-072.5`, verified in `ATT-9770`, extended in `ATT-10045`, updated in `ATT-10168`)*: `OfflineMapPartialDownloadStore`, `OfflineMapZipExtractor`, and `OfflineMapDownloadWorker` SHALL persist sidecar metadata (`.part.meta`: `url`, strong `etag`, `lastModified`, `totalBytes`) alongside `.part` files (supporting both direct `.map` streams and compressed `.map.zip` archives transparently), distinguish explicit user cancellation (`cancelledWorkIds`) from transient `isStopped` (preserving `.part`/`.part.meta` across interruptions both during HTTP streaming and during `.zip` extraction while deleting `.extract.tmp`), and retry via bounded exponential backoff (`Result.retry()`, max 5 attempts). Pre-flight validation SHALL reject weak ETags (`W/`/`w/`) and restart cleanly from byte 0 if metadata is missing, URL-mismatched, oversized, or lacks a strong `If-Range` validator. On valid resume, `OfflineMapDownloadWorker` SHALL send `Range: bytes=<existingLength>-` and `If-Range`, verify `206 Partial Content` `Content-Range` bounds/length/total and matching response validator (restarting cleanly at most once on mismatch), check delta free storage (`remainingBytes + extractedEstimate + 50 MiB`), append seamlessly verifying both delta `bytesReadThisAttempt == contentLength` and cumulative `bytesDownloaded == totalBytes`, truncate cleanly from byte 0 on `200 OK`, and on `416` activate/extract `.part` only when upstream total matches `existingLength` and header/archive validation passes (otherwise restarting cleanly once). Explicit user cancellation (`cancelDownload`, active, `ENQUEUED`, or dynamic `ATT-9771` `NotInQueue`), terminal failures, exhausted transient retries (`runAttemptCount >= 5`), and `reconcileQueueWithWorkInfos` dead-active healing SHALL delete `.part`, `.part.meta`, and `.extract.tmp`. `OfflineMapDownloadWorker` SHALL persist dynamic region `displayName` across restarts and execute via standard `WorkManager` WITHOUT `FOREGROUND_SERVICE_DATA_SYNC`, `ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC`, `setForeground()`, or `SystemForegroundService` manifest merge — emitting live download progress directly via `NotificationManagerCompat.notify(NOTIFICATION_ID_OFFLINE_MAP_DOWNLOAD, ...)` (self-registered silent channel `offline_map_downloads` with 9-locale strings, API 33+ `POST_NOTIFICATIONS` and `sdkInt != 0` plain-JVM guards) and unconditionally cancelling `NOTIFICATION_ID_OFFLINE_MAP_DOWNLOAD` in `finally` on completion, failure, retry, or cancellation.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the athlete opens `OfflineMapsScreen` from the Navigation Drawer (`Settings -> Offline Maps`) or contextually from the Map `Layers` / pre-ride coverage shortcut,
  • *When* `OfflineMapsScreen` renders,
  • *Then* drawer navigation displays the Hamburger Menu icon (`onOpenDrawer`) with `R.id.drawer_offline_maps` highlighted in auto-expanded `Settings`, contextual pushed navigation displays the Back arrow returning directly to the map/route screen, the buried `NavigationSection` link is absent, and neither manual import button nor any TopAppBar overflow menu appears.
  • *Given* the athlete starts downloading a catalog region in `OfflineMapsScreen`,
  • *When* `OfflineMapDownloadWorker` completes,
  • *Then* the `.part` file's Mapsforge header is verified, atomically moved into `maps/`, reloaded into `MultiMapDataStore`, and immediately available in `ATrainingTrackerMap` without restarting the app.
  • *Given* an installed offline map in `OfflineMapsScreen`,
  • *When* the athlete confirms deletion,
  • *Then* `MultiMapDataStore` closes the file handle safely before `File.delete()` and refreshes active map tiles without crashes.
- **Invariants**: Zero runtime storage permissions, single unambiguous settings surface (`design_guidelines.md` §3.2 — retired `NavigationSection` link), `Settings` drawer remains collapsible (`defaultVisibleCount == 10`), zero edits to `SettingsDataStore.kt`/`TrainingApplication.java`/`PathPreviewMap.kt`, strict HTTPS mirror allowlist, path-traversal prevention, and 9-language localization parity.

### REQ-MAP-073: Built-In Sport & Mapsforge Offline Map Style Presets & 2-Tap Orthogonal In-Map Base Layer Switcher [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-076`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `assets/mapsforge_themes/outdoor_cycling_topo.xml`, `assets/mapsforge_themes/amoled_outdoor_dark.xml`, `assets/mapsforge_themes/outdoor_hiking_trail.xml`, `assets/mapsforge_themes/amoled_hiking_trail_dark.xml`, `assets/mapsforge_themes/minimal_course_light.xml`, `assets/mapsforge_themes/minimal_course_amoled.xml`, `assets/mapsforge_themes/period_muted_light.xml`, `assets/mapsforge_themes/period_muted_dark.xml`, `OfflineMapRenderTheme.kt`, `OfflineMapThemeManager.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineMapStorage.kt`, `OfflineMapPreferences.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineOsmPreviewTileCache.kt`, `PeriodSummaryCard.kt`, `ATrainingTrackerMap.kt`, `MapScreenWithTrack.kt`, `FullScreenWorkoutMapOverlay.kt`, `TrackOnMapScreen.kt`, `RouteOnMapScreen.kt`, `SensorGridScreen.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `ATrainingTrackerApp.kt`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Endurance athletes across cycling/gravel, hiking/trail running, high-speed cockpit course navigation, and road touring need zero-download sport-tailored offline styles paired automatically with battery-saving AMOLED Dark mode (`REQ-MAP-021`) and an uncluttered 2-tap orthogonal *Google Maps* / *Offline OSM* switcher inside map `Layers` menus without manual theme file import complexity (`ATT-8173`, `ATT-9772`, `ATT-9865`, `ATT-10033`, `ATT-10048`, Epic `ATT-8171`).
- **Description**:
  1. *6 Built-In Zero-Download Offline Style Presets with Automatic Light $\leftrightarrow$ AMOLED Dark Pairing, Subdued Cubic Contours & Dual OSM/Freizeitkarte Trail Parity (`REQ-MAP-073.1`, refined in `ATT-9865`, `ATT-10048`, `ATT-10045`, `ATT-10121`, `ATT-10122`, `ATT-10170`)*: `OfflineMapRenderTheme` SHALL bundle strictly 6 offline-ready built-in presets (each following global Dark Mode and tracking-tab `CockpitThemeMode.ALWAYS_DARK` automatically): (1) `CYCLING_GRAVEL` (default: `outdoor_cycling_topo.xml` / `amoled_outdoor_dark.xml`), (2) `HIKING_TRAIL` (`outdoor_hiking_trail.xml` / `amoled_hiking_trail_dark.xml` emphasizing footpaths, `sac_scale` `T1`–`T6`, `mtb:scale`, subdued topo contours, peaks, mountain huts, springs, shelters, and viewpoints), (3) `MINIMAL_COURSE` (`minimal_course_light.xml` / `minimal_course_amoled.xml` low-clutter road/path skeleton omitting buildings and minor POIs so Royal Blue `XRayPolyline` routes and turn cues pop at 35+ km/h), (4) `STANDARD_STREET` (`MapsforgeThemes.DEFAULT` Light / `amoled_outdoor_dark.xml` Dark), (5) `MAPSFORGE_BIKER` (`MapsforgeThemes.BIKER` Light / `amoled_outdoor_dark.xml` Dark), and (6) `ROAD_TOURING` (`MapsforgeThemes.MOTORIDER` Light / `amoled_outdoor_dark.xml` Dark). Both `HIKING_TRAIL` and `CYCLING_GRAVEL` XML themes SHALL render `contour_ext=elevation_minor|elevation_medium|elevation_major` and generic `contour=elevation` fallback (strictly guarded by a nested `<rule e="way" k="contour_ext" v="~">` so dual-tagged Freizeitkarte/OAM contour ways are stroked and labeled strictly once with zero double-draw or minor-tier label leakage) with restrained translucent strokes (`scale="none"` preventing zoom-in stroke bloat, `curve="cubic"` + `stroke-linejoin="round"` smoothing jagged raster DEM staircases across all contour-bearing themes including `minimal_course_light.xml`/`minimal_course_amoled.xml` major contours, higher `zoom-min` for minor/medium contours) and sparse, low-priority (`priority="-20"`), zoom-rule-gated dual `<pathText k="ele" .../>` (OpenAndroMaps/OSM) and `<pathText k="name" .../>` (Freizeitkarte) elevation labels (`repeat-gap >= 240`, `repeat-start >= 55`, non-bold) so topographic relief stays legible without competing with trails, forest tracks, roads, or active tracks. All 6 bundled XML themes (`outdoor_hiking_trail.xml`, `amoled_hiking_trail_dark.xml`, `outdoor_cycling_topo.xml`, `amoled_outdoor_dark.xml`, `minimal_course_light.xml`, `minimal_course_amoled.xml`) SHALL cover both standard OSM/OAM and Freizeitkarte TagTransform schemas (`track`, `feldweg1`, `feldweg023`, `feldweg45`, `path`, `footway`, `bridleway`, `fussweg`, `reitweg`, `sac_scale`/`bergweg1..6`, `via_ferrata`, `steps`, `cycleway`/`radweg`/`radfussweg`, `mtb:scale=0..6|mtbs_0..6`, `routehiking`/`routebicycle`/`routemtb`, `service_small`, and `*_bridge`/`*_tunnel` variants) with exclusive-negation (`v="-|..."`) catch-all fallbacks for `tracktype`, `sac_scale`, and `bicycle` so no forest track or path disappears onto bare background, and SHALL declare `scale="none"` with restrained widths (`<= 1.25`) and sleek dash proportions (`dash >= 1.5x width`) on all dashed trails/tracks so strokes stay crisp rather than bloating into chunky blocks at z15–z18. Upstream `<stylemenu>` themes (`BIKER`, `MOTORIDER`) SHALL resolve through a non-mutating `DEFAULT_STYLE_MENU_CALLBACK` activating the theme's `defaultvalue` layer and enabled overlays; all 6 presets (Light & Dark) SHALL validate cleanly via real Mapsforge `RenderThemeHandler`.
  2. *Legacy Preference Migration & Cache-Evicting Hot-Swap (`REQ-MAP-073.2`, refined in `ATT-9772`, `ATT-9865`, `ATT-10048`)*: `OfflineMapRenderTheme.safeValueOf(raw)` SHALL safely migrate legacy persisted tokens (`AUTO`, retired `CUSTOM`, `OUTDOOR_CYCLING_TOPO`, `AMOLED_OUTDOOR_DARK`, `CYCLING_TOPO`, `AMOLED_DARK`, null/blank/unknown) to `CYCLING_GRAVEL` without crashing while persisting all 6 built-in presets orthogonally to `WorkoutBaseMapType`. Per PO Decision (`ATT-10048`), manual SAF `.zip`/`.xml` custom theme import (`OfflineMapThemeArchiveImporter`, `OfflineMapRenderTheme.CUSTOM`, `KEY_CUSTOM_THEME_FILE`, and `maps/themes/` import/clear helpers) is retired cleanly. `OfflineMapTileProviderManager.syncRenderTheme` SHALL hot-swap any preset or Light/Dark transition on `Dispatchers.IO` (evicting stale PNG LRU & preview bitmaps and bumping `revisionFlow`) while remaining an `O(1)` no-op during steady-state 1-Hz tracking (`REQ-MAP-051`).
  3. *Streamlined 2-Tap In-Map Base-Layer Switcher & M3 Preset Dropdown in `OfflineMapsScreen` (`REQ-MAP-073.3`, refined in `ATT-9772`, `ATT-9865`, `ATT-10048`, `ATT-10043`)*: In-map `OfflineMapLayerSwitcher` (`OfflineMapBaseSourceSection`, `OfflineMapDropdownSourceBlock`, `CockpitMapLayersButton`) SHALL expose strictly the compact binary *Google Maps* / *Offline OSM* `SingleChoiceSegmentedButtonRow` plus zero-maps CTA / `Offline Maps…` shortcut (preserving `WorkoutBaseMapType` orthogonally and keeping in-map `Layers` menus uncluttered). `OfflineMapsScreen` (`OfflineMapThemeSettingsSection`) SHALL expose an M3 `ExposedDropdownMenuBox` (`design_guidelines.md §1.3`, `> 4` options) listing strictly the 6 built-in presets with tight title-to-subtitle grouping, clear vertical item padding (`8.dp`), hairline `HorizontalDivider` separators (`outlineVariant` at `0.4f`) between items, a subtle tonal selected-row highlight (`primary` at `TTAlpha.Subtle`) with `selected` accessibility semantics and trailing checkmark, an accurate `HIKING_TRAIL` subtitle across all 9 locales (*"Footpaths, SAC trails, peaks & shelters"* / *"Wanderwege, SAC-Pfade, Gipfel & Hütten"* — avoiding false unconditional contour-line claims for worldwide Mapsforge v5 `.map` files), automatic Light/Dark summary, and zero manual theme import or clear-theme controls.
  4. *9-Language Parity, Color Centralization & Architecture Conformance (`REQ-MAP-073.4`, refined in `ATT-9865`, `ATT-10048`)*: All user-visible preset names, subtitles, and summary strings SHALL maintain 100% parity across all 9 locales in `values*/strings_offline_maps.xml` with zero unused import/custom-theme strings, zero inline emojis (`ATT-5400`), zero mid-word wrapping at `360.dp @ 1.3x` (`de`/`pl`, `Rule 8.5`), zero new Kotlin warnings, zero inline `Color(0x...)` outside `Color.kt`, `OfflineMapsScreen.kt <= 1,500` LoC, `SensorGridScreen.kt <= 1,953` LoC, and synchronized SWE.2 registration in `docs/architecture.md`.
  5. *Dedicated Muted/Minimalist Period & Heatmap Mapsforge Themes & Dual-Slot Cache Isolation (`REQ-MAP-073.5`, added in `ATT-10033`)*: Period and Heatmap Offline OSM map surfaces (`PeriodSummaryCard` and `InteractivePeriodMap` / `PeriodMapScreen`, where `useMutedStyle == true`) SHALL automatically resolve dedicated desaturated Mapsforge v5 XML render themes via `OfflineMapThemeManager.resolvePeriodMutedTheme(context, isDark)`: `period_muted_light.xml` (`#F5F5F5` canvas, `#D2D6DC` water, whisper-neutral landcover, thin neutral-gray roads matching `map_style_muted_light.json`) and `period_muted_dark.xml` (`#121212` AMOLED canvas / `#000000` outside, `#0A1118` water, dark charcoal roads matching `map_style_dark.json` with zero warm hues competing with `ThermalColorLut.HOT`). Both XML themes SHALL suppress waterbody/lake/pond captions, POIs, buildings, contours, and road shields, and zoom-gate minimal city/town/village place labels strictly on `<rule>` elements. `OfflineMapTileProviderManager` SHALL serve muted surfaces from a lazy, isolated `mutedProviderInstance` (`4–8 MiB` bounded LRU, distinct `mutedActiveThemeKeyFlow` `"period_muted:LIGHT|DARK"`, bit-56 `packTileKey` namespace in `MapsforgeOfflineTileProvider`, and `DecodedPreviewTileKey.isMuted` in `OfflineOsmPreviewTileCache`), coordinated across `reload()`, `runWithClosedHandles()`, and `trimMemory()`/`onLowMemory()`, so muted Period/Heatmap tiles NEVER collide with, evict, or bleed into regular outdoor/topo navigation, route, workout detail, or Known Location maps (`useMutedStyle == false`), even when mounted concurrently (`PeriodMapScreen` + peeked `TrackOnMapScreen`).
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `OfflineMapsScreen` with zero external theme downloads,
  • *When* opening the `Offline Map Style` dropdown (`ExposedDropdownMenuBox`) and selecting any of the 6 built-in presets (`Cycling & Gravel`, `Hiking & Trail Running`, `Minimal / Course Focus`, `Standard Street`, `Mapsforge Biker`, `Road / Touring`),
  • *Then* strictly those 6 presets appear (no `CUSTOM` item, no manual import button), the preset activates offline immediately, evicts stale cached tiles on hot-swap, and automatically switches between its Light style and AMOLED Dark (`#121212` / `#000000`) counterpart when toggling Light/Dark mode or `CockpitThemeMode.ALWAYS_DARK`.
  • *Given* an upgraded device with legacy `KEY_RENDER_THEME = "CUSTOM"` persisted in `offline_map_prefs`,
  • *When* `OfflineMapPreferences.getRenderTheme(context)` hydrates on startup,
  • *Then* it safely resolves to `OfflineMapRenderTheme.CYCLING_GRAVEL` without errors.
  • *Given* any map view exposing the `Layers` control with `WorkoutBaseMapType.HYBRID` selected under Google Maps,
  • *When* toggling to *Offline OSM* and later back to *Google Maps*,
  • *Then* the base map switches in 2 taps without cluttering the in-map menu and restores `HYBRID` untouched.
- **Invariants**: Preserves default `MapBaseSource.GOOGLE`, `WorkoutBaseMapType` orthogonality (`REQ-MAP-069.3`), 1-Hz referential stability (`REQ-MAP-051`), `PathPreviewMap` Lite Mode (`REQ-MAP-071.5`), zero runtime storage permissions, zero inline `Color(0x...)` outside `Color.kt`, `SensorGridScreen.kt <= 1,953` LoC, and 9-language localization parity.

### REQ-MAP-074: Pre-Ride Offline Map Coverage Check for Planned Routes & Missing-Region 1-Tap Download Prompt [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-077`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `OfflineMapTileIndexReader.kt`, `OfflineMapCatalogPolygons.kt`, `OfflineMapCatalog.kt`, `OfflineMapDownloadWorker.kt`, `OfflineMapsViewModel.kt`, `OfflineRouteCoverageChecker.kt`, `OfflineRouteCoverageBanner.kt`, `OfflineMapTileProviderManager.kt`, `RouteOnMapScreen.kt`, `RouteSelectorSheet.kt`, `RouteList.kt`, `RouteItem.kt`, `TrackingTabsScreen.kt`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Athletes riding cross-border routes on SIM-less handlebar devices or in cellular dead zones risk discovering missing neighboring `.map` tiles mid-ride after leaving Wi-Fi; inspecting Mapsforge's native 16-bit `z16` (`baseZoom + 2`, `~400 m`) `wayTileBitmask` road/trail coverage directly inside installed `.map` files (without brittle hand-drawn border polygon vetoes that falsely reject real routes near regional borders), retaining polygon-aware missing-region recommendations exclusively for genuinely uncovered points, and showing live `WorkManager` download progress directly inside route coverage banners/chips surfaces specific missing regional packs with 1-tap download before departure while never nagging online Google Maps users or falsely flagging 100%-covered border routes (`ATT-8172`, `ATT-9863`, `ATT-9864`, `ATT-10040`, `ATT-10120`, `ATT-10169`, Epic `ATT-8171`).
- **Description**:
  1. *Fast Pure-JVM Multi-Map `z16` `wayTileBitmask` Coverage Evaluator (`REQ-MAP-074.1`, refined in `ATT-9863`, `ATT-10040`, `ATT-10169`)*: `OfflineRouteCoverageChecker` SHALL use `O(1)` header `OfflineMapBounds` as a fast outer pre-filter and verify candidate sampled polyline points (up to `128` evenly spaced points plus all 4 geographic extrema `minLat`/`maxLat`/`minLon`/`maxLon`, falling back to a 3×3 grid over summary bounds when polyline points are absent, and filtering invalid/Null-Island `(0.0, 0.0)` coordinates) against installed Mapsforge v3–v5 `.map` sub-file blocks via `OfflineMapTileIndexReader` (preferring detail sub-file `baseZoom` `12..14`, batched inside a single short-lived `FileChannel.use {}` per file with bounded header/block/route memoization invalidated on `OfflineMapTileProviderManager.reload`). For each block, `OfflineMapTileIndexReader` SHALL decode and OR every way's 2-byte big-endian `wayTileBitmask` (`4×4` row-major MSB-first grid at `subZoom = baseZoom + 2`, `subX = txSub & 3`, `subY = tySub & 3`, bit `1 shl (15 - (subY * 4 + subX))`) into two 16-bit masks packed into a cached 32-bit `Int`: `navigableMask` (ways with `highway=*`, `railway=*`, `route=*`, `aerialway=*`, or `ferry=*`) and `realFeatureMask` (all non-background ways `!isBackgroundOnlyWayTag`), setting `0xFFFF` on both masks for dense blocks truncated at `MAX_BLOCK_INSPECT_BYTES` (`65_536`) or POI-only blocks (`pois > 0 && ways == 0`), and `0x0000` for zero-length empty blocks, background-only sea/boundary blocks, or malformed/overflowing ways. Each route sample `(lat, lon)` SHALL be classified covered at its `baseZoom + 2` (`z16`) sub-tile iff `(navigableMask & bit) != 0` OR (`(realFeatureMask & bit) != 0` AND the containing block has `navigableMask != 0` AND `>= 2` neighboring cells in its `3×3` `z16` neighborhood—spanning adjacent `baseZoom` blocks when on a block edge—have `navigableMask` bits set), accepting genuine interior off-road forest clearings (e.g., `0xffdf`) while rejecting cross-border forest/meadow/powerline bleed-over tiles (`navigableMask == 0x0000`). `OfflineRouteCoverageChecker.resolveCoveredPointFlags()` SHALL derive coverage truth strictly from installed `.map` `z16` sub-tile masks with zero hand-drawn border polygon vetoes, falling back gracefully to header bounds only when the backing `.map` file is absent or unparseable in unit stubs. UI callers SHALL evaluate cold tile-index checks asynchronously on `Dispatchers.IO` via `rememberOfflineRouteCoverage` with Frame-0 memo cache hits. It SHALL classify routes into `FULLY_COVERED` (`100%`), `PARTIALLY_COVERED` (clamped `1..99%`), `NOT_COVERED` (`0%` with maps installed elsewhere), `NO_MAPS_INSTALLED` (`0%`), or `UNKNOWN`.
  2. *Polygon-Aware Greedy Set-Cover Missing-Region Matching & Zero-Nagging Gate (`REQ-MAP-074.2`, refined in `ATT-9863`, `ATT-10040`, `ATT-10120`, `ATT-10169`)*: Exclusively for genuinely uncovered route coordinates, `OfflineRouteCoverageChecker` SHALL run two-pass greedy set-cover over `OfflineMapCatalog.ALL_REGIONS` (excluding already-installed catalog regions): Pass 1 matching via simplified regional `coveragePolygon` point-in-polygon geometry (`OfflineMapCatalogPolygons` with zero-overlap shared border polylines across Central Europe) breaking ties by smallest `effectiveAreaDegSq()`, followed by Pass 2 coarse `boundingBox` fallback only for narrow border slivers, identifying up to 4 missing regional `.map` packs and flagging `hasUnmatchedGap` when uncovered coordinates lie outside the static catalog. `shouldEvaluateCoverage(baseSource, isNetworkAvailable)` SHALL activate coverage checks strictly when `MapBaseSource.OFFLINE_OSM` is selected OR device network connectivity is unavailable, remaining completely silent for online Google Maps users.
  3. *Non-Blocking Route Coverage Indicator, 1-Tap Download & Live `WorkManager` Progress UI (`REQ-MAP-074.3`, refined in `ATT-9864`)*: `OfflineRouteCoverageBanner`, `OfflineRouteCoverageChip`, and `ActiveRouteOfflineCoveragePrompt` SHALL surface a subtle green *Offline ready* chip when a route is `100%` covered (zero warning prompt) and a concise, dismissible WCAG-AAA amber warning banner/chip when coverage is partial or missing across `RouteOnMapScreen`, `RouteSelectorSheet`, `RouteList`/`RouteItem`, and the pre-ride Control Tracking active-route prompt (`TrackingTabsScreen`). All four callers SHALL observe authoritative live `WorkManager` + `OfflineMapDownloadQueue` download states via `OfflineMapDownloadWorker.observeDownloads(context)` / `rememberOfflineCoverageEnvironment()` (with Frame-0 `currentDownloadsSnapshot` seeding and Robolectric-safe fallback when `WorkManager` is uninitialized): rendering a queued spinner (`ENQUEUED`), a stop-dot-free Material 3 `LinearProgressIndicator` (`drawStopIndicator = {}`, `gapSize = 0.dp`) with live localized percentage (`RUNNING`, e.g. `"Sachsen wird geladen (2 %)…"` + Cancel & Manage actions) that persists immediately across `Verwalten` (`OfflineMapsScreen`) Back navigation without ever reverting to the download CTA, failure status + Retry CTA (`FAILED`), clean download CTA re-enable (`CANCELLED` or stale `SUCCEEDED` on deleted maps), and automatic `OfflineMapTileProviderManager.reload(context)` + installed-map refresh on active $\rightarrow$ `SUCCEEDED` transitions so banners disappear and chips flip to *Offline ready* automatically without blocking route selection or workout start.
  4. *9-Language Parity, Color Centralization & Architecture Conformance (`REQ-MAP-074.4`, refined in `ATT-9864`)*: All 18 user-visible coverage & live-download strings SHALL maintain 100% parity across all 9 locales in `values*/strings_offline_maps.xml` with positional specifiers, zero inline emojis (`ATT-5400`), zero mid-word wrapping at `360.dp @ 1.3x` (`de`/`pl`, `Rule 8.5`), zero inline `Color(0x...)` outside `Color.kt` (`ThemeColorCentralizationAuditTest`), `TrackingTabsScreen.kt < 1,500` LoC (`ArchitectureConformanceContractTest`), zero new Android runtime permissions, and synchronized SWE.2 registration in `docs/architecture.md`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a Mapsforge v3–v5 `.map` block at `baseZoom = 14` where a `highway=*` way sets only top-left corner bit `0x8000`,
  • *When* `OfflineMapTileIndexReader.evaluatePointsCovered()` evaluates a point in sub-tile `(0,0)` vs. `(3,3)` of that same `z14` block,
  • *Then* `(0,0)` returns `true` (covered) and `(3,3)` returns `false` (uncovered).
  • *Given* a clipped cross-border tile containing only `landuse=forest`/`meadow`/`power=minor_line` (`navigableMask == 0x0000`) vs. an interior forest clearing sub-tile (`realFeatureMask != 0`) surrounded by `highway=*` neighbors (`0xffdf`),
  • *When* evaluated by `OfflineMapTileIndexReader`,
  • *Then* the bleed-over tile returns `false` (uncovered) and the interior clearing returns `true` (covered).
  • *Given* an installed `.map` file whose binary `z16` road bitmasks cover 100% of a border route (`Erz_48_Bad Elster`, `Erz_22_Zum_Hirtstein`, `Erz_33_Auf_den_Fichtelberg`, `Erz_50_Kapellenberg`),
  • *When* `OfflineRouteCoverageChecker.evaluateCoverage()` runs,
  • *Then* it returns `FULLY_COVERED` (`100%`, zero missing regions) without hand-drawn border polygon vetoes, while routes entering blank `z16` road cells (`Erz_44_Aschberg - Kraslice`, `Rheinfelden CH`) return `PARTIALLY_COVERED` recommending `eu_czech_republic` / `eu_switzerland`.
  • *Given* `OFFLINE_OSM` mode enabled with partial/missing coverage vs. online Google Maps mode with active network connectivity,
  • *When* opening or starting the route,
  • *Then* partial/missing routes show the non-blocking dismissible amber prompt with 1-tap regional download, while 100%-covered offline routes show only the subtle *Offline ready* badge and online Google Maps mode remains completely silent.
- **Invariants**: Zero new runtime permissions (`ACCESS_NETWORK_STATE` already declared), zero blocking of route selection or workout start, zero disk header scans on the main thread (`Dispatchers.IO` via `produceState` keyed on `OfflineMapTileProviderManager.observeRevision`), zero inline `Color(0x...)` outside `Color.kt`, `TrackingTabsScreen.kt < 1,500` LoC, and 9-language localization parity.

### REQ-MAP-078: Zero-OpenGL Offline OpenStreetMap Tile-Stitched Previews in `PathPreviewMap`, `PeriodSummaryCard`, `KnownLocationsScreen` & Reusable Preview Engine [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-078`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineOsmPreviewProjection.kt`, `OfflineOsmPreviewTileCache.kt`, `OfflineOsmPreviewCanvas.kt`, `OfflineOsmAttributionBadge.kt`, `PathPreviewMap.kt`, `PeriodSummaryCard.kt`, `KnownLocationsScreen.kt`, `MapUtils.kt`, `MapMemoryTrimHelper.kt`
- **Localization Parity**: Reuses existing 9-locale `R.string.offline_map_osm_attribution` (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`); zero net-new strings
- **Rationale**: Google Maps Lite Mode (`liteMode(true)`) does not support `TileOverlay`, and mounting full OpenGL `GoogleMap` instances inside scrolling `LazyColumn`s risks RenderThread deadlocks and OOM (`REQ-STB-010`). Stitching the 2–6 visible Mapsforge Web Mercator tiles onto a zero-OpenGL Jetpack Compose `Canvas` brings Offline OpenStreetMap visual parity, airplane-mode rendering, and Light/Dark theme sync across `PathPreviewMap` (`ATT-9851`), `PeriodSummaryCard` multi-workout polylines & heatmaps, and `KnownLocationsScreen` geofence + heart thumbnails (`ATT-9852`, Epic `ATT-8171`).
- **Description**:
  1. *Pure-Kotlin Web Mercator Projection, Bounds Fitting & `ATT-9852` Reusable Viewport API (`REQ-MAP-078.1`)*: `OfflineOsmPreviewProjection` (`ui/map/offline/`) SHALL provide pure-JVM Web Mercator coordinate projection (`latLngToWorldPixel`, `computeViewportForBounds`, `computeViewportForCenterZoom`, `OfflineOsmPreviewViewport.project(latLng)`, `metersToCanvasRadiusPx(latDeg, radiusMeters)`) clamping latitudes to `±85.05112878°`, handling zero-span / single-point bounds (`zoom = 15f`), antimeridian wraps (`swLng > neLng`), non-positive/non-finite dimensions/densities (`null` / safe defaults), padding clamping, and density-scaled Web Mercator tile grid computation (`tileDisplayPx = 256.0 * density`, hard cap `<= 16` tiles per card via zoom step-down) with seamless integer-snapped tile rectangles (`floor(left)..floor(nextLeft)`).
  2. *Thread-Safe Tile Coverage Probe (`REQ-MAP-078.2`)*: `MapsforgeOfflineTileProvider` SHALL expose `supportsTile(x: Int, y: Int, zoom: Int): Boolean` validating Web Mercator coordinates and delegating to `activeEngine?.supportsTile(x, y, zoom) == true` under `stateLock.read` (returning `false` when closed/empty/invalid, zero rasterization overhead).
  3. *Off-Main-Thread Tile Stitching, Generation-Fenced Bounded `RGB_565` Bitmap LRU & Structured Scroll Cancellation (`REQ-MAP-078.3`)*: `OfflineOsmPreviewTileCache` (`ui/map/offline/`) SHALL maintain a thread-safe, generation-fenced (`providerRevision`-tagged), byte-bounded LRU cache of decoded opaque `RGB_565` preview tile bitmaps (`4 MiB` ceiling on low-RAM / `memoryClass < 256` devices; `8 MiB` ceiling on standard/HiDPI devices; never calling manual `bitmap.recycle()` on eviction so active Compose frames cannot crash), automatically evicting on `OfflineMapTileProviderManager.reload(...)` (Light/Dark theme hot-swap or `.map` catalog mutation) and wired into `MapMemoryTrimHelper.trimMemory(level)` / `onLowMemory()` (`REQ-STB-027.3`). `OfflineOsmPreviewCanvas` SHALL serve cache hits synchronously on Frame 0 and decode cache misses strictly off the Main thread on a bounded `Dispatchers.IO.limitedParallelism(2)` dispatcher inside `LaunchedEffect(viewport, provider, providerRevision, isDark)` with `ensureActive()` cancellation checks when cards leave composition during fast `LazyColumn` flings.
  4. *Reusable Zero-OpenGL Compose `Canvas` Composite, Overlay Tiles, Markers, ODbL Attribution & Geofence Underlay (`REQ-MAP-078.4`, refined in `ATT-9852`)*: `OfflineOsmPreviewCanvas` (`ui/map/offline/`) SHALL render inside `clipToBounds()` over an immediate themed background (`TTColor.DarkMapCanvas` in dark/AMOLED mode, `MaterialTheme.colorScheme.surfaceContainerLow` in light mode — zero white flash per `REQ-MAP-021`), drawing in exact Z-order: (1) stitched Mapsforge base tile `ImageBitmap`s at exact Web Mercator pixel offsets, (2) optional off-main-thread transparent `ARGB_8888` `overlayTileProvider: TileProvider?` tiles (e.g., `PolylineHeatmapTileProvider` decoded in an independent `LaunchedEffect(viewport, overlayTileProvider)` so base-tile cache hits never suppress overlay rendering), (3) optional `underlayContent: (DrawScope.(OfflineOsmPreviewViewport) -> Unit)?` for geofence circles beneath markers, (4) anti-aliased `allPaths` and `zIndex`-sorted `additionalPaths` (`PreviewPolyline` color, width, round caps), (5) Start/End/Apex pin markers (`MapUtils.createSensorMarkerBitmap`), `MapRoute` waypoints (`MapUtils.createWaypointBadgeBitmap`), and concentric `OfflineOsmPreviewMarker.CenteredHeart` markers (`MapUtils.createCenteredHeartGlyphBitmap`, cached in `OfflineOsmPreviewMarkerCache`), (6) optional `overlayContent`, plus mandatory `OfflineOsmAttributionBadge` (`© OpenStreetMap contributors`, `Alignment.BottomEnd`, supporting `compact` styling for `175.dp` thumbnails) and `onMapClick` / `onMapLongClick` (`combinedClickable`).
  5. *`PathPreviewMap` Coverage-Gated Routing, Play-Services Independence & Border-Miss Fallback (`REQ-MAP-078.5`)*: Outside `LocalInspectionMode`, `PathPreviewMap` SHALL observe `rememberOfflineBaseMapState` (with `targetBounds = resolvedBounds`, sampled `targetPoints`, `checkTargetCoverage = true`, `coveredWhenNoTargetGeometry = false`). When `offlineBaseMapState.offlineOsmActive && resolvedBounds != null` (even if Google Play Services is `UNAVAILABLE` or `WARMING_UP`), `PathPreviewMap` SHALL render `OfflineOsmPreviewCanvas` without instantiating `GoogleMap`. If all visible tiles in the viewport report `supportsTile == false` (rectangular `.map` header overhang), `PathPreviewMap` SHALL seamlessly fall back to `PathPreviewLiveMap` (Google Maps Lite Mode when `READY`) or `PathPreviewInspectionCanvas` (when unavailable) with zero blank/gray cards. When `MapBaseSource.GOOGLE`, `installedMapCount == 0`, uncovered, or `LocalInspectionMode`, existing `PathPreviewLiveMap` (strictly `liteMode(true)`) / `PathPreviewInspectionCanvas` behavior SHALL remain 100% preserved.
  6. *`PeriodSummaryCard` Offline OSM Multi-Polyline & Heatmap Previews (`REQ-MAP-078.6`, added in `ATT-9852`, refined in `ATT-10033`)*: Outside `LocalInspectionMode`, `PeriodSummaryCard` / `PeriodMultiWorkoutMap` SHALL observe `OfflineMapPreferences` and `rememberOfflineBaseMapState(..., useMutedStyle = true)` against active period `finalBounds` and sampled track points (allowing map preview mounting even when `isPlayServiceAvailable == false` if `MapBaseSource.OFFLINE_OSM` is selected), routing strictly to the isolated muted Period/Heatmap provider (`period_muted_light.xml` / `period_muted_dark.xml`, `DecodedPreviewTileKey.isMuted = true`, `REQ-MAP-073.5`). When `offlineBaseMapState.offlineOsmActive && finalBounds != null && !allTilesUnsupported`, `PeriodMultiWorkoutMap` SHALL render zero-OpenGL `OfflineOsmPreviewCanvas` fitted to `finalBounds` — drawing all period polylines (`TrackType.BEST.color.copy(alpha = visuals.polylineAlpha)`, `visuals.polylineWidth`, round caps) when `renderVectorPolylines && visuals.heatmapProvider == null`, or compositing `overlayTileProvider = visuals.heatmapProvider` strictly above desaturated muted Mapsforge base tiles in heatmap mode (`WEEK`/`MONTH`/`YEAR`) — with `© OpenStreetMap contributors` attribution, Dark/Light theme hot-swap, and `onMapClick` navigation. When `MapBaseSource.GOOGLE`, `installedMapCount == 0`, uncovered, `allTilesUnsupported`, or `LocalInspectionMode`, existing Google Maps behavior (`createPeriodMapOptions` preserving `liteMode(true)` for vector polylines per `REQ-PER-039.4`) SHALL remain 100% preserved.
  7. *`KnownLocationsScreen` Offline OSM Geofence & Heart Marker Previews (`REQ-MAP-078.7`, added in `ATT-9852`)*: Outside `LocalInspectionMode`, `KnownLocationThumbnailMap` (`175.dp × 120.dp`, `RoundedCornerShape(12.dp)`, `location_map_preview_${item.id}`) SHALL observe `rememberOfflineBaseMapState` against `item.latLng`. When `offlineBaseMapState.offlineOsmActive && !allTilesUnsupported`, it SHALL render zero-OpenGL `OfflineOsmPreviewCanvas` centered on `item.latLng` at `KnownLocationZoomMath.calculateThumbnailZoom(item.radius, item.latLng.latitude)` (`computeViewportForCenterZoom`), drawing the latitude-scaled geofence circle (`metersToCanvasRadiusPx(item.latLng.latitude, item.radius.toDouble())`, `TTColor.GeofenceFill` + `TTColor.GeofenceStroke`) in `underlayContent` strictly beneath the concentric `OfflineOsmPreviewMarker.CenteredHeart` (`TTColor.GeofencePin`, opaque white halo, `alpha = 0.85f`), compact `OfflineOsmAttributionBadge`, and `onShowOnMap` tap action. When `MapBaseSource.GOOGLE`, `installedMapCount == 0`, uncovered, `allTilesUnsupported`, or `LocalInspectionMode`, existing Google Maps Lite Mode (`liteMode(true)` per `REQ-UI-2785.1`) / inspection fallback SHALL remain 100% preserved.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `MapBaseSource.OFFLINE_OSM` is active with an installed `.map` covering the track's bounds,
  • *When* `PathPreviewMap` renders in Workout List, Races & Epics, Favorite Routes, Routes, Crop, Lap sheets, or Import preview,
  • *Then* `OfflineOsmPreviewCanvas` renders stitched Mapsforge OSM tiles, polylines, start/end/apex markers, and `© OpenStreetMap contributors` on a zero-OpenGL Compose `Canvas` without instantiating `GoogleMap`.
  • *Given* `MapBaseSource.OFFLINE_OSM` is active with local `.map` coverage for a period's workouts,
  • *When* `PeriodSummaryCard` renders in polyline mode (`DAY`) or heatmap mode (`WEEK`/`MONTH`/`YEAR`),
  • *Then* `OfflineOsmPreviewCanvas` stitches Mapsforge OSM base tiles beneath the period tracks or `PolylineHeatmapTileProvider` thermal heatmap tiles with `© OpenStreetMap contributors` attribution and without showing Google Maps tiles.
  • *Given* `MapBaseSource.OFFLINE_OSM` is active with local `.map` coverage for a Known Location,
  • *When* `KnownLocationsScreen` renders the *Lieblingsorte* card thumbnail,
  • *Then* `OfflineOsmPreviewCanvas` stitches Mapsforge OSM tiles at calibrated `KnownLocationZoomMath` zoom with a latitude-scaled geofence radius circle underneath the concentric heart marker and compact ODbL attribution badge.
  • *Given* `OFFLINE_OSM` previews are displayed and the theme switches between Light and Dark/AMOLED mode,
  • *When* recomposition occurs,
  • *Then* `OfflineOsmPreviewTileCache` evicts prior-revision bitmaps, `OfflineMapTileProviderManager.syncRenderTheme` bumps `providerRevision`, and previews refresh with the matching Mapsforge theme over `TTColor.DarkMapCanvas` with zero white flash.
  • *Given* `MapBaseSource.OFFLINE_OSM` is active with only `monaco.map` installed and a track, period, or Known Location in Munich (`isTargetCovered == false`) OR a rectangular header overhang where all viewport tiles report `supportsTile == false`,
  • *When* `PathPreviewMap`, `PeriodSummaryCard`, or `KnownLocationThumbnailMap` evaluates coverage,
  • *Then* the uncovered card falls back seamlessly to Google Maps Lite/regular Mode or inspection placeholder without blank tiles or crashes.
  • *Given* rapid scrolling across 50+ `LazyColumn` cards followed by `MapMemoryTrimHelper.trimMemory(TRIM_MEMORY_RUNNING_LOW)` or `onLowMemory()`,
  • *When* cards leave composition and memory trim triggers,
  • *Then* in-flight tile coroutines cancel cleanly, decoded bitmap RAM stays strictly within `[4 MiB, 8 MiB]` with zero manual `.recycle()` crashes, and `OfflineOsmPreviewTileCache` evicts to `0` bytes.
- **Invariants**: Zero OpenGL `GoogleMap` contexts mounted in `OFFLINE_OSM` covered previews across `PathPreviewMap`, `PeriodSummaryCard`, and `KnownLocationsScreen`; strict `liteMode(true)` preserved on Google Lite Mode fallbacks (`REQ-STB-010`, `REQ-MAP-071.5`, `REQ-PER-039.4`, `REQ-UI-2785.1`); zero changes to public signatures of `PathPreviewMap`, `PeriodSummaryCard`, or `KnownLocationsScreen`; zero inline `Color(0x...)` outside `Color.kt`; all modified/new files `<= 1,500` LoC; `SDK_INT == 0` plain-JVM safety; zero DB/schema/string regressions.

### REQ-MAP-079: Toggleable Framed Photo Thumbnail Markers & Co-Located Grouping on Full-Screen Workout Map (`ATT-9905`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-079`
- **System Requirement(s)**: Derived (SW-only) — Toggleable framed photo thumbnail markers on full-screen workout map UI.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutMapLayerModels.kt`, `WorkoutPhotoMapLayer.kt`, `MapModels.kt`, `MapContentScope.kt`, `MapMemoryTrimHelper.kt`, `FullScreenWorkoutMapOverlay.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutPhotoPreviewBottomSheet.kt`, `WorkoutRepository.kt`, `Color.kt`
- **Localization Parity**: `values*/strings_workout_details.xml` across all 9 locales (`en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Athletes reviewing completed workouts in Full-Screen Workout map mode (`REQ-MAP-069`) want to see scenic photo thumbnails directly along their recorded route, toggle them on/off, and tap them to inspect full-size photos (including grouped summit/stop shots), while keeping the compact inline Workout Detail map uncluttered (`ATT-9905`, Epic `ATT-68`).
- **Description**:
  1. *Full-Screen Map Scope & Persisted `PHOTOS` Spatial Layer (`REQ-MAP-079.1`)*: `WorkoutMapSpatialLayer` (`WorkoutMapLayerModels.kt`) SHALL define `PHOTOS` and include it in `WorkoutMapSpatialLayer.DEFAULT_ENABLED` (persisted via `MyPreferenceManager.workoutMapLayerConfigFlow` / `toggleWorkoutMapSpatialLayer`). Framed photo thumbnail markers SHALL render strictly on the Full-Screen Workout map (`FullScreenWorkoutMapOverlay`) and NEVER on the inline Workout Detail map (`TrackOnMapScreen` inline map). Legacy `LocationMarker` photo pins from `WorkoutRepository.getWorkoutMarkers()` SHALL be tagged `isPhotoPin = true` and filtered out from both inline and full-screen Workout Detail map layers so inline remains clean and full-screen never duplicates pins. When at least one mappable photo exists, `WorkoutMapLayersSheet` SHALL expose a `Photos` toggle row (gating the floating Layers button on `optionalTechnicalTrackTypes.isNotEmpty() || hasMappablePauses || hasMappablePhotos` and highlighting the Layers icon when `PHOTOS` is toggled off).
  2. *Photo Location Resolution & In-Workout GPS Interpolation (`REQ-MAP-079.2`)*: `resolveWorkoutPhotoLocations()` (`WorkoutPhotoMapLayer.kt`) SHALL resolve each `WorkoutPhotoEntry` coordinate using: (1) persisted `latitude`/`longitude` when `GeoUtils.isValidGpsCoordinate(lat, lng)` holds (rejecting Null-Island `(0.0, 0.0)`, `NaN`, or out-of-range values), else (2) linear interpolation along valid GPS trackpoints using `takenAtMs` strictly within the workout time window `[workoutStartMs, workoutStartMs + durationSec * 1000L]` (supporting both timestamped `PathPoint.timeSec` and polyline-only fallback tracks), else (3) graceful skip when neither valid coordinates nor an in-workout timestamp (or valid GPS track) exist.
  3. *Co-Located Photo Grouping & Count Badge (`REQ-MAP-079.3`)*: `groupColocatedWorkoutPhotos()` SHALL deterministically cluster nearby/co-located photos within `35.0 m` (Haversine via `GeoUtils.haversineDistanceMeters`) in chronological order (`takenAtMs`, `id`), producing a single representative `WorkoutPhotoMarkerGroup` positioned at the group centroid with a compact count badge (`2`..`99`, `99+`) rendered when `photos.size > 1`.
  4. *Off-Main-Thread Framed Thumbnail Rendering, Bounded LRU Cache & Missing-File Safety (`REQ-MAP-079.4`)*: `WorkoutPhotoMarkerIconCache` SHALL decode source photos strictly off the main thread (`Dispatchers.IO`) via `PhotoTrackOverlayComposer.decodeSampledBitmap` (`maxDim = (48 * density).coerceIn(96, 192)`), render framed rounded mini photo thumbnails with pointer tail and optional count badge using centralized `TTColor.PhotoMarker*` tokens, enforce an explicit bounded LRU ceiling (`<= 64` entries and `<= 4 MiB` tracked bitmap bytes), register `clear()` in `MapMemoryTrimHelper.trimMemory()` / `onLowMemory()` (`REQ-STB-027.3`), and fall back gracefully to subsequent group photos or a framed camera placeholder without crashing when a photo file is missing or unreadable on disk.
  5. *Tap-to-Preview & Multi-Photo Group Stepping (`REQ-MAP-079.5`)*: Tapping any single or grouped photo thumbnail marker on the Full-Screen Workout map SHALL open `WorkoutPhotoPreviewBottomSheet` (overlaying the map without unmounting composition per `Rule 47`). When opened with `photos.size > 1`, `WorkoutPhotoPreviewBottomSheet` SHALL allow swiping (`HorizontalPager`) and stepping via accessible Prev/Next buttons with a localized `1 / N` counter while preserving single-photo callers unchanged, synchronizing photo deletion across strip & fullscreen map, and achieving 9/9 localization parity across `values*/strings_workout_details.xml`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a workout with geotagged photos opened in the Full-Screen Workout map, *when* the `PHOTOS` layer is enabled (default), *then* framed rounded mini photo thumbnail markers are displayed at each photo's location.
  • *Given* a workout photo without EXIF GPS coordinates but with `takenAtMs` inside the workout time window, *when* resolved for the Full-Screen Workout map, *then* its marker is placed at the interpolated GPS track coordinate; photos outside the workout window or without a GPS track are skipped gracefully.
  • *Given* multiple photos taken within `35 m` of the same spot, *when* rendered on the Full-Screen Workout map, *then* they are grouped into a single representative thumbnail marker with a count badge, and tapping it opens `WorkoutPhotoPreviewBottomSheet` allowing viewing and stepping through every photo in the group.
  • *Given* the Full-Screen Workout map Layers sheet, *when* the user toggles the `PHOTOS` layer off, *then* all photo markers are hidden immediately and the Layers button reflects the active override.
  • *Given* the inline Workout Detail map, *when* viewing a workout with photos, *then* photo thumbnail markers are NOT rendered on the inline map.
- **Invariants**: Zero DB schema migrations; zero main-thread disk/bitmap decoding I/O; strict bounded marker bitmap cache (`<= 64` entries / `<= 4 MiB`) evicted via `MapMemoryTrimHelper`; zero inline `Color(0x...)` outside `Color.kt`; `WorkoutRepository.getWorkoutMarkers()` backwards compatibility preserved (`REQ-UI-448.3`); 9-language localization parity with positional format specifiers (`%1$d`, `%2$d`) and zero decorative Unicode emojis.

### REQ-MAP-080: Offline `.hgt` DEM Packs: Local SRTM/Sonny Reader, Scoped Storage & Lifecycle-Coupled Offline Integration (`ATT-10046`, refined `ATT-10166`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-080`
- **System Requirement(s)**: `SYSREQ-DEX-008`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `HgtDemReader.kt`, `OfflineDemStorage.kt`, `OfflineDemImporter.kt`, `OfflineDemTilePlanner.kt`, `OfflineMapRepository.kt`, `AttFusedDemResolver.kt`, `GpxRouteImporter.kt`, `OfflineDemSection.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Athletes riding in alpine dead zones or using a SIM-less handlebar device need zero-server-cost, on-device SRTM3/SRTM1 `.hgt` elevation lookup for `ATT Fused` barometric drift anchoring and instant offline GPX/TCX route elevation enrichment, stored in a flat Mapsforge `DemFolderFS`-ready layout and lifecycle-coupled automatically to installed `.map` regions without exposing raw `.hgt` file management UI (`ATT-10046`, `ATT-10166`, Epic `ATT-8171`).
- **Description**:
  1. *Local SRTM3 / SRTM1 `.hgt` Binary Reader & `O(1)` Bilinear Interpolation (`REQ-MAP-080.1`)*: `HgtDemReader` SHALL resolve 1°×1° `.hgt` tile names via south-west floor semantics (`floor(lat).coerceIn(-90, 89)`, `floor(lon).coerceIn(-180, 179)` so `-0.5°` maps to `S01`/`W001`, not `S00`/`W000`), reject non-finite/out-of-range coordinates (`lat !in -90..90`, `lon !in -180..180`), validate exact SRTM3 (`1201×1201 × 2 = 2,884,802` B) and SRTM1/Sonny (`3601×3601 × 2 = 25,934,402` B) big-endian signed `Int16` row-major north-to-south files, perform `O(1)` 4-corner reads (`<= 8` B via `RandomAccessFile.use {}`, zero 25 MB heap allocation, zero persistent FDs), renormalize bilinear weights when 1–3 corners equal void `-32768` (`Short.MIN_VALUE`) while returning `null` when all 4 corners are void and preserving valid negative altitudes (`-430 m`), and group batch lookups per tile (`readElevationsBatch`) opening each covered tile once.
  2. *Play-Store-Compliant Scoped `dem/` Storage, Bounded Index Cache, Hardened Streaming Importer & Shared-Border-Safe GC (`REQ-MAP-080.2`, refined in `ATT-10166`)*: `OfflineDemStorage` SHALL manage flat canonical uppercase `^[NS]\d{2}[EW]\d{3}\.hgt$` files (`N00..N89`/`S01..S90`, `E000..E179`/`W001..W180`) inside `getExternalFilesDir("dem")` (fallback `filesDir/dem`, zero runtime storage permissions, directly consumable by Mapsforge `DemFolderFS`), maintain a thread-safe `@Volatile` directory index + `revisionFlow` avoiding 1-Hz `File.exists()` syscalls on misses, retain internal hardened `OfflineDemImporter` streaming validation (Zip-Slip containment, zip/gzip-bomb byte caps `<= 25,934,402` B/entry, `50 MiB` free-space margin, atomic `.tmp` + `fd.sync()` + rename, `.tmp` cleanup in `finally`) backing `OfflineDemDownloadWorker`, and expose containment-checked `pruneUnneededTiles` garbage collection that deletes installed `.hgt` files not covered by any remaining `.map` bounding box while preserving shared border tiles and bumping `revisionFlow`.
  3. *First-Priority Offline `.hgt` Anchoring in `AttFusedDemResolver` (`REQ-MAP-080.3`)*: `AttFusedDemResolver` SHALL query local `.hgt` DEM first on its background single-thread executor (`0` I/O on 50-Hz IMU/Main threads), emitting valid finite elevations immediately with zero `ElevationCache.db` queries or Open-Meteo HTTP calls and falling back seamlessly to `ElevationCache.db` -> `ElevationService` when uncovered, void, or unreadable while preserving `@Volatile isShutDown`, Null-Island/corrupt-zero guards, E5 dedup, and `Build.VERSION.SDK_INT == 0` plain-JVM isolation.
  4. *First-Priority Offline `.hgt` Batch Enrichment for 2D GPX & TCX Routes (`REQ-MAP-080.4`)*: `GpxRouteImporter` SHALL enrich altitude-deficient 2D GPX and TCX routes via `HgtDemReader.readElevationsBatch` first, invoking `ElevationService.getBatchElevationsAsync` (chunked `<= 100`) strictly for uncovered/void point indices and recalculating `RouteSummary.elevationGain`. Fully covered routes SHALL incur zero HTTP calls; routes with embedded non-zero altitudes MUST remain untouched (`REQ-MAP-025`).
  5. *Zero Manual DEM File Plumbing in `OfflineMapsScreen`, Transparent Storage Accounting & 9-Language Parity (`REQ-MAP-080.5`, refined in `ATT-10166`)*: `OfflineMapsScreen` SHALL NOT expose a standalone `Höhendaten (.hgt DEM)` management card, manual SAF `.hgt`/`.zip` import button (`ActivityResultContracts.OpenMultipleDocuments`), raw `.hgt` tile list (`InstalledDemTileRow`), individual tile delete dialog, or `Delete all` DEM action (consistent with `ATT-10048`). Instead, `StorageAndControlsCard` SHALL include DEM disk footprint transparently in the offline storage summary (`totalInstalledBytes + totalDemBytes`, displaying a `Maps · Elevation` breakdown whenever `totalDemBytes > 0`), preserve the 1-line `AWS Open Data / Mapzen Terrain Tiles (SRTM1)` attribution alongside the catalog attribution, and achieve 100% 9-language localization parity across `values*/strings_offline_maps.xml` with indexed positional specifiers and zero inline emojis.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* valid SRTM3 (`2,884,802` B) and SRTM1 (`25,934,402` B) `.hgt` tiles across `N/S/E/W` quadrants (including `S01W001.hgt` for `(-0.5, -0.5)` and negative `-430 m` samples), *When* queried via `HgtDemReader`, *Then* bilinear interpolation matches exact analytical elevation, partial voids renormalize cleanly, all-void/invalid inputs return `null`, and batch reads open each tile once.
  • *Given* two neighboring `.map` regions `A` and `B` sharing border `.hgt` tile `T_shared` plus exclusive tiles `T_A` and `T_B`, *When* `A` is deleted via `OfflineMapRepository.deleteInstalledMap`, *Then* `T_A` is garbage-collected atomically inside `runWithClosedHandles` while `T_shared` and `T_B` are retained; deleting `B` removes `T_shared` and `T_B`, leaving `0 B` orphan `.hgt` files and bumping `revisionFlow`.
  • *Given* `AttFusedDemResolver` or `GpxRouteImporter` processing coordinates covered by installed `.hgt` tiles, *When* resolving live altitude or importing 2D GPX/TCX routes offline, *Then* elevations resolve locally with zero HTTP calls; uncovered/void points fall back cleanly to `ElevationCache.db` / Open-Meteo.
  • *Given* `OfflineMapsScreen` with 0, 1, or multiple installed `.map` regions across Light/Dark/AMOLED and `en`/`de`/`pl` `360.dp @ 1.3x`, *When* rendered, *Then* zero manual `.hgt`/`.zip` import button, zero tile list, and zero `Delete all` DEM section appear, DEM storage is transparently reflected in the top Storage summary, SRTM1 attribution is visible alongside catalog attribution, `ATT-10048` retired `.map`/theme buttons stay absent, and 9/9 `TranslationParityTest` passes.
- **Invariants**: Zero new runtime storage permissions; zero DB schema migrations; flat `dem/N48E009.hgt` layout compatible with Mapsforge `DemFolderFS`; zero persistent open FDs or full-tile heap allocations on 1-Hz loop; `ATT-10048` retired `.map`/theme import buttons and `ATT-10166` retired `.hgt` import/tile-list controls remain absent; `SDK_INT == 0` plain-JVM safety; zero inline `Color(0x...)` outside `Color.kt`; all files `<= 1,500` LoC; 9-language localization parity.

### REQ-MAP-081: Offline OSM 3D Hillshading via Mapsforge `HillsRenderConfig` & Automatic `.map`-Coupled Skadi SRTM1 DEM Lifecycle (`ATT-10047`, refined `ATT-10166`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-081`
- **System Requirement(s)**: `SYSREQ-DEX-008`, `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `OfflineHillshadingConfigFactory.kt`, `OfflineDemTilePlanner.kt`, `OfflineDemDownloadWorker.kt`, `OfflineDemImporter.kt`, `OfflineDemStorage.kt`, `OfflineMapRepository.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineMapPreferences.kt`, `OfflineMapDownloadWorker.kt`, `OfflineBaseMapHelper.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineDemSection.kt`, `OfflineMapsScreen.kt`, `OfflineMapsViewModel.kt`, `assets/mapsforge_themes/*.xml`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Athletes riding or hiking in hilly or alpine terrain on Offline OSM maps benefit from immediate 3D topographic relief rendered directly on-device from local `.hgt` DEM tiles (`ATT-10046`) via Mapsforge `0.25.0` `HillsRenderConfig` paired with fully automatic, `.map`-coupled AWS Open Data / Mapzen Skadi SRTM1 `.hgt.gz` tile downloads and automatic garbage collection on `.map` deletion, with zero cloud cost and a clean UI exposing only the 3D Hillshading switch (`ATT-10047`, `ATT-10166`, Epic `ATT-8171`).
- **Description**:
  1. *Persisted Orthogonal Hillshading Preference (`REQ-MAP-081.1`)*: `OfflineMapPreferences` SHALL persist `KEY_HILLSHADING_ENABLED` (default `true`) inside `"offline_map_prefs"` with a reactive `observeHillshadingEnabled(context): StateFlow<Boolean>` observer and bounded `KEY_DEM_UNAVAILABLE_TILES` (`<= 512`) ocean-404 tile cache, remaining strictly orthogonal to `WorkoutBaseMapType` and plain-JVM safe (`SDK_INT == 0`).
  2. *Memory-Bounded Mapsforge `HillsRenderConfig` Wiring & Zero-Overhead Guard (`REQ-MAP-081.2`)*: `OfflineHillshadingConfigFactory` and `MapsforgeVectorTileEngine` SHALL wire `OfflineDemStorage.getDemDirectory()` into Mapsforge `DemFolderFS` + `AdaptiveClasyHillShading` (device-RAM gated `isHqEnabled` and `customQualityScale`) + `MemoryCachingHgtReaderTileSource` + `HillsRenderConfig.indexOnThread()` strictly when hillshading is enabled AND at least one valid `.hgt` tile exists (passing `null` with zero threads/RAM overhead when disabled, empty, or in Period muted mode `useMutedTheme = true`), and SHALL invoke `hillsRenderConfig.interruptAndDestroy()` cleanly on engine reload and close.
  3. *Reactive Multi-Layer Tile Cache Invalidation (`REQ-MAP-081.3`)*: `OfflineMapTileProviderManager`, `OfflineBaseMapHelper`, `OfflineDemDownloadWorker`, and `OfflineMapsViewModel` SHALL observe both `OfflineMapPreferences.observeHillshadingEnabled` and `OfflineDemStorage.revisionFlow`, evicting `MapsforgeOfflineTileProvider`'s PNG LRU, fencing `OfflineOsmPreviewTileCache`, and bumping `provider.revisionFlow` (triggering `TileOverlay.clearTileCache()`) whenever effective hillshading config or `.hgt` storage changes (including Skadi DEM batch completion or `.map`-deletion GC) while remaining an `O(1)` no-op on unchanged 1-Hz tracking ticks (`REQ-MAP-051`) and preserving `getActiveThemeKey()` format.
  4. *Calibrated Light/AMOLED Dark `<hillshading>` XML Rules, Relocated `StorageAndControlsCard` Toggle & Compact Inline Status (`REQ-MAP-081.4`, refined in `ATT-10166`)*: All 6 bundled outdoor/minimal Mapsforge v5 XML themes (`outdoor_cycling_topo.xml`, `amoled_outdoor_dark.xml`, `outdoor_hiking_trail.xml`, `amoled_hiking_trail_dark.xml`, `minimal_course_light.xml`, `minimal_course_amoled.xml`) SHALL declare calibrated `<hillshading>` rules (dark shadow tint on Light themes; subtle cool highlight tint on AMOLED `#121212` Dark themes) layered after landuse and before water/contours/roads while keeping Period muted themes clutter-free (`REQ-MAP-073.5`). The Material 3 **3D Hillshading** (`3D-Schummerung`) `Switch` SHALL reside cleanly inside `StorageAndControlsCard` directly beneath the Render Theme (`OfflineMapThemeSettingsSection`) selector (with no standalone DEM management card or manual download/import/tile-list buttons), rendering a compact inline progress/cancel or error/retry row strictly when background elevation download is actively running or failed/cancelled with missing tiles, while keeping the quick toggle inside `OfflineMapBaseSourceSection` (Map Layers dropdown when Offline OSM is active and `.map` files are installed).
  5. *9-Language Localization Parity, Stress-Locale Ergonomics & Live Verification (`REQ-MAP-081.5`, refined in `ATT-10166`)*: All hillshading, storage breakdown, and inline DEM status strings SHALL achieve 100% 9-language parity across `values*/strings_offline_maps.xml` with zero decorative inline emojis, render cleanly without mid-word wrapping across `de`/`pl` `360.dp @ 1.3x`, pass `:app:detekt` (`0` findings), and pass live `emulator-5554` verification in `en` and `de` (including scrolled below-the-fold checks) with `read_file` screenshot inspection (`Rule 8.5`).
  6. *Automatic `.map`-Coupled Skadi SRTM1 `.hgt.gz` Download Engine & Garbage Collection (`REQ-MAP-081.6`, updated in `ATT-10168`, refined in `ATT-10166`)*: `OfflineDemTilePlanner`, `OfflineDemImporter.importGzipOrRawHgtStream`, and `OfflineDemDownloadWorker` (standard non-FGS `WorkManager` worker posting `NotificationManagerCompat` progress notification `8051` without `FOREGROUND_SERVICE_DATA_SYNC` / `setForeground()` and cancelling `8051` in `finally`) SHALL derive exact 1°×1° SRTM1 tile IDs (`<N|S><dd><E|W><ddd>`) covering installed `.map` bounding boxes, strictly validate HTTPS URLs against `elevation-tiles-prod.s3.amazonaws.com/skadi/<BAND>/<TILE>.hgt.gz`, cap single download batches at `<= 64` tiles (center-outward for oversized boxes), skip already-installed & cached-404 ocean tiles, tolerate HTTP `404` ocean tiles gracefully without failing the batch, enforce gzip-bomb `SRTM1` byte-length cap (`<= 25,934,402` B), `50 MiB` free-space margin, mid-stream cancellation, `fd.sync()`, and atomic `.tmp` -> `.hgt` rename, honor Wi-Fi-only preferences, automatically enqueue missing tiles on `.map` download/update completion (`OfflineMapDownloadWorker`) and on `OfflineMapsViewModel` load/refresh regardless of `hillshadingEnabled` (guarded against infinite re-enqueue loops after failure/cancel), and automatically garbage-collect unreferenced `.hgt` tiles on `.map` deletion (`OfflineMapRepository.deleteInstalledMap`) using exact unbounded bounding-box coverage (`OfflineDemTilePlanner.isTileCoveredByAnyBounds`) so shared border tiles remain intact while orphan tiles are deleted and removing the last `.map` deletes all `.hgt` tiles, cancels active DEM work, and clears cached ocean-404 IDs.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* `OfflineMapPreferences`, *When* toggling hillshading enabled/disabled and simulating cold restart, *Then* `KEY_HILLSHADING_ENABLED` persists cleanly without mutating `WorkoutBaseMapType`.
  • *Given* hillshading disabled OR zero `.hgt` files installed OR muted Period theme active, *When* reloading `MapsforgeOfflineTileProvider`, *Then* `OfflineHillshadingConfig` resolves to `null` with zero `HillsRenderConfig` creation or crash.
  • *Given* installed `.map` bounding boxes with `hillshadingEnabled = false` or `true`, *When* a `.map` download completes in `OfflineMapDownloadWorker` or `OfflineMapsViewModel.refresh()` loads missing tiles, *Then* `OfflineDemDownloadWorker` automatically enqueues missing non-ocean SRTM1 tiles without waiting for manual action, and valid `.hgt.gz` payloads decompress atomically to `.hgt` while HTTP `404` ocean tiles persist without failing the batch and caches invalidate immediately.
  • *Given* two neighboring `.map` regions `A` and `B` sharing border `.hgt` tile `T_shared` (plus exclusive `T_A` and `T_B`), *When* `A` is deleted, *Then* `T_A` is deleted automatically while `T_shared` and `T_B` remain; *When* `B` is deleted subsequently, *Then* `T_shared` and `T_B` are removed leaving `0 B` orphan `.hgt` files.
  • *Given* `OfflineMapsScreen` and Map Layers dropdown, *When* rendered in Light/Dark/AMOLED and stress locales (`en`/`de`/`pl` `360.dp @ 1.3x`), *Then* **3D Hillshading** sits cleanly inside `StorageAndControlsCard` beneath Render Theme, inline progress/cancel or retry renders only while active or failed/cancelled, no standalone DEM card / import button / tile list / Delete All exists, and 9/9 `TranslationParityTest` passes.
- **Invariants**: Zero new runtime permissions; zero DB migrations; zero `HgtCache` / thread allocation when disabled or empty; `hillsRenderConfig.interruptAndDestroy()` called on every reload/close; Period muted themes (`REQ-MAP-073.5`) remain hillshading-free; `ATT-10048` absent `.map`/theme import buttons and `ATT-10166` absent `.hgt` import/tile-list controls preserved; `OfflineDemDownloadWorker` isolated from `.map` FIFO queue; GC required-tile check never truncated by `MAX_TILES_PER_BATCH`; `SDK_INT == 0` plain-JVM safety; zero inline `Color(0x...)` outside `Color.kt`; 9-language localization parity.

### REQ-MAP-082: Sport-Specific Offline OSM Render Theme Hierarchy, Persistence, Auto-Detection & Map Integration (`ATT-10053`) [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-082`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `SportTypeDatabaseManager.java`, `EquipmentAndSportTypeDiscoveryManager.kt`, `SportTypesRepository.kt`, `LiveSportTypeDetector.kt`, `BANALServiceRepository.kt`, `OfflineMapRenderTheme.kt`, `OfflineMapPreferences.kt`, `OfflineMapThemeResolver.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineMapLayerSwitcher.kt`, `ATrainingTrackerMap.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `FullScreenWorkoutMapOverlay.kt`, `RouteOnMapScreen.kt`, `SegmentOnMapScreen.kt`, `ClimbOnMapScreen.kt`, `MapScreenWithTrack.kt`, `MapFragmentWithTrackViewModel.kt`, `TrackingMapState.kt`, `TrackingMapStateFlowBuilder.kt`, `SensorGridScreen.kt`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Multi-sport athletes using Offline OpenStreetMap need automatic sport-tailored map styles across Road (`MAPSFORGE_BIKER`), MTB (`HIKING_TRAIL`), Gravel (`CYCLING_GRAVEL`), and Run/Walk/Hike (`HIKING_TRAIL`) via a 3-tier resolution hierarchy (`SportType -> BSportType -> Global`), live sensor/equipment and movement-pattern auto-detection, stale-tile-free cache isolation, and a temporary session-only in-map quick override without manual friction (`ATT-10053`, Epic `ATT-8171`).
- **Description**:
  1. *`SportType.db` v5 Nullable `osmRenderTheme` Column, Smart Defaults & Repository Encapsulation (`REQ-MAP-082.1`)*: `SportTypeDbHelper.DB_VERSION` SHALL increment `4 -> 5`, symmetrically adding nullable `SportType.OSM_RENDER_THEME` (`"osmRenderTheme" text`, `NULL` = inherit from `BSportType`) in `onCreate()` and atomic idempotent `onUpgrade(oldVersion < 5 && newVersion >= 5)` (`SqliteSchemaUtils.addColumnIfNotExists`), seeding/backfilling Smart Defaults (`Bike` -> `"MAPSFORGE_BIKER"`, `MTB` -> `"HIKING_TRAIL"`, `Gravel` -> `"CYCLING_GRAVEL"`, leaving `Run`/`Walk`/`Hike`/`Other`/`Swim`/custom sports `NULL`) strictly on active non-placeholder rows where `osmRenderTheme IS NULL`, keeping `0` `.ui.*` imports in `banalservice/database/`, returning `null` from `getOsmRenderTheme(missingId)`, preserving `osmRenderTheme` on legacy 8-arg `updateSportType`, emitting `SportTypesRepository.notifySportTypesChanged()` on `updateOsmRenderTheme`, satisfying `Rule 62`/`Rule 64` `.attbackup` & schema parity, and encapsulating access via `SportTypesRepository`.
  2. *Tier 2 Per-`BSportType` Persistence & 3-Tier `OfflineMapThemeResolver` (`REQ-MAP-082.2`)*: `OfflineMapRenderTheme.safeValueOfOrNull(raw)` SHALL accept strictly the 6 `BUILT_IN_PRESETS` names (`null` for blank/unknown/`"INHERIT"`). `OfflineMapPreferences` SHALL persist nullable per-`BSportType` overrides (`BIKE`, `RUN`, `UNKNOWN`) in `"offline_map_prefs"` with Smart Defaults when absent (`BIKE -> CYCLING_GRAVEL`, `RUN -> HIKING_TRAIL`, `UNKNOWN -> null`) and explicit `"INHERIT"` sentinel when cleared to `null`. `OfflineMapThemeResolver.resolveRenderTheme(context, sportTypeId, bSportType)` SHALL resolve strictly **Tier 1 (`SportType`) -> Tier 2 (`BSportType`, ignoring `CONFLICT`) -> Tier 3 (Global `OfflineMapPreferences.getRenderTheme`, default `CYCLING_GRAVEL`)**, with off-main-thread cached Compose observation invalidated on `SportTypesRepository.sportTypesChanged`.
  3. *Live Tracking Sensor/Equipment & Movement-Pattern Auto-Detection (`REQ-MAP-082.3`)*: `LiveSportTypeDetector` and `BANALServiceRepository` SHALL expose `activeSportTypeId: StateFlow<Long?>` reacting to `SPORT_TYPE_CHANGED_BY_USER_INTENT`, `activeRemoteDevicesIds`, `bSportType`, `EquipmentRepository.equipmentLinksChanged`, and `SportTypesRepository.sportTypesChanged` (returning user-locked `sportTypeId`, else uniquely linked sensor/equipment `sportTypeId` via `EquipmentAndSportTypeDiscoveryManager`, else `null` for unlinked/ambiguous sensors or pure `KinematicSportTypeDiscriminator` movement-pattern `BSportType` inference so Tier 2 applies cleanly), wired into `TrackingMapState`, `TrackingMapStateFlowBuilder` (`Rule 39`), `SensorGridScreen`, and `MapFragmentWithTrackViewModel`.
  4. *Map Surface Integration & Tile Provider/Cache Key Isolation (`REQ-MAP-082.4`)*: `ATrainingTrackerMap` and `MapDetailLayout` SHALL resolve sport-specific themes across Live Tracking, Workout Aftermath (`TrackOnMapScreen`, `WorkoutDetailTabbedContent`, `FullScreenWorkoutMapOverlay`), Routes (`RouteOnMapScreen`), Segments (`SegmentOnMapScreen`), Climbs (`ClimbOnMapScreen`), and General Map (`MapScreenWithTrack`), while `InteractivePeriodMap` retains its isolated muted slot (`REQ-MAP-073.5`) and sport-less/multi-sport non-muted maps resolve to Tier 3 Global. `MapsforgeOfflineTileProvider.packTileKey` SHALL isolate cache keys by `(x, y, zoom, isMuted, themeOrdinal, isDark, hasHillshading)` (bits `56..62`); `OfflineMapTileProviderManager.getOrCreateProvider`/`syncRenderTheme` SHALL accept `renderTheme: OfflineMapRenderTheme?` with `O(1)` steady-state 1-Hz no-op (`REQ-MAP-051`); `OfflineBaseTileOverlay` SHALL gate initial mount on `isThemeReady`.
  5. *Session-Only In-Map `OfflineMapLayerSwitcher` Style Override (`REQ-MAP-082.5`)*: When Offline OSM is active with `>= 1` `.map` installed and `onSelectRenderTheme != null`, `OfflineMapBaseSourceSection` / `OfflineMapDropdownSourceBlock` / `CockpitMapLayersButton` SHALL expose a compact collapsible inline 6-preset selector with localized *"This session only"* hint that overrides strictly the active map session without mutating `SportType.db`, `BSportType`, or Global preferences.
  6. *9-Language Parity, Architecture Conformance & Visual Quality (`REQ-MAP-082.6`)*: New session-style localization string(s) SHALL maintain 9/9 parity in `values*/strings_offline_maps.xml` with zero emojis, zero mid-word wrapping at `360.dp @ 1.3x` (`de`/`pl`, `Rule 8.5`), zero inline `Color(0x...)` outside `Color.kt`, all files within LoC caps, `0` Detekt findings, and synchronized SWE.2 registration in `docs/architecture.md`.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* a freshly migrated or new v5 installation with default settings, *When* resolving OSM render themes for `Bike`, `MTB`, `Gravel`, `Run`, `Walk`, `Hike`, and `Other`, *Then* they resolve to `MAPSFORGE_BIKER`, `HIKING_TRAIL`, `CYCLING_GRAVEL`, `HIKING_TRAIL`, `HIKING_TRAIL`, `HIKING_TRAIL`, and `CYCLING_GRAVEL`, and `NULL` overrides inherit Tier 2 -> Tier 3.
  • *Given* live tracking with Offline OSM enabled, *When* a linked sensor/equipment detects `MTB` OR movement-pattern detection infers `BSportType.RUN`, *Then* the live map automatically switches to `HIKING_TRAIL` without stale tile bleed.
  • *Given* a saved `Bike` workout (`MAPSFORGE_BIKER`) and a `Run` route (`HIKING_TRAIL`), *When* opening Aftermath, Routes, Segments, Climbs, and Period Map, *Then* each single-sport screen renders with its resolved theme while multi-sport/sport-less maps resolve to Global (or Period muted theme).
  • *Given* a `Bike` map (`MAPSFORGE_BIKER`), *When* switching OSM style to `MINIMAL_COURSE` via `OfflineMapLayerSwitcher`, *Then* the current session renders `MINIMAL_COURSE` while reopening or inspecting `SportType.db`/`OfflineMapPreferences` shows persisted defaults unchanged.
- **Invariants**: Zero `DROP TABLE`; `SYSTEM_SPORT_ID_THRESHOLD = 5L`; `onDowngrade` throws `SQLiteException`; `Rule 62`/`64` parity; `0` upward `.ui.*` imports in `banalservice/database/` & `0` unallowlisted UI DB callers; `===` tile-provider stability & `<= 16–32 MiB` LRU ceiling; Period muted slot & `WorkoutBaseMapType` orthogonality preserved; `SDK_INT == 0` plain-JVM safety; 9/9 locale parity.

### REQ-MAP-083: High-Contrast Route & Known Location Preview Rendering with Muted Offline OSM Tiles, Cased Strokes, Compact Start/End Dots & Compact Attribution [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-083`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `OfflineOsmPreviewCanvas.kt`, `OfflineOsmAttributionBadge.kt`, `PathPreviewMap.kt`, `KnownLocationsScreen.kt`, `WorkoutClusterComponents.kt`, `MapUtils.kt`, `Color.kt`, `ImportBackupTabsScreen.kt`, `values/strings_offline_maps.xml`
- **Localization Parity**: Non-translatable `offline_map_osm_attribution_compact` (`© OpenStreetMap`, `translatable="false"`) in `values/strings_offline_maps.xml` alongside existing 9-locale `offline_map_osm_attribution`
- **Rationale**: Compact route preview cards (`PathPreviewMap`, `ATT-10429`) and `Lieblingsorte` location cards (`KnownLocationsScreen`, `ATT-10457`) over full-saturation Offline OpenStreetMap tiles previously suffered from visually dominant highway/label clutter, thin raw-pixel uncased route lines, oversized teardrop pins obscuring route geometry, and truncated full-width attribution pills (Epic `ATT-8171`; Chesterton's Fence refinement complementing `REQ-MAP-078` and `REQ-UI-2789.3` without adding new Mapsforge XML themes or altering `ATT-10054`/`ATT-10055` sport theme resolution).
- **Description**:
  1. *Light-Mode Offline OSM Preview Tile Muting (`REQ-MAP-083.1`)*: When rendering route previews (`PathPreviewMap`) or `Lieblingsorte` location card thumbnails (`KnownLocationsScreen`) over Offline OpenStreetMap base tiles in Light mode, the system SHALL desaturate base tiles to approximately 30% saturation and overlay a 25%–30% light surface wash scrim beneath foreground overlays (route geometry, geofence circle, and centered heart marker) while keeping `OfflineOsmPreviewCanvas` defaulting to `muteBaseTiles = false` so `PeriodSummaryCard` (dedicated `period_muted_*.xml` slot) and opt-in callers remain unaffected.
  2. *Dark and AMOLED Offline OSM Preview Tile Muting (`REQ-MAP-083.2`)*: When rendering route previews (`PathPreviewMap`) or `Lieblingsorte` location card thumbnails (`KnownLocationsScreen`) over Offline OpenStreetMap base tiles in Dark or AMOLED mode, the system SHALL desaturate base tiles to approximately 45% saturation and overlay a 15%–20% dark canvas dim scrim beneath foreground overlays so dark map tiles retain high contrast without light-gray washout.
  3. *Density-Scaled Cased Route Polylines and Cluster Heatmap Legibility (`REQ-MAP-083.3`)*: Across both Offline OpenStreetMap and Google Maps route preview backends, the system SHALL render primary and authoritative preview routes as density-scaled 3.5–4.0 dp core strokes over a contrasting 2.5–3.0 dp wider casing (white in Light mode, deep dark in Dark and AMOLED mode) while rendering secondary multi-track cluster heatmap overlays at 0.35–0.40 alpha beneath the authoritative route.
  4. *Compact Circular Start/End Endpoint Dots and Mid-Route Apex Pin Omission (`REQ-MAP-083.4`)*: Across both Offline OpenStreetMap and Google Maps route preview backends, the system SHALL render Start and End preview endpoints as compact 7–8 dp circular dots (green Start, red End) with a 1.5–2.0 dp contrasting ring and omit the default mid-route maximum-distance apex teardrop pin while preserving interactive lap-split and lap-boundary sheet handles.
  5. *Compact ODbL OpenStreetMap Attribution on Previews vs. Full-Screen Maps (`REQ-MAP-083.5`)*: On compact Offline OpenStreetMap previews, the system SHALL render `© OpenStreetMap` at 8.5 sp in the bottom-right corner without ellipsis truncation, while full-screen interactive Offline OpenStreetMap maps retain the full localized contributor attribution text.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* Offline OSM is active in Light mode on any `PathPreviewMap` surface (`Lieblingsstrecken`, Workouts, Routes, Milestones, preview sheets), *When* the preview renders over Mapsforge tiles, *Then* base tiles are desaturated (~30% saturation) with a 25%–30% light wash scrim, primary/authoritative routes draw as 3.5–4.0 dp cased polylines over white casing, Start/End render as 7–8 dp ringed dots with no obstructing mid-route apex teardrop pin, and `© OpenStreetMap` renders cleanly in the bottom-right corner.
  • *Given* Offline OSM is active in Dark or AMOLED mode, *When* `PathPreviewMap` renders, *Then* base tiles apply gentler ~45% saturation + 15%–20% dark dim with a deep dark route casing and high-contrast route stroke without gray washout.
  • *Given* Offline OSM is active on `KnownLocationsScreen` (`Lieblingsorte`) in Light, Dark, or AMOLED mode, *When* a covered location card thumbnail renders, *Then* base tiles apply the matching `muteBaseTiles = true` theme-aware desaturation and scrim beneath the crisp unmuted geofence circle, centered heart pin, and compact `© OpenStreetMap` badge while remaining isolated from `PeriodSummaryCard`'s `period_muted_*.xml` provider slot.
  • *Given* Google Maps fallback (`PathPreviewLiveMap`) is active, *When* `PathPreviewMap` renders, *Then* routes and Start/End markers use matching dp-scaled cased polylines and compact circular dots while interactive lap-split and lap-boundary sheet handles remain visible.
  • *Given* `OfflineOsmAttributionBadge(compact = true)` on `PathPreviewMap` and `KnownLocationsScreen` vs. `compact = false` on full-screen `ATrainingTrackerMap`, *When* rendered, *Then* compact previews display untruncated `© OpenStreetMap` at `8.5 sp` while full-screen maps retain full localized `offline_map_osm_attribution`.
  • *Given* `OfflineOsmPreviewCanvas` called without `muteBaseTiles` (e.g., `PeriodSummaryCard`), *When* rendered, *Then* `muteBaseTiles` defaults to `false` preserving existing tile rendering.
- **Invariants**: Preserves `ATT-10054`/`ATT-10055` sport theme resolution, `muteBaseTiles = false` default on `OfflineOsmPreviewCanvas`, `compact = false` default on `OfflineOsmAttributionBadge`, full-screen `ATrainingTrackerMap` teardrop pins and full localized attribution, `PathPreviewMap` public signature and Lite Mode (`liteMode(true)`), interactive `CreateLapOnMapSheet`/`MoveLapBoundaryOnMapSheet` handles, centralized `TTColor` tokens, and 9-locale `TranslationParityTest` compliance.

### REQ-MAP-084: Sport-Specific Offline OSM Map Style Configuration UI in `EditSportTypeDialog` and `OfflineMapsScreen` [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-084`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `SportTypeRow.kt`, `SportTypeDatabaseManager.java`, `SportTypesRepository.kt`, `SportTypeViewModel.kt`, `EditSportTypeDialog.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineMapSportStylesSection.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `values*/strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Following `ATT-10053` (`REQ-MAP-082`), athletes need discoverable, intuitive UI controls to inspect and edit the 3-tier Offline OSM render theme hierarchy (`SportType -> BSportType -> Global`) both inside `EditSportTypeDialog` when editing a single sport and inside a centralized hierarchical table in `OfflineMapsScreen` (`ATT-10054`, Epic `ATT-8171`).
- **Description**:
  1. *`EditSportTypeDialog` OSM Map Style Selector (`REQ-MAP-084.1`)*: `EditSportTypeDialog` SHALL expose an **Offline Map Style** selector for all sport types (both editable custom sports and locked default sports `Bike`, `Run`, and `Other`) offering *"Inherit from `<BSportType>` (`<Effective Theme Name>`)"* (`NULL` override) plus all 6 built-in presets, dynamically updating the inherited preview label when `BSportType` changes inside the dialog and persisting the chosen override on save while preserving `gcSubSport`.
  2. *`OfflineMapsScreen` Sport Map Styles Hierarchy (`REQ-MAP-084.2`)*: `OfflineMapsScreen` SHALL provide a **Sport Map Styles** configuration section containing the **Global Fallback** selector at the top (retaining all 6 built-in presets and automatic Light/Dark summary) followed by a hierarchical grouped list organized by `BSportType` (`BIKE`, `RUN`, `UNKNOWN`/`OTHER`), where each `BSportType` header edits its Tier-2 fallback (*"Inherit Global (`<Global Theme>`)"* or preset) and each nested active `SportType` row visually distinguishes *Inherited* vs. *Explicit Override* with inline editing.
  3. *Reactive Bidirectional Sync & Inheritance Cascade (`REQ-MAP-084.3`)*: `OfflineMapsScreen` and `EditSportTypeDialog` SHALL observe reactive theme and sport-type change streams so edits made on either screen immediately reflect on the other and modifying a `BSportType` or Global fallback immediately cascades to all inheriting child `SportType` rows without manual refresh.
  4. *9-Language Localization Parity & Stress-Locale Ergonomics (`REQ-MAP-084.4`)*: All new labels, inheritance format strings, and Inherited/Override badges SHALL maintain 9/9 localization parity in `values*/strings_offline_maps.xml` with indexed positional format specifiers (`%1$s`, `%2$s`), zero inline emojis, and zero mid-word wrapping or horizontal overflow across `en`/`de`/`pl` at `360.dp` width and `1.3x` font scale.
  5. *Backwards Compatibility & Persistence Preservation (`REQ-MAP-084.5`)*: Saving sport-type edits without altering map style semantics SHALL preserve existing `SportType.db` v5 schema compatibility and legacy `gcSubSport`-only persistence without requiring a database schema migration.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* the user opens `EditSportTypeDialog` for `MTB`, *When* they view and change the Offline Map Style dropdown (either to an explicit preset or back to *"Inherit from Bike (`<Effective Theme>`)"*) and save, *Then* the updated preference is persisted to `SportType.db` and immediately reflected in the `OfflineMapsScreen` hierarchy table; changing `BSportType` inside the dialog immediately updates the inherited preview label.
  • *Given* the user opens `OfflineMapsScreen`, *When* they view the Sport Map Styles section, *Then* they see the Global fallback plus a hierarchy grouped by `BSportType` (`Bike`, `Run`, `Other`) with nested `SportType` rows clearly distinguishing *Inherited* vs. *Override*, and can edit Global, `BSportType`, and `SportType` styles directly inline.
  • *Given* `Run` inherits from `BSportType.RUN`, *When* the user changes `BSportType.RUN`'s fallback style in `OfflineMapsScreen` from `HIKING_TRAIL` to `MINIMAL_COURSE`, *Then* the `Run` row immediately updates its displayed inherited style to `MINIMAL_COURSE` without manual refresh.
- **Invariants**: `SportType.db` remains v5 (`0` schema migration); `updateSportTypeWithGcSubSport` preserves `osmRenderTheme`; `OfflineMapLayerSwitcherTestTags.THEME_DROPDOWN*` & `THEME_AUTO_SUMMARY` and `StorageAndControlsCard` hillshading placement preserved; `Other` (`BSportType.UNKNOWN`) always ordered last (`docs/design_guidelines.md §1.2`); `0` nested `ElevatedCard`s; `0` hardcoded `Color(0x...)`; 9/9 `TranslationParityTest` parity.

### REQ-MAP-085: Sport-Specific Offline OSM Render Themes on Map Preview Cards with Bounded Multi-Theme LRU (`ATT-10055`) [Verified]
- **Tests**: `TST-MAP-085`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `BoundedRenderThemePool.kt`, `PathPreviewMap.kt`, `OfflineOsmPreviewCanvas.kt`, `OfflineOsmPreviewTileCache.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `MapMemoryTrimHelper.kt`, `WorkoutSummary.kt`, `RouteItem.kt`, `WorkoutClusterComponents.kt`, `WorkoutClusterSplitSheet.kt`, `CropWorkoutModels.kt`, `CropWorkoutViewModel.kt`, `CropWorkoutScreen.kt`, `CreateLapOnMapSheet.kt`, `MoveLapBoundaryOnMapSheet.kt`, `TrackOnMapScreen.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: After full-screen maps adopted sport-specific Offline OSM render themes (`ATT-10053`, `ATT-10054`), list and summary map preview cards (`PathPreviewMap` / `OfflineOsmPreviewCanvas` across Workouts, Routes, Clusters, and Workout Edit previews) must also resolve each item's effective sport theme while strictly bounding Mapsforge render-theme and bitmap cache memory during rapid mixed-sport list scrolling (`ATT-10055`, Epic `ATT-8171`).
- **Description**:
  1. *Sport-Specific Preview Theme Resolution & Caller Wiring (`REQ-MAP-085.1`)*: `PathPreviewMap` SHALL accept optional `sportTypeId: Long? = null` and `bSportType: BSportType? = null` (inferring `bSportType` from `path?.bSportType ?: paths.firstOrNull()?.bSportType` when omitted), resolve each card's effective `OfflineMapRenderTheme` reactively off the main thread via `rememberResolvedOfflineRenderTheme` (holding `isThemeReady = false` during cold asynchronous background lookup per `Rule 82`), and receive `sportTypeId` / `bSportType` from all sport-bearing preview callers (`WorkoutPathPreviewMap` / `WorkoutSummary` / `MilestoneShowcaseComponents`, `RouteItem`, `WorkoutClusterComponents`, `WorkoutClusterSplitSheet`, `CropWorkoutScreen`, `CreateLapOnMapSheet`, `MoveLapBoundaryOnMapSheet`, `ImportBackupTabsScreen`) while preserving `PeriodSummaryCard`'s isolated muted slot (`REQ-MAP-073.5`) and `KnownLocationsScreen`'s Tier-3 Global fallback resolution.
  2. *Theme-Isolated Decoded Preview Tile Cache (`REQ-MAP-085.2`)*: `OfflineOsmPreviewTileCache` (`DecodedPreviewTileKey`) and `OfflineOsmPreviewCanvas` SHALL key decoded `RGB_565` preview tiles by `(providerId, revision, renderTheme, isDark, x, y, zoom, isMuted)` while retaining the `4 MiB` low-RAM / `8 MiB` standard byte ceiling and revision fencing, guaranteeing zero tile collision or visual bleed-through between cards rendered with distinct sport themes over overlapping coordinates.
  3. *Bounded Multi-Theme Render-Theme LRU Pool & Zero Ping-Pong (`REQ-MAP-085.3`)*: `MapsforgeOfflineTileProvider` (`MapsforgeVectorTileEngine`) SHALL support multi-theme preview tile rendering over its single shared `MultiMapDataStore` / `DatabaseRenderer` / `ByteBoundedTileLruCache` without triggering `provider.reload()` ping-pong across mixed-sport lists, retaining at most `3` secondary compiled `RenderThemeFuture` instances on standard devices and `2` on low-RAM (`< 256 MB` / `isLowRamDevice`) devices inside a reference-counted LRU pool (`BoundedRenderThemePool`), reusing the primary `RenderThemeFuture` when a card matches the active primary theme, and releasing evicted `RenderThemeFuture` handles via `decrementRefCount()` safely once in-flight renders complete.
  4. *Memory-Pressure Eviction & Non-Blocking Trim (`REQ-MAP-085.4`)*: `MapMemoryTrimHelper.trimMemory(level)` (for `TRIM_MEMORY_RUNNING_LOW`, `TRIM_MEMORY_RUNNING_CRITICAL`, `>= TRIM_MEMORY_UI_HIDDEN`) and `MapMemoryTrimHelper.onLowMemory()` SHALL evict `OfflineOsmPreviewTileCache`, `OfflineOsmPreviewMarkerCache`, `MapsforgeOfflineTileProvider`'s compressed PNG LRU, and all retained secondary preview `RenderThemeFuture` instances without blocking the Android Main Thread (`REQ-STB-027.3`) and without closing open `.map` handles or breaking singleton provider identity.
- **Acceptance Criteria (Given-When-Then)**:
  • *Given* Offline OSM is enabled and a workout list contains both a `Bike` workout (`MAPSFORGE_BIKER`) and a `Run` workout (`HIKING_TRAIL`), *When* the user views the list, *Then* each card's preview renders with its own resolved OSM render theme without tile bleed-through between cards.
  • *Given* a mixed-sport list with items spanning 4+ distinct OSM render themes, *When* the user scrolls rapidly through the list, *Then* active render-theme instances stay within the bounded LRU cap (`<= 3` standard / `<= 2` low-RAM), `MapMemoryTrimHelper` releases cached preview tiles and secondary render themes under memory pressure, and no OOM or crash occurs.
- **Invariants**: `PeriodSummaryCard` muted slot (`REQ-MAP-073.5`) & `KnownLocationsScreen` global fallback untouched; single `MultiMapDataStore` per standard provider (zero `.map` FD duplication); `OfflineOsmPreviewTileCache` `4/8 MiB` cap & revision fencing preserved; `OfflineOsmPreviewCanvas` async Light<->Dark anti-flash contract preserved; zero Main-Thread SQLite I/O (`Rule 82`); zero new string keys needed; `<= 1,500` LoC/file; `0` Detekt / `Color(0x...)` violations.

---

## Change History

| Version | Date | Author | Ticket | Summary of Changes |
| :--- | :--- | :--- | :--- | :--- |
| `1.0.0` | 2026-11-17 | AI Agent (`ATT-8164`) | `ATT-8164` | Added standardized `DOC-REQ-MAPS` work-product control header and Change History. |
| `1.0.2` | 2026-11-18 | AI Agent (`ATT-8201`) | `ATT-8201` | Linked refined `REQ-*` entries in-place to net-new `SYSREQ-TRK-007..013` and `SYSREQ-DEX-007..008`. |
| `1.0.3` | 2026-11-18 | AI Agent (`ATT-8736`) | `ATT-8736` | Added `REQ-MAP-068` (`[Planned]` $\rightarrow$ `[Implemented]` in Stage 4: `PathPreviewMap.kt`, `WorkoutSummary.kt`). |
| `1.0.4` | 2026-11-18 | AI Agent (`ATT-8736`) | `ATT-8736` | Promoted `REQ-MAP-068` to `[Verified]` in Stage 5 (`PathPreviewMapBoundsTest`, `WorkoutSummaryMapMemoizationTest`, emulator UI check). |
| `1.0.5` | 2026-11-18 | AI Agent (`ATT-8080`) | `ATT-8080` | Refined and verified (`[Verified]`) `REQ-MAP-011` and `REQ-MAP-012` for `TrackType.ATT_FUSED`, alias-aware GPS/Fused lookup, `TrackType.NETWORK` removal, and peek bottom-sheet `Layers` wiring. |
| `1.0.6` | 2026-11-19 | Lane A Flash (`ATT-8324`, `--as agent1`) | `ATT-8324` | Promoted `REQ-MAP-017` to `[Verified]` in Stage 5 following `TST-PERF-001` 520-workout memory & vertex-budget verification (`PeriodsRepositoryMemoryTest`, `PeriodVertexBudgetTest`). |
| `1.0.7` | 2026-11-20 | Lane A Flash (`ATT-8330`, `--as agent1`) | `ATT-8330` | Promoted 3 unblocked map/navigation requirements (`REQ-MAP-007`, `REQ-MAP-010`, `REQ-MAP-013`) to `[Verified]` (Gate 4 `3e20473b`, `Rule 7.5`). |
| `1.0.8` | 2026-11-23 | Lane 1 Author (`ATT-8133`, `--as agent1`) | `ATT-8133` | Added `REQ-GEO-003` (`GeoMath` polyline projection & elevation-gain consolidation, `RouteAutoDetector` $\cos(\phi)$ fix, read-only `getClusterScores`, lightweight rename sync). |
| `1.0.9` | 2026-11-24 | Lane 1 Author (`ATT-9029`, `--as agent1`) | `ATT-9029` | Added & verified (`[Verified]`) `REQ-MAP-069` for full-screen workout map mode with spatial overlays, base-map type toggles, DataStore persistence, 9-language localization, and live `emulator-5554` verification. |
| `1.0.10` | 2026-11-24 | Lane 1 Author (`ATT-9029`, `--as agent1`) | `ATT-9029` | Refined `REQ-MAP-069.3` after Stage 6 BOUNCE 1/5: theme-aware unset base-map default (`NORMAL` in Dark/AMOLED per `REQ-MAP-021`, `TERRAIN` in Light), inherited host `MaterialTheme`, reactive cold-start climbs/locations hydration, and non-`BEST` fallback technical track toggleability. |
| `1.0.11` | 2026-11-24 | Lane 2 Author (`ATT-9030`, `--as agent1`) | `ATT-9030` | Added & verified (`[Verified]`) `REQ-MAP-070` for collapsible metric scrubber graph, dynamic metric selector, live floating scrub readout pill, bidirectional Workout Details scrub sync, 9-language localization, and live `emulator-5554` verification. |
| `1.0.13` | 2026-11-25 | Lane 3 Author (`ATT-8175`, `--as agent1`) | `ATT-8175` | Added `REQ-MAP-071` (`[Planned]`) specifying Mapsforge `0.25.0` on-device vector `TileProvider`, orthogonal `MapBaseSource`, `ATrainingTrackerMap` `MapType.NONE` + `TileOverlay(zIndex = -100f)` integration, OSM attribution, and `PathPreviewMap` Lite-Mode invariance. |
| `1.0.14` | 2026-11-25 | Lane 3 Author (`ATT-8175`, `--as agent1`) | `ATT-8175` | Promoted `REQ-MAP-071` to `[Verified]` following `71/71` targeted Tier 1 unit/Compose/ProGuard/localization/architecture PASS and live `emulator-5554` Light & Dark visual verification (`monaco.map`, `NoOpMapsforgeTileCache`, HiDPI scale normalization, `Alignment.BottomEnd` watermark clearance). |
| `1.0.15` | 2026-11-25 | Lane 3 Author (`ATT-8174`, `--as agent1`) | `ATT-8174` | Added `REQ-MAP-072` (`[Planned]`) specifying Offline Maps Manager (`OfflineMapHeaderParser`, `OfflineMapCatalog`, `OfflineMapRepository`, `OfflineMapDownloadWorker`, `OfflineMapsScreen`, scoped `maps/` storage, SAF import, and Map Settings / Map Layers entry points). |
| `1.0.16` | 2026-11-25 | Lane 3 Author (`ATT-8174`, `--as agent1`) | `ATT-8174` | Promoted `REQ-MAP-072` to `[Verified]` following `70/70` targeted unit/Robolectric/Compose/contract/localization/architecture PASS and live `emulator-5554` Light & Dark visual verification (`monaco.map` binary header parsing, scoped `maps/` storage, zero Drawer entry). |
| `1.0.17` | 2026-11-25 | Lane 2 Author (`ATT-8173`, `--as agent1`) | `ATT-8173` | Added & verified (`[Verified]`) `REQ-MAP-073` specifying bundled Cycling/Topo & AMOLED Dark Mapsforge v5 XML render themes, XXE-safe SAF custom XML import, reactive Light/Dark hot-swap, and 2-tap orthogonal in-map base-layer switcher across all map surfaces (`75/75 PASS` + 4 live `emulator-5554` Light/Dark/Theme screenshots). |
| `1.0.18` | 2026-11-25 | Lane 2 Author (`ATT-8172`, `--as agent1`) | `ATT-8172` | Added & verified (`[Verified]`) `REQ-MAP-074` specifying pure-JVM O(N) pre-ride route offline map coverage evaluation, greedy set-cover missing-region catalog matching, zero-nagging gating, and non-blocking 1-tap download banners/chips across route & pre-ride surfaces (`78/78 PASS` + 3 live `emulator-5554` Light/Dark screenshots). |
| `1.0.19` | 2026-11-25 | Lane 3 Author (`ATT-9716`, `--as agent1`) | `ATT-9716` | Refined & verified (`[Verified]`) `REQ-MAP-069` (and aligned `REQ-MAP-073.3`): streamlined full-screen workout map `WorkoutMapLayersSheet` to optional technical track sources only (`GPS`, `Google Fused`, `ATT Fused`), always showing the recorded primary track and Workout Details spatial overlays/base-map (`TERRAIN` light / dark-styled `NORMAL`), hiding the Layers button cleanly when no optional technical tracks exist (`46/46 PASS` + 3 live `emulator-5554` Light/Dark screenshots inspected via `read_file`). |
| `1.0.20` | 2026-11-26 | Lane 3 Author (`ATT-9773`, `--as agent1`) | `ATT-9773` | Refined & verified (`[Verified]`) `REQ-MAP-072.2` (`OfflineMapDownloadQueue`, `OfflineMapDownloadWorker`, `OfflineMapsViewModel`, `OfflineMapsScreen`, 9-locale `offline_maps_status_waiting_in_queue`): serialized regional downloads strictly 1-at-a-time in a persistent FIFO queue with isolated per-region cancellation, immediate OkHttp `Call` abort, and `Queued…` vs `Downloading…` UI state (`98/98 PASS` + live `emulator-5554` Light `en` & Dark `de` screenshots inspected via `read_file`). |
| `1.0.21` | 2026-11-27 | Lane 3 Author (`ATT-9773`, `--as agent1`) | `ATT-9773` | Healed Stage 6 Bounce 1/5 in `REQ-MAP-072.2`: cancelled `WorkManager` unique work before active OkHttp abort with `Cancelled` classification, preserved `active` queue slot across `isStopped` constraint-loss/preemption stops, healed stale missing `active.workId` past 10 s grace window, and passed post-reconciliation snapshot to `OfflineMapsViewModel` (`101/101 PASS` + clean active-cancel `emulator-5554` verification). |
| `1.0.22` | 2026-11-27 | Lane 3 Author (`ATT-9772`, `--as agent1`) | `ATT-9772` | Refined & verified (`[Verified]`) `REQ-MAP-073` (`REQ-MAP-073.2`..`REQ-MAP-073.4`): removed manual `Auto`/`Cycling`/`AMOLED` style picker from both in-map Base Layer Switcher and `OfflineMapsScreen`, restricted `OfflineMapRenderTheme` to `AUTO`/`CUSTOM` with safe legacy enum upgrade migration and automatic Light/Dark + tracking-tab `CockpitThemeMode.ALWAYS_DARK` following, preserved optional SAF custom XML binary toggle in `OfflineMapsScreen`, cleaned unused strings across 9 locales (`115/115 PASS` + 5 live `emulator-5554` Light `en` & Dark `de` screenshots inspected via `read_file`). |
| `1.0.23` | 2026-11-28 | Lane 1 Author (`ATT-9822`, `--as agent1`) | `ATT-9822` | Refined & verified (`[Verified]`) `REQ-MAP-071.2` for capability-gated `512x512 px` HiDPI Mapsforge tile rendering (`density >= 2.0f && !isLowRamDevice && memoryClass >= 256 && totalMem >= 4 GiB`, clean `256x256` fallback), normalized `userScaleFactor`, `64 KiB` HiDPI PNG buffer tuning, and dynamic `memoryClass`-bounded `ByteBoundedTileLruCache` (`4–16 MiB` standard / `<= 8 MiB` low-RAM / `24–32 MiB` HiDPI `512x512`; `107/107 PASS` across 12 targeted suites + live `emulator-5554` smoke). |
| `1.0.23` | 2026-11-27 | Lane 2 Author (`ATT-9771`, `--as agent1`) | `ATT-9771` | Refined & verified (`[Verified]`) `REQ-MAP-072` (`REQ-MAP-072.2`, `REQ-MAP-072.4`): added dynamic cached HTTPS directory browsing (`OfflineMapDirectoryBrowser`) for full worldwide Mapsforge v5 coverage (incl. China, all of France/Italy/Spain/UK/Canada/Brazil/Russia/50 US states) with 24 h JSON disk cache and static fallback, collapsible localized alphabetical country grouping (`OfflineMapCountryGroup`), authentic GPS-first -> device `Locale` fallback prioritization (`MapInitialLocationResolver.resolveAuthenticLocationOrNull`), and 9-locale parity (`108/108 PASS` + live `emulator-5554` `en` Light & `de` Dark screenshots inspected via `read_file`). |
| `1.0.24` | 2026-11-27 | Lane 2 Author (`ATT-9770`, `--as agent1`) | `ATT-9770` | Added `[Planned]` sub-requirement `REQ-MAP-072.5` specifying resumable HTTP `Range` (`206`/`200`/`416`) `.part` + `.part.meta` persistence across transient interruptions, bounded exponential `Result.retry()` preserving `OfflineMapDownloadQueue` active slots, explicit cancel/terminal cleanup, and `FOREGROUND_SERVICE_TYPE_DATA_SYNC` foreground `WorkManager` execution. |
| `1.0.25` | 2026-11-27 | Lane 2 Author (`ATT-9770`, `--as agent1`) | `ATT-9770` | Promoted `REQ-MAP-072.5` to `[Verified]` (`OfflineMapPartialDownloadStore`, `OfflineMapDownloadWorker`, `OfflineMapDownloadQueue`, `AndroidManifest.xml`, 9-locale notification strings) following 10 targeted unit/Robolectric/manifest/localization/contract suites PASS and live Android 15 `emulator-5554` `dataSync` FGS download of `monaco.map` (`354,495` bytes, `notificationType: 1`, zero leftovers/errors). |
| `1.0.27` | 2026-11-28 | Lane 1 Author (`ATT-9806`, `--as agent1`) | `ATT-9806` | Refined & verified (`[Verified]`) `REQ-MAP-072.4` (`OfflineMapsViewModel`, `OfflineMapsScreen`, `OfflineMapsCatalogComponents`, 9-locale `strings_offline_maps.xml`): explicit collapse override (`collapsedCountryKeys` / `isCountryGroupExpanded`) so prioritized user region (`Deutschland`) and active-download/search groups collapse reliably on 1 tap, cohesive M3 expanded accordion hierarchy (`secondaryContainer` header, circular `primary` `ExpandLess` badge, `0.dp`-seam `surfaceContainerLow` child group with `3.dp` `primary` rail, zero nested cards), and truthful pre-expand unloaded subfolder subtitles (`Regionen · Tippen zum Laden` instead of misleading `"1+"`), verified via `133/133` targeted unit tests + 6 live `emulator-5554` `de` Light & `en` Dark screenshots inspected via `read_file`. |
| `1.0.29` | 2026-11-28 | Lane 1 Author (`ATT-9849`, `--as agent1`) | `ATT-9849` | Removed contradictory `Derived (SW-only) — Refining` prefix on `REQ-MAP-069` and `REQ-MAP-070` so both cleanly declare `SYSREQ-TRK-004` without double-counting in `TST-PRO-103.2`. |
| `1.0.30` | 2026-12-02 | Lane 2 Author (`ATT-9853`, `--as agent1`) | `ATT-9853` | Added and verified `REQ-MAP-071.6` (`[Verified]`) extending Offline OSM base-map parity via shared `OfflineBaseMapHelper` with target coverage fallback to `EditKnownLocationDialog`, `ManualClusterScreen`, and `LapEditBottomSheet` (`959/959` targeted unit/Compose tests PASS, `:app:detekt` PASS, and 4 live `emulator-5554` Light/Dark/fallback screenshots inspected via `read_file`). |
| `1.0.31` | 2026-12-02 | Lane 2 Author (`ATT-9851`, `--as agent1`) | `ATT-9851` | Added `REQ-MAP-078` (`[Planned]`) and refined `REQ-MAP-071.5` (Chesterton's Fence) specifying zero-OpenGL Offline OSM tile-stitched previews (`OfflineOsmPreviewProjection`, `OfflineOsmPreviewTileCache`, `OfflineOsmPreviewCanvas`) in `PathPreviewMap` with reusable `ATT-9852` viewport/overlay API, coverage fallback, Light/Dark theme hot-swap, and `MapMemoryTrimHelper` eviction. |
| `1.0.32` | 2026-12-02 | Lane 2 Author (`ATT-9851`, `--as agent1`) | `ATT-9851` | Promoted `REQ-MAP-078` to `[Verified]` following `109/109` targeted Tier-1 unit/Robolectric Compose/contract tests PASS (`OfflineOsmPreviewProjectionAndCacheTest`, `OfflineOsmPreviewCanvasComposeTest`, `MapsforgeOfflineTileProviderTest`, `PathPreviewMap*`, `MapMemoryTrimHelperTest`, `ThemeColorCentralizationAuditTest`, `ArchitectureConformanceContractTest`), `:app:detekt` `0` findings, and 4 authentic visual screenshots (Robolectric Light/Dark gallery + 3 live `emulator-5554` Light, Dark & covered-vs-uncovered fallback screenshots) inspected via `read_file` (`Rule 8.5`). |
| `1.0.33` | 2026-12-02 | Lane 1 Author (`ATT-9862`, `--as agent1`) | `ATT-9862` | Refined & verified (`[Verified]`) `REQ-MAP-072.4`: promoted `OfflineMapsScreen` to `R.id.drawer_offline_maps` in the collapsible `Settings` drawer group directly below `R.id.drawer_display_settings`, wired `OFFLINE_MAPS_PATTERN` (`pushed = false` Hamburger menu vs. `pushed = true` Back arrow), retired redundant `NavigationSection` link & unused strings across 9 locales (`165/165 PASS` across 25 suites + `:app:detekt` `0` findings + 5 live `emulator-5554` Light/Dark `de` screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.34` | 2026-12-03 | Lane 1 Author (`ATT-9852`, `--as agent1`) | `ATT-9852` | Extended & verified (`[Verified]`) `REQ-MAP-078` (`REQ-MAP-078.4`, `REQ-MAP-078.6`, `REQ-MAP-078.7`): added off-main-thread transparent `ARGB_8888` `overlayTileProvider`, `underlayContent`, cached `CenteredHeart` marker (`MapUtils.createCenteredHeartGlyphBitmap`), and compact `OfflineOsmAttributionBadge` to `OfflineOsmPreviewCanvas`, wiring both `PeriodSummaryCard` (`DAY` polylines + `WEEK`/`MONTH`/`YEAR` thermal heatmaps) and `KnownLocationsScreen` (`175.dp × 120.dp` latitude-scaled geofence circle + centered heart marker) with seamless Google Maps fallback (`80/80 PASS` across 12 targeted suites + `:app:detekt` `0` findings + 5 live `emulator-5554` Light/Dark `de` screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.35` | 2026-12-03 | Lane 2 Author (`ATT-9863`, `--as agent1`) | `ATT-9863` | Refined & verified (`[Verified]`) `REQ-MAP-074` (`REQ-MAP-074.1`, `REQ-MAP-074.2`): added Mapsforge v3–v5 binary `.map` sub-file tile-index & non-background block reader (`OfflineMapTileIndexReader`), off-main-thread `Dispatchers.IO` route coverage composable with bounded memoization (`rememberOfflineRouteCoverage`), and two-pass polygon-first irregular-border catalog matching (`OfflineMapCatalogPolygons`) eliminating false `Offline ready` badges in polygon-clipped empty/sea-only bbox corners (`60/60 PASS` across 6 targeted suites + `:app:detekt` `0` findings + real `monaco.map` empirical check + live `emulator-5554` Light/Dark screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.36` | 2026-12-03 | Lane 2 Author (`ATT-9864`, `--as agent1`) | `ATT-9864` | Refined & verified (`[Verified]`) `REQ-MAP-074` (`REQ-MAP-074.3`, `REQ-MAP-074.4`): replaced ephemeral `enqueuedRegionIds` local UI state with shared live `WorkManager` + `OfflineMapDownloadQueue` observation (`OfflineMapDownloadWorker.observeDownloads`, `rememberOfflineMapDownloadStates`, `rememberOfflineCoverageEnvironment`) across `RouteOnMapScreen`, `RouteSelectorSheet`, `RouteList`/`RouteItem`, and `ActiveRouteOfflineCoveragePrompt`, rendering queued spinner (`ENQUEUED`), stop-dot-free M3 `LinearProgressIndicator` + localized percentage (`RUNNING`, persistent across `Verwalten` Back navigation), failure Retry (`FAILED`), clean cancel reset (`CANCELLED`), automatic `OfflineMapTileProviderManager.reload` $\rightarrow$ `Offline ready` on `SUCCEEDED`, and 5 new 9-locale strings (`198/198 PASS` across 20 targeted suites + 3 live `emulator-5554` `de` Light/Dark screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.37` | 2026-12-03 | Lane 2 Author (`ATT-9865`, `--as agent1`) | `ATT-9865` | Refined & verified (`[Verified]`) `REQ-MAP-073` (`REQ-MAP-073.1`..`REQ-MAP-073.4`): bundled 4 new pure-vector Mapsforge v5 XML themes (`outdoor_hiking_trail.xml`, `amoled_hiking_trail_dark.xml`, `minimal_course_light.xml`, `minimal_course_amoled.xml`) and wired `MapsforgeThemes.DEFAULT`/`BIKER`/`MOTORIDER` with `DEFAULT_STYLE_MENU_CALLBACK` for 6 built-in Light $\leftrightarrow$ AMOLED Dark presets, extended `OfflineMapThemeManager` with Zip-Slip/zip-bomb/XXE-hardened `.zip` theme package extraction (`maps/themes/<slug>/`, `ExternalRenderTheme(xmlFile)` relative SVG resolution), exposed an M3 `ExposedDropdownMenuBox` style selector in `OfflineMapsScreen` (`OfflineMapLayerSwitcher.kt`), and localized all 9 `values*/strings_offline_maps.xml` files (`202/202 PASS` across 19 targeted suites + 5 live `emulator-5554` Light/Dark/`de` screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.38` | 2026-12-03 | Lane 1 Author (`ATT-9905`, `--as agent1`) | `ATT-9905` | Added & verified (`[Verified]`) `REQ-MAP-079` (`REQ-MAP-079.1`..`REQ-MAP-079.5`): Full-Screen Workout map toggleable `WorkoutMapSpatialLayer.PHOTOS` layer (`DEFAULT_ENABLED`), EXIF + in-workout timestamp GPS track interpolation (`resolveWorkoutPhotoLocations`), `35 m` co-located Haversine grouping with compact count badge (`groupColocatedWorkoutPhotos`), off-main-thread downsampled framed rounded thumbnail markers with bounded `<= 64` entry / `<= 4 MiB` LRU eviction wired into `MapMemoryTrimHelper` (`WorkoutPhotoMarkerIconCache`, `WorkoutPhotoMarkerLayer`), multi-photo stepping in `WorkoutPhotoPreviewBottomSheet`, inline Workout Detail map exclusion (`filterInlineWorkoutMapMarkers`), 9-locale parity (`values*/strings_workout_details.xml`), `56/56 PASS` across 8 targeted suites, `:app:detekt` `0` findings, and 8 live `emulator-5554` screenshots (`en` + `de`) inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.39` | 2026-12-04 | Lane 1 Author (`ATT-10033`, `--as agent1`) | `ATT-10033` | Added & verified (`[Verified]`) `REQ-MAP-073.5` and refined `REQ-MAP-078.6`: bundled dedicated muted/minimalist Mapsforge v5 themes (`period_muted_light.xml` `#F5F5F5`, `period_muted_dark.xml` `#121212`) suppressing lake/waterbody/POI/building/contour clutter for Offline OSM Period & Heatmap maps (`PeriodSummaryCard`, `InteractivePeriodMap`/`PeriodMapScreen`), isolated lazy muted provider slot & bit-56 / `DecodedPreviewTileKey.isMuted` cache key namespaces (`OfflineMapTileProviderManager`, `MapsforgeOfflineTileProvider`, `OfflineOsmPreviewTileCache`, `OfflineBaseMapHelper`), keeping regular outdoor maps 100% unchanged (`142/142 PASS` across 17 suites, `:app:detekt` `0` findings, and 4 live `emulator-5554` Light/Dark Period + Outdoor Workout screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.40` | 2026-12-04 | Lane 2 Author (`ATT-10040`, `--as agent1`) | `ATT-10040` | Refined & verified (`[Verified]`) `REQ-MAP-074` (`REQ-MAP-074.1`, `REQ-MAP-074.2`, incl. Stage 6 Bounce 1/5 healing): guarded catalog-matched `.map` packs in `OfflineRouteCoverageChecker` against false positives on shared z14 border tiles when sample coordinates lie inside an uninstalled external neighbor's `coveragePolygon` (strictly directional `isParentCountryPackOf`, `validMaps` border context, `map.fileName` memo-key, preserving custom/SAF `.map` files and domestic border towns), and rebuilt all 8 Central European `OfflineMapCatalogPolygons` from exact shared/reversed border chains with zero crossing edges and zero interior overlap (`51/51 PASS` across 3 targeted suites + `detekt_diff` `0` findings + `verify_requirement_governance.py` exit `0`). |
| `1.0.41` | 2026-12-04 | Lane 2 Author (`ATT-10048`, `--as agent1`) | `ATT-10048` | Refined & verified (`[Verified]`) `REQ-MAP-072` (`REQ-MAP-072.3`, `REQ-MAP-072.4`) and `REQ-MAP-073` (`REQ-MAP-073.1`..`REQ-MAP-073.4`) per PO Decision: removed both manual import buttons (*Import local `.map` file* & *Import theme (`.zip` / `.xml`)*), SAF launchers, `OfflineMapThemeArchiveImporter`, `OfflineMapRenderTheme.CUSTOM` dropdown option (safely migrating legacy persisted `"CUSTOM"` to `CYCLING_GRAVEL`), dead import code paths (`OfflineMapRepository`, `OfflineMapThemeManager`, `OfflineMapStorage`, `OfflineMapPreferences`, `OfflineMapsViewModel`), and 17 unused strings across all 9 locales (no TopAppBar overflow menu). |
| `1.0.42` | 2026-12-04 | Lane 2 Author (`ATT-10046`, `--as agent1`) | `ATT-10046` | Added `[Planned]` `REQ-MAP-080` (`REQ-MAP-080.1`..`REQ-MAP-080.5`) specifying local SRTM3/SRTM1 `.hgt` binary DEM reader (`HgtDemReader`), flat Mapsforge `DemFolderFS`-ready scoped `dem/` storage & Zip-Slip/zip-bomb-hardened SAF import (`OfflineDemStorage`), first-priority offline `.hgt` integration in `AttFusedDemResolver` and 2D GPX/TCX `GpxRouteImporter`, and Material 3 `OfflineDemSection` UI in `OfflineMapsScreen` with 9-language parity. |
| `1.0.43` | 2026-12-04 | Lane 2 Author (`ATT-10046`, `--as agent1`) | `ATT-10046` | Promoted `REQ-MAP-080` (`REQ-MAP-080.1`..`REQ-MAP-080.5`) to `[Verified]` (`HgtDemReader`, `OfflineDemStorage`, `OfflineDemImporter`, `AttFusedDemResolver`, `GpxRouteImporter`, `OfflineDemSection`, `OfflineMapsViewModel`, `OfflineMapsScreen`, 20 localized `offline_dem_*` strings across all 9 locales, SWE.2 `docs/architecture.md` `v1.0.87`, SWE.3 `fusion_ekf.md` `v1.0.17`): `454/454 PASS` across 53 targeted unit/Robolectric Compose/localization/contract suites, `:app:detekt` `0` findings, `0` Kotlin warnings on touched files, and live `emulator-5554` `en` Light & `de` Dark screenshots inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.44` | 2026-12-05 | Lane 1 Author (`ATT-10045`, `--as agent1`) | `ATT-10045` | Refined & verified (`[Verified]`) `REQ-MAP-072` (`REQ-MAP-072.2`, `REQ-MAP-072.4`, `REQ-MAP-072.5`) and `REQ-MAP-073` (`REQ-MAP-073.1`): upgraded Germany (all 16 Bundesländer), 16 European country packs, and Andorra to contour-line-enabled Freizeitkarte HTTPS `.map.zip` archives (`CC-BY-3.0` / Sonny, developer-authorized repo) while preserving worldwide Mapsforge v5 fallback & legacy `.map` compatibility, added hardened streaming `OfflineMapZipExtractor` (Zip-Slip, zip-bomb, 50 MiB headroom, HTTP `Range` `206` resume), added dual `k="ele"`/`k="name"` contour labels to bundled hiking & cycling XML themes, added 9-locale CC-BY-3.0/ODbL/Sonny catalog attribution & contour indicator (`143/143 PASS` across 11 suites + live `emulator-5554` `de`/`en` screenshots & live `Andorra` `.map.zip` -> `andorra.map` download/extraction verified via `read_file`, `CRASH_COUNT=0`). |
| `1.0.45` | 2026-12-05 | Lane 1 Author (`ATT-10047`, `--as agent1`) | `ATT-10047` | Added `[Planned]` `REQ-MAP-081` (`REQ-MAP-081.1`..`REQ-MAP-081.5`) specifying Offline OSM 3D Hillshading via Mapsforge `HillsRenderConfig` (`DemFolderFS`, `AdaptiveClasyHillShading`, `MemoryCachingHgtReaderTileSource`), reactive multi-layer tile cache invalidation, calibrated Light & AMOLED Dark `<hillshading>` XML rules, dual toggles in `OfflineMapsScreen` & Map Layers, and 9-language localization parity. |
| `1.0.46` | 2026-12-05 | Lane 1 Author (`ATT-10047`, `--as agent1`) | `ATT-10047` | Promoted `REQ-MAP-081` (`REQ-MAP-081.1`..`REQ-MAP-081.5`) to `[Verified]` (`OfflineHillshadingConfigFactory`, `MapsforgeOfflineTileProvider`, `OfflineMapTileProviderManager`, `OfflineMapPreferences`, `OfflineBaseMapHelper`, `OfflineMapLayerSwitcher`, `OfflineDemSection`, `OfflineMapsScreen`, `OfflineMapsViewModel`, 6 calibrated Light & AMOLED Dark XML themes, 5 localized strings across all 9 locales, `docs/architecture.md` `v1.0.91`): `89/89 PASS` across 9 targeted suites (`OfflineHillshadingTest`, `MapsforgeOfflineTileProviderTest`, `OfflineMapThemeManagerTest`, `OfflineMapLayerSwitcherUiTest`, `OfflineMapsScreenUiTest`, `OfflineMapPreferencesAndStorageTest`, `OfflineMapPeriodMutedThemeTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`), `:app:detekt` `0` findings, `0` Kotlin warnings on modified files, and 3 live `emulator-5554` screenshots (`de` Light DEM, `en` Dark DEM with `N48E009.hgt`, `en` Dark Map Layers) inspected via `read_file` (`CRASH_COUNT=0`). |
| `1.0.47` | 2026-12-05 | Lane 2 Author (`ATT-10043`, `--as agent1`) | `ATT-10043` | Refined & verified (`[Verified]`) `REQ-MAP-073.3` (`OfflineMapLayerSwitcher.kt`, all 9 `values*/strings_offline_maps.xml`): tightened title-to-subtitle grouping, added `8.dp` vertical padding, hairline `HorizontalDivider`s (`outlineVariant @ 0.4f`), subtle tonal selected-row highlight (`primary @ TTAlpha.Subtle`) with `selected` semantics, and replaced misleading unconditional contour-line claims in `offline_map_theme_hiking_trail_subtitle` across all 9 locales (and `values-ja` `cycling_gravel_subtitle`) (`40/40 PASS` across `OfflineMapLayerSwitcherUiTest`, `OfflineMapsScreenUiTest`, `TranslationParityTest` + 3 live `emulator-5554` `de` Light/Dark & `en` Light screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.48` | 2026-12-05 | Lane 2 Author (`ATT-10053`, `--as agent1`) | `ATT-10053` | Added `[Planned]` `REQ-MAP-082` (`REQ-MAP-082.1`..`REQ-MAP-082.6`) specifying 3-tier sport-specific Offline OSM render theme hierarchy (`SportType.db` v5 -> `BSportType` -> Global), live tracking sensor/equipment & movement-pattern auto-detection (`LiveSportTypeDetector`, `BANALServiceRepository`), `(theme, isDark, hillshading, isMuted)` tile-cache isolation, full map-surface integration, and session-only `OfflineMapLayerSwitcher` style override. |
| `1.0.49` | 2026-12-05 | Lane 2 Author (`ATT-10053`, `--as agent1`) | `ATT-10053` | Promoted `REQ-MAP-082` (`REQ-MAP-082.1`..`REQ-MAP-082.6`) to `[Verified]` (`SportTypeDatabaseManager.java` v5, `SportTypesRepository.kt`, `EquipmentAndSportTypeDiscoveryManager.kt`, `LiveSportTypeDetector.kt`, `BANALServiceRepository.kt`, `OfflineMapRenderTheme.kt`, `OfflineMapPreferences.kt`, `OfflineMapThemeResolver.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineMapLayerSwitcher.kt`, `ATrainingTrackerMap.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `FullScreenWorkoutMapOverlay.kt`, `RouteOnMapScreen.kt`, `MapScreenWithTrack.kt`, `MapFragmentWithTrackViewModel.kt`, `TrackingMapState.kt`, `TrackingMapStateFlowBuilder.kt`, `SensorGridScreen.kt`, 9-locale `strings_offline_maps.xml`, `docs/architecture.md` `v1.0.94`): `106/106 PASS` across 14 targeted unit/Robolectric Compose/localization/migration/contract suites (plus 8 additional suites verified), `:app:detekt` `0` findings, `0` new Kotlin/Java compiler warnings, and live `emulator-5554` verification (real German `SportType.db` v4->v5 upgrade `PRAGMA user_version=5`, `en` Light collapsed/expanded + `de` Dark AMOLED screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.51` | 2026-12-05 | Lane 1 Author (`ATT-10047`, `--as agent1`) | `ATT-10047` | Addressed PO Rejection (2026-12-05) and promoted `REQ-MAP-081` (`REQ-MAP-081.1`..`REQ-MAP-081.6`) to `[Verified]`: added pure-JVM `OfflineDemTilePlanner`, GZIP-bomb-hardened streaming `.hgt.gz` atomic installer (`OfflineDemImporter.importGzipOrRawHgtStream`), `WorkManager` `OfflineDemDownloadWorker` (`dataSync` notification `8051`, bounded `<= 64`-tile batch, HTTP `404` ocean-tile tolerance persisted in `OfflineMapPreferences`, Wi-Fi-only & cancellation, immediate `OfflineMapTileProviderManager` cache invalidation), 1-tap **"Download Elevation Data"** primary CTA + live progress/cancel UI in `OfflineDemSection` (keeping manual SAF import secondary), automatic DEM fetch on `.map` download completion & 3D Hillshading toggle ON, 9-locale parity (`strings_offline_maps.xml`), and `docs/architecture.md` `v1.0.95` (`107/107 PASS` across 10 suites, `:app:detekt` `0` findings, 3 live `emulator-5554` `de` Light & `en` Dark screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.52` | 2026-12-05 | Lane 1 Author (`ATT-10120`, `--as agent1`) | `ATT-10120` | Verified regression fix (`[Verified]`) on `REQ-MAP-074` (`REQ-MAP-074.2`): refined `OfflineMapCatalogPolygons.BORDER_SN_CZ` around the southern Vogtland peninsula (Bad Brambach / Bärendorf / Kapellenberg / Schönberg / Neuer Tiefer Teich / Haltepunkt Schönberg / Hirschberg 583 m / Bukový vrch west slope / Vojtanov / Šnecký rybník / Plesná / Elsterquelle / Stráž 718) plus Deutschneudorf & Seifhennersdorf so `Erz_50_Zum_Kapellenberg` classifies `FULLY_COVERED` (`100%`) with `sachsen.map` installed while preserving `Erz_44_Aschberg - Kraslice` (`PARTIALLY_COVERED` -> `eu_czech_republic`) and exact zero-overlap polygon topology (`223/223 PASS` across `ui.map.offline.*`, 0 warnings on touched files, live `emulator-5554` smoke verification). |
| `1.0.53` | 2026-12-05 | Lane 3 Author (`ATT-10121`, `--as agent1`) | `ATT-10121` | Refined & verified (`[Verified]`) `REQ-MAP-073.1` across all 4 contour-bearing bundled Mapsforge v5 XML themes (`outdoor_hiking_trail.xml`, `amoled_hiking_trail_dark.xml`, `outdoor_cycling_topo.xml`, `amoled_outdoor_dark.xml`): switched contour strokes to translucent `#AARRGGBB` hairlines with `scale="none"`, thinner widths, and higher `zoom-min` tiers, and moved dual `ele`/`name` contour `<pathText>` labels into nested zoom-gated `<rule>` elements with `repeat-gap="240"/"280"`, `repeat-start="55"/"65"`, `priority="-20"`, and non-bold `7`–`7.5` sizing (`OfflineMapThemeManagerTest` `6/6` + `OfflineMapPeriodMutedThemeTest` `5/5`, plus 4 production-scale 512px `Freizeitkarte_AND.map` BEFORE vs AFTER visual comparisons inspected via `read_file`). |
| `1.0.54` | 2026-12-06 | Lane 3 Author (`ATT-10122`, `--as agent1`) | `ATT-10122` | Refined & verified (`[Verified]`) `REQ-MAP-073.1` across all 6 bundled outdoor Mapsforge v5 XML themes (`outdoor_hiking_trail.xml`, `amoled_hiking_trail_dark.xml`, `outdoor_cycling_topo.xml`, `amoled_outdoor_dark.xml`, `minimal_course_light.xml`, `minimal_course_amoled.xml`): added full Freizeitkarte TagTransform coverage (`feldweg1`/`feldweg023`/`feldweg45`, `bergweg1..6`, `via_ferrata`, `fussweg`, `reitweg`, `radweg`, `radfussweg`, `mtbs_0..6`, `routehiking`/`routebicycle`/`routemtb`, `service_small`, `*_bridge`/`*_tunnel`), replaced fragile `v="~"` fallbacks with exclusive-negation `v="-|..."` rules for `tracktype`/`sac_scale`/`bicycle`, and applied `scale="none"` with sleek refined widths (`0.8`–`1.2`) and dash proportions on all dashed trails/tracks while preserving `ATT-10121` contour rules untouched (`OfflineMapThemeManagerTest` `8/8` + `OfflineMapPeriodMutedThemeTest` `5/5`, plus 4 real Android Skia 512px `Freizeitkarte_AND.map` z15/z16 BEFORE vs AFTER comparison PNGs inspected via `read_file`). |
| `1.0.55` | 2026-12-06 | Lane 1 Author (`ATT-10168`, `--as agent1`) | `ATT-10168` | Updated `REQ-MAP-072.5` and `REQ-MAP-081.6` (`[Planned]`) for Google Play FGS minimization: removed `FOREGROUND_SERVICE_DATA_SYNC`, `setForeground()`, and `SystemForegroundService` `dataSync` merge from `OfflineMapDownloadWorker` and `OfflineDemDownloadWorker` while preserving HTTP `Range` (`206`) resume, Skadi DEM atomic downloads, direct `NotificationManagerCompat` progress updates, and guaranteed `finally` notification cancellation. |
| `1.0.56` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Pruned over-broad `SYSREQ-TRK-004` / dual-derived links to authentic `SYSREQ-*` parents or explicit `Derived (SW-only)` rationales for exact bidirectional `SYS <-> SWE` traceability (Finding `C-07`). |
| `1.0.57` | 2026-12-07 | Lane 2 Author (`ATT-10169`, `--as agent1`) | `ATT-10169` | Updated & verified (`[Verified]`) `REQ-MAP-074` (`REQ-MAP-074.1`, `REQ-MAP-074.2`) to replace the hand-drawn border polygon veto in `OfflineRouteCoverageChecker` with Mapsforge 16-bit `z16` `wayTileBitmask` `(navigableMask, realFeatureMask)` road coverage & `3×3` interior clearing tolerance in `OfflineMapTileIndexReader`, preserving `OfflineMapCatalogPolygons` exclusively for `matchMissingCatalogRegions()` (`233/233` `ui.map.offline.*` unit tests PASS + live `emulator-5554` verification). |
| `1.0.58` | 2026-12-07 | Lane 2 Author (`ATT-10166`, `--as agent1`) | `ATT-10166` | Refined & verified (`[Verified]`) `REQ-MAP-080` (`REQ-MAP-080.2`, `REQ-MAP-080.5`) and `REQ-MAP-081` (`REQ-MAP-081.4`..`REQ-MAP-081.6`): strictly coupled `.hgt` DEM download (regardless of `hillshadingEnabled`) and shared-border-safe `.hgt` GC to installed `.map` regions, retired standalone `Höhendaten (.hgt DEM)` card / manual SAF import / tile list / Delete All UI, relocated **3D Hillshading** toggle + compact active/retry status into `StorageAndControlsCard`, included DEM footprint in storage summary, preserved 1-line SRTM1 attribution alongside catalog attribution across 9 locales (`266/266` targeted unit/Compose/localization tests PASS, `:app:detekt` `0` findings, + 4 live `emulator-5554` `en`/`de` scrolled screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.59` | 2026-12-08 | Lane 2 Author (`ATT-10170`, `--as agent1`) | `ATT-10170` | Refined & verified (`[Verified]`) `REQ-MAP-073.1` across all 6 contour-bearing bundled Mapsforge v5 XML themes (`outdoor_hiking_trail.xml`, `amoled_hiking_trail_dark.xml`, `outdoor_cycling_topo.xml`, `amoled_outdoor_dark.xml`, `minimal_course_light.xml`, `minimal_course_amoled.xml`): guarded the generic `contour=elevation` fallback behind nested `<rule e="way" k="contour_ext" v="~">` to eliminate Freizeitkarte/OAM contour double-draw and minor/medium label leakage, and added `curve="cubic" stroke-linejoin="round"` to all contour `<line>` rules so Mapsforge `0.25.0` `CanvasRasterer.makeCubicPath(...)` smooths jagged raster DEM staircases (`238/238` `ui.map.offline.*` tests PASS including real `RenderThemeHandler` `Curve.CUBIC` & single-stroke verification in `OfflineMapThemeManagerTest` `9/9`, BEFORE/AFTER native Skia Mapsforge renders + live `emulator-5554` verification inspected via `read_file`). |
| `1.0.60` | 2026-12-11 | Lane 3 Author (`ATT-10429`, `--as agent1`) | `ATT-10429` | Added `[Planned]` `REQ-MAP-083` (`REQ-MAP-083.1`..`REQ-MAP-083.5`) specifying Light/Dark/AMOLED Offline OSM preview tile muting, dp-scaled cased route polylines + cluster heatmap legibility, compact ringed Start/End dots + default apex pin omission (preserving interactive lap sheet handles), and compact `© OpenStreetMap` ODbL preview attribution. |
| `1.0.61` | 2026-12-11 | Lane 3 Author (`ATT-10429`, `--as agent1`) | `ATT-10429` | Promoted `REQ-MAP-083` (`REQ-MAP-083.1`..`REQ-MAP-083.5`) to `[Verified]` (`92/92` targeted unit/Robolectric Compose/localization/theme tests PASS across 15 suites, `:app:detekt` `0` violations, `0` new Kotlin warnings, Robolectric Light/Dark/AMOLED gallery + 3 live `emulator-5554` real `monaco.map` screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.62` | 2026-12-12 | Lane 3 Author (`ATT-10054`, `--as agent1`) | `ATT-10054` | Added `[Planned]` `REQ-MAP-084` (`REQ-MAP-084.1`..`REQ-MAP-084.5`) specifying sport-specific Offline OSM map style configuration UI in `EditSportTypeDialog` and `OfflineMapsScreen` (`Global -> BSportType -> SportType` hierarchical table, reactive inheritance cascade, bidirectional sync, and 9-language localization parity). |
| `1.0.63` | 2026-12-12 | Lane 3 Author (`ATT-10054`, `--as agent1`) | `ATT-10054` | Promoted `REQ-MAP-084` (`REQ-MAP-084.1`..`REQ-MAP-084.5`) to `[Verified]` (`127/127 PASS` across 15 targeted unit/Robolectric Compose/localization/theme/architecture suites incl. `OfflineMapSportStylesConfigUiTest` `4/4`, `OfflineMapsScreenUiTest` `21/21`, `EditSportTypeDialogComposeTest` `4/4`, `TranslationParityTest` `12/12`, `ThemeColorCentralizationAuditTest` `6/6`, `ArchitectureConformanceContractTest` `15/15`; `lint_safe_enum.py` PASS; live `emulator-5554` `en` Light & `de` Dark screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.64` | 2026-12-12 | Lane 3 Author (`ATT-10055`, `--as agent1`) | `ATT-10055` | Added `[Planned]` `REQ-MAP-085` (`REQ-MAP-085.1`..`REQ-MAP-085.4`) specifying sport-specific Offline OSM render theme resolution on map preview cards, `(renderTheme, isDark, x, y, zoom)` decoded tile cache isolation, bounded multi-theme `RenderThemeFuture` LRU pool (`<= 3` standard / `<= 2` low-RAM), and non-blocking `MapMemoryTrimHelper` eviction. |
| `1.0.65` | 2026-12-12 | Lane 3 Author (`ATT-10055`, `--as agent1`) | `ATT-10055` | Promoted `REQ-MAP-085` (`REQ-MAP-085.1`..`REQ-MAP-085.4`) to `[Verified]` (`66/66 PASS` across 10 targeted unit/Robolectric Compose suites incl. `OfflineOsmPreviewSportThemeTest` `4/4`, `OfflineOsmPreviewProjectionAndCacheTest` `7/7`, `OfflineOsmPreviewCanvasComposeTest` `10/10`, `MapsforgeOfflineTileProviderTest` `18/18`, `MapMemoryTrimHelperTest` `3/3`, `PeriodAndKnownLocationOfflineOsmPreviewTest` `6/6`; `0` new compiler warnings; 3 live `emulator-5554` real `monaco.map` mixed-sport Light & Dark screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.66` | 2026-12-12 | Lane 3 Author (`ATT-10457`, `--as agent1`) | `ATT-10457` | Refined & verified (`[Verified]`) `REQ-MAP-083` (`REQ-MAP-083.1`, `REQ-MAP-083.2`): applied `muteBaseTiles = true` in `KnownLocationsScreen` (`OfflineOsmKnownLocationThumbnail`) for consistent muted Offline OSM preview card legibility across Light, Dark, and AMOLED themes while preserving crisp geofence/heart overlays, `OfflineOsmPreviewCanvas` `muteBaseTiles = false` default (`PeriodSummaryCard`), and standard-vs-muted provider isolation (`56/56 PASS` across 7 targeted suites incl. `PeriodAndKnownLocationOfflineOsmPreviewTest` `7/7`, `OfflineMapPeriodMutedThemeTest` `5/5`, `PathPreviewRouteVisibilityTest` `6/6`, `OfflineOsmPreviewCanvasComposeTest` `10/10`, `KnownLocationCardComposeUiTest` `4/4`, `KnownLocationCardLayoutTest` `10/10`, `KnownLocationsScreenTest` `14/14` + `de` Light/Dark/AMOLED BEFORE vs AFTER visual gallery inspected via `read_file`). |
