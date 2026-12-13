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

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Immutable evaluated pocket walking PDR prior for one epoch (`REQ-FIL-083`). */
data class PocketSpeedPrior(
    val active: Boolean, val isConfirmedWalking: Boolean, val isConfirmedStationary: Boolean,
    val isOutOfPocket: Boolean, val speedMps: Double, val speedVariance: Double
)

/**
 * Pure-Kotlin, zero-allocation, leaf-locked Pocket Walking PDR estimator (`REQ-FIL-083`, `ATT-10461`):
 * resamples heterogeneous `50-400 Hz` IMU streams onto exact `50 Hz` (`20 ms`) via [UniformGridResampler]
 * ahead of `BiquadBandPass` filters & `100`-slot (`2.0 s`) RMS rings, detects trouser-pocket strides
 * (`>= 30 strides/min`) & standstill ZUPT without `TYPE_STEP_DETECTOR`, self-calibrates bounded walking
 * speed `[0.15, 2.30] m/s`, and smooths world yaw over `50 Hz`-bucketed `1.25-1.50 s` stride windows in
 * `WALKING_TRANSITION`. Lock discipline: single Level-2 leaf `@Synchronized` monitor.
 */
@Suppress(
    "MagicNumber", "ReturnCount", "TooManyFunctions",
    "LongParameterList", "CyclomaticComplexMethod", "ComplexCondition"
)
class PocketWalkingPdrEstimator {
    companion object {
        const val GRAVITY_MPS2 = 9.80665; const val GRID_STEP_MS = ImuCadenceDspConstants.GRID_STEP_MS
        const val FS_HZ = ImuCadenceDspConstants.FS_HZ; const val MAX_STREAM_GAP_MS = ImuCadenceDspConstants.MAX_GAP_MS
        const val GYRO_STALE_MS = 1_500L; const val ACC_STALE_MS = 1_500L
        const val RMS_RING_CAPACITY = 100; const val MIN_RMS_SAMPLES = 25
        const val YAW_RING_CAPACITY = 96; const val CHORD_RING_CAPACITY = 12
        const val ACC_BP_HPF_HZ = 0.5; const val ACC_BP_LPF_HZ = 4.0
        const val GYRO_BP_HPF_HZ = 0.3; const val GYRO_BP_LPF_HZ = 2.2
        const val OUT_OF_POCKET_GRAV_Y_THRESHOLD = 0.65; const val OUT_OF_POCKET_RECOVERY_MS = 1_500L
        const val STANDSTILL_HGYRO_RMS_MAX = 0.40; const val WALKING_HGYRO_RMS_MIN = 0.45
        const val STANDSTILL_ACC_RMS_MAX = 0.65; const val WALKING_ACC_RMS_MIN = 0.35
        const val ACC_ONLY_STEP_PEAK_MIN = 0.85; const val ACC_ONLY_WALKING_RMS_MIN = 0.65
        const val STANDSTILL_CONFIRM_MS = 1_000L; const val MIN_STRIDE_INTERVAL_MS = 450L
        const val MAX_STRIDE_INTERVAL_MS = 2_000L; const val STRIDE_RECENCY_MS = 2_500L
        const val MIN_CONSECUTIVE_STRIDES = 2; const val MIN_ACC_STEP_INTERVAL_MS = 300L
        const val MAX_ACC_STEP_INTERVAL_MS = 1_200L; const val MIN_CONSECUTIVE_ACC_STEPS = 4
        const val MIN_GYRO_SWING_PEAK_RAD_S = 0.42; const val DEFAULT_STRIDE_YAW_WINDOW_SEC = 1.35
        const val MIN_STRIDE_YAW_WINDOW_SEC = 1.25; const val MAX_STRIDE_YAW_WINDOW_SEC = 1.50
        const val YAW_BUCKET_DURATION_SEC = 0.02
        const val MIN_WALK_SPEED_MPS = 0.15; const val MAX_WALK_SPEED_MPS = 2.30
        const val MAX_WALK_ACTIVE_SPEED_MPS = 2.50; const val DEGRADED_PDR_GPS_ACC_M = 15.0
        const val TRUSTED_GNSS_MOVING_VETO_MPS = 0.75; const val TRUSTED_GNSS_MOVING_RECENCY_MS = 2_000L
        const val TRUSTED_GNSS_SINGLE_FIX_VETO_MPS = 0.95; const val TRUSTED_GNSS_SINGLE_FIX_ACC_M = 8.0
        const val TRUSTED_GNSS_STOP_CLEAR_MPS = 0.55; const val TRUSTED_GNSS_CONSECUTIVE_GAP_MS = 2_500L
        const val OUTAGE_PDR_GNSS_GAP_MS = 2_000L; const val OUTAGE_PDR_SPEED_INTERVAL_MS = 1_000L
        const val CALIB_MAX_GNSS_ACC_M = 10.0; const val CALIB_MIN_CHORD_DT_SEC = 6.0
        const val CALIB_MAX_CHORD_DT_SEC = 16.0; const val CALIB_MIN_NET_DIST_M = 8.0
        const val CALIB_MIN_STRAIGHTNESS = 0.85; const val CALIB_MIN_CHORD_SPEED_MPS = 0.25
        const val CALIB_MAX_STEP_GAP_MS = 3_000L; const val CALIB_EMA_ALPHA = 0.15
        const val MIN_PERSONAL_GAIN = 0.65; const val MAX_PERSONAL_GAIN = 1.45
        const val MIN_PERSONAL_OFFSET_MPS = -0.20; const val MAX_PERSONAL_OFFSET_MPS = 0.20
        const val CALIB_LOCK_MIN_CHORDS = 3; const val CALIBRATED_SPEED_VAR = 0.09
        const val PRIOR_SPEED_VAR = 0.25; const val ACC_ONLY_SPEED_VAR = 0.36
        private const val GRAV_LPF_ALPHA_50HZ = 0.02; private const val SWING_AXIS_ALPHA = 0.05
        private const val PEAK_ENVELOPE_DECAY = 0.985; private const val ADAPTIVE_PEAK_FRAC = 0.35
        private const val EARTH_RADIUS_M = 6_371_000.0; private const val SMALL_NORM = 1e-6
        private val INACTIVE_PRIOR = PocketSpeedPrior(false, false, false, false, 0.0, PRIOR_SPEED_VAR)
    }

