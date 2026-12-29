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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Indirect Tire Pressure Monitoring System (iTPMS) Estimator
 * (`REQ-TRK-050`, `REQ-SEN-036.1`, `REQ-SEN-039`, `REQ-SEN-040.1`, `ATT-4880`, `ATT-9948`,
 * `ATT-9989`, `ATT-10034`).
 *
 * Fuses 3D GNSS ground displacement with ANT+/BLE wheel revolutions using synchronized anchor
 * holding (eliminating `-50% / +100%` async phase-slip spikes), gyro-preferred straight-line
 * gating with circular-EMA GPS bearing fallback, and accuracy-weighted equal-distance `250 m`
 * blocks in a bounded `32`-block (`8.0 km`) ring buffer gated on a two-sided 95% Student-t CI
 * relative half-width `<= 0.20%`.
 */
class IndirectTpmsEstimator(
    var baselineCircumferenceMeters: Double = 0.0
) {
    /** True when this sensor has a calibrated baseline (`REQ-SEN-036.1`). */
    val isBaselineCalibrated: Boolean
        get() = baselineCircumferenceMeters.isFinite() && baselineCircumferenceMeters > 0.0

    companion object {
        const val MAX_BEARING_RATE_DEG_PER_SEC = 3.0
        val MAX_YAW_RATE_RAD_PER_SEC = Math.toRadians(MAX_BEARING_RATE_DEG_PER_SEC)
        const val SHARP_TURN_YAW_RATE_DEG_PER_SEC = 12.0
        val SHARP_TURN_YAW_RATE_RAD_PER_SEC = Math.toRadians(SHARP_TURN_YAW_RATE_DEG_PER_SEC)
        const val YAW_WINDOW_MS = 3_000L
        const val SHARP_TURN_RAW_BEARING_RATE_DEG_PER_SEC = 8.0
        const val BEARING_EMA_ALPHA = 0.4
        const val MAX_GNSS_ACCURACY_METERS = 10.0
        const val ACCURACY_WEIGHT_FLOOR_METERS = 3.0
        const val DEFAULT_STEP_ACCURACY_METERS = 5.0
        const val MIN_EFFECTIVE_CALIBRATION_BLOCKS = 6.0
        const val MAX_STALL_TICKS = 5
        const val MIN_SPEED_MPS = 4.0 // 14.4 km/h
        const val GATED_DISTANCE_START_LOCK_METERS = 2000.0
        const val WINDOW_DISTANCE_SHORT_METERS = 2000.0
        const val CALIBRATION_BLOCK_DISTANCE_METERS = 250.0
        const val MIN_CALIBRATION_BLOCKS = 8
        const val MAX_CALIBRATION_BLOCKS = 32
        const val MAX_CALIBRATION_CI_HALF_WIDTH_RATIO = 0.002
        const val MIN_HUBER_BLOCKS = 12
        const val HUBER_K_SIGMA = 2.0
        const val MIN_MATURE_CALIBRATION_BLOCKS = 20
        const val MIN_MATURE_EFFECTIVE_BLOCKS = 15.0
        const val MAX_MATURE_CALIBRATION_CI_HALF_WIDTH_RATIO = 0.0032
        const val MAX_EARLY_TREND_DRIFT_RATIO = 0.0040
        const val MAX_EARLY_HALF_DRIFT_RATIO = 0.0028
        const val MAX_MATURE_TREND_DRIFT_RATIO = 0.0030
        const val MAX_MATURE_HALF_DRIFT_RATIO = 0.0020
        const val MAX_PLAUSIBLE_SPEED_MPS = 45.0
        const val MIN_VALID_CIRCUMFERENCE_METERS = 0.5
        const val MAX_VALID_CIRCUMFERENCE_METERS = 4.0
        const val LOW_PRESSURE_THRESHOLD_RATIO = 0.006
        const val SLOW_PUNCTURE_THRESHOLD_RATIO = 0.010
        const val PHASE2_BLOCK_DISTANCE_METERS = 500.0
        const val CUSUM_SLACK = 0.006
        const val CUSUM_THRESHOLD = 0.012
        const val MAX_CUSUM_STEP_INCREMENT = 0.009
        const val MIN_WINDOW_SAMPLES_DISTANCE_METERS = 500.0

        private const val MAX_DT_SEC = 5.0
        private const val MAX_ANCHOR_SPAN_SEC = 7.0
        private const val YAW_WINDOW_CAPACITY = 8
        private const val HUBER_MAD_TO_SIGMA = 1.4826
        private const val HUBER_IQR_TO_SIGMA = 1.349
        private const val HUBER_SIGMA_FLOOR_RATIO = 0.002
        private const val QUARTILE_DENOM = 4
        private const val UPPER_QUARTILE_NUM = 3
        private const val MEDIAN_HALF_SCALE = 0.5
        private const val MIN_GNSS_FRESH_MOVE_METERS = 0.25
        private const val WHEEL_EPSILON_METERS = 1e-6
        private const val WEIGHT_DENOM_EPSILON = 1e-12
        private const val DF_EPSILON = 1e-9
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

        private val STUDENT_T_95_TWO_SIDED = doubleArrayOf(
            0.0, 12.706205, 4.302653, 3.182446, 2.776445, 2.570582, 2.446912, 2.364624, 2.306004,
            2.262157, 2.228139, 2.200985, 2.178813, 2.160369, 2.144787, 2.131450, 2.119905,
            2.109816, 2.100922, 2.093024, 2.085963, 2.079614, 2.073873, 2.068658, 2.063899,
            2.059539, 2.055529, 2.051831, 2.048407, 2.045230, 2.042272, 2.039513
        )

        private fun studentTCrit95(df: Int): Double {
            if (df in 1 until STUDENT_T_95_TWO_SIDED.size) return STUDENT_T_95_TWO_SIDED[df]
            val d = df.toDouble()
            val z2 = Z_975 * Z_975; val z3 = z2 * Z_975; val z5 = z3 * z2
            return Z_975 + (z3 + Z_975) / (CF_DENOM_1 * d) +
                (CF_COEFF_5 * z5 + CF_COEFF_3 * z3 + CF_COEFF_1 * Z_975) / (CF_DENOM_2 * d * d)
        }
    }

    /**
     * Completed accuracy-weighted `250 m` calibration block snapshot for cross-ride carry-over
     * (`REQ-SEN-041.1`, `ATT-10035`).
     */
    data class CalibrationBlock(
        val circumferenceMeters: Double,
        val weight: Double
    )

    sealed interface TpmsAlertResult {
        val dropPercentage: Double
        data class LowPressure(
            override val dropPercentage: Double, val currentCircumferenceMm: Int, val baselineCircumferenceMm: Int
        ) : TpmsAlertResult
        data class SlowPuncture(
            override val dropPercentage: Double, val currentCircumferenceMm: Int, val startCircumferenceMm: Int
        ) : TpmsAlertResult
    }

    private var hasAnchor: Boolean = false
    private var anchorLat: Double = 0.0
    private var anchorLon: Double = 0.0
    private var anchorElevationMeters: Double? = null
    private var anchorTimestampMs: Long = 0L
    private var anchorWheelDistanceMeters: Double = 0.0

    private var hasPrevTick: Boolean = false
    private var prevTickLat: Double = 0.0
    private var prevTickLon: Double = 0.0
    private var prevTickElevationMeters: Double? = null
    private var prevTickTimestampMs: Long = 0L
    private var lastObservedWheelDistanceMeters: Double = 0.0
    private var wheelStallTicks: Int = 0
    private var gnssStallTicks: Int = 0

    private var hasSmoothedBearing: Boolean = false
    private var smoothedBearingCos: Double = 0.0
    private var smoothedBearingSin: Double = 0.0
    private var prevSmoothedBearingDeg: Double = 0.0
    private var prevRawBearingDeg: Double = 0.0
    private val yawWindowTs = LongArray(YAW_WINDOW_CAPACITY)
    private val yawWindowRadps = DoubleArray(YAW_WINDOW_CAPACITY)
    private var yawWindowHead: Int = 0
    private var yawWindowSize: Int = 0

    private var currentBlockDistanceMeters: Double = 0.0
    private var currentBlockRevolutions: Double = 0.0
    private var currentBlockAccDistSum: Double = 0.0
    private val calibrationBlocks = DoubleArray(MAX_CALIBRATION_BLOCKS)
    private val calibrationBlockWeights = DoubleArray(MAX_CALIBRATION_BLOCKS)
    private var calibrationRingWriteIndex: Int = 0
    private var hasRestoredCarryOver: Boolean = false
    private var restoredCarryOverCount: Int = 0

    var calibrationBlockCount: Int = 0; private set
    var totalCalibrationBlocksCompleted: Int = 0; private set
    var calibrationCiHalfWidthMeters: Double = Double.NaN; private set
    var calibrationCiRelativeHalfWidth: Double = Double.NaN; private set
    var isStartLocked: Boolean = false; private set
    var startCircumferenceMeters: Double = 0.0; private set

    private var phase2BlockDistanceMeters: Double = 0.0
    private var phase2BlockRevolutions: Double = 0.0
    private var cusumAccumulator: Double = 0.0
    internal var phase2BlocksEvaluated: Int = 0; private set
    internal val phase2CusumAccumulator: Double get() = cusumAccumulator
    private var lowPressureAlertFired: Boolean = false
    private var slowPunctureAlertFired: Boolean = false

    /** Clears Phase-2 disjoint-block CUSUM state without wiping locked baseline (`REQ-SEN-040.9`). */
    internal fun resetPhase2Detector() {
        phase2BlockDistanceMeters = 0.0; phase2BlockRevolutions = 0.0
        cusumAccumulator = 0.0; phase2BlocksEvaluated = 0; slowPunctureAlertFired = false
    }

    /** Breaks in-flight anchor/bearing continuity without wiping completed blocks (`REQ-SEN-040.1`). */
    fun breakSegment() {
        clearAnchorAndStalls()
        clearSmoothedBearing()
        clearYawWindow()
        hasPrevTick = false
        prevTickLat = 0.0; prevTickLon = 0.0; prevTickElevationMeters = null
        prevTickTimestampMs = 0L; lastObservedWheelDistanceMeters = 0.0
    }

    /** Resets session accumulators, calibration block ring, CI diagnostics, and detector states. */
    fun resetSession() {
        breakSegment()
        currentBlockDistanceMeters = 0.0; currentBlockRevolutions = 0.0; currentBlockAccDistSum = 0.0
        calibrationBlocks.fill(0.0); calibrationBlockWeights.fill(0.0); calibrationRingWriteIndex = 0
        hasRestoredCarryOver = false; restoredCarryOverCount = 0
        calibrationBlockCount = 0; totalCalibrationBlocksCompleted = 0
        calibrationCiHalfWidthMeters = Double.NaN; calibrationCiRelativeHalfWidth = Double.NaN
        isStartLocked = false; startCircumferenceMeters = 0.0
        resetPhase2Detector(); lowPressureAlertFired = false
    }

    /**
     * Exports completed `250 m` calibration blocks with their accuracy weights in chronological
     * oldest-to-newest order when Phase 1 has not yet locked (`REQ-SEN-041.1`). Excludes any
     * in-progress `< 250 m` partial segment.
     */
    fun exportPartialCalibrationBlocks(): List<CalibrationBlock> {
        if (isStartLocked || calibrationBlockCount <= 0) return emptyList()
        val count = calibrationBlockCount.coerceAtMost(MAX_CALIBRATION_BLOCKS)
        val startIndex = if (count < MAX_CALIBRATION_BLOCKS) 0 else calibrationRingWriteIndex
        val result = ArrayList<CalibrationBlock>(count)
        for (i in 0 until count) {
            val idx = (startIndex + i) % MAX_CALIBRATION_BLOCKS
            val circ = calibrationBlocks[idx]
            val weight = calibrationBlockWeights[idx]
            if (isValidCircumference(circ) && isPositiveFinite(weight)) {
                result.add(CalibrationBlock(circ, weight))
            }
        }
        return result
    }

    /**
     * Restores persisted carry-over blocks once per session, prepending ahead of current-ride
     * blocks (`REQ-SEN-041.1`). Leaves [totalCalibrationBlocksCompleted] unchanged.
     */
    fun restorePartialCalibrationBlocks(blocks: List<CalibrationBlock>): TpmsAlertResult? {
        val validIncoming = if (isStartLocked || hasRestoredCarryOver) emptyList()
        else blocks.filter { isValidCircumference(it.circumferenceMeters) && isPositiveFinite(it.weight) }
        if (validIncoming.isEmpty()) return null
        val existing = exportPartialCalibrationBlocks()
        val combined = (validIncoming + existing).takeLast(MAX_CALIBRATION_BLOCKS)
        hasRestoredCarryOver = true; restoredCarryOverCount = (combined.size - existing.size).coerceAtLeast(0)
        writeCalibrationRingBlocks(combined)
        return if (calibrationBlockCount >= 2) evaluateCalibrationConfidence(totalCalibrationBlocksCompleted > 0)
        else null
    }
    /** Evicts only oldest restored carry-over blocks while preserving live ride blocks (`REQ-SEN-041.1`). */
    fun evictRestoredCarryOverBlocks() {
        if (isStartLocked) return
        val n = restoredCarryOverCount
        val live = if (n > 0) exportPartialCalibrationBlocks().drop(n) else null
        hasRestoredCarryOver = false; restoredCarryOverCount = 0
        if (live == null) return
        writeCalibrationRingBlocks(live)
        if (calibrationBlockCount >= 2) evaluateCalibrationConfidence(allowLock = false)
        else { calibrationCiHalfWidthMeters = Double.NaN; calibrationCiRelativeHalfWidth = Double.NaN }
    }
    private fun writeCalibrationRingBlocks(blocks: List<CalibrationBlock>) {
        calibrationBlocks.fill(0.0); calibrationBlockWeights.fill(0.0)
        for (i in blocks.indices) {
            calibrationBlocks[i] = blocks[i].circumferenceMeters; calibrationBlockWeights[i] = blocks[i].weight
        }
        calibrationBlockCount = blocks.size; calibrationRingWriteIndex = blocks.size % MAX_CALIBRATION_BLOCKS
    }

    /** Ingests raw GNSS coordinates, wheel distance, and optional gyro yaw-rate (`REQ-SEN-040.1`). */
    @JvmOverloads
    @Suppress("LongParameterList")
    fun processTelemetry(
        lat: Double, lon: Double, bearingDeg: Double, accuracyMeters: Double, speedMps: Double,
        elevationMeters: Double?, wheelDistanceMeters: Double, calibrationFactorMeters: Double,
        timestampMs: Long = System.currentTimeMillis(), yawRateRadPerSec: Double? = null
    ): TpmsAlertResult? {
        val hasGyroYaw = yawRateRadPerSec != null && yawRateRadPerSec.isFinite()
        val inputsValid = areTelemetryInputsValid(
            lat, lon, bearingDeg, accuracyMeters, speedMps, elevationMeters,
            wheelDistanceMeters, calibrationFactorMeters, yawRateRadPerSec, hasGyroYaw
        )
        var alert: TpmsAlertResult? = null
        if (!inputsValid) {
            breakSegment()
        } else {
            val dtPrevSec = if (hasPrevTick) (timestampMs - prevTickTimestampMs) / MILLIS_PER_SECOND else Double.NaN
            if (!hasPrevTick || isPositiveFinite(dtPrevSec)) {
                alert = evaluateGatedTelemetry(
                    lat, lon, bearingDeg, accuracyMeters, speedMps, elevationMeters,
                    wheelDistanceMeters, calibrationFactorMeters, timestampMs, yawRateRadPerSec, hasGyroYaw, dtPrevSec
                )
            }
        }
        return alert
    }

    @Suppress("LongParameterList")
    private fun areTelemetryInputsValid(
        lat: Double, lon: Double, bearingDeg: Double, accuracyMeters: Double, speedMps: Double,
        elevationMeters: Double?, wheelDistanceMeters: Double, calibrationFactorMeters: Double,
        yawRateRadPerSec: Double?, hasGyroYaw: Boolean
    ): Boolean = areGnssInputsValid(lat, lon, bearingDeg, accuracyMeters, hasGyroYaw) &&
        areMotionInputsValid(speedMps, elevationMeters, wheelDistanceMeters, calibrationFactorMeters) &&
        (yawRateRadPerSec == null || hasGyroYaw)

    @Suppress("LongParameterList")
    private fun evaluateGatedTelemetry(
        lat: Double, lon: Double, bearingDeg: Double, accuracyMeters: Double, speedMps: Double,
        elevationMeters: Double?, wheelDistanceMeters: Double, calibrationFactorMeters: Double,
        timestampMs: Long, yawRateRadPerSec: Double?, hasGyroYaw: Boolean, dtPrevSec: Double
    ): TpmsAlertResult? {
        val timingOk = !hasPrevTick || dtPrevSec <= MAX_DT_SEC
        val wheelBackward = hasPrevTick && wheelDistanceMeters < lastObservedWheelDistanceMeters - WHEEL_EPSILON_METERS
        if (!timingOk || wheelBackward) clearYawWindow()
        val straightOk = evaluateStraightLineGate(
            hasGyroYaw, yawRateRadPerSec, bearingDeg, dtPrevSec, timingOk, timestampMs
        )
        val qualityOk = timingOk && !wheelBackward && straightOk &&
            accuracyMeters <= MAX_GNSS_ACCURACY_METERS && speedMps >= MIN_SPEED_MPS
        return if (!qualityOk) {
            clearAnchorAndStalls()
            if (!straightOk || !timingOk || wheelBackward) {
                clearSmoothedBearing()
            }
            updatePrevTick(lat, lon, elevationMeters, timestampMs, wheelDistanceMeters)
            null
        } else {
            evaluateAnchoredStep(
                lat, lon, accuracyMeters, elevationMeters, wheelDistanceMeters, calibrationFactorMeters, timestampMs
            )
        }
    }

    @Suppress("LongParameterList", "ReturnCount")
    private fun evaluateAnchoredStep(
        lat: Double, lon: Double, accuracyMeters: Double, elevationMeters: Double?,
        wheelDistanceMeters: Double, calibrationFactorMeters: Double, timestampMs: Long
    ): TpmsAlertResult? {
        if (!hasAnchor) {
            setAnchor(lat, lon, elevationMeters, timestampMs, wheelDistanceMeters)
            updatePrevTick(lat, lon, elevationMeters, timestampMs, wheelDistanceMeters)
            return null
        }
        val dtAnchorSec = (timestampMs - anchorTimestampMs) / MILLIS_PER_SECOND
        if (!dtAnchorSec.isFinite() || dtAnchorSec <= 0.0 || dtAnchorSec > MAX_ANCHOR_SPAN_SEC) {
            setAnchor(lat, lon, elevationMeters, timestampMs, wheelDistanceMeters)
            updatePrevTick(lat, lon, elevationMeters, timestampMs, wheelDistanceMeters)
            return null
        }
        val wheelFresh = wheelDistanceMeters > lastObservedWheelDistanceMeters + WHEEL_EPSILON_METERS
        val gnssStep = computeDistance3dMeters(
            prevTickLat, prevTickLon, lat, lon, prevTickElevationMeters, elevationMeters
        )
        val gnssFresh = gnssStep.isFinite() && gnssStep > MIN_GNSS_FRESH_MOVE_METERS
        if (!wheelFresh) {
            wheelStallTicks++
            updatePrevTick(lat, lon, elevationMeters, timestampMs, wheelDistanceMeters)
            if (wheelStallTicks > MAX_STALL_TICKS) clearAnchorAndStalls()
            return null
        }
        if (!gnssFresh) {
            gnssStallTicks++
            updatePrevTick(lat, lon, elevationMeters, timestampMs, wheelDistanceMeters)
            if (gnssStallTicks > MAX_STALL_TICKS) clearAnchorAndStalls()
            return null
        }
        val wheelDelta = wheelDistanceMeters - anchorWheelDistanceMeters
        val dist3d = computeDistance3dMeters(anchorLat, anchorLon, lat, lon, anchorElevationMeters, elevationMeters)
        setAnchor(lat, lon, elevationMeters, timestampMs, wheelDistanceMeters)
        updatePrevTick(lat, lon, elevationMeters, timestampMs, wheelDistanceMeters)
        return if (wheelDelta > 0.0 && isPlausibleTelemetryStep(dist3d, dtAnchorSec)) {
            onGatedStepWithAccuracy(dist3d, wheelDelta / calibrationFactorMeters, accuracyMeters)
        } else null
    }

    /** Ingests a pre-gated or simulated differential step (`IF-SWE-03`). */
    fun onGatedStep(dist3dMeters: Double, wheelRevDelta: Double): TpmsAlertResult? =
        onGatedStepWithAccuracy(dist3dMeters, wheelRevDelta, DEFAULT_STEP_ACCURACY_METERS)

    internal fun onGatedStepWithAccuracy(
        dist3dMeters: Double, wheelRevDelta: Double, accuracyMeters: Double
    ): TpmsAlertResult? {
        if (!isPositiveFinite(dist3dMeters) || !isPositiveFinite(wheelRevDelta)) return null
        val safeAcc = if (accuracyMeters.isFinite() && accuracyMeters >= 0.0) {
            accuracyMeters.coerceAtLeast(ACCURACY_WEIGHT_FLOOR_METERS)
        } else DEFAULT_STEP_ACCURACY_METERS
        return when {
            !isStartLocked -> accumulateCalibrationPhase(dist3dMeters, wheelRevDelta, safeAcc)
            !isBaselineCalibrated -> null
            else -> evaluateDisjointBlockPhase(dist3dMeters, wheelRevDelta)
        }
    }

    private fun accumulateCalibrationPhase(
        dist3dMeters: Double, wheelRevDelta: Double, stepAccMeters: Double
    ): TpmsAlertResult? {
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
                    currentBlockAccDistSum += remainingDist * stepAccMeters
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
                val blockAccSum = currentBlockAccDistSum + takeDist * stepAccMeters
                currentBlockDistanceMeters = 0.0; currentBlockRevolutions = 0.0; currentBlockAccDistSum = 0.0
                slicesThisCall++
                val meanAcc = (blockAccSum / blockDist).coerceAtLeast(ACCURACY_WEIGHT_FLOOR_METERS)
                alert = onCompletedCalibrationBlock(blockDist, blockRevs, 1.0 / (meanAcc * meanAcc))
                keepSlicing = nextDist < remainingDist && nextDist > 0.0 && nextRevs > 0.0
                remainingDist = nextDist; remainingRevs = nextRevs
            }
        }
        return alert
    }

    private fun onCompletedCalibrationBlock(
        blockDist: Double, blockRevs: Double, blockWeight: Double
    ): TpmsAlertResult? {
        val blockCirc = if (isPositiveFinite(blockDist) && isPositiveFinite(blockRevs)) {
            blockDist / blockRevs
        } else Double.NaN
        if (!isValidCircumference(blockCirc) || !isPositiveFinite(blockWeight)) return null
        calibrationBlocks[calibrationRingWriteIndex] = blockCirc
        calibrationBlockWeights[calibrationRingWriteIndex] = blockWeight
        calibrationRingWriteIndex = (calibrationRingWriteIndex + 1) % MAX_CALIBRATION_BLOCKS
        totalCalibrationBlocksCompleted++
        if (calibrationBlockCount < MAX_CALIBRATION_BLOCKS) calibrationBlockCount++
        else if (restoredCarryOverCount > 0) restoredCarryOverCount--
        return if (calibrationBlockCount >= 2) evaluateCalibrationConfidence() else null
    }

    private fun evaluateCalibrationConfidence(allowLock: Boolean = true): TpmsAlertResult? {
        val n = calibrationBlockCount
        val weights = computeEffectiveBlockWeights(n)
        var sumW = 0.0; var sumW2 = 0.0; var sumWC = 0.0
        for (i in 0 until n) {
            val w = weights[i]
            sumW += w; sumW2 += w * w; sumWC += w * calibrationBlocks[i]
        }
        val denom = sumW * sumW - sumW2
        val mean = if (sumW > 0.0 && denom > WEIGHT_DENOM_EPSILON) sumWC / sumW else Double.NaN
        var alert: TpmsAlertResult? = null
        if (isValidCircumference(mean)) {
            var weightedSumSq = 0.0
            for (i in 0 until n) { val diff = calibrationBlocks[i] - mean; weightedSumSq += weights[i] * diff * diff }
            val nEff = (sumW * sumW) / sumW2
            val df = (floor(nEff + DF_EPSILON).toInt() - 1).coerceAtLeast(1)
            val halfWidth = studentTCrit95(df) * sqrt((sumW2 / (sumW * denom)) * weightedSumSq)
            val relHalfWidth = halfWidth / mean
            calibrationCiHalfWidthMeters = halfWidth; calibrationCiRelativeHalfWidth = relHalfWidth
            val isMature = n >= MIN_MATURE_CALIBRATION_BLOCKS && nEff >= MIN_MATURE_EFFECTIVE_BLOCKS
            val maxCiRatio = if (isMature) {
                MAX_MATURE_CALIBRATION_CI_HALF_WIDTH_RATIO
            } else MAX_CALIBRATION_CI_HALF_WIDTH_RATIO
            val ciConverged = n >= MIN_CALIBRATION_BLOCKS && nEff >= MIN_EFFECTIVE_CALIBRATION_BLOCKS &&
                relHalfWidth.isFinite() && relHalfWidth <= maxCiRatio
            if (allowLock && ciConverged && isCalibrationWindowStationary(n, weights, sumW, mean, isMature)) {
                startCircumferenceMeters = mean; isStartLocked = true
                alert = evaluateLowPressureAlert()
            }
        }
        return alert
    }
    private fun isCalibrationWindowStationary(
        n: Int, weights: DoubleArray, sumW: Double, mean: Double, isMature: Boolean
    ): Boolean {
        val oldestIdx = if (n < MAX_CALIBRATION_BLOCKS) 0 else calibrationRingWriteIndex
        val half = n / 2
        var sumWk = 0.0; var sumW1 = 0.0; var sumWC1 = 0.0; var sumW2 = 0.0; var sumWC2 = 0.0
        for (k in 0 until n) {
            val idx = (oldestIdx + k) % MAX_CALIBRATION_BLOCKS
            val w = weights[idx]; val c = calibrationBlocks[idx]
            sumWk += w * k
            if (k < half) { sumW1 += w; sumWC1 += w * c } else { sumW2 += w; sumWC2 += w * c }
        }
        val kBar = sumWk / sumW
        var cov = 0.0; var varK = 0.0
        for (k in 0 until n) {
            val idx = (oldestIdx + k) % MAX_CALIBRATION_BLOCKS
            val dk = k - kBar; val w = weights[idx]
            cov += w * dk * (calibrationBlocks[idx] - mean); varK += w * dk * dk
        }
        val olsDrift = if (varK > WEIGHT_DENOM_EPSILON) abs((cov / varK) * (n - 1)) / mean else 0.0
        val halfDrift = if (sumW1 > WEIGHT_DENOM_EPSILON && sumW2 > WEIGHT_DENOM_EPSILON) {
            abs((sumWC2 / sumW2) - (sumWC1 / sumW1)) / mean
        } else 0.0
        val maxOls = if (isMature) MAX_MATURE_TREND_DRIFT_RATIO else MAX_EARLY_TREND_DRIFT_RATIO
        val maxHalf = if (isMature) MAX_MATURE_HALF_DRIFT_RATIO else MAX_EARLY_HALF_DRIFT_RATIO
        return olsDrift <= maxOls && halfDrift <= maxHalf
    }
    private fun computeEffectiveBlockWeights(n: Int): DoubleArray {
        val weights = DoubleArray(n) { calibrationBlockWeights[it] }
        if (n >= MIN_HUBER_BLOCKS) {
            val sortedBlocks = DoubleArray(n) { calibrationBlocks[it] }.apply { sort() }
            val median = computeSortedMedian(sortedBlocks)
            val absDevs = DoubleArray(n) { abs(calibrationBlocks[it] - median) }.apply { sort() }
            val mad = computeSortedMedian(absDevs)
            val iqr = sortedBlocks[(UPPER_QUARTILE_NUM * n) / QUARTILE_DENOM] - sortedBlocks[n / QUARTILE_DENOM]
            val sigmaRob = maxOf(HUBER_MAD_TO_SIGMA * mad, iqr / HUBER_IQR_TO_SIGMA, HUBER_SIGMA_FLOOR_RATIO * median)
            val k = HUBER_K_SIGMA * sigmaRob
            for (i in 0 until n) {
                val residual = abs(calibrationBlocks[i] - median)
                if (residual > k) { val ratio = k / residual; weights[i] *= ratio * ratio }
            }
        }
        return weights
    }

    private fun computeSortedMedian(sorted: DoubleArray): Double {
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * MEDIAN_HALF_SCALE
    }

    private fun evaluateLowPressureAlert(): TpmsAlertResult? {
        var alert: TpmsAlertResult? = null
        if (isBaselineCalibrated && !lowPressureAlertFired) {
            val driftRatio = (startCircumferenceMeters / baselineCircumferenceMeters) - 1.0
            if (driftRatio <= -LOW_PRESSURE_THRESHOLD_RATIO) {
                lowPressureAlertFired = true
                alert = TpmsAlertResult.LowPressure(
                    dropPercentage = abs(driftRatio) * PERCENT_SCALE,
                    currentCircumferenceMm = (startCircumferenceMeters * MILLIMETERS_PER_METER).roundToInt(),
                    baselineCircumferenceMm = (baselineCircumferenceMeters * MILLIMETERS_PER_METER).roundToInt()
                )
            }
        }
        return alert
    }

    private fun evaluateDisjointBlockPhase(dist3dMeters: Double, wheelRevDelta: Double): TpmsAlertResult? {
        var remainingDist = dist3dMeters
        var remainingRevs = wheelRevDelta
        var slicesThisCall = 0
        var keepSlicing = !slowPunctureAlertFired
        var alert: TpmsAlertResult? = null
        while (keepSlicing && !slowPunctureAlertFired) {
            val needed = PHASE2_BLOCK_DISTANCE_METERS - phase2BlockDistanceMeters
            val hasPositive = remainingDist > 0.0 && remainingRevs > 0.0
            if (!hasPositive || remainingDist + BLOCK_DISTANCE_EPSILON < needed) {
                if (hasPositive) {
                    phase2BlockDistanceMeters += remainingDist
                    phase2BlockRevolutions += remainingRevs
                }
                keepSlicing = false
            } else if (slicesThisCall >= MAX_SLICES_PER_STEP) {
                keepSlicing = false
            } else {
                val takeDist = needed.coerceAtMost(remainingDist)
                val takeRevs = remainingRevs * (takeDist / remainingDist)
                val nextDist = (remainingDist - takeDist).coerceAtLeast(0.0)
                val nextRevs = (remainingRevs - takeRevs).coerceAtLeast(0.0)
                val blockDist = phase2BlockDistanceMeters + takeDist
                val blockRevs = phase2BlockRevolutions + takeRevs
                phase2BlockDistanceMeters = 0.0; phase2BlockRevolutions = 0.0
                slicesThisCall++
                alert = onCompletedPhase2Block(blockDist, blockRevs)
                keepSlicing = nextDist < remainingDist && nextDist > 0.0 && nextRevs > 0.0
                remainingDist = nextDist; remainingRevs = nextRevs
            }
        }
        return alert
    }

    private fun onCompletedPhase2Block(blockDist: Double, blockRevs: Double): TpmsAlertResult? {
        val blockCirc = if (isPositiveFinite(blockDist) && isPositiveFinite(blockRevs)) {
            blockDist / blockRevs
        } else Double.NaN
        var alert: TpmsAlertResult? = null
        if (isValidCircumference(blockCirc) && isPositiveFinite(startCircumferenceMeters)) {
            phase2BlocksEvaluated++
            val relativeDrop = (startCircumferenceMeters - blockCirc) / startCircumferenceMeters
            val stepIncrement = (relativeDrop - CUSUM_SLACK).coerceAtMost(MAX_CUSUM_STEP_INCREMENT)
            cusumAccumulator = (cusumAccumulator + stepIncrement).coerceAtLeast(0.0)
            if (!slowPunctureAlertFired && cusumAccumulator >= CUSUM_THRESHOLD) {
                slowPunctureAlertFired = true
                alert = TpmsAlertResult.SlowPuncture(
                    dropPercentage = relativeDrop * PERCENT_SCALE,
                    currentCircumferenceMm = (blockCirc * MILLIMETERS_PER_METER).roundToInt(),
                    startCircumferenceMm = (startCircumferenceMeters * MILLIMETERS_PER_METER).roundToInt()
                )
            }
        }
        return alert
    }

    @Suppress("LongParameterList")
    private fun evaluateStraightLineGate(
        hasGyroYaw: Boolean, yawRateRadPerSec: Double?, bearingDeg: Double,
        dtPrevSec: Double, timingOk: Boolean, timestampMs: Long
    ): Boolean {
        val straight: Boolean
        if (hasGyroYaw && yawRateRadPerSec != null) {
            clearSmoothedBearing()
            straight = evaluateSignedGyroYawWindow(yawRateRadPerSec, timestampMs)
        } else {
            clearYawWindow()
            val rad = Math.toRadians(bearingDeg)
            val cRaw = cos(rad); val sRaw = sin(rad)
            val canAdvance = hasSmoothedBearing && timingOk && isPositiveFinite(dtPrevSec)
            if (!canAdvance) {
                smoothedBearingCos = cRaw; smoothedBearingSin = sRaw
                prevSmoothedBearingDeg = normalizeDeg(bearingDeg); prevRawBearingDeg = prevSmoothedBearingDeg
                hasSmoothedBearing = true
                straight = true
            } else {
                val normBearing = normalizeDeg(bearingDeg)
                val rawRate = angularDiffDeg(normBearing, prevRawBearingDeg) / dtPrevSec
                val nextC = (1.0 - BEARING_EMA_ALPHA) * smoothedBearingCos + BEARING_EMA_ALPHA * cRaw
                val nextS = (1.0 - BEARING_EMA_ALPHA) * smoothedBearingSin + BEARING_EMA_ALPHA * sRaw
                val smoothedDeg = normalizeDeg(Math.toDegrees(atan2(nextS, nextC)))
                val smoothedRate = angularDiffDeg(smoothedDeg, prevSmoothedBearingDeg) / dtPrevSec
                smoothedBearingCos = nextC; smoothedBearingSin = nextS
                prevSmoothedBearingDeg = smoothedDeg; prevRawBearingDeg = normBearing
                straight = rawRate < SHARP_TURN_RAW_BEARING_RATE_DEG_PER_SEC &&
                    smoothedRate < MAX_BEARING_RATE_DEG_PER_SEC
            }
        }
        return straight
    }

    private fun evaluateSignedGyroYawWindow(yawRateRadPerSec: Double, timestampMs: Long): Boolean {
        if (abs(yawRateRadPerSec) >= SHARP_TURN_YAW_RATE_RAD_PER_SEC) {
            clearYawWindow()
            return false
        }
        if (yawWindowSize == YAW_WINDOW_CAPACITY) {
            yawWindowHead = (yawWindowHead + 1) % YAW_WINDOW_CAPACITY
            yawWindowSize--
        }
        val tail = (yawWindowHead + yawWindowSize) % YAW_WINDOW_CAPACITY
        yawWindowTs[tail] = timestampMs
        yawWindowRadps[tail] = yawRateRadPerSec
        yawWindowSize++
        while (yawWindowSize > 1 && timestampMs - yawWindowTs[yawWindowHead] > YAW_WINDOW_MS) {
            yawWindowHead = (yawWindowHead + 1) % YAW_WINDOW_CAPACITY; yawWindowSize--
        }
        var sum = 0.0
        for (i in 0 until yawWindowSize) sum += yawWindowRadps[(yawWindowHead + i) % YAW_WINDOW_CAPACITY]
        return abs(sum / yawWindowSize) < MAX_YAW_RATE_RAD_PER_SEC
    }
    private fun clearYawWindow() { yawWindowHead = 0; yawWindowSize = 0 }

    private fun setAnchor(lat: Double, lon: Double, elev: Double?, ts: Long, wheelDist: Double) {
        hasAnchor = true; anchorLat = lat; anchorLon = lon; anchorElevationMeters = elev
        anchorTimestampMs = ts; anchorWheelDistanceMeters = wheelDist
        wheelStallTicks = 0; gnssStallTicks = 0
    }

    private fun updatePrevTick(lat: Double, lon: Double, elev: Double?, ts: Long, wheelDist: Double) {
        hasPrevTick = true; prevTickLat = lat; prevTickLon = lon; prevTickElevationMeters = elev
        prevTickTimestampMs = ts; lastObservedWheelDistanceMeters = wheelDist
    }

    private fun clearAnchorAndStalls() {
        hasAnchor = false; anchorLat = 0.0; anchorLon = 0.0; anchorElevationMeters = null
        anchorTimestampMs = 0L; anchorWheelDistanceMeters = 0.0; wheelStallTicks = 0; gnssStallTicks = 0
    }

    private fun clearSmoothedBearing() {
        hasSmoothedBearing = false; smoothedBearingCos = 0.0; smoothedBearingSin = 0.0
        prevSmoothedBearingDeg = 0.0; prevRawBearingDeg = 0.0
    }

    private fun areGnssInputsValid(
        lat: Double, lon: Double, bearingDeg: Double, accuracyMeters: Double, hasGyroYaw: Boolean
    ): Boolean = lat.isFinite() && lon.isFinite() && (hasGyroYaw || bearingDeg.isFinite()) &&
        accuracyMeters.isFinite() && accuracyMeters >= 0.0

    private fun areMotionInputsValid(
        speedMps: Double, elev: Double?, wheelDist: Double, calib: Double
    ): Boolean = speedMps.isFinite() && wheelDist.isFinite() && calib.isFinite() && calib > 0.0 &&
        (elev == null || elev.isFinite())

    private fun isPlausibleTelemetryStep(dist3d: Double, dtSec: Double): Boolean =
        isPositiveFinite(dist3d) && dist3d < CALIBRATION_BLOCK_DISTANCE_METERS &&
            (dist3d / dtSec) <= MAX_PLAUSIBLE_SPEED_MPS

    private fun computeDistance3dMeters(
        lat1: Double, lon1: Double, lat2: Double, lon2: Double, elev1: Double?, elev2: Double?
    ): Double {
        val dist2d = GeoUtils.haversineDistanceMeters(lat1, lon1, lat2, lon2)
        return if (elev1 != null && elev2 != null) {
            val dh = elev2 - elev1; sqrt(dist2d * dist2d + dh * dh)
        } else dist2d
    }

    private fun normalizeDeg(deg: Double): Double = ((deg % FULL_CIRCLE_DEG) + FULL_CIRCLE_DEG) % FULL_CIRCLE_DEG

    private fun angularDiffDeg(a: Double, b: Double): Double =
        abs((((a - b) % FULL_CIRCLE_DEG) + HALF_CIRCLE_OFFSET_DEG) % FULL_CIRCLE_DEG - HALF_CIRCLE_DEG)

    private fun isPositiveFinite(value: Double): Boolean = value.isFinite() && value > 0.0

    private fun isValidCircumference(value: Double): Boolean =
        value.isFinite() && value in MIN_VALID_CIRCUMFERENCE_METERS..MAX_VALID_CIRCUMFERENCE_METERS
}
