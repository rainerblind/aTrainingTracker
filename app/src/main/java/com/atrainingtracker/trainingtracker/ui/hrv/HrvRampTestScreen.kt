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

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

private val MIN_TOUCH_TARGET_HEIGHT = 48.dp
private val SEGMENTED_BUTTON_PADDING = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
private const val SEGMENTED_LABEL_MIN_SP = 9f
private const val SEGMENTED_LABEL_MAX_SP = 13f
private const val SEGMENTED_LABEL_STEP_SP = 0.5f
private const val SECONDS_PER_MINUTE = 60
private const val STEP_DURATION_4_MIN_SEC = 240
private const val STEP_DURATION_3_MIN_SEC = 180

/**
 * Guided DFA a1 Progressive Step and Continuous Ramp Test Protocol Screen (`REQ-TRK-072`, `REQ-STB-059`).
 *
 * Implements:
 * 1. Pre-flight sensor validation ensuring beat-to-beat unsmoothed RR streaming and artifact rate <= 3.0%.
 * 2. Real-time step and continuous ramp target intensity and countdown timer.
 * 3. Live DFA a1, artifact rate %, HR, power, and unit-safe speed display (`SpeedFormatter`).
 * 4. Sub-exhaustion early completion detection banner alerting when a1 drops below cutoff for >= 60 s.
 * 5. Active-test Back navigation confirmation dialog (`AppDialogActions.DestructiveConfirmButton`).
 */
@Composable
fun HrvRampTestScreen(
    viewModel: HrvRampTestViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val displayUnit = runCatching { TrainingApplication.getUnit() }.getOrDefault(MyUnits.METRIC)

    HrvRampTestContent(
        uiState = uiState,
        unit = displayUnit,
        onNavigateBack = onNavigateBack,
        onSportSelected = { viewModel.setSport(it) },
        onProtocolTypeSelected = { viewModel.setProtocolType(it) },
        onStepDurationSelected = { viewModel.setStepDurationSec(it) },
        onStartTest = { viewModel.startProtocol() },
        onTransitionCooldown = { viewModel.transitionToCooldown() },
        onFinishTest = { viewModel.finishTest() },
        onCancelTest = { viewModel.cancelTest() },
        modifier = modifier
    )
}

