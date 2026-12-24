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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.settings.TelemetryGraphColorPreferences
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.tracking.TrackingSparklineResolver
import com.atrainingtracker.trainingtracker.ui.theme.TelemetryGraphColor

/**
 * Resolves the minimum sparkline container height dynamically based on tile [ViewSize] and display mode
 * (REQ-TRK-059.5, REQ-UI-2788.1, ATT-1294, ATT-6695, ATT-8995).
 *
 * Value+Graph (`isGraphOnly = false`) reserves enough total height for the compact `12.sp` X-axis
 * label row plus `2 * 3.dp` canvas padding so `ViewSize.NORMAL` guarantees `>= 28–34.dp` net curve
 * drawing amplitude, while Graph-only (`isGraphOnly = true`) remains strictly monotonically taller.
 */
fun resolveSparklineHeight(viewSize: ViewSize, isGraphOnly: Boolean = false): Dp =
    if (isGraphOnly) {
        when {
            viewSize <= ViewSize.SMALL -> 48.dp
            viewSize == ViewSize.NORMAL -> 56.dp
            viewSize == ViewSize.LARGE -> 68.dp
            else -> 84.dp
        }
    } else {
        when {
            viewSize <= ViewSize.SMALL -> 46.dp
            viewSize == ViewSize.NORMAL -> 52.dp
            viewSize == ViewSize.LARGE -> 60.dp
            else -> 68.dp
        }
    }

/**
 * Formats a relative temporal elapsed offset in seconds into glanceable compact sparkline X-axis notation (REQ-TRK-059.9, ATT-6695).
 *
 * <p>Formats sub-hour durations ($T &lt; 3600\text{ s}$) as `"-M:SS"` and multi-hour durations
 * ($T \ge 3600\text{ s}$) as `"-H:MM:SS"`.</p>
 */
fun formatSparklineTimeOffset(seconds: Int): String {
    val sec = seconds.coerceAtLeast(0)
    return if (sec < 3600) {
        val minutes = sec / 60
        val remainingSec = sec % 60
        "-$minutes:${remainingSec.toString().padStart(2, '0')}"
    } else {
        val hours = sec / 3600
        val rem = sec % 3600
        val minutes = rem / 60
        val remainingSec = rem % 60
        "-$hours:${minutes.toString().padStart(2, '0')}:${remainingSec.toString().padStart(2, '0')}"
    }
}

/**
 * Synthetic representative telemetry sample sequence used for layout preview when
 * a sensor is inactive or disconnected in configuration mode (REQ-TRK-059.11, ATT-7314).
 *
 * <p>Represents a realistic 24-point cardiovascular/power progression with subtle fluctuations,
 * providing the athlete with an immediate, glanceable visualization of sparkline trend rendering.</p>
 */
val DEFAULT_PREVIEW_SPARKLINE_SAMPLES: List<Float> = listOf(
    130f, 132f, 135f, 133f, 137f, 142f, 140f, 145f,
    148f, 146f, 151f, 155f, 153f, 158f, 162f, 160f,
    165f, 168f, 166f, 171f, 169f, 167f, 164f, 166f
)

/**
 * Resolves whether the sparkline curve should be rendered in subtle placeholder mode (REQ-TRK-059.11, ATT-7522).
 *
 * <p>A placeholder curve is displayed when the sensor is inactive / awaiting initial telemetry
 * in live tracking mode ([ScreenMode.TRACKING]). Configuration and preview modes display the standard
 * preview curve with full contrast.</p>
 */
fun resolveSparklineIsPlaceholder(hasLiveSamples: Boolean, screenMode: ScreenMode): Boolean =
    !hasLiveSamples && screenMode == ScreenMode.TRACKING

/**
 * Resolves effective sparkline sample data, falling back to representative preview samples when no live samples exist (REQ-TRK-059.11, ATT-7314, ATT-7522).
 */
fun resolveSparklineEffectiveSamples(liveSamples: List<Float>): List<Float> =
    if (liveSamples.isNotEmpty()) liveSamples else DEFAULT_PREVIEW_SPARKLINE_SAMPLES

