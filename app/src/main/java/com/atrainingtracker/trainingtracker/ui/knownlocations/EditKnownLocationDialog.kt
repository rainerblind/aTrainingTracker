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

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.location.LocationNameResolver
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.util.safeCoerceIn
import com.atrainingtracker.trainingtracker.util.safeRoundToInt
import com.google.android.gms.maps.model.LatLng
import kotlin.math.round

private const val MIN_RADIUS_METERS = 50
private const val MAX_RADIUS_METERS = 1000
private const val RADIUS_STEP_METERS = 25f
private const val RADIUS_SLIDER_STEPS = 37
private const val MINI_MAP_HEIGHT_DP = 180
private const val PREVIEW_EDIT_ALTITUDE_M = 520.0
private const val PREVIEW_EDIT_LAT = 48.137154
private const val PREVIEW_EDIT_LNG = 11.576124
private const val PREVIEW_EDIT_HITS = 42

/**
 * Modal Bottom Sheet for editing a known start location name, reference altitude, and geofence radius
 * (`REQ-UI-165`, `REQ-UI-179`). Delegates directly to [EditKnownLocationSheetContent] so production,
 * Compose previews, and Compose UI tests share a single authoritative form implementation (`§1.1`, `§1.12`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditKnownLocationDialog(
    location: KnownLocationItem,
    isMetric: Boolean,
    showMap: Boolean = false,
    onConfirm: (
        id: Long,
        name: String,
        altitudeMeters: Double,
        radiusMeters: Int,
        source: ElevationSource,
        isHome: Boolean
    ) -> Unit,
    onDismiss: () -> Unit,
    onRadiusChange: ((Int) -> Unit)? = null,
    onLocationSelected: ((LatLng) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = BottomSheetDesign.SheetShape,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = BottomSheetDesign.SheetTonalElevation,
        dragHandle = null
    ) {
        EditKnownLocationSheetContent(
            location = location,
            isMetric = isMetric,
            showMap = showMap,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
            onRadiusChange = onRadiusChange,
            onLocationSelected = onLocationSelected
        )
    }
}

/**
 * 5-parameter overload for backward compatibility with map peek callers (`MapScreenWithTrack`).
 */
@Composable
fun EditKnownLocationDialog(
    location: KnownLocationItem,
    isMetric: Boolean,
    showMap: Boolean = false,
    onConfirm: (
        id: Long,
        name: String,
        altitudeMeters: Double,
        radiusMeters: Int,
        source: ElevationSource
    ) -> Unit,
    onDismiss: () -> Unit,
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
        onRadiusChange = onRadiusChange,
        onLocationSelected = null
    )
}

private class EditKnownLocationFormState(
    location: KnownLocationItem,
    isMetric: Boolean
) {
    var name by mutableStateOf(location.name)
    var altitudeText by mutableStateOf(KnownLocationsUnitConversions.formatAltitudeForEdit(location.altitude, isMetric))
    var radiusMeters by mutableFloatStateOf(location.radius.coerceIn(MIN_RADIUS_METERS, MAX_RADIUS_METERS).toFloat())
    var currentSource by mutableStateOf(location.source)
    var isHome by mutableStateOf(location.isHome)
    var isAltitudeError by mutableStateOf(false)
    var selectedLatLng by mutableStateOf(location.latLng)

    val hasValidCoordinates: Boolean
        get() = GeoUtils.isValidGpsCoordinate(selectedLatLng.latitude, selectedLatLng.longitude)

    fun onAltitudeChanged(newText: String) {
        if (newText != altitudeText) {
            altitudeText = newText
            currentSource = ElevationSource.MANUAL_USER
        }
        isAltitudeError = false
    }

    fun onRadiusChanged(sliderVal: Float, onRadiusChange: ((Int) -> Unit)?) {
        val newRadius = snapKnownLocationRadius(sliderVal)
        radiusMeters = newRadius
        onRadiusChange?.invoke(newRadius.safeRoundToInt(MIN_RADIUS_METERS))
    }

    fun onMapPicked(picked: LatLng, onLocationSelected: ((LatLng) -> Unit)?) {
        if (GeoUtils.isValidGpsCoordinate(picked.latitude, picked.longitude)) {
            selectedLatLng = picked
            onLocationSelected?.invoke(picked)
        }
    }

    fun submitSave(
        context: Context,
        location: KnownLocationItem,
        isMetric: Boolean,
        onConfirm: (Long, String, Double, Int, ElevationSource, Boolean) -> Unit
    ) {
        if (location.id == 0L && !hasValidCoordinates) return
        val parsed = KnownLocationsUnitConversions.parseInputToMeters(altitudeText, isMetric)
        if (parsed != null) {
            onConfirm(
                location.id,
                resolveFinalKnownLocationName(context, name, selectedLatLng, location.name),
                parsed,
                radiusMeters.safeRoundToInt(MIN_RADIUS_METERS),
                currentSource,
                isHome
            )
        } else {
            isAltitudeError = true
        }
    }
}

