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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.ReadinessStatus
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

private const val HEADER_DIVIDER_ALPHA = 0.4f
private const val BANNER_BG_ALPHA = 0.14f
private const val BANNER_BORDER_ALPHA = 0.45f
private const val LOCKED_ICON_ALPHA = 0.65f
private const val PINNED_PULSE_MIN_SCALE = 1.0f
private const val PINNED_PULSE_MAX_SCALE = 1.2f
private const val PINNED_PULSE_DURATION_MS = 600
private const val PINNED_WARNING_BORDER_ALPHA = 0.7f
private const val PINNED_ERROR_BORDER_ALPHA = 0.65f
private const val ACTIVE_INFO_SLOT_VERTICAL_PADDING_DP = 22
private const val ACTIVE_INFO_SLOT_LARGE_FONT_SCALE_THRESHOLD = 1.15f
private const val ACTIVE_INFO_SLOT_TITLE_LINE_HEIGHT_SP = 18
private const val ACTIVE_INFO_SLOT_BODY_LINE_HEIGHT_SP = 16
private const val ACTIVE_INFO_SLOT_BODY_LINES_STANDARD = 3
private const val ACTIVE_INFO_SLOT_BODY_LINES_LARGE_FONT = 4
private const val ACTIVE_INFO_SLOT_TEXT_SAFETY_MARGIN_SP = 4

/**
 * Compact 1-line collapsible and dismissible waking protocol hint (`REQ-PER-032.1`, `ATT-10003`).
 * Keeps Morning Sleep & Wellness above the fold while retaining one-tap access to full instructions.
 */
@Composable
internal fun CompactWakingProtocolHint(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            ProtocolHintHeaderRow(
                expanded = expanded,
                onToggle = { expanded = !expanded },
                onDismiss = onDismiss
            )
            AnimatedVisibility(visible = expanded) {
                Text(
                    text = stringResource(R.string.morning_hrv_instructions_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                        .testTag("morning_hrv_protocol_expanded_desc")
                )
            }
        }
    }
}

@Composable
private fun ProtocolHintHeaderRow(
    expanded: Boolean,
    onToggle: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp)
            .testTag("morning_hrv_protocol_toggle")
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.morning_hrv_protocol_hint_compact),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = stringResource(R.string.morning_hrv_protocol_expand_cd),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .size(36.dp)
                .testTag("morning_hrv_protocol_dismiss_button")
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.morning_hrv_protocol_dismiss_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * Collapsible 1-line Posture & Duration summary card (`REQ-PER-032.1`, `REQ-PER-032.2`,
 * `ATT-10003`, `ATT-10165`). Interactive and expandable during `READY` and `STABILIZING`;
 * auto-collapses and locks as a 1-line read-only summary when [isLocked] is `true` during
 * `MEASURING` and `EXTENDING` so no vertical jump occurs at `t = 15s`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollapsiblePostureDurationCard(
    selectedPosture: HrvPosture,
    selectedDurationSec: Int,
    onPostureSelected: (HrvPosture) -> Unit,
    onDurationSelected: (Int) -> Unit,
    isLocked: Boolean = false,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(isLocked) {
        if (isLocked) expanded = false
    }
    val postureLabel = localizedPostureLabel(selectedPosture)

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PostureDurationSummaryRow(
                postureLabel = postureLabel,
                selectedDurationSec = selectedDurationSec,
                expanded = expanded,
                isLocked = isLocked,
                onToggle = { expanded = !expanded }
            )
            AnimatedVisibility(visible = expanded && !isLocked) {
                ExpandedPostureDurationControls(
                    selectedPosture = selectedPosture,
                    selectedDurationSec = selectedDurationSec,
                    onPostureSelected = onPostureSelected,
                    onDurationSelected = onDurationSelected
                )
            }
        }
    }
}

