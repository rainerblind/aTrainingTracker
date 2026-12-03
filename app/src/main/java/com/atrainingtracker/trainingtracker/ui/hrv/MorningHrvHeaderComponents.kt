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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

private const val HEADER_DIVIDER_ALPHA = 0.4f
private const val BANNER_BG_ALPHA = 0.14f
private const val BANNER_BORDER_ALPHA = 0.45f
private const val PINNED_PULSE_MIN_SCALE = 1.0f
private const val PINNED_PULSE_MAX_SCALE = 1.2f
private const val PINNED_PULSE_DURATION_MS = 600
private const val PINNED_EXTENDING_FINISH_WEIGHT = 1.25f
private const val PINNED_WARNING_BORDER_ALPHA = 0.7f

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
 * Collapsible 1-line Posture & Duration summary card in `READY` phase (`REQ-PER-032.1`, `REQ-PER-032.2`,
 * `ATT-10003`), expanding on tap to reveal the full Posture [FilterChip]s and Duration
 * [SingleChoiceSegmentedButtonRow].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CollapsiblePostureDurationCard(
    selectedPosture: HrvPosture,
    selectedDurationSec: Int,
    onPostureSelected: (HrvPosture) -> Unit,
    onDurationSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val postureLabel = localizedPostureLabel(selectedPosture)

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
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
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("morning_hrv_posture_duration_summary_text")
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.morning_hrv_posture_duration_expand_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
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
            .height(32.dp)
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
 * Compact pinned live HRV measurement status bar rendered above the scrollable Morning Sleep &
 * Wellness container during `STABILIZING`, `MEASURING`, and `EXTENDING` when
 * `enableMorningSleepAndWellness == true` (`REQ-PER-032.1`, `ATT-10003`, `ATT-10004`).
 */
@Composable
internal fun PinnedLiveHrvBar(
    uiState: MorningHrvUiState,
    onCancel: () -> Unit,
    onFinishExtensionNow: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isStabilizing = uiState.phase == MorningHrvPhase.STABILIZING
    val isExtending = uiState.phase == MorningHrvPhase.EXTENDING
    val palette = rememberPacingWarningPalette()
    val progress = computePinnedLiveProgress(uiState)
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isExtending) {
                PinnedLiveHrvExtendingBanner(uiState.extensionElapsedSec, palette)
            } else {
                PinnedLiveHrvTopRow(isStabilizing = isStabilizing, onCancel = onCancel)
            }
            PinnedLiveHrvMetricsRow(uiState = uiState, pulseScale = pulseScale, palette = palette)
            if (isExtending) {
                PinnedLiveHrvExtendingActionRow(onCancel = onCancel, onFinishNow = onFinishExtensionNow)
            }
            LinearProgressIndicator(
                progress = { progress },
                color = if (isExtending) palette.accent else ProgressIndicatorDefaults.linearColor,
                drawStopIndicator = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .testTag("morning_hrv_pinned_progress")
            )
        }
    }
}

private fun computePinnedLiveProgress(uiState: MorningHrvUiState): Float = when (uiState.phase) {
    MorningHrvPhase.EXTENDING -> {
        val cap = uiState.maxExtensionSec.coerceAtLeast(1)
        (uiState.extensionElapsedSec.toFloat() / cap.toFloat()).coerceIn(0f, 1f)
    }
    MorningHrvPhase.STABILIZING -> {
        val total = uiState.stabilizationDurationSec.coerceAtLeast(1)
        ((total - uiState.remainingSec).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }
    else -> {
        val total = uiState.durationSec.coerceAtLeast(1)
        ((total - uiState.remainingSec).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }
}

@Composable
private fun PinnedLiveHrvExtendingBanner(
    extensionElapsedSec: Int,
    palette: PacingWarningPalette
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.container,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = palette.border.copy(alpha = PINNED_WARNING_BORDER_ALPHA),
                shape = RoundedCornerShape(12.dp)
            )
            .testTag("morning_hrv_pinned_phase_badge")
    ) {
        Text(
            text = stringResource(R.string.morning_hrv_state_extending, extensionElapsedSec),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = palette.onContainer,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun PinnedLiveHrvExtendingActionRow(
    onCancel: () -> Unit,
    onFinishNow: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    val padding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onCancel,
            shape = shape,
            contentPadding = padding,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 36.dp)
                .testTag("morning_hrv_pinned_cancel_button")
        ) {
            Text(
                text = stringResource(R.string.morning_hrv_btn_cancel),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        Button(
            onClick = onFinishNow,
            shape = shape,
            contentPadding = padding,
            modifier = Modifier
                .weight(PINNED_EXTENDING_FINISH_WEIGHT)
                .heightIn(min = 36.dp)
                .testTag("morning_hrv_pinned_finish_now_button")
        ) {
            Text(
                text = stringResource(R.string.morning_hrv_btn_finish_now),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PinnedLiveHrvTopRow(
    isStabilizing: Boolean,
    onCancel: () -> Unit
) {
    val badgeBg = if (isStabilizing) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val badgeFg = if (isStabilizing) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val phaseLabel = stringResource(
        if (isStabilizing) R.string.morning_hrv_pinned_phase_stabilizing
        else R.string.morning_hrv_pinned_phase_measuring
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = badgeBg,
            modifier = Modifier.testTag("morning_hrv_pinned_phase_badge")
        ) {
            Text(
                text = phaseLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = badgeFg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        OutlinedButton(
            onClick = onCancel,
            shape = RoundedCornerShape(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
            modifier = Modifier
                .heightIn(min = 36.dp)
                .testTag("morning_hrv_pinned_cancel_button")
        ) {
            Text(
                text = stringResource(R.string.morning_hrv_btn_cancel),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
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
    pulseScale: Float,
    palette: PacingWarningPalette
) {
    val hasActiveBpm = uiState.currentHeartRateBpm != null
    val isExtending = uiState.phase == MorningHrvPhase.EXTENDING
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = if (isExtending) "+${uiState.extensionElapsedSec}s" else "${uiState.remainingSec}s",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = if (isExtending) palette.text else MaterialTheme.colorScheme.primary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.testTag("morning_hrv_pinned_countdown")
        )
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
                    .scale(if (hasActiveBpm) pulseScale else PINNED_PULSE_MIN_SCALE)
            )
            Text(
                text = uiState.currentHeartRateBpm?.let { "$it bpm" } ?: "-- bpm",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("morning_hrv_pinned_hr")
            )
        }
        PinnedLiveHrvTrailingTelemetry(
            uiState = uiState,
            palette = palette,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PinnedLiveHrvTrailingTelemetry(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette,
    modifier: Modifier = Modifier
) {
    if (uiState.phase == MorningHrvPhase.EXTENDING) {
        Text(
            text = stringResource(R.string.morning_hrv_pinned_artifact_rate, uiState.artifactRatePct ?: 0.0),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = modifier.testTag("morning_hrv_pinned_artifact_rate")
        )
    } else if (uiState.phase == MorningHrvPhase.MEASURING) {
        Text(
            text = stringResource(R.string.morning_hrv_beat_count, uiState.beatCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = modifier
        )
    }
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
