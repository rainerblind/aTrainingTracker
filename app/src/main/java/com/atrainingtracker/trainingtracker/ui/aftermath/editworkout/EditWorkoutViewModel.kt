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
 * along with this program.  See the GNU General Public License for more details.
 */

package com.atrainingtracker.trainingtracker.ui.aftermath.editworkout

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.*
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRetrySyncCoordinator
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper.EquipmentData
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator.decodePolylineOrNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(kotlinx.coroutines.FlowPreview::class)
class EditWorkoutViewModel @JvmOverloads constructor(
    application: Application,
    private val workoutId: Long,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {

    private val repository = WorkoutRepository.getInstance(application)
    private val equipmentRepository = EquipmentRepository.getInstance(application)
    private val sportTypesRepository = SportTypesRepository.getInstance(application)
    private val discoveryManager = EquipmentAndSportTypeDiscoveryManager.getInstance(application)
    private val prefManager = com.atrainingtracker.trainingtracker.MyPreferenceManager.getInstance(application)

    @Deprecated("Edit workout dialog fields are rendered unconditionally (REQ-UI-239)")
    val fieldPreferences: StateFlow<com.atrainingtracker.trainingtracker.EditWorkoutFieldPreferences> = prefManager.editWorkoutFieldPreferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
            initialValue = com.atrainingtracker.trainingtracker.EditWorkoutFieldPreferences()
        )

    val cardPreferences: StateFlow<com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences> = prefManager.workoutCardPreferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
            initialValue = com.atrainingtracker.trainingtracker.WorkoutCardSectionPreferences()
        )

    // Using StateFlow for modern reactive UI
    private val _workoutData = MutableStateFlow<WorkoutData?>(null)
    val workoutData: StateFlow<WorkoutData?> = _workoutData.asStateFlow()

    // Options for Spinners (Sport Types & Equipment) hydrated off Main thread (REQ-STB-038.1)
    @Volatile
    private var cachedSportTypesList: List<SimpleSportTypeInfo> = emptyList()
    @Volatile
    private var cachedEquipmentList: List<EquipmentData> = emptyList()
    private var sportTypesById by mutableStateOf<Map<Long, SimpleSportTypeInfo>>(emptyMap())
    private val initialSnapshotsReady = CompletableDeferred<Unit>()
    private var sportChangeJob: Job? = null
    private var showingAllSportTypes: Boolean = false

    private val _sportTypeNames = MutableLiveData<List<String>>()
    val sportTypeNames: LiveData<List<String>> = _sportTypeNames
    
    private val _equipmentNames = MutableLiveData<List<String>>()
    val equipmentNames: LiveData<List<String>> = _equipmentNames

    // Suggested values for dropdown synchronization (SCRUM-200)
    var suggestedSportTypeName by mutableStateOf("")
    var suggestedEquipmentName by mutableStateOf<String?>(null)
    
    var currentBSportType by mutableStateOf(BSportType.UNKNOWN)
    private var userManuallyChangedSport: Boolean = false

    // Constants for special spinner items
    val allSportTypes = application.getString(R.string.all_sports)
    val allShoes = application.getString(R.string.all_shoes)
    val allBikes = application.getString(R.string.all_bikes)
    val noEquipment = application.getString(R.string.no_equipment)

    // Suggested Clusters for the Auto-Name dialog (SCRUM-214)
    private val _clusterSuggestions = MutableStateFlow<List<Pair<WorkoutCluster, Double>>>(emptyList())
    val clusterSuggestions: StateFlow<List<Pair<WorkoutCluster, Double>>> = _clusterSuggestions.asStateFlow()

    var userManuallyChangedWorkoutName: Boolean = false
        internal set

    private var userManuallyChangedEquipment: Boolean = false
    private var userManuallyChangedCluster: Boolean = false
    private var preserveWorkoutNameOnClusterReload: Boolean = false
    private var unassignAutoNameJob: Job? = null
    private var userManuallyChangedCommuteOrTrainer: Boolean = false
    private var userManuallyChangedUploadToStrava: Boolean = false
    private var userManuallyChangedExcludeFromPrs: Boolean = false
    private var userClearedRecordingErrors: Boolean = false
    private var userDismissedPolarSyncPending: Boolean = false
    private var userEditedRaceResult: Boolean = false

    val raceUnits: MyUnits = runCatching { TrainingApplication.getUnit() }.getOrNull() ?: MyUnits.METRIC

    private val _raceResultForm = MutableStateFlow(RaceResultFormState())
    val raceResultForm: StateFlow<RaceResultFormState> = _raceResultForm.asStateFlow()

    private val _showRaceResultValidation = MutableStateFlow(false)
    val showRaceResultValidation: StateFlow<Boolean> = _showRaceResultValidation.asStateFlow()

    companion object {
        private fun <T> pickValue(adopt: Boolean, freshVal: T, currentVal: T): T =
            if (adopt) freshVal else currentVal

        private data class MergeAdoptFlags(
            val name: Boolean,
            val sport: Boolean,
            val cluster: Boolean,
            val commuteTrainer: Boolean,
            val equipment: Boolean,
            val uploadToStrava: Boolean
        )

        @Suppress("LongParameterList")
        private fun computeAdoptFlags(
            current: WorkoutData,
            fresh: WorkoutData,
            userManuallyChangedWorkoutName: Boolean,
            userManuallyChangedSport: Boolean,
            userManuallyChangedEquipment: Boolean,
            userManuallyChangedCluster: Boolean,
            userManuallyChangedCommuteOrTrainer: Boolean,
            userManuallyChangedUploadToStrava: Boolean
        ): MergeAdoptFlags {
            val adoptSport = !userManuallyChangedSport && !userManuallyChangedCluster
            val equipmentEligible = fresh.equipmentId > 0L || (adoptSport && fresh.sportId != current.sportId)
            return MergeAdoptFlags(
                name = !userManuallyChangedWorkoutName && !userManuallyChangedCluster && fresh.workoutName.isNotBlank(),
                sport = adoptSport,
                cluster = !userManuallyChangedCluster,
                commuteTrainer = !userManuallyChangedCommuteOrTrainer,
                equipment = !userManuallyChangedEquipment && equipmentEligible,
                uploadToStrava = !userManuallyChangedUploadToStrava && adoptSport
            )
        }

        /**
         * Merges asynchronously refreshed telemetry/derived fields from [fresh] into [current]
         * while strictly preserving user-edited metadata fields and any explicit warning
         * clearance or Polar retry banner dismissal performed in the editor
         * (`REQ-TRK-091.2`, `ATT-9154`, `REQ-SET-127`, `ATT-9174`, `REQ-DAT-050.2`, `ATT-9021`,
         * `REQ-WKO-041.6`, `ATT-10073`).
         *
         * Direct callers omitting manual-edit flags default to preserving all 20 metadata fields
         * from [current]; the live `allWorkouts` collector supplies real edit flags so post-trim
         * auto-name, sport, cluster, equipment, and commute/trainer refreshes apply when untouched.
         */
        @Suppress("LongParameterList")
        internal fun mergeTelemetryPreservingUserEdits(
            current: WorkoutData,
            fresh: WorkoutData,
            preserveClearedRecordingErrors: Boolean = false,
            preserveDismissedPolarSyncPending: Boolean = false,
            userManuallyChangedWorkoutName: Boolean = true,
            userManuallyChangedSport: Boolean = true,
            userManuallyChangedEquipment: Boolean = true,
            userManuallyChangedCluster: Boolean = true,
            userManuallyChangedCommuteOrTrainer: Boolean = true,
            userManuallyChangedUploadToStrava: Boolean = true,
            userManuallyChangedExcludeFromPrs: Boolean = true
        ): WorkoutData {
            val adopt = computeAdoptFlags(
                current = current,
                fresh = fresh,
                userManuallyChangedWorkoutName = userManuallyChangedWorkoutName,
                userManuallyChangedSport = userManuallyChangedSport,
                userManuallyChangedEquipment = userManuallyChangedEquipment,
                userManuallyChangedCluster = userManuallyChangedCluster,
                userManuallyChangedCommuteOrTrainer = userManuallyChangedCommuteOrTrainer,
                userManuallyChangedUploadToStrava = userManuallyChangedUploadToStrava
            )
            val adoptExcludeFromPrs = !userManuallyChangedExcludeFromPrs
            return fresh.copy(
                workoutName = pickValue(adopt.name, fresh.workoutName, current.workoutName),
                sportId = pickValue(adopt.sport, fresh.sportId, current.sportId),
                sportName = pickValue(adopt.sport, fresh.sportName, current.sportName),
                bSportType = pickValue(adopt.sport, fresh.bSportType, current.bSportType),
                stravaSportName = pickValue(adopt.sport, fresh.stravaSportName, current.stravaSportName),
                equipmentId = pickValue(adopt.equipment, fresh.equipmentId, current.equipmentId),
                equipmentName = pickValue(adopt.equipment, fresh.equipmentName, current.equipmentName),
                clusterId = pickValue(adopt.cluster, fresh.clusterId, current.clusterId),
                clusterName = pickValue(adopt.cluster, fresh.clusterName, current.clusterName),
                rpe = current.rpe,
                feel = current.feel,
                description = current.description,
                goal = current.goal,
                method = current.method,
                commute = pickValue(adopt.commuteTrainer, fresh.commute, current.commute),
                trainer = pickValue(adopt.commuteTrainer, fresh.trainer, current.trainer),
                race = current.race,
                epic = current.epic,
                excludeFromPrs = pickValue(adoptExcludeFromPrs, fresh.excludeFromPrs, current.excludeFromPrs),
                powerOutlierState = pickValue(adoptExcludeFromPrs, fresh.powerOutlierState, current.powerOutlierState),
                uploadToStrava = pickValue(adopt.uploadToStrava, fresh.uploadToStrava, current.uploadToStrava),
                syncToHealthConnect = current.syncToHealthConnect,
                recordingErrors = pickValue(preserveClearedRecordingErrors, null, fresh.recordingErrors),
                polarSyncPending = pickValue(preserveDismissedPolarSyncPending, false, fresh.polarSyncPending)
            )
        }
    }

    init {
        viewModelScope.launch {
            refreshSnapshots(completeInitial = true)
        }
        loadWorkoutData()
        loadRaceResultData()

        // Reactive Cluster Suggestions (ATT-447, ATT-10073, REQ-STB-038.1)
        viewModelScope.launch {
            _workoutData
                .filterNotNull()
                .distinctUntilChanged { old, new ->
                    old.workoutName == new.workoutName &&
                        old.bSportType == new.bSportType &&
                        old.startLatLng == new.startLatLng &&
                        old.endLatLng == new.endLatLng &&
                        old.maxDisplacementLatLng == new.maxDisplacementLatLng &&
                        old.totalDistance == new.totalDistance &&
                        old.mapPolyline == new.mapPolyline &&
                        old.avgSpeedMps == new.avgSpeedMps
                }
                .debounce(500)
                .collectLatest { data ->
                    fetchClusterSuggestions(data)
                }
        }

        // Refresh workout summary/telemetry state when deferred Polar retry sync completes (REQ-SET-127.3, ATT-9174)
        viewModelScope.launch {
            PolarRetrySyncCoordinator.completedWorkoutEvents.collect { completedWorkoutId ->
                if (completedWorkoutId == workoutId) {
                    repository.refreshWorkout(workoutId)
                }
            }
        }

        // Refresh sport-type picker options when SportType.db mutates externally (REQ-SET-134.3, REQ-STB-038.1)
        viewModelScope.launch {
            SportTypesRepository.sportTypesChanged.collect {
                refreshSnapshots()
                if (showingAllSportTypes) {
                    _sportTypeNames.value = cachedSportTypesList.map { it.name }
                } else {
                    _workoutData.value?.let { updateSuggestedSportTypeNames(it) }
                }
            }
        }

        // Refresh equipment snapshot when equipment links/items mutate externally (REQ-STB-038.1)
        viewModelScope.launch {
            EquipmentRepository.equipmentLinksChanged.collect {
                refreshSnapshots()
                _workoutData.value?.let { updateSuggestedEquipmentNames(it.sportName) }
            }
        }
    }

    private suspend fun refreshSnapshots(completeInitial: Boolean = false) {
        try {
            val (loadedSports, loadedEquipment) = withContext(ioDispatcher) {
                sportTypesRepository.sportTypesList to equipmentRepository.equipmentList
            }
            cachedSportTypesList = loadedSports
            cachedEquipmentList = loadedEquipment
            sportTypesById = loadedSports.associateBy { it.id }
        } finally {
            if (completeInitial && !initialSnapshotsReady.isCompleted) {
                initialSnapshotsReady.complete(Unit)
            }
        }
    }

    private suspend fun ensureSnapshotsLoaded() {
        if (!initialSnapshotsReady.isCompleted) {
            initialSnapshotsReady.await()
        }
    }

    private fun loadWorkoutData() {
        viewModelScope.launch {
            repository.loadWorkout(workoutId)
            repository.initialWorkoutLoaded.asFlow().collect { data ->
                // Guard against global events for different workouts
                if (data.id != workoutId) return@collect
                ensureSnapshotsLoaded()

                _workoutData.update { current ->
                    // If we already have data and are just updating identity (e.g. createNewCluster), merge it
                    if (current != null) {
                        current.copy(
                            workoutName = if (userManuallyChangedWorkoutName || preserveWorkoutNameOnClusterReload) {
                                current.workoutName
                            } else {
                                data.workoutName
                            },
                            sportId = data.sportId,
                            sportName = data.sportName,
                            bSportType = data.bSportType,
                            equipmentId = data.equipmentId,
                            equipmentName = data.equipmentName,
                            clusterId = data.clusterId,
                            clusterName = data.clusterName,
                            stravaSportName = data.stravaSportName
                        )
                    } else {
                        data.copy(
                            syncToHealthConnect = data.syncToHealthConnect ?: TrainingApplication.syncToHealthConnect()
                        )
                    }
                }

                suggestedSportTypeName = data.sportName
                currentBSportType = data.bSportType
                if (!userEditedRaceResult && _raceResultForm.value.hasPersistedResult) {
                    _raceResultForm.update { form ->
                        val effectiveSport = form.resolveEffectiveSport(data.bSportType)
                        form.reconcilePresetForSport(
                            sportType = effectiveSport,
                            units = raceUnits,
                            preserveDistanceAsCustom = true
                        )
                    }
                }

                val equipmentSnapshot = cachedEquipmentList
                val linkedEquipment = getFilteredLinkedEquipment(data.sportName, data.bSportType, equipmentSnapshot)
                val (finalEquipmentName, finalEquipmentId) = resolveInitialEquipment(
                    data, linkedEquipment, equipmentSnapshot
                )

                if (finalEquipmentName != data.equipmentName || finalEquipmentId != data.equipmentId) {
                    _workoutData.update { it?.copy(equipmentName = finalEquipmentName, equipmentId = finalEquipmentId) }
                }

                suggestedEquipmentName = finalEquipmentName
                updateSuggestedSportTypeNames(data)
                updateSuggestedEquipmentNames(data.sportName)
            }
        }

        // Edit-safe reactive telemetry & post-trim metadata refresh (REQ-TRK-091.2, REQ-WKO-041.6)
        viewModelScope.launch {
            repository.allWorkouts
                .mapNotNull { list -> list.find { it.id == workoutId } }
                .distinctUntilChanged()
                .collect { fresh -> applyAsyncPostProcessingRefresh(fresh) }
        }
    }

    private fun resolveInitialEquipment(
        data: WorkoutData,
        linkedEquipment: List<String>,
        equipmentSnapshot: List<EquipmentData>
    ): Pair<String?, Long> {
        val currentEquip = data.equipmentName?.let { name -> equipmentSnapshot.find { it.name == name } }
        return when {
            currentEquip != null &&
                (data.bSportType == BSportType.UNKNOWN || currentEquip.sportType == data.bSportType) ->
                data.equipmentName to data.equipmentId
            linkedEquipment.size == 1 -> {
                val linkedName = linkedEquipment.first()
                linkedName to (equipmentSnapshot.find { it.name == linkedName }?.id ?: -1L)
            }
            else -> null to -1L
        }
    }

    private suspend fun applyAsyncPostProcessingRefresh(fresh: WorkoutData) {
        var previousSportName: String? = null
        var previousBSportType: BSportType? = null
        var previousEquipmentName: String? = null
        var previousClusterId: Long? = null
        var previousAvgSpeed: Double? = null
        var mergedResult: WorkoutData? = null
        _workoutData.update { current ->
            if (current != null) {
                previousSportName = current.sportName
                previousBSportType = current.bSportType
                previousEquipmentName = current.equipmentName
                previousClusterId = current.clusterId
                previousAvgSpeed = current.avgSpeedMps
                mergeTelemetryPreservingUserEdits(
                    current = current,
                    fresh = fresh,
                    preserveClearedRecordingErrors = userClearedRecordingErrors,
                    preserveDismissedPolarSyncPending = userDismissedPolarSyncPending,
                    userManuallyChangedWorkoutName = userManuallyChangedWorkoutName,
                    userManuallyChangedSport = userManuallyChangedSport,
                    userManuallyChangedEquipment = userManuallyChangedEquipment,
                    userManuallyChangedCluster = userManuallyChangedCluster,
                    userManuallyChangedCommuteOrTrainer = userManuallyChangedCommuteOrTrainer,
                    userManuallyChangedUploadToStrava = userManuallyChangedUploadToStrava,
                    userManuallyChangedExcludeFromPrs = userManuallyChangedExcludeFromPrs
                ).also { mergedResult = it }
            } else {
                null
            }
        }
        val updated = mergedResult ?: return
        val sportChanged = updated.sportName != previousSportName || updated.bSportType != previousBSportType
        val equipmentChanged = updated.equipmentName != previousEquipmentName
        val clusterChanged = updated.clusterId != previousClusterId
        val speedChanged = updated.avgSpeedMps != previousAvgSpeed
        if (sportChanged) {
            suggestedSportTypeName = updated.sportName
            currentBSportType = updated.bSportType
            suggestedEquipmentName = updated.equipmentName
            updateSuggestedEquipmentNames(updated.sportName)
        } else if (equipmentChanged) {
            suggestedEquipmentName = updated.equipmentName
            updateSuggestedEquipmentNames(updated.sportName)
        }
        val shouldRefreshSportNames = sportChanged || equipmentChanged || clusterChanged || speedChanged
        if (shouldRefreshSportNames && !showingAllSportTypes) {
            updateSuggestedSportTypeNames(updated)
        }
    }

    fun updateWorkoutName(newName: String) {
        unassignAutoNameJob?.cancel()
        userManuallyChangedWorkoutName = true
        preserveWorkoutNameOnClusterReload = false
        _workoutData.update { it?.copy(workoutName = newName) }
    }

    fun onWorkoutNameChanged(newName: String) {
        updateWorkoutName(newName)
    }

    private fun reconcileRaceFormAfterWorkoutSportChange(newBSportType: BSportType) {
        _raceResultForm.update { form ->
            if (form.raceSportOverride == com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType.TRIATHLON) {
                form
            } else {
                form.copy(raceSportOverride = null).reconcilePresetForSport(newBSportType, raceUnits)
            }
        }
    }

    /**
     * Smart handler for sport changes. Automatically updates bSportType and equipment suggestions
     * off the Main thread (`REQ-STB-038.1`).
     */
    fun updateSportName(newSportName: String) {
        if (newSportName == allSportTypes) {
            showAllSportTypes()
            return
        }
        if (newSportName == workoutData.value?.sportName) return
        userManuallyChangedSport = true
        val previousBSportType = currentBSportType
        suggestedSportTypeName = newSportName
        cachedSportTypesList.find { it.name == newSportName }?.let { cachedSport ->
            currentBSportType = cachedSport.bSportType
            _workoutData.update { cur ->
                cur?.copy(sportName = newSportName, bSportType = cachedSport.bSportType, sportId = cachedSport.id)
            }
        }

        sportChangeJob?.cancel()
        sportChangeJob = viewModelScope.launch {
            applyResolvedSportChange(newSportName, previousBSportType)
        }
    }

    private suspend fun applyResolvedSportChange(newSportName: String, previousBSportType: BSportType) {
        ensureSnapshotsLoaded()
        val resolved = withContext(ioDispatcher) {
            val freshSports = sportTypesRepository.sportTypesList
            val freshEquipment = equipmentRepository.equipmentList
            val newSportId = freshSports.find { it.name == newSportName }?.id ?: -1L
            SportChangeResolution(
                sports = freshSports,
                equipment = freshEquipment,
                sportId = newSportId,
                bSportType = sportTypesRepository.getBSportType(newSportId),
                stravaSportName = sportTypesRepository.getStravaName(newSportId),
                rawLinkedNames = discoveryManager.getEquipmentNamesForSport(newSportName)
            )
        }
        cachedSportTypesList = resolved.sports
        cachedEquipmentList = resolved.equipment
        sportTypesById = resolved.sports.associateBy { it.id }

        val newBSportType = resolved.bSportType
        currentBSportType = newBSportType
        suggestedSportTypeName = newSportName

        val (targetEquipmentName, targetEquipmentId) = resolveEquipmentAfterSportChange(
            resolved, newBSportType, previousBSportType
        )
        _workoutData.update { current ->
            current?.copy(
                sportName = newSportName,
                bSportType = newBSportType,
                sportId = resolved.sportId,
                stravaSportName = resolved.stravaSportName,
                uploadToStrava = if (resolved.stravaSportName != null) 1 else 0,
                equipmentName = targetEquipmentName,
                equipmentId = targetEquipmentId
            )
        }
        if (newBSportType != previousBSportType) {
            reconcileRaceFormAfterWorkoutSportChange(newBSportType)
        }
        suggestedEquipmentName = targetEquipmentName
        workoutData.value?.let { current ->
            updateSuggestedSportTypeNames(current.copy(sportName = newSportName, bSportType = newBSportType))
        }
        updateSuggestedEquipmentNames(newSportName)
    }

    private fun resolveEquipmentAfterSportChange(
        resolved: SportChangeResolution,
        newBSportType: BSportType,
        previousBSportType: BSportType
    ): Pair<String?, Long> {
        val linked = filterLinkedEquipment(resolved.rawLinkedNames, newBSportType, resolved.equipment)
        return when {
            linked.size == 1 -> {
                val linkedName = linked.first()
                linkedName to (resolved.equipment.find { it.name == linkedName }?.id ?: -1L)
            }
            newBSportType == previousBSportType && previousBSportType != BSportType.UNKNOWN -> {
                val cur = workoutData.value?.equipmentName?.let { n -> resolved.equipment.find { it.name == n } }
                if (cur != null && cur.sportType == newBSportType) cur.name to cur.id else null to -1L
            }
            else -> null to -1L
        }
    }

    private data class SportChangeResolution(
        val sports: List<SimpleSportTypeInfo>,
        val equipment: List<EquipmentData>,
        val sportId: Long,
        val bSportType: BSportType,
        val stravaSportName: String?,
        val rawLinkedNames: Set<String>
    )

    // --- Smart handler for equipment changes ---

    fun updateEquipmentName(newName: String) {
        when (newName) {
            allShoes -> showAllShoes()
            allBikes -> showAllBikes()
            noEquipment -> {
                userManuallyChangedEquipment = true
                _workoutData.update { it?.copy(equipmentName = null, equipmentId = -1L) }
                suggestedEquipmentName = null
            }
            else -> {
                userManuallyChangedEquipment = true
                if (initialSnapshotsReady.isCompleted) {
                    applySelectedEquipment(newName, cachedEquipmentList)
                } else {
                    viewModelScope.launch {
                        ensureSnapshotsLoaded()
                        applySelectedEquipment(newName, cachedEquipmentList)
                    }
                }
            }
        }
    }

    private fun applySelectedEquipment(newName: String, equipmentSnapshot: List<EquipmentData>) {
        val equipment = equipmentSnapshot.find { it.name == newName }
        val newId = equipment?.id ?: -1L
        val resolvedName = if (newId == -1L) null else newName
        _workoutData.update { it?.copy(equipmentName = resolvedName, equipmentId = newId) }
        suggestedEquipmentName = resolvedName
    }

    // --- Smart handlers for suggestions (SCRUM-200) ---

    private suspend fun updateSuggestedSportTypeNames(
        data: WorkoutData,
        explicitClusterProbableSportId: Long? = null
    ) {
        showingAllSportTypes = false
        val manualSport = userManuallyChangedSport
        val suggestedSports = withContext(ioDispatcher) {
            EditWorkoutSportProposalHelper.buildSuggestedSportTypeNames(
                application = getApplication(),
                data = data,
                allSportTypesLabel = allSportTypes,
                manualSport = manualSport,
                discoveryManager = discoveryManager,
                sportTypesRepository = sportTypesRepository,
                sportTypesById = sportTypesById,
                clusterSuggestions = _clusterSuggestions.value,
                explicitClusterProbableSportId = explicitClusterProbableSportId
            )
        }
        _sportTypeNames.value = suggestedSports
    }

    private fun isEligibleEquipment(eq: EquipmentData): Boolean {
        val currentEquipId = workoutData.value?.equipmentId
        val currentEquipName = workoutData.value?.equipmentName
        return !eq.isRetired || (currentEquipId != null && currentEquipId > 0 && eq.id == currentEquipId) ||
            (currentEquipName != null && currentEquipName.isNotBlank() && eq.name == currentEquipName)
    }

    private fun filterLinkedEquipment(
        rawLinkedNames: Set<String>,
        bSportType: BSportType,
        equipmentSnapshot: List<EquipmentData>
    ): List<String> = rawLinkedNames.filter { name ->
        val eq = equipmentSnapshot.find { it.name == name }
        eq != null && (bSportType == BSportType.UNKNOWN || eq.sportType == bSportType) && isEligibleEquipment(eq)
    }

    private suspend fun getFilteredLinkedEquipment(
        sportName: String,
        bSportType: BSportType,
        equipmentSnapshot: List<EquipmentData> = cachedEquipmentList
    ): List<String> {
        val rawNames = withContext(ioDispatcher) { discoveryManager.getEquipmentNamesForSport(sportName) }
        return filterLinkedEquipment(rawNames, bSportType, equipmentSnapshot)
    }

    private suspend fun updateSuggestedEquipmentNames(sportName: String) {
        val equipmentSnapshot = cachedEquipmentList
        val linkedEquipment = getFilteredLinkedEquipment(sportName, currentBSportType, equipmentSnapshot)
        val options = mutableListOf<String>()
        options.add(noEquipment)

        val sportEquipment = when (currentBSportType) {
            BSportType.BIKE -> equipmentSnapshot
                .filter { it.sportType == BSportType.BIKE && isEligibleEquipment(it) }
                .map { it.name }
            BSportType.RUN -> equipmentSnapshot
                .filter { it.sportType == BSportType.RUN && isEligibleEquipment(it) }
                .map { it.name }
            else -> emptyList()
        }

        if (linkedEquipment.size > 1) {
            options.addAll(linkedEquipment)
            when (currentBSportType) {
                BSportType.BIKE -> options.add(allBikes)
                BSportType.RUN -> options.add(allShoes)
                else -> { /* no expansion token for UNKNOWN / OTHER */ }
            }
        } else {
            options.addAll(sportEquipment)
        }

        _equipmentNames.value = options.distinct()
    }

    private fun showAllSportTypes() {
        showingAllSportTypes = true
        if (initialSnapshotsReady.isCompleted && cachedSportTypesList.isNotEmpty()) {
            _sportTypeNames.value = cachedSportTypesList.map { it.name }
        }
        viewModelScope.launch {
            refreshSnapshots()
            if (showingAllSportTypes) {
                _sportTypeNames.value = cachedSportTypesList.map { it.name }
            }
        }
    }

    private fun showAllEquipmentFor(sportType: BSportType) {
        val publish: (List<EquipmentData>) -> Unit = { snapshot ->
            val options = mutableListOf(noEquipment)
            options.addAll(snapshot.filter { it.sportType == sportType && isEligibleEquipment(it) }.map { it.name })
            _equipmentNames.value = options.distinct()
        }
        if (initialSnapshotsReady.isCompleted) {
            publish(cachedEquipmentList)
        } else {
            viewModelScope.launch {
                ensureSnapshotsLoaded()
                publish(cachedEquipmentList)
            }
        }
    }

    private fun showAllShoes() = showAllEquipmentFor(BSportType.RUN)

    private fun showAllBikes() = showAllEquipmentFor(BSportType.BIKE)


    fun updateRpe(newRpe: Int?) = _workoutData.update { it?.copy(rpe = newRpe) }
    fun updateFeel(newFeel: Int?) = _workoutData.update { it?.copy(feel = newFeel) }
    fun updateDescription(newDescription: String) = _workoutData.update { it?.copy(description = newDescription) }
    fun updateGoal(newGoal: String) = _workoutData.update { it?.copy(goal = newGoal) }
    fun updateMethod(newMethod: String) = _workoutData.update { it?.copy(method = newMethod) }

    fun updateIsCommute(isChecked: Boolean) {
        userManuallyChangedCommuteOrTrainer = true
        val isTrainer = if (isChecked) { false } else { workoutData.value?.trainer ?: false }

        _workoutData.update { it?.copy(commute = isChecked, trainer = isTrainer) }
    }

    fun updateIsTrainer(isChecked: Boolean) {
        userManuallyChangedCommuteOrTrainer = true
        val isCommute = if (isChecked) { false } else { workoutData.value?.commute ?: false }

        _workoutData.update { it?.copy(trainer = isChecked, commute = isCommute) }
    }

    fun updateUploadToStrava(isChecked: Boolean) {
        userManuallyChangedUploadToStrava = true
        _workoutData.update { it?.copy(uploadToStrava = if (isChecked) 1 else 0) }
    }

    /**
     * Updates the per-workout Health Connect sync selection (REQ-REV-014.1 / ATT-7669).
     */
    fun updateSyncToHealthConnect(isChecked: Boolean) {
        _workoutData.update { it?.copy(syncToHealthConnect = isChecked) }
    }

    fun updateIsRace(isChecked: Boolean) {
        _workoutData.update { it?.copy(race = isChecked) }
    }

    /**
     * Updates the independent `epic` workout classification flag (`REQ-DAT-050.2`, `ATT-9021`).
     */
    fun updateIsEpic(isChecked: Boolean) {
        _workoutData.update { it?.copy(epic = isChecked) }
    }

    /**
     * Updates the independent `excludeFromPrs` workout flag and records the corresponding explicit
     * user-override [com.atrainingtracker.trainingtracker.physiology.PowerOutlierState]
     * (`REQ-DAT-053.3`, `REQ-DAT-053.7`, `ATT-9817`, `ATT-10641`).
     */
    fun updateExcludeFromPrs(excluded: Boolean) {
        userManuallyChangedExcludeFromPrs = true
        val targetState = if (excluded) {
            com.atrainingtracker.trainingtracker.physiology.PowerOutlierState.USER_EXCLUDED
        } else {
            com.atrainingtracker.trainingtracker.physiology.PowerOutlierState.USER_INCLUDED
        }
        _workoutData.update { it?.copy(excludeFromPrs = excluded, powerOutlierState = targetState) }
    }

    /**
     * Clears diagnostic recording errors for this workout session (REQ-TRK-053.4).
     */
    fun clearRecordingErrors() {
        userClearedRecordingErrors = true
        viewModelScope.launch {
            repository.clearRecordingErrors(workoutId)
            _workoutData.update { it?.copy(recordingErrors = null) }
        }
    }

    /**
     * Dismisses the pending Polar H10 / Polar Verity Sense retry sync banner for this workout,
     * clearing editor state immediately and persisting `polarSyncPending = 0` via [WorkoutRepository]
     * (`REQ-SET-127.2`, `ATT-9174`).
     */
    fun dismissPolarSyncPending() {
        userDismissedPolarSyncPending = true
        _workoutData.update { it?.copy(polarSyncPending = false) }
        repository.dismissPolarSyncPending(workoutId)
    }


    private fun loadRaceResultData() {
        viewModelScope.launch {
            val persisted = repository.loadRaceResultForWorkout(workoutId)
            if (persisted != null && !userEditedRaceResult) {
                val hydrated = RaceResultFormState.fromRaceResult(persisted, raceUnits)
                val knownSport = _workoutData.value?.bSportType
                val effectiveSport = if (hydrated.raceSportOverride != null) {
                    hydrated.raceSportOverride
                } else {
                    knownSport?.let {
                        com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType.fromBSportType(it)
                    }
                }
                _raceResultForm.value = if (effectiveSport != null) {
                    hydrated.reconcilePresetForSport(
                        sportType = effectiveSport,
                        units = raceUnits,
                        preserveDistanceAsCustom = true
                    )
                } else {
                    hydrated
                }
            }
        }
    }

    fun selectRaceSportType(sport: com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType) {
        userEditedRaceResult = true
        _raceResultForm.update { it.selectRaceSport(sport, raceUnits) }
    }

    fun updateRaceTriathlonSplits(splits: TriathlonSplitsFormState) {
        userEditedRaceResult = true
        _raceResultForm.update { it.updateTriathlonSplits(splits) }
    }

    fun applySummedTriathlonSplitsToOfficialTime() {
        userEditedRaceResult = true
        _raceResultForm.update { it.applySummedSplitTimesToOfficialTime() }
    }

    fun selectRaceDistancePreset(preset: RaceDistancePreset) {
        userEditedRaceResult = true
        _raceResultForm.update { it.selectPreset(preset, raceUnits) }
    }

    fun updateRaceOfficialDistance(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.updateCustomDistanceText(value) }
    }

    private inline fun editRaceForm(transform: (RaceResultFormState) -> RaceResultFormState) {
        userEditedRaceResult = true
        _raceResultForm.update { transform(it.copy(pendingDelete = false)) }
    }

    fun updateRaceOfficialTime(value: String) = editRaceForm { it.copy(officialTimeText = value) }
    fun updateRacePlaceOverall(value: String) = editRaceForm { it.copy(placeOverallText = value) }
    fun updateRaceTotalFinishers(value: String) = editRaceForm { it.copy(totalFinishersText = value) }
    fun updateRaceAgeGroup(value: String) = editRaceForm { it.copy(ageGroupText = value) }
    fun updateRacePlaceAgeGroup(value: String) = editRaceForm { it.copy(placeAgeGroupText = value) }
    fun updateRaceTotalAgeGroupFinishers(value: String) = editRaceForm { it.copy(totalAgeGroupFinishersText = value) }
    fun updateRacePlaceGender(value: String) = editRaceForm { it.copy(placeGenderText = value) }
    fun updateRaceTotalGenderFinishers(value: String) = editRaceForm { it.copy(totalGenderFinishersText = value) }
    fun updateRaceBibNumber(value: String) = editRaceForm { it.copy(bibNumberText = value) }
    fun updateRaceResultsUrl(value: String) = editRaceForm { it.copy(resultsUrlText = value) }

    fun applyTrackedValuesToRaceResult() {
        val currentWorkout = _workoutData.value ?: return
        userEditedRaceResult = true
        _raceResultForm.update { it.applyTrackedValues(currentWorkout, raceUnits) }
    }

    fun clearRaceResult() {
        userEditedRaceResult = true
        _showRaceResultValidation.value = false
        _raceResultForm.update { it.clearAll() }
    }

    /**
     * Saves the current state of the WorkoutData object and Official Race Result (if active)
     * to the database (`REQ-WKO-040.3`, `ATT-9026`).
     *
     * Enforces the Non-Destructive Untoggle Policy: when `workout.race == false`, any existing
     * `RaceResult` row is preserved hidden in SQLite so accidental untoggling never loses data.
     *
     * @return `true` if validation passed and persistence was scheduled; `false` if active race
     *   result validation errors block saving.
     */
    fun saveChanges(): Boolean {
        val currentWorkout = workoutData.value ?: return false
        val form = _raceResultForm.value

        if (currentWorkout.race) {
            val effectiveSport = form.resolveEffectiveSport(currentWorkout.bSportType)
            val validation = form.validate(raceUnits, effectiveSport)
            if (validation.hasErrors) {
                _showRaceResultValidation.value = true
                return false
            }
            when {
                form.pendingDelete && form.hasPersistedResult -> {
                    repository.saveWorkoutWithRaceResult(
                        userEditedWorkout = currentWorkout,
                        raceResultToUpsert = null,
                        deleteRaceResult = true
                    )
                }
                form.hasAnyInput() -> {
                    val raceResult = form.toRaceResult(currentWorkout, raceUnits)
                    repository.saveWorkoutWithRaceResult(
                        userEditedWorkout = currentWorkout,
                        raceResultToUpsert = raceResult,
                        deleteRaceResult = false
                    )
                }
                else -> {
                    repository.saveWorkoutWithRaceResult(userEditedWorkout = currentWorkout)
                }
            }
        } else {
            // Non-Destructive Untoggle Policy: keep existing RaceResult hidden in DB.
            repository.saveWorkoutWithRaceResult(
                userEditedWorkout = currentWorkout,
                raceResultToUpsert = null,
                deleteRaceResult = false
            )
        }
        return true
    }

    private suspend fun fetchClusterSuggestions(workout: WorkoutData) {
        val start = workout.startLatLng
        val end = workout.endLatLng
        val apex = workout.maxDisplacementLatLng
        if (start == null || end == null || apex == null) return
        val manualSport = userManuallyChangedSport

        val suggestions = withContext(ioDispatcher) {
            val linkedSportIds = discoveryManager.getLinkedSportTypeIds(workout.id)
            val candidateSports: Set<BSportType> = when {
                linkedSportIds.isNotEmpty() -> {
                    linkedSportIds.mapNotNull { sportTypesRepository.getBSportType(it) }.toSet()
                }
                manualSport && workout.bSportType != BSportType.UNKNOWN -> {
                    setOf(workout.bSportType)
                }
                workout.avgSpeedMps > 0.0 -> {
                    val speedCandidates = discoveryManager.getCandidateBSportTypes(
                        BSportType.UNKNOWN,
                        workout.avgSpeedMps
                    )
                    if (workout.bSportType == BSportType.UNKNOWN || speedCandidates.contains(workout.bSportType)) {
                        speedCandidates
                    } else {
                        setOf(workout.bSportType)
                    }
                }
                workout.bSportType != BSportType.UNKNOWN -> setOf(workout.bSportType)
                else -> emptySet()
            }

            WorkoutClusterEngine.getInstance(getApplication())
                .getClusterScores(
                    start, end, apex, workout.totalDistance, workout.workoutName,
                    candidateSports,
                    workout.minAltitudeLatLng, workout.maxAltitudeLatLng, decodePolylineOrNull(workout.mapPolyline),
                    minAltValue = workout.minAltitude,
                    maxAltValue = workout.maxAltitude
                )
        }
        _clusterSuggestions.value = suggestions
    }

    fun applyClusterIdentity(cluster: WorkoutCluster) {
        unassignAutoNameJob?.cancel()
        userManuallyChangedCluster = true
        val preserveManualName = userManuallyChangedWorkoutName
        preserveWorkoutNameOnClusterReload = false
        val preservedWorkoutName = _workoutData.value?.workoutName
        val formattedName = WorkoutClusterEngine.formatClusterWorkoutName(
            application, cluster.name, cluster.hitCount + 1, cluster.hasCounter
        )
        _workoutData.update { current ->
            current?.let {
                EditWorkoutClusterNamingHelper.applyClusterState(it, cluster, formattedName, preserveManualName)
            }
        }
        currentBSportType = cluster.bSportType
        sportTypesById[cluster.probableSportId]?.name?.let { suggestedSportTypeName = it }
        viewModelScope.launch {
            ensureSnapshotsLoaded()
            val resolvedName = sportTypesById[cluster.probableSportId]?.name
                ?: withContext(ioDispatcher) { sportTypesRepository.getUIName(cluster.probableSportId) }
            if (_workoutData.value?.clusterId == cluster.id && resolvedName.isNotBlank()) {
                suggestedSportTypeName = resolvedName
            }
            if (!showingAllSportTypes) {
                _workoutData.value?.let { current ->
                    val effective = if (resolvedName.isNotBlank() && current.clusterId == cluster.id) {
                        current.copy(sportName = resolvedName)
                    } else {
                        current
                    }
                    updateSuggestedSportTypeNames(effective, explicitClusterProbableSportId = cluster.probableSportId)
                }
            }
        }
        if (preserveManualName && preservedWorkoutName != null) {
            repository.assignClusterToWorkout(workoutId, cluster.id, preservedWorkoutName)
        } else {
            repository.assignClusterToWorkout(workoutId, cluster.id)
        }
    }

    fun unassignCluster() {
        unassignAutoNameJob?.cancel()
        userManuallyChangedCluster = true
        preserveWorkoutNameOnClusterReload = true
        val snapshot = _workoutData.value
        val recomputeFallback = !userManuallyChangedWorkoutName &&
            snapshot != null &&
            EditWorkoutClusterNamingHelper.shouldRecomputeNameOnUnassign(snapshot)
        _workoutData.update { current ->
            current?.let { EditWorkoutClusterNamingHelper.unassignClusterState(it, recomputeFallback) }
        }
        repository.unassignClusterFromWorkout(workoutId)
        if (recomputeFallback && EditWorkoutClusterNamingHelper.hasAnyEndpoint(snapshot)) {
            unassignAutoNameJob = viewModelScope.launch {
                val autoName = EditWorkoutClusterNamingHelper
                    .resolveLieblingsorteAutoName(application, snapshot, ioDispatcher) ?: return@launch
                _workoutData.update { latest ->
                    if (latest != null && latest.clusterId == -1L && !userManuallyChangedWorkoutName) {
                        latest.copy(workoutName = autoName)
                    } else {
                        latest
                    }
                }
            }
        }
    }

    fun createNewCluster(customName: String, hasCounter: Boolean = true) {
        val trimmedName = customName.trim()
        if (trimmedName.isEmpty()) return
        unassignAutoNameJob?.cancel()
        val current = _workoutData.value
        userManuallyChangedCluster = true
        val preserveManualName = userManuallyChangedWorkoutName
        preserveWorkoutNameOnClusterReload = false
        val customWorkoutName = if (preserveManualName) current?.workoutName else null
        val resolvedWorkoutName = WorkoutClusterEngine.formatClusterWorkoutName(
            application, trimmedName, 1, hasCounter
        )
        _workoutData.update { curr ->
            curr?.let {
                EditWorkoutClusterNamingHelper.createNewClusterState(
                    it, trimmedName, resolvedWorkoutName, preserveManualName
                )
            }
        }
        if (current != null) {
            repository.createNewClusterFromWorkout(current, trimmedName, hasCounter, customWorkoutName)
        } else {
            repository.createNewClusterFromWorkout(workoutId, trimmedName, hasCounter, customWorkoutName)
        }
    }

    fun getSportName(sportId: Long): String {
        return sportTypesById[sportId]?.name ?: ""
    }

    fun getBSportType(sportId: Long): BSportType {
        return sportTypesById[sportId]?.bSportType ?: BSportType.UNKNOWN
    }
}

class EditWorkoutViewModelFactory(private val application: Application, private val workoutId: Long) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(EditWorkoutViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return EditWorkoutViewModel(application, workoutId) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
