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

package com.atrainingtracker.trainingtracker.ui.clusters

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataWithTrack
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import com.atrainingtracker.trainingtracker.ui.components.core.MinimumDragHandle
import com.atrainingtracker.trainingtracker.ui.map.LocalSingleSourceNames
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapDetailAnalyticsOptions
import com.atrainingtracker.trainingtracker.ui.map.MapDetailDisplayOptions
import com.atrainingtracker.trainingtracker.ui.map.MapDetailInteractionCallbacks
import com.atrainingtracker.trainingtracker.ui.map.MapDetailLayout
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.ThermalColorLut
import com.atrainingtracker.trainingtracker.ui.map.AftermathMapUIState
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.toMapRoute
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.map.buildValidatedLatLngBounds
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.LatLng

private const val LOW_HIT_COUNT_THRESHOLD = 5
private const val MEDIUM_HIT_COUNT_THRESHOLD = 20
private const val LOW_HEATMAP_OPACITY = 0.6
private const val MEDIUM_HEATMAP_OPACITY = 0.8
private const val HIGH_HEATMAP_OPACITY = 1.0
private const val LOADING_SCRIM_ALPHA = 0.2f
private const val SPLIT_VARIANT_ALPHA = 0.85f
private const val MEMBER_TRACK_ALPHA = 0.3f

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
    val linkedRoute by viewModel.linkedRoute.collectAsStateWithLifecycle()
    val peekedWorkoutDataWithTrack by viewModel.peekedWorkoutDataWithTrack.collectAsStateWithLifecycle()
    val aftermathUIState = trackOnMapViewModel?.uiState?.collectAsStateWithLifecycle()?.value
    val enabledTrackTypes = trackOnMapViewModel?.enabledTrackTypes?.collectAsStateWithLifecycle()?.value
        ?: setOf(TrackType.BEST)

    val peekedWorkout = peekedWorkoutDataWithTrack?.workoutData
    LaunchedEffect(peekedWorkout?.id, trackOnMapViewModel) {
        if (peekedWorkout != null) {
            trackOnMapViewModel?.loadAftermathData(peekedWorkout)
        }
    }
    val mapState by viewModel.mapState.collectAsStateWithLifecycle()
    val enabledMarkerTypes by viewModel.enabledMarkerTypes.collectAsStateWithLifecycle()
    val isSplitPreviewActive by viewModel.isSplitPreviewActive.collectAsStateWithLifecycle()
    val splitVariantPaths by viewModel.splitVariantPaths.collectAsStateWithLifecycle()
    val sportMetadataById by viewModel.sportMetadataById.collectAsStateWithLifecycle()
    val sportType = sportMetadataById[cluster.probableSportId]?.bSportType ?: cluster.bSportType
    val isGoogleMapsReady = !LocalInspectionMode.current &&
        rememberGoogleMapsReadinessState() == MapsReadinessState.READY

    var isEditingFingerprint by remember { mutableStateOf(false) }
    var selectedEditMarkerType by remember { mutableStateOf<ClusterMarkerType?>(null) }
    var editStart by remember(cluster) { mutableStateOf(LatLng(cluster.startLat, cluster.startLng)) }
    var editEnd by remember(cluster) { mutableStateOf(LatLng(cluster.endLat, cluster.endLng)) }
    var editApex by remember(cluster) { mutableStateOf(LatLng(cluster.maxDispLat, cluster.maxDispLng)) }
    var editMinAlt by remember(cluster) { mutableStateOf(cluster.minAltLatLng) }
    var editMaxAlt by remember(cluster) { mutableStateOf(cluster.maxAltLatLng) }

    val resetFingerprintEdits = {
        isEditingFingerprint = false
        selectedEditMarkerType = null
        editStart = LatLng(cluster.startLat, cluster.startLng)
        editEnd = LatLng(cluster.endLat, cluster.endLng)
        editApex = LatLng(cluster.maxDispLat, cluster.maxDispLng)
        editMinAlt = cluster.minAltLatLng
        editMaxAlt = cluster.maxAltLatLng
    }

    val hasChanges = remember(cluster, editStart, editEnd, editApex, editMinAlt, editMaxAlt) {
        LatLng(cluster.startLat, cluster.startLng) != editStart ||
            LatLng(cluster.endLat, cluster.endLng) != editEnd ||
            LatLng(cluster.maxDispLat, cluster.maxDispLng) != editApex ||
            cluster.minAltLatLng != editMinAlt ||
            cluster.maxAltLatLng != editMaxAlt
    }

    val isPointToPoint = remember(cluster) { cluster.isPointToPoint }
    val labels = ClusterMarkerLabels(
        start = stringResource(R.string.start),
        end = stringResource(R.string.end),
        apex = if (isPointToPoint) {
            stringResource(R.string.route_apex)
        } else {
            stringResource(R.string.max_line_distance)
        },
        minAlt = stringResource(R.string.marker_min_altitude),
        maxAlt = stringResource(R.string.marker_max_altitude)
    )

    val markerDescriptorsByType = remember(context, enabledMarkerTypes, isGoogleMapsReady) {
        resolveClusterMarkerDescriptors(
            context = context,
            enabledMarkerTypes = enabledMarkerTypes,
            isGoogleMapsReady = isGoogleMapsReady
        )
    }

    val fingerprintMarkers = remember(
        editStart,
        editEnd,
        editApex,
        editMinAlt,
        editMaxAlt,
        isEditingFingerprint,
        selectedEditMarkerType,
        labels,
        enabledMarkerTypes,
        markerDescriptorsByType
    ) {
        buildFingerprintMarkers(
            enabledMarkerTypes = enabledMarkerTypes,
            isEditingFingerprint = isEditingFingerprint,
            labels = labels,
            descriptorsByType = markerDescriptorsByType,
            editState = FingerprintEditMarkersState(
                editStart = editStart,
                editEnd = editEnd,
                editApex = editApex,
                editMinAlt = editMinAlt,
                editMaxAlt = editMaxAlt,
                onUpdateStart = { editStart = it; selectedEditMarkerType = ClusterMarkerType.START },
                onUpdateEnd = { editEnd = it; selectedEditMarkerType = ClusterMarkerType.END },
                onUpdateApex = { editApex = it; selectedEditMarkerType = ClusterMarkerType.DISTANCE },
                onUpdateMinAlt = { editMinAlt = it; selectedEditMarkerType = ClusterMarkerType.ALTITUDE_MIN },
                onUpdateMaxAlt = { editMaxAlt = it; selectedEditMarkerType = ClusterMarkerType.ALTITUDE_MAX },
                onSelectMarker = { selectedEditMarkerType = it }
            )
        )
    }

    val filteredMemberMarkers = remember(mapState.memberMarkers, enabledMarkerTypes, markerDescriptorsByType) {
        buildClusterMemberLocationMarkers(
            memberMarkers = mapState.memberMarkers,
            enabledMarkerTypes = enabledMarkerTypes,
            descriptorsByType = markerDescriptorsByType,
            onSelectWorkout = { viewModel.selectWorkoutForPeek(it) }
        )
    }

    val heatmapOpacity = when {
        cluster.hitCount <= LOW_HIT_COUNT_THRESHOLD -> LOW_HEATMAP_OPACITY
        cluster.hitCount <= MEDIUM_HIT_COUNT_THRESHOLD -> MEDIUM_HEATMAP_OPACITY
        else -> HIGH_HEATMAP_OPACITY
    }

    var showEditDialog by remember { mutableStateOf(false) }
    var showSplitSheet by remember { mutableStateOf(false) }
    var workoutToMove by remember { mutableStateOf<WorkoutData?>(null) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    ClusterHeatmapDialogsHost(
        cluster = cluster,
        viewModel = viewModel,
        showSplitSheet = showSplitSheet,
        onDismissSplitSheet = {
            showSplitSheet = false
            viewModel.closeSplitPreview()
        },
        showEditDialog = showEditDialog,
        onDismissEditDialog = { showEditDialog = false },
        showDeleteConfirmation = showDeleteConfirmation,
        onDismissDeleteConfirmation = { showDeleteConfirmation = false },
        onClusterDeleted = onBack,
        workoutToMove = workoutToMove,
        onClearWorkoutToMove = { workoutToMove = null }
    )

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
        buildValidatedLatLngBounds(
            minLat = cluster.minLat,
            minLng = cluster.minLng,
            maxLat = cluster.maxLat,
            maxLng = cluster.maxLng
        )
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
            sheetPeekHeight = if (peekedWorkoutDataWithTrack != null && !isEditingFingerprint) {
                BottomSheetDesign.PeekHeightWorkout + navBarHeight
            } else {
                0.dp
            },
            sheetDragHandle = if (shouldShowWorkoutPeekDragHandle(
                    peekedWorkoutDataWithTrack != null,
                    isEditingFingerprint
                )
            ) {
                { MinimumDragHandle() }
            } else {
                null
            },
            sheetContent = {
                ClusterPeekSheetContent(
                    peeked = peekedWorkoutDataWithTrack,
                    maxSheetHeight = maxSheetHeight,
                    aftermathUIState = aftermathUIState,
                    enabledTrackTypes = enabledTrackTypes,
                    trackOnMapViewModel = trackOnMapViewModel,
                    onChangeCluster = { workoutToMove = it },
                    onEditWorkout = onEditWorkout
                )
            }
        ) {
            MapDetailLayout(
                bSportType = sportType,
                zoomFocus = if (clusterBounds != null) MapZoomFocus.EXPLICIT_BOUNDS else MapZoomFocus.FIT_PRIMARY,
                activeScrubPath = null,
                displayOptions = MapDetailDisplayOptions(showElevationProfile = false),
                analyticsOptions = MapDetailAnalyticsOptions(initialBounds = clusterBounds),
                callbacks = MapDetailInteractionCallbacks(
                    onMapClick = { latLng ->
                        if (isEditingFingerprint && selectedEditMarkerType != null) {
                            when (selectedEditMarkerType) {
                                ClusterMarkerType.START -> editStart = latLng
                                ClusterMarkerType.END -> editEnd = latLng
                                ClusterMarkerType.DISTANCE -> editApex = latLng
                                ClusterMarkerType.ALTITUDE_MIN -> editMinAlt = latLng
                                ClusterMarkerType.ALTITUDE_MAX -> editMaxAlt = latLng
                                null -> Unit
                            }
                        }
                    }
                ),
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
                                resetFingerprintEdits()
                            } else {
                                onBack()
                            }
                        },
                        onRename = { showEditDialog = true },
                        onSplit = { showSplitSheet = true },
                        onEditFingerprint = {
                            isEditingFingerprint = true
                            selectedEditMarkerType = ClusterMarkerType.START
                        },
                        onSaveFingerprint = {
                            viewModel.updateClusterFingerprint(
                                cluster,
                                editStart,
                                editEnd,
                                editApex,
                                editMinAlt,
                                editMaxAlt
                            )
                            isEditingFingerprint = false
                            selectedEditMarkerType = null
                        },
                        onDeleteRequest = { showDeleteConfirmation = true },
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
                    ClusterHeatmapOverlays(
                        isLoading = mapState.isLoading,
                        isEditingFingerprint = isEditingFingerprint,
                        selectedEditMarkerType = selectedEditMarkerType,
                        apexLabel = labels.apex,
                        isPointToPoint = isPointToPoint,
                        enabledMarkerTypes = enabledMarkerTypes,
                        onToggleMarkerType = { viewModel.toggleMarkerType(it) }
                    )
                },
                mapContent = {
                    if (isSplitPreviewActive) {
                        splitVariantPaths.forEach { variantPath ->
                            path(variantPath, alpha = SPLIT_VARIANT_ALPHA)
                        }
                    } else {
                        heatmap(
                            allPaths = mapState.heatmapPaths,
                            opacity = heatmapOpacity,
                            colorLut = ThermalColorLut.CLASSIC_BLUE,
                            normalizeCorridors = false,
                            useClassicStepIntensity = true
                        )
                        linkedRoute?.let { route ->
                            path(route.toMapRoute().copy(isSelected = true), alpha = 1.0f)
                        }
                        mapState.tracks.forEach { track ->
                            path(track, alpha = MEMBER_TRACK_ALPHA, onPathClick = { id ->
                                if (!isEditingFingerprint) {
                                    viewModel.selectWorkoutForPeek(id)
                                }
                            })
                        }
                        if (!isEditingFingerprint) {
                            markers(filteredMemberMarkers)
                        }
                    }
                    markers(fingerprintMarkers)
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    BackHandler {
        when {
            showSplitSheet -> {
                showSplitSheet = false
                viewModel.closeSplitPreview()
            }
            peekedWorkoutDataWithTrack != null -> viewModel.clearPeekSelection()
            isEditingFingerprint -> resetFingerprintEdits()
            else -> onBack()
        }
    }
}

