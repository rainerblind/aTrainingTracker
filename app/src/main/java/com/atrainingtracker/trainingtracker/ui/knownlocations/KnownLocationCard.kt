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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.components.MappableListItem
import com.atrainingtracker.trainingtracker.ui.map.CleanupMapView
import com.atrainingtracker.trainingtracker.ui.map.DarkMapAntiFlashOverlay
import com.atrainingtracker.trainingtracker.ui.map.DarkMapStyle
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.createCenteredHeartGlyphMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.MapsforgeOfflineTileProvider
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewCanvas
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewProjection
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmPreviewViewport
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState

private const val KNOWN_LOCATION_HEART_ALPHA = 0.85f
private const val KNOWN_LOCATION_GEOFENCE_STROKE_DP = 2f
private const val DARK_LUMINANCE_THRESHOLD = 0.5f
private const val FALLBACK_CIRCLE_RADIUS_FACTOR = 0.35f
private const val THUMBNAIL_WIDTH_DP = 175
private const val THUMBNAIL_HEIGHT_DP = 120
private const val PREVIEW_ALTITUDE_M = 520.0
private const val PREVIEW_RADIUS_M = 50
private const val PREVIEW_LAT = 48.137154
private const val PREVIEW_LNG = 11.576124
private const val PREVIEW_HIT_COUNT = 42
private const val PREVIEW_CLUSTER_ID = 101L
private const val PREVIEW_CLUSTER_LAT = 48.137
private const val PREVIEW_CLUSTER_LNG = 11.576
private const val PREVIEW_CLUSTER_APEX_LAT = 48.140
private const val PREVIEW_CLUSTER_APEX_LNG = 11.580
private const val PREVIEW_CLUSTER_DIST_M = 10200.0
private const val PREVIEW_CLUSTER_HITS = 5
private const val PREVIEW_BIKE_STARTS = 25
private const val PREVIEW_RUN_STARTS = 15

private fun DrawScope.drawKnownLocationGeofenceOverlay(
    viewport: OfflineOsmPreviewViewport,
    centerLatLng: LatLng,
    radiusMeters: Double
) {
    val radiusPx = viewport.metersToCanvasRadiusPx(centerLatLng.latitude, radiusMeters)
    if (radiusPx <= 0f) return
    val centerOffset = viewport.project(centerLatLng)
    drawCircle(color = TTColor.GeofenceFill, radius = radiusPx, center = centerOffset)
    drawCircle(
        color = TTColor.GeofenceStroke,
        radius = radiusPx,
        center = centerOffset,
        style = Stroke(width = KNOWN_LOCATION_GEOFENCE_STROKE_DP.dp.toPx())
    )
}

@Composable
private fun OfflineOsmKnownLocationThumbnail(
    item: KnownLocationItem,
    targetZoom: Float,
    provider: MapsforgeOfflineTileProvider,
    providerRevision: Long,
    isDark: Boolean,
    isThemeReady: Boolean,
    onShowOnMap: () -> Unit,
    onAllTilesUnsupported: () -> Unit
) {
    val density = LocalDensity.current.density
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val viewport = remember(item.latLng, targetZoom, containerSize, density) {
        OfflineOsmPreviewProjection.computeViewportForCenterZoom(
            center = item.latLng,
            zoom = targetZoom,
            widthPx = containerSize.width,
            heightPx = containerSize.height,
            density = density
        )
    }
    val markers = remember(item.latLng) {
        listOf(
            OfflineOsmPreviewMarker.CenteredHeart(
                position = item.latLng,
                heartColor = TTColor.GeofencePin,
                outlineColor = Color.White,
                alpha = KNOWN_LOCATION_HEART_ALPHA
            )
        )
    }
    Box(modifier = Modifier.fillMaxSize().onSizeChanged { containerSize = it }) {
        OfflineOsmPreviewCanvas(
            viewport = viewport,
            provider = provider,
            providerRevision = providerRevision,
            isDark = isDark,
            modifier = Modifier.fillMaxSize(),
            markers = markers,
            showAttribution = true,
            compactAttribution = true,
            muteBaseTiles = true,
            onMapClick = onShowOnMap,
            onAllTilesUnsupported = onAllTilesUnsupported,
            isThemeReady = isThemeReady,
            underlayContent = { vp ->
                drawKnownLocationGeofenceOverlay(vp, item.latLng, item.radius.toDouble())
            }
        )
    }
}

