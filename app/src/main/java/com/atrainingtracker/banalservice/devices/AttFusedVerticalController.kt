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
import android.hardware.SensorManager
import android.util.Log
import com.atrainingtracker.banalservice.odometry.BarometricBucketDispersion
import com.atrainingtracker.banalservice.odometry.KinematicAltitudeSlopeEkf
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Modular vertical altitude & slope fusion controller owning [KinematicAltitudeSlopeEkf],
 * [BarometricBucketDispersion], [BarometricAltitudeFilter], `2.0 m` ascent/descent hysteresis,
 * `ATT-9854` (`REQ-FIL-063`) pre-start/auto-pause raw ISA suppression, and unified causal DEM/GPS
 * reference anchoring (`REQ-FIL-064.1`, `ATT-9859`).
 *
 * Lock discipline: leaf monitor in the strict 3-level hierarchy
 * `AttFusedDevice (this) -> AttFusedHorizontalController -> AttFusedVerticalController`.
 * NEVER invokes `@Synchronized` host/`MyDevice` methods while holding its own monitor.
 */
@Suppress("MagicNumber", "TooGenericExceptionCaught", "ReturnCount")
class AttFusedVerticalController(
    private val context: Context,
    private val useDirectPreferences: Boolean,
    private val host: VerticalHost
) {
    /** Non-locking host adapter; implementations MUST NOT acquire host device (`this`) monitors. */
    interface VerticalHost {
        fun resolveCarriageMode(): PhoneCarriageMode
        fun resolveSpeedMps(): Double
        fun readLegacyDemSensor(): Pair<Double, Long>?
        fun readLegacyGpsSensor(): Pair<Double, Long>?
        fun onEmitAltitude(altM: Double?)
        fun onEmitAscentIncrement(deltaM: Double)
        fun onEmitDescentIncrement(deltaM: Double)
        fun onEmitSlope(slopePercent: Int)
        fun onEmitVerticalSpeed(vamMph: Int)
        fun currentAltitudeValue(): Double?
    }

    /**
     * Payload returned by [calibrate] so the host device dispatches `ALTITUDE_CORRECTION_INTENT`
     * strictly outside this controller's monitor (`REQ-FIL-072.3`, `ATT-9957`).
     */
    data class CalibrationDispatch(
        val deltaOffset: Double,
        val prevCalibrationWallMs: Long,
        val currentCalibrationWallMs: Long
    )

    /** Result of [calibrate], carrying whether calibration succeeded and any optional drift broadcast. */
    data class CalibrationOutcome(
        val applied: Boolean,
        val dispatch: CalibrationDispatch? = null
    )

    companion object {
        private const val TAG = "AttFusedVerticalCtrl"
        private const val DEFAULT_MIN_SPEED_MPS = 0.5
        private const val CARRIAGE_RBARO_ALPHA = 0.35
        private const val CARRIAGE_RBARO_SNAP_EPS = 0.01
        private const val MIN_RBARO_M2 = 0.1
        private const val MIN_VALID_RESUME_ALT_M = -500.0
        private const val MAX_VALID_RESUME_ALT_M = 9000.0
        private const val CALIBRATION_IDEMPOTENT_EPS_M = 0.5
        private const val MIN_BROADCAST_DELTA_M = 0.1
        private const val MAX_BROADCAST_DELTA_M = 500.0
        private const val CONFIRMED_STANDSTILL_SPEED_MPS = 0.1
        const val ASCENT_DESCENT_HYSTERESIS_METERS = 2.0
        const val DEM_STALENESS_THRESHOLD_MS = 15_000L
        const val STANDSTILL_SLOPE_CLEAR_DELAY_MS = 10_000L
        const val BARO_AGGREGATION_WINDOW_MS = 950L
        private const val CLOCK_SKEW_TOLERANCE_MS = 500L
        const val STARTUP_REFERENCE_GRACE_MS = 5_000L
        const val UNANCHORED_PUBLICATION_GRACE_MS = 90_000L
    }

    val ekf = KinematicAltitudeSlopeEkf()
    val baroFilter = BarometricAltitudeFilter()

    private val baroBucket = BarometricBucketDispersion()
    private var lastAltitude: Double = Double.NaN
    private var ascentDescentAnchorAltitude: Double = Double.NaN
    private var lastStepTimestampMs: Long = 0L
    private var standstillStartTimestampMs: Long = 0L
    private var lastDemUpdateTimestampMs: Long = 0L
    private var lastGpsUpdateTimestampMs: Long = 0L
    private var firstBaroTimestampMs: Long = -1L
    private var startupGraceStartTimestampMs: Long = -1L
    private var lastBaroEmitTimestampMs: Long = -1L
    private var lastBaroBucketTimestampMs: Long = -1L
    private var isExplicitlyCalibrated: Boolean = false
    private var uncountedCalibrationDeltaM: Double = 0.0
    private var lastCalibrationWallTimeMs: Long = -1L
    private var effectiveRBaro: Double = KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO
    private var lastObservedCarriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN

    // Direct in-process reference buffers (monotonic timeline in AttFusedDevice)
    private var directDemAltitudeM: Double = Double.NaN
    private var directDemTimestampMs: Long = 0L
    private var directGpsAltitudeM: Double = Double.NaN
    private var directGpsTimestampMs: Long = 0L

    @Volatile
    var isEffectiveBarometer: Boolean = true
        private set

    @Volatile
    var isEffectiveDem: Boolean = false
        private set

    @Volatile
    var isEffectiveGps: Boolean = false
        private set

    @Volatile
    var isEffectiveSpeed: Boolean = true
        private set

    var lastDemUpdateTimestampMsForTest: Long
        get() = lastDemUpdateTimestampMs
        set(value) { lastDemUpdateTimestampMs = value }

    var lastGpsUpdateTimestampMsForTest: Long
        get() = lastGpsUpdateTimestampMs
        set(value) { lastGpsUpdateTimestampMs = value }

    /**
     * Refreshes cached effective preferences and returns the resolved [EffectiveState] so the host
     * device can update hardware listeners strictly outside this controller's monitor.
     */
    @Synchronized
    fun refreshCachedPreferences(): AttFusedAltitudePreferences.EffectiveState {
        val state = if (useDirectPreferences) {
            AttFusedAltitudePreferences.getDirectEffectiveState(context)
        } else {
            AttFusedAltitudePreferences.getEffectiveState(context)
        }
        isEffectiveBarometer = state.isBarometerActive
        isEffectiveDem = state.isDemActive
        isEffectiveGps = state.isGpsActive
        isEffectiveSpeed = state.isSpeedActive
        ekf.setMode(state.isDemActive || state.isGpsActive)
        return state
    }

    /** Buffers a direct in-process DEM candidate on the active clock domain for causal consumption. */
    @Synchronized
    fun bufferDirectDemReference(altM: Double, timestampMs: Long) {
        if (!altM.isFinite() || timestampMs <= 0L) return
        if (timestampMs >= directDemTimestampMs) {
            directDemAltitudeM = altM
            directDemTimestampMs = timestampMs
        }
    }

    /** Buffers a direct in-process GNSS altitude candidate on the active clock domain for causal consumption. */
    @Synchronized
    fun bufferDirectGpsReference(altM: Double, timestampMs: Long) {
        if (!altM.isFinite() || timestampMs <= 0L) return
        if (timestampMs >= directGpsTimestampMs) {
            directGpsAltitudeM = altM
            directGpsTimestampMs = timestampMs
        }
    }

    /** Ingests a raw barometric pressure sample in hPa on [timestampMs] (`REQ-FIL-097.2`). */
    @Synchronized
    fun handlePressureMeasurement(pressureHpa: Float, timestampMs: Long) {
        if (TrainingApplication.isPaused() || TrainingApplication.isAutoPaused()) {
            clearBaroBucketState()
            return
        }
        val rawAlt = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, pressureHpa).toDouble()
        if (!rawAlt.isFinite()) return

        recordActiveBaroStartTimestamps(timestampMs)

        if (!ekf.isInitialized) {
            flushColdStartBaroSample(rawAlt, timestampMs)
        } else {
            accumulatePostInitBaroSample(rawAlt, timestampMs)
        }
    }

    private fun accumulatePostInitBaroSample(rawAlt: Double, timestampMs: Long) {
        val ts = resolveEffectiveBaroTimestampMs(rawAlt, timestampMs) ?: return
        baroBucket.addSample(rawAlt, ts)
        lastBaroBucketTimestampMs = ts
        if (ts - lastBaroEmitTimestampMs >= BARO_AGGREGATION_WINDOW_MS) {
            val flushed = baroBucket.flushBucket(ts, getCurrentSpeed())
            lastBaroEmitTimestampMs = ts
            if (flushed != null) {
                ingestFilteredBaroAltitude(flushed.representativeAltitudeM, ts, flushed.dispersionVarM2)
            }
        }
    }

    private fun recordActiveBaroStartTimestamps(timestampMs: Long) {
        if (!isActivelyRecording()) return
        if (firstBaroTimestampMs < 0L || timestampMs < firstBaroTimestampMs) firstBaroTimestampMs = timestampMs
        if (startupGraceStartTimestampMs < 0L || timestampMs < startupGraceStartTimestampMs) {
            startupGraceStartTimestampMs = timestampMs
        }
    }

    private fun flushColdStartBaroSample(rawAlt: Double, timestampMs: Long) {
        baroBucket.reset()
        baroBucket.addSample(rawAlt, timestampMs)
        val flushed = baroBucket.flushBucket(timestampMs, getCurrentSpeed())
        lastBaroEmitTimestampMs = timestampMs
        lastBaroBucketTimestampMs = timestampMs
        if (flushed != null) {
            ingestFilteredBaroAltitude(flushed.representativeAltitudeM, timestampMs, flushed.dispersionVarM2)
        }
    }

    private fun resolveEffectiveBaroTimestampMs(rawAlt: Double, timestampMs: Long): Long? {
        var resolved: Long? = null
        if (lastBaroEmitTimestampMs < 0L) {
            seedBaroBucket(rawAlt, timestampMs)
        } else {
            val skewFloorMs = max(lastBaroEmitTimestampMs, lastBaroBucketTimestampMs)
            val candidateTs = when {
                timestampMs >= skewFloorMs -> timestampMs
                timestampMs >= skewFloorMs - CLOCK_SKEW_TOLERANCE_MS -> skewFloorMs
                else -> -1L
            }
            if (candidateTs < 0L) {
                seedBaroBucket(rawAlt, timestampMs)
            } else if (candidateTs - lastBaroEmitTimestampMs > BarometricBucketDispersion.MULTI_SECOND_WINDOW_MS) {
                seedBaroBucket(rawAlt, candidateTs)
            } else {
                resolved = candidateTs
            }
        }
        return resolved
    }

    /** Direct test hook for injecting a reference altitude (never used by live direct DEM/GPS paths). */
    @Synchronized
    fun handleReferenceAltitude(refAltM: Double, isDem: Boolean = true, nowMs: Long) {
        ekf.setMode(isEffectiveDem || isEffectiveGps)
        val variance = if (isDem) {
            KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM
        } else {
            KinematicAltitudeSlopeEkf.DEFAULT_VAR_GPS
        }
        applyReferenceUpdate(refAltM, variance)
        publishAltitudeAndMetrics(getCurrentSpeed(), nowMs)
    }

    /**
     * Executes one 1-Hz vertical prediction and publication step, returning the refreshed
     * [AttFusedAltitudePreferences.EffectiveState] so the host can sync hardware listeners lock-safely.
     */
    @Synchronized
    fun calculateMetrics(nowMs: Long): AttFusedAltitudePreferences.EffectiveState? {
        if (TrainingApplication.isPaused() || TrainingApplication.isAutoPaused()) {
            clearBaroBucketState()
            lastStepTimestampMs = nowMs
            return null
        }

        val dtRaw = if (lastStepTimestampMs > 0L) (nowMs - lastStepTimestampMs) / 1000.0 else 1.0
        lastStepTimestampMs = nowMs
        val dtSec = dtRaw.coerceIn(0.0, KinematicAltitudeSlopeEkf.MAX_DT_SEC)

        val state = refreshCachedPreferences()
        flushPendingBaroBucketIfDue(nowMs)

        val mode = syncAdaptiveCarriageParameters()
        val speed = if (mode.profile.forceStationaryPinning) 0.0 else getCurrentSpeed()
        checkReferenceAltitude(nowMs)

        ekf.predict(dtSec, speed, allowStandstillClamping = isConfirmedStandstill(mode, speed))
        publishAltitudeAndMetrics(speed, nowMs)
        return state
    }

    @Synchronized
    fun getCurrentSpeed(): Double {
        if (!isEffectiveSpeed) return 0.0
        return max(0.0, host.resolveSpeedMps())
    }

    /** Returns whether vertical altitude has a trusted ground-truth anchor or calibration (`REQ-FIL-072.3`). */
    @Synchronized
    fun isCalibrated(): Boolean = isExplicitlyCalibrated || (ekf.is3StateMode && ekf.hasReferenceAnchor)

    /**
     * Calibrates vertical altitude to ground-truth [referenceAltitudeM] (manual cockpit or Known
     * Location calibration, `REQ-FIL-072.3`, `ATT-9957`) using UTC wall-clock [wallClockMs] matching
     * SQLite `strftime('%s', time)`. Returns any significant drift broadcast payload so the host
     * dispatches `ALTITUDE_CORRECTION_INTENT` strictly outside this controller's monitor.
     */
    @Synchronized
    fun calibrate(referenceAltitudeM: Double, wallClockMs: Long): CalibrationOutcome {
        if (!referenceAltitudeM.isFinite() ||
            referenceAltitudeM <= MIN_VALID_RESUME_ALT_M ||
            referenceAltitudeM >= MAX_VALID_RESUME_ALT_M
        ) {
            return CalibrationOutcome(applied = false)
        }
        if (isCalibrated() && ekf.isInitialized &&
            abs(ekf.altitude - referenceAltitudeM) < CALIBRATION_IDEMPOTENT_EPS_M
        ) {
            isExplicitlyCalibrated = true
            ekf.markExplicitlyCalibratedAnchor()
            return CalibrationOutcome(applied = true)
        }

        val wasInitialized = ekf.isInitialized
        val wasAnchored = wasInitialized && (!ekf.is3StateMode || ekf.hasReferenceAnchor)
        val deltaOffset = if (wasInitialized) referenceAltitudeM - ekf.altitude else 0.0

        baroBucket.reset()
        lastBaroEmitTimestampMs = -1L
        lastBaroBucketTimestampMs = -1L
        ekf.setMode(isEffectiveDem || isEffectiveGps)
        if (!ekf.calibrateReferenceAltitude(referenceAltitudeM)) {
            return CalibrationOutcome(applied = false)
        }

        isExplicitlyCalibrated = true
        recordUncountedCalibrationDelta(wasAnchored, deltaOffset)
        ascentDescentAnchorAltitude = if (wasAnchored && !ascentDescentAnchorAltitude.isNaN()) {
            ascentDescentAnchorAltitude + deltaOffset
        } else {
            referenceAltitudeM
        }
        lastAltitude = referenceAltitudeM
        host.onEmitAltitude(referenceAltitudeM)

        val prevWallMs = lastCalibrationWallTimeMs
        lastCalibrationWallTimeMs = wallClockMs
        return CalibrationOutcome(
            applied = true,
            dispatch = buildCalibrationDispatch(wasInitialized, deltaOffset, prevWallMs, wallClockMs)
        )
    }

    private fun recordUncountedCalibrationDelta(wasAnchored: Boolean, deltaOffset: Double) {
        if (wasAnchored && deltaOffset.isFinite()) {
            uncountedCalibrationDeltaM = (uncountedCalibrationDeltaM + deltaOffset)
                .coerceIn(-MAX_BROADCAST_DELTA_M, MAX_BROADCAST_DELTA_M)
        }
    }

    private fun buildCalibrationDispatch(
        wasInitialized: Boolean,
        deltaOffset: Double,
        prevWallMs: Long,
        wallClockMs: Long
    ): CalibrationDispatch? {
        val inRange = abs(deltaOffset) >= MIN_BROADCAST_DELTA_M && abs(deltaOffset) <= MAX_BROADCAST_DELTA_M
        return if (wasInitialized && inRange) CalibrationDispatch(deltaOffset, prevWallMs, wallClockMs) else null
    }

    /** Silently re-anchors live EKF & hysteresis on crash/service resume (`REQ-STB-025.3`, `REQ-FIL-072.3`). */
    @Synchronized
    fun reanchorOnResume(lastAltitudeM: Double) {
        if (!lastAltitudeM.isFinite() ||
            lastAltitudeM <= MIN_VALID_RESUME_ALT_M ||
            lastAltitudeM >= MAX_VALID_RESUME_ALT_M
        ) {
            return
        }
        baroBucket.reset()
        lastBaroEmitTimestampMs = -1L
        lastBaroBucketTimestampMs = -1L
        ekf.setMode(isEffectiveDem || isEffectiveGps)
        ekf.reanchorOnResume(lastAltitudeM)
        isExplicitlyCalibrated = true
        uncountedCalibrationDeltaM = 0.0
        ascentDescentAnchorAltitude = lastAltitudeM
        lastAltitude = lastAltitudeM
        host.onEmitAltitude(lastAltitudeM)
    }

    /** Resets hysteresis and clears stale unanchored 3-State ISA state on workout boundaries (`REQ-FIL-063.1`). */
    @Synchronized
    fun onAccumulatorsReset() {
        resetAscentDescentAnchor()
        uncountedCalibrationDeltaM = 0.0
        lastCalibrationWallTimeMs = -1L
        if (ekf.is3StateMode && !ekf.hasReferenceAnchor) {
            firstBaroTimestampMs = -1L
            startupGraceStartTimestampMs = -1L
            if (host.currentAltitudeValue() != null) {
                host.onEmitAltitude(null)
            }
        }
    }

    /** Resets all internal EKF, barometer, grace-clock, calibration, and buffered reference state on teardown. */
    @Synchronized
    fun reset() {
        baroFilter.reset()
        ekf.reset()
        baroBucket.reset()
        lastAltitude = Double.NaN
        ascentDescentAnchorAltitude = Double.NaN
        lastStepTimestampMs = 0L
        standstillStartTimestampMs = 0L
        lastDemUpdateTimestampMs = 0L
        lastGpsUpdateTimestampMs = 0L
        firstBaroTimestampMs = -1L
        startupGraceStartTimestampMs = -1L
        lastBaroEmitTimestampMs = -1L
        lastBaroBucketTimestampMs = -1L
        isExplicitlyCalibrated = false
        uncountedCalibrationDeltaM = 0.0
        lastCalibrationWallTimeMs = -1L
        effectiveRBaro = KinematicAltitudeSlopeEkf.DEFAULT_VAR_BARO
        lastObservedCarriageMode = PhoneCarriageMode.UNKNOWN
        directDemAltitudeM = Double.NaN
        directDemTimestampMs = 0L
        directGpsAltitudeM = Double.NaN
        directGpsTimestampMs = 0L
    }

    fun effectiveRBaroForTest(): Double = effectiveRBaro
    fun resolvedCarriageModeForTest(): PhoneCarriageMode = lastObservedCarriageMode
    fun baroDispersionVarForTest(): Double = baroBucket.dispersionVarM2

    private fun clearBaroBucketState() {
        baroBucket.reset()
        lastBaroEmitTimestampMs = -1L
        lastBaroBucketTimestampMs = -1L
    }

    private fun seedBaroBucket(rawAltM: Double, timestampMs: Long) {
        baroBucket.reset()
        baroBucket.addSample(rawAltM, timestampMs)
        lastBaroEmitTimestampMs = timestampMs
        lastBaroBucketTimestampMs = timestampMs
    }

    private fun flushPendingBaroBucketIfDue(nowMs: Long) {
        if (baroBucket.isBucketEmpty ||
            lastBaroEmitTimestampMs < 0L ||
            nowMs - lastBaroEmitTimestampMs < BARO_AGGREGATION_WINDOW_MS
        ) {
            return
        }
        val flushTimestampMs = lastBaroBucketTimestampMs
        if (nowMs - lastBaroBucketTimestampMs > BarometricBucketDispersion.MULTI_SECOND_WINDOW_MS) {
            clearBaroBucketState()
        } else {
            val flushed = baroBucket.flushBucket(flushTimestampMs, getCurrentSpeed())
            lastBaroEmitTimestampMs = flushTimestampMs
            if (flushed != null) {
                ingestFilteredBaroAltitude(flushed.representativeAltitudeM, flushTimestampMs, flushed.dispersionVarM2)
            }
        }
    }

    private fun syncAdaptiveCarriageParameters(): PhoneCarriageMode {
        val mode = host.resolveCarriageMode()
        val profile = mode.profile
        lastObservedCarriageMode = mode
        effectiveRBaro += CARRIAGE_RBARO_ALPHA * (profile.rBaroM2 - effectiveRBaro)
        if (abs(profile.rBaroM2 - effectiveRBaro) < CARRIAGE_RBARO_SNAP_EPS) {
            effectiveRBaro = profile.rBaroM2
        }
        effectiveRBaro = max(MIN_RBARO_M2, effectiveRBaro)
        baroFilter.setFilterParameters(profile.baroMaxSlewRateMps, profile.baroMedianWindowSize)
        return mode
    }

    private fun isActivelyRecording(): Boolean =
        TrainingApplication.isTracking() && !TrainingApplication.isPaused() && !TrainingApplication.isAutoPaused()

    private fun ingestFilteredBaroAltitude(rawAltM: Double, timestampMs: Long, dispersionVarM2: Double = 0.0) {
        val mode = syncAdaptiveCarriageParameters()
        val speed = getCurrentSpeed()
        val slewSpeed = if (dispersionVarM2 > 0.0) 0.0 else speed
        val slewAlt = baroFilter.filterSlewOnly(rawAltM, timestampMs, slewSpeed)
        val isStandstill = isConfirmedStandstill(mode, speed)
        val varBaro = effectiveRBaro + BarometricBucketDispersion.ekfEffectiveDispersionVarM2(dispersionVarM2)

        ekf.setMode(isEffectiveDem || isEffectiveGps)
        ekf.updateBarometer(slewAlt, varBaro = varBaro, isStandstill = isStandstill, speedMps = speed)
        if (ekf.is3StateMode && !ekf.hasReferenceAnchor) {
            checkReferenceAltitude(timestampMs, maxRefTimestampMs = timestampMs)
        }
        publishAltitudeAndMetrics(speed, timestampMs)
    }

    private fun checkReferenceAltitude(nowMs: Long, maxRefTimestampMs: Long = Long.MAX_VALUE) {
        val demConsumed = tryConsumeDemReference(nowMs, maxRefTimestampMs)
        if (isEffectiveGps && !demConsumed && !shouldDeferGpsForStartupDemGrace(nowMs)) {
            tryConsumeGpsReference(maxRefTimestampMs)
        }
    }

    private fun pickCandidate(
        directAlt: Double,
        directTs: Long,
        legacy: Pair<Double, Long>?
    ): Pair<Double, Long>? {
        val direct = if (directTs > 0L && directAlt.isFinite()) directAlt to directTs else null
        return when {
            direct == null -> legacy
            legacy == null -> direct
            direct.second >= legacy.second -> direct
            else -> legacy
        }
    }

    private fun tryConsumeDemReference(nowMs: Long, maxRefTimestampMs: Long): Boolean {
        if (!isEffectiveDem) return false
        val candidate = pickCandidate(directDemAltitudeM, directDemTimestampMs, host.readLegacyDemSensor())
            ?: return false
        val (demVal, demTs) = candidate
        if (demTs > lastDemUpdateTimestampMs && demTs <= maxRefTimestampMs && demVal.isFinite()) {
            lastDemUpdateTimestampMs = demTs
            applyReferenceUpdate(demVal, KinematicAltitudeSlopeEkf.DEFAULT_VAR_DEM)
            return true
        }
        return demTs > 0L && (nowMs - demTs) in 0L..DEM_STALENESS_THRESHOLD_MS
    }

    private fun tryConsumeGpsReference(maxRefTimestampMs: Long) {
        val candidate = pickCandidate(directGpsAltitudeM, directGpsTimestampMs, host.readLegacyGpsSensor())
            ?: return
        val (gpsVal, gpsTs) = candidate
        if (gpsTs <= lastGpsUpdateTimestampMs || gpsTs > maxRefTimestampMs || !gpsVal.isFinite()) return
        lastGpsUpdateTimestampMs = gpsTs
        applyReferenceUpdate(gpsVal, KinematicAltitudeSlopeEkf.DEFAULT_VAR_GPS)
    }

    private fun shouldDeferGpsForStartupDemGrace(nowMs: Long): Boolean {
        if (!isEffectiveDem || ekf.hasReferenceAnchor || lastDemUpdateTimestampMs > 0L) return false
        if (!isActivelyRecording()) return true
        if (startupGraceStartTimestampMs < 0L) {
            startupGraceStartTimestampMs = if (firstBaroTimestampMs >= 0L) firstBaroTimestampMs else nowMs
        }
        return (nowMs - startupGraceStartTimestampMs) in 0L until STARTUP_REFERENCE_GRACE_MS
    }

    private fun shouldDeferUnanchoredPublication(nowMs: Long): Boolean {
        if (!ekf.is3StateMode || ekf.hasReferenceAnchor) return false
        if (!isActivelyRecording()) return true
        if (firstBaroTimestampMs < 0L) {
            firstBaroTimestampMs = if (startupGraceStartTimestampMs >= 0L) startupGraceStartTimestampMs else nowMs
        }
        if (startupGraceStartTimestampMs < 0L) {
            startupGraceStartTimestampMs = firstBaroTimestampMs
        }
        return (nowMs - firstBaroTimestampMs) in 0L until UNANCHORED_PUBLICATION_GRACE_MS
    }

    private fun resetAscentDescentAnchor() {
        ascentDescentAnchorAltitude = Double.NaN
        lastAltitude = Double.NaN
    }

    private fun applyReferenceUpdate(refAltM: Double, variance: Double) {
        val isStop = isConfirmedStandstill(lastObservedCarriageMode, getCurrentSpeed())
        if (ekf.updateReferenceAltitude(refAltM, variance)) resetAscentDescentAnchor()
        else absorbReferenceAnchorShift(ekf.lastReferenceDatumShiftM, isStop)
    }

    private fun isConfirmedStandstill(mode: PhoneCarriageMode, speedMps: Double): Boolean =
        mode.profile.forceStationaryPinning || (isEffectiveSpeed && speedMps < CONFIRMED_STANDSTILL_SPEED_MPS)

    private fun absorbReferenceAnchorShift(dhRef: Double, isStandstill: Boolean) {
        if (!dhRef.isFinite() || dhRef == 0.0) return
        var remaining = dhRef
        if (remaining * uncountedCalibrationDeltaM < 0.0) {
            val mag = min(abs(remaining), abs(uncountedCalibrationDeltaM))
            if (mag > 0.0) {
                val reverted = if (remaining > 0.0) mag else -mag
                uncountedCalibrationDeltaM += reverted
                if (!ascentDescentAnchorAltitude.isNaN()) ascentDescentAnchorAltitude += reverted
                remaining -= reverted
            }
        }
        val anchor = ascentDescentAnchorAltitude
        if (isStandstill && remaining != 0.0 && !anchor.isNaN()) ascentDescentAnchorAltitude = anchor + remaining
    }

    private fun publishAltitudeAndMetrics(speedMps: Double, nowMs: Long) {
        if (!ekf.isInitialized || shouldDeferUnanchoredPublication(nowMs)) return

        val currentAlt = ekf.altitude
        host.onEmitAltitude(currentAlt)
        updateAscentDescentHysteresis(currentAlt)
        lastAltitude = currentAlt

        val minSpeed = resolveSlopeMinSpeed()
        if (speedMps >= minSpeed) {
            standstillStartTimestampMs = 0L
            host.onEmitSlope(Math.round(ekf.slopePercent).toInt())
        } else {
            if (standstillStartTimestampMs == 0L) standstillStartTimestampMs = nowMs
            val standstillMs = max(0L, nowMs - standstillStartTimestampMs)
            if (standstillMs >= STANDSTILL_SLOPE_CLEAR_DELAY_MS) {
                host.onEmitSlope(0)
            } else if (ekf.standstillDurationSec >= KinematicAltitudeSlopeEkf.STANDSTILL_SLOPE_GRACE_SEC) {
                host.onEmitSlope(Math.round(ekf.slopePercent).toInt())
            }
        }

        val clampedVam = ekf.getVamMph(speedMps).coerceIn(
            SensorType.MIN_VERTICAL_SPEED_MPH,
            SensorType.MAX_VERTICAL_SPEED_MPH
        )
        host.onEmitVerticalSpeed(Math.round(clampedVam).toInt())
    }

    private fun updateAscentDescentHysteresis(currentAlt: Double) {
        if (ascentDescentAnchorAltitude.isNaN()) {
            ascentDescentAnchorAltitude = currentAlt
            return
        }
        val deltaFromAnchor = currentAlt - ascentDescentAnchorAltitude
        if (deltaFromAnchor >= ASCENT_DESCENT_HYSTERESIS_METERS) {
            host.onEmitAscentIncrement(deltaFromAnchor)
            ascentDescentAnchorAltitude = currentAlt
        } else if (deltaFromAnchor <= -ASCENT_DESCENT_HYSTERESIS_METERS) {
            host.onEmitDescentIncrement(-deltaFromAnchor)
            ascentDescentAnchorAltitude = currentAlt
        }
    }

    private fun resolveSlopeMinSpeed(): Double = try {
        SettingsDataStoreJavaHelper.getSlopeMinSpeed(context).toDouble()
    } catch (e: Exception) {
        Log.d(TAG, "Using default min speed: ${e.message}")
        DEFAULT_MIN_SPEED_MPS
    }
}
