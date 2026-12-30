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

package com.atrainingtracker.trainingtracker.ui.settings.zones

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

private const val HRV_DOMAIN_START = 0.30f
private const val HRV_DOMAIN_END = 1.20f
private const val HRV_ROUND_SCALE = 100f
private const val HRV_STEP_DELTA = 0.01f
private const val HRV_SYNC_EPSILON = 0.001f
private const val HRV_DRAG_EPSILON = 0.0001f
private const val HRV_POST_DRAG_SYNC_DELAY_MS = 300L
private const val HRV_CARD_SURFACE_ALPHA = 0.35f

internal fun roundAlpha1(value: Float): Float = Math.round(value * HRV_ROUND_SCALE) / HRV_ROUND_SCALE

/**
 * Creates a gesture-isolation [Modifier] that disables ancestor `HorizontalPager` horizontal
 * scrolling immediately on pointer down and resets cleanly on release/disposal (`REQ-TRK-086.1`).
 */
@Composable
internal fun rememberSliderGestureIsolationModifier(
    vararg interactionSources: MutableInteractionSource,
    onGestureActiveChange: (Boolean) -> Unit
): Modifier {
    val currentOnGestureActiveChange by rememberUpdatedState(onGestureActiveChange)
    var isPointerActive by remember { mutableStateOf(false) }

    val interactionActiveStates = interactionSources.map { source ->
        val isPressed by source.collectIsPressedAsState()
        val isDragged by source.collectIsDraggedAsState()
        isPressed || isDragged
    }
    val isAnyInteractionActive = interactionActiveStates.any { it }
    val currentAnyInteractionActive by rememberUpdatedState(isAnyInteractionActive)
    val isGestureActive = isPointerActive || isAnyInteractionActive

    var lastReportedActive by remember { mutableStateOf<Boolean?>(null) }
    val reportGestureActive: (Boolean) -> Unit = { active ->
        if (lastReportedActive != active) {
            lastReportedActive = active
            currentOnGestureActiveChange(active)
        }
    }

    LaunchedEffect(isGestureActive) { reportGestureActive(isGestureActive) }
    DisposableEffect(Unit) {
        onDispose {
            isPointerActive = false
            reportGestureActive(false)
        }
    }

    return Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            isPointerActive = true
            reportGestureActive(true)
            try {
                var trackingPointer = true
                while (trackingPointer) {
                    val initialEvent = awaitPointerEvent(PointerEventPass.Initial)
                    if (initialEvent.changes.none { it.pressed }) {
                        trackingPointer = false
                    } else {
                        val mainEvent = awaitPointerEvent(PointerEventPass.Main)
                        mainEvent.changes.forEach { change ->
                            val delta = change.positionChange()
                            if (!change.isConsumed && abs(delta.x) > abs(delta.y) && delta.x != 0f) {
                                change.consume()
                            }
                        }
                        trackingPointer = mainEvent.changes.any { it.pressed }
                    }
                }
            } finally {
                isPointerActive = false
                reportGestureActive(currentAnyInteractionActive)
            }
        }
    }
}

@Stable
private class HrvRangeSliderDragState(
    initialT1: Float,
    initialT2: Float,
    private val gap: Float
) {
    var isDragging by mutableStateOf(false)
    var awaitSyncAfterDrag by mutableStateOf(false)
    var dragT1 by mutableFloatStateOf(initialT1)
    var dragT2 by mutableFloatStateOf(initialT2)
    var lastEmittedT1 by mutableFloatStateOf(initialT1)
    var lastEmittedT2 by mutableFloatStateOf(initialT2)

    fun effectiveT1(externalT1: Float): Float = if (isDragging || awaitSyncAfterDrag) dragT1 else externalT1
    fun effectiveT2(externalT2: Float): Float = if (isDragging || awaitSyncAfterDrag) dragT2 else externalT2

    fun syncFromExternal(t1: Float, t2: Float) {
        if (isDragging) return
        val synced = abs(t1 - lastEmittedT1) < HRV_SYNC_EPSILON && abs(t2 - lastEmittedT2) < HRV_SYNC_EPSILON
        if (!awaitSyncAfterDrag || synced) {
            awaitSyncAfterDrag = false
            dragT1 = t1
            dragT2 = t2
            lastEmittedT1 = t1
            lastEmittedT2 = t2
        }
    }

    fun completePostDragSync(latestT1: Float, latestT2: Float) {
        awaitSyncAfterDrag = false
        dragT1 = latestT1
        dragT2 = latestT2
        lastEmittedT1 = latestT1
        lastEmittedT2 = latestT2
    }

    fun onRangeChanged(
        range: ClosedFloatingPointRange<Float>,
        onThresholdsChange: (Float, Float) -> Unit
    ) {
        isDragging = true
        awaitSyncAfterDrag = false
        val (nextT1, nextT2) = clampDraggedThresholds(range, dragT1, dragT2, gap)
        val prevRoundedT1 = roundAlpha1(dragT1)
        val prevRoundedT2 = roundAlpha1(dragT2)
        dragT1 = nextT1
        dragT2 = nextT2
        val roundedT1 = roundAlpha1(nextT1).coerceIn(HRV_DOMAIN_START + gap, HRV_DOMAIN_END)
        val roundedT2 = roundAlpha1(nextT2).coerceIn(HRV_DOMAIN_START, roundedT1 - gap)
        val changed = roundedT1 != prevRoundedT1 || roundedT2 != prevRoundedT2
        val emittedDiff = roundedT1 != lastEmittedT1 || roundedT2 != lastEmittedT2
        if (changed || emittedDiff) {
            lastEmittedT1 = roundedT1
            lastEmittedT2 = roundedT2
            onThresholdsChange(roundedT1, roundedT2)
        }
    }

    fun onDragFinished(onThresholdsChange: (Float, Float) -> Unit) {
        val finalT1 = roundAlpha1(dragT1).coerceIn(HRV_DOMAIN_START + gap, HRV_DOMAIN_END)
        val finalT2 = roundAlpha1(dragT2).coerceIn(HRV_DOMAIN_START, finalT1 - gap)
        dragT1 = finalT1
        dragT2 = finalT2
        if (finalT1 != lastEmittedT1 || finalT2 != lastEmittedT2) {
            lastEmittedT1 = finalT1
            lastEmittedT2 = finalT2
            onThresholdsChange(finalT1, finalT2)
        }
        isDragging = false
        awaitSyncAfterDrag = true
    }
}

