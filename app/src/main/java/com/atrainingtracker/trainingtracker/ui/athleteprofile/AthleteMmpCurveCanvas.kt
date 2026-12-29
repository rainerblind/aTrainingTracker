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

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.database.AthleteMmpBenchmark
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.ui.common.safePrimaryLocale
import com.atrainingtracker.trainingtracker.ui.components.MmpHeatmapDrawCache
import com.atrainingtracker.trainingtracker.ui.components.drawMmpDensityHeatmap
import com.atrainingtracker.trainingtracker.ui.components.drawMmpMedianCurve
import com.atrainingtracker.trainingtracker.ui.components.drawMmpScrubOverlay
import com.atrainingtracker.trainingtracker.ui.components.rememberMmpDensityHeatmapBitmap
import com.atrainingtracker.trainingtracker.ui.components.rememberMmpHeatmapDrawCache
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.MmpCurveChartMath
import com.atrainingtracker.trainingtracker.ui.tracking.MmpPlotPoint
import com.atrainingtracker.trainingtracker.ui.tracking.MmpTick
import com.atrainingtracker.trainingtracker.ui.tracking.MmpXAxisBounds
import java.util.Locale

private const val MMP_CHART_LEFT_PAD_DP = 40
private const val MMP_CHART_RIGHT_PAD_DP = 16
private const val MMP_CHART_TOP_PAD_DP = 18
private const val MMP_CHART_BOTTOM_PAD_DP = 22
private const val MMP_AXIS_TEXT_SP = 10
private const val MMP_VALUE_TEXT_SP = 9.5f
private const val MMP_Y_STEPS = 3
private const val MMP_GRID_ALPHA = 0.45f
private const val MMP_X_GRID_ALPHA = 0.35f
private const val MMP_CP_LINE_ALPHA = 0.90f
private const val MMP_REF_LINE_ALPHA = 0.65f
private const val MMP_REF_DOT_ALPHA = 0.75f
private const val MMP_FILL_TOP_ALPHA = 0.24f
private const val MMP_FILL_BOTTOM_ALPHA = 0.02f
private const val MMP_Y_LABEL_INSET_DP = 4
private const val MMP_Y_LABEL_BASELINE_DP = 3.5f
private const val MMP_X_LABEL_INSET_DP = 2
private const val MMP_X_LABEL_BOTTOM_DP = 4
private const val MMP_CP_STROKE_DP = 1.8f
private const val MMP_REF_STROKE_DP = 1.75f
private const val MMP_REF_DOT_RADIUS_DP = 2.5f
private const val MMP_PRIMARY_STROKE_DP = 2.5f
private const val MMP_MARKER_OUTER_DP = 4
private const val MMP_MARKER_INNER_DP = 2
private const val MMP_LABEL_LEFT_MARGIN_DP = 6
private const val MMP_LABEL_Y_OFFSET_DP = 7
private const val MMP_LABEL_TOP_OFFSET_DP = 3
private const val MMP_CP_DASH_ON = 7f
private const val MMP_CP_DASH_OFF = 6f
private const val MMP_REF_DASH_ON = 10f
private const val MMP_REF_DASH_OFF = 8f
private const val MMP_HALF = 2f

private class MmpDrawBuffers {
    val hyperbolaPath = Path()
    val refPath = Path()
    val curvePath = Path()
    val fillPath = Path()
    val cpDashEffect = PathEffect.dashPathEffect(floatArrayOf(MMP_CP_DASH_ON, MMP_CP_DASH_OFF), 0f)
    val refDashEffect = PathEffect.dashPathEffect(floatArrayOf(MMP_REF_DASH_ON, MMP_REF_DASH_OFF), 0f)
}

private data class MmpCanvasPlotBox(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height

    fun toOffset(point: MmpPlotPoint): Offset = Offset(
        x = left + point.normX * width,
        y = top + (1f - point.normY) * height
    )
}

