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

package com.atrainingtracker.banalservice.devices

import android.content.Context
import android.location.Location
import com.atrainingtracker.banalservice.devices.radar.RadarPoseTrailStore
import com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel
import com.atrainingtracker.banalservice.devices.raw.SmartphoneRawTelemetryRecorder
import com.atrainingtracker.banalservice.odometry.AttFusedColdStartHelper
import com.atrainingtracker.banalservice.odometry.AttFusedTimestampNormalizer
import com.atrainingtracker.banalservice.odometry.BaselineSpeedEstimate
import com.atrainingtracker.banalservice.odometry.CanopyChordResult
import com.atrainingtracker.banalservice.odometry.CanopyFallbackDecision
import com.atrainingtracker.banalservice.odometry.CanopyHeadingRecoveryHelper
import com.atrainingtracker.banalservice.odometry.CarriageFilterProfile
import com.atrainingtracker.banalservice.odometry.ColdStartDecision
import com.atrainingtracker.banalservice.odometry.DirectedGnssBaselineEstimator
import com.atrainingtracker.banalservice.odometry.FootPodSpeedFreshnessTracker
import com.atrainingtracker.banalservice.odometry.ImpactGatedAttitudeEstimator
import com.atrainingtracker.banalservice.odometry.KinematicDistanceIntegrator
import com.atrainingtracker.banalservice.odometry.KinematicSportTypeDiscriminator
import com.atrainingtracker.banalservice.odometry.MultisportTransitionDetector
import com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifier
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.PocketWalkingPdrEstimator
import com.atrainingtracker.banalservice.odometry.QuaternionGyroProjector
import com.atrainingtracker.banalservice.odometry.SportContextHint
import com.atrainingtracker.banalservice.odometry.UnicycleOdometryEkf
import com.atrainingtracker.banalservice.odometry.VehicleDrivingBridge
import com.atrainingtracker.banalservice.odometry.WheelCircumferenceCalibrator
import com.atrainingtracker.banalservice.odometry.WheelSpeedFreshnessTracker
import com.atrainingtracker.trainingtracker.TrackingMode
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Modular horizontal sensor-fusion controller owning the 5-state unicycle odometry EKF,
 * 50-Hz gyro yaw projection, GNSS/wheel fusion, chord heading, online wheel calibration, and
 * [AttFusedCarriageCoordinator] (`REQ-FIL-064.1`, `ATT-9859`).
 *
 * Lock discipline: holds only internal monitors ([ekf], coordinator `yawRateLock`) and NEVER
 * invokes vertical-controller locks while holding them. Exposes lock-free `@Volatile`
 * [currentCarriageMode] and [currentFusedSpeedMps] for 3D vertical coupling.
 */
