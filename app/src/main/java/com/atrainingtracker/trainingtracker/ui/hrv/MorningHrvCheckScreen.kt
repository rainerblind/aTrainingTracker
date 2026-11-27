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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import java.util.Locale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.luminance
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
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarning
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.HrvInfoBottomSheet
import kotlinx.coroutines.launch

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
    forceFullHrv: Boolean = false,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    val currentView = LocalView.current
    val keepAwake = uiState.phase == MorningHrvPhase.STABILIZING || uiState.phase == MorningHrvPhase.MEASURING
    DisposableEffect(keepAwake) {
        currentView.keepScreenOn = keepAwake
        onDispose {
            currentView.keepScreenOn = false
        }
    }

    MorningHrvCheckContent(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        forceFullHrv = forceFullHrv,
        onPostureSelected = viewModel::setPosture,
        onDurationSelected = viewModel::setDurationSec,
        onSleepDurationChange = viewModel::setSleepDurationMinutes,
        onSleepQualityChange = viewModel::setSleepQuality,
        onMorningEnergyChange = viewModel::setMorningEnergy,
        onMuscleSorenessChange = viewModel::setMuscleSoreness,
        onToggleContextTag = viewModel::toggleContextTag,
        onStart = viewModel::startMeasurement,
        onCancel = viewModel::cancelMeasurement,
        onDiscard = viewModel::resetMeasurement,
        onSave = {
            coroutineScope.launch {
                val rowId = viewModel.saveReading()
                if (rowId > 0) {
                    Toast.makeText(
                        context,
                        R.string.morning_hrv_saved_toast,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        },
        onSaveStandaloneWellness = {
            coroutineScope.launch {
                val rowId = viewModel.saveStandaloneWellness()
                if (rowId > 0) {
                    Toast.makeText(
                        context,
                        R.string.morning_hrv_wellness_saved_toast,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        },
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
    onSleepQualityChange: (Int) -> Unit = {},
    onMorningEnergyChange: (Int) -> Unit = {},
    onMuscleSorenessChange: (Int) -> Unit = {},
    onToggleContextTag: (String) -> Unit = {},
    onStart: () -> Unit = {},
    onCancel: () -> Unit = {},
    onDiscard: () -> Unit = {},
    onSave: () -> Unit = {},
    onSaveStandaloneWellness: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showInfoSheet by remember { mutableStateOf(false) }
    val isPureWellnessMode = !forceFullHrv &&
        !uiState.showMorningCheckOnStartScreen &&
        uiState.enableMorningSleepAndWellness &&
        uiState.phase == MorningHrvPhase.READY

    Scaffold(
        topBar = {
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
                            onClick = { showInfoSheet = true },
                            modifier = Modifier.testTag("morning_hrv_info_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = stringResource(R.string.hrv_info_title)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        modifier = modifier
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Error banner if any
            val errorText = uiState.errorMessageResId?.let { stringResource(it) } ?: uiState.errorMessage
            if (errorText != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            if (isPureWellnessMode) {
                // Pure Wellness Mode (REQ-HRV-043): Wellness inputs + promoted primary Save CTA
                MorningWellnessInputCard(
                    uiState = uiState,
                    onSleepDurationChange = onSleepDurationChange,
                    onSleepQualityChange = onSleepQualityChange,
                    onMorningEnergyChange = onMorningEnergyChange,
                    onMuscleSorenessChange = onMuscleSorenessChange,
                    onToggleContextTag = onToggleContextTag,
                    modifier = Modifier.testTag("morning_hrv_wellness_card")
                )

                Spacer(modifier = Modifier.height(8.dp))

                ActionButtonsSection(
                    uiState = uiState,
                    isPureWellnessMode = true,
                    onStart = onStart,
                    onCancel = onCancel,
                    onDiscard = onDiscard,
                    onSave = onSave,
                    onSaveStandaloneWellness = onSaveStandaloneWellness
                )
            } else {
                // 1. Cohesive HRV Measurement Block: Protocol -> Posture/Duration -> Pacing/Sensor Status -> Primary CTA
                WakingProtocolChecklistCard(
                    modifier = Modifier.testTag("morning_hrv_protocol_card")
                )

                if (uiState.phase == MorningHrvPhase.READY) {
                    PostureAndDurationCard(
                        selectedPosture = uiState.posture,
                        selectedDurationSec = uiState.durationSec,
                        onPostureSelected = onPostureSelected,
                        onDurationSelected = onDurationSelected,
                        modifier = Modifier.testTag("morning_hrv_posture_duration_card")
                    )
                }

                if (uiState.isOpticalPpiSession) {
                    OpticalPpiGuidanceCard()
                }

                MeasurementPacingCard(
                    uiState = uiState,
                    modifier = Modifier.testTag("morning_hrv_pacing_card")
                )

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
                        readinessResult = uiState.readinessResult
                    )
                }

                // Keep Start Measurement / Cancel directly beneath Pacing Card before optional Wellness section
                if (uiState.phase != MorningHrvPhase.COMPLETED) {
                    ActionButtonsSection(
                        uiState = uiState,
                        isPureWellnessMode = false,
                        onStart = onStart,
                        onCancel = onCancel,
                        onDiscard = onDiscard,
                        onSave = onSave
                    )
                }

                // 2. Separate Morning Sleep & Wellness Section below the HRV block (ATT-9318, REQ-HRV-040)
                if (uiState.enableMorningSleepAndWellness) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    MorningWellnessInputCard(
                        uiState = uiState,
                        onSleepDurationChange = onSleepDurationChange,
                        onSleepQualityChange = onSleepQualityChange,
                        onMorningEnergyChange = onMorningEnergyChange,
                        onMuscleSorenessChange = onMuscleSorenessChange,
                        onToggleContextTag = onToggleContextTag,
                        modifier = Modifier.testTag("morning_hrv_wellness_card")
                    )
                    if (uiState.phase == MorningHrvPhase.READY) {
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
                    }
                }

                if (uiState.phase == MorningHrvPhase.COMPLETED) {
                    Spacer(modifier = Modifier.height(8.dp))
                    ActionButtonsSection(
                        uiState = uiState,
                        isPureWellnessMode = false,
                        onStart = onStart,
                        onCancel = onCancel,
                        onDiscard = onDiscard,
                        onSave = onSave
                    )
                }
            }
        }
    }

    if (showInfoSheet && !isPureWellnessMode) {
        HrvInfoBottomSheet(
            onDismissRequest = { showInfoSheet = false },
            signalQualityStatus = uiState.signalQualityStatus
        )
    }
}

/**
 * Educational instructions card for standardized morning protocol (`REQ-PER-032.2`).
 */
@Composable
private fun WakingProtocolChecklistCard(modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.morning_hrv_instructions_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = stringResource(R.string.morning_hrv_instructions_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Sticky posture and measurement duration selection chips (`REQ-PER-032.1`, `REQ-PER-032.2`).
 */
@Composable
private fun PostureAndDurationCard(
    selectedPosture: HrvPosture,
    selectedDurationSec: Int,
    onPostureSelected: (HrvPosture) -> Unit,
    onDurationSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.morning_hrv_posture_label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = selectedPosture == HrvPosture.SUPINE,
                    onClick = { onPostureSelected(HrvPosture.SUPINE) },
                    label = {
                        Text(
                            text = stringResource(R.string.morning_hrv_posture_supine),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
                FilterChip(
                    selected = selectedPosture == HrvPosture.SEATED,
                    onClick = { onPostureSelected(HrvPosture.SEATED) },
                    label = {
                        Text(
                            text = stringResource(R.string.morning_hrv_posture_seated),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
                FilterChip(
                    selected = selectedPosture == HrvPosture.STANDING,
                    onClick = { onPostureSelected(HrvPosture.STANDING) },
                    label = {
                        Text(
                            text = stringResource(R.string.morning_hrv_posture_standing),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
            }

            Text(
                text = stringResource(R.string.morning_hrv_duration_label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            ) {
                val durations = listOf(
                    MorningHrvCheckViewModel.DURATION_STANDARD_SEC to stringResource(R.string.morning_hrv_duration_60s),
                    MorningHrvCheckViewModel.DURATION_EXTENDED_SEC to stringResource(R.string.morning_hrv_duration_120s)
                )
                durations.forEachIndexed { index, (durationSec, label) ->
                    val selected = selectedDurationSec == durationSec
                    SegmentedButton(
                        selected = selected,
                        onClick = { onDurationSelected(durationSec) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = durations.size),
                        icon = {},
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pacing card displaying phase indicator, countdown timer, live heart rate telemetry,
 * 3-state HR/RR-PPI readiness status, and live mid-measurement RR dropout guidance
 * (`REQ-PER-032.1`, `REQ-PER-032.3`, `REQ-HRV-052.3`, `REQ-HRV-052.4`).
 */
@Composable
private fun MeasurementPacingCard(
    uiState: MorningHrvUiState,
    modifier: Modifier = Modifier
) {
    val isReady = uiState.phase == MorningHrvPhase.READY
    val isSensorMissingInReady = isReady && uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR
    val isHrConnectedNoRrInReady = isReady && uiState.sensorReadiness == MorningHrvSensorReadiness.HR_CONNECTED_NO_RR
    val isRrLostDuringActive = uiState.isRrSignalLostDuringMeasurement
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val warningContainer = if (isDarkSurface) DarkWarningContainer else LightWarningContainer
    val onWarningContainer = if (isDarkSurface) DarkOnWarningContainer else LightOnWarningContainer
    val warningAccent = if (isDarkSurface) DarkWarning else LightWarning
    val warningText = if (isDarkSurface) DarkWarning else LightWarningAction
    val warningBorder = if (isDarkSurface) DarkWarning else LightWarningBorder

    val infiniteTransition = rememberInfiniteTransition(label = "HeartbeatTransition")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "PulseScale"
    )

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Phase & sensor readiness indicator badge
            val phaseLabel = when {
                isSensorMissingInReady -> stringResource(R.string.morning_hrv_state_no_sensor)
                isHrConnectedNoRrInReady -> stringResource(R.string.morning_hrv_state_no_rr)
                uiState.phase == MorningHrvPhase.READY -> stringResource(R.string.morning_hrv_state_ready)
                uiState.phase == MorningHrvPhase.STABILIZING -> stringResource(R.string.morning_hrv_state_stabilizing, uiState.remainingSec)
                uiState.phase == MorningHrvPhase.MEASURING -> stringResource(
                    R.string.morning_hrv_state_measuring,
                    uiState.durationSec - uiState.remainingSec,
                    uiState.durationSec
                )
                else -> stringResource(R.string.morning_hrv_state_completed)
            }

            Surface(
                shape = CircleShape,
                color = when {
                    isSensorMissingInReady -> MaterialTheme.colorScheme.errorContainer
                    isHrConnectedNoRrInReady -> warningContainer
                    uiState.phase == MorningHrvPhase.READY -> MaterialTheme.colorScheme.surfaceVariant
                    uiState.phase == MorningHrvPhase.STABILIZING -> MaterialTheme.colorScheme.secondaryContainer
                    uiState.phase == MorningHrvPhase.MEASURING -> MaterialTheme.colorScheme.primaryContainer
                    else -> TTColor.ReadinessOptimal
                },
                modifier = Modifier.testTag("morning_hrv_sensor_status_badge")
            ) {
                Text(
                    text = phaseLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        isSensorMissingInReady -> MaterialTheme.colorScheme.onErrorContainer
                        isHrConnectedNoRrInReady -> onWarningContainer
                        uiState.phase == MorningHrvPhase.READY -> MaterialTheme.colorScheme.onSurfaceVariant
                        uiState.phase == MorningHrvPhase.STABILIZING -> MaterialTheme.colorScheme.onSecondaryContainer
                        uiState.phase == MorningHrvPhase.MEASURING -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> TTColor.ReadinessOnStatus
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            // Big Countdown Timer
            if (uiState.phase == MorningHrvPhase.STABILIZING || uiState.phase == MorningHrvPhase.MEASURING) {
                Text(
                    text = "${uiState.remainingSec}s",
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Live Heart Rate & Beat counter
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val hasActiveBpm = !isSensorMissingInReady && uiState.currentHeartRateBpm != null
                val iconScale = if (hasActiveBpm) pulseScale else 1.0f
                Icon(
                    imageVector = Icons.Default.Favorite,
                    contentDescription = null,
                    tint = if (hasActiveBpm) TTColor.HeartRateRed else MaterialTheme.colorScheme.outline,
                    modifier = Modifier
                        .size(28.dp)
                        .scale(iconScale)
                )

                Column {
                    Text(
                        text = if (uiState.currentHeartRateBpm != null) {
                            "${uiState.currentHeartRateBpm} bpm"
                        } else {
                            "-- bpm"
                        },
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
                    } else if (uiState.phase == MorningHrvPhase.MEASURING) {
                        Text(
                            text = stringResource(R.string.morning_hrv_beat_count, uiState.beatCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (isSensorMissingInReady) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("morning_hrv_no_sensor_guidance")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.morning_hrv_no_sensor_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (isHrConnectedNoRrInReady) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = warningContainer.copy(alpha = if (isDarkSurface) 0.55f else 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, warningBorder.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                        .testTag("morning_hrv_no_rr_guidance")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = warningAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.morning_hrv_no_rr_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = onWarningContainer
                        )
                    }
                }
            } else if (isRrLostDuringActive) {
                val isDisconnected = uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR
                val bannerContainer = if (isDisconnected) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    warningContainer.copy(alpha = if (isDarkSurface) 0.55f else 0.45f)
                }
                val bannerContent = if (isDisconnected) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    onWarningContainer
                }
                val bannerIconTint = if (isDisconnected) {
                    MaterialTheme.colorScheme.error
                } else {
                    warningAccent
                }
                val bannerBorder = if (isDisconnected) {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                } else {
                    warningBorder.copy(alpha = 0.7f)
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = bannerContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, bannerBorder, RoundedCornerShape(8.dp))
                        .testTag("morning_hrv_rr_dropout_guidance")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = bannerIconTint,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.morning_hrv_rr_dropout_title),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = bannerContent
                            )
                            Text(
                                text = stringResource(R.string.morning_hrv_rr_dropout_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = bannerContent
                            )
                        }
                    }
                }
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
 * Amber warning banner displayed when completed measurement exhibits firmware smoothing or synthetic quantization (`REQ-TRK-068.3`).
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
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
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

            // Autonomic Readiness Status Pill
            if (readinessResult != null) {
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
                    ReadinessStatus.CALIBRATING -> {
                        val calibrationText = when (readinessResult.calibrationState) {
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
                            CalibrationProgressState.COMPLETE -> stringResource(
                                R.string.morning_hrv_calibration_complete
                            )
                        }
                        Triple(
                            TTColor.ReadinessCalibrating,
                            TTColor.ReadinessOnStatus,
                            calibrationText
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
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

            // Metrics Summary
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
            }
        }
    }
}

/**
 * Action button bar managing lifecycle operations (`REQ-PER-032.1`, `REQ-PER-032.5`, `REQ-HRV-040`, `REQ-HRV-043`).
 */
@Composable
private fun ActionButtonsSection(
    uiState: MorningHrvUiState,
    isPureWellnessMode: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onSaveStandaloneWellness: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxWidth()) {
        when (uiState.phase) {
            MorningHrvPhase.READY -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isPureWellnessMode) {
                        Button(
                            onClick = onSaveStandaloneWellness,
                            enabled = !uiState.isWellnessSaved,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("morning_hrv_save_wellness_primary_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = if (uiState.isWellnessSaved) {
                                ButtonDefaults.buttonColors(
                                    containerColor = TTColor.ReadinessOptimal,
                                    contentColor = TTColor.ReadinessOnStatus,
                                    disabledContainerColor = TTColor.ReadinessOptimal,
                                    disabledContentColor = TTColor.ReadinessOnStatus
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            }
                        ) {
                            SaveWellnessButtonContent(isWellnessSaved = uiState.isWellnessSaved)
                        }
                    } else {
                        Button(
                            onClick = onStart,
                            enabled = uiState.canStartMeasurement,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("morning_hrv_start_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.morning_hrv_btn_start),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            MorningHrvPhase.STABILIZING, MorningHrvPhase.MEASURING -> {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.morning_hrv_btn_cancel),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            MorningHrvPhase.COMPLETED -> {
                val recommendDiscard = uiState.highArtifactWarning ||
                    uiState.signalQualityStatus in setOf(
                        HrvSignalQualityStatus.SMOOTHED_STREAM,
                        HrvSignalQualityStatus.QUANTIZED_SYNTHETIC,
                        HrvSignalQualityStatus.HIGH_ARTIFACTS
                    )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (recommendDiscard && !uiState.isSaved) {
                        // Highlight Discard as primary filled Button when discard is recommended
                        Button(
                            onClick = onDiscard,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.morning_hrv_btn_discard),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onSave,
                            enabled = !uiState.isSaved,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.morning_hrv_btn_save),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        // Standard hierarchy: Discard is OutlinedButton, Save is filled Button
                        OutlinedButton(
                            onClick = onDiscard,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.morning_hrv_btn_discard),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = onSave,
                            enabled = !uiState.isSaved,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = if (uiState.isSaved) {
                                ButtonDefaults.buttonColors(
                                    containerColor = TTColor.ReadinessOptimal
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            }
                        ) {
                            if (uiState.isSaved) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.morning_hrv_btn_saved),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.morning_hrv_btn_save),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared label and saved-checkmark content for standalone wellness save buttons.
 */
@Composable
private fun SaveWellnessButtonContent(isWellnessSaved: Boolean) {
    if (isWellnessSaved) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.morning_hrv_btn_saved),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    } else {
        Text(
            text = stringResource(R.string.morning_hrv_btn_save_wellness),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Interactive subjective sleep and morning wellness input card (`REQ-HRV-038`, `REQ-HRV-040`, `REQ-HRV-041`).
 */
@Composable
private fun MorningWellnessInputCard(
    uiState: MorningHrvUiState,
    onSleepDurationChange: (Int) -> Unit,
    onSleepQualityChange: (Int) -> Unit,
    onMorningEnergyChange: (Int) -> Unit,
    onMuscleSorenessChange: (Int) -> Unit,
    onToggleContextTag: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.morning_hrv_wellness_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            val hasAnyDimensionEnabled = uiState.enableSleepDurationAndQuality ||
                uiState.enableMorningEnergy ||
                uiState.enableMuscleSoreness ||
                uiState.enableContextTags
            if (!hasAnyDimensionEnabled) {
                Text(
                    text = stringResource(R.string.morning_hrv_wellness_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("morning_hrv_wellness_empty_hint")
                )
            }

            // Sleep Duration & Quality
            if (uiState.enableSleepDurationAndQuality) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val hours = uiState.sleepDurationMinutes / 60
                    val mins = uiState.sleepDurationMinutes % 60
                    val locale = LocalConfiguration.current.locales[0]
                    val durationText = String.format(locale, "%dh %02dm", hours, mins)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.morning_hrv_sleep_duration_label, durationText),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Slider(
                        value = uiState.sleepDurationMinutes.toFloat(),
                        onValueChange = { onSleepDurationChange(it.toInt()) },
                        valueRange = 180f..720f,
                        steps = 35
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.morning_hrv_sleep_quality_label, uiState.sleepQuality1To5),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        (1..5).forEachIndexed { index, score ->
                            SegmentedButton(
                                selected = uiState.sleepQuality1To5 == score,
                                onClick = { onSleepQualityChange(score) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = 5)
                            ) {
                                Text("$score")
                            }
                        }
                    }
                }
            }

            // Morning Energy / Feel
            if (uiState.enableMorningEnergy) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.morning_hrv_morning_energy_label, uiState.morningEnergy1To5),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        (1..5).forEachIndexed { index, score ->
                            SegmentedButton(
                                selected = uiState.morningEnergy1To5 == score,
                                onClick = { onMorningEnergyChange(score) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = 5)
                            ) {
                                Text("$score")
                            }
                        }
                    }
                }
            }

            // Muscle Soreness (optional)
            if (uiState.enableMuscleSoreness) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.morning_hrv_muscle_soreness_label, uiState.muscleSoreness1To5),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        (1..5).forEachIndexed { index, score ->
                            SegmentedButton(
                                selected = uiState.muscleSoreness1To5 == score,
                                onClick = { onMuscleSorenessChange(score) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = 5)
                            ) {
                                Text("$score")
                            }
                        }
                    }
                }
            }

            // Context Tags (optional)
            if (uiState.enableContextTags) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.morning_hrv_context_tags_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("morning_hrv_context_tags_flow_row")
                    ) {
                        val tags = listOf(
                            "Sick" to R.string.morning_hrv_tag_sick,
                            "Alcohol" to R.string.morning_hrv_tag_alcohol,
                            "Travel" to R.string.morning_hrv_tag_travel,
                            "Rest" to R.string.morning_hrv_tag_rest
                        )
                        for ((tagKey, strRes) in tags) {
                            FilterChip(
                                selected = uiState.selectedContextTags.contains(tagKey),
                                onClick = { onToggleContextTag(tagKey) },
                                label = {
                                    Text(
                                        text = stringResource(strRes),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                modifier = Modifier.testTag("morning_hrv_context_tag_$tagKey")
                            )
                        }
                    }
                }
            }
        }
    }
}
