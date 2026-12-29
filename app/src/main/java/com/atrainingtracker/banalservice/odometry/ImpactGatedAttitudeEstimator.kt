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

package com.atrainingtracker.banalservice.odometry

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin, zero-allocation, magnetometer-free 50-Hz 3D gyro quaternion integrator with
 * impact-gated tilt-only gravity leveling, stillness-gated 3-axis gyro bias calibration, and
 * dual-chart holonomy-free swing-twist world yaw-rate extraction (`REQ-FIL-082`, `ATT-10462`).
 *
 * Lock discipline: leaf `@Synchronized` monitor strictly at Level 2 (never acquires EKF, carriage,
 * device, or vertical locks; zero callbacks; zero Android framework dependencies).
 */
@Suppress("MagicNumber", "ReturnCount")
class ImpactGatedAttitudeEstimator {

    companion object {
        const val GRAVITY_STANDARD_MPS2 = 9.80665
        const val INIT_ACC_MIN_MPS2 = 5.0; const val INIT_ACC_MAX_MPS2 = 15.0
        const val ACC_GATE_MIN_MPS2 = 8.6; const val ACC_GATE_MAX_MPS2 = 11.1
        const val TILT_KP_RAD_PER_SEC = 0.04
        const val QUIET_GYRO_MAX_RAD_PER_SEC = 0.04; const val QUIET_ACC_TOLERANCE_MPS2 = 0.3
        const val QUIET_GYRO_DELTA_MAX_RAD_PER_SEC = 0.008; const val QUIET_MIN_DURATION_SEC = 3.0
        const val BIAS_EMA_TAU_SEC = 30.0; const val BIAS_EMA_MAX_ALPHA = 0.05
        const val MAX_BIAS_RAD_PER_SEC = 0.03
        const val MIN_DT_SEC = 0.0001; const val MAX_DT_SEC = 0.5
        const val ACC_STALENESS_MS = 500L; const val GYRO_GAP_MS = 500L
        const val CHART_HYSTERESIS_VZ = 0.707; const val POLE_NORM_SQ_FLOOR = 1e-4
        const val HIGH_SWING_GYRO_NOISE_SCALE_THRESHOLD = 25.0
        const val HIGH_SWING_DAMPING_TAU_SEC = 0.50
        private const val SMALL_ANGLE_THRESHOLD_RAD = 1e-8; private const val NORM_SQ_EPSILON = 1e-12
        private const val ANTIPODAL_Z_THRESHOLD = -0.999999; private const val TWO_PI = 2.0 * PI

        /**
         * Resolves the conservative zero-bias yaw-rate low-pass damping time constant (`0.50 s`)
         * for high-swing limb-mounted carriage modes (`gyroNoiseScale >= 25.0`:
         * [PhoneCarriageMode.RUN_HANDHELD], [PhoneCarriageMode.RUN_BICEP_ARM], and
         * [PhoneCarriageMode.BIKE_FRONT_POCKET]; `0.0` otherwise). Trades a ~0.5 s transient
         * turn phase lag for zero steady-state bias and strong cyclic arm/thigh oscillation damping.
         */
        @JvmStatic
        fun resolveSwingDampingTauSec(mode: PhoneCarriageMode): Double =
            if (mode.profile.gyroNoiseScale >= HIGH_SWING_GYRO_NOISE_SCALE_THRESHOLD) {
                HIGH_SWING_DAMPING_TAU_SEC
            } else 0.0
    }

    private var qx = 0.0; private var qy = 0.0; private var qz = 0.0; private var qw = 1.0
    private var initialized = false; private var useSouthChart = false; private var awaitAccAfterResume = false
    private var lastAx = 0.0; private var lastAy = 0.0; private var lastAz = 0.0
    private var lastAccTimestampMs = Long.MIN_VALUE; private var lastGyroTimestampMs = Long.MIN_VALUE
    private var biasX = 0.0; private var biasY = 0.0; private var biasZ = 0.0
    private var quietDurationSec = 0.0; private var smoothedYawRate = 0.0
    private var prevRawWx = 0.0; private var prevRawWy = 0.0; private var prevRawWz = 0.0
    private var hasPrevRawGyro = false

