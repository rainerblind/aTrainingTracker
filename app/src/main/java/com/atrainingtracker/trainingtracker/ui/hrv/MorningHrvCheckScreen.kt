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

package com.atrainingtracker.trainingtracker.ui.hrv

import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.trainingtracker.database.hrv.CalibrationProgressState
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessCalculator
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.HrvInfoBottomSheet
/**
 * Screen presenting guided morning resting HRV acquisition protocol (`REQ-PER-032`)
 * and subjective sleep & wellness logging (`REQ-HRV-040`, `REQ-HRV-043`, `REQ-HRV-045`).
 *
 * Implements waking protocol guidance, sticky posture memory, live pacing countdown,
 * amber artifact warning for rate > 5.0%, post-hoc SWC readiness evaluation, pure
 * wellness mode when Morning HRV Check is disabled in Expert Settings, and route-level
 * [forceFullHrv] override when launched from Athlete Profile -> HRV tab.
 */
@Composable
fun MorningHrvCheckScreen(
    viewModel: MorningHrvCheckViewModel = viewModel(),
    onNavigateBack: () -> Unit,
    onDoneNavigateToHrvEvaluation: () -> Unit = onNavigateBack,
    forceFullHrv: Boolean = false,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val currentView = LocalView.current
    val keepAwake = uiState.phase == MorningHrvPhase.STABILIZING ||
        uiState.phase == MorningHrvPhase.MEASURING ||
        uiState.phase == MorningHrvPhase.EXTENDING
    DisposableEffect(keepAwake) {
        currentView.keepScreenOn = keepAwake
        onDispose { currentView.keepScreenOn = false }
    }
    LaunchedEffect(viewModel, forceFullHrv) {
        viewModel.setForceFullHrv(forceFullHrv)
    }
    LaunchedEffect(viewModel) {
        viewModel.toastMessageResEvents.collect { messageResId ->
            Toast.makeText(context, messageResId, Toast.LENGTH_SHORT).show()
        }
    }

    MorningHrvCheckContent(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        forceFullHrv = forceFullHrv,
        onPostureSelected = viewModel::setPosture,
        onDurationSelected = viewModel::setDurationSec,
        onSleepDurationChange = viewModel::setSleepDurationMinutes,
        onSleepBedtimeChange = viewModel::setSleepBedtimeMinutes,
        onSleepWakeChange = viewModel::setSleepWakeMinutes,
        onSleepQualityChange = viewModel::setSleepQuality,
        onMorningEnergyChange = viewModel::setMorningEnergy,
        onMuscleFeelChange = viewModel::setMuscleFeel,
        onToggleContextTag = viewModel::toggleContextTag,
        onAlcoholPortionsChange = viewModel::setAlcoholPortions,
        onStructuredTagDetailsChange = viewModel::updateStructuredTagDetails,
        onStart = viewModel::startMeasurement,
        onCancel = viewModel::cancelMeasurement,
        onFinishExtensionNow = viewModel::finishExtensionNow,
        onDiscard = viewModel::onDiscardClicked,
        onSave = viewModel::onSaveClicked,
        onDone = { viewModel.onDoneClicked(onDoneNavigateToHrvEvaluation) },
        onSaveStandaloneWellness = viewModel::onSaveStandaloneWellnessClicked,
        onDismissProtocolHint = viewModel::dismissProtocolHint,
        modifier = modifier
    )
}