/**
 * Unified 3-zone colored dual-thumb range slider for DFA α1 thresholds (T1 and T2)
 * across continuous domain `0.30..1.20` with canonical semantic track colors (`REQ-TRK-061.4a`,
 * `REQ-TRK-061.4b`, `REQ-TRK-086`, `REQ-SET-159.3`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HrvDfaA1RangeSlider(
    t1: Float,
    t2: Float,
    onThresholdsChange: (t1: Float, t2: Float) -> Unit,
    onSliderGestureActiveChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val startInteractionSource = remember { MutableInteractionSource() }
    val endInteractionSource = remember { MutableInteractionSource() }
    val isolationModifier = rememberSliderGestureIsolationModifier(
        startInteractionSource,
        endInteractionSource,
        onGestureActiveChange = onSliderGestureActiveChange
    )
    val dragState = remember {
        HrvRangeSliderDragState(t1, t2, TuningPreferencesDefaults.MIN_DFA_A1_THRESHOLD_GAP)
    }
    val latestT1 by rememberUpdatedState(t1)
    val latestT2 by rememberUpdatedState(t2)

    LaunchedEffect(t1, t2, dragState.isDragging) { dragState.syncFromExternal(t1, t2) }
    LaunchedEffect(dragState.awaitSyncAfterDrag) {
        if (dragState.awaitSyncAfterDrag) {
            delay(HRV_POST_DRAG_SYNC_DELAY_MS)
            dragState.completePostDragSync(latestT1, latestT2)
        }
    }

    val effectiveT1 = dragState.effectiveT1(t1)
    val effectiveT2 = dragState.effectiveT2(t2)
    val domainSum = HRV_DOMAIN_END + HRV_DOMAIN_START
    val sliderRange = (domainSum - effectiveT1)..(domainSum - effectiveT2)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("HrvDfaA1RangeSliderCard")
            .then(isolationModifier),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = HRV_CARD_SURFACE_ALPHA)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            HrvRangeSliderSummaryRow(displayT1 = roundAlpha1(effectiveT1), displayT2 = roundAlpha1(effectiveT2))
            Spacer(modifier = Modifier.height(6.dp))
            RangeSlider(
                value = sliderRange,
                onValueChange = { range -> dragState.onRangeChanged(range, onThresholdsChange) },
                onValueChangeFinished = { dragState.onDragFinished(onThresholdsChange) },
                valueRange = HRV_DOMAIN_START..HRV_DOMAIN_END,
                startInteractionSource = startInteractionSource,
                endInteractionSource = endInteractionSource,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = TTColor.Zone3,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                track = { state -> HrvThreeZoneSliderTrack(state) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("HrvDfaA1RangeSlider")
            )
        }
    }
}

private fun clampDraggedThresholds(
    range: ClosedFloatingPointRange<Float>,
    currentT1: Float,
    currentT2: Float,
    gap: Float
): Pair<Float, Float> {
    val newT1Raw = HRV_DOMAIN_END + HRV_DOMAIN_START - range.start
    val newT2Raw = HRV_DOMAIN_END + HRV_DOMAIN_START - range.endInclusive
    val rawMovedT1 = abs(newT1Raw - currentT1) >= abs(newT2Raw - currentT2)
    return if (rawMovedT1 && abs(newT1Raw - currentT1) > HRV_DRAG_EPSILON) {
        val cT1 = newT1Raw.coerceIn(currentT2 + gap, HRV_DOMAIN_END)
        cT1 to currentT2.coerceIn(HRV_DOMAIN_START, cT1 - gap)
    } else if (abs(newT2Raw - currentT2) > HRV_DRAG_EPSILON) {
        val cT2 = newT2Raw.coerceIn(HRV_DOMAIN_START, currentT1 - gap)
        currentT1.coerceIn(cT2 + gap, HRV_DOMAIN_END) to cT2
    } else {
        val cT1 = newT1Raw.coerceIn(HRV_DOMAIN_START + gap, HRV_DOMAIN_END)
        cT1 to newT2Raw.coerceIn(HRV_DOMAIN_START, cT1 - gap)
    }
}

@Composable
private fun HrvRangeSliderSummaryRow(displayT1: Float, displayT2: Float) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = String.format(Locale.US, "T1: %.2f", displayT1),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = TTColor.Zone2
        )
        Text(
            text = stringResource(R.string.hrv_preview_pill_transition),
            style = MaterialTheme.typography.labelSmall,
            color = TTColor.Zone3
        )
        Text(
            text = String.format(Locale.US, "T2: %.2f", displayT2),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = TTColor.Zone4
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HrvThreeZoneSliderTrack(rangeSliderState: RangeSliderState) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
    ) {
        val w = size.width
        val h = size.height
        val span = (rangeSliderState.valueRange.endInclusive - rangeSliderState.valueRange.start)
            .coerceAtLeast(HRV_DRAG_EPSILON)
        val fracStart = ((rangeSliderState.activeRangeStart - rangeSliderState.valueRange.start) / span)
            .coerceIn(0f, 1f)
        val fracEnd = ((rangeSliderState.activeRangeEnd - rangeSliderState.valueRange.start) / span)
            .coerceIn(0f, 1f)
        val xStart = w * fracStart
        val xEnd = w * fracEnd

        drawRect(color = TTColor.Zone2, topLeft = Offset(0f, 0f), size = Size(xStart, h))
        drawRect(
            color = TTColor.Zone3,
            topLeft = Offset(xStart, 0f),
            size = Size((xEnd - xStart).coerceAtLeast(0f), h)
        )
        drawRect(
            color = TTColor.Zone4,
            topLeft = Offset(xEnd, 0f),
            size = Size((w - xEnd).coerceAtLeast(0f), h)
        )
    }
}

/**
 * Renders a fine `0.01`-step threshold control row with `48.dp` stepper buttons and optional slider
 * (`REQ-TRK-061.4`, `REQ-TRK-086`, `REQ-SET-158.4`, `REQ-SET-159.3`).
 */
