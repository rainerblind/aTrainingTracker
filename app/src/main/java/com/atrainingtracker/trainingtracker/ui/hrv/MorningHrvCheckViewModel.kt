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
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.RrBeatListener
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarStreamingLifecycleCoordinator
import com.atrainingtracker.banalservice.devices.hrv.FilteredRrBeat
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.devices.hrv.RrArtifactFilter
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.cloud.healthconnect.HealthConnectHrvImporter
import com.atrainingtracker.trainingtracker.database.hrv.HrvPosture
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessCalculator
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessEntry
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessResult
import com.atrainingtracker.trainingtracker.database.hrv.StructuredHrvTagDetails
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.settings.SleepInputMode
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * ViewModel orchestrating the standardized waking resting HRV measurement protocol (`REQ-PER-032`).
 *
 * Implements strict zero-workout generation (never touches TrackerService or WorkoutSummaries.db),
 * one-shot auto-start on `RR_READY` in full HRV mode (`ATT-10096`), sticky posture preferences,
 * post-hoc centered filtering via [RrArtifactFilter], and SWC readiness persistence.
 */
class MorningHrvCheckViewModel @JvmOverloads constructor(
    application: Application,
    private val banalServiceRepository: BANALServiceRepository = BANALServiceRepository.getInstance(application),
    private val hrvReadinessRepository: HrvReadinessRepository = HrvReadinessRepository.getInstance(application),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val localTimeProvider: () -> LocalTime = { LocalTime.now() },
    private val localDateProvider: () -> LocalDate = { LocalDate.now() }
) : AndroidViewModel(application) {

    private val bufferedBeats = CopyOnWriteArrayList<RrBeatEvent>()
    private val artifactFilter = RrArtifactFilter()
    private val timerJob = AtomicReference<Job?>(null)
    private val rrStalenessJob = AtomicReference<Job?>(null)
    private val rrBeatGeneration = AtomicLong(0L)
    private val hadActiveHrSensorInRepo = AtomicBoolean(false)
    private val isFinalizingMeasurement = AtomicBoolean(false)
    private val isFinishingDone = AtomicBoolean(false)
    private val autoStartConsumed = AtomicBoolean(false)
    private val isTuningConfigLoaded = AtomicBoolean(false)
    private val wellnessHydrationLock = Any()
    private var hasUserEditedSleepQuality = false
    private var hasUserEditedMorningEnergy = false
    private var hasUserEditedMuscleFeel = false
    @Volatile
    private var hydratedStandaloneWellnessEntryId: Long? = null
    private val persistenceMutex = Mutex()
    private val sleepCoordinator: MorningHrvSleepCoordinator
    private val contextTagCoordinator: MorningHrvContextTagCoordinator
    private val extensionCoordinator: MorningHrvExtensionCoordinator
    private val wellnessPersistence = MorningHrvWellnessPersistenceHelper(
        hrvReadinessRepository = hrvReadinessRepository,
        localDateProvider = localDateProvider
    )

    private val _uiState: MutableStateFlow<MorningHrvUiState>
    val uiState: StateFlow<MorningHrvUiState>

    private val _autoSavedEvents = MutableSharedFlow<Unit>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val autoSavedEvents: SharedFlow<Unit> = _autoSavedEvents.asSharedFlow()

    private val _toastMessageResEvents = MutableSharedFlow<Int>(
        replay = 0,
        extraBufferCapacity = TOAST_EVENT_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val toastMessageResEvents: SharedFlow<Int> = _toastMessageResEvents.asSharedFlow()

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
                stabilizationDurationSec = DEFAULT_STABILIZATION_SEC,
                protocolHintDismissed = TrainingApplication.isHrvProtocolHintDismissed()
            )
        )
        uiState = _uiState.asStateFlow()
        sleepCoordinator = MorningHrvSleepCoordinator(
            uiState = _uiState,
            tuningDataStore = tuningDataStore,
            localTimeProvider = localTimeProvider
        )
        contextTagCoordinator = MorningHrvContextTagCoordinator(
            uiState = _uiState,
            hrvReadinessRepository = hrvReadinessRepository,
            localDateProvider = localDateProvider
        )
        extensionCoordinator = MorningHrvExtensionCoordinator(
            uiState = _uiState,
            bufferedBeats = bufferedBeats,
            artifactFilter = artifactFilter,
            hasActiveHrSensorInRepo = { hadActiveHrSensorInRepo.get() },
            onComplete = { recordedDurationSec -> completeMeasurement(recordedDurationSec) },
            onAbortCleanup = { previousState -> cleanupAfterExtensionAbort(previousState) }
        )

        banalServiceRepository.bindToBANALService()
        banalServiceRepository.startSearchingForPairedDevices(DeviceType.HRM)
        banalServiceRepository.addRrBeatListener(rrBeatListener)

        viewModelScope.launch(dispatcher) {
            combine(
                banalServiceRepository.activeSensors,
                banalServiceRepository.allFilteredSensorData
            ) { sensors, sensorDataList ->
                extractRepoHrAvailability(sensors, sensorDataList)
            }.collect { (repoHrAvailable, liveHr) ->
                if (repoHrAvailable) {
                    hadActiveHrSensorInRepo.set(true)
                    _uiState.update { current -> applyRepoHrAvailableState(current, liveHr) }
                } else if (hadActiveHrSensorInRepo.compareAndSet(true, false)) {
                    cancelRrStalenessWatchdog()
                    if (_uiState.value.phase == MorningHrvPhase.EXTENDING) {
                        extensionCoordinator.abortOnSensorDropout(hrSensorStillAvailable = false)
                    } else {
                        _uiState.update { current -> applyRepoHrDisconnectedState(current) }
                    }
                }
            }
        }

        viewModelScope.launch(dispatcher) {
            tuningDataStore.tuningConfigFlow.distinctUntilChanged().collect { config ->
                _uiState.update { current ->
                    current.copy(
                        enableMorningSleepAndWellness = config.enableMorningSleepAndWellness,
                        showMorningCheckOnStartScreen = config.showMorningCheckOnStartScreen,
                        enableSleepDurationAndQuality = config.enableSleepDurationAndQuality,
                        sleepInputMode = config.sleepInputMode,
                        enableMorningEnergy = config.enableMorningEnergy,
                        enableMuscleSoreness = config.enableMuscleSoreness,
                        enableContextTags = config.enableContextTags
                    )
                }
                sleepCoordinator.onTuningConfigUpdated(
                    cutoffHour = config.morningCheckCutoffHour,
                    sleepInputMode = config.sleepInputMode
                )
                isTuningConfigLoaded.set(true)
                tryAutoStartIfEligible()
            }
        }

        sleepCoordinator.launchInitialLoads(viewModelScope, application, dispatcher, ioDispatcher)
        launchTodayWellnessHydration()
        contextTagCoordinator.launchPriorEntryPreload(viewModelScope, ioDispatcher)
        observeEcgBaselineHistory()
        if (TrainingApplication.isHealthConnectHrvImportEnabled()) {
            launchHealthConnectHrvImport(application)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun launchTodayWellnessHydration() {
        viewModelScope.launch(ioDispatcher) {
            try {
                val persisted = selectLatestTodayWellnessEntry(
                    hrvReadinessRepository.getEntriesForDateIso(localDateProvider().toString())
                ) ?: return@launch
                applyHydratedTodayWellnessEntry(persisted)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MorningHrvCheckVM", "Today wellness hydration omitted: ${e.message}")
            }
        }
    }

    private fun applyHydratedTodayWellnessEntry(entry: HrvReadinessEntry) {
        sleepCoordinator.hydrateFromTodayEntry(entry)
        contextTagCoordinator.hydrateFromTodayEntry(entry)
        val isStandalone = entry.isStandaloneWellnessEntry()
        val hydratedMuscleFeel = entry.muscleFeel1To5
        synchronized(wellnessHydrationLock) {
            _uiState.update { current ->
                val bindStandalone = isStandalone &&
                    entry.id > 0L &&
                    current.savedEntryId == null &&
                    current.savedWellnessEntryId == null
                if (bindStandalone) {
                    hydratedStandaloneWellnessEntryId = entry.id
                }
                val markSaved = bindStandalone && !current.hasUserEditedWellness
                current.copy(
                    sleepQuality1To5 = if (!hasUserEditedSleepQuality && entry.sleepQuality1To5 != null) {
                        entry.sleepQuality1To5.coerceIn(MIN_WELLNESS_RATING, MAX_WELLNESS_RATING)
                    } else {
                        current.sleepQuality1To5
                    },
                    morningEnergy1To5 = if (!hasUserEditedMorningEnergy && entry.morningEnergy1To5 != null) {
                        entry.morningEnergy1To5.coerceIn(MIN_WELLNESS_RATING, MAX_WELLNESS_RATING)
                    } else {
                        current.morningEnergy1To5
                    },
                    muscleFeel1To5 = if (!hasUserEditedMuscleFeel && hydratedMuscleFeel != null) {
                        hydratedMuscleFeel
                    } else {
                        current.muscleFeel1To5
                    },
                    savedWellnessEntryId = if (bindStandalone) entry.id else current.savedWellnessEntryId,
                    isWellnessSaved = if (markSaved) true else current.isWellnessSaved
                )
            }
        }
    }

    private fun observeEcgBaselineHistory() {
        viewModelScope.launch(ioDispatcher) {
            hrvReadinessRepository.readinessMutationEvents
                .onStart { emit(Unit) }
                .conflate()
                .collect {
                    refreshEcgBaselineHistory()
                }
        }
    }

    private suspend fun refreshEcgBaselineHistory() {
        val hasEcg = hrvReadinessRepository.hasEcgMorningHrvHistory()
        _uiState.update { current ->
            if (current.hasEcgBaselineHistory == hasEcg) current
            else current.copy(hasEcgBaselineHistory = hasEcg)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun launchHealthConnectHrvImport(application: Application) {
        viewModelScope.launch(ioDispatcher) {
            try {
                HealthConnectHrvImporter.importRecentHrv(
                    context = application,
                    daysBack = HEALTH_CONNECT_IMPORT_DAYS_BACK,
                    repository = hrvReadinessRepository
                )
            } catch (e: Exception) {
                Log.w("MorningHrvCheckVM", "Background Health Connect HRV refresh failed: ${e.message}")
            }
        }
    }

    /** Updates subjective sleep duration in minutes (`REQ-HRV-038`, `REQ-HRV-040`, `REQ-HRV-041`, `REQ-HRV-055.2`). */
    fun setSleepDurationMinutes(minutes: Int) = sleepCoordinator.setSleepDurationMinutes(minutes)

    /** Updates bedtime (`0..1439`), recomputes wrap-around duration, and locks out late prefill (`REQ-HRV-055.2`). */
    fun setSleepBedtimeMinutes(minutes: Int) = sleepCoordinator.setSleepBedtimeMinutes(minutes)

    /** Updates wake-up time (`0..1439`) and recomputes wrap-around duration (`REQ-HRV-055.2`). */
    fun setSleepWakeMinutes(minutes: Int) = sleepCoordinator.setSleepWakeMinutes(minutes)

    /**
     * Dismisses the compact 1-line waking protocol hint and persists the preference (`REQ-PER-032.1`).
     */
    fun dismissProtocolHint() {
        TrainingApplication.setHrvProtocolHintDismissed(true)
        _uiState.update { it.copy(protocolHintDismissed = true) }
    }

    /**
     * Updates subjective sleep quality on a 1-5 scale (`REQ-HRV-038`, `REQ-HRV-040`, `REQ-HRV-041`).
     */
    fun setSleepQuality(quality: Int) = synchronized(wellnessHydrationLock) {
        hasUserEditedSleepQuality = true
        _uiState.update {
            it.copy(
                sleepQuality1To5 = quality.coerceIn(MIN_WELLNESS_RATING, MAX_WELLNESS_RATING),
                hasUserEditedWellness = true,
                isWellnessSaved = false,
                wellnessAutoSavedNoticeResId = null
            )
        }
    }

    /**
     * Updates subjective morning energy / feel on a 1-5 scale (`REQ-HRV-038`, `REQ-HRV-040`, `REQ-HRV-041`).
     */
    fun setMorningEnergy(energy: Int) = synchronized(wellnessHydrationLock) {
        hasUserEditedMorningEnergy = true
        _uiState.update {
            it.copy(
                morningEnergy1To5 = energy.coerceIn(MIN_WELLNESS_RATING, MAX_WELLNESS_RATING),
                hasUserEditedWellness = true,
                isWellnessSaved = false,
                wellnessAutoSavedNoticeResId = null
            )
        }
    }

    /**
     * Updates subjective muscle feel on a 1–5 upward-is-better scale (`1 = Very sore .. 5 = Fresh`)
     * (`REQ-HRV-038`, `REQ-HRV-040`, `REQ-HRV-041`, `ATT-10009`).
     */
    fun setMuscleFeel(feel: Int) = synchronized(wellnessHydrationLock) {
        hasUserEditedMuscleFeel = true
        _uiState.update {
            it.copy(
                muscleFeel1To5 = feel.coerceIn(MIN_WELLNESS_RATING, MAX_WELLNESS_RATING),
                hasUserEditedWellness = true,
                isWellnessSaved = false,
                wellnessAutoSavedNoticeResId = null
            )
        }
    }

    /**
     * Toggles inclusion of a context tag (`REQ-HRV-038`, `REQ-HRV-040`, `REQ-HRV-041`, `REQ-HRV-054`).
     *
     * Selecting `Alcohol` initializes [MorningHrvUiState.alcoholPortions] to `1`; selecting
     * `Injured` or `Sick` carries over the most recent prior day's details when present (otherwise
     * defaulting to `Mild` severity); deselecting clears the tag's structured metadata back to `null`.
     */
    fun toggleContextTag(tag: String) =
        contextTagCoordinator.toggleContextTag(tag, viewModelScope, ioDispatcher)

    /**
     * Updates structured `Injured` or `Sick` metadata (severity, selected body regions/symptoms,
     * and optional short note) while that tag is selected (`REQ-HRV-054`, `ATT-9978`).
     */
    fun updateStructuredTagDetails(tag: String, details: StructuredHrvTagDetails) =
        contextTagCoordinator.updateStructuredTagDetails(tag, details)

    /**
     * Loads persisted context tags and structured `Injured`/`Sick` details directly from an
     * existing [entry] without triggering multi-day carry-over (`REQ-HRV-054`, `ATT-9978`).
     */
    fun loadExistingEntryContextTags(entry: HrvReadinessEntry) =
        contextTagCoordinator.loadExistingEntryContextTags(entry)

    /**
     * Sets the consumed alcohol portion count (`1..4`, where `4` represents `4+`) while the
     * `Alcohol` context tag is selected (`REQ-HRV-041`, `REQ-HRV-054`). Ignored when `Alcohol` is deselected.
     */
    fun setAlcoholPortions(portions: Int) = contextTagCoordinator.setAlcoholPortions(portions)

    @androidx.annotation.VisibleForTesting
    fun setWellnessTogglesForTesting(
        enableMorningSleepAndWellness: Boolean = true,
        enableSleepDurationAndQuality: Boolean = true,
        enableMorningEnergy: Boolean = true,
        enableMuscleSoreness: Boolean = true,
        enableContextTags: Boolean = true,
        showMorningCheckOnStartScreen: Boolean = _uiState.value.showMorningCheckOnStartScreen,
        sleepInputMode: SleepInputMode = _uiState.value.sleepInputMode
    ) {
        _uiState.update {
            it.copy(
                enableMorningSleepAndWellness = enableMorningSleepAndWellness,
                showMorningCheckOnStartScreen = showMorningCheckOnStartScreen,
                enableSleepDurationAndQuality = enableSleepDurationAndQuality,
                sleepInputMode = sleepInputMode,
                enableMorningEnergy = enableMorningEnergy,
                enableMuscleSoreness = enableMuscleSoreness,
                enableContextTags = enableContextTags
            )
        }
        isTuningConfigLoaded.set(true)
    }

    /**
     * Synchronizes route-level [forceFullHrv] override (`REQ-HRV-045`) and evaluates one-shot
     * auto-start eligibility (`ATT-10096`).
     */
    fun setForceFullHrv(forceFullHrv: Boolean) {
        _uiState.update { it.copy(forceFullHrv = forceFullHrv) }
        tryAutoStartIfEligible()
    }

    /**
     * Updates the posture preference and persists it in sticky shared preferences (`REQ-PER-032.2`).
     * Editable throughout `READY` and `STABILIZING`, locking once `MEASURING` starts (`ATT-10096`).
     */
    fun setPosture(posture: HrvPosture) {
        if (isPreMeasurementPhase(_uiState.value.phase)) {
            TrainingApplication.setLastHrvPosture(posture.name)
            _uiState.update { it.copy(posture = posture) }
        }
    }

    /**
     * Configures measurement duration (60s standard vs 120s extended) (`REQ-PER-032.1`).
     * Editable throughout `READY` and `STABILIZING` without resetting stabilization, locking once
     * `MEASURING` starts (`ATT-10096`).
     */
    fun setDurationSec(durationSec: Int) {
        if (isPreMeasurementPhase(_uiState.value.phase)) {
            _uiState.update { it.copy(durationSec = durationSec) }
        }
    }

    private fun isPreMeasurementPhase(phase: MorningHrvPhase): Boolean =
        phase == MorningHrvPhase.READY || phase == MorningHrvPhase.STABILIZING

    /**
     * One-shot auto-start into `STABILIZING` upon first `RR_READY` beat in full HRV mode
     * (`REQ-PER-032.1`, `REQ-HRV-052.1`, `ATT-10096`). Waits for DataStore config hydration
     * (unless `forceFullHrv == true`) so Pure Wellness Mode never falsely auto-starts on Frame 0.
     */
    private fun tryAutoStartIfEligible() {
        val state = _uiState.value
        val canEvaluateMode = isTuningConfigLoaded.get() || state.forceFullHrv
        if (!canEvaluateMode || state.isPureWellnessMode || state.phase != MorningHrvPhase.READY) return
        if (!state.canStartMeasurement) return
        if (autoStartConsumed.compareAndSet(false, true)) {
            startMeasurement()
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
     * Transitions: READY -> STABILIZING -> MEASURING -> [EXTENDING ->] COMPLETED.
     * Guarded against invocation when no compatible HR/HRV sensor is available.
     */
    fun startMeasurement() {
        if (!_uiState.value.canStartMeasurement) {
            return
        }

        autoStartConsumed.set(true)
        timerJob.getAndSet(null)?.cancel()
        bufferedBeats.clear()
        isFinalizingMeasurement.set(false)
        resetRrStalenessWatchdog()

        _uiState.update {
            val startingFreshAfterCompletion = it.phase == MorningHrvPhase.COMPLETED
            it.copy(
                phase = MorningHrvPhase.STABILIZING,
                remainingSec = it.stabilizationDurationSec,
                extensionElapsedSec = 0,
                maxExtensionSec = MAX_EXTENSION_SEC,
                estimatedExtensionRemainingSec = null,
                beatCount = 0,
                artifactRatePct = null,
                highArtifactWarning = false,
                signalQualityStatus = HrvSignalQualityStatus.INSUFFICIENT_DATA,
                signalQualityResult = null,
                computedEntry = null,
                readinessResult = null,
                savedEntryId = null,
                savedWellnessEntryId = if (startingFreshAfterCompletion) null else it.savedWellnessEntryId,
                isSaved = false,
                isAutoSaved = false,
                isWellnessSaved = if (startingFreshAfterCompletion) false else it.isWellnessSaved,
                hasUserEditedWellness = if (startingFreshAfterCompletion) false else it.hasUserEditedWellness,
                wellnessAutoSavedNoticeResId = null,
                errorMessageResId = null,
                errorMessage = null
            )
        }

        syncPolarStreamingLease(MorningHrvPhase.STABILIZING)
        val newJob = viewModelScope.launch(dispatcher, start = CoroutineStart.LAZY) {
            extensionCoordinator.runMeasurementProtocol()
        }
        timerJob.getAndSet(newJob)?.cancel()
        newJob.start()
    }

    /**
     * Immediately finalizes an active adaptive extension (`EXTENDING`) using all beats collected
     * so far and persists the actual recorded duration (`REQ-PER-032.1`, `REQ-PER-032.4`).
     * Guards against cancelling an already in-flight finalization and tracks the manual-finish
     * coroutine in [timerJob] so concurrent cancellation or dropout aborts cancel it cleanly.
     */
    fun finishExtensionNow() {
        val state = _uiState.value
        if (state.phase != MorningHrvPhase.EXTENDING || isFinalizingMeasurement.get()) return
        val actualDurationSec = state.durationSec + state.extensionElapsedSec
        val newJob = viewModelScope.launch(dispatcher, start = CoroutineStart.LAZY) {
            completeMeasurement(recordedDurationSec = actualDurationSec)
        }
        timerJob.getAndSet(newJob)?.cancel()
        newJob.start()
    }

    private fun cleanupAfterExtensionAbort(previousState: MorningHrvUiState) {
        syncPolarStreamingLease(MorningHrvPhase.READY)
        timerJob.getAndSet(null)?.cancel()
        bufferedBeats.clear()
        isFinalizingMeasurement.set(false)
        if (wellnessPersistence.hasUnsavedUserWellnessEdits(previousState)) {
            viewModelScope.launch(dispatcher) {
                autoSaveStandaloneWellnessIfEdited()
            }
        }
    }

    /**
     * Cancels the active measurement and returns to READY state (`REQ-PER-032.1`).
     * Automatically preserves edited Sleep & Wellness inputs as a standalone entry (`REQ-HRV-040`).
     */
    fun cancelMeasurement() {
        val previousState = clearMeasurementStateAtomically(clearPersistedWellnessIfCombined = false)
        if (wellnessPersistence.hasUnsavedUserWellnessEdits(previousState)) {
            viewModelScope.launch(dispatcher) {
                autoSaveStandaloneWellnessIfEdited()
            }
        }
    }

    /**
     * Discards the completed measurement: if an HRV row was auto-saved or manually saved in this
     * session (`savedEntryId != null`), deletes it from `HrvReadiness.db` (recomputing primary flags
     * and emitting `readinessMutationEvents`), preserves user-edited Sleep & Wellness as a standalone
     * entry when `hasUserEditedWellness == true` (`REQ-HRV-040`), and resets UI state to `READY`
     * (`REQ-PER-032.5`).
     */
    suspend fun discardReading(): Boolean = withContext(NonCancellable) {
        var persistedWellnessState: MorningHrvUiState? = null
        val deleted = persistenceMutex.withLock {
            val previousState = clearMeasurementStateAtomically(clearPersistedWellnessIfCombined = true)
            val idToDelete = previousState.savedEntryId
            val wasDeleted = if (idToDelete != null) hrvReadinessRepository.deleteEntry(idToDelete) else false
            val isHydratedStandalone = idToDelete != null && hydratedStandaloneWellnessEntryId == idToDelete
            if (wellnessPersistence.shouldPreserveWellnessOnDiscard(previousState, idToDelete, isHydratedStandalone)) {
                persistedWellnessState = persistResilientStandaloneWellnessLocked(
                    sourceState = previousState,
                    existingRowId = if (idToDelete != null) null else previousState.savedWellnessEntryId
                )
            }
            wasDeleted
        }
        persistedWellnessState?.let { persistLastSleepTimesOnIo(it) }
        deleted
    }

    /** ViewModel-owned UI trigger for discarding a reading without losing SQLite deletes on nav/rotation. */
    fun onDiscardClicked() {
        viewModelScope.launch(dispatcher) { discardReading() }
    }

    /** ViewModel-owned UI trigger for manually saving a reading and emitting confirmation toast. */
    fun onSaveClicked() {
        viewModelScope.launch(dispatcher) {
            if (saveReading() > 0) _toastMessageResEvents.tryEmit(R.string.morning_hrv_saved_toast)
        }
    }

    /** ViewModel-owned UI trigger for saving morning wellness and emitting confirmation toast. */
    fun onSaveStandaloneWellnessClicked() {
        viewModelScope.launch(dispatcher) {
            if (saveStandaloneWellness() > 0) _toastMessageResEvents.tryEmit(R.string.morning_hrv_wellness_saved_toast)
        }
    }

    /**
     * ViewModel-owned UI trigger for the pinned `COMPLETED` `Done` CTA (`REQ-PER-032.1`, `REQ-PER-032.5`).
     *
     * Flushes any unsaved post-completion Sleep & Wellness edits in-place via [saveStandaloneWellness]
     * before invoking [onFinished] on the main dispatcher, guarding against double-taps while persistence
     * is in flight. When no unsaved wellness edits exist, invokes [onFinished] immediately.
     */
    fun onDoneClicked(onFinished: () -> Unit) {
        if (!isFinishingDone.compareAndSet(false, true)) return
        if (!wellnessPersistence.hasUnsavedUserWellnessEdits(_uiState.value)) {
            isFinishingDone.set(false)
            onFinished()
        } else {
            viewModelScope.launch(dispatcher) {
                try {
                    if (saveStandaloneWellness() > 0L) {
                        _toastMessageResEvents.tryEmit(R.string.morning_hrv_wellness_saved_toast)
                    }
                    withContext(Dispatchers.Main.immediate) {
                        onFinished()
                    }
                } finally {
                    isFinishingDone.set(false)
                }
            }
        }
    }

    /**
     * Resets the screen state back to READY after completion or discard, deleting any persisted
     * session HRV row asynchronously and preserving user-edited wellness (`REQ-PER-032.5`, `REQ-HRV-040`).
     */
    fun resetMeasurement() {
        val previousState = clearMeasurementStateAtomically(clearPersistedWellnessIfCombined = true)
        val idToDelete = previousState.savedEntryId
        val isHydratedStandalone = idToDelete != null && hydratedStandaloneWellnessEntryId == idToDelete
        val preserveWellness = wellnessPersistence.shouldPreserveWellnessOnDiscard(
            previousState = previousState,
            idToDelete = idToDelete,
            isHydratedStandaloneRow = isHydratedStandalone
        )
        if (idToDelete != null || preserveWellness) {
            viewModelScope.launch(dispatcher) {
                executeResetPersistence(previousState, idToDelete, preserveWellness)
            }
        }
    }

    private suspend fun executeResetPersistence(
        previousState: MorningHrvUiState,
        idToDelete: Long?,
        preserveWellness: Boolean
    ) = withContext(NonCancellable) {
        var persistedWellnessState: MorningHrvUiState? = null
        persistenceMutex.withLock {
            if (idToDelete != null) hrvReadinessRepository.deleteEntry(idToDelete)
            if (preserveWellness) {
                persistedWellnessState = persistResilientStandaloneWellnessLocked(
                    sourceState = previousState,
                    existingRowId = if (idToDelete != null) null else previousState.savedWellnessEntryId
                )
            }
        }
        persistedWellnessState?.let { persistLastSleepTimesOnIo(it) }
    }

    private fun clearMeasurementStateAtomically(
        clearPersistedWellnessIfCombined: Boolean
    ): MorningHrvUiState {
        timerJob.getAndSet(null)?.cancel()
        bufferedBeats.clear()
        isFinalizingMeasurement.set(false)
        if (!_uiState.value.isRrStreamAvailable) {
            cancelRrStalenessWatchdog()
        }
        syncPolarStreamingLease(MorningHrvPhase.READY)
        return _uiState.getAndUpdate { current ->
            buildClearedMeasurementState(current, clearPersistedWellnessIfCombined)
        }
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
        if (_uiState.value.phase == MorningHrvPhase.EXTENDING) {
            extensionCoordinator.abortOnSensorDropout(hrSensorStillAvailable = hadActiveHrSensorInRepo.get())
            return
        }
        _uiState.update { current ->
            buildStaleRrUiState(current, hasActiveHrSensor = hadActiveHrSensorInRepo.get())
        }
    }

    /**
     * Handles real-time RR beat events from [banalServiceRepository]
     * (`REQ-PER-032.3`, `REQ-HRV-049.2`, `REQ-HRV-052.1`).
     */
    fun handleRrBeat(event: RrBeatEvent) {
        val hasValidRrMs = event.rrMs > 0.0 && event.rrMs.isFinite()
        val hr = if (hasValidRrMs) (MS_PER_MINUTE / event.rrMs).roundToInt() else null
        val hasValidLiveBeat = hasValidRrMs && event.artifactFlag != RrBeatEvent.ARTIFACT_GAP

        if (hasValidLiveBeat) {
            resetRrStalenessWatchdog()
        }

        when (_uiState.value.phase) {
            MorningHrvPhase.MEASURING -> extensionCoordinator.handleMeasuringRrBeat(event, hr, hasValidLiveBeat)
            MorningHrvPhase.EXTENDING -> extensionCoordinator.handleExtendingRrBeat(event, hr, hasValidLiveBeat)
            else -> if (hasValidLiveBeat) {
                _uiState.update {
                    it.copy(
                        currentHeartRateBpm = hr,
                        isOpticalPpiSession = event.isOpticalPpi,
                        isHrSensorAvailable = true,
                        isRrStreamAvailable = true
                    )
                }
                tryAutoStartIfEligible()
            }
        }
    }

    /**
     * Post-hoc full-window centered filtering and readiness calculation
     * (`REQ-PER-032.4`, `REQ-PER-032.5`, `REQ-HRV-049.2`).
     */
    suspend fun completeMeasurement(
        recordedDurationSec: Int = _uiState.value.durationSec + _uiState.value.extensionElapsedSec
    ) {
        val entryPhase = _uiState.value.phase
        val isActivePhase = entryPhase == MorningHrvPhase.MEASURING || entryPhase == MorningHrvPhase.EXTENDING
        if (!isActivePhase || !isFinalizingMeasurement.compareAndSet(false, true)) return
        try {
            val beats = bufferedBeats.toList()
            if (beats.isEmpty()) {
                _uiState.update {
                    it.copy(
                        phase = MorningHrvPhase.READY,
                        remainingSec = 0,
                        extensionElapsedSec = 0,
                        estimatedExtensionRemainingSec = null,
                        currentHeartRateBpm = if (it.isHrSensorAvailable) it.currentHeartRateBpm else null,
                        isOpticalPpiSession = if (it.isRrStreamAvailable) it.isOpticalPpiSession else false,
                        errorMessageResId = R.string.morning_hrv_error_no_rr,
                        errorMessage = "No RR intervals recorded. Please check heart rate sensor connection."
                    )
                }
                autoSaveStandaloneWellnessIfEdited()
            } else {
                val analysis = wellnessPersistence.analyzeCompletedBeats(
                    beats = beats,
                    artifactFilter = artifactFilter,
                    durationSec = recordedDurationSec,
                    posture = _uiState.value.posture
                )
                if (canAutoSaveCompletedReading(
                        analysis.isHighArtifact,
                        analysis.qualityResult.status,
                        analysis.rmssdMs
                    )
                ) {
                    autoSaveCompletedMeasurement(analysis)
                } else {
                    publishUnsavedCompletedState(analysis)
                }
            }
        } finally {
            isFinalizingMeasurement.set(false)
            syncPolarStreamingLease(_uiState.value.phase)
        }
    }

    private suspend fun autoSaveCompletedMeasurement(
        analysis: CompletedHrvAnalysis
    ) = withContext(NonCancellable) {
        var sleepStateToPersist: MorningHrvUiState? = null
        var shouldFallbackUnsaved = false
        persistenceMutex.withLock {
            val currentState = _uiState.value
            if (currentState.phase != MorningHrvPhase.MEASURING &&
                currentState.phase != MorningHrvPhase.EXTENDING
            ) return@withLock
            val outcome = wellnessPersistence.persistHrvMeasurementLocked(analysis.entry, currentState)
            if (outcome != null) {
                sleepStateToPersist = publishAutoSavedOutcomeLocked(analysis, currentState, outcome)
            } else {
                shouldFallbackUnsaved = true
            }
        }
        sleepStateToPersist?.let { persistLastSleepTimesOnIo(it) }
        if (shouldFallbackUnsaved) publishUnsavedCompletedState(analysis)
    }

    private suspend fun publishAutoSavedOutcomeLocked(
        analysis: CompletedHrvAnalysis,
        currentState: MorningHrvUiState,
        outcome: HrvPersistOutcome
    ): MorningHrvUiState? {
        val persisted = outcome.entry
        val readiness = hrvReadinessRepository.calculateReadiness(
            persisted.dateIso,
            persisted.posture,
            persisted.sensorModality
        )
        val wellnessPersisted = currentState.isWellnessSaved || outcome.mergedUserWellness
        _uiState.update { current ->
            buildAutoSavedCompletedState(current, analysis, persisted, readiness, wellnessPersisted)
        }
        _autoSavedEvents.tryEmit(Unit)
        _toastMessageResEvents.tryEmit(
            if (outcome.mergedUserWellness) R.string.morning_hrv_and_wellness_auto_saved_toast
            else R.string.morning_hrv_auto_saved_toast
        )
        return if (outcome.mergedUserWellness) currentState else null
    }

    private fun canAutoSaveCompletedReading(
        isHighArtifact: Boolean,
        qualityStatus: HrvSignalQualityStatus,
        rmssdMs: Double
    ): Boolean = !isHighArtifact &&
        qualityStatus == HrvSignalQualityStatus.VALID &&
        rmssdMs > 0.0

    private suspend fun publishUnsavedCompletedState(analysis: CompletedHrvAnalysis) {
        val currentPhase = _uiState.value.phase
        if (currentPhase != MorningHrvPhase.MEASURING && currentPhase != MorningHrvPhase.EXTENDING) {
            return
        }
        val entry = analysis.entry
        val existingEntries = hrvReadinessRepository.getAllEntries(entry.posture, analysis.modality)
        val candidateList = existingEntries.filter { it.dateIso != analysis.dateIso } + entry
        val initialResult = HrvReadinessCalculator.calculateReadiness(
            analysis.dateIso,
            entry.posture,
            candidateList,
            analysis.modality
        )
        _uiState.update { current ->
            buildUnsavedCompletedState(current, analysis, initialResult)
        }
        autoSaveStandaloneWellnessIfEdited()
    }

    private suspend fun autoSaveStandaloneWellnessIfEdited() = withContext(NonCancellable) {
        var persistedState: MorningHrvUiState? = null
        persistenceMutex.withLock {
            val current = _uiState.value
            if (!wellnessPersistence.hasUnsavedUserWellnessEdits(current)) return@withLock
            persistedState = persistResilientStandaloneWellnessLocked(
                sourceState = current,
                existingRowId = current.savedEntryId ?: current.savedWellnessEntryId
            )
        }
        persistedState?.let { persistLastSleepTimesOnIo(it) }
    }

    private suspend fun persistResilientStandaloneWellnessLocked(
        sourceState: MorningHrvUiState,
        existingRowId: Long?
    ): MorningHrvUiState? {
        val outcome = wellnessPersistence.persistStandaloneWellnessLocked(
            state = sourceState,
            existingRowId = existingRowId,
            isPrimaryForDay = false
        )
        if (outcome.rowId <= 0L) return null
        if (existingRowId == null && hydratedStandaloneWellnessEntryId != null) {
            hydratedStandaloneWellnessEntryId = outcome.rowId
        }
        _uiState.update { current ->
            current.copy(
                isWellnessSaved = true,
                savedWellnessEntryId = outcome.rowId,
                wellnessAutoSavedNoticeResId = R.string.morning_hrv_wellness_auto_saved_banner
            )
        }
        _toastMessageResEvents.tryEmit(R.string.morning_hrv_wellness_saved_toast)
        return sourceState
    }

    private suspend fun persistLastSleepTimesOnIo(state: MorningHrvUiState) {
        withContext(ioDispatcher) {
            sleepCoordinator.persistLastSleepTimesIfApplicable(state)
        }
    }

    /**
     * Persists morning wellness inputs: merges in-place via `updateEntry` into an existing session
     * HRV or wellness row (`savedEntryId ?: savedWellnessEntryId`) with zero duplicates (`REQ-HRV-041`),
     * or inserts a standalone no-strap wellness row (`REQ-HRV-040`).
     */
    suspend fun saveStandaloneWellness(): Long = withContext(NonCancellable) {
        var persistedState: MorningHrvUiState? = null
        val savedRowId = persistenceMutex.withLock {
            val state = _uiState.value
            val existingRowId = state.savedEntryId ?: state.savedWellnessEntryId
            val outcome = wellnessPersistence.persistStandaloneWellnessLocked(
                state = state,
                existingRowId = existingRowId,
                isPrimaryForDay = true
            )
            if (outcome.rowId > 0L) {
                persistedState = state
                _uiState.update { current ->
                    val updatedEntry = if (current.savedEntryId == outcome.rowId && outcome.mergedEntry != null) {
                        outcome.mergedEntry
                    } else {
                        current.computedEntry
                    }
                    current.copy(
                        isWellnessSaved = true,
                        savedWellnessEntryId = outcome.rowId,
                        wellnessAutoSavedNoticeResId = null,
                        computedEntry = updatedEntry
                    )
                }
            }
            outcome.rowId
        }
        persistedState?.let { persistLastSleepTimesOnIo(it) }
        savedRowId
    }

    /**
     * Explicitly persists a non-auto-saved (e.g. poor-quality) reading to `HrvReadiness.db` with
     * subjective wellness columns left `null` (or merged into an earlier session
     * `savedWellnessEntryId` / user-edited wellness), recalculates baseline readiness, and returns
     * the persisted row ID idempotently (`REQ-PER-032.5`, `REQ-TRK-068.3`).
     */
    suspend fun saveReading(): Long = withContext(NonCancellable) {
        var sleepStateToPersist: MorningHrvUiState? = null
        val savedId = persistenceMutex.withLock {
            val state = _uiState.value
            state.savedEntryId?.let { return@withLock it }
            val baseEntry = state.computedEntry ?: return@withLock -1L

            val outcome = wellnessPersistence.persistHrvMeasurementLocked(baseEntry, state)
                ?: return@withLock -1L
            val persisted = outcome.entry
            val updatedResult = hrvReadinessRepository.calculateReadiness(
                persisted.dateIso,
                persisted.posture,
                persisted.sensorModality
            )
            val wellnessPersisted = state.isWellnessSaved || outcome.mergedUserWellness
            _uiState.update {
                it.copy(
                    isSaved = true,
                    isAutoSaved = false,
                    savedEntryId = persisted.id,
                    savedWellnessEntryId = if (wellnessPersisted) persisted.id else it.savedWellnessEntryId,
                    isWellnessSaved = wellnessPersisted,
                    computedEntry = persisted,
                    readinessResult = updatedResult
                )
            }
            if (outcome.mergedUserWellness) {
                sleepStateToPersist = state
            }
            persisted.id
        }
        sleepStateToPersist?.let { persistLastSleepTimesOnIo(it) }
        savedId
    }

    private fun syncPolarStreamingLease(phase: MorningHrvPhase) {
        val active = phase == MorningHrvPhase.STABILIZING ||
            phase == MorningHrvPhase.MEASURING ||
            phase == MorningHrvPhase.EXTENDING
        PolarStreamingLifecycleCoordinator.setConsumerLeaseActive(this, active)
    }

    public override fun onCleared() {
        super.onCleared()
        PolarStreamingLifecycleCoordinator.releaseConsumerLease(this)
        timerJob.getAndSet(null)?.cancel()
        cancelRrStalenessWatchdog()
        banalServiceRepository.removeRrBeatListener(rrBeatListener)
        banalServiceRepository.unbindFromBANALService()
        if (TrainingApplication.getTrackingMode() == TrackingMode.READY) {
            banalServiceRepository.clearUserSelectedSportType()
        }
    }

    companion object {
        const val ARTIFACT_THRESHOLD_PCT = 5.0
        const val EXTENSION_TARGET_ARTIFACT_PCT = 4.0
        const val MAX_EXTENSION_SEC = 60
        const val LIVE_ARTIFACT_WARNING_MIN_BEATS = 20
        const val LIVE_ARTIFACT_WARNING_MIN_COUNT = 2
        const val DEFAULT_STABILIZATION_SEC = 15
        const val DURATION_STANDARD_SEC = 60
        const val DURATION_EXTENDED_SEC = 120
        const val RR_STREAM_STALE_TIMEOUT_MS = 5_000L
        const val MIN_WELLNESS_RATING = 1
        const val MAX_WELLNESS_RATING = 5
        private const val HEALTH_CONNECT_IMPORT_DAYS_BACK = 14
        private const val MS_PER_MINUTE = 60000.0
        private const val TOAST_EVENT_BUFFER_CAPACITY = 4

        internal val DISCARD_RECOMMENDED_STATUSES = setOf(
            HrvSignalQualityStatus.SMOOTHED_STREAM,
            HrvSignalQualityStatus.QUANTIZED_SYNTHETIC,
            HrvSignalQualityStatus.HIGH_ARTIFACTS
        )

        /**
         * Computes bias-free rMSSD by excluding successive pairs adjacent to artifacts
         * (`REQ-PER-032.4`, `REQ-MIG-061.2`).
         */
        @JvmStatic
        fun calculateRmssd(beats: List<FilteredRrBeat>): Double {
            val minPairs = com.atrainingtracker.banalservice.devices.hrv.HrvRmssdCalculator
                .RESTING_CHECK_MIN_VALID_PAIRS
            return com.atrainingtracker.banalservice.devices.hrv.HrvRmssdCalculator
                .computeBiasFreeRmssd(beats = beats, minValidPairs = minPairs) ?: 0.0
        }

        /**
         * Computes unbiased sample standard deviation of normal-to-normal intervals (SDNN) (`REQ-PER-032.4`).
         */
        @JvmStatic
        fun calculateSdnn(beats: List<FilteredRrBeat>): Double? =
            MorningHrvWellnessPersistenceHelper.computeSampleSdnn(beats)
    }
}

private fun extractRepoHrAvailability(
    sensors: Set<SensorType>,
    sensorDataList: List<FilteredSensorData<*>>
): Pair<Boolean, Int?> {
    val hasRepoHrSensor = SensorType.HR in sensors || SensorType.RR_INTERVAL in sensors
    val liveHr = (
        sensorDataList.firstOrNull {
            it.sensorType == SensorType.HR && it.deviceName == null
        }?.value as? Number
            ?: sensorDataList.firstOrNull {
                it.sensorType == SensorType.HR
            }?.value as? Number
        )?.toInt()?.takeIf { it > 0 }
    return Pair(hasRepoHrSensor || liveHr != null, liveHr)
}

private fun applyRepoHrAvailableState(current: MorningHrvUiState, liveHr: Int?): MorningHrvUiState {
    val updatedHr = if (!current.isRrStreamAvailable && liveHr != null) {
        liveHr
    } else {
        current.currentHeartRateBpm ?: liveHr
    }
    return current.copy(isHrSensorAvailable = true, currentHeartRateBpm = updatedHr)
}

private fun applyRepoHrDisconnectedState(current: MorningHrvUiState): MorningHrvUiState =
    if (current.phase == MorningHrvPhase.READY) {
        current.copy(
            isHrSensorAvailable = false,
            isRrStreamAvailable = false,
            currentHeartRateBpm = null,
            isOpticalPpiSession = false
        )
    } else {
        current.copy(isHrSensorAvailable = false, isRrStreamAvailable = false)
    }

private fun buildClearedMeasurementState(
    current: MorningHrvUiState,
    clearPersistedWellnessIfCombined: Boolean
): MorningHrvUiState {
    val deletingCombinedRow = clearPersistedWellnessIfCombined && current.savedEntryId != null
    return current.copy(
        phase = MorningHrvPhase.READY,
        remainingSec = 0,
        extensionElapsedSec = 0,
        estimatedExtensionRemainingSec = null,
        beatCount = 0,
        artifactRatePct = null,
        highArtifactWarning = false,
        currentHeartRateBpm = if (current.isHrSensorAvailable) current.currentHeartRateBpm else null,
        isOpticalPpiSession = if (current.isRrStreamAvailable) current.isOpticalPpiSession else false,
        signalQualityStatus = HrvSignalQualityStatus.INSUFFICIENT_DATA,
        signalQualityResult = null,
        computedEntry = null,
        readinessResult = null,
        savedEntryId = null,
        savedWellnessEntryId = if (deletingCombinedRow) null else current.savedWellnessEntryId,
        isSaved = false,
        isAutoSaved = false,
        isWellnessSaved = if (deletingCombinedRow) false else current.isWellnessSaved,
        wellnessAutoSavedNoticeResId = null,
        errorMessageResId = null,
        errorMessage = null
    )
}

private fun buildStaleRrUiState(current: MorningHrvUiState, hasActiveHrSensor: Boolean): MorningHrvUiState =
    when (current.phase) {
        MorningHrvPhase.READY -> {
            if (hasActiveHrSensor) {
                current.copy(isRrStreamAvailable = false, isOpticalPpiSession = false)
            } else {
                current.copy(
                    isHrSensorAvailable = false,
                    isRrStreamAvailable = false,
                    currentHeartRateBpm = null,
                    isOpticalPpiSession = false
                )
            }
        }
        MorningHrvPhase.STABILIZING,
        MorningHrvPhase.MEASURING,
        MorningHrvPhase.EXTENDING,
        MorningHrvPhase.COMPLETED -> current.copy(isRrStreamAvailable = false)
    }

private fun buildAutoSavedCompletedState(
    current: MorningHrvUiState,
    analysis: CompletedHrvAnalysis,
    persisted: HrvReadinessEntry,
    readiness: HrvReadinessResult,
    wellnessPersisted: Boolean
): MorningHrvUiState = current.copy(
    phase = MorningHrvPhase.COMPLETED,
    remainingSec = 0,
    extensionElapsedSec = 0,
    estimatedExtensionRemainingSec = null,
    artifactRatePct = analysis.artifactRate,
    highArtifactWarning = analysis.isHighArtifact,
    signalQualityStatus = analysis.qualityResult.status,
    signalQualityResult = analysis.qualityResult,
    computedEntry = persisted,
    readinessResult = readiness,
    savedEntryId = persisted.id,
    savedWellnessEntryId = if (wellnessPersisted) persisted.id else current.savedWellnessEntryId,
    isSaved = true,
    isAutoSaved = true,
    isWellnessSaved = wellnessPersisted,
    wellnessAutoSavedNoticeResId = null,
    isOpticalPpiSession = analysis.isOptical
)

private fun buildUnsavedCompletedState(
    current: MorningHrvUiState,
    analysis: CompletedHrvAnalysis,
    initialResult: HrvReadinessResult
): MorningHrvUiState =
    if (current.phase != MorningHrvPhase.MEASURING && current.phase != MorningHrvPhase.EXTENDING) {
        current
    } else {
        current.copy(
            phase = MorningHrvPhase.COMPLETED,
            remainingSec = 0,
            extensionElapsedSec = 0,
            estimatedExtensionRemainingSec = null,
            artifactRatePct = analysis.artifactRate,
            highArtifactWarning = analysis.isHighArtifact,
            signalQualityStatus = analysis.qualityResult.status,
            signalQualityResult = analysis.qualityResult,
            computedEntry = analysis.entry,
            readinessResult = initialResult,
            savedEntryId = null,
            isSaved = false,
            isAutoSaved = false,
            isOpticalPpiSession = analysis.isOptical
        )
    }

private fun selectLatestTodayWellnessEntry(entries: List<HrvReadinessEntry>): HrvReadinessEntry? =
    entries
        .filter { it.hasAnyWellnessData() }
        .sortedWith(
            compareByDescending<HrvReadinessEntry> { it.timestampMs }
                .thenByDescending { it.id }
        )
        .firstOrNull()

private fun HrvReadinessEntry.hasAnyWellnessData(): Boolean =
    sleepDurationMin != null ||
        sleepBedtimeMin != null ||
        sleepWakeMin != null ||
        sleepQuality1To5 != null ||
        morningEnergy1To5 != null ||
        muscleSoreness1To5 != null ||
        !contextTags.isNullOrBlank()

private fun HrvReadinessEntry.isStandaloneWellnessEntry(): Boolean =
    rmssdMs == null && lnRmssd == null && restingHrBpm == null && hrvScore100 == null
