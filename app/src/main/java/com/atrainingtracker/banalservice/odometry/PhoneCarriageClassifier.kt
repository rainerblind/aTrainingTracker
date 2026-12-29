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
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.odometry

import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BSportType
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Sport-level hint passed opportunistically to [PhoneCarriageClassifier] without hard dependency
 * on Android framework services.
 */
enum class SportContextHint {
    UNKNOWN,
    CYCLING,
    RUNNING,
    OTHER;

    companion object {
        @JvmStatic
        fun fromBSportType(bSportType: BSportType?): SportContextHint = when (bSportType) {
            BSportType.BIKE -> CYCLING
            BSportType.RUN -> RUNNING
            BSportType.CONFLICT -> OTHER
            BSportType.UNKNOWN, null -> UNKNOWN
        }
    }
}

/**
 * Pure-JVM sliding-window IMU, orientation, barometer, step-detector, and speed classifier
 * producing hysteresis-stabilized [PhoneCarriageMode] classifications at 1 Hz (REQ-FIL-028.1, ATT-8890).
 *
 * Degrades deterministically when any subset of hardware sensors (`TYPE_STEP_DETECTOR`,
 * `TYPE_GAME_ROTATION_VECTOR`, `TYPE_GYROSCOPE`, `TYPE_PRESSURE`) or permissions are absent.
 */
