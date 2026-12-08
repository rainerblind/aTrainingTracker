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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.sensor.formater.PaceFormatter
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.tracking.HrvZoneIndicator
import com.google.android.gms.maps.model.LatLng
import java.util.Locale

/**
 * Intensity mode for the DFA alpha 1 scatter plot (REQ-PER-035.4).
 */
enum class HrvScatterIntensityMode {
    HEART_RATE,
    POWER,
    PACE
}

/**
 * Horizontal X-axis bounds for [HrvAlpha1ScatterChart] in native increasing-workload units
 * (`bpm` for Heart Rate, `W` for Power, `m/s` for Pace) (REQ-PER-035.4).
 */
data class HrvScatterAxisDomain(
    val minIntensity: Double,
    val maxIntensity: Double
)

/**
 * Represents a single artifact-free telemetry sample plotted on the scatter canvas.
 */
data class HrvScatterPoint(
    val intensity: Double,
    val alpha1: Double,
    val timeSec: Long
)

/**
 * Ordinary Least Squares linear regression result for alpha1 vs. intensity (REQ-PER-035.4).
 * Model: alpha1 = slope * intensity + intercept
 */
data class HrvScatterRegression(
    val slope: Double,
    val intercept: Double,
    val rSquared: Double,
    val intensityAt075: Double?,
    val intensityAt050: Double?,
    val intensityAtT1: Double? = intensityAt075,
    val intensityAtT2: Double? = intensityAt050
)

/**
 * Mathematical calculations and point filtering for DFA alpha 1 scatter analysis.
 */
object HrvScatterMath {

    const val MIN_ALPHA1 = 0.35
    const val MAX_ALPHA1 = 1.15
    const val MAX_ARTIFACT_RATE = 5.0
    const val MIN_PACE_SPEED_MPS = 0.55
    const val RUNNING_PACE_AXIS_FLOOR_MPS = 1.0
    const val MAX_PLAUSIBLE_PACE_SPEED_MPS = 8.0
    const val MIN_VALID_R_SQUARED = 0.10
    const val HR_AXIS_PADDING = 5.0
    const val HR_MIN_AXIS_SPAN = 15.0
    const val POWER_AXIS_PADDING = 10.0
    const val POWER_MIN_AXIS_SPAN = 25.0
    const val PACE_SPEED_AXIS_PADDING = 0.25
    const val PACE_SPEED_MIN_AXIS_SPAN = 0.80

    private const val VARIANCE_EPSILON = 1e-6
    private const val DEFAULT_HR_MIN = 100.0
    private const val DEFAULT_HR_MAX = 180.0
    private const val DEFAULT_POWER_MIN = 100.0
    private const val DEFAULT_POWER_MAX = 300.0
    private const val DEFAULT_PACE_MIN = 1.5
    private const val DEFAULT_PACE_MAX = 3.5
    private const val SPAN_MARGIN_ABOVE = 0.10
    private const val SPAN_MARGIN_T1_BELOW = 0.10
    private const val SPAN_MARGIN_T2_BELOW = 0.05
    private const val EXTRAPOLATION_SPAN_FACTOR = 0.25
    private const val MIN_PLAUSIBLE_HR_POWER = 30.0
    private const val MAX_PLAUSIBLE_HR_POWER = 600.0

    /**
     * Returns the ordered list of telemetry intensity modalities available for the workout.
     */
    fun availableModes(hasHr: Boolean, hasPower: Boolean, hasPace: Boolean): List<HrvScatterIntensityMode> =
        listOfNotNull(
            if (hasHr) HrvScatterIntensityMode.HEART_RATE else null,
            if (hasPower) HrvScatterIntensityMode.POWER else null,
            if (hasPace) HrvScatterIntensityMode.PACE else null
        )

