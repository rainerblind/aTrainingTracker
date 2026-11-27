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
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.RrBeatListener
import com.atrainingtracker.banalservice.devices.hrv.FilteredRrBeat
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityAnalyzer
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityResult
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.devices.hrv.RrArtifactFilter
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectManager
import com.atrainingtracker.trainingtracker.database.hrv.HrvContextTagCodec
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessCalculator
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.HrvSensorModality
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Protocol lifecycle phases for guided morning resting HRV acquisition (`REQ-PER-032.1`).
 */
enum class MorningHrvPhase {
    READY,
    STABILIZING,
    MEASURING,
    COMPLETED
}

/**
 * Three-state live heart-rate & beat-to-beat RR/PPI readiness classification (`REQ-HRV-052.1`).
 */
enum class MorningHrvSensorReadiness {
    /** No heart rate sensor connected or transmitting telemetry. */
    NO_HR_SENSOR,

    /**
     * An HR sensor is connected (e.g. BPM telemetry or `SensorType.HR` active),
     * but no recent valid beat-to-beat RR/PPI intervals are arriving yet.
     */
    HR_CONNECTED_NO_RR,

    /** Active live beat-to-beat RR/PPI intervals are arriving within the freshness window. */
    RR_READY
}

/**
 * UI State container for the morning HRV measurement screen (`REQ-PER-032`, `REQ-HRV-052`).
 */
data class MorningHrvUiState(
    val phase: MorningHrvPhase = MorningHrvPhase.READY,
    val posture: HrvPosture = HrvPosture.SUPINE,
    val durationSec: Int = 60,
    val remainingSec: Int = 0,
    val stabilizationDurationSec: Int = 15,
    val currentHeartRateBpm: Int? = null,
    val beatCount: Int = 0,
    val artifactRatePct: Double? = null,
    val highArtifactWarning: Boolean = false,
    val signalQualityStatus: HrvSignalQualityStatus = HrvSignalQualityStatus.INSUFFICIENT_DATA,
    val signalQualityResult: HrvSignalQualityResult? = null,
    val computedEntry: HrvReadinessEntry? = null,
    val readinessResult: HrvReadinessResult? = null,
    val isSaved: Boolean = false,
    val isWellnessSaved: Boolean = false,
    val errorMessageResId: Int? = null,
    val errorMessage: String? = null,
    val enableMorningSleepAndWellness: Boolean = false,
    val showMorningCheckOnStartScreen: Boolean = TuningPreferencesDefaults.DEFAULT_SHOW_MORNING_CHECK_ON_START_SCREEN,
    val enableSleepDurationAndQuality: Boolean = true,
    val enableMorningEnergy: Boolean = true,
    val enableMuscleSoreness: Boolean = false,
    val enableContextTags: Boolean = false,
    val sleepDurationMinutes: Int = 450,
    val sleepQuality1To5: Int = 3,
    val morningEnergy1To5: Int = 3,
    val muscleSoreness1To5: Int = 1,
    val selectedContextTags: Set<String> = emptySet(),
    val alcoholPortions: Int? = null,
    val isOpticalPpiSession: Boolean = false,
    val isHrSensorAvailable: Boolean = currentHeartRateBpm != null,
    val isRrStreamAvailable: Boolean = currentHeartRateBpm != null && isHrSensorAvailable
) {
    /**
     * Effective alcohol portion count (`1..4`, where `4` represents `4+`) when the `Alcohol`
     * context tag is active, or `null` when `Alcohol` is deselected (`REQ-HRV-054`).
     */
    val effectiveAlcoholPortions: Int?
        get() = if (HrvContextTagCodec.TAG_ALCOHOL in selectedContextTags) {
            (alcoholPortions ?: HrvContextTagCodec.DEFAULT_ALCOHOL_PORTIONS)
                .coerceIn(HrvContextTagCodec.MIN_ALCOHOL_PORTIONS, HrvContextTagCodec.MAX_ALCOHOL_PORTIONS)
        } else {
            null
        }
    /**
     * Three-state live HR / RR-PPI sensor readiness classification (`REQ-HRV-052.1`).
     */
    val sensorReadiness: MorningHrvSensorReadiness
        get() = when {
            isRrStreamAvailable -> MorningHrvSensorReadiness.RR_READY
            isHrSensorAvailable -> MorningHrvSensorReadiness.HR_CONNECTED_NO_RR
            else -> MorningHrvSensorReadiness.NO_HR_SENSOR
        }

    /**
     * Whether a morning HRV measurement may be started (`REQ-HRV-052.1`, `REQ-HRV-052.2`).
     * Requires active live beat-to-beat RR/PPI intervals rather than HR BPM alone.
     */
    val canStartMeasurement: Boolean
        get() = (phase == MorningHrvPhase.READY || phase == MorningHrvPhase.COMPLETED) &&
            sensorReadiness == MorningHrvSensorReadiness.RR_READY

    /**
     * Whether beat-to-beat RR/PPI intervals have stalled or dropped out during active
     * stabilization or measurement (`REQ-HRV-052.4`).
     */
    val isRrSignalLostDuringMeasurement: Boolean
        get() = (phase == MorningHrvPhase.STABILIZING || phase == MorningHrvPhase.MEASURING) &&
            !isRrStreamAvailable
}

