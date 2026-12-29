/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.atrainingtracker.trainingtracker.tracker.autopause

import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults

/**
 * State enum for the Auto-Pause Engine (REQ-TRK-018 / ATT-45).
 */
enum class AutoPauseState {
    TRACKING,
    PAUSE_DEBOUNCE_PENDING,
    AUTO_PAUSED,
    RESUME_DEBOUNCE_PENDING,
    MANUAL_PAUSED,
    SENSOR_LOST;

    /**
     * Returns `true` for paused states ([AUTO_PAUSED], [RESUME_DEBOUNCE_PENDING], [MANUAL_PAUSED])
     * and `false` for active/non-paused tracking sub-states ([TRACKING], [PAUSE_DEBOUNCE_PENDING],
     * [SENSOR_LOST]) (`REQ-STB-034.2`, `REQ-TRK-111.2`).
     */
    fun isPaused(): Boolean =
        this == AUTO_PAUSED || this == RESUME_DEBOUNCE_PENDING || this == MANUAL_PAUSED
}

/**
 * Config value object representing active auto-pause settings.
 */
data class AutoPauseConfig(
    val bikeEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_ENABLED,
    val runEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_ENABLED,
    val otherEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_ENABLED,
    val startInAutoPauseEnabled: Boolean = TuningPreferencesDefaults.DEFAULT_START_IN_AUTO_PAUSE_ENABLED,
    val bikeSpeedThreshold: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_SPEED_THRESHOLD_METRIC,
    val bikeDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_DEBOUNCE_SEC,
    val bikeResumeDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_BIKE_RESUME_DEBOUNCE_SEC,
    val runSpeedThreshold: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_SPEED_THRESHOLD_METRIC,
    val runDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_DEBOUNCE_SEC,
    val runResumeDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_RUN_RESUME_DEBOUNCE_SEC,
    val otherSpeedThreshold: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_SPEED_THRESHOLD_METRIC,
    val otherDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_DEBOUNCE_SEC,
    val otherResumeDebounceSec: Int = TuningPreferencesDefaults.DEFAULT_AUTO_PAUSE_OTHER_RESUME_DEBOUNCE_SEC,
    val isMetric: Boolean = true,
    // Deprecated backward-compatibility bridges
    @Deprecated(message = "Use sport-specific speed thresholds", replaceWith = ReplaceWith("bikeSpeedThreshold"))
    val speedThresholdKmh: Float? = null,
    @Deprecated(message = "Use sport-specific debounces", replaceWith = ReplaceWith("bikeDebounceSec"))
    val debounceSec: Int? = null,
    val resumeDebounceSec: Int? = null
) {
    fun isEnabledForSport(sportType: BSportType): Boolean {
        return when (sportType) {
            BSportType.BIKE -> bikeEnabled
            BSportType.RUN -> runEnabled
            else -> otherEnabled
        }
    }

    fun getSpeedThresholdForSport(sportType: BSportType): Double {
        if (speedThresholdKmh != null) return speedThresholdKmh.toDouble()
        return when (sportType) {
            BSportType.BIKE -> bikeSpeedThreshold.toDouble()
            BSportType.RUN -> runSpeedThreshold.toDouble()
            else -> otherSpeedThreshold.toDouble()
        }
    }

    fun getDebounceSecForSport(sportType: BSportType): Int {
        if (debounceSec != null) return debounceSec
        return when (sportType) {
            BSportType.BIKE -> bikeDebounceSec
            BSportType.RUN -> runDebounceSec
            else -> otherDebounceSec
        }
    }

    fun getResumeDebounceSecForSport(sportType: BSportType): Int {
        if (resumeDebounceSec != null) return resumeDebounceSec
        return when (sportType) {
            BSportType.BIKE -> bikeResumeDebounceSec
            BSportType.RUN -> runResumeDebounceSec
            else -> otherResumeDebounceSec
        }
    }
}

/**
 * Sound cues emitted by Auto-Pause events.
 */
enum class SoundCue {
    NONE,
    AUTO_PAUSE,
    AUTO_RESUME
}

/**
 * Result of evaluating a 1Hz telemetry tick in the AutoPauseManager.
 */
