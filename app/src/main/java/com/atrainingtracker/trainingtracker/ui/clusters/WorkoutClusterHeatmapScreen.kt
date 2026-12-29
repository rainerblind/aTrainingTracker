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

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.atrainingtracker.trainingtracker.ui.map.LocalSingleSourceNames
import androidx.compose.runtime.saveable.rememberSaveable
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.components.core.MinimumDragHandle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.banalservice.sensor.formater.SpeedFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.common.rememberSportTypesList
import com.atrainingtracker.trainingtracker.ui.components.DropdownSelector
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.map.*

import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutClusterHeatmapScreen(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    onBack: () -> Unit,
    onHitCountClick: (WorkoutCluster) -> Unit,
    onEditWorkout: ((Long) -> Unit)? = null,
    trackOnMapViewModel: TrackOnMapAftermathViewModel? = null
) {
    val context = LocalContext.current
    val linkedRoute by viewModel.linkedRoute.collectAsState()
    val peekedWorkoutDataWithTrack by viewModel.peekedWorkoutDataWithTrack.collectAsState()
    val aftermathUIState = trackOnMapViewModel?.uiState?.collectAsState()?.value
    val enabledTrackTypes = trackOnMapViewModel?.enabledTrackTypes?.collectAsState()?.value ?: setOf(TrackType.BEST)

    val peekedWorkout = peekedWorkoutDataWithTrack?.workoutData
    LaunchedEffect(peekedWorkout?.id, trackOnMapViewModel) {
        if (peekedWorkout != null) {
            trackOnMapViewModel?.loadAftermathData(peekedWorkout)
        }
    }
    val mapState by viewModel.mapState.collectAsState()
    val enabledMarkerTypes by viewModel.enabledMarkerTypes.collectAsState()
    val isSplitPreviewActive by viewModel.isSplitPreviewActive.collectAsState()
    val splitVariantPaths by viewModel.splitVariantPaths.collectAsState()
    
    val sportType = remember(cluster.probableSportId) { viewModel.getBSportType(cluster.probableSportId) }

    // --- FINGERPRINT EDIT STATE (SCRUM-197 Refined, ATT-502) ---
    var isEditingFingerprint by remember { mutableStateOf(false) }
    var selectedEditMarkerType by remember { mutableStateOf<ClusterMarkerType?>(null) }
    var editStart by remember(cluster) { mutableStateOf(LatLng(cluster.startLat, cluster.startLng)) }
    var editEnd by remember(cluster) { mutableStateOf(LatLng(cluster.endLat, cluster.endLng)) }
    var editApex by remember(cluster) { mutableStateOf(LatLng(cluster.maxDispLat, cluster.maxDispLng)) }
    var editMinAlt by remember(cluster) { mutableStateOf(cluster.minAltLatLng) }
    var editMaxAlt by remember(cluster) { mutableStateOf(cluster.maxAltLatLng) }

    val hasChanges = remember(cluster, editStart, editEnd, editApex, editMinAlt, editMaxAlt) {
        LatLng(cluster.startLat, cluster.startLng) != editStart ||
        LatLng(cluster.endLat, cluster.endLng) != editEnd ||
        LatLng(cluster.maxDispLat, cluster.maxDispLng) != editApex ||
        cluster.minAltLatLng != editMinAlt ||
        cluster.maxAltLatLng != editMaxAlt
    }

    val startLabel = stringResource(R.string.start)
    val endLabel = stringResource(R.string.end)
    val isPointToPoint = remember(cluster) { cluster.isPointToPoint }
    val apexLabel = if (isPointToPoint) stringResource(R.string.route_apex) else stringResource(R.string.max_line_distance)
    val minAltLabel = stringResource(R.string.marker_min_altitude)
    val maxAltLabel = stringResource(R.string.marker_max_altitude)

    val fingerprintMarkers = remember(editStart, editEnd, editApex, editMinAlt, editMaxAlt, isEditingFingerprint, selectedEditMarkerType, startLabel, endLabel, apexLabel, minAltLabel, maxAltLabel, enabledMarkerTypes) {
        val list = mutableListOf<LocationMarker>()
        
        if (enabledMarkerTypes.contains(ClusterMarkerType.START)) {
            list.add(LocationMarker(
                position = editStart,
                iconResId = R.drawable.control_start,
                title = startLabel,
                iconDescriptor = createSensorMarker(context, R.drawable.control_start, TTColor.StartPoint), // Green
                draggable = isEditingFingerprint,
                onDragEnd = { 
                    editStart = it
                    selectedEditMarkerType = ClusterMarkerType.START
                },
                onClick = {
                    if (isEditingFingerprint) {
                        selectedEditMarkerType = ClusterMarkerType.START
                        true
                    } else false
                }
            ))
        }

        if (enabledMarkerTypes.contains(ClusterMarkerType.END)) {
            list.add(LocationMarker(
                position = editEnd,
                iconResId = R.drawable.control_stop,
                title = endLabel,
                iconDescriptor = createSensorMarker(context, R.drawable.control_stop, TTColor.EndPoint), // Red
                draggable = isEditingFingerprint,
                onDragEnd = { 
                    editEnd = it
                    selectedEditMarkerType = ClusterMarkerType.END
                },
                onClick = {
                    if (isEditingFingerprint) {
                        selectedEditMarkerType = ClusterMarkerType.END
                        true
                    } else false
                }
            ))
        }

        if (enabledMarkerTypes.contains(ClusterMarkerType.DISTANCE)) {
            list.add(LocationMarker(
                position = editApex,
                iconResId = R.drawable.ic_distance,
                title = apexLabel,
                iconDescriptor = createSensorMarker(context, R.drawable.ic_distance, TTColor.ApexPoint), // Blue
                draggable = isEditingFingerprint,
                onDragEnd = { 
                    editApex = it
                    selectedEditMarkerType = ClusterMarkerType.DISTANCE
                },
                onClick = {
                    if (isEditingFingerprint) {
                        selectedEditMarkerType = ClusterMarkerType.DISTANCE
                        true
                    } else false
                }
            ))
        }

        if (enabledMarkerTypes.contains(ClusterMarkerType.ALTITUDE_MIN)) {
            val minAltPos = editMinAlt ?: if (isEditingFingerprint) editStart else null
            if (minAltPos != null) {
                list.add(LocationMarker(
                    position = minAltPos,
                    iconResId = R.drawable.ic_altitude_min,
                    title = minAltLabel,
                    iconDescriptor = createSensorMarker(context, R.drawable.ic_altitude_min, TTColor.MinAltitude), // Blue (same as Apex)
                    draggable = isEditingFingerprint,
                    onDragEnd = { 
                        editMinAlt = it
                        selectedEditMarkerType = ClusterMarkerType.ALTITUDE_MIN
                    },
                    onClick = {
                        if (isEditingFingerprint) {
                            selectedEditMarkerType = ClusterMarkerType.ALTITUDE_MIN
                            true
                        } else false
                    }
                ))
            }
        }

        if (enabledMarkerTypes.contains(ClusterMarkerType.ALTITUDE_MAX)) {
            val maxAltPos = editMaxAlt ?: if (isEditingFingerprint) editApex else null
            if (maxAltPos != null) {
                list.add(LocationMarker(
                    position = maxAltPos,
                    iconResId = R.drawable.ic_altitude_max,
                    title = maxAltLabel,
                    iconDescriptor = createSensorMarker(context, R.drawable.ic_altitude_max, TTColor.MaxAltitude), // Blue (same as Apex)
                    draggable = isEditingFingerprint,
                    onDragEnd = { 
                        editMaxAlt = it
                        selectedEditMarkerType = ClusterMarkerType.ALTITUDE_MAX
                    },
                    onClick = {
                        if (isEditingFingerprint) {
                            selectedEditMarkerType = ClusterMarkerType.ALTITUDE_MAX
                            true
                        } else false
                    }
                ))
            }
        }

        list
    }

    // --- ALL WORKOUT MARKERS (SCRUM-199) ---
    // memberMarkers are now pre-calculated in the ViewModel to prevent UI jank
    val filteredMemberMarkers = remember(mapState.memberMarkers, enabledMarkerTypes) {
        mapState.memberMarkers
            .filter { enabledMarkerTypes.contains(it.markerType) }
            .map { marker ->
                val color = when (marker.markerType) {
                    ClusterMarkerType.START -> TTColor.StartPoint
                    ClusterMarkerType.END -> TTColor.EndPoint
                    ClusterMarkerType.DISTANCE -> TTColor.ApexPoint
                    ClusterMarkerType.ALTITUDE_MIN -> TTColor.MinAltitude
                    ClusterMarkerType.ALTITUDE_MAX -> TTColor.MaxAltitude
                }
                LocationMarker(
                    position = marker.pos,
                    iconResId = marker.iconResId,
                    title = marker.title,
                    iconDescriptor = createSensorMarker(context, marker.iconResId, color, Color.White),
                    alpha = 0.5f,
                    onClick = {
                        viewModel.selectWorkoutForPeek(marker.workoutId)
                        true
                    }
                )
            }
    }

    // Adaptive heatmap parameters based on workout count
    val heatmapOpacity = when {
        cluster.hitCount <= 5 -> 0.6
        cluster.hitCount <= 20 -> 0.8
        else -> 1.0
    }

    var showEditDialog by remember { mutableStateOf(false) }
    var showSplitSheet by remember { mutableStateOf(false) }
    var workoutToMove by remember { mutableStateOf<WorkoutData?>(null) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    if (showSplitSheet) {
        WorkoutClusterSplitSheet(
            cluster = cluster,
            viewModel = viewModel,
            onDismiss = {
                showSplitSheet = false
                viewModel.closeSplitPreview()
            }
        )
    }

    if (showEditDialog) {
        EditWorkoutClusterIdentityDialog(
            cluster = cluster,
            onConfirm = { newName, newSportId, hasCounter ->
                viewModel.updateClusterIdentity(cluster, newName, newSportId, hasCounter)
                showEditDialog = false
            },
            onDismiss = { showEditDialog = false }
        )
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.cluster_delete_title)) },
            text = { Text(stringResource(R.string.cluster_delete_message)) },
            confirmButton = {
                AppDialogActions.DestructiveConfirmButton(
                    onClick = {
                        viewModel.deleteCluster(cluster)
                        showDeleteConfirmation = false
                        onBack()
                    },
                    text = stringResource(R.string.delete)
                )
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (workoutToMove != null) {
        val candidates = remember(workoutToMove) { viewModel.getCandidateClustersForWorkout(workoutToMove!!) }
        WorkoutClusterSelectionDialog(
            title = stringResource(R.string.cluster_move_workout_title),
            candidates = candidates,
            onSelect = { target ->
                viewModel.moveWorkout(workoutToMove!!, target.id)
                workoutToMove = null
                viewModel.clearPeekSelection()
            },
            onDismiss = { workoutToMove = null },
            sportNameResolver = { viewModel.getSportName(it) },
            bSportTypeResolver = { viewModel.getBSportType(it) },
            onCreateNew = if (workoutToMove!!.startLatLng != null && workoutToMove!!.endLatLng != null) {
                {
                    viewModel.createNewClusterFromWorkout(workoutToMove!!)
                    workoutToMove = null
                    viewModel.clearPeekSelection()
                }
            } else null,
            onUnassign = if (workoutToMove!!.clusterId > 0) {
                {
                    viewModel.unassignWorkout(workoutToMove!!)
                    workoutToMove = null
                    viewModel.clearPeekSelection()
                }
            } else null
        )
    }

    val scaffoldState = rememberBottomSheetScaffoldState(
        bottomSheetState = rememberStandardBottomSheetState(skipHiddenState = false)
    )

    LaunchedEffect(peekedWorkoutDataWithTrack) {
        if (peekedWorkoutDataWithTrack != null && !isEditingFingerprint) {
            scaffoldState.bottomSheetState.partialExpand()
        } else {
            scaffoldState.bottomSheetState.hide()
        }
    }

    val navBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val clusterBounds = remember(cluster) {
        if (cluster.minLat != null && cluster.maxLat != null && cluster.minLng != null && cluster.maxLng != null) {
            com.google.android.gms.maps.model.LatLngBounds(
                LatLng(cluster.minLat, cluster.minLng),
                LatLng(cluster.maxLat, cluster.maxLng)
            )
        } else null
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val maxSheetHeight = maxHeight - statusBarHeight

        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetShape = BottomSheetDesign.SheetShape,
            sheetContainerColor = MaterialTheme.colorScheme.surface,
            sheetShadowElevation = BottomSheetDesign.SheetShadowElevation,
            sheetTonalElevation = BottomSheetDesign.SheetTonalElevation,
            sheetPeekHeight = if (peekedWorkoutDataWithTrack != null && !isEditingFingerprint) BottomSheetDesign.PeekHeightWorkout + navBarHeight else 0.dp,
            sheetDragHandle = if (shouldShowWorkoutPeekDragHandle(peekedWorkoutDataWithTrack != null, isEditingFingerprint)) {
                { MinimumDragHandle() }
            } else null,
            sheetContent = {
                if (peekedWorkoutDataWithTrack != null) {
                    Box(modifier = Modifier.fillMaxWidth().height(maxSheetHeight)) {
                        peekedWorkoutDataWithTrack?.workoutData?.let { workoutData ->
                            val fallbackTracks = listOf(
                                MapTrack(workoutData.id, TrackType.BEST, workoutData.bSportType, peekedWorkoutDataWithTrack!!.trackPoints)
                            )
                            val activeAftermathState = aftermathUIState?.takeIf { it.loadedWorkoutId == workoutData.id }
                            val singleSources = activeAftermathState?.singleSourceNames ?: emptyMap()
                            CompositionLocalProvider(LocalSingleSourceNames provides singleSources) {
                            TrackOnMapScreen(
                                workoutData = workoutData,
                                tracks = activeAftermathState?.tracks?.ifEmpty { fallbackTracks } ?: fallbackTracks,
                                availableTrackTypes = activeAftermathState?.availableTrackTypes ?: setOf(TrackType.BEST),
                                segments = activeAftermathState?.segments ?: emptyList(),
                                routes = activeAftermathState?.routes ?: emptyList(),
                                markers = activeAftermathState?.markers?.ifEmpty { peekedWorkoutDataWithTrack!!.markers }
                                    ?: peekedWorkoutDataWithTrack!!.markers,
                                climbs = activeAftermathState?.climbs ?: emptyList(),
                                knownLocations = activeAftermathState?.knownLocations ?: emptyList(),
                                enabledTrackTypes = enabledTrackTypes,
                                onToggleTrackType = { trackOnMapViewModel?.toggleTrackTypeEnabled(it) },
                                showTechnicalTracks = true,
                                modifier = Modifier.fillMaxSize(),
                                useStatusBarsPadding = false,
                                onChangeCluster = { workoutToMove = workoutData },
                                onEditWorkout = onEditWorkout,
                                hrZoneDistribution = activeAftermathState?.hrZoneDistribution,
                                powerZoneDistribution = activeAftermathState?.powerZoneDistribution,
                                gradeZoneDistribution = activeAftermathState?.gradeZoneDistribution,
                                workoutMmpSnapshot = activeAftermathState?.workoutMmpSnapshot,
                                athleteWeightKg = activeAftermathState?.athleteWeightKg,
                                onToggleExcludeFromPrs = trackOnMapViewModel?.let { vm -> vm::toggleExcludeFromPrs },
                                onDismissSoftPowerAnomaly = trackOnMapViewModel?.let { vm ->
                                    vm::dismissSoftPowerAnomaly
                                },
                                hrZoneThresholds = activeAftermathState?.hrThresholds,
                                powerZoneThresholds = activeAftermathState?.powerThresholds,
                                recentSessions = activeAftermathState?.recentSessions ?: emptyList(),
                                isSmoothedStream = activeAftermathState?.isSmoothedHrvStream ?: false,
                                onUpdateFtp = trackOnMapViewModel?.let { vm -> { vm.updateFtp(it) } },
                                onUpdatePowerThresholds = trackOnMapViewModel?.let { vm -> { ftp, lt1 -> vm.updateFtp(ftp, lt1PowerWatts = lt1) } },
                                onUpdateHrZones = trackOnMapViewModel?.let { vm -> { t1, t2 -> vm.updateHrZones(t1, t2) } },
                                telemetryPath = activeAftermathState?.telemetryPath ?: emptyList(),
                                hrvTelemetryPath = activeAftermathState?.hrvTelemetryPath ?: emptyList(),
                                hrvDurabilityResult = activeAftermathState?.hrvDurabilityResult,
                                multiSensorOverlays = activeAftermathState?.multiSensorOverlays ?: emptyMap(),
                                activityCarriageTimeline = activeAftermathState?.activityCarriageTimeline
                            )
                            }
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(1.dp))
                }
            }
        ) {
        MapDetailLayout(
            bSportType = sportType,
            zoomFocus = if (clusterBounds != null) MapZoomFocus.EXPLICIT_BOUNDS else MapZoomFocus.FIT_PRIMARY,
            initialBounds = clusterBounds,
            activeScrubPath = null,
            showElevationProfile = false,
            onMapClick = { latLng ->
                if (isEditingFingerprint && selectedEditMarkerType != null) {
                    when (selectedEditMarkerType) {
                        ClusterMarkerType.START -> editStart = latLng
                        ClusterMarkerType.END -> editEnd = latLng
                        ClusterMarkerType.DISTANCE -> editApex = latLng
                        ClusterMarkerType.ALTITUDE_MIN -> editMinAlt = latLng
                        ClusterMarkerType.ALTITUDE_MAX -> editMaxAlt = latLng
                        null -> {}
                    }
                }
            },
            header = {
                WorkoutClusterSummaryHeader(
                    cluster = cluster,
                    viewModel = viewModel,
                    isEditing = isEditingFingerprint,
                    selectedMarkerType = selectedEditMarkerType,
                    onSelectMarkerType = { type ->
                        selectedEditMarkerType = if (selectedEditMarkerType == type) null else type
                        if (selectedEditMarkerType == type) {
                            if (!enabledMarkerTypes.contains(type)) {
                                viewModel.toggleMarkerType(type)
                            }
                            if (type == ClusterMarkerType.ALTITUDE_MIN && editMinAlt == null) {
                                editMinAlt = editStart
                            }
                            if (type == ClusterMarkerType.ALTITUDE_MAX && editMaxAlt == null) {
                                editMaxAlt = editApex
                            }
                        }
                    },
                    onBack = {
                        if (isEditingFingerprint) {
                            isEditingFingerprint = false
                            selectedEditMarkerType = null
                            // Revert changes
                            editStart = LatLng(cluster.startLat, cluster.startLng)
                            editEnd = LatLng(cluster.endLat, cluster.endLng)
                            editApex = LatLng(cluster.maxDispLat, cluster.maxDispLng)
                            editMinAlt = cluster.minAltLatLng
                            editMaxAlt = cluster.maxAltLatLng
                        } else {
                            onBack()
                        }
                    },
                    onRename = { showEditDialog = true },
                    onSplit = {
                        viewModel.openSplitPreview()
                        showSplitSheet = true
                    },
                    onEditFingerprint = {
                        isEditingFingerprint = true
                        selectedEditMarkerType = ClusterMarkerType.START
                    },
                    onSaveFingerprint = {
                        viewModel.updateClusterFingerprint(cluster, editStart, editEnd, editApex, editMinAlt, editMaxAlt)
                        isEditingFingerprint = false
                        selectedEditMarkerType = null
                    },
                    onDeleteRequest = { showDeleteConfirmation = true },
                    onHitCountClick = { onHitCountClick(cluster) },
                    hasChanges = hasChanges
                )
            },
            analyticsContent = {
                WorkoutClusterDetailDashboard(
                    cluster = cluster,
                    viewModel = viewModel,
                    onHitCountClick = { onHitCountClick(cluster) }
                )
            },
            overlay = {
                if (mapState.isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                
                // ACTIVE EDIT MARKER BANNER
                if (isEditingFingerprint && selectedEditMarkerType != null) {
                    val (label, iconRes, color) = when (selectedEditMarkerType) {
                        ClusterMarkerType.START -> Triple(stringResource(R.string.start), R.drawable.control_start, TTColor.StartPoint)
                        ClusterMarkerType.END -> Triple(stringResource(R.string.end), R.drawable.control_stop, TTColor.EndPoint)
                        ClusterMarkerType.DISTANCE -> Triple(apexLabel, R.drawable.ic_distance, TTColor.ApexPoint)
                        ClusterMarkerType.ALTITUDE_MIN -> Triple(stringResource(R.string.marker_min_altitude), R.drawable.ic_altitude_min, TTColor.MinAltitude)
                        ClusterMarkerType.ALTITUDE_MAX -> Triple(stringResource(R.string.marker_max_altitude), R.drawable.ic_altitude_max, TTColor.MaxAltitude)
                        null -> Triple("", 0, Color.Unspecified)
                    }
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
                        shadowElevation = 6.dp,
                        tonalElevation = 2.dp,
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, color)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (iconRes != 0) {
                                Icon(
                                    painter = painterResource(id = iconRes),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = color
                                )
                            }
                            Text(
                                text = stringResource(R.string.cluster_manual_tap_map_format, label),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                
                // MARKER DROPDOWN BUTTON (ATT-463)
                Box(modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 76.dp, end = 16.dp), contentAlignment = Alignment.TopEnd) {
                    var showMarkerMenu by remember { mutableStateOf(false) }
                    Box {
                        Surface(
                            onClick = { showMarkerMenu = true },
                            modifier = Modifier.size(44.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
                            shadowElevation = 6.dp,
                            tonalElevation = 2.dp
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Place,
                                    contentDescription = stringResource(R.string.marker_options),
                                    modifier = Modifier.size(22.dp),
                                    tint = if (enabledMarkerTypes.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = TTAlpha.Disabled)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showMarkerMenu,
                            onDismissRequest = { showMarkerMenu = false }
                        ) {
                            ClusterMarkerType.entries.forEach { type ->
                                DropdownMenuItem(
                                    text = {
                                         Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(
                                                checked = enabledMarkerTypes.contains(type),
                                                onCheckedChange = null
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = when (type) {
                                                    ClusterMarkerType.DISTANCE -> if (isPointToPoint) stringResource(R.string.route_apex) else stringResource(R.string.marker_max_distance)
                                                    ClusterMarkerType.START -> stringResource(R.string.marker_start)
                                                    ClusterMarkerType.END -> stringResource(R.string.marker_end)
                                                    ClusterMarkerType.ALTITUDE_MIN -> stringResource(R.string.marker_min_altitude)
                                                    ClusterMarkerType.ALTITUDE_MAX -> stringResource(R.string.marker_max_altitude)
                                                }
                                            )
                                        }
                                    },
                                    onClick = { viewModel.toggleMarkerType(type) }
                                )
                            }
                        }
                    }
                }
            },
            mapContent = {
                if (isSplitPreviewActive) {
                    splitVariantPaths.forEach { variantPath ->
                        path(variantPath, alpha = 0.85f)
                    }
                } else {
                    heatmap(
                        allPaths = mapState.heatmapPaths,
                        opacity = heatmapOpacity,
                        colorLut = ThermalColorLut.CLASSIC_BLUE,
                        normalizeCorridors = false,
                        useClassicStepIntensity = true
                    )

                    // 1. Authoritative Route (If linked - SCRUM-216)
                    linkedRoute?.let { route ->
                        path(route.toMapRoute().copy(isSelected = true), alpha = 1.0f)
                    }

                    // 2. Member traces
                    // Only allow path clicks if not editing fingerprint
                    mapState.tracks.forEach { track ->
                        path(track, alpha = 0.3f, onPathClick = { id ->
                            if (!isEditingFingerprint) {
                                viewModel.selectWorkoutForPeek(id)
                            }
                        })
                    }
                    
                    // 3. Show distribution of markers for all cluster members (SCRUM-199)
                    if (!isEditingFingerprint) {
                        markers(filteredMemberMarkers)
                    }
                }
                
                // Primary cluster signature
                markers(fingerprintMarkers)
            },
            modifier = Modifier.fillMaxSize()
        )
    }
    }

    BackHandler {
        if (showSplitSheet) {
            showSplitSheet = false
            viewModel.closeSplitPreview()
        } else if (peekedWorkoutDataWithTrack != null) {
            viewModel.clearPeekSelection()
        } else if (isEditingFingerprint) {
            isEditingFingerprint = false
            selectedEditMarkerType = null
            editStart = LatLng(cluster.startLat, cluster.startLng)
            editEnd = LatLng(cluster.endLat, cluster.endLng)
            editApex = LatLng(cluster.maxDispLat, cluster.maxDispLng)
            editMinAlt = cluster.minAltLatLng
            editMaxAlt = cluster.maxAltLatLng
        } else {
            onBack()
        }
    }
}

@Composable
fun WorkoutClusterSummaryHeader(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    isEditing: Boolean,
    selectedMarkerType: ClusterMarkerType? = null,
    onSelectMarkerType: (ClusterMarkerType) -> Unit = {},
    onBack: () -> Unit,
    onRename: () -> Unit,
    onSplit: () -> Unit = {},
    onEditFingerprint: () -> Unit,
    onSaveFingerprint: () -> Unit,
    onDeleteRequest: () -> Unit,
    onHitCountClick: () -> Unit,
    hasChanges: Boolean,
    modifier: Modifier = Modifier
) {
    var showContextMenu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val apexLabel = if (cluster.isPointToPoint) stringResource(R.string.route_apex) else stringResource(R.string.max_line_distance)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    if (!isEditing) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        showContextMenu = true
                    }
                }
            ),
        color = if (isEditing) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        tonalElevation = if (isEditing) 2.dp else 0.dp
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // --- TOP ROW: Navigation (Conditional) + Icon + Name ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isEditing) {
                        IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                        }
                    }

                    WorkoutClusterIdentityRow(
                        cluster = cluster,
                        viewModel = viewModel,
                        modifier = Modifier.weight(1f)
                    )

                    // Spacer for actions area
                    Spacer(modifier = Modifier.width(if (isEditing) 48.dp else if (cluster.hitCount >= 2) 120.dp else 80.dp))
                }

                if (!isEditing) {
                    WorkoutClusterMetadataRow(
                        cluster = cluster,
                        viewModel = viewModel
                    )
                } else {

                    // Marker Type Selection Row (Active / Movable State)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val options = listOf(
                            Triple(ClusterMarkerType.START, stringResource(R.string.start), R.drawable.control_start to TTColor.StartPoint),
                            Triple(ClusterMarkerType.END, stringResource(R.string.end), R.drawable.control_stop to TTColor.EndPoint),
                            Triple(ClusterMarkerType.DISTANCE, apexLabel, R.drawable.ic_distance to TTColor.ApexPoint),
                            Triple(ClusterMarkerType.ALTITUDE_MIN, stringResource(R.string.marker_min_altitude), R.drawable.ic_altitude_min to TTColor.MinAltitude),
                            Triple(ClusterMarkerType.ALTITUDE_MAX, stringResource(R.string.marker_max_altitude), R.drawable.ic_altitude_max to TTColor.MaxAltitude)
                        )
                        options.forEach { (type, label, iconColor) ->
                            val (iconRes, color) = iconColor
                            val isSelected = selectedMarkerType == type
                            FilterChip(
                                selected = isSelected,
                                onClick = { onSelectMarkerType(type) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(id = iconRes),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = if (isSelected) Color.White else color
                                    )
                                },
                                label = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = color,
                                    selectedLabelColor = Color.White,
                                    containerColor = color.copy(alpha = 0.08f),
                                    labelColor = MaterialTheme.colorScheme.onSurface
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = color.copy(alpha = 0.4f),
                                    selectedBorderColor = color
                                )
                            )
                        }
                    }
                }
            }

            // --- ACTIONS AREA (Pinned to Top-End) ---
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isEditing) {
                    IconButton(onClick = onSaveFingerprint, enabled = hasChanges) {
                        Icon(
                            Icons.Default.Save,
                            contentDescription = stringResource(R.string.cluster_save_fingerprint_content_desc),
                            tint = if (hasChanges) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    if (cluster.hitCount >= 2) {
                        IconButton(onClick = onSplit) {
                            Icon(
                                imageVector = Icons.Default.CallSplit,
                                contentDescription = stringResource(R.string.cluster_split_action),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(onClick = onEditFingerprint) {
                        Icon(
                            imageVector = Icons.Default.EditLocationAlt,
                            contentDescription = stringResource(R.string.cluster_edit_fingerprint_content_desc),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onRename) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.edit_workout_name),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Context Menu for deletion (Long-click target)
            DropdownMenu(
                expanded = showContextMenu,
                onDismissRequest = { showContextMenu = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                if (cluster.hitCount >= 2) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.cluster_split_dialog_title)) },
                        onClick = {
                            showContextMenu = false
                            onSplit()
                        },
                        leadingIcon = { Icon(Icons.Default.CallSplit, contentDescription = null) }
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.delete)) },
                    onClick = { showContextMenu = false; onDeleteRequest() },
                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) }
                )
            }
        }
    }
}