/**
 * Compact map preview thumbnail for [KnownLocationCard]
 * (`REQ-UI-217`, `REQ-UI-244`, `REQ-UI-2785.1`, `REQ-MAP-078.7`, `REQ-MAP-083`).
 */
@Composable
private fun KnownLocationThumbnailMap(
    item: KnownLocationItem,
    onShowOnMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .size(width = THUMBNAIL_WIDTH_DP.dp, height = THUMBNAIL_HEIGHT_DP.dp)
            .testTag("location_map_preview_${item.id}"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        val isInspection = LocalInspectionMode.current
        val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_LUMINANCE_THRESHOLD
        val targetZoom = remember(item.radius, item.latLng.latitude) {
            KnownLocationZoomMath.calculateThumbnailZoom(item.radius, item.latLng.latitude)
        }
        val offlineState = if (isInspection) {
            null
        } else {
            rememberOfflineBaseMapState(
                isDark = isDark,
                targetPoints = remember(item.latLng) { listOf(item.latLng) },
                checkTargetCoverage = true,
                coveredWhenNoTargetGeometry = false
            )
        }
        var allTilesUnsupported by remember(item.latLng, targetZoom, offlineState?.providerRevision) {
            mutableStateOf(false)
        }
        val activeOfflineProvider = offlineState
            ?.takeIf { it.offlineOsmActive && !allTilesUnsupported }
            ?.offlineProvider
        if (!isInspection && activeOfflineProvider != null) {
            OfflineOsmKnownLocationThumbnail(
                item = item,
                targetZoom = targetZoom,
                provider = activeOfflineProvider,
                providerRevision = offlineState.providerRevision,
                isDark = isDark,
                isThemeReady = offlineState.isThemeReady,
                onShowOnMap = onShowOnMap,
                onAllTilesUnsupported = { allTilesUnsupported = true }
            )
        } else {
            GoogleOrFallbackKnownLocationThumbnail(
                item = item,
                targetZoom = targetZoom,
                isInspection = isInspection,
                isDark = isDark,
                onShowOnMap = onShowOnMap
            )
        }
    }
}

private const val KNOWN_LOCATION_MARKER_CENTER_ANCHOR = 0.5f

@Composable
private fun GoogleOrFallbackKnownLocationThumbnail(
    item: KnownLocationItem,
    targetZoom: Float,
    isInspection: Boolean,
    isDark: Boolean,
    onShowOnMap: () -> Unit
) {
    val mapsReadinessState = if (isInspection) {
        MapsReadinessState.UNAVAILABLE
    } else {
        rememberGoogleMapsReadinessState()
    }
    if (isInspection || mapsReadinessState != MapsReadinessState.READY) {
        KnownLocationThumbnailFallback(onShowOnMap = onShowOnMap)
        return
    }
    KnownLocationGoogleMapLiteThumbnail(
        item = item,
        targetZoom = targetZoom,
        isDark = isDark,
        onShowOnMap = onShowOnMap
    )
}

@Composable
private fun KnownLocationThumbnailFallback(onShowOnMap: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onShowOnMap),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val circleRadius = size.minDimension * FALLBACK_CIRCLE_RADIUS_FACTOR
            drawCircle(color = TTColor.GeofenceFill, radius = circleRadius, center = center)
            drawCircle(
                color = TTColor.GeofenceStroke,
                radius = circleRadius,
                center = center,
                style = Stroke(width = KNOWN_LOCATION_GEOFENCE_STROKE_DP.dp.toPx())
            )
        }
        Icon(
            imageVector = Icons.Default.Favorite,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = KNOWN_LOCATION_HEART_ALPHA)
        )
    }
}