@Composable
fun HrvThresholdControlRow(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    minAllowed: Float,
    maxAllowed: Float,
    helperText: String,
    showSlider: Boolean = true,
    onSliderGestureActiveChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sliderInteractionSource = remember { MutableInteractionSource() }
    val sliderIsolationModifier = if (showSlider) {
        rememberSliderGestureIsolationModifier(
            sliderInteractionSource,
            onGestureActiveChange = onSliderGestureActiveChange
        )
    } else {
        Modifier
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = HRV_CARD_SURFACE_ALPHA)
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = helperText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HrvThresholdStepperButtons(
                    value = value,
                    minAllowed = minAllowed,
                    maxAllowed = maxAllowed,
                    onValueChange = onValueChange
                )
            }
            if (showSlider) {
                Slider(
                    value = value.coerceIn(minAllowed, maxAllowed),
                    onValueChange = { newVal ->
                        onValueChange(roundAlpha1(newVal).coerceIn(minAllowed, maxAllowed))
                    },
                    valueRange = valueRange,
                    interactionSource = sliderInteractionSource,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("HrvThresholdControlSlider")
                        .then(sliderIsolationModifier)
                )
            }
        }
    }
}

@Composable
private fun HrvThresholdStepperButtons(
    value: Float,
    minAllowed: Float,
    maxAllowed: Float,
    onValueChange: (Float) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FilledTonalIconButton(
            onClick = { onValueChange(roundAlpha1(value - HRV_STEP_DELTA).coerceIn(minAllowed, maxAllowed)) },
            modifier = Modifier.size(48.dp),
            enabled = value > minAllowed + HRV_SYNC_EPSILON
        ) {
            Text("-", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Text(
            text = String.format(Locale.US, "%.2f", value),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        FilledTonalIconButton(
            onClick = { onValueChange(roundAlpha1(value + HRV_STEP_DELTA).coerceIn(minAllowed, maxAllowed)) },
            modifier = Modifier.size(48.dp),
            enabled = value < maxAllowed - HRV_SYNC_EPSILON
        ) {
            Text("+", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Preview(name = "HrvDfaA1RangeSlider - Light", showBackground = true)
@Preview(name = "HrvDfaA1RangeSlider - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun HrvDfaA1RangeSliderPreview() {
    ATrainingTrackerTheme {
        Surface {
            HrvDfaA1RangeSlider(
                t1 = 0.75f,
                t2 = 0.50f,
                onThresholdsChange = { _, _ -> }
            )
        }
    }
}
