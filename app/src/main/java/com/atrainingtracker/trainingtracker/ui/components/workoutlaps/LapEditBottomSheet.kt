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

import android.content.res.Configuration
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val SHEET_EXPAND_DURATION_MS = 250
private const val SHEET_COLLAPSE_DURATION_MS = 300
private const val SCRIM_MAX_ALPHA = 0.4f
private const val FLING_VELOCITY_THRESHOLD_PX = 800f
private const val DISMISS_SNAP_EXTRA_DP = 60
private const val PREVIEW_LAP1_TIME_S = 600
private const val PREVIEW_LAP1_DIST_M = 2000.0
private const val PREVIEW_LAP1_SPEED_MPS = 3.33
private const val PREVIEW_LAP2_TIME_S = 620
private const val PREVIEW_LAP2_DIST_M = 2000.0
private const val PREVIEW_LAP2_SPEED_MPS = 3.22

/**
 * Modal bottom sheet for inspecting and editing individual lap details (ATT-511).
 */
@Suppress("LongParameterList")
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
    val draftController = rememberLapEditDraftController(workoutData.id, laps, currentLap)
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    val isRunningSport = (workoutData.bSportType == BSportType.RUN)
    val coroutineScope = rememberCoroutineScope()
    var isClosing by remember { mutableStateOf(false) }
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)

    val model = buildLapEditSheetModel(
        workoutData, currentLap, currentIndex, isRunningSport, isPlayServiceAvailable,
        draftController, onSaveLap, { currentLapNr = laps[it].lapNr },
        onMoveBoundaryClick, onDeleteLapClick?.let { { showDeleteConfirmation = true } }
    )

    Dialog(
        onDismissRequest = {
            if (!isClosing) {
                isClosing = true
                currentOnDismissRequest()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        LapEditSheetContainer(
            model, isClosing, { isClosing = it }, { currentOnDismissRequest() }, coroutineScope, modifier
        )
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
            onDismiss = { showDeleteConfirmation = false }
        )
    }
}

@Suppress("LongParameterList")
private fun buildLapEditSheetModel(
    workoutData: WorkoutData,
    currentLap: LapData,
    currentIndex: Int,
    isRunningSport: Boolean,
    isPlayServiceAvailable: Boolean,
    draftController: LapEditDraftController,
    onSaveLap: (lapNr: Long, name: String?, description: String?) -> Unit,
    onSelectIndex: (Int) -> Unit,
    onMoveBoundaryClick: ((Long) -> Unit)?,
    onDeleteLapRequest: (() -> Unit)?
): LapEditSheetModel = LapEditSheetModel(
    workoutData = workoutData,
    currentLap = currentLap,
    currentIndex = currentIndex,
    totalLaps = workoutData.laps.size,
    isRunningSport = isRunningSport,
    isPlayServiceAvailable = isPlayServiceAvailable,
    nameText = draftController.nameText,
    descriptionText = draftController.descriptionText,
    onNameChange = { draftController.nameText = it },
    onDescriptionChange = { draftController.descriptionText = it },
    onCommitDrafts = { draftController.commitAll(onSaveLap) },
    onNavigateToIndex = { targetIdx ->
        draftController.stashCurrent()
        onSelectIndex(targetIdx)
    },
    onMoveBoundaryClick = onMoveBoundaryClick?.let { cb ->
        { cb(resolveBoundaryMoveTargetLap(workoutData.laps, currentIndex)) }
    },
    onDeleteLapRequest = onDeleteLapRequest
)

private data class LapEditSheetModel(
    val workoutData: WorkoutData,
    val currentLap: LapData,
    val currentIndex: Int,
    val totalLaps: Int,
    val isRunningSport: Boolean,
    val isPlayServiceAvailable: Boolean,
    val nameText: String,
    val descriptionText: String,
    val onNameChange: (String) -> Unit,
    val onDescriptionChange: (String) -> Unit,
    val onCommitDrafts: () -> Unit,
    val onNavigateToIndex: (Int) -> Unit,
    val onMoveBoundaryClick: (() -> Unit)?,
    val onDeleteLapRequest: (() -> Unit)?
)

private fun resolveBoundaryMoveTargetLap(laps: List<LapData>, currentIndex: Int): Long =
    if (currentIndex < laps.lastIndex) laps[currentIndex].lapNr else laps[currentIndex - 1].lapNr

