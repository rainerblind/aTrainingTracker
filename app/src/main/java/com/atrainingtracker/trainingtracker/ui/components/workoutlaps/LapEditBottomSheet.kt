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

package com.atrainingtracker.trainingtracker.ui.components.workoutlaps

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.components.MetricItem
import com.atrainingtracker.trainingtracker.ui.components.MetricLayout
import com.atrainingtracker.trainingtracker.ui.map.CleanupMapView
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsUnavailablePlaceholder
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsWarmingUpPlaceholder
import com.atrainingtracker.trainingtracker.ui.map.MapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.rememberGoogleMapsReadinessState
import com.atrainingtracker.trainingtracker.ui.map.LapSegmentUtils
import com.atrainingtracker.trainingtracker.ui.map.DarkMapAntiFlashOverlay
import com.atrainingtracker.trainingtracker.ui.map.createSensorMarker
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseTileOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmAttributionOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import com.atrainingtracker.trainingtracker.util.NumericalEncodingUtils
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.PolyUtil
import com.google.maps.android.compose.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Modal bottom sheet for inspecting and editing individual lap details (ATT-511).
 *
 * Behavior:
 * 1. Initial popup height matches the edit controls exactly: the bottom of the comments/description
 *    text field aligns with the top of the navigation bar, and the map is not shown initially.
 * 2. Swiping the popup upwards smoothly expands it up to the status bar, revealing the map segment.
 * 3. Swiping downwards collapses it back to the initial height, or dismisses when swiped down further.
 * 4. Cancel & Store action buttons are positioned above the sequential (< Previous / Next >) navigation row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LapEditBottomSheet(
    workoutData: WorkoutData,
    initialLapNr: Long,
    onDismissRequest: () -> Unit,
    onSaveLap: (lapNr: Long, name: String?, description: String?) -> Unit,
    modifier: Modifier = Modifier,
    isPlayServiceAvailable: Boolean = true,
    onMoveBoundaryClick: ((boundaryLapNr: Long) -> Unit)? = null,
    onDeleteLapClick: ((boundaryLapNr: Long) -> Unit)? = null
) {
    val laps = workoutData.laps
    if (laps.isEmpty()) return

    var currentLapNr by rememberSaveable { mutableLongStateOf(initialLapNr) }
    val currentLap = laps.find { it.lapNr == currentLapNr } ?: laps.first()
    val currentIndex = laps.indexOf(currentLap).coerceAtLeast(0)
    val totalLaps = laps.size
    val lapDisplayIndex = currentIndex + 1

    val draftEdits = remember(workoutData.id) { mutableStateMapOf<Long, Pair<String, String>>() }
    var nameText by remember(currentLapNr) {
        mutableStateOf(draftEdits[currentLapNr]?.first ?: (currentLap.name ?: ""))
    }
    var descriptionText by remember(currentLapNr) {
        mutableStateOf(draftEdits[currentLapNr]?.second ?: (currentLap.description ?: ""))
    }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    val formatters = LocalMetricFormatter.current
    val isRunningSport = (workoutData.bSportType == BSportType.RUN)

    fun stashCurrentDraft() {
        val origName = (currentLap.name ?: "").trim()
        val origDesc = (currentLap.description ?: "").trim()
        if (nameText.trim() != origName || descriptionText.trim() != origDesc) {
            draftEdits[currentLap.lapNr] = nameText to descriptionText
        } else {
            draftEdits.remove(currentLap.lapNr)
        }
    }

    fun commitAllDrafts() {
        stashCurrentDraft()
        if (draftEdits.isEmpty()) {
            val cleanName = nameText.trim().ifEmpty { null }
            val cleanDesc = descriptionText.trim().ifEmpty { null }
            onSaveLap(currentLap.lapNr, cleanName, cleanDesc)
        } else {
            val validLapNrs = laps.mapTo(mutableSetOf()) { it.lapNr }
            draftEdits.forEach { (lapNr, pair) ->
                if (lapNr in validLapNrs) {
                    onSaveLap(
                        lapNr,
                        pair.first.trim().ifEmpty { null },
                        pair.second.trim().ifEmpty { null }
                    )
                }
            }
        }
    }

    val coroutineScope = rememberCoroutineScope()
    var isClosing by remember { mutableStateOf(false) }
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)

    Dialog(
        onDismissRequest = {
            if (!isClosing) {
                isClosing = true
                currentOnDismissRequest()
            }
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        // Inherit enclosing MaterialTheme (Light/Dark/AMOLED) without clobbering host window colors (REQ-UI-2816.2)
        val density = LocalDensity.current
        val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
        val navBarBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            val screenHeightPx = constraints.maxHeight.toFloat()
            val offsetY = remember { Animatable(screenHeightPx) }
            var editControlsHeightPx by remember { mutableFloatStateOf(0f) }
            var dragHandleHeightPx by remember { mutableFloatStateOf(0f) }
            val topPaddingPx = with(density) { 4.dp.toPx() }

            // Partial offset: height from top such that the bottom of the comments text field
            // aligns exactly with the top of the navigation bar.
            val totalEditControlsHeightPx = dragHandleHeightPx + topPaddingPx + editControlsHeightPx
            val partialOffset = if (editControlsHeightPx > 0f && dragHandleHeightPx > 0f) {
                (screenHeightPx - navBarBottomPx - totalEditControlsHeightPx).coerceAtLeast(statusBarTopPx)
            } else {
                screenHeightPx
            }
            val expandedOffset = statusBarTopPx
            val hiddenOffset = screenHeightPx

            var isExpanded by remember { mutableStateOf(false) }

            // Animate sheet into view and keep synced with measured partialOffset
            LaunchedEffect(partialOffset, isExpanded) {
                if (!isClosing && partialOffset < screenHeightPx) {
                    if (isExpanded) {
                        offsetY.animateTo(
                            targetValue = expandedOffset,
                            animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing)
                        )
                    } else {
                        offsetY.animateTo(
                            targetValue = partialOffset,
                            animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing)
                        )
                    }
                }
            }

            fun animateDismiss() {
                if (!isClosing) {
                    isClosing = true
                    coroutineScope.launch {
                        offsetY.animateTo(
                            targetValue = hiddenOffset,
                            animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing)
                        )
                        currentOnDismissRequest()
                    }
                }
            }

            BackHandler(enabled = true) {
                if (isExpanded) {
                    coroutineScope.launch {
                        isExpanded = false
                        offsetY.animateTo(partialOffset, animationSpec = tween(250))
                    }
                } else {
                    animateDismiss()
                }
            }

            // Scrim: darkens as sheet rises
            val scrimAlpha = if (hiddenOffset > partialOffset) {
                (0.4f * ((hiddenOffset - offsetY.value) / (hiddenOffset - partialOffset)).coerceIn(0f, 1f))
            } else 0f

            val currentAnimateDismiss by rememberUpdatedState(::animateDismiss)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = scrimAlpha))
                    .pointerInput(Unit) {
                        detectTapGestures {
                            currentAnimateDismiss()
                        }
                    }
            )

            // Sheet Draggable state
            val draggableState = rememberDraggableState { delta ->
                coroutineScope.launch {
                    val newOffset = (offsetY.value + delta).coerceIn(expandedOffset, hiddenOffset)
                    offsetY.snapTo(newOffset)
                }
            }

            fun handleDragEnd(velocity: Float = 0f) {
                coroutineScope.launch {
                    val currentVal = offsetY.value
                    val midPoint = (partialOffset + expandedOffset) / 2f
                    if (velocity < -800f) {
                        // Strong swipe upwards -> expand
                        isExpanded = true
                        offsetY.animateTo(expandedOffset, animationSpec = tween(250, easing = FastOutSlowInEasing))
                    } else if (velocity > 800f) {
                        // Strong swipe downwards
                        if (isExpanded && currentVal < partialOffset) {
                            isExpanded = false
                            offsetY.animateTo(partialOffset, animationSpec = tween(250, easing = FastOutSlowInEasing))
                        } else {
                            animateDismiss()
                        }
                    } else {
                        // Position-based snap
                        if (currentVal < midPoint) {
                            isExpanded = true
                            offsetY.animateTo(expandedOffset, animationSpec = tween(250, easing = FastOutSlowInEasing))
                        } else if (currentVal < partialOffset + with(density) { 60.dp.toPx() }) {
                            isExpanded = false
                            offsetY.animateTo(partialOffset, animationSpec = tween(250, easing = FastOutSlowInEasing))
                        } else {
                            animateDismiss()
                        }
                    }
                }
            }

            // Bottom sheet Surface
            Surface(
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, offsetY.value.roundToInt()) }
                    .heightIn(max = with(density) { (screenHeightPx - statusBarTopPx).toDp() })
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = draggableState,
                            orientation = Orientation.Vertical,
                            onDragStopped = { velocity -> handleDragEnd(velocity) }
                        )
                ) {
                    // Top Drag Handle (tappable to toggle, draggable)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { size ->
                                dragHandleHeightPx = size.height.toFloat()
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                coroutineScope.launch {
                                    if (isExpanded) {
                                        isExpanded = false
                                        offsetY.animateTo(partialOffset, animationSpec = tween(250))
                                    } else {
                                        isExpanded = true
                                        offsetY.animateTo(expandedOffset, animationSpec = tween(250))
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        BottomSheetDefaults.DragHandle()
                    }

                    // Main Sheet Content
                    val scrollState = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(scrollState, enabled = isExpanded)
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Section 1 to 6: Edit Controls (Measured for initial partial popup height)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { size ->
                                    editControlsHeightPx = size.height.toFloat()
                                },
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // 1. Top Header: Title
                            Text(
                                text = stringResource(R.string.edit_lap_title, lapDisplayIndex),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            // 2. Action Bar: Cancel & Store (Toggled above sequential navigation row)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { animateDismiss() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = stringResource(R.string.cancel),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Button(
                                    onClick = {
                                        commitAllDrafts()
                                        animateDismiss()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = stringResource(R.string.save),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // 3. Sequential Lap Navigation Bar (< Previous | X / Y | Next >)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (currentIndex > 0) {
                                            stashCurrentDraft()
                                            currentLapNr = laps[currentIndex - 1].lapNr
                                        }
                                    },
                                    enabled = currentIndex > 0,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                                ) {
                                    Icon(Icons.Default.ChevronLeft, contentDescription = null)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.previous_lap),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Text(
                                    text = "$lapDisplayIndex / $totalLaps",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )

                                OutlinedButton(
                                    onClick = {
                                        if (currentIndex < totalLaps - 1) {
                                            stashCurrentDraft()
                                            currentLapNr = laps[currentIndex + 1].lapNr
                                        }
                                    },
                                    enabled = currentIndex < totalLaps - 1,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.next_lap),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(Icons.Default.ChevronRight, contentDescription = null)
                                }
                            }

                            // Move Lap Boundary Action (REQ-UI-450.1 / ATT-908)
                            if (onMoveBoundaryClick != null && totalLaps >= 2) {
                                val boundaryTargetLap = if (currentIndex < totalLaps - 1) currentLap.lapNr else laps[currentIndex - 1].lapNr
                                OutlinedButton(
                                    onClick = {
                                        onMoveBoundaryClick(boundaryTargetLap)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        painter = safePainterResource(R.drawable.ic_lap_move_boundary),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.move_lap_boundary_action),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // Delete / Merge Lap Action (REQ-UI-454.1 / ATT-5482)
                            if (onDeleteLapClick != null && totalLaps >= 2) {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = {
                                        showDeleteConfirmation = true
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    )
                                ) {
                                    Icon(
                                        painter = safePainterResource(R.drawable.ic_delete),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.delete_lap_action),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // 4. Split Metrics Card
                            val speedPaceFormatted = if (isRunningSport) {
                                if (currentLap.speedAverageMps > 0.001) {
                                    formatters.pace.format_with_units(1.0 / currentLap.speedAverageMps)
                                } else {
                                    "--"
                                }
                            } else {
                                formatters.speed.format_with_units(currentLap.speedAverageMps)
                            }

                            OutlinedCard(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceAround
                                ) {
                                    MetricItem(
                                        iconRes = R.drawable.ic_time_active,
                                        label = stringResource(R.string.time_active),
                                        value = formatters.time.format(currentLap.timeTotalS.toLong()),
                                        layout = MetricLayout.VERTICAL,
                                        iconSize = 22.dp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    MetricItem(
                                        iconRes = R.drawable.ic_distance,
                                        label = stringResource(R.string.distance),
                                        value = formatters.distance.format_with_units(currentLap.distanceTotalM),
                                        layout = MetricLayout.VERTICAL,
                                        iconSize = 22.dp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    MetricItem(
                                        iconRes = R.drawable.ic_speed,
                                        label = if (isRunningSport) stringResource(R.string.pace) else stringResource(R.string.speed),
                                        value = speedPaceFormatted,
                                        layout = MetricLayout.VERTICAL,
                                        iconSize = 22.dp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }

                            // 5. Quick-Tag Preset Chips
                            val quickTags = listOf(
                                stringResource(R.string.quick_tag_warmup),
                                stringResource(R.string.quick_tag_interval),
                                stringResource(R.string.quick_tag_recovery),
                                stringResource(R.string.quick_tag_hill_climb),
                                stringResource(R.string.quick_tag_tempo),
                                stringResource(R.string.quick_tag_sprint),
                                stringResource(R.string.quick_tag_cooldown)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                quickTags.forEach { tag ->
                                    val isSelected = (nameText.trim() == tag)
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            nameText = tag
                                        },
                                        label = { Text(text = tag) }
                                    )
                                }
                            }

                            // 6. Text Fields: Name & Description (Comments)
                            OutlinedTextField(
                                value = nameText,
                                onValueChange = { nameText = it },
                                label = { Text(stringResource(R.string.lap_name_label)) },
                                placeholder = { Text(stringResource(R.string.lap_placeholder_format, lapDisplayIndex)) },
                                singleLine = true,
                                trailingIcon = {
                                    if (nameText.isNotEmpty()) {
                                        IconButton(onClick = { nameText = "" }) {
                                            Icon(
                                                imageVector = Icons.Default.Clear,
                                                contentDescription = stringResource(R.string.clear)
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )

                            OutlinedTextField(
                                value = descriptionText,
                                onValueChange = { descriptionText = it },
                                label = { Text(stringResource(R.string.lap_description_label)) },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Navigation bar height spacer ensures the map begins below the bottom of the screen
                        // at the initial partial height, so it is revealed smoothly when swiped up.
                        Spacer(modifier = Modifier.height(with(density) { navBarBottomPx.toDp() }))

                        // Section 7: Map Segment (Always included in popup, revealed when swiped up)
                        if (workoutData.mapPolyline.isNotEmpty()) {
                            val context = LocalContext.current
                            val mapsReadinessState = rememberGoogleMapsReadinessState()
                            val allPoints = remember(workoutData.mapPolyline) {
                                try {
                                    PolyUtil.decode(workoutData.mapPolyline)
                                } catch (e: Exception) {
                                    emptyList()
                                }
                            }
                            val allDistances = remember(workoutData.encodedDistances) {
                                try {
                                    NumericalEncodingUtils.decodeDoubles(workoutData.encodedDistances)
                                } catch (e: Exception) {
                                    emptyList()
                                }
                            }

                            val (startDistM, endDistM) = remember(workoutData.laps, currentLap.lapNr) {
                                LapSegmentUtils.calculateLapDistanceRange(workoutData.laps, currentLap.lapNr)
                            }
                            val lapSegment = remember(allPoints, allDistances, startDistM, endDistM) {
                                LapSegmentUtils.sliceLapSegment(allPoints, allDistances, startDistM, endDistM)
                            }
                            val workoutBounds = remember(allPoints) {
                                LapSegmentUtils.calculateWorkoutBounds(allPoints)
                            }

                            if (allPoints.isNotEmpty()) {
                                OutlinedCard(
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(200.dp)
                                ) {
                                    val isMapsUnavailable = !isPlayServiceAvailable ||
                                        mapsReadinessState == MapsReadinessState.UNAVAILABLE
                                    if (isMapsUnavailable) {
                                        GoogleMapsUnavailablePlaceholder(modifier = Modifier.fillMaxSize())
                                    } else if (mapsReadinessState == MapsReadinessState.WARMING_UP) {
                                        GoogleMapsWarmingUpPlaceholder(modifier = Modifier.fillMaxSize())
                                    } else {
                                        val cameraPositionState = rememberCameraPositionState()
                                        var isMapLoaded by remember { mutableStateOf(false) }
                                        val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                                        val offlineBaseMapState = rememberOfflineBaseMapState(
                                            isDark = isDark,
                                            targetPoints = allPoints,
                                            targetBounds = workoutBounds,
                                            checkTargetCoverage = true,
                                            coveredWhenNoTargetGeometry = false
                                        )

                                        LaunchedEffect(workoutBounds, isMapLoaded) {
                                            if (isMapLoaded && workoutBounds != null) {
                                                try {
                                                    cameraPositionState.animate(
                                                        CameraUpdateFactory.newLatLngBounds(workoutBounds, 70),
                                                        durationMs = 500
                                                    )
                                                } catch (e: Exception) {
                                                    e.rethrowIfCancellation()
                                                    try {
                                                        cameraPositionState.move(
                                                            CameraUpdateFactory.newLatLngBounds(workoutBounds, 70)
                                                        )
                                                    } catch (ignored: Exception) {
                                                        ignored.rethrowIfCancellation()
                                                    }
                                                }
                                            }
                                        }

                                        Box(modifier = Modifier.fillMaxSize()) {
                                            val mapCanvasColor = if (isDark) {
                                                TTColor.DarkMapCanvas
                                            } else {
                                                TTColor.LightMapCanvas
                                            }
                                            GoogleMap(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(mapCanvasColor),
                                                cameraPositionState = cameraPositionState,
                                                mapViewFactory = ::CleanupMapView,
                                                uiSettings = MapUiSettings(
                                                    zoomControlsEnabled = false,
                                                    compassEnabled = false,
                                                    mapToolbarEnabled = false,
                                                    myLocationButtonEnabled = false,
                                                    scrollGesturesEnabled = true,
                                                    zoomGesturesEnabled = true,
                                                    rotationGesturesEnabled = false,
                                                    tiltGesturesEnabled = false
                                                ),
                                                properties = offlineBaseMapState.mapProperties,
                                                onMapLoaded = { isMapLoaded = true }
                                            ) {
                                                OfflineBaseTileOverlay(offlineBaseMapState)
                                                // Full workout polyline in subtle muted color
                                                Polyline(
                                                    points = allPoints,
                                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                                    width = 5f,
                                                    zIndex = 1f
                                                )

                                                // Highlighted active lap segment in vibrant primary color
                                                if (lapSegment.isNotEmpty()) {
                                                    Polyline(
                                                        points = lapSegment,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        width = 10f,
                                                        zIndex = 2f
                                                    )

                                                    lapSegment.firstOrNull()?.let { startPoint ->
                                                        Marker(
                                                            state = remember(startPoint) { MarkerState(position = startPoint) },
                                                            icon = remember { createSensorMarker(context, R.drawable.control_start, TTColor.StartPoint) },
                                                            zIndex = 3f
                                                        )
                                                    }

                                                    lapSegment.lastOrNull()?.let { stopPoint ->
                                                        Marker(
                                                            state = remember(stopPoint) { MarkerState(position = stopPoint) },
                                                            icon = remember { createSensorMarker(context, R.drawable.control_stop, TTColor.EndPoint) },
                                                            zIndex = 3f
                                                        )
                                                    }
                                                }
                                            }
                                            DarkMapAntiFlashOverlay(isMapLoaded = isMapLoaded, isDark = isDark)
                                            OfflineOsmAttributionOverlay(offlineBaseMapState)
                                        }
                                    }
                                }
                            } else {
                                NoGpsTrackCard()
                            }
                        } else {
                            NoGpsTrackCard()
                        }

                        // Navigation bar padding and bottom margin
                        Spacer(modifier = Modifier.navigationBarsPadding())
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    if (showDeleteConfirmation && onDeleteLapClick != null) {
        DeleteLapConfirmationDialog(
            currentLap = currentLap,
            allLaps = laps,
            isRunningSport = isRunningSport,
            onConfirm = { boundaryLapNr ->
                showDeleteConfirmation = false
                onDeleteLapClick(boundaryLapNr)
            },
            onDismiss = {
                showDeleteConfirmation = false
            }
        )
    }
}

@Composable
private fun NoGpsTrackCard() {
    OutlinedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.no_gps_track_available),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
