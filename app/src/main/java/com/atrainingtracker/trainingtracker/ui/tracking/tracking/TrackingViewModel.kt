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
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.MyHelper
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.segments.LiveSegment
import com.atrainingtracker.trainingtracker.segments.LiveSegmentStatus
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.settings.SettingsSnapshot
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.ZoneDisplayOptions
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapZoomFocus
import com.atrainingtracker.trainingtracker.ui.map.toMapRoute
import com.google.android.gms.maps.model.LatLng
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.ui.tracking.ElevationProfileScope
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldConfig
import com.atrainingtracker.trainingtracker.ui.tracking.SensorFieldState
import com.atrainingtracker.trainingtracker.ui.tracking.SparklineZoneThresholds
import com.atrainingtracker.trainingtracker.ui.tracking.PedalBalanceState
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeMath
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneGaugeState
import com.atrainingtracker.trainingtracker.ui.tracking.ZoneThresholdMarker
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryMath
import com.atrainingtracker.trainingtracker.ui.tracking.WPrimeBatteryState
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewsRepository
import com.atrainingtracker.trainingtracker.ui.tracking.SectionDividerInfo
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.tracking.LiveMmpCurveData
import com.atrainingtracker.trainingtracker.ui.tracking.MmpSensorFilterHelper
import com.atrainingtracker.trainingtracker.ui.tracking.HrvZoneIndicator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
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
    private val workoutRepository: WorkoutRepository = WorkoutRepository.getInstance(application)
) : ViewModel() {

    // --- The StateFlow to hold and expose the UI state ---
    private val _uiState = MutableStateFlow(TrackingScreenState())
    val uiState: StateFlow<TrackingScreenState> = _uiState.asStateFlow()

    // Holds the Map-specific state, decoupled from high-frequency sensor telemetry (REQ-UI-326 / ATT-2944)
    private val _mapState = MutableStateFlow(TrackingMapState())
    val mapState: StateFlow<TrackingMapState> = _mapState.asStateFlow()

    // Gates high-frequency map telemetry emissions when UI is in background/screen-off or tab is inactive (REQ-TRK-079.3)
    private val _isUiActive = MutableStateFlow(true)
    val isUiActive: StateFlow<Boolean> = _isUiActive.asStateFlow()

    fun setUiActive(isActive: Boolean) {
        _isUiActive.value = isActive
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
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun interface TimeProvider {
        fun currentTimeMillis(): Long
    }

    var timeProvider: TimeProvider = TimeProvider { System.currentTimeMillis() }

    private val sharedPreferences: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(application)
    private val settingsDataStore = SettingsDataStore.getInstance(application)
    private val tuningPreferencesDataStore by lazy { TuningPreferencesDataStore.getInstance(application) }
    private val _tuningConfig = MutableStateFlow(TuningConfig())
    val tuningConfig: StateFlow<TuningConfig> = _tuningConfig.asStateFlow()
    private val zoneDisplayOptionsMap = mutableMapOf<SettingsDataStore.ZoneType, ZoneDisplayOptions>()
    private var hrvDisplayOptions: ZoneDisplayOptions = ZoneDisplayOptions()
    private var wPrimeDisplayOptions: ZoneDisplayOptions = ZoneDisplayOptions()
    private var latestSettingsSnapshot: SettingsSnapshot = SettingsSnapshot.DEFAULT
    private val cachedThresholdMarkersMap = mutableMapOf<SettingsDataStore.ZoneType, List<ZoneThresholdMarker>>()
    @Volatile private var zoneVisualsVersion: Int = 0
    private val zoneCutoffsMap = mutableMapOf<SettingsDataStore.ZoneType, List<Int>>(
        SettingsDataStore.ZoneType.HR_RUN to listOf(132, 145, 158, 171),
        SettingsDataStore.ZoneType.HR_BIKE to listOf(127, 140, 153, 166),
        SettingsDataStore.ZoneType.PWR_BIKE to listOf(149, 203, 243, 284, 324, 405)
    )
    private val defaultZoneColor = Color.Transparent

    private var currentEffectiveWPrimeKj: Double = SettingsDataStore.DEFAULT_W_PRIME_KJ.toDouble()
    private var wPrimeStaleJob: Job? = null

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

    private val _powerBenchmarks = MutableStateFlow<Map<Int, Double>>(emptyMap())
    private val latestArtifactRateByDevice: MutableMap<String?, Double?> = mutableMapOf()
    @Volatile
    private var mmpCurveActive: Boolean = false

    init {
        loadHistoricalPowerBenchmarks()
        observeWorkoutMutations()
        observeTuningConfig()
        observeZoneDisplayOptions()
        observeWPrimeKj()
        observeMapState()
        // Load both the main UI state and the activity type
        loadSensorFieldStates()
        observeMmpFilterRegistration()
        observeSparklineUpdates()
        observeWPrimeFreshness()
        observeElevationPathPoints()
        loadActivityType()
        observeTrackingMode()
    }

    private fun loadHistoricalPowerBenchmarks() {
        viewModelScope.launch(Dispatchers.IO) {
            refreshHistoricalPowerBenchmarks()
        }
    }

    private fun observeWorkoutMutations() {
        viewModelScope.launch(Dispatchers.IO) {
            workoutRepository.workoutMutationEvents.collect {
                refreshHistoricalPowerBenchmarks()
            }
        }
    }

    private fun refreshHistoricalPowerBenchmarks() {
        try {
            _powerBenchmarks.value = workoutRepository.getHistoricalPowerBenchmarks()
        } catch (_: Throwable) {
            // Keep existing benchmarks in isolated test environments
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
            } catch (_: Throwable) {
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
            } catch (_: Throwable) {
                // Ignore cancellation or test environment errors
            }
        }
    }

    /**
     * Subscribes non-blockingly to [TuningPreferencesDataStore.tuningConfigFlow] so initial SQLite
     * sensor field loading never waits for DataStore I/O (REQ-UI-409.3).
     */
    private fun observeTuningConfig() {
        val appContext = application.applicationContext ?: application
        val hasValidFilesDir = try {
            !appContext.filesDir?.path.isNullOrEmpty()
        } catch (_: Throwable) {
            false
        }
        if (!hasValidFilesDir) return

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
        val appContext = application.applicationContext ?: application
        val hasValidFilesDir = try {
            !appContext.filesDir?.path.isNullOrEmpty()
        } catch (_: Throwable) {
            false
        }
        if (!hasValidFilesDir) return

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
            } catch (_: Throwable) {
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
        wPrimeStaleJob?.cancel()
        wPrimeStaleJob = viewModelScope.launch {
            delay(WPrimeBatteryMath.STALE_TIMEOUT_MS)
            markWPrimeBalFieldsStale()
        }
    }

    private fun cancelWPrimeStaleCheck() {
        wPrimeStaleJob?.cancel()
        wPrimeStaleJob = null
    }

    private fun observeWPrimeKj() {
        val appContext = application.applicationContext ?: application
        val hasValidFilesDir = try {
            !appContext.filesDir?.path.isNullOrEmpty()
        } catch (_: Throwable) {
            false
        }
        if (!hasValidFilesDir) return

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
    }

    private data class StaticMapLayerData(
        val mapSegments: List<MapSegment>,
        val activeLiveSegmentIds: Set<Long>,
        val mapRoutes: List<MapRoute>
    )

    private data class LiveTelemetryTuple(
        val currentTrack: List<LatLng>,
        val bSportType: BSportType,
        val userSpeed: Float,
        val userBearing: Float
    )

    private fun observeMapState() {
        viewModelScope.launch {
            // REQ-MAP-051.1: Pre-map static MapSegment instances only when static segment paths change,
            // never on 1-Hz liveData or currentTrack emissions.
            val staticMapSegmentsFlow = liveSegmentsRepository.liveSegments
                .map { list -> list.map { it.staticData } }
                .distinctUntilChanged()
                .map { staticList ->
                    staticList.map { staticData ->
                        MapSegment(
                            stravaId = staticData.summary.stravaId,
                            name = staticData.summary.name,
                            bSportType = staticData.summary.bSportType,
                            path = staticData.path,
                            latLngs = staticData.latLngs
                        )
                    }
                }

            val activeLiveSegmentIdsFlow = activeLiveSegments
                .map { list -> list.map { it.staticData.summary.stravaId }.toSet() }
                .distinctUntilChanged()

            // REQ-MAP-051.1: Pre-map MapRoute instances only when stored routes or activeNavigatedRouteId change.
            val mapRoutesFlow = combine(
                routesRepository.allRoutes,
                routesRepository.activeNavigatedRouteId
            ) { allRoutes, activeNavigatedRouteId ->
                allRoutes.map { it.toMapRoute(isActiveNavigation = (it.summary.id == activeNavigatedRouteId)) }
            }.distinctUntilChanged()

            val staticMapLayerFlow: Flow<StaticMapLayerData> = combine(
                staticMapSegmentsFlow,
                activeLiveSegmentIdsFlow,
                mapRoutesFlow
            ) { mapSegments: List<MapSegment>, activeIds: Set<Long>, mapRoutes: List<MapRoute> ->
                StaticMapLayerData(
                    mapSegments = mapSegments,
                    activeLiveSegmentIds = activeIds,
                    mapRoutes = mapRoutes
                )
            }

            // REQ-MAP-052.1 / ATT-3775 / Rule 39: Actively subscribe currentSpeed and currentBearing
            // alongside currentTrack and bSportType so Follow-Me zoom and bearing update continuously
            // in both READY and TRACKING modes even when currentTrack does not emit.
            val liveTelemetryFlow = combine(
                banalServiceRepository.currentTrack,
                banalServiceRepository.bSportType,
                banalServiceRepository.currentSpeed,
                banalServiceRepository.currentBearing
            ) { currentTrack, bSportType, speed, bearing ->
                LiveTelemetryTuple(
                    currentTrack = currentTrack,
                    bSportType = bSportType,
                    userSpeed = speed?.toFloat() ?: 0f,
                    userBearing = bearing?.toFloat() ?: 0f
                )
            }

            combine(
                trackingViewsRepository.getTrackingViewInfoFlow(viewId),
                staticMapLayerFlow,
                liveTelemetryFlow,
                _isUiActive
            ) { viewInfo, staticLayers, liveTelemetry, isUiActive ->
                if (!isUiActive) {
                    null
                } else {
                    val currentTrack = liveTelemetry.currentTrack
                    val markerList = if (currentTrack.isNotEmpty()) {
                        listOf(
                            LocationMarker(
                                position = currentTrack.first(),
                                iconResId = R.drawable.start_logo_map,
                                title = application.getString(R.string.Start)
                            )
                        )
                    } else {
                        emptyList()
                    }

                    TrackingMapState(
                        showMap = viewInfo?.showMap ?: false,
                        zoomFocus = MapZoomFocus.FOLLOW_ME,
                        userSpeed = liveTelemetry.userSpeed,
                        userBearing = liveTelemetry.userBearing,
                        bSportType = liveTelemetry.bSportType,
                        currentTrack = currentTrack,
                        mapSegments = staticLayers.mapSegments,
                        mapRoutes = staticLayers.mapRoutes,
                        activeLiveSegmentIds = staticLayers.activeLiveSegmentIds,
                        mapMarkers = markerList
                    )
                }
            }.collect { newMapState ->
                if (newMapState != null) {
                    // REQ-UI-326 / REQ-UI-2793: Keep mapState strictly decoupled from _uiState so
                    // 1-Hz GPS speed, bearing, and track updates never recompose the sensor grid.
                    _mapState.value = newMapState
                }
            }
        }
    }

    private fun loadSensorFieldStates() {
        viewModelScope.launch {
            var cachedConfigs: List<SensorFieldConfig>? = null
            var cachedActivityType: ActivityType? = null
            var cachedZoneVisualsVersion: Int = -1
            var cachedBaseFields: List<SensorFieldState> = emptyList()

            combine(
                trackingViewsRepository.getSensorFieldConfigsForView(viewId),
                banalServiceRepository.allFilteredSensorData,
                trackingViewsRepository.getTrackingViewInfoFlow(viewId),
                trackingViewsRepository.getSectionDividersFlow(viewId),
                _powerBenchmarks
            ) { configs, allSensorData, viewInfo, sectionDividers, powerBenchmarks ->
                // --- Step 1: Create or reuse the base state from the latest configurations ---
                val currentActivity = banalServiceRepository.activityType.value
                val currentZoneVisualsVersion = zoneVisualsVersion
                val baseFields = if (configs == cachedConfigs && currentActivity == cachedActivityType && currentZoneVisualsVersion == cachedZoneVisualsVersion && cachedBaseFields.isNotEmpty()) {
                    cachedBaseFields
                } else {
                    val newBaseFields = configs.map { config ->
                        val uniqueHash = Objects.hash(config.sensorType, config.filterType, config.filterConstant, config.sourceDeviceName)
                        val deviceIdHash = if (config.sourceDeviceId > 0L) {
                            Objects.hash(config.sensorType, config.filterType, config.filterConstant, config.sourceDeviceId)
                        } else 0
                        var filterDescription = config.filterType.getShortSummary(application, config.filterConstant)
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

                        val initialZoneGauge = if (config.showBar) {
                            if (config.sensorType == SensorType.HRV_DFA_A1) {
                                val tuning = _tuningConfig.value
                                HrvZoneIndicator.calculateZoneGaugeState(
                                    null,
                                    tuning.dfaA1ThresholdT1,
                                    tuning.dfaA1ThresholdT2,
                                    hrvZoneLabels
                                )
                            } else {
                                calculateZoneGaugeState(zoneType, null)
                            }
                        } else null
                        val initialPedalBalance = if (config.showBar && isBike) initialPedalBalanceState else null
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
                            buffer.getSamples()
                        } else {
                            banalServiceRepository.removeSparklineBuffer(config.sensorFieldId)
                            emptyList()
                        }
                        val sparklineSpanSeconds = if (config.showGraph) {
                            banalServiceRepository.getSparklineSpanSeconds(config.sensorFieldId)
                        } else {
                            0
                        }

                        val currentTuning = _tuningConfig.value
                        val initialSignalQuality = if (config.sensorType == SensorType.HRV_DFA_A1) {
                            com.atrainingtracker.banalservice.devices.hrv.HrvDeviceLookup
                                .resolveProvider(
                                    com.atrainingtracker.banalservice.BANALService.getDeviceManager(),
                                    config.sourceDeviceName
                                )?.signalQualityResult?.status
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
                            deviceIdConfigHash = deviceIdHash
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

                // --- Step 3: Package into TrackingScreenState decoupled from volatile mapState (REQ-UI-2793) ---
                val showElevation = viewInfo?.showElevationProfile ?: false
                val showMmp = viewInfo?.showMmpCurve ?: false
                val currentPoints = if (showElevation) _uiState.value.pathPoints else emptyList()
                val mmpData = if (showMmp) {
                    MmpSensorFilterHelper.extractMmpCurveData(allSensorData, powerBenchmarks)
                } else {
                    LiveMmpCurveData(referencePoints = powerBenchmarks)
                }
                TrackingScreenState(
                    fields = finalFields,
                    sectionDividers = sectionDividers,
                    tuningConfig = _tuningConfig.value,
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
                    pathPoints = currentPoints,
                    mmpCurveData = mmpData,
                    mmpReferencePoints = powerBenchmarks
                )
            }.collect { newState ->
                _uiState.value = newState
            }
        }
    }

    /**
     * Keeps steady-value `showGraph` sparklines progressing at 1 Hz even when `_allFilteredSensorData`
     * conflates unchanged telemetry snapshots (REQ-UI-2800.1). Wakes 0 times on views without sparklines.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeSparklineUpdates() {
        val tickFlow = try {
            banalServiceRepository.sparklineTick
        } catch (_: Throwable) {
            null
        } ?: return

        viewModelScope.launch {
            trackingViewsRepository.getSensorFieldConfigsForView(viewId)
                .map { configs -> configs.any { it.showGraph } }
                .distinctUntilChanged()
                .flatMapLatest { hasSparklines ->
                    if (hasSparklines) tickFlow.filter { it > 0L } else emptyFlow()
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
            trackingViewsRepository.getSensorFieldConfigsForView(viewId)
                .map { configs -> configs.any { it.sensorType == SensorType.W_PRIME_BAL } }
                .distinctUntilChanged()
                .flatMapLatest { hasWPrime ->
                    if (hasWPrime) heartbeatFlow.filter { it > 0L } else emptyFlow()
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
     * observing path points strictly when the elevation profile is active (REQ-TRK-042.4, ATT-4923).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeElevationPathPoints() {
        viewModelScope.launch {
            trackingViewsRepository.getTrackingViewInfoFlow(viewId)
                .map { it?.showElevationProfile ?: false }
                .distinctUntilChanged()
                .flatMapLatest { showElevation ->
                    if (showElevation) {
                        banalServiceRepository.currentPathPoints
                    } else {
                        flowOf(emptyList())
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
        // 1. Group fields by deviceId hash (for renamed pinned devices, REQ-UI-2800.3) and legacy name hash.
        val fieldsByHash = currentFields.groupBy { it.configHash }
        val fieldsByDeviceIdHash = currentFields
            .filter { it.sourceDeviceId > 0L && it.deviceIdConfigHash != 0 }
            .groupBy { it.deviceIdConfigHash }
        val updatedFields = currentFields.toMutableList() // Start with a mutable copy of the original list
        var hasChanged = false

        // Iterate through all the live data coming from the service
        for (sensorData in allSensorData) {
            val uniqueHash = Objects.hash(sensorData.sensorType, sensorData.filterType, sensorData.filterConstant, sensorData.deviceName)
            val deviceIdHash = if (sensorData.deviceId > 0L) {
                Objects.hash(sensorData.sensorType, sensorData.filterType, sensorData.filterConstant, sensorData.deviceId)
            } else 0

            // 2. Find all fields that match by stable deviceId first, falling back to name hash.
            val fieldsToUpdate = if (deviceIdHash != 0) {
                fieldsByDeviceIdHash[deviceIdHash] ?: fieldsByHash[uniqueHash]
            } else {
                fieldsByHash[uniqueHash]
            }

            if (sensorData.sensorType == SensorType.HRV_ARTIFACT_RATE) {
                val rate = (sensorData.value as? Number)?.toDouble()
                val deviceKey = sensorData.deviceName
                if (rate == null) {
                    latestArtifactRateByDevice.remove(deviceKey)
                } else {
                    latestArtifactRateByDevice[deviceKey] = rate
                }
                val gateThreshold = _tuningConfig.value.hrvArtifactGateThresholdPercent.toDouble()
                val isGated = (rate ?: 0.0) > gateThreshold
                for (i in updatedFields.indices) {
                    val f = updatedFields[i]
                    if (f.sensorType == SensorType.HRV_DFA_A1 &&
                        f.sourceDeviceName == deviceKey &&
                        (f.value == "--" || f.value == "--.--")
                    ) {
                        if (f.isArtifactGated != isGated) {
                            updatedFields[i] = f.copy(isArtifactGated = isGated)
                            hasChanged = true
                        }
                    }
                }
            }

            if (fieldsToUpdate != null) {
                val isPedalBalance = (sensorData.sensorType == SensorType.PEDAL_POWER_BALANCE)
                val newPedalBalanceState = if (isPedalBalance) {
                    PedalPowerBalanceMath.calculateBalanceState(sensorData.value as? Number)
                } else null
                val newFormattedValue = if (isPedalBalance && newPedalBalanceState != null) {
                    PedalPowerBalanceMath.formatBalanceString(newPedalBalanceState)
                } else {
                    sensorData.stringValue ?: "--"
                }
                val numericValue = (sensorData.value as? Number)?.toDouble()
                val isWPrimeBal = (sensorData.sensorType == SensorType.W_PRIME_BAL)
                val newWPrimeBatteryState = if (isWPrimeBal) {
                    val nowMs = timeProvider.currentTimeMillis()
                    WPrimeBatteryMath.calculateBatteryState(
                        remainingKj = numericValue,
                        totalKj = currentEffectiveWPrimeKj,
                        timestampMs = nowMs,
                        nowMs = nowMs
                    ).also { if (!it.isStale) scheduleWPrimeStaleCheck() else cancelWPrimeStaleCheck() }
                } else null
                val newZoneColor = if (isWPrimeBal) {
                    if (newWPrimeBatteryState?.isStale == false) newWPrimeBatteryState.batteryColor else defaultZoneColor
                } else {
                    calculateZoneColor(sensorData, activityType)
                }
                val zoneType = getZoneType(sensorData.sensorType, activityType.sportType)
                val displayOptions = resolveDisplayOptions(sensorData.sensorType, activityType.sportType)

                val isDfaA1 = (sensorData.sensorType == SensorType.HRV_DFA_A1)
                val tuning = _tuningConfig.value
                val rawZoneGaugeState = if (isDfaA1) {
                    HrvZoneIndicator.calculateZoneGaugeState(
                        numericValue,
                        tuning.dfaA1ThresholdT1,
                        tuning.dfaA1ThresholdT2,
                        hrvZoneLabels
                    )
                } else {
                    calculateZoneGaugeState(zoneType, numericValue)
                }
                val effectiveArtifactRate = if (isDfaA1) {
                    latestArtifactRateByDevice[sensorData.deviceName]
                        ?: com.atrainingtracker.banalservice.devices.hrv.HrvDeviceLookup
                            .resolveProvider(
                                com.atrainingtracker.banalservice.BANALService.getDeviceManager(),
                                sensorData.deviceName
                            )?.latestArtifactRatePercent
                } else null
                val isArtifactGated = isDfaA1 && numericValue == null && ((effectiveArtifactRate ?: 0.0) > tuning.hrvArtifactGateThresholdPercent.toDouble())

                // 3. Iterate through every field that needs this update.
                val isBike = (activityType.sportType == BSportType.BIKE)
                val currentSignalQuality = if (isDfaA1) {
                    com.atrainingtracker.banalservice.devices.hrv.HrvDeviceLookup
                        .resolveProvider(
                            com.atrainingtracker.banalservice.BANALService.getDeviceManager(),
                            sensorData.deviceName
                        )?.signalQualityResult?.status
                } else null
                for (fieldToUpdate in fieldsToUpdate) {
                    val fieldZoneGaugeState = if (fieldToUpdate.showBar) rawZoneGaugeState else null
                    val fieldPedalBalanceState = if (fieldToUpdate.showBar && isBike) newPedalBalanceState else null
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

                    // Check if this specific instance needs an update to avoid unnecessary changes.
                    if (fieldToUpdate.value != newFormattedValue ||
                        fieldToUpdate.zoneColor != newZoneColor ||
                        fieldToUpdate.zoneDisplayOptions != displayOptions ||
                        fieldToUpdate.zoneGaugeState != fieldZoneGaugeState ||
                        fieldToUpdate.pedalBalanceState != fieldPedalBalanceState ||
                        fieldToUpdate.isArtifactGated != newIsArtifactGated ||
                        fieldToUpdate.dfaA1ThresholdT1 != tuning.dfaA1ThresholdT1 ||
                        fieldToUpdate.dfaA1ThresholdT2 != tuning.dfaA1ThresholdT2 ||
                        fieldToUpdate.hrvSignalQualityStatus != newSignalQuality ||
                        fieldToUpdate.sparklineZoneThresholds != newSparklineThresholds ||
                        fieldToUpdate.sparklineYAxisMin != newSparklineYMin ||
                        fieldToUpdate.sparklineYAxisMax != newSparklineYMax ||
                        (isWPrimeBal && fieldToUpdate.wPrimeBatteryState != fieldWPrimeBatteryState)) {
                        val index = updatedFields.indexOf(fieldToUpdate)
                        if (index != -1) {
                            updatedFields[index] = fieldToUpdate.copy(
                                value = newFormattedValue,
                                zoneColor = newZoneColor,
                                zoneDisplayOptions = displayOptions,
                                zoneGaugeState = fieldZoneGaugeState,
                                pedalBalanceState = fieldPedalBalanceState,
                                isArtifactGated = newIsArtifactGated,
                                dfaA1ThresholdT1 = tuning.dfaA1ThresholdT1,
                                dfaA1ThresholdT2 = tuning.dfaA1ThresholdT2,
                                hrvSignalQualityStatus = newSignalQuality,
                                sparklineZoneThresholds = newSparklineThresholds,
                                sparklineYAxisMin = newSparklineYMin,
                                sparklineYAxisMax = newSparklineYMax,
                                wPrimeBatteryState = if (isWPrimeBal) fieldWPrimeBatteryState else fieldToUpdate.wPrimeBatteryState
                            )
                            hasChanged = true
                        }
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
            val isSmoothed = com.atrainingtracker.banalservice.devices.hrv.HrvDeviceLookup
                .resolveProvider(
                    com.atrainingtracker.banalservice.BANALService.getDeviceManager(),
                    sensorData.deviceName
                )?.signalQualityResult?.let {
                it.status == com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus.SMOOTHED_STREAM ||
                it.status == com.atrainingtracker.banalservice.devices.hrv.HrvSignalQualityStatus.QUANTIZED_SYNTHETIC
            } ?: false
            return com.atrainingtracker.trainingtracker.ui.tracking.HrvZoneIndicator.calculateZoneColor(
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
    fun onEditField(fieldState: SensorFieldState) {
        _editingFieldId.value = fieldState.sensorFieldId
    }

    fun onDismissEditDialog() {
        _editingFieldId.value = null
    }

    fun onAddRow(atRow: Int) {
        _pendingAddition.value = AdditionParams(row = atRow, col = -1)
    }

    fun onAddCol(atRow: Int, atCol: Int) {
        _pendingAddition.value = AdditionParams(row = atRow, col = atCol)
    }

    fun onDismissAddition() {
        _pendingAddition.value = null
    }

    fun onSelectFieldForMove(fieldState: SensorFieldState) {
        _selectedFieldForMove.value = fieldState
    }

    fun onCancelMove() {
        _selectedFieldForMove.value = null
    }

    fun onSwapFields(sourceFieldId: Long, targetFieldId: Long) {
        _selectedFieldForMove.value = null
        viewModelScope.launch {
            trackingViewsRepository.swapSensorFields(sourceFieldId, targetFieldId)
        }
    }

    fun onMoveField(sourceFieldId: Long, targetRow: Int, targetCol: Int) {
        _selectedFieldForMove.value = null
        viewModelScope.launch {
            trackingViewsRepository.moveSensorField(sourceFieldId, targetRow, targetCol)
        }
    }

    fun onDeleteSensorField(sensorFieldId: Long) {
        if (_selectedFieldForMove.value?.sensorFieldId == sensorFieldId) {
            _selectedFieldForMove.value = null
        }
        viewModelScope.launch {
            trackingViewsRepository.deleteSensorField(sensorFieldId)
        }
    }

    fun onUpdateShowMap(show: Boolean) {
        viewModelScope.launch {
            trackingViewsRepository.updateShowMap(viewId, show)
        }
    }

    fun onUpdateShowElevationProfile(show: Boolean) {
        viewModelScope.launch {
            trackingViewsRepository.updateShowElevationProfile(viewId, show)
        }
    }

    fun onUpdateElevationProfileScope(scope: ElevationProfileScope) {
        viewModelScope.launch {
            trackingViewsRepository.updateElevationProfileScope(viewId, scope)
        }
    }

    fun onUpdateElevationProfileLookahead(lookaheadMeters: Int) {
        viewModelScope.launch {
            trackingViewsRepository.updateElevationProfileLookahead(viewId, lookaheadMeters)
        }
    }

    fun onUpdateShowLiveSegments(show: Boolean) {
        viewModelScope.launch {
            trackingViewsRepository.updateShowLiveSegments(viewId, show)
        }
    }

    fun onUpdateShowLiveClimbs(show: Boolean) {
        viewModelScope.launch {
            trackingViewsRepository.updateShowLiveClimbs(viewId, show)
        }
    }

    fun onUpdateShowNavigationHints(show: Boolean) {
        viewModelScope.launch {
            trackingViewsRepository.updateShowNavigationHints(viewId, show)
        }
    }

    fun onUpdateShowLapButton(show: Boolean) {
        viewModelScope.launch {
            trackingViewsRepository.updateShowLapButton(viewId, show)
        }
    }

    fun onUpdateShowBikeBell(show: Boolean) {
        viewModelScope.launch {
            trackingViewsRepository.updateShowBikeBell(viewId, show)
        }
    }

    fun onUpdateShowMmpCurve(show: Boolean) {
        mmpCurveActive = show
        if (show) MmpSensorFilterHelper.registerMmpFilters(banalServiceRepository)
        viewModelScope.launch { trackingViewsRepository.updateShowMmpCurve(viewId, show) }
    }

    fun onUpdateShowRadarLight(show: Boolean) {
        viewModelScope.launch {
            trackingViewsRepository.updateShowRadarLight(viewId, show)
        }
    }

    /**
     * Extracts benchmark rolling power averages, session peaks, and instantaneous power
     * from live telemetry for [LiveMmpCurveData] presentation (REQ-TRK-058.6).
     */
    fun extractMmpCurveData(
        allSensorData: List<FilteredSensorData<*>>,
        referencePoints: Map<Int, Double> = _powerBenchmarks.value
    ): LiveMmpCurveData = MmpSensorFilterHelper.extractMmpCurveData(allSensorData, referencePoints)

    fun onSetSectionDivider(rowNr: Int, title: String?) {
        viewModelScope.launch {
            trackingViewsRepository.setSectionDivider(viewId, rowNr, title)
        }
    }

    fun onDeleteSectionDivider(rowNr: Int) {
        viewModelScope.launch {
            trackingViewsRepository.deleteSectionDivider(viewId, rowNr)
        }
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