/**
 * ViewModel orchestrating the standardized waking resting HRV measurement protocol (`REQ-PER-032`).
 *
 * Implements strict zero-workout generation (never touches TrackerService or WorkoutSummaries.db),
 * sticky posture preferences, post-hoc centered filtering via [RrArtifactFilter], and SWC readiness persistence.
 */
class MorningHrvCheckViewModel @JvmOverloads constructor(
    application: Application,
    private val banalServiceRepository: BANALServiceRepository = BANALServiceRepository.getInstance(application),
    private val hrvReadinessRepository: HrvReadinessRepository = HrvReadinessRepository.getInstance(application),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main
) : AndroidViewModel(application) {

    private val bufferedBeats = CopyOnWriteArrayList<RrBeatEvent>()
    private val artifactFilter = RrArtifactFilter()
    private var timerJob: Job? = null
    private val rrStalenessJob = AtomicReference<Job?>(null)
    private val rrBeatGeneration = AtomicLong(0L)
    private val hadActiveHrSensorInRepo = AtomicBoolean(false)

    private val _uiState: MutableStateFlow<MorningHrvUiState>
    val uiState: StateFlow<MorningHrvUiState>

    private val rrBeatListener = RrBeatListener { event ->
        handleRrBeat(event)
    }

    private val tuningDataStore = TuningPreferencesDataStore.getInstance(application)

    init {
        val initialPosture = HrvPosture.fromNameOrNull(TrainingApplication.getLastHrvPosture())
            ?: HrvPosture.SUPINE

        _uiState = MutableStateFlow(
            MorningHrvUiState(
                posture = initialPosture,
                durationSec = DURATION_STANDARD_SEC,
                stabilizationDurationSec = DEFAULT_STABILIZATION_SEC
            )
        )
        uiState = _uiState.asStateFlow()

        banalServiceRepository.bindToBANALService()
        banalServiceRepository.startSearchingForPairedDevices()
        banalServiceRepository.addRrBeatListener(rrBeatListener)

        viewModelScope.launch(dispatcher) {
            combine(
                banalServiceRepository.activeSensors,
                banalServiceRepository.allFilteredSensorData
            ) { sensors, sensorDataList ->
                val hasRepoHrSensor = SensorType.HR in sensors || SensorType.RR_INTERVAL in sensors
                val liveHr = (
                    sensorDataList.firstOrNull {
                        it.sensorType == SensorType.HR && it.deviceName == null
                    }?.value as? Number
                        ?: sensorDataList.firstOrNull {
                            it.sensorType == SensorType.HR
                        }?.value as? Number
                    )?.toInt()?.takeIf { it > 0 }
                Pair(hasRepoHrSensor || liveHr != null, liveHr)
            }.collect { (repoHrAvailable, liveHr) ->
                if (repoHrAvailable) {
                    hadActiveHrSensorInRepo.set(true)
                    _uiState.update { current ->
                        val updatedHr = if (!current.isRrStreamAvailable && liveHr != null) {
                            liveHr
                        } else {
                            current.currentHeartRateBpm ?: liveHr
                        }
                        current.copy(
                            isHrSensorAvailable = true,
                            currentHeartRateBpm = updatedHr
                        )
                    }
                } else if (hadActiveHrSensorInRepo.compareAndSet(true, false)) {
                    cancelRrStalenessWatchdog()
                    _uiState.update { current ->
                        if (current.phase == MorningHrvPhase.READY) {
                            current.copy(
                                isHrSensorAvailable = false,
                                isRrStreamAvailable = false,
                                currentHeartRateBpm = null,
                                isOpticalPpiSession = false
                            )
                        } else {
                            current.copy(
                                isHrSensorAvailable = false,
                                isRrStreamAvailable = false
                            )
                        }
                    }
                }
            }
        }

        viewModelScope.launch(dispatcher) {
            tuningDataStore.tuningConfigFlow.collect { config ->
                _uiState.update { current ->
                    current.copy(
                        enableMorningSleepAndWellness = config.enableMorningSleepAndWellness,
                        showMorningCheckOnStartScreen = config.showMorningCheckOnStartScreen,
                        enableSleepDurationAndQuality = config.enableSleepDurationAndQuality,
                        enableMorningEnergy = config.enableMorningEnergy,
                        enableMuscleSoreness = config.enableMuscleSoreness,
                        enableContextTags = config.enableContextTags
                    )
                }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val sleepMinutes = HealthConnectManager.getLastNightSleepDurationMinutes(application)
                if (sleepMinutes != null && sleepMinutes > 0) {
                    _uiState.update { it.copy(sleepDurationMinutes = sleepMinutes) }
                }
            } catch (e: Exception) {
                Log.w("MorningHrvCheckVM", "Health Connect sleep prefill omitted: ${e.message}")
            }
        }

        if (TrainingApplication.isHealthConnectHrvImportEnabled()) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    HealthConnectHrvImporter.importRecentHrv(
                        context = application,
                        daysBack = 14,
                        repository = hrvReadinessRepository
                    )
                } catch (e: Exception) {
                    Log.w("MorningHrvCheckVM", "Background Health Connect HRV refresh failed: ${e.message}")
                }
            }
        }
    }

    /**
     * Updates subjective sleep duration in minutes (`REQ-HRV-038`, `REQ-HRV-040`).
     */
    fun setSleepDurationMinutes(minutes: Int) {
        _uiState.update { it.copy(sleepDurationMinutes = minutes) }
    }

    /**
     * Updates subjective sleep quality on a 1-5 scale (`REQ-HRV-038`, `REQ-HRV-040`).
     */
    fun setSleepQuality(quality: Int) {
        _uiState.update { it.copy(sleepQuality1To5 = quality.coerceIn(1, 5)) }
    }

    /**
     * Updates subjective morning energy / feel on a 1-5 scale (`REQ-HRV-038`, `REQ-HRV-040`).
     */
    fun setMorningEnergy(energy: Int) {
        _uiState.update { it.copy(morningEnergy1To5 = energy.coerceIn(1, 5)) }
    }

    /**
     * Updates muscle soreness on a 1-5 scale (`REQ-HRV-038`, `REQ-HRV-040`).
     */
    fun setMuscleSoreness(soreness: Int) {
        _uiState.update { it.copy(muscleSoreness1To5 = soreness.coerceIn(1, 5)) }
    }

    /**
     * Toggles inclusion of a context tag (`REQ-HRV-038`, `REQ-HRV-040`, `REQ-HRV-054`).
     *
     * Selecting `Alcohol` initializes [MorningHrvUiState.alcoholPortions] to `1`;
     * deselecting `Alcohol` clears it back to `null`.
     */
    fun toggleContextTag(tag: String) {
        _uiState.update { state ->
            val wasSelected = state.selectedContextTags.contains(tag)
            val updatedTags = if (wasSelected) {
                state.selectedContextTags - tag
            } else {
                state.selectedContextTags + tag
            }
            val updatedPortions = when {
                tag == HrvContextTagCodec.TAG_ALCOHOL && wasSelected -> null
                tag == HrvContextTagCodec.TAG_ALCOHOL && !wasSelected -> HrvContextTagCodec.DEFAULT_ALCOHOL_PORTIONS
                else -> state.alcoholPortions
            }
            state.copy(
                selectedContextTags = updatedTags,
                alcoholPortions = updatedPortions
            )
        }
    }

    /**
     * Sets the consumed alcohol portion count (`1..4`, where `4` represents `4+`) while the
     * `Alcohol` context tag is selected (`REQ-HRV-054`). Ignored when `Alcohol` is deselected.
     */
    fun setAlcoholPortions(portions: Int) {
        _uiState.update { state ->
            if (HrvContextTagCodec.TAG_ALCOHOL !in state.selectedContextTags) {
                state
            } else {
                state.copy(
                    alcoholPortions = portions.coerceIn(
                        HrvContextTagCodec.MIN_ALCOHOL_PORTIONS,
                        HrvContextTagCodec.MAX_ALCOHOL_PORTIONS
                    )
                )
            }
        }
    }

    @androidx.annotation.VisibleForTesting
    fun setWellnessTogglesForTesting(
        enableMorningSleepAndWellness: Boolean = true,
        enableSleepDurationAndQuality: Boolean = true,
        enableMorningEnergy: Boolean = true,
        enableMuscleSoreness: Boolean = true,
        enableContextTags: Boolean = true,
        showMorningCheckOnStartScreen: Boolean = _uiState.value.showMorningCheckOnStartScreen
    ) {
        _uiState.update {
            it.copy(
                enableMorningSleepAndWellness = enableMorningSleepAndWellness,
                showMorningCheckOnStartScreen = showMorningCheckOnStartScreen,
                enableSleepDurationAndQuality = enableSleepDurationAndQuality,
                enableMorningEnergy = enableMorningEnergy,
                enableMuscleSoreness = enableMuscleSoreness,
                enableContextTags = enableContextTags
            )
        }
    }

    /**
     * Updates the posture preference and persists it in sticky shared preferences (`REQ-PER-032.2`).
     */
    fun setPosture(posture: HrvPosture) {
        if (_uiState.value.phase == MorningHrvPhase.READY) {
            TrainingApplication.setLastHrvPosture(posture.name)
            _uiState.update { it.copy(posture = posture) }
        }
    }

    /**
     * Configures measurement duration (60s standard vs 120s extended) (`REQ-PER-032.1`).
     */
    fun setDurationSec(durationSec: Int) {
        if (_uiState.value.phase == MorningHrvPhase.READY) {
            _uiState.update { it.copy(durationSec = durationSec) }
        }
    }

    /**
     * Configures stabilization duration in seconds (primarily for testing or fast verification).
     */
    fun setStabilizationDurationSec(stabilizationDurationSec: Int) {
        if (_uiState.value.phase == MorningHrvPhase.READY) {
            _uiState.update { it.copy(stabilizationDurationSec = stabilizationDurationSec) }
        }
    }

    /**
     * Starts the standardized measurement protocol (`REQ-PER-032.1`, `REQ-HRV-052.2`).
     * Transitions: READY -> STABILIZING -> MEASURING -> COMPLETED.
     * Guarded against invocation when no compatible HR/HRV sensor is available.
     */
    fun startMeasurement() {
        if (!_uiState.value.canStartMeasurement) {
            return
        }

        timerJob?.cancel()
        bufferedBeats.clear()
        resetRrStalenessWatchdog()

        _uiState.update {
            it.copy(
                phase = MorningHrvPhase.STABILIZING,
                remainingSec = it.stabilizationDurationSec,
                beatCount = 0,
                artifactRatePct = null,
                highArtifactWarning = false,
                signalQualityStatus = HrvSignalQualityStatus.INSUFFICIENT_DATA,
                signalQualityResult = null,
                computedEntry = null,
                readinessResult = null,
                isSaved = false,
                errorMessageResId = null,
                errorMessage = null
            )
        }

        timerJob = viewModelScope.launch(dispatcher) {
            // Phase 1: Stabilization Countdown
            val stabSec = _uiState.value.stabilizationDurationSec
            for (sec in stabSec downTo 1) {
                _uiState.update { it.copy(remainingSec = sec) }
                delay(1000L)
            }

            // Phase 2: Active Measurement
            val targetSec = _uiState.value.durationSec
            bufferedBeats.clear()
            _uiState.update {
                it.copy(
                    phase = MorningHrvPhase.MEASURING,
                    remainingSec = targetSec,
                    beatCount = 0
                )
            }

            for (sec in targetSec downTo 1) {
                _uiState.update { it.copy(remainingSec = sec) }
                delay(1000L)
            }

            // Phase 3: Completion and Post-Hoc Centered Filtering
            completeMeasurement()
        }
    }

    /**
     * Cancels the active measurement and returns to READY state (`REQ-PER-032.1`).
     */
    fun cancelMeasurement() {
        timerJob?.cancel()
        timerJob = null
        bufferedBeats.clear()
        if (!_uiState.value.isRrStreamAvailable) {
            cancelRrStalenessWatchdog()
        }
        _uiState.update {
            it.copy(
                phase = MorningHrvPhase.READY,
                remainingSec = 0,
                beatCount = 0,
                artifactRatePct = null,
                highArtifactWarning = false,
                currentHeartRateBpm = if (it.isHrSensorAvailable) it.currentHeartRateBpm else null,
                isOpticalPpiSession = if (it.isRrStreamAvailable) it.isOpticalPpiSession else false,
                signalQualityStatus = HrvSignalQualityStatus.INSUFFICIENT_DATA,
                signalQualityResult = null,
                computedEntry = null,
                readinessResult = null,
                isSaved = false,
                errorMessageResId = null,
                errorMessage = null
            )
        }
    }

    /**
     * Resets the screen state back to READY after completion or discard.
     */
    fun resetMeasurement() {
        cancelMeasurement()
    }

    /**
     * Resets the beat-to-beat RR/PPI freshness watchdog (`REQ-HRV-052.1`, `REQ-HRV-052.4`).
     * Thread-safe across BLE/ANT+ callback threads and Main via [AtomicReference] + [rrBeatGeneration]
     * so a stale Main-queued coroutine can never clobber a newer beat's `isRrStreamAvailable = true`.
     */
    private fun resetRrStalenessWatchdog() {
        val gen = rrBeatGeneration.incrementAndGet()
        val newJob = viewModelScope.launch(dispatcher, start = CoroutineStart.LAZY) {
            delay(RR_STREAM_STALE_TIMEOUT_MS)
            if (rrBeatGeneration.get() == gen) {
                onRrStreamStale()
            }
        }
        rrStalenessJob.getAndSet(newJob)?.cancel()
        if (rrBeatGeneration.get() == gen) {
            newJob.start()
        } else {
            newJob.cancel()
            rrStalenessJob.compareAndSet(newJob, null)
        }
    }

    private fun cancelRrStalenessWatchdog() {
        rrBeatGeneration.incrementAndGet()
        rrStalenessJob.getAndSet(null)?.cancel()
    }

    private fun onRrStreamStale() {
        _uiState.update { current ->
            when (current.phase) {
                MorningHrvPhase.READY -> {
                    if (hadActiveHrSensorInRepo.get()) {
                        current.copy(
                            isRrStreamAvailable = false,
                            isOpticalPpiSession = false
                        )
                    } else {
                        current.copy(
                            isHrSensorAvailable = false,
                            isRrStreamAvailable = false,
                            currentHeartRateBpm = null,
                            isOpticalPpiSession = false
                        )
                    }
                }
                MorningHrvPhase.STABILIZING, MorningHrvPhase.MEASURING, MorningHrvPhase.COMPLETED -> {
                    current.copy(isRrStreamAvailable = false)
                }
            }
        }
    }

    /**
     * Handles real-time RR beat events from [banalServiceRepository] (`REQ-PER-032.3`, `REQ-HRV-049.2`, `REQ-HRV-052.1`).
     */
    fun handleRrBeat(event: RrBeatEvent) {
        val hasValidRrMs = event.rrMs > 0.0 && event.rrMs.isFinite()
        val hr = if (hasValidRrMs) (60000.0 / event.rrMs).roundToInt() else null
        val hasValidLiveBeat = hasValidRrMs && event.artifactFlag != RrBeatEvent.ARTIFACT_GAP

        if (hasValidLiveBeat) {
            resetRrStalenessWatchdog()
        }

        if (_uiState.value.phase == MorningHrvPhase.MEASURING) {
            bufferedBeats.add(event)
            val currentBeats = bufferedBeats.toList()
            val isOptical = currentBeats.any { it.isOpticalPpi }
            val causalResult = artifactFilter.filterLiveCausal(currentBeats)
            val (rate, isHigh) = if (causalResult.totalCount > 0) {
                val pct = causalResult.artifactRatePercent
                val evaluatedInputCount = if (causalResult.inputArtifactFlags.isNotEmpty()) {
                    causalResult.inputArtifactFlags.size
                } else {
                    causalResult.totalCount
                }
                val flaggedInputCount = if (causalResult.inputArtifactFlags.isNotEmpty()) {
                    causalResult.inputArtifactFlags.count { it != RrBeatEvent.ARTIFACT_NORMAL }
                } else {
                    causalResult.artifactCount
                }
                val meetsWarmupGate = evaluatedInputCount >= LIVE_ARTIFACT_WARNING_MIN_BEATS &&
                    flaggedInputCount >= LIVE_ARTIFACT_WARNING_MIN_COUNT
                Pair(pct, meetsWarmupGate && pct > ARTIFACT_THRESHOLD_PCT)
            } else {
                Pair(_uiState.value.artifactRatePct, _uiState.value.highArtifactWarning)
            }

            _uiState.update {
                it.copy(
                    currentHeartRateBpm = hr ?: it.currentHeartRateBpm,
                    beatCount = currentBeats.size,
                    artifactRatePct = rate,
                    highArtifactWarning = isHigh,
                    isOpticalPpiSession = isOptical,
                    isHrSensorAvailable = if (hasValidLiveBeat) true else it.isHrSensorAvailable,
                    isRrStreamAvailable = if (hasValidLiveBeat) true else it.isRrStreamAvailable
                )
            }
        } else if (hasValidLiveBeat) {
            _uiState.update {
                it.copy(
                    currentHeartRateBpm = hr,
                    isOpticalPpiSession = event.isOpticalPpi,
                    isHrSensorAvailable = true,
                    isRrStreamAvailable = true
                )
            }
        }
    }

    /**
     * Post-hoc full-window centered filtering and readiness calculation (`REQ-PER-032.4`, `REQ-PER-032.5`, `REQ-HRV-049.2`).
     */
    suspend fun completeMeasurement() {
        val beats = bufferedBeats.toList()
        if (beats.isEmpty()) {
            _uiState.update {
                it.copy(
                    phase = MorningHrvPhase.READY,
                    remainingSec = 0,
                    currentHeartRateBpm = if (it.isHrSensorAvailable) it.currentHeartRateBpm else null,
                    isOpticalPpiSession = if (it.isRrStreamAvailable) it.isOpticalPpiSession else false,
                    errorMessageResId = R.string.morning_hrv_error_no_rr,
                    errorMessage = "No RR intervals recorded. Please check heart rate sensor connection."
                )
            }
            return
        }

        val isOptical = beats.any { it.isOpticalPpi }
        val modality = if (isOptical) HrvSensorModality.OPTICAL_PPI else HrvSensorModality.ECG

        val filterResult = artifactFilter.filterBidirectionalBeats(beats)
        val filteredBeats = filterResult.beats
        val artifactRate = filterResult.artifactRatePercent
        val isHighArtifact = artifactRate > ARTIFACT_THRESHOLD_PCT

        val rmssdMs = calculateRmssd(filteredBeats)
        val lnRmssd = if (rmssdMs > 0.0) ln(rmssdMs) else 0.0
        val hrvScore100 = (20.0 * lnRmssd).coerceIn(0.0, 100.0)
        val sdnnMs = calculateSdnn(filteredBeats)

        val normalRrs = filteredBeats.filter { !it.isArtifact }.map { it.rawRrMs }
        val hrSourceRrs = if (normalRrs.isNotEmpty()) normalRrs else filteredBeats.map { it.rawRrMs }
        val meanRr = if (hrSourceRrs.isNotEmpty()) hrSourceRrs.average() else 1000.0
        val restingHrBpm = if (meanRr > 0.0) (60000.0 / meanRr).roundToInt() else 60

        val nowMs = System.currentTimeMillis()
        val dateIso = LocalDate.now().toString()
        val timezoneId = ZoneId.systemDefault().id

        val qualityResult = HrvSignalQualityAnalyzer.analyzeBeats(
            beats = filteredBeats,
            artifactRatePercent = artifactRate,
            rmssdMs = rmssdMs,
            isOpticalPpi = isOptical
        )

        val entry = HrvReadinessEntry(
            timestampMs = nowMs,
            dateIso = dateIso,
            timezoneId = timezoneId,
            restingHrBpm = restingHrBpm,
            rmssdMs = rmssdMs,
            lnRmssd = lnRmssd,
            hrvScore100 = hrvScore100,
            sdnnMs = sdnnMs,
            artifactRatePct = artifactRate,
            durationSec = _uiState.value.durationSec,
            posture = _uiState.value.posture,
            isPrimaryForDay = true,
            sensorModality = modality
        )

        val existingEntries = hrvReadinessRepository.getAllEntries(entry.posture, modality)
        val candidateList = existingEntries.filter { it.dateIso != dateIso } + entry
        val initialResult = HrvReadinessCalculator.calculateReadiness(dateIso, entry.posture, candidateList, modality)

        _uiState.update {
            it.copy(
                phase = MorningHrvPhase.COMPLETED,
                remainingSec = 0,
                artifactRatePct = artifactRate,
                highArtifactWarning = isHighArtifact,
                signalQualityStatus = qualityResult.status,
                signalQualityResult = qualityResult,
                computedEntry = entry,
                readinessResult = initialResult,
                isSaved = false,
                isOpticalPpiSession = isOptical
            )
        }
    }

    /**
     * Persists a standalone morning wellness entry without chest-strap HRV measurements (`REQ-HRV-040`).
     */
    suspend fun saveStandaloneWellness(): Long {
        val state = _uiState.value
        val nowMs = System.currentTimeMillis()
        val dateIso = LocalDate.now().toString()
        val timezoneId = ZoneId.systemDefault().id
        val tagsString = if (state.enableContextTags && state.selectedContextTags.isNotEmpty()) {
            HrvContextTagCodec.encode(state.selectedContextTags, state.effectiveAlcoholPortions)
        } else null

        val entry = HrvReadinessEntry(
            timestampMs = nowMs,
            dateIso = dateIso,
            timezoneId = timezoneId,
            restingHrBpm = null,
            rmssdMs = null,
            lnRmssd = null,
            hrvScore100 = null,
            sdnnMs = null,
            artifactRatePct = null,
            durationSec = null,
            posture = state.posture,
            isPrimaryForDay = true,
            sleepDurationMin = if (state.enableSleepDurationAndQuality) state.sleepDurationMinutes else null,
            sleepQuality1To5 = if (state.enableSleepDurationAndQuality) state.sleepQuality1To5 else null,
            morningEnergy1To5 = if (state.enableMorningEnergy) state.morningEnergy1To5 else null,
            muscleSoreness1To5 = if (state.enableMuscleSoreness) state.muscleSoreness1To5 else null,
            contextTags = tagsString
        )

        val rowId = hrvReadinessRepository.insertEntry(entry)
        if (rowId > 0) {
            _uiState.update {
                it.copy(isWellnessSaved = true)
            }
        }
        return rowId
    }

    /**
     * Persists the computed reading to `HrvReadiness.db` and recalculates baseline readiness (`REQ-PER-032.5`, `REQ-HRV-041`).
     */
    suspend fun saveReading(): Long {
        val baseEntry = _uiState.value.computedEntry ?: return -1L
        val state = _uiState.value
        val tagsString = if (state.enableContextTags && state.selectedContextTags.isNotEmpty()) {
            HrvContextTagCodec.encode(state.selectedContextTags, state.effectiveAlcoholPortions)
        } else null

        val entry = if (state.enableMorningSleepAndWellness) {
            baseEntry.copy(
                sleepDurationMin = if (state.enableSleepDurationAndQuality) state.sleepDurationMinutes else null,
                sleepQuality1To5 = if (state.enableSleepDurationAndQuality) state.sleepQuality1To5 else null,
                morningEnergy1To5 = if (state.enableMorningEnergy) state.morningEnergy1To5 else null,
                muscleSoreness1To5 = if (state.enableMuscleSoreness) state.muscleSoreness1To5 else null,
                contextTags = tagsString
            )
        } else {
            baseEntry
        }

        val rowId = hrvReadinessRepository.insertEntry(entry)
        if (rowId > 0) {
            val updatedResult = hrvReadinessRepository.calculateReadiness(entry.dateIso, entry.posture, entry.sensorModality)
            _uiState.update {
                it.copy(
                    isSaved = true,
                    isWellnessSaved = true,
                    computedEntry = entry,
                    readinessResult = updatedResult
                )
            }
        }
        return rowId
    }

    public override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        cancelRrStalenessWatchdog()
        banalServiceRepository.removeRrBeatListener(rrBeatListener)
    }

    companion object {
        const val ARTIFACT_THRESHOLD_PCT = 5.0
        const val LIVE_ARTIFACT_WARNING_MIN_BEATS = 20
        const val LIVE_ARTIFACT_WARNING_MIN_COUNT = 2
        const val DEFAULT_STABILIZATION_SEC = 15
        const val DURATION_STANDARD_SEC = 60
        const val DURATION_EXTENDED_SEC = 120
        const val RR_STREAM_STALE_TIMEOUT_MS = 5_000L

        /**
         * Computes bias-free rMSSD by excluding successive pairs adjacent to artifacts (`REQ-PER-032.4`, `REQ-MIG-061.2`).
         */
        @JvmStatic
        fun calculateRmssd(beats: List<FilteredRrBeat>): Double {
            return com.atrainingtracker.banalservice.devices.hrv.HrvRmssdCalculator.computeBiasFreeRmssd(
                beats = beats,
                minValidPairs = com.atrainingtracker.banalservice.devices.hrv.HrvRmssdCalculator.RESTING_CHECK_MIN_VALID_PAIRS
            ) ?: 0.0
        }

        /**
         * Computes unbiased sample standard deviation of normal-to-normal intervals (SDNN) (`REQ-PER-032.4`).
         */
        @JvmStatic
        fun calculateSdnn(beats: List<FilteredRrBeat>): Double? {
            val normalRrs = beats.filter { !it.isArtifact }.map { it.rawRrMs }
            if (normalRrs.size < 2) return null
            val mean = normalRrs.average()
            val sumSquaredDiffs = normalRrs.sumOf { (it - mean) * (it - mean) }
            return sqrt(sumSquaredDiffs / (normalRrs.size - 1).toDouble())
        }
    }
}
