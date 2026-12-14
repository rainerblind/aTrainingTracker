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

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Directed multi-second GNSS baseline speed estimate produced by [DirectedGnssBaselineEstimator]. */
data class BaselineSpeedEstimate(
    val speedMps: Double,
    val variance: Double,
    val baselineDtSec: Double,
    val straightness: Double
)

/**
 * Pure-Kotlin, zero-allocation directed multi-second GNSS baseline speed estimator and raw-GNSS
 * displacement/standstill ring (`REQ-FIL-074.2`, `ATT-10010`).
 *
 * Lock discipline: `@Synchronized` leaf lock; never invokes external callbacks.
 */
@Suppress("MagicNumber", "ReturnCount", "LongParameterList", "CyclomaticComplexMethod")
class DirectedGnssBaselineEstimator {

    companion object {
        const val EARTH_RADIUS_METERS = 6371000.0
        const val DEGRADED_ACCURACY_THRESHOLD_M = 10.0
        const val MAX_BASELINE_ACCURACY_METERS = 38.0
        const val MIN_BASELINE_DT_SEC = 8.0
        const val MAX_BASELINE_DT_SEC = 16.0
        const val MAX_BASELINE_STEP_GAP_MS = 5_000L
        const val MIN_BASELINE_SAMPLES = 4
        const val MAX_HISTORY_AGE_MS = 22_000L
        const val MIN_STRAIGHTNESS_RATIO = 0.78
        const val MIN_NET_DISPLACEMENT_M = 10.0
        const val ESCAPE_ACCURACY_FACTOR = 0.75
        const val MIN_PLAUSIBLE_SPEED_MPS = 0.5
        const val MAX_PLAUSIBLE_SPEED_MPS = 22.0
        const val MIN_BASELINE_VARIANCE = 0.30
        const val BASELINE_VARIANCE_SCALE = 0.45
        const val DOPPLER_INFLATION_OFFSET_M = 8.0
        const val DOPPLER_INFLATION_SCALE = 0.30
        const val DOPPLER_CANOPY_BASE_SIGMA = 0.80
        const val DOPPLER_CANOPY_SLOPE = 1.5
        const val MAX_CANOPY_DOPPLER_VARIANCE = 64.0

        private const val RING_CAPACITY = 32
        private const val MIN_PATH_SUM_METERS = 0.01
        private const val MAX_DISPLACEMENT_LOOKBACK_SEC = 15.0
        private const val MIN_DISPLACEMENT_ESCAPE_METERS = 3.5
        private const val DISPLACEMENT_ACCURACY_FACTOR = 0.85
        private const val CLUSTER_STOP_RADIUS_METERS = 1.5
        private const val CLUSTER_STOP_MIN_SPAN_SEC = 3.0
        private const val MAX_PLAUSIBLE_GNSS_SPEED_MPS = 70.0
        private const val RECENT_STANDSTILL_MAX_DT_SEC = 4.5
        private const val MIN_DISP_DT_SEC = 0.5

        /**
         * Returns effective GNSS Doppler speed variance (`(m/s)^2`) (`REQ-FIL-074.2`, `REQ-FIL-085.1`).
         * Leaves open-sky (`acc <= 10 m`) and wheel-governed (`isAnyWheelFreshlyMoving || hasStaleHeldWheel`)
         * updates untouched, applying a `C^0`-continuous canopy inflation ramp (`0.64` at `10 m` to `64.0`
         * across `14.8–32.0 m` with exact `C^0` handoff to `(acc * 0.25)^2` at `32 m`) when `acc > 10 m`.
         */
        @JvmStatic
        fun calibratedDopplerVariance(accuracyMeters: Double, suppressForWheel: Boolean): Double {
            val baseVar = AttFusedColdStartHelper.calibratedDopplerSpeedVariance(accuracyMeters)
            if (suppressForWheel || !accuracyMeters.isFinite() || accuracyMeters <= DEGRADED_ACCURACY_THRESHOLD_M) {
                return baseVar
            }
            val canopySigma = DOPPLER_CANOPY_BASE_SIGMA +
                (accuracyMeters - DEGRADED_ACCURACY_THRESHOLD_M) * DOPPLER_CANOPY_SLOPE
            return max(baseVar, min(MAX_CANOPY_DOPPLER_VARIANCE, canopySigma * canopySigma))
        }

        /** Equirectangular local geodesic distance in meters (exact match to EKF tangent plane). */
        @JvmStatic
        fun geodesicDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLatM = Math.toRadians(lat2 - lat1) * EARTH_RADIUS_METERS
            val dLonM = Math.toRadians(lon2 - lon1) * EARTH_RADIUS_METERS * cos(Math.toRadians((lat1 + lat2) * 0.5))
            return hypot(dLatM, dLonM)
        }
    }

    private val baseTsMs = LongArray(RING_CAPACITY)
    private val baseLat = DoubleArray(RING_CAPACITY)
    private val baseLon = DoubleArray(RING_CAPACITY)
    private val baseAcc = DoubleArray(RING_CAPACITY)
    private val baseStepDistM = DoubleArray(RING_CAPACITY)
    private var baseHead: Int = 0
    private var baseSize: Int = 0

    private val rawTsMs = LongArray(RING_CAPACITY)
    private val rawLat = DoubleArray(RING_CAPACITY)
    private val rawLon = DoubleArray(RING_CAPACITY)
    private val rawAcc = DoubleArray(RING_CAPACITY)
    private var rawHead: Int = 0
    private var rawSize: Int = 0

    /**
     * Records a moving GNSS fix (`acc in (0, 38] m`) into the baseline ring and evaluates an
     * `8–16 s` directed baseline speed strictly under degraded GPS (`acc > 10 m`) with active
     * motion evidence, contiguous `<= 5 s` steps, `>= 4` fixes, and no active/stale-held wheel.
     */
    @Synchronized
    fun recordAndEvaluateBaseline(
        lat: Double, lon: Double, accuracyMeters: Double, timestampMs: Long,
        isStationary: Boolean, isPausedOrIndoor: Boolean, suppressForWheel: Boolean,
        activeMotionEvidence: Boolean
    ): BaselineSpeedEstimate? {
        if (isStationary || isPausedOrIndoor) {
            clearBaseline()
            return null
        }
        if (!lat.isFinite() || !lon.isFinite() || !accuracyMeters.isFinite()) return null
        if (accuracyMeters <= 0.0 || accuracyMeters > MAX_BASELINE_ACCURACY_METERS) return null
        var stepDistM = 0.0
        if (baseSize > 0) {
            val lastSlot = ringSlot(baseHead, baseSize - 1)
            val prevTs = baseTsMs[lastSlot]
            if (timestampMs <= prevTs) return null
            if ((timestampMs - prevTs) > MAX_BASELINE_STEP_GAP_MS) {
                clearBaseline()
            } else {
                stepDistM = geodesicDistanceMeters(baseLat[lastSlot], baseLon[lastSlot], lat, lon)
            }
        }
        appendBaselineFix(timestampMs, lat, lon, accuracyMeters, stepDistM)
        val cutoffMs = timestampMs - MAX_HISTORY_AGE_MS
        while (baseSize > 1 && baseTsMs[baseHead] < cutoffMs) {
            baseHead = (baseHead + 1) % RING_CAPACITY
            baseSize--
        }
        if (suppressForWheel || !activeMotionEvidence) return null
        if (accuracyMeters <= DEGRADED_ACCURACY_THRESHOLD_M || baseSize < MIN_BASELINE_SAMPLES) return null
        return scanDirectedBaseline()
    }

    /** Computes fallback raw GNSS displacement speed (m/s) or `0.0` on clustered standstill. */
    @Synchronized
    fun computeRawGnssDisplacementSpeedMps(
        lat: Double, lon: Double, accuracyMeters: Double, timestampMs: Long
    ): Double? {
        if (!lat.isFinite() || !lon.isFinite() || !accuracyMeters.isFinite()) return null
        if (accuracyMeters <= 0.0 || accuracyMeters > UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS) return null
        val standstill = isRecentTailClusteredStandstill(lat, lon, timestampMs)
        val detected = if (standstill) null else scanDisplacementSpeed(lat, lon, accuracyMeters, timestampMs)
        if (rawSize == 0 || timestampMs > rawTsMs[ringSlot(rawHead, rawSize - 1)]) {
            appendRawFix(timestampMs, lat, lon, accuracyMeters)
        }
        val cutoffMs = timestampMs - (MAX_DISPLACEMENT_LOOKBACK_SEC * 1000.0).toLong()
        while (rawSize > 1 && rawTsMs[rawHead] < cutoffMs) {
            rawHead = (rawHead + 1) % RING_CAPACITY
            rawSize--
        }
        return if (standstill) 0.0 else detected
    }

    /** Clears only the Part 6B directed baseline ring (on pause, standstill, indoor, decay). */
    @Synchronized fun clearBaseline() { baseHead = 0; baseSize = 0 }

    /** Clears both rings for a new session or shutdown. */
    @Synchronized fun reset() { baseHead = 0; baseSize = 0; rawHead = 0; rawSize = 0 }

    @Synchronized internal fun baselineRingSizeForTest(): Int = baseSize

    private fun scanDirectedBaseline(): BaselineSpeedEstimate? {
        val newestIdx = baseSize - 1
        val newestSlot = ringSlot(baseHead, newestIdx)
        val currTs = baseTsMs[newestSlot]
        val currLat = baseLat[newestSlot]; val currLon = baseLon[newestSlot]; val currAcc = baseAcc[newestSlot]
        var pathSum = 0.0
        var prevStepTs = currTs
        for (i in newestIdx downTo 1) {
            val slot = ringSlot(baseHead, i)
            val prevSlot = ringSlot(baseHead, i - 1)
            if ((prevStepTs - baseTsMs[prevSlot]) > MAX_BASELINE_STEP_GAP_MS) return null
            pathSum += baseStepDistM[slot]
            prevStepTs = baseTsMs[prevSlot]
            val dtSec = (currTs - prevStepTs) / 1000.0
            if (dtSec > MAX_BASELINE_DT_SEC) return null
            if (dtSec >= MIN_BASELINE_DT_SEC && (newestIdx - (i - 1)) + 1 >= MIN_BASELINE_SAMPLES) {
                val prevAcc = baseAcc[prevSlot]
                val netDist = geodesicDistanceMeters(baseLat[prevSlot], baseLon[prevSlot], currLat, currLon)
                val straightness = if (pathSum > MIN_PATH_SUM_METERS) netDist / pathSum else 0.0
                val minEscape = max(MIN_NET_DISPLACEMENT_M, ESCAPE_ACCURACY_FACTOR * max(prevAcc, currAcc))
                val vBase = netDist / dtSec
                if (netDist >= minEscape &&
                    straightness >= MIN_STRAIGHTNESS_RATIO &&
                    vBase in MIN_PLAUSIBLE_SPEED_MPS..MAX_PLAUSIBLE_SPEED_MPS
                ) {
                    val speedSigma = hypot(prevAcc, currAcc) / dtSec
                    val rVar = max(MIN_BASELINE_VARIANCE, speedSigma * speedSigma * BASELINE_VARIANCE_SCALE)
                    return BaselineSpeedEstimate(vBase, rVar, dtSec, straightness)
                }
            }
        }
        return null
    }

    private fun appendBaselineFix(tsMs: Long, lat: Double, lon: Double, acc: Double, stepDistM: Double) {
        val s = if (baseSize < RING_CAPACITY) ringSlot(baseHead, baseSize).also { baseSize++ }
        else baseHead.also { baseHead = (baseHead + 1) % RING_CAPACITY }
        baseTsMs[s] = tsMs; baseLat[s] = lat; baseLon[s] = lon; baseAcc[s] = acc; baseStepDistM[s] = stepDistM
    }

    private fun appendRawFix(tsMs: Long, lat: Double, lon: Double, acc: Double) {
        val s = if (rawSize < RING_CAPACITY) ringSlot(rawHead, rawSize).also { rawSize++ }
        else rawHead.also { rawHead = (rawHead + 1) % RING_CAPACITY }
        rawTsMs[s] = tsMs; rawLat[s] = lat; rawLon[s] = lon; rawAcc[s] = acc
    }

    private fun isRecentTailClusteredStandstill(lat: Double, lon: Double, timestampMs: Long): Boolean {
        var maxDist = 0.0; var hasSpan = false; var count = 0
        for (i in rawSize - 1 downTo 0) {
            val slot = ringSlot(rawHead, i)
            val dtSec = (timestampMs - rawTsMs[slot]) / 1000.0
            if (dtSec > RECENT_STANDSTILL_MAX_DT_SEC) break
            if (dtSec >= MIN_DISP_DT_SEC) {
                maxDist = max(maxDist, geodesicDistanceMeters(rawLat[slot], rawLon[slot], lat, lon))
                if (dtSec >= CLUSTER_STOP_MIN_SPAN_SEC) hasSpan = true
                count++
            }
        }
        return hasSpan && count >= 2 && maxDist <= CLUSTER_STOP_RADIUS_METERS
    }

    private fun scanDisplacementSpeed(lat: Double, lon: Double, acc: Double, timestampMs: Long): Double? {
        for (i in rawSize - 1 downTo 0) {
            val slot = ringSlot(rawHead, i)
            val dtSec = (timestampMs - rawTsMs[slot]) / 1000.0
            if (dtSec < MIN_DISP_DT_SEC || dtSec > MAX_DISPLACEMENT_LOOKBACK_SEC) continue
            val distM = geodesicDistanceMeters(rawLat[slot], rawLon[slot], lat, lon)
            val floor = max(MIN_DISPLACEMENT_ESCAPE_METERS, DISPLACEMENT_ACCURACY_FACTOR * max(rawAcc[slot], acc))
            val spd = distM / dtSec
            if (distM > floor && spd <= MAX_PLAUSIBLE_GNSS_SPEED_MPS) return spd
        }
        return null
    }

    private fun ringSlot(head: Int, index: Int): Int = (head + index) % RING_CAPACITY
}
