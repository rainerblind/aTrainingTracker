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

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Gated scalar Kalman auto-calibrator for running foot pods (`REQ-SEN-044.1`, `REQ-SEN-047.1`).
 * Estimates dimensionless scale factor `k` in `[0.75, 1.30]` from `z = Δs_3D / Δd_pod_raw`.
 */
class FootPodCalibrator(
    initialFactor: Double = DEFAULT_CALIBRATION_FACTOR,
    initialVariance: Double = DEFAULT_INITIAL_VARIANCE,
    private val maxGnssAccuracyMeters: Double = MAX_ONLINE_GNSS_ACCURACY_METERS
) {
    /** Immutable gate-rejection and convergence diagnostics snapshot (`REQ-SEN-047.1`, `REQ-SEN-047.3`). */
    data class DiagnosticsSnapshot(
        val updateCount: Int, val totalQualifiedDistanceMeters: Double, val calibrationFactor: Double,
        val variance: Double, val isConverged: Boolean, val rejectedSpeedCadence: Int,
        val rejectedSlope: Int, val rejectedYaw: Int, val rejectedAccuracy: Int, val rejectedOutlier: Int
    )

    companion object {
        const val DEFAULT_CALIBRATION_FACTOR = 1.0; const val MIN_CALIBRATION_FACTOR = 0.75
        const val MAX_CALIBRATION_FACTOR = 1.30; const val DEFAULT_INITIAL_VARIANCE = 0.01
        const val MIN_RUNNING_SPEED_MPS = 1.5; const val MIN_RUNNING_CADENCE_SPM = 65.0
        const val MAX_ABS_SLOPE_FRACTION = 0.035; const val MAX_YAW_RATE_DEG_PER_SEC = 4.0
        val MAX_YAW_RATE_RAD_PER_SEC: Double = Math.toRadians(MAX_YAW_RATE_DEG_PER_SEC)
        const val MIN_INTERVAL_DISTANCE_METERS = 45.0; const val MAX_ONLINE_GNSS_ACCURACY_METERS = 15.0
        const val MIN_VALID_RATIO_Z = 0.65; const val MAX_VALID_RATIO_Z = 1.45
        const val MIN_CONVERGENCE_UPDATES = 5; const val MIN_CONVERGENCE_DISTANCE_METERS = 400.0
        const val MAX_CONVERGENCE_VARIANCE = 5e-4; const val ONLINE_PERSIST_MIN_DELTA = 0.005
        const val MAX_STEP_DT_SEC = 5.0; const val COURSE_RATE_WINDOW_MS = 3_000L
        const val MIN_SEGMENT_STRAIGHTNESS = 0.985
        const val MAX_SEGMENT_HEADING_SPAN_DEG = 25.0
        const val MAX_ABS_ACCEL_MPS2 = 0.45
        const val STEADY_SPEED_SETTLE_MS = 3_000L
        const val MAX_SEGMENT_SPEED_SPREAD_RATIO = 0.25

        private const val BEARING_HISTORY_CAPACITY = 16; private const val MIN_WINDOW_DT_SEC = 1e-6
        private const val MAX_STEP_DT_MS = 5_000L
        private const val PROCESS_NOISE_Q = 1e-6; private const val MIN_MEASUREMENT_VARIANCE_R = 1e-4
        private const val UNPERSISTED_CHANGE_MIN_DELTA = 1e-4; private const val EARTH_RADIUS_METERS = 6371000.0
        private const val MIN_COURSE_DELTA_DISTANCE_METERS = 1.0; private const val MIN_SLOPE_DISTANCE_METERS = 0.5
        private const val MS_PER_SECOND = 1000.0; private const val DEGREES_FULL_CIRCLE = 360.0
        private const val DEGREES_HALF_CIRCLE = 180.0
        private const val HALF = 0.5

        fun clampFactor(factor: Double): Double =
            if (!factor.isFinite()) DEFAULT_CALIBRATION_FACTOR
            else factor.coerceIn(MIN_CALIBRATION_FACTOR, MAX_CALIBRATION_FACTOR)

        fun computeDistance2dMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2.0) * sin(dLon / 2.0)
            return EARTH_RADIUS_METERS * 2.0 * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
        }

        fun computeBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val phi1 = Math.toRadians(lat1)
            val phi2 = Math.toRadians(lat2)
            val dLon = Math.toRadians(lon2 - lon1)
            val y = sin(dLon) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
            return (Math.toDegrees(atan2(y, x)) + DEGREES_FULL_CIRCLE) % DEGREES_FULL_CIRCLE
        }

        fun normalizeAngleDeltaDeg(aDeg: Double, bDeg: Double): Double {
            var diff = (bDeg - aDeg) % DEGREES_FULL_CIRCLE
            if (diff > DEGREES_HALF_CIRCLE) diff -= DEGREES_FULL_CIRCLE
            if (diff < -DEGREES_HALF_CIRCLE) diff += DEGREES_FULL_CIRCLE
            return diff
        }
    }

    var calibrationFactor: Double = clampFactor(initialFactor)
        private set
    var variance: Double = if (initialVariance.isFinite() && initialVariance > 0.0) {
        initialVariance
    } else {
        DEFAULT_INITIAL_VARIANCE
    }
        private set
    val stdDev: Double get() = sqrt(max(0.0, variance))
    var totalQualifiedDistanceMeters: Double = 0.0
        private set
    var updateCount: Int = 0
        private set

    val isConverged: Boolean
        @Synchronized get() = updateCount >= MIN_CONVERGENCE_UPDATES &&
            totalQualifiedDistanceMeters >= MIN_CONVERGENCE_DISTANCE_METERS &&
            variance < MAX_CONVERGENCE_VARIANCE

    private var lastPersistedFactor: Double = clampFactor(initialFactor)
    private var pendingDistance3dMeters: Double = 0.0
    private var pendingRawPodDistanceMeters: Double = 0.0
    private var pendingWeightedAccSqSum: Double = 0.0
    private var pendingWeightSum: Double = 0.0
    private var pendingHasStartPos: Boolean = false
    private var pendingStartLat: Double = Double.NaN
    private var pendingStartLon: Double = Double.NaN
    private var pendingEndLat: Double = Double.NaN
    private var pendingEndLon: Double = Double.NaN
    private var pendingSumStep2dMeters: Double = 0.0
    private var pendingMinUnwrappedBearingDeg: Double = Double.NaN
    private var pendingMaxUnwrappedBearingDeg: Double = Double.NaN
    private var pendingMinSpeedMps: Double = Double.POSITIVE_INFINITY
    private var pendingMaxSpeedMps: Double = Double.NEGATIVE_INFINITY
    private var prevStepSpeedMps: Double = Double.NaN
    private var accelCooldownUntilMs: Long = Long.MIN_VALUE
    private var prevLat: Double? = null
    private var prevLon: Double? = null
    private var prevElevationMeters: Double? = null
    private var prevRawPodDistanceMeters: Double? = null
    private var prevBearingDeg: Double? = null
    private var prevTimestampMs: Long? = null
    private val bearingHistoryTs = LongArray(BEARING_HISTORY_CAPACITY)
    private val bearingHistoryUnwrappedDeg = DoubleArray(BEARING_HISTORY_CAPACITY)
    private var bearingHistoryHead: Int = 0; private var bearingHistorySize: Int = 0
    private var lastUnwrappedBearingDeg: Double = Double.NaN
    private var rejectedSpeedCadence: Int = 0; private var rejectedSlope: Int = 0; private var rejectedYaw: Int = 0
    private var rejectedAccuracy: Int = 0; private var rejectedOutlier: Int = 0

    @Synchronized
    fun getDiagnosticsSnapshot(): DiagnosticsSnapshot = DiagnosticsSnapshot(
        updateCount, totalQualifiedDistanceMeters, calibrationFactor, variance, isConverged,
        rejectedSpeedCadence, rejectedSlope, rejectedYaw, rejectedAccuracy, rejectedOutlier
    )

    @Synchronized
    fun shouldPersistOnlineUpdate(): Boolean =
        isConverged && abs(calibrationFactor - lastPersistedFactor) >= ONLINE_PERSIST_MIN_DELTA

    @Synchronized
    fun hasUnpersistedChange(): Boolean =
        isConverged && abs(calibrationFactor - lastPersistedFactor) >= UNPERSISTED_CHANGE_MIN_DELTA

    @Synchronized
    fun markOnlinePersisted(factor: Double = calibrationFactor) {
        lastPersistedFactor = clampFactor(factor)
    }

    @Suppress("LongParameterList", "ReturnCount")
    @Synchronized
    fun processStep(
        deltaDistance3dMeters: Double,
        deltaRawPodDistanceMeters: Double,
        gnssAccuracyMeters: Double,
        speedMps: Double,
        cadenceSpm: Double?,
        slopeFraction: Double,
        yawRateRadPerSec: Double
    ): Boolean = processStepInternalLocked(
        deltaDistance3dMeters = deltaDistance3dMeters,
        deltaRawPodDistanceMeters = deltaRawPodDistanceMeters,
        gnssAccuracyMeters = gnssAccuracyMeters,
        speedMps = speedMps,
        cadenceSpm = cadenceSpm,
        slopeFraction = slopeFraction,
        yawRateRadPerSec = yawRateRadPerSec,
        hasTelemetryGeo = false,
        stepStartLat = Double.NaN,
        stepStartLon = Double.NaN,
        stepEndLat = Double.NaN,
        stepEndLon = Double.NaN,
        stepDist2dMeters = 0.0,
        stepUnwrappedBearingDeg = Double.NaN
    )

    @Suppress("LongParameterList", "ReturnCount")
    private fun processStepInternalLocked(
        deltaDistance3dMeters: Double,
        deltaRawPodDistanceMeters: Double,
        gnssAccuracyMeters: Double,
        speedMps: Double,
        cadenceSpm: Double?,
        slopeFraction: Double,
        yawRateRadPerSec: Double,
        hasTelemetryGeo: Boolean,
        stepStartLat: Double,
        stepStartLon: Double,
        stepEndLat: Double,
        stepEndLon: Double,
        stepDist2dMeters: Double,
        stepUnwrappedBearingDeg: Double
    ): Boolean {
        if (!recordAndCheckGatesLocked(
                deltaDistance3dMeters, deltaRawPodDistanceMeters, gnssAccuracyMeters,
                speedMps, cadenceSpm, slopeFraction, yawRateRadPerSec
            )
        ) {
            clearPendingSegmentLocked()
            return false
        }
        if (deltaDistance3dMeters <= 0.0 || deltaRawPodDistanceMeters <= 0.0) return false

        if (hasTelemetryGeo) {
            if (!pendingHasStartPos) {
                pendingStartLat = stepStartLat
                pendingStartLon = stepStartLon
                pendingHasStartPos = true
            }
            pendingEndLat = stepEndLat
            pendingEndLon = stepEndLon
            if (stepDist2dMeters.isFinite() && stepDist2dMeters > 0.0) {
                pendingSumStep2dMeters += stepDist2dMeters
            }
            if (stepUnwrappedBearingDeg.isFinite()) {
                pendingMinUnwrappedBearingDeg = if (pendingMinUnwrappedBearingDeg.isFinite()) {
                    minOf(pendingMinUnwrappedBearingDeg, stepUnwrappedBearingDeg)
                } else {
                    stepUnwrappedBearingDeg
                }
                pendingMaxUnwrappedBearingDeg = if (pendingMaxUnwrappedBearingDeg.isFinite()) {
                    maxOf(pendingMaxUnwrappedBearingDeg, stepUnwrappedBearingDeg)
                } else {
                    stepUnwrappedBearingDeg
                }
            }
        }
        pendingMinSpeedMps = minOf(pendingMinSpeedMps, speedMps)
        pendingMaxSpeedMps = maxOf(pendingMaxSpeedMps, speedMps)

        pendingDistance3dMeters += deltaDistance3dMeters
        pendingRawPodDistanceMeters += deltaRawPodDistanceMeters
        pendingWeightedAccSqSum += gnssAccuracyMeters * gnssAccuracyMeters * deltaDistance3dMeters
        pendingWeightSum += deltaDistance3dMeters

        if (pendingDistance3dMeters < MIN_INTERVAL_DISTANCE_METERS || pendingRawPodDistanceMeters <= 0.0) {
            return false
        }
        if (!checkPendingWindowGatesLocked()) {
            clearPendingSegmentLocked()
            return false
        }
        return applyKalmanMeasurementLocked(gnssAccuracyMeters)
    }

    @Suppress("ReturnCount")
    private fun checkPendingWindowGatesLocked(): Boolean {
        if (pendingHasStartPos && pendingSumStep2dMeters > 0.0) {
            val chord2d = computeDistance2dMeters(pendingStartLat, pendingStartLon, pendingEndLat, pendingEndLon)
            if (chord2d / pendingSumStep2dMeters < MIN_SEGMENT_STRAIGHTNESS) {
                rejectedYaw++
                return false
            }
        }
        if (pendingMinUnwrappedBearingDeg.isFinite() && pendingMaxUnwrappedBearingDeg.isFinite()) {
            if (pendingMaxUnwrappedBearingDeg - pendingMinUnwrappedBearingDeg > MAX_SEGMENT_HEADING_SPAN_DEG) {
                rejectedYaw++
                return false
            }
        }
        if (pendingMinSpeedMps.isFinite() && pendingMaxSpeedMps.isFinite()) {
            val midSpeed = HALF * (pendingMinSpeedMps + pendingMaxSpeedMps)
            val spreadRatio = if (midSpeed > 0.0) (pendingMaxSpeedMps - pendingMinSpeedMps) / midSpeed else 0.0
            if (spreadRatio > MAX_SEGMENT_SPEED_SPREAD_RATIO) {
                rejectedSpeedCadence++
                return false
            }
        }
        return true
    }

    @Suppress("ReturnCount")
    private fun checkLongitudinalAccelLocked(effSpeed: Double, dtSec: Double, timestampMs: Long): Boolean {
        val prevSpd = prevStepSpeedMps
        val finiteSpd = effSpeed.isFinite() && effSpeed >= 0.0
        val accelExceeds = finiteSpd && prevSpd.isFinite() && dtSec > 0.0 &&
            abs(effSpeed - prevSpd) / dtSec > MAX_ABS_ACCEL_MPS2
        if (finiteSpd) {
            prevStepSpeedMps = effSpeed
        }
        if (accelExceeds) {
            accelCooldownUntilMs = if (timestampMs <= Long.MAX_VALUE - STEADY_SPEED_SETTLE_MS) {
                timestampMs + STEADY_SPEED_SETTLE_MS
            } else {
                Long.MAX_VALUE
            }
            rejectedSpeedCadence++
            clearPendingSegmentLocked()
            return false
        }
        if (timestampMs < accelCooldownUntilMs) {
            rejectedSpeedCadence++
            clearPendingSegmentLocked()
            return false
        }
        return true
    }

    @Suppress("CyclomaticComplexMethod", "LongParameterList")
    private fun recordAndCheckGatesLocked(
        d3d: Double, dPod: Double, acc: Double, speed: Double,
        cadence: Double?, slope: Double, yawRate: Double
    ): Boolean {
        val accOk = acc.isFinite() && acc > 0.0 && acc <= maxGnssAccuracyMeters
        val speedCadOk = speed.isFinite() && speed >= MIN_RUNNING_SPEED_MPS &&
            (cadence == null || (cadence.isFinite() && cadence >= MIN_RUNNING_CADENCE_SPM))
        val slopeOk = slope.isFinite() && abs(slope) <= MAX_ABS_SLOPE_FRACTION
        val yawOk = yawRate.isFinite() && abs(yawRate) < MAX_YAW_RATE_RAD_PER_SEC
        if (!accOk) rejectedAccuracy++
        if (!speedCadOk) rejectedSpeedCadence++
        if (!slopeOk) rejectedSlope++
        if (!yawOk) rejectedYaw++
        return d3d.isFinite() && dPod.isFinite() && accOk && speedCadOk && slopeOk && yawOk
    }

    private fun applyKalmanMeasurementLocked(fallbackAcc: Double): Boolean {
        val segDist3d = pendingDistance3dMeters
        val segRawPod = pendingRawPodDistanceMeters
        val z = segDist3d / segRawPod
        val meanAccSq = if (pendingWeightSum > 0.0) {
            pendingWeightedAccSqSum / pendingWeightSum
        } else {
            fallbackAcc * fallbackAcc
        }
        clearPendingSegmentLocked()

        if (!z.isFinite() || z < MIN_VALID_RATIO_Z || z > MAX_VALID_RATIO_Z) {
            rejectedOutlier++
            return false
        }
        val rMeasurement = max(MIN_MEASUREMENT_VARIANCE_R, (2.0 * meanAccSq) / (segRawPod * segRawPod))
        val pPrior = variance + PROCESS_NOISE_Q
        val kGain = pPrior / (pPrior + rMeasurement)
        calibrationFactor = clampFactor(calibrationFactor + kGain * (z - calibrationFactor))
        variance = max(0.0, (1.0 - kGain) * pPrior)
        totalQualifiedDistanceMeters += segDist3d
        updateCount++
        return true
    }

    @Suppress("LongParameterList", "ReturnCount", "CyclomaticComplexMethod")
    @Synchronized
    fun processTelemetry(
        lat: Double,
        lon: Double,
        elevationMeters: Double?,
        rawPodCumulativeDistanceMeters: Double,
        gnssAccuracyMeters: Double,
        speedMps: Double?,
        cadenceSpm: Double?,
        yawRateRadPerSec: Double? = null,
        bearingDeg: Double? = null,
        explicitSlopeFraction: Double? = null,
        timestampMs: Long
    ): Boolean {
        val pLat = prevLat; val pLon = prevLon; val pElev = prevElevationMeters
        val pPod = prevRawPodDistanceMeters; val pBearing = prevBearingDeg; val pTime = prevTimestampMs
        val finiteBearing = bearingDeg?.takeIf { it.isFinite() }

        prevLat = lat; prevLon = lon
        prevElevationMeters = elevationMeters?.takeIf { it.isFinite() }
        prevRawPodDistanceMeters = rawPodCumulativeDistanceMeters
        prevTimestampMs = timestampMs

        val hasPrevPos = pLat != null && pLon != null
        val hasPrevPodAndTime = pPod != null && pTime != null
        if (!hasPrevPos || !hasPrevPodAndTime) {
            prevBearingDeg = finiteBearing; clearBearingHistoryLocked()
            prevStepSpeedMps = speedMps?.takeIf { it.isFinite() && it >= 0.0 } ?: Double.NaN
            val initSpeedOk = speedMps == null || (speedMps.isFinite() && speedMps >= MIN_RUNNING_SPEED_MPS)
            if (finiteBearing != null && initSpeedOk) appendAndComputeCourseYawRateLocked(timestampMs, finiteBearing)
            return false
        }
        val dtSec = (timestampMs - pTime) / MS_PER_SECOND
        val deltaPod = rawPodCumulativeDistanceMeters - pPod
        val badDt = !dtSec.isFinite() || dtSec <= 0.0 || dtSec > MAX_STEP_DT_SEC
        if (badDt || !deltaPod.isFinite() || deltaPod < 0.0) {
            clearPendingSegmentLocked(); clearBearingHistoryLocked(); prevBearingDeg = null
            prevStepSpeedMps = Double.NaN
            accelCooldownUntilMs = Long.MIN_VALUE
            return false
        }
        val dist2d = computeDistance2dMeters(pLat, pLon, lat, lon)
        val effSpeed = speedMps?.takeIf { it.isFinite() && it >= 0.0 } ?: (dist2d / dtSec)
        if (deltaPod == 0.0) {
            if (effSpeed < MIN_RUNNING_SPEED_MPS) {
                clearBearingHistoryLocked(); prevBearingDeg = null; clearPendingSegmentLocked()
                prevStepSpeedMps = Double.NaN
                accelCooldownUntilMs = Long.MIN_VALUE
            } else if (dist2d >= MIN_COURSE_DELTA_DISTANCE_METERS) {
                val movingBearing = finiteBearing ?: computeBearingDegrees(pLat, pLon, lat, lon)
                prevBearingDeg = movingBearing; appendAndComputeCourseYawRateLocked(timestampMs, movingBearing)
                prevStepSpeedMps = effSpeed
            }
            return false
        }
        val courseYawRadPerSec = resolveCourseYawLocked(
            effSpeed, finiteBearing, dist2d, pLat, pLon, lat, lon, pBearing, timestampMs
        )
        if (!checkLongitudinalAccelLocked(effSpeed, dtSec, timestampMs)) {
            return false
        }
        val effYaw = yawRateRadPerSec?.takeIf { it.isFinite() } ?: courseYawRadPerSec
        val curElev = elevationMeters?.takeIf { it.isFinite() }
        val dh = if (curElev != null && pElev != null) curElev - pElev else 0.0
        val dist3d = if (curElev != null && pElev != null) sqrt(dist2d * dist2d + dh * dh) else dist2d
        val slope = explicitSlopeFraction?.takeIf { it.isFinite() }
            ?: if (curElev != null && pElev != null && dist2d > MIN_SLOPE_DISTANCE_METERS) dh / dist2d else 0.0
        return processStepInternalLocked(
            dist3d, deltaPod, gnssAccuracyMeters, effSpeed, cadenceSpm, slope, effYaw,
            hasTelemetryGeo = true, pLat, pLon, lat, lon, dist2d, lastUnwrappedBearingDeg
        )
    }

    @Suppress("LongParameterList")
    private fun resolveCourseYawLocked(
        effSpeed: Double, finiteBearing: Double?, dist2d: Double,
        pLat: Double, pLon: Double, lat: Double, lon: Double, pBearing: Double?, timestampMs: Long
    ): Double {
        if (effSpeed < MIN_RUNNING_SPEED_MPS) {
            clearBearingHistoryLocked(); prevBearingDeg = null; return 0.0
        }
        val effBearing = finiteBearing ?: if (dist2d >= MIN_COURSE_DELTA_DISTANCE_METERS) {
            computeBearingDegrees(pLat, pLon, lat, lon)
        } else {
            pBearing
        }
        prevBearingDeg = effBearing
        return if (effBearing != null) {
            appendAndComputeCourseYawRateLocked(timestampMs, effBearing)
        } else {
            clearBearingHistoryLocked(); 0.0
        }
    }

    @Suppress("ReturnCount")
    private fun appendAndComputeCourseYawRateLocked(timestampMs: Long, bearingDeg: Double): Double {
        if (bearingHistorySize > 0) {
            val newestIdx = (bearingHistoryHead + bearingHistorySize - 1) % BEARING_HISTORY_CAPACITY
            val gapMs = timestampMs - bearingHistoryTs[newestIdx]
            if (gapMs <= 0L || gapMs > MAX_STEP_DT_MS) clearBearingHistoryLocked()
        }
        val unwrapped = if (bearingHistorySize == 0 || !lastUnwrappedBearingDeg.isFinite()) {
            bearingDeg
        } else {
            lastUnwrappedBearingDeg + normalizeAngleDeltaDeg(lastUnwrappedBearingDeg, bearingDeg)
        }
        lastUnwrappedBearingDeg = unwrapped
        if (bearingHistorySize == BEARING_HISTORY_CAPACITY) {
            bearingHistoryHead = (bearingHistoryHead + 1) % BEARING_HISTORY_CAPACITY; bearingHistorySize--
        }
        val writeIdx = (bearingHistoryHead + bearingHistorySize) % BEARING_HISTORY_CAPACITY
        bearingHistoryTs[writeIdx] = timestampMs; bearingHistoryUnwrappedDeg[writeIdx] = unwrapped
        bearingHistorySize++
        while (bearingHistorySize > 2) {
            val nextHead = (bearingHistoryHead + 1) % BEARING_HISTORY_CAPACITY
            if (timestampMs - bearingHistoryTs[nextHead] >= COURSE_RATE_WINDOW_MS) {
                bearingHistoryHead = nextHead; bearingHistorySize--
            } else {
                break
            }
        }
        if (bearingHistorySize < 2) return 0.0
        val windowDtSec = (timestampMs - bearingHistoryTs[bearingHistoryHead]) / MS_PER_SECOND
        if (windowDtSec <= MIN_WINDOW_DT_SEC) return 0.0
        return Math.toRadians((unwrapped - bearingHistoryUnwrappedDeg[bearingHistoryHead]) / windowDtSec)
    }

    @Synchronized
    fun breakSegment() {
        clearPendingSegmentLocked(); clearBearingHistoryLocked()
        prevLat = null; prevLon = null; prevElevationMeters = null
        prevRawPodDistanceMeters = null; prevBearingDeg = null; prevTimestampMs = null
        prevStepSpeedMps = Double.NaN
        accelCooldownUntilMs = Long.MIN_VALUE
    }

    @Synchronized
    fun reset(newFactor: Double = DEFAULT_CALIBRATION_FACTOR, newVariance: Double = DEFAULT_INITIAL_VARIANCE) {
        calibrationFactor = clampFactor(newFactor); lastPersistedFactor = calibrationFactor
        variance = if (newVariance.isFinite() && newVariance > 0.0) newVariance else DEFAULT_INITIAL_VARIANCE
        totalQualifiedDistanceMeters = 0.0; updateCount = 0
        rejectedSpeedCadence = 0; rejectedSlope = 0; rejectedYaw = 0; rejectedAccuracy = 0; rejectedOutlier = 0
        breakSegment()
    }

    private fun clearBearingHistoryLocked() {
        bearingHistoryHead = 0; bearingHistorySize = 0; lastUnwrappedBearingDeg = Double.NaN
    }

    private fun clearPendingSegmentLocked() {
        pendingDistance3dMeters = 0.0; pendingRawPodDistanceMeters = 0.0
        pendingWeightedAccSqSum = 0.0; pendingWeightSum = 0.0
        pendingHasStartPos = false
        pendingStartLat = Double.NaN
        pendingStartLon = Double.NaN
        pendingEndLat = Double.NaN
        pendingEndLon = Double.NaN
        pendingSumStep2dMeters = 0.0
        pendingMinUnwrappedBearingDeg = Double.NaN
        pendingMaxUnwrappedBearingDeg = Double.NaN
        pendingMinSpeedMps = Double.POSITIVE_INFINITY
        pendingMaxSpeedMps = Double.NEGATIVE_INFINITY
    }
}
