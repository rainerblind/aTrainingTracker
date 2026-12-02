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

package com.atrainingtracker.banalservice.odometry

import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.MIN_DISTANCE_ADVANCE_M
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.SPEED_ZERO_THRESHOLD_MPS
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.WHEEL_STOPPED_MAX_GNSS_SPEED_MPS
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.computeUpperBoundSpeed
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.staleThresholdSec
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.ErtsWheelSanitizationResult
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.ErtsWheelSeries
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Non-causal post-workout ERTS wheel-speed flat-distance plateau sanitizer and multi-wheel
 * aggregator (`REQ-FIL-070.3`, `ATT-9955`). Invoked via [WheelSpeedFreshnessTracker].
 */
@Suppress("MagicNumber", "CyclomaticComplexMethod", "NestedBlockDepth", "LongMethod", "LongParameterList")
internal object ErtsWheelSpeedSanitizer {

    private const val FALLBACK_MIN_HELD_SPEED_MPS = 0.50
    private const val FALLBACK_MAX_GNSS_STOP_MPS = 0.50
    private const val FROZEN_SPEED_EPS = 1e-6

    fun sanitize(
        timestampsMs: LongArray,
        wheelSpeeds: DoubleArray,
        wheelDistances: DoubleArray?,
        gnssSpeeds: DoubleArray?,
        pauseGapMask: BooleanArray?,
        circumferenceMeters: Double
    ): ErtsWheelSanitizationResult {
        val n = min(timestampsMs.size, wheelSpeeds.size)
        val sanitized = DoubleArray(n) { i ->
            wheelSpeeds[i].takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN
        }
        val stopped = BooleanArray(n) { i ->
            sanitized[i].isFinite() && sanitized[i] <= SPEED_ZERO_THRESHOLD_MPS
        }
        if (n == 0) return ErtsWheelSanitizationResult(sanitized, stopped)
        val validDistances = wheelDistances?.takeIf { it.size >= n && hasFiniteNonNegative(it) }
        var segStart = 0
        while (segStart < n) {
            var segEnd = segStart + 1
            while (segEnd < n && !isPauseStep(timestampsMs, pauseGapMask, segEnd)) segEnd++
            if (validDistances != null) {
                sanitizeSegmentWithDistance(
                    segStart, segEnd, timestampsMs, sanitized, stopped,
                    validDistances, gnssSpeeds, circumferenceMeters
                )
            } else {
                sanitizeSegmentWithoutDistance(
                    segStart, segEnd, timestampsMs, sanitized, stopped, gnssSpeeds, circumferenceMeters
                )
            }
            segStart = segEnd
        }
        return ErtsWheelSanitizationResult(sanitized, stopped)
    }

    fun aggregate(
        timestampsMs: LongArray,
        seriesList: List<ErtsWheelSeries>,
        gnssSpeeds: DoubleArray?,
        pauseGapMask: BooleanArray?,
        circumferenceMeters: Double
    ): ErtsWheelSanitizationResult {
        val n = timestampsMs.size
        if (n == 0 || seriesList.isEmpty()) {
            return ErtsWheelSanitizationResult(DoubleArray(n) { Double.NaN }, BooleanArray(n))
        }
        val perSensor = seriesList.map {
            sanitize(timestampsMs, it.speedsMps, it.distancesM, gnssSpeeds, pauseGapMask, circumferenceMeters)
        }
        val outSpeeds = DoubleArray(n) { Double.NaN }
        val outStopped = BooleanArray(n)
        for (i in 0 until n) {
            var sum = 0.0
            var count = 0
            var anyStopped = false
            for (res in perSensor) {
                val v = res.sanitizedSpeeds[i]
                if (v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS) {
                    sum += v
                    count++
                } else if (res.confirmedStoppedMask[i]) {
                    anyStopped = true
                }
            }
            if (count > 0) {
                outSpeeds[i] = sum / count
            } else if (anyStopped) {
                outSpeeds[i] = 0.0
                outStopped[i] = true
            }
        }
        return ErtsWheelSanitizationResult(outSpeeds, outStopped)
    }