@Suppress("MagicNumber", "TooGenericExceptionCaught", "ReturnCount", "LargeClass")
class AttFusedHorizontalController(
    private val context: Context,
    elapsedRealtimeNanosProvider: () -> Long,
    private val currentTimeMillisProvider: () -> Long,
    private val host: HorizontalHost
) {
    /** Host callbacks invoked strictly outside [ekf] and carriage/yaw locks. */
    interface HorizontalHost {
        val isShuttingDown: Boolean
        fun onEmitYawRate(yawRateRadPerSec: Double)
        fun onEmitCarriageMode(modeCode: Int)
        fun onMarkActive()
        fun onPublishStationaryZeroSpeed()
        fun onSportHintChanged(timestampMs: Long)
        fun onCarriageModeChanged(mode: PhoneCarriageMode, sportHint: SportContextHint, timestampMs: Long)
        fun resolveCarriageSportContextHint(): SportContextHint
        fun resolveSportContextHint(): SportContextHint
        fun currentYawRateValue(): Double
        fun isExternalSpeedSensorStationary(timestampMs: Long): Boolean
        fun isAccelerometerAtRest(timestampMs: Long): Boolean
        fun isStationaryPinned(): Boolean
        fun isIndoorMode(): Boolean
        fun isDistanceAccumulationPaused(): Boolean
        fun isTrackingPausedOrAutoPaused(): Boolean
        fun onEmitKinematicDistance(deltaMeters: Double)
        fun currentImuCadenceStridesPerMin(): Double = Double.NaN
        fun onPublishOutageDeadReckonedLocation(result: LocationFusionResult) {}
        fun currentVerticalSlopeFraction(): Double = Double.NaN
        fun onPublishIndoorFootPodTelemetry(speedMps: Double, deltaDistanceMeters: Double, isStopped: Boolean) {}
        fun onIndoorFootPodDisconnected() {}
    }

    /** Snapshot returned after fusing one GNSS location update. */
    data class LocationFusionResult(
        val accepted: Boolean, val timestampMs: Long,
        val fusedLat: Double = Double.NaN, val fusedLon: Double = Double.NaN,
        val fusedSpeed: Double = 0.0, val fusedBearing: Double = 0.0, val fusedAccuracy: Double = 0.0,
        val shouldPinStationary: Boolean = false, val allowColdStartPinRelease: Boolean = false,
        val isFreshWheelMovingFast: Boolean = false,
        val rawAltitudeM: Double? = null, val carriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN
    )

    companion object {
        private const val EARTH_RADIUS_METERS = 6371000.0
        private const val LAST_ACTIVE_THROTTLE_MS = 5_000L
        private const val SPEED_ZERO_THRESHOLD = SpeedAndLocationDevice.SPEED_ZERO_THRESHOLD
        private const val WHEEL_UPPER_BOUND_VARIANCE = 0.25
        private const val ISA_SCALE_M = 44330.0
        private const val ISA_STD_HPA = 1013.25
        private const val ISA_EXPONENT = 0.19029495718363465
        private const val MOVING_GNSS_THRESHOLD_MPS = 0.25
        private const val SLOW_WALK_DISP_UNPIN_MPS = 0.35
        private const val MIN_WALK_CADENCE_SPM = 35.0
        private const val MAX_WALK_CLASSIFIER_FALLBACK_SPEED_MPS = 2.0
        private const val MAX_WALK_DISP_FALLBACK_SPEED_MPS = 3.0
        private const val DEFAULT_GYRO_DT_SEC = 0.02
        private const val MIN_GYRO_DT_SEC = 0.0001
        private const val MAX_GYRO_DT_SEC = 0.5
        private const val DOPPLER_HEADING_STD_DEG = 5.0
        private const val MIN_ANCHOR_POS_VAR_M2 = 25.0
        private const val BRAKING_GNSS_FRESH_WINDOW_MS = 2_000L
        private const val BRAKING_OPEN_SKY_MAX_ACC_M = 10.0
        private const val BRAKING_LAG_WHEEL_VARIANCE = 0.80
        private const val BRAKING_OPEN_SKY_GNSS_VARIANCE = 0.16
    }

    val ekf = UnicycleOdometryEkf(recordSnapshots = false)
    internal val pocketWalkingPdr = PocketWalkingPdrEstimator()
    val gyroProjector = QuaternionGyroProjector()
    internal val attitudeEstimator = ImpactGatedAttitudeEstimator()
    val wheelCalibrator = WheelCircumferenceCalibrator()
    internal val wheelFreshnessTracker = WheelSpeedFreshnessTracker()
    internal val coldStartHelper = AttFusedColdStartHelper()
    internal val directedBaselineEstimator = DirectedGnssBaselineEstimator()
    internal val kinematicDistanceIntegrator = KinematicDistanceIntegrator()
    internal val canopyRecoveryHelper = CanopyHeadingRecoveryHelper()
    internal val timestampNormalizer = AttFusedTimestampNormalizer(
        elapsedRealtimeNanosProvider, currentTimeMillisProvider
    )
    internal val carriageCoordinator = AttFusedCarriageCoordinator(
        context, timestampNormalizer, currentTimeMillisProvider, host
    )
    internal val footPodCoordinator = AttFusedFootPodCoordinator(
        timestampNormalizer, host,
        { ts -> wheelFreshnessTracker.evaluateAt(ts, wheelCalibrator.circumferenceMeters).isAnyWheelFreshlyMoving },
        ::isGnssImuCorroboratedRunning, { host.isIndoorMode() || !hasValidGnssAnchor },
        ::applyFootPodSpeedToEkf,
        { ts ->
            synchronized(ekf) {
                ekf.applyZeroVelocityUpdate(ts)
                currentFusedSpeedMps = 0.0
            }
        },
        ::currentFreshTrustedGnssSpeedMps
    )

    val carriageClassifier: PhoneCarriageClassifier get() = carriageCoordinator.carriageClassifier
    val sportDiscriminator: KinematicSportTypeDiscriminator get() = carriageCoordinator.sportDiscriminator
    val multisportDetector: MultisportTransitionDetector get() = carriageCoordinator.multisportDetector
    val currentCarriageMode: PhoneCarriageMode get() = carriageCoordinator.currentCarriageMode

    @Volatile
    var currentFusedSpeedMps: Double = 0.0
        private set

    @Volatile
    var hasValidGnssAnchor: Boolean = false
        private set

    var refLat: Double? = null
    var refLon: Double? = null
    var currentTotalRevolutions: Double? = null
        private set
    @Volatile private var lastAcceptedWheelMoving: Boolean = false
    @Volatile private var lastTrustedGnssSpeedMps: Double = Double.NaN
    @Volatile private var lastTrustedGnssTimestampMs: Long = Long.MIN_VALUE
    @Volatile private var lastTrustedGnssAccMeters: Double = Double.POSITIVE_INFINITY
    @Volatile private var lastTrackingMode: TrackingMode? = null
    @Volatile private var stationarySinceMs: Long = Long.MIN_VALUE
    @Volatile private var lastMovingLocationTimestampMs: Long = 0L
    @Volatile private var lastRawGnssTimestampMs: Long = Long.MIN_VALUE
    @Volatile private var lastFreshMovingGnssTimestampMs: Long = Long.MIN_VALUE
    @Volatile private var outageZuptApplied: Boolean = false
    @Volatile private var outageZeroSpeedPublished: Boolean = false
    @Volatile
    internal var lastBaroTimestampMsForTest: Long = Long.MIN_VALUE
        private set
    private val rotationVector = FloatArray(4)
    private var hasRotationVector = false
    private val tmpAttQuat = DoubleArray(4)
    private var lastGyroTimestampNs: Long = 0L
    private var lastActiveWriteMs: Long = Long.MIN_VALUE
    private var lastCalibLat: Double? = null
    private var lastCalibLon: Double? = null
    private var lastCalibAlt: Double? = null
    private var lastCalibRevolutions: Double? = null

    fun refreshSportSpeedPriorsAsync() = carriageCoordinator.refreshSportSpeedPriorsAsync()

    fun ingestAccelerometer(values: FloatArray, nowMs: Long): PhoneCarriageMode {
        if (values.size >= 3) {
            val x = values[0].toDouble()
            val y = values[1].toDouble()
            val z = values[2].toDouble()
            sportDiscriminator.onAccSample(x, y, z, nowMs)
            attitudeEstimator.ingestAccelerometer(x, y, z, nowMs)
            val q = if (attitudeEstimator.copyQuaternion(tmpAttQuat)) tmpAttQuat else null
            pocketWalkingPdr.ingestAccelerometer(x, y, z, nowMs, q)
            carriageClassifier.ingestAccelerometer(x, y, z, nowMs)
        }
        return classifyAndSyncHeadingUnlock(nowMs)
    }

    fun ingestRotationVector(values: FloatArray, nowMs: Long) {
        if (values.size < 3) return
        if (values.size >= 4) {
            System.arraycopy(values, 0, rotationVector, 0, 4)
            hasRotationVector = true
        }
        attitudeEstimator.seedInitialRotationVector(values)
        carriageClassifier.ingestRotationVector(values, nowMs)
        if (canopyRecoveryHelper.recordRotationVectorAndCheckShift(values, currentCarriageMode, nowMs)) {
            unlockHeadingForTransition(nowMs)
        }
    }

    fun ingestPressureHpa(pressureHpa: Double, nowMs: Long) {
        if (!pressureHpa.isFinite() || pressureHpa <= 0.0) return
        val altM = ISA_SCALE_M * (1.0 - (pressureHpa / ISA_STD_HPA).pow(ISA_EXPONENT))
        lastBaroTimestampMsForTest = nowMs
        carriageClassifier.ingestBarometerAltitude(altM, nowMs)
    }

    fun ingestBarometerAltitude(baroAltitudeM: Double, nowMs: Long) =
        carriageClassifier.ingestBarometerAltitude(baroAltitudeM, nowMs)

    fun ingestStepEvent(nowMs: Long): PhoneCarriageMode {
        carriageClassifier.ingestStepEvent(nowMs)
        sportDiscriminator.onStepDetected(nowMs)
        return classifyAndSyncHeadingUnlock(nowMs)
    }

    fun ingestGyroEvent(
        values: FloatArray, eventTimestampNs: Long, nowMs: Long, resolvedEpochNs: Long = Long.MIN_VALUE
    ): Boolean {
        if (!AttFusedPreferences.isEffectiveGyroActive(context) || values.size < 3) return false
        val dtSec = if (lastGyroTimestampNs > 0L) (eventTimestampNs - lastGyroTimestampNs) * 1e-9
        else DEFAULT_GYRO_DT_SEC
        lastGyroTimestampNs = eventTimestampNs
        if (dtSec !in MIN_GYRO_DT_SEC..MAX_GYRO_DT_SEC) return false
        val eventEpochNs = when {
            resolvedEpochNs != Long.MIN_VALUE -> resolvedEpochNs
            eventTimestampNs > 0L -> timestampNormalizer.resolveSensorEventTimestampNs(
                android.hardware.Sensor.TYPE_GYROSCOPE, eventTimestampNs
            )
            else -> nowMs * AttFusedTimestampNormalizer.NS_PER_MS
        }
        val dampTau = ImpactGatedAttitudeEstimator.resolveSwingDampingTauSec(currentCarriageMode)
        val estYaw = attitudeEstimator.stepGyroAndProjectYawRate(
            values[0].toDouble(), values[1].toDouble(), values[2].toDouble(), dtSec, nowMs, dampTau
        )
        val rotYaw = if (hasRotationVector) gyroProjector.projectYawRate(rotationVector, values)
        else values[2].toDouble()
        val pdrQuat = if (attitudeEstimator.copyQuaternion(tmpAttQuat)) tmpAttQuat else null
        val smoothYaw = pocketWalkingPdr.ingestGyroAndSmoothYaw(
            values[0].toDouble(), values[1].toDouble(), values[2].toDouble(),
            if (estYaw.isFinite()) estYaw else rotYaw, dtSec, nowMs, currentCarriageMode, pdrQuat
        )
        processWorldYawStep(smoothYaw, computeVectorNorm3(values), dtSec, nowMs, rotYaw, eventEpochNs)
        return true
    }

    fun ingestImuMeasurement(
        gameRotationVector: FloatArray, gyroValues: FloatArray, dtSec: Double,
        timestampMs: Long = timestampNormalizer.currentMonotonicMs()
    ) {
        carriageClassifier.ingestRotationVector(gameRotationVector, timestampMs)
        val rotShifted = canopyRecoveryHelper.recordRotationVectorAndCheckShift(
            gameRotationVector, currentCarriageMode, timestampMs
        )
        if (rotShifted) unlockHeadingForTransition(timestampMs)
        val worldYawRate = gyroProjector.projectYawRate(gameRotationVector, gyroValues)
        val rawGyroMag = if (gyroValues.size >= 3) computeVectorNorm3(gyroValues) else abs(worldYawRate)
        val tsNs = timestampMs * AttFusedTimestampNormalizer.NS_PER_MS
        processWorldYawStep(worldYawRate, rawGyroMag, dtSec, timestampMs, eventEpochNs = tsNs)
    }

    /** Buffers `GNSS_FUSED` fixes & publishes guarded Tier-1 blackout fixes (`REQ-FIL-078.2`, `REQ-FIL-083.3`). */
    fun ingestFallbackFusedLocation(location: Location): LocationFusionResult? {
        if (!AttFusedPreferences.isEffectiveGnssActive(context)) return null
        val elapsedNs = try { location.elapsedRealtimeNanos } catch (_: Throwable) { 0L }
        val tsMs = timestampNormalizer.resolveExternalLocationTimestampMs(elapsedNs, location.time)
        val acc = if (location.hasAccuracy() && !location.accuracy.isNaN()) location.accuracy.toDouble() else Double.NaN
        val spd = if (location.hasSpeed() && !location.speed.isNaN()) location.speed.toDouble() else Double.NaN
        canopyRecoveryHelper.recordFallbackFusedFix(location.latitude, location.longitude, spd, acc, tsMs)
        val rLat = refLat
        val rLon = refLon
        if (!hasValidGnssAnchor || rLat == null || rLon == null) return null
        val activeMode = currentCarriageMode
        val wheelState = wheelFreshnessTracker.evaluateAt(tsMs, wheelCalibrator.circumferenceMeters)
        val isStat = host.isStationaryPinned() || pocketWalkingPdr.isConfirmedStationary(tsMs) ||
            VehicleDrivingBridge.isVehicleDrivingActive(context)
        val fallback = canopyRecoveryHelper.consumeBlackoutFallbackFusedFix(
            tsMs, lastRawGnssTimestampMs, isStat, host.isIndoorMode(), wheelState.isWheelConfirmedStationary,
            host.isAccelerometerAtRest(tsMs), activeMode, pocketWalkingPdr.isConfirmedWalking(tsMs)
        ) ?: return null
        if (fallback.fallbackSpeedMps.isFinite()) {
            carriageClassifier.ingestGnssSpeed(fallback.fallbackSpeedMps, null, fallback.effAccuracyMeters, tsMs)
        }
        return finishAnchoredLocationStep(
            location, TangentAnchor(rLat, rLon, false), fallback.effAccuracyMeters, tsMs, null, activeMode,
            wheelState, false, false, false, false, Double.NaN, null, null, fallback
        )
    }

    fun isGlanceActiveForCurrentMode(mode: PhoneCarriageMode, timestampMs: Long): Boolean =
        mode.profile.enableGlanceGating && carriageClassifier.isGlanceActive(timestampMs)

    fun onDecayZeroSpeed() {
        val nowMs = timestampNormalizer.currentMonotonicMs()
        val wheelState = wheelFreshnessTracker.evaluateAt(nowMs, wheelCalibrator.circumferenceMeters)
        val extMoving = wheelState.isAnyWheelFreshlyMoving || footPodCoordinator.hasFreshIndoorSpeed(nowMs)
        val pocketWalking = currentCarriageMode == PhoneCarriageMode.WALKING_TRANSITION &&
            pocketWalkingPdr.isConfirmedWalking(nowMs)
        if (extMoving || pocketWalking ||
            carriageCoordinator.hasActiveLocomotionCorroboration(currentCarriageMode, nowMs, forceFresh = true)
        ) return
        synchronized(ekf) {
            ekf.applyZeroVelocityUpdate(nowMs)
            outageZuptApplied = true
        }
        pocketWalkingPdr.clearTrustedMovingGnssVeto()
        currentFusedSpeedMps = 0.0
        lastFreshMovingGnssTimestampMs = Long.MIN_VALUE
        outageZeroSpeedPublished = true
        if (stationarySinceMs == Long.MIN_VALUE) stationarySinceMs = nowMs
        kinematicDistanceIntegrator.onStationaryOrPaused(
            armPostPauseHold = host.isDistanceAccumulationPaused() || host.isIndoorMode()
        )
        directedBaselineEstimator.clearBaseline()
        carriageClassifier.ingestGnssSpeed(0.0, null, null, nowMs)
        classifyAndSyncHeadingUnlock(nowMs, forceClassify = true)
    }

    private fun pauseFloorNs(eventNs: Long, paused: Boolean = false): Long =
        if (paused || kinematicDistanceIntegrator.isPausedLatchActive()) {
            timestampNormalizer.currentMonotonicNs()
        } else eventNs

    /** Consumes pending causal kinematic distance using unified monotonic ns (`REQ-FIL-074.1`, `REQ-FIL-101`). */
    fun consumePendingKinematicDistance(location: Location): Double {
        val locElapsedNs = try { location.elapsedRealtimeNanos } catch (_: Throwable) { 0L }
        val monoNs = timestampNormalizer.resolveLocationTimestampNs(locElapsedNs, location.time)
        if (host.isDistanceAccumulationPaused() || host.isIndoorMode()) {
            val floorNs = max(monoNs, timestampNormalizer.currentMonotonicNs())
            kinematicDistanceIntegrator.onPauseStateChangedNs(true, floorNs)
            return 0.0
        }
        return kinematicDistanceIntegrator.consumePendingDistanceNs(monoNs, pauseFloorNs(monoNs))
    }

    /** Clears pending kinematic distance and reservoir when stationary/indoor pinning suppresses motion. */
    fun clearPendingKinematicDistance() = kinematicDistanceIntegrator.onStationaryOrPaused(
        armPostPauseHold = host.isDistanceAccumulationPaused() || host.isIndoorMode()
    )

    private data class LocationInputs(
        val lat: Double, val lon: Double, val acc: Double, val timestampMs: Long, val timestampNs: Long,
        val rawAltitudeM: Double?, val hasGpsSpeed: Boolean, val gpsSpeed: Double,
        val gnssDispSpeed: Double?, val validBearing: Double?, val accValid: Boolean,
        val hasTrustedGpsSpeed: Boolean, val speedForClassifier: Double
    )

    private fun parseLocationInputs(location: Location): LocationInputs {
        val lat = location.latitude
        val lon = location.longitude
        val acc = if (location.hasAccuracy() && !location.accuracy.isNaN()) location.accuracy.toDouble() else 10.0
        val locElapsedNs = try { location.elapsedRealtimeNanos } catch (_: Throwable) { 0L }
        val timestampNs = timestampNormalizer.resolveLocationTimestampNs(locElapsedNs, location.time)
        val timestampMs = timestampNs / AttFusedTimestampNormalizer.NS_PER_MS
        val rawAltitudeM = AttFusedDeviceHardwareHelper.extractRawAltitudeMeters(location, context)
        val hasGpsSpeed = location.hasSpeed() && !location.speed.isNaN() && location.speed >= 0.0f
        val gpsSpeed = if (hasGpsSpeed) location.speed.toDouble() else Double.NaN
        val gnssDispSpeed = directedBaselineEstimator.computeRawGnssDisplacementSpeedMps(lat, lon, acc, timestampMs)
        val validBearing = if (location.hasBearing() && !location.bearing.isNaN()) location.bearing.toDouble() else null
        val accValid = acc > 0.0 && acc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS
        val hasTrustedGpsSpeed = hasGpsSpeed && accValid
        val speedForClassifier = when {
            hasTrustedGpsSpeed -> gpsSpeed
            gnssDispSpeed != null -> gnssDispSpeed
            else -> synchronized(ekf) { ekf.speedMps }
        }
        return LocationInputs(
            lat, lon, acc, timestampMs, timestampNs, rawAltitudeM, hasGpsSpeed, gpsSpeed,
            gnssDispSpeed, validBearing, accValid, hasTrustedGpsSpeed, speedForClassifier
        )
    }

    private data class WalkLocationCues(
        val hasHwSteps: Boolean, val isAccelAtRest: Boolean, val isExtStat: Boolean,
        val pdrWalking: Boolean, val pdrStationary: Boolean,
        val hasDopplerZeroWalkMotion: Boolean, val classifierSpeed: Double
    )

    private fun resolveWalkLocationCues(inp: LocationInputs): WalkLocationCues {
        val hasHwSteps = carriageClassifier.currentStepFrequencyHz(inp.timestampMs) != null
        val isAccelAtRest = host.isAccelerometerAtRest(inp.timestampMs)
        val isExtStat = host.isExternalSpeedSensorStationary(inp.timestampMs)
        val pdrWalking = pocketWalkingPdr.isConfirmedWalking(inp.timestampMs)
        val pdrStationary = pocketWalkingPdr.isConfirmedStationary(inp.timestampMs)
        val dispMoving = (inp.gnssDispSpeed ?: 0.0) > SLOW_WALK_DISP_UNPIN_MPS
        val hasWalkCue = hasHwSteps || pdrWalking || (dispMoving && !pdrStationary)
        val dopplerZero = inp.hasTrustedGpsSpeed && inp.gpsSpeed <= SPEED_ZERO_THRESHOLD &&
            !isAccelAtRest && !isExtStat && hasWalkCue
        val clfSpeed = if (dopplerZero && dispMoving) {
            min(inp.gnssDispSpeed!!, MAX_WALK_CLASSIFIER_FALLBACK_SPEED_MPS)
        } else inp.speedForClassifier
        return WalkLocationCues(hasHwSteps, isAccelAtRest, isExtStat, pdrWalking, pdrStationary, dopplerZero, clfSpeed)
    }

    private fun isActiveWalkCorroborated(activeMode: PhoneCarriageMode, cues: WalkLocationCues): Boolean {
        if (cues.isAccelAtRest || activeMode != PhoneCarriageMode.WALKING_TRANSITION) return false
        val cadenceActive = host.currentImuCadenceStridesPerMin() >= MIN_WALK_CADENCE_SPM && !cues.pdrStationary
        return cues.hasHwSteps || cues.pdrWalking || cadenceActive
    }

    private fun recordRawGnssTelemetry(inp: LocationInputs, location: Location, cues: WalkLocationCues) {
        lastRawGnssTimestampMs = inp.timestampMs
        if (inp.hasTrustedGpsSpeed) {
            lastTrustedGnssSpeedMps = inp.gpsSpeed
            lastTrustedGnssTimestampMs = inp.timestampMs
            lastTrustedGnssAccMeters = inp.acc
        }
        pocketWalkingPdr.recordGnssSpeedForZuptVeto(
            inp.acc, inp.hasGpsSpeed, inp.hasTrustedGpsSpeed, inp.gpsSpeed, inp.gnssDispSpeed, inp.timestampMs
        )
        carriageClassifier.ingestGnssSpeed(
            cues.classifierSpeed, inp.validBearing, inp.acc, inp.timestampMs,
            latitude = if (inp.accValid) inp.lat else null, longitude = if (inp.accValid) inp.lon else null
        )
        VehicleDrivingBridge.forwardAttFusedGnssSample(
            context, location, if (inp.hasGpsSpeed) inp.gpsSpeed else inp.gnssDispSpeed, inp.acc, inp.timestampMs
        )
        com.atrainingtracker.banalservice.tpms.ItpmsLocationBridge.onRawGnssLocation(context, location)
    }

    fun processLocation(location: Location): LocationFusionResult? {
        val rawTimeMs = if (location.time > 0L) location.time else currentTimeMillisProvider()
        SmartphoneRawTelemetryRecorder.recordLocation(location, rawTimeMs, PhoneRawChannel.GNSS)
        if (!AttFusedPreferences.isEffectiveGnssActive(context)) return null
        val inp = parseLocationInputs(location)
        val cues = resolveWalkLocationCues(inp)
        recordRawGnssTelemetry(inp, location, cues)
        val wheelState = wheelFreshnessTracker.evaluateAt(
            inp.timestampMs, wheelCalibrator.circumferenceMeters, freshGnssSpeedForBraking(inp.timestampMs)
        )
        val footPodState = footPodCoordinator.evaluateAt(inp.timestampMs)
        if (wheelState.shouldNotifyClassifierZero) carriageClassifier.ingestWheelSpeed(0.0, inp.timestampMs)
        val activeMode = classifyAndSyncHeadingUnlock(inp.timestampMs, forceClassify = true)
        if (inp.accValid) {
            val inferred = sportDiscriminator.onSpeedSample(inp.speedForClassifier, inp.timestampMs, inp.acc)
            carriageCoordinator.publishInferredSportTelemetry(inferred, inp.timestampMs)
        }
        val isExtMoving = wheelState.isAnyWheelFreshlyMoving || footPodState.isAnyFootPodFreshlyMoving
        val isVeh = VehicleDrivingBridge.isVehicleDrivingActive(context)
        val isWalkCorroborated = isActiveWalkCorroborated(activeMode, cues)
        val isStatByClf = computeStationaryByClassifier(
            activeMode.profile, isExtMoving, inp.hasTrustedGpsSpeed, inp.gpsSpeed, inp.gnssDispSpeed,
            cues.hasDopplerZeroWalkMotion
        )
        val pStat = if (activeMode == PhoneCarriageMode.WALKING_TRANSITION && cues.hasHwSteps) false
        else pocketWalkingPdr.isStationaryPinningActive(
            inp.timestampMs, activeMode, isExtMoving, isVeh, inp.hasTrustedGpsSpeed, inp.gpsSpeed, inp.acc
        )
        val isStat = isStatByClf || pStat || computeGnssStationary(
            inp.acc, inp.hasTrustedGpsSpeed, inp.gpsSpeed, inp.gnssDispSpeed, wheelState, footPodState,
            inp.timestampMs, activeMode, isWalkCorroborated, cues.isAccelAtRest, cues.isExtStat
        )
        pocketWalkingPdr.observeCleanGnssChord(
            inp.lat, inp.lon, inp.acc, inp.timestampMs, activeMode, isExtMoving, isVeh
        )
        val anchor = resolveOrInitTangentAnchor(inp.lat, inp.lon, inp.acc, inp.timestampMs, isStat)
            ?: return handleUnanchoredLocation(isStat, inp.timestampMs, inp.rawAltitudeM, activeMode)
        if (anchor.newlyAnchored) {
            RadarPoseTrailStore.clear()
            coldStartHelper.recordInitialAnchor(inp.acc)
            kinematicDistanceIntegrator.onStationaryOrPaused(armPostPauseHold = false)
        }
        return finishAnchoredLocationStep(
            location, anchor, inp.acc, inp.timestampMs, inp.rawAltitudeM, activeMode, wheelState, isStat,
            isStatByClf, inp.hasGpsSpeed, inp.hasTrustedGpsSpeed, inp.gpsSpeed, inp.validBearing,
            inp.gnssDispSpeed, footPodState = footPodState, timestampNs = inp.timestampNs,
            isWalkCorroborated = isWalkCorroborated
        )
    }

    private fun handleUnanchoredLocation(
        isStat: Boolean, tsMs: Long, rawAltM: Double?, mode: PhoneCarriageMode
    ): LocationFusionResult {
        if (isStat) {
            currentFusedSpeedMps = 0.0
            host.onPublishStationaryZeroSpeed()
        }
        return LocationFusionResult(false, tsMs, rawAltitudeM = rawAltM, carriageMode = mode)
    }

    fun onWheelMeasurement(
        speedMps: Double, variance: Double, timestampMs: Long,
        sensorId: Long = WheelSpeedFreshnessTracker.DEFAULT_SENSOR_ID
    ) {
        val monoMs = timestampNormalizer.resolveWheelTimestampMs(timestampMs)
        val rawEpochMs = if (timestampMs >= AttFusedTimestampNormalizer.UNIX_EPOCH_MS_FLOOR) timestampMs
        else timestampNormalizer.toWallClockEpochMs(monoMs)
        SmartphoneRawTelemetryRecorder.recordWheel(
            SmartphoneRawTelemetryRecorder.currentElapsedRealtimeNanos(), rawEpochMs, speedMps, variance
        )
        if (!AttFusedPreferences.isEffectiveWheelActive(context)) return
        val decision = wheelFreshnessTracker.recordSpeed(
            sensorId, speedMps, monoMs, wheelCalibrator.circumferenceMeters, freshGnssSpeedForBraking(monoMs)
        )
        when (decision.action) {
            WheelSpeedFreshnessTracker.SpeedAction.IGNORE -> return
            WheelSpeedFreshnessTracker.SpeedAction.STALE_UPPER_BOUND -> {
                if (decision.notifyClassifierZero) {
                    carriageClassifier.ingestWheelSpeed(0.0, monoMs)
                    classifyAndSyncHeadingUnlock(monoMs, forceClassify = true)
                }
                if (currentCarriageMode != PhoneCarriageMode.WALKING_TRANSITION) synchronized(ekf) {
                    ekf.applySpeedUpperBound(decision.effectiveSpeedMps, WHEEL_UPPER_BOUND_VARIANCE, monoMs)
                    currentFusedSpeedMps = ekf.speedMps
                }
                lastAcceptedWheelMoving = false
            }
            WheelSpeedFreshnessTracker.SpeedAction.ACCEPT -> {
                val eff = decision.effectiveSpeedMps
                val wasMoving = lastAcceptedWheelMoving
                lastAcceptedWheelMoving = eff > SPEED_ZERO_THRESHOLD
                carriageClassifier.ingestWheelSpeed(eff, monoMs)
                carriageCoordinator.publishInferredSportTelemetry(
                    sportDiscriminator.onSpeedSample(eff, monoMs, isExternalBikeHardware = true), monoMs
                )
                classifyAndSyncHeadingUnlock(monoMs, forceClassify = lastAcceptedWheelMoving != wasMoving)
                if (!(eff <= SPEED_ZERO_THRESHOLD && isRecentGnssWalking(monoMs))) {
                    val gnss = freshGnssSpeedForBraking(monoMs, BRAKING_OPEN_SKY_MAX_ACC_M)
                    val braking = isBrakingWheelUpdate(monoMs, eff, gnss)
                    val effSpd = if (braking) minOf(eff, gnss) else eff
                    val effVar = if (braking) max(variance, BRAKING_LAG_WHEEL_VARIANCE) else variance
                    synchronized(ekf) {
                        ekf.updateSpeed(effSpd, effVar, monoMs)
                        currentFusedSpeedMps = ekf.speedMps
                        if (effSpd > SPEED_ZERO_THRESHOLD) outageZuptApplied = false
                    }
                    if (effSpd > SPEED_ZERO_THRESHOLD) outageZeroSpeedPublished = false
                }
                host.onMarkActive()
            }
        }
    }

    fun onWheelDistance(
        accumulatedDistanceMeters: Double, timestampMs: Long,
        sensorId: Long = WheelSpeedFreshnessTracker.DEFAULT_SENSOR_ID
    ) {
        val monoMs = timestampNormalizer.resolveWheelTimestampMs(timestampMs)
        wheelFreshnessTracker.recordDistance(sensorId, accumulatedDistanceMeters, monoMs)
        val c = wheelCalibrator.circumferenceMeters
        if (c > 0.0 && accumulatedDistanceMeters.isFinite()) currentTotalRevolutions = accumulatedDistanceMeters / c
    }

    fun onWheelRevolutions(
        deltaRevolutions: Double, totalRevolutions: Double, timestampMs: Long,
        sensorId: Long = WheelSpeedFreshnessTracker.DEFAULT_SENSOR_ID
    ) {
        val monoMs = timestampNormalizer.resolveWheelTimestampMs(timestampMs)
        wheelFreshnessTracker.recordRevolutions(sensorId, deltaRevolutions, totalRevolutions, monoMs)
        currentTotalRevolutions = totalRevolutions
        if (deltaRevolutions > 0.0 && lastCalibRevolutions == null) {
            lastCalibRevolutions = totalRevolutions - deltaRevolutions
        }
    }

    fun onWheelSensorRemoved(sensorId: Long) = wheelFreshnessTracker.removeSensor(sensorId)

    private fun isRecentGnssWalking(nowMs: Long): Boolean =
        (nowMs - lastTrustedGnssTimestampMs) in 0L..WheelSpeedFreshnessTracker.MAX_STALE_HOLD_WINDOW_MS &&
            lastTrustedGnssSpeedMps > WheelSpeedFreshnessTracker.WHEEL_STOPPED_MAX_GNSS_SPEED_MPS

    fun processWheelCalibrationStep(
        deltaDistance3d: Double, deltaRevolutions: Double, gnssAccuracyMeters: Double,
        speedMps: Double, yawRateRadPerSec: Double
    ): Boolean = if (!AttFusedPreferences.isEffectiveAutoCalibActive(context)) false
    else wheelCalibrator.processStep(deltaDistance3d, deltaRevolutions, gnssAccuracyMeters, speedMps, yawRateRadPerSec)

    fun updateObservedSportHint(hint: SportContextHint) = carriageCoordinator.updateObservedSportHint(hint)

    /** Handles `TRACKING_STATE_CHANGED`, re-inflating EKF on `PAUSED -> TRACKING` (`REQ-FIL-071.2`, `101.2`). */
    fun onTrackingModeChanged(mode: TrackingMode, timestampMs: Long = timestampNormalizer.currentMonotonicMs()) {
        val prev = lastTrackingMode
        lastTrackingMode = mode
        val epochNs = timestampMs * AttFusedTimestampNormalizer.NS_PER_MS
        if (mode == TrackingMode.PAUSED) {
            val floorNs = max(epochNs, timestampNormalizer.currentMonotonicNs())
            kinematicDistanceIntegrator.onPauseStateChangedNs(true, floorNs)
            directedBaselineEstimator.clearBaseline()
        } else if (mode != TrackingMode.TRACKING) {
            kinematicDistanceIntegrator.onStationaryOrPausedNs(armPostPauseHold = false, epochNs = epochNs)
        }
        if (prev == TrackingMode.PAUSED && mode == TrackingMode.TRACKING) onPauseResumed(timestampMs)
    }

    /** Re-inflates EKF covariance and resets heading anchors strictly outside `ekf` lock (`REQ-FIL-071.2`). */
    fun onPauseResumed(timestampMs: Long = timestampNormalizer.currentMonotonicMs()) {
        synchronized(ekf) {
            ekf.inflateCovarianceForPauseResume(timestampMs = timestampMs)
            outageZuptApplied = false
        }
        RadarPoseTrailStore.clear()
        coldStartHelper.resetHeadingAnchor()
        canopyRecoveryHelper.clearChordAnchor()
        stationarySinceMs = Long.MIN_VALUE
        lastFreshMovingGnssTimestampMs = Long.MIN_VALUE
        outageZeroSpeedPublished = false
        carriageCoordinator.clearLocomotionCorroborationCache()
        val resumeNs = timestampMs * AttFusedTimestampNormalizer.NS_PER_MS
        kinematicDistanceIntegrator.onStationaryOrPausedNs(true, resumeNs, clearPausedLatch = true)
        directedBaselineEstimator.clearBaseline()
        attitudeEstimator.onPauseResumed()
        pocketWalkingPdr.onPauseResumed()
        lastGyroTimestampNs = 0L
    }

    fun reset() {
        refLat = null
        refLon = null
        hasValidGnssAnchor = false
        hasRotationVector = false
        lastGyroTimestampNs = 0L
        canopyRecoveryHelper.reset()
        coldStartHelper.reset()
        attitudeEstimator.reset()
        pocketWalkingPdr.reset()
        directedBaselineEstimator.reset()
        kinematicDistanceIntegrator.reset()
        carriageCoordinator.reset()
        timestampNormalizer.reset()
        wheelFreshnessTracker.reset()
        footPodCoordinator.reset()
        lastAcceptedWheelMoving = false
        lastTrustedGnssSpeedMps = Double.NaN
        lastTrustedGnssTimestampMs = Long.MIN_VALUE
        lastTrustedGnssAccMeters = Double.POSITIVE_INFINITY
        lastBaroTimestampMsForTest = Long.MIN_VALUE
        lastTrackingMode = null
        stationarySinceMs = Long.MIN_VALUE
        lastMovingLocationTimestampMs = 0L
        lastRawGnssTimestampMs = Long.MIN_VALUE
        lastFreshMovingGnssTimestampMs = Long.MIN_VALUE
        outageZeroSpeedPublished = false
        currentFusedSpeedMps = 0.0
        lastActiveWriteMs = Long.MIN_VALUE
        lastCalibLat = null
        lastCalibLon = null
        lastCalibAlt = null
        lastCalibRevolutions = null
        synchronized(ekf) {
            ekf.reset()
            outageZuptApplied = false
        }
        RadarPoseTrailStore.clear()
    }

    fun classifyEvaluationCountForTest(): Int = carriageCoordinator.classifyEvaluationCountForTest()
    fun modeEmissionCountForTest(): Int = carriageCoordinator.modeEmissionCountForTest()
    fun yawRateWindowSizeForTest(): Int = carriageCoordinator.yawRateWindowSizeForTest()
    fun effectiveGyroNoiseScaleForTest(): Double = carriageCoordinator.effectiveGyroNoiseScaleForTest()
    fun effectiveYawWindowSecForTest(): Double = carriageCoordinator.effectiveYawWindowSecForTest()

    @Suppress("LongParameterList")
    private fun finishAnchoredLocationStep(
        location: Location, anchor: TangentAnchor, acc: Double, timestampMs: Long, rawAltitudeM: Double?,
        activeMode: PhoneCarriageMode, wheelState: WheelSpeedFreshnessTracker.WheelFreshnessState,
        isStationary: Boolean, isStationaryByClassifier: Boolean, hasGpsSpeed: Boolean,
        hasTrustedGpsSpeed: Boolean, gpsSpeed: Double, validBearing: Double?, gnssDispSpeed: Double?,
        preResolvedFallback: CanopyFallbackDecision? = null,
        footPodState: FootPodSpeedFreshnessTracker.FootPodFreshnessState =
            FootPodSpeedFreshnessTracker.FootPodFreshnessState(),
        timestampNs: Long = timestampMs * AttFusedTimestampNormalizer.NS_PER_MS,
        isWalkCorroborated: Boolean = false
    ): LocationFusionResult {
        val (rLat, rLon) = anchor
        handleStandstillResumeTransition(isStationary, timestampMs)
        val fallback = preResolvedFallback ?: canopyRecoveryHelper.evaluateCanopyFallback(
            location.latitude, location.longitude, acc, timestampMs, isStationary, isStationaryByClassifier,
            host.isIndoorMode(), wheelState.isWheelConfirmedStationary || footPodState.isFootPodConfirmedStationary,
            host.isAccelerometerAtRest(timestampMs), activeMode, host.currentImuCadenceStridesPerMin(),
            carriageClassifier.hasActiveRunFootstrike(timestampMs), pocketWalkingPdr.isConfirmedWalking(timestampMs)
        )
        val effAcc = fallback.effAccuracyMeters
        val effNorthM = Math.toRadians(fallback.effLat - rLat) * EARTH_RADIUS_METERS
        val effEastM = Math.toRadians(fallback.effLon - rLon) * EARTH_RADIUS_METERS * cos(Math.toRadians(rLat))
        val poorAnchorAcc = coldStartHelper.currentPoorColdStartAnchorAccuracy()
        val activeMotion = isActiveMotionEvidence(activeMode, timestampMs)
        val extMoving = wheelState.isAnyWheelFreshlyMoving || footPodState.isAnyFootPodFreshlyMoving
        val coldStart = coldStartHelper.evaluateStep(
            effEastM, effNorthM, effAcc, timestampMs, hasTrustedGpsSpeed, gpsSpeed, validBearing,
            extMoving, isStationary, isStationaryByClassifier, activeMotion,
            max(wheelState.maxFreshWheelSpeedMps, footPodState.maxFreshFootPodSpeedMps),
            gnssDispSpeed ?: Double.NaN, isWalkCorroborated
        )
        val wheelSuppresses6B = wheelState.isAnyWheelFreshlyMoving || wheelState.hasStaleHeldWheel
        val extSpeedActive = wheelSuppresses6B || footPodState.isAnyFootPodFreshlyMoving
        val baselineEst = if (preResolvedFallback != null) null else
            directedBaselineEstimator.recordAndEvaluateBaseline(
                location.latitude, location.longitude, acc, timestampMs, isStationary,
                host.isTrackingPausedOrAutoPaused() || host.isIndoorMode(), extSpeedActive, activeMotion
            )
        val minChordSpd = if (activeMode == PhoneCarriageMode.WALKING_TRANSITION)
            CanopyHeadingRecoveryHelper.WALKING_CANOPY_CHORD_MIN_SPEED_MPS
        else CanopyHeadingRecoveryHelper.CANOPY_CHORD_MIN_SPEED_MPS
        val canopyChord = canopyRecoveryHelper.recordMeasuredEnuAndEvaluateCanopyChord(
            effEastM, effNorthM, effAcc, timestampMs, fallback.isCanopyFallbackActive, isStationary,
            host.isIndoorMode(), coldStartHelper.hasAnchoredHeading, fallback.useFusedPosition,
            baselineEst != null, extSpeedActive, minChordSpd
        )
        val snap = runEkfLocationStep(
            effEastM, effNorthM, effAcc, acc, timestampMs, isStationary, hasGpsSpeed, gpsSpeed, wheelState,
            wheelSuppresses6B, extSpeedActive, gnssDispSpeed, baselineEst, coldStart, poorAnchorAcc, fallback,
            canopyChord, isWalkCorroborated
        )
        if (snap.gnssAccepted) updateColdStartAnchorPostStep(
            anchor.newlyAnchored, isStationary, effAcc, timestampMs, snap, coldStart, extMoving, poorAnchorAcc
        )
        recordDistanceAndYawPostStep(
            snap, coldStart, effAcc, timestampMs, timestampNs, isStationary, extSpeedActive, baselineEst != null,
            preResolvedFallback == null, activeMode, wheelState.hasStaleHeldWheel, fallback.isCanopyFallbackActive
        )
        if (!snap.gnssAccepted && (isStationary || snap.fusedSpeed <= SPEED_ZERO_THRESHOLD)) {
            currentFusedSpeedMps = 0.0
            host.onPublishStationaryZeroSpeed()
            return LocationFusionResult(false, timestampMs, rawAltitudeM = rawAltitudeM, carriageMode = activeMode)
        }
        return buildAnchoredFusionResult(
            location, rLat, rLon, acc, effAcc, fallback.isCanopyFallbackActive, timestampMs, rawAltitudeM,
            activeMode, wheelState, footPodState, isStationary, isStationaryByClassifier, snap, coldStart, canopyChord
        )
    }

    @Suppress("LongParameterList")
    private fun recordDistanceAndYawPostStep(
        snap: EkfStepSnapshot, coldStart: ColdStartDecision, effAcc: Double, timestampMs: Long, timestampNs: Long,
        isStationary: Boolean, wheelSuppresses6B: Boolean, hasBaselineEst: Boolean,
        recordPoseTrail: Boolean, activeMode: PhoneCarriageMode, hasStaleHeldWheel: Boolean = false,
        isCanopyFallbackActive: Boolean = false
    ) {
        if (recordPoseTrail) RadarPoseTrailStore.recordPose(
            timestampNormalizer.currentMonotonicMs(), snap.fusedEast, snap.fusedNorth,
            snap.fusedHeadingRad, snap.fusedSpeed, host.currentYawRateValue(), activeMode
        )
        val isDistPaused = host.isDistanceAccumulationPaused() || host.isIndoorMode()
        val wheelZeroStop = snap.fusedSpeed <= SPEED_ZERO_THRESHOLD && hasStaleHeldWheel &&
            activeMode != PhoneCarriageMode.WALKING_TRANSITION
        val effStat = isStationary || wheelZeroStop
        val allowCatchUp = snap.gnssAccepted && !isCanopyFallbackActive && !coldStart.decouplePositionVelocity &&
            !snap.clusterSnapped && !snap.coldStartAnchorRefined
        kinematicDistanceIntegrator.recordLongitudinalInnovation(
            snap.dEast, snap.dNorth, snap.fusedHeadingRad, effAcc, effStat,
            wheelSuppresses6B, hasBaselineEst, allowCatchUp, isDistPaused
        )
        val floorNs = pauseFloorNs(timestampNs, isDistPaused)
        kinematicDistanceIntegrator.advanceToLocationEpochNs(
            snap.fusedSpeed, timestampNs, effStat, wheelSuppresses6B, isDistPaused, floorNs
        )
        carriageCoordinator.latchWorldYawRateForLocationEpoch(timestampMs)
        currentFusedSpeedMps = snap.fusedSpeed
        if (effStat) canopyRecoveryHelper.clearChordAnchor()
    }

    @Suppress("LongParameterList")
    private fun buildAnchoredFusionResult(
        location: Location, rLat: Double, rLon: Double, rawAcc: Double, effAcc: Double,
        isCanopyFallbackActive: Boolean, timestampMs: Long, rawAltitudeM: Double?, activeMode: PhoneCarriageMode,
        wheelState: WheelSpeedFreshnessTracker.WheelFreshnessState,
        footPodState: FootPodSpeedFreshnessTracker.FootPodFreshnessState, isStationary: Boolean,
        isStationaryByClassifier: Boolean, snap: EkfStepSnapshot,
        coldStart: ColdStartDecision, canopyChord: CanopyChordResult
    ): LocationFusionResult {
        updateHeadingFromLocationOrChord(
            location, snap, rawAcc, effAcc, isCanopyFallbackActive, timestampMs, isStationary, activeMode, canopyChord
        )
        runWheelAutoCalibrationIfActive(location, location.latitude, location.longitude, rawAcc, snap.fusedSpeed)
        val fusedLat = rLat + Math.toDegrees(snap.fusedNorth / EARTH_RADIUS_METERS)
        val fusedLon = rLon + Math.toDegrees(snap.fusedEast / (EARTH_RADIUS_METERS * cos(Math.toRadians(rLat))))
        val shouldPin = computeShouldPinStationary(
            snap, isStationary, isStationaryByClassifier,
            wheelState.isWheelConfirmedStationary || footPodState.isFootPodConfirmedStationary, timestampMs
        )
        val fastWheel = wheelState.isAnyWheelFreshlyMoving &&
            wheelState.maxFreshWheelSpeedMps >= AttFusedColdStartHelper.MIN_IMMEDIATE_WHEEL_RELEASE_SPEED_MPS
        return LocationFusionResult(
            accepted = true, timestampMs = timestampMs, fusedLat = fusedLat, fusedLon = fusedLon,
            fusedSpeed = snap.fusedSpeed, fusedBearing = snap.fusedBearing,
            fusedAccuracy = max(effAcc, sqrt(snap.fusedPosVar)), shouldPinStationary = shouldPin,
            allowColdStartPinRelease = coldStart.shouldReleasePin, isFreshWheelMovingFast = fastWheel,
            rawAltitudeM = rawAltitudeM, carriageMode = activeMode
        )
    }

    private fun computeShouldPinStationary(
        snap: EkfStepSnapshot, isStationary: Boolean, isStationaryByClassifier: Boolean,
        extConfirmedStationary: Boolean, timestampMs: Long
    ): Boolean {
        if (snap.clusterSnapped || snap.coldStartAnchorRefined) return true
        val pinRequested = isStationaryByClassifier || (isStationary &&
            (extConfirmedStationary || pocketWalkingPdr.isConfirmedStationary(timestampMs)))
        return pinRequested && snap.gnssAccepted && !host.isStationaryPinned()
    }

    private fun handleStandstillResumeTransition(isStationary: Boolean, timestampMs: Long) {
        if (isStationary) {
            if (stationarySinceMs == Long.MIN_VALUE) stationarySinceMs = timestampMs
        } else if (shouldTriggerPostStandstillResume(timestampMs)) onPauseResumed(timestampMs)
        else stationarySinceMs = Long.MIN_VALUE
    }

    private fun shouldTriggerPostStandstillResume(timestampMs: Long): Boolean {
        val stoppedAt = stationarySinceMs
        if (stoppedAt == Long.MIN_VALUE || lastMovingLocationTimestampMs <= 0L) return false
        val gapMs = UnicycleOdometryEkf.PAUSE_RESUME_GAP_MS
        return (timestampMs - stoppedAt) >= gapMs || (timestampMs - lastMovingLocationTimestampMs) >= gapMs
    }

    @Suppress("LongParameterList")
    private fun updateColdStartAnchorPostStep(
        newlyAnchored: Boolean, isStationary: Boolean, acc: Double, timestampMs: Long,
        snap: EkfStepSnapshot, coldStart: ColdStartDecision,
        extMoving: Boolean, poorAnchorAcc: Double
    ) {
        if (isStationary) {
            if (poorAnchorAcc.isFinite()) coldStartHelper.onStationaryAnchorUpdated(acc, snap.residualMeters)
        } else {
            lastMovingLocationTimestampMs = timestampMs
            lastFreshMovingGnssTimestampMs = timestampMs
            outageZeroSpeedPublished = false
            val confirmedMoving = coldStart.shouldReleasePin || extMoving || coldStartHelper.hasAnchoredHeading
            if (!newlyAnchored && !host.isStationaryPinned() && confirmedMoving) {
                coldStartHelper.clearPoorColdStartAnchor()
            }
        }
    }

    private fun computeStationaryByClassifier(
        profile: CarriageFilterProfile, isWheelMoving: Boolean,
        hasTrustedGpsSpeed: Boolean, gpsSpeed: Double, gnssDispSpeed: Double?,
        hasDopplerZeroWalkMotion: Boolean = false
    ): Boolean {
        val movingByGnss = (hasTrustedGpsSpeed && gpsSpeed > MOVING_GNSS_THRESHOLD_MPS) ||
            (!hasTrustedGpsSpeed && (gnssDispSpeed ?: 0.0) > MOVING_GNSS_THRESHOLD_MPS) ||
            (hasDopplerZeroWalkMotion && (gnssDispSpeed ?: 0.0) > SLOW_WALK_DISP_UNPIN_MPS)
        return profile.forceStationaryPinning && !isWheelMoving && !movingByGnss
    }

    @Suppress("LongParameterList")
    private fun computeGnssStationary(
        acc: Double, hasTrustedGpsSpeed: Boolean, gpsSpeed: Double, gnssDispSpeed: Double?,
        wheelState: WheelSpeedFreshnessTracker.WheelFreshnessState,
        footPodState: FootPodSpeedFreshnessTracker.FootPodFreshnessState, timestampMs: Long,
        activeMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN,
        isWalkCorroborated: Boolean = false,
        isAccelAtRest: Boolean = host.isAccelerometerAtRest(timestampMs),
        isExtStat: Boolean = host.isExternalSpeedSensorStationary(timestampMs)
    ): Boolean {
        if (wheelState.isAnyWheelFreshlyMoving || footPodState.isAnyFootPodFreshlyMoving) return false
        val effGnss = if (hasTrustedGpsSpeed) gpsSpeed else (gnssDispSpeed ?: 0.0)
        val extStop = (wheelState.isWheelConfirmedStationary || footPodState.isFootPodConfirmedStationary) &&
            effGnss <= WheelSpeedFreshnessTracker.WHEEL_STOPPED_MAX_GNSS_SPEED_MPS
        val poorColdRest = acc > UnicycleOdometryEkf.COLD_START_POOR_ACCURACY_METERS &&
            !coldStartHelper.hasAnchoredHeading && isAccelAtRest
        return extStop || poorColdRest || isLowSpeedConfirmedStationary(
            hasTrustedGpsSpeed, gpsSpeed, gnssDispSpeed, activeMode, isWalkCorroborated, isAccelAtRest, isExtStat
        )
    }

    @Suppress("LongParameterList")
    private fun isLowSpeedConfirmedStationary(
        hasTrusted: Boolean, gpsSpd: Double, gnssDispSpeed: Double?, activeMode: PhoneCarriageMode,
        isWalkCorroborated: Boolean, isAccelAtRest: Boolean, isExtStat: Boolean
    ): Boolean {
        if (!hasTrusted || gpsSpd > SPEED_ZERO_THRESHOLD) return false
        if (isExtStat || isAccelAtRest) return true
        val activeNonStatWalkOrDisp = activeMode != PhoneCarriageMode.STATIONARY &&
            (isWalkCorroborated || (gnssDispSpeed ?: 0.0) > SLOW_WALK_DISP_UNPIN_MPS)
        return !activeNonStatWalkOrDisp && synchronized(ekf) { ekf.speedMps } <= SPEED_ZERO_THRESHOLD
    }

    private fun resolveOrInitTangentAnchor(
        lat: Double, lon: Double, acc: Double, timestampMs: Long, isStationary: Boolean
    ): TangentAnchor? = synchronized(ekf) {
        var newlyAnchored = false
        if (!hasValidGnssAnchor || refLat == null || refLon == null) {
            if (acc <= 0.0 || acc > UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS) {
                if (isStationary) ekf.applyZeroVelocityUpdate(timestampMs)
                return null
            }
            refLat = lat
            refLon = lon
            hasValidGnssAnchor = true
            newlyAnchored = true
            ekf.reanchorPosition(0.0, 0.0, max(MIN_ANCHOR_POS_VAR_M2, acc * acc))
        }
        TangentAnchor(refLat ?: 0.0, refLon ?: 0.0, newlyAnchored)
    }

    private fun isActiveMotionEvidence(mode: PhoneCarriageMode, timestampMs: Long): Boolean =
        mode.isRunningMode() || mode == PhoneCarriageMode.WALKING_TRANSITION || mode.isCyclingMode() ||
            carriageClassifier.currentStepFrequencyHz(timestampMs) != null

    @Suppress("LongParameterList")
    private fun runEkfLocationStep(
        eastM: Double, northM: Double, acc: Double, rawAcc: Double, timestampMs: Long, isStationary: Boolean,
        hasGpsSpeed: Boolean, gpsSpeed: Double, wheelState: WheelSpeedFreshnessTracker.WheelFreshnessState,
        wheelSuppresses6B: Boolean, extSpeedActive: Boolean, gnssDispSpeed: Double?,
        baselineEst: BaselineSpeedEstimate?, coldStart: ColdStartDecision, poorAnchorAcc: Double,
        fallback: CanopyFallbackDecision, canopyChord: CanopyChordResult,
        isWalkCorroborated: Boolean = false
    ): EkfStepSnapshot = synchronized(ekf) {
        if (isStationary) {
            ekf.applyZeroVelocityUpdate(timestampMs)
        } else {
            applyMovingSpeedUpdatesLocked(
                rawAcc, timestampMs, hasGpsSpeed, gpsSpeed, wheelState, wheelSuppresses6B, extSpeedActive,
                gnssDispSpeed, baselineEst, fallback, canopyChord, coldStart.directedWalkSpeedMps, isWalkCorroborated
            )
        }
        val seedRad = coldStart.seedHeadingRad ?: canopyChord.seedHeadingRad
        val seedVar = if (coldStart.seedHeadingRad != null) coldStart.seedHeadingVarRad2
        else canopyChord.seedHeadingVarRad2
        if (seedRad != null && ekf.seedInitialHeading(seedRad, seedVar, timestampMs)) {
            coldStartHelper.markHeadingAnchored()
        }
        val priorE = ekf.eastMeters
        val priorN = ekf.northMeters
        val accepted = ekf.updateGnssPosition(
            eastM, northM, acc, timestampMs, isStationary,
            coldStart.decouplePositionVelocity && seedRad == null, poorAnchorAcc, fallback.maxPositionAccuracyMeters
        )
        if (accepted && !isStationary) outageZuptApplied = false
        EkfStepSnapshot(
            accepted, ekf.consumeStationaryClusterSnapped(), ekf.consumeColdStartAnchorRefined(),
            hypot(eastM - ekf.eastMeters, northM - ekf.northMeters), ekf.eastMeters, ekf.northMeters,
            ekf.eastMeters - priorE, ekf.northMeters - priorN,
            ekf.headingRad, ekf.speedMps, ekf.bearingDeg, ekf.positionVariance
        )
    }

    @Suppress("LongParameterList")
    private fun applyMovingSpeedUpdatesLocked(
        rawAcc: Double, timestampMs: Long, hasGpsSpeed: Boolean, gpsSpeed: Double,
        wheelState: WheelSpeedFreshnessTracker.WheelFreshnessState, wheelSuppresses6B: Boolean,
        extSpeedActive: Boolean, gnssDispSpeed: Double?, baselineEst: BaselineSpeedEstimate?,
        fallback: CanopyFallbackDecision, canopyChord: CanopyChordResult,
        directedWalkSpeedMps: Double? = null,
        isWalkCorroborated: Boolean = false
    ) {
        val dopplerZeroWalkFallback = isDopplerZeroWalkFallback(
            hasGpsSpeed, gpsSpeed, extSpeedActive, isWalkCorroborated
        )
        val hasGnssWalkChord = baselineEst != null ||
            (gnssDispSpeed != null && gnssDispSpeed > SPEED_ZERO_THRESHOLD) ||
            directedWalkSpeedMps != null
        applyPrimarySpeedSourceLocked(
            rawAcc, timestampMs, hasGpsSpeed, gpsSpeed, wheelState, wheelSuppresses6B, extSpeedActive,
            gnssDispSpeed, directedWalkSpeedMps, baselineEst, fallback, dopplerZeroWalkFallback, isWalkCorroborated
        )
        if (baselineEst != null) ekf.updateSpeed(baselineEst.speedMps, baselineEst.variance, timestampMs)
        canopyChord.canopySpeedMps?.let { ekf.updateSpeed(it, canopyChord.canopySpeedVar, timestampMs) }
        applyPdrWalkPriorLocked(rawAcc, timestampMs, extSpeedActive, dopplerZeroWalkFallback, hasGnssWalkChord)
        applyWheelUpperBoundLocked(wheelState, currentCarriageMode, timestampMs)
    }

    private fun isDopplerZeroWalkFallback(
        hasGpsSpeed: Boolean, gpsSpeed: Double, extSpeedActive: Boolean, isWalkCorroborated: Boolean
    ): Boolean = hasGpsSpeed && gpsSpeed <= SPEED_ZERO_THRESHOLD && !extSpeedActive &&
        currentCarriageMode == PhoneCarriageMode.WALKING_TRANSITION && isWalkCorroborated

    @Suppress("LongParameterList")
    private fun applyPrimarySpeedSourceLocked(
        rawAcc: Double, timestampMs: Long, hasGpsSpeed: Boolean, gpsSpeed: Double,
        wheelState: WheelSpeedFreshnessTracker.WheelFreshnessState, wheelSuppresses6B: Boolean,
        extSpeedActive: Boolean, gnssDispSpeed: Double?, directedWalkSpeedMps: Double?,
        baselineEst: BaselineSpeedEstimate?, fallback: CanopyFallbackDecision,
        dopplerZeroWalkFallback: Boolean, isWalkCorroborated: Boolean
    ) {
        val walkFallbackVar = (rawAcc * 0.04).pow(2).coerceIn(0.16, 0.36)
        when {
            fallback.useFusedPosition && baselineEst == null && fallback.fallbackSpeedMps.isFinite() ->
                ekf.updateSpeed(fallback.fallbackSpeedMps, fallback.fallbackSpeedVariance, timestampMs)
            dopplerZeroWalkFallback -> if (baselineEst == null) {
                val walkSpd = gnssDispSpeed?.takeIf { it > SPEED_ZERO_THRESHOLD } ?: directedWalkSpeedMps
                walkSpd?.let {
                    ekf.updateSpeed(min(it, MAX_WALK_DISP_FALLBACK_SPEED_MPS), walkFallbackVar, timestampMs)
                }
            }
            hasGpsSpeed -> {
                updateMovingGpsSpeedLocked(rawAcc, timestampMs, gpsSpeed, wheelState, wheelSuppresses6B)
                val degradedWalkChord = !extSpeedActive && baselineEst == null && isWalkCorroborated &&
                    rawAcc > DirectedGnssBaselineEstimator.DEGRADED_ACCURACY_THRESHOLD_M
                if (degradedWalkChord && directedWalkSpeedMps != null) {
                    ekf.updateSpeed(directedWalkSpeedMps, walkFallbackVar, timestampMs)
                }
            }
            !extSpeedActive && baselineEst == null && gnssDispSpeed != null ->
                ekf.updateSpeed(gnssDispSpeed, max(1.0, (rawAcc * 0.35).pow(2)), timestampMs)
        }
    }

    private fun applyPdrWalkPriorLocked(
        rawAcc: Double, timestampMs: Long, extSpeedActive: Boolean,
        dopplerZeroWalkFallback: Boolean, hasGnssWalkChord: Boolean
    ) {
        val isVeh = VehicleDrivingBridge.isVehicleDrivingActive(context)
        val pdrPrior = if (dopplerZeroWalkFallback) {
            pocketWalkingPdr.evaluateSpeedPrior(timestampMs, currentCarriageMode, ekf.speedMps, false, isVeh)
                .takeIf {
                    it.active && it.isConfirmedWalking &&
                        (!hasGnssWalkChord || it.speedVariance <= PocketWalkingPdrEstimator.CALIBRATED_SPEED_VAR)
                }
        } else {
            pocketWalkingPdr.evaluateDegradedSpeedPrior(
                rawAcc, timestampMs, currentCarriageMode, ekf.speedMps, extSpeedActive, isVeh
            )
        }
        pdrPrior?.let { ekf.updateSpeed(it.speedMps, it.speedVariance, timestampMs) }
    }

    @Suppress("LongParameterList")
    private fun updateHeadingFromLocationOrChord(
        location: Location, snap: EkfStepSnapshot, rawAcc: Double, effAcc: Double, isCanopyFallbackActive: Boolean,
        timestampMs: Long, isStationary: Boolean, activeMode: PhoneCarriageMode, canopyChord: CanopyChordResult
    ) {
        val isRunOrWalk = activeMode.isRunningMode() || activeMode == PhoneCarriageMode.WALKING_TRANSITION
        val isChordEligible = !isStationary && snap.gnssAccepted &&
            effAcc <= CanopyHeadingRecoveryHelper.MAX_CLEAN_CHORD_ACCURACY_M
        when {
            isTrustedDopplerHeading(location, rawAcc, isStationary, isCanopyFallbackActive) -> {
                applyDopplerHeading(location.bearing.toDouble(), timestampMs)
                if (isChordEligible) {
                    canopyRecoveryHelper.updateCleanSkyChordAnchor(snap.fusedEast, snap.fusedNorth, timestampMs)
                } else canopyRecoveryHelper.clearCleanSkyChordAnchor()
            }
            canopyChord.anchoredUpdateHeadingRad != null -> applyOfflineHeading(
                canopyChord.anchoredUpdateHeadingRad, canopyChord.anchoredUpdateVarRad2, timestampMs
            )
            isChordEligible && isRunOrWalk -> canopyRecoveryHelper.evaluateCleanSkyChord(
                snap.fusedEast, snap.fusedNorth, timestampMs, activeMode.profile
            )?.let { rad -> applyOfflineHeading(rad, activeMode.profile.chordHeadingVarianceRad2, timestampMs) }
            !isRunOrWalk -> canopyRecoveryHelper.clearCleanSkyChordAnchor()
        }
    }

    private fun isTrustedDopplerHeading(
        location: Location, rawAcc: Double, isStationary: Boolean, isCanopyFallbackActive: Boolean
    ): Boolean = !isStationary && !isCanopyFallbackActive &&
        rawAcc <= UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS &&
        location.hasSpeed() && location.hasBearing() &&
        location.speed > UnicycleOdometryEkf.MIN_DOPPLER_SPEED_MPS

    private fun applyOfflineHeading(headingRad: Double, varRad2: Double, timestampMs: Long) = synchronized(ekf) {
        if (ekf.updateOfflineHeading(headingRad, varRad2, timestampMs)) coldStartHelper.markHeadingAnchored()
    }

    private fun applyDopplerHeading(bearingDeg: Double, timestampMs: Long) {
        val enuRad = Math.toRadians((450.0 - bearingDeg) % 360.0)
        val varRad2 = Math.toRadians(DOPPLER_HEADING_STD_DEG).let { it * it }
        synchronized(ekf) {
            if (ekf.updateDopplerHeading(enuRad, varRad2, timestampMs)) coldStartHelper.markHeadingAnchored()
        }
    }

    private fun runWheelAutoCalibrationIfActive(
        location: Location, lat: Double, lon: Double, acc: Double, fusedSpeed: Double
    ) {
        if (!AttFusedPreferences.isEffectiveAutoCalibActive(context)) return
        val pLat = lastCalibLat
        val pLon = lastCalibLon
        val pAlt = lastCalibAlt
        val pRevs = lastCalibRevolutions
        val curRevs = currentTotalRevolutions
        val deltaRevs = if (pRevs != null && curRevs != null) curRevs - pRevs else 0.0
        if (pLat != null && pLon != null && deltaRevs > 0.0) {
            val stepN = Math.toRadians(lat - pLat) * EARTH_RADIUS_METERS
            val stepE = Math.toRadians(lon - pLon) * EARTH_RADIUS_METERS * cos(Math.toRadians(pLat))
            val dist2d = hypot(stepN, stepE)
            val dist3d = if (pAlt != null && location.hasAltitude() && !location.altitude.isNaN()) {
                hypot(dist2d, location.altitude - pAlt)
            } else dist2d
            val speed = if (location.hasSpeed() && !location.speed.isNaN()) location.speed.toDouble() else fusedSpeed
            processWheelCalibrationStep(dist3d, deltaRevs, acc, speed, host.currentYawRateValue())
        }
        lastCalibLat = lat
        lastCalibLon = lon
        lastCalibRevolutions = curRevs
        lastCalibAlt = if (location.hasAltitude() && !location.altitude.isNaN()) location.altitude else null
    }

    private fun processWorldYawStep(
        worldYawRate: Double, rawGyroMag: Double, dtSec: Double, timestampMs: Long,
        clfYaw: Double = worldYawRate, eventEpochNs: Long = timestampMs * AttFusedTimestampNormalizer.NS_PER_MS
    ) {
        val wheelState = wheelFreshnessTracker.evaluateAt(
            timestampMs, wheelCalibrator.circumferenceMeters, freshGnssSpeedForBraking(timestampMs)
        )
        if (wheelState.shouldNotifyClassifierZero) carriageClassifier.ingestWheelSpeed(0.0, timestampMs)
        carriageClassifier.ingestGyro(clfYaw, rawGyroMag, timestampMs)
        sportDiscriminator.onGyroSample(rawGyroMag, timestampMs)
        val mode = classifyAndSyncHeadingUnlock(timestampMs)
        val (yawForEkf, noiseScale, isGlanceSpike) =
            carriageCoordinator.prepareYawForEkf(worldYawRate, mode, timestampMs)
        val isVeh = VehicleDrivingBridge.isVehicleDrivingActive(context)
        val extMoving = wheelState.isAnyWheelFreshlyMoving || footPodCoordinator.hasFreshIndoorSpeed(timestampMs)
        val outageZupt = evaluateOutageZupt(timestampMs, mode, extMoving, isVeh)
        val outcome = predictYawLocked(
            dtSec, yawForEkf, timestampMs, noiseScale, wheelState, extMoving, outageZupt, mode, isVeh
        )
        if (outcome.shouldFreezeEkf) {
            if (stationarySinceMs == Long.MIN_VALUE) stationarySinceMs = timestampMs
            if (outcome.didZupt || !outageZeroSpeedPublished) {
                outageZeroSpeedPublished = true
                host.onPublishStationaryZeroSpeed()
            }
        }
        integrateKinematicYawStep(outcome, dtSec, timestampMs, eventEpochNs, mode, wheelState, extMoving, yawForEkf)
        if (outcome.outageDrResult != null && !host.isStationaryPinned() && !host.isIndoorMode()) {
            host.onPublishOutageDeadReckonedLocation(outcome.outageDrResult)
        }
        if (!isGlanceSpike) carriageCoordinator.recordWorldYawRate(worldYawRate, dtSec, timestampMs)
        val needActive = lastActiveWriteMs == Long.MIN_VALUE || timestampMs < lastActiveWriteMs ||
            (timestampMs - lastActiveWriteMs) >= LAST_ACTIVE_THROTTLE_MS
        if (needActive) {
            lastActiveWriteMs = timestampMs
            host.onMarkActive()
        }
    }

    private fun evaluateOutageZupt(
        timestampMs: Long, mode: PhoneCarriageMode, wheelMoving: Boolean, isVeh: Boolean
    ): Boolean {
        val hasHwSteps = mode == PhoneCarriageMode.WALKING_TRANSITION &&
            carriageClassifier.currentStepFrequencyHz(timestampMs) != null
        val pWalk = mode == PhoneCarriageMode.WALKING_TRANSITION && pocketWalkingPdr.isConfirmedWalking(timestampMs)
        val pStat = if (hasHwSteps) false
        else pocketWalkingPdr.isStationaryPinningActive(timestampMs, mode, wheelMoving, isVeh)
        return pStat || KinematicDistanceIntegrator.shouldForceOutageZupt(
            timestampMs, lastFreshMovingGnssTimestampMs, mode.profile.forceStationaryPinning, wheelMoving
        ) { carriageCoordinator.hasActiveLocomotionCorroboration(mode, timestampMs) || pWalk || hasHwSteps }
    }

    @Suppress("LongParameterList")
    private fun predictYawLocked(
        dtSec: Double, yawForEkf: Double, timestampMs: Long, noiseScale: Double,
        wheelState: WheelSpeedFreshnessTracker.WheelFreshnessState, extMoving: Boolean, outageZupt: Boolean,
        mode: PhoneCarriageMode, isVehicleDriving: Boolean
    ): YawPredictOutcome = synchronized(ekf) {
        val freeze = outageZupt &&
            (ekf.speedMps > 0.0 || lastFreshMovingGnssTimestampMs != Long.MIN_VALUE || outageZuptApplied)
        var didZupt = false
        var drResult: LocationFusionResult? = null
        if (freeze) {
            if (ekf.speedMps > 0.0 || !outageZuptApplied) {
                ekf.applyZeroVelocityUpdate(timestampMs)
                outageZuptApplied = true
                didZupt = true
            }
            ekf.predict(dtSec, yawForEkf, timestampMs, noiseScale, isStationary = true)
        } else {
            applyWheelUpperBoundLocked(wheelState, mode, timestampMs)
            val pdrOut = pocketWalkingPdr.evaluateThrottledOutageSpeedPrior(
                timestampMs, lastFreshMovingGnssTimestampMs, mode, ekf.speedMps, extMoving, isVehicleDriving
            )?.also { ekf.updateSpeed(it.speedMps, it.speedVariance, timestampMs) }
            ekf.predict(dtSec, yawForEkf, timestampMs, noiseScale)
            if (pdrOut != null && hasValidGnssAnchor) {
                drResult = buildOutageDrResult(refLat, refLon, ekf, timestampMs, mode, EARTH_RADIUS_METERS)
            }
        }
        YawPredictOutcome(
            ekf.speedMps.also { currentFusedSpeedMps = it }, freeze, didZupt, drResult,
            ekf.eastMeters, ekf.northMeters, ekf.headingRad
        )
    }

    @Suppress("LongParameterList")
    private fun integrateKinematicYawStep(
        outcome: YawPredictOutcome, dtSec: Double, timestampMs: Long, eventEpochNs: Long,
        mode: PhoneCarriageMode, wheelState: WheelSpeedFreshnessTracker.WheelFreshnessState,
        extMoving: Boolean, yawForEkf: Double
    ) {
        if (!hasValidGnssAnchor) return
        RadarPoseTrailStore.recordPose(
            timestampMs, outcome.eastM, outcome.northM, outcome.headingRad,
            outcome.speedAfterPredict, yawForEkf, mode
        )
        val statByClass = mode.profile.forceStationaryPinning &&
            !extMoving && outcome.speedAfterPredict <= MOVING_GNSS_THRESHOLD_MPS
        val isStat = host.isStationaryPinned() || host.isIndoorMode() || statByClass || outcome.shouldFreezeEkf
        val suppress = extMoving || wheelState.hasStaleHeldWheel
        val isDistPaused = host.isDistanceAccumulationPaused()
        val floorNs = pauseFloorNs(eventEpochNs, isDistPaused)
        val gapFlushM = kinematicDistanceIntegrator.onKinematicStepNs(
            outcome.speedAfterPredict, dtSec, eventEpochNs, isStat, suppress, isDistPaused, floorNs
        )
        if (gapFlushM > 0.0) host.onEmitKinematicDistance(gapFlushM)
    }

    private fun applyFootPodSpeedToEkf(speedMps: Double, variance: Double, timestampMs: Long) {
        synchronized(ekf) {
            ekf.updateSpeed(speedMps, variance, timestampMs)
            if (speedMps > SPEED_ZERO_THRESHOLD) outageZuptApplied = false
            currentFusedSpeedMps = ekf.speedMps
        }
        if (speedMps > SPEED_ZERO_THRESHOLD) outageZeroSpeedPublished = false
    }
    private fun isGnssImuCorroboratedRunning(monoMs: Long): Boolean = footPodCoordinator.isGnssImuCorroboratedRunning(
        monoMs, lastTrustedGnssTimestampMs, lastTrustedGnssSpeedMps,
        carriageClassifier.hasActiveRunFootstrike(monoMs), currentCarriageMode.isRunningMode()
    )
    private fun currentFreshTrustedGnssSpeedMps(monoMs: Long): Double {
        val ts = lastTrustedGnssTimestampMs
        val spd = lastTrustedGnssSpeedMps
        val fresh = ts != Long.MIN_VALUE && spd.isFinite() &&
            (monoMs - ts) in 0L..FootPodSpeedFreshnessTracker.STALE_PACKET_TIMEOUT_MS
        return if (!host.isIndoorMode() && fresh) spd else Double.NaN
    }
    private fun updateMovingGpsSpeedLocked(
        rawAcc: Double, timestampMs: Long, gpsSpeed: Double,
        wheelState: WheelSpeedFreshnessTracker.WheelFreshnessState, wheelSuppresses6B: Boolean
    ) {
        val openSky = rawAcc.isFinite() && rawAcc > 0.0 && rawAcc <= BRAKING_OPEN_SKY_MAX_ACC_M
        val slower = gpsSpeed < ekf.speedMps
        val isBrakingGnss = wheelState.isAnyWheelFreshlyMoving && openSky &&
            WheelSpeedFreshnessTracker.isCorroboratedBraking(
                gpsSpeed, wheelState.maxFreshWheelSpeedMps, wheelState.hasAnyBrakingFrozenWheel
            )
        val staleOrBraking = wheelState.hasStaleHeldWheel || isBrakingGnss
        if (openSky && staleOrBraking && slower) {
            ekf.applySpeedUpperBound(gpsSpeed, BRAKING_OPEN_SKY_GNSS_VARIANCE, timestampMs)
        } else {
            val effVar = DirectedGnssBaselineEstimator.calibratedDopplerVariance(rawAcc, wheelSuppresses6B)
            ekf.updateSpeed(gpsSpeed, effVar, timestampMs, wheelState.hasStaleHeldWheel && slower)
        }
    }
    private fun applyWheelUpperBoundLocked(
        w: WheelSpeedFreshnessTracker.WheelFreshnessState, mode: PhoneCarriageMode, tsMs: Long
    ) {
        val allow = w.hasStaleHeldWheel && w.physicalUpperBoundSpeedMps.isFinite() &&
            mode != PhoneCarriageMode.WALKING_TRANSITION
        if (allow) ekf.applySpeedUpperBound(w.physicalUpperBoundSpeedMps, WHEEL_UPPER_BOUND_VARIANCE, tsMs)
    }
    private fun isBrakingWheelUpdate(monoMs: Long, eff: Double, gnss: Double): Boolean {
        if (!gnss.isFinite() || eff <= SPEED_ZERO_THRESHOLD) return false
        val wSt = wheelFreshnessTracker.evaluateAt(monoMs, wheelCalibrator.circumferenceMeters, gnss)
        return WheelSpeedFreshnessTracker.isCorroboratedBraking(gnss, eff, wSt.hasAnyBrakingFrozenWheel)
    }
    private fun freshGnssSpeedForBraking(
        nowMs: Long, maxAccM: Double = UnicycleOdometryEkf.MAX_GNSS_ACCURACY_METERS
    ): Double {
        if (host.isIndoorMode()) return Double.NaN
        val ts = lastTrustedGnssTimestampMs
        val spd = lastTrustedGnssSpeedMps
        val acc = lastTrustedGnssAccMeters
        val valid = ts != Long.MIN_VALUE && spd.isFinite() && spd >= 0.0
        val accValid = acc.isFinite() && acc > 0.0 && acc <= maxAccM
        return if (valid && accValid && (nowMs - ts) in 0L..BRAKING_GNSS_FRESH_WINDOW_MS) spd else Double.NaN
    }
    private fun classifyAndSyncHeadingUnlock(timestampMs: Long, forceClassify: Boolean = false): PhoneCarriageMode {
        val mode = carriageCoordinator.updateCarriageClassification(timestampMs, forceClassify)
        if (canopyRecoveryHelper.observeCarriageMode(mode)) unlockHeadingForTransition(timestampMs)
        return mode
    }
    private fun unlockHeadingForTransition(timestampMs: Long) {
        synchronized(ekf) { ekf.unlockHeadingCovariance(timestampMs = timestampMs) }
        coldStartHelper.resetHeadingAnchor()
        canopyRecoveryHelper.clearChordAnchor()
    }
}
private data class TangentAnchor(val lat: Double, val lon: Double, val newlyAnchored: Boolean)
private data class EkfStepSnapshot(
    val gnssAccepted: Boolean, val clusterSnapped: Boolean, val coldStartAnchorRefined: Boolean,
    val residualMeters: Double, val fusedEast: Double, val fusedNorth: Double, val dEast: Double, val dNorth: Double,
    val fusedHeadingRad: Double, val fusedSpeed: Double, val fusedBearing: Double, val fusedPosVar: Double
)
private data class YawPredictOutcome(
    val speedAfterPredict: Double, val shouldFreezeEkf: Boolean, val didZupt: Boolean,
    val outageDrResult: AttFusedHorizontalController.LocationFusionResult? = null,
    val eastM: Double = 0.0, val northM: Double = 0.0, val headingRad: Double = 0.0
)
private fun computeVectorNorm3(v: FloatArray): Double =
    sqrt(v[0].toDouble() * v[0] + v[1].toDouble() * v[1] + v[2].toDouble() * v[2])

@Suppress("LongParameterList")
private fun buildOutageDrResult(
    rLat: Double?, rLon: Double?, ekf: UnicycleOdometryEkf, tsMs: Long, mode: PhoneCarriageMode, earthR: Double
): AttFusedHorizontalController.LocationFusionResult? {
    if (rLat == null || rLon == null) return null
    val lat = rLat + Math.toDegrees(ekf.northMeters / earthR)
    val lon = rLon + Math.toDegrees(ekf.eastMeters / (earthR * cos(Math.toRadians(rLat))))
    val acc = max(CanopyHeadingRecoveryHelper.MIN_FUSED_EFFECTIVE_ACCURACY_M, sqrt(ekf.positionVariance))
    return AttFusedHorizontalController.LocationFusionResult(
        true, tsMs, lat, lon, ekf.speedMps, ekf.bearingDeg, acc, carriageMode = mode
    )
}