private class LapEditDraftController(
    private val laps: List<LapData>,
    private val currentLap: LapData,
    private val draftEdits: MutableMap<Long, Pair<String, String>>
) {
    var nameText by mutableStateOf(draftEdits[currentLap.lapNr]?.first ?: (currentLap.name ?: ""))
    var descriptionText by mutableStateOf(draftEdits[currentLap.lapNr]?.second ?: (currentLap.description ?: ""))

    fun stashCurrent() {
        val origName = (currentLap.name ?: "").trim()
        val origDesc = (currentLap.description ?: "").trim()
        if (nameText.trim() != origName || descriptionText.trim() != origDesc) {
            draftEdits[currentLap.lapNr] = nameText to descriptionText
        } else {
            draftEdits.remove(currentLap.lapNr)
        }
    }

    fun commitAll(onSaveLap: (lapNr: Long, name: String?, description: String?) -> Unit) {
        stashCurrent()
        if (draftEdits.isEmpty()) {
            onSaveLap(currentLap.lapNr, nameText.trim().ifEmpty { null }, descriptionText.trim().ifEmpty { null })
        } else {
            val validLapNrs = laps.mapTo(mutableSetOf()) { it.lapNr }
            draftEdits.forEach { (lapNr, pair) ->
                if (lapNr in validLapNrs) {
                    onSaveLap(lapNr, pair.first.trim().ifEmpty { null }, pair.second.trim().ifEmpty { null })
                }
            }
        }
    }
}

@Composable
private fun rememberLapEditDraftController(
    workoutId: Long,
    laps: List<LapData>,
    currentLap: LapData
): LapEditDraftController {
    val draftEdits = remember(workoutId) { mutableStateMapOf<Long, Pair<String, String>>() }
    return remember(currentLap.lapNr, laps) {
        LapEditDraftController(laps = laps, currentLap = currentLap, draftEdits = draftEdits)
    }
}

private enum class SheetDragAction { EXPAND, COLLAPSE, DISMISS }