    /**
     * Unified default modality selection shared by [HrvAlpha1ScatterCard] and
     * [HrvThresholdSummaryCard] (REQ-PER-035.4 / REQ-PER-036.5).
     */
    fun defaultIntensityMode(hasHr: Boolean, hasPower: Boolean, hasPace: Boolean): HrvScatterIntensityMode =
        when {
            hasHr -> HrvScatterIntensityMode.HEART_RATE
            hasPower -> HrvScatterIntensityMode.POWER
            hasPace -> HrvScatterIntensityMode.PACE
            else -> HrvScatterIntensityMode.HEART_RATE
        }

    /**
     * Filters track points strictly within valid physiological transition bounds
     * (alpha1 in [0.35, 1.15], artifact rate <= 5.0%, non-null finite intensity)
     * and decimates samples to 5s steps when chronological timestamps are present.
     *
     * In [HrvScatterIntensityMode.PACE] mode, intensity is horizontal running speed (`speedMps`, m/s)
     * so slower pace maps to the left and faster pace maps to the right (matching HR & Power).
     */
    fun filterScatterPoints(
        points: List<PathPoint>,
        mode: HrvScatterIntensityMode
    ): List<HrvScatterPoint> {
        val hasTimestamps = points.size >= 2 && points.any { it.timeSec > 0L }
        var lastTimeSec: Long? = null
        val result = mutableListOf<HrvScatterPoint>()

        for (pt in points) {
            val a1 = pt.hrvDfaA1 ?: continue
            if (!a1.isFinite() || a1 < MIN_ALPHA1 || a1 > MAX_ALPHA1) continue
            val artifact = pt.hrvArtifactRate
            if (artifact != null && (!artifact.isFinite() || artifact > MAX_ARTIFACT_RATE)) continue

            val intensity = when (mode) {
                HrvScatterIntensityMode.HEART_RATE -> pt.hr?.takeIf { it > 0 }?.toDouble()
                HrvScatterIntensityMode.POWER -> pt.power?.takeIf { it > 0 }?.toDouble()
                HrvScatterIntensityMode.PACE -> pt.speedMps?.takeIf { it.isFinite() && it >= MIN_PACE_SPEED_MPS }
            } ?: continue

            if (hasTimestamps) {
                if (lastTimeSec != null && pt.timeSec - lastTimeSec < 5L && pt.timeSec >= lastTimeSec) {
                    continue
                }
                lastTimeSec = pt.timeSec
            }

            result.add(HrvScatterPoint(intensity = intensity, alpha1 = a1, timeSec = pt.timeSec))
        }
        return result
    }

    /**
     * Calculates modality-specific X-axis domain bounds with unit-appropriate padding and minimum
     * span so scatter points fill the full chart width without extreme `0:00`/`166:39 min/km` bounds.
     */
    fun calculateAxisDomain(
        points: List<HrvScatterPoint>,
        mode: HrvScatterIntensityMode
    ): HrvScatterAxisDomain {
        if (points.isEmpty()) {
            return when (mode) {
                HrvScatterIntensityMode.HEART_RATE -> HrvScatterAxisDomain(DEFAULT_HR_MIN, DEFAULT_HR_MAX)
                HrvScatterIntensityMode.POWER -> HrvScatterAxisDomain(DEFAULT_POWER_MIN, DEFAULT_POWER_MAX)
                HrvScatterIntensityMode.PACE -> HrvScatterAxisDomain(DEFAULT_PACE_MIN, DEFAULT_PACE_MAX)
            }
        }

        val obsMin = points.minOf { it.intensity }
        val obsMax = points.maxOf { it.intensity }

        val padding: Double
        val minSpan: Double
        val floor: Double
        when (mode) {
            HrvScatterIntensityMode.HEART_RATE -> {
                padding = HR_AXIS_PADDING
                minSpan = HR_MIN_AXIS_SPAN
                floor = 0.0
            }
            HrvScatterIntensityMode.POWER -> {
                padding = POWER_AXIS_PADDING
                minSpan = POWER_MIN_AXIS_SPAN
                floor = 0.0
            }
            HrvScatterIntensityMode.PACE -> {
                padding = PACE_SPEED_AXIS_PADDING
                minSpan = PACE_SPEED_MIN_AXIS_SPAN
                floor = minOf(RUNNING_PACE_AXIS_FLOOR_MPS, obsMin).coerceAtLeast(MIN_PACE_SPEED_MPS)
            }
        }

        var minX = (obsMin - padding).coerceAtLeast(floor)
        var maxX = obsMax + padding
        if (maxX - minX < minSpan) {
            val center = (obsMin + obsMax) / 2.0
            minX = (center - minSpan / 2.0).coerceAtLeast(floor)
            maxX = (minX + minSpan).coerceAtLeast(obsMax + padding)
        }
        return HrvScatterAxisDomain(minIntensity = minX, maxIntensity = maxX)
    }

