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

package com.atrainingtracker.trainingtracker.ui.tracking.tracking

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.database.MmpPrReferenceWindow
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.segments.LiveSegmentStatus
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsSnapshot
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.SavedMapCameraState
import com.atrainingtracker.trainingtracker.ui.map.isPersistableCameraPosition
import com.atrainingtracker.trainingtracker.ui.tracking.ElevationProfileScope
import com.atrainingtracker.trainingtracker.ui.tracking.HrvZoneIndicator
import com.atrainingtracker.trainingtracker.ui.tracking.LiveMmpCurveData
import com.atrainingtracker.trainingtracker.ui.tracking.MmpSensorFilterHelper
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
import com.atrainingtracker.trainingtracker.ui.tracking.RunningDynamicsFormGaugeMath
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SectionDividerInfo
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldConfig
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SparklineZoneThresholds
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeState
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneThresholdMarker
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Objects
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * The state for the entire tracking screen, containing a list of all sensor fields.
 */
data class TrackingScreenState(
    val showMap: Boolean = false,
    val showLiveSegments: Boolean = false,
    val showElevationProfile: Boolean = false,
    val showLiveClimbs: Boolean = true,
    val showNavigationHints: Boolean = true,
    val showLapButton: Boolean = true,
    val showBikeBell: Boolean = false,
    val showMmpCurve: Boolean = false,
    val showRadarLight: Boolean = false,
    val elevationProfileScope: ElevationProfileScope = ElevationProfileScope.FULL_ROUTE,
    val elevationProfileLookahead: Int = 2000,
    val fields: List<SensorFieldState> = emptyList(),
    val sectionDividers: List<SectionDividerInfo> = emptyList(),
    val tuningConfig: TuningConfig = TuningConfig(),
    val pathPoints: List<com.atrainingtracker.trainingtracker.ui.map.PathPoint> = emptyList(),
    val mmpCurveData: LiveMmpCurveData = LiveMmpCurveData(),
    val mmpReferencePoints: Map<Int, Double> = emptyMap(),
    val mapState: TrackingMapState = TrackingMapState(showMap = showMap),
    
    // Map specific state (backward-compatible)
    val zoomFocus: MapZoomFocus = mapState.zoomFocus,
    val userBearing: Float = mapState.userBearing,
    val userSpeed: Float = mapState.userSpeed,
    val bSportType: BSportType = mapState.bSportType,
    val currentTrack: List<LatLng> = mapState.currentTrack,
    val mapTracks: List<MapTrack> = mapState.mapTracks,
    val mapSegments: List<MapSegment> = mapState.mapSegments,
    val activeLiveSegmentIds: Set<Long> = mapState.activeLiveSegmentIds,
    val mapRoutes: List<MapRoute> = mapState.mapRoutes,
    val mapMarkers: List<LocationMarker> = mapState.mapMarkers
)

/**
 * ViewModel for a single tracking tab (a TrackingFragment instance).
 * It is responsible for fetching the configuration for its viewId, subscribing to live sensor data,
 * and mapping that data into a UI-ready state for the composables to render.
 */