    private class RmsRing(private val cap: Int) {
        val data = DoubleArray(cap); var head = 0; var size = 0; var sqSum = 0.0
        fun push(v: Double) {
            if (size == cap) {
                val old = data[head]; sqSum = max(0.0, sqSum - old * old)
                data[head] = v; sqSum += v * v; head = (head + 1) % cap
            } else { data[(head + size) % cap] = v; sqSum += v * v; size++ }
        }
        fun rms(): Double = if (size > 0) sqrt(max(0.0, sqSum / size)) else 0.0
        fun recentRms(window: Int): Double {
            val n = minOf(size, window); if (n <= 0) return 0.0
            var s = 0.0
            for (k in 0 until n) { val v = data[(head + size - 1 - k + cap) % cap]; s += v * v }
            return sqrt(s / n)
        }
        fun span(): Double {
            if (size <= 0) return 0.0
            var lo = Double.POSITIVE_INFINITY; var hi = Double.NEGATIVE_INFINITY
            for (i in 0 until size) { val v = data[(head + i) % cap]; lo = minOf(lo, v); hi = maxOf(hi, v) }
            return hi - lo
        }
        fun clear() { head = 0; size = 0; sqSum = 0.0 }
    }

    private val accResampler = UniformGridResampler(GRID_STEP_MS)
    private val gyroResampler = UniformGridResampler(GRID_STEP_MS)
    private val accDynBp = BiquadBandPass(FS_HZ, ACC_BP_HPF_HZ, ACC_BP_LPF_HZ)
    private val gyroSwingBp = BiquadBandPass(FS_HZ, GYRO_BP_HPF_HZ, GYRO_BP_LPF_HZ)
    private val accDynRing = RmsRing(RMS_RING_CAPACITY); private val hgyroRing = RmsRing(RMS_RING_CAPACITY)
    private var gravX = 0.0; private var gravY = 0.0; private var gravZ = 1.0; private var gravInit = false
    private var gravYAbsLpf = 1.0; private var outOfPocket = false; private var inPocketSinceMs = Long.MIN_VALUE
    private var swingAxisX = 0.0; private var swingAxisY = 0.0; private var swingAxisZ = 0.0
    private var prevSwing = 0.0; private var prevPrevSwing = 0.0; private var swingPeakEnv = 0.0
    private var halfCycleAngleAccum = 0.0; private var lastStrideSwingAngleRad = 0.45
    private var lastStrideTsMs = Long.MIN_VALUE; private var consecutiveStrides = 0
    private var lastStridePeriodSec = DEFAULT_STRIDE_YAW_WINDOW_SEC
    private var prevAccWave = 0.0; private var prevPrevAccWave = 0.0; private var accPeakEnv = 0.0
    private var lastAccStepTsMs = Long.MIN_VALUE; private var consecutiveAccSteps = 0
    private var lastAccTsMs = Long.MIN_VALUE; private var lastGyroTsMs = Long.MIN_VALUE
    private var quietSinceMs = Long.MIN_VALUE; private var confirmedStationary = false
    private var lastOutageSpeedEmitMs = Long.MIN_VALUE; private var lastTrustedMovingGnssTsMs = Long.MIN_VALUE
    private var lastTrustedMovingCandidateTsMs = Long.MIN_VALUE; private var consecutiveTrustedMovingGnss = 0
    private val yawRingRates = DoubleArray(YAW_RING_CAPACITY); private val yawRingDts = DoubleArray(YAW_RING_CAPACITY)
    private var yawHead = 0; private var yawSize = 0
    private var yawBucketWeightedSum = 0.0; private var yawBucketDtSum = 0.0
    private var lastYawMode = PhoneCarriageMode.UNKNOWN
    private val chTs = LongArray(CHORD_RING_CAPACITY); private val chLat = DoubleArray(CHORD_RING_CAPACITY)
    private val chLon = DoubleArray(CHORD_RING_CAPACITY); private val chPriorV = DoubleArray(CHORD_RING_CAPACITY)
    private var chHead = 0; private var chSize = 0
    private var personalGain = 1.0; private var personalOffsetMps = 0.0; private var calibrationChordCount = 0