@Composable
private fun PostureDurationSummaryRow(
    postureLabel: String,
    selectedDurationSec: Int,
    expanded: Boolean,
    isLocked: Boolean,
    onToggle: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isLocked) Modifier else Modifier.clickable(onClick = onToggle))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("morning_hrv_posture_duration_summary")
    ) {
        Text(
            text = stringResource(
                R.string.morning_hrv_posture_duration_summary_fmt,
                postureLabel,
                selectedDurationSec
            ),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isLocked) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .testTag("morning_hrv_posture_duration_summary_text")
        )
        if (isLocked) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = stringResource(R.string.morning_hrv_posture_duration_locked_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = LOCKED_ICON_ALPHA),
                modifier = Modifier
                    .size(20.dp)
                    .testTag("morning_hrv_posture_duration_locked_icon")
            )
        } else {
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.morning_hrv_posture_duration_expand_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ExpandedPostureDurationControls(
    selectedPosture: HrvPosture,
    selectedDurationSec: Int,
    onPostureSelected: (HrvPosture) -> Unit,
    onDurationSelected: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            .testTag("morning_hrv_posture_duration_expanded"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = HEADER_DIVIDER_ALPHA))
        Text(
            text = stringResource(R.string.morning_hrv_posture_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        PostureFilterChipRow(
            selectedPosture = selectedPosture,
            onPostureSelected = onPostureSelected
        )
        Text(
            text = stringResource(R.string.morning_hrv_duration_label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        DurationSegmentedRow(
            selectedDurationSec = selectedDurationSec,
            onDurationSelected = onDurationSelected
        )
    }
}

@Composable
private fun PostureFilterChipRow(
    selectedPosture: HrvPosture,
    onPostureSelected: (HrvPosture) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        listOf(
            HrvPosture.SUPINE to R.string.morning_hrv_posture_supine,
            HrvPosture.SEATED to R.string.morning_hrv_posture_seated,
            HrvPosture.STANDING to R.string.morning_hrv_posture_standing
        ).forEach { (posture, labelRes) ->
            FilterChip(
                selected = selectedPosture == posture,
                onClick = { onPostureSelected(posture) },
                label = {
                    Text(
                        text = stringResource(labelRes),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DurationSegmentedRow(
    selectedDurationSec: Int,
    onDurationSelected: (Int) -> Unit
) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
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
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun localizedPostureLabel(posture: HrvPosture): String = when (posture) {
    HrvPosture.SUPINE -> stringResource(R.string.morning_hrv_posture_supine)
    HrvPosture.SEATED -> stringResource(R.string.morning_hrv_posture_seated)
    HrvPosture.STANDING -> stringResource(R.string.morning_hrv_posture_standing)
    HrvPosture.OVERNIGHT_WEARABLE -> stringResource(R.string.morning_hrv_posture_overnight_wearable)
}

/**
 * Fixed-height 2-row + progress bar pinned live HRV status bar rendered above the persistent
 * scrollable Morning Sleep & Wellness container across all 5 phases (`READY`, `STABILIZING`,
 * `MEASURING`, `EXTENDING`, `COMPLETED`) when `!isPureWellnessMode && enableMorningSleepAndWellness`
 * (`REQ-PER-032.1`, `ATT-10003`, `ATT-10004`, `ATT-10165`, `ATT-10349`).
 *
 * Keeps height strictly constant across all 5 phases, warning states, signal dropouts, adaptive
 * extensions, and completed results by keeping all actions inline in Row 1 (`36.dp`) and swapping
 * the status pill, Row 2 primary/HR/trailing telemetry, and `UnifiedHrvProgressBar` in-place.
 */
@Composable
internal fun PinnedLiveHrvBar(
    uiState: MorningHrvUiState,
    onCancel: () -> Unit,
    onStart: () -> Unit = {},
    onFinishExtensionNow: () -> Unit = {},
    onDiscard: () -> Unit = {},
    onSave: () -> Unit = {},
    onDone: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = rememberPacingWarningPalette()
    val errorText = uiState.errorMessageResId?.let { stringResource(it) } ?: uiState.errorMessage
    val infiniteTransition = rememberInfiniteTransition(label = "PinnedHeartbeatTransition")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = PINNED_PULSE_MIN_SCALE,
        targetValue = PINNED_PULSE_MAX_SCALE,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = PINNED_PULSE_DURATION_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "PinnedPulseScale"
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PinnedLiveHrvTopRow(
                uiState = uiState,
                errorText = errorText,
                palette = palette,
                onStart = onStart,
                onCancel = onCancel,
                onFinishNow = onFinishExtensionNow,
                onDiscard = onDiscard,
                onSave = onSave,
                onDone = onDone
            )
            PinnedLiveHrvMetricsRow(
                uiState = uiState,
                errorText = errorText,
                pulseScale = pulseScale,
                palette = palette
            )
            UnifiedHrvProgressBar(
                uiState = uiState,
                palette = palette,
                modifier = Modifier.testTag("morning_hrv_pinned_progress")
            )
        }
    }
}

private data class PinnedPhasePillStyle(
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color?,
    val showWarningIcon: Boolean,
    val label: String
)

@Composable
private fun resolvePinnedPhasePillStyle(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette
): PinnedPhasePillStyle = when (uiState.phase) {
    MorningHrvPhase.READY -> resolvePinnedReadyPillStyle(uiState, errorText, palette)
    MorningHrvPhase.COMPLETED -> resolvePinnedCompletedPillStyle(uiState)
    MorningHrvPhase.STABILIZING,
    MorningHrvPhase.MEASURING,
    MorningHrvPhase.EXTENDING -> resolvePinnedActivePillStyle(uiState, errorText, palette)
}

@Composable
private fun resolvePinnedReadyPillStyle(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette
): PinnedPhasePillStyle = when {
    errorText != null -> PinnedPhasePillStyle(
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        borderColor = MaterialTheme.colorScheme.error.copy(alpha = PINNED_ERROR_BORDER_ALPHA),
        showWarningIcon = true,
        label = stringResource(R.string.morning_hrv_pinned_phase_signal_lost)
    )
    uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR -> PinnedPhasePillStyle(
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        borderColor = MaterialTheme.colorScheme.error.copy(alpha = PINNED_ERROR_BORDER_ALPHA),
        showWarningIcon = true,
        label = stringResource(R.string.morning_hrv_pinned_phase_no_sensor)
    )
    uiState.sensorReadiness == MorningHrvSensorReadiness.HR_CONNECTED_NO_RR -> PinnedPhasePillStyle(
        containerColor = palette.container,
        contentColor = palette.onContainer,
        borderColor = palette.border.copy(alpha = PINNED_WARNING_BORDER_ALPHA),
        showWarningIcon = true,
        label = stringResource(R.string.morning_hrv_pinned_phase_waiting_rr)
    )
    else -> PinnedPhasePillStyle(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        borderColor = null,
        showWarningIcon = false,
        label = stringResource(R.string.morning_hrv_pinned_phase_ready)
    )
}

@Composable
private fun resolvePinnedCompletedPillStyle(
    uiState: MorningHrvUiState
): PinnedPhasePillStyle {
    val showWarning = uiState.recommendDiscard && !uiState.isSaved
    return when (uiState.readinessResult?.status) {
        ReadinessStatus.OPTIMAL -> PinnedPhasePillStyle(
            containerColor = TTColor.ReadinessOptimal,
            contentColor = TTColor.ReadinessOnStatus,
            borderColor = null,
            showWarningIcon = showWarning,
            label = stringResource(R.string.morning_hrv_pinned_status_optimal)
        )
        ReadinessStatus.FATIGUED_LOW -> PinnedPhasePillStyle(
            containerColor = TTColor.ReadinessFatigued,
            contentColor = TTColor.ReadinessOnStatus,
            borderColor = null,
            showWarningIcon = showWarning,
            label = stringResource(R.string.morning_hrv_pinned_status_low)
        )
        ReadinessStatus.ABOVE_NORMAL -> PinnedPhasePillStyle(
            containerColor = TTColor.ReadinessElevated,
            contentColor = TTColor.ReadinessOnStatus,
            borderColor = null,
            showWarningIcon = showWarning,
            label = stringResource(R.string.morning_hrv_pinned_status_elevated)
        )
        ReadinessStatus.CALIBRATING -> PinnedPhasePillStyle(
            containerColor = TTColor.ReadinessCalibrating,
            contentColor = TTColor.ReadinessOnStatus,
            borderColor = null,
            showWarningIcon = showWarning,
            label = stringResource(R.string.morning_hrv_pinned_status_calibrating)
        )
        null -> PinnedPhasePillStyle(
            containerColor = TTColor.ReadinessOptimal,
            contentColor = TTColor.ReadinessOnStatus,
            borderColor = null,
            showWarningIcon = showWarning,
            label = stringResource(R.string.morning_hrv_pinned_status_completed)
        )
    }
}

@Composable
private fun resolvePinnedActivePillStyle(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette
): PinnedPhasePillStyle {
    val isHardError = errorText != null ||
        (uiState.isRrSignalLostDuringMeasurement && uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR)
    return when {
        isHardError -> PinnedPhasePillStyle(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            borderColor = MaterialTheme.colorScheme.error.copy(alpha = PINNED_ERROR_BORDER_ALPHA),
            showWarningIcon = true,
            label = stringResource(R.string.morning_hrv_pinned_phase_signal_lost)
        )
        uiState.isRrSignalLostDuringMeasurement -> PinnedPhasePillStyle(
            containerColor = palette.container,
            contentColor = palette.onContainer,
            borderColor = palette.border.copy(alpha = PINNED_WARNING_BORDER_ALPHA),
            showWarningIcon = true,
            label = stringResource(R.string.morning_hrv_pinned_phase_signal_lost)
        )
        uiState.phase == MorningHrvPhase.EXTENDING -> PinnedPhasePillStyle(
            containerColor = palette.container,
            contentColor = palette.onContainer,
            borderColor = palette.border.copy(alpha = PINNED_WARNING_BORDER_ALPHA),
            showWarningIcon = false,
            label = stringResource(R.string.morning_hrv_pinned_phase_extending)
        )
        uiState.highArtifactWarning && uiState.phase == MorningHrvPhase.MEASURING -> PinnedPhasePillStyle(
            containerColor = palette.container,
            contentColor = palette.onContainer,
            borderColor = palette.border.copy(alpha = PINNED_WARNING_BORDER_ALPHA),
            showWarningIcon = true,
            label = stringResource(R.string.morning_hrv_pinned_phase_high_artifacts)
        )
        uiState.phase == MorningHrvPhase.STABILIZING -> PinnedPhasePillStyle(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            borderColor = null,
            showWarningIcon = false,
            label = stringResource(R.string.morning_hrv_pinned_phase_stabilizing)
        )
        else -> PinnedPhasePillStyle(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            borderColor = null,
            showWarningIcon = false,
            label = stringResource(R.string.morning_hrv_pinned_phase_measuring)
        )
    }
}

@Composable
private fun PinnedLiveHrvTopRow(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onFinishNow: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onDone: () -> Unit
) {
    val pillStyle = resolvePinnedPhasePillStyle(uiState = uiState, errorText = errorText, palette = palette)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            PinnedLiveHrvPhasePill(style = pillStyle)
        }
        PinnedLiveHrvTopRowActions(
            uiState = uiState,
            onStart = onStart,
            onCancel = onCancel,
            onFinishNow = onFinishNow,
            onDiscard = onDiscard,
            onSave = onSave,
            onDone = onDone
        )
    }
}

@Composable
private fun PinnedLiveHrvTopRowActions(
    uiState: MorningHrvUiState,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onFinishNow: () -> Unit,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onDone: () -> Unit
) {
    when (uiState.phase) {
        MorningHrvPhase.READY -> PinnedFilledActionButton(
            text = stringResource(R.string.morning_hrv_pinned_btn_start),
            onClick = onStart,
            enabled = uiState.canStartMeasurement,
            tag = "morning_hrv_start_button"
        )
        MorningHrvPhase.STABILIZING, MorningHrvPhase.MEASURING -> PinnedOutlinedActionButton(
            text = stringResource(R.string.morning_hrv_btn_cancel),
            onClick = onCancel,
            tag = "morning_hrv_pinned_cancel_button"
        )
        MorningHrvPhase.EXTENDING -> {
            PinnedOutlinedActionButton(
                text = stringResource(R.string.morning_hrv_btn_cancel),
                onClick = onCancel,
                tag = "morning_hrv_pinned_cancel_button"
            )
            PinnedFilledActionButton(
                text = stringResource(R.string.morning_hrv_btn_finish_now),
                onClick = onFinishNow,
                tag = "morning_hrv_pinned_finish_now_button"
            )
        }
        MorningHrvPhase.COMPLETED -> PinnedCompletedRowActions(
            isSaved = uiState.isSaved,
            recommendDiscard = uiState.recommendDiscard,
            onDiscard = onDiscard,
            onSave = onSave,
            onDone = onDone
        )
    }
}

@Composable
private fun PinnedCompletedRowActions(
    isSaved: Boolean,
    recommendDiscard: Boolean,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onDone: () -> Unit
) {
    val discardLabel = stringResource(R.string.morning_hrv_btn_discard)
    if (isSaved) {
        PinnedOutlinedActionButton(text = discardLabel, onClick = onDiscard, tag = "morning_hrv_discard_button")
        PinnedFilledActionButton(
            text = stringResource(R.string.morning_hrv_pinned_btn_done),
            onClick = onDone,
            tag = "morning_hrv_pinned_done_button"
        )
    } else if (recommendDiscard) {
        PinnedFilledActionButton(text = discardLabel, onClick = onDiscard, tag = "morning_hrv_discard_button")
        PinnedOutlinedActionButton(
            text = stringResource(R.string.morning_hrv_btn_save),
            onClick = onSave,
            tag = "morning_hrv_save_button"
        )
    } else {
        PinnedOutlinedActionButton(text = discardLabel, onClick = onDiscard, tag = "morning_hrv_discard_button")
        PinnedFilledActionButton(
            text = stringResource(R.string.morning_hrv_btn_save),
            onClick = onSave,
            tag = "morning_hrv_save_button"
        )
    }
}

@Composable
private fun PinnedFilledActionButton(
    text: String,
    onClick: () -> Unit,
    tag: String,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        modifier = Modifier
            .height(36.dp)
            .testTag(tag)
    ) {
        PinnedActionButtonLabel(text = text)
    }
}

@Composable
private fun PinnedOutlinedActionButton(
    text: String,
    onClick: () -> Unit,
    tag: String
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        modifier = Modifier
            .height(36.dp)
            .testTag(tag)
    ) {
        PinnedActionButtonLabel(text = text)
    }
}

@Composable
private fun PinnedActionButtonLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun PinnedLiveHrvPhasePill(style: PinnedPhasePillStyle) {
    Surface(
        shape = CircleShape,
        color = style.containerColor,
        border = style.borderColor?.let { BorderStroke(1.dp, it) },
        modifier = Modifier
            .semantics(mergeDescendants = true) {}
            .testTag("morning_hrv_pinned_phase_badge")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            if (style.showWarningIcon) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = style.contentColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = style.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = style.contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PinnedLiveHrvMetricsRow(
    uiState: MorningHrvUiState,
    errorText: String?,
    pulseScale: Float,
    palette: PacingWarningPalette
) {
    val isCompleted = uiState.phase == MorningHrvPhase.COMPLETED
    val isReady = uiState.phase == MorningHrvPhase.READY
    val displayedHr = when {
        isCompleted -> uiState.computedEntry?.restingHrBpm ?: uiState.currentHeartRateBpm
        isReady && uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR -> null
        else -> uiState.currentHeartRateBpm
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PinnedLiveHrvPrimaryMetric(uiState = uiState, errorText = errorText, palette = palette)
        PinnedLiveHrvHeartRateItem(
            heartRateBpm = displayedHr,
            pulseScale = pulseScale,
            animatePulse = !isCompleted
        )
        PinnedLiveHrvTrailingTelemetry(
            uiState = uiState,
            errorText = errorText,
            palette = palette,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PinnedLiveHrvPrimaryMetric(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette
) {
    val metricColor = resolvePinnedPrimaryMetricColor(uiState, errorText, palette)
    val metricText = resolvePinnedPrimaryMetricText(uiState)
    val metricTag = if (uiState.phase == MorningHrvPhase.COMPLETED) {
        "morning_hrv_pinned_rmssd"
    } else {
        "morning_hrv_pinned_countdown"
    }

    Text(
        text = metricText,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.ExtraBold,
        color = metricColor,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.testTag(metricTag)
    )
}

@Composable
private fun resolvePinnedPrimaryMetricColor(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette
): Color {
    val isReady = uiState.phase == MorningHrvPhase.READY
    val isHardError = errorText != null ||
        (uiState.isRrSignalLostDuringMeasurement && uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR)
    return when {
        isHardError -> MaterialTheme.colorScheme.error
        isPinnedPrimaryWarning(uiState) -> palette.text
        isReady && uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR ->
            MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primary
    }
}

private fun isPinnedPrimaryWarning(uiState: MorningHrvUiState): Boolean = when (uiState.phase) {
    MorningHrvPhase.READY -> uiState.sensorReadiness == MorningHrvSensorReadiness.HR_CONNECTED_NO_RR
    MorningHrvPhase.STABILIZING -> uiState.isRrSignalLostDuringMeasurement
    MorningHrvPhase.MEASURING -> uiState.isRrSignalLostDuringMeasurement || uiState.highArtifactWarning
    MorningHrvPhase.EXTENDING -> true
    MorningHrvPhase.COMPLETED -> uiState.recommendDiscard && !uiState.isSaved
}

@Composable
private fun resolvePinnedPrimaryMetricText(uiState: MorningHrvUiState): String = when (uiState.phase) {
    MorningHrvPhase.COMPLETED -> uiState.computedEntry?.rmssdMs?.let {
        stringResource(R.string.morning_hrv_pinned_rmssd_fmt, it)
    } ?: "-- ms"
    MorningHrvPhase.READY -> "${uiState.durationSec}s"
    MorningHrvPhase.EXTENDING -> "~${uiState.effectiveEstimatedExtensionRemainingSec}s"
    MorningHrvPhase.STABILIZING,
    MorningHrvPhase.MEASURING -> "${uiState.unifiedRemainingSec}s"
}

@Composable
private fun PinnedLiveHrvHeartRateItem(
    heartRateBpm: Int?,
    pulseScale: Float,
    animatePulse: Boolean = true
) {
    val hasActiveBpm = heartRateBpm != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Favorite,
            contentDescription = null,
            tint = if (hasActiveBpm) TTColor.HeartRateRed else MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .size(20.dp)
                .scale(if (hasActiveBpm && animatePulse) pulseScale else PINNED_PULSE_MIN_SCALE)
        )
        Text(
            text = heartRateBpm?.let { "$it bpm" } ?: "-- bpm",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag("morning_hrv_pinned_hr")
        )
    }
}

@Composable
private fun PinnedLiveHrvTrailingTelemetry(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette,
    modifier: Modifier = Modifier
) {
    when (uiState.phase) {
        MorningHrvPhase.READY -> PinnedReadyTrailingTelemetry(uiState, errorText, palette, modifier)
        MorningHrvPhase.COMPLETED -> PinnedCompletedTrailingTelemetry(uiState, palette, modifier)
        MorningHrvPhase.STABILIZING,
        MorningHrvPhase.MEASURING,
        MorningHrvPhase.EXTENDING -> PinnedActiveTrailingTelemetry(uiState, errorText, palette, modifier)
    }
}

@Composable
private fun PinnedReadyTrailingTelemetry(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette,
    modifier: Modifier
) {
    when {
        errorText != null -> PinnedTrailingText(
            text = errorText,
            color = MaterialTheme.colorScheme.error,
            isEmphasized = true,
            modifier = modifier.testTag("morning_hrv_pinned_warning_telemetry")
        )
        uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR -> PinnedTrailingText(
            text = stringResource(R.string.morning_hrv_pinned_ready_no_sensor_telemetry),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            isEmphasized = false,
            modifier = modifier.testTag("morning_hrv_pinned_ready_telemetry")
        )
        uiState.sensorReadiness == MorningHrvSensorReadiness.HR_CONNECTED_NO_RR -> PinnedTrailingText(
            text = stringResource(R.string.morning_hrv_pinned_ready_waiting_rr_telemetry),
            color = palette.text,
            isEmphasized = true,
            modifier = modifier.testTag("morning_hrv_pinned_ready_telemetry")
        )
        else -> PinnedTrailingText(
            text = stringResource(R.string.morning_hrv_pinned_ready_rr_locked_telemetry),
            color = MaterialTheme.colorScheme.primary,
            isEmphasized = true,
            modifier = modifier.testTag("morning_hrv_pinned_ready_telemetry")
        )
    }
}

@Composable
private fun PinnedCompletedTrailingTelemetry(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette,
    modifier: Modifier
) {
    val savedColor = if (palette.isDarkSurface) TTColor.WellnessMorningFeelingDark else TTColor.ReadinessOptimal
    val (labelRes, color, emphasized) = when {
        uiState.isSaved && uiState.isAutoSaved -> Triple(
            R.string.morning_hrv_pinned_auto_saved,
            savedColor,
            true
        )
        uiState.isSaved -> Triple(
            R.string.morning_hrv_btn_saved,
            savedColor,
            true
        )
        uiState.recommendDiscard -> Triple(
            R.string.morning_hrv_pinned_review_quality,
            palette.text,
            true
        )
        else -> Triple(
            R.string.morning_hrv_pinned_not_saved,
            MaterialTheme.colorScheme.onSurfaceVariant,
            false
        )
    }
    PinnedTrailingText(
        text = stringResource(labelRes),
        color = color,
        isEmphasized = emphasized,
        modifier = modifier.testTag("morning_hrv_pinned_completed_status")
    )
}

@Composable
private fun PinnedActiveTrailingTelemetry(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette,
    modifier: Modifier
) {
    val isDisconnected = uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR
    when {
        errorText != null -> PinnedTrailingText(
            text = errorText,
            color = MaterialTheme.colorScheme.error,
            isEmphasized = true,
            modifier = modifier.testTag("morning_hrv_pinned_warning_telemetry")
        )
        uiState.isRrSignalLostDuringMeasurement -> PinnedTrailingText(
            text = stringResource(R.string.morning_hrv_rr_dropout_title),
            color = if (isDisconnected) MaterialTheme.colorScheme.error else palette.text,
            isEmphasized = true,
            modifier = modifier.testTag("morning_hrv_pinned_warning_telemetry")
        )
        uiState.phase == MorningHrvPhase.EXTENDING -> PinnedTrailingText(
            text = stringResource(R.string.morning_hrv_pinned_artifact_rate, uiState.artifactRatePct ?: 0.0),
            color = palette.text,
            isEmphasized = true,
            modifier = modifier.testTag("morning_hrv_pinned_artifact_rate")
        )
        uiState.highArtifactWarning && uiState.phase == MorningHrvPhase.MEASURING -> {
            val hintRes = if (uiState.isOpticalPpiSession) {
                R.string.morning_hrv_pinned_artifact_optical_hint
            } else {
                R.string.morning_hrv_pinned_artifact_strap_hint
            }
            PinnedTrailingText(
                text = stringResource(hintRes, uiState.artifactRatePct ?: 0.0),
                color = palette.text,
                isEmphasized = true,
                modifier = modifier.testTag("morning_hrv_pinned_warning_telemetry")
            )
        }
        uiState.phase == MorningHrvPhase.MEASURING -> PinnedTrailingText(
            text = stringResource(R.string.morning_hrv_beat_count, uiState.beatCount),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            isEmphasized = false,
            modifier = modifier
        )
    }
}

@Composable
private fun PinnedTrailingText(
    text: String,
    color: Color,
    isEmphasized: Boolean,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (isEmphasized) FontWeight.SemiBold else FontWeight.Normal,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.End,
        modifier = modifier
    )
}

/**
 * Confirmation banner displayed when edited Morning Sleep & Wellness values were automatically
 * saved as a standalone entry after HRV cancellation, failure, high-artifact warning, or discard
 * (`REQ-HRV-040`, `ATT-10003`).
 */
@Composable
internal fun WellnessAutoSavedBanner(
    messageResId: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = TTColor.ReadinessOptimal.copy(alpha = BANNER_BG_ALPHA),
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = TTColor.ReadinessOptimal.copy(alpha = BANNER_BORDER_ALPHA),
                shape = RoundedCornerShape(8.dp)
            )
            .testTag("morning_hrv_wellness_auto_saved_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = TTColor.ReadinessOptimal,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(messageResId),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class ActiveInfoSlotStyle(
    val containerColor: Color,
    val borderColor: Color,
    val icon: ImageVector,
    val iconTint: Color,
    val titleColor: Color,
    val bodyColor: Color,
    val title: String,
    val body: String
)

/**
 * Dedicated fixed-height active measurement info/warning slot rendered directly above
 * `MorningWellnessSection` during `STABILIZING`, `MEASURING`, and `EXTENDING` when
 * `enableMorningSleepAndWellness == true` (`REQ-PER-032.1`, `REQ-PER-032.6`, `ATT-10325`).
 *
 * Reserves a strictly constant font-scale-aware height (`18.dp + 70.sp`) across every active state
 * (nominal stabilizing/measuring guidance, optical PPI guidance, high-artifact warning, RR/PPI
 * dropout, measurement error, and adaptive extension) so live feedback stays visible above manual
 * wellness controls without ever shifting `MorningWellnessSection` vertically (`0 dp` shift).
 */
@Composable
internal fun ActiveMeasurementInfoSlot(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette,
    modifier: Modifier = Modifier
) {
    val style = resolveActiveInfoSlotStyle(uiState = uiState, palette = palette)
    val density = LocalDensity.current
    val bodyMaxLines = if (density.fontScale > ACTIVE_INFO_SLOT_LARGE_FONT_SCALE_THRESHOLD) {
        ACTIVE_INFO_SLOT_BODY_LINES_LARGE_FONT
    } else {
        ACTIVE_INFO_SLOT_BODY_LINES_STANDARD
    }
    val textBudgetSp = ACTIVE_INFO_SLOT_TITLE_LINE_HEIGHT_SP +
        bodyMaxLines * ACTIVE_INFO_SLOT_BODY_LINE_HEIGHT_SP +
        ACTIVE_INFO_SLOT_TEXT_SAFETY_MARGIN_SP
    val slotHeight = with(density) {
        ACTIVE_INFO_SLOT_VERTICAL_PADDING_DP.dp + textBudgetSp.sp.toDp()
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = style.containerColor),
        border = BorderStroke(1.dp, style.borderColor),
        modifier = modifier
            .fillMaxWidth()
            .height(slotHeight)
    ) {
        ActiveMeasurementInfoSlotContent(style = style, bodyMaxLines = bodyMaxLines)
    }
}

@Composable
private fun ActiveMeasurementInfoSlotContent(
    style: ActiveInfoSlotStyle,
    bodyMaxLines: Int
) {
    val noFontPad = PlatformTextStyle(includeFontPadding = false)
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = style.icon,
            contentDescription = null,
            tint = style.iconTint,
            modifier = Modifier.size(20.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = style.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    lineHeight = ACTIVE_INFO_SLOT_TITLE_LINE_HEIGHT_SP.sp,
                    platformStyle = noFontPad
                ),
                fontWeight = FontWeight.Bold,
                color = style.titleColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("morning_hrv_active_info_slot_title")
            )
            Text(
                text = style.body,
                style = MaterialTheme.typography.bodySmall.copy(
                    lineHeight = ACTIVE_INFO_SLOT_BODY_LINE_HEIGHT_SP.sp,
                    platformStyle = noFontPad
                ),
                color = style.bodyColor,
                maxLines = bodyMaxLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("morning_hrv_active_info_slot_body")
            )
        }
    }
}