/**
 * Resolves effective elapsed span in seconds, falling back to configured horizon duration when no live samples exist (REQ-TRK-059.11, ATT-7314, ATT-7522).
 */
fun resolveSparklineEffectiveSpanSeconds(liveSamples: List<Float>, liveSpanSeconds: Int, graphHorizonSeconds: Int): Int =
    if (liveSamples.isNotEmpty()) liveSpanSeconds else (if (graphHorizonSeconds > 0) graphHorizonSeconds else 300)

/**
 * Resolves the effective Y-axis `[minVal, maxVal]` range for [SensorSparklineView] (REQ-TRK-082.2, ATT-9726).
 *
 * When both [yAxisMin] and [yAxisMax] are finite and satisfy `yAxisMax > yAxisMin` (e.g., `[0f, totalWPrimeKj]`
 * for `SensorType.W_PRIME_BAL`), returns the explicit fixed bounds so curve height reflects absolute tank level.
 * Otherwise auto-scales to the finite `[min, max]` of [samples], returning `null` if no finite samples exist.
 */
fun resolveSparklineYAxisBounds(
    samples: List<Float>,
    yAxisMin: Float? = null,
    yAxisMax: Float? = null
): Pair<Float, Float>? {
    if (samples.none { it.isFinite() }) {
        return null
    }
    if (yAxisMin != null && yAxisMax != null &&
        yAxisMin.isFinite() && yAxisMax.isFinite() &&
        yAxisMax > yAxisMin
    ) {
        return yAxisMin to yAxisMax
    }
    var minVal = Float.MAX_VALUE
    var maxVal = -Float.MAX_VALUE
    for (v in samples) {
        if (v.isFinite()) {
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
        }
    }
    return minVal to maxVal
}

/**
 * Calculates the canvas Y coordinate for [value] spanning `[minVal, maxVal]` within
 * `[verticalPaddingPx, height - verticalPaddingPx]` (REQ-TRK-082.2, ATT-8436).
 *
 * - When [invertYAxis] is `false` (standard Cartesian metrics like HR and Power):
 *   `maxVal` maps to `verticalPaddingPx` (top) and `minVal` maps to `height - verticalPaddingPx` (bottom).
 * - When [invertYAxis] is `true` (inverted strain metrics like HRV DFA alpha 1):
 *   `minVal` (anaerobic, high strain) maps to `verticalPaddingPx` (top) and `maxVal` (aerobic, low strain)
 *   maps to `height - verticalPaddingPx` (bottom).
 */
fun computeSparklineY(
    value: Float,
    minVal: Float,
    maxVal: Float,
    height: Float,
    verticalPaddingPx: Float,
    invertYAxis: Boolean = false
): Float {
    if (!value.isFinite() || !minVal.isFinite() || !maxVal.isFinite()) {
        return height / 2f
    }
    val usableHeight = (height - 2f * verticalPaddingPx).coerceAtLeast(1f)
    val range = maxVal - minVal
    if (range <= 0f || !range.isFinite()) {
        return height / 2f
    }
    val fraction = ((value - minVal) / range).coerceIn(0f, 1f)
    return if (invertYAxis) {
        verticalPaddingPx + fraction * usableHeight
    } else {
        height - verticalPaddingPx - fraction * usableHeight
    }
}

