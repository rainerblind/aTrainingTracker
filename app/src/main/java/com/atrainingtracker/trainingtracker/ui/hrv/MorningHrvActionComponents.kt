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

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.DarkOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarning
import com.atrainingtracker.trainingtracker.ui.theme.DarkWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightOnWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.LightWarning
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningAction
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningBorder
import com.atrainingtracker.trainingtracker.ui.theme.LightWarningContainer
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

private const val ACTION_DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f
private const val ACTION_SAVED_BANNER_BG_ALPHA = 0.14f
private const val ACTION_SAVED_BANNER_BORDER_ALPHA = 0.45f
private const val EXTENDING_FINISH_BUTTON_WEIGHT = 1.25f
private const val HEART_PULSE_REST_SCALE = 1.0f

/**
 * Isolated leaf heart-rate icon that activates a 60-FPS heartbeat pulse transition strictly
 * when [isPulsing] is `true` (active measurement phase with a live HR reading).
 *
 * Scaling is read exclusively inside `graphicsLayer` so parent containers (`MeasurementPacingCard`,
 * `PinnedLiveHrvBar`) experience zero animation-driven recomposition churn, and zero
 * `InfiniteTransition` runs while idle, completed, or without a sensor (`REQ-UI-2818.1`).
 */
@Composable
internal fun PulsingHeartIcon(
    isPulsing: Boolean,
    hasActiveBpm: Boolean,
    iconSize: Dp,
    maxScale: Float,
    durationMs: Int,
    modifier: Modifier = Modifier
) {
    val iconTint = if (hasActiveBpm) TTColor.HeartRateRed else MaterialTheme.colorScheme.outline
    if (isPulsing) {
        val infiniteTransition = rememberInfiniteTransition(label = "HeartbeatTransition")
        val pulseScaleState = infiniteTransition.animateFloat(
            initialValue = HEART_PULSE_REST_SCALE,
            targetValue = maxScale,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "PulseScale"
        )
        Icon(
            imageVector = Icons.Default.Favorite,
            contentDescription = null,
            tint = iconTint,
            modifier = modifier
                .size(iconSize)
                .graphicsLayer {
                    val scale = pulseScaleState.value
                    scaleX = scale
                    scaleY = scale
                }
        )
    } else {
        Icon(
            imageVector = Icons.Default.Favorite,
            contentDescription = null,
            tint = iconTint,
            modifier = modifier.size(iconSize)
        )
    }
}

/**
 * Shared WCAG-compliant semantic amber warning palette used by `MeasurementPacingCard` and
 * `PinnedLiveHrvBar` across Light, Dark, and AMOLED themes (`REQ-HRV-052.3`, `REQ-PER-032.1`).
 */
internal data class PacingWarningPalette(
    val isDarkSurface: Boolean,
    val container: Color,
    val onContainer: Color,
    val accent: Color,
    val text: Color,
    val border: Color
)

@Composable
internal fun rememberPacingWarningPalette(): PacingWarningPalette {
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < ACTION_DARK_SURFACE_LUMINANCE_THRESHOLD
    return PacingWarningPalette(
        isDarkSurface = isDarkSurface,
        container = if (isDarkSurface) DarkWarningContainer else LightWarningContainer,
        onContainer = if (isDarkSurface) DarkOnWarningContainer else LightOnWarningContainer,
        accent = if (isDarkSurface) DarkWarning else LightWarning,
        text = if (isDarkSurface) DarkWarning else LightWarningAction,
        border = if (isDarkSurface) DarkWarning else LightWarningBorder
    )
}

/**
 * Action button bar managing Morning HRV lifecycle operations (`REQ-PER-032.1`, `REQ-PER-032.5`,
 * `REQ-HRV-040`, `REQ-HRV-043`, `ATT-10004`).
 */
@Composable
internal fun ActionButtonsSection(
    uiState: MorningHrvUiState,
    isPureWellnessMode: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onFinishExtensionNow: () -> Unit = {},
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onDone: () -> Unit = {},
    onSaveStandaloneWellness: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxWidth()) {
        when (uiState.phase) {
            MorningHrvPhase.READY -> ReadyActionButtons(
                uiState = uiState,
                isPureWellnessMode = isPureWellnessMode,
                onStart = onStart,
                onSaveStandaloneWellness = onSaveStandaloneWellness
            )
            MorningHrvPhase.STABILIZING, MorningHrvPhase.MEASURING -> OutlinedButton(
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
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            MorningHrvPhase.EXTENDING -> ExtendingActionButtons(
                onCancel = onCancel,
                onFinishNow = onFinishExtensionNow
            )
            MorningHrvPhase.COMPLETED -> CompletedActionButtons(
                isSaved = uiState.isSaved,
                recommendDiscard = uiState.recommendDiscard,
                onDiscard = onDiscard,
                onSave = onSave,
                onDone = onDone
            )
        }
    }
}

