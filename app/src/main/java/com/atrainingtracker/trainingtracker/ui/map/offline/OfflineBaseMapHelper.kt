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

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.content.Context
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.trainingtracker.elevation.OfflineDemStorage
import com.atrainingtracker.trainingtracker.ui.map.DarkMapStyle
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMapComposable
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.TileOverlay
import com.google.maps.android.compose.rememberTileOverlayState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Z-index for the Mapsforge offline base-map `TileOverlay`, strictly beneath all heatmaps (`0f`),
 * tracks (`>= 1f`), climbs (`28f`), segments (`30f`), markers (`50f`), and user location (`100f`)
 * (`REQ-MAP-071.4`, `REQ-MAP-071.6`).
 */
const val OFFLINE_BASE_TILE_Z_INDEX: Float = -100f

private const val MAX_TARGET_SAMPLE_POINTS = 32
private const val NULL_ISLAND_EPSILON = 1e-5

/**
 * Resolved offline base-map state shared across `ATrainingTrackerMap` and secondary interactive
 * `GoogleMap` surfaces (`EditKnownLocationDialog`, `ManualClusterScreen`, `LapEditBottomSheet`)
 * (`REQ-MAP-071.4`, `REQ-MAP-071.6`).
 */
@Stable
data class OfflineBaseMapState(
    val effectiveBaseSource: MapBaseSource,
    val installedMapCount: Int,
    val isTargetCovered: Boolean,
    val offlineOsmActive: Boolean,
    val mapProperties: MapProperties,
    val offlineProvider: MapsforgeOfflineTileProvider?,
    val providerRevision: Long,
    val isThemeReady: Boolean = true
)

/**
 * Returns `true` iff offline OpenStreetMap vector tile rendering is actively engaged
 * (`REQ-MAP-071.4`, `REQ-MAP-071.6`): [MapBaseSource.OFFLINE_OSM] is selected, at least one valid
 * `.map` file is installed, and [isTargetCovered] holds.
 */
fun isOfflineBaseOsmActive(
    baseSource: MapBaseSource,
    installedMapCount: Int,
    isTargetCovered: Boolean = true
): Boolean = baseSource == MapBaseSource.OFFLINE_OSM && installedMapCount > 0 && isTargetCovered

/**
 * Precomputed static target-geometry coverage summary for `O(K)` zero-allocation dynamic camera
 * coverage checks during pan/zoom (`REQ-MAP-071.5`, `REQ-MAP-071.6`, `REQ-STB-027.1`).
 */
internal data class PrecomputedTargetCoverage(
    val hasValidGeometry: Boolean,
    val isGeometryCovered: Boolean,
    val geometryEnvelope: OfflineMapBounds?
)

/**
 * Policy governing how dynamic camera coordinates interact with precomputed target geometry during
 * offline `.map` coverage evaluation (`REQ-MAP-071.5`, `REQ-MAP-071.6`).
 */
internal data class OfflineCameraCoveragePolicy(
    val initialUnfittedCameraTarget: LatLng? = null,
    val preferCameraWhenPannedAway: Boolean = false,
    val coveredWhenNoTargetGeometry: Boolean = false
)

/**
 * Evaluates whether [targetPoints] and/or [targetBounds] overlap any installed offline `.map`
 * bounding box in [installedBounds], ignoring invalid or Null-Island `(0.0, 0.0)` coordinates
 * (`REQ-MAP-071.5`, `REQ-MAP-071.6`).
 *
 * When [installedBounds] is empty (e.g. a mock engine or `.map` without parsed header bounds),
 * optionally queries [fallbackSupportCheck] for valid target coordinates before falling back cleanly
 * to `false` (Google Maps).
 */