private data class ClusterMarkerLabels(
    val start: String,
    val end: String,
    val apex: String,
    val minAlt: String,
    val maxAlt: String
)

private data class FingerprintEditMarkersState(
    val editStart: LatLng,
    val editEnd: LatLng,
    val editApex: LatLng,
    val editMinAlt: LatLng?,
    val editMaxAlt: LatLng?,
    val onUpdateStart: (LatLng) -> Unit,
    val onUpdateEnd: (LatLng) -> Unit,
    val onUpdateApex: (LatLng) -> Unit,
    val onUpdateMinAlt: (LatLng) -> Unit,
    val onUpdateMaxAlt: (LatLng) -> Unit,
    val onSelectMarker: (ClusterMarkerType) -> Unit
)

private fun buildFingerprintMarkers(
    enabledMarkerTypes: Set<ClusterMarkerType>,
    isEditingFingerprint: Boolean,
    labels: ClusterMarkerLabels,
    descriptorsByType: Map<ClusterMarkerType, BitmapDescriptor?>,
    editState: FingerprintEditMarkersState
): List<LocationMarker> = buildFingerprintMarkerSpecs(editState, labels, isEditingFingerprint)
    .filter { it.type in enabledMarkerTypes }
    .map { spec ->
        LocationMarker(
            position = spec.position,
            iconResId = spec.iconResId,
            title = spec.title,
            iconDescriptor = descriptorsByType[spec.type],
            draggable = isEditingFingerprint,
            onDragEnd = spec.onDrag,
            onClick = {
                if (isEditingFingerprint) {
                    editState.onSelectMarker(spec.type)
                    true
                } else {
                    false
                }
            }
        )
    }