data class AutoPauseTransition(
    val previousState: AutoPauseState,
    val newState: AutoPauseState,
    val triggerPause: Boolean = false,
    val triggerResume: Boolean = false,
    val soundCue: SoundCue = SoundCue.NONE,
    val auditLogEvent: String? = null,
    val confirmedPauseDebounceTicks: Int = 0,
    val confirmedResumeDebounceTicks: Int = 0
)

/**
 * Audio notifier interface for tone playback, injectable for isolated unit tests.
 */
interface AutoPauseAudioNotifier {
    fun playTone(soundCue: SoundCue)
    fun release() {}
}

/**
 * Default Android ToneGenerator audio notifier.
 * Lazily reuses a single [ToneGenerator] instance across tones and releases it idempotently (REQ-TRK-028.4 / Rule 36).
 */
class DefaultAutoPauseAudioNotifier(
    private val toneGeneratorProvider: (() -> ToneGenerator?)? = null
) : AutoPauseAudioNotifier {
    private var toneGenerator: ToneGenerator? = null

    @Synchronized
    private fun getOrCreateToneGenerator(): ToneGenerator? {
        if (toneGenerator == null) {
            toneGenerator = toneGeneratorProvider?.invoke()
                ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
        }
        return toneGenerator
    }

    @Synchronized
    override fun playTone(soundCue: SoundCue) {
        try {
            when (soundCue) {
                SoundCue.AUTO_PAUSE -> {
                    getOrCreateToneGenerator()?.startTone(ToneGenerator.TONE_PROP_BEEP2, 200)
                }
                SoundCue.AUTO_RESUME -> {
                    getOrCreateToneGenerator()?.startTone(ToneGenerator.TONE_PROP_ACK, 200)
                }
                SoundCue.NONE -> {}
            }
        } catch (t: Throwable) {
            Log.w("AutoPauseManager", "Audio tone error: ${t.message}")
        }
    }

    /**
     * Releases the underlying native [ToneGenerator] resource idempotently.
     */
    @Synchronized
    override fun release() {
        try {
            toneGenerator?.release()
        } catch (t: Throwable) {
            Log.w("AutoPauseManager", "ToneGenerator release error: ${t.message}")
        } finally {
            toneGenerator = null
        }
    }
}

/**
 * Domain engine managing sport-specific auto-pause transitions, anti-chatter hysteresis,
 * debounce filtering, registered-source standstill vs. sensor-lost detection, and mutex precedence
 * (REQ-TRK-018 / REQ-TRK-028 / ATT-45 / ATT-3984).
 */