    @get:Synchronized val isCalibrationLocked: Boolean get() = calibrationChordCount >= CALIB_LOCK_MIN_CHORDS
    @get:Synchronized val currentPersonalGain: Double get() = personalGain
    @get:Synchronized val currentPersonalOffsetMps: Double get() = personalOffsetMps
    @get:Synchronized val currentHgyroRms: Double get() = hgyroRing.rms()
    @get:Synchronized val currentAccDynRms: Double get() = accDynRing.rms()
    @get:Synchronized val isOutOfPocketNow: Boolean get() = outOfPocket
    @get:Synchronized val currentStridePeriodSec: Double get() = lastStridePeriodSec
    @Synchronized
    fun ingestAccelerometer(ax: Double, ay: Double, az: Double, timestampMs: Long, quatOrNull: DoubleArray? = null) {
        if (timestampMs < 0L || !ax.isFinite() || !ay.isFinite() || !az.isFinite()) return
        if (lastAccTsMs != Long.MIN_VALUE &&
            (timestampMs < lastAccTsMs || timestampMs - lastAccTsMs > MAX_STREAM_GAP_MS)
        ) resetAccDspLocked()
        lastAccTsMs = timestampMs; updateGravityUnitVectorLocked(ax, ay, az, quatOrNull, fromAcc = true)
        val aDyn = if (gravInit) (ax * gravX + ay * gravY + az * gravZ) - GRAVITY_MPS2
        else sqrt(ax * ax + ay * ay + az * az) - GRAVITY_MPS2
        accResampler.push(timestampMs, aDyn, abs(gravY), 0.0, 0.0) { gTs, d, gy, _, _ -> stepAcc50HzLocked(gTs, d, gy) }
        updateStandstillHysteresisLocked(timestampMs)
    }
    @Synchronized
    fun ingestGyroAndSmoothYaw(
        wx: Double, wy: Double, wz: Double, worldYawRate: Double, dtSec: Double,
        timestampMs: Long, mode: PhoneCarriageMode, quatOrNull: DoubleArray? = null
    ): Double {
        val safeYaw = if (worldYawRate.isFinite()) worldYawRate else 0.0
        if (timestampMs < 0L || !wx.isFinite() || !wy.isFinite() || !wz.isFinite() ||
            !dtSec.isFinite() || dtSec !in 0.0001..0.5
        ) return safeYaw
        if (lastGyroTsMs != Long.MIN_VALUE &&
            (timestampMs < lastGyroTsMs || timestampMs - lastGyroTsMs > MAX_STREAM_GAP_MS)
        ) resetGyroDspLocked()
        lastGyroTsMs = timestampMs
        if (quatOrNull != null && quatOrNull.size >= 4) updateGravityUnitVectorLocked(0.0, 0.0, 0.0, quatOrNull, false)
        gyroResampler.push(timestampMs, wx, wy, wz, 0.0) { gTs, x, y, z, _ -> stepGyro50HzLocked(gTs, x, y, z) }
        updateStandstillHysteresisLocked(timestampMs); return smoothWorldYawLocked(safeYaw, dtSec, mode)
    }
    @Synchronized
    fun isConfirmedWalking(timestampMs: Long): Boolean {
        if (timestampMs < 0L) return false
        if (isGyroFreshLocked(timestampMs)) {
            val recent = lastStrideTsMs != Long.MIN_VALUE && timestampMs >= lastStrideTsMs &&
                (timestampMs - lastStrideTsMs) <= STRIDE_RECENCY_MS
            if (!outOfPocket && recent && consecutiveStrides >= MIN_CONSECUTIVE_STRIDES &&
                hgyroRing.rms() >= WALKING_HGYRO_RMS_MIN &&
                (accDynRing.size < MIN_RMS_SAMPLES || accDynRing.rms() >= WALKING_ACC_RMS_MIN)
            ) return true
            return outOfPocket && isAccOnlyWalkingLocked(timestampMs)
        }
        return isAccOnlyWalkingLocked(timestampMs)
    }
    @Synchronized
    fun isConfirmedStationary(timestampMs: Long): Boolean {
        if (timestampMs < 0L) return false
        updateStandstillHysteresisLocked(timestampMs); return confirmedStationary
    }
    @Synchronized
    fun recordGnssSpeedForZuptVeto(
        accM: Double, hasGpsSpd: Boolean, hasTrustedGpsSpd: Boolean,
        gpsSpd: Double, gnssDispSpd: Double?, tsMs: Long
    ) {
        if (tsMs < 0L || !accM.isFinite() || accM <= 0.0 || accM > CALIB_MAX_GNSS_ACC_M) return
        val spd = when {
            hasTrustedGpsSpd -> gpsSpd
            !hasGpsSpd -> gnssDispSpd ?: Double.NaN
            else -> Double.NaN
        }
        if (spd.isFinite() && spd >= TRUSTED_GNSS_MOVING_VETO_MPS) {
            val contiguous = lastTrustedMovingCandidateTsMs != Long.MIN_VALUE &&
                tsMs >= lastTrustedMovingCandidateTsMs &&
                (tsMs - lastTrustedMovingCandidateTsMs) <= TRUSTED_GNSS_CONSECUTIVE_GAP_MS
            consecutiveTrustedMovingGnss = if (contiguous) consecutiveTrustedMovingGnss + 1 else 1
            lastTrustedMovingCandidateTsMs = tsMs
            if (consecutiveTrustedMovingGnss >= 2) lastTrustedMovingGnssTsMs = tsMs
        } else if (spd.isFinite() && spd < TRUSTED_GNSS_STOP_CLEAR_MPS) {
            clearTrustedMovingGnssVeto()
        }
    }
    @Synchronized
    fun clearTrustedMovingGnssVeto() {
        lastTrustedMovingGnssTsMs = Long.MIN_VALUE
        lastTrustedMovingCandidateTsMs = Long.MIN_VALUE
        consecutiveTrustedMovingGnss = 0
    }
    @Synchronized
    fun isStationaryPinningActive(
        tsMs: Long, mode: PhoneCarriageMode, wheelMoving: Boolean, vehicle: Boolean,
        hasGpsSpd: Boolean = false, gpsSpd: Double = 0.0, gpsAcc: Double = Double.POSITIVE_INFINITY,
        lastTrustedMovingGnssMs: Long = Long.MIN_VALUE
    ): Boolean {
        val effTrustedMs = max(lastTrustedMovingGnssMs, lastTrustedMovingGnssTsMs)
        val trustedMovingGps = hasGpsSpd && gpsSpd.isFinite() &&
            ((gpsSpd >= TRUSTED_GNSS_SINGLE_FIX_VETO_MPS && gpsAcc <= TRUSTED_GNSS_SINGLE_FIX_ACC_M) ||
                (gpsSpd > MAX_WALK_ACTIVE_SPEED_MPS && gpsAcc <= CALIB_MAX_GNSS_ACC_M))
        val recentTrustedMovingGnss = effTrustedMs != Long.MIN_VALUE &&
            tsMs >= effTrustedMs && (tsMs - effTrustedMs) <= TRUSTED_GNSS_MOVING_RECENCY_MS
        if (!mode.isWalkingOrStationary() || wheelMoving || vehicle || trustedMovingGps || recentTrustedMovingGnss) {
            return false
        }
        val accNotActive = !isAccFreshLocked(tsMs) || accDynRing.size < MIN_RMS_SAMPLES ||
            accDynRing.recentRms(MIN_RMS_SAMPLES) < STANDSTILL_ACC_RMS_MAX
        return isConfirmedStationary(tsMs) || (mode == PhoneCarriageMode.STATIONARY &&
            !isConfirmedWalking(tsMs) && accNotActive && (isGyroFreshLocked(tsMs) || isAccFreshLocked(tsMs)))
    }
    @Synchronized
    fun observeCleanGnssChord(
        lat: Double, lon: Double, accuracyMeters: Double, timestampMs: Long,
        mode: PhoneCarriageMode, isWheelMoving: Boolean, isVehicleDriving: Boolean
    ) {
        if (timestampMs < 0L || !lat.isFinite() || !lon.isFinite() || !accuracyMeters.isFinite() ||
            accuracyMeters !in 0.001..CALIB_MAX_GNSS_ACC_M || mode != PhoneCarriageMode.WALKING_TRANSITION ||
            isWheelMoving || isVehicleDriving || outOfPocket || !isConfirmedWalking(timestampMs)
        ) { clearChordRingLocked(); return }
        if (chSize > 0) {
            val lastTs = chTs[(chHead + chSize - 1) % CHORD_RING_CAPACITY]
            if (timestampMs <= lastTs || (timestampMs - lastTs) > CALIB_MAX_STEP_GAP_MS) clearChordRingLocked()
        }
        appendChordLocked(timestampMs, lat, lon, computeBaseBiomechanicsSpeedLocked(isGyroFreshLocked(timestampMs)))
        val cutoff = timestampMs - (CALIB_MAX_CHORD_DT_SEC * 1_000.0).toLong()
        while (chSize > 1 && chTs[chHead] < cutoff) { chHead = (chHead + 1) % CHORD_RING_CAPACITY; chSize-- }
        if (chSize < 4) return
        val dtSec = (timestampMs - chTs[chHead]) / 1_000.0; if (dtSec < CALIB_MIN_CHORD_DT_SEC) return
        val netD = haversineMeters(chLat[chHead], chLon[chHead], lat, lon); if (netD < CALIB_MIN_NET_DIST_M) return
        val pathDist = computeChordPathMetersLocked()
        val straight = if (pathDist > SMALL_NORM) netD / pathDist else 0.0; val chordV = netD / dtSec
        if (straight < CALIB_MIN_STRAIGHTNESS || chordV !in CALIB_MIN_CHORD_SPEED_MPS..MAX_WALK_SPEED_MPS) return
        val meanPrior = computeChordMeanPriorLocked()
        if (meanPrior.isFinite() && meanPrior >= MIN_WALK_SPEED_MPS) {
            val gTgt = (chordV / meanPrior).coerceIn(MIN_PERSONAL_GAIN, MAX_PERSONAL_GAIN)
            personalGain = (personalGain + CALIB_EMA_ALPHA * (gTgt - personalGain))
                .coerceIn(MIN_PERSONAL_GAIN, MAX_PERSONAL_GAIN)
            val res = (chordV - personalGain * meanPrior).coerceIn(MIN_PERSONAL_OFFSET_MPS, MAX_PERSONAL_OFFSET_MPS)
            personalOffsetMps = (personalOffsetMps + CALIB_EMA_ALPHA * (res - personalOffsetMps))
                .coerceIn(MIN_PERSONAL_OFFSET_MPS, MAX_PERSONAL_OFFSET_MPS)
            calibrationChordCount++
        }
        while (chSize > 2) { chHead = (chHead + 1) % CHORD_RING_CAPACITY; chSize-- }
    }

