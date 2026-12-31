# Living Requirements: Maps, Routes, Navigation & Geospatial

**Document ID**: `DOC-REQ-MAPS`  
**Version**: 1.0.86  
**Status**: Approved  
**Approver**: Rainer Blind (PO)  
**Last-Approved-Baseline**: 2026-KW52 @ 5c891d1c  
**Working-Tip-State**: Reviewed (delta since 5c891d1c)  

**Domain**: `maps_navigation`  
**Prefixes**: `MAP`, `NAV`, `GEO`, `CLM`, `RAD`  
**Scope**: Interactive Compose map canvas DSL, Google Maps & Mapsforge Offline OSM vector/DEM/hillshade rendering, sport-specific render themes, preview thumbnails, workout/period heatmaps, spatial extrema, turn-by-turn/fork/return-home navigation, Live Climbs/Segments, and Known Locations (Feature-Structured Q1–Q5 Spec — `ATT-10445`).  
**Total Requirements**: 98

---

## 1. Map Canvas, DSL Architecture, Styling & Offline Vector Base Maps
*Core Compose map canvas DSL, lazy projection, reactive redraw, lifecycle-safe bounds framing, dark styling, and the full Mapsforge Offline OSM vector, `.map` catalog, `.hgt` DEM, 3D hillshading, and sport-specific render theme stack.*

### REQ-MAP-006: Declarative Map DSL with modular layers [Implemented]
- **Tests**: `TST-STR-005`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Implementation**: `ATrainingTrackerMap.kt`, `MapContentScope.kt`, `MapLayers.kt`
- **Rationale**: Replaces imperative per-screen `GoogleMap` marker and polyline management with a unified declarative DSL so tracking, routes, periods, segments, climbs, and aftermath screens share identical styling and camera logic.
- **Description**: `ATrainingTrackerMap` and `MapContentScope` SHALL expose a declarative map layer DSL supporting `path`, `tracks`, `segments`, `routes`, `clusters`, `contextualPaths`, `markers`, `workoutPauses`, and heatmap/cluster/climb overlays across all interactive map screens.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* any map screen using `ATrainingTrackerMap`, *When* layers are declared inside the `MapContentScope` block, *Then* `ATrainingTrackerMap` renders each track, route, segment, cluster, marker, and overlay via shared `MapLayers` primitives.

### REQ-MAP-007: Lazy coordinate projection for path rendering [Verified]
- **Tests**: `TST-UNT-010`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `MapModels.kt`
- **Rationale**: Avoids eager allocation and transformation of `LatLng` lists when mapping `WorkoutData`, `RouteWithPath`, `SegmentWithPath`, or `WorkoutCluster` domain objects until a map surface actually renders them.
- **Description**: `MappablePath` and its model implementations (`MapTrack`, `MapRoute`, `MapSegment`, `MapCluster`) SHALL evaluate projected coordinate collections (`points`, `latLngs`) lazily rather than eagerly materializing map geometry for unrendered items.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a collection of workout, route, segment, or cluster domain models wrapped for map display, *When* only metadata is inspected without rendering geometry, *Then* `LatLng` projection is deferred until accessed by the map layer.

### REQ-MAP-008: Global Path Context [Implemented]
- **Tests**: `TST-REG-005`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Implementation**: `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `RouteOnMapScreen.kt`, `SegmentOnMapScreen.kt`, `ClimbOnMapScreen.kt`
- **Rationale**: Shows nearby historical routes, segments, and tracks around the focused path in muted background alpha so athletes can perceive local network intersections while keeping the foreground activity visually dominant.
- **Description**: `MapContentScope.contextualPaths` and map detail screens SHALL render non-selected surrounding routes, segments, and tracks behind the primary path with tiered opacity (`0.5` same-sport alpha and `0.2` cross-sport alpha).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout, route, segment, or climb detail map with nearby contextual paths, *When* the detail map composes, *Then* same-sport context paths render at `0.5` alpha and cross-sport context paths render at `0.2` alpha beneath the focused path.

### REQ-MAP-009: Reactive Map Layer Redraw [Implemented]
- **Tests**: `TST-UI-045`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ATrainingTrackerMap.kt`, `MapContentScope.kt`, `MapLayers.kt`
- **Rationale**: Ensures user toggles for tracks, routes, climbs, segments, pauses, and base layers update the active map immediately without tearing down or resetting the map host.
- **Description**: `ATrainingTrackerMap` and `MapContentScopeImpl` SHALL recompute visible map layer collections reactively on state updates and update rendered polylines, markers, and overlays immediately without recreating the underlying map host.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an active `ATrainingTrackerMap` instance, *When* any layer toggle or underlying path collection changes, *Then* added or removed layers update on the live map while preserving current camera focus unless explicitly changed.

### REQ-MAP-021: Dark Mode Map Styling for Live Route Tracking, Navigation, Cockpit, and Secondary Map Views [Verified]
- **Tests**: `TST-MAP-023`
- **System Requirement(s)**: Derived (SW-only) — Dark mode visual styling theme for map views.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `DarkMapStyle.kt`, `ATrainingTrackerMap.kt`, `PathPreviewMap.kt`, `EditKnownLocationDialog.kt`, `WorkoutClusterComponents.kt`, `ManualClusterScreen.kt`, `PeriodSummaryCard.kt`, `LapEditBottomSheet.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: Prevents blinding white glare during night riding/running and AMOLED cockpit operation across both full-screen and preview Google Maps surfaces.
- **Description**:
  1. *Dark Map Style Resolution (`REQ-MAP-021.1`)*: `DarkMapStyle.resolveMapProperties` and `resolveMapProperties` SHALL configure `MapType.NORMAL` with custom dark JSON styling (`DarkMapStyle`) when dark mode is active, and `MapType.TERRAIN` (or caller-supplied light map type) with null style options in light mode.
  2. *Universal Surface Coverage (`REQ-MAP-021.2`)*: Interactive full-screen maps (`ATrainingTrackerMap`) and Google Maps preview surfaces (`PathPreviewMap`, `EditKnownLocationDialog`, `ManualClusterScreen`, `PeriodSummaryCard`, `LapEditBottomSheet`, `ImportBackupTabsScreen`) SHALL follow the resolved dark/light map property contract consistently, including AMOLED tracking cockpit themes (`ALWAYS_DARK`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* dark theme or AMOLED tracking theme is active, *When* `resolveMapProperties` evaluates Google Maps properties for any interactive map or preview card, *Then* `mapType` is `MapType.NORMAL` with `DarkMapStyle` JSON applied and light mode retains `MapType.TERRAIN`.

### REQ-MAP-022: Google Maps CameraUpdateFactory Initialization Resilience and Lifecycle Guarding in Import Route Preview [Verified]
- **Tests**: `TST-MAP-024`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ImportBackupTabsScreen.kt`, `ATrainingTrackerMap.kt`
- **Rationale**: Prevents `NullPointerException` (`IBitmapDescriptorFactory is not initialized` / `CameraUpdateFactory is not initialized`) when composing preview maps before Google Maps SDK internal factories complete async initialization (`ATT-1672`).
- **Description**: Import route preview maps (`ImportBackupTabsScreen`) SHALL guard `CameraUpdateFactory` invocations until Google Maps SDK initialization completes (`MapsInitializer.initialize`) and handle pre-initialization states gracefully without throwing uncaught exceptions.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a backup/import route preview rendered prior to Google Maps SDK factory readiness, *When* camera bounds framing runs, *Then* initialization failures are prevented without crashing the UI.

### REQ-MAP-051: Referentially Stable Map Polyline Allocation, Static Layer Flow Decoupling, Keyed Layer Composition & Preview Downsampling [Verified]
- **Tests**: `TST-MAP-053`
- **System Requirement(s)**: Derived (SW-only) — Referentially stable Compose map polyline allocation optimization.
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingMapStateFlowBuilder.kt`, `TrackingMapState.kt`, `MapModels.kt`, `MapLayers.kt`, `MapContentScope.kt`, `ATrainingTrackerMap.kt`, `CropWorkoutScreen.kt`, `RoutesDatabaseManager.kt`, `SegmentsRepository.kt`
- **Rationale**: Eliminates 1 Hz full-polyline memory churn, redundant database fetches, and full-map recomposition during live tracking and interactive crop previews (`ATT-4187`).
- **Description**:
  1. *Referentially Stable Live Layer State (`REQ-MAP-051.1`)*: `TrackingMapStateFlowBuilder` and `MapContentScopeImpl` SHALL reuse cached `MapRoute`, `MapSegment`, and static overlay objects across 1 Hz GPS updates unless their underlying domain data changes.
  2. *Keyed Layer Composition & Downsampling (`REQ-MAP-051.2`)*: `MapLayers` SHALL key map primitives cleanly to prevent teardown during live track updates while interactive workout crop previews (`CropWorkoutScreen`) downsample preview polylines to at most `500` points without altering full-precision crop bounds.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an active live tracking session receiving 1 Hz GPS fixes, *When* only the live track grows, *Then* unchanged static routes/segments keep identical object references and `CropWorkoutScreen` caps rendered preview vertices at `<= 500`.

### REQ-MAP-059: Initial Map Camera Centering, Fallback Cascade & Navigation Bar Insets [Verified]
- **Tests**: `TST-MAP-061`
- **System Requirement(s)**: Derived (SW-only) — Initial map camera centering fallback and navigation bar inset layout.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapInitialLocationResolver.kt`, `ATrainingTrackerMap.kt`, `MapScreenWithTrack.kt`, `MapBehaviors.kt`
- **Rationale**: Replaces cold-start Null Island `(0.0, 0.0)` Gulf of Guinea centering with an authentic location fallback cascade and protects bottom map controls/attribution from Android navigation bar overlap (`ATT-6052`).
- **Description**:
  1. *Authentic Location Fallback Cascade (`REQ-MAP-059.1`)*: `MapInitialLocationResolver` SHALL resolve initial map camera center coordinates through an ordered fallback cascade prioritizing authentic GPS/Fused fix, most recent stored workout endpoint, saved Home known location, and device locale capital before failing gracefully.
  2. *Edge-to-Edge Navigation Bar Inset Clearance (`REQ-MAP-059.2`)*: Interactive map containers (`MapScreenWithTrack`, `ATrainingTrackerMap`) SHALL apply system navigation-bar inset padding to bottom-aligned overlays, scale/compass controls, and attribution badges so controls remain unobscured under edge-to-edge display.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* cold start with no prior GPS fix on the current session, *When* the map initializes, *Then* the camera centers on the highest-priority valid fallback coordinate instead of `(0.0, 0.0)` and bottom overlays clear the system navigation bar.

### REQ-MAP-060: Local Bounds Proximity Guard & Initial Location Fallback [Verified]
- **Tests**: `TST-MAP-062`
- **System Requirement(s)**: Derived (SW-only) — Local viewport bounds proximity framing guard.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `ATrainingTrackerMap.kt`, `MapScreenWithTrack.kt`
- **Rationale**: Prevents `FIT_ALL` framing from zooming out to global world view when stale remote routes or segments exist thousands of kilometers away from the user's local corridor (`ATT-6052` follow-up).
- **Description**: `MapBehaviors` and `MapScreenWithTrack` SHALL filter `FIT_ALL` framing bounds against a local proximity radius around the active user/session anchor so distant unvisited routes or segments do not stretch the initial viewport across continents.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an athlete in Europe with a legacy test route in another continent, *When* live map bounds framing runs with `FIT_ALL`, *Then* the viewport frames local paths near the athlete rather than zooming out to global scale.