    /**
     * Computes Ordinary Least Squares (OLS) linear regression and physiologically gated threshold
     * crossing estimates consistent with [HrvThresholdEstimator] (`REQ-PER-035.4` / `REQ-PER-036.3`).
     *
     * Threshold crossings are emitted strictly when:
     * 1. Slope is physiologically negative (`slope < -1e-6`) against increasing workload,
     * 2. Fit quality passes the noise floor (`rSquared >= 0.10`),
     * 3. Observed `alpha1` spans the respective threshold (`T1`: `±0.10`; `T2`: `-0.05..+0.10`),
     * 4. Predicted intensity lies within plausible bounded non-extrapolated range with `T1 < T2`.
     */
    fun calculateLinearRegression(
        points: List<HrvScatterPoint>,
        t1: Double = 0.75,
        t2: Double = 0.50,
        mode: HrvScatterIntensityMode = HrvScatterIntensityMode.HEART_RATE
    ): HrvScatterRegression? {
        val ols = computeOlsFit(points, t1, t2) ?: return null

        val hasValidFit = ols.slope < -VARIANCE_EPSILON && ols.rSquared >= MIN_VALID_R_SQUARED
        val minAlpha1 = points.minOf { it.alpha1 }
        val maxAlpha1 = points.maxOf { it.alpha1 }
        val t1SpanOk = maxAlpha1 >= t1 + SPAN_MARGIN_ABOVE && minAlpha1 <= t1 - SPAN_MARGIN_T1_BELOW
        val t2SpanOk = maxAlpha1 >= t2 + SPAN_MARGIN_ABOVE && minAlpha1 <= t2 - SPAN_MARGIN_T2_BELOW

        val obsMinX = points.minOf { it.intensity }
        val obsMaxX = points.maxOf { it.intensity }
        val extraMargin = computeExtrapolationMargin(obsMaxX - obsMinX, mode)

        var intensityT1 = if (hasValidFit && t1SpanOk) {
            resolveGatedThreshold(t1, ols, mode, obsMinX - extraMargin, obsMaxX + extraMargin)
        } else null
        var intensityT2 = if (hasValidFit && t2SpanOk) {
            resolveGatedThreshold(t2, ols, mode, obsMinX - extraMargin, obsMaxX + extraMargin)
        } else null

        if (intensityT1 != null && intensityT2 != null && intensityT1 >= intensityT2) {
            intensityT1 = null
            intensityT2 = null
        }

        return HrvScatterRegression(
            slope = ols.slope,
            intercept = ols.intercept,
            rSquared = ols.rSquared,
            intensityAt075 = intensityT1,
            intensityAt050 = intensityT2,
            intensityAtT1 = intensityT1,
            intensityAtT2 = intensityT2
        )
    }

    private data class OlsFit(val slope: Double, val intercept: Double, val rSquared: Double)

    private fun computeOlsFit(points: List<HrvScatterPoint>, t1: Double, t2: Double): OlsFit? {
        if (points.size < 2 || !t1.isFinite() || !t2.isFinite()) return null
        val n = points.size.toDouble()
        val meanX = points.sumOf { it.intensity } / n
        val meanY = points.sumOf { it.alpha1 } / n
        var ssXx = 0.0
        var ssYy = 0.0
        var ssXy = 0.0
        for (p in points) {
            val dx = p.intensity - meanX
            val dy = p.alpha1 - meanY
            ssXx += dx * dx
            ssYy += dy * dy
            ssXy += dx * dy
        }
        return buildOlsFit(meanX, meanY, ssXx, ssYy, ssXy)
    }