private fun buildFingerprintMarkerSpecs(
    editState: FingerprintEditMarkersState,
    labels: ClusterMarkerLabels,
    isEditingFingerprint: Boolean
): List<FingerprintMarkerSpec> = listOfNotNull(
    FingerprintMarkerSpec(
        ClusterMarkerType.START, editState.editStart, R.drawable.control_start,
        labels.start, TTColor.StartPoint, editState.onUpdateStart
    ),
    FingerprintMarkerSpec(
        ClusterMarkerType.END, editState.editEnd, R.drawable.control_stop,
        labels.end, TTColor.EndPoint, editState.onUpdateEnd
    ),
    FingerprintMarkerSpec(
        ClusterMarkerType.DISTANCE, editState.editApex, R.drawable.ic_distance,
        labels.apex, TTColor.ApexPoint, editState.onUpdateApex
    ),
    (editState.editMinAlt ?: if (isEditingFingerprint) editState.editStart else null)?.let { pos ->
        FingerprintMarkerSpec(
            ClusterMarkerType.ALTITUDE_MIN, pos, R.drawable.ic_altitude_min,
            labels.minAlt, TTColor.MinAltitude, editState.onUpdateMinAlt
        )
    },
    (editState.editMaxAlt ?: if (isEditingFingerprint) editState.editApex else null)?.let { pos ->
        FingerprintMarkerSpec(
            ClusterMarkerType.ALTITUDE_MAX, pos, R.drawable.ic_altitude_max,
            labels.maxAlt, TTColor.MaxAltitude, editState.onUpdateMaxAlt
        )
    }
)