    @get:Synchronized val isInitialized: Boolean get() = initialized
    @get:Synchronized internal val isUsingSouthChartForTest: Boolean get() = useSouthChart
    @get:Synchronized internal val quietDurationSecForTest: Double get() = quietDurationSec
    @get:Synchronized internal val biasXRadPerSec: Double get() = biasX
    @get:Synchronized internal val biasYRadPerSec: Double get() = biasY
    @get:Synchronized internal val biasZRadPerSec: Double get() = biasZ

    /**
     * Ingests a raw 3-axis accelerometer reading (m/s²), initializing body-to-ENU orientation via
     * shortest-arc gravity alignment on the first valid sample (`5.0 <= ||a|| <= 15.0 m/s²`).
     */
    @Synchronized
    fun ingestAccelerometer(ax: Double, ay: Double, az: Double, timestampMs: Long) {
        if (!ax.isFinite() || !ay.isFinite() || !az.isFinite()) return
        lastAx = ax; lastAy = ay; lastAz = az; lastAccTimestampMs = timestampMs
        if (initialized) return
        val aMag = sqrt(ax * ax + ay * ay + az * az)
        if (aMag !in INIT_ACC_MIN_MPS2..INIT_ACC_MAX_MPS2) return
        val invA = 1.0 / aMag
        val nx = ax * invA; val ny = ay * invA; val nz = az * invA
        if (nz <= ANTIPODAL_Z_THRESHOLD) { qx = 1.0; qy = 0.0; qz = 0.0; qw = 0.0 }
        else {
            val tx = ny; val ty = -nx; val tw = 1.0 + nz
            val invQ = 1.0 / sqrt(tx * tx + ty * ty + tw * tw)
            qx = tx * invQ; qy = ty * invQ; qz = 0.0; qw = tw * invQ
        }
        useSouthChart = (1.0 - 2.0 * (qx * qx + qy * qy)) < 0.0
        awaitAccAfterResume = false
        initialized = true
    }

    /**
     * Opportunistically seeds initial cold-start orientation from a 3- or 4-element `ROTVEC`
     * quaternion prior to valid `ACC`. Ignored once initialized or while awaiting post-resume `ACC`.
     */
    @Synchronized
    fun seedInitialRotationVector(values: FloatArray) {
        if (initialized || awaitAccAfterResume || values.size < 3) return
        val rx = values[0].toDouble(); val ry = values[1].toDouble(); val rz = values[2].toDouble()
        if (!rx.isFinite() || !ry.isFinite() || !rz.isFinite()) return
        val rw = if (values.size >= 4 && values[3].isFinite()) values[3].toDouble()
        else sqrt(max(0.0, 1.0 - (rx * rx + ry * ry + rz * rz)))
        val normSq = rx * rx + ry * ry + rz * rz + rw * rw
        if (!normSq.isFinite() || normSq <= NORM_SQ_EPSILON) return
        val inv = 1.0 / sqrt(normSq)
        qx = rx * inv; qy = ry * inv; qz = rz * inv; qw = rw * inv
        useSouthChart = (1.0 - 2.0 * (qx * qx + qy * qy)) < 0.0
        initialized = true
    }

