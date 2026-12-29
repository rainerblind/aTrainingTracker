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

package com.atrainingtracker.trainingtracker.ui.aftermath.periodlist

import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import com.atrainingtracker.trainingtracker.ui.components.core.BottomSheetDesign
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.atrainingtracker.trainingtracker.ui.map.LocalSingleSourceNames
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.android.gms.maps.model.LatLng
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.AltitudeFormatter
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter
import com.atrainingtracker.trainingtracker.helpers.combineAndShare
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataWithTrack
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.TrackOnMapAftermathViewModel
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodMapScreen(
    summary: PeriodSummary,
    mapState: PeriodMapState, // ATT-440: Adoption of discrete MapState
    enabledMarkerTypes: Set<PeriodMarkerType>,
    onToggleMarkerType: (PeriodMarkerType) -> Unit,
    onWorkoutClick: (Long) -> Unit,
    peekedWorkoutDataWithTrack: WorkoutDataWithTrack?,
    clearPeekSelection: () -> Unit,
    onBack: () -> Unit,
    onEditWorkout: ((Long) -> Unit)? = null,
    onSelectRegion: ((String?) -> Unit)? = null,
    trackOnMapViewModel: TrackOnMapAftermathViewModel? = null
) {
    val aftermathUIState = trackOnMapViewModel?.uiState?.collectAsState()?.value
    val enabledTrackTypes = trackOnMapViewModel?.enabledTrackTypes?.collectAsState()?.value ?: setOf(TrackType.BEST)
    val peekedWorkout = peekedWorkoutDataWithTrack?.workoutData
    LaunchedEffect(peekedWorkout?.id, trackOnMapViewModel) {
        if (peekedWorkout != null) {
            trackOnMapViewModel?.loadAftermathData(peekedWorkout)
        }
    }
    val df = DistanceFormatter()
    val tf = TimeFormatter()
    val af = AltitudeFormatter()

    // Result DTO for filtering (to avoid Quadruple or component ambiguity)
    data class FilteredMapContent(
        val workouts: Map<Long, String>,
        val paths: Map<Long, List<LatLng>>,
        val anchorMarkers: List<PeriodPeakMarker>,
        val memberMarkers: List<PeriodPeakMarker>,
        val memberTracks: List<MapTrack>,
        val heatmapPaths: List<List<LatLng>>
    )

    // Master Sport Filter Authority (ATT-4935 / REQ-PER-024.5e):
    // summary and mapState are slaved to PeriodsViewModel.selectedSports.
    val filteredContent = remember(summary, mapState.memberMarkers, mapState.tracks, mapState.workoutIdToHeatmapPathMap, enabledMarkerTypes) {
        val workouts = summary.workoutIdToPolylineMap
        val paths = summary.workoutIdToPathMap

        val anchorMarkers = summary.extremaMarkers.filter { marker ->
            enabledMarkerTypes.contains(marker.markerType)
        }

        // REQ-PER-012 / REQ-PER-021: Adaptive Layering Invariant
        // When active workouts exceed MAX_PERIOD_VECTOR_TRACKS, suppress member vector tracks
        // and member markers in favor of the raster Heatmap to prevent OOM / ANR.
        val isAdaptiveLayering = summary.totalWorkouts > MAX_PERIOD_VECTOR_TRACKS ||
                mapState.workoutIdToHeatmapPathMap.size > MAX_PERIOD_VECTOR_TRACKS

        val memberMarkers = if (isAdaptiveLayering) {
            emptyList()
        } else {
            mapState.memberMarkers.filter { marker ->
                enabledMarkerTypes.contains(marker.markerType)
            }
        }

        val memberTracks = if (isAdaptiveLayering) {
            emptyList()
        } else {
            if (mapState.tracks.isNotEmpty()) {
                mapState.tracks
            } else {
                // Adaptive on-the-fly generation when filtered count <= MAX_PERIOD_VECTOR_TRACKS
                workouts.keys.mapNotNull { id ->
                    val pts = mapState.workoutIdToHeatmapPathMap[id] ?: return@mapNotNull null
                    val sport = summary.workoutIdToSportMap[id] ?: BSportType.UNKNOWN
                    MapTrack(
                        id = id,
                        type = TrackType.BEST,
                        bSportType = sport,
                        path = pts.map { PathPoint(0.0, it, 0.0) },
                        isVisible = true
                    )
                }
            }
        }

        val heatmapPaths = mapState.workoutIdToHeatmapPathMap.values.toList()
        
        FilteredMapContent(workouts, paths, anchorMarkers, memberMarkers, memberTracks, heatmapPaths)
    }

    // Prepare Map data for the TrackOnMapScreen
    val peekedTracks = remember(peekedWorkoutDataWithTrack) {
        peekedWorkoutDataWithTrack?.workoutData?.let { workoutData ->
            listOf(
                MapTrack(
                    id = workoutData.id,
                    type = TrackType.BEST,
                    bSportType = workoutData.bSportType,
                    path = peekedWorkoutDataWithTrack.trackPoints
                )
            )
        } ?: emptyList()
    }

    val scaffoldState = rememberBottomSheetScaffoldState(
        bottomSheetState = rememberStandardBottomSheetState(skipHiddenState = false)
    )

    // 2. Control sheet expansion when a workout is tapped
    LaunchedEffect(peekedWorkoutDataWithTrack) {
        if (peekedWorkoutDataWithTrack != null) {
            scaffoldState.bottomSheetState.partialExpand()
        } else {
            scaffoldState.bottomSheetState.hide()
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // This layer will "record" the stats header
    val statsGraphicsLayer = rememberGraphicsLayer()

    // We need a reference to trigger the map snapshot
    var mapSnapshotTrigger by remember { mutableStateOf(false) }

    val navBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val maxSheetHeight = maxHeight - statusBarHeight

        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetShape = BottomSheetDesign.SheetShape,
            sheetContainerColor = MaterialTheme.colorScheme.surface,
            sheetShadowElevation = BottomSheetDesign.SheetShadowElevation,
            sheetTonalElevation = BottomSheetDesign.SheetTonalElevation,
            sheetPeekHeight = if (peekedWorkoutDataWithTrack != null) BottomSheetDesign.PeekHeightWorkout + navBarHeight else 0.dp,
            sheetDragHandle = null,
            sheetContent = {
                if (peekedWorkoutDataWithTrack != null) {
                    Box(modifier = Modifier.fillMaxWidth().height(maxSheetHeight)) {
                        peekedWorkoutDataWithTrack.workoutData?.let { workoutData ->
                            val activeAftermathState = aftermathUIState?.takeIf { it.loadedWorkoutId == workoutData.id }
                            val singleSources = activeAftermathState?.singleSourceNames ?: emptyMap()
                            CompositionLocalProvider(LocalSingleSourceNames provides singleSources) {
                            TrackOnMapScreen(
                                workoutData = workoutData,
                                tracks = activeAftermathState?.tracks?.ifEmpty { peekedTracks } ?: peekedTracks,
                                availableTrackTypes = activeAftermathState?.availableTrackTypes ?: setOf(TrackType.BEST),
                                segments = activeAftermathState?.segments ?: emptyList(),
                                routes = activeAftermathState?.routes ?: emptyList(),
                                markers = activeAftermathState?.markers ?: emptyList(),
                                climbs = activeAftermathState?.climbs ?: emptyList(),
                                knownLocations = activeAftermathState?.knownLocations ?: emptyList(),
                                enabledTrackTypes = enabledTrackTypes,
                                onToggleTrackType = { trackOnMapViewModel?.toggleTrackTypeEnabled(it) },
                                showTechnicalTracks = true,
                                modifier = Modifier.fillMaxSize(),
                                useStatusBarsPadding = false,
                                onClusterClick = { clusterId ->
                                    WorkoutNavigationEvents.triggerCluster(clusterId)
                                },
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
        ) { innerPadding ->
            Column(modifier = Modifier.fillMaxSize()) {
                // 1. HEADER (Stats) - Wrapped in GraphicsLayer for sharing
                Surface(
                    modifier = Modifier
                        .statusBarsPadding()
                        .drawWithContent {
                            statsGraphicsLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(statsGraphicsLayer)
                        }
                ) {
                Column(
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 8.dp)
                ) {
                    // PERIOD HEADER
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = summary.periodLabel,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = summary.getLocalizedDateRange(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_time_active),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = TTAlpha.Medium)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = tf.format_with_units(summary.totalDurationSec),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = pluralStringResource(
                                    R.plurals.workout_periods__workouts,
                                    summary.totalWorkouts,
                                    summary.totalWorkouts
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (summary.sportStats.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                    }

                    // SPORT SPECIFIC BREAKDOWN
                    summary.sportStats.entries.forEachIndexed { index, entry ->
                        val (sport, stats) = entry
                        Box {
                            SportStatsRow(
                                bSportType = sport,
                                stats = stats,
                                df = df, tf = tf, af = af,
                                onClick = {},
                                onLongestWorkoutClick = { onWorkoutClick(it) }
                            )
                        }
                        if (index < summary.sportStats.size - 1) {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }
            }


            // 2. INTERACTIVE MAP WITH OVERLAYED BUTTON
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                InteractivePeriodMap(
                    summary = summary.copy(
                        workoutIdToPolylineMap = filteredContent.workouts,
                        workoutIdToPathMap = filteredContent.paths,
                        extremaMarkers = if (peekedWorkoutDataWithTrack != null) {
                            filteredContent.anchorMarkers.filter { it.workoutId == peekedWorkoutDataWithTrack.workoutData?.id }
                        } else {
                            emptyList()
                        }
                    ),
                    mapState = mapState,
                    memberMarkers = if (peekedWorkoutDataWithTrack != null) {
                        filteredContent.memberMarkers.filter { it.workoutId == peekedWorkoutDataWithTrack.workoutData?.id }
                    } else {
                        emptyList()
                    },
                    memberTracks = peekedTracks,
                    heatmapPaths = filteredContent.heatmapPaths,
                    onWorkoutClick = onWorkoutClick,
                    modifier = Modifier.fillMaxSize(),
                    shouldTakeSnapshot = mapSnapshotTrigger,
                    onSnapshotReady = { mapBitmap ->
                        scope.launch {
                            val headerBitmap = statsGraphicsLayer.toImageBitmap().asAndroidBitmap()
                            combineAndShare(context, headerBitmap, mapBitmap)
                            mapSnapshotTrigger = false
                        }
                    },
                )

                // REGION SWITCHER CHIPS (Top Row) - ATT-1151
                if (mapState.regions.size > 1) {
                    val totalPeriodWorkouts = remember(mapState.regions) {
                        mapState.regions.sumOf { it.workoutCount }
                    }
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 12.dp, end = 12.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        mapState.regions.forEachIndexed { index, region ->
                            val isSelected = mapState.selectedRegionId == region.id
                            val label = if (region.isPrimary) {
                                if (!region.placeName.isNullOrBlank()) {
                                    stringResource(
                                        R.string.workout_periods__primary_named_region_format,
                                        region.placeName,
                                        region.workoutCount
                                    )
                                } else {
                                    stringResource(
                                        R.string.workout_periods__primary_region_format,
                                        index + 1,
                                        region.workoutCount
                                    )
                                }
                            } else {
                                if (!region.placeName.isNullOrBlank()) {
                                    stringResource(
                                        R.string.workout_periods__named_region_format,
                                        region.placeName,
                                        region.workoutCount
                                    )
                                } else {
                                    stringResource(
                                        R.string.workout_periods__region_format,
                                        index + 1,
                                        region.workoutCount
                                    )
                                }
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = { onSelectRegion?.invoke(region.id) },
                                label = {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = TTAlpha.Overlay),
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }

                        // "All Regions" Option
                        val isAllSelected = mapState.selectedRegionId == null
                        FilterChip(
                            selected = isAllSelected,
                            onClick = { onSelectRegion?.invoke(null) },
                            label = {
                                Text(
                                    text = stringResource(
                                        R.string.workout_periods__all_regions_format,
                                        totalPeriodWorkouts
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = TTAlpha.Overlay),
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }

                // OVERLAY BUTTONS (Top End)
                // When regions are present, buttons move downwards below the complete upper region chips row
                val buttonsTopPadding = if (mapState.regions.size > 1) 64.dp else 16.dp
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 16.dp, top = buttonsTopPadding, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // FLOATING SHARE BUTTON
                    Surface(
                        onClick = { if (!mapSnapshotTrigger) mapSnapshotTrigger = true },
                        modifier = Modifier.size(44.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = TTAlpha.Overlay),
                        shadowElevation = 6.dp,
                        tonalElevation = 2.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (mapSnapshotTrigger) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = stringResource(R.string.share),
                                    modifier = Modifier.size(22.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // MARKER DROPDOWN BUTTON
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
                            PeriodMarkerType.entries.forEach { type ->
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(
                                                checked = enabledMarkerTypes.contains(type),
                                                onCheckedChange = null
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = when(type) {
                                                    PeriodMarkerType.ALTITUDE -> stringResource(R.string.marker_max_altitude)
                                                    PeriodMarkerType.DISTANCE -> stringResource(R.string.marker_max_distance)
                                                    PeriodMarkerType.START -> stringResource(R.string.marker_start)
                                                    PeriodMarkerType.END -> stringResource(R.string.marker_end)
                                                }
                                            )
                                        }
                                    },
                                    onClick = { onToggleMarkerType(type) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }

    // Handle Back Press to remove the peeked workout or return to list
    BackHandler() {
        if (peekedWorkoutDataWithTrack != null) {
            clearPeekSelection()
        }
        else {
            onBack()
        }
    }
}