private data class FingerprintMarkerSpec(
    val type: ClusterMarkerType,
    val position: LatLng,
    val iconResId: Int,
    val title: String,
    val color: Color,
    val onDrag: (LatLng) -> Unit
)

@Composable
private fun ClusterHeatmapDialogsHost(
    cluster: WorkoutCluster,
    viewModel: WorkoutClustersViewModel,
    showSplitSheet: Boolean,
    onDismissSplitSheet: () -> Unit,
    showEditDialog: Boolean,
    onDismissEditDialog: () -> Unit,
    showDeleteConfirmation: Boolean,
    onDismissDeleteConfirmation: () -> Unit,
    onClusterDeleted: () -> Unit,
    workoutToMove: WorkoutData?,
    onClearWorkoutToMove: () -> Unit
) {
    if (showSplitSheet) {
        WorkoutClusterSplitSheet(cluster = cluster, viewModel = viewModel, onDismiss = onDismissSplitSheet)
    }
    if (showEditDialog) {
        EditWorkoutClusterIdentityDialog(
            cluster = cluster,
            onConfirm = { newName, newSportId, hasCounter ->
                viewModel.updateClusterIdentity(cluster, newName, newSportId, hasCounter)
                onDismissEditDialog()
            },
            onDismiss = onDismissEditDialog
        )
    }
    if (showDeleteConfirmation) {
        ClusterDeleteConfirmationDialog(
            onConfirm = {
                viewModel.deleteCluster(cluster)
                onDismissDeleteConfirmation()
                onClusterDeleted()
            },
            onDismiss = onDismissDeleteConfirmation
        )
    }
    if (workoutToMove != null) {
        ClusterMoveWorkoutSelectionDialog(
            workoutToMove = workoutToMove,
            viewModel = viewModel,
            onClearWorkoutToMove = onClearWorkoutToMove
        )
    }
}