/**
 * Stateless content container for [HrvRampTestScreen], enabling deterministic Compose UI testing
 * and multi-theme previews (`REQ-STB-059.4`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HrvRampTestContent(
    uiState: HrvRampTestUiState,
    unit: MyUnits = MyUnits.METRIC,
    onNavigateBack: () -> Unit,
    onSportSelected: (HrvTestSport) -> Unit,
    onProtocolTypeSelected: (HrvTestProtocolType) -> Unit,
    onStepDurationSelected: (Int) -> Unit,
    onStartTest: () -> Unit,
    onTransitionCooldown: () -> Unit,
    onFinishTest: () -> Unit,
    onCancelTest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActivePhase = HrvRampTestStateMachine.isActivePhase(uiState.phase)
    var showExitConfirmDialog by remember { mutableStateOf(false) }

    LaunchedEffect(isActivePhase) {
        if (!isActivePhase) {
            showExitConfirmDialog = false
        }
    }

    BackHandler(enabled = isActivePhase) {
        showExitConfirmDialog = true
    }

    val handleBackRequest: () -> Unit = {
        if (isActivePhase) {
            showExitConfirmDialog = true
        } else {
            onNavigateBack()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { HrvRampTestTopBar(onBackClick = handleBackRequest) }
    ) { innerPadding ->
        HrvRampTestPhaseBody(
            uiState = uiState,
            unit = unit,
            innerPadding = innerPadding,
            onNavigateBack = onNavigateBack,
            onSportSelected = onSportSelected,
            onProtocolTypeSelected = onProtocolTypeSelected,
            onStepDurationSelected = onStepDurationSelected,
            onStartTest = onStartTest,
            onTransitionCooldown = onTransitionCooldown,
            onFinishTest = onFinishTest,
            onCancelTest = onCancelTest
        )
    }

    if (showExitConfirmDialog) {
        ActiveTestExitConfirmationDialog(
            onDismiss = { showExitConfirmDialog = false },
            onConfirmAbort = {
                showExitConfirmDialog = false
                onCancelTest()
                onNavigateBack()
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HrvRampTestTopBar(onBackClick: () -> Unit) {
    TopAppBar(
        title = {
            Text(
                text = stringResource(R.string.hrv_test_title),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("hrv_test_title")
            )
        },
        navigationIcon = {
            IconButton(
                onClick = onBackClick,
                modifier = Modifier.testTag("hrv_test_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.hrv_test_btn_cancel)
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    )
}

@Composable
private fun HrvRampTestPhaseBody(
    uiState: HrvRampTestUiState,
    unit: MyUnits,
    innerPadding: PaddingValues,
    onNavigateBack: () -> Unit,
    onSportSelected: (HrvTestSport) -> Unit,
    onProtocolTypeSelected: (HrvTestProtocolType) -> Unit,
    onStepDurationSelected: (Int) -> Unit,
    onStartTest: () -> Unit,
    onTransitionCooldown: () -> Unit,
    onFinishTest: () -> Unit,
    onCancelTest: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .padding(horizontal = 16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = stringResource(R.string.hrv_test_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        when (uiState.phase) {
            HrvTestPhase.CONFIG -> {
                ProtocolConfigurationCard(
                    uiState = uiState,
                    onSportSelected = onSportSelected,
                    onProtocolTypeSelected = onProtocolTypeSelected,
                    onStepDurationSelected = onStepDurationSelected,
                    onStartTest = onStartTest
                )
            }
            HrvTestPhase.WARMUP,
            HrvTestPhase.TESTING,
            HrvTestPhase.EARLY_COMPLETION,
            HrvTestPhase.COOLDOWN -> {
                ActivePacingGuidanceCard(
                    uiState = uiState,
                    unit = unit,
                    onTransitionCooldown = onTransitionCooldown,
                    onFinishTest = onFinishTest,
                    onCancelTest = onCancelTest
                )
            }
            HrvTestPhase.FINISHED -> {
                ProtocolFinishedCard(onDone = onNavigateBack)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ActiveTestExitConfirmationDialog(
    onDismiss: () -> Unit,
    onConfirmAbort: () -> Unit
) {
    // Resolve localized strings in caller's LocalContext/LocalConfiguration before entering Dialog sub-composition
    val titleText = stringResource(R.string.hrv_test_exit_confirm_title)
    val messageText = stringResource(R.string.hrv_test_exit_confirm_message)
    val abortText = stringResource(R.string.hrv_test_exit_confirm_abort)
    val stayText = stringResource(R.string.hrv_test_exit_confirm_stay)

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("hrv_test_exit_confirm_dialog"),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        icon = {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(
                text = titleText,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = messageText,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = onConfirmAbort,
                text = abortText,
                modifier = Modifier.testTag("hrv_test_exit_confirm_abort_button")
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("hrv_test_exit_confirm_stay_button")
            ) {
                Text(
                    text = stayText,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Suppress("LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProtocolConfigurationCard(
    uiState: HrvRampTestUiState,
    onSportSelected: (HrvTestSport) -> Unit,
    onProtocolTypeSelected: (HrvTestProtocolType) -> Unit,
    onStepDurationSelected: (Int) -> Unit,
    onStartTest: () -> Unit
) {
    val config = uiState.config
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hrv_test_config_card"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Sport Selector
            Text(
                text = stringResource(R.string.hrv_test_sport_label),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hrv_test_sport_selector")
            ) {
                SegmentedButton(
                    selected = config.sport == HrvTestSport.CYCLING,
                    onClick = { onSportSelected(HrvTestSport.CYCLING) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    contentPadding = SEGMENTED_BUTTON_PADDING,
                    icon = {},
                    modifier = Modifier.testTag("hrv_test_sport_cycling_btn")
                ) {
                    SegmentedButtonLabel(text = stringResource(R.string.hrv_test_sport_cycling))
                }
                SegmentedButton(
                    selected = config.sport == HrvTestSport.RUNNING,
                    onClick = { onSportSelected(HrvTestSport.RUNNING) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    contentPadding = SEGMENTED_BUTTON_PADDING,
                    icon = {},
                    modifier = Modifier.testTag("hrv_test_sport_running_btn")
                ) {
                    SegmentedButtonLabel(text = stringResource(R.string.hrv_test_sport_running))
                }
            }

            // 2. Protocol Type Selector
            Text(
                text = stringResource(R.string.hrv_test_protocol_label),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hrv_test_protocol_selector")
            ) {
                SegmentedButton(
                    selected = config.protocolType == HrvTestProtocolType.GUIDED_STEP,
                    onClick = { onProtocolTypeSelected(HrvTestProtocolType.GUIDED_STEP) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    contentPadding = SEGMENTED_BUTTON_PADDING,
                    icon = {},
                    modifier = Modifier.testTag("hrv_test_protocol_step_btn")
                ) {
                    SegmentedButtonLabel(text = stringResource(R.string.hrv_test_protocol_step))
                }
                SegmentedButton(
                    selected = config.protocolType == HrvTestProtocolType.GUIDED_RAMP,
                    onClick = { onProtocolTypeSelected(HrvTestProtocolType.GUIDED_RAMP) },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    contentPadding = SEGMENTED_BUTTON_PADDING,
                    icon = {},
                    modifier = Modifier.testTag("hrv_test_protocol_ramp_btn")
                ) {
                    SegmentedButtonLabel(text = stringResource(R.string.hrv_test_protocol_ramp))
                }
            }

            // 3. Step Duration (if Step Protocol)
            if (config.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                Text(
                    text = stringResource(R.string.hrv_test_step_duration_label),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hrv_test_step_duration_selector")
                ) {
                    SegmentedButton(
                        selected = config.stepDurationSec == STEP_DURATION_4_MIN_SEC,
                        onClick = { onStepDurationSelected(STEP_DURATION_4_MIN_SEC) },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        contentPadding = SEGMENTED_BUTTON_PADDING,
                        icon = {},
                        modifier = Modifier.testTag("hrv_test_step_4min_btn")
                    ) {
                        SegmentedButtonLabel(text = stringResource(R.string.hrv_test_step_duration_4min))
                    }
                    SegmentedButton(
                        selected = config.stepDurationSec == STEP_DURATION_3_MIN_SEC,
                        onClick = { onStepDurationSelected(STEP_DURATION_3_MIN_SEC) },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        contentPadding = SEGMENTED_BUTTON_PADDING,
                        icon = {},
                        modifier = Modifier.testTag("hrv_test_step_3min_btn")
                    ) {
                        SegmentedButtonLabel(text = stringResource(R.string.hrv_test_step_duration_3min))
                    }
                }
            }

            // Dynamic Protocol Info & Pros/Cons Card
            ProtocolInfoCard(config = config)

            // Inline Sensor & Signal Status Card (REQ-TRK-072.3)
            InlineSensorStatusCard(uiState = uiState)

            // Direct Start Button (Single-screen setup)
            Button(
                onClick = onStartTest,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MIN_TOUCH_TARGET_HEIGHT)
                    .testTag("hrv_test_start_button"),
                enabled = uiState.canStartTest,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.hrv_test_btn_start),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Suppress("LongMethod")
@Composable
private fun ProtocolInfoCard(config: HrvRampTestConfig) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hrv_test_protocol_info_card"),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val titleText = if (config.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                val durMin = config.stepDurationSec / SECONDS_PER_MINUTE
                stringResource(R.string.hrv_test_title_step_fmt, durMin)
            } else {
                stringResource(R.string.hrv_test_title_ramp)
            }

            val badgeText = if (config.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                if (config.stepDurationSec == STEP_DURATION_4_MIN_SEC) {
                    stringResource(R.string.hrv_test_badge_step_4min)
                } else {
                    stringResource(R.string.hrv_test_badge_step_3min)
                }
            } else {
                stringResource(R.string.hrv_test_badge_ramp)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = badgeText,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Text(
                text = stringResource(R.string.hrv_test_info_procedure_label),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Step 1: Warmup
            val step1Text = if (config.sport == HrvTestSport.CYCLING) {
                stringResource(R.string.hrv_test_step1_warmup_cycling)
            } else {
                stringResource(R.string.hrv_test_step1_warmup_running)
            }
            ProtocolProcedureStepRow(stepLabel = "1.", text = step1Text)

            // Step 2: Progression
            val step2Text = if (config.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                val durMin = config.stepDurationSec / SECONDS_PER_MINUTE
                if (config.sport == HrvTestSport.CYCLING) {
                    stringResource(R.string.hrv_test_step2_step_cycling_fmt, durMin)
                } else {
                    stringResource(R.string.hrv_test_step2_step_running_fmt, durMin)
                }
            } else {
                if (config.sport == HrvTestSport.CYCLING) {
                    stringResource(R.string.hrv_test_step2_ramp_cycling)
                } else {
                    stringResource(R.string.hrv_test_step2_ramp_running)
                }
            }
            ProtocolProcedureStepRow(stepLabel = "2.", text = step2Text)

            // Step 3: Submaximal End
            ProtocolProcedureStepRow(
                stepLabel = "3.",
                text = stringResource(R.string.hrv_test_step3_completion)
            )

            // Pros and Cons
            val proText = if (config.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                if (config.stepDurationSec == STEP_DURATION_4_MIN_SEC) {
                    stringResource(R.string.hrv_test_pro_step_4min)
                } else {
                    stringResource(R.string.hrv_test_pro_step_3min)
                }
            } else {
                stringResource(R.string.hrv_test_pro_ramp)
            }

            val conText = if (config.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                if (config.stepDurationSec == STEP_DURATION_4_MIN_SEC) {
                    stringResource(R.string.hrv_test_con_step_4min)
                } else {
                    stringResource(R.string.hrv_test_con_step_3min)
                }
            } else if (config.sport == HrvTestSport.CYCLING) {
                stringResource(R.string.hrv_test_con_ramp)
            } else {
                stringResource(R.string.hrv_test_con_ramp_running)
            }

            Surface(
                shape = RoundedCornerShape(6.dp),
                color = TTColor.HrvSuccessGreen.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "+",
                        fontWeight = FontWeight.ExtraBold,
                        color = TTColor.HrvSuccessGreen,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "${stringResource(R.string.hrv_test_pro_label)} $proText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(6.dp),
                color = TTColor.HrvQualityModerate.copy(alpha = 0.12f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "–",
                        fontWeight = FontWeight.ExtraBold,
                        color = TTColor.HrvQualityModerate,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "${stringResource(R.string.hrv_test_con_label)} $conText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("hrv_test_protocol_con_text")
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentedButtonLabel(text: String) {
    val contentColor = LocalContentColor.current
    val baseStyle = MaterialTheme.typography.labelMedium
    val autoSize = remember {
        TextAutoSize.StepBased(
            minFontSize = SEGMENTED_LABEL_MIN_SP.sp,
            maxFontSize = SEGMENTED_LABEL_MAX_SP.sp,
            stepSize = SEGMENTED_LABEL_STEP_SP.sp
        )
    }
    BasicText(
        text = text,
        style = baseStyle,
        color = { contentColor },
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = autoSize
    )
}

@Composable
private fun ProtocolProcedureStepRow(stepLabel: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stepLabel,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodySmall
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Suppress("LongMethod")
@Composable
private fun InlineSensorStatusCard(uiState: HrvRampTestUiState) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hrv_test_inline_sensor_card"),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.hrv_test_preflight_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            val statusColor = when (uiState.sensorQualityTier) {
                SensorQualityTier.HIGH -> TTColor.HrvQualityHigh
                SensorQualityTier.MODERATE -> TTColor.HrvQualityModerate
                SensorQualityTier.UNSUITABLE -> MaterialTheme.colorScheme.error
            }

            val icon = when (uiState.sensorQualityTier) {
                SensorQualityTier.HIGH -> Icons.Default.Check
                SensorQualityTier.MODERATE, SensorQualityTier.UNSUITABLE -> Icons.Default.WarningAmber
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .background(statusColor.copy(alpha = 0.15f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    if (uiState.preFlightMessageResId != null) {
                        Text(
                            text = stringResource(uiState.preFlightMessageResId),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        uiState.currentHr?.let { hr ->
                            Text(
                                text = stringResource(R.string.hrv_test_live_hr_fmt, hr),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        uiState.preFlightArtifactRate?.let { art ->
                            Text(
                                text = stringResource(R.string.hrv_test_live_artifacts, art),
                                style = MaterialTheme.typography.bodySmall,
                                color = statusColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProtocolFinishedCard(
    onDone: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hrv_test_finished_card"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(TTColor.HrvSuccessGreen.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = TTColor.HrvSuccessGreen,
                    modifier = Modifier.size(36.dp)
                )
            }

            Text(
                text = stringResource(R.string.hrv_test_finished_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("hrv_test_finished_title")
            )

            Button(
                onClick = onDone,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MIN_TOUCH_TARGET_HEIGHT)
                    .testTag("hrv_test_done_button"),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.hrv_test_btn_done),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