/**
 * Compact base metadata row for Workout Cluster (REQ-SET-068).
 * Renders reference distance, sport name, and linked equipment in a single row.
 */
@Composable
fun WorkoutClusterMetadataRow(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    modifier: Modifier = Modifier
) {
    val distanceFormatter = remember { DistanceFormatter() }
    val sportName = remember(cluster.probableSportId) { viewModel.getSportName(cluster.probableSportId) }
    val linkedEquipment = remember(cluster.probableSportId) { viewModel.getLinkedEquipment(cluster.probableSportId) }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MetricItem(
            iconRes = R.drawable.ic_distance,
            value = distanceFormatter.format_with_units(cluster.refDistance),
            isPrimary = false,
            valueColor = MaterialTheme.colorScheme.onSurfaceVariant,
            iconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
        )

        Text(
            text = sportName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (linkedEquipment.isNotEmpty()) {
            Text(
                text = "•  ${linkedEquipment.joinToString(", ")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Split-pane analytics dashboard with bottom detail tabs for Workout Cluster (REQ-SET-068 / REQ-SET-078).
 * Hosts Tier 1-3 performance and cumulative statistics on Tab 1, and the historical effort progression trend chart on Tab 2.
 */
@Composable
fun WorkoutClusterDetailDashboard(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    onHitCountClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val distanceFormatter = remember { DistanceFormatter() }
    val timeFormatter = remember { TimeFormatter() }
    val altitudeFormatter = remember { AltitudeFormatter() }
    val speedFormatter = remember { SpeedFormatter() }
    val paceFormatter = remember { PaceFormatter() }

    val bSportType = remember(cluster.probableSportId) { viewModel.getBSportType(cluster.probableSportId) }

    val statsMap by viewModel.clusterStats.collectAsState()
    val stats = statsMap[cluster.id] ?: WorkoutClusterStats.EMPTY
    val clusterWorkouts by viewModel.clusterWorkouts.collectAsState()

    val validTrendWorkoutsCount = remember(clusterWorkouts) {
        clusterWorkouts.count { it.activeTimeSec > 0 && it.avgSpeedMps > 0.0 }
    }

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // --- BOTTOM DETAIL TABS (Mode Switcher) ---
        if (validTrendWorkoutsCount >= 2) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                SegmentedButton(
                    selected = selectedTabIndex == 0,
                    onClick = { selectedTabIndex = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                ) {
                    Text(
                        text = stringResource(R.string.cluster_tab_statistics),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                SegmentedButton(
                    selected = selectedTabIndex == 1,
                    onClick = { selectedTabIndex = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                ) {
                    Text(
                        text = stringResource(R.string.cluster_trend_title),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        if (selectedTabIndex == 0 || validTrendWorkoutsCount < 2) {
            // --- TAB 1: DETAILS / STATISTIK ---
            // --- TIER 1: Performance Card (Best Time, Average Time, Pace/Speed) ---
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Best Time (PR)
                    Column(horizontalAlignment = Alignment.Start) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.EmojiEvents,
                                contentDescription = null,
                                tint = TTColor.Gold,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.cluster_stats_best_time),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = stats.bestDurationSec?.let { timeFormatter.format(it) } ?: "--:--:--",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Average Time
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Ø " + stringResource(R.string.cluster_stats_avg_time),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (stats.avgDurationSec > 0) timeFormatter.format(stats.avgDurationSec) else "--:--:--",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Sport-Adaptive Velocity (Pace vs Speed)
                    val isRun = bSportType == BSportType.RUN
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Ø " + stringResource(if (isRun) R.string.cluster_stats_avg_pace else R.string.cluster_stats_avg_speed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val velocityStr = if (stats.avgSpeedMps > 0.0) {
                            if (isRun) paceFormatter.format_with_units(1.0 / stats.avgSpeedMps)
                            else speedFormatter.format_with_units(stats.avgSpeedMps)
                        } else "--"
                        Text(
                            text = velocityStr,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // --- TIER 2: Cumulative Volume Card (Distance, Ascent, Active Time) ---
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Total Distance
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = "Σ " + stringResource(R.string.cluster_stats_total_distance),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = distanceFormatter.format_with_units(stats.totalDistanceMeters),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Total Ascent
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Σ " + stringResource(R.string.cluster_stats_total_elevation),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = altitudeFormatter.format_with_units(stats.totalAscentMeters),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Total Moving Time
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "Σ " + stringResource(R.string.cluster_stats_total_time),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = timeFormatter.format_with_units(stats.totalActiveTimeSec),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // --- TIER 3: Activity & Recency Card (Recordings Count Button, Last Activity) ---
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onHitCountClick,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = TTAlpha.Faint),
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        elevation = null
                    ) {
                        Text(
                            text = pluralStringResource(R.plurals.cluster_recordings, cluster.hitCount, cluster.hitCount),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    val lastActivityStr = remember(stats.lastHitTimestampS) {
                        WorkoutClusterStats.formatRelativeRecency(context, stats.lastHitTimestampS)
                    }
                    if (lastActivityStr.isNotEmpty()) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = stringResource(R.string.cluster_stats_last_activity),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = lastActivityStr,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        } else {
            // --- TAB 2: LEISTUNGSVERLAUF (EFFORT PROGRESSION) ---
            WorkoutClusterTrendChartCard(
                workouts = clusterWorkouts,
                sportType = bSportType,
                onSelectWorkout = { workoutId ->
                    viewModel.selectWorkoutForPeek(workoutId)
                }
            )
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditWorkoutClusterIdentityDialog(
    cluster: WorkoutCluster,
    onConfirm: (String, Long, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(cluster.name) }
    var hasCounter by remember { mutableStateOf(cluster.hasCounter) }
    
    val sportTypesList = rememberSportTypesList()
    val sportNames = remember(sportTypesList) { sportTypesList.map { it.name } }
    
    var selectedSportName by remember { 
        mutableStateOf(sportTypesList.find { it.id == cluster.probableSportId }?.name ?: sportNames.firstOrNull() ?: "") 
    }

    AppModalBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.edit_workout_name),
        icon = Icons.Default.Place,
        actions = {
            AppDialogActions.SaveCancel(
                onSave = {
                    val trimmedName = name.trim()
                    if (trimmedName.isNotEmpty()) {
                        val sportId = sportTypesList
                            .find { it.name == selectedSportName }?.id ?: cluster.probableSportId
                        onConfirm(trimmedName, sportId, hasCounter)
                    }
                },
                onCancel = onDismiss,
                saveText = stringResource(R.string.save),
                saveEnabled = name.isNotBlank()
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            
            DropdownSelector(
                label = stringResource(R.string.Sport),
                options = sportNames,
                selectedOption = selectedSportName,
                onOptionSelected = { selectedSportName = it },
                modifier = Modifier.fillMaxWidth(),
                stayOpenOn = emptySet()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                    Text(
                        text = stringResource(R.string.cluster_counter_enabled_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = stringResource(R.string.cluster_counter_enabled_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = hasCounter,
                    onCheckedChange = { hasCounter = it }
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Resolves whether the visual drag handle should be rendered for the workout peek bottom sheet (REQ-UI-221, ATT-5564).
 * Returns true if a workout is actively peeked and the screen is not in fingerprint editing mode.
 */
internal fun shouldShowWorkoutPeekDragHandle(
    hasPeekedWorkout: Boolean,
    isEditingFingerprint: Boolean
): Boolean = hasPeekedWorkout && !isEditingFingerprint