    private fun sanitizeSegmentWithDistance(
        segStart: Int,
        segEnd: Int,
        timestampsMs: LongArray,
        sanitized: DoubleArray,
        stopped: BooleanArray,
        distances: DoubleArray,
        gnssSpeeds: DoubleArray?,
        circumferenceMeters: Double
    ) {
        var lastAdvIdx = -1
        var lastAdvDist = Double.NaN
        var i = segStart
        while (i < segEnd) {
            val d = distances[i]
            val v = sanitized[i]
            if (!d.isFinite() || d < 0.0) {
                i++
                continue
            }
            if (lastAdvIdx < 0 || abs(d - lastAdvDist) > MIN_DISTANCE_ADVANCE_M) {
                lastAdvIdx = i
                lastAdvDist = d
                i++
            } else if (v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS) {
                var j = i
                while (j < segEnd && isFlatPositiveRun(distances[j], lastAdvDist, sanitized[j])) {
                    j++
                }
                val termZero = j < segEnd && (!sanitized[j].isFinite() || sanitized[j] <= SPEED_ZERO_THRESHOLD_MPS)
                val atEnd = j >= segEnd
                for (k in i until j) {
                    val elapsedSec = max(0.0, (timestampsMs[k] - timestampsMs[lastAdvIdx]) / 1000.0)
                    val thresholdSec = staleThresholdSec(sanitized[k], circumferenceMeters)
                    val gSpd = gnssSpeeds?.getOrNull(k)?.takeIf { it.isFinite() && it >= 0.0 }
                    val endStop = atEnd &&
                        (elapsedSec > thresholdSec || (gSpd != null && gSpd <= WHEEL_STOPPED_MAX_GNSS_SPEED_MPS))
                    if (termZero || endStop) {
                        sanitized[k] = 0.0
                        stopped[k] = true
                    } else if (elapsedSec > thresholdSec) {
                        val vMax = computeUpperBoundSpeed(elapsedSec, circumferenceMeters)
                        sanitized[k] = if (vMax <= SPEED_ZERO_THRESHOLD_MPS) 0.0 else min(sanitized[k], vMax)
                        if (sanitized[k] <= SPEED_ZERO_THRESHOLD_MPS) stopped[k] = true
                    }
                }
                i = j
            } else {
                i++
            }
        }
    }

    private fun sanitizeSegmentWithoutDistance(
        segStart: Int,
        segEnd: Int,
        timestampsMs: LongArray,
        sanitized: DoubleArray,
        stopped: BooleanArray,
        gnssSpeeds: DoubleArray?,
        circumferenceMeters: Double
    ) {
        if (gnssSpeeds == null) return
        var i = segStart + 1
        while (i < segEnd) {
            val prevV = sanitized[i - 1]
            val currV = sanitized[i]
            if (!isFrozenSpeedContinuation(prevV, currV)) {
                i++
                continue
            }
            val anchorIdx = i - 1
            var j = i
            while (j < segEnd && sanitized[j].isFinite() && abs(sanitized[j] - prevV) <= FROZEN_SPEED_EPS) j++
            if (j < segEnd && sanitized[j].isFinite() && sanitized[j] <= SPEED_ZERO_THRESHOLD_MPS) {
                val thresholdSec = staleThresholdSec(prevV, circumferenceMeters)
                for (k in i until j) {
                    val elapsedSec = (timestampsMs[k] - timestampsMs[anchorIdx]) / 1000.0
                    val gSpd = gnssSpeeds.getOrNull(k)?.takeIf { it.isFinite() && it >= 0.0 }
                    if (elapsedSec > thresholdSec && gSpd != null && gSpd <= FALLBACK_MAX_GNSS_STOP_MPS) {
                        sanitized[k] = 0.0
                        stopped[k] = true
                    }
                }
            }
            i = j
        }
    }

    private fun hasFiniteNonNegative(values: DoubleArray): Boolean = values.any { it.isFinite() && it >= 0.0 }

    private fun isFlatPositiveRun(d: Double, lastAdvDist: Double, v: Double): Boolean {
        val flatDist = d.isFinite() && abs(d - lastAdvDist) <= MIN_DISTANCE_ADVANCE_M
        return flatDist && v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS
    }

    private fun isFrozenSpeedContinuation(prevV: Double, currV: Double): Boolean {
        val finitePositive = prevV.isFinite() && currV.isFinite() && currV > FALLBACK_MIN_HELD_SPEED_MPS
        return finitePositive && abs(currV - prevV) <= FROZEN_SPEED_EPS
    }

    private fun isPauseStep(timestampsMs: LongArray, pauseGapMask: BooleanArray?, idx: Int): Boolean =
        (pauseGapMask != null && idx < pauseGapMask.size && pauseGapMask[idx]) ||
            ExtendedRtsOdometrySmoother.isTimestampPauseGap(timestampsMs[idx - 1], timestampsMs[idx])
}
