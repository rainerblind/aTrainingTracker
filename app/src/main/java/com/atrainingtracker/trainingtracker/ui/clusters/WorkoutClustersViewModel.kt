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
 */

package com.atrainingtracker.trainingtracker.ui.clusters

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.util.BaseMappableListViewModel
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ClusterMutationEvent
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.database.ClusterCorridorVariant
import com.atrainingtracker.trainingtracker.database.WorkoutClusterCorridorDetector
import com.atrainingtracker.util.safeEnumValueOfOrNull
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.RoutesRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDataWithTrack
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.toClusterWorkoutSnapshot
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.toMapTrack
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import com.atrainingtracker.trainingtracker.util.runCatchingCancellable
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
import com.atrainingtracker.trainingtracker.ui.util.MigrationStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val DEFAULT_CLUSTER_FILTER_CRITERIA = ClusterFilterCriteria(minHitCount = 5)

/**
 * Manages the UI state and background processing for the Favorite Tracks (Workout Clusters) hub.
 *
 * This ViewModel orchestrates the discovery and organization of recurring route families.
 * It features a selection-driven loading model that pre-calculates exhaustive map data
 * (Tracks, Heatmaps, Markers) in the background to ensure a fluid user experience.
 *
 * Architectural Role: Presentation layer for recurring spatial patterns.
 * Threading: Intensive map data processing is offloaded to [Dispatchers.Default].
 */
