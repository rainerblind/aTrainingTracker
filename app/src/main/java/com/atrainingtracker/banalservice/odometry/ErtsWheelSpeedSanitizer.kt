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

import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.BRAKING_FREEZE_MIN_SEC
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.BRAKING_GNSS_MARGIN_MPS
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.BRAKING_GNSS_RATIO
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.MIN_DISTANCE_ADVANCE_M
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.SPEED_ZERO_THRESHOLD_MPS
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.WHEEL_STOPPED_MAX_GNSS_SPEED_MPS
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.computeUpperBoundSpeed
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker.Companion.sanitizeCircumference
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
    private const val MAX_BRAKING_RAMP_WINDOW_MS = 6_000L
    private const val BRAKING_RAMP_MIN_DECEL_STEP_MPS = 0.15
    private const val BRAKING_RAMP_EXCESS_REV_FRACTION = 0.50
    private const val SEGMENT_END_MIN_BRAKING_DROP_MPS = 1.0
    private const val MIN_INTEGRATED_DIST_M = 1e-6
    private const val NAN_FLAT_STANDSTILL_MAX_SEC = 5.0
    private const val MAX_WHEEL_STEP_DELTA_MPS = 35.0
    private const val STAGGERED_STOP_LOOKAHEAD_TICKS = 3
    private const val STAGGERED_STOP_LOOKAHEAD_MS = 3_000L
    private const val DEAD_SENSOR_MIN_CONSECUTIVE_STOP_TICKS = 4
    private const val SINGLE_TICK_DIP_MAX_RATIO = 0.50
    private const val STEADY_COMPANION_MIN_RATIO = 0.75

    fun sanitize(
        timestampsMs: LongArray, wheelSpeeds: DoubleArray, wheelDistances: DoubleArray?,
        gnssSpeeds: DoubleArray?, pauseGapMask: BooleanArray?, circumferenceMeters: Double
    ): ErtsWheelSanitizationResult {
        val n = min(timestampsMs.size, wheelSpeeds.size)
        val sanitized = DoubleArray(n) { i -> wheelSpeeds[i].takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN }
        val stopped = BooleanArray(n) { i -> sanitized[i].isFinite() && sanitized[i] <= SPEED_ZERO_THRESHOLD_MPS }
        if (n == 0) return ErtsWheelSanitizationResult(sanitized, stopped)
        val validDistances = wheelDistances?.takeIf { it.size >= n && hasFiniteNonNegative(it) }
        var segStart = 0
        while (segStart < n) {
            var segEnd = segStart + 1
            while (segEnd < n && !isPauseStep(timestampsMs, pauseGapMask, segEnd)) segEnd++
            if (validDistances != null) {
                sanitizeSegmentWithDistance(
                    segStart, segEnd, timestampsMs, sanitized, stopped, validDistances, gnssSpeeds, circumferenceMeters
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
        timestampsMs: LongArray, seriesList: List<ErtsWheelSeries>,
        gnssSpeeds: DoubleArray?, pauseGapMask: BooleanArray?, circumferenceMeters: Double
    ): ErtsWheelSanitizationResult {
        val n = timestampsMs.size
        if (n == 0 || seriesList.isEmpty()) {
            return ErtsWheelSanitizationResult(DoubleArray(n) { Double.NaN }, BooleanArray(n))
        }
        val perSensor = seriesList.map {
            sanitize(timestampsMs, it.speedsMps, it.distancesM, gnssSpeeds, pauseGapMask, circumferenceMeters)
        }
        val outSpeeds = DoubleArray(n) { Double.NaN }; val outStopped = BooleanArray(n)
        for (i in 0 until n) {
            var sum = 0.0; var count = 0; var anyStopped = false
            for (s in perSensor.indices) {
                val res = perSensor[s]
                val v = res.sanitizedSpeeds[i]
                if (v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS) {
                    val isGlitchDip = isSingleTickFlatDistanceDip(
                        s, i, timestampsMs, seriesList, perSensor, gnssSpeeds, pauseGapMask
                    )
                    if (!isGlitchDip) { sum += v; count++ }
                } else if (res.confirmedStoppedMask[i]) {
                    anyStopped = true
                }
            }
            if (count > 0) outSpeeds[i] = sum / count else if (anyStopped) { outSpeeds[i] = 0.0; outStopped[i] = true }
        }
        val deadMask = computeSustainedDeadSensorMask(timestampsMs, perSensor, outStopped, pauseGapMask)
        val aggDist = aggregateDistanceSeries(
            timestampsMs, seriesList.map { it.distancesM }, deadMask, pauseGapMask, MAX_WHEEL_STEP_DELTA_MPS
        )
        return ErtsWheelSanitizationResult(outSpeeds, outStopped, aggDist)
    }

    /** Rejects isolated 1-tick flat-distance >50% speed dips corroborated by companion/GNSS (`REQ-FIL-095.3`). */
    private fun isSingleTickFlatDistanceDip(
        s: Int, i: Int, timestampsMs: LongArray, seriesList: List<ErtsWheelSeries>,
        perSensor: List<ErtsWheelSanitizationResult>, gnssSpeeds: DoubleArray?, pauseGapMask: BooleanArray?
    ): Boolean {
        val n = timestampsMs.size
        val interior = perSensor.size >= 2 && i > 0 && i + 1 < n &&
            !isPauseStep(timestampsMs, pauseGapMask, i) && !isPauseStep(timestampsMs, pauseGapMask, i + 1)
        val dist = seriesList[s].distancesM
        val flatDist = interior && dist != null && dist.size >= n &&
            dist[i - 1].isFinite() && dist[i - 1] >= 0.0 && dist[i].isFinite() && dist[i] >= 0.0 &&
            abs(dist[i] - dist[i - 1]) <= MIN_DISTANCE_ADVANCE_M
        val ownSpd = perSensor[s].sanitizedSpeeds
        val v = ownSpd[i]
        val ownDip = flatDist && ownSpd[i - 1].isFinite() && ownSpd[i + 1].isFinite() &&
            v < SINGLE_TICK_DIP_MAX_RATIO * ownSpd[i - 1] && v < SINGLE_TICK_DIP_MAX_RATIO * ownSpd[i + 1]
        return ownDip && isGnssCorroboratingDip(i, v, gnssSpeeds) &&
            hasSteadyCompanionCorroboratingDip(s, i, v, perSensor)
    }

    private fun isGnssCorroboratingDip(i: Int, v: Double, gnssSpeeds: DoubleArray?): Boolean {
        val g = gnssSpeeds?.getOrNull(i)?.takeIf { it.isFinite() && it >= 0.0 }
        val gPrev = gnssSpeeds?.getOrNull(i - 1)?.takeIf { it.isFinite() && it > SPEED_ZERO_THRESHOLD_MPS }
        val gnssSteady = g != null && v < SINGLE_TICK_DIP_MAX_RATIO * g &&
            (gPrev == null || g >= STEADY_COMPANION_MIN_RATIO * gPrev)
        return g == null || gnssSteady
    }

    private fun hasSteadyCompanionCorroboratingDip(
        s: Int, i: Int, v: Double, perSensor: List<ErtsWheelSanitizationResult>
    ): Boolean = perSensor.indices.any { o ->
        if (o == s) {
            false
        } else {
            val other = perSensor[o].sanitizedSpeeds
            val vOther = other[i]; val vOtherPrev = other[i - 1]
            vOther.isFinite() && vOther > SPEED_ZERO_THRESHOLD_MPS && v < SINGLE_TICK_DIP_MAX_RATIO * vOther &&
                vOtherPrev.isFinite() && vOtherPrev > SPEED_ZERO_THRESHOLD_MPS &&
                vOther >= STEADY_COMPANION_MIN_RATIO * vOtherPrev
        }
    }

    /** Reconstructs monotonic aggregated hardware distance (`REQ-FIL-095.2`), shared by wheel & foot-pod series. */
    internal fun aggregateDistanceSeries(
        timestampsMs: LongArray, distanceSeries: List<DoubleArray?>,
        deadMask: Array<BooleanArray>?, pauseGapMask: BooleanArray?, maxStepDeltaMps: Double
    ): DoubleArray? {
        val n = timestampsMs.size
        if (distanceSeries.none { d -> d != null && d.size >= n && hasFiniteNonNegative(d) }) return null
        val out = DoubleArray(n) { Double.NaN }
        val lastD = DoubleArray(distanceSeries.size) { Double.NaN }; val lastIdx = IntArray(distanceSeries.size) { -1 }
        var started = false; var cum = 0.0
        for (i in 0 until n) {
            val isPause = i > 0 && isPauseStep(timestampsMs, pauseGapMask, i)
            if (isPause) { lastD.fill(Double.NaN); lastIdx.fill(-1) }
            val prevAggOk = i > 0 && !isPause && out[i - 1].isFinite()
            val tickDtSec = if (i > 0) (timestampsMs[i] - timestampsMs[i - 1]) / 1000.0 else 0.0
            var dSum = 0.0; var dCnt = 0; var iSum = 0.0; var iCnt = 0
            for (s in distanceSeries.indices) {
                val d = distanceSeries[s]?.getOrNull(i) ?: Double.NaN
                if (d.isFinite() && d >= 0.0) {
                    iSum += d; iCnt++
                    val prevI = lastIdx[s]; val prevD = lastD[s]; val isDead = deadMask != null && deadMask[s][i]
                    if (prevI >= 0 && prevD.isFinite() && !isDead) {
                        val c = computeBridgedDelta(
                            timestampsMs, i, prevI, d - prevD, prevAggOk, tickDtSec, maxStepDeltaMps
                        )
                        if (c != null) { dSum += c; dCnt++ }
                    }
                    lastD[s] = d; lastIdx[s] = i
                }
            }
            if (iCnt > 0) {
                if (!started) { started = true; cum = iSum / iCnt } else if (dCnt > 0) cum += dSum / dCnt
                out[i] = cum
            }
        }
        return out
    }

    private fun computeBridgedDelta(
        ts: LongArray, i: Int, prevI: Int, rawStep: Double,
        prevAggOk: Boolean, tickDtSec: Double, maxStepDeltaMps: Double
    ): Double? {
        val dtMs = ts[i] - ts[prevI]; val dtSec = dtMs / 1000.0
        val validGap = dtMs in 1L..ExtendedRtsOdometrySmoother.MAX_ACTIVE_SAMPLE_GAP_MS && dtSec > 0.0
        if (!validGap || rawStep < 0.0 || rawStep > maxStepDeltaMps * dtSec) return null
        return if (prevI < i - 1 && prevAggOk && tickDtSec > 0.0) rawStep * (tickDtSec / dtSec) else rawStep
    }

    private fun computeSustainedDeadSensorMask(
        ts: LongArray, perSensor: List<ErtsWheelSanitizationResult>, outStopped: BooleanArray, pauseMask: BooleanArray?
    ): Array<BooleanArray> {
        val n = ts.size; val masks = Array(perSensor.size) { BooleanArray(n) }
        if (perSensor.size <= 1) return masks
        for (s in perSensor.indices) {
            val stop = perSensor[s].confirmedStoppedMask; var i = 0
            while (i < n) {
                if (!stop[i] || outStopped[i]) { i++; continue }
                var j = i + 1
                while (j < n && isContinuingDeadRun(ts, pauseMask, stop, outStopped, j)) j++
                if (j - i >= DEAD_SENSOR_MIN_CONSECUTIVE_STOP_TICKS) {
                    for (k in i until j) {
                        if (!isStaggeredStopLookahead(ts, outStopped, pauseMask, k)) masks[s][k] = true
                    }
                }
                i = j
            }
        }
        return masks
    }

    private fun isContinuingDeadRun(
        ts: LongArray, pauseMask: BooleanArray?, stop: BooleanArray, outStopped: BooleanArray, j: Int
    ): Boolean = !isPauseStep(ts, pauseMask, j) && stop[j] && !outStopped[j]

    private fun isStaggeredStopLookahead(
        ts: LongArray, outStopped: BooleanArray, pauseMask: BooleanArray?, idx: Int
    ): Boolean {
        val limit = min(ts.size - 1, idx + STAGGERED_STOP_LOOKAHEAD_TICKS)
        var j = idx + 1; var found = false; var active = true
        while (j <= limit && !found && active) {
            active = !isPauseStep(ts, pauseMask, j) && ts[j] - ts[idx] <= STAGGERED_STOP_LOOKAHEAD_MS
            if (active && outStopped[j]) found = true
            j++
        }
        return found
    }

    private fun sanitizeSegmentWithDistance(
        segStart: Int, segEnd: Int, timestampsMs: LongArray, sanitized: DoubleArray, stopped: BooleanArray,
        distances: DoubleArray, gnssSpeeds: DoubleArray?, circumferenceMeters: Double
    ) {
        var firstFiniteDistIdx = -1; var lastAdvIdx = -1; var lastAdvDist = Double.NaN; var i = segStart
        while (i < segEnd) {
            val d = distances[i]; val v = sanitized[i]
            if (!d.isFinite() || d < 0.0) { i++; continue }
            if (firstFiniteDistIdx < 0) firstFiniteDistIdx = i
            if (lastAdvIdx < 0 || abs(d - lastAdvDist) > MIN_DISTANCE_ADVANCE_M) {
                lastAdvIdx = i; lastAdvDist = d; i++
            } else if (v.isFinite() && v > SPEED_ZERO_THRESHOLD_MPS) {
                var j = i
                while (j < segEnd && isFlatPositiveRun(distances[j], lastAdvDist, sanitized[j])) j++
                val termZero = j < segEnd && (!sanitized[j].isFinite() || sanitized[j] <= SPEED_ZERO_THRESHOLD_MPS)
                val endIdx = j - 1
                val endElapsedSec = max(0.0, (timestampsMs[endIdx] - timestampsMs[lastAdvIdx]) / 1000.0)
                val endGnss = gnssSpeeds?.getOrNull(endIdx)?.takeIf { it.isFinite() && it >= 0.0 }
                val runEndStop = j >= segEnd && (
                    endElapsedSec > staleThresholdSec(sanitized[endIdx], circumferenceMeters) ||
                        (endGnss != null && endGnss <= WHEEL_STOPPED_MAX_GNSS_SPEED_MPS) ||
                        isGnssBrakingFrozen(endElapsedSec, sanitized[endIdx], endGnss)
                    )
                for (k in i until j) {
                    val elapsedSec = max(0.0, (timestampsMs[k] - timestampsMs[lastAdvIdx]) / 1000.0)
                    if (termZero || runEndStop) {
                        sanitized[k] = 0.0; stopped[k] = true
                    } else if (elapsedSec > staleThresholdSec(sanitized[k], circumferenceMeters)) {
                        val vMax = computeUpperBoundSpeed(elapsedSec, circumferenceMeters)
                        sanitized[k] = if (vMax <= SPEED_ZERO_THRESHOLD_MPS) 0.0 else min(sanitized[k], vMax)
                        if (sanitized[k] <= SPEED_ZERO_THRESHOLD_MPS) stopped[k] = true
                    }
                }
                i = j
            } else if (!v.isFinite()) {
                var j = i
                while (j < segEnd && isFlatNanRun(distances[j], lastAdvDist, sanitized[j])) j++
                val termZero = j < segEnd && sanitized[j].isFinite() && sanitized[j] <= SPEED_ZERO_THRESHOLD_MPS
                val elapsedSec = max(0.0, (timestampsMs[j - 1] - timestampsMs[lastAdvIdx]) / 1000.0)
                if (j >= segEnd || termZero || elapsedSec > NAN_FLAT_STANDSTILL_MAX_SEC) {
                    for (k in i until j) { sanitized[k] = 0.0; stopped[k] = true }
                    if (lastAdvIdx == firstFiniteDistIdx && !sanitized[lastAdvIdx].isFinite()) {
                        sanitized[lastAdvIdx] = 0.0; stopped[lastAdvIdx] = true
                    }
                }
                i = j
            } else i++
        }
        conservePreStopBrakingRampDistance(
            segStart, segEnd, timestampsMs, sanitized, stopped, distances, circumferenceMeters
        )
    }

    /** Pass 2 (`REQ-FIL-091.3`, `ATT-10630`): conserves wheel-revolution distance across pre-stop braking ramps. */
    private fun conservePreStopBrakingRampDistance(
        segStart: Int, segEnd: Int, timestampsMs: LongArray, sanitized: DoubleArray,
        stopped: BooleanArray, distances: DoubleArray, circumferenceMeters: Double
    ) {
        val minExcessM = BRAKING_RAMP_EXCESS_REV_FRACTION * sanitizeCircumference(circumferenceMeters)
        for (idx in (segStart + 1) until segEnd) {
            val stopDist = distances[idx]
            val validStopDist = stopDist.isFinite() && stopDist >= 0.0
            if (stopped[idx] && !stopped[idx - 1] && validStopDist) {
                var rampStart = idx - 1
                while (rampStart > segStart && canExtendBrakingRamp(
                        idx, rampStart, timestampsMs, sanitized, stopped, distances
                    )
                ) rampStart--
                scaleBrakingRampIfExcessive(rampStart, idx, stopDist, minExcessM, timestampsMs, sanitized, distances)
            }
        }
        val lastIdx = segEnd - 1
        val endDist = if (lastIdx > segStart) distances[lastIdx] else Double.NaN
        val endSpd = if (lastIdx > segStart) sanitized[lastIdx] else Double.NaN
        val evalSegmentEnd = lastIdx > segStart && !stopped[lastIdx] &&
            endDist.isFinite() && endDist >= 0.0 && endSpd.isFinite() && endSpd > SPEED_ZERO_THRESHOLD_MPS
        if (evalSegmentEnd) {
            var rampStart = lastIdx
            while (rampStart > segStart && canExtendBrakingRamp(
                    lastIdx, rampStart, timestampsMs, sanitized, stopped, distances
                )
            ) rampStart--
            val prevSpd = sanitized[lastIdx - 1]
            val activeEndDecel = prevSpd.isFinite() && prevSpd >= endSpd + BRAKING_RAMP_MIN_DECEL_STEP_MPS
            val strongRampDrop = rampStart < lastIdx - 1 &&
                sanitized[rampStart].isFinite() &&
                sanitized[rampStart] - endSpd >= SEGMENT_END_MIN_BRAKING_DROP_MPS
            if (activeEndDecel || strongRampDrop) {
                scaleBrakingRampIfExcessive(
                    rampStart, lastIdx + 1, endDist, minExcessM, timestampsMs, sanitized, distances
                )
            }
        }
    }

    private fun canExtendBrakingRamp(
        stopIdx: Int, rampStart: Int, timestampsMs: LongArray, sanitized: DoubleArray,
        stopped: BooleanArray, distances: DoubleArray
    ): Boolean {
        val prevIdx = rampStart - 1
        val spanMs = timestampsMs[stopIdx] - timestampsMs[prevIdx]
        val vPrev = sanitized[prevIdx]; val vCurr = sanitized[rampStart]
        val dPrev = distances[prevIdx]; val dCurr = distances[rampStart]
        val inWindow = !stopped[prevIdx] && spanMs in 1L..MAX_BRAKING_RAMP_WINDOW_MS
        val finiteSpd = vPrev.isFinite() && vCurr.isFinite()
        val finiteDist = dPrev.isFinite() && dCurr.isFinite()
        val nonDecreasingDist = dPrev >= 0.0 && dCurr >= 0.0 && dPrev <= dCurr + MIN_DISTANCE_ADVANCE_M
        val decelOrFlat = vPrev >= vCurr + BRAKING_RAMP_MIN_DECEL_STEP_MPS ||
            abs(dCurr - dPrev) <= MIN_DISTANCE_ADVANCE_M
        val eligible = inWindow && finiteSpd && finiteDist
        return eligible && nonDecreasingDist && decelOrFlat
    }

    private fun scaleBrakingRampIfExcessive(
        rampStart: Int, exclusiveEnd: Int, stopDist: Double, minExcessM: Double,
        timestampsMs: LongArray, sanitized: DoubleArray, distances: DoubleArray
    ) {
        val startDist = distances[rampStart]
        val ddActual = stopDist - startDist
        val hasValidSpan = rampStart + 1 < exclusiveEnd && startDist.isFinite() && startDist >= 0.0
        if (!hasValidSpan || !ddActual.isFinite() || ddActual < 0.0) return
        var integ = 0.0
        var valid = true
        for (k in (rampStart + 1) until exclusiveEnd) {
            val vk = sanitized[k]; val dtSec = (timestampsMs[k] - timestampsMs[k - 1]) / 1000.0
            val stepValid = vk.isFinite() && vk >= 0.0 && dtSec.isFinite() && dtSec > 0.0
            if (!stepValid) { valid = false; break }
            integ += vk * dtSec
        }
        val hasExcess = integ.isFinite() && integ > MIN_INTEGRATED_DIST_M && integ > ddActual + minExcessM
        if (valid && hasExcess) {
            val scale = (ddActual / integ).coerceIn(0.0, 1.0)
            for (k in (rampStart + 1) until exclusiveEnd) sanitized[k] *= scale
        }
    }

    private fun isGnssBrakingFrozen(elapsedSec: Double, heldSpeedMps: Double, gnssSpeedMps: Double?): Boolean {
        val valid = elapsedSec >= BRAKING_FREEZE_MIN_SEC && gnssSpeedMps != null &&
            heldSpeedMps.isFinite() && heldSpeedMps > SPEED_ZERO_THRESHOLD_MPS
        return valid && gnssSpeedMps < heldSpeedMps - BRAKING_GNSS_MARGIN_MPS &&
            gnssSpeedMps <= heldSpeedMps * BRAKING_GNSS_RATIO
    }

    private fun sanitizeSegmentWithoutDistance(
        segStart: Int, segEnd: Int, timestampsMs: LongArray, sanitized: DoubleArray,
        stopped: BooleanArray, gnssSpeeds: DoubleArray?, circumferenceMeters: Double
    ) {
        if (gnssSpeeds == null) return
        var i = segStart + 1
        while (i < segEnd) {
            val prevV = sanitized[i - 1]; val currV = sanitized[i]
            if (!isFrozenSpeedContinuation(prevV, currV)) { i++; continue }
            val anchorIdx = i - 1; var j = i
            while (j < segEnd && sanitized[j].isFinite() && abs(sanitized[j] - prevV) <= FROZEN_SPEED_EPS) j++
            if (j < segEnd && sanitized[j].isFinite() && sanitized[j] <= SPEED_ZERO_THRESHOLD_MPS) {
                val thresholdSec = staleThresholdSec(prevV, circumferenceMeters)
                for (k in i until j) {
                    val elapsedSec = (timestampsMs[k] - timestampsMs[anchorIdx]) / 1000.0
                    val gSpd = gnssSpeeds.getOrNull(k)?.takeIf { it.isFinite() && it >= 0.0 }
                    if (elapsedSec > thresholdSec && gSpd != null && gSpd <= FALLBACK_MAX_GNSS_STOP_MPS) {
                        sanitized[k] = 0.0; stopped[k] = true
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

    private fun isFlatNanRun(d: Double, lastAdvDist: Double, v: Double): Boolean =
        d.isFinite() && abs(d - lastAdvDist) <= MIN_DISTANCE_ADVANCE_M && !v.isFinite()

    private fun isFrozenSpeedContinuation(prevV: Double, currV: Double): Boolean {
        val finitePositive = prevV.isFinite() && currV.isFinite() && currV > FALLBACK_MIN_HELD_SPEED_MPS
        return finitePositive && abs(currV - prevV) <= FROZEN_SPEED_EPS
    }

    private fun isPauseStep(timestampsMs: LongArray, pauseGapMask: BooleanArray?, idx: Int): Boolean =
        (pauseGapMask != null && idx < pauseGapMask.size && pauseGapMask[idx]) ||
            ExtendedRtsOdometrySmoother.isTimestampPauseGap(timestampsMs[idx - 1], timestampsMs[idx])
}