@Composable
private fun ClusterDeleteConfirmationDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.cluster_delete_title)) },
        text = { Text(stringResource(R.string.cluster_delete_message)) },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = onConfirm,
                text = stringResource(R.string.delete)
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun ClusterMoveWorkoutSelectionDialog(
    workoutToMove: WorkoutData,
    viewModel: WorkoutClustersViewModel,
    onClearWorkoutToMove: () -> Unit
) {
    val candidates by produceState<List<Pair<WorkoutCluster, Double>>?>(
        initialValue = null,
        key1 = workoutToMove
    ) {
        value = viewModel.loadCandidateClustersForWorkout(workoutToMove)
    }
    val sportMetadataById by viewModel.sportMetadataById.collectAsStateWithLifecycle()
    WorkoutClusterSelectionDialog(
        title = stringResource(R.string.cluster_move_workout_title),
        candidates = candidates.orEmpty(),
        isLoadingCandidates = candidates == null,
        onSelect = { target ->
            viewModel.moveWorkout(workoutToMove, target.id)
            onClearWorkoutToMove()
            viewModel.clearPeekSelection()
        },
        onDismiss = onClearWorkoutToMove,
        sportNameResolver = { sportMetadataById[it]?.sportName.orEmpty() },
        bSportTypeResolver = { sportMetadataById[it]?.bSportType ?: BSportType.UNKNOWN },
        onCreateNew = if (workoutToMove.startLatLng != null && workoutToMove.endLatLng != null) {
            {
                viewModel.createNewClusterFromWorkout(workoutToMove)
                onClearWorkoutToMove()
                viewModel.clearPeekSelection()
            }
        } else {
            null
        },
        onUnassign = if (workoutToMove.clusterId > 0) {
            {
                viewModel.unassignWorkout(workoutToMove)
                onClearWorkoutToMove()
                viewModel.clearPeekSelection()
            }
        } else {
            null
        }
    )
}

