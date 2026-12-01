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

import com.atrainingtracker.trainingtracker.database.WheelPosition
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * GPS-Free Dual-Wheel Indirect Tire Pressure Monitoring System (iTPMS) Estimator
 * (`REQ-SEN-030.1`, `REQ-SEN-036.2`, `REQ-SEN-037`, `ATT-7753`, `ATT-9948`, `ATT-9949`).
 *
 * Evaluates revolution ratio `rho = deltaN_rear / deltaN_front = C_front / C_rear` across FRONT and REAR
 * wheel speed sensors using synchronized both-fresh delta conservation, pooled within-segment Reduced Major
 * Axis (symmetric) slope `sqrt(S_yy / S_xx)`, and disjoint-block one-sided CUSUM gated on finite low
 * yaw-rate (`|omega_z| < 5.0 deg/s`) and forward speed (`v >= 3.0 m/s`).
 */
class DualWheelTpmsEstimator {

    companion object {
        const val MAX_YAW_RATE_DEG_PER_SEC = 5.0
        val MAX_YAW_RATE_RAD_PER_SEC = Math.toRadians(MAX_YAW_RATE_DEG_PER_SEC) // ~0.0873 rad/s
        const val MIN_SPEED_MPS = 3.0 // 10.8 km/h
        const val LOCK_DISTANCE_METERS = 800.0
        const val WINDOW_DISTANCE_METERS = 500.0
        const val MIN_WINDOW_DISTANCE_METERS = 500.0
        const val MIN_LOCK_SXX = 600_000.0
        const val MIN_BLOCK_SXX = 300_000.0
        const val MIN_SXX_STEP_COUNT = 10
        const val MAX_SINGLE_WHEEL_STALL_TICKS = 5
        const val PUNCTURE_THRESHOLD_RATIO = 0.015 // 1.5% sustained ratio drop reference
        const val CUSUM_SLACK_RATIO = 0.008 // 0.8% slack absorbing ±1–2 rev jitter
        const val CUSUM_THRESHOLD = 0.018 // 1.8% disjoint-block cumulative drift trigger
        const val DEFAULT_WHEEL_CIRCUMFERENCE_METERS = 2.105
        private const val MIN_VARIANCE_EPSILON = 1e-9
        private const val PERCENT_SCALE = 100.0
    }

    sealed interface DualWheelTpmsAlert {
        val dropPercentage: Double
        val position: WheelPosition

        data class RearPuncture(override val dropPercentage: Double) : DualWheelTpmsAlert {
            override val position: WheelPosition = WheelPosition.REAR
        }

        data class FrontPuncture(override val dropPercentage: Double) : DualWheelTpmsAlert {
            override val position: WheelPosition = WheelPosition.FRONT
        }
    }

    /** O(1) pooled within-segment Reduced Major Axis (symmetric) slope estimator (`REQ-SEN-037.2`). */
    private class PooledSymmetricSlope {
        var totalDistanceMeters: Double = 0.0; private set
        var totalRevsFront: Double = 0.0; private set
        var totalRevsRear: Double = 0.0; private set
        var totalSteps: Int = 0; private set
        private var totalSxx: Double = 0.0
        private var totalSyy: Double = 0.0
        private var segN: Int = 0
        private var segX: Double = 0.0
        private var segY: Double = 0.0
        private var segSumX: Double = 0.0
        private var segSumY: Double = 0.0
        private var segSumXX: Double = 0.0
        private var segSumYY: Double = 0.0

        fun reset() {
            totalDistanceMeters = 0.0; totalRevsFront = 0.0; totalRevsRear = 0.0; totalSteps = 0
            totalSxx = 0.0; totalSyy = 0.0
            resetSegment()
        }

        fun flushSegment() {
            if (segN >= 2) {
                totalSxx += activeSxx()
                totalSyy += activeSyy()
            }
            resetSegment()
        }