@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@Composable
internal fun AthleteMmpCurveCanvas(
    selectedBenchmarks: List<AthleteMmpBenchmark>,
    allTimeBenchmarks: List<AthleteMmpBenchmark>,
    showAllTimeDashedOverlay: Boolean,
    enableCriticalPowerModel: Boolean,
    cpWatts: Double?,
    wPrimeKj: Double?,
    densityGrid: MmpDensityGrid?,
    showDensityHeatmap: Boolean,
    isDarkSurface: Boolean,
    medianLineColor: Color,
    scrubReadout: AthleteMmpScrubReadout?,
    onScrubDurationChange: (Double?) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val hapticFeedback = LocalHapticFeedback.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val cpModelColor = TTColor.PmcTsbAmber
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surfaceColor = MaterialTheme.colorScheme.surface

    val xAxisPaint = remember(density, onSurfaceVariantColor) {
        Paint().apply {
            color = onSurfaceVariantColor.toArgb()
            textSize = with(density) { MMP_AXIS_TEXT_SP.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }
    val yAxisPaint = remember(density, onSurfaceVariantColor) {
        Paint().apply {
            color = onSurfaceVariantColor.toArgb()
            textSize = with(density) { MMP_AXIS_TEXT_SP.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
        }
    }
    val valuePaint = remember(density, primaryColor) {
        Paint().apply {
            color = primaryColor.toArgb()
            textSize = with(density) { MMP_VALUE_TEXT_SP.sp.toPx() }
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    val buffers = remember { MmpDrawBuffers() }

    val selectedSeries = remember(selectedBenchmarks) {
        selectedBenchmarks.associate { it.durationSeconds to it.peakWatts }
    }
    val allTimeSeries = remember(allTimeBenchmarks) {
        allTimeBenchmarks.associate { it.durationSeconds to it.peakWatts }
    }
    val bounds = remember(selectedSeries, allTimeSeries) {
        val plottedDurations = buildList {
            selectedSeries.forEach { (sec, w) -> if (sec > 0 && w.isFinite() && w > 0.0) add(sec) }
            allTimeSeries.forEach { (sec, w) -> if (sec > 0 && w.isFinite() && w > 0.0) add(sec) }
        }
        MmpCurveChartMath.resolveXAxisBounds(plottedDurations)
    }
    val axisTicks = remember(bounds) { MmpCurveChartMath.resolveAxisTicks(bounds) }
    val maxWatts = remember(selectedSeries, allTimeSeries) {
        MmpCurveChartMath.resolveYAxisMaxWatts(selectedSeries.values, allTimeSeries.values)
    }
    val hyperbolaSamples = remember(bounds, cpWatts, wPrimeKj, enableCriticalPowerModel) {
        AthleteMmpMath.sampleCpHyperbolaCurve(
            bounds = bounds,
            cpWatts = cpWatts,
            wPrimeKj = wPrimeKj,
            enableCriticalPowerModel = enableCriticalPowerModel
        )
    }
    val refPoints = remember(showAllTimeDashedOverlay, allTimeSeries, bounds, maxWatts) {
        if (showAllTimeDashedOverlay) {
            MmpCurveChartMath.mapSeriesToNormalizedPoints(allTimeSeries, bounds, maxWatts)
        } else {
            emptyList()
        }
    }
    val selectedPoints = remember(selectedSeries, bounds, maxWatts) {
        MmpCurveChartMath.mapSeriesToNormalizedPoints(selectedSeries, bounds, maxWatts)
    }
    val heatmapBitmap = rememberMmpDensityHeatmapBitmap(
        grid = if (showDensityHeatmap) densityGrid else null,
        minDurationSec = bounds.minDurationSec,
        maxDurationSec = bounds.maxDurationSec,
        yAxisMaxWatts = maxWatts,
        isDarkTheme = isDarkSurface
    )
    val heatmapDrawCache = rememberMmpHeatmapDrawCache()

    val latestBounds by rememberUpdatedState(bounds)
    val latestOnScrub by rememberUpdatedState(onScrubDurationChange)
    val latestCurrentDurationSec by rememberUpdatedState(scrubReadout?.durationSeconds)
    val latestHaptic by rememberUpdatedState(hapticFeedback)
    val currentLocale = LocalConfiguration.current.safePrimaryLocale()
    val wattsCompactFmt = stringResource(R.string.athlete_profile_mmp_watts_compact_fmt)

    val gestureModifier = Modifier.pointerInput(Unit) {
        detectMmpTapAndLongPressScrub(
            leftPadPx = MMP_CHART_LEFT_PAD_DP.dp.toPx(),
            rightPadPx = MMP_CHART_RIGHT_PAD_DP.dp.toPx(),
            boundsProvider = { latestBounds },
            onTapDuration = { tappedDuration ->
                latestOnScrub(
                    AthleteMmpMath.resolveNextTapDuration(
                        currentDurationSec = latestCurrentDurationSec,
                        tappedDurationSec = tappedDuration,
                        bounds = latestBounds
                    )
                )
            },
            onLongPressScrubStart = { duration ->
                latestHaptic.performHapticFeedback(HapticFeedbackType.LongPress)
                latestOnScrub(duration)
            },
            onLongPressScrubMove = { duration -> latestOnScrub(duration) }
        )
    }

    Canvas(modifier = modifier.then(gestureModifier)) {
        val leftPad = MMP_CHART_LEFT_PAD_DP.dp.toPx()
        val rightPad = MMP_CHART_RIGHT_PAD_DP.dp.toPx()
        val topPad = MMP_CHART_TOP_PAD_DP.dp.toPx()
        val bottomPad = MMP_CHART_BOTTOM_PAD_DP.dp.toPx()
        val box = MmpCanvasPlotBox(
            left = leftPad,
            top = topPad,
            width = (size.width - leftPad - rightPad).coerceAtLeast(1f),
            height = (size.height - topPad - bottomPad).coerceAtLeast(1f)
        )

        drawMmpGridAndAxes(
            box = box,
            maxWatts = maxWatts,
            bounds = bounds,
            axisTicks = axisTicks,
            outlineColor = outlineColor,
            yAxisPaint = yAxisPaint,
            xAxisPaint = xAxisPaint,
            locale = currentLocale,
            wattsCompactFmt = wattsCompactFmt
        )
        drawMmpHeatmapAndMedian(
            box = box,
            showDensityHeatmap = showDensityHeatmap,
            heatmapBitmap = heatmapBitmap,
            densityGrid = densityGrid,
            bounds = bounds,
            maxWatts = maxWatts,
            isDarkSurface = isDarkSurface,
            heatmapDrawCache = heatmapDrawCache
        )
        drawMmpHyperbolaOverlay(box, hyperbolaSamples, maxWatts, cpModelColor, buffers)
        drawMmpAllTimeReference(box, refPoints, onSurfaceVariantColor, buffers)
        drawMmpSelectedSeries(
            box = box,
            selectedPoints = selectedPoints,
            showGradientFill = !showDensityHeatmap || heatmapBitmap == null,
            primaryColor = primaryColor,
            surfaceColor = surfaceColor,
            valuePaint = valuePaint,
            buffers = buffers,
            locale = currentLocale,
            wattsCompactFmt = wattsCompactFmt
        )
        if (scrubReadout != null) {
            drawMmpScrubOverlay(
                scrubDurationSec = scrubReadout.durationSeconds,
                maxWatts = scrubReadout.maxWatts,
                medianWatts = if (showDensityHeatmap) scrubReadout.medianWatts else null,
                minDurationSec = bounds.minDurationSec,
                maxDurationSec = bounds.maxDurationSec,
                yAxisMaxWatts = maxWatts,
                plotLeft = box.left,
                plotTop = box.top,
                plotWidth = box.width,
                plotHeight = box.height,
                cursorColor = onSurfaceVariantColor,
                maxDotColor = primaryColor,
                medianDotColor = medianLineColor,
                surfaceColor = surfaceColor
            )
        }
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawMmpGridAndAxes(
    box: MmpCanvasPlotBox,
    maxWatts: Double,
    bounds: MmpXAxisBounds,
    axisTicks: List<MmpTick>,
    outlineColor: Color,
    yAxisPaint: Paint,
    xAxisPaint: Paint,
    locale: Locale,
    wattsCompactFmt: String
) {
    for (i in 0..MMP_Y_STEPS) {
        val frac = i.toFloat() / MMP_Y_STEPS
        val y = box.top + (1f - frac) * box.height
        val wattsLabel = String.format(
            locale,
            wattsCompactFmt,
            AthleteMetricsPlotMath.safeRoundToIntOrNull(frac * maxWatts) ?: 0
        )
        drawLine(
            color = outlineColor.copy(alpha = MMP_GRID_ALPHA),
            start = Offset(box.left, y),
            end = Offset(box.right, y),
            strokeWidth = 1.dp.toPx()
        )
        drawContext.canvas.nativeCanvas.drawText(
            wattsLabel,
            box.left - MMP_Y_LABEL_INSET_DP.dp.toPx(),
            y + MMP_Y_LABEL_BASELINE_DP.dp.toPx(),
            yAxisPaint
        )
    }

    axisTicks.forEach { tick ->
        val frac = MmpCurveChartMath.durationToLogFraction(
            tick.durationSeconds,
            bounds.minDurationSec,
            bounds.maxDurationSec
        )
        val x = box.left + frac * box.width
        drawLine(
            color = outlineColor.copy(alpha = MMP_X_GRID_ALPHA),
            start = Offset(x, box.top),
            end = Offset(x, box.bottom),
            strokeWidth = 1.dp.toPx()
        )
        val halfLabel = xAxisPaint.measureText(tick.label) / MMP_HALF
        val minX = box.left + halfLabel
        val maxX = (size.width - halfLabel - MMP_X_LABEL_INSET_DP.dp.toPx()).coerceAtLeast(minX)
        drawContext.canvas.nativeCanvas.drawText(
            tick.label,
            x.coerceIn(minX, maxX),
            size.height - MMP_X_LABEL_BOTTOM_DP.dp.toPx(),
            xAxisPaint
        )
    }
}

@Suppress("LongParameterList")
private fun DrawScope.drawMmpHeatmapAndMedian(
    box: MmpCanvasPlotBox,
    showDensityHeatmap: Boolean,
    heatmapBitmap: ImageBitmap?,
    densityGrid: MmpDensityGrid?,
    bounds: MmpXAxisBounds,
    maxWatts: Double,
    isDarkSurface: Boolean,
    heatmapDrawCache: MmpHeatmapDrawCache
) {
    if (showDensityHeatmap && heatmapBitmap != null) {
        drawMmpDensityHeatmap(
            heatmapBitmap = heatmapBitmap,
            plotLeft = box.left,
            plotTop = box.top,
            plotWidth = box.width,
            plotHeight = box.height
        )
    }
    if (showDensityHeatmap && densityGrid != null && densityGrid.isAvailable) {
        drawMmpMedianCurve(
            grid = densityGrid,
            minDurationSec = bounds.minDurationSec,
            maxDurationSec = bounds.maxDurationSec,
            yAxisMaxWatts = maxWatts,
            plotLeft = box.left,
            plotTop = box.top,
            plotWidth = box.width,
            plotHeight = box.height,
            isDarkTheme = isDarkSurface,
            drawCache = heatmapDrawCache
        )
    }
}

private fun DrawScope.drawMmpHyperbolaOverlay(
    box: MmpCanvasPlotBox,
    hyperbolaSamples: List<Pair<Float, Double>>,
    maxWatts: Double,
    cpModelColor: Color,
    buffers: MmpDrawBuffers
) {
    if (hyperbolaSamples.size < 2 || maxWatts <= 0.0) return
    buffers.hyperbolaPath.reset()
    hyperbolaSamples.forEachIndexed { idx, (normX, watts) ->
        val x = box.left + normX * box.width
        val rawNormY = (watts / maxWatts).toFloat()
        val y = box.top + (1f - rawNormY) * box.height
        if (idx == 0) buffers.hyperbolaPath.moveTo(x, y) else buffers.hyperbolaPath.lineTo(x, y)
    }
    clipRect(left = box.left, top = box.top, right = box.right, bottom = box.bottom) {
        drawPath(
            path = buffers.hyperbolaPath,
            color = cpModelColor.copy(alpha = MMP_CP_LINE_ALPHA),
            style = Stroke(
                width = MMP_CP_STROKE_DP.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = buffers.cpDashEffect
            )
        )
    }
}

private fun DrawScope.drawMmpAllTimeReference(
    box: MmpCanvasPlotBox,
    refPoints: List<MmpPlotPoint>,
    onSurfaceVariantColor: Color,
    buffers: MmpDrawBuffers
) {
    if (refPoints.isEmpty()) return
    if (refPoints.size >= 2) {
        buffers.refPath.reset()
        val first = box.toOffset(refPoints.first())
        buffers.refPath.moveTo(first.x, first.y)
        for (i in 1 until refPoints.size) {
            val pt = box.toOffset(refPoints[i])
            buffers.refPath.lineTo(pt.x, pt.y)
        }
        drawPath(
            path = buffers.refPath,
            color = onSurfaceVariantColor.copy(alpha = MMP_REF_LINE_ALPHA),
            style = Stroke(
                width = MMP_REF_STROKE_DP.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = buffers.refDashEffect
            )
        )
    }
    val dotRadius = MMP_REF_DOT_RADIUS_DP.dp.toPx()
    refPoints.forEach { point ->
        drawCircle(
            color = onSurfaceVariantColor.copy(alpha = MMP_REF_DOT_ALPHA),
            radius = dotRadius,
            center = box.toOffset(point)
        )
    }
}

@Suppress("LongParameterList", "LongMethod")
private fun DrawScope.drawMmpSelectedSeries(
    box: MmpCanvasPlotBox,
    selectedPoints: List<MmpPlotPoint>,
    showGradientFill: Boolean,
    primaryColor: Color,
    surfaceColor: Color,
    valuePaint: Paint,
    buffers: MmpDrawBuffers,
    locale: Locale,
    wattsCompactFmt: String
) {
    if (selectedPoints.size >= 2) {
        buffers.curvePath.reset()
        val first = box.toOffset(selectedPoints.first())
        buffers.curvePath.moveTo(first.x, first.y)
        for (i in 1 until selectedPoints.size) {
            val pt = box.toOffset(selectedPoints[i])
            buffers.curvePath.lineTo(pt.x, pt.y)
        }
        if (showGradientFill) {
            val last = box.toOffset(selectedPoints.last())
            buffers.fillPath.reset()
            buffers.fillPath.addPath(buffers.curvePath)
            buffers.fillPath.lineTo(last.x, box.bottom)
            buffers.fillPath.lineTo(first.x, box.bottom)
            buffers.fillPath.close()
            drawPath(
                path = buffers.fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = MMP_FILL_TOP_ALPHA),
                        primaryColor.copy(alpha = MMP_FILL_BOTTOM_ALPHA)
                    ),
                    startY = box.top,
                    endY = box.bottom
                )
            )
        }
        drawPath(
            path = buffers.curvePath,
            color = primaryColor,
            style = Stroke(
                width = MMP_PRIMARY_STROKE_DP.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }

    val outerR = MMP_MARKER_OUTER_DP.dp.toPx()
    val innerR = MMP_MARKER_INNER_DP.dp.toPx()
    val leftMargin = MMP_LABEL_LEFT_MARGIN_DP.dp.toPx()
    val rightMargin = MMP_X_LABEL_INSET_DP.dp.toPx()
    val yOffset = MMP_LABEL_Y_OFFSET_DP.dp.toPx()
    val topMin = box.top - MMP_LABEL_TOP_OFFSET_DP.dp.toPx()
    selectedPoints.forEach { point ->
        val offset = box.toOffset(point)
        drawCircle(color = primaryColor, radius = outerR, center = offset)
        drawCircle(color = surfaceColor, radius = innerR, center = offset)
        val label = AthleteMetricsPlotMath.safeRoundToIntOrNull(point.watts)
            ?.let { String.format(locale, wattsCompactFmt, it) } ?: "—"
        val halfLabel = valuePaint.measureText(label) / MMP_HALF
        val minLabelX = box.left + halfLabel + leftMargin
        val maxLabelX = (size.width - halfLabel - rightMargin).coerceAtLeast(minLabelX)
        drawContext.canvas.nativeCanvas.drawText(
            label,
            offset.x.coerceIn(minLabelX, maxLabelX),
            (offset.y - yOffset).coerceAtLeast(topMin),
            valuePaint
        )
    }
}

private enum class MmpGestureWaitOutcome {
    TAP,
    CANCELLED
}

private suspend fun PointerInputScope.detectMmpTapAndLongPressScrub(
    leftPadPx: Float,
    rightPadPx: Float,
    boundsProvider: () -> MmpXAxisBounds,
    onTapDuration: (Double) -> Unit,
    onLongPressScrubStart: (Double) -> Unit,
    onLongPressScrubMove: (Double) -> Unit
) {
    val touchSlop = viewConfiguration.touchSlop
    val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

    fun xToDuration(x: Float): Double {
        val plotWidth = (size.width - leftPadPx - rightPadPx).coerceAtLeast(1f)
        val frac = ((x - leftPadPx) / plotWidth).coerceIn(0f, 1f)
        val bounds = boundsProvider()
        return MmpCurveChartMath.logFractionToDuration(
            fraction = frac,
            minSec = bounds.minDurationSec,
            maxSec = bounds.maxDurationSec
        )
    }

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        when (awaitMmpTapOrLongPress(down, touchSlop, longPressTimeoutMs)) {
            MmpGestureWaitOutcome.TAP -> onTapDuration(xToDuration(down.position.x))
            MmpGestureWaitOutcome.CANCELLED -> Unit
            null -> {
                onLongPressScrubStart(xToDuration(down.position.x))
                trackMmpLongPressScrub(down.id) { posX -> onLongPressScrubMove(xToDuration(posX)) }
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.awaitMmpTapOrLongPress(
    down: PointerInputChange,
    touchSlop: Float,
    longPressTimeoutMs: Long
): MmpGestureWaitOutcome? = withTimeoutOrNull(longPressTimeoutMs) {
    var outcome: MmpGestureWaitOutcome? = null
    while (outcome == null) {
        val event = awaitPointerEvent()
        val tracked = event.changes.firstOrNull { it.id == down.id }
        val pressedCount = event.changes.count { it.pressed }
        val movedDistance = tracked?.let { (it.position - down.position).getDistance() } ?: Float.MAX_VALUE
        outcome = when {
            tracked == null || !tracked.pressed -> {
                if (tracked != null && !tracked.isConsumed && movedDistance <= touchSlop) {
                    MmpGestureWaitOutcome.TAP
                } else {
                    MmpGestureWaitOutcome.CANCELLED
                }
            }
            pressedCount > 1 || tracked.isConsumed || movedDistance > touchSlop -> MmpGestureWaitOutcome.CANCELLED
            else -> null
        }
    }
    outcome
}

private suspend fun AwaitPointerEventScope.trackMmpLongPressScrub(
    pointerId: PointerId,
    onMoveX: (Float) -> Unit
) {
    var active = true
    while (active) {
        val event = awaitPointerEvent()
        val tracked = event.changes.firstOrNull { it.id == pointerId }
        if (tracked == null || !tracked.pressed) {
            active = false
        } else {
            tracked.consume()
            onMoveX(tracked.position.x)
        }
    }
}