/**
 * Stateless content for [MorningHrvCheckScreen] supporting pure wellness mode (`REQ-HRV-043`),
 * route-forced full HRV measurement UI (`REQ-HRV-045`), full HRV + wellness mode (`REQ-PER-032`),
 * and direct Compose previews/testing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MorningHrvCheckContent(
    uiState: MorningHrvUiState,
    onNavigateBack: () -> Unit,
    forceFullHrv: Boolean = false,
    onPostureSelected: (HrvPosture) -> Unit = {},
    onDurationSelected: (Int) -> Unit = {},
    onSleepDurationChange: (Int) -> Unit = {},
    onSleepBedtimeChange: (Int) -> Unit = {},
    onSleepWakeChange: (Int) -> Unit = {},
    onSleepQualityChange: (Int) -> Unit = {},
    onMorningEnergyChange: (Int) -> Unit = {},
    onMuscleFeelChange: (Int) -> Unit = {},
    onToggleContextTag: (String) -> Unit = {},
    onAlcoholPortionsChange: (Int) -> Unit = {},
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit = { _, _ -> },
    onStart: () -> Unit = {},
    onCancel: () -> Unit = {},
    onFinishExtensionNow: () -> Unit = {},
    onDiscard: () -> Unit = {},
    onSave: () -> Unit = {},
    onDone: () -> Unit = onNavigateBack,
    onSaveStandaloneWellness: () -> Unit = {},
    onDismissProtocolHint: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showInfoSheet by remember { mutableStateOf(false) }
    val isPureWellnessMode = !forceFullHrv && uiState.isPureWellnessMode

    Scaffold(
        topBar = {
            MorningHrvTopBar(
                isPureWellnessMode = isPureWellnessMode,
                onNavigateBack = onNavigateBack,
                onShowInfo = { showInfoSheet = true }
            )
        },
        modifier = modifier
    ) { innerPadding ->
        MorningHrvScaffoldBody(
            uiState = uiState,
            isPureWellnessMode = isPureWellnessMode,
            innerPadding = innerPadding,
            onPostureSelected = onPostureSelected,
            onDurationSelected = onDurationSelected,
            onSleepDurationChange = onSleepDurationChange,
            onSleepBedtimeChange = onSleepBedtimeChange,
            onSleepWakeChange = onSleepWakeChange,
            onSleepQualityChange = onSleepQualityChange,
            onMorningEnergyChange = onMorningEnergyChange,
            onMuscleFeelChange = onMuscleFeelChange,
            onToggleContextTag = onToggleContextTag,
            onAlcoholPortionsChange = onAlcoholPortionsChange,
            onStructuredTagDetailsChange = onStructuredTagDetailsChange,
            onStart = onStart,
            onCancel = onCancel,
            onFinishExtensionNow = onFinishExtensionNow,
            onDiscard = onDiscard,
            onSave = onSave,
            onDone = onDone,
            onSaveStandaloneWellness = onSaveStandaloneWellness,
            onDismissProtocolHint = onDismissProtocolHint
        )
    }

    if (showInfoSheet && !isPureWellnessMode) {
        HrvInfoBottomSheet(
            onDismissRequest = { showInfoSheet = false },
            signalQualityStatus = uiState.signalQualityStatus,
            prioritizeMorningCheckInfo = true
        )
    }
}

@Composable
private fun MorningHrvScaffoldBody(
    uiState: MorningHrvUiState,
    isPureWellnessMode: Boolean,
    innerPadding: PaddingValues,
    onPostureSelected: (HrvPosture) -> Unit,
    onDurationSelected: (Int) -> Unit,
    onSleepDurationChange: (Int) -> Unit,
    onSleepBedtimeChange: (Int) -> Unit,
    onSleepWakeChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleFeelChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit,
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onFinishExtensionNow: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onDone: () -> Unit,
    onSaveStandaloneWellness: () -> Unit,
    onDismissProtocolHint: () -> Unit
) {
    val useUnifiedPinnedScaffold = !isPureWellnessMode && uiState.enableMorningSleepAndWellness

    if (useUnifiedPinnedScaffold) {
        UnifiedPinnedMorningHrvScaffoldBody(
            uiState = uiState,
            innerPadding = innerPadding,
            onDone = onDone,
            onPostureSelected = onPostureSelected,
            onDurationSelected = onDurationSelected,
            onStart = onStart,
            onCancel = onCancel,
            onFinishExtensionNow = onFinishExtensionNow,
            onDiscard = onDiscard,
            onSave = onSave,
            onDismissProtocolHint = onDismissProtocolHint,
            onSleepDurationChange = onSleepDurationChange,
            onSleepBedtimeChange = onSleepBedtimeChange,
            onSleepWakeChange = onSleepWakeChange,
            onSleepQualityChange = onSleepQualityChange,
            onMorningEnergyChange = onMorningEnergyChange,
            onMuscleFeelChange = onMuscleFeelChange,
            onToggleContextTag = onToggleContextTag,
            onAlcoholPortionsChange = onAlcoholPortionsChange,
            onStructuredTagDetailsChange = onStructuredTagDetailsChange,
            onSaveStandaloneWellness = onSaveStandaloneWellness
        )
    } else {
        ScrollableMorningHrvScaffoldBody(
            uiState = uiState,
            isPureWellnessMode = isPureWellnessMode,
            innerPadding = innerPadding,
            onPostureSelected = onPostureSelected,
            onDurationSelected = onDurationSelected,
            onSleepDurationChange = onSleepDurationChange,
            onSleepBedtimeChange = onSleepBedtimeChange,
            onSleepWakeChange = onSleepWakeChange,
            onSleepQualityChange = onSleepQualityChange,
            onMorningEnergyChange = onMorningEnergyChange,
            onMuscleFeelChange = onMuscleFeelChange,
            onToggleContextTag = onToggleContextTag,
            onAlcoholPortionsChange = onAlcoholPortionsChange,
            onStructuredTagDetailsChange = onStructuredTagDetailsChange,
            onStart = onStart,
            onCancel = onCancel,
            onFinishExtensionNow = onFinishExtensionNow,
            onDiscard = onDiscard,
            onSave = onSave,
            onDone = onDone,
            onSaveStandaloneWellness = onSaveStandaloneWellness,
            onDismissProtocolHint = onDismissProtocolHint
        )
    }
}

@Composable
private fun ScrollableMorningHrvScaffoldBody(
    uiState: MorningHrvUiState,
    isPureWellnessMode: Boolean,
    innerPadding: PaddingValues,
    onPostureSelected: (HrvPosture) -> Unit,
    onDurationSelected: (Int) -> Unit,
    onSleepDurationChange: (Int) -> Unit,
    onSleepBedtimeChange: (Int) -> Unit,
    onSleepWakeChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleFeelChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit,
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onFinishExtensionNow: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onDone: () -> Unit,
    onSaveStandaloneWellness: () -> Unit,
    onDismissProtocolHint: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val errorText = uiState.errorMessageResId?.let { stringResource(it) } ?: uiState.errorMessage
        if (errorText != null) {
            MorningHrvErrorBanner(errorText = errorText)
        }
        if (isPureWellnessMode) {
            PureWellnessBody(
                uiState = uiState,
                onSleepDurationChange = onSleepDurationChange,
                onSleepBedtimeChange = onSleepBedtimeChange,
                onSleepWakeChange = onSleepWakeChange,
                onSleepQualityChange = onSleepQualityChange,
                onMorningEnergyChange = onMorningEnergyChange,
                onMuscleFeelChange = onMuscleFeelChange,
                onToggleContextTag = onToggleContextTag,
                onAlcoholPortionsChange = onAlcoholPortionsChange,
                onStructuredTagDetailsChange = onStructuredTagDetailsChange,
                onSaveStandaloneWellness = onSaveStandaloneWellness
            )
        } else {
            FullHrvBody(
                uiState = uiState,
                onPostureSelected = onPostureSelected,
                onDurationSelected = onDurationSelected,
                onSleepDurationChange = onSleepDurationChange,
                onSleepBedtimeChange = onSleepBedtimeChange,
                onSleepWakeChange = onSleepWakeChange,
                onSleepQualityChange = onSleepQualityChange,
                onMorningEnergyChange = onMorningEnergyChange,
                onMuscleFeelChange = onMuscleFeelChange,
                onToggleContextTag = onToggleContextTag,
                onAlcoholPortionsChange = onAlcoholPortionsChange,
                onStructuredTagDetailsChange = onStructuredTagDetailsChange,
                onStart = onStart,
                onCancel = onCancel,
                onFinishExtensionNow = onFinishExtensionNow,
                onDiscard = onDiscard,
                onSave = onSave,
                onDone = onDone,
                onSaveStandaloneWellness = onSaveStandaloneWellness,
                onDismissProtocolHint = onDismissProtocolHint
            )
        }
    }
}

private class SlotScrollCompensationState(
    var lastSlotHeightPx: Int? = null,
    var lastStableScrollPx: Int = 0
)

private fun compensateScrollForSlotResize(
    anchorState: SlotScrollCompensationState,
    scrollState: ScrollState,
    newHeightPx: Int
) {
    val previousHeightPx = anchorState.lastSlotHeightPx
    anchorState.lastSlotHeightPx = newHeightPx
    val deltaPx = if (previousHeightPx != null) newHeightPx - previousHeightPx else 0
    val previousScrollPx = anchorState.lastStableScrollPx
    if (deltaPx != 0 && previousScrollPx > 0) {
        val targetScrollPx = (previousScrollPx + deltaPx).coerceIn(0, scrollState.maxValue)
        anchorState.lastStableScrollPx = targetScrollPx
        val adjustPx = targetScrollPx - scrollState.value
        if (adjustPx != 0) {
            scrollState.dispatchRawDelta(adjustPx.toFloat())
        }
    }
}

@Composable
private fun UnifiedPinnedMorningHrvScaffoldBody(
    uiState: MorningHrvUiState,
    innerPadding: PaddingValues,
    onDone: () -> Unit,
    onPostureSelected: (HrvPosture) -> Unit,
    onDurationSelected: (Int) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onFinishExtensionNow: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onDismissProtocolHint: () -> Unit,
    onSleepDurationChange: (Int) -> Unit,
    onSleepBedtimeChange: (Int) -> Unit,
    onSleepWakeChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleFeelChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit,
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit,
    onSaveStandaloneWellness: () -> Unit
) {
    val palette = rememberPacingWarningPalette()
    val scrollState = rememberScrollState()
    val anchorState = remember { SlotScrollCompensationState() }

    SideEffect {
        if (anchorState.lastSlotHeightPx != null) {
            anchorState.lastStableScrollPx = scrollState.value
        }
    }
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value }.collect { scrollPx ->
            anchorState.lastStableScrollPx = scrollPx
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .navigationBarsPadding()
    ) {
        PinnedLiveHrvBar(
            uiState = uiState,
            onStart = onStart,
            onCancel = onCancel,
            onFinishExtensionNow = onFinishExtensionNow,
            onDiscard = onDiscard,
            onSave = onSave,
            onDone = onDone,
            modifier = Modifier.testTag("morning_hrv_pinned_live_bar")
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
        UnifiedPinnedScrollableContent(
            uiState = uiState,
            palette = palette,
            scrollState = scrollState,
            anchorState = anchorState,
            onDone = onDone,
            onPostureSelected = onPostureSelected,
            onDurationSelected = onDurationSelected,
            onDismissProtocolHint = onDismissProtocolHint,
            onSleepDurationChange = onSleepDurationChange,
            onSleepBedtimeChange = onSleepBedtimeChange,
            onSleepWakeChange = onSleepWakeChange,
            onSleepQualityChange = onSleepQualityChange,
            onMorningEnergyChange = onMorningEnergyChange,
            onMuscleFeelChange = onMuscleFeelChange,
            onToggleContextTag = onToggleContextTag,
            onAlcoholPortionsChange = onAlcoholPortionsChange,
            onStructuredTagDetailsChange = onStructuredTagDetailsChange,
            onSaveStandaloneWellness = onSaveStandaloneWellness,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )
    }
}

@Composable
private fun UnifiedPinnedScrollableContent(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette,
    scrollState: ScrollState,
    anchorState: SlotScrollCompensationState,
    onDone: () -> Unit,
    onPostureSelected: (HrvPosture) -> Unit,
    onDurationSelected: (Int) -> Unit,
    onDismissProtocolHint: () -> Unit,
    onSleepDurationChange: (Int) -> Unit,
    onSleepBedtimeChange: (Int) -> Unit,
    onSleepWakeChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleFeelChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit,
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit,
    onSaveStandaloneWellness: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("morning_hrv_unified_scroll_container"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!uiState.protocolHintDismissed) {
            CompactWakingProtocolHint(
                onDismiss = onDismissProtocolHint,
                modifier = Modifier.testTag("morning_hrv_protocol_card")
            )
        }
        val isPostureLocked = uiState.phase != MorningHrvPhase.READY &&
            uiState.phase != MorningHrvPhase.STABILIZING
        CollapsiblePostureDurationCard(
            selectedPosture = uiState.posture,
            selectedDurationSec = uiState.durationSec,
            isLocked = isPostureLocked,
            onPostureSelected = onPostureSelected,
            onDurationSelected = onDurationSelected,
            modifier = Modifier.testTag("morning_hrv_posture_duration_card")
        )
        UnifiedInfoOrResultSlot(
            uiState = uiState,
            palette = palette,
            onDone = onDone,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("morning_hrv_info_or_result_slot")
                .onGloballyPositioned { coords ->
                    compensateScrollForSlotResize(anchorState, scrollState, coords.size.height)
                }
        )
        MorningWellnessSection(
            uiState = uiState,
            showLeadingDivider = false,
            showDoneButton = uiState.phase == MorningHrvPhase.COMPLETED && uiState.isSaved,
            onDone = onDone,
            onSleepDurationChange = onSleepDurationChange,
            onSleepBedtimeChange = onSleepBedtimeChange,
            onSleepWakeChange = onSleepWakeChange,
            onSleepQualityChange = onSleepQualityChange,
            onMorningEnergyChange = onMorningEnergyChange,
            onMuscleFeelChange = onMuscleFeelChange,
            onToggleContextTag = onToggleContextTag,
            onAlcoholPortionsChange = onAlcoholPortionsChange,
            onStructuredTagDetailsChange = onStructuredTagDetailsChange,
            onSaveStandaloneWellness = onSaveStandaloneWellness
        )
    }
}

@Composable
private fun UnifiedInfoOrResultSlot(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        if (uiState.phase == MorningHrvPhase.COMPLETED) {
            val errorText = uiState.errorMessageResId?.let { stringResource(it) } ?: uiState.errorMessage
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (errorText != null) {
                    MorningHrvErrorBanner(errorText = errorText)
                }
                CompletedWarningsAndResult(uiState = uiState)
                if (uiState.isSaved && uiState.computedEntry != null) {
                    ProminentDoneButton(
                        onClick = onDone,
                        testTag = "morning_hrv_result_done_button"
                    )
                }
            }
        } else {
            ActiveMeasurementInfoSlot(
                uiState = uiState,
                palette = palette,
                modifier = Modifier.testTag("morning_hrv_active_info_slot")
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MorningHrvTopBar(
    isPureWellnessMode: Boolean,
    onNavigateBack: () -> Unit,
    onShowInfo: () -> Unit
) {
    TopAppBar(
        title = {
            Column {
                Text(
                    text = stringResource(
                        if (isPureWellnessMode) R.string.hrv_morning_check_start_button
                        else R.string.morning_hrv_title
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(
                        if (isPureWellnessMode) R.string.morning_hrv_wellness_subtitle
                        else R.string.morning_hrv_subtitle
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back)
                )
            }
        },
        actions = {
            if (!isPureWellnessMode) {
                IconButton(
                    onClick = onShowInfo,
                    modifier = Modifier.testTag("morning_hrv_info_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = stringResource(R.string.hrv_info_title)
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
    )
}

@Composable
private fun MorningHrvErrorBanner(errorText: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("morning_hrv_error_banner")
    ) {
        Text(
            text = errorText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
private fun PureWellnessBody(
    uiState: MorningHrvUiState,
    onSleepDurationChange: (Int) -> Unit,
    onSleepBedtimeChange: (Int) -> Unit,
    onSleepWakeChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleFeelChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit,
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit,
    onSaveStandaloneWellness: () -> Unit
) {
    MorningWellnessInputCard(
        uiState, onSleepDurationChange, onSleepQualityChange, onMorningEnergyChange,
        onMuscleFeelChange, onToggleContextTag, onAlcoholPortionsChange,
        onSleepBedtimeChange, onSleepWakeChange, Modifier.testTag("morning_hrv_wellness_card"),
        onStructuredTagDetailsChange
    )
    Spacer(modifier = Modifier.height(8.dp))
    ActionButtonsSection(
        uiState = uiState, isPureWellnessMode = true,
        onStart = {}, onCancel = {}, onDiscard = {}, onSave = {},
        onSaveStandaloneWellness = onSaveStandaloneWellness
    )
}

@Composable
private fun FullHrvBody(
    uiState: MorningHrvUiState,
    onPostureSelected: (HrvPosture) -> Unit,
    onDurationSelected: (Int) -> Unit,
    onSleepDurationChange: (Int) -> Unit,
    onSleepBedtimeChange: (Int) -> Unit,
    onSleepWakeChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleFeelChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit,
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onFinishExtensionNow: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onDone: () -> Unit,
    onSaveStandaloneWellness: () -> Unit,
    onDismissProtocolHint: () -> Unit
) {
    if (!uiState.protocolHintDismissed) {
        CompactWakingProtocolHint(
            onDismiss = onDismissProtocolHint,
            modifier = Modifier.testTag("morning_hrv_protocol_card")
        )
    }
    if (uiState.phase != MorningHrvPhase.COMPLETED) {
        val isPostureLocked = uiState.phase == MorningHrvPhase.MEASURING ||
            uiState.phase == MorningHrvPhase.EXTENDING
        CollapsiblePostureDurationCard(
            selectedPosture = uiState.posture,
            selectedDurationSec = uiState.durationSec,
            isLocked = isPostureLocked,
            onPostureSelected = onPostureSelected,
            onDurationSelected = onDurationSelected,
            modifier = Modifier.testTag("morning_hrv_posture_duration_card")
        )
    }
    if (uiState.isOpticalPpiSession) {
        OpticalPpiGuidanceCard(hasEcgBaselineHistory = uiState.hasEcgBaselineHistory)
    }
    MeasurementPacingCard(
        uiState = uiState,
        compactReadyLayout = uiState.phase == MorningHrvPhase.READY && uiState.enableMorningSleepAndWellness,
        modifier = Modifier.testTag("morning_hrv_pacing_card")
    )
    CompletedWarningsAndResult(uiState = uiState)
    ActionButtonsSection(
        uiState = uiState,
        isPureWellnessMode = false,
        onStart = onStart,
        onCancel = onCancel,
        onFinishExtensionNow = onFinishExtensionNow,
        onDiscard = onDiscard,
        onSave = onSave,
        onDone = onDone
    )
    if (uiState.enableMorningSleepAndWellness) {
        MorningWellnessSection(
            uiState = uiState,
            showLeadingDivider = true,
            onSleepDurationChange = onSleepDurationChange,
            onSleepBedtimeChange = onSleepBedtimeChange,
            onSleepWakeChange = onSleepWakeChange,
            onSleepQualityChange = onSleepQualityChange,
            onMorningEnergyChange = onMorningEnergyChange,
            onMuscleFeelChange = onMuscleFeelChange,
            onToggleContextTag = onToggleContextTag,
            onAlcoholPortionsChange = onAlcoholPortionsChange,
            onStructuredTagDetailsChange = onStructuredTagDetailsChange,
            onSaveStandaloneWellness = onSaveStandaloneWellness
        )
    }
}

@Composable
private fun CompletedWarningsAndResult(uiState: MorningHrvUiState) {
    if (uiState.highArtifactWarning &&
        (uiState.phase == MorningHrvPhase.MEASURING || uiState.phase == MorningHrvPhase.COMPLETED)
    ) {
        ArtifactWarningCard(
            artifactRatePct = uiState.artifactRatePct ?: 0.0,
            isOpticalPpi = uiState.isOpticalPpiSession
        )
    }
    if (uiState.phase == MorningHrvPhase.COMPLETED &&
        (uiState.signalQualityStatus == HrvSignalQualityStatus.SMOOTHED_STREAM ||
            uiState.signalQualityStatus == HrvSignalQualityStatus.QUANTIZED_SYNTHETIC)
    ) {
        SmoothedSignalWarningCard()
    }
    val computedEntry = uiState.computedEntry
    if (uiState.phase == MorningHrvPhase.COMPLETED && computedEntry != null) {
        ReadinessResultCard(
            entry = computedEntry,
            readinessResult = uiState.readinessResult,
            isSaved = uiState.isSaved,
            isAutoSaved = uiState.isAutoSaved,
            modifier = Modifier.testTag("morning_hrv_result_card")
        )
    }
}

@Composable
private fun MorningWellnessSection(
    uiState: MorningHrvUiState,
    showLeadingDivider: Boolean,
    showDoneButton: Boolean = false,
    onDone: () -> Unit = {},
    onSleepDurationChange: (Int) -> Unit,
    onSleepBedtimeChange: (Int) -> Unit,
    onSleepWakeChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleFeelChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    onAlcoholPortionsChange: (Int) -> Unit,
    onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit,
    onSaveStandaloneWellness: () -> Unit
) {
    if (showLeadingDivider) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
    }
    MorningWellnessInputCard(
        uiState, onSleepDurationChange, onSleepQualityChange, onMorningEnergyChange,
        onMuscleFeelChange, onToggleContextTag, onAlcoholPortionsChange,
        onSleepBedtimeChange, onSleepWakeChange, Modifier.testTag("morning_hrv_wellness_card"),
        onStructuredTagDetailsChange
    )
    OutlinedButton(
        onClick = onSaveStandaloneWellness,
        enabled = !uiState.isWellnessSaved,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag("morning_hrv_save_wellness_secondary_button"),
        shape = RoundedCornerShape(12.dp)
    ) {
        SaveWellnessButtonContent(isWellnessSaved = uiState.isWellnessSaved)
    }
    uiState.wellnessAutoSavedNoticeResId?.let { noticeResId ->
        WellnessAutoSavedBanner(messageResId = noticeResId)
    }
    if (showDoneButton) {
        ProminentDoneButton(
            onClick = onDone,
            testTag = "morning_hrv_wellness_done_button"
        )
    }
}

/**
 * Pacing card displaying phase indicator, countdown timer, live heart rate telemetry,
 * 3-state HR/RR-PPI readiness status, adaptive extension progress, and live mid-measurement
 * RR dropout guidance (`REQ-PER-032.1`, `REQ-PER-032.3`, `REQ-HRV-052.3`, `REQ-HRV-052.4`).
 */