fun isOfflineBaseTargetCovered(
    installedBounds: List<OfflineMapBounds>,
    targetPoints: List<LatLng> = emptyList(),
    targetBounds: LatLngBounds? = null,
    coveredWhenNoTargetGeometry: Boolean = true,
    fallbackSupportCheck: ((lat: Double, lon: Double) -> Boolean)? = null
): Boolean {
    val validPoints = extractValidTargetPoints(targetPoints)
    val validBounds = extractValidTargetBounds(targetBounds)
    return if (validPoints.isEmpty() && validBounds == null) {
        coveredWhenNoTargetGeometry
    } else {
        evaluateExtractedCoverage(installedBounds, validPoints, validBounds, fallbackSupportCheck)
    }
}

/**
 * Precomputes static target-geometry coverage and its WGS84 bounding envelope once per geometry
 * update so per-frame camera pan/zoom checks avoid list allocations and polyline scans.
 */
internal fun precomputeTargetCoverage(
    installedBounds: List<OfflineMapBounds>,
    targetPoints: List<LatLng> = emptyList(),
    targetBounds: LatLngBounds? = null,
    fallbackSupportCheck: ((lat: Double, lon: Double) -> Boolean)? = null
): PrecomputedTargetCoverage {
    val validPoints = extractValidTargetPoints(targetPoints)
    val validBounds = extractValidTargetBounds(targetBounds)
    if (validPoints.isEmpty() && validBounds == null) {
        return PrecomputedTargetCoverage(
            hasValidGeometry = false,
            isGeometryCovered = false,
            geometryEnvelope = null
        )
    }
    val covered = evaluateExtractedCoverage(installedBounds, validPoints, validBounds, fallbackSupportCheck)
    return PrecomputedTargetCoverage(
        hasValidGeometry = true,
        isGeometryCovered = covered,
        geometryEnvelope = computeGeometryEnvelope(validPoints, validBounds)
    )
}

/**
 * Evaluates a single coordinate against [installedBounds] (or [fallbackSupportCheck] when header
 * bounds are unavailable). Returns `null` for invalid or Null-Island `(0.0, 0.0)` coordinates.
 */
internal fun evaluateSingleCoordinateCoverage(
    lat: Double,
    lon: Double,
    installedBounds: List<OfflineMapBounds>,
    fallbackSupportCheck: ((lat: Double, lon: Double) -> Boolean)? = null
): Boolean? {
    if (!OfflineRouteGeoPoint(lat, lon).isValid()) return null
    return when {
        installedBounds.isNotEmpty() -> installedBounds.any { box -> box.contains(lat, lon) }
        fallbackSupportCheck != null -> fallbackSupportCheck(lat, lon)
        else -> false
    }
}

/**
 * Combines [precomputed] static geometry coverage with the live [cameraTarget] in `O(K)` with zero
 * allocations (`REQ-MAP-071.5`, `REQ-MAP-071.6`).
 */
internal fun resolveDynamicOfflineCoverage(
    precomputed: PrecomputedTargetCoverage,
    cameraTarget: LatLng?,
    installedBounds: List<OfflineMapBounds>,
    policy: OfflineCameraCoveragePolicy = OfflineCameraCoveragePolicy(),
    fallbackSupportCheck: ((lat: Double, lon: Double) -> Boolean)? = null
): Boolean {
    val validCamTarget = cameraTarget?.takeIf {
        OfflineRouteGeoPoint(it.latitude, it.longitude).isValid()
    }
    return if (!precomputed.hasValidGeometry) {
        if (validCamTarget != null) {
            evaluateSingleCoordinateCoverage(
                validCamTarget.latitude, validCamTarget.longitude, installedBounds, fallbackSupportCheck
            ) ?: policy.coveredWhenNoTargetGeometry
        } else {
            policy.coveredWhenNoTargetGeometry
        }
    } else {
        resolveGeometryWithCameraCoverage(precomputed, validCamTarget, installedBounds, policy, fallbackSupportCheck)
    }
}