@Composable
private fun resolveActiveInfoSlotStyle(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette
): ActiveInfoSlotStyle {
    val errorText = uiState.errorMessageResId?.let { stringResource(it) } ?: uiState.errorMessage
    return resolveActiveWarningSlotStyle(uiState = uiState, errorText = errorText, palette = palette)
        ?: if (uiState.phase == MorningHrvPhase.READY) {
            resolveReadyInfoSlotStyle(uiState = uiState, palette = palette)
        } else {
            resolveActiveNominalSlotStyle(uiState = uiState, palette = palette)
        }
}

@Composable
private fun resolveReadyInfoSlotStyle(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette
): ActiveInfoSlotStyle = when (uiState.sensorReadiness) {
    MorningHrvSensorReadiness.NO_HR_SENSOR -> ActiveInfoSlotStyle(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        icon = Icons.Default.WarningAmber,
        iconTint = MaterialTheme.colorScheme.error,
        titleColor = MaterialTheme.colorScheme.onSurface,
        bodyColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = stringResource(R.string.morning_hrv_active_slot_no_sensor_title),
        body = stringResource(R.string.morning_hrv_active_slot_no_sensor_body)
    )
    MorningHrvSensorReadiness.HR_CONNECTED_NO_RR -> ActiveInfoSlotStyle(
        containerColor = palette.container,
        borderColor = palette.border.copy(alpha = PINNED_WARNING_BORDER_ALPHA),
        icon = Icons.Default.WarningAmber,
        iconTint = palette.text,
        titleColor = palette.onContainer,
        bodyColor = palette.onContainer,
        title = stringResource(R.string.morning_hrv_state_no_rr),
        body = stringResource(R.string.morning_hrv_active_slot_no_rr_body)
    )
    MorningHrvSensorReadiness.RR_READY -> ActiveInfoSlotStyle(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        icon = Icons.Default.Info,
        iconTint = MaterialTheme.colorScheme.primary,
        titleColor = MaterialTheme.colorScheme.onSurface,
        bodyColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = stringResource(R.string.morning_hrv_state_ready),
        body = stringResource(R.string.morning_hrv_active_slot_ready_body)
    )
}

