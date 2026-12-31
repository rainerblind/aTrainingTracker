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
import com.atrainingtracker.trainingtracker.ui.map.offline.MapBaseSource
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseTileOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmAttributionOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.isOfflineBaseOsmActive
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberResolvedOfflineRenderTheme
import com.atrainingtracker.trainingtracker.ui.map.offline.resolveOfflineBaseMapProperties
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
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlinx.coroutines.flow.StateFlow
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
 * segment base (`4f`), climb base (`4.5f`), routes/tracks (`>= 5f`), climb overlays (`28f`),
 * segment overlays (`30f`), markers (`50f`), and user location (`100f`) (`REQ-MAP-071.4`, `REQ-UI-319`).
 */
const val OFFLINE_BASE_TILE_Z_INDEX: Float =
    com.atrainingtracker.trainingtracker.ui.map.offline.OFFLINE_BASE_TILE_Z_INDEX
private const val OVERLAY_VIEWPORT_MARGIN_FRACTION: Double = 0.25
private const val RADAR_VIEWPORT_MARGIN_FRACTION: Double = 0.15
private const val ZOOM_QUANTIZE_STEPS: Float = 4f
private const val LUMINANCE_DARK_THRESHOLD: Float = 0.5f
private const val LOCATION_ARROW_SIZE_DP: Int = 42
private const val DIRECTION_ARROW_SMALL_DP: Int = 12
private const val DIRECTION_ARROW_MEDIUM_DP: Int = 16
private const val DIRECTION_ARROW_LARGE_DP: Int = 22
private const val SCRUB_ICON_SIZE_DP: Int = 32
private const val CENTER_ANCHOR: Float = 0.5f
private const val EXPLICIT_BOUNDS_PADDING_DP: Int = 40

/**
 * Returns `true` iff offline OpenStreetMap vector tile rendering is actively engaged
 * (`REQ-MAP-071.5`): [MapBaseSource.OFFLINE_OSM] is selected, at least one valid `.map` file is
 * installed, and [isTargetCovered] holds.
 */
fun isOfflineOsmActive(
    baseSource: MapBaseSource,
    installedMapCount: Int,
    isTargetCovered: Boolean = true
): Boolean = isOfflineBaseOsmActive(
    baseSource = baseSource,
    installedMapCount = installedMapCount,
    isTargetCovered = isTargetCovered
)

/**
 * Resolves [MapProperties] taking [MapBaseSource], installed offline `.map` availability, and
 * target coverage into account (`REQ-MAP-071.5`).
 *
 * - When [isOfflineOsmActive] is `true`: returns `MapProperties(mapType = MapType.NONE)` with null
 *   custom style so the Mapsforge `TileOverlay` renders cleanly underneath all map layers.
 * - Otherwise ([MapBaseSource.GOOGLE], zero `.map` files installed, or uncovered target): falls
 *   back cleanly to existing Google Maps resolution (`mapTypeOverride`, `useMutedStyle`, or
 *   `DarkMapStyle`), preserving `WorkoutBaseMapType` orthogonally.
 */
fun resolveOfflineAwareMapProperties(
    baseSource: MapBaseSource,
    installedMapCount: Int,
    isDark: Boolean,
    context: Context,
    useMutedStyle: Boolean = false,
    mapTypeOverride: MapType? = null,
    isTargetCovered: Boolean = true
): MapProperties = resolveOfflineBaseMapProperties(
    baseSource = baseSource,
    installedMapCount = installedMapCount,
    isDark = isDark,
    context = context,
    isTargetCovered = isTargetCovered,
    isMyLocationEnabled = false,
    useMutedStyle = useMutedStyle,
    mapTypeOverride = mapTypeOverride
)

/**
 * Resolved target geometry and initial camera seed handed from [ATrainingTrackerMap] into
 * [rememberOfflineBaseMapState] for offline `.map` coverage evaluation (`REQ-MAP-071.5`).
 */
