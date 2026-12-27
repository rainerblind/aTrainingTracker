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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.LinearHistogramBin
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.TelemetryHistogramCalculator
import com.atrainingtracker.trainingtracker.ui.climbs.getClimbGradeColor
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlin.math.abs
import kotlin.math.pow

private const val DEFAULT_OUTLIER_TOLERANCE_M = 15.0
private const val DEFAULT_MIN_SPAN_M = 20.0
private const val OUTLIER_FILTER_MIN_POINTS = 5
private const val INLAND_MEDIAN_HIGH_CUTOFF_M = 1500.0
private const val HIGH_OUTLIER_ALTITUDE_M = 3000.0
private const val LOW_OUTLIER_ALTITUDE_M = -500.0
private const val INLAND_MEDIAN_LOW_CUTOFF_M = 50.0
private const val ZERO_DROPOUT_EPSILON_M = 1e-4
private const val MIN_PROFILE_HEIGHT_DP = 70f
private const val MAX_PROFILE_HEIGHT_DP = 200f
private const val PROFILE_HEIGHT_RANGE_THRESHOLD_M = 1000.0
private const val PROFILE_HEIGHT_CURVE_EXPONENT = 0.6
private const val GRADE_ZONE1_MAX = 2.0
private const val GRADE_ZONE2_MAX = 5.0
private const val GRADE_ZONE3_MAX = 10.0
private const val GRADE_ZONE4_MAX = 15.0
private const val GRADE_ZONE5_MAX = 20.0
private const val GRADE_ZONE6_MAX = 25.0
private const val MAX_DOWNSAMPLED_POINTS = 500
private const val METRIC_STEP_2000_THRESHOLD = 2000.0
private const val METRIC_STEP_1000_THRESHOLD = 1000.0
private const val METRIC_STEP_500_THRESHOLD = 500.0
private const val METRIC_STEP_100_THRESHOLD = 100.0
private const val METRIC_STEP_1000 = 1000f
private const val METRIC_STEP_500 = 500f
private const val METRIC_STEP_200 = 200f
private const val METRIC_STEP_100 = 100f
private const val METRIC_STEP_50 = 50f
private const val IMPERIAL_STEP_10000_THRESHOLD = 10000.0
private const val IMPERIAL_STEP_5000_THRESHOLD = 5000.0
private const val IMPERIAL_STEP_2000_THRESHOLD = 2000.0
private const val IMPERIAL_STEP_1000_THRESHOLD = 1000.0
private const val IMPERIAL_STEP_500_THRESHOLD = 500.0
private const val IMPERIAL_STEP_5000 = 5000f
private const val IMPERIAL_STEP_2000 = 2000f
private const val IMPERIAL_STEP_1000 = 1000f
private const val IMPERIAL_STEP_500 = 500f
private const val IMPERIAL_STEP_200 = 200f
private const val IMPERIAL_STEP_100 = 100f
private const val HISTOGRAM_BIN_COUNT = 20

internal data class CachedProfileData(
    val segments: List<ElevationSegment>,
    val minAlt: Double,
    val maxAlt: Double,
    val totalDist: Double,
    val totalTimeSec: Long,
    val altRange: Double,
    val distStep: Float,
    val altStep: Float,
    val adaptiveHeight: Dp
)

/**
 * ATT-508 / REQ-UI-126: Encapsulates sanitized vertical elevation bounds and calculated range.
 */
data class ElevationBounds(
    val min: Double,
    val max: Double,
    val range: Double
)

private fun sanitizeAltitudeOverride(
    override: Double?,
    streamBound: Double,
    tolerance: Double,
    isMax: Boolean
): Double {
    if (override == null) return streamBound
    val outOfBounds = if (isMax) {
        override > streamBound + tolerance || override < streamBound
    } else {
        override < streamBound - tolerance || override > streamBound
    }
    return if (outOfBounds) streamBound else override
}