    private fun buildOlsFit(
        meanX: Double,
        meanY: Double,
        ssXx: Double,
        ssYy: Double,
        ssXy: Double
    ): OlsFit? {
        if (!isFiniteVariance(meanX, meanY, ssXx, ssYy, ssXy)) return null
        val slope = ssXy / ssXx
        val intercept = meanY - slope * meanX
        val rSquared = if (ssYy > VARIANCE_EPSILON) {
            ((ssXy * ssXy) / (ssXx * ssYy)).takeIf { it.isFinite() }?.coerceIn(0.0, 1.0) ?: 0.0
        } else 0.0
        return if (slope.isFinite() && intercept.isFinite()) OlsFit(slope, intercept, rSquared) else null
    }

    private fun isFiniteVariance(
        meanX: Double,
        meanY: Double,
        ssXx: Double,
        ssYy: Double,
        ssXy: Double
    ): Boolean = meanX.isFinite() && meanY.isFinite() &&
        ssXx.isFinite() && ssXx >= VARIANCE_EPSILON && ssXy.isFinite() && ssYy.isFinite()

    private fun computeExtrapolationMargin(obsSpan: Double, mode: HrvScatterIntensityMode): Double {
        val minPadding = when (mode) {
            HrvScatterIntensityMode.HEART_RATE -> HR_AXIS_PADDING
            HrvScatterIntensityMode.POWER -> POWER_AXIS_PADDING
            HrvScatterIntensityMode.PACE -> PACE_SPEED_AXIS_PADDING
        }
        return (obsSpan.coerceAtLeast(0.0) * EXTRAPOLATION_SPAN_FACTOR).coerceAtLeast(minPadding)
    }

    private fun resolveGatedThreshold(
        target: Double,
        ols: OlsFit,
        mode: HrvScatterIntensityMode,
        minAllowed: Double,
        maxAllowed: Double
    ): Double? {
        val candidate = (target - ols.intercept) / ols.slope
        val plausible = candidate.isFinite() && when (mode) {
            HrvScatterIntensityMode.PACE -> candidate in RUNNING_PACE_AXIS_FLOOR_MPS..MAX_PLAUSIBLE_PACE_SPEED_MPS
            HrvScatterIntensityMode.HEART_RATE, HrvScatterIntensityMode.POWER ->
                candidate in MIN_PLAUSIBLE_HR_POWER..MAX_PLAUSIBLE_HR_POWER
        }
        return candidate.takeIf { plausible && candidate in minAllowed..maxAllowed }
    }
}

private const val GATED_REGRESSION_ALPHA = 0.35f

private fun formatScatterAxisLabel(
    intensity: Double,
    mode: HrvScatterIntensityMode,
    paceFormatter: PaceFormatter
): String = when (mode) {
    HrvScatterIntensityMode.HEART_RATE -> "${intensity.toInt()} bpm"
    HrvScatterIntensityMode.POWER -> "${intensity.toInt()} W"
    HrvScatterIntensityMode.PACE -> paceFormatter.format_with_units(1.0 / intensity)
}

/**
 * Interactive DFA alpha 1 vs. Intensity (Heart Rate / Cycling Power) scatter plot composable
 * conforming to REQ-PER-035.4, Rule 48, and Rule 64.
 */
