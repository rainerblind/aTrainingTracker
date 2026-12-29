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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.MmpCurveChartMath
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val MIN_BITMAP_DIM = 16
private const val MAX_BITMAP_WIDTH = 256
private const val MAX_BITMAP_HEIGHT = 128
private const val VISIBLE_INTENSITY_THRESHOLD = 0.015f
private const val MEDIAN_STROKE_ALPHA = 0.90f
private const val MEDIAN_STROKE_WIDTH_DP = 1.6f
private const val MEDIAN_DASH_ON_PX = 6f
private const val MEDIAN_DASH_OFF_PX = 5f
private const val SCRUB_LINE_ALPHA = 0.65f
private const val SCRUB_LINE_WIDTH_DP = 1.25f
private const val SCRUB_DASH_ON_PX = 6f
private const val SCRUB_DASH_OFF_PX = 4f
private const val SCRUB_DOT_OUTER_RADIUS_DP = 4.5f
private const val SCRUB_DOT_INNER_RADIUS_DP = 2f
private const val SCRUB_MAX_HALO_RADIUS_DP = 8f
private const val SCRUB_MAX_HALO_ALPHA = 0.28f

/**
 * Reusable Compose Canvas 2D MMP Power-Duration Density Heatmap & P50 Median Renderer
 * (`REQ-REV-024.2`, `ATT-9819`; shared directly with longitudinal Fitness & Physiology MMP
 * density `ATT-9821`).
 *
 * Renders:
 * 1. An off-composition rasterized, bilinearly-filtered (`FilterQuality.High`) [ImageBitmap]
 *    density cloud sampled directly from [MmpDensityGrid] in log-duration x linear-power space
 *    and clipped strictly inside the plot bounds beneath the solid MMP max curve.
 * 2. A subtle dashed P50 median curve using hoisted [MmpHeatmapDrawCache] objects (zero per-frame
 *    `ArrayList`, `Path`, `PathEffect`, or `Stroke` allocations during interactive scrubbing).
 * 3. A crisp vertical interactive scrub hairline + dot highlight markers on Max and P50 Median.
 */
object MmpDensityHeatmapRenderer {

    const val DEFAULT_BITMAP_WIDTH: Int = 96
    const val DEFAULT_BITMAP_HEIGHT: Int = 48

    internal val MEDIAN_DASH_EFFECT: PathEffect =
        PathEffect.dashPathEffect(floatArrayOf(MEDIAN_DASH_ON_PX, MEDIAN_DASH_OFF_PX), 0f)

    internal val SCRUB_DASH_EFFECT: PathEffect =
        PathEffect.dashPathEffect(floatArrayOf(SCRUB_DASH_ON_PX, SCRUB_DASH_OFF_PX), 0f)

    internal val fallbackMedianPath: Path = Path()

    private fun isValidHeatmapDomain(grid: MmpDensityGrid, yAxisMaxWatts: Double): Boolean =
        grid.isAvailable && grid.durationsSec.isNotEmpty() && yAxisMaxWatts.isFinite() && yAxisMaxWatts > 0.0