class AutoPauseManager(
    private val audioNotifier: AutoPauseAudioNotifier = DefaultAutoPauseAudioNotifier()
) {
    companion object {
        const val STALE_PACKET_TIMEOUT_MS = 5000L
        const val HYSTERESIS_OFFSET_USER_UNIT = 0.5
        const val HYSTERESIS_OFFSET_KMH = 0.5f
        const val RESUME_HARD_CEILING_KMH = 6.0f
        const val RESUME_HARD_CEILING_MPH = 6.0f
        const val SENSOR_LOST_RECOVERY_TICKS = 2

        @JvmStatic
        fun calculateResumeSpeedThresholdKmh(pauseThresholdKmh: Float): Float {
            return (pauseThresholdKmh + HYSTERESIS_OFFSET_KMH).coerceAtMost(RESUME_HARD_CEILING_KMH)
        }

        /**
         * Calculates the resume speed threshold in active user units with anti-chatter hysteresis deadband (+0.5).
         * Parameterized physical ceiling (6.0 km/h Metric, 6.0 mph Imperial) prevents boundary inversion
         * where resume speed could otherwise fall below pause speed under Imperial units.
         */
        @JvmStatic
        fun calculateResumeSpeedThresholdUserUnit(pauseThreshold: Double, isMetric: Boolean): Double {
            val ceiling = if (isMetric) RESUME_HARD_CEILING_KMH.toDouble() else RESUME_HARD_CEILING_MPH.toDouble()
            return (pauseThreshold + HYSTERESIS_OFFSET_USER_UNIT).coerceAtMost(ceiling)
        }

        @JvmStatic
        fun isSpeedFiniteAndValid(speedMps: Double?): Boolean {
            return speedMps != null && !speedMps.isNaN() && !speedMps.isInfinite() && speedMps >= 0.0
        }

        /**
         * Evaluates whether a workout should start directly in [AutoPauseState.AUTO_PAUSED]
         * (REQ-TRK-044, ATT-4840, ATT-4925).
         *
         * Returns true if and only if [hasSpeedSource] is true, [AutoPauseConfig.startInAutoPauseEnabled] is true,
         * auto-pause is enabled for [sportType], and [currentSpeedMps] is below the sport's
         * configured pause speed threshold (or null/invalid/0.0 m/s stationary while speed source is registered).
         * When [hasSpeedSource] is false (e.g. indoor workout without speed sensors), returns false immediately.
         */
        @JvmStatic
        @JvmOverloads
        fun shouldStartInAutoPause(
            config: AutoPauseConfig,
            sportType: BSportType,
            currentSpeedMps: Double?,
            hasSpeedSource: Boolean = false
        ): Boolean {
            if (!hasSpeedSource) return false
            if (!config.startInAutoPauseEnabled) return false
            if (!config.isEnabledForSport(sportType)) return false
            val threshold = config.getSpeedThresholdForSport(sportType)
            val unit = if (config.isMetric) MyUnits.METRIC else MyUnits.IMPERIAL
            val thresholdMps = MyHelper.UserUnit2mps(threshold, unit)
            val speed = if (isSpeedFiniteAndValid(currentSpeedMps)) currentSpeedMps!! else 0.0
            return speed < thresholdMps
        }
    }

    @Volatile
    var currentState: AutoPauseState = AutoPauseState.TRACKING
        private set

    @Volatile
    var debounceCounter: Int = 0
        private set

    @Volatile
    var resumeDebounceCounter: Int = 0
        private set

    @Volatile
    var sensorLostRecoveryTicks: Int = 0
        private set

    @Volatile
    var lastValidSpeedPacketTimestampMs: Long = 0L
        private set

    @Volatile
    var lastValidSpeedMps: Double? = null
        private set

    @Synchronized
    fun resetDebounceCounter() {
        debounceCounter = 0
        resumeDebounceCounter = 0
    }

    @Synchronized
    fun reset() {
        currentState = AutoPauseState.TRACKING
        debounceCounter = 0
        resumeDebounceCounter = 0
        sensorLostRecoveryTicks = 0
        lastValidSpeedPacketTimestampMs = 0L
        lastValidSpeedMps = null
    }

    @Synchronized
    fun setState(state: AutoPauseState) {
        currentState = state
        if (state == AutoPauseState.TRACKING || state == AutoPauseState.AUTO_PAUSED || state == AutoPauseState.MANUAL_PAUSED) {
            debounceCounter = 0
            resumeDebounceCounter = 0
            sensorLostRecoveryTicks = 0
        }
        if (state == AutoPauseState.TRACKING || state == AutoPauseState.MANUAL_PAUSED) {
            lastValidSpeedMps = null
        }
    }

    @Synchronized
    fun isAutoPaused(): Boolean =
        currentState == AutoPauseState.AUTO_PAUSED || currentState == AutoPauseState.RESUME_DEBOUNCE_PENDING

    /**
     * Synchronizes engine state when the user explicitly resumes from an auto-paused session
     * via the UI or notification while [manualPauseLocked] is false (REQ-TRK-028.3 / REQ-TRK-037.4).
     * If manual pause lock is active, this method is a safe no-op.
     */
    @JvmOverloads
    @Synchronized
    fun onManualResume(manualPauseLocked: Boolean = false) {
        if (manualPauseLocked || currentState == AutoPauseState.MANUAL_PAUSED) {
            return
        }
        debounceCounter = 0
        resumeDebounceCounter = 0
        sensorLostRecoveryTicks = 0
        if (currentState == AutoPauseState.AUTO_PAUSED ||
            currentState == AutoPauseState.RESUME_DEBOUNCE_PENDING ||
            currentState == AutoPauseState.PAUSE_DEBOUNCE_PENDING
        ) {
            currentState = AutoPauseState.TRACKING
        }
    }

    /**
     * Releases native audio resources held by [audioNotifier] (REQ-TRK-028.4).
     */
    fun release() {
        audioNotifier.release()
    }

    /**
     * Evaluates a 1Hz telemetry tick.
     *
     * @param currentSpeedMps Raw horizontal speed in m/s (or null if absent)
     * @param packetTimestampMs Timestamp of the speed packet (in System.currentTimeMillis)
     * @param currentTimestampMs Current wall-clock time in ms
     * @param sportType Active sport profile
     * @param config Active auto-pause settings
     * @param manualPauseLocked Whether user has explicitly manually paused
     * @param hasSpeedSource Whether a speed sensor/provider is currently registered in MySensorManager (REQ-TRK-028.2)
     * @return AutoPauseTransition containing resulting state and required actions
     */
    @JvmOverloads
    fun evaluateTick(
        currentSpeedMps: Double?,
        packetTimestampMs: Long,
        currentTimestampMs: Long,
        sportType: BSportType,
        config: AutoPauseConfig,
        manualPauseLocked: Boolean,
        hasSpeedSource: Boolean = (isSpeedFiniteAndValid(currentSpeedMps) || packetTimestampMs > 0L)
    ): AutoPauseTransition {
        val transition = evaluateTickLocked(
            currentSpeedMps = currentSpeedMps,
            packetTimestampMs = packetTimestampMs,
            currentTimestampMs = currentTimestampMs,
            sportType = sportType,
            config = config,
            manualPauseLocked = manualPauseLocked,
            hasSpeedSource = hasSpeedSource
        )
        // REQ-STB-034.3: Dispatch ToneGenerator Binder IPC strictly outside AutoPauseManager monitor.
        if (transition.soundCue != SoundCue.NONE) {
            audioNotifier.playTone(transition.soundCue)
        }
        return transition
    }

    @Synchronized
    private fun evaluateTickLocked(
        currentSpeedMps: Double?,
        packetTimestampMs: Long,
        currentTimestampMs: Long,
        sportType: BSportType,
        config: AutoPauseConfig,
        manualPauseLocked: Boolean,
        hasSpeedSource: Boolean
    ): AutoPauseTransition {
        val prevState = currentState
        val earlyOverride = evaluateManualOrDisabledLocked(prevState, sportType, config, manualPauseLocked)
        if (earlyOverride != null) {
            return earlyOverride
        }

        val isSpeedCorrupt = currentSpeedMps != null && !isSpeedFiniteAndValid(currentSpeedMps)
        val isPacketStale = packetTimestampMs <= 0L ||
            (currentTimestampMs - packetTimestampMs) > STALE_PACKET_TIMEOUT_MS
        val hasFreshValidReading = !isSpeedCorrupt && !isPacketStale && currentSpeedMps != null

        return when {
            isSpeedCorrupt || !hasSpeedSource ->
                evaluateCorruptOrNoSourceLocked(prevState, hasSpeedSource)
            else -> evaluateHealthySourceLocked(
                prevState = prevState,
                currentSpeedMps = currentSpeedMps,
                packetTimestampMs = packetTimestampMs,
                hasFreshValidReading = hasFreshValidReading,
                sportType = sportType,
                config = config
            )
        }
    }

    private fun evaluateManualOrDisabledLocked(
        prevState: AutoPauseState,
        sportType: BSportType,
        config: AutoPauseConfig,
        manualPauseLocked: Boolean
    ): AutoPauseTransition? {
        var result: AutoPauseTransition? = null
        if (manualPauseLocked) {
            currentState = AutoPauseState.MANUAL_PAUSED
            resetCountersAndSpeedLocked()
            val auditEvent = if (prevState != AutoPauseState.MANUAL_PAUSED) {
                "TRANSITION_MANUAL_PAUSED"
            } else {
                null
            }
            result = AutoPauseTransition(
                previousState = prevState,
                newState = AutoPauseState.MANUAL_PAUSED,
                auditLogEvent = auditEvent
            )
        } else {
            if (currentState == AutoPauseState.MANUAL_PAUSED) {
                currentState = AutoPauseState.TRACKING
                resetCountersAndSpeedLocked()
            }
            if (!config.isEnabledForSport(sportType)) {
                result = evaluateDisabledSportLocked(prevState)
            }
        }
        return result
    }

    private fun evaluateDisabledSportLocked(prevState: AutoPauseState): AutoPauseTransition {
        val wasAutoPausedLike = currentState == AutoPauseState.AUTO_PAUSED ||
            currentState == AutoPauseState.RESUME_DEBOUNCE_PENDING
        val wasPausedOrPending = wasAutoPausedLike ||
            currentState == AutoPauseState.PAUSE_DEBOUNCE_PENDING
        return if (wasPausedOrPending) {
            currentState = AutoPauseState.TRACKING
            debounceCounter = 0
            resumeDebounceCounter = 0
            AutoPauseTransition(
                previousState = prevState,
                newState = AutoPauseState.TRACKING,
                triggerResume = wasAutoPausedLike
            )
        } else {
            AutoPauseTransition(previousState = prevState, newState = currentState)
        }
    }

    private fun evaluateCorruptOrNoSourceLocked(
        prevState: AutoPauseState,
        hasSpeedSource: Boolean
    ): AutoPauseTransition {
        lastValidSpeedMps = null
        resumeDebounceCounter = 0
        return when {
            currentState == AutoPauseState.TRACKING ||
                currentState == AutoPauseState.PAUSE_DEBOUNCE_PENDING -> {
                currentState = AutoPauseState.SENSOR_LOST
                debounceCounter = 0
                sensorLostRecoveryTicks = 0
                AutoPauseTransition(
                    previousState = prevState,
                    newState = AutoPauseState.SENSOR_LOST,
                    auditLogEvent = "SENSOR_LOST_STALE_TTL_EXCEEDED"
                )
            }
            (currentState == AutoPauseState.AUTO_PAUSED ||
                currentState == AutoPauseState.RESUME_DEBOUNCE_PENDING) && !hasSpeedSource -> {
                currentState = AutoPauseState.SENSOR_LOST
                debounceCounter = 0
                sensorLostRecoveryTicks = 0
                AutoPauseTransition(
                    previousState = prevState,
                    newState = AutoPauseState.SENSOR_LOST,
                    triggerResume = true,
                    auditLogEvent = "SENSOR_LOST_SPEED_SOURCE_REMOVED"
                )
            }
            currentState == AutoPauseState.RESUME_DEBOUNCE_PENDING -> {
                currentState = AutoPauseState.AUTO_PAUSED
                AutoPauseTransition(previousState = prevState, newState = AutoPauseState.AUTO_PAUSED)
            }
            currentState == AutoPauseState.SENSOR_LOST -> {
                sensorLostRecoveryTicks = 0
                AutoPauseTransition(previousState = prevState, newState = AutoPauseState.SENSOR_LOST)
            }
            else -> AutoPauseTransition(previousState = prevState, newState = currentState)
        }
    }

    private fun evaluateHealthySourceLocked(
        prevState: AutoPauseState,
        currentSpeedMps: Double?,
        packetTimestampMs: Long,
        hasFreshValidReading: Boolean,
        sportType: BSportType,
        config: AutoPauseConfig
    ): AutoPauseTransition {
        if (hasFreshValidReading) {
            lastValidSpeedPacketTimestampMs = packetTimestampMs
            lastValidSpeedMps = currentSpeedMps
        }
        if (currentState == AutoPauseState.SENSOR_LOST) {
            return evaluateSensorLostRecoveryLocked(prevState, hasFreshValidReading)
        }

        val sportThreshold = config.getSpeedThresholdForSport(sportType)
        val sportDebounceSec = config.getDebounceSecForSport(sportType)
        val sportResumeDebounceSec = config.getResumeDebounceSecForSport(sportType)
        val unit = if (config.isMetric) MyUnits.METRIC else MyUnits.IMPERIAL
        val pauseThresholdMps = MyHelper.UserUnit2mps(sportThreshold, unit)
        val resumeUserUnit = calculateResumeSpeedThresholdUserUnit(sportThreshold, config.isMetric)
        val inMotionDropoutThresholdMps = MyHelper.UserUnit2mps(resumeUserUnit, unit)

        val lastSpeed = lastValidSpeedMps
        val isInMotionDropout = !hasFreshValidReading &&
            lastSpeed != null &&
            lastSpeed >= inMotionDropoutThresholdMps
        return if (isInMotionDropout) {
            evaluateInMotionDropoutLocked(prevState)
        } else {
            val speedMps = if (hasFreshValidReading && currentSpeedMps != null) currentSpeedMps else 0.0
            evaluateSpeedStateMachineLocked(
                prevState = prevState,
                hasFreshValidReading = hasFreshValidReading,
                speedMps = speedMps,
                pauseThresholdMps = pauseThresholdMps,
                sportDebounceSec = sportDebounceSec,
                sportResumeDebounceSec = sportResumeDebounceSec
            )
        }
    }

    private fun evaluateSensorLostRecoveryLocked(
        prevState: AutoPauseState,
        hasFreshValidReading: Boolean
    ): AutoPauseTransition {
        if (!hasFreshValidReading) {
            sensorLostRecoveryTicks = 0
            return AutoPauseTransition(previousState = prevState, newState = AutoPauseState.SENSOR_LOST)
        }
        sensorLostRecoveryTicks++
        return if (sensorLostRecoveryTicks >= SENSOR_LOST_RECOVERY_TICKS) {
            currentState = AutoPauseState.TRACKING
            sensorLostRecoveryTicks = 0
            debounceCounter = 0
            resumeDebounceCounter = 0
            AutoPauseTransition(
                previousState = prevState,
                newState = AutoPauseState.TRACKING,
                auditLogEvent = "SENSOR_LOST_RECOVERED"
            )
        } else {
            AutoPauseTransition(previousState = prevState, newState = AutoPauseState.SENSOR_LOST)
        }
    }

    private fun evaluateInMotionDropoutLocked(prevState: AutoPauseState): AutoPauseTransition {
        resumeDebounceCounter = 0
        return when (currentState) {
            AutoPauseState.TRACKING,
            AutoPauseState.PAUSE_DEBOUNCE_PENDING -> {
                currentState = AutoPauseState.SENSOR_LOST
                debounceCounter = 0
                sensorLostRecoveryTicks = 0
                AutoPauseTransition(
                    previousState = prevState,
                    newState = AutoPauseState.SENSOR_LOST,
                    auditLogEvent = "SENSOR_LOST_IN_MOTION_DROPOUT"
                )
            }
            AutoPauseState.RESUME_DEBOUNCE_PENDING -> {
                currentState = AutoPauseState.AUTO_PAUSED
                AutoPauseTransition(previousState = prevState, newState = AutoPauseState.AUTO_PAUSED)
            }
            AutoPauseState.SENSOR_LOST -> {
                sensorLostRecoveryTicks = 0
                AutoPauseTransition(previousState = prevState, newState = AutoPauseState.SENSOR_LOST)
            }
            else -> AutoPauseTransition(previousState = prevState, newState = currentState)
        }
    }

    private fun evaluateSpeedStateMachineLocked(
        prevState: AutoPauseState,
        hasFreshValidReading: Boolean,
        speedMps: Double,
        pauseThresholdMps: Double,
        sportDebounceSec: Int,
        sportResumeDebounceSec: Int
    ): AutoPauseTransition {
        return when (currentState) {
            AutoPauseState.TRACKING -> evaluateTrackingStateLocked(
                prevState, speedMps, pauseThresholdMps, sportDebounceSec
            )
            AutoPauseState.PAUSE_DEBOUNCE_PENDING -> evaluateDebouncePendingStateLocked(
                prevState, speedMps, pauseThresholdMps, sportDebounceSec
            )
            AutoPauseState.AUTO_PAUSED,
            AutoPauseState.RESUME_DEBOUNCE_PENDING -> evaluateAutoPausedStateLocked(
                prevState, hasFreshValidReading, speedMps, pauseThresholdMps, sportResumeDebounceSec
            )
            AutoPauseState.MANUAL_PAUSED,
            AutoPauseState.SENSOR_LOST ->
                AutoPauseTransition(previousState = prevState, newState = currentState)
        }
    }

    private fun evaluateTrackingStateLocked(
        prevState: AutoPauseState,
        speedMps: Double,
        pauseThresholdMps: Double,
        sportDebounceSec: Int
    ): AutoPauseTransition {
        resumeDebounceCounter = 0
        return if (speedMps < pauseThresholdMps) {
            debounceCounter = 1
            if (debounceCounter >= sportDebounceSec) {
                val confirmedTicks = debounceCounter
                currentState = AutoPauseState.AUTO_PAUSED
                debounceCounter = 0
                AutoPauseTransition(
                    previousState = prevState,
                    newState = AutoPauseState.AUTO_PAUSED,
                    triggerPause = true,
                    soundCue = SoundCue.AUTO_PAUSE,
                    auditLogEvent = "AUTO_PAUSED_SPEED_BELOW_THRESHOLD",
                    confirmedPauseDebounceTicks = confirmedTicks
                )
            } else {
                currentState = AutoPauseState.PAUSE_DEBOUNCE_PENDING
                AutoPauseTransition(
                    previousState = prevState,
                    newState = AutoPauseState.PAUSE_DEBOUNCE_PENDING
                )
            }
        } else {
            debounceCounter = 0
            AutoPauseTransition(previousState = prevState, newState = AutoPauseState.TRACKING)
        }
    }

    private fun evaluateDebouncePendingStateLocked(
        prevState: AutoPauseState,
        speedMps: Double,
        pauseThresholdMps: Double,
        sportDebounceSec: Int
    ): AutoPauseTransition {
        resumeDebounceCounter = 0
        return if (speedMps < pauseThresholdMps) {
            debounceCounter++
            if (debounceCounter >= sportDebounceSec) {
                val confirmedTicks = debounceCounter
                currentState = AutoPauseState.AUTO_PAUSED
                debounceCounter = 0
                AutoPauseTransition(
                    previousState = prevState,
                    newState = AutoPauseState.AUTO_PAUSED,
                    triggerPause = true,
                    soundCue = SoundCue.AUTO_PAUSE,
                    auditLogEvent = "AUTO_PAUSED_SPEED_BELOW_THRESHOLD",
                    confirmedPauseDebounceTicks = confirmedTicks
                )
            } else {
                AutoPauseTransition(
                    previousState = prevState,
                    newState = AutoPauseState.PAUSE_DEBOUNCE_PENDING
                )
            }
        } else {
            currentState = AutoPauseState.TRACKING
            debounceCounter = 0
            AutoPauseTransition(previousState = prevState, newState = AutoPauseState.TRACKING)
        }
    }

    private fun evaluateAutoPausedStateLocked(
        prevState: AutoPauseState,
        hasFreshValidReading: Boolean,
        speedMps: Double,
        pauseThresholdMps: Double,
        sportResumeDebounceSec: Int
    ): AutoPauseTransition {
        debounceCounter = 0
        return if (hasFreshValidReading && speedMps >= pauseThresholdMps) {
            resumeDebounceCounter++
            if (resumeDebounceCounter >= sportResumeDebounceSec) {
                val confirmedTicks = resumeDebounceCounter
                currentState = AutoPauseState.TRACKING
                resumeDebounceCounter = 0
                AutoPauseTransition(
                    previousState = prevState,
                    newState = AutoPauseState.TRACKING,
                    triggerResume = true,
                    soundCue = SoundCue.AUTO_RESUME,
                    auditLogEvent = "AUTO_RESUMED_SPEED_ABOVE_THRESHOLD",
                    confirmedResumeDebounceTicks = confirmedTicks
                )
            } else {
                currentState = AutoPauseState.RESUME_DEBOUNCE_PENDING
                AutoPauseTransition(previousState = prevState, newState = AutoPauseState.RESUME_DEBOUNCE_PENDING)
            }
        } else {
            currentState = AutoPauseState.AUTO_PAUSED
            resumeDebounceCounter = 0
            AutoPauseTransition(previousState = prevState, newState = AutoPauseState.AUTO_PAUSED)
        }
    }

    private fun resetCountersAndSpeedLocked() {
        debounceCounter = 0
        resumeDebounceCounter = 0
        sensorLostRecoveryTicks = 0
        lastValidSpeedMps = null
    }
}