@Composable
fun HrvAlpha1ScatterChart(
    points: List<PathPoint>,
    intensityMode: HrvScatterIntensityMode = HrvScatterIntensityMode.HEART_RATE,
    t1: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T1,
    t2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2,
    modifier: Modifier = Modifier
) {
    val scatterPoints = remember(points, intensityMode) {
        HrvScatterMath.filterScatterPoints(points, intensityMode)
    }

    val regression = remember(scatterPoints, t1, t2, intensityMode) {
        HrvScatterMath.calculateLinearRegression(scatterPoints, t1.toDouble(), t2.toDouble(), intensityMode)
    }

    val colorScheme = MaterialTheme.colorScheme

    val axisTextPaint = remember(colorScheme) {
        Paint().apply {
            color = colorScheme.onSurfaceVariant.toArgb()
            textSize = 26f
            isAntiAlias = true
        }
    }

    val thresholdLabelPaint = remember(colorScheme) {
        Paint().apply {
            color = colorScheme.onSurfaceVariant.toArgb()
            textSize = 22f
            isAntiAlias = true
        }
    }

    if (scatterPoints.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(180.dp)
                .testTag("hrv_scatter_chart_empty"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.hrv_scatter_no_data),
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val axisDomain = remember(scatterPoints, intensityMode) {
        HrvScatterMath.calculateAxisDomain(scatterPoints, intensityMode)
    }
    val minIntensity = axisDomain.minIntensity
    val maxIntensity = axisDomain.maxIntensity

    val minAlpha1 = 0.30
    val maxAlpha1 = 1.20
    val paceFormatter = remember { PaceFormatter() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(180.dp)
            .testTag("hrv_scatter_chart_canvas")
    ) {
        val startPaddingPx = 50.dp.toPx()
        val endPaddingPx = 25.dp.toPx()
        val topPaddingPx = 12.dp.toPx()
        val bottomPaddingPx = 24.dp.toPx()

        val chartWidthPx = (size.width - startPaddingPx - endPaddingPx).coerceAtLeast(1f)
        val chartHeightPx = (size.height - topPaddingPx - bottomPaddingPx).coerceAtLeast(1f)

        fun intensityToX(intensity: Double): Float {
            val ratio = ((intensity - minIntensity) / (maxIntensity - minIntensity)).coerceIn(0.0, 1.0)
            return (startPaddingPx + ratio * chartWidthPx).toFloat()
        }

        fun alpha1ToY(a1: Double): Float {
            val ratio = ((a1 - minAlpha1) / (maxAlpha1 - minAlpha1)).coerceIn(0.0, 1.0)
            return (topPaddingPx + (1.0 - ratio) * chartHeightPx).toFloat()
        }

        val nativeCanvas = drawContext.canvas.nativeCanvas

        // 1. Draw horizontal threshold lines (t1 and t2)
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
        val yT1 = alpha1ToY(t1.toDouble())
        val yT2 = alpha1ToY(t2.toDouble())

        // Threshold T1 line (Aerobic / T1)
        drawLine(
            color = TTColor.Zone2.copy(alpha = 0.45f),
            start = Offset(startPaddingPx, yT1),
            end = Offset(startPaddingPx + chartWidthPx, yT1),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = dashEffect
        )

        // Threshold T2 line (Anaerobic / T2)
        drawLine(
            color = TTColor.Zone4.copy(alpha = 0.45f),
            start = Offset(startPaddingPx, yT2),
            end = Offset(startPaddingPx + chartWidthPx, yT2),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = dashEffect
        )

        // Draw threshold labels on Y-axis
        nativeCanvas.drawText(String.format(Locale.US, "%.2f", t1), 6.dp.toPx(), yT1 + 8f, thresholdLabelPaint)
        nativeCanvas.drawText(String.format(Locale.US, "%.2f", t2), 6.dp.toPx(), yT2 + 8f, thresholdLabelPaint)

        // 2. Draw border lines
        drawLine(
            color = colorScheme.outlineVariant.copy(alpha = 0.35f),
            start = Offset(startPaddingPx, topPaddingPx),
            end = Offset(startPaddingPx + chartWidthPx, topPaddingPx),
            strokeWidth = 1f
        )
        drawLine(
            color = colorScheme.outlineVariant.copy(alpha = 0.35f),
            start = Offset(startPaddingPx, topPaddingPx + chartHeightPx),
            end = Offset(startPaddingPx + chartWidthPx, topPaddingPx + chartHeightPx),
            strokeWidth = 1f
        )

        // 3. Draw X-axis labels (slow-to-fast left-to-right in PACE mode via speedMps -> 1/speedMps)
        val minXLabel = formatScatterAxisLabel(minIntensity, intensityMode, paceFormatter)
        val maxXLabel = formatScatterAxisLabel(maxIntensity, intensityMode, paceFormatter)
        val maxXLabelWidth = axisTextPaint.measureText(maxXLabel)

        nativeCanvas.drawText(minXLabel, startPaddingPx, size.height - 4.dp.toPx(), axisTextPaint)
        nativeCanvas.drawText(maxXLabel, startPaddingPx + chartWidthPx - maxXLabelWidth, size.height - 4.dp.toPx(), axisTextPaint)

        // 4. Draw clipped scatter points and linear regression line
        clipRect(
            left = startPaddingPx,
            top = topPaddingPx,
            right = startPaddingPx + chartWidthPx,
            bottom = topPaddingPx + chartHeightPx
        ) {
            // Regression line (muted when physiologically gated so raw scatter remains inspectable)
            if (regression != null) {
                val hasGatedThreshold = regression.intensityAtT1 != null || regression.intensityAtT2 != null
                val x1 = minIntensity
                val y1Val = regression.slope * x1 + regression.intercept
                val x2 = maxIntensity
                val y2Val = regression.slope * x2 + regression.intercept

                drawLine(
                    color = colorScheme.primary.copy(alpha = if (hasGatedThreshold) 1.0f else GATED_REGRESSION_ALPHA),
                    start = Offset(intensityToX(x1), alpha1ToY(y1Val)),
                    end = Offset(intensityToX(x2), alpha1ToY(y2Val)),
                    strokeWidth = 2.dp.toPx()
                )

                // Optional vertical threshold guides
                regression.intensityAtT1?.let { intT1 ->
                    if (intT1 in minIntensity..maxIntensity) {
                        val xT1 = intensityToX(intT1)
                        drawLine(
                            color = TTColor.Zone2.copy(alpha = 0.35f),
                            start = Offset(xT1, yT1),
                            end = Offset(xT1, topPaddingPx + chartHeightPx),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dashEffect
                        )
                    }
                }

                regression.intensityAtT2?.let { intT2 ->
                    if (intT2 in minIntensity..maxIntensity) {
                        val xT2 = intensityToX(intT2)
                        drawLine(
                            color = TTColor.Zone4.copy(alpha = 0.35f),
                            start = Offset(xT2, yT2),
                            end = Offset(xT2, topPaddingPx + chartHeightPx),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dashEffect
                        )
                    }
                }
            }

            // Scatter points
            val dotRadius = 3.dp.toPx()
            for (p in scatterPoints) {
                val px = intensityToX(p.intensity)
                val py = alpha1ToY(p.alpha1)
                val dotColor = HrvZoneIndicator.calculateZoneColor(p.alpha1, t1 = t1, t2 = t2)

                drawCircle(
                    color = dotColor.copy(alpha = 0.65f),
                    radius = dotRadius,
                    center = Offset(px, py)
                )
            }
        }
    }
}

@Preview(name = "HRV Alpha1 Scatter Chart Preview", showBackground = true)
@Composable
private fun HrvAlpha1ScatterChartPreview() {
    val samplePoints = listOf(
        PathPoint(distance = 0.0, latLng = LatLng(0.0, 0.0), hr = 120, power = 160, hrvDfaA1 = 0.95, hrvArtifactRate = 0.0),
        PathPoint(distance = 100.0, latLng = LatLng(0.0, 0.0), hr = 135, power = 190, hrvDfaA1 = 0.82, hrvArtifactRate = 1.0),
        PathPoint(distance = 200.0, latLng = LatLng(0.0, 0.0), hr = 145, power = 210, hrvDfaA1 = 0.74, hrvArtifactRate = 0.5),
        PathPoint(distance = 300.0, latLng = LatLng(0.0, 0.0), hr = 155, power = 240, hrvDfaA1 = 0.61, hrvArtifactRate = 2.0),
        PathPoint(distance = 400.0, latLng = LatLng(0.0, 0.0), hr = 168, power = 280, hrvDfaA1 = 0.48, hrvArtifactRate = 1.2)
    )

    ATrainingTrackerTheme {
        HrvAlpha1ScatterChart(points = samplePoints)
    }
}
