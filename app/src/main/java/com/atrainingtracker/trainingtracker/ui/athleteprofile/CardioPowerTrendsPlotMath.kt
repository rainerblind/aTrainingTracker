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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.ui.athleteprofile

import com.atrainingtracker.trainingtracker.database.CardioPowerTrendSample
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Metric series selector for Cardio-Power fitness trends in Athlete Profile (REQ-REV-011 / ATT-3906).
 */
enum class CardioTrendMetric {
    HR_200W,
    TAU,
    SLOPE
}

/**
 * Single data point in the Cardio-Power longitudinal trend chart.
 */
data class CardioPlotPoint(
    val timestampMs: Long,
    val value: Double,
    val workoutId: Long
)

/**
 * Pure math and formatting utilities for Cardio-Power longitudinal trend charts (REQ-REV-011 / ATT-3906).
 */
object CardioPowerTrendsPlotMath {

    const val MILLIS_PER_DAY = 86_400_000L

    /**
     * Converts raw database trend samples into sorted [CardioPlotPoint] list for the chosen [metric].
     */
    fun convertSamplesToPoints(
        samples: List<CardioPowerTrendSample>,
        metric: CardioTrendMetric
    ): List<CardioPlotPoint> {
        return samples.mapNotNull { sample ->
            val v = when (metric) {
                CardioTrendMetric.HR_200W -> sample.hr200Start
                CardioTrendMetric.TAU -> sample.tauStart
                CardioTrendMetric.SLOPE -> sample.aerobicSlopeStart
            }
            if (v != null && v.isFinite() && v > 0.0) {
                CardioPlotPoint(
                    timestampMs = sample.timestampMs,
                    value = v,
                    workoutId = sample.workoutId
                )
            } else {
                null
            }
        }.sortedBy { it.timestampMs }
    }

    /**
     * Computes a moving-window rolling average curve over chronological [points] in O(N) time
     * (`REQ-REV-011`, `REQ-UI-2825.2`), filtering non-finite values before accumulation and
     * preserving exact duplicate-timestamp window inclusion semantics.
     */
    fun computeRollingTrend(
        points: List<CardioPlotPoint>,
        windowDays: Int = 30
    ): List<CardioPlotPoint> {
        val finitePoints = points.filter { it.value.isFinite() }
        if (finitePoints.isEmpty()) return emptyList()
        val ordered = if (isMonotonicTimestamps(finitePoints)) {
            finitePoints
        } else {
            finitePoints.sortedBy { it.timestampMs }
        }
        val windowMs = windowDays.coerceAtLeast(0).toLong() * MILLIS_PER_DAY
        val result = ArrayList<CardioPlotPoint>(ordered.size)
        var left = 0
        var right = 0
        var windowSum = 0.0
        for (current in ordered) {
            val currentTs = current.timestampMs
            val windowStart = currentTs - windowMs
            while (right < ordered.size && ordered[right].timestampMs <= currentTs) {
                windowSum += ordered[right].value
                right++
            }
            while (left < right && ordered[left].timestampMs < windowStart) {
                windowSum -= ordered[left].value
                left++
            }
            val count = right - left
            val avg = if (count > 0) windowSum / count else current.value
            result.add(CardioPlotPoint(currentTs, avg, current.workoutId))
        }
        return result
    }

    private fun isMonotonicTimestamps(points: List<CardioPlotPoint>): Boolean {
        for (i in 1 until points.size) {
            if (points[i].timestampMs < points[i - 1].timestampMs) return false
        }
        return true
    }

    /**
     * Filters [points] by [timeRange] relative to [nowMs].
     */
    fun filterPointsByTimeRange(
        points: List<CardioPlotPoint>,
        timeRange: MetricsTimeRange,
        nowMs: Long
    ): List<CardioPlotPoint> {
        val cutoffMs = timeRange.days?.let { nowMs - it.toLong() * MILLIS_PER_DAY }
        return if (cutoffMs != null) {
            points.filter { it.timestampMs >= cutoffMs }
        } else {
            points
        }
    }

    private const val DEFAULT_HR200W_MIN = 110.0
    private const val DEFAULT_HR200W_MAX = 170.0
    private const val DEFAULT_TAU_MIN = 20.0
    private const val DEFAULT_TAU_MAX = 80.0
    private const val DEFAULT_SLOPE_MIN = 3.0
    private const val DEFAULT_SLOPE_MAX = 8.0
    private const val MIN_IQR_SAMPLE_COUNT = 4
    private const val MIN_DOMAIN_SPAN = 1e-3
    private const val MIN_PAD_HR_OR_TAU = 5.0
    private const val MIN_PAD_SLOPE = 0.5
    private const val PAD_SPAN_FRACTION = 0.1
    private const val Q1_FRACTION = 0.25
    private const val Q3_FRACTION = 0.75
    private const val TUKEY_IQR_FACTOR = 1.5
    private const val LONG_AXIS_SPAN_DAYS = 180L