@Composable
private fun resolveActiveWarningSlotStyle(
    uiState: MorningHrvUiState,
    errorText: String?,
    palette: PacingWarningPalette
): ActiveInfoSlotStyle? = when {
    errorText != null -> ActiveInfoSlotStyle(
        containerColor = MaterialTheme.colorScheme.errorContainer,
        borderColor = MaterialTheme.colorScheme.error.copy(alpha = PINNED_ERROR_BORDER_ALPHA),
        icon = Icons.Default.WarningAmber,
        iconTint = MaterialTheme.colorScheme.error,
        titleColor = MaterialTheme.colorScheme.onErrorContainer,
        bodyColor = MaterialTheme.colorScheme.onErrorContainer,
        title = stringResource(R.string.morning_hrv_active_slot_error_title),
        body = errorText
    )
    uiState.isRrSignalLostDuringMeasurement -> {
        val isDisconnected = uiState.sensorReadiness == MorningHrvSensorReadiness.NO_HR_SENSOR
        ActiveInfoSlotStyle(
            containerColor = if (isDisconnected) MaterialTheme.colorScheme.errorContainer else palette.container,
            borderColor = if (isDisconnected) {
                MaterialTheme.colorScheme.error.copy(alpha = PINNED_ERROR_BORDER_ALPHA)
            } else {
                palette.border.copy(alpha = PINNED_WARNING_BORDER_ALPHA)
            },
            icon = Icons.Default.WarningAmber,
            iconTint = if (isDisconnected) MaterialTheme.colorScheme.error else palette.text,
            titleColor = if (isDisconnected) MaterialTheme.colorScheme.onErrorContainer else palette.onContainer,
            bodyColor = if (isDisconnected) MaterialTheme.colorScheme.onErrorContainer else palette.onContainer,
            title = stringResource(R.string.morning_hrv_active_slot_dropout_title),
            body = stringResource(R.string.morning_hrv_active_slot_dropout_body)
        )
    }
    uiState.highArtifactWarning && uiState.phase == MorningHrvPhase.MEASURING -> ActiveInfoSlotStyle(
        containerColor = palette.container,
        borderColor = palette.border.copy(alpha = PINNED_WARNING_BORDER_ALPHA),
        icon = Icons.Default.WarningAmber,
        iconTint = palette.text,
        titleColor = palette.onContainer,
        bodyColor = palette.onContainer,
        title = stringResource(R.string.morning_hrv_artifact_warning_title),
        body = stringResource(
            if (uiState.isOpticalPpiSession) {
                R.string.morning_hrv_active_slot_optical_artifact_body
            } else {
                R.string.morning_hrv_active_slot_strap_artifact_body
            },
            uiState.artifactRatePct ?: 0.0
        )
    )
    uiState.phase == MorningHrvPhase.EXTENDING -> ActiveInfoSlotStyle(
        containerColor = palette.container,
        borderColor = palette.border.copy(alpha = PINNED_WARNING_BORDER_ALPHA),
        icon = Icons.Default.Info,
        iconTint = palette.text,
        titleColor = palette.onContainer,
        bodyColor = palette.onContainer,
        title = stringResource(R.string.morning_hrv_active_slot_extending_title),
        body = stringResource(R.string.morning_hrv_active_slot_extending_body)
    )
    else -> null
}