@Composable
private fun rememberEditKnownLocationFormState(
    location: KnownLocationItem,
    isMetric: Boolean
): EditKnownLocationFormState {
    val state = remember(location.id) { EditKnownLocationFormState(location, isMetric) }
    LaunchedEffect(location.id, isMetric) {
        state.altitudeText = KnownLocationsUnitConversions.formatAltitudeForEdit(location.altitude, isMetric)
    }
    LaunchedEffect(location.id, location.latLng) {
        state.selectedLatLng = location.latLng
    }
    return state
}

/**
 * Authoritative bottom sheet content for editing a known start location (`REQ-UI-165`, `REQ-UI-179`, `REQ-STB-058.2`).
 * Hosted directly inside [EditKnownLocationDialog] as well as Compose previews and behavioral tests.
 */
@Composable
fun EditKnownLocationSheetContent(
    location: KnownLocationItem,
    isMetric: Boolean,
    showMap: Boolean = false,
    onConfirm: (
        id: Long,
        name: String,
        altitudeMeters: Double,
        radiusMeters: Int,
        source: ElevationSource,
        isHome: Boolean
    ) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onRadiusChange: ((Int) -> Unit)? = null,
    onLocationSelected: ((LatLng) -> Unit)? = null
) {
    val form = rememberEditKnownLocationFormState(location, isMetric)
    val context = LocalContext.current
    val isCreateMode = location.id == 0L
    val requiresValidCoordinates = isCreateMode && !form.hasValidCoordinates
    AppBottomSheetContent(
        title = stringResource(
            if (isCreateMode) R.string.known_locations_new_location else R.string.known_location_edit_title
        ),
        onDismissRequest = onDismiss,
        icon = if (isCreateMode) Icons.Default.Add else Icons.Default.Edit,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = { form.submitSave(context, location, isMetric, onConfirm) },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save),
                saveEnabled = !requiresValidCoordinates
            )
        },
        modifier = modifier
    ) {
        EditKnownLocationFormFields(
            name = form.name, onNameChange = { form.name = it },
            altitudeText = form.altitudeText, unitSuffix = if (isMetric) "m" else "ft",
            isAltitudeError = form.isAltitudeError,
            onAltitudeChange = form::onAltitudeChanged,
            isHome = form.isHome, onHomeChange = { form.isHome = it },
            radiusMeters = form.radiusMeters, isMetric = isMetric,
            onRadiusSliderChange = { form.onRadiusChanged(it, onRadiusChange) },
            showMap = showMap || requiresValidCoordinates,
            latLng = form.selectedLatLng,
            showCoordinatesRequiredError = requiresValidCoordinates,
            isInteractiveMap = isCreateMode,
            onMapLocationPicked = { form.onMapPicked(it, onLocationSelected) }
        )
    }
}

private fun snapKnownLocationRadius(sliderVal: Float): Float {
    val safeVal = sliderVal.safeCoerceIn(MIN_RADIUS_METERS.toFloat(), MAX_RADIUS_METERS.toFloat())
    return (round(safeVal / RADIUS_STEP_METERS) * RADIUS_STEP_METERS)
        .safeCoerceIn(MIN_RADIUS_METERS.toFloat(), MAX_RADIUS_METERS.toFloat())
}

internal fun resolveFinalKnownLocationName(
    context: android.content.Context,
    editedName: String,
    selectedLatLng: LatLng,
    originalName: String
): String = when {
    editedName.isNotBlank() -> editedName.trim()
    originalName.isNotBlank() -> originalName
    else -> LocationNameResolver.formatFallback(context, selectedLatLng.latitude, selectedLatLng.longitude)
}

