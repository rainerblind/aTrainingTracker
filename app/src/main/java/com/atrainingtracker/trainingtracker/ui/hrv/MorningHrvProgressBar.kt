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

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlin.math.ceil

private const val EXTENSION_TARGET_BEATS_PER_ARTIFACT = 25 // floor(A / 0.04) + 1 = 25 * A + 1
private const val SECONDS_PER_MINUTE = 60.0
private const val PROGRESS_BAR_HEIGHT_DP = 6
private const val PROGRESS_BAR_CORNER_DP = 3
private const val BOUNDARY_MARKER_WIDTH_DP = 1.5f

/**
 * Normalized `[0f..1f]` segment geometry for the unified continuous Morning HRV progress bar
 * spanning stabilization, nominal measurement, and optional adaptive extension (`REQ-PER-032.1`,
 * `ATT-10096`).
 */
internal data class MorningHrvProgressSegments(
    val stabilizationFilledFraction: Float,
    val measurementFilledFraction: Float,
    val extensionFilledFraction: Float,
    val stabilizationCapacityFraction: Float,
    val measurementCapacityFraction: Float,
    val extensionCapacityFraction: Float,
    val totalFilledFraction: Float = (
        stabilizationFilledFraction + measurementFilledFraction + extensionFilledFraction
        ).coerceIn(0f, 1f)
)

/**
 * Computes the live minimum expected remaining extension seconds during [MorningHrvPhase.EXTENDING]
 * required to dilute [artifactCount] flagged artifacts in [beatCount] buffered beats strictly below
 * `4.0%` (`N_target = floor(A / 0.04) + 1 = 25 * A + 1`), capped at
 * `maxExtensionSec - extensionElapsedSec` (`REQ-PER-032.4`, `ATT-10096`).
 */
internal fun computeEstimatedExtensionRemainingSec(
    beatCount: Int,
    artifactCount: Int,
    currentHeartRateBpm: Int?,
    elapsedMeasuringSec: Int,
    extensionElapsedSec: Int,
    maxExtensionSec: Int = MorningHrvCheckViewModel.MAX_EXTENSION_SEC
): Int {
    val remainingCapSec = (maxExtensionSec - extensionElapsedSec).coerceAtLeast(0)
    val safeBeats = beatCount.coerceAtLeast(0)
    val safeArtifacts = artifactCount.coerceAtLeast(0)
    val deltaBeats = (EXTENSION_TARGET_BEATS_PER_ARTIFACT * safeArtifacts + 1 - safeBeats).coerceAtLeast(0)
    val beatsPerSec = resolveBeatsPerSecond(currentHeartRateBpm, safeBeats, elapsedMeasuringSec)

    return when {
        remainingCapSec == 0 || deltaBeats == 0 -> 0
        beatsPerSec == null -> remainingCapSec
        else -> minOf(ceil(deltaBeats.toDouble() / beatsPerSec).toInt().coerceAtLeast(1), remainingCapSec)
    }
}

private fun resolveBeatsPerSecond(
    currentHeartRateBpm: Int?,
    beatCount: Int,
    elapsedMeasuringSec: Int
): Double? = currentHeartRateBpm?.takeIf { it > 0 }?.let { it / SECONDS_PER_MINUTE }
    ?: if (elapsedMeasuringSec > 0 && beatCount > 0) {
        beatCount.toDouble() / elapsedMeasuringSec.toDouble()
    } else {
        null
    }

/**
 * Pure segment-fraction calculator for the unified continuous Morning HRV progress bar across
 * `STABILIZING`, `MEASURING`, and `EXTENDING` (`REQ-PER-032.1`, `ATT-10096`).
 */
internal fun computeUnifiedProgressSegments(uiState: MorningHrvUiState): MorningHrvProgressSegments {
    val stabTotal = uiState.stabilizationDurationSec.coerceAtLeast(0)
    val measTotal = uiState.durationSec.coerceAtLeast(1)
    val nominalTotal = (stabTotal + measTotal).coerceAtLeast(1)

    return when (uiState.phase) {
        MorningHrvPhase.EXTENDING -> computeExtendingProgressSegments(uiState, stabTotal, measTotal, nominalTotal)
        MorningHrvPhase.STABILIZING -> nominalProgressSegments(
            stabTotal = stabTotal,
            measTotal = measTotal,
            stabFilled = (stabTotal - uiState.remainingSec).coerceIn(0, stabTotal),
            measFilled = 0
        )
        MorningHrvPhase.MEASURING -> nominalProgressSegments(
            stabTotal = stabTotal,
            measTotal = measTotal,
            stabFilled = stabTotal,
            measFilled = (measTotal - uiState.remainingSec).coerceIn(0, measTotal)
        )
        MorningHrvPhase.COMPLETED -> nominalProgressSegments(stabTotal, measTotal, stabTotal, measTotal)
        MorningHrvPhase.READY -> nominalProgressSegments(stabTotal, measTotal, 0, 0)
    }
}

