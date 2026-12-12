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
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.raw.SmartphoneRawTelemetryRecorder
import com.atrainingtracker.banalservice.odometry.AttFusedTimestampNormalizer
import com.atrainingtracker.banalservice.odometry.CarriageFilterProfile
import com.atrainingtracker.banalservice.odometry.KinematicDistanceIntegrator
import com.atrainingtracker.banalservice.odometry.KinematicSportTypeDiscriminator
import com.atrainingtracker.banalservice.odometry.MultisportTransitionBridge
import com.atrainingtracker.banalservice.odometry.MultisportTransitionDetector
import com.atrainingtracker.banalservice.odometry.PhoneCarriageClassifier
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.banalservice.odometry.SportContextHint
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * Cohesive coordinator owning [PhoneCarriageClassifier], [KinematicSportTypeDiscriminator],
 * [MultisportTransitionDetector], zero-allocation 512-slot circular yaw-rate averaging and
 * non-destructive GNSS-epoch-latched exact interval integration (`REQ-FIL-028`, `REQ-FIL-064.1`,
 * `REQ-FIL-069`), 250-ms throttled carriage classification, and smooth noise/window adaptation.
 */
@Suppress("MagicNumber", "TooGenericExceptionCaught")
class AttFusedCarriageCoordinator(
    private val context: Context,
    private val timestampNormalizer: AttFusedTimestampNormalizer,
    private val currentTimeMillisProvider: () -> Long,
    private val host: AttFusedHorizontalController.HorizontalHost
) {
    companion object {
        private const val YAW_RATE_RING_CAPACITY = 512
        private const val YAW_RATE_RING_MASK = YAW_RATE_RING_CAPACITY - 1
        private const val YAW_RATE_WINDOW_SEC = 1.0
        private const val EXACT_INTERVAL_WINDOW_THRESHOLD_SEC = 1.05
        private const val MIN_LATCH_DURATION_SEC = 0.05
        private const val MIN_LATCH_ADVANCE_MS = 50L
        private const val GNSS_OUTAGE_FALLBACK_MS = 1_500L
        private const val OUTAGE_EMIT_INTERVAL_MS = 1_000L
        private const val CARRIAGE_CLASSIFY_INTERVAL_MS = 250L
        private const val MODE_SENSOR_EMISSION_INTERVAL_MS = 1_000L
        private const val MODE_ADAPTATION_TAU_SEC = 0.75
        private const val GLANCE_YAW_THRESHOLD_RADPS = 0.35
        private const val GLANCE_NOISE_SCALE_FLOOR = 40.0
    }

    val carriageClassifier = PhoneCarriageClassifier()
    val sportDiscriminator = KinematicSportTypeDiscriminator()
    val multisportDetector = MultisportTransitionDetector()

    @Volatile
    var currentCarriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN
        private set

    @Volatile
    private var lastPublishedInferredSport: BSportType = BSportType.UNKNOWN

    @Volatile
    private var lastObservedSportHint: SportContextHint = SportContextHint.UNKNOWN

    @Volatile
    private var lastFootstrikePollMs: Long = Long.MIN_VALUE

    @Volatile
    private var cachedFootstrikeActive: Boolean = false

    private val yawRateLock = Any()
    private val ringYawRates = DoubleArray(YAW_RATE_RING_CAPACITY)
    private val ringDts = DoubleArray(YAW_RATE_RING_CAPACITY)
    private var ringHead: Int = 0
    private var ringSize: Int = 0
    private var yawRateWindowDurationSec: Double = 0.0
    private var intervalYawRad: Double = 0.0
    private var intervalDurationSec: Double = 0.0
    private var hasGnssLatch: Boolean = false
    private var lastGyroTimestampMs: Long = Long.MIN_VALUE
    private var lastLatchTimestampMs: Long = Long.MIN_VALUE
    private var lastOutageEmitTimestampMs: Long = Long.MIN_VALUE
    private var effectiveGyroNoiseScale: Double = 1.0
    private var effectiveYawWindowSec: Double = YAW_RATE_WINDOW_SEC
    private var lastStableYawRateRadPerSec: Double = 0.0
    private var cachedCarriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN
    private var lastEmittedCarriageMode: PhoneCarriageMode = PhoneCarriageMode.UNKNOWN
    private var cachedTargetYawWindowSec: Double = YAW_RATE_WINDOW_SEC
    private var lastClassifyTimestampMs: Long = Long.MIN_VALUE
    private var lastModeEmissionTimestampMs: Long = Long.MIN_VALUE
    private var lastAdaptationTimestampMs: Long = Long.MIN_VALUE
    private var lastMultisportTickMs: Long = Long.MIN_VALUE
    private var classifyEvaluationCount: Int = 0
    private var modeEmissionCount: Int = 0

    fun refreshSportSpeedPriorsAsync() {
        SportSpeedPriorsLoader.loadAsyncInto(
            context, carriageClassifier, sportDiscriminator, multisportDetector
        ) { host.isShuttingDown }
    }

    fun prepareYawForEkf(
        worldYawRate: Double,
        mode: PhoneCarriageMode,
        timestampMs: Long
    ): Triple<Double, Double, Boolean> {
        val isGlanceSpike = mode.profile.enableGlanceGating &&
            carriageClassifier.isGlanceActive(timestampMs) &&
            abs(worldYawRate) > GLANCE_YAW_THRESHOLD_RADPS
        return synchronized(yawRateLock) {
            val baseScale = effectiveGyroNoiseScale
            if (isGlanceSpike) {
                Triple(lastStableYawRateRadPerSec * 0.5, max(baseScale, GLANCE_NOISE_SCALE_FLOOR), true)
            } else {
                lastStableYawRateRadPerSec = worldYawRate
                Triple(worldYawRate, baseScale, false)
            }
        }
    }

    /** Records a non-glance yaw step into the 512-slot ring & interval integrator (`REQ-FIL-069.1`/`.2`). */
    fun recordWorldYawRate(worldYawRate: Double, dtSec: Double, timestampMs: Long = Long.MIN_VALUE) {
        if (!worldYawRate.isFinite() || !dtSec.isFinite() || dtSec <= 0.0) return
        val emitValue: Double? = synchronized(yawRateLock) {
            if (timestampMs != Long.MIN_VALUE) {
                lastGyroTimestampMs = if (lastGyroTimestampMs == Long.MIN_VALUE) timestampMs
                else max(lastGyroTimestampMs, timestampMs)
            }
            pushRingSampleLocked(worldYawRate, dtSec)
            intervalYawRad += worldYawRate * dtSec
            intervalDurationSec += dtSec
            resolveGyroStepEmissionLocked(timestampMs)
        }
        if (emitValue != null) host.onEmitYawRate(emitValue)
    }

    /** Latches non-destructive world yaw rate aligned to a 1-Hz GNSS epoch (`REQ-FIL-069.2`). */
    fun latchWorldYawRateForLocationEpoch(timestampMs: Long) {
        val emitValue: Double? = synchronized(yawRateLock) {
            var latchMonoMs = if (lastGyroTimestampMs != Long.MIN_VALUE) {
                max(timestampMs, lastGyroTimestampMs)
            } else timestampMs
            if (lastLatchTimestampMs != Long.MIN_VALUE && latchMonoMs < lastLatchTimestampMs) {
                latchMonoMs = lastLatchTimestampMs
            }
            when {
                !hasGnssLatch -> {
                    hasGnssLatch = true
                    advanceLatchClocksLocked(latchMonoMs, resetInterval = true)
                    computeRingMeanLocked()
                }
                intervalDurationSec >= MIN_LATCH_DURATION_SEC -> {
                    val selected = selectLatchedRateLocked()
                    advanceLatchClocksLocked(latchMonoMs, resetInterval = true)
                    selected
                }
                else -> {
                    if (latchMonoMs - lastLatchTimestampMs >= MIN_LATCH_ADVANCE_MS) {
                        advanceLatchClocksLocked(latchMonoMs, resetInterval = false)
                    }
                    null
                }
            }
        }
        if (emitValue != null) host.onEmitYawRate(emitValue)
    }

    fun updateCarriageClassification(timestampMs: Long, forceClassify: Boolean = false): PhoneCarriageMode {
        val shouldClassify = synchronized(yawRateLock) {
            forceClassify || lastClassifyTimestampMs == Long.MIN_VALUE ||
                (timestampMs > lastClassifyTimestampMs &&
                    (timestampMs - lastClassifyTimestampMs) >= CARRIAGE_CLASSIFY_INTERVAL_MS)
        }
        val (mode, targetYawWindowSec) = if (shouldClassify) {
            performClassificationStep(timestampMs)
        } else {
            synchronized(yawRateLock) { cachedCarriageMode to cachedTargetYawWindowSec }
        }
        adaptNoiseAndWindow(timestampMs, mode.profile, targetYawWindowSec)
        return mode
    }

    fun publishInferredSportTelemetry(inferredSport: BSportType, timestampMs: Long) {
        val summary = sportDiscriminator.getMovingSpeedSummary()
        try {
            val service = context as? BANALService
            if (service != null) service.setInferredSportTelemetry(inferredSport, summary)
            else BANALService.updateActiveInferredSportTelemetry(inferredSport, summary)
        } catch (_: Throwable) {
            // Minimal test contexts may omit BANALService telemetry bridge.
        }
        if (inferredSport != lastPublishedInferredSport) {
            lastPublishedInferredSport = inferredSport
            host.onSportHintChanged(timestampMs)
        }
    }

    fun updateObservedSportHint(hint: SportContextHint) { lastObservedSportHint = hint }

    /**
     * Checks fresh non-sticky locomotion corroboration (hardware step rate or `<= 4 Hz` throttled
     * accelerometer running footstrikes; excludes sticky IMU cadence) strictly outside locks
     * (`REQ-FIL-081.2`, `ATT-10463`).
     */
    internal fun hasActiveLocomotionCorroboration(
        mode: PhoneCarriageMode,
        timestampMs: Long,
        forceFresh: Boolean = false
    ): Boolean = when {
        mode.profile.forceStationaryPinning -> false
        carriageClassifier.currentStepFrequencyHz(timestampMs) != null -> true
        else -> pollRunFootstrikeThrottled(timestampMs, forceFresh)
    }

    private fun pollRunFootstrikeThrottled(timestampMs: Long, forceFresh: Boolean): Boolean {
        val lastPoll = lastFootstrikePollMs
        val pollInterval = KinematicDistanceIntegrator.OUTAGE_LOCOMOTION_POLL_INTERVAL_MS
        val stale = lastPoll == Long.MIN_VALUE || timestampMs < lastPoll || (timestampMs - lastPoll) >= pollInterval
        if (forceFresh || stale) {
            cachedFootstrikeActive = carriageClassifier.hasActiveRunFootstrike(timestampMs)
            lastFootstrikePollMs = timestampMs
        }
        return cachedFootstrikeActive
    }

    internal fun clearLocomotionCorroborationCache() {
        lastFootstrikePollMs = Long.MIN_VALUE
        cachedFootstrikeActive = false
    }

    fun reset() {
        synchronized(yawRateLock) {
            ringHead = 0
            ringSize = 0
            yawRateWindowDurationSec = 0.0
            hasGnssLatch = false
            lastGyroTimestampMs = Long.MIN_VALUE
            advanceLatchClocksLocked(Long.MIN_VALUE, resetInterval = true)
            effectiveGyroNoiseScale = 1.0
            effectiveYawWindowSec = YAW_RATE_WINDOW_SEC
            lastStableYawRateRadPerSec = 0.0
            cachedCarriageMode = PhoneCarriageMode.UNKNOWN
            currentCarriageMode = PhoneCarriageMode.UNKNOWN
            lastEmittedCarriageMode = PhoneCarriageMode.UNKNOWN
            cachedTargetYawWindowSec = YAW_RATE_WINDOW_SEC
            lastClassifyTimestampMs = Long.MIN_VALUE
            lastModeEmissionTimestampMs = Long.MIN_VALUE
            lastAdaptationTimestampMs = Long.MIN_VALUE
            lastMultisportTickMs = Long.MIN_VALUE
        }
        carriageClassifier.reset()
        sportDiscriminator.reset()
        multisportDetector.reset()
        lastPublishedInferredSport = BSportType.UNKNOWN
        lastObservedSportHint = SportContextHint.UNKNOWN
        clearLocomotionCorroborationCache()
        clearBanalInferredTelemetry()
        host.onEmitCarriageMode(PhoneCarriageMode.UNKNOWN.code)
    }

    fun classifyEvaluationCountForTest(): Int = synchronized(yawRateLock) { classifyEvaluationCount }
    fun modeEmissionCountForTest(): Int = synchronized(yawRateLock) { modeEmissionCount }
    fun yawRateWindowSizeForTest(): Int = synchronized(yawRateLock) { ringSize }
    fun effectiveGyroNoiseScaleForTest(): Double = synchronized(yawRateLock) { effectiveGyroNoiseScale }
    fun effectiveYawWindowSecForTest(): Double = synchronized(yawRateLock) { effectiveYawWindowSec }

    private fun advanceLatchClocksLocked(latchMonoMs: Long, resetInterval: Boolean) {
        lastLatchTimestampMs = latchMonoMs
        lastOutageEmitTimestampMs = latchMonoMs
        if (resetInterval) {
            intervalYawRad = 0.0
            intervalDurationSec = 0.0
        }
    }

    private fun pushRingSampleLocked(worldYawRate: Double, dtSec: Double) {
        if (ringSize == YAW_RATE_RING_CAPACITY) evictRingHeadLocked()
        val tail = (ringHead + ringSize) and YAW_RATE_RING_MASK
        ringYawRates[tail] = worldYawRate
        ringDts[tail] = dtSec
        ringSize++
        yawRateWindowDurationSec += dtSec
        val targetWindowSec = effectiveYawWindowSec.coerceAtLeast(YAW_RATE_WINDOW_SEC)
        while (ringSize > 1 && yawRateWindowDurationSec > targetWindowSec) evictRingHeadLocked()
    }

    private fun evictRingHeadLocked() {
        yawRateWindowDurationSec = max(0.0, yawRateWindowDurationSec - ringDts[ringHead])
        ringHead = (ringHead + 1) and YAW_RATE_RING_MASK
        ringSize--
    }

    private fun computeRingMeanLocked(): Double? {
        var weightedSum = 0.0
        var dtSum = 0.0
        for (i in 0 until ringSize) {
            val idx = (ringHead + i) and YAW_RATE_RING_MASK
            val dt = ringDts[idx]
            weightedSum += ringYawRates[idx] * dt
            dtSum += dt
        }
        return if (ringSize > 0 && dtSum > 0.0) (weightedSum / dtSum).takeIf { it.isFinite() } else null
    }

    private fun selectLatchedRateLocked(): Double? = when {
        effectiveYawWindowSec > EXACT_INTERVAL_WINDOW_THRESHOLD_SEC -> computeRingMeanLocked()
        intervalDurationSec > 0.0 -> (intervalYawRad / intervalDurationSec).takeIf { it.isFinite() }
        else -> null
    }

    private fun resolveGyroStepEmissionLocked(timestampMs: Long): Double? = when {
        !hasGnssLatch -> computeRingMeanLocked()
        isOutageBucketDueLocked(timestampMs) -> {
            val rate = selectLatchedRateLocked()
            intervalYawRad = 0.0
            intervalDurationSec = 0.0
            lastOutageEmitTimestampMs = timestampMs
            rate
        }
        else -> null
    }

    private fun isOutageBucketDueLocked(timestampMs: Long): Boolean {
        val canEmitOutage = timestampMs != Long.MIN_VALUE &&
            lastLatchTimestampMs != Long.MIN_VALUE &&
            (timestampMs - lastLatchTimestampMs) >= GNSS_OUTAGE_FALLBACK_MS
        val intervalReady = lastOutageEmitTimestampMs == Long.MIN_VALUE ||
            (timestampMs - lastOutageEmitTimestampMs) >= OUTAGE_EMIT_INTERVAL_MS
        return canEmitOutage && intervalReady && intervalDurationSec >= MIN_LATCH_DURATION_SEC
    }

    private fun performClassificationStep(timestampMs: Long): Pair<PhoneCarriageMode, Double> {
        carriageClassifier.setSportContext(host.resolveCarriageSportContextHint())
        val mode = carriageClassifier.classify(timestampMs)
        val inferredSport = sportDiscriminator.onCarriageMode(mode, timestampMs)
        publishInferredSportTelemetry(inferredSport, timestampMs)
        evaluateMultisportTransitionIfDue(mode, inferredSport, timestampMs)
        val hint = host.resolveSportContextHint()
        val targetYaw = resolveTargetYawWindow(mode, timestampMs)

        var modeChanged = false
        val shouldEmitSensor = synchronized(yawRateLock) {
            modeChanged = mode != cachedCarriageMode
            cachedCarriageMode = mode
            currentCarriageMode = mode
            if (modeChanged) SmartphoneRawTelemetryRecorder.updateCarriageMode(mode.code, currentTimeMillisProvider())
            cachedTargetYawWindowSec = targetYaw
            lastClassifyTimestampMs = if (lastClassifyTimestampMs == Long.MIN_VALUE) {
                timestampMs
            } else {
                max(lastClassifyTimestampMs, timestampMs)
            }
            classifyEvaluationCount++
            val isNew = mode != lastEmittedCarriageMode || lastModeEmissionTimestampMs == Long.MIN_VALUE
            val due = lastModeEmissionTimestampMs != Long.MIN_VALUE &&
                timestampMs > lastModeEmissionTimestampMs &&
                (timestampMs - lastModeEmissionTimestampMs) >= MODE_SENSOR_EMISSION_INTERVAL_MS
            val emit = isNew || due
            if (emit) {
                lastEmittedCarriageMode = mode
                lastModeEmissionTimestampMs = if (lastModeEmissionTimestampMs == Long.MIN_VALUE) {
                    timestampMs
                } else {
                    max(lastModeEmissionTimestampMs, timestampMs)
                }
                modeEmissionCount++
            }
            emit
        }
        if (shouldEmitSensor) host.onEmitCarriageMode(mode.code)
        if (hint != lastObservedSportHint) {
            lastObservedSportHint = hint
            host.onSportHintChanged(timestampMs)
        } else if (modeChanged) {
            host.onCarriageModeChanged(mode, hint, timestampMs)
        }
        return mode to targetYaw
    }

    private fun resolveTargetYawWindow(mode: PhoneCarriageMode, timestampMs: Long): Double {
        if (mode != PhoneCarriageMode.RUN_BICEP_ARM) return mode.profile.yawWindowSec
        val fStep = carriageClassifier.currentStepFrequencyHz(timestampMs)
        return if (fStep != null && fStep > 1.5) (2.0 / fStep).coerceIn(1.0, 2.0) else mode.profile.yawWindowSec
    }

    private fun adaptNoiseAndWindow(timestampMs: Long, profile: CarriageFilterProfile, targetYaw: Double) {
        synchronized(yawRateLock) {
            val dtSec = when {
                lastAdaptationTimestampMs == Long.MIN_VALUE -> {
                    lastAdaptationTimestampMs = timestampMs
                    0.0
                }
                timestampMs <= lastAdaptationTimestampMs -> 0.0
                else -> {
                    val delta = (timestampMs - lastAdaptationTimestampMs) / 1000.0
                    lastAdaptationTimestampMs = timestampMs
                    delta.coerceIn(0.0, 5.0)
                }
            }
            if (dtSec > 0.0) {
                val alpha = 1.0 - exp(-dtSec / MODE_ADAPTATION_TAU_SEC)
                effectiveGyroNoiseScale += alpha * (profile.gyroNoiseScale - effectiveGyroNoiseScale)
                if (abs(profile.gyroNoiseScale - effectiveGyroNoiseScale) < 1e-4) {
                    effectiveGyroNoiseScale = profile.gyroNoiseScale
                }
                effectiveYawWindowSec += alpha * (targetYaw - effectiveYawWindowSec)
                if (abs(targetYaw - effectiveYawWindowSec) < 1e-4) effectiveYawWindowSec = targetYaw
            }
        }
    }

    private fun evaluateMultisportTransitionIfDue(mode: PhoneCarriageMode, sport: BSportType, timestampMs: Long) {
        val shouldTick = synchronized(yawRateLock) {
            val due = lastMultisportTickMs == Long.MIN_VALUE ||
                (timestampMs > lastMultisportTickMs &&
                    (timestampMs - lastMultisportTickMs) >= MODE_SENSOR_EMISSION_INTERVAL_MS)
            if (due) lastMultisportTickMs = timestampMs
            due
        }
        if (!shouldTick) return
        val event = MultisportTransitionBridge.evaluateAndDispatch(
            context, multisportDetector, mode, sport,
            timestampNormalizer.toWallClockEpochMs(timestampMs),
            carriageClassifier.hasActiveRunFootstrike(timestampMs)
        )
        if (event != null) host.onSportHintChanged(timestampMs)
    }

    private fun clearBanalInferredTelemetry() {
        try {
            val service = context as? BANALService
            if (service != null) service.clearInferredSportTelemetry()
            else {
                BANALService.updateActiveInferredSportTelemetry(BSportType.UNKNOWN, null)
                BANALService.updateActiveResolvedBSportType(BSportType.UNKNOWN)
            }
        } catch (_: Throwable) {
            // Minimal test contexts may omit BANALService telemetry bridge.
        }
    }
}