/**
 * Lightweight, hardware-accelerated Canvas sparkline composable rendering temporal telemetry trends
 * and glanceable X-axis labels with zero recomposition churn or snapshot state mutations (REQ-TRK-059.5, REQ-TRK-059.9, REQ-TRK-059.11, Rule 66).
 *
 * @param samples Time-series numeric telemetry values ordered chronologically.
 * @param modifier Composable layout modifier.
 * @param spanSeconds Cumulative elapsed time span represented by the sparkline buffer in seconds.
 * @param lineColor Stroke color for the sparkline trend polyline and terminal point when solid rendering is used.
 * @param fillGradient Whether to render a subtle vertical gradient fill below the polyline.
 * @param isPlaceholder Whether to render the sparkline in subtle standby/placeholder mode with dashed curve, dimmed opacity, and suppressed terminal dot.
 * @param zoneThresholds Optional zone threshold specification for multi-color Dynamic Zone gradient rendering (REQ-TRK-082.2).
 * @param invertYAxis Whether to invert the vertical Y-axis so lower values render near the top and higher values near the bottom (REQ-TRK-082.2, ATT-8436).
 * @param yAxisMin Optional explicit fixed lower Y-axis bound (e.g., `0f` for `SensorType.W_PRIME_BAL`); ignored unless paired with a valid [yAxisMax] (`yAxisMax > yAxisMin`).
 * @param yAxisMax Optional explicit fixed upper Y-axis bound (e.g., `totalWPrimeKj` for `SensorType.W_PRIME_BAL`); ignored unless paired with a valid [yAxisMin] (`yAxisMax > yAxisMin`).
 */
