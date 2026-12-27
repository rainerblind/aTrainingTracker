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

package com.atrainingtracker.trainingtracker.ui.knownlocations

import android.app.Application
import android.content.SharedPreferences
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.KnownLocationsGeometryMath
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.util.BaseMappableListViewModel
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Workout starts partitioned by athletic sport type (REQ-UI-470.6).
 */
data class SportStartsCount(
    val bike: Int = 0,
    val run: Int = 0,
    val other: Int = 0
) {
    val total: Int get() = bike + run + other
}

/**
 * Unified UI State for Known Start Locations management (REQ-UI-165, REQ-UI-180, REQ-UI-186).
 */
data class KnownLocationsUiState(
    val locations: List<KnownLocationItem> = emptyList(),
    val filteredLocations: List<KnownLocationItem> = emptyList(),
    val clustersByLocationId: Map<Long, List<WorkoutCluster>> = emptyMap(),
    val startsByLocationId: Map<Long, Int> = emptyMap(),
    val sportStartsByLocationId: Map<Long, SportStartsCount> = emptyMap(),
    val sortOrder: KnownLocationSortOrder = KnownLocationSortOrder.STARTS,
    val isLocationAvailable: Boolean = false,
    val userLocation: LatLng? = null,
    val searchQuery: String = "",
    val filterCriteria: KnownLocationsFilterCriteria = KnownLocationsFilterCriteria(),
    val configuredMinStarts: Int = TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS,
    val isMetric: Boolean = true,
    val isLoading: Boolean = false,
    val selectedLocationForEdit: KnownLocationItem? = null,
    val showMapInEditDialog: Boolean = false
) {
    val isFilterActive: Boolean get() = filterCriteria.isNotEmpty
    val activeFilterCount: Int get() = filterCriteria.activeFilterCount
}

/**
 * ViewModel orchestrating Known Start Locations screen state, search filtering,
 * route cluster association, and editing operations (REQ-UI-165, REQ-UI-180, REQ-UI-186).
 */
