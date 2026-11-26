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

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Logarithmic X-axis bounds (in seconds) for Mean Maximal Power (MMP) charts.
 */
data class MmpXAxisBounds(
    val minDurationSec: Int,
    val maxDurationSec: Int
)

/**
 * Axis tick descriptor for an MMP chart duration marker.
 */
data class MmpTick(
    val durationSeconds: Int,
    val label: String
)

/**
 * Normalized 2D point on an MMP chart canvas (`normX` in `[0..1]`, `normY` in `[0..1]` bottom-to-top).
 */
data class MmpPlotPoint(
    val durationSeconds: Int,
    val watts: Double,
    val normX: Float,
    val normY: Float
)

/**
 * Shared pure-Kotlin logarithmic X-axis, tick, and curve-geometry math for Mean Maximal Power (MMP)
 * charts across Live Cockpit (`ATT-9719`), Fitness & Physiology (`ATT-9721`), and Workout Details (`ATT-9722`)
 * (REQ-TRK-058.4).
 */
object MmpCurveChartMath {

    const val DEFAULT_LIVE_MIN_DURATION_SEC = 5
    const val DEFAULT_LIVE_MAX_DURATION_SEC = 1200
    const val FULL_RANGE_MIN_DURATION_SEC = 1
    const val FULL_RANGE_MAX_DURATION_SEC = 7200
    const val DEFAULT_Y_CEILING_WATTS = 400.0
    const val DEFAULT_Y_HEADROOM_FACTOR = 1.15

    val LIVE_BENCHMARK_DURATIONS: List<Int> = listOf(5, 60, 300, 1200)
    val EXTENDED_TICK_DURATIONS: List<Int> = listOf(1, 5, 60, 300, 1200, 3600, 7200)