@Composable
private fun KnownLocationGoogleMapLiteThumbnail(
    item: KnownLocationItem,
    targetZoom: Float,
    isDark: Boolean,
    onShowOnMap: () -> Unit
) {
    val context = LocalContext.current
    val mapProperties = remember(isDark, context) { DarkMapStyle.resolveMapProperties(isDark, context) }
    val heartMarkerIcon = remember(context) {
        createCenteredHeartGlyphMarker(
            context = context,
            heartColor = TTColor.GeofencePin,
            outlineColor = Color.White,
            alpha = KNOWN_LOCATION_HEART_ALPHA
        )
    }
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(item.latLng, targetZoom)
    }
    var isMapLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(item.latLng, targetZoom, isMapLoaded) {
        if (isMapLoaded) {
            cameraPositionState.move(CameraUpdateFactory.newLatLngZoom(item.latLng, targetZoom))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isDark) TTColor.DarkMapCanvas else Color.White)
    ) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState,
            googleMapOptionsFactory = { GoogleMapOptions().liteMode(true) },
            mapViewFactory = ::CleanupMapView,
            properties = mapProperties,
            onMapLoaded = { isMapLoaded = true },
            uiSettings = KNOWN_LOCATION_THUMBNAIL_UI_SETTINGS,
            onMapClick = { onShowOnMap() }
        ) {
            Marker(
                state = remember(item.latLng) { MarkerState(position = item.latLng) },
                icon = heartMarkerIcon,
                anchor = Offset(KNOWN_LOCATION_MARKER_CENTER_ANCHOR, KNOWN_LOCATION_MARKER_CENTER_ANCHOR),
                onClick = {
                    onShowOnMap()
                    true
                }
            )
            Circle(
                center = item.latLng,
                radius = item.radius.toDouble(),
                fillColor = TTColor.GeofenceFill,
                strokeColor = TTColor.GeofenceStroke,
                strokeWidth = KNOWN_LOCATION_GEOFENCE_STROKE_DP
            )
        }
        DarkMapAntiFlashOverlay(isMapLoaded = isMapLoaded, isDark = isDark)
    }
}

private val KNOWN_LOCATION_THUMBNAIL_UI_SETTINGS = MapUiSettings(
    zoomControlsEnabled = false,
    scrollGesturesEnabled = false,
    zoomGesturesEnabled = false,
    tiltGesturesEnabled = false,
    rotationGesturesEnabled = false,
    myLocationButtonEnabled = false,
    compassEnabled = false,
    mapToolbarEnabled = false
)

/**
 * Single sport type breakdown badge item with authentic multi-color vector graphic and bold count (REQ-UI-470.6).
 */
@Composable
private fun SportStartsItem(
    @DrawableRes iconResId: Int,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val clickModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }

    Row(
        modifier = modifier.then(clickModifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            painter = painterResource(id = iconResId),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = Color.Unspecified
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Modern location card with inline metrics, map thumbnail, and long-press context menu.
 */
@Composable
internal fun KnownLocationCard(
    item: KnownLocationItem,
    isMetric: Boolean,
    linkedClusters: List<WorkoutCluster> = emptyList(),
    startsCount: Int = item.hitCount,
    sportStarts: SportStartsCount = SportStartsCount(),
    onEdit: () -> Unit,
    onShowOnMap: () -> Unit = {},
    onShowWorkouts: () -> Unit = {},
    onShowWorkoutsForSport: (KnownLocationItem, BSportType) -> Unit = { _, _ -> },
    onShowRoutes: () -> Unit = {},
    onMerge: () -> Unit = {},
    onDelete: () -> Unit,
    initialShowContextMenu: Boolean = false
) {
    var showContextMenu by remember { mutableStateOf(initialShowContextMenu) }

    Box {
        MappableListItem(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("location_card_${item.id}"),
            onClick = onEdit,
            onLongClick = { showContextMenu = true }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                KnownLocationCardTitleRow(item = item)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.Bottom
                ) {
                    KnownLocationCardMetricsColumn(
                        item = item,
                        isMetric = isMetric,
                        linkedClusters = linkedClusters,
                        startsCount = startsCount,
                        sportStarts = sportStarts,
                        onShowWorkouts = onShowWorkouts,
                        onShowWorkoutsForSport = onShowWorkoutsForSport,
                        onShowRoutes = onShowRoutes,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    KnownLocationThumbnailMap(
                        item = item,
                        onShowOnMap = onShowOnMap
                    )
                }
            }
        }

        KnownLocationCardContextMenu(
            itemId = item.id,
            expanded = showContextMenu,
            onDismiss = { showContextMenu = false },
            onMerge = onMerge,
            onDelete = onDelete,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 12.dp, top = 8.dp)
        )
    }
}