### REQ-MAP-071: Mapsforge On-Device Vector `TileProvider` & Offline OSM Base-Map Mode in `ATrainingTrackerMap` & Secondary Interactive Maps [Verified]
- **Tests**: `TST-MAP-074`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `app/build.gradle`, `app/proguard-rules.pro`, `TrainingApplication.java`, `OfflineMapGraphicInitializer.kt`, `MapBaseSource.kt`, `OfflineMapPreferences.kt`, `OfflineMapStorage.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineOsmAttributionBadge.kt`, `ATrainingTrackerMap.kt`, `MapContentScope.kt`, `EditKnownLocationDialog.kt`, `ManualClusterScreen.kt`, `LapEditBottomSheet.kt`, `strings_offline_maps.xml`
- **Rationale**: Provides 100% network-independent topographic/cycling/hiking base maps in deep backcountry using Mapsforge `0.25.0` LGPLv3 libraries and OpenStreetMap `.map` vector files while isolating vector tile caches cleanly per theme and scaling mode.
- **Description**:
  1. *Mapsforge Library & Graphic Factory Bootstrap (`REQ-MAP-071.1`)*: The application SHALL initialize Mapsforge's `AndroidGraphicFactory` idempotently at most once during application startup (`OfflineMapGraphicInitializer`) with matching ProGuard keep rules and vector SVG decoding support without blocking cold-start responsiveness.
  2. *Orthogonal Base-Map Mode Setting (`REQ-MAP-071.2`)*: `OfflineMapPreferences` SHALL persist `MapBaseSource` (`GOOGLE_MAPS` default, `OFFLINE_OSM`) orthogonally from light/dark appearance and support runtime switching without mutating Google Maps fallback settings.
  3. *On-Device Vector Tile Provider (`REQ-MAP-071.3`)*: `MapsforgeOfflineTileProvider` SHALL implement `com.google.android.gms.maps.model.TileProvider` over installed `.map` archives inside `OfflineMapStorage.mapsDirectory()`, returning `NO_TILE` outside covered bounds or on out-of-range coordinates (`0 <= z <= 22`).
  4. *HiDPI Tile Scaling & Bounded Cache Sizing (`REQ-MAP-071.4`)*: `MapsforgeOfflineTileProvider` SHALL normalize `DisplayModel.setUserScaleFactor` so labels/strokes stay crisp at HiDPI densities and enforce memory-bounded `512x512` (capability-gated) vs. `256x256` PNG tile caching (`4–16 MiB` standard / `<= 8 MiB` low-RAM / `24–32 MiB` HiDPI) while bypassing Mapsforge disk caching via `NoOpMapsforgeTileCache`.
  5. *`ATrainingTrackerMap` Integration, Dynamic Coverage Fallback & OSM Attribution (`REQ-MAP-071.5`)*: When Offline OSM mode is active with at least one valid `.map` archive and target geometry/bounds or the active camera viewport fall within installed map coverage (evaluated via precomputed entity geometry in `EXPLICIT_BOUNDS`/`FIT_PRIMARY`/`TRACK_AND_MARKERS` and `O(K)` zero-allocation dynamic `derivedStateOf` camera evaluation in `FOLLOW_ME`/`LOCAL_SEGMENTS`/`LOCAL_ROUTES`/`NONE` or when panned away from the entity envelope, falling back cleanly to Google Maps on uncovered or empty/Null-Island geometry), `ATrainingTrackerMap` SHALL set Google's base map to `MapType.NONE`, render the Mapsforge tile overlay beneath athletic layers (`zIndex = -100f`), and display localized OSM ODbL attribution (`OfflineOsmAttributionOverlay`) clear of bottom navigation bars.
  6. *Secondary Interactive Map Parity (`REQ-MAP-071.6`)*: Secondary Google Maps dialogs/sheets (`EditKnownLocationDialog`, `ManualClusterScreen`, `LapEditBottomSheet`) SHALL consume shared `OfflineBaseMapHelper` state to render Offline OSM vector tiles with automatic Google Maps fallback when uncovered and preserve `PathPreviewMap` invariance when disabled.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `MapBaseSource.OFFLINE_OSM` is selected and `monaco.map` is installed, *When* opening a live or post-workout `ATrainingTrackerMap` covered by `monaco.map`, *Then* Mapsforge vector tiles render offline beneath athletic polylines with localized OSM attribution visible and Google base tiles hidden (`MapType.NONE`).
  - *Given* `MapBaseSource.GOOGLE_MAPS` is selected or no `.map` file covers the viewed segment, route, workout track, target bounding box, or active camera viewport (e.g., *Alpe d'Huez* with only Germany/Austria or Monaco `.map` installed), *When* any `ATrainingTrackerMap` or secondary map opens or pans outside installed bounds, *Then* standard Google Maps terrain/dark tiles render unchanged and `OfflineOsmAttributionOverlay` stays hidden.
- **Invariants**: Single-instance `AndroidGraphicFactory` guarded by `AtomicBoolean`; `OfflineMapTileProviderManager` exposes reactive `StateFlow` handles; `PathPreviewMap` Lite Mode remains isolated (`REQ-MAP-078`); `<= 1,500` LoC/file; 9-locale parity in `strings_offline_maps.xml`.

### REQ-MAP-072: Offline Maps Manager for Regional Mapsforge `.map` Downloads & Scoped Storage Management [Verified]
- **Tests**: `TST-MAP-075`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `OfflineMapStorage.kt`, `OfflineMapPreferences.kt`, `OfflineMapTileProviderManager.kt`, `OfflineMapHeaderParser.kt`, `OfflineMapCatalog.kt`, `OfflineMapDirectoryBrowser.kt`, `OfflineMapRepository.kt`, `OfflineMapPartialDownloadStore.kt`, `OfflineMapZipExtractor.kt`, `OfflineMapDownloadQueue.kt`, `OfflineMapDownloadWorker.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `OfflineMapsCatalogComponents.kt`, `MapInitialLocationResolver.kt`, `AppNavigationDrawer.kt`, `NavRoutes.kt`, `ATrainingTrackerApp.kt`, `AdvancedTuningScreen.kt`, `NavigationSection.kt`, `MapScreenWithTrack.kt`, `AndroidManifest.xml`, `ids.xml`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Gives athletes worldwide discovery, queued/resumable download, contour-enabled Freizeitkarte regional extraction, scoped-storage persistence, and deletion of Mapsforge `.map` archives without manual filesystem manipulation (`ATT-8174`, refined through `ATT-10168`).
- **Description**:
  1. *Mapsforge Binary Header Validation & Atomic Storage (`REQ-MAP-072.1`)*: `OfflineMapHeaderParser` and `OfflineMapStorage` SHALL validate Mapsforge binary v3–v5 headers (magic bytes, zoom range, bounding box, file integrity), persist installed `.map` files in app-private scoped storage, and clean up corrupted/staging artifacts atomically without leaving broken maps in the provider.
  2. *Serialized FIFO Download Queue & Worldwide Catalog (`REQ-MAP-072.2`)*: `OfflineMapDownloadQueue`, `OfflineMapCatalog`, `OfflineMapDirectoryBrowser`, and `OfflineMapDownloadWorker` SHALL execute regional downloads strictly one at a time in FIFO order (prioritizing contour-enabled Freizeitkarte `.map.zip` archives with Zip-Slip/zip-bomb checks and worldwide HTTPS directory fallback) while supporting isolated per-region cancellation.
  3. *Simplified Catalog-Managed Map Lifecycle (`REQ-MAP-072.3`)*: `OfflineMapsScreen` and `OfflineMapRepository` SHALL manage `.map` acquisition exclusively through the curated catalog and dynamic directory browser without manual SAF local `.map` file import buttons (`ATT-10048`).
  4. *Offline Maps Manager UI & Drawer Navigation (`REQ-MAP-072.4`)*: `OfflineMapsScreen` (accessible via `drawer_offline_maps` in the collapsible Settings drawer and inline Map Layers / pre-ride links) SHALL group catalog regions under localized collapsible country headers prioritized by authentic GPS/locale location, enforce single-tap expand/collapse persistence (`collapsedCountryKeys`), and distinguish installed vs. queued vs. active downloading state clearly.
  5. *Resumable HTTP Range Downloads & Direct Progress Notifications (`REQ-MAP-072.5`)*: `OfflineMapPartialDownloadStore` and `OfflineMapDownloadWorker` SHALL resume interrupted downloads via HTTP `Range` (`206`/`200`/`416`) `.part` + `.part.meta` persistence, honor Wi-Fi-only preferences, and post cancelable `NotificationManagerCompat` progress notifications (`finally`-cleaned on exit) without requiring a `dataSync` foreground service (`ATT-10168`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* the user opens Offline Maps from the Settings drawer and taps download on multiple regions, *When* the first region downloads (`Downloading...`) and subsequent regions wait (`Queued...`), *Then* downloads execute strictly one at a time, support resumable HTTP `Range` recovery across pauses, and activate immediately in `OfflineMapTileProviderManager` upon completion.
  - *Given* the user expands or collapses a country accordion in `OfflineMapsScreen`, *When* tapping the country header, *Then* `collapsedCountryKeys` persists single-tap collapse even for prioritized user regions.
- **Invariants**: No `FOREGROUND_SERVICE_DATA_SYNC` or `setForeground()` dependency (`ATT-10168`); Zip-Slip/zip-bomb & `50 MiB` free-space checks enforced; zero Drawer-level overflow menu; 9-locale parity in `strings_offline_maps.xml`.

### REQ-MAP-073: Built-In Sport & Mapsforge Offline Map Style Presets & 2-Tap Orthogonal In-Map Base Layer Switcher [Verified]
- **Tests**: `TST-MAP-076`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `assets/mapsforge_themes/outdoor_cycling_topo.xml`, `assets/mapsforge_themes/amoled_outdoor_dark.xml`, `assets/mapsforge_themes/outdoor_hiking_trail.xml`, `assets/mapsforge_themes/amoled_hiking_trail_dark.xml`, `assets/mapsforge_themes/minimal_course_light.xml`, `assets/mapsforge_themes/minimal_course_amoled.xml`, `assets/mapsforge_themes/period_muted_light.xml`, `assets/mapsforge_themes/period_muted_dark.xml`, `OfflineMapRenderTheme.kt`, `OfflineMapThemeManager.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineMapStorage.kt`, `OfflineMapPreferences.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineOsmPreviewTileCache.kt`, `PeriodSummaryCard.kt`, `ATrainingTrackerMap.kt`, `MapScreenWithTrack.kt`, `FullScreenWorkoutMapOverlay.kt`, `TrackOnMapScreen.kt`, `RouteOnMapScreen.kt`, `SensorGridScreen.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `ATrainingTrackerApp.kt`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`)
- **Rationale**: Combines crisp bundled cycling/hiking/minimal Mapsforge v5 render themes (with smoothed cubic contour lines and muted Period backgrounds) with a 2-tap in-map base-source switcher (`Google Maps` vs. `Offline OSM`) while keeping theme selection sport-aware (`ATT-8173`, refined through `ATT-10170`).
- **Description**:
  1. *Six Built-In Light/AMOLED Sport Themes (`REQ-MAP-073.1`)*: `OfflineMapRenderTheme` and `OfflineMapThemeManager` SHALL bundle 6 Light/AMOLED Mapsforge v5 themes (`CYCLING_GRAVEL`, `HIKING_TRAIL`, `MINIMAL_COURSE`, `MAPSFORGE_DEFAULT`, `MAPSFORGE_BIKER`, `MAPSFORGE_MOTORIDER`) featuring smoothed cubic contour rendering (`curve="cubic"`), Freizeitkarte trail classifications, and exclusive-negation tag selectors without double-drawing contours.
  2. *Hot-Swappable Reactive Render Themes (`REQ-MAP-073.2`)*: `OfflineMapThemeManager` and `OfflineMapTileProviderManager` SHALL hot-swap Mapsforge `XmlRenderTheme` definitions on the live tile provider whenever Light/AMOLED theme mode, effective sport theme, or hillshading changes without leaving mixed tiles in memory.
  3. *2-Tap In-Map Base Layer Switcher (`REQ-MAP-073.3`)*: `OfflineMapLayerSwitcher` SHALL expose a bottom sheet reachable in at most 2 taps across live tracking, aftermath, route, segment, and climb map screens allowing instantaneous toggle between `Google Maps` and `Offline OSM` plus quick access to `OfflineMapsScreen`, session-only style preview, and 3D hillshading.
  4. *Legacy Custom Theme Migration (`REQ-MAP-073.4`)*: `OfflineMapPreferences` SHALL migrate legacy persisted `"CUSTOM"` render theme values safely to `CYCLING_GRAVEL` without runtime exceptions (`ATT-10048`).
  5. *Isolated Muted Period & Heatmap Slot (`REQ-MAP-073.5`)*: `PeriodSummaryCard` and `InteractivePeriodMap` / `PeriodMapScreen` SHALL render dedicated clutter-suppressed `period_muted_light.xml` / `period_muted_dark.xml` themes via an isolated muted provider/cache namespace so outdoor workout/route/navigation maps retain full trail detail (`ATT-10033`).
  6. *Android `libcore`-Compatible Theme XML Validation (`REQ-MAP-073.6`, `ATT-10990`)*: `OfflineMapThemeManager.validateThemeXml()` SHALL tolerate XML parsers that throw `UnsupportedOperationException` when disabling XInclude awareness on Android `libcore` so all bundled Mapsforge render theme XML assets validate as `true` on real Android runtimes while continuing to disable XInclude on supporting parsers and rejecting `<!DOCTYPE` / `<!ENTITY` payloads as `false`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* Offline OSM is active on any map screen, *When* toggling Light/Dark theme or selecting `Offline OSM` / `Google Maps` via `OfflineMapLayerSwitcher`, *Then* tiles re-render immediately without stale cross-theme tile bleed-through and Period heatmaps remain uncluttered.
  - *Given* an Android `libcore` XML parser whose `setXIncludeAware(false)` throws `UnsupportedOperationException`, *When* `OfflineMapThemeManager.validateThemeXml()` validates a bundled Mapsforge theme XML vs. a `<!DOCTYPE`/`<!ENTITY` payload, *Then* the bundled theme validates `true` and the XXE payload validates `false`.
- **Invariants**: File-based thread synchronization, off-main-thread I/O decoding, and `<= 1,500` LoC/file; `0` XML syntax errors across all 8 bundled theme XMLs; 9-locale parity in `strings_offline_maps.xml`.
- **Requirement Archaeology & Chesterton's Fence Audit (`REQ-PRO-022`)**:
  1. *Original Requirement ID & Target*: Amends `REQ-MAP-073` in `docs/requirements/req_maps_navigation.md` targeting `OfflineMapThemeManager.kt:287` (`validateThemeXml`).
  2. *Historical Origin & Commit Trace*: `4fb5efd9` (`ATT-10048`) retained `validateThemeXml()` with unguarded `isXIncludeAware = false` inside outer `runCatching { ... }.getOrDefault(false)`.
  3. *Root Reason for Existing Formulation*: Disabled XInclude alongside DTD/entity features to keep bundled/parsed Mapsforge theme XML validation XXE-safe.
  4. *Preservation of Core Invariants*: Guarding `isXIncludeAware = false` preserves XInclude disabling on supporting parsers and retains `FORBIDDEN_XML_CONSTRUCTS`, all 4 `setFeature(...)` flags, and `doc.doctype == null` checks while fixing false-negative returns on real Android `libcore`.

### REQ-MAP-080: Offline `.hgt` DEM Packs: Local SRTM/Sonny Reader, Scoped Storage & Lifecycle-Coupled Offline Integration [Verified]
- **Tests**: `TST-MAP-080`
- **System Requirement(s)**: `SYSREQ-DEX-008`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `HgtDemReader.kt`, `OfflineDemStorage.kt`, `OfflineDemImporter.kt`, `OfflineDemTilePlanner.kt`, `OfflineMapRepository.kt`, `AttFusedDemResolver.kt`, `GpxRouteImporter.kt`, `OfflineDemSection.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`)
- **Rationale**: Enables fully offline elevation queries for `AttFusedDemResolver` and 2D GPX/TCX imports using binary SRTM1/SRTM3 `.hgt` DEM tiles stored in Mapsforge-compatible `dem/` directories (`ATT-10046`, refined `ATT-10166`).
- **Description**:
  1. *Binary SRTM1 & SRTM3 Bilinear Reader (`REQ-MAP-080.1`)*: `HgtDemReader` SHALL parse big-endian 16-bit signed `.hgt` tiles at both SRTM1 (`3601x3601`) and SRTM3 (`1201x1201`) resolutions using bilinear interpolation while rejecting void (`-32768`) samples cleanly.
  2. *Flat Scoped `dem/` Storage Layout (`REQ-MAP-080.2`)*: `OfflineDemStorage` SHALL store canonical `<N|S>dd<E|W>ddd.hgt` files inside a flat `dem/` subdirectory compatible with `DemFolderFS` and validate zip-stream integrity on import.
  3. *Offline-First Fused DEM Resolution (`REQ-MAP-080.3`)*: `AttFusedDemResolver` SHALL query local `.hgt` DEM tiles before falling back to SQLite elevation cache or remote Open-Elevation API lookups.
  4. *Offline 2D GPX/TCX Elevation Enrichment (`REQ-MAP-080.4`)*: `GpxRouteImporter` SHALL enrich routes lacking altitude from local `.hgt` tiles via `ElevationService` / `HgtDemReader` prior to attempting network DEM fallback so imported routes work identically offline.
  5. *`.map`-Coupled Automatic DEM Storage Summary (`REQ-MAP-080.5`)*: `OfflineDemSection`, `StorageAndControlsCard`, and `OfflineMapsScreen` SHALL display unified `.map` + `.hgt` DEM storage consumption and SRTM1 attribution while keeping `.hgt` provisioning coupled to installed `.map` regions (`ATT-10166`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `N48E009.hgt` is stored in `dem/` and the device is offline, *When* importing a 2D GPX route inside that tile or querying `AttFusedDemResolver`, *Then* bilinearly interpolated elevations are resolved locally with zero network requests.

### REQ-MAP-081: Offline OSM 3D Hillshading via Mapsforge `HillsRenderConfig` & Automatic `.map`-Coupled Skadi SRTM1 DEM Lifecycle [Verified]
- **Tests**: `TST-MAP-081`
- **System Requirement(s)**: `SYSREQ-DEX-008`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `OfflineHillshadingConfigFactory.kt`, `OfflineDemTilePlanner.kt`, `OfflineDemDownloadWorker.kt`, `OfflineDemImporter.kt`, `OfflineDemStorage.kt`, `OfflineMapRepository.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineMapPreferences.kt`, `OfflineMapDownloadWorker.kt`, `OfflineBaseMapHelper.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineDemSection.kt`, `OfflineMapsScreen.kt`, `OfflineMapsViewModel.kt`, `assets/mapsforge_themes/*.xml`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`)
- **Rationale**: Adds shaded topographic relief over Mapsforge vector maps driven automatically by `.hgt` DEM tiles fetched for installed `.map` regions (`ATT-10047`, refined `ATT-10166`, `ATT-10168`).
- **Description**:
  1. *Mapsforge `HillsRenderConfig` Factory (`REQ-MAP-081.1`)*: `OfflineHillshadingConfigFactory` SHALL construct a Mapsforge `HillsRenderConfig` backed by `DemFolderFS`, `AdaptiveClasyHillShading`, and `MemoryCachingHgtReaderTileSource` whenever hillshading is enabled and valid `.hgt` tiles exist in `dem/`.
  2. *Bit-Indexed Tile Cache Isolation on Hillshading Toggle (`REQ-MAP-081.2`)*: `MapsforgeOfflineTileProvider` and `OfflineMapTileProviderManager` SHALL isolate cached tile keys by hillshading active state and bump/reload active providers immediately whenever hillshading switches or DEM coverage changes.
  3. *Calibrated Light & AMOLED Dark Hillshading Rules (`REQ-MAP-081.3`)*: Bundled Light and AMOLED Dark Mapsforge v5 XML render themes SHALL declare calibrated `<hillshading>` layer rules (`zoom-min`, `magnitude`) tuned for readability in outdoor sunlight and night mode.
  4. *Shared Dual Toggles Across Offline Maps & Map Layers (`REQ-MAP-081.4`)*: Both `StorageAndControlsCard` (`OfflineMapsScreen`) and `OfflineMapLayerSwitcher` SHALL expose reactive **3D Hillshading** switches coordinated via `OfflineMapPreferences` so changes propagate instantaneously across screens.
  5. *`ATT-10166` Automatic `.map`-Coupled DEM Lifecycle & Ocean-Tile Tolerance (`REQ-MAP-081.5`)*: `OfflineDemTilePlanner` and `OfflineMapRepository` SHALL trigger missing Skadi SRTM1 `.hgt.gz` DEM downloads automatically on `.map` download completion (bounded to `<= 64` tiles per job), record HTTP `404` ocean tiles to prevent repeat fetches, and garbage-collect unreferenced `.hgt` tiles safely respecting overlapping regional borders on `.map` deletion.
  6. *Background DEM Download Progress & Retry Execution (`REQ-MAP-081.6`)*: `OfflineDemDownloadWorker` SHALL execute `.hgt.gz` downloads with GZIP-bomb validation, Wi-Fi/cancellation support, direct `NotificationManagerCompat` progress updates (`finally`-cleaned), and immediate provider invalidation without requiring `FOREGROUND_SERVICE_DATA_SYNC` (`ATT-10168`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an installed `.map` region with downloaded `.hgt` tiles and 3D Hillshading enabled, *When* toggling Hillshading in `OfflineMapLayerSwitcher` or `StorageAndControlsCard`, *Then* relief shading toggles immediately on active tiles with zero cross-state cache corruption.
- **Invariants**: `OfflineMapTileProviderManager` exposes reactive `StateFlow` handles; no `FOREGROUND_SERVICE_DATA_SYNC` or `setForeground()` (`ATT-10168`).

### REQ-MAP-082: Sport-Specific Offline OSM Render Theme Hierarchy, Persistence, Auto-Detection & Map Integration [Verified]
- **Tests**: `TST-MAP-082`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `SportTypeDatabaseManager.java`, `EquipmentAndSportTypeDiscoveryManager.kt`, `SportTypesRepository.kt`, `LiveSportTypeDetector.kt`, `BANALServiceRepository.kt`, `OfflineMapRenderTheme.kt`, `OfflineMapPreferences.kt`, `OfflineMapThemeResolver.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineBaseMapHelper.kt`, `OfflineMapLayerSwitcher.kt`, `ATrainingTrackerMap.kt`, `MapDetailLayout.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `FullScreenWorkoutMapOverlay.kt`, `RouteOnMapScreen.kt`, `SegmentOnMapScreen.kt`, `ClimbOnMapScreen.kt`, `MapScreenWithTrack.kt`, `MapFragmentWithTrackViewModel.kt`, `TrackingMapState.kt`, `TrackingMapStateFlowBuilder.kt`, `SensorGridScreen.kt`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`)
- **Rationale**: Automatically tailors Offline OSM map styling to each sport (e.g., cycling/MTB tracks for bikes, contour/trail clarity for hiking/running) via a 3-tier resolution cascade (`ATT-10053`).
- **Description**:
  1. *`SportType.db` v5 Per-Sport Theme Persistence (`REQ-MAP-082.1`)*: `SportTypeDatabaseManager` (`v5`) and `SportTypesRepository` SHALL persist optional `osm_render_theme` overrides per `SportType` (migrating safely from v4 without data loss) alongside reactive change notifications.
  2. *3-Tier Sport Render Theme Resolution Hierarchy (`REQ-MAP-082.2`)*: `OfflineMapThemeResolver` SHALL resolve the effective `OfflineMapRenderTheme` in strict priority order: (1) explicit `SportType` override, (2) `BSportType` group fallback (`BIKE` -> `CYCLING_GRAVEL`, `RUN` -> `HIKING_TRAIL`, `OTHER` -> global), and (3) global fallback preference (`OfflineMapPreferences`).
  3. *Live Tracking Sport Auto-Detection (`REQ-MAP-082.3`)*: `LiveSportTypeDetector` and `BANALServiceRepository` SHALL combine explicit sport selection, linked equipment sensors, and kinematic motion inference to feed the active live sport context into `TrackingMapState` so live tracking maps switch Offline OSM themes automatically.
  4. *Full Surface & Cache Isolation Integration (`REQ-MAP-082.4`)*: All interactive map surfaces (`ATrainingTrackerMap`, Workout/Route/Segment/Climb Detail, Live Tracking) SHALL pass context `sportTypeId` / `bSportType` into `OfflineMapTileProviderManager`, which isolates decoded PNG tiles cleanly by resolved `(renderTheme, isDark, hillshading, isMuted)` key.
  5. *Pre-Workout & Review Surface Propagation (`REQ-MAP-082.5`)*: Pre-workout map previews and aftermath detail tabs (`TrackOnMapScreen`, `RouteOnMapScreen`, `SegmentOnMapScreen`, `ClimbOnMapScreen`) SHALL preserve the item's own sport render theme instead of resetting to global defaults.
  6. *Session-Only Layer Switcher Style Override (`REQ-MAP-082.6`)*: `OfflineMapLayerSwitcher` SHALL allow an athlete to override the active map's render style temporarily for the current screen session without overwriting saved `SportType` or global defaults.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `Bike` defaults to `CYCLING_GRAVEL` and `Run` defaults to `HIKING_TRAIL`, *When* viewing a cycling workout vs. a running workout or auto-detecting cycling sensors during live tracking, *Then* each map surface renders with the resolved sport theme and isolated tile cache entries.
- **Invariants**: Thread-safe `MapsforgeOfflineTileProvider` rendering (`synchronized` guard) and reactive `StateFlow` provider updates; `SportType.db` v5 migration preserves legacy rows.

### REQ-MAP-084: Sport-Specific Offline OSM Map Style Configuration UI in `EditSportTypeDialog` and `OfflineMapsScreen` [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-084`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `SportTypeRow.kt`, `SportTypeDatabaseManager.java`, `SportTypesRepository.kt`, `SportTypeViewModel.kt`, `EditSportTypeDialog.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineMapSportStylesSection.kt`, `OfflineMapsViewModel.kt`, `OfflineMapsScreen.kt`, `values*/strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`: `en`, `de`, `es`, `fr`, `it`, `ja`, `nl`, `pl`, `pt`)
- **Rationale**: Gives athletes discoverable controls to inspect and customize the 3-tier Offline OSM theme cascade (`SportType -> BSportType -> Global`) both inline inside `EditSportTypeDialog` and centrally inside `OfflineMapsScreen` (`ATT-10054`).
- **Description**:
  1. *`EditSportTypeDialog` OSM Map Style Selector (`REQ-MAP-084.1`)*: `EditSportTypeDialog` SHALL expose an **Offline Map Style** selector for all sport types (both editable custom sports and locked default sports `Bike`, `Run`, and `Other`) offering *"Inherit from `<BSportType>` (`<Effective Theme Name>`)"* (`NULL` override) plus all 6 built-in presets, dynamically updating the inherited preview label when `BSportType` changes inside the dialog and persisting the chosen override on save while preserving `gcSubSport`.
  2. *`OfflineMapsScreen` Sport Map Styles Hierarchy (`REQ-MAP-084.2`)*: `OfflineMapsScreen` SHALL provide a **Sport Map Styles** configuration section containing the **Global Fallback** selector at the top (retaining all 6 built-in presets and automatic Light/Dark summary) followed by a hierarchical grouped list organized by `BSportType` (`BIKE`, `RUN`, `UNKNOWN`/`OTHER`), where each `BSportType` header edits its Tier-2 fallback (*"Inherit Global (`<Global Theme>`)"* or preset) and each nested active `SportType` row visually distinguishes *Inherited* vs. *Explicit Override* with inline editing.
  3. *Reactive Bidirectional Sync & Inheritance Cascade (`REQ-MAP-084.3`)*: `OfflineMapsScreen` and `EditSportTypeDialog` SHALL observe reactive theme and sport-type change streams so edits made on either screen immediately reflect on the other and modifying a `BSportType` or Global fallback immediately cascades to all inheriting child `SportType` rows without manual refresh.
  4. *9-Language Localization Parity & Stress-Locale Ergonomics (`REQ-MAP-084.4`)*: All new labels, inheritance format strings, and Inherited/Override badges SHALL maintain 9/9 localization parity in `values*/strings_offline_maps.xml` with indexed positional format specifiers (`%1$s`, `%2$s`), zero inline emojis, and zero mid-word wrapping or horizontal overflow across `en`/`de`/`pl` at `360.dp` width and `1.3x` font scale.
  5. *Backwards Compatibility & Persistence Preservation (`REQ-MAP-084.5`)*: Saving sport-type edits without altering map style semantics SHALL preserve existing `SportType.db` v5 schema compatibility and legacy `gcSubSport`-only persistence without requiring a database schema migration.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* the user edits `MTB` in `EditSportTypeDialog` or changes `BSportType.RUN` in `OfflineMapsScreen`, *When* saving or switching selectors, *Then* `SportType.db` persists overrides while inheriting rows update reactively across both screens.

### REQ-MAP-087: Offline Map Preferences Hydration, Chunked Download Validation, Non-Destructive Install & Queue Safety, Redirect Host Allowlisting, Cancellation Propagation & Mapsforge Resource/Mercator Resilience [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-087`
- **System Requirement(s)**: `SYSREQ-TRK-009`, `SYSREQ-DEX-008`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `OfflineMapPreferences.kt`, `OfflineMapDownloadWorker.kt`, `OfflineMapRepository.kt`, `OfflineMapPartialDownloadStore.kt`, `OfflineMapZipExtractor.kt`, `OfflineMapDownloadQueue.kt`, `OfflineMapCatalog.kt`, `OfflineDemDownloadWorker.kt`, `OfflineDemTilePlanner.kt`, `OfflineMapDirectoryBrowser.kt`, `OfflineMapsViewModel.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineMapTileIndexReader.kt`, `OfflineMapThemeResolver.kt`
- **Rationale**: Eliminates preference hydration wipes, false chunked-HTTP-200 download truncations, destructive fallback file replacement, `.part` deletion on transient install errors, trailing ZIP-bomb draining, pending queue drops/lock-across-IPC hazards, HTTPS redirect host allowlist bypasses, swallowed cancellations/errors, Mapsforge FD leaks, muted dark-mode reload drift, polar Mercator crashes, and permanent fallback theme caching identified in KW50 Code Review `ATT-10183` (`G-01`–`G-06`, ticket `ATT-10232`).
- **Description**:
  1. *Complete Pre-Write Disk Hydration (`REQ-MAP-087.1`)*: `OfflineMapPreferences` SHALL hydrate all persisted offline-map preference keys from disk before applying any write via `setBaseSource`, `setWifiOnlyDownloads`, or `setHillshadingEnabled` so mutating a single preference prior to the first read never resets unrelated persisted preferences (`renderTheme`, per-sport overrides, or unavailable elevation tile IDs) to defaults.
  2. *Authoritative vs. Estimated Download Size Validation (`REQ-MAP-087.2`)*: `OfflineMapDownloadWorker` SHALL distinguish authoritative server-declared byte lengths (HTTP `206` `Content-Range` total or positive HTTP `200` `Content-Length`) from approximate catalog size estimates so chunked HTTP `200` downloads without `Content-Length` do not fail exact byte-count truncation checks or persist approximate totals as resume validators while still rejecting empty payloads and authoritative length mismatches.
  3. *Non-Destructive Replacement, Retriable Install, Bounded ZIP Extraction & Non-Dropping Queue Promotion (`REQ-MAP-087.3`)*: `OfflineMapRepository`, `OfflineMapPartialDownloadStore`, `OfflineMapZipExtractor`, and `OfflineMapDownloadQueue` SHALL preserve existing valid target files and metadata on fallback replacement failures, retain completed `.part` archives as retriable interruptions on transient atomic-install failure, stop reading ZIP archives immediately after extracting the `.map` entry with bounded skipping of preceding non-`.map` entries, and retain pending queued regions without holding queue state locks across external scheduler calls when promotion transiently fails.
  4. *Per-Hop Trusted Mirror Host Redirect Allowlisting (`REQ-MAP-087.4`)*: `OfflineMapDownloadWorker`, `OfflineDemDownloadWorker`, and `OfflineMapDirectoryBrowser` SHALL verify before accepting any response status or body that every HTTPS redirect hop targets an allowlisted host (`download.mapsforge.org` or `download.freizeitkarte-osm.de` for map/catalog requests; `elevation-tiles-prod.s3.amazonaws.com` or regional `elevation-tiles-prod.s3[.-]<region>.amazonaws.com` for DEM requests) and reject any redirect to an unlisted host.
  5. *Structured Cancellation & Fatal Error Propagation (`REQ-MAP-087.5`)*: `OfflineMapDownloadWorker`, `OfflineDemDownloadWorker`, and `OfflineMapsViewModel` SHALL propagate coroutine cancellation (`CancellationException`) after local cleanup and propagate fatal JVM `Error` instances instead of swallowing them in broad catch handlers.
  6. *Mapsforge FD Cleanup, Muted Dark-Mode Reload Parity, Polar Mercator Clamping & Transient Theme Lookup Recovery (`REQ-MAP-087.6`)*: `MapsforgeOfflineTileProvider`, `OfflineMapTileProviderManager`, `OfflineMapTileIndexReader`, and `OfflineMapThemeResolver` SHALL release opened `MultiMapDataStore` and render resources on any initialization failure, pass `lastObservedMutedDarkMode` and theme metadata on every muted-provider load and reload, clamp coordinates to Web Mercator latitude bounds (`±85.05112878°`) and reject non-finite inputs before tile projection, and avoid caching fallback sport theme entries when `SportTypesRepository` lookup fails transiently.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* persisted offline-map preferences on disk in a cold process before any read, *When* `setBaseSource`, `setWifiOnlyDownloads`, or `setHillshadingEnabled` is invoked first, *Then* all unrelated persisted preferences remain intact across subsequent reads.
  - *Given* a chunked HTTP `200` map response omitting `Content-Length` whose valid payload differs from the catalog estimate, *When* `OfflineMapDownloadWorker` downloads it, *Then* installation succeeds without `ERR_TRUNCATED_DOWNLOAD` while an authoritative `Content-Length` mismatch or empty payload still fails.
  - *Given* a fallback file replacement I/O error, a transient `onAtomicInstall` failure, a trailing ZIP-bomb entry after `.map`, or a transient `null` queue promotion, *When* each component executes, *Then* the existing valid target remains intact, the completed `.part` is preserved for retry, trailing ZIP entries are not drained, and pending queue items remain preserved without holding locks across external scheduler calls.
  - *Given* an HTTPS redirect to an unlisted host, a coroutine `CancellationException` / JVM `Error`, a Mapsforge init failure, a muted dark-mode reload, a polar latitude (`±89.5°`), or a transient `SportTypesRepository` error, *When* triggered, *Then* the untrusted redirect is rejected before status/body consumption, cancellation/error propagates, FDs are closed, muted dark mode stays true, polar lookups succeed without throwing, and subsequent sport theme lookups recover cleanly.

---

## 2. Workout Detail Tracks, Scrubber Analytics, Previews & Thermal Heatmaps
*Post-workout map inspection, multi-source track comparison, bidirectional chart/map scrubbers, zero-OpenGL Offline OSM preview cards, and adaptive/line-density thermal heatmaps.*

### REQ-MAP-001: Interactive workout tracks with "Roughness" [Implemented]
- **Tests**: `TST-REG-001`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ATrainingTrackerMap.kt`, `MapLayers.kt`, `MapModels.kt`
- **Rationale**: Allows athletes to inspect recorded GPS/Fused paths with optional elevation-grade and zoom-scaled roughness rendering on post-workout detail maps.
- **Description**: `ATrainingTrackerMap` and `MapLayers` SHALL render recorded workout tracks (`MapTrack`) interactively with support for configurable stroke width, zoom-adaptive roughness/detail presentation, and start/end/apex markers.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a completed workout with valid location samples, *When* viewed on the Workout Detail map, *Then* its track polyline renders accurately with interactive pan/zoom and track markers.

### REQ-MAP-011: Multi-Track Selection (Workout Details) [Verified]
- **Tests**: `TST-UI-055`, `TST-PER-052`
- **System Requirement(s)**: Derived (SW-only) — Post-workout multi-track UI inspection and track comparison.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapModels.kt`, `WorkoutRepository.kt`, `TrackOnMapScreen.kt`, `PeriodMapScreen.kt`, `WorkoutClusterHeatmapScreen.kt`, `WorkoutClustersScreen.kt`
- **Rationale**: Lets athletes compare multiple simultaneously recorded positioning tracks (`BEST`, `GPS`, `GOOGLE_FUSED`, `ATT_FUSED`) without cluttering the inline map or loading missing optional sources (`ATT-8080`).
- **Description**:
  1. *Distinct `TrackType` Visual Identity (`REQ-MAP-011.1`)*: `TrackType` SHALL preserve distinct colors and stroke styling for `BEST`, `GPS`, `GOOGLE_FUSED`, and `ATT_FUSED` (excluding removed `NETWORK` tracks), keeping primary `BEST` enabled by default while starting technical tracks unchecked (`BEST` dotted in emerald when overlaid on primary).
  2. *On-Demand Non-Empty Optional Track Loading (`REQ-MAP-011.2`)*: `TrackOnMapAftermathViewModel` and `WorkoutRepository` SHALL query which non-empty optional technical track sources exist for a workout and load optional polylines only for sources the user enables.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout containing `BEST`, `GPS`, and `ATT_FUSED` tracks, *When* opening Workout Details -> Map, *Then* only the primary track renders initially while enabling an optional technical source loads and overlays it in its distinct color/pattern.

### REQ-MAP-012: Track Selection Menu [Verified]
- **Tests**: `TST-UI-055`, `TST-PER-052`
- **System Requirement(s)**: Derived (SW-only) — Software map UI track selection menu presentation.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `TrackOnMapScreen.kt`, `MapModels.kt`, `strings.xml`
- **Rationale**: Provides localized technical track selection labels without blocking map interactions on Workout Detail screens (`ATT-8080`).
- **Description**: `TrackOnMapScreen` SHALL present a bottom-sheet layer menu displaying localized labels exclusively for the optional technical track sources (`GPS`, `Google Fused`, `ATT Fused`) that exist in the workout, toggling each source independently without obscuring the primary map controls (`ATT-9716`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout with optional technical track data, *When* opening the Layers sheet, *Then* only non-empty optional sources appear with checkboxes that toggle their overlay state cleanly.

### REQ-MAP-013: Persistent Map Selection [Verified]
- **Tests**: `TST-UI-056`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackOnMapAftermathViewModel.kt`, `MyPreferenceManager.kt`
- **Rationale**: Remembers the athlete's preferred map inspection layer toggles across workout detail sessions.
- **Description**: `TrackOnMapAftermathViewModel` and `MyPreferenceManager` SHALL persist and restore user-selected map inspection toggles (`TRACKS`, `ROUTES`, `SEGMENTS`, `CLIMBS`, and `TrackType` technical track preferences) across sessions.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a user disables or enables an optional track or spatial layer preference, *When* reopening Workout Details on another workout, *Then* the persisted preference state is restored.

### REQ-MAP-069: Full-Screen Workout Map Mode with Optional Technical Track Source Toggles [Verified]
- **Tests**: `TST-MAP-072`
- **System Requirement(s)**: Derived (SW-only) — Full-screen post-workout map inspection UI with track source toggles.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutMapLayerModels.kt`, `FullScreenWorkoutMapOverlay.kt`, `ATrainingTrackerMap.kt`, `WorkoutDetailTabbedContent.kt`, `TrackOnMapScreen.kt`, `strings_workout_details.xml`
- **Rationale**: Enables edge-to-edge post-workout map exploration with a streamlined optional technical track sheet matching the inline Workout Details Layers contract (`ATT-9029`, refined `ATT-9716`).
- **Description**:
  1. *Expand Button & Full-Screen Overlay (`REQ-MAP-069.1`)*: `TrackOnMapScreen` SHALL render an expand control launching `FullScreenWorkoutMapOverlay` edge-to-edge while syncing track selection, scrubber position, and active base-map source cleanly back to the inline Workout Details map.
  2. *Inherited Theme & Offline OSM Overlay Support (`REQ-MAP-069.2`)*: `FullScreenWorkoutMapOverlay` SHALL preserve the Workout Detail host `MaterialTheme`, keep `TERRAIN` (light) / `DarkMapStyle` (dark) base rendering or active Offline OSM tiles (`REQ-MAP-071`/`073`), and render spatial overlays (`Climbs`, `Segments`, `Known Locations`) reliably from cold start.
  3. *Streamlined Optional Technical Track Sheet (`REQ-MAP-069.3`)*: `WorkoutMapLayersSheet` SHALL hide itself when no optional technical tracks exist (`availableTechnicalTrackTypes.isEmpty()`), display only present optional track sources (`GPS`, `Google Fused`, `ATT Fused`) when non-empty while always rendering the recorded primary track, and persist user toggles via `MyPreferenceManager`.
  4. *9-Language Localization & System Back Handling (`REQ-MAP-069.4`)*: `FullScreenWorkoutMapOverlay` SHALL dismiss back to Workout Details on Back navigation and maintain 9-locale localization parity in `strings_workout_details.xml`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout opened on Workout Details -> Map, *When* tapping the Expand control, *Then* the map enters edge-to-edge full-screen mode showing the recorded track, spatial overlays, and (when present) the technical `Layers` sheet trigger while Back returns to the inline map.

### REQ-MAP-070: Collapsible Metric Scrubber Graph & Bidirectional Position Sync on Full-Screen Workout Map [Verified]
- **Tests**: `TST-MAP-073`
- **System Requirement(s)**: Derived (SW-only) — Collapsible metric scrubber graph on full-screen post-workout map UI.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `FullScreenWorkoutScrubberModels.kt`, `FullScreenWorkoutMapScrubberPanel.kt`, `FullScreenWorkoutMapOverlay.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `MapDetailLayout.kt`, `TelemetryChartGestures.kt`, `ElevationProfile.kt`, `TelemetryMetricGraph.kt`, `strings_workout_details.xml`
- **Rationale**: Lets athletes scrub elevation, speed, heart rate, power, cadence, and grade telemetry directly over the full-screen map while staying bidirectionally aligned with the inline Elevation tab (`ATT-9030`).
- **Description**:
  1. *Collapsible Bottom Scrubber Panel & Telemetry Selector (`REQ-MAP-070.1`)*: `FullScreenWorkoutMapScrubberPanel` SHALL dock cleanly at the bottom of `FullScreenWorkoutMapOverlay` with an expand/collapse toggle (`Elevation`, `Speed`, `Heart Rate`, `Power`, `Cadence`, `Grade` selector filtered to populated workout series) and interactive drag scrubbing.
  2. *Adaptive Safe Zone Insets & Metric Filtering (`REQ-MAP-070.2`)*: While expanded, the map container SHALL dynamically adjust bottom padding/insets so track framing and attribution badges remain clear of the scrubber card.
  3. *Live Readout Pill & Clear-Scrub Interaction (`REQ-MAP-070.3`)*: Scrubbing along the chart SHALL display a floating distance, time, and metric-value readout pill alongside the synced `ScrubMarkerLayer` map marker until explicitly dismissed or cleared.
  4. *Bidirectional Inline Sync (`REQ-MAP-070.4`)*: Entering or exiting `FullScreenWorkoutMapOverlay` SHALL preserve and keep coordinated the active scrub distance across both the full-screen panel and the inline Workout Detail map/elevation chart (`ATT-9030`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `FullScreenWorkoutMapOverlay` with expanded scrubber panel, *When* dragging along the telemetry graph and closing full-screen mode, *Then* the floating readout pill and map marker track smoothly and remain aligned with the inline elevation scrubber.

### REQ-MAP-032: Domain-Agnostic Scrubber Marker Synchronization & Telemetry Graph Auto-Centering [Verified]
- **Tests**: `TST-MAP-034`, `TST-UI-392`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map scrubber marker synchronization and telemetry graph auto-centering.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ATrainingTrackerMap.kt`, `MapLayers.kt`, `MapBehaviors.kt`, `MapDetailLayout.kt`, `TelemetryMetricGraph.kt`, `ElevationProfile.kt`, `FullScreenWorkoutMapScrubberPanel.kt`
- **Rationale**: Unifies map scrubber marker placement across workouts, routes, segments, climbs, and all telemetry charts so scrubbing any graph highlights the exact geodesic position without triggering camera jitter.
- **Description**:
  1. *Direct `PathPoint` Propagation (`REQ-MAP-032.1`)*: Map scrubber layers (`ScrubMarkerLayer`) SHALL bind directly to `PathPoint` coordinates rather than forcing every screen through workout-specific database schemas, supporting workouts, routes, segments, and climbs uniformly.
  2. *Telemetry Graph Auto-Centering & Smooth Tracking (`REQ-MAP-032.2`)*: `ScrubberController` (`MapBehaviors`) and chart scrubbers (`ElevationProfile`, `TelemetryMetricGraph`) SHALL update the active `ScrubMarkerLayer` position smoothly on scrub gesture changes and gently re-center only if the scrubbed location moves outside the visible viewport margin.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* any `MapDetailLayout` screen (workout, route, segment, or climb), *When* the user drags along the elevation or telemetry metric chart, *Then* the `ScrubMarkerLayer` marker tracks the exact distance point on the map smoothly without camera jumpiness.

### REQ-MAP-010: Toggleable Grade Legend [Verified]
- **Tests**: `TST-UI-051`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ElevationProfile.kt`
- **Rationale**: Helps users interpret slope-gradient colors cleanly without permanently cluttering small chart viewports.
- **Description**: `ElevationProfile` SHALL provide an interactive toggle to show or hide the slope-grade color legend alongside elevation charts.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an elevation chart with grade coloring, *When* toggling the legend control, *Then* the color-coded slope key expands or collapses cleanly.

### REQ-MAP-068: PathPreviewMap Immediate Bounds Camera Seeding, Layout Retry & WorkoutSummary Track Memoization [Verified]
- **Tests**: `TST-MAP-071`
- **System Requirement(s)**: Derived (SW-only) — PathPreviewMap bounds camera seeding and layout retry UI rendering.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PathPreviewMap.kt`, `WorkoutSummary.kt`
- **Rationale**: Eliminates `(0.0, 0.0)` Gulf of Guinea flashes and invisible unframed tracks when preview cards render asynchronously inside `LazyColumn` viewports (`ATT-8736`).
- **Description**:
  1. *Immediate Bounds Seeding & Layout-Ready Framing (`REQ-MAP-068.1`)*: `PathPreviewMap` SHALL seed its `CameraPositionState` directly from the path bounding-box midpoint and span zoom heuristic before first frame draw, and retry bounds camera movement on `onMapLoaded` / non-zero canvas size readiness without defaulting to `(0.0, 0.0)`.
  2. *Scroll-Stable Track Point Memoization (`REQ-MAP-068.2`)*: `WorkoutSummary` list cards SHALL memoize downsampled `PathPoint` preview lists stably across `LazyColumn` scroll cycles and skip redundant database track extraction when cached preview geometry already exists.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a `WorkoutSummary` or route list card entering the viewport, *When* `PathPreviewMap` initializes, *Then* the initial camera position immediately frames the activity midpoint and zooms cleanly once layout/map load completes without `(0.0, 0.0)` flash.
- **Invariants**: Track extraction uses non-blocking composable effects and preserves shard/file LoC limits (`ATT-8736`).

### REQ-MAP-078: Zero-OpenGL Offline OpenStreetMap Tile-Stitched Previews in `PathPreviewMap`, `PeriodSummaryCard`, `KnownLocationsScreen` & Reusable Preview Engine [Verified]
- **Tests**: `TST-MAP-078`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `OfflineOsmPreviewProjection.kt`, `OfflineOsmPreviewTileCache.kt`, `OfflineOsmPreviewCanvas.kt`, `OfflineOsmAttributionBadge.kt`, `PathPreviewMap.kt`, `PeriodSummaryCard.kt`, `KnownLocationsScreen.kt`, `MapUtils.kt`, `MapMemoryTrimHelper.kt`
- **Rationale**: Avoids instantiating multiple heavy OpenGL `MapView` hosts inside scrolling lists (`PathPreviewMap`, `PeriodSummaryCard`, `KnownLocationsScreen`) by stitching decoded Offline OSM PNGs into a pure Compose Canvas when Offline OSM is enabled (`ATT-9851`, extended `ATT-9852`).
- **Description**:
  1. *Pure-JVM Web Mercator Projection (`REQ-MAP-078.1`)*: `OfflineOsmPreviewProjection` SHALL compute Web Mercator (`EPSG:3857`) aspect-ratio-preserving bounds fitting, integer tile zoom selection, tile-range grid indices, and screen pixel coordinate projections purely deterministically with zero Android SDK dependencies.
  2. *Bounded Decoded Bitmap Tile LRU Cache (`REQ-MAP-078.2`)*: `OfflineOsmPreviewTileCache` SHALL cache decoded preview tile bitmaps (`RGB_565` opaque base / `ARGB_8888` transparent overlay) inside a memory-bounded byte LRU (`4 MiB` low-RAM / `8 MiB` standard) fenced by provider revision and wired into `MapMemoryTrimHelper`.
  3. *Composable Tile-Stitched Preview Canvas (`REQ-MAP-078.3`)*: `OfflineOsmPreviewCanvas` SHALL fetch covered Mapsforge base tiles (and optional overlay tile providers / `underlayContent`) asynchronously off the main thread without blocking list scroll, automatically refreshing whenever theme, hillshading, or installed maps change.
  4. *Shared Vector Path, Marker & Overlay Parity (`REQ-MAP-078.4`)*: `OfflineOsmPreviewCanvas` SHALL support vector path polylines, POI/sensor/start/end markers, transparent `overlayTileProvider` thermal heatmaps, and centered heart glyphs via shared marker bitmap helpers (`MapUtils`).
  5. *`PathPreviewMap` Zero-OpenGL Switch & Fallback (`REQ-MAP-078.5`)*: When Offline OSM mode is active and installed `.map` archives cover the target bounds, `PathPreviewMap` SHALL render `OfflineOsmPreviewCanvas` instead of a Google Maps `MapView`, falling back transparently to `PathPreviewLiveMap` (Google Maps Lite Mode) whenever Offline OSM is off or uncovered.
  6. *`PeriodSummaryCard` Offline OSM & Heatmap Preview (`REQ-MAP-078.6`)*: `PeriodSummaryCard` SHALL render Offline OSM muted preview canvases for `DAY` polylines and `WEEK`/`MONTH`/`YEAR` transparent thermal `PolylineHeatmapTileProvider` overlays whenever `OfflineMapRepository` covers the period bounds (`ATT-10033`).
  7. *`KnownLocationsScreen` Offline OSM Geofence Thumbnail (`REQ-MAP-078.7`)*: `KnownLocationsScreen` (`Lieblingsorte`) cards SHALL render covered location thumbnails via `OfflineOsmPreviewCanvas` with latitude-scaled geofence circles, centered Material heart glyph markers, and compact attribution (`ATT-9852`, `ATT-10457`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* Offline OSM is active and `monaco.map` is installed, *When* scrolling Workouts, Routes, Clusters, Periods, or Known Locations within Monaco bounds, *Then* previews render stitched Mapsforge vector canvases without spawning `MapView` instances while uncovered bounds fall back cleanly to Google Maps.
- **Invariants**: Tile fetching executes off the UI thread (`Dispatchers.IO` / composable async effects); zero OpenGL context allocation inside `OfflineOsmPreviewCanvas`.

### REQ-MAP-083: High-Contrast Route & Known Location Preview Rendering with Muted Offline OSM Tiles, Cased Strokes, Compact Start/End Dots & Compact Attribution [Verified]
- **Tests**: `TST-MAP-083`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `OfflineOsmPreviewCanvas.kt`, `OfflineOsmAttributionBadge.kt`, `PathPreviewMap.kt`, `KnownLocationsScreen.kt`, `WorkoutClusterComponents.kt`, `MapUtils.kt`, `Color.kt`, `ImportBackupTabsScreen.kt`, `values/strings_offline_maps.xml`
- **Rationale**: Improves glanceability of route lines, heatmaps, and geofence pins over rich Offline OSM vector cartography without altering full-screen interactive maps (`ATT-10429`, refined `ATT-10457`).
- **Description**:
  1. *Theme-Aware Offline Preview Tile Muting (`REQ-MAP-083.1`)*: `OfflineOsmPreviewCanvas` SHALL support opt-in `muteBaseTiles = true` (retaining `false` default for `PeriodSummaryCard`), applying ~30% saturation + 25–30% light scrim in Light mode and ~45% saturation + 15–20% dark dim in Dark/AMOLED mode on `PathPreviewMap` and `KnownLocationsScreen` previews beneath crisp unmuted tracks/markers (`ATT-10457`).
  2. *Cache-Isolated Cased Route Polylines & Cluster Heatmaps (`REQ-MAP-083.2`)*: Decoded preview tile keys (`DecodedPreviewTileKey.isMuted`) SHALL isolate muted vs. unmuted tile slots cleanly while `PathPreviewMap` and cluster cards draw dp-scaled dark/light cased polylines over muted tiles so foreground tracks remain immediately readable.
  3. *Default Mid-Route Apex Pin Omission (`REQ-MAP-083.3`)*: Static `PathPreviewMap` preview cards SHALL omit the mid-route apex teardrop pin so the route geometry stays unobstructed while retaining interactive handles on lap-editing preview sheets (`CreateLapOnMapSheet`, `MoveLapBoundaryOnMapSheet`).
  4. *Compact Ringed Start/End Dot Markers (`REQ-MAP-083.4`)*: Preview maps on both Offline OSM and Google Maps Lite Mode SHALL render Start (`emerald`) and End (`red`) endpoints as compact `7–8 dp` white-ringed dots instead of oversized teardrop pins.
  5. *Compact `© OpenStreetMap` Preview Attribution (`REQ-MAP-083.5`)*: `OfflineOsmAttributionBadge(compact = true)` SHALL render an untruncated compact `© OpenStreetMap` badge at `8.5 sp` on preview thumbnails while `ATrainingTrackerMap` retains full localized attribution (`compact = false`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* Offline OSM is active across Workouts, Routes, Clusters, or Known Locations, *When* preview cards render in Light, Dark, or AMOLED mode, *Then* base tiles appear subtly muted beneath high-contrast cased strokes, compact Start/End dots, crisp unmuted Known Location geofences/hearts, and compact `© OpenStreetMap` attribution.

### REQ-MAP-085: Sport-Specific Offline OSM Render Themes on Map Preview Cards with Bounded Multi-Theme LRU (`ATT-10055`) [Verified]
- **Tests**: `TST-MAP-085`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `BoundedRenderThemePool.kt`, `PathPreviewMap.kt`, `OfflineOsmPreviewCanvas.kt`, `OfflineOsmPreviewTileCache.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapTileProviderManager.kt`, `MapMemoryTrimHelper.kt`, `WorkoutSummary.kt`, `RouteItem.kt`, `WorkoutClusterComponents.kt`, `WorkoutClusterSplitSheet.kt`, `CropWorkoutModels.kt`, `CropWorkoutViewModel.kt`, `CropWorkoutScreen.kt`, `CreateLapOnMapSheet.kt`, `MoveLapBoundaryOnMapSheet.kt`, `TrackOnMapScreen.kt`, `ImportBackupTabsScreen.kt`
- **Rationale**: Brings sport-specific Offline OSM render theme resolution to mixed-sport scrolling preview lists without triggering tile-provider reloads or Mapsforge `RenderThemeFuture` OOMs (`ATT-10055`).
- **Description**:
  1. *Sport-Specific Preview Theme Resolution & Caller Wiring (`REQ-MAP-085.1`)*: `PathPreviewMap` SHALL accept optional `sportTypeId: Long? = null` and `bSportType: BSportType? = null` (inferring `bSportType` from `path?.bSportType ?: paths.firstOrNull()?.bSportType` when omitted), resolve each card's effective `OfflineMapRenderTheme` reactively off the main thread via `rememberResolvedOfflineRenderTheme` (holding `isThemeReady = false` during cold asynchronous background lookup per `Rule 82`), and receive `sportTypeId` / `bSportType` from all sport-bearing preview callers (`WorkoutPathPreviewMap` / `WorkoutSummary` / `MilestoneShowcaseComponents`, `RouteItem`, `WorkoutClusterComponents`, `WorkoutClusterSplitSheet`, `CropWorkoutScreen`, `CreateLapOnMapSheet`, `MoveLapBoundaryOnMapSheet`, `ImportBackupTabsScreen`) while preserving `PeriodSummaryCard`'s isolated muted slot (`REQ-MAP-073.5`) and `KnownLocationsScreen`'s Tier-3 Global fallback resolution.
  2. *Theme-Isolated Decoded Preview Tile Cache (`REQ-MAP-085.2`)*: `OfflineOsmPreviewTileCache` (`DecodedPreviewTileKey`) and `OfflineOsmPreviewCanvas` SHALL key decoded `RGB_565` preview tiles by `(providerId, revision, renderTheme, isDark, x, y, zoom, isMuted)` while retaining the `4 MiB` low-RAM / `8 MiB` standard byte ceiling and revision fencing, guaranteeing zero tile collision or visual bleed-through between cards rendered with distinct sport themes over overlapping coordinates.
  3. *Bounded Multi-Theme Render-Theme LRU Pool & Zero Ping-Pong (`REQ-MAP-085.3`)*: `MapsforgeOfflineTileProvider` (`MapsforgeVectorTileEngine`) SHALL support multi-theme preview tile rendering over its single shared `MultiMapDataStore` / `DatabaseRenderer` / `ByteBoundedTileLruCache` without triggering `provider.reload()` ping-pong across mixed-sport lists, retaining at most `3` secondary compiled `RenderThemeFuture` instances on standard devices and `2` on low-RAM (`< 256 MB` / `isLowRamDevice`) devices inside a reference-counted LRU pool (`BoundedRenderThemePool`), reusing the primary `RenderThemeFuture` when a card matches the active primary theme, and releasing evicted `RenderThemeFuture` handles via `decrementRefCount()` safely once in-flight renders complete.
  4. *Memory-Pressure Eviction & Non-Blocking Trim (`REQ-MAP-085.4`)*: `MapMemoryTrimHelper.trimMemory(level)` (for `TRIM_MEMORY_RUNNING_LOW`, `TRIM_MEMORY_RUNNING_CRITICAL`, `>= TRIM_MEMORY_UI_HIDDEN`) and `MapMemoryTrimHelper.onLowMemory()` SHALL evict `OfflineOsmPreviewTileCache`, `OfflineOsmPreviewMarkerCache`, `MapsforgeOfflineTileProvider`'s compressed PNG LRU, and all retained secondary preview `RenderThemeFuture` instances without blocking the Android Main Thread (`REQ-STB-027.3`) and without closing open `.map` handles or breaking singleton provider identity.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* Offline OSM is enabled and a mixed-sport list renders Bike (`CYCLING_GRAVEL`) and Run (`HIKING_TRAIL`) previews over the same coordinates, *When* scrolling rapidly across 4+ render themes, *Then* each card displays its own resolved theme with zero tile bleed-through and active secondary render themes stay within the bounded LRU cap (`<= 3` standard / `<= 2` low-RAM).

### REQ-MAP-002: Training heatmaps (Cyan -> Indigo gradient) [Implemented]
- **Tests**: `TST-MAN-001`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, On-Device Manual
- **Implementation**: `ATrainingTrackerMap.kt`, `ThermalColorLut.kt`, `PolylineHeatmapTileProvider.kt`, `MapUtils.kt`
- **Rationale**: Visualizes spatial training density across multi-workout periods and cluster screens using an immediately distinguishable sequential gradient.
- **Description**: `ThermalColorLut` and heatmap tile rendering (`PolylineHeatmapTileProvider` / `createHeatmapProvider`) SHALL support a sequential blue thermal gradient (cyan through blue to deep indigo) to encode workout frequency across training maps.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* aggregated workout coordinates rendered as a thermal heatmap layer, *When* density increases along frequently traversed corridors, *Then* pixel intensity transitions smoothly across the sequential cyan-to-indigo gradient stops.

### REQ-MAP-014: Period FAB Hierarchy [Implemented]
- **Tests**: `TST-UI-057`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Integration
- **Implementation**: `PeriodMapScreen.kt`, `InteractivePeriodMap.kt`
- **Rationale**: Simplifies Period Detail Map navigation chrome by surfacing a primary center/focus action and secondary controls cleanly without visual clutter.
- **Description**: `PeriodMapScreen` SHALL organize its floating action controls into a single primary focus/center action and secondary toggle controls without competing primary FABs.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a Period Map view (`WEEK`, `MONTH`, `YEAR`, or `DAY`), *When* viewing floating controls, *Then* a clear primary FAB hierarchy controls framing and mode toggling cleanly.

### REQ-MAP-015: High-Fidelity Period Tracks [Implemented]
- **Tests**: `TST-UI-058`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PeriodsViewModel.kt`, `InteractivePeriodMap.kt`, `PeriodMapScreen.kt`, `PeriodSummaryCard.kt`
- **Rationale**: Preserves distinct route geometry and spatial legibility for individual day periods while avoiding visual overload on longer time spans.
- **Description**: `PeriodsViewModel`, `PeriodSummaryCard`, and `InteractivePeriodMap` SHALL render `DAY` period maps using high-fidelity distinct workout polylines while displaying aggregated density heatmaps for multi-day (`WEEK`, `MONTH`, `YEAR`) periods.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a `DAY` period vs. a `WEEK`/`MONTH`/`YEAR` period, *When* opening the card preview or full `PeriodMapScreen`, *Then* `DAY` renders distinct polylines and multi-day periods render thermal density overlays.

### REQ-MAP-016: Heatmap DSL Support [Implemented]
- **Tests**: `TST-MAP-010`
- **System Requirement(s)**: Derived (SW-only) — Software map heatmap rendering DSL.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapContentScope.kt`, `MapUtils.kt`, `PolylineHeatmapTileProvider.kt`
- **Rationale**: Integrates heatmap tile layers natively into `MapContentScope` alongside tracks, routes, and markers.
- **Description**: `MapContentScope` SHALL expose a declarative heatmap layer operation that renders weighted coordinates or polyline densities as a map `TileOverlay` inside `ATrainingTrackerMap`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a `MapContentScope` block declaring a heatmap layer, *When* `ATrainingTrackerMap` composes, *Then* the heatmap `TileOverlay` renders above base tiles and clears cleanly when toggled off.

### REQ-MAP-017: Adaptive Heatmap Performance [Verified]
- **Tests**: `TST-PERF-001`
- **System Requirement(s)**: Derived (SW-only) — Post-workout map visualization, heatmap rendering, and UI styling
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `MapUtils.kt`, `PeriodMapUtils.kt`, `PolylineHeatmapTileProvider.kt`
- **Rationale**: Prevents OOMs and main-thread stalls when computing heatmaps over 500+ annual workouts (`ATT-8324`).
- **Description**: `MapUtils`, `PeriodMapUtils`, and `PolylineHeatmapTileProvider` SHALL enforce bounded per-workout vertex budgets and adaptive spatial sampling/indexing so multi-hundred-workout period heatmaps render smoothly within bounded memory (`TST-PERF-001` 520-workout budget).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a full year containing 520 GPS workouts, *When* preparing and rasterizing period heatmap geometry, *Then* vertex allocation remains bounded within `TST-PERF-001` budgets without main-thread frame drops or OOM.

### REQ-MAP-018: Detailed Map View Heatmap Visibility [Implemented]
- **Tests**: `TST-MAP-020`
- **System Requirement(s)**: Derived (SW-only) — Software detailed map view heatmap layer visibility toggle.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapContentScope.kt`, `MapUtils.kt`, `PeriodMapUtils.kt`, `WorkoutClusterHeatmapScreen.kt`
- **Rationale**: Ensures athletes can toggle heatmap visibility cleanly on Period and Cluster detailed map views without stale overlay tiles persisting.
- **Description**: Detailed heatmap screens (`PeriodMapScreen`, `WorkoutClusterHeatmapScreen`) SHALL allow runtime toggling of heatmap overlay visibility and remove rendered heatmap tile overlays immediately when disabled.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an active Period or Cluster heatmap detail screen, *When* toggling the heatmap layer off, *Then* the heatmap tile overlay disappears immediately while base map and routes remain intact.

### REQ-MAP-056: Line-Density Polyline Heatmap Tile Provider & 256-Entry Sequential Blue Color LUT [Verified]
- **Tests**: `TST-MAP-058`
- **System Requirement(s)**: Derived (SW-only) — Line-density polyline heatmap tile provider visualization.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolylineHeatmapTileProvider.kt`, `ThermalColorLut.kt`, `MapUtils.kt`, `MapContentScope.kt`
- **Rationale**: Replaces blurry scattered radial point clouds with crisp corridor-aligned polyline rasterization (`ATT-4769` / `ATT-504`).
- **Description**:
  1. *Zoom-Exact Line-Density Tile Rasterization (`REQ-MAP-056.1`)*: `PolylineHeatmapTileProvider` SHALL rasterize overlapping workout polylines into `256x256` ARGB tiles using spatial bounding-box tile culling and additive per-pixel traversal accumulation rather than blurred point heatmaps.
  2. *256-Entry Sequential Blue LUT (`REQ-MAP-056.2`)*: `ThermalColorLut` SHALL map normalized pixel density (`1..255`) through a precomputed 256-entry RGBA lookup table interpolating from Light Cyan (`#00E5FF`) through Pure Blue (`#0000FF`) to Deep Indigo (`#311B92`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* multiple overlapping tracks crossing a tile bounding box, *When* `PolylineHeatmapTileProvider.getTile(x, y, zoom)` executes, *Then* intersecting segments rasterize crisply and encode repeat intensity via the 256-entry cyan-to-indigo LUT.

### REQ-MAP-057: Zoom-Adaptive Line-Density Heatmap Stroke Scaling, Warm Sequential Palette & Muted Base Map Styling [Verified]
- **Tests**: `TST-MAP-059`
- **System Requirement(s)**: Derived (SW-only) — Zoom-adaptive heatmap stroke scaling and warm color palette styling.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `PolylineHeatmapTileProvider.kt`, `ThermalColorLut.kt`, `Color.kt`, `PeriodMapUtils.kt`, `PeriodSummaryCard.kt`, `InteractivePeriodMap.kt`, `PeriodMapScreen.kt`, `DarkMapStyle.kt`
- **Rationale**: Prevents Period heatmap strokes from vanishing at regional overview zooms (`z <= 11`) and gives Periods a high-contrast warm thermal gradient over muted base cartography (`ATT-4933`).
- **Description**:
  1. *Zoom-Adaptive Heatmap Stroke Scaling (`REQ-MAP-057.1`)*: `PolylineHeatmapTileProvider` SHALL adapt stroke thickness dynamically with zoom level so regional overview corridors (`z <= 11`) stay clearly visible while street-level zoom (`z >= 15`) preserves crisp road separation.
  2. *Warm Sequential "Hot" Palette for Periods (`REQ-MAP-057.2`)*: Period heatmaps (`PeriodSummaryCard`, `InteractivePeriodMap`, `PeriodMapScreen`) SHALL render using `ThermalColorLut` warm sequential stops (`#FFF176` Light Yellow -> `#FF9800` Vibrant Orange -> `#E53935` Warm Red -> `#880E4F` Deep Dark Red) over desaturated base styling (`PeriodMapUtils` / `DarkMapStyle` / `period_muted_*.xml`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a multi-day Period map rendered at overview vs. street zoom, *When* inspecting tiles, *Then* corridor width scales smoothly with zoom and renders in the warm yellow-to-deep-red thermal gradient over muted base cartography.

### REQ-MAP-058: Decouple Workout Clusters Heatmap from Periods Styling & Restore Pre-ATT-4833 Visual Appearance [Verified]
- **Tests**: `TST-MAP-060`
- **System Requirement(s)**: Derived (SW-only) — Workout clusters heatmap visual styling decoupled from periods styling.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ThermalColorLut.kt`, `PolylineHeatmapTileProvider.kt`, `MapContentScope.kt`, `WorkoutClusterHeatmapScreen.kt`
- **Rationale**: Keeps `WorkoutClusterHeatmapScreen` using the classic sequential blue gradient (`#00E5FF` -> `#0000FF` -> `#311B92`) and standard terrain/dark map styling even after Periods adopted warm muted cartography (`ATT-4833` / `ATT-4933`).
- **Description**: `WorkoutClusterHeatmapScreen` and `ThermalColorLut` SHALL retain classic sequential blue cluster heatmap styling and unmuted Google/Offline Outdoor base cartography, decoupled from Period warm muted heatmap styling.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `WorkoutClusterHeatmapScreen` opened across repeated cluster rides, *When* comparing against `PeriodMapScreen`, *Then* Clusters render the classic blue LUT over standard terrain/dark base maps while Periods retain warm muted styling.

---

## 3. Spatial Geometry, Workout Extrema, Hotspots & Photo Map Markers
*Authoritative extrema placement, apex max-line displacement integrity, consolidated geodesic polyline progress/projection math, radar traffic hotspot icons, and toggleable geo-tagged workout photo markers.*

### REQ-MAP-019: Authoritative Sensor Extrema Spatial Positioning [Verified]
- **Tests**: `TST-MAP-021`
- **System Requirement(s)**: Derived (SW-only) — Post-workout extrema spatial marker placement on detail map.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackerService.java`, `LiveWorkoutSession.java`, `WorkoutSamplesDatabaseManager.java`, `ATrainingTrackerMap.kt`
- **Rationale**: Prevents spatial drift when annotating workout peak speed, HR, power, altitude, or cadence markers on the detail map by preserving exact coordinates captured with each sensor extremum.
- **Description**: `TrackerService`, `LiveWorkoutSession`, and `WorkoutSamplesDatabaseManager` SHALL record and resolve exact latitude/longitude coordinates alongside sensor extremum events so post-workout detail map pins sit accurately at the geographical site of each peak reading.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout recording max speed or max altitude at specific GPS coordinates, *When* displaying extrema pins on the detail map, *Then* each pin renders at the persisted sample coordinate rather than an interpolated midpoint.

### REQ-MAP-020: Authoritative Workout Max Line Distance (Apex) Calculation & Self-Anchored Displacement Integrity [Verified]
- **Tests**: `TST-MAP-022`
- **System Requirement(s)**: Derived (SW-only) — Software workout max-line-distance apex geometry for route clustering.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `SpeedAndLocationDevice.java`, `LiveWorkoutSession.java`, `TrackerService.java`, `WorkoutSummariesDatabaseManager.java`, `WorkoutDataMapper.kt`
- **Rationale**: Ensures out-and-back vs. loop distance fingerprinting (`Max Line Distance` / apex coordinate) measures straight-line geodesic displacement anchored strictly to that workout's own first valid location fix (`ATT-1672` / clustering stability).
- **Description**: Live tracking and summary persistence (`SpeedAndLocationDevice`, `LiveWorkoutSession`, `WorkoutSummariesDatabaseManager`, `WorkoutDataMapper`) SHALL compute and store each workout's maximum straight-line displacement (`Max Line Distance`) and apex coordinates strictly relative to its own first valid GPS fix.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout starting at coordinate $P_0$ and reaching farthest point $P_{\text{apex}}$, *When* persisted to `WorkoutSummaries`, *Then* `Max Line Distance` equals geodesic distance $d(P_0, P_{\text{apex}})$ anchored to $P_0$.

### REQ-GEO-001: Unified Polyline Progress Tracking Engine with Directional Virtual Gates and Orthogonal Segment Projection [Verified]
- **Tests**: `TST-GEO-001`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolylineProgressTracker.kt`, `LiveSegmentsRepository.kt`, `LiveClimbsRepository.kt`, `GeoMath.kt`
- **Rationale**: Replaces fragile per-vertex nearest-point snapping that jumps across overlapping out-and-back limbs or misses corners with continuous directional segment projection (`ATT-3405`).
- **Description**:
  1. *Unified `PolylineProgressTracker` Engine (`REQ-GEO-001.1`)*: `PolylineProgressTracker` SHALL project live athlete coordinates onto contiguous polyline segments sequentially using precomputed vertex-start offsets and cumulative arc-length distances (`LatLng` / `(lat, lng)` inputs).
  2. *Directional Virtual Gates & Anti-Shortcutting (`REQ-GEO-001.2`)*: `PolylineProgressTracker` SHALL validate Start, End, and intermediate vertex transitions against directional tangent alignment ($\Delta\theta$ gating) so overlapping return limbs or perpendicular road crossings do not prematurely jump progress or falsely complete segments/climbs.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an athlete riding along an out-and-back segment or hairpin climb, *When* advancing through intermediate vertices, *Then* `PolylineProgressTracker` tracks forward cumulative arc-length monotonically without snapping onto the opposite-direction limb.

### REQ-GEO-002: Equirectangular Scaled Polyline Projection, Orthogonal Virtual Gates & Windowed Out-and-Back Route Progress Tracking [Verified]
- **Tests**: `TST-GEO-002`, `TST-NAV-056`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `PolylineProgressTracker.kt`, `GeoMath.kt`
- **Rationale**: Fixes longitudinal compression distortion at mid-to-high latitudes ($\cos(\phi)$ scaling) and prevents hairpin or long-route GPS jumps from mis-snapping onto reversed segments (`ATT-4176` / `ATT-4356`).
- **Description**:
  1. *Equirectangular $\cos(\phi)$ Segment Projection (`REQ-GEO-002.1`)*: `PolylineProgressTracker` SHALL weight longitudinal deltas by $\cos(\phi)$ during orthogonal point-to-segment projection so lateral corridor distance and fraction $t \in [0, 1]$ remain geometrically accurate across all latitudes.
  2. *Windowed Forward-Search & Orthogonal Gate Crossing (`REQ-GEO-002.2`)*: `PolylineProgressTracker` SHALL track continuous progress via bounded forward/backward segment search windows (`lastSegmentIndex`) and cross-track orthogonal half-plane virtual gates so out-and-back routes advance deterministically along the active outbound or return leg.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an out-and-back route or climb at high latitude ($\phi = 48^\circ\text{N}$ or $60^\circ\text{N}$), *When* projecting coordinates near the turnaround or along the return leg, *Then* progress distance matches true metric geodesic projection within corridor tolerances without snapping back to outbound vertices.

### REQ-GEO-003: Consolidated GeoMath Polyline Projection, Elevation-Gain Hysteresis, Read-Only Cluster Scoring & Lightweight Rename Sync [Verified]
- **Tests**: `TST-GEO-003`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `GeoMath.kt`, `PolylineProgressTracker.kt`, `ForkRouteMatcher.kt`, `RouteDivergenceDetector.kt`, `ForkNavigationRepository.kt`, `RouteSegmentMatcher.kt`, `ReturnCorridorSnapper.kt`, `TurnByTurnNavigationEngine.kt`, `RouteAutoDetector.kt`, `WaypointDistanceCalculator.kt`, `GpxRouteImporter.kt`, `TcxCourseParser.kt`, `ClimbDeduplicator.kt`, `WorkoutClusterEngine.kt`, `WorkoutClusterRepository.kt`, `RoutesDatabaseManager.kt`, `RoutesRepository.kt`
- **Rationale**: Eliminates duplicated Haversine, equirectangular projection, and altitude-gain implementations across navigation/import/cluster packages (`ATT-8133`).
- **Description**:
  1. *Canonical `GeoMath` Projection & Equirectangular Corridor Fix (`REQ-GEO-003.1`)*: All route, navigation, climb, and import components SHALL delegate point-to-polyline projection, Haversine distance, and bearing calculations to canonical `GeoMath` utilities with accurate $\cos(\phi)$ lateral corridor checks (`RouteAutoDetector`).
  2. *Standardized Elevation-Gain Hysteresis (`REQ-GEO-003.2`)*: `GeoMath.calculateElevationGain` SHALL compute total ascent uniformly across GPX/TCX route imports using deterministic noise hysteresis (`3.0 m` threshold) so route elevation stats stay consistent across parsers.
  3. *Read-Only Cluster Scoring & Lightweight Rename Sync (`REQ-GEO-003.3`)*: `WorkoutClusterRepository` SHALL score route similarity strictly read-only without unnecessary write transactions (`getClusterScores`), with `RoutesDatabaseManager` and `RoutesRepository` updating route names and refreshing dependent caches directly on rename without reparsing polyline blobs (`ATT-8133`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* route auto-detection at $60^\circ\text{N}$ or a route rename in `RoutesRepository`, *When* projecting corridor distance or renaming the route, *Then* `GeoMath` applies $\cos(\phi)$ scaling and the route name updates immediately without database blob rewrites.
- **Invariants**: `RoutesRepository` maintains reactive `StateFlow` updates; zero duplicated local Haversine formulas in navigation packages.

### REQ-GEO-004: Route Matching Performance & Correctness, Pure Layer Decoupling, Physiology Monolith/Detekt Burn-Down & Test/Kover Governance (`ATT-10231`) [Verified]
- **Tests**: `TST-GEO-004`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Implementation**: `RouteDivergenceDetector.kt`, `RouteAutoDetector.kt`, `RouteSegmentMatcher.kt`, `RouteWaypoint.kt`, `PathPoint.kt`, `CropSamplePoint.kt`, `LapData.kt`, `ZoneThresholdModels.kt`, `HrvThresholdModels.kt`, `RouteSportMatcher.kt`, `RegionNameResolver.kt`, `PowerPhysiologyCalculator.kt`, `PowerPhysiologyModels.kt`, `WPrimeAndAerobicEfficiencyCalculator.kt`, `MmpPeakPowerCalculator.kt`, `PerformanceManagementChartCalculator.kt`, `tools/generate_test_evidence.py`, `tools/check_static_analysis_baselines.py`
- **Rationale**: Remediates KW50 dual-vendor code review Finding `G-10` (`ATT-10180` / `ATT-10231`), eliminating 1-Hz route-matching quadratic scans, thread-safety/ranking/bearing/Turkish-locale bugs, upward `ui.*` architectural layer inversions, `PowerPhysiologyCalculator` monolith/Detekt debt, prohibited `§5.4` source-grep tests, missing `@Tst` traceability, and Kover `critical_packages` blind spots.
- **Description**:
  1. *Route Matching Performance, Concurrency, Bearing & Locale Safety (`REQ-GEO-004.1`)*: Route matching utilities (`RouteDivergenceDetector`, `RouteAutoDetector`, `RouteSegmentMatcher`, and `RouteWaypoint`) SHALL evaluate polyline interpolation in logarithmic time with windowed lookahead and non-Null-Island empty-path handling, synchronize route dismissal state using a monotonic clock with expiry pruning and true minimum-distance ranking over shared `GeoUtils` math, pre-filter segment candidates by bounding box with deferred non-degenerate bearing calculation and modulo-360° normalization, and classify waypoints using `Locale.ROOT` word-boundary matching so non-POI place names (`"Bypass"`, `"Passau"`, `"Sparkasse"`, `"Volksbank"`, `"Essen"`, `"Hessen"`) do not trigger false POI icons.
  2. *Elimination of Upward `ui.*` Layer Inversions (`REQ-GEO-004.2`)*: Pure packages `geo/`, `domain/`, `zones/`, `location/`, and `routes/` SHALL have `0` upward imports of `com.atrainingtracker.trainingtracker.ui.*` by relocating shared models (`PathPoint`, `CropSamplePoint`, `LapData`, `HeartRateZoneThresholds`, `PowerZoneThresholds`, `HrvProtocolType`, `ThresholdConfidence`, and sport compatibility matching) into pure non-UI packages with compatibility shims in `ui.*` and updated Java callers.
  3. *Physiology Monolith Decomposition & Detekt Baseline Ratchet (`REQ-GEO-004.3`)*: `PowerPhysiologyCalculator` SHALL delegate its subdomains (`WPrimeAndAerobicEfficiencyCalculator`, `MmpPeakPowerCalculator`, `PerformanceManagementChartCalculator`, and `PowerPhysiologyModels`) while preserving full Java/Kotlin API and numeric parity, resolving Detekt hotspots across the 7 target packages with `0` new `:app:detekt` findings and a strictly reduced `app/detekt-baseline.xml` ceiling.
  4. *Test Traceability, `§5.4` Source-Grep Cleanup, `CropCoordinator` Tests & Kover Critical Packages (`REQ-GEO-004.4`)*: Verification governance SHALL provide direct concurrency unit tests for `CropCoordinator`, eliminate all target-package source-reading baseline entries and missing `@Tst` baseline entries without touching unrelated UI test baselines, and track `physiology`, `geo`, and `elevation` as critical subsystems in Kover coverage evidence generation.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `RouteWaypoint.fromGpx` under `Locale.forLanguageTag("tr-TR")` with `"FIRST AID"` / `"VIEW"` / `"PICNIC"`, compound shelter/hut names (`"Wetterschutzhütte"`, `"Notunterstand"` -> `POI_SHELTER`; `"Berghütte"`, `"Almhütte"` -> `POI_FOOD`), or place names `"Passau"`, `"Bypass"`, `"Volksbank"`, `"Sparkasse"`, `"Hessen"`, `"Essen"`, *When* classified, *Then* Turkish uppercase English tokens and genuine German outdoor compounds classify accurately and non-POI place names return `GENERIC`.
  - *Given* `RouteDivergenceDetector`, `RouteAutoDetector`, and `RouteSegmentMatcher` with empty paths, multi-segment closer intersections, concurrent dismissals, distant segments, and duplicate start/end vertices, *When* evaluated, *Then* no Null-Island `(0.0, 0.0)` is leaked, true minimum segment distance wins ranking, thread-safe dismissal pruning holds under contention, and duplicate vertices skip zero-length spans cleanly.
  - *Given* the 7 target packages and `app/detekt-baseline.xml` / test baselines / `generate_test_evidence.py`, *When* static architecture, Detekt, test-hygiene, and Kover evidence checks run, *Then* `0` upward `ui.*` imports remain in the 7 packages, `PowerPhysiologyCalculator` units stay `<= 600 LoC` with `0` new Detekt violations, target source-reading & `@Tst` baselines drop to `0`, and `CRITICAL_SUBSYSTEMS` includes `physiology`, `geo`, and `elevation`.
- **Invariants**: `0` `strings*.xml` modifications; `0` SQLite schema changes; 100% Play & OpenSource flavor compilation and golden-value preservation across `PowerPhysiologyCalculator`.

### REQ-GEO-005: Climb Math Hardening, GeoMath Consolidation, Segment Repository Encapsulation & Test/Static-Analysis Governance (`ATT-10251`) [Verified]
- **Tests**: `TST-GEO-005`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Review
- **Implementation**: `Climb.kt`, `ClimbDetector.kt`, `ClimbDeduplicator.kt`, `GeoMath.kt`, `MapUtils.kt`, `GradeFormatter.kt`, `MetricFormatterContext.kt`, `LiveClimbSheet.kt`, `ClimbOnMapScreen.kt`, `RouteOnMapScreen.kt`, `SportingJourneyInsightsSections.kt`, `SegmentsDatabaseManager.java`, `SegmentsRepository.kt`, `LiveSegmentsRepository.kt`, `StravaSegmentsSyncWorker.kt`, `LiveClimbsRepository.kt`, `WorkoutClimbIngestionCoordinator.kt`, `StravaDataPurgeManager.kt`, `ElevationCacheDatabaseManager.kt`, `AttFusedDemResolver.kt`, `tools/generate_test_evidence.py`, `tools/check_static_analysis_baselines.py`
- **Rationale**: Remediates KW50 dual-vendor code review Findings `G-13`..`G-16` (`ATT-10184` / `ATT-10251`), eliminating `NaN`/negative-gain/antimeridian edge-case hazards in climb detection and deduplication, retiring legacy `SegmentHelper.java` (`2` PMD violations + unused `SegmentType`), enforcing `§2.5` repository encapsulation and `§1.1` grade formatting, burning down `segments/` & `climbs/` Detekt baseline entries, and closing `§5.4`/reflection/`@Tst`/Kover coverage gaps.
- **Description**:
  1. *Climb Detection, FIETS & Spatial Math Edge-Case Safety (`REQ-GEO-005.1`)*: Climb detection and categorization SHALL filter non-finite altitude, distance, and coordinate samples, guard negative distance deltas against dip distortion, trim trailing steep summit spikes to recover valid prior sub-climbs, reject non-finite or non-positive elevation gains in FIETS and formula categorization, clamp Haversine radicands to `[0.0, 1.0]`, handle `±180°` antimeridian wraparound in bounding-box and corridor overlap checks, and cache normalized climb path points lazily.
  2. *Canonical `GeoMath`, `GradeFormatter` & Dynamic Climb Display Titles (`REQ-GEO-005.2`)*: Geospatial degree-to-meter conversion SHALL reside in canonical `GeoMath` without legacy `SegmentHelper` or unused `SegmentType` types, while segment and climb gradient strings route through a canonical `GradeFormatter` and auto-generated climb display titles adapt to the athlete's active locale and unit system across map and live-climb UI surfaces.
  3. *Segment Persistence Encapsulation & Static Analysis Burn-Down (`REQ-GEO-005.3`)*: Strava data purge and elevation-cache segment seeding SHALL route exclusively through `SegmentsRepository` without direct segment database access from external managers, while eliminating legacy PMD violations and reducing `segments/` and `climbs/` Detekt baseline debt monotonically with zero new static-analysis findings.
  4. *Test Hygiene, Traceability & Kover Critical Subsystem Coverage (`REQ-GEO-005.4`)*: Direct verification suites in `segments/` and `climbs/` SHALL replace prohibited source-text reading and constructor reflection with behavioral assertions and internal test constructors, provide `@Tst` traceability across every test file in those packages alongside `WorkoutClimbIngestionCoordinator` and degree-to-meter unit coverage, and include `segments` and `climbs` in Kover critical-subsystem reporting.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* elevation profiles with `NaN`/`Infinity` samples, negative distance deltas, a valid ascent followed by a steep trailing summit spike, negative/zero climb elevation gain, antipodal points, or `±180°` antimeridian crossings, *When* climb detection, FIETS scoring, and deduplication execute, *Then* non-finite samples are skipped, prior valid sub-climbs are recovered, descents score `0.0` (`UNCATEGORIZED`), Haversine distance returns finite meters without `NaN`, and antimeridian bounding boxes/corridors match accurately.
  - *Given* `GeoMath.latitudeDegreeInMeters`/`longitudeDegreeInMeters`, `GradeFormatter`, `StravaDataPurgeManager`, and `ElevationCacheDatabaseManager.seedFromSegments(SegmentsRepository)`, *When* invoked in unit and Robolectric tests, *Then* `SegmentHelper.java` is removed, `app/pmd-baseline.xml` shrinks by `2` (`60 -> 58`), zero direct `SegmentsDatabaseManager` calls remain outside `segments/` (except schema registry/contracts), and `GradeFormatter` formats average/max/title gradients consistently across locales.
  - *Given* `segments/` and `climbs/` test suites and static baselines, *When* static hygiene, source-reading, architecture conformance, Detekt, PMD, and Kover evidence tools run, *Then* `LiveSegmentsRepositoryContractTest` removes raw `File.readText()`, `SegmentsDatabaseManagerPrTest`/`LiveClimbsRepositoryTest`/`LiveClimbsBoundedOverviewTest` instantiate without constructor reflection, all `10` unannotated `segments/`/`climbs/` test files adopt `@Tst`, `app/detekt-baseline.xml` shrinks monotonically, and `CRITICAL_SUBSYSTEMS` tracks `segments` and `climbs`.
- **Invariants**: `0` `strings*.xml` modifications; `0` SQLite schema changes; uniform-ramp post-summit calibration snaps remain rejected in `ClimbDetector`; `Climb.normalizedPathPoints` preserves identity when already zero-based.

### REQ-RAD-006: Aftermath Map Traffic Hotspot Markers [Verified]
- **Tests**: `TST-RAD-006`
- **System Requirement(s)**: Derived (SW-only) — Post-workout aftermath map traffic hotspot visualization
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutRepository.kt`, `RadarPassMarkerExtractor.kt`, `MapModels.kt`, `RadarPassMarkerMath.kt`, `MapLayers.kt`, `MapContentScope.kt`, `ATrainingTrackerMap.kt`, `Color.kt`, `ic_radar_map_car.xml`, `ic_radar_map_truck.xml`
- **Rationale**: Shows athletes where approaching motor vehicles passed them during a ride on the post-workout map, color-coded by closing speed and lateral closeness (`ATT-8735`, refined `ATT-9812`).
- **Description**:
  1. *Workout Radar Pass Extraction (`REQ-RAD-006.1`)*: `RadarPassMarkerExtractor` and `WorkoutRepository` SHALL extract recorded radar vehicle-pass events alongside workout coordinates and classify each event by priority (`CLOSE_PASS` brown > `HIGH_SPEED` red > `MODERATE_SPEED` amber > `LOW_SPEED` green) and vehicle size (`car` vs. `truck`).
  2. *Zoom-Scaled Viewport-Culled Road-Rotated Rendering (`REQ-RAD-006.2`)*: `MapLayers` and `RadarPassMarkerMath` SHALL cull radar markers outside the active map viewport, aggregate dense passes at low zooms, and render top-down car/truck vector icons rotated along local track bearing when zoomed in.
  3. *Toggleable Overlay State (`REQ-RAD-006.3`)*: `ATrainingTrackerMap` and Workout Detail layer controls SHALL allow athletes to toggle the `Traffic Hotspots` radar marker overlay cleanly on or off on aftermath maps without altering the underlying recorded track (`ATT-8735`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a cycling workout with recorded Garmin Varia radar vehicle-pass events, *When* viewing the Workout Detail map with Traffic Hotspots enabled and zooming in, *Then* rotated color-coded car/truck markers render at the exact pass locations and aggregate cleanly when zoomed out.

### REQ-MAP-079: Toggleable Framed Photo Thumbnail Markers & Co-Located Grouping on Full-Screen Workout Map (`ATT-9905`) [Verified]
- **Tests**: `TST-MAP-079`
- **System Requirement(s)**: Derived (SW-only) — Toggleable framed photo thumbnail markers on full-screen workout map UI.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `WorkoutMapLayerModels.kt`, `WorkoutPhotoMapLayer.kt`, `MapModels.kt`, `MapContentScope.kt`, `MapMemoryTrimHelper.kt`, `FullScreenWorkoutMapOverlay.kt`, `TrackOnMapScreen.kt`, `WorkoutDetailTabbedContent.kt`, `WorkoutPhotoPreviewBottomSheet.kt`, `WorkoutRepository.kt`, `Color.kt`
- **Localization Parity**: All 9 locales (`values*/strings_workout_details.xml`)
- **Rationale**: Lets athletes rediscover geo-tagged workout photos directly on the full-screen Workout Map without cluttering the compact inline Detail card (`ATT-9905`).
- **Description**:
  1. *Full-Screen Photo Marker Placement & Inline Cleanliness (`REQ-MAP-079.1`)*: When entering `FullScreenWorkoutMapOverlay` with `WorkoutMapSpatialLayer.PHOTOS` enabled (`DEFAULT_ENABLED`), `WorkoutPhotoMapLayer` SHALL resolve geo-tagged workout photo markers from EXIF GPS or interpolated workout timestamps (`resolveWorkoutPhotoLocations`) while excluding photo markers from the compact inline Workout Detail map (`filterInlineWorkoutMapMarkers`).
  2. *Co-Located `35 m` Cluster Grouping (`REQ-MAP-079.2`)*: `WorkoutPhotoMapLayer` (`groupColocatedWorkoutPhotos`) SHALL group photos within `35 m` Haversine distance into a single cluster marker carrying a compact count badge (`2`, `3`, ...).
  3. *Framed Thumbnail Icon Cache (`REQ-MAP-079.3`)*: `WorkoutPhotoMarkerIconCache` SHALL decode and downsample circular/rounded framed photo thumbnail bitmaps asynchronously off the UI thread within a bounded LRU (`<= 64` entries / `<= 4 MiB`) wired to `MapMemoryTrimHelper`.
  4. *Interactive Lightbox Bottom Sheet Stepping (`REQ-MAP-079.4`)*: Tapping a single photo marker or co-located photo cluster SHALL open `WorkoutPhotoPreviewBottomSheet` supporting swipe/stepper navigation through all photos in that cluster.
  5. *`PHOTOS` Layer Toggle & 9-Locale Parity (`REQ-MAP-079.5`)*: `WorkoutMapLayersSheet` (full-screen mode) SHALL allow toggling `WorkoutMapSpatialLayer.PHOTOS` cleanly with 9/9 localized labels in `strings_workout_details.xml`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout with 3 geo-tagged photos (2 taken 10 m apart at a summit, 1 elsewhere), *When* opening `FullScreenWorkoutMapOverlay`, *Then* the compact inline map remains free of photo pins, the full-screen map renders 1 grouped badge (`2`) + 1 solo framed thumbnail, and tapping the cluster opens `WorkoutPhotoPreviewBottomSheet` showing both summit photos.
- **Invariants**: Bitmap decoding executes off the main thread (`Dispatchers.IO`); inline Workout Detail map displays zero photo markers.

---

## 4. Route Management, Import, Elevation Enrichment, Waypoints & Offline Coverage
*Planned route overlays, high-contrast active navigation polyline styling, GPX/TCX route parsing, offline/online DEM enrichment, Maki POI waypoint badges, flat geodesic route listing, batch import, and pre-ride offline map coverage prompts.*

### REQ-MAP-005: Strava Segments and Routes as map overlays [Implemented]
- **Tests**: `TST-REG-002`
- **System Requirement(s)**: `SYSREQ-TRK-009`, `SYSREQ-DEX-003`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapScreenWithTrack.kt`, `MapFragmentWithTrackViewModel.kt`, `MapLayers.kt`, `MapContentScope.kt`, `RoutesRepository.kt`, `SegmentsRepository.kt`
- **Rationale**: Gives athletes live situational awareness of upcoming planned routes and starred Strava segments directly on the tracking map canvas.
- **Description**: `MapScreenWithTrack` and `MapFragmentWithTrackViewModel` SHALL expose toggleable route and Strava segment map overlays (`MapContentScope.routes`, `MapContentScope.segments`) rendered simultaneously above base tiles on tracking and detail maps.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* stored routes and Strava segments overlapping the current area, *When* route and segment overlays are enabled on the tracking map, *Then* both render cleanly on top of the base map with distinct colors and z-order.

### REQ-MAP-023: Prominent High-Contrast Rendering for Actively Navigated Routes Preserving Multi-Layer X-Ray Segment Synergy [Verified]
- **Tests**: `TST-MAP-025`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `MapModels.kt`, `MapLayers.kt`, `RoutesRepository.kt`, `Color.kt`
- **Rationale**: Ensures the actively navigated route stands out unmistakably under outdoor glare while keeping overlapping Strava Live Segments (`SEGMENT_Z_INDEX`) and climbs (`CLIMB_Z_INDEX`) legible on top (`ATT-1841`).
- **Description**: `MapModels` and `MapLayers` SHALL render the actively navigated route (`isActiveNavigation == true`) with elevated Royal Blue stroke contrast and z-order (`ROUTE_ACTIVE_BASE_Z_INDEX = 24f`) strictly beneath Climb (`28f`), Live Segment (`30f`), and User Location (`100f`) layers so nested climbing/segment overlays remain clearly visible.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an active navigation route overlapping a Strava segment and a ClimbPro section, *When* composed on the live tracking map, *Then* route < climb < segment < user location z-order renders clearly without occluding the overlapping segment or climb highlights.

### REQ-MAP-040: High-Glanceability Route Polyline Scaling and Solid Line Rendering for Actively Navigated Route [Verified]
- **Tests**: `TST-MAP-042`
- **System Requirement(s)**: Derived (SW-only) — Software map polyline stroke scaling and solid-line visual styling.
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapModels.kt`, `MapLayers.kt`, `MapFragmentWithTrackViewModel.kt`, `RouteDetailSheet.kt`, `RoutesScreen.kt`
- **Rationale**: Makes only the actively followed route a thick `26f` solid ribbon with forward chevrons while keeping background selected (`10f` dashed) and unselected (`6f` dashed) routes subtle (`ATT-2940`, amending `REQ-MAP-023` & `REQ-UI-306`).
- **Description**:
  1. *Active Navigation Solid Ribbon (`REQ-MAP-040.1`)*: `MapRoute` and `MapVisualization` SHALL render the actively navigated route (`isActiveNavigation == true`) as a solid continuous ribbon (`pattern = null`, stroke width `26f`) topped by directional forward chevrons (`ActiveRouteDecorations`).
  2. *Non-Navigated Selected & Unselected Route Styling (`REQ-MAP-040.2`)*: Selected non-navigated routes (`isSelected == true`, `isActiveNavigation == false`) SHALL retain `10f` width with dashed `Dash(15f)`/`Gap(15f)` strokes while unselected routes retain `6f` width with matching dashed styling, propagated by `MapFragmentWithTrackViewModel`, `RouteDetailSheet`, and `RoutesScreen`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* one actively navigated route, one additional selected route, and one unselected route, *When* querying `MapRoute` style properties, *Then* widths equal `26f` (solid), `10f` (dashed), and `6f` (dashed) respectively.

### REQ-MAP-025: Automatic DEM Elevation Enrichment for Imported GPX Routes Lacking Altitude Data [Verified]
- **Tests**: `TST-MAP-027`, `TST-MAP-070`
- **System Requirement(s)**: `SYSREQ-DEX-008`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `GpxRouteImporter.kt`, `ElevationService.kt`, `GpxImportViewModel.kt`, `HgtDemReader.kt`
- **Rationale**: Enables full elevation profiles, ClimbPro previews, and elevation-aware ETAs when athletes import flat 2D GPX files (`ATT-1757`).
- **Description**: `GpxRouteImporter` and `ElevationService` SHALL detect imported routes missing valid altitude samples and automatically enrich elevation profiles (preferring local `.hgt` DEM tiles via `HgtDemReader` before falling back to SQLite cache or Open-Elevation lookup) prior to persisting routes and climbs.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a 2D GPX file with zero elevation tags, *When* imported via `GpxRouteImporter`, *Then* missing elevations are enriched from local/remote DEM sources and total ascent/climbs are computed deterministically.

### REQ-MAP-026: Support Waypoints, POIs (Benches, Water, Summits) and TCX Course Points [Verified]
- **Tests**: `TST-MAP-028`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `GpxRouteImporter.kt`, `TcxCourseParser.kt`, `RoutesDatabaseManager.kt`, `RouteWaypoint.kt`, `WaypointDistanceCalculator.kt`, `MapLayers.kt`, `ATrainingTrackerMap.kt`
- **Rationale**: Preserves trail huts, water fountains, peaks, benches, and turn/course cues embedded in GPX `<wpt>` and TCX `<CoursePoint>` files (`ATT-1758`, refined `ATT-10223` for corrupt/non-finite distance safety).
- **Description**:
  1. *GPX & TCX Waypoint Extraction & Persistence (`REQ-MAP-026.1`)*: `GpxRouteImporter`, `TcxCourseParser`, and `RoutesDatabaseManager` SHALL parse `<wpt>` and `<CoursePoint>` waypoints into typed `RouteWaypoint` records persisted alongside imported routes.
  2. *Categorized Map Waypoint Rendering (`REQ-MAP-026.2`)*: `RouteWaypointsLayer` and `ATrainingTrackerMap` SHALL display persisted route waypoints at their geodesic coordinates with category icons and interactive info titles.
  3. *Finite Non-Negative Waypoint Distance Clamping (`REQ-MAP-026.3`)*: `WaypointDistanceCalculator` SHALL guard cumulative origin and total route distances against negative or non-finite values before clamping projected waypoint distances to valid non-negative bounds and sorting waypoints in ascending distance order.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a GPX or TCX route containing water, summit, bench, or course-point annotations, *When* imported and opened on a route or live tracking map, *Then* persisted `RouteWaypoint` markers render accurately at their coordinates.
  - *Given* a route polyline whose `pathPoints.last().distance` is negative or `NaN`/`Infinity` (or `originDist` is non-finite), *When* `WaypointDistanceCalculator.projectWaypoints` runs, *Then* no `IllegalArgumentException` is thrown and every projected waypoint receives a finite non-negative `distanceFromStart`.

### REQ-MAP-033: High-Contrast Maki POI Waypoint Badges, Shelter Classification & Substring Disambiguation [Verified]
- **Tests**: `TST-MAP-035`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RouteWaypoint.kt`, `MapUtils.kt`, `MapLayers.kt`, `PathPreviewMap.kt`, `ic_poi_shelter.xml`
- **Rationale**: Replaces low-contrast raw vector pins with color-coded circular Maki badges, adds Alpine/Bivouac shelter classification, and prevents false substring matches such as `"Wasserburg"` matching water (`ATT-2461`).
- **Description**:
  1. *`POI_SHELTER` Classification (`REQ-MAP-033.1`)*: `WaypointType` (`RouteWaypoint`) SHALL classify shelters, huts, and refuge symbols (`Hütte`, `Refugio`, `Shelter`, `Biwak`) under `WaypointType.POI_SHELTER` with a dedicated `ic_poi_shelter` icon.
  2. *Word-Boundary Category Disambiguation (`REQ-MAP-033.2`)*: `WaypointType.fromWaypoint()` SHALL match category keywords using strict word-boundary detection rather than raw substrings so compound place names (`Wasserburg`, `Gipfelblick`) do not misclassify.
  3. *Color-Coded Circular Maki Badges (`REQ-MAP-033.3`)*: `MapUtils.createWaypointBadgeMarker` SHALL render all 10 distinct waypoint categories inside high-contrast color-coded circular badges framed with a white halo and outer dark hairline so glyphs stay crisp over terrain and satellite layers.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* waypoints named `"Schutzhütte"` and `"Gasthaus Wasserburg"`, *When* classified by `WaypointType.fromWaypoint()`, *Then* `"Schutzhütte"` maps to `POI_SHELTER`, `"Gasthaus Wasserburg"` does not falsely match water, and each renders inside a crisp white-ringed Maki category badge.

### REQ-MAP-037: Route Waypoint Marker Badge Diameter Optimization & Glanceability Proportional Scaling [Verified]
- **Tests**: `TST-MAP-039`
- **System Requirement(s)**: Derived (SW-only) — Route waypoint marker badge visual diameter styling.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapUtils.kt`, `MapLayers.kt`, `PathPreviewMap.kt`
- **Rationale**: Shrinks POI badges from 32 dp to a crisp 22 dp default with proportional hairline scaling so dense clusters of trail POIs never occlude route polylines (`ATT-2628`).
- **Description**:
  1. *Compact `22 dp` Default Badge Sizing (`REQ-MAP-037.1`)*: `MapUtils` SHALL define `DEFAULT_WAYPOINT_MARKER_SIZE_DP = 22` as the default parameter for `createWaypointBadgeMarker` and `RouteWaypointsLayer` (`remember`-cached per `(type, context, markerSizeDp)`).
  2. *Proportional Double-Ring Stroke & Glyph Scaling (`REQ-MAP-037.2`)*: `createWaypointBadgeBitmap` SHALL scale outer hairline contrast strokes (`>= 0.75f * density`), white inner halo rings (`>= 1.25f * density`), filled category disc radius, and centered `55%` white Maki glyph dimensions proportionally by `sizeDp / 32f`.
  3. *Preservation of Category Colors & Preview Balance (`REQ-MAP-037.3`)*: Both interactive `ATrainingTrackerMap` and thumbnail `PathPreviewMap` surfaces SHALL inherit the compact 22 dp waypoint marker sizing while preserving all 10 category hex colors and 9-locale labels.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `createWaypointBadgeMarker` called with default arguments, *When* measuring generated bitmap dimensions and composition in `RouteWaypointsLayer`, *Then* width and height equal `22 dp * density` with proportional halos and zero route polyline occlusion.

### REQ-MAP-035: Standalone Geodesic Calculation Utilities & Flat Route List Presentation [Verified]
- **Tests**: `TST-MAP-037`
- **System Requirement(s)**: Derived (SW-only) — Standalone geodesic utility extraction and flat route list UI presentation.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `GeoUtils.kt`, `GeoMath.kt`, `RouteTabbedScreen.kt`, `RouteItem.kt`, `RouteList.kt`, `ForkRouteMatcher.kt`, `RouteDivergenceDetector.kt`
- **Rationale**: Retires heuristic corridor folder grouping (`REQ-MAP-030`) in favor of a clear flat route list ordered by selection and proximity while retaining shared standalone geodesic math utilities (`ATT-2463`).
- **Description**:
  1. *Standalone Geodesic Utilities (`REQ-MAP-035.1`)*: Pure geodesic helpers (`GeoUtils` / `GeoMath`) SHALL remain reusable without UI coupling across `ForkRouteMatcher`, `RouteDivergenceDetector`, and route tooling.
  2. *Flat Chronological & Proximity Route List (`REQ-MAP-035.2`)*: `RouteTabbedScreen`, `RouteList`, and `RouteItem` SHALL render saved routes in a clean flat list without corridor folder grouping, using uniform full-track preview framing.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* multiple saved routes overlapping the same start town, *When* opening the Routes tab, *Then* every route displays directly in a flat ungrouped list with full-route preview framing.

### REQ-MAP-053: Multi-File Route Selection, Batch Import, Sport Type Selection Prompt & External Multi-Share Processing [Verified]
- **Tests**: `TST-MAP-055`, `TST-MAP-056`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RoutesScreen.kt`, `RoutesViewModel.kt`, `EditRouteScreen.kt`, `GpxImportActivity.kt`, `GpxImportViewModel.kt`, `BatchImportSportTypeDialog.kt`, `AndroidManifest.xml`
- **Rationale**: Eliminates tedious one-by-one file picking when athletes load multi-stage bikepacking tours or route collections (`ATT-4189`).
- **Description**:
  1. *Multi-File Document Picker & Batch Queue (`REQ-MAP-053.1`)*: `RoutesScreen`, `RoutesViewModel`, and `GpxImportActivity` (`ACTION_SEND_MULTIPLE`) SHALL accept multiple selected or shared `.gpx`/`.tcx`/`.fit` route URIs simultaneously into a sequential batch import flow.
  2. *Upfront Sport-Type Prompt & Sequential Review Option (`REQ-MAP-053.2`)*: When importing `2+` route files (`GpxImportViewModel`), `BatchImportSportTypeDialog` SHALL prompt the athlete upfront to either apply a chosen `BSportType` headlessly across all files or step through sequential per-route review (`EditRouteScreen` with skip support).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* selecting or sharing 3 GPX route files at once, *When* choosing a uniform batch sport type or stepping sequentially, *Then* all 3 routes parse cleanly with their intended sport type and persist to `RoutesRepository`.

### REQ-MAP-055: Climb Detection Performance, Route/TCX Import Fidelity & Power Calibration [Verified]
- **Tests**: `TST-MAP-070`
- **System Requirement(s)**: `SYSREQ-TRK-008`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `ClimbDetector.kt`, `GpxRouteImporter.kt`, `TcxCourseParser.kt`, `TcxWorkoutParser.kt`, `TrackpointModels.kt`, `PowerPhysiologyCalculator.kt`, `WorkoutRepository.kt`, `ZoneDistributionCalculator.kt`
- **Rationale**: Prevents OOM/quadratic stalls on long Alpine GPX/TCX imports, guarantees millisecond/time precision across TCX course and workout parsers, and aligns zone power calibration across aftermath analytics (`ATT-4356` / `ATT-8164`).
- **Description**:
  1. *Linear-Time Climb Detection Scaling (`REQ-MAP-055.1`)*: `ClimbDetector` SHALL analyze tracks up to marathon/gran-fondo lengths in linear $O(N)$ pass time without super-linear slowdown or heap spikes.
  2. *TCX Route/Workout Import Fidelity & Physiology Alignment (`REQ-MAP-055.2`)*: `TcxCourseParser`, `TcxWorkoutParser`, and `GpxRouteImporter` SHALL preserve accurate timestamps, coordinates, altitudes, and trackpoints alongside calibrated `PowerPhysiologyCalculator` / `ZoneDistributionCalculator` metrics.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a 10,000+ trackpoint GPX/TCX file, *When* running `ClimbDetector` and route/workout import parsers, *Then* parsing completes in bounded linear time without dropping trackpoint timestamps or miscalibrating power metrics.

### REQ-MAP-074: Pre-Ride Offline Map Coverage Check for Planned Routes & Missing-Region 1-Tap Download Prompt [Verified]
- **Tests**: `TST-MAP-077`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `OfflineMapTileIndexReader.kt`, `OfflineMapCatalogPolygons.kt`, `OfflineMapCatalog.kt`, `OfflineMapDownloadWorker.kt`, `OfflineMapsViewModel.kt`, `OfflineRouteCoverageChecker.kt`, `OfflineRouteCoverageBanner.kt`, `OfflineMapTileProviderManager.kt`, `RouteOnMapScreen.kt`, `RouteSelectorSheet.kt`, `RouteList.kt`, `RouteItem.kt`, `TrackingTabsScreen.kt`, `strings_offline_maps.xml`
- **Localization Parity**: All 9 locales (`values*/strings_offline_maps.xml`)
- **Rationale**: Prevents athletes from discovering empty map tiles mid-ride by verifying real Mapsforge `z16` tile coverage along planned routes and offering a non-blocking 1-tap download banner (`ATT-8172`, refined through `ATT-10169`).
- **Description**:
  1. *Mapsforge Tile-Index & `z16` Way-Mask Coverage Evaluation (`REQ-MAP-074.1`)*: `OfflineMapTileIndexReader` and `OfflineRouteCoverageChecker` SHALL sample planned route geometry against installed Mapsforge sub-file tile indexes and 16-bit `z16` `wayTileBitmask` road/feature flags (applying `3x3` interior clearing tolerance) off the main thread to classify routes accurately as `FULLY_COVERED`, `PARTIALLY_COVERED`, or `UNCOVERED` even near irregular country borders (`ATT-10169`).
  2. *Greedy Set-Cover Missing Catalog Matching (`REQ-MAP-074.2`)*: Using `OfflineMapCatalogPolygons` exclusively for uncovered sample coordinates, `OfflineRouteCoverageChecker` SHALL select the minimal set of catalog regions covering uncovered route portions via greedy set-cover without failing on border peninsulas (`ATT-10120` / `ATT-10169`).
  3. *Non-Blocking Coverage Banner & Live Download State (`REQ-MAP-074.3`)*: Only when Offline OSM mode is active (`REQ-MAP-071`) and a viewed/selected route is not `FULLY_COVERED`, `RouteOnMapScreen`, `RouteSelectorSheet`, `RouteItem`, and `TrackingTabsScreen` SHALL display a dismissible 1-tap download prompt backed by live `WorkManager` / `OfflineMapDownloadQueue` state (`ENQUEUED` spinner, `RUNNING` linear progress + %, `FAILED` retry, auto-clear to ready upon `SUCCEEDED` reload, `ATT-9864`).
  4. *Zero-Nagging Google Maps Isolation (`REQ-MAP-074.4`)*: When `MapBaseSource.GOOGLE_MAPS` is selected, pre-ride offline coverage prompts SHALL remain hidden across all route and tracking surfaces.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* Offline OSM is active and an athlete selects a cross-border route whose destination lacks a `.map` pack, *When* opening `RouteOnMapScreen` or `RouteSelectorSheet`, *Then* a non-blocking banner identifies the missing region, streams live percentage progress once tapped, and dismisses cleanly once `OfflineMapTileProviderManager` reloads.
- **Invariants**: Thread-safe evaluation (`synchronized` cache, off-main-thread `Dispatchers.IO`); `OfflineMapCatalogPolygons` enforces zero interior overlap; `<= 1,500` LoC/file; 9-locale parity in `strings_offline_maps.xml`.

### REQ-MAP-088: Off-Main Route/Segment Matching & 1-Hz Sorting, Reactive Background Routes & Strava State, TurnPromptBanner Re-Arming, Blank-Screen BackHandler Elimination & GPX/Sync Coroutine Hardening [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-088`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RouteOnMapScreen.kt`, `SegmentOnMapScreen.kt`, `StarredSegmentsScreen.kt`, `RoutesViewModel.kt`, `RouteSelectorViewModel.kt`, `SegmentListViewModel.kt`, `TurnPromptBanner.kt`, `RoutesScreen.kt`, `GpxImportViewModel.kt`, `GpxImportActivity.kt`, `RouteTabbedScreen.kt`, `EditRouteScreen.kt`, `RoutesRepository.kt`, `RoutesDatabaseManager.kt`, `strings.xml`
- **Localization Parity**: All 9 locales (`values*/strings.xml`)
- **Rationale**: Eliminates Main-thread polyline matching and 1-Hz sorting/auto-detection jank, permanently empty background routes on `SegmentOnMapScreen`, consecutive unnamed turn-cue suppression latches, blank-screen `BackHandler` traps, stuck `ImportState.Saving` / swallowed `CancellationException` / double-submit / hardcoded English GPX import errors, N-write Select-All storms, unkeyed `EditRouteScreen` state, and stale Strava connection checks identified in KW50 Code Review `ATT-10175` (`G-01`–`G-02`, ticket `ATT-10273`).
- **Description**:
  1. *Off-Main Spatial Matching, Reactive Background Routes & Background List Sorting/Auto-Detection (`REQ-MAP-088.1`)*: Route and segment map inspection (`RouteOnMapScreen`, `SegmentOnMapScreen`), starred-segment background route overlays (`StarredSegmentsScreen`), and 1-Hz GPS route/segment list sorting and auto-detection (`RoutesViewModel`, `SegmentListViewModel`, `RouteSelectorViewModel`) SHALL execute spatial matching, filtering, sorting, distance calculation, and route auto-detection off the UI main thread while actively observing saved routes for map background context.
  2. *`TurnPromptBanner` Cue-Identity Re-Arming & Blank-Screen Back-Navigation Recovery (`REQ-MAP-088.2`)*: `TurnPromptBanner`, `RoutesScreen`, and `StarredSegmentsScreen` SHALL re-arm turn cue visibility and countdown auto-dismissal on unique cue identity (position, direction, street name, passed-cue count, approaching, turn-now, and off-route states) and automatically clear stale or removed item selections with unconditional back navigation so neither consecutive unnamed turns nor disappeared list items trap the athlete.
  3. *`GpxImportViewModel` Save Error Recovery, Cancellation Safety, Double-Submit Guard, Skip/Fail Separation & 9-Locale Errors (`REQ-MAP-088.3`)*: `GpxImportViewModel` and `GpxImportActivity` SHALL recover from route persistence exceptions and `-1L` insert failures into localized error feedback instead of stalling in saving state, propagate coroutine cancellation cleanly, ignore concurrent duplicate submissions, report user-skipped routes separately from failed imports, and resolve all user-facing import errors and batch outcomes from 9-locale string resources.
  4. *`RoutesViewModel` Sync/Batch Safety, Transactional Select-All, Keyed `EditRouteScreen` & Reactive Strava State (`REQ-MAP-088.4`)*: `RoutesViewModel`, `RouteTabbedScreen`, `EditRouteScreen`, and `SegmentListViewModel` SHALL propagate coroutine cancellation and prevent concurrent Strava route sync re-entry while reporting truthful sync outcomes, persist Select-All selection changes in a single atomic database transaction, reset editor fields whenever the target route identity changes, and reflect Strava account connection changes reactively on `StarredSegmentsScreen`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* active route/segment inspection or 1-Hz GPS ticks, *When* matching, sorting, or auto-detecting routes, *Then* zero CPU-intensive matching or sorting runs on `Dispatchers.Main` and `SegmentOnMapScreen` receives non-empty background routes from `StarredSegmentsScreen`.
  - *Given* consecutive unnamed same-direction turn cues, a deleted/filtered selected route or segment, a failing GPX save, rapid double-tap Save/Skip/Sync, batch Select-All, or live Strava OAuth state change, *When* triggered, *Then* the second turn cue displays, stale selections return to list view without blank screens, GPX/sync errors are localized and cancellation-safe, Select-All performs one DB transaction, and `SegmentListViewModel` updates Strava status live.
- **Invariants**: Preserves `@JvmOverloads` ViewModel constructors, `RouteAutoDetector` cooldown semantics, SQLite schema (zero migrations), plain-JVM test safety, `ArchitectureConformanceContractTest` allowlists, `<= 1,500` LoC/file, and 9-locale parity in `values*/strings.xml`.

### REQ-MAP-089: Single Repository-Level Offline Download Reload Observer, Offline Module Decomposition, Static Analysis Hygiene & Direct Offline UI Behavioral Coverage [Verified]
- **Target Release**: `V5.0.0`
- **Tests**: `TST-MAP-089`
- **System Requirement(s)**: Derived (SW-only) — Internal offline map reload-observer deduplication, module decomposition, static-analysis debt reduction, and direct UI component behavioral test coverage
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `OfflineMapRepository.kt`, `OfflineMapDownloadReloadObserver.kt`, `OfflineRouteCoverageBanner.kt`, `OfflineRouteCoverageComponents.kt`, `MapsforgeOfflineTileProvider.kt`, `MapsforgeVectorTileEngine.kt`, `OfflineMapsScreen.kt`, `OfflineMapsScreenComponents.kt`, `OfflineMapTileIndexReader.kt`, `MapsforgeTileIndexHeaderDecoder.kt`, `OfflineMapDirectoryBrowser.kt`, `OfflineMapDirectoryCacheCodec.kt`, `OfflineMapPartialDownloadStore.kt`, `OfflineRouteCoverageChecker.kt`, `OfflineMapStorage.kt`, `OfflineMapsCatalogComponents.kt`, `OfflineMapsViewModel.kt`, `OfflineMapHeaderParser.kt`, `OfflineMapThemeManager.kt`, `OfflineMapLayerSwitcher.kt`, `OfflineMapGraphicInitializer.kt`, `OfflineMapDownloadQueue.kt`, `OfflineMapPreferences.kt`, `OfflineDemSection.kt`
- **Rationale**: Eliminates redundant $O(N)$ global `OfflineMapTileProviderManager.reload(context)` invocations from per-composable `LaunchedEffect`s in `OfflineRouteCoverageBanner.kt`, decomposes all four `> 1,000` LoC `ui/map/offline/` monoliths outside `ATT-10663`, burns down in-scope offline Detekt debt (`114` baseline entries), and establishes direct behavioral Robolectric Compose & JVM test coverage for `OfflineDemSection.kt` and `OfflineMapsCatalogComponents.kt` (`ATT-10183` G-26, split Part C `ATT-10949`).
- **Description**:
  1. *Single Repository-Level Download-Completion Reload Observer (`REQ-MAP-089.1`)*: `OfflineMapRepository` and `OfflineMapDownloadReloadObserver` SHALL observe offline map download-state transitions at the repository layer and invoke `OfflineMapTileProviderManager.reload(context)` strictly once per completed region download (`ENQUEUED`/`RUNNING` $\rightarrow$ `SUCCEEDED`), exposing a shared completion refresh epoch so multiple concurrently mounted route coverage banners, chips, sheets, and prompts refresh installed maps automatically without invoking global tile-provider reloads from per-screen UI composition lifecycle hooks.
  2. *Offline Map Module Decomposition & Invariant Preservation (`REQ-MAP-089.2`)*: `OfflineRouteCoverageBanner.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapsScreen.kt`, and `OfflineMapTileIndexReader.kt` SHALL each be decomposed into cohesive sibling modules while preserving all `z16` `wayTileBitmask` / `3x3` clearing, Mapsforge lock/cache/theme-pool rendering, and public API invariants.
  3. *Offline Map Static Analysis Hygiene (`REQ-MAP-089.3`)*: In-scope `ui/map/offline/` production sources outside sibling-owned files (`OfflineMapTileProviderManager.kt`, `OfflineMapCatalog.kt`, `OfflineMapDownloadWorker.kt`) SHALL satisfy configured static-analysis quality rules cleanly without introducing new suppressions or regressions.
  4. *Direct Behavioral Coverage for Offline UI Components (`REQ-MAP-089.4`)*: `OfflineDemSection.kt` (`OfflineDemHillshadingControls`) and `OfflineMapsCatalogComponents.kt` (`CountryGroupHeaderCard`, `ExpandedCountryChildRowContainer`, `CatalogSectionHeader`, `CatalogRegionCard`, `CatalogSubRegionRow`, `DownloadProgressRow`, `SectionHeader`, `continentLabel`) SHALL be covered by direct behavioral UI tests alongside the single-observer reload test and all existing `ui/map/offline/` tests.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* multiple mounted route cards/banners observing offline map downloads, *When* a region download transitions to `SUCCEEDED`, *Then* `OfflineMapTileProviderManager.reload(context)` is invoked exactly once via the repository-level observer and all mounted surfaces refresh to `Offline ready`.
  - *Given* `OfflineRouteCoverageBanner.kt`, `MapsforgeOfflineTileProvider.kt`, `OfflineMapsScreen.kt`, and `OfflineMapTileIndexReader.kt`, *When* refactored into cohesive sibling modules and verified with unit tests and static analysis, *Then* all `z16` `wayTileBitmask` and Mapsforge rendering invariants pass and in-scope static-analysis findings are eliminated cleanly.
  - *Given* `OfflineDemSection.kt` and `OfflineMapsCatalogComponents.kt`, *When* running targeted Robolectric Compose unit tests with `@Tst("TST-MAP-089.*")` annotations, *Then* 100% pass alongside all existing `ui/map/offline/` tests.
- **Invariants**: Strictly excludes `ATT-10663` (`OfflineMapTileProviderManager.kt`, `OfflineMapCatalog.kt`, `OfflineMapDownloadWorker.kt`) and `ATT-10233` (`OfflineBaseMapHelper.kt`); each refactored monolith remains `< 1,000` LoC; zero semicolon-packed lines (`ATT-10656`); zero `@Suppress` hacks for Detekt burn-down (`6,705 -> 6,591`, `DEFAULT_DETEKT_CEILING = 6591`); zero string/schema changes.

---

## 5. Live Navigation, Follow-Me Camera, Turn-by-Turn, Fork Selection & Return Home
*Real-time Follow-Me speed/bearing camera smoothing and forward lookahead, live route proximity & auto sport sync, visual/auditory Turn-by-Turn cues, in-ride Fork divergence alerts, and decoupled "Take Me Home" return navigation.*

### REQ-MAP-003: Low-pass filtered map camera bearing [Implemented]
- **Tests**: `TST-REG-001`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ATrainingTrackerMap.kt`, `MapBehaviors.kt`
- **Rationale**: Eliminates jarring compass-needle map rotation jitter caused by noisy low-speed GPS bearing fluctuations (`REQ-MAP-003`).
- **Description**: `followMeController` and `stepFollowMeSmoothing` (`MapBehaviors`) SHALL filter raw GPS course bearing updates along the shortest angular arc in `[-180, 180]` via exponential low-pass smoothing before rotating the `FOLLOW_ME` map camera.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* sequential raw bearings crossing `350° -> 10°`, *When* processed by Follow-Me smoothing, *Then* bearing interpolates smoothly clockwise across `0°` (`+20°` shortest arc) without `340°` wrap-around spin.

### REQ-MAP-004: Zoom depending on speed [Verified]
- **Tests**: `TST-MAP-044`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ATrainingTrackerMap.kt`, `MapBehaviors.kt`
- **Rationale**: Automatically widens map road visibility at high cycling descent speeds while zooming in for crisp trail junction detail at slow hiking or climbing speeds.
- **Description**: `calculateFollowMeTargetZoom` (`MapBehaviors`) SHALL compute a continuous speed-dependent camera target zoom in `FOLLOW_ME` mode that zooms in smoothly at low speed and zooms out progressively as speed increases when speed zoom is enabled.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `FOLLOW_ME` tracking with speed zoom enabled, *When* athlete speed increases from `5 km/h` to `35 km/h`, *Then* target map zoom decreases monotonically within configured bounds.

### REQ-MAP-042: Calibratable Speed-Dependent Map Zoom Curve, Follow-Me Forward Lookahead Camera Padding & Pitch Tuning [Verified]
- **Tests**: `TST-MAP-044`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `ATrainingTrackerMap.kt`, `TuningPreferencesDataStore.kt`, `NavigationSection.kt`, `AdvancedTuningScreen.kt`
- **Rationale**: Exposes Follow-Me base zoom, cruising zoom, speed-zoom toggle, forward lookahead ratio, and camera tilt/pitch calibration in Advanced Tuning while placing the rider visually in the lower third (`ATT-2946`).
- **Description**:
  1. *Speed Unit Normalization & Configurable Curve (`REQ-MAP-042.1`)*: `calculateFollowMeTargetZoom` SHALL convert telemetry speed from `m/s` to `km/h` (`* 3.6f`), interpolate linearly between configured `baseZoom` (`0 km/h`) and `cruisingZoom` (`20 km/h`) when `speedZoomEnabled == true`, and lock strictly to `baseZoom` clamped to `[minZoom, 21.0f]` when `speedZoomEnabled == false`.
  2. *Follow-Me Lookahead Content Padding & Pitch Calibration (`REQ-MAP-042.2`)*: `ATrainingTrackerMap` SHALL apply configurable `FOLLOW_ME` pitch tilt and viewport lookahead padding via `TuningPreferencesDataStore` / `NavigationSection` (`AdvancedTuningScreen`) while reverting padding to `0.dp` outside `FOLLOW_ME` mode.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `speedZoomEnabled = false` or custom `baseZoom`/`cruisingZoom` sliders in Navigation Tuning, *When* tracking telemetry speed changes, *Then* `calculateFollowMeTargetZoom` honors the exact disabled lock or calibrated curve while maintaining lookahead framing.

### REQ-MAP-044: Forward Lookahead Camera Top Content Padding Inversion & Settings Zoom Directional Guidance [Verified]
- **Tests**: `TST-MAP-046`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ATrainingTrackerMap.kt`, `NavigationSection.kt`, `strings.xml`
- **Rationale**: Fixes inverted lookahead content-padding behavior where bottom padding pushed the camera target upward instead of anchoring the rider in the lower viewport third, and clarifies Google Maps zoom direction labels (`ATT-3063`).
- **Description**:
  1. *Top Content Padding Placement for Lower-Third Rider Anchoring (`REQ-MAP-044.1`)*: `ATrainingTrackerMap` SHALL apply Follow-Me forward lookahead padding cleanly via top content/viewport displacement so Google Maps places the target rider marker in the lower viewport third and devotes the upper two-thirds to the forward course corridor.
  2. *Unambiguous Settings Zoom Directional Labels (`REQ-MAP-044.2`)*: `NavigationSection` and localized strings SHALL clearly indicate that higher numeric zoom values represent closer/more zoomed-in views across all 9 locales.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* `FOLLOW_ME` tracking with forward lookahead active, *When* observing the rendered position dot inside the map container, *Then* the dot sits in the lower viewport third facing upward along the road ahead.

### REQ-MAP-046: Unified Viewport Anchor Authority for Follow-Me Map Tracking & Analytical Forward Lookahead Calculation [Verified]
- **Tests**: `TST-MAP-048`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `ATrainingTrackerMap.kt`
- **Rationale**: Eliminates dual-offset conflicts between `GoogleMap` `contentPadding` and geographic camera target projection by computing a single analytical forward-projected target point (`ATT-3260`).
- **Description**: `MapBehaviors` and `ATrainingTrackerMap` SHALL use a single analytical forward target projection authority (with `PaddingValues(0.dp)` viewport center) when positioning the Follow-Me camera ahead of the rider along the active filtered bearing, avoiding competing UI padding shifts.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a Follow-Me camera update at a known GPS point and filtered heading, *When* projecting the camera target coordinate, *Then* the rider marker lands consistently at the configured lower-third screen ratio with zero dual-padding conflict.

### REQ-MAP-048: Follow-Me Camera Target Forward Lookahead Projection Scaling, Tilt Foreshortening Compensation & Settings Scale Direction Transparency [Verified]
- **Tests**: `TST-MAP-050`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `strings.xml`
- **Rationale**: Compensates perspective foreshortening caused by tilted `FOLLOW_ME` map pitch so high tilt angles still position the rider cleanly at the intended lower-third screen position (`ATT-3395`).
- **Description**:
  1. *Tilt Foreshortening Compensation in Forward Lookahead (`REQ-MAP-048.1`)*: `MapBehaviors` SHALL account for Web Mercator pixel-to-meter scaling at current latitude/zoom and apply perspective tilt compensation when projecting the Follow-Me camera anchor forward along heading so the rider stays stably anchored near the lower third across `0°..60°` pitch angles.
  2. *9-Locale Scale Direction Transparency (`REQ-MAP-048.2`)*: Navigation tuning descriptions SHALL state percentage/direction semantics consistently across all 9 locales.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* pitch tilt set to `45°` vs. `0°` at `25%` lookahead ratio, *When* computing the Follow-Me target offset, *Then* perspective compensation adjusts ground offset proportionally to keep visual screen anchor constant.

### REQ-MAP-049: Follow-Me Camera Speed Zoom Smoothing, Zoom Hysteresis Deadband, and Configurable Speed/Bearing Filter Calibration [Verified]
- **Tests**: `TST-MAP-051`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `TuningPreferencesDataStore.kt`, `NavigationSection.kt`, `ATrainingTrackerMap.kt`
- **Rationale**: Eliminates single-tick GPS speed/heading zoom oscillations by smoothing both signals via EMA and suppressing sub-threshold zoom micro-steps with a hysteresis deadband (`ATT-3614`).
- **Description**:
  1. *Low-Pass Exponential Speed & Bearing Smoothing (`REQ-MAP-049.1`)*: `stepFollowMeSmoothing` (`MapBehaviors`) SHALL filter target speed (`alpha` clamped to configured bounds) alongside filtered bearing, snapping cleanly to target values once within convergence tolerances (`< 0.05 m/s` speed, `< 0.5°` bearing).
  2. *Zoom Hysteresis Deadband (`REQ-MAP-049.2`)*: `stepFollowMeSmoothing` SHALL commit an updated camera zoom only when `|targetZoom - activeZoom| >= 0.10f` (or `>= 0.01f` upon final speed convergence) so steady-state GPS noise does not micro-zoom the map continuously.
  3. *Configurable Smoothing Calibration (`REQ-MAP-049.3`)*: `TuningPreferencesDataStore` and `NavigationSection` SHALL persist and expose user-calibratable speed and bearing smoothing alphas for `FOLLOW_ME` tracking.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* minor speed fluctuations producing `targetZoom - activeZoom = 0.04f`, *When* `stepFollowMeSmoothing` steps, *Then* `activeZoom` holds steady inside the `0.10f` deadband and snaps accurately once speed converges.

### REQ-MAP-050: Calibrated Piecewise Linear-to-Logarithmic Follow-Me High-Speed Zoom and Autonomous Camera Control [Verified]
- **Tests**: `TST-MAP-052`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `MapBehaviors.kt`, `TuningPreferencesDataStore.kt`, `NavigationSection.kt`, `AdvancedTuningScreen.kt`, `ATrainingTrackerMap.kt`
- **Rationale**: Prevents excessive tunnel vision during fast road descents (`> 20 km/h`) while preserving linear urban sensitivity below `20 km/h` (`ATT-3634`).
- **Description**: `calculateFollowMeTargetZoom` SHALL combine linear interpolation between `baseZoom` (`0 km/h`) and `cruisingZoom` (`20 km/h`) with a calibrated logarithmic decay curve above `20 km/h` down to `minZoom`, empowering smooth autonomous Follow-Me framing across hiking, gravel, and high-speed road descents.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* speeds of `0`, `20`, `40`, and `70 km/h` with speed zoom enabled, *When* evaluating `calculateFollowMeTargetZoom`, *Then* `0..20 km/h` transitions linearly and `> 20 km/h` follows the $C^0$-continuous logarithmic curve clamped above `minZoom`.

### REQ-MAP-052: Reactive Speed/Bearing Flow Subscription in TrackingViewModel & Continuous Follow-Me Smoothing Convergence [Verified]
- **Tests**: `TST-MAP-054`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingViewModel.kt`, `TrackingMapStateFlowBuilder.kt`, `MapBehaviors.kt`
- **Rationale**: Ensures Follow-Me speed/bearing filter ticks continue converging even between raw sensor updates so zoomed-in camera motion settles smoothly without stalling (`ATT-4188`).
- **Description**:
  1. *Live Speed & Bearing Stream Wiring (`REQ-MAP-052.1`)*: `TrackingViewModel` and `TrackingMapStateFlowBuilder` SHALL subscribe reactively to live filtered speed and bearing streams and forward current telemetry to `MapBehaviors` (`followMeController`).
  2. *Guaranteed Convergence Stepping (`REQ-MAP-052.2`)*: `stepFollowMeSmoothing` SHALL drive filtered speed (`< 0.05 m/s` delta) and filtered bearing (`< 0.5°` shortest-arc `diff`) through bounded convergence steps (`isConverged = speedConverged && bearingConverged`) so camera zoom and rotation never stall mid-transition.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a sudden turn or deceleration to rest during `FOLLOW_ME` navigation, *When* `stepFollowMeSmoothing` iterates across subsequent frames, *Then* `filteredSpeed`, `filteredBearing`, and `activeZoom` converge cleanly (`isConverged == true`).

### REQ-MAP-024: Quick Route Selector from Cockpit with GPS Proximity Sorting and Automated Route Detection [Verified]
- **Tests**: `TST-MAP-026`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `RouteProximityRanker.kt`, `RouteAutoDetector.kt`, `RouteSelectorSheet.kt`, `SensorStatus.kt`, `SensorGridScreen.kt`, `TuningPreferencesDataStore.kt`, `AdvancedTuningScreen.kt`
- **Rationale**: Lets athletes pick a route from the live cockpit sorted nearest-first without leaving tracking and optionally auto-selects an unambiguous nearby route (`ATT-1756`).
- **Description**:
  1. *Cockpit Route Selector Sorted by GPS Proximity (`REQ-MAP-024.1`)*: `RouteSelectorSheet` (opened from `SensorGridScreen` / cockpit toolbar) SHALL rank saved routes via `RouteProximityRanker` nearest to the athlete's current GPS position (`matchesSport` preference tie-breaking) and allow 1-tap activation or clearing.
  2. *Configurable Automated Route Detection (`REQ-MAP-024.2`)*: When enabled in `TuningPreferencesDataStore`, `RouteAutoDetector` SHALL identify an unambiguous matching route near the rider's current corridor and bind it cleanly without overriding explicit user selections.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* multiple saved routes across different regions, *When* opening `RouteSelectorSheet` during live tracking with a valid GPS fix, *Then* nearby routes appear at the top ordered by geodesic distance and 1 tap sets the active navigated route.

### REQ-MAP-045: Automatic Active Workout Sport Type Synchronization on Route Selection (Bike / Run) [Verified]
- **Tests**: `TST-MAP-047`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteSelectorViewModel.kt`, `TrackingTabsScreen.kt`, `BANALServiceRepository.kt`
- **Rationale**: Keeps live workout sport profiles, sensor pages, and sport-specific Offline OSM themes aligned automatically whenever an athlete switches between Bike and Run routes mid-session (`ATT-3123`).
- **Description**: Selecting an active route carrying a defined sport category (`BIKE` or `RUN`) inside `RouteSelectorViewModel` SHALL coordinate the active workout sport type update through `BANALServiceRepository` / `TrackingTabsScreen` so tracking tabs and route navigation share matching sport semantics.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an active live tracking session, *When* selecting a saved Running route (`BSportType.RUN`), *Then* active workout sport context aligns cleanly with `RUN` without dropping active GPS tracking.

### REQ-MAP-028: Visual & Auditory Turn-by-Turn Navigation Prompts, Battery Saver Wake-Up & Off-Route Alerts [Verified]
- **Tests**: `TST-MAP-030`, `TST-MAP-045`, `TST-MAP-057`
- **System Requirement(s)**: `SYSREQ-TRK-009`, `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration, On-Device Manual
- **Implementation**: `TurnCueDetector.kt`, `TurnCue.kt`, `TurnByTurnNavigationEngine.kt`, `PolylineProgressTracker.kt`, `TurnByTurnNavigationRepository.kt`, `TurnPromptBanner.kt`, `NavigationAudioAlertManager.kt`, `TuningPreferencesDataStore.kt`, `NavigationSection.kt`, `SensorGridScreen.kt`
- **Rationale**: Delivers safe, low-distraction visual banners, outdoor-audible chimes, off-route warnings, and optional screen wake-up prior to road junctions (`ATT-1759`, refined `ATT-4356`, `ATT-10223`).
- **Description**:
  1. *Course-Point & Geometric Turn Cue Extraction (`REQ-MAP-028.1`)*: `TurnCueDetector` and `TurnByTurnNavigationEngine` SHALL detect upcoming left/right/sharp/U-turn/roundabout cues from persisted course points and polyline heading curvature ($\frac{d\theta}{ds}$) along the active route.
  2. *Cockpit Turn Banner & Audio/Voice Cues (`REQ-MAP-028.2`)*: `TurnByTurnNavigationRepository`, `TurnPromptBanner`, and `NavigationAudioAlertManager` SHALL surface configurable upcoming turn banners with remaining countdown distance, auditory beeps/spoken TTS prompts, and clear off-route divergence warnings.
  3. *Optional Approach Screen Wake-Up (`REQ-MAP-028.3`)*: When enabled in Navigation Tuning, approaching a turn cue while the screen is dimmed/asleep SHALL trigger a bounded temporary screen wake-up so the rider reads the junction safely.
  4. *Windowed Route Projection, Safe Clamping & Scaled Off-Route Hysteresis (`REQ-MAP-028.4`)*: `TurnByTurnNavigationEngine` SHALL maintain stateful windowed segment progress (`PolylineProgressTracker.projectLocation`) reset on route change or off-route rejoin, guard cumulative route distance clamping against negative or non-finite bounds, reset consecutive off-route fix counts on any in-corridor fix, and scale off-route recovery hysteresis proportionally (`0.6 × offRouteCorridorThresholdMeters`) so loops and out-and-back routes do not jump legs and isolated glitches do not trigger false alarms.
  5. *Thread-Safe Navigation State, Fault-Isolated Collection & Cue-ID Transition Alerts (`REQ-MAP-028.5`)*: `TurnByTurnNavigationRepository` SHALL serialize navigation state and configuration updates safely across concurrent observation streams with uncaught-exception fault containment and trigger approach and turn-now audio alerts both on rising state edges and whenever the active upcoming cue identity transitions while already inside the countdown or execution zone.
  6. *Outdoor-Audible Audio Stream & Thread-Safe Tone Lifecycle (`REQ-MAP-028.6`)*: `NavigationAudioAlertManager` SHALL route navigation chimes through the outdoor-audible media audio stream (`AudioManager.STREAM_MUSIC`, avoiding ringer/notification stream muting on Vibrate/Silent mode) and guard tone playback and hardware release under mutually exclusive lifecycle control so post-release or concurrent playback calls never fail.
  7. *Neutral/Non-Finite Turn Classification & Antimeridian Chord Wrapping (`REQ-MAP-028.7`)*: `TurnCueDetector` SHALL classify `0°`, sub-threshold (`|delta| < thresholdSlightDeg`), and non-finite (`NaN`/`Infinity`) heading deltas as `TurnDirection.STRAIGHT` and wrap chord-window longitude interpolation across the `±180°` antimeridian so routes crossing the International Date Line produce accurate turn bearings.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an active navigated out-and-back or loop route, *When* the athlete progresses along the outbound leg past overlapping return segments (including after a single isolated GPS outlier), *Then* `TurnByTurnNavigationEngine` stays locked onto the outbound window without jumping legs, resets `lastSegmentIndex` on route switch or off-route rejoin, and recovers off-route status strictly at `<= 0.6 × offRouteCorridorThresholdMeters` (`30 m` at default `50 m`, `60 m` at `100 m`, `12 m` at `20 m`).
  - *Given* two consecutive turn cues spaced closer than `turnCueCountdownDistanceMeters` (or `<= 25 m` apart), *When* passing Cue 1 transitions `upcomingCue` directly to Cue 2 already inside the approach or turn-now zone, *Then* `TurnByTurnNavigationRepository` fires the approach and/or turn-now alert for Cue 2 without suppression and contains collector errors safely.
  - *Given* default `NavigationAudioAlertManager` playback in Vibrate/Silent mode or concurrent `play*()`/`release()` calls, *When* chimes are triggered, *Then* `ToneGenerator` uses `AudioManager.STREAM_MUSIC`, concurrent release never crashes playback, and post-release calls are safe no-ops.
  - *Given* `TurnCueDetector` evaluating `0f`, `NaN`, or `±Infinity` deltas or an antimeridian-crossing `±180°` route, *When* classifying turns or interpolating chord boundaries, *Then* neutral/non-finite deltas return `TurnDirection.STRAIGHT` and longitudes wrap cleanly in `[-180, 180]`.

### REQ-MAP-054: TurnCueDetector Dead Code Cleanup, Unused Circular Smoothing Removal & Continuous Chord Window Boundary Interpolation Architecture [Verified]
- **Tests**: `TST-MAP-057`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `TurnCueDetector.kt`, `RouteAutoDetector.kt`
- **Rationale**: Eliminates hair-trigger phantom turns on noisy GPX polylines caused by discrete vertex jumps and removes unused circular smoothing dead code (`ATT-4356` / turn accuracy fix).
- **Description**: `TurnCueDetector` SHALL evaluate heading angles using continuous arc-length chord window boundary interpolation (`entry`/`exit` lookback/lookahead chords interpolated at exact metric distances) rather than raw per-vertex bearings or deprecated smoothing dead code, suppressing noisy GPX micro-jitter turns.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a dense slightly jittery GPX straightaway vs. a genuine `90°` intersection across varying vertex spacing, *When* processed by `TurnCueDetector`, *Then* jitter produces zero false cues while the genuine intersection triggers one crisp turn cue.

### REQ-MAP-031: In-Ride Fork-in-the-Road Route Selection & Decision Alerts [Verified]
- **Tests**: `TST-MAP-033`
- **System Requirement(s)**: `SYSREQ-TRK-009`, `SYSREQ-TRK-006`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ForkRouteMatcher.kt`, `RouteDivergenceDetector.kt`, `ForkNavigationRepository.kt`, `TurnByTurnNavigationRepository.kt`, `RoutesRepository.kt`, `ForkDecisionCard.kt`, `SensorGridScreen.kt`, `TuningPreferencesDataStore.kt`
- **Rationale**: Allows athletes starting along a shared departure corridor with multiple selected candidate routes to choose which branch to follow upon approaching a Y-junction, or auto-binds after passing the split (`ATT-1955`).
- **Description**:
  1. *Branch Divergence Detection & Decision Banner (`REQ-MAP-031.1`)*: `ForkRouteMatcher`, `RouteDivergenceDetector`, and `ForkNavigationRepository` SHALL detect approaching divergence points ($D_{\text{fork}} \le 300\text{ m}$) among candidate routes sharing the athlete's current corridor and surface branch choices in `ForkDecisionCard` (`SensorGridScreen`).
  2. *1-Tap Selection & Autonomous Post-Split Binding (`REQ-MAP-031.2`)*: Tapping a branch in `ForkDecisionCard` or advancing `>= 50 m` uniquely past the split inside a branch corridor SHALL bind that branch as the active navigated route and clear the fork alert.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* two selected routes sharing the first 2 km before splitting left and right, *When* approaching within `300 m` of the split and riding `>= 50 m` down the left branch, *Then* `ForkDecisionCard` prompts cleanly and auto-binds the left route past the fork.

### REQ-MAP-038: In-Ride Fork Route Detection Performance Optimization: Spatial Bounding-Box Rejection, Sport-Type Pre-Filtering, and Location Evaluation Throttling [Verified]
- **Tests**: `TST-MAP-040`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `ForkRouteMatcher.kt`, `ForkNavigationRepository.kt`
- **Rationale**: Eliminates $O(N \times M)$ trigonometric polyline projections on every 1 Hz fix for unrelated distant or wrong-sport routes (`ATT-2873`, amending `REQ-MAP-031`).
- **Description**:
  1. *$O(1)$ Bounding-Box & Sport Pre-Filtering (`REQ-MAP-038.1`)*: `ForkRouteMatcher.findCandidateRoutes` SHALL discard routes failing a `100.0 m`-margined spatial bounding-box check or optional `activeSportType` match before projecting onto route segments.
  2. *Quiescent Throttling with Unthrottled Active Alert 1 Hz Evaluation (`REQ-MAP-038.2`)*: `ForkNavigationRepository` SHALL throttle candidate searches when no fork alert is active (`>= 3000 ms` and `>= 20.0 m` displacement) while preserving unthrottled 1 Hz evaluation whenever a fork decision prompt is active.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* distant routes outside the `100 m` bounding box or incompatible sport routes, *When* `ForkRouteMatcher` evaluates at `currentPos`, *Then* incompatible routes reject in $O(1)$ without polyline projections and quiescent checks honor the `3000 ms` / `20 m` throttle.

### REQ-MAP-041: Restricting In-Ride Fork Route Candidate Matching to Active Selected Routes & Quiescent Short-Circuit [Verified]
- **Tests**: `TST-MAP-043`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ForkNavigationRepository.kt`, `ForkRouteMatcher.kt`
- **Rationale**: Stops unselected archived routes that happen to leave the rider's driveway from firing spurious fork prompts (`ATT-2942`, amending `REQ-MAP-031` & `REQ-MAP-038`).
- **Description**: `ForkNavigationRepository` and `ForkRouteMatcher` (`requireSelected`) SHALL evaluate only explicitly selected routes (`route.summary.isSelected == true`) for fork detection, short-circuiting immediately in $O(1)$ and clearing any active fork prompt whenever fewer than 2 selected routes exist.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* 1 selected route plus 10 unselected library routes sharing the start road, *When* tracking past the driveway, *Then* `ForkNavigationRepository` short-circuits in $O(1)$ and emits zero fork prompts.

### REQ-NAV-043: In-Ride Fork Decision Alert Direction-Diversity Gating & False-Positive Suppression [Verified]
- **Tests**: `TST-NAV-045`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `RouteDivergenceDetector.kt`
- **Rationale**: Suppresses false fork alerts caused by minor GPS parallel offsets, U-turns, or duplicate nearly-collinear route tracks diverging slightly before re-converging (`ATT-3061` / navigation polish).
- **Description**: `RouteDivergenceDetector` SHALL gate in-ride fork decision alerts with minimum angular/directional divergence diversity between candidate branches so minor GPS wobble or nearly collinear route variants do not trigger nuisance fork prompts.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* two nearly identical parallel tracks differing by noise or `< threshold` heading split, *When* evaluated by `RouteDivergenceDetector`, *Then* no fork alert fires, while genuine angular branch forks trigger normally.

### REQ-MAP-029: "Take Me Home" Return Navigation, Remaining Distance & Elevation-Aware ETA HUD [Verified]
- **Tests**: `TST-MAP-031`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `HomeLocationResolver.kt`, `ReturnCorridorSnapper.kt`, `ElevationAwareEtaCalculator.kt`, `ReturnNavigationRepository.kt`, `ReturnNavigationState.kt`, `ReturnNavigationHud.kt`, `SensorGridScreen.kt`, `RouteSelectorSheet.kt`
- **Rationale**: Gives fatigued athletes 1-tap return guidance to Home (or along a known/reverse route corridor) with realistic climbing-adjusted ETA (`ATT-1953`).
- **Description**:
  1. *Home Target & Corridor Snapping (`REQ-MAP-029.1`)*: `HomeLocationResolver`, `ReturnCorridorSnapper`, and `ReturnNavigationRepository` SHALL resolve destination Home coordinates, snap onto matching saved home-bound or reverse-route corridors (`setReverseReturn()`), and fall back to straight-line bearing/distance when off-corridor.
  2. *Elevation-Aware Dynamic ETA & HUD Banner (`REQ-MAP-029.2`)*: `ElevationAwareEtaCalculator` and `ReturnNavigationHud` SHALL compute remaining distance, remaining ascent, and gradient-penalized dynamic ETA rendered cleanly in the cockpit HUD when `"Take Me Home"` is explicitly active (`RouteSelectorSheet`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an active workout where the athlete invokes `"Take Me Home"`, *When* riding back toward Home, *Then* `ReturnNavigationHud` displays Home destination name, remaining distance, remaining climb, and elevation-aware ETA.

### REQ-MAP-039: Strict "Take Me Home" Return Navigation Activation Decoupling, Tab Navigation Hints Gating, and Non-Displacing Cockpit Overlay Integration [Verified]
- **Tests**: `TST-MAP-041`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ReturnNavigationRepository.kt`, `ReturnNavigationHud.kt`, `SensorGridScreen.kt`
- **Rationale**: Prevents round-trip routes ending near home from accidentally hijacking the HUD as `"Zu Hause"` when Return Navigation was never invoked, and stops the HUD from shifting cockpit sensor tiles downward (`ATT-2938`, amending `REQ-MAP-029`).
- **Description**:
  1. *Explicit Activation & Lifecycle Reset (`REQ-MAP-039.1`)*: `ReturnNavigationRepository` SHALL activate return metrics and Home destination snapping (`isActive = isTakeMeHomeMode`) solely when `"Take Me Home"` is explicitly enabled, resetting `isTakeMeHomeMode` and `isReverseReturn` to `false` upon stop, route deselection, or workout termination.
  2. *Non-Displacing Top-Level Overlay & Tab Hint Gating (`REQ-MAP-039.2`)*: `SensorGridScreen` SHALL render `ReturnNavigationHud` inside a top-level overlay anchored at `Alignment.TopCenter` strictly when `state.showNavigationHints == true` so toggling hints or dismissing the HUD produces zero vertical sensor-grid layout shift and zero composition overhead on non-hint tabs.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* navigating a round-trip route ending near Home without enabling `"Take Me Home"`, *When* viewing any tracking tab, *Then* `ReturnNavigationState.isActive` remains `false`; when enabled, the HUD renders only on `showNavigationHints` tabs without shifting underlying sensor tiles.

### REQ-NAV-056: Stateful Polyline Progress Tracking Continuity, lastSegmentIndex Propagation & Reset Lifecycle Invariants across Production Callers [Verified]
- **Tests**: `TST-NAV-056`
- **System Requirement(s)**: `SYSREQ-TRK-006`, `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `TrackingElevationProfileResolver.kt`, `LiveSegmentsRepository.kt`, `LiveClimbsRepository.kt`, `PolylineProgressTracker.kt`
- **Rationale**: Ensures out-and-back elevation profiles, Live Segments, and Live Climbs advance monotonically through `lastSegmentIndex` continuity and clear state cleanly on route switch or workout reset (`ATT-4356`).
- **Description**: Production callers of `PolylineProgressTracker` (`TrackingElevationProfileResolver`, `LiveSegmentsRepository`, `LiveClimbsRepository`) SHALL propagate updated `lastSegmentIndex` state sequentially across location fixes and reset cached progress indices cleanly whenever active route/segment/climb identities change or sessions terminate.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an athlete navigating an out-and-back route followed by switching routes mid-session, *When* tracking location updates in `TrackingElevationProfileResolver`, `LiveSegmentsRepository`, or `LiveClimbsRepository`, *Then* `lastSegmentIndex` advances cleanly along outbound/return legs and resets to initial state on route switch.

### REQ-MAP-086: Return & Fork Navigation Concurrency Safety, Live-Altitude Geodesic ETA, Per-Fork Dismissal Reset & Localized Bounds-Safe ETA Formatting [Verified]
- **Tests**: `TST-MAP-086`
- **System Requirement(s)**: `SYSREQ-TRK-009`, `SYSREQ-TRK-006`
- **Priority**: Critical
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ReturnNavigationRepository.kt`, `ReturnCorridorSnapper.kt`, `ReturnNavigationState.kt`, `ForkNavigationRepository.kt`, `ElevationAwareEtaCalculator.kt`, `values*/strings_return_nav.xml`
- **Rationale**: Eliminates Main-thread SQLite/snapping freezes, hardcoded `0.0 m` sea-level phantom climb ETAs, permanent fork dismissal latching, unwired sport/history production filters, half-wired singleton caching, and out-of-bounds/`NaN` ETA crashes identified in KW50 Code Review `ATT-10180` (`G-04`, ticket `ATT-10225`, hardening `REQ-MAP-029`, `REQ-MAP-031`, `REQ-MAP-038`, `REQ-MAP-039`, and `REQ-MAP-041`).
- **Description**:
  1. *Off-Main-Thread Return Navigation, Live Altitude & Concurrency Safety (`REQ-MAP-086.1`)*: `ReturnNavigationRepository` SHALL execute home-location database lookup and corridor snapping off the UI thread under thread-safe state coordination with uncaught-coroutine exception containment and pass the athlete's live finite altitude (defaulting to zero climb when altitude is unavailable) rather than hardcoded `0.0 m` sea level.
  2. *Canonical Geodesic Distance, Bounds Guards, Localized Reverse Label & Reusable Metric Formatters (`REQ-MAP-086.2`)*: `ReturnCorridorSnapper` and `ReturnNavigationState` SHALL compute geodesic point distances through `AndroidGeoDistance`, clamp negative or non-finite route distances safely without throwing, format reverse-route start destinations via 9-language localized string resources, and reuse shared stateless metric formatter instances across reads.
  3. *Per-Fork & Per-Session Dismissal Reset, Production Filter Wiring & Monotonic Clock (`REQ-MAP-086.3`)*: `ForkNavigationRepository` SHALL scope fork prompt dismissal strictly to the active fork and workout session (automatically resetting when leaving the fork, approaching a distinct fork, or starting/ending a session), protect mutable navigation state across threads with uncaught-coroutine exception containment, forward recent outbound track history and active sport type from live tracking updates, prevent half-wired singleton caching, and measure quiescent throttle intervals with a monotonic clock resilient to backward wall-clock jumps.
  4. *Bounds-Safe, Finite-Guarded, Hysteresis-Filtered & Localized Elevation-Aware ETA (`REQ-MAP-086.4`)*: `ElevationAwareEtaCalculator` SHALL guard path index bounds and non-finite numeric inputs without throwing, compute remaining forward and reverse elevation gain using `GeoMath.calculateElevationGain` (`2.0 m` hysteresis), and format arrival clock times and approximate durations using thread-safe reusable formatters honoring the system 12h/24h clock preference and 9-language string resources.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an athlete at `800 m` riding downhill toward Home at `300 m` when activating `"Take Me Home"`, *When* `ReturnNavigationRepository` resolves Home and computes geodesic ETA, *Then* database lookup and snapping run off the UI thread, remaining climb is `0.0 m` (zero phantom climb), and concurrent stop/dismiss calls never resurrect stale active state.
  - *Given* a dismissed fork prompt at Fork 1, *When* the athlete moves past Fork 1 toward Fork 2 or starts a new workout session, *Then* Fork 2 triggers normally, live updates apply sport and recent-history filtering, and monotonic throttling never wedges on backward clock steps.
  - *Given* out-of-bounds path indices, `NaN`/`Infinity` ETA inputs, or `±1.0 m` altitude jitter, *When* `ElevationAwareEtaCalculator` and `ReturnCorridorSnapper` evaluate metrics, *Then* zero exceptions are thrown, micro-jitter yields `0.0 m` climb, and output strings respect 12h/24h clock preference and all 9 supported locales.

---

## 6. Live Segments, ClimbPro & Known Locations
*Strava segment syncing concurrency safety, persistent `Climbs.db` ingestion/backfill/deduplication, movement-gated live ClimbPro telemetry, FIETS/Garmin categorization, and Known Locations Home-base selection & drill-down.*

### REQ-MAP-061: Strava Segment Synchronization Exception Containment & Coroutine Safety [Verified]
- **Tests**: `TST-MAP-063`
- **System Requirement(s)**: `SYSREQ-DEX-003`, `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `SegmentsRepository.kt`, `SegmentListViewModel.kt`
- **Rationale**: Prevents transient Strava network/API exceptions during background or pull-to-refresh segment sync from propagating into uncaught coroutine crashes (`ATT-6165`).
- **Description**: `SegmentsRepository` and `SegmentListViewModel` SHALL catch and contain all non-cancellation exceptions during Strava segment synchronization while rethrowing `CancellationException` cleanly so coroutine supervision and app stability remain intact.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a failing Strava API response during pull-to-refresh or background segment sync, *When* `SegmentsRepository` executes sync, *Then* errors are handled gracefully without crashing the process while cancellation propagates normally.

### REQ-MAP-065: LiveSegmentsRepository Concurrency Safety & Immutability [Verified]
- **Tests**: `TST-MAP-067`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `LiveSegmentsRepository.kt`
- **Rationale**: Eliminates `ConcurrentModificationException` and torn list reads between background segment loading and 1 Hz GPS live matching (`ATT-6572`).
- **Description**: `LiveSegmentsRepository` SHALL publish immutable snapshots for active/nearby segments and synchronize shared state access across background segment loading and live 1 Hz tracking updates without data races or `ConcurrentModificationException`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* concurrent Strava segment list reloads and 1 Hz location matching ticks, *When* stress-tested concurrently, *Then* zero `ConcurrentModificationException` or inconsistent segment states occur.

### REQ-MAP-027: Persistent Climbs Database & Live ClimbPro Cockpit Sheet (Route & Free-Riding Support) [Verified]
- **Tests**: `TST-MAP-029`, `TST-MAP-070`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `ClimbDetector.kt`, `ClimbsDatabaseManager.kt`, `LiveClimbsRepository.kt`, `LiveClimbSheet.kt`, `SensorGridScreen.kt`
- **Rationale**: Delivers live ascent tracking (`LiveClimbSheet`) both for planned route climbs and previously ridden hills encountered during free-riding (`ATT-1759` / ClimbPro).
- **Description**:
  1. *Persistent Climbs Catalog & Dual-Mode Detection (`REQ-MAP-027.1`)*: `ClimbDetector`, `ClimbsDatabaseManager`, and `LiveClimbsRepository` SHALL persist detected climbs across `Climbs.db` and support both pre-extracted route climbs and spatial free-riding climb matching (`RoutesRepository` / `WorkoutRepository`).
  2. *Live ClimbPro Cockpit Sheet (`REQ-MAP-027.2`)*: When entering an active route or known free-ride climb, `LiveClimbSheet` (`SensorGridScreen`) SHALL display the color-coded elevation profile with live distance to summit, remaining ascent, current slope %, and gradient-colored completion progress.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an athlete riding onto an approaching route climb or stored historical climb, *When* entering climb approach/active bounds, *Then* `LiveClimbSheet` renders remaining distance, ascent remaining, and live position on the grade-colored profile.

### REQ-MAP-047: Continuous Linear Polyline Projection & Progress Metric Interpolation for Live Climbs [Verified]
- **Tests**: `TST-MAP-049`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LiveClimbsRepository.kt`, `PolylineProgressTracker.kt`
- **Rationale**: Smooths jagged jumps in distance-to-top and remaining-elevation gauges caused by sparse vertex snapping (`ATT-3260`).
- **Description**: `LiveClimbsRepository` SHALL interpolate remaining distance, remaining elevation gain, and instantaneous progress fraction continuously along projected climb polyline segments rather than snapping coarsely to discrete climb vertices.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a climb with widely spaced polyline vertices, *When* the athlete moves steadily between two vertices, *Then* remaining distance and elevation gain decrease smoothly at sub-segment resolution.

### REQ-MAP-064: Workout Climb Ingestion, Spatial Deduplication & Toggleable Map Climbs Layer [Verified]
- **Tests**: `TST-MAP-066`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutRepository.kt`, `GeneralMapLayer.kt`, `MapFragmentWithTrackViewModel.kt`, `MapScreenWithTrack.kt`, `MapContentScope.kt`, `LiveClimbsRepository.kt`
- **Rationale**: Automatically enriches the athlete's personal Climb catalog as outdoor GPS workouts finish and exposes a toggleable Climbs overlay (`GeneralMapLayer.CLIMBS`) on maps (`ATT-6570`).
- **Description**:
  1. *Post-Workout Climb Ingestion (`REQ-MAP-064.1`)*: Upon workout ingestion (`WorkoutRepository`), detected outdoor GPS climbs SHALL be stored in `Climbs.db` using `50 m` start/end spatial deduplication against existing records (`ATT-6570`).
  2. *Toggleable Map Climbs Layer (`REQ-MAP-064.2`)*: `MapFragmentWithTrackViewModel`, `MapScreenWithTrack`, and `MapContentScope` SHALL expose a toggleable `GeneralMapLayer.CLIMBS` layer rendering persisted climb paths with category colors (`CLIMB_Z_INDEX = 28f`).
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a newly finished outdoor mountain ride passing a known hill and a new climb, *When* ingestion completes and the `Climbs` layer is enabled, *Then* the duplicate hill is not duplicated (`50 m` tolerance) while the new climb persists and renders on the map.

### REQ-MAP-066: Historical Workout Climb Backfill & Backup Self-Healing Parity [Verified]
- **Tests**: `TST-MAP-068`
- **System Requirement(s)**: `SYSREQ-TRK-008`, `SYSREQ-DEX-005`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutRepository.kt`, `ClimbsDatabaseManager.kt`, `DatabaseSchemaRegistry.kt`, `DatabaseConnectionManager.kt`, `MigrationEngine.kt`
- **Rationale**: Ensures athletes with years of existing workouts receive a complete `Climbs.db` library automatically and restores climb parity cleanly after legacy backups lacking `Climbs.db` (`ATT-6691`).
- **Description**:
  1. *Idempotent Background Historical Backfill (`REQ-MAP-066.1`)*: `WorkoutRepository` SHALL run a one-time idempotent background backfill (`climbs_workout_backfill_v1`) scanning existing outdoor GPS workouts into `Climbs.db`.
  2. *Backup Registry & Restore Self-Healing (`REQ-MAP-066.2`)*: `DatabaseSchemaRegistry`, `DatabaseConnectionManager`, and `MigrationEngine` SHALL include `Climbs.db` in full ZIP backups and reset `climbs_workout_backfill_v1` automatically whenever restoring an archive that lacked `Climbs.db`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* an upgrade from pre-Climbs data or restoring a backup ZIP without `Climbs.db`, *When* startup initialization completes, *Then* `WorkoutRepository` detects the unset backfill flag and populates `Climbs.db` idempotently.

### REQ-MAP-067: Reactive Stored Climbs Flow & ViewModel Repository Decoupling [Verified]
- **Tests**: `TST-MAP-069`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Non-Functional
- **Verification Method**: Unit
- **Implementation**: `LiveClimbsRepository.kt`, `MapFragmentWithTrackViewModel.kt`, `ClimbsDatabaseManager.kt`
- **Rationale**: Keeps ViewModels cleanly decoupled from direct `SQLiteDatabase` / `DatabaseManager` references while publishing newly ingested climbs immediately to active maps (`ATT-6692`).
- **Description**: `LiveClimbsRepository` SHALL expose reactive stored climb streams observed by `MapFragmentWithTrackViewModel` without requiring ViewModels or UI layers to access `ClimbsDatabaseManager` directly.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a climb saved during workout ingestion or backfill, *When* observing `LiveClimbsRepository` in `MapFragmentWithTrackViewModel`, *Then* stored climbs update reactively without direct SQLite dependencies in the ViewModel.

### REQ-CLM-008: Live Climb Detection Movement-Bearing Gating & Cache Reconciliation [Verified]
- **Tests**: `TST-CLM-008`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `LiveClimbsRepository.kt`
- **Rationale**: Stops free-riding Live Climb sheets from triggering prematurely when approaching a climb's start junction perpendicular to the ascent or descending it in reverse (`ATT-7131`).
- **Description**: `LiveClimbsRepository` SHALL gate free-riding live climb activation on movement-bearing alignment relative to the climb's entry direction, track ongoing climbs accurately via `PolylineProgressTracker`, and reconcile cached climbs when `Climbs.db` changes.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* crossing the base of a stored climb on a perpendicular road or riding down it in reverse, *When* `LiveClimbsRepository` evaluates candidate climbs, *Then* alignment gating prevents false activation while ascending along the climb entry triggers normally.

### REQ-CLM-009: Climb Detection Spike Guards, DEM Ground-Truth Cross-Validation & Corrupted Climbs Self-Healing [Verified]
- **Tests**: `TST-CLM-009`
- **System Requirement(s)**: `SYSREQ-TRK-008`, `SYSREQ-DEX-008`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ClimbDetector.kt`, `WorkoutRepository.kt`, `WorkoutClimbIngestionCoordinator.kt`
- **Rationale**: Prevents barometric pressure storms or GPS altitude spikes on flat roads from generating bogus "HC climbs" (`ATT-7133` / `ATT-7135`).
- **Description**:
  1. *Physical Step & Plausibility Spike Guards (`REQ-CLM-009.1`)*: `ClimbDetector` SHALL reject impossible single-step altitude jumps (`> 25 m`), excessive step grades (`> 45%`), and implausible average gradients (`> 25%` avg / `> 45%` max) including barometric calibration snap drops (`35 m` within `50 m`).
  2. *DEM Cross-Validation & Corrupted Climb Pruning (`REQ-CLM-009.2`)*: `WorkoutClimbIngestionCoordinator` and `WorkoutRepository` SHALL cross-validate borderline/suspect workout climbs against DEM elevation (`reject if DEM gain < 15 m or DEM grade < 2.2%`) and run a one-time cleanup pass pruning corrupted historical spikes in `Climbs.db`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a flat ride contaminated by a 60 m barometric spike, *When* processed by `ClimbDetector` and DEM cross-validation, *Then* the spurious climb is rejected and zero bogus flat-road climbs remain in `Climbs.db`.

### REQ-CLM-010: Configurable FIETS Index & Strava/Garmin Climb Categorization [Verified]
- **Tests**: `TST-CLM-010`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `Climb.kt`, `ClimbDetector.kt`, `TuningPreferencesDataStore.kt`, `NavigationSection.kt`, `RoutesRepository.kt`
- **Rationale**: Lets athletes choose between classic cycling `FIETS` scoring and `Strava / Garmin` `(length_m * avgGrade_%)` climb grading, refreshing existing climbs automatically on preference toggle (`ATT-7134`).
- **Description**: `Climb`, `ClimbDetector`, `TuningPreferencesDataStore`, and `NavigationSection` SHALL support switchable climb categorization formulas (`FIETS` vs. `Strava / Garmin`) persisted across sessions, automatically re-evaluating route and live climbs when the user switches formulas.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* switching the climb category formula from `FIETS` to `Strava / Garmin` in Navigation Tuning, *When* viewing route or map climb categories, *Then* climb categories recalculate cleanly under the selected formula (`RoutesRepository`).

### REQ-CLM-011: Deduplicate Overlapping Climbs in Climbs.db & Map Layer [Verified]
- **Tests**: `TST-CLM-011`
- **System Requirement(s)**: `SYSREQ-TRK-008`
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: `ClimbsDatabaseManager.kt`, `WorkoutRepository.kt`, `LiveClimbsRepository.kt`, `MapFragmentWithTrackViewModel.kt`, `ClimbDeduplicator.kt`
- **Rationale**: Merges near-identical climb segments recorded on repeated ascents of the same mountain road instead of stacking redundant overlapping polylines (`ATT-7136`).
- **Description**: `ClimbDeduplicator`, `ClimbsDatabaseManager`, `WorkoutRepository`, and `LiveClimbsRepository` SHALL deduplicate overlapping climbs both during ongoing ingestion and via a one-time historical cleanup pass so maps and lists render clean distinct ascents.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* 10 rides up the same local mountain pass producing near-overlapping climb polylines, *When* deduplication executes, *Then* `Climbs.db` and `MapFragmentWithTrackViewModel` display one representative ascent cleanly.

### REQ-CLM-012: Climb Ingestion DEM FIETS Calibration, Memory-Bounded Cleanup & Live Climb State-Machine/Concurrency Hardening [Verified]
- **Tests**: `TST-CLM-012`
- **System Requirement(s)**: `SYSREQ-TRK-008`, `SYSREQ-DEX-008`
- **Priority**: Critical
- **Type**: Non-Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `WorkoutClimbIngestionCoordinator.kt`, `ClimbsDatabaseManager.kt`, `ClimbDetector.kt`, `LiveClimbsRepository.kt`
- **Rationale**: Remediates KW50 `segments & climbs` Critical findings `G-11` and `G-12` (`ATT-10184` / `ATT-10250`), preventing legacy Strava/Garmin category drift, stale pre-DEM climb titles, OOM polyline loading during historical cleanup, `NaN` progress leaks, direct `APPROACHING -> FINISHED` jumps, concurrent formula/route-index races, wall-clock finish-hold corruption, and swallowed JVM errors.
- **Description**:
  1. *DEM-Calibrated FIETS Categorization & Title Parity (`REQ-CLM-012.1`)*: When DEM ground-truth validation adjusts a workout climb's elevation gain and average gradient, `WorkoutClimbIngestionCoordinator` SHALL assign the climb category using the default FIETS index (`distanceMeters`, calibrated DEM gain, and DEM summit altitude) and regenerate `Climb.name` from the calibrated distance and average gradient matching `ClimbDetector` formatting.
  2. *Memory-Bounded Corrupted-Climb Cleanup, Atomic Batch Deletion & Error Isolation (`REQ-CLM-012.2`)*: During historical corrupted-climb cleanup and deduplication, `WorkoutClimbIngestionCoordinator` and `ClimbsDatabaseManager` SHALL inspect workout climb metadata (`routeId == null`) and evaluate per-climb polylines one climb at a time without loading all full-resolution polylines simultaneously, delete all identified corrupted rows in a single atomic transaction, and leave the completion flag unset while rethrowing coroutine cancellation or fatal JVM errors if persistence fails.
  3. *Finite Progress Bounds & Coordinate Validation (`REQ-CLM-012.3`)*: `LiveClimbsRepository` SHALL reject non-finite or Null-Island (`|lat| < 1e-5` and `|lng| < 1e-5`) tracking coordinates without mutating live climb state and return finite `[0.0, 1.0]` progress and non-negative remaining distance and elevation values whenever climb distance is zero, negative, or non-finite.
  4. *Strict Approach-Before-Summit State Progression (`REQ-CLM-012.4`)*: While an active climb is in `APPROACHING` status, `LiveClimbsRepository` SHALL evaluate start-gate entry and approach abandonment before summit completion so approaching riders never transition directly from `APPROACHING` to `FINISHED` without first entering `ON_CLIMB`.
  5. *Atomic Candidate-Route Snapshots, Serialized Formula Refresh & Hydration Preservation (`REQ-CLM-012.5`)*: `LiveClimbsRepository` SHALL publish candidate climbs paired atomically with their owning route identifier so route climb indices (`routeIndex` of `totalRouteClimbs`) never reflect a mismatched route during route transitions, serialize scoring-formula updates with database refreshes, and preserve concurrent formula category updates and full-resolution polyline hydration across live tracking updates.
  6. *Monotonic Finish-Hold Timing & Exception Hygiene (`REQ-CLM-012.6`)*: `LiveClimbsRepository` SHALL measure the 5-second `FINISHED` display hold using a monotonic elapsed-time clock separate from climb-start timestamps so wall-clock jumps cannot prematurely clear or indefinitely freeze finished climb banners, while propagating coroutine cancellation and fatal JVM errors instead of catching `Throwable`.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a workout climb adjusted by DEM ground truth, *When* `WorkoutClimbIngestionCoordinator.extractAndPersistClimbs` persists it, *Then* `category` equals `ClimbCategory.fromFietsIndex(distanceMeters, demGain, endDem)` and `name` reflects the calibrated DEM average grade.
  - *Given* historical workout and route climbs in `Climbs.db` including corrupted spikes, *When* `cleanupCorruptedWorkoutClimbs` executes, *Then* all full polylines are never loaded at once, corrupted rows delete in one atomic transaction, and DB exceptions leave the migration flag unset.
  - *Given* zero/non-finite climb distance, Null-Island coordinates, an approaching rider near a loop summit, concurrent route/formula/hydration updates, or wall-clock jumps during the `FINISHED` hold, *When* `LiveClimbsRepository` processes tracking ticks, *Then* progress stays finite in `[0.0, 1.0]`, Null-Island is ignored, `APPROACHING` never jumps to `FINISHED`, route indices/categories remain consistent, and the `FINISHED` hold clears deterministically after `5,000 ms` of monotonic elapsed time.

### REQ-MAP-034: Designated Home-Base Selection for Return Navigation & Substring Disambiguation [Verified]
- **Tests**: `TST-MAP-036`
- **System Requirement(s)**: `SYSREQ-TRK-009`
- **Priority**: High
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `KnownLocationsDatabaseManager.java`, `KnownLocationsRepository.kt`, `KnownLocationsViewModel.kt`, `HomeLocationResolver.kt`, `KnownLocationsScreen.kt`, `EditKnownLocationDialog.kt`, `strings.xml`
- **Rationale**: Lets athletes pin any saved Known Location explicitly as their Home base (`is_home`, schema v6) for Return Navigation instead of relying purely on name matching (`ATT-2462`).
- **Description**: `KnownLocationsDatabaseManager` (v6 `is_home`), `KnownLocationsRepository`, `EditKnownLocationDialog`, `KnownLocationsScreen`, and `HomeLocationResolver` SHALL allow designating and clearing an explicit single Home known location (`is_home == 1`), resolving explicit Home first and falling back cleanly when unset.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* multiple saved Known Locations, *When* toggling `Home` on a location in `EditKnownLocationDialog`, *Then* SQLite schema v6 persists `is_home = 1` exclusively on that entry and `HomeLocationResolver` selects it as return destination.

### REQ-MAP-036: Known Locations: Heim-Basis Redundant Badge Excision & Start-Count Home Resolution Alignment [Verified]
- **Tests**: `TST-MAP-036`, `TST-MAP-038`
- **System Requirement(s)**: Derived (SW-only) — Known Locations UI badge cleanup and start-count home resolution.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `HomeLocationResolver.kt`, `KnownLocationsRepository.kt`, `KnownLocationsScreen.kt`
- **Rationale**: Removes the redundant `"Heim-Basis"` pill cluttering Known Location cards and resolves default implicit Home cleanly by highest workout start count (`ATT-2462` polish).
- **Description**:
  1. *Start-Count Fallback Alignment (`REQ-MAP-036.1`)*: When no explicit `is_home == 1` entry exists, `HomeLocationResolver` and `KnownLocationsRepository` SHALL resolve implicit Home as the location with highest recorded start count (`hitCount`), defaulting cleanly to the first non-empty entry (or `null` when empty) and resuming automatically if an explicit designation is cleared.
  2. *Clean Home Pill Presentation (`REQ-MAP-036.2`)*: `KnownLocationsScreen` SHALL suppress redundant secondary `"Heim-Basis"` text badges in favor of crisp single Home badge presentation.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* saved locations A (`hitCount = 2`) and B (`hitCount = 15`) with no explicit Home flag, *When* `KnownLocationsRepository.loadLocations()` resolves defaults, *Then* Location B carries `isHome == true`, reverting automatically whenever an explicit Home flag on A is later cleared.

### REQ-MAP-062: KnownLocationCard Sport Starts Breakdown Drill-Down Filter [Verified]
- **Tests**: `TST-MAP-064`
- **System Requirement(s)**: Derived (SW-only) — KnownLocationCard sport starts breakdown UI drill-down filter.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `KnownLocationsScreen.kt`, `WorkoutFilterCriteria.kt`, `ATrainingTrackerApp.kt`, `WorkoutSummariesTabbedScreen.kt`
- **Rationale**: Lets athletes tap any sport breakdown chip on a Known Location card to jump directly into the filtered Workouts history list (`ATT-6321`).
- **Description**: Tapping a Known Location card's sport-starts pill (`KnownLocationsScreen`) SHALL navigate via `ATrainingTrackerApp` into `WorkoutSummariesTabbedScreen` pre-filtered (`WorkoutFilterCriteria`) to workouts starting near that location and sport.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a Known Location showing `Bike: 12` and `Run: 4`, *When* tapping the `Bike` chip, *Then* the app navigates to Workouts filtered cleanly to Bike workouts started at that location.

### REQ-MAP-063: Cross-Surface Centered Material Heart Marker Parity for Known Locations [Verified]
- **Tests**: `TST-MAP-065`
- **System Requirement(s)**: Derived (SW-only) — Cross-surface Material heart marker icon visual parity.
- **Priority**: Low
- **Type**: Functional
- **Verification Method**: Unit, Integration
- **Implementation**: `EditKnownLocationDialog.kt`, `MapContentScope.kt`, `MapUtils.kt`, `KnownLocationsScreen.kt`
- **Rationale**: Gives Known Location pins one unified iconic centered Material heart vector silhouette across card thumbnails, dialogs, and full maps (`ATT-6463`).
- **Description**: `MapUtils.createCenteredHeartGlyphMarker` (`buildCanonicalMaterialHeartPath`) SHALL be shared uniformly across `KnownLocationsScreen`, `EditKnownLocationDialog`, and `MapContentScope` known-location layers with `(0.5f, 0.5f)` center anchoring.
- **Acceptance Criteria (Given-When-Then)**:
  - *Given* a saved Known Location displayed on card thumbnail, `EditKnownLocationDialog`, and `ATrainingTrackerMap`, *When* comparing center pin geometry, *Then* all three render identical centered Material heart vector markers anchored at `(0.5f, 0.5f)`.

---

## 7. Retired & Superseded Requirements (Traceability Archive)
*Historical requirement identifiers retained strictly for ASPICE traceability and historical changelog continuity; superseded behaviors MUST NOT be implemented.*

### REQ-MAP-030: Corridor-Based Route Grouping & Differentiating Thumbnail Zoom [Superseded]
- **Superseded By**: `REQ-MAP-035` (`ATT-2463`)
- **Tests**: `TST-MAP-032`
- **System Requirement(s)**: Derived (SW-only) — Superseded corridor-based route grouping heuristic.
- **Priority**: Medium
- **Type**: Functional
- **Verification Method**: Unit
- **Implementation**: Superseded (`GeoUtils.kt`, `RouteTabbedScreen.kt`, `RouteItem.kt`, `RouteList.kt`)
- **Rationale**: Superseded by `REQ-MAP-035` (`ATT-2463`) because grouping saved routes into corridor folders and zooming thumbnails tightly onto diverging segments confused athletes who preferred viewing full route thumbnails inside a flat ungrouped route list.
- **Description**: **[Superseded by `REQ-MAP-035`]** Historically specified collapsible corridor route grouping (`RouteTabbedScreen`, `RouteList`) and cropped diverging-loop thumbnail zoom (`RouteItem`); replaced permanently by flat ungrouped full-route presentation while preserving standalone geodesic helpers under `REQ-MAP-035`.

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
| `1.0.23-b` | 2026-11-27 | Lane 2 Author (`ATT-9771`, `--as agent1`) | `ATT-9771` | Refined & verified (`[Verified]`) `REQ-MAP-072` (`REQ-MAP-072.2`, `REQ-MAP-072.4`): added dynamic cached HTTPS directory browsing (`OfflineMapDirectoryBrowser`) for full worldwide Mapsforge v5 coverage (incl. China, all of France/Italy/Spain/UK/Canada/Brazil/Russia/50 US states) with 24 h JSON disk cache and static fallback, collapsible localized alphabetical country grouping (`OfflineMapCountryGroup`), authentic GPS-first -> device `Locale` fallback prioritization (`MapInitialLocationResolver.resolveAuthenticLocationOrNull`), and 9-locale parity (`108/108 PASS` + live `emulator-5554` `en` Light & `de` Dark screenshots inspected via `read_file`). |
| `1.0.24` | 2026-11-27 | Lane 2 Author (`ATT-9770`, `--as agent1`) | `ATT-9770` | Added `[Planned]` sub-requirement `REQ-MAP-072.5` specifying resumable HTTP `Range` (`206`/`200`/`416`) `.part` + `.part.meta` persistence across transient interruptions, bounded exponential `Result.retry()` preserving `OfflineMapDownloadQueue` active slots, explicit cancel/terminal cleanup, and `FOREGROUND_SERVICE_TYPE_DATA_SYNC` foreground `WorkManager` execution. |
| `1.0.25` | 2026-11-27 | Lane 2 Author (`ATT-9770`, `--as agent1`) | `ATT-9770` | Promoted `REQ-MAP-072.5` to `[Verified]` (`OfflineMapPartialDownloadStore`, `OfflineMapDownloadWorker`, `OfflineMapDownloadQueue`, `AndroidManifest.xml`, 9-locale notification strings) following 10 targeted unit/Robolectric/manifest/localization/contract suites PASS and live Android 15 `emulator-5554` `dataSync` FGS download of `monaco.map` (`354,495` bytes, `notificationType: 1`, zero leftovers/errors). |
| `1.0.27` | 2026-11-28 | Lane 1 Author (`ATT-9806`, `--as agent1`) | `ATT-9806` | Refined & verified (`[Verified]`) `REQ-MAP-072.4` (`OfflineMapsViewModel`, `OfflineMapsScreen`, `OfflineMapsCatalogComponents`, 9-locale `strings_offline_maps.xml`): explicit collapse override (`collapsedCountryKeys` / `isCountryGroupExpanded`) so prioritized user region (`Deutschland`) and active-download/search groups collapse reliably on 1 tap, cohesive M3 expanded accordion hierarchy (`secondaryContainer` header, circular `primary` `ExpandLess` badge, `0.dp`-seam `surfaceContainerLow` child group with `3.dp` `primary` rail, zero nested cards), and truthful pre-expand unloaded subfolder subtitles (`Regionen · Tippen zum Laden` instead of misleading `"1+"`), verified via `133/133` targeted unit tests + 6 live `emulator-5554` `de` Light & `en` Dark screenshots inspected via `read_file`. |
| `1.0.29` | 2026-11-28 | Lane 1 Author (`ATT-9849`, `--as agent1`) | `ATT-9849` | Removed contradictory `Derived (SW-only) — Refining` prefix on `REQ-MAP-069` and `REQ-MAP-070` so both cleanly declare `SYSREQ-TRK-004` without double-counting in `TST-PRO-103.2`. |
| `1.0.30` | 2026-12-02 | Lane 2 Author (`ATT-9853`, `--as agent1`) | `ATT-9853` | Added and verified `REQ-MAP-071.6` (`[Verified]`) extending Offline OSM base-map parity via shared `OfflineBaseMapHelper` with target coverage fallback to `EditKnownLocationDialog`, `ManualClusterScreen`, and `LapEditBottomSheet` (`959/959` targeted unit/Compose tests PASS, `:app:detekt` PASS, and 4 live `emulator-5554` Light/Dark/fallback screenshots inspected via `read_file`). |
| `1.0.31` | 2026-12-02 | Lane 2 Author (`ATT-9851`, `--as agent1`) | `ATT-9851` | Added `REQ-MAP-078` (`[Planned]`) and refined `REQ-MAP-071.5` (Chesterton's Fence) specifying zero-OpenGL Offline OSM tile-stitched previews (`OfflineOsmPreviewProjection`, `OfflineOsmPreviewTileCache`, `OfflineOsmPreviewCanvas`) in `PathPreviewMap` with reusable `ATT-9852` viewport/overlay API, coverage fallback, Light/Dark theme hot-swap, and `MapMemoryTrimHelper` eviction. |
| `1.0.32` | 2026-12-02 | Lane 2 Author (`ATT-9851`, `--as agent1`) | `ATT-9851` | Promoted `REQ-MAP-078` to `[Verified]` following `109/109` targeted Tier-1 unit/Robolectric Compose/contract tests PASS, `:app:detekt` `0` findings, and 4 authentic visual screenshots inspected via `read_file` (`Rule 8.5`). |
| `1.0.33` | 2026-12-02 | Lane 1 Author (`ATT-9862`, `--as agent1`) | `ATT-9862` | Refined & verified (`[Verified]`) `REQ-MAP-072.4`: promoted `OfflineMapsScreen` to `R.id.drawer_offline_maps` in collapsible Settings drawer directly below `R.id.drawer_display_settings`, wired `OFFLINE_MAPS_PATTERN`, retired redundant `NavigationSection` link & unused strings across 9 locales (`165/165 PASS` + 5 live `emulator-5554` screenshots, `CRASH_COUNT=0`). |
| `1.0.34` | 2026-12-03 | Lane 1 Author (`ATT-9852`, `--as agent1`) | `ATT-9852` | Extended & verified (`[Verified]`) `REQ-MAP-078` (`REQ-MAP-078.4`, `REQ-MAP-078.6`, `REQ-MAP-078.7`): transparent `ARGB_8888` `overlayTileProvider`, `underlayContent`, `CenteredHeart` marker, compact `OfflineOsmAttributionBadge`, and `PeriodSummaryCard` / `KnownLocationsScreen` Offline OSM preview wiring (`80/80 PASS`, `CRASH_COUNT=0`). |
| `1.0.35` | 2026-12-03 | Lane 2 Author (`ATT-9863`, `--as agent1`) | `ATT-9863` | Refined & verified (`[Verified]`) `REQ-MAP-074` (`REQ-MAP-074.1`, `REQ-MAP-074.2`): Mapsforge v3–v5 `OfflineMapTileIndexReader`, off-main-thread `rememberOfflineRouteCoverage`, and two-pass polygon-first `OfflineMapCatalogPolygons` matching (`60/60 PASS`, `CRASH_COUNT=0`). |
| `1.0.36` | 2026-12-03 | Lane 2 Author (`ATT-9864`, `--as agent1`) | `ATT-9864` | Refined & verified (`[Verified]`) `REQ-MAP-074` (`REQ-MAP-074.3`, `REQ-MAP-074.4`): shared live `WorkManager` + `OfflineMapDownloadQueue` observation (`ENQUEUED` / `RUNNING` / `FAILED` / `CANCELLED` / `SUCCEEDED`) across route & pre-ride surfaces (`198/198 PASS`, `CRASH_COUNT=0`). |
| `1.0.37` | 2026-12-03 | Lane 2 Author (`ATT-9865`, `--as agent1`) | `ATT-9865` | Refined & verified (`[Verified]`) `REQ-MAP-073` (`REQ-MAP-073.1`..`REQ-MAP-073.4`): 6 built-in Light/AMOLED render presets, hardened `.zip` extraction, and `OfflineMapsScreen` dropdown selector (`202/202 PASS`, `CRASH_COUNT=0`). |
| `1.0.38` | 2026-12-03 | Lane 1 Author (`ATT-9905`, `--as agent1`) | `ATT-9905` | Added & verified (`[Verified]`) `REQ-MAP-079` (`REQ-MAP-079.1`..`REQ-MAP-079.5`): toggleable `WorkoutMapSpatialLayer.PHOTOS`, `35 m` co-located clustering, bounded LRU framed thumbnail cache, `WorkoutPhotoPreviewBottomSheet`, and 9-locale parity (`56/56 PASS`, `CRASH_COUNT=0`). |
| `1.0.39` | 2026-12-04 | Lane 1 Author (`ATT-10033`, `--as agent1`) | `ATT-10033` | Added & verified (`[Verified]`) `REQ-MAP-073.5` and refined `REQ-MAP-078.6`: bundled `period_muted_light.xml` / `period_muted_dark.xml` and isolated muted provider/cache namespaces for Period & Heatmap views (`142/142 PASS`, `CRASH_COUNT=0`). |
| `1.0.40` | 2026-12-04 | Lane 2 Author (`ATT-10040`, `--as agent1`) | `ATT-10040` | Refined & verified (`[Verified]`) `REQ-MAP-074` (`REQ-MAP-074.1`, `REQ-MAP-074.2`): border-tile coverage guards and topology-consistent Central European polygons (`51/51 PASS`, `verify_requirement_governance.py` exit `0`). |
| `1.0.41` | 2026-12-04 | Lane 2 Author (`ATT-10048`, `--as agent1`) | `ATT-10048` | Refined & verified (`[Verified]`) `REQ-MAP-072` & `REQ-MAP-073` per PO Decision: removed manual local `.map` & theme import buttons, `CUSTOM` enum option (safe migration to `CYCLING_GRAVEL`), dead SAF import paths, and 17 unused strings across 9 locales. |
| `1.0.42` | 2026-12-04 | Lane 2 Author (`ATT-10046`, `--as agent1`) | `ATT-10046` | Added `[Planned]` `REQ-MAP-080` (`REQ-MAP-080.1`..`REQ-MAP-080.5`) for local SRTM `.hgt` DEM reader, flat `DemFolderFS` storage, offline-first DEM integration, and UI section. |
| `1.0.43` | 2026-12-04 | Lane 2 Author (`ATT-10046`, `--as agent1`) | `ATT-10046` | Promoted `REQ-MAP-080` (`REQ-MAP-080.1`..`REQ-MAP-080.5`) to `[Verified]` (`454/454 PASS` across 53 targeted suites, `:app:detekt` `0` findings, `CRASH_COUNT=0`). |
| `1.0.44` | 2026-12-05 | Lane 1 Author (`ATT-10045`, `--as agent1`) | `ATT-10045` | Refined & verified (`[Verified]`) `REQ-MAP-072` & `REQ-MAP-073.1`: contour-enabled Freizeitkarte `.map.zip` catalog upgrades, hardened streaming extractor, dual contour labels, and CC-BY-3.0/Sonny attribution (`143/143 PASS`, `CRASH_COUNT=0`). |
| `1.0.45` | 2026-12-05 | Lane 1 Author (`ATT-10047`, `--as agent1`) | `ATT-10047` | Added `[Planned]` `REQ-MAP-081` (`REQ-MAP-081.1`..`REQ-MAP-081.5`) for Offline OSM 3D Hillshading via Mapsforge `HillsRenderConfig`. |
| `1.0.46` | 2026-12-05 | Lane 1 Author (`ATT-10047`, `--as agent1`) | `ATT-10047` | Promoted `REQ-MAP-081` to `[Verified]` (`89/89 PASS` across 9 targeted suites, `:app:detekt` `0` findings, `CRASH_COUNT=0`). |
| `1.0.47` | 2026-12-05 | Lane 2 Author (`ATT-10043`, `--as agent1`) | `ATT-10043` | Refined & verified (`[Verified]`) `REQ-MAP-073.3`: `OfflineMapLayerSwitcher` vertical spacing, selected-row highlight, and accurate hiking theme subtitle strings (`40/40 PASS`, `CRASH_COUNT=0`). |
| `1.0.48` | 2026-12-05 | Lane 2 Author (`ATT-10053`, `--as agent1`) | `ATT-10053` | Added `[Planned]` `REQ-MAP-082` (`REQ-MAP-082.1`..`REQ-MAP-082.6`) for 3-tier sport-specific Offline OSM render theme hierarchy, live auto-detection, cache isolation, and session override. |
| `1.0.49` | 2026-12-05 | Lane 2 Author (`ATT-10053`, `--as agent1`) | `ATT-10053` | Promoted `REQ-MAP-082` to `[Verified]` (`106/106 PASS` across 14 targeted suites, `SportType.db` v5 upgrade verified, `CRASH_COUNT=0`). |
| `1.0.51` | 2026-12-05 | Lane 1 Author (`ATT-10047`, `--as agent1`) | `ATT-10047` | Addressed PO feedback and promoted `REQ-MAP-081` (`REQ-MAP-081.1`..`REQ-MAP-081.6`) to `[Verified]` with automatic Skadi SRTM1 `.hgt.gz` fetching (`107/107 PASS`, `CRASH_COUNT=0`). |
| `1.0.52` | 2026-12-05 | Lane 1 Author (`ATT-10120`, `--as agent1`) | `ATT-10120` | Refined & verified (`[Verified]`) `REQ-MAP-074.2`: `BORDER_SN_CZ` polygon alignment around southern Vogtland (`223/223 PASS`, zero interior overlap). |
| `1.0.53` | 2026-12-05 | Lane 3 Author (`ATT-10121`, `--as agent1`) | `ATT-10121` | Refined & verified (`[Verified]`) `REQ-MAP-073.1`: translucent `#AARRGGBB` contour hairlines, `scale="none"`, and zoom-gated contour `<pathText>` labels across 4 themes. |
| `1.0.54` | 2026-12-06 | Lane 3 Author (`ATT-10122`, `--as agent1`) | `ATT-10122` | Refined & verified (`[Verified]`) `REQ-MAP-073.1`: Freizeitkarte TagTransform trail coverage and exclusive-negation `v="-|..."` rules across all 6 outdoor themes. |
| `1.0.55` | 2026-12-06 | Lane 1 Author (`ATT-10168`, `--as agent1`) | `ATT-10168` | Updated `REQ-MAP-072.5` and `REQ-MAP-081.6` for Google Play FGS minimization: removed `FOREGROUND_SERVICE_DATA_SYNC` and `setForeground()`. |
| `1.0.56` | 2026-12-07 | Lane 1 Author (`ATT-9521`, `--as agent1`) | `ATT-9521` | Pruned over-broad `SYSREQ-TRK-004` / dual-derived links to authentic `SYSREQ-*` parents or explicit `Derived (SW-only)` rationales (Finding `C-07`). |
| `1.0.57` | 2026-12-07 | Lane 2 Author (`ATT-10169`, `--as agent1`) | `ATT-10169` | Updated & verified (`[Verified]`) `REQ-MAP-074.1`..`REQ-MAP-074.2`: `z16` `wayTileBitmask` coverage verification & `3x3` interior tolerance in `OfflineMapTileIndexReader` (`233/233 PASS`). |
| `1.0.58` | 2026-12-07 | Lane 2 Author (`ATT-10166`, `--as agent1`) | `ATT-10166` | Refined & verified (`[Verified]`) `REQ-MAP-080` & `REQ-MAP-081`: coupled `.hgt` DEM download/GC to installed `.map` regions and relocated 3D Hillshading switch into `StorageAndControlsCard` (`266/266 PASS`). |
| `1.0.59` | 2026-12-08 | Lane 2 Author (`ATT-10170`, `--as agent1`) | `ATT-10170` | Refined & verified (`[Verified]`) `REQ-MAP-073.1`: eliminated contour double-draw via `k="contour_ext" v="~"` and added `curve="cubic"` contour smoothing across all 6 outdoor themes (`238/238 PASS`). |
| `1.0.60` | 2026-12-11 | Lane 3 Author (`ATT-10429`, `--as agent1`) | `ATT-10429` | Added `[Planned]` `REQ-MAP-083` (`REQ-MAP-083.1`..`REQ-MAP-083.5`) for Offline OSM preview tile muting, cased polylines, compact Start/End dots, apex pin omission, and compact attribution. |
| `1.0.61` | 2026-12-11 | Lane 3 Author (`ATT-10429`, `--as agent1`) | `ATT-10429` | Promoted `REQ-MAP-083` to `[Verified]` (`92/92 PASS`, `:app:detekt` `0` violations, `CRASH_COUNT=0`). |
| `1.0.62` | 2026-12-12 | Lane 3 Author (`ATT-10054`, `--as agent1`) | `ATT-10054` | Added `[Planned]` `REQ-MAP-084` (`REQ-MAP-084.1`..`REQ-MAP-084.5`) for Sport Map Styles configuration UI in `EditSportTypeDialog` & `OfflineMapsScreen`. |
| `1.0.63` | 2026-12-12 | Lane 3 Author (`ATT-10054`, `--as agent1`) | `ATT-10054` | Promoted `REQ-MAP-084` to `[Verified]` (`127/127 PASS`, `lint_safe_enum.py` PASS, `CRASH_COUNT=0`). |
| `1.0.64` | 2026-12-12 | Lane 3 Author (`ATT-10055`, `--as agent1`) | `ATT-10055` | Added `[Planned]` `REQ-MAP-085` (`REQ-MAP-085.1`..`REQ-MAP-085.4`) for preview card sport render theme resolution & bounded multi-theme `RenderThemeFuture` LRU. |
| `1.0.65` | 2026-12-12 | Lane 3 Author (`ATT-10055`, `--as agent1`) | `ATT-10055` | Promoted `REQ-MAP-085` to `[Verified]` (`66/66 PASS`, `CRASH_COUNT=0`). |
| `1.0.66` | 2026-12-12 | Lane 3 Author (`ATT-10457`, `--as agent1`) | `ATT-10457` | Refined & verified (`[Verified]`) `REQ-MAP-083` (`REQ-MAP-083.1`, `REQ-MAP-083.2`): `muteBaseTiles = true` on `KnownLocationsScreen` thumbnails while preserving `PeriodSummaryCard` isolation (`56/56 PASS`). |
| `1.0.67` | 2026-12-16 | Lane 3 Author (`ATT-10445`, `--as agent1`) | `ATT-10445` | Restructured shard into feature-structured Q1–Q5 format: organized all 91 requirements into 6 capability sections plus terminal `## 7. Retired & Superseded Requirements` (`REQ-MAP-030` `[Superseded]` by `REQ-MAP-035`), backfilled all 59 legacy missing `- **Description**:` blocks, fixed 6 legacy parser-split entries (`REQ-MAP-028`, `032`, `033`, `049`, `052`, `REQ-GEO-001`), decomposed all multi-`SHALL` descriptions into atomic single-`SHALL` clauses, purged Q3/Q4 leakage from normative descriptions, aligned stale production paths, and preserved 100% of `REQ-*` IDs, `Tests`, and `System Requirement(s)` traceability. |
| `1.0.68` | 2026-12-16 | Lane 1 Author (`ATT-10223`, `--as agent1`) | `ATT-10223` | Refined `REQ-MAP-028` (added `[Planned]` atomic clauses `REQ-MAP-028.4`–`.7` for windowed polyline projection, safe distance clamping, scaled `0.6 × threshold` off-route hysteresis, thread-safe repository state/exception handling, cue-ID transition alerts, `STREAM_MUSIC` audio routing & synchronized `ToneGenerator` lifecycle, and `TurnCueDetector` `0f`/`NaN` + antimeridian fixes) and `REQ-MAP-026` (added `[Planned]` `REQ-MAP-026.3` for `WaypointDistanceCalculator` safe distance clamping). |
| `1.0.69` | 2026-12-16 | Lane 1 Author (`ATT-10223`, `--as agent1`) | `ATT-10223` | Promoted `REQ-MAP-028` (`.4`–`.7`) and `REQ-MAP-026` (`.3`) to `[Verified]` following Stage 4 implementation and Stage 5 Tier-1 + `auto_gate.py` (`tier-a`) verification across `TurnByTurnNavigationEngineTest`, `TurnAlertTriggersTest`, `NavigationAudioAlertManagerTest`, `TurnCueDetectorTest`, `WaypointDistanceCalculatorTest`, `GeoMathTest`, `ArchitectureConformanceContractTest`, and `SystemArchitectureDesignContractTest`. |
| `1.0.70` | 2026-12-16 | Lane 2 Author (`ATT-10225`, `--as agent1`) | `ATT-10225` | Added `[Planned]` `REQ-MAP-086` (`REQ-MAP-086.1`–`REQ-MAP-086.4`) hardening `ReturnNavigationRepository`, `ReturnCorridorSnapper`, `ReturnNavigationState`, `ForkNavigationRepository`, and `ElevationAwareEtaCalculator` (KW50 `ATT-10180` Finding `G-04`). |
| `1.0.71` | 2026-12-16 | Lane 2 Author (`ATT-10225`, `--as agent1`) | `ATT-10225` | Promoted `REQ-MAP-086` (`REQ-MAP-086.1`–`REQ-MAP-086.4`) to `[Verified]` following `86/86` Tier-1 targeted unit/contract/localization test PASS and automated gate verification. |
| `1.0.72` | 2026-12-16 | Lane 3 Author (`ATT-10232`, `--as agent1`) | `ATT-10232` | Added `[Planned]` `REQ-MAP-087` (`REQ-MAP-087.1`–`REQ-MAP-087.6`) hardening offline map preferences hydration, chunked HTTP-200 size validation, non-destructive replacement/install/ZIP/queue safety, per-hop redirect host allowlisting, cancellation/error propagation, and Mapsforge FD/muted-dark/polar/theme-cache resilience (`ATT-10183` `G-01`–`G-06`). |
| `1.0.73` | 2026-12-16 | Lane 3 Author (`ATT-10232`, `--as agent1`) | `ATT-10232` | Promoted `REQ-MAP-087` (`REQ-MAP-087.1`–`REQ-MAP-087.6`) to `[Verified]` following `160/160` Tier-1 targeted unit/contract test PASS across 12 suites and `auto_gate.py` (`tier-a`) verification. |
| `1.0.74` | 2026-12-16 | Lane 3 Author (`ATT-10250`, `--as agent1`) | `ATT-10250` | Added `[Planned]` `REQ-CLM-012` (`REQ-CLM-012.1`–`REQ-CLM-012.6`) hardening `WorkoutClimbIngestionCoordinator`, `ClimbsDatabaseManager`, `ClimbDetector`, and `LiveClimbsRepository` against KW50 `ATT-10184` Critical findings `G-11`–`G-12`. |
| `1.0.75` | 2026-12-16 | Lane 3 Author (`ATT-10250`, `--as agent1`) | `ATT-10250` | Promoted `REQ-CLM-012` (`REQ-CLM-012.1`–`REQ-CLM-012.6`) to `[Verified]` following `90/90` Tier-1 targeted unit/contract test PASS across 9 suites and `auto_gate.py` (`tier-a`) verification. |
| `1.0.76` | 2026-12-25 | Lane 3 Author (`ATT-10231`, `--as agent1`) | `ATT-10231` | Added `[Planned]` `REQ-GEO-004` (`REQ-GEO-004.1`–`REQ-GEO-004.4`) for KW50 Finding `G-10` route matching optimization/correctness, pure layer decoupling (`0` upward `ui.*` imports), `PowerPhysiologyCalculator` monolith/Detekt burn-down, and `@Tst`/`§5.4`/Kover `critical_packages` governance. |
| `1.0.77` | 2026-12-25 | Lane 2 Escalation Author (`ATT-10231`, `--as agent1`) | `ATT-10231` | Promoted `REQ-GEO-004` (`REQ-GEO-004.1`–`REQ-GEO-004.4`) to `[Verified]` (`748/748` Android targeted/contract tests PASS across `80` suites, `:app:detekt` `0` issues with `-263` baseline burn-down `7,790 -> 7,527`, `:app:compileOpensourceDebugKotlin` PASS, `34/34` ticket Python baseline/evidence tests / `676/676` across `10` suites in `auto_gate.py` PASS, and live `emulator-5554` boot smoke PASS). |
| `1.0.78` | 2026-12-25 | Lane 2 Author (`ATT-10251`, `--as agent1`) | `ATT-10251` | Added `[Planned]` `REQ-GEO-005` (`REQ-GEO-005.1`–`REQ-GEO-005.4`) for KW50 Findings `G-13`..`G-16` (`ATT-10184`): climb math edge-case hardening, `SegmentHelper` -> `GeoMath` migration (`-2` PMD), `GradeFormatter` (`§1.1`), `SegmentsRepository` encapsulation (`§2.5`), Detekt burn-down, `§5.4`/reflection/`@Tst` test hygiene, and Kover `critical_packages`. |
| `1.0.79` | 2026-12-25 | Lane 2 Author (`ATT-10251`, `--as agent1`) | `ATT-10251` | Promoted `REQ-GEO-005` (`REQ-GEO-005.1`–`REQ-GEO-005.4`) to `[Verified]` following targeted unit/UI/contract verification (`251/251` PASS across 35 suites including `ClimbTitleLocalizationScreenshotTest`), Python baseline/evidence verification (`35/35` PASS), `check_static_analysis_baselines.py --require-pmd` PASS (`Detekt 7527->7387`, `PMD 60->58`), and `verify_requirement_governance.py` PASS. |
| `1.0.80` | 2026-12-26 | Lane 2 Author (`ATT-10273`, `--as agent1`) | `ATT-10273` | Added `[Planned]` `REQ-MAP-088` (`REQ-MAP-088.1`–`REQ-MAP-088.4`) for KW50 `ATT-10175` Findings `G-01`–`G-02`: off-Main spatial matching/1-Hz sorting/auto-detection, reactive `StarredSegmentsScreen` routes flow, `TurnPromptBanner` cue-identity re-arming, hoisted blank-screen-free `BackHandler`s, `GpxImportViewModel`/`RoutesViewModel` cancellation/error/double-submit/batch-select-all hardening, keyed `EditRouteScreen` state, reactive Strava connection state, and 9-locale GPX import error/skip strings. |
| `1.0.81` | 2026-12-26 | Lane 2 Author (`ATT-10273`, `--as agent1`) | `ATT-10273` | Promoted `REQ-MAP-088` (`REQ-MAP-088.1`–`REQ-MAP-088.4`) to `[Verified]` following targeted Tier-1 verification (`248/248 PASS` across `48` suites including `RouteAndSegmentHardeningUiTest`, `RoutesDatabaseManagerBatchSelectionTest`, `GpxImportViewModelTest`, `RoutesViewModelTest`, `RouteSelectorViewModelTest`, `SegmentListViewModelTest`, `TranslationParityTest`, `ArchitectureConformanceContractTest`, and `ExceptionHandlingHygieneTest`) and live `emulator-5554` verification (`CRASH_LOG_LINES=0`). |
| `1.0.82` | 2026-12-27 | Lane 3 Author (`ATT-10949`, `--as agent1`) | `ATT-10949` | Added `[Planned]` `REQ-MAP-089` (`REQ-MAP-089.1`–`REQ-MAP-089.3`) for KW50 `ATT-10183` Split Part C (`ATT-10949`): single repository-level download-completion reload observer, `< 1,000` LoC decomposition of `OfflineRouteCoverageBanner`, `MapsforgeOfflineTileProvider`, `OfflineMapsScreen`, and `OfflineMapTileIndexReader`, in-scope `ui/map/offline/` Detekt burn-down, and direct behavioral Compose/JVM tests for `OfflineDemSection` and `OfflineMapsCatalogComponents`. |
| `1.0.83` | 2026-12-27 | Lane 3 Author (`ATT-10949`, `--as agent1`) | `ATT-10949` | Promoted `REQ-MAP-089` (`REQ-MAP-089.1`–`REQ-MAP-089.3`) to `[Verified]` following `299/299` targeted `ui.map.offline.*` + `ArchitectureConformanceContractTest` PASS, `:app:detekt` `0` issues (`6,705 -> 6,591`, `-114` in-scope offline entries), `check_static_analysis_baselines.py` + `9/9` Python tests PASS, and live `emulator-5554` visual audit (`3` screenshots inspected via `read_file`, `CRASH_COUNT=0`). |
| `1.0.84` | 2026-12-28 | Lane 1 Author (`ATT-10990`, `--as agent1`) | `ATT-10990` | Amended `REQ-MAP-073` (`[Planned]`, added `REQ-MAP-073.6` with 4-field Chesterton's Fence audit, `SYSREQ-TRK-009`) for Android `libcore`-compatible `setXIncludeAware` guarding in `OfflineMapThemeManager.validateThemeXml()` (`N/A - 0 string changes`). |
| `1.0.85` | 2026-12-28 | Lane 1 Author (`ATT-10990`, `--as agent1`) | `ATT-10990` | Promoted `REQ-MAP-073` (`REQ-MAP-073.6`) to `[Verified]` after guarding `isXIncludeAware = false` in `OfflineMapThemeManager.kt` (`321/340` LoC), `32/32` targeted JVM unit tests PASS across `5` suites, `2/2` real Android ART `libcore` tests PASS (`XmlParserLibcoreCompatAndroidTest` validating all 8 bundled themes on `emulator-5554`, `0` crash logcat), `:app:compileOpensourceDebugKotlin` PASS, and SHA-256 evidence bundle `docs/engineering/test_evidence/tickets/ATT-10990/`. |
| `1.0.86` | 2026-12-31 | Lane 3 Author (`ATT-11066`, `--as agent1`) | `ATT-11066` | Refined & verified (`[Verified]`) `REQ-MAP-071` (`REQ-MAP-071.5`, `REQ-MAP-071.6`): wired `checkTargetCoverage = true` & `O(K)` zero-allocation dynamic pan coverage fallback (`PrecomputedTargetCoverage`, `resolveDynamicOfflineCoverage`, `MapContentScopeImpl.extractCoverageTargetPoints`, `resolveMapCoverageTarget`) into `ATrainingTrackerMap.kt`, `MapContentScope.kt`, and `OfflineBaseMapHelper.kt` (`301/301` targeted unit/Compose/contract tests PASS across `30` suites, `:app:detekt` `0` issues, live `emulator-5554` Monaco in-coverage Offline OSM & Alpe d'Huez out-of-coverage Google Maps fallback screenshots inspected via `read_file`, `0` app crashes). |