    /**
     * Builds an [ImageBitmap] encoding the 2D density cloud across the plot domain
     * `[minDurationSec..maxDurationSec]` (logarithmic X) x `[0..yAxisMaxWatts]` (linear Y).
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
        if (!isValidHeatmapDomain(grid, yAxisMaxWatts)) {
            return null
        }
        val w = bitmapWidth.coerceIn(MIN_BITMAP_DIM, MAX_BITMAP_WIDTH)
        val h = bitmapHeight.coerceIn(MIN_BITMAP_DIM, MAX_BITMAP_HEIGHT)
        val pixels = IntArray(w * h)

        val pixelDurations = DoubleArray(w) { px ->
            val fracX = if (w > 1) px.toFloat() / (w - 1).toFloat() else 0f
            MmpCurveChartMath.logFractionToDuration(
                fraction = fracX,
                minSec = minDurationSec,
                maxSec = maxDurationSec
            )
        }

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
                if (intensity > VISIBLE_INTENSITY_THRESHOLD) {
                    val color = TTColor.sampleMmpDensityColor(intensity, isDarkTheme)
                    pixels[rowOffset + px] = color.toArgb()
                    hasAnyVisiblePixel = true
                }
            }
        }

        return if (hasAnyVisiblePixel) {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
            bitmap.asImageBitmap()
        } else {
            null
        }
    }
}

/**
 * Hoisted draw-state cache preventing per-frame `ArrayList`, `Path`, `PathEffect`, and `Stroke`
 * allocations during MMP median curve rendering (`REQ-UI-2828.1`).
 */
class MmpHeatmapDrawCache internal constructor(
    internal val medianPath: Path,
    internal val medianStroke: Stroke
)

/**
 * Remembers hoisted draw buffers for [drawMmpMedianCurve] keyed strictly on display density.
 */
@Composable
fun rememberMmpHeatmapDrawCache(): MmpHeatmapDrawCache {
    val density = LocalDensity.current
    return remember(density) {
        MmpHeatmapDrawCache(
            medianPath = Path(),
            medianStroke = Stroke(
                width = with(density) { MEDIAN_STROKE_WIDTH_DP.dp.toPx() },
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
                pathEffect = MmpDensityHeatmapRenderer.MEDIAN_DASH_EFFECT
            )
        )
    }
}

/**
 * Asynchronously rasterizes and caches the 2D density heatmap [ImageBitmap] off the composition
 * thread on [dispatcher] (`Dispatchers.Default`), avoiding synchronous 4,608-pixel bitmap loops
 * during Compose composition (`REQ-REV-024.2`, `REQ-UI-2828.1`).
 *
 * In Android Studio `@Preview` inspection mode (`LocalInspectionMode.current`), falls back to
 * synchronous `remember(...)` so previews render immediately without coroutine execution.
 */
@Composable
fun rememberMmpDensityHeatmapBitmap(
    grid: MmpDensityGrid?,
    minDurationSec: Int,
    maxDurationSec: Int,
    yAxisMaxWatts: Double,
    isDarkTheme: Boolean,
    dispatcher: CoroutineDispatcher = Dispatchers.Default
): ImageBitmap? {
    if (LocalInspectionMode.current) {
        return remember(grid, minDurationSec, maxDurationSec, yAxisMaxWatts, isDarkTheme) {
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
    }

    val bitmapState by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = grid,
        key2 = Triple(minDurationSec, maxDurationSec, yAxisMaxWatts),
        key3 = isDarkTheme
    ) {
        value = if (grid == null || !grid.isAvailable) {
            null
        } else {
            withContext(dispatcher) {
                MmpDensityHeatmapRenderer.buildHeatmapImageBitmap(
                    grid = grid,
                    minDurationSec = minDurationSec,
                    maxDurationSec = maxDurationSec,
                    yAxisMaxWatts = yAxisMaxWatts,
                    isDarkTheme = isDarkTheme
                )
            }
        }
    }
    return bitmapState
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
    val dstSize = IntSize(
        plotWidth.roundToInt().coerceAtLeast(1),
        plotHeight.roundToInt().coerceAtLeast(1)
    )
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

private fun isValidMedianDomain(grid: MmpDensityGrid?, yAxisMaxWatts: Double): Boolean =
    grid != null && grid.isAvailable && grid.durationsSec.size >= 2 && yAxisMaxWatts > 0.0

@Suppress("LongParameterList")
private fun populateMedianPath(
    medianPath: Path,
    grid: MmpDensityGrid,
    minDurationSec: Int,
    maxDurationSec: Int,
    yAxisMaxWatts: Double,
    plotLeft: Float,
    plotTop: Float,
    plotWidth: Float,
    plotHeight: Float
): Int {
    medianPath.reset()
    var validPointCount = 0
    for (i in grid.durationsSec.indices) {
        val medW = grid.medianWatts.getOrNull(i)
        if (medW != null && medW.isFinite() && medW > 0.0) {
            val fracX = MmpCurveChartMath.durationToLogFraction(
                seconds = grid.durationsSec[i],
                minSec = minDurationSec,
                maxSec = maxDurationSec
            )
            val fracY = (medW / yAxisMaxWatts).toFloat().coerceIn(0f, 1f)
            val x = plotLeft + fracX * plotWidth
            val y = plotTop + (1f - fracY) * plotHeight
            if (validPointCount == 0) {
                medianPath.moveTo(x, y)
            } else {
                medianPath.lineTo(x, y)
            }
            validPointCount++
        }
    }
    return validPointCount
}

/**
 * Draws the subtle dashed P50 median curve from [grid] across `[minDurationSec..maxDurationSec]`,
 * clipped inside the active plot bounds without per-frame `ArrayList`, `Path`, or `PathEffect`
 * allocations (`REQ-REV-024.2`, `REQ-UI-2828.1`).
 */
@Suppress("LongParameterList")
fun DrawScope.drawMmpMedianCurve(
    grid: MmpDensityGrid?,
    minDurationSec: Int,
    maxDurationSec: Int,
    yAxisMaxWatts: Double,
    plotLeft: Float,
    plotTop: Float,
    plotWidth: Float,
    plotHeight: Float,
    isDarkTheme: Boolean,
    drawCache: MmpHeatmapDrawCache? = null
) {
    val nonNullGrid = grid?.takeIf { isValidMedianDomain(it, yAxisMaxWatts) } ?: return
    val strokeColor = TTColor.resolveMmpDensityRamp(isDarkTheme).medianStrokeColor
    val medianPath = drawCache?.medianPath ?: MmpDensityHeatmapRenderer.fallbackMedianPath
    val validPointCount = populateMedianPath(
        medianPath = medianPath,
        grid = nonNullGrid,
        minDurationSec = minDurationSec,
        maxDurationSec = maxDurationSec,
        yAxisMaxWatts = yAxisMaxWatts,
        plotLeft = plotLeft,
        plotTop = plotTop,
        plotWidth = plotWidth,
        plotHeight = plotHeight
    )
    if (validPointCount < 2) return

    val medianStroke = drawCache?.medianStroke ?: Stroke(
        width = MEDIAN_STROKE_WIDTH_DP.dp.toPx(),
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
        pathEffect = MmpDensityHeatmapRenderer.MEDIAN_DASH_EFFECT
    )

    clipRect(
        left = plotLeft,
        top = plotTop,
        right = plotLeft + plotWidth,
        bottom = plotTop + plotHeight
    ) {
        drawPath(
            path = medianPath,
            color = strokeColor.copy(alpha = MEDIAN_STROKE_ALPHA),
            style = medianStroke
        )
    }
}

/**
 * Draws the vertical interactive scrub hairline and active value dots for Max (MMP) and optional
 * P50 Median at [scrubDurationSec] using hoisted dash [PathEffect] (`REQ-REV-024.3`).
 */
@Suppress("LongParameterList")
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
        color = cursorColor.copy(alpha = SCRUB_LINE_ALPHA),
        start = Offset(x, plotTop),
        end = Offset(x, plotTop + plotHeight),
        strokeWidth = SCRUB_LINE_WIDTH_DP.dp.toPx(),
        pathEffect = MmpDensityHeatmapRenderer.SCRUB_DASH_EFFECT
    )

