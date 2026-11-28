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

package com.atrainingtracker.trainingtracker.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.MmpCurveChartMath
import kotlin.math.roundToInt

/**
 * Reusable Compose Canvas 2D MMP Power-Duration Density Heatmap & P50 Median Renderer
 * (`REQ-REV-024.2`, `ATT-9819`; shared directly with longitudinal Fitness & Physiology MMP density `ATT-9821`).
 *
 * Renders:
 * 1. A cached, bilinearly-filtered (`FilterQuality.High`) [ImageBitmap] density cloud sampled directly
 *    from [MmpDensityGrid] in log-duration × linear-power space and clipped strictly inside the plot bounds
 *    beneath the solid MMP max curve (zero per-frame shader or array allocations during interactive scrubbing).
 * 2. A subtle dashed P50 median curve using centralized [TTColor.resolveMmpDensityRamp] tokens.
 * 3. A crisp vertical interactive scrub hairline + dot highlight markers on Max and P50 Median curves.
 */
object MmpDensityHeatmapRenderer {

    const val DEFAULT_BITMAP_WIDTH: Int = 96
    const val DEFAULT_BITMAP_HEIGHT: Int = 48

    /**
     * Builds an [ImageBitmap] encoding the 2D density cloud across the plot domain
     * `[minDurationSec..maxDurationSec]` (logarithmic X) × `[0..yAxisMaxWatts]` (linear Y).
     *
     * Returns `null` when [grid] is unavailable or the domain is degenerate.
     */
    fun buildHeatmapImageBitmap(
        grid: MmpDensityGrid,
        minDurationSec: Int,
        maxDurationSec: Int,
        yAxisMaxWatts: Double,
        isDarkTheme: Boolean,
        bitmapWidth: Int = DEFAULT_BITMAP_WIDTH,
        bitmapHeight: Int = DEFAULT_BITMAP_HEIGHT
    ): ImageBitmap? {
        if (!grid.isAvailable || grid.durationsSec.isEmpty() || !yAxisMaxWatts.isFinite() || yAxisMaxWatts <= 0.0) {
            return null
        }
        val w = bitmapWidth.coerceIn(16, 256)
        val h = bitmapHeight.coerceIn(16, 128)
        val pixels = IntArray(w * h)

        // Precompute duration in seconds for each horizontal bitmap pixel (log X-axis)
        val pixelDurations = DoubleArray(w) { px ->
            val fracX = if (w > 1) px.toFloat() / (w - 1).toFloat() else 0f
            MmpCurveChartMath.logFractionToDuration(
                fraction = fracX,
                minSec = minDurationSec,
                maxSec = maxDurationSec
            )
        }

        // Precompute power in Watts for each vertical bitmap pixel (top = yAxisMaxWatts, bottom = 0 W)
        val pixelWatts = DoubleArray(h) { py ->
            val fracY = if (h > 1) 1.0 - (py.toDouble() / (h - 1).toDouble()) else 0.0
            fracY * yAxisMaxWatts
        }

        var hasAnyVisiblePixel = false
        for (py in 0 until h) {
            val watts = pixelWatts[py]
            val rowOffset = py * w
            for (px in 0 until w) {
                val intensity = grid.sampleIntensity(pixelDurations[px], watts)
                if (intensity > 0.015f) {
                    val color = TTColor.sampleMmpDensityColor(intensity, isDarkTheme)
                    pixels[rowOffset + px] = color.toArgb()
                    hasAnyVisiblePixel = true
                }
            }
        }

        if (!hasAnyVisiblePixel) return null

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        return bitmap.asImageBitmap()
    }
}

/**
 * Remembers and caches the hardware-ready 2D density heatmap [ImageBitmap] so scrubbing or parent
 * recompositions incur zero per-frame pixel recomputation (`REQ-REV-024.2`).
 */
@Composable
fun rememberMmpDensityHeatmapBitmap(
    grid: MmpDensityGrid?,
    minDurationSec: Int,
    maxDurationSec: Int,
    yAxisMaxWatts: Double,
    isDarkTheme: Boolean
): ImageBitmap? = remember(grid, minDurationSec, maxDurationSec, yAxisMaxWatts, isDarkTheme) {
    if (grid == null || !grid.isAvailable) {
        null
    } else {
        MmpDensityHeatmapRenderer.buildHeatmapImageBitmap(
            grid = grid,
            minDurationSec = minDurationSec,
            maxDurationSec = maxDurationSec,
            yAxisMaxWatts = yAxisMaxWatts,
            isDarkTheme = isDarkTheme
        )
    }
}

/**
 * Draws a cached [heatmapBitmap] strictly clipped inside `[plotLeft, plotTop, plotWidth, plotHeight]`
 * using smooth bilinear filtering (`FilterQuality.High`).
 */