private fun resolveGeometryWithCameraCoverage(
    precomputed: PrecomputedTargetCoverage,
    validCamTarget: LatLng?,
    installedBounds: List<OfflineMapBounds>,
    policy: OfflineCameraCoveragePolicy,
    fallbackSupportCheck: ((lat: Double, lon: Double) -> Boolean)?
): Boolean {
    val seedTarget = policy.initialUnfittedCameraTarget
    val isUnfittedSeedCamera = validCamTarget != null && seedTarget != null &&
        validCamTarget.latitude == seedTarget.latitude &&
        validCamTarget.longitude == seedTarget.longitude
    return when {
        validCamTarget == null || isUnfittedSeedCamera -> precomputed.isGeometryCovered
        !policy.preferCameraWhenPannedAway ->
            precomputed.isGeometryCovered || evaluateSingleCoordinateCoverage(
                validCamTarget.latitude, validCamTarget.longitude, installedBounds, fallbackSupportCheck
            ) == true
        else -> {
            val envelope = precomputed.geometryEnvelope
            if (envelope != null && !envelope.contains(validCamTarget.latitude, validCamTarget.longitude)) {
                evaluateSingleCoordinateCoverage(
                    validCamTarget.latitude, validCamTarget.longitude, installedBounds, fallbackSupportCheck
                ) ?: precomputed.isGeometryCovered
            } else {
                precomputed.isGeometryCovered
            }
        }
    }
}

private fun evaluateExtractedCoverage(
    installedBounds: List<OfflineMapBounds>,
    validPoints: List<OfflineRouteGeoPoint>,
    validBounds: OfflineMapBounds?,
    fallbackSupportCheck: ((lat: Double, lon: Double) -> Boolean)?
): Boolean = when {
    installedBounds.isNotEmpty() ->
        (validBounds != null && installedBounds.any { it.intersects(validBounds) }) ||
            validPoints.any { pt -> installedBounds.any { box -> box.contains(pt.lat, pt.lon) } }
    fallbackSupportCheck != null ->
        checkFallbackSupport(validPoints, validBounds, fallbackSupportCheck)
    else -> false
}

private fun computeGeometryEnvelope(
    validPoints: List<OfflineRouteGeoPoint>,
    validBounds: OfflineMapBounds?
): OfflineMapBounds? {
    var minLat = validBounds?.minLat ?: Double.POSITIVE_INFINITY
    var maxLat = validBounds?.maxLat ?: Double.NEGATIVE_INFINITY
    var minLon = validBounds?.minLon ?: Double.POSITIVE_INFINITY
    var maxLon = validBounds?.maxLon ?: Double.NEGATIVE_INFINITY
    for (pt in validPoints) {
        if (pt.lat < minLat) minLat = pt.lat
        if (pt.lat > maxLat) maxLat = pt.lat
        if (pt.lon < minLon) minLon = pt.lon
        if (pt.lon > maxLon) maxLon = pt.lon
    }
    val latFinite = minLat.isFinite() && maxLat.isFinite()
    val lonFinite = minLon.isFinite() && maxLon.isFinite()
    return if (latFinite && lonFinite) {
        OfflineMapBounds(minLat = minLat, minLon = minLon, maxLat = maxLat, maxLon = maxLon)
    } else {
        null
    }
}

private fun checkFallbackSupport(
    validPoints: List<OfflineRouteGeoPoint>,
    validBounds: OfflineMapBounds?,
    fallbackSupportCheck: (lat: Double, lon: Double) -> Boolean
): Boolean = when {
    validPoints.isNotEmpty() -> validPoints.any { pt -> fallbackSupportCheck(pt.lat, pt.lon) }
    validBounds != null -> fallbackSupportCheck(
        (validBounds.minLat + validBounds.maxLat) / 2.0,
        (validBounds.minLon + validBounds.maxLon) / 2.0
    )
    else -> false
}

private fun extractValidTargetPoints(targetPoints: List<LatLng>): List<OfflineRouteGeoPoint> {
    val valid = targetPoints
        .asSequence()
        .map { OfflineRouteGeoPoint(it.latitude, it.longitude) }
        .filter { it.isValid() }
        .toList()
    return if (valid.size <= MAX_TARGET_SAMPLE_POINTS) {
        valid
    } else {
        OfflineRouteCoverageChecker.sampleRoutePoints(
            points = valid,
            maxSamples = MAX_TARGET_SAMPLE_POINTS
        )
    }
}