        fun addStep(distanceMeters: Double, deltaRevsFront: Double, deltaRevsRear: Double) {
            if (segN == 0) segN = 1 // Include synchronized anchor origin (0.0, 0.0)
            totalDistanceMeters += distanceMeters
            totalRevsFront += deltaRevsFront
            totalRevsRear += deltaRevsRear
            totalSteps += 1
            segX += deltaRevsFront
            segY += deltaRevsRear
            segN += 1
            segSumX += segX; segSumY += segY
            segSumXX += segX * segX; segSumYY += segY * segY
        }

        fun currentSxx(): Double = totalSxx + activeSxx()

        fun estimateSlope(): Double {
            val sxx = currentSxx()
            val syy = totalSyy + activeSyy()
            if (sxx > MIN_VARIANCE_EPSILON && syy > MIN_VARIANCE_EPSILON) {
                val rma = sqrt(syy / sxx)
                if (rma.isFinite() && rma > 0.0) return rma
            }
            return if (totalRevsFront > 0.0) totalRevsRear / totalRevsFront else Double.NaN
        }

        private fun activeSxx(): Double =
            if (segN >= 2) (segSumXX - (segSumX * segSumX) / segN).coerceAtLeast(0.0) else 0.0

        private fun activeSyy(): Double =
            if (segN >= 2) (segSumYY - (segSumY * segSumY) / segN).coerceAtLeast(0.0) else 0.0

        private fun resetSegment() {
            segN = 0; segX = 0.0; segY = 0.0
            segSumX = 0.0; segSumY = 0.0; segSumXX = 0.0; segSumYY = 0.0
        }
    }

    // Calibration readiness gate (REQ-SEN-036.2, ATT-9948); preserved across resetSession().
    var isCalibrated: Boolean = true

    // Synchronized cumulative telemetry state (REQ-SEN-037.1)
    private var lastObservedFrontMeters: Double? = null
    private var lastObservedRearMeters: Double? = null
    private var anchorFrontMeters: Double? = null
    private var anchorRearMeters: Double? = null
    private var frontStallTicks: Int = 0
    private var rearStallTicks: Int = 0

    // Baseline lock & disjoint live block estimators (REQ-SEN-037.2)
    private val lockEstimator = PooledSymmetricSlope()
    private val blockEstimator = PooledSymmetricSlope()

    var isStartLocked: Boolean = false; private set
    var startRatio: Double = 1.0; private set
    val startGatedDistanceMeters: Double get() = lockEstimator.totalDistanceMeters
    val slidingDistanceMeters: Double get() = blockEstimator.totalDistanceMeters

    // Disjoint-block CUSUM detector state
    private var lastEvaluatedRatio: Double? = null
    private var cusumRear: Double = 0.0
    private var cusumFront: Double = 0.0
    var rearAlertFired: Boolean = false; private set
    var frontAlertFired: Boolean = false; private set

    val currentRatio: Double
        get() {
            if (blockEstimator.totalRevsFront > 0.0) {
                val live = blockEstimator.estimateSlope()
                if (live.isFinite() && live > 0.0) return live
            }
            return lastEvaluatedRatio ?: startRatio
        }

    /** Resets session accumulators and detector states while preserving [isCalibrated] (`REQ-SEN-036.2`). */
    fun resetSession() {
        lastObservedFrontMeters = null; lastObservedRearMeters = null
        anchorFrontMeters = null; anchorRearMeters = null
        frontStallTicks = 0; rearStallTicks = 0
        lockEstimator.reset(); blockEstimator.reset()
        isStartLocked = false; startRatio = 1.0; lastEvaluatedRatio = null
        cusumRear = 0.0; cusumFront = 0.0
        rearAlertFired = false; frontAlertFired = false
    }

    /**
     * Flushes the active segment and clears anchors, stalls, and last-observed distances without
     * wiping baseline lock or CUSUM state (`REQ-SEN-037.1`).
     */
    fun breakSegment() {
        breakSegmentAndClearAnchors()
        lastObservedFrontMeters = null
        lastObservedRearMeters = null
    }