private fun filterNonPhysicalAltitudeOutliers(nonNullPoints: List<PathPoint>): List<PathPoint> {
    if (nonNullPoints.size < OUTLIER_FILTER_MIN_POINTS) return nonNullPoints
    val sortedAlts = nonNullPoints.map { requireNotNull(it.altitude) }.sorted()
    val medianAlt = sortedAlts[sortedAlts.size / 2]
    var filtered = nonNullPoints
    if (medianAlt < INLAND_MEDIAN_HIGH_CUTOFF_M &&
        nonNullPoints.any { requireNotNull(it.altitude) > HIGH_OUTLIER_ALTITUDE_M }
    ) {
        filtered = filtered.filter { requireNotNull(it.altitude) in LOW_OUTLIER_ALTITUDE_M..HIGH_OUTLIER_ALTITUDE_M }
            .ifEmpty { filtered }
    }
    if (medianAlt > INLAND_MEDIAN_LOW_CUTOFF_M &&
        filtered.any { abs(requireNotNull(it.altitude)) < ZERO_DROPOUT_EPSILON_M }
    ) {
        filtered = filtered.filter { abs(requireNotNull(it.altitude)) >= ZERO_DROPOUT_EPSILON_M }
            .ifEmpty { filtered }
    }
    return filtered
}

/**
 * ATT-508 / REQ-UI-126: Pure helper to calculate sanitized vertical elevation bounds for the profile chart.
 */
fun calculateElevationBounds(
    pathPoints: List<PathPoint>,
    minAltitudeOverride: Double? = null,
    maxAltitudeOverride: Double? = null,
    outlierToleranceMeters: Double = DEFAULT_OUTLIER_TOLERANCE_M,
    minSpanMeters: Double = DEFAULT_MIN_SPAN_M
): ElevationBounds {
    val safeTolerance = if (outlierToleranceMeters.isFinite() && outlierToleranceMeters >= 0.0) {
        outlierToleranceMeters
    } else {
        DEFAULT_OUTLIER_TOLERANCE_M
    }
    val safeMinSpan = if (minSpanMeters.isFinite() && minSpanMeters > 0.0) minSpanMeters else DEFAULT_MIN_SPAN_M
    val finiteMinOverride = minAltitudeOverride?.takeIf { it.isFinite() }
    val finiteMaxOverride = maxAltitudeOverride?.takeIf { it.isFinite() }
    val nonNullPoints = pathPoints.filter { it.altitude != null && it.altitude.isFinite() }
    if (nonNullPoints.isEmpty()) {
        val fallbackMin = finiteMinOverride ?: 0.0
        val rawFallbackMax = finiteMaxOverride ?: (fallbackMin + safeMinSpan)
        val fallbackMax = if (rawFallbackMax >= fallbackMin) rawFallbackMax else fallbackMin + safeMinSpan
        return ElevationBounds(fallbackMin, fallbackMax, (fallbackMax - fallbackMin).coerceAtLeast(1.0))
    }

    val validPoints = filterNonPhysicalAltitudeOutliers(nonNullPoints)
    val streamMin = validPoints.minOf { requireNotNull(it.altitude) }
    val streamMax = validPoints.maxOf { requireNotNull(it.altitude) }
    val sanitizedMin = sanitizeAltitudeOverride(finiteMinOverride, streamMin, safeTolerance, isMax = false)
    val sanitizedMax = sanitizeAltitudeOverride(finiteMaxOverride, streamMax, safeTolerance, isMax = true)
    val effectiveMinRaw = minOf(sanitizedMin, streamMin)
    val effectiveMaxRaw = maxOf(sanitizedMax, streamMax)
    val currentSpan = effectiveMaxRaw - effectiveMinRaw

    return if (!currentSpan.isFinite() || currentSpan < safeMinSpan) {
        val mid = (effectiveMinRaw + effectiveMaxRaw) / 2.0
        val expandedMin = minOf(mid - (safeMinSpan / 2.0), streamMin)
        val expandedMax = maxOf(mid + (safeMinSpan / 2.0), streamMax)
        val span = expandedMax - expandedMin
        ElevationBounds(expandedMin, expandedMax, if (span.isFinite()) span.coerceAtLeast(1.0) else safeMinSpan)
    } else {
        ElevationBounds(effectiveMinRaw, effectiveMaxRaw, currentSpan.coerceAtLeast(1.0))
    }
}

