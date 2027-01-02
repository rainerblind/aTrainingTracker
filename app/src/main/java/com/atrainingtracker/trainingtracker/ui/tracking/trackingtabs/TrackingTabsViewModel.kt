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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.devices.KnownLocationCalibrationPolicy
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceUiData
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.audio.BikeBellAudioSynthesizer
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.LapEvent
import com.atrainingtracker.trainingtracker.repositories.PowerMeterControlRepository
import com.atrainingtracker.trainingtracker.tracker.VehicleDrivingAlertManager
import com.atrainingtracker.trainingtracker.tracker.VehicleDrivingAlertStateRepository
import com.atrainingtracker.trainingtracker.tracker.VehicleDrivingAlertUiState
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.location.LocationNameResolver

// helper class to navigate the fragment container after adding or deletion of a tab
sealed class TabNavigationEvent {
    data class NavigateTo(val index: Int) : TabNavigationEvent()
    data class EditDevice(val deviceId: Long) : TabNavigationEvent()
}

@OptIn(ExperimentalCoroutinesApi::class)
class TrackingTabsViewModel(
    application: Application,
    private val trackingViewsRepository: TrackingViewsRepository,
    private val banalServiceRepository: BANALServiceRepository,
    private val devicesRepository: DeviceDataRepository,
    liveSegmentsRepository: com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository? = null,
    knownLocationsRepository: com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository? = null,
    bikeBellAudioSynthesizer: BikeBellAudioSynthesizer? = null,
    private val timeProvider: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val bellSynthesizerFactory: (Application) -> BikeBellAudioSynthesizer = { BikeBellAudioSynthesizer(it) },
    private val bellPrewarmDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val powerMeterControlRepository: PowerMeterControlRepository? = null
) : AndroidViewModel(application) {

    private data class LocationCalibrationInput(
        val location: LatLng?,
        val accuracyMeters: Double?,
        val knownLocations: List<com.atrainingtracker.trainingtracker.repositories.KnownLocationItem>,
        val isCalibrated: Boolean,
        val trackingMode: TrackingMode,
        val currentAltitude: Double?,
        val localDemAltitude: Double? = null
    )

    private val bellSynthesizerLock = Any()
    @Volatile private var _bikeBellSynthesizer: BikeBellAudioSynthesizer? = bikeBellAudioSynthesizer
    @Volatile private var isBellSynthesizerCleared: Boolean = false
    @Volatile private var isBellRollRequested: Boolean = false
    private var bellPrewarmJob: Job? = null

    private fun getOrCreateBikeBellSynthesizer(): BikeBellAudioSynthesizer? {
        val existing = _bikeBellSynthesizer
        if (existing != null || isBellSynthesizerCleared) return existing
        val created = bellSynthesizerFactory(getApplication())
        var closeCreated = false
        val result = synchronized(bellSynthesizerLock) {
            if (isBellSynthesizerCleared) { closeCreated = true; null }
            else if (_bikeBellSynthesizer != null) { closeCreated = true; _bikeBellSynthesizer }
            else { _bikeBellSynthesizer = created; created }
        }
        if (closeCreated) created.close()
        return result
    }

    @Suppress("TooGenericExceptionCaught")
    private fun prewarmBikeBellSynthesizerAsync() {
        if (_bikeBellSynthesizer != null || isBellSynthesizerCleared) return
        val jobToStart = synchronized(bellSynthesizerLock) {
            if (_bikeBellSynthesizer != null || bellPrewarmJob != null || isBellSynthesizerCleared) return
            viewModelScope.launch(bellPrewarmDispatcher, start = CoroutineStart.LAZY) {
                try { getOrCreateBikeBellSynthesizer() }
                catch (e: CancellationException) { throw e }
                catch (t: Throwable) { Log.w("TrackingTabsViewModel", "Async bike bell pre-warm failed", t) }
                finally {
                    synchronized(bellSynthesizerLock) {
                        if (bellPrewarmJob === coroutineContext[Job]) bellPrewarmJob = null
                    }
                }
            }.also { bellPrewarmJob = it }
        }
        jobToStart.start()
    }

    private var lastRingTimestampMs: Long = -10000L
    private var bellEscalationStage: Int = 1

    // State to hold the explicitly selected ActivityType
    private val _explicitActivityType = MutableStateFlow<ActivityType?>(null)

    // activityType prefers the explicit type over the repository's live type.
    val activityType: StateFlow<ActivityType> = _explicitActivityType
        .flatMapLatest { explicit ->
            if (explicit != null) {
                // If the user selected a type (e.g. in Config Activity), stay on it.
                kotlinx.coroutines.flow.flowOf(explicit)
            } else {
                // Otherwise, follow the live sensor service (Classic Tracking mode)
                banalServiceRepository.activityType
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ActivityType.getDefaultActivityType()
        )

    val trackingMode: LiveData<TrackingMode> = banalServiceRepository.trackingMode
    val isStoppingWorkout: StateFlow<Boolean> =
        com.atrainingtracker.trainingtracker.repositories.safeBooleanStateFlow(banalServiceRepository.isStoppingWorkout)
    val activeSensors = banalServiceRepository.activeSensors
    val sensorSourceMapping = banalServiceRepository.sensorSourceDeviceIds
    val allTelemetry = banalServiceRepository.allActiveDevicesTelemetry
    val allFilteredSensorData = banalServiceRepository.allFilteredSensorData
    val allDevices = devicesRepository.allDevices
    val currentAltitude: StateFlow<Double?> = banalServiceRepository.currentAltitude
    val liveSegments: StateFlow<List<com.atrainingtracker.trainingtracker.segments.LiveSegment>> = liveSegmentsRepository?.liveSegments
        ?: try {
            com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository.getInstance(application).liveSegments
        } catch (_: Throwable) {
            MutableStateFlow(emptyList())
        }

    val lapEvent: LiveData<LapEvent?> = banalServiceRepository.lapEvent
    fun clearLapEvent() = banalServiceRepository.clearLapEvent()

    /** Reactive car-driving reminder banner state synced with notification actions (`REQ-TRK-100`). */
    val vehicleDrivingAlertState: StateFlow<VehicleDrivingAlertUiState> =
        VehicleDrivingAlertStateRepository.alertState

    fun stopTrackingFromVehicleDrivingAlert() {
        VehicleDrivingAlertManager.handleStopTrackingAction(getApplication())
    }

    fun stopAndTrimFromVehicleDrivingAlert() {
        com.atrainingtracker.trainingtracker.tracker.VehicleDrivingStopTrimCoordinator
            .requestStopAndTrim(getApplication())
    }

    fun dismissVehicleDrivingAlertForCurrentWorkout() {
        VehicleDrivingAlertManager.handleDismissNotDrivingAction(getApplication())
    }

    // Screen mode is now local to the ViewModel to prevent background state leakage (ATT-245)
    private val _screenMode = MutableStateFlow(ScreenMode.TRACKING)
    val screenMode: StateFlow<ScreenMode> = _screenMode.asStateFlow()

    // Session state tracking whether the first-time stop tracking coachmark banner has been rendered
    // in the current workout session, surviving configuration changes (REQ-UI-367 / ATT-3387).
    private val _hasRenderedCoachmarkInSession = MutableStateFlow(false)
    val hasRenderedCoachmarkInSession: StateFlow<Boolean> = _hasRenderedCoachmarkInSession.asStateFlow()

    // Synchronous optimistic dismissal flag preventing single-frame flicker while DataStore I/O completes (REQ-UI-367 / ATT-3387).
    private val _isCoachmarkDismissPending = MutableStateFlow(false)
    val isCoachmarkDismissPending: StateFlow<Boolean> = _isCoachmarkDismissPending.asStateFlow()

    /**
     * Marks that the stop tracking coachmark banner has been displayed on a telemetry tab (Page >= 1)
     * during the active workout session (REQ-UI-367 / ATT-3387).
     */
    fun markCoachmarkRenderedInSession() {
        _hasRenderedCoachmarkInSession.value = true
    }

    /**
     * Synchronously marks the stop tracking coachmark as dismissed in local ViewModel state before
     * the asynchronous DataStore write completes, eliminating persistence latency flicker (REQ-UI-367 / ATT-3387).
     */
    fun markCoachmarkDismissPending() {
        _isCoachmarkDismissPending.value = true
    }

    /**
     * Resets the in-session coachmark rendering and optimistic dismissal state (e.g. when returning to READY mode
     * or when factory defaults are restored) (REQ-UI-367 / ATT-3387).
     */
    fun resetCoachmarkSessionState() {
        _hasRenderedCoachmarkInSession.value = false
        _isCoachmarkDismissPending.value = false
    }

    private val knownLocationsRepo: com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository? = knownLocationsRepository
    private val calibrationLock = Any()
    @Volatile private var lastCalibratedLocationId: Long? = null
    @Volatile private var lastAutoCalibrationTimestampMs: Long? = null
    @Volatile private var wasAltimeterCalibrated: Boolean = false

    val locationCalibrationStatus: StateFlow<LocationCalibrationStatus?> = if (knownLocationsRepo == null) {
        MutableStateFlow(null)
    } else {
        val baseInputsFlow = kotlinx.coroutines.flow.combine(
            banalServiceRepository.currentLocation,
            banalServiceRepository.currentLocationAccuracy,
            knownLocationsRepo.locationsFlow,
            banalServiceRepository.isAltimeterCalibrated
        ) { location, accuracyMeters, knownLocations, isCalibrated ->
            LocationCalibrationInput(location, accuracyMeters, knownLocations, isCalibrated, TrackingMode.READY, null)
        }
        val modeFlow = banalServiceRepository.trackingMode.asFlow()
            .onStart { emit(banalServiceRepository.trackingMode.value ?: TrackingMode.READY) }
            .distinctUntilChanged()
        val demAltitudeFlow = com.atrainingtracker.trainingtracker.repositories
            .safeNullableDoubleStateFlow(banalServiceRepository.currentDemAltitude)
        kotlinx.coroutines.flow.combine(
            baseInputsFlow,
            modeFlow,
            banalServiceRepository.currentAltitude,
            demAltitudeFlow
        ) { base, mode, currentAlt, localDemAlt ->
            base.copy(trackingMode = mode, currentAltitude = currentAlt, localDemAltitude = localDemAlt)
        }.map { input ->
            evaluateAndApplyLocationCalibration(input)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )
    }

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    private fun evaluateAndApplyLocationCalibration(
        input: LocationCalibrationInput
    ): LocationCalibrationStatus? {
        val (prevCalibratedId, prevTimestampMs) = synchronized(calibrationLock) {
            if (!wasAltimeterCalibrated && input.isCalibrated) {
                if (lastAutoCalibrationTimestampMs == null) lastAutoCalibrationTimestampMs = timeProvider()
            } else if (!input.isCalibrated) {
                lastAutoCalibrationTimestampMs = null
                if (wasAltimeterCalibrated) lastCalibratedLocationId = null
            }
            wasAltimeterCalibrated = input.isCalibrated
            if (input.location == null) lastCalibratedLocationId = null
            lastCalibratedLocationId to lastAutoCalibrationTimestampMs
        }
        val location = input.location
        var closestItem: com.atrainingtracker.trainingtracker.repositories.KnownLocationItem? = null
        var minDistance = Double.MAX_VALUE
        if (location != null) {
            for (item in input.knownLocations) {
                val dist = KnownLocationCalibrationPolicy.haversineDistanceMeters(
                    location.latitude, location.longitude,
                    item.latLng.latitude, item.latLng.longitude
                )
                if (dist < item.radius && dist < minDistance) {
                    minDistance = dist
                    closestItem = item
                }
            }
        }
        if (closestItem == null) {
            if (location != null) synchronized(calibrationLock) { lastCalibratedLocationId = null }
            return null
        }
        val isActiveWorkout = input.trackingMode == TrackingMode.TRACKING || input.trackingMode == TrackingMode.PAUSED
        val elapsedMs = prevTimestampMs?.let { (timeProvider() - it).coerceAtLeast(0L) } ?: -1L
        val decision = KnownLocationCalibrationPolicy.evaluate(
            distanceMeters = minDistance,
            geofenceRadiusMeters = closestItem.radius,
            accuracyMeters = input.accuracyMeters,
            referenceAltitudeMeters = closestItem.altitude,
            isLocked = closestItem.isLocked,
            elevationSource = closestItem.source,
            localDemAltitudeMeters = input.localDemAltitude,
            isActiveWorkout = isActiveWorkout,
            isAlreadyCalibrated = input.isCalibrated,
            currentCalibratedAltitudeMeters = input.currentAltitude,
            elapsedSinceLastCalibrationMs = elapsedMs
        )
        if (decision.shouldCalibrate && (closestItem.id != prevCalibratedId || !input.isCalibrated)) {
            val dispatched = banalServiceRepository.calibrateAltimeter(closestItem.altitude)
            synchronized(calibrationLock) {
                if (dispatched || !input.isCalibrated) lastCalibratedLocationId = closestItem.id
                if (dispatched) lastAutoCalibrationTimestampMs = timeProvider()
            }
        }
        val effectiveCalibratedId = synchronized(calibrationLock) { lastCalibratedLocationId }
        return LocationCalibrationStatus(
            locationId = closestItem.id,
            locationName = closestItem.name,
            referenceAltitude = closestItem.altitude,
            isCalibrated = input.isCalibrated && (effectiveCalibratedId == closestItem.id),
            source = closestItem.source
        )
    }

    fun onResume() {
        viewModelScope.launch {
            devicesRepository.loadAllDevices()
        }
    }

    fun onEditDevice(deviceId: Long) {
        viewModelScope.launch {
            _navigationEvent.send(TabNavigationEvent.EditDevice(deviceId))
        }
    }

    private val _currentPage = MutableStateFlow(0)
    val currentPage: StateFlow<Int> = _currentPage.asStateFlow()

    private val _copySourceTabId = MutableStateFlow<Long?>(null)
    val copySourceTabId: StateFlow<Long?> = _copySourceTabId.asStateFlow()

    fun onPageSelected(page: Int) {
        _currentPage.value = page
    }

    private val _navigationEvent = Channel<TabNavigationEvent>(Channel.BUFFERED)
    val navigationEvent: Flow<TabNavigationEvent> = _navigationEvent.receiveAsFlow()

    val trackingViews: StateFlow<List<TrackingViewInfo>> = combine(
        activityType,
        _screenMode // Re-trigger when screen mode changes if needed
    ) { type, _ ->
        trackingViewsRepository.getTrackingViewsFlow(type)
    }.flatMapLatest { it }
        .onEach { views -> if (views.any { it.showBikeBell }) prewarmBikeBellSynthesizerAsync() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    init {
        // ensure the repository is bound to the BANALService
        banalServiceRepository.bindToBANALService()

        // Observe the tracking mode from the repository
        viewModelScope.launch {
            var previousMode: TrackingMode? = null
            banalServiceRepository.trackingMode.asFlow().collect { mode ->
                if (mode == TrackingMode.READY) {
                    _hasRenderedCoachmarkInSession.value = false
                }
                if (shouldNavigateToFirstCockpitTab(
                        previousMode = previousMode,
                        currentMode = mode,
                        wasAutoPaused = banalServiceRepository.wasAutoPaused.value,
                        currentPage = _currentPage.value
                    )
                ) {
                    Log.i(
                        "TrackingTabsViewModel",
                        "Tracking started (rising edge) -> navigating to cockpit tab (prevMode=$previousMode, wasAuto=${banalServiceRepository.wasAutoPaused.value}, page=${_currentPage.value})"
                    )
                    _navigationEvent.send(TabNavigationEvent.NavigateTo(0))
                } else if (mode == TrackingMode.TRACKING && previousMode != null && previousMode != TrackingMode.TRACKING) {
                    Log.i(
                        "TrackingTabsViewModel",
                        "Suppressed cockpit navigation on resume (prevMode=$previousMode, wasAuto=${banalServiceRepository.wasAutoPaused.value}, page=${_currentPage.value})"
                    )
                }
                previousMode = mode
            }
        }
    }

    companion object {
        /**
         * Pure domain predicate determining whether rising-edge tracking mode transition
         * should navigate to the first cockpit tab (REQ-UI-163).
         *
         * @param previousMode TrackingMode prior to the transition (nullable for initial emission).
         * @param currentMode New TrackingMode.
         * @param wasAutoPaused Whether the paused state originated from auto-pause.
         * @param currentPage The active pager page index (0 = Control Tab, >= 1 = Telemetry/Map Tabs).
         * @return True if navigation to first Cockpit tab should be executed.
         */
        fun shouldNavigateToFirstCockpitTab(
            previousMode: TrackingMode?,
            currentMode: TrackingMode,
            wasAutoPaused: Boolean,
            currentPage: Int
        ): Boolean {
            if (currentMode != TrackingMode.TRACKING || previousMode == null || previousMode == TrackingMode.TRACKING) {
                return false
            }
            return when (previousMode) {
                TrackingMode.READY -> true
                TrackingMode.PAUSED -> !wasAutoPaused && currentPage == 0
                else -> false
            }
        }

        /**
         * Pure domain predicate determining whether the first-time stop tracking coachmark banner
         * should be displayed on the cockpit screen (REQ-UI-367 / ATT-3387).
         *
         * @param trackingMode Current [TrackingMode].
         * @param currentPage Current pager page index (`0` = Control Tab, `>= 1` = Telemetry Data Tabs).
         * @param screenMode Current [ScreenMode].
         * @param hasSeenHint Nullable flag from [com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.hasSeenStopTrackingHintFlow] (`null` while DataStore is still loading).
         * @param isDismissPending Synchronous optimistic dismissal flag set immediately on user interaction.
         */
        fun shouldShowStopTrackingCoachmark(
            trackingMode: TrackingMode,
            currentPage: Int,
            screenMode: ScreenMode,
            hasSeenHint: Boolean?,
            isDismissPending: Boolean = false
        ): Boolean {
            if (hasSeenHint != false || isDismissPending) return false
            val isActiveWorkout = trackingMode == TrackingMode.TRACKING || trackingMode == TrackingMode.PAUSED
            return isActiveWorkout && currentPage > 0 && screenMode == ScreenMode.TRACKING
        }

        /**
         * Pure domain predicate determining whether settling on `Page 0` (`Control` tab) should
         * automatically acknowledge and permanently dismiss the stop tracking coachmark (REQ-UI-367 / ATT-3387, ATT-4456).
         * Requires [hasRenderedCoachmarkInSession] to be `true` so the initial `READY -> TRACKING` transition
         * while still on `Page 0` never prematurely dismisses the coachmark before the user sees it,
         * and strictly enforces [currentPage] == 0, [settledPage] == 0, and `![isScrollInProgress]` to avoid
         * race conditions during scroll transitions away from `Page 0`.
         */
        fun shouldAutoAcknowledgeStopTrackingCoachmark(
            trackingMode: TrackingMode,
            currentPage: Int,
            settledPage: Int,
            isScrollInProgress: Boolean,
            hasSeenHint: Boolean?,
            hasRenderedCoachmarkInSession: Boolean,
            isDismissPending: Boolean = false
        ): Boolean {
            if (hasSeenHint != false || !hasRenderedCoachmarkInSession || isDismissPending) return false
            val isActiveWorkout = trackingMode == TrackingMode.TRACKING || trackingMode == TrackingMode.PAUSED
            return isActiveWorkout && currentPage == 0 && settledPage == 0 && !isScrollInProgress
        }
    }

    override fun onCleared() {
        super.onCleared()
        banalServiceRepository.unbindFromBANALService()
        val (jobToCancel, synthToClose) = synchronized(bellSynthesizerLock) {
            isBellSynthesizerCleared = true
            isBellRollRequested = false
            val job = bellPrewarmJob; bellPrewarmJob = null
            val synth = _bikeBellSynthesizer; _bikeBellSynthesizer = null
            job to synth
        }
        jobToCancel?.cancel(); synthToClose?.close()
    }

    // Method for the Fragment to set the explicit ActivityType
    fun setExplicitActivityType(type: ActivityType) {
        _explicitActivityType.value = type
    }

    fun setScreenMode(mode: ScreenMode) {
        _screenMode.value = mode
    }

    fun toggleScreenMode() {
        when (_screenMode.value) {
            ScreenMode.TRACKING -> _screenMode.value = ScreenMode.CONFIGURATION
            ScreenMode.CONFIGURATION -> _screenMode.value = ScreenMode.PREVIEW
            ScreenMode.PREVIEW -> _screenMode.value = ScreenMode.CONFIGURATION
        }
    }

    /**
     * Exits the configuration context entirely and returns to standard tracking mode.
     */
    fun exitConfiguration() {
        _screenMode.value = ScreenMode.TRACKING
        _explicitActivityType.value = null
    }

    /**
     * Handles back-press navigation for the tracking tab configuration flow (ATT-245).
     * Transitions from CONFIGURATION to PREVIEW. 
     * Higher-level exit (PREVIEW -> TRACKING/FINISH) is handled by the Activity.
     */
    fun handleBackPressToPreview() {
        if (_screenMode.value == ScreenMode.CONFIGURATION) {
            _screenMode.value = ScreenMode.PREVIEW
        }
    }

    fun onUpdateTabName(tabViewId: Long, newName: String) {
        // Only update if the name actually changed to prevent loop cycles
        viewModelScope.launch {
            val currentViews = trackingViews.value
            val existing = currentViews.find { it.tabViewId == tabViewId }
            if (existing != null && existing.name != newName) {
                trackingViewsRepository.updateTabName(tabViewId, newName)
            }
        }
    }

    fun onUpdateShowLapButton(tabViewId: Long, show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowLapButton(tabViewId, show) }
    }
    fun onUpdateShowLiveSegments(tabViewId: Long, show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowLiveSegments(tabViewId, show) }
    }
    fun onUpdateShowMap(tabViewId: Long, show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowMap(tabViewId, show) }
    }
    fun onUpdateShowElevationProfile(tabViewId: Long, show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowElevationProfile(tabViewId, show) }
    }
    fun onUpdateShowLiveClimbs(tabViewId: Long, show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowLiveClimbs(tabViewId, show) }
    }
    fun onUpdateShowNavigationHints(tabViewId: Long, show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowNavigationHints(tabViewId, show) }
    }
    fun onAddTabRelative(tabViewId: Long, addAfter: Boolean) {
        viewModelScope.launch { trackingViewsRepository.addEmptyTabView(tabViewId, addAfter) }
    }

    fun onDeleteTab(tabViewId: Long) {
        viewModelScope.launch {
            val currentList = trackingViews.value
            if (currentList.size <= 1) return@launch
            val indexToDelete = currentList.indexOfFirst { it.tabViewId == tabViewId }
            if (indexToDelete != -1) {
                trackingViewsRepository.deleteTab(tabViewId)
                val newTarget = if (indexToDelete >= currentList.size - 1) {
                    (currentList.size - 2).coerceAtLeast(0)
                } else {
                    indexToDelete
                }
                _navigationEvent.send(TabNavigationEvent.NavigateTo(newTarget))
            }
        }
    }

    fun onMoveTab(tabViewId: Long, moveLeft: Boolean) {
        viewModelScope.launch {
            val newIndex = trackingViewsRepository.moveTabView(tabViewId, moveLeft)
            if (newIndex >= 0) _navigationEvent.send(TabNavigationEvent.NavigateTo(newIndex))
        }
    }

    fun onOpenCopyTabDialog(tabViewId: Long) { _copySourceTabId.value = tabViewId }
    fun onDismissCopyTabDialog() { _copySourceTabId.value = null }

    fun onConfirmCopyTab(sourceViewId: Long, targetTypes: List<ActivityType>) {
        _copySourceTabId.value = null
        if (targetTypes.isEmpty()) return
        viewModelScope.launch {
            val currentSportType = activityType.value
            val currentList = trackingViews.value
            trackingViewsRepository.copyTabView(sourceViewId, targetTypes)
            if (targetTypes.contains(currentSportType)) {
                _navigationEvent.send(TabNavigationEvent.NavigateTo(currentList.size))
            }
        }
    }

    fun onLapButtonClick() { trackingViewsRepository.requestNewLap() }

    /**
     * Triggers electronic bike bell ring with 3-stage logarithmic loudness escalation (REQ-UI-421.5).
     *
     * - 1st Tap: Polite distance ring (0.35f, -9.1 dB)
     * - 2nd Tap within <= 5s: Firm warning ring (0.65f, -3.7 dB)
     * - 3rd+ Tap within <= 5s or Long-Press: Maximum hardware output (1.00f, 0 dB)
     * - Resets back to Stage 1 after > 5s of silence.
     */
    @Suppress("TooGenericExceptionCaught")
    fun triggerBellRing(isLongPress: Boolean = false) {
        val now = timeProvider()
        val volume = if (isLongPress) {
            bellEscalationStage = 3
            1.00f
        } else {
            val isWithinWindow = (now - lastRingTimestampMs <= 5000L)
            bellEscalationStage = if (isWithinWindow) {
                (bellEscalationStage + 1).coerceAtMost(3)
            } else {
                1
            }
            when (bellEscalationStage) {
                1 -> 0.35f
                2 -> 0.65f
                else -> 1.00f
            }
        }
        lastRingTimestampMs = now
        val warm = _bikeBellSynthesizer
        if (warm != null) {
            warm.ring(volume)
        } else if (!isBellSynthesizerCleared) {
            viewModelScope.launch(bellPrewarmDispatcher) {
                try {
                    getOrCreateBikeBellSynthesizer()?.ring(volume)
                } catch (t: Throwable) {
                    t.rethrowIfCancellation()
                    Log.w("TrackingTabsViewModel", "Async bike bell ring failed", t)
                }
            }
        }
    }

    /**
     * Starts continuous urgent striker roll (*"Brriiiing!"*) at 100% volume (REQ-UI-421.2, REQ-STB-040.3).
     */
    @Suppress("TooGenericExceptionCaught")
    fun triggerBellRoll() {
        lastRingTimestampMs = timeProvider()
        bellEscalationStage = 3
        isBellRollRequested = true
        val warm = _bikeBellSynthesizer
        if (warm != null) {
            warm.startRoll(1.0f)
        } else if (!isBellSynthesizerCleared) {
            viewModelScope.launch(bellPrewarmDispatcher) {
                try {
                    val synth = getOrCreateBikeBellSynthesizer()
                    if (synth != null && isBellRollRequested && !isBellSynthesizerCleared) {
                        synth.startRoll(1.0f)
                    }
                } catch (t: Throwable) {
                    t.rethrowIfCancellation()
                    Log.w("TrackingTabsViewModel", "Async bike bell roll failed", t)
                }
            }
        }
    }

    /**
     * Stops continuous striker roll playback.
     */
    fun stopBellRoll() {
        isBellRollRequested = false
        _bikeBellSynthesizer?.stopRoll()
    }

    /**
     * Persists per-tab bike bell configuration state (REQ-UI-421.1).
     */
    fun onUpdateShowBikeBell(tabViewId: Long, show: Boolean) {
        viewModelScope.launch {
            trackingViewsRepository.updateShowBikeBell(tabViewId, show)
        }
    }

    /**
     * Calibrates altimeter reading manually from tracking cockpit (REQ-TRK-047, REQ-STB-040.3).
     * Optionally saves/updates landmark to Known Locations with ElevationSource.MANUAL_USER.
     */
    @Suppress("TooGenericExceptionCaught")
    fun calibrateAltitude(
        referenceAltitudeMeters: Double,
        locationName: String? = null,
        saveAsKnownLocation: Boolean = false
    ) {
        if (!referenceAltitudeMeters.isFinite()) return
        val matched = locationCalibrationStatus.value
        if (matched != null) {
            viewModelScope.launch(ioDispatcher) {
                try {
                    knownLocationsRepo?.updateLocation(
                        matched.locationId,
                        matched.locationName,
                        referenceAltitudeMeters,
                        ElevationSource.MANUAL_USER,
                        true
                    )
                } catch (t: Throwable) {
                    t.rethrowIfCancellation()
                    Log.w("TrackingTabsViewModel", "Failed to update known location altitude", t)
                }
            }
        } else if (saveAsKnownLocation) {
            val location = banalServiceRepository.currentLocation.value
            if (location != null) {
                viewModelScope.launch(ioDispatcher) {
                    try {
                        val finalName = if (!locationName.isNullOrBlank()) {
                            locationName
                        } else {
                            LocationNameResolver.resolveLocationName(
                                getApplication(),
                                location.latitude,
                                location.longitude
                            )
                        }
                        knownLocationsRepo?.upsertLocationByGeofence(
                            location,
                            referenceAltitudeMeters,
                            finalName,
                            ExtremaType.START,
                            ElevationSource.MANUAL_USER,
                            true
                        )
                    } catch (t: Throwable) {
                        t.rethrowIfCancellation()
                        Log.w("TrackingTabsViewModel", "Failed to upsert known location altitude", t)
                    }
                }
            }
        }
        val dispatched = banalServiceRepository.calibrateAltimeter(referenceAltitudeMeters)
        synchronized(calibrationLock) {
            if (dispatched) {
                lastAutoCalibrationTimestampMs = timeProvider()
            }
            if (matched != null && (dispatched || !banalServiceRepository.isAltimeterCalibrated.value)) {
                lastCalibratedLocationId = matched.locationId
            }
        }
    }

    private fun resolvePowerMeterControlRepository(): PowerMeterControlRepository? =
        powerMeterControlRepository
            ?: runCatching { PowerMeterControlRepository.getInstance(getApplication()) }.getOrNull()

    /** Observes live calibration state for [deviceId] strictly while `SensorSourceDialog` is open (`REQ-UI-2813.2`). */
    fun observePowerMeterControl(deviceId: Long): Flow<PowerMeterControlSnapshot> =
        resolvePowerMeterControlRepository()?.observeDevice(deviceId)
            ?: kotlinx.coroutines.flow.flowOf(PowerMeterControlSnapshot(deviceId = deviceId))

    /** Triggers 1-tap manual zero-offset calibration from Cockpit `SensorSourceDialog` (`REQ-UI-2813.2`). */
    fun calibratePowerMeter(deviceId: Long) {
        val repo = resolvePowerMeterControlRepository() ?: return
        viewModelScope.launch {
            repo.requestManualZeroOffset(deviceId)
        }
    }
}

class TrackingTabsViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(TrackingTabsViewModel::class.java)) {
            val trackingViewsRepository = TrackingViewsRepository.getInstance(application)
            val banalServiceRepository = BANALServiceRepository.Companion.getInstance(application)
            val devicesRepository = DeviceDataRepository.getInstance(application)
            val knownLocationsRepository = com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository.getInstance(application)

            @Suppress("UNCHECKED_CAST")
            return TrackingTabsViewModel(
                application,
                trackingViewsRepository,
                banalServiceRepository,
                devicesRepository,
                knownLocationsRepository = knownLocationsRepository
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

private fun <T1, T2, R> combine(
    flow: kotlinx.coroutines.flow.Flow<T1>,
    flow2: kotlinx.coroutines.flow.Flow<T2>,
    transform: suspend (T1, T2) -> R
): kotlinx.coroutines.flow.Flow<R> = kotlinx.coroutines.flow.combine(flow, flow2, transform)