@Composable
fun SensorSparklineView(
    samples: List<Float>,
    modifier: Modifier = Modifier,
    spanSeconds: Int = 0,
    lineColor: Color = MaterialTheme.colorScheme.primary,
    fillGradient: Boolean = true,
    isPlaceholder: Boolean = false,
    zoneThresholds: SparklineZoneThresholds? = null,
    invertYAxis: Boolean = false,
    yAxisMin: Float? = null,
    yAxisMax: Float? = null
) {
    if (samples.isEmpty()) {
        return
    }

    val effectiveInvertY = invertYAxis || (zoneThresholds?.invertedPolarity == true)
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val density = LocalDensity.current
    val fallbackLineColor = resolveSparklineZoneContrastColor(lineColor, colorScheme)
    val resolvedStyling = remember(samples, isPlaceholder, zoneThresholds, colorScheme, fallbackLineColor, yAxisMin, yAxisMax) {
        resolveSparklineDynamicStyling(
            samples = samples,
            isPlaceholder = isPlaceholder,
            zoneThresholds = zoneThresholds,
            colorScheme = colorScheme,
            fallbackLineColor = fallbackLineColor,
            yAxisMin = yAxisMin,
            yAxisMax = yAxisMax
        )
    }
    val strokePath = remember { Path() }
    val fillPath = remember { Path() }
    val cachedStroke = remember(isPlaceholder, density) {
        with(density) {
            val strokeWidthPx = 1.75.dp.toPx()
            if (isPlaceholder) {
                Stroke(
                    width = strokeWidthPx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                )
            } else {
                Stroke(
                    width = strokeWidthPx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            }
        }
    }
    val axisLabelStyle = remember(typography) {
        typography.labelSmall.copy(
            fontSize = 10.sp,
            lineHeight = 12.sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false)
        )
    }

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("sensor_sparkline_canvas")
        ) {
            if (size.width <= 0f || size.height <= 0f) {
                return@Canvas
            }

            val verticalPaddingPx = 3.dp.toPx()
            val bounds = resolveSparklineYAxisBounds(samples, yAxisMin, yAxisMax) ?: return@Canvas
            val hasExplicitBounds = yAxisMin != null && yAxisMax != null &&
                yAxisMin.isFinite() && yAxisMax.isFinite() &&
                yAxisMax > yAxisMin

            if (samples.size == 1) {
                // Single point: plot at fixed Y bound when explicit bounds are set, else centered (suppressed for placeholder curves)
                if (!isPlaceholder) {
                    val dotY = if (hasExplicitBounds) {
                        computeSparklineY(
                            value = samples[0],
                            minVal = bounds.first,
                            maxVal = bounds.second,
                            height = size.height,
                            verticalPaddingPx = verticalPaddingPx,
                            invertYAxis = effectiveInvertY
                        )
                    } else {
                        size.height / 2f
                    }
                    drawCircle(
                        color = resolvedStyling.terminalDotColor,
                        radius = 2.5.dp.toPx(),
                        center = Offset(size.width / 2f, dotY)
                    )
                }
                return@Canvas
            }

            val minVal = bounds.first
            val maxVal = bounds.second
            val stepX = size.width / (samples.size - 1).toFloat()

            strokePath.rewind()
            val shouldDrawFill = fillGradient && !isPlaceholder
            if (shouldDrawFill) {
                fillPath.rewind()
            }

            val firstY = computeSparklineY(
                value = samples[0],
                minVal = minVal,
                maxVal = maxVal,
                height = size.height,
                verticalPaddingPx = verticalPaddingPx,
                invertYAxis = effectiveInvertY
            )

            strokePath.moveTo(0f, firstY)
            if (shouldDrawFill) {
                fillPath.moveTo(0f, size.height)
                fillPath.lineTo(0f, firstY)
            }

            var lastX = 0f
            var lastY = firstY

            for (i in 1 until samples.size) {
                val currentX = i * stepX
                val currentY = computeSparklineY(
                    value = samples[i],
                    minVal = minVal,
                    maxVal = maxVal,
                    height = size.height,
                    verticalPaddingPx = verticalPaddingPx,
                    invertYAxis = effectiveInvertY
                )
                strokePath.lineTo(currentX, currentY)
                if (shouldDrawFill) {
                    fillPath.lineTo(currentX, currentY)
                }
                lastX = currentX
                lastY = currentY
            }

            val gradientStops = resolvedStyling.gradientStops
            val gradientEndY = (size.height - verticalPaddingPx).coerceAtLeast(verticalPaddingPx + 1f)

            // Draw gradient fill below polyline
            if (shouldDrawFill) {
                fillPath.lineTo(size.width, size.height)
                fillPath.close()
                val fillBrush = if (gradientStops != null) {
                    val fillStops = Array(gradientStops.size) { idx ->
                        val (stop, color) = gradientStops[idx]
                        val alpha = (0.28f - 0.18f * stop).coerceIn(0.08f, 0.28f)
                        stop to color.copy(alpha = alpha)
                    }
                    Brush.verticalGradient(
                        colorStops = fillStops,
                        startY = verticalPaddingPx,
                        endY = gradientEndY
                    )
                } else {
                    Brush.verticalGradient(
                        colors = listOf(
                            resolvedStyling.solidColor.copy(alpha = 0.28f),
                            resolvedStyling.solidColor.copy(alpha = 0.02f)
                        ),
                        startY = 0f,
                        endY = size.height
                    )
                }
                drawPath(path = fillPath, brush = fillBrush)
            }

            // Draw trend stroke polyline
            if (!isPlaceholder && gradientStops != null) {
                drawPath(
                    path = strokePath,
                    brush = Brush.verticalGradient(
                        colorStops = gradientStops.toTypedArray(),
                        startY = verticalPaddingPx,
                        endY = gradientEndY
                    ),
                    style = cachedStroke
                )
            } else {
                val strokeColor = if (isPlaceholder) {
                    resolvedStyling.solidColor.copy(alpha = 0.35f)
                } else {
                    resolvedStyling.solidColor
                }
                drawPath(
                    path = strokePath,
                    color = strokeColor,
                    style = cachedStroke
                )
            }

            // Draw terminal dot at current (latest) reading (suppressed for placeholder curves)
            if (!isPlaceholder) {
                drawCircle(
                    color = resolvedStyling.terminalDotColor,
                    radius = 2.75.dp.toPx(),
                    center = Offset(lastX, lastY)
                )
            }
        }

        if (samples.size > 1) {
            val labelColor = if (isPlaceholder) {
                colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            } else {
                colorScheme.onSurfaceVariant
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatSparklineTimeOffset(spanSeconds),
                    style = axisLabelStyle,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = formatSparklineTimeOffset(spanSeconds / 2),
                    style = axisLabelStyle,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = stringResource(R.string.sparkline_axis_now),
                    style = axisLabelStyle,
                    color = labelColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Resolves the sparkline stroke color for a cockpit sensor field (REQ-TRK-081.2, REQ-TRK-082.1, ATT-7760, ATT-7761).
 *
 * Completely decoupled from text zone coloring (`showTextColor`):
 * - "DYNAMIC_ZONE": active physiological zone color (with dark-surface [TTColor.Zone7] contrast substitution), falling back to primary.
 * - "THEME_DEFAULT": [ColorScheme.primary].
 * - "GLOBAL_DEFAULT": global preference store for the sensor type, falling back to [ColorScheme.primary] when `sensorType == null`.
 * - Explicit 8-color palette token: [TelemetryGraphColor.valueOf(token).resolveColor(colorScheme, isDark)].
 */
fun resolveSparklineLineColor(
    graphColor: String?,
    zoneColor: Color,
    sensorType: SensorType?,
    colorScheme: ColorScheme,
    context: Context? = null
): Color {
    val token = graphColor ?: "GLOBAL_DEFAULT"
    return when (token) {
        "DYNAMIC_ZONE" -> {
            if (zoneColor != Color.Transparent) {
                resolveSparklineZoneContrastColor(zoneColor, colorScheme)
            } else {
                colorScheme.primary
            }
        }
        "THEME_DEFAULT" -> colorScheme.primary
        "GLOBAL_DEFAULT" -> {
            if (sensorType != null) {
                val isDark = TelemetryGraphColor.isDarkSurface(colorScheme)
                if (context != null) {
                    val prefColor = TelemetryGraphColorPreferences.getGraphColor(context, sensorType)
                    prefColor.resolveColor(colorScheme, isDark)
                } else {
                    val defaultColor = TelemetryGraphColorPreferences.getDefaultColor(sensorType)
                    defaultColor.resolveColor(colorScheme, isDark)
                }
            } else {
                colorScheme.primary
            }
        }
        else -> {
            try {
                val isDark = TelemetryGraphColor.isDarkSurface(colorScheme)
                TelemetryGraphColor.valueOf(token).resolveColor(colorScheme, isDark)
            } catch (ignored: IllegalArgumentException) {
                colorScheme.primary
            }
        }
    }
}

private const val GRADIENT_STOP_TRANSITION_EPSILON = 0.002f

internal data class SparklineDynamicStyling(
    val gradientStops: List<Pair<Float, Color>>?,
    val solidColor: Color,
    val terminalDotColor: Color
)

/**
 * Resolves the canonical sparkline zone stroke color for [color] on [colorScheme]
 * (`REQ-TRK-082.3`, `ATT-7761`, `ATT-10831`):
 * - Canonical [TTColor.Zone1]..[TTColor.Zone6] are returned verbatim across Light, Dark, and AMOLED.
 * - Strictly for [TTColor.Zone7] (`#000000`) on Dark/AMOLED surfaces, substitutes [ColorScheme.onSurface]
 *   so Zone 7 segments and terminal dots remain legible on black.
 */
fun resolveSparklineZoneContrastColor(
    color: Color,
    colorScheme: ColorScheme
): Color = if (color == TTColor.Zone7 && TelemetryGraphColor.isDarkSurface(colorScheme)) {
    colorScheme.onSurface
} else {
    color
}

/**
 * Resolves the zone [Color] for a single telemetry [value] given [thresholds] and [colorScheme]
 * (REQ-TRK-082.2, REQ-TRK-082.3, ATT-7761, ATT-9726).
 */
fun resolveSparklineZoneColorForValue(
    value: Float,
    thresholds: SparklineZoneThresholds,
    colorScheme: ColorScheme
): Color? {
    if (!value.isFinite() || thresholds.zoneColors.isEmpty() || thresholds.zoneColors.size != thresholds.cutoffs.size + 1) {
        return null
    }
    val index = if (thresholds.invertedPolarity && thresholds.cutoffs.size == 2) {
        val t2 = thresholds.cutoffs[0]
        val t1 = thresholds.cutoffs[1]
        when {
            value < t2 -> 0
            value <= t1 -> 1
            else -> 2
        }
    } else {
        var idx = thresholds.cutoffs.size
        for (i in thresholds.cutoffs.indices) {
            val belowCutoff = if (thresholds.exclusiveUpperCutoffs) {
                value < thresholds.cutoffs[i]
            } else {
                value <= thresholds.cutoffs[i]
            }
            if (belowCutoff) {
                idx = i
                break
            }
        }
        idx
    }
    return if (thresholds.useRunningFormThemePalette) {
        TTColor.runningFormBandColor(index + 1, isDarkTheme = TelemetryGraphColor.isDarkSurface(colorScheme))
    } else {
        resolveSparklineZoneContrastColor(
            color = thresholds.zoneColors[index],
            colorScheme = colorScheme
        )
    }
}

private fun resolveSparklineBandColor(
    thresholds: SparklineZoneThresholds,
    zoneIndex: Int,
    colorScheme: ColorScheme,
    isDark: Boolean
): Color = if (thresholds.useRunningFormThemePalette) {
    TTColor.runningFormBandColor(zoneIndex + 1, isDarkTheme = isDark)
} else {
    resolveSparklineZoneContrastColor(
        color = thresholds.zoneColors[zoneIndex],
        colorScheme = colorScheme
    )
}

private fun isValidDynamicZoneGradientInput(
    minVal: Float,
    maxVal: Float,
    thresholds: SparklineZoneThresholds
): Boolean {
    val range = maxVal.toDouble() - minVal.toDouble()
    return minVal.isFinite() &&
        maxVal.isFinite() &&
        maxVal > minVal &&
        range.isFinite() &&
        range > 0.0 &&
        thresholds.zoneColors.isNotEmpty() &&
        thresholds.zoneColors.size == thresholds.cutoffs.size + 1 &&
        thresholds.cutoffs.all { it.isFinite() } &&
        (1 until thresholds.cutoffs.size).none { thresholds.cutoffs[it] < thresholds.cutoffs[it - 1] }
}

/**
 * Maps [thresholds] onto monotonically non-decreasing `[0f, 1f]` `Brush.verticalGradient` color
 * stops spanning `[minVal, maxVal]` where `0f` aligns to `maxVal` (top) and `1f` aligns to
 * `minVal` (bottom) — or inverted (`minVal` top, `maxVal` bottom) when
 * [SparklineZoneThresholds.invertedPolarity] is `true` (`REQ-TRK-082.2`, `REQ-TRK-082.2.11`,
 * `REQ-TRK-082.3`, `ATT-7761`, `ATT-10891`).
 *
 * When `minVal` or `maxVal` lands exactly on a cutoff whose endpoint color differs from the
 * immediately adjacent open interior `(minVal, maxVal)` (standard inclusive-upper `minVal == cutoff`,
 * `exclusiveUpperCutoffs` `maxVal == cutoff`, or `invertedPolarity` `minVal == t1` / `maxVal == t2`),
 * emits a sharp [GRADIENT_STOP_TRANSITION_EPSILON] edge transition stop so the interior stays solid
 * without full-height cross-zone smear or sudden color snaps.
 *
 * Returns `null` when `[minVal, maxVal]` has zero/invalid/overflowing span or [thresholds] is malformed.
 */
fun buildDynamicZoneVerticalGradientStops(
    minVal: Float,
    maxVal: Float,
    thresholds: SparklineZoneThresholds,
    colorScheme: ColorScheme
): List<Pair<Float, Color>>? {
    if (!isValidDynamicZoneGradientInput(minVal, maxVal, thresholds)) return null

    val topVal = if (thresholds.invertedPolarity) minVal else maxVal
    val bottomVal = if (thresholds.invertedPolarity) maxVal else minVal
    val topColor = resolveSparklineZoneColorForValue(topVal, thresholds, colorScheme) ?: return null
    val bottomColor = resolveSparklineZoneColorForValue(bottomVal, thresholds, colorScheme) ?: return null
    val isDark = TelemetryGraphColor.isDarkSurface(colorScheme)
    val range = maxVal.toDouble() - minVal.toDouble()

    val topInteriorIdx = if (thresholds.invertedPolarity) {
        thresholds.cutoffs.count { it <= minVal }
    } else {
        thresholds.cutoffs.count { it < maxVal }
    }
    val bottomInteriorIdx = if (thresholds.invertedPolarity) {
        thresholds.cutoffs.count { it < maxVal }
    } else {
        thresholds.cutoffs.count { it <= minVal }
    }
    val topInteriorColor = resolveSparklineBandColor(thresholds, topInteriorIdx, colorScheme, isDark)
    val bottomInteriorColor = resolveSparklineBandColor(thresholds, bottomInteriorIdx, colorScheme, isDark)

    val stops = mutableListOf(0f to topColor)
    var lastStop = 0f

    if (topColor != topInteriorColor) {
        val topEdgeStop = GRADIENT_STOP_TRANSITION_EPSILON.coerceIn(0f, 1f)
        stops.add(topEdgeStop to topInteriorColor)
        lastStop = topEdgeStop
    }

    val interiorCutoffs = thresholds.cutoffs
        .filter { it > minVal && it < maxVal }
        .distinct()
        .let { if (thresholds.invertedPolarity) it else it.asReversed() }

    for (cutoff in interiorCutoffs) {
        val fraction = if (thresholds.invertedPolarity) {
            ((cutoff.toDouble() - minVal.toDouble()) / range).toFloat().coerceIn(0f, 1f)
        } else {
            ((maxVal.toDouble() - cutoff.toDouble()) / range).toFloat().coerceIn(0f, 1f)
        }
        val belowIdx = thresholds.cutoffs.count { it < cutoff }
        val aboveIdx = thresholds.cutoffs.count { it <= cutoff }
        val upperIdx = if (thresholds.invertedPolarity) belowIdx else aboveIdx
        val lowerIdx = if (thresholds.invertedPolarity) aboveIdx else belowIdx
        val upperStop = (fraction - GRADIENT_STOP_TRANSITION_EPSILON).coerceIn(lastStop, 1f)
        val lowerStop = (fraction + GRADIENT_STOP_TRANSITION_EPSILON).coerceIn(upperStop, 1f)
        stops.add(upperStop to resolveSparklineBandColor(thresholds, upperIdx, colorScheme, isDark))
        stops.add(lowerStop to resolveSparklineBandColor(thresholds, lowerIdx, colorScheme, isDark))
        lastStop = lowerStop
    }

    if (bottomInteriorColor != bottomColor) {
        val bottomEdgeStop = (1f - GRADIENT_STOP_TRANSITION_EPSILON).coerceIn(lastStop, 1f)
        stops.add(bottomEdgeStop to bottomInteriorColor)
    }
    stops.add(1f to bottomColor)
    return stops
}

internal fun resolveSparklineDynamicStyling(
    samples: List<Float>,
    isPlaceholder: Boolean,
    zoneThresholds: SparklineZoneThresholds?,
    colorScheme: ColorScheme,
    fallbackLineColor: Color,
    yAxisMin: Float? = null,
    yAxisMax: Float? = null
): SparklineDynamicStyling {
    if (isPlaceholder || zoneThresholds == null || samples.isEmpty()) {
        return SparklineDynamicStyling(
            gradientStops = null,
            solidColor = fallbackLineColor,
            terminalDotColor = fallbackLineColor
        )
    }

    if (samples.size == 1) {
        val singleColor = resolveSparklineZoneColorForValue(samples[0], zoneThresholds, colorScheme)
            ?: fallbackLineColor
        return SparklineDynamicStyling(
            gradientStops = null,
            solidColor = singleColor,
            terminalDotColor = singleColor
        )
    }

    val bounds = resolveSparklineYAxisBounds(samples, yAxisMin, yAxisMax)
    val terminalColor = resolveSparklineZoneColorForValue(samples.last(), zoneThresholds, colorScheme)
        ?: fallbackLineColor

    if (bounds == null || !bounds.first.isFinite() || !bounds.second.isFinite() || bounds.second <= bounds.first) {
        return SparklineDynamicStyling(
            gradientStops = null,
            solidColor = terminalColor,
            terminalDotColor = terminalColor
        )
    }

    val stops = buildDynamicZoneVerticalGradientStops(bounds.first, bounds.second, zoneThresholds, colorScheme)
    return SparklineDynamicStyling(
        gradientStops = stops,
        solidColor = terminalColor,
        terminalDotColor = terminalColor
    )
}

/**
 * Provides representative preview [SparklineZoneThresholds] scaled to [DEFAULT_PREVIEW_SPARKLINE_SAMPLES]
 * (`130..171`) when `"DYNAMIC_ZONE"` is selected in [EditSensorFieldDialog] (REQ-TRK-082.2, ATT-7761, ATT-9726).
 */
fun resolvePreviewSparklineZoneThresholds(
    sensorType: SensorType?,
    graphColor: String?
): SparklineZoneThresholds? {
    if (graphColor != "DYNAMIC_ZONE" || sensorType == null || !TrackingSparklineResolver.isDynamicZoneSupported(sensorType)) {
        return null
    }
    return when (sensorType) {
        SensorType.HR -> SparklineZoneThresholds(
            cutoffs = listOf(132f, 145f, 158f, 171f),
            zoneColors = listOf(TTColor.Zone1, TTColor.Zone2, TTColor.Zone3, TTColor.Zone4, TTColor.Zone5)
        )
        SensorType.POWER,
        SensorType.NORMALIZED_POWER,
        SensorType.POWER_5S,
        SensorType.POWER_1M,
        SensorType.POWER_5M,
        SensorType.POWER_20M,
        SensorType.POWER_PEAK_5S,
        SensorType.POWER_PEAK_1M,
        SensorType.POWER_PEAK_5M,
        SensorType.POWER_PEAK_20M -> SparklineZoneThresholds(
            cutoffs = listOf(135f, 142f, 148f, 154f, 160f, 166f),
            zoneColors = listOf(
                TTColor.Zone1,
                TTColor.Zone2,
                TTColor.Zone3,
                TTColor.Zone4,
                TTColor.Zone5,
                TTColor.Zone6,
                TTColor.Zone7
            )
        )
        SensorType.HRV_DFA_A1 -> SparklineZoneThresholds(
            cutoffs = listOf(143f, 158f),
            zoneColors = listOf(TTColor.Zone4, TTColor.Zone3, TTColor.Zone2),
            invertedPolarity = true
        )
        SensorType.W_PRIME_BAL -> SparklineZoneThresholds(
            // 10% / 25% / 50% / 80% scaled across DEFAULT_PREVIEW_SPARKLINE_SAMPLES (130..171, span 41)
            cutoffs = listOf(134.1f, 140.25f, 150.5f, 162.8f),
            zoneColors = listOf(
                TTColor.Zone5,
                TTColor.Zone4,
                TTColor.Zone3,
                TTColor.Zone2,
                TTColor.Zone1
            ),
            invertedPolarity = false,
            exclusiveUpperCutoffs = true
        )
        SensorType.VERTICAL_OSCILLATION,
        SensorType.GROUND_CONTACT_TIME,
        SensorType.VERTICAL_RATIO -> SparklineZoneThresholds(
            cutoffs = PREVIEW_RUNNING_FORM_SPARKLINE_CUTOFFS,
            zoneColors = RunningDynamicsFormGaugeMath.FORM_SEGMENT_COLORS_LIGHT,
            exclusiveUpperCutoffs = true,
            useRunningFormThemePalette = true
        )
        else -> null
    }
}

private val PREVIEW_RUNNING_FORM_SPARKLINE_CUTOFFS: List<Float> = listOf(138f, 146f, 154f, 162f)