@Composable
private fun ClusterPeekSheetContent(
    peeked: WorkoutDataWithTrack?,
    maxSheetHeight: Dp,
    aftermathUIState: AftermathMapUIState?,
    enabledTrackTypes: Set<TrackType>,
    trackOnMapViewModel: TrackOnMapAftermathViewModel?,
    onChangeCluster: (WorkoutData) -> Unit,
    onEditWorkout: ((Long) -> Unit)?
) {
    val workoutData = peeked?.workoutData
    if (peeked == null || workoutData == null) {
        Spacer(modifier = Modifier.height(1.dp))
        return
    }
    val state = aftermathUIState?.takeIf { it.loadedWorkoutId == workoutData.id } ?: AftermathMapUIState()
    val fallbackTracks = listOf(MapTrack(workoutData.id, TrackType.BEST, workoutData.bSportType, peeked.trackPoints))
    Box(modifier = Modifier.fillMaxWidth().height(maxSheetHeight)) {
        CompositionLocalProvider(LocalSingleSourceNames provides state.singleSourceNames) {
            TrackOnMapScreen(
                workoutData = workoutData,
                tracks = state.tracks.ifEmpty { fallbackTracks },
                availableTrackTypes = state.availableTrackTypes.ifEmpty { setOf(TrackType.BEST) },
                segments = state.segments,
                routes = state.routes,
                markers = state.markers.ifEmpty { peeked.markers },
                climbs = state.climbs,
                knownLocations = state.knownLocations,
                enabledTrackTypes = enabledTrackTypes,
                onToggleTrackType = { trackOnMapViewModel?.toggleTrackTypeEnabled(it) },
                showTechnicalTracks = true,
                modifier = Modifier.fillMaxSize(),
                useStatusBarsPadding = false,
                onChangeCluster = { onChangeCluster(workoutData) },
                onEditWorkout = onEditWorkout,
                hrZoneDistribution = state.hrZoneDistribution,
                powerZoneDistribution = state.powerZoneDistribution,
                gradeZoneDistribution = state.gradeZoneDistribution,
                workoutMmpSnapshot = state.workoutMmpSnapshot,
                athleteWeightKg = state.athleteWeightKg,
                onToggleExcludeFromPrs = trackOnMapViewModel?.let { vm -> vm::toggleExcludeFromPrs },
                onDismissSoftPowerAnomaly = trackOnMapViewModel?.let { vm -> vm::dismissSoftPowerAnomaly },
                hrZoneThresholds = state.hrThresholds,
                powerZoneThresholds = state.powerThresholds,
                recentSessions = state.recentSessions,
                isSmoothedStream = state.isSmoothedHrvStream,
                onUpdateFtp = trackOnMapViewModel?.let { vm -> { vm.updateFtp(it) } },
                onUpdatePowerThresholds = trackOnMapViewModel?.let { vm ->
                    { ftp, lt1 -> vm.updateFtp(ftp, lt1PowerWatts = lt1) }
                },
                onUpdateHrZones = trackOnMapViewModel?.let { vm -> { t1, t2 -> vm.updateHrZones(t1, t2) } },
                telemetryPath = state.telemetryPath,
                hrvTelemetryPath = state.hrvTelemetryPath,
                hrvDurabilityResult = state.hrvDurabilityResult,
                multiSensorOverlays = state.multiSensorOverlays,
                activityCarriageTimeline = state.activityCarriageTimeline
            )
        }
    }
}