    /**
     * Advances the 3D attitude quaternion by one gyroscope interval and returns the holonomy-free
     * dual-chart swing-twist world vertical yaw rate (rad/s), or `Double.NaN` whenever orientation
     * is uninitialized, inputs/`dtSec` are invalid, or `ACC` is missing/stale (`> 500 ms`).
     */
    @Synchronized
    fun stepGyroAndProjectYawRate(
        wx: Double, wy: Double, wz: Double, dtSec: Double, timestampMs: Long,
        swingDampingTauSec: Double = 0.0
    ): Double {
        checkGyroGapLocked(timestampMs)
        if (!isStepInputValidLocked(wx, wy, wz, dtSec, timestampMs)) {
            quietDurationSec = 0.0; hasPrevRawGyro = false; smoothedYawRate = 0.0
            return Double.NaN
        }

        val aMag = sqrt(lastAx * lastAx + lastAy * lastAy + lastAz * lastAz)
        updateStillnessBiasLocked(wx, wy, wz, aMag, dtSec)

        val cwx = wx - biasX; val cwy = wy - biasY; val cwz = wz - biasZ
        val pQx = qx; val pQy = qy; val pQz = qz; val pQw = qw
        val vx = 2.0 * (pQx * pQz - pQw * pQy)
        val vy = 2.0 * (pQy * pQz + pQw * pQx)
        val vz = 1.0 - 2.0 * (pQx * pQx + pQy * pQy)

        var ex = 0.0; var ey = 0.0; var ez = 0.0
        if (aMag in ACC_GATE_MIN_MPS2..ACC_GATE_MAX_MPS2) {
            val invA = 1.0 / aMag
            val ahx = lastAx * invA; val ahy = lastAy * invA; val ahz = lastAz * invA
            ex = TILT_KP_RAD_PER_SEC * (ahy * vz - ahz * vy)
            ey = TILT_KP_RAD_PER_SEC * (ahz * vx - ahx * vz)
            ez = TILT_KP_RAD_PER_SEC * (ahx * vy - ahy * vx)
        }
        if (!integrateQuaternionLocked((cwx + ex) * dtSec, (cwy + ey) * dtSec, (cwz + ez) * dtSec)) return Double.NaN

        val localYawRate = vx * cwx + vy * cwy + vz * cwz
        val yawRate = extractDualChartYawRateLocked(pQx, pQy, pQz, pQw, qx, qy, qz, qw, dtSec, localYawRate)
        updateChartSelectionLocked(1.0 - 2.0 * (qx * qx + qy * qy))
        if (!yawRate.isFinite()) return Double.NaN
        smoothedYawRate = if (swingDampingTauSec > 0.0) {
            smoothedYawRate + (dtSec / (swingDampingTauSec + dtSec)) * (yawRate - smoothedYawRate)
        } else yawRate
        return smoothedYawRate
    }

    private fun checkGyroGapLocked(timestampMs: Long) {
        if (lastGyroTimestampMs != Long.MIN_VALUE &&
            (timestampMs <= lastGyroTimestampMs || (timestampMs - lastGyroTimestampMs) > GYRO_GAP_MS)
        ) {
            quietDurationSec = 0.0; hasPrevRawGyro = false; smoothedYawRate = 0.0
        }
        if (timestampMs != Long.MIN_VALUE) lastGyroTimestampMs = timestampMs
    }

    private fun isStepInputValidLocked(
        wx: Double, wy: Double, wz: Double, dtSec: Double, timestampMs: Long
    ): Boolean = initialized && wx.isFinite() && wy.isFinite() && wz.isFinite() &&
        dtSec.isFinite() && dtSec in MIN_DT_SEC..MAX_DT_SEC &&
        lastAccTimestampMs != Long.MIN_VALUE && abs(timestampMs - lastAccTimestampMs) <= ACC_STALENESS_MS

    private fun integrateQuaternionLocked(dx: Double, dy: Double, dz: Double): Boolean {
        val angle = sqrt(dx * dx + dy * dy + dz * dz)
        val s: Double; val dqw: Double
        if (angle > SMALL_ANGLE_THRESHOLD_RAD) {
            val halfAngle = 0.5 * angle; s = sin(halfAngle) / angle; dqw = cos(halfAngle)
        } else {
            val angSq = angle * angle; s = 0.5 - angSq / 48.0; dqw = 1.0 - angSq / 8.0
        }
        val dqx = dx * s; val dqy = dy * s; val dqz = dz * s
        val rawQx = qw * dqx + qx * dqw + qy * dqz - qz * dqy
        val rawQy = qw * dqy - qx * dqz + qy * dqw + qz * dqx
        val rawQz = qw * dqz + qx * dqy - qy * dqx + qz * dqw
        val rawQw = qw * dqw - qx * dqx - qy * dqy - qz * dqz
        val normSq = rawQx * rawQx + rawQy * rawQy + rawQz * rawQz + rawQw * rawQw
        if (!normSq.isFinite() || normSq <= NORM_SQ_EPSILON) return false
        val invQ = 1.0 / sqrt(normSq)
        qx = rawQx * invQ; qy = rawQy * invQ; qz = rawQz * invQ; qw = rawQw * invQ
        return true
    }

    private fun updateChartSelectionLocked(vzNext: Double) {
        if (!useSouthChart && vzNext < -CHART_HYSTERESIS_VZ) useSouthChart = true
        else if (useSouthChart && vzNext > CHART_HYSTERESIS_VZ) useSouthChart = false
    }

    /** Copies the current unit quaternion `[qx, qy, qz, qw]` into caller-supplied [out] (`>= 4`). */
    @Synchronized
    fun copyQuaternion(out: DoubleArray): Boolean {
        if (!initialized || out.size < 4) return false
        out[0] = qx; out[1] = qy; out[2] = qz; out[3] = qw
        return true
    }

