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

package com.atrainingtracker.banalservice.tpms

import com.atrainingtracker.trainingtracker.routes.GeoUtils
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Indirect Tire Pressure Monitoring System (iTPMS) Estimator
 * (`REQ-TRK-050`, `REQ-SEN-036.1`, `REQ-SEN-039`, `ATT-4880`, `ATT-9948`, `ATT-9989`).
 *
 * Fuses 3D GNSS ground displacement with ANT+/BLE wheel speed revolutions to detect multi-day tire
 * deflation and in-ride slow punctures via a sliding-window one-sided CUSUM detector. Phase 1 locks
 * [startCircumferenceMeters] using quasi-independent equal-distance `250 m` blocks in a bounded
 * `32`-block (`8.0 km`) ring buffer, requiring `>= 8` blocks (`2.0 km`) and a two-sided Student-t
 * 95% confidence interval relative half-width `<= 0.20%`.
 */
class IndirectTpmsEstimator(
    var baselineCircumferenceMeters: Double = 0.0
) {
    /**
     * Whether this wheel sensor has an established calibrated rolling circumference baseline
     * (`REQ-SEN-036.1`, `ATT-9948`). Alerts (`LowPressure`, `SlowPuncture`) are suppressed while `false`,
     * while Phase 1 continues locking [startCircumferenceMeters] for workout-end persistence.
     */
    val isBaselineCalibrated: Boolean
        get() = baselineCircumferenceMeters.isFinite() && baselineCircumferenceMeters > 0.0

    companion object {
        const val MAX_BEARING_RATE_DEG_PER_SEC = 3.0
        const val MAX_GNSS_ACCURACY_METERS = 6.0
        const val MIN_SPEED_MPS = 4.0 // 14.4 km/h
        const val GATED_DISTANCE_START_LOCK_METERS = 2000.0 // 8 x 250 m clean baseline lock
        const val WINDOW_DISTANCE_SHORT_METERS = 2000.0 // 2.0 km sliding window for C_short
        const val CALIBRATION_BLOCK_DISTANCE_METERS = 250.0 // Quasi-independent gated block length
        const val MIN_CALIBRATION_BLOCKS = 8 // 8 x 250 m = 2.0 km minimum before CI lock
        const val MAX_CALIBRATION_BLOCKS = 32 // 32 x 250 m = 8.0 km rolling calibration ring
        const val MAX_CALIBRATION_CI_HALF_WIDTH_RATIO = 0.002 // 0.20% 95% Student-t CI half-width
        const val MAX_PLAUSIBLE_SPEED_MPS = 45.0 // 162 km/h GNSS teleport rejection guard
        const val MIN_VALID_CIRCUMFERENCE_METERS = 0.5
        const val MAX_VALID_CIRCUMFERENCE_METERS = 4.0
        const val LOW_PRESSURE_THRESHOLD_RATIO = 0.006 // 0.6% drop below pumped baseline
        const val SLOW_PUNCTURE_THRESHOLD_RATIO = 0.010 // 1.0% drop below ride-start baseline
        const val CUSUM_SLACK = 0.003 // 0.3% slack allowance
        const val CUSUM_THRESHOLD = 0.007 // 0.7% cumulative drift trigger
        const val MIN_WINDOW_SAMPLES_DISTANCE_METERS = 500.0 // Minimum distance to evaluate sliding window

        private const val MAX_DT_SEC = 5.0
        private const val MILLIS_PER_SECOND = 1000.0
        private const val MILLIMETERS_PER_METER = 1000.0
        private const val PERCENT_SCALE = 100.0
        private const val HALF_CIRCLE_DEG = 180.0
        private const val FULL_CIRCLE_DEG = 360.0
        private const val HALF_CIRCLE_OFFSET_DEG = 540.0
        private const val BLOCK_DISTANCE_EPSILON = 1e-6
        private const val MAX_SLICES_PER_STEP = MAX_CALIBRATION_BLOCKS + 1
        private const val Z_975 = 1.959963984540054
        private const val CF_DENOM_1 = 4.0
        private const val CF_DENOM_2 = 96.0
        private const val CF_COEFF_5 = 5.0
        private const val CF_COEFF_3 = 16.0
        private const val CF_COEFF_1 = 3.0

        // Exact two-sided 95% Student-t critical values t_{0.975, df} for df = 0..31.
        private val STUDENT_T_95_TWO_SIDED = doubleArrayOf(
            0.0,
            12.706205, 4.302653, 3.182446, 2.776445, 2.570582, 2.446912, 2.364624, 2.306004,
            2.262157, 2.228139, 2.200985, 2.178813, 2.160369, 2.144787, 2.131450, 2.119905,
            2.109816, 2.100922, 2.093024, 2.085963, 2.079614, 2.073873, 2.068658, 2.063899,
            2.059539, 2.055529, 2.051831, 2.048407, 2.045230, 2.042272, 2.039513
        )

        private fun studentTCrit95(df: Int): Double {
            if (df in 1 until STUDENT_T_95_TWO_SIDED.size) return STUDENT_T_95_TWO_SIDED[df]
            val d = df.toDouble()
            val z2 = Z_975 * Z_975
            val z3 = z2 * Z_975
            val z5 = z3 * z2
            return Z_975 +
                (z3 + Z_975) / (CF_DENOM_1 * d) +
                (CF_COEFF_5 * z5 + CF_COEFF_3 * z3 + CF_COEFF_1 * Z_975) / (CF_DENOM_2 * d * d)
        }
    }

    sealed interface TpmsAlertResult {
        val dropPercentage: Double

        data class LowPressure(
            override val dropPercentage: Double,
            val currentCircumferenceMm: Int,
            val baselineCircumferenceMm: Int
        ) : TpmsAlertResult

        data class SlowPuncture(
            override val dropPercentage: Double,
            val currentCircumferenceMm: Int,
            val startCircumferenceMm: Int
        ) : TpmsAlertResult
    }

    private data class GatedStep(val distance3dMeters: Double, val wheelRevolutions: Double)

    // Previous location state for differential math (unboxed primitives for zero 1-Hz allocation)
    private var hasPreviousAnchor: Boolean = false
    private var prevLat: Double = 0.0
    private var prevLon: Double = 0.0
    private var prevBearingDeg: Double = 0.0
    private var prevElevationMeters: Double? = null
    private var prevTimestampMs: Long = 0L
    private var prevWheelDistanceMeters: Double = 0.0

    // Ride-start block-based 95% Student-t CI calibration state (REQ-SEN-039)
    private var currentBlockDistanceMeters: Double = 0.0
    private var currentBlockRevolutions: Double = 0.0
    private val calibrationBlocks = DoubleArray(MAX_CALIBRATION_BLOCKS)
    private var calibrationRingWriteIndex: Int = 0

    var calibrationBlockCount: Int = 0; private set
    var totalCalibrationBlocksCompleted: Int = 0; private set
    var calibrationCiHalfWidthMeters: Double = Double.NaN; private set
    var calibrationCiRelativeHalfWidth: Double = Double.NaN; private set
    var isStartLocked: Boolean = false; private set
    var startCircumferenceMeters: Double = 0.0; private set

    // Live rolling window & CUSUM detector state
    private val slidingWindow = ArrayDeque<GatedStep>()
    private var slidingDistanceMeters: Double = 0.0
    private var slidingRevolutions: Double = 0.0
    private var cusumAccumulator: Double = 0.0
    private var lowPressureAlertFired: Boolean = false
    private var slowPunctureAlertFired: Boolean = false

    /** Resets session accumulators, calibration block ring, CI diagnostics, and detector states. */
    fun resetSession() {
        clearPreviousTelemetry()
        currentBlockDistanceMeters = 0.0; currentBlockRevolutions = 0.0
        calibrationBlocks.fill(0.0); calibrationRingWriteIndex = 0
        calibrationBlockCount = 0; totalCalibrationBlocksCompleted = 0
        calibrationCiHalfWidthMeters = Double.NaN; calibrationCiRelativeHalfWidth = Double.NaN
        isStartLocked = false; startCircumferenceMeters = 0.0
        slidingWindow.clear(); slidingDistanceMeters = 0.0; slidingRevolutions = 0.0
        cusumAccumulator = 0.0; lowPressureAlertFired = false; slowPunctureAlertFired = false
    }

    /**
     * Ingests a 1-Hz telemetry update with GNSS coordinates and wheel sensor distance.
     *
     * @return [TpmsAlertResult] if an alert condition is triggered, null otherwise.
     */
    @Suppress("LongParameterList")
    fun processTelemetry(
        lat: Double,
        lon: Double,
        bearingDeg: Double,
        accuracyMeters: Double,
        speedMps: Double,
        elevationMeters: Double?,
        wheelDistanceMeters: Double,
        calibrationFactorMeters: Double,
        timestampMs: Long = System.currentTimeMillis()
    ): TpmsAlertResult? {
        val validInputs = areGnssInputsValid(lat, lon, bearingDeg, accuracyMeters) &&
            areMotionInputsValid(speedMps, elevationMeters, wheelDistanceMeters, calibrationFactorMeters)
        if (!validInputs) {
            clearPreviousTelemetry()
            return null
        }

        val alert = if (hasPreviousAnchor) {
            evaluateFromPreviousAnchor(
                lat, lon, bearingDeg, accuracyMeters, speedMps,
                elevationMeters, wheelDistanceMeters, calibrationFactorMeters, timestampMs
            )
        } else {
            null
        }
        hasPreviousAnchor = true
        prevLat = lat; prevLon = lon; prevBearingDeg = bearingDeg
        prevElevationMeters = elevationMeters; prevTimestampMs = timestampMs
        prevWheelDistanceMeters = wheelDistanceMeters
        return alert
    }

    @Suppress("LongParameterList")
    private fun evaluateFromPreviousAnchor(
        lat: Double,
        lon: Double,
        bearingDeg: Double,
        accuracyMeters: Double,
        speedMps: Double,
        elevationMeters: Double?,
        wheelDistanceMeters: Double,
        calibrationFactorMeters: Double,
        timestampMs: Long
    ): TpmsAlertResult? {
        val dtSec = (timestampMs - prevTimestampMs) / MILLIS_PER_SECOND
        val wheelDistDelta = wheelDistanceMeters - prevWheelDistanceMeters
        val gateOk = isDifferentialGatePass(dtSec, accuracyMeters, speedMps, bearingDeg, prevBearingDeg) &&
            wheelDistDelta > 0.0 && calibrationFactorMeters > 0.0
        var alert: TpmsAlertResult? = null
        if (gateOk) {
            val dist3d = computeDistance3dMeters(prevLat, prevLon, lat, lon, prevElevationMeters, elevationMeters)
            if (isPlausibleTelemetryStep(dist3d, dtSec)) {
                alert = onGatedStep(dist3d, wheelDistDelta / calibrationFactorMeters)
            }
        }
        return alert
    }

    /** Ingests a pre-gated or simulated differential step (`IF-SWE-03`). */
    fun onGatedStep(dist3dMeters: Double, wheelRevDelta: Double): TpmsAlertResult? {
        if (!isPositiveFinite(dist3dMeters) || !isPositiveFinite(wheelRevDelta)) return null
        return when {
            !isStartLocked -> accumulateCalibrationPhase(dist3dMeters, wheelRevDelta)
            !isBaselineCalibrated -> null
            else -> evaluateSlidingWindowPhase(dist3dMeters, wheelRevDelta)
        }
    }

    private fun accumulateCalibrationPhase(dist3dMeters: Double, wheelRevDelta: Double): TpmsAlertResult? {
        var remainingDist = dist3dMeters
        var remainingRevs = wheelRevDelta
        var slicesThisCall = 0
        var keepSlicing = true
        var alert: TpmsAlertResult? = null

        while (keepSlicing && !isStartLocked) {
            val needed = CALIBRATION_BLOCK_DISTANCE_METERS - currentBlockDistanceMeters
            val hasPositive = remainingDist > 0.0 && remainingRevs > 0.0
            if (!hasPositive || remainingDist + BLOCK_DISTANCE_EPSILON < needed) {
                if (hasPositive) {
                    currentBlockDistanceMeters += remainingDist
                    currentBlockRevolutions += remainingRevs
                }
                keepSlicing = false
            } else if (slicesThisCall >= MAX_SLICES_PER_STEP) {
                keepSlicing = false
            } else {
                val takeDist = needed.coerceAtMost(remainingDist)
                val takeRevs = remainingRevs * (takeDist / remainingDist)
                val nextDist = (remainingDist - takeDist).coerceAtLeast(0.0)
                val nextRevs = (remainingRevs - takeRevs).coerceAtLeast(0.0)
                val blockDist = currentBlockDistanceMeters + takeDist
                val blockRevs = currentBlockRevolutions + takeRevs
                currentBlockDistanceMeters = 0.0; currentBlockRevolutions = 0.0
                slicesThisCall++
                alert = onCompletedCalibrationBlock(blockDist, blockRevs)
                keepSlicing = nextDist < remainingDist && nextDist > 0.0 && nextRevs > 0.0
                remainingDist = nextDist; remainingRevs = nextRevs
            }
        }
        return alert
    }

    private fun onCompletedCalibrationBlock(blockDist: Double, blockRevs: Double): TpmsAlertResult? {
        val blockCirc = if (isPositiveFinite(blockDist) && isPositiveFinite(blockRevs)) {
            blockDist / blockRevs
        } else {
            Double.NaN
        }
        if (!isValidCircumference(blockCirc)) return null

        calibrationBlocks[calibrationRingWriteIndex] = blockCirc
        calibrationRingWriteIndex = (calibrationRingWriteIndex + 1) % MAX_CALIBRATION_BLOCKS
        totalCalibrationBlocksCompleted++
        if (calibrationBlockCount < MAX_CALIBRATION_BLOCKS) calibrationBlockCount++

        return if (calibrationBlockCount >= 2) evaluateCalibrationConfidence() else null
    }

    private fun evaluateCalibrationConfidence(): TpmsAlertResult? {
        val n = calibrationBlockCount
        var sum = 0.0
        for (i in 0 until n) sum += calibrationBlocks[i]
        val mean = sum / n
        if (!isValidCircumference(mean)) return null

        var sumSq = 0.0
        for (i in 0 until n) {
            val diff = calibrationBlocks[i] - mean
            sumSq += diff * diff
        }
        val standardError = sqrt(sumSq / (n.toDouble() * (n - 1).toDouble()))
        val halfWidth = studentTCrit95(n - 1) * standardError
        val relHalfWidth = halfWidth / mean
        calibrationCiHalfWidthMeters = halfWidth
        calibrationCiRelativeHalfWidth = relHalfWidth

        val ciConverged = n >= MIN_CALIBRATION_BLOCKS &&
            relHalfWidth.isFinite() &&
            relHalfWidth <= MAX_CALIBRATION_CI_HALF_WIDTH_RATIO
        var alert: TpmsAlertResult? = null
        if (ciConverged) {
            startCircumferenceMeters = mean
            isStartLocked = true
            alert = evaluateLowPressureAlert()
        }
        return alert
    }

    private fun evaluateLowPressureAlert(): TpmsAlertResult? {
        var alert: TpmsAlertResult? = null
        if (isBaselineCalibrated && !lowPressureAlertFired) {
            val driftRatio = (startCircumferenceMeters / baselineCircumferenceMeters) - 1.0
            if (driftRatio <= -LOW_PRESSURE_THRESHOLD_RATIO) {
                lowPressureAlertFired = true
                alert = TpmsAlertResult.LowPressure(
                    dropPercentage = abs(driftRatio) * PERCENT_SCALE,
                    currentCircumferenceMm = (startCircumferenceMeters * MILLIMETERS_PER_METER).toInt(),
                    baselineCircumferenceMm = (baselineCircumferenceMeters * MILLIMETERS_PER_METER).toInt()
                )
            }
        }
        return alert
    }

    private fun evaluateSlidingWindowPhase(dist3dMeters: Double, wheelRevDelta: Double): TpmsAlertResult? {
        slidingWindow.addLast(GatedStep(dist3dMeters, wheelRevDelta))
        slidingDistanceMeters += dist3dMeters
        slidingRevolutions += wheelRevDelta

        while (slidingDistanceMeters > WINDOW_DISTANCE_SHORT_METERS && slidingWindow.size > 1) {
            val removed = slidingWindow.removeFirst()
            slidingDistanceMeters -= removed.distance3dMeters
            slidingRevolutions -= removed.wheelRevolutions
        }

        var alert: TpmsAlertResult? = null
        if (slidingDistanceMeters >= MIN_WINDOW_SAMPLES_DISTANCE_METERS && slidingRevolutions > 0.0) {
            val cShort = slidingDistanceMeters / slidingRevolutions
            val relativeDrop = (startCircumferenceMeters - cShort) / startCircumferenceMeters
            cusumAccumulator = (cusumAccumulator + (relativeDrop - CUSUM_SLACK)).coerceAtLeast(0.0)
            val triggerPuncture = relativeDrop >= SLOW_PUNCTURE_THRESHOLD_RATIO ||
                cusumAccumulator >= CUSUM_THRESHOLD
            if (!slowPunctureAlertFired && triggerPuncture) {
                slowPunctureAlertFired = true
                alert = TpmsAlertResult.SlowPuncture(
                    dropPercentage = relativeDrop * PERCENT_SCALE,
                    currentCircumferenceMm = (cShort * MILLIMETERS_PER_METER).toInt(),
                    startCircumferenceMm = (startCircumferenceMeters * MILLIMETERS_PER_METER).toInt()
                )
            }
        }
        return alert
    }

    private fun clearPreviousTelemetry() {
        hasPreviousAnchor = false
        prevLat = 0.0; prevLon = 0.0; prevBearingDeg = 0.0
        prevElevationMeters = null; prevTimestampMs = 0L; prevWheelDistanceMeters = 0.0
    }

    private fun areGnssInputsValid(
        lat: Double, lon: Double, bearingDeg: Double, accuracyMeters: Double
    ): Boolean {
        val coordsFinite = lat.isFinite() && lon.isFinite() && bearingDeg.isFinite()
        return coordsFinite && accuracyMeters.isFinite() && accuracyMeters >= 0.0
    }

    private fun areMotionInputsValid(
        speedMps: Double, elevationMeters: Double?, wheelDistanceMeters: Double, calibrationFactorMeters: Double
    ): Boolean {
        val wheelValid = wheelDistanceMeters.isFinite() && calibrationFactorMeters.isFinite()
        val elevValid = elevationMeters == null || elevationMeters.isFinite()
        return speedMps.isFinite() && wheelValid && elevValid
    }

    private fun isDifferentialGatePass(
        dtSec: Double, accuracyMeters: Double, speedMps: Double, bearingDeg: Double, prevBearingDeg: Double
    ): Boolean {
        val timingOk = dtSec.isFinite() && dtSec > 0.0 && dtSec <= MAX_DT_SEC
        val qualityOk = accuracyMeters <= MAX_GNSS_ACCURACY_METERS && speedMps >= MIN_SPEED_MPS
        if (!timingOk || !qualityOk) return false
        val deltaDeg = (bearingDeg - prevBearingDeg) % FULL_CIRCLE_DEG
        val wrapped = (deltaDeg + HALF_CIRCLE_OFFSET_DEG) % FULL_CIRCLE_DEG
        return (abs(wrapped - HALF_CIRCLE_DEG) / dtSec) < MAX_BEARING_RATE_DEG_PER_SEC
    }

    private fun isPlausibleTelemetryStep(dist3d: Double, dtSec: Double): Boolean {
        val distOk = isPositiveFinite(dist3d) && dist3d < CALIBRATION_BLOCK_DISTANCE_METERS
        return distOk && (dist3d / dtSec) <= MAX_PLAUSIBLE_SPEED_MPS
    }

    private fun computeDistance3dMeters(
        lat1: Double, lon1: Double, lat2: Double, lon2: Double, elev1: Double?, elev2: Double?
    ): Double {
        val dist2d = GeoUtils.haversineDistanceMeters(lat1, lon1, lat2, lon2)
        return if (elev1 != null && elev2 != null) {
            val dh = elev2 - elev1
            sqrt(dist2d * dist2d + dh * dh)
        } else {
            dist2d
        }
    }

    private fun isPositiveFinite(value: Double): Boolean = value.isFinite() && value > 0.0

    private fun isValidCircumference(value: Double): Boolean =
        value.isFinite() && value in MIN_VALID_CIRCUMFERENCE_METERS..MAX_VALID_CIRCUMFERENCE_METERS
}