@Composable
private fun ExtendingActionButtons(
    onCancel: () -> Unit,
    onFinishNow: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    val padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedButton(
            onClick = onCancel,
            contentPadding = padding,
            shape = shape,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 52.dp)
                .testTag("morning_hrv_extending_cancel_button")
        ) {
            SingleLineButtonText(text = stringResource(R.string.morning_hrv_btn_cancel))
        }
        Button(
            onClick = onFinishNow,
            contentPadding = padding,
            shape = shape,
            modifier = Modifier
                .weight(EXTENDING_FINISH_BUTTON_WEIGHT)
                .heightIn(min = 52.dp)
                .testTag("morning_hrv_extending_finish_now_button")
        ) {
            SingleLineButtonText(text = stringResource(R.string.morning_hrv_btn_finish_now))
        }
    }
}

@Composable
private fun ReadyActionButtons(
    uiState: MorningHrvUiState,
    isPureWellnessMode: Boolean,
    onStart: () -> Unit,
    onSaveStandaloneWellness: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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

@Composable
internal fun SavedConfirmationBanner(isAutoSaved: Boolean) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = TTColor.ReadinessOptimal.copy(alpha = ACTION_SAVED_BANNER_BG_ALPHA),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = TTColor.ReadinessOptimal.copy(alpha = ACTION_SAVED_BANNER_BORDER_ALPHA),
                shape = RoundedCornerShape(8.dp)
            )
            .testTag("morning_hrv_saved_indicator")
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
                text = stringResource(
                    if (isAutoSaved) R.string.morning_hrv_auto_saved_indicator
                    else R.string.morning_hrv_btn_saved
                ),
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

@Composable
private fun CompletedActionButtons(
    isSaved: Boolean,
    recommendDiscard: Boolean,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
    onDone: () -> Unit
) {
    if (isSaved) {
        val shape = RoundedCornerShape(12.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onDiscard,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .testTag("morning_hrv_discard_button"),
                shape = shape
            ) {
                SingleLineButtonText(text = stringResource(R.string.morning_hrv_btn_discard))
            }
            Button(
                onClick = onDone,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .testTag("morning_hrv_done_button"),
                shape = shape
            ) {
                SingleLineButtonText(text = stringResource(R.string.morning_hrv_pinned_btn_done))
            }
        }
        return
    }
    DualCompletedActionRow(
        recommendDiscard = recommendDiscard,
        onDiscard = onDiscard,
        onSave = onSave
    )
}

@Composable
private fun DualCompletedActionRow(
    recommendDiscard: Boolean,
    onDiscard: () -> Unit,
    onSave: () -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        val discardMod = Modifier.weight(1f).heightIn(min = 52.dp).testTag("morning_hrv_discard_button")
        val saveMod = Modifier.weight(1f).heightIn(min = 52.dp).testTag("morning_hrv_save_button")
        if (recommendDiscard) {
            Button(onClick = onDiscard, modifier = discardMod, shape = shape) {
                SingleLineButtonText(text = stringResource(R.string.morning_hrv_btn_discard))
            }
            OutlinedButton(onClick = onSave, modifier = saveMod, shape = shape) {
                SingleLineButtonText(text = stringResource(R.string.morning_hrv_btn_save))
            }
        } else {
            OutlinedButton(onClick = onDiscard, modifier = discardMod, shape = shape) {
                SingleLineButtonText(text = stringResource(R.string.morning_hrv_btn_discard))
            }
            Button(onClick = onSave, modifier = saveMod, shape = shape) {
                SingleLineButtonText(text = stringResource(R.string.morning_hrv_btn_save))
            }
        }
    }
}

@Composable
private fun SingleLineButtonText(text: String) {
    Text(
        text = text,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * Full-width prominent Material 3 primary **Done** (`Fertig`) CTA surfaced near `Messergebnis`
 * and at the bottom of `Morning Sleep & Wellness` in the unified Morning HRV Check layout
 * (`REQ-HRV-059.1`, `ATT-10448`).
 */
@Composable
internal fun ProminentDoneButton(
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(
            text = stringResource(R.string.morning_hrv_pinned_btn_done),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Shared label and saved-checkmark content for standalone wellness save buttons.
 */
@Composable
internal fun SaveWellnessButtonContent(isWellnessSaved: Boolean) {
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