    private fun computeDomainPadding(span: Double, metric: CardioTrendMetric): Double = when (metric) {
        CardioTrendMetric.HR_200W, CardioTrendMetric.TAU ->
            if (span < MIN_PAD_HR_OR_TAU) MIN_PAD_HR_OR_TAU else span * PAD_SPAN_FRACTION
        CardioTrendMetric.SLOPE ->
            if (span < MIN_PAD_SLOPE) MIN_PAD_SLOPE else span * PAD_SPAN_FRACTION
    }

    /**
     * Computes outlier-resilient Y-axis domain bounds `[yMin, yMax]` using Tukey's Interquartile Range (IQR).
     *
     * When $N \ge 4$, clamps the domain to $[Q_1 - 1.5 \cdot \text{IQR}, Q_3 + 1.5 \cdot \text{IQR}]$
     * so single anomalous workouts do not compress the seasonal curve (Rule 48 / Design Guidelines §2.6).
     */
    fun computeOutlierResilientDomain(
        values: List<Double>,
        metric: CardioTrendMetric
    ): Pair<Double, Double> {
        val finiteValues = values.filter { it.isFinite() }
        if (finiteValues.isEmpty()) {
            return when (metric) {
                CardioTrendMetric.HR_200W -> DEFAULT_HR200W_MIN to DEFAULT_HR200W_MAX
                CardioTrendMetric.TAU -> DEFAULT_TAU_MIN to DEFAULT_TAU_MAX
                CardioTrendMetric.SLOPE -> DEFAULT_SLOPE_MIN to DEFAULT_SLOPE_MAX
            }
        }
        val (minVal, maxVal) = if (finiteValues.size < MIN_IQR_SAMPLE_COUNT) {
            (finiteValues.minOrNull() ?: 0.0) to (finiteValues.maxOrNull() ?: 1.0)
        } else {
            val sorted = finiteValues.sorted()
            val n = sorted.size
            val q1 = sorted[(n * Q1_FRACTION).toInt().coerceIn(0, n - 1)]
            val q3 = sorted[(n * Q3_FRACTION).toInt().coerceIn(0, n - 1)]
            val iqr = (q3 - q1).coerceAtLeast(MIN_DOMAIN_SPAN)
            val lowerFence = (q1 - TUKEY_IQR_FACTOR * iqr).coerceAtLeast(0.0)
            val upperFence = q3 + TUKEY_IQR_FACTOR * iqr
            val inFences = sorted.filter { it in lowerFence..upperFence }
            (if (inFences.isNotEmpty()) inFences.first() else lowerFence) to
                (if (inFences.isNotEmpty()) inFences.last() else upperFence)
        }
        val span = (maxVal - minVal).coerceAtLeast(MIN_DOMAIN_SPAN)
        val pad = computeDomainPadding(span, metric)
        return (minVal - pad).coerceAtLeast(0.0) to (maxVal + pad)
    }

    /**
     * Formats Y-axis tick values with explicit domain units per Rule 48 (`REQ-UI-2825.2`).
     */
    fun formatYAxisValue(value: Double, metric: CardioTrendMetric): String {
        if (!value.isFinite()) return AthleteMetricsPlotMath.NON_FINITE_FALLBACK
        return when (metric) {
            CardioTrendMetric.HR_200W -> "${value.roundToInt()} bpm"
            CardioTrendMetric.TAU -> "${value.roundToInt()} s"
            CardioTrendMetric.SLOPE -> String.format(Locale.getDefault(), "%.1f W/bpm", value)
        }
    }

    private val cachedFormatters = ThreadLocal<MutableMap<String, SimpleDateFormat>>()

    /**
     * Formats X-axis date tick string ("dd.MM." or "MMM yy" depending on span) using a thread-local
     * cached formatter (`REQ-UI-2826.2`).
     */
    fun formatAxisDate(timestampMs: Long, spanMs: Long): String {
        val pattern = if (spanMs > LONG_AXIS_SPAN_DAYS * MILLIS_PER_DAY) "MMM yy" else "dd.MM."
        val locale = Locale.getDefault()
        val key = "$pattern|${locale.toLanguageTag()}|${TimeZone.getDefault().id}"
        val cache = cachedFormatters.get() ?: mutableMapOf<String, SimpleDateFormat>().also {
            cachedFormatters.set(it)
        }
        val sdf = cache.getOrPut(key) { SimpleDateFormat(pattern, locale) }
        return sdf.format(Date(timestampMs))
    }

    /**
     * Resolves the nearest [CardioPlotPoint] from a touch X coordinate within the chart canvas.
     */
    fun findNearestPoint(
        touchX: Float,
        leftPad: Float,
        plotW: Float,
        points: List<CardioPlotPoint>
    ): CardioPlotPoint? {
        if (points.isEmpty() || plotW <= 0f) return null
        val minTs = points.first().timestampMs
        val maxTs = points.last().timestampMs
        val tsSpan = (maxTs - minTs).coerceAtLeast(1L)
        return if (points.size == 1 || tsSpan <= 1L) {
            points.first()
        } else {
            val clampedX = touchX.coerceIn(leftPad, leftPad + plotW)
            val frac = ((clampedX - leftPad) / plotW).coerceIn(0f, 1f)
            val targetTs = minTs + (frac * tsSpan).toLong()
            points.minByOrNull { kotlin.math.abs(it.timestampMs - targetTs) }
        }
    }
}