private fun resolveSheetDragAction(
    velocity: Float,
    currentVal: Float,
    isExpanded: Boolean,
    partialOffset: Float,
    expandedOffset: Float,
    dismissThresholdPx: Float
): SheetDragAction {
    val midPoint = (partialOffset + expandedOffset) / 2f
    return when {
        velocity < -FLING_VELOCITY_THRESHOLD_PX -> SheetDragAction.EXPAND
        velocity > FLING_VELOCITY_THRESHOLD_PX && isExpanded && currentVal < partialOffset -> SheetDragAction.COLLAPSE
        velocity > FLING_VELOCITY_THRESHOLD_PX -> SheetDragAction.DISMISS
        currentVal < midPoint -> SheetDragAction.EXPAND
        currentVal < dismissThresholdPx -> SheetDragAction.COLLAPSE
        else -> SheetDragAction.DISMISS
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LapEditSheetContainer(
    model: LapEditSheetModel,
    isClosing: Boolean,
    onSetClosing: (Boolean) -> Unit,
    onDismissImmediate: () -> Unit,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val navBarBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()

    BoxWithConstraints(modifier = modifier.fillMaxSize().imePadding()) {
        val screenHeightPx = constraints.maxHeight.toFloat()
        val offsetY = remember { Animatable(screenHeightPx) }
        var editControlsHeightPx by remember { mutableFloatStateOf(0f) }
        var dragHandleHeightPx by remember { mutableFloatStateOf(0f) }
        val topPaddingPx = with(density) { 4.dp.toPx() }
        val partialOffset = computePartialSheetOffset(
            screenHeightPx, statusBarTopPx, navBarBottomPx, dragHandleHeightPx, editControlsHeightPx, topPaddingPx
        )
        var isExpanded by remember { mutableStateOf(false) }
        val dismissAction: () -> Unit = {
            animateSheetDismiss(isClosing, onSetClosing, coroutineScope, offsetY, screenHeightPx, onDismissImmediate)
        }

        LapEditSheetEffects(
            offsetY, isClosing, isExpanded, partialOffset, statusBarTopPx, screenHeightPx,
            coroutineScope, { isExpanded = false }, dismissAction
        )
        LapEditSheetScrim(offsetY.value, partialOffset, screenHeightPx, dismissAction)

        val dismissThresholdPx = partialOffset + with(density) { DISMISS_SNAP_EXTRA_DP.dp.toPx() }
        LapEditSheetSurface(
            model, offsetY, screenHeightPx, statusBarTopPx, navBarBottomPx, isExpanded,
            onToggleExpanded = {
                isExpanded = !isExpanded
                animateSheetOffset(coroutineScope, offsetY, if (isExpanded) statusBarTopPx else partialOffset)
            },
            onDragDelta = { delta ->
                coroutineScope.launch {
                    offsetY.snapTo((offsetY.value + delta).coerceIn(statusBarTopPx, screenHeightPx))
                }
            },
            onDragStopped = { velocity ->
                handleSheetDragStopped(
                    velocity, offsetY, isExpanded, partialOffset, statusBarTopPx, dismissThresholdPx,
                    coroutineScope, { isExpanded = it }, dismissAction
                )
            },
            onDragHandleHeightChanged = { dragHandleHeightPx = it },
            onEditControlsHeightChanged = { editControlsHeightPx = it },
            onCancel = dismissAction,
            onSave = { commitAndDismiss(model, dismissAction) },
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

private fun commitAndDismiss(model: LapEditSheetModel, dismissAction: () -> Unit) {
    model.onCommitDrafts()
    dismissAction()
}

private fun animateSheetOffset(
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    offsetY: Animatable<Float, *>,
    target: Float
) {
    coroutineScope.launch {
        offsetY.animateTo(target, animationSpec = tween(SHEET_EXPAND_DURATION_MS, easing = FastOutSlowInEasing))
    }
}

@Suppress("LongParameterList")
private fun handleSheetDragStopped(
    velocity: Float,
    offsetY: Animatable<Float, *>,
    isExpanded: Boolean,
    partialOffset: Float,
    expandedOffset: Float,
    dismissThresholdPx: Float,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    onSetExpanded: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val action = resolveSheetDragAction(
        velocity, offsetY.value, isExpanded, partialOffset, expandedOffset, dismissThresholdPx
    )
    when (action) {
        SheetDragAction.EXPAND -> {
            onSetExpanded(true)
            animateSheetOffset(coroutineScope, offsetY, expandedOffset)
        }
        SheetDragAction.COLLAPSE -> {
            onSetExpanded(false)
            animateSheetOffset(coroutineScope, offsetY, partialOffset)
        }
        SheetDragAction.DISMISS -> onDismiss()
    }
}

@Suppress("LongParameterList")
private fun computePartialSheetOffset(
    screenHeightPx: Float,
    statusBarTopPx: Float,
    navBarBottomPx: Float,
    dragHandleHeightPx: Float,
    editControlsHeightPx: Float,
    topPaddingPx: Float
): Float = if (editControlsHeightPx > 0f && dragHandleHeightPx > 0f) {
    val totalHeight = dragHandleHeightPx + topPaddingPx + editControlsHeightPx
    (screenHeightPx - navBarBottomPx - totalHeight).coerceAtLeast(statusBarTopPx)
} else {
    screenHeightPx
}

@Suppress("LongParameterList")
private fun animateSheetDismiss(
    isClosing: Boolean,
    onSetClosing: (Boolean) -> Unit,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    offsetY: Animatable<Float, *>,
    hiddenOffset: Float,
    onDismissImmediate: () -> Unit
) {
    if (!isClosing) {
        onSetClosing(true)
        coroutineScope.launch {
            offsetY.animateTo(
                targetValue = hiddenOffset,
                animationSpec = tween(durationMillis = SHEET_EXPAND_DURATION_MS, easing = FastOutSlowInEasing)
            )
            onDismissImmediate()
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun LapEditSheetEffects(
    offsetY: Animatable<Float, *>,
    isClosing: Boolean,
    isExpanded: Boolean,
    partialOffset: Float,
    expandedOffset: Float,
    screenHeightPx: Float,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    onCollapse: () -> Unit,
    onDismiss: () -> Unit
) {
    LaunchedEffect(partialOffset, isExpanded) {
        if (!isClosing && partialOffset < screenHeightPx) {
            val target = if (isExpanded) expandedOffset else partialOffset
            val duration = if (isExpanded) SHEET_EXPAND_DURATION_MS else SHEET_COLLAPSE_DURATION_MS
            offsetY.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = duration, easing = FastOutSlowInEasing)
            )
        }
    }
    BackHandler(enabled = true) {
        if (isExpanded) {
            coroutineScope.launch {
                onCollapse()
                offsetY.animateTo(partialOffset, animationSpec = tween(SHEET_EXPAND_DURATION_MS))
            }
        } else {
            onDismiss()
        }
    }
}

@Composable
private fun LapEditSheetScrim(
    offsetYValue: Float,
    partialOffset: Float,
    hiddenOffset: Float,
    onTapDismiss: () -> Unit
) {
    val scrimAlpha = if (hiddenOffset > partialOffset) {
        SCRIM_MAX_ALPHA * ((hiddenOffset - offsetYValue) / (hiddenOffset - partialOffset)).coerceIn(0f, 1f)
    } else {
        0f
    }
    val currentOnDismiss by rememberUpdatedState(onTapDismiss)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = scrimAlpha))
            .pointerInput(Unit) { detectTapGestures { currentOnDismiss() } }
    )
}

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LapEditSheetSurface(
    model: LapEditSheetModel,
    offsetY: Animatable<Float, *>,
    screenHeightPx: Float,
    statusBarTopPx: Float,
    navBarBottomPx: Float,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragStopped: (Float) -> Unit,
    onDragHandleHeightChanged: (Float) -> Unit,
    onEditControlsHeightChanged: (Float) -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val draggableState = rememberDraggableState(onDelta = onDragDelta)
    Surface(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        modifier = modifier
            .fillMaxWidth()
            .offset { IntOffset(0, offsetY.value.roundToInt()) }
            .heightIn(max = with(density) { (screenHeightPx - statusBarTopPx).toDp() })
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().draggable(
                state = draggableState,
                orientation = Orientation.Vertical,
                onDragStopped = { onDragStopped(it) }
            )
        ) {
            LapEditSheetDragHandle(onToggleExpanded, onDragHandleHeightChanged)
            LapEditSheetScrollBody(
                model, navBarBottomPx, isExpanded, onCancel, onSave, onEditControlsHeightChanged
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LapEditSheetDragHandle(
    onToggleExpanded: () -> Unit,
    onHeightChanged: (Float) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { onHeightChanged(it.height.toFloat()) }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleExpanded
            ),
        contentAlignment = Alignment.Center
    ) {
        BottomSheetDefaults.DragHandle()
    }
}

@Composable
private fun LapEditSheetScrollBody(
    model: LapEditSheetModel,
    navBarBottomPx: Float,
    isExpanded: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onEditControlsHeightChanged: (Float) -> Unit
) {
    val density = LocalDensity.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState(), enabled = isExpanded)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LapEditFormControls(
            currentLap = model.currentLap,
            currentIndex = model.currentIndex,
            totalLaps = model.totalLaps,
            isRunningSport = model.isRunningSport,
            nameText = model.nameText,
            descriptionText = model.descriptionText,
            onNameChange = model.onNameChange,
            onDescriptionChange = model.onDescriptionChange,
            onCancel = onCancel,
            onSave = onSave,
            onPreviousLap = {
                if (model.currentIndex > 0) model.onNavigateToIndex(model.currentIndex - 1)
            },
            onNextLap = {
                if (model.currentIndex < model.totalLaps - 1) model.onNavigateToIndex(model.currentIndex + 1)
            },
            onMoveBoundaryClick = model.onMoveBoundaryClick,
            onDeleteLapRequest = model.onDeleteLapRequest,
            modifier = Modifier.onSizeChanged { onEditControlsHeightChanged(it.height.toFloat()) }
        )
        Spacer(modifier = Modifier.height(with(density) { navBarBottomPx.toDp() }))
        LapEditMapSection(model.workoutData, model.currentLap, model.isPlayServiceAvailable)
        Spacer(modifier = Modifier.navigationBarsPadding())
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Preview(name = "Lap Edit Form - Light", showBackground = true)
@Preview(
    name = "Lap Edit Form - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun LapEditFormControlsPreview() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            LapEditFormControls(
                currentLap = LapData(
                    workoutId = 1L,
                    lapNr = 1L,
                    timeTotalS = PREVIEW_LAP1_TIME_S,
                    distanceTotalM = PREVIEW_LAP1_DIST_M,
                    speedAverageMps = PREVIEW_LAP1_SPEED_MPS,
                    name = "Interval 1",
                    description = "Strong cadence"
                ),
                currentIndex = 0,
                totalLaps = 2,
                isRunningSport = true,
                nameText = "Interval 1",
                descriptionText = "Strong cadence",
                onNameChange = {},
                onDescriptionChange = {},
                onCancel = {},
                onSave = {},
                onPreviousLap = {},
                onNextLap = {},
                onMoveBoundaryClick = {},
                onDeleteLapRequest = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Lap Edit Form Single Lap - Light", showBackground = true)
@Composable
private fun LapEditFormSingleLapPreview() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            LapEditFormControls(
                currentLap = LapData(
                    workoutId = 1L,
                    lapNr = 2L,
                    timeTotalS = PREVIEW_LAP2_TIME_S,
                    distanceTotalM = PREVIEW_LAP2_DIST_M,
                    speedAverageMps = PREVIEW_LAP2_SPEED_MPS
                ),
                currentIndex = 0,
                totalLaps = 1,
                isRunningSport = false,
                nameText = "",
                descriptionText = "",
                onNameChange = {},
                onDescriptionChange = {},
                onCancel = {},
                onSave = {},
                onPreviousLap = {},
                onNextLap = {},
                onMoveBoundaryClick = null,
                onDeleteLapRequest = null,
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
