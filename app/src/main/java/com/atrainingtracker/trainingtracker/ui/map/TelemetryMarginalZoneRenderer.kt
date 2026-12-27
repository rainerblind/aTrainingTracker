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

package com.atrainingtracker.trainingtracker.ui.map

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.TelemetryHistogramBin
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneDistributionData
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneTimeEntry
import kotlin.math.abs

private const val MARGINAL_BOUNDARY_GRID_ALPHA = 0.35f
private const val MARGINAL_PERCENT_SCALE = 100f
private const val MARGINAL_DASH_LENGTH_DP = 6

/**
 * Styling parameters unifying Portrait inline marginal zone bars and Landscape
 * [AlignedMarginalZoneDistribution] (`REQ-UI-2821.1` / `ATT-10238`).
 */
internal data class MarginalZoneDistributionStyle(
    val stripStartPx: Float,
    val stripWidthPx: Float,
    val zoneTrackAlpha: Float = MARGINAL_HISTOGRAM_BG_ALPHA,
    val zoneFillAlpha: Float = 1f,
    val zoneCornerRadiusPx: Float = 0f,
    val histogramCornerRadiusPx: Float = 0f,
    val histogramForegroundAlpha: Float = 1f,
    val minHistogramBarHeightPx: Float = 1f
)

internal fun isZoneBarDisplayMode(mode: ZoneCardDisplayMode): Boolean =
    mode == ZoneCardDisplayMode.FIVE_ZONES ||
        mode == ZoneCardDisplayMode.COLUMNS ||
        mode == ZoneCardDisplayMode.STACKED_BAR

/**
 * Unified `DrawScope` renderer for both Portrait inline marginal zone bars (`TelemetryMetricGraph`)
 * and Landscape docked zone distributions (`AlignedMarginalZoneDistribution`), preserving
 * `band.zoneIndex` lookup (`ATT-10235`), `Rule 69`/`70` histogram clamping, and canonical zone
 * colors (`ATT-10831`).
 */
internal fun DrawScope.drawMarginalZoneDistribution(
    zoneDistribution: ZoneDistributionData,
    zoneDisplayMode: ZoneCardDisplayMode,
    zoneBands: List<TelemetryZoneBand>,
    dataMin: Double,
    dataMax: Double,
    style: MarginalZoneDistributionStyle,
    valueToY: (Double) -> Float,
    onZoneBandDrawn: (DrawScope.(entry: ZoneTimeEntry, rectTop: Float, rectHeight: Float) -> Unit) = { _, _, _ -> },
    onHistogramBinDrawn: (DrawScope.(bin: TelemetryHistogramBin, rectTop: Float, rectHeight: Float) -> Unit) =
        { _, _, _ -> }
) {
    if (isZoneBarDisplayMode(zoneDisplayMode)) {
        drawZoneBarEntries(zoneDistribution.entries, zoneBands, style, valueToY, onZoneBandDrawn)
    } else if (zoneDisplayMode == ZoneCardDisplayMode.HISTOGRAM && zoneDistribution.histogram != null) {
        drawMarginalHistogramBars(
            bins = zoneDistribution.histogram.linearBins,
            dataMin = dataMin,
            dataMax = dataMax,
            stripStartPx = style.stripStartPx,
            stripWidthPx = style.stripWidthPx,
            valueToY = valueToY,
            rangeMinOf = { it.rangeMin.toDouble() },
            rangeMaxOf = { it.rangeMax.toDouble() },
            durationSecOf = { it.durationSec },
            percentageOf = { it.percentage },
            colorOf = { it.color },
            cornerRadiusPx = style.histogramCornerRadiusPx,
            foregroundAlpha = style.histogramForegroundAlpha,
            minBarHeightPx = style.minHistogramBarHeightPx,
            onBinDrawn = onHistogramBinDrawn
        )
    }
}

private fun DrawScope.drawZoneBarEntries(
    entries: List<ZoneTimeEntry>,
    zoneBands: List<TelemetryZoneBand>,
    style: MarginalZoneDistributionStyle,
    valueToY: (Double) -> Float,
    onZoneBandDrawn: DrawScope.(entry: ZoneTimeEntry, rectTop: Float, rectHeight: Float) -> Unit
) {
    for (entry in entries) {
        val band = TelemetryZoneMath.findZoneBandForEntry(zoneBands, entry.zoneIndex)
        if (band != null) {
            val yTop = valueToY(band.maxVal)
            val yBottom = valueToY(band.minVal)
            val rectTop = minOf(yTop, yBottom)
            val rectHeight = abs(yTop - yBottom)
            if (rectHeight > 0f) {
                drawSingleZoneBar(entry, rectTop, rectHeight, style)
                onZoneBandDrawn(entry, rectTop, rectHeight)
            }
        }
    }
}

private fun DrawScope.drawSingleZoneBar(
    entry: ZoneTimeEntry,
    rectTop: Float,
    rectHeight: Float,
    style: MarginalZoneDistributionStyle
) {
    drawMarginalBarShape(
        color = entry.color.copy(alpha = style.zoneTrackAlpha),
        leftPx = style.stripStartPx,
        topPx = rectTop,
        widthPx = style.stripWidthPx,
        heightPx = rectHeight,
        cornerRadiusPx = style.zoneCornerRadiusPx
    )
    val barWidthPx = (entry.percentage / MARGINAL_PERCENT_SCALE).coerceIn(0f, 1f) * style.stripWidthPx
    if (barWidthPx > 0f) {
        val fgColor = if (style.zoneFillAlpha >= 1f) entry.color else entry.color.copy(alpha = style.zoneFillAlpha)
        drawMarginalBarShape(
            color = fgColor,
            leftPx = style.stripStartPx,
            topPx = rectTop,
            widthPx = barWidthPx,
            heightPx = rectHeight,
            cornerRadiusPx = style.zoneCornerRadiusPx
        )
    }
}

/**
 * Draws the shared top/bottom horizontal boundary gridlines and optional threshold dashes for
 * marginal distribution panes.
 */
internal fun DrawScope.drawMarginalPaneBoundaryLines(
    topPaddingPx: Float,
    chartHeightPx: Float,
    availableWidthPx: Float,
    outlineVariant: Color,
    thresholdDashes: List<Double> = emptyList(),
    valueToY: ((Double) -> Float)? = null
) {
    val gridColor = outlineVariant.copy(alpha = MARGINAL_BOUNDARY_GRID_ALPHA)
    drawLine(gridColor, Offset(0f, topPaddingPx), Offset(availableWidthPx, topPaddingPx), 1f)
    drawLine(
        color = gridColor,
        start = Offset(0f, topPaddingPx + chartHeightPx),
        end = Offset(availableWidthPx, topPaddingPx + chartHeightPx),
        strokeWidth = 1f
    )
    if (thresholdDashes.isNotEmpty() && valueToY != null) {
        val dashPx = MARGINAL_DASH_LENGTH_DP.dp.toPx()
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx), 0f)
        for (dashVal in thresholdDashes) {
            val dashY = valueToY(dashVal)
            drawLine(gridColor, Offset(0f, dashY), Offset(availableWidthPx, dashY), 1f, pathEffect = dashEffect)
        }
    }
}