@Composable
private fun MeasurementPacingCard(
    uiState: MorningHrvUiState,
    compactReadyLayout: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isReady = uiState.phase == MorningHrvPhase.READY
    val isSensorMissingInReady = isReady && uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR
    val isHrConnectedNoRrInReady = isReady && uiState.sensorReadiness == MorningHrvSensorReadiness.HR_CONNECTED_NO_RR
    val palette = rememberPacingWarningPalette()

    val infiniteTransition = rememberInfiniteTransition(label = "HeartbeatTransition")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = PULSE_MIN_SCALE,
        targetValue = PULSE_MAX_SCALE,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = PULSE_DURATION_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "PulseScale"
    )

    val cardPadding = if (compactReadyLayout) 12.dp else 20.dp
    val itemSpacing = if (compactReadyLayout) 8.dp else 16.dp

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(cardPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(itemSpacing)
        ) {
            PacingStatusBadge(
                uiState = uiState,
                isSensorMissingInReady = isSensorMissingInReady,
                isHrConnectedNoRrInReady = isHrConnectedNoRrInReady,
                palette = palette
            )
            PacingTimerDisplay(uiState = uiState, palette = palette)
            PacingHeartRateRow(
                uiState = uiState,
                isSensorMissingInReady = isSensorMissingInReady,
                isHrConnectedNoRrInReady = isHrConnectedNoRrInReady,
                warningText = palette.text,
                pulseScale = pulseScale
            )
            PacingActiveProgressBar(uiState = uiState, palette = palette)
            PacingSensorGuidanceBanner(
                uiState = uiState,
                isSensorMissingInReady = isSensorMissingInReady,
                isHrConnectedNoRrInReady = isHrConnectedNoRrInReady,
                palette = palette
            )
        }
    }
}

