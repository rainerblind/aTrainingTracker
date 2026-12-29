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

import androidx.compose.foundation.BorderStroke
import com.atrainingtracker.trainingtracker.ui.map.CleanupMapView
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.location.LocationNameResolver
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.map.DarkMapAntiFlashOverlay
import com.atrainingtracker.trainingtracker.ui.map.createCenteredHeartGlyphMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseTileOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmAttributionOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState
import java.util.Locale
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * Modal Bottom Sheet for editing a known start location name, reference altitude, and geofence radius (REQ-UI-165, REQ-UI-179).
 *
 * Key Invariants:
 * - No manual lock checkbox: The user is never burdened with manual locking.
 * - Automatic Write-Protection: Saving a manually edited altitude automatically sets
 *   [ElevationSource.MANUAL_USER] and is_locked = 1.
 * - Configurable map view: Can be shown with or without the embedded map depending on caller context
 *   (e.g., shown with map when triggered from list; shown without map when triggered from map peek).
 * - Real-time geofence preview: Adjusting the radius slider updates the map preview circle dynamically.
 *
 * Traceability: REQ-UI-165, REQ-UI-179, TST-UI-117.8, TST-UI-117.9, TST-UI-131.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditKnownLocationDialog(
    location: KnownLocationItem,
    isMetric: Boolean,
    showMap: Boolean = false,
    onConfirm: (id: Long, name: String, altitudeMeters: Double, radiusMeters: Int, source: ElevationSource, isHome: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onFetchDem: (suspend (id: Long, latLng: LatLng) -> ElevationResult)? = null,
    onRadiusChange: ((Int) -> Unit)? = null
) {
    var name by remember { mutableStateOf(location.name) }
    var altitudeText by remember {
        mutableStateOf(KnownLocationsUnitConversions.formatAltitudeForEdit(location.altitude, isMetric))
    }
    var radiusMeters by remember {
        mutableFloatStateOf(location.radius.coerceIn(50, 1000).toFloat())
    }
    var currentSource by remember { mutableStateOf(location.source) }
    var isHome by remember { mutableStateOf(location.isHome) }
    var isAltitudeError by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val unitSuffix = if (isMetric) "m" else "ft"

    AppModalBottomSheet(
        title = if (location.id == 0L) {
            stringResource(id = R.string.known_locations_new_location)
        } else {
            stringResource(id = R.string.known_location_edit_title)
        },
        onDismissRequest = onDismiss,
        icon = if (location.id == 0L) Icons.Default.Add else Icons.Default.Edit,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    val parsed = KnownLocationsUnitConversions.parseInputToMeters(altitudeText, isMetric)
                    if (parsed != null) {
                        val finalName = if (name.isNotBlank()) {
                            name.trim()
                        } else if (location.name.isNotBlank()) {
                            location.name
                        } else {
                            LocationNameResolver.formatFallback(context, location.latLng.latitude, location.latLng.longitude)
                        }
                        onConfirm(location.id, finalName, parsed, radiusMeters.roundToInt(), currentSource, isHome)
                    } else {
                        isAltitudeError = true
                    }
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Location Name Field
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.name)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_location_name_input")
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Reference Altitude Field
            OutlinedTextField(
                value = altitudeText,
                onValueChange = {
                    if (it != altitudeText) {
                        altitudeText = it
                        currentSource = ElevationSource.MANUAL_USER
                    }
                    isAltitudeError = false
                },
                label = { Text("${stringResource(R.string.altitude)} ($unitSuffix)") },
                singleLine = true,
                isError = isAltitudeError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_location_altitude_input")
            )

            if (isAltitudeError) {
                Text(
                    text = "Please enter a valid altitude number",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Home Base Designation Toggle (REQ-MAP-034)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_location_home_toggle_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Home,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = if (isHome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.known_locations_home_base),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.known_locations_home_base_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = isHome,
                    onCheckedChange = { isHome = it },
                    modifier = Modifier.testTag("edit_location_home_switch")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Geofence Radius Control (REQ-UI-179)
            Text(
                text = stringResource(
                    R.string.known_location_radius_format,
                    stringResource(R.string.known_location_radius_label),
                    KnownLocationsUnitConversions.formatRadius(radiusMeters.roundToInt(), isMetric)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("edit_location_radius_label")
            )

            Slider(
                value = radiusMeters,
                onValueChange = {
                    val newRadius = (round(it / 25f) * 25f).coerceIn(50f, 1000f)
                    radiusMeters = newRadius
                    onRadiusChange?.invoke(newRadius.roundToInt())
                },
                valueRange = 50f..1000f,
                steps = 37,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_location_radius_slider")
            )

            // Embedded Map (shown when requested by caller context)
            if (showMap) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    LocationMiniMap(
                        latLng = location.latLng,
                        radius = radiusMeters.toDouble(),
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * 5-parameter overload for backward compatibility with existing callers/tests.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditKnownLocationDialog(
    location: KnownLocationItem,
    isMetric: Boolean,
    showMap: Boolean = false,
    onConfirm: (id: Long, name: String, altitudeMeters: Double, radiusMeters: Int, source: ElevationSource) -> Unit,
    onDismiss: () -> Unit,
    onFetchDem: (suspend (id: Long, latLng: LatLng) -> ElevationResult)? = null,
    onRadiusChange: ((Int) -> Unit)? = null
) {
    EditKnownLocationDialog(
        location = location,
        isMetric = isMetric,
        showMap = showMap,
        onConfirm = { id, name, altitudeMeters, radiusMeters, source, _ ->
            onConfirm(id, name, altitudeMeters, radiusMeters, source)
        },
        onDismiss = onDismiss,
        onFetchDem = onFetchDem,
        onRadiusChange = onRadiusChange
    )
}


/**
 * Standalone bottom sheet content for editing a known start location.
 * Uses [AppBottomSheetContent] so it can be previewed in Android Studio and rendered in bottom sheet dialogs.
 */
@Composable
fun EditKnownLocationSheetContent(
    location: KnownLocationItem,
    isMetric: Boolean,
    showMap: Boolean = false,
    onConfirm: (id: Long, name: String, altitudeMeters: Double, radiusMeters: Int, source: ElevationSource, isHome: Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onRadiusChange: ((Int) -> Unit)? = null
) {
    var name by remember { mutableStateOf(location.name) }
    var altitudeText by remember {
        mutableStateOf(KnownLocationsUnitConversions.formatAltitudeForEdit(location.altitude, isMetric))
    }
    var radiusMeters by remember {
        mutableFloatStateOf(location.radius.coerceIn(50, 1000).toFloat())
    }
    var currentSource by remember { mutableStateOf(location.source) }
    var isHome by remember { mutableStateOf(location.isHome) }
    var isAltitudeError by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val unitSuffix = if (isMetric) "m" else "ft"

    AppBottomSheetContent(
        title = if (location.id == 0L) {
            stringResource(id = R.string.known_locations_new_location)
        } else {
            stringResource(id = R.string.known_location_edit_title)
        },
        onDismissRequest = onDismiss,
        icon = if (location.id == 0L) Icons.Default.Add else Icons.Default.Edit,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    val parsed = KnownLocationsUnitConversions.parseInputToMeters(altitudeText, isMetric)
                    if (parsed != null) {
                        val finalName = if (name.isNotBlank()) {
                            name.trim()
                        } else if (location.name.isNotBlank()) {
                            location.name
                        } else {
                            LocationNameResolver.formatFallback(context, location.latLng.latitude, location.latLng.longitude)
                        }
                        onConfirm(location.id, finalName, parsed, radiusMeters.roundToInt(), currentSource, isHome)
                    } else {
                        isAltitudeError = true
                    }
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save)
            )
        },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Location Name Field
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.name)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_location_name_input")
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Reference Altitude Field
            OutlinedTextField(
                value = altitudeText,
                onValueChange = {
                    if (it != altitudeText) {
                        altitudeText = it
                        currentSource = ElevationSource.MANUAL_USER
                    }
                    isAltitudeError = false
                },
                label = { Text("${stringResource(R.string.altitude)} ($unitSuffix)") },
                singleLine = true,
                isError = isAltitudeError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_location_altitude_input")
            )

            if (isAltitudeError) {
                Text(
                    text = "Please enter a valid altitude number",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Home Base Designation Toggle (REQ-MAP-034)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_location_home_toggle_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Home,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = if (isHome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.known_locations_home_base),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.known_locations_home_base_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = isHome,
                    onCheckedChange = { isHome = it },
                    modifier = Modifier.testTag("edit_location_home_switch")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Geofence Radius Control (REQ-UI-179)
            Text(
                text = stringResource(
                    R.string.known_location_radius_format,
                    stringResource(R.string.known_location_radius_label),
                    KnownLocationsUnitConversions.formatRadius(radiusMeters.roundToInt(), isMetric)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("edit_location_radius_label")
            )

            Slider(
                value = radiusMeters,
                onValueChange = {
                    val newRadius = (round(it / 25f) * 25f).coerceIn(50f, 1000f)
                    radiusMeters = newRadius
                    onRadiusChange?.invoke(newRadius.roundToInt())
                },
                valueRange = 50f..1000f,
                steps = 37,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_location_radius_slider")
            )

            // Embedded Map (shown when requested by caller context)
            if (showMap) {
                Spacer(modifier = Modifier.height(16.dp))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    LocationMiniMap(
                        latLng = location.latLng,
                        radius = radiusMeters.toDouble(),
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * 5-parameter overload for backward compatibility with existing callers/tests.
 */
@Composable
fun EditKnownLocationSheetContent(
    location: KnownLocationItem,
    isMetric: Boolean,
    showMap: Boolean = false,
    onConfirm: (id: Long, name: String, altitudeMeters: Double, radiusMeters: Int, source: ElevationSource) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onRadiusChange: ((Int) -> Unit)? = null
) {
    EditKnownLocationSheetContent(
        location = location,
        isMetric = isMetric,
        showMap = showMap,
        onConfirm = { id, name, altitudeMeters, radiusMeters, source, _ ->
            onConfirm(id, name, altitudeMeters, radiusMeters, source)
        },
        onDismiss = onDismiss,
        modifier = modifier,
        onRadiusChange = onRadiusChange
    )
}


/**
 * Inline mini-map showing the known location marker and its geofence radius.
 * Handles [LocalInspectionMode] gracefully for Android Studio Compose previews.
 */
@Composable
fun LocationMiniMap(
    latLng: LatLng,
    radius: Double,
    modifier: Modifier = Modifier
) {
    val isInspection = LocalInspectionMode.current
    val mapsReadinessState = if (isInspection) {
        MapsReadinessState.UNAVAILABLE
    } else {
        rememberGoogleMapsReadinessState()
    }
    if (isInspection || mapsReadinessState != MapsReadinessState.READY) {
        // Visual schematic map representation for Compose Previews
        Box(
            modifier = modifier
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val circleRadius = size.minDimension * 0.35f
                drawCircle(
                    color = TTColor.GeofenceFill,
                    radius = circleRadius,
                    center = center
                )
                drawCircle(
                    color = TTColor.GeofenceStroke,
                    radius = circleRadius,
                    center = center,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = TTColor.GeofencePin
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = String.format(Locale.US, "%.5f, %.5f (r=%.0fm)", latLng.latitude, latLng.longitude, radius),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val context = LocalContext.current
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(latLng, 15f)
    }
    val heartMarkerIcon = remember(context) {
        createCenteredHeartGlyphMarker(
            context = context,
            heartColor = TTColor.GeofencePin,
            outlineColor = Color.White,
            alpha = 0.85f
        )
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val offlineBaseMapState = rememberOfflineBaseMapState(
        isDark = isDark,
        targetPoints = remember(latLng) { listOf(latLng) },
        checkTargetCoverage = true,
        coveredWhenNoTargetGeometry = false
    )

    var isMapLoaded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        GoogleMap(
            modifier = Modifier
                .fillMaxSize()
                .background(if (isDark) TTColor.DarkMapCanvas else Color.White),
            cameraPositionState = cameraPositionState,
            mapViewFactory = ::CleanupMapView,
            properties = offlineBaseMapState.mapProperties,
            onMapLoaded = { isMapLoaded = true },
            uiSettings = MapUiSettings(
                zoomControlsEnabled = false,
                myLocationButtonEnabled = false,
                compassEnabled = false,
                mapToolbarEnabled = false
            )
        ) {
            OfflineBaseTileOverlay(offlineBaseMapState)
            Marker(
                state = remember(latLng) { MarkerState(position = latLng) },
                icon = heartMarkerIcon,
                anchor = Offset(0.5f, 0.5f)
            )
            Circle(
                center = latLng,
                radius = radius,
                fillColor = TTColor.GeofenceFill,
                strokeColor = TTColor.GeofenceStroke,
                strokeWidth = 2f
            )
        }
        DarkMapAntiFlashOverlay(isMapLoaded = isMapLoaded, isDark = isDark)
        OfflineOsmAttributionOverlay(offlineBaseMapState)
    }
}

// =============================================================================
// COMPOSE PREVIEWS (Edit Bottom Sheet)
// =============================================================================

private val previewEditMockLocation = KnownLocationItem(
    id = 1L,
    name = "Zuhause",
    altitude = 520.0,
    radius = 50,
    latLng = LatLng(48.137154, 11.576124),
    hitCount = 42,
    isLocked = true,
    source = ElevationSource.MANUAL_USER
)

@Preview(name = "Edit Sheet - Without Map (Light)", showBackground = true)
@Composable
private fun PreviewEditKnownLocationSheetWithoutMapLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        EditKnownLocationSheetContent(
            location = previewEditMockLocation,
            isMetric = true,
            showMap = false,
            onConfirm = { _, _, _, _, _ -> },
            onDismiss = {}
        )
    }
}

@Preview(name = "Edit Sheet - With Map (Light)", showBackground = true)
@Composable
private fun PreviewEditKnownLocationSheetWithMapLight() {
    ATrainingTrackerTheme(darkTheme = false) {
        EditKnownLocationSheetContent(
            location = previewEditMockLocation,
            isMetric = true,
            showMap = true,
            onConfirm = { _, _, _, _, _ -> },
            onDismiss = {}
        )
    }
}

@Preview(name = "Edit Sheet - With Map (Dark)", showBackground = true)
@Composable
private fun PreviewEditKnownLocationSheetWithMapDark() {
    ATrainingTrackerTheme(darkTheme = true) {
        EditKnownLocationSheetContent(
            location = previewEditMockLocation,
            isMetric = true,
            showMap = true,
            onConfirm = { _, _, _, _, _ -> },
            onDismiss = {}
        )
    }
}