class KnownLocationsViewModel @JvmOverloads constructor(
    application: Application,
    private val repository: KnownLocationsRepository = KnownLocationsRepository.getInstance(application),
    initialIsMetric: Boolean? = null,
    banalServiceRepository: BANALServiceRepository? = null,
    private val clusterRepository: WorkoutClusterRepository = WorkoutClusterRepository.getInstance(application),
    workoutRepository: WorkoutRepository? = null,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    knownLocationsMinStartsFlow: Flow<Int>? = null,
    isMetricFlow: Flow<Boolean>? = null
) : BaseMappableListViewModel<KnownLocationItem, KnownLocationSortOrder>(
    application = application,
    initialSortOrder = KnownLocationSortOrder.STARTS,
    distanceSortOrder = KnownLocationSortOrder.DISTANCE_TO_USER
) {

    private data class SpatialGroupingResult(
        val locations: List<KnownLocationItem> = emptyList(),
        val clustersByLocationId: Map<Long, List<WorkoutCluster>> = emptyMap(),
        val startsByLocationId: Map<Long, Int> = emptyMap(),
        val sportStartsByLocationId: Map<Long, SportStartsCount> = emptyMap(),
        val isLoaded: Boolean = false
    )

    private data class EditDialogState(
        val selected: KnownLocationItem? = null,
        val showMap: Boolean = false
    )

    private data class UiInputs(
        val spatial: SpatialGroupingResult = SpatialGroupingResult(),
        val sortOrder: KnownLocationSortOrder = KnownLocationSortOrder.STARTS,
        val filterCriteria: KnownLocationsFilterCriteria,
        val configuredMinStarts: Int,
        val userLocation: LatLng? = null,
        val editDialogState: EditDialogState = EditDialogState(),
        val isMetric: Boolean = true
    )

    private val stateLock = Any()

    private val banalRepo: BANALServiceRepository? = banalServiceRepository ?: try {
        BANALServiceRepository.getInstance(application)
    } catch (_: Exception) {
        null
    }

    private val workoutRepo: WorkoutRepository? = workoutRepository ?: try {
        WorkoutRepository.getInstance(application)
    } catch (_: Exception) {
        null
    }

    private var unitPrefs: SharedPreferences? = null
    private var unitPrefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private val initialIsMetricValue: Boolean = initialIsMetric ?: resolveIsMetricFromPrefs(
        safeDefaultSharedPreferences(application)
    )

    private val tuningDataStore: TuningPreferencesDataStore? = if (knownLocationsMinStartsFlow == null) {
        runCatching { TuningPreferencesDataStore.getInstance(application) }.getOrNull()
    } else {
        null
    }

    private val initialConfiguredMinStarts: Int =
        tuningDataStore?.getTuningConfig()?.knownLocationsMinStarts
            ?: TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS

    private val minStartsFlow: Flow<Int> = knownLocationsMinStartsFlow
        ?: tuningDataStore?.knownLocationsMinStartsFlow
        ?: flowOf(TuningPreferencesDefaults.DEFAULT_KNOWN_LOCATIONS_MIN_STARTS)

    @Volatile
    private var hasUserEditedMinStartsFilter: Boolean = false

    @Volatile
    private var lastObservedConfiguredMinStarts: Int? = null

    private val locationFlow: Flow<LatLng?> = banalRepo?.currentLocation ?: flowOf(null)

    override val isLocationAvailable: StateFlow<Boolean> = locationFlow
        .map { it != null }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = banalRepo?.currentLocation?.value != null
        )

    private var currentInputs: UiInputs = UiInputs(
        filterCriteria = KnownLocationsFilterCriteria(minStarts = initialConfiguredMinStarts),
        configuredMinStarts = initialConfiguredMinStarts,
        isMetric = initialIsMetricValue
    )

    private val _uiState = MutableStateFlow(buildUiState(currentInputs))
    val uiState: StateFlow<KnownLocationsUiState> = _uiState.asStateFlow()

    init {
        observeUnitPreference(application, initialIsMetric, isMetricFlow)

        // REQ-STB-020.4: Only finished workouts participate in O(locations * N) start counting.
        val finishedWorkoutsFlow: Flow<List<WorkoutData>> = workoutRepo?.allWorkouts
            ?.map { workouts -> workouts.filter { it.finished } }
            ?.distinctUntilChangedBy { finishedWorkouts ->
                finishedWorkouts.map { Triple(it.id, it.startLatLng, it.bSportType) }
            }
            ?: flowOf(emptyList())

        // Declarative spatial grouping flow; skips heavy O(locations * N) work on GPS/sort/filter/dialog updates.
        val spatialGroupingFlow: Flow<SpatialGroupingResult> = combine(
            repository.locationsFlow,
            clusterRepository.allClusters,
            finishedWorkoutsFlow
        ) { locations, clusters, finishedWorkouts ->
            Triple(locations, clusters, finishedWorkouts)
        }.map { (locations, clusters, finishedWorkouts) ->
            if (locations.isEmpty()) {
                SpatialGroupingResult(locations = locations, isLoaded = true)
            } else {
                val (sportStartsMapping, clustersMapping) = withContext(defaultDispatcher) {
                    Pair(
                        groupSportStartsByLocation(locations, finishedWorkouts),
                        groupClustersByLocation(locations, clusters)
                    )
                }
                SpatialGroupingResult(
                    locations = locations,
                    clustersByLocationId = clustersMapping,
                    startsByLocationId = sportStartsMapping.mapValues { it.value.total },
                    sportStartsByLocationId = sportStartsMapping,
                    isLoaded = true
                )
            }
        }

        viewModelScope.launch {
            spatialGroupingFlow.collect { spatial ->
                updateInputsAndState { it.copy(spatial = spatial) }
            }
        }

        viewModelScope.launch {
            locationFlow.distinctUntilChanged().collect { userLoc ->
                updateInputsAndState { it.copy(userLocation = userLoc) }
            }
        }

        viewModelScope.launch {
            minStartsFlow.distinctUntilChanged().collect { configuredMinStarts ->
                updateInputsAndState { inputs ->
                    val previousObserved = lastObservedConfiguredMinStarts
                    lastObservedConfiguredMinStarts = configuredMinStarts
                    val settingChanged = previousObserved != null && previousObserved != configuredMinStarts
                    if (settingChanged) {
                        hasUserEditedMinStartsFilter = false
                    }
                    val nextCriteria = if (settingChanged || !hasUserEditedMinStartsFilter) {
                        inputs.filterCriteria.copy(minStarts = configuredMinStarts)
                    } else {
                        inputs.filterCriteria
                    }
                    inputs.copy(
                        configuredMinStarts = configuredMinStarts,
                        filterCriteria = nextCriteria
                    )
                }
            }
        }

        viewModelScope.launch {
            repository.reconcileHitCounts()
            repository.healLegacyNames()
            workoutRepo?.loadAllWorkouts()
        }
    }

    override fun onCleared() {
        unitPrefListener?.let { listener ->
            runCatching { unitPrefs?.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        unitPrefListener = null
        unitPrefs = null
        super.onCleared()
    }

    private fun observeUnitPreference(
        application: Application,
        initialIsMetric: Boolean?,
        isMetricFlow: Flow<Boolean>?
    ) {
        when {
            isMetricFlow != null -> {
                viewModelScope.launch {
                    isMetricFlow.distinctUntilChanged().collect { isMetric ->
                        updateInputsAndState { it.copy(isMetric = isMetric) }
                    }
                }
            }
            initialIsMetric == null -> {
                val prefs = safeDefaultSharedPreferences(application) ?: return
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
                    if (key == TrainingApplication.SP_UNITS || key == null) {
                        val updated = resolveIsMetricFromPrefs(shared)
                        updateInputsAndState { it.copy(isMetric = updated) }
                    }
                }
                unitPrefs = prefs
                unitPrefListener = listener
                runCatching { prefs.registerOnSharedPreferenceChangeListener(listener) }
            }
        }
    }

    private fun safeDefaultSharedPreferences(application: Application): SharedPreferences? =
        runCatching { PreferenceManager.getDefaultSharedPreferences(application) }.getOrNull()

    private fun resolveIsMetricFromPrefs(prefs: SharedPreferences?): Boolean {
        if (prefs != null && runCatching { prefs.contains(TrainingApplication.SP_UNITS) }.getOrDefault(false)) {
            val raw = runCatching {
                prefs.getString(TrainingApplication.SP_UNITS, MyUnits.METRIC.name)
            }.getOrNull()
            return raw != MyUnits.IMPERIAL.name
        }
        return runCatching { TrainingApplication.getUnit() == MyUnits.METRIC }.getOrDefault(true)
    }

    private inline fun updateInputsAndState(transform: (UiInputs) -> UiInputs) {
        synchronized(stateLock) {
            val next = transform(currentInputs)
            if (next != currentInputs) {
                currentInputs = next
                _uiState.value = buildUiState(next)
            }
        }
    }

    private fun buildUiState(inputs: UiInputs): KnownLocationsUiState {
        val spatial = inputs.spatial
        val sorted = applySort(spatial.locations, inputs.sortOrder, inputs.userLocation, spatial.startsByLocationId)
        val filtered = applyFilter(sorted, inputs.filterCriteria, spatial.startsByLocationId)
        val resolvedEditSelection = inputs.editDialogState.selected?.let { sel ->
            if (sel.id == 0L) sel else spatial.locations.find { it.id == sel.id } ?: sel
        }
        return KnownLocationsUiState(
            locations = sorted,
            filteredLocations = filtered,
            clustersByLocationId = spatial.clustersByLocationId,
            startsByLocationId = spatial.startsByLocationId,
            sportStartsByLocationId = spatial.sportStartsByLocationId,
            sortOrder = inputs.sortOrder,
            isLocationAvailable = inputs.userLocation != null,
            userLocation = inputs.userLocation,
            searchQuery = inputs.filterCriteria.query,
            filterCriteria = inputs.filterCriteria,
            configuredMinStarts = inputs.configuredMinStarts,
            isMetric = inputs.isMetric,
            isLoading = !spatial.isLoaded,
            selectedLocationForEdit = resolvedEditSelection,
            showMapInEditDialog = inputs.editDialogState.showMap
        )
    }

    /**
     * Sets the active sort order for known locations.
     */
    override fun setSortOrder(order: KnownLocationSortOrder) {
        super.setSortOrder(order)
        updateInputsAndState { it.copy(sortOrder = order) }
    }

    /**
     * Updates active text search query and recomputes filtered locations.
     */
    fun setSearchQuery(query: String) {
        updateInputsAndState { inputs ->
            inputs.copy(filterCriteria = inputs.filterCriteria.copy(query = query))
        }
    }

    /**
     * Applies new multi-dimensional filter criteria (REQ-UI-466).
     */
    fun setFilterCriteria(criteria: KnownLocationsFilterCriteria) {
        updateInputsAndState { inputs ->
            if (criteria.minStarts != inputs.filterCriteria.minStarts) {
                hasUserEditedMinStartsFilter = true
            }
            inputs.copy(filterCriteria = criteria)
        }
    }

    /**
     * Updates minimum starts threshold without affecting active query (REQ-UI-466.1, REQ-UI-466.3).
     */
    fun setMinStarts(minStarts: Int?) {
        hasUserEditedMinStartsFilter = true
        updateInputsAndState { inputs ->
            inputs.copy(filterCriteria = inputs.filterCriteria.copy(minStarts = minStarts))
        }
    }

    /**
     * Toggles whether manually added locations bypass the minimum-starts threshold (REQ-UI-466.1, REQ-UI-466.4).
     */
    fun setAlwaysShowManualLocations(enabled: Boolean) {
        updateInputsAndState { inputs ->
            inputs.copy(filterCriteria = inputs.filterCriteria.copy(alwaysShowManualLocations = enabled))
        }
    }

    /**
     * Resets all filter criteria to empty (minStarts = null, query = "", alwaysShowManualLocations = false).
     */
    fun clearFilters() {
        hasUserEditedMinStartsFilter = true
        setFilterCriteria(
            KnownLocationsFilterCriteria(
                query = "",
                minStarts = null,
                alwaysShowManualLocations = false
            )
        )
    }

    /**
     * Opens modal edit dialog for the specified location item.
     */
    fun openEditDialog(location: KnownLocationItem, showMap: Boolean = false) {
        updateInputsAndState { inputs ->
            inputs.copy(editDialogState = EditDialogState(selected = location, showMap = showMap))
        }
    }

    /**
     * Opens modal edit dialog with a new location template for athlete creation (REQ-UI-470.3, REQ-STB-058.2).
     * Always enables the interactive map picker (`showMap = true`) and guards non-finite altitude defaults.
     */
    fun openCreateDialog() {
        val state = _uiState.value
        val validUserLoc = state.userLocation?.takeIf {
            GeoUtils.isValidGpsCoordinate(it.latitude, it.longitude)
        }
        val firstValidLocation = state.locations.firstOrNull {
            GeoUtils.isValidGpsCoordinate(it.latLng.latitude, it.latLng.longitude)
        }
        val defaultLatLng = validUserLoc ?: firstValidLocation?.latLng ?: LatLng(0.0, 0.0)
        val defaultAltitude = firstValidLocation?.altitude?.takeIf { it.isFinite() } ?: 0.0

        val newTemplate = KnownLocationItem(
            id = 0L,
            name = "",
            altitude = defaultAltitude,
            radius = KnownLocationsDatabaseManager.DEFAULT_RADIUS,
            latLng = defaultLatLng,
            hitCount = 0,
            isLocked = true,
            source = ElevationSource.MANUAL_USER,
            isHome = false
        )
        updateInputsAndState { inputs ->
            inputs.copy(editDialogState = EditDialogState(selected = newTemplate, showMap = true))
        }
    }

    /**
     * Updates pending coordinates in the active create/edit dialog after interactive map selection
     * (`REQ-STB-058.2`). Rejects Null-Island and non-finite coordinates.
     */
    fun updateEditingCoordinates(latLng: LatLng) {
        if (!GeoUtils.isValidGpsCoordinate(latLng.latitude, latLng.longitude)) return
        updateInputsAndState { inputs ->
            val selected = inputs.editDialogState.selected ?: return@updateInputsAndState inputs
            inputs.copy(
                editDialogState = inputs.editDialogState.copy(selected = selected.copy(latLng = latLng))
            )
        }
    }

    /**
     * Dismisses modal edit dialog.
     */
    fun dismissEditDialog() {
        updateInputsAndState { inputs ->
            inputs.copy(editDialogState = EditDialogState(selected = null, showMap = false))
        }
    }

    /**
     * Creates a new known location manually via repository (REQ-UI-470.3, REQ-STB-058.2).
     * Rejects Null-Island `(0.0, 0.0)`, out-of-range, and non-finite coordinates.
     */
    fun createLocation(
        name: String,
        altitude: Double,
        radius: Int,
        latLng: LatLng,
        source: ElevationSource = ElevationSource.MANUAL_USER,
        isHome: Boolean = false
    ) {
        if (!GeoUtils.isValidGpsCoordinate(latLng.latitude, latLng.longitude) || !altitude.isFinite()) {
            return
        }
        viewModelScope.launch {
            repository.addLocation(
                name = name,
                altitude = altitude,
                radius = radius,
                latLng = latLng,
                source = source,
                isHome = isHome
            )
            dismissEditDialog()
        }
    }

    /**
     * Commits edited location changes to database via repository.
     * When [source] is [ElevationSource.MANUAL_USER], the record is automatically locked.
     */
    fun updateLocation(id: Long, name: String, altitude: Double, source: ElevationSource) {
        viewModelScope.launch {
            repository.updateLocation(id, name, altitude, source)
            dismissEditDialog()
        }
    }

    /**
     * Commits edited location changes including custom geofence radius to database via repository.
     * When [source] is [ElevationSource.MANUAL_USER], the record is automatically locked.
     */
    fun updateLocation(id: Long, name: String, altitude: Double, radius: Int, source: ElevationSource) {
        viewModelScope.launch {
            repository.updateLocation(id, name, altitude, radius, source)
            dismissEditDialog()
        }
    }

    /**
     * Commits edited location changes including custom geofence radius and home base status (REQ-MAP-034).
     */
    fun updateLocation(
        id: Long,
        name: String,
        altitude: Double,
        radius: Int,
        source: ElevationSource,
        isHome: Boolean
    ) {
        if (id == 0L) {
            val template = _uiState.value.selectedLocationForEdit
            val latLng = template?.latLng ?: return
            createLocation(name, altitude, radius, latLng, source, isHome)
            return
        }
        viewModelScope.launch {
            repository.updateLocation(id, name, altitude, radius, source)
            if (isHome) {
                repository.setHomeLocation(id)
            } else {
                val current = repository.locationsFlow.value.firstOrNull { it.id == id }
                if (current?.isHome == true) {
                    repository.clearHomeLocation()
                }
            }
            dismissEditDialog()
        }
    }

    /**
     * Atomically sets the specified location as the designated home base (REQ-MAP-034).
     */
    fun setHomeLocation(id: Long) {
        viewModelScope.launch {
            repository.setHomeLocation(id)
        }
    }

    /**
     * Clears the designated home base across all locations (REQ-MAP-034).
     */
    fun clearHomeLocation() {
        viewModelScope.launch {
            repository.clearHomeLocation()
        }
    }

    /**
     * Deletes a known location.
     */
    fun deleteLocation(id: Long) {
        viewModelScope.launch {
            repository.deleteLocation(id)
            if (_uiState.value.selectedLocationForEdit?.id == id) {
                dismissEditDialog()
            }
        }
    }

    /**
     * ATT-5889 / REQ-SET-095.2: Retrieves candidate locations for merging with [source],
     * filtering to those within 2,000 meters geodetic distance and sorting ascending by raw
     * numeric distance (ATT-3324).
     */
    fun getCandidateLocationsForMerge(source: KnownLocationItem): List<Pair<KnownLocationItem, Double>> {
        val all = repository.locationsFlow.value
        return all.filter { it.id != source.id }
            .map { candidate ->
                val dist = KnownLocationsGeometryMath.calculateDistanceMeters(source.latLng, candidate.latLng)
                Pair(candidate, dist)
            }
            .filter { it.second.isFinite() && it.second <= 2000.0 }
            .sortedBy { it.second }
    }

    /**
     * Asynchronously computes merge candidates off the main thread on [defaultDispatcher]
     * (`REQ-STB-058.2`, `REQ-NFR-018`) without swallowing coroutine cancellation.
     */
    suspend fun loadCandidateLocationsForMerge(
        source: KnownLocationItem
    ): List<Pair<KnownLocationItem, Double>> = withContext(defaultDispatcher) {
        getCandidateLocationsForMerge(source)
    }

    /**
     * ATT-5889 / REQ-SET-095.5: Dispatches merging of [source] location into [target] location.
     */
    fun mergeLocations(source: KnownLocationItem, target: KnownLocationItem) {
        viewModelScope.launch {
            repository.mergeLocations(source, target)
            clusterRepository.refreshClusters()
            if (_uiState.value.selectedLocationForEdit?.id == source.id) {
                dismissEditDialog()
            }
        }
    }

    /**
     * Queries Open-Meteo DEM elevation and commits updated altitude to repository.
     */
    suspend fun refreshDem(id: Long, latLng: LatLng): ElevationResult {
        return repository.refreshDem(id, latLng)
    }

    /**
     * Dispatches legacy placeholder name healing in background.
     */
    fun healLegacyNames() {
        viewModelScope.launch {
            repository.healLegacyNames()
        }
    }

    private fun applySort(
        items: List<KnownLocationItem>,
        sortOrder: KnownLocationSortOrder,
        userLocation: LatLng? = _uiState.value.userLocation,
        startsByLocationId: Map<Long, Int> = _uiState.value.startsByLocationId
    ): List<KnownLocationItem> {
        return when (sortOrder) {
            KnownLocationSortOrder.STARTS -> items.sortedWith(
                compareByDescending<KnownLocationItem> { startsByLocationId[it.id] ?: it.hitCount }
                    .thenBy { it.name.lowercase() }
            )
            KnownLocationSortOrder.DISTANCE_TO_USER -> {
                if (userLocation == null) {
                    items.sortedWith(
                        compareByDescending<KnownLocationItem> { startsByLocationId[it.id] ?: it.hitCount }
                            .thenBy { it.name.lowercase() }
                    )
                } else {
                    items.sortedWith(
                        compareBy<KnownLocationItem> { item ->
                            calculateDistance(
                                userLocation.latitude, userLocation.longitude,
                                item.latLng.latitude, item.latLng.longitude
                            )
                        }.thenBy { it.name.lowercase() }
                    )
                }
            }
            KnownLocationSortOrder.ALTITUDE -> items.sortedWith(
                compareByDescending<KnownLocationItem> { it.altitude }
                    .thenBy { it.name.lowercase() }
            )
            KnownLocationSortOrder.NAME -> items.sortedWith(
                compareBy<KnownLocationItem> { it.name.lowercase() }
                    .thenByDescending { startsByLocationId[it.id] ?: it.hitCount }
            )
        }
    }

    private data class SpatialLocationBounds(
        val item: KnownLocationItem,
        val minLat: Double,
        val maxLat: Double,
        val minLng: Double,
        val maxLng: Double
    )

    @VisibleForTesting
    internal fun groupSportStartsByLocation(
        locations: List<KnownLocationItem>,
        workouts: List<WorkoutData>
    ): Map<Long, SportStartsCount> {
        if (locations.isEmpty() || workouts.isEmpty()) return emptyMap()
        val boundsList = locations.map { loc ->
            val latDelta = loc.radius / 111139.0
            val cosLat = Math.cos(Math.toRadians(loc.latLng.latitude))
            val lngDelta = loc.radius / (111139.0 * Math.max(0.01, Math.abs(cosLat)))
            SpatialLocationBounds(
                item = loc,
                minLat = loc.latLng.latitude - latDelta,
                maxLat = loc.latLng.latitude + latDelta,
                minLng = loc.latLng.longitude - lngDelta,
                maxLng = loc.latLng.longitude + lngDelta
            )
        }
        val result = mutableMapOf<Long, SportStartsCount>()
        for (workout in workouts) {
            val start = workout.startLatLng ?: continue
            for (bounds in boundsList) {
                if (start.latitude < bounds.minLat || start.latitude > bounds.maxLat ||
                    start.longitude < bounds.minLng || start.longitude > bounds.maxLng
                ) {
                    continue
                }
                val distance = WorkoutClusterEngine.distanceBetween(bounds.item.latLng, start)
                if (distance <= bounds.item.radius) {
                    val current = result[bounds.item.id] ?: SportStartsCount()
                    val updated = when (workout.bSportType) {
                        BSportType.BIKE -> current.copy(bike = current.bike + 1)
                        BSportType.RUN -> current.copy(run = current.run + 1)
                        else -> current.copy(other = current.other + 1)
                    }
                    result[bounds.item.id] = updated
                }
            }
        }
        return result
    }

    @VisibleForTesting
    internal fun groupStartsByLocation(
        locations: List<KnownLocationItem>,
        workouts: List<WorkoutData>
    ): Map<Long, Int> {
        return groupSportStartsByLocation(locations, workouts).mapValues { it.value.total }
    }

    private fun applyFilter(
        items: List<KnownLocationItem>,
        criteria: KnownLocationsFilterCriteria,
        startsMapping: Map<Long, Int>
    ): List<KnownLocationItem> {
        return items.filter { item ->
            val effectiveStarts = startsMapping[item.id] ?: item.hitCount
            criteria.matches(item, effectiveStarts)
        }
    }

    @VisibleForTesting
    internal fun applyFilter(items: List<KnownLocationItem>, query: String): List<KnownLocationItem> {
        val criteria = KnownLocationsFilterCriteria(query = query, minStarts = null)
        return applyFilter(items, criteria, emptyMap())
    }

    private fun groupClustersByLocation(
        locations: List<KnownLocationItem>,
        clusters: List<WorkoutCluster>
    ): Map<Long, List<WorkoutCluster>> {
        if (locations.isEmpty() || clusters.isEmpty()) return emptyMap()
        val result = mutableMapOf<Long, MutableList<WorkoutCluster>>()
        for (cluster in clusters) {
            val clusterStart = LatLng(cluster.startLat, cluster.startLng)
            for (location in locations) {
                val distance = WorkoutClusterEngine.distanceBetween(location.latLng, clusterStart)
                if (distance <= location.radius) {
                    result.getOrPut(location.id) { mutableListOf() }.add(cluster)
                }
            }
        }
        return result
    }
}