@Composable
private fun PacingActiveProgressBar(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette
) {
    val isActiveMeasurement = uiState.phase == MorningHrvPhase.STABILIZING ||
        uiState.phase == MorningHrvPhase.MEASURING ||
        uiState.phase == MorningHrvPhase.EXTENDING
    if (isActiveMeasurement) {
        UnifiedHrvProgressBar(
            uiState = uiState,
            palette = palette,
            modifier = Modifier.testTag("morning_hrv_pacing_progress")
        )
    }
}

@Composable
private fun PacingTimerDisplay(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette
) {
    if (uiState.phase == MorningHrvPhase.STABILIZING || uiState.phase == MorningHrvPhase.MEASURING) {
        Text(
            text = "${uiState.unifiedRemainingSec}s",
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag("morning_hrv_pacing_countdown")
        )
    } else if (uiState.phase == MorningHrvPhase.EXTENDING) {
        Text(
            text = "~${uiState.effectiveEstimatedExtensionRemainingSec}s",
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.ExtraBold,
            color = palette.text,
            modifier = Modifier.testTag("morning_hrv_extending_timer")
        )
    }
}

@Composable
private fun PacingStatusBadge(
    uiState: MorningHrvUiState,
    isSensorMissingInReady: Boolean,
    isHrConnectedNoRrInReady: Boolean,
    palette: PacingWarningPalette
) {
    val (bg, fg, label) = when {
        isSensorMissingInReady -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            stringResource(R.string.morning_hrv_state_no_sensor)
        )
        isHrConnectedNoRrInReady -> Triple(
            palette.container,
            palette.onContainer,
            stringResource(R.string.morning_hrv_state_no_rr)
        )
        else -> phaseBadgeStyle(uiState, palette)
    }
    val badgeShape = if (uiState.phase == MorningHrvPhase.EXTENDING) {
        RoundedCornerShape(16.dp)
    } else {
        CircleShape
    }
    Surface(
        shape = badgeShape,
        color = bg,
        modifier = Modifier.testTag("morning_hrv_sensor_status_badge")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = fg,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun phaseBadgeStyle(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette
): Triple<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color, String> = when (uiState.phase) {
    MorningHrvPhase.READY -> Triple(
        MaterialTheme.colorScheme.surfaceVariant,
        MaterialTheme.colorScheme.onSurfaceVariant,
        stringResource(R.string.morning_hrv_state_ready)
    )
    MorningHrvPhase.STABILIZING -> Triple(
        MaterialTheme.colorScheme.secondaryContainer,
        MaterialTheme.colorScheme.onSecondaryContainer,
        stringResource(R.string.morning_hrv_pinned_phase_stabilizing)
    )
    MorningHrvPhase.MEASURING -> Triple(
        MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.onPrimaryContainer,
        stringResource(R.string.morning_hrv_pinned_phase_measuring)
    )
    MorningHrvPhase.EXTENDING -> Triple(
        palette.container,
        palette.onContainer,
        stringResource(R.string.morning_hrv_state_extending, uiState.extensionElapsedSec)
    )
    MorningHrvPhase.COMPLETED -> Triple(
        TTColor.ReadinessOptimal,
        TTColor.ReadinessOnStatus,
        stringResource(R.string.morning_hrv_state_completed)
    )
}

@Composable
private fun PacingHeartRateRow(
    uiState: MorningHrvUiState,
    isSensorMissingInReady: Boolean,
    isHrConnectedNoRrInReady: Boolean,
    warningText: androidx.compose.ui.graphics.Color,
    pulseScale: Float
) {
    val hasActiveBpm = !isSensorMissingInReady && uiState.currentHeartRateBpm != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Favorite,
            contentDescription = null,
            tint = if (hasActiveBpm) TTColor.HeartRateRed else MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .size(28.dp)
                .scale(if (hasActiveBpm) pulseScale else PULSE_MIN_SCALE)
        )
        Column {
            Text(
                text = uiState.currentHeartRateBpm?.let { "$it bpm" } ?: "-- bpm",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (isSensorMissingInReady) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            if (isHrConnectedNoRrInReady) {
                Text(
                    text = stringResource(R.string.morning_hrv_rr_waiting_short),
                    style = MaterialTheme.typography.bodySmall,
                    color = warningText,
                    modifier = Modifier.testTag("morning_hrv_rr_waiting_subtitle")
                )
            } else if (uiState.phase == MorningHrvPhase.EXTENDING) {
                Text(
                    text = stringResource(
                        R.string.morning_hrv_extending_artifact_rate,
                        uiState.artifactRatePct ?: 0.0,
                        uiState.beatCount
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = warningText,
                    modifier = Modifier.testTag("morning_hrv_extending_artifact_rate")
                )
            } else if (uiState.phase == MorningHrvPhase.MEASURING) {
                Text(
                    text = stringResource(R.string.morning_hrv_beat_count, uiState.beatCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PacingSensorGuidanceBanner(
    uiState: MorningHrvUiState,
    isSensorMissingInReady: Boolean,
    isHrConnectedNoRrInReady: Boolean,
    palette: PacingWarningPalette
) {
    val warningBgAlpha = if (palette.isDarkSurface) DARK_WARNING_BG_ALPHA else LIGHT_WARNING_BG_ALPHA
    when {
        isSensorMissingInReady -> GuidanceBox(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = SURFACE_HINT_ALPHA),
            borderColor = null,
            iconTint = MaterialTheme.colorScheme.error,
            textColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = null,
            body = stringResource(R.string.morning_hrv_no_sensor_hint),
            tag = "morning_hrv_no_sensor_guidance"
        )
        isHrConnectedNoRrInReady -> GuidanceBox(
            containerColor = palette.container.copy(alpha = warningBgAlpha),
            borderColor = palette.border.copy(alpha = WARNING_BORDER_ALPHA),
            iconTint = palette.accent,
            textColor = palette.onContainer,
            title = null,
            body = stringResource(R.string.morning_hrv_no_rr_hint),
            tag = "morning_hrv_no_rr_guidance"
        )
        uiState.isRrSignalLostDuringMeasurement -> {
            val isDisconnected = uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR
            GuidanceBox(
                containerColor = if (isDisconnected) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    palette.container.copy(alpha = warningBgAlpha)
                },
                borderColor = if (isDisconnected) {
                    MaterialTheme.colorScheme.error.copy(alpha = ERROR_BORDER_ALPHA)
                } else {
                    palette.border.copy(alpha = WARNING_BORDER_ALPHA)
                },
                iconTint = if (isDisconnected) MaterialTheme.colorScheme.error else palette.accent,
                textColor = if (isDisconnected) MaterialTheme.colorScheme.onErrorContainer else palette.onContainer,
                title = stringResource(R.string.morning_hrv_rr_dropout_title),
                body = stringResource(R.string.morning_hrv_rr_dropout_hint),
                tag = "morning_hrv_rr_dropout_guidance"
            )
        }
    }
}

@Composable
private fun GuidanceBox(
    containerColor: androidx.compose.ui.graphics.Color,
    borderColor: androidx.compose.ui.graphics.Color?,
    iconTint: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color,
    title: String?,
    body: String,
    tag: String
) {
    val boxModifier = Modifier
        .fillMaxWidth()
        .let { if (borderColor != null) it.border(1.dp, borderColor, RoundedCornerShape(8.dp)) else it }
        .testTag(tag)
    Surface(shape = RoundedCornerShape(8.dp), color = containerColor, modifier = boxModifier) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (title != null) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = textColor
                    )
                }
                Text(text = body, style = MaterialTheme.typography.bodySmall, color = textColor)
            }
        }
    }
}