@Composable
private fun EditKnownLocationFormFields(
    name: String,
    onNameChange: (String) -> Unit,
    altitudeText: String,
    unitSuffix: String,
    isAltitudeError: Boolean,
    onAltitudeChange: (String) -> Unit,
    isHome: Boolean,
    onHomeChange: (Boolean) -> Unit,
    radiusMeters: Float,
    isMetric: Boolean,
    onRadiusSliderChange: (Float) -> Unit,
    showMap: Boolean,
    latLng: LatLng,
    showCoordinatesRequiredError: Boolean,
    isInteractiveMap: Boolean,
    onMapLocationPicked: (LatLng) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text(stringResource(R.string.name)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("edit_location_name_input")
        )

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = altitudeText,
            onValueChange = onAltitudeChange,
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
                text = stringResource(R.string.known_location_invalid_altitude_error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(start = 8.dp, top = 4.dp)
                    .testTag("edit_location_altitude_error")
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        EditKnownLocationHomeToggleRow(isHome = isHome, onHomeChange = onHomeChange)
        Spacer(modifier = Modifier.height(16.dp))
        EditKnownLocationRadiusAndMapSection(
            radiusMeters = radiusMeters,
            isMetric = isMetric,
            onRadiusSliderChange = onRadiusSliderChange,
            showMap = showMap,
            latLng = latLng,
            showCoordinatesRequiredError = showCoordinatesRequiredError,
            isInteractiveMap = isInteractiveMap,
            onMapLocationPicked = onMapLocationPicked
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun EditKnownLocationRadiusAndMapSection(
    radiusMeters: Float,
    isMetric: Boolean,
    onRadiusSliderChange: (Float) -> Unit,
    showMap: Boolean,
    latLng: LatLng,
    showCoordinatesRequiredError: Boolean,
    isInteractiveMap: Boolean,
    onMapLocationPicked: (LatLng) -> Unit
) {
    Text(
        text = stringResource(
            R.string.known_location_radius_format,
            stringResource(R.string.known_location_radius_label),
            KnownLocationsUnitConversions.formatRadius(radiusMeters.safeRoundToInt(MIN_RADIUS_METERS), isMetric)
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("edit_location_radius_label")
    )
    Slider(
        value = radiusMeters.safeCoerceIn(MIN_RADIUS_METERS.toFloat(), MAX_RADIUS_METERS.toFloat()),
        onValueChange = onRadiusSliderChange,
        valueRange = MIN_RADIUS_METERS.toFloat()..MAX_RADIUS_METERS.toFloat(),
        steps = RADIUS_SLIDER_STEPS,
        modifier = Modifier.fillMaxWidth().testTag("edit_location_radius_slider")
    )
    if (showCoordinatesRequiredError) {
        Text(
            text = stringResource(R.string.known_location_coordinates_required_error),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .padding(start = 4.dp, top = 4.dp)
                .testTag("edit_location_coordinates_error")
        )
    }
    if (showMap) {
        Spacer(modifier = Modifier.height(16.dp))
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(MINI_MAP_HEIGHT_DP.dp)
                .testTag("edit_location_mini_map"),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            LocationMiniMap(
                latLng = latLng,
                radius = radiusMeters.toDouble(),
                modifier = Modifier.fillMaxSize(),
                isInteractive = isInteractiveMap,
                onMapClick = if (isInteractiveMap) onMapLocationPicked else null
            )
        }
    }
}

@Composable
private fun EditKnownLocationHomeToggleRow(
    isHome: Boolean,
    onHomeChange: (Boolean) -> Unit
) {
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
                tint = if (isHome) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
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
            onCheckedChange = onHomeChange,
            modifier = Modifier.testTag("edit_location_home_switch")
        )
    }
}

private val previewEditMockLocation = KnownLocationItem(
    id = 1L,
    name = "Zuhause",
    altitude = PREVIEW_EDIT_ALTITUDE_M,
    radius = MIN_RADIUS_METERS,
    latLng = LatLng(PREVIEW_EDIT_LAT, PREVIEW_EDIT_LNG),
    hitCount = PREVIEW_EDIT_HITS,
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
            onConfirm = { _, _, _, _, _, _ -> },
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
            onConfirm = { _, _, _, _, _, _ -> },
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
            onConfirm = { _, _, _, _, _, _ -> },
            onDismiss = {}
        )
    }
}