    if (medianWatts != null && medianWatts.isFinite() && medianWatts > 0.0) {
        val medY = plotTop + (1f - (medianWatts / yAxisMaxWatts).toFloat().coerceIn(0f, 1f)) * plotHeight
        drawCircle(color = medianDotColor, radius = SCRUB_DOT_OUTER_RADIUS_DP.dp.toPx(), center = Offset(x, medY))
        drawCircle(color = surfaceColor, radius = SCRUB_DOT_INNER_RADIUS_DP.dp.toPx(), center = Offset(x, medY))
    }

    if (maxWatts != null && maxWatts.isFinite() && maxWatts > 0.0) {
        val maxY = plotTop + (1f - (maxWatts / yAxisMaxWatts).toFloat().coerceIn(0f, 1f)) * plotHeight
        drawCircle(
            color = maxDotColor.copy(alpha = SCRUB_MAX_HALO_ALPHA),
            radius = SCRUB_MAX_HALO_RADIUS_DP.dp.toPx(),
            center = Offset(x, maxY)
        )
        drawCircle(color = maxDotColor, radius = SCRUB_DOT_OUTER_RADIUS_DP.dp.toPx(), center = Offset(x, maxY))
        drawCircle(color = surfaceColor, radius = SCRUB_DOT_INNER_RADIUS_DP.dp.toPx(), center = Offset(x, maxY))
    }
}