private fun extractValidTargetBounds(targetBounds: LatLngBounds?): OfflineMapBounds? {
    val bounds = targetBounds ?: return null
    val sw = bounds.southwest
    val ne = bounds.northeast
    val isNullIsland = abs(sw.latitude) < NULL_ISLAND_EPSILON &&
        abs(sw.longitude) < NULL_ISLAND_EPSILON &&
        abs(ne.latitude) < NULL_ISLAND_EPSILON &&
        abs(ne.longitude) < NULL_ISLAND_EPSILON
    return if (isNullIsland) {
        null
    } else {
        OfflineMapBounds(
            minLat = sw.latitude,
            minLon = sw.longitude,
            maxLat = ne.latitude,
            maxLon = ne.longitude
        ).takeIf { it.isValid() }
    }
}

/**
 * Resolves [MapProperties] taking [MapBaseSource], installed `.map` count, and [isTargetCovered]
 * into account (`REQ-MAP-071.4`, `REQ-MAP-071.6`).
 *
 * Preserves [isMyLocationEnabled] in both offline (`MapType.NONE`) and Google Maps modes.
 */
fun resolveOfflineBaseMapProperties(
    baseSource: MapBaseSource,
    installedMapCount: Int,
    isDark: Boolean,
    context: Context,
    isTargetCovered: Boolean = true,
    isMyLocationEnabled: Boolean = false,
    useMutedStyle: Boolean = false,
    mapTypeOverride: MapType? = null
): MapProperties {
    if (isOfflineBaseOsmActive(baseSource, installedMapCount, isTargetCovered)) {
        return MapProperties(
            mapType = MapType.NONE,
            mapStyleOptions = null,
            isMyLocationEnabled = isMyLocationEnabled
        )
    }
    return if (mapTypeOverride != null) {
        DarkMapStyle.resolveExplicitMapProperties(
            mapType = mapTypeOverride,
            isDark = isDark,
            context = context,
            isMyLocationEnabled = isMyLocationEnabled
        )
    } else if (useMutedStyle) {
        DarkMapStyle.resolveHeatmapMapProperties(
            isDark = isDark,
            context = context,
            isMyLocationEnabled = isMyLocationEnabled
        )
    } else {
        DarkMapStyle.resolveMapProperties(
            isDark = isDark,
            context = context,
            isMyLocationEnabled = isMyLocationEnabled
        )
    }
}

/**
 * Observes `OfflineMapPreferences`, obtains the process-shared [MapsforgeOfflineTileProvider],
 * hot-swaps Mapsforge XML render themes on [isDark] or theme preference changes, evaluates
 * optional target coverage, and resolves [OfflineBaseMapState] (`REQ-MAP-071.4`, `REQ-MAP-071.6`).
 */
