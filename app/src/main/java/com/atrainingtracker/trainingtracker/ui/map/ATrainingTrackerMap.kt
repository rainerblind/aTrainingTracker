/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.ui.map

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.ui.map.offline.MapBaseSource
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapPreferences
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapTileProviderManager
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmAttributionBadge
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapEffect
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.MapsComposeExperimentalApi
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.TileOverlay
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberTileOverlayState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlin.math.floor

/**
 * The primary Map Singleton for the application, providing a high-level DSL for rendering athletic data.
 *
 * This component orchestrates the Google Maps engine with standardized behaviors:
 * 1. **Modular Content (DSL)**: Data layers (Tracks, Routes, Heatmaps) are added via a [MapContentScope] block.
 * 2. **Intelligent Focus**: Managed by [MapBoundsController], ensuring the camera snaps to relevant data.
 * 3. **Shared Overlays**: Handles common UI elements like the user location arrow and the interactive scrubber.
 * 4. **Performance**: Offloads heavy processing (like heatmap generation) to background threads.
 *
 * @param zoomFocus Determines the camera's auto-fit strategy (e.g., center on user vs. fit all markers).
 * @param initialBounds Optional spatial boundaries to snap the camera to immediately upon creation.
 * @param currentLocationFlow Reactive stream of the user's GPS coordinates.
 * @param activeScrubPath The path used for the interactive scrubber (e.g., when sliding a finger on a chart).
 * @param content The DSL block defining what additional data layers to render.
 */
/**
 * Resolves [MapProperties] dynamically based on dark mode state.
 *
 * Requirements: REQ-MAP-021
 * - Dark mode (isDark == true): MapType.NORMAL + DarkMapStyle
 * - Light mode (isDark == false): MapType.TERRAIN + null style options (standard baseline)
 */
fun resolveMapProperties(
    isDark: Boolean,
    darkMapStyleOptions: MapStyleOptions?,
    isMyLocationEnabled: Boolean = false,
    lightMapType: MapType = MapType.TERRAIN
): MapProperties = DarkMapStyle.resolveMapProperties(
    isDark = isDark,
    darkMapStyleOptions = darkMapStyleOptions,
    isMyLocationEnabled = isMyLocationEnabled,
    lightMapType = lightMapType
)

/**
 * Z-index for the Mapsforge offline base-map `TileOverlay`, strictly beneath all heatmaps (`0f`),
 * tracks (`>= 5f`), climbs (`28f`), segments (`30f`), markers (`50f`), and user location (`100f`)
 * (`REQ-MAP-071.4`).
 */
const val OFFLINE_BASE_TILE_Z_INDEX: Float = -100f
private const val OVERLAY_VIEWPORT_MARGIN_FRACTION: Double = 0.25
private const val RADAR_VIEWPORT_MARGIN_FRACTION: Double = 0.15

/**
 * Returns `true` iff offline OpenStreetMap vector tile rendering is actively engaged
 * (`REQ-MAP-071.4`): [MapBaseSource.OFFLINE_OSM] is selected AND at least one valid `.map` file is
 * installed.
 */
fun isOfflineOsmActive(baseSource: MapBaseSource, installedMapCount: Int): Boolean =
    baseSource == MapBaseSource.OFFLINE_OSM && installedMapCount > 0

/**
 * Resolves [MapProperties] taking [MapBaseSource] and installed offline `.map` availability into
 * account (`REQ-MAP-071.4`).
 *
 * - When [isOfflineOsmActive] is `true`: returns `MapProperties(mapType = MapType.NONE)` with null
 *   custom style so the Mapsforge `TileOverlay` renders cleanly underneath all map layers.
 * - Otherwise (either [MapBaseSource.GOOGLE] or zero `.map` files installed): falls back cleanly
 *   to existing Google Maps resolution (`mapTypeOverride`, `useMutedStyle`, or `DarkMapStyle`),
 *   preserving `WorkoutBaseMapType` orthogonally.
 */
fun resolveOfflineAwareMapProperties(
    baseSource: MapBaseSource,
    installedMapCount: Int,
    isDark: Boolean,
    context: Context,
    useMutedStyle: Boolean = false,
    mapTypeOverride: MapType? = null
): MapProperties {
    if (isOfflineOsmActive(baseSource, installedMapCount)) {
        return MapProperties(
            mapType = MapType.NONE,
            mapStyleOptions = null,
            isMyLocationEnabled = false
        )
    }
    return if (mapTypeOverride != null) {
        DarkMapStyle.resolveExplicitMapProperties(
            mapType = mapTypeOverride,
            isDark = isDark,
            context = context
        )
    } else if (useMutedStyle) {
        DarkMapStyle.resolveHeatmapMapProperties(isDark, context)
    } else {
        val darkOptions = if (isDark) DarkMapStyle.getMapStyleOptions(context) else null
        resolveMapProperties(isDark, darkOptions)
    }
}