    /**
     * Maps [seconds] onto a normalized logarithmic fraction in `[0f..1f]` within `[minSec..maxSec]`.
     */
    fun durationToLogFraction(
        seconds: Int,
        minSec: Int = DEFAULT_LIVE_MIN_DURATION_SEC,
        maxSec: Int = DEFAULT_LIVE_MAX_DURATION_SEC
    ): Float {
        val safeMin = minSec.coerceAtLeast(1)
        val safeMax = max(safeMin + 1, maxSec)
        val clamped = seconds.coerceIn(safeMin, safeMax).toDouble()
        val logMin = ln(safeMin.toDouble())
        val logMax = ln(safeMax.toDouble())
        val denom = logMax - logMin
        if (!denom.isFinite() || denom <= 0.0) return 0f
        return ((ln(clamped) - logMin) / denom).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Inverse of [durationToLogFraction]: converts a normalized fraction `[0f..1f]` back to duration seconds.
     */
    fun logFractionToDuration(
        fraction: Float,
        minSec: Int = DEFAULT_LIVE_MIN_DURATION_SEC,
        maxSec: Int = DEFAULT_LIVE_MAX_DURATION_SEC
    ): Double {
        val safeMin = minSec.coerceAtLeast(1)
        val safeMax = max(safeMin + 1, maxSec)
        val clampedFrac = if (fraction.isFinite()) fraction.coerceIn(0f, 1f).toDouble() else 0.0
        val logMin = ln(safeMin.toDouble())
        val logMax = ln(safeMax.toDouble())
        return exp(logMin + clampedFrac * (logMax - logMin))
    }

    /**
     * Aligns logarithmic X-axis bounds to `[defaultMinSec..defaultMaxSec]`, expanding cleanly
     * whenever plotted durations fall outside the default domain (eliminating unused dead space
     * such as `20m..2h` on live cockpit curves while staying extensible for longer workout/season curves).
     */
    fun resolveXAxisBounds(
        plottedDurationsSec: Collection<Int>,
        defaultMinSec: Int = DEFAULT_LIVE_MIN_DURATION_SEC,
        defaultMaxSec: Int = DEFAULT_LIVE_MAX_DURATION_SEC
    ): MmpXAxisBounds {
        val baseMin = defaultMinSec.coerceAtLeast(1)
        val baseMax = max(baseMin + 1, defaultMaxSec)
        var resolvedMin = baseMin
        var resolvedMax = baseMax
        for (duration in plottedDurationsSec) {
            if (duration > 0) {
                if (duration < resolvedMin) resolvedMin = duration
                if (duration > resolvedMax) resolvedMax = duration
            }
        }
        return MmpXAxisBounds(
            minDurationSec = resolvedMin.coerceAtLeast(1),
            maxDurationSec = max(resolvedMin + 1, resolvedMax)
        )
    }

    /**
     * Resolves ordered, human-readable X-axis ticks within [bounds].
     */
    fun resolveAxisTicks(
        bounds: MmpXAxisBounds,
        preferredDurations: List<Int> = LIVE_BENCHMARK_DURATIONS
    ): List<MmpTick> {
        val tickSet = linkedSetOf<Int>()
        for (sec in preferredDurations) {
            if (sec in bounds.minDurationSec..bounds.maxDurationSec) {
                tickSet.add(sec)
            }
        }
        for (sec in EXTENDED_TICK_DURATIONS) {
            if (sec in bounds.minDurationSec..bounds.maxDurationSec &&
                (sec < (preferredDurations.minOrNull() ?: Int.MAX_VALUE) ||
                    sec > (preferredDurations.maxOrNull() ?: Int.MIN_VALUE))
            ) {
                tickSet.add(sec)
            }
        }
        if (tickSet.isEmpty()) {
            tickSet.add(bounds.minDurationSec)
            tickSet.add(bounds.maxDurationSec)
        }
        return tickSet.sorted().map { sec -> MmpTick(sec, formatDurationLabel(sec)) }
    }

    /**
     * Computes a strictly finite Y-axis power ceiling with headroom across all plotted series
     * and optional instantaneous power.
     */
    fun resolveYAxisMaxWatts(
        vararg series: Collection<Double>,
        instantaneousPower: Double? = null,
        minCeilingWatts: Double = DEFAULT_Y_CEILING_WATTS,
        headroomFactor: Double = DEFAULT_Y_HEADROOM_FACTOR
    ): Double {
        val safeMinCeiling = if (minCeilingWatts.isFinite() && minCeilingWatts > 0.0) {
            minCeilingWatts
        } else {
            DEFAULT_Y_CEILING_WATTS
        }
        val safeHeadroom = if (headroomFactor.isFinite() && headroomFactor >= 1.0) {
            headroomFactor
        } else {
            DEFAULT_Y_HEADROOM_FACTOR
        }

        var maxObserved = 0.0
        for (values in series) {
            for (watts in values) {
                if (watts.isFinite() && watts > maxObserved) {
                    maxObserved = watts
                }
            }
        }
        if (instantaneousPower != null && instantaneousPower.isFinite() && instantaneousPower > maxObserved) {
            maxObserved = instantaneousPower
        }
        return max(safeMinCeiling, maxObserved * safeHeadroom)
    }

    /**
     * Projects a duration->watts map into sorted normalized canvas coordinates,
     * discarding non-positive durations and non-finite/non-positive watt values.
     */
    fun mapSeriesToNormalizedPoints(
        series: Map<Int, Double>,
        bounds: MmpXAxisBounds,
        maxWatts: Double
    ): List<MmpPlotPoint> {
        if (!maxWatts.isFinite() || maxWatts <= 0.0) return emptyList()
        return series.entries
            .asSequence()
            .filter { (sec, watts) -> sec > 0 && watts.isFinite() && watts > 0.0 }
            .sortedBy { it.key }
            .map { (sec, watts) ->
                MmpPlotPoint(
                    durationSeconds = sec,
                    watts = watts,
                    normX = durationToLogFraction(sec, bounds.minDurationSec, bounds.maxDurationSec),
                    normY = (watts / maxWatts).toFloat().coerceIn(0f, 1f)
                )
            }
            .toList()
    }

    /**
     * Formats an MMP duration in seconds as a compact chart label (`1s`, `5s`, `1m`, `5m`, `20m`, `1h`, `2h`).
     */
    fun formatDurationLabel(seconds: Int): String {
        val clamped = seconds.coerceAtLeast(1)
        return when {
            clamped < 60 -> "${clamped}s"
            clamped < 3600 -> {
                val mins = clamped / 60
                val remSec = clamped % 60
                if (remSec == 0) "${mins}m" else "${mins}m${remSec}s"
            }
            else -> {
                val hours = clamped / 3600
                val remMin = (clamped % 3600) / 60
                if (remMin == 0) "${hours}h" else "${hours}h${remMin}m"
            }
        }
    }
}