@Composable
private fun resolveActiveNominalSlotStyle(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette
): ActiveInfoSlotStyle = when {
    uiState.isOpticalPpiSession -> ActiveInfoSlotStyle(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        icon = Icons.Default.Sensors,
        iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
        titleColor = MaterialTheme.colorScheme.onSecondaryContainer,
        bodyColor = MaterialTheme.colorScheme.onSecondaryContainer,
        title = stringResource(R.string.morning_hrv_optical_guidance_title),
        body = stringResource(
            if (uiState.hasEcgBaselineHistory) {
                R.string.morning_hrv_active_slot_optical_body
            } else {
                R.string.morning_hrv_active_slot_optical_body_optical_only
            }
        )
    )
    uiState.phase == MorningHrvPhase.STABILIZING -> ActiveInfoSlotStyle(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        icon = Icons.Default.Info,
        iconTint = if (palette.isDarkSurface) TTColor.HrvStabilizationDark else TTColor.HrvStabilizationLight,
        titleColor = MaterialTheme.colorScheme.onSurface,
        bodyColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = stringResource(R.string.morning_hrv_active_slot_stabilizing_title),
        body = stringResource(R.string.morning_hrv_active_slot_stabilizing_body)
    )
    else -> ActiveInfoSlotStyle(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        icon = Icons.Default.Info,
        iconTint = MaterialTheme.colorScheme.primary,
        titleColor = MaterialTheme.colorScheme.onSurface,
        bodyColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = stringResource(R.string.morning_hrv_active_slot_measuring_title),
        body = stringResource(R.string.morning_hrv_active_slot_measuring_body)
    )
}