fun DrawScope.drawMmpDensityHeatmap(
    heatmapBitmap: ImageBitmap?,
    plotLeft: Float,
    plotTop: Float,
    plotWidth: Float,
    plotHeight: Float
) {
    if (heatmapBitmap == null || plotWidth <= 1f || plotHeight <= 1f) return
    val dstOffset = IntOffset(plotLeft.roundToInt(), plotTop.roundToInt())
    val dstSize = IntSize(plotWidth.roundToInt().coerceAtLeast(1), plotHeight.roundToInt().coerceAtLeast(1))
    clipRect(
        left = plotLeft,
        top = plotTop,
        right = plotLeft + plotWidth,
        bottom = plotTop + plotHeight
    ) {
        drawImage(
            image = heatmapBitmap,
            dstOffset = dstOffset,
            dstSize = dstSize,
            filterQuality = FilterQuality.High
        )
    }
}

/**
 * Draws the subtle dashed P50 median curve from [grid] across `[minDurationSec..maxDurationSec]`,
 * clipped inside the active plot bounds (`REQ-REV-024.2`).
 */
fun DrawScope.drawMmpMedianCurve(
    grid: MmpDensityGrid?,
    minDurationSec: Int,
    maxDurationSec: Int,
    yAxisMaxWatts: Double,
    plotLeft: Float,
    plotTop: Float,
    plotWidth: Float,
    plotHeight: Float,
    isDarkTheme: Boolean
) {
    if (grid == null || !grid.isAvailable || grid.durationsSec.size < 2 || yAxisMaxWatts <= 0.0) return
    val strokeColor = TTColor.resolveMmpDensityRamp(isDarkTheme).medianStrokeColor

    val points = ArrayList<Offset>(grid.durationsSec.size)
    for (i in grid.durationsSec.indices) {
        val medW = grid.medianWatts.getOrNull(i) ?: continue
        if (!medW.isFinite() || medW <= 0.0) continue
        val fracX = MmpCurveChartMath.durationToLogFraction(
            seconds = grid.durationsSec[i],
            minSec = minDurationSec,
            maxSec = maxDurationSec
        )
        val fracY = (medW / yAxisMaxWatts).toFloat().coerceIn(0f, 1f)
        points.add(
            Offset(
                x = plotLeft + fracX * plotWidth,
                y = plotTop + (1f - fracY) * plotHeight
            )
        )
    }
    if (points.size < 2) return

    val medianPath = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
            lineTo(points[i].x, points[i].y)
        }
    }

    clipRect(
        left = plotLeft,
        top = plotTop,
        right = plotLeft + plotWidth,
        bottom = plotTop + plotHeight
    ) {
        drawPath(
            path = medianPath,
            color = strokeColor.copy(alpha = 0.90f),
            style = Stroke(
                width = 1.6.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
            )
        )
    }
}

/**
 * Draws the vertical interactive scrub hairline and active value dots for Max (MMP) and optional
 * P50 Median at [scrubDurationSec] (`REQ-REV-024.3`).
 */
fun DrawScope.drawMmpScrubOverlay(
    scrubDurationSec: Int,
    maxWatts: Double?,
    medianWatts: Double?,
    minDurationSec: Int,
    maxDurationSec: Int,
    yAxisMaxWatts: Double,
    plotLeft: Float,
    plotTop: Float,
    plotWidth: Float,
    plotHeight: Float,
    cursorColor: Color,
    maxDotColor: Color,
    medianDotColor: Color,
    surfaceColor: Color
) {
    if (yAxisMaxWatts <= 0.0 || plotWidth <= 1f || plotHeight <= 1f) return
    val fracX = MmpCurveChartMath.durationToLogFraction(
        seconds = scrubDurationSec,
        minSec = minDurationSec,
        maxSec = maxDurationSec
    )
    val x = plotLeft + fracX * plotWidth

    drawLine(
        color = cursorColor.copy(alpha = 0.65f),
        start = Offset(x, plotTop),
        end = Offset(x, plotTop + plotHeight),
        strokeWidth = 1.25.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
    )

    if (medianWatts != null && medianWatts.isFinite() && medianWatts > 0.0) {
        val medY = plotTop + (1f - (medianWatts / yAxisMaxWatts).toFloat().coerceIn(0f, 1f)) * plotHeight
        drawCircle(color = medianDotColor, radius = 4.5.dp.toPx(), center = Offset(x, medY))
        drawCircle(color = surfaceColor, radius = 2.dp.toPx(), center = Offset(x, medY))
    }

    if (maxWatts != null && maxWatts.isFinite() && maxWatts > 0.0) {
        val maxY = plotTop + (1f - (maxWatts / yAxisMaxWatts).toFloat().coerceIn(0f, 1f)) * plotHeight
        drawCircle(color = maxDotColor.copy(alpha = 0.28f), radius = 8.dp.toPx(), center = Offset(x, maxY))
        drawCircle(color = maxDotColor, radius = 4.5.dp.toPx(), center = Offset(x, maxY))
        drawCircle(color = surfaceColor, radius = 2.dp.toPx(), center = Offset(x, maxY))
    }
}