@Composable
private fun BoxScope.ClusterHeatmapOverlays(
    isLoading: Boolean,
    isEditingFingerprint: Boolean,
    selectedEditMarkerType: ClusterMarkerType?,
    apexLabel: String,
    isPointToPoint: Boolean,
    enabledMarkerTypes: Set<ClusterMarkerType>,
    onToggleMarkerType: (ClusterMarkerType) -> Unit
) {
    if (isLoading) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = LOADING_SCRIM_ALPHA)),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
    }
    if (isEditingFingerprint && selectedEditMarkerType != null) {
        ClusterEditMarkerPromptPill(
            selectedEditMarkerType = selectedEditMarkerType,
            apexLabel = apexLabel,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
        )
    }
    ClusterMarkerVisibilityOverlayButton(
        isPointToPoint = isPointToPoint,
        enabledMarkerTypes = enabledMarkerTypes,
        onToggleMarkerType = onToggleMarkerType
    )
}

@Composable
private fun ClusterEditMarkerPromptPill(
    selectedEditMarkerType: ClusterMarkerType,
    apexLabel: String,
    modifier: Modifier = Modifier
) {
    val (label, iconRes, color) = when (selectedEditMarkerType) {
        ClusterMarkerType.START -> Triple(stringResource(R.string.start), R.drawable.control_start, TTColor.StartPoint)
        ClusterMarkerType.END -> Triple(stringResource(R.string.end), R.drawable.control_stop, TTColor.EndPoint)
        ClusterMarkerType.DISTANCE -> Triple(apexLabel, R.drawable.ic_distance, TTColor.ApexPoint)
        ClusterMarkerType.ALTITUDE_MIN -> Triple(
            stringResource(R.string.marker_min_altitude),
            R.drawable.ic_altitude_min,
            TTColor.MinAltitude
        )
        ClusterMarkerType.ALTITUDE_MAX -> Triple(
            stringResource(R.string.marker_max_altitude),
            R.drawable.ic_altitude_max,
            TTColor.MaxAltitude
        )
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
        shadowElevation = 6.dp,
        tonalElevation = 2.dp,
        border = BorderStroke(1.5.dp, color)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = color
            )
            Text(
                text = stringResource(R.string.cluster_manual_tap_map_format, label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ClusterMarkerVisibilityOverlayButton(
    isPointToPoint: Boolean,
    enabledMarkerTypes: Set<ClusterMarkerType>,
    onToggleMarkerType: (ClusterMarkerType) -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize().padding(top = 76.dp, end = 16.dp),
        contentAlignment = Alignment.TopEnd
    ) {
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
                        tint = if (enabledMarkerTypes.isNotEmpty()) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = TTAlpha.Disabled)
                        }
                    )
                }
            }
            DropdownMenu(expanded = showMarkerMenu, onDismissRequest = { showMarkerMenu = false }) {
                ClusterMarkerType.entries.forEach { type ->
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = type in enabledMarkerTypes, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Text(text = clusterMarkerTypeMenuLabel(type, isPointToPoint))
                            }
                        },
                        onClick = { onToggleMarkerType(type) }
                    )
                }
            }
        }
    }
}

@Composable
private fun clusterMarkerTypeMenuLabel(type: ClusterMarkerType, isPointToPoint: Boolean): String = when (type) {
    ClusterMarkerType.DISTANCE -> stringResource(
        if (isPointToPoint) R.string.route_apex else R.string.marker_max_distance
    )
    ClusterMarkerType.START -> stringResource(R.string.marker_start)
    ClusterMarkerType.END -> stringResource(R.string.marker_end)
    ClusterMarkerType.ALTITUDE_MIN -> stringResource(R.string.marker_min_altitude)
    ClusterMarkerType.ALTITUDE_MAX -> stringResource(R.string.marker_max_altitude)
}

/**
 * Resolves whether the visual drag handle should be rendered for the workout peek bottom sheet (REQ-UI-221, ATT-5564).
 */
internal fun shouldShowWorkoutPeekDragHandle(
    hasPeekedWorkout: Boolean,
    isEditingFingerprint: Boolean
): Boolean = hasPeekedWorkout && !isEditingFingerprint