/**
 * Calculates height based on altitude range.
 * Min: 70dp, Max: 200dp (at 1000m range).
 */
fun calculateElevationProfileHeight(range: Double): Dp {
    val safeRange = if (range.isFinite()) range.coerceIn(0.0, PROFILE_HEIGHT_RANGE_THRESHOLD_M) else 0.0
    val normalizedRange = (safeRange / PROFILE_HEIGHT_RANGE_THRESHOLD_M).toFloat()
    val curvedRange = normalizedRange.toDouble().pow(PROFILE_HEIGHT_CURVE_EXPONENT).toFloat()
    val height = MIN_PROFILE_HEIGHT_DP + curvedRange * (MAX_PROFILE_HEIGHT_DP - MIN_PROFILE_HEIGHT_DP)
    return height.toInt().dp
}

/**
 * Resolves standard 7-zone slope gradient color bands (`REQ-UI-371`).
 */
fun getElevationGradeColor(gradePercent: Double): Color {
    if (!gradePercent.isFinite()) return TTColor.Zone1
    return when {
        gradePercent < GRADE_ZONE1_MAX -> TTColor.Zone1
        gradePercent < GRADE_ZONE2_MAX -> TTColor.Zone2
        gradePercent < GRADE_ZONE3_MAX -> TTColor.Zone3
        gradePercent < GRADE_ZONE4_MAX -> TTColor.Zone4
        gradePercent < GRADE_ZONE5_MAX -> TTColor.Zone5
        gradePercent < GRADE_ZONE6_MAX -> TTColor.Zone6
        else -> TTColor.Zone7
    }
}

internal fun computeElevationAltitudeStep(range: Double, unit: MyUnits): Float =
    if (unit == MyUnits.METRIC) {
        when {
            range > METRIC_STEP_2000_THRESHOLD -> METRIC_STEP_1000
            range > METRIC_STEP_1000_THRESHOLD -> METRIC_STEP_500
            range > METRIC_STEP_500_THRESHOLD -> METRIC_STEP_200
            range > METRIC_STEP_100_THRESHOLD -> METRIC_STEP_100
            else -> METRIC_STEP_50
        }
    } else {
        val rangeFeet = range / BANALService.METER_PER_FOOT
        val feetStep = when {
            rangeFeet > IMPERIAL_STEP_10000_THRESHOLD -> IMPERIAL_STEP_5000
            rangeFeet > IMPERIAL_STEP_5000_THRESHOLD -> IMPERIAL_STEP_2000
            rangeFeet > IMPERIAL_STEP_2000_THRESHOLD -> IMPERIAL_STEP_1000
            rangeFeet > IMPERIAL_STEP_1000_THRESHOLD -> IMPERIAL_STEP_500
            rangeFeet > IMPERIAL_STEP_500_THRESHOLD -> IMPERIAL_STEP_200
            else -> IMPERIAL_STEP_100
        }
        (feetStep * BANALService.METER_PER_FOOT).toFloat()
    }

internal data class CachedProfileBuildRequest(
    val sanitizedPathPoints: List<PathPoint>,
    val isPreSanitizeTimeDomain: Boolean,
    val unit: MyUnits,
    val minAltitudeOverride: Double?,
    val maxAltitudeOverride: Double?,
    val effectiveSigma: Double,
    val climbGradientShading: Boolean,
    val segmentColorProvider: ((Double) -> Color)?,
    val activeOverlaySeries: List<TelemetrySourceSeries>
)