    @Synchronized
    fun evaluateSpeedPrior(
        timestampMs: Long, mode: PhoneCarriageMode, currentSpeedMps: Double,
        isWheelMoving: Boolean, isVehicleDriving: Boolean
    ): PocketSpeedPrior {
        if (timestampMs < 0L || mode.isCyclingMode() || mode.isRunningMode() || isWheelMoving || isVehicleDriving) {
            return INACTIVE_PRIOR
        }
        val walking = isConfirmedWalking(timestampMs); val stationary = isConfirmedStationary(timestampMs)
        if (stationary && mode.isWalkingOrStationary()) {
            return PocketSpeedPrior(true, false, true, outOfPocket, 0.0, CALIBRATED_SPEED_VAR)
        }
        val speedTooHigh = currentSpeedMps.isFinite() && currentSpeedMps > MAX_WALK_ACTIVE_SPEED_MPS
        if (mode != PhoneCarriageMode.WALKING_TRANSITION || !walking || speedTooHigh) {
            return PocketSpeedPrior(false, walking, stationary, outOfPocket, 0.0, PRIOR_SPEED_VAR)
        }
        val gyroFresh = isGyroFreshLocked(timestampMs); val base = computeBaseBiomechanicsSpeedLocked(gyroFresh)
        val est = if (gyroFresh && !outOfPocket) {
            (personalGain * base + personalOffsetMps).coerceIn(MIN_WALK_SPEED_MPS, MAX_WALK_SPEED_MPS)
        } else base.coerceIn(MIN_WALK_SPEED_MPS, MAX_WALK_SPEED_MPS)
        val v = if (!gyroFresh || outOfPocket) ACC_ONLY_SPEED_VAR
        else if (isCalibrationLocked) CALIBRATED_SPEED_VAR else PRIOR_SPEED_VAR
        return PocketSpeedPrior(true, true, false, outOfPocket, est, v)
    }
    @Synchronized
    fun evaluateDegradedSpeedPrior(
        rawAccM: Double, tsMs: Long, mode: PhoneCarriageMode, speedMps: Double,
        wheelSuppresses: Boolean, isVehicle: Boolean
    ): PocketSpeedPrior? {
        if (rawAccM <= DEGRADED_PDR_GPS_ACC_M || wheelSuppresses) return null
        val pdr = evaluateSpeedPrior(tsMs, mode, speedMps, false, isVehicle)
        return pdr.takeIf { it.active && it.isConfirmedWalking }
    }
    @Synchronized
    fun evaluateThrottledOutageSpeedPrior(
        timestampMs: Long, lastFreshMovingGnssMs: Long, mode: PhoneCarriageMode,
        currentSpeedMps: Double, isWheelMoving: Boolean, isVehicleDriving: Boolean
    ): PocketSpeedPrior? {
        val outage = lastFreshMovingGnssMs == Long.MIN_VALUE ||
            (timestampMs - lastFreshMovingGnssMs) > OUTAGE_PDR_GNSS_GAP_MS
        if (!outage || isWheelMoving || mode != PhoneCarriageMode.WALKING_TRANSITION) return null
        if (lastOutageSpeedEmitMs != Long.MIN_VALUE && timestampMs >= lastOutageSpeedEmitMs &&
            (timestampMs - lastOutageSpeedEmitMs) < OUTAGE_PDR_SPEED_INTERVAL_MS
        ) return null
        val pdr = evaluateSpeedPrior(timestampMs, mode, currentSpeedMps, false, isVehicleDriving)
        if (!pdr.active || !pdr.isConfirmedWalking) return null
        lastOutageSpeedEmitMs = timestampMs; return pdr
    }
    @Synchronized
    fun onPauseResumed() {
        resetAccDspLocked(); resetGyroDspLocked(); clearYawRingLocked(); clearChordRingLocked()
        gravInit = false; gravYAbsLpf = 1.0; outOfPocket = false; inPocketSinceMs = Long.MIN_VALUE
        lastAccTsMs = Long.MIN_VALUE; lastGyroTsMs = Long.MIN_VALUE; quietSinceMs = Long.MIN_VALUE
        confirmedStationary = false; lastOutageSpeedEmitMs = Long.MIN_VALUE
        clearTrustedMovingGnssVeto(); lastYawMode = PhoneCarriageMode.UNKNOWN
    }
    @Synchronized
    fun reset() { onPauseResumed(); personalGain = 1.0; personalOffsetMps = 0.0; calibrationChordCount = 0 }