class WorkoutClustersViewModel @JvmOverloads constructor(
    application: Application,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) : BaseMappableListViewModel<WorkoutCluster, ClusterSortOrder>(
    application = application,
    initialSortOrder = ClusterSortOrder.RECORDINGS,
    distanceSortOrder = ClusterSortOrder.DISTANCE_TO_USER
) {

    private val repository = WorkoutClusterRepository.getInstance(application)
    private val routesRepository = RoutesRepository.getInstance(application)
    private val banalRepository = BANALServiceRepository.getInstance(application)
    private val discoveryManager = EquipmentAndSportTypeDiscoveryManager.getInstance(application)
    private val preferenceManager = MyPreferenceManager.getInstance(application)
    private val knownLocationsRepo = KnownLocationsRepository.getInstance(application)
    private val tuningPreferencesDataStore = TuningPreferencesDataStore.getInstance(application)

    val allClusters: StateFlow<List<WorkoutCluster>> = repository.allClusters
    val knownLocations: StateFlow<List<KnownLocationItem>> = knownLocationsRepo.locationsFlow
    val currentLocation: StateFlow<LatLng?> = banalRepository.currentLocation

    private val _selectedCluster = MutableStateFlow<WorkoutCluster?>(null)
    val selectedCluster: StateFlow<WorkoutCluster?> = _selectedCluster.asStateFlow()

    val sportMetadataById: StateFlow<Map<Long, ClusterSportMetadata>> = combine(
        allClusters,
        _selectedCluster,
        merge(flowOf(Unit), SportTypesRepository.sportTypesChanged)
    ) { clusters, selected, _ ->
        val sportIds = buildSet {
            clusters.forEach { add(it.probableSportId) }
            selected?.let { add(it.probableSportId) }
        }
        sportIds.associateWith { sportId ->
            val sportName = repository.getSportName(sportId)
            val bSportType = repository.getBSportType(sportId)
            val linkedEquipment = discoveryManager.getEquipmentNamesForSport(sportName).sorted()
            ClusterSportMetadata(
                sportName = sportName,
                bSportType = bSportType,
                linkedEquipment = linkedEquipment
            )
        }
    }
        .flowOn(ioDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap()
        )

    val linkedEquipmentBySport: StateFlow<Map<Long, Set<String>>> = sportMetadataById
        .map { metadata -> metadata.mapValues { it.value.linkedEquipment.toSet() } }
        .flowOn(ioDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap()
        )

    val clusterLocationNames: StateFlow<Map<Long, Pair<String?, String?>>> = combine(
        allClusters,
        _selectedCluster,
        knownLocations
    ) { clusters, selected, locations ->
        if (locations.isEmpty()) {
            emptyMap()
        } else {
            buildMap {
                clusters.forEach { cluster ->
                    put(
                        cluster.id,
                        resolveLocationNameFromKnownLocations(cluster.startLat, cluster.startLng, locations) to
                            resolveLocationNameFromKnownLocations(cluster.endLat, cluster.endLng, locations)
                    )
                }
                if (selected != null && !containsKey(selected.id)) {
                    put(
                        selected.id,
                        resolveLocationNameFromKnownLocations(selected.startLat, selected.startLng, locations) to
                            resolveLocationNameFromKnownLocations(selected.endLat, selected.endLng, locations)
                    )
                }
            }
        }
    }
        .flowOn(ioDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyMap()
        )

    private val _clusterWorkouts = MutableStateFlow<List<WorkoutData>>(emptyList())
    val clusterWorkouts: StateFlow<List<WorkoutData>> = _clusterWorkouts.asStateFlow()

    val migrationStatus: StateFlow<MigrationStatus?> = repository.migrationStatus

    private val _unclusteredWorkouts = MutableStateFlow<List<WorkoutData>>(emptyList())
    val unclusteredWorkouts: StateFlow<List<WorkoutData>> = _unclusteredWorkouts.asStateFlow()

    private var selectionJob: Job? = null
    private var selectionGeneration: Long = 0L

    private val _linkedRoute = MutableStateFlow<RouteWithPath?>(null)
    val linkedRoute: StateFlow<RouteWithPath?> = _linkedRoute.asStateFlow()

    private val _mapState = MutableStateFlow(ClusterMapState())
    val mapState: StateFlow<ClusterMapState> = _mapState.asStateFlow()

    val clusterStats: StateFlow<Map<Long, WorkoutClusterStats>> = repository.clusterStats

    val selectedClusterStats: StateFlow<WorkoutClusterStats?> = combine(
        _selectedCluster,
        repository.clusterStats
    ) { cluster, statsMap ->
        cluster?.let { statsMap[it.id] }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _isRecalculating = MutableStateFlow(false)
    val isRecalculating: StateFlow<Boolean> = _isRecalculating.asStateFlow()

    val enabledMarkerTypes: StateFlow<Set<ClusterMarkerType>> = preferenceManager.enabledClusterMarkerTypesFlow
        .map { strings ->
            strings.mapNotNull {
                safeEnumValueOfOrNull<ClusterMarkerType>(it)
            }.toSet()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ClusterMarkerType.entries.toSet())

    private val _filterCriteria = MutableStateFlow(DEFAULT_CLUSTER_FILTER_CRITERIA)
    val filterCriteria: StateFlow<ClusterFilterCriteria> = _filterCriteria.asStateFlow()

    private val filterPersistMutex = Mutex()
    private val unackedFilterWrites = ArrayDeque<ClusterFilterCriteria>()
    private var hasReceivedInitialFilter = false
    private var hasLocalFilterEdit = false
    private var inFlightFilterWrites = 0
    private var lastObservedPersistedFilter: ClusterFilterCriteria? = null

    // --- SPLIT CLUSTER STATE (REQ-SET-096, ATT-5900) ---
    private val _splitCorridorThreshold = MutableStateFlow(500.0)
    val splitCorridorThreshold: StateFlow<Double> = _splitCorridorThreshold.asStateFlow()

    private val _detectedVariants = MutableStateFlow<List<ClusterCorridorVariant>>(emptyList())
    val detectedVariants: StateFlow<List<ClusterCorridorVariant>> = _detectedVariants.asStateFlow()

    private val _isSplitPreviewActive = MutableStateFlow(false)
    val isSplitPreviewActive: StateFlow<Boolean> = _isSplitPreviewActive.asStateFlow()

    val splitVariantPaths: StateFlow<List<ColoredPolylinePath>> = combine(
        _isSplitPreviewActive,
        _detectedVariants
    ) { active, variants ->
        if (!active || variants.isEmpty()) {
            emptyList()
        } else {
            variants.flatMapIndexed { groupIndex, variant ->
                val color = getVariantColor(groupIndex)
                variant.allPaths.mapIndexed { pathIndex, points ->
                    ColoredPolylinePath(
                        id = (variant.groupId * 10000L) + pathIndex,
                        latLngs = points,
                        color = color,
                        width = 8f
                    )
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    override val isLocationAvailable: StateFlow<Boolean> = currentLocation
        .map { it != null }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = currentLocation.value != null
        )

    /**
     * Sorts a list of [WorkoutCluster]s according to the specified [ClusterSortOrder].
     */
    fun sortClusters(
        clusters: List<WorkoutCluster>,
        order: ClusterSortOrder,
        location: LatLng?
    ): List<WorkoutCluster> {
        return when (order) {
            ClusterSortOrder.RECORDINGS ->
                clusters.sortedWith(
                    compareByDescending<WorkoutCluster> { it.hitCount }
                        .thenBy { it.name.lowercase() }
                )
            ClusterSortOrder.DISTANCE ->
                clusters.sortedWith(
                    compareByDescending<WorkoutCluster> { it.refDistance }
                        .thenBy { it.name.lowercase() }
                )
            ClusterSortOrder.NAME ->
                clusters.sortedBy { it.name.lowercase() }
            ClusterSortOrder.DISTANCE_TO_USER -> {
                if (location == null) {
                    clusters.sortedBy { it.name.lowercase() }
                } else {
                    clusters.sortedBy { cluster ->
                        calculateDistance(
                            location.latitude, location.longitude,
                            cluster.startLat, cluster.startLng
                        )
                    }
                }
            }
        }
    }


    val availableEquipment: StateFlow<List<String>> = sportMetadataById
        .map { metadata ->
            metadata.values.flatMap { it.linkedEquipment }.distinct().sorted()
        }
        .flowOn(ioDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    @Suppress("TooGenericExceptionCaught")
    fun setFilterCriteria(criteria: ClusterFilterCriteria) {
        hasLocalFilterEdit = true
        _filterCriteria.value = criteria
        val expectedLatestPersisted = unackedFilterWrites.lastOrNull() ?: lastObservedPersistedFilter
        if (expectedLatestPersisted != criteria) {
            unackedFilterWrites.addLast(criteria)
        }
        inFlightFilterWrites++
        viewModelScope.launch {
            try {
                filterPersistMutex.withLock {
                    withContext(ioDispatcher) {
                        preferenceManager.setClusterFilterCriteria(criteria)
                    }
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                runCatching { android.util.Log.w("WorkoutClustersVM", "Failed to persist cluster filter criteria", e) }
            } finally {
                inFlightFilterWrites = (inFlightFilterWrites - 1).coerceAtLeast(0)
            }
        }
    }

    fun clearFilterCriteria() {
        setFilterCriteria(ClusterFilterCriteria())
    }

    fun updateFilterCriteria(transform: (ClusterFilterCriteria) -> ClusterFilterCriteria) {
        val newCriteria = transform(filterCriteria.value)
        setFilterCriteria(newCriteria)
    }

    private fun observeFilterCriteria() {
        viewModelScope.launch {
            preferenceManager.clusterFilterCriteriaFlow
                .distinctUntilChanged()
                .collect { persisted ->
                    lastObservedPersistedFilter = persisted
                    if (!hasReceivedInitialFilter) {
                        hasReceivedInitialFilter = true
                        if (!hasLocalFilterEdit && persisted.isNotEmpty) {
                            _filterCriteria.value = persisted
                        }
                        return@collect
                    }
                    val matchedIdx = unackedFilterWrites.indexOfFirst { it == persisted }
                    if (matchedIdx >= 0) {
                        repeat(matchedIdx + 1) { unackedFilterWrites.removeFirst() }
                        return@collect
                    }
                    if (inFlightFilterWrites == 0) {
                        unackedFilterWrites.clear()
                        _filterCriteria.value = if (persisted.isEmpty) DEFAULT_CLUSTER_FILTER_CRITERIA else persisted
                    }
                }
        }
        viewModelScope.launch {
            preferenceManager.clusterFilterResetEvents.collect {
                unackedFilterWrites.clear()
                hasLocalFilterEdit = false
                lastObservedPersistedFilter = ClusterFilterCriteria()
                _filterCriteria.value = DEFAULT_CLUSTER_FILTER_CRITERIA
            }
        }
    }

    private fun observeTuningPreferences() {
        viewModelScope.launch {
            tuningPreferencesDataStore.tuningConfigFlow.collect { config ->
                endpointTolerance = config.clusterTolEndpoints
                apexTolerance = config.clusterTolApex
                distanceTolerance = config.clusterTolDistance
                altitudePositionTolerance = config.clusterTolAltitudePos
                useSportTypeForClustering = config.clusterUseSportType
                useAltitudePosForClustering = config.clusterUseAltitudePos
                clusterScoreThreshold = config.clusterScoreThreshold
            }
        }
    }

    fun toggleMarkerType(type: ClusterMarkerType) {
        viewModelScope.launch {
            val enabled = enabledMarkerTypes.value.contains(type)
            preferenceManager.setClusterMarkerTypeEnabled(type.name, !enabled)
        }
    }

    private val _recalculationFinished = MutableSharedFlow<Unit>()
    val recalculationFinished: SharedFlow<Unit> = _recalculationFinished.asSharedFlow()

    // Tuning Parameters State
    var endpointTolerance by mutableStateOf(TrainingApplication.getClusterTolEndpoints())
    var apexTolerance by mutableStateOf(TrainingApplication.getClusterTolApex())
    var distanceTolerance by mutableStateOf(TrainingApplication.getClusterTolDistance())
    var altitudePositionTolerance by mutableStateOf(TrainingApplication.getClusterTolAltitudePos())
    var useSportTypeForClustering by mutableStateOf(TrainingApplication.useSportTypeForClustering())
    var useAltitudePosForClustering by mutableStateOf(TrainingApplication.useAltitudePosForClustering())
    var clusterScoreThreshold by mutableStateOf(TrainingApplication.getClusterScoreThreshold())

    private inline fun updatePeekedWorkout(transform: (WorkoutData) -> WorkoutData) {
        _peekedWorkoutDataWithTrack.update { peeked ->
            val currentWorkout = peeked?.workoutData ?: return@update peeked
            val updatedWorkout = transform(currentWorkout)
            if (updatedWorkout != currentWorkout) peeked.copy(workoutData = updatedWorkout) else peeked
        }
    }

    private fun observeClusterMutations() {
        viewModelScope.launch {
            repository.clusterMutationEvents.collect { event ->
                when (event) {
                    is ClusterMutationEvent.Renamed -> handleClusterRenamedEvent(event)
                    is ClusterMutationEvent.Deleted -> handleClusterDeletedEvent(event)
                    is ClusterMutationEvent.Merged -> handleClusterMergedEvent(event)
                    is ClusterMutationEvent.Split -> handleClusterSplitEvent(event)
                }
            }
        }
    }

    private fun handleClusterRenamedEvent(event: ClusterMutationEvent.Renamed) {
        _clusterWorkouts.update { list ->
            list.map { workout ->
                if (workout.clusterId == event.clusterId) {
                    workout.copy(clusterName = event.newName)
                } else {
                    workout
                }
            }
        }
        updatePeekedWorkout { workout ->
            if (workout.clusterId == event.clusterId) {
                workout.copy(clusterName = event.newName)
            } else {
                workout
            }
        }
        _selectedCluster.update { selected ->
            if (selected?.id == event.clusterId) selected.copy(name = event.newName) else selected
        }
    }

    private suspend fun handleClusterDeletedEvent(event: ClusterMutationEvent.Deleted) {
        val hadWorkoutsFromDeletedCluster =
            _clusterWorkouts.value.any { it.clusterId == event.clusterId }
        _clusterWorkouts.update { list ->
            list.filterNot { it.clusterId == event.clusterId }
        }
        updatePeekedWorkout { workout ->
            if (workout.clusterId == event.clusterId) {
                workout.copy(clusterId = -1L, clusterName = null)
            } else {
                workout
            }
        }
        if (_selectedCluster.value?.id == event.clusterId) {
            _selectedCluster.value = null
        }
        if (hadWorkoutsFromDeletedCluster) {
            _unclusteredWorkouts.value = repository.getUnclusteredWorkouts()
        }
    }

    private suspend fun handleClusterMergedEvent(event: ClusterMutationEvent.Merged) {
        _clusterWorkouts.update { list ->
            list.map { workout ->
                if (workout.clusterId == event.sourceId ||
                    (workout.clusterId == event.targetId && workout.clusterName != event.targetName)
                ) {
                    workout.copy(clusterId = event.targetId, clusterName = event.targetName)
                } else {
                    workout
                }
            }
        }
        updatePeekedWorkout { workout ->
            if (workout.clusterId == event.sourceId || workout.clusterId == event.targetId) {
                workout.copy(clusterId = event.targetId, clusterName = event.targetName)
            } else {
                workout
            }
        }
        if (_selectedCluster.value?.id == event.sourceId ||
            _selectedCluster.value?.id == event.targetId
        ) {
            allClusters.value.find { it.id == event.targetId }?.let { refreshedTarget ->
                _selectedCluster.value = refreshedTarget
            }
            _clusterWorkouts.value = repository.getWorkoutsForCluster(event.targetId)
        }
    }

    private suspend fun handleClusterSplitEvent(event: ClusterMutationEvent.Split) {
        val affectedSet = event.affectedWorkoutIds.toSet()
        _clusterWorkouts.update { list ->
            list.filterNot { it.id in affectedSet }
        }
        val peekedWorkout = _peekedWorkoutDataWithTrack.value?.workoutData
        if (peekedWorkout != null && peekedWorkout.id in affectedSet) {
            val updatedWorkout = runCatchingCancellable {
                WorkoutRepository.getInstance(getApplication())
                    .allWorkouts.value
                    .find { it.id == peekedWorkout.id }
            }.getOrNull()
            if (updatedWorkout != null) {
                updatePeekedWorkout { updatedWorkout }
            }
        }
        if (_selectedCluster.value?.id == event.primaryClusterId) {
            _clusterWorkouts.value = repository.getWorkoutsForCluster(event.primaryClusterId)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            repository.refreshClusters()
            repository.refreshClusterStats()
            _unclusteredWorkouts.value = repository.getUnclusteredWorkouts()
        }
    }

    suspend fun saveTuningParameters() {
        tuningPreferencesDataStore.updateClusterTuning(
            endpointTol = endpointTolerance,
            apexTol = apexTolerance,
            distTol = distanceTolerance,
            altPosTol = altitudePositionTolerance,
            useSport = useSportTypeForClustering,
            useAlt = useAltitudePosForClustering,
            scoreThreshold = clusterScoreThreshold
        )
    }

    @Suppress("TooGenericExceptionCaught")
    fun recalculateClusters() {
        if (!_isRecalculating.compareAndSet(false, true)) return
        var started = false
        val job = try {
            viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                started = true
                var succeeded = false
                try {
                    saveTuningParameters()
                    repository.recalculateClustersWithProgress()
                    succeeded = true
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    runCatching { android.util.Log.w("WorkoutClustersVM", "Failed to recalculate clusters", e) }
                } finally {
                    _isRecalculating.value = false
                }
                if (succeeded) {
                    _recalculationFinished.emit(Unit)
                }
            }
        } catch (t: Throwable) {
            _isRecalculating.value = false
            throw t
        }
        job.invokeOnCompletion { cause ->
            if (cause != null) {
                _isRecalculating.value = false
            }
        }
        if (!started && job.isCompleted) {
            _isRecalculating.value = false
        }
    }

    /**
     * Resolves and selects a [WorkoutCluster] by its unique [clusterId] (ATT-503).
     *
     * Queries in-memory [allClusters] first; falls back to [WorkoutClusterDatabaseManager] on [Dispatchers.IO].
     *
     * @param clusterId The database ID of the target cluster.
     */
    fun selectClusterById(clusterId: Long) {
        viewModelScope.launch {
            val cluster = allClusters.value.find { it.id == clusterId }
                ?: repository.getClusterById(clusterId)
            selectCluster(cluster)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    fun selectCluster(cluster: WorkoutCluster?) {
        val generation = ++selectionGeneration
        selectionJob?.cancel()
        _selectedCluster.value = cluster

        if (cluster != null) {
            selectionJob = viewModelScope.launch {
                _mapState.update { it.copy(isLoading = true) }
                try {
                    val workouts = repository.getWorkoutsForCluster(cluster.id)
                    _clusterWorkouts.value = workouts
                    ensureActive()

                    _linkedRoute.value = routesRepository.getRouteByClusterId(cluster.id)
                    val nextMapState = buildClusterMapState(workouts)
                    if (selectionGeneration == generation) {
                        _mapState.value = nextMapState
                    }
                } catch (e: Exception) {
                    e.rethrowIfCancellation()
                    runCatching { android.util.Log.w("WorkoutClustersVM", "Failed to load cluster ${cluster.id}", e) }
                } finally {
                    if (selectionGeneration == generation) {
                        _mapState.update { it.copy(isLoading = false) }
                    }
                }
            }
        } else {
            _clusterWorkouts.value = emptyList()
            _linkedRoute.value = null
            _mapState.value = ClusterMapState()
            clearPeekSelection()
        }
    }

    private suspend fun buildClusterMapState(workouts: List<WorkoutData>): ClusterMapState =
        withContext(defaultDispatcher) {
            val tracks = workouts.map {
                ensureActive()
                it.toMapTrack().copy(isVisible = true)
            }
            val heatmapPaths = workouts.mapNotNull {
                ensureActive()
                if (it.mapPolyline.isEmpty()) null else try {
                    PolyUtil.decode(it.mapPolyline)
                } catch (_: Exception) {
                    null
                }
            }
            val application = getApplication<Application>()
            val markers = workouts.flatMap { w ->
                ensureActive()
                buildWorkoutPeakMarkers(application, w)
            }
            ClusterMapState(tracks = tracks, heatmapPaths = heatmapPaths, memberMarkers = markers, isLoading = false)
        }

    // --- PEEK / BOTTOM SHEET STATE (SCRUM-196) ---
    private var peekJob: Job? = null
    @androidx.annotation.VisibleForTesting
    internal val currentPeekJob: Job? get() = peekJob

    private val _peekedWorkoutDataWithTrack = MutableStateFlow<WorkoutDataWithTrack?>(null)
    val peekedWorkoutDataWithTrack: StateFlow<WorkoutDataWithTrack?> = _peekedWorkoutDataWithTrack.asStateFlow()

    fun selectWorkoutForPeek(id: Long) {
        peekJob?.cancel()
        peekJob = viewModelScope.launch {
            val workout = _clusterWorkouts.value.find { it.id == id } 
                ?: _unclusteredWorkouts.value.find { it.id == id }

            if (workout != null) {
                val trackPoints = repository.getWorkoutTrackPoints(id, TrackType.BEST)
                val markers = WorkoutRepository.getInstance(getApplication()).getWorkoutMarkers(workout)
                _peekedWorkoutDataWithTrack.value = WorkoutDataWithTrack(workout, trackPoints, markers)
            }
        }
    }

    fun clearPeekSelection() {
        peekJob?.cancel()
        _peekedWorkoutDataWithTrack.value = null
    }

    fun updateClusterIdentity(
        cluster: WorkoutCluster,
        newName: String,
        newSportId: Long,
        hasCounter: Boolean = cluster.hasCounter
    ) {
        val trimmedName = newName.trim()
        if (trimmedName.isEmpty()) return
        viewModelScope.launch {
            val updated = cluster.copy(
                name = trimmedName,
                probableSportId = newSportId,
                hasCounter = hasCounter
            )
            repository.updateCluster(updated)
            // Update selected cluster if it's the one modified
            if (_selectedCluster.value?.id == cluster.id) {
                _selectedCluster.value = updated
            }
        }
    }

    fun deleteCluster(cluster: WorkoutCluster) {
        viewModelScope.launch {
            repository.deleteCluster(cluster.id)
            _selectedCluster.value = null
        }
    }

    /**
     * Scores all other clusters against the source cluster and returns candidates sorted ascending
     * by spatial similarity score (best match at index 0) (ATT-5666 / REQ-SET-089.2).
     */
    fun getCandidateClustersForCluster(source: WorkoutCluster): List<Pair<WorkoutCluster, Double>> {
        val allClusters = repository.allClusters.value.filter { it.id != source.id }
        val engine = WorkoutClusterEngine.getInstance(getApplication())
        val start = LatLng(source.startLat, source.startLng)
        val end = LatLng(source.endLat, source.endLng)
        val apex = LatLng(source.maxDispLat, source.maxDispLng)
        val candidatesWithScores = engine.scoreClusters(
            allClusters,
            start,
            end,
            apex,
            source.refDistance,
            workoutName = source.name,
            candidateSportTypes = if (source.bSportType != BSportType.UNKNOWN) setOf(source.bSportType) else emptySet(),
            minAltPos = source.minAltLatLng,
            maxAltPos = source.maxAltLatLng
        )
        return candidatesWithScores.sortedBy { it.second }
    }

    /**
     * Asynchronously scores merge candidates for [source] off the Main thread (`REQ-STB-057.2`).
     */
    suspend fun loadCandidateClustersForCluster(source: WorkoutCluster): List<Pair<WorkoutCluster, Double>> =
        withContext(ioDispatcher) {
            getCandidateClustersForCluster(source)
        }

    /**
     * Merges source cluster into target cluster in background coroutine (ATT-5666 / REQ-SET-089.4).
     */
    fun mergeClusters(source: WorkoutCluster, target: WorkoutCluster) {
        viewModelScope.launch(ioDispatcher) {
            val success = repository.mergeClusters(source.id, target.id)
            if (success) {
                if (_selectedCluster.value?.id == source.id) {
                    _selectedCluster.value = target
                }
            }
        }
    }

    fun getCandidateClustersForWorkout(workout: WorkoutData): List<Pair<WorkoutCluster, Double>> {
        return repository.getCandidateClustersForWorkout(workout)
    }

    /**
     * Asynchronously scores move/assignment candidates for [workout] off the Main thread (`REQ-STB-057.2`).
     */
    suspend fun loadCandidateClustersForWorkout(workout: WorkoutData): List<Pair<WorkoutCluster, Double>> =
        withContext(ioDispatcher) {
            getCandidateClustersForWorkout(workout)
        }

    fun moveWorkout(workout: WorkoutData, newClusterId: Long) {
        val currentClusterId = workout.clusterId
        if (currentClusterId == newClusterId) return

        viewModelScope.launch(ioDispatcher) {
            val engine = WorkoutClusterEngine.getInstance(getApplication())
            if (repository.hasSpatialFingerprint(workout)) {
                engine.moveWorkoutToCluster(getApplication(), workout.id, currentClusterId, newClusterId)
            } else {
                engine.assignClusterToWorkout(getApplication(), workout.id, newClusterId, forceIdentity = true)
            }
            
            // Refresh state
            repository.refreshClusters()
            
            // Since moveWorkout in engine updates the DB directly, we must ensure memory is refreshed.
            // WorkoutRepository handles this via its internal reload logic if assignClusterToWorkout is used,
            // but engine.moveWorkoutToCluster also updates names.

            // Update both UI lists immediately
            _selectedCluster.value?.let { current ->
                _clusterWorkouts.value = repository.getWorkoutsForCluster(current.id)
            }
            _unclusteredWorkouts.value = repository.getUnclusteredWorkouts()
            
            // Critical: Refresh main history list to reflect the new cluster name/association (ATT-388)
            WorkoutRepository.getInstance(getApplication()).reloadWorkoutData(workout.id)
        }
    }

    /**
     * Unassigns a workout from its current favorite route and refreshes cluster state (ATT-7754 / REQ-SET-059).
     */
    fun unassignWorkout(workout: WorkoutData) {
        viewModelScope.launch(ioDispatcher) {
            val job = WorkoutRepository.getInstance(getApplication()).unassignClusterFromWorkout(workout.id)
            job.join()
            repository.refreshClusters()
            _selectedCluster.value?.let { current ->
                _clusterWorkouts.value = repository.getWorkoutsForCluster(current.id)
            }
            _unclusteredWorkouts.value = repository.getUnclusteredWorkouts()
            WorkoutRepository.getInstance(getApplication()).reloadWorkoutData(workout.id)
        }
    }

    /**
     * Creates a new favorite route from the workout's spatial fingerprint and refreshes cluster state
     * (ATT-7754 / REQ-SET-059).
     */
    fun createNewClusterFromWorkout(workout: WorkoutData) {
        viewModelScope.launch(ioDispatcher) {
            WorkoutClusterEngine.getInstance(getApplication())
                .createNewClusterFromWorkout(getApplication(), workout.toClusterWorkoutSnapshot())
            repository.refreshClusters()
            _selectedCluster.value?.let { current ->
                _clusterWorkouts.value = repository.getWorkoutsForCluster(current.id)
            }
            _unclusteredWorkouts.value = repository.getUnclusteredWorkouts()
            WorkoutRepository.getInstance(getApplication()).reloadWorkoutData(workout.id)
        }
    }

    fun addManualCluster(
        name: String,
        sportId: Long,
        start: com.google.android.gms.maps.model.LatLng,
        end: com.google.android.gms.maps.model.LatLng,
        apex: com.google.android.gms.maps.model.LatLng,
        distance: Double
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            WorkoutClusterEngine.getInstance(getApplication())
                .manuallyCreateCluster(trimmedName, sportId, start, end, apex, distance)
            repository.refreshClusters()
        }
    }

    fun updateClusterFingerprint(
        cluster: WorkoutCluster,
        start: LatLng,
        end: LatLng,
        apex: LatLng,
        minAlt: LatLng? = null,
        maxAlt: LatLng? = null
    ) {
        viewModelScope.launch {
            val updated = cluster.copy(
                startLat = start.latitude,
                startLng = start.longitude,
                endLat = end.latitude,
                endLng = end.longitude,
                maxDispLat = apex.latitude,
                maxDispLng = apex.longitude,
                minAltLat = minAlt?.latitude ?: cluster.minAltLat,
                minAltLng = minAlt?.longitude ?: cluster.minAltLng,
                maxAltLat = maxAlt?.latitude ?: cluster.maxAltLat,
                maxAltLng = maxAlt?.longitude ?: cluster.maxAltLng
            )
            repository.updateCluster(updated)
            if (_selectedCluster.value?.id == cluster.id) {
                _selectedCluster.value = updated
            }
        }
    }

    fun getSportName(sportId: Long): String = repository.getSportName(sportId)
    fun getBSportType(sportId: Long): BSportType = repository.getBSportType(sportId)

    fun getLinkedEquipment(sportId: Long): List<String> {
        val sportName = getSportName(sportId)
        return discoveryManager.getEquipmentNamesForSport(sportName).toList()
    }

    fun getLinkedEquipmentSet(sportId: Long): Set<String> {
        val sportName = getSportName(sportId)
        return discoveryManager.getEquipmentNamesForSport(sportName)
    }

    /**
     * Resolves the recognized location name for given coordinates from in-memory [knownLocations]
     * without executing SQLite queries on the caller thread (`REQ-UI-493.2`, `REQ-STB-057.2`).
     */
    fun getLocationName(lat: Double, lng: Double): String? =
        resolveLocationNameFromKnownLocations(lat, lng, knownLocations.value)

    // --- SPLIT CLUSTER ACTIONS (REQ-SET-096, ATT-5900, REQ-UI-505, REQ-STB-057.4) ---
    private var corridorJob: Job? = null
    private var splitLoadJob: Job? = null
    private var splitTargetCluster: WorkoutCluster? = null
    private var splitWorkouts: List<WorkoutData>? = null

    fun openSplitPreview(cluster: WorkoutCluster? = null) {
        splitLoadJob?.cancel()
        splitLoadJob = null
        corridorJob?.cancel()
        corridorJob = null
        _isSplitPreviewActive.value = true
        if (cluster != null) {
            splitTargetCluster = cluster
            if (_selectedCluster.value?.id == cluster.id && _clusterWorkouts.value.isNotEmpty()) {
                splitWorkouts = _clusterWorkouts.value
                recalculateSplitCorridors()
            } else {
                splitLoadJob = viewModelScope.launch(ioDispatcher) {
                    val workouts = repository.getWorkoutsForCluster(cluster.id)
                    ensureActive()
                    if (!_isSplitPreviewActive.value || splitTargetCluster?.id != cluster.id) {
                        return@launch
                    }
                    splitWorkouts = workouts
                    recalculateSplitCorridors()
                }
            }
        } else {
            recalculateSplitCorridors()
        }
    }

    fun closeSplitPreview() {
        splitLoadJob?.cancel()
        splitLoadJob = null
        corridorJob?.cancel()
        corridorJob = null
        _isSplitPreviewActive.value = false
        _detectedVariants.value = emptyList()
        splitTargetCluster = null
        splitWorkouts = null
    }

    fun setSplitCorridorThreshold(threshold: Double) {
        _splitCorridorThreshold.value = threshold
        recalculateSplitCorridors()
    }

    fun recalculateSplitCorridors() {
        corridorJob?.cancel()
        val cluster = splitTargetCluster ?: _selectedCluster.value ?: return
        val threshold = _splitCorridorThreshold.value

        corridorJob = viewModelScope.launch(defaultDispatcher) {
            val workouts = splitWorkouts ?: _clusterWorkouts.value
            val variants = WorkoutClusterCorridorDetector.detectCorridors(
                workouts = workouts,
                baseClusterName = cluster.name,
                corridorThresholdMeters = threshold
            )
            ensureActive()
            if (_isSplitPreviewActive.value) {
                _detectedVariants.value = variants
            }
        }
    }

    fun executeClusterSplit(
        variantsToSplit: List<Pair<String, List<WorkoutData>>>,
        renameWorkouts: Boolean
    ) {
        val cluster = splitTargetCluster ?: _selectedCluster.value ?: return
        val sanitizedVariants = variantsToSplit.mapNotNull { (rawName, workouts) ->
            val trimmed = rawName.trim()
            if (trimmed.isEmpty() || workouts.isEmpty()) null else trimmed to workouts
        }
        if (sanitizedVariants.isEmpty()) return
        val isListTriggered = (splitTargetCluster != null && _selectedCluster.value == null)
        viewModelScope.launch(ioDispatcher) {
            repository.splitCluster(
                primaryClusterId = cluster.id,
                variantsToSplit = sanitizedVariants,
                renameWorkouts = renameWorkouts
            )
            _isSplitPreviewActive.value = false
            _detectedVariants.value = emptyList()
            splitTargetCluster = null
            splitWorkouts = null
            if (!isListTriggered) {
                selectClusterById(cluster.id)
            }
        }
    }

    // Keep init after all property initializers (including _peekedWorkoutDataWithTrack) for eager-dispatch safety.
    init {
        refresh()
        observeClusterMutations()
        observeFilterCriteria()
        observeTuningPreferences()
    }
}
