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
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityAnalyzer
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * ViewModel orchestrating the guided DFA a1 progressive step and continuous ramp test protocols
 * (`REQ-TRK-072`, `REQ-STB-059`).
 *
 * Implements:
 * 1. Protocol lifecycle: CONFIG -> WARMUP -> TESTING -> EARLY_COMPLETION -> COOLDOWN -> FINISHED.
 * 2. Pre-flight sensor check evaluating RR artifact rate and smoothed-stream detection against
 *    strict HIGH (<= 3.0%), MODERATE (3.0-5.0%), and UNSUITABLE (> 5.0%, smoothed, or missing RR)
 *    quality tiers (`REQ-TRK-072.3`, `REQ-STB-059.2`).
 * 3. Sport-appropriate per-step and continuous ramp pacing progression (`REQ-TRK-072.1`, `REQ-STB-059.1`).
 * 4. Automated sub-exhaustion early completion detection when live DFA a1 < cutoff for >= 60 s (`REQ-TRK-072.5`).
 * 5. Off-Main session protocol tagging ordered ahead of stop-tracking dispatch (`REQ-TRK-072.6`, `REQ-STB-059.1`).
 */
class HrvRampTestViewModel @JvmOverloads constructor(
    application: Application,
    private val banalServiceRepository: BANALServiceRepository = BANALServiceRepository.getInstance(application),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val workoutRepository: WorkoutRepository = WorkoutRepository.getInstance(application),
    private val tuningPreferencesDataStore: TuningPreferencesDataStore =
        TuningPreferencesDataStore.getInstance(application),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(HrvRampTestUiState())
    val uiState: StateFlow<HrvRampTestUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var telemetryJob: Job? = null
    private var tuningJob: Job? = null
    private var periodicTaggingJob: Job? = null

    private val beatsLock = Any()
    private val bufferedBeats = ArrayDeque<RrBeatEvent>(MAX_BUFFERED_BEATS + 1)
    private val taggingMutex = Mutex()
    private val tagEpoch = AtomicLong(0L)

    var dfaA1ThresholdT2: Float = TuningPreferencesDefaults.DEFAULT_DFA_A1_THRESHOLD_T2
        internal set

    @Volatile
    var isWorkoutTagged: Boolean = false
        private set

    private val rrBeatListener = RrBeatListener { event ->
        val beatsSnapshot = recordBeatAndSnapshot(event)
        val currentState = _uiState.value
        if (currentState.phase == HrvTestPhase.CONFIG) {
            val rate = currentState.currentArtifactRate
                ?: HrvRampTestStateMachine.calculateBufferedArtifactRate(beatsSnapshot)
            val isSmoothed = detectSmoothedStream(beatsSnapshot, currentState.currentDfaA1, rate)
            evaluatePreFlightQuality(artifactRate = rate, hasRrStream = true, isSmoothed = isSmoothed)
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

                val speedKmh = speedMps?.let { MyHelper.mps2userUnit(it, MyUnits.METRIC) }

                _uiState.update { current ->
                    current.copy(
                        currentHr = hr,
                        currentPower = power,
                        currentSpeedMps = speedMps,
                        currentSpeedKmh = speedKmh,
                        currentDfaA1 = dfaA1,
                        currentArtifactRate = artifactRate
                    )
                }

                if (hr == null && artifactRate == null) {
                    clearBufferedBeats()
                }

                if (_uiState.value.phase == HrvTestPhase.CONFIG) {
                    val beatsSnapshot = snapshotBufferedBeats()
                    val hasRr = beatsSnapshot.isNotEmpty() || artifactRate != null
                    val rate = artifactRate ?: HrvRampTestStateMachine.calculateBufferedArtifactRate(beatsSnapshot)
                    val isSmoothed = if (hasRr) detectSmoothedStream(beatsSnapshot, dfaA1, rate) else false
                    evaluatePreFlightQuality(artifactRate = rate, hasRrStream = hasRr, isSmoothed = isSmoothed)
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
            HrvTestSport.CYCLING -> Pair(CYCLING_DEFAULT_START_WATTS, CYCLING_DEFAULT_STEP_WATTS)
            HrvTestSport.RUNNING -> Pair(RUNNING_DEFAULT_START_KMH, RUNNING_DEFAULT_STEP_KMH)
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
        val clamped = stepDurationSec.coerceAtLeast(MIN_STEP_DURATION_SEC)
        _uiState.update {
            it.copy(
                config = it.config.copy(stepDurationSec = clamped),
                stepRemainingSec = clamped
            )
        }
    }

    @androidx.annotation.VisibleForTesting
    internal fun setStartingTarget(startingTarget: Double) {
        if (_uiState.value.phase != HrvTestPhase.CONFIG) return
        _uiState.update {
            it.copy(
                config = it.config.copy(startingTarget = startingTarget),
                targetIntensity = startingTarget
            )
        }
    }

    @androidx.annotation.VisibleForTesting
    internal fun setStepIncrement(stepIncrement: Double) {
        if (_uiState.value.phase != HrvTestPhase.CONFIG) return
        _uiState.update {
            it.copy(
                config = it.config.copy(stepIncrement = stepIncrement)
            )
        }
    }

    /**
     * Updates the continuous running ramp slope (`km/h` per min) while in [HrvTestPhase.CONFIG].
     */
    fun setRampSlopeKmhPerMin(rampSlopeKmhPerMin: Double) {
        if (_uiState.value.phase != HrvTestPhase.CONFIG) return
        val clamped = rampSlopeKmhPerMin.coerceAtLeast(MIN_RUNNING_RAMP_SLOPE_KMH_PER_MIN)
        _uiState.update {
            it.copy(
                config = it.config.copy(rampSlopeKmhPerMin = clamped)
            )
        }
    }

    @androidx.annotation.VisibleForTesting
    internal fun setWarmupDurationSec(warmupDurationSec: Int) {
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
            isSmoothed ||
                (artifactRate != null && artifactRate > HrvRampTestStateMachine.MAX_ACCEPTABLE_ARTIFACT_RATE) -> {
                tier = SensorQualityTier.UNSUITABLE
                canStart = false
                messageResId = R.string.hrv_test_preflight_fail
            }
            artifactRate != null && artifactRate <= HrvRampTestStateMachine.HIGH_QUALITY_ARTIFACT_RATE -> {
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

    private fun recordBeatAndSnapshot(event: RrBeatEvent): List<RrBeatEvent> =
        synchronized(beatsLock) {
            bufferedBeats.addLast(event)
            while (bufferedBeats.size > MAX_BUFFERED_BEATS) {
                bufferedBeats.removeFirst()
            }
            bufferedBeats.toList()
        }

    private fun snapshotBufferedBeats(): List<RrBeatEvent> =
        synchronized(beatsLock) {
            bufferedBeats.toList()
        }

    private fun clearBufferedBeats() {
        synchronized(beatsLock) {
            bufferedBeats.clear()
        }
    }

    internal fun bufferedBeatCountForTesting(): Int =
        synchronized(beatsLock) {
            bufferedBeats.size
        }

    private fun detectSmoothedStream(
        beatsSnapshot: List<RrBeatEvent>,
        dfaA1: Double?,
        artifactRate: Double?
    ): Boolean {
        val serviceStatus = runCatching {
            banalServiceRepository.resolveHrvDeviceStatus(null).signalQualityStatus
        }.getOrNull()
        return when {
            HrvRampTestStateMachine.isSmoothedStatus(serviceStatus) -> true
            beatsSnapshot.size < HrvSignalQualityAnalyzer.MIN_BEATS -> false
            else -> {
                val localResult = HrvSignalQualityAnalyzer.analyze(
                    rawRrIntervalsMs = beatsSnapshot.map { it.rrMs },
                    dfaAlpha1 = dfaA1,
                    artifactRatePercent = artifactRate,
                    isOpticalPpi = false
                )
                HrvRampTestStateMachine.isSmoothedStatus(localResult.status)
            }
        }
    }

    // ------------------------------------------------------------------------
    // Protocol Execution & Pacing Guidance (WARMUP / TESTING / COOLDOWN)
    // ------------------------------------------------------------------------

    private fun dispatchTrackingBroadcast(action: String, requireActiveTracking: Boolean) {
        runCatching {
            val shouldDispatch = if (requireActiveTracking) {
                TrainingApplication.isTracking()
            } else {
                !TrainingApplication.isTracking()
            }
            if (shouldDispatch) {
                val app = getApplication<Application>()
                val intent = Intent(action).apply {
                    setPackage(app.packageName)
                }
                app.sendBroadcast(intent)
                Log.i(TAG, "Broadcasted $action")
            }
        }.onFailure { e ->
            Log.w(TAG, "Could not dispatch $action", e)
        }
    }

    private fun sendNewLapBroadcast() =
        dispatchTrackingBroadcast(TrainingApplication.REQUEST_NEW_LAP, requireActiveTracking = true)

    private fun sendStopTrackingBroadcast() =
        dispatchTrackingBroadcast(TrainingApplication.REQUEST_STOP_TRACKING, requireActiveTracking = true)

    private fun buildTagPayload(config: HrvRampTestConfig): Pair<String, ContentValues> {
        val app = getApplication<Application>()
        val isStep = config.protocolType == HrvTestProtocolType.GUIDED_STEP
        val workoutTitle = if (isStep) {
            runCatching { app.getString(R.string.hrv_workout_name_step) }.getOrDefault(DEFAULT_STEP_TITLE)
        } else {
            runCatching { app.getString(R.string.hrv_workout_name_ramp) }.getOrDefault(DEFAULT_RAMP_TITLE)
        }
        val values = ContentValues().apply {
            val protocolTag = if (isStep) "GUIDED_STEP" else "GUIDED_RAMP"
            put("method", protocolTag)
            val paramDesc = when {
                isStep -> "stepDurationSec=${config.stepDurationSec},stepIncrement=${config.stepIncrement}"
                config.sport == HrvTestSport.RUNNING -> "rampSlopeKmhPerMin=${config.rampSlopeKmhPerMin}"
                else -> "rampSlopeWattsPerMin=${config.rampSlopeWattsPerMin}"
            }
            put("goal", paramDesc)
        }
        return workoutTitle to values
    }

    /**
     * Tags the active workout summary and title with the guided HRV protocol asynchronously on
     * [ioDispatcher] (`REQ-NFR-018`, `REQ-STB-059.1`).
     *
     * @param targetWorkoutId Optional explicit workout ID (defaults to active workout ID).
     * @param isTerminal When `true`, launches under `ioDispatcher + NonCancellable` awaiting
     *   [taggingMutex] so final persistence and [onComplete] cannot be aborted by immediate navigation.
     * @param onComplete Optional callback invoked on [dispatcher] after tagging settles (or immediately
     *   when no active workout exists).
     */
    @JvmOverloads
    fun tagActiveWorkoutWithProtocol(
        targetWorkoutId: Long? = null,
        isTerminal: Boolean = false,
        onComplete: (() -> Unit)? = null
    ) {
        val workoutId = targetWorkoutId ?: TrainingApplication.getActiveWorkoutID()
        if (workoutId <= 0L) {
            onComplete?.invoke()
            return
        }

        val (workoutTitle, values) = buildTagPayload(_uiState.value.config)
        val launchedEpoch = tagEpoch.get()
        if (isTerminal) {
            launchTerminalWorkoutTag(workoutId, workoutTitle, values, launchedEpoch, onComplete)
        } else if (!taggingMutex.isLocked) {
            periodicTaggingJob = viewModelScope.launch(ioDispatcher) {
                taggingMutex.withLock {
                    runCatching {
                        persistWorkoutTag(workoutId, workoutTitle, values, launchedEpoch)
                    }.onFailure { e ->
                        if (e is CancellationException) throw e
                        Log.w(TAG, "Failed workout tagging for workout $workoutId", e)
                    }
                }
            }
        }
    }

    private fun launchTerminalWorkoutTag(
        workoutId: Long,
        workoutTitle: String,
        values: ContentValues,
        launchedEpoch: Long,
        onComplete: (() -> Unit)?
    ) {
        viewModelScope.launch(ioDispatcher + NonCancellable) {
            try {
                runCatching {
                    taggingMutex.withLock {
                        persistWorkoutTag(workoutId, workoutTitle, values, launchedEpoch)
                    }
                }.onFailure { e ->
                    Log.w(TAG, "Failed terminal workout tagging for workout $workoutId", e)
                }
            } finally {
                if (onComplete != null) {
                    withContext(dispatcher + NonCancellable) {
                        onComplete()
                    }
                }
            }
        }
    }

    private fun persistWorkoutTag(
        workoutId: Long,
        workoutTitle: String,
        values: ContentValues,
        launchedEpoch: Long
    ) {
        workoutRepository.updateWorkoutSummary(workoutId, values)
        workoutRepository.updateWorkoutName(workoutId, workoutTitle)
        if (tagEpoch.get() == launchedEpoch) {
            isWorkoutTagged = true
        }
        Log.i(
            TAG,
            "Tagged active workout $workoutId with protocol ${values.getAsString("method")} and name $workoutTitle"
        )
    }

    fun startProtocol(autoStartTimer: Boolean = true) {
        val currentState = _uiState.value
        if (!currentState.canStartTest) {
            return
        }

        dispatchTrackingBroadcast(TrainingApplication.REQUEST_START_TRACKING, requireActiveTracking = false)
        tagActiveWorkoutWithProtocol(isTerminal = false)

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
                delay(TIMER_TICK_MS)
                processTick()
            }
        }
    }

    private inline fun updateUiStatePure(
        transform: (HrvRampTestUiState) -> HrvRampTestUiState
    ): Pair<HrvRampTestUiState, HrvRampTestUiState> {
        while (true) {
            val prev = _uiState.value
            val next = transform(prev)
            if (_uiState.compareAndSet(prev, next)) {
                return prev to next
            }
        }
    }

    /**
     * Advances protocol state machine by 1 second. Exposed for deterministic unit testing.
     * State transitions run inside an explicit pure CAS loop; all side effects execute strictly
     * once after commit based on the exact `(previousState, newState)` pair (`REQ-STB-059.1`).
     */
    fun processTick(
        injectedDfaA1: Double? = null,
        injectedHr: Int? = null,
        injectedArtifactRate: Double? = null
    ) {
        val (previousState, newState) = updateUiStatePure { state ->
            HrvRampTestStateMachine.computeNextTickState(
                state = state,
                dfaA1ThresholdT2 = dfaA1ThresholdT2,
                injectedDfaA1 = injectedDfaA1,
                injectedHr = injectedHr,
                injectedArtifactRate = injectedArtifactRate
            )
        }

        val warmupCompleted = previousState.phase == HrvTestPhase.WARMUP &&
            newState.phase == HrvTestPhase.TESTING
        val earlyCompleted = previousState.phase == HrvTestPhase.TESTING &&
            newState.phase == HrvTestPhase.EARLY_COMPLETION
        val cooldownCompleted = previousState.phase == HrvTestPhase.COOLDOWN &&
            newState.phase == HrvTestPhase.FINISHED

        if (warmupCompleted) {
            sendNewLapBroadcast()
        }
        if (earlyCompleted) {
            timerJob?.cancel()
        }
        if (cooldownCompleted) {
            timerJob?.cancel()
            periodicTaggingJob?.cancel()
            tagActiveWorkoutWithProtocol(isTerminal = true, onComplete = ::sendStopTrackingBroadcast)
        } else if (!isWorkoutTagged && HrvRampTestStateMachine.isActivePhase(newState.phase)) {
            tagActiveWorkoutWithProtocol(isTerminal = false)
        }

        syncPolarStreamingLease(newState.phase)
    }

    fun transitionToCooldown() {
        val recoveryTarget = (_uiState.value.config.startingTarget * HrvRampTestStateMachine.COOLDOWN_RECOVERY_FACTOR)
            .coerceAtLeast(0.0)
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
        periodicTaggingJob?.cancel()
        _uiState.update {
            it.copy(
                phase = HrvTestPhase.FINISHED,
                isCompleted = true
            )
        }
        syncPolarStreamingLease(HrvTestPhase.FINISHED)
        tagActiveWorkoutWithProtocol(isTerminal = true, onComplete = ::sendStopTrackingBroadcast)
    }

    fun cancelTest() {
        val wasActivePhase = HrvRampTestStateMachine.isActivePhase(_uiState.value.phase)
        tagEpoch.incrementAndGet()
        timerJob?.cancel()
        periodicTaggingJob?.cancel()
        isWorkoutTagged = false
        clearBufferedBeats()
        if (wasActivePhase) {
            sendStopTrackingBroadcast()
        }
        _uiState.update {
            it.copy(
                phase = HrvTestPhase.CONFIG,
                currentStepNumber = 1,
                targetIntensity = it.config.startingTarget,
                stepElapsedSec = 0,
                stepRemainingSec = it.config.stepDurationSec,
                totalElapsedSec = 0,
                sub45DurationSec = 0,
                isCompleted = false,
                earlyCompletionDetected = false
            )
        }
        syncPolarStreamingLease(HrvTestPhase.CONFIG)
    }

    private fun syncPolarStreamingLease(phase: HrvTestPhase) =
        PolarStreamingLifecycleCoordinator.setConsumerLeaseActive(
            this,
            HrvRampTestStateMachine.isActivePhase(phase)
        )

    override fun onCleared() {
        super.onCleared()
        PolarStreamingLifecycleCoordinator.releaseConsumerLease(this)
        timerJob?.cancel()
        telemetryJob?.cancel()
        tuningJob?.cancel()
        periodicTaggingJob?.cancel()
        banalServiceRepository.removeRrBeatListener(rrBeatListener)
        banalServiceRepository.unbindFromBANALService()
    }

    companion object {
        private const val TAG = "HrvRampTestViewModel"
        private const val MAX_BUFFERED_BEATS = 180
        private const val CYCLING_DEFAULT_START_WATTS = 100.0
        private const val CYCLING_DEFAULT_STEP_WATTS = 15.0
        private const val RUNNING_DEFAULT_START_KMH = 8.0
        private const val RUNNING_DEFAULT_STEP_KMH = 0.5
        private const val MIN_STEP_DURATION_SEC = 180
        private const val MIN_RUNNING_RAMP_SLOPE_KMH_PER_MIN = 0.05
        private const val TIMER_TICK_MS = 1000L
        private const val DEFAULT_STEP_TITLE = "HRV Step Test (DFA α1)"
        private const val DEFAULT_RAMP_TITLE = "HRV Ramp Test (DFA α1)"
    }
}