    /**
     * Ingests a differential step of front and rear revolutions (`REQ-SEN-037.2`).
     * Non-finite inputs or gate violations flush the active segment cleanly and return `null`.
     */
    fun processStep(
        deltaRevsFront: Double,
        deltaRevsRear: Double,
        speedMps: Double,
        yawRateRadPerSec: Double?,
        stepDistanceMeters: Double = ((deltaRevsFront + deltaRevsRear) / 2.0) * DEFAULT_WHEEL_CIRCUMFERENCE_METERS
    ): DualWheelTpmsAlert? {
        val inputsValid = isTelemetryGatePass(speedMps, yawRateRadPerSec) &&
            isPositiveFinite(deltaRevsFront) &&
            isPositiveFinite(deltaRevsRear) &&
            isPositiveFinite(stepDistanceMeters)
        if (!inputsValid) {
            flushActiveSegment()
            return null
        }

        var alert: DualWheelTpmsAlert? = null
        if (!isStartLocked) {
            lockEstimator.addStep(stepDistanceMeters, deltaRevsFront, deltaRevsRear)
            if (isEstimatorReady(lockEstimator, LOCK_DISTANCE_METERS, MIN_LOCK_SXX)) {
                val candidateRatio = lockEstimator.estimateSlope()
                if (isPositiveFinite(candidateRatio)) {
                    startRatio = candidateRatio
                    isStartLocked = true
                }
            }
        } else {
            blockEstimator.addStep(stepDistanceMeters, deltaRevsFront, deltaRevsRear)
            if (isEstimatorReady(blockEstimator, WINDOW_DISTANCE_METERS, MIN_BLOCK_SXX)) {
                alert = evaluateCompletedBlock()
            }
        }
        return alert
    }

    /**
     * Ingests cumulative telemetry from front and rear wheel sensors with synchronized both-fresh
     * revolution conservation (`REQ-SEN-037.1`) and safe nullable yaw-rate gating (`REQ-SEN-037.3`).
     */
    fun processTelemetry(
        frontDistanceMeters: Double,
        rearDistanceMeters: Double,
        speedMps: Double,
        yawRateRadPerSec: Double?,
        frontCalibrationMeters: Double = DEFAULT_WHEEL_CIRCUMFERENCE_METERS,
        rearCalibrationMeters: Double = DEFAULT_WHEEL_CIRCUMFERENCE_METERS
    ): DualWheelTpmsAlert? {
        val inputsValid = frontDistanceMeters.isFinite() && rearDistanceMeters.isFinite() &&
            isPositiveFinite(frontCalibrationMeters) && isPositiveFinite(rearCalibrationMeters)
        if (!inputsValid) {
            breakSegmentAndClearAnchors()
            return null
        }

        val prevObsFront = lastObservedFrontMeters
        val prevObsRear = lastObservedRearMeters
        lastObservedFrontMeters = frontDistanceMeters
        lastObservedRearMeters = rearDistanceMeters

        var alert: DualWheelTpmsAlert? = null
        if (!isTelemetryGatePass(speedMps, yawRateRadPerSec)) {
            breakSegmentAndClearAnchors()
        } else if (prevObsFront != null && prevObsRear != null) {
            if (frontDistanceMeters < prevObsFront || rearDistanceMeters < prevObsRear) {
                breakSegmentAndClearAnchors()
            } else {
                val aFront = anchorFrontMeters
                val aRear = anchorRearMeters
                val consumed = tryConsumeAnchoredDeltas(
                    frontDistanceMeters, rearDistanceMeters,
                    frontDistanceMeters > prevObsFront, rearDistanceMeters > prevObsRear
                )
                if (consumed && aFront != null && aRear != null) {
                    val dFrontDist = frontDistanceMeters - aFront
                    val dRearDist = rearDistanceMeters - aRear
                    alert = processStep(
                        deltaRevsFront = dFrontDist / frontCalibrationMeters,
                        deltaRevsRear = dRearDist / rearCalibrationMeters,
                        speedMps = speedMps,
                        yawRateRadPerSec = yawRateRadPerSec,
                        stepDistanceMeters = (dFrontDist + dRearDist) / 2.0
                    )
                }
            }
        }
        return alert
    }

