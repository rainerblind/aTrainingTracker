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

package com.atrainingtracker.trainingtracker.ui.hrv

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.RrBeatListener
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityResult
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ViewModel orchestrating the guided DFA a1 progressive step and continuous ramp test protocols (`REQ-TRK-072`).
 *
 * Implements:
 * 1. Protocol lifecycle: CONFIG -> WARMUP -> TESTING -> EARLY_COMPLETION -> COOLDOWN -> FINISHED.
 * 2. Pre-flight sensor check evaluating RR artifact rate against strict HIGH (<= 3.0%), MODERATE (3.0-5.0%),
 *    and UNSUITABLE (> 5.0% or missing RR stream) quality tiers (`REQ-TRK-072.3`).
 * 3. Exact per-step pacing target increments and countdown timer (`REQ-TRK-072.1`, `REQ-TRK-072.4`).
 * 4. Automated sub-exhaustion early completion detection when live DFA a1 < 0.45 sustainably for >= 60 s (`REQ-TRK-072.5`).
 * 5. Session protocol tagging for downstream zero-bleed evaluation in HrvThresholdEstimator (`REQ-TRK-072.2`, `REQ-TRK-072.6`).
 */
class HrvRampTestViewModel @JvmOverloads constructor(
    application: Application,
    private val banalServiceRepository: BANALServiceRepository = BANALServiceRepository.getInstance(application),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val workoutRepository: WorkoutRepository = WorkoutRepository.getInstance(application),
    private val tuningPreferencesDataStore: TuningPreferencesDataStore = TuningPreferencesDataStore.getInstance(application)
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(HrvRampTestUiState())
    val uiState: StateFlow<HrvRampTestUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var telemetryJob: Job? = null
    private var tuningJob: Job? = null
    private val bufferedBeats = CopyOnWriteArrayList<RrBeatEvent>()

    var dfaA1ThresholdT2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
        internal set

    var isWorkoutTagged: Boolean = false
        private set

    private val rrBeatListener = RrBeatListener { event ->
        bufferedBeats.add(event)
        // Keep trailing 120 beats for rolling pre-flight assessment
        if (bufferedBeats.size > 180) {
            bufferedBeats.removeAt(0)
        }
        if (_uiState.value.phase == HrvTestPhase.CONFIG) {
            val rate = _uiState.value.currentArtifactRate ?: calculateBufferedArtifactRate()
            evaluatePreFlightQuality(
                artifactRate = rate,
                hasRrStream = true,
                isSmoothed = false
            )
        }
    }

    init {
        banalServiceRepository.bindToBANALService()
        banalServiceRepository.startSearchingForPairedDevices()
        banalServiceRepository.addRrBeatListener(rrBeatListener)

        tuningJob = viewModelScope.launch(dispatcher) {
            tuningPreferencesDataStore.dfaA1ThresholdT2Flow.collect { t2 ->
                dfaA1ThresholdT2 = t2
            }
        }

        // Collect live telemetry from BANALServiceRepository
        telemetryJob = viewModelScope.launch(dispatcher) {
            banalServiceRepository.allFilteredSensorData.collect { sensorDataList ->
                var hr: Int? = null
                var power: Double? = null
                var speedMps: Double? = null
                var dfaA1: Double? = null
                var artifactRate: Double? = null

                for (data in sensorDataList) {
                    when (data.sensorType) {
                        SensorType.HR -> {
                            hr = (data.value as? Number)?.toInt()
                        }
                        SensorType.POWER -> {
                            power = (data.value as? Number)?.toDouble()
                        }
                        SensorType.SPEED_mps -> {
                            speedMps = (data.value as? Number)?.toDouble()
                        }
                        SensorType.HRV_DFA_A1 -> {
                            if (data.deviceName == null) {
                                dfaA1 = (data.value as? Number)?.toDouble()
                            }
                        }
                        SensorType.HRV_ARTIFACT_RATE -> {
                            if (data.deviceName == null) {
                                artifactRate = (data.value as? Number)?.toDouble()
                            }
                        }
                        else -> { /* Ignore other sensor streams */ }
                    }
                }

                val speedKmh = speedMps?.let { it * 3.6 }

                _uiState.update { current ->
                    current.copy(
                        currentHr = hr ?: current.currentHr,
                        currentPower = power ?: current.currentPower,
                        currentSpeedKmh = speedKmh ?: current.currentSpeedKmh,
                        currentDfaA1 = dfaA1 ?: current.currentDfaA1,
                        currentArtifactRate = artifactRate ?: current.currentArtifactRate
                    )
                }

                if (_uiState.value.phase == HrvTestPhase.CONFIG) {
                    val hasRr = bufferedBeats.isNotEmpty() || artifactRate != null
                    val rate = artifactRate ?: calculateBufferedArtifactRate()
                    evaluatePreFlightQuality(
                        artifactRate = rate,
                        hasRrStream = hasRr,
                        isSmoothed = false
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------------
    // Configuration Setters (CONFIG Phase)
    // ------------------------------------------------------------------------

    fun setSport(sport: HrvTestSport) {
        if (_uiState.value.phase != HrvTestPhase.CONFIG) return
        val (starting, increment) = when (sport) {
            HrvTestSport.CYCLING -> Pair(100.0, 15.0)
            HrvTestSport.RUNNING -> Pair(8.0, 0.5)
        }
        _uiState.update {
            it.copy(
                config = it.config.copy(
                    sport = sport,
                    startingTarget = starting,
                    stepIncrement = increment
                ),
                targetIntensity = starting
            )
        }
    }

    fun setProtocolType(protocolType: HrvTestProtocolType) {
        if (_uiState.value.phase != HrvTestPhase.CONFIG) return
        _uiState.update {
            it.copy(
                config = it.config.copy(protocolType = protocolType)
            )
        }
    }

    fun setStepDurationSec(stepDurationSec: Int) {
        if (_uiState.value.phase != HrvTestPhase.CONFIG) return
        val clamped = stepDurationSec.coerceAtLeast(180) // 3 min minimum
        _uiState.update {
            it.copy(
                config = it.config.copy(stepDurationSec = clamped),
                stepRemainingSec = clamped
            )
        }
    }

    fun setStartingTarget(startingTarget: Double) {
        if (_uiState.value.phase != HrvTestPhase.CONFIG) return
        _uiState.update {
            it.copy(
                config = it.config.copy(startingTarget = startingTarget),
                targetIntensity = startingTarget
            )
        }
    }

    fun setStepIncrement(stepIncrement: Double) {
        if (_uiState.value.phase != HrvTestPhase.CONFIG) return
        _uiState.update {
            it.copy(
                config = it.config.copy(stepIncrement = stepIncrement)
            )
        }
    }

    fun setWarmupDurationSec(warmupDurationSec: Int) {
        if (_uiState.value.phase != HrvTestPhase.CONFIG) return
        _uiState.update {
            it.copy(
                config = it.config.copy(warmupDurationSec = warmupDurationSec)
            )
        }
    }

    // ------------------------------------------------------------------------
    // Pre-Flight Sensor Assessment (Inline in CONFIG Phase)
    // ------------------------------------------------------------------------

    /**
     * Grades pre-flight sensor quality according to REQ-TRK-072.3:
     * - HIGH: ECG chest strap streaming beat-to-beat RR with artifacts <= 3.0%.
     * - MODERATE: Artifacts between 3.0% and 5.0% (warns that confidence is capped at MEDIUM).
     * - UNSUITABLE: Artifacts > 5.0%, firmware-smoothed stream, or no RR intervals (blocks start).
     */
    fun evaluatePreFlightQuality(
        artifactRate: Double?,
        hasRrStream: Boolean,
        isSmoothed: Boolean
    ) {
        val tier: SensorQualityTier
        val canStart: Boolean
        val messageResId: Int

        when {
            !hasRrStream -> {
                tier = SensorQualityTier.UNSUITABLE
                canStart = false
                messageResId = R.string.hrv_test_preflight_no_sensor
            }
            isSmoothed || (artifactRate != null && artifactRate > 5.0) -> {
                tier = SensorQualityTier.UNSUITABLE
                canStart = false
                messageResId = R.string.hrv_test_preflight_fail
            }
            artifactRate != null && artifactRate <= 3.0 -> {
                tier = SensorQualityTier.HIGH
                canStart = true
                messageResId = R.string.hrv_test_preflight_pass
            }
            else -> {
                tier = SensorQualityTier.MODERATE
                canStart = true
                messageResId = R.string.hrv_test_preflight_warning
            }
        }

        _uiState.update {
            it.copy(
                sensorQualityTier = tier,
                preFlightArtifactRate = artifactRate,
                preFlightMessageResId = messageResId,
                canStartTest = canStart
            )
        }
    }

    private fun calculateBufferedArtifactRate(): Double? {
        if (bufferedBeats.size < 10) return null
        val total = bufferedBeats.size
        val artifacts = bufferedBeats.count { it.artifactFlag != RrBeatEvent.ARTIFACT_NORMAL }
        return (artifacts.toDouble() / total.toDouble()) * 100.0
    }

    // ------------------------------------------------------------------------
    // Protocol Execution & Pacing Guidance (WARMUP / TESTING / COOLDOWN)
    // ------------------------------------------------------------------------

    private fun sendNewLapBroadcast() {
        try {
            if (TrainingApplication.isTracking()) {
                val app = getApplication<Application>()
                val lapIntent = Intent(TrainingApplication.REQUEST_NEW_LAP).apply {
                    setPackage(app.packageName)
                }
                app.sendBroadcast(lapIntent)
                Log.i("HrvRampTestViewModel", "Broadcasted REQUEST_NEW_LAP for test phase transition")
            }
        } catch (e: Exception) {
            Log.w("HrvRampTestViewModel", "Could not dispatch REQUEST_NEW_LAP", e)
        }
    }

    private fun sendStopTrackingBroadcast() {
        try {
            if (TrainingApplication.isTracking()) {
                val app = getApplication<Application>()
                val stopIntent = Intent(TrainingApplication.REQUEST_STOP_TRACKING).apply {
                    setPackage(app.packageName)
                }
                app.sendBroadcast(stopIntent)
                Log.i("HrvRampTestViewModel", "Broadcasted REQUEST_STOP_TRACKING on test completion")
            }
        } catch (e: Exception) {
            Log.w("HrvRampTestViewModel", "Could not dispatch REQUEST_STOP_TRACKING", e)
        }
    }

    fun tagActiveWorkoutWithProtocol(targetWorkoutId: Long? = null) {
        val workoutId = targetWorkoutId ?: TrainingApplication.getActiveWorkoutID()
        if (workoutId > 0) {
            val currentConfig = _uiState.value.config
            val app = getApplication<Application>()
            val workoutTitle = if (currentConfig.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                runCatching { app.getString(R.string.hrv_workout_name_step) }.getOrDefault("HRV Step Test (DFA α1)")
            } else {
                runCatching { app.getString(R.string.hrv_workout_name_ramp) }.getOrDefault("HRV Ramp Test (DFA α1)")
            }
            val values = ContentValues().apply {
                val protocolTag = if (currentConfig.protocolType == HrvTestProtocolType.GUIDED_STEP) "GUIDED_STEP" else "GUIDED_RAMP"
                put("method", protocolTag)
                val paramDesc = if (currentConfig.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                    "stepDurationSec=${currentConfig.stepDurationSec},stepIncrement=${currentConfig.stepIncrement}"
                } else {
                    "rampSlopeWattsPerMin=${currentConfig.rampSlopeWattsPerMin}"
                }
                put("goal", paramDesc)
            }
            workoutRepository.updateWorkoutSummary(workoutId, values)
            workoutRepository.updateWorkoutName(workoutId, workoutTitle)
            isWorkoutTagged = true
            Log.i("HrvRampTestViewModel", "Tagged active workout $workoutId with protocol ${values.getAsString("method")} and name $workoutTitle")
        }
    }

    fun startProtocol(autoStartTimer: Boolean = true) {
        val currentState = _uiState.value
        if (!currentState.canStartTest) {
            return
        }

        try {
            if (!TrainingApplication.isTracking()) {
                val app = getApplication<Application>()
                val startIntent = Intent(TrainingApplication.REQUEST_START_TRACKING).apply {
                    setPackage(app.packageName)
                }
                app.sendBroadcast(startIntent)
            }
        } catch (e: Exception) {
            Log.w("HrvRampTestViewModel", "Could not dispatch REQUEST_START_TRACKING", e)
        }

        tagActiveWorkoutWithProtocol()

        val hasWarmup = currentState.config.warmupDurationSec > 0
        val nextPhase = if (hasWarmup) HrvTestPhase.WARMUP else HrvTestPhase.TESTING
        val remaining = if (hasWarmup) currentState.config.warmupDurationSec else currentState.config.stepDurationSec

        _uiState.update {
            it.copy(
                phase = nextPhase,
                currentStepNumber = 1,
                targetIntensity = it.config.startingTarget,
                stepElapsedSec = 0,
                stepRemainingSec = remaining,
                totalElapsedSec = 0,
                sub45DurationSec = 0,
                earlyCompletionDetected = false,
                isCompleted = false
            )
        }

        syncPolarStreamingLease(nextPhase)
        if (autoStartTimer) {
            startTimer()
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch(dispatcher) {
            while (isActive) {
                delay(1000L)
                processTick()
            }
        }
    }

    /**
     * Advances protocol state machine by 1 second. Exposed for deterministic unit testing.
     */
    fun processTick(
        injectedDfaA1: Double? = null,
        injectedHr: Int? = null,
        injectedArtifactRate: Double? = null
    ) {
        if (!isWorkoutTagged) {
            tagActiveWorkoutWithProtocol()
        }

        _uiState.update { state ->
            val dfaA1 = injectedDfaA1 ?: state.currentDfaA1
            val hr = injectedHr ?: state.currentHr
            val artifactRate = injectedArtifactRate ?: state.currentArtifactRate

            var currentPhase = state.phase
            var currentStep = state.currentStepNumber
            var target = state.targetIntensity
            var stepElapsed = state.stepElapsedSec + 1
            var stepRemaining = state.stepRemainingSec - 1
            val totalElapsed = state.totalElapsedSec + 1
            var sub45Duration = state.sub45DurationSec
            var earlyDetected = state.earlyCompletionDetected
            var completed = state.isCompleted

            when (currentPhase) {
                HrvTestPhase.WARMUP -> {
                    if (stepRemaining <= 0) {
                        currentPhase = HrvTestPhase.TESTING
                        currentStep = 1
                        stepElapsed = 0
                        stepRemaining = state.config.stepDurationSec
                        target = state.config.startingTarget
                        sendNewLapBroadcast()
                    }
                }
                HrvTestPhase.TESTING -> {
                    // 1. Pacing progression
                    if (state.config.protocolType == HrvTestProtocolType.GUIDED_STEP) {
                        if (stepRemaining <= 0) {
                            currentStep += 1
                            target += state.config.stepIncrement
                            stepElapsed = 0
                            stepRemaining = state.config.stepDurationSec
                        }
                    } else if (state.config.protocolType == HrvTestProtocolType.GUIDED_RAMP) {
                        target = state.config.startingTarget + (stepElapsed / 60.0) * state.config.rampSlopeWattsPerMin
                    }

                    // 2. Sub-exhaustion early completion detection (REQ-TRK-072.5 / ATT-7317)
                    val earlyCutoff = (dfaA1ThresholdT2 - 0.05f).coerceAtLeast(0.25f)
                    if (dfaA1 != null && dfaA1 < earlyCutoff) {
                        sub45Duration += 1
                        if (sub45Duration >= 60) {
                            earlyDetected = true
                            currentPhase = HrvTestPhase.EARLY_COMPLETION
                            timerJob?.cancel()
                        }
                    } else {
                        sub45Duration = 0
                    }
                }
                HrvTestPhase.EARLY_COMPLETION -> {
                    // Waiting for athlete acknowledgement to transition to cool-down
                }
                HrvTestPhase.COOLDOWN -> {
                    if (stepRemaining <= 0) {
                        currentPhase = HrvTestPhase.FINISHED
                        completed = true
                        timerJob?.cancel()
                        tagActiveWorkoutWithProtocol()
                        sendStopTrackingBroadcast()
                    }
                }
                HrvTestPhase.FINISHED, HrvTestPhase.CONFIG -> {
                    /* No timer progression */
                }
            }

            state.copy(
                phase = currentPhase,
                currentStepNumber = currentStep,
                targetIntensity = target,
                stepElapsedSec = stepElapsed,
                stepRemainingSec = stepRemaining.coerceAtLeast(0),
                totalElapsedSec = totalElapsed,
                currentHr = hr,
                currentDfaA1 = dfaA1,
                currentArtifactRate = artifactRate,
                sub45DurationSec = sub45Duration,
                earlyCompletionDetected = earlyDetected,
                isCompleted = completed
            )
        }
        syncPolarStreamingLease(_uiState.value.phase)
    }

    fun transitionToCooldown() {
        val recoveryTarget = (_uiState.value.config.startingTarget * 0.5).coerceAtLeast(0.0)
        sendNewLapBroadcast()
        _uiState.update {
            it.copy(
                phase = HrvTestPhase.COOLDOWN,
                targetIntensity = recoveryTarget,
                stepElapsedSec = 0,
                stepRemainingSec = it.config.cooldownDurationSec
            )
        }
        syncPolarStreamingLease(HrvTestPhase.COOLDOWN)
        startTimer()
    }

    fun finishTest() {
        timerJob?.cancel()
        tagActiveWorkoutWithProtocol()
        sendStopTrackingBroadcast()
        _uiState.update {
            it.copy(
                phase = HrvTestPhase.FINISHED,
                isCompleted = true
            )
        }
        syncPolarStreamingLease(HrvTestPhase.FINISHED)
    }

    fun cancelTest() {
        timerJob?.cancel()
        _uiState.update {
            it.copy(
                phase = HrvTestPhase.CONFIG,
                isCompleted = false,
                earlyCompletionDetected = false
            )
        }
        syncPolarStreamingLease(HrvTestPhase.CONFIG)
    }

    private fun syncPolarStreamingLease(phase: HrvTestPhase) =
        PolarStreamingLifecycleCoordinator.setConsumerLeaseActive(
            this, phase != HrvTestPhase.CONFIG && phase != HrvTestPhase.FINISHED
        )

    override fun onCleared() {
        super.onCleared()
        PolarStreamingLifecycleCoordinator.releaseConsumerLease(this)
        timerJob?.cancel()
        telemetryJob?.cancel()
        banalServiceRepository.removeRrBeatListener(rrBeatListener)
        banalServiceRepository.unbindFromBANALService()
    }
}
