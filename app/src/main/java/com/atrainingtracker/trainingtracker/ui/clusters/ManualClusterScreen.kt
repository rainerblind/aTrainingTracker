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
 */

package com.atrainingtracker.trainingtracker.ui.clusters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.MyUnits
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.ui.common.rememberSportTypesList
import com.atrainingtracker.trainingtracker.ui.components.DropdownSelector
import com.atrainingtracker.trainingtracker.ui.map.createSensorMarker
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.luminance
import com.atrainingtracker.trainingtracker.ui.map.CleanupMapView
import com.atrainingtracker.trainingtracker.ui.map.DarkMapAntiFlashOverlay
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsUnavailablePlaceholder
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsWarmingUpPlaceholder
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseTileOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmAttributionOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.util.LocaleNumberParser
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberMarkerState

private enum class SelectionMode { NONE, START, END, APEX }

private const val METERS_PER_KILOMETER = 1000.0

/**
 * Parses a positive finite distance in user units (km/mi) and converts to finite positive meters
 * (`REQ-STB-058.4`), rejecting `<= 0.0`, `NaN`, `Infinity`, and overflow inputs.
 */
internal fun parseManualClusterDistanceMeters(distanceStr: String, isImperial: Boolean): Double? =
    LocaleNumberParser.parseFiniteDoubleOrNull(distanceStr)
        ?.takeIf { it > 0.0 }
        ?.let { parsed ->
            val multiplier = if (isImperial) BANALService.METER_PER_MILE else METERS_PER_KILOMETER
            (parsed * multiplier).takeIf { it.isFinite() && it > 0.0 }
        }

/**
 * Validates manual cluster form inputs against non-blank name, valid non-Null-Island start/end/apex
 * coordinates (`§5.9`), and positive finite distance (`REQ-STB-058.4`).
 */