@Composable
fun rememberOfflineBaseMapState(
    isDark: Boolean,
    targetPoints: List<LatLng> = emptyList(),
    targetBounds: LatLngBounds? = null,
    cameraPositionState: CameraPositionState? = null,
    checkTargetCoverage: Boolean = true,
    coveredWhenNoTargetGeometry: Boolean = !checkTargetCoverage,
    isMyLocationEnabled: Boolean = false,
    useMutedStyle: Boolean = false,
    mapTypeOverride: MapType? = null,
    baseSourceOverride: MapBaseSource? = null,
    renderThemeOverride: OfflineMapRenderTheme? = null,
    isThemePending: Boolean = false,
    themeReSyncTrigger: Int = 0,
    preserveActivePrimaryTheme: Boolean = false,
    initialUnfittedCameraTarget: LatLng? = null,
    preferCameraWhenPannedAway: Boolean = false
): OfflineBaseMapState {
    val context = LocalContext.current
    val persistedBaseSource by remember(context) {
        OfflineMapPreferences.observeBaseSource(context)
    }.collectAsStateWithLifecycle()
    val effectiveBaseSource = baseSourceOverride ?: persistedBaseSource
    val (offlineProvider, isThemeReady) = observeProviderAndSyncTheme(
        context, effectiveBaseSource, isDark, useMutedStyle,
        renderThemeOverride, isThemePending, themeReSyncTrigger, preserveActivePrimaryTheme
    )

    val emptyCountFlow = remember { MutableStateFlow(0) }
    val emptyRevisionFlow = remember { MutableStateFlow(0L) }
    val installedMapCount by (offlineProvider?.installedMapCountFlow ?: emptyCountFlow).collectAsStateWithLifecycle()
    val providerRevision by (offlineProvider?.revisionFlow ?: emptyRevisionFlow).collectAsStateWithLifecycle()
    val installedBounds by OfflineMapTileProviderManager.installedBoundsFlow.collectAsStateWithLifecycle()

    val coveragePolicy = OfflineCameraCoveragePolicy(
        initialUnfittedCameraTarget, preferCameraWhenPannedAway, coveredWhenNoTargetGeometry
    )
    val isTargetCovered = resolveTargetCoverageInCompose(
        checkTargetCoverage, installedMapCount, installedBounds,
        targetPoints, targetBounds, cameraPositionState, coveragePolicy, offlineProvider
    )

    val mapProperties = remember(
        effectiveBaseSource, installedMapCount, isTargetCovered,
        isDark, context, isMyLocationEnabled, useMutedStyle, mapTypeOverride
    ) {
        resolveOfflineBaseMapProperties(
            effectiveBaseSource, installedMapCount, isDark, context,
            isTargetCovered, isMyLocationEnabled, useMutedStyle, mapTypeOverride
        )
    }

    return OfflineBaseMapState(
        effectiveBaseSource = effectiveBaseSource,
        installedMapCount = installedMapCount,
        isTargetCovered = isTargetCovered,
        offlineOsmActive = isOfflineBaseOsmActive(effectiveBaseSource, installedMapCount, isTargetCovered),
        mapProperties = mapProperties,
        offlineProvider = offlineProvider,
        providerRevision = providerRevision,
        isThemeReady = isThemeReady
    )
}

private data class ThemeSyncRequest(
    val isDark: Boolean,
    val useMutedStyle: Boolean,
    val renderTheme: OfflineMapRenderTheme?,
    val hillshadingEnabled: Boolean = false,
    val demRevision: Long = 0L,
    val reSyncTrigger: Int = 0,
    val preserveActivePrimaryTheme: Boolean = false
)