internal fun buildCachedProfileData(request: CachedProfileBuildRequest): CachedProfileData {
    val sanitizedPathPoints = request.sanitizedPathPoints
    val pathPointsDownsampled = if (sanitizedPathPoints.size > MAX_DOWNSAMPLED_POINTS) {
        val step = sanitizedPathPoints.size / MAX_DOWNSAMPLED_POINTS
        sanitizedPathPoints.filterIndexed { index, _ -> index % step == 0 || index == sanitizedPathPoints.size - 1 }
    } else {
        sanitizedPathPoints
    }

    val baseStartDist = pathPointsDownsampled.first().distance
    val totalDist = (pathPointsDownsampled.last().distance - baseStartDist).coerceAtLeast(1.0)
    val totalTimeSec = (pathPointsDownsampled.last().timeSec - pathPointsDownsampled.first().timeSec).coerceAtLeast(1L)
    val smoothedAltitudes = ElevationSmoothingMath.smoothAltitudes(
        pathPointsDownsampled,
        sigma = request.effectiveSigma
    )
    val bounds = calculateElevationBoundsWithOverlays(
        pathPoints = pathPointsDownsampled,
        minAltitudeOverride = request.minAltitudeOverride,
        maxAltitudeOverride = request.maxAltitudeOverride,
        activeOverlaySeries = request.activeOverlaySeries
    )
    val distStep = ElevationProfileZoomMath.calculateAdaptiveDistanceStep(totalDist, request.unit)
    val altStep = computeElevationAltitudeStep(bounds.range, request.unit)

    val segments = buildList(pathPointsDownsampled.size) {
        for (i in 0 until pathPointsDownsampled.size - 1) {
            val p1 = pathPointsDownsampled[i]
            val p2 = pathPointsDownsampled[i + 1]
            val isMonotonic = if (request.isPreSanitizeTimeDomain) {
                p2.timeSec >= p1.timeSec
            } else {
                p2.distance >= p1.distance
            }
            if (!isMonotonic) continue
            val sAlt1 = smoothedAltitudes[i]
            val sAlt2 = smoothedAltitudes[i + 1]
            val a1 = ((sAlt1 - bounds.min) / bounds.range).toFloat()
            val a2 = ((sAlt2 - bounds.min) / bounds.range).toFloat()
            val grade = ElevationSmoothingMath.calculateGrade(p1.distance, sAlt1, p2.distance, sAlt2)
            val color = request.segmentColorProvider?.invoke(grade)
                ?: if (request.climbGradientShading) getClimbGradeColor(grade) else getElevationGradeColor(grade)
            add(ElevationSegment(p1.distance, p1.timeSec, a1, p2.distance, p2.timeSec, a2, color))
        }
    }

    return CachedProfileData(
        segments = segments,
        minAlt = bounds.min,
        maxAlt = bounds.max,
        totalDist = totalDist,
        totalTimeSec = totalTimeSec,
        altRange = bounds.range,
        distStep = distStep,
        altStep = altStep,
        adaptiveHeight = calculateElevationProfileHeight(bounds.range)
    )
}

internal fun computeElevationMarginalHistogram(
    sanitizedPathPoints: List<PathPoint>,
    minAlt: Double,
    maxAlt: Double,
    alignWithTelemetryCharts: Boolean
): List<LinearHistogramBin> {
    if (!alignWithTelemetryCharts || sanitizedPathPoints.isEmpty() || maxAlt <= minAlt) return emptyList()
    return TelemetryHistogramCalculator.computeLinearMarginalHistogram(
        values = sanitizedPathPoints.map { it.altitude },
        timestamps = sanitizedPathPoints.map { it.timeSec },
        dataMin = minAlt,
        dataMax = maxAlt,
        numBins = HISTOGRAM_BIN_COUNT,
        color = TTColor.Zone1
    )
}