class TrackingViewModel @JvmOverloads constructor(
    private val application: Application,
    val trackingViewsRepository: TrackingViewsRepository,
    val banalServiceRepository: BANALServiceRepository,
    val liveSegmentsRepository: LiveSegmentsRepository,
    val routesRepository: RoutesRepository,
    private val viewId: Long,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val workoutRepository: WorkoutRepository = WorkoutRepository.getInstance(application),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private companion object {
        const val BEST_SENSOR_DEVICE_KEY = "__BEST_SENSOR__"
    }

    private data class SensorFilterKey(
        val sensorType: SensorType,
        val filterType: FilterType,
        val filterConstantBits: Long,
        val sourceDeviceName: String?
    )

    private data class SensorDeviceIdKey(
        val sensorType: SensorType,
        val filterType: FilterType,
        val filterConstantBits: Long,
        val sourceDeviceId: Long
    )

    private data class SensorFieldPipelineInput(
        val configs: List<SensorFieldConfig>,
        val allSensorData: List<FilteredSensorData<*>>,
        val viewInfo: TrackingViewInfo?,
        val sectionDividers: List<SectionDividerInfo>,
        val benchmarkPair: Pair<MmpPrReferenceWindow, Map<Int, Double>>
    )

    private data class ComputedScreenSnapshot(
        val fields: List<SensorFieldState>,
        val sectionDividers: List<SectionDividerInfo>,
        val showMap: Boolean,
        val showLiveSegments: Boolean,
        val showElevationProfile: Boolean,
        val showLiveClimbs: Boolean,
        val showNavigationHints: Boolean,
        val showLapButton: Boolean,
        val showBikeBell: Boolean,
        val showMmpCurve: Boolean,
        val showRadarLight: Boolean,
        val elevationProfileScope: ElevationProfileScope,
        val elevationProfileLookahead: Int,
        val mmpCurveData: LiveMmpCurveData,
        val mmpReferencePoints: Map<Int, Double>
    )

    private fun normalizeDoubleBits(value: Double): Long =
        if (value == 0.0) 0.0.toBits() else value.toBits()

    private fun artifactDeviceKey(deviceName: String?): String =
        deviceName ?: BEST_SENSOR_DEVICE_KEY

    // --- The StateFlow to hold and expose the UI state ---
    private val _uiState = MutableStateFlow(TrackingScreenState())
    val uiState: StateFlow<TrackingScreenState> = _uiState.asStateFlow()

    // Holds the Map-specific state, decoupled from high-frequency sensor telemetry (REQ-UI-326 / ATT-2944)
    private val _mapState = MutableStateFlow(TrackingMapState())
    val mapState: StateFlow<TrackingMapState> = _mapState.asStateFlow()

    // Gates 1-Hz telemetry & map updates while backgrounded or off-screen (REQ-TRK-079.3, REQ-STB-040.1)
    private val _isUiActive = MutableStateFlow(true)
    val isUiActive: StateFlow<Boolean> = _isUiActive.asStateFlow()

    fun setUiActive(isActive: Boolean) {
        _isUiActive.value = isActive
        if (!isActive) {
            cancelWPrimeStaleCheck()
        }
    }

    // Preserves Map tab camera state across inactive-tab CleanupMapView teardown (REQ-STB-032 / ATT-9907)
    @Volatile
    var savedMapCameraState: SavedMapCameraState? = null
        private set

    fun updateSavedMapCameraState(state: SavedMapCameraState) {
        if (isPersistableCameraPosition(state.cameraPosition)) {
            savedMapCameraState = state
        }
    }

    private val _activityType = MutableStateFlow<ActivityType>(ActivityType.getDefaultActivityType())
    val activityType: StateFlow<ActivityType> = _activityType.asStateFlow()

    // Holds the ID of the field being edited. Null means no dialog is shown.
    private val _editingFieldId = MutableStateFlow<Long?>(null)
    val editingFieldId: StateFlow<Long?> = _editingFieldId.asStateFlow()

    // Holds the field currently selected for Pick & Place move/swap (REQ-UI-200)
    private val _selectedFieldForMove = MutableStateFlow<SensorFieldState?>(null)
    val selectedFieldForMove: StateFlow<SensorFieldState?> = _selectedFieldForMove.asStateFlow()

    data class AdditionParams(val row: Int, val col: Int)
    private val _pendingAddition = MutableStateFlow<AdditionParams?>(null)
    val pendingAddition = _pendingAddition.asStateFlow()

    // Screen mode is now local and driven by the parent (ATT-245)
    private val _screenMode = MutableStateFlow(ScreenMode.TRACKING)
    val screenMode: StateFlow<ScreenMode> = _screenMode.asStateFlow()

    fun updateScreenMode(mode: ScreenMode) {
        if (mode != ScreenMode.CONFIGURATION) {
            _selectedFieldForMove.value = null
        }
        _screenMode.value = mode
    }

    // Filter and sort the segments from the repository:
    // TODO: also filter for activity type.
    val activeLiveSegments: StateFlow<List<LiveSegment>> = combine(
        liveSegmentsRepository.liveSegments,
        banalServiceRepository.bSportType
    ) { allLiveSegments, currentBSportType ->
        allLiveSegments.filter { segment ->
            ( segment.staticData.summary.bSportType == currentBSportType
                    || currentBSportType == BSportType.UNKNOWN)
                    && segment.liveData.segmentStatus != LiveSegmentStatus.FAR_FAR_AWAY
        }
            .sortedWith(
                compareByDescending<LiveSegment> {
                    // Priority 1: Status
                    when(it.liveData.segmentStatus) {
                        LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH -> 4
                        LiveSegmentStatus.ON_SEGMENT -> 3
                        LiveSegmentStatus.APPROACHING -> 2
                        LiveSegmentStatus.FINISHED -> 1
                        else -> 0
                    }
                }.thenBy {
                    // Priority 2: Conditional tie-breaker (REQ-LIV-005: strictly Double numeric values)
                    when(it.liveData.segmentStatus) {
                        // If we are ON the segment, prioritize by remaining distance (finish line)
                        LiveSegmentStatus.ON_SEGMENT,
                        LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH -> it.liveData.remainingDistance_raw

                        // If we are APPROACHING, prioritize by distance to the start line
                        LiveSegmentStatus.APPROACHING -> it.liveData.distanceToStart_raw

                        // For the other cases, sort by segment offset (closest to athlete)
                        else -> it.liveData.segmentOffset_raw
                    }
                }
            )
    }.flowOn(defaultDispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun interface TimeProvider {
        fun currentTimeMillis(): Long
    }

    var timeProvider: TimeProvider = TimeProvider { System.currentTimeMillis() }

    private val settingsDataStore = SettingsDataStore.getInstance(application)
    private val tuningPreferencesDataStore by lazy { TuningPreferencesDataStore.getInstance(application) }
    private val _tuningConfig = MutableStateFlow(TuningConfig())
    val tuningConfig: StateFlow<TuningConfig> = _tuningConfig.asStateFlow()
    private val registeredSparklineFieldIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val zoneDisplayOptionsMap = ConcurrentHashMap<SettingsDataStore.ZoneType, ZoneDisplayOptions>()
    @Volatile private var hrvDisplayOptions: ZoneDisplayOptions = ZoneDisplayOptions()
    @Volatile private var wPrimeDisplayOptions: ZoneDisplayOptions = ZoneDisplayOptions()
    @Volatile private var latestSettingsSnapshot: SettingsSnapshot = SettingsSnapshot.DEFAULT
    private val cachedThresholdMarkersMap = ConcurrentHashMap<SettingsDataStore.ZoneType, List<ZoneThresholdMarker>>()
    @Volatile private var zoneVisualsVersion: Int = 0
    private val zoneCutoffsMap = ConcurrentHashMap<SettingsDataStore.ZoneType, List<Int>>(
        mapOf(
            SettingsDataStore.ZoneType.HR_RUN to listOf(132, 145, 158, 171),
            SettingsDataStore.ZoneType.HR_BIKE to listOf(127, 140, 153, 166),
            SettingsDataStore.ZoneType.PWR_BIKE to listOf(149, 203, 243, 284, 324, 405)
        )
    )
    private val defaultZoneColor = Color.Transparent

    @Volatile private var currentEffectiveWPrimeKj: Double = SettingsDataStore.DEFAULT_W_PRIME_KJ.toDouble()
    private val wPrimeStaleJob = AtomicReference<Job?>(null)

    // Pre-load the zone colors into a list for efficient access. The order is important.
    private val zoneColors: List<Color> = listOf(
        Color(ContextCompat.getColor(application, R.color.zone_1)),
        Color(ContextCompat.getColor(application, R.color.zone_2)),
        Color(ContextCompat.getColor(application, R.color.zone_3)),
        Color(ContextCompat.getColor(application, R.color.zone_4)),
        Color(ContextCompat.getColor(application, R.color.zone_5)),
        Color(ContextCompat.getColor(application, R.color.zone_6)),
        Color(ContextCompat.getColor(application, R.color.zone_7))
    )

    private val hrvZoneLabels: List<String> by lazy {
        listOf(
            application.getString(R.string.hrv_preview_pill_aerobic),
            application.getString(R.string.hrv_preview_pill_transition),
            application.getString(R.string.hrv_preview_pill_anaerobic)
        )
    }
    private val rdFormLabels: List<String> by lazy { RunningDynamicsFormGaugeMath.resolveFormBandLabels(application) }

    @Volatile private var targetMmpPrWindow = MmpPrReferenceWindow.ALL_TIME
    private val _powerBenchmarks = MutableStateFlow(MmpPrReferenceWindow.ALL_TIME to emptyMap<Int, Double>())
    private val benchmarkRefreshRequests = Channel<MmpPrReferenceWindow?>(Channel.CONFLATED)
    private val latestArtifactRateByDevice = ConcurrentHashMap<String, Double>()
    @Volatile
    private var mmpCurveActive: Boolean = false

    init {
        observeHistoricalPowerBenchmarks()
        observeTuningConfig()
        observeZoneDisplayOptions()
        observeWPrimeKj()
        observeMapState()
        observeSparklineRegistration()
        // Load both the main UI state and the activity type
        loadSensorFieldStates()
        observeMmpFilterRegistration()
        observeSparklineUpdates()
        observeWPrimeFreshness()
        observeElevationPathPoints()
        loadActivityType()
        observeTrackingMode()
    }

    private fun observeHistoricalPowerBenchmarks() {
        benchmarkRefreshRequests.trySend(null)
        viewModelScope.launch(ioDispatcher) {
            for (requestedWindow in benchmarkRefreshRequests) {
                refreshHistoricalPowerBenchmarks(requestedWindow ?: targetMmpPrWindow)
            }
        }
        viewModelScope.launch(ioDispatcher) {
            MmpSensorFilterHelper.safeMmpPrReferenceWindowFlow(application).collect { window ->
                targetMmpPrWindow = window
                benchmarkRefreshRequests.trySend(window)
            }
        }
        viewModelScope.launch(ioDispatcher) {
            workoutRepository.workoutMutationEvents.collect {
                benchmarkRefreshRequests.trySend(null)
            }
        }
    }

    private fun refreshHistoricalPowerBenchmarks(window: MmpPrReferenceWindow = targetMmpPrWindow) {
        try {
            val loaded = MmpSensorFilterHelper.loadBenchmarksForWindow(workoutRepository, window)
            if (targetMmpPrWindow == window) _powerBenchmarks.value = window to loaded
        } catch (t: Throwable) {
            t.rethrowIfCancellation()
        }
    }

    /**
     * Keeps singleton sparkline buffer registrations synchronized with persisted tile configs
     * on the 0-Hz configuration flow (preserving background 5-min accumulation on inactive tabs)
     * and unregisters removed or disabled tiles cleanly (`REQ-STB-040.1`).
     */
    private fun observeSparklineRegistration() {
        viewModelScope.launch {
            trackingViewsRepository.getSensorFieldConfigsForView(viewId).collect { configs ->
                val activeGraphIds = HashSet<Long>(configs.size)
                for (config in configs) {
                    if (config.showGraph) {
                        activeGraphIds.add(config.sensorFieldId)
                        banalServiceRepository.registerSparklineBuffer(
                            sensorFieldId = config.sensorFieldId,
                            horizonSeconds = config.graphHorizonSeconds,
                            sensorType = config.sensorType,
                            filterType = config.filterType,
                            filterConstant = config.filterConstant,
                            sourceDeviceName = config.sourceDeviceName,
                            sourceDeviceId = config.sourceDeviceId
                        )
                        registeredSparklineFieldIds.add(config.sensorFieldId)
                    } else if (registeredSparklineFieldIds.remove(config.sensorFieldId)) {
                        banalServiceRepository.removeSparklineBuffer(config.sensorFieldId)
                    }
                }
                for (ownedId in registeredSparklineFieldIds.toList()) {
                    if (ownedId !in activeGraphIds && registeredSparklineFieldIds.remove(ownedId)) {
                        banalServiceRepository.removeSparklineBuffer(ownedId)
                    }
                }
            }
        }
    }

    /**
     * Proactively registers all 8 MMP filters whenever `showMmpCurve` is active or toggled ON,
     * and replays registration on late `BANALService` binding/reconnect (REQ-TRK-058.7, ATT-9719).
     */
    private fun observeMmpFilterRegistration() {
        viewModelScope.launch {
            trackingViewsRepository.getTrackingViewInfoFlow(viewId)
                .map { it?.showMmpCurve ?: false }
                .distinctUntilChanged()
                .collect { enabled ->
                    mmpCurveActive = enabled
                    if (enabled) MmpSensorFilterHelper.registerMmpFilters(banalServiceRepository)
                }
        }
        val connectedFlow = try { banalServiceRepository.isServiceConnected } catch (_: Throwable) { null } ?: return
        viewModelScope.launch {
            try {
                connectedFlow.collect { connected ->
                    if (connected && mmpCurveActive) MmpSensorFilterHelper.registerMmpFilters(banalServiceRepository)
                }
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                // Ignore unstubbed relaxed mocks in isolated JVM tests
            }
        }
    }

    /**
     * Observes tracking mode transitions from the repository to clear sparkline buffers
     * when transitioning from READY to TRACKING (REQ-TRK-059.10, ATT-6689).
     */
    private fun observeTrackingMode() {
        val modeLiveData = try {
            banalServiceRepository.trackingMode
        } catch (_: Throwable) {
            null
        } ?: return

        viewModelScope.launch {
            var previousMode: TrackingMode? = null
            try {
                modeLiveData.asFlow().collect { mode ->
                    if (previousMode == TrackingMode.READY && mode == TrackingMode.TRACKING) {
                        clearSparklineBuffers()
                    }
                    previousMode = mode
                }
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                // Ignore test environment errors
            }
        }
    }

    private fun hasValidFilesDir(): Boolean {
        val appContext = application.applicationContext ?: application
        return try { !appContext.filesDir?.path.isNullOrEmpty() } catch (_: Throwable) { false }
    }

    /**
     * Subscribes non-blockingly to [TuningPreferencesDataStore.tuningConfigFlow] so initial SQLite
     * sensor field loading never waits for DataStore I/O (REQ-UI-409.3).
     */
    private fun observeTuningConfig() {
        if (!hasValidFilesDir()) return

        viewModelScope.launch {
            tuningPreferencesDataStore.tuningConfigFlow
                .distinctUntilChanged()
                .collect { config ->
                    _tuningConfig.value = config
                    _uiState.update { current ->
                        current.copy(tuningConfig = config)
                    }
                    refreshActiveZoneGaugeVisuals()
                }
        }
    }

    private fun observeZoneDisplayOptions() {
        if (!hasValidFilesDir()) return

        viewModelScope.launch {
            try {
                settingsDataStore.snapshotFlow.collect { snapshot ->
                    latestSettingsSnapshot = snapshot
                    zoneDisplayOptionsMap[SettingsDataStore.ZoneType.HR_RUN] = snapshot.hrRunDisplayOptions
                    zoneDisplayOptionsMap[SettingsDataStore.ZoneType.HR_BIKE] = snapshot.hrBikeDisplayOptions
                    zoneDisplayOptionsMap[SettingsDataStore.ZoneType.PWR_BIKE] = snapshot.pwrBikeDisplayOptions
                    hrvDisplayOptions = snapshot.hrvDisplayOptions
                    wPrimeDisplayOptions = snapshot.wPrimeDisplayOptions
                    zoneCutoffsMap[SettingsDataStore.ZoneType.HR_RUN] = snapshot.hrRunZoneMax
                    zoneCutoffsMap[SettingsDataStore.ZoneType.HR_BIKE] = snapshot.hrBikeZoneMax
                    zoneCutoffsMap[SettingsDataStore.ZoneType.PWR_BIKE] = snapshot.pwrBikeZoneMax
                    refreshActiveZoneGaugeVisuals()
                }
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                // Graceful fallback in test environments without DataStore file storage
            }
        }
    }

    private fun loadActivityType() {
        viewModelScope.launch {
            // Use the new repository function to get the activity type
            _activityType.value = trackingViewsRepository.getActivityTypeForView(viewId)
        }
    }

    private fun scheduleWPrimeStaleCheck() {
        if (!_isUiActive.value) return
        val newJob = viewModelScope.launch {
            delay(WPrimeBatteryMath.STALE_TIMEOUT_MS)
            markWPrimeBalFieldsStale()
        }
        wPrimeStaleJob.getAndSet(newJob)?.cancel()
    }

    private fun cancelWPrimeStaleCheck() {
        wPrimeStaleJob.getAndSet(null)?.cancel()
    }

    private fun observeWPrimeKj() {
        if (!hasValidFilesDir()) return

        viewModelScope.launch {
            try {
                settingsDataStore.wPrimeKjFlow.collect { configuredWPrime ->
                    val newWPrimeKj = (configuredWPrime?.takeIf { it.isFinite() && it > 0.0f } ?: SettingsDataStore.DEFAULT_W_PRIME_KJ).toDouble()
                    if (currentEffectiveWPrimeKj != newWPrimeKj) {
                        currentEffectiveWPrimeKj = newWPrimeKj
                        refreshWPrimeFieldsForCapacityChange(newWPrimeKj)
                    }
                }
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                android.util.Log.w("TrackingViewModel", "Failed to collect wPrimeKjFlow from DataStore", t)
            }
        }
    }

    private fun refreshWPrimeFieldsForCapacityChange(newWPrimeKj: Double) {
        val sportType = banalServiceRepository.activityType.value.sportType
        val tuning = _tuningConfig.value
        val nowMs = timeProvider.currentTimeMillis()
        _uiState.update { current ->
            val updated = TrackingSparklineResolver.refreshWPrimeFieldsForCapacityChange(
                fields = current.fields,
                newWPrimeKj = newWPrimeKj,
                sportType = sportType,
                tuningConfig = tuning,
                nowMs = nowMs,
                zoneTypeResolver = ::getZoneType,
                zoneCutoffsResolver = ::resolveZoneCutoffs
            )
            if (updated !== current.fields) current.copy(fields = updated) else current
        }
    }

    private fun markWPrimeBalFieldsStale() {
        _uiState.update { current ->
            var changed = false
            val updatedFields = current.fields.map { field ->
                if (field.sensorType == SensorType.W_PRIME_BAL &&
                    (field.wPrimeBatteryState?.isStale == false || field.zoneColor != defaultZoneColor)
                ) {
                    changed = true
                    field.copy(
                        zoneColor = defaultZoneColor,
                        wPrimeBatteryState = field.wPrimeBatteryState?.copy(
                            isStale = true,
                            batteryFraction = null,
                            isWarning = false
                        )
                    )
                } else {
                    field
                }
            }
            if (changed) current.copy(fields = updatedFields) else current
        }
    }

    override fun onCleared() {
        super.onCleared()
        cancelWPrimeStaleCheck()
        benchmarkRefreshRequests.close()
        val ownedIds = registeredSparklineFieldIds.toList()
        registeredSparklineFieldIds.clear()
        ownedIds.forEach { banalServiceRepository.removeSparklineBuffer(it) }
    }

    private fun observeMapState() {
        viewModelScope.launch {
            TrackingMapStateFlowBuilder.buildMapStateFlow(
                TrackingMapStateSources(
                    viewInfoFlow = trackingViewsRepository.getTrackingViewInfoFlow(viewId),
                    isUiActiveFlow = _isUiActive,
                    liveSegmentsRepository = liveSegmentsRepository,
                    activeLiveSegmentsFlow = activeLiveSegments,
                    routesRepository = routesRepository,
                    banalServiceRepository = banalServiceRepository,
                    startMarkerTitleProvider = { application.getString(R.string.Start) },
                    currentStateProvider = { _mapState.value }
                )
            ).collect { newMapState ->
                // REQ-UI-326 / REQ-UI-2793 / REQ-STB-028.4: Keep mapState strictly decoupled from _uiState so
                // 1-Hz GPS speed, bearing, and track updates never recompose the sensor grid.
                _mapState.value = newMapState
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Suppress("LongMethod", "CyclomaticComplexMethod")
    private fun loadSensorFieldStates() {
        viewModelScope.launch {
            var cachedConfigs: List<SensorFieldConfig>? = null
            var cachedActivityType: ActivityType? = null
            var cachedZoneVisualsVersion: Int = -1
            var cachedBaseFields: List<SensorFieldState> = emptyList()

            _isUiActive.flatMapLatest { active ->
                if (!active) {
                    emptyFlow()
                } else {
                    combine(
                        combine(
                            trackingViewsRepository.getSensorFieldConfigsForView(viewId),
                            banalServiceRepository.allFilteredSensorData,
                            trackingViewsRepository.getTrackingViewInfoFlow(viewId),
                            trackingViewsRepository.getSectionDividersFlow(viewId),
                            _powerBenchmarks
                        ) { configs, allSensorData, viewInfo, sectionDividers, benchmarkPair ->
                            SensorFieldPipelineInput(configs, allSensorData, viewInfo, sectionDividers, benchmarkPair)
                        },
                        banalServiceRepository.activityType
                    ) { input, currentActivity ->
                        val configs = input.configs
                        val allSensorData = input.allSensorData
                        val viewInfo = input.viewInfo
                        val (mmpRefWindow, powerBenchmarks) = input.benchmarkPair
                        // --- Step 1: Create or reuse the base state from the latest configurations ---
                        val currentZoneVisualsVersion = zoneVisualsVersion
                        val baseFields = if (configs == cachedConfigs && currentActivity == cachedActivityType && currentZoneVisualsVersion == cachedZoneVisualsVersion && cachedBaseFields.isNotEmpty()) {
                            cachedBaseFields
                        } else {
                            val newBaseFields = configs.map { config ->
                                val uniqueHash = Objects.hash(config.sensorType, config.filterType, config.filterConstant, config.sourceDeviceName)
                                val deviceIdHash = if (config.sourceDeviceId > 0L) {
                                    Objects.hash(config.sensorType, config.filterType, config.filterConstant, config.sourceDeviceId)
                                } else 0
                                var filterDescription = config.filterType
                                    .getShortSummary(application, config.filterConstant)
                                if (config.sourceDeviceName != null) {
                                    filterDescription = if (filterDescription.isNotEmpty()) {
                                        "${config.sourceDeviceName}: $filterDescription"
                                    } else {
                                        config.sourceDeviceName
                                    }
                                }

                                val zoneType = getZoneType(config.sensorType, currentActivity.sportType)
                                val displayOptions = resolveDisplayOptions(config.sensorType, currentActivity.sportType)

                                val isBike = (currentActivity.sportType == BSportType.BIKE)
                                val isPedalBalance = (config.sensorType == SensorType.PEDAL_POWER_BALANCE)
                                val initialPedalBalanceState = if (isPedalBalance && isBike) {
                                    PedalPowerBalanceMath.calculateBalanceState(null)
                                } else null
                                val initialValue = if (isPedalBalance && initialPedalBalanceState != null) {
                                    PedalPowerBalanceMath.formatBalanceString(initialPedalBalanceState)
                                } else {
                                    "--"
                                }

                                val sport = currentActivity.sportType
                                val tuning = _tuningConfig.value
                                val rd = RunningDynamicsFormGaugeMath
                                val initialZoneGauge = if (!config.showBar) null else when {
                                    config.sensorType == SensorType.HRV_DFA_A1 ->
                                        HrvZoneIndicator.calculateZoneGaugeState(
                                            null, tuning.dfaA1ThresholdT1, tuning.dfaA1ThresholdT2, hrvZoneLabels
                                        )
                                    rd.isFormGaugeSensor(config.sensorType) -> rd.resolveCockpitFormGaugeState(
                                        config.sensorType, sport, true, null, rdFormLabels
                                    )
                                    else -> calculateZoneGaugeState(zoneType, null)
                                }
                                val initialPedalBalance = if (config.showBar && isBike) {
                                    initialPedalBalanceState
                                } else null
                                val initialGctBalance = rd.resolveCockpitGctBalanceState(
                                    config.sensorType, sport, config.showBar, null
                                )
                                val initialWPrimeState = if (config.showBar && isBike && config.sensorType == SensorType.W_PRIME_BAL) {
                                    WPrimeBatteryMath.calculateBatteryState(
                                        remainingKj = null,
                                        totalKj = currentEffectiveWPrimeKj,
                                        timestampMs = 0L
                                    )
                                } else null

                                val sparklineSamples = if (config.showGraph) {
                                    val buffer = banalServiceRepository.registerSparklineBuffer(
                                        sensorFieldId = config.sensorFieldId,
                                        horizonSeconds = config.graphHorizonSeconds,
                                        sensorType = config.sensorType,
                                        filterType = config.filterType,
                                        filterConstant = config.filterConstant,
                                        sourceDeviceName = config.sourceDeviceName,
                                        sourceDeviceId = config.sourceDeviceId
                                    )
                                    registeredSparklineFieldIds.add(config.sensorFieldId)
                                    buffer.getSamples()
                                } else {
                                    if (registeredSparklineFieldIds.remove(config.sensorFieldId)) {
                                        banalServiceRepository.removeSparklineBuffer(config.sensorFieldId)
                                    }
                                    emptyList()
                                }
                                val sparklineSpanSeconds = if (config.showGraph) {
                                    banalServiceRepository.getSparklineSpanSeconds(config.sensorFieldId)
                                } else {
                                    0
                                }

                                val currentTuning = _tuningConfig.value
                                val initialSignalQuality = if (config.sensorType == SensorType.HRV_DFA_A1) {
                                    banalServiceRepository.resolveHrvDeviceStatus(
                                        config.sourceDeviceName
                                    ).signalQualityStatus
                                } else null
                                val initialSparklineZoneThresholds = if (config.showGraph) {
                                    resolveSparklineZoneThresholds(
                                        sensorType = config.sensorType,
                                        sportType = currentActivity.sportType,
                                        graphColor = config.graphColor,
                                        tuningConfig = currentTuning,
                                        signalQuality = initialSignalQuality
                                    )
                                } else null
                                val (initialSparklineYMin, initialSparklineYMax) = resolveSparklineYAxisBoundsForField(
                                    sensorType = config.sensorType,
                                    showGraph = config.showGraph
                                )
                                SensorFieldState(
                                    configHash = uniqueHash,
                                    sensorFieldId = config.sensorFieldId,
                                    rowNr = config.rowNr,
                                    colNr = config.colNr,
                                    viewSize = config.viewSize,
                                    label = application.getString(config.sensorType.shortNameId),
                                    filterDescription = filterDescription,
                                    value = initialValue,
                                    units = application.getString(MyHelper.getShortUnitsId(config.sensorType)),
                                    zoneColor = defaultZoneColor,
                                    zoneDisplayOptions = displayOptions,
                                    zoneGaugeState = initialZoneGauge,
                                    pedalBalanceState = initialPedalBalance,
                                    groundContactBalanceState = initialGctBalance,
                                    wPrimeBatteryState = initialWPrimeState,
                                    sensorType = config.sensorType,
                                    showValue = config.showValue,
                                    showBar = config.showBar,
                                    showGraph = config.showGraph,
                                    graphHorizonSeconds = config.graphHorizonSeconds,
                                    sparklineSamples = sparklineSamples,
                                    sparklineSpanSeconds = sparklineSpanSeconds,
                                    graphColor = config.graphColor,
                                    sparklineZoneThresholds = initialSparklineZoneThresholds,
                                    sparklineYAxisMin = initialSparklineYMin,
                                    sparklineYAxisMax = initialSparklineYMax,
                                    colWeight = config.colWeight,
                                    dfaA1ThresholdT1 = currentTuning.dfaA1ThresholdT1,
                                    dfaA1ThresholdT2 = currentTuning.dfaA1ThresholdT2,
                                    hrvSignalQualityStatus = initialSignalQuality,
                                    sourceDeviceName = config.sourceDeviceName,
                                    sourceDeviceId = config.sourceDeviceId,
                                    deviceIdConfigHash = deviceIdHash,
                                    filterType = config.filterType,
                                    filterConstant = config.filterConstant
                                )
                            }
                            cachedConfigs = configs
                            cachedActivityType = currentActivity
                            cachedZoneVisualsVersion = currentZoneVisualsVersion
                            cachedBaseFields = newBaseFields
                            newBaseFields
                        }

                        // --- Step 2: Apply live sensor data to the base state ---
                        val finalFields = applySensorData(baseFields, allSensorData, currentActivity)

                        // --- Step 3: Package snapshot decoupled from volatile mapState (REQ-UI-2793) ---
                        val showElevation = viewInfo?.showElevationProfile ?: false
                        val showMmp = viewInfo?.showMmpCurve ?: false
                        val mmpData = if (showMmp) {
                            MmpSensorFilterHelper.extractMmpCurveData(allSensorData, powerBenchmarks, mmpRefWindow)
                        } else {
                            LiveMmpCurveData(referencePoints = powerBenchmarks, referenceWindow = mmpRefWindow)
                        }
                        ComputedScreenSnapshot(
                            fields = finalFields,
                            sectionDividers = input.sectionDividers,
                            showMap = viewInfo?.showMap ?: false,
                            showLiveSegments = viewInfo?.showLiveSegments ?: false,
                            showElevationProfile = showElevation,
                            showLiveClimbs = viewInfo?.showLiveClimbs ?: true,
                            showNavigationHints = viewInfo?.showNavigationHints ?: true,
                            showLapButton = viewInfo?.showLapButton ?: true,
                            showBikeBell = viewInfo?.showBikeBell ?: false,
                            showMmpCurve = showMmp,
                            showRadarLight = viewInfo?.showRadarLight ?: false,
                            elevationProfileScope = viewInfo?.elevationProfileScope ?: ElevationProfileScope.FULL_ROUTE,
                            elevationProfileLookahead = viewInfo?.elevationProfileLookahead ?: 2000,
                            mmpCurveData = mmpData,
                            mmpReferencePoints = powerBenchmarks
                        )
                    }.flowOn(defaultDispatcher)
                }
            }.collect { snap ->
                _uiState.update { current ->
                    current.copy(
                        fields = snap.fields,
                        sectionDividers = snap.sectionDividers,
                        tuningConfig = _tuningConfig.value,
                        showMap = snap.showMap,
                        showLiveSegments = snap.showLiveSegments,
                        showElevationProfile = snap.showElevationProfile,
                        showLiveClimbs = snap.showLiveClimbs,
                        showNavigationHints = snap.showNavigationHints,
                        showLapButton = snap.showLapButton,
                        showBikeBell = snap.showBikeBell,
                        showMmpCurve = snap.showMmpCurve,
                        showRadarLight = snap.showRadarLight,
                        elevationProfileScope = snap.elevationProfileScope,
                        elevationProfileLookahead = snap.elevationProfileLookahead,
                        pathPoints = if (snap.showElevationProfile) current.pathPoints else emptyList(),
                        mmpCurveData = snap.mmpCurveData,
                        mmpReferencePoints = snap.mmpReferencePoints
                    )
                }
            }
        }
    }

    /**
     * Keeps steady-value `showGraph` sparklines progressing at 1 Hz even when `_allFilteredSensorData`
     * conflates unchanged telemetry snapshots (REQ-UI-2800.1). Wakes 0 times when off-screen or without sparklines.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeSparklineUpdates() {
        val tickFlow = try {
            banalServiceRepository.sparklineTick
        } catch (_: Throwable) {
            null
        } ?: return

        viewModelScope.launch {
            combine(
                _isUiActive,
                trackingViewsRepository.getSensorFieldConfigsForView(viewId).map { list -> list.any { it.showGraph } }
            ) { active, hasSparklines -> active && hasSparklines }
                .distinctUntilChanged()
                .flatMapLatest { enabled ->
                    if (enabled) tickFlow.filter { it > 0L } else emptyFlow()
                }
                .collect {
                    _uiState.update { current ->
                        var changed = false
                        val updatedFields = current.fields.map { field ->
                            if (field.showGraph) {
                                val currentSamples = banalServiceRepository.getSparklineSamples(field.sensorFieldId)
                                val currentSpan = banalServiceRepository.getSparklineSpanSeconds(field.sensorFieldId)
                                if (field.sparklineSamples != currentSamples || field.sparklineSpanSeconds != currentSpan) {
                                    changed = true
                                    field.copy(
                                        sparklineSamples = currentSamples,
                                        sparklineSpanSeconds = currentSpan
                                    )
                                } else {
                                    field
                                }
                            } else {
                                field
                            }
                        }
                        if (changed) current.copy(fields = updatedFields) else current
                    }
                }
        }
    }

    /**
     * Keeps the `W_PRIME_BAL` stale watchdog alive during steady numeric values while `_allFilteredSensorData`
     * conflates unchanged snapshots, without triggering UI recompositions (REQ-UI-2800.1).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeWPrimeFreshness() {
        val heartbeatFlow = try {
            banalServiceRepository.wPrimeTelemetryHeartbeat
        } catch (_: Throwable) {
            null
        } ?: return

        viewModelScope.launch {
            combine(
                _isUiActive,
                trackingViewsRepository.getSensorFieldConfigsForView(viewId).map { list ->
                    list.any { it.sensorType == SensorType.W_PRIME_BAL }
                }
            ) { active, hasWPrime -> active && hasWPrime }
                .distinctUntilChanged()
                .flatMapLatest { enabled ->
                    if (enabled) heartbeatFlow.filter { it > 0L } else emptyFlow()
                }
                .collect {
                    scheduleWPrimeStaleCheck()
                    val current = _uiState.value
                    if (current.fields.any { it.sensorType == SensorType.W_PRIME_BAL && (it.wPrimeBatteryState?.isStale == true || it.zoneColor == defaultZoneColor) }) {
                        val latestData = banalServiceRepository.allFilteredSensorData.value
                        val currentActivity = banalServiceRepository.activityType.value
                        val refreshedFields = applySensorData(current.fields, latestData, currentActivity)
                        if (refreshedFields !== current.fields) {
                            _uiState.update { it.copy(fields = refreshedFields) }
                        }
                    }
                }
        }
    }

    /**
     * Decouples live [BANALServiceRepository.currentPathPoints] from [loadSensorFieldStates],
     * observing path points strictly when active and the elevation profile is enabled (REQ-TRK-042.4, REQ-STB-040.1).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeElevationPathPoints() {
        viewModelScope.launch {
            combine(
                _isUiActive,
                trackingViewsRepository.getTrackingViewInfoFlow(viewId).map { it?.showElevationProfile ?: false }
            ) { active, showElevation -> active to showElevation }
                .distinctUntilChanged()
                .flatMapLatest { (active, showElevation) ->
                    when {
                        !active -> emptyFlow()
                        showElevation -> banalServiceRepository.currentPathPoints
                        else -> flowOf(emptyList())
                    }
                }
                .collect { points ->
                    _uiState.update { current ->
                        if (current.pathPoints != points) {
                            current.copy(pathPoints = points)
                        } else {
                            current
                        }
                    }
                }
        }
    }

    // Helper function to keep the logic clean
    private fun applySensorData(
        currentFields: List<SensorFieldState>,
        allSensorData: List<FilteredSensorData<*>>,
        activityType: ActivityType
    ): List<SensorFieldState> {
        // 1. Index fields in O(N) by structural key with legacy hash fallback for test fixtures.
        val indicesByDeviceIdKey = HashMap<SensorDeviceIdKey, MutableList<Int>>()
        val indicesByFilterKey = HashMap<SensorFilterKey, MutableList<Int>>()
        val legacyByDeviceIdHash = HashMap<Int, MutableList<Int>>()
        val legacyByHash = HashMap<Int, MutableList<Int>>()
        for (i in currentFields.indices) {
            val f = currentFields[i]
            val sType = f.sensorType
            val fType = f.filterType
            if (sType != null && fType != null && f.filterConstant.isFinite()) {
                val cBits = normalizeDoubleBits(f.filterConstant)
                if (f.sourceDeviceId > 0L) {
                    val devKey = SensorDeviceIdKey(sType, fType, cBits, f.sourceDeviceId)
                    indicesByDeviceIdKey.getOrPut(devKey) { mutableListOf() }.add(i)
                }
                val fltKey = SensorFilterKey(sType, fType, cBits, f.sourceDeviceName)
                indicesByFilterKey.getOrPut(fltKey) { mutableListOf() }.add(i)
            } else {
                if (f.sourceDeviceId > 0L && f.deviceIdConfigHash != 0) {
                    legacyByDeviceIdHash.getOrPut(f.deviceIdConfigHash) { mutableListOf() }.add(i)
                }
                legacyByHash.getOrPut(f.configHash) { mutableListOf() }.add(i)
            }
        }
        val updatedFields = currentFields.toMutableList()
        var hasChanged = false
        for (sensorData in allSensorData) {
            val cBits = normalizeDoubleBits(sensorData.filterConstant)
            val sType = sensorData.sensorType
            val fType = sensorData.filterType
            val fltKey = SensorFilterKey(sType, fType, cBits, sensorData.deviceName)
            val structuralMatch = if (sensorData.deviceId > 0L) {
                indicesByDeviceIdKey[SensorDeviceIdKey(sType, fType, cBits, sensorData.deviceId)]
                    ?: indicesByFilterKey[fltKey]
            } else {
                indicesByFilterKey[fltKey]
            }
            val hasLegacy = legacyByHash.isNotEmpty() || legacyByDeviceIdHash.isNotEmpty()
            val matchingIndices = structuralMatch ?: if (hasLegacy) {
                val uniqueHash = Objects.hash(sType, fType, sensorData.filterConstant, sensorData.deviceName)
                val idHash = if (sensorData.deviceId > 0L) {
                    Objects.hash(sType, fType, sensorData.filterConstant, sensorData.deviceId)
                } else 0
                if (idHash != 0) legacyByDeviceIdHash[idHash] ?: legacyByHash[uniqueHash] else legacyByHash[uniqueHash]
            } else null
            if (sType == SensorType.HRV_ARTIFACT_RATE) {
                val rate = (sensorData.value as? Number)?.toDouble()
                val deviceKey = artifactDeviceKey(sensorData.deviceName)
                if (rate == null) latestArtifactRateByDevice.remove(deviceKey)
                else latestArtifactRateByDevice[deviceKey] = rate
                val gateThreshold = _tuningConfig.value.hrvArtifactGateThresholdPercent.toDouble()
                val isGated = (rate ?: 0.0) > gateThreshold
                for (i in updatedFields.indices) {
                    val f = updatedFields[i]
                    val sameDev = f.sourceDeviceName == sensorData.deviceName
                    val isDfaBlank = f.sensorType == SensorType.HRV_DFA_A1 && sameDev
                    val isPlaceholder = f.value == "--" || f.value == "--.--"
                    if (isDfaBlank && isPlaceholder && f.isArtifactGated != isGated) {
                        updatedFields[i] = f.copy(isArtifactGated = isGated)
                        hasChanged = true
                    }
                }
            }
            if (matchingIndices != null) {
                val isPedalBalance = (sType == SensorType.PEDAL_POWER_BALANCE)
                val newPedalBalanceState = if (isPedalBalance) {
                    PedalPowerBalanceMath.calculateBalanceState(sensorData.value as? Number)
                } else null
                val newFormattedValue = if (isPedalBalance && newPedalBalanceState != null) {
                    PedalPowerBalanceMath.formatBalanceString(newPedalBalanceState)
                } else sensorData.stringValue ?: "--"
                val numericValue = (sensorData.value as? Number)?.toDouble()
                val isWPrimeBal = (sType == SensorType.W_PRIME_BAL)
                val newWPrimeBatteryState = if (isWPrimeBal) {
                    val nowMs = timeProvider.currentTimeMillis()
                    WPrimeBatteryMath.calculateBatteryState(
                        remainingKj = numericValue, totalKj = currentEffectiveWPrimeKj,
                        timestampMs = nowMs, nowMs = nowMs
                    ).also { if (!it.isStale) scheduleWPrimeStaleCheck() else cancelWPrimeStaleCheck() }
                } else null
                val isDfaA1 = (sType == SensorType.HRV_DFA_A1)
                val hrvStatus = if (isDfaA1) {
                    banalServiceRepository.resolveHrvDeviceStatus(sensorData.deviceName)
                } else null
                val sigQ = hrvStatus?.signalQualityStatus
                val isSmoothedHrv = sigQ == HrvSignalQualityStatus.SMOOTHED_STREAM ||
                    sigQ == HrvSignalQualityStatus.QUANTIZED_SYNTHETIC
                val tuning = _tuningConfig.value
                val wPrimeColor = if (newWPrimeBatteryState?.isStale == false) {
                    newWPrimeBatteryState.batteryColor
                } else defaultZoneColor
                val newZoneColor = when {
                    isWPrimeBal -> wPrimeColor
                    isDfaA1 -> HrvZoneIndicator.calculateZoneColor(
                        numericValue, tuning.dfaA1ThresholdT1, tuning.dfaA1ThresholdT2, defaultZoneColor, isSmoothedHrv
                    )
                    else -> calculateZoneColor(sensorData, activityType)
                }
                val zoneType = getZoneType(sType, activityType.sportType)
                val displayOptions = resolveDisplayOptions(sType, activityType.sportType)
                val rd = RunningDynamicsFormGaugeMath
                val rawZoneGaugeState = when {
                    isDfaA1 -> HrvZoneIndicator.calculateZoneGaugeState(
                        numericValue, tuning.dfaA1ThresholdT1, tuning.dfaA1ThresholdT2, hrvZoneLabels
                    )
                    rd.isFormGaugeSensor(sType) -> rd.resolveCockpitFormGaugeState(
                        sType, activityType.sportType, true, numericValue, rdFormLabels
                    )
                    else -> calculateZoneGaugeState(zoneType, numericValue)
                }
                val devKey = artifactDeviceKey(sensorData.deviceName)
                val effectiveArtifactRate = if (isDfaA1) {
                    latestArtifactRateByDevice[devKey] ?: hrvStatus?.artifactRatePercent
                } else null
                val currentSignalQuality = sigQ
                val isArtifactGated = isDfaA1 && numericValue == null && ((effectiveArtifactRate ?: 0.0) > tuning.hrvArtifactGateThresholdPercent.toDouble())

                // 3. Update every matching field index directly in O(1).
                val isBike = (activityType.sportType == BSportType.BIKE)
                for (index in matchingIndices) {
                    val fieldToUpdate = updatedFields[index]
                    val fieldZoneGaugeState = if (fieldToUpdate.showBar) rawZoneGaugeState else null
                    val fieldPedalBalanceState = if (fieldToUpdate.showBar && isBike) newPedalBalanceState else null
                    val fieldGctBalanceState = rd.resolveCockpitGctBalanceState(
                        sType, activityType.sportType, fieldToUpdate.showBar, sensorData.value as? Number
                    )
                    val fieldWPrimeBatteryState = if (fieldToUpdate.showBar && isBike && isWPrimeBal) newWPrimeBatteryState else null
                    val newIsArtifactGated = if (isDfaA1) isArtifactGated else fieldToUpdate.isArtifactGated
                    val newSignalQuality = if (isDfaA1) currentSignalQuality else fieldToUpdate.hrvSignalQualityStatus
                    val newSparklineThresholds = if (fieldToUpdate.showGraph) {
                        resolveSparklineZoneThresholds(
                            sensorType = sensorData.sensorType,
                            sportType = activityType.sportType,
                            graphColor = fieldToUpdate.graphColor,
                            tuningConfig = tuning,
                            signalQuality = newSignalQuality
                        )
                    } else null
                    val (newSparklineYMin, newSparklineYMax) = resolveSparklineYAxisBoundsForField(
                        sensorType = sensorData.sensorType,
                        showGraph = fieldToUpdate.showGraph
                    )

                    val nextField = fieldToUpdate.copy(
                        value = newFormattedValue,
                        zoneColor = newZoneColor,
                        zoneDisplayOptions = displayOptions,
                        zoneGaugeState = fieldZoneGaugeState,
                        pedalBalanceState = fieldPedalBalanceState,
                        groundContactBalanceState = fieldGctBalanceState,
                        isArtifactGated = newIsArtifactGated,
                        dfaA1ThresholdT1 = tuning.dfaA1ThresholdT1,
                        dfaA1ThresholdT2 = tuning.dfaA1ThresholdT2,
                        hrvSignalQualityStatus = newSignalQuality,
                        sparklineZoneThresholds = newSparklineThresholds,
                        sparklineYAxisMin = newSparklineYMin,
                        sparklineYAxisMax = newSparklineYMax,
                        wPrimeBatteryState = if (isWPrimeBal) {
                            fieldWPrimeBatteryState
                        } else fieldToUpdate.wPrimeBatteryState
                    )
                    if (nextField != fieldToUpdate) {
                        updatedFields[index] = nextField
                        hasChanged = true
                    }
                }
            }
        }

        // REQ-TRK-059.7, ATT-6710, REQ-TRK-059.9, ATT-6695, REQ-TRK-082.2: Unconditionally populate latest sparkline samples,
        // span seconds, fixed Y-axis bounds (W_PRIME_BAL), and Dynamic Zone thresholds for all fields with showGraph == true.
        val activeTuning = _tuningConfig.value
        for (i in updatedFields.indices) {
            val field = updatedFields[i]
            if (field.showGraph) {
                val currentSamples = banalServiceRepository.getSparklineSamples(field.sensorFieldId)
                val currentSpan = banalServiceRepository.getSparklineSpanSeconds(field.sensorFieldId)
                val currentThresholds = resolveSparklineZoneThresholds(
                    sensorType = field.sensorType,
                    sportType = activityType.sportType,
                    graphColor = field.graphColor,
                    tuningConfig = activeTuning,
                    signalQuality = field.hrvSignalQualityStatus
                )
                val (currentYMin, currentYMax) = resolveSparklineYAxisBoundsForField(
                    sensorType = field.sensorType,
                    showGraph = true
                )
                if (field.sparklineSamples != currentSamples ||
                    field.sparklineSpanSeconds != currentSpan ||
                    field.sparklineZoneThresholds != currentThresholds ||
                    field.sparklineYAxisMin != currentYMin ||
                    field.sparklineYAxisMax != currentYMax
                ) {
                    updatedFields[i] = field.copy(
                        sparklineSamples = currentSamples,
                        sparklineSpanSeconds = currentSpan,
                        sparklineZoneThresholds = currentThresholds,
                        sparklineYAxisMin = currentYMin,
                        sparklineYAxisMax = currentYMax
                    )
                    hasChanged = true
                }
            }
        }

        // Only return a new list if something actually changed to avoid unnecessary recompositions
        return if (hasChanged) updatedFields else currentFields
    }

    /**
     * Clears all registered sparkline buffers in the singleton repository and resets
     * the sparkline samples and span seconds in the UI state (REQ-TRK-059.10, ATT-6689).
     */
    fun clearSparklineBuffers() {
        banalServiceRepository.clearSparklineBuffers()
        _uiState.update { currentState ->
            val updatedFields = currentState.fields.map { field ->
                if (field.showGraph) {
                    field.copy(
                        sparklineSamples = emptyList(),
                        sparklineSpanSeconds = 0
                    )
                } else {
                    field
                }
            }
            currentState.copy(fields = updatedFields)
        }
    }

    // Helper function for zone color calculation
    private fun calculateZoneColor(
        sensorData: FilteredSensorData<*>,
        activityType: ActivityType
    ): Color {
        if (sensorData.sensorType == SensorType.HRV_DFA_A1) {
            val currentValue = sensorData.value
            val alpha1 = if (currentValue is Number) currentValue.toDouble() else null
            val config = _tuningConfig.value
            val signalQuality = banalServiceRepository.resolveHrvDeviceStatus(sensorData.deviceName).signalQualityStatus
            val isSmoothed = signalQuality == HrvSignalQualityStatus.SMOOTHED_STREAM ||
                signalQuality == HrvSignalQualityStatus.QUANTIZED_SYNTHETIC
            return HrvZoneIndicator.calculateZoneColor(
                alpha1 = alpha1,
                t1 = config.dfaA1ThresholdT1,
                t2 = config.dfaA1ThresholdT2,
                defaultColor = defaultZoneColor,
                isSmoothedStream = isSmoothed
            )
        }

        if (sensorData.sensorType == SensorType.LIVE_HR_DRIFT) {
            val currentValue = sensorData.value
            if (currentValue is Number) {
                val drift = currentValue.toDouble()
                return when {
                    drift <= 5.0 -> zoneColors.getOrElse(1) { defaultZoneColor }
                    drift <= 10.0 -> zoneColors.getOrElse(2) { defaultZoneColor }
                    else -> zoneColors.getOrElse(3) { defaultZoneColor }
                }
            }
            return defaultZoneColor
        }

        val currentValue = sensorData.value
        val zoneType = getZoneType(sensorData.sensorType, activityType.sportType)

        if (zoneType != null && currentValue is Number) {
            val cutoffs = resolveZoneCutoffs(zoneType)
            val numericValue = currentValue.toDouble()

            for (i in cutoffs.indices) {
                if (numericValue <= cutoffs[i]) {
                    return zoneColors.getOrElse(i) { defaultZoneColor }
                }
            }
            return zoneColors.getOrElse(cutoffs.size) { defaultZoneColor }
        }
        return defaultZoneColor
    }

    private fun resolveZoneCutoffs(zoneType: SettingsDataStore.ZoneType): List<Int> =
        zoneCutoffsMap[zoneType] ?: when (zoneType) {
            SettingsDataStore.ZoneType.PWR_BIKE -> listOf(149, 203, 243, 284, 324, 405)
            SettingsDataStore.ZoneType.HR_RUN -> listOf(132, 145, 158, 171)
            SettingsDataStore.ZoneType.HR_BIKE -> listOf(127, 140, 153, 166)
        }

    internal fun resolveSparklineYAxisBoundsForField(
        sensorType: SensorType?,
        showGraph: Boolean,
        totalWPrimeKj: Double = currentEffectiveWPrimeKj
    ): Pair<Float?, Float?> = TrackingSparklineResolver.resolveSparklineYAxisBoundsForField(
        sensorType = sensorType,
        showGraph = showGraph,
        totalWPrimeKj = totalWPrimeKj
    )

    internal fun resolveSparklineZoneThresholds(
        sensorType: SensorType?,
        sportType: BSportType,
        graphColor: String?,
        tuningConfig: TuningConfig = _tuningConfig.value,
        signalQuality: HrvSignalQualityStatus? = null,
        totalWPrimeKj: Double = currentEffectiveWPrimeKj
    ): SparklineZoneThresholds? = TrackingSparklineResolver.resolveSparklineZoneThresholds(
        sensorType = sensorType,
        sportType = sportType,
        graphColor = graphColor,
        tuningConfig = tuningConfig,
        signalQuality = signalQuality,
        totalWPrimeKj = totalWPrimeKj,
        zoneTypeResolver = ::getZoneType,
        zoneCutoffsResolver = ::resolveZoneCutoffs
    )

    private fun refreshActiveZoneGaugeVisuals() {
        val tuning = _tuningConfig.value
        val snapshot = latestSettingsSnapshot
        for (zType in SettingsDataStore.ZoneType.entries) {
            cachedThresholdMarkersMap[zType] = if ((zoneDisplayOptionsMap[zType] ?: ZoneDisplayOptions()).showThresholdMarkers) {
                ZoneGaugeMath.calculateThresholdMarkers(zType, resolveZoneCutoffs(zType), tuning, snapshot)
            } else emptyList()
        }
        zoneVisualsVersion++
        val sportType = banalServiceRepository.activityType.value.sportType
        _uiState.update { cur ->
            if (cur.fields.isEmpty()) return@update cur
            val updated = cur.fields.map { f ->
                val sType = f.sensorType ?: return@map f
                val zType = getZoneType(sType, sportType)
                val opts = resolveDisplayOptions(sType, sportType)
                val gauge = if (zType != null && f.showBar && f.zoneGaugeState != null) {
                    f.zoneGaugeState.copy(thresholdMarkers = cachedThresholdMarkersMap[zType].orEmpty())
                } else f.zoneGaugeState
                if (opts != f.zoneDisplayOptions || gauge != f.zoneGaugeState) f.copy(zoneDisplayOptions = opts, zoneGaugeState = gauge) else f
            }
            if (updated != cur.fields) cur.copy(fields = updated) else cur
        }
    }

    private fun calculateZoneGaugeState(zoneType: SettingsDataStore.ZoneType?, numericValue: Double?): ZoneGaugeState? {
        if (zoneType == null) return null
        return ZoneGaugeMath.calculateZoneGaugeState(
            value = numericValue,
            zoneType = zoneType,
            cutoffs = resolveZoneCutoffs(zoneType),
            thresholdMarkers = cachedThresholdMarkersMap[zoneType].orEmpty()
        )
    }

    /**
     * Resolves the [ZoneDisplayOptions] for a sensor field. Dedicated HRV display options are returned
     * for [SensorType.HRV_DFA_A1] across all sport types (REQ-TRK-061.3).
     */
    private fun resolveDisplayOptions(sensorType: SensorType, sportType: BSportType): ZoneDisplayOptions = when (sensorType) {
        SensorType.HRV_DFA_A1 -> hrvDisplayOptions
        SensorType.W_PRIME_BAL -> wPrimeDisplayOptions
        else -> getZoneType(sensorType, sportType)?.let { zoneDisplayOptionsMap[it] } ?: ZoneDisplayOptions()
    }

    /**
     * Simple helper function to determines which zone configuration to use based on the sensor type and the current sport.
     */
    private fun getZoneType(sensorType: SensorType, sportType: BSportType): SettingsDataStore.ZoneType? {
        return when (sensorType) {
            SensorType.HR -> when (sportType) {
                BSportType.RUN -> SettingsDataStore.ZoneType.HR_RUN
                BSportType.BIKE -> SettingsDataStore.ZoneType.HR_BIKE
                else -> null
            }
            SensorType.POWER -> when (sportType) {
                BSportType.BIKE -> SettingsDataStore.ZoneType.PWR_BIKE
                else -> null
            }
            else -> null
        }
    }

    /***********************************************************************************************
     * Functions for configuration
     **********************************************************************************************/
    fun onEditField(fieldState: SensorFieldState) { _editingFieldId.value = fieldState.sensorFieldId }
    fun onDismissEditDialog() { _editingFieldId.value = null }
    fun onAddRow(atRow: Int) { _pendingAddition.value = AdditionParams(row = atRow, col = -1) }
    fun onAddCol(atRow: Int, atCol: Int) { _pendingAddition.value = AdditionParams(row = atRow, col = atCol) }
    fun onDismissAddition() { _pendingAddition.value = null }
    fun onSelectFieldForMove(fieldState: SensorFieldState) { _selectedFieldForMove.value = fieldState }
    fun onCancelMove() { _selectedFieldForMove.value = null }

    fun onSwapFields(sourceFieldId: Long, targetFieldId: Long) {
        _selectedFieldForMove.value = null
        viewModelScope.launch { trackingViewsRepository.swapSensorFields(sourceFieldId, targetFieldId) }
    }

    fun onMoveField(sourceFieldId: Long, targetRow: Int, targetCol: Int) {
        _selectedFieldForMove.value = null
        viewModelScope.launch { trackingViewsRepository.moveSensorField(sourceFieldId, targetRow, targetCol) }
    }

    fun onDeleteSensorField(sensorFieldId: Long) {
        if (_selectedFieldForMove.value?.sensorFieldId == sensorFieldId) _selectedFieldForMove.value = null
        if (registeredSparklineFieldIds.remove(sensorFieldId)) {
            banalServiceRepository.removeSparklineBuffer(sensorFieldId)
        }
        viewModelScope.launch { trackingViewsRepository.deleteSensorField(sensorFieldId) }
    }

    fun onUpdateShowMap(show: Boolean) { viewModelScope.launch { trackingViewsRepository.updateShowMap(viewId, show) } }
    fun onUpdateShowElevationProfile(show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowElevationProfile(viewId, show) }
    }
    fun onUpdateElevationProfileScope(scope: ElevationProfileScope) {
        viewModelScope.launch { trackingViewsRepository.updateElevationProfileScope(viewId, scope) }
    }
    fun onUpdateElevationProfileLookahead(lookaheadMeters: Int) {
        viewModelScope.launch { trackingViewsRepository.updateElevationProfileLookahead(viewId, lookaheadMeters) }
    }
    fun onUpdateShowLiveSegments(show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowLiveSegments(viewId, show) }
    }
    fun onUpdateShowLiveClimbs(show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowLiveClimbs(viewId, show) }
    }
    fun onUpdateShowNavigationHints(show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowNavigationHints(viewId, show) }
    }
    fun onUpdateShowLapButton(show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowLapButton(viewId, show) }
    }
    fun onUpdateShowBikeBell(show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowBikeBell(viewId, show) }
    }

    fun onUpdateShowMmpCurve(show: Boolean) {
        mmpCurveActive = show
        if (show) MmpSensorFilterHelper.registerMmpFilters(banalServiceRepository)
        viewModelScope.launch { trackingViewsRepository.updateShowMmpCurve(viewId, show) }
    }

    fun onUpdateMmpPrReferenceWindow(window: MmpPrReferenceWindow) {
        targetMmpPrWindow = window
        viewModelScope.launch(ioDispatcher) {
            MmpSensorFilterHelper.safePersistMmpPrReferenceWindow(application, window)
            benchmarkRefreshRequests.trySend(window)
        }
    }

    fun onUpdateShowRadarLight(show: Boolean) {
        viewModelScope.launch { trackingViewsRepository.updateShowRadarLight(viewId, show) }
    }

    fun extractMmpCurveData(
        allSensorData: List<FilteredSensorData<*>>,
        referencePoints: Map<Int, Double> = _powerBenchmarks.value.second
    ): LiveMmpCurveData = MmpSensorFilterHelper.extractMmpCurveData(
        allSensorData,
        referencePoints,
        _powerBenchmarks.value.first
    )

    fun onSetSectionDivider(rowNr: Int, title: String?) {
        viewModelScope.launch { trackingViewsRepository.setSectionDivider(viewId, rowNr, title) }
    }

    fun onDeleteSectionDivider(rowNr: Int) {
        viewModelScope.launch { trackingViewsRepository.deleteSectionDivider(viewId, rowNr) }
    }
}

/**
 * Factory for creating a TrackingViewModel with a constructor that takes a repository and a viewId.
 */
class TrackingViewModelFactory(
    private val application: Application,
    private val viewId: Long
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(TrackingViewModel::class.java)) {
            val trackingViewsRepo = TrackingViewsRepository.getInstance(application)
            val banalServiceRepo = BANALServiceRepository.getInstance(application)
            val liveSegmentsRepository = LiveSegmentsRepository.getInstance(application)
            val routesRepository = RoutesRepository.getInstance(application)
            return TrackingViewModel(application, trackingViewsRepo, banalServiceRepo, liveSegmentsRepository, routesRepository, viewId) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}