@Composable
private fun observeProviderAndSyncTheme(
    context: Context,
    effectiveBaseSource: MapBaseSource,
    isDark: Boolean,
    useMutedStyle: Boolean,
    renderThemeOverride: OfflineMapRenderTheme? = null,
    isThemePending: Boolean = false,
    themeReSyncTrigger: Int = 0,
    preserveActivePrimaryTheme: Boolean = false
): Pair<MapsforgeOfflineTileProvider?, Boolean> {
    val selectedRenderTheme by remember(context) {
        OfflineMapPreferences.observeRenderTheme(context)
    }.collectAsStateWithLifecycle()
    val persistedHillshading by remember(context) {
        OfflineMapPreferences.observeHillshadingEnabled(context)
    }.collectAsStateWithLifecycle()
    val demRevision by OfflineDemStorage.revisionFlow.collectAsStateWithLifecycle()

    val effectiveRenderTheme = if (useMutedStyle) {
        OfflineMapRenderTheme.MINIMAL_COURSE
    } else {
        renderThemeOverride ?: selectedRenderTheme
    }
    val preservePrimary = preserveActivePrimaryTheme && !useMutedStyle
    val pendingColdResolution = isThemePending && !useMutedStyle
    val offlineProvider = remember(context, effectiveBaseSource, useMutedStyle) {
        if (effectiveBaseSource == MapBaseSource.OFFLINE_OSM) {
            val skipExplicitInit = useMutedStyle || pendingColdResolution || preservePrimary
            val initTheme = if (skipExplicitInit) null else effectiveRenderTheme
            OfflineMapTileProviderManager.getOrCreateProvider(
                context = context, isDark = isDark, useMutedTheme = useMutedStyle, renderTheme = initTheme
            )
        } else null
    }
    val activeThemeKey by remember(useMutedStyle) {
        if (useMutedStyle) OfflineMapTileProviderManager.mutedActiveThemeKeyFlow
        else OfflineMapTileProviderManager.activeThemeKeyFlow
    }.collectAsStateWithLifecycle()

    val currentRequest = if (pendingColdResolution) {
        null
    } else {
        buildThemeSyncRequest(
            isDark = isDark,
            useMutedStyle = useMutedStyle,
            effectiveRenderTheme = effectiveRenderTheme,
            preservePrimary = preservePrimary,
            persistedHillshading = persistedHillshading,
            demRevision = demRevision,
            reSyncTrigger = themeReSyncTrigger
        )
    }
    val completedSyncRequest = rememberSyncedThemeRequest(context, effectiveBaseSource, useMutedStyle, currentRequest)
    val expectedThemeKey = remember(isDark, useMutedStyle, effectiveRenderTheme) {
        if (useMutedStyle) OfflineMapThemeManager.periodMutedThemeKeyFor(isDark)
        else OfflineMapThemeManager.expectedThemeKey(effectiveRenderTheme, isDark)
    }
    val isThemeReady = resolveIsThemeReady(
        effectiveBaseSource = effectiveBaseSource,
        pendingColdResolution = pendingColdResolution,
        preservePrimary = preservePrimary,
        activeThemeKey = activeThemeKey,
        expectedThemeKey = expectedThemeKey,
        isDark = isDark,
        syncCompleted = completedSyncRequest == currentRequest
    )
    return offlineProvider to isThemeReady
}

private fun buildThemeSyncRequest(
    isDark: Boolean,
    useMutedStyle: Boolean,
    effectiveRenderTheme: OfflineMapRenderTheme,
    preservePrimary: Boolean,
    persistedHillshading: Boolean,
    demRevision: Long,
    reSyncTrigger: Int
): ThemeSyncRequest = ThemeSyncRequest(
    isDark = isDark,
    useMutedStyle = useMutedStyle,
    renderTheme = if (preservePrimary) null else effectiveRenderTheme,
    hillshadingEnabled = if (useMutedStyle) false else persistedHillshading,
    demRevision = if (useMutedStyle) 0L else demRevision,
    reSyncTrigger = reSyncTrigger,
    preserveActivePrimaryTheme = preservePrimary
)

private fun resolveIsThemeReady(
    effectiveBaseSource: MapBaseSource,
    pendingColdResolution: Boolean,
    preservePrimary: Boolean,
    activeThemeKey: String?,
    expectedThemeKey: String,
    isDark: Boolean,
    syncCompleted: Boolean
): Boolean {
    val activeMatches = if (preservePrimary) {
        val parsed = OfflineMapThemeManager.parseBuiltInThemeKey(activeThemeKey)
        parsed != null && parsed.second == isDark
    } else {
        activeThemeKey == expectedThemeKey
    }
    return when {
        effectiveBaseSource != MapBaseSource.OFFLINE_OSM -> true
        pendingColdResolution -> false
        else -> activeMatches || syncCompleted
    }
}

@Composable
private fun rememberSyncedThemeRequest(
    context: Context,
    effectiveBaseSource: MapBaseSource,
    useMutedStyle: Boolean,
    request: ThemeSyncRequest?
): ThemeSyncRequest? {
    var completedSyncRequest by remember(effectiveBaseSource, useMutedStyle) {
        mutableStateOf<ThemeSyncRequest?>(null)
    }
    LaunchedEffect(effectiveBaseSource, request) {
        if (effectiveBaseSource == MapBaseSource.OFFLINE_OSM && request != null) {
            completedSyncRequest = null
            withContext(Dispatchers.IO) {
                OfflineMapTileProviderManager.syncRenderTheme(
                    context = context,
                    isDark = request.isDark,
                    useMutedTheme = request.useMutedStyle,
                    renderTheme = if (request.useMutedStyle) null else request.renderTheme,
                    preserveActivePrimaryTheme = request.preserveActivePrimaryTheme
                )
            }
            completedSyncRequest = request
        }
    }
    return completedSyncRequest
}