    private fun tryConsumeAnchoredDeltas(
        frontDist: Double,
        rearDist: Double,
        frontFresh: Boolean,
        rearFresh: Boolean
    ): Boolean {
        val aFront = anchorFrontMeters
        val aRear = anchorRearMeters
        var consumed = false
        if (aFront == null || aRear == null) {
            if (frontFresh && rearFresh) {
                anchorFrontMeters = frontDist; anchorRearMeters = rearDist
                frontStallTicks = 0; rearStallTicks = 0
            }
        } else if (!frontFresh || !rearFresh) {
            updateStallCounters(frontFresh, rearFresh)
        } else {
            frontStallTicks = 0; rearStallTicks = 0
            anchorFrontMeters = frontDist; anchorRearMeters = rearDist
            consumed = (frontDist - aFront) > 0.0 && (rearDist - aRear) > 0.0
        }
        return consumed
    }

    private fun updateStallCounters(frontFresh: Boolean, rearFresh: Boolean) {
        frontStallTicks = if (frontFresh) 0 else frontStallTicks + 1
        rearStallTicks = if (rearFresh) 0 else rearStallTicks + 1
        if (frontStallTicks > MAX_SINGLE_WHEEL_STALL_TICKS || rearStallTicks > MAX_SINGLE_WHEEL_STALL_TICKS) {
            breakSegmentAndClearAnchors()
        }
    }

    private fun evaluateCompletedBlock(): DualWheelTpmsAlert? {
        val liveRatio = blockEstimator.estimateSlope()
        blockEstimator.reset()
        if (!isPositiveFinite(liveRatio) || !isPositiveFinite(startRatio)) return null
        lastEvaluatedRatio = liveRatio
        val delta = (liveRatio - startRatio) / startRatio

        cusumRear = (cusumRear + (delta - CUSUM_SLACK_RATIO)).coerceAtLeast(0.0)
        var alert: DualWheelTpmsAlert? = null
        if (!rearAlertFired && cusumRear >= CUSUM_THRESHOLD) {
            rearAlertFired = true
            alert = DualWheelTpmsAlert.RearPuncture(dropPercentage = abs(delta) * PERCENT_SCALE)
        } else {
            cusumFront = (cusumFront + ((-delta) - CUSUM_SLACK_RATIO)).coerceAtLeast(0.0)
            if (!frontAlertFired && cusumFront >= CUSUM_THRESHOLD) {
                frontAlertFired = true
                alert = DualWheelTpmsAlert.FrontPuncture(dropPercentage = abs(delta) * PERCENT_SCALE)
            }
        }
        return alert
    }

    private fun isPositiveFinite(value: Double): Boolean = value.isFinite() && value > 0.0

    private fun isTelemetryGatePass(speedMps: Double, yawRateRadPerSec: Double?): Boolean =
        isCalibrated && speedMps.isFinite() && speedMps >= MIN_SPEED_MPS &&
            yawRateRadPerSec != null && yawRateRadPerSec.isFinite() &&
            abs(yawRateRadPerSec) < MAX_YAW_RATE_RAD_PER_SEC

    private fun isEstimatorReady(est: PooledSymmetricSlope, minDistanceMeters: Double, minSxx: Double): Boolean =
        est.totalDistanceMeters >= minDistanceMeters && est.totalRevsFront > 0.0 &&
            (est.totalSteps < MIN_SXX_STEP_COUNT || est.currentSxx() >= minSxx)

    private fun flushActiveSegment() {
        (if (isStartLocked) blockEstimator else lockEstimator).flushSegment()
    }

    private fun breakSegmentAndClearAnchors() {
        flushActiveSegment()
        anchorFrontMeters = null; anchorRearMeters = null
        frontStallTicks = 0; rearStallTicks = 0
    }
}