    private fun stepAcc50HzLocked(gridTs: Long, aDynRaw: Double, gravYAbs: Double) {
        gravYAbsLpf += 0.08 * (gravYAbs - gravYAbsLpf)
        if (gravYAbsLpf < OUT_OF_POCKET_GRAV_Y_THRESHOLD) {
            outOfPocket = true; inPocketSinceMs = Long.MIN_VALUE
            consecutiveStrides = 0; lastStrideTsMs = Long.MIN_VALUE
        } else if (outOfPocket) {
            if (inPocketSinceMs == Long.MIN_VALUE) inPocketSinceMs = gridTs
            else if (gridTs - inPocketSinceMs >= OUT_OF_POCKET_RECOVERY_MS) outOfPocket = false
        }
        val bp = accDynBp.step(aDynRaw); if (!bp.isFinite()) return
        accDynRing.push(bp); detectAccOnlyStepPeakLocked(gridTs, bp)
    }
    private fun stepGyro50HzLocked(gridTs: Long, wx: Double, wy: Double, wz: Double) {
        val wDotV = wx * gravX + wy * gravY + wz * gravZ
        val hx = wx - wDotV * gravX; val hy = wy - wDotV * gravY; val hz = wz - wDotV * gravZ
        val hNorm = sqrt(max(0.0, hx * hx + hy * hy + hz * hz)); hgyroRing.push(hNorm)
        if (hNorm > SMALL_NORM) {
            val s = if (hx * swingAxisX + hy * swingAxisY + hz * swingAxisZ < 0.0) -1.0 else 1.0
            val ux = (1.0 - SWING_AXIS_ALPHA) * swingAxisX + SWING_AXIS_ALPHA * s * (hx / hNorm)
            val uy = (1.0 - SWING_AXIS_ALPHA) * swingAxisY + SWING_AXIS_ALPHA * s * (hy / hNorm)
            val uz = (1.0 - SWING_AXIS_ALPHA) * swingAxisZ + SWING_AXIS_ALPHA * s * (hz / hNorm)
            val uLen = sqrt(ux * ux + uy * uy + uz * uz)
            if (uLen > SMALL_NORM) { swingAxisX = ux / uLen; swingAxisY = uy / uLen; swingAxisZ = uz / uLen }
        }
        val bp = gyroSwingBp.step(hx * swingAxisX + hy * swingAxisY + hz * swingAxisZ); if (!bp.isFinite()) return
        halfCycleAngleAccum += abs(bp) / FS_HZ; detectGyroStridePeakLocked(gridTs, bp)
    }
    private fun detectGyroStridePeakLocked(gridTs: Long, current: Double) {
        swingPeakEnv = max(abs(current), swingPeakEnv * PEAK_ENVELOPE_DECAY)
        val ok = !outOfPocket && hgyroRing.rms() >= WALKING_HGYRO_RMS_MIN &&
            (accDynRing.size < MIN_RMS_SAMPLES || accDynRing.rms() >= WALKING_ACC_RMS_MIN)
        if (!ok) { prevPrevSwing = prevSwing; prevSwing = current; halfCycleAngleAccum = 0.0; return }
        val th = max(MIN_GYRO_SWING_PEAK_RAD_S, ADAPTIVE_PEAK_FRAC * swingPeakEnv)
        if (prevSwing > prevPrevSwing && prevSwing >= current && prevSwing >= th) {
            val dtMs = if (lastStrideTsMs == Long.MIN_VALUE) Long.MAX_VALUE else gridTs - lastStrideTsMs
            if (dtMs >= MIN_STRIDE_INTERVAL_MS) {
                if (dtMs <= MAX_STRIDE_INTERVAL_MS) {
                    consecutiveStrides++; lastStridePeriodSec = (dtMs / 1_000.0).coerceIn(0.5, 2.0)
                    lastStrideSwingAngleRad = (0.5 * halfCycleAngleAccum).coerceIn(0.10, 1.50)
                } else consecutiveStrides = 1
                lastStrideTsMs = gridTs; halfCycleAngleAccum = 0.0
            }
        }
        prevPrevSwing = prevSwing; prevSwing = current
    }
    private fun detectAccOnlyStepPeakLocked(gridTs: Long, current: Double) {
        accPeakEnv = max(abs(current), accPeakEnv * PEAK_ENVELOPE_DECAY)
        if (accDynRing.rms() < ACC_ONLY_WALKING_RMS_MIN) {
            prevPrevAccWave = prevAccWave; prevAccWave = current; return
        }
        val th = max(ACC_ONLY_STEP_PEAK_MIN, ADAPTIVE_PEAK_FRAC * accPeakEnv)
        if (prevAccWave > prevPrevAccWave && prevAccWave >= current && prevAccWave >= th) {
            val dtMs = if (lastAccStepTsMs == Long.MIN_VALUE) Long.MAX_VALUE else gridTs - lastAccStepTsMs
            if (dtMs >= MIN_ACC_STEP_INTERVAL_MS) {
                consecutiveAccSteps = if (dtMs <= MAX_ACC_STEP_INTERVAL_MS) consecutiveAccSteps + 1 else 1
                lastAccStepTsMs = gridTs
            }
        }
        prevPrevAccWave = prevAccWave; prevAccWave = current
    }
    private fun isAccOnlyWalkingLocked(ts: Long): Boolean {
        val recent = lastAccStepTsMs != Long.MIN_VALUE && ts >= lastAccStepTsMs &&
            (ts - lastAccStepTsMs) <= STRIDE_RECENCY_MS
        return isAccFreshLocked(ts) && recent && consecutiveAccSteps >= MIN_CONSECUTIVE_ACC_STEPS &&
            accDynRing.rms() >= ACC_ONLY_WALKING_RMS_MIN
    }
    private fun updateStandstillHysteresisLocked(ts: Long) {
        val gFresh = isGyroFreshLocked(ts); val aFresh = isAccFreshLocked(ts)
        if (!gFresh && !aFresh) { quietSinceMs = Long.MIN_VALUE; confirmedStationary = false; return }
        val gReady = gFresh && hgyroRing.size >= MIN_RMS_SAMPLES
        val aReady = aFresh && accDynRing.size >= MIN_RMS_SAMPLES
        val quiet = !isConfirmedWalking(ts) && when {
            gReady && aReady -> hgyroRing.rms() < STANDSTILL_HGYRO_RMS_MAX &&
                accDynRing.recentRms(MIN_RMS_SAMPLES) < STANDSTILL_ACC_RMS_MAX
            gReady -> hgyroRing.rms() < STANDSTILL_HGYRO_RMS_MAX
            aReady -> accDynRing.recentRms(MIN_RMS_SAMPLES) < STANDSTILL_ACC_RMS_MAX
            else -> false
        }
        if (quiet) {
            if (quietSinceMs == Long.MIN_VALUE) quietSinceMs = ts
            else if (ts - quietSinceMs >= STANDSTILL_CONFIRM_MS) confirmedStationary = true
        } else { quietSinceMs = Long.MIN_VALUE; confirmedStationary = false }
    }
    private fun smoothWorldYawLocked(worldYawRate: Double, dtSec: Double, mode: PhoneCarriageMode): Double {
        if (mode != PhoneCarriageMode.WALKING_TRANSITION) {
            if (lastYawMode == PhoneCarriageMode.WALKING_TRANSITION) clearYawRingLocked()
            lastYawMode = mode; return worldYawRate
        }
        lastYawMode = mode; yawBucketWeightedSum += worldYawRate * dtSec; yawBucketDtSum += dtSec
        if (yawBucketDtSum >= YAW_BUCKET_DURATION_SEC) {
            pushYawBucketLocked(yawBucketWeightedSum / yawBucketDtSum, yawBucketDtSum)
            yawBucketWeightedSum = 0.0; yawBucketDtSum = 0.0
        }
        val targetSec = lastStridePeriodSec.coerceIn(MIN_STRIDE_YAW_WINDOW_SEC, MAX_STRIDE_YAW_WINDOW_SEC)
        var sum = yawBucketWeightedSum; var dtTotal = yawBucketDtSum; var i = yawSize - 1
        while (i >= 0 && dtTotal < targetSec) {
            val idx = (yawHead + i) % YAW_RING_CAPACITY
            val take = minOf(yawRingDts[idx], targetSec - dtTotal)
            sum += yawRingRates[idx] * take; dtTotal += take; i--
        }
        val avg = if (dtTotal > SMALL_NORM) sum / dtTotal else worldYawRate
        return if (avg.isFinite()) avg else worldYawRate
    }
    private fun computeBaseBiomechanicsSpeedLocked(gyroFresh: Boolean): Double {
        val span = accDynRing.span(); val w = if (span > 0.0 && span.isFinite()) span.pow(0.25) else 0.0
        if (!gyroFresh || outOfPocket) return (-0.10 + 0.48 * w).coerceIn(MIN_WALK_SPEED_MPS, MAX_WALK_SPEED_MPS)
        val sTerm = 0.12 * (1.0 / lastStridePeriodSec.coerceIn(0.5, 2.0)) *
            sqrt(lastStrideSwingAngleRad.coerceIn(0.10, 1.50))
        return (-0.16 + 0.27 * hgyroRing.rms() + 0.26 * w + sTerm).coerceIn(MIN_WALK_SPEED_MPS, MAX_WALK_SPEED_MPS)
    }
    private fun updateGravityUnitVectorLocked(
        ax: Double, ay: Double, az: Double, quatOrNull: DoubleArray?, fromAcc: Boolean
    ) {
        if (quatOrNull != null && quatOrNull.size >= 4) {
            val qx = quatOrNull[0]; val qy = quatOrNull[1]; val qz = quatOrNull[2]; val qw = quatOrNull[3]
            if (qx.isFinite() && qy.isFinite() && qz.isFinite() && qw.isFinite()) {
                val vx = 2.0 * (qx * qz - qw * qy); val vy = 2.0 * (qy * qz + qw * qx)
                val vz = 1.0 - 2.0 * (qx * qx + qy * qy); val n = sqrt(vx * vx + vy * vy + vz * vz)
                if (n > 0.5) { gravX = vx / n; gravY = vy / n; gravZ = vz / n; gravInit = true; return }
            }
        }
        if (!fromAcc) return
        val aMag = sqrt(ax * ax + ay * ay + az * az); if (aMag < 3.0) return
        val nx = ax / aMag; val ny = ay / aMag; val nz = az / aMag
        if (!gravInit) { gravX = nx; gravY = ny; gravZ = nz; gravInit = true; return }
        val gx = gravX + GRAV_LPF_ALPHA_50HZ * (nx - gravX); val gy = gravY + GRAV_LPF_ALPHA_50HZ * (ny - gravY)
        val gz = gravZ + GRAV_LPF_ALPHA_50HZ * (nz - gravZ); val n = sqrt(gx * gx + gy * gy + gz * gz)
        if (n > SMALL_NORM) { gravX = gx / n; gravY = gy / n; gravZ = gz / n }
    }

