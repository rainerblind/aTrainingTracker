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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch

@OptIn(kotlinx.coroutines.FlowPreview::class)
class EditWorkoutViewModel(application: Application, private val workoutId: Long) : AndroidViewModel(application) {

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

    // Options for Spinners (Sport Types & Equipment)
    private val sportTypesList: List<SimpleSportTypeInfo>
        get() = sportTypesRepository.sportTypesList
    private val equipmentList: List<EquipmentData> = equipmentRepository.equipmentList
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
    private var userManuallyChangedCommuteOrTrainer: Boolean = false
    private var userManuallyChangedUploadToStrava: Boolean = false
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
            userManuallyChangedUploadToStrava: Boolean = true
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
                excludeFromPrs = current.excludeFromPrs,
                uploadToStrava = pickValue(adopt.uploadToStrava, fresh.uploadToStrava, current.uploadToStrava),
                syncToHealthConnect = current.syncToHealthConnect,
                recordingErrors = pickValue(preserveClearedRecordingErrors, null, fresh.recordingErrors),
                polarSyncPending = pickValue(preserveDismissedPolarSyncPending, false, fresh.polarSyncPending)
            )
        }
    }

    init {
        loadWorkoutData()
        loadRaceResultData()

        // Reactive Cluster Suggestions (ATT-447, ATT-10073)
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
                .collect { data ->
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

        // Refresh sport-type picker options when SportType.db mutates externally (REQ-SET-134.3)
        viewModelScope.launch {
            SportTypesRepository.sportTypesChanged.collect {
                if (showingAllSportTypes) {
                    showAllSportTypes()
                } else {
                    _workoutData.value?.let { updateSuggestedSportTypeNames(it) }
                }
            }
        }
    }

    private fun loadWorkoutData() {
        viewModelScope.launch {
            repository.loadWorkout(workoutId)
            repository.initialWorkoutLoaded.asFlow().collect { data ->
                // Guard against global events for different workouts
                if (data.id != workoutId) return@collect

                _workoutData.update { current ->
                    // If we already have data and are just updating identity (e.g. createNewCluster), merge it
                    if (current != null) {
                        current.copy(
                            workoutName = if (userManuallyChangedWorkoutName) current.workoutName else data.workoutName,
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

                val linkedEquipment = getFilteredLinkedEquipment(data.sportName, data.bSportType)
                val finalEquipmentName: String?
                val finalEquipmentId: Long

                if (data.equipmentName != null) {
                    val currentEquip = equipmentList.find { it.name == data.equipmentName }
                    if (currentEquip != null && (data.bSportType == BSportType.UNKNOWN || currentEquip.sportType == data.bSportType)) {
                        finalEquipmentName = data.equipmentName
                        finalEquipmentId = data.equipmentId
                    } else if (linkedEquipment.size == 1) {
                        val linkedName = linkedEquipment.first()
                        finalEquipmentName = linkedName
                        finalEquipmentId = equipmentList.find { it.name == linkedName }?.id ?: -1L
                    } else {
                        finalEquipmentName = null
                        finalEquipmentId = -1L
                    }
                } else {
                    if (linkedEquipment.size == 1) {
                        val linkedName = linkedEquipment.first()
                        finalEquipmentName = linkedName
                        finalEquipmentId = equipmentList.find { it.name == linkedName }?.id ?: -1L
                    } else {
                        finalEquipmentName = null
                        finalEquipmentId = -1L
                    }
                }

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
                .collect { fresh ->
                    applyAsyncPostProcessingRefresh(fresh)
                }
        }
    }

    private fun applyAsyncPostProcessingRefresh(fresh: WorkoutData) {
        var previousSportName: String? = null
        var previousBSportType: BSportType? = null
        var previousEquipmentName: String? = null
        var previousAvgSpeed: Double? = null
        var mergedResult: WorkoutData? = null
        _workoutData.update { current ->
            if (current != null) {
                previousSportName = current.sportName
                previousBSportType = current.bSportType
                previousEquipmentName = current.equipmentName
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
                    userManuallyChangedUploadToStrava = userManuallyChangedUploadToStrava
                ).also { mergedResult = it }
            } else {
                null
            }
        }
        val updated = mergedResult ?: return
        val sportChanged = updated.sportName != previousSportName || updated.bSportType != previousBSportType
        val equipmentChanged = updated.equipmentName != previousEquipmentName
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
        if ((sportChanged || speedChanged) && !showingAllSportTypes) {
            updateSuggestedSportTypeNames(updated)
        }
    }

    fun updateWorkoutName(newName: String) {
        userManuallyChangedWorkoutName = true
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
     * Smart handler for sport changes. Automatically updates bSportType and equipment suggestions.
     */
    fun updateSportName(newSportName: String) {
        if (newSportName == allSportTypes) {
            showAllSportTypes()
            return
        }

        if (newSportName == workoutData.value?.sportName) return
        userManuallyChangedSport = true
        val simpleSportTypeInfo = sportTypesList.find { it.name == newSportName }
        val newSportId = simpleSportTypeInfo?.id ?: -1

        val previousBSportType = currentBSportType
        val newBSportType = sportTypesRepository.getBSportType(newSportId)
        currentBSportType = newBSportType
        suggestedSportTypeName = newSportName

        // Query linked equipment for the new sport
        val linkedEquipment = getFilteredLinkedEquipment(newSportName, newBSportType)

        // Determine preselected equipment based on REQ-UI-130
        val targetEquipmentName: String?
        val targetEquipmentId: Long

        if (linkedEquipment.size == 1) {
            // Case 2 (N == 1): The uniquely linked equipment is preselected
            targetEquipmentName = linkedEquipment.first()
            targetEquipmentId = equipmentList.find { it.name == targetEquipmentName }?.id ?: -1L
        } else if (newBSportType == previousBSportType && previousBSportType != BSportType.UNKNOWN) {
            // Same base sport: If current equipment is valid for this base sport, retain it
            val currentEquipName = workoutData.value?.equipmentName
            val currentEquip = equipmentList.find { it.name == currentEquipName }
            if (currentEquip != null && currentEquip.sportType == newBSportType) {
                targetEquipmentName = currentEquipName
                targetEquipmentId = currentEquip.id
            } else {
                targetEquipmentName = null
                targetEquipmentId = -1L
            }
        } else {
            // Different base sport or UNKNOWN: reset to - none -
            targetEquipmentName = null
            targetEquipmentId = -1L
        }

        val stravaSportName = sportTypesRepository.getStravaName(newSportId)

        _workoutData.update { current ->
            current?.copy(
                sportName = newSportName,
                bSportType = newBSportType,
                sportId = newSportId,
                stravaSportName = stravaSportName,
                uploadToStrava = if (stravaSportName != null) 1 else 0,
                equipmentName = targetEquipmentName,
                equipmentId = targetEquipmentId
            )
        }
        if (newBSportType != previousBSportType) {
            reconcileRaceFormAfterWorkoutSportChange(newBSportType)
        }

        suggestedEquipmentName = targetEquipmentName

        workoutData.value?.let { current ->
            val updatedForSuggestions = current.copy(sportName = newSportName, bSportType = newBSportType)
            updateSuggestedSportTypeNames(updatedForSuggestions)
        }
        updateSuggestedEquipmentNames(newSportName)
    }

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
                val equipment = equipmentList.find { it.name == newName }
                val newId = equipment?.id ?: -1L
                _workoutData.update { it?.copy(equipmentName = if (newId == -1L) null else newName, equipmentId = newId) }
                suggestedEquipmentName = if (newId == -1L) null else newName
            }
        }
    }

    // --- Smart handlers for suggestions (SCRUM-200) ---

    private fun updateSuggestedSportTypeNames(data: WorkoutData) {
        showingAllSportTypes = false
        val suggestedSports = if (!userManuallyChangedSport && (data.bSportType == BSportType.UNKNOWN || 
                (discoveryManager.getLinkedSportTypeIds(data.id).isEmpty() && data.avgSpeedMps > 0.0 && 
                 discoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, data.avgSpeedMps).contains(data.bSportType)))) {
            discoveryManager.getSpeedBasedSportTypeNames(BSportType.UNKNOWN, data.avgSpeedMps).toMutableList()
        } else {
            discoveryManager.getSpeedBasedSportTypeNames(data.bSportType, data.avgSpeedMps).toMutableList()
        }
        
        // Ensure current sport is in the list
        if (!suggestedSports.contains(data.sportName)) {
            suggestedSports.add(0, data.sportName)
        }
        
        // Add "All sports" option to allow expanding the list
        suggestedSports.add(allSportTypes)
        
        _sportTypeNames.value = suggestedSports
    }

    private fun isEligibleEquipment(eq: EquipmentData): Boolean {
        val currentEquipId = workoutData.value?.equipmentId
        val currentEquipName = workoutData.value?.equipmentName
        return !eq.isRetired || (currentEquipId != null && currentEquipId > 0 && eq.id == currentEquipId) ||
                (currentEquipName != null && currentEquipName.isNotBlank() && eq.name == currentEquipName)
    }

    private fun getFilteredLinkedEquipment(sportName: String, bSportType: BSportType): List<String> {
        return discoveryManager.getEquipmentNamesForSport(sportName)
            .filter { name ->
                val eq = equipmentList.find { it.name == name }
                eq != null && (bSportType == BSportType.UNKNOWN || eq.sportType == bSportType) && isEligibleEquipment(eq)
            }
    }

    private fun updateSuggestedEquipmentNames(sportName: String) {
        val linkedEquipment = getFilteredLinkedEquipment(sportName, currentBSportType)
        val options = mutableListOf<String>()
        options.add(noEquipment)

        val sportEquipment = when (currentBSportType) {
            BSportType.BIKE -> equipmentList.filter { it.sportType == BSportType.BIKE && isEligibleEquipment(it) }.map { it.name }
            BSportType.RUN -> equipmentList.filter { it.sportType == BSportType.RUN && isEligibleEquipment(it) }.map { it.name }
            else -> emptyList()
        }

        if (linkedEquipment.size > 1) {
            // Case 1 (N > 1): [- none -, <linked equipment...>, + all bikes/shoes +]
            options.addAll(linkedEquipment)
            when (currentBSportType) {
                BSportType.BIKE -> options.add(allBikes)
                BSportType.RUN -> options.add(allShoes)
                else -> { /* no expansion token for UNKNOWN / OTHER */ }
            }
        } else {
            // Case 2 (N == 1) & Case 3 (N == 0): [- none -, <all equipment of that sport>]
            options.addAll(sportEquipment)
        }

        _equipmentNames.value = options.distinct()
    }

    private fun showAllSportTypes() {
        showingAllSportTypes = true
        _sportTypeNames.value = sportTypesList.map { it.name }
    }

    private fun showAllShoes() {
        val options = mutableListOf<String>()
        options.add(noEquipment)
        options.addAll(equipmentList.filter { it.sportType == BSportType.RUN && isEligibleEquipment(it) }.map { it.name })
        _equipmentNames.value = options.distinct()
    }

    private fun showAllBikes() {
        val options = mutableListOf<String>()
        options.add(noEquipment)
        options.addAll(equipmentList.filter { it.sportType == BSportType.BIKE && isEligibleEquipment(it) }.map { it.name })
        _equipmentNames.value = options.distinct()
    }


    fun updateRpe(newRpe: Int?) {
        _workoutData.update { it?.copy(rpe = newRpe) }
    }

    fun updateFeel(newFeel: Int?) {
        _workoutData.update { it?.copy(feel = newFeel) }
    }

    fun updateDescription(newDescription: String) {
        _workoutData.update { it?.copy(description = newDescription) }
    }

    fun updateGoal(newGoal: String) {
        _workoutData.update { it?.copy(goal = newGoal) }
    }

    fun updateMethod(newMethod: String) {
        _workoutData.update { it?.copy(method = newMethod) }
    }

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
     * Updates the independent `excludeFromPrs` workout flag (`REQ-DAT-053.3`, `ATT-9817`).
     */
    fun updateExcludeFromPrs(excluded: Boolean) {
        _workoutData.update { it?.copy(excludeFromPrs = excluded) }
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

    fun updateRaceOfficialTime(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, officialTimeText = value) }
    }

    fun updateRacePlaceOverall(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, placeOverallText = value) }
    }

    fun updateRaceTotalFinishers(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, totalFinishersText = value) }
    }

    fun updateRaceAgeGroup(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, ageGroupText = value) }
    }

    fun updateRacePlaceAgeGroup(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, placeAgeGroupText = value) }
    }

    fun updateRaceTotalAgeGroupFinishers(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, totalAgeGroupFinishersText = value) }
    }

    fun updateRacePlaceGender(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, placeGenderText = value) }
    }

    fun updateRaceTotalGenderFinishers(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, totalGenderFinishersText = value) }
    }

    fun updateRaceBibNumber(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, bibNumberText = value) }
    }

    fun updateRaceResultsUrl(value: String) {
        userEditedRaceResult = true
        _raceResultForm.update { it.copy(pendingDelete = false, resultsUrlText = value) }
    }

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

    private fun fetchClusterSuggestions(workout: WorkoutData) {
        val start = workout.startLatLng ?: return
        val end = workout.endLatLng ?: return
        val apex = workout.maxDisplacementLatLng ?: return
        
        viewModelScope.launch {
            // Determine candidate sport types (REQ-SET-064, ATT-820)
            val candidateSports: Set<BSportType> = when {
                // Tier 1 & 2: Dedicated hardware sensors (REQ-SET-030)
                discoveryManager.getLinkedSportTypeIds(workout.id).isNotEmpty() -> {
                    val linkedSportIds = discoveryManager.getLinkedSportTypeIds(workout.id)
                    linkedSportIds.mapNotNull { sportTypesRepository.getBSportType(it) }.toSet()
                }
                // User explicitly selected/changed the sport in the editor UI
                userManuallyChangedSport && workout.bSportType != BSportType.UNKNOWN -> {
                    setOf(workout.bSportType)
                }
                // Tier 3: Speed-Based Multi-Sport Candidate Set
                workout.avgSpeedMps > 0.0 -> {
                    val speedCandidates = discoveryManager.getCandidateBSportTypes(BSportType.UNKNOWN, workout.avgSpeedMps)
                    if (workout.bSportType == BSportType.UNKNOWN || speedCandidates.contains(workout.bSportType)) {
                        speedCandidates
                    } else {
                        setOf(workout.bSportType)
                    }
                }
                workout.bSportType != BSportType.UNKNOWN -> setOf(workout.bSportType)
                else -> emptySet()
            }

            val suggestions = WorkoutClusterEngine.getInstance(getApplication())
                .getClusterScores(
                    start, end, apex, workout.totalDistance, workout.workoutName,
                    candidateSports,
                    workout.minAltitudeLatLng, workout.maxAltitudeLatLng, decodePolylineOrNull(workout.mapPolyline),
                    minAltValue = workout.minAltitude,
                    maxAltValue = workout.maxAltitude
                )
            _clusterSuggestions.value = suggestions
        }
    }

    fun applyClusterIdentity(cluster: WorkoutCluster) {
        userManuallyChangedCluster = true
        userManuallyChangedWorkoutName = false
        val displayCount = cluster.hitCount + 1
        val formattedName = WorkoutClusterEngine.formatClusterWorkoutName(application, cluster.name, displayCount, cluster.hasCounter)
        _workoutData.update { current ->
            current?.copy(
                clusterId = cluster.id,
                clusterName = cluster.name,
                workoutName = formattedName,
                sportId = cluster.probableSportId,
                bSportType = cluster.bSportType
            )
        }
        // Sync secondary UI states
        suggestedSportTypeName = sportTypesRepository.getUIName(cluster.probableSportId)
        currentBSportType = cluster.bSportType

        // ATT-388: Persist the new cluster identity immediately
        repository.assignClusterToWorkout(workoutId, cluster.id)
    }

    fun unassignCluster() {
        userManuallyChangedCluster = true
        userManuallyChangedWorkoutName = false
        _workoutData.update { current ->
            val fallbackName = current?.fileBaseName?.takeIf { it.isNotBlank() } ?: current?.sportName ?: current?.workoutName ?: ""
            current?.copy(
                clusterId = -1L,
                clusterName = null,
                workoutName = fallbackName
            )
        }
        repository.unassignClusterFromWorkout(workoutId)
    }

    fun createNewCluster(customName: String, hasCounter: Boolean = true) {
        val trimmedName = customName.trim()
        if (trimmedName.isEmpty()) return
        val current = _workoutData.value
        userManuallyChangedCluster = true
        userManuallyChangedWorkoutName = false
        val resolvedWorkoutName = WorkoutClusterEngine.formatClusterWorkoutName(application, trimmedName, 1, hasCounter)

        // Synchronous in-memory update so UI reflects the new route and name immediately (REQ-SET-072)
        _workoutData.update { curr ->
            curr?.copy(
                clusterName = trimmedName,
                workoutName = resolvedWorkoutName
            )
        }

        if (current != null) {
            repository.createNewClusterFromWorkout(current, trimmedName, hasCounter, null)
        } else {
            repository.createNewClusterFromWorkout(workoutId, trimmedName, hasCounter, null)
        }
    }

    fun getSportName(sportId: Long): String {
        return sportTypesRepository.getUIName(sportId)
    }

    fun getBSportType(sportId: Long): BSportType {
        return sportTypesRepository.getBSportType(sportId)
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