@Composable
private fun KnownLocationCardTitleRow(item: KnownLocationItem) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = item.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (item.isHome) {
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Default.Home,
                contentDescription = stringResource(R.string.known_locations_home_base),
                modifier = Modifier
                    .size(20.dp)
                    .testTag("location_home_icon_${item.id}"),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun KnownLocationCardMetricsColumn(
    item: KnownLocationItem,
    isMetric: Boolean,
    linkedClusters: List<WorkoutCluster>,
    startsCount: Int,
    sportStarts: SportStartsCount,
    onShowWorkouts: () -> Unit,
    onShowWorkoutsForSport: (KnownLocationItem, BSportType) -> Unit,
    onShowRoutes: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        KnownLocationAltitudeRow(altitude = item.altitude, isMetric = isMetric)
        if (linkedClusters.isNotEmpty()) {
            KnownLocationRoutesCrossLink(itemId = item.id, clusterCount = linkedClusters.size, onClick = onShowRoutes)
        }
        Spacer(modifier = Modifier.weight(1f))
        KnownLocationStartsRow(
            item = item,
            startsCount = startsCount,
            sportStarts = sportStarts,
            onShowWorkouts = onShowWorkouts,
            onShowWorkoutsForSport = onShowWorkoutsForSport
        )
    }
}

@Composable
private fun KnownLocationAltitudeRow(altitude: Double, isMetric: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(
            imageVector = Icons.Default.Terrain,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = KnownLocationsUnitConversions.formatAltitude(altitude, isMetric),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun KnownLocationRoutesCrossLink(itemId: Long, clusterCount: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.clickable(onClick = onClick).testTag("location_routes_badge_$itemId"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_favorite_route),
            contentDescription = stringResource(R.string.known_locations_view_routes),
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Text(
            text = pluralStringResource(R.plurals.known_locations_routes, clusterCount, clusterCount),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KnownLocationStartsRow(
    item: KnownLocationItem,
    startsCount: Int,
    sportStarts: SportStartsCount,
    onShowWorkouts: () -> Unit,
    onShowWorkoutsForSport: (KnownLocationItem, BSportType) -> Unit
) {
    if (sportStarts.total > 0) {
        FlowRow(
            modifier = Modifier.clickable(onClick = onShowWorkouts).testTag("location_starts_badge_${item.id}"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            if (sportStarts.bike > 0) {
                SportStartsItem(
                    iconResId = R.drawable.bsport_bike,
                    count = sportStarts.bike,
                    modifier = Modifier.testTag("location_starts_badge_${item.id}_bike"),
                    onClick = { onShowWorkoutsForSport(item, BSportType.BIKE) }
                )
            }
            if (sportStarts.run > 0) {
                SportStartsItem(
                    iconResId = R.drawable.bsport_run,
                    count = sportStarts.run,
                    modifier = Modifier.testTag("location_starts_badge_${item.id}_run"),
                    onClick = { onShowWorkoutsForSport(item, BSportType.RUN) }
                )
            }
            if (sportStarts.other > 0) {
                SportStartsItem(
                    iconResId = R.drawable.bsport_other,
                    count = sportStarts.other,
                    modifier = Modifier.testTag("location_starts_badge_${item.id}_other"),
                    onClick = { onShowWorkoutsForSport(item, BSportType.UNKNOWN) }
                )
            }
        }
    } else {
        KnownLocationTotalStartsFallback(itemId = item.id, startsCount = startsCount, onClick = onShowWorkouts)
    }
}

@Composable
private fun KnownLocationTotalStartsFallback(itemId: Long, startsCount: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.clickable(onClick = onClick).testTag("location_starts_badge_$itemId"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.DirectionsRun,
            contentDescription = stringResource(R.string.known_locations_view_workouts),
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Text(
            text = pluralStringResource(R.plurals.known_locations_starts, startsCount, startsCount),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun KnownLocationCardContextMenu(
    itemId: Long,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onMerge: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.known_locations_menu_merge)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.CallMerge,
                        contentDescription = null
                    )
                },
                onClick = {
                    onDismiss()
                    onMerge()
                },
                modifier = Modifier.testTag("location_merge_action_$itemId")
            )

            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = null
                    )
                },
                onClick = {
                    onDismiss()
                    onDelete()
                },
                modifier = Modifier.testTag("location_delete_action_$itemId")
            )
        }
    }
}