    private fun isAccFreshLocked(ts: Long): Boolean =
        lastAccTsMs != Long.MIN_VALUE && ts >= lastAccTsMs && (ts - lastAccTsMs) <= ACC_STALE_MS
    private fun isGyroFreshLocked(ts: Long): Boolean =
        lastGyroTsMs != Long.MIN_VALUE && ts >= lastGyroTsMs && (ts - lastGyroTsMs) <= GYRO_STALE_MS
    private fun pushYawBucketLocked(rate: Double, dtSec: Double) {
        val idx = if (yawSize == YAW_RING_CAPACITY) yawHead.also { yawHead = (yawHead + 1) % YAW_RING_CAPACITY }
        else ((yawHead + yawSize) % YAW_RING_CAPACITY).also { yawSize++ }
        yawRingRates[idx] = rate; yawRingDts[idx] = dtSec
    }
    private fun appendChordLocked(ts: Long, lat: Double, lon: Double, priorV: Double) {
        val s = if (chSize < CHORD_RING_CAPACITY) ((chHead + chSize) % CHORD_RING_CAPACITY).also { chSize++ }
        else chHead.also { chHead = (chHead + 1) % CHORD_RING_CAPACITY }
        chTs[s] = ts; chLat[s] = lat; chLon[s] = lon; chPriorV[s] = priorV
    }
    private fun computeChordPathMetersLocked(): Double {
        var d = 0.0
        for (i in 1 until chSize) {
            val p = (chHead + i - 1) % CHORD_RING_CAPACITY; val c = (chHead + i) % CHORD_RING_CAPACITY
            d += haversineMeters(chLat[p], chLon[p], chLat[c], chLon[c])
        }
        return d
    }
    private fun computeChordMeanPriorLocked(): Double {
        var s = 0.0; for (i in 0 until chSize) s += chPriorV[(chHead + i) % CHORD_RING_CAPACITY]
        return if (chSize > 0) s / chSize else 0.0
    }
    private fun resetAccDspLocked() {
        accResampler.reset(); accDynBp.reset(); accDynRing.clear(); prevAccWave = 0.0; prevPrevAccWave = 0.0
        accPeakEnv = 0.0; lastAccStepTsMs = Long.MIN_VALUE; consecutiveAccSteps = 0
    }
    private fun resetGyroDspLocked() {
        gyroResampler.reset(); gyroSwingBp.reset(); hgyroRing.clear(); swingAxisX = 0.0; swingAxisY = 0.0
        swingAxisZ = 0.0; prevSwing = 0.0; prevPrevSwing = 0.0; swingPeakEnv = 0.0
        halfCycleAngleAccum = 0.0; lastStrideTsMs = Long.MIN_VALUE; consecutiveStrides = 0
    }
    private fun clearYawRingLocked() { yawHead = 0; yawSize = 0; yawBucketWeightedSum = 0.0; yawBucketDtSum = 0.0 }
    private fun clearChordRingLocked() { chHead = 0; chSize = 0 }
    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double = hypot(
        Math.toRadians(lat2 - lat1), Math.toRadians(lon2 - lon1) * cos(Math.toRadians(0.5 * (lat1 + lat2)))
    ) * EARTH_RADIUS_M
}
