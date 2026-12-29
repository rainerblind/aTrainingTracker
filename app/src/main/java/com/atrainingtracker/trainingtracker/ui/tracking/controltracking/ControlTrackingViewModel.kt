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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.helpers.UIHelper
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.helpers.ProcessExitReasonHelper
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.repositories.safeBooleanStateFlow
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicBoolean


// Data class to represent a remote device
data class RemoteDeviceUIData(
    val id: Long,
    val deviceType: DeviceType,
    val name: String,
    val iconRes: Int
)

// Sealed class for navigation destinations
sealed class ControlNavigation {
    data class ToEditDevice(val deviceId: Long, val deviceType: DeviceType) : ControlNavigation()
    data object ShowRecoveryDialog : ControlNavigation()
}

class ControlTrackingViewModel @JvmOverloads constructor(
    private val application: Application,
    private val reconciliationManager: SensorQuotaReconciliationManager = SensorQuotaReconciliationManager.getInstance(application),
    private val tuningPreferencesDataStore: TuningPreferencesDataStore = TuningPreferencesDataStore.getInstance(application),
    private val hrvReadinessRepository: HrvReadinessRepository = HrvReadinessRepository.getInstance(application),
    private val timeProvider: () -> LocalTime = { LocalTime.now() },
    private val dateProvider: () -> LocalDate = { LocalDate.now() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val killReasonResolver: (Context) -> ProcessExitReasonHelper.KillDiagnosis =
        ProcessExitReasonHelper::resolveKillReason
) : ViewModel() {

    private data class PairedSensorSeed(
        val hasRemote: Boolean,
        val hasBluetooth: Boolean,
        val hasLocation: Boolean,
        val hasHeartRate: Boolean
    )

    companion object {
        val DEBUG = com.atrainingtracker.BuildConfig.DEBUG
        val TAG = "ControlTrackingViewModel"
        private const val MIN_BOUNDARY_DELAY_MS = 1_000L
        private const val MAX_BOUNDARY_DELAY_MS = 3_600_000L
        private const val NANOS_PER_HOUR = 3_600_000_000_000L
        private const val NANOS_PER_MINUTE = 60_000_000_000L
        private const val NANOS_PER_SECOND = 1_000_000_000L
        private const val NANOS_PER_MILLI = 1_000_000L

        /**
         * Computes the delay until the next whole local hour boundary, clamped to
         * `[1_000 ms, 3_600_000 ms]` so sub-second clock jitter, DST transitions, or fixed test clocks
         * never spin a zero-delay loop (`ATT-9764` / `REQ-UI-525.4`).
         */
        @VisibleForTesting
        internal fun computeDelayToNextHourMillis(now: LocalTime): Long {
            val nanosIntoHour =
                now.minute * NANOS_PER_MINUTE +
                    now.second * NANOS_PER_SECOND +
                    now.nano
            val nanosUntilNextHour = NANOS_PER_HOUR - nanosIntoHour
            val millisUntilNextHour = (nanosUntilNextHour + NANOS_PER_MILLI - 1L) / NANOS_PER_MILLI
            return millisUntilNextHour.coerceIn(MIN_BOUNDARY_DELAY_MS, MAX_BOUNDARY_DELAY_MS)
        }
    }

    val banalServiceRepository = BANALServiceRepository.getInstance(application)
    private val devicesRepository = DeviceDataRepository.getInstance(application)
    private val sportTypesRepository get() = SportTypesRepository.getInstance(application)
    private val workoutRepository by lazy { WorkoutRepository.getInstance(application) }

    // A channel for one-time events (like clicking a button to navigate)
    private val _navigationEvent = Channel<ControlNavigation>(Channel.BUFFERED)
    val navigationEvent: Flow<ControlNavigation> = _navigationEvent.receiveAsFlow()

    val trackingMode = banalServiceRepository.trackingMode
    val activeSensors = banalServiceRepository.activeSensors

    /**************************************************
     * Control Sport Type
     */
    val bSportType = banalServiceRepository.bSportType
    val isUserSportLocked = banalServiceRepository.isUserSportLocked
    val activeSportTypeId: StateFlow<Long?> = banalServiceRepository.activeSportTypeId
    val explicitUserSportTypeId: StateFlow<Long?> = banalServiceRepository.explicitUserSportTypeId

    /**
     * Reactive active non-placeholder sport types grouped by base [BSportType] (`BIKE`, `RUN`, `UNKNOWN`),
     * refreshed off-Main on [SportTypesRepository.sportTypesChanged] so icon-anchored dropdown menus open
     * immediately without async lookup lag on any tapped base icon (`REQ-TRK-104.1`, `ATT-10557`).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val subSportsByBaseSport: StateFlow<Map<BSportType, List<SimpleSportTypeInfo>>> =
        SportTypesRepository.sportTypesChanged
            .onStart { emit(Unit) }
            .mapLatest {
                runCatchingCancellable {
                    withContext(ioDispatcher) {
                        listOf(BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN).associateWith { base ->
                            sportTypesRepository.getSportTypesForBaseSport(base)
                        }
                    }
                }.getOrDefault(emptyMap())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyMap()
            )

    /**
     * Reactive active non-placeholder sub-sports belonging to the current [bSportType], derived
     * from [subSportsByBaseSport] (`REQ-TRK-104.1`).
     */
    val availableSubSports: StateFlow<List<SimpleSportTypeInfo>> = combine(
        bSportType,
        subSportsByBaseSport
    ) { sport, byBase ->
        if (sport == BSportType.CONFLICT) emptyList() else byBase[sport].orEmpty()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun setSport(bSportType: BSportType) {
        val currentLocked = banalServiceRepository.isUserSportLocked.value
        val currentUserSport = banalServiceRepository.getUserSelectedBSportType()
        val hasExplicitDetailed = (banalServiceRepository.explicitUserSportTypeId.value ?: 0L) > 0L
        if (currentLocked && currentUserSport == bSportType && !hasExplicitDetailed) {
            banalServiceRepository.clearUserSelectedSportType()
        } else {
            banalServiceRepository.setUserSelectedSportType(bSportType)
        }
    }

    /**
     * Locks an explicit detailed [sportTypeId], or re-tapping the currently locked detailed sport
     * clears back to base-only selection for the active [bSportType] (`REQ-TRK-104.2`).
     */
    fun selectDetailedSport(sportTypeId: Long) {
        if (banalServiceRepository.explicitUserSportTypeId.value == sportTypeId) {
            banalServiceRepository.setUserSelectedSportType(bSportType.value)
        } else {
            banalServiceRepository.setUserSelectedSportTypeId(sportTypeId)
        }
    }

    /**
     * Triggers lazy location device initialization after runtime permission grant (`REQ-STB-040.4`).
     */
    fun checkOrInitializeLocationDevices() {
        banalServiceRepository.checkOrInitializeLocationDevices()
    }

    /*
     * Remote devices
     */
    // 1. Repository StateFlow (Single Source of Truth)
    private val allDevicesFromDb = devicesRepository.allDevices
    private val _pairedSensorSeed = MutableStateFlow<PairedSensorSeed?>(null)
    private val startCheckInFlight = AtomicBoolean(false)
    private val recoveryResumeInFlight = AtomicBoolean(false)
    private val _fallbackRecoveryDiagnosis = MutableStateFlow<ProcessExitReasonHelper.KillDiagnosis?>(null)
    val fallbackRecoveryDiagnosis: StateFlow<ProcessExitReasonHelper.KillDiagnosis?> =
        _fallbackRecoveryDiagnosis.asStateFlow()
    private var fallbackDiagnosisJob: Job? = null

    /**
     * Emits true if at least one real, paired remote sensor (ANT+ or Bluetooth LE with isPaired == true)
     * exists in the database, false otherwise (`REQ-UI-259`, `REQ-STB-040.4`).
     * Seeded asynchronously on [ioDispatcher] with empty-list fallback so cold start never clobbers true.
     */
    val hasPairedRemoteDevices: StateFlow<Boolean> = combine(allDevicesFromDb, _pairedSensorSeed) { devices, seed ->
        if (devices.isNotEmpty()) {
            devices.any { it.isPaired && (it.protocol == Protocol.ANT_PLUS || it.protocol == Protocol.BLUETOOTH_LE) }
        } else {
            seed?.hasRemote ?: false
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    /**
     * Emits `true` if at least one paired Bluetooth LE remote device
     * exists in the database, false otherwise (`ATT-3998` / `REQ-PRI-006`, `REQ-STB-040.4`).
     */
    val hasPairedBluetoothSensors: StateFlow<Boolean> = combine(allDevicesFromDb, _pairedSensorSeed) { devices, seed ->
        if (devices.isNotEmpty()) {
            devices.any { it.isPaired && it.protocol == Protocol.BLUETOOTH_LE }
        } else {
            seed?.hasBluetooth ?: false
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    /**
     * Emits `true` if at least one smartphone GPS or Google Fused location device is paired
     * (`REQ-PRI-007` / `ATT-9638`, `REQ-STB-040.4`). Conservative `true` default until DB seed loads.
     */
    val hasPairedLocationSensors: StateFlow<Boolean> = combine(allDevicesFromDb, _pairedSensorSeed) { devices, seed ->
        if (devices.isNotEmpty()) {
            devices.any {
                it.isPaired && (
                    it.deviceType == DeviceType.SPEED_AND_LOCATION_GPS ||
                        it.deviceType == DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED
                    )
            }
        } else {
            seed?.hasLocation ?: true
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = true
    )

    private val _finishedWorkoutCount = MutableStateFlow(0)
    val finishedWorkoutCount: StateFlow<Int> = _finishedWorkoutCount.asStateFlow()

    /**
     * Emits `true` if at least one paired Heart Rate (HRM) device
     * exists in the database, false otherwise (`ATT-7532` / `REQ-UI-525.2`, `REQ-STB-040.4`).
     */
    val hasPairedHeartRateDevices: StateFlow<Boolean> = combine(allDevicesFromDb, _pairedSensorSeed) { devices, seed ->
        if (devices.isNotEmpty()) {
            devices.any { it.isPaired && it.deviceType == DeviceType.HRM }
        } else {
            seed?.hasHeartRate ?: false
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    private val _todayMorningCheckCompleted = MutableStateFlow(false)
    val todayMorningCheckCompleted: StateFlow<Boolean> = _todayMorningCheckCompleted.asStateFlow()

    private val _hasTrackedWorkoutToday = MutableStateFlow(false)
    val hasTrackedWorkoutToday: StateFlow<Boolean> = _hasTrackedWorkoutToday.asStateFlow()

    /**
     * Monotonic token incremented on every [refreshMorningCheckStatus] call so [combine] always
     * re-evaluates `timeProvider().hour` even when [_todayMorningCheckCompleted] remains `false`
     * (`MutableStateFlow` equality conflation fix, `ATT-9764` / `REQ-UI-525.4`).
     */
    private val _morningCheckEvaluationToken = MutableStateFlow(0L)

    @androidx.annotation.VisibleForTesting
    internal var finishedWorkoutCountDispatcher: CoroutineDispatcher = ioDispatcher

    init {
        seedPairedDeviceFlags()
        refreshMorningCheckStatus()
        refreshFinishedWorkoutCount()
        observeFinishedWorkoutCountUpdates()
    }

    @Suppress("TooGenericExceptionCaught")
    private fun seedPairedDeviceFlags() {
        viewModelScope.launch(ioDispatcher) {
            try {
                _pairedSensorSeed.value = PairedSensorSeed(
                    hasRemote = devicesRepository.hasPairedRemoteDevices(),
                    hasBluetooth = devicesRepository.hasPairedBluetoothDevices(),
                    hasLocation = runCatchingCancellable {
                        devicesRepository.hasPairedLocationDevices()
                    }.getOrDefault(true),
                    hasHeartRate = devicesRepository.hasPairedHeartRateDevices()
                )
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                if (DEBUG) runCatching { Log.e(TAG, "Error seeding paired device flags", t) }
            }
        }
    }

    private inline fun launchResilient(crossinline block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Keep observing resilient when repository is torn down in tests
            }
        }
    }

    private fun observeFinishedWorkoutCountUpdates() {
        launchResilient {
            workoutRepository.workoutMutationEvents.collect {
                refreshFinishedWorkoutCount()
                refreshHasTrackedWorkoutToday()
            }
        }
        launchResilient {
            hrvReadinessRepository.readinessMutationEvents.collect {
                refreshMorningCheckStatus()
            }
        }
        launchResilient {
            var previousMode: TrackingMode? = null
            trackingMode.asFlow().collect { mode ->
                if ((previousMode == TrackingMode.TRACKING || previousMode == TrackingMode.PAUSED) &&
                    (mode == TrackingMode.READY || mode == TrackingMode.IDLE)
                ) {
                    refreshFinishedWorkoutCount()
                    refreshHasTrackedWorkoutToday()
                }
                previousMode = mode
            }
        }
    }

    /**
     * Refreshes the count of finished workouts for post-workout background reliability gating (REQ-PRI-007 / ATT-9638).
     */
    fun refreshFinishedWorkoutCount() {
        viewModelScope.launch(finishedWorkoutCountDispatcher) {
            try {
                _finishedWorkoutCount.value = workoutRepository.getFinishedWorkoutCount()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (DEBUG) runCatching { Log.e(TAG, "Error querying finished workout count", e) }
            }
        }
    }

    /**
     * Persists dismissal of the post-workout background reliability prompt so it never nags repeatedly (REQ-PRI-007 / ATT-9638).
     */
    fun dismissBackgroundReliabilityPrompt() {
        viewModelScope.launch {
            runCatchingCancellable {
                tuningPreferencesDataStore.setHasDismissedBackgroundReliabilityPrompt(true)
            }
        }
    }

    /**
     * Queries whether a finished workout exists for today's local date and updates [_hasTrackedWorkoutToday] (`ATT-9798` / `REQ-UI-525.3`).
     */
    fun refreshHasTrackedWorkoutToday() {
        viewModelScope.launch {
            try {
                _hasTrackedWorkoutToday.value = workoutRepository.hasWorkoutOnDate(dateProvider())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (DEBUG) runCatching { Log.e(TAG, "Error checking today's workout status", e) }
            } finally {
                _morningCheckEvaluationToken.update { it + 1L }
            }
        }
    }

    /**
     * Queries whether today's morning check or a workout has been completed and updates [_todayMorningCheckCompleted]
     * and [_hasTrackedWorkoutToday] (ATT-7532, ATT-9798 / REQ-UI-525.3).
     * Always increments [_morningCheckEvaluationToken] so [isMorningHrvCheckVisible] re-evaluates
     * `timeProvider().hour` even when [_todayMorningCheckCompleted] stays `false` (`ATT-9764`).
     */
    fun refreshMorningCheckStatus() {
        _morningCheckEvaluationToken.update { it + 1L }
        viewModelScope.launch {
            val today = dateProvider()
            try {
                _todayMorningCheckCompleted.value = hrvReadinessRepository.hasCompletedMorningCheck(today.toString())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (DEBUG) runCatching { Log.e(TAG, "Error checking morning check status", e) }
            }
            try {
                _hasTrackedWorkoutToday.value = workoutRepository.hasWorkoutOnDate(today)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (DEBUG) runCatching { Log.e(TAG, "Error checking today's workout status", e) }
            }
            _morningCheckEvaluationToken.update { it + 1L }
        }
    }

    /**
     * Emits an initial tick on subscription and wakes at each whole local hour boundary while
     * [isMorningHrvCheckVisible] has active foreground collectors (`SharingStarted.WhileSubscribed`),
     * refreshing morning check completion if the calendar date rolled over midnight (`ATT-9764`).
     */
    private fun morningCheckBoundaryTicks(): Flow<Long> = flow {
        var lastCheckedDate = dateProvider()
        var tick = 0L
        emit(tick)
        while (currentCoroutineContext().isActive) {
            delay(computeDelayToNextHourMillis(timeProvider()))
            val currentDate = dateProvider()
            if (currentDate != lastCheckedDate) {
                lastCheckedDate = currentDate
                refreshMorningCheckStatus()
            }
            tick++
            emit(tick)
        }
    }

    val isStoppingWorkout: StateFlow<Boolean> = safeBooleanStateFlow(banalServiceRepository.isStoppingWorkout)

    /**
     * Reactive visibility state for the morning check CTA button on the Start screen (ATT-7532, ATT-8469, ATT-9764, ATT-9798 / REQ-UI-525.4).
     * Evaluates to true iff:
     * 1. [trackingMode] == [TrackingMode.READY] and ![isStoppingWorkout]
     * 2. Either ([showMorningCheckOnStartScreen] == true && [hasPairedHeartRateDevices] == true) OR [enableMorningSleepAndWellness] == true
     * 3. Current hour < [morningCheckCutoffHour]
     * 4. [todayMorningCheckCompleted] == false
     * 5. [hasTrackedWorkoutToday] == false
     */
    val isMorningHrvCheckVisible: StateFlow<Boolean> = combine(
        combine(
            trackingMode.asFlow(),
            isStoppingWorkout,
            ::Pair
        ),
        tuningPreferencesDataStore.tuningConfigFlow,
        hasPairedHeartRateDevices,
        combine(todayMorningCheckCompleted, hasTrackedWorkoutToday, ::Pair),
        merge(_morningCheckEvaluationToken, morningCheckBoundaryTicks())
    ) { (mode, stopping), tuning, hasHrm, (completedToday, trackedWorkoutToday), _ ->
        mode == TrackingMode.READY &&
                !stopping &&
                !completedToday &&
                !trackedWorkoutToday &&
                timeProvider().hour < tuning.morningCheckCutoffHour &&
                ((tuning.showMorningCheckOnStartScreen && hasHrm) || tuning.enableMorningSleepAndWellness)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    // 2. Combine the IDs from the BANALService with the Data from the Database
    val remoteDevices: StateFlow<List<RemoteDeviceUIData>> = banalServiceRepository.activeRemoteDevicesIds
        .combine(allDevicesFromDb) { ids, dbDevices ->
            ids.mapNotNull { id ->
                // Look for the device in the DB list
                val dbDevice = dbDevices.find { it.id == id }

                if (dbDevice != null) {
                    // If found in DB, use the latest name and type
                    RemoteDeviceUIData(
                        id = dbDevice.id,
                        deviceType = dbDevice.deviceType,
                        name = dbDevice.deviceName,
                        iconRes = UIHelper.getIconId(dbDevice.deviceType, dbDevice.protocol)
                    )
                } else {
                    // Defensively ignore orphaned or deleted devices
                    null
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun onDeviceClicked(device: RemoteDeviceUIData) {
        viewModelScope.launch { _navigationEvent.send(ControlNavigation.ToEditDevice(device.id, device.deviceType)) }
    }

    val searchingForDevice = banalServiceRepository.searchingForDevice

    fun onSearchClicked() {
        if (reconciliationManager.checkDowngradeReconciliation()) return
        banalServiceRepository.startSearchingForPairedDevices()
    }

    @Suppress("TooGenericExceptionCaught")
    fun onStartTracking() {
        when {
            isStoppingWorkout.value -> Unit
            reconciliationManager.checkDowngradeReconciliation() -> Unit
            TrainingApplication.isTracking() -> sendBroadcast(TrainingApplication.REQUEST_START_TRACKING)
            startCheckInFlight.compareAndSet(false, true) -> {
                viewModelScope.launch {
                    try {
                        val hasUnfinished = withContext(ioDispatcher) { workoutRepository.hasUnfinishedWorkout() }
                        if (hasUnfinished) {
                            _navigationEvent.send(ControlNavigation.ShowRecoveryDialog)
                        } else {
                            sendBroadcast(TrainingApplication.REQUEST_START_TRACKING)
                        }
                    } catch (t: Throwable) {
                        t.rethrowIfCancellation()
                        if (DEBUG) runCatching { Log.e(TAG, "Error checking unfinished workout", t) }
                        sendBroadcast(TrainingApplication.REQUEST_START_TRACKING)
                    } finally {
                        startCheckInFlight.set(false)
                    }
                }
            }
        }
    }

    /** Resolves kill diagnosis asynchronously on [ioDispatcher] for standalone fallback recovery (`REQ-STB-041.2`). */
    @Suppress("TooGenericExceptionCaught")
    fun loadFallbackRecoveryDiagnosis() {
        if (_fallbackRecoveryDiagnosis.value != null || fallbackDiagnosisJob?.isActive == true) return
        fallbackDiagnosisJob = viewModelScope.launch {
            try { _fallbackRecoveryDiagnosis.value = withContext(ioDispatcher) { killReasonResolver(application) } }
            catch (t: Throwable) {
                t.rethrowIfCancellation()
                if (DEBUG) runCatching { Log.w(TAG, "Error resolving fallback kill diagnosis", t) }
                _fallbackRecoveryDiagnosis.value = ProcessExitReasonHelper.KillDiagnosis(
                    ProcessExitReasonHelper.KillReason.GENERIC_UNFINISHED, 0, false, false
                )
            } finally { if (fallbackDiagnosisJob === coroutineContext[Job]) fallbackDiagnosisJob = null }
        }
    }

    /** Cancels in-flight fallback diagnosis loading and clears cached state on dialog dismissal (`REQ-STB-041.2`). */
    fun clearFallbackRecoveryDiagnosis() {
        fallbackDiagnosisJob?.cancel(); fallbackDiagnosisJob = null; _fallbackRecoveryDiagnosis.value = null
    }

    /** Context-safe Start New Workout recovery for standalone hosts (`mainActivity == null`, `REQ-STB-041.2`). */
    @Suppress("TooGenericExceptionCaught")
    fun chooseStartRecovery() {
        cancelInterruptedNotification()
        TrainingApplication.setResumeFromCrash(false)
        viewModelScope.launch {
            try { withContext(ioDispatcher) { workoutRepository.discardOrFinishUnfinishedWorkout() } }
            catch (t: Throwable) {
                t.rethrowIfCancellation()
                if (DEBUG) runCatching { Log.w(TAG, "Error discarding unfinished workout", t) }
            }
        }
    }

    /** Context-safe Resume Workout recovery for standalone hosts (`mainActivity == null`, `REQ-STB-041.2`). */
    @Suppress("TooGenericExceptionCaught")
    fun chooseResumeRecovery() {
        cancelInterruptedNotification()
        if (TrainingApplication.isTracking() || !recoveryResumeInFlight.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                if (!withContext(ioDispatcher) { workoutRepository.hasUnfinishedWorkout() }) return@launch
                TrainingApplication.setResumeFromCrash(true)
                sendBroadcast(TrainingApplication.REQUEST_START_TRACKING)
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                if (DEBUG) runCatching { Log.w(TAG, "Error resuming unfinished workout", t) }
            } finally { recoveryResumeInFlight.set(false) }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun cancelInterruptedNotification() {
        try {
            NotificationManagerCompat.from(application)
                .cancel(TrackerService.TRACKING_INTERRUPTED_NOTIFICATION_ID)
        } catch (t: Throwable) {
            if (DEBUG) runCatching { Log.w(TAG, "Error cancelling interrupted notification", t) }
        }
    }

    fun onPauseTracking() = sendBroadcast(TrainingApplication.REQUEST_PAUSE_TRACKING)
    fun onResumeTracking() = sendBroadcast(TrainingApplication.REQUEST_RESUME_FROM_PAUSED)
    fun onStopTracking() {
        if (TrainingApplication.isTracking()) {
            banalServiceRepository.markStoppingWorkoutRequested()
        }
        sendBroadcast(TrainingApplication.REQUEST_STOP_TRACKING)
    }

    fun sendBroadcast(action: String) {
        val intent = Intent(action).apply { `package` = application.packageName }
        application.sendBroadcast(intent)
    }
}