/**
 * Amber warning banner displayed when artifact rate exceeds 5.0% (`REQ-PER-032.5`).
 */
@Composable
private fun ArtifactWarningCard(
    artifactRatePct: Double,
    isOpticalPpi: Boolean = false,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = TTColor.ArtifactWarningContainer
        ),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, TTColor.ArtifactWarningBorder, RoundedCornerShape(12.dp))
            .testTag("morning_hrv_artifact_warning_card")
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = TTColor.ArtifactWarningTitle,
                modifier = Modifier.size(24.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.morning_hrv_artifact_warning_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TTColor.ArtifactWarningTitle
                )
                val descRes = if (isOpticalPpi) {
                    R.string.morning_hrv_optical_artifact_warning_desc
                } else {
                    R.string.morning_hrv_artifact_warning_desc
                }
                Text(
                    text = stringResource(descRes, artifactRatePct),
                    style = MaterialTheme.typography.bodySmall,
                    color = TTColor.ArtifactWarningDesc
                )
            }
        }
    }
}

/**
 * Amber warning banner displayed when completed measurement exhibits firmware smoothing
 * or synthetic quantization (`REQ-TRK-068.3`).
 */
@Composable
private fun SmoothedSignalWarningCard(
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = TTColor.ArtifactWarningContainer
        ),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, TTColor.ArtifactWarningBorder, RoundedCornerShape(12.dp))
            .testTag("morning_hrv_smoothed_warning_card")
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = TTColor.ArtifactWarningTitle,
                modifier = Modifier.size(24.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.morning_hrv_smoothed_warning_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TTColor.ArtifactWarningTitle
                )
                Text(
                    text = stringResource(R.string.morning_hrv_smoothed_warning_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TTColor.ArtifactWarningDesc
                )
            }
        }
    }
}