/**
 * Plain non-snapshot holder for hysteresis-buffered viewport bounds (Rule 66 / Sec 1.10:
 * avoids Compose MutableState writes during composition).
 */
private class ViewportBoundsHolder(var bounds: MapViewportBounds? = null)

/**
 * Quantizes camera zoom to `0.25f` steps for Compose map layer rendering (`REQ-STB-027.1`).
 *
 * Isolates high-frequency (60–120 FPS) `FOLLOW_ME` pan/bearing/micro-zoom camera animations from
 * triggering full `ATrainingTrackerMap` recompositions while preserving every `MapLayers` threshold
 * (`13f`, `14f`, `15f`, `15.5f`, `16f`, `17f`), `steppedZoom = zoom.toInt()`, and
 * `resolveRadarPassZoomBucket(zoom)` (`14.5f`..`18.5f`).
 */
internal fun quantizeMapZoomForLayers(zoom: Float): Float {
    if (!zoom.isFinite()) return 0f
    return floor(zoom * 4f) / 4f
}

@OptIn(MapsComposeExperimentalApi::class)
@Composable
fun ATrainingTrackerMap(
    // Global State & Behavior
    zoomFocus: MapZoomFocus = MapZoomFocus.TRACK_AND_MARKERS,
    initialBounds: com.google.android.gms.maps.model.LatLngBounds? = null,
    userBearing: Float = 0f,
    userSpeed: Float = 0f,
    bSportType: BSportType = BSportType.UNKNOWN,
    currentLocationFlow: StateFlow<LatLng?>,
    boundsFocusTrigger: Long = 0L,
    
    // Scrutiny
    selectedDistance: Double? = null,
    activeScrubPath: List<PathPoint>? = null,
    activeScrubPoint: PathPoint? = null,

    // Visualization Context
    style: MapStyle = MapStyle(),
    darkTheme: Boolean? = null,
    mapTypeOverride: MapType? = null,
    baseSourceOverride: MapBaseSource? = null,

    // UI & Callbacks
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    onMapClick: ((LatLng) -> Unit)? = null,
    shouldTakeSnapshot: Boolean = false,
    onSnapshotReady: (Bitmap) -> Unit = {},
    onSnapshotError: (() -> Unit)? = null,
    savedCameraStateProvider: (() -> SavedMapCameraState?)? = null,
    onSaveCameraState: ((SavedMapCameraState) -> Unit)? = null,
    
    // Modular Data Layers (DSL)
    content: MapContentScope.() -> Unit
) {
    val context = LocalContext.current
    val isInspection = LocalInspectionMode.current
    if (isInspection) {
        Box(modifier = modifier.background(Color.LightGray), contentAlignment = Alignment.Center) {
            Text("Map Singleton (Renders on Device)")
        }
        return
    }
    val mapsReadinessState = rememberGoogleMapsReadinessState()
    if (mapsReadinessState != MapsReadinessState.READY) {
        if (mapsReadinessState == MapsReadinessState.WARMING_UP) {
            GoogleMapsWarmingUpPlaceholder(modifier = modifier)
        } else {
            LaunchedEffect(shouldTakeSnapshot) {
                if (shouldTakeSnapshot) {
                    onSnapshotError?.invoke()
                }
            }
            GoogleMapsUnavailablePlaceholder(modifier = modifier)
        }
        return
    }
    val currentLocation by currentLocationFlow.collectAsStateWithLifecycle()
    val primaryColor = MaterialTheme.colorScheme.primary

    // 1. Initial State & Controllers (REQ-STB-032 / ATT-9907: restore camera state across teardown)
    var isMapLoaded by remember { mutableStateOf(false) }
    val restoredCameraState = remember { savedCameraStateProvider?.invoke() }
    val hasRestoredCamera = restoredCameraState != null &&
        isPersistableCameraPosition(restoredCameraState.cameraPosition)
    val initialLocation = remember(context, restoredCameraState) {
        restoredCameraState?.cameraPosition?.target?.takeIf { hasRestoredCamera }
            ?: MapInitialLocationResolver.resolveInitialLocation(context, currentLocationFlow.value)
    }
    val initialCameraPosition = remember(context, initialBounds, restoredCameraState) {
        resolveInitialCameraPosition(
            zoomFocus = zoomFocus,
            initialBounds = initialBounds,
            initialLocation = initialLocation,
            currentLocation = currentLocationFlow.value,
            userBearing = userBearing,
            userSpeed = userSpeed,
            savedCameraState = restoredCameraState
        )
    }
    val cameraPositionState = rememberCameraPositionState {
        if (initialCameraPosition != null) {
            position = initialCameraPosition
        }
    }
    if (onSaveCameraState != null) {
        val latestSaveCallback by rememberUpdatedState(onSaveCameraState)
        val latestZoomFocus by rememberUpdatedState(zoomFocus)
        val latestLocation by rememberUpdatedState(currentLocation)
        val latestBearing by rememberUpdatedState(userBearing)
        val latestSpeed by rememberUpdatedState(userSpeed)
        DisposableEffect(cameraPositionState) {
            onDispose {
                val finalPos = cameraPositionState.position
                if (isPersistableCameraPosition(finalPos)) {
                    val isFollowMe = latestZoomFocus == MapZoomFocus.FOLLOW_ME
                    latestSaveCallback(
                        SavedMapCameraState(
                            cameraPosition = finalPos,
                            lastFollowMeLocation = if (isFollowMe) latestLocation else null,
                            lastFollowMeBearing = if (isFollowMe) latestBearing else null,
                            lastFollowMeSpeed = if (isFollowMe) latestSpeed else null
                        )
                    )
                }
            }
        }
    }

    // 2. Icon & Resource Cache
    var locationIcon by remember { mutableStateOf<BitmapDescriptor?>(null) }
    var directionIcons by remember { mutableStateOf<Triple<BitmapDescriptor?, BitmapDescriptor?, BitmapDescriptor?>>(Triple(null, null, null)) }
    var scrubIcons by remember { mutableStateOf<Pair<BitmapDescriptor?, BitmapDescriptor?>>(null to null) }

    LaunchedEffect(primaryColor, isMapLoaded) {
        locationIcon = bitmapDescriptorFromVectorInternal(context, R.drawable.ic_navigation_arrow, 42, primaryColor)
        directionIcons = Triple(
            bitmapDescriptorFromVectorInternal(context, R.drawable.ic_navigation_arrow, 12, primaryColor),
            bitmapDescriptorFromVectorInternal(context, R.drawable.ic_navigation_arrow, 16, primaryColor),
            bitmapDescriptorFromVectorInternal(context, R.drawable.ic_navigation_arrow, 22, primaryColor)
        )
    }

    LaunchedEffect(bSportType, isMapLoaded) {
        val iconRes = when (bSportType) {
            BSportType.RUN -> R.drawable.bsport_run
            BSportType.BIKE -> R.drawable.bsport_bike
            else -> R.drawable.ic_cross
        }
        scrubIcons = vectorToBitmap(context, iconRes, 32, false, primaryColor) to 
                     vectorToBitmap(context, iconRes, 32, true, primaryColor)
    }

    // 3. Behavioral Controllers
    // IMPORTANT: Removing zoom and content from remember key to preserve MapContentScopeImpl across 1-Hz live track updates (REQ-MAP-051.3)
    val scope = remember(zoomFocus, primaryColor, context, directionIcons, bSportType) {
        MapContentScopeImpl(zoomFocus, primaryColor, context, directionIcons, bSportType)
    }
    val contentRevision = scope.collect(content)

    // REQ-STB-027.1: Isolate high-frequency Follow-Me camera animations via derivedStateOf so
    // constant-zoom pan/bearing frames never trigger ATrainingTrackerMap recompositions.
    val currentZoom by remember(cameraPositionState) {
        derivedStateOf { quantizeMapZoomForLayers(cameraPositionState.position.zoom) }
    }
    MapBoundsController(
        tracks = scope.tracks,
        markers = scope.markers.toList(),
        segments = scope.segments,
        routes = scope.routes,
        zoomFocus = zoomFocus,
        initialBounds = initialBounds,
        currentLocation = currentLocation,
        cameraPositionState = cameraPositionState,
        isMapLoaded = isMapLoaded,
        context = context,
        boundsFocusTrigger = boundsFocusTrigger,
        initialLocation = initialLocation,
        skipInitialAutoFit = hasRestoredCamera
    )
    
    // 4. THE MAP
    val isDark = darkTheme ?: (MaterialTheme.colorScheme.surface.luminance() < 0.5f)
    val baseSourceFlow = remember(context) { OfflineMapPreferences.observeBaseSource(context) }
    val persistedBaseSource by baseSourceFlow.collectAsStateWithLifecycle()
    val effectiveBaseSource = baseSourceOverride ?: persistedBaseSource

    val renderThemeFlow = remember(context) { OfflineMapPreferences.observeRenderTheme(context) }
    val selectedRenderTheme by renderThemeFlow.collectAsStateWithLifecycle()
    val customThemeFileFlow = remember(context) { OfflineMapPreferences.observeCustomThemeFileName(context) }
    val customThemeFileName by customThemeFileFlow.collectAsStateWithLifecycle()

    // Referentially stable process-wide provider (REQ-MAP-051 / Gate 3 Watchpoint 6):
    // untouched when GOOGLE is active; shared singleton when OFFLINE_OSM is selected.
    val offlineProvider = remember(context, effectiveBaseSource) {
        if (effectiveBaseSource == MapBaseSource.OFFLINE_OSM) {
            OfflineMapTileProviderManager.getOrCreateProvider(context, isDark = isDark)
        } else {
            null
        }
    }
    // REQ-MAP-073.2: Reactively hot-swap Mapsforge XML render theme on Light <-> Dark toggle
    // or user theme change (O(1) no-op when unchanged, preserving 1-Hz tile cache warmth).
    LaunchedEffect(effectiveBaseSource, isDark, selectedRenderTheme, customThemeFileName) {
        if (effectiveBaseSource == MapBaseSource.OFFLINE_OSM) {
            withContext(Dispatchers.IO) {
                OfflineMapTileProviderManager.syncRenderTheme(context, isDark = isDark)
            }
        }
    }
    val emptyCountFlow = remember { MutableStateFlow(0) }
    val emptyRevisionFlow = remember { MutableStateFlow(0L) }
    val installedMapCount by (offlineProvider?.installedMapCountFlow ?: emptyCountFlow)
        .collectAsStateWithLifecycle()
    val providerRevision by (offlineProvider?.revisionFlow ?: emptyRevisionFlow)
        .collectAsStateWithLifecycle()
    val offlineOsmActive = isOfflineOsmActive(effectiveBaseSource, installedMapCount)

    val mapProperties = remember(
        effectiveBaseSource,
        installedMapCount,
        isDark,
        context,
        style.useMutedStyle,
        mapTypeOverride
    ) {
        resolveOfflineAwareMapProperties(
            baseSource = effectiveBaseSource,
            installedMapCount = installedMapCount,
            isDark = isDark,
            context = context,
            useMutedStyle = style.useMutedStyle,
            mapTypeOverride = mapTypeOverride
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalMapStyle provides style.copy(isDark = isDark)) {
        BoxWithConstraints(modifier = modifier) {
            // REQ-MAP-046 / Rule 33: Unified Viewport Anchor Authority
            // Forward lookahead is handled directly by followMeController via analytical target projection,
            // completely decoupling dynamic lookahead padding to eliminate competing layout recentering loops.
            // REQ-MAP-059.3: Forward static contentPadding (e.g. system navigation bar insets) to GoogleMap.
            val topPadding = 0.dp

            GoogleMap(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (isDark) TTColor.DarkMapCanvas else Color.White),
                cameraPositionState = cameraPositionState,
                googleMapOptionsFactory = { createInitialGoogleMapOptions(initialCameraPosition) },
                mapViewFactory = ::CleanupMapView,
                contentPadding = contentPadding,
                onMapClick = { latLng -> onMapClick?.invoke(latLng) },
                properties = mapProperties,
                uiSettings = MapUiSettings(zoomControlsEnabled = false, tiltGesturesEnabled = true),
                onMapLoaded = { isMapLoaded = true }
            ) {
                // REQ-MAP-071.4: On-device Mapsforge vector base tiles strictly beneath all overlays.
                if (offlineOsmActive && offlineProvider != null) {
                    val tileOverlayState = rememberTileOverlayState()
                    LaunchedEffect(providerRevision) {
                        if (providerRevision > 0L) {
                            tileOverlayState.clearTileCache()
                        }
                    }
                    TileOverlay(
                        tileProvider = offlineProvider,
                        state = tileOverlayState,
                        zIndex = OFFLINE_BASE_TILE_Z_INDEX
                    )
                }

                // ATT-440: Instant Zoom Fit. 
                // We use MapEffect to fit bounds as soon as the map object is available, 
                // without waiting for all tiles to render (onMapLoaded).
                // ATT-469: Added shouldTakeSnapshot to keys to trigger callback immediately.
                MapEffect(initialBounds, isMapLoaded, shouldTakeSnapshot) { map ->
                    if (zoomFocus == MapZoomFocus.EXPLICIT_BOUNDS && initialBounds != null && !isMapLoaded) {
                        val padding = (40 * context.resources.displayMetrics.density).toInt()
                        map.moveCamera(com.google.android.gms.maps.CameraUpdateFactory.newLatLngBounds(initialBounds, padding))
                    }
                    
                    if (shouldTakeSnapshot) {
                        map.snapshot { bitmap ->
                            if (bitmap != null) {
                                onSnapshotReady(bitmap)
                            } else {
                                onSnapshotError?.invoke()
                            }
                        }
                    }
                }

                // Resolve hysteresis-buffered viewport bounds whenever zoomed-in radar pass icons or
                // global polyline overlays (segments, routes, climbs) are present (REQ-RAD-006 / ATT-8735,
                // REQ-STB-027.1, REQ-STB-028.2), via derivedStateOf + plain ViewportBoundsHolder so Compose
                // only recomposes scope.Render when the buffered hysteresis viewport actually shifts.
                val hasRadarPassMarkers = scope.markers.any { it.radarPass != null }
                val hasCullableOverlays = scope.segments.isNotEmpty() ||
                    scope.routes.isNotEmpty() ||
                    scope.climbHighlights.isNotEmpty()
                val radarZoomBucket = resolveRadarPassZoomBucket(currentZoom)
                val needsViewportBounds = (hasRadarPassMarkers && radarZoomBucket != null) || hasCullableOverlays
                val viewportMarginFraction = if (hasCullableOverlays) {
                    OVERLAY_VIEWPORT_MARGIN_FRACTION
                } else {
                    RADAR_VIEWPORT_MARGIN_FRACTION
                }
                val viewportBoundsHolder = remember { ViewportBoundsHolder() }
                val visibleBounds by remember(
                    needsViewportBounds,
                    viewportMarginFraction,
                    isMapLoaded,
                    cameraPositionState
                ) {
                    derivedStateOf {
                        if (needsViewportBounds) {
                            // Read camera state inside derivedStateOf so Compose tracks pan/settle
                            // without recomposing GoogleMap content on every animation frame.
                            val cameraPos = cameraPositionState.position
                            val isMoving = cameraPositionState.isMoving
                            val currentVisible = if (cameraPos.zoom.isFinite() || isMoving) {
                                runCatching {
                                    cameraPositionState.projection?.visibleRegion?.latLngBounds?.toMapViewportBounds()
                                }.getOrNull()
                            } else {
                                null
                            }
                            val buffered = resolveBufferedViewportBounds(
                                previousBuffered = viewportBoundsHolder.bounds,
                                currentVisible = currentVisible,
                                marginFraction = viewportMarginFraction
                            )
                            viewportBoundsHolder.bounds = buffered
                            buffered
                        } else {
                            viewportBoundsHolder.bounds = null
                            null
                        }
                    }
                }

                // Render the DSL content with monotonic contentRevision so Compose Strong Skipping
                // always recomposes dynamic layer toggles and track updates at constant zoom (REQ-UI-2793)
                scope.Render(currentZoom, contentRevision, visibleBounds)

                // Render Shared Overlays (Scrubber, User Location)
                val scrubPath = activeScrubPath ?: emptyList()
                ScrubberController(selectedDistance, scrubPath, cameraPositionState, activeScrubPoint = activeScrubPoint)
                ScrubMarkerLayer(selectedDistance, scrubPath, scrubIcons.second, scrubIcons.first, activeScrubPoint = activeScrubPoint)

                val filteredBearing = followMeController(
                    zoomFocus = zoomFocus,
                    bearing = userBearing,
                    speed = userSpeed,
                    currentLocation = currentLocation,
                    cameraPositionState = cameraPositionState,
                    viewportHeightDp = maxHeight.value,
                    restoredCameraState = restoredCameraState
                )

                currentLocation?.let { loc ->
                    // REQ-STB-027.2: Mutate marker position in place across 1-Hz GPS ticks instead
                    // of recreating MarkerState (and native Google Maps Marker nodes) every second.
                    Marker(
                        state = rememberUpdatedMarkerState(position = loc),
                        icon = locationIcon,
                        rotation = if (zoomFocus == MapZoomFocus.FOLLOW_ME) filteredBearing else userBearing,
                        flat = true,
                        anchor = Offset(0.5f, 0.5f),
                        zIndex = style.userLocationZIndex
                    )
                }
            }

            // REQ-MAP-071.4 / Gate 3 Watchpoint 5: Compact ODbL attribution badge positioned at
            // BottomEnd respecting contentPadding so it clears both the Google watermark and bottom sheets.
            if (offlineOsmActive) {
                OfflineOsmAttributionBadge(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(contentPadding)
                        .padding(end = 8.dp, bottom = 8.dp)
                )
            }
        }
    }
}