@Composable
private fun resolveTargetCoverageInCompose(
    checkTargetCoverage: Boolean,
    installedMapCount: Int,
    installedBounds: List<OfflineMapBounds>,
    targetPoints: List<LatLng>,
    targetBounds: LatLngBounds?,
    cameraPositionState: CameraPositionState?,
    coveragePolicy: OfflineCameraCoveragePolicy,
    offlineProvider: MapsforgeOfflineTileProvider?
): Boolean {
    if (!checkTargetCoverage || installedMapCount <= 0) {
        return !checkTargetCoverage
    }
    val supportCheck: ((Double, Double) -> Boolean)? = remember(offlineProvider) {
        offlineProvider?.let { provider ->
            { lat, lon -> provider.supportsCoordinates(lat, lon) }
        }
    }
    val precomputed = remember(installedBounds, targetPoints, targetBounds, supportCheck) {
        precomputeTargetCoverage(
            installedBounds = installedBounds,
            targetPoints = targetPoints,
            targetBounds = targetBounds,
            fallbackSupportCheck = supportCheck
        )
    }
    return if (cameraPositionState != null) {
        val covered by remember(precomputed, installedBounds, cameraPositionState, coveragePolicy, supportCheck) {
            derivedStateOf {
                resolveDynamicOfflineCoverage(
                    precomputed = precomputed,
                    cameraTarget = cameraPositionState.position.target,
                    installedBounds = installedBounds,
                    policy = coveragePolicy,
                    fallbackSupportCheck = supportCheck
                )
            }
        }
        covered
    } else {
        if (precomputed.hasValidGeometry) {
            precomputed.isGeometryCovered
        } else {
            coveragePolicy.coveredWhenNoTargetGeometry
        }
    }
}

/**
 * Mounts the Mapsforge offline base-map [TileOverlay] at [OFFLINE_BASE_TILE_Z_INDEX] (`-100f`)
 * strictly beneath all map overlays and clears Google Maps' overlay tile cache on provider reloads
 * (`REQ-MAP-071.4`, `REQ-MAP-071.6`).
 */
@Composable
@GoogleMapComposable
fun OfflineBaseTileOverlay(state: OfflineBaseMapState) {
    val provider = state.offlineProvider
    if (provider == null || !state.offlineOsmActive) return

    var hasMountedReadyOnce by remember { mutableStateOf(state.isThemeReady) }
    LaunchedEffect(state.isThemeReady) {
        if (state.isThemeReady) {
            hasMountedReadyOnce = true
        }
    }
    if (!hasMountedReadyOnce && !state.isThemeReady) return

    val tileOverlayState = rememberTileOverlayState()
    LaunchedEffect(state.providerRevision) {
        if (state.providerRevision > 0L) {
            tileOverlayState.clearTileCache()
        }
    }
    TileOverlay(
        tileProvider = provider,
        state = tileOverlayState,
        zIndex = OFFLINE_BASE_TILE_Z_INDEX
    )
}

/**
 * Displays the mandatory `© OpenStreetMap contributors` ODbL attribution badge at `BottomEnd`
 * whenever Offline OSM tiles are actively rendered (`REQ-MAP-071.4`, `REQ-MAP-071.6`).
 */
@Composable
fun BoxScope.OfflineOsmAttributionOverlay(
    state: OfflineBaseMapState,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    modifier: Modifier = Modifier
) {
    if (state.offlineOsmActive) {
        OfflineOsmAttributionBadge(
            modifier = modifier
                .align(Alignment.BottomEnd)
                .padding(contentPadding)
                .padding(end = 8.dp, bottom = 8.dp)
        )
    }
}
