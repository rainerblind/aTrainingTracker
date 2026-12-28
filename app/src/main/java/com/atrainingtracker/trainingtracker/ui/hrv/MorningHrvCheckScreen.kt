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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.ui.tracking.HrvInfoBottomSheet

private const val DIVIDER_ALPHA = 0.4f
private const val CARD_CORNER_DP = 12
private const val SAVE_WELLNESS_MIN_HEIGHT_DP = 52

/**
 * Bundled user-interaction callbacks threaded across internal [MorningHrvCheckScreen] layout layers
 * (`REQ-UI-2826.1`), replacing 18-parameter lambda repetition.
 */
internal data class MorningHrvActions(
    val onPostureSelected: (HrvPosture) -> Unit = {},
    val onDurationSelected: (Int) -> Unit = {},
    val onSleepDurationChange: (Int) -> Unit = {},
    val onSleepBedtimeChange: (Int) -> Unit = {},
    val onSleepWakeChange: (Int) -> Unit = {},
    val onSleepQualityChange: (Int) -> Unit = {},
    val onMorningEnergyChange: (Int) -> Unit = {},
    val onMuscleFeelChange: (Int) -> Unit = {},
    val onToggleContextTag: (String) -> Unit = {},
    val onAlcoholPortionsChange: (Int) -> Unit = {},
    val onStructuredTagDetailsChange: (String, StructuredHrvTagDetails) -> Unit = { _, _ -> },
    val onStart: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onFinishExtensionNow: () -> Unit = {},
    val onDiscard: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onDone: () -> Unit = {},
    val onSaveStandaloneWellness: () -> Unit = {},
    val onDismissProtocolHint: () -> Unit = {}
)