internal fun isValidManualClusterInput(
    name: String,
    start: LatLng?,
    end: LatLng?,
    apex: LatLng?,
    distanceMeters: Double?
): Boolean = name.isNotBlank() &&
    distanceMeters != null &&
    distanceMeters.isFinite() &&
    distanceMeters > 0.0 &&
    start != null &&
    end != null &&
    apex != null &&
    GeoUtils.isValidGpsCoordinate(start.latitude, start.longitude) &&
    GeoUtils.isValidGpsCoordinate(end.latitude, end.longitude) &&
    GeoUtils.isValidGpsCoordinate(apex.latitude, apex.longitude)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualClusterScreen(
    viewModel: WorkoutClustersViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val sportTypesList = rememberSportTypesList()
    val sportNames = remember(sportTypesList) { sportTypesList.map { it.name } }

    var name by remember { mutableStateOf("") }
    var selectedSportName by remember { mutableStateOf(sportNames.firstOrNull().orEmpty()) }
    var hasUserSelectedSport by remember { mutableStateOf(false) }
    LaunchedEffect(sportTypesList) {
        val needsInitialSport = !hasUserSelectedSport && selectedSportName.isEmpty()
        if (sportTypesList.isNotEmpty() && (needsInitialSport || selectedSportName !in sportNames)) {
            selectedSportName = sportTypesList.first().name
        }
    }
    var distanceStr by remember { mutableStateOf("") }

    val isImperial = TrainingApplication.getUnit() == MyUnits.IMPERIAL
    // Locale-aware finite positive distance parsing (SCRUM-230, REQ-STB-058.4)
    val parsedDistanceMeters = remember(distanceStr, isImperial) {
        parseManualClusterDistanceMeters(distanceStr, isImperial)
    }
    
    var startPos by remember { mutableStateOf<LatLng?>(null) }
    var endPos by remember { mutableStateOf<LatLng?>(null) }
    var apexPos by remember { mutableStateOf<LatLng?>(null) }
    
    val isPointToPoint = remember(startPos, endPos) {
        val s = startPos
        val e = endPos
        if (s != null && e != null) {
            com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine.distanceBetween(s, e) >= 150f
        } else false
    }
    val apexLabel = stringResource(
        if (isPointToPoint) R.string.route_apex else R.string.max_line_distance
    )

    var selectionMode by remember { mutableStateOf(SelectionMode.NONE) }
    
    val currentLocation by viewModel.currentLocation.collectAsStateWithLifecycle()
    val mapsReadinessState = rememberGoogleMapsReadinessState()
    val isGoogleMapsReady = mapsReadinessState == MapsReadinessState.READY
    val cameraPositionState = rememberCameraPositionState()

    // Zoom to current location on first load only when Google Maps SDK is ready (REQ-STB-029.3)
    LaunchedEffect(currentLocation, isGoogleMapsReady) {
        if (!isGoogleMapsReady) return@LaunchedEffect
        currentLocation?.let {
            if (cameraPositionState.position.target.latitude == 0.0) {
                runCatchingCancellable {
                    cameraPositionState.move(CameraUpdateFactory.newLatLngZoom(it, 15f))
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.cluster_manual_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    val isValid = isValidManualClusterInput(
                        name = name,
                        start = startPos,
                        end = endPos,
                        apex = apexPos,
                        distanceMeters = parsedDistanceMeters
                    )
                    Button(
                        onClick = {
                            val sportId = sportTypesList.find { it.name == selectedSportName }?.id ?: -1L
                            val distance = parsedDistanceMeters ?: return@Button
                            val start = startPos ?: return@Button
                            val end = endPos ?: return@Button
                            val apex = apexPos ?: return@Button
                            if (!isValidManualClusterInput(name, start, end, apex, distance)) return@Button

                            viewModel.addManualCluster(
                                name = name,
                                sportId = sportId,
                                start = start,
                                end = end,
                                apex = apex,
                                distance = distance
                            )
                            onBack()
                        },
                        enabled = isValid,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(stringResource(R.string.save))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(0.45f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DropdownSelector(
                        label = stringResource(R.string.Sport),
                        options = sportNames,
                        selectedOption = selectedSportName,
                        onOptionSelected = {
                            hasUserSelectedSport = true
                            selectedSportName = it
                        },
                        modifier = Modifier.weight(1.2f),
                        stayOpenOn = emptySet()
                    )
                    OutlinedTextField(
                        value = distanceStr,
                        onValueChange = { distanceStr = it },
                        label = {
                            val isImperial = TrainingApplication.getUnit() == MyUnits.IMPERIAL
                            val unitStr = stringResource(
                                if (isImperial) R.string.units_distance_imperial else R.string.units_distance_metric
                            )
                            Text(stringResource(R.string.cluster_manual_distance_hint, unitStr))
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }

                Text(
                    text = stringResource(R.string.cluster_manual_pick_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PointToggleButton(
                        label = stringResource(R.string.start),
                        isSelected = selectionMode == SelectionMode.START,
                        hasValue = startPos != null,
                        color = TTColor.StartPoint,
                        onClick = {
                            selectionMode = if (selectionMode == SelectionMode.START) {
                                SelectionMode.NONE
                            } else {
                                SelectionMode.START
                            }
                        },
                        onClear = { startPos = null },
                        modifier = Modifier.weight(1f)
                    )
                    PointToggleButton(
                        label = stringResource(R.string.end),
                        isSelected = selectionMode == SelectionMode.END,
                        hasValue = endPos != null,
                        color = TTColor.EndPoint,
                        onClick = {
                            selectionMode = if (selectionMode == SelectionMode.END) {
                                SelectionMode.NONE
                            } else {
                                SelectionMode.END
                            }
                        },
                        onClear = { endPos = null },
                        modifier = Modifier.weight(1f)
                    )
                    PointToggleButton(
                        label = apexLabel,
                        isSelected = selectionMode == SelectionMode.APEX,
                        hasValue = apexPos != null,
                        color = TTColor.ApexPoint,
                        onClick = {
                            selectionMode = if (selectionMode == SelectionMode.APEX) {
                                SelectionMode.NONE
                            } else {
                                SelectionMode.APEX
                            }
                        },
                        onClear = { apexPos = null },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
            var isMapLoaded by remember { mutableStateOf(false) }

            Box(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxWidth()
                    .background(if (isDark) TTColor.DarkMapCanvas else Color.White)
            ) {
                if (isGoogleMapsReady) {
                    val targetPoints = remember(startPos, endPos, apexPos, currentLocation) {
                        listOfNotNull(startPos, endPos, apexPos, currentLocation)
                    }
                    val offlineBaseMapState = rememberOfflineBaseMapState(
                        isDark = isDark,
                        targetPoints = targetPoints,
                        cameraPositionState = cameraPositionState,
                        checkTargetCoverage = true,
                        coveredWhenNoTargetGeometry = false,
                        isMyLocationEnabled = currentLocation != null
                    )
                    GoogleMap(
                        modifier = Modifier.fillMaxSize(),
                        cameraPositionState = cameraPositionState,
                        mapViewFactory = ::CleanupMapView,
                        onMapLoaded = { isMapLoaded = true },
                        onMapClick = { latLng ->
                            when (selectionMode) {
                                SelectionMode.START -> {
                                    startPos = latLng
                                    selectionMode = SelectionMode.NONE // Auto-disable to allow panning
                                }
                                SelectionMode.END -> {
                                    endPos = latLng
                                    selectionMode = SelectionMode.NONE
                                }
                                SelectionMode.APEX -> {
                                    apexPos = latLng
                                    selectionMode = SelectionMode.NONE
                                }
                                SelectionMode.NONE -> {}
                            }
                        },
                        uiSettings = MapUiSettings(
                            myLocationButtonEnabled = true,
                            zoomControlsEnabled = false
                        ),
                        properties = offlineBaseMapState.mapProperties
                    ) {
                        OfflineBaseTileOverlay(offlineBaseMapState)
                        startPos?.let {
                            Marker(
                                state = rememberMarkerState(position = it).apply { position = it },
                                icon = remember {
                                    createSensorMarker(context, R.drawable.control_start, TTColor.StartPoint)
                                },
                                title = stringResource(R.string.start)
                            )
                        }
                        endPos?.let {
                            Marker(
                                state = rememberMarkerState(position = it).apply { position = it },
                                icon = remember {
                                    createSensorMarker(context, R.drawable.control_stop, TTColor.EndPoint)
                                },
                                title = stringResource(R.string.end)
                            )
                        }
                        apexPos?.let {
                            Marker(
                                state = rememberMarkerState(position = it).apply { position = it },
                                icon = remember {
                                    createSensorMarker(context, R.drawable.ic_distance, TTColor.ApexPoint)
                                },
                                title = apexLabel
                            )
                        }
                    }

                    DarkMapAntiFlashOverlay(
                        isMapLoaded = isMapLoaded,
                        isDark = isDark
                    )
                    OfflineOsmAttributionOverlay(offlineBaseMapState)
                } else if (mapsReadinessState == MapsReadinessState.WARMING_UP) {
                    GoogleMapsWarmingUpPlaceholder(modifier = Modifier.fillMaxSize())
                } else {
                    GoogleMapsUnavailablePlaceholder(modifier = Modifier.fillMaxSize())
                }
                
                if (selectionMode != SelectionMode.NONE) {
                    val modeLabel = when (selectionMode) {
                        SelectionMode.START -> stringResource(R.string.start)
                        SelectionMode.END -> stringResource(R.string.end)
                        SelectionMode.APEX -> apexLabel
                        else -> ""
                    }
                    Surface(
                        modifier = Modifier.align(Alignment.TopCenter).padding(16.dp),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                        shadowElevation = 4.dp
                    ) {
                        Text(
                            text = stringResource(R.string.cluster_manual_tap_map_format, modeLabel),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PointToggleButton(
    label: String,
    isSelected: Boolean,
    hasValue: Boolean,
    color: Color,
    onClick: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = when {
        isSelected -> color
        hasValue -> color.copy(alpha = 0.15f)
        else -> MaterialTheme.colorScheme.surface
    }
    val contentColor = if (isSelected) Color.White else color

    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(54.dp),
        contentPadding = PaddingValues(4.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = containerColor,
            contentColor = contentColor
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, color),
        shape = MaterialTheme.shapes.small
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            if (hasValue && !isSelected) {
                IconButton(
                    onClick = { onClear() },
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = stringResource(R.string.cluster_clear_content_desc),
                        modifier = Modifier.size(16.dp),
                        tint = color
                    )
                }
            } else if (hasValue) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = Color.White
                )
            }
        }
    }
}