internal data class MapCoverageTarget(
    val targetPoints: List<LatLng>,
    val targetBounds: com.google.android.gms.maps.model.LatLngBounds?,
    val initialUnfittedCameraTarget: LatLng?
)

/**
 * Selects the authoritative offline-coverage target for [ATrainingTrackerMap] based on [zoomFocus]
 * (`REQ-MAP-071.5`):
 * - `EXPLICIT_BOUNDS` with valid [initialBounds]: uses [initialBounds] alone so global background
 *   layers on general maps never mask an out-of-coverage focused item.
 * - Other entity-focused modes (`FIT_PRIMARY`, `TRACK_AND_MARKERS`, or `EXPLICIT_BOUNDS` without
 *   bounds): uses [scopePoints] + [initialBounds] while preserving [initialCameraTarget] as the
 *   un-fitted seed guard until auto-fit completes.
 * - Camera/location-driven modes (`FOLLOW_ME`, `LOCAL_SEGMENTS`, `LOCAL_ROUTES`, `NONE`): uses
 *   `currentLocation ?: initialLocation` so distant library segments/routes never suppress Google
 *   Maps fallback when riding or panning outside installed `.map` regions.
 */
internal fun resolveMapCoverageTarget(
    zoomFocus: MapZoomFocus,
    initialBounds: com.google.android.gms.maps.model.LatLngBounds?,
    scopePoints: List<LatLng>,
    currentLocation: LatLng?,
    initialLocation: LatLng?,
    initialCameraTarget: LatLng?
): MapCoverageTarget {
    val validInitialBounds = validateBounds(initialBounds)
    val isEntityFocusedMode = zoomFocus == MapZoomFocus.EXPLICIT_BOUNDS ||
        zoomFocus == MapZoomFocus.FIT_PRIMARY ||
        zoomFocus == MapZoomFocus.TRACK_AND_MARKERS
    return when {
        zoomFocus == MapZoomFocus.EXPLICIT_BOUNDS && validInitialBounds != null ->
            MapCoverageTarget(
                targetPoints = emptyList(),
                targetBounds = validInitialBounds,
                initialUnfittedCameraTarget = initialCameraTarget
            )
        isEntityFocusedMode ->
            MapCoverageTarget(
                targetPoints = scopePoints,
                targetBounds = validInitialBounds,
                initialUnfittedCameraTarget = initialCameraTarget
            )
        else ->
            MapCoverageTarget(
                targetPoints = listOfNotNull(currentLocation ?: initialLocation),
                targetBounds = validInitialBounds,
                initialUnfittedCameraTarget = null
            )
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
    return floor(zoom * ZOOM_QUANTIZE_STEPS) / ZOOM_QUANTIZE_STEPS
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
    sportTypeId: Long? = null,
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
    renderThemeOverride: OfflineMapRenderTheme? = null,
    themeReSyncTrigger: Int = 0,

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
    val mapsReadinessState = if (isInspection) null else rememberGoogleMapsReadinessState()
    if (isInspection || mapsReadinessState != MapsReadinessState.READY) {
        MapUnavailablePlaceholder(isInspection, mapsReadinessState, shouldTakeSnapshot, onSnapshotError, modifier)
        return
    }
    val currentLocation by currentLocationFlow.collectAsStateWithLifecycle()
    val primaryColor = MaterialTheme.colorScheme.primary
    var isMapLoaded by remember { mutableStateOf(false) }
    val cameraSetup = rememberMapCameraSetup(
        context, zoomFocus, initialBounds, currentLocation,
        userBearing, userSpeed, savedCameraStateProvider
    )
    MapCameraSaveEffect(
        cameraSetup.cameraPositionState, zoomFocus, currentLocation, userBearing, userSpeed, onSaveCameraState
    )
    val icons = rememberMapIconBundle(context, primaryColor, bSportType, isMapLoaded)
    val scope = remember(zoomFocus, primaryColor, context, icons.directionIcons, bSportType) {
        MapContentScopeImpl(zoomFocus, primaryColor, context, icons.directionIcons, bSportType)
    }
    val contentRevision = scope.collect(content)
    val currentZoom by remember(cameraSetup.cameraPositionState) {
        derivedStateOf { quantizeMapZoomForLayers(cameraSetup.cameraPositionState.position.zoom) }
    }
    MapBoundsController(
        tracks = scope.tracks, markers = scope.markers.toList(), segments = scope.segments,
        routes = scope.routes, zoomFocus = zoomFocus, initialBounds = initialBounds,
        currentLocation = currentLocation, cameraPositionState = cameraSetup.cameraPositionState,
        isMapLoaded = isMapLoaded, context = context, boundsFocusTrigger = boundsFocusTrigger,
        initialLocation = cameraSetup.initialLocation, skipInitialAutoFit = cameraSetup.hasRestoredCamera
    )
    val isDark = darkTheme ?: (MaterialTheme.colorScheme.surface.luminance() < LUMINANCE_DARK_THRESHOLD)
    val offlineBaseMapState = rememberMapOfflineBaseState(
        isDark, zoomFocus, initialBounds, scope, currentLocation, cameraSetup,
        sportTypeId, bSportType, style.useMutedStyle, mapTypeOverride,
        baseSourceOverride, renderThemeOverride, themeReSyncTrigger
    )
    val renderState = MapCanvasRenderState(
        isDark, style, zoomFocus, initialBounds, cameraSetup.initialCameraPosition,
        cameraSetup.restoredCameraState, cameraSetup.cameraPositionState, isMapLoaded,
        { isMapLoaded = true }, currentZoom, contentRevision, scope, icons, currentLocation,
        userBearing, userSpeed, selectedDistance, activeScrubPath, activeScrubPoint,
        offlineBaseMapState, shouldTakeSnapshot, onSnapshotReady, onSnapshotError, onMapClick
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalMapStyle provides style.copy(isDark = isDark)) {
        ATrainingTrackerMapCanvas(renderState, contentPadding, modifier)
    }
}

@Composable
private fun rememberMapOfflineBaseState(
    isDark: Boolean,
    zoomFocus: MapZoomFocus,
    initialBounds: com.google.android.gms.maps.model.LatLngBounds?,
    scope: MapContentScopeImpl,
    currentLocation: LatLng?,
    cameraSetup: MapCameraSetup,
    sportTypeId: Long?,
    bSportType: BSportType,
    useMutedStyle: Boolean,
    mapTypeOverride: MapType?,
    baseSourceOverride: MapBaseSource?,
    renderThemeOverride: OfflineMapRenderTheme?,
    themeReSyncTrigger: Int
): com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseMapState {
    val resolvedTheme = rememberResolvedOfflineRenderTheme(
        sportTypeId, bSportType, useMutedStyle, renderThemeOverride
    )
    val isEntityFocusedMode = zoomFocus == MapZoomFocus.EXPLICIT_BOUNDS ||
        zoomFocus == MapZoomFocus.FIT_PRIMARY ||
        zoomFocus == MapZoomFocus.TRACK_AND_MARKERS
    val useExplicitBoundsOnly = zoomFocus == MapZoomFocus.EXPLICIT_BOUNDS && validateBounds(initialBounds) != null
    val scopePoints = if (isEntityFocusedMode && !useExplicitBoundsOnly) {
        scope.extractCoverageTargetPoints()
    } else {
        emptyList()
    }
    val coverageTarget = resolveMapCoverageTarget(
        zoomFocus, initialBounds, scopePoints, currentLocation,
        cameraSetup.initialLocation, cameraSetup.initialCameraPosition?.target
    )
    return rememberOfflineBaseMapState(
        isDark = isDark, targetPoints = coverageTarget.targetPoints,
        targetBounds = coverageTarget.targetBounds, cameraPositionState = cameraSetup.cameraPositionState,
        checkTargetCoverage = true, coveredWhenNoTargetGeometry = false,
        useMutedStyle = useMutedStyle, mapTypeOverride = mapTypeOverride,
        baseSourceOverride = baseSourceOverride, renderThemeOverride = resolvedTheme,
        isThemePending = (resolvedTheme == null && !useMutedStyle),
        themeReSyncTrigger = themeReSyncTrigger,
        initialUnfittedCameraTarget = coverageTarget.initialUnfittedCameraTarget,
        preferCameraWhenPannedAway = true
    )
}

private data class MapCameraSetup(
    val restoredCameraState: SavedMapCameraState?,
    val hasRestoredCamera: Boolean,
    val initialLocation: LatLng?,
    val initialCameraPosition: com.google.android.gms.maps.model.CameraPosition?,
    val cameraPositionState: com.google.maps.android.compose.CameraPositionState
)

@Composable
private fun rememberMapCameraSetup(
    context: Context,
    zoomFocus: MapZoomFocus,
    initialBounds: com.google.android.gms.maps.model.LatLngBounds?,
    initialCurrentLocation: LatLng?,
    userBearing: Float,
    userSpeed: Float,
    savedCameraStateProvider: (() -> SavedMapCameraState?)?
): MapCameraSetup {
    val restoredCameraState = remember { savedCameraStateProvider?.invoke() }
    val hasRestoredCamera = restoredCameraState != null &&
        isPersistableCameraPosition(restoredCameraState.cameraPosition)
    val initialLocation = remember(context, restoredCameraState) {
        restoredCameraState?.cameraPosition?.target?.takeIf { hasRestoredCamera }
            ?: MapInitialLocationResolver.resolveInitialLocation(context, initialCurrentLocation)
    }
    val initialCameraPosition = remember(context, initialBounds, restoredCameraState) {
        resolveInitialCameraPosition(
            zoomFocus, initialBounds, initialLocation, initialCurrentLocation,
            userBearing, userSpeed, savedCameraState = restoredCameraState
        )
    }
    val cameraPositionState = rememberCameraPositionState {
        if (initialCameraPosition != null) position = initialCameraPosition
    }
    return MapCameraSetup(
        restoredCameraState, hasRestoredCamera, initialLocation, initialCameraPosition, cameraPositionState
    )
}

private data class MapIconBundle(
    val locationIcon: BitmapDescriptor?,
    val directionIcons: Triple<BitmapDescriptor?, BitmapDescriptor?, BitmapDescriptor?>,
    val scrubIcons: Pair<BitmapDescriptor?, BitmapDescriptor?>
)

private data class MapCanvasRenderState(
    val isDark: Boolean,
    val style: MapStyle,
    val zoomFocus: MapZoomFocus,
    val initialBounds: com.google.android.gms.maps.model.LatLngBounds?,
    val initialCameraPosition: com.google.android.gms.maps.model.CameraPosition?,
    val restoredCameraState: SavedMapCameraState?,
    val cameraPositionState: com.google.maps.android.compose.CameraPositionState,
    val isMapLoaded: Boolean,
    val onMapLoaded: () -> Unit,
    val currentZoom: Float,
    val contentRevision: Long,
    val scope: MapContentScopeImpl,
    val icons: MapIconBundle,
    val currentLocation: LatLng?,
    val userBearing: Float,
    val userSpeed: Float,
    val selectedDistance: Double?,
    val activeScrubPath: List<PathPoint>?,
    val activeScrubPoint: PathPoint?,
    val offlineBaseMapState: com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseMapState,
    val shouldTakeSnapshot: Boolean,
    val onSnapshotReady: (Bitmap) -> Unit,
    val onSnapshotError: (() -> Unit)?,
    val onMapClick: ((LatLng) -> Unit)?
)

@Composable
private fun MapUnavailablePlaceholder(
    isInspection: Boolean,
    mapsReadinessState: MapsReadinessState?,
    shouldTakeSnapshot: Boolean,
    onSnapshotError: (() -> Unit)?,
    modifier: Modifier
) {
    when {
        isInspection -> {
            Box(modifier = modifier.background(Color.LightGray), contentAlignment = Alignment.Center) {
                Text("Map Singleton (Renders on Device)")
            }
        }
        mapsReadinessState == MapsReadinessState.WARMING_UP -> {
            GoogleMapsWarmingUpPlaceholder(modifier = modifier)
        }
        else -> {
            LaunchedEffect(shouldTakeSnapshot) {
                if (shouldTakeSnapshot) onSnapshotError?.invoke()
            }
            GoogleMapsUnavailablePlaceholder(modifier = modifier)
        }
    }
}

@Composable
private fun MapCameraSaveEffect(
    cameraPositionState: com.google.maps.android.compose.CameraPositionState,
    zoomFocus: MapZoomFocus,
    currentLocation: LatLng?,
    userBearing: Float,
    userSpeed: Float,
    onSaveCameraState: ((SavedMapCameraState) -> Unit)?
) {
    if (onSaveCameraState == null) return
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

@Composable
private fun rememberMapIconBundle(
    context: Context,
    primaryColor: Color,
    bSportType: BSportType,
    isMapLoaded: Boolean
): MapIconBundle {
    var locationIcon by remember { mutableStateOf<BitmapDescriptor?>(null) }
    var directionIcons by remember {
        mutableStateOf<Triple<BitmapDescriptor?, BitmapDescriptor?, BitmapDescriptor?>>(Triple(null, null, null))
    }
    var scrubIcons by remember { mutableStateOf<Pair<BitmapDescriptor?, BitmapDescriptor?>>(null to null) }

    LaunchedEffect(primaryColor, isMapLoaded) {
        locationIcon = bitmapDescriptorFromVectorInternal(
            context, R.drawable.ic_navigation_arrow, LOCATION_ARROW_SIZE_DP, primaryColor
        )
        directionIcons = Triple(
            bitmapDescriptorFromVectorInternal(
                context, R.drawable.ic_navigation_arrow, DIRECTION_ARROW_SMALL_DP, primaryColor
            ),
            bitmapDescriptorFromVectorInternal(
                context, R.drawable.ic_navigation_arrow, DIRECTION_ARROW_MEDIUM_DP, primaryColor
            ),
            bitmapDescriptorFromVectorInternal(
                context, R.drawable.ic_navigation_arrow, DIRECTION_ARROW_LARGE_DP, primaryColor
            )
        )
    }
    LaunchedEffect(bSportType, isMapLoaded) {
        val iconRes = when (bSportType) {
            BSportType.RUN -> R.drawable.bsport_run
            BSportType.BIKE -> R.drawable.bsport_bike
            else -> R.drawable.ic_cross
        }
        scrubIcons = vectorToBitmap(context, iconRes, SCRUB_ICON_SIZE_DP, false, primaryColor) to
            vectorToBitmap(context, iconRes, SCRUB_ICON_SIZE_DP, true, primaryColor)
    }
    return MapIconBundle(locationIcon, directionIcons, scrubIcons)
}

@Composable
private fun rememberBufferedMapViewportBounds(
    scope: MapContentScopeImpl,
    currentZoom: Float,
    isMapLoaded: Boolean,
    cameraPositionState: com.google.maps.android.compose.CameraPositionState
): MapViewportBounds? {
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
    val visibleBounds by remember(needsViewportBounds, viewportMarginFraction, isMapLoaded, cameraPositionState) {
        derivedStateOf {
            if (needsViewportBounds) {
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
                    viewportBoundsHolder.bounds, currentVisible, viewportMarginFraction
                )
                viewportBoundsHolder.bounds = buffered
                buffered
            } else {
                viewportBoundsHolder.bounds = null
                null
            }
        }
    }
    return visibleBounds
}

@OptIn(MapsComposeExperimentalApi::class)
@Composable
private fun ATrainingTrackerMapCanvas(
    state: MapCanvasRenderState,
    contentPadding: PaddingValues,
    modifier: Modifier
) {
    val context = LocalContext.current
    BoxWithConstraints(modifier = modifier) {
        GoogleMap(
            modifier = Modifier.fillMaxSize().background(if (state.isDark) TTColor.DarkMapCanvas else Color.White),
            cameraPositionState = state.cameraPositionState,
            googleMapOptionsFactory = { createInitialGoogleMapOptions(state.initialCameraPosition) },
            mapViewFactory = ::CleanupMapView,
            contentPadding = contentPadding,
            onMapClick = { latLng -> state.onMapClick?.invoke(latLng) },
            properties = state.offlineBaseMapState.mapProperties,
            uiSettings = MapUiSettings(zoomControlsEnabled = false, tiltGesturesEnabled = true),
            onMapLoaded = state.onMapLoaded
        ) {
            OfflineBaseTileOverlay(state.offlineBaseMapState)
            MapSnapshotAndBoundsEffect(context, state)
            val visibleBounds = rememberBufferedMapViewportBounds(
                state.scope, state.currentZoom, state.isMapLoaded, state.cameraPositionState
            )
            state.scope.Render(state.currentZoom, state.contentRevision, visibleBounds)
            val scrubPath = state.activeScrubPath ?: emptyList()
            ScrubberController(
                state.selectedDistance, scrubPath, state.cameraPositionState, activeScrubPoint = state.activeScrubPoint
            )
            ScrubMarkerLayer(
                state.selectedDistance, scrubPath, state.icons.scrubIcons.second,
                state.icons.scrubIcons.first, activeScrubPoint = state.activeScrubPoint
            )
            val filteredBearing = followMeController(
                zoomFocus = state.zoomFocus, bearing = state.userBearing, speed = state.userSpeed,
                currentLocation = state.currentLocation, cameraPositionState = state.cameraPositionState,
                viewportHeightDp = maxHeight.value, restoredCameraState = state.restoredCameraState
            )
            state.currentLocation?.let { loc ->
                Marker(
                    state = rememberUpdatedMarkerState(position = loc),
                    icon = state.icons.locationIcon,
                    rotation = if (state.zoomFocus == MapZoomFocus.FOLLOW_ME) filteredBearing else state.userBearing,
                    flat = true,
                    anchor = Offset(CENTER_ANCHOR, CENTER_ANCHOR),
                    zIndex = state.style.userLocationZIndex
                )
            }
        }
        OfflineOsmAttributionOverlay(state = state.offlineBaseMapState, contentPadding = contentPadding)
    }
}

internal fun tryMoveExplicitBoundsOnMap(
    bounds: com.google.android.gms.maps.model.LatLngBounds?,
    paddingPx: Int,
    moveCamera: (com.google.android.gms.maps.model.LatLngBounds, Int) -> Unit
): Boolean {
    val validBounds = validateBounds(bounds) ?: return false
    return try {
        moveCamera(validBounds, paddingPx.coerceAtLeast(0))
        true
    } catch (_: IllegalStateException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}

@OptIn(MapsComposeExperimentalApi::class)
@Composable
@com.google.maps.android.compose.GoogleMapComposable
private fun MapSnapshotAndBoundsEffect(
    context: Context,
    state: MapCanvasRenderState
) {
    MapEffect(state.initialBounds, state.isMapLoaded, state.shouldTakeSnapshot) { map ->
        if (state.zoomFocus == MapZoomFocus.EXPLICIT_BOUNDS &&
            state.initialBounds != null &&
            !state.isMapLoaded
        ) {
            val padding = (EXPLICIT_BOUNDS_PADDING_DP * context.resources.displayMetrics.density).toInt()
            tryMoveExplicitBoundsOnMap(state.initialBounds, padding) { validBounds, safePadding ->
                val update = com.google.android.gms.maps.CameraUpdateFactory
                    .newLatLngBounds(validBounds, safePadding)
                map.moveCamera(update)
            }
        }
        if (state.shouldTakeSnapshot) {
            map.snapshot { bitmap ->
                if (bitmap != null) state.onSnapshotReady(bitmap) else state.onSnapshotError?.invoke()
            }
        }
    }
}