/**
 * Screen presenting guided morning resting HRV acquisition protocol (`REQ-PER-032`)
 * and subjective sleep & wellness logging (`REQ-HRV-040`, `REQ-HRV-043`, `REQ-HRV-045`).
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
@Suppress("LongParameterList")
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
    val actions = MorningHrvActions(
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
            actions = actions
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
    actions: MorningHrvActions
) {
    val useUnifiedPinnedScaffold = !isPureWellnessMode && uiState.enableMorningSleepAndWellness
    if (useUnifiedPinnedScaffold) {
        UnifiedPinnedMorningHrvScaffoldBody(
            uiState = uiState,
            innerPadding = innerPadding,
            actions = actions
        )
    } else {
        ScrollableMorningHrvScaffoldBody(
            uiState = uiState,
            isPureWellnessMode = isPureWellnessMode,
            innerPadding = innerPadding,
            actions = actions
        )
    }
}

@Composable
private fun ScrollableMorningHrvScaffoldBody(
    uiState: MorningHrvUiState,
    isPureWellnessMode: Boolean,
    innerPadding: PaddingValues,
    actions: MorningHrvActions
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val errorText = uiState.errorMessageResId?.let { stringResource(it) } ?: uiState.errorMessage
        if (errorText != null) {
            MorningHrvErrorBanner(errorText = errorText)
        }
        if (isPureWellnessMode) {
            PureWellnessBody(uiState = uiState, actions = actions)
        } else {
            FullHrvBody(uiState = uiState, actions = actions)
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
    actions: MorningHrvActions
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

    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        PinnedLiveHrvBar(
            uiState = uiState,
            onStart = actions.onStart,
            onCancel = actions.onCancel,
            onFinishExtensionNow = actions.onFinishExtensionNow,
            onDiscard = actions.onDiscard,
            onSave = actions.onSave,
            onDone = actions.onDone,
            modifier = Modifier.testTag("morning_hrv_pinned_live_bar")
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
        UnifiedPinnedScrollableContent(
            uiState = uiState,
            palette = palette,
            scrollState = scrollState,
            anchorState = anchorState,
            actions = actions,
            modifier = Modifier.weight(1f).fillMaxWidth()
        )
    }
}

@Composable
private fun UnifiedPinnedScrollableContent(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette,
    scrollState: ScrollState,
    anchorState: SlotScrollCompensationState,
    actions: MorningHrvActions,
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
                onDismiss = actions.onDismissProtocolHint,
                modifier = Modifier.testTag("morning_hrv_protocol_card")
            )
        }
        val isPostureLocked = uiState.phase != MorningHrvPhase.READY &&
            uiState.phase != MorningHrvPhase.STABILIZING
        CollapsiblePostureDurationCard(
            selectedPosture = uiState.posture,
            selectedDurationSec = uiState.durationSec,
            isLocked = isPostureLocked,
            onPostureSelected = actions.onPostureSelected,
            onDurationSelected = actions.onDurationSelected,
            modifier = Modifier.testTag("morning_hrv_posture_duration_card")
        )
        UnifiedInfoOrResultSlot(
            uiState = uiState,
            palette = palette,
            onDone = actions.onDone,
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
            actions = actions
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
        shape = RoundedCornerShape(CARD_CORNER_DP.dp),
        modifier = Modifier.fillMaxWidth().testTag("morning_hrv_error_banner")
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
private fun PureWellnessBody(uiState: MorningHrvUiState, actions: MorningHrvActions) {
    MorningWellnessInputCard(
        uiState,
        actions.onSleepDurationChange,
        actions.onSleepQualityChange,
        actions.onMorningEnergyChange,
        actions.onMuscleFeelChange,
        actions.onToggleContextTag,
        actions.onAlcoholPortionsChange,
        actions.onSleepBedtimeChange,
        actions.onSleepWakeChange,
        Modifier.testTag("morning_hrv_wellness_card"),
        actions.onStructuredTagDetailsChange
    )
    Spacer(modifier = Modifier.height(8.dp))
    ActionButtonsSection(
        uiState = uiState,
        isPureWellnessMode = true,
        onStart = {},
        onCancel = {},
        onDiscard = {},
        onSave = {},
        onSaveStandaloneWellness = actions.onSaveStandaloneWellness
    )
}

@Composable
private fun FullHrvBody(uiState: MorningHrvUiState, actions: MorningHrvActions) {
    if (!uiState.protocolHintDismissed) {
        CompactWakingProtocolHint(
            onDismiss = actions.onDismissProtocolHint,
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
            onPostureSelected = actions.onPostureSelected,
            onDurationSelected = actions.onDurationSelected,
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
        onStart = actions.onStart,
        onCancel = actions.onCancel,
        onFinishExtensionNow = actions.onFinishExtensionNow,
        onDiscard = actions.onDiscard,
        onSave = actions.onSave,
        onDone = actions.onDone
    )
    if (uiState.enableMorningSleepAndWellness) {
        MorningWellnessSection(
            uiState = uiState,
            showLeadingDivider = true,
            actions = actions
        )
    }
}

@Composable
private fun MorningWellnessSection(
    uiState: MorningHrvUiState,
    showLeadingDivider: Boolean,
    showDoneButton: Boolean = false,
    actions: MorningHrvActions
) {
    if (showLeadingDivider) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA))
    }
    MorningWellnessInputCard(
        uiState,
        actions.onSleepDurationChange,
        actions.onSleepQualityChange,
        actions.onMorningEnergyChange,
        actions.onMuscleFeelChange,
        actions.onToggleContextTag,
        actions.onAlcoholPortionsChange,
        actions.onSleepBedtimeChange,
        actions.onSleepWakeChange,
        Modifier.testTag("morning_hrv_wellness_card"),
        actions.onStructuredTagDetailsChange
    )
    OutlinedButton(
        onClick = actions.onSaveStandaloneWellness,
        enabled = !uiState.isWellnessSaved,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SAVE_WELLNESS_MIN_HEIGHT_DP.dp)
            .testTag("morning_hrv_save_wellness_secondary_button"),
        shape = RoundedCornerShape(CARD_CORNER_DP.dp)
    ) {
        SaveWellnessButtonContent(isWellnessSaved = uiState.isWellnessSaved)
    }
    uiState.wellnessAutoSavedNoticeResId?.let { noticeResId ->
        WellnessAutoSavedBanner(messageResId = noticeResId)
    }
    if (showDoneButton) {
        ProminentDoneButton(
            onClick = actions.onDone,
            testTag = "morning_hrv_wellness_done_button"
        )
    }
}
