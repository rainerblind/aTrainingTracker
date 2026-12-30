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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSectionType
import com.atrainingtracker.trainingtracker.ui.util.BaseMappableListViewModel
import com.atrainingtracker.trainingtracker.ui.util.MappableSortOrder
import com.atrainingtracker.trainingtracker.ui.util.SingleLiveEvent
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.ui.aftermath.DeletionProgress
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.repositories.ClusterMutationEvent
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.repositories.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.util.rethrowIfCancellation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class WorkoutSortOrder(@StringRes override val labelResId: Int) : MappableSortOrder {
    DATE(R.string.sort_date),
    WORKOUT_DURATION(R.string.sort_duration),
    WORKOUT_DISTANCE(R.string.sort_length),
    TOTAL_ELEVATION_GAIN(R.string.sort_elevation_gain),
}

class WorkoutSummariesViewModel @JvmOverloads constructor(
    application: Application,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
) : BaseMappableListViewModel<WorkoutData, WorkoutSortOrder>(application, WorkoutSortOrder.DATE) {
    private val workoutRepo = WorkoutRepository.getInstance(application)
    private val prefManager = MyPreferenceManager.getInstance(application)
    private val knownLocationsRepo = KnownLocationsRepository.getInstance(application)
    private val clusterRepo = WorkoutClusterRepository.getInstance(application)

    val knownLocations: StateFlow<List<KnownLocationItem>> = knownLocationsRepo.locationsFlow
    val availableClusters: StateFlow<List<WorkoutCluster>> = clusterRepo.allClusters

    // Status for saving a route to provide feedback to the UI
    private val _saveRouteStatus = MutableStateFlow<Boolean?>(null)
    val saveRouteStatus = _saveRouteStatus.asStateFlow()

    fun resetSaveRouteStatus() {
        _saveRouteStatus.value = null
    }


    // All workouts unfiltered from repository
    val allWorkouts: StateFlow<List<WorkoutData>> = workoutRepo.allWorkouts

    // Multi-dimensional filter criteria state
    private val _filterCriteria = MutableStateFlow(WorkoutFilterCriteria())
    val filterCriteria: StateFlow<WorkoutFilterCriteria> = _filterCriteria.asStateFlow()

    private val filterPersistMutex = Mutex()
    private val unackedFilterWrites = ArrayDeque<WorkoutFilterCriteria>()
    private var hasReceivedInitialFilter = false
    private var hasLocalFilterEdit = false
    private var inFlightFilterWrites = 0

    init {
        viewModelScope.launch {
            prefManager.workoutFilterCriteriaFlow
                .distinctUntilChanged()
                .collect { persisted ->
                    if (!hasReceivedInitialFilter) {
                        hasReceivedInitialFilter = true
                        if (!hasLocalFilterEdit) {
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
                        _filterCriteria.value = persisted
                    }
                }
        }
        val tuningDataStore = com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.getInstance(application)
        viewModelScope.launch {
            tuningDataStore.enableCardioPowerDynamicsFlow.collect { enabled ->
                if (enabled) {
                    workoutRepo.backfillHistoricalCardioPowerDynamics(limit = 20)
                }
            }
        }
        viewModelScope.launch {
            clusterRepo.clusterMutationEvents.collect { event ->
                val current = _filterCriteria.value
                val activeClusterId = current.clusterId ?: return@collect
                when (event) {
                    is ClusterMutationEvent.Renamed -> {
                        if (activeClusterId == event.clusterId && current.clusterName != event.newName) {
                            setFilterCriteria(current.copy(clusterName = event.newName))
                        }
                    }
                    is ClusterMutationEvent.Deleted -> {
                        if (activeClusterId == event.clusterId) {
                            setFilterCriteria(current.copy(clusterId = null, clusterName = null))
                        }
                    }
                    is ClusterMutationEvent.Merged -> {
                        if (activeClusterId == event.sourceId ||
                            (activeClusterId == event.targetId && current.clusterName != event.targetName)
                        ) {
                            setFilterCriteria(current.copy(clusterId = event.targetId, clusterName = event.targetName))
                        }
                    }
                    is ClusterMutationEvent.Split -> Unit
                }
            }
        }
        viewModelScope.launch {
            clusterRepo.allClusters.collect { clusters ->
                val current = _filterCriteria.value
                val activeClusterId = current.clusterId ?: return@collect
                val matched = clusters.find { it.id == activeClusterId } ?: return@collect
                if (matched.name != current.clusterName) {
                    setFilterCriteria(current.copy(clusterName = matched.name))
                }
            }
        }
    }

    fun setFilterCriteria(criteria: WorkoutFilterCriteria) {
        hasLocalFilterEdit = true
        _filterCriteria.value = criteria
        if (unackedFilterWrites.lastOrNull() != criteria) {
            if (unackedFilterWrites.size >= MAX_UNACKED_FILTER_WRITES) {
                unackedFilterWrites.removeFirst()
            }
            unackedFilterWrites.addLast(criteria)
        }
        inFlightFilterWrites++
        viewModelScope.launch {
            try {
                filterPersistMutex.withLock {
                    prefManager.setWorkoutFilterCriteria(criteria)
                }
            } finally {
                inFlightFilterWrites = (inFlightFilterWrites - 1).coerceAtLeast(0)
            }
        }
    }

    fun clearFilterCriteria() {
        setFilterCriteria(WorkoutFilterCriteria())
    }

    fun updateFilterCriteria(transform: (WorkoutFilterCriteria) -> WorkoutFilterCriteria) {
        val newCriteria = transform(_filterCriteria.value)
        setFilterCriteria(newCriteria)
    }

    val workouts: StateFlow<List<WorkoutData>> = combine(
        workoutRepo.allWorkouts,
        _sortOrder,
        _filterCriteria
    ) { workoutList, order, criteria ->
        if (workoutList.isEmpty()) {
            emptyList()
        } else {
            val filtered = if (criteria.isEmpty) workoutList else workoutList.filter { criteria.matches(it) }
            // Apply sorting logic
            when (order) {
                WorkoutSortOrder.DATE ->
                    filtered.sortedByDescending { it.startTimeS }
                WorkoutSortOrder.TOTAL_ELEVATION_GAIN ->
                    filtered.sortedByDescending { it.ascentMeters }
                WorkoutSortOrder.WORKOUT_DISTANCE ->
                    filtered.sortedByDescending { it.totalDistance }
                WorkoutSortOrder.WORKOUT_DURATION ->
                    filtered.sortedByDescending { it.activeTimeSec }
            }
        }
    }.flowOn(defaultDispatcher)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // 2. Observe the preference from DataStore
    // We use stateIn to convert the Flow to a StateFlow for the UI
    val isCompactView: StateFlow<Boolean> = prefManager.isCompactViewFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val workoutCardPreferences: StateFlow<WorkoutCardSectionPreferences> = prefManager.workoutCardPreferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = WorkoutCardSectionPreferences()
        )

    val workoutSectionsOrder: StateFlow<List<WorkoutSectionType>> = prefManager.workoutSectionsOrderFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = WorkoutSectionType.DEFAULT_ORDER
        )

    // 3. Update the toggle logic to save to DataStore
    fun toggleCompactView() {
        viewModelScope.launch {
            val currentValue = isCompactView.value
            prefManager.setCompactView(!currentValue)
        }
    }


    // LiveData to trigger showing the "Delete Old Workouts" dialog
    val showDeleteOldWorkoutsDialogEvent = SingleLiveEvent<Unit>()

    // --- LiveData for granular deletion progress ---
    val deletionProgress: LiveData<DeletionProgress> = workoutRepo.deletionProgress


    val confirmDeleteWorkoutEvent = SingleLiveEvent<Long>()

    // only load the workouts if the list of workouts is null or empty
    fun loadWorkoutsIfNeeded() {
        if (workouts.value.isEmpty() == true) {
            loadWorkouts()
        }
    }

    fun loadWorkouts() {
        // Use the ViewModel's coroutine scope to launch on a background thread.
        viewModelScope.launch {
            workoutRepo.loadAllWorkouts()
        }
    }

    /**
     * Loads a single workout directly from SQLite when [workoutId] is requested for Workout Detail
     * before [allWorkouts] finishes hydrating or when [allWorkouts] does not yet contain it
     * (`REQ-SET-138.4`, `ATT-10997`).
     */
    suspend fun loadWorkoutByIdDirect(workoutId: Long): WorkoutData? =
        withContext(Dispatchers.IO) {
            workoutRepo.getWorkoutDataDirect(workoutId)
        }

    /**
     * Returns a LiveData of workouts
     * If null, returns all workouts.
     */
    fun getFilteredWorkouts(
        bSportType: BSportType? = null,
        sportTypeId: Long? = null,
        equipmentId: Long? = null,
        startTimeS: Long? = null,
        endTimeS: Long? = null,
        clusterId: Long? = null
    ): Flow<List<WorkoutData>> {
        return workouts.map { list ->
            list.filter { workout ->
                val matchesBSport = bSportType == null || workout.bSportType == bSportType
                val matchesSportId = sportTypeId == null || workout.sportId == sportTypeId
                val matchesEquip = equipmentId == null || workout.equipmentId == equipmentId
                val matchesCluster = clusterId == null || workout.clusterId == clusterId

                val workoutTime = workout.headerData.startTimeS
                val matchesTime = (startTimeS == null || workoutTime >= startTimeS) && (endTimeS == null || workoutTime <= endTimeS)

                matchesBSport && matchesSportId && matchesEquip && matchesTime && matchesCluster
            }
        }.flowOn(defaultDispatcher)
    }

    fun onDeleteWorkoutClicked(id: Long) {
        // Post an event to the LiveData. The fragment will observe this
        // and show the confirmation dialog.
        confirmDeleteWorkoutEvent.postValue(id)
    }

    /**
     * This method will be called by the Fragment *after* the user confirms the deletion.
     */
    fun deleteWorkout(id: Long) {
        workoutRepo.deleteWorkout(id)
    }

    /**
     * Marks an old unfinished workout as finished (ATT-987 / REQ-UI-146).
     */
    fun markWorkoutFinished(id: Long) {
        workoutRepo.markWorkoutFinished(id)
    }


    // --- Methods for the delection of old workouts ---
    /**
     * Called from the Fragment's menu. Triggers the dialog.
     */
    fun onDeleteOldWorkoutsClicked() {
        showDeleteOldWorkoutsDialogEvent.postValue(Unit)
    }

    /**
     * Called from the Fragment AFTER the user confirms the date in the dialog.
     */
    fun executeDeleteOldWorkouts(daysToKeep: Int) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                workoutRepo.deleteOldWorkouts(daysToKeep)
            }
        }
    }


    fun onExportWorkoutTo(id: Long, format: FileFormat) {
        // Post an event commanding the fragment/activity to handle the export.
        exportWorkout(id, format)    }

    fun exportWorkout(workoutId: Long, fileFormat: FileFormat) {
        viewModelScope.launch {
            workoutRepo.exportWorkoutTo(workoutId, fileFormat)
        }
    }

    fun saveAsRoute(workout: WorkoutData) {
        viewModelScope.launch {
            try {
                val result = workoutRepo.saveAsRoute(workout)
                _saveRouteStatus.value = result != null
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                _saveRouteStatus.value = false
            }
        }
    }

    companion object {
        const val DEBUG = false
        const val TAG = "WorkoutSummariesViewModel"
        private const val MAX_UNACKED_FILTER_WRITES = 32
    }
}