    /** Forces deterministic post-pause `ACC`-first tilt re-alignment while preserving calibrated bias. */
    @Synchronized
    fun onPauseResumed() {
        initialized = false; useSouthChart = false; awaitAccAfterResume = true
        lastAccTimestampMs = Long.MIN_VALUE; lastGyroTimestampMs = Long.MIN_VALUE
        quietDurationSec = 0.0; hasPrevRawGyro = false; smoothedYawRate = 0.0
    }

    /** Restores clean initial cold-start state including calibrated 3-axis gyro bias. */
    @Synchronized
    fun reset() {
        qx = 0.0; qy = 0.0; qz = 0.0; qw = 1.0
        initialized = false; useSouthChart = false; awaitAccAfterResume = false
        lastAx = 0.0; lastAy = 0.0; lastAz = 0.0
        lastAccTimestampMs = Long.MIN_VALUE; lastGyroTimestampMs = Long.MIN_VALUE
        biasX = 0.0; biasY = 0.0; biasZ = 0.0
        quietDurationSec = 0.0; smoothedYawRate = 0.0
        prevRawWx = 0.0; prevRawWy = 0.0; prevRawWz = 0.0; hasPrevRawGyro = false
    }

    private fun updateStillnessBiasLocked(wx: Double, wy: Double, wz: Double, aMag: Double, dtSec: Double) {
        val wMag = sqrt(wx * wx + wy * wy + wz * wz)
        val dw = if (hasPrevRawGyro) {
            val d0 = wx - prevRawWx; val d1 = wy - prevRawWy; val d2 = wz - prevRawWz
            sqrt(d0 * d0 + d1 * d1 + d2 * d2)
        } else Double.POSITIVE_INFINITY
        prevRawWx = wx; prevRawWy = wy; prevRawWz = wz; hasPrevRawGyro = true
        val isQuiet = wMag < QUIET_GYRO_MAX_RAD_PER_SEC &&
            abs(aMag - GRAVITY_STANDARD_MPS2) < QUIET_ACC_TOLERANCE_MPS2 &&
            dw < QUIET_GYRO_DELTA_MAX_RAD_PER_SEC
        if (isQuiet) {
            quietDurationSec += dtSec
            if (quietDurationSec >= QUIET_MIN_DURATION_SEC) {
                val alpha = min(BIAS_EMA_MAX_ALPHA, dtSec / BIAS_EMA_TAU_SEC)
                biasX = (biasX + alpha * (wx - biasX)).coerceIn(-MAX_BIAS_RAD_PER_SEC, MAX_BIAS_RAD_PER_SEC)
                biasY = (biasY + alpha * (wy - biasY)).coerceIn(-MAX_BIAS_RAD_PER_SEC, MAX_BIAS_RAD_PER_SEC)
                biasZ = (biasZ + alpha * (wz - biasZ)).coerceIn(-MAX_BIAS_RAD_PER_SEC, MAX_BIAS_RAD_PER_SEC)
            }
        } else {
            quietDurationSec = 0.0
        }
    }

    @Suppress("LongParameterList")
    private fun extractDualChartYawRateLocked(
        pQx: Double, pQy: Double, pQz: Double, pQw: Double,
        nQx: Double, nQy: Double, nQz: Double, nQw: Double,
        dtSec: Double, localYawRate: Double
    ): Double = if (useSouthChart) {
        val n0 = pQx * pQx + pQy * pQy; val n1 = nQx * nQx + nQy * nQy
        if (n0 > POLE_NORM_SQ_FLOOR && n1 > POLE_NORM_SQ_FLOOR) {
            wrapPi(2.0 * atan2(nQy, nQx) - 2.0 * atan2(pQy, pQx)) / dtSec
        } else localYawRate
    } else {
        val n0 = pQz * pQz + pQw * pQw; val n1 = nQz * nQz + nQw * nQw
        if (n0 > POLE_NORM_SQ_FLOOR && n1 > POLE_NORM_SQ_FLOOR) {
            wrapPi(2.0 * atan2(nQz, nQw) - 2.0 * atan2(pQz, pQw)) / dtSec
        } else localYawRate
    }

    private fun wrapPi(delta: Double): Double {
        var d = delta
        while (d > PI) d -= TWO_PI
        while (d < -PI) d += TWO_PI
        return d
    }
}