/**
 * Result card displaying post-hoc computed resting HRV metrics and SWC readiness classification (`REQ-PER-032.5`).
 */
@Composable
internal fun ReadinessResultCard(
    entry: HrvReadinessEntry,
    readinessResult: HrvReadinessResult?,
    isSaved: Boolean = false,
    isAutoSaved: Boolean = false,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.morning_hrv_result_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (entry.sensorModality == HrvSensorModality.OPTICAL_PPI) {
                    OpticalPpiProvenanceBadge()
                }
            }
            if (isSaved) {
                SavedConfirmationBanner(isAutoSaved = isAutoSaved)
            }
            if (readinessResult != null) {
                ReadinessStatusPill(readinessResult = readinessResult)
            }
            ReadinessMetricsSummary(entry = entry)
        }
    }
}

@Composable
private fun ReadinessStatusPill(readinessResult: HrvReadinessResult) {
    val (statusBg, statusFg, statusText) = when (readinessResult.status) {
        ReadinessStatus.OPTIMAL -> Triple(
            TTColor.ReadinessOptimal,
            TTColor.ReadinessOnStatus,
            stringResource(R.string.morning_hrv_status_optimal)
        )
        ReadinessStatus.FATIGUED_LOW -> Triple(
            TTColor.ReadinessFatigued,
            TTColor.ReadinessOnStatus,
            stringResource(R.string.morning_hrv_status_fatigued_low)
        )
        ReadinessStatus.ABOVE_NORMAL -> Triple(
            TTColor.ReadinessElevated,
            TTColor.ReadinessOnStatus,
            stringResource(R.string.morning_hrv_status_elevated)
        )
        ReadinessStatus.CALIBRATING -> Triple(
            TTColor.ReadinessCalibrating,
            TTColor.ReadinessOnStatus,
            calibrationStatusLabel(readinessResult)
        )
    }

    Surface(shape = RoundedCornerShape(8.dp), color = statusBg, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = statusFg,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 16.dp)
        )
    }
}