private val previewMockLocation = KnownLocationItem(
    id = 1L,
    name = "Zuhause",
    altitude = PREVIEW_ALTITUDE_M,
    radius = PREVIEW_RADIUS_M,
    latLng = LatLng(PREVIEW_LAT, PREVIEW_LNG),
    hitCount = PREVIEW_HIT_COUNT,
    isLocked = true,
    source = ElevationSource.MANUAL_USER
)

private val previewMockCluster = WorkoutCluster(
    id = PREVIEW_CLUSTER_ID,
    name = "Hausrunde",
    probableSportId = 1L,
    startLat = PREVIEW_CLUSTER_LAT,
    startLng = PREVIEW_CLUSTER_LNG,
    endLat = PREVIEW_CLUSTER_LAT,
    endLng = PREVIEW_CLUSTER_LNG,
    maxDispLat = PREVIEW_CLUSTER_APEX_LAT,
    maxDispLng = PREVIEW_CLUSTER_APEX_LNG,
    refDistance = PREVIEW_CLUSTER_DIST_M,
    hitCount = PREVIEW_CLUSTER_HITS
)

@Preview(name = "List Item - Light", showBackground = true)
@Composable
private fun PreviewKnownLocationCardLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        Box(modifier = Modifier.padding(16.dp)) {
            KnownLocationCard(
                item = previewMockLocation,
                isMetric = true,
                linkedClusters = listOf(previewMockCluster),
                sportStarts = SportStartsCount(bike = PREVIEW_BIKE_STARTS, run = PREVIEW_RUN_STARTS, other = 2),
                onEdit = {},
                onShowOnMap = {},
                onShowWorkouts = {},
                onDelete = {}
            )
        }
    }
}

@Preview(name = "List Item - Dark", showBackground = true)
@Composable
private fun PreviewKnownLocationCardDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        Box(modifier = Modifier.padding(16.dp)) {
            KnownLocationCard(
                item = previewMockLocation,
                isMetric = true,
                linkedClusters = listOf(previewMockCluster),
                sportStarts = SportStartsCount(bike = PREVIEW_BIKE_STARTS, run = PREVIEW_RUN_STARTS, other = 2),
                onEdit = {},
                onShowOnMap = {},
                onShowWorkouts = {},
                onDelete = {}
            )
        }
    }
}

@Preview(name = "List Item - Context Menu (Long Click)", showBackground = true)
@Composable
private fun PreviewKnownLocationCardContextMenu() {
    ATrainingTrackerTheme(darkTheme = false) {
        Box(modifier = Modifier.padding(16.dp)) {
            KnownLocationCard(
                item = previewMockLocation,
                isMetric = true,
                onEdit = {},
                onShowOnMap = {},
                onShowWorkouts = {},
                onDelete = {},
                initialShowContextMenu = true
            )
        }
    }
}
