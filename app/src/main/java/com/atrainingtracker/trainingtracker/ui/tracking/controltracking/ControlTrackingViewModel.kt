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
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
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
import com.atrainingtracker.trainingtracker.monetization.SensorQuotaReconciliationManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.database.hrv.HrvReadinessRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.tracker.VehicleDrivingAlertManager
import com.atrainingtracker.trainingtracker.tracker.VehicleDrivingAlertStateRepository
import com.atrainingtracker.trainingtracker.tracker.VehicleDrivingAlertUiState
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch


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
    private val dateProvider: () -> LocalDate = { LocalDate.now() }
) : ViewModel() {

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
    private val workoutRepository by lazy { WorkoutRepository.getInstance(application) }

    // A channel for one-time events (like clicking a button to navigate)
    private val _navigationEvent = Channel<ControlNavigation>(Channel.BUFFERED)
    val navigationEvent: Flow<ControlNavigation> = _navigationEvent.receiveAsFlow()

    val trackingMode = banalServiceRepository.trackingMode
    val activeSensors = banalServiceRepository.activeSensors

    /** Reactive car-driving reminder banner state synced with notification actions (`REQ-TRK-100`). */
    val vehicleDrivingAlertState: StateFlow<VehicleDrivingAlertUiState> =
        VehicleDrivingAlertStateRepository.alertState

    fun stopTrackingFromVehicleDrivingAlert() {
        VehicleDrivingAlertManager.handleStopTrackingAction(application)
    }

    fun stopAndTrimFromVehicleDrivingAlert() {
        com.atrainingtracker.trainingtracker.tracker.VehicleDrivingStopTrimCoordinator
            .requestStopAndTrim(application)
    }

    fun dismissVehicleDrivingAlertForCurrentWorkout() {
        VehicleDrivingAlertManager.handleDismissNotDrivingAction(application)
    }


    /**************************************************
     * Control Sport Type
     */
    val bSportType = banalServiceRepository.bSportType
    fun setSport(bSportType: BSportType) {
        banalServiceRepository.setUserSelectedSportType(bSportType)
    }

    /*
     * Remote devices
     */
    // 1. Repository StateFlow (Single Source of Truth)
    private val allDevicesFromDb = devicesRepository.allDevices

    /**
     * Emits true if at least one real, paired remote sensor (ANT+ or Bluetooth LE with isPaired == true)
     * exists in the database, false otherwise (REQ-UI-259).
     * Seeded synchronously from SQLite on cold start to prevent UI flicker.
     */
    val hasPairedRemoteDevices: StateFlow<Boolean> = allDevicesFromDb
        .map { devices ->
            devices.any { it.isPaired && (it.protocol == Protocol.ANT_PLUS || it.protocol == Protocol.BLUETOOTH_LE) }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = devicesRepository.hasPairedRemoteDevices()
        )

    /**
     * Emits `true` if at least one paired Bluetooth LE remote device
     * exists in the database, false otherwise (ATT-3998 / REQ-PRI-006).
     * Seeded synchronously from SQLite on cold start to prevent UI flicker.
     */
    val hasPairedBluetoothSensors: StateFlow<Boolean> = allDevicesFromDb
        .map { devices ->
            devices.any { it.isPaired && it.protocol == Protocol.BLUETOOTH_LE }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = devicesRepository.hasPairedBluetoothDevices()
        )

    /**
     * Emits `true` if at least one smartphone GPS or Google Fused location device is paired
     * (REQ-PRI-007 / ATT-9638).
     */
    val hasPairedLocationSensors: StateFlow<Boolean> = allDevicesFromDb
        .map { devices ->
            if (devices.isEmpty()) {
                runCatching { devicesRepository.hasPairedLocationDevices() }.getOrDefault(true)
            } else {
                devices.any {
                    it.isPaired && (
                        it.deviceType == DeviceType.SPEED_AND_LOCATION_GPS ||
                            it.deviceType == DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED
                        )
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = runCatching { devicesRepository.hasPairedLocationDevices() }.getOrDefault(true)
        )

    private val _finishedWorkoutCount = MutableStateFlow(0)
    val finishedWorkoutCount: StateFlow<Int> = _finishedWorkoutCount.asStateFlow()

    /**
     * Emits `true` if at least one paired Heart Rate (HRM) device
     * exists in the database, false otherwise (ATT-7532 / REQ-UI-525.2).
     * Seeded synchronously from SQLite on cold start to prevent UI flicker.
     */
    val hasPairedHeartRateDevices: StateFlow<Boolean> = allDevicesFromDb
        .map { devices ->
            devices.any { it.isPaired && it.deviceType == DeviceType.HRM }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = devicesRepository.hasPairedHeartRateDevices()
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
    internal var finishedWorkoutCountDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO

    init {
        refreshMorningCheckStatus()
        refreshFinishedWorkoutCount()
        observeFinishedWorkoutCountUpdates()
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
            runCatching {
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

    /**
     * Reactive visibility state for the morning check CTA button on the Start screen (ATT-7532, ATT-8469, ATT-9764, ATT-9798 / REQ-UI-525.4).
     * Evaluates to true iff:
     * 1. [trackingMode] == [TrackingMode.READY]
     * 2. Either ([showMorningCheckOnStartScreen] == true && [hasPairedHeartRateDevices] == true) OR [enableMorningSleepAndWellness] == true
     * 3. Current hour < [morningCheckCutoffHour]
     * 4. [todayMorningCheckCompleted] == false
     * 5. [hasTrackedWorkoutToday] == false
     */
    val isMorningHrvCheckVisible: StateFlow<Boolean> = combine(
        trackingMode.asFlow(),
        tuningPreferencesDataStore.tuningConfigFlow,
        hasPairedHeartRateDevices,
        combine(todayMorningCheckCompleted, hasTrackedWorkoutToday, ::Pair),
        merge(_morningCheckEvaluationToken, morningCheckBoundaryTicks())
    ) { mode, tuning, hasHrm, (completedToday, trackedWorkoutToday), _ ->
        mode == TrackingMode.READY &&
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
        viewModelScope.launch {
            _navigationEvent.send(ControlNavigation.ToEditDevice(device.id, device.deviceType))
        }
    }



    /**************************************************
     * Searching
     */
    val searchingForDevice = banalServiceRepository.searchingForDevice

    fun onSearchClicked() {
        if (reconciliationManager.checkDowngradeReconciliation()) {
            return
        }
        banalServiceRepository.startSearchingForPairedDevices()
    }


    /***********************************************************************************************
     * Control Tracking
     */
    // TODO: 1. create a tracking repository which sends these boradcasts.
    // TODO: 2. Replace this sending of Broadcasts.
    fun onStartTracking() {
        if (reconciliationManager.checkDowngradeReconciliation()) {
            return
        }
        if (!TrainingApplication.isTracking() && workoutRepository.hasUnfinishedWorkout()) {
            viewModelScope.launch {
                _navigationEvent.send(ControlNavigation.ShowRecoveryDialog)
            }
        } else {
            sendBroadcast(TrainingApplication.REQUEST_START_TRACKING)
        }
    }

    fun onPauseTracking() {
        sendBroadcast(TrainingApplication.REQUEST_PAUSE_TRACKING)
    }

    fun onResumeTracking() {
        sendBroadcast(TrainingApplication.REQUEST_RESUME_FROM_PAUSED)
    }

    fun onStopTracking() {
        sendBroadcast(TrainingApplication.REQUEST_STOP_TRACKING)
    }

    /***********************************************************************************************
     * Simple helper to send a broadcast
     */
    fun sendBroadcast(action: String) {
        val intent = Intent(action).apply {
            `package` = application.packageName
        }
        application.sendBroadcast(intent)
    }

}