@Suppress("MagicNumber", "TooManyFunctions", "ComplexMethod", "ReturnCount")
class PhoneCarriageClassifier @JvmOverloads constructor(
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val mountHysteresisMs: Long = DEFAULT_MOUNT_HYSTERESIS_MS,
    private val dismountHysteresisMs: Long = DEFAULT_DISMOUNT_HYSTERESIS_MS,
    sportSpeedPriors: SportSpeedPriors = SportSpeedPriors.DEFAULT
) {
    companion object {
        const val DEFAULT_WINDOW_MS = 6_000L
        const val DEFAULT_MOUNT_HYSTERESIS_MS = 4_000L
        const val DEFAULT_DISMOUNT_HYSTERESIS_MS = 2_000L
        private const val MIN_WARMUP_MS = 1_800L
        private const val STALENESS_MS = 6_000L
        private const val WHEEL_STALENESS_MS = 3_000L
        private const val STEP_ACTIVE_TIMEOUT_MS = 2_200L
        private const val GLANCE_SHIFT_THRESHOLD_DEG = 24.0
        private const val GLANCE_MAX_VIEWING_INCLINATION_DEG = 45.0
        private const val GLANCE_MIN_INCLINATION_DROP_DEG = 20.0
        private const val GLANCE_GYRO_WINDOW_MS = 2_500L
        private const val GLANCE_MIN_GYRO_PEAK_RAD_PER_SEC = 4.5
        private const val GLANCE_SETTLED_VIEWING_INCLINATION_DEG = 36.0
        private const val GLANCE_SETTLED_MAX_SD_DEG = 3.5
        private const val GLANCE_DEBOUNCE_MS = 700L
        private const val GLANCE_MEMORY_MS = 15_000L
        private const val GLANCE_ACTIVE_HOLD_MS = 1_200L
        private const val HANDLING_GYRO_PEAK_RAD_PER_SEC = 5.5
        private const val HANDLING_GRAVITY_SHIFT_DEG = 40.0
        private const val HANDLING_GRAVITY_ONLY_SHIFT_DEG = 45.0
        private const val HANDLING_RIGID_MOUNT_SHIFT_DEG = 52.0
        private const val HANDLING_RIGID_MOUNT_SD_DEG = 2.5
        private const val HANDLING_RIGID_MOUNT_MAX_INCLINATION_DEG = 15.0
        private const val HANDLING_SETTLED_SD_DEG = 8.0
        private const val HANDLING_BURST_WINDOW_MS = 4_000L
        private const val HANDLING_DEBOUNCE_MS = 700L
        private const val HANDLING_MEMORY_MS = 15_000L
        private const val STARTUP_REFINEMENT_WINDOW_MS = 10_000L
        private const val POST_MOUNT_REFINEMENT_WINDOW_MS = 15_000L
        const val UNLIKELY_TRANSITION_FALLBACK_DWELL_MS = 60_000L
        private const val STATIONARY_SPEED_MPS = 0.15
        private const val QUIET_IMU_STATIONARY_SPEED_MPS = 1.8
        private const val STATIONARY_FAST_EXIT_SPEED_MPS = 3.2
        private const val STATIONARY_FAST_EXIT_MAX_GNSS_ACCURACY_M = 20.0
        private const val STATIONARY_FAST_EXIT_DWELL_MS = 1_000L
        private const val STATIONARY_FAST_EXIT_MIN_DISPLACEMENT_M = 10.0
        private const val STAGNANT_POSITION_MIN_SPAN_MS = 4_000L
        private const val STAGNANT_POSITION_MAX_SPREAD_M = 2.0
        private const val EARTH_RADIUS_METERS = 6_371_000.0
        private const val GLANCE_PREV_MIN_AGE_MS = 1_000L
        private const val GLANCE_PREV_MAX_AGE_MS = 4_500L
        private const val GLANCE_PREV_MIN_SPAN_MS = 1_200L
        private const val GLANCE_REC_OSCILLATING_SD_DEG = 8.0
        private const val GLANCE_REC_OSCILLATING_DELTA_RATIO = 2.6
        private const val GLANCE_PREV_CYCLIC_SD_DEG = 7.0
        private const val GLANCE_PREV_ENVELOPE_RATIO = 1.25
        private const val ACCEL_IMPACT_HPF_HZ = 2.1
        private const val ACCEL_IMPACT_LPF_HZ = 4.2
        private const val ACCEL_IMPACT_MIN_RMS_MPS2 = 1.2
        private const val ACCEL_IMPACT_MIN_SPAN_MS = 2_000L
        private const val ACCEL_IMPACT_MIN_SAMPLES = 100
        private const val ACCEL_ACF_MIN_LAG = 13
        private const val ACCEL_ACF_MAX_LAG = 22
        private const val ACCEL_ACF_MIN_OVERLAP = 50
        private const val ACCEL_ACF_MIN_CORRELATION = 0.42
        private const val CONFIRMED_NO_FOOTSTRIKE_WALK_SUPPRESS_SPEED_MPS = 1.6
        private const val CONFIRMED_NO_FOOTSTRIKE_BIKE_PRIOR_SPEED_MPS = 1.8
        private const val RUN_CYCLING_MASK_WHEEL_MAX_MPS = 0.5
        private const val RUN_CYCLING_MASK_SPEED_MPS = 5.5
        private const val ACCEL_ONLY_CYCLING_GUARD_SPEED_MPS = 4.5
        private const val ACTIVE_FOOTSTRIKE_MIN_HZ = 2.25
        private const val WALK_STEP_MIN_HZ = 0.80
        private const val WALK_STEP_MAX_HZ = 2.30
        private const val MIN_UNESTABLISHED_BIKE_GNSS_SAMPLES = 2
        private const val MIN_FAST_WALK_TO_BIKE_GNSS_SAMPLES = 3
        private const val UNESTABLISHED_BIKE_FRESH_MAX_AGE_MS = 1_200L
        private const val RUN_MIN_SPEED_MPS = 1.60
        private const val EASY_RUN_MIN_SPEED_MPS = 1.65
        private const val EASY_RUN_FALLBACK_SPEED_MPS = 1.75
        private const val EASY_RUN_IMPACT_RMS_MPS2 = 1.8
        private const val EASY_RUN_MIN_STEP_HZ = 2.15
        private const val INTRA_RUN_HYSTERESIS_MIN_MS = 6_000L
        private const val JERSEY_TO_FRONT_POCKET_HYSTERESIS_MIN_MS = 6_000L
        private const val WAIST_TO_HANDHELD_HYSTERESIS_MIN_MS = 10_000L
        private const val WALK_MIN_SPEED_MPS = 0.35
        private const val WALK_MAX_SPEED_MPS = 2.50
        private const val BIKE_SPEED_FLOOR_WINDOW_MS = 3_000L
        private const val INTERLEAVED_HIGH_SPEED_HOLD_MS = 1_200L
        private const val WORLD_Z_ROTVEC_STALENESS_MS = 2_000L
        private val WORLD_Z_GRAV_LPF_ALPHA_50HZ =
            1.0 - exp(-2.0 * PI * 0.25 * (ImuCadenceDspConstants.GRID_STEP_MS / 1000.0))
        private const val WORLD_Z_MIN_GRAVITY_MPS2 = 3.0
        private const val WORLD_Z_MIN_ROT_NORM = 0.3
        private const val WORLD_Z_ROTVEC_ENTER_COS = 0.92
        private const val WORLD_Z_ROTVEC_EXIT_COS = 0.86
        private const val SCORE_MARGIN = 0.85
    }

    private data class GravitySample(val timestampMs: Long, val gx: Double, val gy: Double, val gz: Double)
    private data class GyroSample(val timestampMs: Long, val yawResidualRadPerSec: Double, val rawMagRadPerSec: Double)
    private data class BaroSample(val timestampMs: Long, val altitudeM: Double)
    private data class PositionSample(val timestampMs: Long, val lat: Double, val lon: Double)
    private data class SpeedSample(val timestampMs: Long, val speedMps: Double)
    private data class AccelFootstrikeEval(
        val footstrikeFreqHz: Double?,
        val confirmedNoFootstrikes: Boolean,
        val impactRmsMps2: Double? = null
    )
    private data class RawEvaluation(
        val mode: PhoneCarriageMode,
        val unambiguousMotionExit: Boolean = false,
        val waistExtractionCorroborated: Boolean = false,
        val unestablishedBikeCommitAllowed: Boolean = true,
        val fastWalkToBikeAllowed: Boolean = true
    )
    private data class GravityShiftWindow(
        val deltaDeg: Double,
        val recInclinationDeg: Double,
        val prevInclinationDeg: Double,
        val recSdDeg: Double,
        val isCyclicOscillation: Boolean
    )

    private val gravitySamples = ArrayDeque<GravitySample>()
    private val gyroSamples = ArrayDeque<GyroSample>()
    private val baroSamples = ArrayDeque<BaroSample>()
    private val positionSamples = ArrayDeque<PositionSample>()
    private val gnssSpeedSamples = ArrayDeque<SpeedSample>()
    private val stepTimestampsMs = ArrayDeque<Long>()
    private val glanceTimestampsMs = ArrayDeque<Long>()

    private val accResampler = UniformGridResampler(ImuCadenceDspConstants.GRID_STEP_MS)
    private val impactBandPass = BiquadBandPass(ImuCadenceDspConstants.FS_HZ, ACCEL_IMPACT_HPF_HZ, ACCEL_IMPACT_LPF_HZ)
    private val impactRing = DoubleRingBuffer(ImuCadenceDspConstants.WINDOW_SAMPLES)
    private val worldZRing = DoubleRingBuffer(ImuCadenceDspConstants.WINDOW_SAMPLES)
    private var lastWorldZTimestampMs: Long = Long.MIN_VALUE
    private var lastAccGridTsMs: Long = Long.MIN_VALUE
    private var accGravInitialized: Boolean = false
    private val accGrav = DoubleArray(3)
    private var rotGravInitialized: Boolean = false
    private val rotGrav = DoubleArray(3)
    private var worldZUseRotVec: Boolean = false
    private var firstAccelTimestampMs: Long = Long.MIN_VALUE
    private var lastAccelTimestampMs: Long = Long.MIN_VALUE
    private var stepDetectorRegistered: Boolean = false

    private var lastGnssSpeedMps: Double? = null
    private var lastGnssTimestampMs: Long = Long.MIN_VALUE
    private var lastGnssAccuracyMeters: Double? = null
    private var lastGnssBearingDeg: Double? = null
    private var lastGnssBearingTimestampMs: Long = Long.MIN_VALUE
    private var estimatedGnssYawRateRadPerSec: Double = 0.0

    private var lastWheelSpeedMps: Double? = null
    private var lastWheelTimestampMs: Long = Long.MIN_VALUE

    private var sportHint: SportContextHint = SportContextHint.UNKNOWN
    private var sportSpeedPriors: SportSpeedPriors = sportSpeedPriors.clamped()
    private var firstSampleTimestampMs: Long = Long.MIN_VALUE
    private var lastEventTimestampMs: Long = Long.MIN_VALUE

    private var lastGlanceEventMs: Long = Long.MIN_VALUE
    private var lastHandlingEventMs: Long = Long.MIN_VALUE
    private var hasSeenGyro: Boolean = false
    private var hasSeenRotVec: Boolean = false
    private var committedMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN
    private var candidateMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN
    private var candidateSinceMs: Long = Long.MIN_VALUE
    private var nonStationarySinceMs: Long = Long.MIN_VALUE
    private var cyclingRegimeSinceMs: Long = Long.MIN_VALUE

    val currentMode: PhoneCarriageMode
        @Synchronized get() = committedMode

    @Synchronized
    fun setSportContext(hint: SportContextHint) {
        sportHint = hint
    }

    val currentSportSpeedPriors: SportSpeedPriors
        @Synchronized get() = sportSpeedPriors

    @Synchronized
    fun setSportSpeedPriors(priors: SportSpeedPriors) {
        sportSpeedPriors = priors.clamped()
    }

    /**
     * Records whether hardware `TYPE_STEP_DETECTOR` is actively registered (distinguishing
     * `stepDetectorActiveAndZero` from permission-denied/absent `stepDetectorUnavailable`; REQ-FIL-034.4).
     */
    @Synchronized
    fun setStepDetectorRegistered(registered: Boolean) {
        stepDetectorRegistered = registered
    }

    @Synchronized
    fun reset() {
        gravitySamples.clear()
        gyroSamples.clear()
        baroSamples.clear()
        positionSamples.clear()
        gnssSpeedSamples.clear()
        stepTimestampsMs.clear()
        glanceTimestampsMs.clear()
        accResampler.reset()
        impactBandPass.reset()
        impactRing.clear()
        worldZRing.clear()
        lastWorldZTimestampMs = Long.MIN_VALUE
        resetWorldZGravityState()
        firstAccelTimestampMs = Long.MIN_VALUE
        lastAccelTimestampMs = Long.MIN_VALUE
        lastGnssSpeedMps = null
        lastGnssTimestampMs = Long.MIN_VALUE
        lastGnssAccuracyMeters = null
        lastGnssBearingDeg = null
        lastGnssBearingTimestampMs = Long.MIN_VALUE
        estimatedGnssYawRateRadPerSec = 0.0
        lastWheelSpeedMps = null
        lastWheelTimestampMs = Long.MIN_VALUE
        firstSampleTimestampMs = Long.MIN_VALUE
        lastEventTimestampMs = Long.MIN_VALUE
        lastGlanceEventMs = Long.MIN_VALUE
        lastHandlingEventMs = Long.MIN_VALUE
        hasSeenGyro = false
        hasSeenRotVec = false
        committedMode = PhoneCarriageMode.UNKNOWN
        candidateMode = PhoneCarriageMode.UNKNOWN
        candidateSinceMs = Long.MIN_VALUE
        nonStationarySinceMs = Long.MIN_VALUE
        cyclingRegimeSinceMs = Long.MIN_VALUE
    }

    @Synchronized
    fun ingestRotationVector(rotationVector: FloatArray, timestampMs: Long) {
        if (rotationVector.size < 3) return
        val qx = rotationVector[0].toDouble()
        val qy = rotationVector[1].toDouble()
        val qz = rotationVector[2].toDouble()
        if (!qx.isFinite() || !qy.isFinite() || !qz.isFinite()) return

        val qw = if (rotationVector.size >= 4 && rotationVector[3].isFinite()) {
            rotationVector[3].toDouble()
        } else {
            sqrt(max(0.0, 1.0 - (qx * qx + qy * qy + qz * qz)))
        }

        // Row 2 of world->body or body->ENU matrix gives world +Z (Up) expressed in body frame
        val gx = 2.0 * (qx * qz - qw * qy)
        val gy = 2.0 * (qy * qz + qw * qx)
        val gz = 1.0 - 2.0 * (qx * qx + qy * qy)
        val norm = sqrt(gx * gx + gy * gy + gz * gz)
        if (!norm.isFinite() || norm < 1e-6) return

        if (timestampMs >= 0L) hasSeenRotVec = true
        val sample = GravitySample(timestampMs, gx / norm, gy / norm, gz / norm)
        noteTimestamp(timestampMs)
        gravitySamples.addLast(sample)
        pruneWindows(timestampMs)
        val shift = computeGravityShiftWindow(timestampMs)
        if (shift != null) {
            detectGlanceShift(timestampMs, shift)
            detectHandlingShift(timestampMs, shift)
        }
    }

    @Synchronized
    fun ingestGyro(
        worldYawRateRadPerSec: Double,
        rawGyroMagRadPerSec: Double = abs(worldYawRateRadPerSec),
        timestampMs: Long
    ) {
        if (!worldYawRateRadPerSec.isFinite() || !rawGyroMagRadPerSec.isFinite()) return
        if (timestampMs >= 0L) hasSeenGyro = true
        noteTimestamp(timestampMs)
        val refCourseRate = if (timestampMs - lastGnssBearingTimestampMs <= STALENESS_MS) {
            estimatedGnssYawRateRadPerSec
        } else {
            0.0
        }
        val yawResidual = abs(worldYawRateRadPerSec - refCourseRate)
        val absRawGyro = abs(rawGyroMagRadPerSec)
        gyroSamples.addLast(GyroSample(timestampMs, yawResidual, absRawGyro))
        pruneWindows(timestampMs)
        if (absRawGyro >= HANDLING_GYRO_PEAK_RAD_PER_SEC) {
            detectHandlingShift(timestampMs, null)
        }
    }

    @Synchronized
    fun ingestBarometerAltitude(baroAltitudeM: Double, timestampMs: Long) {
        if (!baroAltitudeM.isFinite()) return
        noteTimestamp(timestampMs)
        baroSamples.addLast(BaroSample(timestampMs, baroAltitudeM))
        pruneWindows(timestampMs)
    }

    /**
     * Ingests a signed 3-axis accelerometer sample (m/s²) onto a uniform 50-Hz time-based grid
     * for permission-free `2.4–3.6 Hz` running footstrike periodicity detection (REQ-FIL-034.4).
     */
    @Synchronized
    fun ingestAccelerometer(axMps2: Double, ayMps2: Double, azMps2: Double, timestampMs: Long) {
        if (!axMps2.isFinite() || !ayMps2.isFinite() || !azMps2.isFinite() || timestampMs < 0L) return
        val mag = sqrt(axMps2 * axMps2 + ayMps2 * ayMps2 + azMps2 * azMps2)
        if (!mag.isFinite()) return

        if (lastAccelTimestampMs > Long.MIN_VALUE && (timestampMs - lastAccelTimestampMs) > STALENESS_MS) {
            accResampler.reset()
            impactBandPass.reset()
            impactRing.clear()
            worldZRing.clear()
            lastWorldZTimestampMs = Long.MIN_VALUE
            resetWorldZGravityState()
            firstAccelTimestampMs = timestampMs
        }
        if (firstAccelTimestampMs == Long.MIN_VALUE || timestampMs < firstAccelTimestampMs) {
            firstAccelTimestampMs = timestampMs
        }
        lastAccelTimestampMs = max(lastAccelTimestampMs, timestampMs)
        noteTimestamp(timestampMs)
        accResampler.push(timestampMs, axMps2, ayMps2, azMps2, mag) { gridTsMs, ix, iy, iz, iMag ->
            impactRing.add(impactBandPass.step(iMag))
            updateWorldZSample(gridTsMs, ix, iy, iz)
        }
        pruneWindows(timestampMs)
    }

    private fun resetWorldZGravityState() {
        lastAccGridTsMs = Long.MIN_VALUE
        accGravInitialized = false
        accGrav.fill(0.0)
        resetWorldZRotGravState()
    }

    private fun resetWorldZRotGravState() {
        rotGravInitialized = false
        rotGrav.fill(0.0)
        worldZUseRotVec = false
    }

    private fun updateLowPassVec3(dst: DoubleArray, initialized: Boolean, x: Double, y: Double, z: Double): Boolean {
        if (!initialized) {
            dst[0] = x; dst[1] = y; dst[2] = z
        } else {
            dst[0] += WORLD_Z_GRAV_LPF_ALPHA_50HZ * (x - dst[0])
            dst[1] += WORLD_Z_GRAV_LPF_ALPHA_50HZ * (y - dst[1])
            dst[2] += WORLD_Z_GRAV_LPF_ALPHA_50HZ * (z - dst[2])
        }
        return true
    }

    private fun updateWorldZSample(gridTsMs: Long, ix: Double, iy: Double, iz: Double) {
        val gap = lastAccGridTsMs > Long.MIN_VALUE &&
            (gridTsMs <= lastAccGridTsMs || gridTsMs - lastAccGridTsMs > ImuCadenceDspConstants.GRID_STEP_MS)
        if (gap) resetWorldZGravityState()
        accGravInitialized = updateLowPassVec3(accGrav, accGravInitialized, ix, iy, iz)
        lastAccGridTsMs = gridTsMs
        val grav = gravitySamples.peekLast()
        if (grav == null || !isAbsTimestampDeltaWithin(gridTsMs, grav.timestampMs, WORLD_Z_ROTVEC_STALENESS_MS)) {
            resetWorldZRotGravState()
            return
        }
        rotGravInitialized = updateLowPassVec3(rotGrav, rotGravInitialized, grav.gx, grav.gy, grav.gz)
        val accMag = sqrt(accGrav[0] * accGrav[0] + accGrav[1] * accGrav[1] + accGrav[2] * accGrav[2])
        val rotMag = sqrt(rotGrav[0] * rotGrav[0] + rotGrav[1] * rotGrav[1] + rotGrav[2] * rotGrav[2])
        val cosAlign = if (accMag >= WORLD_Z_MIN_GRAVITY_MPS2 && rotMag >= WORLD_Z_MIN_ROT_NORM) {
            (rotGrav[0] * accGrav[0] + rotGrav[1] * accGrav[1] + rotGrav[2] * accGrav[2]) / (rotMag * accMag)
        } else {
            Double.NaN
        }
        val threshold = if (worldZUseRotVec) WORLD_Z_ROTVEC_EXIT_COS else WORLD_Z_ROTVEC_ENTER_COS
        worldZUseRotVec = cosAlign.isFinite() && cosAlign >= threshold
        val worldZ = when {
            worldZUseRotVec -> ix * grav.gx + iy * grav.gy + iz * grav.gz
            accMag >= WORLD_Z_MIN_GRAVITY_MPS2 -> (ix * accGrav[0] + iy * accGrav[1] + iz * accGrav[2]) / accMag
            else -> Double.NaN
        }
        if (worldZ.isFinite()) {
            val zGap = lastWorldZTimestampMs > Long.MIN_VALUE &&
                (gridTsMs <= lastWorldZTimestampMs ||
                    gridTsMs - lastWorldZTimestampMs > ImuCadenceDspConstants.GRID_STEP_MS)
            if (zGap) worldZRing.clear()
            worldZRing.add(worldZ)
            lastWorldZTimestampMs = gridTsMs
        }
    }

    @Synchronized
    fun ingestStepEvent(timestampMs: Long) {
        noteTimestamp(timestampMs)
        stepTimestampsMs.addLast(timestampMs)
        pruneWindows(timestampMs)
    }

    @Synchronized
    @JvmOverloads
    fun ingestGnssSpeed(
        speedMps: Double,
        bearingDeg: Double? = null,
        accuracyMeters: Double? = null,
        timestampMs: Long,
        latitude: Double? = null,
        longitude: Double? = null
    ) {
        if (timestampMs == Long.MIN_VALUE) return
        noteTimestamp(timestampMs)
        val isNewerOrEqualGnss = lastGnssTimestampMs == Long.MIN_VALUE || timestampMs >= lastGnssTimestampMs
        val accTrusted = isAccuracyTrusted(accuracyMeters)
        if (isNewerOrEqualGnss && speedMps.isFinite() && speedMps >= 0.0) {
            lastGnssTimestampMs = timestampMs
            lastGnssAccuracyMeters = accuracyMeters
            if (accTrusted) {
                lastGnssSpeedMps = speedMps
                gnssSpeedSamples.addLast(SpeedSample(timestampMs, speedMps))
            } else {
                lastGnssSpeedMps = null
                gnssSpeedSamples.removeIf { it.speedMps >= SportSpeedPriors.MIN_BIKE_SPEED_FLOOR_MPS }
            }
        }
        if (accTrusted &&
            latitude != null && longitude != null &&
            latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
            !(abs(latitude) < 1e-6 && abs(longitude) < 1e-6)
        ) {
            val prevPos = positionSamples.peekLast()
            if (prevPos == null || timestampMs >= prevPos.timestampMs) {
                positionSamples.addLast(PositionSample(timestampMs, latitude, longitude))
            }
        }
        if (isNewerOrEqualGnss) {
            val validBearing = bearingDeg != null && bearingDeg.isFinite() &&
                (accuracyMeters == null || (accuracyMeters.isFinite() && accuracyMeters <= 25.0))
            if (validBearing && speedMps.isFinite() && speedMps >= 1.2) {
                val safeBearing = bearingDeg
                val prevB = lastGnssBearingDeg
                val prevT = lastGnssBearingTimestampMs
                if (prevB != null && prevT > Long.MIN_VALUE && timestampMs > prevT && timestampMs - prevT <= 3_000L) {
                    // Geographic bearing increases clockwise; ENU yaw is counter-clockwise
                    val dBearingRad = UnicycleOdometryEkf.normalizeAngle(Math.toRadians(prevB - safeBearing))
                    val dtSec = (timestampMs - prevT) / 1000.0
                    estimatedGnssYawRateRadPerSec = (dBearingRad / dtSec).coerceIn(-3.0, 3.0)
                } else {
                    estimatedGnssYawRateRadPerSec = 0.0
                }
                lastGnssBearingDeg = safeBearing
                lastGnssBearingTimestampMs = timestampMs
            } else {
                estimatedGnssYawRateRadPerSec = 0.0
                lastGnssBearingDeg = null
                lastGnssBearingTimestampMs = Long.MIN_VALUE
            }
        }
        pruneWindows(if (lastEventTimestampMs != Long.MIN_VALUE) max(timestampMs, lastEventTimestampMs) else timestampMs)
    }

    @VisibleForTesting
    @Synchronized
    internal fun currentEstimatedGnssYawRateRadPerSecForTest(): Double = estimatedGnssYawRateRadPerSec

    @VisibleForTesting
    @Synchronized
    internal fun lastHandlingEventMsForTest(): Long = lastHandlingEventMs

    @VisibleForTesting
    @Synchronized
    internal fun lastGlanceEventMsForTest(): Long = lastGlanceEventMs

    @VisibleForTesting
    @Synchronized
    internal fun isWorldZUsingRotVecForTest(): Boolean = worldZUseRotVec

    @Synchronized
    fun ingestWheelSpeed(wheelSpeedMps: Double, timestampMs: Long) {
        if (!wheelSpeedMps.isFinite() || wheelSpeedMps < 0.0) return
        noteTimestamp(timestampMs)
        lastWheelSpeedMps = wheelSpeedMps
        lastWheelTimestampMs = timestampMs
        pruneWindows(timestampMs)
    }

    @Synchronized
    fun isGlanceActive(timestampMs: Long = lastEventTimestampMs): Boolean {
        return lastGlanceEventMs > Long.MIN_VALUE &&
            timestampMs >= lastGlanceEventMs &&
            (timestampMs - lastGlanceEventMs) <= GLANCE_ACTIVE_HOLD_MS
    }

    /**
     * Estimates active running step frequency in Hz when hardware step events are flowing,
     * or returns `null` when unavailable/stale.
     */
    @Synchronized
    fun currentStepFrequencyHz(nowMs: Long = lastEventTimestampMs): Double? {
        if (stepTimestampsMs.size < 3 || nowMs == Long.MIN_VALUE) return null
        val newest = stepTimestampsMs.peekLast() ?: return null
        if (nowMs - newest > STEP_ACTIVE_TIMEOUT_MS) return null
        val oldest = stepTimestampsMs.peekFirst() ?: return null
        val spanSec = (newest - oldest) / 1000.0
        if (spanSec < 1.0) return null
        return ((stepTimestampsMs.size - 1) / spanSec).coerceIn(0.4, 5.0)
    }

    /**
     * Returns `true` strictly when periodic running footstrikes (`>= 2.25 Hz`) are active via
     * hardware `TYPE_STEP_DETECTOR` OR permission-free 50-Hz accelerometer periodicity (`REQ-FIL-044.2`).
     */
    @Synchronized
    fun hasActiveRunFootstrike(nowMs: Long = lastEventTimestampMs): Boolean {
        if (nowMs == Long.MIN_VALUE || firstSampleTimestampMs == Long.MIN_VALUE) return false
        val effectiveNowMs = if (lastEventTimestampMs != Long.MIN_VALUE && nowMs < lastEventTimestampMs) {
            lastEventTimestampMs
        } else {
            nowMs
        }
        pruneWindows(effectiveNowMs)
        val stepFreqHz = currentStepFrequencyHz(effectiveNowMs)
        if (stepFreqHz != null && stepFreqHz >= ACTIVE_FOOTSTRIKE_MIN_HZ) return true
        val effSpd = effectiveSpeedMps(effectiveNowMs)
        val susSpd = sustainedGnssSpeedMps(effectiveNowMs)
        val bikeSpd = if (effSpd != null && susSpd != null) maxOf(effSpd, susSpd) else susSpd ?: effSpd
        if (isAccelOnlyFootstrikeBlocked(effSpd, bikeSpd)) return false
        val accelEval = evaluateAccelFootstrike(effectiveNowMs)
        return accelEval.footstrikeFreqHz != null && accelEval.footstrikeFreqHz >= ACTIVE_FOOTSTRIKE_MIN_HZ
    }

    /**
     * Evaluates the sliding feature window at [nowMs] and returns the hysteresis-stabilized [PhoneCarriageMode].
     */
    @Synchronized
    fun classify(nowMs: Long = lastEventTimestampMs): PhoneCarriageMode {
        if (nowMs == Long.MIN_VALUE || firstSampleTimestampMs == Long.MIN_VALUE) {
            return committedMode
        }
        // REQ-FIL-042.3: Defensive monotonic guard prevents lagged cross-sensor timestamps from
        // seeding candidateSinceMs in the past relative to lastEventTimestampMs and bypassing dwell.
        val effectiveNowMs = if (lastEventTimestampMs != Long.MIN_VALUE && nowMs < lastEventTimestampMs) {
            lastEventTimestampMs
        } else {
            nowMs
        }
        pruneWindows(effectiveNowMs)

        val rawEval = evaluateRawCandidate(effectiveNowMs)
        val rawCandidate = rawEval.mode
        if (rawCandidate == PhoneCarriageMode.UNKNOWN) {
            candidateSinceMs = Long.MIN_VALUE
            nonStationarySinceMs = Long.MIN_VALUE
            return committedMode
        }

        val canCommitCandidate = !rawCandidate.isCyclingMode() || rawEval.unestablishedBikeCommitAllowed
        if (committedMode == PhoneCarriageMode.UNKNOWN) {
            val elapsedMs = effectiveNowMs - firstSampleTimestampMs
            if (canCommitCandidate && (elapsedMs >= MIN_WARMUP_MS || hasStrongDirectEvidence(effectiveNowMs, rawCandidate))) {
                commitMode(rawCandidate, effectiveNowMs, seedCandidateSinceMs = effectiveNowMs)
            }
            return committedMode
        }

        if (rawCandidate == committedMode) {
            candidateMode = committedMode
            candidateSinceMs = Long.MIN_VALUE
            nonStationarySinceMs = Long.MIN_VALUE
            return committedMode
        }

        // Option 4A (REQ-FIL-073.2): Never bypass dismountHysteresisMs (0 ms) on isGlanceActive while in RUN_WAIST_HIP.
        val canFastGlanceCommit = committedMode.isRunningMode() && committedMode != PhoneCarriageMode.RUN_WAIST_HIP
        if (canFastGlanceCommit && rawCandidate == PhoneCarriageMode.RUN_HANDHELD && isGlanceActive(effectiveNowMs)) {
            commitMode(rawCandidate, effectiveNowMs)
            return committedMode
        }

        // REQ-FIL-043.1 / REQ-FIL-043.2: Track continuous non-stationary dwell while committedMode == STATIONARY
        // so subclass shifts (WALKING_TRANSITION -> BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET) never reset the exit timer,
        // and shorten exit dwell to <= 1.0 s when unambiguous high-confidence motion holds.
        if (committedMode == PhoneCarriageMode.STATIONARY) {
            if (nonStationarySinceMs == Long.MIN_VALUE) {
                nonStationarySinceMs = effectiveNowMs
            }
            candidateMode = rawCandidate
            candidateSinceMs = nonStationarySinceMs
            val exitDwellMs = if (rawEval.unambiguousMotionExit) {
                minOf(dismountHysteresisMs, STATIONARY_FAST_EXIT_DWELL_MS)
            } else {
                dismountHysteresisMs
            }
            if (canCommitCandidate && effectiveNowMs - nonStationarySinceMs >= exitDwellMs) {
                commitMode(rawCandidate, effectiveNowMs)
            }
            return committedMode
        }
        nonStationarySinceMs = Long.MIN_VALUE

        if (candidateMode != rawCandidate || candidateSinceMs == Long.MIN_VALUE) {
            candidateMode = rawCandidate
            candidateSinceMs = effectiveNowMs
            return committedMode
        }

        val baseDwellMs = requiredDwellMs(
            committedMode, rawCandidate, rawEval.waistExtractionCorroborated, rawEval.fastWalkToBikeAllowed
        )
        val canTransition = if (isUnlikelyDirectSwap(committedMode, rawCandidate)) {
            val inStartupRefinement = candidateSinceMs - firstSampleTimestampMs <= STARTUP_REFINEMENT_WINDOW_MS ||
                (cyclingRegimeSinceMs > Long.MIN_VALUE &&
                    (candidateSinceMs - cyclingRegimeSinceMs) in 0L..POST_MOUNT_REFINEMENT_WINDOW_MS)
            val handlingRecent = isTimestampWithin(effectiveNowMs, lastHandlingEventMs, HANDLING_MEMORY_MS)
            when {
                inStartupRefinement -> effectiveNowMs - candidateSinceMs >= baseDwellMs
                handlingRecent -> effectiveNowMs - maxOf(candidateSinceMs, lastHandlingEventMs) >= baseDwellMs
                else -> effectiveNowMs - candidateSinceMs >= maxOf(baseDwellMs, UNLIKELY_TRANSITION_FALLBACK_DWELL_MS)
            }
        } else {
            effectiveNowMs - candidateSinceMs >= baseDwellMs
        }
        if (canTransition && canCommitCandidate) {
            commitMode(rawCandidate, effectiveNowMs)
        }
        return committedMode
    }

    private fun commitMode(newMode: PhoneCarriageMode, nowMs: Long, seedCandidateSinceMs: Long = Long.MIN_VALUE) {
        val prevMode = committedMode
        cyclingRegimeSinceMs = when {
            !newMode.isCyclingMode() -> Long.MIN_VALUE
            !prevMode.isCyclingMode() -> if (prevMode == PhoneCarriageMode.UNKNOWN) Long.MIN_VALUE else nowMs
            else -> cyclingRegimeSinceMs
        }
        committedMode = newMode
        candidateMode = newMode
        candidateSinceMs = seedCandidateSinceMs
        nonStationarySinceMs = Long.MIN_VALUE
    }

    /**
     * Identifies physically unlikely direct mid-motion carriage swaps (`REQ-FIL-050.2`, `ATT-9710`)
     * that require a recent handling/reorientation burst (with post-handling settled dwell) or a
     * sustained `60 s` fallback dwell. Leaves `BIKE_JERSEY_BACK -> BIKE_FRONT_POCKET` fast for
     * startup refinement once rhythmic pedaling begins.
     */
    private fun isUnlikelyDirectSwap(from: PhoneCarriageMode, to: PhoneCarriageMode): Boolean = when {
        from == PhoneCarriageMode.BIKE_FRONT_POCKET && to == PhoneCarriageMode.BIKE_JERSEY_BACK -> true
        from == PhoneCarriageMode.BIKE_FRONT_POCKET && to == PhoneCarriageMode.BIKE_HANDLEBAR -> true
        from == PhoneCarriageMode.BIKE_HANDLEBAR && to == PhoneCarriageMode.BIKE_FRONT_POCKET -> true
        from == PhoneCarriageMode.BIKE_JERSEY_BACK && to == PhoneCarriageMode.BIKE_HANDLEBAR -> true
        from == PhoneCarriageMode.BIKE_HANDLEBAR && to == PhoneCarriageMode.BIKE_JERSEY_BACK -> true
        from == PhoneCarriageMode.RUN_WAIST_HIP && to == PhoneCarriageMode.RUN_BICEP_ARM -> true
        from == PhoneCarriageMode.RUN_BICEP_ARM && to == PhoneCarriageMode.RUN_WAIST_HIP -> true
        else -> false
    }

    /**
     * Asymmetric dwell hysteresis (REQ-FIL-035.3, REQ-FIL-039.3):
     * - `RUN_* -> WALKING_TRANSITION`: `mountHysteresisMs` (4.0 s default) to reject brief canopy GPS dips.
     * - Non-glance `RUN_WAIST_HIP -> RUN_HANDHELD`: `maxOf(mountHysteresisMs, 10_000L)` to suppress belt chatter.
     * - Other non-glance intra-run `RUN_* -> RUN_*`: `maxOf(mountHysteresisMs, 6_000L)`.
     * - `WALKING_TRANSITION -> BIKE_*` without established cycling hint (`sportHint != CYCLING`) and
     *   `< 3` fresh cycling-speed GNSS fixes: `mountHysteresisMs` (4.0 s default; `REQ-FIL-103.1`)
     *   to reject 1–2 spike bursts while preserving `2.0 s` dwell for `>= 3` fixes (`REQ-FIL-053.2`).
     * - `WALKING_TRANSITION -> RUN_*`, `RUN_* -> STATIONARY`, `STATIONARY <-> *`, and cycling-hint
     *   `BIKE_* <-> WALKING_TRANSITION`: fast `dismountHysteresisMs` (2.0 s default).
     */
    private fun requiredDwellMs(
        from: PhoneCarriageMode,
        to: PhoneCarriageMode,
        waistExtractionCorroborated: Boolean = false,
        fastWalkToBikeAllowed: Boolean = true
    ): Long = when {
        from.isRunningMode() && to == PhoneCarriageMode.WALKING_TRANSITION -> mountHysteresisMs
        from == PhoneCarriageMode.RUN_WAIST_HIP && to == PhoneCarriageMode.RUN_HANDHELD ->
            if (waistExtractionCorroborated) {
                dismountHysteresisMs
            } else {
                maxOf(mountHysteresisMs, WAIST_TO_HANDHELD_HYSTERESIS_MIN_MS)
            }
        from.isRunningMode() && to.isRunningMode() -> maxOf(mountHysteresisMs, INTRA_RUN_HYSTERESIS_MIN_MS)
        from == PhoneCarriageMode.BIKE_JERSEY_BACK && to == PhoneCarriageMode.BIKE_FRONT_POCKET ->
            maxOf(mountHysteresisMs, JERSEY_TO_FRONT_POCKET_HYSTERESIS_MIN_MS)
        from == PhoneCarriageMode.WALKING_TRANSITION && to.isCyclingMode() &&
            sportHint != SportContextHint.CYCLING && !fastWalkToBikeAllowed -> mountHysteresisMs
        from.isWalkingOrStationary() || to.isWalkingOrStationary() -> dismountHysteresisMs
        else -> mountHysteresisMs
    }

    private fun hasStrongDirectEvidence(nowMs: Long, candidate: PhoneCarriageMode): Boolean {
        val speed = effectiveSpeedMps(nowMs) ?: return false
        return candidate == PhoneCarriageMode.STATIONARY &&
            speed <= STATIONARY_SPEED_MPS &&
            gravitySamples.size >= 5
    }

    private fun evaluateRawCandidate(nowMs: Long): RawEvaluation {
        val wheelFresh = lastWheelTimestampMs > Long.MIN_VALUE && (nowMs - lastWheelTimestampMs) <= WHEEL_STALENESS_MS
        val wheelSpeed = if (wheelFresh) lastWheelSpeedMps else null
        val gnssFresh = lastGnssTimestampMs > Long.MIN_VALUE && (nowMs - lastGnssTimestampMs) <= STALENESS_MS
        val gnssSpeed = if (gnssFresh) lastGnssSpeedMps else null
        val gnssAccuracyTrusted = isAccuracyTrusted(lastGnssAccuracyMeters)
        val poorGnssAccuracy = gnssFresh && !gnssAccuracyTrusted
        val effectiveSpeed = effectiveSpeedMps(nowMs)

        val stepFreqHz = currentStepFrequencyHz(nowMs)
        val accelEval = evaluateAccelFootstrike(nowMs)
        val effectiveRunStepFreqHz = stepFreqHz ?: accelEval.footstrikeFreqHz

        val hasOrientation = gravitySamples.size >= 3
        val orientationStats = if (hasOrientation) computeOrientationStats() else null
        val hasGyro = gyroSamples.size >= 3
        val yawResidualRms = if (hasGyro) computeGyroRms { it.yawResidualRadPerSec } else null
        val rawGyroRms = if (hasGyro) computeGyroRms { it.rawMagRadPerSec } else null
        val baroStepRms = computeOneHzBaroStepRms()
        val glanceCount = glanceTimestampsMs.size
        val dominantFreqHz = estimateDominantOscillationHz(orientationStats, rawGyroRms)

        val quietImu = (!hasOrientation || (orientationStats!!.swingSdDeg < 2.5)) &&
            (!hasGyro || (rawGyroRms!! < 0.14)) &&
            effectiveRunStepFreqHz == null
        val hadPriorSpeedOrMode = committedMode != PhoneCarriageMode.UNKNOWN ||
            lastGnssTimestampMs > Long.MIN_VALUE ||
            lastWheelTimestampMs > Long.MIN_VALUE

        // Without any active speed/step reference: transition indoor GNSS outage + quiet IMU to STATIONARY
        // once a speed source/mode existed, while keeping pure IMU-only unit checks at neutral UNKNOWN (REQ-FIL-034.1).
        if (effectiveSpeed == null && (effectiveRunStepFreqHz == null || effectiveRunStepFreqHz < WALK_STEP_MIN_HZ)) {
            return if (hadPriorSpeedOrMode && (hasOrientation || hasGyro) && quietImu) {
                RawEvaluation(PhoneCarriageMode.STATIONARY)
            } else {
                RawEvaluation(PhoneCarriageMode.UNKNOWN)
            }
        }

        if (effectiveSpeed == null && !hasOrientation && !hasGyro && baroStepRms == null && effectiveRunStepFreqHz == null) {
            return RawEvaluation(PhoneCarriageMode.UNKNOWN)
        }

        val newerWalkEvidenceThanWheel = lastWheelTimestampMs == Long.MIN_VALUE ||
            (lastGnssTimestampMs > lastWheelTimestampMs + 1_500L && gnssSpeed != null && gnssSpeed <= WALK_MAX_SPEED_MPS)
        val wheelActiveMoving = wheelSpeed != null && wheelSpeed > 0.5 && !newerWalkEvidenceThanWheel

        // 1. Stationary detection (bakery counter, indoor outage, stagnant cached fix, poor-accuracy spike;
        //    REQ-FIL-034.1, REQ-FIL-043.3, REQ-FIL-103.2)
        val hasActiveWalkSteps = stepFreqHz != null && stepFreqHz in WALK_STEP_MIN_HZ..WALK_STEP_MAX_HZ
        val lowSpeed = effectiveSpeed != null && effectiveSpeed <= STATIONARY_SPEED_MPS
        val zeroSpeedNoWheel = !hasActiveWalkSteps &&
            effectiveSpeed != null && effectiveSpeed <= 0.10 &&
            (wheelSpeed == null || wheelSpeed <= 0.10)
        if (lowSpeed && (quietImu || zeroSpeedNoWheel)) {
            return RawEvaluation(PhoneCarriageMode.STATIONARY)
        }
        val positionStagnant = isPositionStagnant(nowMs)
        if (!wheelActiveMoving && (hasOrientation || hasGyro) && quietImu &&
            ((effectiveSpeed != null && effectiveSpeed <= QUIET_IMU_STATIONARY_SPEED_MPS) ||
                positionStagnant ||
                poorGnssAccuracy)
        ) {
            return RawEvaluation(PhoneCarriageMode.STATIONARY)
        }

        // REQ-FIL-043.2: Unambiguous high-confidence motion qualifies for <= 1.0 s STATIONARY exit.
        val gnssFastExit = effectiveSpeed != null &&
            effectiveSpeed >= STATIONARY_FAST_EXIT_SPEED_MPS &&
            gnssFresh &&
            gnssAccuracyTrusted &&
            !positionStagnant &&
            (!quietImu || hasConfirmedDisplacement(nowMs))
        val unambiguousMotionExit = wheelActiveMoving || gnssFastExit

        // Distinguish stepDetectorActiveAndZero / confirmed zero-footstrike accel from stepDetectorUnavailable
        // without misclassifying SensorHub step-batching gaps during high-impact trail running (REQ-FIL-034.4, REQ-FIL-039.1)
        val highRunningImpact = accelEval.impactRmsMps2 != null && accelEval.impactRmsMps2 >= EASY_RUN_IMPACT_RMS_MPS2
        val stepDetectorActiveAndZero = stepDetectorRegistered && effectiveRunStepFreqHz == null && !highRunningImpact
        val confirmedNoFootstrikes = stepDetectorActiveAndZero || accelEval.confirmedNoFootstrikes

        // Cycling guardrails: mask BIKE_* during Sport = RUN (< runCyclingMaskSpeedMps, no wheel),
        // whenever active running footstrikes (>= 2.25 Hz) hold without a moving wheel sensor, OR
        // when non-wheel effective speed sits below the bounded low-speed cycling floor (REQ-FIL-035.1, REQ-FIL-039.1, REQ-FIL-047.2).
        val priors = sportSpeedPriors
        val noMovingWheel = !wheelActiveMoving && (wheelSpeed == null || wheelSpeed <= RUN_CYCLING_MASK_WHEEL_MAX_MPS)
        val isEstablishedCycling = committedMode.isCyclingMode() || sportHint == SportContextHint.CYCLING
        val bikeLowSpeedFloorMps = when {
            confirmedNoFootstrikes && isEstablishedCycling -> SportSpeedPriors.MIN_BIKE_SPEED_FLOOR_MPS
            confirmedNoFootstrikes -> minOf(
                priors.minBikeSpeedMps,
                maxOf(SportSpeedPriors.MIN_BIKE_SPEED_FLOOR_MPS, priors.maxWalkSpeedMps)
            )
            else -> priors.minBikeSpeedMps
        }
        val runCyclingMaskSpeedMps = maxOf(RUN_CYCLING_MASK_SPEED_MPS, priors.maxRunSpeedMps)
        val sustainedBikeSpeedMps = sustainedGnssSpeedMps(nowMs) ?: effectiveSpeed
        val bikeSpeedEvalMps = when {
            effectiveSpeed == null -> null
            unambiguousMotionExit -> maxOf(effectiveSpeed, sustainedBikeSpeedMps ?: effectiveSpeed)
            else -> sustainedBikeSpeedMps ?: effectiveSpeed
        }
        val accelOnlyBlocked = stepFreqHz == null && isAccelOnlyFootstrikeBlocked(effectiveSpeed, bikeSpeedEvalMps)
        val admittedRunStepFreqHz = if (accelOnlyBlocked) null else effectiveRunStepFreqHz
        val hasActiveRunningCadence = admittedRunStepFreqHz != null &&
            admittedRunStepFreqHz >= ACTIVE_FOOTSTRIKE_MIN_HZ
        val suppressCyclingForRun = sportHint == SportContextHint.RUNNING &&
            noMovingWheel &&
            (effectiveSpeed == null || effectiveSpeed < runCyclingMaskSpeedMps)
        val suppressCyclingForFootstrikes = noMovingWheel && hasActiveRunningCadence
        val unestablishedBikeCommitAllowed = wheelActiveMoving || isEstablishedCycling || effectiveSpeed == null ||
            hasSustainedFreshBikeGnss(nowMs, bikeLowSpeedFloorMps)
        val fastWalkToBikeAllowed = wheelActiveMoving || isEstablishedCycling || effectiveSpeed == null ||
            hasSustainedFreshBikeGnss(nowMs, bikeLowSpeedFloorMps, MIN_FAST_WALK_TO_BIKE_GNSS_SAMPLES)
        val suppressCyclingForLowSpeed = !wheelActiveMoving &&
            bikeSpeedEvalMps != null &&
            bikeSpeedEvalMps < bikeLowSpeedFloorMps
        val suppressCycling = suppressCyclingForRun || suppressCyclingForFootstrikes || suppressCyclingForLowSpeed
        val suppressRunningForNoFootstrikes = !suppressCycling &&
            confirmedNoFootstrikes &&
            sportHint != SportContextHint.RUNNING

        // 2. Walking / Transition dismount detection (with easy-run guard; REQ-FIL-035.2, REQ-FIL-103.2)
        val walkingSpeedBand = effectiveSpeed != null && effectiveSpeed in WALK_MIN_SPEED_MPS..WALK_MAX_SPEED_MPS
        val walkingStepBand = hasActiveWalkSteps
        val easyRunSuppressWalk = sportHint == SportContextHint.RUNNING &&
            effectiveSpeed != null &&
            effectiveSpeed >= EASY_RUN_MIN_SPEED_MPS &&
            (
                (accelEval.impactRmsMps2 != null && accelEval.impactRmsMps2 >= EASY_RUN_IMPACT_RMS_MPS2) ||
                (effectiveRunStepFreqHz != null && effectiveRunStepFreqHz >= EASY_RUN_MIN_STEP_HZ) ||
                (effectiveSpeed >= EASY_RUN_FALLBACK_SPEED_MPS &&
                    (accelEval.impactRmsMps2 == null || accelEval.impactRmsMps2 >= ACCEL_IMPACT_MIN_RMS_MPS2))
            )
        if (!wheelActiveMoving) {
            if (!easyRunSuppressWalk && walkingStepBand && (effectiveSpeed == null || effectiveSpeed <= WALK_MAX_SPEED_MPS)) {
                return RawEvaluation(PhoneCarriageMode.WALKING_TRANSITION, unambiguousMotionExit)
            }
            if (!easyRunSuppressWalk && walkingSpeedBand) {
                val suppressWalkForNoFootstrikeClimb = !suppressCyclingForRun &&
                    confirmedNoFootstrikes &&
                    (bikeSpeedEvalMps ?: effectiveSpeed) >= maxOf(
                        CONFIRMED_NO_FOOTSTRIKE_WALK_SUPPRESS_SPEED_MPS,
                        bikeLowSpeedFloorMps
                    )
                val gyroOrSwingPresent = yawResidualRms == null || yawResidualRms >= 0.08 ||
                    (orientationStats != null && orientationStats.swingSdDeg >= 4.0)
                val isPendulumWalking = dominantFreqHz == null || dominantFreqHz in 0.60..1.12
                val isStepHarmonicWalking = dominantFreqHz != null && dominantFreqHz in 1.12..2.35 &&
                    (effectiveSpeed <= 2.15 || sportHint != SportContextHint.RUNNING)
                if (effectiveRunStepFreqHz == null &&
                    !suppressWalkForNoFootstrikeClimb &&
                    gyroOrSwingPresent &&
                    (isPendulumWalking || isStepHarmonicWalking)
                ) {
                    return RawEvaluation(PhoneCarriageMode.WALKING_TRANSITION, unambiguousMotionExit)
                }
            }
            // REQ-FIL-044.1 & REQ-FIL-047.2: Sub-running and sub-cycling non-wheel speeds without
            // running cadence or easy-run confirmation resolve directly to WALKING_TRANSITION
            // (closing (0.15, 0.35) bike-pushing and preventing all-(-Infinity) RUN_WAIST_HIP fallthrough,
            // while ignoring single lagged fused samples interleaved <= 1.2 s after >= bikeLowSpeedFloorMps GPS).
            val belowRunFloor = effectiveSpeed != null &&
                effectiveSpeed < RUN_MIN_SPEED_MPS &&
                !hasRecentHighSpeedSample(nowMs, INTERLEAVED_HIGH_SPEED_HOLD_MS, bikeLowSpeedFloorMps)
            val lowSpeedWalkShortCircuit = suppressCyclingForLowSpeed &&
                (confirmedNoFootstrikes || (effectiveSpeed != null && effectiveSpeed <= priors.maxWalkSpeedMps))
            if (!easyRunSuppressWalk &&
                (belowRunFloor || lowSpeedWalkShortCircuit) &&
                !hasActiveRunningCadence
            ) {
                return RawEvaluation(PhoneCarriageMode.WALKING_TRANSITION, unambiguousMotionExit)
            }
        }

        // 3. Score cycling vs running carriage regimes (kinematic footstrikes prioritized over speed cutoffs; REQ-FIL-034.4, REQ-FIL-035.1)

        var cyclingPrior = 0.0
        var runningPrior = 0.0
        when {
            wheelActiveMoving -> cyclingPrior += 6.0
            hasActiveRunningCadence -> runningPrior += 5.0
            else -> {
                if (sportHint == SportContextHint.CYCLING) cyclingPrior += 2.5
                if (sportHint == SportContextHint.RUNNING) runningPrior += 2.5
                if (effectiveSpeed != null) {
                    when {
                        effectiveSpeed >= 5.5 -> cyclingPrior += 3.0
                        confirmedNoFootstrikes && effectiveSpeed >= CONFIRMED_NO_FOOTSTRIKE_BIKE_PRIOR_SPEED_MPS -> {
                            cyclingPrior += 1.5
                        }
                        !confirmedNoFootstrikes && sportHint != SportContextHint.CYCLING &&
                            effectiveSpeed in 2.2..4.6 && wheelSpeed == null -> {
                            runningPrior += 0.6
                        }
                    }
                }
            }
        }

        // Handlebar vs other fallback if zero IMU is available
        if (!hasOrientation && !hasGyro && baroStepRms == null) {
            return RawEvaluation(
                mode = if (suppressCycling || (!suppressRunningForNoFootstrikes && runningPrior > cyclingPrior)) {
                    PhoneCarriageMode.RUN_WAIST_HIP
                } else {
                    PhoneCarriageMode.BIKE_HANDLEBAR
                },
                unambiguousMotionExit = unambiguousMotionExit,
                unestablishedBikeCommitAllowed = unestablishedBikeCommitAllowed,
                fastWalkToBikeAllowed = fastWalkToBikeAllowed
            )
        }

        val sBikeHandlebar = if (suppressCycling) Double.NEGATIVE_INFINITY
            else cyclingPrior + PhoneCarriageModeScorer.scoreBikeHandlebar(
                orientationStats, yawResidualRms, baroStepRms, effectiveSpeed
            )
        val sBikeJersey = if (suppressCycling) Double.NEGATIVE_INFINITY
            else cyclingPrior + PhoneCarriageModeScorer.scoreBikeJerseyBack(
                orientationStats, yawResidualRms, rawGyroRms, baroStepRms
            )
        val sBikeFrontPocket = if (suppressCycling) Double.NEGATIVE_INFINITY
            else cyclingPrior + PhoneCarriageModeScorer.scoreBikeFrontPocket(
                orientationStats, yawResidualRms, rawGyroRms, baroStepRms, dominantFreqHz
            )
        val allowGlance = hasActiveRunningCadence ||
            sportHint == SportContextHint.RUNNING || committedMode.isRunningMode()
        val worldZArmSwing = if (isTimestampWithin(nowMs, lastWorldZTimestampMs, WORLD_Z_ROTVEC_STALENESS_MS)) {
            PhoneCarriageModeScorer.computeWorldZArmSwing(worldZRing, admittedRunStepFreqHz)
        } else {
            null
        }
        val isHandlingRecent = isTimestampWithin(nowMs, lastHandlingEventMs, HANDLING_MEMORY_MS)
        val isWaistGlanceCorroborated = worldZArmSwing?.isArmSwingCorroborated == true ||
            (isHandlingRecent && worldZArmSwing?.isPelvisLocked != true)
        val effectiveGlanceCount = if (committedMode == PhoneCarriageMode.RUN_WAIST_HIP && !isWaistGlanceCorroborated) {
            0
        } else {
            glanceCount
        }
        val waistExtractionCorroborated = isWaistGlanceCorroborated && (glanceCount >= 1 || isHandlingRecent)
        val sRunWaist = if (suppressRunningForNoFootstrikes) Double.NEGATIVE_INFINITY else runningPrior +
            PhoneCarriageModeScorer.scoreRunWaistHip(
                orientationStats, yawResidualRms, rawGyroRms, baroStepRms,
                admittedRunStepFreqHz, worldZArmSwing, effectiveGlanceCount, allowGlance
            )
        val sRunBicep = if (suppressRunningForNoFootstrikes) Double.NEGATIVE_INFINITY else runningPrior +
            PhoneCarriageModeScorer.scoreRunBicepArm(
                orientationStats, yawResidualRms, rawGyroRms, baroStepRms,
                dominantFreqHz, admittedRunStepFreqHz, worldZArmSwing, effectiveGlanceCount, allowGlance
            )
        val sRunHandheld = if (suppressRunningForNoFootstrikes) Double.NEGATIVE_INFINITY else runningPrior +
            PhoneCarriageModeScorer.scoreRunHandheld(
                orientationStats, yawResidualRms, rawGyroRms, baroStepRms,
                worldZArmSwing, effectiveGlanceCount, allowGlance
            )

        var bestMode = if (suppressCycling) PhoneCarriageMode.RUN_WAIST_HIP else PhoneCarriageMode.BIKE_HANDLEBAR
        var bestScore = if (suppressCycling) sRunWaist else sBikeHandlebar
        if (!suppressCycling) {
            if (sBikeJersey > bestScore) { bestScore = sBikeJersey; bestMode = PhoneCarriageMode.BIKE_JERSEY_BACK }
            if (sBikeFrontPocket > bestScore) { bestScore = sBikeFrontPocket; bestMode = PhoneCarriageMode.BIKE_FRONT_POCKET }
            if (sRunWaist > bestScore) { bestScore = sRunWaist; bestMode = PhoneCarriageMode.RUN_WAIST_HIP }
        }
        if (sRunBicep > bestScore) { bestScore = sRunBicep; bestMode = PhoneCarriageMode.RUN_BICEP_ARM }
        if (sRunHandheld > bestScore) { bestScore = sRunHandheld; bestMode = PhoneCarriageMode.RUN_HANDHELD }

        val committedScore = when (committedMode) {
            PhoneCarriageMode.BIKE_HANDLEBAR -> sBikeHandlebar
            PhoneCarriageMode.BIKE_JERSEY_BACK -> sBikeJersey
            PhoneCarriageMode.BIKE_FRONT_POCKET -> sBikeFrontPocket
            PhoneCarriageMode.RUN_WAIST_HIP -> sRunWaist
            PhoneCarriageMode.RUN_BICEP_ARM -> sRunBicep
            PhoneCarriageMode.RUN_HANDHELD -> sRunHandheld
            else -> Double.NEGATIVE_INFINITY
        }
        val selectedMode = if (committedScore.isFinite() && bestMode != committedMode &&
            bestScore < committedScore + SCORE_MARGIN
        ) {
            committedMode
        } else {
            bestMode
        }
        return RawEvaluation(
            selectedMode, unambiguousMotionExit, waistExtractionCorroborated,
            unestablishedBikeCommitAllowed, fastWalkToBikeAllowed
        )
    }

    private fun isTimestampWithin(nowMs: Long, tsMs: Long, maxAgeMs: Long): Boolean {
        return tsMs > Long.MIN_VALUE && nowMs >= tsMs && (nowMs - tsMs) <= maxAgeMs
    }

    private fun isAbsTimestampDeltaWithin(aMs: Long, bMs: Long, maxDeltaMs: Long): Boolean {
        if (aMs == Long.MIN_VALUE || bMs == Long.MIN_VALUE) return false
        return if (aMs >= bMs) (aMs - bMs) <= maxDeltaMs else (bMs - aMs) <= maxDeltaMs
    }

    private fun isAccelOnlyFootstrikeBlocked(effectiveSpeed: Double?, bikeSpeedEvalMps: Double?): Boolean {
        val runMaskSpeed = maxOf(RUN_CYCLING_MASK_SPEED_MPS, sportSpeedPriors.maxRunSpeedMps)
        if (stepDetectorRegistered && effectiveSpeed != null && effectiveSpeed >= runMaskSpeed) return true
        val cyclingGuard = committedMode.isCyclingMode() ||
            (sportHint == SportContextHint.CYCLING && !committedMode.isRunningMode())
        val speedEval = bikeSpeedEvalMps ?: effectiveSpeed
        val speedGuard = minOf(sportSpeedPriors.maxRunSpeedMps, ACCEL_ONLY_CYCLING_GUARD_SPEED_MPS)
        return cyclingGuard && (stepDetectorRegistered || (speedEval != null && speedEval >= speedGuard))
    }

    /**
     * Computes trailing [BIKE_SPEED_FLOOR_WINDOW_MS] mean GNSS speed so single-second noisy walking
     * spikes (e.g. cold-start `2.26 m/s` on `2026-11-23_171814`) cannot trigger `BIKE_*` while
     * lagged sub-`2.0 m/s` fused samples interleaved with `3.5 m/s` GPS cannot reset a cycling mount.
     */
    private fun sustainedGnssSpeedMps(nowMs: Long): Double? {
        if (gnssSpeedSamples.isEmpty()) return null
        val cutoff = nowMs - BIKE_SPEED_FLOOR_WINDOW_MS
        var sum = 0.0
        var count = 0
        for (s in gnssSpeedSamples) {
            if (s.timestampMs >= cutoff) {
                sum += s.speedMps
                count++
            }
        }
        return if (count > 0) sum / count else null
    }

    private fun hasSustainedFreshBikeGnss(
        nowMs: Long,
        minSpeedMps: Double,
        minSamples: Int = MIN_UNESTABLISHED_BIKE_GNSS_SAMPLES
    ): Boolean {
        if (gnssSpeedSamples.isEmpty()) return false
        val cutoff = nowMs - BIKE_SPEED_FLOOR_WINDOW_MS
        var count = 0
        var lastQualifyingTs = Long.MIN_VALUE
        for (s in gnssSpeedSamples) {
            if (s.timestampMs >= cutoff && s.speedMps >= minSpeedMps && s.timestampMs != lastQualifyingTs) {
                count++
                lastQualifyingTs = s.timestampMs
            }
        }
        return count >= minSamples &&
            lastQualifyingTs != Long.MIN_VALUE &&
            (nowMs - lastQualifyingTs) in 0L..UNESTABLISHED_BIKE_FRESH_MAX_AGE_MS
    }

    private fun hasRecentHighSpeedSample(nowMs: Long, windowMs: Long, minSpeedMps: Double): Boolean {
        val cutoff = nowMs - windowMs
        for (s in gnssSpeedSamples) {
            if (s.timestampMs >= cutoff && s.speedMps >= minSpeedMps) return true
        }
        return false
    }

    private fun effectiveSpeedMps(nowMs: Long): Double? {
        val wheelFresh = lastWheelTimestampMs > Long.MIN_VALUE && (nowMs - lastWheelTimestampMs) <= WHEEL_STALENESS_MS
        val gnssFresh = lastGnssTimestampMs > Long.MIN_VALUE && (nowMs - lastGnssTimestampMs) <= STALENESS_MS
        val g = if (gnssFresh) lastGnssSpeedMps else null
        val newerWalkEvidence = lastWheelTimestampMs > Long.MIN_VALUE &&
            lastGnssTimestampMs > lastWheelTimestampMs + 1_500L &&
            g != null && g <= WALK_MAX_SPEED_MPS
        val w = if (wheelFresh && !newerWalkEvidence) lastWheelSpeedMps else null
        return when {
            w != null && w > 0.2 -> w
            g != null -> g
            else -> w
        }
    }

    private fun computeOrientationStats(): OrientationStats {
        val n = gravitySamples.size
        var sumGx = 0.0
        var sumGy = 0.0
        var sumGz = 0.0
        for (s in gravitySamples) {
            sumGx += s.gx
            sumGy += s.gy
            sumGz += s.gz
        }
        val norm = sqrt(sumGx * sumGx + sumGy * sumGy + sumGz * sumGz).coerceAtLeast(1e-6)
        val mx = sumGx / norm
        val my = sumGy / norm
        val mz = sumGz / norm
        val meanInclinationDeg = Math.toDegrees(acos(abs(mz).coerceIn(0.0, 1.0)))

        var varX = 0.0
        var varY = 0.0
        var varZ = 0.0
        for (s in gravitySamples) {
            varX += abs(s.gx - mx)
            varY += abs(s.gy - my)
            varZ += abs(s.gz - mz)
        }
        val useX = varX >= varY && varX >= varZ
        val useY = !useX && varY >= varZ

        val angles = DoubleArray(n)
        val ts = LongArray(n)
        var sumSq = 0.0
        var idx = 0
        for (s in gravitySamples) {
            val dot = (s.gx * mx + s.gy * my + s.gz * mz).coerceIn(-1.0, 1.0)
            val angDeg = Math.toDegrees(acos(dot))
            val deltaComponent = when {
                useX -> s.gx - mx
                useY -> s.gy - my
                else -> s.gz - mz
            }
            angles[idx] = if (deltaComponent >= 0.0) angDeg else -angDeg
            ts[idx] = s.timestampMs
            sumSq += angDeg * angDeg
            idx++
        }
        val sdDeg = sqrt(sumSq / n)
        return OrientationStats(meanInclinationDeg, sdDeg, angles, ts)
    }

    private inline fun computeGyroRms(selector: (GyroSample) -> Double): Double {
        var sumSq = 0.0
        for (s in gyroSamples) {
            val v = selector(s)
            sumSq += v * v
        }
        return sqrt(sumSq / gyroSamples.size)
    }

    private fun computeOneHzBaroStepRms(): Double? {
        if (baroSamples.size < 2) return null
        val bucketValues = mutableListOf<Pair<Long, Double>>()
        var bucketSec = Long.MIN_VALUE
        var sumAlt = 0.0
        var count = 0
        for (s in baroSamples) {
            val sec = s.timestampMs / 1_000L
            if (bucketSec == Long.MIN_VALUE) {
                bucketSec = sec
            }
            if (sec != bucketSec && count > 0) {
                bucketValues.add(bucketSec to (sumAlt / count))
                bucketSec = sec
                sumAlt = 0.0
                count = 0
            }
            sumAlt += s.altitudeM
            count++
        }
        if (count > 0) {
            bucketValues.add(bucketSec to (sumAlt / count))
        }
        if (bucketValues.size < 2) return null

        var sumSq = 0.0
        var steps = 0
        for (i in 1 until bucketValues.size) {
            val dtSec = (bucketValues[i].first - bucketValues[i - 1].first).toDouble()
            if (dtSec in 0.5..3.0) {
                val vz = (bucketValues[i].second - bucketValues[i - 1].second) / dtSec
                sumSq += vz * vz
                steps++
            }
        }
        return if (steps > 0) sqrt(sumSq / steps) else null
    }

    private fun estimateDominantOscillationHz(o: OrientationStats?, rawGyroRms: Double?): Double? {
        if (o != null && o.oscillationAnglesDeg.size >= 8 && o.swingSdDeg >= 2.0) {
            val n = o.oscillationAnglesDeg.size
            var sum = 0.0
            for (i in 0 until n) sum += o.oscillationAnglesDeg[i]
            val mean = sum / n
            var firstCrossTs = Long.MIN_VALUE
            var lastCrossTs = Long.MIN_VALUE
            var crossCount = 0
            for (i in 1 until n) {
                val prev = o.oscillationAnglesDeg[i - 1] - mean
                val curr = o.oscillationAnglesDeg[i] - mean
                if (prev < 0.0 && curr >= 0.0) {
                    val ts = o.timestampsMs[i]
                    if (firstCrossTs == Long.MIN_VALUE) firstCrossTs = ts
                    lastCrossTs = ts
                    crossCount++
                }
            }
            if (crossCount >= 2) {
                val spanSec = (lastCrossTs - firstCrossTs) / 1000.0
                if (spanSec >= 1.0) {
                    return ((crossCount - 1) / spanSec).coerceIn(0.3, 5.0)
                }
            }
        }
        // Fallback when rotation vector absent: count mean crossings directly without heap list allocations
        if (gyroSamples.size >= 8 && (rawGyroRms ?: 0.0) >= 0.15) {
            var sum = 0.0
            for (s in gyroSamples) sum += s.yawResidualRadPerSec
            val mean = sum / gyroSamples.size
            var firstCrossTs = Long.MIN_VALUE
            var lastCrossTs = Long.MIN_VALUE
            var crossCount = 0
            var prevDiff = Double.NaN
            for (s in gyroSamples) {
                val currDiff = s.yawResidualRadPerSec - mean
                if (!prevDiff.isNaN() && prevDiff < 0.0 && currDiff >= 0.0) {
                    if (firstCrossTs == Long.MIN_VALUE) firstCrossTs = s.timestampMs
                    lastCrossTs = s.timestampMs
                    crossCount++
                }
                prevDiff = currDiff
            }
            if (crossCount >= 2) {
                val spanSec = (lastCrossTs - firstCrossTs) / 1000.0
                if (spanSec >= 1.0) {
                    return ((crossCount - 1) / spanSec).coerceIn(0.3, 5.0)
                }
            }
        }
        return null
    }

    private fun evaluateAccelFootstrike(nowMs: Long): AccelFootstrikeEval {
        if (lastAccelTimestampMs == Long.MIN_VALUE || firstAccelTimestampMs == Long.MIN_VALUE) {
            return AccelFootstrikeEval(null, false)
        }
        if ((nowMs - lastAccelTimestampMs) > STALENESS_MS) {
            return AccelFootstrikeEval(null, false)
        }
        if ((lastAccelTimestampMs - firstAccelTimestampMs) < ACCEL_IMPACT_MIN_SPAN_MS ||
            impactRing.size < ACCEL_IMPACT_MIN_SAMPLES
        ) {
            return AccelFootstrikeEval(null, false)
        }
        val impactRms = impactRing.recentRms(impactRing.size)
        val finiteImpactRms = impactRms.takeIf { it.isFinite() }
        if (finiteImpactRms == null || finiteImpactRms < ACCEL_IMPACT_MIN_RMS_MPS2) {
            return AccelFootstrikeEval(null, true, finiteImpactRms)
        }
        val lagResult = findFundamentalLagResult(
            minLag = ACCEL_ACF_MIN_LAG,
            maxLag = ACCEL_ACF_MAX_LAG,
            minOverlap = ACCEL_ACF_MIN_OVERLAP,
            availableSamples = impactRing.size,
            minPeakCorrelation = ACCEL_ACF_MIN_CORRELATION
        ) { lag -> impactRing.normalizedCorrelation(lag) }
        if (lagResult != null && lagResult.peakCorrelation >= ACCEL_ACF_MIN_CORRELATION && lagResult.lagSamples > 0.0) {
            val freqHz = (ImuCadenceDspConstants.FS_HZ / lagResult.lagSamples).coerceIn(2.25, 4.0)
            return AccelFootstrikeEval(freqHz, false, finiteImpactRms)
        }
        // High running-grade vertical impacts (>= 1.8 m/s^2) during temporary uneven-trail ACF dips
        // must not confirm "no footstrikes" (REQ-FIL-039.1).
        return AccelFootstrikeEval(null, finiteImpactRms < EASY_RUN_IMPACT_RMS_MPS2, finiteImpactRms)
    }

    private fun isPositionStagnant(nowMs: Long): Boolean {
        if (positionSamples.size < 3) return false
        val first = positionSamples.peekFirst() ?: return false
        val last = positionSamples.peekLast() ?: return false
        if ((nowMs - last.timestampMs) > STALENESS_MS) return false
        if ((last.timestampMs - first.timestampMs) < STAGNANT_POSITION_MIN_SPAN_MS) return false
        val cosLat = cos(Math.toRadians(first.lat))
        for (s in positionSamples) {
            val dN = Math.toRadians(s.lat - first.lat) * EARTH_RADIUS_METERS
            val dE = Math.toRadians(s.lon - first.lon) * EARTH_RADIUS_METERS * cosLat
            if (hypot(dE, dN) >= STAGNANT_POSITION_MAX_SPREAD_M) return false
        }
        return true
    }

    /**
     * Validates GNSS accuracy (`null` or `(0.0, 20.0] m`) for speed/position admission & fast exit (`REQ-FIL-043.2`/`.3`, `REQ-FIL-053.1`).
     */
    private fun isAccuracyTrusted(accuracyMeters: Double?): Boolean {
        return accuracyMeters == null ||
            (accuracyMeters.isFinite() && accuracyMeters > 0.0 && accuracyMeters <= STATIONARY_FAST_EXIT_MAX_GNSS_ACCURACY_M)
    }

    /**
     * Returns `true` when buffered trusted-accuracy GNSS coordinates show fresh (`<= STALENESS_MS`)
     * real physical movement (`>= 10.0 m` Euclidean spread across `>= 2` fixes), corroborating
     * fast `STATIONARY` exit on quiet-IMU rigid handlebar mounts (`REQ-FIL-043.2`).
     */
    private fun hasConfirmedDisplacement(nowMs: Long): Boolean {
        if (positionSamples.size < 2) return false
        val first = positionSamples.peekFirst() ?: return false
        val last = positionSamples.peekLast() ?: return false
        if ((nowMs - last.timestampMs) > STALENESS_MS) return false
        val cosLat = cos(Math.toRadians(first.lat))
        for (s in positionSamples) {
            val dN = Math.toRadians(s.lat - first.lat) * EARTH_RADIUS_METERS
            val dE = Math.toRadians(s.lon - first.lon) * EARTH_RADIUS_METERS * cosLat
            if (hypot(dE, dN) >= STATIONARY_FAST_EXIT_MIN_DISPLACEMENT_M) return true
        }
        return false
    }

    private fun computeGravityShiftWindow(nowMs: Long): GravityShiftWindow? {
        if (gravitySamples.size < 6) return null
        var recX = 0.0; var recY = 0.0; var recZ = 0.0; var recN = 0
        var prevX = 0.0; var prevY = 0.0; var prevZ = 0.0; var prevN = 0
        var prevMinTs = Long.MAX_VALUE; var prevMaxTs = Long.MIN_VALUE
        for (s in gravitySamples) {
            val ageMs = nowMs - s.timestampMs
            if (ageMs in 0L..700L) {
                recX += s.gx; recY += s.gy; recZ += s.gz; recN++
            } else if (ageMs in GLANCE_PREV_MIN_AGE_MS..GLANCE_PREV_MAX_AGE_MS) {
                prevX += s.gx; prevY += s.gy; prevZ += s.gz; prevN++
                if (s.timestampMs < prevMinTs) prevMinTs = s.timestampMs
                if (s.timestampMs > prevMaxTs) prevMaxTs = s.timestampMs
            }
        }
        if (recN < 2 || prevN < 4 || (prevMaxTs - prevMinTs) < GLANCE_PREV_MIN_SPAN_MS) return null
        val rNorm = sqrt(recX * recX + recY * recY + recZ * recZ).coerceAtLeast(1e-6)
        val pNorm = sqrt(prevX * prevX + prevY * prevY + prevZ * prevZ).coerceAtLeast(1e-6)
        val rmx = recX / rNorm; val rmy = recY / rNorm; val rmz = recZ / rNorm
        val pmx = prevX / pNorm; val pmy = prevY / pNorm; val pmz = prevZ / pNorm
        val deltaDeg = Math.toDegrees(acos((rmx * pmx + rmy * pmy + rmz * pmz).coerceIn(-1.0, 1.0)))
        if (deltaDeg < GLANCE_SHIFT_THRESHOLD_DEG) return null

        val recInclinationDeg = Math.toDegrees(acos(abs(rmz).coerceIn(0.0, 1.0)))
        val prevInclinationDeg = Math.toDegrees(acos(abs(pmz).coerceIn(0.0, 1.0)))
        var recSumSq = 0.0; var prevSumSq = 0.0; var prevPeakDeg = 0.0
        for (s in gravitySamples) {
            val ageMs = nowMs - s.timestampMs
            if (ageMs in 0L..700L) {
                val ang = Math.toDegrees(acos((s.gx * rmx + s.gy * rmy + s.gz * rmz).coerceIn(-1.0, 1.0)))
                recSumSq += ang * ang
            } else if (ageMs in GLANCE_PREV_MIN_AGE_MS..GLANCE_PREV_MAX_AGE_MS) {
                val ang = Math.toDegrees(acos((s.gx * pmx + s.gy * pmy + s.gz * pmz).coerceIn(-1.0, 1.0)))
                prevSumSq += ang * ang
                if (ang > prevPeakDeg) prevPeakDeg = ang
            }
        }
        val recSdDeg = sqrt(recSumSq / recN)
        val prevSdDeg = sqrt(prevSumSq / prevN)
        val isCyclic = (recSdDeg > GLANCE_REC_OSCILLATING_SD_DEG && deltaDeg < GLANCE_REC_OSCILLATING_DELTA_RATIO * recSdDeg) ||
            (prevSdDeg >= GLANCE_PREV_CYCLIC_SD_DEG && deltaDeg <= GLANCE_PREV_ENVELOPE_RATIO * prevPeakDeg)
        return GravityShiftWindow(deltaDeg, recInclinationDeg, prevInclinationDeg, recSdDeg, isCyclic)
    }

    private fun detectGlanceShift(nowMs: Long, shift: GravityShiftWindow) {
        if (nowMs < 0L) return
        if (lastGlanceEventMs > Long.MIN_VALUE &&
            (nowMs < lastGlanceEventMs || (nowMs - lastGlanceEventMs) < GLANCE_DEBOUNCE_MS)
        ) return
        // Hardened viewing-angle & dual-path corroborated glance guard (REQ-FIL-039.2, REQ-FIL-052.1).
        if (shift.deltaDeg < GLANCE_SHIFT_THRESHOLD_DEG ||
            shift.recInclinationDeg > GLANCE_MAX_VIEWING_INCLINATION_DEG ||
            (shift.prevInclinationDeg - shift.recInclinationDeg) < GLANCE_MIN_INCLINATION_DROP_DEG ||
            shift.isCyclicOscillation
        ) return
        val corroborated = (hasSeenGyro && maxRecentRawGyroMag(nowMs, GLANCE_GYRO_WINDOW_MS) >= GLANCE_MIN_GYRO_PEAK_RAD_PER_SEC) ||
            (shift.recInclinationDeg <= GLANCE_SETTLED_VIEWING_INCLINATION_DEG && shift.recSdDeg <= GLANCE_SETTLED_MAX_SD_DEG)
        if (!corroborated) return
        lastGlanceEventMs = nowMs
        glanceTimestampsMs.addLast(nowMs)
    }

    private fun maxRecentRawGyroMag(nowMs: Long, windowMs: Long = HANDLING_BURST_WINDOW_MS): Double {
        var maxMag = 0.0
        for (s in gyroSamples) {
            val ageMs = nowMs - s.timestampMs
            if (ageMs in 0L..windowMs && s.rawMagRadPerSec > maxMag) {
                maxMag = s.rawMagRadPerSec
            }
        }
        return maxMag
    }

    /**
     * Direction-agnostic handling/reorientation detector (`REQ-FIL-050.1`, `ATT-9710`) supporting
     * gyro+gravity, gyro-free gravity-only, and rotvec-free gyro-only devices while rejecting
     * cyclic pedaling/running oscillations and delayed/negative timestamps.
     */
    private fun detectHandlingShift(nowMs: Long, precomputedShift: GravityShiftWindow? = null) {
        if (nowMs < 0L || nowMs == Long.MIN_VALUE) return
        if (lastHandlingEventMs > Long.MIN_VALUE &&
            (nowMs < lastHandlingEventMs || (nowMs - lastHandlingEventMs) < HANDLING_DEBOUNCE_MS)
        ) {
            return
        }
        val shift = precomputedShift ?: if (hasSeenRotVec) computeGravityShiftWindow(nowMs) else null
        val fired = when {
            hasSeenGyro && hasSeenRotVec -> shift != null &&
                !shift.isCyclicOscillation && (
                (shift.deltaDeg >= HANDLING_GRAVITY_SHIFT_DEG &&
                    maxRecentRawGyroMag(nowMs) >= HANDLING_GYRO_PEAK_RAD_PER_SEC) ||
                    (shift.deltaDeg >= HANDLING_RIGID_MOUNT_SHIFT_DEG &&
                        shift.recSdDeg <= HANDLING_RIGID_MOUNT_SD_DEG &&
                        shift.recInclinationDeg <= HANDLING_RIGID_MOUNT_MAX_INCLINATION_DEG)
                )
            !hasSeenGyro && hasSeenRotVec -> shift != null &&
                !shift.isCyclicOscillation &&
                shift.deltaDeg >= HANDLING_GRAVITY_ONLY_SHIFT_DEG &&
                shift.recSdDeg <= HANDLING_SETTLED_SD_DEG
            hasSeenGyro && !hasSeenRotVec -> gyroSamples.size >= 6 &&
                maxRecentRawGyroMag(nowMs) >= HANDLING_GYRO_PEAK_RAD_PER_SEC
            else -> false
        }
        if (fired) {
            lastHandlingEventMs = nowMs
        }
    }

    private fun noteTimestamp(timestampMs: Long) {
        if (firstSampleTimestampMs == Long.MIN_VALUE || timestampMs < firstSampleTimestampMs) {
            firstSampleTimestampMs = timestampMs
        }
        if (timestampMs > lastEventTimestampMs) lastEventTimestampMs = timestampMs
    }

    private fun pruneWindows(nowMs: Long) {
        val cutoff = nowMs - windowMs
        while (gravitySamples.isNotEmpty() && gravitySamples.peekFirst()!!.timestampMs < cutoff) {
            gravitySamples.removeFirst()
        }
        while (gyroSamples.isNotEmpty() && gyroSamples.peekFirst()!!.timestampMs < cutoff) gyroSamples.removeFirst()
        while (baroSamples.isNotEmpty() && baroSamples.peekFirst()!!.timestampMs < cutoff) baroSamples.removeFirst()
        while (positionSamples.isNotEmpty() && positionSamples.peekFirst()!!.timestampMs < cutoff) {
            positionSamples.removeFirst()
        }
        while (gnssSpeedSamples.isNotEmpty() && gnssSpeedSamples.peekFirst()!!.timestampMs < cutoff) {
            gnssSpeedSamples.removeFirst()
        }
        while (stepTimestampsMs.isNotEmpty() && stepTimestampsMs.peekFirst()!! < cutoff) stepTimestampsMs.removeFirst()
        val glanceCutoff = nowMs - GLANCE_MEMORY_MS
        while (glanceTimestampsMs.isNotEmpty() && glanceTimestampsMs.peekFirst()!! < glanceCutoff) {
            glanceTimestampsMs.removeFirst()
        }
    }
}