@Composable
private fun calibrationStatusLabel(readinessResult: HrvReadinessResult): String =
    when (readinessResult.calibrationState) {
        CalibrationProgressState.BASELINE_60D -> stringResource(
            R.string.morning_hrv_calibration_baseline_progress,
            readinessResult.n60d,
            HrvReadinessCalculator.MIN_60D_DAYS
        )
        CalibrationProgressState.WEEKLY_7D -> stringResource(
            R.string.morning_hrv_calibration_weekly_progress,
            readinessResult.n7d,
            HrvReadinessCalculator.MIN_7D_DAYS
        )
        CalibrationProgressState.COMPLETE -> stringResource(R.string.morning_hrv_calibration_complete)
    }

@Composable
private fun ReadinessMetricsSummary(entry: HrvReadinessEntry) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.morning_hrv_summary_rmssd, entry.rmssdMs ?: 0.0),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.morning_hrv_summary_ln_rmssd, entry.lnRmssd ?: 0.0),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = stringResource(R.string.morning_hrv_summary_resting_hr, entry.restingHrBpm ?: 0),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (entry.sdnnMs != null) {
            Text(
                text = stringResource(R.string.morning_hrv_summary_sdnn, entry.sdnnMs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (entry.artifactRatePct != null) {
            Text(
                text = stringResource(R.string.morning_hrv_summary_artifact_rate, entry.artifactRatePct),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (entry.sleepDurationMin != null) {
            HrvSleepSummaryRow(
                entry = entry,
                modifier = Modifier.testTag("morning_hrv_result_sleep_summary")
            )
        }
        if (!entry.contextTags.isNullOrBlank()) {
            HrvContextTagBadgesRow(
                contextTags = entry.contextTags,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag("morning_hrv_result_context_tags")
            )
        }
    }
}

private const val DIVIDER_ALPHA = 0.4f
private const val DARK_WARNING_BG_ALPHA = 0.55f
private const val LIGHT_WARNING_BG_ALPHA = 0.45f
private const val WARNING_BORDER_ALPHA = 0.7f
private const val ERROR_BORDER_ALPHA = 0.5f
private const val SURFACE_HINT_ALPHA = 0.7f
private const val PULSE_MIN_SCALE = 1.0f
private const val PULSE_MAX_SCALE = 1.2f
private const val PULSE_DURATION_MS = 600