private fun nominalProgressSegments(
    stabTotal: Int,
    measTotal: Int,
    stabFilled: Int,
    measFilled: Int
): MorningHrvProgressSegments {
    val totalSpan = (stabTotal + measTotal).coerceAtLeast(1).toFloat()
    return MorningHrvProgressSegments(
        stabilizationFilledFraction = stabFilled / totalSpan,
        measurementFilledFraction = measFilled / totalSpan,
        extensionFilledFraction = 0f,
        stabilizationCapacityFraction = stabTotal / totalSpan,
        measurementCapacityFraction = measTotal / totalSpan,
        extensionCapacityFraction = 0f,
        totalFilledFraction = ((stabFilled + measFilled) / totalSpan).coerceIn(0f, 1f)
    )
}

private fun computeExtendingProgressSegments(
    uiState: MorningHrvUiState,
    stabTotal: Int,
    measTotal: Int,
    nominalTotal: Int
): MorningHrvProgressSegments {
    val maxExt = uiState.maxExtensionSec.coerceAtLeast(1)
    val extElapsed = uiState.extensionElapsedSec.coerceIn(0, maxExt)
    val estRemaining = uiState.effectiveEstimatedExtensionRemainingSec
    val extPlanned = (extElapsed + estRemaining).coerceIn(1, maxExt)
    val totalSpan = (nominalTotal + extPlanned).toFloat()
    return MorningHrvProgressSegments(
        stabilizationFilledFraction = stabTotal / totalSpan,
        measurementFilledFraction = measTotal / totalSpan,
        extensionFilledFraction = extElapsed / totalSpan,
        stabilizationCapacityFraction = stabTotal / totalSpan,
        measurementCapacityFraction = measTotal / totalSpan,
        extensionCapacityFraction = extPlanned / totalSpan,
        totalFilledFraction = ((stabTotal + measTotal + extElapsed) / totalSpan).coerceIn(0f, 1f)
    )
}

/**
 * Unified continuous multi-segment linear progress bar rendered identically in both
 * [PinnedLiveHrvBar] (wellness enabled) and `MeasurementPacingCard` (wellness disabled)
 * (`REQ-PER-032.1`, `ATT-10096`).
 */
@Composable
internal fun UnifiedHrvProgressBar(
    uiState: MorningHrvUiState,
    palette: PacingWarningPalette,
    modifier: Modifier = Modifier
) {
    val segments = computeUnifiedProgressSegments(uiState)
    val trackColor = if (palette.isDarkSurface) TTColor.HrvProgressTrackDark else TTColor.HrvProgressTrackLight
    val stabilizationColor = if (palette.isDarkSurface) TTColor.HrvStabilizationDark else TTColor.HrvStabilizationLight
    val measurementColor = MaterialTheme.colorScheme.primary
    val extensionColor = palette.accent
    val dividerColor = MaterialTheme.colorScheme.surface

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(PROGRESS_BAR_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(PROGRESS_BAR_CORNER_DP.dp))
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = segments.totalFilledFraction,
                    range = 0f..1f
                )
            }
    ) {
        drawRect(color = trackColor, topLeft = Offset.Zero, size = size)
        drawProgressSegment(0f, segments.stabilizationFilledFraction, stabilizationColor)
        drawProgressSegment(
            segments.stabilizationCapacityFraction,
            segments.measurementFilledFraction,
            measurementColor
        )
        drawProgressSegment(
            segments.stabilizationCapacityFraction + segments.measurementCapacityFraction,
            segments.extensionFilledFraction,
            extensionColor
        )
        drawPhaseBoundaryMarkers(segments, dividerColor)
    }
}

private fun DrawScope.drawProgressSegment(
    startFraction: Float,
    widthFraction: Float,
    color: Color
) {
    val startX = (startFraction * size.width).coerceIn(0f, size.width)
    val segmentWidth = (widthFraction * size.width).coerceIn(0f, size.width - startX)
    if (segmentWidth > 0f) {
        drawRect(
            color = color,
            topLeft = Offset(x = startX, y = 0f),
            size = Size(width = segmentWidth, height = size.height)
        )
    }
}

private fun DrawScope.drawPhaseBoundaryMarkers(
    segments: MorningHrvProgressSegments,
    dividerColor: Color
) {
    val markerWidthPx = BOUNDARY_MARKER_WIDTH_DP.dp.toPx()
    if (segments.stabilizationCapacityFraction > 0f && segments.stabilizationCapacityFraction < 1f) {
        val x = (segments.stabilizationCapacityFraction * size.width - markerWidthPx / 2f).coerceAtLeast(0f)
        drawRect(color = dividerColor, topLeft = Offset(x = x, y = 0f), size = Size(markerWidthPx, size.height))
    }
    if (segments.extensionCapacityFraction > 0f) {
        val extStartFraction = segments.stabilizationCapacityFraction + segments.measurementCapacityFraction
        if (extStartFraction < 1f) {
            val x = (extStartFraction * size.width - markerWidthPx / 2f).coerceAtLeast(0f)
            drawRect(color = dividerColor, topLeft = Offset(x = x, y = 0f), size = Size(markerWidthPx, size.height))
        }
    }
}
